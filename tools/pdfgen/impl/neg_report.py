# DB 제약 위반 사례 정리 문서 (2026-12-19 사용자 지시 "db 제약 위반 사례 245개가 뭔지 pdf로 만들어서 구현 폴더에 저장해")
# 사례 목록·개수는 ddl/neg/neg_*.sql, 테이블 한글 이름은 db/migration/V1~V12의 테이블 COMMENT에서 읽는다. 쉬운 예시(EXAMPLES)와 실행 결과(RESULT)는 손으로 적는다.
# 사용: python3 tools/pdfgen/impl/neg_report.py <출력.html>
#       swift tools/pdfgen/util/wkpdf.swift <출력.html 절대 경로> <출력.pdf 절대 경로> landscape 12 12 → docs/pdf/구현/DB제약_위반사례.pdf에 복사
import html, glob, os, re, sys
from collections import Counter

H = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.normpath(os.path.join(H, '..', '..', '..'))
e = html.escape
RESULT = '2026-12-19 실행: 245개 모두 기대한 제약에서 거부 (커밋 520a9c8a)'
DOMS = [('MBR', '회원'), ('PRD', '상품'), ('INV', '재고'), ('ORD', '주문'), ('PAY', '결제'), ('DLV', '배송'), ('CMM', '공통코드'),
        ('ADM', '관리자'), ('BAT', '배치'), ('SYS', '시스템·알림·통계'), ('WMS', '창고·로케이션')]
KIND = {'CK': ('값 검사', 'CHECK', '한 행 안의 값이 규칙에 맞는지 (범위, 형식, 칸끼리의 관계)'),
        'UK': ('중복 금지', 'UNIQUE', '같은 값이나 같은 상태의 행이 두 개 생기지 않는지'),
        'FK': ('참조 확인', 'FOREIGN KEY', '가리키는 행이 실제로 있고, 짝이 맞는지'),
        'PRIMARY': ('중복 금지', 'PRIMARY KEY', '같은 번호의 행이 두 개 생기지 않는지')}
# (도메인, 사례 번호, 쉬운 설명). 번호의 설명이 바뀌면 글자 대조에서 멈춘다
EXAMPLES = [
    ('PAY', 1, '승인 금액', '고객이 낸 돈과 할인을 더한 값이 결제 요청 금액과 다른 승인 기록은 저장되지 않습니다.'),
    ('PAY', 4, '같은 주문', '프로그램에 실수가 있어도 한 주문이 두 번 결제 완료로 남지 않습니다.'),
    ('PRD', 2, '판매가', '할인가를 정가보다 비싸게 넣는 실수를 막습니다.'),
    ('PRD', 10, '자기 결재', '가격 변경을 요청한 사람이 스스로 승인할 수 없습니다.'),
    ('PRD', 1, '현재가', '니트의 지금 가격이 코트의 가격 기록을 가리키는 식으로 엉키지 않습니다.'),
    ('ADM', 4, '퇴사자', '퇴사한 관리자의 로그인 ID를 다른 사람이 다시 쓸 수 없습니다.'),
]

# 설명이 말하는 규칙과 실제로 막은 규칙이 다른 사례 (사례 SQL을 고치면 지운다)
NOTE = {('INV', 16): '실제로 막은 것은 "입고 수량이 있으면 도착 일시가 있어야 한다"는 규칙입니다. "입고 ≤ 예정" 규칙 자체는 이 사례로 확인되지 않습니다.'}


def tables():
    out = {}
    for f in glob.glob(os.path.join(ROOT, 'db/migration/V*.sql')):
        for m in re.finditer(r"CREATE TABLE (\w+) \(.*?\n\) ENGINE[^;]*?COMMENT='([^|']*)", open(f, encoding='utf-8').read(), re.S):
            out[m[1]] = m[2].strip()
    return out


def cases(pre):
    out = []
    for ln in open(os.path.join(ROOT, f'tools/pdfgen/ddl/neg/neg_{pre}.sql'), encoding='utf-8'):
        m = re.match(r'-- (\d+) (.*) \[(.+)\]\s*$', ln)
        if m: out.append([int(m[1]), m[2], m[3], ''])
        elif not ln.startswith('--') and ln.strip() and out: out[-1][3] += ln
        else: assert not re.match(r'-- \d+ ', ln), ln
    return out


def target(name, sql, tb):
    """제약 이름에서 테이블을 찾고(가장 긴 이름), 줄인 이름이면 SQL의 대상 테이블"""
    c = [t for t in tb if re.match(r'(CK|UK|FK|PK)_' + t + r'(_|$)', name)]
    if c: return max(c, key=len)
    m = re.search(r'(?:UPDATE|INSERT INTO|DELETE FROM)\s+(\w+)', sql)
    assert m and m[1] in tb, (name, sql[:80])
    return m[1]


def note(p, no):
    return f'<div class="m">참고: {e(NOTE[p, no])}</div>' if (p, no) in NOTE else ''


def br(s):
    return e(s).replace('_', '_<wbr>')


def main(out):
    tb = tables(); all_ = {p: cases(p) for p, _ in DOMS}
    assert {os.path.basename(f)[4:-4] for f in glob.glob(os.path.join(ROOT, 'tools/pdfgen/ddl/neg/neg_*.sql'))} == set(all_), '도메인 목록이 파일과 다름'
    rows = [(p, *c) for p in all_ for c in all_[p]]
    n = len(rows)
    kinds = Counter(KIND.get(r[3].split('_')[0], (None,))[0] for r in rows)
    assert None not in kinds, [r[3] for r in rows if r[3].split('_')[0] not in KIND]
    assert RESULT.split(': ')[1].startswith(f'{n}개'), f'사례 {n}개: verify.py를 다시 돌리고 RESULT를 고칠 것'
    ntab = len({target(r[3], r[4], tb) for r in rows})
    ncon = len({(target(r[3], r[4], tb), r[3]) for r in rows})
    ex = ''
    for p, no, word, txt in EXAMPLES:
        c = next(c for c in all_[p] if c[0] == no); assert word in c[1], (p, no, c[1])
        ex += f'<tr><td>{e(dict(DOMS)[p])} {no}</td><td>{e(c[1])}</td><td>{e(txt)}</td><td>{KIND[c[2].split("_")[0]][0]}</td></tr>'
    summ = ''.join(f'<tr><td>{e(k)}</td>' + ''.join(f'<td class="n">{v or "-"}</td>' for v in [sum(KIND[c[2].split("_")[0]][0] == x for c in all_[p]) for x in kinds] + [len(all_[p])]) + '</tr>' for p, k in DOMS)
    summ += '<tr class="t"><td>합계</td>' + ''.join(f'<td class="n">{kinds[x]}</td>' for x in kinds) + f'<td class="n">{n}</td></tr>'
    kt = ''
    for x in kinds:
        ks = [v for v in KIND.values() if v[0] == x]
        used = [v for k, v in KIND.items() if v[0] == x and any(r[3].startswith(k + '_') or r[3] == k for r in rows)]
        kt += f'<tr><td>{x}</td><td>{" · ".join(v[1] for v in used)}</td><td>{e(ks[0][2])}</td><td class="n">{kinds[x]}</td></tr>'
    secs = ''
    for i, (p, k) in enumerate(DOMS, 1):
        body = ''
        for no, d, con, sql in all_[p]:
            t = target(con, sql, tb)
            body += f'<tr><td class="n">{no}</td><td>{e(d)}{note(p, no)}</td><td>{e(tb[t])}<br><code>{br(t)}</code></td><td>{KIND[con.split("_")[0]][0]}</td><td><code>{br(con)}</code></td></tr>'
        secs += (f'<div class="{"pg" if i > 1 else ""}"></div><h3>4-{i}. {e(k)} ({len(all_[p])}개)</h3><table><colgroup><col style="width:5%"><col style="width:31%"><col style="width:24%"><col style="width:8%"><col style="width:32%"></colgroup>'
                 f'<thead><tr><th>번호</th><th>일부러 넣은 잘못된 데이터</th><th>대상 테이블</th><th>종류</th><th>막은 제약</th></tr></thead><tbody>{body}</tbody></table>')
    css = '''body{font-family:AppleGothic,sans-serif;font-size:9pt;line-height:1.55;margin:0;color:#222}h1,h2,h3{font-weight:normal}h1{font-size:18pt;margin:0 0 4px}
h2{font-size:13pt;margin:20px 0 6px;border-bottom:1.5px solid #333;padding-bottom:3px}h3{font-size:11pt;margin:16px 0 5px}.m{color:#666;font-size:8.2pt}.b{background:#f3f6fb;border-left:4px solid #3b6fb5;padding:8px 12px;margin:10px 0}
table{border-collapse:collapse;width:99.6%;table-layout:fixed;margin:5px 0}th,td{border:1px solid #c8c8c8;padding:3px 6px;vertical-align:top;overflow-wrap:anywhere}th{background:#eef0f3;text-align:left}
tr,.sec{break-inside:avoid}.pg{break-before:page}thead{display:table-header-group}.n{text-align:right}.t td{background:#f7f7f7}code{font-family:Monaco,monospace;font-size:7.4pt}'''
    page = f'''<!doctype html><html lang="ko"><head><meta charset="utf-8"><title>DB 제약 위반 사례 {n}개</title><style>{css}</style></head><body>
<h1>DB 제약 위반 사례 {n}개</h1>
<div class="m">기준일 2026-12-19 · MySQL 8.4 · 1차 테이블 · 사례 원본 tools/pdfgen/ddl/neg/ · 실행 tools/pdfgen/ddl/verify.py · 생성기 tools/pdfgen/impl/neg_report.py</div>
<div class="b"><b>한 줄 요약:</b> 들어가면 안 되는 데이터 {n}개를 일부러 DB에 넣어 보고, DB가 모두 막는지 확인하는 시험입니다. <b>실제로 생긴 오류가 아닙니다.</b><br>{e(RESULT)}</div>
<h2>1. 왜 하나</h2>
<div>잘못된 값은 먼저 프로그램이 거르지만, 프로그램에 실수가 있거나 사람이 SQL로 직접 고치면 잘못된 값이 들어올 수 있습니다. 그래서 테이블에도 규칙(제약)을 걸어 마지막에 DB가 막게 했습니다.
그런데 규칙을 잘못 적으면 조용히 아무것도 막지 못합니다. 이 시험은 규칙이 정말 막는지 하나씩 확인합니다.</div>
<table><colgroup><col style="width:14%"><col style="width:17%"><col style="width:57%"><col style="width:12%"></colgroup><thead><tr><th>제약 종류</th><th>DB 용어</th><th>막는 것</th><th>사례 수</th></tr></thead><tbody>{kt}</tbody></table>
<h2>2. 쉬운 예</h2>
<table><colgroup><col style="width:11%"><col style="width:34%"><col style="width:44%"><col style="width:11%"></colgroup><thead><tr><th>사례</th><th>일부러 넣은 잘못된 데이터</th><th>막아서 좋은 점</th><th>종류</th></tr></thead><tbody>{ex}</tbody></table>
<div class="sec"><h2>3. 시험 방법과 범위</h2>
<ol><li>빈 시험용 DB에 실제와 같은 테이블을 만들고 정상 시험 데이터를 넣습니다.</li><li>사례마다 잘못된 값을 넣거나 고치는 SQL을 실행합니다. 끝나면 되돌리므로 사례끼리 영향을 주지 않습니다.</li>
<li>거부만 되면 통과가 아닙니다. 사례에 적어 둔 <b>바로 그 제약</b>이 막아야 통과입니다. 다른 규칙에 먼저 걸리거나, 바뀐 행이 없거나, SQL이 틀리면 실패로 셉니다.</li></ol>
<div>사례 {n}개가 테이블 {ntab}개의 제약 {ncon}개를 확인합니다. DB의 모든 제약을 하나씩 다 시험하는 것은 아닙니다. 여러 테이블을 함께 봐야 하는 규칙은 DB 제약으로 막을 수 없어, 프로그램 검사와 매일 검증이 맡습니다.</div></div>
<table><thead><tr><th>분야</th>{''.join(f'<th>{x}</th>' for x in kinds)}<th>합계</th></tr></thead><tbody>{summ}</tbody></table>
<div class="pg"></div><h2>4. 사례 전체 목록</h2>
<div class="m">설명의 괄호 안 번호(예: PC-344 A)는 그 규칙을 정한 설계 결정 번호입니다. 함수 UK는 조건에 맞는 행끼리만 중복을 막는 제약입니다.</div>
{secs}</body></html>'''
    open(out, 'w', encoding='utf-8').write(page); print(n, dict(kinds), '테이블', ntab, '제약', ncon)


if __name__ == '__main__':
    main(sys.argv[1])
