package io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.books;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import io.b2mash.b2b.b2bstrawman.TestcontainersConfiguration;
import io.b2mash.b2b.b2bstrawman.provisioning.TenantProvisioningService;
import io.b2mash.b2b.b2bstrawman.testutil.TestJwtFactory;
import io.b2mash.b2b.b2bstrawman.testutil.TestMemberHelper;
import io.b2mash.b2b.b2bstrawman.testutil.TestTrustFirm;
import io.b2mash.b2b.b2bstrawman.testutil.TrustBooksFixture;
import io.b2mash.b2b.b2bstrawman.testutil.TrustBooksFixture.OpeningRow;
import io.b2mash.b2b.b2bstrawman.testutil.TrustBooksHarness.Expected;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.reconciliation.TrustReconciliationService;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.reconciliation.TrustReconciliationService.BankStatementResponse;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.reconciliation.TrustReconciliationService.TrustReconciliationResponse;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.report.ClientTrustBalancesQuery;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import java.util.UUID;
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
 * {@code GET /api/trust-creditors/all-accounts} (Phase 95 683A, §20.3.9.2, §20.4.6, ADR-408): the
 * firm-wide Rule 54.15 list for a month end — each in-scope account tied to its own list (locked or
 * live), the comparison, the creditor rows paged with totals over every row, the entries made after
 * a lock — through the endpoint the page reads. Each case has a firm of its own.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class FirmCreditorListIntegrationTest {

  private static final String URL = "/api/trust-creditors/all-accounts";
  private static final String MARCH_END = "2026-03-31";
  private static final String FULL_NUMBER = "62000004821";
  private static final String LIVE_NOTE =
      "Not locked — this account's reconciliation for the month is not complete";

  @Autowired private MockMvc mockMvc;
  @Autowired private TenantProvisioningService provisioningService;
  @Autowired private TrustBooksFixture fixture;
  @Autowired private TrustReconciliationService reconciliationService;
  @Autowired private ClientTrustBalancesQuery clientBalancesQuery;
  @Autowired private JdbcTemplate jdbc;

  /** A firm, its books (the owner is the maker), and a second member who may approve. */
  private record Books(TestTrustFirm firm, TrustBooksFixture.Tenant tenant, UUID approverId) {}

  /**
   * HB-9: a locked account's figures are its locked list's, a live account's are its own live list
   * (the per-account {@code client-trust-balances} report); one live account means not fully
   * locked.
   */
  @Test
  void aLockedAndALiveAccount_tieToTheirOwnLists() throws Exception {
    var books = books("org_fcl_tie");
    var a = books.firm().account("Account A", "GENERAL", true);
    var b = books.firm().account("Account B", "GENERAL", null);
    var lockedA = lockMarch(books, a, "1000.00");
    books.tenant().deposit(b, books.tenant().newClient("fcl live"), "300.00");

    var body = list(books, "?periodEnd=" + MARCH_END);

    assertThat(accountField(body, a, "source")).isEqualTo("LOCKED");
    assertThat(accountField(body, a, "monthlyListId"))
        .isEqualTo(lockedA.monthlyListId().toString());
    var lockedList =
        mockMvc
            .perform(
                get("/api/trust-monthly-lists/{id}", lockedA.monthlyListId())
                    .with(books.firm().owner()))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();
    assertThat(money(accountField(body, a, "creditorTotal")))
        .isEqualByComparingTo(money(JsonPath.read(lockedList, "$.creditorTotal")))
        .isEqualByComparingTo("1000.00");

    var perAccountB =
        books
            .tenant()
            .read(
                () ->
                    clientBalancesQuery.executeAll(
                        Map.of("trust_account_id", b.toString(), "asOfDate", MARCH_END)));
    assertThat(accountField(body, b, "source")).isEqualTo("LIVE");
    assertThat(accountField(body, b, "note")).isEqualTo(LIVE_NOTE);
    assertThat(accountField(body, b, "monthlyListId")).isNull();
    assertThat(accountField(body, b, "lockedOn")).isNull();
    assertThat(money(accountField(body, b, "creditorTotal")))
        .isEqualByComparingTo((BigDecimal) perAccountB.summary().get("creditorTotal"))
        .isEqualByComparingTo("300.00");
    assertThat((Boolean) JsonPath.read(body, "$.fullyLocked")).isFalse();
    // the product account order (D-3): the primary first
    assertThat(JsonPath.<List<String>>read(body, "$.accounts[*].trustAccountId"))
        .containsExactly(a.toString(), b.toString());
  }

  /** Both accounts' March lists locked: the month is fully locked, each with its lock date. */
  @Test
  void bothLocked_isFullyLocked() throws Exception {
    var books = books("org_fcl_both");
    var a = books.firm().account("Account A", "GENERAL", true);
    var b = books.firm().account("Account B", "GENERAL", null);
    lockMarch(books, a, "1000.00");
    lockMarch(books, b, "400.00");

    var body = list(books, "?periodEnd=" + MARCH_END);

    assertThat((Boolean) JsonPath.read(body, "$.fullyLocked")).isTrue();
    var today = books.tenant().today().toString();
    assertThat(accountField(body, a, "lockedOn")).isEqualTo(today);
    assertThat(accountField(body, b, "lockedOn")).isEqualTo(today);
    assertThat(money(JsonPath.read(body, "$.comparison.difference"))).isEqualByComparingTo("0");
  }

  /** AU-2 at the API: an account closed before the month is not listed, nor any line of it. */
  @Test
  void anAccountClosedBeforeTheMonth_isNotListed() throws Exception {
    var books = books("org_fcl_closed");
    var a = books.firm().account("Account A", "GENERAL", true);
    var c = books.firm().account("Account C", "GENERAL", null);
    books.firm().close(c).andExpect(status().isOk());
    jdbc.update(
        "UPDATE \"%s\".trust_accounts SET closed_date = ? WHERE id = ?"
            .formatted(books.firm().schema()),
        LocalDate.of(2026, 2, 10),
        c);
    lockMarch(books, a, "1000.00");

    var body = list(books, "?periodEnd=" + MARCH_END);

    assertThat(JsonPath.<List<String>>read(body, "$.accounts[*].trustAccountId"))
        .containsExactly(a.toString());
    assertThat(JsonPath.<List<String>>read(body, "$.rows.content[*].trustAccountId"))
        .doesNotContain(c.toString());
    assertThat((Boolean) JsonPath.read(body, "$.fullyLocked")).isTrue();
  }

  /**
   * RG-d (RG-1 §2 problem B, P-11): a month ending before an account's take-on is in the firm's
   * previous system, so its note says so (the pack's sentence), not "reconciliation not complete";
   * a month whose last day is the take-on date holds only the take-on balances, and its note says
   * that (drafted for the founder's wording list).
   */
  @Test
  void monthsBeforeTheTakeOn_sayTheRecordsAreInThePreviousSystem() throws Exception {
    var books = books("org_fcl_take_on");
    var a = books.firm().account("Account A", "GENERAL", true);
    var later = books.firm().account("Account L", "GENERAL", null);
    var atMonthEnd = books.firm().account("Account M", "GENERAL", null);
    lockMarch(books, a, "1000.00");
    var tenant = books.tenant();
    var laterCutover = LocalDate.of(2026, 4, 15);
    tenant.markTakenOn(later, laterCutover, tenant.takeOnBatch(later, laterCutover));
    var marchEnd = LocalDate.parse(MARCH_END);
    var batch = tenant.takeOnBatch(atMonthEnd, marchEnd);
    tenant.postOpening(
        tenant.authority(batch, marchEnd),
        OpeningRow.client(
            atMonthEnd, "TAKEON_CLIENT", "500.00", tenant.newClient("fcl taken on"), null));
    tenant.markTakenOn(atMonthEnd, marchEnd, batch);

    var body = list(books, "?periodEnd=" + MARCH_END);

    assertThat(accountField(body, later, "source")).isEqualTo("LIVE");
    assertThat(accountField(body, later, "note"))
        .isEqualTo(
            "Before take-on: this account's records for this month are in the firm's previous"
                + " system. The totals below do not include it.");
    assertThat(money(accountField(body, later, "creditorTotal"))).isEqualByComparingTo("0");
    assertThat(accountField(body, atMonthEnd, "note"))
        .isEqualTo(
            "Before take-on: this account's records for this month are in the firm's previous"
                + " system. The totals below include only its take-on balances at 31 March 2026.");
    assertThat(money(accountField(body, atMonthEnd, "creditorTotal")))
        .isEqualByComparingTo("500.00");
    assertThat(accountField(body, a, "source")).isEqualTo("LOCKED");
  }

  /**
   * RG-d (from #1948): a closed account whose final reconciliation is not locked yet — closed in
   * the month, or carried past its closing month with money still on it (RG-a2 option A) — names
   * that month; an open account keeps the plain sentence.
   */
  @Test
  void aClosedAccountBeforeItsFinalReconciliationLocks_namesThatMonth() throws Exception {
    var books = books("org_fcl_final_rec");
    var a = books.firm().account("Account A", "GENERAL", true);
    var inMonth = books.firm().account("Account C", "GENERAL", null);
    var carried = books.firm().account("Account K", "GENERAL", null);
    var open = books.firm().account("Account O", "GENERAL", null);
    books.firm().close(inMonth).andExpect(status().isOk());
    jdbc.update(
        "UPDATE \"%s\".trust_accounts SET closed_date = ? WHERE id = ?"
            .formatted(books.firm().schema()),
        LocalDate.of(2026, 3, 15),
        inMonth);
    // A bank line recorded on K after its close (RG-a2) leaves money on it: arranged directly
    books
        .tenant()
        .deposit(
            carried, books.tenant().newClient("fcl carried"), "300.00", LocalDate.of(2026, 2, 5));
    jdbc.update(
        "UPDATE \"%s\".trust_accounts SET status = 'CLOSED', closed_date = ? WHERE id = ?"
            .formatted(books.firm().schema()),
        LocalDate.of(2026, 2, 10),
        carried);
    lockMarch(books, a, "1000.00");

    var body = list(books, "?periodEnd=" + MARCH_END);

    assertThat(accountField(body, inMonth, "note"))
        .isEqualTo("Not locked — its final reconciliation (March 2026) is not complete");
    assertThat(accountField(body, carried, "note"))
        .isEqualTo("Not locked — its final reconciliation (February 2026) is not complete");
    assertThat(accountField(body, open, "note")).isEqualTo(LIVE_NOTE);
  }

  /**
   * No account in scope for the month (every account opened after it, no entries): no accounts, no
   * rows, and not fully locked — nothing was locked.
   */
  @Test
  void noAccountInScope_isEmpty_andNotFullyLocked() throws Exception {
    var books = books("org_fcl_none_in_scope");
    books.firm().account("Account D", "GENERAL", true, "2026-04-01");

    var body = list(books, "?periodEnd=" + MARCH_END);

    assertThat(JsonPath.<List<Object>>read(body, "$.accounts")).isEmpty();
    assertThat(JsonPath.<List<Object>>read(body, "$.rows.content")).isEmpty();
    assertThat((Boolean) JsonPath.read(body, "$.fullyLocked")).isFalse();
    assertThat(money(JsonPath.read(body, "$.comparison.difference"))).isEqualByComparingTo("0");
  }

  /** An entry dated in the month but made after the lock is the after-lock schedule, not a row. */
  @Test
  void entriesAfterALock_areTheAfterLockSchedule() throws Exception {
    var books = books("org_fcl_after_lock");
    var a = books.firm().account("Account A", "GENERAL", true);
    lockMarch(books, a, "1000.00");
    var late = books.tenant().newClient("fcl late");
    var deposit = books.tenant().deposit(a, late, "250.00", LocalDate.of(2026, 3, 20));

    var body = list(books, "?periodEnd=" + MARCH_END);

    assertThat(JsonPath.<List<Object>>read(body, "$.afterLock")).hasSize(1);
    assertThat(JsonPath.<String>read(body, "$.afterLock[0].trustAccountId"))
        .isEqualTo(a.toString());
    assertThat(JsonPath.<String>read(body, "$.afterLock[0].periodEnd")).isEqualTo(MARCH_END);
    assertThat(JsonPath.<String>read(body, "$.afterLock[0].transactionId"))
        .isEqualTo(deposit.toString());
    assertThat(JsonPath.<String>read(body, "$.afterLock[0].transactionDate"))
        .isEqualTo("2026-03-20");
    assertThat(JsonPath.<String>read(body, "$.afterLock[0].typeLabel")).isEqualTo("Deposit");
    assertThat(money(JsonPath.read(body, "$.afterLock[0].cashbookEffect")))
        .isEqualByComparingTo("250.00");
    // the locked list is unchanged: the late client is not a row
    assertThat(money(accountField(body, a, "creditorTotal"))).isEqualByComparingTo("1000.00");
    assertThat(JsonPath.<List<String>>read(body, "$.rows.content[*].clientId"))
        .doesNotContain(late.id().toString());
  }

  /**
   * A section 86(3) placement (no client) nets to nil across the accounts: the note, no
   * inter-account row, and the investment account's money is in the comparison.
   */
  @Test
  void aSection86_3Placement_isTheInterAccountNote() throws Exception {
    var books = books("org_fcl_s86_3");
    var a = books.firm().account("Account A", "GENERAL", true);
    var i3 = books.firm().account("Investment I3", "INVESTMENT", null);
    books.tenant().deposit(a, books.tenant().newClient("fcl s86_3"), "1000.00");
    var placed = books.tenant().requestPlacement(a, i3, null, "600.00");
    books
        .tenant()
        .approvePlacement(
            a,
            Expected.cashbookAndInterAccount("-600.00"),
            i3,
            Expected.cashbookAndInterAccount("600.00"),
            placed.depositTransactionId(),
            books.approverId());

    var body = list(books, "?periodEnd=" + MARCH_END);

    assertThat(JsonPath.<String>read(body, "$.interAccountNote"))
        .isEqualTo(
            "Section 86(3) placements net to nil across the trust accounts and are not listed as"
                + " a creditor.");
    assertThat(JsonPath.<List<String>>read(body, "$.rows.content[*].kind"))
        .doesNotContain("INTER_ACCOUNT");
    assertThat(money(JsonPath.read(body, "$.comparison.investmentAccountTotal")))
        .isEqualByComparingTo("600.00");
    assertThat(money(JsonPath.read(body, "$.comparison.creditorTotal")))
        .isEqualByComparingTo("1000.00");
    assertThat(money(JsonPath.read(body, "$.comparison.difference"))).isEqualByComparingTo("0");
  }

  /**
   * Rows paged (default 50, at most 200); the comparison's total covers every row on every page.
   */
  @Test
  void paging_rowsArePaged_totalsCoverEveryRow() throws Exception {
    var books = books("org_fcl_paging");
    var a = books.firm().account("Account A", "GENERAL", true);
    books.tenant().deposit(a, books.tenant().newClient("fcl page one"), "100.00");
    books.tenant().deposit(a, books.tenant().newClient("fcl page two"), "200.00");
    books.tenant().deposit(a, books.tenant().newClient("fcl page three"), "300.00");

    var whole = list(books, "?periodEnd=" + MARCH_END);
    int total = JsonPath.<Integer>read(whole, "$.rows.page.totalElements");
    assertThat(total).isEqualTo(4); // three clients and A's Fund line
    assertThat(JsonPath.<Integer>read(whole, "$.rows.page.size")).isEqualTo(50);

    var first = list(books, "?periodEnd=" + MARCH_END + "&size=2");
    var second = list(books, "?periodEnd=" + MARCH_END + "&size=2&page=1");
    assertThat(JsonPath.<List<Object>>read(first, "$.rows.content")).hasSize(2);
    assertThat(JsonPath.<Integer>read(first, "$.rows.page.totalElements")).isEqualTo(total);
    assertThat(JsonPath.<Integer>read(first, "$.rows.page.totalPages")).isEqualTo(2);
    var sum =
        sumOf(JsonPath.read(first, "$.rows.content[*].total"))
            .add(sumOf(JsonPath.read(second, "$.rows.content[*].total")));
    assertThat(sum).isEqualByComparingTo("600.00");
    assertThat(money(JsonPath.read(first, "$.comparison.creditorTotal"))).isEqualByComparingTo(sum);

    var capped = list(books, "?periodEnd=" + MARCH_END + "&size=500");
    assertThat(JsonPath.<Integer>read(capped, "$.rows.page.size")).isEqualTo(200);
  }

  /**
   * HB-9: the creditor total is the sum of the rows and the sum of the accounts' own lists; the
   * difference is the creditors less the banking and investment accounts. A client on two accounts
   * is one row with no single account.
   */
  @Test
  void totalsEqualTheirRows() throws Exception {
    var books = books("org_fcl_totals");
    var a = books.firm().account("Account A", "GENERAL", true);
    var b = books.firm().account("Account B", "GENERAL", null);
    var both = books.tenant().newClient("fcl both");
    books.tenant().deposit(a, both, "700.00");
    books.tenant().deposit(b, both, "150.00");
    books.tenant().deposit(b, books.tenant().newClient("fcl b only"), "50.00");
    lockMarch(books, a, "1000.00");

    var body = list(books, "?periodEnd=" + MARCH_END);

    var creditorTotal = money(JsonPath.read(body, "$.comparison.creditorTotal"));
    assertThat(creditorTotal)
        .isEqualByComparingTo("1900.00")
        .isEqualByComparingTo(sumOf(JsonPath.read(body, "$.rows.content[*].total")))
        .isEqualByComparingTo(sumOf(JsonPath.read(body, "$.accounts[*].creditorTotal")));
    assertThat(money(JsonPath.read(body, "$.comparison.difference")))
        .isEqualByComparingTo(
            creditorTotal
                .subtract(money(JsonPath.read(body, "$.comparison.bankTotal")))
                .subtract(money(JsonPath.read(body, "$.comparison.investmentAccountTotal"))));
    assertThat(JsonPath.<String>read(body, "$.comparison.trustCashNote"))
        .isEqualTo(
            "Trust cash, estate money and other trust assets held outside the trust accounts are not"
                + " recorded in Kazi. Add them to this comparison yourself.");
    var row = "$.rows.content[?(@.clientId == '%s')]".formatted(both.id());
    assertThat(JsonPath.<List<Integer>>read(body, row + ".accountCount")).containsExactly(2);
    assertThat(JsonPath.<List<Object>>read(body, row + ".trustAccountId"))
        .containsExactly((Object) null);
    assertThat(sumOf(JsonPath.read(body, row + ".total"))).isEqualByComparingTo("850.00");
  }

  /** No period end: the last month end. Not a month end, in the future, or not a date: 400. */
  @Test
  void periodEnd_defaultsToLastMonthEnd_andIsValidated() throws Exception {
    var books = books("org_fcl_period");
    books.firm().account("Account A", "GENERAL", true);
    var today = books.tenant().today();

    assertThat(JsonPath.<String>read(list(books, ""), "$.periodEnd"))
        .isEqualTo(YearMonth.from(today).minusMonths(1).atEndOfMonth().toString());
    mockMvc
        .perform(get(URL + "?periodEnd=2026-03-15").with(books.firm().owner()))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.status").value(400))
        .andExpect(jsonPath("$.title").value("Invalid period end"))
        .andExpect(jsonPath("$.detail").value("The period end must be the last day of a month."));
    mockMvc
        .perform(
            get(URL + "?periodEnd=" + YearMonth.from(today).plusMonths(1).atEndOfMonth())
                .with(books.firm().owner()))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.status").value(400))
        .andExpect(jsonPath("$.title").value("Invalid period end"))
        .andExpect(jsonPath("$.detail").value("The period end cannot be in the future"));
    mockMvc
        .perform(get(URL + "?periodEnd=nonsense").with(books.firm().owner()))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.status").value(400))
        .andExpect(jsonPath("$.title").value("Invalid parameter value"))
        .andExpect(jsonPath("$.detail").value("Parameter 'periodEnd' should be of type LocalDate"));
  }

  /** X1: VIEW_TRUST; a plain member (Carol) has it and reads the list. */
  @Test
  void gates() throws Exception {
    var books = books("org_fcl_gate");
    var orgId = books.firm().orgId();
    books.firm().account("Account A", "GENERAL", true);
    var noTrust =
        TestMemberHelper.syncMember(
            mockMvc, orgId, "user_fcl_no_trust", "fcl_no_trust@test.com", "No Trust", "member");
    TestMemberHelper.syncMember(
        mockMvc, orgId, "user_fcl_member", "fcl_member@test.com", "Member", "member");
    giveRoleWithoutTrust(books, noTrust);

    mockMvc.perform(get(URL)).andExpect(status().isUnauthorized());
    mockMvc
        .perform(get(URL).with(TestJwtFactory.memberJwt(orgId, "user_fcl_no_trust")))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.status").value(403))
        .andExpect(jsonPath("$.title").value("Access denied"))
        .andExpect(jsonPath("$.detail").value("Insufficient permissions for this operation"));
    mockMvc
        .perform(
            get(URL + "?periodEnd=" + MARCH_END)
                .with(TestJwtFactory.memberJwt(orgId, "user_fcl_member")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.periodEnd").value(MARCH_END));
  }

  /** The module is looked at first: off is 403. */
  @Test
  void moduleOff_is403() throws Exception {
    var orgId = "org_fcl_nomod";
    provisioningService.provisionTenant(orgId, "Firm Creditor List No Module", null);
    TestMemberHelper.syncMember(
        mockMvc, orgId, "user_fcl_nomod", "fcl_nomod@test.com", "No Module", "owner");
    mockMvc
        .perform(get(URL).with(TestJwtFactory.ownerJwt(orgId, "user_fcl_nomod")))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.status").value(403))
        .andExpect(jsonPath("$.title").value("Module not enabled"))
        .andExpect(
            jsonPath("$.detail")
                .value(
                    "This feature is not enabled for your organization. An admin can enable it in"
                        + " Settings → Features."))
        .andExpect(jsonPath("$.moduleId").value("trust_accounting"));
  }

  /** HB-11: another firm's accounts and clients never appear. */
  @Test
  void isolation_anotherFirmsAccountsAndClientsNeverAppear() throws Exception {
    var books = books("org_fcl_iso_one");
    var other = books("org_fcl_iso_two");
    var a = books.firm().account("Account A", "GENERAL", true);
    books.tenant().deposit(a, books.tenant().newClient("fcl iso mine"), "100.00");
    var x = other.firm().account("Foreign X", "GENERAL", true);
    var theirs = other.tenant().newClient("fcl iso theirs");
    other.tenant().deposit(x, theirs, "999.00");

    var body = list(books, "?periodEnd=" + MARCH_END);

    assertThat(JsonPath.<List<String>>read(body, "$.accounts[*].trustAccountId"))
        .containsExactly(a.toString());
    assertThat(body)
        .doesNotContain(x.toString())
        .doesNotContain(theirs.id().toString())
        .doesNotContain(theirs.name())
        .doesNotContain("Foreign X");
  }

  /** HB-10: the last four only, never the full account number. */
  @Test
  void noFullAccountNumber() throws Exception {
    var books = books("org_fcl_masked");
    var a = books.firm().account("Account A", "GENERAL", true);
    books.tenant().deposit(a, books.tenant().newClient("fcl masked"), "100.00");

    var body = list(books, "?periodEnd=" + MARCH_END);

    assertThat(body).doesNotContain(FULL_NUMBER);
    assertThat(accountField(body, a, "accountNumberLast4")).isEqualTo("4821");
    assertThat(accountField(body, a, "accountName")).isEqualTo("Account A");
  }

  // --- helpers ------------------------------------------------------------------------------

  private Books books(String orgId) throws Exception {
    var firm = TestTrustFirm.provision(mockMvc, provisioningService, fixture, orgId);
    var approverId =
        TestMemberHelper.syncMember(
            mockMvc,
            orgId,
            "user_" + orgId + "_approver",
            orgId + "_approver@test.com",
            "Firm Approver",
            "admin");
    return new Books(
        firm, fixture.tenant(firm.schema(), orgId, firm.ownerId()), UUID.fromString(approverId));
  }

  /** The list as the owner reads it (200). */
  private String list(Books books, String query) throws Exception {
    return mockMvc
        .perform(get(URL + query).with(books.firm().owner()))
        .andExpect(status().isOk())
        .andReturn()
        .getResponse()
        .getContentAsString();
  }

  private static Object accountField(String body, UUID account, String field) {
    List<Object> values =
        JsonPath.read(body, "$.accounts[?(@.trustAccountId == '%s')].%s".formatted(account, field));
    assertThat(values).as("account " + account + " listed").hasSize(1);
    return values.getFirst();
  }

  private static BigDecimal money(Object value) {
    return new BigDecimal(String.valueOf(value));
  }

  private static BigDecimal sumOf(List<Object> values) {
    return values.stream()
        .map(FirmCreditorListIntegrationTest::money)
        .reduce(BigDecimal.ZERO, BigDecimal::add);
  }

  /**
   * Locks {@code account}'s March list through the product path: a deposit of {@code amount} on 1
   * March, a March statement with that line, matched, then the reconciliation as at 31 March
   * completed (completion locks the month-end list).
   */
  private TrustReconciliationResponse lockMarch(Books books, UUID account, String amount) {
    var tenant = books.tenant();
    var owner = books.firm().ownerId();
    var deposit = tenant.deposit(account, tenant.newClient("fcl march"), amount);
    var csv =
        """
        FNB Trust Account Statement - Account 62400000000
        Date,Description,Amount,Balance,Reference
        01/03/2026,Deposit received,%s,%s,FCL-%s
        """
            .formatted(amount, amount, account.toString().substring(0, 8));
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
              reconciliationService.createReconciliation(
                  account, LocalDate.parse(MARCH_END), statement[0].id());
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

  private void giveRoleWithoutTrust(Books books, String memberId) throws Exception {
    var role =
        mockMvc
            .perform(
                post("/api/org-roles")
                    .with(books.firm().owner())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        """
                        {"name":"No trust","description":"Test role","capabilities":["VIEW_LEGAL"]}
                        """))
            .andExpect(status().isCreated())
            .andReturn();
    var roleId = JsonPath.<String>read(role.getResponse().getContentAsString(), "$.id");
    mockMvc
        .perform(
            put("/api/members/" + memberId + "/role")
                .with(books.firm().owner())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"orgRoleId\":\"%s\",\"capabilityOverrides\":[]}".formatted(roleId)))
        .andExpect(status().isOk());
  }
}
