package io.b2mash.b2b.b2bstrawman.mcp.tool;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import io.b2mash.b2b.b2bstrawman.TestcontainersConfiguration;
import io.b2mash.b2b.b2bstrawman.audit.AuditEvent;
import io.b2mash.b2b.b2bstrawman.audit.AuditEventRepository;
import io.b2mash.b2b.b2bstrawman.multitenancy.RequestScopes;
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
import org.springframework.data.domain.PageRequest;
import org.springframework.http.MediaType;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Phase 95 682B (ADR-409, §20.3.8): {@code list_trust_accounts} — every account in the fixed order,
 * closed accounts by default, masked numbers only (HB-10), gated and audited as its siblings.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ListTrustAccountsToolTest {

  private static final String NON_LEGAL_ORG_ID = "org_mcp682b_lta_nonlegal";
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
  @Autowired private AuditEventRepository auditEventRepository;

  private TestTrustFirm firm;
  private UUID primary;
  private UUID banking;
  private UUID investment;
  private UUID closed;

  @BeforeAll
  void setup() throws Exception {
    firm = TestTrustFirm.provision(mockMvc, provisioningService, fixture, "org_mcp682b_lta");
    enableMcp(firm.owner());
    primary = firm.account("Primary Trust", "GENERAL", null, "2026-01-01");
    banking = firm.account("Second Trust", "GENERAL", false, "2026-02-01");
    investment = firm.account("Firm Investments", "INVESTMENT", null, "2023-01-01");
    closed = firm.account("Old Trust", "GENERAL", false, "2022-01-01");
    firm.close(closed).andExpect(status().isOk());

    provisioningService.provisionTenant(NON_LEGAL_ORG_ID, "MCP 682B NonLegal Org", null);
    TestMemberHelper.syncMember(
        mockMvc, NON_LEGAL_ORG_ID, "user_lta_nl_owner", "lta_nl@test.com", "NL Owner", "owner");
    enableMcp(TestJwtFactory.ownerJwt(NON_LEGAL_ORG_ID, "user_lta_nl_owner"));
  }

  @Test
  void listsEveryAccount_closedIncludedByDefault_inTheFixedOrder() throws Exception {
    JsonNode result = call(firm.owner(), "{}");

    assertThat(result.at("/isError").asBoolean(false)).as("result %s", result).isFalse();
    JsonNode accounts = payload(result).at("/accounts");
    assertThat(ids(accounts))
        .containsExactly(
            primary.toString(), banking.toString(), investment.toString(), closed.toString());
    JsonNode old = row(accounts, closed);
    assertThat(old.at("/status").asString()).isEqualTo("CLOSED");
    assertThat(old.at("/closedDate").isNull()).isFalse();
    assertThat(row(accounts, primary).at("/closedDate").isNull()).isTrue();
    List<String> defaults = new ArrayList<>();
    accounts.forEach(
        a -> {
          if (a.at("/isDefault").asBoolean()) {
            defaults.add(a.at("/id").asString());
          }
        });
    assertThat(defaults).containsExactly(primary.toString());
    assertThat(row(accounts, primary).at("/isPrimary").asBoolean()).isTrue();
    assertThat(row(accounts, banking).at("/isPrimary").asBoolean()).isFalse();
    assertThat(row(accounts, banking).at("/openedDate").asString()).isEqualTo("2026-02-01");
  }

  /** HB-10: the last four digits only, never the full account number. */
  @Test
  void rowsCarryTheMaskedNumber_neverTheFullNumber() throws Exception {
    JsonNode result = call(firm.owner(), "{}");

    assertThat(result.toString()).doesNotContain(FULL_NUMBER);
    JsonNode accounts = payload(result).at("/accounts");
    accounts.forEach(a -> assertThat(a.at("/maskedNumber").asString()).isEqualTo("••••4821"));
    assertThat(row(accounts, primary).at("/type").asString()).isEqualTo("GENERAL");
    assertThat(row(accounts, primary).at("/section").asString())
        .isEqualTo("Section 86(2) trust banking account");
    assertThat(row(accounts, investment).at("/type").asString()).isEqualTo("INVESTMENT");
    assertThat(row(accounts, investment).at("/section").asString())
        .isEqualTo("Section 86(3) investment account");
    assertThat(row(accounts, primary).at("/name").asString()).isEqualTo("Primary Trust");
  }

  @Test
  void includeClosedFalse_omitsClosedAccounts() throws Exception {
    JsonNode result = call(firm.owner(), "{\"includeClosed\":false}");

    assertThat(result.at("/isError").asBoolean(false)).as("result %s", result).isFalse();
    assertThat(ids(payload(result).at("/accounts")))
        .containsExactly(primary.toString(), banking.toString(), investment.toString());
  }

  @Test
  void invokedIsAudited_withRowCount() throws Exception {
    call(firm.owner(), "{}");

    assertThat(events("mcp.tool.invoked"))
        .anySatisfy(
            e -> {
              assertThat(e.getDetails()).containsEntry("tool", "list_trust_accounts");
              assertThat(String.valueOf(e.getDetails().get("rowCount"))).isEqualTo("4");
            });
  }

  @Test
  void withoutViewTrust_isForbiddenAndAudited() throws Exception {
    String roleId =
        createCustomRole("mcp-682b-lta-deny", Set.of("MCP_ACCESS", "CUSTOMER_MANAGEMENT"));
    String memberId =
        TestMemberHelper.syncMember(
            mockMvc, firm.orgId(), "user_lta_deny", "lta_deny@test.com", "Lta Deny", "member");
    assignRole(memberId, roleId);

    JsonNode result = call(TestJwtFactory.memberJwt(firm.orgId(), "user_lta_deny"), "{}");

    assertThat(result.at("/isError").asBoolean()).as("result %s", result).isTrue();
    assertThat(payload(result).at("/error").asString()).isEqualTo("forbidden");
    assertThat(events("mcp.access.denied"))
        .anySatisfy(
            e -> {
              assertThat(e.getActorId()).isEqualTo(UUID.fromString(memberId));
              assertThat(e.getDetails()).containsEntry("tool", "list_trust_accounts");
              assertThat(e.getDetails()).containsEntry("deniedGate", "VIEW_TRUST");
            });
  }

  @Test
  void moduleOff_isModuleDisabled() throws Exception {
    JsonNode result = call(TestJwtFactory.ownerJwt(NON_LEGAL_ORG_ID, "user_lta_nl_owner"), "{}");

    assertThat(result.at("/isError").asBoolean()).as("result %s", result).isTrue();
    JsonNode payload = payload(result);
    assertThat(payload.at("/error").asString()).isEqualTo("module_disabled");
    assertThat(payload.at("/message").asString()).doesNotContain("Exception");
  }

  private static List<String> ids(JsonNode accounts) {
    List<String> ids = new ArrayList<>();
    accounts.forEach(a -> ids.add(a.at("/id").asString()));
    return ids;
  }

  private static JsonNode row(JsonNode accounts, UUID id) {
    for (JsonNode a : accounts) {
      if (id.toString().equals(a.at("/id").asString())) {
        return a;
      }
    }
    throw new AssertionError("no account " + id + " in " + accounts);
  }

  private List<AuditEvent> events(String eventType) {
    return ScopedValue.where(RequestScopes.TENANT_ID, firm.schema())
        .call(
            () ->
                auditEventRepository
                    .findByFilter(null, null, null, eventType, null, null, PageRequest.of(0, 200))
                    .getContent());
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

  private JsonNode call(JwtRequestPostProcessor jwt, String args) throws Exception {
    return callTool(jwt, openSession(jwt), "list_trust_accounts", args);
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
