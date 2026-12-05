package io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.report;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.fail;

import io.b2mash.b2b.b2bstrawman.reporting.ReportRenderingService;
import io.b2mash.b2b.b2bstrawman.reporting.ReportResult;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Phase 95 682A, P-13 (the 681B golden mechanism): the single-account Receipts &amp; Payments and
 * Section 35 output of {@code main} @ 85e8640a9, captured in the slice's first commit on unchanged
 * product code. Snapshots live under {@code src/test/resources/golden/reports/}; they are written
 * only with {@code -Dgolden.reports.update=true} (which fails the run on purpose, never on CI) and
 * are never edited after that commit.
 *
 * <p>Volatile places are normalised here, in the test, never in the product: every UUID the fixture
 * knows becomes its name ({@code {A}}, {@code {client-1}}), any other UUID a placeholder numbered
 * by first appearance; client and matter names, fixture references and the generated time each by
 * an anchored pattern.
 *
 * <p>C-1 (D-row, orchestrator ruling): the v5 Receipts &amp; Payments row carries one more key,
 * {@code accountLabel} — the only difference a per-account report may show. {@link
 * #withoutAccountLabel} removes it (asserting its value) before the comparison, so the golden files
 * hold main's rows exactly.
 */
final class ReportGolden {

  static final String UPDATE_FLAG = "golden.reports.update";
  private static final Path SNAPSHOTS = Path.of("src/test/resources/golden/reports");
  private static final Path ACTUALS = Path.of("target/golden/reports");
  private static final Pattern UUID_PATTERN =
      Pattern.compile("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}");

  /** The one row key C-1 adds to a per-account Receipts &amp; Payments row. */
  static final String ACCOUNT_LABEL = "accountLabel";

  private ReportGolden() {}

  // --- canonical text ---------------------------------------------------------------------

  /** Rows and summary as sorted-key text, every non-string scalar tagged with its type. */
  static String canonical(ReportResult result) {
    var sb = new StringBuilder();
    sb.append("rows ");
    write(sb, result.rows(), 0);
    sb.append("\nsummary ");
    write(sb, result.summary(), 0);
    sb.append('\n');
    return sb.toString();
  }

  private static void write(StringBuilder sb, Object value, int depth) {
    String pad = "  ".repeat(depth + 1);
    switch (value) {
      case null -> sb.append("null");
      case Map<?, ?> map -> {
        var sorted = new TreeMap<String, Object>();
        map.forEach((k, v) -> sorted.put(String.valueOf(k), v));
        sb.append("{");
        sorted.forEach(
            (k, v) -> {
              sb.append('\n').append(pad).append('"').append(k).append("\": ");
              write(sb, v, depth + 1);
            });
        sb.append('\n').append("  ".repeat(depth)).append('}');
      }
      case List<?> list -> {
        sb.append('[');
        for (var item : list) {
          sb.append('\n').append(pad);
          write(sb, item, depth + 1);
        }
        sb.append('\n').append("  ".repeat(depth)).append(']');
      }
      case String s -> sb.append('"').append(s.replace("\"", "\\\"")).append('"');
      case BigDecimal b -> sb.append("BigDecimal(").append(b.toPlainString()).append(')');
      default -> sb.append(value.getClass().getSimpleName()).append('(').append(value).append(')');
    }
  }

  // --- C-1 allowance ------------------------------------------------------------------------

  /**
   * A copy of {@code result} whose rows no longer carry {@link #ACCOUNT_LABEL}; where a row carries
   * it, it must equal {@code expectedLabel}. Absent (main) or equal (v5) — nothing else.
   */
  static ReportResult withoutAccountLabel(ReportResult result, String expectedLabel) {
    var rows = new ArrayList<Map<String, Object>>();
    for (var row : result.rows()) {
      var copy = new LinkedHashMap<String, Object>(row);
      if (copy.containsKey(ACCOUNT_LABEL)) {
        assertThat(copy.remove(ACCOUNT_LABEL))
            .as("C-1: a per-account row names its own account")
            .isEqualTo(expectedLabel);
      }
      rows.add(copy);
    }
    return new ReportResult(rows, result.summary(), result.totalElements(), result.totalPages());
  }

  /**
   * C-1 on a CSV: a first column "Trust Account" whose every value is {@code expectedLabel} is
   * removed; otherwise the text is returned as it is. The three {@code #} lines are kept.
   */
  static String withoutAccountColumn(String csv, String expectedLabel) {
    var lines = csv.split("\n", -1);
    int header = 3;
    if (lines.length <= header || !lines[header].startsWith("Trust Account,")) {
      return csv;
    }
    var out = new ArrayList<String>();
    for (int i = 0; i < lines.length; i++) {
      String line = lines[i];
      if (i < header || line.isEmpty()) {
        out.add(line);
        continue;
      }
      int comma = line.indexOf(',');
      assertThat(comma).as("CSV line %d has a first column", i).isPositive();
      if (i > header) {
        assertThat(line.substring(0, comma)).as("C-1 column, line %d", i).isEqualTo(expectedLabel);
      }
      out.add(line.substring(comma + 1));
    }
    return String.join("\n", out);
  }

  // --- normalisation --------------------------------------------------------------------------

  /** Known ids and names of one fixture, replaced by stable names. */
  static final class Names {
    private final Map<UUID, String> ids = new LinkedHashMap<>();
    private final Map<String, String> texts = new LinkedHashMap<>();

    Names id(UUID id, String name) {
      ids.put(id, "{" + name + "}");
      return this;
    }

    Names text(String text, String name) {
      texts.put(text, "{" + name + "}");
      return this;
    }

    String apply(String in) {
      String out = in;
      for (var e : ids.entrySet()) {
        out = out.replace(e.getKey().toString(), e.getValue());
      }
      for (var e : texts.entrySet()) {
        out = out.replace(e.getKey(), e.getValue());
      }
      // Fixture references carry a JVM-wide sequence number ("DEP-TB-17", "INVACC-TB-18")
      out = Pattern.compile("([A-Z]+)-TB-\\d+").matcher(out).replaceAll("$1-TB-{n}");
      // Matters the fixture opens ("Trust books matter 17")
      out = Pattern.compile("Trust books matter \\d+").matcher(out).replaceAll("{matter}");
      // Kazi's own placement references carry eight characters of the investment id
      out = Pattern.compile("INV-(WD-)?[0-9A-F]{8}").matcher(out).replaceAll("INV-$1{investment}");
      // Every other id, numbered by first appearance
      var matcher = UUID_PATTERN.matcher(out);
      var seen = new LinkedHashMap<String, String>();
      var sb = new StringBuilder();
      while (matcher.find()) {
        String name = seen.computeIfAbsent(matcher.group(), k -> "{id-" + (seen.size() + 1) + "}");
        matcher.appendReplacement(sb, java.util.regex.Matcher.quoteReplacement(name));
      }
      matcher.appendTail(sb);
      return sb.toString();
    }
  }

  /** The time a report was generated, in the PDF head and foot ("Generated: 02 Dec 2026 10:15"). */
  static String html(String html) {
    return replaced(
        html, "(Generated:? )\\d{2} [A-Za-z]{3} \\d{4} \\d{2}:\\d{2}", "$1{generatedAt}", 2);
  }

  /**
   * The CSV's {@code # Generated:} instant; and FU-95-12: the {@code # Parameters:} line is one
   * quoted CSV cell (its {@code ", "} separators no longer open further cells), the only difference
   * from main's file. The quotes are removed (asserting the line is quoted, once) before the
   * comparison, so the golden files keep main's output exactly.
   */
  static String csv(String csv) {
    String generated = replaced(csv, "(# Generated: )\\S+", "$1{generatedAt}", 1);
    return replaced(generated, "(?m)^\"(# Parameters: [^\"\\n]*)\"$", "$1", 1);
  }

  /**
   * FU-95-7b: a confidential report's CSV opens with the confidential notice — the one line it adds
   * to main's file. Removed (asserting it is the first line) before the comparison, so the golden
   * file keeps main's output exactly.
   */
  static String csvWithoutConfidentialNotice(String csv) {
    String first = "# " + ReportRenderingService.CONFIDENTIAL_NOTICE + "\n";
    assertThat(csv).as("FU-95-7b: the confidential notice opens the CSV").startsWith(first);
    return csv.substring(first.length());
  }

  /**
   * FU-95-7b: a confidential report's HTML carries the confidential marking — its style (the
   * per-page PDF header) at the end of the head and its banner at the start of the body; the only
   * difference from main's output. Removed (asserting each appears once) before the comparison.
   */
  static String htmlWithoutConfidentialMarking(String html) {
    String withoutStyle =
        replaced(html, "\\s*<style>\\s*@page \\{ @top-center \\{[\\s\\S]*?</style>\\s*", "\n", 1);
    return replaced(
        withoutStyle,
        "<div class=\"kazi-confidential-notice\"[^>]*>"
            + Pattern.quote(ReportRenderingService.CONFIDENTIAL_NOTICE)
            + "</div>",
        "",
        1);
  }

  static String replaced(String text, String regex, String replacement, int expected) {
    var pattern = Pattern.compile(regex);
    assertThat(pattern.matcher(text).results().count())
        .as("places matching %s", regex)
        .isEqualTo(expected);
    return pattern.matcher(text).replaceAll(replacement);
  }

  // --- snapshots ------------------------------------------------------------------------------

  /** Ends a golden case: a run with the update flag wrote its snapshots and fails on purpose. */
  static void failIfUpdating() {
    if (Boolean.getBoolean(UPDATE_FLAG)) {
      fail(
          "snapshots written from -D"
              + UPDATE_FLAG
              + "=true; P-13: only on main's code (682A commit 1). Re-run without the flag");
    }
  }

  static void assertGolden(String name, String actual) throws IOException {
    Files.createDirectories(ACTUALS);
    Files.writeString(ACTUALS.resolve(name), actual, StandardCharsets.UTF_8);
    Path snapshot = SNAPSHOTS.resolve(name);

    if (Boolean.getBoolean(UPDATE_FLAG)) {
      assertThat(System.getenv("CI")).as("snapshots are never written on CI").isNull();
      Files.createDirectories(SNAPSHOTS);
      Files.writeString(snapshot, actual, StandardCharsets.UTF_8);
      return;
    }

    assertThat(snapshot).as("a missing snapshot is never created by a normal run").exists();
    assertThat(actual)
        .as("%s (682A AC-5/AC-7: a per-account report prints exactly as on main)", name)
        .isEqualTo(Files.readString(snapshot, StandardCharsets.UTF_8));
  }
}
