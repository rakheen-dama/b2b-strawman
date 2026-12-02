package io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.report;

import io.b2mash.b2b.b2bstrawman.exception.ResourceNotFoundException;
import io.b2mash.b2b.b2bstrawman.member.MemberNameResolver;
import io.b2mash.b2b.b2bstrawman.reporting.ReportQuery;
import io.b2mash.b2b.b2bstrawman.reporting.ReportResult;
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
 * any type, ACTIVE or CLOSED, except one closed before the month of the date began (the close guard
 * proved it empty) or opened after the date with no posted entry dated on or before it ({@link
 * TrustAccountRepository#findInScopeForMonth}); accounts by name, then id. With an account the list
 * is that account's, whatever its dates. {@link #assembleFirmWide} is the firm-wide list for a
 * service ("Trust creditors, all accounts", 683A; the stored firm list, 683B).
 *
 * <p>Source per account: the locked {@code trust_monthly_lists} row for that account and date where
 * one exists ("Locked {date} by {member}"), otherwise the live list as at the date ("Not locked —
 * this account's reconciliation for the month is not complete"). For each locked account the rows
 * entered after the lock and dated on or before the period end are a separate schedule ({@code
 * summary.afterLock}), never folded into the list.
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
  static final String TRUST_CASH_NOTE = "Trust cash is not recorded in Kazi";

  // Summary keys another query reads (Section35DataPackQuery, B-M3): one definition, both sides
  static final String ACCOUNTS = "accounts";
  static final String SOURCE_NOTE = "sourceNote";
  static final String AFTER_LOCK = "afterLock";
  static final String AFTER_LOCK_NET = "afterLockNet";
  static final String PERIOD_END = "periodEnd";
  static final String INTER_ACCOUNT_NOTE =
      "Section 86(3) placements net to nil across the trust accounts and are not listed as a"
          + " creditor.";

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
   * The firm-wide Rule 54.15 list as at {@code asOf}: the report's rows and summary (exactly what
   * {@link #executeAll} returns without an account) and each in-scope account's part.
   */
  public record FirmWideList(
      LocalDate asOf,
      List<Map<String, Object>> rows,
      Map<String, Object> summary,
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
        assembled.lists().stream().map(this::part).toList());
  }

  private record Assembled(
      List<Map<String, Object>> rows, Map<String, Object> summary, List<AccountList> lists) {}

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
    var lists = accounts.stream().map(a -> accountList(a, asOf)).toList();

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
    others.sort(Comparator.comparing(r -> kindOrder((String) r.get("kind"))));
    rows.addAll(others);

    return new Assembled(
        List.copyOf(rows), summary(rows, lists, firmWide, interAccountOmitted), lists);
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

  private AccountList accountList(TrustAccount account, LocalDate asOf) {
    var locked =
        monthlyListRepository.findByTrustAccountIdAndPeriodEnd(account.getId(), asOf).orElse(null);
    if (locked != null) {
      var lockedBy = memberNameResolver.resolveNameOrNull(locked.getLockedBy());
      var note =
          "Locked "
              + IntegrityMessages.date(LocalDate.ofInstant(locked.getLockedAt(), clock.getZone()))
              + (lockedBy != null ? " by " + lockedBy : "");
      return new AccountList(
          account,
          locked.getLines(),
          locked,
          note,
          locked.getAdjustedBankBalance(),
          true,
          monthlyListService.adjustmentsSinceLock(locked).entries());
    }
    var live = monthlyListService.liveList(account.getId(), asOf);
    boolean bankKnown = live.bank() != null;
    return new AccountList(
        account,
        live.lines(),
        null,
        LIVE_NOTE,
        bankKnown ? live.bank().adjustedBankBalance() : live.position().cashbook(),
        bankKnown,
        List.of());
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
              row.put("clientName", p.name != null ? p.name : "Unknown client");
              row.put("customerId", p.clientId);
              row.put("balance", total);
              row.put("totalDeposits", p.deposits);
              row.put("totalPayments", p.payments);
              row.put("totalFeeTransfers", p.feeTransfers);
              // Column kept (§16.8.6, definition edits are 650C); no interest is posted any more
              row.put("totalInterestCredited", BigDecimal.ZERO);
              row.put("lastTransactionDate", p.lastTransactionDate);
              row.put("asOfDate", asOf.toString());
              row.put("kind", CreditorLine.Kind.CLIENT.name());
              row.put("name", p.name);
              row.put("generalBalance", p.general);
              row.put("investedBalance", p.invested);
              row.put("totalBalance", total);
              row.put("matters", List.copyOf(p.matters));
              row.put(
                  "trustAccountId",
                  !firmWide || p.sources.size() == 1
                      ? p.sources.getFirst().account().getId()
                      : null);
              row.put("receivedDate", null);
              row.put("bankDescription", null);
              row.put("source", allLocked ? "LOCKED" : "LIVE");
              row.put(
                  "sourceNote", p.sources.size() == 1 ? p.sources.getFirst().sourceNote() : null);
              return (Map<String, Object>) row;
            })
        .toList();
  }

  private static Map<String, Object> lineRow(CreditorLine line, AccountList list, LocalDate asOf) {
    var row = new LinkedHashMap<String, Object>();
    row.put("clientName", line.name());
    row.put("customerId", null);
    row.put("balance", line.balance());
    row.put("totalDeposits", BigDecimal.ZERO);
    row.put("totalPayments", BigDecimal.ZERO);
    row.put("totalFeeTransfers", BigDecimal.ZERO);
    row.put("totalInterestCredited", BigDecimal.ZERO);
    row.put("lastTransactionDate", line.receivedDate());
    row.put("asOfDate", asOf.toString());
    row.put("kind", line.kind().name());
    row.put("name", line.name());
    row.put("generalBalance", BigDecimal.ZERO);
    row.put("investedBalance", BigDecimal.ZERO);
    row.put("totalBalance", line.balance());
    row.put("matters", List.of());
    row.put("trustAccountId", list.account().getId());
    row.put("receivedDate", line.receivedDate());
    row.put("bankDescription", line.bankDescription());
    row.put("source", list.source());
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

  private static Map<String, Object> summary(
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
      var balance = (BigDecimal) row.get("balance");
      creditorTotal = creditorTotal.add(balance);
      switch ((String) row.get("kind")) {
        case "CLIENT" -> {
          clientCount++;
          totalTrustBalance = totalTrustBalance.add(balance);
          invested = invested.add((BigDecimal) row.get("investedBalance"));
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

    var summary = new LinkedHashMap<String, Object>();
    summary.put("totalTrustBalance", totalTrustBalance);
    summary.put("clientCount", clientCount);
    summary.put("creditorTotal", creditorTotal);
    summary.put("investedTotal", invested);
    summary.put("fundTotal", fund);
    summary.put("unidentifiedTotal", unidentified);
    summary.put("bankTotal", bankTotal);
    summary.put("investmentAccountTotal", investmentAccountTotal);
    summary.put("trustCashNote", TRUST_CASH_NOTE);
    summary.put("scopeNote", TrustReportWords.TRUST_ASSETS_NOTE);
    summary.put("difference", creditorTotal.subtract(bankTotal).subtract(investmentAccountTotal));
    summary.put("fullyLocked", lists.stream().allMatch(l -> l.locked() != null));
    summary.put(ACCOUNTS, List.copyOf(accounts));
    summary.put(AFTER_LOCK, List.copyOf(afterLock));
    summary.put(AFTER_LOCK_NET, afterLockNet);
    if (firmWide && interAccountOmitted) {
      summary.put("interAccountNote", INTER_ACCOUNT_NOTE);
    }
    return summary;
  }
}
