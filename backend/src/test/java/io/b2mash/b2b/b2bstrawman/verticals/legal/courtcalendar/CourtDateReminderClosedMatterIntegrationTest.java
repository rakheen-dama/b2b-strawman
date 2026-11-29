package io.b2mash.b2b.b2bstrawman.verticals.legal.courtcalendar;

import static io.b2mash.b2b.b2bstrawman.testutil.TestCustomerFactory.createActiveCustomer;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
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
import io.b2mash.b2b.b2bstrawman.testutil.TestMemberHelper;
import java.time.Instant;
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
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * D-135(b): a hearing on a closed (or archived) matter is not a live diary entry, so the daily
 * court-date reminder job does not remind anyone about it. The same hearing on an active matter is
 * still reminded. Since the founder ruling of 2026-11-29 an override close cancels the matter's
 * future hearings (OverrideCloseAutoResolveIntegrationTest), so a closed matter with a future
 * hearing still SCHEDULED is legacy data — a matter override-closed before that change. The closed
 * case builds that state through the entity's close, the same transition the closure service runs.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class CourtDateReminderClosedMatterIntegrationTest {
  private static final String ORG_ID = "org_court_reminder_closed_matter";
  private static final String OWNER = "user_court_reminder_closed_owner";

  @Autowired private MockMvc mockMvc;
  @Autowired private TenantProvisioningService provisioningService;
  @Autowired private OrgSettingsRepository orgSettingsRepository;
  @Autowired private OrgSettingsService orgSettingsService;
  @Autowired private CustomerRepository customerRepository;
  @Autowired private ProjectRepository projectRepository;
  @Autowired private NotificationRepository notificationRepository;
  @Autowired private TransactionTemplate transactionTemplate;
  @Autowired private CourtDateReminderJob reminderJob;

  private String tenantSchema;
  private UUID memberId;
  private UUID customerId;

  @BeforeAll
  void setup() throws Exception {
    tenantSchema =
        provisioningService
            .provisionTenant(ORG_ID, "Court Reminder Closed Matter Org", null)
            .schemaName();
    memberId =
        UUID.fromString(
            TestMemberHelper.syncMember(
                mockMvc,
                ORG_ID,
                OWNER,
                "court_reminder_closed@test.com",
                "Court Reminder Closed Owner",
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
                                  "Reminder Closed Client", "reminder_closed@test.com", memberId))
                          .getId();
                }));
  }

  @Test
  void aHearingInTheReminderWindow_onAClosedMatter_getsNoReminder_onAnActiveMatterItDoes()
      throws Exception {
    UUID closedMatter = createMatter("Closed v. Reminder");
    UUID activeMatter = createMatter("Active v. Reminder");
    String onClosed = createCourtDateInThreeDays(closedMatter);
    String onActive = createCourtDateInThreeDays(activeMatter);
    closeLeavingTheHearingScheduled(closedMatter);
    mockMvc
        .perform(get("/api/court-dates/" + onClosed).with(owner()))
        .andExpect(jsonPath("$.status").value("SCHEDULED"));

    reminderJob.execute();

    assertThat(hasReminder(onClosed)).isFalse();
    assertThat(hasReminder(onActive)).isTrue();
  }

  @Test
  void aHearingInTheReminderWindow_onAnArchivedMatter_getsNoReminder() throws Exception {
    UUID archivedMatter = createMatter("Archived v. Reminder");
    String onArchived = createCourtDateInThreeDays(archivedMatter);
    mockMvc
        .perform(patch("/api/matters/" + archivedMatter + "/archive").with(owner()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("ARCHIVED"));

    reminderJob.execute();

    assertThat(hasReminder(onArchived)).isFalse();
  }

  /** COMPLETED is not closed: its hearings are still live, so they are still reminded. */
  @Test
  void aHearingInTheReminderWindow_onACompletedMatter_stillGetsAReminder() throws Exception {
    UUID completedMatter = createMatter("Completed v. Reminder");
    String onCompleted = createCourtDateInThreeDays(completedMatter);
    mockMvc
        .perform(
            patch("/api/matters/" + completedMatter + "/complete")
                .with(owner())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"acknowledgeUnbilledTime\":true}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("COMPLETED"));

    reminderJob.execute();

    assertThat(hasReminder(onCompleted)).isTrue();
  }

  // ── helpers ──

  /** A matter override-closed before 2026-11-29: CLOSED, its future hearing still SCHEDULED. */
  private void closeLeavingTheHearingScheduled(UUID matterId) {
    inTenant(
        () ->
            transactionTemplate.executeWithoutResult(
                tx -> {
                  var project = projectRepository.findById(matterId).orElseThrow();
                  project.closeMatter(Instant.now(), 5);
                  projectRepository.saveAndFlush(project);
                }));
  }

  private UUID createMatter(String name) {
    UUID[] id = new UUID[1];
    inTenant(
        () ->
            transactionTemplate.executeWithoutResult(
                tx -> {
                  var project = new Project(name, "Reminder on a closed matter", memberId);
                  project.setCustomerId(customerId);
                  id[0] = projectRepository.saveAndFlush(project).getId();
                }));
    return id[0];
  }

  private String createCourtDateInThreeDays(UUID matterId) throws Exception {
    var result =
        mockMvc
            .perform(
                post("/api/court-dates")
                    .with(owner())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        """
                        {"matterId":"%s","dateType":"HEARING","scheduledDate":"%s",
                         "courtName":"Reminder Court","reminderDays":7}
                        """
                            .formatted(matterId, LocalDate.now().plusDays(3))))
            .andExpect(status().isCreated())
            .andReturn();
    return JsonPath.read(result.getResponse().getContentAsString(), "$.id");
  }

  private boolean hasReminder(String courtDateId) {
    Boolean[] exists = new Boolean[1];
    inTenant(
        () ->
            exists[0] =
                transactionTemplate.execute(
                    tx ->
                        notificationRepository.existsByTypeAndReferenceEntityId(
                            "COURT_DATE_REMINDER", UUID.fromString(courtDateId))));
    return exists[0];
  }

  private RequestPostProcessor owner() {
    return TestJwtFactory.ownerJwt(ORG_ID, OWNER);
  }

  private void inTenant(Runnable action) {
    ScopedValue.where(RequestScopes.TENANT_ID, tenantSchema).run(action);
  }
}
