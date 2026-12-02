package io.b2mash.b2b.b2bstrawman.mcp.tool;

import io.b2mash.b2b.b2bstrawman.audit.AuditService;
import io.b2mash.b2b.b2bstrawman.exception.ModuleNotEnabledException;
import io.b2mash.b2b.b2bstrawman.exception.ResourceNotFoundException;
import io.b2mash.b2b.b2bstrawman.mcp.McpAuditMetadata;
import io.b2mash.b2b.b2bstrawman.mcp.McpCapabilityGuard;
import io.b2mash.b2b.b2bstrawman.mcp.McpEnablementService;
import io.b2mash.b2b.b2bstrawman.mcp.McpMetrics;
import io.b2mash.b2b.b2bstrawman.mcp.McpPagination;
import io.b2mash.b2b.b2bstrawman.mcp.McpToolAudit;
import io.b2mash.b2b.b2bstrawman.mcp.McpToolErrors;
import io.b2mash.b2b.b2bstrawman.mcp.dto.McpError;
import io.b2mash.b2b.b2bstrawman.mcp.dto.McpTrustAccountDto;
import io.b2mash.b2b.b2bstrawman.mcp.dto.McpTrustAccountDto.AccountUsed;
import io.b2mash.b2b.b2bstrawman.mcp.dto.McpTrustAccountList;
import io.b2mash.b2b.b2bstrawman.mcp.dto.McpTrustBalanceDto;
import io.b2mash.b2b.b2bstrawman.mcp.dto.McpTrustTransactionItem;
import io.b2mash.b2b.b2bstrawman.mcp.dto.McpTrustTransactionPage;
import io.b2mash.b2b.b2bstrawman.settings.OrgSettingsService;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.TrustAccountService;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.TrustAccountService.TrustAccountResponse;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.books.TrustBooksService;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.ledger.ClientLedgerService;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.ledger.ClientLedgerService.ClientHistoryFilter;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.ledger.ClientTrustBalancesService;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.ai.mcp.annotation.McpToolParam;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

/**
 * Read-only trust-accounting MCP tools (Epic 564A; Phase 95 682B): {@code list_trust_accounts},
 * {@code get_trust_balance} and {@code list_trust_transactions}. All require the {@code VIEW_TRUST}
 * capability AND the {@code trust_accounting} vertical module. The capability gate is checked
 * inline and {@link McpError#forbidden()} returned (never thrown — throwing would leak as "Error
 * invoking method"). For a non-legal tenant the trust services throw {@link
 * ModuleNotEnabledException}; we catch it and return a clean {@link
 * McpError#moduleDisabled(String)} rather than a stack trace. An unknown or another firm's trust
 * account, or an unknown client, is a clean {@link McpError#notFound(String)} (646D, 682B).
 *
 * <p>682B (ADR-409, FD-13): {@code trustAccountId} is optional. Omitted, an account-level read uses
 * the firm's default trust banking account (the {@code isDefault} row of {@link
 * TrustAccountService#listTrustAccounts(boolean)}, computed by {@code TrustAccountDefaults}; D-200)
 * and says so in {@code accountUsed}; a client's balance is answered across every account by {@link
 * ClientTrustBalancesService}. No open banking account and no id: {@link
 * McpError#noOpenTrustBankingAccount()}. Account numbers leave masked to the last four only.
 *
 * <p>Money: the trust DTOs carry {@link java.math.BigDecimal} major units with no currency; the MCP
 * boundary carries minor units (long) + a currency code resolved from {@link OrgSettingsService}.
 */
@Component
public class TrustTools {

  private static final String CAP_VIEW_TRUST = "VIEW_TRUST";
  private static final String TRUST_MODULE = "trust accounting";

  private final ClientLedgerService clientLedgerService;
  private final ClientTrustBalancesService clientTrustBalancesService;
  private final TrustBooksService trustBooksService;
  private final TrustAccountService trustAccountService;
  private final OrgSettingsService orgSettingsService;
  private final AuditService auditService;
  private final ObjectMapper objectMapper;
  private final McpEnablementService enablement;
  private final McpMetrics metrics;
  private final Clock clock;

  public TrustTools(
      ClientLedgerService clientLedgerService,
      ClientTrustBalancesService clientTrustBalancesService,
      TrustBooksService trustBooksService,
      TrustAccountService trustAccountService,
      OrgSettingsService orgSettingsService,
      AuditService auditService,
      ObjectMapper objectMapper,
      McpEnablementService enablement,
      McpMetrics metrics,
      Clock clock) {
    this.clientLedgerService = clientLedgerService;
    this.clientTrustBalancesService = clientTrustBalancesService;
    this.trustBooksService = trustBooksService;
    this.trustAccountService = trustAccountService;
    this.orgSettingsService = orgSettingsService;
    this.auditService = auditService;
    this.objectMapper = objectMapper;
    this.enablement = enablement;
    this.metrics = metrics;
    this.clock = clock;
  }

  @McpTool(
      name = "list_trust_accounts",
      description =
          "List the firm's trust accounts, open and closed: id, name, type (GENERAL, SECTION_86 or"
              + " INVESTMENT), section (the section of the Legal Practice Act the account falls"
              + " under), maskedNumber (the last four digits only, e.g. ••••1234 — never the full"
              + " account number), isPrimary, isDefault (the account the other trust tools use"
              + " when trustAccountId is omitted), status (ACTIVE or CLOSED), openedDate and"
              + " closedDate. Pass includeClosed=false for open accounts only. Open accounts come"
              + " first, then the primary, banking accounts before investment accounts, then by"
              + " opened date. Requires the VIEW_TRUST capability and the trust-accounting"
              + " module.")
  public Object listTrustAccounts(
      @McpToolParam(required = false, description = "Include closed accounts (default true).")
          Boolean includeClosed) {
    if (!enablement.effectiveState()) {
      return McpToolErrors.asResult(McpError.notEnabled(), objectMapper);
    }
    return McpCapabilityGuard.gatedTool(
        CAP_VIEW_TRUST,
        "list_trust_accounts",
        auditService,
        metrics,
        objectMapper,
        startNanos -> {
          boolean withClosed = includeClosed == null || includeClosed;
          try {
            var accounts =
                trustAccountService.listTrustAccounts(withClosed).stream()
                    .map(McpTrustAccountDto::from)
                    .toList();
            var meta =
                McpAuditMetadata.builder()
                    .rowCount(accounts.size())
                    .param("includeClosed", withClosed)
                    .build();
            McpToolAudit.emitInvoked(
                "list_trust_accounts",
                meta,
                auditService,
                metrics,
                McpToolAudit.elapsed(startNanos));
            return new McpTrustAccountList(accounts);
          } catch (ModuleNotEnabledException e) {
            return McpToolErrors.asResult(McpError.moduleDisabled(TRUST_MODULE), objectMapper);
          }
        });
  }

  @McpTool(
      name = "get_trust_balance",
      description =
          "Get a trust balance. With a customerId and no trustAccountId, returns the client's"
              + " total held in trust across every account, one row per account: accounts lists"
              + " each account (trustAccountId, name, maskedNumber, balanceMinor, investedMinor),"
              + " balanceMinor and investedMinor are their sums and trustAccountId is null. With a"
              + " customerId and a trustAccountId, returns that client's general trust balance on"
              + " the account in balanceMinor and, in investedMinor, what is held for the client"
              + " in section 86(4) investments placed from that account — the client's total in"
              + " trust is the sum. Without a customerId, returns the account's trust position as"
              + " at today (asAt): balanceMinor is the total of the client ledgers on the account,"
              + " and beside it investedMinor (section 86(4) investments held for clients),"
              + " fundLedgerMinor (Fund interest and charges), unidentifiedDepositsMinor,"
              + " totalTrustCreditorsMinor (every trust creditor) and cashbookMinor (what the bank"
              + " should hold for the account); the books balance when cashbookMinor equals"
              + " totalTrustCreditorsMinor. When trustAccountId is omitted, the firm's default"
              + " trust banking account is used (the primary, else the first open banking account)"
              + " and the result says which in accountUsed. Money is returned as minor units (e.g."
              + " cents) plus a currency code. Requires the VIEW_TRUST capability and the"
              + " trust-accounting module — a firm without trust accounting receives a clean"
              + " module_disabled error.")
  public Object getTrustBalance(
      @McpToolParam(
              required = false,
              description =
                  "Trust account id — omit for the firm's default trust banking account, or, with"
                      + " a customerId, for the client's balance across every account.")
          UUID trustAccountId,
      @McpToolParam(
              required = false,
              description = "Client (customer) id — omit for the account's trust position.")
          UUID customerId) {
    if (!enablement.effectiveState()) {
      return McpToolErrors.asResult(McpError.notEnabled(), objectMapper);
    }
    return McpCapabilityGuard.gatedTool(
        CAP_VIEW_TRUST,
        "get_trust_balance",
        auditService,
        metrics,
        objectMapper,
        startNanos -> {
          try {
            if (trustAccountId == null && customerId != null) {
              return clientBalanceAcrossAccounts(customerId, startNanos);
            }
            var chosen = choose(trustAccountId, trustAccountService.listTrustAccounts(true));
            if (chosen == null) {
              return accountMissing(
                  trustAccountId, customerId != null ? "trust account or client" : "trust account");
            }
            String currency = orgSettingsService.getDefaultCurrency();
            UUID accountId = chosen.account().id();
            var accountUsed = AccountUsed.of(chosen.account(), chosen.defaulted());
            McpTrustBalanceDto dto;
            if (customerId != null) {
              var card = clientLedgerService.getClientLedger(customerId, accountId);
              dto =
                  new McpTrustBalanceDto(
                      accountId,
                      customerId,
                      minor(card.balance()),
                      currency,
                      // 648E: the client's section 86(4) invested balance placed from the account
                      minor(card.investedBalance()),
                      null,
                      null,
                      null,
                      null,
                      null,
                      accountUsed,
                      null);
            } else {
              // EQ-2's terms as at today (§16.6.5, 646D); balanceMinor keeps its meaning
              var position = trustBooksService.position(accountId, LocalDate.now(clock));
              dto =
                  new McpTrustBalanceDto(
                      accountId,
                      null,
                      minor(position.clientLedgers()),
                      currency,
                      minor(position.investmentCreditors()),
                      minor(position.fundLedger()),
                      minor(position.unidentifiedDeposits()),
                      minor(position.creditorTotal()),
                      minor(position.cashbook()),
                      position.asAt(),
                      accountUsed,
                      null);
            }
            var meta =
                McpAuditMetadata.builder()
                    .rowCount(1)
                    .entityRef(accountId)
                    .entityRef(customerId)
                    .param("accountDefaulted", chosen.defaulted())
                    .build();
            McpToolAudit.emitInvoked(
                "get_trust_balance", meta, auditService, metrics, McpToolAudit.elapsed(startNanos));
            return dto;
          } catch (ModuleNotEnabledException e) {
            return McpToolErrors.asResult(McpError.moduleDisabled(TRUST_MODULE), objectMapper);
          } catch (ResourceNotFoundException e) {
            // the non-leaking message names only the ids the call took, and never says which
            String noun =
                customerId == null
                    ? "trust account"
                    : trustAccountId == null ? "client" : "trust account or client";
            return McpToolErrors.asResult(McpError.notFound(noun), objectMapper);
          }
        });
  }

  /**
   * FD-13 / X2: the client's total held in trust across every account, from the same one-snapshot
   * read as the client's Trust tab — the totals are the sums of the rows returned, undated (D-209).
   */
  private McpTrustBalanceDto clientBalanceAcrossAccounts(UUID customerId, long startNanos) {
    var balances = clientTrustBalancesService.forClient(customerId, null, null);
    var rows =
        balances.accounts().stream()
            .map(
                a ->
                    new McpTrustBalanceDto.AccountRow(
                        a.trustAccountId(),
                        a.accountName(),
                        McpTrustAccountDto.masked(a.accountNumberLast4()),
                        minor(a.generalBalance()),
                        minor(a.investedBalance())))
            .toList();
    var meta =
        McpAuditMetadata.builder()
            .rowCount(rows.size())
            .entityRefs(rows.stream().map(McpTrustBalanceDto.AccountRow::trustAccountId).toList())
            .entityRef(customerId)
            .build();
    McpToolAudit.emitInvoked(
        "get_trust_balance", meta, auditService, metrics, McpToolAudit.elapsed(startNanos));
    return new McpTrustBalanceDto(
        null,
        customerId,
        minor(balances.generalTotal()),
        balances.currency(),
        minor(balances.investedTotal()),
        null,
        null,
        null,
        null,
        null,
        null,
        rows);
  }

  private static long minor(BigDecimal amount) {
    return amount.movePointRight(2).longValueExact();
  }

  @McpTool(
      name = "list_trust_transactions",
      description =
          "List a client's trust transactions on one trust account, newest first. When"
              + " trustAccountId is omitted, the firm's default trust banking account is used (the"
              + " primary, else the first open banking account) and the result says which in"
              + " accountUsed. clientAccountIds lists every trust account the client has"
              + " transactions on — call again with one of them as trustAccountId for that"
              + " account's history. Money is returned as minor units plus a currency code."
              + " Paginated — page size capped at 50. Requires the VIEW_TRUST capability and the"
              + " trust-accounting module. On a trust banking account this includes a section"
              + " 86(4) placement and its return; on an investment account, the client's"
              + " investment rows (ledger CLIENT_INVESTMENT).")
  public Object listTrustTransactions(
      @McpToolParam(description = "Client (customer) id.") UUID customerId,
      @McpToolParam(
              required = false,
              description = "Trust account id — omit for the firm's default trust banking account.")
          UUID trustAccountId,
      @McpToolParam(required = false, description = "Zero-based page index (default 0).")
          Integer page,
      @McpToolParam(required = false, description = "Page size, capped at 50 (default 50).")
          Integer size) {
    if (!enablement.effectiveState()) {
      return McpToolErrors.asResult(McpError.notEnabled(), objectMapper);
    }
    return McpCapabilityGuard.gatedTool(
        CAP_VIEW_TRUST,
        "list_trust_transactions",
        auditService,
        metrics,
        objectMapper,
        startNanos -> {
          // AU-1: an omitted page or size arrives as null (never unbox it; D-201)
          int clampedSize =
              McpPagination.clampSize(size == null ? 0 : size, McpPagination.DEFAULT_MAX_SIZE);
          int clampedPage = page == null ? 0 : Math.max(page, 0);
          try {
            var accounts = trustAccountService.listTrustAccounts(true);
            var chosen = choose(trustAccountId, accounts);
            if (chosen == null) {
              return accountMissing(trustAccountId, "trust account");
            }
            UUID accountId = chosen.account().id();
            String currency = orgSettingsService.getDefaultCurrency();
            var txPage =
                clientLedgerService.getClientTransactionHistory(
                    customerId,
                    accountId,
                    ClientHistoryFilter.NONE,
                    PageRequest.of(clampedPage, clampedSize));
            var items =
                txPage.getContent().stream()
                    .map(tx -> McpTrustTransactionItem.from(tx, currency))
                    .toList();
            var result =
                new McpTrustTransactionPage(
                    items,
                    txPage.getNumber(),
                    txPage.getSize(),
                    txPage.getTotalElements(),
                    txPage.hasNext(),
                    AccountUsed.of(chosen.account(), chosen.defaulted()),
                    inAccountOrder(clientLedgerService.clientAccountIds(customerId), accounts));
            var meta =
                McpAuditMetadata.builder()
                    .rowCount(items.size())
                    .entityRef(accountId)
                    .entityRef(customerId)
                    .param("accountDefaulted", chosen.defaulted())
                    .build();
            McpToolAudit.emitInvoked(
                "list_trust_transactions",
                meta,
                auditService,
                metrics,
                McpToolAudit.elapsed(startNanos));
            return result;
          } catch (ModuleNotEnabledException e) {
            return McpToolErrors.asResult(McpError.moduleDisabled(TRUST_MODULE), objectMapper);
          } catch (ResourceNotFoundException e) {
            return McpToolErrors.asResult(McpError.notFound("trust account"), objectMapper);
          }
        });
  }

  /** The account an account-level read uses, and whether it was defaulted (ADR-409). */
  private record Chosen(TrustAccountResponse account, boolean defaulted) {}

  /**
   * The requested account, else the firm's default; null when the requested id is not one of the
   * firm's accounts (unknown, or another firm's — schema-per-tenant) or there is no default.
   */
  private static Chosen choose(UUID requested, List<TrustAccountResponse> accounts) {
    if (requested != null) {
      return accounts.stream()
          .filter(a -> a.id().equals(requested))
          .findFirst()
          .map(a -> new Chosen(a, false))
          .orElse(null);
    }
    return accounts.stream()
        .filter(TrustAccountResponse::isDefault)
        .findFirst()
        .map(a -> new Chosen(a, true))
        .orElse(null);
  }

  /** No account to read: no default when none was asked for, else a non-leaking not_found. */
  private Object accountMissing(UUID requested, String noun) {
    McpError error =
        requested == null ? McpError.noOpenTrustBankingAccount() : McpError.notFound(noun);
    return McpToolErrors.asResult(error, objectMapper);
  }

  /** {@code ids} in the firm's fixed account order (§20.3.1.7). */
  private static List<UUID> inAccountOrder(
      List<UUID> ids, List<TrustAccountResponse> accountsInOrder) {
    var wanted = new HashSet<>(ids);
    return accountsInOrder.stream().map(TrustAccountResponse::id).filter(wanted::contains).toList();
  }
}
