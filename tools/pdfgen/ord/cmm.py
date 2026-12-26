# 주문 도메인 공통코드 (SYS_CODE) 가상 CODE_ID를 매겨 code_ids_ord.json을 만든다 (2026-12-05 사용자 지시 "메모에 코드 식별 번호 하나도 안 들어갔다. 넣어라").
# 사용: python3 cmm.py <정의서 출력 폴더> <회원 code_ids.json> <상품 code_ids_prd.json> <배송 code_ids_dlv.json>
# ord/render.py가 같은 폴더의 code_ids_ord.json을 읽어 정의서 코드 값 행의 메모 칸에 CODE_ID를 적는다.
# 방식은 배송 dlv/cmm.py(2026-12-04 답 "a, b, b")와 같다: 번호는 회원·상품·배송 마지막 번호 다음 20 단위 블록, 다른 도메인 그룹 재사용은 원래 번호.
import sys, os, json
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from data import T, CODES, REUSE, TABLE_GROUPS, _RETIRED_CODES
OUT = sys.argv[1]
MBR = json.load(open(sys.argv[2], encoding='utf-8'))
PRD = json.load(open(sys.argv[3], encoding='utf-8'))['groups']
DLV = json.load(open(sys.argv[4], encoding='utf-8'))['groups']
_by = {t['t']: t for t in T}
ORDER = [_by[n] for g, ns in TABLE_GROUPS for n in ns]
USES = []
for t in ORDER:
    for g, cs in t['cols']:
        for c in cs:
            if (t['t'], c[0]) == ('ORD_GUEST_ORDER_DETAIL', 'GUEST_CART_KEY_HASH'): USES.append('MEMBER_LINK_METHOD_CD')   # OC-390 A로 뺀 칸의 옛 자리. 번호를 비워 뒤 번호를 지킨다
            if c[0] in CODES and c[0] not in USES: USES.append(c[0])
for c in CODES:
    if c not in USES and c not in ('CONDITION_PAYMENT_METHOD_CD',): USES.append(c)  # 공통 컬럼(개인정보 보유 사유 등)
# 다른 도메인 그룹 재사용: 원래 번호 (값 목록이 같은지 검사)
MBR_REUSE = {'DELIVERY_PLACE_CD': 'DELIVERY_PLACE', 'ENTRANCE_ACCESS_METHOD_CD': 'ENTRANCE_ACCESS_METHOD', 'SALES_CHANNEL_CD': 'SALES_CHANNEL', 'CONDITION_PAYMENT_METHOD_CD': 'PAYMENT_METHOD', 'CONDITION_CARD_COMPANY_CD': 'CARD_COMPANY'}
PAY_LATER = {'CONDITION_EASY_PAY_PROVIDER_CD'}  # 결제 그룹 EASY_PAY_PROVIDER. 결제 번호는 주문 뒤에 매겨 여기서는 비워 둔다 (ddl/codes.py COL_GROUP이 잇는다)
PRD_REUSE = {'TAXATION_TYPE_CD': 'TAXATION_TYPE', 'CONSUMER_WITHDRAWAL_RESTRICTION_CD': 'CONSUMER_WITHDRAWAL_RESTRICTION'}
DLV_REUSE = {'DELIVERY_SERVICE_TYPE_CD': 'DELIVERY_SERVICE_TYPE'}  # OC-325 A: 배송 그룹 재사용 (배송 번호)
# 주문 안 재사용: 같은 값 목록을 쓰는 다른 이름 컬럼
ORD_SAME = {'BEFORE_REMOTE_AREA_CD': 'REMOTE_AREA_CD', 'AFTER_REMOTE_AREA_CD': 'REMOTE_AREA_CD',
            'BEFORE_STATUS_CD': 'ORDER_ITEM_STATUS_CD', 'AFTER_STATUS_CD': 'ORDER_ITEM_STATUS_CD'}
# 배송이 같은 이름으로 먼저 받은 그룹(값이 다름)은 주문 테이블 이름을 붙인다
GROUP_NAME = {'STATUS_CHANGE_REASON_CD': 'ORDER_ITEM_STATUS_CHANGE_REASON', 'STATUS_CORRECTION_TYPE_CD': 'ORDER_ITEM_STATUS_CORRECTION_TYPE'}
GROUP_NAME.update({'CHANGE_REASON_CD': 'ORDER_CHANGE_REASON', 'HOLD_REASON_CD': 'ORDER_HOLD_REASON'})  # 공통 명명 정책 (2026-12-21 승인 목록 NS-96~NS-109): 컬럼 이름은 그대로, 그룹 코드만
PII_COL, PII_GROUP = 'PII_RETENTION_REASON_CD', 'PII_RETENTION_REASON'  # 회원 그룹(선행 7)에 주문 값을 더한다
for c, g in MBR_REUSE.items(): assert list(MBR[g]['codes']) == [v[0] for v in CODES[c]], (c, g)
for c, g in PRD_REUSE.items(): assert set(v[0] for v in CODES[c]) <= set(PRD[g]['codes']), (c, g)  # 청약철회 제한은 NONE을 NULL로 저장해 값 하나가 적다
for c, g in ORD_SAME.items(): assert [v[0] for v in CODES[g]] == [v[0] for v in CODES[c]], (c, g)
for c, g in DLV_REUSE.items(): assert list(DLV[g]['codes']) == [v[0] for v in CODES[c]], (c, g)
for c in REUSE: assert c in MBR_REUSE or c in PRD_REUSE or c in DLV_REUSE or c in ORD_SAME or c in PAY_LATER, c
G = [c for c in USES if c not in MBR_REUSE and c not in PRD_REUSE and c not in DLV_REUSE and c not in ORD_SAME and c not in PAY_LATER and c != PII_COL]
NAME = {c: GROUP_NAME.get(c, c[:-3]) for c in G if c not in _RETIRED_CODES}
_clash = set(NAME.values()) & (set(MBR) | set(PRD) | set(DLV))
assert not _clash, _clash
def nxt_block(last, start, cache=20): return start + ((last - start) // cache + 1) * cache
ALL = list(MBR.values()) + list(PRD.values()) + list(DLV.values())
MG = max(v['gid'] for v in ALL); MC = max(x for v in ALL for x in v['codes'].values())
# 주문 블록 시작 번호는 고정한다 (2026-12-05: 상품 브랜드 그룹이 그룹 1301~1302·값 101481~101487을 먼저 받아, 그 다음 블록으로 다시 매김. 배송 dlv/cmm.py의 DLV_FIRST_G·C와 같은 방식).
# 처음 계산값(회원·상품·배송 최대 번호 다음 블록)과 같다. 다른 도메인이 코드를 더하면 이 블록 뒤 빈 블록에서 받아야 하고, 겹치면 아래 assert로 멈춘다.
ORD_FIRST_G, ORD_FIRST_C = 1321, 101501
# 머리말의 "마지막 번호"는 이 블록 앞 번호만 센다. 블록 뒤에 늦게 받은 다른 도메인 번호(회원 V8 102981~ 등)는 뺀다 (2026-12-06)
MG = max(v['gid'] for v in ALL if v['gid'] < ORD_FIRST_G); MC = max(x for v in ALL for x in v['codes'].values() if x < ORD_FIRST_C)
g, c = ORD_FIRST_G, ORD_FIRST_C
G0, C0 = g, c
GROUPS, COLMAP = {}, {}
# 다른 도메인 블록에서 번호를 받은 주문 그룹 값 (2026-12-10 OC-356 A): 접수 경로 `EMAIL`은 고객센터가 더한 값이라 번호는 고객센터 블록(cs/cmm.py LATE_ADD)이고,
# 주문 블록 번호를 밀지 않게 여기서는 매기지 않는다. 다른 도메인이 읽는 그룹 번호(groups)에도 넣지 않고 주문 정의서용 col_codes에만 넣는다.
OTHER_BLOCK_VALS = {('REQUEST_CHANNEL_CD', 'EMAIL'): 103569, ('HOLD_REASON_CD', 'EMPLOYEE_ELIGIBILITY_REVIEW'): 106673,
                     ('CHANGE_REASON_CD', 'EMPLOYEE_ELIGIBILITY_REVIEW'): 106693}
# 주문 블록(값 101660까지)이 차서 나중에 더한 그룹은 다른 도메인 블록 뒤 새 블록에서 받는다 (2026-12-13 OC-363 A: 그룹 1941, 값 104701~. 값 104661~104700은 시스템 늦은 블록 9가 먼저 잡아 그 뒤 20 단위 블록 104701~104720에서 받는다)
ORD_LATE_GROUPS = {'FREEBIE_RESERVATION_STATUS_CD': (1941, 104701)}
for col in G:
    if col in ORD_LATE_GROUPS: continue
    if col in _RETIRED_CODES: g += 1; c += len(_RETIRED_CODES[col]); continue
    codes = {}
    for v in CODES[col]:
        if (col, v[0]) in OTHER_BLOCK_VALS: continue
        codes[v[0]] = c; c += 1
    GROUPS[NAME[col]] = {'gid': g, 'codes': codes}; COLMAP[col] = dict(codes); g += 1
for col, (lg, lc) in ORD_LATE_GROUPS.items():
    codes = {v[0]: lc + i for i, v in enumerate(CODES[col])}
    GROUPS[NAME[col]] = {'gid': lg, 'codes': codes}; COLMAP[col] = dict(codes)
for (col, v), n in OTHER_BLOCK_VALS.items():
    assert any(x[0] == v for x in CODES[col]), (col, v)
    COLMAP[col][v] = n
pii = {}
for v in CODES[PII_COL]:
    assert v[0] not in MBR[PII_GROUP]['codes'], v[0]
    pii[v[0]] = c; c += 1
COLMAP[PII_COL] = pii
for col, gname in MBR_REUSE.items(): COLMAP[col] = dict(MBR[gname]['codes'])
for col, gname in PRD_REUSE.items(): COLMAP[col] = {v[0]: PRD[gname]['codes'][v[0]] for v in CODES[col]}
for col, gname in DLV_REUSE.items(): COLMAP[col] = dict(DLV[gname]['codes'])
for col, src in ORD_SAME.items(): COLMAP[col] = dict(COLMAP[src])
for col in PAY_LATER: COLMAP[col] = {}
assert set(COLMAP) == set(CODES), set(CODES) ^ set(COLMAP)
_og = sorted(v['gid'] for v in ALL if G0 <= v['gid'] <= g - 1)
_oc = sorted(x for v in ALL for x in v['codes'].values() if C0 <= x <= c - 1)
assert not _og and not _oc, f'다른 도메인 번호가 주문 블록(그룹 {G0}~{g - 1}, 값 {C0}~{c - 1})과 겹침: 그룹 {_og}, 값 {_oc}'
json.dump({'groups': GROUPS, 'pii_values': {'gid': MBR[PII_GROUP]['gid'], 'codes': pii}, 'col_codes': COLMAP,
           'reuse': {**{c: f'{g} (회원 {MBR[g]["gid"]})' for c, g in MBR_REUSE.items()}, **{c: f'{g} (상품 {PRD[g]["gid"]})' for c, g in PRD_REUSE.items()}, **{c: f'{g} (배송 {DLV[g]["gid"]})' for c, g in DLV_REUSE.items()}}},
          open(os.path.join(OUT, 'code_ids_ord.json'), 'w', encoding='utf-8'), ensure_ascii=False)
print('groups', len(NAME), 'values', c - C0, 'gid', G0, g - 1, 'cid', C0, c - 1)
