package io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.books;

import io.b2mash.b2b.b2bstrawman.audit.AuditEventBuilder;
import io.b2mash.b2b.b2bstrawman.audit.AuditService;
import io.b2mash.b2b.b2bstrawman.exception.ResourceNotFoundException;
import io.b2mash.b2b.b2bstrawman.member.MemberNameResolver;
import io.b2mash.b2b.b2bstrawman.verticals.VerticalModuleGuard;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.TrustAccountLabels;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.TrustAccountRepository;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.books.FirmCreditorListResponse.FirmCreditorComparison;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.books.FirmCreditorListResponse.FirmCreditorRow;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.books.FirmMonthlyListResponse.FirmMonthlyListSummary;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.report.ClientTrustBalancesQuery;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.report.ClientTrustBalancesQuery.AccountPart;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.report.ClientTrustBalancesQuery.FirmWideList;
import java.time.Clock;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PagedModel;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * The stored firm-wide monthly trust creditor list (Phase 95 683B, §20.3.9.3, ADR-408, L-1, FD-1).
 *
 * <ul>
 *   <li>{@link #onMonthlyListLocked} / {@link #lockIfComplete} — when an account's month-end list
 *       locks ({@link TrustMonthlyListService#lock}, which publishes {@link
 *       TrustMonthlyListLockedEvent}), in the completion's own transaction: if that was the last
 *       in-scope account (FD-11), the totals tie and no in-scope list has an entry recorded after
 *       its lock, one firm-wide row is written, from the locked lists only. Otherwise nothing is
 *       stored and one line is logged, ids only (P-1 (a)). Never refuses the completion (HB-12).
 *   <li>{@link #list} / {@link #get} — the stored lists; one with its rows paged.
 *   <li>{@link #notStoredReason} — the all-accounts page's "Not stored: …" sentence, derived on
 *       read by the same {@link #decide} as the hook; nothing extra is persisted.
 * </ul>
 *
 * <p>HB-12 holds by construction, not by catching: Postgres aborts the transaction on any SQL
 * error, and an exception through any {@code @Transactional} proxy marks the completion
 * rollback-only even if caught (no savepoints: the JPA transaction manager does not allow nested
 * transactions). So every predictable failure is made unreachable before the insert — the firm-list
 * advisory lock first, then "a row exists already" (so the UNIQUE backstop is never hit), then
 * "every in-scope account locked" (so the assembly reads locked lists only, never the heavier live
 * list), then the late-entry and difference checks (so the {@code difference = 0} CHECK never
 * fires) — and the insert is flushed inside the handler, so nothing is deferred to the commit. The
 * {@code catch} in {@link #onMonthlyListLocked} is the last line only.
 *
 * <p>Lock order (HB-7, P-6): the completion holds the reconciliation, the statement and the account
 * row ({@code FOR UPDATE}); the firm-list advisory lock comes after the account row and no row lock
 * is taken after it. No posting takes it. Two completions locking the month's last two accounts at
 * once: the first holds the advisory lock to its commit and sees the other's list uncommitted (not
 * locked yet), so it stores nothing; the second waits, then sees both lists and stores the row.
 *
 * <p>The only {@code report} dependency is the {@link ClientTrustBalancesQuery#assembleFirmWide}
 * surface and its public records and constants (D-211, D-222). Unlike the page's reads, the hook
 * reads in the completion transaction (not {@code TrustSnapshotReads}): a new transaction could not
 * see the list this completion just locked.
 */
@Service
public class FirmMonthlyListService {

  private static final Logger log = LoggerFactory.getLogger(FirmMonthlyListService.class);

  private static final String MODULE_ID = "trust_accounting";

  /** P-1 (a): every account locked, but an entry was recorded after one of the locks. */
  static final String NOT_STORED_LATE_ENTRY =
      "Not stored: an entry dated in or before this month was recorded after one of the accounts"
          + " was locked.";

  /** P-1 (a): every account locked, no late entry, but the totals do not tie. */
  static final String NOT_STORED_NOT_TIED =
      "Not stored: the accounts' locked lists do not add up to the trust money held.";

  /** What a firm-wide month allows (P-1 (a)). */
  enum Outcome {
    NOT_ALL_LOCKED,
    LATE_ENTRY,
    NOT_TIED,
    STORE
  }

  private final TrustFirmMonthlyListRepository repository;
  private final TrustMonthlyListRepository monthlyListRepository;
  private final TrustAccountRepository trustAccountRepository;
  private final ClientTrustBalancesQuery query;
  private final MemberNameResolver memberNameResolver;
  private final AuditService auditService;
  private final VerticalModuleGuard moduleGuard;
  private final Clock clock;

  public FirmMonthlyListService(
      TrustFirmMonthlyListRepository repository,
      TrustMonthlyListRepository monthlyListRepository,
      TrustAccountRepository trustAccountRepository,
      ClientTrustBalancesQuery query,
      MemberNameResolver memberNameResolver,
      AuditService auditService,
      VerticalModuleGuard moduleGuard,
      Clock clock) {
    this.repository = repository;
    this.monthlyListRepository = monthlyListRepository;
    this.trustAccountRepository = trustAccountRepository;
    this.query = query;
    this.memberNameResolver = memberNameResolver;
    this.auditService = auditService;
    this.moduleGuard = moduleGuard;
    this.clock = clock;
  }

  /**
   * What the firm-wide list for a month allows: not every in-scope account locked (including no
   * account in scope, D-218); an entry recorded after an in-scope list's lock and dated on or
   * before the month end ({@code adjustmentsSinceLock} not empty); totals that do not tie; or
   * store.
   */
  static Outcome decide(FirmWideList list) {
    if (!list.totals().fullyLocked()) {
      return Outcome.NOT_ALL_LOCKED;
    }
    if (list.accounts().stream().anyMatch(p -> !p.afterLock().isEmpty())) {
      return Outcome.LATE_ENTRY;
    }
    if (list.totals().difference().signum() != 0) {
      return Outcome.NOT_TIED;
    }
    return Outcome.STORE;
  }

  /**
   * The all-accounts page's reason when every account is locked but no list is stored (P-1 (a));
   * null otherwise — also for a month that would store but has no row (locked before 683B, P-12).
   */
  static String notStoredReason(FirmWideList list) {
    return switch (decide(list)) {
      case LATE_ENTRY -> NOT_STORED_LATE_ENTRY;
      case NOT_TIED -> NOT_STORED_NOT_TIED;
      case NOT_ALL_LOCKED, STORE -> null;
    };
  }

  /**
   * Runs on the completing thread, in the completion transaction, as soon as the account's list is
   * locked (synchronous; the app has no async event multicaster). Never throws into the completion
   * (HB-12): see the class comment; the catch only logs, ids only.
   */
  @EventListener
  @Transactional(propagation = Propagation.MANDATORY)
  public void onMonthlyListLocked(TrustMonthlyListLockedEvent event) {
    try {
      lockIfComplete(event.periodEnd(), event.lockedBy());
    } catch (RuntimeException e) {
      log.error(
          "Firm monthly list for {} not stored after list {} locked: unexpected failure",
          event.periodEnd(),
          event.monthlyListId(),
          e);
    }
  }

  /**
   * ADR-408, P-1 (a): stores the firm-wide list for {@code periodEnd} if every in-scope account's
   * list is locked, none has an entry recorded after its lock and the totals tie. Joins the
   * caller's transaction; reads and one insert; takes the firm-list advisory lock and no row lock.
   */
  void lockIfComplete(LocalDate periodEnd, UUID lockedBy) {
    repository.lockFirmList(); // P-6, first: see the class comment (lock order)
    if (repository.existsByPeriodEnd(periodEnd)) {
      return; // the other completion stored it
    }
    var scope = trustAccountRepository.findInScopeForMonth(periodEnd);
    if (scope.isEmpty()
        || scope.stream()
            .anyMatch(
                a ->
                    monthlyListRepository
                        .findByTrustAccountIdAndPeriodEnd(a.getId(), periodEnd)
                        .isEmpty())) {
      return; // not the last account: no live list is assembled on this path
    }
    var list = query.assembleFirmWide(periodEnd); // locked lists only now
    switch (decide(list)) {
      case NOT_ALL_LOCKED -> {
        return;
      }
      case LATE_ENTRY -> {
        log.info(
            "Firm monthly list for {} not stored: an entry was recorded after a lock (accounts {})",
            periodEnd,
            idsOf(list));
        return;
      }
      case NOT_TIED -> {
        log.error(
            "Firm monthly list for {} not stored: the locked lists do not tie (accounts {})",
            periodEnd,
            idsOf(list));
        return;
      }
      case STORE -> {
        // below
      }
    }
    var totals = list.totals();
    var stored =
        repository.saveAndFlush(
            new TrustFirmMonthlyList(
                periodEnd,
                frozenAccounts(list),
                frozenLines(list),
                totals.creditorTotal(),
                totals.bankTotal(),
                totals.investmentAccountTotal(),
                totals.difference(),
                lockedBy,
                clock.instant()));

    var details = new LinkedHashMap<String, Object>();
    details.put("period_end", periodEnd.toString());
    details.put("account_count", stored.getAccounts().size());
    details.put("creditor_total", stored.getCreditorTotal().toString());
    auditService.log(
        AuditEventBuilder.builder()
            .eventType("trust_firm_monthly_list.locked")
            .entityType("trust_firm_monthly_list")
            .entityId(stored.getId())
            .details(details)
            .build());
  }

  /** The stored lists, newest month end first. */
  @Transactional(readOnly = true)
  public List<FirmMonthlyListSummary> list() {
    moduleGuard.requireModule(MODULE_ID);
    var lists = repository.findAllByOrderByPeriodEndDesc();
    var names =
        memberNameResolver.resolveNames(
            lists.stream().map(TrustFirmMonthlyList::getLockedBy).collect(Collectors.toSet()));
    return lists.stream().map(l -> summary(l, names.get(l.getLockedBy()))).toList();
  }

  /**
   * One stored list: the frozen accounts and comparison, the frozen rows paged (default 50, at most
   * 200; the totals cover every row); 404 on an unknown id (another tenant's id included).
   */
  @Transactional(readOnly = true)
  public FirmMonthlyListResponse get(UUID id, Pageable pageable) {
    moduleGuard.requireModule(MODULE_ID);
    var stored =
        repository
            .findById(id)
            .orElseThrow(() -> new ResourceNotFoundException("TrustFirmMonthlyList", id));
    var page = FirmCreditorListService.pageOf(pageable);
    var all = stored.getLines();
    int from = (int) Math.min(page.getOffset(), all.size());
    int to = (int) Math.min(page.getOffset() + page.getPageSize(), all.size());
    var rows = new PagedModel<>(new PageImpl<>(all.subList(from, to), page, all.size()));
    var comparison =
        new FirmCreditorComparison(
            stored.getCreditorTotal(),
            stored.getBankTotal(),
            stored.getInvestmentAccountTotal(),
            stored.getDifference(),
            ClientTrustBalancesQuery.TRUST_CASH_NOTE);
    return new FirmMonthlyListResponse(
        stored.getId(),
        stored.getPeriodEnd(),
        stored.getAccounts(),
        comparison,
        rows,
        stored.getLockedBy(),
        memberNameResolver.resolveNameOrNull(stored.getLockedBy()),
        stored.getLockedAt(),
        LocalDate.ofInstant(stored.getLockedAt(), clock.getZone()));
  }

  /**
   * The stored list for {@code periodEnd}, or null: the all-accounts view's reference to it. Reads
   * in the caller's transaction (the view's snapshot read).
   */
  public FirmMonthlyListSummary storedSummary(LocalDate periodEnd) {
    return repository
        .findByPeriodEnd(periodEnd)
        .map(l -> summary(l, memberNameResolver.resolveNameOrNull(l.getLockedBy())))
        .orElse(null);
  }

  /** A stored list's summary ({@code lockedOn}: the SA date of the lock). */
  private FirmMonthlyListSummary summary(TrustFirmMonthlyList stored, String lockedByName) {
    return new FirmMonthlyListSummary(
        stored.getId(),
        stored.getPeriodEnd(),
        stored.getAccounts().size(),
        stored.getCreditorTotal(),
        stored.getLockedBy(),
        lockedByName,
        stored.getLockedAt(),
        LocalDate.ofInstant(stored.getLockedAt(), clock.getZone()));
  }

  /** The in-scope accounts as frozen, in the product account order (D-216); last four only. */
  private List<FirmMonthlyListAccount> frozenAccounts(FirmWideList list) {
    Map<UUID, AccountPart> parts =
        list.accounts().stream()
            .collect(Collectors.toMap(AccountPart::trustAccountId, Function.identity()));
    return trustAccountRepository.findAllOrdered(true).stream()
        .filter(a -> parts.containsKey(a.getId()))
        .map(
            a -> {
              var part = parts.get(a.getId());
              return new FirmMonthlyListAccount(
                  a.getId(),
                  a.getAccountName(),
                  TrustAccountLabels.maskedLast4(a.getAccountNumber()),
                  a.getAccountType(),
                  a.getInvestmentBasis(),
                  part.monthlyListId(),
                  part.lockedOn().toString(),
                  part.moneySide(),
                  part.creditorTotal());
            })
        .toList();
  }

  /** Every firm-wide row (not a page), typed as the view types them. */
  private static List<FirmCreditorRow> frozenLines(FirmWideList list) {
    var accountCounts = FirmCreditorListService.accountCounts(list.accounts());
    return list.rows().stream().map(r -> FirmCreditorListService.row(r, accountCounts)).toList();
  }

  private static List<UUID> idsOf(FirmWideList list) {
    return list.accounts().stream().map(AccountPart::trustAccountId).toList();
  }
}
