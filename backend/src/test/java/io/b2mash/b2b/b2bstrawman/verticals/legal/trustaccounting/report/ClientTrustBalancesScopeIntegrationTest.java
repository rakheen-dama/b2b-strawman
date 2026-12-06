package io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.report;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import io.b2mash.b2b.b2bstrawman.TestcontainersConfiguration;
import io.b2mash.b2b.b2bstrawman.provisioning.TenantProvisioningService;
import io.b2mash.b2b.b2bstrawman.reporting.ReportResult;
import io.b2mash.b2b.b2bstrawman.testutil.TrustBooksFixture;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.reconciliation.TrustReconciliationService;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.reconciliation.TrustReconciliationService.BankStatementResponse;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.reconciliation.TrustReconciliationService.TrustReconciliationResponse;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.assertj.core.api.SoftAssertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Phase 95 683A (§20.3.9.2, FD-11, AU-2): the accounts of the firm-wide Rule 54.15 list as at a
 * date. An account closed before the month began, or opened after the date with no entry on or
 * before it, holds nothing in that month and is not listed; every other account is, of any type,
 * ACTIVE or CLOSED. With an account the list is that account's, whatever its dates. Each case has a
 * firm of its own (the firm-wide mode reads every account of the firm).
 *
 * <p>The product stamps {@code closed_date} with today when an account closes; the cases close over
 * HTTP (the close guard passes, the account is empty) and then move {@code closed_date} into the
 * past (D-17 precedent of 680A).
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ClientTrustBalancesScopeIntegrationTest {

  private static final String AS_OF = "2026-03-31";
  private static final LocalDate MARCH_END = LocalDate.parse(AS_OF);

  @Autowired private MockMvc mockMvc;
  @Autowired private TenantProvisioningService provisioningService;
  @Autowired private TrustBooksFixture fixture;
  @Autowired private ClientTrustBalancesQuery query;
  @Autowired private TrustReconciliationService reconciliationService;
  @Autowired private JdbcTemplate jdbc;

  // --- red on main: the accounts that hold nothing in the month -------------------------------

  /**
   * AU-2: an account closed in February is not in March's list, so March is fully locked once A's
   * March list is locked, and the difference is nil.
   */
  @Test
  void closedBeforeTheMonth_isOutOfScope_andTheMonthIsFullyLocked() throws Exception {
    var books = books("org_ctbs_closed_before");
    var a = books.firm().account("Account A", "GENERAL", true, "2026-01-01");
    var c = books.firm().account("Account C", "GENERAL", null, "2026-01-01");
    closeOn(books, c, LocalDate.of(2026, 2, 10));
    lockMarch(books, a);

    var list = firmWide(books);

    // soft: on main every one of these is reported, not only the first
    SoftAssertions.assertSoftly(
        softly -> {
          softly.assertThat(accountIds(list)).as("accounts in the list").containsExactly(a);
          softly
              .assertThat(list.rows())
              .as("C's Fund line")
              .filteredOn(r -> "FUND".equals(r.get("kind")))
              .noneMatch(r -> c.equals(r.get("trustAccountId")));
          softly.assertThat(list.summary().get("fullyLocked")).as("fullyLocked").isEqualTo(true);
          softly
              .assertThat((BigDecimal) list.summary().get("difference"))
              .as("difference")
              .isEqualByComparingTo("0");
        });
  }

  /** FD-11: an account opened after the date with no entry by then is not in the list. */
  @Test
  void openedAfterTheDate_withNoEntries_isOutOfScope() throws Exception {
    var books = books("org_ctbs_opened_after");
    var a = books.firm().account("Account A", "GENERAL", true, "2026-01-01");
    var d = books.firm().account("Account D", "GENERAL", null, "2026-04-01");

    var list = firmWide(books);

    assertThat(accountIds(list)).containsExactly(a).doesNotContain(d);
    assertThat(list.rows()).noneMatch(r -> d.equals(r.get("trustAccountId")));
  }

  // --- characterisation: green on main, stays green ----------------------------------------

  /** Closed in the month: it was open in it, so it is listed. */
  @Test
  void closedInTheMonth_isInScope() throws Exception {
    var books = books("org_ctbs_closed_in");
    var a = books.firm().account("Account A", "GENERAL", true, "2026-01-01");
    var c = books.firm().account("Account C", "GENERAL", null, "2026-01-01");
    closeOn(books, c, LocalDate.of(2026, 3, 15));

    assertThat(accountIds(firmWide(books))).containsExactly(a, c);
  }

  /** Closed after the month: listed. */
  @Test
  void closedAfterTheMonth_isInScope() throws Exception {
    var books = books("org_ctbs_closed_after");
    var a = books.firm().account("Account A", "GENERAL", true, "2026-01-01");
    var c = books.firm().account("Account C", "GENERAL", null, "2026-01-01");
    closeOn(books, c, LocalDate.of(2026, 4, 10));

    assertThat(accountIds(firmWide(books))).containsExactly(a, c);
  }

  /**
   * Opened after the date, but with an entry dated on or before it (postings do not check the
   * opened date, XC-5): listed, and the money is in the rows — money is never dropped.
   */
  @Test
  void openedAfterTheDate_withAnEntryOnOrBeforeIt_isInScope() throws Exception {
    var books = books("org_ctbs_opened_after_entry");
    var a = books.firm().account("Account A", "GENERAL", true, "2026-01-01");
    var d = books.firm().account("Account D", "GENERAL", null, "2026-04-01");
    var client = books.tenant().newClient("ctbs early");
    books.tenant().deposit(d, client, "100.00", LocalDate.of(2026, 3, 5));

    var list = firmWide(books);

    assertThat(accountIds(list)).containsExactly(a, d);
    assertThat(list.rows())
        .filteredOn(r -> client.id().equals(r.get("customerId")))
        .singleElement()
        .satisfies(
            r -> {
              assertThat((BigDecimal) r.get("balance")).isEqualByComparingTo("100.00");
              assertThat(r.get("trustAccountId")).isEqualTo(d);
            });
  }

  /** Opened in the middle of the month with no entries: open in the month, listed. */
  @Test
  void openedMidMonth_isInScope() throws Exception {
    var books = books("org_ctbs_opened_mid");
    var a = books.firm().account("Account A", "GENERAL", true, "2026-01-01");
    var m = books.firm().account("Account M", "GENERAL", null, "2026-03-15");

    assertThat(accountIds(firmWide(books))).containsExactly(a, m);
  }

  // --- boundaries (683A review): the first and last day of the month ------------------------

  /** Closed on the first day of the month: it was open in the month, so it is listed. */
  @Test
  void closedOnTheFirstDayOfTheMonth_isInScope() throws Exception {
    var books = books("org_ctbs_closed_first");
    var a = books.firm().account("Account A", "GENERAL", true, "2026-01-01");
    var c = books.firm().account("Account C", "GENERAL", null, "2026-01-01");
    closeOn(books, c, LocalDate.of(2026, 3, 1));

    assertThat(accountIds(firmWide(books))).containsExactly(a, c);
  }

  /** Closed on the last day of the month before: out of the month. */
  @Test
  void closedOnTheLastDayOfThePreviousMonth_isOutOfScope() throws Exception {
    var books = books("org_ctbs_closed_prev_last");
    var a = books.firm().account("Account A", "GENERAL", true, "2026-01-01");
    var c = books.firm().account("Account C", "GENERAL", null, "2026-01-01");
    closeOn(books, c, LocalDate.of(2026, 2, 28));

    assertThat(accountIds(firmWide(books))).containsExactly(a).doesNotContain(c);
  }

  /** Opened on the month end itself (the date of the list): listed. */
  @Test
  void openedOnTheMonthEnd_isInScope() throws Exception {
    var books = books("org_ctbs_opened_last");
    var a = books.firm().account("Account A", "GENERAL", true, "2026-01-01");
    var o = books.firm().account("Account O", "GENERAL", null, AS_OF);

    assertThat(accountIds(firmWide(books))).containsExactly(a, o);
  }

  /**
   * P-11 (FD-11 read literally): an account opened before the month and taken on at a later cutover
   * was open in the month, so it is listed, live and not locked. RG-d (RG-1 §2 problem B): its note
   * says the month is in the previous system, not that its reconciliation is not complete.
   */
  @Test
  void takenOnAccount_beforeItsCutover_isInScope_andNotLocked() throws Exception {
    var books = books("org_ctbs_taken_on");
    var a = books.firm().account("Account A", "GENERAL", true, "2026-01-01");
    var t = books.firm().account("Account T", "GENERAL", null, "2026-01-01");
    ReportFirms.takeOn(
        books, t, books.tenant().newClient("ctbs taken on"), "500.00", LocalDate.of(2026, 5, 31));

    var list = firmWide(books);

    assertThat(accountIds(list)).containsExactly(a, t);
    assertThat(account(list, t))
        .containsEntry("source", "LIVE")
        .containsEntry(
            ClientTrustBalancesQuery.SOURCE_NOTE,
            "Before take-on: this account's records for this month are in the firm's previous"
                + " system. The totals below do not include it.");
  }

  /** The scope applies to every type: an investment account open in the month is listed. */
  @Test
  void investmentAccount_isInScopeLikeAnyOther() throws Exception {
    var books = books("org_ctbs_investment");
    var a = books.firm().account("Account A", "GENERAL", true, "2026-01-01");
    var i = books.firm().account("Investment I", "INVESTMENT", null, "2026-01-01");

    var list = firmWide(books);

    assertThat(accountIds(list)).containsExactly(a, i);
    assertThat(account(list, i)).containsEntry("accountType", "INVESTMENT");
  }

  /** With an account the list is that account's: an account closed long ago still has its list. */
  @Test
  void perAccountMode_unchanged() throws Exception {
    var books = books("org_ctbs_per_account");
    books.firm().account("Account A", "GENERAL", true, "2026-01-01");
    var c = books.firm().account("Account C", "GENERAL", null, "2026-01-01");
    closeOn(books, c, LocalDate.of(2026, 2, 10));

    var list =
        books
            .tenant()
            .read(
                () ->
                    query.executeAll(Map.of("trust_account_id", c.toString(), "asOfDate", AS_OF)));

    assertThat(accountIds(list)).containsExactly(c);
    assertThat(account(list, c))
        .containsEntry("source", "LIVE")
        .containsEntry(ClientTrustBalancesQuery.SOURCE_NOTE, ClientTrustBalancesQuery.LIVE_NOTE);
    assertThat(list.summary().get("fullyLocked")).isEqualTo(false);
  }

  // --- helpers ------------------------------------------------------------------------------

  private ReportFirms.Books books(String orgId) throws Exception {
    return ReportFirms.books(mockMvc, provisioningService, fixture, orgId);
  }

  private ReportResult firmWide(ReportFirms.Books books) {
    return books.tenant().read(() -> query.executeAll(Map.of("asOfDate", AS_OF)));
  }

  @SuppressWarnings("unchecked")
  private static List<Map<String, Object>> accounts(ReportResult list) {
    return (List<Map<String, Object>>) list.summary().get(ClientTrustBalancesQuery.ACCOUNTS);
  }

  private static List<Object> accountIds(ReportResult list) {
    return accounts(list).stream().map(m -> m.get("trustAccountId")).toList();
  }

  private static Map<String, Object> account(ReportResult list, UUID id) {
    return accounts(list).stream()
        .filter(m -> id.equals(m.get("trustAccountId")))
        .findFirst()
        .orElseThrow(() -> new AssertionError("account not listed: " + id));
  }

  /** Closes the (empty) account over HTTP, then moves its closed date to {@code closedDate}. */
  private void closeOn(ReportFirms.Books books, UUID account, LocalDate closedDate)
      throws Exception {
    books.firm().close(account).andExpect(status().isOk());
    jdbc.update(
        "UPDATE \"%s\".trust_accounts SET closed_date = ? WHERE id = ?"
            .formatted(books.firm().schema()),
        closedDate,
        account);
  }

  /**
   * Locks {@code account}'s March list through the product path: an R 1 000 deposit on 1 March, a
   * March statement with that line, matched, then the reconciliation as at 31 March completed.
   */
  private TrustReconciliationResponse lockMarch(ReportFirms.Books books, UUID account) {
    var tenant = books.tenant();
    var owner = books.firm().ownerId();
    var deposit = tenant.deposit(account, tenant.newClient("ctbs march"), "1000.00");
    var csv =
        """
        FNB Trust Account Statement - Account 62400000000
        Date,Description,Amount,Balance,Reference
        01/03/2026,Deposit received,1000.00,1000.00,CTBS-M1
        """;
    var file =
        new MockMultipartFile(
            "file", "march.csv", "text/csv", csv.getBytes(StandardCharsets.UTF_8));
    var statement = new BankStatementResponse[1];
    tenant.as(owner, () -> statement[0] = reconciliationService.importBankStatement(account, file));
    var lineId = statement[0].lines().getFirst().id();
    var completed = new TrustReconciliationResponse[1];
    tenant.as(
        owner,
        () -> {
          // FU-95-2b: as the wizard does, the draft first, then the match on its statement
          var created =
              reconciliationService.createReconciliation(account, MARCH_END, statement[0].id());
          reconciliationService.manualMatch(lineId, deposit);
          var draft =
              reconciliationService.calculateReconciliation(
                  created.id(), created.bankStatementId());
          completed[0] =
              reconciliationService.completeReconciliation(draft.id(), draft.bankStatementId());
        });
    assertThat(completed[0].monthlyListId()).isNotNull();
    return completed[0];
  }
}
