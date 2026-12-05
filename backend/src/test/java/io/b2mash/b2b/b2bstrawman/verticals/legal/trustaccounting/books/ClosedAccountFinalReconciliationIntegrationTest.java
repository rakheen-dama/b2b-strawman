package io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.books;

import static io.b2mash.b2b.b2bstrawman.testutil.FixedDay.onDay;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import io.b2mash.b2b.b2bstrawman.TestcontainersConfiguration;
import io.b2mash.b2b.b2bstrawman.exception.InvalidStateException;
import io.b2mash.b2b.b2bstrawman.provisioning.TenantProvisioningService;
import io.b2mash.b2b.b2bstrawman.testutil.TestMemberHelper;
import io.b2mash.b2b.b2bstrawman.testutil.TestTrustFirm;
import io.b2mash.b2b.b2bstrawman.testutil.TrustBooksFixture;
import io.b2mash.b2b.b2bstrawman.testutil.TrustBooksHarness.Expected;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.TrustAccountCloseGuard;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.TrustAccountService;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.reconciliation.ReconciliationStatus;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.reconciliation.TrustReconciliation;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.reconciliation.TrustReconciliationService;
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
 * RG-a (founder ruling 2026-12-05, Option 1; supersedes D-45 for the reconciliation of a closed
 * account only): a CLOSED trust account can still import a statement, reconcile, complete and lock
 * its months up to and including the month it closed in, while they are not locked; a later period
 * end, or a month already locked, is refused (400); every other write stays refused. The close
 * check warns about every month up to now that is not reconciled, including on an account never
 * reconciled, and says the final month can follow the close. Grew out of the #1946 characterisation
 * test (evidence: {@code qa_cycle/evidence/rg-a-closing-month/README.md}).
 *
 * <p>Story (first test): client X's R500 arrives on account C (opened 1 February) in February,
 * reconciled and locked; it is paid out on 10 March and C closes on 15 March (balance nil). Account
 * A, the primary, holds client Y's R1 000 and is reconciled for March as usual. C's March is then
 * reconciled through the endpoints the screens use, and the firm-wide March list is stored.
 *
 * <p>"Today" is fixed per step ({@code FixedDay}): the close date ({@link TrustAccountService}),
 * the close warning ({@link TrustAccountCloseGuard}) and "the period end cannot be in the future" /
 * "no line after today" ({@link TrustReconciliationService}). Nothing depends on the real date.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ClosedAccountFinalReconciliationIntegrationTest {

  private static final String ORG_ID = "org_rga_final_reconciliation";
  private static final String ALL_ACCOUNTS = "/api/trust-creditors/all-accounts";
  private static final LocalDate FEB_END = LocalDate.of(2026, 2, 28);
  private static final LocalDate MARCH_END = LocalDate.of(2026, 3, 31);
  private static final LocalDate AFTER_FEB = LocalDate.of(2026, 3, 2);
  private static final LocalDate CLOSE_DAY = LocalDate.of(2026, 3, 15);
  private static final LocalDate MID_CLOSING_MONTH = LocalDate.of(2026, 3, 20);
  private static final LocalDate AFTER_MARCH = LocalDate.of(2026, 4, 5);

  private static final String AFTER_CLOSING_MONTH_C =
      "This trust account closed on 15 March 2026. Only a month up to March 2026, the month it"
          + " closed in, can still be reconciled.";

  @Autowired private MockMvc mockMvc;
  @Autowired private TenantProvisioningService provisioningService;
  @Autowired private TrustBooksFixture fixture;
  @Autowired private TrustAccountService trustAccountService;
  @Autowired private TrustAccountCloseGuard closeGuard;
  @Autowired private TrustReconciliationService reconciliationService;
  @Autowired private TrustMonthlyListService monthlyListService;
  @Autowired private JdbcTemplate jdbc;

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
                "user_rga_approver",
                "rga_approver@test.com",
                "Approver",
                "admin"));
    books = fixture.tenant(firm.schema(), ORG_ID, firm.ownerId());
  }

  @Test
  void theClosingMonth_isReconciledAndLockedAfterTheClose_andTheFirmListIsStored()
      throws Exception {
    var a = firm.account("Account A", "GENERAL", true);
    var c = firm.account("Account C", "GENERAL", null, "2026-02-01");
    var x = books.newClient("rga client x");
    var y = books.newClient("rga client y");

    // February: X's R500 arrives on C; C's February is reconciled and its list locked.
    var xDeposit = books.deposit(c, x, "500.00", LocalDate.of(2026, 2, 2));
    onDay(
        AFTER_FEB,
        () -> {
          var cFeb =
              importStatement(c, "02/02/2026,Deposit received,500.00,500.00,RGA-C-FEB")
                  .andExpect(status().isCreated());
          var done = reconcile(c, FEB_END, body(cFeb), xDeposit);
          assertThat(JsonPath.<String>read(done, "$.monthlyListId")).isNotNull();
        },
        reconciliationService);

    // March: Y's R1 000 on A; X's R500 paid out of C on 10 March (approved by a second member).
    var yDeposit = books.deposit(a, y, "1000.00", LocalDate.of(2026, 3, 1));
    var xPayment = books.requestPayment(c, x, "500.00", LocalDate.of(2026, 3, 10));
    books.approve(c, xPayment, approverId, Expected.cashbookAndClient("-500.00"));

    // 15 March: the close check warns that March is not reconciled and that it can follow the
    // close (a warning only); the close stamps today.
    onDay(
        CLOSE_DAY,
        () -> {
          firm.closeCheck(c)
              .andExpect(status().isOk())
              .andExpect(jsonPath("$.canClose").value(true))
              .andExpect(jsonPath("$.blockers").isEmpty())
              .andExpect(jsonPath("$.warnings.length()").value(1))
              .andExpect(
                  jsonPath("$.warnings[0]")
                      .value(
                          "March 2026 is not reconciled. You can still reconcile it after the"
                              + " account closes, from 31 March 2026."));
          firm.close(c)
              .andExpect(status().isOk())
              .andExpect(jsonPath("$.status").value("CLOSED"))
              .andExpect(jsonPath("$.closedDate").value(CLOSE_DAY.toString()));
        },
        trustAccountService,
        closeGuard);

    // 20 March: the screens' read offers March; the statement imports; March has not ended.
    var cMarch = new String[1];
    onDay(
        MID_CLOSING_MONTH,
        () -> {
          finalReconciliation(c)
              .andExpect(status().isOk())
              .andExpect(jsonPath("$.trustAccountId").value(c.toString()))
              .andExpect(jsonPath("$.closedDate").value(CLOSE_DAY.toString()))
              .andExpect(jsonPath("$.closingMonthEnd").value(MARCH_END.toString()))
              .andExpect(jsonPath("$.months.length()").value(1))
              .andExpect(jsonPath("$.months[0]").value(MARCH_END.toString()));
          cMarch[0] =
              body(
                  importStatement(c, "10/03/2026,Payment,-500.00,0.00,RGA-C-MAR")
                      .andExpect(status().isCreated()));
          createReconciliation(c, MARCH_END, id(cMarch[0]))
              .andExpect(status().isBadRequest())
              .andExpect(jsonPath("$.title").value("Invalid period end"))
              .andExpect(jsonPath("$.detail").value("The period end cannot be in the future"));
        },
        reconciliationService);

    onDay(
        AFTER_MARCH,
        () -> {
          // A's March list locks as usual; C (closed during March) is in scope and not locked.
          var aMarch =
              body(
                  importStatement(a, "01/03/2026,Deposit received,1000.00,1000.00,RGA-A-MAR")
                      .andExpect(status().isCreated()));
          var aDone = reconcile(a, MARCH_END, aMarch, yDeposit);
          assertThat(JsonPath.<String>read(aDone, "$.monthlyListId")).isNotNull();
          var before = allAccounts();
          assertThat((Boolean) JsonPath.read(before, "$.fullyLocked")).isFalse();
          assertThat(account(before, c, "status")).isEqualTo("CLOSED");
          assertThat(account(before, c, "source")).isEqualTo("LIVE");
          assertThat((Object) JsonPath.read(before, "$.storedList")).isNull();
          assertThat(storedCount()).isZero();

          // After the closing month: a period end in April, or a statement with an April line,
          // is refused — nothing is stored.
          createReconciliation(c, LocalDate.of(2026, 4, 3), id(cMarch[0]))
              .andExpect(status().isBadRequest())
              .andExpect(jsonPath("$.title").value("Account closed"))
              .andExpect(jsonPath("$.detail").value(AFTER_CLOSING_MONTH_C));
          importStatement(c, "02/04/2026,Bank charge,-5.00,-5.00,RGA-C-APR")
              .andExpect(status().isBadRequest())
              .andExpect(jsonPath("$.title").value("Account closed"))
              .andExpect(
                  jsonPath("$.detail")
                      .value(
                          "This trust account closed on 15 March 2026. Only a statement for a"
                              + " month up to March 2026, the month it closed in, can still be"
                              + " imported."));

          // The closing month, through the endpoints the screens use, with C still CLOSED.
          firm.account(c).andExpect(jsonPath("$.status").value("CLOSED"));
          var cDone = reconcile(c, MARCH_END, cMarch[0], xPayment);
          assertThat(JsonPath.<String>read(cDone, "$.status")).isEqualTo("COMPLETED");
          assertThat(JsonPath.<String>read(cDone, "$.monthlyListId")).isNotNull();

          // ... and with C's closing month locked, the firm-wide March list is stored.
          var after = allAccounts();
          assertThat((Boolean) JsonPath.read(after, "$.fullyLocked")).isTrue();
          assertThat((Object) JsonPath.read(after, "$.storedList")).isNotNull();
          assertThat(account(after, c, "source")).isEqualTo("LOCKED");
          assertThat(storedCount()).isEqualTo(1);

          // Nothing is left to reconcile: no month offered; a month already locked is refused.
          finalReconciliation(c).andExpect(jsonPath("$.months").isEmpty());
          var lockedMarch =
              "This trust account is closed and its list for March 2026 is already locked. Only"
                  + " a month that is not locked yet can still be reconciled.";
          createReconciliation(c, LocalDate.of(2026, 3, 20), id(cMarch[0]))
              .andExpect(status().isBadRequest())
              .andExpect(jsonPath("$.title").value("Month already locked"))
              .andExpect(jsonPath("$.detail").value(lockedMarch));
          importStatement(c, "12/03/2026,Bank charge,-5.00,-5.00,RGA-C-MAR2")
              .andExpect(status().isBadRequest())
              .andExpect(jsonPath("$.title").value("Month already locked"))
              .andExpect(
                  jsonPath("$.detail")
                      .value(
                          "This trust account is closed and its list for March 2026 is already"
                              + " locked. Only a statement for a month that is not locked yet"
                              + " can still be imported."));
        },
        reconciliationService);

    // Every other write on the closed account stays refused, as before.
    mockMvc
        .perform(
            post("/api/trust-accounts/" + c + "/transactions/deposit")
                .with(firm.owner())
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {"clientId":"%s","matterId":"%s","amount":10.00,"reference":"RGA-LATE",
                     "description":"Deposit","transactionDate":"%s"}
                    """
                        .formatted(x.id(), x.matter(), CLOSE_DAY)))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.title").value("Cannot record deposit"))
        .andExpect(jsonPath("$.detail").value("Trust account is closed"));
  }

  /**
   * Defence in depth: a draft for a period end after the closing month (one that slipped past the
   * create, as the D-45 close-vs-create window could leave) cannot be calculated or completed, and
   * no list locks for such a month.
   */
  @Test
  void afterTheClosingMonth_aDraftCannotBeCalculatedOrCompleted_andNoListLocks() throws Exception {
    var d = firm.account("Account D", "GENERAL", null, "2026-05-01");
    // An open account has nothing to offer as a final reconciliation
    finalReconciliation(d)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.closedDate").doesNotExist())
        .andExpect(jsonPath("$.closingMonthEnd").doesNotExist())
        .andExpect(jsonPath("$.months").isEmpty());
    onDay(
        LocalDate.of(2026, 5, 20),
        () -> firm.close(d).andExpect(status().isOk()),
        trustAccountService);
    var juneDetail =
        "This trust account closed on 20 May 2026. Only a month up to May 2026, the month it"
            + " closed in, can still be reconciled.";

    var statement =
        books.statementDirect(
            d, LocalDate.of(2026, 6, 1), LocalDate.of(2026, 6, 5), "0.00", "0.00");
    var draft =
        draftDirect(d, LocalDate.of(2026, 6, 5), statement, ReconciliationStatus.DRAFT.name());
    var expected = "{\"expectedBankStatementId\":\"%s\"}".formatted(statement);
    onDay(
        LocalDate.of(2026, 6, 10),
        () -> {
          for (var step : List.of("calculate", "complete")) {
            mockMvc
                .perform(
                    post("/api/trust-reconciliations/" + draft + "/" + step)
                        .with(firm.owner())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(expected))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Account closed"))
                .andExpect(jsonPath("$.detail").value(juneDetail));
          }
        },
        reconciliationService);
    assertThat(statusOfReconciliation(draft)).isEqualTo("DRAFT");

    // The list lock itself refuses a month after the closing month (it is reached only through a
    // completion, which refuses first).
    var completed = new TrustReconciliation(d, LocalDate.of(2026, 6, 30), statement);
    completed.setStatus(ReconciliationStatus.COMPLETED);
    books.as(
        firm.ownerId(),
        () ->
            assertThatThrownBy(() -> monthlyListService.lock(completed))
                .isInstanceOfSatisfying(
                    InvalidStateException.class,
                    e -> {
                      assertThat(e.getBody().getTitle()).isEqualTo("Account closed");
                      assertThat(e.getBody().getDetail()).isEqualTo(juneDetail);
                    }));
  }

  // --- a take-on cutover (fix round 1, CodeRabbit on #1947) ----------------------------------

  private static final LocalDate TAKE_ON = LocalDate.of(2026, 8, 15);
  private static final LocalDate JULY_END = LocalDate.of(2026, 7, 31);
  private static final LocalDate TAKE_ON_CLOSE = LocalDate.of(2026, 9, 10);
  private static final LocalDate AFTER_TAKE_ON_CLOSE = LocalDate.of(2026, 10, 5);
  private static final String BEFORE_TAKE_ON_TITLE = "Month before the take-on";
  private static final String JULY_BEFORE_TAKE_ON =
      "This trust account is closed and July 2026 ends on or before its take-on date, 15 August"
          + " 2026, so that month is in the previous system's books. Only a month after the"
          + " take-on can still be reconciled.";

  /**
   * An account opened on 1 July, taken on at 15 August (a mid-month cutover) and closed on 10
   * September. Its final reconciliation offers August and September only — July ends before the
   * cutover and is in the previous system's books.
   */
  private UUID closedTakenOnAccount(String name) throws Exception {
    var account = firm.account(name, "GENERAL", false, "2026-07-01");
    books.markTakenOn(account, TAKE_ON, books.takeOnBatch(account, TAKE_ON));
    onDay(TAKE_ON_CLOSE, () -> firm.close(account).andExpect(status().isOk()), trustAccountService);
    onDay(
        AFTER_TAKE_ON_CLOSE,
        () ->
            finalReconciliation(account)
                .andExpect(jsonPath("$.months.length()").value(2))
                .andExpect(jsonPath("$.months[0]").value("2026-08-31"))
                .andExpect(jsonPath("$.months[1]").value("2026-09-30")),
        reconciliationService);
    return account;
  }

  /**
   * A statement for a month ending on or before the take-on cutover is refused on a closed account
   * — the same months the final reconciliation leaves out. A statement with lines gets the existing
   * take-on refusal (422, as on an open account); one with only a balance row (no lines, so the
   * take-on refusal does not see it) gets the closed-account refusal.
   */
  @Test
  void onAClosedAccount_aStatementForAMonthBeforeTheTakeOn_isRefused() throws Exception {
    var e = closedTakenOnAccount("Account E");
    onDay(
        AFTER_TAKE_ON_CLOSE,
        () -> {
          importStatement(e, "31/07/2026,Closing balance,0.00,0.00,")
              .andExpect(status().isBadRequest())
              .andExpect(jsonPath("$.title").value(BEFORE_TAKE_ON_TITLE))
              .andExpect(
                  jsonPath("$.detail")
                      .value(
                          "This trust account is closed and July 2026 ends on or before its"
                              + " take-on date, 15 August 2026, so that month is in the previous"
                              + " system's books. Only a statement for a month after the take-on"
                              + " can still be imported."));
          importStatement(e, "20/07/2026,Deposit received,100.00,100.00,RGA-E-JUL")
              .andExpect(status().isUnprocessableEntity())
              .andExpect(jsonPath("$.title").value("Statement before the take-on"));
        },
        reconciliationService);
    assertThat(statementCount(e)).isZero();
  }

  /**
   * A reconciliation to a month end on or before the take-on cutover: refused on a closed account.
   */
  @Test
  void onAClosedAccount_aReconciliationToAMonthBeforeTheTakeOn_isRefused() throws Exception {
    var f = closedTakenOnAccount("Account F");
    var statement = books.statementDirect(f, LocalDate.of(2026, 7, 1), JULY_END, "0.00", "0.00");
    onDay(
        AFTER_TAKE_ON_CLOSE,
        () ->
            createReconciliation(f, JULY_END, statement)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value(BEFORE_TAKE_ON_TITLE))
                .andExpect(jsonPath("$.detail").value(JULY_BEFORE_TAKE_ON)),
        reconciliationService);
    assertThat(reconciliationCount(f)).isZero();
  }

  /** The list lock to a month end on or before the take-on cutover: refused on a closed account. */
  @Test
  void onAClosedAccount_noListLocksForAMonthBeforeTheTakeOn() throws Exception {
    var g = closedTakenOnAccount("Account G");
    var statement = books.statementDirect(g, LocalDate.of(2026, 7, 1), JULY_END, "0.00", "0.00");
    var completed = new TrustReconciliation(g, JULY_END, statement);
    completed.setStatus(ReconciliationStatus.COMPLETED);
    books.as(
        firm.ownerId(),
        () ->
            assertThatThrownBy(() -> monthlyListService.lock(completed))
                .isInstanceOfSatisfying(
                    InvalidStateException.class,
                    ex -> {
                      assertThat(ex.getBody().getTitle()).isEqualTo(BEFORE_TAKE_ON_TITLE);
                      assertThat(ex.getBody().getDetail()).isEqualTo(JULY_BEFORE_TAKE_ON);
                    }));
    assertThat(listCount(g)).isZero();
  }

  /**
   * Characterisation, not RG-a's rule: an OPEN account taken on at a cutover is not refused a
   * statement with only a balance row, or a reconciliation, for a month before its take-on (the
   * only take-on refusal is a statement whose every line is on or before the cutover). Unchanged by
   * RG-a; raised in the PR.
   */
  @Test
  void anOpenAccount_isUnchanged_forAMonthBeforeTheTakeOn() throws Exception {
    var h = firm.account("Account H", "GENERAL", false, "2026-07-01");
    books.markTakenOn(h, TAKE_ON, books.takeOnBatch(h, TAKE_ON));
    onDay(
        AFTER_TAKE_ON_CLOSE,
        () -> {
          var balanceOnly =
              body(
                  importStatement(h, "31/07/2026,Closing balance,0.00,0.00,")
                      .andExpect(status().isCreated()));
          importStatement(h, "20/07/2026,Deposit received,100.00,100.00,RGA-H-JUL")
              .andExpect(status().isUnprocessableEntity())
              .andExpect(jsonPath("$.title").value("Statement before the take-on"));
          createReconciliation(h, JULY_END, id(balanceOnly)).andExpect(status().isCreated());
        },
        reconciliationService);
  }

  /**
   * #1947 review B: an entry dated before the account's opened date widens the start of its months
   * (the firm-wide scope rule) — the final reconciliation and the close warning both start at the
   * entry's month.
   */
  @Test
  void anEntryBeforeTheOpenedDate_startsTheMonthsAtItsMonth() throws Exception {
    var k = firm.account("Account K", "GENERAL", false, "2026-05-01");
    var z = books.newClient("rga client z");
    // Dated before the opened date (posting does not check the opened date; only its edit does).
    books.deposit(k, z, "100.00", LocalDate.of(2026, 4, 10));
    var payment = books.requestPayment(k, z, "100.00", LocalDate.of(2026, 4, 20));
    books.approve(k, payment, approverId, Expected.cashbookAndClient("-100.00"));
    onDay(
        LocalDate.of(2026, 5, 20),
        () -> {
          firm.closeCheck(k)
              .andExpect(status().isOk())
              .andExpect(jsonPath("$.warnings.length()").value(1))
              .andExpect(
                  jsonPath("$.warnings[0]")
                      .value(
                          "2 months are not reconciled: April 2026 and May 2026. You can still"
                              + " reconcile them after the account closes, May 2026 from 31 May"
                              + " 2026."));
          firm.close(k).andExpect(status().isOk());
        },
        trustAccountService,
        closeGuard);
    finalReconciliation(k)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.months.length()").value(2))
        .andExpect(jsonPath("$.months[0]").value("2026-04-30"))
        .andExpect(jsonPath("$.months[1]").value("2026-05-31"));
  }

  // --- helpers ------------------------------------------------------------------------------

  private int statementCount(UUID account) {
    return countFor("bank_statements", account);
  }

  private int reconciliationCount(UUID account) {
    return countFor("trust_reconciliations", account);
  }

  private int listCount(UUID account) {
    return countFor("trust_monthly_lists", account);
  }

  private int countFor(String table, UUID account) {
    return jdbc.queryForObject(
        "SELECT count(*) FROM \"%s\".%s WHERE trust_account_id = ?".formatted(firm.schema(), table),
        Integer.class,
        account);
  }

  /** {@code POST /api/trust-accounts/{id}/bank-statements}: an FNB CSV with one line. */
  private ResultActions importStatement(UUID account, String line) throws Exception {
    var csv =
        """
        FNB Trust Account Statement - Account 62400000000
        Date,Description,Amount,Balance,Reference
        %s
        """
            .formatted(line);
    var file =
        new MockMultipartFile(
            "file", "statement.csv", "text/csv", csv.getBytes(StandardCharsets.UTF_8));
    return mockMvc.perform(
        multipart("/api/trust-accounts/" + account + "/bank-statements")
            .file(file)
            .with(firm.owner()));
  }

  /** {@code GET /api/trust-accounts/{id}/final-reconciliation}: what the screens offer. */
  private ResultActions finalReconciliation(UUID account) throws Exception {
    return mockMvc.perform(
        get("/api/trust-accounts/" + account + "/final-reconciliation").with(firm.owner()));
  }

  private ResultActions createReconciliation(UUID account, LocalDate periodEnd, UUID statementId)
      throws Exception {
    return mockMvc.perform(
        post("/api/trust-accounts/" + account + "/reconciliations")
            .with(firm.owner())
            .contentType(MediaType.APPLICATION_JSON)
            .content(
                "{\"periodEnd\":\"%s\",\"bankStatementId\":\"%s\"}"
                    .formatted(periodEnd, statementId)));
  }

  /**
   * The wizard's order through the public endpoints: create the draft (201), match the statement's
   * one line to {@code transactionId}, calculate, complete (200). Returns the completion's body.
   */
  private String reconcile(UUID account, LocalDate periodEnd, String statement, UUID transactionId)
      throws Exception {
    UUID statementId = id(statement);
    var draft =
        body(createReconciliation(account, periodEnd, statementId).andExpect(status().isCreated()));
    String lineId = JsonPath.read(statement, "$.lines[0].id");
    mockMvc
        .perform(
            post("/api/bank-statement-lines/" + lineId + "/match")
                .with(firm.owner())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"transactionId\":\"%s\"}".formatted(transactionId)))
        .andExpect(status().isOk());
    var expected = "{\"expectedBankStatementId\":\"%s\"}".formatted(statementId);
    mockMvc
        .perform(
            post("/api/trust-reconciliations/" + id(draft) + "/calculate")
                .with(firm.owner())
                .contentType(MediaType.APPLICATION_JSON)
                .content(expected))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.isBalanced").value(true));
    return body(
        mockMvc
            .perform(
                post("/api/trust-reconciliations/" + id(draft) + "/complete")
                    .with(firm.owner())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(expected))
            .andExpect(status().isOk()));
  }

  /** "Trust creditors, all accounts" for March, as the owner reads it (200). */
  private String allAccounts() throws Exception {
    return body(
        mockMvc
            .perform(get(ALL_ACCOUNTS + "?periodEnd=" + MARCH_END).with(firm.owner()))
            .andExpect(status().isOk()));
  }

  private int storedCount() {
    return jdbc.queryForObject(
        "SELECT count(*) FROM \"%s\".trust_firm_monthly_lists WHERE period_end = ?"
            .formatted(firm.schema()),
        Integer.class,
        MARCH_END);
  }

  /** A reconciliation row written straight to the table (no period rules, nothing calculated). */
  private UUID draftDirect(UUID account, LocalDate periodEnd, UUID statementId, String status) {
    var id = UUID.randomUUID();
    jdbc.update(
        """
        INSERT INTO "%s".trust_reconciliations (id, trust_account_id, period_end,
            bank_statement_id, bank_balance, cashbook_balance, client_ledger_total,
            adjusted_bank_balance, status)
        VALUES (?, ?, ?, ?, 0, 0, 0, 0, ?)
        """
            .formatted(firm.schema()),
        id,
        account,
        periodEnd,
        statementId,
        status);
    return id;
  }

  private String statusOfReconciliation(UUID id) {
    return jdbc.queryForObject(
        "SELECT status FROM \"%s\".trust_reconciliations WHERE id = ?".formatted(firm.schema()),
        String.class,
        id);
  }

  private static Object account(String body, UUID account, String field) {
    List<Object> values =
        JsonPath.read(body, "$.accounts[?(@.trustAccountId == '%s')].%s".formatted(account, field));
    assertThat(values).as("account " + account + " listed").hasSize(1);
    return values.getFirst();
  }

  private static UUID id(String body) {
    return UUID.fromString(JsonPath.read(body, "$.id"));
  }

  private static String body(ResultActions result) throws Exception {
    return result.andReturn().getResponse().getContentAsString();
  }
}
