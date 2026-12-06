package io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.books;

import io.b2mash.b2b.b2bstrawman.audit.AuditEventBuilder;
import io.b2mash.b2b.b2bstrawman.audit.AuditService;
import io.b2mash.b2b.b2bstrawman.exception.ResourceNotFoundException;
import io.b2mash.b2b.b2bstrawman.member.MemberNameResolver;
import io.b2mash.b2b.b2bstrawman.verticals.VerticalModuleGuard;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.FinalReconciliationWindow;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.TrustAccountLabels;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.TrustAccountRepository;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.TrustAccountStatus;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.TrustAccountType;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.books.FirmCreditorListResponse.FirmCreditorComparison;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.books.FirmMonthlyListResponse.FirmMonthlyListSummary;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.books.FirmMonthlyListResponse.LateEntriesPosition;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.report.ClientTrustBalancesQuery;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.report.ClientTrustBalancesQuery.AccountPart;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.report.ClientTrustBalancesQuery.FirmWideList;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;
import org.springframework.data.domain.Pageable;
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
 *       in-scope account (FD-11), one firm-wide row is written, from the locked lists only. RG-b
 *       (founder 2026-12-05, P-1 reversed; supersedes P-1 (a)): also when an in-scope list has
 *       entries recorded after its lock and dated on or before its period end — those late entries
 *       are frozen with the row (one INFO line, ids only). Totals that do not tie with no late
 *       entry store nothing (one ERROR line, ids only). Never refuses the completion (HB-12).
 *   <li>A closed account carried forward (RG-a2 fix round 1, founder ruling 2026-12-05, option A):
 *       in a month after its closing month, a closed account whose cashbook is not zero is in scope
 *       and its locked closing-month list is its list ({@link
 *       FinalReconciliationWindow#listMonthEnd}) — for "every in-scope account locked" and for the
 *       totals. A stored account row then names that list ({@code monthlyListId}, whose period end
 *       is the closing month's): no extra column. When the closing month's list is the one that
 *       locks, the later months that were waiting only for it are tried too ({@link
 *       #onMonthlyListLocked}).
 *   <li>{@link #list} / {@link #get} — the stored lists; one with its rows paged, its late entries
 *       and the position with them counted ({@link #withLateEntries}, derived on read from the
 *       stored figures and entries: the timing sentence, or the shortfall warning when that
 *       position is a deficit — the RG-b display rule).
 *   <li>{@link #notStoredReason} — the all-accounts page's "Not stored: …" sentence (totals that do
 *       not tie), derived on read by the same {@link #decide} as the hook; nothing extra is
 *       persisted.
 * </ul>
 *
 * <p>HB-12 holds by ordering, not by catching. The hook runs inside the completing lock's
 * transaction (ADR-408, §20.3.9.3; D-219, D-223). Postgres aborts the transaction on any SQL error,
 * and an exception through any Spring proxy ({@code @Transactional} services, Spring Data
 * repositories) marks the completion rollback-only even if caught (no savepoints: the JPA
 * transaction manager does not allow nested transactions). So every predictable failure is ordered
 * out before the insert — the firm-list advisory lock first, then "a row exists already" (so the
 * UNIQUE constraint is never hit), then "every in-scope account locked" (so the assembly reads
 * locked lists only, never the heavier live list), then the late-entry and difference checks (a
 * non-zero difference is stored only with late entries, so V42's {@code difference = 0 OR late
 * entries} CHECK never fires); the UNIQUE constraint and the CHECK are backstops, and reaching
 * either would fail the completion. The firm row is flushed inside the handler; its audit row is
 * flushed with the completion's own audit rows (the same exposure as those). An unpredictable
 * database failure inside the shared transaction (connection loss, an engine error) fails the
 * completion exactly as it would fail the completion's own writes (D-231). The {@code catch} in
 * {@link #onMonthlyListLocked} handles only a plain Java exception thrown outside a Spring proxy
 * (for example in the mapping); anything through a proxy fails the completion.
 *
 * <p>Lock order (HB-7, P-6): the completion holds the reconciliation, the statement and the account
 * row ({@code FOR UPDATE}); the firm-list advisory lock comes after the account row and no row lock
 * is taken after it. No posting takes it. Two completions locking the month's last two accounts at
 * once: the first holds the advisory lock to its commit and sees the other's list uncommitted (not
 * locked yet), so it stores nothing; the second waits, then sees both lists and stores the row.
 *
 * <p>One snapshot at READ COMMITTED (RG-b fix round 1, CodeRabbit on PR #1950): the hook reads in
 * the completion's transaction, at the default READ COMMITTED isolation, and no posting takes the
 * advisory lock or a lock the completion holds, so a posting can commit between two of the hook's
 * statements. The figures are safe: every in-scope list is locked before the assembly and a locked
 * list never changes. The late entries are not: they are read for every list in one statement
 * ({@link TrustMonthlyListService#entriesSinceLock}), so a two-leg entry across two accounts (a
 * section 86(3) placement or withdrawal) committed during the hook is frozen whole or not at all —
 * never one leg, which would show a false difference (a false shortfall warning for a withdrawal).
 * The isolation is left as it is: a REPEATABLE READ or SERIALIZABLE completion could fail on a
 * serialization conflict, which would break HB-12.
 *
 * <p>Rows, paging, the account order and the comparison come from {@link FirmCreditorRows}, shared
 * with the live view; this class does not call {@link FirmCreditorListService} (that one reads
 * {@link #storedSummary} and {@link #notStoredReason}, one direction only).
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

  /**
   * P-1 (a), kept by RG-b: every account locked, no late entry, but the totals do not tie. The
   * attorney pack's text (RG-1 §4, row 2; RG-d).
   */
  static final String NOT_STORED_NOT_TIED =
      "No locked firm-wide list for this month. The accounts' locked lists do not add up to the"
          + " trust money held. Investigate now: a shortfall must be reported to the Legal Practice"
          + " Council (rule 54.14.10).";

  /**
   * RG-b: a stored list with late entries whose position with them counted ties (RG-d: only then —
   * a surplus is {@link #LATE_ENTRIES_SURPLUS}). The attorney pack's proposed sentence (RG-1 §4,
   * row 1) without its first sentence ("No locked firm-wide list for this month."), which no longer
   * holds: the list is stored.
   */
  static final String LATE_ENTRIES_TIMING =
      "An entry dated in or before this month was recorded after an account's list was locked."
          + " The difference shown comes from that timing, not from a shortfall. See 'Entered"
          + " after a list was locked'.";

  /**
   * RG-b: a stored list with late entries whose position with them counted is a deficit — a
   * possible shortfall to report (rule 54.14.10). Drafted on RG-1 §4 row 2's words; for the
   * founder's wording list.
   */
  static final String LATE_ENTRIES_SHORTFALL =
      "An entry dated in or before this month was recorded after an account's list was locked."
          + " With those entries counted, the trust money held is less than the trust creditors:"
          + " this may be a shortfall. Investigate now: a shortfall must be reported to the Legal"
          + " Practice Council (rule 54.14.10). See 'Entered after a list was locked'.";

  /**
   * RG-d (from #1950 review A): a stored list with late entries whose position with them counted
   * shows more money than trust creditors — not a shortfall (rule 54.14.8 is one-way), but not a
   * timing effect either, since it still does not tie. Drafted; for the founder's wording list.
   */
  static final String LATE_ENTRIES_SURPLUS =
      "An entry dated in or before this month was recorded after an account's list was locked."
          + " With those entries counted, the trust money held is more than the trust creditors:"
          + " the figures do not add up, but this is not a shortfall. Find the cause of the"
          + " difference. See 'Entered after a list was locked'.";

  /** What a firm-wide month allows (RG-b; P-1 (a) before it). */
  enum Outcome {
    NOT_ALL_LOCKED,
    STORE_WITH_LATE_ENTRIES,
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
   * account in scope, D-218); store with the late entries — an entry recorded after an in-scope
   * list's lock and dated on or before its period end ({@code adjustmentsSinceLock} not empty),
   * whatever the locked lists' difference (RG-b); totals that do not tie with no late entry; or
   * store.
   */
  static Outcome decide(FirmWideList list) {
    if (!list.totals().fullyLocked()) {
      return Outcome.NOT_ALL_LOCKED;
    }
    if (list.accounts().stream().anyMatch(p -> !p.afterLock().isEmpty())) {
      return Outcome.STORE_WITH_LATE_ENTRIES;
    }
    if (list.totals().difference().signum() != 0) {
      return Outcome.NOT_TIED;
    }
    return Outcome.STORE;
  }

  /**
   * The all-accounts page's reason when every account is locked but no list is stored: the totals
   * do not tie with no late entry. Null otherwise — also for a month that would store but has no
   * row (its last list locked before 683B, or, with late entries, before RG-b: P-12, nothing is
   * back-filled).
   */
  static String notStoredReason(FirmWideList list) {
    return switch (decide(list)) {
      case NOT_TIED -> NOT_STORED_NOT_TIED;
      case NOT_ALL_LOCKED, STORE_WITH_LATE_ENTRIES, STORE -> null;
    };
  }

  /**
   * The position with a stored list's late entries counted, and its sentence (RG-b display rule,
   * founder 2026-12-05; see {@link FirmMonthlyListResponse.LateEntriesPosition}); null when the
   * list has no late entry. Each entry's cashbook effect moves its account's money side (an
   * investment account's into the investment total, any other into the banking total) and its
   * creditor effect ({@link FirmMonthlyListLateEntry#creditorEffect}) the trust creditors.
   */
  static LateEntriesPosition withLateEntries(TrustFirmMonthlyList stored) {
    var lateEntries = stored.getLateEntries();
    if (lateEntries.isEmpty()) {
      return null;
    }
    var investmentAccounts =
        stored.getAccounts().stream()
            .filter(a -> a.accountType() == TrustAccountType.INVESTMENT)
            .map(FirmMonthlyListAccount::trustAccountId)
            .collect(Collectors.toSet());
    var creditorTotal = stored.getCreditorTotal();
    var bankTotal = stored.getBankTotal();
    var investmentAccountTotal = stored.getInvestmentAccountTotal();
    for (var entry : lateEntries) {
      creditorTotal = creditorTotal.add(entry.creditorEffect());
      var cashbook = entry.cashbookEffect() != null ? entry.cashbookEffect() : BigDecimal.ZERO;
      if (investmentAccounts.contains(entry.trustAccountId())) {
        investmentAccountTotal = investmentAccountTotal.add(cashbook);
      } else {
        bankTotal = bankTotal.add(cashbook);
      }
    }
    var difference = creditorTotal.subtract(bankTotal).subtract(investmentAccountTotal);
    boolean possibleShortfall = difference.signum() > 0; // money less than the trust creditors
    return new LateEntriesPosition(
        new FirmCreditorComparison(
            creditorTotal,
            bankTotal,
            investmentAccountTotal,
            difference,
            ClientTrustBalancesQuery.TRUST_CASH_NOTE),
        possibleShortfall,
        switch (difference.signum()) {
          case 1 -> LATE_ENTRIES_SHORTFALL;
          case 0 -> LATE_ENTRIES_TIMING;
          default -> LATE_ENTRIES_SURPLUS; // money more than the trust creditors
        });
  }

  /**
   * Runs on the completing thread, in the completion transaction, as soon as the account's list is
   * locked (synchronous; the app has no async event multicaster). Does not throw into the
   * completion (HB-12): see the class comment — the catch logs (ids only) a plain Java exception
   * thrown outside a Spring proxy; a failure through a proxy has already marked the shared
   * transaction rollback-only and fails the completion (D-231).
   */
  @EventListener
  @Transactional(propagation = Propagation.MANDATORY)
  public void onMonthlyListLocked(TrustMonthlyListLockedEvent event) {
    try {
      lockIfComplete(event.periodEnd(), event.lockedBy());
      for (var later : carriedMonthEnds(event)) {
        lockIfComplete(later, event.lockedBy());
      }
    } catch (RuntimeException e) {
      log.error(
          "Firm monthly list for {} not stored after list {} locked: unexpected failure outside a"
              + " Spring proxy (a failure through a proxy would fail the completion, D-231)",
          event.periodEnd(),
          event.monthlyListId(),
          e);
    }
  }

  /**
   * ADR-408, RG-b: stores the firm-wide list for {@code periodEnd} if every in-scope account's list
   * is locked and either some list has entries recorded after its lock (frozen with the row) or the
   * totals tie. Joins the caller's transaction; reads and one insert; takes the firm-list advisory
   * lock and no row lock.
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
                        .findByTrustAccountIdAndPeriodEnd(
                            a.getId(), FinalReconciliationWindow.listMonthEnd(a, periodEnd))
                        .isEmpty())) {
      return; // not the last account: no live list is assembled on this path
    }
    var list = query.assembleFirmWide(periodEnd); // locked lists only now
    var outcome = decide(list);
    switch (outcome) {
      case NOT_ALL_LOCKED -> {
        return;
      }
      case NOT_TIED -> {
        log.error(
            "Firm monthly list for {} not stored: the locked lists do not tie (accounts {})",
            periodEnd,
            idsOf(list));
        return;
      }
      case STORE, STORE_WITH_LATE_ENTRIES -> {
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
                frozenLateEntries(list),
                lockedBy,
                clock.instant()));
    if (outcome == Outcome.STORE_WITH_LATE_ENTRIES) {
      log.info(
          "Firm monthly list for {} stored with entries recorded after a lock (accounts {})",
          periodEnd,
          idsOf(list));
    }

    var details = new LinkedHashMap<String, Object>();
    details.put("period_end", periodEnd.toString());
    details.put("account_count", stored.getAccounts().size());
    details.put("creditor_total", stored.getCreditorTotal().toString());
    details.put("late_entry_count", stored.getLateEntries().size());
    auditService.log(
        AuditEventBuilder.builder()
            .eventType("trust_firm_monthly_list.locked")
            .entityType("trust_firm_monthly_list")
            .entityId(stored.getId())
            .details(details)
            .build());
  }

  /**
   * The later month ends to try after {@code event} (RG-a2 fix round 1, option A): when the list
   * that locked is a closed account's closing-month list, that list is the account's list for every
   * later month too, so a later firm-wide month whose other accounts locked first was waiting only
   * for it. Every month end after the closing month up to the latest locked per-account list (a
   * later month in which no account has locked a list is left alone: nothing else would store it
   * either); none otherwise. Each is tried by {@link #lockIfComplete}, so the order of failures and
   * the lock order are the same as for the event's own month (the advisory lock is re-entered, no
   * row lock is taken). Reads only; the account row is the one the completion already holds.
   */
  private List<LocalDate> carriedMonthEnds(TrustMonthlyListLockedEvent event) {
    var account = trustAccountRepository.findById(event.trustAccountId()).orElse(null);
    if (account == null
        || account.getStatus() != TrustAccountStatus.CLOSED
        || !event.periodEnd().equals(FinalReconciliationWindow.closingMonthEnd(account))) {
      return List.of();
    }
    var latest = monthlyListRepository.findLatestPeriodEnd().orElse(null);
    var months = new ArrayList<LocalDate>();
    for (var month = YearMonth.from(event.periodEnd()).plusMonths(1);
        latest != null && !month.atEndOfMonth().isAfter(latest);
        month = month.plusMonths(1)) {
      months.add(month.atEndOfMonth());
    }
    return months;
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
    var rows = FirmCreditorRows.page(stored.getLines(), FirmCreditorRows.pageOf(pageable));
    return new FirmMonthlyListResponse(
        stored.getId(),
        stored.getPeriodEnd(),
        stored.getAccounts(),
        FirmCreditorRows.comparison(stored),
        rows,
        stored.getLockedBy(),
        memberNameResolver.resolveNameOrNull(stored.getLockedBy()),
        stored.getLockedAt(),
        LocalDate.ofInstant(stored.getLockedAt(), clock.getZone()),
        stored.getLateEntries(),
        withLateEntries(stored));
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
    return FirmCreditorRows.inProductOrder(
        trustAccountRepository,
        list.accounts(),
        (a, part) ->
            new FirmMonthlyListAccount(
                a.getId(),
                a.getAccountName(),
                TrustAccountLabels.maskedLast4(a.getAccountNumber()),
                a.getAccountType(),
                a.getInvestmentBasis(),
                part.monthlyListId(),
                part.lockedOn().toString(),
                part.moneySide(),
                part.creditorTotal()));
  }

  /** Every firm-wide row (not a page), typed as the view types them. */
  private static List<FirmCreditorRow> frozenLines(FirmWideList list) {
    return list.rows().stream().map(FirmCreditorRows.rowMapper(list.accounts())).toList();
  }

  /**
   * Every in-scope account's entries recorded after its list was locked and dated on or before that
   * list's period end, as they stand now (RG-b), in the assembly's account order — all read in one
   * statement by the assembly (fix round 1), so the counted position is built from one snapshot.
   * Each names the period end of the list it was late for (the month, or a carried closed account's
   * closing month; only a locked list has after-lock entries).
   */
  private List<FirmMonthlyListLateEntry> frozenLateEntries(FirmWideList list) {
    var entries = new ArrayList<FirmMonthlyListLateEntry>();
    for (var part : list.accounts()) {
      if (part.afterLock().isEmpty() || part.monthlyListId() == null) {
        continue; // only a locked list has after-lock entries
      }
      var listPeriodEnd =
          monthlyListRepository
              .findById(part.monthlyListId())
              .map(TrustMonthlyList::getPeriodEnd)
              .orElse(list.asOf())
              .toString();
      for (var entry : part.afterLock()) {
        entries.add(FirmMonthlyListLateEntry.of(part.trustAccountId(), listPeriodEnd, entry));
      }
    }
    return entries;
  }

  private static List<UUID> idsOf(FirmWideList list) {
    return list.accounts().stream().map(AccountPart::trustAccountId).toList();
  }
}
