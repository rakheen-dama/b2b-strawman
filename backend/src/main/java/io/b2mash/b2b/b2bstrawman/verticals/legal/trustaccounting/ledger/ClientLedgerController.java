package io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.ledger;

import io.b2mash.b2b.b2bstrawman.orgrole.RequiresCapability;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.ledger.ClientLedgerService.ActiveClientsResponse;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.ledger.ClientLedgerService.ClientHistoryFilter;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.ledger.ClientLedgerService.ClientLedgerCardResponse;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.ledger.ClientLedgerService.ClientLedgerListFilter;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.ledger.ClientLedgerService.LedgerStatementResponse;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.ledger.ClientLedgerService.TotalBalanceResponse;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.ledger.ClientTrustBalancesService.ClientTrustBalances;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.transaction.TrustTransactionService.TrustTransactionResponse;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class ClientLedgerController {

  private final ClientLedgerService clientLedgerService;
  private final ClientTrustBalancesService clientTrustBalancesService;

  public ClientLedgerController(
      ClientLedgerService clientLedgerService,
      ClientTrustBalancesService clientTrustBalancesService) {
    this.clientLedgerService = clientLedgerService;
    this.clientTrustBalancesService = clientTrustBalancesService;
  }

  @GetMapping("/api/trust-accounts/{accountId}/client-ledgers")
  @RequiresCapability("VIEW_TRUST")
  public ResponseEntity<Page<ClientLedgerCardResponse>> listClientLedgers(
      @PathVariable UUID accountId,
      @RequestParam(defaultValue = "false") boolean nonZeroOnly,
      @RequestParam(required = false) String search,
      Pageable pageable) {
    return ResponseEntity.ok(
        clientLedgerService.listClientLedgers(
            accountId, new ClientLedgerListFilter(nonZeroOnly, search), pageable));
  }

  /** The trust dashboard's firm-wide Active Clients figure (D-133). */
  @GetMapping("/api/trust-active-clients")
  @RequiresCapability("VIEW_TRUST")
  public ResponseEntity<ActiveClientsResponse> countActiveClients() {
    return ResponseEntity.ok(clientLedgerService.countActiveClients());
  }

  @GetMapping("/api/trust-accounts/{accountId}/client-ledgers/{clientId}")
  @RequiresCapability("VIEW_TRUST")
  public ResponseEntity<ClientLedgerCardResponse> getByCustomer(
      @PathVariable UUID accountId, @PathVariable UUID clientId) {
    return ResponseEntity.ok(clientLedgerService.getClientLedger(clientId, accountId));
  }

  @GetMapping("/api/trust-accounts/{accountId}/client-ledgers/{clientId}/history")
  @RequiresCapability("VIEW_TRUST")
  public ResponseEntity<Page<TrustTransactionResponse>> getHistory(
      @PathVariable UUID accountId,
      @PathVariable UUID clientId,
      @RequestParam(required = false) String type,
      @RequestParam(required = false) String status,
      @RequestParam(required = false) LocalDate dateFrom,
      @RequestParam(required = false) LocalDate dateTo,
      Pageable pageable) {
    return ResponseEntity.ok(
        clientLedgerService.getClientTransactionHistory(
            clientId,
            accountId,
            new ClientHistoryFilter(type, status, dateFrom, dateTo),
            pageable));
  }

  @GetMapping("/api/trust-accounts/{accountId}/client-ledgers/{clientId}/statement")
  @RequiresCapability("VIEW_TRUST")
  public ResponseEntity<LedgerStatementResponse> getStatement(
      @PathVariable UUID accountId,
      @PathVariable UUID clientId,
      @RequestParam LocalDate startDate,
      @RequestParam LocalDate endDate) {
    return ResponseEntity.ok(
        clientLedgerService.getClientLedgerStatement(clientId, accountId, startDate, endDate));
  }

  @GetMapping("/api/trust-accounts/{accountId}/total-balance")
  @RequiresCapability("VIEW_TRUST")
  public ResponseEntity<TotalBalanceResponse> getTotalBalance(
      @PathVariable UUID accountId, @RequestParam(required = false) LocalDate asAt) {
    return ResponseEntity.ok(clientLedgerService.getTotalTrustBalance(accountId, asAt));
  }

  /** The client's trust money on every account, one row per account (681A, ADR-406). */
  @GetMapping("/api/clients/{clientId}/trust-balances")
  @RequiresCapability("VIEW_TRUST")
  public ResponseEntity<ClientTrustBalances> getClientTrustBalances(
      @PathVariable UUID clientId,
      @RequestParam(required = false) LocalDate asAt,
      @RequestParam(required = false) LocalDate activitySince) {
    return ResponseEntity.ok(clientTrustBalancesService.forClient(clientId, asAt, activitySince));
  }
}
