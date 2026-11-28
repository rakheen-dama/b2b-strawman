package io.b2mash.b2b.b2bstrawman.verticals.legal.closure;

import static io.b2mash.b2b.b2bstrawman.testutil.TestCustomerFactory.createActiveCustomer;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.notNullValue;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import io.b2mash.b2b.b2bstrawman.TestcontainersConfiguration;
import io.b2mash.b2b.b2bstrawman.audit.AuditEventRepository;
import io.b2mash.b2b.b2bstrawman.customer.CustomerRepository;
import io.b2mash.b2b.b2bstrawman.member.ProjectMember;
import io.b2mash.b2b.b2bstrawman.member.ProjectMemberRepository;
import io.b2mash.b2b.b2bstrawman.multitenancy.OrgSchemaMappingRepository;
import io.b2mash.b2b.b2bstrawman.multitenancy.RequestScopes;
import io.b2mash.b2b.b2bstrawman.project.Project;
import io.b2mash.b2b.b2bstrawman.project.ProjectRepository;
import io.b2mash.b2b.b2bstrawman.project.ProjectStatus;
import io.b2mash.b2b.b2bstrawman.provisioning.TenantProvisioningService;
import io.b2mash.b2b.b2bstrawman.security.Roles;
import io.b2mash.b2b.b2bstrawman.settings.OrgSettingsRepository;
import io.b2mash.b2b.b2bstrawman.settings.OrgSettingsService;
import io.b2mash.b2b.b2bstrawman.testutil.TestJwtFactory;
import io.b2mash.b2b.b2bstrawman.testutil.TestMemberHelper;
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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * A CLOSED matter can only be reopened through {@code POST /api/matters/{id}/closure/reopen}, which
 * checks {@code CLOSE_MATTER}, the {@code matter_closure} module, the reopen notes and the
 * retention end date, stamps the closure log and publishes {@code MatterReopenedEvent}. The generic
 * {@code PATCH /api/matters/{id}/reopen} (needs only {@code PROJECT_MANAGEMENT}) must refuse a
 * CLOSED matter so none of that can be skipped; it keeps working for COMPLETED and ARCHIVED.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ClosedMatterGenericReopenIntegrationTest {

  private static final String ORG_ID = "org_closed_matter_generic_reopen";
  private static final String OWNER_SUB = "user_cmgr_owner";
  private static final String ADMIN_SUB = "user_cmgr_admin";
  private static final String MANAGER_SUB = "user_cmgr_manager";

  private static final String REFUSAL_TITLE = "Use the matter closure reopen";
  private static final String REFUSAL_DETAIL =
      "This matter is closed. Reopen it from the matter's closure panel, which records why it was"
          + " reopened.";

  private static final String CLOSE_BODY =
      """
      {
        "reason": "CONCLUDED",
        "notes": "All work done; client wants file closed.",
        "generateClosureLetter": false,
        "override": true,
        "overrideJustification": "Senior partner approved override for the generic reopen test."
      }
      """;

  @Autowired private MockMvc mockMvc;
  @Autowired private TenantProvisioningService provisioningService;
  @Autowired private OrgSchemaMappingRepository orgSchemaMappingRepository;
  @Autowired private OrgSettingsRepository orgSettingsRepository;
  @Autowired private OrgSettingsService orgSettingsService;
  @Autowired private TransactionTemplate transactionTemplate;
  @Autowired private CustomerRepository customerRepository;
  @Autowired private ProjectRepository projectRepository;
  @Autowired private ProjectMemberRepository projectMemberRepository;
  @Autowired private MatterClosureLogRepository matterClosureLogRepository;
  @Autowired private AuditEventRepository auditEventRepository;
  @Autowired private JdbcTemplate jdbcTemplate;

  private String tenantSchema;
  private UUID ownerMemberId;
  private UUID managerMemberId;
  private UUID customerId;

  @BeforeAll
  void setup() throws Exception {
    provisioningService.provisionTenant(ORG_ID, "Generic Reopen Firm", "legal-za");
    ownerMemberId =
        UUID.fromString(
            TestMemberHelper.syncMember(
                mockMvc, ORG_ID, OWNER_SUB, "cmgr_owner@test.com", "Generic Owner", "owner"));
    TestMemberHelper.syncMemberQuietly(
        mockMvc, ORG_ID, ADMIN_SUB, "cmgr_admin@test.com", "Generic Admin", "admin");
    managerMemberId =
        UUID.fromString(
            TestMemberHelper.syncMember(
                mockMvc,
                ORG_ID,
                MANAGER_SUB,
                "cmgr_manager@test.com",
                "Generic Manager",
                "member"));
    tenantSchema =
        orgSchemaMappingRepository.findByClerkOrgId(ORG_ID).orElseThrow().getSchemaName();

    // A member whose only extra capability is PROJECT_MANAGEMENT (no CLOSE_MATTER) — the role the
    // generic reopen endpoint accepts.
    var roleResult =
        mockMvc
            .perform(
                post("/api/org-roles")
                    .with(owner())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        """
                        {"name":"Matter Manager","description":"PROJECT_MANAGEMENT only",\
                        "capabilities":["PROJECT_MANAGEMENT"]}"""))
            .andExpect(status().isCreated())
            .andReturn();
    String roleId = JsonPath.read(roleResult.getResponse().getContentAsString(), "$.id");
    mockMvc
        .perform(
            put("/api/members/" + managerMemberId + "/role")
                .with(owner())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"orgRoleId\":\"%s\",\"capabilityOverrides\":[]}".formatted(roleId)))
        .andExpect(status().isOk());

    inTenant(
        () ->
            transactionTemplate.executeWithoutResult(
                tx -> {
                  var settings = orgSettingsService.getOrCreateForCurrentTenant();
                  settings.setEnabledModules(List.of("matter_closure"));
                  orgSettingsRepository.save(settings);
                  customerId =
                      customerRepository
                          .saveAndFlush(
                              createActiveCustomer(
                                  "Generic Reopen Client", "cmgr_client@test.com", ownerMemberId))
                          .getId();
                }));
  }

  // ==========================================================================
  // The refusal — PATCH /reopen on a CLOSED matter
  // ==========================================================================

  @Test
  void patchReopen_closedMatter_asMemberWithProjectManagement_isRefused_andNothingChanges()
      throws Exception {
    UUID matterId = createMatter("Closed Matter Manager Backdoor");
    addLead(matterId, managerMemberId);
    closeViaClosureEndpoint(matterId);

    assertRefused(matterId, manager());
    assertStillClosedWithUntouchedLog(matterId);
  }

  @Test
  void patchReopen_closedMatter_asAdmin_isRefused_andNothingChanges() throws Exception {
    UUID matterId = createMatter("Closed Matter Admin Backdoor");
    closeViaClosureEndpoint(matterId);

    assertRefused(matterId, admin());
    assertStillClosedWithUntouchedLog(matterId);
  }

  @Test
  void patchReopen_closedMatter_asOwner_isRefused_andNothingChanges() throws Exception {
    UUID matterId = createMatter("Closed Matter Owner Backdoor");
    closeViaClosureEndpoint(matterId);

    assertRefused(matterId, owner());
    assertStillClosedWithUntouchedLog(matterId);
  }

  // ==========================================================================
  // Regression — PATCH /reopen still serves COMPLETED and ARCHIVED
  // ==========================================================================

  @Test
  void patchReopen_completedMatter_asMemberWithProjectManagement_returnsActive() throws Exception {
    UUID matterId = createMatter("Completed Matter Reopen");
    addLead(matterId, managerMemberId);
    mockMvc
        .perform(patch("/api/matters/" + matterId + "/complete").with(owner()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("COMPLETED"));

    mockMvc
        .perform(patch("/api/matters/" + matterId + "/reopen").with(manager()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("ACTIVE"))
        .andExpect(jsonPath("$.completedAt").value(nullValue()));
  }

  @Test
  void patchReopen_archivedMatter_asAdmin_returnsActive() throws Exception {
    UUID matterId = createMatter("Archived Matter Reopen");
    mockMvc
        .perform(patch("/api/matters/" + matterId + "/archive").with(owner()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("ARCHIVED"));

    mockMvc
        .perform(patch("/api/matters/" + matterId + "/reopen").with(admin()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("ACTIVE"))
        .andExpect(jsonPath("$.archivedAt").value(nullValue()));
  }

  // ==========================================================================
  // Regression — the closure reopen still works, retention check included
  // ==========================================================================

  @Test
  void closureReopen_withNotes_returnsActive_andStampsTheClosureLog() throws Exception {
    UUID matterId = createMatter("Closure Reopen Happy Path");
    closeViaClosureEndpoint(matterId);

    mockMvc
        .perform(
            post("/api/matters/" + matterId + "/closure/reopen")
                .with(admin())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"notes\":\"Client found further documents; matter resumes.\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("ACTIVE"));

    mockMvc
        .perform(get("/api/matters/" + matterId).with(owner()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("ACTIVE"))
        .andExpect(jsonPath("$.retentionEndsOn").value(nullValue()));

    mockMvc
        .perform(get("/api/matters/" + matterId + "/closure/log").with(owner()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$", hasSize(1)))
        .andExpect(jsonPath("$[0].reopenedAt").value(notNullValue()))
        .andExpect(jsonPath("$[0].reopenedByName").value("Generic Admin"))
        .andExpect(
            jsonPath("$[0].reopenNotes").value("Client found further documents; matter resumes."));
  }

  @Test
  void closureReopen_afterRetentionElapsed_returns409_andMatterStaysClosed() throws Exception {
    UUID matterId = createMatter("Closure Reopen Retention Elapsed");
    closeViaClosureEndpoint(matterId);
    // Test-only setup: backdate the frozen per-matter retention end date the guard reads.
    jdbcTemplate.update(
        "UPDATE \"%s\".projects SET retention_ends_on = ? WHERE id = ?".formatted(tenantSchema),
        java.sql.Date.valueOf("2007-01-15"),
        matterId);

    mockMvc
        .perform(
            post("/api/matters/" + matterId + "/closure/reopen")
                .with(owner())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"notes\":\"Attempting reopen after retention elapsed.\"}"))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.title").value("Retention elapsed"))
        .andExpect(jsonPath("$.retentionEndedOn").value("2007-01-15"));

    assertStillClosedWithUntouchedLog(matterId);
  }

  // ==========================================================================
  // Helpers
  // ==========================================================================

  private void assertRefused(UUID matterId, RequestPostProcessor caller) throws Exception {
    mockMvc
        .perform(patch("/api/matters/" + matterId + "/reopen").with(caller))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.status").value(400))
        .andExpect(jsonPath("$.title").value(REFUSAL_TITLE))
        .andExpect(jsonPath("$.detail").value(REFUSAL_DETAIL));
  }

  /** CLOSED with its close stamps intact, one log row never reopened, no reopen audit. */
  private void assertStillClosedWithUntouchedLog(UUID matterId) {
    inTenant(
        () ->
            transactionTemplate.executeWithoutResult(
                tx -> {
                  Project project = projectRepository.findById(matterId).orElseThrow();
                  assertThat(project.getStatus()).isEqualTo(ProjectStatus.CLOSED);
                  assertThat(project.getClosedAt()).isNotNull();
                  assertThat(project.getRetentionEndsOn()).isNotNull();

                  var log =
                      matterClosureLogRepository
                          .findTopByProjectIdOrderByClosedAtDesc(matterId)
                          .orElseThrow();
                  assertThat(log.getReopenedAt()).isNull();
                  assertThat(log.getReopenedBy()).isNull();
                  assertThat(log.getReopenNotes()).isNull();

                  var reopenAudits =
                      auditEventRepository.findAll().stream()
                          .filter(e -> matterId.equals(e.getEntityId()))
                          .filter(
                              e ->
                                  "project.reopened".equals(e.getEventType())
                                      || "matter_closure.reopened".equals(e.getEventType()))
                          .toList();
                  assertThat(reopenAudits).isEmpty();
                }));
  }

  private void closeViaClosureEndpoint(UUID matterId) throws Exception {
    mockMvc
        .perform(
            post("/api/matters/" + matterId + "/closure/close")
                .with(owner())
                .contentType(MediaType.APPLICATION_JSON)
                .content(CLOSE_BODY))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("CLOSED"));
  }

  private UUID createMatter(String name) {
    final UUID[] id = new UUID[1];
    inTenant(
        () ->
            transactionTemplate.executeWithoutResult(
                tx -> {
                  var project = new Project(name, "generic reopen test matter", ownerMemberId);
                  project.setCustomerId(customerId);
                  id[0] = projectRepository.saveAndFlush(project).getId();
                }));
    return id[0];
  }

  private void addLead(UUID matterId, UUID memberId) {
    inTenant(
        () ->
            transactionTemplate.executeWithoutResult(
                tx ->
                    projectMemberRepository.saveAndFlush(
                        new ProjectMember(matterId, memberId, Roles.PROJECT_LEAD, ownerMemberId))));
  }

  private void inTenant(Runnable action) {
    ScopedValue.where(RequestScopes.TENANT_ID, tenantSchema)
        .where(RequestScopes.ORG_ID, ORG_ID)
        .where(RequestScopes.MEMBER_ID, ownerMemberId)
        .where(RequestScopes.ORG_ROLE, "owner")
        .run(action);
  }

  private static RequestPostProcessor owner() {
    return TestJwtFactory.ownerJwt(ORG_ID, OWNER_SUB);
  }

  private static RequestPostProcessor admin() {
    return TestJwtFactory.adminJwt(ORG_ID, ADMIN_SUB);
  }

  private static RequestPostProcessor manager() {
    return TestJwtFactory.memberJwt(ORG_ID, MANAGER_SUB);
  }
}
