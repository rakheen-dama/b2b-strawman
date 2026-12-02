package io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.books;

import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.InvestmentBasis;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.TrustAccountType;
import java.math.BigDecimal;
import java.util.UUID;

/**
 * One account of a stored firm-wide monthly list (Phase 95 683B, §20.2.3, ADR-408): the in-scope
 * account as frozen with the list — its name, the last four of its number (never the full number,
 * HB-10), its type, the locked per-account list the firm list was built from, that list's lock
 * date, its money side and its creditor total. Top-level (like {@link CreditorLine}) because {@link
 * TrustFirmMonthlyList} stores a list of these, frozen, in its {@code accounts} column, and the
 * same record is on the wire.
 *
 * <p>{@code lockedOn} is an ISO date ({@code yyyy-MM-dd}, the SA date of the per-account lock):
 * Hibernate's JSON mapper for the tenant {@code jsonb} columns has no {@code java.time} support, so
 * the frozen account carries the date as text. {@code creditorTotal} is the account's own list's
 * creditor total (its section 86(3) line included, which the firm-wide rows leave out).
 */
public record FirmMonthlyListAccount(
    UUID trustAccountId,
    String accountName,
    String accountNumberLast4,
    TrustAccountType accountType,
    InvestmentBasis investmentBasis,
    UUID monthlyListId,
    String lockedOn,
    BigDecimal moneySide,
    BigDecimal creditorTotal) {}
