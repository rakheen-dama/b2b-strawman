package io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.report;

import static io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.report.ReportFirms.FULL_NUMBER;
import static io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.report.ReportFirms.label;
import static org.assertj.core.api.Assertions.assertThat;

import io.b2mash.b2b.b2bstrawman.TestcontainersConfiguration;
import io.b2mash.b2b.b2bstrawman.provisioning.TenantProvisioningService;
import io.b2mash.b2b.b2bstrawman.reporting.ReportRenderingService;
import io.b2mash.b2b.b2bstrawman.reporting.ReportResult;
import io.b2mash.b2b.b2bstrawman.testutil.TrustBooksFixture;
import io.b2mash.b2b.b2bstrawman.testutil.TrustBooksFixture.Client;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.InvestmentBasis;
import java.io.ByteArrayOutputStream;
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
 * Phase 95 682A (§20.3.10, FD-7, AC-5/AC-6/AC-9): Receipts &amp; Payments for "All banking
 * accounts" — one block per in-scope banking account (ACTIVE, or closed on or after the period
 * start, or with a posted row in the period), in the product's one account order (D-3), each block
 * exactly that account's own journal (its own running balance, its own take-on brought-forward
 * line), the blocks' totals and the grand total. With an account the report is the one {@code main}
 * printed (golden, P-13), plus the C-1 {@code accountLabel} key.
 *
 * <p>Each firm is provisioned on its own: the firm-wide mode reads every account of the firm.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ReceiptsPaymentsAllAccountsTest {

  private static final String FROM = "2026-02-01";
  private static final String TO = "2026-03-31";
  private static final LocalDate CUTOVER = LocalDate.of(2026, 2, 28);

  @Autowired private MockMvc mockMvc;
  @Autowired private TenantProvisioningService provisioningService;
  @Autowired private TrustBooksFixture fixture;
  @Autowired private TrustReceiptsPaymentsQuery query;
  @Autowired private ReportRenderingService renderingService;

  /** The firm of the firm-wide cases. */
  private ReportFirms.Books firm;

  private UUID a;
  private UUID b;
  private UUID c;
  private UUID d;
  private UUID i;

  /** Another firm, for isolation. */
  private ReportFirms.Books foreign;

  private UUID x;

  /**
   * A (primary, GENERAL, opened 1 Jan 2026), D (GENERAL, opened 1 Dec 2025, taken on at 28 Feb
   * 2026), B (SECTION_86, opened 15 Jan 2026), section 86(4) investment account I funded from A,
   * and C (GENERAL) used in March and closed. Order (D-3): A, D, B, then the closed C.
   */
  @BeforeAll
  void firms() throws Exception {
    firm = ReportFirms.books(mockMvc, provisioningService, fixture, "org_rpaa_firm");
    var tenant = firm.tenant();
    a = firm.firm().account("Account A", "GENERAL", true, "2026-01-01");
    d = firm.firm().account("Account D", "GENERAL", null, "2025-12-01");
    b = firm.firm().account("Account B", "SECTION_86", null, "2026-01-15");
    c = firm.firm().account("Account C", "GENERAL", null, "2026-01-01");
    i =
        ReportFirms.investmentAccount(
            mockMvc, firm, "Investment I", "77000001234", InvestmentBasis.CLIENT_INSTRUCTION);
    Client one = tenant.newClient("rpaa one");
    Client two = tenant.newClient("rpaa two");

    ReportFirms.takeOn(firm, d, two, "2000.00", CUTOVER);
    tenant.deposit(a, one, "5000.00", LocalDate.of(2026, 3, 1));
    tenant.deposit(a, two, "1200.00", LocalDate.of(2026, 3, 2));
    tenant.deposit(c, one, "400.00", LocalDate.of(2026, 3, 2));
    tenant.deposit(d, one, "300.00", LocalDate.of(2026, 3, 3));
    tenant.deposit(b, two, "700.00", LocalDate.of(2026, 3, 4));
    ReportFirms.pay(firm, a, one, "800.00", LocalDate.of(2026, 3, 5));
    ReportFirms.place(firm, a, i, one, "1000.00", LocalDate.of(2026, 3, 6));
    ReportFirms.pay(firm, c, one, "400.00", LocalDate.of(2026, 3, 20));
    firm.firm().close(c).andReturn();
    assertThat(statusOf(c)).as("precondition: C is closed").isEqualTo("CLOSED");

    foreign = ReportFirms.books(mockMvc, provisioningService, fixture, "org_rpaa_foreign");
    x = foreign.firm().account("Foreign X", "GENERAL", true, "2026-01-01");
    foreign.tenant().deposit(x, foreign.tenant().newClient("rpaa foreign"), "99.00");
  }

  // --- characterisation (P-13, golden from main) ----------------------------------------------

  /**
   * AC-5: with an account the rows and summary, the PDF-path HTML and the CSV are main's, except
   * the one C-1 key ({@code accountLabel}, and the CSV's "Trust Account" column) naming the
   * account.
   */
  @Test
  void withAnAccount_outputUnchanged() throws Exception {
    var golden = ReportFirms.golden(mockMvc, provisioningService, fixture, "org_rpaa_golden");
    var params = params(golden.a(), "2026-03-01", "2026-03-31");
    var definition = TrustReportPackSeeder.shipped("trust-receipts-payments");
    var tenant = golden.books().tenant();
    var result = tenant.read(() -> query.executeAll(params));
    var labelA = label("Trust Account A");

    var names = golden.names();
    ReportGolden.assertGolden(
        "rp-single.txt",
        names.apply(ReportGolden.canonical(ReportGolden.withoutAccountLabel(result, labelA))));
    String html = tenant.read(() -> renderingService.renderHtml(definition, result, params));
    ReportGolden.assertGolden("rp-single.html.txt", names.apply(ReportGolden.html(html)));
    ReportGolden.assertGolden(
        "rp-single.csv",
        names.apply(
            ReportGolden.csv(ReportGolden.withoutAccountColumn(csv(golden, params), labelA))));
    ReportGolden.failIfUpdating();
  }

  /** C-1: every per-account row names its account with the shared, masked label. */
  @Test
  void withAnAccount_everyRowNamesItsAccount() {
    var result = run(params(a, FROM, TO));
    assertThat(result.rows()).isNotEmpty();
    assertThat(result.rows())
        .allSatisfy(r -> assertThat(r.get("accountLabel")).isEqualTo(label("Account A")));
    assertThat(result.summary()).doesNotContainKey("blocks");
  }

  /** HB-11 as today: another firm's account id is not an error, and lists nothing. */
  @Test
  void foreignAccountId_listsNothing_asToday() {
    var result = run(params(x, FROM, TO));
    assertThat(result.rows()).isEmpty();
    assertThat((BigDecimal) result.summary().get("totalReceipts")).isEqualByComparingTo("0");
  }

  // --- All banking accounts ----------------------------------------------------------------

  /**
   * AC-6: one block per banking account in scope, in the account order (D-3); each block equals the
   * account's own report; the grand total is the sum of the blocks; never the investment account; a
   * closed account used in the period is a block.
   */
  @Test
  void allBankingAccounts_oneBlockPerAccount_inTheAccountOrder_grandTotalIsTheSum() {
    var all = run(params(null, FROM, TO));
    var blocks = blocks(all);

    assertThat(blocks)
        .extracting(bl -> bl.get("trustAccountId"))
        .as("A primary, then by opened date (D, B), the closed C last; never I")
        .containsExactly(a, d, b, c)
        .doesNotContain(i, x);
    assertThat(blocks)
        .extracting(bl -> bl.get("accountLabel"))
        .containsExactly(
            label("Account A"), label("Account D"), label("Account B"), label("Account C"));

    BigDecimal receipts = BigDecimal.ZERO;
    BigDecimal payments = BigDecimal.ZERO;
    int count = 0;
    for (var block : blocks) {
      var own = run(params((UUID) block.get("trustAccountId"), FROM, TO)).summary();
      for (var key : List.of("totalReceipts", "totalPayments", "netMovement")) {
        assertThat((BigDecimal) block.get(key))
            .as("%s of %s", key, block.get("accountLabel"))
            .isEqualByComparingTo((BigDecimal) own.get(key));
      }
      assertThat(block.get("transactionCount")).isEqualTo(own.get("transactionCount"));
      assertThat(block.get("headings")).isEqualTo(own.get("headings"));
      receipts = receipts.add((BigDecimal) block.get("totalReceipts"));
      payments = payments.add((BigDecimal) block.get("totalPayments"));
      count += (Integer) block.get("transactionCount");
    }
    var s = all.summary();
    assertThat((BigDecimal) s.get("totalReceipts")).isEqualByComparingTo(receipts);
    assertThat((BigDecimal) s.get("totalPayments")).isEqualByComparingTo(payments);
    assertThat((BigDecimal) s.get("netMovement")).isEqualByComparingTo(receipts.subtract(payments));
    assertThat(s.get("transactionCount")).isEqualTo(count);
    // the figures: A 6 200 in, 800 + 1 000 out; D 300 in (its 2 000 take-on is brought forward,
    // not a receipt); B 700 in; C 400 in, 400 out
    assertThat((BigDecimal) s.get("totalReceipts")).isEqualByComparingTo("7600.00");
    assertThat((BigDecimal) s.get("totalPayments")).isEqualByComparingTo("2200.00");
    assertThat(s.get("transactionCount")).isEqualTo(8);
    assertThat(s.get("scopeNote")).isEqualTo(TrustReportWords.TRUST_ASSETS_NOTE);
  }

  /**
   * AC-6: the rows are the blocks' rows in block order, each block its account's own journal — its
   * running balance starts again, and only D's block carries D's brought-forward line.
   */
  @Test
  void allBankingAccounts_eachBlockIsTheAccountsOwnJournal_broughtForwardInItsBlockOnly() {
    var all = run(params(null, FROM, TO));
    var expected = new java.util.ArrayList<Map<String, Object>>();
    for (var account : List.of(a, d, b, c)) {
      for (var row : run(params(account, FROM, TO)).rows()) {
        var withId = new LinkedHashMap<String, Object>(row);
        withId.put("trustAccountId", account);
        expected.add(withId);
      }
    }
    assertThat(all.rows()).containsExactlyElementsOf(expected);

    var broughtForward =
        all.rows().stream().filter(TrustReceiptsPaymentsQuery::isBroughtForward).toList();
    assertThat(broughtForward)
        .singleElement()
        .satisfies(r -> assertThat(r.get("trustAccountId")).isEqualTo(d));
    var dRows = all.rows().stream().filter(r -> d.equals(r.get("trustAccountId"))).toList();
    assertThat((BigDecimal) dRows.get(0).get("balance")).isEqualByComparingTo("2000.00");
    assertThat((BigDecimal) dRows.get(1).get("balance")).isEqualByComparingTo("2300.00");
    var bRows = all.rows().stream().filter(r -> b.equals(r.get("trustAccountId"))).toList();
    assertThat((BigDecimal) bRows.getFirst().get("balance"))
        .as("the running balance starts again in each block")
        .isEqualByComparingTo("700.00");

    // one block with a brought-forward line: the top-level figure and note are that block's
    var dBlock = blocks(all).get(1);
    assertThat((BigDecimal) dBlock.get("broughtForward")).isEqualByComparingTo("2000.00");
    assertThat(dBlock.get("broughtForwardNote"))
        .isEqualTo(TrustReceiptsPaymentsQuery.broughtForwardNote(CUTOVER));
    assertThat((BigDecimal) all.summary().get("broughtForward")).isEqualByComparingTo("2000.00");
    assertThat(all.summary().get("broughtForwardNote")).isEqualTo(dBlock.get("broughtForwardNote"));
    assertThat(blocks(all).get(0)).doesNotContainKey("broughtForward");
  }

  /**
   * In-scope rule: a period after C was closed (no posting in it) leaves C out; the open banking
   * accounts are blocks even when they have nothing in the period; I never.
   */
  @Test
  void allBankingAccounts_closedBeforeThePeriod_isNotABlock() {
    var today = firm.tenant().today();
    var all = run(params(null, today.plusDays(1).toString(), today.plusDays(31).toString()));
    assertThat(blocks(all)).extracting(bl -> bl.get("trustAccountId")).containsExactly(a, d, b);
    assertThat(all.rows()).isEmpty();
    assertThat((BigDecimal) all.summary().get("totalReceipts")).isEqualByComparingTo("0");
  }

  /** HB-10: every row names its account with the masked label; no full number anywhere. */
  @Test
  void allBankingAccounts_rowsNameTheirAccount_masked() {
    var all = run(params(null, FROM, TO));
    var labels = Map.of(a, "Account A", d, "Account D", b, "Account B", c, "Account C");
    assertThat(all.rows())
        .allSatisfy(
            r ->
                assertThat(r.get("accountLabel"))
                    .isEqualTo(label(labels.get((UUID) r.get("trustAccountId")))));
    assertThat(all.rows().toString() + all.summary())
        .contains("••••4821")
        .doesNotContain(FULL_NUMBER);
  }

  /**
   * AC-12: the PDF path prints one heading per account, each block's rows and totals, and the grand
   * total under "All banking accounts"; the CSV's first column names each row's account.
   */
  @Test
  void allBankingAccounts_pdfAndCsvRender() throws Exception {
    var params = params(null, FROM, TO);
    var definition = TrustReportPackSeeder.shipped("trust-receipts-payments");
    var result = run(params);
    String html = firm.tenant().read(() -> renderingService.renderHtml(definition, result, params));
    assertThat(html)
        .contains("<h2>" + label("Account A") + "</h2>")
        .contains("<h2>" + label("Account D") + "</h2>")
        .contains("<h2>" + label("Account B") + "</h2>")
        .contains("<h2>" + label("Account C") + "</h2>")
        .contains("<h2>All banking accounts</h2>")
        .contains("R 7 600,00")
        .contains("R 2 200,00")
        .contains(TrustReportWords.TRUST_ASSETS_NOTE)
        .doesNotContain("${")
        .doesNotContain(FULL_NUMBER);
    assertThat(firm.tenant().read(() -> renderingService.renderPdf(definition, result, params)))
        .isNotEmpty();

    var out = new ByteArrayOutputStream();
    firm.tenant()
        .read(
            () -> {
              try {
                renderingService.writeCsv(definition, result, params, out);
              } catch (java.io.IOException e) {
                throw new IllegalStateException(e);
              }
              return null;
            });
    var lines = out.toString(StandardCharsets.UTF_8).split("\n");
    assertThat(lines[3]).startsWith("Trust Account,Date,");
    assertThat(List.of(lines).subList(4, lines.length))
        .hasSize(all(result))
        .allSatisfy(l -> assertThat(l).startsWith("Account ").contains(" · ••••4821,"));
    assertThat(out.toString(StandardCharsets.UTF_8)).doesNotContain(FULL_NUMBER);
  }

  /** HB-11: the firm-wide mode reads this firm's accounts only. */
  @Test
  void allBankingAccounts_neverAnotherFirmsAccount() {
    var foreignAll = foreign.tenant().read(() -> query.executeAll(params(null, FROM, TO)));
    assertThat(blocks(foreignAll)).extracting(bl -> bl.get("trustAccountId")).containsExactly(x);
    assertThat(blocks(run(params(null, FROM, TO))))
        .extracting(bl -> bl.get("trustAccountId"))
        .doesNotContain(x);
  }

  // --- helpers ------------------------------------------------------------------------------

  private static int all(ReportResult result) {
    return result.rows().size();
  }

  private ReportResult run(Map<String, Object> params) {
    return firm.tenant().read(() -> query.executeAll(params));
  }

  @SuppressWarnings("unchecked")
  private static List<Map<String, Object>> blocks(ReportResult result) {
    return (List<Map<String, Object>>) result.summary().get("blocks");
  }

  /** The parameters as the runner sends them: an absent account is the empty string. */
  private static Map<String, Object> params(UUID account, String from, String to) {
    var params = new LinkedHashMap<String, Object>();
    params.put("trust_account_id", account == null ? "" : account.toString());
    params.put("dateFrom", from);
    params.put("dateTo", to);
    return params;
  }

  private String csv(ReportFirms.Golden golden, Map<String, Object> params) {
    var definition = TrustReportPackSeeder.shipped("trust-receipts-payments");
    var out = new ByteArrayOutputStream();
    golden
        .books()
        .tenant()
        .read(
            () -> {
              try {
                renderingService.writeCsv(definition, query.executeAll(params), params, out);
              } catch (java.io.IOException e) {
                throw new IllegalStateException(e);
              }
              return null;
            });
    return out.toString(StandardCharsets.UTF_8);
  }

  private String statusOf(UUID account) {
    try {
      var body = firm.firm().account(account).andReturn().getResponse().getContentAsString();
      return com.jayway.jsonpath.JsonPath.read(body, "$.status");
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }
}
