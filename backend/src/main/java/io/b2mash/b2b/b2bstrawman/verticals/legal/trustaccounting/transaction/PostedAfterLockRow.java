package io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.transaction;

import java.util.UUID;

/**
 * One row entered after a monthly list was locked and dated on or before its period end, with the
 * list it was late for ({@link TrustTransactionRepository#findPostedAfterLocks}).
 */
public record PostedAfterLockRow(UUID monthlyListId, TrustTransaction transaction) {}
