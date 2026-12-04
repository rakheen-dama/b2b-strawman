package io.b2mash.b2b.b2bstrawman.mcp.tool;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import io.b2mash.b2b.b2bstrawman.TestcontainersConfiguration;
import io.b2mash.b2b.b2bstrawman.mcp.McpEnablementService;
import io.b2mash.b2b.b2bstrawman.multitenancy.OrgSchemaMappingRepository;
import io.b2mash.b2b.b2bstrawman.multitenancy.RequestScopes;
import io.b2mash.b2b.b2bstrawman.provisioning.TenantProvisioningService;
import io.b2mash.b2b.b2bstrawman.testutil.TestEntityHelper;
import io.b2mash.b2b.b2bstrawman.testutil.TestJwtFactory;
import io.b2mash.b2b.b2bstrawman.testutil.TestMemberHelper;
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
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * F-682B-1 (red first): {@code get_matter_activity} and {@code get_audit_events} unboxed their
 * optional {@code page}/{@code size} params, so a call that omitted either answered {@code
 * isError:true} "Error invoking method: …" (a null-pointer text leaked to the AI client) instead of
 * the first page at the default size. Same fix as 682B AU-1 on {@code list_trust_transactions}
 * ({@link TrustToolsPagingTest}). Drives the real {@code /mcp} JSON-RPC transport as the owner, who
 * holds {@code MCP_ACCESS} and {@code TEAM_OVERSIGHT}.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class McpOptionalPagingParamsTest {

  private static final String ORG_ID = "org_mcp_optional_paging";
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
  @Autowired private OrgSchemaMappingRepository orgSchemaMappingRepository;
  @Autowired private McpEnablementService enablementService;
  @Autowired private TransactionTemplate transactionTemplate;

  private JwtRequestPostProcessor owner;
  private String matterId;

  @BeforeAll
  void setup() throws Exception {
    provisioningService.provisionTenant(ORG_ID, "MCP Optional Paging Org", null);
    UUID ownerMemberId =
        UUID.fromString(
            TestMemberHelper.syncMember(
                mockMvc, ORG_ID, "user_paging_owner", "paging-owner@test.com", "Owner", "owner"));
    String tenantSchema =
        orgSchemaMappingRepository.findByClerkOrgId(ORG_ID).orElseThrow().getSchemaName();
    ScopedValue.where(RequestScopes.TENANT_ID, tenantSchema)
        .where(RequestScopes.ORG_ID, ORG_ID)
        .where(RequestScopes.MEMBER_ID, ownerMemberId)
        .where(RequestScopes.ORG_ROLE, "owner")
        .run(
            () ->
                transactionTemplate.executeWithoutResult(
                    tx -> enablementService.enable("popia-egress-v1")));

    owner = TestJwtFactory.ownerJwt(ORG_ID, "user_paging_owner");
    matterId = TestEntityHelper.createProject(mockMvc, owner, "Paging Matter");
  }

  // ---- get_matter_activity ----------------------------------------------------

  @Test
  void matterActivity_withoutPageOrSize_returnsTheFirstPageOfFifty() throws Exception {
    assertFirstPage(
        call("get_matter_activity", "{\"projectId\":\"%s\"}".formatted(matterId)), 0, 50);
  }

  @Test
  void matterActivity_withoutPage_returnsTheFirstPage() throws Exception {
    assertFirstPage(
        call("get_matter_activity", "{\"projectId\":\"%s\",\"size\":10}".formatted(matterId)),
        0,
        10);
  }

  @Test
  void matterActivity_withoutSize_usesTheDefaultSize() throws Exception {
    assertFirstPage(
        call("get_matter_activity", "{\"projectId\":\"%s\",\"page\":0}".formatted(matterId)),
        0,
        50);
  }

  // ---- get_audit_events -------------------------------------------------------

  @Test
  void auditEvents_withoutPageOrSize_returnsTheFirstPageOfFifty() throws Exception {
    assertFirstPage(call("get_audit_events", "{}"), 0, 50);
  }

  @Test
  void auditEvents_withoutPage_returnsTheFirstPage() throws Exception {
    assertFirstPage(call("get_audit_events", "{\"size\":10}"), 0, 10);
  }

  @Test
  void auditEvents_withoutSize_usesTheDefaultSize() throws Exception {
    assertFirstPage(call("get_audit_events", "{\"page\":0}"), 0, 50);
  }

  private void assertFirstPage(JsonNode result, int expectedPage, int expectedSize) {
    assertThat(result.at("/isError").asBoolean(false)).as("result %s", result).isFalse();
    String text = result.at("/content/0/text").asString();
    assertThat(text).doesNotContain("Error invoking method");
    JsonNode payload = objectMapper.readTree(text);
    assertThat(payload.at("/page").asInt()).isEqualTo(expectedPage);
    assertThat(payload.at("/size").asInt()).isEqualTo(expectedSize);
    assertThat(payload.at("/items").isArray()).as("payload %s", payload).isTrue();
  }

  // ---- JSON-RPC harness (as TrustToolsPagingTest) -----------------------------

  private JsonNode call(String tool, String args) throws Exception {
    return callTool(owner, openSession(owner), tool, args);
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
    return parseRpc(res.getResponse().getContentAsString()).at("/result");
  }
}
