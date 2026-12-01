package io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.transaction;

import static org.assertj.core.api.Assertions.assertThat;

import com.zaxxer.hikari.HikariDataSource;
import io.b2mash.b2b.b2bstrawman.TestcontainersConfiguration;
import io.b2mash.b2b.b2bstrawman.exception.InvalidStateException;
import io.b2mash.b2b.b2bstrawman.exception.ResourceConflictException;
import io.b2mash.b2b.b2bstrawman.provisioning.TenantProvisioningService;
import io.b2mash.b2b.b2bstrawman.testutil.TestMemberHelper;
import io.b2mash.b2b.b2bstrawman.testutil.TrustBooksFixture;
import io.b2mash.b2b.b2bstrawman.testutil.TrustBooksHarness.Expected;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.TrustAccountService;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.transaction.TrustTransactionService.RecordDepositRequest;
import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.DriverManager;
import java.time.LocalDate;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.LockSupport;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Phase 95 slice 678A (task 678.3, FD-14, ADR-404, HB-4): no money lands on a closed trust account.
 * A posting reads the account's status unlocked at its start and takes the posting lock ({@code FOR
 * SHARE}) only when it stamps {@code posted_at}; a close that commits in between must still refuse
 * it — the status is read again under the lock. Every matter stays open throughout, so the refusal
 * seen is the account's (D-2).
 *
 * <p>Each wait is observed in {@code pg_blocking_pids} against this test's own sessions, never a
 * sleep. The class ends {@code assertFirmBalanced}.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class CloseVersusPostingRaceIntegrationTest {

  private static final String ORG_ID = "org_close_vs_posting_race";
  private static final String CLOSED = "Trust account is closed";

  @Autowired private MockMvc mockMvc;
  @Autowired private TenantProvisioningService provisioningService;
  @Autowired private TrustBooksFixture fixture;
  @Autowired private TrustAccountService trustAccountService;
  @Autowired private TrustTransactionService transactionService;
  @Autowired private TransactionTemplate transactionTemplate;
  @Autowired private EntityManager entityManager;
  @Autowired private JdbcTemplate jdbc;
  @Autowired private DataSource dataSource;

  private TrustBooksFixture.Tenant books;
  private UUID ownerId;
  private UUID approverId;

  @BeforeAll
  void setup() throws Exception {
    var schema =
        provisioningService.provisionTenant(ORG_ID, "Close Versus Posting Org", null).schemaName();
    ownerId =
        UUID.fromString(
            TestMemberHelper.syncMember(
                mockMvc, ORG_ID, "user_cvp_owner", "cvp_owner@test.com", "Cvp Owner", "owner"));
    approverId =
        UUID.fromString(
            TestMemberHelper.syncMember(
                mockMvc,
                ORG_ID,
                "user_cvp_approver",
                "cvp_approver@test.com",
                "Cvp Approver",
                "admin"));
    fixture.enableTrustModule(schema);
    books = fixture.tenant(schema, ORG_ID, ownerId);
  }

  @AfterAll
  void booksBalanceFirmWide() {
    books.assertFirmBalanced();
  }

  /**
   * (a) A deposit passes its unlocked status read, then waits for its client's lock anchor (held by
   * the gate). The account, at zero, is closed and the close commits; the gate is released. The
   * deposit is refused under its posting lock and nothing is posted.
   */
  @Test
  void aDepositWhoseStatusReadPrecedesACommittedClose_isRefusedUnderThePostingLock()
      throws Exception {
    var account = books.freshAccount(false);
    var client = accountAtZeroWithAnAnchor(account);

    var failure =
        gatedDeposit(
            account,
            client,
            "CVP-A",
            () -> books.as(ownerId, () -> trustAccountService.closeTrustAccount(account)));

    assertThat(statusOf(account)).isEqualTo("CLOSED");
    assertThat(failure)
        .as("the deposit that reached its posting lock after the close")
        .isInstanceOfSatisfying(
            InvalidStateException.class,
            e -> {
              assertThat(e.getBody().getStatus()).isEqualTo(400);
              assertThat(e.getBody().getTitle()).isEqualTo("Cannot record deposit");
              assertThat(e.getBody().getDetail()).isEqualTo(CLOSED);
            });
    assertThat(rowsWithReference(account, "CVP-A")).isZero();
    assertThat(cashbook(account)).isEqualByComparingTo("0");
  }

  /**
   * (b) A payment raised before the close is not approved after it; it can still be rejected. The
   * account is put to CLOSED straight in the table: with money on it neither the former guard nor
   * the present one lets the service close it, and at zero the approval is refused earlier by the
   * cover checks — so this is the account closed before the guard existed (R-2).
   */
  @Test
  void anApprovalOfAPaymentRaisedBeforeTheClose_isRefused_andCanStillBeRejected() {
    var account = books.freshAccount(false);
    var client = books.newClient("approve after close");
    books.deposit(account, client, "100.00");
    var payment = books.requestPayment(account, client, "40.00");
    jdbc.update(
        "UPDATE \"%s\".trust_accounts SET status = 'CLOSED', closed_date = ? WHERE id = ?"
            .formatted(books.schema()),
        books.today(),
        account);

    books.assertApprovalRefused(account, payment, approverId, "Cannot approve transaction", CLOSED);

    assertThat(books.statusOf(payment)).isEqualTo("AWAITING_APPROVAL");
    books.reject(account, payment, approverId);
  }

  /** (c) Control: with no close the same gated deposit posts once the gate is released. */
  @Test
  void control_theSameGatedDeposit_postsWhenTheAccountStaysOpen() throws Exception {
    var account = books.freshAccount(false);
    var client = accountAtZeroWithAnAnchor(account);

    var failure = gatedDeposit(account, client, "CVP-C", () -> {});

    assertThat(failure).isNull();
    assertThat(statusOf(account)).isEqualTo("ACTIVE");
    assertThat(rowsWithReference(account, "CVP-C")).isEqualTo(1);
    assertThat(cashbook(account)).isEqualByComparingTo("55.00");
  }

  /**
   * (d) The other order: a deposit that has stamped {@code posted_at} (its {@code FOR SHARE} held
   * to commit) makes the close wait; the close then sees the committed money and is refused.
   */
  @Test
  void aCloseStartedWhileADepositIsBeingRecorded_waits_thenSeesTheMoney() throws Exception {
    var account = books.freshAccount(false);
    var client = books.newClient("close waits");
    var posted = new CountDownLatch(1);
    var release = new CountDownLatch(1);
    var depositPid = new AtomicInteger();
    var depositError = new AtomicReference<Throwable>();
    var closeError = new AtomicReference<Throwable>();
    var closeFinished = new AtomicBoolean(false);

    Thread deposit =
        Thread.ofPlatform()
            .start(
                () ->
                    capture(
                        () ->
                            transactionTemplate.executeWithoutResult(
                                tx -> {
                                  transactionService.recordDeposit(
                                      account, depositOf(client, "CVP-D"));
                                  depositPid.set(
                                      ((Number)
                                              entityManager
                                                  .createNativeQuery("SELECT pg_backend_pid()")
                                                  .getSingleResult())
                                          .intValue());
                                  posted.countDown();
                                  await(release);
                                }),
                        depositError,
                        new AtomicBoolean()));
    Thread close = null;
    try {
      assertThat(posted.await(30, TimeUnit.SECONDS)).isTrue();
      close =
          Thread.ofPlatform()
              .start(
                  () ->
                      capture(
                          () -> trustAccountService.closeTrustAccount(account),
                          closeError,
                          closeFinished));
      assertThat(awaitBlockedBy(depositPid.get(), closeFinished))
          .as("the close waits for the deposit's posting lock")
          .isTrue();
    } finally {
      release.countDown();
      join(deposit);
      if (close != null) {
        join(close);
      }
    }

    assertThat(depositError.get()).isNull();
    assertThat(closeError.get())
        .isInstanceOfSatisfying(
            ResourceConflictException.class,
            e -> assertThat(e.getBody().getProperties()).containsEntry("code", "CLOSE_BLOCKED"));
    assertThat(statusOf(account)).isEqualTo("ACTIVE");
    assertThat(cashbook(account)).isEqualByComparingTo("55.00");
  }

  // ── helpers ──

  /** A deposit of R100 paid out again: the account is at zero and the client's anchor exists. */
  private TrustBooksFixture.Client accountAtZeroWithAnAnchor(UUID account) {
    var client = books.newClient("close race");
    books.deposit(account, client, "100.00");
    var payment = books.requestPayment(account, client, "100.00");
    books.approve(account, payment, approverId, Expected.cashbookAndClient("-100.00"));
    return client;
  }

  /**
   * Holds the client's lock anchor {@code FOR NO KEY UPDATE} on a connection outside the pool,
   * starts a R55 deposit and waits until it is blocked by the gate — past its unlocked status read
   * and its matter's key share — runs {@code meanwhile} on this thread (committed), releases the
   * gate and returns the deposit's failure (null = posted).
   */
  private Throwable gatedDeposit(
      UUID account, TrustBooksFixture.Client client, String reference, Runnable meanwhile)
      throws Exception {
    var error = new AtomicReference<Throwable>();
    var finished = new AtomicBoolean(false);
    Thread deposit = null;
    var pool = dataSource.unwrap(HikariDataSource.class);
    try (Connection gate =
        DriverManager.getConnection(pool.getJdbcUrl(), pool.getUsername(), pool.getPassword())) {
      gate.setAutoCommit(false);
      int gatePid;
      try (var st = gate.createStatement();
          var rs = st.executeQuery("SELECT pg_backend_pid()")) {
        rs.next();
        gatePid = rs.getInt(1);
      }
      try (var ps =
          gate.prepareStatement(
              ("SELECT id FROM \"%s\".client_ledger_cards WHERE trust_account_id = ?"
                      + " AND customer_id = ? FOR NO KEY UPDATE")
                  .formatted(books.schema()))) {
        ps.setObject(1, account);
        ps.setObject(2, client.id());
        try (var rs = ps.executeQuery()) {
          assertThat(rs.next()).as("the client's lock anchor").isTrue();
        }
      }
      try {
        deposit =
            Thread.ofPlatform()
                .start(
                    () ->
                        capture(
                            () ->
                                transactionService.recordDeposit(
                                    account, depositOf(client, reference)),
                            error,
                            finished));
        assertThat(awaitBlockedBy(gatePid, finished)).as("the deposit waits on the gate").isTrue();
        meanwhile.run();
      } finally {
        gate.rollback();
      }
    } finally {
      if (deposit != null) {
        join(deposit);
      }
    }
    return error.get();
  }

  private RecordDepositRequest depositOf(TrustBooksFixture.Client client, String reference) {
    return new RecordDepositRequest(
        client.id(),
        client.matter(),
        new BigDecimal("55.00"),
        reference,
        "Close race deposit",
        LocalDate.of(2026, 3, 2));
  }

  private void capture(Runnable action, AtomicReference<Throwable> error, AtomicBoolean finished) {
    try {
      books.as(ownerId, action);
    } catch (Throwable t) {
      error.set(t);
    } finally {
      finished.set(true);
    }
  }

  /** True once a backend is blocked by {@code holderPid}; false if the waiter finished first. */
  private boolean awaitBlockedBy(int holderPid, AtomicBoolean waiterFinished) {
    long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
    while (System.nanoTime() < deadline) {
      Long blocked =
          jdbc.queryForObject(
              "SELECT count(*) FROM pg_stat_activity WHERE ? = ANY(pg_blocking_pids(pid))",
              Long.class,
              holderPid);
      if (blocked != null && blocked > 0) {
        return true;
      }
      if (waiterFinished.get()) {
        return false;
      }
      LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(10)); // poll interval
    }
    throw new AssertionError("neither blocked nor finished within 30 s");
  }

  private static void join(Thread thread) throws InterruptedException {
    thread.join(60_000);
    assertThat(thread.isAlive()).as("thread finished within 60 s").isFalse();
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

  private String statusOf(UUID account) {
    return jdbc.queryForObject(
        "SELECT status FROM \"%s\".trust_accounts WHERE id = ?".formatted(books.schema()),
        String.class,
        account);
  }

  private long rowsWithReference(UUID account, String reference) {
    Long n =
        jdbc.queryForObject(
            ("SELECT count(*) FROM \"%s\".trust_transactions WHERE trust_account_id = ?"
                    + " AND reference = ?")
                .formatted(books.schema()),
            Long.class,
            account,
            reference);
    return n == null ? 0 : n;
  }

  private BigDecimal cashbook(UUID account) {
    return jdbc.queryForObject(
        ("SELECT COALESCE(SUM(cashbook_effect), 0) FROM \"%s\".trust_transactions"
                + " WHERE trust_account_id = ? AND posted_at IS NOT NULL")
            .formatted(books.schema()),
        BigDecimal.class,
        account);
  }
}
