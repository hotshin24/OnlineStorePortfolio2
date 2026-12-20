"""설명 PDF (docs/pdf/질문/<번호_도메인>/에서 topics.py·gen.py가 만들지 않는 것).

실행: python3 tools/pdfgen/interview/notes.py <작업 폴더> [--install] [이름 일부 ...]
원고는 notes/<번호_도메인>.md. `=== 파일이름 | 제목`, `>` 한 줄 답, `##` 제목, `| 너비 | 너비`(숫자만) 다음 줄부터 표, `-`·`1.` 목록,
``` 코드, `~` 답변 당시와 달라진 점. 백틱 안의 테이블·컬럼·코드 이름이 저장소에 없으면 멈춘다(`~` 줄은 옛 이름을 적으므로 보지 않는다).
"""
import glob, html, os, re, subprocess, sys, unicodedata
from concurrent.futures import ThreadPoolExecutor
HERE = os.path.dirname(os.path.abspath(__file__)); sys.path.insert(0, HERE)
from topics import CSS, ROOT
META = '2026-12-20 설계·코드 기준'
CSS2 = CSS.replace('font-size:10.5pt;line-height:1.5','font-size:10pt;line-height:1.42').replace('padding:6px 8px','padding:4px 7px').replace('margin:18px 0 4px','margin:13px 0 3px') + 'pre{background:#f4f6f9;padding:8px 10px;font-family:Monaco,monospace;font-size:8.5pt;white-space:pre-wrap;break-inside:avoid}.chg{border-left:3px solid #9a5b00;padding:2px 10px;margin-top:16px;break-inside:avoid}ol{margin:4px 0;padding-left:24px}h2{break-after:avoid}'
nfc = lambda s: unicodedata.normalize('NFC', s)


def inl(s):
    s = html.escape(s, quote=False)
    s = re.sub(r'`(.+?)`', lambda m: '<code>' + re.sub(r'([_.])', r'\1<wbr>', m.group(1)) + '</code>', s)
    return re.sub(r'\*\*(.+?)\*\*', r'<b>\1</b>', s)


def cells(l):  # 이름 속 (|)는 칸 나눔이 아니다
    return [c.replace('\0', '|').strip() for c in l.replace('(|)', '(\0)').strip().lstrip('|').rstrip('|').split('|')]


def render(title, lines):
    """제목과 그 다음 블록을 한 덩어리로 묶어 쪽 끝에 제목만 남지 않게 한다"""
    out, chg, i = [], [], 0
    while i < len(lines):
        l = lines[i]
        if not l.strip(): i += 1; continue
        if l.startswith('~ '): chg.append(inl(l[2:])); i += 1; continue
        if l.startswith('> '): out.append(f'<p class="k"><b>한 줄 답:</b> {inl(l[2:])}</p>')
        elif l.startswith('## '): out.append(('h', f'<h2>{inl(l[3:])}</h2>'))
        elif l.startswith('```'):
            j = i + 1
            while not lines[j].startswith('```'): j += 1
            out.append('<pre>' + html.escape('\n'.join(lines[i + 1:j])) + '</pre>'); i = j
        elif l.startswith('|'):
            j = i
            while j < len(lines) and lines[j].startswith('|'): j += 1
            rows = [cells(x) for x in lines[i:j]]; w = rows[0]
            assert all(x.isdigit() for x in w) and abs(sum(map(int, w)) - 100) < 2, (title, l)
            for r in rows[1:]: assert len(r) == len(w), (title, r)
            out.append('<table><colgroup>' + ''.join(f'<col style="width:{x}%">' for x in w) + '</colgroup><tr>' + ''.join(f'<th>{inl(c)}</th>' for c in rows[1]) + '</tr>'
                       + ''.join('<tr>' + ''.join(f'<td>{inl(c)}</td>' for c in r) + '</tr>' for r in rows[2:]) + '</table>'); i = j - 1
        elif re.match(r'(- |\d+\. )', l):
            num = not l.startswith('- '); j = i; it = []
            while j < len(lines) and re.match(r'\d+\. ' if num else '- ', lines[j]): it.append(inl(re.sub(r'^(- |\d+\. )', '', lines[j]))); j += 1
            t = 'ol' if num else 'ul'; out.append(f'<{t}>' + ''.join(f'<li>{x}</li>' for x in it) + f'</{t}>'); i = j - 1
        else: out.append(f'<p>{inl(l)}</p>')
        i += 1
    body, k = '', 0
    while k < len(out):
        if isinstance(out[k], tuple):
            nxt = out[k + 1]; body += f'<div class="sec">{out[k][1]}{nxt}</div>'; k += 2
        else: body += out[k]; k += 1
    if chg: body += '<div class="chg"><h2>처음 답한 때와 달라진 점</h2><ul>' + ''.join(f'<li>{c}</li>' for c in chg) + '</ul></div>'
    return f'<!doctype html><html lang="ko"><head><meta charset="utf-8"><title>{title}</title><style>{CSS2}</style></head><body><h1>{html.escape(title)}</h1><p class="m">{META}</p>{body}</body></html>'


def load():
    docs = []
    for f in sorted(glob.glob(f'{HERE}/notes/*.md')):
        if os.path.basename(f).startswith('._'): continue
        for part in re.split(r'^=== ', open(f, encoding='utf8').read(), flags=re.M)[1:]:
            head, rest = part.split('\n', 1); name, title = [x.strip() for x in head.split(' | ')]
            docs.append((nfc(os.path.basename(f))[:-3], nfc(name), title, rest.split('\n')))
    return docs


def check(docs):
    src = []
    for pat in ('db/migration/*.sql', 'backend/src/main/**/*.java', 'backend/src/main/**/*.xml', 'backend/src/main/**/*.yml', 'backend/src/test/**/*.java', 'frontend/customer/src/**/*.ts*', 'tools/pdfgen/*/data.py', 'tools/pdfgen/*/cmm.py', 'tools/pdfgen/sou/*.py', 'tools/pdfgen/wms/*.py'):
        src += [open(f, encoding='utf8').read() for f in glob.glob(f'{ROOT}/{pat}', recursive=True) if not os.path.basename(f).startswith('._')]
    src = '\n'.join(src); bad = []
    for d, n, t, ls in docs:
        for l in ls:
            if l.startswith('~ ') or '(예)' in t: continue
            for x in re.findall(r'`(.+?)`', l):
                for w in re.findall(r'[A-Z][A-Z0-9]*_[A-Z0-9_]+|[A-Z][a-z]+[A-Z]\w+', x):
                    if not w.startswith('SCM_SETTLEMENT_') and not re.search(r'(?<![A-Za-z0-9_])' + re.escape(w.rstrip('_')), src): bad.append((n, w))
    assert not bad, bad


if __name__ == '__main__':
    out = sys.argv[1]; ins = '--install' in sys.argv; pick = [a for a in sys.argv[2:] if a != '--install']
    docs = load(); check(docs)
    if pick: docs = [d for d in docs if any(p in d[1] for p in pick)]
    os.makedirs(out, exist_ok=True)
    subprocess.run(['swiftc', '-O', '-o', f'{out}/wkpdf', f'{ROOT}/tools/pdfgen/util/wkpdf.swift'], check=True)
    def one(d):
        h, p = f'{out}/{d[1]}.html', f'{out}/{d[1]}.pdf'
        open(h, 'w', encoding='utf8').write(render(d[2], d[3]))
        subprocess.run([f'{out}/wkpdf', h, p, 'portrait', '12', '14'], check=True, capture_output=True)
        if ins:
            base = f'{ROOT}/docs/pdf/질문'; folder = next(x for x in os.listdir(base) if nfc(x) == d[0])
            old = next((x for x in os.listdir(f'{base}/{folder}') if nfc(x) == d[1] + '.pdf'), d[1] + '.pdf')
            open(f'{base}/{folder}/{old}', 'wb').write(open(p, 'rb').read())
        return d[1]
    with ThreadPoolExecutor(4) as ex: done = list(ex.map(one, docs))
    print(len(done), '개')
