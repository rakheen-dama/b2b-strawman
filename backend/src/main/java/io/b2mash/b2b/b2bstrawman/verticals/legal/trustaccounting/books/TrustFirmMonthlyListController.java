package io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.books;

import io.b2mash.b2b.b2bstrawman.orgrole.RequiresCapability;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.books.FirmMonthlyListResponse.FirmMonthlyListSummary;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

/**
 * The stored firm-wide monthly trust creditor lists (Phase 95 683B, §20.4, ADR-408). Read-only,
 * {@code VIEW_TRUST} (X1): a list is written only by the completion that locks the month's last
 * account, never through an endpoint.
 */
@RestController
public class TrustFirmMonthlyListController {

  private final FirmMonthlyListService firmMonthlyListService;

  public TrustFirmMonthlyListController(FirmMonthlyListService firmMonthlyListService) {
    this.firmMonthlyListService = firmMonthlyListService;
  }

  @GetMapping("/api/trust-firm-monthly-lists")
  @RequiresCapability("VIEW_TRUST")
  public ResponseEntity<List<FirmMonthlyListSummary>> list() {
    return ResponseEntity.ok(firmMonthlyListService.list());
  }

  @GetMapping("/api/trust-firm-monthly-lists/{id}")
  @RequiresCapability("VIEW_TRUST")
  public ResponseEntity<FirmMonthlyListResponse> get(
      @PathVariable UUID id,
      @PageableDefault(size = FirmCreditorListService.DEFAULT_PAGE_SIZE) Pageable pageable) {
    return ResponseEntity.ok(firmMonthlyListService.get(id, pageable));
  }
}
