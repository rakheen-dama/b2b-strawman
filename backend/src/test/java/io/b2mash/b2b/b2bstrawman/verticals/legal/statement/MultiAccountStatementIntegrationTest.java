package io.b2mash.b2b.b2bstrawman.verticals.legal.statement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import io.b2mash.b2b.b2bstrawman.TestcontainersConfiguration;
import io.b2mash.b2b.b2bstrawman.multitenancy.RequestScopes;
import io.b2mash.b2b.b2bstrawman.provisioning.TenantProvisioningService;
import io.b2mash.b2b.b2bstrawman.settings.OrgSettingsRepository;
import io.b2mash.b2b.b2bstrawman.settings.OrgSettingsService;
import io.b2mash.b2b.b2bstrawman.template.CustomerContextBuilder;
import io.b2mash.b2b.b2bstrawman.template.DocumentTemplate;
import io.b2mash.b2b.b2bstrawman.template.DocumentTemplateRepository;
import io.b2mash.b2b.b2bstrawman.template.PdfRenderingService;
import io.b2mash.b2b.b2bstrawman.template.TemplateCategory;
import io.b2mash.b2b.b2bstrawman.template.TemplateEntityType;
import io.b2mash.b2b.b2bstrawman.template.TiptapRenderer;
import io.b2mash.b2b.b2bstrawman.template.VariableFormatter;
import io.b2mash.b2b.b2bstrawman.testutil.TestJwtFactory;
import io.b2mash.b2b.b2bstrawman.testutil.TestMemberHelper;
import io.b2mash.b2b.b2bstrawman.testutil.TrustBooksFixture;
import io.b2mash.b2b.b2bstrawman.testutil.TrustBooksFixture.Client;
import io.b2mash.b2b.b2bstrawman.testutil.TrustBooksHarness.Expected;
import io.b2mash.b2b.b2bstrawman.verticals.legal.statement.dto.GenerateStatementRequest;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.InvestmentBasis;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.TrustAccountService;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.TrustAccountService.CreateTrustAccountRequest;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.investment.InterestPresentation;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.investment.TrustInvestmentService.RecordInvestmentInterestRequest;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.ledger.ClientLedgerService;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.ledger.ClientTrustBalancesService;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.ledger.ClientTrustBalancesService.AccountActivity;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.ledger.ClientTrustStatementContext;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.transaction.TrustTransaction;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.transaction.TrustTransactionRepository;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.stream.Stream;
import org.jsoup.Jsoup;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.util.HtmlUtils;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

/**
 * Phase 95 slice 681B (§20.3.6, ADR-407, FD-2 / FD-10 / FD-16): the Statement of Account and the
 * Client Trust Statement print every trust account the inclusion rule names — one "Trust accounts"
 * table with a total line and the movements with an Account column, every figure the sum of its
 * rows. With one included account the documents are unchanged ({@link
 * SingleAccountStatementGoldenTest}).
 *
 * <p>Three banking accounts: Alpha (primary), Beta, Gamma (closed), in that display order. Every
 * posting goes through {@code TrustBooksHarness.assertMoves}; the class ends with {@code
 * assertFirmBalanced}.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class MultiAccountStatementIntegrationTest {

  private static final String ORG_ID = "org_681b_multi_account";
  private static final String OWNER = "user_681b_owner";
  private static final String APPROVER = "user_681b_approver";
  private static final Set<String> TRUST_READER =
      Set.of("VIEW_TRUST", "MANAGE_TRUST", "VIEW_LEGAL", "GENERATE_STATEMENT_OF_ACCOUNT");
  private static final Set<String> NO_VIEW_TRUST =
      Set.of("VIEW_LEGAL", "GENERATE_STATEMENT_OF_ACCOUNT");
  private static final Locale ZA = VariableFormatter.resolveLocale("ZAR");

  private static final String ALPHA_NUMBER = "62000061111";
  private static final String BETA_NUMBER = "62000062222";
  private static final String GAMMA_NUMBER = "62000063333";

  /** A name that must be escaped in HTML. */
  private static final String ALPHA_NAME = "Alpha & Co's <Trust>";

  private static final String ALPHA = ALPHA_NAME + " · ••••1111";
  private static final String BETA = "Beta Trust · ••••2222";
  private static final String GAMMA = "Gamma Trust · ••••3333";
  private static final List<String> NEW_KEYS =
      List.of("multi_account", "account_count", "accounts", "total_held");
  private static final LocalDate HISTORY_START = LocalDate.EPOCH;

  @Autowired private MockMvc mockMvc;
  @Autowired private TenantProvisioningService provisioningService;
  @Autowired private TrustBooksFixture fixture;
  @Autowired private OrgSettingsService orgSettingsService;
  @Autowired private OrgSettingsRepository orgSettingsRepository;
  @Autowired private TransactionTemplate transactionTemplate;
  @Autowired private TrustAccountService trustAccountService;
  @Autowired private StatementService statementService;
  @Autowired private StatementOfAccountContextBuilder statementContextBuilder;
  @Autowired private ClientTrustStatementContext clientTrustStatementContext;
  @Autowired private CustomerContextBuilder customerContextBuilder;
  @Autowired private ClientTrustBalancesService balances;
  @Autowired private ClientLedgerService clientLedgerService;
  @Autowired private DocumentTemplateRepository documentTemplateRepository;
  @Autowired private TiptapRenderer tiptapRenderer;
  @Autowired private PdfRenderingService pdfRenderingService;
  @Autowired private TrustTransactionRepository trustTransactionRepository;
  @Autowired private ObjectMapper objectMapper;

  private String schema;
  private UUID ownerId;
  private UUID approverId;
  private TrustBooksFixture.Tenant books;

  private UUID alpha;
  private UUID beta;
  private UUID gamma;

  /** R142 000 on Alpha of which R100 000 is placed; R7 500 on Beta. */
  private Client two;

  private UUID twoAlphaDeposit;
  private UUID twoPlacement;
  private UUID twoBetaDeposit;
  private UUID twoBetaPayment;

  /** Invested from Alpha and from Beta. */
  private Client invested;

  /** Emptied from Alpha in March; R2 000 on Beta throughout. */
  private Client emptied;

  /** Nothing left anywhere: Alpha in January, then Beta in February. */
  private Client lastOnBeta;

  /** Nothing left anywhere: Beta in January, then Alpha in February. */
  private Client lastOnAlpha;

  /** An old Gamma history (closed since) and R3 000 on Beta. */
  private Client closedHistory;

  /** A deposit on Alpha and its reversal, nothing else. */
  private Client reversedOnly;

  /** Taken on with a section 86(4) investment placed from Alpha, nothing else. */
  private Client takenOn;

  @BeforeAll
  void setup() throws Exception {
    schema =
        provisioningService
            .provisionTenant(ORG_ID, "Multi Account Attorneys", "legal-za")
            .schemaName();
    ownerId =
        UUID.fromString(
            TestMemberHelper.syncMember(
                mockMvc, ORG_ID, OWNER, "multi_owner@test.com", "Multi Owner", "owner"));
    approverId =
        UUID.fromString(
            TestMemberHelper.syncMember(
                mockMvc, ORG_ID, APPROVER, "multi_approver@test.com", "Multi Approver", "admin"));
    setModules(schema, List.of("disbursements", "trust_accounting"));
    books = fixture.tenant(schema, ORG_ID, ownerId);

    alpha = account(ALPHA_NAME, ALPHA_NUMBER, true, date("2025-12-01"));
    beta = account("Beta Trust", BETA_NUMBER, false, date("2025-12-02"));
    gamma = account("Gamma Trust", GAMMA_NUMBER, false, date("2025-12-03"));

    two = books.newClient("two accounts");
    // Beta's movements are dated before Alpha's: the order is by account, then date
    twoBetaDeposit = books.deposit(beta, two, "8000.00", date("2026-02-20"));
    twoBetaPayment = payOut(beta, two, "500.00", date("2026-02-25"));
    twoAlphaDeposit = books.deposit(alpha, two, "142000.00", date("2026-03-01"));
    twoPlacement = place(alpha, two, "100000.00", date("2026-03-05")).fundingRow();

    invested = books.newClient("invested twice");
    books.deposit(alpha, invested, "10000.00", date("2026-03-01"));
    books.deposit(beta, invested, "20000.00", date("2026-03-01"));
    var fromAlpha = place(alpha, invested, "4000.00", date("2026-03-02"));
    var fromBeta = place(beta, invested, "5000.00", date("2026-03-02"));
    // Beta's interest is dated before Alpha's
    interest(fromAlpha, date("2026-03-20"), "100.00", "95.00");
    interest(fromBeta, date("2026-03-10"), "200.00", "190.00");

    emptied = books.newClient("emptied");
    books.deposit(alpha, emptied, "1000.00", date("2026-02-10"));
    books.deposit(beta, emptied, "2000.00", date("2026-02-11"));
    payOut(alpha, emptied, "1000.00", date("2026-03-10"));

    lastOnBeta = books.newClient("last on Beta");
    inAndOut(alpha, lastOnBeta, "100.00", "2026-01-10", "2026-01-20");
    inAndOut(beta, lastOnBeta, "100.00", "2026-02-10", "2026-02-20");
    lastOnAlpha = books.newClient("last on Alpha");
    inAndOut(beta, lastOnAlpha, "100.00", "2026-01-10", "2026-01-20");
    inAndOut(alpha, lastOnAlpha, "100.00", "2026-02-10", "2026-02-20");

    closedHistory = books.newClient("closed history");
    inAndOut(gamma, closedHistory, "600.00", "2026-01-15", "2026-01-25");
    books.as(ownerId, () -> trustAccountService.closeTrustAccount(gamma));
    books.deposit(beta, closedHistory, "3000.00", date("2026-02-15"));

    reversedOnly = books.newClient("reversed only");
    UUID deposit = books.deposit(alpha, reversedOnly, "400.00", date("2026-03-01"));
    var reversal = books.reverse(alpha, deposit, Expected.none());
    books.approve(alpha, reversal.id(), approverId, Expected.cashbookAndClient("-400.00"));

    takenOn = books.newClient("taken on");
    var batch = books.takeOnBatch(alpha, date("2026-03-10"));
    var investmentAccount = books.freshInvestmentAccount(InvestmentBasis.CLIENT_INSTRUCTION);
    books.takenOnInvestment(
        books.authority(batch, date("2026-03-10")),
        alpha,
        investmentAccount,
        takenOn,
        "200000.00",
        date("2026-03-01"));
  }

  @AfterAll
  void booksBalanceFirmWide() {
    books.assertFirmBalanced();
  }

  // --- 1. Statement of Account, the block ---------------------------------------------------

  @Test
  @SuppressWarnings("unchecked")
  void statementOfAccount_twoAccounts_rowsSumsAndLabelledMovements() {
    var context = soa(two, "2026-02-01", "2026-03-31");
    var trust = (Map<String, Object>) context.get("trust");

    assertThat(trust.get("status")).isEqualTo("available");
    assertThat(trust.get("multi_account")).isEqualTo("yes");
    assertThat(trust.get("account_count")).isEqualTo(2);
    assertThat(trust).doesNotContainKeys("account_name", "lines");
    var accounts = rows(trust, "accounts");
    assertThat(accounts).hasSize(2);
    assertAccount(accounts.get(0), ALPHA, "0", "42000.00", "100000.00", "142000.00");
    assertAccount(accounts.get(1), BETA, "0", "7500.00", "0", "7500.00");
    assertThat(amount(trust, "total_held")).isEqualByComparingTo("149500.00");
    assertThat(amount(trust, "opening_balance")).isEqualByComparingTo("0");
    assertThat(amount(trust, "closing_balance")).isEqualByComparingTo("49500.00");
    assertThat(rows(trust, "deposits"))
        .extracting(row -> row.get("accountLabel"), row -> cents(row, "amount"))
        .containsExactly(tuple(ALPHA, cents("142000.00")), tuple(BETA, cents("8000.00")));
    assertThat(rows(trust, "payments"))
        .extracting(row -> row.get("accountLabel"), row -> cents(row, "amount"))
        .containsExactly(tuple(ALPHA, cents("100000.00")), tuple(BETA, cents("500.00")));
    assertThat(rows(trust, "deposits").getFirst().keySet()).last().isEqualTo("accountLabel");
    // the general money held, as the summary always prints it (R-C, 648F)
    var summary = (Map<String, Object>) context.get("summary");
    assertThat(amount(summary, "trust_balance_held")).isEqualByComparingTo("49500.00");
    assertThat(List.copyOf(trust.keySet()))
        .containsExactly(
            "opening_balance",
            "deposits",
            "payments",
            "closing_balance",
            "status",
            "multi_account",
            "account_count",
            "accounts",
            "total_held",
            "invested");
  }

  @Test
  void statementOfAccount_stored_keepsTheGeneralMoneyOfEveryAccount() {
    var response =
        inTenant(
            TRUST_READER,
            () ->
                statementService.generate(
                    two.matter(),
                    new GenerateStatementRequest(
                        date("2026-02-01"), date("2026-03-31"), null, false, false),
                    ownerId));

    assertThat(response.summary().trustBalanceHeld()).isEqualByComparingTo("49500.00");
  }

  // --- 2. Client Trust Statement, the block -------------------------------------------------

  @Test
  void clientTrustStatement_twoAccounts_linesPerAccountAndSums() {
    var trust = cts(two);

    assertThat(trust.get("status")).isEqualTo("available");
    assertThat(trust.get("account_name")).isEqualTo("2 trust accounts");
    assertThat(trust.get("multi_account")).isEqualTo("yes");
    assertThat(trust.get("account_count")).isEqualTo(2);
    var accounts = rows(trust, "accounts");
    assertThat(accounts).hasSize(2);
    assertAccount(accounts.get(0), ALPHA, "0", "42000.00", "100000.00", "142000.00");
    assertAccount(accounts.get(1), BETA, "0", "7500.00", "0", "7500.00");
    assertThat(amount(trust, "total_held")).isEqualByComparingTo("149500.00");
    assertThat(amount(trust, "opening_balance")).isEqualByComparingTo("0");
    assertThat(amount(trust, "closing_balance")).isEqualByComparingTo("49500.00");
    assertThat(trust.get("statement_date")).isEqualTo(books.today());
    assertThat(rows(trust, "lines"))
        .as("by account, then date; the running balance starts again on each account")
        .extracting(
            row -> row.get("accountLabel"),
            row -> row.get("transactionDate"),
            row -> cents(row, "runningBalance"))
        .containsExactly(
            tuple(ALPHA, date("2026-03-01"), cents("142000.00")),
            tuple(ALPHA, date("2026-03-05"), cents("42000.00")),
            tuple(BETA, date("2026-02-20"), cents("8000.00")),
            tuple(BETA, date("2026-02-25"), cents("7500.00")));
    assertThat(rows(trust, "lines").getFirst().keySet()).last().isEqualTo("accountLabel");
    assertThat(List.copyOf(trust.keySet()))
        .containsExactly(
            "status",
            "account_name",
            "statement_date",
            "opening_balance",
            "closing_balance",
            "lines",
            "multi_account",
            "account_count",
            "accounts",
            "total_held",
            "invested");
  }

  // --- 3. HB-9: the totals are the rows, the rows are the ledger ------------------------------

  @Test
  void everyRowEqualsItsAccountsLedger_andTheTotalsAreTheRows() {
    for (var client : List.of(two, invested, emptied, closedHistory)) {
      assertParity(cts(client), client, HISTORY_START, books.today());
    }
    assertParity(soaTrust(two, "2026-02-01", "2026-03-31"), two, date("2026-02-01"), MARCH_31);
    // a period that opens with money on both accounts
    assertParity(soaTrust(two, "2026-03-03", "2026-03-31"), two, date("2026-03-03"), MARCH_31);
    assertParity(
        soaTrust(invested, "2026-03-05", "2026-03-31"), invested, date("2026-03-05"), MARCH_31);
  }

  private static final LocalDate MARCH_31 = LocalDate.of(2026, 3, 31);

  private void assertParity(
      Map<String, Object> trust, Client client, LocalDate start, LocalDate end) {
    var read =
        inTenant(TRUST_READER, () -> balances.read(client.id(), end, start)).stream()
            .filter(AccountActivity::included)
            .map(AccountActivity::balance)
            .toList();
    var accounts = rows(trust, "accounts");
    assertThat(accounts).as("%s", client.name()).hasSameSizeAs(read).hasSizeGreaterThan(1);
    for (int i = 0; i < read.size(); i++) {
      var account = accounts.get(i);
      var row = read.get(i);
      var statement =
          inTenant(
              TRUST_READER,
              () ->
                  clientLedgerService.getClientLedgerStatement(
                      client.id(), row.trustAccountId(), start, end));
      var investedThere =
          inTenant(
              TRUST_READER,
              () ->
                  clientLedgerService.getClientInvestedStatement(
                      client.id(), row.trustAccountId(), start, end));
      assertThat(amount(account, "opening_balance"))
          .isEqualByComparingTo(statement.openingBalance());
      assertThat(amount(account, "closing_balance"))
          .isEqualByComparingTo(statement.closingBalance())
          .isEqualByComparingTo(row.generalBalance());
      assertThat(amount(account, "invested_balance"))
          .isEqualByComparingTo(investedThere.closingBalance())
          .isEqualByComparingTo(row.investedBalance());
      assertThat(amount(account, "total_held"))
          .isEqualByComparingTo(
              amount(account, "closing_balance").add(amount(account, "invested_balance")))
          .isEqualByComparingTo(row.totalHeld());
      if (trust.containsKey("deposits")) {
        assertThat(
                amount(account, "opening_balance")
                    .add(movements(trust, "deposits", account))
                    .subtract(movements(trust, "payments", account)))
            .as("opening + deposits - payments on %s", account.get("account_label"))
            .isEqualByComparingTo(amount(account, "closing_balance"));
      }
      if (trust.containsKey("lines")) {
        var lines =
            rows(trust, "lines").stream()
                .filter(line -> account.get("account_label").equals(line.get("accountLabel")))
                .toList();
        assertThat(lines)
            .as("lines of %s", account.get("account_label"))
            .hasSameSizeAs(statement.transactions());
        if (!lines.isEmpty()) {
          assertThat(amount(lines.getLast(), "runningBalance"))
              .as("last running balance of %s", account.get("account_label"))
              .isEqualByComparingTo(amount(account, "closing_balance"));
        }
      }
    }
    for (var key : List.of("opening_balance", "closing_balance", "total_held")) {
      assertThat(amount(trust, key)).as(key).isEqualByComparingTo(sum(accounts, key));
    }
    if (trust.containsKey("invested")) {
      assertThat(amount(investedBlock(trust), "closing_balance"))
          .isEqualByComparingTo(sum(accounts, "invested_balance"));
      assertThat(amount(investedBlock(trust), "total_held"))
          .isEqualByComparingTo(amount(trust, "total_held"));
    }
  }

  // --- 4. both documents over HTTP ------------------------------------------------------------

  private static final String ACCOUNTS_HEADER =
      "<table class=\"wrap-table\"><thead><tr><th class=\"wrap\">Account</th>"
          + "<th class=\"num\">Opening general balance</th><th class=\"num\">General balance</th>"
          + "<th class=\"num\">Invested (section 86(4))</th>"
          + "<th class=\"num\">Total held in trust</th></tr>";

  private static final String MOVEMENTS_HEADER =
      "<table class=\"wrap-table\"><thead><tr><th class=\"wrap\">Account</th>"
          + "<th class=\"date\">Date</th><th>Type</th><th>Reference</th><th>Description</th>"
          + "<th class=\"num\">Amount</th>";

  @Test
  void statementOfAccount_html() throws Exception {
    String html = soaHtml(two, "2026-02-01", "2026-03-31");

    assertPrintsTwoAccounts(html);
    assertThat(html)
        .contains("<strong>Total held in trust, all accounts: </strong>" + currency("149500.00"))
        .contains("<h3>Trust Activity</h3><p><strong>Deposits</strong></p>")
        .contains(MOVEMENTS_HEADER + "</tr>")
        .contains("<tr><td>" + escaped(ALPHA) + "</td><td>1 March 2026</td><td>Deposit</td>")
        .contains("<tr><td>" + escaped(BETA) + "</td><td>20 February 2026</td><td>Deposit</td>")
        .contains("<tr><td>" + escaped(BETA) + "</td><td>25 February 2026</td><td>Payment</td>")
        .contains("<p><strong>Section 86(4) investment</strong></p>")
        .contains(GENERAL_PART + currency("49500.00"))
        // the accounts table prints them per account
        .doesNotContain("<strong>Closing balance: </strong>");
  }

  // --- 4a. D-166 (follow-up 4): the summary names the general part of the total -----------------

  /**
   * The summary line of the general money when the total of several accounts prints (v18; worded by
   * RG-d in v20, RG-2 §3 label 2).
   */
  private static final String GENERAL_PART =
      "<strong>Of the total held in trust, held in the trust banking accounts (not invested):"
          + " </strong>";

  @Test
  void statementOfAccount_severalAccountsWithInvestedMoney_summaryNamesTheGeneralPartOfTheTotal()
      throws Exception {
    String html = soaHtml(two, "2026-02-01", "2026-03-31");

    assertThat(html)
        .containsOnlyOnce("<strong>Total held in trust, all accounts: </strong>")
        .contains("<strong>Total held in trust, all accounts: </strong>" + currency("149500.00"))
        .containsOnlyOnce(GENERAL_PART)
        .contains(GENERAL_PART + currency("49500.00"))
        .doesNotContain("Trust balance held");
  }

  @Test
  void statementOfAccount_severalAccountsGeneralMoneyOnly_summaryNamesTheGeneralPartOfTheTotal()
      throws Exception {
    String html = soaHtml(emptied, "2026-02-01", "2026-03-31");

    assertThat(html)
        .contains(
            accountRow(ALPHA, "0", "0", "0", "0")
                + accountRow(BETA, "0", "2000.00", "0", "2000.00"))
        .contains("<strong>Total held in trust, all accounts: </strong>" + currency("2000.00"))
        .containsOnlyOnce(GENERAL_PART)
        .contains(GENERAL_PART + currency("2000.00"))
        .doesNotContain("Trust balance held");
  }

  /**
   * RG-c (v19): one account with money invested prints general, invested and total lines in place
   * of "Trust balance held: R0,00"; still no total of all accounts and no D-166 label.
   */
  @Test
  void statementOfAccount_oneAccountWithInvestedMoney_printsGeneralInvestedAndTotal()
      throws Exception {
    String html = soaHtml(takenOn, "2026-03-01", "2026-03-31");

    assertThat(html)
        .doesNotContain("Total held in trust, all accounts")
        .contains(
            "<p><strong>Held in the trust banking account (not invested): </strong>"
                + currency("0")
                + "</p><p><strong>Invested on your instruction (section 86(4)): </strong>"
                + currency("200000.00")
                + "</p><p><strong>Total held in trust: </strong>"
                + currency("200000.00")
                + "</p>")
        .doesNotContain("Trust balance held")
        .doesNotContain("Of the total held in trust");
  }

  @Test
  void clientTrustStatement_html() throws Exception {
    String html = ctsHtml(two);

    assertPrintsTwoAccounts(html);
    assertThat(html)
        .contains("The following is a statement of all trust account transactions held on behalf")
        // RG-d (RG-2 §3 label 3): two or more accounts — not "Section 86(2) trust account"
        .contains("<p><strong>Trust accounts:</strong> 2, listed below</p>")
        .doesNotContain("<strong>Trust Account:</strong>")
        .doesNotContain("Section 86(2) trust account")
        .contains("<strong>Total held in trust, all accounts:</strong> " + currency("149500.00"))
        .contains(MOVEMENTS_HEADER + "<th class=\"num\">Balance</th></tr>")
        .contains("<tr><td>" + escaped(ALPHA) + "</td><td>1 March 2026</td><td>Deposit</td>")
        .contains("<tr><td>" + escaped(BETA) + "</td><td>25 February 2026</td><td>Payment</td>")
        .contains("<h3>Section 86(4) investment</h3>")
        .contains(
            "<h3>Current Balance</h3><p>The current balance held in trust on your behalf is "
                + currency("149500.00")
                + ".</p>")
        .doesNotContain("In the firm&#39;s trust account:")
        .doesNotContain("trust accounts</p>")
        .doesNotContain("No trust account transactions have been recorded");
  }

  private static void assertPrintsTwoAccounts(String html) {
    assertThat(html)
        .containsOnlyOnce("<h3>Trust accounts</h3>")
        .contains(ACCOUNTS_HEADER)
        .contains(
            accountRow(ALPHA, "0", "42000.00", "100000.00", "142000.00")
                + accountRow(BETA, "0", "7500.00", "0", "7500.00"))
        .contains(
            "<td>Alpha &amp; Co&#39;s &lt;Trust&gt; &middot; &bull;&bull;&bull;&bull;1111</td>")
        .doesNotContain(ALPHA_NAME)
        .doesNotContain("multi_account")
        .doesNotContain("Trust details are not available")
        // HB-10: the last four digits only
        .doesNotContain(ALPHA_NUMBER)
        .doesNotContain(BETA_NUMBER)
        .doesNotContain("INV_PLACE")
        .doesNotContain("First National Bank");
  }

  private static String accountRow(
      String label, String opening, String general, String invested, String held) {
    return "<tr><td>"
        + escaped(label)
        + "</td>"
        + Stream.of(opening, general, invested, held)
            .map(value -> "<td class=\"num\">" + currency(value) + "</td>")
            .reduce("", String::concat)
        + "</tr>";
  }

  // --- 5. invested from both accounts ---------------------------------------------------------

  @Test
  void investedFromBothAccounts_oneBlockOfSums_interestByAccount() throws Exception {
    for (var trust : List.of(soaTrust(invested, "2026-03-01", "2026-03-31"), cts(invested))) {
      var accounts = rows(trust, "accounts");
      assertAccount(accounts.get(0), ALPHA, "0", "6000.00", "4095.00", "10095.00");
      assertAccount(accounts.get(1), BETA, "0", "15000.00", "5190.00", "20190.00");
      var block = investedBlock(trust);
      assertThat(amount(block, "opening_balance")).isEqualByComparingTo("0");
      assertThat(amount(block, "capital_placed")).isEqualByComparingTo("9000.00");
      assertThat(amount(block, "interest_gross")).isEqualByComparingTo("300.00");
      assertThat(amount(block, "interest_fund_share")).isEqualByComparingTo("15.00");
      assertThat(amount(block, "interest_net")).isEqualByComparingTo("285.00");
      assertThat(amount(block, "returned_to_trust")).isEqualByComparingTo("0");
      assertThat(amount(block, "closing_balance")).isEqualByComparingTo("9285.00");
      assertThat(amount(block, "total_held")).isEqualByComparingTo("30285.00");
      assertThat(rows(block, "interest_entries"))
          .extracting(
              row -> row.get("accountLabel"),
              row -> row.get("entryDate"),
              row -> cents(row, "netAmount"))
          .containsExactly(
              tuple(ALPHA, date("2026-03-20"), cents("95.00")),
              tuple(BETA, date("2026-03-10"), cents("190.00")));
    }
    for (var html : List.of(soaHtml(invested, "2026-03-01", "2026-03-31"), ctsHtml(invested))) {
      assertThat(html)
          .contains(
              "<table class=\"wrap-table\"><thead><tr><th class=\"wrap\">Account</th>"
                  + "<th class=\"date\">Date</th><th class=\"num\">Gross interest</th>"
                  + "<th class=\"num\">Fund share of section 86(4) interest (5%)</th>"
                  + "<th class=\"num\">Net interest</th></tr>")
          .contains("<tr><td>" + escaped(BETA) + "</td><td>10 March 2026</td>");
    }
  }

  // --- 6. the period rule ---------------------------------------------------------------------

  @Test
  void accountEmptiedBeforeThePeriod_isNotOnTheStatementOfAccount_butOnTheTrustStatement() {
    var april = soaTrust(emptied, "2026-04-01", "2026-04-30");
    assertSingle(april);
    assertThat(amount(april, "closing_balance")).isEqualByComparingTo("2000.00");

    assertThat(labels(cts(emptied))).containsExactly(ALPHA, BETA);
  }

  @Test
  void accountEmptiedInThePeriod_isIncludedWithAZeroClosing() {
    var march = soaTrust(emptied, "2026-03-01", "2026-03-31");

    assertAccount(rows(march, "accounts").get(0), ALPHA, "1000.00", "0", "0", "0");
    // Beta only holds money: a row, no movements
    assertAccount(rows(march, "accounts").get(1), BETA, "2000.00", "2000.00", "0", "2000.00");
    assertThat(rows(march, "deposits")).isEmpty();
    assertThat(rows(march, "payments"))
        .extracting(row -> row.get("accountLabel"))
        .containsExactly(ALPHA);
    assertThat(labels(soaTrust(emptied, "2026-02-01", "2026-02-28"))).containsExactly(ALPHA, BETA);
    assertThat(march).doesNotContainKey("invested");
  }

  /** Both accounts hold through a period with no movement: rows, and empty tables. */
  @Test
  void accountsHoldingThroughAnIdlePeriod_areIncluded() {
    var may = soaTrust(two, "2026-05-01", "2026-05-31");

    assertAccount(
        rows(may, "accounts").get(0), ALPHA, "42000.00", "42000.00", "100000.00", "142000.00");
    assertAccount(rows(may, "accounts").get(1), BETA, "7500.00", "7500.00", "0", "7500.00");
    assertThat(rows(may, "deposits")).isEmpty();
    assertThat(rows(may, "payments")).isEmpty();
  }

  // --- 7. nothing qualifies -------------------------------------------------------------------

  @Test
  void nothingHeldAndNoEntryInThePeriod_theAccountUsedLast_neverThePrimary() {
    // the period ends after the last entry: Beta, then Alpha
    var onBeta = soaTrust(lastOnBeta, "2026-04-01", "2026-04-30");
    assertSingle(onBeta);
    assertThat(amount(onBeta, "closing_balance")).isEqualByComparingTo("0");
    assertThat(rows(onBeta, "deposits")).isEmpty();
    assertThat(pickedAccounts(lastOnBeta, "2026-04-01", "2026-04-30")).containsExactly(beta);
    assertThat(pickedAccounts(lastOnAlpha, "2026-04-01", "2026-04-30")).containsExactly(alpha);
    // as at 2026-02-05 the later entries do not exist yet
    assertThat(pickedAccounts(lastOnBeta, "2026-02-01", "2026-02-05")).containsExactly(alpha);
    assertThat(pickedAccounts(lastOnAlpha, "2026-02-01", "2026-02-05")).containsExactly(beta);
  }

  @Test
  void periodBeforeTheFirstUse_noDates_oneAccount() {
    var trust = soaTrust(lastOnBeta, "2025-12-01", "2025-12-31");

    assertSingle(trust);
    assertThat(amount(trust, "opening_balance")).isEqualByComparingTo("0");
    assertThat(amount(trust, "closing_balance")).isEqualByComparingTo("0");
    // a tie: the greatest id, as text
    assertThat(pickedAccounts(lastOnBeta, "2025-12-01", "2025-12-31"))
        .containsExactly(alpha.toString().compareTo(beta.toString()) > 0 ? alpha : beta);
  }

  // --- 8. R-7: an old closed account ----------------------------------------------------------

  @Test
  void closedAccountWithAHistory_isOnTheTrustStatement_andOnTheOldPeriodsStatementOnly() {
    var trust = cts(closedHistory);

    assertThat(trust.get("account_name")).isEqualTo("2 trust accounts");
    assertAccount(rows(trust, "accounts").get(0), BETA, "0", "3000.00", "0", "3000.00");
    assertAccount(rows(trust, "accounts").get(1), GAMMA, "0", "0", "0", "0");
    assertThat(rows(trust, "lines"))
        .extracting(row -> row.get("accountLabel"))
        .containsExactly(BETA, GAMMA, GAMMA);

    var april = soaTrust(closedHistory, "2026-04-01", "2026-04-30");
    assertSingle(april);
    assertThat(amount(april, "closing_balance")).isEqualByComparingTo("3000.00");
    var january = soaTrust(closedHistory, "2026-01-01", "2026-01-31");
    assertSingle(january);
    assertThat(amount(january, "closing_balance")).isEqualByComparingTo("0");
    assertThat(rows(january, "deposits")).hasSize(1);
    assertThat(rows(january, "payments")).hasSize(1);
  }

  // --- 9. A-11: what the old candidate query missed -------------------------------------------

  @Test
  void aDepositAndItsReversalAlone_areEntries() {
    var trust = cts(reversedOnly);

    assertThat(trust.get("status")).isEqualTo("available");
    assertThat(trust.get("account_name")).isEqualTo(ALPHA_NAME);
    assertThat(rows(trust, "lines"))
        .extracting(row -> row.get("transactionType"))
        .containsExactly("DEPOSIT", "REVERSAL");
    assertThat(amount(trust, "closing_balance")).isEqualByComparingTo("0");
  }

  @Test
  void aTakenOnInvestmentAlone_includesTheAccountItWasPlacedFrom() {
    var trust = cts(takenOn);

    assertThat(trust.get("status")).isEqualTo("available");
    assertThat(trust.get("account_name")).isEqualTo(ALPHA_NAME);
    assertThat(rows(trust, "lines")).isEmpty();
    assertThat(amount(trust, "closing_balance")).isEqualByComparingTo("0");
    assertThat(amount(investedBlock(trust), "closing_balance")).isEqualByComparingTo("200000.00");
    assertThat(amount(investedBlock(trust), "total_held")).isEqualByComparingTo("200000.00");
  }

  // --- 10. R-6: a firm's own copy of the v16 body ----------------------------------------------

  @Test
  void aV16Body_printsTheSumsAndEveryLine_withoutTheTable() throws Exception {
    var soaContext = soa(two, "2026-02-01", "2026-03-31");
    String soa =
        tiptapRenderer.render(
            v16("statement-of-account"),
            soaContext,
            Map.of(),
            "",
            StatementOfAccountContextBuilder.formatHints());
    assertThat(soa)
        .contains("<strong>Opening balance: </strong>" + currency("0"))
        .contains("<strong>Closing balance: </strong>" + currency("49500.00"))
        .contains("<strong>Trust balance held: </strong>" + currency("49500.00"))
        .contains(
            "<strong>Invested on your instruction (section 86(4)): </strong>"
                + currency("100000.00"));
    assertOldLayout(soa);
    var soaMovements = tables(soa, "Date", "Type", "Reference", "Description", "Amount");
    assertThat(soaMovements).hasSize(2);
    assertThat(soaMovements.get(0))
        .containsExactly(
            List.of("1 March 2026", "Deposit", alphaIn(), "Deposit", "R142 000,00"),
            List.of("20 February 2026", "Deposit", betaIn(), "Deposit", "R8 000,00"));
    assertThat(soaMovements.get(1))
        .containsExactly(
            List.of("5 March 2026", PLACED, placement(), placementText(), "R100 000,00"),
            List.of("25 February 2026", "Payment", betaOut(), "Payment", "R500,00"));

    var ctsContext =
        inTenant(TRUST_READER, () -> customerContextBuilder.buildContext(two.id(), ownerId));
    var ctsTemplate =
        new DocumentTemplate(
            TemplateEntityType.CUSTOMER,
            "Our trust statement",
            "our-trust-statement",
            TemplateCategory.REPORT,
            v16("client-trust-statement"));
    // the product's own path, with the registry's format hints
    String cts =
        inTenant(
            TRUST_READER,
            () ->
                pdfRenderingService
                    .renderPdf(ctsTemplate, two.id(), ctsContext, List.of(), Map.of())
                    .htmlPreview());
    assertThat(cts)
        .contains("<strong>Account:</strong> 2 trust accounts")
        .contains("<strong>Closing balance:</strong> " + currency("49500.00"))
        .contains("<strong>Held in trust:</strong> " + currency("149500.00"));
    assertOldLayout(cts);
    assertThat(tables(cts, "Date", "Type", "Reference", "Description", "Amount", "Balance"))
        .containsExactly(
            List.of(
                List.of(
                    "1 March 2026", "Deposit", alphaIn(), "Deposit", "R142 000,00", "R142 000,00"),
                List.of(
                    "5 March 2026",
                    PLACED,
                    placement(),
                    placementText(),
                    "R100 000,00",
                    "R42 000,00"),
                List.of(
                    "20 February 2026", "Deposit", betaIn(), "Deposit", "R8 000,00", "R8 000,00"),
                List.of(
                    "25 February 2026", "Payment", betaOut(), "Payment", "R500,00", "R7 500,00")));
  }

  private static final String PLACED = "Placed in section 86(4) investment";

  /** The four postings of {@link #two}, as the fixture made them (id, then its own row). */
  private String alphaIn() {
    return posting(twoAlphaDeposit).getReference();
  }

  private String betaIn() {
    return posting(twoBetaDeposit).getReference();
  }

  private String betaOut() {
    return posting(twoBetaPayment).getReference();
  }

  private String placement() {
    return posting(twoPlacement).getReference();
  }

  private String placementText() {
    return posting(twoPlacement).getDescription();
  }

  private TrustTransaction posting(UUID id) {
    return inTenant(TRUST_READER, () -> trustTransactionRepository.findById(id).orElseThrow());
  }

  /** The rows of every table with exactly these headers, cell by cell. */
  private static List<List<List<String>>> tables(String html, String... headers) {
    return Jsoup.parse(html).select("table").stream()
        .filter(table -> table.select("th").eachText().equals(List.of(headers)))
        .map(
            table ->
                table.select("tbody tr").stream()
                    .map(
                        row ->
                            row.select("td").stream()
                                .map(cell -> cell.text().replace('\u00a0', ' '))
                                .toList())
                    .toList())
        .toList();
  }

  private static void assertOldLayout(String html) {
    assertThat(html)
        .doesNotContain("<h3>Trust accounts</h3>")
        .doesNotContain(">Account</th>")
        .doesNotContain("<table class")
        .doesNotContain(ALPHA_NUMBER)
        .doesNotContain(BETA_NUMBER);
  }

  // --- 11. who may see it -----------------------------------------------------------------------

  @Test
  @SuppressWarnings("unchecked")
  void withheld_noNewKeyAndNoLabel() throws Exception {
    var noViewTrust =
        (Map<String, Object>)
            inTenant(
                    NO_VIEW_TRUST,
                    () ->
                        statementContextBuilder.build(
                            two.matter(), date("2026-02-01"), date("2026-03-31")))
                .get("trust");
    assertThat(noViewTrust.get("status")).isEqualTo("withheld");
    assertThat(noViewTrust).doesNotContainKeys(NEW_KEYS.toArray(String[]::new));
    assertThat(inTenant(NO_VIEW_TRUST, () -> clientTrustStatementContext.buildFor(two.id())))
        .isEmpty();

    setModules(schema, List.of("disbursements"));
    try {
      for (var html : List.of(soaHtml(two, "2026-02-01", "2026-03-31"), ctsHtml(two))) {
        assertThat(html)
            .contains("Trust details are not available.")
            .doesNotContain("Alpha &amp; Co")
            .doesNotContain("Beta Trust")
            .doesNotContain("Trust accounts");
      }
    } finally {
      setModules(schema, List.of("disbursements", "trust_accounting"));
    }
  }

  @Test
  void generatedDocument_isMarkedAsTrustData() throws Exception {
    String generated =
        mockMvc
            .perform(
                post("/api/templates/" + ctsTemplate() + "/generate")
                    .with(TestJwtFactory.ownerJwt(ORG_ID, OWNER))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        """
                        {"entityId":"%s","saveToDocuments":true,"acknowledgeWarnings":true}"""
                            .formatted(two.id())))
            .andExpect(status().isCreated())
            .andReturn()
            .getResponse()
            .getContentAsString();
    String list =
        mockMvc
            .perform(
                get("/api/generated-documents")
                    .param("entityType", "CUSTOMER")
                    .param("entityId", two.id().toString())
                    .with(TestJwtFactory.ownerJwt(ORG_ID, OWNER)))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();
    List<Boolean> flags =
        JsonPath.read(
            list,
            "$..[?(@.id == '%s')].containsTrustData"
                .formatted(JsonPath.<String>read(generated, "$.id")));
    assertThat(flags).containsExactly(true);
  }

  /** HB-11: another tenant sees neither the client nor its matter. */
  @Test
  void anotherTenant_seesNothing() throws Exception {
    String otherOrg = "org_681b_multi_account_other";
    String otherOwner = "user_681b_other_owner";
    var other = provisioningService.provisionTenant(otherOrg, "Other Attorneys", "legal-za");
    UUID otherOwnerId =
        UUID.fromString(
            TestMemberHelper.syncMember(
                mockMvc, otherOrg, otherOwner, "multi_other@test.com", "Other Owner", "owner"));
    setModules(other.schemaName(), List.of("disbursements", "trust_accounting"));

    var block =
        ScopedValue.where(RequestScopes.TENANT_ID, other.schemaName())
            .where(RequestScopes.ORG_ID, otherOrg)
            .where(RequestScopes.MEMBER_ID, otherOwnerId)
            .where(RequestScopes.ORG_ROLE, "owner")
            .where(RequestScopes.CAPABILITIES, TRUST_READER)
            .call(
                () ->
                    transactionTemplate.execute(
                        tx -> clientTrustStatementContext.buildFor(two.id())));
    assertThat(block).contains(Map.of("status", "none"));
    mockMvc
        .perform(
            post("/api/matters/" + two.matter() + "/statements")
                .with(TestJwtFactory.ownerJwt(otherOrg, otherOwner))
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {"periodStart": "2026-02-01", "periodEnd": "2026-03-31", "templateId": null}
                    """))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.status").value(404))
        .andExpect(jsonPath("$.title").value("Matter not found"))
        .andExpect(jsonPath("$.detail").value("No matter found with id " + two.matter()));
  }

  // --- fixture --------------------------------------------------------------------------------

  private UUID account(String name, String number, boolean primary, LocalDate opened) {
    var id = new UUID[1];
    books.as(
        ownerId,
        () ->
            id[0] =
                trustAccountService
                    .createTrustAccount(
                        new CreateTrustAccountRequest(
                            name,
                            "First National Bank",
                            "250655",
                            number,
                            "GENERAL",
                            primary,
                            false,
                            null,
                            opened,
                            "681B"))
                    .id());
    return id[0];
  }

  private UUID payOut(UUID account, Client client, String amount, LocalDate date) {
    UUID payment = books.requestPayment(account, client, amount, date);
    books.approve(account, payment, approverId, Expected.cashbookAndClient("-" + amount));
    return payment;
  }

  private void inAndOut(UUID account, Client client, String amount, String in, String out) {
    books.deposit(account, client, amount, date(in));
    payOut(account, client, amount, date(out));
  }

  private record Placed(UUID investmentAccount, UUID investment, UUID fundingRow) {}

  private Placed place(UUID funding, Client client, String principal, LocalDate date) {
    UUID investmentAccount = books.freshInvestmentAccount(InvestmentBasis.CLIENT_INSTRUCTION);
    var placed = books.requestPlacement(funding, investmentAccount, client, principal, date);
    books.approvePlacement(
        funding,
        Expected.cashbookAndClient("-" + principal),
        investmentAccount,
        Expected.cashbookAndInvestment(principal),
        placed.depositTransactionId(),
        approverId);
    return new Placed(investmentAccount, placed.id(), placed.depositTransactionId());
  }

  private void interest(Placed placed, LocalDate date, String gross, String net) {
    books.recordInterest(
        placed.investmentAccount(),
        Expected.cashbookAndInvestment(net),
        placed.investment(),
        new RecordInvestmentInterestRequest(
            date, new BigDecimal(gross), null, InterestPresentation.NET, null));
  }

  private void setModules(String tenantSchema, List<String> modules) {
    ScopedValue.where(RequestScopes.TENANT_ID, tenantSchema)
        .run(
            () ->
                transactionTemplate.executeWithoutResult(
                    tx -> {
                      var settings = orgSettingsService.getOrCreateForCurrentTenant();
                      settings.setEnabledModules(modules);
                      settings.updateCurrency("ZAR");
                      orgSettingsRepository.save(settings);
                    }));
  }

  // --- the two documents ------------------------------------------------------------------------

  private Map<String, Object> soa(Client client, String start, String end) {
    return inTenant(
        TRUST_READER, () -> statementContextBuilder.build(client.matter(), date(start), date(end)));
  }

  @SuppressWarnings("unchecked")
  private Map<String, Object> soaTrust(Client client, String start, String end) {
    return (Map<String, Object>) soa(client, start, end).get("trust");
  }

  private Map<String, Object> cts(Client client) {
    return inTenant(TRUST_READER, () -> clientTrustStatementContext.buildFor(client.id()))
        .orElseThrow();
  }

  /** The accounts a Statement of Account prints: the rule both builders call. */
  private List<UUID> pickedAccounts(Client client, String start, String end) {
    return inTenant(
        TRUST_READER,
        () ->
            ClientTrustStatementContext.statementAccounts(
                    client.id(), date(start), date(end), balances)
                .stream()
                .map(account -> account.trustAccountId())
                .toList());
  }

  private String soaHtml(Client client, String start, String end) throws Exception {
    var result =
        mockMvc
            .perform(
                post("/api/matters/" + client.matter() + "/statements")
                    .with(TestJwtFactory.ownerJwt(ORG_ID, OWNER))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        """
                        {"periodStart": "%s", "periodEnd": "%s", "templateId": null}
                        """
                            .formatted(start, end)))
            .andExpect(status().isCreated())
            .andReturn();
    return JsonPath.read(
        result.getResponse().getContentAsString(StandardCharsets.UTF_8), "$.htmlPreview");
  }

  private UUID ctsTemplate() {
    return inTenant(
        TRUST_READER,
        () ->
            documentTemplateRepository
                .findPackSeeded("legal-za", "client-trust-statement")
                .getFirst()
                .getId());
  }

  private String ctsHtml(Client client) throws Exception {
    var result =
        mockMvc
            .perform(
                post("/api/templates/" + ctsTemplate() + "/preview")
                    .with(TestJwtFactory.ownerJwt(ORG_ID, OWNER))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"entityId\":\"%s\"}".formatted(client.id())))
            .andExpect(status().isOk())
            .andReturn();
    return JsonPath.read(result.getResponse().getContentAsString(StandardCharsets.UTF_8), "$.html");
  }

  private Map<String, Object> v16(String key) throws Exception {
    try (var in =
        new ClassPathResource("fixtures/template-packs/legal-za-v16/" + key + ".json")
            .getInputStream()) {
      return objectMapper.readValue(in, new TypeReference<Map<String, Object>>() {});
    }
  }

  // --- values -----------------------------------------------------------------------------------

  private static void assertAccount(
      Map<String, Object> row,
      String label,
      String opening,
      String general,
      String invested,
      String held) {
    assertThat(List.copyOf(row.keySet()))
        .containsExactly(
            "account_label",
            "opening_balance",
            "closing_balance",
            "invested_balance",
            "total_held");
    assertThat(row.get("account_label")).isEqualTo(label);
    assertThat(amount(row, "opening_balance")).as("opening").isEqualByComparingTo(opening);
    assertThat(amount(row, "closing_balance")).as("general").isEqualByComparingTo(general);
    assertThat(amount(row, "invested_balance")).as("invested").isEqualByComparingTo(invested);
    assertThat(amount(row, "total_held")).as("held").isEqualByComparingTo(held);
  }

  /** One included account: today's keys, today's rows. */
  private static void assertSingle(Map<String, Object> trust) {
    assertThat(trust.get("status")).isEqualTo("available");
    assertThat(trust).doesNotContainKeys(NEW_KEYS.toArray(String[]::new));
    for (var key : List.of("deposits", "payments")) {
      assertThat(rows(trust, key)).allSatisfy(r -> assertThat(r).doesNotContainKey("accountLabel"));
    }
  }

  private static BigDecimal movements(
      Map<String, Object> trust, String key, Map<String, Object> account) {
    return sum(
        rows(trust, key).stream()
            .filter(row -> account.get("account_label").equals(row.get("accountLabel")))
            .toList(),
        "amount");
  }

  private static BigDecimal sum(List<Map<String, Object>> rows, String key) {
    return rows.stream().map(row -> amount(row, key)).reduce(BigDecimal.ZERO, BigDecimal::add);
  }

  private static List<Object> labels(Map<String, Object> trust) {
    return rows(trust, "accounts").stream().map(row -> row.get("account_label")).toList();
  }

  @SuppressWarnings("unchecked")
  private static List<Map<String, Object>> rows(Map<String, Object> block, String key) {
    assertThat(block).containsKey(key);
    return (List<Map<String, Object>>) block.get(key);
  }

  @SuppressWarnings("unchecked")
  private static Map<String, Object> investedBlock(Map<String, Object> trust) {
    assertThat(trust).containsKey("invested");
    return (Map<String, Object>) trust.get("invested");
  }

  private static BigDecimal amount(Map<String, Object> block, String key) {
    return new BigDecimal(String.valueOf(block.get(key)));
  }

  /** The whole amount, to the cent, comparable with {@code equals}. */
  private static BigDecimal cents(Map<String, Object> row, String key) {
    return cents(String.valueOf(row.get(key)));
  }

  private static BigDecimal cents(String amount) {
    return new BigDecimal(amount).setScale(2, RoundingMode.UNNECESSARY);
  }

  private static LocalDate date(String iso) {
    return LocalDate.parse(iso);
  }

  private static String currency(String amount) {
    return VariableFormatter.format(new BigDecimal(amount), "currency", ZA);
  }

  private static String escaped(String text) {
    return HtmlUtils.htmlEscape(text);
  }

  private <T> T inTenant(Set<String> capabilities, Supplier<T> body) {
    return ScopedValue.where(RequestScopes.TENANT_ID, schema)
        .where(RequestScopes.ORG_ID, ORG_ID)
        .where(RequestScopes.MEMBER_ID, ownerId)
        .where(RequestScopes.ORG_ROLE, "owner")
        .where(RequestScopes.CAPABILITIES, capabilities)
        .call(() -> transactionTemplate.execute(tx -> body.get()));
  }
}
