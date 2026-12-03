// FU-95-3 OBS helper: prints a PDF's text with PDFBox (the library the backend's own tests use),
// in reading order (sorted by position, as the page shows it), and with a second argument also
// renders page 1 to that PNG path.
// Run: java -cp <pdfbox>:<pdfbox-io>:<fontbox>:<commons-logging> PdfText.java file.pdf [page1.png]
import java.io.File;
import javax.imageio.ImageIO;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.apache.pdfbox.text.PDFTextStripper;

public class PdfText {
  public static void main(String[] args) throws Exception {
    try (var doc = Loader.loadPDF(new File(args[0]))) {
      var stripper = new PDFTextStripper();
      stripper.setSortByPosition(true);
      System.out.print(stripper.getText(doc));
      if (args.length > 1) {
        ImageIO.write(new PDFRenderer(doc).renderImageWithDPI(0, 110), "png", new File(args[1]));
      }
    }
  }
}
