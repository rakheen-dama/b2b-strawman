package io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.books;

import io.b2mash.b2b.b2bstrawman.exception.InvalidStateException;
import io.b2mash.b2b.b2bstrawman.verticals.VerticalModuleGuard;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.TrustAccount;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.TrustAccountLabels;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.TrustAccountRepository;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.TrustSnapshotReads;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.books.FirmCreditorListResponse.FirmCreditorAccount;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.books.FirmCreditorListResponse.FirmCreditorAfterLockEntry;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.report.ClientTrustBalancesQuery;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.report.ClientTrustBalancesQuery.AccountPart;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.report.ClientTrustBalancesQuery.FirmWideList;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;

/**
 * "Trust creditors, all accounts" (Phase 95 683A, §20.3.9.2, §20.4.6, ADR-408): the firm-wide Rule
 * 54.15 list for a month end, read from the firm-wide {@link ClientTrustBalancesQuery} assembly
 * (its account scope, FD-11) in one {@link TrustSnapshotReads} read, so a posting between two
 * accounts' reads cannot produce a false firm difference. Read-only; nothing is stored here.
 *
 * <p>683B: the response carries the month's stored firm-wide list ({@link FirmMonthlyListService},
 * read in the same snapshot) when there is one, and otherwise — every account locked but nothing
 * stored — the reason (totals that do not tie; RG-b), derived on read by the hook's own {@code
 * decide}. Rows, paging, the account order and the comparison come from {@link FirmCreditorRows},
 * shared with the stored list, so live and frozen rows map one way; {@link FirmMonthlyListService}
 * never calls into this class.
 */
@Service
public class FirmCreditorListService {

  private static final String MODULE_ID = "trust_accounting";
  static final String PERIOD_END_REFUSED = "Invalid period end";

  private final ClientTrustBalancesQuery query;
  private final TrustAccountRepository trustAccountRepository;
  private final VerticalModuleGuard moduleGuard;
  private final TrustSnapshotReads snapshotReads;
  private final FirmMonthlyListService firmMonthlyListService;
  private final Clock clock;

  public FirmCreditorListService(
      ClientTrustBalancesQuery query,
      TrustAccountRepository trustAccountRepository,
      VerticalModuleGuard moduleGuard,
      TrustSnapshotReads snapshotReads,
      FirmMonthlyListService firmMonthlyListService,
      Clock clock) {
    this.query = query;
    this.trustAccountRepository = trustAccountRepository;
    this.moduleGuard = moduleGuard;
    this.snapshotReads = snapshotReads;
    this.firmMonthlyListService = firmMonthlyListService;
    this.clock = clock;
  }

  /**
   * The list as at {@code periodEnd} (null: the last month end). The module first, then the date
   * rules (400): a month end, not in the future. Rows paged (default 50, at most 200); the totals
   * cover every row.
   */
  public FirmCreditorListResponse get(LocalDate periodEnd, Pageable pageable) {
    moduleGuard.requireModule(MODULE_ID);
    var today = LocalDate.now(clock);
    var asOf = periodEnd != null ? periodEnd : YearMonth.from(today).minusMonths(1).atEndOfMonth();
    if (!TrustMonthlyListService.isMonthEnd(asOf)) {
      throw new InvalidStateException(
          PERIOD_END_REFUSED, "The period end must be the last day of a month.");
    }
    if (asOf.isAfter(today)) {
      throw new InvalidStateException(PERIOD_END_REFUSED, "The period end cannot be in the future");
    }
    var page = FirmCreditorRows.pageOf(pageable);
    // One snapshot for every account's list, the money sides, the rows and the account names (X2)
    return snapshotReads.read(() -> build(query.assembleFirmWide(asOf), page));
  }

  private FirmCreditorListResponse build(FirmWideList list, PageRequest page) {
    var totals = list.totals();
    // The product account order (§20.3.1.7, D-3), in-scope accounts only
    var accounts =
        FirmCreditorRows.inProductOrder(
            trustAccountRepository, list.accounts(), FirmCreditorListService::account);

    var comparison = FirmCreditorRows.comparison(totals);

    // Rows paged here; only the page's rows are built (the totals cover every row)
    var rows =
        FirmCreditorRows.page(list.rows(), page, FirmCreditorRows.rowMapper(list.accounts()));

    var afterLock =
        list.accounts().stream()
            .flatMap(
                p ->
                    p.afterLock().stream()
                        .map(
                            e ->
                                new FirmCreditorAfterLockEntry(
                                    p.trustAccountId(),
                                    list.asOf(),
                                    e.transactionId(),
                                    e.transactionDate(),
                                    e.postedAt(),
                                    e.typeLabel(),
                                    e.clientName(),
                                    e.reference(),
                                    e.cashbookEffect())))
            .toList();

    // 683B: the month's stored list when there is one; else, every account locked, why not
    // (totals that do not tie, RG-b). The one direction between the two services: this view
    // reads the stored list.
    var storedList = firmMonthlyListService.storedSummary(list.asOf());
    var notStoredReason = storedList == null ? FirmMonthlyListService.notStoredReason(list) : null;

    return new FirmCreditorListResponse(
        list.asOf(),
        totals.fullyLocked(),
        accounts,
        comparison,
        rows,
        afterLock,
        totals.interAccountNote(),
        storedList,
        notStoredReason);
  }

  private static FirmCreditorAccount account(TrustAccount account, AccountPart part) {
    return new FirmCreditorAccount(
        account.getId(),
        account.getAccountName(),
        TrustAccountLabels.maskedLast4(account.getAccountNumber()),
        account.getAccountType(),
        account.getInvestmentBasis(),
        account.getStatus(),
        part.source(),
        part.sourceNote(),
        part.monthlyListId(),
        part.lockedOn(),
        part.moneySide(),
        part.bankKnown(),
        part.creditorTotal());
  }
}
