# 프로모션(PRM) 도메인 공통코드 (SYS_CODE) PDF용 HTML과 code_ids_prm.json을 만든다 (2026-12-06 프로모션 설계, PM-1~PM-49, clm/cmm.py에서 가져옴).
# 사용: python3 cmm.py <정의서 출력 폴더> <회원 code_ids.json> <상품 prd> <배송 dlv> <주문 ord> <결제 pay> <재고 inv> <WMS wms> <공통 cmm> <관리자 adm> <시스템 sys> <배치 bat> <알림 ntf> <클레임 clm>
# <정의서 출력 폴더>에 cmm.html과 code_ids_prm.json을 쓴다. prm/render.py가 같은 폴더의 code_ids_prm.json을 읽는다.
# 번호는 회원 V8 블록(값 102981~103000, cmm/cmm.py) 다음 블록에서 받고 시작 번호를 고정한다(PRM_FIRST_G·C): 그룹 1681~1700, 값 103001~103140.
# 프로모션 정책 그룹 PROMOTION_POLICY(CM-15 A~CM-17 A 형식)도 같은 블록에서 받는다.
import sys, os, re, html, json
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from data import T, CODES, TABLE_GROUPS, PHASE, PHASE_COL, CODE_PHASE, POLICY, CODES_BY_TABLE as CBT, GROUP_BY_TABLE as GBT, P2_NEW_NAMES, P2_RENAME
OUT = sys.argv[1]
MBR = json.load(open(sys.argv[2], encoding='utf-8'))
PRD = json.load(open(sys.argv[3], encoding='utf-8'))['groups']
DLV = json.load(open(sys.argv[4], encoding='utf-8'))['groups']
_ORDJ = json.load(open(sys.argv[5], encoding='utf-8')); ORD = _ORDJ['groups']
_PAYJ = json.load(open(sys.argv[6], encoding='utf-8')); PAY = _PAYJ['groups']
INV = json.load(open(sys.argv[7], encoding='utf-8'))['groups']
WMS = json.load(open(sys.argv[8], encoding='utf-8'))['groups']
CMMJ = json.load(open(sys.argv[9], encoding='utf-8'))['groups']
ADMJ = json.load(open(sys.argv[10], encoding='utf-8')); ADM = ADMJ['groups']
SYSG = json.load(open(sys.argv[11], encoding='utf-8'))['groups']
BATG = json.load(open(sys.argv[12], encoding='utf-8'))['groups']
NTFG = json.load(open(sys.argv[13], encoding='utf-8'))['groups']
CLMG = json.load(open(sys.argv[14], encoding='utf-8'))['groups']

_by = {t['t']: t for t in T}
ORDER = [_by[n] for g, ns in TABLE_GROUPS for n in ns]
sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'util')); import phase_plan as _PP  # 차수 계획표 (차수-1 B, 4단계 마케팅·전시·고객 지원 2026-12-15)
def tphase(t): return _PP.tphase(t, PHASE)
def cphase(t, c): return PHASE_COL.get((t, c), tphase(t))
USES = {}
for t in ORDER:
    for _g, cs in t['cols']:
      for c in cs:
        if c[0] in CODES and (t['t'], c[0]) not in GBT: USES.setdefault(c[0], []).append((t['t'], c))  # GBT: 이름은 같고 값 목록이 다른 칸 (쿠폰팩·구성의 중지 사유)
assert set(CODES) == set(USES), set(CODES) ^ set(USES)
# 다른 도메인 그룹 재사용 (원래 번호): 결제 수단·카드사는 회원 그룹, 간편결제사는 결제 그룹 (PM-27 A)
MBR_REUSE = {'CONDITION_PAYMENT_METHOD_CD': 'PAYMENT_METHOD', 'CONDITION_CARD_COMPANY_CD': 'CARD_COMPANY'}
PAY_REUSE = {'CONDITION_EASY_PAY_PROVIDER_CD': 'EASY_PAY_PROVIDER'}
SAME = {'BEFORE_STATUS_CD': 'COUPON_STATUS_CD', 'AFTER_STATUS_CD': 'COUPON_STATUS_CD'}  # 프로모션 안 재사용
GROUP_NAME = {'DISCOUNT_POLICY_TYPE_CD': 'DISCOUNT_POLICY_TYPE', 'BENEFIT_METHOD_CD': 'DISCOUNT_BENEFIT_METHOD', 'USAGE_PERIOD_METHOD_CD': 'COUPON_USAGE_PERIOD_METHOD',
              'DEFAULT_ISSUE_METHOD_CD': 'COUPON_ISSUE_METHOD', 'PER_MEMBER_LIMIT_PERIOD_CD': 'COUPON_MEMBER_LIMIT_PERIOD', 'ACCRUAL_TRIGGER_CD': 'POINT_ACCRUAL_TRIGGER',
              'APPROVAL_STATUS_CD': 'DISCOUNT_POLICY_APPROVAL_STATUS', 'STOP_REASON_CD': 'DISCOUNT_POLICY_STOP_REASON', 'TARGET_TYPE_CD': 'DISCOUNT_TARGET_TYPE',
              'INCLUSION_TYPE_CD': 'DISCOUNT_TARGET_INCLUSION', 'COUPON_STATUS_CD': 'MEMBER_COUPON_STATUS', 'ISSUE_ROUTE_CD': 'COUPON_ISSUE_ROUTE',
              'REVOKE_REASON_CD': 'COUPON_REVOKE_REASON', 'COUPON_EVENT_TYPE_CD': 'MEMBER_COUPON_EVENT'}
# 2차 확정 12개 (PM-154~PM-186): 다른 도메인과 겹치기 쉬운 이름에 접두어를 붙인다
GROUP_NAME.update({'APPROVAL_REQUEST_TYPE_CD': 'DISCOUNT_APPROVAL_REQUEST_TYPE', 'APPROVAL_TRIGGER_CD': 'DISCOUNT_APPROVAL_TRIGGER', 'REJECTION_REASON_CD': 'DISCOUNT_POLICY_REJECTION_REASON', 'EXCLUSION_REASON_CD': 'DISCOUNT_TARGET_EXCLUSION_REASON',
                   'CHANGE_SOURCE_TYPE_CD': 'STAT_CHANGE_SOURCE_TYPE', 'PROCESS_STATUS_CD': 'STAT_CHANGE_PROCESS_STATUS', 'FAILURE_REASON_CD': 'STAT_CHANGE_FAILURE_REASON'})
if P2_NEW_NAMES: GROUP_NAME = {P2_RENAME.get(k, k): v for k, v in GROUP_NAME.items()}
for c, g in MBR_REUSE.items(): assert list(MBR[g]['codes']) == [v[0] for v in CODES[c]], (c, g)
for c, g in PAY_REUSE.items(): assert list(PAY[g]['codes']) == [v[0] for v in CODES[c]], (c, g)
for c, s in SAME.items(): assert [v[0] for v in CODES[s]] == [v[0] for v in CODES[c]], (c, s)

def vph(col, code): return DPH if col and '.' in col else _PP.earliest([CODE_PHASE.get((col, code), cphase(t, c[0])) for t, c in USES[col]]) if col else DPH  # 값 차수는 기능 차수 (차수-8 A)
DPH = '2차'  # 컬럼 없는 그룹·정책 그룹 차수

G = []
for col in USES:
    if col in MBR_REUSE or col in PAY_REUSE or col in SAME: continue
    gc = GROUP_NAME.get(col, col[:-3])
    uses = USES[col]
    ko = re.sub(r'\s*코드(?=\s*\(|$)', '', uses[0][1][1]); en = re.sub(r'\s*Code(?=\s*\(|$)', '', uses[0][1][2])
    ucols = uses + [(t, c) for rc, s in SAME.items() if s == col for t, c in USES[rc]]
    ck = 'Y' if any('CK' in c[6] for _, c in ucols) else 'N'
    cols = ', '.join(f'`{t}.{c[0]}`' for t, c in ucols)
    G.append((gc, col, ko, en, cols, ck, _PP.earliest(cphase(t, c[0]) for t, c in ucols), [(v[0], v[1], v[2], v[3], v[4]) for v in CODES[col]]))
for (t, c), (gc, ko, en) in GBT.items(): G.append((gc, f'{t}.{c}', ko, en, f'`{t}.{c}`', 'Y', DPH, [(v[0], v[1], v[2], v[3], v[4]) for v in CBT[t, c]]))
assert len({x[0] for x in G}) == len(G)
_clash = {x[0] for x in G} & (set(MBR) | set(PRD) | set(DLV) | set(ORD) | set(PAY) | set(INV) | set(WMS) | set(CMMJ) | set(ADM) | set(SYSG) | set(BATG) | set(NTFG) | set(CLMG) | {'PROMOTION_POLICY'})
assert not _clash, f'다른 도메인 그룹 이름과 겹침: {_clash} (GROUP_NAME에 다른 그룹 이름을 준다)'
ALL = (list(MBR.values()) + list(PRD.values()) + list(DLV.values()) + list(ORD.values()) + list(PAY.values()) + list(INV.values()) + list(WMS.values())
       + list(CMMJ.values()) + list(ADM.values()) + list(SYSG.values()) + list(BATG.values()) + list(NTFG.values()) + list(CLMG.values())
       + [{'gid': 0, 'codes': ADMJ['added_values']}, {'gid': 0, 'codes': _ORDJ['pii_values']['codes']}, {'gid': 0, 'codes': _PAYJ['added_values']}])
MG = max(v['gid'] for v in ALL if v['gid'] < 1681); MC = max(x for v in ALL for x in v['codes'].values() if x < 103001)  # 자기 블록 앞 번호만 (뒤 늦은 블록 103141~ 제외)
# 시작 번호 고정: 클레임 그룹(1661~1680) 다음, 회원 V8 블록 값 자리(103000) 다음.
PRM_FIRST_G, PRM_FIRST_C = 1681, 103001
PRM_LAST_G, PRM_LAST_C = 1700, 103140
# 처음 번호를 받은 그룹과 값의 순서 (2026-12-06). 2차 재설계로 테이블 순서와 값이 바뀌어도 이 번호는 그대로이고, 뺀 값의 자리는 비워 둔다.
PRM_FIRST = [
 ('DISCOUNT_POLICY_TYPE', ['PRODUCT_COUPON', 'CART_COUPON', 'DELIVERY_FEE_COUPON', 'INSTANT_DISCOUNT', 'BUNDLE_DISCOUNT', 'PAYMENT_METHOD_DISCOUNT', 'FREEBIE', 'POINT_ACCRUAL']),
 ('DISCOUNT_BENEFIT_METHOD', ['FIXED_AMOUNT', 'RATE', 'FREE_SHIPPING']),
 ('COUPON_USAGE_PERIOD_METHOD', ['FIXED_END', 'DAYS_AFTER_ISSUE']),
 ('COUPON_ISSUE_METHOD', ['AUTO', 'DOWNLOAD', 'CODE_ENTRY', 'ADMIN_GRANT']),
 ('COUPON_MEMBER_LIMIT_PERIOD', ['ALL', 'YEAR', 'MONTH']),
 ('POINT_ACCRUAL_TRIGGER', ['PURCHASE_CONFIRMED', 'REVIEW_WRITTEN', 'PHOTO_REVIEW_WRITTEN', 'JOIN']),
 ('DISCOUNT_POLICY_APPROVAL_STATUS', ['PENDING', 'APPROVED', 'REJECTED']),
 ('DISCOUNT_POLICY_STOP_REASON', ['PLANNED_END', 'INPUT_ERROR', 'BUDGET_EXCEEDED', 'OTHER']),
 ('DISCOUNT_TARGET_TYPE', ['STYLE', 'CATEGORY', 'BRAND', 'SEASON', 'MEMBER_GRADE']),
 ('DISCOUNT_TARGET_INCLUSION', ['INCLUDE', 'EXCLUDE']),
 ('MEMBER_COUPON_STATUS', ['AVAILABLE', 'RESERVED', 'USED', 'EXPIRED', 'REVOKED']),
 ('COUPON_ISSUE_ROUTE', ['JOIN', 'FIRST_PURCHASE', 'BIRTHDAY', 'GRADE_COUPON_PACK', 'DOWNLOAD', 'CODE_ENTRY', 'ADMIN_GRANT', 'CLAIM_COMPENSATION']),
 ('COUPON_REVOKE_REASON', ['MERGE_LIMIT', 'POLICY_STOPPED', 'ADMIN_REVOKED']),
 ('MEMBER_COUPON_EVENT', ['ISSUED', 'RESERVED', 'RESERVATION_RELEASED', 'USED', 'RESTORED', 'EXPIRED', 'REVOKED', 'MEMBER_MERGED']),
]
# 2차 확정 12개가 더한 그룹과 값 (2026-12-25): 배송 2차 블록(그룹 2020, 값 105080까지) 다음. 더할 때는 끝에 더한다.
PRM_LATE_G, PRM_LATE_C, PRM_LATE_LAST_G, PRM_LATE_LAST_C = 2021, 105081, 2040, 105200
PRM_LATE_GROUPS = ['CAMPAIGN_TYPE', 'CAMPAIGN_STATUS', 'DISCOUNT_TARGET_EXCLUSION_REASON', 'DISCOUNT_APPROVAL_REQUEST_TYPE', 'DISCOUNT_APPROVAL_TRIGGER', 'DISCOUNT_POLICY_REJECTION_REASON', 'DISCOUNT_COST_BASIS', 'BUDGET_EVENT_TYPE', 'BUDGET_EVENT_REASON',
                   'STAT_CHANGE_SOURCE_TYPE', 'STAT_APPLY_METHOD', 'STAT_METRIC', 'STAT_CHANGE_PROCESS_STATUS', 'STAT_CHANGE_FAILURE_REASON', 'COUPON_PACK_TYPE', 'COUPON_PACK_STOP_REASON', 'COUPON_PACK_ITEM_STOP_REASON', 'COUPON_EVENT_REASON']
PRM_LATE_VALS = [('DISCOUNT_POLICY_APPROVAL_STATUS', 'REVOKED'), ('DISCOUNT_TARGET_TYPE', 'STYLE_COLOR'), ('DISCOUNT_TARGET_TYPE', 'BUNDLE_GROUP')]
PRM_LATE_VALS2 = [('STAT_METRIC', 'FIRST_PAID_CUSTOMER_CNT'), ('STAT_METRIC', 'FIRST_CONFIRMED_CUSTOMER_CNT')]  # PM-194 A: 이미 나간 번호를 지키려고 맨 뒤에서 받는다
g, c = PRM_FIRST_G, PRM_FIRST_C
G0, C0 = g, c
GID, CODEID = {}, {}
_byg = {x[0]: x for x in G}
for gc, vs in PRM_FIRST:
    GID[gc] = g; g += 1
    for v in vs:
        if any(y[0] == v for y in _byg[gc][7]): CODEID[(gc, v)] = c
        c += 1  # 뺀 값도 자리는 지킨다
PGID = g; g += 1
for r in POLICY:
    CODEID[('PROMOTION_POLICY', r[0])] = c; c += 1
assert c - 1 <= PRM_LAST_C, f'프로모션 코드 값이 블록 값 자리({PRM_LAST_C})를 넘음'
assert g - 1 <= PRM_LAST_G, f'프로모션 그룹 블록({PRM_FIRST_G}~{PRM_LAST_G})을 넘음'
LG, LC = g - 1, c - 1
g2, c2 = PRM_LATE_G, PRM_LATE_C
for gc in PRM_LATE_GROUPS: GID[gc] = g2; g2 += 1
for k in [(gc, v[0]) for gc in PRM_LATE_GROUPS for v in _byg[gc][7] if (gc, v[0]) not in PRM_LATE_VALS2] + PRM_LATE_VALS + PRM_LATE_VALS2:
    assert k not in CODEID and any(v[0] == k[1] for v in _byg[k[0]][7]), k
    CODEID[k] = c2; c2 += 1
assert g2 - 1 <= PRM_LATE_LAST_G and c2 - 1 <= PRM_LATE_LAST_C, (g2, c2)
assert {x[0] for x in G} <= set(GID) and all((x[0], v[0]) in CODEID for x in G for v in x[7]), '번호를 받지 못한 그룹이나 값'
assert not [1 for v in ALL if PRM_LATE_G <= v['gid'] <= PRM_LATE_LAST_G] and not [1 for v in ALL for x in v['codes'].values() if PRM_LATE_C <= x <= PRM_LATE_LAST_C], '프로모션 2차 블록이 겹침'
_og = sorted(v['gid'] for v in ALL if G0 <= v['gid'] <= PRM_LAST_G)
_oc = sorted(x for v in ALL for x in v['codes'].values() if C0 <= x <= PRM_LAST_C)
assert not _og and not _oc, f'다른 도메인 번호가 프로모션 블록(그룹 {G0}~{PRM_LAST_G}, 값 {C0}~{PRM_LAST_C})과 겹침: 그룹 {_og}, 값 {_oc}'

COLMAP, COLMAP_T = {}, {}  # COLMAP_T: (테이블, 컬럼) → 값 번호, 같은 이름 칸과 다른 그룹을 쓰는 곳
for x in G:
    m = {v[0]: CODEID[(x[0], v[0])] for v in x[7]}
    if '.' in x[1]: COLMAP_T[tuple(x[1].split('.'))] = m
    else: COLMAP[x[1]] = m
for col, gname in MBR_REUSE.items(): COLMAP[col] = dict(MBR[gname]['codes'])
for col, gname in PAY_REUSE.items(): COLMAP[col] = dict(PAY[gname]['codes'])
for col, src in SAME.items(): COLMAP[col] = dict(COLMAP[src])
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
NV = sum(len(x[7]) for x in G) + len(POLICY)
NPV = len(POLICY); NPU = sum(1 for r in POLICY if r[3] == '')
CONFIRM = [
 ('코드 그룹 이름', '새 그룹 이름은 컬럼 이름에서 `_CD`를 뺀 것이고, 다른 도메인과 겹치기 쉬운 이름은 `DISCOUNT_`·`COUPON_`·`MEMBER_COUPON_` 접두어를 붙였다(`GROUP_NAME`, 생성기가 13개 도메인 그룹 이름과 겹치지 않는지 검사).'),
 ('다른 도메인 재사용', '조건 결제 수단은 회원 `PAYMENT_METHOD`(1164), 조건 카드사는 회원 `CARD_COMPANY`(1004), 조건 간편결제사는 결제 `EASY_PAY_PROVIDER`를 재사용해 원래 번호를 쓴다 (PM-27 A). 프로모션 안에서는 쿠폰 이력의 이전·다음 상태가 `MEMBER_COUPON_STATUS`를 함께 쓴다.'),
 ('정책값 [미정]', f'프로모션 정책 그룹 `PROMOTION_POLICY` 값 {NPV}개는 모두 제안값이고 {NPU}개는 값을 정하지 않아 `ATTR1_VAL`을 비웠다 (CM-26 A).'),
]
body = ('<h1>공통코드 (SYS_CODE) — 프로모션 도메인 코드 (제안)</h1>'
        '<div class="meta">자체 브랜드 패션 온라인몰 DB 설계 · MySQL 8.4 LTS (MY-1~MY-14) · 2026-12-06 · 프로모션 컬럼 검토 PM-1~PM-49 기준 · 테이블 구조는 공통코드 정의서(<code>SYS_CODE_GROUP</code>, <code>SYS_CODE</code>)를 따른다</div>'
        f'<div class="box">새 코드 그룹 {len(G)}개 + 프로모션 정책 그룹 1개 · 새 코드 값 {NV - NPV}개 + 정책값 {NPV}개 · 다른 도메인 그룹 재사용 3개(회원 <code>PAYMENT_METHOD</code>·<code>CARD_COMPANY</code>, 결제 <code>EASY_PAY_PROVIDER</code>, 원래 번호)</div>'
        '<div class="box"><b>검토 방법</b><br>· 확정한 행은 확정 칸에 표시하고, 고칠 내용은 메모 칸에 적는다. 컬럼정의서 코드 값 행의 메모 칸 숫자가 이 문서의 <code>CODE_ID</code>다.<br>'
        '· 업무 테이블의 <code>_CD</code> 컬럼은 코드 문자열을 저장하고 FK는 걸지 않는다. CHECK 적용(Y) 그룹은 값을 업무 컬럼 CHECK에도 나열한다.<br>'
        '· 그룹 순서는 컬럼정의서의 테이블·컬럼 순서(지시 규칙 8)를 따른다. 모든 테이블이 2차라 그룹 차수는 모두 2차다 (PM-41 A, 차수-2 A). 값 차수는 그 기능의 차수라 리뷰 적립 계기 2개만 3차다(차수-8 A).<br>'
        '· 확정 칸은 이 문서에서 따로 확정하지 않았다.</div>')
body += '<h2>확인이 필요한 사항</h2><table><tr><th>No</th><th>항목</th><th>내용</th><th>확정</th><th>메모</th></tr>' + ''.join(
    f'<tr class="cf"><td class="n">Q{k}</td><td>{il(a)}</td><td>{il(b)}</td>{CKS}</tr>' for k, (a, b) in enumerate(CONFIRM, 1)) + '</table>'
body += '<h2 class="g t">1. 프로모션 도메인 코드 그룹 (SYS_CODE_GROUP 행)</h2>'
body += ('<div class="box"><b>ID 값은 가상 값이다</b> <span class="warn">[가정]</span><br>'
         f'· 회원·상품·배송·주문·결제·재고·WMS·공통코드·관리자·시스템·배치·알림·클레임 번호(마지막 그룹 {MG}, 마지막 값 {MC}, 회원 V8 블록 값 자리 103000까지)를 넣은 뒤, 프로모션 마이그레이션이 다음 블록에서 번호를 받는다고 가정했다 (시작 번호 고정).<br>'
         f'· 결과: <code>CODE_GROUP_ID</code> {G0}~{LG}(그룹 자리 {PRM_LAST_G}까지), <code>CODE_ID</code> {C0}~{LC}(값 자리 {PRM_LAST_C}까지).</div>')
body += ('<table style="table-layout:fixed"><colgroup><col style="width:5%"><col style="width:17%"><col style="width:18%"><col style="width:5%"><col style="width:5%"><col style="width:4%"><col style="width:33%"><col style="width:4%"><col style="width:4%"><col style="width:5%"></colgroup><tr>'
         + th('CODE_GROUP_ID','그룹 ID') + th('CODE_GROUP_CD','그룹 코드') + th('CODE_GROUP_NM','한글 이름 (영문 이름)') + th('OWNER_DOMAIN_CD','소유 도메인')
         + th('CHECK_CONSTRAINT_YN','CHECK 적용') + '<th>차수</th>' + th('CODE_GROUP_DESC','설명 (쓰는 컬럼)') + th('USE_YN','사용') + '<th>확정</th><th>메모</th></tr>')
for gc, col, ko, en, cols, ck, ph, vals in G:
    body += (f'<tr><td class="n">{GID[gc]}</td><td class="p">{pn(gc)}</td><td>{ln(ko, en)}</td><td class="ty">PRM</td><td class="n">{ck}</td><td class="n">{ph}</td>'
             f'<td>{il(cols)}</td><td class="n">Y</td>{CKS}</tr>')
body += (f'<tr><td class="n">{PGID}</td><td class="p">{pn("PROMOTION_POLICY")}</td><td>{ln("프로모션 정책 기준값", "Promotion Policy Threshold")}</td><td class="ty">PRM</td><td class="n">N</td><td class="n">2차</td>'
         f'<td>{il("컬럼 없음 (애플리케이션·배치 판단 로직). 쓰는 테이블은 3장 값 행 설명 (CM-15 A)")}</td><td class="n">Y</td>{CKS}</tr>')
body += '</table>'
body += '<h2 class="g t">2. 코드 값 (SYS_CODE 행)</h2>'
def vtable(gid, gc, ko, ck, col, rows):
    s = f'<div style="page-break-inside:avoid"><h3>CODE_GROUP_ID {gid} · {gc} — {il(ko)} <span style="font-weight:400;color:#666">· CHECK {ck}</span></h3>'
    s += ('<table style="table-layout:fixed"><colgroup><col style="width:7%"><col style="width:7%"><col style="width:19%"><col style="width:21%"><col style="width:31%"><col style="width:4%"><col style="width:4%"><col style="width:4%"><col style="width:4%"><col style="width:5%"></colgroup><tr>'
          + th('CODE_ID','코드 ID') + th('CODE_GROUP_ID','그룹 ID') + th('CODE_CD','코드 값') + th('CODE_NM','한글 이름 (영문 이름)') + th('CODE_DESC','설명')
          + th('SORT_SN','정렬') + '<th>차수</th>' + th('USE_YN','사용') + '<th>확정</th><th>메모</th></tr>')
    for cid, cd, k, e, d, sn in rows:
        s += (f'<tr><td class="n">{cid}</td><td class="n">{gid}</td><td class="p">{pn(cd)}</td><td>{ln(k, e)}</td><td>{il(d)}</td>'
              f'<td class="n">{sn}</td><td class="n">{vph(col, cd)}</td><td class="n">Y</td>{CKS}</tr>')
    return s + '</table></div>'
for gc, col, ko, en, cols, ck, ph, vals in G:
    body += vtable(GID[gc], gc, ko, ck, col, [(CODEID[(gc, v[0])], v[0], v[1], v[2], v[3], v[4]) for v in vals])
body += '<h2 class="g t">3. 프로모션 정책 그룹 (CM-15 A~CM-17 A, CM-26 A)</h2>'
body += ('<div class="box">· 그룹 행의 추가 속성은 공통코드 정의서의 다른 정책 그룹과 같다: <code>ATTR1_VAL</code> 정책값, <code>ATTR2_VAL</code> 단위(<code>POLICY_UNIT</code>), <code>ATTR3_VAL</code> 값 형식 (CM-17 A). <br>'
         f'· 값이 [미정]인 행은 <code>ATTR1_VAL</code>을 비워 두었다 (CM-26 A, {NPU}개). 나머지 4개는 반영 때 낸 제안값이다.</div>')
body += (f'<h3>CODE_GROUP_ID {PGID} · PROMOTION_POLICY — 프로모션 정책 기준값 <span style="font-weight:400;color:#666">· 소유 PRM · 값 {NPV}개 (그중 [미정] {NPU}개)</span></h3>'
         '<table style="table-layout:fixed"><colgroup><col style="width:7%"><col style="width:20%"><col style="width:20%"><col style="width:6%"><col style="width:6%"><col style="width:6%"><col style="width:27%"><col style="width:4%"><col style="width:4%"><col style="width:4%"></colgroup><tr>'
         + th('CODE_ID','코드 ID') + th('CODE_CD','정책 키') + th('CODE_NM','한글 이름 (영문 이름)') + th('ATTR1_VAL','값') + th('ATTR2_VAL','단위') + th('ATTR3_VAL','형식')
         + th('CODE_DESC','설명 (근거)') + th('SORT_SN','정렬') + '<th>확정</th><th>메모</th></tr>')
for n, (k, rko, ren, v, u, basis, desc) in enumerate(POLICY, 1):
    body += (f'<tr><td class="n">{CODEID[("PROMOTION_POLICY", k)]}</td><td class="p">{pn(k)}</td><td>{ln(rko, ren)}</td><td class="n">{il("[미정]" if v == "" else v)}</td>'
             f'<td class="n">{pn(u)}</td><td class="n">{"DECIMAL" if u == "PERCENT" else "INTEGER"}</td><td>{il(desc.replace(" [미정]", "") + f" ({basis})")}</td><td class="n">{n * 10}</td>{CKS}</tr>')
body += '</table>'
open(os.path.join(OUT, 'cmm.html'), 'w', encoding='utf-8').write(f'<!doctype html><html lang="ko"><head><meta charset="utf-8"><title>SYS_CODE 프로모션 도메인 코드</title><style>{CSS}</style></head><body>{body}</body></html>')
_grp = {x[0]: {'gid': GID[x[0]], 'codes': {v[0]: CODEID[(x[0], v[0])] for v in x[7]}} for x in G}
_grp['PROMOTION_POLICY'] = {'gid': PGID, 'codes': {r[0]: CODEID[('PROMOTION_POLICY', r[0])] for r in POLICY}}
json.dump({'groups': _grp, 'col_codes': COLMAP, 'added_values': {}, 'col_codes_by_table': {'.'.join(k): v for k, v in COLMAP_T.items()}}, open(os.path.join(OUT, 'code_ids_prm.json'), 'w', encoding='utf-8'), ensure_ascii=False)
print('groups', len(G) + 1, 'values', NV, 'policy', NPV, 'undecided', NPU, 'gid', G0, LG, 'cid', C0, LC)
import sys as _s, os as _o; _s.path.insert(0, _o.path.join(_o.path.dirname(_o.path.abspath(__file__)), '..', 'util')); import build_state as _bs; _bs.codes_file(os.path.join(OUT, 'cmm.html'))  # DB에 들어 있는 값 수 (2026-12-25)
