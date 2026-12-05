package io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.books;

import static io.b2mash.b2b.b2bstrawman.testutil.FixedDay.onDay;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.hasItems;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import io.b2mash.b2b.b2bstrawman.TestcontainersConfiguration;
import io.b2mash.b2b.b2bstrawman.provisioning.TenantProvisioningService;
import io.b2mash.b2b.b2bstrawman.testutil.TestMemberHelper;
import io.b2mash.b2b.b2bstrawman.testutil.TestTrustFirm;
import io.b2mash.b2b.b2bstrawman.testutil.TrustBooksFixture;
import io.b2mash.b2b.b2bstrawman.testutil.TrustBooksHarness.Expected;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.TrustAccount;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.TrustAccountRepository;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.TrustAccountService;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.reconciliation.StatementLinePostingService;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.reconciliation.TrustReconciliationService;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.transaction.TrustTransactionService;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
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
import org.springframework.test.web.servlet.ResultActions;

/**
 * RG-a2 (founder ruling 2026-12-05, "Allow, next PR"): on a CLOSED trust account a bank line on the
 * statement — a bank charge, a refund of a charge, Fund interest or its payment to the Fund — is
 * recorded from the line (and reversed by unmatching it) only when the line is dated in a month of
 * the account's final-reconciliation window ({@code FinalReconciliationWindow}: up to and including
 * the closing month, after the take-on cutover, not locked yet), through a draft reconciliation as
 * always. Outside the window: 400, in #1947's words. Every other write stays refused — an
 * unidentified deposit from a line, a client posting, a generic reversal.
 *
 * <p>Story (first test): client X's R500 arrives on account C (opened 1 March) and is paid out on
 * 10 March; C closes on 15 March with a nil balance. The bank debits a R12.50 service fee on 31
 * March. Account A, the primary, holds client Y's R1 000 and is reconciled for March as usual. C's
 * March statement carries the fee: it is recorded from the line, unmatched (reversed) and recorded
 * again, and the month completes and locks; the firm-wide March list is stored.
 *
 * <p>"Today" is fixed per step ({@code FixedDay}) for the beans whose "today" the rules read.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ClosedAccountBankLinesIntegrationTest {

  private static final String ORG_ID = "org_rga2_bank_lines";
  private static final LocalDate MARCH_END = LocalDate.of(2026, 3, 31);
  private static final LocalDate APRIL_END = LocalDate.of(2026, 4, 30);
  private static final LocalDate CLOSE_DAY = LocalDate.of(2026, 3, 15);
  private static final LocalDate AFTER_MARCH = LocalDate.of(2026, 4, 5);
  private static final String RECORD_TITLE = "Cannot record statement line";
  private static final String FEE =
      "{\"classification\":\"BANK_CHARGE\",\"chargeRecoverable\":false,"
          + "\"chargeVatAmount\":1.63}";

  @Autowired private MockMvc mockMvc;
  @Autowired private TenantProvisioningService provisioningService;
  @Autowired private TrustBooksFixture fixture;
  @Autowired private TrustAccountService trustAccountService;
  @Autowired private TrustReconciliationService reconciliationService;
  @Autowired private StatementLinePostingService statementLinePostingService;
  @Autowired private TrustTransactionService transactionService;
  @Autowired private JdbcTemplate jdbc;
  @Autowired private TrustAccountRepository trustAccounts;

  private TestTrustFirm firm;
  private TrustBooksFixture.Tenant books;
  private UUID approverId;

  @BeforeAll
  void setup() throws Exception {
    firm = TestTrustFirm.provision(mockMvc, provisioningService, fixture, ORG_ID);
    approverId =
        UUID.fromString(
            TestMemberHelper.syncMember(
                mockMvc,
                ORG_ID,
                "user_rga2_approver",
                "rga2_approver@test.com",
                "Approver",
                "admin"));
    books = fixture.tenant(firm.schema(), ORG_ID, firm.ownerId());
  }

  @Test
  void aBankChargeAfterTheClose_isRecordedUnmatchedAndRecorded_andTheClosingMonthLocks()
      throws Exception {
    var a = firm.account("Account A", "GENERAL", true);
    var c = firm.account("Account C", "GENERAL", null, "2026-03-01");
    var x = books.newClient("rga2 client x");
    var y = books.newClient("rga2 client y");

    var yDeposit = books.deposit(a, y, "1000.00", LocalDate.of(2026, 3, 1));
    var xDeposit = books.deposit(c, x, "500.00", LocalDate.of(2026, 3, 2));
    var xPayment = books.requestPayment(c, x, "500.00", LocalDate.of(2026, 3, 10));
    books.approve(c, xPayment, approverId, Expected.cashbookAndClient("-500.00"));
    onDay(CLOSE_DAY, () -> firm.close(c).andExpect(status().isOk()), trustAccountService);

    onDay(
        AFTER_MARCH,
        () -> {
          // A's March, as usual.
          var aMarch =
              body(
                  importStatement(a, "01/03/2026,Deposit received,1000.00,1000.00,RGA2-A-MAR")
                      .andExpect(status().isCreated()));
          var aDraft = draft(a, aMarch);
          match(aMarch, 0, yDeposit);
          assertThat(JsonPath.<String>read(complete(aDraft, aMarch), "$.monthlyListId"))
              .isNotNull();

          // C's March statement carries the bank's R12.50 fee of 31 March, after the close.
          var cMarch =
              body(
                  importStatement(
                          c,
                          """
                          02/03/2026,Deposit received,500.00,500.00,RGA2-C-DEP
                          10/03/2026,Payment,-500.00,0.00,RGA2-C-PAY
                          31/03/2026,Service fee,-12.50,-12.50,RGA2-C-FEE""")
                      .andExpect(status().isCreated()));
          var cDraft = draft(c, cMarch);
          match(cMarch, 0, xDeposit);
          match(cMarch, 1, xPayment);
          String feeLine = JsonPath.read(cMarch, "$.lines[2].id");

          // Recorded from the line inside the window: one posted BANK_CHARGE on C, dated the line's
          // date, the line RECORDED.
          var recorded =
              body(
                  record(feeLine, FEE)
                      .andExpect(status().isCreated())
                      .andExpect(jsonPath("$.line.matchStatus").value("RECORDED"))
                      .andExpect(jsonPath("$.transactions.length()").value(1))
                      .andExpect(jsonPath("$.transactions[0].transactionType").value("BANK_CHARGE"))
                      .andExpect(jsonPath("$.transactions[0].transactionDate").value("2026-03-31"))
                      .andExpect(jsonPath("$.transactions[0].status").value("RECORDED")));
          var charge = UUID.fromString(JsonPath.read(recorded, "$.transactions[0].id"));

          // A generic reversal of it stays refused on the closed account (only the unmatch).
          books.assertReversalRefused(c, charge, "Trust account is closed");

          // Unmatching it reverses it inside the window (a contra dated the line's date) ...
          unmatch(feeLine).andExpect(status().is2xxSuccessful());
          assertThat(lineStatus(feeLine)).isEqualTo("UNMATCHED");
          assertThat(transactionStatus(charge)).isEqualTo("REVERSED");
          assertThat(contraDate(charge)).isEqualTo(MARCH_END);
          // ... and the line is recorded again.
          record(feeLine, FEE).andExpect(status().isCreated());

          // The closing month balances, completes and locks.
          var done = complete(cDraft, cMarch);
          assertThat(JsonPath.<String>read(done, "$.status")).isEqualTo("COMPLETED");
          assertThat(JsonPath.<String>read(done, "$.monthlyListId")).isNotNull();

          // The firm-wide March list is stored.
          var all =
              body(
                  mockMvc
                      .perform(
                          get("/api/trust-creditors/all-accounts?periodEnd=" + MARCH_END)
                              .with(firm.owner()))
                      .andExpect(status().isOk()));
          assertThat((Boolean) JsonPath.read(all, "$.fullyLocked")).isTrue();
          assertThat((Object) JsonPath.read(all, "$.storedList")).isNotNull();

          // What the books say afterwards: the closed account's cashbook is R12.50 in debit
          // (the bank's balance too) — warnings, not blockers; the month is balanced.
          mockMvc
              .perform(
                  get("/api/trust-accounts/" + c + "/integrity?asAt=" + MARCH_END)
                      .with(firm.owner()))
              .andExpect(status().isOk())
              .andExpect(jsonPath("$.balanced").value(true))
              .andExpect(jsonPath("$.position.cashbook").value(-12.50))
              .andExpect(
                  jsonPath("$.flags[*].code")
                      .value(
                          containsInAnyOrder(
                              "FUND_LEDGER_IN_DEBIT", "CASHBOOK_IN_DEBIT", "CHARGES_TO_REFUND")));

          // A bank line in March, now locked: refused (400), nothing moves.
          var late = books.unmatchedLine(c, MARCH_END, "-3.00", "RGA2-C-LATE");
          record(late.lineId(), FEE.replace("1.63", "0.39"))
              .andExpect(status().isBadRequest())
              .andExpect(jsonPath("$.title").value("Month already locked"))
              .andExpect(
                  jsonPath("$.detail")
                      .value(
                          "This trust account is closed and its list for March 2026 is already"
                              + " locked. Only a bank line dated in a month that is not locked"
                              + " yet can still be recorded."));
          assertThat(lineStatus(late.lineId().toString())).isEqualTo("UNMATCHED");
        },
        reconciliationService,
        statementLinePostingService,
        transactionService);

    // After the closing month the closed account keeps its R12.50 debit (the bank's too): the
    // firm-wide check stays balanced and shows the debit as warnings on C. Nothing on C can
    // record the business account's refund of the charge once its window has passed, and the
    // close check is not run again ("already closed").
    mockMvc
        .perform(get("/api/trust-integrity?asAt=2026-04-30").with(firm.owner()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.balanced").value(true))
        .andExpect(jsonPath("$.cashbook").value(987.50))
        .andExpect(jsonPath("$.clientLedgers").value(1000.00))
        .andExpect(jsonPath("$.fundLedger").value(-12.50))
        .andExpect(
            jsonPath("$.accounts[?(@.trustAccountId == '%s')].position.cashbook".formatted(c))
                .value(-12.50))
        .andExpect(
            jsonPath("$.accounts[?(@.trustAccountId == '%s')].flags[*].code".formatted(c))
                .value(hasItems("FUND_LEDGER_IN_DEBIT", "CASHBOOK_IN_DEBIT", "CHARGES_TO_REFUND")));
    firm.closeCheck(c)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.detail").value("Account is already closed"));

    // Fix round 1 (founder option A, carry forward): with its cashbook at -12.50, C stays in the
    // firm-wide scope after its closing month, its locked March list counting as its April list.
    var marchScope = books.read(() -> ids(trustAccounts.findInScopeForMonth(MARCH_END)));
    var aprilScope = books.read(() -> ids(trustAccounts.findInScopeForMonth(APRIL_END)));
    assertThat(marchScope).contains(a, c);
    assertThat(aprilScope).as("closed account C (cashbook -12.50) in April's scope").contains(a, c);
    var cMarchList =
        jdbc.queryForObject(
            "SELECT id FROM \"%s\".trust_monthly_lists WHERE trust_account_id = ? AND period_end = ?"
                .formatted(firm.schema()),
            UUID.class,
            c,
            MARCH_END);
    var cInApril = "$.accounts[?(@.trustAccountId == '%s')]".formatted(c);
    mockMvc
        .perform(get("/api/trust-creditors/all-accounts?periodEnd=" + APRIL_END).with(firm.owner()))
        .andExpect(status().isOk())
        .andExpect(jsonPath(cInApril + ".source").value(hasItems("LOCKED")))
        .andExpect(jsonPath(cInApril + ".monthlyListId").value(hasItems(cMarchList.toString())))
        .andExpect(jsonPath(cInApril + ".moneySide").value(hasItems(-12.50)))
        .andExpect(jsonPath(cInApril + ".creditorTotal").value(hasItems(-12.50)));
    mockMvc
        .perform(get("/api/trust-accounts/" + c + "/final-reconciliation").with(firm.owner()))
        .andExpect(jsonPath("$.months").isEmpty());

    // A client posting on the closed account stays refused.
    mockMvc
        .perform(
            post("/api/trust-accounts/" + c + "/transactions/deposit")
                .with(firm.owner())
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {"clientId":"%s","matterId":"%s","amount":10.00,"reference":"RGA2-LATE",
                     "description":"Deposit","transactionDate":"%s"}
                    """
                        .formatted(x.id(), x.matter(), CLOSE_DAY)))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.title").value("Cannot record deposit"))
        .andExpect(jsonPath("$.detail").value("Trust account is closed"));
  }

  /**
   * Fund interest credited after the close, in the closing month: recorded from the line inside the
   * window, and unmatched; the same credit as an unidentified deposit stays refused — it would open
   * an item nothing on a closed account can allocate or pay out.
   */
  @Test
  void fundInterestAfterTheClose_isRecordedAndUnmatched_anUnidentifiedDepositIsNot()
      throws Exception {
    var f = firm.account("Account F", "GENERAL", null, "2026-05-01");
    onDay(
        LocalDate.of(2026, 5, 20),
        () -> firm.close(f).andExpect(status().isOk()),
        trustAccountService);
    var interest = books.unmatchedLine(f, LocalDate.of(2026, 5, 29), "0.42", "RGA2-F-INT");

    onDay(
        LocalDate.of(2026, 6, 2),
        () -> {
          record(interest.lineId(), "{\"classification\":\"UNIDENTIFIED_DEPOSIT\"}")
              .andExpect(status().isBadRequest())
              .andExpect(jsonPath("$.title").value(RECORD_TITLE))
              .andExpect(
                  jsonPath("$.detail")
                      .value(
                          "This trust account is closed. From its statement, only a bank charge,"
                              + " a bank charge refunded from the business account, or interest"
                              + " received for or paid to the Legal Practitioners' Fidelity Fund"
                              + " can still be recorded."));
          assertThat(lineStatus(interest.lineId().toString())).isEqualTo("UNMATCHED");

          record(interest.lineId(), "{\"classification\":\"FUND_INTEREST\"}")
              .andExpect(status().isCreated())
              .andExpect(jsonPath("$.transactions[0].transactionType").value("FUND_INTEREST"));
          unmatch(interest.lineId().toString()).andExpect(status().is2xxSuccessful());
          assertThat(lineStatus(interest.lineId().toString())).isEqualTo("UNMATCHED");
        },
        statementLinePostingService,
        transactionService);
  }

  /** A bank line dated after the closing month: refused (400) in #1947's words. */
  @Test
  void aBankLineAfterTheClosingMonth_isRefused() throws Exception {
    var e = firm.account("Account E", "GENERAL", null, "2026-05-01");
    onDay(
        LocalDate.of(2026, 5, 20),
        () -> firm.close(e).andExpect(status().isOk()),
        trustAccountService);
    var june = books.unmatchedLine(e, LocalDate.of(2026, 6, 2), "-5.00", "RGA2-E-JUN");
    onDay(
        LocalDate.of(2026, 6, 10),
        () ->
            record(june.lineId(), FEE.replace("1.63", "0.65"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Account closed"))
                .andExpect(
                    jsonPath("$.detail")
                        .value(
                            "This trust account closed on 20 May 2026. Only a bank line dated in"
                                + " a month up to May 2026, the month it closed in, can still be"
                                + " recorded.")),
        statementLinePostingService);
    assertThat(lineStatus(june.lineId().toString())).isEqualTo("UNMATCHED");
  }

  /**
   * A bank line in a month ending on or before the take-on cutover (in the previous system's
   * books): refused (400) on a closed account.
   */
  @Test
  void aBankLineInAMonthBeforeTheTakeOn_isRefused() throws Exception {
    var takeOn = LocalDate.of(2026, 8, 15);
    var g = firm.account("Account G", "GENERAL", false, "2026-07-01");
    books.markTakenOn(g, takeOn, books.takeOnBatch(g, takeOn));
    onDay(
        LocalDate.of(2026, 9, 10),
        () -> firm.close(g).andExpect(status().isOk()),
        trustAccountService);
    var july = books.unmatchedLine(g, LocalDate.of(2026, 7, 20), "-5.00", "RGA2-G-JUL");
    onDay(
        LocalDate.of(2026, 10, 5),
        () ->
            record(july.lineId(), FEE.replace("1.63", "0.65"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Month before the take-on"))
                .andExpect(
                    jsonPath("$.detail")
                        .value(
                            "This trust account is closed and July 2026 ends on or before its"
                                + " take-on date, 15 August 2026, so that month is in the"
                                + " previous system's books. Only a bank line dated in a month"
                                + " after the take-on can still be recorded.")),
        statementLinePostingService);
    assertThat(lineStatus(july.lineId().toString())).isEqualTo("UNMATCHED");
  }

  /**
   * Review B gap: a bank charge refunded from the business account ({@code CHARGE_REFUND}), dated
   * in the closing month after the close, is recorded from its line inside the window and
   * unmatched.
   */
  @Test
  void aChargeRefundAfterTheClose_isRecordedAndUnmatched() throws Exception {
    var h = firm.account("Account H", "GENERAL", null, "2026-06-01");
    onDay(
        LocalDate.of(2026, 6, 20),
        () -> firm.close(h).andExpect(status().isOk()),
        trustAccountService);
    var refund = books.unmatchedLine(h, LocalDate.of(2026, 6, 29), "12.50", "RGA2-H-REF");

    onDay(
        LocalDate.of(2026, 7, 2),
        () -> {
          record(refund.lineId(), "{\"classification\":\"CHARGE_REFUND\"}")
              .andExpect(status().isCreated())
              .andExpect(jsonPath("$.line.matchStatus").value("RECORDED"))
              .andExpect(jsonPath("$.transactions.length()").value(1))
              .andExpect(jsonPath("$.transactions[0].transactionType").value("CHARGE_REFUND"))
              .andExpect(jsonPath("$.transactions[0].transactionDate").value("2026-06-29"));
          unmatch(refund.lineId().toString()).andExpect(status().is2xxSuccessful());
          assertThat(lineStatus(refund.lineId().toString())).isEqualTo("UNMATCHED");
        },
        statementLinePostingService,
        transactionService);
  }

  // --- helpers ------------------------------------------------------------------------------

  private static List<UUID> ids(List<TrustAccount> accounts) {
    return accounts.stream().map(TrustAccount::getId).toList();
  }

  /** {@code POST /api/trust-accounts/{id}/bank-statements}: an FNB CSV with {@code lines}. */
  private ResultActions importStatement(UUID account, String lines) throws Exception {
    var csv =
        """
        FNB Trust Account Statement - Account 62400000000
        Date,Description,Amount,Balance,Reference
        %s
        """
            .formatted(lines);
    var file =
        new MockMultipartFile(
            "file", "statement.csv", "text/csv", csv.getBytes(StandardCharsets.UTF_8));
    return mockMvc.perform(
        multipart("/api/trust-accounts/" + account + "/bank-statements")
            .file(file)
            .with(firm.owner()));
  }

  /** The wizard's draft to the March month end on {@code statement} (201); its id. */
  private UUID draft(UUID account, String statement) throws Exception {
    return id(
        body(
            mockMvc
                .perform(
                    post("/api/trust-accounts/" + account + "/reconciliations")
                        .with(firm.owner())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(
                            "{\"periodEnd\":\"%s\",\"bankStatementId\":\"%s\"}"
                                .formatted(MARCH_END, id(statement))))
                .andExpect(status().isCreated())));
  }

  private void match(String statement, int line, UUID transactionId) throws Exception {
    String lineId = JsonPath.read(statement, "$.lines[" + line + "].id");
    mockMvc
        .perform(
            post("/api/bank-statement-lines/" + lineId + "/match")
                .with(firm.owner())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"transactionId\":\"%s\"}".formatted(transactionId)))
        .andExpect(status().isOk());
  }

  /** {@code POST /api/bank-statement-lines/{id}/record}; a draft uses the line's statement. */
  private ResultActions record(Object lineId, String json) throws Exception {
    books.draftOnLine(UUID.fromString(lineId.toString()));
    return mockMvc.perform(
        post("/api/bank-statement-lines/" + lineId + "/record")
            .with(firm.owner())
            .contentType(MediaType.APPLICATION_JSON)
            .content(json));
  }

  private ResultActions unmatch(String lineId) throws Exception {
    return mockMvc.perform(
        post("/api/bank-statement-lines/" + lineId + "/unmatch").with(firm.owner()));
  }

  /** Calculate (balanced) then complete (200); the completion's body. */
  private String complete(UUID draft, String statement) throws Exception {
    var expected = "{\"expectedBankStatementId\":\"%s\"}".formatted(id(statement));
    mockMvc
        .perform(
            post("/api/trust-reconciliations/" + draft + "/calculate")
                .with(firm.owner())
                .contentType(MediaType.APPLICATION_JSON)
                .content(expected))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.isBalanced").value(true));
    return body(
        mockMvc
            .perform(
                post("/api/trust-reconciliations/" + draft + "/complete")
                    .with(firm.owner())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(expected))
            .andExpect(status().isOk()));
  }

  private String lineStatus(String lineId) {
    return jdbc.queryForObject(
        "SELECT match_status FROM \"%s\".bank_statement_lines WHERE id = ?"
            .formatted(firm.schema()),
        String.class,
        UUID.fromString(lineId));
  }

  private String transactionStatus(UUID id) {
    return jdbc.queryForObject(
        "SELECT status FROM \"%s\".trust_transactions WHERE id = ?".formatted(firm.schema()),
        String.class,
        id);
  }

  private LocalDate contraDate(UUID original) {
    List<LocalDate> dates =
        jdbc.queryForList(
            "SELECT transaction_date FROM \"%s\".trust_transactions WHERE reversal_of = ?"
                .formatted(firm.schema()),
            LocalDate.class,
            original);
    assertThat(dates).hasSize(1);
    return dates.getFirst();
  }

  private static UUID id(String body) {
    return UUID.fromString(JsonPath.read(body, "$.id"));
  }

  private static String body(ResultActions result) throws Exception {
    return result.andReturn().getResponse().getContentAsString();
  }
}
