package io.b2mash.b2b.b2bstrawman.mcp.dto;

import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.TrustAccountSection;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.TrustAccountService.TrustAccountResponse;
import java.time.LocalDate;
import java.util.UUID;

/**
 * One of the firm's trust accounts for {@code list_trust_accounts} (Phase 95 682B, ADR-409,
 * §20.3.8). The account number is masked at source: {@code maskedNumber} is {@code "••••"} and the
 * last four characters ({@code TrustAccountLabels.maskedLast4}), or null when the number is too
 * short to mask — the full number is never carried (HB-10).
 *
 * @param id the trust account id
 * @param name the account name
 * @param type GENERAL, SECTION_86 or INVESTMENT
 * @param section the section of the Legal Practice Act the account falls under, in words
 * @param maskedNumber {@code ••••} and the last four digits, or null when too short to mask
 * @param isPrimary the firm's primary trust banking account
 * @param isDefault the account the trust tools use when {@code trustAccountId} is omitted
 * @param status ACTIVE or CLOSED
 * @param openedDate the date the account was opened
 * @param closedDate the date the account was closed, null while open
 */
public record McpTrustAccountDto(
    UUID id,
    String name,
    String type,
    String section,
    String maskedNumber,
    boolean isPrimary,
    boolean isDefault,
    String status,
    LocalDate openedDate,
    LocalDate closedDate) {

  /**
   * The account a balance or history answer used (ADR-409); {@code defaulted} = the id was omitted
   * and the firm's default trust banking account was used. {@code status} lets a CLOSED account
   * read as closed (§20.6.3, D-202).
   */
  public record AccountUsed(
      UUID id, String name, String maskedNumber, String status, boolean defaulted) {

    public static AccountUsed of(TrustAccountResponse account, boolean defaulted) {
      return new AccountUsed(
          account.id(),
          account.accountName(),
          masked(account.accountNumberLast4()),
          account.status().name(),
          defaulted);
    }
  }

  /** Projects an account; the response carries no full number since FU-95-7, only the last four. */
  public static McpTrustAccountDto from(TrustAccountResponse account) {
    return new McpTrustAccountDto(
        account.id(),
        account.accountName(),
        account.accountType().name(),
        sectionWords(account.section()),
        masked(account.accountNumberLast4()),
        account.isPrimary(),
        account.isDefault(),
        account.status().name(),
        account.openedDate(),
        account.closedDate());
  }

  /** {@code ••••} and the last four, or null when the number is too short to mask (§20.3.1.7). */
  public static String masked(String accountNumberLast4) {
    return accountNumberLast4 == null ? null : "••••" + accountNumberLast4;
  }

  /**
   * The same words as {@code TrustReportWords.sectionLabel} and the frontend's {@code
   * TRUST_ACCOUNT_SECTION_LABELS} (ADR-362: never the raw enum; D-204).
   */
  private static String sectionWords(TrustAccountSection section) {
    if (section == null) {
      return null;
    }
    return switch (section) {
      case S86_2 -> "Section 86(2) trust banking account";
      case S86_3 -> "Section 86(3) investment account";
      case S86_4 -> "Section 86(4) investment account";
    };
  }
}
