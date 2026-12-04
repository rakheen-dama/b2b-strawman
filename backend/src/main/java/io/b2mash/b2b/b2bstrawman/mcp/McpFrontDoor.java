package io.b2mash.b2b.b2bstrawman.mcp;

import io.b2mash.b2b.b2bstrawman.audit.AuditService;
import io.b2mash.b2b.b2bstrawman.mcp.dto.McpError;
import io.b2mash.b2b.b2bstrawman.multitenancy.RequestScopes;
import io.modelcontextprotocol.server.McpServerFeatures.SyncCompletionSpecification;
import io.modelcontextprotocol.server.McpServerFeatures.SyncPromptSpecification;
import io.modelcontextprotocol.server.McpServerFeatures.SyncResourceSpecification;
import io.modelcontextprotocol.server.McpServerFeatures.SyncResourceTemplateSpecification;
import io.modelcontextprotocol.server.McpServerFeatures.SyncToolSpecification;
import io.modelcontextprotocol.server.McpSyncServerExchange;
import io.modelcontextprotocol.spec.McpSchema.CallToolResult;
import io.modelcontextprotocol.spec.McpSchema.ReadResourceRequest;
import io.modelcontextprotocol.spec.McpSchema.ReadResourceResult;
import io.modelcontextprotocol.spec.McpSchema.TextContent;
import io.modelcontextprotocol.spec.McpSchema.TextResourceContents;
import java.util.List;
import java.util.UUID;
import java.util.function.BiFunction;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

/**
 * The {@code MCP_ACCESS} front door (ADR-304, §11.3 / §11.9): every MCP {@code tools/call} and
 * {@code resources/read} requires the calling member to hold {@code MCP_ACCESS}, checked in this
 * one place before the tool or resource body runs. Each tool/resource then still applies its own
 * gates (firm enablement, per-domain capability, project access) — the front door narrows, never
 * widens.
 *
 * <p><b>Where it sits.</b> Spring AI 2.0.0-M6 has no tool-call interceptor, but its autoconfig
 * builds the server from {@code List<SyncToolSpecification>}, {@code
 * List<SyncResourceSpecification>} and {@code List<SyncResourceTemplateSpecification>} beans (from
 * the {@code @McpTool} / {@code @McpResource} methods, and from any {@code ToolCallbackProvider}).
 * This post-processor decorates every handler in those lists, so the check runs inside the SDK's
 * own dispatch, on the request thread with {@code RequestScopes} bound ({@code
 * immediateExecution(true)}), for every tool and resource — no tool has to remember it. Input
 * validation of {@code tools/call} arguments against the advertised schema runs in the SDK before
 * any handler (so before this check); it discloses nothing {@code tools/list} does not.
 *
 * <p><b>Denial.</b> Same shape and audit path as the per-tool capability gates ({@link
 * McpCapabilityGuard}): a tool returns {@code isError:true} with {@link McpError#forbidden()}, a
 * resource returns the forbidden JSON as its contents; both emit {@code mcp.access.denied} with
 * {@code deniedGate=MCP_ACCESS} and the {@code denied} metric. A denied call never reaches the
 * body, so it never reveals whether the connector is enabled for the firm.
 *
 * <p><b>Unexpected failures (FU-95-10b).</b> For an admitted call the decorator is also the
 * catch-all error sanitiser. Spring AI turns an exception in a tool body into {@code isError:true}
 * with {@code "Error invoking method: <method>\n<message>"} (and an unconvertible argument into
 * {@code "Conversion from JSON to <type> failed\n…"}), and a resource-body exception into a
 * JSON-RPC error carrying the cause message — text that can name schema objects or echo personal
 * data. So a tool handler that throws, or returns {@code isError:true} whose payload is not a house
 * {@link McpError} ({@link McpToolErrors#isHouseError}), and a resource handler that throws, are
 * answered with {@link McpError#internalError(String)} (as an {@code isError} tool result, or as
 * the resource contents) carrying a short reference; the original text/exception is logged
 * server-side under that reference (the only place it goes), and {@code mcp.tool.failed} is audited
 * (tool, reference, error class — never the message) with the {@code error} metric. The audit runs
 * after the handler returns, outside any transaction the tool opened, so it persists even when that
 * transaction rolled back. Successful results and house errors pass through untouched; the denial
 * path above is unchanged and never reaches the sanitiser.
 *
 * <p><b>Not gated.</b> The {@code initialize} handshake ({@link McpSessionAuditListener}), {@code
 * tools/list}, {@code resources/list} and {@code resources/templates/list} stay open without {@code
 * MCP_ACCESS}, as §11.3 specifies (the client can connect and learn the catalogue, which carries no
 * firm data) and as the per-tool capability gates already behave. Prompts and completions are
 * disabled ({@code capabilities.prompt=false}, {@code completion=false}) and none exist; this class
 * refuses to start if one appears, so a future prompt cannot bypass the front door.
 */
@Component
public class McpFrontDoor implements BeanPostProcessor {

  /** The front-door capability; also the {@code deniedGate} written on a refusal. */
  public static final String CAPABILITY = "MCP_ACCESS";

  /** The {@code errorClass} audited when a tool returned a non-house {@code isError} result. */
  static final String UNRECOGNISED_ERROR_RESULT = "unrecognised_error_result";

  private static final Logger log = LoggerFactory.getLogger(McpFrontDoor.class);

  private final ObjectProvider<AuditService> auditService;
  private final ObjectProvider<McpMetrics> metrics;
  private final ObjectProvider<ObjectMapper> objectMapper;

  // ObjectProviders: a BeanPostProcessor is created before ordinary beans, so its collaborators are
  // resolved lazily, on the first call.
  public McpFrontDoor(
      ObjectProvider<AuditService> auditService,
      ObjectProvider<McpMetrics> metrics,
      ObjectProvider<ObjectMapper> objectMapper) {
    this.auditService = auditService;
    this.metrics = metrics;
    this.objectMapper = objectMapper;
  }

  @Override
  public Object postProcessAfterInitialization(Object bean, String beanName) {
    if (!(bean instanceof List<?> list) || list.isEmpty()) {
      return bean;
    }
    if (allOf(list, SyncToolSpecification.class)) {
      return list.stream().map(s -> guard((SyncToolSpecification) s)).toList();
    }
    if (allOf(list, SyncResourceSpecification.class)) {
      return list.stream().map(s -> guard((SyncResourceSpecification) s)).toList();
    }
    if (allOf(list, SyncResourceTemplateSpecification.class)) {
      return list.stream().map(s -> guard((SyncResourceTemplateSpecification) s)).toList();
    }
    if (allOf(list, SyncPromptSpecification.class)
        || allOf(list, SyncCompletionSpecification.class)) {
      throw new IllegalStateException(
          "MCP prompts/completions are not behind the MCP_ACCESS front door ("
              + beanName
              + "); extend McpFrontDoor before exposing one");
    }
    return bean;
  }

  SyncToolSpecification guard(SyncToolSpecification spec) {
    String tool = spec.tool().name();
    var handler = spec.callHandler();
    return new SyncToolSpecification(
        spec.tool(),
        (exchange, request) ->
            admit(
                tool,
                () -> McpToolErrors.asResult(McpError.forbidden(), objectMapper.getObject()),
                () -> sanitised(tool, () -> handler.apply(exchange, request))));
  }

  /**
   * Runs an admitted tool call and passes its result through unless it is an unexpected failure: a
   * thrown {@link RuntimeException}, or an {@code isError:true} result that is not a house {@link
   * McpError} ({@link McpToolErrors#isHouseError}) — e.g. Spring AI's {@code "Error invoking
   * method: …"} text. Such a failure is logged here (the only place its original text goes),
   * audited as {@code mcp.tool.failed} and replaced with {@link McpError#internalError(String)}.
   */
  private CallToolResult sanitised(String tool, Supplier<CallToolResult> body) {
    long startNanos = System.nanoTime();
    CallToolResult result;
    try {
      result = body.get();
    } catch (RuntimeException e) {
      String reference = newReference();
      log.error("MCP tool {} threw; replied internal_error (reference {})", tool, reference, e);
      failed(tool, reference, e.getClass().getSimpleName(), startNanos);
      return McpToolErrors.asResult(McpError.internalError(reference), objectMapper.getObject());
    }
    if (result == null
        || !Boolean.TRUE.equals(result.isError())
        || McpToolErrors.isHouseError(result, objectMapper.getObject())) {
      return result;
    }
    String reference = newReference();
    log.warn(
        "MCP tool {} returned an unrecognised error result; replied internal_error (reference {}):"
            + " {}",
        tool,
        reference,
        text(result));
    failed(tool, reference, UNRECOGNISED_ERROR_RESULT, startNanos);
    return McpToolErrors.asResult(McpError.internalError(reference), objectMapper.getObject());
  }

  SyncResourceSpecification guard(SyncResourceSpecification spec) {
    return new SyncResourceSpecification(
        spec.resource(),
        guardRead(spec.resource().uri(), spec.resource().mimeType(), spec.readHandler()));
  }

  SyncResourceTemplateSpecification guard(SyncResourceTemplateSpecification spec) {
    var template = spec.resourceTemplate();
    return new SyncResourceTemplateSpecification(
        template,
        guardRead(auditName(template.uriTemplate()), template.mimeType(), spec.readHandler()));
  }

  private BiFunction<McpSyncServerExchange, ReadResourceRequest, ReadResourceResult> guardRead(
      String resourceName,
      String mimeType,
      BiFunction<McpSyncServerExchange, ReadResourceRequest, ReadResourceResult> handler) {
    return (exchange, request) ->
        admit(
            resourceName,
            () -> contents(request, mimeType, McpError.forbidden()),
            () -> {
              long startNanos = System.nanoTime();
              try {
                return handler.apply(exchange, request);
              } catch (RuntimeException e) {
                // Spring AI rethrows a resource-body exception as an SDK McpError whose message
                // ("Error invoking resource method: … /nCause: <cause>") the SDK would send to the
                // client as a JSON-RPC error. Answer the generic internal_error as contents
                // instead.
                String reference = newReference();
                log.error(
                    "MCP resource {} threw; replied internal_error (reference {})",
                    resourceName,
                    reference,
                    e);
                failed(resourceName, reference, e.getClass().getSimpleName(), startNanos);
                return contents(request, mimeType, McpError.internalError(reference));
              }
            });
  }

  private ReadResourceResult contents(
      ReadResourceRequest request, String mimeType, McpError error) {
    return new ReadResourceResult(
        List.of(
            new TextResourceContents(
                request.uri(), mimeType, objectMapper.getObject().writeValueAsString(error))));
  }

  private void failed(String name, String reference, String errorClass, long startNanos) {
    McpToolAudit.emitFailed(
        name,
        reference,
        errorClass,
        auditService.getObject(),
        metrics.getIfAvailable(),
        McpToolAudit.elapsed(startNanos));
  }

  /** A short random id tying the client's {@code internal_error} to the log line and audit row. */
  private static String newReference() {
    return UUID.randomUUID().toString().replace("-", "").substring(0, 12);
  }

  private static String text(CallToolResult result) {
    return result.content() == null
        ? ""
        : result.content().stream()
            .map(c -> c instanceof TextContent t ? t.text() : String.valueOf(c))
            .collect(Collectors.joining("\n"));
  }

  /**
   * Runs {@code body} for an {@code MCP_ACCESS} holder; otherwise audits and returns {@code
   * refusal}.
   */
  private <T> T admit(String name, Supplier<T> refusal, Supplier<T> body) {
    if (RequestScopes.hasCapability(CAPABILITY)) {
      return body.get();
    }
    long startNanos = System.nanoTime();
    McpToolAudit.emitDenied(
        name,
        CAPABILITY,
        auditService.getObject(),
        metrics.getIfAvailable(),
        McpToolAudit.elapsed(startNanos));
    return refusal.get();
  }

  /**
   * The audit name of a templated resource — its URI template without the trailing {@code /{id}}
   * ({@code kazi://matter/{id}} → {@code kazi://matter}), the name the resource itself audits
   * under.
   */
  static String auditName(String uriTemplate) {
    return uriTemplate.replaceAll("/\\{[^}]+}$", "");
  }

  private static boolean allOf(List<?> list, Class<?> type) {
    return list.stream().allMatch(type::isInstance);
  }
}
