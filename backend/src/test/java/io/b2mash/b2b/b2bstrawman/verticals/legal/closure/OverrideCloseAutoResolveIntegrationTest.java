package io.b2mash.b2b.b2bstrawman.verticals.legal.closure;

import static io.b2mash.b2b.b2bstrawman.testutil.TestCustomerFactory.createActiveCustomer;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import io.b2mash.b2b.b2bstrawman.TestcontainersConfiguration;
import io.b2mash.b2b.b2bstrawman.audit.AuditEvent;
import io.b2mash.b2b.b2bstrawman.audit.AuditEventFilter;
import io.b2mash.b2b.b2bstrawman.audit.AuditService;
import io.b2mash.b2b.b2bstrawman.config.KaziTime;
import io.b2mash.b2b.b2bstrawman.customer.CustomerProject;
import io.b2mash.b2b.b2bstrawman.customer.CustomerProjectRepository;
import io.b2mash.b2b.b2bstrawman.customer.CustomerRepository;
import io.b2mash.b2b.b2bstrawman.customerbackend.repository.PortalDeadlineViewRepository;
import io.b2mash.b2b.b2bstrawman.event.CourtDateCancelledEvent;
import io.b2mash.b2b.b2bstrawman.event.PrescriptionDeadlineClearedEvent;
import io.b2mash.b2b.b2bstrawman.invoice.Invoice;
import io.b2mash.b2b.b2bstrawman.invoice.InvoiceLine;
import io.b2mash.b2b.b2bstrawman.invoice.InvoiceLineRepository;
import io.b2mash.b2b.b2bstrawman.invoice.InvoiceRepository;
import io.b2mash.b2b.b2bstrawman.multitenancy.RequestScopes;
import io.b2mash.b2b.b2bstrawman.project.Project;
import io.b2mash.b2b.b2bstrawman.project.ProjectRepository;
import io.b2mash.b2b.b2bstrawman.provisioning.TenantProvisioningService;
import io.b2mash.b2b.b2bstrawman.settings.OrgSettingsRepository;
import io.b2mash.b2b.b2bstrawman.settings.OrgSettingsService;
import io.b2mash.b2b.b2bstrawman.testutil.TestJwtFactory;
import io.b2mash.b2b.b2bstrawman.testutil.TestMemberHelper;
import io.b2mash.b2b.b2bstrawman.verticals.legal.courtcalendar.PrescriptionTrackerRepository;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Founder ruling 2026-11-29: a close WITH OVERRIDE cancels the matter's open court dates (exactly
 * the set {@code NO_OPEN_COURT_DATES} counts: SCHEDULED or POSTPONED, dated today or later) with
 * the reason "Matter closed", and stops its running prescription trackers (exactly the set {@code
 * NO_OPEN_PRESCRIPTIONS} counts: RUNNING or WARNED) as STOPPED — or EXPIRED when the last day to
 * serve has already passed, as the daily job would. All of it commits or rolls back with the close.
 * Past-dated and finished entries are untouched; a normal close is unaffected; a reopen restores
 * nothing, and a STOPPED tracker cannot be edited or interrupted.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@RecordApplicationEvents
class OverrideCloseAutoResolveIntegrationTest {
  private static final String ORG_ID = "org_override_close_auto_resolve";
  private static final String OWNER = "user_override_close_owner";
  private static final String JUSTIFICATION =
      "Partner approved closing with the hearings and trackers still open.";

  @Autowired private MockMvc mockMvc;
  @Autowired private TenantProvisioningService provisioningService;
  @Autowired private OrgSettingsRepository orgSettingsRepository;
  @Autowired private OrgSettingsService orgSettingsService;
  @Autowired private CustomerRepository customerRepository;
  @Autowired private CustomerProjectRepository customerProjectRepository;
  @Autowired private ProjectRepository projectRepository;
  @Autowired private PrescriptionTrackerRepository prescriptionTrackerRepository;
  @Autowired private MatterClosureLogRepository closureLogRepository;
  @Autowired private InvoiceRepository invoiceRepository;
  @Autowired private InvoiceLineRepository invoiceLineRepository;
  @Autowired private PortalDeadlineViewRepository deadlineRepo;
  @Autowired private AuditService auditService;
  @Autowired private TransactionTemplate transactionTemplate;
  @Autowired private ApplicationEvents events;

  private String tenantSchema;
  private UUID memberId;
  private UUID customerId;

  @BeforeAll
  void setup() throws Exception {
    tenantSchema =
        provisioningService
            .provisionTenant(ORG_ID, "Override Close Auto Resolve Firm", "legal-za")
            .schemaName();
    memberId =
        UUID.fromString(
            TestMemberHelper.syncMember(
                mockMvc,
                ORG_ID,
                OWNER,
                "override_close@test.com",
                "Override Close Owner",
                "owner"));
    inTenant(
        () ->
            transactionTemplate.executeWithoutResult(
                tx -> {
                  var settings = orgSettingsService.getOrCreateForCurrentTenant();
                  settings.setEnabledModules(List.of("court_calendar", "matter_closure"));
                  orgSettingsRepository.save(settings);
                  customerId =
                      customerRepository
                          .saveAndFlush(
                              createActiveCustomer(
                                  "Auto Resolve Client", "auto_resolve_client@test.com", memberId))
                          .getId();
                }));
  }

  /** One matter with every court-date and tracker state the close must cancel, stop or leave. */
  private record Fixture(
      UUID matterId,
      String futureScheduled,
      String postponedOriginal,
      String postponedReplacement,
      String pastScheduled,
      String heard,
      String runningTracker,
      String warnedTracker,
      String interruptedTracker) {}

  private Fixture fixture(String name) throws Exception {
    UUID matterId = createMatter(name);
    String futureScheduled = createCourtDate(matterId, today().plusDays(30));
    String postponedOriginal = createCourtDate(matterId, today().plusDays(10));
    String postponedReplacement = postpone(postponedOriginal, today().plusDays(60));
    String pastScheduled = createCourtDate(matterId, today().minusDays(5));
    String heard = createCourtDate(matterId, today().plusDays(40));
    post200("/api/court-dates/" + heard + "/outcome", "{\"outcome\":\"Judgment granted\"}");
    String running = createTracker(matterId);
    String warned = createTracker(matterId);
    inTenant(
        () ->
            transactionTemplate.executeWithoutResult(
                tx -> {
                  var t = prescriptionTrackerRepository.findById(UUID.fromString(warned)).get();
                  t.setStatus("WARNED");
                  prescriptionTrackerRepository.save(t);
                }));
    String interrupted = createTracker(matterId);
    post200(
        "/api/prescription-trackers/" + interrupted + "/interrupt",
        "{\"interruptionDate\":\"%s\",\"interruptionReason\":\"Summons served\"}"
            .formatted(today()));
    return new Fixture(
        matterId,
        futureScheduled,
        postponedOriginal,
        postponedReplacement,
        pastScheduled,
        heard,
        running,
        warned,
        interrupted);
  }

  // ── override close: cancel + stop, all in the close ──

  @Test
  @SuppressWarnings("unchecked")
  void overrideClose_cancelsOpenCourtDates_stopsRunningTrackers_audits_andRecordsIt()
      throws Exception {
    var f = fixture("Override v. Auto Resolve");
    assertThat(portalCourtRow(f.futureScheduled())).isEqualTo("UPCOMING");

    String closureLogId = close(f.matterId(), true);

    // Exactly the open set the gate counts is cancelled, with the reason "Matter closed".
    for (String id :
        List.of(f.futureScheduled(), f.postponedOriginal(), f.postponedReplacement())) {
      expectCourtDate(id, "CANCELLED", "Matter closed");
    }
    // Past-dated open and already-heard ones are untouched.
    expectCourtDate(f.pastScheduled(), "SCHEDULED", null);
    expectCourtDate(f.heard(), "HEARD", "Judgment granted");

    // Running and warned trackers are STOPPED; an interrupted one is untouched.
    expectTracker(f.runningTracker(), "STOPPED");
    expectTracker(f.warnedTracker(), "STOPPED");
    expectTracker(f.interruptedTracker(), "INTERRUPTED");

    // The matter is CLOSED.
    mockMvc
        .perform(get("/api/matters/" + f.matterId()).with(owner()))
        .andExpect(jsonPath("$.status").value("CLOSED"));

    // Portal: the cancelled hearings stay as Cancelled; the stopped trackers' rows are gone.
    assertThat(portalCourtRow(f.futureScheduled())).isEqualTo("CANCELLED");
    assertThat(portalCourtRow(f.postponedReplacement())).isEqualTo("CANCELLED");
    // A postponed original left the portal at the postpone and does not come back as Cancelled.
    assertThat(
            deadlineRepo.findByCustomerIdAndSourceEntityAndId(
                customerId, "COURT_DATE", UUID.fromString(f.postponedOriginal())))
        .isEmpty();
    assertThat(portalTrackerRowExists(f.runningTracker())).isFalse();
    assertThat(portalTrackerRowExists(f.warnedTracker())).isFalse();

    // One audit row per auto-resolved entry, linked to the closure.
    for (String id :
        List.of(f.futureScheduled(), f.postponedOriginal(), f.postponedReplacement())) {
      assertThat(auditDetails("court_date", id, "court_date.cancelled"))
          .containsEntry("reason", "Matter closed")
          .containsEntry("closure_log_id", closureLogId)
          .containsEntry("project_id", f.matterId().toString());
    }
    for (String id : List.of(f.runningTracker(), f.warnedTracker())) {
      assertThat(auditDetails("prescription_tracker", id, "prescription_tracker.stopped"))
          .containsEntry("reason", "Matter closed")
          .containsEntry("closure_log_id", closureLogId)
          .containsEntry("project_id", f.matterId().toString());
    }
    assertThat(auditCount("court_date", f.pastScheduled(), "court_date.cancelled")).isZero();

    // The closure log's gate report records what was auto-resolved.
    Map<String, Object> autoResolved = autoResolved(closureLogId);
    assertThat(autoResolved).containsEntry("reason", "Matter closed");
    assertThat((List<Object>) autoResolved.get("courtDatesCancelled"))
        .containsExactlyInAnyOrder(
            f.futureScheduled(), f.postponedOriginal(), f.postponedReplacement());
    assertThat((List<Object>) autoResolved.get("prescriptionTrackersStopped"))
        .containsExactlyInAnyOrder(f.runningTracker(), f.warnedTracker());
  }

  // ── a tracker past its last day to serve is EXPIRED, not STOPPED (founder ruling 2026-11-29) ──

  @Test
  @SuppressWarnings("unchecked")
  void overrideClose_expiresAPrescribedTracker_stopsAnInDateOne() throws Exception {
    UUID matterId = createMatter("Prescribed v. Auto Resolve");
    String prescribed = createTracker(matterId);
    String inDate = createTracker(matterId);
    // Stored RUNNING with yesterday as its last day to serve: it has prescribed, but the daily job
    // has not swept it to EXPIRED yet.
    inTenant(
        () ->
            transactionTemplate.executeWithoutResult(
                tx -> {
                  var t = prescriptionTrackerRepository.findById(UUID.fromString(prescribed)).get();
                  t.setPrescriptionDate(today().minusDays(1));
                  prescriptionTrackerRepository.save(t);
                }));

    // The gate still counts both (stored status, unchanged); its detail says how many prescribed,
    // so the dialog can say so.
    String report =
        mockMvc
            .perform(get("/api/matters/" + matterId + "/closure/evaluate").with(owner()))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();
    String gate = "$.gates[?(@.code=='NO_OPEN_PRESCRIPTIONS')]";
    assertThat((List<Object>) JsonPath.read(report, gate + ".passed")).containsExactly(false);
    assertThat((List<Object>) JsonPath.read(report, gate + ".detail.count")).containsExactly(2);
    assertThat((List<Object>) JsonPath.read(report, gate + ".detail.expiredCount"))
        .containsExactly(1);

    String closureLogId = close(matterId, true);

    // The prescribed one is EXPIRED, as the daily job would set it; the in-date one STOPPED.
    expectTracker(prescribed, "EXPIRED");
    expectTracker(inDate, "STOPPED");
    assertThat(
            inTenantReturning(
                () ->
                    prescriptionTrackerRepository
                        .findById(UUID.fromString(prescribed))
                        .orElseThrow()
                        .getStatus()))
        .isEqualTo("EXPIRED");

    // Audit: one row each, in its own group.
    assertThat(auditDetails("prescription_tracker", prescribed, "prescription_tracker.expired"))
        .containsEntry("reason", "Prescribed before matter closed")
        .containsEntry("closure_log_id", closureLogId)
        .containsEntry("project_id", matterId.toString());
    assertThat(auditCount("prescription_tracker", prescribed, "prescription_tracker.stopped"))
        .isZero();
    assertThat(auditDetails("prescription_tracker", inDate, "prescription_tracker.stopped"))
        .containsEntry("reason", "Matter closed")
        .containsEntry("closure_log_id", closureLogId);
    assertThat(auditCount("prescription_tracker", inDate, "prescription_tracker.expired")).isZero();

    // Gate report: the two groups separately.
    Map<String, Object> autoResolved = autoResolved(closureLogId);
    assertThat((List<Object>) autoResolved.get("prescriptionTrackersStopped"))
        .containsExactly(inDate);
    assertThat((List<Object>) autoResolved.get("prescriptionTrackersExpired"))
        .containsExactly(prescribed);

    // Portal: the expiry publishes nothing, exactly as the daily job's (its row stays, derived
    // OVERDUE at read time); the stop clears the in-date one's row.
    assertThat(portalTrackerRowExists(prescribed)).isTrue();
    assertThat(portalTrackerRowExists(inDate)).isFalse();

    post200(
        "/api/matters/" + matterId + "/closure/reopen",
        "{\"notes\":\"Client instructed us again on the matter.\"}");

    // After the reopen the EXPIRED tracker can still record service on or before its last day…
    post200(
        "/api/prescription-trackers/" + prescribed + "/interrupt",
        "{\"interruptionDate\":\"%s\",\"interruptionReason\":\"Summons served\"}"
            .formatted(today().minusDays(1)));
    expectTracker(prescribed, "INTERRUPTED");
    // …while the STOPPED one is refused.
    mockMvc
        .perform(
            post("/api/prescription-trackers/" + inDate + "/interrupt")
                .with(owner())
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    "{\"interruptionDate\":\"%s\",\"interruptionReason\":\"Summons served\"}"
                        .formatted(today())))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.title").value("Prescription tracker is stopped"));
    expectTracker(inDate, "STOPPED");
  }

  // ── reopen restores nothing; a STOPPED tracker is dead for good ──

  @Test
  void reopen_doesNotRestore_andAStoppedTrackerCannotBeEditedOrInterrupted() throws Exception {
    var f = fixture("Reopen v. Auto Resolve");
    close(f.matterId(), true);
    // While the matter is closed the closed-matter guard (#1912) refuses the write first.
    mockMvc
        .perform(
            post("/api/prescription-trackers/" + f.runningTracker() + "/interrupt")
                .with(owner())
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    "{\"interruptionDate\":\"%s\",\"interruptionReason\":\"Summons served\"}"
                        .formatted(today())))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.title").value("Matter is closed"));
    post200(
        "/api/matters/" + f.matterId() + "/closure/reopen",
        "{\"notes\":\"Client instructed us again on the matter.\"}");

    expectCourtDate(f.futureScheduled(), "CANCELLED", "Matter closed");
    expectCourtDate(f.postponedReplacement(), "CANCELLED", "Matter closed");
    expectTracker(f.runningTracker(), "STOPPED");

    String refusal =
        "This tracker was stopped when the matter closed. Add a new tracker if one is needed.";
    mockMvc
        .perform(
            put("/api/prescription-trackers/" + f.runningTracker())
                .with(owner())
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    "{\"causeOfActionDate\":\"%s\",\"prescriptionType\":\"DEBT_6Y\"}"
                        .formatted(today().minusYears(1))))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.status").value(400))
        .andExpect(jsonPath("$.detail").value(refusal));
    mockMvc
        .perform(
            post("/api/prescription-trackers/" + f.runningTracker() + "/interrupt")
                .with(owner())
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    "{\"interruptionDate\":\"%s\",\"interruptionReason\":\"Summons served\"}"
                        .formatted(today())))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.status").value(400))
        .andExpect(jsonPath("$.detail").value(refusal));
    expectTracker(f.runningTracker(), "STOPPED");
  }

  // ── a failed close rolls everything back ──

  @Test
  void overrideClose_thatFails_rollsBackTheCancelsAndStops() throws Exception {
    var f = fixture("Rollback v. Auto Resolve");
    // An archived matter cannot be closed: the close fails after the gates and override ran.
    mockMvc
        .perform(patch("/api/matters/" + f.matterId() + "/archive").with(owner()))
        .andExpect(status().isOk());

    mockMvc
        .perform(closeRequest(f.matterId(), true).with(owner()))
        .andExpect(status().isBadRequest());

    // The auto-resolve did run inside the failed close (its events were published in the
    // transaction), and none of it survived the rollback.
    assertThat(events.stream(CourtDateCancelledEvent.class))
        .anyMatch(e -> e.entityId().toString().equals(f.futureScheduled()));
    assertThat(events.stream(PrescriptionDeadlineClearedEvent.class))
        .anyMatch(e -> e.entityId().toString().equals(f.runningTracker()));

    mockMvc
        .perform(get("/api/matters/" + f.matterId()).with(owner()))
        .andExpect(jsonPath("$.status").value("ARCHIVED"));
    expectCourtDate(f.futureScheduled(), "SCHEDULED", null);
    expectCourtDate(f.postponedReplacement(), "SCHEDULED", null);
    expectTracker(f.runningTracker(), "RUNNING");
    expectTracker(f.warnedTracker(), "WARNED");
    assertThat(auditCount("court_date", f.futureScheduled(), "court_date.cancelled")).isZero();
    assertThat(
            auditCount("prescription_tracker", f.runningTracker(), "prescription_tracker.stopped"))
        .isZero();
    assertThat(portalCourtRow(f.futureScheduled())).isEqualTo("UPCOMING");
    assertThat(portalTrackerRowExists(f.runningTracker())).isTrue();
  }

  // ── a normal close is unaffected ──

  @Test
  void normalClose_leavesPastAndFinishedEntriesAlone_andRecordsNoAutoResolve() throws Exception {
    UUID matterId = createMatter("Normal v. Auto Resolve");
    seedSentFeeNote(matterId);
    String pastScheduled = createCourtDate(matterId, today().minusDays(3));
    String interrupted = createTracker(matterId);
    post200(
        "/api/prescription-trackers/" + interrupted + "/interrupt",
        "{\"interruptionDate\":\"%s\",\"interruptionReason\":\"Summons served\"}"
            .formatted(today()));

    String closureLogId = close(matterId, false);

    expectCourtDate(pastScheduled, "SCHEDULED", null);
    expectTracker(interrupted, "INTERRUPTED");
    assertThat(autoResolved(closureLogId)).isNull();
    assertThat(auditCount("court_date", pastScheduled, "court_date.cancelled")).isZero();
  }

  // ── helpers ──

  private String close(UUID matterId, boolean override) throws Exception {
    var result =
        mockMvc
            .perform(closeRequest(matterId, override).with(owner()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("CLOSED"))
            .andReturn();
    return JsonPath.read(result.getResponse().getContentAsString(), "$.closureLogId");
  }

  private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder closeRequest(
      UUID matterId, boolean override) {
    String overrideJson =
        override
            ? "\"override\":true,\"overrideJustification\":\"%s\"".formatted(JUSTIFICATION)
            : "\"override\":false";
    return post("/api/matters/" + matterId + "/closure/close")
        .contentType(MediaType.APPLICATION_JSON)
        .content(
            "{\"reason\":\"CONCLUDED\",\"generateClosureLetter\":false,%s}"
                .formatted(overrideJson));
  }

  private UUID createMatter(String name) {
    UUID[] id = new UUID[1];
    inTenant(
        () ->
            transactionTemplate.executeWithoutResult(
                tx -> {
                  var project = new Project(name, "Override close auto-resolve", memberId);
                  project.setCustomerId(customerId);
                  id[0] = projectRepository.saveAndFlush(project).getId();
                  customerProjectRepository.save(new CustomerProject(customerId, id[0], memberId));
                }));
    return id[0];
  }

  /** A SENT fee note with a line on the matter, so FINAL_BILL_ISSUED passes. */
  private void seedSentFeeNote(UUID matterId) {
    inTenant(
        () ->
            transactionTemplate.executeWithoutResult(
                tx -> {
                  var sent =
                      invoiceRepository.saveAndFlush(
                          new Invoice(
                              customerId,
                              "ZAR",
                              "Auto Resolve Client",
                              null,
                              null,
                              "Override Close Auto Resolve Firm",
                              memberId));
                  invoiceLineRepository.save(
                      new InvoiceLine(
                          sent.getId(),
                          matterId,
                          null,
                          "Final account",
                          BigDecimal.ONE,
                          new BigDecimal("100.00"),
                          0));
                  sent.recalculateTotals(new BigDecimal("100.00"), false, BigDecimal.ZERO, false);
                  sent.approve(
                      "INV-AUTO-" + matterId.toString().substring(0, 8),
                      memberId,
                      30,
                      LocalDate.now(KaziTime.ZONE));
                  sent.markSent();
                  invoiceRepository.saveAndFlush(sent);
                }));
  }

  private String createCourtDate(UUID matterId, LocalDate date) throws Exception {
    var result =
        mockMvc
            .perform(
                post("/api/court-dates")
                    .with(owner())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        """
                        {"matterId":"%s","dateType":"HEARING","scheduledDate":"%s",
                         "courtName":"Auto Resolve Court"}
                        """
                            .formatted(matterId, date)))
            .andExpect(status().isCreated())
            .andReturn();
    return JsonPath.read(result.getResponse().getContentAsString(), "$.id");
  }

  /** Postpones a court date; returns the id of its SCHEDULED replacement. */
  private String postpone(String id, LocalDate newDate) throws Exception {
    String body =
        post200(
            "/api/court-dates/" + id + "/postpone",
            "{\"newDate\":\"%s\",\"reason\":\"Judge unavailable\"}".formatted(newDate));
    return JsonPath.read(body, "$.id");
  }

  private String createTracker(UUID matterId) throws Exception {
    var result =
        mockMvc
            .perform(
                post("/api/prescription-trackers")
                    .with(owner())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        "{\"matterId\":\"%s\",\"causeOfActionDate\":\"%s\",\"prescriptionType\":\"GENERAL_3Y\"}"
                            .formatted(matterId, today().minusYears(1))))
            .andExpect(status().isCreated())
            .andReturn();
    return JsonPath.read(result.getResponse().getContentAsString(), "$.id");
  }

  private String post200(String url, String json) throws Exception {
    return mockMvc
        .perform(post(url).with(owner()).contentType(MediaType.APPLICATION_JSON).content(json))
        .andExpect(status().isOk())
        .andReturn()
        .getResponse()
        .getContentAsString();
  }

  private void expectCourtDate(String id, String status, String outcome) throws Exception {
    var result =
        mockMvc
            .perform(get("/api/court-dates/" + id).with(owner()))
            .andExpect(jsonPath("$.status").value(status));
    if (outcome == null) {
      result.andExpect(jsonPath("$.outcome").doesNotExist());
    } else {
      result.andExpect(jsonPath("$.outcome").value(outcome));
    }
  }

  private void expectTracker(String id, String status) throws Exception {
    mockMvc
        .perform(get("/api/prescription-trackers/" + id).with(owner()))
        .andExpect(jsonPath("$.status").value(status));
  }

  private String portalCourtRow(String id) {
    return deadlineRepo
        .findByCustomerIdAndSourceEntityAndId(customerId, "COURT_DATE", UUID.fromString(id))
        .orElseThrow()
        .status();
  }

  private boolean portalTrackerRowExists(String id) {
    return deadlineRepo
        .findByCustomerIdAndSourceEntityAndId(
            customerId, "PRESCRIPTION_TRACKER", UUID.fromString(id))
        .isPresent();
  }

  private List<AuditEvent> audits(String entityType, String id, String eventType) {
    return inTenantReturning(
        () ->
            transactionTemplate.execute(
                tx ->
                    auditService
                        .findEvents(
                            new AuditEventFilter(
                                entityType, UUID.fromString(id), null, eventType, null, null, null),
                            PageRequest.of(0, 10))
                        .getContent()));
  }

  private Map<String, Object> auditDetails(String entityType, String id, String eventType) {
    var events = audits(entityType, id, eventType);
    assertThat(events).as(eventType + " for " + id).hasSize(1);
    return events.get(0).getDetails();
  }

  private int auditCount(String entityType, String id, String eventType) {
    return audits(entityType, id, eventType).size();
  }

  @SuppressWarnings("unchecked")
  private Map<String, Object> autoResolved(String closureLogId) {
    return inTenantReturning(
        () ->
            transactionTemplate.execute(
                tx ->
                    (Map<String, Object>)
                        closureLogRepository
                            .findById(UUID.fromString(closureLogId))
                            .orElseThrow()
                            .getGateReport()
                            .get("autoResolved")));
  }

  private static LocalDate today() {
    return LocalDate.now(KaziTime.ZONE);
  }

  private RequestPostProcessor owner() {
    return TestJwtFactory.ownerJwt(ORG_ID, OWNER);
  }

  private void inTenant(Runnable action) {
    ScopedValue.where(RequestScopes.TENANT_ID, tenantSchema).run(action);
  }

  private <T> T inTenantReturning(Supplier<T> action) {
    return ScopedValue.where(RequestScopes.TENANT_ID, tenantSchema).call(action::get);
  }
}
