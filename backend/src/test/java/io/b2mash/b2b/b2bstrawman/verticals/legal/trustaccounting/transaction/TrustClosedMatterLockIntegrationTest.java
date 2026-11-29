package io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.transaction;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import io.b2mash.b2b.b2bstrawman.TestcontainersConfiguration;
import io.b2mash.b2b.b2bstrawman.customer.CustomerRepository;
import io.b2mash.b2b.b2bstrawman.exception.InvalidStateException;
import io.b2mash.b2b.b2bstrawman.multitenancy.RequestScopes;
import io.b2mash.b2b.b2bstrawman.project.Project;
import io.b2mash.b2b.b2bstrawman.project.ProjectRepository;
import io.b2mash.b2b.b2bstrawman.provisioning.TenantProvisioningService;
import io.b2mash.b2b.b2bstrawman.settings.OrgSettingsRepository;
import io.b2mash.b2b.b2bstrawman.settings.OrgSettingsService;
import io.b2mash.b2b.b2bstrawman.testutil.TestCustomerFactory;
import io.b2mash.b2b.b2bstrawman.testutil.TestJwtFactory;
import io.b2mash.b2b.b2bstrawman.testutil.TestMemberHelper;
import io.b2mash.b2b.b2bstrawman.testutil.TestTrustInvestmentAccountHelper;
import io.b2mash.b2b.b2bstrawman.testutil.TrustBooksFixture;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.InvestmentBasis;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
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
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Founder ruling 2026-11-29: closing a matter locks new trust money until the matter is reopened.
 * The closure gates need a zero matter trust balance (TRUST_BALANCE_ZERO), but nothing stopped a
 * trust posting on a closed matter, so a closed file could silently go out of balance.
 *
 * <p>Every trust write that creates or changes money for a matter — deposit, payment, refund, fee
 * transfer, both legs of a client-to-client transfer, the allocation of an unidentified deposit, a
 * section 86(4) placement, withdrawal and interest, the approval of a row raised before the close,
 * and every reversal — is refused on a CLOSED or ARCHIVED matter with a 400 ProblemDetail and posts
 * nothing. Rejections and reads still work; ACTIVE and COMPLETED matters are unaffected; reopening
 * (or restoring) the matter makes the writes work again.
 *
 * <p>Driven over the firm HTTP API (the UI path); matters are closed through the closure endpoint.
 * Each test opens its own clients and matters, so balances never bleed between tests.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class TrustClosedMatterLockIntegrationTest {

  private static final String ORG_ID = "org_trust_closed_matter_lock";
  private static final String OWNER_SUB = "user_tcml_owner";
  private static final String APPROVER_SUB = "user_tcml_approver";

  /** The ProblemDetail title and detail per locked status: closed → reopen, archived → restore. */
  private static final Map<String, List<String>> REFUSAL =
      Map.of(
          "CLOSED",
          List.of(
              "Matter is closed", "This matter is closed. Reopen it to post trust money to it."),
          "ARCHIVED",
          List.of(
              "Matter is archived",
              "This matter is archived. Restore it to post trust money to it."));

  private static final String OVERRIDE_JUSTIFICATION =
      "Senior partner approved closing while trust money is still held, for this test.";

  @Autowired private MockMvc mockMvc;
  @Autowired private TenantProvisioningService provisioningService;
  @Autowired private OrgSettingsRepository orgSettingsRepository;
  @Autowired private OrgSettingsService orgSettingsService;
  @Autowired private TransactionTemplate transactionTemplate;
  @Autowired private TrustTransactionRepository transactionRepository;
  @Autowired private TrustTransactionService transactionService;
  @Autowired private TrustPostingService postingService;
  @Autowired private CustomerRepository customerRepository;
  @Autowired private ProjectRepository projectRepository;
  @Autowired private TrustBooksFixture fixture;
  @Autowired private JdbcTemplate jdbc;
  @Autowired private Clock clock;

  private String tenantSchema;
  private UUID ownerId;
  private UUID trustAccountId;
  private UUID dualAccountId;
  private UUID investmentAccountId;
  private TrustBooksFixture.Tenant books;
  private LocalDate today;
  private int counter = 0;

  @BeforeAll
  void setup() throws Exception {
    tenantSchema =
        provisioningService
            .provisionTenant(ORG_ID, "Trust Closed Matter Lock Org", "legal-za")
            .schemaName();
    ownerId = UUID.fromString(TestMemberHelper.syncOwner(mockMvc, ORG_ID, "tcml"));
    // Approves payments (single-approval mode refuses self-approval)
    TestMemberHelper.syncMember(
        mockMvc, ORG_ID, APPROVER_SUB, "tcml_approver@test.com", "TCML Approver", "owner");
    today = LocalDate.now(clock);
    books = fixture.tenant(tenantSchema, ORG_ID, ownerId);
    as(
        () ->
            transactionTemplate.execute(
                tx -> {
                  var settings = orgSettingsService.getOrCreateForCurrentTenant();
                  settings.setEnabledModules(List.of("trust_accounting", "matter_closure"));
                  return orgSettingsRepository.save(settings);
                }));
    // Through TrustAccountService, so each account has its creditor ledgers (unidentified deposits)
    trustAccountId = books.freshAccount(false);
    dualAccountId = books.freshAccount(true);
    investmentAccountId =
        TestTrustInvestmentAccountHelper.openInvestmentAccount(
            mockMvc,
            owner(),
            "Closed Lock s86(4)",
            "6200-000-TCML-I",
            InvestmentBasis.CLIENT_INSTRUCTION);
  }

  // ── CLOSED / ARCHIVED: every new posting for the matter is refused and posts nothing ──

  @ParameterizedTest
  @ValueSource(strings = {"CLOSED", "ARCHIVED"})
  void everyNewTrustPosting_onALockedMatter_isRefused_andPostsNothing(String lock)
      throws Exception {
    var a = fundedClient("New " + lock + " A", "1000.00");
    var b = fundedClient("New " + lock + " B", "1000.00");
    UUID feeNote = sentFeeNote(a, "200.00");
    UUID unidentifiedItem = unidentifiedItem(trustAccountId, "250.00");
    lockMatter(a.matter(), lock);
    long rowsOnA = rowsOn(a.matter());
    long rowsOnB = rowsOn(b.matter());

    var writes = new LinkedHashMap<String, MockHttpServletRequestBuilder>();
    writes.put("deposit", trustPost("deposit", moneyBody(a, "100.00")));
    writes.put("payment", trustPost("payment", moneyBody(a, "100.00")));
    writes.put("refund", trustPost("refund", moneyBody(a, "100.00")));
    writes.put("fee transfer", trustPost("fee-transfer", feeTransferBody(a, feeNote, "200.00")));
    writes.put("transfer out of it", trustPost("transfer", transferBody(a, b, "100.00")));
    writes.put("transfer into it", trustPost("transfer", transferBody(b, a, "100.00")));
    writes.put(
        "s86(4) placement",
        post("/api/trust-accounts/" + trustAccountId + "/investments")
            .contentType(MediaType.APPLICATION_JSON)
            .content(placementBody(a, "100.00")));
    writes.put(
        "unidentified-deposit allocation",
        post("/api/unidentified-deposits/" + unidentifiedItem + "/allocate")
            .contentType(MediaType.APPLICATION_JSON)
            .content(
                "{\"clientId\": \"%s\", \"matterId\": \"%s\"}".formatted(a.client(), a.matter())));

    for (var write : writes.entrySet()) {
      expectRefused(mockMvc.perform(write.getValue().with(owner())), lock, write.getKey());
    }

    assertThat(rowsOn(a.matter())).as("rows on the locked matter").isEqualTo(rowsOnA);
    assertThat(rowsOn(b.matter())).as("rows on the other client's matter").isEqualTo(rowsOnB);
    assertThat(itemStatusAndResolution(unidentifiedItem)).isEqualTo("HELD/null");
  }

  /** The posting service itself refuses a row on a locked matter — whatever path calls it. */
  @ParameterizedTest
  @ValueSource(strings = {"CLOSED", "ARCHIVED"})
  void thePostingService_refusesARowOnALockedMatter(String lock) throws Exception {
    var a = fundedClient("Backstop " + lock, "1000.00");
    lockMatter(a.matter(), lock);
    long before = rowsOn(a.matter());

    var draft =
        new TrustTransaction(
            trustAccountId,
            "DEPOSIT",
            new BigDecimal("50.00"),
            a.client(),
            a.matter(),
            null,
            "TCML-BACKSTOP-" + (++counter),
            "straight to the posting service",
            today,
            "RECORDED",
            ownerId);
    assertThatThrownBy(() -> as(() -> postingService.record(draft)))
        .isInstanceOfSatisfying(
            InvalidStateException.class,
            e -> {
              assertThat(e.getBody().getStatus()).isEqualTo(400);
              assertThat(e.getBody().getTitle()).isEqualTo(REFUSAL.get(lock).get(0));
              assertThat(e.getBody().getDetail()).isEqualTo(REFUSAL.get(lock).get(1));
            });
    assertThat(rowsOn(a.matter())).isEqualTo(before);
  }

  // ── approvals raised before the close are refused after it; rejection still works ──

  @Test
  void approvalsRaisedBeforeTheClose_areRefusedAfterIt_andCanStillBeRejected() throws Exception {
    var a = fundedClient("Pending Before Close", "5000.00");
    UUID payment = requestOn(trustAccountId, "payment", a, "300.00");
    UUID refund = requestOn(trustAccountId, "refund", a, "100.00");
    UUID feeTransfer = requestFeeTransfer(a, sentFeeNote(a, "200.00"), "200.00");
    UUID placement = placementRowOf(place(a, "400.00"));
    UUID allocation = allocationRowOf(allocate(unidentifiedItem(trustAccountId, "250.00"), a));
    // a deposit's reversal awaits approval (a credit contra: postReversalOnApproval)
    UUID contra =
        idOf(reverse(deposit(trustAccountId, a, "50.00")).andExpect(status().isCreated()));
    // dual mode: the FIRST approval is refused as well
    deposit(dualAccountId, a, "1000.00");
    UUID dualPayment = requestOn(dualAccountId, "payment", a, "100.00");

    closeMatter(a.matter(), true);
    long rowsBefore = rowsOn(a.matter());

    for (UUID pending :
        List.of(payment, refund, feeTransfer, placement, allocation, contra, dualPayment)) {
      expectRefused(
          mockMvc.perform(post("/api/trust-transactions/" + pending + "/approve").with(approver())),
          "CLOSED",
          "approve " + pending);
      assertThat(statusOf(pending)).isEqualTo("AWAITING_APPROVAL");
      assertThat(firstApproverOf(pending)).isNull();
    }
    assertThat(rowsOn(a.matter())).isEqualTo(rowsBefore);
    assertThat(clientBalance(a)).isEqualByComparingTo("5050.00");

    // Rejection is not a posting: the pending payment can still be cleared off the closed matter
    mockMvc
        .perform(
            post("/api/trust-transactions/" + payment + "/reject")
                .with(approver())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\": \"Matter closed before payment\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("REJECTED"));
  }

  // ── reversals of a closed matter's rows are refused ──

  @Test
  void reversals_onAClosedMatter_areRefused_andPostNothing() throws Exception {
    var a = fundedClient("Reversal Source", "2000.00");
    var b = fundedClient("Reversal Target", "500.00");
    var c = fundedClient("Reversal Open Source", "500.00");
    UUID deposit = deposit(trustAccountId, a, "300.00");
    UUID payment = approve(requestOn(trustAccountId, "payment", a, "200.00"));
    UUID transferOut = transferOutId(transfer(a, b, "100.00"));
    // c's matter stays open: only the target leg's matter (b) is closed
    UUID openToClosedTransfer = transferOutId(transfer(c, b, "100.00"));
    UUID allocation = allocationRowOf(allocate(unidentifiedItem(trustAccountId, "150.00"), b));
    approve(allocation);
    UUID recordedLine = books.bankLineFor(trustAccountId, payment, today);

    closeMatter(a.matter(), true);
    closeMatter(b.matter(), true);
    long rowsOnA = rowsOn(a.matter());
    long rowsOnB = rowsOn(b.matter());
    long rowsOnC = rowsOn(c.matter());
    var originals = List.of(deposit, payment, transferOut, openToClosedTransfer, allocation);

    // a deposit's reversal (awaits approval), a payment's (posts at once), a transfer's pair (both
    // matters closed; then only the target's), and an unidentified deposit's allocation (its
    // credit leg is on b's closed matter)
    for (UUID original : originals) {
      expectRefused(
          mockMvc.perform(
              post("/api/trust-transactions/" + original + "/reverse")
                  .with(owner())
                  .contentType(MediaType.APPLICATION_JSON)
                  .content("{\"reason\": \"Reversal after close\"}")),
          "CLOSED",
          "reverse " + original);
    }
    // The unmatch of a statement line recorded for the payment reverses it: refused too
    assertThatThrownBy(() -> as(() -> transactionService.reverseForUnmatch(recordedLine)))
        .isInstanceOfSatisfying(
            InvalidStateException.class,
            e -> assertThat(e.getBody().getDetail()).isEqualTo(REFUSAL.get("CLOSED").get(1)));

    assertThat(rowsOn(a.matter())).isEqualTo(rowsOnA);
    assertThat(rowsOn(b.matter())).isEqualTo(rowsOnB);
    assertThat(rowsOn(c.matter())).isEqualTo(rowsOnC);
    for (UUID original : originals) {
      assertThat(reversedByOf(original)).isNull();
    }
  }

  // ── section 86(4) investments of a closed matter ──

  @Test
  void investmentWrites_onAClosedMatter_areRefused_andPostNothing() throws Exception {
    var a = fundedClient("Investment Closed", "5000.00");
    String placed = place(a, "1000.00");
    UUID investmentId = UUID.fromString(JsonPath.read(placed, "$.id"));
    approve(placementRowOf(placed));
    UUID interestId = idOf(recordInterest(investmentId).andExpect(status().isCreated()));

    closeMatter(a.matter(), true);
    long rowsBefore = rowsOn(a.matter());

    expectRefused(
        mockMvc.perform(
            post("/api/trust-investments/" + investmentId + "/withdraw")
                .with(owner())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"withdrawalDate\": \"%s\"}".formatted(today))),
        "CLOSED",
        "withdraw");
    expectRefused(recordInterest(investmentId), "CLOSED", "record interest");
    expectRefused(
        mockMvc.perform(
            post("/api/trust-investment-interest/" + interestId + "/reverse")
                .with(owner())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\": \"Advice withdrawn\"}")),
        "CLOSED",
        "reverse interest");

    assertThat(rowsOn(a.matter())).isEqualTo(rowsBefore);
    mockMvc
        .perform(get("/api/trust-investments/" + investmentId).with(owner()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("ACTIVE"));
  }

  // ── ACTIVE / COMPLETED: every write still works ──

  @ParameterizedTest
  @ValueSource(strings = {"ACTIVE", "COMPLETED"})
  void everyTrustWrite_onAnActiveOrCompletedMatter_stillWorks(String state) throws Exception {
    var a = fundedClient("Open " + state + " A", "5000.00");
    var b = fundedClient("Open " + state + " B", "1000.00");
    UUID feeNote = sentFeeNote(a, "200.00");
    UUID unidentifiedItem = unidentifiedItem(trustAccountId, "250.00");
    if ("COMPLETED".equals(state)) {
      mockMvc
          .perform(
              patch("/api/matters/" + a.matter() + "/complete")
                  .with(owner())
                  .contentType(MediaType.APPLICATION_JSON)
                  .content("{\"acknowledgeUnbilledTime\":true}"))
          .andExpect(status().isOk())
          .andExpect(jsonPath("$.status").value("COMPLETED"));
    }

    UUID deposit = deposit(trustAccountId, a, "100.00");
    approve(requestOn(trustAccountId, "payment", a, "100.00"));
    approve(requestOn(trustAccountId, "refund", a, "100.00"));
    approve(requestFeeTransfer(a, feeNote, "200.00"));
    transfer(a, b, "100.00");
    transfer(b, a, "100.00");
    UUID allocation = allocationRowOf(allocate(unidentifiedItem, a));
    approve(allocation);
    String placed = place(a, "1000.00");
    UUID investmentId = UUID.fromString(JsonPath.read(placed, "$.id"));
    approve(placementRowOf(placed));
    UUID interestId = idOf(recordInterest(investmentId).andExpect(status().isCreated()));
    mockMvc
        .perform(
            post("/api/trust-investment-interest/" + interestId + "/reverse")
                .with(owner())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\": \"Advice withdrawn\"}"))
        .andExpect(status().isOk());
    mockMvc
        .perform(
            post("/api/trust-investments/" + investmentId + "/withdraw")
                .with(owner())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"withdrawalDate\": \"%s\"}".formatted(today)))
        .andExpect(status().isOk());
    reverse(deposit).andExpect(status().isCreated());
    reverse(allocation).andExpect(status().isCreated());

    // 5000 + 100 deposit − 100 payment − 100 refund − 200 fee − 100 out + 100 in + 250 allocated
    // − 250 allocation undone (the placement came back whole; the deposit's contra awaits approval)
    assertThat(clientBalance(a)).isEqualByComparingTo("4700.00");
  }

  // ── reopening (or restoring) the matter unlocks it ──

  @Test
  void aMatterPaidOutToZeroAndClosed_acceptsDepositsAgain_onceReopened() throws Exception {
    var a = newClientOnMatter("Zero And Closed");
    deposit(trustAccountId, a, "1000.00");
    approve(requestOn(trustAccountId, "payment", a, "1000.00"));
    assertThat(clientBalance(a)).isEqualByComparingTo("0.00");

    // zero balance: TRUST_BALANCE_ZERO passes; the override is for FINAL_BILL_ISSUED (no fee note)
    closeMatter(a.matter(), true);
    expectRefused(
        mockMvc.perform(trustPost("deposit", moneyBody(a, "250.00")).with(owner())),
        "CLOSED",
        "deposit");

    reopenMatter(a.matter());
    deposit(trustAccountId, a, "250.00");
    assertThat(clientBalance(a)).isEqualByComparingTo("250.00");
  }

  @Test
  void anApprovalRaisedBeforeTheClose_goesThrough_onceTheMatterIsReopened() throws Exception {
    var a = fundedClient("Pending Then Reopened", "1000.00");
    UUID payment = requestOn(trustAccountId, "payment", a, "400.00");
    closeMatter(a.matter(), true);
    expectRefused(
        mockMvc.perform(post("/api/trust-transactions/" + payment + "/approve").with(approver())),
        "CLOSED",
        "approve");

    reopenMatter(a.matter());
    approve(payment);
    assertThat(statusOf(payment)).isEqualTo("APPROVED");
    assertThat(clientBalance(a)).isEqualByComparingTo("600.00");
  }

  @Test
  void anArchivedMatter_acceptsDepositsAgain_onceRestored() throws Exception {
    var a = fundedClient("Archived Then Restored", "500.00");
    lockMatter(a.matter(), "ARCHIVED");
    expectRefused(
        mockMvc.perform(trustPost("deposit", moneyBody(a, "100.00")).with(owner())),
        "ARCHIVED",
        "deposit");

    mockMvc
        .perform(patch("/api/matters/" + a.matter() + "/reopen").with(owner()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("ACTIVE"));
    deposit(trustAccountId, a, "100.00");
    assertThat(clientBalance(a)).isEqualByComparingTo("600.00");
  }

  // ── reads of a closed matter's trust money still work ──

  @Test
  void reads_ofAClosedMattersTrustMoney_stillWork() throws Exception {
    var a = fundedClient("Readable Closed", "700.00");
    requestOn(trustAccountId, "payment", a, "100.00");
    closeMatter(a.matter(), true);

    mockMvc
        .perform(
            get("/api/trust-accounts/" + trustAccountId + "/transactions")
                .param("matterId", a.matter().toString())
                .with(owner()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content.length()").value(2));
    mockMvc
        .perform(get("/api/matters/" + a.matter() + "/trust-balance").with(owner()))
        .andExpect(status().isOk());
    mockMvc
        .perform(
            get("/api/trust-accounts/" + trustAccountId + "/client-ledgers/" + a.client())
                .with(owner()))
        .andExpect(status().isOk());
    mockMvc
        .perform(get("/api/trust-accounts/" + trustAccountId + "/pending-approvals").with(owner()))
        .andExpect(status().isOk());
  }

  // ── helpers ──

  /** A client and the matter its trust money is on. */
  private record Client(UUID client, UUID matter, String name) {}

  private void expectRefused(ResultActions actions, String lock, String write) throws Exception {
    var response = actions.andReturn().getResponse();
    assertThat(response.getStatus())
        .as("%s → %s", write, response.getContentAsString())
        .isEqualTo(400);
    actions
        .andExpect(jsonPath("$.status").value(400))
        .andExpect(jsonPath("$.title").value(REFUSAL.get(lock).get(0)))
        .andExpect(jsonPath("$.detail").value(REFUSAL.get(lock).get(1)));
  }

  private void lockMatter(UUID matterId, String lock) throws Exception {
    if ("CLOSED".equals(lock)) {
      closeMatter(matterId, true);
    } else {
      mockMvc
          .perform(patch("/api/matters/" + matterId + "/archive").with(owner()))
          .andExpect(status().isOk())
          .andExpect(jsonPath("$.status").value("ARCHIVED"));
    }
  }

  /** Closes through the closure endpoint; {@code override} for a matter still holding money. */
  private void closeMatter(UUID matterId, boolean override) throws Exception {
    String overrideFields =
        override
            ? "\"override\": true, \"overrideJustification\": \"%s\""
                .formatted(OVERRIDE_JUSTIFICATION)
            : "\"override\": false";
    var closed =
        mockMvc.perform(
            post("/api/matters/" + matterId + "/closure/close")
                .with(owner())
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {"reason": "CONCLUDED", "notes": "Work done.", "generateClosureLetter": false,
                     %s}
                    """
                        .formatted(overrideFields)));
    var response = closed.andReturn().getResponse();
    assertThat(response.getStatus()).as("close → %s", response.getContentAsString()).isEqualTo(200);
    closed.andExpect(jsonPath("$.status").value("CLOSED"));
  }

  private void reopenMatter(UUID matterId) throws Exception {
    mockMvc
        .perform(
            post("/api/matters/" + matterId + "/closure/reopen")
                .with(owner())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"notes\": \"Client instructed us again on the matter.\"}"))
        .andExpect(status().isOk());
  }

  private MockHttpServletRequestBuilder trustPost(String path, String body) {
    return trustPost(trustAccountId, path, body);
  }

  private MockHttpServletRequestBuilder trustPost(UUID account, String path, String body) {
    return post("/api/trust-accounts/" + account + "/transactions/" + path)
        .contentType(MediaType.APPLICATION_JSON)
        .content(body);
  }

  private UUID deposit(UUID account, Client c, String amount) throws Exception {
    return idOf(
        mockMvc
            .perform(trustPost(account, "deposit", moneyBody(c, amount)).with(owner()))
            .andExpect(status().isCreated()));
  }

  /** A payment or refund request on {@code c}'s matter: awaits approval. */
  private UUID requestOn(UUID account, String kind, Client c, String amount) throws Exception {
    return idOf(
        mockMvc
            .perform(trustPost(account, kind, moneyBody(c, amount)).with(owner()))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.status").value("AWAITING_APPROVAL")));
  }

  private UUID requestFeeTransfer(Client c, UUID feeNote, String amount) throws Exception {
    return idOf(
        mockMvc
            .perform(trustPost("fee-transfer", feeTransferBody(c, feeNote, amount)).with(owner()))
            .andExpect(status().isCreated()));
  }

  private UUID approve(UUID transactionId) throws Exception {
    mockMvc
        .perform(post("/api/trust-transactions/" + transactionId + "/approve").with(approver()))
        .andExpect(status().isOk());
    return transactionId;
  }

  private ResultActions reverse(UUID transactionId) throws Exception {
    return mockMvc.perform(
        post("/api/trust-transactions/" + transactionId + "/reverse")
            .with(owner())
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"reason\": \"Reversed in error\"}"));
  }

  private String transfer(Client source, Client target, String amount) throws Exception {
    return mockMvc
        .perform(trustPost("transfer", transferBody(source, target, amount)).with(owner()))
        .andExpect(status().isCreated())
        .andReturn()
        .getResponse()
        .getContentAsString();
  }

  private static UUID transferOutId(String transferJson) {
    return UUID.fromString(JsonPath.read(transferJson, "$[0].id"));
  }

  /** A section 86(4) placement for {@code c} on its matter; the placement awaits approval. */
  private String place(Client c, String principal) throws Exception {
    return mockMvc
        .perform(
            post("/api/trust-accounts/" + trustAccountId + "/investments")
                .with(owner())
                .contentType(MediaType.APPLICATION_JSON)
                .content(placementBody(c, principal)))
        .andExpect(status().isCreated())
        .andReturn()
        .getResponse()
        .getContentAsString();
  }

  private static UUID placementRowOf(String placementJson) {
    return UUID.fromString(JsonPath.read(placementJson, "$.depositTransactionId"));
  }

  /** A NET bank-advice interest entry of R100 gross on the investment. */
  private ResultActions recordInterest(UUID investmentId) throws Exception {
    return mockMvc.perform(
        post("/api/trust-investments/" + investmentId + "/interest")
            .with(owner())
            .contentType(MediaType.APPLICATION_JSON)
            .content(
                """
                {"entryDate": "%s", "grossAmount": 100.00, "presentation": "NET"}
                """
                    .formatted(today)));
  }

  private String allocate(UUID itemId, Client c) throws Exception {
    return mockMvc
        .perform(
            post("/api/unidentified-deposits/" + itemId + "/allocate")
                .with(owner())
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    "{\"clientId\": \"%s\", \"matterId\": \"%s\"}"
                        .formatted(c.client(), c.matter())))
        .andExpect(status().isOk())
        .andReturn()
        .getResponse()
        .getContentAsString();
  }

  private static UUID allocationRowOf(String itemJson) {
    return UUID.fromString(JsonPath.read(itemJson, "$.resolutionTransactionId"));
  }

  /** A HELD unidentified deposit received today on {@code account}; returns the item's id. */
  private UUID unidentifiedItem(UUID account, String amount) {
    UUID depositRow = books.unidentifiedDepositDirect(account, amount, today);
    return jdbc.queryForObject(
        "SELECT id FROM \"%s\".unidentified_deposits WHERE deposit_transaction_id = ?"
            .formatted(tenantSchema),
        UUID.class,
        depositRow);
  }

  private String itemStatusAndResolution(UUID itemId) {
    return jdbc.queryForObject(
        ("SELECT status || '/' || COALESCE(resolution_transaction_id::text, 'null')"
                + " FROM \"%s\".unidentified_deposits WHERE id = ?")
            .formatted(tenantSchema),
        String.class,
        itemId);
  }

  private static UUID idOf(ResultActions actions) throws Exception {
    return UUID.fromString(
        JsonPath.read(actions.andReturn().getResponse().getContentAsString(), "$.id"));
  }

  private String moneyBody(Client c, String amount) {
    return """
        {"clientId": "%s", "matterId": "%s", "amount": %s, "reference": "TCML-%d",
         "description": "closed-matter lock", "transactionDate": "%s"}
        """
        .formatted(c.client(), c.matter(), amount, ++counter, today);
  }

  private String feeTransferBody(Client c, UUID feeNote, String amount) {
    return """
        {"clientId": "%s", "invoiceId": "%s", "amount": %s, "reference": "TCML-FT-%d"}
        """
        .formatted(c.client(), feeNote, amount, ++counter);
  }

  private String transferBody(Client source, Client target, String amount) {
    return """
        {"sourceClientId": "%s", "sourceMatterId": "%s", "targetClientId": "%s",
         "targetMatterId": "%s", "amount": %s, "reference": "TCML-TRF-%d",
         "transactionDate": "%s"}
        """
        .formatted(
            source.client(),
            source.matter(),
            target.client(),
            target.matter(),
            amount,
            ++counter,
            today);
  }

  private String placementBody(Client c, String principal) {
    return """
        {"investmentAccountId": "%s", "clientId": "%s", "matterId": "%s",
         "institution": "Test Bank", "accountNumber": "TCML-INV-%d", "principal": %s,
         "interestRate": 0.07, "depositDate": "%s", "investmentBasis": "CLIENT_INSTRUCTION"}
        """
        .formatted(investmentAccountId, c.client(), c.matter(), ++counter, principal, today);
  }

  /** A SENT fee note of {@code total} with one line on {@code c}'s matter. */
  private UUID sentFeeNote(Client c, String total) {
    UUID invoiceId = UUID.randomUUID();
    jdbc.update(
        """
        INSERT INTO "%s".invoices (id, customer_id, invoice_number, status, currency,
            subtotal, tax_amount, total, due_date, customer_name, org_name, payment_destination,
            created_by, created_at, updated_at)
        VALUES (?, ?, ?, 'SENT', 'ZAR', ?, 0, ?, ?, ?, 'Test Org', 'OPERATING', ?, now(), now())
        """
            .formatted(tenantSchema),
        invoiceId,
        c.client(),
        "INV-TCML-" + (++counter),
        new BigDecimal(total),
        new BigDecimal(total),
        today.plusDays(30),
        c.name(),
        ownerId);
    jdbc.update(
        """
        INSERT INTO "%s".invoice_lines (id, invoice_id, project_id, line_type, description,
            quantity, unit_price, amount, sort_order, tax_exempt, created_at, updated_at)
        VALUES (gen_random_uuid(), ?, ?, 'TIME', 'Legal services', 1, ?, ?, 0, false, now(),
            now())
        """
            .formatted(tenantSchema),
        invoiceId,
        c.matter(),
        new BigDecimal(total),
        new BigDecimal(total));
    return invoiceId;
  }

  /** A client with {@code amount} deposited on a matter of its own. */
  private Client fundedClient(String name, String amount) throws Exception {
    var c = newClientOnMatter(name);
    deposit(trustAccountId, c, amount);
    return c;
  }

  private Client newClientOnMatter(String name) {
    int n = ++counter;
    String clientName = "TCML " + name;
    UUID client =
        as(
            () ->
                transactionTemplate.execute(
                    tx ->
                        customerRepository
                            .save(
                                TestCustomerFactory.createActiveCustomer(
                                    clientName, "tcml_client_" + n + "@test.com", ownerId))
                            .getId()));
    UUID matter =
        as(
            () ->
                transactionTemplate.execute(
                    tx -> {
                      var project = new Project(name + " Matter", "Closed-matter lock", ownerId);
                      project.setCustomerId(client);
                      return projectRepository.saveAndFlush(project).getId();
                    }));
    return new Client(client, matter, clientName);
  }

  private long rowsOn(UUID matterId) {
    Long n =
        jdbc.queryForObject(
            "SELECT count(*) FROM \"%s\".trust_transactions WHERE project_id = ?"
                .formatted(tenantSchema),
            Long.class,
            matterId);
    return n == null ? 0 : n;
  }

  private String statusOf(UUID transactionId) {
    return as(() -> transactionRepository.findById(transactionId).orElseThrow().getStatus());
  }

  private UUID firstApproverOf(UUID transactionId) {
    return as(() -> transactionRepository.findById(transactionId).orElseThrow().getApprovedBy());
  }

  private UUID reversedByOf(UUID transactionId) {
    return as(() -> transactionRepository.findById(transactionId).orElseThrow().getReversedById());
  }

  /** The client's derived balance on the main account (each test client has one matter). */
  private BigDecimal clientBalance(Client c) {
    return books.clientLedger(
        trustAccountId, new TrustBooksFixture.Client(c.client(), c.matter(), c.name()));
  }

  private RequestPostProcessor owner() {
    return TestJwtFactory.ownerJwt(ORG_ID, OWNER_SUB);
  }

  private RequestPostProcessor approver() {
    return TestJwtFactory.ownerJwt(ORG_ID, APPROVER_SUB);
  }

  private <T> T as(Supplier<T> action) {
    return ScopedValue.where(RequestScopes.TENANT_ID, tenantSchema)
        .where(RequestScopes.ORG_ID, ORG_ID)
        .where(RequestScopes.MEMBER_ID, ownerId)
        .where(RequestScopes.ORG_ROLE, "owner")
        .where(
            RequestScopes.CAPABILITIES,
            Set.of("APPROVE_TRUST_PAYMENT", "MANAGE_TRUST", "VIEW_TRUST"))
        .call(action::get);
  }
}
