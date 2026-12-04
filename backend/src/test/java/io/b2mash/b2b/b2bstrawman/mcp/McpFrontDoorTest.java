package io.b2mash.b2b.b2bstrawman.mcp;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import io.b2mash.b2b.b2bstrawman.audit.AuditService;
import io.b2mash.b2b.b2bstrawman.mcp.dto.McpError;
import io.b2mash.b2b.b2bstrawman.mcp.dto.McpErrorTest;
import io.b2mash.b2b.b2bstrawman.multitenancy.RequestScopes;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.modelcontextprotocol.server.McpServerFeatures.SyncPromptSpecification;
import io.modelcontextprotocol.server.McpServerFeatures.SyncResourceSpecification;
import io.modelcontextprotocol.server.McpServerFeatures.SyncResourceTemplateSpecification;
import io.modelcontextprotocol.server.McpServerFeatures.SyncToolSpecification;
import io.modelcontextprotocol.spec.McpSchema.CallToolRequest;
import io.modelcontextprotocol.spec.McpSchema.CallToolResult;
import io.modelcontextprotocol.spec.McpSchema.GetPromptResult;
import io.modelcontextprotocol.spec.McpSchema.Prompt;
import io.modelcontextprotocol.spec.McpSchema.ReadResourceRequest;
import io.modelcontextprotocol.spec.McpSchema.ReadResourceResult;
import io.modelcontextprotocol.spec.McpSchema.Resource;
import io.modelcontextprotocol.spec.McpSchema.ResourceTemplate;
import io.modelcontextprotocol.spec.McpSchema.TextContent;
import io.modelcontextprotocol.spec.McpSchema.TextResourceContents;
import io.modelcontextprotocol.spec.McpSchema.Tool;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import tools.jackson.databind.ObjectMapper;

/**
 * Unit tests for {@link McpFrontDoor}'s decoration contract (the live transport is covered by
 * {@code McpAuthEnforcementTest}): a tool handler runs only for an {@code MCP_ACCESS} holder, a
 * refusal is audited with {@code deniedGate=MCP_ACCESS}, unrelated lists pass through, and a prompt
 * list fails closed at startup. FU-95-10b: an admitted call that throws, or returns a non-house
 * {@code isError} result, is answered with {@code internal_error} + reference and audited as {@code
 * mcp.tool.failed}; house errors and successes pass through as the same instance (over the real
 * transport: {@code McpUnexpectedToolErrorTest}, {@code McpResourceReadFailureTest}).
 */
class McpFrontDoorTest {

  private static final Pattern REFERENCE = Pattern.compile("reference ([0-9a-f]{12})\\)");

  private final AuditService auditService = mock(AuditService.class);
  private final ObjectMapper objectMapper = new ObjectMapper();
  private final SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
  private final McpFrontDoor frontDoor = frontDoor();

  private McpFrontDoor frontDoor() {
    var beans = new StaticListableBeanFactory();
    beans.addBean("auditService", auditService);
    beans.addBean("mcpMetrics", new McpMetrics(meterRegistry));
    beans.addBean("objectMapper", objectMapper);
    return new McpFrontDoor(
        beans.getBeanProvider(AuditService.class),
        beans.getBeanProvider(McpMetrics.class),
        beans.getBeanProvider(ObjectMapper.class));
  }

  @Test
  void toolHandlerRunsOnlyForAnMcpAccessHolder() {
    var calls = new AtomicInteger();
    var spec =
        new SyncToolSpecification(
            Tool.builder().name("probe").inputSchema(Map.of("type", "object")).build(),
            (exchange, request) -> {
              calls.incrementAndGet();
              return CallToolResult.builder().addTextContent("data").build();
            });
    @SuppressWarnings("unchecked")
    var guarded =
        ((List<SyncToolSpecification>) frontDoor.postProcessAfterInitialization(List.of(spec), "x"))
            .getFirst();
    var request = new CallToolRequest("probe", Map.of());

    CallToolResult refused =
        as(Set.of("VIEW_TRUST"), () -> guarded.callHandler().apply(null, request));
    assertThat(refused.isError()).isTrue();
    assertThat(((TextContent) refused.content().getFirst()).text()).contains("\"forbidden\"");
    assertThat(calls).hasValue(0);
    verify(auditService)
        .log(
            argThat(
                e ->
                    "mcp.access.denied".equals(e.eventType())
                        && "probe".equals(e.details().get("tool"))
                        && "MCP_ACCESS".equals(e.details().get("deniedGate"))));

    CallToolResult allowed =
        as(Set.of("MCP_ACCESS"), () -> guarded.callHandler().apply(null, request));
    assertThat(((TextContent) allowed.content().getFirst()).text()).isEqualTo("data");
    assertThat(calls).hasValue(1);
  }

  @Test
  void unrelatedAndEmptyListsPassThroughUntouched() {
    List<String> strings = List.of("a");
    List<SyncToolSpecification> empty = List.of();
    assertThat(frontDoor.postProcessAfterInitialization(strings, "s")).isSameAs(strings);
    assertThat(frontDoor.postProcessAfterInitialization(empty, "e")).isSameAs(empty);
    verify(auditService, never()).log(argThat(e -> true));
  }

  @Test
  void aPromptFailsClosedAtStartup() {
    var prompt =
        new SyncPromptSpecification(
            new Prompt("p", "a prompt", List.of()),
            (exchange, request) -> new GetPromptResult("p", List.of()));
    assertThatThrownBy(() -> frontDoor.postProcessAfterInitialization(List.of(prompt), "prompts"))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("MCP_ACCESS front door");
  }

  // ---- FU-95-10b: the unexpected-failure sanitiser -----------------------------

  @Test
  void aThrowingToolIsAnsweredWithTheInternalError_andAudited() {
    var guarded =
        guardTool(
            "probe",
            () -> {
              throw new IllegalStateException(
                  "ERROR: relation \"tenant_0a1b2c3d4e5f.customers\" Key (email)=(a@b.co.za)");
            });

    CallToolResult result = asHolder(guarded);

    String reference = assertInternalError(result);
    assertFailedAudit("probe", reference, "IllegalStateException");
    assertThat(errorCount("probe")).isEqualTo(1.0);
  }

  @Test
  void springAiErrorTextIsAnsweredWithTheInternalError_andAudited() {
    var guarded =
        guardTool(
            "probe",
            () ->
                CallToolResult.builder()
                    .isError(true)
                    .addTextContent(
                        "Error invoking method: probe\nKey (email)=(thandi@example.co.za) exists")
                    .build());

    String reference = assertInternalError(asHolder(guarded));
    assertFailedAudit("probe", reference, McpFrontDoor.UNRECOGNISED_ERROR_RESULT);
  }

  @Test
  void nearMissHousePayloadsAreSanitised() {
    List<String> nearMisses =
        List.of(
            "{\"error\":\"not_found\",\"message\":\"m\",\"detail\":\"Key (id)=(1)\"}",
            "{\"error\":\"sql_error\",\"message\":\"m\"}",
            "{\"error\":\"not_found\",\"message\":null}",
            "{\"error\":\"not_found\",\"message\":7}",
            "{\"error\":\"not_found\"}",
            "[\"not_found\",\"m\"]",
            "\"not_found\"",
            "not json at all",
            "");
    for (String text : nearMisses) {
      var guarded =
          guardTool(
              "probe", () -> CallToolResult.builder().isError(true).addTextContent(text).build());
      assertThat(errorCode(asHolder(guarded))).as("payload %s", text).isEqualTo("internal_error");
    }

    String house = objectMapper.writeValueAsString(McpError.notFound("matter"));
    var twoBlocks =
        guardTool(
            "probe",
            () ->
                CallToolResult.builder()
                    .isError(true)
                    .addTextContent(house)
                    .addTextContent("Key (email)=(a@b.co.za)")
                    .build());
    assertThat(errorCode(asHolder(twoBlocks))).isEqualTo("internal_error");
    var noContent =
        guardTool("probe", () -> CallToolResult.builder().isError(true).content(List.of()).build());
    assertThat(errorCode(asHolder(noContent))).isEqualTo("internal_error");
  }

  @Test
  void everyHouseErrorPassesThroughUntouched() {
    List<McpError> houseErrors = McpErrorTest.everyFactoryError();
    assertThat(houseErrors).isNotEmpty();
    for (McpError error : houseErrors) {
      CallToolResult original = McpToolErrors.asResult(error, objectMapper);
      CallToolResult result = asHolder(guardTool("probe", () -> original));
      assertThat(result).as("house error %s", error.error()).isSameAs(original);
    }
    verify(auditService, never()).log(argThat(e -> "mcp.tool.failed".equals(e.eventType())));
  }

  @Test
  void successfulResultsPassThroughUntouched() {
    CallToolResult ok = CallToolResult.builder().isError(false).addTextContent("data").build();
    CallToolResult unflagged = CallToolResult.builder().addTextContent("Error: looks bad").build();

    assertThat(asHolder(guardTool("probe", () -> ok))).isSameAs(ok);
    assertThat(asHolder(guardTool("probe", () -> unflagged))).isSameAs(unflagged);
    verify(auditService, never()).log(argThat(e -> "mcp.tool.failed".equals(e.eventType())));
  }

  @Test
  void aDeniedCallIsForbiddenNotSanitised_andNeverAuditedAsAFailure() {
    var guarded =
        guardTool(
            "probe",
            () -> {
              throw new IllegalStateException("must not run");
            });

    CallToolResult refused =
        as(Set.of("VIEW_TRUST"), () -> guarded.callHandler().apply(null, null));

    assertThat(errorCode(refused)).isEqualTo("forbidden");
    verify(auditService).log(argThat(e -> "mcp.access.denied".equals(e.eventType())));
    verify(auditService, never()).log(argThat(e -> "mcp.tool.failed".equals(e.eventType())));
  }

  @Test
  void aThrowingResourceReadIsAnsweredWithTheInternalErrorContents_andAudited() {
    var resource =
        new SyncResourceSpecification(
            Resource.builder()
                .uri("kazi://firm-profile")
                .name("firm-profile")
                .mimeType("application/json")
                .build(),
            (exchange, request) -> {
              throw new IllegalStateException("Key (email)=(thandi@example.co.za)");
            });
    var template =
        new SyncResourceTemplateSpecification(
            ResourceTemplate.builder()
                .uriTemplate("kazi://matter/{id}")
                .name("matter")
                .mimeType("application/json")
                .build(),
            (exchange, request) -> {
              throw new IllegalArgumentException("Key (email)=(thandi@example.co.za)");
            });
    var guardedResource = frontDoor.guard(resource);
    var guardedTemplate = frontDoor.guard(template);

    ReadResourceResult read =
        as(
            Set.of(McpFrontDoor.CAPABILITY),
            () ->
                guardedResource
                    .readHandler()
                    .apply(null, new ReadResourceRequest("kazi://firm-profile")));
    ReadResourceResult templated =
        as(
            Set.of(McpFrontDoor.CAPABILITY),
            () ->
                guardedTemplate
                    .readHandler()
                    .apply(null, new ReadResourceRequest("kazi://matter/abc")));

    assertFailedAudit(
        "kazi://firm-profile",
        assertInternalErrorContents(read, "kazi://firm-profile"),
        "IllegalStateException");
    assertFailedAudit(
        "kazi://matter",
        assertInternalErrorContents(templated, "kazi://matter/abc"),
        "IllegalArgumentException");
  }

  private SyncToolSpecification guardTool(String name, Supplier<CallToolResult> body) {
    return frontDoor.guard(
        new SyncToolSpecification(
            Tool.builder().name(name).inputSchema(Map.of("type", "object")).build(),
            (exchange, request) -> body.get()));
  }

  private static CallToolResult asHolder(SyncToolSpecification guarded) {
    return as(
        Set.of(McpFrontDoor.CAPABILITY),
        () -> guarded.callHandler().apply(null, new CallToolRequest("probe", Map.of())));
  }

  private String errorCode(CallToolResult result) {
    assertThat(result.isError()).isTrue();
    return objectMapper
        .readTree(((TextContent) result.content().getFirst()).text())
        .at("/error")
        .asString();
  }

  /** The generic internal_error with a 12-hex reference and no original text; returns the ref. */
  private String assertInternalError(CallToolResult result) {
    assertThat(result.isError()).isTrue();
    assertThat(result.content()).hasSize(1);
    return assertInternalErrorPayload(((TextContent) result.content().getFirst()).text());
  }

  private String assertInternalErrorContents(ReadResourceResult result, String uri) {
    assertThat(result.contents()).hasSize(1);
    var contents = (TextResourceContents) result.contents().getFirst();
    assertThat(contents.uri()).isEqualTo(uri);
    assertThat(contents.mimeType()).isEqualTo("application/json");
    return assertInternalErrorPayload(contents.text());
  }

  private String assertInternalErrorPayload(String text) {
    assertThat(text)
        .doesNotContain("Key (")
        .doesNotContain("Exception")
        .doesNotContain("Error invoking");
    var payload = objectMapper.readTree(text);
    assertThat(payload.at("/error").asString()).isEqualTo("internal_error");
    Matcher m = REFERENCE.matcher(payload.at("/message").asString());
    assertThat(m.find()).as("reference in %s", text).isTrue();
    assertThat(payload.at("/message").asString())
        .isEqualTo(McpError.internalError(m.group(1)).message());
    return m.group(1);
  }

  private void assertFailedAudit(String tool, String reference, String errorClass) {
    verify(auditService)
        .log(
            argThat(
                e ->
                    "mcp.tool.failed".equals(e.eventType())
                        && "mcp_tool".equals(e.entityType())
                        && e.details()
                            .equals(
                                Map.of(
                                    "tool",
                                    tool,
                                    "reference",
                                    reference,
                                    "errorClass",
                                    errorClass))));
  }

  private double errorCount(String tool) {
    var counter =
        meterRegistry
            .find("kazi_mcp_tool_calls_total")
            .tag("tool", tool)
            .tag("outcome", McpMetrics.OUTCOME_ERROR)
            .counter();
    return counter == null ? 0 : counter.count();
  }

  @Test
  void templatedResourcesAuditUnderTheirBaseUri() {
    assertThat(McpFrontDoor.auditName("kazi://matter/{id}")).isEqualTo("kazi://matter");
    assertThat(McpFrontDoor.auditName("kazi://firm-profile")).isEqualTo("kazi://firm-profile");
  }

  private static <T> T as(Set<String> capabilities, java.util.concurrent.Callable<T> body) {
    try {
      return ScopedValue.where(RequestScopes.CAPABILITIES, capabilities)
          .where(RequestScopes.MEMBER_ID, UUID.randomUUID())
          .call(body::call);
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }
}
