# 프로모션(PRM) 도메인 관계 요약 ERD (컬럼 없이 테이블과 관계만, clm/erd_clm.py와 같은 구조, 2026-12-06 PM-1~PM-41). tools/pdfgen/erd/erd.py가 불러 mmd 파일과 draw.io 페이지를 만든다.
# 단일 출처: tools/pdfgen/prm/data.py. 주문·장바구니·회원 등급이 프로모션 테이블을 가리키는 FK(그 도메인 정의서 쪽, 2차)와 값 참조(클레임, 주문 사본)는 그리지 않고 설명 줄에 적는다.
# 사은품·대체 사은품 FK는 2026-12-12 PM-151 A로 창고 `SCM_FREEBIE_ITEM` FK가 되어 그린다. 관리자 FK가 여럿이면 선 이름을 "관리자 FK n개"로 줄인다.
import os, re, sys, html, importlib.util
from datetime import date

HERE = os.path.dirname(os.path.abspath(__file__))
TODAY = date.today().isoformat()

def _load(name, path):
    spec = importlib.util.spec_from_file_location(name, path)
    m = importlib.util.module_from_spec(spec); spec.loader.exec_module(m); return m

O = _load('prm_data_for_erd', os.path.join(HERE, 'data.py'))
GROUPS = O.TABLE_GROUPS
BY = {t['t']: t for t in O.T}
assert sorted(n for g, ns in GROUPS for n in ns) == sorted(BY)

def _fk(c):
    m = re.search(r'(?<!예정 )FK → `([A-Z_]+)`', c[6]); return m.group(1) if m else None
def _cols(t): return [c for g, x in t['cols'] for c in x]

_R = {}
for t in O.T:
    for c in _cols(t):
        p = _fk(c)
        if p:
            k = (t['t'], p); cols, req = _R.get(k, ([], False)); _R[k] = (cols + [c[0]], req or c[4] == 'N')
RELS = [(ch, (f'관리자 FK {len(cols)}개' if p == 'SYS_ADMIN_USER' else ', '.join(cols)), p, req) for (ch, p), (cols, req) in _R.items()]
RELS = [(ch, ('복합 FK (팩·연월·정책)' if p == 'PRM_COUPON_PACK_ITEM' else col), p, req) for ch, col, p, req in RELS]
ONE = {('PRM_DISCOUNT_POLICY_RULE', 'PRM_DISCOUNT_POLICY')}  # 정의와 적용 규칙은 1:1 (공유 PK, 제약 칸은 "복합 FK")
RELS += [('PRM_DISCOUNT_POLICY_RULE', 'DISCOUNT_POLICY_ID (1:1, 복합 FK)', 'PRM_DISCOUNT_POLICY', True)]
EXT = sorted({r[2] for r in RELS if r[2] not in BY})
DOM = {'SYS': '운영 기반 묶음', 'MBR': '회원 도메인', 'PRD': '상품 도메인', 'PRM': '전시 도메인', 'SCM': '공급·정산 묶음'}
def ext_note(n): return DOM[n.split('_')[0]]
def short_ko(n): return BY[n]['ko'].split(' (')[0]
def esc(s): return html.escape(s, quote=True)

def mmd_summary():
    L = ['---', 'title: 마케팅·전시 묶음 · 프로모션 (PRM_) 관계 요약', '---',
         f'%% 생성: tools/pdfgen/erd/erd.py → tools/pdfgen/prm/erd_prm.py ({TODAY}). 컬럼 없이 테이블과 관계만 그렸다. 프로모션 테이블 {len(BY)}개(모두 2차, 이름 후보, PM-1~PM-41). 다른 도메인 상자는 프로모션 FK가 가리키는 테이블이다. '
         '주문·장바구니·회원 등급이 프로모션 테이블을 가리키는 FK(2차, 그 도메인 쪽)와 값 참조(클레임, 주문 사본). 사은품·대체 사은품은 창고 `SCM_FREEBIE_ITEM` FK(PM-151 A). 할인 정책 → 기획전은 전시 설계 때 FK(PM-60 A).',
         '%% 표기: ||--o{ 필수 1:N, |o--o{ 선택(NULL 허용 FK) 1:N. 선 이름은 컬럼(같은 두 테이블 사이 FK는 쉼표로 함께, 관리자 FK는 개수)',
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
        L.append(f'    {p} {"||" if req else "|o"}--{"||" if (ch, p) in ONE else "o{"} {ch} : "{col}"')
    return '\n'.join(L) + '\n'

SW, SH = 300, 58
POS = {
    'PRD_STYLE_COLOR': (-340, 0, SW, SH), 'PRD_STYLE': (0, 0, SW, SH), 'PRD_CATEGORY': (340, 0, SW, SH), 'PRD_BRAND': (680, 0, SW, SH), 'PRD_SEASON': (1020, 0, SW, SH), 'MBR_GRADE': (1360, 0, SW, SH),
    'PRM_DISCOUNT_POLICY_TARGET': (510, 200, SW, SH), 'PRM_EXHIBITION': (0, 200, SW, SH),
    'PRM_CAMPAIGN': (0, 400, SW, SH), 'PRM_DISCOUNT_POLICY': (510, 400, SW, SH), 'SYS_ADMIN_USER': (1020, 400, SW, SH),
    'PRM_COUPON_PACK_ITEM': (0, 620, SW, SH), 'PRM_MEMBER_COUPON': (510, 620, SW, SH), 'MBR_MEMBER': (1020, 620, SW, SH),
    'PRM_COUPON_PACK': (0, 820, SW, SH), 'PRM_MEMBER_COUPON_HIST': (510, 820, SW, SH),
    'PRM_DISCOUNT_POLICY_RULE': (1420, 480, SW, SH), 'PRM_DISCOUNT_POLICY_BUDGET_LEDGER': (1860, 480, SW + 40, SH), 'PRM_DISCOUNT_POLICY_DAILY_STAT_CHANGE': (1860, 640, SW + 60, SH),
    'PRM_DISCOUNT_POLICY_DAILY_STAT': (1860, 60, SW + 20, SH), 'PRM_DISCOUNT_POLICY_APPROVAL_HIST': (1860, 200, SW + 40, SH),
    'SCM_FREEBIE_ITEM': (1420, 760, SW, SH),  # 사은품·대체 사은품 FK (PM-151 A, 2026-12-12)
}
# (자식, 부모) → (꺾는 점, 나가고 들어가는 위치[, 선 이름 위치])
ROUTE = {
    ('PRM_DISCOUNT_POLICY_TARGET', 'PRM_DISCOUNT_POLICY'): ([], 'exitX=0.5;exitY=1;entryX=0.5;entryY=0;'),
    ('PRM_DISCOUNT_POLICY_RULE', 'SCM_FREEBIE_ITEM'): ([], 'exitX=0.5;exitY=1;entryX=0.5;entryY=0;'),  # PM-151 A
    ('PRM_DISCOUNT_POLICY_RULE', 'PRM_DISCOUNT_POLICY'): ([(1380, 509), (1380, 590), (750, 590)], 'exitX=0;exitY=0.5;entryX=0.8;entryY=1;', (0.1, -8)),
    ('PRM_DISCOUNT_POLICY_BUDGET_LEDGER', 'PRM_DISCOUNT_POLICY_RULE'): ([], 'exitX=0;exitY=0.5;entryX=1;entryY=0.5;'),
    ('PRM_DISCOUNT_POLICY_DAILY_STAT_CHANGE', 'PRM_DISCOUNT_POLICY_RULE'): ([(1800, 669), (1800, 525)], 'exitX=0;exitY=0.5;entryX=1;entryY=0.78;', (-0.5, 0)),
    ('PRM_DISCOUNT_POLICY_BUDGET_LEDGER', 'SYS_ADMIN_USER'): ([(2030, 435)], 'exitX=0.5;exitY=0;entryX=1;entryY=0.6;', (0.4, 8)),
    ('PRM_DISCOUNT_POLICY_DAILY_STAT_CHANGE', 'SYS_ADMIN_USER'): ([(2260, 669), (2260, 412)], 'exitX=1;exitY=0.5;entryX=1;entryY=0.2;', (0.5, -8)),
    ('PRM_DISCOUNT_POLICY_APPROVAL_HIST', 'SYS_ADMIN_USER'): ([(1260, 249)], 'exitX=0;exitY=0.85;entryX=0.8;entryY=0;', (-0.5, 0)),
    ('PRM_DISCOUNT_POLICY_APPROVAL_HIST', 'PRM_DISCOUNT_POLICY'): ([(1910, 376), (735, 376)], 'exitX=0.15;exitY=1;entryX=0.75;entryY=0;', (-0.3, 0)),
    ('PRM_DISCOUNT_POLICY_DAILY_STAT', 'PRM_DISCOUNT_POLICY'): ([(1780, 89), (1780, 353), (690, 353)], 'exitX=0;exitY=0.5;entryX=0.6;entryY=0;', (-0.1, 0)),
    ('PRM_DISCOUNT_POLICY_TARGET', 'PRD_STYLE_COLOR'): ([(531, 170), (-190, 170)], 'exitX=0.07;exitY=0;entryX=0.5;entryY=1;', (0.3, 0)),
    ('PRM_DISCOUNT_POLICY_TARGET', 'PRD_STYLE'): ([(560, 130), (150, 130)], 'exitX=0.17;exitY=0;entryX=0.5;entryY=1;'),
    ('PRM_DISCOUNT_POLICY_TARGET', 'PRD_CATEGORY'): ([(600, 110), (490, 110)], 'exitX=0.3;exitY=0;entryX=0.5;entryY=1;'),
    ('PRM_DISCOUNT_POLICY_TARGET', 'PRD_BRAND'): ([], 'exitX=0.5;exitY=0;entryX=0.3;entryY=1;'),
    ('PRM_DISCOUNT_POLICY_TARGET', 'PRD_SEASON'): ([(720, 150), (1170, 150)], 'exitX=0.7;exitY=0;entryX=0.5;entryY=1;'),
    ('PRM_DISCOUNT_POLICY_TARGET', 'MBR_GRADE'): ([(1510, 229)], 'exitX=1;exitY=0.5;entryX=0.5;entryY=1;'),
    ('PRM_DISCOUNT_POLICY', 'PRM_CAMPAIGN'): ([], 'exitX=0;exitY=0.5;entryX=1;entryY=0.5;'),
    ('PRM_DISCOUNT_POLICY', 'PRM_EXHIBITION'): ([(530, 229)], 'exitX=0.07;exitY=0;entryX=1;entryY=0.5;', (0.3, 0)),
    ('PRM_DISCOUNT_POLICY', 'SYS_ADMIN_USER'): ([], 'exitX=1;exitY=0.5;entryX=0;entryY=0.5;'),
    ('PRM_CAMPAIGN', 'SYS_ADMIN_USER'): ([(150, 330), (1170, 330)], 'exitX=0.5;exitY=0;entryX=0.5;entryY=0;', (0.5, -10)),
    ('PRM_MEMBER_COUPON', 'PRM_DISCOUNT_POLICY'): ([], 'exitX=0.5;exitY=0;entryX=0.5;entryY=1;'),
    ('PRM_MEMBER_COUPON', 'MBR_MEMBER'): ([], 'exitX=1;exitY=0.5;entryX=0;entryY=0.5;'),
    ('PRM_MEMBER_COUPON', 'SYS_ADMIN_USER'): ([(1100, 634)], 'exitX=1;exitY=0.25;entryX=0.27;entryY=1;', (0.6, 0)),
    ('PRM_MEMBER_COUPON', 'PRM_COUPON_PACK_ITEM'): ([], 'exitX=0;exitY=0.5;entryX=1;entryY=0.5;'),
    ('PRM_COUPON_PACK_ITEM', 'PRM_COUPON_PACK'): ([], 'exitX=0.5;exitY=1;entryX=0.5;entryY=0;'),
    ('PRM_COUPON_PACK_ITEM', 'PRM_DISCOUNT_POLICY'): ([(240, 540), (560, 540)], 'exitX=0.8;exitY=0;entryX=0.17;entryY=1;'),
    ('PRM_MEMBER_COUPON_HIST', 'PRM_MEMBER_COUPON'): ([], 'exitX=0.5;exitY=0;entryX=0.5;entryY=1;'),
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
        nid[0] += 1; return f'pm{prefix}{nid[0]}'
    missing = (set(BY) | set(EXT)) - set(POS)
    assert not missing, missing
    cells.append(f'<mxCell id="pmtitle" value="{esc("마케팅·전시 묶음 · 프로모션 (PRM_) 관계 요약")}" style="text;html=1;fontSize=22;fontStyle=1;align=left;" vertex="1" parent="1"><mxGeometry x="0" y="-130" width="900" height="40" as="geometry"/></mxCell>')
    note = (f'생성: tools/pdfgen/erd/erd.py → prm/erd_prm.py ({TODAY}) · 프로모션 테이블 {len(BY)}개(모두 2차, 이름 후보, PM-1~PM-41) · 회색 점선 상자 = 다른 도메인 · '
            '주문 상품 상세·주문·장바구니·회원 등급이 할인 정책·회원 쿠폰·쿠폰팩을 가리키는 FK(2차, 그 도메인 쪽)와 값 참조(클레임, 주문 사본), 사은품·대체 사은품 FK는 창고 품목 마스터(PM-151 A) · 할인 정책 → 기획전 FK는 PM-60 A · '
            '회원 쿠폰 → 쿠폰팩 월별 구성은 복합 FK · 선 이름 = FK 컬럼(관리자 FK는 개수) · 실선 = 필수 FK, 점선 = NULL 허용 FK · 까마귀발 = N 쪽')
    cells.append(f'<mxCell id="pmnote" value="{esc(note)}" style="text;html=1;fontSize=11;align=left;verticalAlign=top;whiteSpace=wrap;fontColor=#555555;" vertex="1" parent="1"><mxGeometry x="0" y="-90" width="1500" height="56" as="geometry"/></mxCell>')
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
        cells.append(f'<mxCell id="{new("e")}" value="{esc(col)}" style="endArrow={end};startArrow={"ERmandOne" if (ch, p) in ONE else "ERmany"};{base}strokeColor=#666666;{st}{extra}" edge="1" parent="1" source="{vid[ch]}" target="{vid[p]}"><mxGeometry relative="1"{lab} as="geometry">{pt}</mxGeometry></mxCell>')
    return cells
