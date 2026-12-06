package io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.books;

import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.books.TrustMonthlyListService.AdjustmentEntry;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.transaction.TrustLedger;
import java.math.BigDecimal;
import java.util.UUID;

/**
 * One late entry stored with a firm-wide monthly list (RG-b, founder ruling 2026-12-05, P-1
 * reversed): an entry dated on or before the account's list period end and recorded after that list
 * was locked, before the firm-wide list was stored — one of the account's {@code
 * adjustmentsSinceLock} at that moment, frozen. Top-level (like {@link FirmMonthlyListAccount})
 * because {@link TrustFirmMonthlyList} stores a list of these in its {@code late_entries} column
 * and the same record is on the wire.
 *
 * <p>The first nine components carry the all-accounts view's after-lock entry's names and order
 * ({@code FirmCreditorAfterLockEntry}), so the page lists both with one table; {@code ledger} and
 * {@code ledgerEffect} are what the position with the late entries counted needs. Dates are ISO
 * text ({@code periodEnd}, {@code transactionDate}: {@code yyyy-MM-dd}; {@code postedAt}: an ISO
 * instant): Hibernate's JSON mapper for the tenant {@code jsonb} columns has no {@code java.time}
 * support. {@code periodEnd} is the period end of the account's list the entry was late for — a
 * closed account carried forward (RG-a2 option A) is frozen with its closing month's list.
 */
public record FirmMonthlyListLateEntry(
    UUID trustAccountId,
    String periodEnd,
    UUID transactionId,
    String transactionDate,
    String postedAt,
    String typeLabel,
    String clientName,
    String reference,
    BigDecimal cashbookEffect,
    TrustLedger ledger,
    BigDecimal ledgerEffect) {

  /** One account list's after-lock entry, frozen. */
  static FirmMonthlyListLateEntry of(UUID trustAccountId, String periodEnd, AdjustmentEntry e) {
    return new FirmMonthlyListLateEntry(
        trustAccountId,
        periodEnd,
        e.transactionId(),
        e.transactionDate().toString(),
        e.postedAt() != null ? e.postedAt().toString() : null,
        e.typeLabel(),
        e.clientName(),
        e.reference(),
        e.cashbookEffect(),
        e.ledger(),
        e.ledgerEffect());
  }

  /**
   * The entry's effect on the firm-wide trust creditors: its ledger effect, except on the
   * inter-account ledger — section 86(3) placements net to nil across the accounts and are not a
   * creditor firm-wide (the rows leave those lines out, {@code ClientTrustBalancesQuery}).
   */
  BigDecimal creditorEffect() {
    return ledger == TrustLedger.INTER_ACCOUNT || ledgerEffect == null
        ? BigDecimal.ZERO
        : ledgerEffect;
  }
}
