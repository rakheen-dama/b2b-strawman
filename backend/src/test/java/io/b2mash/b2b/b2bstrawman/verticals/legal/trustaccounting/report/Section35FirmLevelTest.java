package io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.report;

import static io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.report.ReportFirms.FULL_NUMBER;
import static io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.report.ReportFirms.label;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.b2mash.b2b.b2bstrawman.TestcontainersConfiguration;
import io.b2mash.b2b.b2bstrawman.exception.ResourceNotFoundException;
import io.b2mash.b2b.b2bstrawman.provisioning.TenantProvisioningService;
import io.b2mash.b2b.b2bstrawman.reporting.ReportRenderingService;
import io.b2mash.b2b.b2bstrawman.reporting.ReportResult;
import io.b2mash.b2b.b2bstrawman.testutil.TrustBooksFixture;
import io.b2mash.b2b.b2bstrawman.testutil.TrustBooksFixture.Client;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.InvestmentBasis;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Phase 95 682A (§20.3.10, FD-7, AC-7/AC-8/AC-9/AC-12): the Section 35 data pack with no account is
 * the firm's pack — parts (1), (3) and (6) once per in-scope banking account under the part's name
 * and the account label; part (2) the firm-wide Rule 54.15 list with the closing comparison (X3);
 * part (4) firm-wide by section, each investment once; part (5) one schedule block per account;
 * part (7) once. With an account the pack is the one {@code main} printed (golden, P-13).
 *
 * <p>P-10: until 683A fixes the firm-wide list's scope, this firm has no closed account.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class Section35FirmLevelTest {

  private static final String FYE = "2026-06-30";
  private static final String DASH = " — ";

  @Autowired private MockMvc mockMvc;
  @Autowired private TenantProvisioningService provisioningService;
  @Autowired private TrustBooksFixture fixture;
  @Autowired private Section35DataPackQuery query;
  @Autowired private ClientTrustBalancesQuery clientBalancesQuery;
  @Autowired private ReportRenderingService renderingService;

  private ReportFirms.Books firm;
  private UUID a;
  private UUID b;
  private UUID i3;
  private UUID i4;
  private UUID investmentFromA;
  private UUID investmentFromB;
  private UUID firmInvestment;

  private ReportFirms.Books foreign;
  private UUID x;

  /**
   * A (primary) and B (GENERAL); section 86(4) account I4 holding one investment funded from A and
   * one from B; section 86(3) account I3 holding the firm's placement from B. No closed account
   * (P-10).
   */
  @BeforeAll
  void firms() throws Exception {
    firm = ReportFirms.books(mockMvc, provisioningService, fixture, "org_s35fl_firm");
    var tenant = firm.tenant();
    a = firm.firm().account("Account A", "GENERAL", true, "2026-01-01");
    b = firm.firm().account("Account B", "GENERAL", null, "2026-01-01");
    i4 =
        ReportFirms.investmentAccount(
            mockMvc, firm, "Investment I4", "77000004444", InvestmentBasis.CLIENT_INSTRUCTION);
    i3 =
        ReportFirms.investmentAccount(
            mockMvc, firm, "Investment I3", "77000003333", InvestmentBasis.FIRM_DISCRETION);
    Client one = tenant.newClient("s35fl one");
    Client two = tenant.newClient("s35fl two");
    tenant.deposit(a, one, "5000.00", LocalDate.of(2026, 3, 1));
    tenant.deposit(a, two, "1200.00", LocalDate.of(2026, 3, 2));
    tenant.deposit(b, two, "3000.00", LocalDate.of(2026, 3, 4));
    ReportFirms.pay(firm, a, one, "800.00", LocalDate.of(2026, 3, 5));
    investmentFromA = ReportFirms.place(firm, a, i4, one, "1000.00", LocalDate.of(2026, 3, 6));
    investmentFromB = ReportFirms.place(firm, b, i4, two, "500.00", LocalDate.of(2026, 3, 7));
    firmInvestment = ReportFirms.place(firm, b, i3, null, "600.00", LocalDate.of(2026, 3, 8));

    foreign = ReportFirms.books(mockMvc, provisioningService, fixture, "org_s35fl_foreign");
    x = foreign.firm().account("Foreign X", "GENERAL", true, "2026-01-01");
    foreign.tenant().deposit(x, foreign.tenant().newClient("s35fl foreign"), "99.00");
  }

  // --- characterisation (P-13, golden from main) ----------------------------------------------

  /** AC-7: with an account the pack's rows and summary, CSV and PDF-path HTML are main's. */
  @Test
  void withAnAccount_outputUnchanged() throws Exception {
    var golden = ReportFirms.golden(mockMvc, provisioningService, fixture, "org_s35fl_golden");
    var params = params(golden.a());
    var tenant = golden.books().tenant();
    var definition = TrustReportPackSeeder.shipped("section-35-data-pack");
    var result = tenant.read(() -> query.executeAll(params));
    var names = golden.names();

    ReportGolden.assertGolden(
        "s35-single.txt",
        names.apply(
            ReportGolden.canonical(
                ReportGolden.withoutAccountLabel(result, label("Trust Account A")))));
    ReportGolden.assertGolden(
        "s35-single.csv", names.apply(ReportGolden.csv(csv(golden.books(), result, params))));
    String html = tenant.read(() -> renderingService.renderHtml(definition, result, params));
    ReportGolden.assertGolden("s35-single.html.txt", names.apply(ReportGolden.html(html)));
    ReportGolden.failIfUpdating();
  }

  /** HB-11 as today: another firm's account id is not found (404). */
  @Test
  void foreignAccountId_isNotFound_asToday() {
    assertThatThrownBy(() -> run(params(x))).isInstanceOf(ResourceNotFoundException.class);
  }

  // --- the firm's pack ------------------------------------------------------------------------

  /** The parts in order: (1) per account, (2), (3) per account, (4), (5), (6) per account, (7). */
  @Test
  void firmLevel_sectionsInPartOrder_perAccountPartsUnderTheAccountLabel() {
    var names = sections(run(params(null))).stream().map(s -> s.get("sectionName")).toList();
    String la = label("Account A");
    String lb = label("Account B");
    assertThat(names)
        .containsExactly(
            Section35DataPackQuery.RECEIPTS_PAYMENTS_SECTION + DASH + la,
            Section35DataPackQuery.RECEIPTS_PAYMENTS_SECTION + DASH + lb,
            Section35DataPackQuery.CREDITORS_SECTION,
            Section35DataPackQuery.RECONCILIATION_SECTION + DASH + la,
            Section35DataPackQuery.RECONCILIATION_SECTION + DASH + lb,
            Section35DataPackQuery.S86_3_SECTION,
            Section35DataPackQuery.S86_4_SECTION,
            Section35DataPackQuery.SCHEDULE_SECTION,
            Section35DataPackQuery.SWEEPS_SECTION + DASH + la,
            Section35DataPackQuery.UNMATCHED_SWEEPS_SECTION + DASH + la,
            Section35DataPackQuery.SWEEPS_SECTION + DASH + lb,
            Section35DataPackQuery.UNMATCHED_SWEEPS_SECTION + DASH + lb,
            Section35DataPackQuery.LEDGER_STATEMENTS_SECTION);
  }

  /** AC-8: each account's parts (1), (3), (6) are exactly that account's own pack's parts. */
  @Test
  void firmLevel_perAccountParts_equalTheAccountsOwnPack() {
    var pack = run(params(null));
    for (var account : List.of(a, b)) {
      String suffix = DASH + label(account.equals(a) ? "Account A" : "Account B");
      var own = run(params(account));
      for (var part :
          List.of(
              Section35DataPackQuery.RECEIPTS_PAYMENTS_SECTION,
              Section35DataPackQuery.RECONCILIATION_SECTION,
              Section35DataPackQuery.SWEEPS_SECTION,
              Section35DataPackQuery.UNMATCHED_SWEEPS_SECTION)) {
        assertThat(lines(pack, part + suffix)).as(part + suffix).isEqualTo(lines(own, part));
        var meta = new LinkedHashMap<>(section(pack, part + suffix));
        var ownMeta = new LinkedHashMap<>(section(own, part));
        meta.remove("sectionName");
        ownMeta.remove("sectionName");
        assertThat(meta).as("summary of " + part + suffix).isEqualTo(ownMeta);
      }
    }
    assertThat(
            lines(
                pack, Section35DataPackQuery.RECEIPTS_PAYMENTS_SECTION + DASH + label("Account A")))
        .isNotEmpty();
  }

  /**
   * AC-8 / X3: part (2) is the firm-wide Rule 54.15 list, then the closing comparison "Trust
   * creditors, all accounts" against "Trust banking accounts and investment accounts", and the
   * "Difference" between them; the comparison is never added into the Total.
   */
  @Test
  void firmLevel_creditorsAreTheFirmWideList_withTheClosingComparison() {
    var pack = run(params(null));
    var firmList =
        firm.tenant().read(() -> clientBalancesQuery.executeAll(Map.of("asOfDate", FYE)));
    var part =
        pack.rows().stream()
            .filter(r -> Section35DataPackQuery.CREDITORS_SECTION.equals(r.get("_section")))
            .toList();
    var listRows =
        part.stream()
            .filter(r -> r.get("_total") == null)
            .filter(r -> r.get("_comparison") == null)
            .toList();
    assertThat(listRows)
        .extracting(r -> r.get("clientName"))
        .containsExactlyElementsOf(firmList.rows().stream().map(r -> r.get("clientName")).toList());
    assertThat(listRows)
        .extracting(r -> r.get("amount"))
        .containsExactlyElementsOf(firmList.rows().stream().map(r -> r.get("balance")).toList());

    var s = firmList.summary();
    var creditors = (BigDecimal) s.get("creditorTotal");
    var held = ((BigDecimal) s.get("bankTotal")).add((BigDecimal) s.get("investmentAccountTotal"));
    var tail = part.subList(part.size() - 4, part.size());
    assertThat(tail.get(0).get("label")).isEqualTo("Total");
    assertThat(tail.subList(1, 4))
        .extracting(r -> r.get("label"))
        .containsExactly(
            "Trust creditors, all accounts",
            "Trust banking accounts and investment accounts",
            "Difference");
    assertThat((BigDecimal) tail.get(1).get("amount")).isEqualByComparingTo(creditors);
    assertThat((BigDecimal) tail.get(2).get("amount")).isEqualByComparingTo(held);
    assertThat((BigDecimal) tail.get(3).get("amount"))
        .isEqualByComparingTo(creditors.subtract(held))
        .isEqualByComparingTo((BigDecimal) s.get("difference"));
    assertThat((BigDecimal) tail.get(0).get("amount"))
        .as("the Total is the list's, never the comparison's")
        .isEqualByComparingTo(
            listRows.stream()
                .map(r -> (BigDecimal) r.get("amount"))
                .reduce(BigDecimal.ZERO, BigDecimal::add));
    assertThat((BigDecimal) pack.summary().get("totalTrustBalanceAtYearEnd"))
        .isEqualByComparingTo((BigDecimal) s.get("totalTrustBalance"));
    // the firm-level note names each account's source with its label
    assertThat((String) section(pack, Section35DataPackQuery.CREDITORS_SECTION).get("note"))
        .contains(label("Account A") + ": ")
        .contains(label("Account B") + ": ");
  }

  /** AC-8: part (4) firm-wide, by section, each investment once. */
  @Test
  void firmLevel_investmentsFirmWide_bySection_eachOnce() {
    var pack = run(params(null));
    assertThat(investments(pack, Section35DataPackQuery.S86_4_SECTION))
        .containsExactlyInAnyOrder(investmentFromA, investmentFromB);
    assertThat(investments(pack, Section35DataPackQuery.S86_3_SECTION))
        .containsExactly(firmInvestment);
    assertThat(section(pack, Section35DataPackQuery.S86_4_SECTION).get("investmentCount"))
        .isEqualTo(2);
  }

  /** AC-8: part (5) one block per account — the banking accounts and the investment accounts. */
  @Test
  @SuppressWarnings("unchecked")
  void firmLevel_scheduleIsOneBlockPerAccount_rowsNamedWithTheLabel() {
    var pack = run(params(null));
    var schedule = section(pack, Section35DataPackQuery.SCHEDULE_SECTION);
    var blocks = (List<Map<String, Object>>) schedule.get("blocks");
    assertThat(blocks)
        .extracting(bl -> bl.get("trustAccountId"))
        .containsExactlyInAnyOrder(a, b, i3, i4);
    var rows =
        pack.rows().stream()
            .filter(r -> Section35DataPackQuery.SCHEDULE_SECTION.equals(r.get("_section")))
            .filter(r -> a.equals(r.get("trustAccountId")))
            .toList();
    assertThat(rows)
        .isNotEmpty()
        .allSatisfy(r -> assertThat((String) r.get("label")).startsWith(label("Account A") + DASH));
  }

  /** AC-12 / HB-10: the PDF path and the CSV print the firm's pack, masked, no raw code. */
  @Test
  void firmLevel_pdfAndCsvRender() throws Exception {
    var params = params(null);
    var definition = TrustReportPackSeeder.shipped("section-35-data-pack");
    var result = run(params);
    String html = firm.tenant().read(() -> renderingService.renderHtml(definition, result, params));
    assertThat(html)
        .contains("Trust Receipts &amp; Payments" + DASH + label("Account A"))
        .contains("Trust Receipts &amp; Payments" + DASH + label("Account B"))
        .contains("Trust creditors, all accounts")
        .contains("Trust banking accounts and investment accounts")
        .contains("Difference")
        .contains(TrustReportWords.TRUST_ASSETS_NOTE)
        .doesNotContain("${")
        .doesNotContain(FULL_NUMBER);
    assertThat(firm.tenant().read(() -> renderingService.renderPdf(definition, result, params)))
        .isNotEmpty();
    String csv = csv(firm, result, params);
    assertThat(csv)
        .contains("Trust creditors, all accounts")
        .contains(Section35DataPackQuery.RECEIPTS_PAYMENTS_SECTION + DASH + label("Account B"))
        .doesNotContain(FULL_NUMBER);
  }

  /** HB-11: the firm's pack is this firm's accounts only. */
  @Test
  @SuppressWarnings("unchecked")
  void firmLevel_neverAnotherFirmsAccount() {
    var pack = run(params(null));
    assertThat((List<Map<String, Object>>) pack.summary().get("accounts"))
        .extracting(m -> m.get("trustAccountId"))
        .containsExactly(a, b);
    assertThat(pack.rows().toString() + pack.summary()).doesNotContain(x.toString());
    var foreignPack = foreign.tenant().read(() -> query.executeAll(params(null)));
    assertThat((List<Map<String, Object>>) foreignPack.summary().get("accounts"))
        .extracting(m -> m.get("trustAccountId"))
        .containsExactly(x);
  }

  // --- helpers ------------------------------------------------------------------------------

  private ReportResult run(Map<String, Object> params) {
    return firm.tenant().read(() -> query.executeAll(params));
  }

  /** As the runner sends them: an absent account is the empty string. */
  private static Map<String, Object> params(UUID account) {
    var params = new LinkedHashMap<String, Object>();
    params.put("trust_account_id", account == null ? "" : account.toString());
    params.put("financial_year_end", FYE);
    return params;
  }

  @SuppressWarnings("unchecked")
  private static List<Map<String, Object>> sections(ReportResult pack) {
    return (List<Map<String, Object>>) pack.summary().get("sections");
  }

  private static Map<String, Object> section(ReportResult pack, String name) {
    return sections(pack).stream()
        .filter(s -> name.equals(s.get("sectionName")))
        .findFirst()
        .orElseThrow(() -> new AssertionError("no section " + name));
  }

  /** A part's printed lines: label and amount, the Total marked. */
  private static List<String> lines(ReportResult pack, String section) {
    return pack.rows().stream()
        .filter(r -> section.equals(r.get("_section")))
        .map(
            r ->
                r.get("label")
                    + " | "
                    + r.get("amount")
                    + (r.get("_total") != null ? " | total" : ""))
        .toList();
  }

  private static List<Object> investments(ReportResult pack, String section) {
    return pack.rows().stream()
        .filter(r -> section.equals(r.get("_section")))
        .filter(r -> r.get("_total") == null)
        .map(r -> r.get(InvestmentRegisterQuery.INVESTMENT_ID))
        .toList();
  }

  private String csv(ReportFirms.Books books, ReportResult result, Map<String, Object> params) {
    var definition = TrustReportPackSeeder.shipped("section-35-data-pack");
    var out = new ByteArrayOutputStream();
    books
        .tenant()
        .read(
            () -> {
              try {
                renderingService.writeCsv(definition, result, params, out);
              } catch (IOException e) {
                throw new IllegalStateException(e);
              }
              return null;
            });
    return out.toString(StandardCharsets.UTF_8);
  }
}
