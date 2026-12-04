package io.b2mash.b2b.b2bstrawman.reporting;

import io.b2mash.b2b.b2bstrawman.config.KaziTime;
import io.b2mash.b2b.b2bstrawman.settings.OrgSettingsRepository;
import io.b2mash.b2b.b2bstrawman.template.LenientStandardDialect;
import io.b2mash.b2b.b2bstrawman.template.PdfRenderingService;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.thymeleaf.TemplateEngine;
import org.thymeleaf.context.Context;
import org.thymeleaf.templatemode.TemplateMode;
import org.thymeleaf.templateresolver.StringTemplateResolver;

/**
 * Orchestrates report rendering: builds Thymeleaf context from report definition and execution
 * result, renders HTML, and converts to PDF.
 *
 * <p>Uses its own Thymeleaf engine because report templates are system-provided and trusted. They
 * use Thymeleaf utility objects like {@code #numbers} and {@code #dates}.
 *
 * <p>Report templates are full HTML documents (not fragments like document templates), so no
 * wrapHtml() is needed.
 */
@Service
public class ReportRenderingService {

  private static final int PREVIEW_ROW_LIMIT = 50;

  /**
   * The notice a confidential report's outputs carry (FU-95-7b; wording: orchestrator, to the
   * founder's list). The frontend's report screen shows the same text.
   */
  public static final String CONFIDENTIAL_NOTICE =
      "CONFIDENTIAL — contains full trust bank and investment account numbers. Share only with the"
          + " firm's trust auditor.";

  private static final Pattern HEAD_END = Pattern.compile("</head\\s*>", Pattern.CASE_INSENSITIVE);
  private static final Pattern BODY_START =
      Pattern.compile("<body(\\s[^>]*)?>", Pattern.CASE_INSENSITIVE);

  /** The per-page PDF header (a paged-media margin box) and the banner's look. */
  private static final String CONFIDENTIAL_STYLE =
      """
      <style>
          @page { @top-center { content: "%s"; font-family: Helvetica, Arial, sans-serif;
              font-size: 8px; font-weight: bold; color: #9b1c1c; vertical-align: bottom;
              padding-bottom: 4px; } }
          .kazi-confidential-notice { border: 1.5px solid #9b1c1c; background: #fdf2f2;
              color: #9b1c1c; font-family: Helvetica, Arial, sans-serif; font-size: 11px;
              font-weight: bold; padding: 6px 10px; margin: 0 0 12px 0; }
      </style>
      """
          .formatted(CONFIDENTIAL_NOTICE);

  private static final String CONFIDENTIAL_BANNER =
      "<div class=\"kazi-confidential-notice\" data-testid=\"report-confidential-notice\">"
          + CONFIDENTIAL_NOTICE
          + "</div>";

  /** An optionally negative decimal: exempt from the CSV formula guard (G89-F49). */
  private static final Pattern PLAIN_NUMBER = Pattern.compile("^-?\\d+(\\.\\d+)?$");

  private final PdfRenderingService pdfRenderingService;
  private final OrgSettingsRepository orgSettingsRepository;
  private final ReportExecutionService reportExecutionService;
  private final TemplateEngine reportTemplateEngine;

  public ReportRenderingService(
      PdfRenderingService pdfRenderingService,
      OrgSettingsRepository orgSettingsRepository,
      ReportExecutionService reportExecutionService) {
    this.pdfRenderingService = pdfRenderingService;
    this.orgSettingsRepository = orgSettingsRepository;
    this.reportExecutionService = reportExecutionService;
    this.reportTemplateEngine = createReportTemplateEngine();
  }

  /**
   * Render HTML preview from report definition + execution result. Report templates are
   * self-contained (full HTML documents with inline styles), so no wrapHtml() needed. A
   * confidential report's HTML carries the confidential notice ({@link #markConfidential}).
   */
  @Transactional(readOnly = true)
  public String renderHtml(
      ReportDefinition definition, ReportResult result, Map<String, Object> parameters) {
    Map<String, Object> context = buildContext(definition, result, parameters);
    var ctx = new Context();
    context.forEach(ctx::setVariable);
    String html = reportTemplateEngine.process(definition.getTemplateBody(), ctx);
    return reportExecutionService.isConfidential(definition.getSlug())
        ? markConfidential(html)
        : html;
  }

  /**
   * FU-95-7b (G95-1, POPIA s19): marks a confidential report's rendered HTML, whatever its template
   * (a tenant-edited template too — the notice is added here, never in the pack templates). A
   * banner opens the document (the HTML preview and page 1 of the PDF), and a CSS paged-media
   * header repeats the notice at the top of every PDF page (OpenHTMLToPDF margin box; ignored by a
   * browser). The style goes at the end of the head so that it follows the template's own; a
   * template with no head gets it with the banner, and one with no body tag gets both at the start.
   */
  static String markConfidential(String html) {
    var withStyle = insertAt(html, HEAD_END, CONFIDENTIAL_STYLE, true);
    String document = withStyle.orElse(html);
    String banner =
        withStyle.isPresent() ? CONFIDENTIAL_BANNER : CONFIDENTIAL_STYLE + CONFIDENTIAL_BANNER;
    return insertAt(document, BODY_START, banner, false).orElseGet(() -> banner + document);
  }

  /** {@code html} with {@code insert} before ({@code before}) or after the first match, if any. */
  private static Optional<String> insertAt(
      String html, Pattern tag, String insert, boolean before) {
    var matcher = tag.matcher(html);
    if (!matcher.find()) {
      return Optional.empty();
    }
    int at = before ? matcher.start() : matcher.end();
    return Optional.of(html.substring(0, at) + insert + html.substring(at));
  }

  /** Render PDF from report definition + full execution result. */
  @Transactional(readOnly = true)
  public byte[] renderPdf(
      ReportDefinition definition, ReportResult result, Map<String, Object> parameters) {
    String html = renderHtml(definition, result, parameters);
    return pdfRenderingService.htmlToPdf(html);
  }

  /**
   * Render an HTML preview of an executed report, limited to {@value #PREVIEW_ROW_LIMIT} rows.
   * {@link ReportExportService#renderPreviewHtml} loads the definition and runs the query.
   */
  public String renderPreviewHtml(
      ReportDefinition definition, ReportResult result, Map<String, Object> parameters) {
    var limitedRows =
        result.rows().size() > PREVIEW_ROW_LIMIT
            ? result.rows().subList(0, PREVIEW_ROW_LIMIT)
            : result.rows();
    var limitedResult =
        new ReportResult(
            limitedRows, result.summary(), result.totalElements(), result.totalPages());

    return renderHtml(definition, limitedResult, parameters);
  }

  /**
   * Generate a filename for the exported report based on slug and date parameters. Pattern:
   * {slug}-{dateFrom}-to-{dateTo}.{ext} or {slug}-{asOfDate}.{ext} or {slug}.{ext}
   */
  String generateFilename(String slug, Map<String, Object> parameters, String extension) {
    String filename;
    if (parameters.containsKey("dateFrom") && parameters.containsKey("dateTo")) {
      filename =
          slug
              + "-"
              + parameters.get("dateFrom")
              + "-to-"
              + parameters.get("dateTo")
              + "."
              + extension;
    } else if (parameters.containsKey("asOfDate")) {
      filename = slug + "-" + parameters.get("asOfDate") + "." + extension;
    } else {
      filename = slug + "." + extension;
    }
    return filename.replaceAll("[^a-zA-Z0-9._-]", "");
  }

  /** Write CSV to output stream from execution result + column definitions. */
  public void writeCsv(
      ReportDefinition definition,
      ReportResult result,
      Map<String, Object> parameters,
      OutputStream outputStream)
      throws IOException {
    var writer = new BufferedWriter(new OutputStreamWriter(outputStream, StandardCharsets.UTF_8));

    // FU-95-7b: a confidential report's file opens with the notice, a comment line escaped as the
    // data cells are
    if (reportExecutionService.isConfidential(definition.getSlug())) {
      writer.write(escapeCsv("# " + CONFIDENTIAL_NOTICE));
      writer.newLine();
    }

    // Metadata header. The name and the parameters (every query parameter of the export link,
    // FU-95-12) are each one CSV cell on one line, escaped as the data cells are: a comma cannot
    // open a second cell, nor a line break a new row, that a spreadsheet runs as a formula.
    writer.write(escapeCsv("# " + oneLine(definition.getName())));
    writer.newLine();
    writer.write("# Generated: " + Instant.now().toString());
    writer.newLine();
    writer.write(escapeCsv("# Parameters: " + oneLine(formatParametersForCsv(parameters))));
    writer.newLine();
    // What the report is about, by name (ReportResult.HEADER): one "# label: value" line each. The
    // value is firm-typed text (a client's name): the whole line is one CSV cell, escaped as the
    // data cells are, so a comma cannot open a second cell that a spreadsheet runs as a formula.
    if (result.summary() != null
        && result.summary().get(ReportResult.HEADER) instanceof Map<?, ?> header) {
      for (var line : header.entrySet()) {
        if (line.getValue() != null) {
          writer.write(escapeCsv("# " + oneLine(line.getKey()) + ": " + oneLine(line.getValue())));
          writer.newLine();
        }
      }
    }

    // Column headers
    var columns = getColumns(definition);
    writer.write(columns.stream().map(c -> escapeCsv(c.label())).collect(Collectors.joining(",")));
    writer.newLine();

    // Data rows
    for (var row : result.rows()) {
      writer.write(
          columns.stream()
              .map(c -> escapeCsv(formatValue(row.get(c.key()), c.type(), c.format())))
              .collect(Collectors.joining(",")));
      writer.newLine();
    }

    writer.flush();
  }

  /** A metadata value on one line: a line break in a name would end the {@code #} line early. */
  private static String oneLine(Object value) {
    return String.valueOf(value).replaceAll("[\\r\\n]+", " ");
  }

  private String escapeCsv(String value) {
    if (value == null) {
      return "";
    }
    // Defuse CSV formula injection (OWASP recommendation). A plain number such as "-10055.21" is
    // not a formula and must stay numeric in a spreadsheet (G89-F49).
    if (!value.isEmpty()
        && "=+-@\t\r".indexOf(value.charAt(0)) >= 0
        && !PLAIN_NUMBER.matcher(value).matches()) {
      value = "'" + value;
    }
    if (value.contains(",")
        || value.contains("\"")
        || value.contains("\n")
        || value.contains("\r")) {
      return "\"" + value.replace("\"", "\"\"") + "\"";
    }
    return value;
  }

  private String formatValue(Object value, String type, String format) {
    if (value == null) {
      return "";
    }
    return switch (type) {
      case "decimal", "currency" -> {
        if (value instanceof Number number) {
          if (format != null && format.contains(".")) {
            int decimals = format.length() - format.indexOf('.') - 1;
            yield String.format(Locale.ROOT, "%." + decimals + "f", number.doubleValue());
          }
          // Locale.ROOT: a CSV number is machine-readable ("-10055.21"), never the JVM locale's
          // decimal comma, which would be quoted and defused as text (PR #1752 review).
          yield String.format(Locale.ROOT, "%.2f", number.doubleValue());
        }
        yield value.toString();
      }
      case "integer" -> {
        if (value instanceof Number number) {
          yield String.valueOf(number.longValue());
        }
        yield value.toString();
      }
      default -> value.toString();
    };
  }

  private String formatParametersForCsv(Map<String, Object> parameters) {
    if (parameters == null || parameters.isEmpty()) {
      return "";
    }
    return parameters.entrySet().stream()
        .filter(e -> e.getValue() != null)
        .map(e -> e.getKey() + "=" + e.getValue())
        .collect(Collectors.joining(", "));
  }

  private Map<String, Object> buildContext(
      ReportDefinition definition, ReportResult result, Map<String, Object> parameters) {
    var settings = orgSettingsRepository.findForCurrentTenant().orElse(null);
    var context = new HashMap<String, Object>();
    context.put(
        "report",
        Map.of(
            "name",
            definition.getName(),
            "description",
            definition.getDescription() != null ? definition.getDescription() : ""));
    context.put("parameters", parameters);
    context.put("rows", result.rows());
    context.put("summary", result.summary());
    context.put(
        "generatedAt",
        DateTimeFormatter.ofPattern("dd MMM yyyy HH:mm")
            .withZone(KaziTime.ZONE)
            .format(Instant.now()));
    context.put("columns", getColumns(definition));
    if (settings != null) {
      context.put(
          "branding",
          Map.of(
              "logoS3Key",
              settings.getBranding().getLogoS3Key() != null
                  ? settings.getBranding().getLogoS3Key()
                  : "",
              "brandColor",
              settings.getBranding().getBrandColor() != null
                  ? settings.getBranding().getBrandColor()
                  : "#1a1a2e",
              "footerText",
              settings.getBranding().getDocumentFooterText() != null
                  ? settings.getBranding().getDocumentFooterText()
                  : ""));
    }
    return context;
  }

  @SuppressWarnings("unchecked")
  private List<ColumnDefinition> getColumns(ReportDefinition definition) {
    var colDefs = definition.getColumnDefinitions();
    if (colDefs == null) {
      return List.of();
    }
    var columns = (List<Map<String, String>>) colDefs.get("columns");
    if (columns == null) {
      return List.of();
    }
    return columns.stream()
        .map(
            c ->
                new ColumnDefinition(
                    c.get("key"), c.get("label"), c.get("type"), c.getOrDefault("format", null)))
        .toList();
  }

  /**
   * Creates a dedicated Thymeleaf engine for report templates. Uses LenientStandardDialect. Report
   * templates are system-provided and trusted.
   */
  private static TemplateEngine createReportTemplateEngine() {
    var engine = new TemplateEngine();
    engine.setDialect(new LenientStandardDialect());
    var resolver = new StringTemplateResolver();
    resolver.setTemplateMode(TemplateMode.HTML);
    engine.setTemplateResolver(resolver);
    return engine;
  }
}
