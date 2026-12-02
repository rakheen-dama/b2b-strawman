package io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.books;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

/** Stored firm-wide monthly lists (Phase 95 683B, ADR-408). Rows are only ever inserted. */
public interface TrustFirmMonthlyListRepository extends JpaRepository<TrustFirmMonthlyList, UUID> {

  Optional<TrustFirmMonthlyList> findByPeriodEnd(LocalDate periodEnd);

  boolean existsByPeriodEnd(LocalDate periodEnd);

  /** Every stored list, newest month end first. */
  List<TrustFirmMonthlyList> findAllByOrderByPeriodEndDesc();

  /**
   * The firm-list lock (P-6): serialises the stored-list hook of the current tenant until the
   * caller's transaction ends, so two completions that lock the month's last two accounts at once
   * write exactly one row — the second to commit, which sees the first's list. The key holds the
   * tenant schema (advisory locks are per database). Taken after the account row by the completion
   * ({@code TrustMonthlyListService.lock}); no row lock is taken after it and no posting takes it.
   * Returns 1.
   */
  @Query(
      nativeQuery = true,
      value =
          """
          SELECT 1 FROM pg_advisory_xact_lock(hashtextextended(
              'kazi:trust-firm-list:' || current_schema(), 0))
          """)
  int lockFirmList();
}
