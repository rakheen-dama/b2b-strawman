package io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.books;

import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.InvestmentBasis;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.TrustAccountStatus;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.TrustAccountType;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.books.FirmMonthlyListResponse.FirmMonthlyListSummary;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.data.web.PagedModel;

/**
 * "Trust creditors, all accounts" (Phase 95 683A, §20.3.9.2, §20.4.6, ADR-408): the firm-wide Rule
 * 54.15 list for a month end — each in-scope account's status and money side, the comparison, one
 * page of the creditor rows (the totals cover every row) and the entries made after a lock. Derived
 * on read (the live view). Never a full account number (HB-10). {@code interAccountNote} is set
 * when section 86(3) placements were left out of the rows (they net to nil across the accounts).
 *
 * <p>683B (§20.3.9.3, P-1 (a)): {@code storedList} is the month's stored firm-wide list, null when
 * none; {@code notStoredReason} is set only when there is none and every in-scope account is locked
 * — the late-entry sentence, or the totals-do-not-tie sentence.
 */
public record FirmCreditorListResponse(
    LocalDate periodEnd,
    boolean fullyLocked,
    List<FirmCreditorAccount> accounts,
    FirmCreditorComparison comparison,
    PagedModel<FirmCreditorRow> rows,
    List<FirmCreditorAfterLockEntry> afterLock,
    String interAccountNote,
    FirmMonthlyListSummary storedList,
    String notStoredReason) {

  /**
   * One in-scope account: {@code source} LOCKED (its list for the month end is locked; {@code
   * monthlyListId}, {@code lockedOn} set) or LIVE (the list as at the date; {@code note} is the
   * not-locked sentence). {@code creditorTotal} is the account's own list's creditor total.
   */
  public record FirmCreditorAccount(
      UUID trustAccountId,
      String accountName,
      String accountNumberLast4,
      TrustAccountType accountType,
      InvestmentBasis investmentBasis,
      TrustAccountStatus status,
      String source,
      String note,
      UUID monthlyListId,
      LocalDate lockedOn,
      BigDecimal moneySide,
      boolean bankKnown,
      BigDecimal creditorTotal) {}

  /** Trust creditors against trust banking accounts plus investment accounts (X3). */
  public record FirmCreditorComparison(
      BigDecimal creditorTotal,
      BigDecimal bankTotal,
      BigDecimal investmentAccountTotal,
      BigDecimal difference,
      String trustCashNote) {}

  /**
   * One creditor: a person (general + invested over every account, {@code accountCount} accounts),
   * or one account's Fund or unidentified-deposit line. {@code trustAccountId} is the row's
   * account, null for a person on several accounts.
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

  /** An entry posted after an account's list was locked and dated on or before its period end. */
  public record FirmCreditorAfterLockEntry(
      UUID trustAccountId,
      LocalDate periodEnd,
      UUID transactionId,
      LocalDate transactionDate,
      Instant postedAt,
      String typeLabel,
      String clientName,
      String reference,
      BigDecimal cashbookEffect) {}
}
