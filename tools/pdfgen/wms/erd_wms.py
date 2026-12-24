# 창고(WMS) 도메인 관계 요약 ERD (컬럼 없이 테이블과 관계만, inv/erd_inv.py와 같은 구조). tools/pdfgen/erd/erd.py가 불러 mmd 파일과 draw.io 페이지를 만든다.
# 단일 출처: tools/pdfgen/wms/data.py (WMS 테이블·FK). 다른 도메인이 WMS를 가리키는 FK(재고 현재고 3종, 배송 출고 요청·출고·회수 요청·회수)는 그 도메인 data.py에서 읽어 함께 그린다.
import os, re, sys, html, importlib.util
from datetime import date

HERE = os.path.dirname(os.path.abspath(__file__))
TODAY = date.today().isoformat()

def _load(name, path):
    spec = importlib.util.spec_from_file_location(name, path)
    m = importlib.util.module_from_spec(spec); spec.loader.exec_module(m); return m

O = _load('wms_data_for_erd', os.path.join(HERE, 'data.py'))
GROUPS = O.TABLE_GROUPS
BY = {t['t']: t for t in O.T}
assert sorted(n for g, ns in GROUPS for n in ns) == sorted(BY)

def _fk(c):
    m = re.search(r'FK → `([A-Z_]+)`', c[6]); return m.group(1) if m else None
def _cols(t): return [c for g, x in t['cols'] for c in x]

# 관계: (자식, FK 컬럼, 부모, 필수 여부)
OLD = {'SCM_WAREHOUSE', 'SCM_WAREHOUSE_LOCATION', 'SCM_FREEBIE_ITEM', 'SCM_SUPPLY_ITEM'}
# 4차 창고 본 설계(WC-129~WC-194) 테이블에서 선을 빼는 FK (sou/erd_sou.py와 같은 방식, 개수는 설명 줄에)
_SKIP_P = {'SYS_ADMIN_USER': '관리자', 'SCM_WAREHOUSE': '창고', 'SCM_WAREHOUSE_LOCATION': '로케이션', 'SCM_FREEBIE_ITEM': '사은품·운영자재 품목', 'SCM_SUPPLY_ITEM': '사은품·운영자재 품목',
           'PRD_SKU': '상품 마스터', 'PRD_STYLE': '상품 마스터', 'SYS_EXTERNAL_VENDOR': '외부 업체', 'SCM_STOCK_LOT': '로트'}
_SKIPPED = {}
_R = {}
def _add(ch, col, p, req):
    if ch in BY and ch not in OLD:
        k = '자기 참조' if p == ch else _SKIP_P.get(p)
        if k:
            _SKIPPED[k] = _SKIPPED.get(k, 0) + 1; return
    cols, r0 = _R.get((ch, p), ([], False)); _R[(ch, p)] = (cols + [col], r0 or req)
for t in O.T:
    for c in _cols(t):
        p = _fk(c)
        if p: _add(t['t'], c[0], p, c[4] == 'N')
# 다른 도메인에서 창고를 가리키는 FK (재고·배송 data.py에서 읽음)
for d in ('inv', 'dlv'):
    sys.path.insert(0, os.path.join(HERE, '..', d))
    m = _load(f'{d}_data_for_wms_erd', os.path.join(HERE, '..', d, 'data.py'))
    sys.path.pop(0)
    for t in m.T:
        for c in _cols(t):
            p = _fk(c)
            if p in BY: _add(t['t'], c[0], p, c[4] == 'N')
RELS = [(ch, ', '.join(cols), p, req) for (ch, p), (cols, req) in _R.items()]
SKIP_TXT = ', '.join(f'{k} {v}개' for k, v in _SKIPPED.items())
EXT = sorted({r[2] for r in RELS if r[2] not in BY} | {r[0] for r in RELS if r[0] not in BY})
DOM = {'SYS': '운영 기반 묶음', 'INV': '재고 도메인', 'DLV': '배송 도메인', 'CLM': '고객 지원 묶음', 'SCM': '공급·정산 묶음 생산·소싱 부'}
def ext_note(n): return DOM[n.split('_')[0]]
def short_ko(n): return BY[n]['ko'].split(' (')[0]
def esc(s): return html.escape(s, quote=True)

def mmd_summary():
    L = ['---', 'title: 공급·정산 묶음 · 창고 (SCM_) 관계 요약', '---',
         f'%% 생성: tools/pdfgen/erd/erd.py → tools/pdfgen/wms/erd_wms.py ({TODAY}). 컬럼 없이 테이블과 관계만 그렸다. 창고 테이블 {len(BY)}개(1차 창고·로케이션 마스터, 2차 사은품·4차 운영자재 품목 마스터, 4차 창고 본 설계 WC-129~WC-194, 1차 2개는 이름 확정, 나머지는 후보). 본 설계 테이블에서 선을 뺀 FK: {SKIP_TXT}. 다른 도메인 상자는 WMS를 가리키는 재고·배송 테이블과 관리자·외부 업체 테이블이다. 재고·배송·주문·프로모션이 사은품·운영자재 마스터를 가리키는 FK는 예정이라 그리지 않았다 (WC-125 A).',
         '%% 표기: ||--o{ 필수 1:N, |o--o{ 선택(NULL 허용 FK) 1:N. 선 이름은 컬럼',
         'erDiagram']
    for g, ns in GROUPS:
        L.append(f'    %% ---- {g}')
        for n in ns:
            L.append(f'    {n}["{n} {short_ko(n)}"] {{'); L.append('    }')
    L.append('    %% ---- 다른 도메인')
    for e in EXT:
        L.append(f'    {e}["{e} ({ext_note(e)})"] {{'); L.append('    }')
    L.append('    %% ---- 관계')
    for ch, col, p, req in RELS:
        L.append(f'    {p} {"||" if req else "|o"}--o{{ {ch} : "{col}"')
    return '\n'.join(L) + '\n'

SW, SH = 300, 58
# 위: 배송 4개(창고 FK), 가운데: 창고(넓은 상자), 아래: 재고 3개와 로케이션. 선은 곧게 내리고, 로케이션 FK 2개만 아래로 돌린다.
POS = {
    'SCM_WAREHOUSE': (0, 300, 1360, 90), 'SCM_WAREHOUSE_LOCATION': (1060, 600, SW, 80), 'SYS_ADMIN_USER': (1620, 316, SW, SH),
    'DLV_SHIPMENT_REQUEST': (0, 40, SW, SH), 'DLV_SHIPMENT': (350, 40, SW, SH), 'DLV_PICKUP_REQUEST': (700, 40, SW, SH), 'DLV_PICKUP': (1050, 40, SW, SH),
    'INV_SUPPLY_STOCK': (0, 600, SW, SH), 'INV_STOCK': (340, 600, SW, SH), 'INV_FREEBIE_STOCK': (680, 600, SW, SH),
    # 2차 사은품·4차 운영자재 품목 마스터 (2026-12-12 WC-101~WC-128): 아래 줄, 각 현재고 바로 아래. 재고 현재고·배송 요청 상품의 FK는 재고 IC-525 A·배송 DC-204 A로 그린다 (주문·프로모션 FK는 그 도메인 쪽)
    'SCM_SUPPLY_ITEM': (0, 880, SW, SH), 'SCM_FREEBIE_ITEM': (680, 880, SW, SH), 'SYS_EXTERNAL_VENDOR': (340, 1060, SW, SH),
    'DLV_SHIPMENT_REQUEST_ITEM': (1100, 860, SW, SH), 'DLV_PICKUP_REQUEST_ITEM': (1100, 980, SW, SH),
    # 4차 창고 본 설계 (2026-12-12 WC-129~WC-194): 맨 위 선반 이동 기록(넓은 상자), 그 아래 줄·헤더·위치 줄, 왼쪽 열은 다른 도메인
    'SCM_STOCK_MOVEMENT': (0, 1300, 2340, 70),
    'SCM_RECEIPT_LINE': (0, 1480, SW, SH), 'SCM_RECEIPT_INSPECTION_LINE': (340, 1480, SW, SH), 'SCM_RELOCATION_LINE': (680, 1480, SW, SH), 'SCM_PICKING_LINE': (1020, 1480, SW, SH),
    'SCM_STOCKTAKE_LINE': (1360, 1480, SW, SH), 'SCM_DISPOSAL_WORK_LINE': (1700, 1480, SW, SH), 'SCM_SET_WORK': (2040, 1480, SW, SH),
    'SCM_RECEIPT': (0, 1680, SW, SH), 'SCM_RECEIPT_INSPECTION': (340, 1680, SW, SH), 'SCM_RELOCATION': (680, 1680, SW, SH), 'SCM_PICKING': (1020, 1680, SW, SH),
    'SCM_STOCKTAKE': (1360, 1680, SW, SH), 'SCM_DISPOSAL_WORK': (1700, 1680, SW, SH), 'SCM_SET_WORK_STANDARD': (2040, 1680, SW, SH),
    'SCM_STOCK_LOT': (0, 1880, SW, SH), 'SCM_LOCATION_STOCK': (340, 1880, SW, SH), 'SCM_ZONE': (1020, 1880, SW, SH), 'INV_STOCK_EXCEPTION': (1360, 1880, SW, SH), 'SCM_VENDOR_RETURN': (1700, 1880, SW, SH),
    'INV_INBOUND_PLAN': (-380, 1400, SW, SH), 'CLM_CLAIM_ITEM': (-380, 1500, SW, SH), 'DLV_PICKUP_WAYBILL': (-380, 1610, SW, SH), 'DLV_SHIPMENT_WAYBILL': (-380, 1720, SW, SH),
    'SCM_PACK_VERIFICATION': (-380, 1880, SW, SH),
}
_UP = 'exitX=0.5;exitY=0;entryX={x};entryY=1;'
_DOWN = 'exitX=0.5;exitY=1;entryX={x};entryY=0;'
# (자식, 부모) → (꺾는 점, 나가고 들어가는 위치[, 선 이름 위치])
ROUTE = {
    ('SCM_WAREHOUSE_LOCATION', 'SCM_WAREHOUSE'): ([], _UP.format(x=round(1210 / 1360, 3))),
    ('SCM_WAREHOUSE', 'SYS_ADMIN_USER'): ([], 'exitX=1;exitY=0.5;entryX=0;entryY=0.5;'),
    ('INV_SUPPLY_STOCK', 'SCM_WAREHOUSE'): ([], _UP.format(x=round(150 / 1360, 3))),
    ('INV_STOCK', 'SCM_WAREHOUSE'): ([], _UP.format(x=round(490 / 1360, 3))),
    ('INV_FREEBIE_STOCK', 'SCM_WAREHOUSE'): ([], _UP.format(x=round(830 / 1360, 3))),
    ('INV_STOCK', 'SCM_WAREHOUSE_LOCATION'): ([(490, 760), (1270, 760)], 'exitX=0.5;exitY=1;entryX=0.7;entryY=1;', (0.3, -8)),
    ('INV_FREEBIE_STOCK', 'SCM_WAREHOUSE_LOCATION'): ([(830, 730), (1150, 730)], 'exitX=0.5;exitY=1;entryX=0.3;entryY=1;', (0, -8)),
    ('DLV_SHIPMENT_REQUEST', 'SCM_WAREHOUSE'): ([], _DOWN.format(x=round(150 / 1360, 3))),
    ('DLV_SHIPMENT', 'SCM_WAREHOUSE'): ([], _DOWN.format(x=round(500 / 1360, 3))),
    ('DLV_PICKUP_REQUEST', 'SCM_WAREHOUSE'): ([], _DOWN.format(x=round(850 / 1360, 3))),
    ('DLV_PICKUP', 'SCM_WAREHOUSE'): ([], _DOWN.format(x=round(1200 / 1360, 3))),
    ('DLV_SHIPMENT_REQUEST_ITEM', 'SCM_FREEBIE_ITEM'): ([], 'exitX=0;exitY=0.5;entryX=1;entryY=0.3;'),
    ('DLV_PICKUP_REQUEST_ITEM', 'SCM_FREEBIE_ITEM'): ([], 'exitX=0;exitY=0.5;entryX=1;entryY=0.8;'),
}
# 본 설계: 선반 이동 기록 → 줄 (곧게 아래로)
for _n, _x in (('SCM_RECEIPT_LINE', 0), ('SCM_RELOCATION_LINE', 680), ('SCM_PICKING_LINE', 1020), ('SCM_STOCKTAKE_LINE', 1360), ('SCM_DISPOSAL_WORK_LINE', 1700), ('SCM_SET_WORK', 2040)):
    ROUTE[('SCM_STOCK_MOVEMENT', _n)] = ([], f'exitX={round((_x + 150) / 2340, 4)};exitY=1;entryX=0.5;entryY=0;')
# 줄 → 헤더 (곧게 아래로)
for _a, _b in (('SCM_RECEIPT_LINE', 'SCM_RECEIPT'), ('SCM_RECEIPT_INSPECTION_LINE', 'SCM_RECEIPT_INSPECTION'), ('SCM_RELOCATION_LINE', 'SCM_RELOCATION'), ('SCM_PICKING_LINE', 'SCM_PICKING'),
               ('SCM_STOCKTAKE_LINE', 'SCM_STOCKTAKE'), ('SCM_DISPOSAL_WORK_LINE', 'SCM_DISPOSAL_WORK'), ('SCM_SET_WORK', 'SCM_SET_WORK_STANDARD'), ('SCM_PICKING', 'SCM_ZONE'), ('SCM_DISPOSAL_WORK', 'SCM_VENDOR_RETURN')):
    ROUTE[(_a, _b)] = ([], _DOWN.format(x=0.5))
ROUTE.update({
    ('SCM_RECEIPT_INSPECTION_LINE', 'SCM_RECEIPT_LINE'): ([], 'exitX=0;exitY=0.5;entryX=1;entryY=0.5;'),
    ('SCM_RECEIPT_INSPECTION', 'SCM_RECEIPT'): ([], 'exitX=0;exitY=0.5;entryX=1;entryY=0.5;'),
    ('SCM_RELOCATION', 'SCM_RECEIPT_INSPECTION'): ([], 'exitX=0;exitY=0.5;entryX=1;entryY=0.5;'),
    ('SCM_RELOCATION_LINE', 'SCM_PICKING_LINE'): ([], 'exitX=1;exitY=0.5;entryX=0;entryY=0.5;'),
    ('SCM_RELOCATION_LINE', 'SCM_RECEIPT_LINE'): ([(760, 1590), (240, 1590)], 'exitX=0.27;exitY=1;entryX=0.8;entryY=1;', (0.3, -8)),
    ('SCM_DISPOSAL_WORK_LINE', 'SCM_RECEIPT_LINE'): ([(1760, 1620), (200, 1620)], 'exitX=0.2;exitY=1;entryX=0.67;entryY=1;', (0.3, -8)),
    ('SCM_STOCKTAKE', 'SCM_PICKING_LINE'): ([], 'exitX=0;exitY=0.3;entryX=0.9;entryY=1;'),
    ('SCM_STOCKTAKE', 'SCM_ZONE'): ([], 'exitX=0.2;exitY=1;entryX=1;entryY=0.3;'),
    ('SCM_STOCKTAKE', 'INV_STOCK_EXCEPTION'): ([], _DOWN.format(x=0.5)),
    ('SCM_STOCKTAKE_LINE', 'INV_STOCK_EXCEPTION'): ([(1680, 1509), (1680, 1909)], 'exitX=1;exitY=0.5;entryX=1;entryY=0.5;'),
    ('SCM_PICKING_LINE', 'DLV_SHIPMENT_REQUEST_ITEM'): ([(1275, 1430), (2420, 1430), (2420, 889)], 'exitX=0.85;exitY=0;entryX=1;entryY=0.5;', (0.6, -8)),
    ('SCM_PICKING_LINE', 'INV_INBOUND_PLAN'): ([(1065, 1440)], 'exitX=0.15;exitY=0;entryX=1;entryY=0.69;', (0.5, -8)),
    ('SCM_RECEIPT_LINE', 'INV_INBOUND_PLAN'): ([], 'exitX=0;exitY=0.2;entryX=1;entryY=0.9;'),
    ('SCM_RECEIPT_LINE', 'CLM_CLAIM_ITEM'): ([], 'exitX=0;exitY=0.5;entryX=1;entryY=0.3;'),
    ('SCM_RECEIPT_LINE', 'DLV_SHIPMENT_WAYBILL'): ([(-20, 1530), (-20, 1735)], 'exitX=0;exitY=0.85;entryX=1;entryY=0.25;'),
    ('SCM_RECEIPT', 'DLV_PICKUP_WAYBILL'): ([], 'exitX=0;exitY=0.2;entryX=1;entryY=0.8;'),
    ('SCM_RECEIPT', 'DLV_SHIPMENT_WAYBILL'): ([], 'exitX=0;exitY=0.6;entryX=1;entryY=0.6;'),
    ('SCM_STOCK_LOT', 'INV_INBOUND_PLAN'): ([(-60, 1909), (-60, 1440)], 'exitX=0;exitY=0.5;entryX=1;entryY=0.69;'),
    ('SCM_PACK_VERIFICATION', 'DLV_SHIPMENT_WAYBILL'): ([], 'exitX=0.5;exitY=0;entryX=0.5;entryY=1;'),
})
def pts(ch, p):
    r = ROUTE.get((ch, p))
    if not r: return '', '', ''
    ps, extra = r[0], r[1]
    lab = ''
    if len(r) > 2:
        lx, ly = r[2] if isinstance(r[2], tuple) else (None, r[2])
        lab = (f' x="{lx}"' if lx is not None else '') + f' y="{ly}"'
    return ('<Array as="points">' + ''.join(f'<mxPoint x="{x}" y="{y}"/>' for x, y in ps) + '</Array>' if ps else ''), extra, lab

def summary_cells():
    cells, nid = [], [0]
    def new(prefix):
        nid[0] += 1; return f'w{prefix}{nid[0]}'
    missing = (set(BY) | set(EXT)) - set(POS)
    assert not missing, missing
    cells.append(f'<mxCell id="wtitle" value="{esc("공급·정산 묶음 · 창고 (SCM_) 관계 요약")}" style="text;html=1;fontSize=22;fontStyle=1;align=left;" vertex="1" parent="1"><mxGeometry x="0" y="-80" width="900" height="40" as="geometry"/></mxCell>')
    note = (f'생성: tools/pdfgen/erd/erd.py → wms/erd_wms.py ({TODAY}) · 창고 테이블 {len(BY)}개(1차 창고·로케이션 마스터 WC-1~WC-12, 2차 사은품·4차 운영자재 품목 마스터 WC-101~WC-128, 4차 본 설계 WC-129~WC-194, 1차 2개는 이름 확정, 나머지는 후보) · 본 설계 테이블에서 선을 뺀 FK: {SKIP_TXT} (선을 줄임, 재고 원장은 작업 헤더 값 참조라 그리지 않음) · 회색 점선 상자 = 다른 도메인(창고 테이블을 가리키는 재고·배송 테이블, 관리자, 외부 업체) · 사은품·운영자재 마스터를 가리키는 재고 현재고·배송 요청 상품 FK(재고 IC-525 A, 배송 DC-204 A)를 그림, 주문·프로모션 FK는 그 도메인 쪽 · '
            '선 이름 = FK 컬럼 · 실선 = 필수 FK, 점선 = NULL 허용 FK · 까마귀발 = N 쪽')
    cells.append(f'<mxCell id="wnote" value="{esc(note)}" style="text;html=1;fontSize=11;align=left;verticalAlign=top;whiteSpace=wrap;fontColor=#555555;" vertex="1" parent="1"><mxGeometry x="0" y="-40" width="1800" height="40" as="geometry"/></mxCell>')
    vid = {}
    for n in list(BY) + EXT:
        x, y, w, h = POS[n]; vid[n] = new('t')
        if n in BY:
            label = f'<b>{esc(n)}</b><br><span style="font-size:11px">{esc(short_ko(n))}</span>'
            st = 'rounded=1;whiteSpace=wrap;html=1;fillColor=#dae8fc;strokeColor=#6c8ebf;fontSize=14;strokeWidth=2;'
        else:
            label = f'<b>{esc(n)}</b><br><span style="font-size:11px">{esc(ext_note(n))}</span>'
            st = 'rounded=1;whiteSpace=wrap;html=1;dashed=1;fillColor=#f5f5f5;strokeColor=#999999;fontColor=#555555;fontSize=12;'
        cells.append(f'<mxCell id="{vid[n]}" value="{esc(label)}" style="{st}" vertex="1" parent="1"><mxGeometry x="{x}" y="{y}" width="{w}" height="{h}" as="geometry"/></mxCell>')
    base = 'endFill=0;startFill=0;html=1;fontSize=9;fontColor=#444444;labelBackgroundColor=#ffffff;'
    for ch, col, p, req in RELS:
        end = 'ERmandOne' if req else 'ERzeroToOne'
        st = '' if req else 'dashed=1;'
        pt, extra, lab = pts(ch, p)
        cells.append(f'<mxCell id="{new("e")}" value="{esc(col)}" style="endArrow={end};startArrow=ERmany;{base}strokeColor=#666666;{st}{extra}" edge="1" parent="1" source="{vid[ch]}" target="{vid[p]}"><mxGeometry relative="1"{lab} as="geometry">{pt}</mxGeometry></mxCell>')
    return cells
