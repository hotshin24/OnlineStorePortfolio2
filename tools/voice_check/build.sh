#!/bin/bash
# 회의 음성 확인 쪽을 파일 하나로 만든다: build.sh <출력 폴더> → python3 -m http.server <포트> --bind 127.0.0.1 -d <출력 폴더>
set -e; cd "$(dirname "$0")"; O=$1; mkdir -p "$O"; T=$(mktemp -d)
../../frontend/admin/node_modules/.bin/rolldown main.ts --format iife --minify -o "$T/main.js" >/dev/null
python3 - "$T/main.js" "$O/index.html" <<'P'
import sys
js=open(sys.argv[1],encoding='utf-8').read(); assert '</script' not in js
open(sys.argv[2],'w',encoding='utf-8').write(open('page.html',encoding='utf-8').read().replace('/*CODE*/',js))
P
rm -rf "$T"; echo "$O/index.html"
