package io.b2mash.b2b.b2bstrawman.mcp;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import io.b2mash.b2b.b2bstrawman.TestcontainersConfiguration;
import io.b2mash.b2b.b2bstrawman.audit.AuditEvent;
import io.b2mash.b2b.b2bstrawman.audit.AuditEventRepository;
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
import org.springframework.data.domain.PageRequest;
import org.springframework.http.MediaType;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * FU-95-10b (red first): an unexpected tool failure used to reach the AI client verbatim. Spring AI
 * 2.0.0-M6's annotated-tool callback turns a thrown exception into {@code isError:true} with {@code
 * "Error invoking method: <method>\n<exception message>"} (and an argument it cannot convert into
 * {@code "Conversion from JSON to <type> failed\n<Jackson detail>"}), and nothing was audited. The
 * {@link McpFrontDoor} sanitiser now replaces any non-house error result with a generic {@code
 * internal_error} carrying a reference, and writes an {@code mcp.tool.failed} audit row with the
 * same reference. Drives real catalogue tools over the real {@code /mcp} JSON-RPC transport as the
 * owner (holds {@code MCP_ACCESS}); the denial case uses a plain Member (no {@code MCP_ACCESS}).
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class McpUnexpectedToolErrorTest {

  private static final String ORG_ID = "org_mcp_unexpected_error";
  private static final String ACCEPT = "application/json, text/event-stream";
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

  private String schema;
  private UUID ownerId;
  private UUID memberId;
  private JwtRequestPostProcessor owner;
  private JwtRequestPostProcessor member;

  @BeforeAll
  void setup() throws Exception {
    schema =
        provisioningService.provisionTenant(ORG_ID, "MCP Unexpected Error Org", null).schemaName();
    ownerId =
        UUID.fromString(
            TestMemberHelper.syncMember(
                mockMvc, ORG_ID, "user_ue_owner", "ue-owner@test.com", "Owner", "owner"));
    memberId =
        UUID.fromString(
            TestMemberHelper.syncMember(
                mockMvc, ORG_ID, "user_ue_member", "ue-member@test.com", "Member", "member"));
    owner = TestJwtFactory.ownerJwt(ORG_ID, "user_ue_owner");
    member = TestJwtFactory.memberJwt(ORG_ID, "user_ue_member");
    mockMvc
        .perform(
            post("/api/integrations/mcp/enable")
                .with(owner)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"consentVersion\":\"popia-egress-v1\"}"))
        .andExpect(status().isNoContent());
  }

  // ---- a tool method that throws (ProblemDetail text, rolled-back service tx) ----

  @Test
  void aThrowingTool_returnsTheSanitisedInternalError_andAuditsTheFailure() throws Exception {
    // ProjectService.listProjects (@Transactional) throws InvalidStateException for an unknown
    // status; Spring AI used to return "Error invoking method: listMatters\n400 BAD_REQUEST,
    // ProblemDetail[... detail='Invalid matter status: 'BOGUS'. Valid values: [...]']".
    JsonNode result = call(owner, "list_matters", "{\"status\":\"BOGUS\"}");

    String reference = assertSanitised(result, "BOGUS", "Invalid matter status", "ProblemDetail");
    // The service transaction rolled back; the audit row is written after, in its own transaction.
    assertFailedRow(ownerId, "list_matters", reference);
  }

  // ---- an argument Spring AI cannot convert (Jackson text, no method call) ----

  @Test
  void anUnconvertibleArgument_returnsTheSanitisedInternalError_andAuditsTheFailure()
      throws Exception {
    JsonNode result = call(owner, "get_matter", "{\"id\":\"not-a-uuid\"}");

    String reference = assertSanitised(result, "not-a-uuid", "java.util.UUID", "Conversion from");
    assertFailedRow(ownerId, "get_matter", reference);
  }

  // ---- pass-through: house errors and successes are untouched ------------------

  @Test
  void aHouseError_passesThroughUntouched_andIsNotAFailure() throws Exception {
    long before = failedRows(ownerId).size();

    JsonNode result = call(owner, "get_matter", "{\"id\":\"%s\"}".formatted(UUID.randomUUID()));

    assertThat(result.at("/isError").asBoolean(false)).isTrue();
    assertThat(result.at("/content").size()).isEqualTo(1);
    assertThat(result.at("/content/0/text").asString())
        .isEqualTo(
            "{\"error\":\"not_found\",\"message\":\"No matter found for that id, or you do not"
                + " have access.\"}");
    assertThat(failedRows(ownerId)).hasSize((int) before);
  }

  @Test
  void aSuccessfulCall_passesThroughUntouched() throws Exception {
    JsonNode result = call(owner, "list_matters", "{}");

    assertThat(result.at("/isError").asBoolean(false)).as("result %s", result).isFalse();
    assertThat(
            objectMapper.readTree(result.at("/content/0/text").asString()).at("/items").isArray())
        .isTrue();
  }

  // ---- denial is unchanged: forbidden + mcp.access.denied, never mcp.tool.failed ----

  @Test
  void aDeniedCall_isStillForbidden_andAuditedAsADenialNotAFailure() throws Exception {
    JsonNode result = call(member, "list_matters", "{\"status\":\"BOGUS\"}");

    assertThat(result.at("/isError").asBoolean(false)).isTrue();
    assertThat(
            objectMapper.readTree(result.at("/content/0/text").asString()).at("/error").asString())
        .isEqualTo("forbidden");
    assertThat(
            rows(memberId, "mcp.access.denied").stream()
                .map(AuditEvent::getDetails)
                .filter(
                    d ->
                        "list_matters".equals(d.get("tool"))
                            && McpFrontDoor.CAPABILITY.equals(d.get("deniedGate"))))
        .isNotEmpty();
    assertThat(failedRows(memberId)).isEmpty();
  }

  // ---- assertions --------------------------------------------------------------

  /** Asserts the generic internal_error shape and that nothing of the original text leaked. */
  private String assertSanitised(JsonNode result, String... originalFragments) {
    assertThat(result.at("/isError").asBoolean(false)).as("result %s", result).isTrue();
    assertThat(result.at("/content").size()).as("result %s", result).isEqualTo(1);
    String text = result.at("/content/0/text").asString();
    assertThat(text)
        .doesNotContain("Error invoking method")
        .doesNotContain("Exception")
        .doesNotContain("io.b2mash")
        .doesNotContain("java.");
    for (String fragment : originalFragments) {
      assertThat(text).doesNotContain(fragment);
    }
    JsonNode payload = objectMapper.readTree(text);
    assertThat(payload.propertyNames()).containsExactlyInAnyOrder("error", "message");
    assertThat(payload.at("/error").asString()).isEqualTo("internal_error");
    Matcher m = REFERENCE.matcher(payload.at("/message").asString());
    assertThat(m.find()).as("message carries a reference: %s", text).isTrue();
    return m.group(1);
  }

  private void assertFailedRow(UUID actor, String tool, String reference) {
    List<AuditEvent> matching =
        failedRows(actor).stream()
            .filter(e -> reference.equals(e.getDetails().get("reference")))
            .toList();
    assertThat(matching).as("mcp.tool.failed row with reference %s", reference).hasSize(1);
    AuditEvent row = matching.getFirst();
    assertThat(row.getEntityType()).isEqualTo("mcp_tool");
    assertThat(row.getEntityId()).isEqualTo(actor);
    assertThat(row.getDetails())
        .containsEntry("tool", tool)
        .containsEntry("errorClass", "unrecognised_error_result")
        // actor_name is added by the audit service itself; no exception text is ever stored.
        .containsOnlyKeys("tool", "reference", "errorClass", "actor_name");
  }

  private List<AuditEvent> failedRows(UUID actor) {
    return rows(actor, "mcp.tool.failed");
  }

  private List<AuditEvent> rows(UUID actor, String eventType) {
    List<AuditEvent> rows = new ArrayList<>();
    ScopedValue.where(RequestScopes.TENANT_ID, schema)
        .run(
            () ->
                rows.addAll(
                    auditEventRepository
                        .findByFilter(
                            null, null, actor, eventType, null, null, PageRequest.of(0, 500))
                        .getContent()));
    return rows.stream().filter(e -> eventType.equals(e.getEventType())).toList();
  }

  // ---- JSON-RPC harness (as McpOptionalPagingParamsTest) -----------------------

  private JsonNode call(JwtRequestPostProcessor jwt, String tool, String args) throws Exception {
    String sessionId = openSession(jwt);
    String body =
        """
        {"jsonrpc":"2.0","id":99,"method":"tools/call","params":{"name":"%s","arguments":%s}}"""
            .formatted(tool, args);
    return parseRpc(mcpCall(body, jwt, sessionId).getResponse().getContentAsString()).at("/result");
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
}
