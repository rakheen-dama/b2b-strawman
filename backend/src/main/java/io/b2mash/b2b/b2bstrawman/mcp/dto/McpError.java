package io.b2mash.b2b.b2bstrawman.mcp.dto;

import java.util.Set;

/**
 * Non-leaking tool-level error, surfaced to the MCP client as {@code isError:true}. Carries a short
 * stable {@code error} code and a human-oriented {@code message}; never echoes internal detail
 * (stack traces, SQL, entity internals).
 *
 * @param error stable machine-readable code (e.g. {@code response_too_large})
 * @param message safe, actionable guidance for the caller
 */
public record McpError(String error, String message) {

  /**
   * Every {@code error} code a factory below can produce. {@code McpFrontDoor} passes an {@code
   * isError:true} tool result through untouched only when its payload is a house {@code McpError}
   * with one of these codes; anything else is treated as an unexpected failure and replaced with
   * {@link #internalError(String)}. A new factory MUST add its code here ({@code McpErrorTest}
   * fails otherwise), or its results would be sanitised away.
   */
  public static final Set<String> HOUSE_CODES =
      Set.of(
          "response_too_large",
          "not_found",
          "invalid_request",
          "forbidden",
          "module_disabled",
          "not_enabled",
          "internal_error");

  public static McpError responseTooLarge() {
    return new McpError(
        "response_too_large",
        "Result set too large — narrow your query (add filters or reduce the time range).");
  }

  /**
   * Non-leaking "not found / no access" error. The same message is returned whether the entity does
   * not exist or the caller cannot view it (security-by-obscurity): the LLM must never be able to
   * distinguish the two and so probe for entity existence.
   *
   * @param entityNoun lower-case singular noun for the entity ({@code "matter"}, {@code "client"},
   *     {@code "document"}) — used only to phrase the safe message, never echoes any id detail
   */
  public static McpError notFound(String entityNoun) {
    return new McpError(
        "not_found", "No " + entityNoun + " found for that id, or you do not have access.");
  }

  /**
   * Phase 95 682B (ADR-409, §20.3.8): a trust account id was omitted and the firm has no open trust
   * banking account to default to. A {@code not_found}, but no id was given, so the message of
   * {@link #notFound(String)} would be wrong (D-205).
   */
  public static McpError noOpenTrustBankingAccount() {
    return new McpError("not_found", "No open trust banking account");
  }

  /** Non-leaking "bad request" error for invalid tool arguments (e.g. a malformed scope). */
  public static McpError invalidRequest(String message) {
    return new McpError("invalid_request", message);
  }

  /**
   * Non-leaking authorization error — the caller lacks the per-domain capability gate required by
   * this tool/resource (e.g. {@code VIEW_TRUST}, {@code AI_MANAGE}). Returned (never thrown) so the
   * LLM sees a structured {@code forbidden} code rather than an {@code "Error invoking method"}
   * leak.
   */
  public static McpError forbidden() {
    return new McpError("forbidden", "You do not have permission to access this data.");
  }

  /**
   * Module-disabled error — the firm has not enabled this vertical module (e.g. trust accounting).
   * Returned for tenants whose {@code enabled_modules} lacks the module, so a non-legal firm gets a
   * clean signal instead of a stack trace.
   *
   * @param what human-oriented module name (e.g. {@code "trust accounting"})
   */
  public static McpError moduleDisabled(String what) {
    return new McpError("module_disabled", what + " is not enabled for this firm.");
  }

  /**
   * Connector-not-enabled error — the firm has not opted into the Kazi MCP connector (no enabled
   * {@code MCP} integration, or POPIA data-egress consent is absent/revoked). Returned (never
   * thrown) as the FIRST check on every tool/resource read so that, when consent is missing, no
   * firm data — and no data/member/matter existence — is disclosed to the LLM.
   */
  public static McpError notEnabled() {
    return new McpError("not_enabled", "the MCP connector is not enabled for this firm");
  }

  /**
   * FU-95-10b: an unexpected failure — a tool or resource threw, or returned an error that is not a
   * house {@code McpError}. Substituted centrally by {@code McpFrontDoor}; carries no exception
   * text, class name or argument echo, only a {@code reference} that matches the server log line
   * and the {@code mcp.tool.failed} audit row.
   *
   * @param reference short random id correlating this reply with the server-side log and audit row
   */
  public static McpError internalError(String reference) {
    return new McpError(
        "internal_error",
        "Kazi could not complete this request. The error has been logged (reference "
            + reference
            + "). Try again, or contact your firm's administrator if it keeps happening.");
  }
}
