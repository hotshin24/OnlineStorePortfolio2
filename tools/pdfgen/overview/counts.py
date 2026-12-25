# 6개 도메인·4개 묶음(2026-12-06 도메인 통합 DG-1~DG-8) 테이블 수·컬럼 수 요약표 HTML (2026-11-30 사용자 지시, 프로모션은 2026-12-06 PM-1~PM-41 뒤, 클레임은 2026-12-06 CL-1~CL-42 뒤, WMS 창고·로케이션 마스터는 2026-12-05 WC-1~WC-12 뒤, 공통코드는 2026-12-05 CM-1~CM-30 뒤, 관리자는 2026-12-05 AD-1~AD-21 뒤, 배치는 2026-12-05 BT-1~BT-24 뒤, 시스템은 2026-12-05 SY-1~SY-28 뒤 추가).
# 숫자는 손으로 적지 않고 각 도메인 단일 출처(data.py)와 차수 목록에서 센다.
# 사용: python3 tools/pdfgen/overview/counts.py <출력.html> → swift tools/pdfgen/util/wkpdf.swift <출력.html> <pdf> portrait 0 0 (2026-12-21 종합 점검 디자인, 쪽은 이 파일이 나눔)
import sys, os, html, importlib.util, datetime
HERE = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))

def load(d, f='data.py'):
    p = os.path.join(HERE, d)
    sys.path.insert(0, p)
    spec = importlib.util.spec_from_file_location(f'{d}_{f[:-3]}', os.path.join(p, f))
    m = importlib.util.module_from_spec(spec); spec.loader.exec_module(m)
    sys.path.pop(0)
    return m

def nbiz(t):
    c = t['cols']
    return sum(len(x[1]) for x in c) if c and isinstance(c[0], tuple) and isinstance(c[0][1], list) else len(c)
def nsys(t):  # 공통 컬럼: 개인정보 보유 4, 시스템 6, 논리 삭제 3 (규칙 1, 8-A)
    return 6 + (4 if t['pii'] else 0) + (3 if t['ldel'] else 0)

DOM = [  # (도메인·묶음, 접두어, 폴더 목록(묶음은 부 순서), 이름 상태). 2026-12-06 도메인 통합(DG-1~DG-8) 뒤 사용자 지시로 10줄(6개 도메인 + 묶음 4개)
    ('회원', 'MBR', ['cols'], '물리명 확정'),
    ('상품', 'PRD', ['prd'], '후보'),
    ('주문', 'ORD', ['ord'], '후보'),
    ('결제', 'PAY', ['pay'], '후보'),
    ('재고', 'INV', ['inv'], '7개 T-10 A에서 고름, 11개 후보 (창고·로케이션 마스터 2개는 공급·정산 묶음, IC-381 A)'),
    ('배송', 'DLV', ['dlv'], '후보'),
    ('운영 기반', 'SYS', ['common', 'adm', 'sys', 'bat', 'ntf', 'stat', 'aidb'], '후보 (AI 5개는 확정) · 공통코드 3, 관리자 8, 시스템 13, 배치 2, 알림 2, 통계 2, AI 5'),
    ('마케팅·전시', 'PRM', ['prm', 'dsp', 'rvw'], '후보 · 프로모션 7·전시 16·리뷰 4'),
    ('고객 지원', 'CLM', ['clm', 'cs'], '후보 · 클레임 4·고객센터 7'),
    ('공급·정산', 'SCM', ['wms', 'stl', 'sou'], '후보 · 창고 23(창고·로케이션 2, 사은품·운영자재 품목 2, 본 설계 19)·정산 19·생산·소싱 28'),
]
sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'util')); import phase_plan as _PP  # 차수 계획표 (차수-1 B, 5단계 2026-12-15)
PHS = ('1차',) + _PP.LATER; COL = {**_PP.COLOR, '1차': '#0b5'}
rows = []; seen = {}; dup = []
for ko, pre, ds, st in DOM:
    ts = []
    for d in ds:
        m = load(d)
        ph = load('cols', 'order.py').PHASE if d == 'cols' else getattr(m, 'PHASE', None)
        p1 = [k for k, v in ph.items() if str(v).startswith('1차')]
        names = {t['t'] for t in m.T}
        tg = getattr(load('cols', 'order.py') if d == 'cols' else m, 'TABLE_GROUPS', None)  # 정의서 순서 (규칙 8)
        order = [x for g, ns in tg for x in ns] if tg else [t['t'] for t in m.T]
        assert sorted(order) == sorted(names), d
        T = sorted(m.T, key=lambda t: order.index(t['t']))
        assert set(p1) <= names, (d, set(p1) - names)
        for t in T:
            b, s = nbiz(t), nsys(t)
            ts.append((t['t'], t['ko'], b, s, '1차' if t['t'] in p1 else _PP.PLAN[t['t']]))
            if t['t'] in seen: dup.append((t['t'], seen[t['t']], ko, b + s, ts[-1][4]))
            else: seen[t['t']] = ko
    rows.append((ko, pre, st, ts))
assert len(rows[0][3]) == 26  # 회원 정의서 테이블 수 (C-168 C로 25 → 27, C-188 B +1, C-193 B −1, C-198 A −1, C-205 A −1, C-249 A +1)

def tot(ts, only=None):
    x = [t for t in ts if only is None or t[4] == only]
    return len(x), sum(t[2] for t in x), sum(t[3] for t in x)

def n(v): return f'{v:,}'
COLP = {**_PP.COLOR}
TODAY = datetime.date.today()
CSS = """@page{size:A4;margin:0}*{box-sizing:border-box}
body{margin:0;font-family:"Noto Sans KR",sans-serif;color:#1d2433;font-size:9.4pt;line-height:1.5}
.pg{width:210mm;height:297mm;position:relative;padding:14mm 16mm 18mm;page-break-after:always;overflow:hidden}.pg:last-child{page-break-after:auto}
.bar{position:absolute;top:0;left:0;right:0;height:2mm;background:#2f5aa8}
.hd{display:flex;justify-content:space-between;font-size:8.6pt;color:#2f5aa8;font-weight:700}.hd span:last-child{color:#666;font-weight:400}
.eb{margin-top:9mm;color:#2f5aa8;font-weight:700;font-size:9.6pt}
h1{margin:1mm 0 2mm;font-size:25pt;font-weight:800;color:#141b2d;line-height:1.2}
.sub{color:#5a6478;font-size:9.8pt;margin-bottom:6mm}
.kpis{display:grid;grid-template-columns:1fr 1fr 1fr;gap:3mm;margin-bottom:5mm}
.k{background:#eef2f8;padding:3.2mm 4mm}.k b{display:block;font-size:17pt;font-weight:800;color:#141b2d;line-height:1.25}.k span{font-size:8.4pt;color:#5a6478}
h3{font-size:11.5pt;font-weight:800;margin:4mm 0 1.8mm;color:#141b2d}
table{width:100%;border-collapse:collapse;margin:0 0 2mm;table-layout:fixed}
th{background:#1c2540;color:#fff;font-weight:700;text-align:left;padding:1.6mm 1.8mm;font-size:8.2pt}
td{padding:1.2mm 1.8mm;border-bottom:1px solid #e3e8f0;font-size:8.4pt;vertical-align:top}
tr:nth-child(even) td{background:#f4f7fb} tr.tot td{background:#dfe6f2 !important;font-weight:700}
.r{text-align:right}.p1{color:#1a7f37;font-weight:700}
ul{margin:1mm 0 0;padding:0;list-style:none}li{position:relative;padding-left:4mm;margin:1mm 0;font-size:8.8pt}
li:before{content:"-";position:absolute;left:0;color:#2f5aa8;font-weight:700}
code{font-family:Monaco,monospace;font-size:7.6pt}
.two{display:grid;grid-template-columns:1fr 1fr;gap:5mm}
.lst td{padding:.8mm 1.6mm;font-size:7.4pt;line-height:1.35}.lst th{padding:1.2mm 1.6mm;font-size:7.8pt}.lst code{font-size:7pt}.lst .ko{color:#5a6478;font-size:7pt}
.cap td{background:#dfe6f2 !important;font-weight:700;color:#141b2d}
.legend span{margin-right:3mm;font-weight:700}
.ft{position:absolute;bottom:9mm;left:16mm;right:16mm;border-top:1px solid #dde2ea;padding-top:2.5mm;display:flex;justify-content:space-between;font-size:8pt;color:#5a6478}.ft b{color:#2f5aa8}"""
pages = []
def page(eb, title, sub, body): pages.append((eb, title, sub, body))
G = [0] * 10; trs = ''
for ko, pre, st, ts in rows:
    a, b, s = tot(ts); a1, b1, s1 = tot(ts, '1차'); pn = [tot(ts, p)[0] for p in _PP.LATER]
    v = [a, a1, *pn, b + s, b, s, b1 + s1, b1]; G = [x + y for x, y in zip(G, v)]
    trs += f'<tr><td>{ko}</td><td><code>{pre}</code></td>' + ''.join(f'<td class="r{" p1" if i in (1, 8, 9) else ""}">{n(x)}</td>' for i, x in enumerate(v)) + '</tr>'
trs += '<tr class="tot"><td>합계</td><td></td>' + ''.join(f'<td class="r">{n(x)}</td>' for x in G) + '</tr>'
dn = sum(x[3] for x in dup)
head_t = ('<table><colgroup><col style="width:13%"><col style="width:7%">' + '<col style="width:7%">' * 5 + '<col style="width:9%"><col style="width:8.5%"><col style="width:7.5%"><col style="width:9%"><col style="width:8.5%"></colgroup>'
          '<tr><th>도메인·묶음</th><th>접두어</th><th class="r">테이블</th><th class="r">1차</th><th class="r">2차</th><th class="r">3차</th><th class="r">4차</th>'
          '<th class="r">컬럼</th><th class="r">업무</th><th class="r">공통</th><th class="r">1차 컬럼</th><th class="r">1차 업무</th></tr>')
kp = [(f'{n(G[0] - len(dup))}개', f'전체 테이블 (중복 {len(dup)}개 뺌)'), (f'{n(G[5] - dn)}개', '전체 컬럼 (중복 뺌)'), (f'{n(G[1])}개', '1차 테이블'),
      (f'{n(G[8])}개', '1차 테이블의 컬럼'), (f'{len(rows)}개', '도메인 6 · 묶음 4'), (' · '.join(n(G[2 + i]) for i in range(3)), '2차 · 3차 · 4차 테이블 (문서 기준)')]
kpi = '<div class="kpis">' + ''.join(f'<div class="k"><b>{v}</b><span>{l}</span></div>' for v, l in kp) + '</div>'
dup_txt = ', '.join(f'<code>{x[0]}</code>({x[3]}컬럼)은 {x[1]}·{x[2]} 정의서에 모두 있어 한 번만 셈' for x in dup)
page('TABLES · COLUMNS', '테이블·컬럼 수', 'MySQL 8.4 LTS · 각 도메인 단일 출처(data.py)와 차수 계획표에서 센 값',
     kpi + '<h3>도메인·묶음별 수</h3>' + head_t + trs + '</table>' +
     '<ul><li>합계는 문서 기준이다. ' + dup_txt + '.</li>'
     '<li><b>업무</b> = 도메인이 정한 컬럼, <b>공통</b> = 공통 컬럼(시스템 6은 모든 테이블, 개인정보 보유 4는 행 단위로 파기하는 테이블, 논리 삭제 3은 논리 삭제 테이블).</li>'
     '<li><b>1차 컬럼</b>은 1차 테이블에 든 컬럼 전부다. 2차부터 쓰는 컬럼도 1차에 만들므로 함께 센다(회원 C-121 A, 재고 IC-121 A).</li>'
     '<li>1차는 코드로 처음 구현할 범위(1차 범위 2026-11-28, 1차-9 B), 2~4차는 차수 계획표(차수-1~차수-16, 차수-20): 2차 쇼핑몰 완성, 3차 마케팅·고객 응대, 4차 공급망·정산.</li>'
     '<li>확정 여부는 이 표에 넣지 않았다. 확정 상태는 각 도메인 정의서의 확정 칸에 있다.</li></ul>')
page('TABLES · COLUMNS', '테이블 이름 상태', '도메인·묶음별 테이블 이름 확정 여부와 구성',
     '<table><colgroup><col style="width:18%"><col style="width:10%"><col style="width:72%"></colgroup><tr><th>도메인·묶음</th><th>접두어</th><th>테이블 이름</th></tr>'
     + ''.join(f'<tr><td>{ko}</td><td><code>{pre}</code></td><td>{html.escape(st)}</td></tr>' for ko, pre, st, ts in rows) + '</table>'
     + '<h3>차수별 색</h3><p class="legend">' + ''.join(f'<span style="color:{COLP[p]}">{p}</span>' for p in COLP) + ' 다음 쪽부터 테이블 목록의 이름과 차수 칸 글자색이다.</p>')
# 테이블 목록: 한 쪽에 표 하나(전체 폭). 한글 이름 길이로 줄 수를 어림해 쪽을 나눈다(쪽 높이 고정이라 넘치면 바닥 줄과 겹침).
BUDGET = 212.0  # mm, 표 머리 아래 쓸 수 있는 높이 (여유 포함)
def row_mm(it):
    if it[0] == 'cap': return 6.0
    tk = it[1][1]; nl = max(1, -(-len(tk) // 27))
    return 1.6 + 3.7 * nl
items = []
for ko, pre, st, ts in rows:
    a, b, s = tot(ts)
    items.append(('cap', f'{ko} ({pre}) · {a}개 · 컬럼 {n(b + s)}', ko))
    items += [('row', t, ko) for t in ts]
pgs = []; cur = []; used = 0.0
for it in items:
    need = row_mm(it)
    if cur and (used + need > BUDGET or (it[0] == 'cap' and used + 6.0 + row_mm(('row', ('', '')), ) * 2 > BUDGET)):
        pgs.append(cur); cur = []; used = 0.0
    if not cur and it[0] == 'row': cur.append(('cap', f'{it[2]} (이어서)', it[2])); used = 6.0
    cur.append(it); used += need
if cur: pgs.append(cur)
def listtable(c):
    h = ('<table class="lst"><colgroup><col style="width:37%"><col style="width:41%"><col style="width:5.5%"><col style="width:5.5%"><col style="width:5%"><col style="width:6%"></colgroup>'
         '<tr><th>테이블</th><th>한글 이름</th><th class="r">업무</th><th class="r">공통</th><th class="r">계</th><th>차수</th></tr>')
    for kind, v, _ in c:
        if kind == 'cap': h += f'<tr class="cap"><td colspan="6">{v}</td></tr>'
        else:
            tn, tk, tb, tsys, p = v
            h += (f'<tr><td style="color:{COLP[p]}"><code>{tn}</code></td><td>{html.escape(tk)}</td><td class="r">{tb}</td><td class="r">{tsys}</td>'
                  f'<td class="r">{tb + tsys}</td><td style="color:{COLP[p]}">{p}</td></tr>')
    return h + '</table>'
for k, c in enumerate(pgs, 1):
    page('TABLES · COLUMNS', f'테이블 목록 ({k}/{len(pgs)})', '정의서 순서 · 계 = 업무 + 공통 · 테이블 이름과 차수 글자색은 차수(초록 1차, 파랑 2차, 갈색 3차, 보라 4차)', listtable(c))
N = len(pages); out = []
for i, (eb, t, sub, body) in enumerate(pages, 1):
    out.append(f'<div class="pg"><div class="bar"></div><div class="hd"><span>ONLINESTOREPORTFOLIO2 / COMPREHENSIVE CHECK</span><span>{TODAY:%Y.%m.%d}</span></div>'
               f'<div class="eb">{eb}</div><h1>{t}</h1><div class="sub">{sub}</div>{body}'
               f'<div class="ft"><span>테이블·컬럼 수 | {TODAY.isoformat()} 기준</span><b>{i:02d} / {N:02d}</b></div></div>')
open(sys.argv[1], 'w', encoding='utf-8').write(f'<!doctype html><html lang="ko"><head><meta charset="utf-8"><title>테이블·컬럼 수</title><style>{CSS}</style></head><body>' + ''.join(out) + '</body></html>')
print('합계', G, '중복', dup, '쪽', N)
