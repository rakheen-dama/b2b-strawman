#!/bin/bash
# page images of S documents (poppler, 80 dpi)
cd "$(dirname "$0")/${D:-S}"; mkdir -p ../png
for f in "$@"; do docker run --rm -v "$PWD:/w" -w /w poppler681b pdftoppm -r 80 -png "$f.pdf" "img-${D:-S}-$f"; mv img-${D:-S}-$f*.png ../png/; done
