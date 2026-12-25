# 생산·소싱(공급·정산 묶음 SCM) 관계 요약 ERD (컬럼 없이 테이블과 관계만, stl/erd_stl.py와 같은 구조, 2026-12-12 WC-201~WC-265, WC-268). tools/pdfgen/erd/erd.py가 불러 mmd 파일과 draw.io 페이지를 만든다.
# 단일 출처: tools/pdfgen/sou/data.py. 재고 원장 행은 값 참조라 그리지 않는다.
# 선이 76개라 상품 마스터·사은품·운영자재 품목·외부 업체(협력사 상세 1:1 빼고)·협력사·관리자를 가리키는 FK와 자기 FK는 선을 빼고 설명 줄에 개수를 적는다(전시 ERD가 관리자 FK를 뺀 방식).
import os, re, sys, html, importlib.util
from datetime import date

HERE = os.path.dirname(os.path.abspath(__file__))
TODAY = date.today().isoformat()

def _load(name, path):
    spec = importlib.util.spec_from_file_location(name, path)
    m = importlib.util.module_from_spec(spec); spec.loader.exec_module(m); return m

O = _load('sou_data_for_erd', os.path.join(HERE, 'data.py'))
GROUPS = O.TABLE_GROUPS
BY = {t['t']: t for t in O.T}
assert sorted(n for g, ns in GROUPS for n in ns) == sorted(BY)

def _fk(c):
    m = re.search(r'FK → `([A-Z_]+)`', c[6]); return m.group(1) if m else None
def _cols(t): return [c for g, x in t['cols'] for c in x]

_SKIPPED = {}
def _skip(ch, p):
    k = ('상품 마스터' if p.startswith('PRD_') else '사은품·운영자재 품목' if p in ('SCM_FREEBIE_ITEM', 'SCM_SUPPLY_ITEM') else '외부 업체' if p == 'SYS_EXTERNAL_VENDOR' and ch != 'SCM_SUPPLIER'
         else '협력사' if p == 'SCM_SUPPLIER' else '자기 참조' if p == ch else None)
    if k: _SKIPPED[k] = _SKIPPED.get(k, 0) + 1
    return bool(k)
# 관계: (자식, FK 컬럼들, 부모, 필수 여부) — 같은 (자식, 부모)는 합침
_R = {}
for t in O.T:
    for c in _cols(t):
        p = _fk(c)
        if p and p != 'SYS_ADMIN_USER' and not _skip(t['t'], p):
            k = (t['t'], p); cols, req = _R.get(k, ([], False)); _R[k] = (cols + [c[0]], req or c[4] == 'N')
SKIP_TXT = ', '.join(f'{k} {v}개' for k, v in _SKIPPED.items())
RELS = [(ch, (f'관리자 FK {len(cols)}개' if p == 'SYS_ADMIN_USER' else ', '.join(cols)), p, req) for (ch, p), (cols, req) in _R.items()]
ONE = {('SCM_SUPPLIER', 'SYS_EXTERNAL_VENDOR')}
EXT = sorted({r[2] for r in RELS if r[2] not in BY})
DOM = {'SYS': '운영 기반 묶음', 'INV': '재고 도메인', 'SCM': '공급·정산 묶음 창고 부'}
def ext_note(n): return DOM[n.split('_')[0]]
def short_ko(n): return BY[n]['ko'].split(' (')[0]
def esc(s): return html.escape(s, quote=True)

def mmd_summary():
    L = ['---', 'title: 공급·정산 묶음 · 생산·소싱 (SCM_) 관계 요약', '---',
         f'%% 생성: tools/pdfgen/erd/erd.py → tools/pdfgen/sou/erd_sou.py ({TODAY}). 컬럼 없이 테이블과 관계만 그렸다. 생산·소싱 테이블 {len(BY)}개(모두 4차, 이름 후보, WC-201~WC-265, WC-268, 4차 재설계 WC-401~WC-454). 다른 도메인 상자는 생산·소싱 FK가 가리키는 테이블이다. 선을 뺀 FK: {SKIP_TXT}, 관리자. 재고 원장 행은 값 참조라 그리지 않았다.',
         '%% 표기: ||--o{ 필수 1:N, |o--o{ 선택(NULL 허용 FK) 1:N, ||--|| 1:1(공유 PK). 선 이름은 컬럼(같은 두 테이블 사이 FK는 쉼표로 함께, 관리자 FK는 개수)',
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
        L.append(f'    {p} ||--|| {ch} : "{col}"' if (ch, p) in ONE else f'    {p} {"||" if req else "|o"}--o{{ {ch} : "{col}"')
    return '\n'.join(L) + '\n'

SW, SH = 340, 58
def _n(k): return k if k.startswith(('SYS_', 'INV_', 'SCM_')) else 'SCM_' + k
_G = {
    'SYS_EXTERNAL_VENDOR': (0, 0),
    'SUPPLIER': (420, 0),
    'FACTORY_INSPECTION': (840, 0),
    'PRODUCTION_PLAN': (1260, 0),
    'SCM_WAREHOUSE': (1680, 0), 'SCM_RECEIPT': (2100, 440),  # 창고 입고 (창고 WC-145 A)
    'PURCHASE_ORDER_DOCUMENT': (2100, 0),
    'EXCHANGE_RATE': (2520, 0),
    'MATERIAL_PRICE': (0, 220),
    'MATERIAL': (420, 220),
    'PRODUCTION_SCHEDULE': (840, 220),
    'PURCHASE_ORDER': (1260, 220),
    'PURCHASE_ORDER_CHANGE': (1680, 220),
    'CARGO_SHIPMENT': (2520, 220), 'CARGO_LOSS_CLAIM': (2940, 220),  # WC-453 A
    'MATERIAL_STOCK': (0, 440),
    'PURCHASE_ORDER_LINE': (1260, 440),
    'INV_INBOUND_PLAN': (1680, 440),
    'LANDED_COST_CHARGE': (2520, 440),
    'STYLE_BOM': (0, 660),
    'MATERIAL_LEDGER': (420, 660),
    'RECEIPT_COST': (840, 660), 'RECEIPT_LINE': (840, 880),  # 창고 입고 줄
    'DELIVERY_RECEIPT': (1680, 660),
    'CARGO_SHIPMENT_ITEM': (2100, 660),
    'COLOR_LOT_INSPECTION': (0, 880), 'RECEIPT_LINE': (840, 880),
    'PURCHASE_LEDGER': (1260, 880),
    'VENDOR_RETURN': (1680, 880),
    'DELIVERY_CONFIRMATION': (2100, 880),
    'STYLE_TARGET_COST': (0, 1100),
    'SET_COST_ALLOCATION': (420, 1100),
    'SEASON_PLAN': (840, 1100),
    'SUPPLIER_PAYMENT': (1260, 1100), 'SUPPLIER_BANK_ACCOUNT': (1680, 1100),  # WC-428 C
    'COLOR_SWATCH': (2100, 1100),
}
POS = {_n(k): (x, y, SW, SH) for k, (x, y) in _G.items()}
# (자식, 부모) → (꺾는 점, 나가고 들어가는 위치[, 선 이름 위치]). 열 사이 틈(x 1220, 1640, 2060)과 행 사이 틈(y 1010)으로 돌린다
_S = 'SCM_'
ROUTE = {
    (_S + 'PURCHASE_LEDGER', _S + 'DELIVERY_CONFIRMATION'): ([(1532, 1010), (2270, 1010)], 'exitX=0.8;exitY=1;entryX=0.5;entryY=1;', (0, 10)),
    (_S + 'PURCHASE_LEDGER', _S + 'PURCHASE_ORDER_CHANGE'): ([(1630, 897), (1630, 263)], 'exitX=1;exitY=0.3;entryX=0;entryY=0.75;', (0.4, -10)),
    (_S + 'RECEIPT_COST', _S + 'CARGO_SHIPMENT_ITEM'): ([(1146, 760), (2168, 760)], 'exitX=0.9;exitY=1;entryX=0.2;entryY=1;', (-0.6, 0)),
    (_S + 'VENDOR_RETURN', 'INV_INBOUND_PLAN'): ([(2060, 897), (2060, 480)], 'exitX=1;exitY=0.3;entryX=1;entryY=0.7;', (0, 10)),
    (_S + 'PURCHASE_LEDGER', 'INV_INBOUND_PLAN'): ([], '', (-0.55, 0)),
    (_S + 'PURCHASE_LEDGER', _S + 'CARGO_SHIPMENT_ITEM'): ([], '', (-0.55, 0)),
    (_S + 'VENDOR_RETURN', _S + 'PURCHASE_ORDER_LINE'): ([], '', (-0.25, 0)),
    (_S + 'SUPPLIER_PAYMENT', _S + 'PURCHASE_ORDER'): ([(1220, 1129), (1220, 269)], 'exitX=0;exitY=0.5;entryX=0;entryY=0.85;', (0.3, -10)),
}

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
        nid[0] += 1; return f'sou{prefix}{nid[0]}'
    missing = (set(BY) | set(EXT)) - set(POS)
    assert not missing, missing
    cells.append(f'<mxCell id="soutitle" value="{esc("공급·정산 묶음 · 생산·소싱 (SCM_) 관계 요약")}" style="text;html=1;fontSize=22;fontStyle=1;align=left;" vertex="1" parent="1"><mxGeometry x="0" y="-130" width="900" height="40" as="geometry"/></mxCell>')
    note = (f'생성: tools/pdfgen/erd/erd.py → sou/erd_sou.py ({TODAY}) · 생산·소싱 테이블 {len(BY)}개(모두 4차, 이름 후보, WC-201~WC-265, WC-268, 4차 재설계 WC-401~WC-454) · 회색 점선 상자 = 다른 도메인 · '
            f'선을 뺀 FK: {SKIP_TXT}, 관리자 (겹침을 줄이려고 뺌) · 재고 원장 행은 값 참조라 그리지 않음 · 선 없는 상자(목표 원가, 세트 원가 배분, 시즌 계획, 생산 계획 일부, 견본)는 상품 마스터·협력사만 가리킴 · '
            '선 이름 = FK 컬럼 · 실선 = 필수 FK, 점선 = NULL 허용 FK · 까마귀발 = N 쪽')
    cells.append(f'<mxCell id="sounote" value="{esc(note)}" style="text;html=1;fontSize=11;align=left;verticalAlign=top;whiteSpace=wrap;fontColor=#555555;" vertex="1" parent="1"><mxGeometry x="0" y="-90" width="1600" height="56" as="geometry"/></mxCell>')
    vid = {}
    for n in list(BY) + EXT:
        x, y, w, h = POS[n]; vid[n] = new('t')
        if n in BY:
            label = f'<b>{esc(n)}</b><br><span style="font-size:11px">{esc(short_ko(n))}</span>'
            st = f'rounded=1;whiteSpace=wrap;html=1;fillColor=#dae8fc;strokeColor=#6c8ebf;fontSize={12 if len(n) > 37 else 14};strokeWidth=2;'
        else:
            label = f'<b>{esc(n)}</b><br><span style="font-size:11px">{esc(ext_note(n))}</span>'
            st = 'rounded=1;whiteSpace=wrap;html=1;dashed=1;fillColor=#f5f5f5;strokeColor=#999999;fontColor=#555555;fontSize=12;'
        cells.append(f'<mxCell id="{vid[n]}" value="{esc(label)}" style="{st}" vertex="1" parent="1"><mxGeometry x="{x}" y="{y}" width="{w}" height="{h}" as="geometry"/></mxCell>')
    base = 'endFill=0;startFill=0;html=1;fontSize=9;fontColor=#444444;labelBackgroundColor=#ffffff;'
    for ch, col, p, req in RELS:
        end = 'ERmandOne' if req else 'ERzeroToOne'
        sa = 'ERmandOne' if (ch, p) in ONE else 'ERmany'
        st = '' if req else 'dashed=1;'
        pt, extra, lab = pts(ch, p)
        cells.append(f'<mxCell id="{new("e")}" value="{esc(col)}" style="endArrow={end};startArrow={sa};{base}strokeColor=#666666;{st}{extra}" edge="1" parent="1" source="{vid[ch]}" target="{vid[p]}"><mxGeometry relative="1"{lab} as="geometry">{pt}</mxGeometry></mxCell>')
    return cells
