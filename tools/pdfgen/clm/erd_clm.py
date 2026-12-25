# 클레임(CLM) 도메인 관계 요약 ERD (컬럼 없이 테이블과 관계만, bat/erd_bat.py와 같은 구조, 2026-12-06 CL-1~CL-42). tools/pdfgen/erd/erd.py가 불러 mmd 파일과 draw.io 페이지를 만든다.
# 단일 출처: tools/pdfgen/clm/data.py. 배송·주문·재고가 클레임 ID를 값으로 가리키는 것(FK 없음, CL-39 A)과 결제 환불 요청·추가 결제의 FK(결제 정의서 쪽, 2차, CL-38 A)는 그리지 않고 설명 줄에 적는다.
# 상태 이력 정정 복합 자기 FK(CL-10 A)는 제약 칸이 "복합 FK"라 아래 SELF로 따로 그린다. 관리자 FK가 여럿이면 선 이름을 "관리자 FK n개"로 줄인다.
import os, re, sys, html, importlib.util
from datetime import date

HERE = os.path.dirname(os.path.abspath(__file__))
TODAY = date.today().isoformat()

def _load(name, path):
    spec = importlib.util.spec_from_file_location(name, path)
    m = importlib.util.module_from_spec(spec); spec.loader.exec_module(m); return m

O = _load('clm_data_for_erd', os.path.join(HERE, 'data.py'))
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
        if p:
            k = (t['t'], p); cols, req = _R.get(k, ([], False)); _R[k] = (cols + [c[0]], req or c[4] == 'N')
RELS = [(ch, (f'관리자 FK {len(cols)}개' if p == 'SYS_ADMIN_USER' else ', '.join(cols)), p, req) for (ch, p), (cols, req) in _R.items()]
ONE = {('CLM_CLAIM_SETTLEMENT', 'CLM_CLAIM')}  # 1:1 공유 PK (CL-41 A)
SELF = [('CLM_CLAIM_STATUS_HIST', 'CORRECTED_STATUS_HIST_ID, CLAIM_ID', 'CLM_CLAIM_STATUS_HIST', False)]  # 정정 복합 자기 FK (같은 클레임만, CL-10 A)
RELS += SELF
EXT = sorted({r[2] for r in RELS if r[2] not in BY})
DOM = {'DLV': '배송 도메인', 'PAY': '결제', 'SYS': '운영 기반 묶음', 'ORD': '주문 도메인', 'MBR': '회원 도메인', 'PRD': '상품 도메인'}
def ext_note(n): return DOM[n.split('_')[0]]
def short_ko(n): return BY[n]['ko'].split(' (')[0]
def esc(s): return html.escape(s, quote=True)

def mmd_summary():
    L = ['---', 'title: 고객 지원 묶음 · 클레임 (CLM_) 관계 요약', '---',
         f'%% 생성: tools/pdfgen/erd/erd.py → tools/pdfgen/clm/erd_clm.py ({TODAY}). 컬럼 없이 테이블과 관계만 그렸다. 클레임 테이블 {len(BY)}개(모두 1차, 이름 확정, CL-1~CL-42). 다른 도메인 상자는 클레임 FK가 가리키는 테이블이다. 배송·주문·재고가 클레임 ID를 값으로 가리키는 것(FK 없음)과 결제의 클레임 FK(2차)는 그리지 않았다.',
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

SW, SH = 300, 58
POS = {
    'MBR_MEMBER': (0, 0, SW, SH), 'ORD_ORDER': (380, 0, SW, SH), 'SYS_EXTERNAL_VENDOR': (820, 0, SW, SH),
    'CLM_CLAIM_SETTLEMENT': (0, 230, SW, SH), 'CLM_CLAIM': (380, 230, SW, SH), 'SYS_ADMIN_USER': (820, 230, SW, SH),
    'CLM_CLAIM_STATUS_HIST': (0, 470, SW, SH), 'CLM_CLAIM_ITEM': (380, 470, SW, SH), 'ORD_ORDER_ITEM': (820, 400, SW, SH),
    'PRD_SKU': (820, 560, SW, SH), 'CLM_POST_SALE_REFUND_DETAIL': (380, 740, SW, SH), 'PAY_REFUND_REQUEST': (0, 740, SW, SH), 'DLV_SHIPMENT_WAYBILL_ITEM': (820, 900, SW, SH),
}
# (자식, 부모) → (꺾는 점, 나가고 들어가는 위치[, 선 이름 위치])
ROUTE = {
    ('CLM_POST_SALE_REFUND_DETAIL', 'DLV_SHIPMENT_WAYBILL_ITEM'): ([(660, 929)], 'exitX=0.93;exitY=1;entryX=0;entryY=0.5;'),
    ('CLM_POST_SALE_REFUND_DETAIL', 'CLM_CLAIM_ITEM'): ([], 'exitX=0.5;exitY=0;entryX=0.5;entryY=1;'),
    ('CLM_POST_SALE_REFUND_DETAIL', 'PAY_REFUND_REQUEST'): ([], 'exitX=0;exitY=0.5;entryX=1;entryY=0.5;'),
    ('CLM_POST_SALE_REFUND_DETAIL', 'ORD_ORDER_ITEM'): ([(1180, 755), (1180, 429)], 'exitX=1;exitY=0.25;entryX=1;entryY=0.5;'),
    ('CLM_POST_SALE_REFUND_DETAIL', 'SYS_ADMIN_USER'): ([(1240, 784), (1240, 259)], 'exitX=1;exitY=0.75;entryX=1;entryY=0.5;'),
    ('CLM_POST_SALE_REFUND_DETAIL', 'CLM_POST_SALE_REFUND_DETAIL'): ([(440, 850), (620, 850)], 'exitX=0.2;exitY=1;entryX=0.8;entryY=1;', (0, 14)),
    ('CLM_CLAIM', 'ORD_ORDER'): ([], 'exitX=0.5;exitY=0;entryX=0.5;entryY=1;'),
    ('CLM_CLAIM', 'MBR_MEMBER'): ([(440, 140), (150, 140)], 'exitX=0.2;exitY=0;entryX=0.5;entryY=1;', (0.3, -10)),
    ('CLM_CLAIM', 'SYS_EXTERNAL_VENDOR'): ([(970, 140)], 'exitX=1;exitY=0.2;entryX=0.5;entryY=1;'),
    ('CLM_CLAIM', 'SYS_ADMIN_USER'): ([], 'exitX=1;exitY=0.7;entryX=0;entryY=0.7;'),
    ('CLM_CLAIM', 'CLM_CLAIM'): ([(395, 190), (330, 190), (330, 239)], 'exitX=0.05;exitY=0;entryX=0;entryY=0.15;', (-0.6, -12)),
    ('CLM_CLAIM_SETTLEMENT', 'CLM_CLAIM'): ([], 'exitX=1;exitY=0.5;entryX=0;entryY=0.5;'),
    ('CLM_CLAIM_ITEM', 'CLM_CLAIM'): ([], 'exitX=0.5;exitY=0;entryX=0.5;entryY=1;'),
    ('CLM_CLAIM_ITEM', 'SYS_ADMIN_USER'): ([(760, 485), (760, 276)], 'exitX=1;exitY=0.25;entryX=0;entryY=0.8;', (0, 10)),
    ('CLM_CLAIM_ITEM', 'ORD_ORDER_ITEM'): ([(790, 499), (790, 429)], 'exitX=1;exitY=0.5;entryX=0;entryY=0.5;'),
    ('CLM_CLAIM_ITEM', 'PRD_SKU'): ([(790, 514), (790, 589)], 'exitX=1;exitY=0.75;entryX=0;entryY=0.5;'),
    ('CLM_CLAIM_STATUS_HIST', 'CLM_CLAIM'): ([(150, 380), (420, 380)], 'exitX=0.5;exitY=0;entryX=0.1;entryY=1;'),
    ('CLM_CLAIM_STATUS_HIST', 'CLM_CLAIM_ITEM'): ([], 'exitX=1;exitY=0.5;entryX=0;entryY=0.5;'),
    ('CLM_CLAIM_STATUS_HIST', 'CLM_CLAIM_STATUS_HIST'): ([(60, 580), (240, 580)], 'exitX=0.2;exitY=1;entryX=0.8;entryY=1;', (0, 14)),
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
        nid[0] += 1; return f'cl{prefix}{nid[0]}'
    missing = (set(BY) | set(EXT)) - set(POS)
    assert not missing, missing
    cells.append(f'<mxCell id="cltitle" value="{esc("고객 지원 묶음 · 클레임 (CLM_) 관계 요약")}" style="text;html=1;fontSize=22;fontStyle=1;align=left;" vertex="1" parent="1"><mxGeometry x="0" y="-130" width="900" height="40" as="geometry"/></mxCell>')
    note = (f'생성: tools/pdfgen/erd/erd.py → clm/erd_clm.py ({TODAY}) · 클레임 테이블 {len(BY)}개(모두 1차, 이름 확정, CL-1~CL-42) · 회색 점선 상자 = 다른 도메인 · 배송·주문·재고가 클레임 ID를 값으로 가리키는 것(FK 없음)과 결제 환불 요청·추가 결제의 클레임 FK(2차, 결제 쪽)는 그리지 않음 · '
            '클레임 왼쪽 위 고리 = 교환·수선 전환 원래 클레임 자기 FK, 상태 이력 아래 고리 = 정정 복합 자기 FK · 정산 상세는 1:1 공유 PK · 선 이름 = FK 컬럼(관리자 FK는 개수) · 실선 = 필수 FK, 점선 = NULL 허용 FK · 까마귀발 = N 쪽')
    cells.append(f'<mxCell id="clnote" value="{esc(note)}" style="text;html=1;fontSize=11;align=left;verticalAlign=top;whiteSpace=wrap;fontColor=#555555;" vertex="1" parent="1"><mxGeometry x="0" y="-90" width="1000" height="56" as="geometry"/></mxCell>')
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
        sa = 'ERmandOne' if (ch, p) in ONE else 'ERmany'
        st = '' if req else 'dashed=1;'
        pt, extra, lab = pts(ch, p)
        cells.append(f'<mxCell id="{new("e")}" value="{esc(col)}" style="endArrow={end};startArrow={sa};{base}strokeColor=#666666;{st}{extra}" edge="1" parent="1" source="{vid[ch]}" target="{vid[p]}"><mxGeometry relative="1"{lab} as="geometry">{pt}</mxGeometry></mxCell>')
    return cells
