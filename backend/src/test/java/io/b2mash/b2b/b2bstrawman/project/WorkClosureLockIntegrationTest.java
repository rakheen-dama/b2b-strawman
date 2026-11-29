package io.b2mash.b2b.b2bstrawman.project;

import static io.b2mash.b2b.b2bstrawman.testutil.TestCustomerFactory.createActiveCustomer;
import static org.assertj.core.api.Assertions.assertThat;

import io.b2mash.b2b.b2bstrawman.TestcontainersConfiguration;
import io.b2mash.b2b.b2bstrawman.customer.CustomerRepository;
import io.b2mash.b2b.b2bstrawman.exception.InvalidStateException;
import io.b2mash.b2b.b2bstrawman.multitenancy.ActorContext;
import io.b2mash.b2b.b2bstrawman.multitenancy.RequestScopes;
import io.b2mash.b2b.b2bstrawman.provisioning.TenantProvisioningService;
import io.b2mash.b2b.b2bstrawman.settings.OrgSettingsRepository;
import io.b2mash.b2b.b2bstrawman.settings.OrgSettingsService;
import io.b2mash.b2b.b2bstrawman.task.Task;
import io.b2mash.b2b.b2bstrawman.task.TaskRepository;
import io.b2mash.b2b.b2bstrawman.task.TaskService;
import io.b2mash.b2b.b2bstrawman.testutil.TestMatterLockHelper;
import io.b2mash.b2b.b2bstrawman.testutil.TestMemberHelper;
import io.b2mash.b2b.b2bstrawman.timeentry.TimeEntryRepository;
import io.b2mash.b2b.b2bstrawman.timeentry.TimeEntryService;
import io.b2mash.b2b.b2bstrawman.verticals.legal.closure.ClosureGateFailedException;
import io.b2mash.b2b.b2bstrawman.verticals.legal.closure.MatterClosureService;
import io.b2mash.b2b.b2bstrawman.verticals.legal.closure.dto.ClosureReason;
import io.b2mash.b2b.b2bstrawman.verticals.legal.closure.dto.ClosureRequest;
import io.b2mash.b2b.b2bstrawman.verticals.legal.closure.dto.GateReportItem;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.LocalDate;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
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
 * Founder ruling 2026-11-29 race: new work and a matter closure on the same matter must not both
 * succeed on stale reads. The work guard reads the matter {@code FOR SHARE}; closure reads it
 * {@code FOR UPDATE} before re-running its gates. Whichever is second waits for the first to commit
 * and sees its outcome.
 *
 * <p>These run as an org owner on purpose: the owner's access check used to load the matter ({@code
 * findById}) before the guard, so the guard's locked read returned the stale, cached ACTIVE status
 * and the time entry landed on the just-closed matter. The access check now only asks whether the
 * matter exists, so the guard is the transaction's first load of it.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class WorkClosureLockIntegrationTest {
  private static final String ORG_ID = "org_work_closure_lock";
  private static final String OWNER = "user_work_closure_lock_owner";
  private static final long BLOCK_WAIT_MS = 15_000;

  @Autowired private MockMvc mockMvc;
  @Autowired private TenantProvisioningService provisioningService;
  @Autowired private OrgSettingsRepository orgSettingsRepository;
  @Autowired private OrgSettingsService orgSettingsService;
  @Autowired private CustomerRepository customerRepository;
  @Autowired private ProjectRepository projectRepository;
  @Autowired private TaskRepository taskRepository;
  @Autowired private TaskService taskService;
  @Autowired private TimeEntryService timeEntryService;
  @Autowired private TimeEntryRepository timeEntryRepository;
  @Autowired private MatterClosureService matterClosureService;
  @Autowired private TransactionTemplate transactionTemplate;

  @Autowired
  @Qualifier("migrationDataSource")
  private DataSource migrationDataSource;

  private String tenantSchema;
  private UUID memberId;
  private UUID customerId;

  @BeforeAll
  void setup() throws Exception {
    tenantSchema =
        provisioningService.provisionTenant(ORG_ID, "Work Closure Lock Org", null).schemaName();
    memberId =
        UUID.fromString(
            TestMemberHelper.syncMember(
                mockMvc, ORG_ID, OWNER, "work_closure_lock@test.com", "Lock Owner", "owner"));
    TestMatterLockHelper.enableModules(
        tenantSchema,
        transactionTemplate,
        orgSettingsService,
        orgSettingsRepository,
        "matter_closure");
    inTenant(
        () ->
            transactionTemplate.executeWithoutResult(
                tx ->
                    customerId =
                        customerRepository
                            .saveAndFlush(
                                createActiveCustomer(
                                    "Work Lock Client",
                                    "work_closure_lock_client@test.com",
                                    memberId))
                            .getId()));
  }

  /**
   * A task is being created (its transaction still open) when a closure without override starts:
   * the closure waits, then counts the committed open task and fails ALL_TASKS_RESOLVED.
   */
  @Test
  void closureStartedWhileATaskIsBeingCreated_waits_thenFailsTheTasksGate() throws Exception {
    UUID matterId = createMatter("Work lock: task first");
    var created = new CountDownLatch(1);
    var release = new CountDownLatch(1);

    var create =
        async(
            () ->
                transactionTemplate.execute(
                    tx -> {
                      var task =
                          taskService.createTask(
                              matterId,
                              "Draft the plea",
                              null,
                              "MEDIUM",
                              null,
                              null,
                              owner(),
                              Map.of(),
                              null,
                              null);
                      created.countDown();
                      await(release);
                      return task;
                    }));
    try {
      assertThat(created.await(30, TimeUnit.SECONDS)).isTrue();
      var close = async(() -> matterClosureService.close(matterId, closeRequest(false), memberId));

      assertThat(awaitBlockedOnLock()).as("the closure waits for the task write").isTrue();
      release.countDown();
      create.get(30, TimeUnit.SECONDS);

      var failure = failureOf(close);
      assertThat(failure).isInstanceOf(ClosureGateFailedException.class);
      assertThat(((ClosureGateFailedException) failure).getReport().gates())
          .filteredOn(g -> "ALL_TASKS_RESOLVED".equals(g.code()))
          .extracting(GateReportItem::passed)
          .containsExactly(false);
      assertThat(matterStatus(matterId)).isEqualTo(ProjectStatus.ACTIVE);
    } finally {
      release.countDown();
    }
  }

  /**
   * A matter is being closed (its transaction still open) when an owner logs time on it: the time
   * entry waits, then sees the committed CLOSED status and is refused; nothing is written.
   */
  @Test
  void timeLoggedWhileTheMatterIsBeingClosed_waits_thenIsRefused() throws Exception {
    UUID matterId = createMatter("Work lock: close first");
    UUID taskId = createTask(matterId);
    var closed = new CountDownLatch(1);
    var release = new CountDownLatch(1);

    var close =
        async(
            () ->
                transactionTemplate.execute(
                    tx -> {
                      var r = matterClosureService.close(matterId, closeRequest(true), memberId);
                      closed.countDown();
                      await(release);
                      return r;
                    }));
    try {
      assertThat(closed.await(30, TimeUnit.SECONDS)).isTrue();
      var log =
          async(
              () ->
                  timeEntryService.createTimeEntry(
                      taskId, LocalDate.now(), 30, true, null, "Late work", owner()));

      assertThat(awaitBlockedOnLock()).as("the time entry waits for the closure").isTrue();
      release.countDown();
      close.get(30, TimeUnit.SECONDS);

      var failure = failureOf(log);
      assertThat(failure).isInstanceOf(InvalidStateException.class);
      assertThat(((InvalidStateException) failure).getBody().getTitle())
          .isEqualTo("Matter is closed");
      assertThat(matterStatus(matterId)).isEqualTo(ProjectStatus.CLOSED);
      assertThat(timeEntriesOn(taskId)).isZero();
    } finally {
      release.countDown();
    }
  }

  // ── helpers ──

  private ActorContext owner() {
    return new ActorContext(memberId, "owner");
  }

  private static ClosureRequest closeRequest(boolean override) {
    return new ClosureRequest(
        ClosureReason.CONCLUDED,
        "Lock test",
        false,
        false,
        override,
        override ? "Partner approved closing while work is being recorded." : null,
        false,
        false);
  }

  /** Runs {@code work} on its own thread with this tenant's request scope bound. */
  private <T> CompletableFuture<T> async(Supplier<T> work) {
    return CompletableFuture.supplyAsync(
        () ->
            ScopedValue.where(RequestScopes.TENANT_ID, tenantSchema)
                .where(RequestScopes.ORG_ID, ORG_ID)
                .where(RequestScopes.MEMBER_ID, memberId)
                .where(RequestScopes.ORG_ROLE, "owner")
                .where(RequestScopes.CAPABILITIES, Set.of("OVERRIDE_MATTER_CLOSURE"))
                .call(work::get),
        runnable -> Thread.ofPlatform().start(runnable));
  }

  private static Throwable failureOf(CompletableFuture<?> future) throws Exception {
    try {
      future.get(30, TimeUnit.SECONDS);
      return null;
    } catch (ExecutionException e) {
      return e.getCause();
    }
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

  /** True once some session is waiting on a row lock of a {@code projects} row read. */
  private boolean awaitBlockedOnLock() throws Exception {
    long deadline = System.currentTimeMillis() + BLOCK_WAIT_MS;
    while (System.currentTimeMillis() < deadline) {
      try (Connection c = migrationDataSource.getConnection();
          PreparedStatement ps =
              c.prepareStatement(
                  "SELECT count(*) FROM pg_stat_activity WHERE wait_event_type = 'Lock'"
                      + " AND state = 'active' AND query ILIKE '%projects%'");
          ResultSet rs = ps.executeQuery()) {
        rs.next();
        if (rs.getInt(1) > 0) {
          return true;
        }
      }
      Thread.sleep(50);
    }
    return false;
  }

  private UUID createMatter(String name) {
    UUID[] id = new UUID[1];
    inTenant(
        () ->
            transactionTemplate.executeWithoutResult(
                tx -> {
                  var project = new Project(name, "Work closure lock", memberId);
                  project.setCustomerId(customerId);
                  id[0] = projectRepository.saveAndFlush(project).getId();
                }));
    return id[0];
  }

  private UUID createTask(UUID matterId) {
    UUID[] id = new UUID[1];
    inTenant(
        () ->
            transactionTemplate.executeWithoutResult(
                tx ->
                    id[0] =
                        taskRepository
                            .saveAndFlush(
                                new Task(matterId, "Work", null, "MEDIUM", null, null, memberId))
                            .getId()));
    return id[0];
  }

  private ProjectStatus matterStatus(UUID matterId) {
    ProjectStatus[] status = new ProjectStatus[1];
    inTenant(
        () ->
            status[0] =
                transactionTemplate.execute(
                    tx -> projectRepository.findById(matterId).orElseThrow().getStatus()));
    return status[0];
  }

  private long timeEntriesOn(UUID taskId) {
    Long[] count = new Long[1];
    inTenant(
        () ->
            count[0] =
                transactionTemplate.execute(
                    tx -> (long) timeEntryRepository.findByTaskId(taskId).size()));
    return count[0];
  }

  private void inTenant(Runnable action) {
    ScopedValue.where(RequestScopes.TENANT_ID, tenantSchema).run(action);
  }
}
