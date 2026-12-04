package io.b2mash.b2b.b2bstrawman.verticals.legal.statement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import io.b2mash.b2b.b2bstrawman.TestcontainersConfiguration;
import io.b2mash.b2b.b2bstrawman.multitenancy.RequestScopes;
import io.b2mash.b2b.b2bstrawman.provisioning.TenantProvisioningService;
import io.b2mash.b2b.b2bstrawman.settings.OrgSettingsRepository;
import io.b2mash.b2b.b2bstrawman.settings.OrgSettingsService;
import io.b2mash.b2b.b2bstrawman.template.GeneratedDocumentRepository;
import io.b2mash.b2b.b2bstrawman.testutil.TestJwtFactory;
import io.b2mash.b2b.b2bstrawman.testutil.TestMemberHelper;
import io.b2mash.b2b.b2bstrawman.testutil.TrustBooksFixture;
import io.b2mash.b2b.b2bstrawman.testutil.TrustBooksFixture.Client;
import io.b2mash.b2b.b2bstrawman.testutil.TrustBooksHarness.Expected;
import io.b2mash.b2b.b2bstrawman.verticals.legal.statement.dto.GenerateStatementRequest;
import io.b2mash.b2b.b2bstrawman.verticals.legal.statement.dto.StatementResponse;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.InvestmentBasis;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.TrustAccountService;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.TrustAccountService.CreateTrustAccountRequest;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

/**
 * FU-95-11 (PR #1930 review): the firm's Statements list prints {@code trustBalanceHeld} — the
 * general trust money only — under "Trust balance held". For a client with several trust accounts
 * the statement also records the all-accounts total ({@code trustTotalHeldAllAccounts}, the
 * document's "Total held in trust, all accounts") so the list can name the general figure as part
 * of it. Null for one account, for statements stored before the field, and whenever trust is
 * withheld (generated withheld, or read without VIEW_TRUST). {@code trustBalanceHeld} keeps its
 * meaning.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class MultiAccountStatementListIntegrationTest {

  private static final String ORG_ID = "org_fu95_11_statement_list";
  private static final String OWNER = "user_fu95_11_owner";
  private static final String APPROVER = "user_fu95_11_approver";
  private static final Set<String> TRUST_READER =
      Set.of("VIEW_TRUST", "MANAGE_TRUST", "VIEW_LEGAL", "GENERATE_STATEMENT_OF_ACCOUNT");
  private static final Set<String> NO_VIEW_TRUST =
      Set.of("VIEW_LEGAL", "GENERATE_STATEMENT_OF_ACCOUNT");
  private static final String TOTAL = "trustTotalHeldAllAccounts";
  private static final String SNAPSHOT_TOTAL = "trust_total_held_all_accounts";
  private static final LocalDate PERIOD_START = LocalDate.of(2026, 2, 1);
  private static final LocalDate PERIOD_END = LocalDate.of(2026, 3, 31);

  @Autowired private MockMvc mockMvc;
  @Autowired private TenantProvisioningService provisioningService;
  @Autowired private TrustBooksFixture fixture;
  @Autowired private OrgSettingsService orgSettingsService;
  @Autowired private OrgSettingsRepository orgSettingsRepository;
  @Autowired private TransactionTemplate transactionTemplate;
  @Autowired private TrustAccountService trustAccountService;
  @Autowired private StatementService statementService;
  @Autowired private GeneratedDocumentRepository generatedDocumentRepository;
  @Autowired private ObjectMapper objectMapper;

  private String schema;
  private UUID ownerId;
  private UUID approverId;
  private TrustBooksFixture.Tenant books;

  /** R142 000 on Alpha of which R100 000 is placed (s86(4)); R7 500 on Beta. */
  private Client twoInvested;

  /** R1 000 on Alpha, R2 000 on Beta, nothing invested. */
  private Client twoGeneral;

  /** R2 500 on Alpha only. */
  private Client oneAccount;

  /** R10 000 on Alpha of which R4 000 is placed (s86(4)); one account. */
  private Client oneInvested;

  @BeforeAll
  void setup() throws Exception {
    schema =
        provisioningService
            .provisionTenant(ORG_ID, "Statement List Attorneys", "legal-za")
            .schemaName();
    ownerId =
        UUID.fromString(
            TestMemberHelper.syncMember(
                mockMvc, ORG_ID, OWNER, "fu95_11_owner@test.com", "List Owner", "owner"));
    approverId =
        UUID.fromString(
            TestMemberHelper.syncMember(
                mockMvc, ORG_ID, APPROVER, "fu95_11_approver@test.com", "List Approver", "admin"));
    setModules(List.of("disbursements", "trust_accounting"));
    books = fixture.tenant(schema, ORG_ID, ownerId);

    UUID alpha = account("Alpha Trust", "62000071111", true, LocalDate.of(2025, 12, 1));
    UUID beta = account("Beta Trust", "62000072222", false, LocalDate.of(2025, 12, 2));

    twoInvested = books.newClient("two invested");
    books.deposit(beta, twoInvested, "7500.00", LocalDate.of(2026, 2, 20));
    books.deposit(alpha, twoInvested, "142000.00", LocalDate.of(2026, 3, 1));
    place(alpha, twoInvested, "100000.00", LocalDate.of(2026, 3, 5));

    twoGeneral = books.newClient("two general");
    books.deposit(alpha, twoGeneral, "1000.00", LocalDate.of(2026, 2, 10));
    books.deposit(beta, twoGeneral, "2000.00", LocalDate.of(2026, 2, 11));

    oneAccount = books.newClient("one account");
    books.deposit(alpha, oneAccount, "2500.00", LocalDate.of(2026, 2, 10));

    oneInvested = books.newClient("one invested");
    books.deposit(alpha, oneInvested, "10000.00", LocalDate.of(2026, 3, 1));
    place(alpha, oneInvested, "4000.00", LocalDate.of(2026, 3, 2));
  }

  @AfterAll
  void booksBalanceFirmWide() {
    books.assertFirmBalanced();
  }

  // --- several accounts: the total is recorded and read back --------------------------------

  @Test
  void twoAccountsWithInvestedMoney_generateListAndGet_carryTheAllAccountsTotal() {
    StatementResponse generated = generate(twoInvested, TRUST_READER);

    for (var summary :
        List.of(
            wire(generated),
            listed(twoInvested, generated.id(), TRUST_READER),
            got(twoInvested, generated.id(), TRUST_READER))) {
      assertThat(summary.get("trustWithheld")).isEqualTo(false);
      assertThat(amount(summary, "trustBalanceHeld")).isEqualByComparingTo("49500.00");
      assertThat(amount(summary, TOTAL)).isEqualByComparingTo("149500.00");
    }
    assertThat(new BigDecimal(String.valueOf(storedSummary(generated.id()).get(SNAPSHOT_TOTAL))))
        .isEqualByComparingTo("149500.00");
  }

  @Test
  void twoAccountsGeneralMoneyOnly_listAndGet_carryTheAllAccountsTotal() {
    StatementResponse generated = generate(twoGeneral, TRUST_READER);

    for (var summary :
        List.of(
            wire(generated),
            listed(twoGeneral, generated.id(), TRUST_READER),
            got(twoGeneral, generated.id(), TRUST_READER))) {
      assertThat(amount(summary, "trustBalanceHeld")).isEqualByComparingTo("3000.00");
      assertThat(amount(summary, TOTAL)).isEqualByComparingTo("3000.00");
    }
  }

  /** The wire shape over HTTP: GET /api/matters/{id}/statements as the owner. */
  @Test
  void twoAccounts_listOverHttp_carriesTheTotal() throws Exception {
    StatementResponse generated = generate(twoInvested, TRUST_READER);

    String body =
        mockMvc
            .perform(
                get("/api/matters/" + twoInvested.matter() + "/statements")
                    .with(TestJwtFactory.ownerJwt(ORG_ID, OWNER)))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString(StandardCharsets.UTF_8);
    List<Object> totals =
        JsonPath.read(
            body, "$.content[?(@.id == '%s')].summary.%s".formatted(generated.id(), TOTAL));
    assertThat(totals).hasSize(1);
    assertThat(new BigDecimal(String.valueOf(totals.getFirst()))).isEqualByComparingTo("149500.00");
  }

  // --- one account: no total ------------------------------------------------------------------

  @Test
  void oneAccount_noTotal() {
    StatementResponse generated = generate(oneAccount, TRUST_READER);

    for (var summary :
        List.of(
            wire(generated),
            listed(oneAccount, generated.id(), TRUST_READER),
            got(oneAccount, generated.id(), TRUST_READER))) {
      assertThat(amount(summary, "trustBalanceHeld")).isEqualByComparingTo("2500.00");
      assertThat(summary.get(TOTAL)).isNull();
    }
    assertThat(storedSummary(generated.id())).doesNotContainKey(SNAPSHOT_TOTAL);
  }

  /** HB-8: one account with section 86(4) money is unchanged — no total (founder decision). */
  @Test
  void oneAccountWithInvestedMoney_noTotal() {
    StatementResponse generated = generate(oneInvested, TRUST_READER);

    for (var summary :
        List.of(
            wire(generated),
            listed(oneInvested, generated.id(), TRUST_READER),
            got(oneInvested, generated.id(), TRUST_READER))) {
      assertThat(amount(summary, "trustBalanceHeld")).isEqualByComparingTo("6000.00");
      assertThat(summary.get(TOTAL)).isNull();
    }
    assertThat(storedSummary(generated.id())).doesNotContainKey(SNAPSHOT_TOTAL);
  }

  // --- withheld: never a total ----------------------------------------------------------------

  /** G89-F51: a reader without VIEW_TRUST sees neither figure. */
  @Test
  void twoAccounts_readerWithoutViewTrust_totalWithheld() {
    StatementResponse generated = generate(twoInvested, TRUST_READER);
    Set<String> legalOnly = Set.of("VIEW_LEGAL");

    for (var summary :
        List.of(
            listed(twoInvested, generated.id(), legalOnly),
            got(twoInvested, generated.id(), legalOnly))) {
      assertThat(summary.get("trustWithheld")).isEqualTo(true);
      assertThat(summary.get("trustBalanceHeld")).isNull();
      assertThat(summary.get(TOTAL)).isNull();
    }
  }

  /** CodeRabbit #5: generated without VIEW_TRUST — nothing was read, nothing is recorded. */
  @Test
  void twoAccounts_generatedWithheld_noTotalForAnyReader() {
    StatementResponse generated = generate(twoInvested, NO_VIEW_TRUST);

    for (var summary :
        List.of(
            wire(generated),
            listed(twoInvested, generated.id(), TRUST_READER),
            got(twoInvested, generated.id(), TRUST_READER))) {
      assertThat(summary.get("trustWithheld")).isEqualTo(true);
      assertThat(summary.get("trustBalanceHeld")).isNull();
      assertThat(summary.get(TOTAL)).isNull();
    }
    assertThat(storedSummary(generated.id())).doesNotContainKey(SNAPSHOT_TOTAL);
  }

  /** A statement stored before the total was recorded reads as it always did: no total. */
  @Test
  @SuppressWarnings("unchecked")
  void twoAccounts_storedBeforeTheTotal_noTotal() {
    StatementResponse generated = generate(twoInvested, TRUST_READER);
    inTenant(
        TRUST_READER,
        () -> {
          var doc = generatedDocumentRepository.findById(generated.id()).orElseThrow();
          var snapshot = new HashMap<>(doc.getContextSnapshot());
          var summary = new HashMap<>((Map<String, Object>) snapshot.get("summary"));
          summary.remove(SNAPSHOT_TOTAL);
          snapshot.put("summary", summary);
          doc.setContextSnapshot(snapshot);
          return generatedDocumentRepository.save(doc);
        });

    for (var summary :
        List.of(
            listed(twoInvested, generated.id(), TRUST_READER),
            got(twoInvested, generated.id(), TRUST_READER))) {
      assertThat(amount(summary, "trustBalanceHeld")).isEqualByComparingTo("49500.00");
      assertThat(summary.get(TOTAL)).isNull();
    }
  }

  // --- helpers --------------------------------------------------------------------------------

  private StatementResponse generate(Client client, Set<String> capabilities) {
    return inTenant(
        capabilities,
        () ->
            statementService.generate(
                client.matter(),
                new GenerateStatementRequest(PERIOD_START, PERIOD_END, null, false, false),
                ownerId));
  }

  /** The {@code summary} of a response, as the wire JSON (a map). */
  @SuppressWarnings("unchecked")
  private Map<String, Object> wire(StatementResponse response) {
    return (Map<String, Object>) objectMapper.convertValue(response, Map.class).get("summary");
  }

  private Map<String, Object> got(Client client, UUID statementId, Set<String> capabilities) {
    return wire(
        inTenant(capabilities, () -> statementService.getById(client.matter(), statementId)));
  }

  private Map<String, Object> listed(Client client, UUID statementId, Set<String> capabilities) {
    var row =
        inTenant(
                capabilities,
                () -> statementService.list(client.matter(), PageRequest.of(0, 100)).getContent())
            .stream()
            .filter(s -> s.id().equals(statementId))
            .findFirst()
            .orElseThrow();
    return wire(row);
  }

  @SuppressWarnings("unchecked")
  private Map<String, Object> storedSummary(UUID statementId) {
    return inTenant(
        TRUST_READER,
        () ->
            (Map<String, Object>)
                generatedDocumentRepository
                    .findById(statementId)
                    .orElseThrow()
                    .getContextSnapshot()
                    .get("summary"));
  }

  private static BigDecimal amount(Map<String, Object> summary, String key) {
    assertThat(summary.get(key)).as(key).isNotNull();
    return new BigDecimal(String.valueOf(summary.get(key)));
  }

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
                            "FU-95-11"))
                    .id());
    return id[0];
  }

  private void place(UUID funding, Client client, String principal, LocalDate date) {
    UUID investmentAccount = books.freshInvestmentAccount(InvestmentBasis.CLIENT_INSTRUCTION);
    var placed = books.requestPlacement(funding, investmentAccount, client, principal, date);
    books.approvePlacement(
        funding,
        Expected.cashbookAndClient("-" + principal),
        investmentAccount,
        Expected.cashbookAndInvestment(principal),
        placed.depositTransactionId(),
        approverId);
  }

  private void setModules(List<String> modules) {
    ScopedValue.where(RequestScopes.TENANT_ID, schema)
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

  private <T> T inTenant(Set<String> capabilities, Supplier<T> body) {
    return ScopedValue.where(RequestScopes.TENANT_ID, schema)
        .where(RequestScopes.ORG_ID, ORG_ID)
        .where(RequestScopes.MEMBER_ID, ownerId)
        .where(RequestScopes.ORG_ROLE, "owner")
        .where(RequestScopes.CAPABILITIES, capabilities)
        .call(() -> transactionTemplate.execute(tx -> body.get()));
  }
}
