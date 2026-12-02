package io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.books;

import java.time.LocalDate;
import java.util.UUID;

/**
 * Published by {@link TrustMonthlyListService#lock} once an account's month-end list is frozen
 * (Phase 95 683B, ADR-408, D-219), inside the completion transaction. {@link
 * FirmMonthlyListService} handles it synchronously, in that transaction, to store the firm-wide
 * list when this was the last in-scope account. An event rather than a direct call so that {@code
 * TrustMonthlyListService} takes no dependency on the firm-wide assembly (a constructor cycle).
 */
public record TrustMonthlyListLockedEvent(
    UUID monthlyListId, UUID trustAccountId, LocalDate periodEnd, UUID lockedBy) {}
