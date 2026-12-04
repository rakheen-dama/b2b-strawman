package io.b2mash.b2b.b2bstrawman.reporting;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import io.b2mash.b2b.b2bstrawman.TestcontainersConfiguration;
import io.b2mash.b2b.b2bstrawman.provisioning.TenantProvisioningService;
import io.b2mash.b2b.b2bstrawman.testutil.TestJwtFactory;
import io.b2mash.b2b.b2bstrawman.testutil.TestMemberHelper;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * FU-95-12 (security review of #1929): every query parameter of {@code GET
 * /api/report-definitions/{slug}/export/csv} reaches the CSV's {@code # Parameters:} line. Written
 * raw, a crafted export link plants a cell (after a comma) or a row (after a line break) that
 * starts with {@code =}, {@code +}, {@code -} or {@code @}, which a spreadsheet runs as a formula.
 * The line is one escaped CSV cell, as the header lines below it are.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ReportCsvMetadataEscapeIntegrationTest {

  private static final String ORG_ID = "org_fu95_12_csv";
  private static final String OWNER = "user_fu95_12_owner";
  private static final String TIMESHEET_COLUMNS =
      "Group,Total Hours,Billable Hours,Non-Billable,Entries";

  @Autowired private MockMvc mockMvc;
  @Autowired private TenantProvisioningService provisioningService;

  @BeforeAll
  void setup() throws Exception {
    provisioningService.provisionTenant(ORG_ID, "FU-95-12 CSV Escape Org", null);
    TestMemberHelper.syncMember(
        mockMvc, ORG_ID, OWNER, "fu95_12_owner@test.com", "FU95-12 Owner", "owner");
  }

  @Test
  void aCommaThenAFormulaInAParameterValue_staysInsideTheParametersCell() throws Exception {
    String csv =
        exportTimesheet(timesheet().param("note", "a,=HYPERLINK(\"http://evil\",\"click\")"));

    assertNoFormulaCellOrLine(csv);
    assertParametersLineIsOneCell(
        csv,
        "# Parameters: dateFrom=2025-06-01, dateTo=2025-06-30, groupBy=member,"
            + " note=a,=HYPERLINK(\"http://evil\",\"click\")");
  }

  @Test
  void aLineBreakThenAFormulaInAParameterValue_isFoldedOntoTheParametersLine() throws Exception {
    String csv = exportTimesheet(timesheet().param("note", "x\n=1+1"));

    assertNoFormulaCellOrLine(csv);
    assertParametersLineIsOneCell(
        csv, "# Parameters: dateFrom=2025-06-01, dateTo=2025-06-30, groupBy=member, note=x =1+1");
  }

  @Test
  void aValueStartingWithAtOrPlus_andACraftedParameterName_neverOpenAFormulaCell()
      throws Exception {
    String csv =
        exportTimesheet(
            timesheet().param("note", "@SUM(1+1),+1+1").param("a,-2+3,@x", "+cmd|' /C calc'!A0"));

    assertNoFormulaCellOrLine(csv);
    assertParametersLineIsOneCell(
        csv,
        "# Parameters: dateFrom=2025-06-01, dateTo=2025-06-30, groupBy=member,"
            + " note=@SUM(1+1),+1+1, a,-2+3,@x=+cmd|' /C calc'!A0");
  }

  @Test
  void aCleanExport_keepsItsMetadataLines_theParametersLineQuotedOnlyForItsCommas()
      throws Exception {
    String csv = exportTimesheet(timesheet());
    var lines = csv.lines().toList();

    // The name line and the column header are byte-for-byte what they were
    assertThat(lines.get(0)).isEqualTo("# Timesheet Report");
    assertThat(lines.get(1)).matches("# Generated: \\d{4}-\\d{2}-\\d{2}T\\S+Z");
    // The Parameters line is the same text as one quoted CSV cell (its ", " separators no longer
    // open further cells)
    assertThat(lines.get(2))
        .isEqualTo("\"# Parameters: dateFrom=2025-06-01, dateTo=2025-06-30, groupBy=member\"");
    assertParametersLineIsOneCell(
        csv, "# Parameters: dateFrom=2025-06-01, dateTo=2025-06-30, groupBy=member");
    assertThat(lines.get(3)).isEqualTo(TIMESHEET_COLUMNS);
    assertThat(lines).hasSize(4);
    assertNoFormulaCellOrLine(csv);
  }

  @Test
  void aCleanSingleParameterExport_isByteForByteUnchanged() throws Exception {
    String csv =
        exportCsv(
            get("/api/report-definitions/invoice-aging/export/csv")
                .param("asOfDate", "2025-06-30"));
    var lines = csv.lines().toList();

    assertThat(lines.get(0)).isEqualTo("# Fee Note Aging Report");
    assertThat(lines.get(2)).isEqualTo("# Parameters: asOfDate=2025-06-30");
    assertNoFormulaCellOrLine(csv);
  }

  // --- helpers -------------------------------------------------------------------------------

  private static MockHttpServletRequestBuilder timesheet() {
    return get("/api/report-definitions/timesheet/export/csv")
        .param("dateFrom", "2025-06-01")
        .param("dateTo", "2025-06-30")
        .param("groupBy", "member");
  }

  private String exportTimesheet(MockHttpServletRequestBuilder request) throws Exception {
    return exportCsv(request);
  }

  private String exportCsv(MockHttpServletRequestBuilder request) throws Exception {
    return mockMvc
        .perform(request.with(TestJwtFactory.ownerJwt(ORG_ID, OWNER)))
        .andExpect(status().isOk())
        .andReturn()
        .getResponse()
        .getContentAsString(StandardCharsets.UTF_8);
  }

  /** No physical line and no parsed cell starts with a formula prefix (a {@code '} defuses it). */
  private static void assertNoFormulaCellOrLine(String csv) {
    for (String line : csv.split("\n", -1)) {
      assertThat(startsWithFormulaPrefix(line)).as("line starts a formula: %s", line).isFalse();
    }
    for (var record : parse(csv, false)) {
      for (String cell : record) {
        assertThat(startsWithFormulaPrefix(cell)).as("cell starts a formula: %s", cell).isFalse();
      }
    }
  }

  private static boolean startsWithFormulaPrefix(String value) {
    return !value.isEmpty() && "=+-@\t\r".indexOf(value.charAt(0)) >= 0;
  }

  /**
   * Exactly one record holds the parameters: it is one cell equal to {@code expected}, on one
   * physical line (the third: no confidential notice for these reports).
   */
  private static void assertParametersLineIsOneCell(String csv, String expected) {
    var records = parse(csv, true);
    var parameterRecords =
        records.stream().filter(r -> r.getFirst().startsWith("# Parameters:")).toList();
    assertThat(parameterRecords).hasSize(1);
    assertThat(parameterRecords.getFirst()).containsExactly(expected);
    assertThat(records.indexOf(parameterRecords.getFirst())).isEqualTo(2);
    var physical = csv.lines().filter(l -> l.contains("Parameters:")).toList();
    assertThat(physical).hasSize(1);
    assertThat(csv.lines().toList().indexOf(physical.getFirst())).isEqualTo(2);
    // Every record is one physical line: no line break survives inside a metadata cell
    assertThat(records).hasSize((int) csv.lines().count());
  }

  /**
   * An RFC 4180 reader: a field that opens with {@code "} runs to the closing {@code "} ({@code ""}
   * is a literal quote) and may hold commas and line breaks; a quote inside an unquoted field is
   * literal. {@code strict}: the closing quote must be followed by a comma, a line break or the end
   * (else the file is malformed); not strict, the text after it joins the cell, as a spreadsheet
   * reads it.
   */
  static List<List<String>> parse(String csv, boolean strict) {
    var records = new ArrayList<List<String>>();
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
    return records;
  }
}
