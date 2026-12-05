package io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.reconciliation;

import io.b2mash.b2b.b2bstrawman.orgrole.RequiresCapability;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.idempotency.IdempotentTrustWrite;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.reconciliation.StatementLinePostingService.RecordFromLineRequest;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.reconciliation.StatementLinePostingService.RecordFromLineResponse;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.reconciliation.TrustReconciliationService.BankStatementResponse;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.reconciliation.TrustReconciliationService.CreateReconciliationRequest;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.reconciliation.TrustReconciliationService.ExpectedStatementRequest;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.reconciliation.TrustReconciliationService.FinalReconciliationResponse;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.reconciliation.TrustReconciliationService.MatchResult;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.reconciliation.TrustReconciliationService.TrustReconciliationResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/** Controller for bank statement import and reconciliation endpoints. */
@RestController
public class TrustReconciliationController {

  private final TrustReconciliationService trustReconciliationService;
  private final StatementLinePostingService statementLinePostingService;

  public TrustReconciliationController(
      TrustReconciliationService trustReconciliationService,
      StatementLinePostingService statementLinePostingService) {
    this.trustReconciliationService = trustReconciliationService;
    this.statementLinePostingService = statementLinePostingService;
  }

  @PostMapping(
      value = "/api/trust-accounts/{accountId}/bank-statements",
      consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
  @IdempotentTrustWrite
  @RequiresCapability("MANAGE_TRUST")
  public ResponseEntity<BankStatementResponse> importBankStatement(
      @PathVariable UUID accountId,
      @RequestParam("file") MultipartFile file,
      @RequestParam(value = "replacesStatementId", required = false) UUID replacesStatementId) {
    return ResponseEntity.status(HttpStatus.CREATED)
        .body(trustReconciliationService.importBankStatement(accountId, file, replacesStatementId));
  }

  @GetMapping("/api/trust-accounts/{accountId}/bank-statements")
  @RequiresCapability("VIEW_TRUST")
  public ResponseEntity<List<BankStatementResponse>> listBankStatements(
      @PathVariable UUID accountId,
      @RequestParam(value = "includeRetired", defaultValue = "false") boolean includeRetired) {
    return ResponseEntity.ok(
        trustReconciliationService.listBankStatements(accountId, includeRetired));
  }

  @PostMapping("/api/bank-statements/{statementId}/discard")
  @IdempotentTrustWrite
  @RequiresCapability("MANAGE_TRUST")
  public ResponseEntity<BankStatementResponse> discardBankStatement(
      @PathVariable UUID statementId, @Valid @RequestBody DiscardStatementRequest request) {
    return ResponseEntity.ok(
        trustReconciliationService.discardBankStatement(statementId, request.reason()));
  }

  @GetMapping("/api/bank-statements/{statementId}")
  @RequiresCapability("VIEW_TRUST")
  public ResponseEntity<BankStatementResponse> getBankStatement(@PathVariable UUID statementId) {
    return ResponseEntity.ok(trustReconciliationService.getBankStatement(statementId));
  }

  // --- Matching Endpoints ---

  @PostMapping("/api/bank-statements/{statementId}/auto-match")
  @IdempotentTrustWrite
  @RequiresCapability("MANAGE_TRUST")
  public ResponseEntity<MatchResult> autoMatchStatement(@PathVariable UUID statementId) {
    return ResponseEntity.ok(trustReconciliationService.autoMatchStatement(statementId));
  }

  @PostMapping("/api/bank-statement-lines/{lineId}/match")
  @IdempotentTrustWrite
  @RequiresCapability("MANAGE_TRUST")
  public ResponseEntity<Void> manualMatch(
      @PathVariable UUID lineId, @Valid @RequestBody ManualMatchRequest request) {
    trustReconciliationService.manualMatch(lineId, request.transactionId());
    return ResponseEntity.ok().build();
  }

  @PostMapping("/api/bank-statement-lines/{lineId}/record")
  @IdempotentTrustWrite
  @RequiresCapability("MANAGE_TRUST")
  public ResponseEntity<RecordFromLineResponse> recordFromLine(
      @PathVariable UUID lineId, @Valid @RequestBody RecordFromLineRequest request) {
    return ResponseEntity.status(HttpStatus.CREATED)
        .body(statementLinePostingService.recordFromLine(lineId, request));
  }

  @PostMapping("/api/bank-statement-lines/{lineId}/unmatch")
  @IdempotentTrustWrite
  @RequiresCapability("MANAGE_TRUST")
  public ResponseEntity<Void> unmatch(@PathVariable UUID lineId) {
    trustReconciliationService.unmatch(lineId);
    return ResponseEntity.ok().build();
  }

  @PostMapping("/api/bank-statement-lines/{lineId}/exclude")
  @IdempotentTrustWrite
  @RequiresCapability("MANAGE_TRUST")
  public ResponseEntity<Void> excludeLine(
      @PathVariable UUID lineId, @Valid @RequestBody ExcludeLineRequest request) {
    trustReconciliationService.excludeLine(lineId, request.reason());
    return ResponseEntity.ok().build();
  }

  // --- Reconciliation Endpoints ---

  @PostMapping("/api/trust-accounts/{accountId}/reconciliations")
  @IdempotentTrustWrite
  @RequiresCapability("MANAGE_TRUST")
  public ResponseEntity<TrustReconciliationResponse> createReconciliation(
      @PathVariable UUID accountId, @Valid @RequestBody CreateReconciliationRequest request) {
    return ResponseEntity.status(HttpStatus.CREATED)
        .body(
            trustReconciliationService.createReconciliation(
                accountId, request.periodEnd(), request.bankStatementId()));
  }

  @GetMapping("/api/trust-accounts/{accountId}/reconciliations")
  @RequiresCapability("VIEW_TRUST")
  public ResponseEntity<List<TrustReconciliationResponse>> listReconciliations(
      @PathVariable UUID accountId) {
    return ResponseEntity.ok(trustReconciliationService.listReconciliations(accountId));
  }

  /** RG-a: the months a closed account may still reconcile (none for an open account). */
  @GetMapping("/api/trust-accounts/{accountId}/final-reconciliation")
  @RequiresCapability("VIEW_TRUST")
  public ResponseEntity<FinalReconciliationResponse> finalReconciliation(
      @PathVariable UUID accountId) {
    return ResponseEntity.ok(trustReconciliationService.finalReconciliation(accountId));
  }

  @GetMapping("/api/trust-reconciliations/{reconciliationId}")
  @RequiresCapability("VIEW_TRUST")
  public ResponseEntity<TrustReconciliationResponse> getReconciliation(
      @PathVariable UUID reconciliationId) {
    return ResponseEntity.ok(trustReconciliationService.getReconciliation(reconciliationId));
  }

  @PostMapping("/api/trust-reconciliations/{reconciliationId}/calculate")
  @IdempotentTrustWrite
  @RequiresCapability("MANAGE_TRUST")
  public ResponseEntity<TrustReconciliationResponse> calculateReconciliation(
      @PathVariable UUID reconciliationId, @Valid @RequestBody ExpectedStatementRequest request) {
    return ResponseEntity.ok(
        trustReconciliationService.calculateReconciliation(
            reconciliationId, request.expectedBankStatementId()));
  }

  @PostMapping("/api/trust-reconciliations/{reconciliationId}/complete")
  @IdempotentTrustWrite
  @RequiresCapability("MANAGE_TRUST")
  public ResponseEntity<TrustReconciliationResponse> completeReconciliation(
      @PathVariable UUID reconciliationId, @Valid @RequestBody ExpectedStatementRequest request) {
    return ResponseEntity.ok(
        trustReconciliationService.completeReconciliation(
            reconciliationId, request.expectedBankStatementId()));
  }

  /**
   * FU-95-1 / D-97: discards a DRAFT reconciliation and releases the matches on its statement;
   * nothing is reversed. A completed reconciliation is refused (400).
   */
  @PostMapping("/api/trust-reconciliations/{reconciliationId}/discard")
  @IdempotentTrustWrite
  @RequiresCapability("MANAGE_TRUST")
  public ResponseEntity<Void> discardReconciliation(@PathVariable UUID reconciliationId) {
    trustReconciliationService.discardReconciliation(reconciliationId);
    return ResponseEntity.noContent().build();
  }

  // --- Request Records ---

  record ManualMatchRequest(@NotNull UUID transactionId) {}

  record ExcludeLineRequest(@NotBlank String reason) {}

  record DiscardStatementRequest(@NotBlank @Size(max = 500) String reason) {}
}
