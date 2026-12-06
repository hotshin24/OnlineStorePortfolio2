# 도메인 통합 결정(DG-n, 2026-12-06) 기록: 결정 하나당 HTML 하나 → Chrome PDF → docs/pdf/결정/도메인통합결정/
# impl/build.py를 복사해 만들었다. 원문은 decision.txt(형식은 impl/decision.txt와 같음), DG-1 재확인 질문 원문은 reconfirm.txt.
# 대화 안의 다른 표(묶음 안 표 등)는 "열 이름 값;" 문장으로 옮긴다(상품 PC-207 기록 방식).
# 사용: python3 tools/pdfgen/dgrp/build.py <출력폴더>
import os, re, sys
H = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.join(H, '..', 'inv'))
import decision as D
from decision import CSS, EXTRA_CSS, il, one

DAY = '2026-12-06'

def tables_to_text(s):
    out, head = [], None
    for ln in s.split('\n'):
        if ln.startswith('|'):
            cells = [x.strip() for x in ln.strip('|').split('|')]
            if all(re.fullmatch(r':?-+:?', x) for x in cells if x): continue
            if head is None: head = cells; continue
            out.append('- ' + '; '.join(f'{h} {c}' if h else c for h, c in zip(head, cells)))
        else:
            head = None; out.append(ln)
    return '\n'.join(out)

def opts_of(sec):
    o = []
    for m in re.finditer(r'^\| (\*\*)?([A-C])(\*\*)? \| (.*?) \| (.*?) \| (.*?) \|$', sec, re.M): o.append((m.group(2), m.group(4), m.group(5), m.group(6)))
    return o

def load():
    recs = []
    for blk in open(os.path.join(H, 'decision.txt'), encoding='utf-8').read().split('@@')[1:]:
        lines = blk.split('\n'); no = lines[0].strip(); f = {}; opts = []; key = None; buf = []
        def flush():
            if key is None: return
            txt = '\n'.join(buf).strip('\n')
            if key.startswith('opt'):
                m, p, c = txt.split('\n'); opts.append((key[4:], m, p, c))
            else: f[key] = txt
        for ln in lines[1:]:
            if ln.startswith('#'):
                flush(); k, _, v = ln[1:].partition(' ')
                if k == 'opt': key = 'opt ' + v; buf = []
                else: key = k; buf = [v] if v else []
            else: buf.append(ln)
        flush()
        recs.append((no, f['title'], f['target'], tables_to_text(f['what']), f['ex'], opts, f['rec'], f['reason'].replace('\n', ' '),
                     f['choice'], f['answer'], f['apply'].replace('\n', ' ')))
    return recs

def reconfirm():
    s = open(os.path.join(H, 'reconfirm.txt'), encoding='utf-8').read()
    what = re.search(r'무엇을 정하나: (.*)', s).group(1); ex = re.search(r'예시: (.*)', s).group(1)
    r = re.search(r'\*\*추천 ([A-C])[^*]*\*\*\s*(?:이유: )?(.*)', s)
    D.RECONFIRM['DG-1'] = [('묶는 수준', what, ex, opts_of(s), r.group(1), r.group(2).strip(), 'C', '"c, a, a, a"의 c (재확인 1, 질문 3~5)')]

def main(out):
    os.makedirs(out, exist_ok=True); reconfirm()
    for c in load():
        no, ti, tg = c[0], c[1], c[2]
        meta = f'자체 브랜드 패션 온라인몰 DB 설계 · 도메인 통합 결정 · {tg.replace("`", "")} · {DAY} 대화로 결정'
        body = (f'<h1>도메인 통합 결정 {no}. {il(ti)}</h1><div class="meta">{meta}</div>'
                '<div class="box">질문, 설명·예시, 선택지, 추천 이유는 당시 대화 원문 그대로이고, 반영은 답을 받은 뒤 알린 내용과 실제 반영이다. '
                '굵은 기호가 추천안, 파란 행이 고른 안이다. 대화 안의 다른 표는 "열 이름 값;" 문장으로 옮겼다.</div>' + one(c))
        pad = re.sub(r'-(\d)$', r'-0\1', no)
        n = f"도메인통합결정_{pad}_{re.sub(r'[^0-9A-Za-z가-힣]', '', ti)}"
        open(os.path.join(out, n + '.html'), 'w', encoding='utf-8').write(
            f'<!doctype html><html lang="ko"><head><meta charset="utf-8"><title>도메인 통합 결정 {no}. {il(ti)}</title>'
            f'<style>{CSS}{EXTRA_CSS}</style></head><body>{body}</body></html>')
        print(n)

if __name__ == '__main__':
    main(sys.argv[1])
