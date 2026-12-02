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
 * accounts' reads cannot produce a false firm difference. Read-only; nothing is stored.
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
  private final Clock clock;

  public FirmCreditorListService(
      ClientTrustBalancesQuery query,
      TrustAccountRepository trustAccountRepository,
      VerticalModuleGuard moduleGuard,
      TrustSnapshotReads snapshotReads,
      Clock clock) {
    this.query = query;
    this.trustAccountRepository = trustAccountRepository;
    this.moduleGuard = moduleGuard;
    this.snapshotReads = snapshotReads;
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
    int number = pageable.isPaged() ? pageable.getPageNumber() : 0;
    int size =
        pageable.isPaged()
            ? Math.max(1, Math.min(MAX_PAGE_SIZE, pageable.getPageSize()))
            : DEFAULT_PAGE_SIZE;
    var page = PageRequest.of(number, size);
    // One snapshot for every account's list, the money sides, the rows and the account names (X2)
    return snapshotReads.read(() -> build(query.assembleFirmWide(asOf), page));
  }

  private FirmCreditorListResponse build(FirmWideList list, PageRequest page) {
    var summary = list.summary();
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
            (BigDecimal) summary.get("creditorTotal"),
            (BigDecimal) summary.get("bankTotal"),
            (BigDecimal) summary.get("investmentAccountTotal"),
            (BigDecimal) summary.get("difference"),
            (String) summary.get("trustCashNote"));

    var allRows = list.rows().stream().map(r -> row(r, list.accounts())).toList();
    int from = (int) Math.min(page.getOffset(), allRows.size());
    int to = (int) Math.min(page.getOffset() + page.getPageSize(), allRows.size());
    var rows = new PagedModel<>(new PageImpl<>(allRows.subList(from, to), page, allRows.size()));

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

    return new FirmCreditorListResponse(
        list.asOf(),
        Boolean.TRUE.equals(summary.get("fullyLocked")),
        accounts,
        comparison,
        rows,
        afterLock,
        (String) summary.get("interAccountNote"));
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
   * A report row as a typed row. A person's {@code accountCount} is the number of accounts with a
   * line for them (general or invested); every other row is one account's line.
   */
  private static FirmCreditorRow row(Map<String, Object> r, List<AccountPart> parts) {
    var kind = CreditorLine.Kind.valueOf((String) r.get("kind"));
    var clientId = (UUID) r.get("customerId");
    int accountCount =
        kind == CreditorLine.Kind.CLIENT && clientId != null
            ? (int)
                parts.stream()
                    .filter(
                        p ->
                            p.lines().stream()
                                .anyMatch(
                                    l ->
                                        clientId.equals(l.clientId())
                                            && (l.kind() == CreditorLine.Kind.CLIENT
                                                || l.kind()
                                                    == CreditorLine.Kind.CLIENT_INVESTMENT)))
                    .count()
            : 1;
    return new FirmCreditorRow(
        kind,
        (String) r.get("clientName"),
        clientId,
        (UUID) r.get("trustAccountId"),
        accountCount,
        (BigDecimal) r.get("generalBalance"),
        (BigDecimal) r.get("investedBalance"),
        (BigDecimal) r.get("balance"),
        (String) r.get("receivedDate"),
        (String) r.get("bankDescription"),
        (String) r.get("source"));
  }
}
