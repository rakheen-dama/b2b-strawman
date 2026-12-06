package io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.books;

import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.books.FirmCreditorListResponse.FirmCreditorComparison;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.data.web.PagedModel;

/**
 * One stored firm-wide monthly list (Phase 95 683B, §20.3.9.3, ADR-408): the frozen accounts, the
 * frozen comparison, one page of the frozen rows (the totals cover every row), who completed the
 * set and when ({@code lockedOn}: the SA date of {@code lockedAt}). Never a full account number
 * (HB-10).
 *
 * <p>RG-b (founder 2026-12-05, P-1 reversed): {@code lateEntries} are the entries recorded between
 * the accounts' locks, stored with the list (empty for most months); {@code withLateEntries} is the
 * position with them counted and the sentence to show beside it — null when there are none.
 */
public record FirmMonthlyListResponse(
    UUID id,
    LocalDate periodEnd,
    List<FirmMonthlyListAccount> accounts,
    FirmCreditorComparison comparison,
    PagedModel<FirmCreditorRow> rows,
    UUID lockedBy,
    String lockedByName,
    Instant lockedAt,
    LocalDate lockedOn,
    List<FirmMonthlyListLateEntry> lateEntries,
    LateEntriesPosition withLateEntries) {

  /**
   * The position with the stored late entries counted (RG-b display rule, founder 2026-12-05): the
   * locked figures plus each late entry's effect — its cashbook effect on its account's money side,
   * its ledger effect on the trust creditors (not on the inter-account ledger, which nets to nil
   * firm-wide). Rule 54.14.8 tests the money against the accounting records, so this position
   * decides the sentence: {@code possibleShortfall} when the money is less than the trust creditors
   * (a difference above zero), and then {@code note} is the plain warning (rule 54.14.10); with a
   * nil difference {@code note} says the difference is a timing effect, not a shortfall; with a
   * difference below zero (more money than trust creditors) that it does not add up but is not a
   * shortfall (RG-d).
   */
  public record LateEntriesPosition(
      FirmCreditorComparison comparison, boolean possibleShortfall, String note) {}

  /**
   * A stored list without its accounts and rows: the list endpoint's items and the all-accounts
   * view's reference to the month's stored list.
   */
  public record FirmMonthlyListSummary(
      UUID id,
      LocalDate periodEnd,
      int accountCount,
      BigDecimal creditorTotal,
      UUID lockedBy,
      String lockedByName,
      Instant lockedAt,
      LocalDate lockedOn) {}
}
