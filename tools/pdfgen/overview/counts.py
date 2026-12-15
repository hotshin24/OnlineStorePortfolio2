# 6개 도메인·4개 묶음(2026-12-06 도메인 통합 DG-1~DG-8) 테이블 수·컬럼 수 요약표 HTML (2026-11-30 사용자 지시, 프로모션은 2026-12-06 PM-1~PM-41 뒤, 클레임은 2026-12-06 CL-1~CL-42 뒤, WMS 창고·로케이션 마스터는 2026-12-05 WC-1~WC-12 뒤, 공통코드는 2026-12-05 CM-1~CM-30 뒤, 관리자는 2026-12-05 AD-1~AD-21 뒤, 배치는 2026-12-05 BT-1~BT-24 뒤, 시스템은 2026-12-05 SY-1~SY-28 뒤 추가).
# 숫자는 손으로 적지 않고 각 도메인 단일 출처(data.py)와 차수 목록에서 센다.
# 사용: python3 tools/pdfgen/overview/counts.py <출력.html>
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
    ('운영 기반', 'SYS', ['common', 'adm', 'sys', 'bat', 'ntf', 'stat'], '후보 · 공통코드 3, 관리자 8, 시스템 13, 배치 2, 알림 2, 통계 2'),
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
CSS = '''@page { size: A4 landscape; margin: 11mm; }
h1, h2, h3, h4 { font-weight:400 !important; } /* AppleGothic에 굵은 글꼴이 없어 Chrome 흉내 굵기로 그린 큰 제목은 PDF 검색이 끊김 (2026-12-01) */
body { font-family: "AppleGothic", "Apple SD Gothic Neo", sans-serif; font-size: 9pt; color: #222; margin: 0; }
h1 { font-size: 16pt; color: #1f4e79; margin: 0 0 2px; } h2 { font-size: 12pt; color: #1f4e79; margin: 14px 0 5px; border-bottom: 2px solid #1f4e79; padding-bottom: 2px; }
.meta { color: #666; font-size: 8pt; margin-bottom: 10px; }
table { border-collapse: collapse; width: 100%; } th, td { border: 1px solid #c9ced6; padding: 3px 6px; vertical-align: middle; }
th { background: #edf0f4; font-size: 8.5pt; } th.r { white-space: nowrap; } td.r, th.r { text-align: right; } td.c { text-align: center; }
.big td { font-size: 10pt; } .big td.r { font-weight: 600; } tr.sum td { background: #f6f7f9; font-weight: 700; } tr.sum2 td { background: #fbfbfc; color: #555; }
td.p1 { color: #0b5; } .muted { color: #777; font-size: 8pt; } code { font-family: Monaco, monospace; font-size: 7.6pt; }
.note { font-size: 8pt; color: #444; margin-top: 6px; line-height: 1.5; }
.grid { display: flex; gap: 12px; align-items: flex-start; } .grid table { flex: 1; font-size: 6.7pt; table-layout: fixed; } .grid th, .grid td { padding: 0 3px; line-height: 1; } .grid .muted { font-size: 6.3pt; } .grid code { font-size: 6.4pt; }
.grid caption { text-align: left; font-weight: 700; color: #1f4e79; font-size: 9pt; padding: 2px 0; }
.pg { break-before: page; }'''

body = ['<h1>10개 도메인 테이블 수·컬럼 수</h1>',
        f'<div class="meta">자체 브랜드 패션 온라인몰 DB 설계 · MySQL 8.4 LTS (2026-12-03 Oracle 21c XE에서 전환, MY-1~MY-14) · {datetime.date.today().isoformat()} · 각 도메인 단일 출처(<code>data.py</code>)에서 센 값 · '
        '회원·상품·주문·결제·재고·배송 6개 도메인과 묶음 4개(운영 기반 <code>SYS</code>, 마케팅·전시 <code>PRM</code>, 고객 지원 <code>CLM</code>, 공급·정산 <code>SCM</code>, 도메인 통합 DG-1~DG-8, 2026-12-06)를 한 줄씩 · 컬럼 수는 공통 컬럼 포함 (개인정보 보유 4, 시스템 6, 논리 삭제 3) · 1차 = 코드로 처음 구현할 범위 (1차 범위 2026-11-28, 1차-9 B 2026-11-30), 2~4차는 차수 계획표 (차수-1~차수-16)</div>']
h = ('<tr><th rowspan="2">도메인·묶음</th><th rowspan="2">접두어</th><th colspan="5">테이블 수</th><th colspan="3">컬럼 수 (전체)</th>'
     '<th colspan="2">1차 테이블의 컬럼 수</th><th rowspan="2">테이블 이름</th></tr>'
     '<tr><th class="r">전체</th><th class="r">1차</th><th class="r">2차</th><th class="r">3차</th><th class="r">4차</th><th class="r">합계</th><th class="r">업무</th><th class="r">공통</th>'
     '<th class="r">합계</th><th class="r">업무</th></tr>')
t1 = '<table class="big">' + h
G = [0] * 10
for ko, pre, st, ts in rows:
    a, b, s = tot(ts); a1, b1, s1 = tot(ts, '1차'); pn = [tot(ts, p)[0] for p in _PP.LATER]
    v = [a, a1, *pn, b + s, b, s, b1 + s1, b1]
    G = [x + y for x, y in zip(G, v)]
    t1 += (f'<tr><td>{ko}</td><td><code>{pre}</code></td>' + ''.join(f'<td class="r{" p1" if i in (1, 8, 9) else ""}">{n(x)}</td>' for i, x in enumerate(v))
           + f'<td class="muted">{st}</td></tr>')
t1 += '<tr class="sum"><td colspan="2">합계 (문서 기준)</td>' + ''.join(f'<td class="r">{n(x)}</td>' for x in G) + '<td></td></tr>'
if dup:
    dn = sum(x[3] for x in dup); dp = [sum(1 for x in dup if x[4] == p) for p in _PP.LATER]
    t1 += (f'<tr class="sum2"><td colspan="2">중복 뺀 실제 테이블</td><td class="r">{n(G[0] - len(dup))}</td><td class="r">{n(G[1])}</td>'
           + ''.join(f'<td class="r">{n(G[2 + i] - d)}</td>' for i, d in enumerate(dp)) + f'<td class="r">{n(G[5] - dn)}</td><td colspan="5" class="muted">'
           + ', '.join(f'<code>{x[0]}</code>({x[3]}컬럼)은 {x[1]}·{x[2]} 정의서에 모두 있어 한 번만 셈' for x in dup) + '</td></tr>')
t1 += '</table>'
body.append(t1)
body.append('<div class="note">'
            '· <b>업무</b> = 도메인이 정한 컬럼, <b>공통</b> = 규칙 1의 공통 컬럼(시스템 6은 모든 테이블, 개인정보 보유 4는 행 단위로 파기하는 테이블, 논리 삭제 3은 논리 삭제 테이블).<br>'
            '· <b>1차 테이블의 컬럼 수</b>는 1차 테이블에 든 컬럼 전부다. 그중 "1차 생성 (2차 사용)"처럼 2차에 쓰는 컬럼도 1차에 만들므로 함께 센다(회원 C-121 A, 재고 IC-121 A).<br>'
            '· 1차 테이블은 각 도메인 정의서 차수 칸과 같은 목록(<code>PHASE</code>)이다.<br>'
            '· 확정 여부는 이 표에 넣지 않았다. 확정 상태는 각 도메인 정의서의 확정 칸과 CLAUDE.md 진행 상황에 있다. 차수는 차수 계획표(차수-1~차수-16)를 따른다: 2차 쇼핑몰 완성, 3차 마케팅·고객 응대, 4차 공급망·정산. 컬럼은 테이블 차수에 만들고 늦게 쓰는 컬럼은 정의서 설명에 적는다(차수-8 A).</div>')
# 테이블별
_parts = [rows[i:i + 3] for i in range(0, len(rows), 3)]  # 한 쪽에 3개씩 (2026-12-06, 한 줄에 10개를 늘어놓으면 칸이 좁아 글자가 세로로 쌓임)
for k, part in enumerate(_parts, 1):
  body.append(f'<div class="pg"></div><h1>도메인·묶음별 테이블 목록 ({k}/{len(_parts)})</h1><div class="meta">정의서 순서 · 초록 1차, 파랑 2차, 갈색 3차, 보라 4차 · 계 = 업무 + 공통</div><div class="grid">')
  for ko, pre, st, ts in part:
      a, b, s = tot(ts)
      x = f'<table><caption>{ko} ({pre}) · {a}개 · 컬럼 {n(b + s)}</caption><colgroup><col><col style="width:30px"><col style="width:30px"><col style="width:30px"><col style="width:30px"></colgroup><tr><th>테이블</th><th class="r">업무</th><th class="r">공통</th><th class="r">계</th><th>차수</th></tr>'
      for tn, tk, tb, tsys, p in ts:
          x += (f'<tr><td style="color:{COL[p]}"><code>{tn}</code><br><span class="muted">{html.escape(tk)}</span></td><td class="r">{tb}</td><td class="r">{tsys}</td><td class="r">{tb + tsys}</td>'
                f'<td class="c" style="color:{COL[p]}">{p}</td></tr>')
      body.append(x + '</table>')
  body.append('</div>')
open(sys.argv[1], 'w', encoding='utf-8').write(f'<!doctype html><html lang="ko"><head><meta charset="utf-8"><title>테이블·컬럼 수</title><style>{CSS}</style></head><body>' + ''.join(body) + '</body></html>')
print('합계', G, '중복', dup)
