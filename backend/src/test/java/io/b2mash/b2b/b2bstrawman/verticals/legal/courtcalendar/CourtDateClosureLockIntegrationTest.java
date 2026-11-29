package io.b2mash.b2b.b2bstrawman.verticals.legal.courtcalendar;

import static io.b2mash.b2b.b2bstrawman.testutil.TestCustomerFactory.createActiveCustomer;
import static org.assertj.core.api.Assertions.assertThat;

import io.b2mash.b2b.b2bstrawman.TestcontainersConfiguration;
import io.b2mash.b2b.b2bstrawman.customer.CustomerRepository;
import io.b2mash.b2b.b2bstrawman.exception.InvalidStateException;
import io.b2mash.b2b.b2bstrawman.multitenancy.RequestScopes;
import io.b2mash.b2b.b2bstrawman.project.Project;
import io.b2mash.b2b.b2bstrawman.project.ProjectRepository;
import io.b2mash.b2b.b2bstrawman.project.ProjectStatus;
import io.b2mash.b2b.b2bstrawman.provisioning.TenantProvisioningService;
import io.b2mash.b2b.b2bstrawman.settings.OrgSettingsRepository;
import io.b2mash.b2b.b2bstrawman.settings.OrgSettingsService;
import io.b2mash.b2b.b2bstrawman.testutil.TestMemberHelper;
import io.b2mash.b2b.b2bstrawman.verticals.legal.closure.ClosureGateFailedException;
import io.b2mash.b2b.b2bstrawman.verticals.legal.closure.MatterClosureService;
import io.b2mash.b2b.b2bstrawman.verticals.legal.closure.dto.ClosureReason;
import io.b2mash.b2b.b2bstrawman.verticals.legal.closure.dto.ClosureRequest;
import io.b2mash.b2b.b2bstrawman.verticals.legal.closure.dto.GateReportItem;
import io.b2mash.b2b.b2bstrawman.verticals.legal.courtcalendar.CourtCalendarService.CreateCourtDateRequest;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.LocalDate;
import java.util.List;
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
 * D-135(b) race (CodeRabbit, PR #1908): a court-date write and a matter closure on the same matter
 * must not both succeed on stale reads — otherwise a matter closes WITHOUT an override while a
 * future hearing is still SCHEDULED (the {@code NO_OPEN_COURT_DATES} gate counted before the
 * hearing committed), or a court date lands on a matter that has just closed.
 *
 * <p>The court-date guard reads the matter {@code FOR KEY SHARE}; the closure locks it {@code FOR
 * UPDATE} before it re-runs the gates. Whichever transaction is second waits for the first to
 * commit and then sees its outcome. Each test holds the first transaction open (latch), waits until
 * the second is observed blocked on a lock in {@code pg_stat_activity}, then lets the first commit.
 * Without the locks the second never blocks and the wait times out.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class CourtDateClosureLockIntegrationTest {
  private static final String ORG_ID = "org_court_closure_lock";
  private static final String OWNER = "user_court_closure_lock_owner";
  private static final long BLOCK_WAIT_MS = 15_000;

  @Autowired private MockMvc mockMvc;
  @Autowired private TenantProvisioningService provisioningService;
  @Autowired private OrgSettingsRepository orgSettingsRepository;
  @Autowired private OrgSettingsService orgSettingsService;
  @Autowired private CustomerRepository customerRepository;
  @Autowired private ProjectRepository projectRepository;
  @Autowired private CourtDateRepository courtDateRepository;
  @Autowired private CourtCalendarService courtCalendarService;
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
        provisioningService.provisionTenant(ORG_ID, "Court Closure Lock Org", null).schemaName();
    memberId =
        UUID.fromString(
            TestMemberHelper.syncMember(
                mockMvc, ORG_ID, OWNER, "court_closure_lock@test.com", "Lock Owner", "owner"));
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
                                  "Lock Client", "court_closure_lock_client@test.com", memberId))
                          .getId();
                }));
  }

  /**
   * A court date is being created (its transaction still open) when a closure without override
   * starts: the closure waits, then counts the committed hearing and fails NO_OPEN_COURT_DATES.
   */
  @Test
  void closureStartedWhileACourtDateIsBeingCreated_waits_thenFailsTheOpenCourtDatesGate()
      throws Exception {
    UUID matterId = createMatter("Lock: create first");
    var created = new CountDownLatch(1);
    var release = new CountDownLatch(1);

    var create =
        async(
            () ->
                transactionTemplate.execute(
                    tx -> {
                      var cd = courtCalendarService.createCourtDate(hearing(matterId), memberId);
                      created.countDown();
                      await(release);
                      return cd;
                    }));
    try {
      assertThat(created.await(30, TimeUnit.SECONDS)).isTrue();
      var close = async(() -> matterClosureService.close(matterId, closeRequest(false), memberId));

      assertThat(awaitBlockedOnLock()).as("the closure waits for the court-date write").isTrue();
      release.countDown();
      create.get(30, TimeUnit.SECONDS);

      var failure = failureOf(close);
      assertThat(failure).isInstanceOf(ClosureGateFailedException.class);
      assertThat(((ClosureGateFailedException) failure).getReport().gates())
          .filteredOn(g -> "NO_OPEN_COURT_DATES".equals(g.code()))
          .extracting(GateReportItem::passed)
          .containsExactly(false);
      assertThat(matterStatus(matterId)).isEqualTo(ProjectStatus.ACTIVE);
    } finally {
      release.countDown();
    }
  }

  /**
   * A matter is being closed (its transaction still open) when a court date is created on it: the
   * create waits, then sees the committed CLOSED status and is refused; nothing is written.
   */
  @Test
  void courtDateCreatedWhileTheMatterIsBeingClosed_waits_thenIsRefused() throws Exception {
    UUID matterId = createMatter("Lock: close first");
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
      var create = async(() -> courtCalendarService.createCourtDate(hearing(matterId), memberId));

      assertThat(awaitBlockedOnLock()).as("the court-date write waits for the closure").isTrue();
      release.countDown();
      close.get(30, TimeUnit.SECONDS);

      var failure = failureOf(create);
      assertThat(failure).isInstanceOf(InvalidStateException.class);
      assertThat(((InvalidStateException) failure).getBody().getTitle())
          .isEqualTo("Matter is closed");
      assertThat(matterStatus(matterId)).isEqualTo(ProjectStatus.CLOSED);
      assertThat(courtDatesOn(matterId)).isZero();
    } finally {
      release.countDown();
    }
  }

  // ── helpers ──

  private CreateCourtDateRequest hearing(UUID matterId) {
    return new CreateCourtDateRequest(
        matterId, "HEARING", LocalDate.now().plusDays(10), null, "Lock Court", null, null, null, 7);
  }

  private static ClosureRequest closeRequest(boolean override) {
    return new ClosureRequest(
        ClosureReason.CONCLUDED,
        "Lock test",
        false,
        false,
        override,
        override ? "Partner approved closing while a hearing is being scheduled." : null,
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
                  var project = new Project(name, "Closure lock", memberId);
                  project.setCustomerId(customerId);
                  id[0] = projectRepository.saveAndFlush(project).getId();
                }));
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

  private long courtDatesOn(UUID matterId) {
    Long[] count = new Long[1];
    inTenant(
        () ->
            count[0] =
                transactionTemplate.execute(
                    tx ->
                        (long)
                            courtDateRepository
                                .findByProjectIdOrderByScheduledDateAsc(matterId)
                                .size()));
    return count[0];
  }

  private void inTenant(Runnable action) {
    ScopedValue.where(RequestScopes.TENANT_ID, tenantSchema).run(action);
  }
}
