package io.b2mash.b2b.b2bstrawman.mcp.tool;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import io.b2mash.b2b.b2bstrawman.TestcontainersConfiguration;
import io.b2mash.b2b.b2bstrawman.audit.AuditEventRepository;
import io.b2mash.b2b.b2bstrawman.config.KaziTime;
import io.b2mash.b2b.b2bstrawman.customer.CustomerRepository;
import io.b2mash.b2b.b2bstrawman.mcp.McpEnablementService;
import io.b2mash.b2b.b2bstrawman.multitenancy.OrgSchemaMappingRepository;
import io.b2mash.b2b.b2bstrawman.multitenancy.RequestScopes;
import io.b2mash.b2b.b2bstrawman.provisioning.TenantProvisioningService;
import io.b2mash.b2b.b2bstrawman.settings.OrgSettingsRepository;
import io.b2mash.b2b.b2bstrawman.settings.OrgSettingsService;
import io.b2mash.b2b.b2bstrawman.testutil.TestCustomerFactory;
import io.b2mash.b2b.b2bstrawman.testutil.TestEntityHelper;
import io.b2mash.b2b.b2bstrawman.testutil.TestJwtFactory;
import io.b2mash.b2b.b2bstrawman.testutil.TestMemberHelper;
import io.b2mash.b2b.b2bstrawman.testutil.TestTrustInvestmentAccountHelper;
import io.b2mash.b2b.b2bstrawman.testutil.TestTrustMatterHelper;
import io.b2mash.b2b.b2bstrawman.testutil.TrustBooksFixture;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.InvestmentBasis;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.MediaType;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Integration tests for the Epic 564A trust + billing MCP tools, driving the real {@code /mcp}
 * JSON-RPC endpoint. Uses a legal tenant (trust module enabled) plus a non-legal tenant to exercise
 * the module-disabled path.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class CatalogueBatch2TrustBillingTest {

  private static final String ORG_ID = "org_mcp_batch2_legal";
  private static final String NON_LEGAL_ORG_ID = "org_mcp_batch2_nonlegal";
  private static final String ACCEPT = "application/json, text/event-stream";

  private static final String INITIALIZE_BODY =
      """
      {"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-06-18","capabilities":{},"clientInfo":{"name":"kazi-itest","version":"1.0.0"}}}""";
  private static final String INITIALIZED_NOTIFICATION_BODY =
      """
      {"jsonrpc":"2.0","method":"notifications/initialized"}""";

  @Autowired private MockMvc mockMvc;
  @Autowired private io.b2mash.b2b.b2bstrawman.project.ProjectRepository projectRepository;
  @Autowired private TenantProvisioningService provisioningService;
  @Autowired private OrgSchemaMappingRepository orgSchemaMappingRepository;
  @Autowired private ObjectMapper objectMapper;
  @Autowired private AuditEventRepository auditEventRepository;
  @Autowired private OrgSettingsRepository orgSettingsRepository;
  @Autowired private OrgSettingsService orgSettingsService;
  @Autowired private TransactionTemplate transactionTemplate;
  @Autowired private CustomerRepository customerRepository;
  @Autowired private McpEnablementService enablementService;
  @Autowired private TrustBooksFixture trustBooksFixture;

  private String tenantSchema;
  private String trustAccountId;
  private String customerId;
  private String invoiceClientId;
  private String invoiceId;
  private String matterId;
  // 648E: a client with an approved section 86(4) placement, on accounts of their own
  private String investFundingAccountId;
  private String investmentAccountId;
  private String investorId;

  @BeforeAll
  void setup() throws Exception {
    // ---- Legal tenant: trust module enabled ----
    provisioningService.provisionTenant(ORG_ID, "MCP Batch2 Legal Org", null);
    UUID ownerMemberId =
        UUID.fromString(
            TestMemberHelper.syncMember(
                mockMvc, ORG_ID, "user_owner", "owner@test.com", "Owner", "owner"));
    TestMemberHelper.syncMember(
        mockMvc, ORG_ID, "user_member", "member@test.com", "Member", "member");
    tenantSchema =
        orgSchemaMappingRepository.findByClerkOrgId(ORG_ID).orElseThrow().getSchemaName();

    ScopedValue.where(RequestScopes.TENANT_ID, tenantSchema)
        .where(RequestScopes.ORG_ID, ORG_ID)
        .where(RequestScopes.MEMBER_ID, ownerMemberId)
        .where(RequestScopes.ORG_ROLE, "owner")
        .run(
            () ->
                transactionTemplate.executeWithoutResult(
                    tx -> {
                      var settings = orgSettingsService.getOrCreateForCurrentTenant();
                      var modules = new java.util.ArrayList<>(settings.getEnabledModules());
                      if (!modules.contains("trust_accounting")) {
                        modules.add("trust_accounting");
                      }
                      settings.setEnabledModules(modules);
                      orgSettingsRepository.save(settings);

                      // 565B: enable the MCP connector so the catalogue tools pass the
                      // effective-state gate (consent recorded + integration enabled).
                      enablementService.enable("popia-egress-v1");

                      // Invoice creation needs an ACTIVE customer with billing prerequisite
                      // fields — the API helper only makes a bare PROSPECT, which fails 422.
                      var invoiceCustomer =
                          TestCustomerFactory.createActiveCustomerWithPrerequisiteFields(
                              "Invoice Client", "inv@test.com", ownerMemberId);
                      invoiceClientId = customerRepository.save(invoiceCustomer).getId().toString();
                    }));

    JwtRequestPostProcessor owner = TestJwtFactory.ownerJwt(ORG_ID, "user_owner");

    // Trust account + funded ledger card
    MvcResult accountResult =
        mockMvc
            .perform(
                post("/api/trust-accounts")
                    .with(owner)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        """
                        {"accountName":"Test Trust Account","bankName":"Test Bank","branchCode":"250655",
                         "accountNumber":"62000000002","accountType":"GENERAL","isPrimary":false,
                         "requireDualApproval":false,"openedDate":"2026-01-15"}"""))
            .andExpect(status().isCreated())
            .andReturn();
    trustAccountId = TestEntityHelper.extractId(accountResult);
    customerId = TestEntityHelper.createCustomer(mockMvc, owner, "Trust Customer", "tc@test.com");
    mockMvc
        .perform(
            post("/api/trust-accounts/" + trustAccountId + "/transactions/deposit")
                .with(owner)
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {"clientId":"%s","matterId":"%s","amount":25000.00,"reference":"DEP-SETUP",
                     "description":"Setup deposit","transactionDate":"2026-03-01"}"""
                        .formatted(
                            customerId,
                            TestTrustMatterHelper.openClientMatter(
                                tenantSchema,
                                transactionTemplate,
                                projectRepository,
                                UUID.fromString(customerId),
                                "Trust Customer Matter",
                                ownerMemberId))))
        .andExpect(status().isCreated());

    // 646D: non-client trust creditors beside the client ledger (no customer, so the client-branch
    // and client-history tests are unaffected) — Fund interest R50, unidentified deposit R300.
    var books = trustBooksFixture.tenant(tenantSchema, ORG_ID, ownerMemberId);
    books.postNonClientDirect(
        UUID.fromString(trustAccountId), "FUND_INTEREST", "50.00", LocalDate.of(2026, 3, 10));
    books.postNonClientDirect(
        UUID.fromString(trustAccountId),
        "UNIDENTIFIED_DEPOSIT",
        "300.00",
        LocalDate.of(2026, 3, 10));

    // 648E: an investor on a second banking account — R50 000 deposited, R30 000 placed in a
    // section 86(4) investment and approved by a second owner (single approval refuses self)
    TestMemberHelper.syncMember(
        mockMvc, ORG_ID, "user_trust_approver", "approver@test.com", "Approver", "owner");
    MvcResult fundingResult =
        mockMvc
            .perform(
                post("/api/trust-accounts")
                    .with(owner)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        """
                        {"accountName":"Investor Trust Account","bankName":"Test Bank","branchCode":"250655",
                         "accountNumber":"62000000004","accountType":"GENERAL","isPrimary":false,
                         "requireDualApproval":false,"openedDate":"2026-01-15"}"""))
            .andExpect(status().isCreated())
            .andReturn();
    investFundingAccountId = TestEntityHelper.extractId(fundingResult);
    investmentAccountId =
        TestTrustInvestmentAccountHelper.openInvestmentAccount(
                mockMvc,
                owner,
                "MCP s86(4) Investments",
                "62000000005",
                InvestmentBasis.CLIENT_INSTRUCTION)
            .toString();
    investorId = TestEntityHelper.createCustomer(mockMvc, owner, "Investor", "investor@test.com");
    UUID investorMatter =
        TestTrustMatterHelper.openClientMatter(
            tenantSchema,
            transactionTemplate,
            projectRepository,
            UUID.fromString(investorId),
            "Investor Matter",
            ownerMemberId);
    mockMvc
        .perform(
            post("/api/trust-accounts/" + investFundingAccountId + "/transactions/deposit")
                .with(owner)
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {"clientId":"%s","matterId":"%s","amount":50000.00,"reference":"DEP-INVESTOR",
                     "description":"Investor deposit","transactionDate":"2026-03-01"}"""
                        .formatted(investorId, investorMatter)))
        .andExpect(status().isCreated());
    MvcResult placed =
        mockMvc
            .perform(
                post("/api/trust-accounts/" + investFundingAccountId + "/investments")
                    .with(owner)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        """
                        {"investmentAccountId":"%s","clientId":"%s","matterId":"%s",
                         "institution":"Investec","accountNumber":"MCP-FD-1","principal":30000.00,
                         "interestRate":0.0650,"depositDate":"2026-03-05",
                         "investmentBasis":"CLIENT_INSTRUCTION"}"""
                            .formatted(investmentAccountId, investorId, investorMatter)))
            .andExpect(status().isCreated())
            .andReturn();
    String placementId =
        JsonPath.read(placed.getResponse().getContentAsString(), "$.depositTransactionId");
    mockMvc
        .perform(
            post("/api/trust-transactions/" + placementId + "/approve")
                .with(TestJwtFactory.ownerJwt(ORG_ID, "user_trust_approver")))
        .andExpect(status().isOk());

    // Invoice for billing tools (invoiceClientId seeded above as an ACTIVE customer)
    matterId = TestEntityHelper.createProject(mockMvc, owner, "Billing Matter");
    MvcResult invoiceResult =
        mockMvc
            .perform(
                post("/api/invoices")
                    .with(owner)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        """
                        {"clientId":"%s","currency":"ZAR","dueDate":"2026-03-31"}"""
                            .formatted(invoiceClientId)))
            .andExpect(status().isCreated())
            .andReturn();
    invoiceId = TestEntityHelper.extractId(invoiceResult);

    // ---- Non-legal tenant: trust module NOT enabled ----
    provisioningService.provisionTenant(NON_LEGAL_ORG_ID, "MCP Batch2 NonLegal Org", null);
    UUID nlOwnerMemberId =
        UUID.fromString(
            TestMemberHelper.syncMember(
                mockMvc,
                NON_LEGAL_ORG_ID,
                "user_nl_owner",
                "nlowner@test.com",
                "NL Owner",
                "owner"));
    String nonLegalSchema =
        orgSchemaMappingRepository.findByClerkOrgId(NON_LEGAL_ORG_ID).orElseThrow().getSchemaName();
    // 565B: enable the MCP connector on the non-legal tenant too, so the trust tool reaches its
    // module-disabled check (not the connector-not-enabled gate).
    ScopedValue.where(RequestScopes.TENANT_ID, nonLegalSchema)
        .where(RequestScopes.ORG_ID, NON_LEGAL_ORG_ID)
        .where(RequestScopes.MEMBER_ID, nlOwnerMemberId)
        .where(RequestScopes.ORG_ROLE, "owner")
        .run(
            () ->
                transactionTemplate.executeWithoutResult(
                    tx -> enablementService.enable("popia-egress-v1")));
  }

  // ---- JSON-RPC harness helpers ---------------------------------------------

  private MvcResult mcpCall(String body, JwtRequestPostProcessor jwt, String sessionId)
      throws Exception {
    var builder =
        post("/mcp")
            .with(jwt)
            .header("Accept", ACCEPT)
            .contentType(MediaType.APPLICATION_JSON)
            .content(body);
    if (sessionId != null) {
      builder = builder.header("Mcp-Session-Id", sessionId);
    }
    MvcResult result = mockMvc.perform(builder).andExpect(status().is2xxSuccessful()).andReturn();
    if (result.getRequest().isAsyncStarted()) {
      result =
          mockMvc.perform(asyncDispatch(result)).andExpect(status().is2xxSuccessful()).andReturn();
    }
    return result;
  }

  private JsonNode parseRpc(String body) {
    String json =
        body.lines()
            .filter(l -> l.startsWith("data:"))
            .map(l -> l.substring(5).trim())
            .findFirst()
            .orElse(body.trim());
    if (json.isBlank()) {
      throw new AssertionError("empty /mcp response body");
    }
    return objectMapper.readTree(json);
  }

  private String openSession(JwtRequestPostProcessor jwt) throws Exception {
    MvcResult init = mcpCall(INITIALIZE_BODY, jwt, null);
    String sessionId = init.getResponse().getHeader("Mcp-Session-Id");
    mcpCall(INITIALIZED_NOTIFICATION_BODY, jwt, sessionId);
    return sessionId;
  }

  private JsonNode callTool(JwtRequestPostProcessor jwt, String sessionId, String name, String args)
      throws Exception {
    String body =
        """
        {"jsonrpc":"2.0","id":99,"method":"tools/call","params":{"name":"%s","arguments":%s}}"""
            .formatted(name, args);
    MvcResult res = mcpCall(body, jwt, sessionId);
    // JSON is UTF-8; MockMvc would decode an unset charset as ISO-8859-1 ("••••" masks)
    return parseRpc(res.getResponse().getContentAsString(StandardCharsets.UTF_8)).at("/result");
  }

  private JsonNode resultPayload(JsonNode result) {
    return objectMapper.readTree(result.at("/content/0/text").asString());
  }

  private String createCustomRole(String name, Set<String> capabilities) throws Exception {
    var body =
        """
        {"name":"%s","description":"Test role","capabilities":[%s]}"""
            .formatted(
                name,
                capabilities.stream()
                    .map(c -> "\"" + c + "\"")
                    .reduce((a, b) -> a + "," + b)
                    .orElse(""));
    var result =
        mockMvc
            .perform(
                post("/api/org-roles")
                    .with(TestJwtFactory.ownerJwt(ORG_ID, "user_owner"))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(body))
            .andExpect(status().isCreated())
            .andReturn();
    return JsonPath.read(result.getResponse().getContentAsString(), "$.id");
  }

  private void assignRole(String memberId, String roleId) throws Exception {
    mockMvc
        .perform(
            put("/api/members/" + memberId + "/role")
                .with(TestJwtFactory.ownerJwt(ORG_ID, "user_owner"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"orgRoleId\":\"%s\",\"capabilityOverrides\":[]}".formatted(roleId)))
        .andExpect(status().isOk());
  }

  // ---- Tests ----------------------------------------------------------------

  @Test
  void getTrustBalanceWithViewTrustReturnsBalance() throws Exception {
    JwtRequestPostProcessor owner = TestJwtFactory.ownerJwt(ORG_ID, "user_owner");
    JsonNode result =
        callTool(
            owner,
            openSession(owner),
            "get_trust_balance",
            "{\"trustAccountId\":\"%s\",\"customerId\":\"%s\"}"
                .formatted(trustAccountId, customerId));
    assertThat(result.at("/isError").asBoolean(false)).isFalse();
    JsonNode payload = resultPayload(result);
    assertThat(payload.has("balanceMinor")).isTrue();
    assertThat(payload.at("/balanceMinor").asLong()).isEqualTo(2_500_000L);
    // 648E: with a client, investedMinor is that client's section 86(4) invested balance (none)
    assertThat(payload.at("/investedMinor").isNumber()).as("payload %s", payload).isTrue();
    assertThat(payload.at("/investedMinor").asLong()).isEqualTo(0L);
    assertThat(payload.at("/currency").asString()).isNotBlank();
    // Phase 95 682B (ADR-409): the account asked for is named, masked, and not defaulted
    assertThat(payload.at("/accountUsed/id").asString()).isEqualTo(trustAccountId);
    assertThat(payload.at("/accountUsed/name").asString()).isEqualTo("Test Trust Account");
    assertThat(payload.at("/accountUsed/maskedNumber").asString()).isEqualTo("••••0002");
    assertThat(payload.at("/accountUsed/defaulted").asBoolean()).isFalse();
    assertThat(result.toString()).doesNotContain("62000000002");
  }

  /**
   * 648E (§16.6.5, ADR-379 L7): with a client, balanceMinor is the general balance and
   * investedMinor what is held for them in section 86(4) investments placed from the account;
   * without a client, investedMinor stays the account's investment creditors.
   */
  @Test
  void getTrustBalanceWithAClientCarriesTheirSection86_4InvestedBalance() throws Exception {
    JwtRequestPostProcessor owner = TestJwtFactory.ownerJwt(ORG_ID, "user_owner");
    String session = openSession(owner);

    JsonNode withClient =
        resultPayload(
            callTool(
                owner,
                session,
                "get_trust_balance",
                "{\"trustAccountId\":\"%s\",\"customerId\":\"%s\"}"
                    .formatted(investFundingAccountId, investorId)));
    assertThat(withClient.at("/balanceMinor").asLong()).isEqualTo(2_000_000L);
    assertThat(withClient.at("/investedMinor").isNumber()).as("payload %s", withClient).isTrue();
    assertThat(withClient.at("/investedMinor").asLong()).isEqualTo(3_000_000L);

    JsonNode fundingPosition =
        resultPayload(
            callTool(
                owner,
                session,
                "get_trust_balance",
                "{\"trustAccountId\":\"%s\"}".formatted(investFundingAccountId)));
    assertThat(fundingPosition.at("/investedMinor").asLong()).isEqualTo(0L);

    JsonNode investmentPosition =
        resultPayload(
            callTool(
                owner,
                session,
                "get_trust_balance",
                "{\"trustAccountId\":\"%s\"}".formatted(investmentAccountId)));
    assertThat(investmentPosition.at("/investedMinor").asLong()).isEqualTo(3_000_000L);
    assertThat(investmentPosition.at("/balanceMinor").asLong()).isEqualTo(0L);
  }

  /**
   * 648E pin (OQ-4, green on main by design): the client history has no ledger filter, so the
   * investor's section 86(4) rows already appear — the placement on the banking account and the
   * capital received on the investment account.
   */
  @Test
  void listTrustTransactionsShowsTheClientsSection86_4InvestmentRows() throws Exception {
    JwtRequestPostProcessor owner = TestJwtFactory.ownerJwt(ORG_ID, "user_owner");
    String session = openSession(owner);

    JsonNode onFunding =
        resultPayload(
            callTool(
                owner,
                session,
                "list_trust_transactions",
                "{\"customerId\":\"%s\",\"trustAccountId\":\"%s\",\"page\":0,\"size\":50}"
                    .formatted(investorId, investFundingAccountId)));
    JsonNode placement = itemOfType(onFunding, "INV_PLACE");
    assertThat(placement.at("/typeLabel").asString())
        .isEqualTo("Placed in section 86(4) investment");
    assertThat(placement.at("/direction").asString()).isEqualTo("OUT");
    assertThat(placement.at("/ledger").asString()).isEqualTo("CLIENT");
    assertThat(placement.at("/amountMinor").asLong()).isEqualTo(3_000_000L);

    JsonNode onInvestment =
        resultPayload(
            callTool(
                owner,
                session,
                "list_trust_transactions",
                "{\"customerId\":\"%s\",\"trustAccountId\":\"%s\",\"page\":0,\"size\":50}"
                    .formatted(investorId, investmentAccountId)));
    JsonNode received = itemOfType(onInvestment, "INV_RECEIVE");
    assertThat(received.at("/typeLabel").asString()).isEqualTo("Investment capital received");
    assertThat(received.at("/direction").asString()).isEqualTo("IN");
    assertThat(received.at("/ledger").asString()).isEqualTo("CLIENT_INVESTMENT");
  }

  private static JsonNode itemOfType(JsonNode page, String type) {
    for (JsonNode item : page.at("/items")) {
      if (type.equals(item.at("/type").asString())) {
        return item;
      }
    }
    throw new AssertionError("no " + type + " item in " + page);
  }

  /** 646D (§16.6.5): without a client the tool returns the account's trust position. */
  @Test
  void getTrustBalanceWithoutClientReturnsTheTrustPosition() throws Exception {
    JwtRequestPostProcessor owner = TestJwtFactory.ownerJwt(ORG_ID, "user_owner");
    JsonNode result =
        callTool(
            owner,
            openSession(owner),
            "get_trust_balance",
            "{\"trustAccountId\":\"%s\"}".formatted(trustAccountId));
    assertThat(result.at("/isError").asBoolean(false)).isFalse();
    JsonNode payload = resultPayload(result);
    assertThat(payload.has("cashbookMinor")).as("payload %s", payload).isTrue();
    assertThat(payload.at("/balanceMinor").asLong()).isEqualTo(2_500_000L); // client ledgers
    assertThat(payload.at("/investedMinor").asLong()).isEqualTo(0L);
    assertThat(payload.at("/fundLedgerMinor").asLong()).isEqualTo(5_000L);
    assertThat(payload.at("/unidentifiedDepositsMinor").asLong()).isEqualTo(30_000L);
    assertThat(payload.at("/totalTrustCreditorsMinor").asLong()).isEqualTo(2_535_000L);
    assertThat(payload.at("/cashbookMinor").asLong()).isEqualTo(2_535_000L);
    assertThat(payload.at("/asAt").asString()).isEqualTo(LocalDate.now(KaziTime.ZONE).toString());
  }

  /** 646D: an unknown account is a clean not_found (it was a silent zero). */
  @Test
  void getTrustBalanceOfAnUnknownAccountIsNotFound() throws Exception {
    JwtRequestPostProcessor owner = TestJwtFactory.ownerJwt(ORG_ID, "user_owner");
    JsonNode result =
        callTool(
            owner,
            openSession(owner),
            "get_trust_balance",
            "{\"trustAccountId\":\"%s\"}".formatted(UUID.randomUUID()));
    assertThat(result.at("/isError").asBoolean()).isTrue();
    assertThat(resultPayload(result).at("/error").asString()).isEqualTo("not_found");
  }

  /** 646D (review CR-1): a real client on an unknown account is not_found, not a silent zero. */
  @Test
  void getTrustBalanceOfAClientOnAnUnknownAccountIsNotFound() throws Exception {
    JwtRequestPostProcessor owner = TestJwtFactory.ownerJwt(ORG_ID, "user_owner");
    JsonNode result =
        callTool(
            owner,
            openSession(owner),
            "get_trust_balance",
            "{\"trustAccountId\":\"%s\",\"customerId\":\"%s\"}"
                .formatted(UUID.randomUUID(), customerId));
    assertThat(result.at("/isError").asBoolean()).as("result %s", result).isTrue();
    assertThat(resultPayload(result).at("/error").asString()).isEqualTo("not_found");
  }

  /**
   * 646D (review): an unknown client on a real account is not_found, and the non-leaking message
   * names both ids the call took — it must not claim the (existing) trust account is missing.
   */
  @Test
  void getTrustBalanceOfAnUnknownClientIsNotFoundWithoutBlamingTheAccount() throws Exception {
    JwtRequestPostProcessor owner = TestJwtFactory.ownerJwt(ORG_ID, "user_owner");
    JsonNode result =
        callTool(
            owner,
            openSession(owner),
            "get_trust_balance",
            "{\"trustAccountId\":\"%s\",\"customerId\":\"%s\"}"
                .formatted(trustAccountId, UUID.randomUUID()));
    assertThat(result.at("/isError").asBoolean()).as("result %s", result).isTrue();
    JsonNode payload = resultPayload(result);
    assertThat(payload.at("/error").asString()).isEqualTo("not_found");
    assertThat(payload.at("/message").asString())
        .isEqualTo("No trust account or client found for that id, or you do not have access.");
  }

  @Test
  void getTrustBalanceWithoutViewTrustIsForbiddenAndAudited() throws Exception {
    String roleId =
        createCustomRole("mcp-only-trust-deny", Set.of("MCP_ACCESS", "CUSTOMER_MANAGEMENT"));
    String memberId =
        TestMemberHelper.syncMember(
            mockMvc, ORG_ID, "user_deny_trust", "denytrust@test.com", "Deny Trust", "member");
    assignRole(memberId, roleId);

    JwtRequestPostProcessor member = TestJwtFactory.memberJwt(ORG_ID, "user_deny_trust");
    JsonNode result =
        callTool(
            member,
            openSession(member),
            "get_trust_balance",
            "{\"trustAccountId\":\"%s\",\"customerId\":\"%s\"}"
                .formatted(trustAccountId, customerId));
    assertThat(result.at("/isError").asBoolean()).isTrue();
    assertThat(resultPayload(result).at("/error").asString()).isEqualTo("forbidden");

    ScopedValue.where(RequestScopes.TENANT_ID, tenantSchema)
        .run(
            () -> {
              var page =
                  auditEventRepository.findByFilter(
                      null, null, null, "mcp.access.denied", null, null, PageRequest.of(0, 50));
              assertThat(page.getContent())
                  .anySatisfy(
                      event -> {
                        assertThat(event.getEventType()).isEqualTo("mcp.access.denied");
                        assertThat(event.getDetails()).containsEntry("tool", "get_trust_balance");
                      });
            });
  }

  @Test
  void trustToolOnNonLegalTenantReturnsModuleDisabled() throws Exception {
    JwtRequestPostProcessor owner = TestJwtFactory.ownerJwt(NON_LEGAL_ORG_ID, "user_nl_owner");
    // Use a dummy id, not the legal tenant's real trustAccountId: the module check must run before
    // any entity lookup, so the call returns module_disabled regardless of whether the id exists.
    JsonNode result =
        callTool(
            owner,
            openSession(owner),
            "get_trust_balance",
            "{\"trustAccountId\":\"%s\"}".formatted(UUID.randomUUID()));
    assertThat(result.at("/isError").asBoolean()).isTrue();
    JsonNode payload = resultPayload(result);
    assertThat(payload.at("/error").asString()).isEqualTo("module_disabled");
    assertThat(payload.at("/message").asString()).doesNotContain("Exception");
  }

  @Test
  void listTrustTransactionsClampsPageSizeTo50() throws Exception {
    JwtRequestPostProcessor owner = TestJwtFactory.ownerJwt(ORG_ID, "user_owner");
    JsonNode result =
        callTool(
            owner,
            openSession(owner),
            "list_trust_transactions",
            "{\"customerId\":\"%s\",\"trustAccountId\":\"%s\",\"page\":0,\"size\":500}"
                .formatted(customerId, trustAccountId));
    assertThat(result.at("/isError").asBoolean(false)).isFalse();
    JsonNode payload = resultPayload(result);
    assertThat(payload.at("/size").asInt()).isEqualTo(50);
    assertThat(payload.at("/total").asLong()).isGreaterThanOrEqualTo(1);
    // Phase 92 646E (§16.6.5): each item carries the registry label, direction and ledger
    assertThat(payload.at("/items/0/type").asString()).isEqualTo("DEPOSIT");
    assertThat(payload.at("/items/0/typeLabel").asString()).isEqualTo("Deposit");
    assertThat(payload.at("/items/0/direction").asString()).isEqualTo("IN");
    assertThat(payload.at("/items/0/ledger").asString()).isEqualTo("CLIENT");
    // Phase 95 682B (ADR-409): the account asked for, and every account the client has entries on
    assertThat(payload.at("/accountUsed/id").asString()).isEqualTo(trustAccountId);
    assertThat(payload.at("/accountUsed/maskedNumber").asString()).isEqualTo("••••0002");
    assertThat(payload.at("/accountUsed/defaulted").asBoolean()).isFalse();
    assertThat(payload.at("/clientAccountIds/0").asString()).isEqualTo(trustAccountId);
    assertThat(payload.at("/clientAccountIds")).hasSize(1);
    assertThat(result.toString()).doesNotContain("62000000002");
  }

  /** Phase 95 682B: list_trust_accounts on a firm without trust accounting. */
  @Test
  void listTrustAccountsOnNonLegalTenantReturnsModuleDisabled() throws Exception {
    JwtRequestPostProcessor owner = TestJwtFactory.ownerJwt(NON_LEGAL_ORG_ID, "user_nl_owner");
    JsonNode result = callTool(owner, openSession(owner), "list_trust_accounts", "{}");
    assertThat(result.at("/isError").asBoolean()).as("result %s", result).isTrue();
    JsonNode payload = resultPayload(result);
    assertThat(payload.at("/error").asString()).isEqualTo("module_disabled");
    assertThat(payload.at("/message").asString()).doesNotContain("Exception");
  }

  @Test
  void listInvoicesRequiresInvoicingAndPaginates() throws Exception {
    // Owner (has INVOICING) succeeds and is paginated.
    JwtRequestPostProcessor owner = TestJwtFactory.ownerJwt(ORG_ID, "user_owner");
    JsonNode ok = callTool(owner, openSession(owner), "list_invoices", "{\"page\":0,\"size\":500}");
    assertThat(ok.at("/isError").asBoolean(false)).isFalse();
    assertThat(resultPayload(ok).at("/size").asInt()).isEqualTo(50);

    // Member without INVOICING is forbidden.
    String roleId = createCustomRole("mcp-only-no-invoicing", Set.of("MCP_ACCESS", "VIEW_TRUST"));
    String memberId =
        TestMemberHelper.syncMember(
            mockMvc, ORG_ID, "user_deny_inv", "denyinv@test.com", "Deny Inv", "member");
    assignRole(memberId, roleId);
    JwtRequestPostProcessor member = TestJwtFactory.memberJwt(ORG_ID, "user_deny_inv");
    JsonNode denied =
        callTool(member, openSession(member), "list_invoices", "{\"page\":0,\"size\":50}");
    assertThat(denied.at("/isError").asBoolean()).isTrue();
    assertThat(resultPayload(denied).at("/error").asString()).isEqualTo("forbidden");
  }

  @Test
  void getInvoiceReturnsDetailWithTruncatedFlag() throws Exception {
    JwtRequestPostProcessor owner = TestJwtFactory.ownerJwt(ORG_ID, "user_owner");
    JsonNode result =
        callTool(
            owner,
            openSession(owner),
            "get_invoice",
            "{\"invoiceId\":\"%s\"}".formatted(invoiceId));
    assertThat(result.at("/isError").asBoolean(false)).isFalse();
    JsonNode payload = resultPayload(result);
    assertThat(payload.at("/lines").isArray()).isTrue();
    assertThat(payload.at("/payments").isArray()).isTrue();
    // Small invoice: lines/payments well under the 50 cap, so not truncated.
    assertThat(payload.at("/truncated").asBoolean()).isFalse();
    assertThat(payload.at("/id").asString()).isEqualTo(invoiceId);
  }

  @Test
  void getUnbilledTimeFirmWideVsPerMatter() throws Exception {
    JwtRequestPostProcessor owner = TestJwtFactory.ownerJwt(ORG_ID, "user_owner");
    String session = openSession(owner);

    // Firm-wide: returns a paginated list (has "items").
    JsonNode firmWide = callTool(owner, session, "get_unbilled_time", "{\"currency\":\"ZAR\"}");
    assertThat(firmWide.at("/isError").asBoolean(false)).isFalse();
    assertThat(resultPayload(firmWide).has("items")).isTrue();

    // Per-matter: returns a single object keyed by projectId, not a page.
    JsonNode perMatter =
        callTool(owner, session, "get_unbilled_time", "{\"projectId\":\"%s\"}".formatted(matterId));
    assertThat(perMatter.at("/isError").asBoolean(false)).isFalse();
    JsonNode payload = resultPayload(perMatter);
    assertThat(payload.has("items")).isFalse();
    assertThat(payload.at("/projectId").asString()).isEqualTo(matterId);
  }
}
