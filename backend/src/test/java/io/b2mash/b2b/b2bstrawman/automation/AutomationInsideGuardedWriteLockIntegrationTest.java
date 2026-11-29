package io.b2mash.b2b.b2bstrawman.automation;

import static io.b2mash.b2b.b2bstrawman.testutil.TestCustomerFactory.createActiveCustomer;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import io.b2mash.b2b.b2bstrawman.TestcontainersConfiguration;
import io.b2mash.b2b.b2bstrawman.customer.CustomerRepository;
import io.b2mash.b2b.b2bstrawman.multitenancy.RequestScopes;
import io.b2mash.b2b.b2bstrawman.project.Project;
import io.b2mash.b2b.b2bstrawman.project.ProjectRepository;
import io.b2mash.b2b.b2bstrawman.project.ProjectStatus;
import io.b2mash.b2b.b2bstrawman.provisioning.TenantProvisioningService;
import io.b2mash.b2b.b2bstrawman.task.Task;
import io.b2mash.b2b.b2bstrawman.task.TaskRepository;
import io.b2mash.b2b.b2bstrawman.task.TaskStatus;
import io.b2mash.b2b.b2bstrawman.testutil.TestJwtFactory;
import io.b2mash.b2b.b2bstrawman.testutil.TestMemberHelper;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Coordinator design risk (2026-11-29): a guarded write holds the matter row FOR KEY SHARE until
 * its transaction commits, and automation runs synchronously inside that transaction with each
 * action in its own REQUIRES_NEW transaction. A rule whose action updates the same matter row
 * ("task completed → set matter status") waited on its own caller under the earlier FOR SHARE;
 * under KEY SHARE it must not. Each test completes a task on an ACTIVE matter through the guarded
 * path with such a rule enabled, under a bounded (30 s) timeout.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class AutomationInsideGuardedWriteLockIntegrationTest {
  private static final Duration BOUND = Duration.ofSeconds(30);

  @Autowired private MockMvc mockMvc;
  @Autowired private TenantProvisioningService provisioningService;
  @Autowired private CustomerRepository customerRepository;
  @Autowired private ProjectRepository projectRepository;
  @Autowired private TaskRepository taskRepository;
  @Autowired private AutomationRuleRepository ruleRepository;
  @Autowired private AutomationActionRepository actionRepository;
  @Autowired private TransactionTemplate transactionTemplate;

  /** The classic rule: when a task is DONE, set the matter COMPLETED. */
  @Test
  void taskCompleted_ruleSetsMatterCompleted_completesWithinBound() throws Exception {
    completeTaskUnderRule("org_auto_guard_lock_completed", "COMPLETED");
  }

  /** Same shape, with an action that always writes the matter row: archive it. */
  @Test
  void taskCompleted_ruleArchivesMatter_completesWithinBound() throws Exception {
    completeTaskUnderRule("org_auto_guard_lock_archived", "ARCHIVED");
  }

  private void completeTaskUnderRule(String orgId, String newMatterStatus) throws Exception {
    String owner = "user_" + orgId;
    String schema = provisioningService.provisionTenant(orgId, orgId, null).schemaName();
    UUID memberId =
        UUID.fromString(
            TestMemberHelper.syncMember(
                mockMvc, orgId, owner, orgId + "@test.com", "Lock Owner", "owner"));
    UUID[] taskId = new UUID[1];
    ScopedValue.where(RequestScopes.TENANT_ID, schema)
        .run(
            () ->
                transactionTemplate.executeWithoutResult(
                    tx -> {
                      var customer =
                          customerRepository.saveAndFlush(
                              createActiveCustomer("Client", orgId + "_c@test.com", memberId));
                      var project = new Project("Rule matter", "lock", memberId);
                      project.setCustomerId(customer.getId());
                      UUID matterId = projectRepository.saveAndFlush(project).getId();
                      var task =
                          new Task(matterId, "Only task", null, "MEDIUM", null, null, memberId);
                      task.claim(memberId);
                      taskId[0] = taskRepository.saveAndFlush(task).getId();
                      var rule =
                          ruleRepository.save(
                              new AutomationRule(
                                  "Task done → matter " + newMatterStatus,
                                  "lock repro",
                                  TriggerType.TASK_STATUS_CHANGED,
                                  Map.of("toStatus", "DONE"),
                                  null,
                                  RuleSource.CUSTOM,
                                  null,
                                  memberId));
                      actionRepository.save(
                          new AutomationAction(
                              rule.getId(),
                              0,
                              ActionType.UPDATE_STATUS,
                              Map.of("targetEntityType", "PROJECT", "newStatus", newMatterStatus),
                              null,
                              null));
                    }));

    assertTimeoutPreemptively(
        BOUND,
        () ->
            mockMvc
                .perform(
                    patch("/api/tasks/" + taskId[0] + "/complete")
                        .with(TestJwtFactory.ownerJwt(orgId, owner)))
                .andExpect(status().isOk()));

    ScopedValue.where(RequestScopes.TENANT_ID, schema)
        .run(
            () ->
                transactionTemplate.executeWithoutResult(
                    tx -> {
                      var task = taskRepository.findById(taskId[0]).orElseThrow();
                      var matter = projectRepository.findById(task.getProjectId()).orElseThrow();
                      assertThat(task.getStatus()).isEqualTo(TaskStatus.DONE);
                      // ARCHIVED: the action ran in its own transaction and committed. COMPLETED:
                      // no hang, but the action's transaction cannot see the caller's uncommitted
                      // DONE task, so completeProject refuses and the matter stays ACTIVE
                      // (pre-existing; follow-up: run automation after commit).
                      assertThat(matter.getStatus())
                          .isEqualTo(
                              "ARCHIVED".equals(newMatterStatus)
                                  ? ProjectStatus.ARCHIVED
                                  : ProjectStatus.ACTIVE);
                    }));
  }
}
