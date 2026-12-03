package io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.reconciliation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import io.b2mash.b2b.b2bstrawman.TestcontainersConfiguration;
import io.b2mash.b2b.b2bstrawman.provisioning.TenantProvisioningService;
import io.b2mash.b2b.b2bstrawman.testutil.TestJwtFactory;
import io.b2mash.b2b.b2bstrawman.testutil.TestMemberHelper;
import io.b2mash.b2b.b2bstrawman.testutil.TrustBooksFixture;
import io.b2mash.b2b.b2bstrawman.testutil.TrustBooksHarness;
import io.b2mash.b2b.b2bstrawman.testutil.TrustBooksHarness.Expected;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.InvestmentBasis;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.investment.InterestPresentation;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.investment.TrustInvestmentService.RecordInvestmentInterestRequest;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.reconciliation.TrustReconciliationService.BankStatementResponse;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.reconciliation.TrustReconciliationService.MatchResult;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.reconciliation.TrustReconciliationService.TrustReconciliationResponse;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.UUID;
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
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

/**
 * Phase 95 follow-up 2 (FU-95-1 / F-678A-1 / D-46 and D-97 / F-679B-13, one PR by founder ruling):
 * a DRAFT reconciliation can be discarded ({@code POST /api/trust-reconciliations/{id}/discard}).
 * The discard deletes the draft and releases the matches on its statement; no money moves. It is
 * refused while a line of the statement is recorded from the statement (review round 2, H1/H2: a
 * released recorded line could be posted twice, or its entry never reversed) — the user unmatches
 * it first, which reverses its entry. The statement is then no longer in use, so its own Discard /
 * Replace rules apply as before, and the close guard's "Complete or discard it first." is true.
 *
 * <p>The red reproductions (written against unmodified code, through HTTP so they compile there):
 * {@link #aDraft_isDiscarded_andTheAccountThenCloses} (FU-95-1: the close stays blocked for ever),
 * {@link #aDraftWithARecordedLine_isRefused_untilUnmatched_thenFreesTheStatement} (D-97: the
 * statement can be neither re-imported, replaced nor discarded while the draft holds it), and, on
 * the first fix ({@code 0eda06a48}), {@link #twoIdenticalRecordedCharges_areNeverPostedTwice},
 * {@link #aRecordedCharge_unmatchedAndRecordedAgain_isOneCharge} and {@link
 * #aRecordedUnidentifiedDeposit_staysReversible}.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class TrustReconciliationDiscardDraftIntegrationTest {

  private static final String ORG_ID = "org_fu95_2_discard_draft";
  private static final String OWNER = "user_fu952_owner";
  private static final String MEMBER = "user_fu952_member";
  private static final String OTHER_ORG_ID = "org_fu95_2_other_firm";
  private static final String OTHER_OWNER = "user_fu952_other_owner";
  private static final LocalDate MARCH_END = LocalDate.of(2026, 3, 31);

  @Autowired private MockMvc mockMvc;
  @Autowired private TenantProvisioningService provisioningService;
  @Autowired private TrustBooksFixture fixture;
  @Autowired private TrustBooksHarness harness;
  @Autowired private TrustReconciliationService reconciliationService;
  @Autowired private JdbcTemplate jdbc;

  private TrustBooksFixture.Tenant books;
  private UUID memberId;
  private UUID approverId;

  @BeforeAll
  void setup() throws Exception {
    var schema =
        provisioningService.provisionTenant(ORG_ID, "FU-95-2 Discard Draft Org", null).schemaName();
    memberId =
        UUID.fromString(
            TestMemberHelper.syncMember(
                mockMvc, ORG_ID, OWNER, "fu952@test.com", "FU952 Owner", "owner"));
    approverId =
        UUID.fromString(
            TestMemberHelper.syncMember(
                mockMvc,
                ORG_ID,
                "user_fu952_admin",
                "fu952-admin@test.com",
                "FU952 Admin",
                "admin"));
    TestMemberHelper.syncMember(
        mockMvc, ORG_ID, MEMBER, "fu952-member@test.com", "FU952 Member", "member");
    fixture.enableTrustModule(schema);
    books = fixture.tenant(schema, ORG_ID, memberId);

    var otherSchema =
        provisioningService.provisionTenant(OTHER_ORG_ID, "FU-95-2 Other Firm", null).schemaName();
    TestMemberHelper.syncMember(
        mockMvc, OTHER_ORG_ID, OTHER_OWNER, "fu952-other@test.com", "FU952 Other", "owner");
    fixture.enableTrustModule(otherSchema);
  }

  @AfterAll
  void booksStayBalanced() {
    books.as(memberId, () -> harness.assertFirmBalanced(books.today()));
  }

  // --- red reproductions ---------------------------------------------------------------------

  /**
   * FU-95-1 (F-678A-1): a draft blocks the close with "Complete or discard it first.", but nothing
   * discarded a draft, so a draft that cannot be completed blocked the account for ever. Discarding
   * it removes the blocker; the otherwise empty account then closes.
   */
  @Test
  void aDraft_isDiscarded_andTheAccountThenCloses() throws Exception {
    var account = books.freshAccount(false);
    var statement =
        importStatement(
            account, "fu952-close.csv", "05/03/2026,Unknown credit,50.00,50.00,FU952-C");
    var draft = createAndCalculate(account, MARCH_END, statement.id());

    mockMvc
        .perform(get("/api/trust-accounts/{id}/close-check", account).with(owner()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.canClose").value(false))
        .andExpect(jsonPath("$.blockers[0].kind").value("DRAFT_RECONCILIATION"))
        .andExpect(
            jsonPath("$.blockers[0].message")
                .value(
                    "A reconciliation for 31 March 2026 is in progress. Complete or discard it"
                        + " first."));

    discard(draft.id()).andExpect(status().isNoContent());

    assertThat(reconciliationRows(account)).as("the draft is gone").isZero();
    mockMvc
        .perform(get("/api/trust-accounts/{id}/close-check", account).with(owner()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.canClose").value(true))
        .andExpect(jsonPath("$.blockers").isEmpty());
    mockMvc
        .perform(post("/api/trust-accounts/{id}/close", account).with(owner()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("CLOSED"));
    assertThat(auditCount(draft.id(), "trust_reconciliation.discarded")).isEqualTo(1L);
    assertThat(auditDetail(draft.id(), "period_end")).isEqualTo("2026-03-31");
    assertThat(auditDetail(draft.id(), "bank_statement_id")).isEqualTo(statement.id().toString());
  }

  /**
   * D-97 (F-679B-13, OBS F-4): the wizard matched a deposit and recorded a line from the statement,
   * then the user left. The statement is held: a re-import is a duplicate (409), a replace and a
   * statement discard are refused. The draft's discard is refused too while the line is recorded
   * (review round 2): the user unmatches it in the resumed wizard, which reverses the interest
   * (Fund ledger and cashbook −5), then discards. The discard moves no money: the deposit's match
   * is released, an excluded line stays excluded, and the statement can then be discarded under its
   * own rules.
   */
  @Test
  void aDraftWithARecordedLine_isRefused_untilUnmatched_thenFreesTheStatement() throws Exception {
    var account = books.freshAccount(false);
    var client = books.newClient("fu952 recorded");
    var deposit = books.deposit(account, client, "1000.00", LocalDate.of(2026, 3, 6));
    var statement = importStatement(account, "fu952-rec.csv", RECORDED_LINES);
    assertThat(autoMatch(statement.id()).autoMatched()).isEqualTo(1);
    var draft = createAndCalculate(account, MARCH_END, statement.id());
    var interestLine = statement.lines().get(0).id();
    var excludedLine = statement.lines().get(2).id();
    recordFundInterest(interestLine);
    exclude(excludedLine);
    var interestRow = linkedRow(interestLine);

    // The dead end: the statement the draft holds cannot be taken up again
    importHttp(account, null, "fu952-rec.csv", RECORDED_LINES)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("bank_statement.duplicate_end_date"));
    importHttp(account, statement.id(), "fu952-rec-b.csv", RECORDED_LINES)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.title").value("Cannot replace statement"));
    discardStatement(statement.id())
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.title").value("Cannot discard statement"));
    discard(draft.id())
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.status").value(400))
        .andExpect(jsonPath("$.title").value("Cannot discard reconciliation"))
        .andExpect(jsonPath("$.detail").value(RECORDED_REFUSAL));
    assertThat(lineState(interestLine)).isEqualTo("RECORDED/FUND_INTEREST");

    // Continue → Unmatch the recorded line (reverses the interest) → Discard
    books.as(
        memberId,
        () ->
            harness.assertMoves(
                account,
                Expected.cashbookAndFund("-5.00"),
                () ->
                    perform(
                        () ->
                            mockMvc
                                .perform(
                                    post("/api/bank-statement-lines/{id}/unmatch", interestLine)
                                        .with(owner()))
                                .andExpect(status().isOk()))));
    assertThat(books.statusOf(interestRow)).isEqualTo("REVERSED");
    books.as(
        memberId,
        () ->
            harness.assertMoves(
                account,
                Expected.none(),
                () -> perform(() -> discard(draft.id()).andExpect(status().isNoContent()))));

    assertThat(reconciliationRows(account)).isZero();
    assertThat(linkedLine(deposit)).as("the deposit's match is released").isNull();
    assertThat(books.statusOf(deposit)).as("the deposit stays posted").isEqualTo("RECORDED");
    assertThat(lineState(interestLine)).isEqualTo("UNMATCHED/null");
    var depositLine = statement.lines().get(1).id();
    assertThat(lineState(depositLine)).isEqualTo("UNMATCHED/null");
    assertThat(lineState(excludedLine)).as("an exclusion is kept").isEqualTo("EXCLUDED/null");
    assertThat(matchedCount(statement.id())).isZero();
    assertThat(auditDetail(draft.id(), "released_line_count")).isEqualTo("1");
    assertThat(auditDetail(draft.id(), "released_line_ids")).contains(depositLine.toString());

    discardStatement(statement.id())
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("RETIRED"));
  }

  // --- review round 2 red reproductions (H1a, H1b, H2): a recorded line must not be released -----

  /** The refusal while a line of the draft's statement is RECORDED (orchestrator ruling). */
  private static final String RECORDED_REFUSAL =
      "A line of this draft's statement was recorded from the statement. Unmatch it first (this"
          + " reverses its entry), then discard the draft.";

  /**
   * H1(a): two identical bank charges on one day, no bank reference, both recorded. Had the discard
   * released them, auto-match could not tell the two kept rows apart (tiers 2/3 ambiguous), the
   * lines would stay unmatched and Record would post both charges a second time. The discard is
   * refused while a line is recorded, so the cashbook keeps exactly the two charges.
   */
  @Test
  void twoIdenticalRecordedCharges_areNeverPostedTwice() throws Exception {
    var account = books.freshAccount(false);
    var statement =
        importStatement(
            account,
            "fu952-h1a.csv",
            "05/03/2026,Service fee,-10.00,-10.00,",
            "05/03/2026,Service fee,-10.00,-20.00,");
    var draft = createAndCalculate(account, MARCH_END, statement.id());
    var first = statement.lines().get(0).id();
    var second = statement.lines().get(1).id();
    recordHttp(first, BANK_CHARGE).andExpect(status().isCreated());
    recordHttp(second, BANK_CHARGE).andExpect(status().isCreated());

    var refused = discard(draft.id()).andReturn().getResponse();
    // What the user does next: auto-match, then record whatever is still unmatched
    autoMatch(statement.id());
    recordHttp(first, BANK_CHARGE);
    recordHttp(second, BANK_CHARGE);

    assertThat(cashbookOf(account)).as("two charges, never four").isEqualByComparingTo("-20.00");
    assertThat(refused.getStatus()).as("the discard is refused").isEqualTo(400);
    assertThat(refused.getContentAsString()).contains(RECORDED_REFUSAL);
  }

  /**
   * H1(b): a recorded charge with a reference. Had the discard released it, auto-match would link
   * the kept row back as AUTO_MATCHED (not RECORDED), so Unmatch would only unlink it and Record
   * would post the charge again. With the discard refused, Unmatch reverses the recorded charge and
   * a new Record replaces it: still one charge.
   */
  @Test
  void aRecordedCharge_unmatchedAndRecordedAgain_isOneCharge() throws Exception {
    var account = books.freshAccount(false);
    var statement =
        importStatement(account, "fu952-h1b.csv", "06/03/2026,Service fee,-15.00,-15.00,FU952-H1B");
    var draft = createAndCalculate(account, MARCH_END, statement.id());
    var line = statement.lines().getFirst().id();
    recordHttp(line, BANK_CHARGE).andExpect(status().isCreated());

    var refused = discard(draft.id()).andReturn().getResponse();
    autoMatch(statement.id());
    mockMvc.perform(post("/api/bank-statement-lines/{id}/unmatch", line).with(owner()));
    recordHttp(line, BANK_CHARGE);

    assertThat(cashbookOf(account)).as("one charge, never two").isEqualByComparingTo("-15.00");
    assertThat(refused.getStatus()).as("the discard is refused").isEqualTo(400);
    assertThat(lineState(line)).isEqualTo("RECORDED/BANK_CHARGE");
  }

  /**
   * H2: an unidentified deposit is reversed only by unmatching its RECORDED line (reversal rule
   * OWNER). Had the discard released the line, the deposit could never be reversed. With the
   * discard refused, Unmatch reverses the deposit and its item, and the draft then discards.
   */
  @Test
  void aRecordedUnidentifiedDeposit_staysReversible() throws Exception {
    var account = books.freshAccount(false);
    var statement =
        importStatement(account, "fu952-h2.csv", "08/03/2026,Cash deposit,60.00,60.00,FU952-H2");
    var draft = createAndCalculate(account, MARCH_END, statement.id());
    var line = statement.lines().getFirst().id();
    recordHttp(line, "{\"classification\":\"UNIDENTIFIED_DEPOSIT\"}")
        .andExpect(status().isCreated());
    var row = linkedRow(line);

    var refused = discard(draft.id()).andReturn().getResponse();
    var unmatched =
        mockMvc
            .perform(post("/api/bank-statement-lines/{id}/unmatch", line).with(owner()))
            .andReturn()
            .getResponse();

    assertThat(books.statusOf(row)).as("the deposit can still be reversed").isEqualTo("REVERSED");
    assertThat(unmatched.getStatus()).isEqualTo(200);
    assertThat(itemStatusOfLine(line)).isEqualTo("REVERSED");
    assertThat(refused.getStatus()).as("the discard was refused").isEqualTo(400);
    assertThat(refused.getContentAsString())
        .contains("Cannot discard reconciliation")
        .contains(RECORDED_REFUSAL);
    discard(draft.id()).andExpect(status().isNoContent());
    assertThat(cashbookOf(account)).isEqualByComparingTo("0.00");
  }

  // --- after the discard ---------------------------------------------------------------------

  /**
   * A released match is taken up again: a new reconciliation of the same statement auto-matches the
   * deposit back to its line; the month then balances and completes.
   */
  @Test
  void afterADiscard_theSameStatementMatchesAgain_andCompletes() throws Exception {
    var account = books.freshAccount(false);
    var client = books.newClient("fu952 rematch");
    var deposit = books.deposit(account, client, "1000.00", LocalDate.of(2026, 3, 6));
    var statement =
        importStatement(
            account,
            "fu952-rematch.csv",
            "06/03/2026,Deposit received,1000.00,1000.00,FU952-RE-DEP");
    autoMatch(statement.id());
    var draft = createAndCalculate(account, MARCH_END, statement.id());

    discard(draft.id()).andExpect(status().isNoContent());
    assertThat(linkedLine(deposit)).isNull();

    assertThat(autoMatch(statement.id()).autoMatched()).isEqualTo(1);
    assertThat(linkedLine(deposit)).isEqualTo(statement.lines().getFirst().id());
    var again = createAndCalculate(account, MARCH_END, statement.id());
    assertThat(again.id()).as("a new draft, not the discarded one").isNotEqualTo(draft.id());
    assertThat(again.isBalanced()).isTrue();
    var completed = new TrustReconciliationResponse[1];
    books.as(
        memberId,
        () ->
            completed[0] =
                reconciliationService.completeReconciliation(again.id(), statement.id()));
    assertThat(completed[0].status()).isEqualTo("COMPLETED");
  }

  /**
   * Resume (D-97): the wizard finds the account's draft and its statement through the reads it
   * already has — the draft with its statement, the lines with what was matched and recorded — and
   * the recorded line can be unmatched there, which reverses its entry (unchanged rule).
   */
  @Test
  void aDraft_isFoundAgainByItsAccount_withItsStatementAndMatches() throws Exception {
    var account = books.freshAccount(false);
    var statement =
        importStatement(
            account, "fu952-resume.csv", "05/03/2026,Interest earned,5.00,5.00,FU952-R");
    var draft = createAndCalculate(account, MARCH_END, statement.id());
    var line = statement.lines().getFirst().id();
    recordFundInterest(line);
    var row = linkedRow(line);

    mockMvc
        .perform(get("/api/trust-accounts/{id}/reconciliations", account).with(owner()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[0].id").value(draft.id().toString()))
        .andExpect(jsonPath("$[0].status").value("DRAFT"))
        .andExpect(jsonPath("$[0].bankStatementId").value(statement.id().toString()));
    mockMvc
        .perform(get("/api/bank-statements/{id}", statement.id()).with(owner()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.lines[0].matchStatus").value("RECORDED"));

    books.as(
        memberId,
        () ->
            harness.assertMoves(
                account,
                Expected.cashbookAndFund("-5.00"),
                () ->
                    perform(
                        () ->
                            mockMvc
                                .perform(
                                    post("/api/bank-statement-lines/{id}/unmatch", line)
                                        .with(owner()))
                                .andExpect(status().isOk()))));
    assertThat(lineState(line)).isEqualTo("UNMATCHED/null");
    assertThat(books.statusOf(row)).as("the recorded entry is reversed").isEqualTo("REVERSED");
  }

  // --- review round 5: no silent takeover (rule 3) ----------------------------------------------

  /**
   * Round 5 red: a fresh wizard made a draft on S1 and recorded a line, then (period changed and
   * back) uploaded a different statement S2 and asked for the same period end. Get-or-create
   * re-pointed the draft to S2 and stranded S1 with a RECORDED line no screen can reach — the same
   * bank line could then be recorded again on S2. The re-point is refused while the statement it
   * would leave behind has a recorded line: the draft stays on S1, nothing moves.
   */
  @Test
  void aDraftIsNotRepointedAwayFromAStatementWithARecordedLine() throws Exception {
    var account = books.freshAccount(false);
    var s1 =
        importStatement(
            account, "fu952-r5-s1.csv", "05/03/2026,Interest earned,5.00,5.00,FU952-R5");
    var draft = createAndCalculate(account, MARCH_END, s1.id());
    var line = s1.lines().getFirst().id();
    recordFundInterest(line);
    var s2 =
        importStatement(
            account, "fu952-r5-s2.csv", "10/03/2026,Interest earned,5.00,5.00,FU952-R5-B");

    var response = new org.springframework.mock.web.MockHttpServletResponse[1];
    books.as(
        memberId,
        () ->
            harness.assertMoves(
                account,
                Expected.none(),
                () ->
                    perform(
                        () ->
                            response[0] =
                                mockMvc
                                    .perform(
                                        post("/api/trust-accounts/{id}/reconciliations", account)
                                            .with(owner())
                                            .contentType(MediaType.APPLICATION_JSON)
                                            .content(
                                                "{\"periodEnd\":\"2026-03-31\",\"bankStatementId\":\""
                                                    + s2.id()
                                                    + "\"}"))
                                    .andReturn()
                                    .getResponse())));

    assertThat(reconciliationStatement(draft.id()))
        .as("the draft stays on the statement with the recorded line")
        .isEqualTo(s1.id());
    assertThat(response[0].getStatus()).isEqualTo(400);
    assertThat(response[0].getContentAsString())
        .contains("Cannot change the draft's statement")
        .contains(
            "The draft reconciliation to 31 March 2026 uses statement fu952-r5-s1.csv, and 1 line"
                + " of it was recorded from the statement and created trust entries. Continue the"
                + " draft with that statement and unmatch the line first, which reverses those"
                + " entries.");
    assertThat(lineState(line)).isEqualTo("RECORDED/FUND_INTEREST");
    assertThat(reconciliationRows(account)).isEqualTo(1L);
  }

  /**
   * Round 5 security review: the exemption for a shared statement holds only for a COMPLETED
   * reconciliation (terminal, so no concurrent writer can undo it). Beside a completed
   * reconciliation the recorded line stays reachable for good, so the other draft may move to
   * another statement.
   */
  @Test
  void aStatementKeptByACompletedReconciliation_letsTheOtherDraftMove() throws Exception {
    var account = books.freshAccount(false);
    var s1 =
        importStatement(
            account, "fu952-r5-c1.csv", "05/03/2026,Interest earned,5.00,5.00,FU952-R5C");
    var march = createAndCalculate(account, MARCH_END, s1.id());
    var april = createAndCalculate(account, LocalDate.of(2026, 4, 30), s1.id());
    var line = s1.lines().getFirst().id();
    recordFundInterest(line);
    books.as(memberId, () -> reconciliationService.completeReconciliation(march.id(), s1.id()));
    var s2 =
        importStatement(account, "fu952-r5-c2.csv", "10/04/2026,Bank fee,-1.00,4.00,FU952-R5C-2");

    createHttp(account, "2026-04-30", s2.id())
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.id").value(april.id().toString()))
        .andExpect(jsonPath("$.bankStatementId").value(s2.id().toString()));
    assertThat(lineState(line)).isEqualTo("RECORDED/FUND_INTEREST");
  }

  /**
   * Round 5 security review: another DRAFT on the statement is no exemption — it could be discarded
   * or re-pointed between the read and the re-point (TOCTOU), so the re-point fails closed while
   * the statement has a recorded line.
   */
  @Test
  void aStatementSharedWithAnotherDraftOnly_doesNotExemptTheRepoint() throws Exception {
    var account = books.freshAccount(false);
    var s1 =
        importStatement(
            account, "fu952-r5-d1.csv", "05/03/2026,Interest earned,5.00,5.00,FU952-R5D");
    createAndCalculate(account, MARCH_END, s1.id());
    var april = createAndCalculate(account, LocalDate.of(2026, 4, 30), s1.id());
    recordFundInterest(s1.lines().getFirst().id());
    var s2 =
        importStatement(account, "fu952-r5-d2.csv", "10/04/2026,Bank fee,-1.00,4.00,FU952-R5D-2");

    createHttp(account, "2026-04-30", s2.id())
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.title").value("Cannot change the draft's statement"))
        .andExpect(
            jsonPath("$.detail")
                .value(
                    "The draft reconciliation to 30 April 2026 uses statement fu952-r5-d1.csv,"
                        + " and 1 line of it was recorded from the statement and created trust"
                        + " entries. Continue the draft with that statement and unmatch the line"
                        + " first, which reverses those entries."));
    assertThat(reconciliationStatement(april.id())).isEqualTo(s1.id());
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

  /** A re-point away from a statement with matched lines only keeps today's behaviour. */
  @Test
  void aDraftWithOnlyMatchedLines_isStillRepointedToAnotherStatement() throws Exception {
    var account = books.freshAccount(false);
    var client = books.newClient("fu952 r5 matched");
    books.deposit(account, client, "1000.00", LocalDate.of(2026, 3, 6));
    var s1 =
        importStatement(
            account, "fu952-r5-m1.csv", "06/03/2026,Deposit received,1000.00,1000.00,FU952-R5M");
    autoMatch(s1.id());
    var draft = createAndCalculate(account, MARCH_END, s1.id());
    var s2 =
        importStatement(
            account,
            "fu952-r5-m2.csv",
            "06/03/2026,Deposit received,1000.00,1000.00,FU952-R5M",
            "09/03/2026,Bank charge,-1.00,999.00,FU952-R5M-C");

    mockMvc
        .perform(
            post("/api/trust-accounts/{id}/reconciliations", account)
                .with(owner())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"periodEnd\":\"2026-03-31\",\"bankStatementId\":\"" + s2.id() + "\"}"))
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.id").value(draft.id().toString()))
        .andExpect(jsonPath("$.bankStatementId").value(s2.id().toString()));
    assertThat(reconciliationStatement(draft.id())).isEqualTo(s2.id());
  }

  // --- refusals --------------------------------------------------------------------------------

  /**
   * Section 86(4) interest recorded from a line (two entries, the client's net and the Fund's
   * share, and an interest entry that keeps the line) falls under the same refusal as every
   * recorded line: the discard is refused until the line is unmatched (which reverses them); then
   * it goes through.
   */
  @Test
  void aDraftWithInvestmentInterestRecorded_isRefused_untilTheLineIsUnmatched() throws Exception {
    var funding = books.freshAccount(false);
    var investmentAccount = books.freshInvestmentAccount(InvestmentBasis.CLIENT_INSTRUCTION);
    var client = books.newClient("fu952 s86(4)");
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
            investmentAccount, "fu952-inv.csv", "05/03/2026,Interest,95.00,95.00,FU952-INV");
    var line = statement.lines().getFirst().id();
    // FU-95-2c: the investments screen records from a line only while a draft uses its statement
    var draft = createAndCalculate(investmentAccount, MARCH_END, statement.id());
    books.recordInterest(
        investmentAccount,
        Expected.cashbookAndInvestment("95.00"),
        placed.id(),
        new RecordInvestmentInterestRequest(
            LocalDate.of(2026, 3, 5),
            new BigDecimal("100.00"),
            null,
            InterestPresentation.NET,
            line));

    discard(draft.id())
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.status").value(400))
        .andExpect(jsonPath("$.title").value("Cannot discard reconciliation"))
        .andExpect(jsonPath("$.detail").value(RECORDED_REFUSAL));
    assertThat(reconciliationRows(investmentAccount)).isEqualTo(1L);
    assertThat(lineState(line)).isEqualTo("RECORDED/INVESTMENT_INTEREST");

    mockMvc
        .perform(post("/api/bank-statement-lines/{id}/unmatch", line).with(owner()))
        .andExpect(status().isOk());
    discard(draft.id()).andExpect(status().isNoContent());
    assertThat(reconciliationRows(investmentAccount)).isZero();
  }

  /** A completed reconciliation is a record: it is never discarded, and nothing changes. */
  @Test
  void aCompletedReconciliation_isNotDiscarded() throws Exception {
    var account = books.freshAccount(false);
    var client = books.newClient("fu952 completed");
    books.deposit(account, client, "1000.00", LocalDate.of(2026, 3, 6));
    var statement =
        importStatement(
            account, "fu952-done.csv", "06/03/2026,Deposit received,1000.00,1000.00,FU952-D");
    autoMatch(statement.id());
    var draft = createAndCalculate(account, MARCH_END, statement.id());
    books.as(
        memberId, () -> reconciliationService.completeReconciliation(draft.id(), statement.id()));

    discard(draft.id())
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.status").value(400))
        .andExpect(jsonPath("$.title").value("Cannot discard reconciliation"))
        .andExpect(
            jsonPath("$.detail")
                .value(
                    "The reconciliation to 31 March 2026 is complete. A completed reconciliation"
                        + " is kept as a record and cannot be discarded."));
    assertThat(reconciliationRows(account)).isEqualTo(1L);
    assertThat(lineState(statement.lines().getFirst().id())).isEqualTo("AUTO_MATCHED/null");
  }

  /** Discarding needs MANAGE_TRUST, as creating and completing do; the draft stays. */
  @Test
  void aMemberWithoutManageTrust_cannotDiscard() throws Exception {
    var account = books.freshAccount(false);
    var statement =
        importStatement(account, "fu952-member.csv", "05/03/2026,Unknown credit,9.00,9.00,FU952-M");
    var draft = createAndCalculate(account, MARCH_END, statement.id());

    mockMvc
        .perform(
            post("/api/trust-reconciliations/{id}/discard", draft.id())
                .with(TestJwtFactory.memberJwt(ORG_ID, MEMBER)))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.status").value(403))
        .andExpect(jsonPath("$.title").value("Access denied"))
        .andExpect(jsonPath("$.detail").value("Insufficient permissions for this operation"));
    assertThat(reconciliationRows(account)).isEqualTo(1L);
  }

  /** Tenant isolation: another firm's reconciliation id is not found (404); so is an unknown id. */
  @Test
  void anotherFirmsReconciliation_isNotFound() throws Exception {
    var account = books.freshAccount(false);
    var statement =
        importStatement(account, "fu952-iso.csv", "05/03/2026,Unknown credit,7.00,7.00,FU952-I");
    var draft = createAndCalculate(account, MARCH_END, statement.id());

    mockMvc
        .perform(
            post("/api/trust-reconciliations/{id}/discard", draft.id())
                .with(TestJwtFactory.ownerJwt(OTHER_ORG_ID, OTHER_OWNER)))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.status").value(404));
    assertThat(reconciliationRows(account)).isEqualTo(1L);

    discard(UUID.randomUUID()).andExpect(status().isNotFound());
  }

  /**
   * A statement another reconciliation still uses keeps its matches: they are that reconciliation's
   * work too. Only the discarded draft goes.
   */
  @Test
  void aStatementStillUsedByAnotherReconciliation_keepsItsMatches() throws Exception {
    var account = books.freshAccount(false);
    var client = books.newClient("fu952 shared");
    var deposit = books.deposit(account, client, "1000.00", LocalDate.of(2026, 3, 6));
    var statement =
        importStatement(
            account, "fu952-shared.csv", "06/03/2026,Deposit received,1000.00,1000.00,FU952-S");
    autoMatch(statement.id());
    var march = createAndCalculate(account, MARCH_END, statement.id());
    var april = createAndCalculate(account, LocalDate.of(2026, 4, 30), statement.id());

    discard(march.id()).andExpect(status().isNoContent());

    assertThat(reconciliationRows(account)).isEqualTo(1L);
    assertThat(linkedLine(deposit)).isEqualTo(statement.lines().getFirst().id());
    assertThat(matchedCount(statement.id())).isEqualTo(1);
    assertThat(auditDetail(march.id(), "released_line_count")).isEqualTo("0");
    mockMvc
        .perform(get("/api/trust-reconciliations/{id}", april.id()).with(owner()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("DRAFT"));

    // The last reconciliation on the statement goes: now its matches are released
    discard(april.id()).andExpect(status().isNoContent());
    assertThat(linkedLine(deposit)).isNull();
    assertThat(matchedCount(statement.id())).isZero();
    assertThat(auditDetail(april.id(), "released_line_count")).isEqualTo("1");
  }

  /**
   * Review round 3: the recorded-line refusal guards a release only. A draft that shares its
   * statement with a COMPLETED reconciliation releases nothing (the statement is RECONCILED, so its
   * recorded line could not be unmatched anyway); it is simply deleted — otherwise it could never
   * be discarded and would block the account's close for ever. The recorded line stays RECORDED and
   * linked; no money moves.
   */
  @Test
  void aDraftSharingAReconciledStatementWithARecordedLine_isDiscarded_releasingNothing()
      throws Exception {
    var account = books.freshAccount(false);
    var statement =
        importStatement(account, "fu952-r3.csv", "05/03/2026,Interest earned,5.00,5.00,FU952-R3");
    var march = createAndCalculate(account, MARCH_END, statement.id());
    var april = createAndCalculate(account, LocalDate.of(2026, 4, 30), statement.id());
    var line = statement.lines().getFirst().id();
    recordFundInterest(line);
    var row = linkedRow(line);
    var completed = new TrustReconciliationResponse[1];
    books.as(
        memberId,
        () ->
            completed[0] =
                reconciliationService.completeReconciliation(march.id(), statement.id()));
    assertThat(completed[0].status()).isEqualTo("COMPLETED");

    var response = new int[1];
    books.as(
        memberId,
        () ->
            harness.assertMoves(
                account,
                Expected.none(),
                () ->
                    perform(
                        () ->
                            response[0] =
                                discard(april.id()).andReturn().getResponse().getStatus())));

    assertThat(response[0]).as("the draft is discarded").isEqualTo(204);
    assertThat(reconciliationRows(account)).as("only the completed one is left").isEqualTo(1L);
    assertThat(lineState(line)).isEqualTo("RECORDED/FUND_INTEREST");
    assertThat(linkedLine(row)).isEqualTo(line);
    assertThat(books.statusOf(row)).isEqualTo("RECORDED");
    assertThat(auditDetail(april.id(), "released_line_count")).isEqualTo("0");
  }

  // --- helpers ---------------------------------------------------------------------------------

  /** An interest credit, a deposit and an unknown debit (the third is excluded in the tests). */
  private static final String[] RECORDED_LINES = {
    "05/03/2026,Interest earned,5.00,5.00,FU952-INT",
    "06/03/2026,Deposit received,1000.00,1005.00,FU952-DEP",
    "07/03/2026,Not ours,-3.00,1002.00,FU952-X"
  };

  private interface ThrowingAction {
    void run() throws Exception;
  }

  private static void perform(ThrowingAction action) {
    try {
      action.run();
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  private org.springframework.test.web.servlet.request.RequestPostProcessor owner() {
    return TestJwtFactory.ownerJwt(ORG_ID, OWNER);
  }

  /** A non-recoverable bank charge with no VAT (647A record request). */
  private static final String BANK_CHARGE =
      "{\"classification\":\"BANK_CHARGE\",\"chargeRecoverable\":false,\"chargeVatAmount\":0}";

  private ResultActions recordHttp(UUID lineId, String body) throws Exception {
    return mockMvc.perform(
        post("/api/bank-statement-lines/{id}/record", lineId)
            .with(owner())
            .contentType(MediaType.APPLICATION_JSON)
            .content(body));
  }

  /** The account's cashbook: Σ cashbook_effect of its posted rows (read-only evidence). */
  private BigDecimal cashbookOf(UUID account) {
    return jdbc.queryForObject(
        "SELECT coalesce(sum(cashbook_effect), 0) FROM \"%s\".trust_transactions"
                .formatted(books.schema())
            + " WHERE trust_account_id = ? AND posted_at IS NOT NULL",
        BigDecimal.class,
        account);
  }

  private ResultActions discard(UUID reconciliationId) throws Exception {
    return mockMvc.perform(
        post("/api/trust-reconciliations/{id}/discard", reconciliationId).with(owner()));
  }

  private ResultActions discardStatement(UUID statementId) throws Exception {
    return mockMvc.perform(
        post("/api/bank-statements/{id}/discard", statementId)
            .with(owner())
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"reason\": \"Wrong file\"}"));
  }

  private void recordFundInterest(UUID lineId) throws Exception {
    mockMvc
        .perform(
            post("/api/bank-statement-lines/{id}/record", lineId)
                .with(owner())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"classification\":\"FUND_INTEREST\"}"))
        .andExpect(status().isCreated());
  }

  private void exclude(UUID lineId) throws Exception {
    mockMvc
        .perform(
            post("/api/bank-statement-lines/{id}/exclude", lineId)
                .with(owner())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\": \"Non-trust item\"}"))
        .andExpect(status().isOk());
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

  private MatchResult autoMatch(UUID statementId) {
    var result = new MatchResult[1];
    books.as(memberId, () -> result[0] = reconciliationService.autoMatchStatement(statementId));
    return result[0];
  }

  private ResultActions importHttp(
      UUID account, UUID replacesStatementId, String fileName, String... lines) throws Exception {
    var request =
        multipart("/api/trust-accounts/{accountId}/bank-statements", account)
            .file(csvFile(fileName, lines))
            .with(owner());
    if (replacesStatementId != null) {
      request.param("replacesStatementId", replacesStatementId.toString());
    }
    return mockMvc.perform(request);
  }

  private BankStatementResponse importStatement(UUID account, String fileName, String... lines) {
    var file = csvFile(fileName, lines);
    var statement = new BankStatementResponse[1];
    books.as(
        memberId, () -> statement[0] = reconciliationService.importBankStatement(account, file));
    return statement[0];
  }

  private static MockMultipartFile csvFile(String fileName, String... lines) {
    var csv =
        """
        FNB Trust Account Statement - Account 62400000000
        Date,Description,Amount,Balance,Reference
        %s
        """
            .formatted(String.join("\n", lines));
    return new MockMultipartFile(
        "file", fileName, "text/csv", csv.getBytes(StandardCharsets.UTF_8));
  }

  // Read-only evidence of persisted state (the HTTP responses carry no line links)

  private long reconciliationRows(UUID account) {
    return jdbc.queryForObject(
        "SELECT count(*) FROM \"%s\".trust_reconciliations WHERE trust_account_id = ?"
            .formatted(books.schema()),
        Long.class,
        account);
  }

  private long auditCount(UUID entityId, String eventType) {
    return jdbc.queryForObject(
        "SELECT count(*) FROM \"%s\".audit_events WHERE entity_id = ? AND event_type = ?"
            .formatted(books.schema()),
        Long.class,
        entityId,
        eventType);
  }

  private String auditDetail(UUID reconciliationId, String key) {
    return jdbc.queryForObject(
        ("SELECT details ->> ? FROM \"%s\".audit_events WHERE entity_id = ?"
                + " AND event_type = 'trust_reconciliation.discarded'")
            .formatted(books.schema()),
        String.class,
        key,
        reconciliationId);
  }

  private int matchedCount(UUID statementId) {
    return jdbc.queryForObject(
        "SELECT matched_count FROM \"%s\".bank_statements WHERE id = ?".formatted(books.schema()),
        Integer.class,
        statementId);
  }

  /** "STATUS/classification" of a line. */
  private String lineState(UUID lineId) {
    return jdbc.queryForObject(
        "SELECT match_status || '/' || coalesce(classification, 'null')"
            + " FROM \"%s\".bank_statement_lines WHERE id = ?".formatted(books.schema()),
        String.class,
        lineId);
  }

  /** The statement a reconciliation uses. */
  private UUID reconciliationStatement(UUID reconciliationId) {
    return jdbc.queryForObject(
        "SELECT bank_statement_id FROM \"%s\".trust_reconciliations WHERE id = ?"
            .formatted(books.schema()),
        UUID.class,
        reconciliationId);
  }

  /** The status of the unidentified-deposit item recorded from a line. */
  private String itemStatusOfLine(UUID lineId) {
    return jdbc.queryForObject(
        "SELECT status FROM \"%s\".unidentified_deposits WHERE bank_statement_line_id = ?"
            .formatted(books.schema()),
        String.class,
        lineId);
  }

  /** The row a line is linked to. */
  private UUID linkedRow(UUID lineId) {
    return jdbc.queryForObject(
        "SELECT trust_transaction_id FROM \"%s\".bank_statement_lines WHERE id = ?"
            .formatted(books.schema()),
        UUID.class,
        lineId);
  }

  private UUID linkedLine(UUID transactionId) {
    return jdbc.queryForObject(
        "SELECT bank_statement_line_id FROM \"%s\".trust_transactions WHERE id = ?"
            .formatted(books.schema()),
        UUID.class,
        transactionId);
  }
}
