package io.b2mash.b2b.b2bstrawman.mcp.dto;

import java.util.List;
import java.util.UUID;

/**
 * The {@code list_trust_transactions} result (Phase 95 682B, ADR-409): the {@link McpPage} keys
 * first and unchanged, then the account the page is on and every account the client has
 * transactions on, so the caller can ask again for another account. {@link McpPage} itself stays
 * the shared envelope of every list tool.
 *
 * @param items the page slice, newest first
 * @param page zero-based page index actually returned
 * @param size effective page size after clamping
 * @param total total number of the client's transactions on the account
 * @param truncated {@code true} when more items exist beyond this page
 * @param accountUsed the account the page is on; {@code defaulted} when the id was omitted
 * @param clientAccountIds every trust account the client has transactions on, in account order
 */
public record McpTrustTransactionPage(
    List<McpTrustTransactionItem> items,
    int page,
    int size,
    long total,
    boolean truncated,
    McpTrustAccountDto.AccountUsed accountUsed,
    List<UUID> clientAccountIds) {

  public McpTrustTransactionPage {
    items = List.copyOf(items);
    clientAccountIds = List.copyOf(clientAccountIds);
  }
}
