package io.b2mash.b2b.b2bstrawman.takeon;

import static io.b2mash.b2b.b2bstrawman.takeon.TakeOnTrustWorld.json;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import io.b2mash.b2b.b2bstrawman.TestcontainersConfiguration;
import io.b2mash.b2b.b2bstrawman.provisioning.TenantProvisioningService;
import io.b2mash.b2b.b2bstrawman.takeon.TakeOnTrustWorld.Accounts;
import io.b2mash.b2b.b2bstrawman.takeon.TakeOnTrustWorld.Validated;
import io.b2mash.b2b.b2bstrawman.testutil.TestMemberHelper;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.json.JsonMapper;

/**
 * FU-95-13 (security review of #1943): the take-on report CSV's title line names the banking trust
 * account, a name any firm user who can name a trust account types. Escaped as a cell but written
 * mid-line, its quotes are literal text to a spreadsheet, so a comma opens a second cell and a line
 * break a new row, either of which may start with {@code =}, {@code +}, {@code -} or {@code @} and
 * run as a formula. The whole title line is one escaped CSV cell on one line. Driven through the
 * real write path and {@code GET /api/take-on/reports/{id}/csv}.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class TakeOnReportCsvTitleEscapeIntegrationTest {

  private static final String ORG_ID = "org_fu95_13_takeon_csv";
  private static final String OWNER = "user_fu95_13_owner";
  private static final String COLUMNS = "Section,Group,Client,Matter,Reference,Date,Amount";
  private static final JsonMapper JSON = JsonMapper.builder().build();
  private static final Pattern PLAIN_NUMBER = Pattern.compile("^-?\\d+(\\.\\d+)?$");

  @Autowired private MockMvc mockMvc;
  @Autowired private TenantProvisioningService provisioningService;
  @Autowired private JdbcTemplate jdbc;
  @Autowired private TakeOnCommitService commitService;
  @Autowired private TakeOnDrainJobHandler drain;

  private TakeOnTrustWorld world;

  @BeforeAll
  void setup() throws Exception {
    String schema =
        provisioningService.provisionTenant(ORG_ID, "FU-95-13 Attorneys", "legal-za").schemaName();
    UUID ownerId =
        UUID.fromString(
            TestMemberHelper.syncMember(
                mockMvc, ORG_ID, OWNER, "fu95_13_owner@test.com", "FU95-13 Owner", "owner"));
    world =
        new TakeOnTrustWorld(
            mockMvc, jdbc, commitService, drain, ORG_ID, OWNER, schema, ownerId, "f13");
    world.takeOnClientsAndMatters(List.of("A", "B", "C"));
  }

  @Test
  void aCommaThenAFormulaInTheAccountName_staysInsideTheTitleCell() throws Exception {
    String csv = takeOnReportCsv("x,=HYPERLINK(\"http://evil\",\"click\")");

    assertNoFormulaCellOrLine(csv);
    assertTitleIsOneCellOnLineOne(
        csv, "# Trust take-on report — x,=HYPERLINK(\"http://evil\",\"click\") at 31 October 2026");
    assertThat(csv.lines().findFirst().orElseThrow())
        .isEqualTo(
            "\"# Trust take-on report — x,=HYPERLINK(\"\"http://evil\"\",\"\"click\"\") at 31"
                + " October 2026\"");
  }

  @Test
  void aLineBreakThenAFormulaInTheAccountName_isFoldedOntoTheTitleLine() throws Exception {
    String csv = takeOnReportCsv("Main\n=1+1");

    assertNoFormulaCellOrLine(csv);
    assertTitleIsOneCellOnLineOne(csv, "# Trust take-on report — Main =1+1 at 31 October 2026");
    assertThat(csv.lines().findFirst().orElseThrow())
        .isEqualTo("# Trust take-on report — Main =1+1 at 31 October 2026");
    // The banking account's creditor lines name it in their Reference cell: one whole quoted cell
    // (the line break inside it, as typed), which a spreadsheet reads as text, not a formula
    var references =
        parse(csv, true).stream()
            .filter(r -> r.getFirst().equals("CREDITOR") && r.size() == 7)
            .map(r -> r.get(4))
            .toList();
    assertThat(references).contains("Main\n=1+1");
  }

  @Test
  void aCleanAccountName_keepsTheTitleLineByteForByte() throws Exception {
    String csv = takeOnReportCsv("Clean Trust Account");
    var lines = csv.lines().toList();

    assertThat(lines.get(0))
        .isEqualTo("# Trust take-on report — Clean Trust Account at 31 October 2026");
    assertThat(lines.get(1)).matches("# Generated \\d{4}-\\d{2}-\\d{2}T\\S+Z");
    assertThat(lines.get(2)).isEqualTo(COLUMNS);
    assertTitleIsOneCellOnLineOne(
        csv, "# Trust take-on report — Clean Trust Account at 31 October 2026");
    assertNoFormulaCellOrLine(csv);
  }

  // --- helpers -------------------------------------------------------------------------------

  /**
   * Fresh accounts, the banking account renamed {@code name} through {@code PUT
   * /api/trust-accounts/{id}}, the §17.3.13 take-on committed and drained, then the report's CSV
   * downloaded over HTTP.
   */
  private String takeOnReportCsv(String name) throws Exception {
    Accounts acc = world.freshAccounts();
    mockMvc
        .perform(
            put("/api/trust-accounts/" + acc.g())
                .with(world.owner())
                .contentType(MediaType.APPLICATION_JSON)
                .content(JSON.writeValueAsString(Map.of("accountName", name))))
        .andExpect(status().isOk());
    Validated batch = world.committed(acc);
    UUID reportId = UUID.fromString(JsonPath.read(world.batchJson(batch.batchId()), "$.reportId"));
    String report =
        json(TakeOnTestApi.report(mockMvc, world.owner(), reportId).andExpect(status().isOk()));
    // the snapshot holds the name as typed: only the CSV rendering of it changes
    assertThat((String) JsonPath.read(report, "$.snapshot.account.name")).isEqualTo(name);
    return new String(
        TakeOnTestApi.reportFile(mockMvc, world.owner(), reportId, "csv")
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsByteArray(),
        StandardCharsets.UTF_8);
  }

  /**
   * No physical line that starts a row and no parsed cell starts with a formula prefix (a {@code '}
   * defuses it). A physical line inside a quoted cell (a firm-typed name with a line break, in a
   * data row's quoted cell) is part of that cell, not a row, to a spreadsheet: the cell check
   * covers it.
   */
  private static void assertNoFormulaCellOrLine(String csv) {
    var rowLines = new ArrayList<String>();
    scan(csv, false, rowLines);
    assertThat(rowLines).isNotEmpty();
    for (String line : rowLines) {
      assertThat(startsWithFormulaPrefix(line)).as("line starts a formula: %s", line).isFalse();
    }
    for (var record : parse(csv, false)) {
      for (String cell : record) {
        assertThat(startsWithFormulaPrefix(cell)).as("cell starts a formula: %s", cell).isFalse();
      }
    }
  }

  /**
   * A formula prefix opens the value, and it is not a plain number: a negative amount such as
   * {@code -100000.00} is a number to a spreadsheet, which {@code TakeOnResultService.csv} leaves
   * as it is (its {@code PLAIN_NUMBER} rule).
   */
  private static boolean startsWithFormulaPrefix(String value) {
    return !value.isEmpty()
        && "=+-@\t\r".indexOf(value.charAt(0)) >= 0
        && !PLAIN_NUMBER.matcher(value).matches();
  }

  /**
   * The first record is the title: one cell equal to {@code expected}, on the first physical line,
   * and no other record or line holds the title text.
   */
  private static void assertTitleIsOneCellOnLineOne(String csv, String expected) {
    var records = parse(csv, true);
    assertThat(records.getFirst()).containsExactly(expected);
    assertThat(records.stream().filter(r -> r.getFirst().contains("Trust take-on report")))
        .hasSize(1);
    var physical = csv.lines().toList();
    assertThat(physical.getFirst()).contains("Trust take-on report").contains("31 October 2026");
    assertThat(physical.stream().filter(l -> l.contains("Trust take-on report"))).hasSize(1);
    assertThat(physical.get(1)).startsWith("# Generated ");
    assertThat(physical.get(2)).isEqualTo(COLUMNS);
    assertThat(records.get(1).getFirst()).startsWith("# Generated ");
    assertThat(String.join(",", records.get(2))).isEqualTo(COLUMNS);
  }

  /**
   * An RFC 4180 reader (adapted from {@code ReportCsvMetadataEscapeIntegrationTest}, FU-95-12): a
   * field that opens with {@code "} runs to the closing {@code "} ({@code ""} is a literal quote)
   * and may hold commas and line breaks; a quote inside an unquoted field is literal. {@code
   * strict}: the closing quote must be followed by a comma, a line break or the end (else the file
   * is malformed); not strict, the text after it joins the cell, as a spreadsheet reads it.
   */
  static List<List<String>> parse(String csv, boolean strict) {
    return scan(csv, strict, new ArrayList<>());
  }

  /**
   * {@link #parse}, also collecting the first physical line of every record in {@code rowLines}.
   */
  private static List<List<String>> scan(String csv, boolean strict, List<String> rowLines) {
    var records = new ArrayList<List<String>>();
    var recordStarts = new ArrayList<Integer>();
    recordStarts.add(0);
    var record = new ArrayList<String>();
    var field = new StringBuilder();
    int i = 0;
    int n = csv.length();
    boolean fieldStart = true;
    while (i < n) {
      char c = csv.charAt(i);
      if (fieldStart && c == '"') {
        i++;
        while (true) {
          if (i >= n) {
            throw new AssertionError("unterminated quoted field");
          }
          char q = csv.charAt(i);
          if (q == '"') {
            if (i + 1 < n && csv.charAt(i + 1) == '"') {
              field.append('"');
              i += 2;
              continue;
            }
            i++;
            break;
          }
          field.append(q);
          i++;
        }
        if (strict
            && i < n
            && csv.charAt(i) != ','
            && csv.charAt(i) != '\n'
            && csv.charAt(i) != '\r') {
          throw new AssertionError("text after a closing quote at offset " + i);
        }
        fieldStart = false;
        continue;
      }
      if (c == ',') {
        record.add(field.toString());
        field.setLength(0);
        fieldStart = true;
      } else if (c == '\n' || c == '\r') {
        if (c == '\r' && i + 1 < n && csv.charAt(i + 1) == '\n') {
          i++;
        }
        record.add(field.toString());
        field.setLength(0);
        records.add(record);
        record = new ArrayList<>();
        fieldStart = true;
        recordStarts.add(i + 1);
      } else {
        field.append(c);
        fieldStart = false;
      }
      i++;
    }
    if (!fieldStart || field.length() > 0 || !record.isEmpty()) {
      record.add(field.toString());
      records.add(record);
    }
    for (int start : recordStarts) {
      if (start < n) {
        int end = csv.indexOf('\n', start);
        rowLines.add(csv.substring(start, end < 0 ? n : end));
      }
    }
    return records;
  }
}
