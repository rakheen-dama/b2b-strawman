package io.b2mash.b2b.b2bstrawman.template;

import static org.assertj.core.api.Assertions.assertThat;

import io.b2mash.b2b.b2bstrawman.clause.Clause;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class TiptapRendererTest {

  private TiptapRenderer renderer;

  @BeforeEach
  void setUp() {
    renderer = new TiptapRenderer("body { font-size: 11pt; }");
  }

  @Test
  void doc_node_renders_children() {
    var doc =
        Map.<String, Object>of(
            "type",
            "doc",
            "content",
            List.of(
                Map.<String, Object>of(
                    "type",
                    "paragraph",
                    "content",
                    List.of(Map.<String, Object>of("type", "text", "text", "Hello")))));

    String html = render(doc);

    assertThat(html).contains("<p>Hello</p>");
  }

  @Test
  void heading_level_1_renders_h1() {
    var doc =
        doc(
            Map.<String, Object>of(
                "type", "heading",
                "attrs", Map.<String, Object>of("level", 1),
                "content", List.of(Map.<String, Object>of("type", "text", "text", "Title"))));

    String html = render(doc);

    assertThat(html).contains("<h1>Title</h1>");
  }

  @Test
  void heading_level_3_renders_h3() {
    var doc =
        doc(
            Map.<String, Object>of(
                "type", "heading",
                "attrs", Map.<String, Object>of("level", 3),
                "content", List.of(Map.<String, Object>of("type", "text", "text", "Subtitle"))));

    String html = render(doc);

    assertThat(html).contains("<h3>Subtitle</h3>");
  }

  @Test
  void paragraph_renders_p_tag() {
    var doc =
        doc(
            Map.<String, Object>of(
                "type",
                "paragraph",
                "content",
                List.of(Map.<String, Object>of("type", "text", "text", "Some text"))));

    String html = render(doc);

    assertThat(html).contains("<p>Some text</p>");
  }

  @Test
  void text_with_bold_mark_renders_strong() {
    var doc =
        doc(
            Map.<String, Object>of(
                "type",
                "paragraph",
                "content",
                List.of(
                    Map.<String, Object>of(
                        "type", "text",
                        "text", "Bold text",
                        "marks", List.of(Map.<String, Object>of("type", "bold"))))));

    String html = render(doc);

    assertThat(html).contains("<strong>Bold text</strong>");
  }

  @Test
  void text_with_italic_mark_renders_em() {
    var doc =
        doc(
            Map.<String, Object>of(
                "type",
                "paragraph",
                "content",
                List.of(
                    Map.<String, Object>of(
                        "type", "text",
                        "text", "Italic text",
                        "marks", List.of(Map.<String, Object>of("type", "italic"))))));

    String html = render(doc);

    assertThat(html).contains("<em>Italic text</em>");
  }

  @Test
  void text_with_link_mark_renders_anchor() {
    var markAttrs = new HashMap<String, Object>();
    markAttrs.put("href", "https://example.com");
    var mark = new HashMap<String, Object>();
    mark.put("type", "link");
    mark.put("attrs", markAttrs);

    var textNode = new HashMap<String, Object>();
    textNode.put("type", "text");
    textNode.put("text", "Click here");
    textNode.put("marks", List.of(mark));

    var doc = doc(Map.<String, Object>of("type", "paragraph", "content", List.of(textNode)));

    String html = render(doc);

    assertThat(html).contains("<a href=\"https://example.com\">Click here</a>");
  }

  @Test
  void variable_resolves_dot_path() {
    var context = new HashMap<String, Object>();
    context.put("customer", Map.of("name", "Acme"));

    var doc =
        doc(
            Map.<String, Object>of(
                "type", "variable", "attrs", Map.<String, Object>of("key", "customer.name")));

    String html = renderer.render(doc, context, Map.of(), null);

    assertThat(html).contains("Acme");
  }

  @Test
  void variable_missing_segment_returns_empty() {
    var context = new HashMap<String, Object>();
    context.put("customer", Map.of());

    var doc =
        doc(
            Map.<String, Object>of(
                "type",
                "paragraph",
                "content",
                List.of(
                    Map.<String, Object>of("type", "text", "text", "Name: "),
                    Map.<String, Object>of(
                        "type",
                        "variable",
                        "attrs",
                        Map.<String, Object>of("key", "customer.missing")))));

    String html = renderer.render(doc, context, Map.of(), null);

    assertThat(html).contains("<p>Name: </p>");
  }

  @Test
  void bullet_list_renders_ul_li() {
    var doc =
        doc(
            Map.<String, Object>of(
                "type",
                "bulletList",
                "content",
                List.of(
                    Map.<String, Object>of(
                        "type",
                        "listItem",
                        "content",
                        List.of(
                            Map.<String, Object>of(
                                "type",
                                "paragraph",
                                "content",
                                List.of(
                                    Map.<String, Object>of("type", "text", "text", "Item 1"))))))));

    String html = render(doc);

    assertThat(html).contains("<ul><li><p>Item 1</p></li></ul>");
  }

  @Test
  void ordered_list_renders_ol_li() {
    var doc =
        doc(
            Map.<String, Object>of(
                "type",
                "orderedList",
                "content",
                List.of(
                    Map.<String, Object>of(
                        "type",
                        "listItem",
                        "content",
                        List.of(
                            Map.<String, Object>of(
                                "type",
                                "paragraph",
                                "content",
                                List.of(
                                    Map.<String, Object>of("type", "text", "text", "First"))))))));

    String html = render(doc);

    assertThat(html).contains("<ol><li><p>First</p></li></ol>");
  }

  @Test
  void horizontal_rule_renders_hr() {
    var doc = doc(Map.<String, Object>of("type", "horizontalRule"));

    String html = render(doc);

    assertThat(html).contains("<hr/>");
  }

  @Test
  void hard_break_renders_br() {
    var doc =
        doc(
            Map.<String, Object>of(
                "type",
                "paragraph",
                "content",
                List.of(
                    Map.<String, Object>of("type", "text", "text", "Line 1"),
                    Map.<String, Object>of("type", "hardBreak"),
                    Map.<String, Object>of("type", "text", "text", "Line 2"))));

    String html = render(doc);

    assertThat(html).contains("<p>Line 1<br/>Line 2</p>");
  }

  @Test
  void clause_block_renders_clause_body() {
    UUID clauseId = UUID.randomUUID();
    var clauseBody =
        Map.<String, Object>of(
            "type",
            "doc",
            "content",
            List.of(
                Map.<String, Object>of(
                    "type",
                    "paragraph",
                    "content",
                    List.of(Map.<String, Object>of("type", "text", "text", "Net 30 days")))));
    var clause = new Clause("Payment Terms", "payment-terms", clauseBody, "billing");

    var clauseNode = new HashMap<String, Object>();
    clauseNode.put("type", "clauseBlock");
    clauseNode.put(
        "attrs", Map.<String, Object>of("clauseId", clauseId.toString(), "slug", "payment-terms"));

    var doc = doc(clauseNode);

    String html = renderer.render(doc, Map.of(), Map.of(clauseId, clause), null);

    assertThat(html).contains("<div class=\"clause-block\" data-clause-slug=\"payment-terms\">");
    assertThat(html).contains("Net 30 days");
  }

  @Test
  void clause_block_missing_clause_renders_comment() {
    UUID missingId = UUID.randomUUID();
    var clauseNode = new HashMap<String, Object>();
    clauseNode.put("type", "clauseBlock");
    clauseNode.put(
        "attrs",
        Map.<String, Object>of("clauseId", missingId.toString(), "slug", "unknown-clause"));

    var doc = doc(clauseNode);

    String html = renderer.render(doc, Map.of(), Map.of(), null);

    assertThat(html).contains("<!-- clause not found: unknown-clause -->");
  }

  @Test
  void loop_table_with_data_renders_rows() {
    var context = new HashMap<String, Object>();
    context.put(
        "invoice",
        Map.of(
            "lines",
            List.of(
                Map.of("description", "Consulting", "amount", "1000"),
                Map.of("description", "Support", "amount", "500"))));

    var loopNode = new HashMap<String, Object>();
    loopNode.put("type", "loopTable");
    loopNode.put(
        "attrs",
        Map.<String, Object>of(
            "dataSource",
            "invoice.lines",
            "columns",
            List.of(
                Map.of("header", "Description", "key", "description"),
                Map.of("header", "Amount", "key", "amount"))));

    var doc = doc(loopNode);

    String html = renderer.render(doc, context, Map.of(), null);

    assertThat(html).contains("<thead><tr><th>Description</th><th>Amount</th></tr></thead>");
    assertThat(html).contains("<td>Consulting</td><td>1000</td>");
    assertThat(html).contains("<td>Support</td><td>500</td>");
  }

  @Test
  void loop_table_empty_data_renders_header_only() {
    var context = new HashMap<String, Object>();
    context.put("invoice", Map.of("lines", List.of()));

    var loopNode = new HashMap<String, Object>();
    loopNode.put("type", "loopTable");
    loopNode.put(
        "attrs",
        Map.<String, Object>of(
            "dataSource",
            "invoice.lines",
            "columns",
            List.of(Map.of("header", "Item", "key", "item"))));

    var doc = doc(loopNode);

    String html = renderer.render(doc, context, Map.of(), null);

    assertThat(html).contains("<thead><tr><th>Item</th></tr></thead>");
    assertThat(html).contains("<tbody></tbody>");
  }

  @Test
  void loop_table_missing_datasource_renders_header_only() {
    var loopNode = new HashMap<String, Object>();
    loopNode.put("type", "loopTable");
    loopNode.put(
        "attrs",
        Map.<String, Object>of(
            "dataSource",
            "missing.path",
            "columns",
            List.of(Map.of("header", "Col", "key", "col"))));

    var doc = doc(loopNode);

    String html = renderer.render(doc, Map.of(), Map.of(), null);

    assertThat(html).contains("<thead><tr><th>Col</th></tr></thead>");
    assertThat(html).contains("<tbody></tbody>");
  }

  @Test
  void legacy_html_passes_through_raw() {
    var legacyNode = new HashMap<String, Object>();
    legacyNode.put("type", "legacyHtml");
    legacyNode.put("attrs", Map.<String, Object>of("html", "<p>Raw <em>HTML</em> content</p>"));

    var doc = doc(legacyNode);

    String html = render(doc);

    assertThat(html).contains("<p>Raw <em>HTML</em> content</p>");
  }

  @Test
  void render_returns_full_html_document() {
    var doc =
        Map.<String, Object>of(
            "type",
            "doc",
            "content",
            List.of(
                Map.<String, Object>of(
                    "type",
                    "paragraph",
                    "content",
                    List.of(Map.<String, Object>of("type", "text", "text", "Hello")))));

    String html = render(doc);

    assertThat(html).startsWith("<!DOCTYPE html>");
    assertThat(html).contains("<html>");
    assertThat(html).contains("<style>");
    assertThat(html).contains("</body></html>");
  }

  @Test
  void variable_html_escaping() {
    var context = new HashMap<String, Object>();
    context.put("user", Map.of("name", "<script>alert('xss')</script>"));

    var doc =
        doc(
            Map.<String, Object>of(
                "type", "variable", "attrs", Map.<String, Object>of("key", "user.name")));

    String html = renderer.render(doc, context, Map.of(), null);

    assertThat(html).contains("&lt;script&gt;alert(&#39;xss&#39;)&lt;/script&gt;");
    assertThat(html).doesNotContain("<script>");
  }

  @Test
  void legacyHtml_strips_script_tags() {
    var legacyNode = new HashMap<String, Object>();
    legacyNode.put("type", "legacyHtml");
    legacyNode.put(
        "attrs",
        Map.<String, Object>of("html", "<p>Safe</p><script>alert(1)</script><p>Also safe</p>"));

    var doc = doc(legacyNode);

    String html = render(doc);

    assertThat(html).contains("<p>Safe</p>");
    assertThat(html).contains("<p>Also safe</p>");
    assertThat(html).doesNotContain("<script>");
    assertThat(html).doesNotContain("alert(1)");
  }

  @Test
  void heading_with_invalid_level_defaults_to_h1() {
    var doc =
        doc(
            Map.<String, Object>of(
                "type", "heading",
                "attrs", Map.<String, Object>of("level", "not-a-number"),
                "content", List.of(Map.<String, Object>of("type", "text", "text", "Title"))));

    String html = render(doc);

    assertThat(html).contains("<h1>Title</h1>");
  }

  @Test
  void link_with_javascript_href_renders_empty_href() {
    var markAttrs = new HashMap<String, Object>();
    markAttrs.put("href", "javascript:alert(1)");
    var mark = new HashMap<String, Object>();
    mark.put("type", "link");
    mark.put("attrs", markAttrs);

    var textNode = new HashMap<String, Object>();
    textNode.put("type", "text");
    textNode.put("text", "Click here");
    textNode.put("marks", List.of(mark));

    var doc = doc(Map.<String, Object>of("type", "paragraph", "content", List.of(textNode)));

    String html = render(doc);

    assertThat(html).contains("<a href=\"\">Click here</a>");
    assertThat(html).doesNotContain("javascript:");
  }

  @Test
  void templateCss_injection_stripped() {
    var doc =
        Map.<String, Object>of(
            "type",
            "doc",
            "content",
            List.of(
                Map.<String, Object>of(
                    "type",
                    "paragraph",
                    "content",
                    List.of(Map.<String, Object>of("type", "text", "text", "Hello")))));

    String html =
        renderer.render(
            doc, Map.of(), Map.of(), "body{color:red}</style><script>alert(1)</script>");

    assertThat(html).doesNotContain("</style><script>");
    assertThat(html).contains("body{color:red}");
  }

  @Test
  void clause_block_without_clauseId_falls_back_to_slug() {
    UUID clauseId = UUID.randomUUID();
    var clauseBody =
        Map.<String, Object>of(
            "type",
            "doc",
            "content",
            List.of(
                Map.<String, Object>of(
                    "type",
                    "paragraph",
                    "content",
                    List.of(Map.<String, Object>of("type", "text", "text", "Clause by slug")))));
    var clause = new Clause("Slug Clause", "my-slug-clause", clauseBody, "Legal");

    // clauseBlock node with slug only — no clauseId
    var clauseNode = new HashMap<String, Object>();
    clauseNode.put("type", "clauseBlock");
    clauseNode.put("attrs", Map.<String, Object>of("slug", "my-slug-clause"));

    var doc = doc(clauseNode);

    // The clause is keyed by its UUID in the map, but the node has no clauseId — slug fallback
    String html = renderer.render(doc, Map.of(), Map.of(clauseId, clause), null);

    assertThat(html).contains("<div class=\"clause-block\" data-clause-slug=\"my-slug-clause\">");
    assertThat(html).contains("Clause by slug");
  }

  @Test
  void clause_block_with_invalid_clauseId_falls_back_to_slug() {
    UUID clauseId = UUID.randomUUID();
    var clauseBody =
        Map.<String, Object>of(
            "type",
            "doc",
            "content",
            List.of(
                Map.<String, Object>of(
                    "type",
                    "paragraph",
                    "content",
                    List.of(
                        Map.<String, Object>of(
                            "type", "text", "text", "Fallback from bad UUID")))));
    var clause = new Clause("Fallback Clause", "fallback-clause", clauseBody, "Legal");

    // clauseBlock node with malformed clauseId — should fall back to slug
    var clauseNode = new HashMap<String, Object>();
    clauseNode.put("type", "clauseBlock");
    clauseNode.put(
        "attrs", Map.<String, Object>of("clauseId", "not-a-uuid", "slug", "fallback-clause"));

    var doc = doc(clauseNode);

    String html = renderer.render(doc, Map.of(), Map.of(clauseId, clause), null);

    assertThat(html).contains("<div class=\"clause-block\" data-clause-slug=\"fallback-clause\">");
    assertThat(html).contains("Fallback from bad UUID");
  }

  @Test
  void clause_block_slug_not_found_renders_comment() {
    // clauseBlock with slug only, but no matching clause in the map
    var clauseNode = new HashMap<String, Object>();
    clauseNode.put("type", "clauseBlock");
    clauseNode.put("attrs", Map.<String, Object>of("slug", "nonexistent-clause"));

    var doc = doc(clauseNode);

    String html = renderer.render(doc, Map.of(), Map.of(), null);

    assertThat(html).contains("<!-- clause not found: nonexistent-clause -->");
  }

  @Test
  void clause_block_with_malformed_uuid_and_no_slug_match_renders_not_found_comment() {
    var clauseNode = new HashMap<String, Object>();
    clauseNode.put("type", "clauseBlock");
    clauseNode.put(
        "attrs", Map.<String, Object>of("clauseId", "not-a-uuid", "slug", "some-clause"));

    var doc = doc(clauseNode);

    String html = renderer.render(doc, Map.of(), Map.of(), null);

    // With slug fallback, a malformed UUID falls through to slug lookup.
    // No matching clause in the empty map, so "clause not found" comment is rendered.
    assertThat(html).contains("<!-- clause not found: some-clause -->");
  }

  // --- Format hints tests ---

  @Test
  void variable_currency_formatted() {
    var doc =
        doc(
            Map.<String, Object>of(
                "type",
                "paragraph",
                "content",
                List.of(
                    Map.<String, Object>of(
                        "type",
                        "variable",
                        "attrs",
                        Map.<String, Object>of("key", "invoice.total")))));
    var context = new HashMap<String, Object>();
    context.put("invoice", Map.<String, Object>of("total", 50000.00));
    var hints = Map.of("invoice.total", "currency");
    String html = renderer.render(doc, context, Map.of(), null, hints);
    assertThat(html).contains("R50&nbsp;000,00");
  }

  @Test
  void variable_date_formatted() {
    var doc =
        doc(
            Map.<String, Object>of(
                "type",
                "paragraph",
                "content",
                List.of(
                    Map.<String, Object>of(
                        "type",
                        "variable",
                        "attrs",
                        Map.<String, Object>of("key", "invoice.issueDate")))));
    var context = new HashMap<String, Object>();
    context.put("invoice", Map.<String, Object>of("issueDate", "2026-03-08"));
    var hints = Map.of("invoice.issueDate", "date");
    String html = renderer.render(doc, context, Map.of(), null, hints);
    assertThat(html).contains("8 March 2026");
  }

  @Test
  void variable_number_formatted() {
    var doc =
        doc(
            Map.<String, Object>of(
                "type",
                "paragraph",
                "content",
                List.of(
                    Map.<String, Object>of(
                        "type",
                        "variable",
                        "attrs",
                        Map.<String, Object>of("key", "budget.amount")))));
    var context = new HashMap<String, Object>();
    context.put("budget", Map.<String, Object>of("amount", 1234567));
    var hints = Map.of("budget.amount", "number");
    String html = renderer.render(doc, context, Map.of(), null, hints);
    assertThat(html).contains("1&nbsp;234&nbsp;567");
  }

  @Test
  void variable_without_hint_renders_raw() {
    var doc =
        doc(
            Map.<String, Object>of(
                "type",
                "paragraph",
                "content",
                List.of(
                    Map.<String, Object>of(
                        "type",
                        "variable",
                        "attrs",
                        Map.<String, Object>of("key", "project.name")))));
    var context = new HashMap<String, Object>();
    context.put("project", Map.<String, Object>of("name", "Test Project"));
    String html = renderer.render(doc, context, Map.of(), null);
    assertThat(html).contains("Test Project");
  }

  @Test
  void loop_table_with_format_hints_formats_currency_and_date_cells() {
    var context = new HashMap<String, Object>();
    context.put(
        "invoice",
        Map.of(
            "lines",
            List.of(
                Map.of(
                    "description", "Consulting",
                    "unitPrice", "1500.00",
                    "taxAmount", "225.00",
                    "lineTotal", "1725.00"),
                Map.of(
                    "description", "Support",
                    "unitPrice", "850.00",
                    "taxAmount", "127.50",
                    "lineTotal", "977.50"))));

    var loopNode = new HashMap<String, Object>();
    loopNode.put("type", "loopTable");
    loopNode.put(
        "attrs",
        Map.<String, Object>of(
            "dataSource",
            "invoice.lines",
            "columns",
            List.of(
                Map.of("header", "Description", "key", "description"),
                Map.of("header", "Unit Price", "key", "unitPrice", "format", "currency"),
                Map.of("header", "VAT", "key", "taxAmount", "format", "currency"),
                Map.of("header", "Total", "key", "lineTotal", "format", "currency"))));

    var doc = doc(loopNode);

    String html = renderer.render(doc, context, Map.of(), null);

    // Currency values should be formatted with R prefix, not raw numbers
    assertThat(html).contains("<td>Consulting</td>");
    assertThat(html).contains("R1&nbsp;500,00");
    assertThat(html).contains("R225,00");
    assertThat(html).contains("R1&nbsp;725,00");
    // Raw numbers should NOT appear
    assertThat(html).doesNotContain("<td>1500.00</td>");
    assertThat(html).doesNotContain("<td>225.00</td>");
  }

  @Test
  void loop_table_with_a_wrap_column_marks_the_table_and_its_headers() {
    String html =
        renderer.render(
            doc(
                statementLoop(
                    Map.<String, Object>of("header", "Account", "key", "label", "wrap", true))),
            statementRows(),
            Map.of(),
            null);

    assertThat(html)
        .contains(
            "<table class=\"wrap-table\"><thead><tr><th class=\"wrap\">Account</th>"
                + "<th class=\"date\">Date</th><th>Reference</th>"
                + "<th class=\"num\">Amount</th></tr></thead>"
                + "<tbody><tr><td>Alpha &amp; Co</td><td>8 March 2026</td><td>DEP-1</td>"
                + "<td class=\"num\">R5&nbsp;500,00</td></tr></tbody></table>");
  }

  /** Only {@code "wrap": true} opts in: no other table changes by a byte (681B, HB-8). */
  @Test
  void loop_table_without_a_wrap_column_is_unchanged() {
    String expected =
        "<table><thead><tr><th>Account</th><th>Date</th><th>Reference</th><th>Amount</th></tr>"
            + "</thead><tbody><tr><td>Alpha &amp; Co</td><td>8 March 2026</td><td>DEP-1</td>"
            + "<td class=\"num\">R5&nbsp;500,00</td></tr></tbody></table>";

    for (var account :
        List.of(
            Map.<String, Object>of("header", "Account", "key", "label"),
            Map.<String, Object>of("header", "Account", "key", "label", "wrap", false),
            Map.<String, Object>of("header", "Account", "key", "label", "wrap", "true"))) {
      assertThat(renderer.render(doc(statementLoop(account)), statementRows(), Map.of(), null))
          .contains(expected);
    }
  }

  private static Map<String, Object> statementLoop(Map<String, Object> accountColumn) {
    return Map.of(
        "type",
        "loopTable",
        "attrs",
        Map.of(
            "dataSource",
            "lines",
            "columns",
            List.of(
                accountColumn,
                Map.of("header", "Date", "key", "date", "format", "date"),
                Map.of("header", "Reference", "key", "reference"),
                Map.of("header", "Amount", "key", "amount", "format", "currency"))));
  }

  private static Map<String, Object> statementRows() {
    return Map.of(
        "lines",
        List.of(
            Map.of(
                "label",
                "Alpha & Co",
                "date",
                "2026-03-08",
                "reference",
                "DEP-1",
                "amount",
                "5500.00")));
  }

  @Test
  void loop_table_with_date_format_formats_date_cells() {
    var context = new HashMap<String, Object>();
    context.put(
        "invoices",
        List.of(
            Map.of(
                "invoiceNumber", "INV-001",
                "issueDate", "2026-03-08",
                "total", "5500.00")));

    var loopNode = new HashMap<String, Object>();
    loopNode.put("type", "loopTable");
    loopNode.put(
        "attrs",
        Map.<String, Object>of(
            "dataSource",
            "invoices",
            "columns",
            List.of(
                Map.of("header", "Invoice #", "key", "invoiceNumber"),
                Map.of("header", "Date", "key", "issueDate", "format", "date"),
                Map.of("header", "Amount", "key", "total", "format", "currency"))));

    var doc = doc(loopNode);

    String html = renderer.render(doc, context, Map.of(), null);

    assertThat(html).contains("<td>INV-001</td>");
    assertThat(html).contains("<td>8 March 2026</td>");
    assertThat(html).contains("R5&nbsp;500,00");
    // Raw date should NOT appear
    assertThat(html).doesNotContain("<td>2026-03-08</td>");
  }

  @Test
  void loop_table_without_format_still_renders_raw_values() {
    var context = new HashMap<String, Object>();
    context.put("items", List.of(Map.of("name", "Item A", "price", "100.00")));

    var loopNode = new HashMap<String, Object>();
    loopNode.put("type", "loopTable");
    loopNode.put(
        "attrs",
        Map.<String, Object>of(
            "dataSource",
            "items",
            "columns",
            List.of(
                Map.of("header", "Name", "key", "name"),
                Map.of("header", "Price", "key", "price"))));

    var doc = doc(loopNode);

    String html = renderer.render(doc, context, Map.of(), null);

    // Without format hint, raw value should appear
    assertThat(html).contains("<td>Item A</td><td>100.00</td>");
  }

  /**
   * G88-M8 (Phase 88 626D, ruling R-4): currency and number cells carry {@code class="num"} so the
   * default CSS can keep them on one line ("R270," / "00" wrapped in the emailed fee note); text,
   * date and unformatted cells and every header cell stay bare (D5 neutral headers).
   */
  @Test
  void loop_table_marks_currency_and_number_cells_num_only() throws Exception {
    var context = new HashMap<String, Object>();
    context.put(
        "lines",
        List.of(
            Map.of(
                "description", "Counsel fees",
                "quantity", "1",
                "taxAmount", "270.00",
                "date", "2026-10-27",
                "note", "x")));

    var loopNode = new HashMap<String, Object>();
    loopNode.put("type", "loopTable");
    loopNode.put(
        "attrs",
        Map.<String, Object>of(
            "dataSource",
            "lines",
            "columns",
            List.of(
                Map.of("header", "Description", "key", "description"),
                Map.of("header", "Qty", "key", "quantity", "format", "number"),
                Map.of("header", "VAT", "key", "taxAmount", "format", "currency"),
                Map.of("header", "Date", "key", "date", "format", "date"),
                Map.of("header", "Note", "key", "note"))));

    String html = renderer.render(doc(loopNode), context, Map.of(), null);

    assertThat(html)
        .contains(
            "<tr><td>Counsel fees</td><td class=\"num\">1</td><td class=\"num\">R270,00</td>"
                + "<td>27 October 2026</td><td>x</td></tr>")
        .contains("<th>Qty</th><th>VAT</th>")
        .doesNotContain("<th class=");

    var realCssRenderer =
        new TiptapRenderer(
            new org.springframework.core.io.ClassPathResource("templates/document-default.css"));
    assertThat(realCssRenderer.render(doc(loopNode), context, Map.of(), null))
        .containsPattern("table td\\.num \\{\\s*white-space: nowrap;\\s*}");
  }

  /**
   * 626D review F-2: an image-hinted {@code org.logoUrl} referenced twice (plus a conditional on
   * it) downloads the logo bytes exactly once per value; conditions and unhinted references see the
   * presigned URL and never download.
   */
  @Test
  void inline_logo_is_downloaded_once_per_value_and_only_by_image_rendering() {
    var downloads = new java.util.concurrent.atomic.AtomicInteger();
    var logo =
        new InlineLogo(
            "https://s3.test/logo.png",
            () -> {
              downloads.incrementAndGet();
              return "data:image/png;base64,iVBORw0=";
            });
    Map<String, Object> context = Map.of("org", Map.of("logoUrl", logo));
    Map<String, Object> logoVar = Map.of("type", "variable", "attrs", Map.of("key", "org.logoUrl"));
    Map<String, Object> logoParagraph = Map.of("type", "paragraph", "content", List.of(logoVar));
    Map<String, Object> conditional =
        Map.of(
            "type",
            "conditionalBlock",
            "attrs",
            Map.of("fieldKey", "org.logoUrl", "operator", "isNotEmpty"),
            "content",
            List.of(logoParagraph));
    var body =
        Map.<String, Object>of("type", "doc", "content", List.of(conditional, logoParagraph));

    String unhinted = renderer.render(body, context, Map.of(), null);
    assertThat(unhinted).contains("<p>https://s3.test/logo.png</p><p>https://s3.test/logo.png</p>");
    assertThat(downloads).hasValue(0);

    String html = renderer.render(body, context, Map.of(), null, Map.of("org.logoUrl", "image"));
    String img =
        "<p><img class=\"letterhead-logo\" src=\"data:image/png;base64,iVBORw0=\" alt=\"Logo\"/></p>";
    assertThat(html).contains(img + img);
    assertThat(downloads).hasValue(1);
  }

  // --- Brand colour rules (Phase 88 626B, U8, ADR-353, §13.6.4) ---

  private static final String BRAND_HEADINGS = "h1, h2, h3 { color: %s; }";
  private static final String BRAND_RULES = "hr, .rule { border-color: %s; }";
  private static final String BRAND_LETTERHEAD = ".letterhead { border-bottom: 2px solid %s; }";

  private static void assertBrandRules(String html, String hex) {
    assertThat(html)
        .contains(BRAND_HEADINGS.formatted(hex))
        .contains(BRAND_RULES.formatted(hex))
        .contains("hr { border-style: solid; }")
        .contains(BRAND_LETTERHEAD.formatted(hex));
  }

  private static Map<String, Object> contextWithBrand(String brandColor) {
    var org = new HashMap<String, Object>();
    org.put("name", "Ndlovu Attorneys");
    org.put("brandColor", brandColor);
    var context = new HashMap<String, Object>();
    context.put("org", org);
    return context;
  }

  private Map<String, Object> headingDoc() {
    return doc(
        Map.<String, Object>of(
            "type",
            "heading",
            "attrs",
            Map.<String, Object>of("level", 2),
            "content",
            List.of(Map.<String, Object>of("type", "text", "text", "Fee Note"))));
  }

  @Test
  void brand_rules_injected_from_org_brand_colour() {
    String html = renderer.render(headingDoc(), contextWithBrand("#0f766e"), Map.of(), null);

    assertBrandRules(html, "#0f766e");
    assertThat(html).doesNotContain(BRAND_HEADINGS.formatted("#1a1a2e"));
  }

  @Test
  void brand_rules_default_when_brand_colour_absent() {
    // No org map at all
    assertBrandRules(renderer.render(headingDoc(), Map.of(), Map.of(), null), "#1a1a2e");
    // org map without a brandColor key
    assertBrandRules(
        renderer.render(headingDoc(), Map.of("org", Map.of("name", "Ndlovu")), Map.of(), null),
        "#1a1a2e");
    // org.brandColor explicitly null (OrgSettings with no brand colour set)
    assertBrandRules(
        renderer.render(headingDoc(), contextWithBrand(null), Map.of(), null), "#1a1a2e");
  }

  @Test
  void invalid_brand_colour_falls_back() {
    for (String bad : List.of("teal", "#0f766", "#0f766e\n", "url(x)", "#GGGGGG", "", " #0f766e")) {
      String html = renderer.render(headingDoc(), contextWithBrand(bad), Map.of(), null);

      assertBrandRules(html, "#1a1a2e");
      if (!bad.isBlank()) {
        assertThat(html)
            .as("invalid brand colour %s must never reach the output", bad)
            .doesNotContain("color: " + bad);
      }
    }
  }

  @Test
  void brand_colour_attempting_to_close_style_is_rejected() {
    String attack = "#0f766e;}</style><script>alert(1)</script>";

    String html = renderer.render(headingDoc(), contextWithBrand(attack), Map.of(), null);

    assertBrandRules(html, "#1a1a2e");
    assertThat(html).doesNotContain("<script>").doesNotContain("alert(1)");
    assertThat(html.split("</style>", -1)).hasSize(2); // exactly one </style>
  }

  @Test
  void brand_rules_sit_between_default_and_template_css() {
    String html =
        renderer.render(headingDoc(), contextWithBrand("#0f766e"), Map.of(), "h1 { color: blue; }");

    int defaultIdx = html.indexOf("body { font-size: 11pt; }");
    int brandIdx = html.indexOf("h1, h2, h3 { color: #0f766e; }");
    int templateIdx = html.indexOf("h1 { color: blue; }");
    assertThat(defaultIdx).isNotNegative();
    assertThat(brandIdx).isGreaterThan(defaultIdx);
    assertThat(templateIdx).isGreaterThan(brandIdx); // template CSS still wins
  }

  @Test
  void document_default_css_has_no_css_variables() throws Exception {
    var css =
        new String(
            new org.springframework.core.io.ClassPathResource("templates/document-default.css")
                .getInputStream()
                .readAllBytes(),
            java.nio.charset.StandardCharsets.UTF_8);

    // OpenHTMLToPDF has no CSS custom properties — a var() declaration is skipped with a warning.
    assertThat(css).doesNotContain("var(");
  }

  // --- Container guard (Phase 88 626B, ruling R-3) ---

  private Map<String, Object> variableDoc(String key) {
    return doc(
        Map.<String, Object>of(
            "type",
            "paragraph",
            "content",
            List.of(
                Map.<String, Object>of(
                    "type", "variable", "attrs", Map.<String, Object>of("key", key)))));
  }

  @Test
  void variable_resolving_to_map_or_list_renders_empty() {
    var banking = new java.util.LinkedHashMap<String, Object>();
    banking.put("bankName", "FNB");
    banking.put("branchCode", "250655");
    var org = new HashMap<String, Object>();
    org.put("bankingDetails", banking);
    org.put("addressLines", List.of("12 Rissik St", "Johannesburg 2001"));
    var context = Map.<String, Object>of("org", org);

    String mapHtml = renderer.render(variableDoc("org.bankingDetails"), context, Map.of(), null);
    String listHtml = renderer.render(variableDoc("org.addressLines"), context, Map.of(), null);

    assertThat(mapHtml).contains("<p></p>").doesNotContain("bankName=").doesNotContain("FNB");
    assertThat(listHtml).contains("<p></p>").doesNotContain("12 Rissik St");
  }

  @Test
  void variable_leaf_of_group_still_renders() {
    var org = Map.<String, Object>of("bankingDetails", Map.of("bankName", "FNB"));

    String html =
        renderer.render(
            variableDoc("org.bankingDetails.bankName"), Map.of("org", org), Map.of(), null);

    assertThat(html).contains("<p>FNB</p>");
  }

  @Test
  void hinted_currency_custom_field_map_renders_unchanged() {
    // CURRENCY custom fields are stored as {amount, currency} maps and carry the "currency" hint
    // (VariableMetadataRegistry.FIELD_TYPE_TO_VARIABLE_TYPE). formatCurrencyText cannot parse a map
    // and falls back to String.valueOf — R-3 pins that the container guard leaves hinted paths
    // exactly as they rendered before 626B.
    var price = new java.util.LinkedHashMap<String, Object>();
    price.put("amount", 1500000);
    price.put("currency", "ZAR");
    var context =
        Map.<String, Object>of("project", Map.of("customFields", Map.of("purchase_price", price)));
    var hints = Map.of("project.customFields.purchase_price", "currency");

    String html =
        renderer.render(
            variableDoc("project.customFields.purchase_price"), context, Map.of(), null, hints);

    assertThat(html).contains("<p>{amount=1500000, currency=ZAR}</p>");
  }

  // --- Test helpers ---

  private Map<String, Object> doc(Map<String, Object> childNode) {
    return Map.of("type", "doc", "content", List.of(childNode));
  }

  private String render(Map<String, Object> doc) {
    return renderer.render(doc, Map.of(), Map.of(), null);
  }
}
