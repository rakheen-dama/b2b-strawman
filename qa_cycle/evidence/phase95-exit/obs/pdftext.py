# 684A OBS: text of a PDF (pypdf, in a throwaway venv under /tmp). Usage: python pdftext.py <in.pdf> <out.txt>
import sys

from pypdf import PdfReader

reader = PdfReader(sys.argv[1])
with open(sys.argv[2], "w") as out:
    for i, page in enumerate(reader.pages, 1):
        out.write(f"--- page {i}\n{page.extract_text()}\n")
print(f"{len(reader.pages)} page(s)")
