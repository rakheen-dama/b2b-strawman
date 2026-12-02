package io.b2mash.b2b.b2bstrawman.mcp.tool;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import io.b2mash.b2b.b2bstrawman.TestcontainersConfiguration;
import io.b2mash.b2b.b2bstrawman.provisioning.TenantProvisioningService;
import io.b2mash.b2b.b2bstrawman.testutil.TestTrustFirm;
import io.b2mash.b2b.b2bstrawman.testutil.TrustBooksFixture;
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
 * Phase 95 682B, AU-1 (red first): {@code list_trust_transactions} with {@code page} or {@code
 * size} omitted answered "Error invoking method" (an unboxed null), and another firm's or an
 * unknown trust account id answered an empty page instead of {@code not_found}.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class TrustToolsPagingTest {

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

  private TestTrustFirm firm;
  private UUID account;
  private UUID client;
  private UUID otherFirmsAccount;

  @BeforeAll
  void setup() throws Exception {
    firm = TestTrustFirm.provision(mockMvc, provisioningService, fixture, "org_mcp682b_paging");
    enableMcp(firm);
    account = firm.account("Paging Trust", "GENERAL", null);
    var books = fixture.tenant(firm.schema(), firm.orgId(), firm.ownerId());
    var c = books.newClient("Paging");
    client = c.id();
    books.deposit(account, c, "100.00");

    var otherFirm =
        TestTrustFirm.provision(mockMvc, provisioningService, fixture, "org_mcp682b_paging_other");
    otherFirmsAccount = otherFirm.account("Other Firm Trust", "GENERAL", null);
  }

  @Test
  void withoutPage_returnsTheFirstPage() throws Exception {
    JsonNode result =
        call(
            "{\"customerId\":\"%s\",\"trustAccountId\":\"%s\",\"size\":50}"
                .formatted(client, account));

    assertThat(result.at("/isError").asBoolean(false)).as("result %s", result).isFalse();
    JsonNode payload = payload(result);
    assertThat(payload.at("/page").asInt()).isZero();
    assertThat(payload.at("/items")).hasSize(1);
    assertThat(payload.at("/total").asLong()).isEqualTo(1L);
  }

  @Test
  void withoutPageOrSize_returnsTheFirstPageOfFifty() throws Exception {
    JsonNode result =
        call("{\"customerId\":\"%s\",\"trustAccountId\":\"%s\"}".formatted(client, account));

    assertThat(result.at("/isError").asBoolean(false)).as("result %s", result).isFalse();
    JsonNode payload = payload(result);
    assertThat(payload.at("/page").asInt()).isZero();
    assertThat(payload.at("/size").asInt()).isEqualTo(50);
  }

  /** HB-11: another firm's account id is not this firm's account. */
  @Test
  void anotherFirmsAccountId_isNotFound() throws Exception {
    assertNotFound(
        call(
            "{\"customerId\":\"%s\",\"trustAccountId\":\"%s\",\"page\":0,\"size\":50}"
                .formatted(client, otherFirmsAccount)));
  }

  @Test
  void unknownAccountId_isNotFound() throws Exception {
    assertNotFound(
        call(
            "{\"customerId\":\"%s\",\"trustAccountId\":\"%s\",\"page\":0,\"size\":50}"
                .formatted(client, UUID.randomUUID())));
  }

  private void assertNotFound(JsonNode result) {
    assertThat(result.at("/isError").asBoolean(false)).as("result %s", result).isTrue();
    JsonNode payload = payload(result);
    assertThat(payload.at("/error").asString()).isEqualTo("not_found");
    assertThat(payload.at("/message").asString())
        .isEqualTo("No trust account found for that id, or you do not have access.");
  }

  // ---- JSON-RPC harness (as CatalogueBatch2TrustBillingTest) ---------------

  private void enableMcp(TestTrustFirm f) throws Exception {
    mockMvc
        .perform(
            post("/api/integrations/mcp/enable")
                .with(f.owner())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"consentVersion\":\"popia-egress-v1\"}"))
        .andExpect(status().isNoContent());
  }

  private JsonNode call(String args) throws Exception {
    JwtRequestPostProcessor owner = firm.owner();
    return callTool(owner, openSession(owner), "list_trust_transactions", args);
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

  private JsonNode payload(JsonNode result) {
    return objectMapper.readTree(result.at("/content/0/text").asString());
  }
}
