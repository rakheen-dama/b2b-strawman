package io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.report;

import io.b2mash.b2b.b2bstrawman.reporting.ReportDefinition;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Verbatim copy of the v5 (Phase 95 682A) trust-reports factories and templates shipped by {@link
 * TrustReportPackSeeder} at 6d84045dc: the {@code from} side of every v6 field entry (Phase 95
 * follow-up 3, the client ledger statement header). Never edit; a later version appends its own
 * copy (cf. {@link TrustReportsV3}, {@link TrustReportsV4}).
 */
final class TrustReportsV5 {

  private TrustReportsV5() {}

  private static final String ALL_BANKING = "ALL_BANKING";

  private static final String ALL_TRUST = "ALL_TRUST";

  /** The nine v5 slugs, in v5 install order. */
  static final List<String> SLUGS =
      List.of(
          "trust-receipts-payments",
          "client-trust-balances",
          "trust-position",
          "client-ledger-statement",
          "trust-reconciliation",
          "investment-register",
          "trust-interest-charges-schedule",
          "unidentified-deposits-age-analysis",
          "section-35-data-pack");

  // --- Report Definition Factories ---

  /** A fresh copy of the v5 definition for {@code slug}. */
  static ReportDefinition bySlug(String slug) {
    return switch (slug) {
      case "trust-receipts-payments" -> trustReceiptsPaymentsDefinition();
      case "client-trust-balances" -> clientTrustBalancesDefinition();
      case "trust-position" -> trustPositionDefinition();
      case "client-ledger-statement" -> clientLedgerStatementDefinition();
      case "trust-reconciliation" -> trustReconciliationDefinition();
      case "investment-register" -> investmentRegisterDefinition();
      case "trust-interest-charges-schedule" -> trustInterestChargesScheduleDefinition();
      case "unidentified-deposits-age-analysis" -> unidentifiedDepositsAgeDefinition();
      case "section-35-data-pack" -> section35DataPackDefinition();
      default -> throw new IllegalArgumentException("Unknown v5 trust report slug: " + slug);
    };
  }

  /**
   * The {@code trust_account_id} parameter. {@code allOption} (§20.3.10, 682A) is the picker's
   * empty choice on an optional parameter — {@value #ALL_BANKING} ("All banking accounts") or
   * {@value #ALL_TRUST} ("All trust accounts"); null (absent) on a required one. The backend never
   * reads it.
   */
  private static Map<String, Object> trustAccountParam(boolean required, String allOption) {
    var param = new LinkedHashMap<String, Object>();
    param.put("name", "trust_account_id");
    param.put("type", "uuid");
    param.put("label", "Trust Account");
    param.put("required", required);
    param.put("entityType", "trustAccount");
    if (allOption != null) {
      param.put("allOption", allOption);
    }
    return Collections.unmodifiableMap(param);
  }

  private static Map<String, Object> dateParam(String name, String label, boolean required) {
    return Map.of("name", name, "type", "date", "label", label, "required", required);
  }

  private static Map<String, Object> col(String key, String label, String type) {
    return Map.of("key", key, "label", label, "type", type);
  }

  private static Map<String, Object> moneyCol(String key, String label) {
    return Map.of("key", key, "label", label, "type", "currency", "format", "0.00");
  }

  @SafeVarargs
  private static Map<String, Object> parameters(Map<String, Object>... parameters) {
    return Map.<String, Object>of("parameters", List.of(parameters));
  }

  @SafeVarargs
  private static Map<String, Object> columns(Map<String, Object>... columns) {
    return Map.<String, Object>of("columns", List.of(columns));
  }

  private static ReportDefinition definition(
      String name,
      String slug,
      Map<String, Object> parameterSchema,
      Map<String, Object> columnDefinitions,
      String template,
      String description,
      int sortOrder) {
    var def =
        new ReportDefinition(name, slug, "TRUST", parameterSchema, columnDefinitions, template);
    def.setDescription(description);
    def.setSortOrder(sortOrder);
    return def;
  }

  private static ReportDefinition trustReceiptsPaymentsDefinition() {
    return definition(
        "Trust Receipts & Payments",
        "trust-receipts-payments",
        parameters(
            trustAccountParam(false, ALL_BANKING),
            dateParam("dateFrom", "From Date", true),
            dateParam("dateTo", "To Date", true)),
        columns(
            col("accountLabel", "Trust Account", "string"),
            col("date", "Date", "date"),
            col("reference", "Reference", "string"),
            col("type", "Type", "string"),
            col("ledgerHeading", "Ledger", "string"),
            col("clientName", "Client", "string"),
            moneyCol("credit", "Credit"),
            moneyCol("debit", "Debit"),
            moneyCol("balance", "Balance")),
        TRUST_RECEIPTS_PAYMENTS_TEMPLATE,
        "Chronological journal of all trust receipts and payments for a date range.",
        10);
  }

  private static ReportDefinition clientTrustBalancesDefinition() {
    return definition(
        "Trust Creditors List (Rule 54.15)",
        "client-trust-balances",
        parameters(trustAccountParam(false, ALL_TRUST), dateParam("asOfDate", "As at Date", true)),
        columns(
            col("clientName", "Trust Creditor", "string"),
            moneyCol("generalBalance", "General Balance"),
            moneyCol("investedBalance", "Invested (s86(4))"),
            moneyCol("balance", "Total"),
            col("receivedDate", "Received", "date"),
            col("bankDescription", "Bank Description", "string"),
            col("sourceNote", "Source", "string")),
        CLIENT_TRUST_BALANCES_TEMPLATE,
        "Every person and non-client creditor for whom trust money is held, as at a date — the"
            + " locked monthly list where one exists.",
        20);
  }

  private static ReportDefinition trustPositionDefinition() {
    return definition(
        "Trust Position as at a Date",
        "trust-position",
        parameters(dateParam("asOfDate", "As at Date", true), trustAccountParam(false, ALL_TRUST)),
        columns(
            col("accountName", "Trust Account", "string"),
            col("sectionLabel", "Section", "string"),
            moneyCol("cashbook", "Cashbook"),
            moneyCol("clientLedgers", "Client Ledgers"),
            moneyCol("investmentCreditors", "Section 86(4) Investments"),
            moneyCol("fundLedger", "Fidelity Fund Interest & Charges"),
            moneyCol("unidentifiedDeposits", "Unidentified Deposits"),
            moneyCol("interAccount", "Section 86(3) Placements"),
            moneyCol("creditorTotal", "Trust Creditors"),
            moneyCol("difference", "Difference"),
            moneyCol("adjustedBankBalance", "Adjusted Bank Balance"),
            col("bankNote", "Bank Comparison", "string"),
            col("integrity", "Integrity", "string")),
        TRUST_POSITION_TEMPLATE,
        "The cashbook against every trust creditor as at any date, per account and firm-wide, with"
            + " the integrity flags.",
        25);
  }

  private static ReportDefinition clientLedgerStatementDefinition() {
    return definition(
        "Client Ledger Statement",
        "client-ledger-statement",
        parameters(
            trustAccountParam(true, null),
            Map.of(
                "name",
                "customer_id",
                "type",
                "uuid",
                "label",
                "Client",
                "required",
                true,
                "entityType",
                "customer"),
            dateParam("dateFrom", "From Date", true),
            dateParam("dateTo", "To Date", true)),
        columns(
            col("date", "Date", "date"),
            col("reference", "Reference", "string"),
            col("type", "Type", "string"),
            col("description", "Description", "string"),
            moneyCol("debit", "Debit"),
            moneyCol("credit", "Credit"),
            moneyCol("runningBalance", "Running Balance")),
        CLIENT_LEDGER_STATEMENT_TEMPLATE,
        "Per-client transaction history with running balance.",
        30);
  }

  private static ReportDefinition trustReconciliationDefinition() {
    return definition(
        "Trust Reconciliation",
        "trust-reconciliation",
        parameters(
            trustAccountParam(true, null),
            Map.of(
                "name",
                "reconciliation_id",
                "type",
                "uuid",
                "label",
                "Reconciliation",
                "required",
                false)),
        columns(
            col("section", "Section", "string"),
            col("label", "Item", "string"),
            moneyCol("amount", "Amount")),
        TRUST_RECONCILIATION_TEMPLATE,
        "Bank, cashbook and trust creditors compared at the reconciliation's period end, with the"
            + " stored creditor breakdown.",
        40);
  }

  private static ReportDefinition investmentRegisterDefinition() {
    return definition(
        "Investment Register",
        "investment-register",
        parameters(
            trustAccountParam(true, null),
            Map.of(
                "name",
                "status",
                "type",
                "enum",
                "label",
                "Status Filter",
                "required",
                false,
                "options",
                List.of("ACTIVE", "MATURED", "WITHDRAWN"),
                "optionLabels",
                Map.of("ACTIVE", "Active", "MATURED", "Matured", "WITHDRAWN", "Withdrawn")),
            Map.of(
                "name",
                "investmentBasis",
                "type",
                "enum",
                "label",
                "Investment Basis",
                "required",
                false,
                "options",
                List.of("FIRM_DISCRETION", "CLIENT_INSTRUCTION"),
                "optionLabels",
                Map.of(
                    "FIRM_DISCRETION",
                    "Section 86(3) — firm's discretion",
                    "CLIENT_INSTRUCTION",
                    "Section 86(4) — client's instruction"))),
        columns(
            col("clientName", "Client", "string"),
            col("institution", "Institution", "string"),
            col("accountNumber", "Account #", "string"),
            col("investmentAccountName", "Investment Account", "string"),
            col("basisLabel", "Basis", "string"),
            moneyCol("principal", "Principal"),
            moneyCol("balance", "Balance"),
            moneyCol("grossInterest", "Gross Interest"),
            moneyCol("fundShare", "Fund 5%"),
            moneyCol("interestEarned", "Net Interest"),
            col("statusLabel", "Status", "string")),
        INVESTMENT_REGISTER_TEMPLATE,
        "Every trust investment on the books: account, basis, principal, balance and interest —"
            + " gross, the Fund's 5% and net.",
        50);
  }

  private static ReportDefinition trustInterestChargesScheduleDefinition() {
    return definition(
        "Interest and Charges Schedule (Rule 54.28)",
        "trust-interest-charges-schedule",
        parameters(
            dateParam("dateFrom", "From Month", true),
            dateParam("dateTo", "To Month", true),
            trustAccountParam(false, ALL_TRUST)),
        columns(
            col("accountName", "Trust Account", "string"),
            col("sectionLabel", "Section", "string"),
            col("month", "Month", "string"),
            moneyCol("fundBroughtForward", "Fund Ledger b/f"),
            moneyCol("grossInterestCashbook", "Gross Interest (Cashbook)"),
            moneyCol("grossInterestMemo", "Gross Interest (At Source, Memo)"),
            moneyCol("clientShare", "Client's Share (s86(4))"),
            moneyCol("fundShareCredited", "Fund 5% Credited"),
            moneyCol("fundSharePaidAtSource", "Fund 5% Paid at Source"),
            moneyCol("chargesRecoverable", "Charges Recoverable"),
            moneyCol("chargesNonRecoverable", "Charges Non-recoverable"),
            moneyCol("chargesVat", "VAT in Charges"),
            moneyCol("chargesMemo", "Charges (At Source, Memo)"),
            moneyCol("chargesMemoVat", "VAT (Memo)"),
            moneyCol("chargesRefunded", "Charges Refunded"),
            moneyCol("paidToFund", "Paid to the Fund"),
            moneyCol("fundCarriedForward", "Fund Ledger c/f"),
            col("check", "Check", "string")),
        TRUST_INTEREST_CHARGES_SCHEDULE_TEMPLATE,
        "Rule 54.28: interest earned and charges levied per trust account and month, the Fund"
            + " ledger brought forward and carried forward; memo figures shown separately.",
        60);
  }

  private static ReportDefinition unidentifiedDepositsAgeDefinition() {
    return definition(
        "Unidentified Deposits Age Analysis",
        "unidentified-deposits-age-analysis",
        parameters(dateParam("asOfDate", "As at Date", true), trustAccountParam(false, ALL_TRUST)),
        columns(
            col("accountName", "Trust Account", "string"),
            col("receivedDate", "Received", "date"),
            col("bankDescription", "Bank Description", "string"),
            moneyCol("amount", "Amount"),
            col("ageDays", "Age (days)", "integer"),
            col("band", "Age Band", "string"),
            col("position", "Position", "string")),
        UNIDENTIFIED_DEPOSITS_AGE_TEMPLATE,
        "Unidentified deposits open as at a date by age band, and those allocated or paid to the"
            + " Fund in the twelve months to it.",
        65);
  }

  private static ReportDefinition section35DataPackDefinition() {
    return definition(
        "Section 35 Data Pack",
        "section-35-data-pack",
        parameters(
            trustAccountParam(false, ALL_TRUST),
            Map.of(
                "name",
                "financial_year_end",
                "type",
                "date",
                "label",
                "Financial Year End",
                "required",
                true)),
        columns(
            col("_section", "Section", "string"),
            col("label", "Item", "string"),
            moneyCol("amount", "Amount")),
        SECTION_35_TEMPLATE,
        "Composite report combining all trust sub-reports for Section 35 compliance.",
        70);
  }

  // --- Thymeleaf Template Constants (v4, Phase 92 650C) ---

  /**
   * A rand cell: {@code th:with} binds {@code expr}, printed "R 1 250,00" / "-R 1 250,00", "—" when
   * absent (a null number would fail the PDF export).
   */
  private static String rand(String expr) {
    return "th:with=\"v=${"
        + expr
        + "}\" th:text=\"${v == null ? '—' : (v lt 0 ? '-R ' + #numbers.formatDecimal(v * -1, 1,"
        + " 'WHITESPACE', 2, 'COMMA') : 'R ' + #numbers.formatDecimal(v, 1, 'WHITESPACE', 2,"
        + " 'COMMA'))}\"";
  }

  private static final String TRUST_REPORT_STYLE =
      """
              body { font-family: 'Helvetica Neue', Arial, sans-serif; font-size: 11px; color: #1a1a2e; margin: 0; padding: 20px; }
              .header { display: table; width: 100%; margin-bottom: 20px; border-bottom: 3px solid #1a1a2e; padding-bottom: 15px; }
              .header-left { display: table-cell; vertical-align: middle; }
              .header-right { display: table-cell; text-align: right; vertical-align: middle; }
              h1 { font-size: 20px; margin: 0 0 5px 0; }
              h2 { font-size: 13px; margin: 18px 0 8px 0; }
              .scope-note { font-size: 10px; color: #444; margin: 4px 0 0 0; }
              .note { font-size: 10px; color: #666; margin: 0 0 10px 0; }
              .param-summary { font-size: 10px; color: #666; margin-bottom: 20px; padding: 8px 12px; background: #f8f9fa; border-radius: 4px; }
              table.data { width: 100%; border-collapse: collapse; margin-bottom: 20px; }
              table.data th { padding: 8px 10px; text-align: left; font-size: 10px; font-weight: 600; text-transform: uppercase; letter-spacing: 0.5px; color: #fff; background-color: #1a1a2e; }
              table.data td { padding: 8px 10px; border-bottom: 1px solid #e2e8f0; font-size: 11px; }
              table.data tr:nth-child(even) td { background: #f8f9fa; }
              table.data tfoot td { font-weight: 700; border-top: 2px solid #1a1a2e; padding-top: 10px; }
              table.compact th, table.compact td { padding: 4px 5px; font-size: 8px; }
              .text-right { text-align: right; }
              .footer { margin-top: 30px; padding-top: 10px; border-top: 1px solid #e2e8f0; font-size: 9px; color: #999; display: table; width: 100%; }
              .footer-left { display: table-cell; }
              .footer-right { display: table-cell; text-align: right; }
      """;

  /** The document head and the header every trust report prints, with the §16.8 scope note. */
  private static String head(String title) {
    return """
        <!DOCTYPE html>
        <html xmlns:th="http://www.thymeleaf.org">
        <head>
            <meta charset="UTF-8"/>
            <title th:text="${report.name}">%s</title>
            <style>"""
            .formatted(title)
        + TRUST_REPORT_STYLE
        + """
            </style>
        </head>
        <body>
            <div class="header">
                <div class="header-left"><h1 th:text="${report.name}">%s</h1><p class="scope-note">%s</p></div>
                <div class="header-right"><div th:text="'Generated: ' + ${generatedAt}" style="font-size: 10px; color: #666;"></div></div>
            </div>
        """
            .formatted(title, TrustReportWords.TRUST_ASSETS_NOTE);
  }

  /**
   * The head of a wide report (trust position, the Rule 54.28 schedule): the page turns landscape
   * so every column is on it — on portrait A4 the last columns were cut off (F-650C-OBS-1).
   */
  private static String wideHead(String title) {
    return head(title).replace("</style>", "    @page { size: A4 landscape; }\n    </style>");
  }

  private static final String FOOT =
      """
          <div class="footer"><div class="footer-right" th:text="'Generated ' + ${generatedAt}"></div></div>
      </body>
      </html>
      """;

  /**
   * v5 (682A, §20.3.10): the "All banking accounts" body of the Receipts &amp; Payments PDF,
   * printed only when the result has {@code summary.blocks} — per account its label, its rows
   * (matched by {@code trustAccountId}, the Rule 54.28 schedule precedent), its totals and its
   * ledger headings; then the grand total. It follows the per-account tables on the same line, so a
   * per-account PDF is byte-identical to v4's.
   */
  private static final String ALL_BANKING_ACCOUNTS_BLOCKS =
      """
      <div th:unless="${summary['blocks'] == null}">
          <div th:each="block : ${summary['blocks']}">
              <h2 th:text="${block['accountLabel']}">Account</h2>
              <table class="data">
                  <thead><tr><th>Date</th><th>Reference</th><th>Type</th><th>Ledger</th><th>Client</th><th class="text-right">Credit</th><th class="text-right">Debit</th><th class="text-right">Balance</th></tr></thead>
                  <tbody>
                      <tr th:each="row : ${rows}" th:if="${row['trustAccountId'] == block['trustAccountId']}">
                          <td th:text="${row['date']}"></td><td th:text="${row['reference']}"></td><td th:text="${row['type']}"></td><td th:text="${row['ledgerHeading']}"></td><td th:text="${row['clientName']}"></td>
      """
          + cells("row", "credit", "debit", "balance")
          + """
                      </tr>
                  </tbody>
                  <tfoot><tr><td colspan="5">Total</td>
      """
          + cells("block", "totalReceipts", "totalPayments")
          + """
                  <td></td></tr></tfoot>
              </table>
              <h2>By ledger</h2>
              <table class="data">
                  <thead><tr><th>Ledger</th><th class="text-right">Receipts</th><th class="text-right">Payments</th></tr></thead>
                  <tbody>
                      <tr th:each="h : ${block['headings']}">
                          <td th:text="${h['heading']}"></td>
      """
          + cells("h", "receipts", "payments")
          + """
                      </tr>
                  </tbody>
              </table>
          </div>
          <h2>All banking accounts</h2>
          <table class="data">
              <thead><tr><th>Ledger</th><th class="text-right">Receipts</th><th class="text-right">Payments</th></tr></thead>
              <tbody>
                  <tr th:each="h : ${summary['headings']}">
                      <td th:text="${h['heading']}"></td>
      """
          + cells("h", "receipts", "payments")
          + """
                  </tr>
              </tbody>
              <tfoot><tr><td>Total</td>
      """
          + cells("summary", "totalReceipts", "totalPayments")
          + """
              </tr></tfoot>
          </table>
      </div>""";

  private static final String TRUST_RECEIPTS_PAYMENTS_TEMPLATE =
      head("Trust Receipts &amp; Payments")
          + """
              <div class="param-summary">
                  <strong>Period:</strong> <span th:text="${parameters.dateFrom}"></span> to <span th:text="${parameters.dateTo}"></span>
              </div>
              <table class="data" th:if="${summary['blocks'] == null}">
                  <thead><tr><th>Date</th><th>Reference</th><th>Type</th><th>Ledger</th><th>Client</th><th class="text-right">Credit</th><th class="text-right">Debit</th><th class="text-right">Balance</th></tr></thead>
                  <tbody>
                      <tr th:each="row : ${rows}">
                          <td th:text="${row['date']}"></td><td th:text="${row['reference']}"></td><td th:text="${row['type']}"></td><td th:text="${row['ledgerHeading']}"></td><td th:text="${row['clientName']}"></td>
          """
          + "                <td class=\"text-right\" "
          + rand("row['credit']")
          + "></td>\n                <td class=\"text-right\" "
          + rand("row['debit']")
          + "></td>\n                <td class=\"text-right\" "
          + rand("row['balance']")
          + """
          ></td>
                      </tr>
                  </tbody>
              </table>
              <h2 th:if="${summary['blocks'] == null}">By ledger</h2>
              <table class="data" th:if="${summary['blocks'] == null}">
                  <thead><tr><th>Ledger</th><th class="text-right">Receipts</th><th class="text-right">Payments</th></tr></thead>
                  <tbody>
                      <tr th:each="h : ${summary['headings']}">
                          <td th:text="${h['heading']}"></td>
          """
          + "                <td class=\"text-right\" "
          + rand("h['receipts']")
          + "></td>\n                <td class=\"text-right\" "
          + rand("h['payments']")
          + """
          ></td>
                      </tr>
                  </tbody>
              </table>"""
          + ALL_BANKING_ACCOUNTS_BLOCKS
          + "\n"
          + FOOT;

  private static final String CLIENT_TRUST_BALANCES_TEMPLATE =
      head("Trust Creditors List (Rule 54.15)")
          + """
              <div class="param-summary">
                  <strong>As at:</strong> <span th:text="${parameters.asOfDate}"></span>
              </div>
              <p class="note" th:each="a : ${summary['accounts']}" th:text="${a['accountName'] + ': ' + a['sourceNote']}"></p>
              <table class="data">
                  <thead><tr><th>Trust creditor</th><th class="text-right">General</th><th class="text-right">Invested (s86(4))</th><th class="text-right">Total</th><th>Received</th><th>Bank description</th></tr></thead>
                  <tbody>
                      <tr th:each="row : ${rows}">
                          <td th:text="${row['clientName']}"></td>
          """
          + "                <td class=\"text-right\" "
          + rand("row['generalBalance']")
          + "></td>\n                <td class=\"text-right\" "
          + rand("row['investedBalance']")
          + "></td>\n                <td class=\"text-right\" "
          + rand("row['balance']")
          + """
          ></td>
                          <td th:text="${row['receivedDate']}"></td><td th:text="${row['bankDescription']}"></td>
                      </tr>
                  </tbody>
              </table>
              <h2>Comparison</h2>
              <table class="data">
                  <tbody>
          """
          + "            <tr><td>Total trust creditors</td><td class=\"text-right\" "
          + rand("summary['creditorTotal']")
          + "></td></tr>\n            <tr><td>Trust bank (adjusted, per trust banking account)</td><td class=\"text-right\" "
          + rand("summary['bankTotal']")
          + "></td></tr>\n            <tr><td>Trust investment accounts</td><td class=\"text-right\" "
          + rand("summary['investmentAccountTotal']")
          + "></td></tr>\n            <tr><td>Trust cash</td><td class=\"text-right\" th:text=\"${summary['trustCashNote']}\"></td></tr>\n            <tr><td><strong>Difference</strong></td><td class=\"text-right\" "
          + rand("summary['difference']")
          + """
          ></td></tr>
                  </tbody>
              </table>
              <p class="note" th:if="${summary['interAccountNote'] != null}" th:text="${summary['interAccountNote']}"></p>
              <div th:if="${not #lists.isEmpty(summary['afterLock'])}">
                  <h2>Entered after the list was locked</h2>
                  <table class="data">
                      <thead><tr><th>Account</th><th>Date</th><th>Reference</th><th>Type</th><th>Client</th><th class="text-right">Cashbook effect</th></tr></thead>
                      <tbody>
                          <tr th:each="e : ${summary['afterLock']}">
                              <td th:text="${e['accountName']}"></td><td th:text="${e['transactionDate']}"></td><td th:text="${e['reference']}"></td><td th:text="${e['typeLabel']}"></td><td th:text="${e['clientName']}"></td>
          """
          + "                    <td class=\"text-right\" "
          + rand("e['cashbookEffect']")
          + "></td>\n                </tr>\n            </tbody>\n            <tfoot><tr><td colspan=\"5\">Net effect</td><td class=\"text-right\" "
          + rand("summary['afterLockNet']")
          + """
          ></td></tr></tfoot>
                  </table>
              </div>
          """
          + FOOT;

  private static final String TRUST_POSITION_TEMPLATE =
      wideHead("Trust Position as at a Date")
          + """
              <div class="param-summary">
                  <strong>As at:</strong> <span th:text="${parameters.asOfDate}"></span>
              </div>
              <table class="data compact">
                  <thead><tr><th>Trust account</th><th>Section</th><th class="text-right">Cashbook</th><th class="text-right">Client ledgers</th><th class="text-right">s86(4) investments</th><th class="text-right">Fund interest &amp; charges</th><th class="text-right">Unidentified deposits</th><th class="text-right">s86(3) placements</th><th class="text-right">Trust creditors</th><th class="text-right">Difference</th><th class="text-right">Adjusted bank</th><th>Integrity</th></tr></thead>
                  <tbody>
                      <tr th:each="row : ${rows}">
                          <td th:text="${row['accountName']}"></td><td th:text="${row['sectionLabel']}"></td>
          """
          + cells(
              "row",
              "cashbook",
              "clientLedgers",
              "investmentCreditors",
              "fundLedger",
              "unidentifiedDeposits",
              "interAccount",
              "creditorTotal",
              "difference",
              "adjustedBankBalance")
          + """
                          <td><span th:text="${row['integrity']}"></span><br th:if="${row['bankNote'] != null}"/><span th:if="${row['bankNote'] != null}" th:text="${row['bankNote']}"></span></td>
                      </tr>
                  </tbody>
                  <tfoot><tr><td colspan="2">Firm-wide</td>
          """
          + cells(
              "summary",
              "cashbook",
              "clientLedgers",
              "investmentCreditors",
              "fundLedger",
              "unidentifiedDeposits",
              "interAccount",
              "creditorTotal",
              "difference")
          + """
                  <td></td><td></td></tr></tfoot>
              </table>
              <div th:if="${not #lists.isEmpty(summary['firmFlags'])}">
                  <h2>Firm-wide integrity</h2>
                  <table class="data">
                      <thead><tr><th>Severity</th><th>Finding</th></tr></thead>
                      <tbody>
                          <tr th:each="f : ${summary['firmFlags']}"><td th:text="${f['severity']}"></td><td th:text="${f['message']}"></td></tr>
                      </tbody>
                  </table>
              </div>
          """
          + FOOT;

  /** One right-aligned rand cell per key of {@code var}. */
  private static String cells(String var, String... keys) {
    var sb = new StringBuilder();
    for (var key : keys) {
      sb.append("                <td class=\"text-right\" ")
          .append(rand(var + "['" + key + "']"))
          .append("></td>\n");
    }
    return sb.toString();
  }

  private static final String CLIENT_LEDGER_STATEMENT_TEMPLATE =
      head("Client Ledger Statement")
          + """
              <div class="param-summary">
                  <strong>Period:</strong> <span th:text="${parameters.dateFrom}"></span> to <span th:text="${parameters.dateTo}"></span>
              </div>
              <table class="data">
                  <thead><tr><th>Date</th><th>Reference</th><th>Type</th><th>Description</th><th class="text-right">Debit</th><th class="text-right">Credit</th><th class="text-right">Balance</th></tr></thead>
                  <tbody>
                      <tr th:each="row : ${rows}">
                          <td th:text="${row['date']}"></td><td th:text="${row['reference']}"></td><td th:text="${row['type']}"></td><td th:text="${row['description']}"></td>
          """
          + cells("row", "debit", "credit", "runningBalance")
          + """
                      </tr>
                  </tbody>
              </table>
              <div th:if="${summary['invested'] != null}" th:with="inv=${summary['invested']}">
                  <h2>Section 86(4) investment</h2>
                  <table class="data">
                      <tbody>
          """
          + "                <tr><td>Invested balance at the start of the period</td><td class=\"text-right\" "
          + rand("inv['openingBalance']")
          + "></td></tr>\n                <tr><td>Capital placed</td><td class=\"text-right\" "
          + rand("inv['capitalPlaced']")
          + "></td></tr>\n                <tr><td>Interest earned (gross)</td><td class=\"text-right\" "
          + rand("inv['interestGross']")
          + "></td></tr>\n                <tr><td>Less: the Fund's 5%</td><td class=\"text-right\" "
          + rand("inv['interestFundShare']")
          + "></td></tr>\n                <tr><td>Interest to the client (net)</td><td class=\"text-right\" "
          + rand("inv['interestNet']")
          + "></td></tr>\n                <tr><td>Returned to trust</td><td class=\"text-right\" "
          + rand("inv['returnedToTrust']")
          + "></td></tr>\n                <tr><td><strong>Invested balance at the end of the period</strong></td><td class=\"text-right\" "
          + rand("inv['closingBalance']")
          + """
          ></td></tr>
                      </tbody>
                  </table>
              </div>
          """
          + FOOT;

  private static final String TRUST_RECONCILIATION_TEMPLATE =
      head("Trust Reconciliation")
          + """
              <div class="param-summary">
                  <strong>Period end:</strong> <span th:text="${summary['periodEnd']}"></span>
                  <span th:if="${summary['status'] != null}" th:text="' · ' + ${summary['status']}"></span>
              </div>
              <p class="note" th:if="${summary['message'] != null}" th:text="${summary['message']}"></p>
              <table class="data">
                  <thead><tr><th>Section</th><th>Item</th><th class="text-right">Amount</th></tr></thead>
                  <tbody>
                      <tr th:each="row : ${rows}">
                          <td th:text="${row['section']}"></td><td th:text="${row['label']}"></td>
          """
          + cells("row", "amount")
          + """
                      </tr>
                  </tbody>
              </table>
          """
          + FOOT;

  private static final String INVESTMENT_REGISTER_TEMPLATE =
      head("Investment Register")
          + """
              <table class="data compact">
                  <thead><tr><th>Client</th><th>Institution</th><th>Account #</th><th>Investment account</th><th>Basis</th><th class="text-right">Principal</th><th class="text-right">Balance</th><th class="text-right">Gross interest</th><th class="text-right">Fund 5%</th><th class="text-right">Net interest</th><th>Status</th></tr></thead>
                  <tbody>
                      <tr th:each="row : ${rows}">
                          <td th:text="${row['clientName']}"></td><td th:text="${row['institution']}"></td><td th:text="${row['accountNumber']}"></td><td th:text="${row['investmentAccountName']}"></td><td th:text="${row['basisLabel']}"></td>
          """
          + cells("row", "principal", "balance", "grossInterest", "fundShare", "interestEarned")
          + """
                          <td th:text="${row['statusLabel']}"></td>
                      </tr>
                  </tbody>
                  <tfoot><tr><td colspan="5">Total</td>
          """
          + cells(
              "summary",
              "totalPrincipal",
              "totalBalance",
              "totalGrossInterest",
              "totalFundShare",
              "totalInterestEarned")
          + """
                  <td></td></tr></tfoot>
              </table>
          """
          + FOOT;

  private static final String TRUST_INTEREST_CHARGES_SCHEDULE_TEMPLATE =
      wideHead("Interest and Charges Schedule (Rule 54.28)")
          + """
              <div class="param-summary">
                  <strong>Period:</strong> <span th:text="${summary['periodFrom']}"></span> to <span th:text="${summary['periodTo']}"></span>
              </div>
              <p class="note">In the cashbook and at source (memo) are separate figures and are never added together. The Fund's 5% paid at source and every memo figure never reached the Fund ledger.</p>
              <div th:each="block : ${summary['blocks']}">
                  <h2 th:text="${block['accountName'] + ' — ' + block['sectionLabel']}">Account</h2>
                  <table class="data compact">
                      <thead><tr><th>Month</th><th class="text-right">Fund ledger b/f</th><th class="text-right">Gross interest (cashbook)</th><th class="text-right">Gross interest (at source, memo)</th><th class="text-right">Client's share (s86(4))</th><th class="text-right">Fund 5% credited</th><th class="text-right">Fund 5% paid at source</th><th class="text-right">Charges recoverable</th><th class="text-right">Charges non-recoverable</th><th class="text-right">VAT in charges</th><th class="text-right">Charges (at source, memo)</th><th class="text-right">VAT (memo)</th><th class="text-right">Charges refunded</th><th class="text-right">Paid to the Fund</th><th class="text-right">Fund ledger c/f</th><th>Check</th></tr></thead>
                      <tbody>
                          <tr th:each="row : ${rows}" th:if="${row['trustAccountId'] == block['trustAccountId']}">
                              <td th:text="${row['month']}"></td>
          """
          + cells(
              "row",
              "fundBroughtForward",
              "grossInterestCashbook",
              "grossInterestMemo",
              "clientShare",
              "fundShareCredited",
              "fundSharePaidAtSource",
              "chargesRecoverable",
              "chargesNonRecoverable",
              "chargesVat",
              "chargesMemo",
              "chargesMemoVat",
              "chargesRefunded",
              "paidToFund",
              "fundCarriedForward")
          + """
                              <td th:text="${row['check']}"></td>
                          </tr>
                      </tbody>
                      <tfoot><tr><td>Period</td>
          """
          + cells(
              "block",
              "fundBroughtForward",
              "grossInterestCashbook",
              "grossInterestMemo",
              "clientShare",
              "fundShareCredited",
              "fundSharePaidAtSource",
              "chargesRecoverable",
              "chargesNonRecoverable",
              "chargesVat",
              "chargesMemo",
              "chargesMemoVat",
              "chargesRefunded",
              "paidToFund",
              "fundCarriedForward")
          + """
                      <td th:text="${block['check']}"></td>
                      </tr></tfoot>
                  </table>
              </div>
          """
          + FOOT;

  private static final String UNIDENTIFIED_DEPOSITS_AGE_TEMPLATE =
      head("Unidentified Deposits Age Analysis")
          + """
              <div class="param-summary">
                  <strong>As at:</strong> <span th:text="${summary['asOfDate']}"></span>
              </div>
              <table class="data">
                  <thead><tr><th>Trust account</th><th>Received</th><th>Bank description</th><th class="text-right">Amount</th><th class="text-right">Age (days)</th><th>Age band</th><th>Position</th></tr></thead>
                  <tbody>
                      <tr th:each="row : ${rows}">
                          <td th:text="${row['accountName']}"></td><td th:text="${row['receivedDate']}"></td><td th:text="${row['bankDescription']}"></td>
          """
          + cells("row", "amount")
          + """
                          <td class="text-right" th:text="${row['ageDays'] == null ? '—' : row['ageDays']}"></td><td th:text="${row['band']}"></td><td th:text="${row['position']}"></td>
                      </tr>
                  </tbody>
              </table>
              <h2>Open as at the date</h2>
              <table class="data">
                  <tbody>
          """
          + "            <tr><td>0–30 days</td><td class=\"text-right\" "
          + rand("summary['upToOneMonthTotal']")
          + "></td></tr>\n            <tr><td>31–90 days</td><td class=\"text-right\" "
          + rand("summary['oneToThreeMonthsTotal']")
          + "></td></tr>\n            <tr><td>91–180 days</td><td class=\"text-right\" "
          + rand("summary['threeToSixMonthsTotal']")
          + "></td></tr>\n            <tr><td>181–365 days</td><td class=\"text-right\" "
          + rand("summary['sixToTwelveMonthsTotal']")
          + "></td></tr>\n            <tr><td>Over one year</td><td class=\"text-right\" "
          + rand("summary['overOneYearTotal']")
          + "></td></tr>\n            <tr><td><strong>Total open</strong></td><td class=\"text-right\" "
          + rand("summary['openTotal']")
          + """
          ></td></tr>
                  </tbody>
              </table>
          """
          + FOOT;

  private static final String SECTION_35_TEMPLATE =
      head("Section 35 Data Pack")
              .replace(
                  "</style>",
                  "    .section-header { background: #f0f4f8; padding: 10px; margin: 20px 0 10px 0; font-weight: 700; font-size: 14px; border-left: 4px solid #1a1a2e; }\n    </style>")
          + """
              <div class="param-summary">
                  <strong>Financial Year:</strong>
                  <span th:text="${summary['financialYearStart']}"></span> to
                  <span th:text="${summary['financialYearEnd']}"></span>
              </div>
              <div th:each="section : ${summary['sections']}">
                  <div class="section-header" th:text="${section['sectionName']}">Section</div>
                  <p th:if="${section['note'] != null}" class="note" th:text="${section['note']}"></p>
                  <table class="data" th:if="${section['rowCount'] > 0}">
                      <thead><tr><th>Item</th><th class="text-right">Amount</th></tr></thead>
                      <tbody>
                          <tr th:each="row : ${rows}" th:if="${row['_section'] == section['sectionName']}" th:style="${row['_total'] != null} ? 'font-weight: 700;' : null">
                              <td th:text="${row['label']}"></td>
          """
          + cells("row", "amount")
          + """
                          </tr>
                      </tbody>
                  </table>
              </div>
          """
          + FOOT;
}
