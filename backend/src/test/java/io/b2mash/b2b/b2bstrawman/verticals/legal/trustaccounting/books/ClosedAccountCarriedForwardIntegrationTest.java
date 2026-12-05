package io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.books;

import static io.b2mash.b2b.b2bstrawman.testutil.FixedDay.onDay;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import io.b2mash.b2b.b2bstrawman.TestcontainersConfiguration;
import io.b2mash.b2b.b2bstrawman.provisioning.TenantProvisioningService;
import io.b2mash.b2b.b2bstrawman.reporting.ReportResult;
import io.b2mash.b2b.b2bstrawman.testutil.TestMemberHelper;
import io.b2mash.b2b.b2bstrawman.testutil.TestTrustFirm;
import io.b2mash.b2b.b2bstrawman.testutil.TrustBooksFixture;
import io.b2mash.b2b.b2bstrawman.testutil.TrustBooksHarness.Expected;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.TrustAccount;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.TrustAccountRepository;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.TrustAccountService;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.reconciliation.TrustReconciliationService;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.reconciliation.TrustReconciliationService.TrustReconciliationResponse;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.report.Section35DataPackQuery;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.report.TrustInterestChargesScheduleQuery;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.report.TrustReceiptsPaymentsQuery;
import java.math.BigDecimal;
import java.time.LocalDate;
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
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

/**
 * RG-a2 fix round 1 (founder ruling 2026-12-05, option A "carry forward"): a CLOSED account whose
 * cashbook is not zero at a month end — a bank charge recorded after the close, inside its
 * final-reconciliation window — stays in the firm-wide scope for every month after its closing
 * month, and its locked closing-month list counts as its list for that month: for the "every
 * in-scope account locked" check and for the stored firm-wide list's totals. Nothing can post on it
 * after its closing month is locked, so that list cannot go stale. The firm-wide reports (Receipts
 * &amp; Payments for all banking accounts, the Section 35 data pack, the interest-and-charges
 * schedule) include it the same way. An account closed with a nil cashbook and nothing after stays
 * out, as before.
 *
 * <p>Story: A (primary) holds client Y's R1 000 from 1 March. C (opened 1 March) takes client X's
 * R500 and pays it out; it closes on 15 March with a nil cashbook. Its March statement carries the
 * bank's R12.50 fee of 31 March, recorded from the line in a draft reconciliation, so C's cashbook
 * is −R12.50 from then on. D took and paid out client Z's R300 in February and closed on 20
 * February: nothing after. A's lists are locked with empty statements (every posted row
 * outstanding).
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ClosedAccountCarriedForwardIntegrationTest {

  private static final String ORG_ID = "org_rga2_carry_forward";
  private static final String ALL_ACCOUNTS = "/api/trust-creditors/all-accounts";
  private static final String LISTS = "/api/trust-firm-monthly-lists";
  private static final LocalDate MARCH_END = LocalDate.of(2026, 3, 31);
  private static final LocalDate APRIL_END = LocalDate.of(2026, 4, 30);
  private static final LocalDate MAY_END = LocalDate.of(2026, 5, 31);
  private static final BigDecimal FEE_DEBIT = new BigDecimal("-12.50");
  private static final String FEE =
      "{\"classification\":\"BANK_CHARGE\",\"chargeRecoverable\":false,"
          + "\"chargeVatAmount\":1.63}";

  @Autowired private MockMvc mockMvc;
  @Autowired private TenantProvisioningService provisioningService;
  @Autowired private TrustBooksFixture fixture;
  @Autowired private TrustAccountService trustAccountService;
  @Autowired private TrustReconciliationService reconciliationService;
  @Autowired private TrustAccountRepository accounts;
  @Autowired private TrustReceiptsPaymentsQuery receiptsPayments;
  @Autowired private TrustInterestChargesScheduleQuery interestSchedule;
  @Autowired private Section35DataPackQuery section35;

  private TestTrustFirm firm;
  private TrustBooksFixture.Tenant books;
  private UUID a;
  private UUID c;
  private UUID d;
  private UUID cMarchStatement;
  private UUID cMarchDraft;

  @BeforeAll
  void setup() throws Exception {
    firm = TestTrustFirm.provision(mockMvc, provisioningService, fixture, ORG_ID);
    var approverId =
        UUID.fromString(
            TestMemberHelper.syncMember(
                mockMvc,
                ORG_ID,
                "user_rga2_carry_approver",
                "rga2_carry_approver@test.com",
                "Approver",
                "admin"));
    books = fixture.tenant(firm.schema(), ORG_ID, firm.ownerId());

    a = firm.account("Account A", "GENERAL", true, "2026-03-01");
    c = firm.account("Account C", "GENERAL", null, "2026-03-01");
    d = firm.account("Account D", "GENERAL", null, "2026-02-01");
    var x = books.newClient("rga2 carry client x");
    var y = books.newClient("rga2 carry client y");
    var z = books.newClient("rga2 carry client z");

    // D: in and out in February, closed on 20 February with a nil cashbook; nothing after.
    books.deposit(d, z, "300.00", LocalDate.of(2026, 2, 2));
    var zPayment = books.requestPayment(d, z, "300.00", LocalDate.of(2026, 2, 10));
    books.approve(d, zPayment, approverId, Expected.cashbookAndClient("-300.00"));
    onDay(
        LocalDate.of(2026, 2, 20),
        () -> firm.close(d).andExpect(status().isOk()),
        trustAccountService);

    books.deposit(a, y, "1000.00", LocalDate.of(2026, 3, 1));

    // C: in and out in March, closed on 15 March with a nil cashbook.
    books.deposit(c, x, "500.00", LocalDate.of(2026, 3, 2));
    var xPayment = books.requestPayment(c, x, "500.00", LocalDate.of(2026, 3, 10));
    books.approve(c, xPayment, approverId, Expected.cashbookAndClient("-500.00"));
    onDay(
        LocalDate.of(2026, 3, 15),
        () -> firm.close(c).andExpect(status().isOk()),
        trustAccountService);

    // C's March statement: the bank's R12.50 fee of 31 March, recorded from the line in the
    // closing month's draft reconciliation (RG-a2). C's cashbook is -12.50 from then on.
    cMarchStatement =
        books.statementDirect(c, LocalDate.of(2026, 3, 1), MARCH_END, "0.00", "-12.50");
    var feeLine = books.addLine(cMarchStatement, 1, MARCH_END, "-12.50", "RGA2-CF-FEE");
    var draft = new TrustReconciliationResponse[1];
    books.as(
        firm.ownerId(),
        () -> draft[0] = reconciliationService.createReconciliation(c, MARCH_END, cMarchStatement));
    cMarchDraft = draft[0].id();
    mockMvc
        .perform(
            post("/api/bank-statement-lines/" + feeLine + "/record")
                .with(firm.owner())
                .contentType(MediaType.APPLICATION_JSON)
                .content(FEE))
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.transactions[0].transactionType").value("BANK_CHARGE"));
  }

  /**
   * The firm-wide lists of April and May: C is in scope with its locked March list as its list.
   * Until C's March list is locked, April waits (C is "not locked"); C's March lock then stores
   * March and the April list that was waiting for it; A's May lock stores May. Each stored list
   * holds C at -12.50 on both sides, taken from C's March list, and ties.
   */
  @Test
  void aClosedAccountInDebit_isCarriedForward_inTheStoredFirmWideLists() throws Exception {
    assertThat(scope(MARCH_END)).containsExactlyInAnyOrder(a, c);
    assertThat(scope(APRIL_END)).as("C carried into April; D closed empty").containsExactly(a, c);
    assertThat(scope(MAY_END)).containsExactly(a, c);

    lockEmpty(a, MARCH_END);
    lockEmpty(a, APRIL_END);

    // April before C's March list is locked: C is in scope and not locked, nothing is stored.
    var aprilWaiting = allAccounts(APRIL_END);
    assertThat(accountIds(aprilWaiting)).containsExactlyInAnyOrder(a, c);
    assertThat(JsonPath.<String>read(aprilWaiting, account(c, "source"))).isEqualTo("LIVE");
    assertThat((Boolean) JsonPath.read(aprilWaiting, "$.fullyLocked")).isFalse();
    assertThat((Object) JsonPath.read(aprilWaiting, "$.storedList")).isNull();
    assertThat(storedListId(MARCH_END)).isNull();
    assertThat(storedListId(APRIL_END)).isNull();

    // C's March completes and locks: March is stored, and so is April, which waited for it.
    var cMarch = new TrustReconciliationResponse[1];
    books.as(
        firm.ownerId(),
        () ->
            cMarch[0] = reconciliationService.completeReconciliation(cMarchDraft, cMarchStatement));
    assertThat(cMarch[0].status()).isEqualTo("COMPLETED");
    var cMarchList = cMarch[0].monthlyListId();
    assertThat(cMarchList).isNotNull();

    assertThat(storedListId(MARCH_END)).isNotNull();
    assertCarried(APRIL_END, cMarchList);

    // A's May lock stores May, C again from its March list.
    lockEmpty(a, MAY_END);
    assertCarried(MAY_END, cMarchList);

    // The all-accounts view of May: C's source is its locked March list; the list is stored.
    var may = allAccounts(MAY_END);
    assertThat(accountIds(may)).containsExactlyInAnyOrder(a, c);
    assertThat(JsonPath.<String>read(may, account(c, "source"))).isEqualTo("LOCKED");
    assertThat(JsonPath.<String>read(may, account(c, "monthlyListId")))
        .isEqualTo(cMarchList.toString());
    assertThat(money(JsonPath.read(may, account(c, "moneySide")))).isEqualByComparingTo(FEE_DEBIT);
    assertThat(money(JsonPath.read(may, account(c, "creditorTotal"))))
        .isEqualByComparingTo(FEE_DEBIT);
    assertThat((Boolean) JsonPath.read(may, "$.fullyLocked")).isTrue();
    assertThat(JsonPath.<String>read(may, "$.storedList.id"))
        .isEqualTo(storedListId(MAY_END).toString());
    assertThat(money(JsonPath.read(may, "$.comparison.difference"))).isZero();
  }

  /**
   * The firm-wide reports for a period after C's closing month include C (no movement, its Fund
   * ledger at -12.50 brought and carried forward); D, closed empty before the period, stays out.
   */
  @Test
  void aClosedAccountInDebit_isInTheFirmWideReports_aClosedEmptyAccountIsNot() {
    var period = Map.<String, Object>of("dateFrom", "2026-04-01", "dateTo", "2026-05-31");

    // Receipts & Payments, all banking accounts: a block for C with no movement.
    ReportResult rp = books.read(() -> receiptsPayments.executeAll(period));
    var rpBlocks = blocks(rp);
    assertThat(rpBlocks).extracting(b -> b.get("trustAccountId")).containsExactly(a, c);
    var cBlock = rpBlocks.get(1);
    assertThat(money(cBlock.get("totalReceipts"))).isZero();
    assertThat(money(cBlock.get("totalPayments"))).isZero();
    assertThat(((Number) cBlock.get("transactionCount")).intValue()).isZero();

    // The interest-and-charges schedule: C's block, -12.50 brought and carried forward each month.
    ReportResult schedule = books.read(() -> interestSchedule.executeAll(period));
    assertThat(blocks(schedule))
        .extracting(b -> b.get("trustAccountId"))
        .containsExactlyInAnyOrder(a, c);
    var cRows = schedule.rows().stream().filter(r -> c.equals(r.get("trustAccountId"))).toList();
    assertThat(cRows).hasSize(2);
    for (var row : cRows) {
      assertThat(money(row.get("fundBroughtForward"))).isEqualByComparingTo(FEE_DEBIT);
      assertThat(money(row.get("fundCarriedForward"))).isEqualByComparingTo(FEE_DEBIT);
      assertThat(row.get("identityHolds")).isEqualTo(true);
    }

    // The firm's Section 35 data pack for the year April 2026 - March 2027: C's parts are in it.
    ReportResult pack =
        books.read(() -> section35.executeAll(Map.of("financial_year_end", "2027-03-31")));
    @SuppressWarnings("unchecked")
    var sections = (List<Map<String, Object>>) pack.summary().get("sections");
    var names = sections.stream().map(s -> String.valueOf(s.get("sectionName"))).toList();
    assertThat(names)
        .anyMatch(n -> n.startsWith("Trust Receipts & Payments — Account C"))
        .anyMatch(n -> n.startsWith("Trust Reconciliation — Account C"))
        .noneMatch(n -> n.contains("Account D"));
  }

  // --- helpers ------------------------------------------------------------------------------

  /** The stored list of {@code monthEnd}: A and C, C from its March list at -12.50, tied. */
  private void assertCarried(LocalDate monthEnd, UUID cMarchList) throws Exception {
    var id = storedListId(monthEnd);
    assertThat(id).as("firm-wide list for %s stored", monthEnd).isNotNull();
    var stored =
        mockMvc
            .perform(get(LISTS + "/" + id).with(firm.owner()))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();
    assertThat(accountIds(stored)).containsExactlyInAnyOrder(a, c);
    assertThat(JsonPath.<String>read(stored, account(c, "monthlyListId")))
        .isEqualTo(cMarchList.toString());
    assertThat(money(JsonPath.read(stored, account(c, "moneySide"))))
        .isEqualByComparingTo(FEE_DEBIT);
    assertThat(money(JsonPath.read(stored, account(c, "creditorTotal"))))
        .isEqualByComparingTo(FEE_DEBIT);
    assertThat(money(JsonPath.read(stored, "$.comparison.creditorTotal")))
        .isEqualByComparingTo("987.50");
    assertThat(money(JsonPath.read(stored, "$.comparison.bankTotal")))
        .isEqualByComparingTo("987.50");
    assertThat(money(JsonPath.read(stored, "$.comparison.difference"))).isZero();
  }

  /**
   * Locks {@code account}'s list for {@code monthEnd} with an empty statement (balances nil, every
   * posted row outstanding, so the adjusted bank balance is the cashbook).
   */
  private void lockEmpty(UUID account, LocalDate monthEnd) {
    var statement =
        books.statementDirect(account, monthEnd.withDayOfMonth(1), monthEnd, "0.00", "0.00");
    var completed = new TrustReconciliationResponse[1];
    books.as(
        firm.ownerId(),
        () -> {
          var draft = reconciliationService.createReconciliation(account, monthEnd, statement);
          completed[0] = reconciliationService.completeReconciliation(draft.id(), statement);
        });
    assertThat(completed[0].monthlyListId()).isNotNull();
  }

  private List<UUID> scope(LocalDate monthEnd) {
    return books.read(
        () -> accounts.findInScopeForMonth(monthEnd).stream().map(TrustAccount::getId).toList());
  }

  private String allAccounts(LocalDate monthEnd) throws Exception {
    return mockMvc
        .perform(get(ALL_ACCOUNTS + "?periodEnd=" + monthEnd).with(firm.owner()))
        .andExpect(status().isOk())
        .andReturn()
        .getResponse()
        .getContentAsString();
  }

  /** The stored firm-wide list's id for {@code monthEnd}, or null. */
  private UUID storedListId(LocalDate monthEnd) throws Exception {
    var lists =
        mockMvc
            .perform(get(LISTS).with(firm.owner()))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();
    List<String> ids = JsonPath.read(lists, "$[?(@.periodEnd == '%s')].id".formatted(monthEnd));
    return ids.isEmpty() ? null : UUID.fromString(ids.getFirst());
  }

  private static List<UUID> accountIds(String json) {
    List<String> ids = JsonPath.read(json, "$.accounts[*].trustAccountId");
    return ids.stream().map(UUID::fromString).toList();
  }

  /** A JsonPath to one field of account {@code id} in {@code $.accounts} (a single value). */
  private static String account(UUID id, String field) {
    return "$.accounts[?(@.trustAccountId == '%s')].%s".formatted(id, field);
  }

  @SuppressWarnings("unchecked")
  private static List<Map<String, Object>> blocks(ReportResult result) {
    return (List<Map<String, Object>>) result.summary().get("blocks");
  }

  private static BigDecimal money(Object value) {
    if (value instanceof List<?> list) {
      assertThat(list).hasSize(1);
      value = list.getFirst();
    }
    return new BigDecimal(String.valueOf(value));
  }
}
