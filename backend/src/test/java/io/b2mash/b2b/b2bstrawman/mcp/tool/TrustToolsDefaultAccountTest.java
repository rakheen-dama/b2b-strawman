package io.b2mash.b2b.b2bstrawman.mcp.tool;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import io.b2mash.b2b.b2bstrawman.TestcontainersConfiguration;
import io.b2mash.b2b.b2bstrawman.provisioning.TenantProvisioningService;
import io.b2mash.b2b.b2bstrawman.testutil.TestJwtFactory;
import io.b2mash.b2b.b2bstrawman.testutil.TestMemberHelper;
import io.b2mash.b2b.b2bstrawman.testutil.TestTrustFirm;
import io.b2mash.b2b.b2bstrawman.testutil.TrustBooksFixture;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Phase 95 682B (FD-13, ADR-409, §20.3.8, §20.6.3): {@code get_trust_balance} and {@code
 * list_trust_transactions} without a trust account id — the firm's default trust banking account,
 * stated in {@code accountUsed}; a client's balance across every account; closed and investment ids
 * served; no open banking account, another firm's id, no capability and module off answered
 * cleanly.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class TrustToolsDefaultAccountTest {

  private static final String NON_LEGAL_ORG_ID = "org_mcp682b_dflt_nonlegal";
  private static final String FULL_NUMBER = "62000004821";
  private static final String ACCEPT = "application/json, text/event-stream";
  private static final String INITIALIZE_BODY =
      """
      {"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-06-18","capabilities":{},"clientInfo":{"name":"kazi-itest","version":"1.0.0"}}}""";
  private static final String INITIALIZED_NOTIFICATION_BODY =
      """
      {"jsonrpc":"2.0","method":"notifications/initialized"}""";

  @Autowired private MockMvc mockMvc;
  @Autowired private ObjectMapper objectMapper;
  @Autowired private TenantProvisioningService provisioningService;
  @Autowired private TrustBooksFixture fixture;

  // The firm: primary A, banking B (opened later), closed C, investment I (opened first)
  private TestTrustFirm firm;
  private UUID accountA;
  private UUID accountB;
  private UUID closedC;
  private UUID investmentI;
  private UUID client;

  // A firm with no open banking account: only an investment account and a closed one
  private TestTrustFirm noBanking;
  private UUID noBankingInvestment;
  private UUID noBankingClient;

  @BeforeAll
  void setup() throws Exception {
    firm = TestTrustFirm.provision(mockMvc, provisioningService, fixture, "org_mcp682b_dflt");
    enableMcp(firm.owner());
    investmentI = firm.account("I", "INVESTMENT", null, "2023-01-01");
    accountA = firm.account("A", "GENERAL", null, "2026-01-01");
    accountB = firm.account("B", "GENERAL", false, "2026-02-01");
    closedC = firm.account("C", "GENERAL", false, "2025-01-01");
    firm.close(closedC).andExpect(status().isOk());
    var books = fixture.tenant(firm.schema(), firm.orgId(), firm.ownerId());
    var c = books.newClient("Default");
    client = c.id();
    books.deposit(accountA, c, "100.00");
    books.deposit(accountB, c, "250.00");

    noBanking = TestTrustFirm.provision(mockMvc, provisioningService, fixture, "org_mcp682b_none");
    enableMcp(noBanking.owner());
    noBankingInvestment = noBanking.account("Only investment", "INVESTMENT", null);
    var gone = noBanking.account("Closed banking", "GENERAL", null);
    noBanking.close(gone).andExpect(status().isOk());
    noBankingClient =
        fixture
            .tenant(noBanking.schema(), noBanking.orgId(), noBanking.ownerId())
            .newClient("No banking")
            .id();

    provisioningService.provisionTenant(NON_LEGAL_ORG_ID, "MCP 682B Default NonLegal", null);
    TestMemberHelper.syncMember(
        mockMvc, NON_LEGAL_ORG_ID, "user_dflt_nl_owner", "dflt_nl@test.com", "NL Owner", "owner");
    enableMcp(TestJwtFactory.ownerJwt(NON_LEGAL_ORG_ID, "user_dflt_nl_owner"));
  }

  @Test
  void default_balanceAndHistoryUseTheDefault_andSaySo() throws Exception {
    JsonNode balanceResult = call(firm.owner(), "get_trust_balance", "{}");
    assertThat(balanceResult.at("/isError").asBoolean(false))
        .as("result %s", balanceResult)
        .isFalse();
    assertThat(balanceResult.toString()).doesNotContain(FULL_NUMBER);
    JsonNode balance = payload(balanceResult);
    assertThat(balance.at("/trustAccountId").asString()).isEqualTo(accountA.toString());
    assertThat(balance.at("/cashbookMinor").asLong()).isEqualTo(10_000L);
    assertAccountUsed(balance.at("/accountUsed"), accountA, "A", "ACTIVE", true);
    assertThat(balance.at("/accounts").isNull()).isTrue();

    JsonNode historyResult =
        call(firm.owner(), "list_trust_transactions", "{\"customerId\":\"%s\"}".formatted(client));
    assertThat(historyResult.at("/isError").asBoolean(false))
        .as("result %s", historyResult)
        .isFalse();
    assertThat(historyResult.toString()).doesNotContain(FULL_NUMBER);
    JsonNode history = payload(historyResult);
    assertThat(history.at("/items")).hasSize(1);
    assertThat(history.at("/items/0/amountMinor").asLong()).isEqualTo(10_000L);
    assertThat(history.at("/page").asInt()).isZero();
    assertThat(history.at("/size").asInt()).isEqualTo(50);
    assertAccountUsed(history.at("/accountUsed"), accountA, "A", "ACTIVE", true);
    assertThat(texts(history.at("/clientAccountIds")))
        .containsExactly(accountA.toString(), accountB.toString());
  }

  /** §20.6.3: a CLOSED id is served, with status CLOSED in the result. */
  @Test
  void closedAccountId_isServed_andFlagged() throws Exception {
    JsonNode balance =
        call(firm.owner(), "get_trust_balance", "{\"trustAccountId\":\"%s\"}".formatted(closedC));
    assertThat(balance.at("/isError").asBoolean(false)).as("result %s", balance).isFalse();
    assertAccountUsed(payload(balance).at("/accountUsed"), closedC, "C", "CLOSED", false);

    JsonNode history =
        call(
            firm.owner(),
            "list_trust_transactions",
            "{\"customerId\":\"%s\",\"trustAccountId\":\"%s\"}".formatted(client, closedC));
    assertThat(history.at("/isError").asBoolean(false)).as("result %s", history).isFalse();
    assertAccountUsed(payload(history).at("/accountUsed"), closedC, "C", "CLOSED", false);
    assertThat(payload(history).at("/items")).isEmpty();
  }

  /** The investment account was opened first, yet the default is a banking account. */
  @Test
  void investmentAccountId_isServed_andNeverTheDefault() throws Exception {
    JsonNode defaulted = payload(call(firm.owner(), "get_trust_balance", "{}"));
    assertThat(defaulted.at("/accountUsed/id").asString()).isEqualTo(accountA.toString());

    JsonNode result =
        call(
            firm.owner(),
            "get_trust_balance",
            "{\"trustAccountId\":\"%s\"}".formatted(investmentI));
    assertThat(result.at("/isError").asBoolean(false)).as("result %s", result).isFalse();
    assertAccountUsed(payload(result).at("/accountUsed"), investmentI, "I", "ACTIVE", false);
    assertThat(payload(result).at("/trustAccountId").asString()).isEqualTo(investmentI.toString());
  }

  /** FD-13 / X2: one row per account, the totals the sum of the rows. */
  @Test
  void clientOnTwoAccounts_isAnsweredAcrossAccounts() throws Exception {
    JsonNode result =
        call(firm.owner(), "get_trust_balance", "{\"customerId\":\"%s\"}".formatted(client));

    assertThat(result.at("/isError").asBoolean(false)).as("result %s", result).isFalse();
    assertThat(result.toString()).doesNotContain(FULL_NUMBER);
    JsonNode balance = payload(result);
    assertThat(balance.at("/trustAccountId").isNull()).isTrue();
    assertThat(balance.at("/accountUsed").isNull()).isTrue();
    assertThat(balance.at("/customerId").asString()).isEqualTo(client.toString());
    JsonNode rows = balance.at("/accounts");
    assertThat(rows).hasSize(2);
    JsonNode rowA = row(rows, accountA);
    assertThat(rowA.at("/name").asString()).isEqualTo("A");
    assertThat(rowA.at("/maskedNumber").asString()).isEqualTo("••••4821");
    assertThat(rowA.at("/balanceMinor").asLong()).isEqualTo(10_000L);
    assertThat(rowA.at("/investedMinor").asLong()).isZero();
    JsonNode rowB = row(rows, accountB);
    assertThat(rowB.at("/name").asString()).isEqualTo("B");
    assertThat(rowB.at("/balanceMinor").asLong()).isEqualTo(25_000L);
    long sum = 0;
    for (JsonNode r : rows) {
      sum += r.at("/balanceMinor").asLong();
    }
    assertThat(balance.at("/balanceMinor").asLong()).isEqualTo(35_000L).isEqualTo(sum);
    assertThat(balance.at("/investedMinor").asLong()).isZero();
    assertThat(balance.at("/currency").asString()).isNotBlank();
  }

  @Test
  void noOpenBankingAccount_omittedIdIsNotFound() throws Exception {
    assertNoOpenBankingAccount(call(noBanking.owner(), "get_trust_balance", "{}"));
    assertNoOpenBankingAccount(
        call(
            noBanking.owner(),
            "list_trust_transactions",
            "{\"customerId\":\"%s\"}".formatted(noBankingClient)));

    // the client's balance across every account needs no default
    JsonNode acrossAccounts =
        call(
            noBanking.owner(),
            "get_trust_balance",
            "{\"customerId\":\"%s\"}".formatted(noBankingClient));
    assertThat(acrossAccounts.at("/isError").asBoolean(false))
        .as("result %s", acrossAccounts)
        .isFalse();
    assertThat(payload(acrossAccounts).at("/accounts")).isEmpty();
    assertThat(payload(acrossAccounts).at("/balanceMinor").asLong()).isZero();
  }

  /** HB-11: another firm's account or client id is not found, without saying which. */
  @Test
  void anotherFirmsAccountId_isNotFound() throws Exception {
    assertNotFound(
        call(
            firm.owner(),
            "get_trust_balance",
            "{\"trustAccountId\":\"%s\"}".formatted(noBankingInvestment)),
        "No trust account found for that id, or you do not have access.");
    assertNotFound(
        call(
            firm.owner(),
            "get_trust_balance",
            "{\"trustAccountId\":\"%s\",\"customerId\":\"%s\"}"
                .formatted(noBankingInvestment, client)),
        "No trust account or client found for that id, or you do not have access.");
    assertNotFound(
        call(
            firm.owner(),
            "list_trust_transactions",
            "{\"customerId\":\"%s\",\"trustAccountId\":\"%s\"}"
                .formatted(client, noBankingInvestment)),
        "No trust account found for that id, or you do not have access.");
    assertNotFound(
        call(
            firm.owner(),
            "get_trust_balance",
            "{\"customerId\":\"%s\"}".formatted(noBankingClient)),
        "No client found for that id, or you do not have access.");
  }

  /** D-207 characterisation: another firm's client on a real account is an empty page, as today. */
  @Test
  void anotherFirmsClient_onARealAccount_isAnEmptyPage_asToday() throws Exception {
    JsonNode result =
        call(
            firm.owner(),
            "list_trust_transactions",
            "{\"customerId\":\"%s\",\"trustAccountId\":\"%s\"}"
                .formatted(noBankingClient, accountA));

    assertThat(result.at("/isError").asBoolean(false)).as("result %s", result).isFalse();
    JsonNode page = payload(result);
    assertThat(page.at("/items")).isEmpty();
    assertThat(page.at("/total").asLong()).isZero();
    assertThat(page.at("/clientAccountIds")).isEmpty();
  }

  /** The capability is checked before any default is looked up. */
  @Test
  void withoutViewTrust_isForbidden() throws Exception {
    String roleId =
        createCustomRole("mcp-682b-dflt-deny", Set.of("MCP_ACCESS", "CUSTOMER_MANAGEMENT"));
    String memberId =
        TestMemberHelper.syncMember(
            mockMvc, firm.orgId(), "user_dflt_deny", "dflt_deny@test.com", "Dflt Deny", "member");
    assignRole(memberId, roleId);
    JwtRequestPostProcessor member = TestJwtFactory.memberJwt(firm.orgId(), "user_dflt_deny");

    assertError(call(member, "get_trust_balance", "{}"), "forbidden");
    assertError(
        call(member, "list_trust_transactions", "{\"customerId\":\"%s\"}".formatted(client)),
        "forbidden");
  }

  /** The module guard runs before any default: module_disabled, never "No open …". */
  @Test
  void moduleOff_isModuleDisabled_beforeAnyDefault() throws Exception {
    JwtRequestPostProcessor owner = TestJwtFactory.ownerJwt(NON_LEGAL_ORG_ID, "user_dflt_nl_owner");

    assertError(call(owner, "get_trust_balance", "{}"), "module_disabled");
    assertError(
        call(owner, "get_trust_balance", "{\"customerId\":\"%s\"}".formatted(UUID.randomUUID())),
        "module_disabled");
    assertError(
        call(
            owner,
            "list_trust_transactions",
            "{\"customerId\":\"%s\"}".formatted(UUID.randomUUID())),
        "module_disabled");
  }

  // ---- assertions -----------------------------------------------------------

  private static void assertAccountUsed(
      JsonNode used, UUID id, String name, String status, boolean defaulted) {
    assertThat(used.at("/id").asString()).as("accountUsed %s", used).isEqualTo(id.toString());
    assertThat(used.at("/name").asString()).isEqualTo(name);
    assertThat(used.at("/maskedNumber").asString()).isEqualTo("••••4821");
    assertThat(used.at("/status").asString()).isEqualTo(status);
    assertThat(used.at("/defaulted").asBoolean()).isEqualTo(defaulted);
  }

  private void assertNoOpenBankingAccount(JsonNode result) {
    assertThat(result.at("/isError").asBoolean(false)).as("result %s", result).isTrue();
    JsonNode payload = payload(result);
    assertThat(payload.at("/error").asString()).isEqualTo("not_found");
    assertThat(payload.at("/message").asString()).isEqualTo("No open trust banking account");
  }

  private void assertNotFound(JsonNode result, String message) {
    assertError(result, "not_found");
    assertThat(payload(result).at("/message").asString()).isEqualTo(message);
  }

  private void assertError(JsonNode result, String error) {
    assertThat(result.at("/isError").asBoolean(false)).as("result %s", result).isTrue();
    assertThat(payload(result).at("/error").asString()).isEqualTo(error);
    assertThat(payload(result).at("/message").asString()).doesNotContain("Exception");
  }

  private static JsonNode row(JsonNode rows, UUID id) {
    for (JsonNode r : rows) {
      if (id.toString().equals(r.at("/trustAccountId").asString())) {
        return r;
      }
    }
    throw new AssertionError("no row for " + id + " in " + rows);
  }

  private static List<String> texts(JsonNode array) {
    List<String> out = new ArrayList<>();
    array.forEach(n -> out.add(n.asString()));
    return out;
  }

  // ---- JSON-RPC harness (as CatalogueBatch2TrustBillingTest) ---------------

  private void enableMcp(JwtRequestPostProcessor owner) throws Exception {
    mockMvc
        .perform(
            post("/api/integrations/mcp/enable")
                .with(owner)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"consentVersion\":\"popia-egress-v1\"}"))
        .andExpect(status().isNoContent());
  }

  private JsonNode call(JwtRequestPostProcessor jwt, String tool, String args) throws Exception {
    return callTool(jwt, openSession(jwt), tool, args);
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
                    .with(firm.owner())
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
                .with(firm.owner())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"orgRoleId\":\"%s\",\"capabilityOverrides\":[]}".formatted(roleId)))
        .andExpect(status().isOk());
  }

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

  private JsonNode payload(JsonNode result) {
    return objectMapper.readTree(result.at("/content/0/text").asString());
  }
}
