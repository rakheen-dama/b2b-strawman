package io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.transaction;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/**
 * One account of one client, general and section 86(4) invested — a row of {@link
 * TrustLedgerQueryRepository#clientBalancesByAccount} (Phase 95 681A).
 */
public interface ClientAccountBalanceRow {

  UUID getTrustAccountId();

  BigDecimal getGeneralBalance();

  BigDecimal getInvestedBalance();

  /** Null when every entry lies after the date asked for. */
  LocalDate getLastTransactionDate();

  /** Posted entries in the period asked for, on both ledgers. */
  long getActivityCount();
}
