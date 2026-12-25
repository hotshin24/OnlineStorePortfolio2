# 정산(공급·정산 묶음 SCM) 관계 요약 ERD (컬럼 없이 테이블과 관계만, cs/erd_cs.py와 같은 구조, 2026-12-12 WC-14~WC-72, WC-269~WC-272). tools/pdfgen/erd/erd.py가 불러 mmd 파일과 draw.io 페이지를 만든다.
# 단일 출처: tools/pdfgen/stl/data.py. 주문 상품·결제·운송장·SKU 등 거래 행은 값 참조(FK 없음, WC-50 A)라 그리지 않는다.
# 관리자 FK는 6개 테이블에서 나와 선이 겹치므로 그리지 않고 설명 줄에 적는다(전시 ERD와 같은 방식). 주문 AFFILIATE_ID → 제휴처 FK(주문 OC-360 A)는 주문 관계 요약에 그린다.
import os, re, sys, html, importlib.util
from datetime import date

HERE = os.path.dirname(os.path.abspath(__file__))
TODAY = date.today().isoformat()

def _load(name, path):
    spec = importlib.util.spec_from_file_location(name, path)
    m = importlib.util.module_from_spec(spec); spec.loader.exec_module(m); return m

O = _load('stl_data_for_erd', os.path.join(HERE, 'data.py'))
GROUPS = O.TABLE_GROUPS
BY = {t['t']: t for t in O.T}
assert sorted(n for g, ns in GROUPS for n in ns) == sorted(BY)

def _fk(c):
    m = re.search(r'FK → `([A-Z_]+)`', c[6]); return m.group(1) if m else None
def _cols(t): return [c for g, x in t['cols'] for c in x]

# 관계: (자식, FK 컬럼들, 부모, 필수 여부) — 같은 (자식, 부모)는 합침
_R = {}
for t in O.T:
    for c in _cols(t):
        p = _fk(c)
        if p and p != 'SYS_ADMIN_USER':
            k = (t['t'], p); cols, req = _R.get(k, ([], False)); _R[k] = (cols + [c[0]], req or c[4] == 'N')
RELS = [(ch, (f'관리자 FK {len(cols)}개' if p == 'SYS_ADMIN_USER' else ', '.join(cols)), p, req) for (ch, p), (cols, req) in _R.items()]
ONE = set()
EXT = sorted({r[2] for r in RELS if r[2] not in BY})
DOM = {'SYS': '운영 기반 묶음', 'PRD': '상품 도메인'}
def ext_note(n): return DOM[n.split('_')[0]]
def short_ko(n): return BY[n]['ko'].split(' (')[0]
def esc(s): return html.escape(s, quote=True)

def mmd_summary():
    L = ['---', 'title: 공급·정산 묶음 · 정산 (SCM_SETTLEMENT_) 관계 요약', '---',
         f'%% 생성: tools/pdfgen/erd/erd.py → tools/pdfgen/stl/erd_stl.py ({TODAY}). 컬럼 없이 테이블과 관계만 그렸다. 정산 테이블 {len(BY)}개(모두 4차, 이름 후보, WC-14~WC-72, WC-269~WC-272). 다른 도메인 상자는 정산 FK가 가리키는 테이블이다. 주문 상품·결제·운송장·SKU는 값 참조(WC-50 A)라, 관리자 FK는 선이 많아 그리지 않았다.',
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
_S = 'SCM_SETTLEMENT_'
POS = {
    'PRD_BRAND': (900, 0, SW, SH), _S + 'MONTHLY_REVENUE': (900, 190, SW, SH), _S + 'JOURNAL_SUMMARY': (1340, 0, SW, SH), _S + 'MONTHLY_CLOSING': (1340, 190, SW, SH),
    _S + 'FREIGHT_COST_ALLOCATION': (0, 0, SW, SH), _S + 'REVENUE_LEDGER': (450, 0, SW, SH), _S + 'AFFILIATE': (450, 190, SW, SH), _S + 'AFFILIATE_PAYOUT': (0, 190, SW, SH),
    _S + 'PG_FEE_CONTRACT': (0, 400, SW, SH), _S + 'PG_TRANSACTION': (0, 610, SW, SH), _S + 'PG_PAYOUT': (0, 820, SW, SH),
    'SYS_EXTERNAL_VENDOR': (600, 400, SW, SH), _S + 'EXTERNAL_FILE': (600, 610, SW, SH), _S + 'BANK_TRANSACTION': (600, 820, SW, SH),
    _S + 'RECONCILIATION_RUN': (1120, 610, SW, SH), _S + 'EXTERNAL_FILE_LINE': (1120, 400, SW, SH), _S + 'RECONCILIATION_DIFFERENCE': (1120, 820, SW, SH), _S + 'ADJUSTMENT_LEDGER': (1120, 1020, SW, SH), _S + 'ADJUSTMENT_REQUEST': (1120, 1230, SW, SH),
    _S + 'ITEM_MONTHLY_COST': (0, 1020, SW, SH), _S + 'MONTHLY_BALANCE': (380, 1020, SW, SH), _S + 'MONTHLY_VAT': (750, 1020, SW, SH), _S + 'OPENING_BALANCE': (0, 1220, SW, SH), _S + 'CLOSING_REOPENING': (1780, 190, SW, SH),
}
# (자식, 부모) → (꺾는 점, 나가고 들어가는 위치[, 선 이름 위치])
ROUTE = {
    (_S + 'CLOSING_REOPENING', _S + 'MONTHLY_CLOSING'): ([], 'exitX=0;exitY=0.5;entryX=1;entryY=0.5;'),
    (_S + 'FREIGHT_COST_ALLOCATION', _S + 'REVENUE_LEDGER'): ([], 'exitX=1;exitY=0.5;entryX=0;entryY=0.5;'),
    (_S + 'REVENUE_LEDGER', _S + 'REVENUE_LEDGER'): ([(490, -40), (430, -40), (430, 12)], 'exitX=0.12;exitY=0;entryX=0;entryY=0.2;', (-0.2, -12)),
    (_S + 'REVENUE_LEDGER', 'PRD_BRAND'): ([], 'exitX=1;exitY=0.5;entryX=0;entryY=0.5;'),
    (_S + 'REVENUE_LEDGER', _S + 'AFFILIATE'): ([], 'exitX=0.5;exitY=1;entryX=0.5;entryY=0;'),
    (_S + 'AFFILIATE_PAYOUT', _S + 'AFFILIATE'): ([], 'exitX=1;exitY=0.5;entryX=0;entryY=0.5;'),
    (_S + 'MONTHLY_REVENUE', 'PRD_BRAND'): ([], 'exitX=0.5;exitY=0;entryX=0.5;entryY=1;'),
    (_S + 'JOURNAL_SUMMARY', 'PRD_BRAND'): ([], 'exitX=0;exitY=0.5;entryX=1;entryY=0.5;'),
    (_S + 'JOURNAL_SUMMARY', _S + 'MONTHLY_CLOSING'): ([], 'exitX=0.5;exitY=1;entryX=0.5;entryY=0;'),
    (_S + 'PG_FEE_CONTRACT', 'SYS_EXTERNAL_VENDOR'): ([], 'exitX=1;exitY=0.5;entryX=0;entryY=0.5;'),
    (_S + 'PG_TRANSACTION', _S + 'PG_FEE_CONTRACT'): ([], 'exitX=0.35;exitY=0;entryX=0.35;entryY=1;'),
    (_S + 'PG_TRANSACTION', _S + 'PG_PAYOUT'): ([], 'exitX=0.35;exitY=1;entryX=0.35;entryY=0;'),
    (_S + 'PG_TRANSACTION', _S + 'EXTERNAL_FILE'): ([], 'exitX=1;exitY=0.6;entryX=0;entryY=0.6;', (-0.1, -10)),
    (_S + 'PG_TRANSACTION', 'SYS_EXTERNAL_VENDOR'): ([(280, 530), (640, 530)], 'exitX=0.82;exitY=0;entryX=0.12;entryY=1;'),
    (_S + 'PG_PAYOUT', 'SYS_EXTERNAL_VENDOR'): ([(480, 849), (480, 490), (680, 490)], 'exitX=1;exitY=0.5;entryX=0.24;entryY=1;', (-0.75, -10)),
    (_S + 'EXTERNAL_FILE', 'SYS_EXTERNAL_VENDOR'): ([], 'exitX=0.5;exitY=0;entryX=0.5;entryY=1;'),
    (_S + 'RECONCILIATION_RUN', 'SYS_EXTERNAL_VENDOR'): ([(1170, 560), (880, 560)], 'exitX=0.15;exitY=0;entryX=0.82;entryY=1;'),
    (_S + 'RECONCILIATION_RUN', _S + 'EXTERNAL_FILE'): ([], 'exitX=0;exitY=0.6;entryX=1;entryY=0.6;'),
    (_S + 'EXTERNAL_FILE_LINE', _S + 'EXTERNAL_FILE'): ([(1060, 440), (1060, 625)], 'exitX=0;exitY=0.7;entryX=1;entryY=0.25;', (-0.5, 0)),
    (_S + 'BANK_TRANSACTION', _S + 'EXTERNAL_FILE'): ([], 'exitX=0.5;exitY=0;entryX=0.5;entryY=1;'),
    (_S + 'RECONCILIATION_DIFFERENCE', _S + 'RECONCILIATION_RUN'): ([], 'exitX=0.5;exitY=0;entryX=0.5;entryY=1;'),
    (_S + 'ADJUSTMENT_LEDGER', _S + 'RECONCILIATION_DIFFERENCE'): ([], 'exitX=0.5;exitY=0;entryX=0.5;entryY=1;'),
    (_S + 'ADJUSTMENT_REQUEST', _S + 'RECONCILIATION_DIFFERENCE'): ([(1540, 1258), (1540, 865)], 'exitX=1;exitY=0.5;entryX=1;entryY=0.8;', (0, 12)),
    (_S + 'ADJUSTMENT_LEDGER', _S + 'ADJUSTMENT_LEDGER'): ([(1160, 1120), (1290, 1120)], 'exitX=0.1;exitY=1;entryX=0.5;entryY=1;', (0, 12)),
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
        nid[0] += 1; return f'stl{prefix}{nid[0]}'
    missing = (set(BY) | set(EXT)) - set(POS)
    assert not missing, missing
    cells.append(f'<mxCell id="stltitle" value="{esc("공급·정산 묶음 · 정산 (SCM_SETTLEMENT_) 관계 요약")}" style="text;html=1;fontSize=22;fontStyle=1;align=left;" vertex="1" parent="1"><mxGeometry x="0" y="-130" width="900" height="40" as="geometry"/></mxCell>')
    note = (f'생성: tools/pdfgen/erd/erd.py → stl/erd_stl.py ({TODAY}) · 정산 테이블 {len(BY)}개(모두 4차, 이름 후보, WC-14~WC-72, WC-269~WC-272) · 회색 점선 상자 = 다른 도메인 · 주문 상품·결제·운송장·SKU는 값 참조라 그리지 않음(WC-50 A) · 관리자 FK는 6개 테이블에 있어 그리지 않음 · '
            '매출 원장 왼쪽·손실 원장 아래 고리 = 처음 인식 행·처음 손실 행을 가리키는 자기 FK · 선 없는 상자는 값으로만 이어짐 · 선 이름 = FK 컬럼 · 실선 = 필수 FK, 점선 = NULL 허용 FK · 까마귀발 = N 쪽')
    cells.append(f'<mxCell id="stlnote" value="{esc(note)}" style="text;html=1;fontSize=11;align=left;verticalAlign=top;whiteSpace=wrap;fontColor=#555555;" vertex="1" parent="1"><mxGeometry x="0" y="-90" width="1000" height="56" as="geometry"/></mxCell>')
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
