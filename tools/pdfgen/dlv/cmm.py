# 배송 도메인 공통코드 (SYS_CODE) PDF용 HTML과 code_ids_dlv.json을 만든다 (2026-12-04 사용자 답 "a, b, b": 번호는 상품 마지막 블록 뒤, 다른 도메인 재사용은 원래 번호, 공통코드 PDF도 만듦).
# 사용: python3 cmm.py <출력.html> <회원 code_ids.json> <상품 code_ids_prd.json> [<주문 code_ids_ord.json>]
# 주문 번호 파일을 주면 주문 그룹 재사용 값과 주문 값 복사의 번호를 채운다 (2026-12-05: 주문이 번호를 매겨 답 2 B대로 채움). 주문 ord/cmm.py는 이 파일의 code_ids_dlv.json을 겹침 검사에만 읽는다.
# code_ids_dlv.json은 출력 HTML과 같은 폴더에 쓴다. dlv/render.py가 같은 폴더(정의서 출력 폴더)에서 읽으므로 같은 폴더에 둔다.
import sys, os, re, html, json
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from data import T, CODES, REUSE, TABLE_GROUPS, PHASE, PHASE_COL
import data as _data; CBT, GBT = _data.CODES_BY_TABLE, _data.GROUP_BY_TABLE; GROUP_NAME = getattr(_data, 'GROUP_NAME', {})  # 컬럼 이름과 다른 그룹 코드 (공통 명명 정책 2026-12-21)
OUT = sys.argv[1]
MBR_IDS = json.load(open(sys.argv[2], encoding='utf-8'))
PRD_IDS = json.load(open(sys.argv[3], encoding='utf-8'))['groups']
_ORDJ = json.load(open(sys.argv[4], encoding='utf-8')) if len(sys.argv) > 4 else None
ORD_IDS = _ORDJ['groups'] if _ORDJ else {}
ORD_PII = _ORDJ['pii_values']['codes'] if _ORDJ else {}
import os as _o2, sys as _s2; _s2.path.insert(0, _o2.path.join(_o2.path.dirname(_o2.path.abspath(__file__)), '..', 'util')); from shared_groups import SHARED_SYS, SEED_NOTE, owner as _own, fmt as _fmt
ATTR_FMT = {'SHIPMENT_REQUEST_REASON_CD': [(1, 'INTEGER')], 'PICKUP_REASON_CD': [(1, 'INTEGER')], 'DELIVERY_SERVICE_TYPE_CD': [(1, 'TIME'), (2, 'INTEGER'), (3, 'TEXT')],
            'REMOTE_AREA_CD': [(1, 'INTEGER')], 'REQUEST_MANUAL_CHECK_REASON_CD': [(2, 'TEXT')], 'PICKUP_MANUAL_CHECK_REASON_CD': [(2, 'TEXT')],
            'SHIPMENT_MANUAL_CHECK_REASON_CD': [(2, 'TEXT')], 'SHIPMENT_WAYBILL_MANUAL_CHECK_REASON_CD': [(2, 'TEXT')], 'PICKUP_WAYBILL_MANUAL_CHECK_REASON_CD': [(2, 'TEXT')],
            'NON_ORDER_TYPE_CD': [(1, 'CODE', 'SETTLEMENT_ACCOUNT')]}  # 2026-12-07 DC-200 A, 비주문 유형 비용 계정 DC-206 A (2026-12-12)
SHARED_CMM = {'API_CALL_RESULT': '결제가 같은 그룹을 씀', 'SIGNATURE_VERIFICATION_RESULT': '결제가 같은 그룹을 쓰고 검증 대기 `PENDING`을 더함 (배송 CHECK에는 없음, 번호는 결제 공통코드 문서)'}  # 결제 답 3 A (2026-12-05)

_by = {t['t']: t for t in T}
ORDER = [_by[n] for g, ns in TABLE_GROUPS for n in ns]
def tphase(t): return PHASE.get(t, '2차')
def cphase(t, c): return PHASE_COL.get((t, c), tphase(t))
USES = {}
for t in ORDER:
    for g, cs in t['cols']:
        for c in cs:
            if c[0] in CODES and (t['t'], c[0]) not in GBT: USES.setdefault(c[0], []).append((t['t'], c))  # GBT: 같은 이름이지만 다른 그룹 (회수 요청 상품 취소 사유, 2차)
# 개인정보 보유 사유는 회원 그룹 `PII_RETENTION_REASON`(선행 7: 보유 기간은 SYS_CODE 하나, 법정 보유 코드는 도메인마다 추가)에 값을 더한다.
# 주문 값 복사(DC-27 B) 값 2개는 주문 도메인 값이라 주문이 번호를 매길 때 채우고(답 2 B), 배송 값 `NON_ORDER_DELIVERY`(DC-41 A)만 배송 블록에서 받는다.
PII_COL, PII_GROUP = 'PII_RETENTION_REASON_CD', 'PII_RETENTION_REASON'
PII_ORDER_VALS = {'ORDER_TRANSACTION', 'MINOR_ORDER'}
PII_TABLES = [t['t'] for t in ORDER if t['pii']]
# 다른 도메인 그룹 재사용 (data.py REUSE의 "그룹 (도메인)")
def src(col):
    g = REUSE[col]; m = re.match(r'(\S+) \((\S+)\)$', g); return m.group(1), m.group(2)
MBR_REUSE = {c: src(c)[0] for c in REUSE if src(c)[1] == '회원'}
PRD_REUSE = {c: src(c)[0] for c in REUSE if src(c)[1] == '상품'}
ORD_REUSE = {c: re.sub(r'_CD$', '', src(c)[0]) for c in REUSE if src(c)[1] == '주문'}  # 주문 그룹 이름 (`HOLD_RELEASE_REASON_CD (주문)` → `HOLD_RELEASE_REASON`)
DLV_REUSE = {c: src(c)[0] for c in REUSE if src(c)[1] == '배송'}
assert set(REUSE) == set(MBR_REUSE) | set(PRD_REUSE) | set(ORD_REUSE) | set(DLV_REUSE), REUSE
for c, g in MBR_REUSE.items(): assert list(MBR_IDS[g]['codes']) == [v[0] for v in CODES[c]], (c, g)
for c, g in PRD_REUSE.items(): assert list(PRD_IDS[g]['codes']) == [v[0] for v in CODES[c]], (c, g)
for c, g in DLV_REUSE.items(): assert [v[0] for v in CODES[g]] == [v[0] for v in CODES[c]], (c, g)
assert {v[0] for v in CODES[PII_COL]} - PII_ORDER_VALS == {'NON_ORDER_DELIVERY'}

# 새 그룹 (문서 순서 = 컬럼이 처음 나오는 순서). 그룹 이름은 컬럼 이름에서 `_CD`를 뺀 것
G = []
for col, uses in USES.items():
    if col in REUSE or col == PII_COL: continue
    gc = GROUP_NAME.get(col, col[:-3])
    ko = re.sub(r'\s*코드(?=\s*\(|$)', '', uses[0][1][1]); en = re.sub(r'\s*Code(?=\s*\(|$)', '', uses[0][1][2])
    ucols = uses + [(t, c) for rc, g in DLV_REUSE.items() if g == col for t, c in USES[rc]]
    ck = 'Y' if any('CK' in c[6] for _, c in ucols) else 'N'
    ph = '1차' if any(cphase(t, c[0]).startswith('1차') for t, c in ucols) else '2차'
    more = [v for (t, c), vs in CBT.items() if c == col and (t, c) not in GBT for v in vs if v[0] not in {x[0] for x in CODES[col]}]  # 회수 쪽 칸에만 허용하는 값 (1차 CHECK에는 없음)
    G.append((gc, col, ko, en, ', '.join(f'`{t}.{c[0]}`' for t, c in ucols), ck, ph, [(v[0], v[1], v[2], v[3]) for v in CODES[col] + more]))
for (t, c), (gc, ko, en) in GBT.items(): G.append((gc, f'{t}.{c}', ko, en, f'`{t}.{c}`', 'Y', '2차', [(v[0], v[1], v[2], v[3]) for v in CBT[t, c]]))
assert len({x[0] for x in G}) == len(G)
import os as _cno, sys as _cns; _cns.path.insert(0, _cno.path.join(_cno.path.dirname(_cno.path.abspath(__file__)), '..', 'util')); import code_names as _CN; G = _CN.pin(G, 2)  # 그룹 한글 이름 고정 (공통 명명 정책 2026-12-21)
_clash = {x[0] for x in G} & (set(MBR_IDS) | set(PRD_IDS))
assert not _clash, _clash
# 가상 ID: 회원·상품의 마지막 번호 다음 CACHE 20 블록부터 (회원 cmm/cmm.py, 상품 prd/cmm.py와 같은 방식)
def nxt_block(last, start, cache=20): return start + ((last - start) // cache + 1) * cache
MG = max(v['gid'] for v in list(MBR_IDS.values()) + list(PRD_IDS.values()))
MC = max(x for v in list(MBR_IDS.values()) + list(PRD_IDS.values()) for x in v['codes'].values())
# 배송 블록 시작 번호는 고정한다 (2026-12-05 사용자 답 A: 상품 브랜드 그룹 PC-222·PC-226이 101221~101222를 받아 배송과 겹친 일).
# 처음 계산값(회원·상품 최대 번호 다음 블록)과 같다. 회원·상품이 코드를 더하면 이 블록 뒤 빈 블록에서 받아야 하고, 겹치면 아래 assert로 멈춘다.
DLV_FIRST_G, DLV_FIRST_C = 1241, 101221
g, c = DLV_FIRST_G, DLV_FIRST_C
G0, C0 = g, c
GID, CODEID = {}, {}
# 늦은 값 (DC-171 A): 기존 그룹에 나중에 더한 값은 차례 번호 매김에서 빼고 배송 블록 끝(101467~)에서 받아 기존 번호를 밀지 않는다.
DLV_LATE_VALS = [('SHIPMENT_OUT_OF_STOCK_REASON', 'INSPECTION_SHORTAGE'), ('SHIPMENT_STATUS_CHANGE_REASON', 'WAREHOUSE_WORK_CANCELED')]  # DC-169 A, DC-184 A
DLV_LATE_LIMIT_C = 101480  # 그 뒤는 상품 PRD_LATE5 블록(101481~)
# 2026-12-12 배송 사고 보강 (DC-210 A, DC-213~DC-218): 사고 상태에서 뺀 값 2개는 번호 자리를 비워 두고(뒤 번호가 밀리지 않게),
# 새 상태 값 2개는 늦은 값(101469~), 새 그룹 4개는 다음 빈 블록 `DLV_LATE2`(그룹 1821~1840, 값 104041~104060)에서 받는다.
DLV_LATE_VALS += [('ACCIDENT_STATUS', 'COURIER_ACCEPTED'), ('ACCIDENT_STATUS', 'COMPENSATION_DECIDED')]
DLV_LATE_VALS += [('SHIPMENT_REQUEST_REASON', 'FREEBIE_FOLLOW_UP')]  # 2026-12-12 DC-227 A 사은품 후속 발송 (101471)
DLV_RETIRED = {'ACCIDENT_STATUS': ['RECEIVED', 'COURIER_NOTIFIED', 'COMPENSATION_CLAIMED', 'COMPENSATED', 'COMPENSATION_REJECTED', 'CLOSED']}  # 번호 매길 때의 옛 순서
DLV_RETIRED_VALS = {('ACCIDENT_STATUS', 'COMPENSATED'), ('ACCIDENT_STATUS', 'COMPENSATION_REJECTED')}
DLV_LATE2_GROUPS = ['COMPENSATION_DECISION', 'EXPECTED_COMPENSATION_METHOD', 'ACCIDENT_CLOSE_REASON']
DLV_LATE2_G, DLV_LATE2_C, DLV_LATE2_LAST_G, DLV_LATE2_LAST_C = 1822, 104043, 1840, 104060  # 1821과 104041~104042는 뺀 그룹 기산 구분(DC-240 A)의 빈 자리
# 2차 확정 13개 (DC-237 A~DC-266 A, 2026-12-25): 새 그룹과 기존 그룹에 더한 값은 AI 블록(그룹 1980, 값 104960)과 도서산간(1981, 104962) 뒤 새 블록에서 받는다.
DLV_LATE3_G, DLV_LATE3_C, DLV_LATE3_LAST_G, DLV_LATE3_LAST_C = 2001, 105001, 2020, 105080
DLV_LATE3_GROUPS = ['PICKUP_BOOKING_CANCEL_REASON', 'PICKUP_REQUEST_ITEM_STATUS', 'PICKUP_REQUEST_ITEM_CANCEL_REASON', 'PICKUP_EXCESS_HANDLING', 'PICKUP_COUNT_METHOD', 'COURIER_RATE_CHANGE_REASON',
                    'REMOTE_AREA_UNAVAILABLE_REASON', 'REMOTE_AREA_BASIS_SOURCE', 'COURIER_PROCESS_FAILURE_REASON']
DLV_LATE3_VALS = [('DETECTION_METHOD', 'INTERNAL_CHECK'), ('PICKUP_REQUEST_STATUS', 'ARRIVAL_CHECKING'), ('PICKUP_STATUS', 'CANCELED'), ('PICKUP_STATUS', 'LOST'), ('PICKUP_STATUS', 'CLOSED_MIXED')]
DLV_LATE3_VALS += [('PICKUP_STATUS_CHANGE_REASON', x) for x in ('COUNT_STARTED', 'COUNT_COMPLETED', 'PICKUP_CANCELED', 'SENDER_ADDRESS_CHANGED', 'NOT_BOOKED_CONFIRMED', 'LOSS_CONFIRMED', 'PICKUP_LINKED')]
DLV_LATE3_VALS += [('COURIER_API_TYPE', 'PICKUP_BOOKING_INQUIRY'), ('API_CALL_RESULT', 'IN_PROGRESS'), ('SHIPMENT_HISTORY_EVENT_TYPE', 'SENDER_ADDRESS_CHANGED'), ('SHIPMENT_HISTORY_EVENT_TYPE', 'PICKUP_LINKED'), ('FREIGHT_BEARER', 'MIXED')]
# DC-273 B: 회수를 취소한 까닭. 앞 번호를 지키려고 끝에서 받는다. 더할 때는 끝에 더한다
DLV_LATE4_VALS = [('PICKUP_BOOKING_CANCEL_REASON', 'CUSTOMER_SEND'), ('PICKUP_BOOKING_CANCEL_REASON', 'OTHER'), ('PICKUP_REQUEST_CANCEL_REASON', 'CUSTOMER_SEND'), ('PICKUP_REQUEST_ITEM_CANCEL_REASON', 'CUSTOMER_SEND')]
DLV_LATE5_GROUPS = ['ACCIDENT_APPROVAL_TYPE', 'ACCIDENT_APPROVAL_STATUS']  # DC-281 A (2026-12-25): 앞 번호를 지키려고 LATE4 뒤에서 받는다
for x in G:
    if x[0] in DLV_LATE2_GROUPS or x[0] in DLV_LATE3_GROUPS or x[0] in DLV_LATE5_GROUPS: continue
    GID[x[0]] = g; g += 1
    _cur = {v[0] for v in x[7]}
    for v in DLV_RETIRED.get(x[0], [v[0] for v in x[7]]):
        if (x[0], v) in DLV_RETIRED_VALS: assert v not in _cur, v; c += 1; continue
        if (x[0], v) in DLV_LATE_VALS or (x[0], v) in DLV_LATE3_VALS or (x[0], v) in DLV_LATE4_VALS: continue
        CODEID[(x[0], v)] = c; c += 1
    assert set(DLV_RETIRED.get(x[0], [])) - {r for _, r in DLV_RETIRED_VALS} <= _cur
CODEID[(PII_GROUP, 'NON_ORDER_DELIVERY')] = c; c += 1
assert c == 101467, c  # 늦은 값 전 배송 값은 101466에서 끝남 (기존 번호를 지킴)
for k in DLV_LATE_VALS:
    assert any(x[0] == k[0] and any(v[0] == k[1] for v in x[7]) for x in G), k
    CODEID[k] = c; c += 1
assert c - 1 <= DLV_LATE_LIMIT_C, f'배송 늦은 값이 {DLV_LATE_LIMIT_C}를 넘음: 다음 빈 블록에서 받게 고친다'
LG, LC = g - 1, c - 1
g2, c2 = DLV_LATE2_G, DLV_LATE2_C
for x in G:
    if x[0] not in DLV_LATE2_GROUPS: continue
    GID[x[0]] = g2; g2 += 1
    for v in x[7]: CODEID[(x[0], v[0])] = c2; c2 += 1
assert len([x for x in G if x[0] in DLV_LATE2_GROUPS]) == len(DLV_LATE2_GROUPS)
assert g2 - 1 <= DLV_LATE2_LAST_G and c2 - 1 <= DLV_LATE2_LAST_C, (g2, c2)
_byg = {x[0]: x for x in G}; g3, c3 = DLV_LATE3_G, DLV_LATE3_C
for gc in DLV_LATE3_GROUPS:  # 목록 순서대로. 더할 때는 끝에 더한다
    GID[gc] = g3; g3 += 1
for k in [(gc, v[0]) for gc in DLV_LATE3_GROUPS for v in _byg[gc][7] if (gc, v[0]) not in DLV_LATE4_VALS] + DLV_LATE3_VALS + DLV_LATE4_VALS:
    assert any(v[0] == k[1] for v in _byg[k[0]][7]), k
    CODEID[k] = c3; c3 += 1
for gc in DLV_LATE5_GROUPS:
    GID[gc] = g3; g3 += 1
    for v in _byg[gc][7]: CODEID[(gc, v[0])] = c3; c3 += 1
assert g3 - 1 <= DLV_LATE3_LAST_G and c3 - 1 <= DLV_LATE3_LAST_C, (g3, c3)
assert set(GID) == set(_byg) and all((x[0], v[0]) in CODEID for x in G for v in x[7]), '번호를 받지 못한 그룹이나 값'
_og = sorted(v['gid'] for v in list(MBR_IDS.values()) + list(PRD_IDS.values()) if G0 <= v['gid'] <= LG or DLV_LATE2_G <= v['gid'] <= DLV_LATE2_LAST_G)
_oc = sorted(x for v in list(MBR_IDS.values()) + list(PRD_IDS.values()) for x in v['codes'].values() if C0 <= x <= LC or DLV_LATE2_C <= x <= DLV_LATE2_LAST_C)
assert not _og and not _oc, f'회원·상품 번호가 배송 블록(그룹 {G0}~{LG}, 값 {C0}~{LC})과 겹침: 그룹 {_og}, 값 {_oc}. 회원·상품 생성기에서 배송 블록 뒤 번호를 받게 고친다'

# 컬럼 → 값 → CODE_ID (없으면 None: 주문 그룹 값, 주문 값 복사)
COLMAP = {}
COLMAP_T = {}  # (테이블, 컬럼) → 값 번호: 같은 이름 칸과 다른 그룹을 쓰는 곳
for x in G:
    m = {v[0]: CODEID[(x[0], v[0])] for v in x[7]}
    if '.' in x[1]: COLMAP_T[tuple(x[1].split('.'))] = m
    else: COLMAP[x[1]] = m
for col, gname in MBR_REUSE.items(): COLMAP[col] = dict(MBR_IDS[gname]['codes'])
for col, gname in PRD_REUSE.items(): COLMAP[col] = dict(PRD_IDS[gname]['codes'])
for col, gname in DLV_REUSE.items(): COLMAP[col] = dict(COLMAP[gname])
for col, gname in ORD_REUSE.items(): COLMAP[col] = {v[0]: ORD_IDS.get(gname, {}).get('codes', {}).get(v[0]) for v in CODES[col]}
COLMAP[PII_COL] = {v[0]: (ORD_PII.get(v[0]) if v[0] in PII_ORDER_VALS else CODEID[(PII_GROUP, v[0])]) for v in CODES[PII_COL]}
if _ORDJ:  # 주문 그룹 값이 주문 번호 파일과 같은지
    for col, gname in ORD_REUSE.items(): assert list(ORD_IDS[gname]['codes']) == [v[0] for v in CODES[col]], (col, gname)
    assert PII_ORDER_VALS <= set(ORD_PII), ORD_PII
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
NV = LC - C0 + 1
CONFIRM = [
 ('코드 그룹 이름', '새 그룹 이름은 컬럼 이름에서 `_CD`를 뺀 것이다. 회원·상품 그룹 이름과 겹치지 않는다(생성기가 검사).'),
 ('주문 그룹 값의 번호', '주문 그룹을 다시 쓰는 `HOLD_RELEASE_REASON_CD`, `REMOTE_AREA_CD`와 개인정보 보유 사유의 주문 값 복사 2개(`ORDER_TRANSACTION`, `MINOR_ORDER`)는 주문 공통코드 번호를 적는다 (2026-12-04 답 2 B, 2026-12-05 주문 번호를 받아 채움)'),
 ('개인정보 보유 사유 값', '배송 값 `NON_ORDER_DELIVERY`는 회원 그룹 `PII_RETENTION_REASON`(1007)에 더하는 값으로 배송 블록 끝에서 번호를 받았다. 회원 공통코드 문서에도 그룹 설명에 배송 컬럼을 더해야 한다 (회원 도메인을 다시 열 때).'),
 ('2차 테이블 코드', '회수 테이블 등 2차 테이블에만 쓰는 그룹도 지금 번호를 받았다. 2차 확정 검토 때 값이 바뀌면 뒤 번호가 밀리지 않게 늦은 블록에서 받는다.'),
]
body = ('<h1>공통코드 (SYS_CODE) — 배송 도메인 코드 (제안)</h1>'
        '<div class="meta">자체 브랜드 패션 온라인몰 DB 설계 · MySQL 8.4 LTS (2026-12-03 Oracle 21c XE에서 전환, MY-1~MY-14) · 2026-12-04 · 배송 도메인 결정(전제·축 7개, 테이블 T-1~T-7, 컬럼 검토 DC-n) 기준 · 테이블 구조는 공통코드 정의서(<code>운영기반_컬럼정의서_검토용.pdf</code>)에 있다 · 그룹과 값은 모두 제안</div>'
        f'<div class="box">새 코드 그룹 {len(G)}개 · 새 코드 값 {NV}개 (회원 그룹 <code>PII_RETENTION_REASON</code>에 더한 값 1개 포함) · 다른 그룹 재사용 컬럼 {len(REUSE)}개 (회원 {len(MBR_REUSE)}, 상품 {len(PRD_REUSE)}, 주문 {len(ORD_REUSE)}, 배송 안 {len(DLV_REUSE)})</div>'
        '<div class="box"><b>검토 방법</b><br>· 확정한 행은 확정 칸에 표시하고, 고칠 내용은 메모 칸에 적는다. 그룹은 <code>CODE_GROUP_ID</code>, 값은 <code>CODE_ID</code>로 알려 주면 된다. 컬럼정의서 코드 값 행의 메모 칸 숫자가 이 문서의 <code>CODE_ID</code>다.<br>'
        '· 코드 저장 방식 A (2026-11-22): 업무 테이블의 <code>_CD</code> 컬럼은 코드 문자열을 저장하고 FK는 걸지 않는다. CHECK 적용(Y) 그룹은 값을 업무 컬럼 CHECK에도 나열한다.<br>'
        '· 노란 행 / 빨간 표시: 결정 항목에 없던 제안이거나 확인이 필요한 것.<br>· 그룹 순서는 컬럼정의서의 테이블·컬럼 순서(지시 규칙 8)를 따른다. 차수는 그 그룹을 쓰는 컬럼 중 가장 빠른 차수다.<br>'
        '· 확정 칸은 이 문서에서 따로 확정하지 않았다. 컬럼정의서의 1차 확정(2026-12-04)은 정의서 값 행에 표시되어 있다.</div>')
body += '<h2>확인이 필요한 사항</h2><table><tr><th>No</th><th>항목</th><th>내용</th><th>확정</th><th>메모</th></tr>' + ''.join(
    f'<tr class="cf"><td class="n">Q{k}</td><td>{il(a)}</td><td>{il(b)}</td>{CKS}</tr>' for k, (a, b) in enumerate(CONFIRM, 1)) + '</table>'
body += '<h2 class="g t">1. 배송 도메인 코드 그룹 (SYS_CODE_GROUP 행)</h2>'
body += (f'<div class="box">{il(SEED_NOTE)}</div>' '<div class="box"><b>ID 값은 가상 값이다</b> <span class="warn">[가정]</span><br>'
         f'· 회원·상품 도메인 코드(당시 마지막 그룹 1221, 마지막 값 101215)를 넣은 뒤, 배송 도메인 마이그레이션이 새 캐시 블록(20 단위)에서 번호를 받는다고 가정했다 (2026-12-04 답 1 A). 시작 번호는 고정이고, 뒤에 더한 상품·주문·결제 코드는 이 블록 뒤에서 받는다 (2026-12-05 답 A).<br>'
         f'· 결과: <code>CODE_GROUP_ID</code> {G0}~{LG}, <code>CODE_ID</code> {C0}~{LC}.</div>')
body += ('<table style="table-layout:fixed"><colgroup><col style="width:5%"><col style="width:17%"><col style="width:18%"><col style="width:5%"><col style="width:5%"><col style="width:4%"><col style="width:33%"><col style="width:3%"><col style="width:3%"><col style="width:7%"></colgroup><tr>'
         + th('CODE_GROUP_ID','그룹 ID') + th('CODE_GROUP_CD','그룹 코드') + th('CODE_GROUP_NM','한글 이름 (영문 이름)') + th('OWNER_DOMAIN_CD','소유 도메인')
         + th('CHECK_CONSTRAINT_YN','CHECK 적용') + '<th>차수</th>' + th('CODE_GROUP_DESC','설명 (쓰는 컬럼)') + th('USE_YN','사용') + '<th>확정</th><th>메모</th></tr>')
for gc, col, ko, en, cols, ck, ph, vals in G:
    body += (f'<tr><td class="n">{GID[gc]}</td><td class="p">{pn(gc)}</td><td>{ln(ko, en)}</td><td class="ty">{"SYS" if gc in SHARED_CMM or gc in SHARED_SYS else "DLV"}</td><td class="n">{ck}</td><td class="n">{ph}</td>'
             f'<td>{il(cols + (" · " + SHARED_CMM[gc] if gc in SHARED_CMM else "") + (" · 주문이 함께 씀 (공통 CM-3 B, DC-200 A)" if gc in SHARED_SYS else "") + (" · " + _fmt(ATTR_FMT[col]) if col in ATTR_FMT else ""))}</td><td class="n">Y</td>{CKS}</tr>')
body += '</table>'
# 2. 재사용
body += ('<div style="page-break-inside:avoid"><h2>2. 다른 그룹 재사용 (새 그룹 행 없음)</h2><table style="table-layout:fixed"><colgroup><col style="width:7%"><col style="width:20%"><col style="width:8%"><col style="width:35%"><col style="width:20%"><col style="width:4%"><col style="width:6%"></colgroup>'
         '<tr><th>그룹 ID</th><th>그룹 코드</th><th>소유</th><th>배송 도메인에서 쓰는 곳</th><th>값 번호</th><th>확정</th><th>메모</th></tr>')
def _where(col): return ', '.join(f'`{t}.{c[0]}`' for t, c in USES[col])
for col, gname in MBR_REUSE.items():
    body += f'<tr><td class="n">{MBR_IDS[gname]["gid"]}</td><td class="p">{pn(gname)}</td><td>{_own("회원", gname)}</td><td>{il(_where(col))}</td><td>회원 공통코드 문서의 번호</td>{CKS}</tr>'
for col, gname in PRD_REUSE.items():
    body += f'<tr><td class="n">{PRD_IDS[gname]["gid"]}</td><td class="p">{pn(gname)}</td><td>{_own("상품", gname)}</td><td>{il(_where(col))}</td><td>상품 공통코드 문서의 번호</td>{CKS}</tr>'
for col, gname in ORD_REUSE.items():
    _gid = ORD_IDS[gname]['gid'] if gname in ORD_IDS else '-'
    body += f'<tr{"" if gname in ORD_IDS else " class=cf"}><td class="n">{_gid}</td><td class="p">{pn(gname)}</td><td>{_own("주문", gname)}</td><td>{il(_where(col))}</td><td>{"주문 공통코드 번호" if gname in ORD_IDS else "주문이 번호를 매길 때 채움 (답 2 B)"}</td>{CKS}</tr>'
for col, gname in DLV_REUSE.items():
    body += f'<tr><td class="n">{GID[GROUP_NAME.get(gname, gname[:-3])]}</td><td class="p">{pn(GROUP_NAME.get(gname, gname[:-3]))}</td><td>배송</td><td>{il(_where(col))}</td><td>이 문서 3장의 같은 그룹 번호</td>{CKS}</tr>'
body += (f'<tr class="cf"><td class="n">{MBR_IDS[PII_GROUP]["gid"]}</td><td class="p">{pn(PII_GROUP)}</td><td>회원 (공통)</td><td>{il(", ".join(f"`{t}.{PII_COL}`" for t in PII_TABLES))}</td>'
         f'<td>주문 값 복사 2개는 {"주문 번호 " + ", ".join(str(ORD_PII[v]) for v in sorted(PII_ORDER_VALS, reverse=True)) if ORD_PII else "주문이 채움"}, <code>NON_ORDER_DELIVERY</code>는 {CODEID[(PII_GROUP, "NON_ORDER_DELIVERY")]} (배송 블록 끝)</td>{CKS}</tr>')
body += '</table></div>'
# 3. 값
body += '<h2 class="g t">3. 코드 값 (SYS_CODE 행)</h2>'
def vtable(gid, gc, ko, ck, rows):
    s = f'<div style="page-break-inside:avoid"><h3>CODE_GROUP_ID {gid} · {gc} — {il(ko)} <span style="font-weight:400;color:#666">· CHECK {ck}</span></h3>'
    s += ('<table style="table-layout:fixed"><colgroup><col style="width:7%"><col style="width:7%"><col style="width:20%"><col style="width:22%"><col style="width:33%"><col style="width:4%"><col style="width:3%"><col style="width:3%"><col style="width:4%"></colgroup><tr>'
          + th('CODE_ID','코드 ID') + th('CODE_GROUP_ID','그룹 ID') + th('CODE_CD','코드 값') + th('CODE_NM','한글 이름 (영문 이름)') + th('CODE_DESC','설명')
          + th('SORT_SN','정렬') + th('USE_YN','사용') + '<th>확정</th><th>메모</th></tr>')
    for vi, (cid, cd, k, e, d) in enumerate(rows, 1):
        cf = ' class="cf"' if '[확인' in d else ''
        s += (f'<tr{cf}><td class="n">{cid}</td><td class="n">{gid}</td><td class="p">{pn(cd)}</td><td>{ln(k, e)}</td><td>{il(d)}</td>'
              f'<td class="n">{vi}</td><td class="n">Y</td>{CKS}</tr>')
    return s + '</table></div>'
for gc, col, ko, en, cols, ck, ph, vals in G:
    body += vtable(GID[gc], gc, ko, ck, [(CODEID[(gc, v[0])], v[0], v[1], v[2], v[3]) for v in vals])
_v = next(v for v in CODES[PII_COL] if v[0] == 'NON_ORDER_DELIVERY')
body += vtable(MBR_IDS[PII_GROUP]['gid'], PII_GROUP, '개인정보 보유 사유 (회원 그룹에 더하는 배송 값만)', 'Y', [(CODEID[(PII_GROUP, _v[0])], _v[0], _v[1], _v[2], _v[3])])
# 4. 배송 제한 지역 (손으로 쓴 V32, STB-47 A 2026-12-24): 값을 다시 적지 않고 그 파일의 행을 읽는다. G에 넣지 않아 codes.py가 V23에 또 만들지 않는다
def _v32():
    import ast, glob
    p = glob.glob(os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', '..', '..', 'db', 'migration', 'V32__*.sql'))
    assert len(p) == 1, p
    out = {}
    for t, cols, rows in re.findall(r'INSERT INTO (\w+) \(([^)]*)\) VALUES\n(.*?);\n', open(p[0], encoding='utf-8').read() + '\n', re.S):
        out[t] = [dict(zip(cols.split(', '), ast.literal_eval(re.sub(r'\bNULL\b', 'None', r.rstrip(','))))) for r in rows.split('\n')]
    return out['SYS_CODE_GROUP'][0], out['SYS_CODE']
_rg, _rc = _v32()
_rn = [_rg[f'ATTR{k}_NM'] for k in range(1, 6)]
body += '<h2 class="g t">4. 배송 제한 지역 (V32에서 더한 그룹)</h2>'
body += f'<div class="box">{il(_rg["CODE_GROUP_DESC"])}. 제주와 울릉 밖의 섬은 공식 목록을 찾지 못해 넣지 않았다 (STB-47 A, 2026-12-24). 값은 화면에서 고치지 못하고 Flyway 파일로만 바꾼다.</div>'
body += ('<table><tr>' + th('CODE_GROUP_ID', '그룹 ID') + th('CODE_GROUP_CD', '그룹 코드') + th('CODE_GROUP_NM', '한글 이름 (영문 이름)') + th('OWNER_DOMAIN_CD', '소유 도메인') + '<th>차수</th><th>확정</th><th>메모</th></tr>'
         f'<tr><td class="n">{_rg["CODE_GROUP_ID"]}</td><td class="p">{pn(_rg["CODE_GROUP_CD"])}</td><td>{ln(_rg["CODE_GROUP_NM"], _rg["CODE_GROUP_ENGLISH_NM"])}</td><td class="ty">{_rg["OWNER_DOMAIN_CD"]}</td><td class="n">1차</td>{CKS}</tr></table>')
body += vtable(_rg['CODE_GROUP_ID'], _rg['CODE_GROUP_CD'], _rg['CODE_GROUP_NM'], 'N', [
    (r['CODE_ID'], r['CODE_CD'], r['CODE_NM'], r['CODE_ENGLISH_NM'], r['CODE_DESC'] + ' · ' + ' · '.join(f'{n}: {r[f"ATTR{k}_VAL"]}' for k, n in enumerate(_rn, 1))) for r in _rc])
open(OUT, 'w', encoding='utf-8').write(f'<!doctype html><html lang="ko"><head><meta charset="utf-8"><title>SYS_CODE 배송 도메인 코드</title><style>{CSS}</style></head><body>{body}</body></html>')
json.dump({'groups': {x[0]: {'gid': GID[x[0]], 'codes': {v[0]: CODEID[(x[0], v[0])] for v in x[7]}} for x in G}, 'col_codes': COLMAP, 'col_codes_by_table': {'.'.join(k): v for k, v in COLMAP_T.items()}},
          open(os.path.join(os.path.dirname(os.path.abspath(OUT)), 'code_ids_dlv.json'), 'w', encoding='utf-8'), ensure_ascii=False)
print('groups', len(G), 'values', NV, 'gid', G0, LG, 'cid', C0, LC)
import sys as _s, os as _o; _s.path.insert(0, _o.path.join(_o.path.dirname(_o.path.abspath(__file__)), '..', 'util')); import build_state as _bs; _bs.codes_file(OUT)  # DB에 들어 있는 값 수 (2026-12-25)
