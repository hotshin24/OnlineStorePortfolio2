# 주문 도메인 관계 요약 ERD (컬럼 없이 테이블과 관계만). tools/pdfgen/erd/erd.py가 불러 mmd 파일과 draw.io 페이지를 만든다.
# 단일 출처: tools/pdfgen/ord/data.py (주문 테이블·FK). FK가 아직 없는 다른 도메인 참조 컬럼은 REF로 따로 적는다.
import os, re, html, importlib.util
from datetime import date

HERE = os.path.dirname(os.path.abspath(__file__))
TODAY = date.today().isoformat()

def _load(name, path):
    spec = importlib.util.spec_from_file_location(name, path)
    m = importlib.util.module_from_spec(spec); spec.loader.exec_module(m); return m

O = _load('ord_data_for_erd', os.path.join(HERE, 'data.py'))
GROUPS = O.TABLE_GROUPS
BY = {t['t']: t for t in O.T}
assert sorted(n for g, ns in GROUPS for n in ns) == sorted(BY)

def _fk(c):
    m = re.search(r'FK → `([A-Z_]+)`', c[6]); return m.group(1) if m else None
def _cols(t): return [c for g, x in t['cols'] for c in x]

# 관계: (자식, FK 컬럼, 부모, 필수 여부, 1:1 여부)
RELS = []
for t in O.T:
    pks = [c[0] for c in _cols(t) if re.search(r'(^|, *)PK\b', c[6])]
    for c in _cols(t):
        p = _fk(c)
        if p: RELS.append((t['t'], c[0], p, c[4] == 'N', pks == [c[0]]))  # 1:1은 PK가 그 FK 컬럼 하나뿐일 때만 (공유 PK)
# 1:1 중 자식 행이 모든 부모에 반드시 있는 것: 주문 상세는 모든 주문에 1행 (OC-130 B). DB가 강제하지 않고 애플리케이션 검사 + 매일 검증 (OC-131 A). 양 끝을 ||로 그린다 (OC-226 A)
MAND_ONE = {('ORD_ORDER_DETAIL', 'ORDER_ID'), ('ORD_ORDER_ITEM_DETAIL', 'ORDER_ITEM_ID')}  # 주문 상품 상세는 모든 주문 상품에 1행 (OC-231 A)
# 값 참조 (FK를 두지 않기로 정한 것): (자식, 컬럼, 대상 후보). 상태 이력의 원인 컬럼은 FK 없는 값 참조라 그리지 않는다 (OC-163 A)
REF = [('ORD_ORDER_ITEM', 'STYLE_DISPLAY_CONTENT_HIST_ID', 'PRD_STYLE_DISPLAY_CONTENT_HIST'),
       # 사은품 (OC-139 A)은 2026-12-12 OC-358 A로 FK(`SCM_FREEBIE_ITEM`, 제약 2차)가 되어 RELS로 그린다. 쿠폰·프로모션 칸 7개는 OC-343 A로 FK(제약 2차)가 되어 RELS로 그린다 (2026-12-06)
       ('ORD_ORDER_ITEM', 'DISPLAY_CONTENT_ID', 'PRM_DISPLAY_CONTENT')]
# 장바구니 기획전·콘텐츠는 OC-352 A로 FK가 되어 RELS로 그린다. 주문 상품 기획전 ID는 값 참조 + 번호 사본(OC-351 A)이라 그리지 않는다(콘텐츠 참조 선 하나로 대표). AFFILIATE_ID(소속 SYS / STL 미정)는 대상 도메인이 정해지면 넣는다 (OC-36 B)
for ch, col, p in REF:
    assert any(c[0] == col for c in _cols(BY[ch])), (ch, col)
EXT = sorted({r[2] for r in RELS if r[2] not in BY} | {r[2] for r in REF})
CONFIRMED_EXT = {'MBR_MEMBER', 'MBR_LEGAL_GUARDIAN_CONSENT', 'MBR_EMPLOYEE_ANNUAL_DISCOUNT_LIMIT'}
DOM = {'MBR': '회원 도메인', 'PRD': '상품 도메인', 'INV': '재고 도메인', 'CLM': '고객 지원 묶음', 'SCM': '공급·정산 묶음', 'PRM': '마케팅·전시 묶음', 'SYS': '운영 기반 묶음'}
import os as _npo, sys as _nps; _nps.path.insert(0, _npo.path.join(_npo.path.dirname(_npo.path.abspath(__file__)), '..', 'util')); from phase_plan import name_note as _nn  # 이름 후보 표시
def ext_note(n): return DOM[n.split('_')[0]] + _nn(n)

def short_ko(n): return BY[n]['ko'].split(' (')[0]
def esc(s): return html.escape(s, quote=True)

def mmd_summary():
    L = ['---', 'title: 주문 도메인 (ORD) 관계 요약', '---',
         f'%% 생성: tools/pdfgen/erd/erd.py → tools/pdfgen/ord/erd_ord.py ({TODAY}). 컬럼 없이 테이블과 관계만 그렸다. 1차 테이블 이름은 확정(공통 명명 정책), 2~4차는 후보',
         '%% 표기: ||--o{ 필수 1:N, |o--o{ 선택(NULL 허용 FK) 1:N, ||--o| 1:1(공유 PK, 자식 행은 있을 수도 없을 수도. 회원·비회원 주문 상세는 주문마다 둘 중 하나, OC-229 A), ||--|| 1:1(공유 PK, 모든 부모에 자식 1행(주문 상세, 주문 상품 상세), 애플리케이션 검사), |o..o{ 값 참조(FK를 두지 않기로 정한 것). 선 이름은 컬럼',
         '%% 다른 도메인 상자: 회원, 상품·관리자·창고·프로모션·전시',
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
        L.append(f'    {p} {"||" if req else "|o"}--{("||" if (ch, col) in MAND_ONE else "o|") if one else "o{"} {ch} : "{col}"')
    L.append('    %% ---- 값 참조 (FK 없음)')
    for ch, col, p in REF:
        L.append(f'    {p} |o..o{{ {ch} : "{col} (값 참조)"')
    return '\n'.join(L) + '\n'

SW, SH = 320, 58
GRP_COLOR = ['#dae8fc|#6c8ebf', '#d5e8d4|#82b366', '#fff2cc|#d6b656', '#e1d5e7|#9673a6']
POS = {
    'ORD_ORDER': (1000, 500, 360, 90), 'ORD_ORDER_ITEM': (1000, 820, 360, 90),
    'ORD_ORDER_SUPPLEMENT': (1000, 340, 360, SH), 'ORD_ORDER_DETAIL': (660, 660, SW, SH),
    'ORD_MEMBER_ORDER_DETAIL': (1560, 500, SW, SH), 'ORD_GUEST_ORDER_DETAIL': (1560, 340, SW, SH),  # OC-228 C
    'SYS_ADMIN_USER': (660, 440, SW, SH),
    'ORD_GUEST_LOOKUP_ATTEMPT_LOG': (1560, 160, SW, SH), 'ORD_ORDER_RECORD': (1560, 660, SW, SH),
    'ORD_ORDER_ITEM_STATUS_HIST': (1560, 1000, SW, SH), 'ORD_ORDER_ITEM_DETAIL': (1560, 830, SW, SH),  # OC-231 A
    'ORD_CART': (-260, 760, SW, SH),
    'MBR_LEGAL_GUARDIAN_CONSENT': (300, 360, SW, SH), 'MBR_MEMBER': (300, 520, SW, SH),
    'PRD_STYLE': (300, 820, SW, SH), 'PRD_SKU': (300, 1000, SW, SH), 'PRD_PRICE_HIST': (300, 1140, SW, SH), 'PRD_STYLE_DISPLAY_CONTENT_HIST': (300, 1280, SW, SH), 'PRM_DISPLAY_CONTENT': (1000, 1440, SW, SH), 'PRM_EXHIBITION': (660, 1700, SW, SH),  # 장바구니 FK (OC-352 A)
    'CLM_INQUIRY': (2180, 1100, SW, SH),  # 상태 이력·처리 기록 문의 FK (OC-354 A, OC-355 A)
    'SCM_SETTLEMENT_AFFILIATE': (1560, 1160, SW, SH),  # 장바구니·주문 상품 제휴처 FK (OC-360 A)
   
    'SCM_FREEBIE_ITEM': (1020, 236, SW, SH), 'INV_FREEBIE_STOCK': (1380, 236, SW, SH),  # 사은품 현재고 FK (OC-362 A)
    'PRM_DISCOUNT_POLICY': (2180, 600, SW, SH),
    'MBR_EMPLOYEE_ANNUAL_DISCOUNT_LIMIT': (2180, 760, SW, SH), 'PRM_MEMBER_COUPON': (2180, 900, SW, SH),
    'MBR_CONSENT': (2180, 360, SW, SH), 'MBR_GRADE': (2180, 460, SW, SH),  # 회원 주문 상세 FK (OC-261 A, OC-268 A)
}
# 꺾는 선: (자식, 부모) → (꺾는 점, 나가고 들어가는 위치). 장바구니의 FK 미정 참조 2개는 그림 아래로 돌려 다른 상자·선을 지나지 않게 한다.
ROUTE = {
    ('ORD_ORDER_SUPPLEMENT', 'INV_FREEBIE_STOCK'): ([(1240, 300), (1540, 300)], 'exitX=0.667;exitY=0;entryX=0.5;entryY=1;'),  # 사은품 현재고 FK (OC-362 A): 프로모션 선(x 0.833)과 다른 자리로 나감
    ('ORD_ORDER_SUPPLEMENT', 'PRM_DISCOUNT_POLICY'): ([(1300, 316), (2600, 316), (2600, 629)], 'exitX=0.833;exitY=0;entryX=1;entryY=0.5;'),  # 사은품 근거 프로모션: 사은품 상자와 부가 정보 사이로 나가 비회원 주문 상세 위를 지나 오른쪽에서 들어감 (OC-228 C, OC-261 A로 등급·동의 상자를 피함)
    ('ORD_ORDER', 'PRM_MEMBER_COUPON'): ([(1324, 765), (2140, 765), (2140, 915)], 'exitX=0.9;exitY=1;entryX=0;entryY=0.25;'),  # 배송비 쿠폰 FK (OC-343 A): 처리 기록 상자 아래, 주문 상품 상세 위 통로로 (2026-12-06)
    ('ORD_CART', 'PRM_DISPLAY_CONTENT'): ([(-164, 1469)], 'exitX=0.3;exitY=1;entryX=0;entryY=0.5;'),
    ('ORD_CART', 'PRM_EXHIBITION'): ([(-300, 789), (-300, 1729)], 'exitX=0;exitY=0.5;entryX=0;entryY=0.5;'),  # OC-352 A: 장바구니 왼쪽으로 나가 범례 아래로
    ('ORD_CART', 'SCM_SETTLEMENT_AFFILIATE'): ([(-100, 1520), (1720, 1520)], 'exitX=0.5;exitY=1;entryX=0.5;entryY=1;'),  # 제휴처 FK (OC-360 A): 장바구니 아래로 나가 상품 상자들 밑을 지남
    ('ORD_CART', 'PRM_MEMBER_COUPON'): ([(-36, 1540), (2560, 1540), (2560, 929)], 'exitX=0.7;exitY=1;entryX=1;entryY=0.5;'),
    ('ORD_ORDER_ITEM_STATUS_HIST', 'ORD_ORDER_RECORD'): ([(2060, 1035), (2060, 699)], 'exitX=1;exitY=0.6;entryX=1;entryY=0.67;'),  # 자동 확정 기준 처리 기록 (OC-293 A): 주문 상품 상세 상자를 피해 오른쪽으로 돈다
}
def pts(ch, p):
    if (ch, p) not in ROUTE: return '', ''
    ps, extra = ROUTE[(ch, p)]
    return '<Array as="points">' + ''.join(f'<mxPoint x="{x}" y="{y}"/>' for x, y in ps) + '</Array>', extra

def summary_cells():
    cells, nid = [], [0]
    def new(prefix):
        nid[0] += 1; return f'o{prefix}{nid[0]}'
    missing = (set(BY) | set(EXT)) - set(POS)
    assert not missing, missing
    grp = {n: gi for gi, (g, ns) in enumerate(GROUPS) for n in ns}
    cells.append(f'<mxCell id="otitle" value="{esc("주문 도메인 (ORD) 관계 요약")}" style="text;html=1;fontSize=22;fontStyle=1;align=left;" vertex="1" parent="1"><mxGeometry x="-260" y="140" width="900" height="40" as="geometry"/></mxCell>')
    note = (f'생성: tools/pdfgen/erd/erd.py → ord/erd_ord.py ({TODAY}) · 주문 테이블 {len(BY)}개, 1차 테이블 이름은 확정(공통 명명 정책), 2~4차는 후보 · 컬럼 없이 테이블과 관계만 표시 · 상자 색 = 테이블 그룹 · '
            '선 이름 = FK 컬럼 · 실선 = 필수 FK, 점선 = NULL 허용 FK · 까마귀발 = N 쪽 · 1:1에서 자식 쪽 ‖ = 모든 부모에 1행(주문 상세, 주문 상품 상세), ○| = 있을 수도 없을 수도(주문 부가 정보, 회원·비회원 주문 상세는 주문마다 둘 중 하나, OC-229 A) · 회색 점선 상자 = 다른 도메인 · 회색 가는 점선 = 값 참조 (FK를 두지 않기로 정한 것)')
    cells.append(f'<mxCell id="onote" value="{esc(note)}" style="text;html=1;fontSize=11;align=left;verticalAlign=top;whiteSpace=wrap;fontColor=#555555;" vertex="1" parent="1"><mxGeometry x="-260" y="180" width="1780" height="44" as="geometry"/></mxCell>')
    lx = -260
    for gi, (g, ns) in enumerate(GROUPS):
        fill, stroke = GRP_COLOR[gi % len(GRP_COLOR)].split('|')
        cells.append(f'<mxCell id="{new("l")}" value="{esc(g)}" style="rounded=1;html=1;fontSize=11;fillColor={fill};strokeColor={stroke};" vertex="1" parent="1"><mxGeometry x="{lx}" y="1600" width="150" height="28" as="geometry"/></mxCell>')
        lx += 170
    vid = {}
    for n in list(BY) + EXT:
        x, y, w, h = POS[n]
        vid[n] = new('t')
        if n in BY:
            fill, stroke = GRP_COLOR[grp[n] % len(GRP_COLOR)].split('|')
            big = n in ('ORD_ORDER', 'ORD_ORDER_ITEM')
            label = f'<b>{esc(n)}</b><br><span style="font-size:11px">{esc(short_ko(n))}</span>'
            st = f'rounded=1;whiteSpace=wrap;html=1;fillColor={fill};strokeColor={stroke};fontSize={14 if big else 12};' + ('strokeWidth=2;' if big else '')
        else:
            label = f'<b>{esc(n)}</b><br><span style="font-size:11px">{esc(ext_note(n))}</span>'
            st = 'rounded=1;whiteSpace=wrap;html=1;dashed=1;fillColor=#f5f5f5;strokeColor=#999999;fontColor=#555555;fontSize=12;'
        cells.append(f'<mxCell id="{vid[n]}" value="{esc(label)}" style="{st}" vertex="1" parent="1"><mxGeometry x="{x}" y="{y}" width="{w}" height="{h}" as="geometry"/></mxCell>')
    merged = {}
    for ch, col, p, req, one in RELS:
        m = merged.setdefault((ch, p), [[], req, one]); m[0].append(col)
        assert (m[1], m[2]) == (req, one), ('필수·1:1 여부가 다른 FK를 한 선에 합치지 않는다', ch, p)
    base = 'endFill=0;startFill=0;html=1;fontSize=9;fontColor=#444444;labelBackgroundColor=#ffffff;'
    for (ch, p), (cols, req, one) in merged.items():
        end = 'ERmandOne' if req else 'ERzeroToOne'
        start = ('ERmandOne' if any((ch, c) in MAND_ONE for c in cols) else 'ERzeroToOne') if one else 'ERmany'
        st = '' if req else 'dashed=1;'
        pt, extra = pts(ch, p)
        cells.append(f'<mxCell id="{new("e")}" value="{esc(" / ".join(cols))}" style="endArrow={end};startArrow={start};{base}strokeColor=#666666;{st}{extra}" edge="1" parent="1" source="{vid[ch]}" target="{vid[p]}"><mxGeometry relative="1" as="geometry">{pt}</mxGeometry></mxCell>')
    rmerged = {}  # 같은 쌍의 값 참조는 한 선에 합친다 (주문 상품 상세 → 프로모션·회원 쿠폰 각 2개, OC-152 A, OC-231 A)
    for ch, col, p in REF:
        rmerged.setdefault((ch, p), []).append(col)
    for (ch, p), cols in rmerged.items():
        pt, extra = pts(ch, p)
        cells.append(f'<mxCell id="{new("r")}" value="{esc(" / ".join(cols) + " (값 참조)")}" style="endArrow=ERzeroToOne;startArrow=ERmany;{base}strokeColor=#aaaaaa;dashed=1;dashPattern=2 4;{extra}" edge="1" parent="1" source="{vid[ch]}" target="{vid[p]}"><mxGeometry relative="1" as="geometry">{pt}</mxGeometry></mxCell>')
    return cells
