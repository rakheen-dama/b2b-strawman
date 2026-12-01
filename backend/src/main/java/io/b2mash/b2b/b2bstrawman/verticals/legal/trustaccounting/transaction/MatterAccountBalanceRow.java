package io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.transaction;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * One client's money on one matter on one account, general and section 86(4) invested — a row of
 * {@link TrustLedgerQueryRepository#matterBalancesByAccount} (Phase 95 681A).
 */
public interface MatterAccountBalanceRow {

  UUID getTrustAccountId();

  UUID getCustomerId();

  BigDecimal getGeneralBalance();

  BigDecimal getInvestedBalance();
}
