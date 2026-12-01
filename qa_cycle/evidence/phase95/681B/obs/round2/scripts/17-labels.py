# several-accounts PDFs of S: every account label of the HTML tables printed whole in the Account column (white space ignored, counted); no two words of one line overlap; right edge
import re,subprocess,glob,html,os
out=[];bad=0;nd=0;nl=0
for f in sorted(glob.glob("S/*.html")):
  h=open(f).read()
  if 'class="wrap-table"' not in h: continue
  nd+=1; name=os.path.basename(f)[:-5]; want={}
  for t in re.findall(r'<table class="wrap-table">.*?</table>',h,re.S):
    for r in re.findall(r'<tbody>(.*?)</tbody>',t,re.S):
      for tr in re.findall(r'<tr>\s*<td[^>]*>(.*?)</td>',r,re.S):
        l=re.sub(r'\s','',html.unescape(re.sub('<[^>]+>','',tr))); want[l]=want.get(l,0)+1
  x=subprocess.run(["docker","run","--rm","-v",os.getcwd()+"/S:/w","-w","/w","poppler681b","pdftotext","-bbox",name+".pdf","-"],capture_output=True,text=True).stdout
  col="";ov=[];mx=0
  for p in x.split("<page ")[1:]:
    W=[(float(a),float(b),float(c),float(d),html.unescape(w)) for a,b,c,d,w in re.findall(r'xMin="([\d.]+)" yMin="([\d.]+)" xMax="([\d.]+)" yMax="([\d.]+)">([^<]*)<',p)]
    col+="".join(w[4] for w in sorted((w for w in W if w[0]<148),key=lambda w:(round(w[1]/3),w[0]))); mx=max([mx]+[w[2] for w in W])
    W.sort(key=lambda w:(w[1],w[0]))
    for i,a in enumerate(W):
      for b in W[i+1:i+40]:
        if abs(a[1]-b[1])<3 and min(a[2],b[2])-max(a[0],b[0])>0.3: ov.append((a[4],b[4]))
  miss={k:(v,col.count(k)) for k,v in want.items() if col.count(k)<v}
  nl+=sum(want.values()); bad+=bool(miss or ov or mx>538.9)
  out.append(f"{name:38} labels {sum(want.values()):3} {'all whole' if not miss else 'MISSING '+str(miss)} overlaps {len(ov)} {ov[:3] if ov else ''} right edge {mx:.1f}")
out.append(f"TOTAL {nd} documents, {nl} labels, bad {bad}"); open("17-labels.txt","w").write("\n".join(out)+"\n"); print("\n".join(out))
