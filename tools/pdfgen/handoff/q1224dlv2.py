"""배송 2차 확정 질문 30개(DC-237~DC-266, 2026-12-24, 8번 세션)를 결정 기록 튜플로 만든다. 원문은 docs/db/2차재설계/결정기록_*.md의 "질문 원문"이고 여기서 고치지 않는다."""
import glob, os, re, sys, unicodedata
HERE = os.path.dirname(os.path.abspath(__file__)); sys.path.insert(0, HERE)
from q1210 import _split
D = os.path.join(HERE, '..', '..', '..', 'docs', 'db', '2차재설계')
SECS, ANS, REF, SRC, FIRST, LIST = {}, {}, {}, {}, {}, {}
for f in sorted(os.listdir(D)):
    n = unicodedata.normalize('NFC', f)
    if not (n.startswith('결정기록_') and 'DC-' in n and n.endswith('.md')): continue
    s = open(os.path.join(D, f), encoding='utf-8').read(); got = []
    for m in re.finditer(r'^### 질문 \d+\. ([^\n]+) \((DC-\d+)\)\n(.*?)(?=^### |^## |\Z)', s, re.S | re.M): SECS[m[2]] = (m[1].strip(), m[3].strip()); got.append(m[2])
    for no in got:
        row = next(l for l in s.split('\n') if re.match(rf'\| {no}( A)? \|', l)); c = [x.strip() for x in row.strip('|').split('|')]
        ANS[no] = c[3].strip('*') if len(c) == 5 else c[0].split()[1]; REF[no] = c[-1]
        SRC[no] = n; FIRST[no] = got[0]; LIST[no] = '\n'.join(f'{i}. {SECS[x][0]} ({x})' for i, x in enumerate(got, 1))
    U = re.search(r'사용자 답: "([^"]+)"', s)[1]
    for no in got: ANS[no] = (ANS[no], U)
assert sorted(SECS) == [f'DC-{i}' for i in range(237, 267)], sorted(SECS)
CTX = '경위: 2026-12-24 8번 세션. 2차 57개 테이블 재설계의 배송 13개. 반영 2026-12-25(차수 2차, `next` 브랜치 V50·V51). 원문은 `docs/db/2차재설계/{}`, 확정한 구조 전체는 `docs/db/2차재설계/확정설계_배송.md`.\n\n'


def entry(no, target):
    ti, body = SECS[no]; rec = re.search(r'\*\*([A-D]) \(추천\)\*\*', body)[1]; sel, u = ANS[no]
    w, opts, rec2, rs = _split(re.sub(r'\*\*추천 이유:\*\*', f'**추천 {rec}.**', re.sub(r'^\| \*\*([A-D]) \(추천\)\*\* \|', r'| \1 |', body.replace('| 선택지 |', '| 안 |'), flags=re.M))); assert opts and rec2 == rec, (no, rec, rec2)
    pre = CTX.format(SRC[no]) + ('[질문 목록]\n' + LIST[no] + '\n\n[질문 원문]\n' if FIRST[no] == no else f'질문 목록은 {FIRST[no]} 경위.\n\n[질문 원문]\n')
    return (no, ti, target, pre + w, opts, rec, rs, sel, f'"{u}"' + (', 추천안' if sel == rec else ''), REF[no])
