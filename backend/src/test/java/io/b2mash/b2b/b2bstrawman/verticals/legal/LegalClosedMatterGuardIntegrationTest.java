package io.b2mash.b2b.b2bstrawman.verticals.legal;

import static io.b2mash.b2b.b2bstrawman.testutil.TestCustomerFactory.createActiveCustomer;
import static io.b2mash.b2b.b2bstrawman.testutil.TestMatterLockHelper.expectRefused;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import io.b2mash.b2b.b2bstrawman.TestcontainersConfiguration;
import io.b2mash.b2b.b2bstrawman.customer.CustomerRepository;
import io.b2mash.b2b.b2bstrawman.multitenancy.RequestScopes;
import io.b2mash.b2b.b2bstrawman.notification.NotificationRepository;
import io.b2mash.b2b.b2bstrawman.project.Project;
import io.b2mash.b2b.b2bstrawman.project.ProjectRepository;
import io.b2mash.b2b.b2bstrawman.provisioning.TenantProvisioningService;
import io.b2mash.b2b.b2bstrawman.settings.OrgSettingsRepository;
import io.b2mash.b2b.b2bstrawman.settings.OrgSettingsService;
import io.b2mash.b2b.b2bstrawman.testutil.TestJwtFactory;
import io.b2mash.b2b.b2bstrawman.testutil.TestMatterLockHelper;
import io.b2mash.b2b.b2bstrawman.testutil.TestMemberHelper;
import io.b2mash.b2b.b2bstrawman.verticals.legal.courtcalendar.CourtDateReminderJob;
import java.time.LocalDate;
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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Founder ruling 2026-11-29: closing a matter locks new work until it is reopened. On a CLOSED or
 * ARCHIVED matter, prescription trackers cannot be created, updated or interrupted, and information
 * requests cannot be created (ad hoc or from a template), sent or re-notified — each refused with a
 * 400 ProblemDetail, nothing written. The daily prescription-warning job and the
 * information-request reminder job skip locked matters. ACTIVE and COMPLETED matters are
 * unaffected; reopening unlocks.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class LegalClosedMatterGuardIntegrationTest {
  private static final String ORG_ID = "org_legal_closed_matter_guard";
  private static final String OWNER = "user_legal_closed_guard_owner";
  private static final String PRESCRIPTION_CHANGE = "add or change prescription trackers";
  private static final String REQUEST_CHANGE = "request information on it";

  @Autowired private MockMvc mockMvc;
  @Autowired private TenantProvisioningService provisioningService;
  @Autowired private TransactionTemplate transactionTemplate;
  @Autowired private OrgSettingsService orgSettingsService;
  @Autowired private OrgSettingsRepository orgSettingsRepository;
  @Autowired private CustomerRepository customerRepository;
  @Autowired private ProjectRepository projectRepository;
  @Autowired private NotificationRepository notificationRepository;
  @Autowired private JdbcTemplate jdbcTemplate;
  @Autowired private CourtDateReminderJob reminderJob;

  @Autowired
  private io.b2mash.b2b.b2bstrawman.informationrequest.RequestReminderScheduler
      requestReminderScheduler;

  private String schema;
  private UUID memberId;
  private UUID clientId;
  private String portalContactId;
  private String requestTemplateId;

  @BeforeAll
  void setup() throws Exception {
    schema =
        provisioningService
            .provisionTenant(ORG_ID, "Legal Closed Matter Guard Org", null)
            .schemaName();
    memberId =
        UUID.fromString(
            TestMemberHelper.syncMember(
                mockMvc,
                ORG_ID,
                OWNER,
                "legal_closed_guard@test.com",
                "Legal Closed Guard Owner",
                "owner"));
    TestMatterLockHelper.enableModules(
        schema,
        transactionTemplate,
        orgSettingsService,
        orgSettingsRepository,
        "matter_closure",
        "court_calendar",
        "information_requests");
    inTenant(
        () ->
            transactionTemplate.executeWithoutResult(
                tx ->
                    clientId =
                        customerRepository
                            .saveAndFlush(
                                createActiveCustomer(
                                    "Legal Guard Client", "legal_guard_client@test.com", memberId))
                            .getId()));
    portalContactId = UUID.randomUUID().toString();
    jdbcTemplate.update(
        "INSERT INTO \"%s\".portal_contacts (id, org_id, customer_id, email, display_name, role,"
                .formatted(schema)
            + " status, created_at, updated_at) VALUES (?::uuid, ?, ?::uuid, ?, ?, 'PRIMARY',"
            + " 'ACTIVE', now(), now())",
        portalContactId,
        ORG_ID,
        clientId.toString(),
        "legal_guard_contact@test.com",
        "Legal Guard Contact");
    var template =
        mockMvc
            .perform(
                post("/api/request-templates")
                    .with(owner())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        """
                        {"name":"Guard Template","description":"For the guard test",
                         "items":[{"name":"ID copy","description":"Certified","responseType":"FILE_UPLOAD",
                                   "required":true,"sortOrder":0}]}
                        """))
            .andExpect(status().isCreated())
            .andReturn();
    requestTemplateId = JsonPath.read(template.getResponse().getContentAsString(), "$.id");
  }

  private record Fixture(UUID matterId, String tracker, String draftRequest, String sentRequest) {}

  private Fixture fixtureOn(UUID matterId) throws Exception {
    return new Fixture(
        matterId,
        createTracker(matterId, LocalDate.now().minusYears(1)),
        createDraftRequest(matterId),
        sendRequest(createDraftRequest(matterId)));
  }

  private String sendRequest(String requestId) throws Exception {
    mockMvc
        .perform(post("/api/information-requests/" + requestId + "/send").with(owner()))
        .andExpect(status().isOk());
    return requestId;
  }

  // ── CLOSED and ARCHIVED: refused, nothing changed ──

  @ParameterizedTest
  @ValueSource(strings = {"CLOSED", "ARCHIVED"})
  void prescriptionAndRequestWrites_onALockedMatter_areRefused_andChangeNothing(String lock)
      throws Exception {
    var f = fixtureOn(createMatter("Locked " + lock + " legal"));
    TestMatterLockHelper.lock(mockMvc, owner(), f.matterId(), lock);
    // The lock itself: an override close stops the running tracker (founder ruling 2026-11-29,
    // OverrideCloseAutoResolveIntegrationTest); an archive leaves it running.
    String statusAfterLock = "CLOSED".equals(lock) ? "STOPPED" : "RUNNING";
    assertThat(trackerStatus(f.tracker())).isEqualTo(statusAfterLock);

    expectRefused(
        mockMvc.perform(
            createTrackerRequest(f.matterId(), LocalDate.now().minusYears(1)).with(owner())),
        lock,
        PRESCRIPTION_CHANGE);
    expectRefused(
        mockMvc.perform(updateTrackerRequest(f.tracker()).with(owner())),
        lock,
        PRESCRIPTION_CHANGE);
    expectRefused(
        mockMvc.perform(interruptRequest(f.tracker()).with(owner())), lock, PRESCRIPTION_CHANGE);
    expectRefused(mockMvc.perform(adHocRequest(f.matterId()).with(owner())), lock, REQUEST_CHANGE);
    expectRefused(
        mockMvc.perform(fromTemplateRequest(f.matterId()).with(owner())), lock, REQUEST_CHANGE);
    expectRefused(
        mockMvc.perform(
            post("/api/information-requests/" + f.draftRequest() + "/send").with(owner())),
        lock,
        REQUEST_CHANGE);
    expectRefused(
        mockMvc.perform(
            post("/api/information-requests/" + f.sentRequest() + "/resend-notification")
                .with(owner())),
        lock,
        REQUEST_CHANGE);

    mockMvc
        .perform(get("/api/prescription-trackers/" + f.tracker()).with(owner()))
        .andExpect(jsonPath("$.status").value(statusAfterLock))
        .andExpect(jsonPath("$.prescriptionType").value("GENERAL_3Y"))
        .andExpect(jsonPath("$.interruptionDate").doesNotExist());
    assertThat(trackerCount(f.matterId())).isEqualTo(1);
    assertThat(requestStatuses(f.matterId())).containsExactlyInAnyOrder("DRAFT", "SENT");
  }

  @Test
  void prescriptionWarningJob_skipsClosedAndArchivedMatters_warnsOnActiveAndCompleted()
      throws Exception {
    LocalDate dueInTenDays = LocalDate.now().minusYears(3).plusDays(10);
    UUID closed = createMatter("Closed warning");
    UUID archived = createMatter("Archived warning");
    UUID active = createMatter("Active warning");
    UUID completed = createMatter("Completed warning");
    String onClosed = createTracker(closed, dueInTenDays);
    String onArchived = createTracker(archived, dueInTenDays);
    String onActive = createTracker(active, dueInTenDays);
    String onCompleted = createTracker(completed, dueInTenDays);
    // An override close now stops the tracker, so a CLOSED matter with a RUNNING tracker is legacy
    // data (closed before 2026-11-29); build it through the entity's close to keep the job's
    // closed-matter filter under test.
    closeLeavingTrackersRunning(closed);
    TestMatterLockHelper.lock(mockMvc, owner(), archived, "ARCHIVED");
    TestMatterLockHelper.complete(mockMvc, owner(), completed);
    String closedStatusBefore = trackerStatus(onClosed);
    // Still open (RUNNING, read as WARNED this close to its date), not STOPPED.
    assertThat(closedStatusBefore).isIn("RUNNING", "WARNED");

    reminderJob.execute();

    assertThat(hasWarning(onClosed)).isFalse();
    assertThat(hasWarning(onArchived)).isFalse();
    assertThat(hasWarning(onActive)).isTrue();
    assertThat(hasWarning(onCompleted)).isTrue();
    // A skipped tracker is not touched at all.
    assertThat(trackerStatus(onClosed)).isEqualTo(closedStatusBefore);
  }

  // ── ACTIVE / COMPLETED / reopened: unaffected ──

  @Test
  void prescriptionAndRequestWrites_onAnActiveMatter_work() throws Exception {
    expectEveryWriteSucceeds(fixtureOn(createMatter("Active legal")));
  }

  @Test
  void prescriptionAndRequestWrites_onACompletedMatter_work() throws Exception {
    UUID matterId = createMatter("Completed legal");
    TestMatterLockHelper.complete(mockMvc, owner(), matterId);
    expectEveryWriteSucceeds(fixtureOn(matterId));
  }

  @ParameterizedTest
  @ValueSource(strings = {"CLOSED", "ARCHIVED"})
  void prescriptionAndRequestWrites_workAgain_afterTheMatterIsReopened(String lock)
      throws Exception {
    var f = fixtureOn(createMatter("Reopened " + lock + " legal"));
    TestMatterLockHelper.lock(mockMvc, owner(), f.matterId(), lock);
    expectRefused(mockMvc.perform(adHocRequest(f.matterId()).with(owner())), lock, REQUEST_CHANGE);
    TestMatterLockHelper.unlock(mockMvc, owner(), f.matterId(), lock);
    if ("CLOSED".equals(lock)) {
      // The override close STOPPED the tracker and a reopen does not restart it (founder ruling
      // 2026-11-29): it stays refused; every write works on a new tracker.
      mockMvc
          .perform(updateTrackerRequest(f.tracker()).with(owner()))
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.title").value("Prescription tracker is stopped"));
      f =
          new Fixture(
              f.matterId(),
              createTracker(f.matterId(), LocalDate.now().minusYears(1)),
              f.draftRequest(),
              f.sentRequest());
    }
    expectEveryWriteSucceeds(f);
  }

  /** A matter override-closed before 2026-11-29: CLOSED, its trackers still RUNNING. */
  private void closeLeavingTrackersRunning(UUID matterId) {
    inTenant(
        () ->
            transactionTemplate.executeWithoutResult(
                tx -> {
                  var project = projectRepository.findById(matterId).orElseThrow();
                  project.closeMatter(java.time.Instant.now(), 5);
                  projectRepository.saveAndFlush(project);
                }));
  }

  private void expectEveryWriteSucceeds(Fixture f) throws Exception {
    mockMvc
        .perform(createTrackerRequest(f.matterId(), LocalDate.now().minusYears(1)).with(owner()))
        .andExpect(status().isCreated());
    mockMvc
        .perform(updateTrackerRequest(f.tracker()).with(owner()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.prescriptionType").value("DEBT_6Y"));
    mockMvc
        .perform(interruptRequest(f.tracker()).with(owner()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("INTERRUPTED"));
    mockMvc.perform(adHocRequest(f.matterId()).with(owner())).andExpect(status().isCreated());
    mockMvc
        .perform(fromTemplateRequest(f.matterId()).with(owner()))
        .andExpect(status().isCreated());
    mockMvc
        .perform(post("/api/information-requests/" + f.draftRequest() + "/send").with(owner()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("SENT"));
    mockMvc
        .perform(
            post("/api/information-requests/" + f.sentRequest() + "/resend-notification")
                .with(owner()))
        .andExpect(status().isOk());
  }

  @Test
  void requestReminderJob_skipsClosedAndArchivedMatters_remindsOnAnActiveOne() throws Exception {
    UUID closed = createMatter("Closed reminder");
    UUID archived = createMatter("Archived reminder");
    UUID active = createMatter("Active reminder");
    String onClosed = sendRequest(createDraftRequest(closed));
    String onArchived = sendRequest(createDraftRequest(archived));
    String onActive = sendRequest(createDraftRequest(active));
    TestMatterLockHelper.lock(mockMvc, owner(), closed, "CLOSED");
    TestMatterLockHelper.lock(mockMvc, owner(), archived, "ARCHIVED");
    for (String id : List.of(onClosed, onArchived, onActive)) {
      jdbcTemplate.update(
          "UPDATE \"%s\".information_requests SET sent_at = ? WHERE id = ?::uuid".formatted(schema),
          java.sql.Timestamp.from(
              java.time.Instant.now().minus(30, java.time.temporal.ChronoUnit.DAYS)),
          id);
    }

    requestReminderScheduler.checkRequestReminders();

    assertThat(lastReminderOf(onClosed)).isNull();
    assertThat(lastReminderOf(onArchived)).isNull();
    assertThat(lastReminderOf(onActive)).isNotNull();
  }

  private Object lastReminderOf(String requestId) {
    return jdbcTemplate.queryForObject(
        "SELECT last_reminder_sent_at FROM \"%s\".information_requests WHERE id = ?::uuid"
            .formatted(schema),
        Object.class,
        requestId);
  }

  // ── helpers ──

  private UUID createMatter(String name) {
    UUID[] id = new UUID[1];
    inTenant(
        () ->
            transactionTemplate.executeWithoutResult(
                tx -> {
                  var project = new Project(name, "Closed-matter legal guard", memberId);
                  project.setCustomerId(clientId);
                  id[0] = projectRepository.saveAndFlush(project).getId();
                }));
    return id[0];
  }

  private MockHttpServletRequestBuilder createTrackerRequest(UUID matterId, LocalDate cause) {
    return post("/api/prescription-trackers")
        .contentType(MediaType.APPLICATION_JSON)
        .content(
            "{\"matterId\":\"%s\",\"causeOfActionDate\":\"%s\",\"prescriptionType\":\"GENERAL_3Y\"}"
                .formatted(matterId, cause));
  }

  private String createTracker(UUID matterId, LocalDate cause) throws Exception {
    var result =
        mockMvc
            .perform(createTrackerRequest(matterId, cause).with(owner()))
            .andExpect(status().isCreated())
            .andReturn();
    return JsonPath.read(result.getResponse().getContentAsString(), "$.id");
  }

  private MockHttpServletRequestBuilder updateTrackerRequest(String trackerId) {
    return put("/api/prescription-trackers/" + trackerId)
        .contentType(MediaType.APPLICATION_JSON)
        .content(
            "{\"causeOfActionDate\":\"%s\",\"prescriptionType\":\"DEBT_6Y\"}"
                .formatted(LocalDate.now().minusYears(1)));
  }

  private MockHttpServletRequestBuilder interruptRequest(String trackerId) {
    return post("/api/prescription-trackers/" + trackerId + "/interrupt")
        .contentType(MediaType.APPLICATION_JSON)
        .content(
            "{\"interruptionDate\":\"%s\",\"interruptionReason\":\"Summons served\"}"
                .formatted(LocalDate.now()));
  }

  private int trackerCount(UUID matterId) throws Exception {
    var result =
        mockMvc
            .perform(
                get("/api/prescription-trackers")
                    .param("matterId", matterId.toString())
                    .with(owner()))
            .andExpect(status().isOk())
            .andReturn();
    List<?> ids = JsonPath.read(result.getResponse().getContentAsString(), "$.content[*].id");
    return ids.size();
  }

  private MockHttpServletRequestBuilder adHocRequest(UUID matterId) {
    return post("/api/information-requests")
        .contentType(MediaType.APPLICATION_JSON)
        .content(
            """
            {"clientId":"%s","matterId":"%s","portalContactId":"%s",
             "items":[{"name":"Proof of address","description":"Recent","responseType":"FILE_UPLOAD",
                       "required":true,"sortOrder":0}]}
            """
                .formatted(clientId, matterId, portalContactId));
  }

  private MockHttpServletRequestBuilder fromTemplateRequest(UUID matterId) {
    return post("/api/information-requests")
        .contentType(MediaType.APPLICATION_JSON)
        .content(
            """
            {"requestTemplateId":"%s","clientId":"%s","matterId":"%s","portalContactId":"%s"}
            """
                .formatted(requestTemplateId, clientId, matterId, portalContactId));
  }

  private String createDraftRequest(UUID matterId) throws Exception {
    var result =
        mockMvc
            .perform(adHocRequest(matterId).with(owner()))
            .andExpect(status().isCreated())
            .andReturn();
    return JsonPath.read(result.getResponse().getContentAsString(), "$.id");
  }

  private List<String> requestStatuses(UUID matterId) throws Exception {
    var result =
        mockMvc
            .perform(
                get("/api/information-requests")
                    .param("projectId", matterId.toString())
                    .with(owner()))
            .andExpect(status().isOk())
            .andReturn();
    return JsonPath.read(result.getResponse().getContentAsString(), "$[*].status");
  }

  private String trackerStatus(String trackerId) throws Exception {
    var result =
        mockMvc
            .perform(get("/api/prescription-trackers/" + trackerId).with(owner()))
            .andExpect(status().isOk())
            .andReturn();
    return JsonPath.read(result.getResponse().getContentAsString(), "$.status");
  }

  private boolean hasWarning(String trackerId) {
    Boolean[] exists = new Boolean[1];
    inTenant(
        () ->
            exists[0] =
                transactionTemplate.execute(
                    tx ->
                        notificationRepository.existsByTypeAndReferenceEntityId(
                            "PRESCRIPTION_WARNING", UUID.fromString(trackerId))));
    return exists[0];
  }

  private JwtRequestPostProcessor owner() {
    return TestJwtFactory.ownerJwt(ORG_ID, OWNER);
  }

  private void inTenant(Runnable action) {
    ScopedValue.where(RequestScopes.TENANT_ID, schema).run(action);
  }
}
