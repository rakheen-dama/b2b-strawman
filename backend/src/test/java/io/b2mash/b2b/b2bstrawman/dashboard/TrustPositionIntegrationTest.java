package io.b2mash.b2b.b2bstrawman.dashboard;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import io.b2mash.b2b.b2bstrawman.TestcontainersConfiguration;
import io.b2mash.b2b.b2bstrawman.config.KaziTime;
import io.b2mash.b2b.b2bstrawman.multitenancy.RequestScopes;
import io.b2mash.b2b.b2bstrawman.provisioning.TenantProvisioningService;
import io.b2mash.b2b.b2bstrawman.settings.OrgSettingsRepository;
import io.b2mash.b2b.b2bstrawman.settings.OrgSettingsService;
import io.b2mash.b2b.b2bstrawman.testutil.TestEntityHelper;
import io.b2mash.b2b.b2bstrawman.testutil.TestJwtFactory;
import io.b2mash.b2b.b2bstrawman.testutil.TestMemberHelper;
import io.b2mash.b2b.b2bstrawman.testutil.TestTrustFirm;
import io.b2mash.b2b.b2bstrawman.testutil.TestTrustMatterHelper;
import io.b2mash.b2b.b2bstrawman.testutil.TrustBooksFixture;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * {@code GET /api/dashboard/trust-position} (Phase 87, Epic 614A). The composite must equal the
 * three trust reads it composes ({@code /cashbook-balance}, {@code /total-balance} and its creditor
 * breakdown, {@code /pending-approvals}) — {@code difference = cashbook − trust creditors} (EQ-2,
 * 646D) — and be gated exactly like them: {@code VIEW_TRUST} (403) and the {@code trust_accounting}
 * module (403 "Module not enabled"). Note the system {@code member} role holds {@code VIEW_TRUST},
 * so the 403 case uses a custom role without it.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class TrustPositionIntegrationTest {
  private static final String ORG_ID = "org_dash_trust_position";
  private static final String OWNER = "user_dtp_owner";
  private static final String MEMBER = "user_dtp_member";

  /** Custom role holding VIEW_LEGAL only — no VIEW_TRUST. */
  private static final String NO_TRUST = "user_dtp_no_trust";

  /** Module off — every trust read (and the composite) answers 403 "Module not enabled". */
  private static final String NO_MODULE_ORG_ID = "org_dash_trust_position_nomod";

  private static final String NO_MODULE_OWNER = "user_dtp_nomod_owner";

  /** Module on, no trust account configured — the composite answers 404. */
  private static final String NO_ACCOUNT_ORG_ID = "org_dash_trust_position_noacct";

  private static final String NO_ACCOUNT_OWNER = "user_dtp_noacct_owner";

  /** Primary GENERAL account closed, a non-primary one still active (its own tenant). */
  private static final String CLOSED_PRIMARY_ORG_ID = "org_dash_trust_position_closedprim";

  private static final String CLOSED_PRIMARY_OWNER = "user_dtp_closedprim_owner";

  /** 646D: a tenant whose books hold non-client creditors as well as a client (R1, R4). */
  private static final String CREDITORS_ORG_ID = "org_dash_trust_position_creditors";

  private static final String CREDITORS_OWNER = "user_dtp_creditors_owner";
  private static final LocalDate MARCH_END = LocalDate.of(2026, 3, 31);

  @Autowired private MockMvc mockMvc;
  @Autowired private io.b2mash.b2b.b2bstrawman.customer.CustomerRepository customerRepository;
  @Autowired private io.b2mash.b2b.b2bstrawman.project.ProjectRepository projectRepository;
  @Autowired private TenantProvisioningService provisioningService;
  @Autowired private OrgSettingsRepository orgSettingsRepository;
  @Autowired private OrgSettingsService orgSettingsService;
  @Autowired private TransactionTemplate transactionTemplate;
  @Autowired private TrustBooksFixture trustBooksFixture;

  private final LocalDate today = LocalDate.now(KaziTime.ZONE);
  private final LocalDate reconciledTo = today.minusDays(5);

  private String tenantSchema;
  private String primaryAccountId;
  private String secondAccountId;
  private TrustBooksFixture.Tenant creditorBooks;
  private UUID creditorsAccountId;

  @BeforeAll
  void setup() throws Exception {
    String schema =
        provisioningService.provisionTenant(ORG_ID, "Trust Position Org", null).schemaName();
    tenantSchema = schema;
    TestMemberHelper.syncMember(mockMvc, ORG_ID, OWNER, "dtp_owner@test.com", "DTP Owner", "owner");
    TestMemberHelper.syncMember(
        mockMvc, ORG_ID, MEMBER, "dtp_member@test.com", "DTP Member", "member");
    String noTrustId =
        TestMemberHelper.syncMember(
            mockMvc, ORG_ID, NO_TRUST, "dtp_no_trust@test.com", "DTP No Trust", "member");
    enableTrustAccounting(schema);

    var owner = TestJwtFactory.ownerJwt(ORG_ID, OWNER);
    assignRole(owner, noTrustId, createCustomRole(owner, "DTP No Trust Role", "VIEW_LEGAL"));
    primaryAccountId = createTrustAccount(owner, "Trust Primary", "62000000101", true);
    secondAccountId = createTrustAccount(owner, "Trust Secondary", "62000000102", false);
    String clientId =
        TestEntityHelper.createCustomer(mockMvc, owner, "Trust Position Client", "dtp@test.com");

    record(owner, primaryAccountId, "deposit", clientId, "10000.00", "DEP-DTP-1");
    record(owner, primaryAccountId, "payment", clientId, "2000.00", "PAY-DTP-1"); // awaiting
    record(owner, secondAccountId, "deposit", clientId, "500.00", "DEP-DTP-2");

    // 646C: a reconciliation needs its statement, with no line after the period end
    var csv =
        """
        FNB Trust Account Statement - Account 62000000101
        Date,Description,Amount,Balance,Reference
        %s,Deposit received,10000.00,10000.00,DEP-DTP-1
        """
            .formatted(today.minusDays(10).format(DateTimeFormatter.ofPattern("dd/MM/yyyy")));
    var statementResult =
        mockMvc
            .perform(
                multipart("/api/trust-accounts/{accountId}/bank-statements", primaryAccountId)
                    .file(
                        new MockMultipartFile(
                            "file",
                            "dtp-statement.csv",
                            "text/csv",
                            csv.getBytes(StandardCharsets.UTF_8)))
                    .with(owner))
            .andExpect(status().isCreated())
            .andReturn();
    String statementId =
        JsonPath.read(statementResult.getResponse().getContentAsString(), "$.id").toString();

    mockMvc
        .perform(
            post("/api/trust-accounts/" + primaryAccountId + "/reconciliations")
                .with(owner)
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    "{\"periodEnd\": \"%s\", \"bankStatementId\": \"%s\"}"
                        .formatted(reconciledTo, statementId)))
        .andExpect(status().isCreated());

    provisioningService.provisionTenant(NO_MODULE_ORG_ID, "Trust Position No Module Org", null);
    TestMemberHelper.syncMember(
        mockMvc,
        NO_MODULE_ORG_ID,
        NO_MODULE_OWNER,
        "dtp_nomod@test.com",
        "DTP NoMod Owner",
        "owner");

    String noAccountSchema =
        provisioningService
            .provisionTenant(NO_ACCOUNT_ORG_ID, "Trust Position No Account Org", null)
            .schemaName();
    TestMemberHelper.syncMember(
        mockMvc,
        NO_ACCOUNT_ORG_ID,
        NO_ACCOUNT_OWNER,
        "dtp_noacct@test.com",
        "DTP NoAcct Owner",
        "owner");
    enableTrustAccounting(noAccountSchema);

    String closedPrimarySchema =
        provisioningService
            .provisionTenant(CLOSED_PRIMARY_ORG_ID, "Trust Position Closed Primary Org", null)
            .schemaName();
    TestMemberHelper.syncMember(
        mockMvc,
        CLOSED_PRIMARY_ORG_ID,
        CLOSED_PRIMARY_OWNER,
        "dtp_closedprim@test.com",
        "DTP ClosedPrim Owner",
        "owner");
    enableTrustAccounting(closedPrimarySchema);

    // 646D: client ledgers R10 000 (1 March) beside Fund interest R250 and an unidentified
    // deposit R300 (10 April) — EQ-2 balances at R10 550.
    String creditorsSchema =
        provisioningService
            .provisionTenant(CREDITORS_ORG_ID, "Trust Position Creditors Org", null)
            .schemaName();
    UUID creditorsOwnerId =
        UUID.fromString(
            TestMemberHelper.syncMember(
                mockMvc,
                CREDITORS_ORG_ID,
                CREDITORS_OWNER,
                "dtp_creditors@test.com",
                "DTP Creditors Owner",
                "owner"));
    trustBooksFixture.enableTrustModule(creditorsSchema);
    creditorBooks = trustBooksFixture.tenant(creditorsSchema, CREDITORS_ORG_ID, creditorsOwnerId);
    creditorsAccountId = creditorBooks.freshAccount(false); // the tenant's only account
    var client = creditorBooks.newClient("dashboard");
    creditorBooks.deposit(creditorsAccountId, client, "10000.00"); // dated 2026-03-01
    creditorBooks.postNonClientDirect(
        creditorsAccountId, "FUND_INTEREST", "250.00", LocalDate.of(2026, 4, 10));
    creditorBooks.postNonClientDirect(
        creditorsAccountId, "UNIDENTIFIED_DEPOSIT", "300.00", LocalDate.of(2026, 4, 10));
  }

  @AfterAll
  void creditorBooksBalance() {
    creditorBooks.assertFirmBalanced(); // harness rule of use
  }

  @Test
  void primaryAccountPositionEqualsItsParts() throws Exception {
    var owner = TestJwtFactory.ownerJwt(ORG_ID, OWNER);
    String body =
        mockMvc
            .perform(get("/api/dashboard/trust-position").with(owner))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.trustAccountId").value(primaryAccountId))
            .andExpect(jsonPath("$.accountName").value("Trust Primary"))
            .andExpect(jsonPath("$.bankName").value("Test Bank"))
            .andExpect(jsonPath("$.lastReconciliationStatus").value("DRAFT"))
            .andExpect(jsonPath("$.lastReconciliationPeriodEnd").value(reconciledTo.toString()))
            .andExpect(jsonPath("$.daysSinceReconciliation").value(5))
            .andExpect(jsonPath("$.accounts", hasSize(2)))
            .andReturn()
            .getResponse()
            .getContentAsString();

    assertEqualsParts(owner, body, primaryAccountId);
    assertThat(pendingCount(body)).isEqualTo(1);

    // lastReconciliationBalanced matches the reconciliation the list endpoint returns.
    Object listedBalanced =
        JsonPath.read(
            read(owner, "/api/trust-accounts/" + primaryAccountId + "/reconciliations"),
            "$[0].isBalanced");
    assertThat((Object) JsonPath.read(body, "$.lastReconciliationBalanced"))
        .isEqualTo(listedBalanced);

    // accounts: both ids with the right isPrimary flag.
    assertThat(
            JsonPath.<List<Object>>read(
                body, "$.accounts[?(@.id == '%s')].isPrimary".formatted(primaryAccountId)))
        .containsExactly(true);
    assertThat(
            JsonPath.<List<Object>>read(
                body, "$.accounts[?(@.id == '%s')].isPrimary".formatted(secondAccountId)))
        .containsExactly(false);

    // 679A: each ref's type, status, last four and the one default; never the account number.
    assertThat(JsonPath.<List<Object>>read(body, "$.accounts[*].accountType"))
        .containsExactly("GENERAL", "GENERAL");
    assertThat(JsonPath.<List<Object>>read(body, "$.accounts[*].status"))
        .containsExactly("ACTIVE", "ACTIVE");
    assertThat(JsonPath.<List<Object>>read(body, "$.accounts[*].accountNumberLast4"))
        .containsExactly("0101", "0102");
    assertThat(JsonPath.<List<Object>>read(body, "$.accounts[?(@.isDefault == true)].id"))
        .containsExactly(primaryAccountId);
    assertThat(JsonPath.<List<Object>>read(body, "$.accounts[*].accountNumber")).isEmpty();
  }

  @Test
  void requestedAccountPositionEqualsItsParts() throws Exception {
    var owner = TestJwtFactory.ownerJwt(ORG_ID, OWNER);
    String body =
        mockMvc
            .perform(
                get("/api/dashboard/trust-position")
                    .param("accountId", secondAccountId)
                    .with(owner))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.trustAccountId").value(secondAccountId))
            .andExpect(jsonPath("$.accountName").value("Trust Secondary"))
            // Never reconciled → reconciliation fields null.
            .andExpect(jsonPath("$.lastReconciliationPeriodEnd").doesNotExist())
            .andExpect(jsonPath("$.lastReconciliationStatus").doesNotExist())
            .andExpect(jsonPath("$.lastReconciliationBalanced").doesNotExist())
            .andExpect(jsonPath("$.daysSinceReconciliation").doesNotExist())
            .andReturn()
            .getResponse()
            .getContentAsString();

    assertEqualsParts(owner, body, secondAccountId);
    assertThat(pendingCount(body)).isZero();
  }

  @Test
  void unknownAccountIdReturns404() throws Exception {
    mockMvc
        .perform(
            get("/api/dashboard/trust-position")
                .param("accountId", UUID.randomUUID().toString())
                .with(TestJwtFactory.ownerJwt(ORG_ID, OWNER)))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.status").value(404));
  }

  @Test
  void callerWithoutViewTrustIsForbiddenLikeTheParts() throws Exception {
    var noTrust = TestJwtFactory.memberJwt(ORG_ID, NO_TRUST);
    mockMvc
        .perform(get("/api/dashboard/trust-position").with(noTrust))
        .andExpect(status().isForbidden());
    mockMvc
        .perform(get("/api/trust-accounts/" + primaryAccountId + "/cashbook-balance").with(noTrust))
        .andExpect(status().isForbidden());
  }

  @Test
  void systemMemberHoldsViewTrustSoSeesTheCompositeLikeTheParts() throws Exception {
    // The system "member" role is seeded with VIEW_TRUST (V1 baseline), so it reads both.
    var member = TestJwtFactory.memberJwt(ORG_ID, MEMBER);
    mockMvc
        .perform(get("/api/dashboard/trust-position").with(member))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.trustAccountId").value(primaryAccountId));
    mockMvc
        .perform(get("/api/trust-accounts/" + primaryAccountId + "/cashbook-balance").with(member))
        .andExpect(status().isOk());
  }

  @Test
  void moduleOffIsForbiddenLikeTheParts() throws Exception {
    var owner = TestJwtFactory.ownerJwt(NO_MODULE_ORG_ID, NO_MODULE_OWNER);
    mockMvc
        .perform(get("/api/dashboard/trust-position").with(owner))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.title").value("Module not enabled"))
        .andExpect(jsonPath("$.moduleId").value("trust_accounting"));
    mockMvc
        .perform(get("/api/trust-accounts/" + UUID.randomUUID() + "/cashbook-balance").with(owner))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.title").value("Module not enabled"));
  }

  @Test
  void noTrustAccountConfiguredReturns404() throws Exception {
    mockMvc
        .perform(
            get("/api/dashboard/trust-position")
                .with(TestJwtFactory.ownerJwt(NO_ACCOUNT_ORG_ID, NO_ACCOUNT_OWNER)))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.title").value("No trust account"))
        .andExpect(jsonPath("$.detail").value("No open trust banking account has been configured"));
  }

  @Test
  void closedPrimaryIsNotTheDefaultAccount() throws Exception {
    var owner = TestJwtFactory.ownerJwt(CLOSED_PRIMARY_ORG_ID, CLOSED_PRIMARY_OWNER);
    String closedPrimary = createTrustAccount(owner, "Closed Primary", "62000000103", true);
    String active = createTrustAccount(owner, "Still Active", "62000000104", false);
    mockMvc
        .perform(post("/api/trust-accounts/" + closedPrimary + "/close").with(owner))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("CLOSED"));

    // Closing the primary promotes the only other open banking account (678A, FD-5): the default.
    mockMvc
        .perform(get("/api/dashboard/trust-position").with(owner))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.trustAccountId").value(active))
        .andExpect(jsonPath("$.accountName").value("Still Active"))
        .andExpect(jsonPath("$.accounts", hasSize(1)));
  }

  /** 679A (ADR-405): a SECTION_86 primary is the default. */
  @Test
  void aSection86Primary_isTheDefaultAccount() throws Exception {
    var firm = firm("org_dtp_s86");
    firm.account("Earlier general", "GENERAL", false, "2025-01-01");
    var primary = firm.account("Section 86", "SECTION_86", true, "2025-06-01");
    mockMvc
        .perform(get("/api/dashboard/trust-position").with(firm.owner()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.trustAccountId").value(primary.toString()));
  }

  /** 679A (ADR-405): an investment account is never a default. */
  @Test
  void aFirmWithOnlyInvestmentAccountsOpen_hasNoDefaultAccount() throws Exception {
    var firm = firm("org_dtp_invonly");
    firm.account("Investment", "INVESTMENT", null);
    mockMvc
        .perform(get("/api/dashboard/trust-position").with(firm.owner()))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.status").value(404))
        .andExpect(jsonPath("$.title").value("No trust account"))
        .andExpect(jsonPath("$.detail").value("No open trust banking account has been configured"));
  }

  /** 679A: no primary → the first open banking account by opened date, never the investment one. */
  @Test
  void noPrimary_theFirstOpenBankingAccountByOpenedDateIsTheDefault() throws Exception {
    var firm = firm("org_dtp_noprimary");
    firm.account("Investment", "INVESTMENT", null, "2024-06-01");
    var section86 = firm.account("Section 86", "SECTION_86", false, "2025-01-01");
    firm.account("Later general", "GENERAL", false, "2025-06-01");

    mockMvc
        .perform(get("/api/dashboard/trust-position").with(firm.owner()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.trustAccountId").value(section86.toString()))
        .andExpect(jsonPath("$.accounts[?(@.isPrimary == true)]").isEmpty())
        .andExpect(
            jsonPath("$.accounts[?(@.isDefault == true)].id").value(contains(section86.toString())))
        .andExpect(
            jsonPath("$.accounts[*].accountType")
                .value(contains("SECTION_86", "GENERAL", "INVESTMENT")));
  }

  @Test
  void anExplicitClosedAccount_isServed_andIsNotAmongTheRefs() throws Exception {
    var firm = firm("org_dtp_closed");
    firm.account("Open", "GENERAL", true);
    var closed = firm.account("Closed", "GENERAL", false);
    firm.close(closed).andExpect(status().isOk());
    mockMvc
        .perform(
            get("/api/dashboard/trust-position")
                .param("accountId", closed.toString())
                .with(firm.owner()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.trustAccountId").value(closed.toString()))
        .andExpect(jsonPath("$.accountName").value("Closed"))
        .andExpect(jsonPath("$.accounts[*].accountName").value(contains("Open")));
  }

  @Test
  void anExplicitInvestmentAccount_isServed() throws Exception {
    var firm = firm("org_dtp_explicit_inv");
    firm.account("General", "GENERAL", true);
    var investment = firm.account("Investment", "INVESTMENT", null);
    mockMvc
        .perform(
            get("/api/dashboard/trust-position")
                .param("accountId", investment.toString())
                .with(firm.owner()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.trustAccountId").value(investment.toString()));
  }

  /** HB-11: another tenant's account is 404, never data. */
  @Test
  void anotherFirmsAccount_isNotFound() throws Exception {
    var mine = firm("org_dtp_iso_a");
    var theirs = firm("org_dtp_iso_b");
    mine.account("Mine", "GENERAL", true);
    var foreign = theirs.account("Theirs", "GENERAL", true);
    mockMvc
        .perform(
            get("/api/dashboard/trust-position")
                .param("accountId", foreign.toString())
                .with(mine.owner()))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.status").value(404))
        .andExpect(jsonPath("$.title").value("TrustAccount not found"))
        .andExpect(jsonPath("$.detail").value("No trustaccount found with id " + foreign));
  }

  /** 646D (§16.3.2): the composite compares the cashbook with every trust creditor. */
  @Test
  void positionComparesTheCashbookWithEveryTrustCreditor() throws Exception {
    String body =
        read(
            TestJwtFactory.ownerJwt(CREDITORS_ORG_ID, CREDITORS_OWNER),
            "/api/dashboard/trust-position?accountId=" + creditorsAccountId);
    assertThat(decimal(body, "$.difference")).isEqualByComparingTo("0");
    assertThat(decimal(body, "$.cashbookBalance")).isEqualByComparingTo("10550.00");
    assertThat(decimal(body, "$.clientLedgerTotal")).isEqualByComparingTo("10000.00");
    assertThat(decimal(body, "$.creditorBreakdown.clientLedgers")).isEqualByComparingTo("10000.00");
    assertThat(decimal(body, "$.creditorBreakdown.fundInterestAndCharges"))
        .isEqualByComparingTo("250.00");
    assertThat(decimal(body, "$.creditorBreakdown.unidentifiedDeposits"))
        .isEqualByComparingTo("300.00");
    assertThat(decimal(body, "$.creditorBreakdown.investmentCreditors")).isEqualByComparingTo("0");
    assertThat(decimal(body, "$.creditorBreakdown.total")).isEqualByComparingTo("10550.00");
  }

  /**
   * 649C (ruling D-3): the composite carries the account's integrity check as at today — {@code
   * balanced} and each raised flag's code, severity and count. The creditor books raise nothing;
   * the primary account's statement line, never matched, is a warning that leaves it balanced.
   */
  @Test
  void positionCarriesTheIntegritySummary() throws Exception {
    String creditors =
        read(
            TestJwtFactory.ownerJwt(CREDITORS_ORG_ID, CREDITORS_OWNER),
            "/api/dashboard/trust-position?accountId=" + creditorsAccountId);
    assertThat(JsonPath.<Boolean>read(creditors, "$.integrity.balanced")).isTrue();
    // Every flag the creditor books could raise is absent. UNIDENTIFIED_OVER_ONE_YEAR is left out:
    // the unidentified deposit is dated 2026-04-10, so that warning fires as at 2027-04-11 onwards
    // (the clock is real time) — correct behaviour, not something this test pins.
    assertThat(JsonPath.<List<String>>read(creditors, "$.integrity.flags[*].code"))
        .doesNotContain(
            "BANK_DIFFERENCE",
            "BOOKS_OUT_OF_BALANCE",
            "INTER_ACCOUNT_NOT_ZERO",
            "UNIDENTIFIED_ITEMS_MISMATCH",
            "INVESTMENT_BALANCE_MISMATCH",
            "UNRESOLVED_STATEMENT_LINES",
            "FUND_LEDGER_IN_DEBIT",
            "CLIENT_LEDGER_IN_DEBIT",
            "CASHBOOK_IN_DEBIT",
            "CHARGES_TO_REFUND");

    String primary =
        read(
            TestJwtFactory.ownerJwt(ORG_ID, OWNER),
            "/api/dashboard/trust-position?accountId=" + primaryAccountId);
    assertThat(JsonPath.<Boolean>read(primary, "$.integrity.balanced")).isTrue();
    assertThat(
            JsonPath.<List<String>>read(
                primary, "$.integrity.flags[?(@.code == 'UNRESOLVED_STATEMENT_LINES')].severity"))
        .containsExactly("WARNING");
    assertThat(
            JsonPath.<List<Integer>>read(
                primary, "$.integrity.flags[?(@.code == 'UNRESOLVED_STATEMENT_LINES')].count"))
        .singleElement()
        .satisfies(count -> assertThat(count).isPositive());
  }

  /** 646D: {@code asAt} on the two balance endpoints (absent = today). */
  @Test
  void balanceEndpointsAnswerAsAtTheRequestedDate() throws Exception {
    var owner = TestJwtFactory.ownerJwt(CREDITORS_ORG_ID, CREDITORS_OWNER);
    String base = "/api/trust-accounts/" + creditorsAccountId;
    // as at 31 March only the client deposit (1 March) is on the books
    assertThat(decimal(read(owner, base + "/cashbook-balance?asAt=" + MARCH_END), "$.balance"))
        .isEqualByComparingTo("10000.00");
    String march = read(owner, base + "/total-balance?asAt=" + MARCH_END);
    assertThat(decimal(march, "$.balance")).isEqualByComparingTo("10000.00");
    assertThat(decimal(march, "$.creditorBreakdown.total")).isEqualByComparingTo("10000.00");
    assertThat(decimal(march, "$.creditorBreakdown.fundInterestAndCharges"))
        .isEqualByComparingTo("0");
    // no asAt = today: client ledgers stay `balance`; the other creditors sit beside it
    String now = read(owner, base + "/total-balance");
    assertThat(decimal(now, "$.balance")).isEqualByComparingTo("10000.00");
    assertThat(decimal(now, "$.creditorBreakdown.fundInterestAndCharges"))
        .isEqualByComparingTo("250.00");
    assertThat(decimal(now, "$.creditorBreakdown.unidentifiedDeposits"))
        .isEqualByComparingTo("300.00");
    assertThat(decimal(now, "$.creditorBreakdown.total")).isEqualByComparingTo("10550.00");
    assertThat(decimal(read(owner, base + "/cashbook-balance"), "$.balance"))
        .isEqualByComparingTo("10550.00");
  }

  /** 646D behaviour change: an unknown account was a silent 200 / 0; it is now 404. */
  @Test
  void totalBalanceOfAnUnknownAccountIsNotFound() throws Exception {
    UUID unknown = UUID.randomUUID();
    mockMvc
        .perform(
            get("/api/trust-accounts/" + unknown + "/total-balance")
                .with(TestJwtFactory.ownerJwt(CREDITORS_ORG_ID, CREDITORS_OWNER)))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.status").value(404))
        .andExpect(jsonPath("$.title").value("TrustAccount not found"))
        .andExpect(jsonPath("$.detail").value("No trustaccount found with id " + unknown));
  }

  // --- helpers ---

  /** A firm of its own: "the default" is one per firm (679A). */
  private TestTrustFirm firm(String orgId) throws Exception {
    return TestTrustFirm.provision(mockMvc, provisioningService, trustBooksFixture, orgId);
  }

  private void assertEqualsParts(JwtRequestPostProcessor jwt, String body, String accountId)
      throws Exception {
    String base = "/api/trust-accounts/" + accountId;
    BigDecimal cashbook = decimal(read(jwt, base + "/cashbook-balance"), "$.balance");
    String total = read(jwt, base + "/total-balance");
    BigDecimal ledger = decimal(total, "$.balance");
    BigDecimal creditors = decimal(total, "$.creditorBreakdown.total");
    int pending = JsonPath.<List<Object>>read(read(jwt, base + "/pending-approvals"), "$").size();

    assertThat(decimal(body, "$.cashbookBalance")).isEqualByComparingTo(cashbook);
    assertThat(decimal(body, "$.clientLedgerTotal")).isEqualByComparingTo(ledger);
    assertThat(decimal(body, "$.creditorBreakdown.total")).isEqualByComparingTo(creditors);
    assertThat(decimal(body, "$.difference")).isEqualByComparingTo(cashbook.subtract(creditors));
    assertThat(pendingCount(body)).isEqualTo(pending);
  }

  private int pendingCount(String body) {
    return JsonPath.<Integer>read(body, "$.pendingApprovalCount");
  }

  private static BigDecimal decimal(String json, String path) {
    return new BigDecimal(String.valueOf((Object) JsonPath.read(json, path)));
  }

  private String read(JwtRequestPostProcessor jwt, String url) throws Exception {
    return mockMvc
        .perform(get(url).with(jwt))
        .andExpect(status().isOk())
        .andReturn()
        .getResponse()
        .getContentAsString();
  }

  private String createCustomRole(JwtRequestPostProcessor owner, String name, String capability)
      throws Exception {
    var result =
        mockMvc
            .perform(
                post("/api/org-roles")
                    .with(owner)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        """
                        {"name":"%s","description":"Test role","capabilities":["%s"]}"""
                            .formatted(name, capability)))
            .andExpect(status().isCreated())
            .andReturn();
    return JsonPath.read(result.getResponse().getContentAsString(), "$.id");
  }

  private void assignRole(JwtRequestPostProcessor owner, String memberId, String roleId)
      throws Exception {
    mockMvc
        .perform(
            put("/api/members/" + memberId + "/role")
                .with(owner)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"orgRoleId\":\"%s\",\"capabilityOverrides\":[]}".formatted(roleId)))
        .andExpect(status().isOk());
  }

  private void enableTrustAccounting(String schema) {
    ScopedValue.where(RequestScopes.TENANT_ID, schema)
        .run(
            () ->
                transactionTemplate.executeWithoutResult(
                    tx -> {
                      var settings = orgSettingsService.getOrCreateForCurrentTenant();
                      settings.setEnabledModules(List.of("trust_accounting"));
                      orgSettingsRepository.save(settings);
                    }));
  }

  private String createTrustAccount(
      JwtRequestPostProcessor jwt, String name, String accountNumber, boolean primary)
      throws Exception {
    var result =
        mockMvc
            .perform(
                post("/api/trust-accounts")
                    .with(jwt)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        """
                        {
                          "accountName": "%s",
                          "bankName": "Test Bank",
                          "branchCode": "250655",
                          "accountNumber": "%s",
                          "accountType": "GENERAL",
                          "isPrimary": %s,
                          "requireDualApproval": false,
                          "openedDate": "2026-01-15"
                        }
                        """
                            .formatted(name, accountNumber, primary)))
            .andExpect(status().isCreated())
            .andReturn();
    return TestEntityHelper.extractId(result);
  }

  private void record(
      JwtRequestPostProcessor jwt,
      String accountId,
      String kind,
      String clientId,
      String amount,
      String reference)
      throws Exception {
    mockMvc
        .perform(
            post("/api/trust-accounts/" + accountId + "/transactions/" + kind)
                .with(jwt)
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {
                      "clientId": "%s",
                      "matterId": "%s",
                      "amount": %s,
                      "reference": "%s",
                      "description": "Trust position fixture",
                      "transactionDate": "%s"
                    }
                    """
                        .formatted(
                            clientId,
                            trustMatterOf(clientId),
                            amount,
                            reference,
                            today.minusDays(10))))
        .andExpect(status().isCreated());
  }

  private final java.util.Map<String, UUID> trustMatters = new java.util.HashMap<>();

  /** G89-F28: a client's trust postings sit on a matter of its own (one per client). */
  private UUID trustMatterOf(String clientId) {
    return trustMatters.computeIfAbsent(
        clientId,
        id ->
            TestTrustMatterHelper.openClientMatter(
                tenantSchema,
                transactionTemplate,
                projectRepository,
                customerRepository,
                UUID.fromString(id),
                "Trust matter " + id));
  }
}
