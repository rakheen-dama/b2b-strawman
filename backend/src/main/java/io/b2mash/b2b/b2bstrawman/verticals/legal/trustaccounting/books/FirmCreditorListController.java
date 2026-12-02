package io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.books;

import io.b2mash.b2b.b2bstrawman.orgrole.RequiresCapability;
import java.time.LocalDate;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * "Trust creditors, all accounts" (Phase 95 683A, §20.4.6, ADR-408): the firm-wide Rule 54.15 list
 * for a month end. Read-only, {@code VIEW_TRUST} (X1).
 */
@RestController
public class FirmCreditorListController {

  private final FirmCreditorListService firmCreditorListService;

  public FirmCreditorListController(FirmCreditorListService firmCreditorListService) {
    this.firmCreditorListService = firmCreditorListService;
  }

  @GetMapping("/api/trust-creditors/all-accounts")
  @RequiresCapability("VIEW_TRUST")
  public ResponseEntity<FirmCreditorListResponse> get(
      @RequestParam(required = false) LocalDate periodEnd,
      @PageableDefault(size = FirmCreditorListService.DEFAULT_PAGE_SIZE) Pageable pageable) {
    return ResponseEntity.ok(firmCreditorListService.get(periodEnd, pageable));
  }
}
