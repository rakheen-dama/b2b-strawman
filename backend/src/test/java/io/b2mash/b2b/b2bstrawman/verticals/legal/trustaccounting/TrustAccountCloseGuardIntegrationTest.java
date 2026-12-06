package io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting;

import static io.b2mash.b2b.b2bstrawman.testutil.FixedDay.onDay;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import io.b2mash.b2b.b2bstrawman.TestcontainersConfiguration;
import io.b2mash.b2b.b2bstrawman.exception.ResourceConflictException;
import io.b2mash.b2b.b2bstrawman.provisioning.TenantProvisioningService;
import io.b2mash.b2b.b2bstrawman.settings.OrgSettingsRepository;
import io.b2mash.b2b.b2bstrawman.settings.OrgSettingsService;
import io.b2mash.b2b.b2bstrawman.testutil.TestMatterLockHelper;
import io.b2mash.b2b.b2bstrawman.testutil.TestMemberHelper;
import io.b2mash.b2b.b2bstrawman.testutil.TestTrustFirm;
import io.b2mash.b2b.b2bstrawman.testutil.TrustBooksFixture;
import io.b2mash.b2b.b2bstrawman.testutil.TrustBooksHarness.Expected;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.TrustAccountCloseGuard.CloseBlocker;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.TrustAccountCloseGuard.CloseBlockerKind;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.books.IntegrityMessages;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.reconciliation.TrustReconciliationService;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Phase 95 678A (FD-6, §20.3.1.5): what stops a trust account from being closed, in the words the
 * firm reads. Every case is a fresh non-primary account of one firm; the close check returns the
 * same blockers the close refuses with.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class TrustAccountCloseGuardIntegrationTest {

  private static final String ORG_ID = "org_close_guard";
  private static final LocalDate MARCH_END = LocalDate.of(2026, 3, 31);

  @Autowired private MockMvc mockMvc;
  @Autowired private TenantProvisioningService provisioningService;
  @Autowired private TrustBooksFixture fixture;
  @Autowired private TrustAccountService trustAccountService;
  @Autowired private TrustAccountCloseGuard closeGuard;
  @Autowired private TrustReconciliationService reconciliationService;
  @Autowired private OrgSettingsRepository orgSettingsRepository;
  @Autowired private OrgSettingsService orgSettingsService;
  @Autowired private TransactionTemplate transactionTemplate;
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
                mockMvc, ORG_ID, "user_cg_approver", "cg_approver@test.com", "Approver", "owner"));
    TestMatterLockHelper.enableModules(
        firm.schema(),
        transactionTemplate,
        orgSettingsService,
        orgSettingsRepository,
        "trust_accounting",
        "matter_closure");
    books = fixture.tenant(firm.schema(), ORG_ID, firm.ownerId());
  }

  /** The sum is R0 and the cashbook is R0: only the per-client check sees it (the old gap). */
  @Test
  void offsettingClientBalances_areRefused_namingBothClients() throws Exception {
    var account = books.freshAccount(false);
    var inCredit = books.newClient("Zulu credit");
    books.deposit(account, inCredit, "100.00");
    var inDebit = books.newClient("Adams debit");
    books.postDirect(account, "PAYMENT", "100.00", inDebit);

    var message =
        "2 clients still hold money on this account: "
            + inDebit.name()
            + ", "
            + inCredit.name()
            + ". Each client ledger must be zero.";
    firm.close(account)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.status").value(409))
        .andExpect(jsonPath("$.title").value("This account can't be closed yet"))
        .andExpect(jsonPath("$.detail").value(message))
        .andExpect(jsonPath("$.code").value("CLOSE_BLOCKED"))
        .andExpect(jsonPath("$.blockers.length()").value(1))
        .andExpect(jsonPath("$.blockers[0].kind").value("CLIENT_BALANCES"))
        .andExpect(jsonPath("$.blockers[0].count").value(2))
        .andExpect(jsonPath("$.blockers[0].sample[0]").value(inDebit.name()))
        .andExpect(jsonPath("$.blockers[0].sample[1]").value(inCredit.name()))
        .andExpect(jsonPath("$.blockers[0].message").value(message));
    firm.closeCheck(account)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.canClose").value(false))
        .andExpect(jsonPath("$.wasPrimary").value(false))
        .andExpect(jsonPath("$.blockers.length()").value(1))
        .andExpect(jsonPath("$.blockers[0].message").value(message));
    assertThat(statusOf(account)).isEqualTo("ACTIVE");
  }

  @Test
  void moreThanFiveClients_theFirstFiveAreNamed_andTheRestCounted() {
    var account = books.freshAccount(false);
    var names = new ArrayList<String>();
    for (int i = 1; i <= 7; i++) {
      var client = books.newClient("Many " + i);
      books.deposit(account, client, "10.00");
      names.add(client.name());
    }

    var blockers = blockers(account);

    assertThat(blockers)
        .extracting(CloseBlocker::kind)
        .containsExactly(CloseBlockerKind.CLIENT_BALANCES, CloseBlockerKind.CASHBOOK);
    assertThat(blockers.getFirst().count()).isEqualTo(7);
    assertThat(blockers.getFirst().sample()).containsExactlyElementsOf(names.subList(0, 5));
    assertThat(blockers.getFirst().message())
        .isEqualTo(
            "7 clients still hold money on this account: "
                + String.join(", ", names.subList(0, 5))
                + " and 2 more. Each client ledger must be zero.");
  }

  @Test
  void oneClient_andTheCashbook_areSaidInTheSingularWithTheAmount() {
    var account = books.freshAccount(false);
    var client = books.newClient("Only holder");
    books.deposit(account, client, "10055.21");

    assertThat(blockers(account))
        .extracting(CloseBlocker::kind, CloseBlocker::count, CloseBlocker::message)
        .containsExactly(
            tuple(
                CloseBlockerKind.CLIENT_BALANCES,
                1L,
                "1 client still holds money on this account: "
                    + client.name()
                    + ". Each client ledger must be zero."),
            tuple(
                CloseBlockerKind.CASHBOOK,
                1L,
                "The cashbook still shows "
                    + IntegrityMessages.rand(new BigDecimal("10055.21"))
                    + ". It must be zero before the account closes."));
  }

  @Test
  void aHeldInvestment_blocksTheFundingAndTheInvestmentAccount_withAMaskedNumber() {
    var funding = books.freshAccount(false);
    var investmentAccount = books.freshInvestmentAccount(InvestmentBasis.CLIENT_INSTRUCTION);
    var client = books.newClient("Investor");
    books.deposit(funding, client, "400.00");
    var placed = books.requestPlacement(funding, investmentAccount, client, "400.00");
    books.approvePlacement(
        funding,
        Expected.cashbookAndClient("-400.00"),
        investmentAccount,
        Expected.cashbookAndInvestment("400.00"),
        placed.depositTransactionId(),
        approverId);
    var reference = TrustAccountLabels.labelOf(placed.institution(), placed.accountNumberLast4());
    assertThat(reference).startsWith(placed.institution() + " · ••••");

    var message =
        "1 investment placed from or held in this account hasn't been withdrawn: "
            + reference
            + ".";
    assertThat(blockers(funding))
        .extracting(CloseBlocker::kind, CloseBlocker::count, CloseBlocker::message)
        .containsExactly(tuple(CloseBlockerKind.INVESTMENTS_HELD, 1L, message));
    assertThat(blockers(investmentAccount))
        .extracting(CloseBlocker::kind)
        .containsExactly(CloseBlockerKind.INVESTMENTS_HELD, CloseBlockerKind.CASHBOOK);

    var pending = books.freshAccount(false);
    books.deposit(pending, client, "300.00");
    books.requestPlacement(pending, investmentAccount, client, "100.00");
    books.requestPlacement(pending, investmentAccount, client, "100.00");
    assertThat(blockers(pending))
        .filteredOn(b -> b.kind() == CloseBlockerKind.INVESTMENTS_HELD)
        .singleElement()
        .satisfies(
            b -> {
              assertThat(b.count()).isEqualTo(2);
              assertThat(b.message())
                  .startsWith(
                      "2 investments placed from or held in this account haven't been withdrawn: ");
            });
  }

  @Test
  void pendingApprovals_block() {
    var account = books.freshAccount(false);
    var client = books.newClient("Pending");
    books.deposit(account, client, "100.00");
    var payment = books.requestPayment(account, client, "60.00");
    assertThat(blockerOf(account, CloseBlockerKind.PENDING_APPROVALS))
        .isEqualTo(
            new CloseBlocker(
                CloseBlockerKind.PENDING_APPROVALS,
                1,
                List.of(),
                "1 transaction on this account is awaiting approval. Approve or reject it first."));

    books.requestPayment(account, client, "40.00");
    assertThat(blockerOf(account, CloseBlockerKind.PENDING_APPROVALS).message())
        .isEqualTo(
            "2 transactions on this account are awaiting approval. Approve or reject them first.");
    books.reject(account, payment, approverId);
    assertThat(blockerOf(account, CloseBlockerKind.PENDING_APPROVALS).count()).isEqualTo(1);
  }

  @Test
  void aDraftReconciliation_blocks_namingItsPeriodEnd() {
    var account = books.freshAccount(false);
    draftReconciliation(account, LocalDate.of(2026, 3, 1), MARCH_END);

    assertThat(blockers(account))
        .containsExactly(
            new CloseBlocker(
                CloseBlockerKind.DRAFT_RECONCILIATION,
                1,
                List.of(),
                "A reconciliation for 31 March 2026 is in progress. Complete or discard it first."));
  }

  @Test
  void openUnidentifiedDeposits_block_withTheirTotal() {
    var account = books.freshAccount(false);
    books.unidentifiedDepositDirect(account, "250.00", TrustBooksFixture.POSTING_DATE);
    assertThat(blockers(account))
        .extracting(CloseBlocker::kind, CloseBlocker::count, CloseBlocker::message)
        .containsExactly(
            tuple(
                CloseBlockerKind.UNIDENTIFIED_DEPOSITS,
                1L,
                "1 unidentified deposit totalling "
                    + IntegrityMessages.rand(new BigDecimal("250.00"))
                    + " is still open. Allocate it, or pay it to the Fund when section 87(4) allows."),
            tuple(
                CloseBlockerKind.CASHBOOK,
                1L,
                "The cashbook still shows "
                    + IntegrityMessages.rand(new BigDecimal("250.00"))
                    + ". It must be zero before the account closes."));

    books.unidentifiedDepositDirect(account, "1000.00", TrustBooksFixture.POSTING_DATE);
    assertThat(blockerOf(account, CloseBlockerKind.UNIDENTIFIED_DEPOSITS).message())
        .isEqualTo(
            "2 unidentified deposits totalling "
                + IntegrityMessages.rand(new BigDecimal("1250.00"))
                + " are still open. Allocate them, or pay them to the Fund when section 87(4) allows.");
  }

  /** D-2: an item on a closed matter can be rejected, not approved — the blocker's text holds. */
  @Test
  void aPendingItemOnAClosedMatter_isRejected_andTheCloseProceeds() throws Exception {
    var account = books.freshAccount(false);
    var client = books.newClient("Closed matter");
    books.deposit(account, client, "100.00");
    var payment = books.requestPayment(account, client, "100.00");
    TestMatterLockHelper.lock(mockMvc, firm.owner(), client.matter(), "CLOSED");
    assertThat(blockers(account))
        .extracting(CloseBlocker::kind)
        .contains(CloseBlockerKind.PENDING_APPROVALS);

    books.reject(account, payment, approverId);
    assertThat(blockers(account))
        .extracting(CloseBlocker::kind)
        .containsExactly(CloseBlockerKind.CLIENT_BALANCES, CloseBlockerKind.CASHBOOK);

    // The money leaves the way it can: the matter is reopened and the client paid out
    TestMatterLockHelper.unlock(mockMvc, firm.owner(), client.matter(), "CLOSED");
    var paid = books.requestPayment(account, client, "100.00");
    books.approve(account, paid, approverId, Expected.cashbookAndClient("-100.00"));
    firm.close(account).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CLOSED"));
  }

  /** Every kind at once, in the fixed order; the refusal's detail is every message. */
  @Test
  void everyBlockerIsReturned_inTheFixedOrder() throws Exception {
    var account = books.freshAccount(false);
    var investmentAccount = books.freshInvestmentAccount(InvestmentBasis.CLIENT_INSTRUCTION);
    var client = books.newClient("Everything");
    books.deposit(account, client, "500.00");
    books.requestPlacement(account, investmentAccount, client, "50.00");
    books.unidentifiedDepositDirect(account, "25.00", TrustBooksFixture.POSTING_DATE);
    draftReconciliation(account, LocalDate.of(2026, 4, 1), LocalDate.of(2026, 4, 30));

    var blockers = blockers(account);
    assertThat(blockers).extracting(CloseBlocker::kind).containsExactly(CloseBlockerKind.values());
    firm.close(account)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.status").value(409))
        .andExpect(jsonPath("$.title").value("This account can't be closed yet"))
        .andExpect(jsonPath("$.code").value("CLOSE_BLOCKED"))
        .andExpect(
            jsonPath("$.detail")
                .value(String.join(" ", blockers.stream().map(CloseBlocker::message).toList())));
    assertThat(statusOf(account)).isEqualTo("ACTIVE");
  }

  @Test
  void allClear_closes_isRefusedTwice_andNeedsTheOwnFirm() throws Exception {
    var account = books.freshAccount(false);
    firm.closeCheck(account)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.canClose").value(true))
        .andExpect(jsonPath("$.successor.required").value(false))
        .andExpect(jsonPath("$.blockers").isEmpty());
    firm.close(account)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("CLOSED"))
        .andExpect(jsonPath("$.isPrimary").value(false))
        .andExpect(jsonPath("$.closedDate").value(books.today().toString()));

    firm.close(account)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.status").value(400))
        .andExpect(jsonPath("$.title").value("Cannot close trust account"))
        .andExpect(jsonPath("$.detail").value("Account is already closed"));
    firm.closeCheck(account)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.status").value(400))
        .andExpect(jsonPath("$.title").value("Cannot close trust account"))
        .andExpect(jsonPath("$.detail").value("Account is already closed"));
    var unknown = UUID.randomUUID();
    mockMvc
        .perform(get("/api/trust-accounts/" + unknown + "/close-check").with(firm.owner()))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.status").value(404))
        .andExpect(jsonPath("$.title").value("TrustAccount not found"))
        .andExpect(jsonPath("$.detail").value("No trustaccount found with id " + unknown));
    mockMvc
        .perform(post("/api/trust-accounts/" + unknown + "/close").with(firm.owner()))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.status").value(404))
        .andExpect(jsonPath("$.title").value("TrustAccount not found"))
        .andExpect(jsonPath("$.detail").value("No trustaccount found with id " + unknown));
  }

  /**
   * FD-6 as changed by RG-a (founder 2026-12-05): every month up to now that is not reconciled (its
   * list not locked) warns, an account never reconciled included, and the warning says the months
   * can still be reconciled after the close — the month in progress from its last day. Never a
   * blocker. Closing on the month end after reconciling it leaves nothing to warn about.
   */
  @Test
  void unreconciledMonthsUpToNow_warn_andSayTheFinalMonthCanFollowTheClose() throws Exception {
    var mid = LocalDate.of(2026, 4, 15);
    var never = books.freshAccount(false); // opened 1 January 2026
    onDay(
        mid,
        () ->
            firm.closeCheck(never)
                .andExpect(jsonPath("$.canClose").value(true))
                .andExpect(jsonPath("$.warnings.length()").value(1))
                .andExpect(
                    jsonPath("$.warnings[0]")
                        .value(
                            "4 months are not reconciled: January 2026, February 2026, March 2026"
                                + " and April 2026. You can still reconcile them after the account"
                                + " closes, April 2026 from 30 April 2026.")),
        closeGuard);

    var longAgo = firm.account("Opened long ago", "GENERAL", null, "2025-06-01");
    onDay(
        mid,
        () ->
            firm.closeCheck(longAgo)
                .andExpect(
                    jsonPath("$.warnings[0]")
                        .value(
                            "11 months are not reconciled: June 2025, July 2025, August 2025,"
                                + " September 2025, October 2025 and 6 more. You can still"
                                + " reconcile them after the account closes, April 2026 from 30"
                                + " April 2026.")),
        closeGuard);

    var account = books.freshAccount(false);
    onDay(
        mid,
        () -> {
          completedReconciliation(account, LocalDate.of(2026, 1, 31));
          completedReconciliation(account, MARCH_END);
        },
        reconciliationService);
    onDay(
        mid,
        () ->
            firm.closeCheck(account)
                .andExpect(jsonPath("$.warnings.length()").value(1))
                .andExpect(
                    jsonPath("$.warnings[0]")
                        .value(
                            "2 months are not reconciled: February 2026 and April 2026. You can"
                                + " still reconcile them after the account closes, April 2026 from"
                                + " 30 April 2026.")),
        closeGuard);

    onDay(
        mid,
        () -> completedReconciliation(account, LocalDate.of(2026, 2, 28)),
        reconciliationService);
    onDay(
        mid,
        () ->
            firm.closeCheck(account)
                .andExpect(
                    jsonPath("$.warnings[0]")
                        .value(
                            "April 2026 is not reconciled. You can still reconcile it after the"
                                + " account closes, from 30 April 2026.")),
        closeGuard);

    // On 30 April, with April reconciled to its month end: nothing to warn about
    var aprilEnd = LocalDate.of(2026, 4, 30);
    onDay(
        aprilEnd,
        () -> {
          completedReconciliation(account, aprilEnd);
          firm.closeCheck(account).andExpect(jsonPath("$.warnings").isEmpty());
        },
        reconciliationService,
        closeGuard);
  }

  // --- helpers ---

  /** The blockers the close refuses with (409 CLOSE_BLOCKED), which the check lists too. */
  private List<CloseBlocker> blockers(UUID account) {
    @SuppressWarnings("unchecked")
    List<CloseBlocker>[] blockers = new List[2];
    books.as(
        firm.ownerId(),
        () -> {
          blockers[0] = trustAccountService.closeCheck(account).blockers();
          try {
            trustAccountService.closeTrustAccount(account);
          } catch (ResourceConflictException e) {
            @SuppressWarnings("unchecked")
            var refused = (List<CloseBlocker>) e.getBody().getProperties().get("blockers");
            blockers[1] = refused;
          }
        });
    assertThat(blockers[1])
        .as("the close refuses with the checked blockers")
        .isEqualTo(blockers[0]);
    return blockers[0];
  }

  private CloseBlocker blockerOf(UUID account, CloseBlockerKind kind) {
    return blockers(account).stream().filter(b -> b.kind() == kind).findFirst().orElseThrow();
  }

  private void draftReconciliation(UUID account, LocalDate from, LocalDate periodEnd) {
    var statement = books.statementDirect(account, from, periodEnd, "0.00", "0.00");
    books.as(
        firm.ownerId(),
        () -> reconciliationService.createReconciliation(account, periodEnd, statement));
  }

  /** A COMPLETED reconciliation of an account with no money on it, through the service. */
  private void completedReconciliation(UUID account, LocalDate periodEnd) {
    var statement =
        books.statementDirect(account, periodEnd.withDayOfMonth(1), periodEnd, "0.00", "0.00");
    books.as(
        firm.ownerId(),
        () -> {
          var draft = reconciliationService.createReconciliation(account, periodEnd, statement);
          reconciliationService.completeReconciliation(draft.id(), statement);
        });
  }

  private String statusOf(UUID account) {
    return jdbc.queryForObject(
        "SELECT status FROM \"%s\".trust_accounts WHERE id = ?".formatted(firm.schema()),
        String.class,
        account);
  }
}
