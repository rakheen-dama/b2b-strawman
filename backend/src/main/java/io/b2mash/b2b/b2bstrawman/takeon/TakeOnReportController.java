package io.b2mash.b2b.b2bstrawman.takeon;

import io.b2mash.b2b.b2bstrawman.orgrole.RequiresCapability;
import io.b2mash.b2b.b2bstrawman.takeon.TakeOnReportService.TakeOnReportDownload;
import io.b2mash.b2b.b2bstrawman.takeon.TakeOnReportService.TakeOnReportResponse;
import io.b2mash.b2b.b2bstrawman.takeon.TakeOnReportService.TakeOnReportSummaryResponse;
import java.util.List;
import java.util.UUID;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * The trust take-on reports (Phase 93 657C, §17.4.2, P-12): the list and the snapshot as JSON.
 * Never {@code ReportingController}'s {@code FINANCIAL_VISIBILITY} (the Phase 92 R-2 defect, X1).
 *
 * <p>FU-95-7c: every endpoint needs {@code MANAGE_TRUST} (here) and {@code VIEW_TRUST} (the
 * balances, in {@link TakeOnReportService}). The report prints the full trust and investment
 * account numbers — the stored snapshot, PDF and CSV are immutable, hash-pinned evidence, so they
 * are never masked — and a full number is otherwise readable only through {@code GET
 * /api/trust-accounts/{id}/account-number} ({@code MANAGE_TRUST}, XC-2). The list needs it too: a
 * member who cannot open a report is not shown a list of them.
 *
 * <p>657D: the PDF and CSV downloads (200 with the file; 202 + {@code Retry-After} while it is
 * being rendered; 409 {@code REPORT_RENDER_FAILED} once the render gave up) and "Try again".
 */
@RestController
public class TakeOnReportController {

  private final TakeOnReportService reportService;

  public TakeOnReportController(TakeOnReportService reportService) {
    this.reportService = reportService;
  }

  @GetMapping("/api/take-on/reports")
  @RequiresCapability("MANAGE_TRUST")
  public ResponseEntity<List<TakeOnReportSummaryResponse>> list(
      @RequestParam(required = false) UUID trustAccountId) {
    return ResponseEntity.ok(reportService.list(trustAccountId));
  }

  @GetMapping("/api/take-on/reports/{reportId}")
  @RequiresCapability("MANAGE_TRUST")
  public ResponseEntity<TakeOnReportResponse> get(@PathVariable UUID reportId) {
    return ResponseEntity.ok(reportService.get(reportId));
  }

  @GetMapping("/api/take-on/reports/{reportId}/pdf")
  @RequiresCapability("MANAGE_TRUST")
  public ResponseEntity<byte[]> pdf(@PathVariable UUID reportId) {
    return attachment(reportService.download(reportId, TakeOnReportFile.Format.PDF));
  }

  @GetMapping("/api/take-on/reports/{reportId}/csv")
  @RequiresCapability("MANAGE_TRUST")
  public ResponseEntity<byte[]> csv(@PathVariable UUID reportId) {
    return attachment(reportService.download(reportId, TakeOnReportFile.Format.CSV));
  }

  @PostMapping("/api/take-on/reports/{reportId}/render")
  @RequiresCapability("MANAGE_TRUST")
  public ResponseEntity<TakeOnReportResponse> render(@PathVariable UUID reportId) {
    return ResponseEntity.ok(reportService.retryRender(reportId));
  }

  private static ResponseEntity<byte[]> attachment(TakeOnReportDownload file) {
    return ResponseEntity.ok()
        .contentType(MediaType.parseMediaType(file.contentType()))
        .header(
            HttpHeaders.CONTENT_DISPOSITION,
            ContentDisposition.attachment().filename(file.fileName()).build().toString())
        .body(file.bytes());
  }
}
