package io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.transaction;

import io.b2mash.b2b.b2bstrawman.multitenancy.RequestScopes;
import io.b2mash.b2b.b2bstrawman.orgrole.RequiresCapability;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.idempotency.IdempotentTrustWrite;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.transaction.TrustTransactionService.CashbookBalanceResponse;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.transaction.TrustTransactionService.RecordDepositRequest;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.transaction.TrustTransactionService.RecordFeeTransferRequest;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.transaction.TrustTransactionService.RecordPaymentRequest;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.transaction.TrustTransactionService.RecordRefundRequest;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.transaction.TrustTransactionService.RecordTransferRequest;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.transaction.TrustTransactionService.RejectRequest;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.transaction.TrustTransactionService.ReverseRequest;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.transaction.TrustTransactionService.TrustTransactionResponse;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.transaction.dto.PendingApprovalResponse;
import jakarta.validation.Valid;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class TrustTransactionController {

  private final TrustTransactionService trustTransactionService;

  public TrustTransactionController(TrustTransactionService trustTransactionService) {
    this.trustTransactionService = trustTransactionService;
  }

  // --- Transaction Endpoints (under /api/trust-accounts/{accountId}/transactions) ---

  @GetMapping("/api/trust-accounts/{accountId}/transactions")
  @RequiresCapability("VIEW_TRUST")
  public ResponseEntity<Page<TrustTransactionResponse>> listTransactions(
      @PathVariable UUID accountId,
      @RequestParam(required = false) UUID matterId,
      @RequestParam(required = false) String type,
      @RequestParam(required = false) String status,
      @RequestParam(required = false) TrustLedger ledger,
      @RequestParam(required = false) UUID clientId,
      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
          LocalDate dateFrom,
      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
          LocalDate dateTo,
      @RequestParam(defaultValue = "false") boolean excludeLinked,
      Pageable pageable) {
    return ResponseEntity.ok(
        trustTransactionService.listTransactions(
            accountId,
            matterId,
            type,
            status,
            ledger,
            clientId,
            dateFrom,
            dateTo,
            excludeLinked,
            pageable));
  }

  @GetMapping("/api/trust-accounts/{accountId}/transactions/{id}")
  @RequiresCapability("VIEW_TRUST")
  public ResponseEntity<TrustTransactionResponse> getTransaction(
      @PathVariable UUID accountId, @PathVariable UUID id) {
    return ResponseEntity.ok(trustTransactionService.getTransactionById(accountId, id));
  }

  @PostMapping("/api/trust-accounts/{accountId}/transactions/deposit")
  @IdempotentTrustWrite
  @RequiresCapability("MANAGE_TRUST")
  public ResponseEntity<TrustTransactionResponse> recordDeposit(
      @PathVariable UUID accountId, @Valid @RequestBody RecordDepositRequest request) {
    return ResponseEntity.status(HttpStatus.CREATED)
        .body(trustTransactionService.recordDeposit(accountId, request));
  }

  @PostMapping("/api/trust-accounts/{accountId}/transactions/payment")
  @IdempotentTrustWrite
  @RequiresCapability("MANAGE_TRUST")
  public ResponseEntity<TrustTransactionResponse> recordPayment(
      @PathVariable UUID accountId, @Valid @RequestBody RecordPaymentRequest request) {
    return ResponseEntity.status(HttpStatus.CREATED)
        .body(trustTransactionService.recordPayment(accountId, request));
  }

  @PostMapping("/api/trust-accounts/{accountId}/transactions/transfer")
  @IdempotentTrustWrite
  @RequiresCapability("MANAGE_TRUST")
  public ResponseEntity<List<TrustTransactionResponse>> recordTransfer(
      @PathVariable UUID accountId, @Valid @RequestBody RecordTransferRequest request) {
    return ResponseEntity.status(HttpStatus.CREATED)
        .body(trustTransactionService.recordTransfer(accountId, request));
  }

  @PostMapping("/api/trust-accounts/{accountId}/transactions/fee-transfer")
  @IdempotentTrustWrite
  @RequiresCapability("MANAGE_TRUST")
  public ResponseEntity<TrustTransactionResponse> recordFeeTransfer(
      @PathVariable UUID accountId, @Valid @RequestBody RecordFeeTransferRequest request) {
    return ResponseEntity.status(HttpStatus.CREATED)
        .body(trustTransactionService.recordFeeTransfer(accountId, request));
  }

  @PostMapping("/api/trust-accounts/{accountId}/transactions/refund")
  @IdempotentTrustWrite
  @RequiresCapability("MANAGE_TRUST")
  public ResponseEntity<TrustTransactionResponse> recordRefund(
      @PathVariable UUID accountId, @Valid @RequestBody RecordRefundRequest request) {
    return ResponseEntity.status(HttpStatus.CREATED)
        .body(trustTransactionService.recordRefund(accountId, request));
  }

  // --- Approval Endpoints (under /api/trust-transactions/{id}) ---

  @PostMapping("/api/trust-transactions/{id}/approve")
  @IdempotentTrustWrite
  @RequiresCapability("APPROVE_TRUST_PAYMENT")
  public ResponseEntity<TrustTransactionResponse> approveTransaction(@PathVariable UUID id) {
    return ResponseEntity.ok(
        trustTransactionService.approveTransaction(id, RequestScopes.requireMemberId()));
  }

  @PostMapping("/api/trust-transactions/{id}/reject")
  @IdempotentTrustWrite
  @RequiresCapability("APPROVE_TRUST_PAYMENT")
  public ResponseEntity<TrustTransactionResponse> rejectTransaction(
      @PathVariable UUID id, @Valid @RequestBody RejectRequest request) {
    return ResponseEntity.ok(
        trustTransactionService.rejectTransaction(
            id, RequestScopes.requireMemberId(), request.reason()));
  }

  @PostMapping("/api/trust-transactions/{id}/reverse")
  @IdempotentTrustWrite
  @RequiresCapability("MANAGE_TRUST")
  public ResponseEntity<TrustTransactionResponse> reverseTransaction(
      @PathVariable UUID id, @Valid @RequestBody ReverseRequest request) {
    return ResponseEntity.status(HttpStatus.CREATED)
        .body(trustTransactionService.reverseTransaction(id, request));
  }

  // --- Query Endpoints ---

  /** 680A: what awaits approval on any account. Seeing is not approving (X1). */
  @GetMapping("/api/trust-pending-approvals")
  @RequiresCapability("VIEW_TRUST")
  public ResponseEntity<Page<PendingApprovalResponse>> listPendingApprovals(Pageable pageable) {
    return ResponseEntity.ok(trustTransactionService.listPendingApprovals(pageable));
  }

  @GetMapping("/api/trust-accounts/{accountId}/pending-approvals")
  @RequiresCapability("VIEW_TRUST")
  public ResponseEntity<List<TrustTransactionResponse>> getPendingApprovals(
      @PathVariable UUID accountId) {
    return ResponseEntity.ok(trustTransactionService.getPendingApprovals(accountId));
  }

  @GetMapping("/api/trust-accounts/{accountId}/cashbook-balance")
  @RequiresCapability("VIEW_TRUST")
  public ResponseEntity<CashbookBalanceResponse> getCashbookBalance(
      @PathVariable UUID accountId, @RequestParam(required = false) LocalDate asAt) {
    return ResponseEntity.ok(trustTransactionService.getCashbookBalance(accountId, asAt));
  }
}
