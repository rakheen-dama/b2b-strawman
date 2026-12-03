package io.b2mash.b2b.b2bstrawman.reporting;

import java.util.List;
import java.util.Map;

public record ReportResult(
    List<Map<String, Object>> rows,
    Map<String, Object> summary,
    long totalElements,
    int totalPages) {

  /**
   * An optional summary entry naming what the report is about (Phase 95 follow-up 3): an ordered
   * map of printed label to value ("Client" → "Sipho Dlamini"). The CSV export writes each as a
   * {@code # label: value} metadata line after the parameters; a report's template prints them in
   * its header. A nested map, so the report screen shows no stat card for it.
   */
  public static final String HEADER = "header";

  /** Convenience constructor for unpaginated results. */
  public ReportResult(List<Map<String, Object>> rows, Map<String, Object> summary) {
    this(rows, summary, rows.size(), 1);
  }
}
