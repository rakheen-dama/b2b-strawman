package io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.report;

import io.b2mash.b2b.b2bstrawman.customer.Customer;
import io.b2mash.b2b.b2bstrawman.customer.CustomerRepository;
import io.b2mash.b2b.b2bstrawman.reporting.ReportQuery;
import io.b2mash.b2b.b2bstrawman.reporting.ReportResult;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.TrustAccountLabels;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.TrustAccountRepository;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.ledger.ClientLedgerService;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.ledger.ClientLedgerService.InvestedStatement;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.takeon.TakeOnStatementLines;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.transaction.TrustLedgerQueryRepository;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.transaction.TrustTransactionRepository;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.transaction.TrustTransactionTypeLabels;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Component;

/**
 * Per-client transaction history with running balance for a trust account.
 *
 * <p>648F (§16.8.5): for a client with section 86(4) investments placed from the account, {@code
 * summary.invested} carries the period's invested block ({@link
 * ClientLedgerService#getClientInvestedStatement}: opening / closing invested balance, capital
 * placed, interest gross / Fund's 5% / net, returned to trust). The trust-reports v4 template
 * (650C) prints it; the rows and columns are unchanged.
 *
 * <p>Phase 93 (657D, §17.3.15): the client's take-on rows in the range are one line, "Balance
 * brought forward — take-on", dated at the cutover ({@link TakeOnStatementLines#fold}, {@code
 * broughtForward: true}); the opening and closing balances are unchanged. The totals and the count
 * exclude that line; {@code summary.broughtForward} carries it with {@code
 * summary.broughtForwardNote}, as Receipts &amp; Payments.
 *
 * <p>Phase 95 follow-up 3 (D-98, F-679B-15): {@code summary.header} ({@link ReportResult#HEADER})
 * names whose ledger it is and on which account — "Client" (the client's name) and "Trust account"
 * ({@link TrustAccountLabels}, never the full number). The statement is per account (FD-7: the
 * account is a required parameter), so the header names exactly one. The v6 template prints both
 * above the period; the CSV export writes them as metadata lines. Rows and figures are unchanged.
 */
@Component
public class ClientLedgerStatementQuery implements ReportQuery {

  private final TrustTransactionRepository transactionRepository;
  private final TrustLedgerQueryRepository ledgerQueries;
  private final ClientLedgerService clientLedgerService;
  private final CustomerRepository customerRepository;
  private final TrustAccountRepository trustAccountRepository;

  public ClientLedgerStatementQuery(
      TrustTransactionRepository transactionRepository,
      TrustLedgerQueryRepository ledgerQueries,
      ClientLedgerService clientLedgerService,
      CustomerRepository customerRepository,
      TrustAccountRepository trustAccountRepository) {
    this.transactionRepository = transactionRepository;
    this.ledgerQueries = ledgerQueries;
    this.clientLedgerService = clientLedgerService;
    this.customerRepository = customerRepository;
    this.trustAccountRepository = trustAccountRepository;
  }

  @Override
  public String getSlug() {
    return "client-ledger-statement";
  }

  @Override
  public java.util.Optional<String> requiredCapability() {
    return java.util.Optional.of(io.b2mash.b2b.b2bstrawman.orgrole.Capability.VIEW_TRUST.name());
  }

  @Override
  public ReportResult execute(Map<String, Object> parameters, Pageable pageable) {
    var queryResult = buildRowsAndBalances(parameters);
    var summary = computeSummary(queryResult);

    int offset = (int) pageable.getOffset();
    int size = pageable.getPageSize();
    int total = queryResult.rows.size();
    int totalPages = (total + size - 1) / size;

    var pagedRows =
        queryResult.rows.subList(Math.min(offset, total), Math.min(offset + size, total));
    return new ReportResult(pagedRows, summary, total, totalPages);
  }

  @Override
  public ReportResult executeAll(Map<String, Object> parameters) {
    var queryResult = buildRowsAndBalances(parameters);
    var summary = computeSummary(queryResult);
    return new ReportResult(queryResult.rows, summary);
  }

  private record QueryResult(
      List<Map<String, Object>> rows,
      BigDecimal openingBalance,
      BigDecimal closingBalance,
      InvestedStatement invested,
      Map<String, Object> header) {}

  private QueryResult buildRowsAndBalances(Map<String, Object> parameters) {
    var trustAccountId = ReportParamUtils.requireUuid(parameters, "trust_account_id");
    var customerId = ReportParamUtils.requireUuid(parameters, "customer_id");
    var dateFrom = ReportParamUtils.requireDate(parameters, "dateFrom");
    var dateTo = ReportParamUtils.requireDate(parameters, "dateTo");

    // Calculate opening balance (all transactions before dateFrom)
    var openingBalance =
        ledgerQueries.clientBalance(trustAccountId, customerId, dateFrom.minusDays(1));

    // Get transactions in the date range
    var transactions =
        transactionRepository.findForStatement(customerId, trustAccountId, dateFrom, dateTo);

    BigDecimal runningBalance = openingBalance;
    var rows = new java.util.ArrayList<Map<String, Object>>();

    // 657D (§17.3.15): the client's take-on rows fold into one brought-forward line
    for (var entry : TakeOnStatementLines.fold(transactions)) {
      if (entry instanceof TakeOnStatementLines.Entry.BroughtForward bf) {
        var row = new LinkedHashMap<String, Object>();
        row.put("date", bf.date().toString());
        row.put("reference", null);
        row.put("type", TakeOnStatementLines.LABEL);
        row.put("description", TakeOnStatementLines.LABEL);
        if (bf.ledgerEffect().signum() >= 0) {
          row.put("credit", bf.ledgerEffect());
          row.put("debit", BigDecimal.ZERO);
        } else {
          row.put("credit", BigDecimal.ZERO);
          row.put("debit", bf.ledgerEffect().negate());
        }
        runningBalance = runningBalance.add(bf.ledgerEffect());
        row.put("runningBalance", runningBalance);
        row.put(TrustReceiptsPaymentsQuery.BROUGHT_FORWARD, true);
        rows.add(row);
        continue;
      }
      var tx = ((TakeOnStatementLines.Entry.Row) entry).transaction();
      var row = new LinkedHashMap<String, Object>();
      row.put("date", tx.getTransactionDate().toString());
      row.put("reference", tx.getReference());
      row.put("type", TrustTransactionTypeLabels.firmLabel(tx.getTransactionType()));
      // The report is handed to the client: a REVERSAL row reads "Reversal — <reference>", never
      // the firm user's reason (Phase 92 W1 / FU-4), the rule of every other client surface
      row.put(
          "description",
          TrustTransactionTypeLabels.clientDescription(
              tx.getTransactionType(), tx.getDescription(), tx.getReference()));

      // Credit or debit by the row's own posted effect (ADR-378), never by type name
      boolean isCredit = tx.getLedgerEffect().signum() > 0;
      if (isCredit) {
        row.put("credit", tx.getAmount());
        row.put("debit", BigDecimal.ZERO);
        runningBalance = runningBalance.add(tx.getAmount());
      } else {
        row.put("credit", BigDecimal.ZERO);
        row.put("debit", tx.getAmount());
        runningBalance = runningBalance.subtract(tx.getAmount());
      }
      row.put("runningBalance", runningBalance);
      rows.add(row);
    }

    // 648F: the client's section 86(4) investments placed from this account, for the range. An
    // inverted range has no rows and no invested block, as before 648F (no upstream check rejects
    // it; getClientInvestedStatement would throw)
    var invested =
        dateTo.isBefore(dateFrom)
            ? InvestedStatement.NONE
            : clientLedgerService.getClientInvestedStatement(
                customerId, trustAccountId, dateFrom, dateTo);

    // Closing balance is the final running balance after all transactions
    return new QueryResult(
        rows, openingBalance, runningBalance, invested, header(customerId, trustAccountId));
  }

  /**
   * The statement's header ({@link ReportResult#HEADER}): the client's name, then the account's
   * label. A line whose record is not found is left out (the rows are empty then too).
   */
  private Map<String, Object> header(UUID customerId, UUID trustAccountId) {
    var header = new LinkedHashMap<String, Object>();
    customerRepository
        .findById(customerId)
        .map(Customer::getName)
        .ifPresent(name -> header.put("Client", name));
    trustAccountRepository
        .findById(trustAccountId)
        .map(TrustAccountLabels::label)
        .ifPresent(label -> header.put("Trust account", label));
    return header;
  }

  private Map<String, Object> computeSummary(QueryResult queryResult) {
    var summary = new LinkedHashMap<String, Object>();

    // 657D (§17.3.15): the brought-forward line is one figure, never a movement — it moves the
    // closing balance but not the totals or the count (as Receipts & Payments)
    BigDecimal totalDebits = BigDecimal.ZERO;
    BigDecimal totalCredits = BigDecimal.ZERO;
    BigDecimal broughtForward = null;
    LocalDate cutover = null;
    int transactionCount = 0;
    for (var row : queryResult.rows) {
      var credit = (BigDecimal) row.get("credit");
      var debit = (BigDecimal) row.get("debit");
      if (TrustReceiptsPaymentsQuery.isBroughtForward(row)) {
        var effect = credit.subtract(debit);
        broughtForward = broughtForward == null ? effect : broughtForward.add(effect);
        if (cutover == null) {
          cutover = LocalDate.parse((String) row.get("date"));
        }
        continue;
      }
      totalDebits = totalDebits.add(debit);
      totalCredits = totalCredits.add(credit);
      transactionCount++;
    }

    summary.put("openingBalance", queryResult.openingBalance);
    summary.put("closingBalance", queryResult.closingBalance);
    summary.put("totalDebits", totalDebits);
    summary.put("totalCredits", totalCredits);
    summary.put("transactionCount", transactionCount);
    summary.put("scopeNote", TrustReportWords.TRUST_ASSETS_NOTE);
    summary.put(ReportResult.HEADER, queryResult.header());
    if (broughtForward != null) {
      summary.put("broughtForward", broughtForward);
      summary.put("broughtForwardNote", TrustReceiptsPaymentsQuery.broughtForwardNote(cutover));
    }
    // A nested map: the firm report screen shows flat summary values only (R-A, 650C prints it)
    if (!queryResult.invested().isEmpty()) {
      var inv = queryResult.invested();
      var invested = new LinkedHashMap<String, Object>();
      invested.put("openingBalance", inv.openingBalance());
      invested.put("capitalPlaced", inv.capitalPlaced());
      invested.put("interestGross", inv.interestGross());
      invested.put("interestFundShare", inv.interestFundShare());
      invested.put("interestNet", inv.interestNet());
      invested.put("returnedToTrust", inv.returnedToTrust());
      invested.put("closingBalance", inv.closingBalance());
      summary.put("invested", invested);
    }
    return summary;
  }
}
