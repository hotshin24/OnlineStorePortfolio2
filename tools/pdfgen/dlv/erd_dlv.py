# 배송 도메인 관계 요약 ERD (컬럼 없이 테이블과 관계만, pay/erd_pay.py와 같은 구조). tools/pdfgen/erd/erd.py가 불러 mmd 파일과 draw.io 페이지를 만든다.
# 단일 출처: tools/pdfgen/dlv/data.py (배송 테이블·FK). FK 예정 참조(WMS 마스터)는 REF, 결정으로 FK 없이 둔 값 참조(주문·클레임 ID, 5-1 B)는 그리지 않는다.
import os, re, html, importlib.util
from datetime import date

HERE = os.path.dirname(os.path.abspath(__file__))
TODAY = date.today().isoformat()

def _load(name, path):
    spec = importlib.util.spec_from_file_location(name, path)
    m = importlib.util.module_from_spec(spec); spec.loader.exec_module(m); return m

O = _load('dlv_data_for_erd', os.path.join(HERE, 'data.py'))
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
        # 1:1은 PK가 이 FK 하나뿐일 때(공유 PK)만. 복합 PK의 한 컬럼은 1:N이다 (운송장 상품, 차감 기록).
        pks = [x for x in _cols(t) if re.search(r'\bPK\d*\b', x[6])]
        if p: RELS.append((t['t'], c[0], p, c[4] == 'N', len(pks) == 1 and pks[0][0] == c[0]))
# FK 미정 참조 (다른 도메인 테이블이 정해지면 FK): (자식, 컬럼, 대상 후보)
REF = []  # 사은품 품목은 2026-12-12 DC-204 A로 FK(`SCM_FREEBIE_ITEM`)가 되어 RELS로 그린다. 창고는 DC-66 A로 FK (SCM_WAREHOUSE 1차)
for ch, col, p in REF:
    assert any(c[0] == col for c in _cols(BY[ch])), (ch, col)
EXT = sorted({r[2] for r in RELS if r[2] not in BY} | {r[2] for r in REF})
CONFIRMED_EXT = set()
DOM = {'PRD': '상품 도메인', 'SYS': '운영 기반 묶음', 'SCM': '공급·정산 묶음', 'CLM': '고객 지원 묶음'}
import os as _npo, sys as _nps; _nps.path.insert(0, _npo.path.join(_npo.path.dirname(_npo.path.abspath(__file__)), '..', 'util')); from phase_plan import name_note as _nn  # 이름 후보 표시
def ext_note(n): return DOM[n.split('_')[0]] + _nn(n)

def short_ko(n): return BY[n]['ko'].split(' (')[0]
def esc(s): return html.escape(s, quote=True)

def mmd_summary():
    L = ['---', 'title: 배송 도메인 (DLV) 관계 요약', '---',
         f'%% 생성: tools/pdfgen/erd/erd.py → tools/pdfgen/dlv/erd_dlv.py ({TODAY}). 컬럼 없이 테이블과 관계만 그렸다. 1차 테이블 이름은 확정(공통 명명 정책), 2~4차는 후보. FK 없이 값만 두는 참조(주문·클레임 ID, 5-1 B, 로그의 출고 요청·운송장 ID, 추적 이벤트의 운송장 ID(파티션 테이블, DC-100 A)와 정정 대상)는 그리지 않았다',
         '%% 표기: ||--o{ 필수 1:N, |o--o{ 선택(NULL 허용 FK) 1:N, |o..o{ FK 예정 참조(WMS 테이블이 정해지면 FK). 선 이름은 컬럼',
         '%% 다른 도메인 상자: 상품·시스템·창고·고객센터',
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
    # 다른 도메인 (왼쪽·오른쪽)
    'SCM_WAREHOUSE': (-260, 316, SW, SH), 'PRD_SKU': (-260, 520, SW, SH), 'SCM_FREEBIE_ITEM': (-260, 680, SW, SH),
    'SYS_EXTERNAL_VENDOR': (2540, 316, SW, SH),
    # 위 줄: 요청 → 실행 (출고 요청, 출고), 이력은 둘 위 가운데
    'DLV_SHIPMENT_STATUS_HIST': (860, 120, SW, SH), 'DLV_SHIPMENT_REQUEST': (300, 300, 360, 90), 'DLV_SHIPMENT': (1440, 316, SW, SH),
    # 아래 줄: 출고 요청 상품 ─ 운송장 상품(교차) ─ 운송장. 운송장 상품을 가운데 두어 N:M 연결로 보이게 한다
    'DLV_SHIPMENT_REQUEST_ITEM': (320, 520, SW, SH), 'DLV_SHIPMENT_WAYBILL_ITEM': (860, 520, SW, SH), 'DLV_SHIPMENT_WAYBILL': (1420, 504, 360, 90),
    # 운송장 부속, 기준 데이터, 연동
    'DLV_SHIPMENT_TRACKING_EVENT': (1980, 600, SW, SH), 'DLV_WAYBILL_ACCIDENT': (1980, 760, SW, SH),
    'DLV_REMOTE_AREA_POSTCODE': (1980, 120, SW, SH), 'DLV_COURIER_RATE': (1980, 316, SW, SH),
    'DLV_COURIER_INTERFACE_LOG': (2540, 600, SW, SH), 'DLV_ACCIDENT_APPROVAL_REQUEST': (2540, 1680, SW, SH), 'SYS_STATUS_HIST': (2960, 1560, SW, SH),
    'SYS_ADMIN_USER': (2540, 1000, SW, SH),  # DC-196 A 관리자 FK 5개 (2026-12-07), 사고 담당 관리자 DC-209 A (2026-12-12)
    'CLM_INQUIRY': (2540, 1440, SW, SH),  # 사고 근거 고객 문의 DC-220 B (2026-12-12)
    # 회수 (DC-84 재확인 B~DC-90 A, 2026-12-03): 출고 띠 아래에 같은 배치로 둔다
    'DLV_PICKUP_STATUS_HIST': (860, 1040, SW, SH), 'DLV_PICKUP_REQUEST': (300, 1220, 360, 90), 'DLV_PICKUP': (1440, 1236, SW, SH),
    'DLV_PICKUP_REQUEST_ITEM': (320, 1440, SW, SH), 'DLV_PICKUP_WAYBILL_ITEM': (860, 1440, SW, SH), 'DLV_PICKUP_WAYBILL': (1420, 1424, 360, 90),
    'DLV_PICKUP_TRACKING_EVENT': (1980, 1520, SW, SH), 'DLV_PICKUP_WAYBILL_ACCIDENT': (1980, 1680, SW, SH),
}.items()}
# 꺾는 선 (좌표는 Y0를 더한 절대 좌표): (자식, 부모[, 컬럼]) → (꺾는 점, 나가고 들어가는 위치[, 선 이름 거리]).
# 출고 요청 상품 ↔ 운송장 상품은 방향이 반대인 FK 두 개라 위아래로 나눠 겹치지 않게 한다. 자기 참조는 고리로 그린다.
# 출고 요청의 선행 회수 요청 자기 참조는 DC-92 A로 회수 요청 FK가 되어 고리 대신 왼쪽 여백 선으로 그린다.
ROUTE = {
    ('DLV_SHIPMENT_WAYBILL_ITEM', 'DLV_SHIPMENT_REQUEST_ITEM'): ([], 'exitX=0;exitY=0.3;entryX=1;entryY=0.3;', -10),
    ('DLV_SHIPMENT_REQUEST_ITEM', 'DLV_SHIPMENT_WAYBILL_ITEM'): ([], 'exitX=1;exitY=0.7;entryX=0;entryY=0.7;', 10),
    ('DLV_SHIPMENT_WAYBILL_ITEM', 'DLV_SHIPMENT_WAYBILL'): ([], 'exitX=1;exitY=0.5;entryX=0;entryY=0.5;'),
    ('DLV_SHIPMENT_REQUEST_ITEM', 'DLV_SHIPMENT_REQUEST'): ([], 'exitX=0.5;exitY=0;entryX=0.5;entryY=1;'),
    ('DLV_SHIPMENT_WAYBILL', 'DLV_SHIPMENT'): ([], 'exitX=0.5;exitY=0;entryX=0.5;entryY=1;'),
    # 운송장 상품 → 배송 사고 (DC-105 A): 운송장 → 사고 사선과 겹치지 않게 아래로 내려 사고 왼쪽으로 들어간다
    ('DLV_SHIPMENT_WAYBILL_ITEM', 'DLV_WAYBILL_ACCIDENT'): ([(1020, 989)], 'exitX=0.5;exitY=1;entryX=0;entryY=0.5;', (0.3, -10)),
    ('DLV_SHIPMENT_REQUEST', 'DLV_WAYBILL_ACCIDENT'): ([(270, 572), (270, 1080), (2140, 1080)], 'exitX=0;exitY=0.8;entryX=0.5;entryY=1;'),
    ('DLV_SHIPMENT_WAYBILL', 'DLV_SHIPMENT_WAYBILL'): ([(1708, 664), (1840, 664), (1840, 731)], 'exitX=0.8;exitY=0;entryX=1;entryY=0.3;'),
    ('DLV_SHIPMENT', 'SCM_WAREHOUSE'): ([(1600, 430), (-100, 430)], 'exitX=0.5;exitY=0;entryX=0.5;entryY=0;', (-0.75, 0)),
    ('DLV_SHIPMENT_REQUEST', 'SCM_WAREHOUSE'): ([], 'exitX=0;exitY=0.5;entryX=1;entryY=0.5;'),
    # 회수 띠 (2026-12-03): 출고 띠와 같은 꺾임. 위쪽 마스터(창고, SKU, 도서산간, 운임표, 택배사)로 가는 선은 바깥 여백으로 돌린다
    ('DLV_PICKUP_WAYBILL_ITEM', 'DLV_PICKUP_REQUEST_ITEM'): ([], 'exitX=0;exitY=0.5;entryX=1;entryY=0.5;'),
    ('DLV_PICKUP_WAYBILL_ITEM', 'DLV_PICKUP_WAYBILL'): ([], 'exitX=1;exitY=0.5;entryX=0;entryY=0.5;'),
    ('DLV_PICKUP_REQUEST_ITEM', 'DLV_PICKUP_REQUEST'): ([], 'exitX=0.5;exitY=0;entryX=0.5;entryY=1;'),
    ('DLV_PICKUP_WAYBILL', 'DLV_PICKUP'): ([], 'exitX=0.5;exitY=0;entryX=0.5;entryY=1;'),
    ('DLV_PICKUP_WAYBILL', 'DLV_PICKUP_WAYBILL'): ([(1708, 1760), (1820, 1760), (1820, 1700)], 'exitX=0.8;exitY=1;entryX=1;entryY=0.85;'),
    ('DLV_SHIPMENT_REQUEST', 'DLV_PICKUP_REQUEST'): ([(240, 527), (240, 1447)], 'exitX=0;exitY=0.3;entryX=0;entryY=0.3;', (0.3, -12)),
    ('DLV_PICKUP_REQUEST', 'SCM_WAREHOUSE'): ([(-340, 1483), (-340, 530)], 'exitX=0;exitY=0.7;entryX=0;entryY=0.25;'),
    ('DLV_PICKUP', 'SCM_WAREHOUSE'): ([(1600, 1380), (-320, 1380), (-320, 551)], 'exitX=0.5;exitY=0;entryX=0;entryY=0.6;', (-0.5, -10)),
    ('DLV_PICKUP_REQUEST_ITEM', 'PRD_SKU'): ([(-380, 1669), (-380, 749)], 'exitX=0;exitY=0.5;entryX=0;entryY=0.5;'),
    ('DLV_PICKUP_REQUEST_ITEM', 'SCM_FREEBIE_ITEM'): ([(-100, 1652), (-100, 938)], 'exitX=0;exitY=0.2;entryX=0.5;entryY=1;'),  # DC-204 A (2026-12-12)
    ('DLV_PICKUP', 'DLV_REMOTE_AREA_POSTCODE'): ([(1900, 1465), (1900, 349)], 'exitX=1;exitY=0.5;entryX=0;entryY=0.5;'),
    ('DLV_PICKUP_WAYBILL', 'DLV_COURIER_RATE'): ([(1880, 1642), (1880, 560)], 'exitX=1;exitY=0.2;entryX=0;entryY=0.75;'),
    # 상태 이력 원인·자기 참조 (DC-142~DC-147, 2026-12-04): 요청 상품은 출고 요청 상자 아래로 돌고, 사고는 운송장 오른쪽 여백으로 내려간다. 자기 참조는 위 고리
    ('DLV_SHIPMENT_STATUS_HIST', 'DLV_SHIPMENT_REQUEST_ITEM'): ([(892, 650), (592, 650)], 'exitX=0.1;exitY=1;entryX=0.85;entryY=0;', (0.2, -10)),
    ('DLV_SHIPMENT_STATUS_HIST', 'DLV_WAYBILL_ACCIDENT'): ([(1920, 366), (1920, 975)], 'exitX=1;exitY=0.8;entryX=0;entryY=0.25;', (-0.3, -10)),
    ('DLV_SHIPMENT_STATUS_HIST', 'DLV_SHIPMENT_STATUS_HIST'): ([(1148, 290), (1230, 290), (1230, 349)], 'exitX=0.9;exitY=0;entryX=1;entryY=0.5;', (0, -12)),
    ('DLV_PICKUP_STATUS_HIST', 'DLV_PICKUP_WAYBILL_ACCIDENT'): ([(1920, 1286), (1920, 1894)], 'exitX=1;exitY=0.8;entryX=0;entryY=0.25;', (-0.3, -10)),
    ('DLV_PICKUP_STATUS_HIST', 'DLV_PICKUP_STATUS_HIST'): ([(1148, 1210), (1230, 1210), (1230, 1269)], 'exitX=0.9;exitY=0;entryX=1;entryY=0.5;', (0, -12)),
    # 운임표와 도서산간 기준표의 등록(필수)·확인(선택) 관리자: 필수 여부가 달라 선을 나눈다 (2026-12-25, 10번이 찾음)
    ('DLV_COURIER_RATE', 'SYS_ADMIN_USER', 'REGISTERED_BY_ADMIN_USER_ID'): ([(2380, 530), (2380, 1212)], 'exitX=1;exitY=0.25;entryX=0;entryY=0.2;', (0.1, 0)),
    ('DLV_COURIER_RATE', 'SYS_ADMIN_USER', 'VERIFIED_BY_ADMIN_USER_ID'): ([(2350, 559), (2350, 1223)], 'exitX=1;exitY=0.75;entryX=0;entryY=0.4;', (-0.1, 0)),
    ('DLV_REMOTE_AREA_POSTCODE', 'SYS_ADMIN_USER', 'REGISTERED_BY_ADMIN_USER_ID'): ([(2440, 334), (2440, 1206)], 'exitX=1;exitY=0.25;entryX=0;entryY=0.1;', (-0.4, 0)),
    ('DLV_REMOTE_AREA_POSTCODE', 'SYS_ADMIN_USER', 'VERIFIED_BY_ADMIN_USER_ID'): ([(2410, 363), (2410, 1218)], 'exitX=1;exitY=0.75;entryX=0;entryY=0.3;', (-0.55, 0)),
    # 관리자로 가는 긴 선: 이름이 배송 사고와 회수 접수 상자를 가리지 않게 자리만 옮긴다
    ('DLV_SHIPMENT_WAYBILL', 'SYS_ADMIN_USER'): ([(1760, 905), (2330, 905), (2330, 1130), (2600, 1130)], 'exitX=0.95;exitY=1;entryX=0.18;entryY=0;', (-0.3, 0)),
    ('DLV_SHIPMENT_WAYBILL_ITEM', 'SYS_ADMIN_USER'): ([(1100, 1110), (2500, 1110)], 'exitX=0.75;exitY=1;entryX=0;entryY=0.95;', (-0.2, 0)),
    ('DLV_PICKUP_REQUEST_ITEM', 'SYS_ADMIN_USER'): ([(800, 1590), (1330, 1590), (1330, 1360), (2460, 1360)], 'exitX=1;exitY=0.1;entryX=0.1;entryY=1;', (0.1, 0)),
    ('DLV_PICKUP_WAYBILL_ITEM', 'SYS_ADMIN_USER'): ([(1300, 1610), (1300, 1335), (2600, 1335)], 'exitX=0.9;exitY=0;entryX=0.3;entryY=1;', (0.3, 0)),
    # 사고 담당 관리자 (DC-209 A, 2026-12-12): 운송장 → 관리자 사선·회수 추적 이벤트 상자와 겹치지 않게 오른쪽으로 나가 꺾는다
    # 사고 승인 요청 (DC-281 A): 요청 관리자는 필수, 결정 관리자는 선택
    ('DLV_ACCIDENT_APPROVAL_REQUEST', 'SYS_ADMIN_USER', 'REQUESTED_BY_ADMIN_USER_ID'): ([(2828, 1840), (2890, 1840), (2890, 1320), (2780, 1320)], 'exitX=0.9;exitY=0;entryX=0.75;entryY=1;', (0.1, -10)),
    ('DLV_ACCIDENT_APPROVAL_REQUEST', 'SYS_ADMIN_USER', 'DECIDED_BY_ADMIN_USER_ID'): ([(2930, 1895), (2930, 1290), (2828, 1290)], 'exitX=1;exitY=0.25;entryX=0.9;entryY=1;', (0.2, 0)),
    ('DLV_ACCIDENT_APPROVAL_REQUEST', 'SYS_STATUS_HIST'): ([(3120, 1922)], 'exitX=1;exitY=0.75;entryX=0.5;entryY=1;', (-0.1, 10)),
    ('DLV_ACCIDENT_APPROVAL_REQUEST', 'DLV_WAYBILL_ACCIDENT'): ([(2420, 1895), (2420, 1000)], 'exitX=0;exitY=0.25;entryX=1;entryY=0.7;', (-0.4, 0)),
    ('DLV_ACCIDENT_APPROVAL_REQUEST', 'DLV_PICKUP_WAYBILL_ACCIDENT'): ([], 'exitX=0;exitY=0.8;entryX=1;entryY=0.8;', (0, 14)),
    ('DLV_WAYBILL_ACCIDENT', 'SYS_ADMIN_USER'): ([(2700, 989)], 'exitX=1;exitY=0.5;entryX=0.5;entryY=0;', (-0.3, -10)),
    ('DLV_PICKUP_WAYBILL_ACCIDENT', 'SYS_ADMIN_USER'): ([(2480, 1897), (2480, 1241)], 'exitX=1;exitY=0.3;entryX=0;entryY=0.7;', (0.2, 0)),
    ('DLV_PICKUP_WAYBILL', 'SYS_EXTERNAL_VENDOR'): ([(1860, 1660), (1860, 1120), (2900, 1120), (2900, 545)], 'exitX=1;exitY=0.4;entryX=1;entryY=0.5;'),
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
    cells.append(f'<mxCell id="ptitle" value="{esc("배송 도메인 (DLV) 관계 요약")}" style="text;html=1;fontSize=22;fontStyle=1;align=left;" vertex="1" parent="1"><mxGeometry x="-260" y="140" width="900" height="40" as="geometry"/></mxCell>')
    note = (f'생성: tools/pdfgen/erd/erd.py → dlv/erd_dlv.py ({TODAY}) · 배송 테이블 {len(BY)}개, 1차 테이블 이름은 확정(공통 명명 정책), 2~4차는 후보 · 컬럼 없이 테이블과 관계만 표시 · FK 없이 값만 두는 참조(주문·클레임 ID 5-1 B, 로그·정정 이벤트 ID, 파티션 테이블인 추적 이벤트의 운송장 ID DC-100 A)는 그리지 않음 · 상자 색 = 테이블 그룹 · '
            '선 이름 = FK 컬럼 · 실선 = 필수 FK, 점선 = NULL 허용 FK · 까마귀발 = N 쪽 · 회색 점선 상자 = 다른 도메인')
    cells.append(f'<mxCell id="pnote" value="{esc(note)}" style="text;html=1;fontSize=11;align=left;verticalAlign=top;whiteSpace=wrap;fontColor=#555555;" vertex="1" parent="1"><mxGeometry x="-260" y="180" width="2760" height="30" as="geometry"/></mxCell>')
    lx = -260
    for gi, (g, ns) in enumerate(GROUPS):
        fill, stroke = GRP_COLOR[gi % len(GRP_COLOR)].split('|')
        cells.append(f'<mxCell id="{new("l")}" value="{esc(g)}" style="rounded=1;html=1;fontSize=11;fillColor={fill};strokeColor={stroke};" vertex="1" parent="1"><mxGeometry x="{lx}" y="2000" width="150" height="28" as="geometry"/></mxCell>')
        lx += 170
    vid = {}
    for n in list(BY) + EXT:
        x, y, w, h = POS[n]
        vid[n] = new('t')
        if n in BY:
            fill, stroke = GRP_COLOR[grp[n] % len(GRP_COLOR)].split('|')
            big = n in ('DLV_SHIPMENT_REQUEST', 'DLV_SHIPMENT_WAYBILL')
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
        end = 'ERmandOne' if req else 'ERzeroToOne'
        start = 'ERzeroToOne' if one else 'ERmany'
        st = '' if req else 'dashed=1;'
        pt, extra, lab = pts(ch, p, kc)
        cells.append(f'<mxCell id="{new("e")}" value="{esc(" / ".join(cols))}" style="endArrow={end};startArrow={start};{base}strokeColor=#666666;{st}{extra}" edge="1" parent="1" source="{vid[ch]}" target="{vid[p]}"><mxGeometry relative="1"{lab} as="geometry">{pt}</mxGeometry></mxCell>')
    for ch, col, p in REF:
        pt, extra, lab = pts(ch, p)
        cells.append(f'<mxCell id="{new("r")}" value="{esc(col + " (FK 예정)")}" style="endArrow=ERzeroToOne;startArrow=ERmany;{base}strokeColor=#aaaaaa;dashed=1;dashPattern=2 4;{extra}" edge="1" parent="1" source="{vid[ch]}" target="{vid[p]}"><mxGeometry relative="1"{lab} as="geometry">{pt}</mxGeometry></mxCell>')
    return cells
