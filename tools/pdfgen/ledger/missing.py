#!/usr/bin/env python3
"""답한 결정이 문서에서 빠졌는지 저절로 견준다 (사용자 지시 12-25 14:18, 24번 세션). 몇 초 걸린다.
사용: python3 tools/pdfgen/ledger/missing.py [--strict]     → docs/문서관리/답_빠짐점검.tsv, 화면에 요약
견주는 것: 01_승인묶음.md의 답과 승인_시각기록.tsv의 번호 ↔ ① 고칠 문서 표 ② 결정 PDF(한 권인 도메인은 기록의 원본) ③ 질문 원문 ④ 정책명세 원본의 근거 번호
번호가 있다는 것까지만 본다. 글이 맞는지는 사람이 본다. --strict이면 ①②③에서 빠진 것이 있을 때 1로 끝난다."""
import json, os, re, sys, unicodedata
from collections import Counter
from pathlib import Path
R = Path(__file__).resolve().parents[3]; sys.path[:0] = [str(R / 'tools/pdfgen' / d) for d in ('ledger', 'dec1225', 'devlog')]
import answers_1225 as A
import build as D

nf = lambda s: unicodedata.normalize('NFC', s); ID = r'(?:IM|WC|CL|NS|PM|PC|DC|OC|IC|CM|SY|AD|C|PYC|AI)-\d+'


def main():
    by = {x.partition('=')[0] for g in A.G for x in g[0].split()}; ans = {k: (w, p) for w, k, p in A.answers(by)}
    log = (R / 'docs/개발기록/승인_시각기록.tsv').read_text(); seen = set()
    for m in re.finditer(r'(?<![A-Za-z-])([A-Z]{1,3})-(\d+)((?:[·,~]\s?\d+)*)', '\n'.join(l for l in log.split('\n') if '2026-12-25' in l)):
        n = int(m[2]); seen.add(f'{m[1]}-{n}')
        for s, x in re.findall(r'([·,~])\s?(\d+)', m[3]):
            seen |= {f'{m[1]}-{i}' for i in (range(n, int(x) + 1) if s == '~' and 0 < int(x) - n < 40 else [int(x)])}; n = int(x)
    seen = {k for k in seen if re.fullmatch(ID, k)}
    pdf = [nf(p.name) for p in (R / 'docs/pdf/결정').rglob('*.pdf')]
    O = json.load(open(R / 'tools/pdfgen/dec1225/originals.json')); pol = {p.name: p.read_text() for p in (R / 'tools/pdfgen/policy').glob('*content.py')}
    out, bad = [], Counter()
    for k in sorted(set(ans) | seen, key=lambda k: (re.sub(r'\d+$', '', k), int((re.findall(r'\d+$', k) or ['0'])[0]))):
        w, p = ans.get(k, ('기록에만', '')); num = bool(re.fullmatch(ID, k)); one = k.split('-')[0] in D.RECORD
        t = '있음' if k in by else '빠짐'
        o = '-' if not num else '있음' if O.get(k) else '빠짐'
        d = '-' if not num else '기록 한 권에 (다시 출력해야 들어감)' if one and O.get(k) else '빠짐' if one else '있음' if any(re.search(rf'_{re.escape(k)}(_|\.)', n) for n in pdf) else '빠짐'
        c = '-' if not num else ', '.join(sorted(n for n, s in pol.items() if re.search(rf'(?<![A-Za-z-]){re.escape(k)}(?!\d)', s))) or '없음'
        for a, b in (('고칠 문서 표', t), ('질문 원문', o), ('결정 PDF', d), ('정책명세 근거', c)): bad[a] += b in ('빠짐', '없음')
        if k not in ans: bad['답 원문에서 못 읽음'] += 1
        out.append('\t'.join((k, w, p, t, o, d, c)))
    (R / 'docs/문서관리/답_빠짐점검.tsv').write_text('번호\t답한 때\t고른 안\t고칠 문서 표\t질문 원문\t결정 PDF\t정책명세 근거\n' + '\n'.join(out) + '\n')
    print('답', len(out), dict(bad)); print('표나 원문에 빠짐', [l.split('\t')[0] for l in out if '빠짐' in l.split('\t')[3:5]]); print('기록에만 있는 번호', sorted(seen - set(ans)))
    if '--strict' in sys.argv and (bad['고칠 문서 표'] or bad['질문 원문'] or bad['결정 PDF']): sys.exit(1)


if __name__ == '__main__': main()
