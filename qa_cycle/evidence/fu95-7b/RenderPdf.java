// FU-95-7b evidence helper: renders each page of a downloaded report PDF to PNG and checks that
// every page carries the confidential notice. Exits 1 if a page lacks it.
// java -cp "<pdfbox-3.0.3.jar>:<pdfbox-io-3.0.3.jar>:<fontbox-3.0.3.jar>:<commons-logging.jar>" \
//   RenderPdf.java <file.pdf> <out-prefix>
import java.io.File;
import javax.imageio.ImageIO;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.apache.pdfbox.text.PDFTextStripper;

public class RenderPdf {
  static final String NOTICE =
      "CONFIDENTIAL — contains full trust bank and investment account numbers. Share only with the"
          + " firm's trust auditor.";

  public static void main(String[] args) throws Exception {
    boolean ok = true;
    try (var doc = Loader.loadPDF(new File(args[0]))) {
      var renderer = new PDFRenderer(doc);
      var stripper = new PDFTextStripper();
      for (int i = 0; i < doc.getNumberOfPages(); i++) {
        ImageIO.write(
            renderer.renderImageWithDPI(i, 80), "png", new File(args[1] + "-p" + (i + 1) + ".png"));
        stripper.setStartPage(i + 1);
        stripper.setEndPage(i + 1);
        String text = stripper.getText(doc).replaceAll("\\s+", " ");
        boolean has = text.contains(NOTICE);
        ok &= has;
        System.out.println((has ? "PASS" : "FAIL") + " page " + (i + 1) + " carries the notice");
      }
      System.out.println("pages: " + doc.getNumberOfPages());
    }
    System.exit(ok ? 0 : 1);
  }
}
