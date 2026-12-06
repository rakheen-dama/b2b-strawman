package io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.report;

import io.b2mash.b2b.b2bstrawman.exception.ResourceNotFoundException;
import io.b2mash.b2b.b2bstrawman.member.MemberNameResolver;
import io.b2mash.b2b.b2bstrawman.reporting.ReportQuery;
import io.b2mash.b2b.b2bstrawman.reporting.ReportResult;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.FinalReconciliationWindow;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.TrustAccount;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.TrustAccountRepository;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.TrustAccountType;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.books.CreditorLine;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.books.IntegrityMessages;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.books.TrustMonthlyList;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.books.TrustMonthlyListRepository;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.books.TrustMonthlyListService;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.books.TrustMonthlyListService.AdjustmentEntry;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Component;

/**
 * The Rule 54.15 trust creditors list (Phase 92 650A, architecture §16.8.1, ADR-382) — the {@code
 * client-trust-balances} slug, evolved rather than paralleled. The v4 report definition (650C)
 * shows {@code clientName}, {@code generalBalance}, {@code investedBalance}, {@code balance},
 * {@code receivedDate}, {@code bankDescription} and {@code sourceNote}; every v3 key is still on
 * every row (callers and tests read them), and no code ({@code kind}, {@code source}) is a column.
 *
 * <p>Parameters: {@code trust_account_id} (optional — omitted means firm-wide) and {@code asOfDate}
 * (optional, today when absent; a month end to obtain locked lists).
 *
 * <p>Firm-wide scope (Phase 95 683A, §20.3.9.2, FD-11, AU-2): every trust account of the firm, of
 * any type, ACTIVE or CLOSED, except one closed before the month of the date began with a nil
 * cashbook as at the date, or opened after the date with no posted entry dated on or before it
 * ({@link TrustAccountRepository#findInScopeForMonth}); accounts by name, then id. A closed account
 * whose cashbook is not zero (a bank line recorded after its close, RG-a2) is carried forward: for
 * a date after its closing month its list is its locked closing-month list ({@link
 * FinalReconciliationWindow#listMonthEnd}; RG-a2 fix round 1, founder option A). With an account
 * the list is that account's, whatever its dates. {@link #assembleFirmWide} is the firm-wide list
 * for a service ("Trust creditors, all accounts", 683A; the stored firm list, 683B).
 *
 * <p>Source per account: the locked {@code trust_monthly_lists} row for that account and date (a
 * carried-forward closed account: its closing month end) where one exists ("Locked {date} by
 * {member}"), otherwise the live list as at the date ("Not locked — this account's reconciliation
 * for the month is not complete"). For each locked account the rows entered after the lock and
 * dated on or before the period end are a separate schedule ({@code summary.afterLock}), never
 * folded into the list.
 *
 * <p>Rows: every person for whom money is held (general + invested balance; firm-wide one row per
 * person across accounts), then one Legal Practitioners' Fidelity Fund line per account, one line
 * per open unidentified deposit and, for one account, the section 86(3) line where non-zero.
 * Firm-wide, section 86(3) placements net to nil across accounts and are a note, not a creditor.
 * {@code balance} is what is held for the row: a person's general + invested balance (the general
 * balance on a trust banking account), a line's balance otherwise. A person's v3 totals ({@code
 * totalDeposits}, {@code totalPayments}, {@code totalFeeTransfers}) and {@code lastTransactionDate}
 * come from the lines too — frozen with a locked list, computed now for a live one.
 */
@Component
public class ClientTrustBalancesQuery implements ReportQuery {

  static final String LIVE_NOTE =
      "Not locked — this account's reconciliation for the month is not complete";

  /**
   * RG-d (RG-1 §2 problem B, P-11): the month ends on or before the account's take-on cutover and
   * the date is before it — the month is in the previous system and Kazi holds nothing of it. The
   * attorney pack's text.
   */
  static final String BEFORE_TAKE_ON_NOTE =
      "Before take-on: this account's records for this month are in the firm's previous system."
          + " The totals below do not include it.";

  /**
   * RG-d: as {@link #BEFORE_TAKE_ON_NOTE} on the cutover date itself, the last day of the month —
   * the opening entries are dated then, so the list holds them. Drafted; for the founder's list.
   */
  static final String BEFORE_TAKE_ON_CUTOVER_NOTE =
      "Before take-on: this account's records for this month are in the firm's previous system."
          + " The totals below include only its take-on balances at %s.";

  /**
   * RG-d (from #1948): a closed account whose list for the month in question — a month up to its
   * closing month — is not locked yet: its final reconciliation (RG-a). Drafted; for the founder's
   * list.
   */
  static final String FINAL_RECONCILIATION_NOTE =
      "Not locked — its final reconciliation (%s) is not complete";

  /**
   * X3; public for 683B's stored firm-wide list, whose comparison carries it too (D-222). RG-d: the
   * attorney pack's text (RG-1 §1, rule 54.15.1) with the RG-e caution (D-2): estate money that
   * passes through a trust account kept in Kazi is in Kazi, so "held outside the trust accounts".
   */
  public static final String TRUST_CASH_NOTE =
      "Trust cash, estate money and other trust assets held outside the trust accounts are not"
          + " recorded in Kazi. Add them to this comparison yourself.";

  // Summary keys another query reads (Section35DataPackQuery, B-M3): one definition, both sides
  static final String ACCOUNTS = "accounts";
  static final String SOURCE_NOTE = "sourceNote";
  static final String AFTER_LOCK = "afterLock";
  static final String AFTER_LOCK_NET = "afterLockNet";
  static final String PERIOD_END = "periodEnd";
  static final String INTER_ACCOUNT_NOTE =
      "Section 86(3) placements net to nil across the trust accounts and are not listed as a"
          + " creditor.";

  // Row keys a service reads from the firm-wide rows (683A, FirmCreditorListService): one
  // definition, both sides
  public static final String KIND = "kind";
  public static final String CLIENT_NAME = "clientName";
  public static final String CUSTOMER_ID = "customerId";
  public static final String TRUST_ACCOUNT_ID = "trustAccountId";
  public static final String GENERAL_BALANCE = "generalBalance";
  public static final String INVESTED_BALANCE = "investedBalance";
  public static final String BALANCE = "balance";
  public static final String RECEIVED_DATE = "receivedDate";
  public static final String BANK_DESCRIPTION = "bankDescription";
  public static final String SOURCE = "source";

  private final TrustAccountRepository trustAccountRepository;
  private final TrustMonthlyListRepository monthlyListRepository;
  private final TrustMonthlyListService monthlyListService;
  private final MemberNameResolver memberNameResolver;
  private final Clock clock;

  public ClientTrustBalancesQuery(
      TrustAccountRepository trustAccountRepository,
      TrustMonthlyListRepository monthlyListRepository,
      TrustMonthlyListService monthlyListService,
      MemberNameResolver memberNameResolver,
      Clock clock) {
    this.trustAccountRepository = trustAccountRepository;
    this.monthlyListRepository = monthlyListRepository;
    this.monthlyListService = monthlyListService;
    this.memberNameResolver = memberNameResolver;
    this.clock = clock;
  }

  @Override
  public String getSlug() {
    return "client-trust-balances";
  }

  @Override
  public java.util.Optional<String> requiredCapability() {
    return java.util.Optional.of(io.b2mash.b2b.b2bstrawman.orgrole.Capability.VIEW_TRUST.name());
  }

  @Override
  public ReportResult execute(Map<String, Object> parameters, Pageable pageable) {
    var assembled = assemble(parameters);
    var allRows = assembled.rows();

    int offset = (int) pageable.getOffset();
    int size = pageable.getPageSize();
    int total = allRows.size();
    int totalPages = (total + size - 1) / size;

    var pagedRows = allRows.subList(Math.min(offset, total), Math.min(offset + size, total));
    return new ReportResult(pagedRows, assembled.summary(), total, totalPages);
  }

  @Override
  public ReportResult executeAll(Map<String, Object> parameters) {
    var assembled = assemble(parameters);
    return new ReportResult(assembled.rows(), assembled.summary());
  }

  /**
   * One in-scope account's part of the firm-wide list (683A): plain data, no entity, so it can
   * leave a {@code TrustSnapshotReads} read. {@code creditorTotal} is the sum of the account's own
   * lines (its section 86(3) line included), i.e. its own list's creditor total.
   */
  public record AccountPart(
      UUID trustAccountId,
      String source,
      String sourceNote,
      UUID monthlyListId,
      LocalDate lockedOn,
      BigDecimal moneySide,
      boolean bankKnown,
      BigDecimal creditorTotal,
      List<CreditorLine> lines,
      List<AdjustmentEntry> afterLock) {}

  /**
   * The list's comparison and status, typed (the same values as the summary's keys of the same
   * names). {@code fullyLocked}: at least one account in scope and every one locked. {@code
   * interAccountNote}: null unless a section 86(3) line was left out of the firm-wide rows.
   */
  public record Totals(
      BigDecimal creditorTotal,
      BigDecimal bankTotal,
      BigDecimal investmentAccountTotal,
      BigDecimal difference,
      String trustCashNote,
      boolean fullyLocked,
      String interAccountNote) {}

  /**
   * The firm-wide Rule 54.15 list as at {@code asOf}: the report's rows and summary (exactly what
   * {@link #executeAll} returns without an account), the summary's comparison typed, and each
   * in-scope account's part.
   */
  public record FirmWideList(
      LocalDate asOf,
      List<Map<String, Object>> rows,
      Map<String, Object> summary,
      Totals totals,
      List<AccountPart> accounts) {}

  /**
   * The firm-wide list as at {@code asOf} for a service (683A, §20.3.9.2; 683B's stored firm list
   * reuses it). Reads in the caller's transaction: run it inside one {@code TrustSnapshotReads}
   * read so every account's list, the money sides and the rows are one snapshot.
   */
  public FirmWideList assembleFirmWide(LocalDate asOf) {
    var assembled = assemble(null, asOf);
    return new FirmWideList(
        asOf,
        assembled.rows(),
        assembled.summary(),
        assembled.totals(),
        assembled.lists().stream().map(this::part).toList());
  }

  private record Assembled(
      List<Map<String, Object>> rows,
      Map<String, Object> summary,
      Totals totals,
      List<AccountList> lists) {}

  private record Summary(Map<String, Object> map, Totals totals) {}

  /** One account's list: its lines, where they came from, and its money side. */
  private record AccountList(
      TrustAccount account,
      List<CreditorLine> lines,
      TrustMonthlyList locked,
      String sourceNote,
      BigDecimal moneySide,
      boolean bankKnown,
      List<AdjustmentEntry> afterLock) {

    String source() {
      return locked != null ? "LOCKED" : "LIVE";
    }
  }

  /** A person's balances, merged over the lines in scope (one account, or firm-wide). */
  private static final class Person {
    final UUID clientId;
    String name;
    BigDecimal general = BigDecimal.ZERO;
    BigDecimal invested = BigDecimal.ZERO;
    BigDecimal deposits = BigDecimal.ZERO;
    BigDecimal payments = BigDecimal.ZERO;
    BigDecimal feeTransfers = BigDecimal.ZERO;
    String lastTransactionDate;
    final List<Map<String, Object>> matters = new ArrayList<>();
    final List<AccountList> sources = new ArrayList<>();

    Person(UUID clientId) {
      this.clientId = clientId;
    }
  }

  private Assembled assemble(Map<String, Object> parameters) {
    var accountId = ReportParamUtils.parseUuid(parameters, "trust_account_id");
    var parsedDate = ReportParamUtils.parseDate(parameters, "asOfDate");
    return assemble(accountId, parsedDate != null ? parsedDate : LocalDate.now(clock));
  }

  /** {@code accountId} null: firm-wide, the accounts in scope for {@code asOf} (AU-2). */
  private Assembled assemble(UUID accountId, LocalDate asOf) {
    boolean firmWide = accountId == null;

    List<TrustAccount> accounts;
    if (firmWide) {
      // the same order as before the scope fix: by name (case-insensitive), then id
      accounts =
          trustAccountRepository.findInScopeForMonth(asOf).stream()
              .sorted(
                  Comparator.comparing(TrustAccount::getAccountName, String.CASE_INSENSITIVE_ORDER)
                      .thenComparing(TrustAccount::getId))
              .toList();
    } else {
      accounts =
          List.of(
              trustAccountRepository
                  .findById(accountId)
                  .orElseThrow(() -> new ResourceNotFoundException("TrustAccount", accountId)));
    }
    // Each account's locked list (a locked list never changes), then every locked list's after-lock
    // rows in one statement: one snapshot, even in the completion's READ COMMITTED transaction
    // (RG-b
    // fix round 1) — a two-leg entry across two accounts is in both schedules or in neither
    var locked = new LinkedHashMap<UUID, TrustMonthlyList>();
    for (var account : accounts) {
      var listMonthEnd = firmWide ? FinalReconciliationWindow.listMonthEnd(account, asOf) : asOf;
      monthlyListRepository
          .findByTrustAccountIdAndPeriodEnd(account.getId(), listMonthEnd)
          .ifPresent(l -> locked.put(account.getId(), l));
    }
    var afterLock = monthlyListService.entriesSinceLock(locked.values());
    var lists =
        accounts.stream()
            .map(
                a -> {
                  var l = locked.get(a.getId());
                  return l != null
                      ? lockedAccountList(a, l, afterLock.get(l.getId()))
                      : liveAccountList(
                          a,
                          asOf,
                          firmWide ? FinalReconciliationWindow.listMonthEnd(a, asOf) : asOf);
                })
            .toList();

    // People first (merged by client over the lines in scope), by name
    var people = new LinkedHashMap<UUID, Person>();
    var others = new ArrayList<Map<String, Object>>();
    boolean interAccountOmitted = false;
    for (var list : lists) {
      for (var line : list.lines()) {
        switch (line.kind()) {
          case CLIENT, CLIENT_INVESTMENT -> {
            var person = people.computeIfAbsent(line.clientId(), Person::new);
            person.name = person.name != null ? person.name : line.name();
            if (line.kind() == CreditorLine.Kind.CLIENT) {
              person.general = person.general.add(line.balance());
              line.matters().forEach(m -> person.matters.add(matter(m)));
            } else {
              person.invested = person.invested.add(line.balance());
            }
            person.deposits = plus(person.deposits, line.totalDeposits());
            person.payments = plus(person.payments, line.totalPayments());
            person.feeTransfers = plus(person.feeTransfers, line.totalFeeTransfers());
            // ISO dates order as text
            if (line.lastTransactionDate() != null
                && (person.lastTransactionDate == null
                    || line.lastTransactionDate().compareTo(person.lastTransactionDate) > 0)) {
              person.lastTransactionDate = line.lastTransactionDate();
            }
            if (!person.sources.contains(list)) {
              person.sources.add(list);
            }
          }
          case INTER_ACCOUNT -> {
            if (firmWide) {
              interAccountOmitted = true;
            } else {
              others.add(lineRow(line, list, asOf));
            }
          }
          default -> others.add(lineRow(line, list, asOf));
        }
      }
    }
    var rows = new ArrayList<Map<String, Object>>();
    rows.addAll(personRows(people, asOf, firmWide));
    others.sort(Comparator.comparing(r -> kindOrder((String) r.get(KIND))));
    rows.addAll(others);

    var summary = summary(rows, lists, firmWide, interAccountOmitted);
    return new Assembled(List.copyOf(rows), summary.map(), summary.totals(), lists);
  }

  private AccountPart part(AccountList list) {
    var locked = list.locked();
    return new AccountPart(
        list.account().getId(),
        list.source(),
        list.sourceNote(),
        locked != null ? locked.getId() : null,
        locked != null ? LocalDate.ofInstant(locked.getLockedAt(), clock.getZone()) : null,
        list.moneySide(),
        list.bankKnown(),
        list.lines().stream().map(CreditorLine::balance).reduce(BigDecimal.ZERO, BigDecimal::add),
        List.copyOf(list.lines()),
        List.copyOf(list.afterLock()));
  }

  /**
   * One account's locked list ("Locked {date} by {member}") with the rows entered after its lock.
   * Firm-wide, a closed account carried forward past its closing month takes its closing month's
   * locked list ({@link FinalReconciliationWindow#listMonthEnd}); until that list is locked, its
   * live list as at the date ({@link #liveAccountList}, as for any account not locked).
   */
  private AccountList lockedAccountList(
      TrustAccount account, TrustMonthlyList locked, List<AdjustmentEntry> afterLock) {
    var lockedBy = memberNameResolver.resolveNameOrNull(locked.getLockedBy());
    var note =
        "Locked "
            + IntegrityMessages.date(LocalDate.ofInstant(locked.getLockedAt(), clock.getZone()))
            + (lockedBy != null ? " by " + lockedBy : "");
    return new AccountList(
        account, locked.getLines(), locked, note, locked.getAdjustedBankBalance(), true, afterLock);
  }

  /**
   * One account's live list as at {@code asOf} (not locked); {@code listDate} is the date whose
   * locked list was looked for and not found (the closing month end for a carried closed account).
   */
  private AccountList liveAccountList(TrustAccount account, LocalDate asOf, LocalDate listDate) {
    var live = monthlyListService.liveList(account.getId(), asOf);
    boolean bankKnown = live.bank() != null;
    return new AccountList(
        account,
        live.lines(),
        null,
        liveNote(account, asOf, listDate),
        bankKnown ? live.bank().adjustedBankBalance() : live.position().cashbook(),
        bankKnown,
        List.of());
  }

  /**
   * Why an account's list is not locked (RG-d): a month in the previous system (on or before its
   * take-on cutover); a closed account's final reconciliation not complete (a month up to its
   * closing month); otherwise its reconciliation for the month not complete.
   */
  private static String liveNote(TrustAccount account, LocalDate asOf, LocalDate listDate) {
    LocalDate cutover = account.getTakeOnCutoverDate();
    if (cutover != null && !YearMonth.from(listDate).atEndOfMonth().isAfter(cutover)) {
      return asOf.isBefore(cutover)
          ? BEFORE_TAKE_ON_NOTE
          : BEFORE_TAKE_ON_CUTOVER_NOTE.formatted(IntegrityMessages.date(cutover));
    }
    LocalDate closingMonthEnd = FinalReconciliationWindow.closingMonthEnd(account);
    if (closingMonthEnd != null && !listDate.isAfter(closingMonthEnd)) {
      return FINAL_RECONCILIATION_NOTE.formatted(IntegrityMessages.monthYear(listDate));
    }
    return LIVE_NOTE;
  }

  private static BigDecimal plus(BigDecimal total, BigDecimal amount) {
    return amount != null ? total.add(amount) : total;
  }

  private static List<Map<String, Object>> personRows(
      Map<UUID, Person> people, LocalDate asOf, boolean firmWide) {
    return people.values().stream()
        .sorted(
            Comparator.comparing(
                    (Person p) -> p.name == null ? "" : p.name, String.CASE_INSENSITIVE_ORDER)
                .thenComparing(p -> p.clientId))
        .map(
            p -> {
              var total = p.general.add(p.invested);
              boolean allLocked = p.sources.stream().allMatch(l -> l.locked() != null);
              var row = new LinkedHashMap<String, Object>();
              row.put(CLIENT_NAME, p.name != null ? p.name : "Unknown client");
              row.put(CUSTOMER_ID, p.clientId);
              row.put(BALANCE, total);
              row.put("totalDeposits", p.deposits);
              row.put("totalPayments", p.payments);
              row.put("totalFeeTransfers", p.feeTransfers);
              // Column kept (§16.8.6, definition edits are 650C); no interest is posted any more
              row.put("totalInterestCredited", BigDecimal.ZERO);
              row.put("lastTransactionDate", p.lastTransactionDate);
              row.put("asOfDate", asOf.toString());
              row.put(KIND, CreditorLine.Kind.CLIENT.name());
              row.put("name", p.name);
              row.put(GENERAL_BALANCE, p.general);
              row.put(INVESTED_BALANCE, p.invested);
              row.put("totalBalance", total);
              row.put("matters", List.copyOf(p.matters));
              row.put(
                  TRUST_ACCOUNT_ID,
                  !firmWide || p.sources.size() == 1
                      ? p.sources.getFirst().account().getId()
                      : null);
              row.put(RECEIVED_DATE, null);
              row.put(BANK_DESCRIPTION, null);
              row.put(SOURCE, allLocked ? "LOCKED" : "LIVE");
              row.put(
                  "sourceNote", p.sources.size() == 1 ? p.sources.getFirst().sourceNote() : null);
              return (Map<String, Object>) row;
            })
        .toList();
  }

  private static Map<String, Object> lineRow(CreditorLine line, AccountList list, LocalDate asOf) {
    var row = new LinkedHashMap<String, Object>();
    row.put(CLIENT_NAME, line.name());
    row.put(CUSTOMER_ID, null);
    row.put(BALANCE, line.balance());
    row.put("totalDeposits", BigDecimal.ZERO);
    row.put("totalPayments", BigDecimal.ZERO);
    row.put("totalFeeTransfers", BigDecimal.ZERO);
    row.put("totalInterestCredited", BigDecimal.ZERO);
    row.put("lastTransactionDate", line.receivedDate());
    row.put("asOfDate", asOf.toString());
    row.put(KIND, line.kind().name());
    row.put("name", line.name());
    row.put(GENERAL_BALANCE, BigDecimal.ZERO);
    row.put(INVESTED_BALANCE, BigDecimal.ZERO);
    row.put("totalBalance", line.balance());
    row.put("matters", List.of());
    row.put(TRUST_ACCOUNT_ID, list.account().getId());
    row.put(RECEIVED_DATE, line.receivedDate());
    row.put(BANK_DESCRIPTION, line.bankDescription());
    row.put(SOURCE, list.source());
    row.put("sourceNote", list.sourceNote());
    return row;
  }

  private static Map<String, Object> matter(CreditorLine.MatterBalance m) {
    var map = new LinkedHashMap<String, Object>();
    map.put("matterId", m.matterId());
    map.put("name", m.name());
    map.put("balance", m.balance());
    return map;
  }

  private static int kindOrder(String kind) {
    return switch (CreditorLine.Kind.valueOf(kind)) {
      case CLIENT, CLIENT_INVESTMENT -> 0;
      case FUND -> 1;
      case UNIDENTIFIED -> 2;
      case INTER_ACCOUNT -> 3;
    };
  }

  private static Summary summary(
      List<Map<String, Object>> rows,
      List<AccountList> lists,
      boolean firmWide,
      boolean interAccountOmitted) {
    BigDecimal totalTrustBalance = BigDecimal.ZERO;
    BigDecimal invested = BigDecimal.ZERO;
    BigDecimal fund = BigDecimal.ZERO;
    BigDecimal unidentified = BigDecimal.ZERO;
    BigDecimal creditorTotal = BigDecimal.ZERO;
    int clientCount = 0;
    for (var row : rows) {
      var balance = (BigDecimal) row.get(BALANCE);
      creditorTotal = creditorTotal.add(balance);
      switch ((String) row.get(KIND)) {
        case "CLIENT" -> {
          clientCount++;
          totalTrustBalance = totalTrustBalance.add(balance);
          invested = invested.add((BigDecimal) row.get(INVESTED_BALANCE));
        }
        case "FUND" -> fund = fund.add(balance);
        case "UNIDENTIFIED" -> unidentified = unidentified.add(balance);
        default -> {}
      }
    }

    BigDecimal bankTotal = BigDecimal.ZERO;
    BigDecimal investmentAccountTotal = BigDecimal.ZERO;
    var accounts = new ArrayList<Map<String, Object>>();
    var afterLock = new ArrayList<Map<String, Object>>();
    BigDecimal afterLockNet = BigDecimal.ZERO;
    for (var list : lists) {
      var account = list.account();
      if (account.getAccountType() == TrustAccountType.INVESTMENT) {
        investmentAccountTotal = investmentAccountTotal.add(list.moneySide());
      } else {
        bankTotal = bankTotal.add(list.moneySide());
      }
      var a = new LinkedHashMap<String, Object>();
      a.put("trustAccountId", account.getId());
      a.put("accountName", account.getAccountName());
      a.put("accountType", account.getAccountType().name());
      a.put("source", list.source());
      a.put(SOURCE_NOTE, list.sourceNote());
      a.put("monthlyListId", list.locked() != null ? list.locked().getId() : null);
      a.put("bankKnown", list.bankKnown());
      a.put("moneySide", list.moneySide());
      accounts.add(a);
      for (var entry : list.afterLock()) {
        var e = new LinkedHashMap<String, Object>();
        e.put("trustAccountId", account.getId());
        e.put("accountName", account.getAccountName());
        e.put(PERIOD_END, list.locked().getPeriodEnd().toString());
        e.put("transactionDate", entry.transactionDate().toString());
        e.put("reference", entry.reference());
        e.put("typeLabel", entry.typeLabel());
        e.put("clientName", entry.clientName());
        e.put("cashbookEffect", entry.cashbookEffect());
        e.put("ledgerEffect", entry.ledgerEffect());
        afterLock.add(e);
        afterLockNet = afterLockNet.add(entry.cashbookEffect());
      }
    }

    // No account in scope (e.g. every account opened after the date): nothing is locked
    var totals =
        new Totals(
            creditorTotal,
            bankTotal,
            investmentAccountTotal,
            creditorTotal.subtract(bankTotal).subtract(investmentAccountTotal),
            TRUST_CASH_NOTE,
            !lists.isEmpty() && lists.stream().allMatch(l -> l.locked() != null),
            firmWide && interAccountOmitted ? INTER_ACCOUNT_NOTE : null);

    var summary = new LinkedHashMap<String, Object>();
    summary.put("totalTrustBalance", totalTrustBalance);
    summary.put("clientCount", clientCount);
    summary.put("creditorTotal", totals.creditorTotal());
    summary.put("investedTotal", invested);
    summary.put("fundTotal", fund);
    summary.put("unidentifiedTotal", unidentified);
    summary.put("bankTotal", totals.bankTotal());
    summary.put("investmentAccountTotal", totals.investmentAccountTotal());
    summary.put("trustCashNote", totals.trustCashNote());
    summary.put("scopeNote", TrustReportWords.TRUST_ASSETS_NOTE);
    summary.put("difference", totals.difference());
    summary.put("fullyLocked", totals.fullyLocked());
    summary.put(ACCOUNTS, List.copyOf(accounts));
    summary.put(AFTER_LOCK, List.copyOf(afterLock));
    summary.put(AFTER_LOCK_NET, afterLockNet);
    if (totals.interAccountNote() != null) {
      summary.put("interAccountNote", totals.interAccountNote());
    }
    return new Summary(summary, totals);
  }
}
