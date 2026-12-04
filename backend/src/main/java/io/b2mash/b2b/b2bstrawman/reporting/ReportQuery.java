package io.b2mash.b2b.b2bstrawman.reporting;

import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.springframework.data.domain.Pageable;

public interface ReportQuery {

  /** The slug that links this query to a ReportDefinition. */
  String getSlug();

  /** Execute the report with pagination (for HTML preview). */
  ReportResult execute(Map<String, Object> parameters, Pageable pageable);

  /** Execute the report without pagination (for PDF/CSV export). */
  ReportResult executeAll(Map<String, Object> parameters);

  /**
   * An additional capability (beyond FINANCIAL_VISIBILITY) the caller must hold to see this report,
   * e.g. VIEW_TRUST for reports that expose trust figures. Enforced by ReportExecutionService.
   */
  default Optional<String> requiredCapability() {
    return Optional.empty();
  }

  /**
   * Every capability (beyond FINANCIAL_VISIBILITY) the caller must hold to see or generate this
   * report: by default {@link #requiredCapability()} alone. Enforced by ReportExecutionService on
   * every entry point, and the report listing hides a report its caller cannot generate. FU-95-7b:
   * the reports that print full account numbers add MANAGE_TRUST to VIEW_TRUST.
   */
  default Set<String> requiredCapabilities() {
    return requiredCapability().map(Set::of).orElse(Set.of());
  }

  /**
   * True for a report whose output prints full trust bank or investment account numbers (FU-95-7b,
   * G95-1: the Section 35 auditor export and the investment register). Its outputs carry the
   * confidential notice (PDF and HTML banner, CSV first line, {@code confidential} on the on-screen
   * run) and its audit rows the {@code containsFullAccountNumbers} flag.
   */
  default boolean confidential() {
    return false;
  }
}
