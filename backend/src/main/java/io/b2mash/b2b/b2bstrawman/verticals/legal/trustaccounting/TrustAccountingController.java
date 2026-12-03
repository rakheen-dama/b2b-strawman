package io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting;

import io.b2mash.b2b.b2bstrawman.orgrole.RequiresCapability;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.TrustAccountCloseGuard.CloseCheck;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.TrustAccountService.CreateTrustAccountRequest;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.TrustAccountService.MakePrimaryRequest;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.TrustAccountService.TrustAccountNumberResponse;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.TrustAccountService.TrustAccountResponse;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.TrustAccountService.UpdateTrustAccountRequest;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.idempotency.IdempotentTrustWrite;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Controller for the trust accounting module. */
@RestController
@RequestMapping("/api/trust-accounts")
public class TrustAccountingController {

  private final TrustAccountService trustAccountService;

  public TrustAccountingController(TrustAccountService trustAccountService) {
    this.trustAccountService = trustAccountService;
  }

  @GetMapping
  @RequiresCapability("VIEW_TRUST")
  public ResponseEntity<List<TrustAccountResponse>> list(
      @RequestParam(defaultValue = "false") boolean includeClosed) {
    return ResponseEntity.ok(trustAccountService.listTrustAccounts(includeClosed));
  }

  @GetMapping("/{id}")
  @RequiresCapability("VIEW_TRUST")
  public ResponseEntity<TrustAccountResponse> getById(@PathVariable UUID id) {
    return ResponseEntity.ok(trustAccountService.getTrustAccount(id));
  }

  /**
   * FU-95-7 (XC-2): the full account number, which no other response carries — for the Settings
   * edit dialog, so only for a member who may manage the account.
   */
  @GetMapping("/{id}/account-number")
  @RequiresCapability("MANAGE_TRUST")
  public ResponseEntity<TrustAccountNumberResponse> getAccountNumber(@PathVariable UUID id) {
    return ResponseEntity.ok(trustAccountService.getTrustAccountNumber(id));
  }

  @PostMapping
  @IdempotentTrustWrite
  @RequiresCapability("MANAGE_TRUST")
  public ResponseEntity<TrustAccountResponse> create(
      @Valid @RequestBody CreateTrustAccountRequest request) {
    return ResponseEntity.status(HttpStatus.CREATED)
        .body(trustAccountService.createTrustAccount(request));
  }

  @PutMapping("/{id}")
  @IdempotentTrustWrite
  @RequiresCapability("MANAGE_TRUST")
  public ResponseEntity<TrustAccountResponse> update(
      @PathVariable UUID id, @Valid @RequestBody UpdateTrustAccountRequest request) {
    return ResponseEntity.ok(trustAccountService.updateTrustAccount(id, request));
  }

  @PostMapping("/{id}/make-primary")
  @IdempotentTrustWrite
  @RequiresCapability("MANAGE_TRUST")
  public ResponseEntity<TrustAccountResponse> makePrimary(
      @PathVariable UUID id, @Valid @RequestBody MakePrimaryRequest request) {
    return ResponseEntity.ok(trustAccountService.makePrimary(id, request));
  }

  @GetMapping("/{id}/close-check")
  @RequiresCapability("MANAGE_TRUST")
  public ResponseEntity<CloseCheck> closeCheck(@PathVariable UUID id) {
    return ResponseEntity.ok(trustAccountService.closeCheck(id));
  }

  @PostMapping("/{id}/close")
  @IdempotentTrustWrite
  @RequiresCapability("MANAGE_TRUST")
  public ResponseEntity<TrustAccountResponse> close(@PathVariable UUID id) {
    return ResponseEntity.ok(trustAccountService.closeTrustAccount(id));
  }
}
