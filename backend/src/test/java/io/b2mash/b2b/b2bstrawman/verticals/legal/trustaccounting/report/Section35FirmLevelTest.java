package io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.report;

import static io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.report.ReportFirms.FULL_NUMBER;
import static io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.report.ReportFirms.fullLabel;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import io.b2mash.b2b.b2bstrawman.TestcontainersConfiguration;
import io.b2mash.b2b.b2bstrawman.exception.ResourceNotFoundException;
import io.b2mash.b2b.b2bstrawman.provisioning.TenantProvisioningService;
import io.b2mash.b2b.b2bstrawman.reporting.ReportRenderingService;
import io.b2mash.b2b.b2bstrawman.reporting.ReportResult;
import io.b2mash.b2b.b2bstrawman.testutil.TrustBooksFixture;
import io.b2mash.b2b.b2bstrawman.testutil.TrustBooksFixture.Client;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.InvestmentBasis;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.TrustAccountLabels;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.TrustAccountRepository;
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
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Phase 95 682A (§20.3.10, FD-7, AC-7/AC-8/AC-9/AC-12): the Section 35 data pack with no account is
 * the firm's pack — parts (1) and (3) once per in-scope banking account under the part's name and
 * the account label; part (2) the firm-wide Rule 54.15 list with the closing comparison (X3); part
 * (4) firm-wide by section, each investment once; part (5) one schedule block per account; part (6)
 * once per account of part (5), each sweep once (D-198); part (7) once. Equal labels are told apart
 * in the part names (D-199). With an account the pack is the one {@code main} printed (golden,
 * P-13).
 *
 * <p>P-10, re-pinned by 683A (AU-2): part (2) is the firm-wide list in its 683A scope, so an
 * account closed before the year-end month is not in it ({@link
 * #firmLevel_creditorsPart_leavesOutAnAccountClosedBeforeTheYearEndMonth}, a firm of its own; the
 * shared firm below has no closed account).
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
  @Autowired private TrustAccountRepository trustAccountRepository;
  @Autowired private JdbcTemplate jdbc;

  private ReportFirms.Books firm;
  private UUID a;
  private UUID b;
  private UUID i3;
  private UUID i4;
  private UUID investmentFromA;
  private UUID investmentFromB;
  private UUID firmInvestment;
  private UUID sweep;

  private ReportFirms.Books foreign;
  private UUID x;

  /**
   * A (primary) and B (GENERAL); section 86(4) account I4 holding one investment funded from A and
   * one from B; section 86(3) account I3 holding the firm's placement from B. No closed account
   * (the closed-account case has a firm of its own). Through the statement endpoints: I4's April
   * statement — gross interest on the investment from A, then the bank's debit of the Fund's 5%
   * recorded as a Fund sweep; A's June statement — an R 50 bank charge the cashbook does not have,
   * reconciled at the year end, so A's adjusted bank balance is R 50 below its cashbook and the
   * firm's closing Difference is R 50.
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

    var april =
        importStatement(
            firm,
            i4,
            "i4-april.csv",
            """
            FNB Trust Account Statement
            Date,Description,Amount,Balance,Reference
            01/04/2026,Opening Balance,0.00,1500.00,
            30/04/2026,Interest,100.00,1600.00,INT-APR
            30/04/2026,LPFF transfer,-5.00,1595.00,LPFF-APR
            """);
    record(
        firm,
        lineId(april, 1),
        "{\"classification\":\"INVESTMENT_INTEREST\",\"investmentId\":\"%s\",\"presentation\":\"GROSS\"}"
            .formatted(investmentFromA));
    sweep = record(firm, lineId(april, 2), "{\"classification\":\"FUND_SWEEP\"}");

    var june =
        importStatement(
            firm,
            a,
            "a-june.csv",
            """
            FNB Trust Account Statement
            Date,Description,Amount,Balance,Reference
            01/06/2026,Opening Balance,0.00,0.00,
            30/06/2026,Service fee,-50.00,-50.00,CHG-JUN
            """);
    reconcile(firm, a, LocalDate.parse(FYE), UUID.fromString(JsonPath.read(june, "$.id")));

    foreign = ReportFirms.books(mockMvc, provisioningService, fixture, "org_s35fl_foreign");
    x = foreign.firm().account("Foreign X", "GENERAL", true, "2026-01-01");
    foreign.tenant().deposit(x, foreign.tenant().newClient("s35fl foreign"), "99.00");
  }

  // --- characterisation (P-13, golden from main) ----------------------------------------------

  /**
   * AC-7: with an account the pack's rows and summary, CSV and PDF-path HTML are main's — except
   * FU-95-7d (founder ruling 2026-12-04): the schedule rows (part (5)) name the account by its full
   * label "{name} · {number}" (its name before), so the snapshots were re-taken for that change.
   */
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
                ReportGolden.withoutAccountLabel(result, fullLabel("Trust Account A")))));
    // FU-95-7b: the pack is confidential — its CSV and HTML carry the notice, the only difference
    // from main's output; removed (asserted) before the comparison
    ReportGolden.assertGolden(
        "s35-single.csv",
        names.apply(
            ReportGolden.csv(
                ReportGolden.csvWithoutConfidentialNotice(csv(golden.books(), result, params)))));
    String html = tenant.read(() -> renderingService.renderHtml(definition, result, params));
    ReportGolden.assertGolden(
        "s35-single.html.txt",
        names.apply(ReportGolden.html(ReportGolden.htmlWithoutConfidentialMarking(html))));
    ReportGolden.failIfUpdating();
  }

  /** HB-11 as today: another firm's account id is not found (404). */
  @Test
  void foreignAccountId_isNotFound_asToday() {
    assertThatThrownBy(() -> run(params(x))).isInstanceOf(ResourceNotFoundException.class);
  }

  // --- the firm's pack ------------------------------------------------------------------------

  /**
   * The parts in order: (1) per banking account, (2), (3) per banking account, (4), (5), (6) per
   * account of (5) — the banking accounts, then the investment accounts in the account order
   * (D-198) — and (7).
   */
  @Test
  void firmLevel_sectionsInPartOrder_perAccountPartsUnderTheAccountLabel() {
    var names = sections(run(params(null))).stream().map(s -> s.get("sectionName")).toList();
    String la = fullLabel("Account A");
    String lb = fullLabel("Account B");
    var investments =
        firm.tenant().read(() -> trustAccountRepository.findAllOrdered(true)).stream()
            .filter(acc -> acc.getId().equals(i3) || acc.getId().equals(i4))
            .map(TrustAccountLabels::fullLabel)
            .toList();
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
            Section35DataPackQuery.SWEEPS_SECTION + DASH + investments.get(0),
            Section35DataPackQuery.UNMATCHED_SWEEPS_SECTION + DASH + investments.get(0),
            Section35DataPackQuery.SWEEPS_SECTION + DASH + investments.get(1),
            Section35DataPackQuery.UNMATCHED_SWEEPS_SECTION + DASH + investments.get(1),
            Section35DataPackQuery.LEDGER_STATEMENTS_SECTION);
  }

  /**
   * AC-8 as amended by D-198: each banking account's parts (1) and (3) are exactly that account's
   * own pack's parts. Part (6) is not: an account's own pack also lists the sweeps of the
   * investment accounts holding its investments, so the firm's pack lists each account's own sweeps
   * under that account ({@link #firmLevel_sweepOnASharedInvestmentAccount_isPrintedOnce}).
   */
  @Test
  void firmLevel_perAccountParts_equalTheAccountsOwnPack() {
    var pack = run(params(null));
    for (var account : List.of(a, b)) {
      String suffix = DASH + fullLabel(account.equals(a) ? "Account A" : "Account B");
      var own = run(params(account));
      for (var part :
          List.of(
              Section35DataPackQuery.RECEIPTS_PAYMENTS_SECTION,
              Section35DataPackQuery.RECONCILIATION_SECTION)) {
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
                pack,
                Section35DataPackQuery.RECEIPTS_PAYMENTS_SECTION + DASH + fullLabel("Account A")))
        .isNotEmpty();
    assertThat(
            lines(
                pack,
                Section35DataPackQuery.RECONCILIATION_SECTION + DASH + fullLabel("Account A")))
        .isNotEmpty();
  }

  /**
   * F1 / D-198: the Fund sweep on I4 — an investment account holding investments funded from both A
   * and B, so each of their own packs lists it — is printed once in the firm's pack, under I4, in
   * the rows, the PDF path and the CSV; the sweep parts together total the year's sweeps on every
   * account of the pack (the schedule's "paid to the Fund").
   */
  @Test
  @SuppressWarnings("unchecked")
  void firmLevel_sweepOnASharedInvestmentAccount_isPrintedOnce() throws Exception {
    // each banking account's own pack lists I4's sweep (single-account pack unchanged)
    for (var account : List.of(a, b)) {
      assertThat(run(params(account)).rows())
          .filteredOn(r -> sweep.equals(r.get("transactionId")))
          .hasSize(1);
    }

    var params = params(null);
    var pack = run(params);
    String i4Label = "Investment I4 · 77000004444";
    assertThat(pack.rows())
        .filteredOn(r -> sweep.equals(r.get("transactionId")))
        .singleElement()
        .satisfies(
            r -> {
              assertThat(r.get("_section"))
                  .isEqualTo(Section35DataPackQuery.SWEEPS_SECTION + DASH + i4Label);
              assertThat((BigDecimal) r.get("amount")).isEqualByComparingTo("-5.00");
            });
    assertThat(lines(pack, Section35DataPackQuery.SWEEPS_SECTION + DASH + i4Label))
        .hasSize(2)
        .last()
        .isEqualTo("Total | -5.00 | total");

    var sweepParts =
        sections(pack).stream()
            .filter(
                s -> {
                  var name = (String) s.get("sectionName");
                  return name.startsWith(Section35DataPackQuery.SWEEPS_SECTION + DASH)
                      || name.startsWith(Section35DataPackQuery.UNMATCHED_SWEEPS_SECTION + DASH);
                })
            .toList();
    assertThat(sweepParts.stream().mapToInt(s -> (Integer) s.get("sweepCount")).sum()).isEqualTo(1);
    var sweepTotals =
        pack.rows().stream()
            .filter(r -> r.get("_total") != null)
            .filter(
                r ->
                    sweepParts.stream()
                        .anyMatch(s -> s.get("sectionName").equals(r.get("_section"))))
            .map(r -> (BigDecimal) r.get("amount"))
            .reduce(BigDecimal.ZERO, BigDecimal::add);
    var blocks =
        (List<Map<String, Object>>)
            section(pack, Section35DataPackQuery.SCHEDULE_SECTION).get("blocks");
    var paidToFund =
        blocks.stream()
            .map(bl -> (BigDecimal) bl.get("paidToFund"))
            .reduce(BigDecimal.ZERO, BigDecimal::add);
    assertThat(paidToFund).isEqualByComparingTo("5.00");
    assertThat(sweepTotals).isEqualByComparingTo(paidToFund.negate());

    var definition = TrustReportPackSeeder.shipped("section-35-data-pack");
    String html = firm.tenant().read(() -> renderingService.renderHtml(definition, pack, params));
    assertThat(occurrences(html, "LPFF-APR")).isEqualTo(1);
    assertThat(occurrences(csv(firm, pack, params), "LPFF-APR")).isEqualTo(1);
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
    // F2: A's statement holds an R 50 charge the cashbook does not: the trust creditors exceed the
    // money held by R 50, and the Difference is the list's own
    assertThat((BigDecimal) s.get("difference")).isEqualByComparingTo("50.00");
    assertThat((BigDecimal) tail.get(3).get("amount"))
        .isEqualByComparingTo("50.00")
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
        .contains(fullLabel("Account A") + ": ")
        .contains(fullLabel("Account B") + ": ");
  }

  /**
   * 683A (AU-2, FD-11): an account closed before the year-end month is not in part (2) — not in its
   * note, no line of its own — and part (2)'s source is the list's own. Parts (1), (3), (5), (6)
   * keep their own scope ({@code TrustReportAccounts}, 682A), which 683A does not change.
   */
  @Test
  void firmLevel_creditorsPart_leavesOutAnAccountClosedBeforeTheYearEndMonth() throws Exception {
    var closed = ReportFirms.books(mockMvc, provisioningService, fixture, "org_s35fl_closed");
    var account = closed.firm().account("Account A", "GENERAL", true, "2026-01-01");
    var c = closed.firm().account("Account C", "GENERAL", null, "2026-01-01");
    closed.tenant().deposit(account, closed.tenant().newClient("s35fl closed"), "400.00");
    closed.firm().close(c).andExpect(status().isOk());
    // the product stamps today; the close is moved into the past (D-17 precedent of 680A)
    jdbc.update(
        "UPDATE \"%s\".trust_accounts SET closed_date = ? WHERE id = ?"
            .formatted(closed.firm().schema()),
        LocalDate.of(2026, 4, 15),
        c);

    var pack = closed.tenant().read(() -> query.executeAll(params(null)));
    var list = closed.tenant().read(() -> clientBalancesQuery.executeAll(Map.of("asOfDate", FYE)));

    var part = section(pack, Section35DataPackQuery.CREDITORS_SECTION);
    assertThat((String) part.get("note"))
        .contains(fullLabel("Account A") + ": " + ClientTrustBalancesQuery.LIVE_NOTE)
        .doesNotContain(fullLabel("Account C"));
    assertThat(pack.rows())
        .filteredOn(r -> Section35DataPackQuery.CREDITORS_SECTION.equals(r.get("_section")))
        .noneMatch(r -> c.equals(r.get("trustAccountId")));
    assertThat(part.get("fullyLocked"))
        .isEqualTo(list.summary().get("fullyLocked"))
        .isEqualTo(false);
    assertThat(part.get("source")).isEqualTo("Not locked");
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
        .allSatisfy(
            r -> assertThat((String) r.get("label")).startsWith(fullLabel("Account A") + DASH));
  }

  /**
   * AC-12: the PDF path and the CSV print the firm's pack, no raw code. FU-95-7d (founder ruling
   * 2026-12-04, superseding HB-10 for this pack): each account is named by its full number, never
   * the masked label.
   */
  @Test
  void firmLevel_pdfAndCsvRender() throws Exception {
    var params = params(null);
    var definition = TrustReportPackSeeder.shipped("section-35-data-pack");
    var result = run(params);
    String html = firm.tenant().read(() -> renderingService.renderHtml(definition, result, params));
    assertThat(html)
        .contains("Trust Receipts &amp; Payments" + DASH + fullLabel("Account A"))
        .contains("Trust Receipts &amp; Payments" + DASH + fullLabel("Account B"))
        .contains("Trust creditors, all accounts")
        .contains("Trust banking accounts and investment accounts")
        .contains("Difference")
        .contains(TrustReportWords.TRUST_ASSETS_NOTE)
        .doesNotContain("${")
        .contains(FULL_NUMBER)
        .doesNotContain("••••");
    assertThat(firm.tenant().read(() -> renderingService.renderPdf(definition, result, params)))
        .isNotEmpty();
    String csv = csv(firm, result, params);
    assertThat(csv)
        .contains("Trust creditors, all accounts")
        .contains(Section35DataPackQuery.RECEIPTS_PAYMENTS_SECTION + DASH + fullLabel("Account B"))
        .contains(FULL_NUMBER)
        .doesNotContain("••••");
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

  /**
   * F3 / D-199: two banking accounts with the same name and last four (FD-12) — the later one's
   * parts carry " (2)", so each account's rows print under exactly one heading.
   */
  @Test
  void firmLevel_twoAccountsWithTheSameLabel_eachRowUnderOneHeading() throws Exception {
    var twins = ReportFirms.books(mockMvc, provisioningService, fixture, "org_s35fl_twins");
    var first = twins.firm().account("Twin Trust", "GENERAL", true, "2026-01-01");
    var second = twins.firm().account("Twin Trust", "GENERAL", null, "2026-01-01");
    var client = twins.tenant().newClient("s35fl twin");
    twins.tenant().deposit(first, client, "111.00", LocalDate.of(2026, 3, 1));
    twins.tenant().deposit(second, client, "222.00", LocalDate.of(2026, 3, 2));
    var params = params(null);
    var pack = twins.tenant().read(() -> query.executeAll(params));

    String twin = fullLabel("Twin Trust");
    String rp = Section35DataPackQuery.RECEIPTS_PAYMENTS_SECTION + DASH;
    assertThat(sections(pack).stream().map(s -> (String) s.get("sectionName")))
        .contains(rp + twin, rp + twin + " (2)")
        .doesNotHaveDuplicates();
    var firstRows = movements(pack, rp + twin);
    var secondRows = movements(pack, rp + twin + " (2)");
    assertThat(firstRows)
        .singleElement()
        .satisfies(r -> assertThat((BigDecimal) r.get("amount")).isEqualByComparingTo("111.00"));
    assertThat(secondRows)
        .singleElement()
        .satisfies(r -> assertThat((BigDecimal) r.get("amount")).isEqualByComparingTo("222.00"));
    // each heading holds exactly its account's own part
    for (var twinPart :
        List.of(Map.entry(first, rp + twin), Map.entry(second, rp + twin + " (2)"))) {
      var own = twins.tenant().read(() -> query.executeAll(params(twinPart.getKey())));
      assertThat(lines(pack, twinPart.getValue()))
          .isEqualTo(lines(own, Section35DataPackQuery.RECEIPTS_PAYMENTS_SECTION));
    }

    // the PDF path matches rows to a heading by the part name: each deposit prints once
    var definition = TrustReportPackSeeder.shipped("section-35-data-pack");
    String html = twins.tenant().read(() -> renderingService.renderHtml(definition, pack, params));
    String csv = csv(twins, pack, params);
    for (var row : List.of(firstRows.getFirst(), secondRows.getFirst())) {
      String line = (String) row.get("label");
      assertThat(occurrences(html, line)).as(line).isEqualTo(1);
      assertThat(occurrences(csv, line)).as(line).isEqualTo(1);
    }
  }

  // --- helpers ------------------------------------------------------------------------------

  /** A part's rows that are not its Total. */
  private static List<Map<String, Object>> movements(ReportResult pack, String section) {
    return pack.rows().stream()
        .filter(r -> section.equals(r.get("_section")))
        .filter(r -> r.get("_total") == null)
        .toList();
  }

  private static int occurrences(String text, String part) {
    int count = 0;
    for (int i = text.indexOf(part); i >= 0; i = text.indexOf(part, i + part.length())) {
      count++;
    }
    return count;
  }

  /** Imports {@code csv} as a bank statement of {@code account} (201); returns the response. */
  private String importStatement(ReportFirms.Books books, UUID account, String fileName, String csv)
      throws Exception {
    var file =
        new MockMultipartFile("file", fileName, "text/csv", csv.getBytes(StandardCharsets.UTF_8));
    return mockMvc
        .perform(
            multipart("/api/trust-accounts/{accountId}/bank-statements", account)
                .file(file)
                .with(books.firm().owner()))
        .andExpect(status().isCreated())
        .andReturn()
        .getResponse()
        .getContentAsString();
  }

  private static UUID lineId(String statement, int lineNumber) {
    List<String> ids =
        JsonPath.read(statement, "$.lines[?(@.lineNumber == " + lineNumber + ")].id");
    assertThat(ids).hasSize(1);
    return UUID.fromString(ids.getFirst());
  }

  /** Records the line as {@code json} classifies it (201); returns its first row's id. */
  private UUID record(ReportFirms.Books books, UUID lineId, String json) throws Exception {
    // FU-95-2b: the wizard records only on a statement a draft reconciliation uses
    books.tenant().draftOnLine(lineId);
    var body =
        mockMvc
            .perform(
                post("/api/bank-statement-lines/{lineId}/record", lineId)
                    .with(books.firm().owner())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(json))
            .andExpect(status().isCreated())
            .andReturn()
            .getResponse()
            .getContentAsString();
    return UUID.fromString(JsonPath.read(body, "$.transactions[0].id"));
  }

  /** Starts the reconciliation of {@code account} at {@code periodEnd} and calculates it. */
  private void reconcile(ReportFirms.Books books, UUID account, LocalDate periodEnd, UUID statement)
      throws Exception {
    // FU-95-2b: the draft the lines were recorded under is the one this continues
    books.tenant().draftAsAt(statement, periodEnd);
    var body =
        mockMvc
            .perform(
                post("/api/trust-accounts/{accountId}/reconciliations", account)
                    .with(books.firm().owner())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        "{\"periodEnd\":\"%s\",\"bankStatementId\":\"%s\"}"
                            .formatted(periodEnd, statement)))
            .andExpect(status().isCreated())
            .andReturn()
            .getResponse()
            .getContentAsString();
    mockMvc
        .perform(
            post(
                    "/api/trust-reconciliations/{id}/calculate",
                    UUID.fromString(JsonPath.read(body, "$.id")))
                .with(books.firm().owner())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"expectedBankStatementId\":\"%s\"}".formatted(statement)))
        .andExpect(status().isOk());
  }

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
