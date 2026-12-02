package io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.books;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * One firm-wide trust creditor (Phase 95 683A/683B, §20.2.3, ADR-408): a person (general + invested
 * over every account, {@code accountCount} accounts), or one account's Fund or unidentified-deposit
 * line. {@code trustAccountId} is the row's account, null for a person on several accounts.
 *
 * <p>This record is BOTH the wire row of "Trust creditors, all accounts" (683A, {@link
 * FirmCreditorListResponse#rows}, and the stored list's {@link FirmMonthlyListResponse#rows}) AND
 * the stored {@code jsonb} shape of {@code trust_firm_monthly_lists.lines} ({@link
 * TrustFirmMonthlyList#getLines()}). Top-level (like {@link CreditorLine} and {@link
 * FirmMonthlyListAccount}) so persistence does not depend on a record nested in an API response.
 * Stored rows are never rewritten, so any change to its components must keep the rows already
 * stored readable (add components as nullable; never rename, retype or remove one without a data
 * migration). No {@code java.time} component: the tenant {@code jsonb} mapper has no {@code
 * java.time} support ({@code receivedDate} is ISO text).
 */
public record FirmCreditorRow(
    CreditorLine.Kind kind,
    String name,
    UUID clientId,
    UUID trustAccountId,
    int accountCount,
    BigDecimal generalBalance,
    BigDecimal investedBalance,
    BigDecimal total,
    String receivedDate,
    String bankDescription,
    String source) {}
