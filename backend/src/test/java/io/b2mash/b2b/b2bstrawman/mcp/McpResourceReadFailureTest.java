package io.b2mash.b2b.b2bstrawman.mcp;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import io.b2mash.b2b.b2bstrawman.TestcontainersConfiguration;
import io.b2mash.b2b.b2bstrawman.audit.AuditEvent;
import io.b2mash.b2b.b2bstrawman.audit.AuditEventRepository;
import io.b2mash.b2b.b2bstrawman.customer.CustomerService;
import io.b2mash.b2b.b2bstrawman.integration.ai.profile.AiFirmProfileService;
import io.b2mash.b2b.b2bstrawman.multitenancy.RequestScopes;
import io.b2mash.b2b.b2bstrawman.provisioning.TenantProvisioningService;
import io.b2mash.b2b.b2bstrawman.testutil.TestJwtFactory;
import io.b2mash.b2b.b2bstrawman.testutil.TestMemberHelper;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.MediaType;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * FU-95-10b (red first), resources: when a resource body throws, Spring AI 2.0.0-M6's resource
 * callback rethrows an SDK {@code McpError} whose message is {@code "Error invoking resource
 * method: <method> in <bean class>. /nCause: <root-cause message>"}, and the SDK sends that message
 * (and the cause text as {@code data}) to the AI client as a JSON-RPC error. The {@link
 * McpFrontDoor} read guard now returns the generic {@code internal_error} JSON as the resource
 * contents and audits {@code mcp.tool.failed}. Real resources over the real {@code /mcp} transport;
 * the failure is injected into a collaborator with a database-style message carrying personal data
 * (a static resource and a templated one).
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class McpResourceReadFailureTest {

  private static final String ORG_ID = "org_mcp_resource_failure";
  private static final String ACCEPT = "application/json, text/event-stream";
  private static final String PII_FAILURE =
      "duplicate key value violates unique constraint \"customers_email_key\"  Detail: Key"
          + " (email)=(thandi.nkosi@example.co.za) already exists.";
  private static final Pattern REFERENCE = Pattern.compile("reference ([0-9a-f]{12})\\)");
  private static final String INITIALIZE_BODY =
      """
      {"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-06-18","capabilities":{},"clientInfo":{"name":"kazi-itest","version":"1.0.0"}}}""";
  private static final String INITIALIZED_NOTIFICATION_BODY =
      """
      {"jsonrpc":"2.0","method":"notifications/initialized"}""";

  @Autowired private MockMvc mockMvc;
  @Autowired private ObjectMapper objectMapper;
  @Autowired private TenantProvisioningService provisioningService;
  @Autowired private AuditEventRepository auditEventRepository;
  @MockitoSpyBean private AiFirmProfileService aiFirmProfileService;
  @MockitoSpyBean private CustomerService customerService;

  private String schema;
  private UUID ownerId;
  private JwtRequestPostProcessor owner;

  @BeforeAll
  void setup() throws Exception {
    schema =
        provisioningService.provisionTenant(ORG_ID, "MCP Resource Failure Org", null).schemaName();
    ownerId =
        UUID.fromString(
            TestMemberHelper.syncMember(
                mockMvc, ORG_ID, "user_rf_owner", "rf-owner@test.com", "Owner", "owner"));
    owner = TestJwtFactory.ownerJwt(ORG_ID, "user_rf_owner");
    mockMvc
        .perform(
            post("/api/integrations/mcp/enable")
                .with(owner)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"consentVersion\":\"popia-egress-v1\"}"))
        .andExpect(status().isNoContent());
  }

  @Test
  void aThrowingStaticResource_returnsTheSanitisedInternalError_andAuditsTheFailure()
      throws Exception {
    doThrow(new DataIntegrityViolationException(PII_FAILURE))
        .when(aiFirmProfileService)
        .getOrCreateProfile();

    assertSanitisedRead("kazi://firm-profile", "kazi://firm-profile");
  }

  @Test
  void aThrowingTemplatedResource_returnsTheSanitisedInternalError_andAuditsTheFailure()
      throws Exception {
    doThrow(new DataIntegrityViolationException(PII_FAILURE))
        .when(customerService)
        .getCustomer(any());

    assertSanitisedRead("kazi://client/" + UUID.randomUUID(), "kazi://client");
  }

  private void assertSanitisedRead(String uri, String auditName) throws Exception {
    JsonNode response = read(uri);

    assertThat(response.has("error")).as("JSON-RPC response %s", response).isFalse();
    JsonNode contents = response.at("/result/contents");
    assertThat(contents.size()).as("response %s", response).isEqualTo(1);
    assertThat(contents.at("/0/uri").asString()).isEqualTo(uri);
    String text = contents.at("/0/text").asString();
    assertThat(text)
        .doesNotContain("thandi")
        .doesNotContain("customers_email_key")
        .doesNotContain("Error invoking")
        .doesNotContain("io.b2mash")
        .doesNotContain("Exception");
    JsonNode payload = objectMapper.readTree(text);
    assertThat(payload.propertyNames()).containsExactlyInAnyOrder("error", "message");
    assertThat(payload.at("/error").asString()).isEqualTo("internal_error");
    Matcher m = REFERENCE.matcher(payload.at("/message").asString());
    assertThat(m.find()).as("message carries a reference: %s", text).isTrue();
    String reference = m.group(1);

    List<AuditEvent> matching =
        failedRows().stream()
            .filter(e -> reference.equals(e.getDetails().get("reference")))
            .toList();
    assertThat(matching).as("mcp.tool.failed row with reference %s", reference).hasSize(1);
    assertThat(matching.getFirst().getDetails())
        .containsEntry("tool", auditName)
        // Spring AI rethrows the body's exception as the SDK's McpError (no cause attached), so
        // that wrapper is the class the front door sees.
        .containsEntry("errorClass", "McpError")
        // actor_name is added by the audit service itself; no exception text is ever stored.
        .containsOnlyKeys("tool", "reference", "errorClass", "actor_name");
    assertThat(matching.getFirst().getDetails().toString()).doesNotContain("thandi");
  }

  private List<AuditEvent> failedRows() {
    List<AuditEvent> rows = new ArrayList<>();
    ScopedValue.where(RequestScopes.TENANT_ID, schema)
        .run(
            () ->
                rows.addAll(
                    auditEventRepository
                        .findByFilter(
                            null,
                            null,
                            ownerId,
                            "mcp.tool.failed",
                            null,
                            null,
                            PageRequest.of(0, 500))
                        .getContent()));
    return rows.stream().filter(e -> "mcp.tool.failed".equals(e.getEventType())).toList();
  }

  private JsonNode read(String uri) throws Exception {
    String sessionId = openSession();
    String body =
        """
        {"jsonrpc":"2.0","id":42,"method":"resources/read","params":{"uri":"%s"}}"""
            .formatted(uri);
    String raw = mcpCall(body, sessionId).getResponse().getContentAsString();
    String json =
        raw.lines()
            .filter(l -> l.startsWith("data:"))
            .map(l -> l.substring(5).trim())
            .reduce((first, last) -> last)
            .orElse(raw.trim());
    return objectMapper.readTree(json);
  }

  private MvcResult mcpCall(String body, String sessionId) throws Exception {
    var builder =
        post("/mcp")
            .with(owner)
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

  private String openSession() throws Exception {
    MvcResult init = mcpCall(INITIALIZE_BODY, null);
    String sessionId = init.getResponse().getHeader("Mcp-Session-Id");
    mcpCall(INITIALIZED_NOTIFICATION_BODY, sessionId);
    return sessionId;
  }
}
