package io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.report;

import io.b2mash.b2b.b2bstrawman.reporting.ReportQuery;
import io.b2mash.b2b.b2bstrawman.reporting.ReportResult;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.InvestmentBasis;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.TrustAccount;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.TrustAccountLabels;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.TrustAccountRepository;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.TrustAccountSection;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.books.CreditorLine;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.books.IntegrityMessages;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.reconciliation.TrustReconciliationRepository;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.takeon.TakeOnStatementLines;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.transaction.InvestmentTieRow;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.transaction.TrustLedgerQueryRepository;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Component;

/**
 * Composite report for a financial year: the annual trust account audit / reporting pack under the
 * Legal Practice Act 28 of 2014 and the LPC Rules (rule 54). The "Section 35" name is historical —
 * section 35 of the repealed Attorneys Act 53 of 1979 — and is kept as the report's identity.
 * Derives financial_year_start as financial_year_end - 1 year + 1 day.
 *
 * <p>v4 (Phase 92 650C, architecture §16.8.5), seven parts: (1) receipts and payments; (2) the Rule
 * 54.15 trust creditors list as at the year end — clients (general + invested), the Fund line and
 * each open unidentified deposit, the locked list's figures at a locked month end; (3) the latest
 * reconciliation on or before the year end with its stored breakdown; (4) the investments on the
 * books at the year end, by section; (5) the Rule 54.28 interest-and-charges schedule for the year,
 * one block per account (the pack's account and the investment accounts holding its investments);
 * (6) each Fund sweep with its statement file name and line number (Rule 54.14.16 evidence), and
 * the sweeps with no statement line; (7) client ledger statements, available individually.
 *
 * <p>Phase 95 682A (§20.3.10, FD-7): {@code trust_account_id} is optional. With an account the pack
 * is the one above. Without one it is the firm's pack ({@link #executeFirmLevel}).
 *
 * <p>FU-95-7d (founder ruling 2026-12-04; LPC Schedule 8 identifies each trust bank account by its
 * full number): wherever the pack names a trust account — the firm's part names, the schedule rows,
 * the creditors note, {@code summary.accounts}, the Receipts &amp; Payments rows' {@code
 * accountLabel} — it uses {@link TrustAccountLabels#fullLabel}, never the masked label. Only this
 * pack: the reports it is assembled from keep their own (masked) labels when run on their own.
 */
@Component
public class Section35DataPackQuery implements ReportQuery {

  static final String RECEIPTS_PAYMENTS_SECTION = "Trust Receipts & Payments";
  static final String CREDITORS_SECTION = "Trust creditors (Rule 54.15)";
  static final String RECONCILIATION_SECTION = "Trust Reconciliation";
  static final String S86_3_SECTION = "Section 86(3) Investments (Firm Discretion)";
  static final String S86_4_SECTION = "Section 86(4) Investments (Client Instruction)";
  static final String SCHEDULE_SECTION = "Interest and charges schedule (Rule 54.28)";
  static final String SWEEPS_SECTION = "Fund sweeps and their statement lines (Rule 54.14.16)";
  static final String UNMATCHED_SWEEPS_SECTION = "Fund sweeps with no statement line";
  static final String LEDGER_STATEMENTS_SECTION = "Client Ledger Statements";

  static final String NONE_IN_YEAR = "None in the financial year";
  static final String SCHEDULE_NOTE =
      "Year totals per trust account. Monthly figures: run the Interest and charges schedule (Rule"
          + " 54.28) report for the year.";

  /** The firm-level closing comparison under part (2) (682A, X3 — exact text). */
  static final String FIRM_CREDITORS_LINE = "Trust creditors, all accounts";

  static final String FIRM_HELD_LINE = "Trust banking accounts and investment accounts";
  static final String DIFFERENCE_LINE = "Difference";

  /** The Receipts &amp; Payments row key naming the row's account (C-1). */
  private static final String ACCOUNT_LABEL = "accountLabel";

  /** The register row key part (4) adds: the investment's balance as at the year end (D-14). */
  private static final String YEAR_END_BALANCE = "yearEndBalance";

  private final TrustReceiptsPaymentsQuery receiptsPaymentsQuery;
  private final ClientTrustBalancesQuery clientBalancesQuery;
  private final TrustReconciliationReportQuery reconciliationQuery;
  private final InvestmentRegisterQuery investmentRegisterQuery;
  private final TrustInterestChargesScheduleQuery scheduleQuery;
  private final TrustReconciliationRepository reconciliationRepository;
  private final TrustReportQueryRepository reportQueries;
  private final TrustLedgerQueryRepository ledgerQueries;
  private final TrustAccountRepository trustAccountRepository;
  private final TrustReportAccounts reportAccounts;

  public Section35DataPackQuery(
      TrustReceiptsPaymentsQuery receiptsPaymentsQuery,
      ClientTrustBalancesQuery clientBalancesQuery,
      TrustReconciliationReportQuery reconciliationQuery,
      InvestmentRegisterQuery investmentRegisterQuery,
      TrustInterestChargesScheduleQuery scheduleQuery,
      TrustReconciliationRepository reconciliationRepository,
      TrustReportQueryRepository reportQueries,
      TrustLedgerQueryRepository ledgerQueries,
      TrustAccountRepository trustAccountRepository,
      TrustReportAccounts reportAccounts) {
    this.receiptsPaymentsQuery = receiptsPaymentsQuery;
    this.clientBalancesQuery = clientBalancesQuery;
    this.reconciliationQuery = reconciliationQuery;
    this.investmentRegisterQuery = investmentRegisterQuery;
    this.scheduleQuery = scheduleQuery;
    this.reconciliationRepository = reconciliationRepository;
    this.reportQueries = reportQueries;
    this.ledgerQueries = ledgerQueries;
    this.trustAccountRepository = trustAccountRepository;
    this.reportAccounts = reportAccounts;
  }

  @Override
  public String getSlug() {
    return "section-35-data-pack";
  }

  @Override
  public java.util.Optional<String> requiredCapability() {
    return java.util.Optional.of(io.b2mash.b2b.b2bstrawman.orgrole.Capability.VIEW_TRUST.name());
  }

  /**
   * FU-95-7b (G95-1): the output prints full trust and investment account numbers, which only a
   * MANAGE_TRUST holder may read (the account-number read's gate, XC-2) — so generating it needs
   * MANAGE_TRUST as well as VIEW_TRUST.
   */
  @Override
  public java.util.Set<String> requiredCapabilities() {
    return java.util.Set.of(
        io.b2mash.b2b.b2bstrawman.orgrole.Capability.VIEW_TRUST.name(),
        io.b2mash.b2b.b2bstrawman.orgrole.Capability.MANAGE_TRUST.name());
  }

  /** FU-95-7b: full account numbers — the outputs are marked confidential. */
  @Override
  public boolean confidential() {
    return true;
  }

  @Override
  public ReportResult execute(Map<String, Object> parameters, Pageable pageable) {
    return executeAll(parameters);
  }

  @Override
  public ReportResult executeAll(Map<String, Object> parameters) {
    var trustAccountId = ReportParamUtils.parseUuid(parameters, "trust_account_id");
    var financialYearEnd = ReportParamUtils.requireDate(parameters, "financial_year_end");
    var financialYearStart = financialYearEnd.minusYears(1).plusDays(1);
    return trustAccountId != null
        ? executeForAccount(trustAccountId, financialYearStart, financialYearEnd)
        : executeFirmLevel(financialYearStart, financialYearEnd);
  }

  /** The pack of one trust account (unchanged by Phase 95 682A). */
  private ReportResult executeForAccount(
      UUID trustAccountId, LocalDate financialYearStart, LocalDate financialYearEnd) {
    var allRows = new ArrayList<Map<String, Object>>();
    var sectionSummaries = new ArrayList<Map<String, Object>>();

    // (1) Trust Receipts & Payments
    var rpParams =
        Map.<String, Object>of(
            "trust_account_id", trustAccountId,
            "dateFrom", financialYearStart.toString(),
            "dateTo", financialYearEnd.toString());
    String accountLabel =
        trustAccountRepository
            .findById(trustAccountId)
            .map(TrustAccountLabels::fullLabel)
            .orElse(null);
    var rpResult = withAccountLabel(receiptsPaymentsQuery.executeAll(rpParams), accountLabel);
    addSection(
        allRows,
        sectionSummaries,
        RECEIPTS_PAYMENTS_SECTION,
        rpResult,
        Section35DataPackQuery::receiptPaymentLine);

    // (2) Trust creditors (Rule 54.15) as at the year end — every line of the list (D-1)
    var cbParams =
        Map.<String, Object>of(
            "trust_account_id", trustAccountId, "asOfDate", financialYearEnd.toString());
    var list = clientBalancesQuery.executeAll(cbParams);
    var cbResult = creditorsSection(list, creditorsNote(list.summary()));
    addSection(
        allRows,
        sectionSummaries,
        CREDITORS_SECTION,
        cbResult,
        Section35DataPackQuery::creditorLine);

    // (3) Trust Reconciliation (latest on or before year-end)
    assembleReconciliationSection(
        trustAccountId, financialYearEnd, RECONCILIATION_SECTION, allRows, sectionSummaries);

    // (4) Investments on the books at the year end, by section (D-14)
    var investments = investmentsOnTheBooks(trustAccountId, financialYearEnd);
    addInvestmentSections(allRows, sectionSummaries, investments);

    // (5) The Rule 54.28 schedule for the year: the pack's account and the investment accounts
    // holding the investments of part (4) (D-11) — over the exact financial year (partial months
    // at its ends, CR-1), so it agrees with parts (1) and (6)
    var scheduleAccounts = scheduleAccounts(trustAccountId, investments);
    assembleScheduleSection(
        scheduleAccounts,
        financialYearStart,
        financialYearEnd,
        allRows,
        sectionSummaries,
        TrustAccountLabels::fullLabel);

    // (6) Each Fund sweep with its statement line (Rule 54.14.16), and sweeps with no line (D-13)
    assembleSweepSections(
        scheduleAccounts,
        financialYearStart,
        financialYearEnd,
        allRows,
        sectionSummaries,
        SWEEPS_SECTION,
        UNMATCHED_SWEEPS_SECTION);

    // (7) Client Ledger Statements are per-client reports that cannot be included
    // in a composite pack without a customer_id. They are available individually via the
    // client-ledger-statement report slug with trust_account_id + customer_id parameters.
    sectionSummaries.add(ledgerStatementsMeta());

    var summary = packSummary(sectionSummaries, financialYearStart, financialYearEnd, cbResult);
    return new ReportResult(allRows, summary);
  }

  /**
   * The firm's pack (Phase 95 682A, §20.3.10): parts (1) and (3) once per banking account in scope
   * ({@link TrustReportAccounts}), each exactly that account's own part under the part's name and
   * the account label; part (2) the firm-wide Rule 54.15 list (today's firm-wide mode of {@code
   * client-trust-balances}, P-10) and the closing comparison (X3); part (4) firm-wide by section,
   * each investment once; part (5) one schedule block per account; part (6) once per account of
   * part (5) — the banking accounts, then the investment accounts — each with that account's own
   * sweeps only, so a sweep on an investment account funded from two banking accounts is printed
   * once (D-198); part (7) once. Two accounts with the same label are told apart in the part names
   * by " (2)", " (3)", … (D-199).
   */
  private ReportResult executeFirmLevel(LocalDate financialYearStart, LocalDate financialYearEnd) {
    var allRows = new ArrayList<Map<String, Object>>();
    var sectionSummaries = new ArrayList<Map<String, Object>>();
    var accounts = reportAccounts.bankingAccountsInUse(financialYearStart, financialYearEnd);

    // The investments on the books at the year end, each once (part (4)), and the accounts of the
    // pack: the banking accounts, then each investment account holding one of them (parts (5), (6))
    var investments = new LinkedHashMap<Object, Map<String, Object>>();
    for (var account : accounts) {
      investmentsOnTheBooks(account.getId(), financialYearEnd)
          .forEach(r -> investments.putIfAbsent(r.get(InvestmentRegisterQuery.INVESTMENT_ID), r));
    }
    var firmInvestments = List.copyOf(investments.values());
    var packAccounts = packAccounts(accounts, firmInvestments);
    var labels = partLabels(packAccounts);

    // (1) Trust Receipts & Payments, per account
    for (var account : accounts) {
      var rpParams =
          Map.<String, Object>of(
              "trust_account_id", account.getId(),
              "dateFrom", financialYearStart.toString(),
              "dateTo", financialYearEnd.toString());
      addSection(
          allRows,
          sectionSummaries,
          accountPart(RECEIPTS_PAYMENTS_SECTION, labels.get(account.getId())),
          withAccountLabel(
              receiptsPaymentsQuery.executeAll(rpParams), TrustAccountLabels.fullLabel(account)),
          Section35DataPackQuery::receiptPaymentLine);
    }

    // (2) The firm's trust creditors (Rule 54.15) as at the year end, then the closing comparison
    var list = clientBalancesQuery.executeAll(Map.of("asOfDate", financialYearEnd.toString()));
    var cbResult = creditorsSection(list, firmCreditorsNote(list.summary(), labels));
    addSection(
        allRows,
        sectionSummaries,
        CREDITORS_SECTION,
        cbResult,
        Section35DataPackQuery::creditorLine);
    appendClosingComparison(allRows, cbResult.summary());

    // (3) Trust Reconciliation, per account
    for (var account : accounts) {
      assembleReconciliationSection(
          account.getId(),
          financialYearEnd,
          accountPart(RECONCILIATION_SECTION, labels.get(account.getId())),
          allRows,
          sectionSummaries);
    }

    // (4) Investments on the books at the year end, firm-wide by section, each investment once
    addInvestmentSections(allRows, sectionSummaries, firmInvestments);

    // (5) The schedule: one block per account of the pack
    assembleScheduleSection(
        packAccounts,
        financialYearStart,
        financialYearEnd,
        allRows,
        sectionSummaries,
        a -> labels.get(a.getId()));

    // (6) Fund sweeps, per account of the pack, each with that account's own sweeps (D-198)
    for (var account : packAccounts) {
      String label = labels.get(account.getId());
      assembleSweepSections(
          List.of(account),
          financialYearStart,
          financialYearEnd,
          allRows,
          sectionSummaries,
          accountPart(SWEEPS_SECTION, label),
          accountPart(UNMATCHED_SWEEPS_SECTION, label));
    }

    // (7) Client Ledger Statements, once
    sectionSummaries.add(ledgerStatementsMeta());

    var summary = packSummary(sectionSummaries, financialYearStart, financialYearEnd, cbResult);
    var accountList = new ArrayList<Map<String, Object>>();
    for (var account : accounts) {
      var a = new LinkedHashMap<String, Object>();
      a.put("trustAccountId", account.getId());
      a.put("accountLabel", TrustAccountLabels.fullLabel(account));
      accountList.add(a);
    }
    summary.put("accounts", List.copyOf(accountList));
    return new ReportResult(allRows, summary);
  }

  /**
   * The accounts of the firm's pack: the banking accounts in scope, then each investment account
   * holding one of {@code investments}, in the account order ({@code findAllOrdered}).
   */
  private List<TrustAccount> packAccounts(
      List<TrustAccount> bankingAccounts, List<Map<String, Object>> investments) {
    var holding =
        investments.stream()
            .map(r -> (UUID) r.get(InvestmentRegisterQuery.INVESTMENT_ACCOUNT_ID))
            .filter(Objects::nonNull)
            .collect(Collectors.toSet());
    var packAccounts = new ArrayList<>(bankingAccounts);
    if (!holding.isEmpty()) {
      trustAccountRepository.findAllOrdered(true).stream()
          .filter(a -> !a.isBanking() && holding.contains(a.getId()))
          .forEach(packAccounts::add);
    }
    return List.copyOf(packAccounts);
  }

  /**
   * Each account's name in the firm's part names: its full label ({@link
   * TrustAccountLabels#fullLabel}, FU-95-7d); a later account with the label of an earlier one
   * (FD-12 allows the same name and number) gets " (2)", " (3)", … so every part name is unique
   * (D-199).
   */
  private static Map<UUID, String> partLabels(List<TrustAccount> accounts) {
    var seen = new HashMap<String, Integer>();
    var labels = new LinkedHashMap<UUID, String>();
    for (var account : accounts) {
      String label = TrustAccountLabels.fullLabel(account);
      int n = seen.merge(label, 1, Integer::sum);
      labels.put(account.getId(), n == 1 ? label : label + " (" + n + ")");
    }
    return labels;
  }

  /**
   * The Receipts &amp; Payments rows with {@code accountLabel} (C-1, the masked label the
   * standalone report prints) replaced by the pack's full label (FU-95-7d); nothing else changes.
   */
  private static ReportResult withAccountLabel(ReportResult result, String accountLabel) {
    var rows =
        result.rows().stream()
            .<Map<String, Object>>map(
                row -> {
                  var copy = new LinkedHashMap<String, Object>(row);
                  if (copy.containsKey(ACCOUNT_LABEL)) {
                    copy.put(ACCOUNT_LABEL, accountLabel);
                  }
                  return copy;
                })
            .toList();
    return new ReportResult(rows, result.summary());
  }

  /** A per-account part's name: the part, then the account's label (the account heading). */
  private static String accountPart(String part, String accountLabel) {
    return part + " — " + accountLabel;
  }

  private static Map<String, Object> ledgerStatementsMeta() {
    var ledgerMeta = new LinkedHashMap<String, Object>();
    ledgerMeta.put("sectionName", LEDGER_STATEMENTS_SECTION);
    ledgerMeta.put("status", "AVAILABLE_INDIVIDUALLY");
    ledgerMeta.put(
        "note",
        "Per-client ledger statements must be generated individually using the "
            + "'client-ledger-statement' report with customer_id parameter");
    ledgerMeta.put("reportSlug", "client-ledger-statement");
    ledgerMeta.put("rowCount", 0);
    return ledgerMeta;
  }

  private static LinkedHashMap<String, Object> packSummary(
      List<Map<String, Object>> sectionSummaries,
      LocalDate financialYearStart,
      LocalDate financialYearEnd,
      ReportResult cbResult) {
    var summary = new LinkedHashMap<String, Object>();
    summary.put("sectionCount", sectionSummaries.size());
    summary.put("financialYearStart", financialYearStart.toString());
    summary.put("financialYearEnd", financialYearEnd.toString());
    summary.put("sections", sectionSummaries);
    if (cbResult.summary().containsKey("totalTrustBalance")) {
      summary.put("totalTrustBalanceAtYearEnd", cbResult.summary().get("totalTrustBalance"));
    }
    summary.put("scopeNote", TrustReportWords.TRUST_ASSETS_NOTE);
    return summary;
  }

  /** Part (4): the investments, by section (D-14). */
  private void addInvestmentSections(
      List<Map<String, Object>> allRows,
      List<Map<String, Object>> sectionSummaries,
      List<Map<String, Object>> investments) {
    var firmInvestments =
        investments.stream().filter(r -> isBasis(r, InvestmentBasis.FIRM_DISCRETION)).toList();
    var clientInvestments =
        investments.stream().filter(r -> isBasis(r, InvestmentBasis.CLIENT_INSTRUCTION)).toList();
    if (!firmInvestments.isEmpty()) {
      addSection(
          allRows,
          sectionSummaries,
          S86_3_SECTION,
          new ReportResult(firmInvestments, investmentSummary(firmInvestments)),
          Section35DataPackQuery::investmentLine);
    }
    if (!clientInvestments.isEmpty()) {
      addSection(
          allRows,
          sectionSummaries,
          S86_4_SECTION,
          new ReportResult(clientInvestments, investmentSummary(clientInvestments)),
          Section35DataPackQuery::investmentLine);
    }
  }

  /**
   * Part (2): every line of the Rule 54.15 list, with the list's comparison keys and the v3 keys
   * ({@code totalTrustBalance}, {@code clientCount}); the note states the list's basis (D-2).
   */
  private static ReportResult creditorsSection(ReportResult list, String note) {
    var s = list.summary();
    var summary = new LinkedHashMap<String, Object>();
    for (var key :
        List.of(
            "totalTrustBalance",
            "clientCount",
            "creditorTotal",
            "investedTotal",
            "fundTotal",
            "unidentifiedTotal",
            "bankTotal",
            "investmentAccountTotal",
            "difference",
            "fullyLocked")) {
      summary.put(key, s.get(key));
    }
    boolean locked = Boolean.TRUE.equals(s.get("fullyLocked"));
    summary.put("source", locked ? "Locked" : "Not locked");
    summary.put("note", note);
    return new ReportResult(list.rows(), summary);
  }

  /** The one account's list note (the first account's source, as before 682A). */
  @SuppressWarnings("unchecked")
  private static String creditorsNote(Map<String, Object> s) {
    var accounts =
        (List<Map<String, Object>>) s.getOrDefault(ClientTrustBalancesQuery.ACCOUNTS, List.of());
    var firstNote =
        accounts.isEmpty() ? null : accounts.getFirst().get(ClientTrustBalancesQuery.SOURCE_NOTE);
    String sourceNote =
        firstNote == null ? ClientTrustBalancesQuery.LIVE_NOTE : firstNote.toString();
    if (!Boolean.TRUE.equals(s.get("fullyLocked"))) {
      return sourceNote;
    }
    var afterLock = afterLockSentence(s);
    return afterLock == null ? sourceNote + "." : sourceNote + ". " + afterLock;
  }

  /**
   * The firm's list note (682A): each account's source after its label, as the {@code
   * client-trust-balances} report prints them (an account of the pack: its name in the part names,
   * {@code labels}), then the entries made after the lock.
   */
  @SuppressWarnings("unchecked")
  private String firmCreditorsNote(Map<String, Object> s, Map<UUID, String> labels) {
    var accounts =
        (List<Map<String, Object>>) s.getOrDefault(ClientTrustBalancesQuery.ACCOUNTS, List.of());
    var ids = accounts.stream().map(a -> (UUID) a.get("trustAccountId")).toList();
    var byId =
        trustAccountRepository.findAllById(ids).stream()
            .collect(Collectors.toMap(TrustAccount::getId, Function.identity()));
    String note =
        accounts.stream()
            .map(
                a -> {
                  var id = (UUID) a.get("trustAccountId");
                  var account = byId.get(id);
                  String label =
                      labels.containsKey(id)
                          ? labels.get(id)
                          : account != null
                              ? TrustAccountLabels.fullLabel(account)
                              : String.valueOf(a.get("accountName"));
                  return label + ": " + a.get(ClientTrustBalancesQuery.SOURCE_NOTE) + ".";
                })
            .collect(Collectors.joining(" "));
    if (note.isEmpty()) {
      note = ClientTrustBalancesQuery.LIVE_NOTE + ".";
    }
    var afterLock =
        Boolean.TRUE.equals(s.get("fullyLocked")) ? afterLockSentence(s) : (String) null;
    return afterLock == null ? note : note + " " + afterLock;
  }

  /** The entries made after the lock, or null when there are none. */
  @SuppressWarnings("unchecked")
  private static String afterLockSentence(Map<String, Object> s) {
    var afterLock =
        (List<Map<String, Object>>) s.getOrDefault(ClientTrustBalancesQuery.AFTER_LOCK, List.of());
    if (afterLock.isEmpty()) {
      return null;
    }
    var periodEnd = afterLock.getFirst().get(ClientTrustBalancesQuery.PERIOD_END);
    var net =
        s.get(ClientTrustBalancesQuery.AFTER_LOCK_NET) instanceof BigDecimal b
            ? b
            : BigDecimal.ZERO;
    return "%d %s dated on or before %s %s made after the lock (net %s): they are in Trust Receipts & Payments, not in this list."
        .formatted(
            afterLock.size(),
            afterLock.size() == 1 ? "entry" : "entries",
            periodEnd != null ? IntegrityMessages.date(LocalDate.parse(periodEnd.toString())) : "",
            afterLock.size() == 1 ? "was" : "were",
            IntegrityMessages.rand(net));
  }

  /**
   * The firm-level closing comparison under part (2) (§20.3.10, X3): the firm's trust creditors
   * against its trust banking and investment accounts, and the list's own difference — printed,
   * never totalled ({@code _comparison}).
   */
  private static void appendClosingComparison(
      List<Map<String, Object>> allRows, Map<String, Object> s) {
    var creditors = money(s, "creditorTotal");
    var held = money(s, "bankTotal").add(money(s, "investmentAccountTotal"));
    allRows.add(comparisonRow(FIRM_CREDITORS_LINE, creditors));
    allRows.add(comparisonRow(FIRM_HELD_LINE, held));
    allRows.add(comparisonRow(DIFFERENCE_LINE, money(s, "difference")));
  }

  private static Map<String, Object> comparisonRow(String label, BigDecimal amount) {
    var row = new LinkedHashMap<String, Object>();
    row.put("_section", CREDITORS_SECTION);
    row.put("label", label);
    row.put("amount", amount);
    row.put("_comparison", true);
    return row;
  }

  /**
   * The register's investments of the account, each with its balance as at the year end from its
   * posted rows on the holding account ({@code investmentTies}); an investment not yet placed at
   * the year end (nothing placed, nil balance) is not on the books and is left out (D-14).
   */
  private List<Map<String, Object>> investmentsOnTheBooks(UUID trustAccountId, LocalDate yearEnd) {
    var params = new HashMap<String, Object>();
    params.put("trust_account_id", trustAccountId);
    var register = investmentRegisterQuery.executeAll(params).rows();
    var ties = new HashMap<UUID, InvestmentTieRow>();
    register.stream()
        .map(r -> (UUID) r.get(InvestmentRegisterQuery.INVESTMENT_ACCOUNT_ID))
        .filter(Objects::nonNull)
        .distinct()
        .forEach(
            holding ->
                ledgerQueries
                    .investmentTies(holding, yearEnd)
                    .forEach(t -> ties.put(t.getInvestmentId(), t)));
    var rows = new ArrayList<Map<String, Object>>();
    for (var r : register) {
      var tie = ties.get((UUID) r.get(InvestmentRegisterQuery.INVESTMENT_ID));
      var placed = tie != null && tie.getPlaced() != null ? tie.getPlaced() : BigDecimal.ZERO;
      var balance = tie != null && tie.getBalance() != null ? tie.getBalance() : BigDecimal.ZERO;
      if (placed.signum() == 0 && balance.signum() == 0) {
        continue;
      }
      var row = new LinkedHashMap<String, Object>(r);
      row.put(YEAR_END_BALANCE, balance);
      rows.add(row);
    }
    return rows;
  }

  private static boolean isBasis(Map<String, Object> row, InvestmentBasis basis) {
    return basis.name().equals(row.get(InvestmentRegisterQuery.INVESTMENT_BASIS));
  }

  private static Map<String, Object> investmentSummary(List<Map<String, Object>> rows) {
    var summary = new LinkedHashMap<String, Object>();
    summary.put(
        "totalBalance",
        rows.stream()
            .map(r -> money(r, YEAR_END_BALANCE))
            .reduce(BigDecimal.ZERO, BigDecimal::add));
    summary.put("investmentCount", rows.size());
    return summary;
  }

  /** The pack's account, then each other account holding one of its investments (D-11). */
  private List<TrustAccount> scheduleAccounts(
      UUID trustAccountId, List<Map<String, Object>> investments) {
    var ids = new LinkedHashSet<UUID>();
    ids.add(trustAccountId);
    investments.stream()
        .map(r -> (UUID) r.get(InvestmentRegisterQuery.INVESTMENT_ACCOUNT_ID))
        .filter(Objects::nonNull)
        .forEach(ids::add);
    return trustAccountRepository.findAllById(ids);
  }

  /**
   * Part (5). {@code rowName} names an account in the row labels: its full label in an account's
   * pack (FU-95-7d; its name before), its part label in the firm's pack (682A).
   */
  private void assembleScheduleSection(
      List<TrustAccount> accounts,
      LocalDate yearStart,
      LocalDate yearEnd,
      List<Map<String, Object>> allRows,
      List<Map<String, Object>> sectionSummaries,
      Function<TrustAccount, String> rowName) {
    var blocks = scheduleQuery.blocks(accounts, yearStart, yearEnd);
    var rows = new ArrayList<Map<String, Object>>();
    var blockSummaries = new ArrayList<Map<String, Object>>();
    for (var block : blocks) {
      var account = block.account();
      var t = block.totals();
      String name = rowName.apply(account);
      boolean s864 = account.getSection() == TrustAccountSection.S86_4;
      // 657A: the period's b/f includes the Fund ledger brought forward at take-on — say so
      String broughtForwardLabel = name + " — Fund ledger brought forward";
      if (block.takeOnBroughtForward().signum() != 0 && account.getTakeOnCutoverDate() != null) {
        broughtForwardLabel +=
            ", including brought forward at take-on ("
                + IntegrityMessages.date(account.getTakeOnCutoverDate())
                + ")";
      }
      rows.add(scheduleLine(account, broughtForwardLabel, t, "fundBroughtForward"));
      rows.add(
          scheduleLine(
              account,
              name + " — gross interest earned (in the cashbook)",
              t,
              "grossInterestCashbook"));
      rows.add(
          scheduleLine(
              account,
              name + " — gross interest earned (at source, memo)",
              t,
              "grossInterestMemo"));
      if (s864) {
        rows.add(
            scheduleLine(account, name + " — client's share (section 86(4))", t, "clientShare"));
        rows.add(
            scheduleLine(
                account, name + " — Fund's 5% credited to the account", t, "fundShareCredited"));
        rows.add(
            scheduleLine(
                account, name + " — Fund's 5% paid at source", t, "fundSharePaidAtSource"));
      }
      var charges = money(t, "chargesRecoverable").add(money(t, "chargesNonRecoverable"));
      rows.add(scheduleRow(account, name + " — gross charges levied (in the cashbook)", charges));
      rows.add(
          scheduleLine(
              account,
              name + " — of which recoverable from the business account",
              t,
              "chargesRecoverable"));
      rows.add(scheduleLine(account, name + " — of which VAT", t, "chargesVat"));
      rows.add(
          scheduleLine(
              account, name + " — gross charges levied (at source, memo)", t, "chargesMemo"));
      rows.add(
          scheduleLine(account, name + " — VAT in charges at source (memo)", t, "chargesMemoVat"));
      rows.add(scheduleLine(account, name + " — charges refunded", t, "chargesRefunded"));
      rows.add(scheduleLine(account, name + " — paid to the Fund", t, "paidToFund"));
      rows.add(
          scheduleLine(account, name + " — Fund ledger carried forward", t, "fundCarriedForward"));

      var b = new LinkedHashMap<String, Object>();
      b.put("trustAccountId", account.getId());
      b.put("accountName", account.getAccountName());
      b.put("sectionLabel", TrustReportWords.sectionLabel(account.getSection()));
      b.putAll(t);
      b.put("months", block.rows());
      blockSummaries.add(b);
    }
    var summary = new LinkedHashMap<String, Object>();
    summary.put("note", SCHEDULE_NOTE);
    summary.put("accountCount", blocks.size());
    summary.put("blocks", List.copyOf(blockSummaries));
    // A schedule is not additive (b/f, movements, c/f): no Total row
    addSection(allRows, sectionSummaries, SCHEDULE_SECTION, new ReportResult(rows, summary), null);
  }

  private static Map<String, Object> scheduleLine(
      TrustAccount account, String label, Map<String, Object> totals, String key) {
    return scheduleRow(account, label, money(totals, key));
  }

  private static Map<String, Object> scheduleRow(
      TrustAccount account, String label, BigDecimal amount) {
    var row = new LinkedHashMap<String, Object>();
    row.put("trustAccountId", account.getId());
    row.put("label", label);
    row.put("amount", amount);
    return row;
  }

  private void assembleSweepSections(
      List<TrustAccount> accounts,
      LocalDate yearStart,
      LocalDate yearEnd,
      List<Map<String, Object>> allRows,
      List<Map<String, Object>> sectionSummaries,
      String sweepsSection,
      String unmatchedSection) {
    var ids = accounts.stream().map(TrustAccount::getId).toList();
    var sweeps =
        ids.isEmpty()
            ? List.<TrustReportQueryRepository.FundSweepRow>of()
            : reportQueries.fundSweeps(ids, yearStart, yearEnd);
    var matched = new ArrayList<Map<String, Object>>();
    var unmatched = new ArrayList<Map<String, Object>>();
    for (var sweep : sweeps) {
      var row = new LinkedHashMap<String, Object>();
      row.put("transactionId", sweep.getTransactionId());
      row.put("trustAccountId", sweep.getTrustAccountId());
      row.put("date", sweep.getTransactionDate().toString());
      row.put("reference", sweep.getReference());
      row.put("sweepAmount", sweep.getAmount());
      row.put("fileName", sweep.getFileName());
      row.put("lineNumber", sweep.getLineNumber());
      row.put("lineDate", sweep.getLineDate() != null ? sweep.getLineDate().toString() : null);
      (sweep.getLineNumber() != null ? matched : unmatched).add(row);
    }
    addSweepSection(
        allRows, sectionSummaries, sweepsSection, matched, Section35DataPackQuery::sweepLine);
    addSweepSection(
        allRows,
        sectionSummaries,
        unmatchedSection,
        unmatched,
        Section35DataPackQuery::unmatchedSweepLine);
  }

  private void addSweepSection(
      List<Map<String, Object>> allRows,
      List<Map<String, Object>> sectionSummaries,
      String sectionName,
      List<Map<String, Object>> rows,
      Function<Map<String, Object>, Line> projector) {
    var summary = new LinkedHashMap<String, Object>();
    summary.put("sweepCount", rows.size());
    if (rows.isEmpty()) {
      summary.put("note", NONE_IN_YEAR);
    }
    addSection(allRows, sectionSummaries, sectionName, new ReportResult(rows, summary), projector);
  }

  /** {@code date · file · line n · reference} → the amount paid out (negative). */
  private static Line sweepLine(Map<String, Object> row) {
    String label =
        Stream.of(
                dateWords(row, "date"),
                text(row, "fileName"),
                "line " + text(row, "lineNumber"),
                text(row, "reference"))
            .filter(part -> !part.isBlank())
            .collect(Collectors.joining(" · "));
    return line(label, money(row, "sweepAmount").negate());
  }

  /** {@code date · reference — no statement line} → the amount paid out (negative). */
  private static Line unmatchedSweepLine(Map<String, Object> row) {
    String label =
        Stream.of(dateWords(row, "date"), text(row, "reference"))
                .filter(part -> !part.isBlank())
                .collect(Collectors.joining(" · "))
            + " — no statement line";
    return line(label, money(row, "sweepAmount").negate());
  }

  private void assembleReconciliationSection(
      UUID trustAccountId,
      LocalDate financialYearEnd,
      String sectionName,
      List<Map<String, Object>> allRows,
      List<Map<String, Object>> sectionSummaries) {

    // Find the latest reconciliation on or before the financial year end
    var allRecons =
        reconciliationRepository.findByTrustAccountIdOrderByPeriodEndDesc(trustAccountId);
    var yearEndRecon =
        allRecons.stream().filter(r -> !r.getPeriodEnd().isAfter(financialYearEnd)).findFirst();

    if (yearEndRecon.isEmpty()) {
      var meta = new LinkedHashMap<String, Object>();
      meta.put("sectionName", sectionName);
      meta.put("note", "No reconciliation found on or before financial year end");
      meta.put("rowCount", 0);
      sectionSummaries.add(meta);
      return;
    }

    // Use the specific reconciliation ID to avoid fetching the absolute latest
    var trParams = new HashMap<String, Object>();
    trParams.put("trust_account_id", trustAccountId);
    trParams.put("reconciliation_id", yearEndRecon.get().getId());
    var reconResult = reconciliationQuery.executeAll(trParams);
    // Reconciliation rows already carry label + amount, and they are a computation (bank ->
    // adjusted -> comparison), not an additive list: no Total row.
    addSection(allRows, sectionSummaries, sectionName, reconResult, null);
  }

  /**
   * Adds one sub-report's rows to the pack. G89-F18: the pack's columns are {@code _section},
   * {@code label} and {@code amount}, so every row gets a {@code label} and an {@code amount} from
   * the section's {@code projector} (raw sub-report keys are kept — callers and tests read them),
   * plus one "Total" row per additive section. A {@code null} projector means the rows already
   * carry {@code label} / {@code amount} (reconciliation) and no total is added.
   */
  private void addSection(
      List<Map<String, Object>> allRows,
      List<Map<String, Object>> sectionSummaries,
      String sectionName,
      ReportResult result,
      Function<Map<String, Object>, Line> projector) {

    BigDecimal total = BigDecimal.ZERO;
    for (var row : result.rows()) {
      var taggedRow = new LinkedHashMap<String, Object>(row);
      taggedRow.put("_section", sectionName);
      if (projector != null) {
        Line projected = projector.apply(row);
        taggedRow.put("label", projected.label());
        taggedRow.put("amount", projected.amount());
        // 657D (A-3): the take-on brought-forward line is printed, never totalled
        if (!TrustReceiptsPaymentsQuery.isBroughtForward(row)) {
          total = total.add(projected.amount());
        }
      }
      allRows.add(taggedRow);
    }
    if (projector != null && !result.rows().isEmpty()) {
      var totalRow = new LinkedHashMap<String, Object>();
      totalRow.put("_section", sectionName);
      totalRow.put("label", "Total");
      totalRow.put("amount", total);
      totalRow.put("_total", true);
      allRows.add(totalRow);
    }

    // Add section summary metadata
    var sectionMeta = new LinkedHashMap<String, Object>();
    sectionMeta.put("sectionName", sectionName);
    // 657D (A-3): the brought-forward line is not a movement, so not counted (as transactionCount)
    sectionMeta.put(
        "rowCount",
        (int)
            result.rows().stream()
                .filter(r -> !TrustReceiptsPaymentsQuery.isBroughtForward(r))
                .count());
    if (result.summary() != null) {
      sectionMeta.putAll(result.summary());
    }
    sectionSummaries.add(sectionMeta);
  }

  /** A pack row's {@code label} and {@code amount}. */
  private record Line(String label, BigDecimal amount) {}

  private static Line line(String label, BigDecimal amount) {
    return new Line(label, amount);
  }

  /**
   * {@code date · reference · client (type)}, plus " — {heading}" for a row not on a client ledger
   * → credit − debit (receipts positive).
   */
  private static Line receiptPaymentLine(Map<String, Object> row) {
    if (TrustReceiptsPaymentsQuery.isBroughtForward(row)) {
      // 657D (§17.3.15): the take-on as one brought-forward line, in the same column layout
      return line(
          IntegrityMessages.date(LocalDate.parse(text(row, "date")))
              + " · "
              + TakeOnStatementLines.LABEL,
          money(row, "credit"));
    }
    String type = text(row, "type");
    String heading = text(row, "ledgerHeading");
    String label =
        Stream.of(text(row, "date"), text(row, "reference"), text(row, "clientName"))
                .filter(part -> !part.isBlank())
                .collect(Collectors.joining(" · "))
            + (type.isBlank() ? "" : " (" + type + ")")
            + (heading.isBlank() || TrustReportWords.CLIENT_HEADING.equals(heading)
                ? ""
                : " — " + heading);
    return line(label, money(row, "credit").subtract(money(row, "debit")));
  }

  /** {@code client · institution account} → the balance as at the year end (D-14). */
  private static Line investmentLine(Map<String, Object> row) {
    String placement = (text(row, "institution") + " " + text(row, "accountNumber")).trim();
    String label =
        Stream.of(text(row, "clientName"), placement)
            .filter(part -> !part.isBlank())
            .collect(Collectors.joining(" · "));
    return line(label, money(row, YEAR_END_BALANCE));
  }

  /** A creditor line: the person or creditor, an unidentified deposit with its received date. */
  private static Line creditorLine(Map<String, Object> row) {
    String label = text(row, "clientName");
    if (CreditorLine.Kind.UNIDENTIFIED.name().equals(row.get("kind"))
        && row.get("receivedDate") != null) {
      label = label + " · received " + dateWords(row, "receivedDate");
    }
    return line(label, money(row, "balance"));
  }

  /**
   * A date of a pack item label in words ("12 August 2026"; F-650C-OBS-4), from a {@link LocalDate}
   * or its ISO text; "" when absent.
   */
  private static String dateWords(Map<String, Object> row, String key) {
    Object value = row.get(key);
    if (value == null) {
      return "";
    }
    return IntegrityMessages.date(
        value instanceof LocalDate date ? date : LocalDate.parse(value.toString()));
  }

  private static String text(Map<String, Object> row, String key) {
    Object value = row.get(key);
    return value != null ? value.toString() : "";
  }

  private static BigDecimal money(Map<String, Object> row, String key) {
    return switch (row.get(key)) {
      case BigDecimal amount -> amount;
      case Number number -> new BigDecimal(number.toString());
      case null, default -> BigDecimal.ZERO;
    };
  }
}
