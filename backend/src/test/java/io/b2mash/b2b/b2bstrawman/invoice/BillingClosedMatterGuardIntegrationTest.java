package io.b2mash.b2b.b2bstrawman.invoice;

import static io.b2mash.b2b.b2bstrawman.testutil.TestMatterLockHelper.expectRefused;
import static io.b2mash.b2b.b2bstrawman.testutil.TestMatterLockHelper.refusalTitle;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import io.b2mash.b2b.b2bstrawman.TestcontainersConfiguration;
import io.b2mash.b2b.b2bstrawman.customer.CustomerRepository;
import io.b2mash.b2b.b2bstrawman.multitenancy.RequestScopes;
import io.b2mash.b2b.b2bstrawman.provisioning.TenantProvisioningService;
import io.b2mash.b2b.b2bstrawman.settings.OrgSettingsRepository;
import io.b2mash.b2b.b2bstrawman.settings.OrgSettingsService;
import io.b2mash.b2b.b2bstrawman.testutil.TestCustomerFactory;
import io.b2mash.b2b.b2bstrawman.testutil.TestEntityHelper;
import io.b2mash.b2b.b2bstrawman.testutil.TestJwtFactory;
import io.b2mash.b2b.b2bstrawman.testutil.TestMatterLockHelper;
import io.b2mash.b2b.b2bstrawman.testutil.TestMemberHelper;
import java.util.List;
import java.util.UUID;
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
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.AbstractMockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Founder ruling 2026-11-29: closing a matter locks billing until it is reopened. On a CLOSED or
 * ARCHIVED matter, a new disbursement, a disbursement edit, a new fee note drawing on the matter's
 * time, a line or disbursement added to a draft for (or already billing) the matter, and a
 * fee-estimate upsert are each refused with a 400 ProblemDetail and change nothing. Payments on a
 * fee note already issued stay open. ACTIVE and COMPLETED matters are unaffected; reopening
 * unlocks.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class BillingClosedMatterGuardIntegrationTest {
  private static final String ORG_ID = "org_billing_closed_matter_guard";
  private static final String OWNER = "user_billing_closed_guard_owner";
  private static final String DISBURSEMENT_CHANGE = "add or change disbursements";
  private static final String BILL = "bill it";
  private static final String BUDGET_CHANGE = "change its fee estimate";

  @Autowired private MockMvc mockMvc;
  @Autowired private TenantProvisioningService provisioningService;
  @Autowired private TransactionTemplate transactionTemplate;
  @Autowired private OrgSettingsService orgSettingsService;
  @Autowired private OrgSettingsRepository orgSettingsRepository;
  @Autowired private CustomerRepository customerRepository;

  private String clientId;

  @BeforeAll
  void setup() throws Exception {
    String schema =
        provisioningService
            .provisionTenant(ORG_ID, "Billing Closed Matter Guard Org", null)
            .schemaName();
    UUID ownerId =
        UUID.fromString(
            TestMemberHelper.syncMember(
                mockMvc,
                ORG_ID,
                OWNER,
                "billing_closed_guard@test.com",
                "Billing Closed Guard Owner",
                "owner"));
    TestMatterLockHelper.enableModules(
        schema,
        transactionTemplate,
        orgSettingsService,
        orgSettingsRepository,
        "matter_closure",
        "disbursements");
    ScopedValue.where(RequestScopes.TENANT_ID, schema)
        .run(
            () ->
                transactionTemplate.executeWithoutResult(
                    tx ->
                        clientId =
                            customerRepository
                                .saveAndFlush(
                                    TestCustomerFactory.createActiveCustomerWithPrerequisiteFields(
                                        "Billing Guard Client",
                                        "billing_guard_client@test.com",
                                        ownerId))
                                .getId()
                                .toString()));
    // A firm rate, so logged time carries a value a fee note can bill.
    mockMvc
        .perform(
            post("/api/billing-rates")
                .with(owner())
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {"memberId":"%s","currency":"ZAR","hourlyRate":1000,"effectiveFrom":"2026-01-01"}
                    """
                        .formatted(ownerId)))
        .andExpect(status().isCreated());
  }

  private record Fixture(UUID matterId, String matterName, String timeEntryId, String draftDisb) {}

  private Fixture fixtureOn(UUID matterId, String name) throws Exception {
    String taskId = TestEntityHelper.createTask(mockMvc, owner(), matterId.toString(), "Work");
    return new Fixture(
        matterId, name, logTime(taskId), createDisbursement(matterId, "Sheriff service"));
  }

  private Fixture fixtureOnActiveMatter(String name) throws Exception {
    return fixtureOn(TestMatterLockHelper.createMatter(mockMvc, owner(), name, clientId), name);
  }

  // ── CLOSED and ARCHIVED: refused, nothing changed ──

  @ParameterizedTest
  @ValueSource(strings = {"CLOSED", "ARCHIVED"})
  void disbursementWrites_onAClosedOrArchivedMatter_areRefused_andChangeNothing(String lock)
      throws Exception {
    var f = fixtureOnActiveMatter("Disb locked " + lock);
    TestMatterLockHelper.lock(mockMvc, owner(), f.matterId(), lock);

    expectRefused(
        mockMvc.perform(createDisbursementRequest(f.matterId(), "Counsel").with(owner())),
        lock,
        DISBURSEMENT_CHANGE);
    expectRefused(
        mockMvc.perform(updateDisbursementRequest(f.draftDisb()).with(owner())),
        lock,
        DISBURSEMENT_CHANGE);

    List<String> descriptions = disbursementDescriptions(f.matterId());
    assertThat(descriptions).containsExactly("Sheriff service");
  }

  @ParameterizedTest
  @ValueSource(strings = {"CLOSED", "ARCHIVED"})
  void newFeeNote_drawingOnAClosedOrArchivedMatter_isRefused_namingTheMatter(String lock)
      throws Exception {
    var f = fixtureOnActiveMatter("Fee note locked " + lock);
    TestMatterLockHelper.lock(mockMvc, owner(), f.matterId(), lock);
    String verb = "CLOSED".equals(lock) ? "is closed. Reopen" : "is archived. Restore";
    int feeNotesBefore = feeNoteCount();

    mockMvc
        .perform(feeNoteRequest(f.timeEntryId()).with(owner()))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.status").value(400))
        .andExpect(jsonPath("$.title").value(refusalTitle(lock)))
        .andExpect(
            jsonPath("$.detail")
                .value("Matter \"%s\" %s it to bill it.".formatted(f.matterName(), verb)));

    assertThat(feeNoteCount()).isEqualTo(feeNotesBefore);
  }

  @ParameterizedTest
  @ValueSource(strings = {"CLOSED", "ARCHIVED"})
  void feeEstimateUpsert_onAClosedOrArchivedMatter_isRefused_andWritesNothing(String lock)
      throws Exception {
    UUID matterId =
        TestMatterLockHelper.createMatter(mockMvc, owner(), "Budget locked " + lock, clientId);
    TestMatterLockHelper.lock(mockMvc, owner(), matterId, lock);

    expectRefused(mockMvc.perform(budgetRequest(matterId).with(owner())), lock, BUDGET_CHANGE);

    mockMvc
        .perform(get("/api/matters/" + matterId + "/budget").with(owner()))
        .andExpect(status().isNotFound());
  }

  @ParameterizedTest
  @ValueSource(strings = {"CLOSED", "ARCHIVED"})
  void addingLinesToADraft_forOrOnALockedMatter_isRefused_andAddsNothing(String lock)
      throws Exception {
    var open = fixtureOnActiveMatter("Draft open " + lock);
    var locked = fixtureOnActiveMatter("Draft locked " + lock);
    String approvedOnLocked = approve(createDisbursement(locked.matterId(), "Counsel opinion"));
    // A draft on the open matter, and one that already bills the matter about to lock.
    String draftOnOpen = createFeeNote(open.timeEntryId());
    String draftOnLocked = createFeeNote(locked.timeEntryId());
    TestMatterLockHelper.lock(mockMvc, owner(), locked.matterId(), lock);
    String verb = "CLOSED".equals(lock) ? "is closed. Reopen" : "is archived. Restore";
    String detail = "Matter \"%s\" %s it to bill it.".formatted(locked.matterName(), verb);
    int openLines = lineCount(draftOnOpen);
    int lockedLines = lineCount(draftOnLocked);

    // A manual line for the locked matter on the open matter's draft.
    expectNamedRefusal(
        mockMvc.perform(manualLineRequest(draftOnOpen, locked.matterId()).with(owner())),
        lock,
        detail);
    // The locked matter's approved disbursement appended to the open matter's draft.
    expectNamedRefusal(
        mockMvc.perform(appendDisbursementRequest(draftOnOpen, approvedOnLocked).with(owner())),
        lock,
        detail);
    // Any line on a draft that already bills the locked matter.
    expectNamedRefusal(
        mockMvc.perform(manualLineRequest(draftOnLocked, open.matterId()).with(owner())),
        lock,
        detail);

    assertThat(lineCount(draftOnOpen)).isEqualTo(openLines);
    assertThat(lineCount(draftOnLocked)).isEqualTo(lockedLines);
  }

  @Test
  void addingLinesToADraft_onAnOpenMatter_works() throws Exception {
    var f = fixtureOnActiveMatter("Draft lines open");
    String approved = approve(createDisbursement(f.matterId(), "Counsel opinion"));
    String draft = createFeeNote(f.timeEntryId());
    mockMvc
        .perform(manualLineRequest(draft, f.matterId()).with(owner()))
        .andExpect(status().isCreated());
    mockMvc
        .perform(appendDisbursementRequest(draft, approved).with(owner()))
        .andExpect(status().isOk());
    assertThat(lineCount(draft)).isEqualTo(3);
  }

  // ── Kept open: a payment on a fee note already issued ──

  @Test
  void paymentOnAnIssuedFeeNote_ofAClosedMatter_isStillRecorded() throws Exception {
    var f = fixtureOnActiveMatter("Paid after close");
    String feeNoteId = createFeeNote(f.timeEntryId());
    mockMvc
        .perform(post("/api/invoices/" + feeNoteId + "/approve").with(owner()))
        .andExpect(status().isOk());
    mockMvc
        .perform(post("/api/invoices/" + feeNoteId + "/send").with(owner()))
        .andExpect(status().isOk());
    TestMatterLockHelper.lock(mockMvc, owner(), f.matterId(), "CLOSED");

    double total =
        ((Number)
                JsonPath.read(
                    mockMvc
                        .perform(get("/api/invoices/" + feeNoteId).with(owner()))
                        .andReturn()
                        .getResponse()
                        .getContentAsString(),
                    "$.total"))
            .doubleValue();
    mockMvc
        .perform(
            post("/api/invoices/" + feeNoteId + "/payment")
                .with(owner())
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    "{\"amount\":%s,\"paymentMethod\":\"EFT\",\"paymentReference\":\"EFT-1\"}"
                        .formatted(total)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("PAID"));
  }

  @ParameterizedTest
  @ValueSource(strings = {"CLOSED", "ARCHIVED"})
  void feeEstimateDelete_onALockedMatter_isRefused_andTheEstimateStays(String lock)
      throws Exception {
    UUID matterId =
        TestMatterLockHelper.createMatter(mockMvc, owner(), "Budget delete " + lock, clientId);
    mockMvc.perform(budgetRequest(matterId).with(owner())).andExpect(status().isOk());
    TestMatterLockHelper.lock(mockMvc, owner(), matterId, lock);

    expectRefused(
        mockMvc.perform(delete("/api/matters/" + matterId + "/budget").with(owner())),
        lock,
        BUDGET_CHANGE);

    mockMvc
        .perform(get("/api/matters/" + matterId + "/budget").with(owner()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.budgetHours").value(10));
  }

  @ParameterizedTest
  @ValueSource(strings = {"CLOSED", "ARCHIVED"})
  void everyDisbursementTransition_onALockedMatter_isRefused_andChangesNothing(String lock)
      throws Exception {
    var d = disbursementsInEveryState("Disb transitions " + lock);
    TestMatterLockHelper.lock(mockMvc, owner(), d.matterId(), lock);

    for (var write : disbursementTransitions(d)) {
      expectRefused(mockMvc.perform(write.with(owner())), lock, DISBURSEMENT_CHANGE);
    }
    expectRefused(
        mockMvc.perform(
            post("/api/legal/disbursements/" + d.pending() + "/reject")
                .with(owner())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"notes\":\"No\"}")),
        lock,
        DISBURSEMENT_CHANGE);

    expectDisbursement(d.draft(), "DRAFT", "UNBILLED");
    expectDisbursement(d.pending(), "PENDING_APPROVAL", "UNBILLED");
    expectDisbursement(d.toWriteOff(), "DRAFT", "UNBILLED");
    expectDisbursement(d.writtenOff(), "DRAFT", "WRITTEN_OFF");
    mockMvc
        .perform(get("/api/legal/disbursements/" + d.draft()).with(owner()))
        .andExpect(jsonPath("$.receiptDocumentId").doesNotExist());
  }

  @Test
  void everyDisbursementTransition_onAnOpenMatter_works() throws Exception {
    var d = disbursementsInEveryState("Disb transitions open");
    for (var write : disbursementTransitions(d)) {
      mockMvc.perform(write.with(owner())).andExpect(status().isOk());
    }
  }

  @ParameterizedTest
  @ValueSource(strings = {"CLOSED", "ARCHIVED"})
  void aDraftThatSurvivesAClose_cannotBeEditedApprovedOrSent(String lock) throws Exception {
    var f = fixtureOnActiveMatter("Surviving draft " + lock);
    String draft = createFeeNote(f.timeEntryId());
    String lineId = firstLineId(draft);
    TestMatterLockHelper.lock(mockMvc, owner(), f.matterId(), lock);
    String verb = "CLOSED".equals(lock) ? "is closed. Reopen" : "is archived. Restore";
    String detail = "Matter \"%s\" %s it to bill it.".formatted(f.matterName(), verb);

    expectNamedRefusal(
        mockMvc.perform(post("/api/invoices/" + draft + "/approve").with(owner())), lock, detail);
    expectNamedRefusal(
        mockMvc.perform(
            put("/api/invoices/" + draft)
                .with(owner())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"notes\":\"Changed after close\"}")),
        lock,
        detail);
    expectNamedRefusal(
        mockMvc.perform(
            put("/api/invoices/" + draft + "/lines/" + lineId)
                .with(owner())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"description\":\"Changed\",\"quantity\":2,\"unitPrice\":100}")),
        lock,
        detail);
    expectNamedRefusal(
        mockMvc.perform(delete("/api/invoices/" + draft + "/lines/" + lineId).with(owner())),
        lock,
        detail);
    // A draft can only be sent once approved, and it cannot be approved.
    mockMvc
        .perform(post("/api/invoices/" + draft + "/send").with(owner()))
        .andExpect(status().isConflict());

    mockMvc
        .perform(get("/api/invoices/" + draft).with(owner()))
        .andExpect(jsonPath("$.status").value("DRAFT"))
        .andExpect(jsonPath("$.notes").doesNotExist())
        .andExpect(jsonPath("$.lines.length()").value(1));

    TestMatterLockHelper.unlock(mockMvc, owner(), f.matterId(), lock);
    mockMvc
        .perform(post("/api/invoices/" + draft + "/approve").with(owner()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("APPROVED"));
  }

  @ParameterizedTest
  @ValueSource(strings = {"CLOSED", "ARCHIVED"})
  void aSentFeeNote_onALockedMatter_stillTakesPayment(String lock) throws Exception {
    var f = fixtureOnActiveMatter("Sent before close " + lock);
    String feeNote = createFeeNote(f.timeEntryId());
    mockMvc
        .perform(post("/api/invoices/" + feeNote + "/approve").with(owner()))
        .andExpect(status().isOk());
    mockMvc
        .perform(
            post("/api/invoices/" + feeNote + "/send")
                .with(owner())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"overrideWarnings\": true}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("SENT"));
    TestMatterLockHelper.lock(mockMvc, owner(), f.matterId(), lock);

    // Founder ruling 2026-11-29: only DRAFT fee notes are locked; collecting on a sent one is not
    // billing the matter.
    var read =
        mockMvc
            .perform(get("/api/invoices/" + feeNote).with(owner()))
            .andExpect(status().isOk())
            .andReturn();
    Number balance = JsonPath.read(read.getResponse().getContentAsString(), "$.balanceDue");
    mockMvc
        .perform(
            post("/api/invoices/" + feeNote + "/payment")
                .with(owner())
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    "{\"amount\": %s, \"paymentMethod\": \"EFT\", \"paymentReference\": \"EFT-%s\"}"
                        .formatted(
                            new java.math.BigDecimal(balance.toString()).toPlainString(), lock)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("PAID"));
  }

  // ── ACTIVE / COMPLETED / reopened: unaffected ──

  @Test
  void billingWrites_onAnActiveMatter_work() throws Exception {
    expectEveryWriteSucceeds(fixtureOnActiveMatter("Billing active"));
  }

  @Test
  void billingWrites_onACompletedMatter_work() throws Exception {
    UUID matterId =
        TestMatterLockHelper.createMatter(mockMvc, owner(), "Billing completed", clientId);
    TestMatterLockHelper.complete(mockMvc, owner(), matterId);
    expectEveryWriteSucceeds(fixtureOn(matterId, "Billing completed"));
  }

  @ParameterizedTest
  @ValueSource(strings = {"CLOSED", "ARCHIVED"})
  void billingWrites_workAgain_afterTheMatterIsReopened(String lock) throws Exception {
    var f = fixtureOnActiveMatter("Billing reopened " + lock);
    TestMatterLockHelper.lock(mockMvc, owner(), f.matterId(), lock);
    expectRefused(mockMvc.perform(budgetRequest(f.matterId()).with(owner())), lock, BUDGET_CHANGE);
    TestMatterLockHelper.unlock(mockMvc, owner(), f.matterId(), lock);
    expectEveryWriteSucceeds(f);
  }

  private void expectEveryWriteSucceeds(Fixture f) throws Exception {
    mockMvc
        .perform(createDisbursementRequest(f.matterId(), "Counsel").with(owner()))
        .andExpect(status().isCreated());
    mockMvc
        .perform(updateDisbursementRequest(f.draftDisb()).with(owner()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.description").value("Sheriff service (corrected)"));
    mockMvc.perform(feeNoteRequest(f.timeEntryId()).with(owner())).andExpect(status().isCreated());
    mockMvc
        .perform(budgetRequest(f.matterId()).with(owner()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.budgetHours").value(10));
  }

  // ── helpers ──

  private String logTime(String taskId) throws Exception {
    var result =
        mockMvc
            .perform(
                post("/api/tasks/" + taskId + "/time-entries")
                    .with(owner())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"date\":\"2026-04-01\",\"durationMinutes\":60,\"billable\":true}"))
            .andExpect(status().isCreated())
            .andReturn();
    return JsonPath.read(result.getResponse().getContentAsString(), "$.id");
  }

  private MockHttpServletRequestBuilder createDisbursementRequest(
      UUID matterId, String description) {
    return post("/api/legal/disbursements")
        .contentType(MediaType.APPLICATION_JSON)
        .content(
            """
            {"matterId":"%s","clientId":"%s","category":"SHERIFF_FEES","description":"%s",
             "amount":250.00,"paymentSource":"OFFICE_ACCOUNT","incurredDate":"2026-04-01",
             "supplierName":"Sheriff Pretoria","supplierReference":"SP-1"}
            """
                .formatted(matterId, clientId, description));
  }

  private String createDisbursement(UUID matterId, String description) throws Exception {
    var result =
        mockMvc
            .perform(createDisbursementRequest(matterId, description).with(owner()))
            .andExpect(status().isCreated())
            .andReturn();
    return JsonPath.read(result.getResponse().getContentAsString(), "$.id");
  }

  private MockHttpServletRequestBuilder updateDisbursementRequest(String disbursementId) {
    return patch("/api/legal/disbursements/" + disbursementId)
        .contentType(MediaType.APPLICATION_JSON)
        .content("{\"description\":\"Sheriff service (corrected)\"}");
  }

  private List<String> disbursementDescriptions(UUID matterId) throws Exception {
    var result =
        mockMvc
            .perform(
                get("/api/legal/disbursements")
                    .param("matterId", matterId.toString())
                    .with(owner()))
            .andExpect(status().isOk())
            .andReturn();
    return JsonPath.read(result.getResponse().getContentAsString(), "$.content[*].description");
  }

  private MockHttpServletRequestBuilder feeNoteRequest(String timeEntryId) {
    return post("/api/invoices")
        .contentType(MediaType.APPLICATION_JSON)
        .content(
            "{\"clientId\":\"%s\",\"currency\":\"ZAR\",\"timeEntryIds\":[\"%s\"]}"
                .formatted(clientId, timeEntryId));
  }

  private String createFeeNote(String timeEntryId) throws Exception {
    var result =
        mockMvc
            .perform(feeNoteRequest(timeEntryId).with(owner()))
            .andExpect(status().isCreated())
            .andReturn();
    return JsonPath.read(result.getResponse().getContentAsString(), "$.id");
  }

  private int feeNoteCount() throws Exception {
    var result =
        mockMvc
            .perform(get("/api/invoices").param("clientId", clientId).with(owner()))
            .andExpect(status().isOk())
            .andReturn();
    List<?> ids = JsonPath.read(result.getResponse().getContentAsString(), "$[*].id");
    return ids.size();
  }

  private String approve(String disbursementId) throws Exception {
    mockMvc
        .perform(post("/api/legal/disbursements/" + disbursementId + "/submit").with(owner()))
        .andExpect(status().isOk());
    mockMvc
        .perform(
            post("/api/legal/disbursements/" + disbursementId + "/approve")
                .with(owner())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"notes\":\"Approved\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.approvalStatus").value("APPROVED"));
    return disbursementId;
  }

  private MockHttpServletRequestBuilder manualLineRequest(String feeNoteId, UUID matterId) {
    return post("/api/invoices/" + feeNoteId + "/lines")
        .contentType(MediaType.APPLICATION_JSON)
        .content(
            "{\"matterId\":\"%s\",\"description\":\"Consultation\",\"quantity\":1,\"unitPrice\":500}"
                .formatted(matterId));
  }

  private MockHttpServletRequestBuilder appendDisbursementRequest(
      String feeNoteId, String disbursementId) {
    return post("/api/invoices/" + feeNoteId + "/disbursement-lines")
        .contentType(MediaType.APPLICATION_JSON)
        .content("{\"disbursementIds\":[\"%s\"]}".formatted(disbursementId));
  }

  private int lineCount(String feeNoteId) throws Exception {
    var result =
        mockMvc
            .perform(get("/api/invoices/" + feeNoteId).with(owner()))
            .andExpect(status().isOk())
            .andReturn();
    List<?> lines = JsonPath.read(result.getResponse().getContentAsString(), "$.lines[*].id");
    return lines.size();
  }

  private static void expectNamedRefusal(
      org.springframework.test.web.servlet.ResultActions result, String lock, String detail)
      throws Exception {
    result
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.status").value(400))
        .andExpect(jsonPath("$.title").value(refusalTitle(lock)))
        .andExpect(jsonPath("$.detail").value(detail));
  }

  private record Disbursements(
      UUID matterId, String draft, String pending, String toWriteOff, String writtenOff) {}

  private Disbursements disbursementsInEveryState(String name) throws Exception {
    UUID matterId = TestMatterLockHelper.createMatter(mockMvc, owner(), name, clientId);
    String pending = createDisbursement(matterId, "Pending");
    mockMvc
        .perform(post("/api/legal/disbursements/" + pending + "/submit").with(owner()))
        .andExpect(status().isOk());
    String writtenOff = createDisbursement(matterId, "Written off");
    mockMvc
        .perform(
            post("/api/legal/disbursements/" + writtenOff + "/write-off")
                .with(owner())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"Not recoverable\"}"))
        .andExpect(status().isOk());
    return new Disbursements(
        matterId,
        createDisbursement(matterId, "Draft"),
        pending,
        createDisbursement(matterId, "To write off"),
        writtenOff);
  }

  /**
   * Submit, approve, reject, write-off, restore and receipt upload, one per disbursement in the
   * state it needs. approve and reject act on the same pending disbursement, so on an open matter
   * only approve is sent (reject would find it approved).
   */
  private List<AbstractMockHttpServletRequestBuilder<?>> disbursementTransitions(Disbursements d) {
    String base = "/api/legal/disbursements/";
    var transitions = new java.util.ArrayList<AbstractMockHttpServletRequestBuilder<?>>();
    transitions.add(post(base + d.draft() + "/submit"));
    transitions.add(
        post(base + d.pending() + "/approve")
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"notes\":\"OK\"}"));
    transitions.add(
        post(base + d.toWriteOff() + "/write-off")
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"reason\":\"Not recoverable\"}"));
    transitions.add(post(base + d.writtenOff() + "/restore"));
    transitions.add(
        multipart(base + d.draft() + "/receipt")
            .file(
                new MockMultipartFile(
                    "file", "receipt.pdf", "application/pdf", "%PDF-1.4 receipt".getBytes())));
    return transitions;
  }

  private void expectDisbursement(String id, String approval, String billing) throws Exception {
    mockMvc
        .perform(get("/api/legal/disbursements/" + id).with(owner()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.approvalStatus").value(approval))
        .andExpect(jsonPath("$.billingStatus").value(billing));
  }

  private String firstLineId(String feeNoteId) throws Exception {
    var result =
        mockMvc
            .perform(get("/api/invoices/" + feeNoteId).with(owner()))
            .andExpect(status().isOk())
            .andReturn();
    return JsonPath.read(result.getResponse().getContentAsString(), "$.lines[0].id");
  }

  private MockHttpServletRequestBuilder budgetRequest(UUID matterId) {
    return put("/api/matters/" + matterId + "/budget")
        .contentType(MediaType.APPLICATION_JSON)
        .content("{\"budgetHours\":10}");
  }

  private JwtRequestPostProcessor owner() {
    return TestJwtFactory.ownerJwt(ORG_ID, OWNER);
  }
}
