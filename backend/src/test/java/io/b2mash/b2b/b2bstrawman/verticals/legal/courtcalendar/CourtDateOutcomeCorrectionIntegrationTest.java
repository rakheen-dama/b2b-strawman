package io.b2mash.b2b.b2bstrawman.verticals.legal.courtcalendar;

import static io.b2mash.b2b.b2bstrawman.testutil.TestCustomerFactory.createActiveCustomer;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import io.b2mash.b2b.b2bstrawman.TestcontainersConfiguration;
import io.b2mash.b2b.b2bstrawman.audit.AuditEvent;
import io.b2mash.b2b.b2bstrawman.audit.AuditEventRepository;
import io.b2mash.b2b.b2bstrawman.customer.CustomerRepository;
import io.b2mash.b2b.b2bstrawman.multitenancy.RequestScopes;
import io.b2mash.b2b.b2bstrawman.project.Project;
import io.b2mash.b2b.b2bstrawman.project.ProjectRepository;
import io.b2mash.b2b.b2bstrawman.provisioning.TenantProvisioningService;
import io.b2mash.b2b.b2bstrawman.settings.OrgSettingsRepository;
import io.b2mash.b2b.b2bstrawman.settings.OrgSettingsService;
import io.b2mash.b2b.b2bstrawman.testutil.TestJwtFactory;
import io.b2mash.b2b.b2bstrawman.testutil.TestMemberHelper;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.Pageable;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * D-132 (founder, 2026-11-28): the firm can correct a recorded court-date outcome. Two operations
 * on a HEARD court date, both MANAGE_LEGAL like recording the outcome:
 *
 * <ul>
 *   <li><b>Edit outcome</b> ({@code PUT /api/court-dates/{id}/outcome}) — the status stays HEARD;
 *       the audit keeps the old and the new text.
 *   <li><b>Reopen</b> ({@code POST /api/court-dates/{id}/reopen}) — back to the status the court
 *       date had when the outcome was recorded (SCHEDULED, or POSTPONED for a postponed original
 *       whose replacement exists), the outcome put back to the one it replaced (a postponed
 *       original's "Postponed: reason", D-135(c); otherwise none — the audit keeps the removed
 *       one), and the normal actions available again. A HEARD row whose prior status is unknown is
 *       refused, never guessed.
 * </ul>
 *
 * Driven over HTTP so the endpoints, the capability gate and the ProblemDetail shape are covered.
 * The portal side is pinned in {@code DeadlinePortalSyncIntegrationTest}.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class CourtDateOutcomeCorrectionIntegrationTest {
  private static final String ORG_ID = "org_court_outcome_correct_d132";
  private static final String OWNER = "user_court_d132_owner";
  private static final String MEMBER = "user_court_d132_member";
  private static final String WRONG = "Judgment for the plaintiff, costs reserved";
  private static final String RIGHT = "Judgment for the defendant with costs";

  @Autowired private MockMvc mockMvc;
  @Autowired private TenantProvisioningService provisioningService;
  @Autowired private OrgSettingsRepository orgSettingsRepository;
  @Autowired private OrgSettingsService orgSettingsService;
  @Autowired private CustomerRepository customerRepository;
  @Autowired private ProjectRepository projectRepository;
  @Autowired private AuditEventRepository auditEventRepository;
  @Autowired private TransactionTemplate transactionTemplate;

  @Autowired
  @Qualifier("migrationDataSource")
  private DataSource migrationDataSource;

  private String tenantSchema;
  private UUID memberId;
  private UUID projectId;

  @BeforeAll
  void setup() throws Exception {
    tenantSchema =
        provisioningService.provisionTenant(ORG_ID, "Court Outcome D-132 Org", null).schemaName();
    memberId =
        UUID.fromString(
            TestMemberHelper.syncMember(
                mockMvc, ORG_ID, OWNER, "court_d132@test.com", "Court D132 Owner", "owner"));
    TestMemberHelper.syncMember(
        mockMvc, ORG_ID, MEMBER, "court_d132_member@test.com", "Court D132 Member", "member");

    inTenant(
        () ->
            transactionTemplate.executeWithoutResult(
                tx -> {
                  var settings = orgSettingsService.getOrCreateForCurrentTenant();
                  settings.setEnabledModules(List.of("court_calendar"));
                  orgSettingsRepository.save(settings);
                  var customer =
                      customerRepository.saveAndFlush(
                          createActiveCustomer("D132 Client", "d132_client@test.com", memberId));
                  var project = new Project("D132 v. Outcome", "Outcome correction", memberId);
                  project.setCustomerId(customer.getId());
                  projectId = projectRepository.saveAndFlush(project).getId();
                }));
  }

  // ── Edit outcome ──

  @Test
  void editOutcome_changesTheOutcome_keepsHeard_andAuditsOldAndNew() throws Exception {
    String id = createCourtDate("2026-12-03");
    recordOutcome(id, WRONG);

    mockMvc
        .perform(
            put("/api/court-dates/" + id + "/outcome")
                .with(owner())
                .contentType(MediaType.APPLICATION_JSON)
                .content(outcomeJson(RIGHT)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("HEARD"))
        .andExpect(jsonPath("$.outcome").value(RIGHT));

    mockMvc
        .perform(get("/api/court-dates/" + id).with(owner()))
        .andExpect(jsonPath("$.status").value("HEARD"))
        .andExpect(jsonPath("$.outcome").value(RIGHT));

    AuditEvent event = singleAudit(id, "court_date.outcome_updated");
    assertThat(event.getEntityType()).isEqualTo("court_date");
    assertThat(event.getActorId()).isEqualTo(memberId);
    assertThat(event.getDetails())
        .containsEntry("outcome", Map.of("from", WRONG, "to", RIGHT))
        .containsEntry("project_id", projectId.toString());
  }

  @Test
  void editOutcome_withTheSameText_changesNothingAndWritesNoAudit() throws Exception {
    String id = createCourtDate("2026-12-04");
    recordOutcome(id, WRONG);

    mockMvc
        .perform(
            put("/api/court-dates/" + id + "/outcome")
                .with(owner())
                .contentType(MediaType.APPLICATION_JSON)
                .content(outcomeJson(WRONG)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.outcome").value(WRONG));

    assertThat(audits(id, "court_date.outcome_updated")).isEmpty();
  }

  @Test
  void editOutcome_isRefusedUnlessTheCourtDateIsHeard() throws Exception {
    String scheduled = createCourtDate("2026-12-05");
    String cancelled = createCourtDate("2026-12-06");
    cancel(cancelled);

    for (String id : List.of(scheduled, cancelled)) {
      mockMvc
          .perform(
              put("/api/court-dates/" + id + "/outcome")
                  .with(owner())
                  .contentType(MediaType.APPLICATION_JSON)
                  .content(outcomeJson(RIGHT)))
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.title").value("Court date has no recorded outcome"));
    }
    mockMvc
        .perform(get("/api/court-dates/" + scheduled).with(owner()))
        .andExpect(jsonPath("$.status").value("SCHEDULED"))
        .andExpect(jsonPath("$.outcome").doesNotExist());
  }

  @Test
  void editOutcome_withABlankOutcome_returns400() throws Exception {
    String id = createCourtDate("2026-12-07");
    recordOutcome(id, WRONG);

    mockMvc
        .perform(
            put("/api/court-dates/" + id + "/outcome")
                .with(owner())
                .contentType(MediaType.APPLICATION_JSON)
                .content(outcomeJson(" ")))
        .andExpect(status().isBadRequest());
    mockMvc
        .perform(get("/api/court-dates/" + id).with(owner()))
        .andExpect(jsonPath("$.outcome").value(WRONG));
  }

  // ── Reopen ──

  @Test
  void reopen_aScheduledHearing_returnsToScheduled_clearsTheOutcome_andTheActionsComeBack()
      throws Exception {
    String id = createCourtDate("2026-12-08");
    recordOutcome(id, WRONG);
    mockMvc
        .perform(get("/api/court-dates/" + id).with(owner()))
        .andExpect(jsonPath("$.statusBeforeOutcome").value("SCHEDULED"));

    mockMvc
        .perform(post("/api/court-dates/" + id + "/reopen").with(owner()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("SCHEDULED"))
        .andExpect(jsonPath("$.outcome").doesNotExist())
        .andExpect(jsonPath("$.statusBeforeOutcome").doesNotExist());

    AuditEvent event = singleAudit(id, "court_date.reopened");
    assertThat(event.getEntityType()).isEqualTo("court_date");
    assertThat(event.getActorId()).isEqualTo(memberId);
    assertThat(event.getDetails())
        .containsEntry("status", Map.of("from", "HEARD", "to", "SCHEDULED"))
        .containsEntry("outcome", Map.of("from", WRONG, "to", ""))
        .containsEntry("project_id", projectId.toString());

    // The normal actions are back: edit, record an outcome again, reopen again, then cancel.
    mockMvc
        .perform(
            put("/api/court-dates/" + id)
                .with(owner())
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {"dateType": "HEARING", "scheduledDate": "2026-12-09",
                     "courtName": "D132 Court Moved"}
                    """))
        .andExpect(status().isOk());
    recordOutcome(id, RIGHT);
    mockMvc
        .perform(post("/api/court-dates/" + id + "/reopen").with(owner()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("SCHEDULED"));
    cancel(id);
    mockMvc
        .perform(get("/api/court-dates/" + id).with(owner()))
        .andExpect(jsonPath("$.status").value("CANCELLED"));
  }

  @Test
  void reopen_aScheduledHearing_canBePostponedAgain() throws Exception {
    String id = createCourtDate("2026-12-10");
    recordOutcome(id, WRONG);
    mockMvc
        .perform(post("/api/court-dates/" + id + "/reopen").with(owner()))
        .andExpect(status().isOk());

    mockMvc
        .perform(
            post("/api/court-dates/" + id + "/postpone")
                .with(owner())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"newDate\": \"2027-01-20\", \"reason\": \"Roll full\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("SCHEDULED"))
        .andExpect(jsonPath("$.scheduledDate").value("2027-01-20"));
    mockMvc
        .perform(get("/api/court-dates/" + id).with(owner()))
        .andExpect(jsonPath("$.status").value("POSTPONED"));
  }

  @Test
  void reopen_aPostponedOriginal_returnsToPostponed() throws Exception {
    String originalId = createCourtDate("2026-12-11");
    String replacementId = postpone(originalId, "2027-01-25");
    recordOutcome(originalId, WRONG);
    mockMvc
        .perform(get("/api/court-dates/" + originalId).with(owner()))
        .andExpect(jsonPath("$.status").value("HEARD"))
        .andExpect(jsonPath("$.statusBeforeOutcome").value("POSTPONED"));

    // D-135(c): the postpone reason the outcome overwrote comes back with the POSTPONED status.
    mockMvc
        .perform(post("/api/court-dates/" + originalId + "/reopen").with(owner()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("POSTPONED"))
        .andExpect(jsonPath("$.scheduledDate").value("2026-12-11"))
        .andExpect(jsonPath("$.outcome").value("Postponed: Roll full"));

    assertThat(singleAudit(originalId, "court_date.reopened").getDetails())
        .containsEntry("status", Map.of("from", "HEARD", "to", "POSTPONED"))
        .containsEntry("outcome", Map.of("from", WRONG, "to", "Postponed: Roll full"));
    // The replacement is untouched.
    mockMvc
        .perform(get("/api/court-dates/" + replacementId).with(owner()))
        .andExpect(jsonPath("$.status").value("SCHEDULED"))
        .andExpect(jsonPath("$.scheduledDate").value("2027-01-25"));
    // POSTPONED actions again: no second postpone, outcome and cancel allowed.
    mockMvc
        .perform(
            post("/api/court-dates/" + originalId + "/postpone")
                .with(owner())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"newDate\": \"2027-02-01\"}"))
        .andExpect(status().isBadRequest());
    recordOutcome(originalId, RIGHT);
    mockMvc
        .perform(post("/api/court-dates/" + originalId + "/reopen").with(owner()))
        .andExpect(jsonPath("$.status").value("POSTPONED"))
        .andExpect(jsonPath("$.outcome").value("Postponed: Roll full"));
    cancel(originalId);
  }

  // ── D-135(c): reopening a postponed original restores its "Postponed: reason" text ──

  @Test
  void reopen_aPostponedOriginal_restoresThePostponeReasonTheOutcomeReplaced() throws Exception {
    String originalId = createCourtDate("2026-12-18");
    postpone(originalId, "2027-02-05", "Counsel unavailable");
    mockMvc
        .perform(get("/api/court-dates/" + originalId).with(owner()))
        .andExpect(jsonPath("$.status").value("POSTPONED"))
        .andExpect(jsonPath("$.outcome").value("Postponed: Counsel unavailable"));
    recordOutcome(originalId, WRONG);
    mockMvc
        .perform(get("/api/court-dates/" + originalId).with(owner()))
        .andExpect(jsonPath("$.outcome").value(WRONG));

    mockMvc
        .perform(post("/api/court-dates/" + originalId + "/reopen").with(owner()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("POSTPONED"))
        .andExpect(jsonPath("$.outcome").value("Postponed: Counsel unavailable"))
        .andExpect(jsonPath("$.statusBeforeOutcome").doesNotExist());
    mockMvc
        .perform(get("/api/court-dates/" + originalId).with(owner()))
        .andExpect(jsonPath("$.status").value("POSTPONED"))
        .andExpect(jsonPath("$.outcome").value("Postponed: Counsel unavailable"));

    // A second outcome + reopen restores it again (the reopen leaves the row as the postpone did).
    recordOutcome(originalId, RIGHT);
    mockMvc
        .perform(post("/api/court-dates/" + originalId + "/reopen").with(owner()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.outcome").value("Postponed: Counsel unavailable"));
  }

  /** Editing the recorded outcome corrects the outcome only, never what a reopen restores. */
  @Test
  void reopen_afterAnOutcomeEdit_stillRestoresThePostponeReason() throws Exception {
    String originalId = createCourtDate("2026-12-19");
    postpone(originalId, "2027-02-06", "Counsel unavailable");
    recordOutcome(originalId, WRONG);
    mockMvc
        .perform(
            put("/api/court-dates/" + originalId + "/outcome")
                .with(owner())
                .contentType(MediaType.APPLICATION_JSON)
                .content(outcomeJson(RIGHT)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.outcome").value(RIGHT));

    mockMvc
        .perform(post("/api/court-dates/" + originalId + "/reopen").with(owner()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("POSTPONED"))
        .andExpect(jsonPath("$.outcome").value("Postponed: Counsel unavailable"));
    assertThat(singleAudit(originalId, "court_date.reopened").getDetails())
        .containsEntry("outcome", Map.of("from", RIGHT, "to", "Postponed: Counsel unavailable"));
  }

  /** A postpone without a reason wrote no outcome, so there is nothing to restore. */
  @Test
  void reopen_aPostponedOriginalWithoutAReason_comesBackWithoutAnOutcome() throws Exception {
    String originalId = createCourtDate("2026-12-20");
    postpone(originalId, "2027-02-07", null);
    recordOutcome(originalId, WRONG);

    mockMvc
        .perform(post("/api/court-dates/" + originalId + "/reopen").with(owner()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("POSTPONED"))
        .andExpect(jsonPath("$.outcome").doesNotExist());
  }

  /** Regression: a SCHEDULED hearing had no outcome before its outcome, so the reopen clears it. */
  @Test
  void reopen_aScheduledHearing_stillClearsTheOutcome() throws Exception {
    String id = createCourtDate("2026-12-21");
    recordOutcome(id, WRONG);
    mockMvc
        .perform(
            put("/api/court-dates/" + id + "/outcome")
                .with(owner())
                .contentType(MediaType.APPLICATION_JSON)
                .content(outcomeJson(RIGHT)))
        .andExpect(status().isOk());

    mockMvc
        .perform(post("/api/court-dates/" + id + "/reopen").with(owner()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("SCHEDULED"))
        .andExpect(jsonPath("$.outcome").doesNotExist());
    assertThat(singleAudit(id, "court_date.reopened").getDetails())
        .containsEntry("outcome", Map.of("from", RIGHT, "to", ""));
  }

  @Test
  void reopen_isRefusedUnlessTheCourtDateIsHeard() throws Exception {
    String scheduled = createCourtDate("2026-12-12");
    String postponed = createCourtDate("2026-12-13");
    postpone(postponed, "2027-01-30");
    String cancelled = createCourtDate("2026-12-14");
    cancel(cancelled);

    for (var entry :
        Map.of(scheduled, "SCHEDULED", postponed, "POSTPONED", cancelled, "CANCELLED").entrySet()) {
      mockMvc
          .perform(post("/api/court-dates/" + entry.getKey() + "/reopen").with(owner()))
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.title").value("Court date has no recorded outcome"));
      mockMvc
          .perform(get("/api/court-dates/" + entry.getKey()).with(owner()))
          .andExpect(jsonPath("$.status").value(entry.getValue()));
    }
  }

  /**
   * An outcome recorded before D-132 whose prior status the audit trail cannot prove (V38 left it
   * NULL) is never reopened to a guessed status; the outcome can still be edited.
   */
  @Test
  void reopen_withAnUnknownPriorStatus_isRefused_butTheOutcomeCanStillBeEdited() throws Exception {
    String id = createCourtDate("2026-12-15");
    recordOutcome(id, WRONG);
    clearStatusBeforeOutcome(UUID.fromString(id));

    mockMvc
        .perform(post("/api/court-dates/" + id + "/reopen").with(owner()))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.title").value("Cannot reopen this court date"));
    mockMvc
        .perform(get("/api/court-dates/" + id).with(owner()))
        .andExpect(jsonPath("$.status").value("HEARD"))
        .andExpect(jsonPath("$.outcome").value(WRONG));
    assertThat(audits(id, "court_date.reopened")).isEmpty();

    mockMvc
        .perform(
            put("/api/court-dates/" + id + "/outcome")
                .with(owner())
                .contentType(MediaType.APPLICATION_JSON)
                .content(outcomeJson(RIGHT)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.outcome").value(RIGHT));
  }

  // ── Permissions: the same capability as recording an outcome (MANAGE_LEGAL) ──

  @Test
  void aMemberWithoutManageLegal_cannotEditOrReopenAnOutcome() throws Exception {
    String id = createCourtDate("2026-12-16");
    recordOutcome(id, WRONG);
    RequestPostProcessor member = TestJwtFactory.memberJwt(ORG_ID, MEMBER);

    mockMvc
        .perform(
            post("/api/court-dates/" + createCourtDate("2026-12-17") + "/outcome")
                .with(member)
                .contentType(MediaType.APPLICATION_JSON)
                .content(outcomeJson(WRONG)))
        .andExpect(status().isForbidden());
    mockMvc
        .perform(
            put("/api/court-dates/" + id + "/outcome")
                .with(member)
                .contentType(MediaType.APPLICATION_JSON)
                .content(outcomeJson(RIGHT)))
        .andExpect(status().isForbidden());
    mockMvc
        .perform(post("/api/court-dates/" + id + "/reopen").with(member))
        .andExpect(status().isForbidden());

    mockMvc
        .perform(get("/api/court-dates/" + id).with(owner()))
        .andExpect(jsonPath("$.status").value("HEARD"))
        .andExpect(jsonPath("$.outcome").value(WRONG));
  }

  // ── helpers ──

  private RequestPostProcessor owner() {
    return TestJwtFactory.ownerJwt(ORG_ID, OWNER);
  }

  private static String outcomeJson(String outcome) {
    return "{\"outcome\": \"%s\"}".formatted(outcome);
  }

  private String createCourtDate(String date) throws Exception {
    var result =
        mockMvc
            .perform(
                post("/api/court-dates")
                    .with(owner())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        """
                        {"matterId": "%s", "dateType": "HEARING", "scheduledDate": "%s",
                         "courtName": "D132 Court", "judgeMagistrate": "Judge D132"}
                        """
                            .formatted(projectId, date)))
            .andExpect(status().isCreated())
            .andReturn();
    return JsonPath.read(result.getResponse().getContentAsString(), "$.id");
  }

  private void recordOutcome(String id, String outcome) throws Exception {
    mockMvc
        .perform(
            post("/api/court-dates/" + id + "/outcome")
                .with(owner())
                .contentType(MediaType.APPLICATION_JSON)
                .content(outcomeJson(outcome)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("HEARD"));
  }

  private void cancel(String id) throws Exception {
    mockMvc
        .perform(
            post("/api/court-dates/" + id + "/cancel")
                .with(owner())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\": \"Settled\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("CANCELLED"));
  }

  private String postpone(String id, String newDate) throws Exception {
    return postpone(id, newDate, "Roll full");
  }

  private String postpone(String id, String newDate, String reason) throws Exception {
    String body =
        reason == null
            ? "{\"newDate\": \"%s\"}".formatted(newDate)
            : "{\"newDate\": \"%s\", \"reason\": \"%s\"}".formatted(newDate, reason);
    var result =
        mockMvc
            .perform(
                post("/api/court-dates/" + id + "/postpone")
                    .with(owner())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(body))
            .andExpect(status().isOk())
            .andReturn();
    return JsonPath.read(result.getResponse().getContentAsString(), "$.id");
  }

  private List<AuditEvent> audits(String id, String eventType) {
    List<AuditEvent> out = new java.util.ArrayList<>();
    inTenant(
        () ->
            out.addAll(
                auditEventRepository
                    .findByFilter(
                        "court_date",
                        UUID.fromString(id),
                        null,
                        eventType,
                        null,
                        null,
                        Pageable.ofSize(20))
                    .getContent()
                    .stream()
                    .filter(e -> e.getEventType().equals(eventType))
                    .toList()));
    return out;
  }

  private AuditEvent singleAudit(String id, String eventType) {
    List<AuditEvent> found = audits(id, eventType);
    assertThat(found).as(eventType).hasSize(1);
    return found.getFirst();
  }

  /** Simulates an outcome recorded before V38 whose prior status the backfill could not prove. */
  private void clearStatusBeforeOutcome(UUID id) throws Exception {
    try (Connection c = migrationDataSource.getConnection();
        PreparedStatement s =
            c.prepareStatement(
                "UPDATE \"%s\".court_dates SET status_before_outcome = NULL WHERE id = ?"
                    .formatted(tenantSchema))) {
      s.setObject(1, id);
      assertThat(s.executeUpdate()).isEqualTo(1);
    }
  }

  private void inTenant(Runnable action) {
    ScopedValue.where(RequestScopes.TENANT_ID, tenantSchema)
        .where(RequestScopes.ORG_ID, ORG_ID)
        .where(RequestScopes.MEMBER_ID, memberId)
        .where(RequestScopes.ORG_ROLE, "owner")
        .run(action);
  }
}
