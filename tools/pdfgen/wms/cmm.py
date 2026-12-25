import os as _o2, sys as _s2; _s2.path.insert(0, _o2.path.join(_o2.path.dirname(_o2.path.abspath(__file__)), '..', 'util')); from shared_groups import SHARED_SYS, SEED_NOTE, owner as _own, fmt as _fmt
ATTR_FMT = {'LOCATION_USAGE_CD': [(1, 'CODE', 'STOCK_RECONCILIATION_BUCKET')], 'SUPPLY_ITEM_TYPE_CD': [(1, 'TEXT')]}  # 2026-12-07 WC-13 A: 재고 대사 버킷 그룹 값 (WC-8 A). 소유 칸은 도메인 통합 뒤 SCM (DG-7 C)
# 창고(WMS) 도메인 공통코드 (SYS_CODE) PDF용 HTML과 code_ids_wms.json을 만든다 (2026-12-05 WMS 창고·로케이션 마스터, WC-1~WC-12).
# 사용: python3 cmm.py <정의서 출력 폴더> <회원 code_ids.json> <상품 code_ids_prd.json> <배송 code_ids_dlv.json> <주문 code_ids_ord.json> <결제 code_ids_pay.json> <재고 code_ids_inv.json>
# <정의서 출력 폴더>에 cmm.html과 code_ids_wms.json을 쓴다. wms/render.py가 같은 폴더의 code_ids_wms.json을 읽는다.
# 번호는 재고 블록(그룹 1461~1502, 값 102041~102280) 다음 20 단위 블록에서 받고 시작 번호를 고정한다(WMS_FIRST_G·C, 재고 IC-489 A와 같은 방식).
import sys, os, re, html, json
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from data import T, CODES, TABLE_GROUPS, PHASE, PHASE_COL, CODE_PHASE, POLICY
OUT = sys.argv[1]
MBR = json.load(open(sys.argv[2], encoding='utf-8'))
PRD = json.load(open(sys.argv[3], encoding='utf-8'))['groups']
DLV = json.load(open(sys.argv[4], encoding='utf-8'))['groups']
_ORDJ = json.load(open(sys.argv[5], encoding='utf-8'))
ORD = _ORDJ['groups']
_PAYJ = json.load(open(sys.argv[6], encoding='utf-8'))
PAY = _PAYJ['groups']
INV = json.load(open(sys.argv[7], encoding='utf-8'))['groups']
REUSE = {}

_by = {t['t']: t for t in T}
ORDER = [_by[n] for g, ns in TABLE_GROUPS for n in ns]
sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'util')); import phase_plan as _PP  # 차수 계획표 (차수-1 B, 5단계 공급·정산 2026-12-15)
def tphase(t): return _PP.tphase(t, PHASE)
def cphase(t, c): return PHASE_COL.get((t, c), tphase(t))
USES = {}
for t in ORDER:
    for _g, cs in t['cols']:
      for c in cs:
        if c[0] in CODES: USES.setdefault(c[0], []).append((t['t'], c))
assert set(CODES) == set(USES), set(CODES) ^ set(USES)
# 다른 도메인 그룹 재사용 (원래 번호)
PRD_REUSE = {'BOX_SIZE_CD': 'BOX_SIZE', 'RECOMMENDED_BOX_SIZE_CD': 'BOX_SIZE'}  # 운영자재 박스 규격은 상품 공유 그룹 BOX_SIZE(1092, 소유 SYS) 원래 번호 (WC-116 A)
WMS_SAME = {c: g + '_CD' for c, g in REUSE.items() if c not in PRD_REUSE}  # WMS 안 재사용 (지금 없음)
GROUP_NAME = {}
GROUP_NAME.update({'LOCATION_STOP_REASON_CD': 'WAREHOUSE_LOCATION_STOP_REASON', 'LOCATION_USAGE_CD': 'WAREHOUSE_LOCATION_USAGE'})  # 공통 명명 정책 (2026-12-21 승인 목록 NS-96~NS-109): 컬럼 이름은 그대로, 그룹 코드만
INV_REUSE = {'DEFECT_REASON_CD': 'DEFECT_REASON'}  # 처분 작업 줄의 불량 사유는 재고 그룹 원래 번호 (WC-404 A)
DLV_REUSE = {'PACK_VERIFICATION_METHOD_CD': 'PACK_VERIFICATION_METHOD'}  # 포장 확인 방식은 배송 그룹 원래 번호 (WC-164 A)
for c, g in DLV_REUSE.items(): assert list(DLV[g]['codes']) == [v[0] for v in CODES[c]], (c, g)
for c, g in INV_REUSE.items(): assert list(INV[g]['codes']) == [v[0] for v in CODES[c]], (c, g)
for c, g in PRD_REUSE.items(): assert list(PRD[g]['codes']) == [v[0] for v in CODES[c]], (c, g)
for c, s in WMS_SAME.items(): assert [v[0] for v in CODES[s]] == [v[0] for v in CODES[c]], (c, s)

def vph(col, code):  # 값 차수: 정의서와 같은 기준(CODE_PHASE가 있으면 그 값, 없으면 그 값을 쓰는 컬럼 중 가장 빠른 차수)
    return _PP.earliest(CODE_PHASE.get((col, code), cphase(t, c[0])) for t, c in USES[col])

# 새 그룹 (문서 순서 = 컬럼이 처음 나오는 순서)
G = []
for col in USES:
    if col in PRD_REUSE or col in INV_REUSE or col in DLV_REUSE or col in WMS_SAME: continue
    gc = GROUP_NAME.get(col, col[:-3])
    uses = USES[col]
    ko = re.sub(r'\s*코드(?=\s*\(|$)', '', uses[0][1][1]); en = re.sub(r'\s*Code(?=\s*\(|$)', '', uses[0][1][2])
    ucols = uses + [(t, c) for rc, s in WMS_SAME.items() if s == col for t, c in USES[rc]]
    ck = 'Y' if any('CK' in c[6] for _, c in ucols) else 'N'
    ph = _PP.earliest(cphase(t, c[0]) for t, c in ucols)
    cols = ', '.join(f'`{t}.{c[0]}`' for t, c in ucols)
    G.append((gc, col, ko, en, cols, ck, ph, [(v[0], v[1], v[2], v[3], v[4]) for v in CODES[col]]))
assert len({x[0] for x in G}) == len(G)
import os as _cno, sys as _cns; _cns.path.insert(0, _cno.path.join(_cno.path.dirname(_cno.path.abspath(__file__)), '..', 'util')); import code_names as _CN; G = _CN.pin(G, 2)  # 그룹 한글 이름 고정 (공통 명명 정책 2026-12-21)
_clash = {x[0] for x in G} & (set(MBR) | set(PRD) | set(DLV) | set(ORD) | set(PAY) | set(INV))
assert not _clash, f'다른 도메인 그룹 이름과 겹침: {_clash} (GROUP_NAME에 다른 그룹 이름을 준다)'
ALL = list(MBR.values()) + list(PRD.values()) + list(DLV.values()) + list(ORD.values()) + list(PAY.values()) + list(INV.values()) + [{'gid': 0, 'codes': _ORDJ['pii_values']['codes']}, {'gid': 0, 'codes': _PAYJ['added_values']}]
MG = max(v['gid'] for v in ALL); MC = max(x for v in ALL for x in v['codes'].values())
# 시작 번호 고정: 재고 블록 값 자리(102280) 다음 20 단위 블록. 다른 도메인이 코드를 더하면 이 블록 뒤에서 받아야 하고, 겹치면 아래 assert로 멈춘다.
WMS_FIRST_G, WMS_FIRST_C = 1521, 102281
# 머리말의 "마지막 번호"는 이 블록 앞 번호만 센다. 블록 뒤에 늦게 받은 다른 도메인 번호(회원 V8 102981~ 등)는 뺀다 (2026-12-06)
MG = max(v['gid'] for v in ALL if v['gid'] < WMS_FIRST_G); MC = max(x for v in ALL for x in v['codes'].values() if x < WMS_FIRST_C)
WMS_LATE_VALS = [('LOCATION_USAGE_CD', 'PACKING_WAITING'), ('LOCATION_USAGE_CD', 'CUSTOMER_GOODS')]  # 2026-12-12 WC-147 A, WC-179 A
WMS_LATE_LAST_C = 102300
# 늦은 값 블록 2 (2026-12-12 WC-101~WC-128): 창고 값 자리(102300까지)가 9개만 남아, 사은품·운영자재 마스터의 새 그룹 값 16개는 통계 블록(103721~103760) 뒤 103761~103780에서 받는다.
# 그룹 번호는 창고 그룹 블록(1521~1540) 안에서 이어 받는다. 이 컬럼들의 값은 아래 목록 순서(컬럼이 처음 나오는 순서)대로 번호를 준다.
WMS_LATE2_COLS = ['ITEM_STOP_REASON_CD', 'SUPPLY_ITEM_TYPE_CD', 'STOCK_UNIT_CD']
P2_COLS = ['KC_CERTIFICATION_TARGET_CD']  # WC-274 A (2026-12-25): 앞 번호가 밀리지 않게 그룹 1527, 값 103777부터
WMS_LATE2_FIRST_C, WMS_LATE2_LAST_C = 103761, 103780
# 늦은 블록 3 (2026-12-12 WC-129~WC-194 창고 본 설계): 새 그룹과 정책 그룹은 생산·소싱 블록(그룹 1841~1900, 값 104081~104400) 다음 그룹 1901~1940, 값 104401~104600에서 받는다.
from data import _core
WMS_LATE3_COLS = ['ITEM_VERIFICATION_METHOD_CD' if c == 'CONFIRM_METHOD_CD' else c for c in _core.CODES if c not in PRD_REUSE and c not in DLV_REUSE]
WMS_LATE3_FIRST_G, WMS_LATE3_LAST_G, WMS_LATE3_FIRST_C, WMS_LATE3_LAST_C = 1901, 1940, 104401, 104590
P4_LATE = [('STOCK_MOVEMENT_REASON_CD', 'REPAIR_MATERIAL_USE'), ('STOCK_MOVEMENT_REASON_CD', 'SUPPLY_TRANSFER_OUT'), ('STOCK_MOVEMENT_REASON_CD', 'SUPPLY_TRANSFER_IN')]  # 2026-12-25 WC-401 A, WC-448 A. 번호는 맨 뒤
P4_COLS = ['DISPOSED_STOCK_STATUS_CD', 'ZONE_STOP_REASON_CD', 'VERIFICATION_RESULT_CD']  # 2026-12-25 4차 다음 줄. 번호는 늦은 블록 3의 정책값 뒤
g, c = WMS_FIRST_G, WMS_FIRST_C
G0, C0 = g, c
GID, CODEID = {}, {}
for x in G:
    if x[1] in WMS_LATE3_COLS or x[1] in P4_COLS or x[1] in P2_COLS: continue
    GID[x[0]] = g; g += 1
    for v in x[7]:
        if (x[1], v[0]) in WMS_LATE_VALS or x[1] in WMS_LATE2_COLS: continue
        CODEID[(x[0], v[0])] = c; c += 1
_GN = {x[1]: x[0] for x in G}
for col, code in WMS_LATE_VALS:
    assert any(v[0] == code for v in CODES[col]), (col, code)
    CODEID[(_GN[col], code)] = c; c += 1
assert c - 1 <= WMS_LATE_LAST_C, f'WMS 늦은 값이 블록 값 자리({WMS_LATE_LAST_C})를 넘음: 다음 빈 블록에서 받게 고친다'
LG, LC = g - 1, c - 1
assert LG <= 1540, '창고 그룹 블록(1521~1540)을 넘음'
c2 = WMS_LATE2_FIRST_C
for x in G:
    if x[1] not in WMS_LATE2_COLS: continue
    for v in x[7]: CODEID[(x[0], v[0])] = c2; c2 += 1
for x in G:
    if x[1] not in P2_COLS: continue
    GID[x[0]] = g; g += 1
    for v in x[7]: CODEID[(x[0], v[0])] = c2; c2 += 1
assert set(WMS_LATE2_COLS) <= {x[1] for x in G}
assert c2 - 1 <= WMS_LATE2_LAST_C, f'창고 늦은 값 블록 2({WMS_LATE2_FIRST_C}~{WMS_LATE2_LAST_C})를 넘음'
_oc2 = sorted(x for v in ALL for x in v['codes'].values() if WMS_LATE2_FIRST_C <= x <= WMS_LATE2_LAST_C)
assert not _oc2, f'다른 도메인 번호가 창고 늦은 값 블록 2와 겹침: {_oc2}'
LC2 = c2 - 1
g3, c3 = WMS_LATE3_FIRST_G, WMS_LATE3_FIRST_C
_gx = {x[1]: x for x in G}
assert set(WMS_LATE3_COLS) <= set(_gx), set(WMS_LATE3_COLS) - set(_gx)
for col in WMS_LATE3_COLS:  # core.py CODES 순서
    x = _gx[col]; GID[x[0]] = g3; g3 += 1
    for v in x[7]:
        if (col, v[0]) not in P4_LATE: CODEID[(x[0], v[0])] = c3; c3 += 1
PGID = g3; g3 += 1
PID = {}
for rr in POLICY: PID[rr[0]] = c3; c3 += 1
for col in P4_COLS:
    x = _gx[col]; GID[x[0]] = g3; g3 += 1
    for v in x[7]: CODEID[(x[0], v[0])] = c3; c3 += 1
for _pc, _pv in P4_LATE: CODEID[(_GN[_pc], _pv)] = c3; c3 += 1
LG3, LC3 = g3 - 1, c3 - 1
assert LG3 <= WMS_LATE3_LAST_G and LC3 <= WMS_LATE3_LAST_C, '창고 늦은 블록 3을 넘음'
assert not [v['gid'] for v in ALL if WMS_LATE3_FIRST_G <= v['gid'] <= WMS_LATE3_LAST_G] and not [x for v in ALL for x in v['codes'].values() if WMS_LATE3_FIRST_C <= x <= WMS_LATE3_LAST_C], '다른 도메인 번호가 창고 늦은 블록 3과 겹침'
_og = sorted(v['gid'] for v in ALL if G0 <= v['gid'] <= LG)
_oc = sorted(x for v in ALL for x in v['codes'].values() if C0 <= x <= WMS_LATE_LAST_C)
assert not _og and not _oc, f'다른 도메인 번호가 WMS 블록(그룹 {G0}~{LG}, 값 {C0}~{LC})과 겹침: 그룹 {_og}, 값 {_oc}. 그 도메인 생성기에서 WMS 블록 뒤 번호를 받게 고친다'

COLMAP = {}
for x in G: COLMAP[x[1]] = {v[0]: CODEID[(x[0], v[0])] for v in x[7]}
for col, gname in PRD_REUSE.items(): COLMAP[col] = dict(PRD[gname]['codes'])
for col, gname in INV_REUSE.items(): COLMAP[col] = dict(INV[gname]['codes'])
for col, gname in DLV_REUSE.items(): COLMAP[col] = dict(DLV[gname]['codes'])
for col, src in WMS_SAME.items(): COLMAP[col] = dict(COLMAP[src])
assert set(COLMAP) == set(CODES), set(CODES) ^ set(COLMAP)

def il(s):
    s = html.escape(str(s)); p = s.split('`')
    s = ''.join(f'<code>{x.replace("_", "_<wbr>").replace(".", ".<wbr>")}</code>' if i % 2 else x for i, x in enumerate(p))
    return re.sub(r'\[(확인 필요[^\]]*|제안[^\]]*|미정|가정)\]', r'<span class="warn">[\1]</span>', s)
def ln(ko, en): return f'{il(ko)} <span class="en" style="display:inline-block">({il(en)})</span>'
def pn(p): return html.escape(p).replace('_', '_<wbr>')
def th(p, ko): return f'<th><span class="pc">{pn(p)}</span><br><span class="en">{il(ko)}</span></th>'
CKS = '<td class="ck">☐</td><td class="memo"></td>'
CSS = open(os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'prd', 'style.css'), encoding='utf-8').read()
NPV = len(POLICY); NPU = sum(1 for x in POLICY if x[3] == '')
NV = LC - C0 + 1 + (LC2 - WMS_LATE2_FIRST_C + 1) + (LC3 - WMS_LATE3_FIRST_C + 1) - NPV
CONFIRM = [
 ('코드 그룹 이름', '새 그룹 이름은 컬럼 이름에서 `_CD`를 뺀 것이다 (`WAREHOUSE_ROLE`, `WAREHOUSE_LOCATION_USAGE`, `WAREHOUSE_LOCATION_STOP_REASON`, 2026-12-12 `ITEM_STOP_REASON`, `SUPPLY_ITEM_TYPE`, `STOCK_UNIT`). 다른 도메인 그룹 이름과 겹치지 않는다(생성기가 검사).'),
 ('운영자재 종류 ATTR1', '`SUPPLY_ITEM_TYPE`의 `ATTR1`에 대분류 `PACKAGING`(포장재)·`REPAIR_MATERIAL`(수선 부자재)을 적는다. 운영자재 원장 사유와 대조한다 (WC-114 A). 값 9개는 [제안].'),
 ('늦은 값 번호', '사은품·운영자재 마스터의 새 그룹 3개(`ITEM_STOP_REASON`, `SUPPLY_ITEM_TYPE`, `STOCK_UNIT`)는 창고 그룹 블록에서 그룹 번호를 받고, 값 16개는 창고 값 자리가 차서 통계 블록 뒤 103761~103776에서 받았다 (2026-12-12, 기존 번호 그대로).'),
 ('로케이션 용도 ATTR1', '`WAREHOUSE_LOCATION_USAGE`의 `ATTR1`에 대응하는 재고 수량 구분(재고 대사 버킷)을 적는다: 보관·피킹 `NORMAL`, 검수 대기 `INSPECTION_PENDING`, 보류 `HOLD`, 불량 `DEFECTIVE`, 반품 입고 `INSPECTION_PENDING` (WC-8 A). 값 설명 끝에 적었다.'),
 ('창고 본 설계 번호', f'본 설계(WC-129~WC-194)의 새 그룹 {len(WMS_LATE3_COLS)}개와 정책 그룹 `WAREHOUSE_POLICY`는 생산·소싱 블록 뒤 그룹 {WMS_LATE3_FIRST_G}~{LG3}, 값 {WMS_LATE3_FIRST_C}~{LC3}에서 받았다. 로케이션 용도 새 값 2개는 창고 값 블록 끝 번호다. 기존 번호는 그대로다.'),
 ('정책값', f'`WAREHOUSE_POLICY` {NPV}개 중 [미정] {NPU}개, 나머지는 [예]다 (CM-26 A).'),
 ('값 차수', '보류·반품 입고는 재고 2차 흐름이라 값 차수 2차, 나머지 창고·로케이션 값은 1차 (WC-12 A). 사은품 품목 그룹은 2차, 운영자재 품목과 창고 본 설계 그룹은 4차 (차수-6 A, 차수-7 A). 함께 쓰는 그룹은 가장 빠른 차수다.'),
]
def vphase_cell(col, code): return vph(col, code)
body = ('<h1>공통코드 (SYS_CODE) — 창고 도메인 코드 (제안)</h1>'
        '<div class="meta">자체 브랜드 패션 온라인몰 DB 설계 · MySQL 8.4 LTS (2026-12-03 Oracle 21c XE에서 전환, MY-1~MY-14) · 2026-12-05, 2026-12-12 · 창고 컬럼 검토 WC-1~WC-13, WC-101~WC-200, WC-266 기준 · 테이블 구조는 공통코드 정의서(<code>운영기반_컬럼정의서_검토용.pdf</code>)에 있다</div>'
        f'<div class="box">새 코드 그룹 {len(G)}개 + 창고 정책 그룹 1개 · 새 코드 값 {NV}개 + 정책값 {NPV}개 · '
        f'다른 도메인 그룹 재사용 2개(상품 공유 그룹 BOX_SIZE, 배송 PACK_VERIFICATION_METHOD, 원래 번호, WC-116 A, WC-164 A, WC-165 A)</div>'
        '<div class="box"><b>검토 방법</b><br>· 확정한 행은 확정 칸에 표시하고, 고칠 내용은 메모 칸에 적는다. 그룹은 <code>CODE_GROUP_ID</code>, 값은 <code>CODE_ID</code>로 알려 주면 된다. 컬럼정의서 코드 값 행의 메모 칸 숫자가 이 문서의 <code>CODE_ID</code>다.<br>'
        '· 코드 저장 방식 A (2026-11-22): 업무 테이블의 <code>_CD</code> 컬럼은 코드 문자열을 저장하고 FK는 걸지 않는다. CHECK 적용(Y) 그룹은 값을 업무 컬럼 CHECK에도 나열한다.<br>'
        '· 노란 행 / 빨간 표시: 결정 항목에 없던 제안이거나 확인이 필요한 것.<br>· 그룹 순서는 컬럼정의서의 테이블·컬럼 순서(지시 규칙 8)를 따른다. 그룹 차수는 그 그룹을 쓰는 컬럼 중 가장 빠른 차수다.<br>'
        '· 확정 칸은 이 문서에서 따로 확정하지 않았다.</div>')
body += '<h2>확인이 필요한 사항</h2><table><tr><th>No</th><th>항목</th><th>내용</th><th>확정</th><th>메모</th></tr>' + ''.join(
    f'<tr class="cf"><td class="n">Q{k}</td><td>{il(a)}</td><td>{il(b)}</td>{CKS}</tr>' for k, (a, b) in enumerate(CONFIRM, 1)) + '</table>'
body += '<h2 class="g t">1. 창고 도메인 코드 그룹 (SYS_CODE_GROUP 행)</h2>'
body += (f'<div class="box">{il(SEED_NOTE)}</div>' '<div class="box"><b>ID 값은 가상 값이다</b> <span class="warn">[가정]</span><br>'
         f'· 회원·상품·배송·주문·결제·재고 도메인 코드(마지막 그룹 {MG}, 마지막 값 {MC}, 재고 블록 값 자리는 102280까지)를 넣은 뒤, 창고 도메인 마이그레이션이 새 캐시 블록(20 단위)에서 번호를 받는다고 가정했다 (재고 IC-489 A와 같은 방식, 시작 번호 고정).<br>'
         f'· 결과: <code>CODE_GROUP_ID</code> {G0}~{LG}, <code>CODE_ID</code> {C0}~{LC}, 늦은 값 블록 2 {WMS_LATE2_FIRST_C}~{LC2} (2026-12-12, 창고 값 자리가 차서 통계 블록 뒤), 본 설계 블록 그룹 {WMS_LATE3_FIRST_G}~{LG3}·값 {WMS_LATE3_FIRST_C}~{LC3} (2026-12-12).</div>')
body += ('<table style="table-layout:fixed"><colgroup><col style="width:5%"><col style="width:17%"><col style="width:18%"><col style="width:5%"><col style="width:5%"><col style="width:4%"><col style="width:33%"><col style="width:4%"><col style="width:4%"><col style="width:5%"></colgroup><tr>'
         + th('CODE_GROUP_ID','그룹 ID') + th('CODE_GROUP_CD','그룹 코드') + th('CODE_GROUP_NM','한글 이름 (영문 이름)') + th('OWNER_DOMAIN_CD','소유 도메인')
         + th('CHECK_CONSTRAINT_YN','CHECK 적용') + '<th>차수</th>' + th('CODE_GROUP_DESC','설명 (쓰는 컬럼)') + th('USE_YN','사용') + '<th>확정</th><th>메모</th></tr>')
for gc, col, ko, en, cols, ck, ph, vals in G:
    cf = ' class="cf"' if col in GROUP_NAME else ''
    body += (f'<tr{cf}><td class="n">{GID[gc]}</td><td class="p">{pn(gc)}</td><td>{ln(ko, en)}</td><td class="ty">SCM</td><td class="n">{ck}</td><td class="n">{ph}</td>'
             f'<td>{il(cols + (" · " + _fmt(ATTR_FMT[col]) if col in ATTR_FMT else ""))}</td><td class="n">Y</td>{CKS}</tr>')
body += (f'<tr><td class="n">{PGID}</td><td class="p">{pn("WAREHOUSE_POLICY")}</td><td>{ln("창고 정책 기준값", "Warehouse Policy Threshold")}</td><td class="ty">SCM</td><td class="n">N</td><td class="n">4차</td>'
         f'<td>{il("컬럼 없음 (애플리케이션·배치 판단 로직, CM-15 A). `ATTR1` 값, `ATTR2` 단위, `ATTR3` 형식")}</td><td class="n">Y</td>{CKS}</tr>')
body += '</table>'
body += '<h2 class="g t">2. 코드 값 (SYS_CODE 행)</h2>'
def vtable(gid, gc, ko, ck, col, rows):
    s = f'<div style="page-break-inside:avoid"><h3>CODE_GROUP_ID {gid} · {gc} — {il(ko)} <span style="font-weight:400;color:#666">· CHECK {ck}</span></h3>'
    s += ('<table style="table-layout:fixed"><colgroup><col style="width:7%"><col style="width:7%"><col style="width:19%"><col style="width:21%"><col style="width:31%"><col style="width:4%"><col style="width:4%"><col style="width:4%"><col style="width:4%"><col style="width:5%"></colgroup><tr>'
          + th('CODE_ID','코드 ID') + th('CODE_GROUP_ID','그룹 ID') + th('CODE_CD','코드 값') + th('CODE_NM','한글 이름 (영문 이름)') + th('CODE_DESC','설명')
          + th('SORT_SN','정렬') + '<th>차수</th>' + th('USE_YN','사용') + '<th>확정</th><th>메모</th></tr>')
    for cid, cd, k, e, d, sn in rows:
        cf = ' class="cf"' if '[확인' in d else ''
        s += (f'<tr{cf}><td class="n">{cid}</td><td class="n">{gid}</td><td class="p">{pn(cd)}</td><td>{ln(k, e)}</td><td>{il(d)}</td>'
              f'<td class="n">{sn}</td><td class="n">{vph(col, cd)}</td><td class="n">Y</td>{CKS}</tr>')
    return s + '</table></div>'
for gc, col, ko, en, cols, ck, ph, vals in G:
    body += vtable(GID[gc], gc, ko, ck, col, [(CODEID[(gc, v[0])], v[0], v[1], v[2], v[3], v[4]) for v in vals])
body += '<h2 class="g t">3. 창고 정책 기준값 (WAREHOUSE_POLICY)</h2>'
body += ('<table style="table-layout:fixed"><colgroup><col style="width:7%"><col style="width:26%"><col style="width:24%"><col style="width:8%"><col style="width:8%"><col style="width:27%"></colgroup><tr>' + th('CODE_ID','코드 ID') + th('CODE_CD','코드 값') + th('CODE_NM','한글 이름 (영문 이름)') + th('ATTR1','값') + th('ATTR2','단위') + th('CODE_DESC','설명') + '</tr>')
for k, ko, en, v, u, bs, ds in POLICY:
    body += f'<tr{"" if v else " class=cf"}><td class="n">{PID[k]}</td><td class="p">{pn(k)}</td><td>{ln(ko, en)}</td><td class="n">{v or "[미정]"}</td><td class="ty">{u}</td><td>{il(ds)} ({bs})</td></tr>'
body += '</table>'
open(os.path.join(OUT, 'cmm.html'), 'w', encoding='utf-8').write(f'<!doctype html><html lang="ko"><head><meta charset="utf-8"><title>SYS_CODE 창고 도메인 코드</title><style>{CSS}</style></head><body>{body}</body></html>')
json.dump({'groups': {**{x[0]: {'gid': GID[x[0]], 'codes': {v[0]: CODEID[(x[0], v[0])] for v in x[7]}} for x in G}, 'WAREHOUSE_POLICY': {'gid': PGID, 'codes': PID}}, 'col_codes': COLMAP},
          open(os.path.join(OUT, 'code_ids_wms.json'), 'w', encoding='utf-8'), ensure_ascii=False)
print('groups', len(G), 'values', NV, 'gid', G0, LG, 'cid', C0, LC, 'late2', WMS_LATE2_FIRST_C, LC2, 'late3', WMS_LATE3_FIRST_G, LG3, WMS_LATE3_FIRST_C, LC3)
import sys as _s, os as _o; _s.path.insert(0, _o.path.join(_o.path.dirname(_o.path.abspath(__file__)), '..', 'util')); import build_state as _bs; _bs.codes_file(os.path.join(OUT, 'cmm.html'))  # DB에 들어 있는 값 수 (2026-12-25)
