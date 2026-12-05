package io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting;

import jakarta.persistence.LockModeType;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface TrustAccountRepository extends JpaRepository<TrustAccount, UUID> {

  List<TrustAccount> findByStatus(TrustAccountStatus status);

  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("SELECT t FROM TrustAccount t WHERE t.id = :id")
  Optional<TrustAccount> findByIdForUpdate(@Param("id") UUID id);

  /**
   * The posting lock (650A, F-1): {@code SELECT … FOR SHARE} on the account row, taken by {@code
   * TrustPostingService} immediately before it stamps a row's {@code posted_at}. Postings share it
   * with each other; it conflicts with the {@link #findByIdForUpdate} lock the Rule 54.15 list
   * takes before it reads the books, so a posting either commits before the list reads (and is in
   * it) or stamps {@code posted_at} after the list's {@code locked_at} (and is shown against it).
   */
  @Lock(LockModeType.PESSIMISTIC_READ)
  @Query("SELECT t FROM TrustAccount t WHERE t.id = :id")
  Optional<TrustAccount> findByIdForShare(@Param("id") UUID id);

  /**
   * Phase 93 (657A): the account's take-on cutover date; empty when it was never taken on. A JPQL
   * scalar — always read from the database, never from a managed (possibly stale) {@code
   * TrustAccount} — so {@code TrustPostingService} reads it after taking the posting lock.
   */
  @Query("SELECT t.takeOnCutoverDate FROM TrustAccount t WHERE t.id = :id")
  Optional<LocalDate> findTakeOnCutoverDate(@Param("id") UUID id);

  /**
   * The account's status. A JPQL scalar — the committed value, never a managed (possibly stale)
   * {@code TrustAccount} — so {@code TrustPostingService} reads it after taking the posting lock
   * (678A, FD-14).
   */
  @Query("SELECT t.status FROM TrustAccount t WHERE t.id = :id")
  Optional<TrustAccountStatus> findStatus(@Param("id") UUID id);

  /**
   * The account's closed date; empty while it is open. A JPQL scalar, as {@link #findStatus}, so
   * {@code TrustPostingService} reads it after taking the posting lock (RG-a2).
   */
  @Query("SELECT t.closedDate FROM TrustAccount t WHERE t.id = :id")
  Optional<LocalDate> findClosedDate(@Param("id") UUID id);

  // --- The primary account (Phase 95 678A, ADR-404) ---

  /** The ACTIVE trust banking accounts in the default rule's order (ADR-405). */
  String ACTIVE_BANKING_ORDERED =
      """

       WHERE t.status = io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.TrustAccountStatus.ACTIVE
         AND t.accountType IN (
             io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.TrustAccountType.GENERAL,
             io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.TrustAccountType.SECTION_86)
       ORDER BY t.openedDate ASC, t.id ASC
      """;

  /** The firm's primary account ({@code chk_trust_account_primary_banking}: ACTIVE, banking). */
  @Query("SELECT t FROM TrustAccount t WHERE t.primary = true")
  Optional<TrustAccount> findPrimary();

  /**
   * {@link #findPrimary}, row-locked. Must be the first read of that row in the transaction, so the
   * entity is fresh: clearing the flag rewrites every column, and an unlocked read could overwrite
   * a concurrent edit or take-on of the account. Called under {@link TrustPrimaryLock}.
   */
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("SELECT t FROM TrustAccount t WHERE t.primary = true")
  Optional<TrustAccount> findPrimaryForUpdate();

  @Query("SELECT COUNT(t) > 0 FROM TrustAccount t WHERE t.primary = true")
  boolean existsPrimary();

  /** The ACTIVE trust banking accounts (general and section 86), by opened date, then id. */
  @Query("SELECT t FROM TrustAccount t" + ACTIVE_BANKING_ORDERED)
  List<TrustAccount> findActiveBankingOrdered();

  /** A banking account's id and label parts (a row of {@link #findActiveBankingRefs}). */
  interface BankingRef {
    UUID getId();

    String getAccountName();

    String getAccountNumber();
  }

  /** {@link #findActiveBankingOrdered} as scalars: loads no entity into the caller's context. */
  @Query(
      "SELECT t.id AS id, t.accountName AS accountName, t.accountNumber AS accountNumber"
          + " FROM TrustAccount t"
          + ACTIVE_BANKING_ORDERED)
  List<BankingRef> findActiveBankingRefs();

  /**
   * Every account list's order (§20.3.1.7): ACTIVE before CLOSED, the primary first, banking before
   * investment, then opened date and id. Closed accounts only with {@code includeClosed}.
   */
  @Query(
      """
      SELECT t FROM TrustAccount t
       WHERE :includeClosed = true
          OR t.status = io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.TrustAccountStatus.ACTIVE
       ORDER BY CASE WHEN t.status = io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.TrustAccountStatus.ACTIVE
                     THEN 0 ELSE 1 END,
                CASE WHEN t.primary = true THEN 0 ELSE 1 END,
                CASE WHEN t.accountType = io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.TrustAccountType.INVESTMENT
                     THEN 1 ELSE 0 END,
                t.openedDate ASC, t.id ASC
      """)
  List<TrustAccount> findAllOrdered(@Param("includeClosed") boolean includeClosed);

  /**
   * The accounts of the firm-wide month as at {@code asOf} (Phase 95 683A, §20.3.9.2, FD-11, AU-2):
   * every account except one closed before the month of {@code asOf} began with a nil cashbook as
   * at {@code asOf} (nothing posted after its close), or opened after {@code asOf} with no posted
   * entry dated on or before it (money is never dropped). Any type, ACTIVE or CLOSED. Read-only.
   *
   * <p>RG-a2 fix round 1 (founder ruling 2026-12-05, option A "carry forward"): a closed account
   * whose cashbook as at {@code asOf} is not zero — a bank line recorded after the close, inside
   * its final-reconciliation window — stays in scope for every month after its closing month (the
   * cashbook is the integrity check's {@code CASHBOOK_IN_DEBIT} measure: Σ posted {@code
   * cashbook_effect} dated on or before the date). For such a month its locked closing-month list
   * is its list ({@link FinalReconciliationWindow#listMonthEnd}).
   */
  @Query(
      nativeQuery = true,
      value =
          """
          SELECT a.* FROM trust_accounts a
           WHERE (a.closed_date IS NULL
                  OR a.closed_date >= date_trunc('month', CAST(:asOf AS date))
                  OR (SELECT COALESCE(SUM(c.cashbook_effect), 0) FROM trust_transactions c
                       WHERE c.trust_account_id = a.id AND c.posted_at IS NOT NULL
                         AND c.transaction_date <= CAST(:asOf AS date)) <> 0)
             AND (a.opened_date <= CAST(:asOf AS date)
                  OR EXISTS (SELECT 1 FROM trust_transactions t
                              WHERE t.trust_account_id = a.id AND t.posted_at IS NOT NULL
                                AND t.transaction_date <= CAST(:asOf AS date)))
           ORDER BY a.account_name, a.id
          """)
  List<TrustAccount> findInScopeForMonth(@Param("asOf") LocalDate asOf);

  /**
   * The primary lock ({@link TrustPrimaryLock}): serialises the primary-flag operations of the
   * current tenant until the caller's transaction ends. The key holds the tenant schema — advisory
   * locks are per database. No posting takes it. Returns 1.
   */
  @Query(
      nativeQuery = true,
      value =
          """
          SELECT 1 FROM pg_advisory_xact_lock(hashtextextended(
              'kazi:trust-primary:' || current_schema(), 0))
          """)
  int lockPrimaryFlag();
}
