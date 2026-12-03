package io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.reconciliation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import io.b2mash.b2b.b2bstrawman.TestcontainersConfiguration;
import io.b2mash.b2b.b2bstrawman.exception.ResourceConflictException;
import io.b2mash.b2b.b2bstrawman.provisioning.TenantProvisioningService;
import io.b2mash.b2b.b2bstrawman.testutil.TestJwtFactory;
import io.b2mash.b2b.b2bstrawman.testutil.TestMemberHelper;
import io.b2mash.b2b.b2bstrawman.testutil.TrustBooksFixture;
import io.b2mash.b2b.b2bstrawman.testutil.TrustBooksHarness;
import io.b2mash.b2b.b2bstrawman.testutil.TrustBooksHarness.Expected;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.InvestmentBasis;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.investment.InterestPresentation;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.investment.TrustInvestmentService;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.investment.TrustInvestmentService.RecordInvestmentInterestRequest;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.reconciliation.StatementLinePostingService.RecordFromLineRequest;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.reconciliation.TrustReconciliationService.BankStatementResponse;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.reconciliation.TrustReconciliationService.TrustReconciliationResponse;
import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.LockSupport;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Phase 95 follow-up 2b (PR #1926's money review): a stale tab must not record or manually match a
 * line of a statement that no draft reconciliation uses any more. Tab A sits on wizard step 4 of
 * draft D1 on statement S1; tab B continues D1 with S2 (allowed: S1 has nothing recorded) or
 * discards D1; tab A then clicks Record (or Match) on an S1 line. Before the fix it went through
 * and S1 kept a RECORDED line that no reconciliation uses — no screen reaches it to unmatch it, and
 * the same bank movement on S2 cannot be matched to that entry. Record and manual match are now
 * refused (409) unless a DRAFT reconciliation uses the line's statement, checked under the line
 * lock; a re-point and a discard lock every line of the statement they leave, so a Record waiting
 * on its line sees their commit ({@link #aRecordWaitingOnARepoint_isRefusedOnceItCommits}).
 *
 * <p>FU-95-2c: the investments screen's "record interest from a statement line" (648B) follows the
 * same rule — refused (409) unless a DRAFT reconciliation uses the line's statement, whether a
 * draft left it or none ever used it ({@link
 * #investmentsScreen_fromALineOfAStatementNoReconciliationUses_isRefused}); a bank advice (no line)
 * still needs no reconciliation.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class StatementLineStaleTabIntegrationTest {

  private static final String ORG_ID = "org_fu95_2b_stale_tab";
  private static final String OWNER = "user_fu952b_owner";
  private static final LocalDate MARCH_END = LocalDate.of(2026, 3, 31);

  static final String CHANGED_TITLE = "The reconciliation has changed";
  static final String RECORD_REFUSAL =
      "No draft reconciliation uses this bank statement any more: since you opened it, the"
          + " reconciliation was continued with another statement or discarded. Nothing was"
          + " recorded. Reload the reconciliation and work on the statement it now uses.";
  static final String INTEREST_TITLE = "No reconciliation uses this statement";
  static final String INTEREST_REFUSAL =
      "Interest is recorded from a bank statement line only while a draft reconciliation uses"
          + " that line's statement, and no draft uses this one. Nothing was recorded. Start or"
          + " continue the investment account's reconciliation and record the interest from its"
          + " statement, or record it from the bank advice.";
  static final String MATCH_REFUSAL =
      "No draft reconciliation uses this bank statement any more: since you opened it, the"
          + " reconciliation was continued with another statement or discarded. Nothing was"
          + " matched. Reload the reconciliation and work on the statement it now uses.";

  @Autowired private MockMvc mockMvc;
  @Autowired private TenantProvisioningService provisioningService;
  @Autowired private TrustBooksFixture fixture;
  @Autowired private TrustBooksHarness harness;
  @Autowired private TrustReconciliationService reconciliationService;
  @Autowired private StatementLinePostingService postingService;
  @Autowired private TrustInvestmentService investmentService;
  @Autowired private TransactionTemplate transactionTemplate;
  @Autowired private EntityManager entityManager;
  @Autowired private JdbcTemplate jdbc;

  private TrustBooksFixture.Tenant books;
  private UUID memberId;
  private UUID approverId;

  @BeforeAll
  void setup() throws Exception {
    var schema =
        provisioningService.provisionTenant(ORG_ID, "FU-95-2b Stale Tab Org", null).schemaName();
    memberId =
        UUID.fromString(
            TestMemberHelper.syncMember(
                mockMvc, ORG_ID, OWNER, "fu952b@test.com", "FU952b Owner", "owner"));
    approverId =
        UUID.fromString(
            TestMemberHelper.syncMember(
                mockMvc,
                ORG_ID,
                "user_fu952b_admin",
                "fu952b-admin@test.com",
                "FU952b Admin",
                "admin"));
    fixture.enableTrustModule(schema);
    books = fixture.tenant(schema, ORG_ID, memberId);
  }

  @AfterAll
  void booksStayBalanced() {
    books.as(memberId, () -> harness.assertFirmBalanced(books.today()));
  }

  // --- the stale tab, one step after the other ------------------------------------------------

  /**
   * Record after a re-point: D1 is continued with S2 in tab B; tab A's Record on an S1 line is
   * refused and moves nothing. The same Record on the statement the draft now uses goes through.
   */
  @Test
  void record_afterTheDraftMovedToAnotherStatement_isRefused() throws Exception {
    var account = books.freshAccount(false);
    var s1 = importStatement(account, "fu952b-rp-s1.csv", "05/03/2026,Interest,5.00,5.00,B-RP1");
    var draft = createAndCalculate(account, MARCH_END, s1.id());
    var s2 = importStatement(account, "fu952b-rp-s2.csv", "06/03/2026,Interest,5.00,5.00,B-RP2");
    createHttp(account, "2026-03-31", s2.id()).andExpect(status().isCreated());
    assertThat(reconciliationStatement(draft.id())).isEqualTo(s2.id());

    var s1Line = s1.lines().getFirst().id();
    var response = recordRefusedMovingNothing(account, s1Line, FUND_INTEREST);
    assertThat(response.getStatus()).isEqualTo(409);
    assertThat(response.getContentAsString())
        .contains("\"title\":\"" + CHANGED_TITLE + "\"")
        .contains(RECORD_REFUSAL);
    assertThat(lineState(s1Line)).isEqualTo("UNMATCHED/null");
    assertThat(matchedCount(s1.id())).isZero();

    // The statement the draft now uses records as before
    recordHttp(s2.lines().getFirst().id(), FUND_INTEREST).andExpect(status().isCreated());
  }

  /** Record after a discard: tab B discarded D1; tab A's Record is refused and moves nothing. */
  @Test
  void record_afterTheDraftWasDiscarded_isRefused() throws Exception {
    var account = books.freshAccount(false);
    var s1 = importStatement(account, "fu952b-dc.csv", "05/03/2026,Bank fee,-2.00,-2.00,B-DC");
    var draft = createAndCalculate(account, MARCH_END, s1.id());
    discardHttp(draft.id()).andExpect(status().isNoContent());

    var line = s1.lines().getFirst().id();
    var response = recordRefusedMovingNothing(account, line, BANK_CHARGE);
    assertThat(response.getStatus()).isEqualTo(409);
    assertThat(response.getContentAsString())
        .contains("\"title\":\"" + CHANGED_TITLE + "\"")
        .contains(RECORD_REFUSAL);
    assertThat(lineState(line)).isEqualTo("UNMATCHED/null");
  }

  /** Manual match after a re-point: refused; the line stays unmatched and the row unlinked. */
  @Test
  void manualMatch_afterTheDraftMovedToAnotherStatement_isRefused() throws Exception {
    var account = books.freshAccount(false);
    var client = books.newClient("fu952b match repoint");
    var deposit = books.deposit(account, client, "700.00", LocalDate.of(2026, 3, 9));
    var s1 = importStatement(account, "fu952b-mr-s1.csv", "09/03/2026,Deposit,700.00,700.00,B-MR1");
    var draft = createAndCalculate(account, MARCH_END, s1.id());
    // S2 (a fuller statement for the same period) holds the same bank movement and ends later
    var s2 =
        importStatement(
            account,
            "fu952b-mr-s2.csv",
            "09/03/2026,Deposit,700.00,700.00,B-MR2",
            "12/03/2026,Bank fee,-1.00,699.00,B-MR2F");
    createHttp(account, "2026-03-31", s2.id()).andExpect(status().isCreated());
    assertThat(reconciliationStatement(draft.id())).isEqualTo(s2.id());

    var s1Line = s1.lines().getFirst().id();
    matchHttp(s1Line, deposit)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.title").value(CHANGED_TITLE))
        .andExpect(jsonPath("$.detail").value(MATCH_REFUSAL));
    assertThat(lineState(s1Line)).isEqualTo("UNMATCHED/null");
    assertThat(linkedLine(deposit)).isNull();
    assertThat(matchedCount(s1.id())).isZero();

    // The same deposit still matches the line of the statement the draft now uses
    matchHttp(s2.lines().getFirst().id(), deposit).andExpect(status().isOk());
    assertThat(linkedLine(deposit)).isEqualTo(s2.lines().getFirst().id());
  }

  /** Manual match after a discard: refused; the line stays unmatched and the row unlinked. */
  @Test
  void manualMatch_afterTheDraftWasDiscarded_isRefused() throws Exception {
    var account = books.freshAccount(false);
    var client = books.newClient("fu952b match discard");
    var deposit = books.deposit(account, client, "800.00", LocalDate.of(2026, 3, 10));
    var s1 = importStatement(account, "fu952b-md.csv", "10/03/2026,Deposit,800.00,800.00,B-MD");
    var draft = createAndCalculate(account, MARCH_END, s1.id());
    discardHttp(draft.id()).andExpect(status().isNoContent());

    var line = s1.lines().getFirst().id();
    matchHttp(line, deposit)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.title").value(CHANGED_TITLE))
        .andExpect(jsonPath("$.detail").value(MATCH_REFUSAL));
    assertThat(lineState(line)).isEqualTo("UNMATCHED/null");
    assertThat(linkedLine(deposit)).isNull();
  }

  /**
   * The wizard's Record as section 86(4) interest (delegated to the investment service, its own
   * lock order) falls under the same rule: after a discard it is refused and posts neither the
   * client's 95% nor the Fund's 5%.
   */
  @Test
  void recordInvestmentInterest_afterTheDraftWasDiscarded_isRefused() throws Exception {
    var funding = books.freshAccount(false);
    var investmentAccount = books.freshInvestmentAccount(InvestmentBasis.CLIENT_INSTRUCTION);
    var client = books.newClient("fu952b s86(4)");
    books.deposit(funding, client, "2000.00");
    var placed = books.requestPlacement(funding, investmentAccount, client, "2000.00");
    books.approvePlacement(
        funding,
        Expected.cashbookAndClient("-2000.00"),
        investmentAccount,
        Expected.cashbookAndInvestment("2000.00"),
        placed.depositTransactionId(),
        approverId);
    var statement =
        importStatement(
            investmentAccount, "fu952b-inv.csv", "05/03/2026,Interest,100.00,100.00,B-INV");
    var draft = createAndCalculate(investmentAccount, MARCH_END, statement.id());
    discardHttp(draft.id()).andExpect(status().isNoContent());

    var line = statement.lines().getFirst().id();
    var body =
        "{\"classification\":\"INVESTMENT_INTEREST\",\"investmentId\":\""
            + placed.id()
            + "\",\"presentation\":\"GROSS\"}";
    var response = recordRefusedMovingNothing(investmentAccount, line, body);
    assertThat(response.getStatus()).isEqualTo(409);
    assertThat(response.getContentAsString())
        .contains("\"title\":\"" + CHANGED_TITLE + "\"")
        .contains(RECORD_REFUSAL);
    assertThat(lineState(line)).isEqualTo("UNMATCHED/null");
    assertThat(interestEntries(placed.id())).isZero();
  }

  // --- the investments screen's Record interest from a line (FU-95-2c) -------------------------

  /**
   * FU-95-2c: the investments screen records interest from a line of a statement a draft has left
   * (here continued with S2, which holds the same bank movement) — it is refused, and neither the
   * client's 95% nor anything else moves. The same movement on S2, the statement the draft uses,
   * records as before.
   */
  @Test
  void investmentsScreen_fromALineOfAStatementTheDraftLeft_isRefused() throws Exception {
    var placed = placedInvestment("fu952c left", "4000.00");
    var s1 =
        importStatement(
            placed.account(), "fu952c-left-s1.csv", "05/03/2026,Interest,95.00,95.00,B-L1");
    var draft = createAndCalculate(placed.account(), MARCH_END, s1.id());
    var s2 =
        importStatement(
            placed.account(),
            "fu952c-left-s2.csv",
            "05/03/2026,Interest,95.00,95.00,B-L2",
            "12/03/2026,Bank fee,-1.00,94.00,B-L2F");
    createHttp(placed.account(), "2026-03-31", s2.id()).andExpect(status().isCreated());
    assertThat(reconciliationStatement(draft.id())).isEqualTo(s2.id());

    var s1Line = s1.lines().getFirst().id();
    var response = recordInterestRefusedMovingNothing(placed, s1Line);
    assertThat(response.getStatus()).isEqualTo(409);
    assertThat(response.getContentAsString())
        .contains("\"title\":\"" + INTEREST_TITLE + "\"")
        .contains(INTEREST_REFUSAL);
    assertThat(lineState(s1Line)).isEqualTo("UNMATCHED/null");
    assertThat(interestEntries(placed.id())).isZero();

    // The same movement on the statement the draft uses records as before
    var s2Line = s2.lines().getFirst().id();
    recordInterestFrom(placed, s2Line);
    assertThat(lineState(s2Line)).isEqualTo("RECORDED/INVESTMENT_INTEREST");
  }

  /** FU-95-2c: after the draft is discarded its statement's line is refused; nothing moves. */
  @Test
  void investmentsScreen_fromALineOfADiscardedDraftsStatement_isRefused() throws Exception {
    var placed = placedInvestment("fu952c discarded", "4000.00");
    var statement =
        importStatement(
            placed.account(), "fu952c-discarded.csv", "05/03/2026,Interest,95.00,95.00,B-DD");
    var draft = createAndCalculate(placed.account(), MARCH_END, statement.id());
    discardHttp(draft.id()).andExpect(status().isNoContent());

    var line = statement.lines().getFirst().id();
    var response = recordInterestRefusedMovingNothing(placed, line);
    assertThat(response.getStatus()).isEqualTo(409);
    assertThat(response.getContentAsString()).contains(INTEREST_REFUSAL);
    assertThat(lineState(line)).isEqualTo("UNMATCHED/null");
    assertThat(interestEntries(placed.id())).isZero();
  }

  /**
   * FU-95-2c (was {@code theInvestmentsScreen_stillRecordsInterestFromALine_withNoDraft}, 648B): a
   * line of a statement no reconciliation has ever used is refused too. Once recorded, such a line
   * could not be unmatched from any screen (the wizard never opens an imported statement), the
   * statement could not be replaced or discarded, and the same movement on the statement the
   * reconciliation later uses could be recorded a second time.
   */
  @Test
  void investmentsScreen_fromALineOfAStatementNoReconciliationUses_isRefused() throws Exception {
    var placed = placedInvestment("fu952c never used", "3000.00");
    var statement =
        importStatement(
            placed.account(), "fu952c-never.csv", "05/03/2026,Interest,95.00,95.00,B-NU");

    var line = statement.lines().getFirst().id();
    var response = recordInterestRefusedMovingNothing(placed, line);
    assertThat(response.getStatus()).isEqualTo(409);
    assertThat(response.getContentAsString())
        .contains("\"title\":\"" + INTEREST_TITLE + "\"")
        .contains(INTEREST_REFUSAL);
    assertThat(lineState(line)).isEqualTo("UNMATCHED/null");
    assertThat(interestEntries(placed.id())).isZero();
  }

  /** Unchanged: while a draft uses the statement, the investments screen records from its line. */
  @Test
  void investmentsScreen_fromALineOfTheDraftsStatement_records() {
    var placed = placedInvestment("fu952c draft", "3000.00");
    var statement =
        importStatement(
            placed.account(), "fu952c-draft.csv", "05/03/2026,Interest,95.00,95.00,B-DR");
    createAndCalculate(placed.account(), MARCH_END, statement.id());

    var line = statement.lines().getFirst().id();
    recordInterestFrom(placed, line);
    assertThat(lineState(line)).isEqualTo("RECORDED/INVESTMENT_INTEREST");
  }

  /** Unchanged: a bank advice (no statement line) needs no reconciliation at all. */
  @Test
  void investmentsScreen_fromABankAdvice_needsNoDraft() {
    var placed = placedInvestment("fu952c advice", "3000.00");
    books.recordInterest(
        placed.account(),
        Expected.cashbookAndInvestment("95.00"),
        placed.id(),
        new RecordInvestmentInterestRequest(
            LocalDate.of(2026, 3, 5),
            new BigDecimal("100.00"),
            null,
            InterestPresentation.NET,
            null));
    assertThat(interestEntries(placed.id())).isEqualTo(1L);
  }

  // --- the stale tab, at the same time ---------------------------------------------------------

  /**
   * Tab B's re-point is held open after it has locked S1's lines; tab A's Record on an S1 line is
   * observed blocked on it, then B commits: A re-reads after its line lock, finds no draft on S1
   * and is refused (409). Nothing is recorded.
   */
  @Test
  void aRecordWaitingOnARepoint_isRefusedOnceItCommits() throws Exception {
    var account = books.freshAccount(false);
    var s1 = importStatement(account, "fu952b-r1-s1.csv", "05/03/2026,Interest,5.00,5.00,B-R1");
    var draft = createAndCalculate(account, MARCH_END, s1.id());
    var s2 = importStatement(account, "fu952b-r1-s2.csv", "06/03/2026,Interest,5.00,5.00,B-R1B");
    var line = s1.lines().getFirst().id();

    var race =
        race(
            () -> reconciliationService.createReconciliation(account, MARCH_END, s2.id()),
            () -> postingService.recordFromLine(line, fundInterestRequest()));

    assertThat(race.secondBlockedOnFirst()).as("the Record waited on the re-point").isTrue();
    assertRefused(race.second(), RECORD_REFUSAL);
    assertThat(reconciliationStatement(draft.id())).isEqualTo(s2.id());
    assertThat(lineState(line)).isEqualTo("UNMATCHED/null");
    assertThat(rowsLinkedTo(line)).isZero();
  }

  /** As above with a discard: the waiting Record is refused once the discard commits. */
  @Test
  void aRecordWaitingOnADiscard_isRefusedOnceItCommits() throws Exception {
    var account = books.freshAccount(false);
    var s1 = importStatement(account, "fu952b-r2.csv", "05/03/2026,Interest,5.00,5.00,B-R2");
    var draft = createAndCalculate(account, MARCH_END, s1.id());
    var line = s1.lines().getFirst().id();

    var race =
        race(
            () -> reconciliationService.discardReconciliation(draft.id()),
            () -> postingService.recordFromLine(line, fundInterestRequest()));

    assertThat(race.secondBlockedOnFirst()).as("the Record waited on the discard").isTrue();
    assertRefused(race.second(), RECORD_REFUSAL);
    assertThat(lineState(line)).isEqualTo("UNMATCHED/null");
    assertThat(rowsLinkedTo(line)).isZero();
  }

  /** As above for a manual match waiting on a discard. */
  @Test
  void aManualMatchWaitingOnADiscard_isRefusedOnceItCommits() throws Exception {
    var account = books.freshAccount(false);
    var client = books.newClient("fu952b race match");
    var deposit = books.deposit(account, client, "900.00", LocalDate.of(2026, 3, 11));
    var s1 = importStatement(account, "fu952b-r3.csv", "11/03/2026,Deposit,900.00,900.00,B-R3");
    var draft = createAndCalculate(account, MARCH_END, s1.id());
    var line = s1.lines().getFirst().id();

    var race =
        race(
            () -> reconciliationService.discardReconciliation(draft.id()),
            () -> reconciliationService.manualMatch(line, deposit));

    assertThat(race.secondBlockedOnFirst()).as("the match waited on the discard").isTrue();
    assertRefused(race.second(), MATCH_REFUSAL);
    assertThat(lineState(line)).isEqualTo("UNMATCHED/null");
    assertThat(linkedLine(deposit)).isNull();
  }

  /**
   * FU-95-2c, as above for the investments screen: its Record interest from an S1 line waits on a
   * re-point that holds S1's lines, then finds no draft on S1 and is refused. Nothing is recorded.
   */
  @Test
  void anInvestmentsScreenRecordWaitingOnARepoint_isRefusedOnceItCommits() throws Exception {
    var placed = placedInvestment("fu952c race", "3000.00");
    var s1 =
        importStatement(
            placed.account(), "fu952c-r-s1.csv", "05/03/2026,Interest,95.00,95.00,B-CR1");
    var draft = createAndCalculate(placed.account(), MARCH_END, s1.id());
    var s2 =
        importStatement(
            placed.account(), "fu952c-r-s2.csv", "06/03/2026,Bank fee,-1.00,-1.00,B-CR2");
    var line = s1.lines().getFirst().id();

    var race =
        race(
            () -> reconciliationService.createReconciliation(placed.account(), MARCH_END, s2.id()),
            () -> investmentService.recordInterest(placed.id(), interestRequest(line)));

    assertThat(race.secondBlockedOnFirst()).as("the record waited on the re-point").isTrue();
    assertThat(race.second())
        .as("the stale record is refused")
        .isInstanceOfSatisfying(
            ResourceConflictException.class,
            e -> {
              assertThat(e.getBody().getTitle()).isEqualTo(INTEREST_TITLE);
              assertThat(e.getBody().getDetail()).isEqualTo(INTEREST_REFUSAL);
            });
    assertThat(reconciliationStatement(draft.id())).isEqualTo(s2.id());
    assertThat(lineState(line)).isEqualTo("UNMATCHED/null");
    assertThat(interestEntries(placed.id())).isZero();
  }

  // --- helpers ---------------------------------------------------------------------------------

  /** A section 86(4) investment placed and approved: its investment account and its id. */
  private record Placed(UUID account, UUID id) {}

  private Placed placedInvestment(String clientName, String amount) {
    var funding = books.freshAccount(false);
    var investmentAccount = books.freshInvestmentAccount(InvestmentBasis.CLIENT_INSTRUCTION);
    var client = books.newClient(clientName);
    books.deposit(funding, client, amount);
    var placed = books.requestPlacement(funding, investmentAccount, client, amount);
    books.approvePlacement(
        funding,
        Expected.cashbookAndClient("-" + amount),
        investmentAccount,
        Expected.cashbookAndInvestment(amount),
        placed.depositTransactionId(),
        approverId);
    return new Placed(investmentAccount, placed.id());
  }

  /** The investments screen's entry from a NET R95,00 line dated 5 March: gross R100,00. */
  private static RecordInvestmentInterestRequest interestRequest(UUID lineId) {
    return new RecordInvestmentInterestRequest(
        LocalDate.of(2026, 3, 5), new BigDecimal("100.00"), null, InterestPresentation.NET, lineId);
  }

  /** Records {@link #interestRequest} on the investments screen's path; the client's 95% moves. */
  private void recordInterestFrom(Placed placed, UUID lineId) {
    books.recordInterest(
        placed.account(),
        Expected.cashbookAndInvestment("95.00"),
        placed.id(),
        interestRequest(lineId));
  }

  /** POSTs {@link #interestRequest} and asserts (harness) that no balance of the account moved. */
  private MockHttpServletResponse recordInterestRefusedMovingNothing(Placed placed, UUID lineId) {
    var body =
        "{\"entryDate\":\"2026-03-05\",\"grossAmount\":100.00,\"presentation\":\"NET\","
            + "\"bankStatementLineId\":\""
            + lineId
            + "\"}";
    var response = new MockHttpServletResponse[1];
    books.as(
        memberId,
        () ->
            harness.assertMoves(
                placed.account(),
                Expected.none(),
                () -> {
                  try {
                    response[0] =
                        mockMvc
                            .perform(
                                post("/api/trust-investments/{id}/interest", placed.id())
                                    .with(owner())
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content(body))
                            .andReturn()
                            .getResponse();
                  } catch (Exception e) {
                    throw new IllegalStateException(e);
                  }
                }));
    return response[0];
  }

  private static final String FUND_INTEREST = "{\"classification\":\"FUND_INTEREST\"}";
  private static final String BANK_CHARGE =
      "{\"classification\":\"BANK_CHARGE\",\"chargeRecoverable\":false,\"chargeVatAmount\":0}";

  private static RecordFromLineRequest fundInterestRequest() {
    return new RecordFromLineRequest(
        StatementLineClassification.FUND_INTEREST, null, null, null, null, null, null, null);
  }

  private static void assertRefused(Throwable failure, String detail) {
    assertThat(failure)
        .as("the stale write is refused")
        .isInstanceOfSatisfying(
            ResourceConflictException.class,
            e -> {
              assertThat(e.getBody().getStatus()).isEqualTo(409);
              assertThat(e.getBody().getTitle()).isEqualTo(CHANGED_TITLE);
              assertThat(e.getBody().getDetail()).isEqualTo(detail);
            });
  }

  /** POSTs the Record and asserts (harness) that no balance of {@code account} moved. */
  private MockHttpServletResponse recordRefusedMovingNothing(UUID account, UUID line, String body) {
    var response = new MockHttpServletResponse[1];
    books.as(
        memberId,
        () ->
            harness.assertMoves(
                account,
                Expected.none(),
                () -> {
                  try {
                    response[0] = recordHttp(line, body).andReturn().getResponse();
                  } catch (Exception e) {
                    throw new IllegalStateException(e);
                  }
                }));
    return response[0];
  }

  private org.springframework.test.web.servlet.request.RequestPostProcessor owner() {
    return TestJwtFactory.ownerJwt(ORG_ID, OWNER);
  }

  private ResultActions recordHttp(UUID lineId, String body) throws Exception {
    return mockMvc.perform(
        post("/api/bank-statement-lines/{id}/record", lineId)
            .with(owner())
            .contentType(MediaType.APPLICATION_JSON)
            .content(body));
  }

  private ResultActions matchHttp(UUID lineId, UUID transactionId) throws Exception {
    return mockMvc.perform(
        post("/api/bank-statement-lines/{id}/match", lineId)
            .with(owner())
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"transactionId\":\"" + transactionId + "\"}"));
  }

  private ResultActions discardHttp(UUID reconciliationId) throws Exception {
    return mockMvc.perform(
        post("/api/trust-reconciliations/{id}/discard", reconciliationId).with(owner()));
  }

  private ResultActions createHttp(UUID account, String periodEnd, UUID statementId)
      throws Exception {
    return mockMvc.perform(
        post("/api/trust-accounts/{id}/reconciliations", account)
            .with(owner())
            .contentType(MediaType.APPLICATION_JSON)
            .content(
                "{\"periodEnd\":\""
                    + periodEnd
                    + "\",\"bankStatementId\":\""
                    + statementId
                    + "\"}"));
  }

  private TrustReconciliationResponse createAndCalculate(
      UUID account, LocalDate periodEnd, UUID statementId) {
    var recon = new TrustReconciliationResponse[1];
    books.as(
        memberId,
        () -> {
          var created = reconciliationService.createReconciliation(account, periodEnd, statementId);
          recon[0] =
              reconciliationService.calculateReconciliation(
                  created.id(), created.bankStatementId());
        });
    return recon[0];
  }

  private BankStatementResponse importStatement(UUID account, String fileName, String... lines) {
    var csv =
        """
        FNB Trust Account Statement - Account 62400000000
        Date,Description,Amount,Balance,Reference
        %s
        """
            .formatted(String.join("\n", lines));
    var file =
        new MockMultipartFile("file", fileName, "text/csv", csv.getBytes(StandardCharsets.UTF_8));
    var statement = new BankStatementResponse[1];
    books.as(
        memberId, () -> statement[0] = reconciliationService.importBankStatement(account, file));
    return statement[0];
  }

  // Read-only evidence of persisted state

  /** "STATUS/classification" of a line. */
  private String lineState(UUID lineId) {
    return jdbc.queryForObject(
        "SELECT match_status || '/' || coalesce(classification, 'null')"
            + " FROM \"%s\".bank_statement_lines WHERE id = ?".formatted(books.schema()),
        String.class,
        lineId);
  }

  private int matchedCount(UUID statementId) {
    return jdbc.queryForObject(
        "SELECT matched_count FROM \"%s\".bank_statements WHERE id = ?".formatted(books.schema()),
        Integer.class,
        statementId);
  }

  private UUID reconciliationStatement(UUID reconciliationId) {
    return jdbc.queryForObject(
        "SELECT bank_statement_id FROM \"%s\".trust_reconciliations WHERE id = ?"
            .formatted(books.schema()),
        UUID.class,
        reconciliationId);
  }

  private UUID linkedLine(UUID transactionId) {
    return jdbc.queryForObject(
        "SELECT bank_statement_line_id FROM \"%s\".trust_transactions WHERE id = ?"
            .formatted(books.schema()),
        UUID.class,
        transactionId);
  }

  private long rowsLinkedTo(UUID lineId) {
    return jdbc.queryForObject(
        "SELECT count(*) FROM \"%s\".trust_transactions WHERE bank_statement_line_id = ?"
            .formatted(books.schema()),
        Long.class,
        lineId);
  }

  private long interestEntries(UUID investmentId) {
    return jdbc.queryForObject(
        "SELECT count(*) FROM \"%s\".trust_investment_interest WHERE investment_id = ?"
            .formatted(books.schema()),
        Long.class,
        investmentId);
  }

  // --- race (pattern: MakePrimaryRaceIntegrationTest) ------------------------------------------

  /** The second operation's failure (null = succeeded) and whether it was seen blocked. */
  private record RaceOutcome(Throwable second, boolean secondBlockedOnFirst) {}

  /**
   * Runs {@code first} in a transaction held open after it returns, starts {@code second} on
   * another thread, waits (bounded) until it is blocked by {@code first}'s backend or has finished,
   * then commits {@code first}, which must succeed.
   */
  private RaceOutcome race(Runnable first, Runnable second) throws Exception {
    var firstDone = new CountDownLatch(1);
    var releaseFirst = new CountDownLatch(1);
    var firstError = new AtomicReference<Throwable>();
    var secondError = new AtomicReference<Throwable>();
    var secondFinished = new AtomicBoolean(false);
    var firstPid = new AtomicInteger();
    Thread firstThread =
        Thread.ofPlatform()
            .start(
                () -> {
                  try {
                    books.as(
                        memberId,
                        () ->
                            transactionTemplate.executeWithoutResult(
                                tx -> {
                                  first.run();
                                  firstPid.set(
                                      ((Number)
                                              entityManager
                                                  .createNativeQuery("SELECT pg_backend_pid()")
                                                  .getSingleResult())
                                          .intValue());
                                  firstDone.countDown();
                                  await(releaseFirst);
                                }));
                  } catch (Throwable t) {
                    firstError.set(t);
                    firstDone.countDown();
                  }
                });
    assertThat(firstDone.await(30, TimeUnit.SECONDS)).isTrue();
    assertThat(firstError.get()).as("the first operation").isNull();

    Thread secondThread =
        Thread.ofPlatform()
            .start(
                () -> {
                  try {
                    books.as(memberId, second);
                  } catch (Throwable t) {
                    secondError.set(t);
                  } finally {
                    secondFinished.set(true);
                  }
                });
    boolean blocked;
    try {
      blocked = awaitBlockedByOrFinished(firstPid.get(), secondFinished);
    } finally {
      releaseFirst.countDown();
      join(firstThread);
      join(secondThread);
    }
    assertThat(firstError.get()).as("the first operation's commit").isNull();
    return new RaceOutcome(secondError.get(), blocked);
  }

  /** True once a backend is blocked by {@code holderPid}; false if the waiter finished first. */
  private boolean awaitBlockedByOrFinished(int holderPid, AtomicBoolean waiterFinished) {
    long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
    while (System.nanoTime() < deadline) {
      Long blocked =
          jdbc.queryForObject(
              "SELECT count(*) FROM pg_stat_activity WHERE ? = ANY(pg_blocking_pids(pid))",
              Long.class,
              holderPid);
      if (blocked != null && blocked > 0) {
        return true;
      }
      if (waiterFinished.get()) {
        return false;
      }
      LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(10)); // poll interval
    }
    throw new AssertionError("the second operation neither blocked nor finished within 30 s");
  }

  private static void join(Thread thread) throws InterruptedException {
    thread.join(60_000);
    assertThat(thread.isAlive()).as("thread finished within 60 s").isFalse();
  }

  private static void await(CountDownLatch latch) {
    try {
      latch.await(60, TimeUnit.SECONDS);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }
}
