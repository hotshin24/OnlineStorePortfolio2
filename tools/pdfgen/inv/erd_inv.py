# 재고 도메인 관계 요약 ERD (컬럼 없이 테이블과 관계만, dlv/erd_dlv.py와 같은 구조). tools/pdfgen/erd/erd.py가 불러 mmd 파일과 draw.io 페이지를 만든다.
# 단일 출처: tools/pdfgen/inv/data.py (재고 테이블·FK). FK 예정 참조(WMS 마스터)는 REF, FK 없이 둔 참조(다른 도메인 ID 2-4 A, 예외의 확보 ID T-1 A, 정정의 원래 원장 ID T-6 B, 재고 스냅샷의 현재고 ID IC-404 A)는 그리지 않는다.
import os, re, html, importlib.util
from datetime import date

HERE = os.path.dirname(os.path.abspath(__file__))
TODAY = date.today().isoformat()

def _load(name, path):
    spec = importlib.util.spec_from_file_location(name, path)
    m = importlib.util.module_from_spec(spec); spec.loader.exec_module(m); return m

O = _load('inv_data_for_erd', os.path.join(HERE, 'data.py'))
GROUPS = O.TABLE_GROUPS
BY = {t['t']: t for t in O.T}
assert sorted(n for g, ns in GROUPS for n in ns) == sorted(BY)

def _fk(c):
    m = re.search(r'FK → `([A-Z_]+)`', c[6]); return m.group(1) if m else None
def _cols(t): return [c for g, x in t['cols'] for c in x]

# 관계: (자식, FK 컬럼, 부모, 필수 여부, 1:1 여부)
RELS = []
for t in O.T:
    for c in _cols(t):
        p = _fk(c)
        # 1:1은 PK가 이 FK 하나뿐일 때(공유 PK)만. 복합 PK의 한 컬럼은 1:N이다.
        pks = [x for x in _cols(t) if re.search(r'\bPK\d*\b', x[6])]
        if p: RELS.append((t['t'], c[0], p, c[4] == 'N', len(pks) == 1 and pks[0][0] == c[0]))
# FK 미정 참조 (다른 도메인 테이블이 정해지면 FK): (자식, 컬럼, 대상 후보)
# 창고·로케이션 마스터는 IC-381 A로 창고(공급·정산 묶음)에서 정의한다. 재고 컬럼의 FK(IC-352 B)는 그대로라 다른 도메인 상자로 FK 선을 그린다.
# 사은품·운영자재 현재고의 창고 FK와 사은품 현재고의 대표 로케이션 FK(IC-389 A)는 선이 겹쳐 drawio에 그리지 않는다 (NODRAW, mmd에는 있음).
NODRAW = {('INV_FREEBIE_STOCK', 'SCM_WAREHOUSE'), ('INV_SUPPLY_STOCK', 'SCM_WAREHOUSE'), ('INV_FREEBIE_STOCK', 'SCM_WAREHOUSE_LOCATION')}
REF = []  # 사은품·운영자재 품목은 2026-12-12 IC-525 A로 FK(`SCM_FREEBIE_ITEM`·`SCM_SUPPLY_ITEM`)가 되어 RELS로 그린다
for ch, col, p in REF:
    assert any(c[0] == col for c in _cols(BY[ch])), (ch, col)
EXT = sorted({r[2] for r in RELS if r[2] not in BY} | {r[2] for r in REF})
CONFIRMED_EXT = {'PRD_SKU'}
DOM = {'PRD': '상품 도메인', 'SCM': '공급·정산 묶음', 'SYS': '운영 기반 묶음', 'CLM': '고객 지원 묶음'}  # CLM: 보류 건 문의 FK (IC-523 A)
import os as _npo, sys as _nps; _nps.path.insert(0, _npo.path.join(_npo.path.dirname(_npo.path.abspath(__file__)), '..', 'util')); from phase_plan import name_note as _nn  # 이름 후보 표시
def ext_note(n): return DOM[n.split('_')[0]] + _nn(n)

def short_ko(n): return BY[n]['ko'].split(' (')[0]
def esc(s): return html.escape(s, quote=True)

def mmd_summary():
    L = ['---', 'title: 재고 도메인 (INV) 관계 요약', '---',
         f'%% 생성: tools/pdfgen/erd/erd.py → tools/pdfgen/inv/erd_inv.py ({TODAY}). 컬럼 없이 테이블과 관계만 그렸다. 재고 테이블 18개(1차 테이블 이름은 확정(공통 명명 정책), 2~4차는 후보). 창고·로케이션 마스터는 공급·정산 묶음 상자(IC-381 A). FK 없이 두는 참조(다른 도메인 ID 2-4 A, 재고 예외의 확보 ID T-1 A, 정정의 원래 원장 ID T-6 B)는 그리지 않았다',
         '%% 표기: ||--o{ 필수 1:N, |o--o{ 선택(NULL 허용 FK) 1:N, |o..o{ FK 예정 참조(WMS 테이블이 정해지면 FK). 선 이름은 컬럼',
         '%% 다른 도메인 상자: 상품, WMS 창고·로케이션, WMS 사은품·운영자재 품목',
         'erDiagram']
    for g, ns in GROUPS:
        L.append(f'    %% ---- {g}')
        for n in ns:
            L.append(f'    {n}["{n} {short_ko(n)}"] {{')
            L.append('    }')
    L.append('    %% ---- 다른 도메인')
    for e in EXT:
        L.append(f'    {e}["{e} ({ext_note(e)})"] {{')
        L.append('    }')
    L.append('    %% ---- 관계')
    for ch, col, p, req, one in RELS:
        L.append(f'    {p} {"||" if req else "|o"}--{"o|" if one else "o{"} {ch} : "{col}"')
    L.append('    %% ---- FK 예정 참조')
    for ch, col, p in REF:
        L.append(f'    {p} |o..o{{ {ch} : "{col} (FK 예정)"')
    return '\n'.join(L) + '\n'

SW, SH = 320, 58
GRP_COLOR = ['#dae8fc|#6c8ebf', '#d5e8d4|#82b366', '#fff2cc|#d6b656', '#f8cecc|#b85450', '#e1d5e7|#9673a6', '#ffe6cc|#d79b00']
Y0 = 200
POS = {k: (x, y + Y0, w, h) for k, (x, y, w, h) in {
    # 다른 도메인 (왼쪽): 현재고의 창고·품목
    'SCM_WAREHOUSE_LOCATION': (-260, 200, SW, SH), 'PRD_SKU': (-260, 336, SW, SH),
    # 창고·로케이션 (공급·정산 묶음 상자, IC-381 A): 로케이션 왼쪽
    'SCM_WAREHOUSE': (-700, 200, SW, SH),
    # 오른쪽 끝: 사은품·운영자재 (IC-43 B). 현재고는 예외·입고 예정 옆, 원장·월말 스냅샷은 그 오른쪽, WMS 품목 마스터는 위아래
    'SCM_FREEBIE_ITEM': (2200, 0, SW, SH), 'SCM_SUPPLY_ITEM': (2200, 450, SW, SH),
    'INV_FREEBIE_STOCK': (2200, 160, SW, SH), 'INV_SUPPLY_STOCK': (2200, 336, SW, SH),
    'INV_FREEBIE_LEDGER': (2700, 100, SW, SH), 'INV_FREEBIE_MONTHLY_SNAPSHOT': (2700, 220, SW, SH),
    'INV_SUPPLY_LEDGER': (2700, 296, SW, SH), 'INV_SUPPLY_MONTHLY_SNAPSHOT': (2700, 416, SW, SH),
    # 가운데: 현재고. 오른쪽 첫 줄: 현재고를 가리키는 원장·확보·스냅샷. 둘째 줄: 예외·입고 예정
    'INV_STOCK': (300, 320, 360, 90),
    # 현재고 위: 보류 건(IC-52 C), 아래: 안전 재고 변경 이력(IC-53 C)
    'INV_STOCK_HOLD': (100, 120, SW, SH), 'INV_SAFETY_STOCK_HIST': (100, 560, SW, SH),
    'INV_STOCK_LEDGER': (900, 160, SW, SH), 'INV_STOCK_COMMITMENT': (900, 336, SW, SH), 'INV_STOCK_COMMITMENT_EVENT': (900, 560, SW, SH), 'INV_STOCK_SNAPSHOT': (900, 760, SW, SH),
    'INV_STOCK_EXCEPTION': (1500, 160, SW, SH), 'INV_INBOUND_PLAN': (1500, 336, SW, SH),
    'INV_MONTHLY_CLOSING': (1500, 760, SW, SH),
    # 예외 왼쪽 위: 재고 대사 실행 (IC-63 B)
    'INV_RECONCILIATION_RUN': (1000, 20, SW, SH),
    # 왼쪽 아래: 재고 등급 기준 (IC-309 A, FK 없음, 현재고가 등급 코드 값으로 읽음)
    'INV_STOCK_GRADE_STANDARD': (-260, 560, SW, SH),
    # 맨 아래: 관리자 (IC-513 A, 2026-12-07 관리자 컬럼 17개를 FK로)
    'SYS_ADMIN_USER': (1200, 980, SW, SH),
    # 보류 건 위: 고객센터 1:1 문의 (IC-523 A, 2026-12-10 보류 건 문의 ID를 FK로)
    'CLM_INQUIRY': (-655, -40, SW, SH),
    # 입고 예정 오른쪽 위: 생산·소싱 발주 라인 (IC-530 A, 2026-12-12 입고 예정 발주 라인 칸을 FK로, 제약 2차)
    'SCM_PURCHASE_ORDER_LINE': (1880, 60, SW, SH),
}.items()}
# 꺾는 선 (좌표는 Y0를 더한 절대 좌표): (자식, 부모[, 컬럼]) → (꺾는 점, 나가고 들어가는 위치[, 선 이름 거리]).
ROUTE = {
    ('INV_INBOUND_PLAN', 'SCM_PURCHASE_ORDER_LINE'): ([(1860, 548), (1860, 289)], 'exitX=1;exitY=0.2;entryX=0;entryY=0.5;', (0.5, -10)),  # IC-530 A
    ('INV_STOCK_LEDGER', 'INV_STOCK'): ([(800, 389), (800, 545)], 'exitX=0;exitY=0.5;entryX=1;entryY=0.25;'),
    ('INV_STOCK_COMMITMENT', 'INV_STOCK'): ([], 'exitX=0;exitY=0.5;entryX=1;entryY=0.5;'),
    # 재고 스냅샷 → 현재고 선은 IC-404 A(2026-12-03, 스냅샷은 MySQL 파티션 테이블이라 FK 없음)로 없앴다.
    ('INV_STOCK_LEDGER', 'INV_STOCK_EXCEPTION'): ([], 'exitX=1;exitY=0.5;entryX=0;entryY=0.5;'),
    ('INV_STOCK_HOLD', 'INV_STOCK'): ([], 'exitX=0.85;exitY=1;entryX=0.2;entryY=0;'),
    ('INV_SAFETY_STOCK_HIST', 'INV_STOCK'): ([], 'exitX=0.85;exitY=0;entryX=0.2;entryY=1;'),
    ('INV_SAFETY_STOCK_HIST', 'INV_INBOUND_PLAN'): ([(260, 890), (1460, 890), (1460, 588)], 'exitX=0.5;exitY=1;entryX=0;entryY=0.9;', (0.3, -10)),  # IC-415 A
    ('INV_STOCK_LEDGER', 'INV_STOCK_HOLD'): ([(800, 377), (800, 349)], 'exitX=0;exitY=0.3;entryX=1;entryY=0.5;'),
    ('INV_STOCK_LEDGER', 'INV_INBOUND_PLAN'): ([(1400, 406), (1400, 551)], 'exitX=1;exitY=0.8;entryX=0;entryY=0.25;', (0.4, -10)),
    ('INV_STOCK_COMMITMENT', 'INV_INBOUND_PLAN'): ([], 'exitX=1;exitY=0.65;entryX=0;entryY=0.65;', 10),
    ('INV_STOCK_EXCEPTION', 'INV_INBOUND_PLAN'): ([], 'exitX=0.5;exitY=1;entryX=0.5;entryY=0;'),
    ('INV_STOCK_EXCEPTION', 'INV_RECONCILIATION_RUN', 'FIRST_RECONCILIATION_RUN_ID'): ([(1516, 235)], 'exitX=0.05;exitY=0;entryX=1;entryY=0.25;', (0.7, -10)),
    ('INV_STOCK_EXCEPTION', 'INV_RECONCILIATION_RUN', 'LAST_RECONCILIATION_RUN_ID'): ([(1564, 264)], 'exitX=0.2;exitY=0;entryX=1;entryY=0.75;', (0.7, 10)),
    ('INV_STOCK_EXCEPTION', 'INV_STOCK'): ([(1660, 300), (480, 300)], 'exitX=0.5;exitY=0;entryX=0.5;entryY=0;'),
    # 보류 건별 대사 차이의 대상 보류 건 (IC-349 A): 원장 위(y 332)로 돌려 원장 상자와 겹치지 않게
    ('INV_STOCK_EXCEPTION', 'INV_STOCK_HOLD'): ([(1612, 332)], 'exitX=0.35;exitY=0;entryX=1;entryY=0.2;', (0.5, -8)),
    ('INV_INBOUND_PLAN', 'INV_STOCK'): ([(1900, 565), (1900, 1080), (480, 1080)], 'exitX=1;exitY=0.5;entryX=0.5;entryY=1;', (0.6, -10)),
    ('INV_STOCK_COMMITMENT_EVENT', 'INV_STOCK_COMMITMENT'): ([], 'exitX=0.5;exitY=0;entryX=0.5;entryY=1;'),
    ('INV_STOCK_COMMITMENT_EVENT', 'INV_INBOUND_PLAN', 'FROM_INBOUND_PLAN_ID'): ([(1596, 779)], 'exitX=1;exitY=0.33;entryX=0.3;entryY=1;', (0.75, 0)),
    ('INV_STOCK_COMMITMENT_EVENT', 'INV_INBOUND_PLAN', 'TO_INBOUND_PLAN_ID'): ([(1724, 799)], 'exitX=1;exitY=0.67;entryX=0.7;entryY=1;', (0.75, 0)),
    ('INV_STOCK', 'PRD_SKU'): ([], 'exitX=0;exitY=0.5;entryX=1;entryY=0.5;'),
    ('INV_STOCK', 'SCM_WAREHOUSE_LOCATION'): ([(200, 545), (200, 429)], 'exitX=0;exitY=0.25;entryX=1;entryY=0.5;'),
    # 현재고 → 창고: 보류 건 상자 아래(y 385)로 돌아 로케이션 상자 위를 지나 창고 위로 들어감
    ('INV_STOCK', 'SCM_WAREHOUSE'): ([(336, 385), (-540, 385)], 'exitX=0.1;exitY=0;entryX=0.5;entryY=0;', (0.6, -8)),
    ('SCM_WAREHOUSE_LOCATION', 'SCM_WAREHOUSE'): ([], 'exitX=0;exitY=0.5;entryX=1;entryY=0.5;'),
    ('INV_FREEBIE_STOCK', 'SCM_FREEBIE_ITEM'): ([], 'exitX=0.5;exitY=0;entryX=0.5;entryY=1;'),
    ('INV_SUPPLY_STOCK', 'SCM_SUPPLY_ITEM'): ([], 'exitX=0.5;exitY=1;entryX=0.5;entryY=0;'),
    ('INV_STOCK_EXCEPTION', 'INV_FREEBIE_STOCK'): ([], 'exitX=1;exitY=0.4;entryX=0;entryY=0.4;'),
    ('INV_STOCK_EXCEPTION', 'INV_SUPPLY_STOCK'): ([(2060, 406), (2060, 580)], 'exitX=1;exitY=0.8;entryX=0;entryY=0.75;'),
    ('INV_INBOUND_PLAN', 'INV_SUPPLY_STOCK'): ([], 'exitX=1;exitY=0.2;entryX=0;entryY=0.2;'),
    ('INV_INBOUND_PLAN', 'INV_FREEBIE_STOCK'): ([(1788, 470), (2120, 470), (2120, 409)], 'exitX=0.9;exitY=0;entryX=0;entryY=0.85;'),
    ('INV_FREEBIE_LEDGER', 'INV_FREEBIE_STOCK'): ([(2610, 329), (2610, 374)], 'exitX=0;exitY=0.5;entryX=1;entryY=0.25;'),
    ('INV_FREEBIE_MONTHLY_SNAPSHOT', 'INV_FREEBIE_STOCK'): ([(2630, 449), (2630, 404)], 'exitX=0;exitY=0.5;entryX=1;entryY=0.75;'),
    ('INV_SUPPLY_LEDGER', 'INV_SUPPLY_STOCK', 'COUNTERPART_SUPPLY_STOCK_ID'): ([(2585, 545), (2585, 565)], 'exitX=0;exitY=0.85;entryX=1;entryY=0.5;', 12),
    ('INV_SUPPLY_LEDGER', 'INV_SUPPLY_STOCK'): ([(2610, 525), (2610, 550)], 'exitX=0;exitY=0.5;entryX=1;entryY=0.25;'),
    ('INV_SUPPLY_MONTHLY_SNAPSHOT', 'INV_SUPPLY_STOCK'): ([(2630, 645), (2630, 580)], 'exitX=0;exitY=0.5;entryX=1;entryY=0.75;'),
    ('INV_FREEBIE_LEDGER', 'INV_STOCK_EXCEPTION'): ([(2860, 140), (1788, 140)], 'exitX=0.5;exitY=0;entryX=0.9;entryY=0;'),
    ('INV_SUPPLY_LEDGER', 'INV_STOCK_EXCEPTION'): ([(3180, 513), (3180, 100), (1756, 100)], 'exitX=1;exitY=0.3;entryX=0.8;entryY=0;'),
    ('INV_FREEBIE_LEDGER', 'INV_INBOUND_PLAN'): ([(3140, 341), (3140, 840), (1772, 840)], 'exitX=1;exitY=0.7;entryX=0.85;entryY=1;'),
    ('INV_SUPPLY_LEDGER', 'INV_INBOUND_PLAN'): ([(3100, 537), (3100, 800), (1804, 800)], 'exitX=1;exitY=0.7;entryX=0.95;entryY=1;'),
}
def pts(ch, p, col=None):
    """꺾는 점, 나가고 들어가는 위치, 선 이름 위치. ROUTE 값 3번째 항목은 선 이름 거리(px, 위 -, 아래 +) 또는 (선 위 위치, 거리)."""
    r = ROUTE.get((ch, p, col)) or ROUTE.get((ch, p))
    if not r: return '', '', ''
    ps, extra = r[0], r[1]
    lab = ''
    if len(r) > 2:  # 숫자면 선에서 떨어뜨리는 거리, (x, y)면 x는 선 위 위치(-1 시작 ~ 1 끝)
        lx, ly = r[2] if isinstance(r[2], tuple) else (None, r[2])
        lab = (f' x="{lx}"' if lx is not None else '') + f' y="{ly}"'
    return ('<Array as="points">' + ''.join(f'<mxPoint x="{x}" y="{y}"/>' for x, y in ps) + '</Array>' if ps else ''), extra, lab

def summary_cells():
    cells, nid = [], [0]
    def new(prefix):
        nid[0] += 1; return f'p{prefix}{nid[0]}'
    missing = (set(BY) | set(EXT)) - set(POS)
    assert not missing, missing
    grp = {n: gi for gi, (g, ns) in enumerate(GROUPS) for n in ns}
    cells.append(f'<mxCell id="ptitle" value="{esc("재고 도메인 (INV) 관계 요약")}" style="text;html=1;fontSize=22;fontStyle=1;align=left;" vertex="1" parent="1"><mxGeometry x="-260" y="140" width="900" height="40" as="geometry"/></mxCell>')
    note = (f'생성: tools/pdfgen/erd/erd.py → inv/erd_inv.py ({TODAY}) · 재고 테이블 {sum(1 for n in BY if n.startswith("INV_"))}개(1차 테이블 이름은 확정(공통 명명 정책), 2~4차는 후보) · 창고·로케이션 마스터는 공급·정산 묶음 상자(IC-381 A) · 사은품·운영자재 현재고의 창고 FK와 사은품 현재고의 대표 로케이션 FK는 선이 겹쳐 그리지 않음 · 컬럼 없이 테이블과 관계만 표시 · FK 없이 두는 참조(다른 도메인 ID 2-4 A, 예외의 확보 ID T-1 A, 정정의 원래 원장 ID T-6 B)는 그리지 않음 · 상자 색 = 테이블 그룹 · '
            '선 이름 = FK 컬럼 · 실선 = 필수 FK, 점선 = NULL 허용 FK · 까마귀발 = N 쪽 · 회색 점선 상자 = 다른 도메인')
    cells.append(f'<mxCell id="pnote" value="{esc(note)}" style="text;html=1;fontSize=11;align=left;verticalAlign=top;whiteSpace=wrap;fontColor=#555555;" vertex="1" parent="1"><mxGeometry x="-260" y="180" width="1960" height="40" as="geometry"/></mxCell>')
    lx = -260
    for gi, (g, ns) in enumerate(GROUPS):
        fill, stroke = GRP_COLOR[gi % len(GRP_COLOR)].split('|')
        cells.append(f'<mxCell id="{new("l")}" value="{esc(g)}" style="rounded=1;html=1;fontSize=11;fillColor={fill};strokeColor={stroke};" vertex="1" parent="1"><mxGeometry x="{lx}" y="1000" width="150" height="28" as="geometry"/></mxCell>')
        lx += 170
    vid = {}
    for n in list(BY) + EXT:
        x, y, w, h = POS[n]
        vid[n] = new('t')
        if n in BY:
            fill, stroke = GRP_COLOR[grp[n] % len(GRP_COLOR)].split('|')
            big = n in ('INV_STOCK',)
            label = f'<b>{esc(n)}</b><br><span style="font-size:11px">{esc(short_ko(n))}</span>'
            st = f'rounded=1;whiteSpace=wrap;html=1;fillColor={fill};strokeColor={stroke};fontSize={14 if big else 12};' + ('strokeWidth=2;' if big else '')
        else:
            label = f'<b>{esc(n)}</b><br><span style="font-size:11px">{esc(ext_note(n))}</span>'
            st = 'rounded=1;whiteSpace=wrap;html=1;dashed=1;fillColor=#f5f5f5;strokeColor=#999999;fontColor=#555555;fontSize=12;'
        cells.append(f'<mxCell id="{vid[n]}" value="{esc(label)}" style="{st}" vertex="1" parent="1"><mxGeometry x="{x}" y="{y}" width="{w}" height="{h}" as="geometry"/></mxCell>')
    merged = {}
    for ch, col, p, req, one in RELS:  # 같은 (자식, 부모) FK는 선 하나로 합친다. ROUTE에 (자식, 부모, 컬럼) 키가 있으면 따로 그린다.
        k = (ch, p, col) if (ch, p, col) in ROUTE else (ch, p, None)
        m = merged.setdefault(k, [[], req, one]); m[0].append(col)
        assert (m[1], m[2]) == (req, one), ('필수·1:1 여부가 다른 FK를 한 선에 합치지 않는다. ROUTE에 (자식, 부모, 컬럼)으로 따로 적는다', k)
    base = 'endFill=0;startFill=0;html=1;fontSize=9;fontColor=#444444;labelBackgroundColor=#ffffff;'
    for (ch, p, kc), (cols, req, one) in merged.items():
        if (ch, p) in NODRAW: continue
        end = 'ERmandOne' if req else 'ERzeroToOne'
        start = 'ERzeroToOne' if one else 'ERmany'
        st = '' if req else 'dashed=1;'
        pt, extra, lab = pts(ch, p, kc)
        cells.append(f'<mxCell id="{new("e")}" value="{esc(" / ".join(cols))}" style="endArrow={end};startArrow={start};{base}strokeColor=#666666;{st}{extra}" edge="1" parent="1" source="{vid[ch]}" target="{vid[p]}"><mxGeometry relative="1"{lab} as="geometry">{pt}</mxGeometry></mxCell>')
    for ch, col, p in REF:
        pt, extra, lab = pts(ch, p)
        cells.append(f'<mxCell id="{new("r")}" value="{esc(col + " (FK 예정)")}" style="endArrow=ERzeroToOne;startArrow=ERmany;{base}strokeColor=#aaaaaa;dashed=1;dashPattern=2 4;{extra}" edge="1" parent="1" source="{vid[ch]}" target="{vid[p]}"><mxGeometry relative="1"{lab} as="geometry">{pt}</mxGeometry></mxCell>')
    return cells
