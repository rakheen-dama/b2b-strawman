package io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.transaction;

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
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.TrustAccount;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.TrustAccountRepository;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.TrustAccountType;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.transaction.TrustTransactionService.RecordDepositRequest;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.Clock;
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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The race the closed-matter trust lock closes (founder ruling 2026-11-29): a deposit and a matter
 * closure on the same matter must not both succeed on stale reads. Otherwise the closure's
 * TRUST_BALANCE_ZERO gate reads R0 before the deposit commits and the matter closes holding money
 * without an override — or a deposit lands on a matter that has just closed.
 *
 * <p>A trust posting reads the matter {@code FOR KEY SHARE} ({@code ProjectLifecycleGuard
 * .requireNotClosed}, through {@code TrustPostingService.requireMatterOpen}); the closure reads it
 * {@code FOR UPDATE} before it re-runs its gates. Whichever transaction is second waits for the
 * first to commit and then sees its outcome. Each test holds the first transaction open (latch),
 * waits until the second is observed blocked on a lock in {@code pg_stat_activity}, then lets the
 * first commit. Without the locks the second never blocks and the wait times out.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class TrustClosureLockIntegrationTest {
  private static final String ORG_ID = "org_trust_closure_lock";
  private static final String OWNER = "user_trust_closure_lock_owner";
  private static final long BLOCK_WAIT_MS = 15_000;

  @Autowired private MockMvc mockMvc;
  @Autowired private TenantProvisioningService provisioningService;
  @Autowired private OrgSettingsRepository orgSettingsRepository;
  @Autowired private OrgSettingsService orgSettingsService;
  @Autowired private CustomerRepository customerRepository;
  @Autowired private ProjectRepository projectRepository;
  @Autowired private TrustAccountRepository trustAccountRepository;
  @Autowired private TrustTransactionService transactionService;
  @Autowired private MatterClosureService matterClosureService;
  @Autowired private TransactionTemplate transactionTemplate;
  @Autowired private JdbcTemplate jdbc;
  @Autowired private Clock clock;

  @Autowired
  @Qualifier("migrationDataSource")
  private DataSource migrationDataSource;

  private String tenantSchema;
  private UUID memberId;
  private UUID customerId;
  private UUID trustAccountId;
  private int counter = 0;

  @BeforeAll
  void setup() throws Exception {
    tenantSchema =
        provisioningService
            .provisionTenant(ORG_ID, "Trust Closure Lock Org", "legal-za")
            .schemaName();
    memberId =
        UUID.fromString(
            TestMemberHelper.syncMember(
                mockMvc, ORG_ID, OWNER, "trust_closure_lock@test.com", "Lock Owner", "owner"));
    inTenant(
        () ->
            transactionTemplate.executeWithoutResult(
                tx -> {
                  var settings = orgSettingsService.getOrCreateForCurrentTenant();
                  settings.setEnabledModules(List.of("trust_accounting", "matter_closure"));
                  orgSettingsRepository.save(settings);
                  customerId =
                      customerRepository
                          .saveAndFlush(
                              createActiveCustomer(
                                  "Trust Lock Client",
                                  "trust_closure_lock_client@test.com",
                                  memberId))
                          .getId();
                  trustAccountId =
                      trustAccountRepository
                          .saveAndFlush(
                              new TrustAccount(
                                  "Trust Closure Lock",
                                  "Test Bank",
                                  "250655",
                                  "6200-000-TCLK",
                                  TrustAccountType.GENERAL,
                                  true,
                                  false,
                                  null,
                                  LocalDate.of(2025, 1, 1),
                                  "Closure lock tests"))
                          .getId();
                }));
  }

  /**
   * A deposit is being recorded (its transaction still open) when a closure without override starts
   * on its matter: the closure waits, then reads the committed deposit and fails
   * TRUST_BALANCE_ZERO. The matter stays ACTIVE.
   *
   * <p>Re-checked under the KEY SHARE guard (PR #1911): the deposit's row is already written at the
   * latch (a query after its save auto-flushes the persistence context), so its foreign key holds
   * the matter {@code FOR KEY SHARE} as well as the guard. With the guard's lock removed this order
   * still passes
   * (qa_cycle/evidence/closed-matter-guard-key-share/raw/probe-guard-without-lock.txt): it proves
   * the closure waits for an open deposit, not the guard itself. The reverse order (below) fails
   * without the guard's lock and is the one that proves it.
   */
  @Test
  void closureStartedWhileADepositIsBeingRecorded_waits_thenFailsTheTrustBalanceGate()
      throws Exception {
    UUID matterId = createMatter("Trust lock: deposit first");
    var recorded = new CountDownLatch(1);
    var release = new CountDownLatch(1);

    var deposit =
        async(
            () ->
                transactionTemplate.execute(
                    tx -> {
                      var r = transactionService.recordDeposit(trustAccountId, deposit(matterId));
                      recorded.countDown();
                      await(release);
                      return r;
                    }));
    try {
      assertThat(recorded.await(30, TimeUnit.SECONDS)).isTrue();
      var close = async(() -> matterClosureService.close(matterId, closeRequest(false), memberId));

      assertThat(awaitBlockedOnLock()).as("the closure waits for the deposit").isTrue();
      release.countDown();
      deposit.get(30, TimeUnit.SECONDS);

      var failure = failureOf(close);
      assertThat(failure).isInstanceOf(ClosureGateFailedException.class);
      assertThat(((ClosureGateFailedException) failure).getReport().gates())
          .filteredOn(g -> "TRUST_BALANCE_ZERO".equals(g.code()))
          .extracting(GateReportItem::passed)
          .containsExactly(false);
      assertThat(matterStatus(matterId)).isEqualTo(ProjectStatus.ACTIVE);
      assertThat(rowsOn(matterId)).isEqualTo(1);
    } finally {
      release.countDown();
    }
  }

  /**
   * A matter is being closed (its transaction still open) when a deposit is recorded on it: the
   * deposit waits, then sees the committed CLOSED status and is refused; nothing is posted.
   */
  @Test
  void depositRecordedWhileTheMatterIsBeingClosed_waits_thenIsRefused() throws Exception {
    UUID matterId = createMatter("Trust lock: close first");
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
      var deposit =
          async(() -> transactionService.recordDeposit(trustAccountId, deposit(matterId)));

      assertThat(awaitBlockedOnLock()).as("the deposit waits for the closure").isTrue();
      release.countDown();
      close.get(30, TimeUnit.SECONDS);

      var failure = failureOf(deposit);
      assertThat(failure).isInstanceOf(InvalidStateException.class);
      assertThat(((InvalidStateException) failure).getBody().getTitle())
          .isEqualTo("Matter is closed");
      assertThat(matterStatus(matterId)).isEqualTo(ProjectStatus.CLOSED);
      assertThat(rowsOn(matterId)).isZero();
    } finally {
      release.countDown();
    }
  }

  // ── helpers ──

  private RecordDepositRequest deposit(UUID matterId) {
    return new RecordDepositRequest(
        customerId,
        matterId,
        new BigDecimal("500.00"),
        "TCLK-" + (++counter),
        "Closure lock deposit",
        LocalDate.now(clock));
  }

  /**
   * Without override the closure must pass every gate, TRUST_BALANCE_ZERO included; with it (the
   * matter has no fee note, so FINAL_BILL_ISSUED fails) it closes whatever the gates say.
   */
  private static ClosureRequest closeRequest(boolean override) {
    return new ClosureRequest(
        ClosureReason.CONCLUDED,
        "Lock test",
        false,
        false,
        override,
        override ? "Partner approved closing while trust money is being recorded." : null,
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
                .where(
                    RequestScopes.CAPABILITIES,
                    Set.of("MANAGE_TRUST", "VIEW_TRUST", "OVERRIDE_MATTER_CLOSURE"))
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
                  var project = new Project(name, "Trust closure lock", memberId);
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

  private long rowsOn(UUID matterId) {
    Long n =
        jdbc.queryForObject(
            "SELECT count(*) FROM \"%s\".trust_transactions WHERE project_id = ?"
                .formatted(tenantSchema),
            Long.class,
            matterId);
    return n == null ? 0 : n;
  }

  private void inTenant(Runnable action) {
    ScopedValue.where(RequestScopes.TENANT_ID, tenantSchema).run(action);
  }
}
