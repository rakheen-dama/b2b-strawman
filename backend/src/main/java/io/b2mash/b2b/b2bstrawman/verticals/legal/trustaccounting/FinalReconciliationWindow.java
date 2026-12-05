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
import org.springframework.stereotype.Component;

/**
 * The months a trust account may still reconcile once it is closed (RG-a, founder ruling
 * 2026-12-05, Option 1; supersedes D-45 for the reconciliation of a closed account only). A CLOSED
 * account may import a statement, create, calculate and complete a reconciliation and lock its
 * monthly list only for a period end up to and including the last day of the month it closed in
 * (its closing month), only in a month ending after its take-on cutover (when it was taken on), and
 * only in a month whose list is not locked yet. Anything else is refused (400); every other write
 * on a closed account stays refused where it always was.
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

  private void require(TrustAccount account, LocalDate date, String what, String done) {
    if (account.getStatus() != TrustAccountStatus.CLOSED || account.getClosedDate() == null) {
      return;
    }
    LocalDate closingMonthEnd = closingMonthEnd(account);
    if (date.isAfter(closingMonthEnd)) {
      throw new InvalidStateException(
          "Account closed",
          "This trust account closed on "
              + IntegrityMessages.date(account.getClosedDate())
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
    LocalDate cutover = account.getTakeOnCutoverDate();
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
    if (monthlyListRepository
        .findByTrustAccountIdAndPeriodEnd(account.getId(), monthEnd)
        .isPresent()) {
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
