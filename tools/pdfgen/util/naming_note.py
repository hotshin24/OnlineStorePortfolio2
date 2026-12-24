"""설계 패턴 문서의 이름을 2026-12-21 명명규칙 표준화에 맞춘다 (2026-12-24).
- 검토본(결정 당시 기록): 본문은 그대로 두고 첫 쪽에 안내, 끝에 "이름이 바뀐 것" 표를 붙인다. note()
- 축별 정리본·축 요약(지금 상태): axes/gen.py가 current()로 본문을 지금 이름으로 쓴다. 테이블마다 지금 이름이 달라
  하나로 바꿀 수 없는 컬럼과, 다른 테이블에서 지금도 쓰는 이름의 컬럼은 그대로 두고 끝의 표에 적는다. note(당시=False)
원천은 승인 목록 docs/db/naming/approved_changes.json이다. 2~4차 테이블의 자기 이름은 승인 목록에 없어 바뀌지 않는다.
사용: python3 naming_note.py [--current] <입력.html> <출력.html> <도메인> [도메인 ...]   (도메인은 승인 목록의 "소속 도메인")"""
import functools, glob, html, json, os, re, sys
ROOT = os.path.abspath(os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', '..', '..'))
WORD = r'(?<![A-Za-z0-9_]){}(?![A-Za-z0-9_])'

@functools.lru_cache(None)
def names():
    """(테이블 옛 → 지금, 컬럼 (옛, 지금) → [(도메인, 테이블)], 하나로 바꿀 수 있는 컬럼 옛 → 지금, 지금 설계에 없는 옛 컬럼)"""
    d = json.load(open(os.path.join(ROOT, 'docs/db/naming/approved_changes.json'), encoding='utf-8'))
    tb, co = {}, {}
    for r in d['approved'] + d['linked']:
        a, b, c, e = r['현재 테이블명'], r['확정 테이블명'], r['현재 컬럼명'], r['확정 컬럼명']
        if a and b and a != b: tb[a] = b
        if c and e and c != e: co.setdefault((c, e), set()).add((r['소속 도메인'], b or a))
    src = ''.join(open(f, encoding='utf-8').read() for f in glob.glob(os.path.join(ROOT, 'tools/pdfgen/*/data.py'))
                  + [os.path.join(ROOT, 'tools/pdfgen/cols/order.py'), os.path.join(ROOT, 'tools/pdfgen/wms/core.py')])
    used = set(re.findall(r"""['"]([A-Z][A-Z0-9_]+)['"]""", src))
    gone = {c for c, _ in co} - used
    one = {c: e for c, e in co if c in gone and len({y for x, y in co if x == c}) == 1}
    return tb, co, one, gone

def current(doc):
    tb, _, one, _ = names()
    m = {**one, **tb}
    return re.sub(WORD.format('(' + '|'.join(sorted(map(re.escape, m), key=len, reverse=True)) + ')'), lambda x: m[x.group(1)], doc)

def note(doc, doms, then=True):
    tb, co, _, gone = names()
    text = re.sub(r'</?wbr>', '', re.sub(r'<(style|script)\b.*?</\1>', '', doc, flags=re.S))
    words = set(re.findall(r'[A-Z][A-Z0-9_]*[A-Z0-9]', html.unescape(re.sub(r'<[^>]+>', ' ', text))))
    T = sorted((a, b) for a, b in tb.items() if a in words)
    C = sorted((c, e, sorted({t for d, t in ts if d in doms or c in gone})) for (c, e), ts in co.items() if c in words)
    C = [x for x in C if x[2]]
    if not T and not C: return doc
    t = lambda x: html.escape(x).replace('_', '_<wbr>')
    rows = ''.join(f'<tr><td>테이블</td><td><code>{t(a)}</code></td><td><code>{t(b)}</code></td><td></td></tr>' for a, b in T)
    rows += ''.join(f'<tr><td>컬럼</td><td><code>{t(a)}</code></td><td><code>{t(b)}</code></td><td>' + ', '.join(f'<code>{t(x)}</code>' for x in ts) + '</td></tr>' for a, b, ts in C)
    p = ('본문의 테이블·컬럼 이름은 결정할 때의 이름이다. 2026-12-21 1차 명명규칙 표준화로 바뀐 것 가운데 이 문서에 나오는 이름을 옛 이름과 지금 이름으로 적는다.' if then else
         '본문은 2026-12-21 1차 명명규칙 표준화 뒤의 이름으로 적었다. 아래 이름은 테이블마다 지금 이름이 다르거나 다른 테이블에서 지금도 쓰여 본문에 그대로 두었다.')
    sec = (f'<div style="break-before: page"><h2>이름이 바뀐 것</h2><p>{p} 표에 없는 테이블의 같은 이름 컬럼은 바뀌지 않았다.</p>'
           '<table style="table-layout: fixed; width: 100%; overflow-wrap: anywhere"><colgroup><col style="width:9%"><col style="width:27%"><col style="width:27%"><col style="width:37%"></colgroup>'
           f'<tr><th>구분</th><th>옛 이름</th><th>지금 이름</th><th>해당 테이블 (지금 이름)</th></tr>{rows}</table></div>')
    i = doc.rfind('</body>')
    doc = doc[:i] + sec + doc[i:] if i >= 0 else doc + sec
    if then:
        doc = re.sub(r'(</h1>)', r'\1<div class="box"><b>이름 안내.</b> 본문은 결정 당시 기록이라 옛 이름이 남아 있다. 2026-12-21에 바뀐 이름은 문서 끝의 "이름이 바뀐 것" 표에 있다.</div>', doc, count=1)
    return doc

if __name__ == '__main__':
    a = sys.argv[1:]; cur = a[0] == '--current'; a = a[cur:]
    open(a[1], 'w', encoding='utf-8').write(note(open(a[0], encoding='utf-8').read(), set(a[2:]), not cur))
