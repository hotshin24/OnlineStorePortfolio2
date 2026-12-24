# 할인·쿠폰 2차 네 테이블(예산 원장, 결재 이력, 회원 쿠폰, 쿠폰 이력)의 CHECK를 두 길로 판정해 견준다 (23번, 모형).
#   길 1: rule_*. 확정설계_마케팅전시.md 3, 5, 9, 11장의 글만 읽고 DDL의 업무 CHECK를 보기 전에 썼다. 코드 값의 영문 이름만 DDL의 값 목록에서 가져왔다.
#   길 2: V61~V64의 CHECK SQL. SQLite로 셈한다. FK·UK·동시 처리·실제 MySQL은 보지 않는다.
# 사용: python3 check_prm.py <V61~V64가 든 폴더>
import os, re, sys
sys.dont_write_bytecode = True
D = sys.argv.pop(1); sys.argv = [sys.argv[0], 'V0__none.sql']
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import check_diff as C
n, f, same, T1, T2, T3 = C.n, C.f, C.same, C.T1, C.T2, C.T3
REASON = '--reason' in os.environ.get('CHECK_PRM', '')
AT = [None, T1, T2]; ID = [None, 1, 2]; AMT = [-1000, 0, 1000]

# 예산 원장: (예약 누계의 부호, 사용 누계의 부호), 반드시 있는 칸, 사유
EV = {'RESERVED': ('RESERVE:1', 1, 0, ['ORDER_ID'], [None]), 'REJECTED': ('REJECT:1', 0, 0, ['ORDER_ID'], ['BUDGET_SHORTAGE']),
      'SETTLED': ('SETTLE:1', -1, 1, ['ORDER_ID', 'PAYMENT_ID'], [None]), 'RELEASED': ('SETTLE:1', -1, 0, ['ORDER_ID'], ['PAYMENT_EXPIRED', 'PAYMENT_FAILED', 'CANCELED_BEFORE_PAYMENT']),
      'RESTORED': ('RESTORE:1:1', 0, -1, ['ORDER_ID'], ['ORDER_CANCELED', 'ORDER_RETURNED']), 'ACCRUED': ('ACCRUE:1', 0, 1, ['POINT_LEDGER_ID'], [None]),
      'ACCRUAL_REVERSED': ('ACCRUE_REVERSE:1', 0, -1, ['POINT_LEDGER_ID'], None), 'ADJUSTED': ('ADJUST:1', None, None, ['PROCESSED_BY_ADMIN_USER_ID', 'EVENT_DETAIL_DESC'], ['ADMIN_ADJUSTMENT'])}
def rule_budget(r):
    bad = []; g = lambda c, ok: ok or bad.append(c)
    e = r['BUDGET_EVENT_TYPE_CD']
    if e not in EV: return ['유형']
    key, a, b, must, why = EV[e]; k = r['BUDGET_EVENT_KEY_VAL']; ok_ = lambda x, w: x == 0 if w == 0 else x * w >= 0      # 0원도 받는다: 글은 부호만 정했다
    g('키 접두어', k.startswith(key.split(':')[0] + ':') or (e == 'RESTORED' and k.startswith('RESTORE_FREEBIE:')))
    if a is not None: g('부호', ok_(r['RESERVED_DELTA_AMT'], a) and ok_(r['USED_DELTA_AMT'], b))
    g('필수 칸', all(r[c] is not None for c in must)); g('환원 상품', e != 'RESTORED' or not k.startswith('RESTORE:') or f(r['ORDER_ITEM_ID']))
    # 글은 사유의 값만 적고 사건과의 짝은 적지 않았다. --reason을 주면 짝까지 본다 (05의 확인할 것 1)
    if REASON: g('사유', why is None or r['BUDGET_EVENT_REASON_CD'] in why)
    g('0 이상', min(r['REQUESTED_AMT'], r['RESERVED_AFTER_AMT'], r['USED_AFTER_AMT']) >= 0 and r['BUDGET_AMT'] >= 1)
    return bad
BUD = {'BUDGET_EVENT_TYPE_CD': list(EV), 'BUDGET_EVENT_KEY_VAL': sorted({v[0] for v in EV.values()} | {'RESTORE_FREEBIE:1', 'X:1'}),
       'BUDGET_EVENT_REASON_CD': [None, 'PAYMENT_EXPIRED', 'PAYMENT_FAILED', 'CANCELED_BEFORE_PAYMENT', 'BUDGET_SHORTAGE', 'ORDER_CANCELED', 'ORDER_RETURNED', 'ADMIN_ADJUSTMENT'],
       'REQUESTED_AMT': AMT, 'RESERVED_DELTA_AMT': AMT, 'USED_DELTA_AMT': AMT, 'RESERVED_AFTER_AMT': AMT, 'USED_AFTER_AMT': AMT, 'BUDGET_AMT': [0, 1, 5000], 'SOURCE_BUDGET_LEDGER_ID': [None, 9],
       **{c: [None, 1] for c in ('ORDER_ID', 'ORDER_ITEM_ID', 'PAYMENT_ID', 'MEMBER_COUPON_ID', 'POINT_LEDGER_ID', 'BATCH_RUN_ID', 'PROCESSED_BY_ADMIN_USER_ID')}, 'EVENT_DETAIL_DESC': [None, '정정']}
def bud(e):
    key, a, b, must, why = EV[e]; r = {c: None for c in BUD}
    r.update(BUDGET_EVENT_TYPE_CD=e, BUDGET_EVENT_KEY_VAL=key, BUDGET_EVENT_REASON_CD=(why or [None])[0], REQUESTED_AMT=1000, RESERVED_DELTA_AMT=1000 * (a or 0), USED_DELTA_AMT=1000 * (1 if b is None else b), RESERVED_AFTER_AMT=1000, USED_AFTER_AMT=1000, BUDGET_AMT=5000)
    for c in must: r[c] = '정정' if c == 'EVENT_DETAIL_DESC' else 1
    if e == 'RESTORED': r['ORDER_ITEM_ID'] = 1
    if e in ('SETTLED', 'RELEASED', 'RESTORED', 'ACCRUAL_REVERSED'): r['SOURCE_BUDGET_LEDGER_ID'] = 9
    return r

NC = ('NO_ISSUE_LIMIT', 'NO_MAX_DISCOUNT', 'NO_BUDGET')
def rule_approval(r):
    bad = []; g = lambda c, ok: ok or bad.append(c); s, who, at = r['APPROVAL_STATUS_CD'], r['DECIDED_BY_ADMIN_USER_ID'], r['DECIDED_AT']
    g('회차', r['APPROVAL_ROUND_SN'] >= 1); g('대기면 결정 없음', (s == 'PENDING') == n(who) == n(at) if s == 'PENDING' or n(who) or n(at) else True); g('결정 짝', same(who, at) and (s == 'PENDING') == n(who))
    g('다른 사람', s not in ('APPROVED', 'REJECTED') or n(who) or who != r['REQUESTED_BY_ADMIN_USER_ID']); g('회수는 본인', s != 'REVOKED' or n(who) or who == r['REQUESTED_BY_ADMIN_USER_ID'])
    g('시각', at is None or at >= r['REQUESTED_AT']); g('반려 사유', (s == 'REJECTED') == f(r['REJECTION_REASON_CD'])); g('반려면 글도', n(r['REJECTION_REASON_CD']) or bool((r['DECISION_COMMENT_DESC'] or '').strip()))   # PM-187 B: 코드와 글 모두, 공백 글은 안 됨
    b, c = r['DISCOUNT_COST_BASIS_CD'], r['MAX_DISCOUNT_COST_AMT']; g('비용', (b in NC) == n(c) and (c is None or c >= 0)); g('사유와 근거', ('NOT_CALCULABLE' in r['APPROVAL_TRIGGER_CD']) == (b in NC))
    return bad
APP = {'APPROVAL_ROUND_SN': [0, 1, 2], 'APPROVAL_REQUEST_TYPE_CD': ['INITIAL_START', 'CHANGE_BEFORE_START', 'CHANGE_AFTER_START'], 'APPROVAL_STATUS_CD': ['PENDING', 'APPROVED', 'REJECTED', 'REVOKED'],
       'APPROVAL_TRIGGER_CD': ['RATE_EXCEEDED', 'COST_EXCEEDED', 'COST_NOT_CALCULABLE', 'RATE_COST_EXCEEDED', 'RATE_EXCEEDED_COST_NOT_CALCULABLE'], 'REQUESTED_BY_ADMIN_USER_ID': [1, 2], 'REQUESTED_AT': [T1, T2], 'DECIDED_BY_ADMIN_USER_ID': ID, 'DECIDED_AT': AT,
       'REJECTION_REASON_CD': [None, 'COST_TOO_HIGH', 'OTHER'], 'DECISION_COMMENT_DESC': [None, '의견', '', '   '], 'DISCOUNT_COST_BASIS_CD': ['BUDGET_AMOUNT', 'ISSUE_LIMIT', *NC], 'MAX_DISCOUNT_COST_AMT': [None, 0, 1000]}
a0 = dict({c: None for c in APP}, APPROVAL_ROUND_SN=1, APPROVAL_REQUEST_TYPE_CD='INITIAL_START', APPROVAL_STATUS_CD='PENDING', APPROVAL_TRIGGER_CD='COST_EXCEEDED', REQUESTED_BY_ADMIN_USER_ID=1, REQUESTED_AT=T1, DISCOUNT_COST_BASIS_CD='BUDGET_AMOUNT', MAX_DISCOUNT_COST_AMT=1000)
a1 = dict(a0, APPROVAL_STATUS_CD='APPROVED', DECIDED_BY_ADMIN_USER_ID=2, DECIDED_AT=T2); a2 = dict(a1, APPROVAL_STATUS_CD='REJECTED', REJECTION_REASON_CD='OTHER', DECISION_COMMENT_DESC='의견')
a3 = dict(a1, APPROVAL_STATUS_CD='REVOKED', DECIDED_BY_ADMIN_USER_ID=1); a4 = dict(a0, APPROVAL_TRIGGER_CD='COST_NOT_CALCULABLE', DISCOUNT_COST_BASIS_CD='NO_BUDGET', MAX_DISCOUNT_COST_AMT=None)

def rule_coupon(r):
    bad = []; g = lambda c, ok: ok or bad.append(c); s, w = r['COUPON_STATUS_CD'], r['ISSUE_ROUTE_CD']
    g('유형', r['DISCOUNT_POLICY_TYPE_CD'] in ('PRODUCT_COUPON', 'CART_COUPON', 'DELIVERY_FEE_COUPON')); g('기간', r['EXPIRES_AT'] > r['USAGE_START_AT'])
    g('예약', (s == 'RESERVED') == f(r['RESERVED_ORDER_ID']) and same(r['RESERVED_ORDER_ID'], r['RESERVED_AT'])); g('사용', (s == 'USED') == f(r['USED_ORDER_ID']) and same(r['USED_ORDER_ID'], r['USED_AT']))
    g('회수', (s == 'REVOKED') == f(r['REVOCATION_REASON_CD'])); g('근거 일시', (w in ('JOIN', 'FIRST_PURCHASE')) == f(r['ISSUE_SOURCE_OCCURRED_AT'])); g('근거 주문', (w == 'FIRST_PURCHASE') == f(r['ISSUE_SOURCE_ORDER_ID'])); g('행 버전', r['ROW_VER'] >= 0)
    # 아래 셋은 확정 글에 없고 DDL 설명에서 받아들인 것
    k = r['COUPON_PACK_ITEM_ID']; g('팩', (w != 'GRADE_COUPON_PACK' or f(k)) and (n(k) or w in ('GRADE_COUPON_PACK', 'JOIN', 'FIRST_PURCHASE')))
    g('클레임', (w == 'CLAIM_COMPENSATION') == f(r['CLAIM_ID'])); g('지급자', (w == 'ADMIN_GRANT') == f(r['ISSUED_BY_ADMIN_USER_ID']))
    return bad
CPN = {'DISCOUNT_POLICY_TYPE_CD': ['PRODUCT_COUPON', 'CART_COUPON', 'DELIVERY_FEE_COUPON', 'INSTANT_DISCOUNT'], 'COUPON_STATUS_CD': ['AVAILABLE', 'RESERVED', 'USED', 'EXPIRED', 'REVOKED'], 'USAGE_START_AT': [T1, T2], 'EXPIRES_AT': [T1, T2, T3],
       'ISSUE_ROUTE_CD': ['JOIN', 'FIRST_PURCHASE', 'BIRTHDAY', 'GRADE_COUPON_PACK', 'DOWNLOAD', 'CODE_ENTRY', 'ADMIN_GRANT', 'CLAIM_COMPENSATION'], 'COUPON_PACK_ITEM_ID': [None, 1], 'CLAIM_ID': [None, 1], 'ISSUED_BY_ADMIN_USER_ID': [None, 1],
       'RESERVED_ORDER_ID': [None, 1], 'RESERVED_AT': AT, 'USED_ORDER_ID': [None, 1], 'USED_AT': AT, 'REVOCATION_REASON_CD': [None, 'MERGE_LIMIT', 'POLICY_STOPPED', 'ADMIN_REVOKED'], 'ROW_VER': [-1, 0, 1], 'ISSUE_SOURCE_OCCURRED_AT': AT, 'ISSUE_SOURCE_ORDER_ID': [None, 1]}
c0 = dict({c: None for c in CPN}, DISCOUNT_POLICY_TYPE_CD='PRODUCT_COUPON', COUPON_STATUS_CD='AVAILABLE', USAGE_START_AT=T1, EXPIRES_AT=T3, ISSUE_ROUTE_CD='DOWNLOAD', ROW_VER=0)
CB = [c0, dict(c0, COUPON_STATUS_CD='RESERVED', RESERVED_ORDER_ID=1, RESERVED_AT=T2), dict(c0, COUPON_STATUS_CD='USED', USED_ORDER_ID=1, USED_AT=T2), dict(c0, COUPON_STATUS_CD='REVOKED', REVOCATION_REASON_CD='POLICY_STOPPED'),
      dict(c0, ISSUE_ROUTE_CD='JOIN', COUPON_PACK_ITEM_ID=1, ISSUE_SOURCE_OCCURRED_AT=T1), dict(c0, ISSUE_ROUTE_CD='FIRST_PURCHASE', COUPON_PACK_ITEM_ID=1, ISSUE_SOURCE_OCCURRED_AT=T1, ISSUE_SOURCE_ORDER_ID=1),
      dict(c0, ISSUE_ROUTE_CD='GRADE_COUPON_PACK', COUPON_PACK_ITEM_ID=1), dict(c0, ISSUE_ROUTE_CD='ADMIN_GRANT', ISSUED_BY_ADMIN_USER_ID=1), dict(c0, ISSUE_ROUTE_CD='CLAIM_COMPENSATION', CLAIM_ID=1)]

ST = ['AVAILABLE', 'RESERVED', 'USED', 'EXPIRED', 'REVOKED']
MOVE = {'ISSUED': {(None, 'AVAILABLE')}, 'RESERVED': {('AVAILABLE', 'RESERVED')}, 'RESERVATION_RELEASED': {('RESERVED', 'AVAILABLE'), ('RESERVED', 'EXPIRED')}, 'USED': {('RESERVED', 'USED')}, 'RESTORED': {('USED', 'AVAILABLE')},
        'EXPIRED': {('AVAILABLE', 'EXPIRED')}, 'REVOKED': {('AVAILABLE', 'REVOKED')}, 'MEMBER_MERGED': {('AVAILABLE', 'AVAILABLE')}}   # 처음에는 예약·사용 쿠폰의 이동도 된다고 읽었다
WHY = {'RESERVATION_RELEASED': ('PAYMENT_EXPIRED', 'PAYMENT_FAILED', 'CANCELED_BEFORE_PAYMENT'), 'RESTORED': ('ORDER_CANCELED', 'ORDER_RETURNED'), 'REVOKED': ('MERGE_LIMIT', 'POLICY_STOPPED', 'ADMIN_REVOKED')}
def rule_hist(r):
    bad = []; g = lambda c, ok: ok or bad.append(c); e, w = r['COUPON_EVENT_TYPE_CD'], r['COUPON_EVENT_REASON_CD']; v = r['AFTER_MEMBER_COUPON_ROW_VER']
    g('버전', v >= 0 and (e == 'ISSUED') == (v == 0)); g('상태 짝', (r['BEFORE_STATUS_CD'], r['AFTER_STATUS_CD']) in MOVE.get(e, ())); g('사유', w in WHY[e] if e in WHY else w is None)
    g('주문', e not in ('RESERVED', 'RESERVATION_RELEASED', 'USED', 'RESTORED') or f(r['ORDER_ID'])); g('이동 전 회원', (e == 'MEMBER_MERGED') == f(r['BEFORE_MEMBER_ID'])); g('관리자', w != 'ADMIN_REVOKED' or f(r['PROCESSED_BY_ADMIN_USER_ID']))
    return bad
HIS = {'AFTER_MEMBER_COUPON_ROW_VER': [-1, 0, 1, 2], 'COUPON_EVENT_TYPE_CD': list(MOVE), 'COUPON_EVENT_REASON_CD': [None] + [x for v in WHY.values() for x in v], 'BEFORE_STATUS_CD': [None] + ST, 'AFTER_STATUS_CD': ST,
       **{c: [None, 1] for c in ('ORDER_ID', 'ORDER_ITEM_ID', 'CLAIM_ID', 'BEFORE_MEMBER_ID', 'BATCH_RUN_ID', 'PROCESSED_BY_ADMIN_USER_ID')}}
def his(e, w=None):
    b, a = sorted(MOVE[e], key=str)[0]; r = dict({c: None for c in HIS}, COUPON_EVENT_TYPE_CD=e, AFTER_MEMBER_COUPON_ROW_VER=int(e != 'ISSUED'), BEFORE_STATUS_CD=b, AFTER_STATUS_CD=a, COUPON_EVENT_REASON_CD=w or (WHY[e][0] if e in WHY else None))
    if e in ('RESERVED', 'RESERVATION_RELEASED', 'USED', 'RESTORED'): r['ORDER_ID'] = 1
    if e == 'MEMBER_MERGED': r['BEFORE_MEMBER_ID'] = 1
    if w == 'ADMIN_REVOKED': r['PROCESSED_BY_ADMIN_USER_ID'] = 1
    return r

C.TABLES = [('PRM_DISCOUNT_POLICY_BUDGET_LEDGER', rule_budget, BUD, [bud(e) for e in EV]), ('PRM_DISCOUNT_POLICY_APPROVAL_HIST', rule_approval, APP, [a0, a1, a2, a3, a4]),
            ('PRM_MEMBER_COUPON', rule_coupon, CPN, CB), ('PRM_MEMBER_COUPON_HIST', rule_hist, HIS, [his(e) for e in MOVE] + [his('REVOKED', 'ADMIN_REVOKED')])]
def load():
    out = {}
    for x in sorted(os.listdir(D)):
        if not x.endswith('.sql') or x.startswith('.'): continue
        for t, body in re.findall(r'CREATE TABLE (\w+) \((.*?)\n\) ENGINE', open(os.path.join(D, x), encoding='utf-8').read(), re.S):
            out[t] = {m[0]: m[1] for m in re.findall(r'CONSTRAINT (CK_\w+) CHECK \((.*)\),?$', body, re.M)}
    return out
C.load = load; C.SRC = D
if __name__ == '__main__': sys.exit(C.main())
