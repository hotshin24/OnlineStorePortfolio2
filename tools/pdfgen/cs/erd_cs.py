# 고객센터(고객 지원 묶음 CLM) 관계 요약 ERD (컬럼 없이 테이블과 관계만, clm/erd_clm.py와 같은 구조, 2026-12-08 CL-43~CL-85). tools/pdfgen/erd/erd.py가 불러 mmd 파일과 draw.io 페이지를 만든다.
# 단일 출처: tools/pdfgen/cs/data.py. 주문 상태 이력·재고 보류 건·리뷰가 문의를 가리키는 칸(FK로 바꾸는 것은 각 도메인 넘김, CL-53 A)은 그리지 않고 설명 줄에 적는다.
# 복합 FK(주문 상품, 클레임, 스타일 컬러)는 제약 칸이 "복합 FK"라 아래 COMP로 따로 그린다. 관리자 FK가 여럿이면 선 이름을 "관리자 FK n개"로 줄인다.
import os, re, sys, html, importlib.util
from datetime import date

HERE = os.path.dirname(os.path.abspath(__file__))
TODAY = date.today().isoformat()

def _load(name, path):
    spec = importlib.util.spec_from_file_location(name, path)
    m = importlib.util.module_from_spec(spec); spec.loader.exec_module(m); return m

O = _load('cs_data_for_erd', os.path.join(HERE, 'data.py'))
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
ONE = set()
COMP = [('CLM_INQUIRY', 'ORDER_ID, ORDER_ITEM_ID', 'ORD_ORDER_ITEM', False), ('CLM_INQUIRY', 'CLAIM_ID, ORDER_ID', 'CLM_CLAIM', False),
        ('CLM_PRODUCT_QNA', 'STYLE_ID, STYLE_COLOR_ID', 'PRD_STYLE_COLOR', False)]  # 복합 FK (CL-51 A, CL-48 A)
RELS += COMP
EXT = sorted({r[2] for r in RELS if r[2] not in BY})
DOM = {'SYS': '운영 기반 묶음', 'ORD': '주문 도메인', 'MBR': '회원 도메인', 'PRD': '상품 도메인', 'PRM': '마케팅·전시 묶음 (리뷰)', 'CLM': '고객 지원 묶음 (클레임)'}
def ext_note(n): return DOM[n.split('_')[0]]
def short_ko(n): return BY[n]['ko'].split(' (')[0]
def esc(s): return html.escape(s, quote=True)

def mmd_summary():
    L = ['---', 'title: 고객 지원 묶음 · 고객센터 (CLM_) 관계 요약', '---',
         f'%% 생성: tools/pdfgen/erd/erd.py → tools/pdfgen/cs/erd_cs.py ({TODAY}). 컬럼 없이 테이블과 관계만 그렸다. 고객센터 테이블 {len(BY)}개(모두 2차, 이름 후보, CL-43~CL-85). 다른 도메인 상자는 고객센터 FK가 가리키는 테이블이다. 주문 상태 이력·재고 보류 건·리뷰가 문의를 가리키는 칸(FK 전환은 각 도메인 넘김, CL-53 A)은 그리지 않았다.',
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
    'MBR_MEMBER': (0, 0, SW, SH), 'ORD_ORDER': (380, 0, SW, SH), 'ORD_ORDER_ITEM': (760, 0, SW, SH), 'CLM_CLAIM': (1140, 0, SW, SH),
    'SYS_EXTERNAL_VENDOR': (0, 260, SW, SH), 'CLM_INQUIRY': (480, 260, SW, SH), 'PRM_REVIEW': (1140, 200, SW, SH), 'PRD_STYLE': (1140, 380, SW, SH),
    'SYS_ADMIN_USER': (0, 520, SW, SH), 'CLM_INQUIRY_MESSAGE': (480, 520, SW, SH), 'PRD_STYLE_COLOR': (1540, 520, SW, SH),
    'CLM_FAQ': (0, 780, SW, SH), 'CLM_INQUIRY_ATTACHMENT': (480, 780, SW, SH), 'CLM_PRODUCT_QNA': (1140, 640, SW, SH), 'PRD_SKU': (1540, 760, SW, SH),
    'CLM_ANSWER_TEMPLATE': (0, 960, SW, SH), 'CLM_POLICY_DOCUMENT': (480, 960, SW, SH),
}
# (자식, 부모) → (꺾는 점, 나가고 들어가는 위치[, 선 이름 위치])
ROUTE = {
    ('CLM_INQUIRY', 'CLM_INQUIRY'): ([(500, 230), (440, 230), (440, 270)], 'exitX=0.07;exitY=0;entryX=0;entryY=0.15;', (-0.6, -12)),
    ('CLM_INQUIRY', 'MBR_MEMBER'): ([(530, 140), (150, 140)], 'exitX=0.17;exitY=0;entryX=0.5;entryY=1;', (0.3, -10)),
    ('CLM_INQUIRY', 'ORD_ORDER'): ([(600, 170), (530, 170)], 'exitX=0.4;exitY=0;entryX=0.5;entryY=1;'),
    ('CLM_INQUIRY', 'ORD_ORDER_ITEM'): ([(680, 170), (910, 170)], 'exitX=0.67;exitY=0;entryX=0.5;entryY=1;'),
    ('CLM_INQUIRY', 'CLM_CLAIM'): ([(750, 110), (1290, 110)], 'exitX=0.9;exitY=0;entryX=0.5;entryY=1;', (0.6, -10)),
    ('CLM_INQUIRY', 'PRM_REVIEW'): ([], 'exitX=1;exitY=0.2;entryX=0;entryY=0.7;'),
    ('CLM_INQUIRY', 'PRD_STYLE'): ([], 'exitX=1;exitY=0.8;entryX=0;entryY=0.3;'),
    ('CLM_INQUIRY', 'SYS_EXTERNAL_VENDOR'): ([], 'exitX=0;exitY=0.5;entryX=1;entryY=0.5;'),
    ('CLM_INQUIRY', 'SYS_ADMIN_USER'): ([(420, 305), (420, 535)], 'exitX=0;exitY=0.8;entryX=1;entryY=0.25;', (0, -10)),
    ('CLM_INQUIRY_MESSAGE', 'CLM_INQUIRY'): ([], 'exitX=0.5;exitY=0;entryX=0.5;entryY=1;'),
    ('CLM_INQUIRY_MESSAGE', 'SYS_ADMIN_USER'): ([], 'exitX=0;exitY=0.6;entryX=1;entryY=0.6;'),
    ('CLM_INQUIRY_ATTACHMENT', 'CLM_INQUIRY_MESSAGE'): ([], 'exitX=0.5;exitY=0;entryX=0.5;entryY=1;'),
    ('CLM_PRODUCT_QNA', 'PRD_STYLE'): ([], 'exitX=0.5;exitY=0;entryX=0.5;entryY=1;'),
    ('CLM_PRODUCT_QNA', 'PRD_STYLE_COLOR'): ([(1500, 655), (1500, 549)], 'exitX=1;exitY=0.25;entryX=0;entryY=0.5;'),
    ('CLM_PRODUCT_QNA', 'PRD_SKU'): ([(1500, 685), (1500, 789)], 'exitX=1;exitY=0.75;entryX=0;entryY=0.5;'),
    ('CLM_PRODUCT_QNA', 'MBR_MEMBER'): ([(1100, 669), (1100, 160), (60, 160)], 'exitX=0;exitY=0.5;entryX=0.2;entryY=1;', (0.8, -10)),
    ('CLM_PRODUCT_QNA', 'SYS_ADMIN_USER'): ([(1290, 900), (380, 900), (380, 570)], 'exitX=0.5;exitY=1;entryX=1;entryY=0.85;', (-0.4, -10)),
    ('CLM_FAQ', 'SYS_ADMIN_USER'): ([], 'exitX=0.5;exitY=0;entryX=0.5;entryY=1;'),
    ('CLM_ANSWER_TEMPLATE', 'SYS_ADMIN_USER'): ([(330, 989), (330, 560)], 'exitX=1;exitY=0.5;entryX=1;entryY=0.7;'),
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
        nid[0] += 1; return f'cs{prefix}{nid[0]}'
    missing = (set(BY) | set(EXT)) - set(POS)
    assert not missing, missing
    cells.append(f'<mxCell id="cstitle" value="{esc("고객 지원 묶음 · 고객센터 (CLM_) 관계 요약")}" style="text;html=1;fontSize=22;fontStyle=1;align=left;" vertex="1" parent="1"><mxGeometry x="0" y="-130" width="900" height="40" as="geometry"/></mxCell>')
    note = (f'생성: tools/pdfgen/erd/erd.py → cs/erd_cs.py ({TODAY}) · 고객센터 테이블 {len(BY)}개(모두 2차, 이름 후보, CL-43~CL-85) · 회색 점선 상자 = 다른 도메인 · 주문 상태 이력·재고 보류 건·리뷰가 문의를 가리키는 칸(FK 전환은 각 도메인 넘김, CL-53 A)은 그리지 않음 · '
            '문의 왼쪽 위 고리 = 재문의 원래 문의 자기 FK · 주문 상품·클레임·스타일 컬러 선 = 복합 FK · 선 이름 = FK 컬럼(관리자 FK는 개수) · 실선 = 필수 FK, 점선 = NULL 허용 FK · 까마귀발 = N 쪽')
    cells.append(f'<mxCell id="csnote" value="{esc(note)}" style="text;html=1;fontSize=11;align=left;verticalAlign=top;whiteSpace=wrap;fontColor=#555555;" vertex="1" parent="1"><mxGeometry x="0" y="-90" width="1000" height="56" as="geometry"/></mxCell>')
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
