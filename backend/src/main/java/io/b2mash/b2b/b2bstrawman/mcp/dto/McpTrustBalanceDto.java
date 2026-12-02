package io.b2mash.b2b.b2bstrawman.mcp.dto;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Trust balance projection for {@code get_trust_balance} (§11.4 / Epic 564A; §16.6.5, 646D; Phase
 * 95 682B, ADR-409). Money is carried as minor units (long) + a 3-letter {@code currency} code
 * resolved from the firm's settings — trust domain DTOs carry {@link java.math.BigDecimal} major
 * units with no currency of their own.
 *
 * <p>Without a client: the account's trust position as at {@code asAt} (today) — {@code
 * balanceMinor} is the client ledgers on the account (meaning unchanged), and beside it {@code
 * investedMinor} (section 86(4) investment creditors), {@code fundLedgerMinor} (Fund interest and
 * charges), {@code unidentifiedDepositsMinor}, {@code totalTrustCreditorsMinor} (every trust
 * creditor) and {@code cashbookMinor}; the books balance when the last two are equal. With a client
 * and an account: that client's general balance in {@code balanceMinor} and, in {@code
 * investedMinor}, what is held for the client in section 86(4) investments placed from the account
 * (648E — the client's total in trust is the sum); the other account-level fields are null. Both
 * account-level shapes name the account in {@code accountUsed}.
 *
 * <p>With a client and no account (682B): the client's total held in trust across every account —
 * {@code trustAccountId} and {@code accountUsed} are null, {@code accounts} has one row per
 * account, and {@code balanceMinor} / {@code investedMinor} are the sums of those rows. Components
 * are appended, never reordered — the consumer plugin reads the JSON keys.
 *
 * @param trustAccountId the trust account the balance belongs to; null across every account
 * @param customerId the client whose balance this is, or {@code null} for the account
 * @param balanceMinor client balance (with a client) or the client ledgers (without), minor units
 * @param currency 3-letter currency code (firm default)
 * @param investedMinor with a client: the client's section 86(4) invested balance placed from the
 *     account (648E), or across every account; without: the account's section 86(4) investment
 *     creditors
 * @param fundLedgerMinor Fund interest and charges ledger (account only)
 * @param unidentifiedDepositsMinor unidentified deposits (account only)
 * @param totalTrustCreditorsMinor every trust creditor (account only)
 * @param cashbookMinor the account's cashbook (account only)
 * @param asAt the date the account figures are as at (account only)
 * @param accountUsed the account the figures are for; {@code defaulted} when the id was omitted;
 *     null across every account (682B)
 * @param accounts across every account only: one row per account the client holds money on or has
 *     an entry on; null otherwise (682B)
 */
public record McpTrustBalanceDto(
    UUID trustAccountId,
    UUID customerId,
    long balanceMinor,
    String currency,
    Long investedMinor,
    Long fundLedgerMinor,
    Long unidentifiedDepositsMinor,
    Long totalTrustCreditorsMinor,
    Long cashbookMinor,
    LocalDate asAt,
    McpTrustAccountDto.AccountUsed accountUsed,
    List<AccountRow> accounts) {

  /**
   * One account of a client's balance across every account (682B, §20.3.8).
   *
   * @param trustAccountId the account
   * @param name the account name
   * @param maskedNumber {@code ••••} and the last four digits, or null when too short to mask
   * @param balanceMinor the client's general balance on the account
   * @param investedMinor the client's section 86(4) investments placed from the account
   */
  public record AccountRow(
      UUID trustAccountId,
      String name,
      String maskedNumber,
      long balanceMinor,
      long investedMinor) {}
}
