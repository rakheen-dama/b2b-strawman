package io.b2mash.b2b.b2bstrawman.reporting;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/**
 * FU-95-7b: {@link ReportRenderingService#markConfidential} marks any template's HTML — a
 * tenant-edited template may differ from the pack's, so the notice never depends on its shape.
 */
class ReportConfidentialMarkTest {

  private static final String NOTICE = ReportRenderingService.CONFIDENTIAL_NOTICE;

  @Test
  void fullDocument_styleEndsTheHead_bannerOpensTheBody() {
    String html =
        "<!DOCTYPE html><html><head><style>p{}</style></head><body class=\"x\"><p>r</p></body></html>";

    String marked = ReportRenderingService.markConfidential(html);

    assertThat(marked)
        .startsWith("<!DOCTYPE html><html><head><style>p{}</style>")
        .contains("@top-center { content: \"" + NOTICE + "\"")
        .contains("</style>\n</head><body class=\"x\"><div class=\"kazi-confidential-notice\"")
        .contains(NOTICE + "</div><p>r</p></body></html>");
    assertThat(marked.indexOf("@top-center")).isLessThan(marked.indexOf("</head>"));
  }

  @Test
  void noHead_styleGoesWithTheBanner_inTheBody() {
    String marked = ReportRenderingService.markConfidential("<html><BODY><p>r</p></BODY></html>");

    assertThat(marked).startsWith("<html><BODY><style>");
    assertThat(marked.indexOf("@top-center")).isGreaterThan(marked.indexOf("<BODY>"));
    assertThat(marked).contains(NOTICE + "</div><p>r</p>");
  }

  @Test
  void fragment_getsStyleAndBannerFirst() {
    String marked = ReportRenderingService.markConfidential("<p>r</p>");

    assertThat(marked).startsWith("<style>").endsWith(NOTICE + "</div><p>r</p>");
  }
}
