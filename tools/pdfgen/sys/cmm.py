# 시스템(SYS) 도메인 공통코드 (SYS_CODE) PDF용 HTML과 code_ids_sys.json을 만든다 (2026-12-05 시스템 컬럼 검토 SY-1~SY-51, SY-33~SY-51은 2026-12-06).
# 사용: python3 cmm.py <정의서 출력 폴더> <회원 code_ids.json> <상품> <배송> <주문> <결제> <재고> <WMS> <공통 code_ids_cmm.json> <관리자 code_ids_adm.json>
# <정의서 출력 폴더>에 cmm.html과 code_ids_sys.json을 쓴다. sys/render.py가 같은 폴더의 code_ids_sys.json을 읽는다.
# 번호는 관리자 블록(그룹 1561~1580, 값 102461~102520) 다음 블록에서 받고 시작 번호를 고정한다(SY-26 A, 반영 때 다시 고른 A: 값 102521~).
# 회원 그룹 재사용: 판매 채널 SALES_CHANNEL(1001), 운영체제 OPERATING_SYSTEM(1002), 개인정보 보유 사유 PII_RETENTION_REASON(1007)은 원래 번호.
# 컬럼 없는 그룹: 데이터 변경 대상 DATA_CHANGE_TARGET과 기록 방식 DATA_CHANGE_RECORD_MODE(SY-6 A), 시스템 정책 SYSTEM_POLICY(CM-15 A 형식).
import sys, os, re, html, json
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from data import LATE_VALS17, LATE_FIXED, T, CODES, TABLE_GROUPS, PHASE, PHASE_COL, CODE_PHASE, POLICY, REUSE, GROUP_NAME, DATA_CHANGE_TARGET, DATA_CHANGE_RECORD_MODE, LATE_VALS, RETIRED_VALS, DCT_LATE, LATE_VALS2, DCT_LATE3, LATE_VALS3, DCT_LATE4, LATE_VALS5, DCT_LATE5, DCT_LATE13, LATE_VALS6, DCT_LATE6, LATE_VALS7, LATE_VALS8, LATE_VALS9, LATE_VALS10, LATE_VALS11, LATE_VALS12, LATE_VALS13, LATE_VALS14, LATE_VALS15, DCT_LATE7, DCT_LATE8, DCT_LATE9, DCT_LATE10, DCT_LATE11, DCT_LATE12, DCT_LATE14, LATE_VALS16
OUT = sys.argv[1]
J = [json.load(open(p, encoding='utf-8')) for p in sys.argv[2:11]]
MBR = J[0]
OTHERS = [J[0]] + [j['groups'] for j in J[1:]]
EXTRA = [{'gid': 0, 'codes': J[3]['pii_values']['codes']}, {'gid': 0, 'codes': J[4]['added_values']}, {'gid': 0, 'codes': J[8]['added_values']}]  # 주문·결제·관리자가 회원 그룹에 더한 값

_by = {t['t']: t for t in T}
ORDER = [_by[n] for g, ns in TABLE_GROUPS for n in ns]
sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'util')); import phase_plan as _PP  # 차수 계획표 (차수-1 B, 3단계 운영 기반 2026-12-15)
def tphase(t): return _PP.tphase(t, PHASE)
def cphase(t, c): return PHASE_COL.get((t, c), tphase(t))
USES = {}
for t in ORDER:
    for _g, cs in t['cols']:
        for c in cs:
            if c[0] in CODES: USES.setdefault(c[0], []).append((t['t'], c))
assert set(CODES) == set(USES), set(CODES) ^ set(USES)
for c, g in REUSE.items():  # 재사용 값은 회원 그룹 값과 같아야 한다 (APP_OS_CD는 iOS·Android만)
    assert all(v[0] in MBR[g]['codes'] for v in CODES[c]), (c, g)

def vph(col, code):
    ps = [CODE_PHASE.get((col, code), cphase(t, c[0])) for t, c in USES[col]]
    return _PP.earliest(ps)

G = []  # (그룹 코드, 컬럼, 한글, 영문, 쓰는 곳, CHECK, 차수, 값)
for col in USES:
    if col in REUSE: continue
    gc = GROUP_NAME.get(col, col[:-3])
    uses = USES[col]
    ko = re.sub(r'\s*코드(?=\s*\(|$)', '', uses[0][1][1]); en = re.sub(r'\s*Code(?=\s*\(|$)', '', uses[0][1][2])
    if col == 'TARGET_TABLE_NM': ko, en = '범용 상태 이력 대상 테이블', 'Status History Target Table'
    ck = 'Y' if any('CK' in c[6] for _, c in uses) else 'N'
    ph = _PP.earliest(cphase(t, c[0]) for t, c in uses)
    G.append((gc, col, ko, en, ', '.join(f'`{t}.{c[0]}`' for t, c in uses), ck, ph, list(CODES[col])))
# 컬럼 없는 그룹 (SY-6 A): 기록 방식, 데이터 변경 대상(코드 = 일련 키 DCT_0001, ATTR1 테이블, ATTR2 컬럼, ATTR3 기록 방식, ATTR4 차수)
def _dct_phase(tn):  # 대상 테이블 차수: 1차 테이블은 아래 표, 나머지는 차수 계획표 (3단계 운영 기반 2026-12-15)
    if tn in _PP.PLAN: return _PP.PLAN[tn]
    return {'MBR_MEMBER': '1차', 'MBR_MEMBER_DETAIL': '1차', 'MBR_LOGIN_ACCOUNT': '1차', 'PRD_SKU': '1차', 'INV_STOCK': '1차', 'SYS_CODE': '1차', 'SYS_CODE_GROUP': '1차', 'PRM_DISCOUNT_POLICY': '2차',
            'PRD_STYLE': '1차', 'PRD_STYLE_CONTENT': '1차', 'PRD_STYLE_SALE_DETAIL': '1차', 'PRD_SET_COMPONENT': '1차', 'PRD_STYLE_MEDIA': '1차',
            'PRM_DISPLAY_SECTION': '2차', 'PRM_DISPLAY_SECTION_ITEM': '2차', 'PRM_REVIEW': '2차', 'CLM_INQUIRY': '2차', 'SCM_FREEBIE_ITEM': '2차', 'SCM_SUPPLY_ITEM': '2차',
            'SCM_SETTLEMENT_AFFILIATE': '2차', 'SCM_SETTLEMENT_PG_FEE_CONTRACT': '2차',  # SY-62 A (2026-12-12)
            'SCM_SUPPLIER': '2차',  # SY-67 A (2026-12-12)
            'PRD_BRAND': '1차', 'PRD_SEASON': '1차', 'PRD_CATEGORY': '1차', 'PRD_COLOR': '1차', 'PRD_PRICE_HIST': '1차', 'SCM_WAREHOUSE': '1차',  # SY-69 A (2026-12-13)
            'DLV_WAYBILL_ACCIDENT': '2차', 'DLV_PICKUP_WAYBILL_ACCIDENT': '2차'}[tn]  # SY-65 A (2026-12-12)
    # 차수: 상품 PC-326 A (2026-12-07), SY-58 A·SY-59 A (2026-12-10)
MODE_G = ('DATA_CHANGE_RECORD_MODE', None, '데이터 변경 기록 방식', 'Data Change Record Mode',
          '`DATA_CHANGE_TARGET` 값 행의 `ATTR3_VAL` (컬럼 없음, SY-6 A)', 'N', '1차', [(c, k, e, d, n * 10) for n, (c, k, e, d) in enumerate(DATA_CHANGE_RECORD_MODE, 1)])
DCT = [(f'DCT_{n:04d}', tn, cn, ko, en, mode, basis, _dct_phase(tn), n * 10) for n, (tn, cn, ko, en, mode, basis) in enumerate(DATA_CHANGE_TARGET, 1)]
for r in DCT: assert len(r[0]) <= 50
assert len({(r[1], r[2]) for r in DCT}) == len(DCT), '같은 (테이블, 컬럼)이 두 번'
G.append(MODE_G)
assert len({x[0] for x in G}) == len(G)
import os as _cno, sys as _cns; _cns.path.insert(0, _cno.path.join(_cno.path.dirname(_cno.path.abspath(__file__)), '..', 'util')); import code_names as _CN; G = _CN.pin(G, 2)  # 그룹 한글 이름 고정 (공통 명명 정책 2026-12-21)
_clash = ({x[0] for x in G} | {'DATA_CHANGE_TARGET', 'SYSTEM_POLICY'}) & set().union(*[set(o) for o in OTHERS])
assert not _clash, f'다른 도메인 그룹 이름과 겹침: {_clash} (GROUP_NAME에 다른 이름을 준다)'
ALL = [v for o in OTHERS for v in o.values()] + EXTRA
MG = max(v['gid'] for v in ALL); MC = max(x for v in ALL for x in v['codes'].values())
# 시작 번호 고정: 관리자 값 자리(102520) 다음. 값 자리는 102680까지(20 단위 블록 8개).
SYS_FIRST_G, SYS_FIRST_C = 1581, 102521
# 머리말의 "마지막 번호"는 이 블록 앞 번호만 센다. 블록 뒤에 늦게 받은 다른 도메인 번호(회원 V8 102981~ 등)는 뺀다 (2026-12-06)
MG = max(v['gid'] for v in ALL if v['gid'] < SYS_FIRST_G); MC = max(x for v in ALL for x in v['codes'].values() if x < SYS_FIRST_C)
SYS_LAST_C = 102680
g, c = SYS_FIRST_G, SYS_FIRST_C
G0, C0 = g, c
GID, CODEID = {}, {}
SYS_P2_NEW = {'EXTENSION_REASON': (2256, 106661)}  # 회원 C-343 A (2026-12-25, 번호는 2번이 줌). 앞 그룹의 번호를 밀지 않게 따로 받는다
for x in G:
    if x[0] in SYS_P2_NEW:
        GID[x[0]] = SYS_P2_NEW[x[0]][0]
        for _n, v in enumerate(x[7]): CODEID[(x[0], v[0])] = SYS_P2_NEW[x[0]][1] + _n
        continue
    if x[0] == 'SEARCH_SORT_METHOD':   # 검색-임시 A (2026-12-25): 9번의 3차 새 블록
        GID[x[0]] = 2175; CODEID.update({(x[0], v[0]): 106088 + k for k, v in enumerate(x[7])}); assert len(x[7]) == 2; continue
    GID[x[0]] = g; g += 1
    for v in x[7]:
        if (x[0], v[0]) in LATE_VALS17 or (x[0], v[0]) in LATE_FIXED or (x[0], v[0]) in LATE_VALS or (x[0], v[0]) in LATE_VALS2 or (x[0], v[0]) in LATE_VALS3 or (x[0], v[0]) in LATE_VALS5 or (x[0], v[0]) in LATE_VALS6 or (x[0], v[0]) in LATE_VALS7 or (x[0], v[0]) in LATE_VALS8 or (x[0], v[0]) in LATE_VALS9 or (x[0], v[0]) in LATE_VALS10 or (x[0], v[0]) in LATE_VALS11 or (x[0], v[0]) in LATE_VALS12 + LATE_VALS13 + LATE_VALS14 + LATE_VALS15 + LATE_VALS16: continue
        CODEID[(x[0], v[0])] = c; c += 1
    c += len(RETIRED_VALS.get(x[0], []))  # 뺀 값의 번호는 다시 쓰지 않는다 (SY-39 B)
GID['DATA_CHANGE_TARGET'] = g; g += 1
NDCT0 = len(DATA_CHANGE_TARGET) - len(DCT_LATE) - len(DCT_LATE3) - len(DCT_LATE4) - len(DCT_LATE5) - len(DCT_LATE6) - len(DCT_LATE7) - len(DCT_LATE8) - len(DCT_LATE9) - len(DCT_LATE10) - len(DCT_LATE11) - len(DCT_LATE12) - len(DCT_LATE13) - len(DCT_LATE14)  # 처음 시드 수, 뒤는 늦은 블록
NDCT2 = NDCT0 + len(DCT_LATE)  # 늦은 블록 3 시작
NDCT3 = NDCT2 + len(DCT_LATE3)  # 늦은 블록 4 시작 (상품 PC-326 A)
NDCT4 = NDCT3 + len(DCT_LATE4)  # 늦은 블록 5 시작 (SY-58 A·SY-59 A)
NDCT5 = NDCT4 + len(DCT_LATE5)  # 늦은 블록 5의 창고 WC-126 A 몫 시작
NDCT6 = NDCT5 + len(DCT_LATE6)  # 늦은 블록 6 (SY-62 A)
NDCT7 = NDCT6 + len(DCT_LATE7)  # 늦은 블록 7 (SY-65 A)
NDCT8 = NDCT7 + len(DCT_LATE8)  # 늦은 블록 8 (SY-67 A)
NDCT9 = NDCT8 + len(DCT_LATE9)  # 늦은 블록 9 (SY-69 A)
NDCT10 = NDCT9 + len(DCT_LATE10)  # 늦은 블록 9 끝 (차수-16 A)
NDCT11 = NDCT10 + len(DCT_LATE11)  # 늦은 블록 10 (SY-78 A)
for r in DCT[:NDCT0]: CODEID[('DATA_CHANGE_TARGET', r[0])] = c; c += 1
GID['SYSTEM_POLICY'] = g; g += 1
for r in POLICY:
    if ('SYSTEM_POLICY', r[0]) in LATE_VALS or ('SYSTEM_POLICY', r[0]) in LATE_FIXED: continue
    CODEID[('SYSTEM_POLICY', r[0])] = c; c += 1
for k in LATE_VALS:  # 나중에 더한 값 (2026-12-06), 기존 번호 그대로
    assert k not in CODEID, k
    CODEID[k] = c; c += 1
assert all(k in CODEID for k in LATE_VALS)
assert c - 1 <= SYS_LAST_C, f'시스템 코드 값이 블록 값 자리({SYS_LAST_C})를 넘음'
assert g - 1 <= 1620, '시스템 그룹 블록(1581~1620)을 넘음'
# 늦은 블록 (2026-12-06 회원 C-257 재확인 A): 시스템 값 자리가 차서 알림 블록(값 102721~102800, ntf/cmm.py 고정) 다음 20 단위 블록에서 받는다. 다른 도메인 번호와 겹치면 멈춘다.
DCT_LATE_FIRST_C, DCT_LATE_LAST_C = 102801, 102820
_other = {x for v in ALL for x in v['codes'].values()}  # 관리자 늦은 블록(102821~)이 이 블록 뒤에 있어 최대값이 아니라 범위 겹침으로 본다 (SY-45 A)
assert not any(DCT_LATE_FIRST_C <= x <= DCT_LATE_LAST_C for x in _other), f'다른 도메인 번호가 시스템 늦은 블록({DCT_LATE_FIRST_C}~{DCT_LATE_LAST_C})과 겹침'
_lc = DCT_LATE_FIRST_C
for r in DCT[NDCT0:NDCT2]: CODEID[('DATA_CHANGE_TARGET', r[0])] = _lc; _lc += 1
for k in LATE_VALS2:  # SY-41·SY-42·SY-44 작업 유형 (SY-45 A), SY-46 재사용 금지 유형
    assert k not in CODEID, k
    CODEID[k] = _lc; _lc += 1
assert _lc - 1 <= DCT_LATE_LAST_C, '시스템 늦은 블록 값 자리를 넘음'
# 늦은 블록 3 (2026-12-06 SY-54 A): 알림 늦은 블록(103141~103160) 다음 20 단위 블록. 재사용 금지 유형 → 데이터 변경 대상 순.
L3_FIRST_C, L3_LAST_C = 103161, 103180
assert not any(L3_FIRST_C <= x <= L3_LAST_C for x in _other), f'다른 도메인 번호가 시스템 늦은 블록 3({L3_FIRST_C}~{L3_LAST_C})과 겹침'
_l3 = L3_FIRST_C
for k in LATE_VALS3:
    assert k not in CODEID, k
    CODEID[k] = _l3; _l3 += 1
for r in DCT[NDCT2:NDCT3]: CODEID[('DATA_CHANGE_TARGET', r[0])] = _l3; _l3 += 1
assert _l3 - 1 <= L3_LAST_C, '시스템 늦은 블록 3 값 자리를 넘음'
# 늦은 블록 4 (2026-12-07 상품 PC-326 A): 늦은 블록 3 다음 20 단위 두 블록. 상품 데이터 변경 대상 29개.
L4_FIRST_C, L4_LAST_C = 103181, 103220
assert not any(L4_FIRST_C <= x <= L4_LAST_C for x in _other), f'다른 도메인 번호가 시스템 늦은 블록 4({L4_FIRST_C}~{L4_LAST_C})와 겹침'
_l4 = L4_FIRST_C
for r in DCT[NDCT3:NDCT4]: CODEID[('DATA_CHANGE_TARGET', r[0])] = _l4; _l4 += 1
assert _l4 - 1 <= L4_LAST_C, '시스템 늦은 블록 4 값 자리를 넘음'
# 늦은 블록 5 (2026-12-10 NT-48 A): 고객센터 블록(103640까지) 뒤. 재사용 금지·상태 이력 대상·외부 업체 유형 → 데이터 변경 대상 순.
L5_FIRST_C, L5_LAST_C = 103641, 103700
assert not any(L5_FIRST_C <= x <= L5_LAST_C for x in _other), f'다른 도메인 번호가 시스템 늦은 블록 5({L5_FIRST_C}~{L5_LAST_C})와 겹침'
_l5 = L5_FIRST_C
for k in LATE_VALS5:
    assert k not in CODEID, k
    CODEID[k] = _l5; _l5 += 1
for r in DCT[NDCT4:NDCT5]: CODEID[('DATA_CHANGE_TARGET', r[0])] = _l5; _l5 += 1
for k in LATE_VALS6:  # 통계 ST-33 C
    assert k not in CODEID, k
    CODEID[k] = _l5; _l5 += 1
for k in LATE_VALS7:  # 창고 WC-126 A (2026-12-12): 재사용 금지 유형 2, 외부 업체 유형 1 → 데이터 변경 대상 DCT_LATE6
    assert k not in CODEID, k
    CODEID[k] = _l5; _l5 += 1
for r in DCT[NDCT5:NDCT6]: CODEID[('DATA_CHANGE_TARGET', r[0])] = _l5; _l5 += 1
assert _l5 - 1 <= L5_LAST_C, '시스템 늦은 블록 5 값 자리를 넘음'
# 늦은 블록 6 (2026-12-12 SY-62 A·SY-63 A, 정산 넘김 받기): 정산 블록(값 103781~104020) 다음 20 단위 블록. 상태 이력 대상 3·재사용 금지 유형·분리 보관 사유·정보주체 유형 → 데이터 변경 대상 8개.
L6_FIRST_C, L6_LAST_C = 104021, 104040
assert not any(L6_FIRST_C <= x <= L6_LAST_C for x in _other), f'다른 도메인 번호가 시스템 늦은 블록 6({L6_FIRST_C}~{L6_LAST_C})과 겹침'
_l6 = L6_FIRST_C
for k in LATE_VALS8:
    assert k not in CODEID, k
    CODEID[k] = _l6; _l6 += 1
for r in DCT[NDCT6:NDCT7]: CODEID[('DATA_CHANGE_TARGET', r[0])] = _l6; _l6 += 1
assert _l6 - 1 <= L6_LAST_C, '시스템 늦은 블록 6 값 자리를 넘음'
# 늦은 블록 7 (2026-12-12 SY-64 A·SY-65 A, 배송 사고 넘김 받기): 배송 늦은 블록 2(값 104041~104060) 다음 20 단위 블록. 상태 이력 대상 2개 → 데이터 변경 대상 10개.
L7_FIRST_C, L7_LAST_C = 104061, 104080
assert not any(L7_FIRST_C <= x <= L7_LAST_C for x in _other), f'다른 도메인 번호가 시스템 늦은 블록 7({L7_FIRST_C}~{L7_LAST_C})과 겹침'
_l7 = L7_FIRST_C
for k in LATE_VALS9:
    assert k not in CODEID, k
    CODEID[k] = _l7; _l7 += 1
for r in DCT[NDCT7:NDCT8]: CODEID[('DATA_CHANGE_TARGET', r[0])] = _l7; _l7 += 1
assert _l7 - 1 <= L7_LAST_C, '시스템 늦은 블록 7 값 자리를 넘음'
# 늦은 블록 8 (2026-12-12 SY-66 A·SY-67 A, 생산·소싱 넘김 받기): 창고 본 설계 블록(값 104401~104600) 다음 40 단위 블록. 외부 업체 유형 4 → 재사용 금지 유형 2 → 상태 이력 대상 5 → 정보 주체 1 → 데이터 변경 대상 9개.
L8_FIRST_C, L8_LAST_C = 104601, 104640
assert not any(L8_FIRST_C <= x <= L8_LAST_C for x in _other), f'다른 도메인 번호가 시스템 늦은 블록 8({L8_FIRST_C}~{L8_LAST_C})과 겹침'
_l8 = L8_FIRST_C
for k in LATE_VALS10:
    assert k not in CODEID, k
    CODEID[k] = _l8; _l8 += 1
for r in DCT[NDCT8:NDCT9]: CODEID[('DATA_CHANGE_TARGET', r[0])] = _l8; _l8 += 1
for k in LATE_VALS11:  # 2026-12-13 SY-68 A: 창고 작업 헤더 상태 이력 대상 6개 (104622~)
    assert k not in CODEID, k
    CODEID[k] = _l8; _l8 += 1
assert _l8 - 1 <= L8_LAST_C, '시스템 늦은 블록 8 값 자리를 넘음'
# 늦은 블록 9 (2026-12-13 SY-69 A): 늦은 블록 8이 13자리만 남아 알림 늦은 블록 4(값 104641~104660) 뒤 104661~104700에서 받는다. 상품 마스터·창고·가격 이력 데이터 변경 대상 37개.
L9_FIRST_C, L9_LAST_C = 104661, 104700
assert not any(L9_FIRST_C <= x <= L9_LAST_C for x in _other), f'다른 도메인 번호가 시스템 늦은 블록 9({L9_FIRST_C}~{L9_LAST_C})와 겹침'
_l9 = L9_FIRST_C
for r in DCT[NDCT9:NDCT10]: CODEID[('DATA_CHANGE_TARGET', r[0])] = _l9; _l9 += 1
for k in LATE_VALS12:  # 2026-12-15 구현 IM-509 A 넘김: 작업 유형 1개
    assert k not in CODEID, k
    CODEID[k] = _l9; _l9 += 1
for r in DCT[NDCT10:NDCT11]: CODEID[('DATA_CHANGE_TARGET', r[0])] = _l9; _l9 += 1  # 2026-12-15 차수-16 A: 배송 사고 받은 금액 2개
assert _l9 - 1 <= L9_LAST_C, '시스템 늦은 블록 9 값 자리를 넘음'
# 늦은 블록 10 (2026-12-16 SY-78 A): 늦은 블록 9가 다 차서 주문 늦은 그룹(값 104701~104720) 뒤 104721~104740에서 받는다. 공통코드 그룹·값의 데이터 변경 대상 9개.
L10_FIRST_C, L10_LAST_C = 104721, 104740
assert not any(L10_FIRST_C <= x <= L10_LAST_C for x in _other), f'다른 도메인 번호가 시스템 늦은 블록 10({L10_FIRST_C}~{L10_LAST_C})과 겹침'
_l10 = L10_FIRST_C
NDCT12 = NDCT11 + len(DCT_LATE12)
for r in DCT[NDCT11:NDCT12]: CODEID[('DATA_CHANGE_TARGET', r[0])] = _l10; _l10 += 1
assert _l10 - 1 <= L10_LAST_C, '시스템 늦은 블록 10 값 자리를 넘음'
# 늦은 블록 11 (2026-12-25 마케팅·전시 2차 확정): 회원 V10 블록(값 105230까지) 뒤 105231~105240. 상태 이력 대상 1개, 재사용 금지 유형 2개.
assert not any(105231 <= x <= 105240 for x in _other), '다른 도메인 번호가 시스템 늦은 블록 11과 겹침'
for _i, k in enumerate(LATE_VALS13):
    assert k not in CODEID, k
    CODEID[k] = 105231 + _i
assert not set(LATE_FIXED.values()) & set(_other), '자리를 정해 준 값의 번호가 겹침'; CODEID.update(LATE_FIXED)  # 고객센터 CL-221 A(106001~), 회원 C-332 A(105904~)
NDCT13 = NDCT12 + len(DCT_LATE13)
for _i, r in enumerate(DCT[NDCT12:NDCT13], len(LATE_VALS13)): CODEID[('DATA_CHANGE_TARGET', r[0])] = 105231 + _i
assert 105231 + len(LATE_VALS13) + len(DCT_LATE13) + len(LATE_VALS15) - 1 <= 105240, '시스템 늦은 블록 11 값 자리를 넘음'
for _i, k in enumerate(LATE_VALS15, 105231 + len(LATE_VALS13) + len(DCT_LATE13)):
    assert k not in CODEID, k
    CODEID[k] = _i
# 늦은 블록 12 (2026-12-25, 2번이 준 자리 105901~105940): 4차 업체 반품의 상태 이력 대상
L12_FIRST_C, L12_LAST_C = 105901, 105940
assert not any(L12_FIRST_C <= x <= L12_LAST_C for x in _other), f'다른 도메인 번호가 시스템 늦은 블록 12({L12_FIRST_C}~{L12_LAST_C})와 겹침'
for _i, k in enumerate(LATE_VALS14):
    assert k not in CODEID, k
    CODEID[k] = 105919 + _i if _i else L12_FIRST_C   # 105902~105906은 알림과 배송이 쓴다(V100, V222, V226). 둘째부터 105920~ (10번과 정함, 2026-12-25)
for _i, r in enumerate(DCT[NDCT13:]): CODEID[('DATA_CHANGE_TARGET', r[0])] = 105911 + _i  # 데이터 변경 대상은 105911~ (2번이 나눔)
assert 105919 + len(LATE_VALS14) - 1 <= L12_LAST_C and 105911 + len(DCT_LATE14) - 1 < 105920, '시스템 늦은 블록 12 값 자리를 넘음'
# 회원 2차 뒤 묶음의 상태 이력 대상 (2번이 나눈 106401~106600의 끝)
assert not any(106581 <= x <= 106600 for x in _other), '다른 도메인 번호가 106581~106600과 겹침'
for _i, k in enumerate(LATE_VALS16):
    assert k not in CODEID, k
    CODEID[k] = 106581 + _i
for k, _i in LATE_VALS17.items():
    assert k not in CODEID and _i not in _other, k
    CODEID[k] = _i
LG, LC = g - 1, c - 1
_og = sorted(v['gid'] for v in ALL if G0 <= v['gid'] <= LG)
_oc = sorted(x for v in ALL for x in v['codes'].values() if C0 <= x <= SYS_LAST_C)
assert not _og and not _oc, f'다른 도메인 번호가 시스템 블록(그룹 {G0}~{LG}, 값 {C0}~{SYS_LAST_C})과 겹침: 그룹 {_og}, 값 {_oc}'

COLMAP = {}
for x in G:
    if x[1]: COLMAP[x[1]] = {v[0]: CODEID[(x[0], v[0])] for v in x[7]}
for col, gname in REUSE.items(): COLMAP[col] = {v[0]: MBR[gname]['codes'][v[0]] for v in CODES[col]}
assert set(COLMAP) == set(CODES), set(CODES) ^ set(COLMAP)

def il(s):
    s = html.escape(str(s)); p = s.split('`')
    s = ''.join(f'<code>{x.replace("_", "_<wbr>").replace(".", ".<wbr>")}</code>' if i % 2 else x for i, x in enumerate(p))
    return re.sub(r'\[(확인 필요[^\]]*|제안[^\]]*|미정|가정|예)\]', r'<span class="warn">[\1]</span>', s)
def ln(ko, en): return f'{il(ko)} <span class="en" style="display:inline-block">({il(en)})</span>'
def pn(p): return html.escape(p).replace('_', '_<wbr>')
def th(p, ko): return f'<th><span class="pc">{pn(p)}</span><br><span class="en">{il(ko)}</span></th>'
CKS = '<td class="ck">☐</td><td class="memo"></td>'
CSS = open(os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'prd', 'style.css'), encoding='utf-8').read()
NV = LC - C0 + 1 + (len(DCT) - NDCT0) + len(LATE_VALS2) + len(LATE_VALS3) + len(LATE_VALS5) + len(LATE_VALS6) + len(LATE_VALS7) + len(LATE_VALS8) + len(LATE_VALS10) + len(LATE_VALS11) + len(LATE_VALS12) + len(LATE_VALS13) + len(LATE_VALS14) + len(LATE_VALS15) + len(LATE_VALS16) + len(LATE_VALS9) + len(LATE_FIXED); NPV = len(POLICY); NPU = sum(1 for r in POLICY if r[3] == '')
CONFIRM = [
 ('코드 그룹 이름', '새 그룹 이름은 컬럼 이름에서 `_CD`를 뺀 것이다. 다른 도메인과 이름이 겹치는 4개는 이름을 바꿨다: 상태 이력 대상 `STATUS_HIST_TARGET`, 처리 결과 `PROCESS_RESULT`, 접속 실패 사유 `PII_ACCESS_FAILURE_REASON`, 인증번호 무효 사유 `VERIFICATION_INVALIDATION_REASON`(생성기가 겹침을 검사).'),
 ('재사용 그룹', '판매 채널(1001)·운영체제(1002)는 회원 그룹 번호 그대로 쓴다. 앱 운영체제는 운영체제 값 중 iOS·Android만 CHECK로 허용한다. 분리 보관의 개인정보 보유 사유는 회원 그룹 1007(주문·결제·관리자 값 포함)을 그대로 쓰고 새 값을 더하지 않았다.'),
 ('데이터 변경 대상 키', f'`DATA_CHANGE_TARGET` 값 코드는 일련 키(`DCT_0001`~)이고 테이블·컬럼은 `ATTR1`·`ATTR2`다(공통코드 코드 값 50자, CM-4 A, 반영 때 다시 물은 질문 답 A). 지금 {len(DCT)}개이고 나머지 지정 항목은 각 도메인을 다시 열 때 더한다.'),
 ('값 목록 확정', '관리자 작업 유형(16개, SY-41·SY-42·SY-44로 3개, 통계 ST-33 C로 `STAT_DOWNLOAD`를 더함), 조회 사유(9개), 접속 실패 사유(7개), 검색 화면 위치(6개)는 SY-37~SY-40으로 확정했다. 접속 실패 사유에서 뺀 `IP_NOT_ALLOWED`의 번호 102576은 다시 쓰지 않는다(`RETIRED_VALS`).'),
 ('정책값 [미정]', f'시스템 정책 그룹 `SYSTEM_POLICY` 값 {NPV}개 중 {NPU}개는 값을 정하지 않아 `ATTR1_VAL`을 비웠다(CM-26 A). 보관 기간 값은 회원 결정(26-3, 28-14, 28-16)이 정한 값이다.'),
]
body = ('<h1>공통코드 (SYS_CODE) — 시스템 도메인 코드 (제안)</h1>'
        '<div class="meta">자체 브랜드 패션 온라인몰 DB 설계 · MySQL 8.4 LTS (MY-1~MY-14) · 2026-12-05 · 시스템 컬럼 검토 SY-1~SY-81 기준 · 테이블 구조는 공통코드 정의서(CM-1~CM-30)를 따른다</div>'
        f'<div class="box">새 코드 그룹 {len(G)}개 + 데이터 변경 대상 그룹 1개 + 시스템 정책 그룹 1개 · 새 값 {NV - len(DCT) - NPV}개 + 데이터 변경 대상 {len(DCT)}개 + 정책값 {NPV}개 · 회원 그룹 재사용 3개(1001, 1002, 1007)</div>'
        '<div class="box"><b>검토 방법</b><br>· 확정한 행은 확정 칸에 표시하고, 고칠 내용은 메모 칸에 적는다. 컬럼정의서 코드 값 행의 메모 칸 숫자가 이 문서의 <code>CODE_ID</code>다.<br>'
        '· CHECK 적용(Y) 그룹은 값을 업무 컬럼 CHECK에도 나열한다. N 그룹(상태 이력 대상, 관리자 작업 유형, 변경 경로)은 앱 검사 + 매일 검증 (CM-12 A).<br>'
        '· 확정 칸은 이 문서에서 따로 확정하지 않았다.</div>')
body += '<h2>확인이 필요한 사항</h2><table><tr><th>No</th><th>항목</th><th>내용</th><th>확정</th><th>메모</th></tr>' + ''.join(
    f'<tr class="cf"><td class="n">Q{k}</td><td>{il(a)}</td><td>{il(b)}</td>{CKS}</tr>' for k, (a, b) in enumerate(CONFIRM, 1)) + '</table>'
body += '<h2 class="g t">1. 시스템 도메인 코드 그룹 (SYS_CODE_GROUP 행)</h2>'
body += ('<div class="box"><b>ID 값은 가상 값이다</b> <span class="warn">[가정]</span><br>'
         f'· 회원·상품·배송·주문·결제·재고·WMS·공통코드·관리자 번호(마지막 그룹 {MG}, 마지막 값 {MC}, 관리자 값 자리는 102520까지) 뒤 블록에서 번호를 받는다 (시작 번호 고정, SY-26 A).<br>'
         f'· 결과: <code>CODE_GROUP_ID</code> {G0}~{LG}(그룹 자리 1620까지), <code>CODE_ID</code> {C0}~{LC}(값 자리 {SYS_LAST_C}까지), 늦은 블록 {DCT_LATE_FIRST_C}~{_lc - 1}(데이터 변경 대상 회원 1차 항목(회원 C-257 재확인 A)과 관리자 작업 유형 3개(SY-45 A), 값 자리 {DCT_LATE_LAST_C}까지), 늦은 블록 3 {L3_FIRST_C}~{_l3 - 1}(프로모션 정책 번호 유형과 할인 정책 데이터 변경 대상 6개, SY-54 A, 값 자리 {L3_LAST_C}까지), 늦은 블록 4 {L4_FIRST_C}~{_l4 - 1}(상품 데이터 변경 대상 29개, 상품 PC-326 A, 값 자리 {L4_LAST_C}까지), 늦은 블록 5 {L5_FIRST_C}~{_l5 - 1}(전시·리뷰·고객센터 넘김의 재사용 금지 유형 5개·상태 이력 대상 5개·외부 업체 유형 3개와 데이터 변경 대상 28개, SY-56~SY-60 A, NT-48 A, '
         f'끝에 통계 ST-33 C 작업 유형 1개와 창고 WC-126 A 재사용 금지 유형 2개·외부 업체 유형 1개·데이터 변경 대상 7개, 값 자리 {L5_LAST_C}까지), 늦은 블록 6 {L6_FIRST_C}~{_l6 - 1}(정산 넘김의 상태 이력 대상 3개·재사용 금지 유형·분리 보관 사유·정보주체 유형과 데이터 변경 대상 8개, SY-62 A·SY-63 A, 값 자리 {L6_LAST_C}까지), 늦은 블록 7 {L7_FIRST_C}~{_l7 - 1}(배송 사고 넘김의 상태 이력 대상 2개와 데이터 변경 대상 10개, SY-64 A·SY-65 A, 값 자리 {L7_LAST_C}까지), 늦은 블록 8 {L8_FIRST_C}~{_l8 - 1}(생산·소싱 넘김의 외부 업체 유형 4개·재사용 금지 유형 2개·상태 이력 대상 5개·정보 주체 유형과 데이터 변경 대상 9개, SY-66 A·SY-67 A, 그 뒤 창고 작업 헤더 상태 이력 대상 6개, SY-68 A, 값 자리 {L8_LAST_C}까지), '
         f'늦은 블록 9 {L9_FIRST_C}~{_l9 - 1}(상품 마스터 4개·창고·가격 이력 종료 일시 데이터 변경 대상 SY-69 A와 작업 유형 `DATA_EXPORT` 구현 IM-509 A, 배송 사고 받은 금액 데이터 변경 대상 2개 차수-16 A, 값 자리 {L9_LAST_C}까지), 늦은 블록 10 {L10_FIRST_C}~{_l10 - 1}(공통코드 그룹·값의 이름·설명·정렬·사용 여부 데이터 변경 대상 9개 SY-78 A, 값 자리 {L10_LAST_C}까지).</div>')
body += ('<table style="table-layout:fixed"><colgroup><col style="width:5%"><col style="width:17%"><col style="width:18%"><col style="width:5%"><col style="width:5%"><col style="width:4%"><col style="width:33%"><col style="width:4%"><col style="width:4%"><col style="width:5%"></colgroup><tr>'
         + th('CODE_GROUP_ID','그룹 ID') + th('CODE_GROUP_CD','그룹 코드') + th('CODE_GROUP_NM','한글 이름 (영문 이름)') + th('OWNER_DOMAIN_CD','소유 도메인')
         + th('CHECK_CONSTRAINT_YN','CHECK 적용') + '<th>차수</th>' + th('CODE_GROUP_DESC','설명 (쓰는 컬럼)') + th('USE_YN','사용') + '<th>확정</th><th>메모</th></tr>')
def grow(gid, gc, ko, en, ck, ph, cols):
    return (f'<tr><td class="n">{gid}</td><td class="p">{pn(gc)}</td><td>{ln(ko, en)}</td><td class="ty">SYS</td><td class="n">{ck}</td><td class="n">{ph}</td>'
            f'<td>{il(cols)}</td><td class="n">Y</td>{CKS}</tr>')
for gc, col, ko, en, cols, ck, ph, vals in G: body += grow(GID[gc], gc, ko, en, ck, ph, cols)
body += grow(GID['DATA_CHANGE_TARGET'], 'DATA_CHANGE_TARGET', '데이터 변경 로그 대상 항목', 'Data Change Log Target Item', 'N', '1차', '컬럼 없음. `SYS_DATA_CHANGE_LOG`를 남길 (테이블, 컬럼) 목록 (SY-6 A). 3장')
body += grow(GID['SYSTEM_POLICY'], 'SYSTEM_POLICY', '시스템 정책 기준값', 'System Policy Threshold', 'N', '1차', '컬럼 없음 (애플리케이션·배치 판단 로직, CM-15 A). 4장')
for col, gname in REUSE.items():
    body += (f'<tr><td class="n">{MBR[gname]["gid"]}</td><td class="p">{pn(gname)}</td><td>{il("회원 그룹 재사용")}</td><td class="ty">MBR</td><td class="n">Y</td><td class="n">{vph(col, CODES[col][0][0])}</td>'
             f'<td>{il(", ".join(f"`{t}.{c[0]}`" for t, c in USES[col]) + " (원래 번호, 값은 회원 공통코드 PDF)")}</td><td class="n">Y</td>{CKS}</tr>')
body += (f'<tr><td class="n">{MBR["PII_RETENTION_REASON"]["gid"]}</td><td class="p">{pn("PII_RETENTION_REASON")}</td><td>{il("회원 그룹 재사용 (참조)")}</td><td class="ty">MBR</td><td class="n">Y</td><td class="n">1차</td>'
         f'<td>{il("`SYS_PII_ARCHIVE.PII_RETENTION_REASON_CD` (원래 번호, 새 값 없음)")}</td><td class="n">Y</td>{CKS}</tr>')
body += '</table>'
body += '<h2 class="g t">2. 코드 값 (SYS_CODE 행)</h2>'
def vtable(gid, gc, ko, ck, col, rows):
    s = f'<div style="page-break-inside:avoid"><h3>CODE_GROUP_ID {gid} · {gc} — {il(ko)} <span style="font-weight:400;color:#666">· CHECK {ck}</span></h3>'
    s += ('<table style="table-layout:fixed"><colgroup><col style="width:7%"><col style="width:7%"><col style="width:19%"><col style="width:21%"><col style="width:31%"><col style="width:4%"><col style="width:4%"><col style="width:4%"><col style="width:4%"><col style="width:5%"></colgroup><tr>'
          + th('CODE_ID','코드 ID') + th('CODE_GROUP_ID','그룹 ID') + th('CODE_CD','코드 값') + th('CODE_NM','한글 이름 (영문 이름)') + th('CODE_DESC','설명')
          + th('SORT_SN','정렬') + '<th>차수</th>' + th('USE_YN','사용') + '<th>확정</th><th>메모</th></tr>')
    for cid, cd, k, e, d, sn, ph in rows:
        s += (f'<tr><td class="n">{cid}</td><td class="n">{gid}</td><td class="p">{pn(cd)}</td><td>{ln(k, e)}</td><td>{il(d)}</td>'
              f'<td class="n">{sn}</td><td class="n">{ph}</td><td class="n">Y</td>{CKS}</tr>')
    return s + '</table></div>'
for gc, col, ko, en, cols, ck, ph, vals in G:
    body += vtable(GID[gc], gc, ko, ck, col, [(CODEID[(gc, v[0])], v[0], v[1], v[2], v[3], v[4], vph(col, v[0]) if col else ph) for v in vals])
body += '<h2 class="g t">3. 데이터 변경 로그 대상 항목 (SY-6 A)</h2>'
body += ('<div class="box">· 코드 값은 일련 키다. 공통코드 코드 값이 50자라 (테이블.컬럼)을 그대로 넣을 수 없어(반영 때 다시 물은 질문 답 A), <code>ATTR1_VAL</code> 테이블, <code>ATTR2_VAL</code> 컬럼, <code>ATTR3_VAL</code> 기록 방식(<code>DATA_CHANGE_RECORD_MODE</code>), <code>ATTR4_VAL</code> 차수로 둔다. '
         '앱은 (<code>ATTR1_VAL</code>, <code>ATTR2_VAL</code>)으로 찾고, 매일 검증 배치가 같은 (테이블, 컬럼)이 두 번 있는지와 그 컬럼이 실제로 있는지 본다.<br>'
         '· Flyway 시드로 넣고 화면에서 고치지 않는다 (SY-6 A). 각 도메인 정의서의 그 컬럼 설명에도 "데이터 변경 로그 대상"을 적는다(도메인을 다시 열 때).<br>'
         '· 각 도메인 원본이 컬럼 이름으로 적은 항목과 회원 26-1의 1차 항목 8개(회원 C-257, 번호는 늦은 블록)를 넣었다. 회원 2차 항목과 상품 16 B의 나머지 지정 항목은 그 도메인을 다시 열 때 더한다.</div>')
body += (f'<h3>CODE_GROUP_ID {GID["DATA_CHANGE_TARGET"]} · DATA_CHANGE_TARGET — 데이터 변경 로그 대상 항목 <span style="font-weight:400;color:#666">· CHECK N · 값 {len(DCT)}개</span></h3>'
         '<table style="table-layout:fixed"><colgroup><col style="width:7%"><col style="width:9%"><col style="width:17%"><col style="width:21%"><col style="width:6%"><col style="width:17%"><col style="width:4%"><col style="width:4%"><col style="width:4%"><col style="width:5%"></colgroup><tr>'
         + th('CODE_ID','코드 ID') + th('CODE_CD','코드 값') + th('ATTR1_VAL','테이블') + th('ATTR2_VAL','컬럼') + th('ATTR3_VAL','기록 방식')
         + th('CODE_NM','한글 이름 (근거)') + th('SORT_SN','정렬') + th('ATTR4_VAL','차수') + '<th>확정</th><th>메모</th></tr>')
for cd, tn, cn, ko, en, mode, basis, ph, sn in DCT:
    body += (f'<tr><td class="n">{CODEID[("DATA_CHANGE_TARGET", cd)]}</td><td class="p">{pn(cd)}</td><td class="p">{pn(tn)}</td><td class="p">{pn(cn)}</td><td class="n">{pn(mode)}</td>'
             f'<td>{ln(ko, en)}<br>{il(basis)}</td><td class="n">{sn}</td><td class="n">{ph}</td>{CKS}</tr>')
body += '</table>'
body += '<h2 class="g t">4. 시스템 정책 그룹 (CM-15 A~CM-17 A, SY-26 A)</h2>'
body += ('<div class="box">· 추가 속성은 다른 정책 그룹과 같다: <code>ATTR1_VAL</code> 정책값, <code>ATTR2_VAL</code> 단위(<code>POLICY_UNIT</code>), <code>ATTR3_VAL</code> 값 형식 (CM-17 A).<br>'
         f'· 값이 [미정]인 행은 <code>ATTR1_VAL</code>을 비워 두었다 (CM-26 A, {NPU}개). 1차 [예]는 남지 않는다: 구현 제안값(CM-40 A)은 공통코드 CM-51 A로, 인증번호 행 보관·점검 주기는 SY-77 A로 확정했다. 허용 범위가 있으면 설명 끝에 적었고(CM-56 A) 시드의 <code>ATTR4_VAL</code>·<code>ATTR5_VAL</code>이 된다. 삭제에 쓰는 보관 기간은 관리자 화면 값 수정 허용 여부가 N이다 (구현 IM-571 B).</div>')
body += (f'<h3>CODE_GROUP_ID {GID["SYSTEM_POLICY"]} · SYSTEM_POLICY — 시스템 정책 기준값 <span style="font-weight:400;color:#666">· 소유 SYS · 값 {NPV}개 (그중 [미정] {NPU}개)</span></h3>'
         '<table style="table-layout:fixed"><colgroup><col style="width:7%"><col style="width:20%"><col style="width:18%"><col style="width:6%"><col style="width:6%"><col style="width:6%"><col style="width:25%"><col style="width:4%"><col style="width:4%"><col style="width:4%"><col style="width:4%"></colgroup><tr>'
         + th('CODE_ID','코드 ID') + th('CODE_CD','정책 키') + th('CODE_NM','한글 이름 (영문 이름)') + th('ATTR1_VAL','값') + th('ATTR2_VAL','단위') + th('ATTR3_VAL','형식')
         + th('CODE_DESC','설명 (쓰는 테이블, 근거)') + th('SORT_SN','정렬') + '<th>차수</th><th>확정</th><th>메모</th></tr>')
for n, (k, rko, ren, v, ex, u, ty, tb, basis, desc, ph) in enumerate(POLICY, 1):
    vv = '[미정]' if v == '' else (v + (' [예]' if ex else ''))
    body += (f'<tr><td class="n">{CODEID[("SYSTEM_POLICY", k)]}</td><td class="p">{pn(k)}</td><td>{ln(rko, ren)}</td><td class="n">{il(vv)}</td>'
             f'<td class="n">{pn(u)}</td><td class="n">{pn(ty)}</td><td>{il(desc + f". 쓰는 곳: `{tb}` ({basis})")}</td><td class="n">{n * 10}</td><td class="n">{ph}</td>{CKS}</tr>')
body += '</table>'
open(os.path.join(OUT, 'cmm.html'), 'w', encoding='utf-8').write(f'<!doctype html><html lang="ko"><head><meta charset="utf-8"><title>SYS_CODE 시스템 도메인 코드</title><style>{CSS}</style></head><body>{body}</body></html>')
_grp = {x[0]: {'gid': GID[x[0]], 'codes': {v[0]: CODEID[(x[0], v[0])] for v in x[7]}} for x in G}
_grp['DATA_CHANGE_TARGET'] = {'gid': GID['DATA_CHANGE_TARGET'], 'codes': {r[0]: CODEID[('DATA_CHANGE_TARGET', r[0])] for r in DCT}}
_grp['SYSTEM_POLICY'] = {'gid': GID['SYSTEM_POLICY'], 'codes': {r[0]: CODEID[('SYSTEM_POLICY', r[0])] for r in POLICY}}
json.dump({'groups': _grp, 'col_codes': COLMAP}, open(os.path.join(OUT, 'code_ids_sys.json'), 'w', encoding='utf-8'), ensure_ascii=False)
print('groups', len(G) + 2, 'values', NV, 'dct', len(DCT), 'policy', NPV, 'undecided', NPU, 'gid', G0, LG, 'cid', C0, LC)
import sys as _s, os as _o; _s.path.insert(0, _o.path.join(_o.path.dirname(_o.path.abspath(__file__)), '..', 'util')); import build_state as _bs; _bs.codes_file(os.path.join(OUT, 'cmm.html'))  # DB에 들어 있는 값 수 (2026-12-25)
