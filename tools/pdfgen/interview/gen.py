"""1차 면접 예상 질문·답변 PDF (docs/pdf/질문/면접/).

실행: python3 tools/pdfgen/interview/gen.py <작업 폴더> [--install]
원고는 q/NN_이름.md (도메인 하나 = 파일 하나). 줄 머리로 읽는다:
  T: 제목   S: 30초 소개   F: 흐름 (| 로 나눔)   # 묶음 제목
  Q: 질문 (Q*: 는 꼭 준비할 핵심 질문)   A: 답   + 꼬리 질문 | 답   = 근거
근거(=)의 `이름`은 저장소 코드·테스트·SQL에 실제로 있는지, 경로는 파일이 있는지 대조하고 없으면 멈춘다.
00 질문 목록은 이 원고들에서 자동으로 만든다.
"""
import glob, html, os, re, subprocess, sys, unicodedata
from concurrent.futures import ThreadPoolExecutor

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.abspath(os.path.join(HERE, '..', '..', '..'))
DAY = '2026-12-20'
CSS = '''
@page { size: A4 portrait; margin: 14mm 16mm; }
* { box-sizing: border-box; }
body { font-family: AppleGothic, sans-serif; font-size: 9.8pt; line-height: 1.68; color: #222; margin: 0; }
h1, h2, h3 { font-weight: 400; margin: 0; } b { font-weight: 700; }
.top { font-size: 9pt; color: #777; } h1 { font-size: 22pt; line-height: 1.3; margin: 1mm 0 4mm; }
.say { background: #f3ede3; padding: 4mm 5mm; margin: 0 0 3mm; } .say .k { color: #8a6a3c; font-size: 9pt; margin-bottom: 1mm; }
.flow { font-size: 9pt; margin: 0 0 4mm; color: #444; } .flow span { display: inline-block; border: 1px solid #bbb; padding: .6mm 2.4mm; margin: 0 1mm 1.2mm 0; }
h2 { font-size: 13.5pt; border-bottom: 1.5px solid #333; padding-bottom: 1.2mm; margin: 7mm 0 3.5mm; }
.q { break-inside: avoid; margin: 0 0 5mm; }
.qt { font-size: 11pt; line-height: 1.5; margin-bottom: 1mm; } .qt .n { color: #8a6a3c; margin-right: 2mm; }
.star { display: inline-block; background: #333; color: #fff; font-size: 7.6pt; padding: 0 1.8mm; margin-left: 2mm; line-height: 1.6; vertical-align: 1px; }
.a { margin: 0 0 1.4mm; }
.f { border-left: 3px solid #cbb894; padding: .3mm 0 .3mm 3.5mm; margin: 0 0 1.2mm; font-size: 9.2pt; line-height: 1.6; } .f .fq { color: #6b4e22; }
.e { font-size: 8pt; color: #888; line-height: 1.45; overflow-wrap: anywhere; }
code { font-family: Monaco, monospace; font-size: .88em; overflow-wrap: anywhere; }
table { border-collapse: collapse; width: 100%; font-size: 9pt; margin: 0 0 4mm; } th, td { border: 1px solid #cfc7ba; padding: 1.3mm 2mm; text-align: left; vertical-align: top; } th { background: #ece3d5; font-weight: 400; }
.li { break-inside: avoid; margin: 0 0 4.5mm; } .li h3 { font-size: 11.5pt; margin-bottom: 1mm; color: #6b4e22; }
.row { font-size: 9.2pt; line-height: 1.55; padding-left: 12mm; text-indent: -12mm; } .row .n { display: inline-block; width: 12mm; text-indent: 0; color: #888; } .row.s { font-weight: 700; }
.note { border-left: 4px solid #9a7b4f; background: #f7f3ec; padding: 2mm 4mm; margin: 0 0 4mm; break-inside: avoid; }
ul { margin: 0 0 3mm; padding-left: 6mm; }
'''


def il(s):
    s = html.escape(s, quote=False)
    return re.sub(r'`(.+?)`', r'<code>\1</code>', s)


def parse(path):
    d = dict(no=os.path.basename(path)[:2], sec=[], T='', S='', F=[])
    q = None
    for i, l in enumerate(open(path, encoding='utf8').read().split('\n'), 1):
        if not l.strip(): continue
        m = re.match(r'(T|S|F|Q\*?|A): (.+)$|(#|\+|=) (.+)$', l)
        assert m, f'{path}:{i} 모르는 줄 {l[:40]}'
        k, v = (m.group(1), m.group(2)) if m.group(1) else (m.group(3), m.group(4))
        if k in 'TS': d[k] = v
        elif k == 'F': d['F'] = v.split(' | ')
        elif k == '#': d['sec'].append((v, []))
        elif k.startswith('Q'):
            q = dict(q=v, star=k == 'Q*', a='', f=[], e=''); d['sec'][-1][1].append(q)
        elif k == 'A': q['a'] = v
        elif k == '+':
            a, b = v.split(' | ', 1); q['f'].append((a, b))
        else: q['e'] = v
    n = 0
    for _, qs in d['sec']:
        for x in qs:
            n += 1; x['n'] = f'{int(d["no"])}-{n}'
            assert x['a'], f'{path} {x["n"]} 답 없음'
    return d


def check(docs):
    """근거의 이름·경로가 저장소에 있는지"""
    src, names = [], set()
    for pat in ('backend/src/**/*.java', 'backend/src/main/resources/**/*.xml', 'db/**/*.sql', 'frontend/*/package.json'):
        for f in glob.glob(f'{ROOT}/{pat}', recursive=True):
            if os.path.basename(f).startswith('._'): continue
            names.add(os.path.basename(f).rsplit('.', 1)[0]); src.append(open(f, encoding='utf8').read())
    src = '\n'.join(src); bad = []
    files = {unicodedata.normalize('NFC', os.path.basename(f)) for f in glob.glob(f'{ROOT}/db/migration/*.sql')}
    for d in docs:
        for _, qs in d['sec']:
            for x in qs:
                for t in re.findall(r'`(.+?)`', x['e']):
                    if t not in names and not re.search(r'\b' + re.escape(t) + r'\b', src): bad.append((x['n'], t))
                for t in re.findall(r'(?<![\w/])((?:docs|frontend|backend|db|tools)/[^\s,]+|V\d+__\w+\.sql)', x['e']):
                    ok = t in files if t.startswith('V') else any(os.path.exists(os.path.join(ROOT, unicodedata.normalize(m, t))) for m in ('NFC', 'NFD'))
                    if not ok: bad.append((x['n'], t))
    assert not bad, f'저장소에 없는 근거 {bad}'


def page(title, body):
    return f'<!doctype html><html lang="ko"><head><meta charset="utf-8"><title>{title}</title><style>{CSS}</style></head><body>{body}</body></html>'


def doc(d):
    cnt = sum(len(q) for _, q in d['sec'])
    b = (f'<div class="top">1차 면접 예상 질문 {d["no"]} · 질문 {cnt}개 · {DAY} 코드 기준</div><h1>{il(d["T"])}</h1>'
         f'<div class="say"><div class="k">30초 소개</div>{il(d["S"])}</div><div class="flow">' + ''.join(f'<span>{il(x)}</span>' for x in d['F']) + '</div>')
    for t, qs in d['sec']:
        for i, x in enumerate(qs):
            h = f'<h2>{il(t)}</h2>' if i == 0 else ''
            b += ('<div class="q">' + h + f'<div class="qt"><span class="n">{x["n"]}</span>{il(x["q"])}' + ('<span class="star">핵심</span>' if x['star'] else '') + '</div>'
                  f'<div class="a">{il(x["a"])}</div>' + ''.join(f'<div class="f"><span class="fq">↳ {il(a)}</span><br>{il(c)}</div>' for a, c in x['f'])
                  + (f'<div class="e">근거: {il(x["e"])}</div>' if x['e'] else '') + '</div>')
    return page(d['T'], b)


def index(docs):
    tot = sum(len(q) for d in docs for _, q in d['sec']); star = sum(x['star'] for d in docs for _, q in d['sec'] for x in q)
    fol = sum(len(x['f']) for d in docs for _, q in d['sec'] for x in q)
    from facts import FACTS
    b = (f'<div class="top">1차 면접 예상 질문 00 · {DAY} 코드 기준</div><h1>질문 목록과 준비 방법</h1>'
         f'<div class="say">1차에서 만든 것만으로 받을 수 있는 질문 {tot}개와 꼬리 질문 {fol}개를 도메인별로 정리했습니다. 굵은 글씨 {star}개가 핵심 질문입니다. 시간이 없으면 핵심 질문부터 준비하세요.</div>'
         '<h2>준비 순서</h2><ul>'
         '<li><b>먼저 세 흐름을 손으로 그립니다.</b> 주문 생성(05), 재고 예약·할당·차감(04), 결제 T1 → PG → T2(06). 질문의 절반이 여기서 나옵니다.</li>'
         '<li><b>코드를 열어 따라갑니다.</b> <code>OrderCreateService</code>, <code>StockCommitmentService</code>, <code>PaymentService</code>, <code>RefundProcessor</code> 네 파일입니다.</li>'
         '<li><b>답은 결론 → 이유 → 예 순으로</b> 30초 안에 말하고, 나머지는 꼬리 질문에서 풉니다. 외우지 말고 본인 말로 바꾸세요.</li>'
         '<li><b>안 한 것은 안 했다고 말합니다.</b> 부하 테스트, 실제 PG·택배 연동, 자동 배포, 로그인 요청 횟수 제한은 없습니다. 13번에 답이 있습니다.</li></ul>'
         '<h2>외워 둘 숫자</h2><table><tr><th style="width:34%">항목</th><th>값</th></tr>' + ''.join(f'<tr><td>{il(a)}</td><td>{il(c)}</td></tr>' for a, c in FACTS) + '</table>'
         '<h2>전체 질문 목록</h2>')
    for d in docs:
        rows = [f'<div class="row{" s" if x["star"] else ""}"><span class="n">{x["n"]}</span>{il(x["q"])}</div>' for _, q in d['sec'] for x in q]
        b += f'<div class="li"><h3>{d["no"]}. {il(d["T"])}</h3>' + ''.join(rows) + '</div>'
    return page('면접 예상 질문 목록', b), tot, star, fol


def main():
    out = os.path.abspath(sys.argv[1]); os.makedirs(out, exist_ok=True); sys.path.insert(0, HERE)
    docs = [parse(f) for f in sorted(glob.glob(f'{HERE}/q/[0-9]*.md'))]
    check(docs)
    h, tot, star, fol = index(docs); todo = [('00_질문목록', h)]
    for d, f in zip(docs, sorted(glob.glob(f'{HERE}/q/[0-9]*.md'))):
        todo.append((unicodedata.normalize('NFC', os.path.basename(f)[:-3]) + '_면접질문', doc(d)))
    wk = f'{out}/wkpdf'
    if not os.path.exists(wk): subprocess.run(['swiftc', '-O', f'{ROOT}/tools/pdfgen/util/wkpdf.swift', '-o', wk], check=True, stderr=subprocess.DEVNULL)

    def one(t):
        n, h = t
        open(f'{out}/{n}.html', 'w', encoding='utf8').write(h)
        subprocess.run([wk, f'{out}/{n}.html', f'{out}/{n}.pdf', 'portrait', '14', '16'], check=True, stdout=subprocess.DEVNULL)
        assert open(f'{out}/{n}.pdf', 'rb').read()[-2048:].rstrip().endswith(b'%%EOF'), f'{n} PDF가 끝까지 써지지 않음'
    with ThreadPoolExecutor(4) as ex: list(ex.map(one, todo))
    print(f'문서 {len(todo)}개, 질문 {tot}개(핵심 {star}), 꼬리 질문 {fol}개')
    if '--install' in sys.argv:
        base = [x for x in os.listdir(f'{ROOT}/docs/pdf') if unicodedata.normalize('NFC', x) == '질문'][0]
        to = f'{ROOT}/docs/pdf/{base}/면접'; os.makedirs(to, exist_ok=True)
        for n, _ in todo: open(f'{to}/{n}.pdf', 'wb').write(open(f'{out}/{n}.pdf', 'rb').read())


if __name__ == '__main__': main()
