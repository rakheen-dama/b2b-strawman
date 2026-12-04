package io.b2mash.b2b.b2bstrawman.reporting;

import io.b2mash.b2b.b2bstrawman.audit.AuditEventBuilder;
import io.b2mash.b2b.b2bstrawman.audit.AuditEventRecord;
import io.b2mash.b2b.b2bstrawman.exception.ForbiddenException;
import io.b2mash.b2b.b2bstrawman.exception.InvalidStateException;
import io.b2mash.b2b.b2bstrawman.exception.ResourceNotFoundException;
import io.b2mash.b2b.b2bstrawman.multitenancy.RequestScopes;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ReportExecutionService {

  /** The audit-detail key that marks a generation of a confidential report (FU-95-7b). */
  public static final String FULL_ACCOUNT_NUMBERS_FLAG = "containsFullAccountNumbers";

  private final Map<String, ReportQuery> queryMap;
  private final ReportDefinitionRepository reportDefinitionRepository;

  public ReportExecutionService(
      List<ReportQuery> queries, ReportDefinitionRepository reportDefinitionRepository) {
    this.queryMap =
        queries.stream()
            .collect(
                Collectors.toMap(
                    ReportQuery::getSlug,
                    Function.identity(),
                    (existing, duplicate) -> {
                      throw new IllegalStateException(
                          "Duplicate ReportQuery slug '"
                              + existing.getSlug()
                              + "': "
                              + existing.getClass().getSimpleName()
                              + " and "
                              + duplicate.getClass().getSimpleName());
                    }));
    this.reportDefinitionRepository = reportDefinitionRepository;
  }

  /** True if the current caller holds every extra capability the report's query requires. */
  public boolean canAccess(String slug) {
    return missingCapabilities(slug).isEmpty();
  }

  /**
   * Throws 403 when the caller lacks an extra capability the report requires (e.g. VIEW_TRUST; for
   * the reports that print full account numbers also MANAGE_TRUST — FU-95-7b).
   */
  public void assertCanAccess(String slug) {
    var missing = missingCapabilities(slug);
    if (!missing.isEmpty()) {
      throw new ForbiddenException(
          "Insufficient permissions",
          "This report requires the "
              + String.join(" and ", missing)
              + (missing.size() == 1 ? " capability" : " capabilities"));
    }
  }

  /** The report's required capabilities the caller does not hold, sorted (empty: allowed). */
  private List<String> missingCapabilities(String slug) {
    var query = queryMap.get(slug);
    if (query == null) {
      return List.of();
    }
    return query.requiredCapabilities().stream()
        .filter(capability -> !RequestScopes.hasCapability(capability))
        .sorted()
        .toList();
  }

  /**
   * True when the report prints full trust bank or investment account numbers ({@link
   * ReportQuery#confidential()}, FU-95-7b): its outputs carry the confidential notice and its audit
   * rows the {@value #FULL_ACCOUNT_NUMBERS_FLAG} flag.
   */
  public boolean isConfidential(String slug) {
    var query = queryMap.get(slug);
    return query != null && query.confidential();
  }

  /**
   * A report audit row ({@code REPORT_GENERATED} / {@code REPORT_EXPORTED}) for one generation: the
   * slug, parameters, format and row count — and, for a confidential report, {@value
   * #FULL_ACCOUNT_NUMBERS_FLAG}{@code : true}, so the trail can be filtered for the generations
   * that carried full account numbers (FU-95-7b). The numbers themselves are never logged.
   */
  AuditEventRecord reportAudit(
      String eventType,
      ReportDefinition definition,
      Map<String, Object> parameters,
      String format,
      long rowCount) {
    var details = new LinkedHashMap<String, Object>();
    details.put("slug", definition.getSlug());
    details.put("parameters", parameters);
    details.put("format", format);
    details.put("rowCount", rowCount);
    if (isConfidential(definition.getSlug())) {
      details.put(FULL_ACCOUNT_NUMBERS_FLAG, true);
    }
    return AuditEventBuilder.builder()
        .eventType(eventType)
        .entityType("REPORT")
        .entityId(definition.getId())
        .details(details)
        .build();
  }

  /**
   * Runs a report query with pagination and returns the {@code REPORT_GENERATED} row with it, not
   * logged: on the HTTP path this runs inside {@link ReportExportService}'s read-only transaction,
   * where a joined write is never flushed. {@link ReportRunService} writes the row after that
   * transaction has committed (Phase 92 FU-12).
   */
  @Transactional
  public AuditedReport<ReportExecutionResponse> execute(
      String slug, Map<String, Object> parameters, Pageable pageable) {
    var definition =
        reportDefinitionRepository
            .findBySlug(slug)
            .orElseThrow(() -> new ResourceNotFoundException("ReportDefinition", slug));

    assertCanAccess(slug);
    var query = queryMap.get(slug);
    if (query == null) {
      throw new InvalidStateException(
          "Report not executable", "No query implementation registered for report slug: " + slug);
    }

    var result = query.execute(parameters, pageable);

    var audit =
        reportAudit("REPORT_GENERATED", definition, parameters, "preview", result.totalElements());

    return new AuditedReport<>(toResponse(definition, parameters, result, pageable), audit);
  }

  /**
   * Execute report for export (PDF/CSV). No pagination. Audit logging (REPORT_EXPORTED) is done by
   * {@link ReportExportService} after rendering completes, because it knows the export format.
   */
  @Transactional(readOnly = true)
  public ReportResult executeForExport(String slug, Map<String, Object> parameters) {
    var definition =
        reportDefinitionRepository
            .findBySlug(slug)
            .orElseThrow(() -> new ResourceNotFoundException("ReportDefinition", slug));

    assertCanAccess(slug);
    var query = queryMap.get(slug);
    if (query == null) {
      throw new InvalidStateException(
          "Report not executable", "No query implementation registered for report slug: " + slug);
    }
    return query.executeAll(parameters);
  }

  @SuppressWarnings("unchecked")
  private ReportExecutionResponse toResponse(
      ReportDefinition definition,
      Map<String, Object> parameters,
      ReportResult result,
      Pageable pageable) {
    var colDefs = definition.getColumnDefinitions();
    var rawColumns = colDefs.get("columns");
    if (rawColumns == null) {
      throw new InvalidStateException(
          "Invalid report definition",
          "ReportDefinition '"
              + definition.getSlug()
              + "' has invalid column_definitions: missing 'columns' array");
    }
    var columns =
        ((List<Map<String, String>>) rawColumns)
            .stream()
                .map(
                    c ->
                        new ColumnDefinition(
                            c.get("key"), c.get("label"), c.get("type"), c.get("format")))
                .toList();

    return new ReportExecutionResponse(
        definition.getName(),
        parameters,
        Instant.now().toString(),
        columns,
        result.rows(),
        result.summary(),
        isConfidential(definition.getSlug()),
        new ReportExecutionResponse.PaginationInfo(
            pageable.getPageNumber(),
            pageable.getPageSize(),
            result.totalElements(),
            result.totalPages()));
  }
}
