package io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.transaction;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import io.b2mash.b2b.b2bstrawman.TestcontainersConfiguration;
import io.b2mash.b2b.b2bstrawman.provisioning.TenantProvisioningService;
import io.b2mash.b2b.b2bstrawman.testutil.TestEntityHelper;
import io.b2mash.b2b.b2bstrawman.testutil.TestJwtFactory;
import io.b2mash.b2b.b2bstrawman.testutil.TestMemberHelper;
import io.b2mash.b2b.b2bstrawman.testutil.TrustBooksFixture;
import io.b2mash.b2b.b2bstrawman.testutil.TrustBooksFixture.Client;
import io.b2mash.b2b.b2bstrawman.testutil.TrustBooksHarness;
import io.b2mash.b2b.b2bstrawman.testutil.TrustBooksHarness.Expected;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.InvestmentBasis;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.investment.InterestPresentation;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.investment.TrustInvestmentService.RecordInvestmentInterestRequest;
import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/**
 * Phase 95 follow-up 6 (D-130 / F-681A-1, founder ruling: own PR, the server refuses it). A client
 * deposit posted straight to an INVESTMENT trust account answered 201: the posting services checked
 * only that the account was not closed. Money reaches an investment account only through the
 * investment flows (a placement from a banking account, interest, a withdrawal back to it), so a
 * client deposit, payment, refund, fee transfer or client-to-client transfer on an investment
 * account is refused (400) and records nothing; a request raised there before the rule is not
 * approved (it can still be rejected); a stray deposit from before the rule can still be reversed.
 * Banking accounts (GENERAL, SECTION_86) and the investment flows are unchanged.
 *
 * <p>Driven over the firm HTTP API (the path the screens use); every refusal is asserted through
 * the {@link TrustBooksHarness} ({@code assertMoves(…, Expected.none(), …)}) and by counting the
 * account's rows; the class ends with {@code assertFirmBalanced}.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class InvestmentAccountClientPostingIntegrationTest {

  private static final String ORG_ID = "org_investment_account_client_posting";
  private static final String OWNER = "user_iacp_owner";
  private static final String APPROVER = "user_iacp_approver";

  @Autowired private MockMvc mockMvc;
  @Autowired private TenantProvisioningService provisioningService;
  @Autowired private TrustBooksFixture fixture;
  @Autowired private TrustBooksHarness harness;
  @Autowired private JdbcTemplate jdbc;

  private TrustBooksFixture.Tenant books;
  private String schema;
  private UUID ownerId;
  private UUID approverId;
  private int counter = 0;

  @BeforeAll
  void setup() throws Exception {
    schema =
        provisioningService
            .provisionTenant(ORG_ID, "Investment Account Client Posting Org", null)
            .schemaName();
    ownerId =
        UUID.fromString(
            TestMemberHelper.syncMember(
                mockMvc, ORG_ID, OWNER, "iacp_owner@test.com", "IACP Owner", "owner"));
    // Approves (single-approval mode refuses self-approval)
    approverId =
        UUID.fromString(
            TestMemberHelper.syncMember(
                mockMvc, ORG_ID, APPROVER, "iacp_approver@test.com", "IACP Approver", "owner"));
    fixture.enableTrustModule(schema);
    books = fixture.tenant(schema, ORG_ID, ownerId);
  }

  @AfterAll
  void booksBalanceFirmWide() {
    books.assertFirmBalanced();
  }

  // ── the bug: a client deposit on an investment account ─────────────────────────────────────

  @ParameterizedTest
  @EnumSource(InvestmentBasis.class)
  void aClientDeposit_onAnInvestmentAccount_isRefused_andMovesNothing(InvestmentBasis basis)
      throws Exception {
    var investmentAccount = books.freshInvestmentAccount(basis);
    var client = books.newClient("Deposit " + basis);
    long rows = rowsOn(investmentAccount);

    moves(
        investmentAccount,
        Expected.none(),
        () ->
            expectRefused(
                mockMvc.perform(
                    trustPost(investmentAccount, "deposit", moneyBody(client, "500.00"))
                        .with(owner())),
                "Cannot record deposit",
                "A client deposit is recorded on a trust banking account, not on an investment"
                    + " account. To invest a client's money, place an investment from the banking"
                    + " account."));

    assertThat(rowsOn(investmentAccount)).as("rows on the investment account").isEqualTo(rows);
  }

  // ── every other client posting the design keeps on banking accounts ────────────────────────

  @Test
  void everyOtherClientPosting_onAnInvestmentAccount_isRefused_andRecordsNothing()
      throws Exception {
    var funding = books.freshAccount(false);
    var investmentAccount = books.freshInvestmentAccount(InvestmentBasis.CLIENT_INSTRUCTION);
    var a = books.newClient("Invested A");
    var b = books.newClient("Invested B");
    // Both clients hold invested money on the account: a debit there would otherwise look covered
    invest(funding, investmentAccount, a, "3000.00", "2000.00");
    invest(funding, investmentAccount, b, "3000.00", "2000.00");
    UUID feeNote = books.sentFeeNote(a);
    long rows = rowsOn(investmentAccount);
    long fundingRows = rowsOn(funding);

    var writes = new LinkedHashMap<String, Refusal>();
    writes.put(
        "payment",
        new Refusal(
            trustPost(investmentAccount, "payment", moneyBody(a, "100.00")),
            "Cannot record payment",
            "A payment is made from a trust banking account, not from an investment account. To"
                + " pay out invested money, withdraw the investment first."));
    writes.put(
        "refund",
        new Refusal(
            trustPost(investmentAccount, "refund", moneyBody(a, "100.00")),
            "Cannot record refund",
            "A refund is made from a trust banking account, not from an investment account. To"
                + " refund invested money, withdraw the investment first."));
    writes.put(
        "fee transfer",
        new Refusal(
            trustPost(investmentAccount, "fee-transfer", feeTransferBody(a, feeNote, "1150.00")),
            "Cannot record fee transfer",
            "A fee transfer is made from a trust banking account, not from an investment account."
                + " To use invested money for fees, withdraw the investment first."));
    writes.put(
        "client-to-client transfer",
        new Refusal(
            trustPost(investmentAccount, "transfer", transferBody(a, b, "100.00")),
            "Cannot record transfer",
            "A transfer between clients is recorded on a trust banking account, not on an"
                + " investment account. To move invested money, withdraw the investment first."));

    for (var write : writes.entrySet()) {
      var refusal = write.getValue();
      moves(
          investmentAccount,
          Expected.none(),
          () ->
              expectRefused(
                  mockMvc.perform(refusal.request().with(owner())),
                  refusal.title(),
                  refusal.detail()));
      assertThat(rowsOn(investmentAccount)).as("rows after the %s", write.getKey()).isEqualTo(rows);
    }
    assertThat(rowsOn(funding)).as("rows on the banking account").isEqualTo(fundingRows);
    assertThat(books.clientInvestmentLedger(investmentAccount, a)).isEqualByComparingTo("2000.00");
    assertThat(books.clientInvestmentLedger(investmentAccount, b)).isEqualByComparingTo("2000.00");
  }

  // ── requests raised on an investment account before the rule ───────────────────────────────

  @Test
  void requestsRaisedBeforeTheRule_onAnInvestmentAccount_areNotApproved_butCanBeRejected()
      throws Exception {
    var investmentAccount = books.freshInvestmentAccount(InvestmentBasis.CLIENT_INSTRUCTION);
    var client = books.newClient("Pending Before Rule");
    var pending = new LinkedHashMap<String, UUID>();
    pending.put("payment", books.requestDirect(investmentAccount, "PAYMENT", "100.00", client));
    pending.put("refund", books.requestDirect(investmentAccount, "REFUND", "100.00", client));
    pending.put(
        "fee transfer", books.requestDirect(investmentAccount, "FEE_TRANSFER", "1150.00", client));
    long rows = rowsOn(investmentAccount);

    for (var request : pending.entrySet()) {
      var noun = request.getKey();
      moves(
          investmentAccount,
          Expected.none(),
          () ->
              expectRefused(
                  mockMvc.perform(
                      post("/api/trust-transactions/" + request.getValue() + "/approve")
                          .with(approver())),
                  "Cannot approve transaction",
                  "This "
                      + noun
                      + " is on an investment account. A "
                      + noun
                      + " is made only from a trust banking account: reject it and record it on"
                      + " the banking account."));
      assertThat(books.statusOf(request.getValue())).isEqualTo("AWAITING_APPROVAL");
    }
    assertThat(rowsOn(investmentAccount)).isEqualTo(rows);

    // Rejection is not a posting: each request can still be cleared off the account
    for (UUID id : pending.values()) {
      moves(
          investmentAccount,
          Expected.none(),
          () ->
              mockMvc
                  .perform(
                      post("/api/trust-transactions/" + id + "/reject")
                          .with(approver())
                          .contentType(MediaType.APPLICATION_JSON)
                          .content("{\"reason\": \"raised on the investment account\"}"))
                  .andExpect(status().isOk())
                  .andExpect(jsonPath("$.status").value("REJECTED")));
    }
  }

  @Test
  void aStrayDepositFromBeforeTheRule_canStillBeReversed() throws Exception {
    var investmentAccount = books.freshInvestmentAccount(InvestmentBasis.CLIENT_INSTRUCTION);
    var client = books.newClient("Stray Deposit");
    UUID stray = books.postDirect(investmentAccount, "DEPOSIT", "750.00", client);
    assertThat(books.clientLedger(investmentAccount, client)).isEqualByComparingTo("750.00");

    var contra = new UUID[1];
    moves(
        investmentAccount,
        Expected.none(),
        () ->
            contra[0] =
                UUID.fromString(
                    TestEntityHelper.extractId(
                        mockMvc
                            .perform(
                                post("/api/trust-transactions/" + stray + "/reverse")
                                    .with(owner())
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content("{\"reason\": \"deposited on the wrong account\"}"))
                            .andExpect(status().isCreated())
                            .andExpect(jsonPath("$.status").value("AWAITING_APPROVAL"))
                            .andReturn())));
    moves(
        investmentAccount,
        Expected.cashbookAndClient("-750.00"),
        () ->
            mockMvc
                .perform(post("/api/trust-transactions/" + contra[0] + "/approve").with(approver()))
                .andExpect(status().isOk()));

    assertThat(books.statusOf(stray)).isEqualTo("REVERSED");
    assertThat(books.clientLedger(investmentAccount, client)).isEqualByComparingTo("0");
  }

  // ── order of refusals: a closed account answers as before ──────────────────────────────────

  @Test
  void aClosedInvestmentAccount_isRefusedAsClosedFirst() throws Exception {
    var investmentAccount = books.freshInvestmentAccount(InvestmentBasis.CLIENT_INSTRUCTION);
    var client = books.newClient("Closed Investment");
    mockMvc
        .perform(post("/api/trust-accounts/" + investmentAccount + "/close").with(owner()))
        .andExpect(status().isOk());

    moves(
        investmentAccount,
        Expected.none(),
        () ->
            expectRefused(
                mockMvc.perform(
                    trustPost(investmentAccount, "deposit", moneyBody(client, "500.00"))
                        .with(owner())),
                "Cannot record deposit",
                "Trust account is closed"));
  }

  // ── what stays valid: banking accounts and the investment flows ────────────────────────────

  @Test
  void clientDeposits_onBothKindsOfBankingAccount_stillPost() throws Exception {
    var general = books.freshAccount(false);
    var section86 = openSection86Account();
    var client = books.newClient("Banking");

    for (UUID account : List.of(general, section86)) {
      moves(
          account,
          Expected.cashbookAndClient("400.00"),
          () ->
              mockMvc
                  .perform(trustPost(account, "deposit", moneyBody(client, "400.00")).with(owner()))
                  .andExpect(status().isCreated())
                  .andExpect(jsonPath("$.transactionType").value("DEPOSIT")));
    }
  }

  @Test
  void theSection86_4InvestmentFlows_stillWork() {
    var funding = books.freshAccount(false);
    var investmentAccount = books.freshInvestmentAccount(InvestmentBasis.CLIENT_INSTRUCTION);
    var client = books.newClient("s86(4) still works");
    var placed = invest(funding, investmentAccount, client, "5000.00", "2000.00");

    books.recordInterest(
        investmentAccount,
        Expected.cashbookAndInvestment("25.00"),
        placed,
        new RecordInvestmentInterestRequest(
            TrustBooksFixture.POSTING_DATE,
            new BigDecimal("26.32"),
            null,
            InterestPresentation.NET,
            null));
    books.withdraw(
        funding,
        Expected.cashbookAndClient("2025.00"),
        investmentAccount,
        Expected.cashbookAndInvestment("-2025.00"),
        placed,
        books.today().minusDays(1));

    assertThat(books.clientLedger(funding, client)).isEqualByComparingTo("5025.00");
    assertThat(books.clientInvestmentLedger(investmentAccount, client)).isEqualByComparingTo("0");
  }

  @Test
  void theSection86_3InvestmentFlows_stillWork() {
    var funding = books.freshAccount(false);
    var investmentAccount = books.freshInvestmentAccount(InvestmentBasis.FIRM_DISCRETION);
    var client = books.newClient("s86(3) still works");
    books.deposit(funding, client, "5000.00");
    var placed = books.requestPlacement(funding, investmentAccount, null, "1500.00");
    books.approvePlacement(
        funding,
        Expected.cashbookAndInterAccount("-1500.00"),
        investmentAccount,
        Expected.cashbookAndInterAccount("1500.00"),
        placed.depositTransactionId(),
        approverId);
    books.withdraw(
        funding,
        Expected.cashbookAndInterAccount("1500.00"),
        investmentAccount,
        Expected.cashbookAndInterAccount("-1500.00"),
        placed.id(),
        books.today().minusDays(1));
  }

  // ── helpers ─────────────────────────────────────────────────────────────────────────────────

  private record Refusal(MockHttpServletRequestBuilder request, String title, String detail) {}

  private interface Step {
    void run() throws Exception;
  }

  /** Deposits {@code deposit} on the banking account and invests {@code principal}; its id. */
  private UUID invest(
      UUID funding, UUID investmentAccount, Client client, String deposit, String principal) {
    books.deposit(funding, client, deposit);
    var placed = books.requestPlacement(funding, investmentAccount, client, principal);
    books.approvePlacement(
        funding,
        Expected.cashbookAndClient("-" + principal),
        investmentAccount,
        Expected.cashbookAndInvestment(principal),
        placed.depositTransactionId(),
        approverId);
    return placed.id();
  }

  private void moves(UUID account, Expected expected, Step step) {
    books.as(
        ownerId,
        () ->
            harness.assertMoves(
                account,
                expected,
                () -> {
                  try {
                    step.run();
                  } catch (Exception e) {
                    throw new IllegalStateException(e);
                  }
                }));
  }

  private static void expectRefused(ResultActions actions, String title, String detail)
      throws Exception {
    var response = actions.andReturn().getResponse();
    assertThat(response.getStatus()).as(response.getContentAsString()).isEqualTo(400);
    actions
        .andExpect(jsonPath("$.status").value(400))
        .andExpect(jsonPath("$.title").value(title))
        .andExpect(jsonPath("$.detail").value(detail));
  }

  private long rowsOn(UUID account) {
    return jdbc.queryForObject(
        "SELECT count(*) FROM \"%s\".trust_transactions WHERE trust_account_id = ?"
            .formatted(schema),
        Long.class,
        account);
  }

  private UUID openSection86Account() throws Exception {
    var result =
        mockMvc
            .perform(
                post("/api/trust-accounts")
                    .with(owner())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        """
                        {
                          "accountName": "IACP Section 86 %d",
                          "bankName": "First National Bank",
                          "branchCode": "250655",
                          "accountNumber": "IACP-S86-%d",
                          "accountType": "SECTION_86",
                          "isPrimary": false,
                          "requireDualApproval": false,
                          "openedDate": "2026-01-01"
                        }
                        """
                            .formatted(++counter, counter)))
            .andExpect(status().isCreated())
            .andReturn();
    return UUID.fromString(TestEntityHelper.extractId(result));
  }

  private MockHttpServletRequestBuilder trustPost(UUID account, String path, String body) {
    return post("/api/trust-accounts/" + account + "/transactions/" + path)
        .contentType(MediaType.APPLICATION_JSON)
        .content(body);
  }

  private String moneyBody(Client c, String amount) {
    return """
        {"clientId": "%s", "matterId": "%s", "amount": %s, "reference": "IACP-%d",
         "description": "investment account client posting", "transactionDate": "%s"}
        """
        .formatted(c.id(), c.matter(), amount, ++counter, TrustBooksFixture.POSTING_DATE);
  }

  private String feeTransferBody(Client c, UUID feeNote, String amount) {
    return """
        {"clientId": "%s", "invoiceId": "%s", "amount": %s, "reference": "IACP-FT-%d"}
        """
        .formatted(c.id(), feeNote, amount, ++counter);
  }

  private String transferBody(Client source, Client target, String amount) {
    return """
        {"sourceClientId": "%s", "sourceMatterId": "%s", "targetClientId": "%s",
         "targetMatterId": "%s", "amount": %s, "reference": "IACP-TRF-%d",
         "transactionDate": "%s"}
        """
        .formatted(
            source.id(),
            source.matter(),
            target.id(),
            target.matter(),
            amount,
            ++counter,
            TrustBooksFixture.POSTING_DATE);
  }

  private RequestPostProcessor owner() {
    return TestJwtFactory.ownerJwt(ORG_ID, OWNER);
  }

  private RequestPostProcessor approver() {
    return TestJwtFactory.ownerJwt(ORG_ID, APPROVER);
  }
}
