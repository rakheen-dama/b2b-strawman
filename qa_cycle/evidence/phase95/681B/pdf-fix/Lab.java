import com.openhtmltopdf.pdfboxout.*;
import java.io.*; import java.nio.file.*; import java.util.*; import java.util.regex.*;
import org.apache.pdfbox.Loader; import org.apache.pdfbox.text.*; import org.apache.pdfbox.rendering.*;
public class Lab {
  static String xform(String html, String css){
    // opt in: tables whose first header is Account
    Matcher m=Pattern.compile("(?s)<table><thead><tr>(<th>Account</th>.*?)</tr></thead>(.*?)</table>").matcher(html);
    StringBuilder sb=new StringBuilder();
    while(m.find()){
      String[] hs=m.group(1).replace("</th>","").split("<th>"); List<String> cls=new ArrayList<>();
      StringBuilder h=new StringBuilder();
      for(String x:hs){ if(x.isEmpty())continue; String c=x.equals("Account")?"wrap":x.equals("Date")?"date":x.matches("Amount|Balance|Opening balance|General balance|Invested.*|Total held.*|Gross.*|Fund.*|Net.*")?"num":"";
        cls.add(c); h.append(c.isEmpty()?"<th>":"<th class=\""+c+"\">").append(x).append("</th>"); }
      StringBuilder b=new StringBuilder();
      Matcher r=Pattern.compile("(?s)<td[^>]*>(.*?)</td>").matcher(m.group(2)); int i=0;
      while(r.find()){ String c=cls.get(i++%cls.size()); r.appendReplacement(b, Matcher.quoteReplacement((c.isEmpty()?"<td>":"<td class=\""+c+"\">")+r.group(1)+"</td>")); }
      r.appendTail(b);
      m.appendReplacement(sb, Matcher.quoteReplacement("<table class=\"wrap-table\"><thead><tr>"+h+"</tr></thead>"+b+"</table>"));
    }
    m.appendTail(sb);
    return sb.toString().replaceFirst("</style>", Matcher.quoteReplacement(css+"</style>"));
  }
  public static void main(String[] a) throws Exception {
    String css=Files.readString(Path.of(a[0])); Path out=Path.of(a[1]); Files.createDirectories(out);
    for(int i=2;i<a.length;i++){ String html=Files.readString(Path.of(a[i])); 
      String x=css.isBlank()?html:xform(html,css); String name=Path.of(a[i]).getFileName().toString().replace(".html","");
      Matcher em=Pattern.compile("&([A-Za-z][A-Za-z0-9]*);").matcher(x);
      x=em.replaceAll(r->{ if(Set.of("amp","lt","gt","quot","apos").contains(r.group(1))) return Matcher.quoteReplacement(r.group()); int[] cp=new int[2]; org.jsoup.nodes.Entities.codepointsForName(r.group(1),cp); return "&#"+cp[0]+";";});
      var bo=new ByteArrayOutputStream(); var b=new PdfRendererBuilder(); b.withHtmlContent(x,null); b.toStream(bo); b.run();
      Files.write(out.resolve(name+".pdf"), bo.toByteArray());
      try(var d=Loader.loadPDF(bo.toByteArray())){
        float[] mx={0}; StringBuilder big=new StringBuilder();
        var st=new PDFTextStripper(){ protected void writeString(String t, List<TextPosition> ps) throws IOException { for(var p:ps){ float e=p.getXDirAdj()+p.getWidthDirAdj(); if(!p.getUnicode().isBlank()){ mx[0]=Math.max(mx[0],e); if(e>538.6) big.append(p.getUnicode()); } } super.writeString(t,ps);} };
        st.setSortByPosition(true); String txt=st.getText(d); Files.writeString(out.resolve(name+".txt"),txt);
        System.out.printf("%-40s max %.1f pages %d %s%n",name,mx[0],d.getNumberOfPages(),big.length()>0?"CLIPPED "+big:"ok");
        var rr=new PDFRenderer(d); for(int p=0;p<Math.min(3,d.getNumberOfPages());p++) javax.imageio.ImageIO.write(rr.renderImageWithDPI(p,90),"png",out.resolve(name+"-"+(p+1)+".png").toFile());
      }
    }
  }
}
