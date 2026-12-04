package io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.report;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import io.b2mash.b2b.b2bstrawman.TestcontainersConfiguration;
import io.b2mash.b2b.b2bstrawman.provisioning.TenantProvisioningService;
import io.b2mash.b2b.b2bstrawman.testutil.TestJwtFactory;
import io.b2mash.b2b.b2bstrawman.testutil.TestMemberHelper;
import io.b2mash.b2b.b2bstrawman.testutil.TestTrustFirm;
import io.b2mash.b2b.b2bstrawman.testutil.TrustBooksFixture;
import io.b2mash.b2b.b2bstrawman.testutil.TrustBooksFixture.Client;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.InvestmentBasis;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * FU-95-7d (founder ruling 2026-12-04, G95-1; LPC Schedule 8 names each trust bank account by its
 * full number): the Section 35 auditor pack shows each trust account's number in full — the two
 * banking accounts and the section 86(3) investment account the pack names — in the PDF, the CSV,
 * the HTML preview and the on-screen run, firm-wide and per account; no masked ••••last4 label is
 * left for them. Every other surface keeps the masked label: the trust account list and the
 * standalone Trust Receipts &amp; Payments report are the scope guard.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class Section35FullAccountNumbersIntegrationTest {

  private static final String FYE = "2026-06-30";
  private static final String SECTION_35 = "section-35-data-pack";
  private static final String MASK = "••••";

  /** Obviously fake numbers (fu95-7d test fixture). */
  private static final String NUMBER_A = "62012345678";

  private static final String NUMBER_B = "10098765432";
  private static final String NUMBER_I3 = "55500003333";

  /** Written for the evidence folder (qa_cycle/evidence/fu95-7d). */
  private static final Path ARTEFACTS = Path.of("target/fu95-7d");

  @Autowired private MockMvc mockMvc;
  @Autowired private TenantProvisioningService provisioningService;
  @Autowired private TrustBooksFixture fixture;

  private ReportFirms.Books firm;
  private UUID a;
  private UUID b;

  /**
   * Banking accounts A (primary) and B, each with a deposit in the year; a section 86(3) investment
   * account I3 holding the firm's placement from B (so I3 is one of the pack's accounts: its
   * schedule block and its sweeps part).
   */
  @BeforeAll
  void firm() throws Exception {
    // The legal-za profile seeds the trust report pack (the report endpoints read its definitions)
    String orgId = "org_s35_full_numbers";
    var schema =
        provisioningService.provisionTenant(orgId, "Firm " + orgId, "legal-za").schemaName();
    var ownerSubject = "user_" + orgId + "_owner";
    var ownerId =
        UUID.fromString(
            TestMemberHelper.syncMember(
                mockMvc, orgId, ownerSubject, orgId + "_owner@test.com", "Firm Owner", "owner"));
    var approverId =
        UUID.fromString(
            TestMemberHelper.syncMember(
                mockMvc,
                orgId,
                "user_" + orgId + "_approver",
                orgId + "_approver@test.com",
                "Firm Approver",
                "admin"));
    fixture.enableTrustModule(schema);
    firm =
        new ReportFirms.Books(
            new TestTrustFirm(
                mockMvc, orgId, schema, ownerId, TestJwtFactory.ownerJwt(orgId, ownerSubject)),
            fixture.tenant(schema, orgId, ownerId),
            approverId);
    var tenant = firm.tenant();
    a = firm.firm().account("Auditor Trust A", "GENERAL", true, "2026-01-01", NUMBER_A);
    b = firm.firm().account("Auditor Trust B", "GENERAL", null, "2026-01-01", NUMBER_B);
    var i3 =
        ReportFirms.investmentAccount(
            mockMvc, firm, "Auditor Invest I3", NUMBER_I3, InvestmentBasis.FIRM_DISCRETION);
    Client one = tenant.newClient("s35 full one");
    Client two = tenant.newClient("s35 full two");
    tenant.deposit(a, one, "5000.00", LocalDate.of(2026, 3, 1));
    tenant.deposit(b, two, "3000.00", LocalDate.of(2026, 3, 4));
    ReportFirms.place(firm, b, i3, null, "600.00", LocalDate.of(2026, 3, 8));
  }

  // --- the pack: full numbers, no mask -----------------------------------------------------------

  @Test
  void firmWide_pdfCsvPreviewAndRun_showEveryAccountNumberInFull_noMask() throws Exception {
    var params = params(null);
    var outputs = outputs(params);
    write("firm-wide.csv", outputs.get("csv"));
    write("firm-wide.pdf.txt", outputs.get("pdf"));
    for (var output : outputs.entrySet()) {
      String text = output.getValue();
      String compact = text.replaceAll("\\s+", "");
      for (var number : List.of(NUMBER_A, NUMBER_B, NUMBER_I3)) {
        assertThat(compact).as("%s shows %s", output.getKey(), number).contains(number);
      }
      assertThat(text)
          .as("%s: no masked trust account label", output.getKey())
          .doesNotContain(MASK);
    }
    // The part names carry the full label: "{name} · {number}"
    assertThat(oneLine(outputs.get("csv")))
        .contains("Trust Receipts & Payments — Auditor Trust A · " + NUMBER_A)
        .contains("Trust Receipts & Payments — Auditor Trust B · " + NUMBER_B);
  }

  @Test
  void perAccount_pdfCsvPreviewAndRun_showTheAccountNumberInFull_noMask() throws Exception {
    for (var account : List.of(Map.entry(a, NUMBER_A), Map.entry(b, NUMBER_B))) {
      var outputs = outputs(params(account.getKey()));
      if (account.getKey().equals(b)) {
        write("account-b.csv", outputs.get("csv"));
        write("account-b.pdf.txt", outputs.get("pdf"));
      }
      for (var output : outputs.entrySet()) {
        String text = output.getValue();
        assertThat(text.replaceAll("\\s+", ""))
            .as("%s of %s", output.getKey(), account.getValue())
            .contains(account.getValue());
        assertThat(text)
            .as("%s: no masked trust account label", output.getKey())
            .doesNotContain(MASK);
      }
    }
  }

  // --- the scope guard: every other surface stays masked -----------------------------------------

  @Test
  void trustAccountList_staysMasked() throws Exception {
    String list =
        body(get("/api/trust-accounts").with(firm.firm().owner()), StandardCharsets.UTF_8);
    assertThat(list).contains("5678").contains("5432");
    assertThat(list).doesNotContain(NUMBER_A).doesNotContain(NUMBER_B).doesNotContain(NUMBER_I3);
  }

  @Test
  void standaloneReceiptsAndPayments_staysMasked() throws Exception {
    var rp = new LinkedHashMap<String, Object>();
    rp.put("dateFrom", "2025-07-01");
    rp.put("dateTo", FYE);
    for (var account : List.of("", a.toString())) {
      rp.put("trust_account_id", account);
      String run =
          body(
              post("/api/report-definitions/trust-receipts-payments/execute")
                  .with(firm.firm().owner())
                  .contentType(MediaType.APPLICATION_JSON)
                  .content(executeBody(rp)),
              StandardCharsets.UTF_8);
      String csv =
          body(
              withParams(get("/api/report-definitions/trust-receipts-payments/export/csv"), rp)
                  .with(firm.firm().owner()),
              StandardCharsets.UTF_8);
      for (var text : List.of(run, csv)) {
        assertThat(text).as("R&P " + account).contains("Auditor Trust A · " + MASK + "5678");
        assertThat(text).as("R&P " + account).doesNotContain(NUMBER_A).doesNotContain(NUMBER_B);
      }
    }
  }

  // --- helpers ---------------------------------------------------------------------------------

  /** The pack's on-screen run (JSON), CSV, HTML preview and PDF text, for {@code params}. */
  private Map<String, String> outputs(Map<String, Object> params) throws Exception {
    var outputs = new LinkedHashMap<String, String>();
    outputs.put(
        "run",
        body(
            post("/api/report-definitions/" + SECTION_35 + "/execute")
                .with(firm.firm().owner())
                .contentType(MediaType.APPLICATION_JSON)
                .content(executeBody(params)),
            StandardCharsets.UTF_8));
    outputs.put(
        "csv",
        body(
            withParams(get("/api/report-definitions/" + SECTION_35 + "/export/csv"), params)
                .with(firm.firm().owner()),
            StandardCharsets.UTF_8));
    outputs.put(
        "preview",
        body(
            withParams(get("/api/report-definitions/" + SECTION_35 + "/preview"), params)
                .with(firm.firm().owner()),
            StandardCharsets.UTF_8));
    byte[] pdf =
        mockMvc
            .perform(
                withParams(get("/api/report-definitions/" + SECTION_35 + "/export/pdf"), params)
                    .with(firm.firm().owner()))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsByteArray();
    outputs.put("pdf", pdfText(pdf));
    return outputs;
  }

  private String body(MockHttpServletRequestBuilder request, java.nio.charset.Charset charset)
      throws Exception {
    return mockMvc
        .perform(request)
        .andExpect(status().isOk())
        .andReturn()
        .getResponse()
        .getContentAsString(charset);
  }

  /** As the runner sends them: an absent account is the empty string. */
  private static Map<String, Object> params(UUID account) {
    var params = new LinkedHashMap<String, Object>();
    params.put("trust_account_id", account == null ? "" : account.toString());
    params.put("financial_year_end", FYE);
    return params;
  }

  private static String executeBody(Map<String, Object> params) {
    var parameters =
        params.entrySet().stream()
            .map(e -> "\"" + e.getKey() + "\":\"" + e.getValue() + "\"")
            .collect(Collectors.joining(","));
    return "{\"parameters\":{" + parameters + "},\"page\":0,\"size\":50}";
  }

  private static MockHttpServletRequestBuilder withParams(
      MockHttpServletRequestBuilder request, Map<String, Object> params) {
    params.forEach((k, v) -> request.param(k, String.valueOf(v)));
    return request;
  }

  private static String pdfText(byte[] pdf) {
    try (var doc = Loader.loadPDF(pdf)) {
      return new PDFTextStripper().getText(doc);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  private static String oneLine(String text) {
    return text.replaceAll("\\s+", " ");
  }

  private static void write(String name, String text) {
    try {
      Files.createDirectories(ARTEFACTS);
      Files.writeString(ARTEFACTS.resolve(name), text, StandardCharsets.UTF_8);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }
}
