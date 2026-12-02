package io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.ledger;

import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.TrustAccountLabels;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.TrustDataVisibility;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.TrustSnapshotReads;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.ledger.ClientLedgerService.InvestedInterestLine;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.ledger.ClientLedgerService.InvestedStatement;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.ledger.ClientLedgerService.LedgerStatementLine;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.ledger.ClientTrustBalancesService.AccountActivity;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.ledger.ClientTrustBalancesService.AccountBalance;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.transaction.TrustTransactionTypeLabels;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import org.springframework.stereotype.Component;

/**
 * The {@code trust} block of the generic client document context (G89 D11): what the legal-za
 * Client Trust Statement prints — the trust account's name, the client's opening balance (zero: the
 * statement covers all history), every ledger line to today with its running balance, and the
 * closing balance, with {@code status} "available". A member who may see trust money but whose
 * client has no trust activity gets {@code status} "none" only. Empty — no trust data at all — when
 * {@link TrustDataVisibility} says no: the {@code trust_accounting} module is off, or the member
 * lacks {@code VIEW_TRUST} (security review, PR #1749; the generic generate endpoint does not
 * require it). The template prints "Trust details are not available." then.
 *
 * <p>The accounts are those of {@link #statementAccounts}, the one rule the Statement of Account
 * uses too (Phase 95 681B, ADR-407); here over all history, so every account the client ever used
 * (FD-16). With several, {@code account_name} counts them, the balances are sums, every line names
 * its account and {@link #multiAccountKeys} are added; with one the block is as it always was.
 * Lines and balances come from {@link ClientLedgerService#getClientLedgerStatement}, so opening +
 * lines = closing by construction, per account.
 *
 * <p>648F (§16.6.4, ADR-379 L7): a client with section 86(4) investments placed from those accounts
 * also gets {@code invested} ({@link #investedBlock}) — the block the Statement of Account prints
 * too — over all history to today.
 *
 * <p>Phase 92 FU-3 (R-1): the read that decides which accounts print, the lines and both balances
 * of each are read in one {@link TrustSnapshotReads} call, so a posting committed while a document
 * is generated is on the block whole or not at all.
 */
@Component
public class ClientTrustStatementContext {

  static final String STATUS_AVAILABLE = "available";
  static final String STATUS_NONE = "none";

  /** On a movement row of a document with several accounts: the account it is on. */
  public static final String ACCOUNT_LABEL = "accountLabel";

  /** "All history": no ledger line predates this, so the opening balance is zero. */
  static final LocalDate HISTORY_START = LocalDate.EPOCH;

  private final TrustDataVisibility trustDataVisibility;
  private final ClientTrustBalancesService clientTrustBalancesService;
  private final ClientLedgerService clientLedgerService;
  private final TrustSnapshotReads snapshotReads;
  private final Clock clock;

  public ClientTrustStatementContext(
      TrustDataVisibility trustDataVisibility,
      ClientTrustBalancesService clientTrustBalancesService,
      ClientLedgerService clientLedgerService,
      TrustSnapshotReads snapshotReads,
      Clock clock) {
    this.trustDataVisibility = trustDataVisibility;
    this.clientTrustBalancesService = clientTrustBalancesService;
    this.clientLedgerService = clientLedgerService;
    this.snapshotReads = snapshotReads;
    this.clock = clock;
  }

  /** One included account's figures on a client document (681B); all from its own statements. */
  public record AccountSection(
      AccountBalance account, BigDecimal opening, BigDecimal closing, InvestedStatement invested) {

    public String label() {
      return TrustAccountLabels.labelOf(account.accountName(), account.accountNumberLast4());
    }

    BigDecimal totalHeld() {
      return closing.add(invested.closingBalance());
    }
  }

  /**
   * The client's {@code trust} block: {@code account_name}, {@code opening_balance}, {@code
   * closing_balance}, {@code statement_date} and {@code lines} (each {@code transactionDate},
   * {@code type} — the registry's client label ({@link TrustTransactionTypeLabels#label}), never
   * the enum —, {@code transactionType}, {@code reference}, {@code description} — {@link
   * TrustTransactionTypeLabels#clientDescription}, so a reversal never prints the firm's reason —,
   * {@code amount}, {@code runningBalance} and, with several accounts, {@code accountLabel}),
   * {@code status}, {@link #multiAccountKeys} and, for a client with a section 86(4) investment,
   * {@code invested} ({@link #investedBlock}); {@code status} "none" alone when the client has no
   * trust activity; empty when the member may not see trust money ({@link TrustDataVisibility}).
   */
  public Optional<Map<String, Object>> buildFor(UUID clientId) {
    if (!trustDataVisibility.visibleToCurrentMember()) {
      return Optional.empty();
    }
    // FU-3 (R-1): which accounts print, their ledger lines and both balances on one snapshot — a
    // placement or return committing mid-build cannot be counted twice, or empty an account
    return Optional.of(snapshotReads.read(() -> trustBlock(clientId)));
  }

  /** The {@code trust} block's reads and values; runs inside {@link TrustSnapshotReads}. */
  private Map<String, Object> trustBlock(UUID clientId) {
    LocalDate today = LocalDate.now(clock);
    var accounts = statementAccounts(clientId, HISTORY_START, today, clientTrustBalancesService);
    if (accounts.isEmpty()) {
      return Map.of("status", STATUS_NONE);
    }
    boolean several = accounts.size() > 1;
    var sections = new ArrayList<AccountSection>();
    var lines = new ArrayList<Map<String, Object>>();
    for (var account : accounts) {
      var statement =
          clientLedgerService.getClientLedgerStatement(
              clientId, account.trustAccountId(), HISTORY_START, today);
      var section =
          new AccountSection(
              account,
              statement.openingBalance(),
              statement.closingBalance(),
              clientLedgerService.getClientInvestedStatement(
                  clientId, account.trustAccountId(), HISTORY_START, today));
      sections.add(section);
      for (var line : statement.transactions()) {
        var row = lineRow(line);
        if (several) {
          row.put(ACCOUNT_LABEL, section.label());
        }
        lines.add(row);
      }
    }

    var trust = new LinkedHashMap<String, Object>();
    trust.put("status", STATUS_AVAILABLE);
    trust.put(
        "account_name",
        several ? accounts.size() + " trust accounts" : accounts.getFirst().accountName());
    trust.put("statement_date", today);
    trust.put("opening_balance", total(sections, AccountSection::opening));
    trust.put("closing_balance", total(sections, AccountSection::closing));
    trust.put("lines", List.copyOf(lines));
    trust.putAll(multiAccountKeys(sections));
    investedBlock(sections).ifPresent(invested -> trust.put("invested", invested));
    return trust;
  }

  private static Map<String, Object> lineRow(LedgerStatementLine line) {
    var row = new LinkedHashMap<String, Object>();
    row.put("transactionDate", line.transactionDate());
    // N-1 (648E C-4): the registry's client label, as on the SoA and the portal
    row.put("type", TrustTransactionTypeLabels.label(line.transactionType()));
    row.put("transactionType", line.transactionType());
    row.put("reference", line.reference());
    // A REVERSAL line reads "Reversal — <reference>", never the firm user's reason (PR #1789)
    row.put(
        "description",
        TrustTransactionTypeLabels.clientDescription(
            line.transactionType(), line.description(), line.reference()));
    row.put("amount", line.amount());
    row.put("runningBalance", line.runningBalance());
    return row;
  }

  /**
   * The accounts a client document prints, in display order (§20.3.6, ADR-407): those holding money
   * for the client as at {@code asAt} (general or section 86(4) invested) or with an entry from
   * {@code periodStart} to then. When there is none, the one account used last up to {@code asAt}
   * (a tie: the greatest id), never the primary as such; empty when the client never used one. A
   * closed account is included like any other. Runs inside the caller's {@link TrustSnapshotReads}.
   */
  public static List<AccountBalance> statementAccounts(
      UUID clientId, LocalDate periodStart, LocalDate asAt, ClientTrustBalancesService balances) {
    var rows = balances.read(clientId, asAt, periodStart);
    var included =
        rows.stream().filter(AccountActivity::included).map(AccountActivity::balance).toList();
    if (!included.isEmpty()) {
      return included;
    }
    // an account whose entries all lie after asAt has no last date
    return rows.stream()
        .map(AccountActivity::balance)
        .max(
            Comparator.comparing(
                    AccountBalance::lastTransactionDate,
                    Comparator.nullsFirst(Comparator.naturalOrder()))
                .thenComparing(account -> account.trustAccountId().toString()))
        .map(List::of)
        .orElse(List.of());
  }

  /**
   * The keys several accounts add to a client document's trust block, none for one account (its
   * block stays as firms' own templates know it). The totals are sums of these sections.
   */
  public static Map<String, Object> multiAccountKeys(List<AccountSection> sections) {
    if (sections.size() < 2) {
      return Map.of();
    }
    var accounts = new ArrayList<Map<String, Object>>();
    for (var section : sections) {
      var row = new LinkedHashMap<String, Object>();
      row.put("account_label", section.label());
      row.put("opening_balance", section.opening());
      row.put("closing_balance", section.closing());
      row.put("invested_balance", section.invested().closingBalance());
      row.put("total_held", section.totalHeld());
      accounts.add(row);
    }
    var keys = new LinkedHashMap<String, Object>();
    keys.put("multi_account", "yes");
    keys.put("account_count", sections.size());
    keys.put("accounts", List.copyOf(accounts));
    keys.put("total_held", total(sections, AccountSection::totalHeld));
    return keys;
  }

  /** The sum of one figure over the included accounts; zero for none. */
  public static BigDecimal total(
      List<AccountSection> sections, Function<AccountSection, BigDecimal> figure) {
    return sections.stream().map(figure).reduce(BigDecimal.ZERO, BigDecimal::add);
  }

  /**
   * The {@code invested} block over the included accounts: one account's own ({@link
   * #investedBlock(InvestedStatement, BigDecimal)}), or the sums with every interest entry naming
   * its account. Empty when no account has anything to print.
   */
  public static Optional<Map<String, Object>> investedBlock(List<AccountSection> sections) {
    if (sections.stream().allMatch(section -> section.invested().isEmpty())) {
      return Optional.empty();
    }
    if (sections.size() == 1) {
      var only = sections.getFirst();
      return Optional.of(investedBlock(only.invested(), only.closing()));
    }
    var sums =
        new InvestedStatement(
            total(sections, section -> section.invested().openingBalance()),
            total(sections, section -> section.invested().capitalPlaced()),
            total(sections, section -> section.invested().interestGross()),
            total(sections, section -> section.invested().interestFundShare()),
            total(sections, section -> section.invested().interestNet()),
            total(sections, section -> section.invested().returnedToTrust()),
            total(sections, section -> section.invested().closingBalance()),
            List.of());
    var entries = new ArrayList<Map<String, Object>>();
    for (var section : sections) {
      for (var line : section.invested().interestLines()) {
        var row = interestRow(line);
        row.put(ACCOUNT_LABEL, section.label());
        entries.add(row);
      }
    }
    var block = investedBlock(sums, total(sections, AccountSection::closing));
    if (!entries.isEmpty()) {
      block.put("interest_entries", List.copyOf(entries));
    }
    return Optional.of(block);
  }

  /**
   * The {@code invested} block both client documents print under "Section 86(4) investment" (648F):
   * snake_case keys bound by the legal-za bodies and registered as currency in {@code
   * VariableMetadataRegistry} (client trust statement) / {@code
   * StatementOfAccountContextBuilder.FORMAT_HINTS} (statement of account). {@code interest_entries}
   * is present only when non-empty: the renderer's {@code isNotEmpty} reads an empty list ("[]") as
   * non-empty and would print an empty table. {@code total_held} is the client's general balance on
   * the account (or the included accounts) plus what is invested — the portal's "Held in trust".
   */
  public static Map<String, Object> investedBlock(
      InvestedStatement invested, BigDecimal generalClosing) {
    var block = new LinkedHashMap<String, Object>();
    block.put("opening_balance", invested.openingBalance());
    block.put("capital_placed", invested.capitalPlaced());
    block.put("interest_gross", invested.interestGross());
    block.put("interest_fund_share", invested.interestFundShare());
    block.put("interest_net", invested.interestNet());
    block.put("returned_to_trust", invested.returnedToTrust());
    block.put("closing_balance", invested.closingBalance());
    block.put("total_held", generalClosing.add(invested.closingBalance()));
    if (!invested.interestLines().isEmpty()) {
      var rows = new ArrayList<Map<String, Object>>();
      for (var line : invested.interestLines()) {
        rows.add(interestRow(line));
      }
      block.put("interest_entries", List.copyOf(rows));
    }
    return block;
  }

  private static Map<String, Object> interestRow(InvestedInterestLine line) {
    var row = new LinkedHashMap<String, Object>();
    row.put("entryDate", line.entryDate());
    row.put("grossAmount", line.grossAmount());
    row.put("fundShareAmount", line.fundShareAmount());
    row.put("netAmount", line.netAmount());
    return row;
  }
}
