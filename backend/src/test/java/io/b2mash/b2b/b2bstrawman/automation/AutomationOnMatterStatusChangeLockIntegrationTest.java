package io.b2mash.b2b.b2bstrawman.automation;

import static io.b2mash.b2b.b2bstrawman.testutil.TestCustomerFactory.createActiveCustomer;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import io.b2mash.b2b.b2bstrawman.TestcontainersConfiguration;
import io.b2mash.b2b.b2bstrawman.customer.CustomerRepository;
import io.b2mash.b2b.b2bstrawman.multitenancy.RequestScopes;
import io.b2mash.b2b.b2bstrawman.project.Project;
import io.b2mash.b2b.b2bstrawman.project.ProjectRepository;
import io.b2mash.b2b.b2bstrawman.provisioning.TenantProvisioningService;
import io.b2mash.b2b.b2bstrawman.task.TaskRepository;
import io.b2mash.b2b.b2bstrawman.testutil.TestJwtFactory;
import io.b2mash.b2b.b2bstrawman.testutil.TestMemberHelper;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Review finding (closed-matter lock, 2026-11-29): an automation rule "matter status changed →
 * create task" runs synchronously inside the transaction that changed the matter's status, with the
 * action in its own REQUIRES_NEW transaction. The task guard reads the matter FOR SHARE, so if the
 * status change were already flushed (the row write-locked) the action would wait on its own caller
 * — a hang Postgres cannot detect across two connections. These transitions must still complete,
 * and the archive must not end up with a task created on the now-archived matter.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class AutomationOnMatterStatusChangeLockIntegrationTest {
  private static final String ORG_ID = "org_automation_matter_status_lock";
  private static final String OWNER = "user_automation_status_lock_owner";
  private static final Duration NO_HANG = Duration.ofSeconds(30);

  @Autowired private MockMvc mockMvc;
  @Autowired private TenantProvisioningService provisioningService;
  @Autowired private CustomerRepository customerRepository;
  @Autowired private ProjectRepository projectRepository;
  @Autowired private TaskRepository taskRepository;
  @Autowired private AutomationRuleRepository ruleRepository;
  @Autowired private AutomationActionRepository actionRepository;
  @Autowired private TransactionTemplate transactionTemplate;

  private String schema;
  private UUID memberId;
  private UUID customerId;

  @BeforeAll
  void setup() throws Exception {
    schema =
        provisioningService
            .provisionTenant(ORG_ID, "Automation Matter Status Lock Org", null)
            .schemaName();
    memberId =
        UUID.fromString(
            TestMemberHelper.syncMember(
                mockMvc, ORG_ID, OWNER, "auto_status_lock@test.com", "Lock Owner", "owner"));
    inTenant(
        () ->
            transactionTemplate.executeWithoutResult(
                tx -> {
                  customerId =
                      customerRepository
                          .saveAndFlush(
                              createActiveCustomer(
                                  "Auto Lock Client", "auto_status_lock_client@test.com", memberId))
                          .getId();
                  var rule =
                      ruleRepository.save(
                          new AutomationRule(
                              "Matter status changed → follow-up task",
                              "closed-matter lock review",
                              TriggerType.PROJECT_STATUS_CHANGED,
                              Map.of(),
                              null,
                              RuleSource.CUSTOM,
                              null,
                              memberId));
                  actionRepository.save(
                      new AutomationAction(
                          rule.getId(),
                          0,
                          ActionType.CREATE_TASK,
                          Map.of(
                              "taskName", "Follow-up on status change",
                              "taskDescription", "Auto-created",
                              "assignTo", "UNASSIGNED"),
                          null,
                          null));
                }));
  }

  @Test
  void completingAMatter_withACreateTaskRule_doesNotHang_andCreatesTheTask() {
    UUID matterId = createMatter("Auto lock: complete");
    assertTimeoutPreemptively(
        NO_HANG,
        () ->
            mockMvc
                .perform(
                    patch("/api/matters/" + matterId + "/complete")
                        .with(owner())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"acknowledgeUnbilledTime\":true}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED")));
    assertThat(tasksOn(matterId)).isEqualTo(1);
  }

  /**
   * The archive completes (no hang). Open finding, not fixed in this PR: the rule's task IS created
   * — the action's own transaction reads the matter's committed status (still ACTIVE, the archive
   * has not committed) — so a custom "status changed -> create task" rule can add a task to a
   * matter that is being archived. This was already so before the lock (the old archived check read
   * the same committed status); it needs the automation action to skip CLOSED / ARCHIVED triggers.
   */
  @Test
  void archivingAMatter_withACreateTaskRule_doesNotHang() {
    UUID matterId = createMatter("Auto lock: archive");
    assertTimeoutPreemptively(
        NO_HANG,
        () ->
            mockMvc
                .perform(patch("/api/matters/" + matterId + "/archive").with(owner()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ARCHIVED")));
  }

  @Test
  void restoringAnArchivedMatter_withACreateTaskRule_doesNotHang() {
    UUID matterId = createMatter("Auto lock: restore");
    assertTimeoutPreemptively(
        NO_HANG,
        () -> {
          mockMvc
              .perform(patch("/api/matters/" + matterId + "/archive").with(owner()))
              .andExpect(status().isOk());
          mockMvc
              .perform(patch("/api/matters/" + matterId + "/reopen").with(owner()))
              .andExpect(status().isOk())
              .andExpect(jsonPath("$.status").value("ACTIVE"));
        });
  }

  // ── helpers ──

  private UUID createMatter(String name) {
    UUID[] id = new UUID[1];
    inTenant(
        () ->
            transactionTemplate.executeWithoutResult(
                tx -> {
                  var project = new Project(name, "Automation status lock", memberId);
                  project.setCustomerId(customerId);
                  id[0] = projectRepository.saveAndFlush(project).getId();
                }));
    return id[0];
  }

  private long tasksOn(UUID matterId) {
    Long[] count = new Long[1];
    inTenant(
        () ->
            count[0] =
                transactionTemplate.execute(
                    tx ->
                        taskRepository.findAll().stream()
                            .filter(t -> matterId.equals(t.getProjectId()))
                            .count()));
    return count[0];
  }

  private JwtRequestPostProcessor owner() {
    return TestJwtFactory.ownerJwt(ORG_ID, OWNER);
  }

  private void inTenant(Runnable action) {
    ScopedValue.where(RequestScopes.TENANT_ID, schema).run(action);
  }
}
