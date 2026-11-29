package io.b2mash.b2b.b2bstrawman.project;

import static io.b2mash.b2b.b2bstrawman.testutil.TestCustomerFactory.createActiveCustomer;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.fail;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import io.b2mash.b2b.b2bstrawman.TestcontainersConfiguration;
import io.b2mash.b2b.b2bstrawman.automation.ActionType;
import io.b2mash.b2b.b2bstrawman.automation.AutomationAction;
import io.b2mash.b2b.b2bstrawman.automation.AutomationActionRepository;
import io.b2mash.b2b.b2bstrawman.automation.AutomationRule;
import io.b2mash.b2b.b2bstrawman.automation.AutomationRuleRepository;
import io.b2mash.b2b.b2bstrawman.automation.RuleSource;
import io.b2mash.b2b.b2bstrawman.automation.TriggerType;
import io.b2mash.b2b.b2bstrawman.customer.CustomerRepository;
import io.b2mash.b2b.b2bstrawman.multitenancy.ActorContext;
import io.b2mash.b2b.b2bstrawman.multitenancy.RequestScopes;
import io.b2mash.b2b.b2bstrawman.provisioning.TenantProvisioningService;
import io.b2mash.b2b.b2bstrawman.task.Task;
import io.b2mash.b2b.b2bstrawman.task.TaskRepository;
import io.b2mash.b2b.b2bstrawman.task.TaskService;
import io.b2mash.b2b.b2bstrawman.testutil.TestMemberHelper;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.time.Duration;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Supplier;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The closed-matter guard's row lock (founder ruling 2026-11-29; coordinator decision on the
 * automation hang). {@link ProjectLifecycleGuard#requireNotClosed} reads the status {@code FOR KEY
 * SHARE}; matter closure and reopen lock the row {@code FOR UPDATE} ({@link
 * ProjectRepository#lockForUpdate}). In PostgreSQL those two conflict, but KEY SHARE does not
 * conflict with the {@code FOR NO KEY UPDATE} an ordinary {@code UPDATE projects} takes — so the
 * guard still serialises with closure and no longer blocks a status update made from another
 * transaction inside the guarded one (an automation action, which runs REQUIRES_NEW).
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class MatterRowLockModeIntegrationTest {
  private static final String ORG_ID = "org_matter_row_lock_mode";
  private static final String OWNER = "user_matter_row_lock_mode_owner";
  private static final Duration BOUND = Duration.ofSeconds(30);

  /** PostgreSQL SQLSTATE lock_not_available (a NOWAIT lock request that would have to wait). */
  private static final String LOCK_NOT_AVAILABLE = "55P03";

  @Autowired private MockMvc mockMvc;
  @Autowired private TenantProvisioningService provisioningService;
  @Autowired private CustomerRepository customerRepository;
  @Autowired private ProjectRepository projectRepository;
  @Autowired private ProjectLifecycleGuard guard;
  @Autowired private TaskRepository taskRepository;
  @Autowired private TaskService taskService;
  @Autowired private AutomationRuleRepository ruleRepository;
  @Autowired private AutomationActionRepository actionRepository;
  @Autowired private TransactionTemplate transactionTemplate;

  @Autowired
  @Qualifier("migrationDataSource")
  private DataSource migrationDataSource;

  private String schema;
  private UUID memberId;
  private UUID customerId;

  @BeforeAll
  void setup() throws Exception {
    schema =
        provisioningService.provisionTenant(ORG_ID, "Matter Row Lock Mode Org", null).schemaName();
    memberId =
        UUID.fromString(
            TestMemberHelper.syncMember(
                mockMvc, ORG_ID, OWNER, "row_lock_mode@test.com", "Lock Owner", "owner"));
    inTenant(
        () ->
            transactionTemplate.executeWithoutResult(
                tx ->
                    customerId =
                        customerRepository
                            .saveAndFlush(
                                createActiveCustomer(
                                    "Lock Mode Client", "row_lock_mode_client@test.com", memberId))
                            .getId()));
  }

  @Test
  void whileTheGuardHoldsTheMatter_aPlainStatusUpdateFromAnotherTransaction_isNotBlocked()
      throws Exception {
    UUID matterId = createMatter("Lock mode: plain update");
    var held = new CountDownLatch(1);
    var release = new CountDownLatch(1);
    var guarded =
        async(
            () ->
                transactionTemplate.execute(
                    tx -> {
                      guard.requireNotClosed(matterId, "do guarded work");
                      held.countDown();
                      await(release);
                      return null;
                    }));
    try {
      assertThat(held.await(30, TimeUnit.SECONDS)).isTrue();
      assertTimeoutPreemptively(
          BOUND,
          () ->
              assertThat(
                      jdbcUpdate(
                          "UPDATE \"%s\".projects SET status = 'COMPLETED' WHERE id = ?", matterId))
                  .isEqualTo(1));
    } finally {
      release.countDown();
    }
    guarded.get(30, TimeUnit.SECONDS);
    assertThat(statusOf(matterId)).isEqualTo(ProjectStatus.COMPLETED);
  }

  @Test
  void whileTheGuardHoldsTheMatter_closuresForUpdateLock_conflicts() throws Exception {
    UUID matterId = createMatter("Lock mode: guard then closure");
    var held = new CountDownLatch(1);
    var release = new CountDownLatch(1);
    var guarded =
        async(
            () ->
                transactionTemplate.execute(
                    tx -> {
                      guard.requireNotClosed(matterId, "do guarded work");
                      held.countDown();
                      await(release);
                      return null;
                    }));
    try {
      assertThat(held.await(30, TimeUnit.SECONDS)).isTrue();
      assertThatThrownBy(
              () ->
                  jdbcQuery(
                      "SELECT id FROM \"%s\".projects WHERE id = ? FOR UPDATE NOWAIT", matterId))
          .isInstanceOf(SQLException.class)
          .extracting(e -> ((SQLException) e).getSQLState())
          .isEqualTo(LOCK_NOT_AVAILABLE);
    } finally {
      release.countDown();
    }
    guarded.get(30, TimeUnit.SECONDS);
  }

  @Test
  void whileClosureHoldsTheMatterForUpdate_theGuardsKeyShareRead_conflicts() throws Exception {
    UUID matterId = createMatter("Lock mode: closure then guard");
    var held = new CountDownLatch(1);
    var release = new CountDownLatch(1);
    var closing =
        async(
            () ->
                transactionTemplate.execute(
                    tx -> {
                      assertThat(projectRepository.lockForUpdate(matterId)).contains(matterId);
                      held.countDown();
                      await(release);
                      return null;
                    }));
    try {
      assertThat(held.await(30, TimeUnit.SECONDS)).isTrue();
      assertThatThrownBy(
              () ->
                  jdbcQuery(
                      "SELECT status FROM \"%s\".projects WHERE id = ? FOR KEY SHARE NOWAIT",
                      matterId))
          .isInstanceOf(SQLException.class)
          .extracting(e -> ((SQLException) e).getSQLState())
          .isEqualTo(LOCK_NOT_AVAILABLE);
    } finally {
      release.countDown();
    }
    closing.get(30, TimeUnit.SECONDS);
  }

  /**
   * The hang the coordinator flagged, reproduced on the guard alone: a guarded transaction
   * completes a task, the "task done → archive the matter" rule fires inside it, and its action
   * (own REQUIRES_NEW transaction, own connection) updates the same matter row. With the guard's
   * old {@code FOR SHARE} the action waited on its own caller forever; with KEY SHARE it commits.
   */
  @Test
  void aStatusUpdatingAutomationInsideAGuardedTransaction_doesNotHang() throws Exception {
    UUID matterId = createMatter("Lock mode: automation");
    UUID[] taskId = new UUID[1];
    inTenant(
        () ->
            transactionTemplate.executeWithoutResult(
                tx -> {
                  var task = new Task(matterId, "Only task", null, "MEDIUM", null, null, memberId);
                  task.claim(memberId);
                  taskId[0] = taskRepository.saveAndFlush(task).getId();
                  var rule =
                      ruleRepository.save(
                          new AutomationRule(
                              "Task done → archive matter",
                              "lock mode",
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
                          Map.of("targetEntityType", "PROJECT", "newStatus", "ARCHIVED"),
                          null,
                          null));
                }));

    var guarded =
        async(
            () ->
                transactionTemplate.execute(
                    tx -> {
                      guard.requireNotClosed(matterId, "do guarded work");
                      return taskService.completeTask(
                          taskId[0], new ActorContext(memberId, "owner"));
                    }));
    try {
      guarded.get(BOUND.toSeconds(), TimeUnit.SECONDS);
    } catch (TimeoutException e) {
      fail(
          "The guarded transaction did not finish within %s: the automation action is waiting on"
              + " its own caller's matter lock",
          BOUND);
    } finally {
      // A regression leaves two connections stuck on each other (the guarded transaction and the
      // action's REQUIRES_NEW one), which Postgres does not detect; on a pool of 3 the next test
      // class in this fork would starve. Terminate the waiting action's backend so both finish.
      if (!guarded.isDone()) {
        terminateSessionsWaitingOnAMatterRow();
        try {
          guarded.get(30, TimeUnit.SECONDS);
        } catch (Exception ignored) {
          // the action failed or the guarded transaction rolled back: the test has already failed
        }
      }
    }

    assertThat(statusOf(matterId)).isEqualTo(ProjectStatus.ARCHIVED);
  }

  /**
   * Terminates sessions of this database blocked on a row lock while touching {@code projects} (the
   * test's own stuck automation action — no other test runs in this fork meanwhile).
   */
  private void terminateSessionsWaitingOnAMatterRow() throws SQLException {
    try (Connection c = migrationDataSource.getConnection();
        PreparedStatement ps =
            c.prepareStatement(
                "SELECT pg_terminate_backend(pid) FROM pg_stat_activity"
                    + " WHERE datname = current_database() AND pid <> pg_backend_pid()"
                    + " AND wait_event_type = 'Lock' AND cardinality(pg_blocking_pids(pid)) > 0"
                    + " AND query ILIKE '%projects%'")) {
      ps.executeQuery().close();
    }
  }

  // ── helpers ──

  private int jdbcUpdate(String sql, UUID id) throws SQLException {
    try (Connection c = migrationDataSource.getConnection();
        PreparedStatement ps = c.prepareStatement(sql.formatted(schema))) {
      ps.setObject(1, id);
      return ps.executeUpdate();
    }
  }

  /** Runs a locking SELECT in its own short transaction (autocommit) on another connection. */
  private void jdbcQuery(String sql, UUID id) throws SQLException {
    try (Connection c = migrationDataSource.getConnection();
        PreparedStatement ps = c.prepareStatement(sql.formatted(schema))) {
      ps.setObject(1, id);
      ps.executeQuery().close();
    }
  }

  private <T> CompletableFuture<T> async(Supplier<T> work) {
    return CompletableFuture.supplyAsync(
        () ->
            ScopedValue.where(RequestScopes.TENANT_ID, schema)
                .where(RequestScopes.ORG_ID, ORG_ID)
                .where(RequestScopes.MEMBER_ID, memberId)
                .where(RequestScopes.ORG_ROLE, "owner")
                .where(RequestScopes.CAPABILITIES, Set.of("OVERRIDE_MATTER_CLOSURE"))
                .call(work::get),
        runnable -> Thread.ofPlatform().start(runnable));
  }

  private static void await(CountDownLatch latch) {
    try {
      if (!latch.await(60, TimeUnit.SECONDS)) {
        throw new IllegalStateException("release latch timed out");
      }
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException(e);
    }
  }

  private UUID createMatter(String name) {
    UUID[] id = new UUID[1];
    inTenant(
        () ->
            transactionTemplate.executeWithoutResult(
                tx -> {
                  var project = new Project(name, "Row lock mode", memberId);
                  project.setCustomerId(customerId);
                  id[0] = projectRepository.saveAndFlush(project).getId();
                }));
    return id[0];
  }

  private ProjectStatus statusOf(UUID matterId) {
    ProjectStatus[] status = new ProjectStatus[1];
    inTenant(
        () ->
            status[0] =
                transactionTemplate.execute(
                    tx -> projectRepository.findById(matterId).orElseThrow().getStatus()));
    return status[0];
  }

  private void inTenant(Runnable action) {
    ScopedValue.where(RequestScopes.TENANT_ID, schema).run(action);
  }
}
