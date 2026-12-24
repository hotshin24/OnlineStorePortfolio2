"""설계 패턴 문서 끝에 "이름이 바뀐 것" 표를 붙인다 (2026-12-24).
본문의 이름은 결정 당시 기록이라 고치지 않고, 2026-12-21 명명규칙 표준화로 바뀐 이름을 옛 이름 → 지금 이름으로 보인다.
원천은 승인 목록 docs/db/naming/approved_changes.json이고, 본문에 실제로 나오는 옛 이름만 싣는다.
사용: python3 naming_note.py <입력.html> <출력.html> <도메인> [도메인 ...]   (도메인은 승인 목록의 "소속 도메인")"""
import html, json, os, re, sys
ROOT = os.path.abspath(os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', '..', '..'))

def note(doc, doms):
    d = json.load(open(os.path.join(ROOT, 'docs/db/naming/approved_changes.json'), encoding='utf-8'))
    text = html.unescape(re.sub(r'<[^>]+>', ' ', re.sub(r'</?wbr>', '', re.sub(r'<(style|script)\b.*?</\1>', '', doc, flags=re.S))))
    words = set(re.findall(r'[A-Z][A-Z0-9_]*[A-Z0-9]', text))
    tb, co = {}, {}
    for r in d['approved'] + d['linked']:
        a, b = r['현재 테이블명'], r['확정 테이블명']
        if a and a != b and a in words: tb[a] = b
        if r['소속 도메인'] not in doms: continue
        c, e = r['현재 컬럼명'], r['확정 컬럼명']
        if c and e and c != e and c in words: co.setdefault((c, e), set()).add(b or a)
    if not tb and not co: return doc
    t = lambda x: html.escape(x).replace('_', '_<wbr>')
    rows = ''.join(f'<tr><td>테이블</td><td><code>{t(a)}</code></td><td><code>{t(b)}</code></td><td></td></tr>' for a, b in sorted(tb.items()))
    rows += ''.join(f'<tr><td>컬럼</td><td><code>{t(a)}</code></td><td><code>{t(b)}</code></td><td>' + ', '.join(f'<code>{t(x)}</code>' for x in sorted(ts)) + '</td></tr>'
                    for (a, b), ts in sorted(co.items()))
    sec = ('<div style="break-before: page"><h2>이름이 바뀐 것</h2><p>본문의 테이블·컬럼 이름은 결정할 때의 이름이다. 2026-12-21 1차 명명규칙 표준화로 바뀐 것 가운데 '
           '이 문서에 나오는 이름을 옛 이름과 지금 이름으로 적는다. 표에 없는 테이블의 같은 이름 컬럼은 바뀌지 않았다.</p>'
           '<table style="table-layout: fixed; width: 100%; overflow-wrap: anywhere"><colgroup><col style="width:9%"><col style="width:27%"><col style="width:27%"><col style="width:37%"></colgroup>'
           f'<tr><th>구분</th><th>옛 이름</th><th>지금 이름</th><th>해당 테이블 (지금 이름)</th></tr>{rows}</table></div>')
    i = doc.rfind('</body>')
    return doc[:i] + sec + doc[i:] if i >= 0 else doc + sec

if __name__ == '__main__':
    open(sys.argv[2], 'w', encoding='utf-8').write(note(open(sys.argv[1], encoding='utf-8').read(), set(sys.argv[3:])))
