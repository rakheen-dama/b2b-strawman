import com.openhtmltopdf.pdfboxout.*; import java.io.*; import java.nio.file.*; import java.util.*; import java.util.regex.*;
import org.apache.pdfbox.Loader; import org.apache.pdfbox.text.*; import org.apache.pdfbox.rendering.*;
public class Cmp {
  static byte[] pdf(String x) throws Exception { x=Pattern.compile("&([A-Za-z][A-Za-z0-9]*);").matcher(x).replaceAll(r->{ if(Set.of("amp","lt","gt","quot","apos").contains(r.group(1))) return Matcher.quoteReplacement(r.group()); int[] cp=new int[2]; org.jsoup.nodes.Entities.codepointsForName(r.group(1),cp); return "&#"+cp[0]+";";});
    var bo=new ByteArrayOutputStream(); var b=new PdfRendererBuilder(); b.withHtmlContent(x,null); b.toStream(bo); b.run(); return bo.toByteArray(); }
  static String glyphs(byte[] p, List<Integer> img) throws Exception { try(var d=Loader.loadPDF(p)){ var sb=new StringBuilder(); var st=new PDFTextStripper(){ protected void writeString(String t, List<TextPosition> ps) throws IOException { for(var q:ps) sb.append(getCurrentPageNo()).append(' ').append(q.getXDirAdj()).append(' ').append(q.getYDirAdj()).append(' ').append(q.getWidthDirAdj()).append(' ').append(q.getFontSizeInPt()).append(q.getUnicode()).append('\n'); } }; st.getText(d); var r=new PDFRenderer(d); for(int i=0;i<d.getNumberOfPages();i++){ var im=r.renderImageWithDPI(i,72); img.add(Arrays.hashCode(im.getRGB(0,0,im.getWidth(),im.getHeight(),null,0,im.getWidth()))); } return sb.toString(); } }
  public static void main(String[] a) throws Exception {
    String oldCss=Files.readString(Path.of(a[0])), newCss=Files.readString(Path.of(a[1])); int same=0,diff=0,multi=0;
    for(int i=2;i<a.length;i++){ String h=Files.readString(Path.of(a[i])); if(!h.contains(oldCss)) { System.out.println("no css: "+a[i]); continue; }
      if(h.contains("<h3>Trust accounts</h3>")) { multi++; continue; }
      var g1=new ArrayList<Integer>(); var g2=new ArrayList<Integer>(); String s1=glyphs(pdf(h),g1), s2=glyphs(pdf(h.replace(oldCss,newCss)),g2);
      if(s1.equals(s2)&&g1.equals(g2)) same++; else { diff++; System.out.println("DIFF "+a[i]); } }
    System.out.println("single-layout documents identical (glyph positions and page images): "+same+", different: "+diff+"; several-accounts skipped: "+multi); } }
