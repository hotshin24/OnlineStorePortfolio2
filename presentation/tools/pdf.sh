#!/bin/sh
# 발표 화면을 16:9 PDF로. sh tools/pdf.sh <나갈 파일.pdf> [share]
D=$(cd "$(dirname "$0")/.." && pwd); T=$(mktemp -d)
"/Applications/Google Chrome.app/Contents/MacOS/Google Chrome" --headless=new --disable-gpu --no-pdf-header-footer --user-data-dir="$T" --virtual-time-budget=5000 --print-to-pdf="$1" "file://$D/index.html?print${2:+&$2}" 2>/dev/null
rm -rf "$T"
