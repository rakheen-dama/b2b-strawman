package io.b2mash.b2b.b2bstrawman.mcp;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import io.b2mash.b2b.b2bstrawman.audit.AuditService;
import io.b2mash.b2b.b2bstrawman.multitenancy.RequestScopes;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.modelcontextprotocol.server.McpServerFeatures.SyncPromptSpecification;
import io.modelcontextprotocol.server.McpServerFeatures.SyncToolSpecification;
import io.modelcontextprotocol.spec.McpSchema.CallToolRequest;
import io.modelcontextprotocol.spec.McpSchema.CallToolResult;
import io.modelcontextprotocol.spec.McpSchema.GetPromptResult;
import io.modelcontextprotocol.spec.McpSchema.Prompt;
import io.modelcontextprotocol.spec.McpSchema.TextContent;
import io.modelcontextprotocol.spec.McpSchema.Tool;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import tools.jackson.databind.ObjectMapper;

/**
 * Unit tests for {@link McpFrontDoor}'s decoration contract (the live transport is covered by
 * {@code McpAuthEnforcementTest}): a tool handler runs only for an {@code MCP_ACCESS} holder, a
 * refusal is audited with {@code deniedGate=MCP_ACCESS}, unrelated lists pass through, and a prompt
 * list fails closed at startup.
 */
class McpFrontDoorTest {

  private final AuditService auditService = mock(AuditService.class);
  private final ObjectMapper objectMapper = new ObjectMapper();
  private final McpFrontDoor frontDoor = frontDoor();

  private McpFrontDoor frontDoor() {
    var beans = new StaticListableBeanFactory();
    beans.addBean("auditService", auditService);
    beans.addBean("mcpMetrics", new McpMetrics(new SimpleMeterRegistry()));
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
