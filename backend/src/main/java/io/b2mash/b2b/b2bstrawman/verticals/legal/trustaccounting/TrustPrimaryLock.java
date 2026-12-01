package io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * The per-tenant lock of every operation that sets or clears {@code trust_accounts.is_primary} —
 * create of a banking account, make primary, close (Phase 95 678A, ADR-404). It is taken
 * <em>first</em>; the operation then re-reads the state it decides on. An advisory lock, not a row
 * lock: two concurrent creates of the firm's first banking account have no row to lock.
 *
 * <p>Lock order: this lock, then the {@code trust_accounts} row {@code FOR UPDATE}, then the UPDATE
 * of the other primary. No posting takes it, so it adds no edge to the posting lock order ({@code
 * TrustPostingService}). {@code uq_trust_accounts_one_primary} is the backstop.
 */
@Component
public class TrustPrimaryLock {

  private final TrustAccountRepository trustAccountRepository;

  public TrustPrimaryLock(TrustAccountRepository trustAccountRepository) {
    this.trustAccountRepository = trustAccountRepository;
  }

  /** Waits for, then holds, the current tenant's primary lock until the transaction ends. */
  @Transactional(propagation = Propagation.MANDATORY)
  public void acquire() {
    trustAccountRepository.lockPrimaryFlag();
  }
}
