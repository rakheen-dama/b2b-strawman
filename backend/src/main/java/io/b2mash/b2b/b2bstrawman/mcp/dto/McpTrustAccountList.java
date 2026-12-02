package io.b2mash.b2b.b2bstrawman.mcp.dto;

import java.util.List;

/**
 * The {@code list_trust_accounts} result (Phase 95 682B, §20.3.8): every account in the fixed order
 * of §20.3.1.7. Unpaged by design — a firm has a handful of accounts (§20.3.7).
 *
 * @param accounts the firm's trust accounts
 */
public record McpTrustAccountList(List<McpTrustAccountDto> accounts) {

  public McpTrustAccountList {
    accounts = List.copyOf(accounts);
  }
}
