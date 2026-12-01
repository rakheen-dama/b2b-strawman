package io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting;

import io.b2mash.b2b.b2bstrawman.customer.Customer;
import io.b2mash.b2b.b2bstrawman.customer.CustomerRepository;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.books.IntegrityMessages;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.investment.TrustInvestmentRepository;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.reconciliation.ReconciliationStatus;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.reconciliation.TrustReconciliationRepository;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.transaction.ClientBalanceRow;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.transaction.TrustLedgerQueryRepository;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.transaction.TrustTransactionRepository;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.transaction.UnidentifiedItemBalanceRow;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * What stops a trust account from being closed (Phase 95 678A, §20.3.1.5, FD-6): every blocker, in
 * a fixed order, with the words the firm reads. The close runs it under its locks and refuses with
 * all of them (409 {@code CLOSE_BLOCKED}); the close check returns the same list without closing —
 * a stale preview can only be followed by a refusal.
 *
 * <p>Unmatched lines of an imported statement and an unreconciled last month do not block; the
 * latter is a warning.
 */
@Component
public class TrustAccountCloseGuard {

  /** Every blocker kind, in the order the blockers are returned. */
  public enum CloseBlockerKind {
    CLIENT_BALANCES,
    INVESTMENTS_HELD,
    PENDING_APPROVALS,
    DRAFT_RECONCILIATION,
    UNIDENTIFIED_DEPOSITS,
    CASHBOOK
  }

  /**
   * One reason the account cannot close; {@code sample} names at most five of the {@code count}.
   */
  public record CloseBlocker(
      CloseBlockerKind kind, long count, List<String> sample, String message) {}

  /** The account that becomes the primary when this one closes. */
  public record ClosePromotion(UUID id, String label) {}

  /**
   * What closing does to the primary flag: {@code activeBankingAccounts} other banking accounts are
   * open; two or more and this is the primary → {@code required} (choose the successor first);
   * exactly one → it {@code promotes} that one (null otherwise).
   */
  public record CloseSuccessor(
      boolean required, int activeBankingAccounts, ClosePromotion promotes) {}

  /** {@code GET /api/trust-accounts/{id}/close-check}. */
  public record CloseCheck(
      boolean canClose,
      boolean wasPrimary,
      CloseSuccessor successor,
      List<CloseBlocker> blockers,
      List<String> warnings) {}

  private static final int SAMPLE = 5;

  /** An investment still holding trust money (a pending placement is ACTIVE). */
  private static final List<String> HELD = List.of("ACTIVE", "MATURED");

  /**
   * As at "now": every posted row counts, future-dated ones too, as in {@code cashbook(id, null)}.
   */
  private static final LocalDate EVERY_DATE = LocalDate.of(9999, 12, 31);

  private final TrustLedgerQueryRepository ledgerQueries;
  private final CustomerRepository customerRepository;
  private final TrustInvestmentRepository investmentRepository;
  private final TrustTransactionRepository transactionRepository;
  private final TrustReconciliationRepository reconciliationRepository;
  private final Clock clock;

  public TrustAccountCloseGuard(
      TrustLedgerQueryRepository ledgerQueries,
      CustomerRepository customerRepository,
      TrustInvestmentRepository investmentRepository,
      TrustTransactionRepository transactionRepository,
      TrustReconciliationRepository reconciliationRepository,
      Clock clock) {
    this.ledgerQueries = ledgerQueries;
    this.customerRepository = customerRepository;
    this.investmentRepository = investmentRepository;
    this.transactionRepository = transactionRepository;
    this.reconciliationRepository = reconciliationRepository;
    this.clock = clock;
  }

  /** Everything that stops the account from closing now, in {@link CloseBlockerKind} order. */
  @Transactional(readOnly = true)
  public List<CloseBlocker> check(UUID accountId) {
    var blockers = new ArrayList<CloseBlocker>();
    addClientBalances(accountId, blockers);
    addInvestmentsHeld(accountId, blockers);
    addPendingApprovals(accountId, blockers);
    addDraftReconciliation(accountId, blockers);
    addUnidentifiedDeposits(accountId, blockers);
    addCashbook(accountId, blockers);
    return List.copyOf(blockers);
  }

  /**
   * The unreconciled-last-month warning (never a blocker): the account's last completed
   * reconciliation is for a date before the later of its last entry and the end of last month. None
   * when no reconciliation was ever completed.
   */
  @Transactional(readOnly = true)
  public List<String> warnings(UUID accountId) {
    return reconciliationRepository
        .findFirstByTrustAccountIdAndStatusOrderByPeriodEndDescCompletedAtDesc(
            accountId, ReconciliationStatus.COMPLETED)
        .filter(last -> last.getPeriodEnd().isBefore(reconciledThroughNeeded(accountId)))
        .map(
            last ->
                List.of(
                    "The account's last reconciliation is for "
                        + IntegrityMessages.date(last.getPeriodEnd())
                        + ". Reconcile the final month before you close it."))
        .orElse(List.of());
  }

  /** The later of the account's last entry and the last day of the previous month. */
  private LocalDate reconciledThroughNeeded(UUID accountId) {
    LocalDate lastMonthEnd = LocalDate.now(clock).withDayOfMonth(1).minusDays(1);
    return transactionRepository
        .findLastEntryDate(accountId)
        .filter(lastEntry -> lastEntry.isAfter(lastMonthEnd))
        .orElse(lastMonthEnd);
  }

  /** Every client with money on the account, or in debit on it — not the sum (they may offset). */
  private void addClientBalances(UUID accountId, List<CloseBlocker> blockers) {
    var clientIds =
        ledgerQueries.clientBalances(accountId, null).stream()
            .filter(row -> row.getBalance().signum() != 0)
            .map(ClientBalanceRow::getCustomerId)
            .toList();
    if (clientIds.isEmpty()) {
      return;
    }
    var names =
        customerRepository.findAllById(clientIds).stream()
            .sorted(
                Comparator.comparing(Customer::getName, String.CASE_INSENSITIVE_ORDER)
                    .thenComparing(Customer::getId))
            .map(Customer::getName)
            .toList();
    blockers.add(
        blocker(
            CloseBlockerKind.CLIENT_BALANCES,
            names,
            (names.size() == 1 ? "1 client still holds" : names.size() + " clients still hold")
                + " money on this account: "
                + named(names)
                + ". Each client ledger must be zero."));
  }

  private void addInvestmentsHeld(UUID accountId, List<CloseBlocker> blockers) {
    var references =
        investmentRepository.findByFundingOrInvestmentAccountAndStatusIn(accountId, HELD).stream()
            .map(i -> TrustAccountLabels.label(i.getInstitution(), i.getAccountNumber()))
            .toList();
    if (references.isEmpty()) {
      return;
    }
    boolean one = references.size() == 1;
    blockers.add(
        blocker(
            CloseBlockerKind.INVESTMENTS_HELD,
            references,
            (one ? "1 investment" : references.size() + " investments")
                + " placed from or held in this account "
                + (one ? "hasn't" : "haven't")
                + " been withdrawn: "
                + named(references)
                + "."));
  }

  private void addPendingApprovals(UUID accountId, List<CloseBlocker> blockers) {
    long pending =
        transactionRepository.countByTrustAccountIdAndStatus(accountId, "AWAITING_APPROVAL");
    if (pending == 0) {
      return;
    }
    blockers.add(
        new CloseBlocker(
            CloseBlockerKind.PENDING_APPROVALS,
            pending,
            List.of(),
            pending == 1
                ? "1 transaction on this account is awaiting approval. Approve or reject it first."
                : pending
                    + " transactions on this account are awaiting approval. Approve or reject them"
                    + " first."));
  }

  private void addDraftReconciliation(UUID accountId, List<CloseBlocker> blockers) {
    var drafts =
        reconciliationRepository.findByTrustAccountIdAndStatusOrderByPeriodEndDesc(
            accountId, ReconciliationStatus.DRAFT);
    if (drafts.isEmpty()) {
      return;
    }
    blockers.add(
        new CloseBlocker(
            CloseBlockerKind.DRAFT_RECONCILIATION,
            drafts.size(),
            List.of(),
            "A reconciliation for "
                + IntegrityMessages.date(drafts.getFirst().getPeriodEnd())
                + " is in progress. Complete or discard it first."));
  }

  private void addUnidentifiedDeposits(UUID accountId, List<CloseBlocker> blockers) {
    var open =
        ledgerQueries.unidentifiedItemBalances(accountId, EVERY_DATE).stream()
            .map(UnidentifiedItemBalanceRow::getBalance)
            .filter(balance -> balance.signum() != 0)
            .toList();
    if (open.isEmpty()) {
      return;
    }
    boolean one = open.size() == 1;
    blockers.add(
        new CloseBlocker(
            CloseBlockerKind.UNIDENTIFIED_DEPOSITS,
            open.size(),
            List.of(),
            (one ? "1 unidentified deposit" : open.size() + " unidentified deposits")
                + " totalling "
                + IntegrityMessages.rand(open.stream().reduce(BigDecimal.ZERO, BigDecimal::add))
                + (one ? " is" : " are")
                + " still open. Allocate "
                + (one ? "it or pay it" : "them or pay them")
                + " to the Fund first."));
  }

  /** The catch-all: whatever else the bank holds (the Fund's or the firm's money). */
  private void addCashbook(UUID accountId, List<CloseBlocker> blockers) {
    BigDecimal cashbook = ledgerQueries.cashbook(accountId, null);
    if (cashbook.signum() == 0) {
      return;
    }
    blockers.add(
        new CloseBlocker(
            CloseBlockerKind.CASHBOOK,
            1,
            List.of(),
            "The cashbook still shows "
                + IntegrityMessages.rand(cashbook)
                + ". It must be zero before the account closes."));
  }

  private static CloseBlocker blocker(CloseBlockerKind kind, List<String> all, String message) {
    return new CloseBlocker(kind, all.size(), sample(all), message);
  }

  private static List<String> sample(List<String> all) {
    return all.stream().limit(SAMPLE).toList();
  }

  /** "A, B, C", or the first five "… and 2 more". */
  private static String named(List<String> all) {
    String shown = String.join(", ", sample(all));
    return all.size() > SAMPLE ? shown + " and " + (all.size() - SAMPLE) + " more" : shown;
  }
}
