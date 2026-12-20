#!/bin/bash
# 회원 도메인 PDF 생성: 공통코드, 테이블이름, 컬럼정의서, 컬럼 검토 결정, 지시규칙, 정책명세, 회원결정 변경 안내 쪽
# 사용법: tools/pdfgen/build.sh [출력폴더] [--install]
#   출력폴더를 생략하면 임시 폴더에 만든다. --install이면 docs/pdf/의 해당 PDF를 덮어쓴다.
set -euo pipefail
export PYTHONDONTWRITEBYTECODE=1
HERE="$(cd "$(dirname "$0")" && pwd)"; ROOT="$(cd "$HERE/../.." && pwd)"
OUT="${1:-$(mktemp -d)}"; mkdir -p "$OUT"
CHROME="/Applications/Google Chrome.app/Contents/MacOS/Google Chrome"

python3 "$HERE/cmm/cmm.py" "$OUT/cmm.html"          # code_ids.json도 만든다 (컬럼정의서가 읽음)
python3 "$HERE/cols/render.py" "$OUT"               # names.html, columns.html
python3 "$HERE/cols/render.py" "$OUT" --phase1      # names_p1.html, columns_p1.html (1차 테이블만)
python3 "$HERE/policy/render.py" "$OUT/policy.html"
python3 "$HERE/col_decision/col_decision.py" "$OUT/coldec.html"
python3 "$HERE/rules/rules.py" "$OUT/rules.html"
python3 "$HERE/decision_change/chg.py" "$OUT"       # chg03/04/06/07/08/09/10/12/13/15/17/18/20/21/22/23/24/25/26/27/28/30/31/32/35/37/39/41/42/43/44/46/47.html, chgS03/05/06/14/15.html (선행 결정 3·5·6·14·15)

for n in cmm names columns names_p1 columns_p1 coldec rules policy chg03 chg04 chg06 chg07 chg08 chg09 chg10 chg12 chg13 chg15 chg17 chg18 chg20 chg21 chg22 chg23 chg24 chg25 chg26 chg27 chg28 chg30 chg31 chg32 chg35 chg37 chg39 chg41 chg42 chg43 chg44 chg46 chg47 chgS03 chgS05 chgS06 chgS14 chgS15; do
  "$CHROME" --headless=new --disable-gpu --no-pdf-header-footer --user-data-dir="$OUT/chrome-profile" \
    --print-to-pdf="$OUT/$n.pdf" "file://$OUT/$n.html" >/dev/null 2>&1
  echo "$n.pdf $(grep -a -E -c '/Type /Page($|[^s])' "$OUT/$n.pdf")쪽"
done

if [[ "${2:-}" == "--install" ]]; then
  P="$ROOT/docs/pdf"
  cp "$OUT/cmm.pdf"     "$P/테이블_컬럼/11_공통/공통코드_SYS_CODE_회원도메인.pdf"
  cp "$OUT/names.pdf"   "$P/테이블_컬럼/01_회원/회원_테이블이름_확정.pdf"
  cp "$OUT/columns.pdf" "$P/테이블_컬럼/01_회원/회원_컬럼정의서_검토용.pdf"
  cp "$OUT/names_p1.pdf"   "$P/테이블_컬럼/01_회원/회원_테이블이름_확정_1차.pdf"
  cp "$OUT/columns_p1.pdf" "$P/테이블_컬럼/01_회원/회원_컬럼정의서_검토용_1차.pdf"
  cp "$OUT/policy.pdf"  "$P/정책명세/회원도메인_정책명세.pdf"
  cp "$OUT/rules.pdf"   "$P/지시규칙/DB설계_지시규칙_1-8.pdf"
  cp "$OUT/coldec.pdf"  "$P/테이블_컬럼/01_회원/회원_컬럼검토_결정.pdf"
  find "$ROOT" -name '._*' -not -path '*/.git/*' -print0 | xargs -0 rm -f
  echo "설치 완료. 변경 안내 쪽(chg*.pdf)은 README의 방법으로 따로 붙인다."
fi
echo "출력: $OUT"
