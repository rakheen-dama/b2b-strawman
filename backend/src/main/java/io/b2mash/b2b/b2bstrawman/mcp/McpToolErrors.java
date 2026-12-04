package io.b2mash.b2b.b2bstrawman.mcp;

import io.b2mash.b2b.b2bstrawman.mcp.dto.McpError;
import io.modelcontextprotocol.spec.McpSchema.CallToolResult;
import io.modelcontextprotocol.spec.McpSchema.TextContent;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Builds a {@link CallToolResult} flagged {@code isError:true} from a non-leaking {@link McpError},
 * and recognises one.
 *
 * <p>Why this exists: with Spring AI {@code 2.0.0-M6} the annotated-tool result converter only sets
 * {@code isError:true} when the tool method <i>throws</i> — and the thrown message is wrapped as
 * {@code "Error invoking method: <method>\n<message>"} (an argument it cannot convert, as {@code
 * "Conversion from JSON to <type> failed\n<detail>"}), which would leak the original exception text
 * to the LLM. Simply <i>returning</i> an {@code McpError} record serialises it as a normal
 * (non-error) text block. To get BOTH a non-leaking payload AND {@code isError:true}, a tool
 * returns a pre-built {@link CallToolResult} (the converter passes a {@code CallToolResult} through
 * verbatim). The body is the serialised {@code McpError}, so the message stays sanitised (identical
 * for not-found vs no-access).
 *
 * <p><b>Safety net (FU-95-10b).</b> Tools must still never throw, but if one does — or Spring AI
 * builds an error result of its own — {@link McpFrontDoor} replaces every {@code isError:true}
 * result that is not {@linkplain #isHouseError a house error} with {@link
 * McpError#internalError(String)}, logs the original text server-side and audits {@code
 * mcp.tool.failed}. A house error is exactly what {@link #asResult} builds from an {@link McpError}
 * factory, so the safety net never rewrites one.
 */
public final class McpToolErrors {

  private McpToolErrors() {}

  /** Wraps {@code error} as an {@code isError:true} tool result carrying the safe JSON message. */
  public static CallToolResult asResult(McpError error, ObjectMapper objectMapper) {
    return CallToolResult.builder()
        .isError(true)
        .addTextContent(objectMapper.writeValueAsString(error))
        .build();
  }

  /**
   * Whether {@code result} carries a house {@link McpError} payload: exactly one text content block
   * that parses as a JSON object with exactly the two string fields {@code error} and {@code
   * message}, where {@code error} is one of {@link McpError#HOUSE_CODES}.
   */
  public static boolean isHouseError(CallToolResult result, ObjectMapper objectMapper) {
    if (result.content() == null
        || result.content().size() != 1
        || !(result.content().getFirst() instanceof TextContent text)
        || text.text() == null) {
      return false;
    }
    JsonNode payload;
    try {
      payload = objectMapper.readTree(text.text());
    } catch (RuntimeException notJson) {
      return false;
    }
    return payload != null
        && payload.isObject()
        && payload.size() == 2
        && payload.path("error").isString()
        && payload.path("message").isString()
        && McpError.HOUSE_CODES.contains(payload.path("error").asString());
  }
}
