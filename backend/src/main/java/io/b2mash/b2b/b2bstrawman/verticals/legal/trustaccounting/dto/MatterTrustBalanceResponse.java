package io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.dto;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/**
 * {@code GET /api/matters/{matterId}/trust-balance} (Phase 89 §14.2.6 / §14.3.18, G88-M13): the
 * matter's trust balance — the sum of its posted rows' ledger effects, the closure gate's figure
 * ({@code TrustLedgerQueryRepository.matterBalance}, Phase 92 ADR-378) — in {@code currency}, the
 * org default currency (trust accounts carry no currency of their own; the matter list's trust
 * column uses the same source). {@code accounts} (Phase 95 681A) sum to {@code balance}; empty when
 * nothing is held.
 */
public record MatterTrustBalanceResponse(
    UUID matterId, BigDecimal balance, String currency, List<MatterAccountBalance> accounts) {

  /**
   * One client's money on the matter on one account: general plus section 86(4) invested, on the
   * account it was placed from.
   */
  public record MatterAccountBalance(
      UUID trustAccountId,
      String accountName,
      String accountNumberLast4,
      UUID clientId,
      String clientName,
      BigDecimal generalBalance,
      BigDecimal investedBalance,
      BigDecimal totalHeld) {}
}
