#!/bin/bash
# 26일 밤 24번 몫의 PDF: 결정별 PDF 약 280개와 학습 글 여섯 권. 10번의 본 출력이 끝난 뒤 한 번 돌린다.
# 사용(24번 작업 트리에서): bash "/Volumes/Extreme SSD/fastcampus/stability_session1/tools/pdf_turn.sh" run 24번 "결정별과 학습 PDF" bash tools/pdfgen/devlog/night26.sh <작업 폴더> [시험: 만들 개수]
# 하는 일: 원문 모으기 → HTML → PDF(4개씩) → 끝까지 써졌는지, 개수 → 저장소 자리로 → 대장과 빠짐 점검. 커밋은 하지 않는다. 개수를 주면 그만큼만 만들고 옮기지 않는다.
# 앞서 볼 것: 새 답은 answers_1225.py의 G에 / 학습 46의 백업 복원 값 / 학습 27에 고치지 않은 결함의 자세한 길이 없는지
set -euo pipefail
W="$1"; N="${2:-0}"; cd "$(dirname "$0")/../../.."; mkdir -p "$W/dec" "$W/pdf"; rm -f "$W"/pdf/*.pdf
python3 tools/pdfgen/ledger/answers_1225.py | tail -4; python3 tools/pdfgen/dec1225/collect.py >/dev/null; python3 tools/pdfgen/dec1225/build.py "$W/dec" | tail -1
[ -x "$W/wkpdf" ] || swiftc -O tools/pdfgen/util/wkpdf.swift -o "$W/wkpdf" 2>/dev/null
S="27=개발방법론과_AI협업 38=성능튜닝_취소폭주_STB-113 39=배포_10초와_2분 46=마이그레이션_장애대응과_데이터무결성 48=필요할때_부르는_AI_임시작업자 49=역압력과_독립품질보증"
for x in $S; do python3 tools/pdfgen/devlog/study_pdf.py "${x%%=*}" "$W/${x#*=}.html"; ! grep -qiE 'tailscale|100\.[0-9]+\.[0-9]+\.[0-9]+' "$W/${x#*=}.html" || { echo "올리지 않을 말이 있음: $x"; exit 1; }; done
W="$W" N="$N" S="$S" python3 - <<'P'
import os, subprocess, unicodedata, shutil
from concurrent.futures import ThreadPoolExecutor
W, N = os.environ['W'], int(os.environ['N']); nf = lambda s: unicodedata.normalize('NFC', s)
names = [l.strip() for l in open(f'{W}/dec/names.txt', encoding='utf8') if l.strip()]
html = {nf(f): os.path.join(d, f) for d, _, fs in os.walk(f'{W}/dec') for f in fs if f.endswith('.html')}
todo = []
for i, n in enumerate(names):
    d, b = n.split('/', 1); h = html.get(nf(b) + '.html') or html.get(f'{i}.html') or html.get(f'{i:03d}.html') or html.get(f'{i + 1}.html')
    assert h, ('HTML이 없음', n, sorted(html)[:3]); todo.append((h, f'docs/pdf/결정/{d}', b, ('12', '10')))
todo += [(f'{W}/{x.split("=")[1]}.html', 'docs/pdf/구현', x.split('=')[1], ('14', '14')) for x in os.environ['S'].split()]
if N: todo = todo[:N] + todo[-1:]
def one(k):
    h, d, b, m = todo[k]; o = f'{W}/pdf/{k}.pdf'
    for t in range(2):
        if os.path.exists(o): os.remove(o)
        subprocess.run([f'{W}/wkpdf', h, o, 'portrait', *m], stdout=subprocess.DEVNULL, timeout=400)
        if os.path.exists(o) and open(o, 'rb').read()[-2048:].rstrip().endswith(b'%%EOF'): return None
    return b
with ThreadPoolExecutor(4) as e: bad = [x for x in e.map(one, range(len(todo))) if x]
assert not bad, ('끝까지 써지지 않음', bad)
if not N:
    for k, (h, d, b, m) in enumerate(todo):
        os.makedirs(d, exist_ok=True); old = [f for f in os.listdir(d) if nf(f) == nf(b) + '.pdf']
        shutil.copyfile(f'{W}/pdf/{k}.pdf', os.path.join(d, old[0] if old else b + '.pdf'))
print('PDF', len(todo), '옮김' if not N else '시험만, 옮기지 않음')
P
[ "$N" != 0 ] || { python3 tools/pdfgen/ledger/ledger.py --disk "/Volumes/Extreme SSD/fastcampus/OnlineStorePortfolio2" | tail -2; python3 tools/pdfgen/ledger/missing.py | tail -3; echo "다음: 쪽 이미지 몇 장을 보고, git add docs → 커밋"; }
