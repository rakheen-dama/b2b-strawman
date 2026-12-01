package io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting;

import static org.assertj.core.api.Assertions.assertThat;

import io.b2mash.b2b.b2bstrawman.TestcontainersConfiguration;
import io.b2mash.b2b.b2bstrawman.exception.InvalidStateException;
import io.b2mash.b2b.b2bstrawman.exception.ResourceConflictException;
import io.b2mash.b2b.b2bstrawman.provisioning.TenantProvisioningService;
import io.b2mash.b2b.b2bstrawman.testutil.TestTrustFirm;
import io.b2mash.b2b.b2bstrawman.testutil.TrustBooksFixture;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.TrustAccountService.CreateTrustAccountRequest;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.TrustAccountService.MakePrimaryRequest;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.TrustAccountService.UpdateTrustAccountRequest;
import jakarta.persistence.EntityManager;
import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.LockSupport;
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
 * Phase 95 678A (ADR-404, HB-6, X5): two primary-flag operations at once. The first is held open
 * after it has run; the second is observed blocked by the first's backend ({@code
 * pg_blocking_pids}, scoped to this test's own session), then the first commits. The second decides
 * on what it re-reads after the lock: exactly one primary, and a 409 rather than a 500.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class MakePrimaryRaceIntegrationTest {

  @Autowired private MockMvc mockMvc;
  @Autowired private TenantProvisioningService provisioningService;
  @Autowired private TrustBooksFixture fixture;
  @Autowired private TrustAccountService trustAccountService;
  @Autowired private TransactionTemplate transactionTemplate;
  @Autowired private EntityManager entityManager;
  @Autowired private JdbcTemplate jdbc;

  @Test
  void twoTargetsFromOneStalePage_oneSucceeds_theOtherIsRefused409() throws Exception {
    var firm = firm("org_mpr_two_targets");
    var a = firm.account("A", "GENERAL", true);
    var b = firm.account("B", "GENERAL", false);
    var c = firm.account("C", "GENERAL", false);

    var race =
        race(
            firm,
            () -> trustAccountService.makePrimary(b, new MakePrimaryRequest(a)),
            () -> trustAccountService.makePrimary(c, new MakePrimaryRequest(a)));

    assertThat(race.secondBlockedOnFirst()).isTrue();
    assertConflict(race.second(), "PRIMARY_CHANGED", "The primary account has changed");
    assertThat(primaries(firm)).containsExactly("B");
    assertThat(primaryChangedAudits(firm)).isEqualTo(1);
  }

  /** Two pages that both saw no primary (null): the second is stale, not "last wins" (D-41). */
  @Test
  void twoTargetsWithNoPrimaryYet_oneSucceeds_theOtherIsRefused409() throws Exception {
    var firm = firm("org_mpr_none_yet");
    var b = firm.account("B", "GENERAL", false);
    var c = firm.account("C", "GENERAL", false);

    var race =
        race(
            firm,
            () -> trustAccountService.makePrimary(b, new MakePrimaryRequest(null)),
            () -> trustAccountService.makePrimary(c, new MakePrimaryRequest(null)));

    assertThat(race.secondBlockedOnFirst()).isTrue();
    assertConflict(race.second(), "PRIMARY_CHANGED", "The primary account has changed");
    assertThat(primaries(firm)).containsExactly("B");
    assertThat(primaryChangedAudits(firm)).isEqualTo(1);
  }

  @Test
  void theSameTargetTwice_bothSucceed_withOneAuditRow() throws Exception {
    var firm = firm("org_mpr_same_target");
    var a = firm.account("A", "GENERAL", true);
    var b = firm.account("B", "SECTION_86", false);

    var race =
        race(
            firm,
            () -> trustAccountService.makePrimary(b, new MakePrimaryRequest(a)),
            () -> trustAccountService.makePrimary(b, new MakePrimaryRequest(a)));

    assertThat(race.secondBlockedOnFirst()).isTrue();
    assertThat(race.second()).isNull();
    assertThat(primaries(firm)).containsExactly("B");
    assertThat(primaryChangedAudits(firm)).isEqualTo(1);
  }

  @Test
  void twoFirstAccountsAtOnce_bothAreCreated_oneIsPrimary() throws Exception {
    var firm = firm("org_mpr_first_creates");

    var race =
        race(
            firm,
            () -> trustAccountService.createTrustAccount(request("First", null)),
            () -> trustAccountService.createTrustAccount(request("Second", null)));

    assertThat(race.secondBlockedOnFirst()).isTrue();
    assertThat(race.second()).isNull();
    assertThat(primaries(firm)).containsExactly("First");
    assertThat(accounts(firm)).isEqualTo(2);

    // An explicit primary racing an explicit primary: 409, not a unique-index 500
    var other = firm("org_mpr_first_explicit");
    var explicit =
        race(
            other,
            () -> trustAccountService.createTrustAccount(request("First", true)),
            () -> trustAccountService.createTrustAccount(request("Second", true)));
    assertConflict(
        explicit.second(), "PRIMARY_EXISTS", "This firm already has a primary trust account");
    assertThat(primaries(other)).containsExactly("First");
    assertThat(accounts(other)).isEqualTo(1);
  }

  @Test
  void makePrimaryOfAnAccountBeingClosed_isRefused_andAClosingPrimaryCountsANewAccount()
      throws Exception {
    var firm = firm("org_mpr_close");
    var a = firm.account("A", "GENERAL", true);
    var b = firm.account("B", "GENERAL", false);

    var race =
        race(
            firm,
            () -> trustAccountService.closeTrustAccount(b),
            () -> trustAccountService.makePrimary(b, new MakePrimaryRequest(a)));
    assertThat(race.secondBlockedOnFirst()).isTrue();
    assertThat(race.second())
        .isInstanceOfSatisfying(
            InvalidStateException.class,
            e -> assertThat(e.getBody().getTitle()).isEqualTo("A closed account can't be primary"));
    assertThat(primaries(firm)).containsExactly("A");

    // C and D open; D is being created while the close of primary A, which saw only C, waits
    firm.account("C", "GENERAL", false);
    var closing =
        race(
            firm,
            () -> trustAccountService.createTrustAccount(request("D", null)),
            () -> trustAccountService.closeTrustAccount(a));
    assertThat(closing.secondBlockedOnFirst()).isTrue();
    assertConflict(
        closing.second(), "PRIMARY_NEEDS_SUCCESSOR", "Choose a new primary account first");
    assertThat(primaries(firm)).containsExactly("A");
  }

  /**
   * Clearing the old primary rewrites its whole row, so it is read under its own lock: an edit of
   * the old primary committed while make-primary waits for it is not overwritten.
   */
  @Test
  void anEditOfTheOldPrimaryCommittedMeanwhile_isKept() throws Exception {
    var firm = firm("org_mpr_edit");
    var a = firm.account("A", "GENERAL", true);
    var b = firm.account("B", "GENERAL", false);

    var race =
        race(
            firm,
            () ->
                trustAccountService.updateTrustAccount(
                    a,
                    new UpdateTrustAccountRequest(
                        "A renamed", null, null, null, null, null, null, null)),
            () -> trustAccountService.makePrimary(b, new MakePrimaryRequest(a)));

    assertThat(race.secondBlockedOnFirst()).isTrue();
    assertThat(race.second()).isNull();
    assertThat(primaries(firm)).containsExactly("B");
    assertThat(
            jdbc.queryForObject(
                "SELECT account_name FROM \"%s\".trust_accounts WHERE id = ?"
                    .formatted(firm.schema()),
                String.class,
                a))
        .isEqualTo("A renamed");
  }

  // --- helpers ---

  private TestTrustFirm firm(String orgId) throws Exception {
    return TestTrustFirm.provision(mockMvc, provisioningService, fixture, orgId);
  }

  private static CreateTrustAccountRequest request(String name, Boolean isPrimary) {
    return new CreateTrustAccountRequest(
        name,
        "First National Bank",
        "250655",
        "62000004821",
        "GENERAL",
        isPrimary,
        false,
        null,
        LocalDate.of(2026, 1, 1),
        null);
  }

  private static void assertConflict(Throwable failure, String code, String title) {
    assertThat(failure)
        .isInstanceOfSatisfying(
            ResourceConflictException.class,
            e -> {
              assertThat(e.getBody().getStatus()).isEqualTo(409);
              assertThat(e.getBody().getTitle()).isEqualTo(title);
              assertThat(e.getBody().getProperties()).containsEntry("code", code);
            });
  }

  private List<String> primaries(TestTrustFirm firm) {
    return jdbc.queryForList(
        "SELECT account_name FROM \"%s\".trust_accounts WHERE is_primary".formatted(firm.schema()),
        String.class);
  }

  private long accounts(TestTrustFirm firm) {
    return count("SELECT count(*) FROM \"%s\".trust_accounts".formatted(firm.schema()));
  }

  private long primaryChangedAudits(TestTrustFirm firm) {
    return count(
        ("SELECT count(*) FROM \"%s\".audit_events"
                + " WHERE event_type = 'trust_account.primary_changed'")
            .formatted(firm.schema()));
  }

  private long count(String sql) {
    Long n = jdbc.queryForObject(sql, Long.class);
    return n == null ? 0 : n;
  }

  /** The second operation's failure (null = succeeded) and whether it was seen blocked. */
  private record RaceOutcome(Throwable second, boolean secondBlockedOnFirst) {}

  /**
   * Runs {@code first} in a transaction held open after it returns, starts {@code second} on
   * another thread, waits (bounded) until it is blocked by {@code first}'s backend or has finished,
   * then commits {@code first}, which must succeed.
   */
  private RaceOutcome race(TestTrustFirm firm, Runnable first, Runnable second) throws Exception {
    var books = fixture.tenant(firm.schema(), firm.orgId(), firm.ownerId());
    var firstDone = new CountDownLatch(1);
    var releaseFirst = new CountDownLatch(1);
    var firstError = new AtomicReference<Throwable>();
    var secondError = new AtomicReference<Throwable>();
    var secondFinished = new AtomicBoolean(false);
    var firstPid = new AtomicInteger();
    Thread firstThread =
        Thread.ofPlatform()
            .start(
                () -> {
                  try {
                    books.as(
                        firm.ownerId(),
                        () ->
                            transactionTemplate.executeWithoutResult(
                                tx -> {
                                  first.run();
                                  firstPid.set(
                                      ((Number)
                                              entityManager
                                                  .createNativeQuery("SELECT pg_backend_pid()")
                                                  .getSingleResult())
                                          .intValue());
                                  firstDone.countDown();
                                  await(releaseFirst);
                                }));
                  } catch (Throwable t) {
                    firstError.set(t);
                    firstDone.countDown();
                  }
                });
    assertThat(firstDone.await(30, TimeUnit.SECONDS)).isTrue();
    assertThat(firstError.get()).as("the first operation").isNull();

    Thread secondThread =
        Thread.ofPlatform()
            .start(
                () -> {
                  try {
                    books.as(firm.ownerId(), second);
                  } catch (Throwable t) {
                    secondError.set(t);
                  } finally {
                    secondFinished.set(true);
                  }
                });
    boolean blocked;
    try {
      blocked = awaitBlockedByOrFinished(firstPid.get(), secondFinished);
    } finally {
      releaseFirst.countDown();
      join(firstThread);
      join(secondThread);
    }
    assertThat(firstError.get()).as("the first operation's commit").isNull();
    return new RaceOutcome(secondError.get(), blocked);
  }

  /** True once a backend is blocked by {@code holderPid}; false if the waiter finished first. */
  private boolean awaitBlockedByOrFinished(int holderPid, AtomicBoolean waiterFinished) {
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
    throw new AssertionError("the second operation neither blocked nor finished within 30 s");
  }

  private static void join(Thread thread) throws InterruptedException {
    thread.join(60_000);
    assertThat(thread.isAlive()).as("thread finished within 60 s").isFalse();
  }

  private static void await(CountDownLatch latch) {
    try {
      latch.await(60, TimeUnit.SECONDS);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }
}
