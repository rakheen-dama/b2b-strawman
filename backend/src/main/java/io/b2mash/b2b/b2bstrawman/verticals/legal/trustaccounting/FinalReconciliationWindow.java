package io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting;

import io.b2mash.b2b.b2bstrawman.exception.InvalidStateException;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.books.IntegrityMessages;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.books.TrustMonthlyListRepository;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.transaction.TrustTransactionRepository;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * The months a trust account may still reconcile once it is closed (RG-a, founder ruling
 * 2026-12-05, Option 1; supersedes D-45 for the reconciliation of a closed account only). A CLOSED
 * account may import a statement, create, calculate and complete a reconciliation and lock its
 * monthly list only for a period end up to and including the last day of the month it closed in
 * (its closing month), only in a month ending after its take-on cutover (when it was taken on), and
 * only in a month whose list is not locked yet. Anything else is refused (400); every other write
 * on a closed account stays refused where it always was — except (RG-a2, founder 2026-12-05) a bank
 * line on the Fund interest-and-charges ledger recorded from the statement, or reversed by
 * unmatching it, when the line is dated in one of those months ({@link #requireBankLineAllowed}).
 *
 * <p>The same months answer the screens ("Final reconciliation") and the close check's warning:
 * every month of the account in the firm-wide scope ({@code
 * TrustAccountRepository#findInScopeForMonth}: from the earlier of its opened date and its first
 * posted entry) up to a given month, whose list is not locked. A month ending on or before a
 * take-on cutover is left out: it is in the previous system's books and cannot be reconciled here
 * (P-11 is unchanged). Reads only; no lock.
 */
@Component
public class FinalReconciliationWindow {

  private static final int NAMED = 5;

  /** What a bank line's refusal names (RG-a2). */
  private static final String BANK_LINE = "a bank line dated in a month";

  private final TrustMonthlyListRepository monthlyListRepository;
  private final TrustTransactionRepository transactionRepository;

  public FinalReconciliationWindow(
      TrustMonthlyListRepository monthlyListRepository,
      TrustTransactionRepository transactionRepository) {
    this.monthlyListRepository = monthlyListRepository;
    this.transactionRepository = transactionRepository;
  }

  /** The last day of the month a closed account closed in; null for an open account. */
  public static LocalDate closingMonthEnd(TrustAccount account) {
    return account.getClosedDate() == null
        ? null
        : YearMonth.from(account.getClosedDate()).atEndOfMonth();
  }

  /**
   * The month end whose locked list is the account's list in the firm-wide list as at {@code asOf}
   * (RG-a2 fix round 1, founder ruling 2026-12-05, option A "carry forward"): for a closed account
   * and a date after its closing month — such an account is in the firm-wide scope then only while
   * its cashbook is not zero ({@code TrustAccountRepository#findInScopeForMonth}) — its closing
   * month end; otherwise {@code asOf}. The closing month's list cannot go stale: once it is locked,
   * nothing can be posted on the account (the window ends with the closing month, and a locked
   * month refuses every line).
   */
  public static LocalDate listMonthEnd(TrustAccount account, LocalDate asOf) {
    LocalDate closingMonthEnd = closingMonthEnd(account);
    return closingMonthEnd != null && closingMonthEnd.isBefore(asOf) ? closingMonthEnd : asOf;
  }

  /**
   * The month ends of the account's months in the firm-wide scope, up to and including the month of
   * {@code through}, whose list is not locked — oldest first.
   */
  public List<LocalDate> unlockedMonthEnds(TrustAccount account, LocalDate through) {
    LocalDate first =
        transactionRepository
            .findFirstPostedEntryDate(account.getId())
            .filter(entry -> entry.isBefore(account.getOpenedDate()))
            .orElse(account.getOpenedDate());
    var locked =
        new HashSet<>(monthlyListRepository.findPeriodEndsByTrustAccountId(account.getId()));
    LocalDate cutover = account.getTakeOnCutoverDate();
    var months = new ArrayList<LocalDate>();
    for (var month = YearMonth.from(first);
        !month.isAfter(YearMonth.from(through));
        month = month.plusMonths(1)) {
      LocalDate monthEnd = month.atEndOfMonth();
      if ((cutover == null || monthEnd.isAfter(cutover)) && !locked.contains(monthEnd)) {
        months.add(monthEnd);
      }
    }
    return List.copyOf(months);
  }

  /** What a closed account may still reconcile: its unlocked months up to its closing month. */
  public List<LocalDate> finalReconciliationMonths(TrustAccount account) {
    LocalDate closingMonthEnd = closingMonthEnd(account);
    return account.getStatus() == TrustAccountStatus.CLOSED && closingMonthEnd != null
        ? unlockedMonthEnds(account, closingMonthEnd)
        : List.of();
  }

  /**
   * A reconciliation (create, calculate, complete) or a list lock to {@code periodEnd} on a CLOSED
   * account: refused (400) after its closing month, in a month ending on or before its take-on
   * cutover (the months {@link #unlockedMonthEnds} leaves out), or in a month already locked —
   * checked in that order. Nothing for an open account.
   */
  public void requirePeriodEndAllowed(TrustAccount account, LocalDate periodEnd) {
    require(account, periodEnd, "a month", "reconciled");
  }

  /**
   * A statement import whose last line (its end) is {@code statementEnd} on a CLOSED account:
   * refused (400) as {@link #requirePeriodEndAllowed}.
   */
  public void requireStatementAllowed(TrustAccount account, LocalDate statementEnd) {
    require(account, statementEnd, "a statement for a month", "imported");
  }

  /**
   * RG-a2 (founder ruling 2026-12-05): a bank line dated {@code lineDate} recorded from the
   * statement of a CLOSED account — or reversed by unmatching it — is refused (400) as {@link
   * #requirePeriodEndAllowed}, by the month the line is dated in. Which lines a closed account
   * records at all is the caller's rule ({@code TrustTransactionType#recordableAfterClose}).
   * Nothing for an open account.
   */
  public void requireBankLineAllowed(TrustAccount account, LocalDate lineDate) {
    require(account, lineDate, BANK_LINE, "recorded");
  }

  /**
   * {@link #requireBankLineAllowed(TrustAccount, LocalDate)} for an account known to be CLOSED on
   * {@code closedDate}, with its take-on {@code cutover} (or null) — for {@code
   * TrustPostingService}, which reads both as committed values under the posting lock.
   */
  public void requireBankLineAllowed(
      UUID accountId, LocalDate closedDate, LocalDate cutover, LocalDate lineDate) {
    require(accountId, closedDate, cutover, lineDate, BANK_LINE, "recorded");
  }

  private void require(TrustAccount account, LocalDate date, String what, String done) {
    if (account.getStatus() != TrustAccountStatus.CLOSED || account.getClosedDate() == null) {
      return;
    }
    require(
        account.getId(), account.getClosedDate(), account.getTakeOnCutoverDate(), date, what, done);
  }

  private void require(
      UUID accountId,
      LocalDate closedDate,
      LocalDate cutover,
      LocalDate date,
      String what,
      String done) {
    LocalDate closingMonthEnd = YearMonth.from(closedDate).atEndOfMonth();
    if (date.isAfter(closingMonthEnd)) {
      throw new InvalidStateException(
          "Account closed",
          "This trust account closed on "
              + IntegrityMessages.date(closedDate)
              + ". Only "
              + what
              + " up to "
              + IntegrityMessages.monthYear(closingMonthEnd)
              + ", the month it closed in, can still be "
              + done
              + ".");
    }
    LocalDate monthEnd = YearMonth.from(date).atEndOfMonth();
    // The months unlockedMonthEnds leaves out: one ending on or before the take-on cutover is in
    // the previous system's books
    if (cutover != null && !monthEnd.isAfter(cutover)) {
      throw new InvalidStateException(
          "Month before the take-on",
          "This trust account is closed and "
              + IntegrityMessages.monthYear(monthEnd)
              + " ends on or before its take-on date, "
              + IntegrityMessages.date(cutover)
              + ", so that month is in the previous system's books. Only "
              + what
              + " after the take-on can still be "
              + done
              + ".");
    }
    if (monthlyListRepository.findByTrustAccountIdAndPeriodEnd(accountId, monthEnd).isPresent()) {
      throw new InvalidStateException(
          "Month already locked",
          "This trust account is closed and its list for "
              + IntegrityMessages.monthYear(monthEnd)
              + " is already locked. Only "
              + what
              + " that is not locked yet can still be "
              + done
              + ".");
    }
  }

  /**
   * The close check's warning (RG-a rule (c), never a blocker), or null when every month of the
   * account up to {@code today}'s month is locked: the months not reconciled, and that they can
   * still be reconciled after the close — the month in progress from its last day.
   */
  public String closeWarning(TrustAccount account, LocalDate today) {
    var months = unlockedMonthEnds(account, today);
    if (months.isEmpty()) {
      return null;
    }
    boolean one = months.size() == 1;
    var names = months.stream().limit(NAMED).map(IntegrityMessages::monthYear).toList();
    String listed =
        months.size() > NAMED
            ? String.join(", ", names) + " and " + (months.size() - NAMED) + " more"
            : joinedWithAnd(names);
    LocalDate thisMonthEnd = YearMonth.from(today).atEndOfMonth();
    boolean thisMonthOpen = months.getLast().equals(thisMonthEnd) && thisMonthEnd.isAfter(today);
    String from =
        !thisMonthOpen
            ? ""
            : one
                ? ", from " + IntegrityMessages.date(thisMonthEnd)
                : ", "
                    + IntegrityMessages.monthYear(thisMonthEnd)
                    + " from "
                    + IntegrityMessages.date(thisMonthEnd);
    return (one ? listed + " is not reconciled." : months.size() + " months are not reconciled: ")
        + (one ? "" : listed + ".")
        + " You can still reconcile "
        + (one ? "it" : "them")
        + " after the account closes"
        + from
        + ".";
  }

  /** "A", "A and B", "A, B and C". */
  private static String joinedWithAnd(List<String> names) {
    if (names.size() == 1) {
      return names.getFirst();
    }
    return String.join(", ", names.subList(0, names.size() - 1)) + " and " + names.getLast();
  }
}
