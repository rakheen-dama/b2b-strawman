package io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.books;

import io.b2mash.b2b.b2bstrawman.exception.InvalidStateException;
import io.b2mash.b2b.b2bstrawman.verticals.VerticalModuleGuard;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.TrustAccount;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.TrustAccountLabels;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.TrustAccountRepository;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.TrustSnapshotReads;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.books.FirmCreditorListResponse.FirmCreditorAccount;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.books.FirmCreditorListResponse.FirmCreditorAfterLockEntry;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.books.FirmCreditorListResponse.FirmCreditorComparison;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.books.FirmCreditorListResponse.FirmCreditorRow;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.report.ClientTrustBalancesQuery;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.report.ClientTrustBalancesQuery.AccountPart;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.report.ClientTrustBalancesQuery.FirmWideList;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PagedModel;
import org.springframework.stereotype.Service;

/**
 * "Trust creditors, all accounts" (Phase 95 683A, §20.3.9.2, §20.4.6, ADR-408): the firm-wide Rule
 * 54.15 list for a month end, read from the firm-wide {@link ClientTrustBalancesQuery} assembly
 * (its account scope, FD-11) in one {@link TrustSnapshotReads} read, so a posting between two
 * accounts' reads cannot produce a false firm difference. Read-only; nothing is stored here.
 *
 * <p>683B: the response carries the month's stored firm-wide list ({@link FirmMonthlyListService},
 * read in the same snapshot) when there is one, and otherwise — every account locked but nothing
 * stored — the P-1 (a) reason, derived on read by the hook's own {@code decide}. {@link #row} and
 * {@link #accountCounts} are shared with the stored list, so live and frozen rows map one way.
 */
@Service
public class FirmCreditorListService {

  private static final String MODULE_ID = "trust_accounting";
  static final int DEFAULT_PAGE_SIZE = 50;
  static final int MAX_PAGE_SIZE = 200;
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
    var page = pageOf(pageable);
    // One snapshot for every account's list, the money sides, the rows and the account names (X2)
    return snapshotReads.read(() -> build(query.assembleFirmWide(asOf), page));
  }

  /** The requested page of rows: default 50, at most 200 (683A; 683B's stored list too). */
  static PageRequest pageOf(Pageable pageable) {
    int number = pageable.isPaged() ? pageable.getPageNumber() : 0;
    int size =
        pageable.isPaged()
            ? Math.max(1, Math.min(MAX_PAGE_SIZE, pageable.getPageSize()))
            : DEFAULT_PAGE_SIZE;
    return PageRequest.of(number, size);
  }

  private FirmCreditorListResponse build(FirmWideList list, PageRequest page) {
    var totals = list.totals();
    var parts =
        list.accounts().stream()
            .collect(Collectors.toMap(AccountPart::trustAccountId, Function.identity()));
    // The product account order (§20.3.1.7, D-3), in-scope accounts only
    var accounts =
        trustAccountRepository.findAllOrdered(true).stream()
            .filter(a -> parts.containsKey(a.getId()))
            .map(a -> account(a, parts.get(a.getId())))
            .toList();

    var comparison =
        new FirmCreditorComparison(
            totals.creditorTotal(),
            totals.bankTotal(),
            totals.investmentAccountTotal(),
            totals.difference(),
            totals.trustCashNote());

    // Rows paged here; only the page's rows are built (the totals cover every row)
    var allRows = list.rows();
    int from = (int) Math.min(page.getOffset(), allRows.size());
    int to = (int) Math.min(page.getOffset() + page.getPageSize(), allRows.size());
    var accountCounts = accountCounts(list.accounts());
    var pageRows = allRows.subList(from, to).stream().map(r -> row(r, accountCounts)).toList();
    var rows = new PagedModel<>(new PageImpl<>(pageRows, page, allRows.size()));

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

    // 683B: the month's stored list when there is one; else, every account locked, why not (P-1
    // (a))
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

  /**
   * Per client, the number of in-scope accounts with a line for them (general or invested), counted
   * once per account: one pass over the lines.
   */
  static Map<UUID, Integer> accountCounts(List<AccountPart> parts) {
    var counts = new HashMap<UUID, Integer>();
    for (var part : parts) {
      part.lines().stream()
          .filter(
              l ->
                  l.clientId() != null
                      && (l.kind() == CreditorLine.Kind.CLIENT
                          || l.kind() == CreditorLine.Kind.CLIENT_INVESTMENT))
          .map(CreditorLine::clientId)
          .distinct()
          .forEach(clientId -> counts.merge(clientId, 1, Integer::sum));
    }
    return counts;
  }

  /**
   * A report row as a typed row. A person's {@code accountCount} is the number of accounts with a
   * line for them (general or invested); every other row is one account's line.
   */
  static FirmCreditorRow row(Map<String, Object> r, Map<UUID, Integer> accountCounts) {
    var kind = CreditorLine.Kind.valueOf((String) r.get(ClientTrustBalancesQuery.KIND));
    var clientId = (UUID) r.get(ClientTrustBalancesQuery.CUSTOMER_ID);
    int accountCount =
        kind == CreditorLine.Kind.CLIENT && clientId != null
            ? accountCounts.getOrDefault(clientId, 1)
            : 1;
    return new FirmCreditorRow(
        kind,
        (String) r.get(ClientTrustBalancesQuery.CLIENT_NAME),
        clientId,
        (UUID) r.get(ClientTrustBalancesQuery.TRUST_ACCOUNT_ID),
        accountCount,
        (BigDecimal) r.get(ClientTrustBalancesQuery.GENERAL_BALANCE),
        (BigDecimal) r.get(ClientTrustBalancesQuery.INVESTED_BALANCE),
        (BigDecimal) r.get(ClientTrustBalancesQuery.BALANCE),
        (String) r.get(ClientTrustBalancesQuery.RECEIVED_DATE),
        (String) r.get(ClientTrustBalancesQuery.BANK_DESCRIPTION),
        (String) r.get(ClientTrustBalancesQuery.SOURCE));
  }
}
