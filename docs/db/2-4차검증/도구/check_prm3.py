# 할인·쿠폰·회원 2차의 셋째 묶음(정책 정의, 캠페인, 일별 실적, 실적 변경 기록, 쿠폰팩, 임직원 한도)의 CHECK를 두 길로 견준다 (23번, 모형).
# 규칙은 확정설계_마케팅전시 1·4·7·10·12장, 확정설계_회원 1장, 옛 정의(prm/data.py)를 읽고 V 파일의 업무 CHECK를 보기 전에 썼다. 코드 값 목록만 V 파일에서 옮겼다.
# 사용: python3 check_prm3.py <V61~V64가 든 폴더>
import os, re, sys
sys.dont_write_bytecode = True; sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
EXTRA = '--extra' in os.environ.get('CHECK_PRM', '')      # 글에 적히지 않은 규칙까지 본다
import check_prm as P
C = P.C; n, f, same, T1, T2, T3 = C.n, C.f, C.same, C.T1, C.T2, C.T3; CP = ('PRODUCT_COUPON', 'CART_COUPON', 'DELIVERY_FEE_COUPON'); Y = ['Y', 'N']

def rule_policy(r):
    bad = []; g = lambda c, ok: ok or bad.append(c); t, m, a, rt, mx = (r[c] for c in ('DISCOUNT_POLICY_TYPE_CD', 'BENEFIT_METHOD_CD', 'DISCOUNT_AMT', 'DISCOUNT_RT', 'MAX_DISCOUNT_AMT'))
    g('번호', bool(re.match(r'PRM[0-9]{8}\Z', r['DISCOUNT_POLICY_NO']))); g('기간', r['POLICY_END_AT'] > r['POLICY_START_AT']); g('유의 사항', t != 'FREEBIE' or f(r['NOTICE_DESC'])); g('최소 금액·버전', r['MIN_PURCHASE_AMT'] >= 0 and r['ROW_VER'] >= 0)
    g('유형과 방식', n(m) if t == 'FREEBIE' else f(m) and (m != 'FREE_SHIPPING' or t == 'DELIVERY_FEE_COUPON') and (t != 'POINT_ACCRUAL' or m != 'FREE_SHIPPING'))
    g('혜택 값', f(a) and a >= 1 and n(rt, mx) if m == 'FIXED_AMOUNT' else f(rt) and .1 <= rt <= 100 and n(a) and (mx is None or mx >= 1) if m == 'RATE' else n(a, rt, mx))
    g('결재', (r['APPROVAL_REQUIRED_YN'] == 'Y') == f(r['APPROVAL_STATUS_CD'])); u = r['USE_YN'] == 'N'; g('중지', u == f(r['STOP_REASON_CD']) and u == f(r['STOPPED_AT'])); g('발급분 회수', r['ISSUED_COUPON_REVOKED_YN'] == 'N' or (u and t in CP))
    return bad
POL = {'DISCOUNT_POLICY_NO': ['PRM26120001', 'PRM2612001', 'PRX26120001'], 'DISCOUNT_POLICY_TYPE_CD': [*CP, 'INSTANT_DISCOUNT', 'BUNDLE_DISCOUNT', 'PAYMENT_METHOD_DISCOUNT', 'FREEBIE', 'POINT_ACCRUAL'], 'NOTICE_DESC': [None, '안내'], 'BENEFIT_METHOD_CD': [None, 'FIXED_AMOUNT', 'RATE', 'FREE_SHIPPING'], 'DISCOUNT_AMT': [None, 0, 1, 5000],
       'DISCOUNT_RT': [None, 0, .1, 10.0, 100, 100.1], 'MAX_DISCOUNT_AMT': [None, -5000, 0, 1], 'MIN_PURCHASE_AMT': [-1, 0], 'POLICY_START_AT': [T1, T2], 'POLICY_END_AT': [T1, T2, T3], 'APPROVAL_REQUIRED_YN': Y, 'APPROVAL_STATUS_CD': [None, 'PENDING', 'APPROVED'], 'USE_YN': Y, 'STOP_REASON_CD': [None, 'OTHER'], 'STOPPED_AT': [None, T2], 'ISSUED_COUPON_REVOKED_YN': Y, 'ROW_VER': [-1, 0]}
p0 = dict({c: None for c in POL}, DISCOUNT_POLICY_NO='PRM26120001', DISCOUNT_POLICY_TYPE_CD='CART_COUPON', BENEFIT_METHOD_CD='RATE', DISCOUNT_RT=10.0, MAX_DISCOUNT_AMT=1, MIN_PURCHASE_AMT=0, POLICY_START_AT=T1, POLICY_END_AT=T3, APPROVAL_REQUIRED_YN='N', USE_YN='Y', ISSUED_COUPON_REVOKED_YN='N', ROW_VER=0)
p1 = dict(p0, BENEFIT_METHOD_CD='FIXED_AMOUNT', DISCOUNT_RT=None, MAX_DISCOUNT_AMT=None, DISCOUNT_AMT=5000)
PB = [p0, p1, dict(p1, DISCOUNT_POLICY_TYPE_CD='DELIVERY_FEE_COUPON', BENEFIT_METHOD_CD='FREE_SHIPPING', DISCOUNT_AMT=None), dict(p1, DISCOUNT_POLICY_TYPE_CD='FREEBIE', BENEFIT_METHOD_CD=None, DISCOUNT_AMT=None, NOTICE_DESC='안내'), dict(p0, DISCOUNT_POLICY_TYPE_CD='INSTANT_DISCOUNT', APPROVAL_REQUIRED_YN='Y', APPROVAL_STATUS_CD='PENDING'),
      dict(p0, USE_YN='N', STOP_REASON_CD='OTHER', STOPPED_AT=T2, ISSUED_COUPON_REVOKED_YN='Y'), dict(p1, DISCOUNT_POLICY_TYPE_CD='POINT_ACCRUAL')]

def rule_campaign(r):
    bad = []; g = lambda c, ok: ok or bad.append(c); g('번호', bool(re.match(r'CMP[0-9]{8}\Z', r['CAMPAIGN_NO']))); g('기간', r['CAMPAIGN_END_AT'] > r['CAMPAIGN_START_AT']); g('금액', all(n(r[c]) or r[c] >= 1 for c in CAMT)); g('취소', (r['CAMPAIGN_STATUS_CD'] == 'CANCELED') == f(r['CANCEL_REASON_DESC']))
    g('UTM', n(r['UTM_CAMPAIGN_VAL']) or bool(re.match(r'[a-z0-9][a-z0-9_.-]*\Z', r['UTM_CAMPAIGN_VAL']))); g('버전', r['ROW_VER'] >= 0); return bad
CAMT = ('DISCOUNT_BUDGET_AMT', 'ADVERTISING_BUDGET_AMT', 'TARGET_SALES_AMT', 'TARGET_NEW_MEMBER_CNT')
CAM = {'CAMPAIGN_NO': ['CMP26120001', 'CMP2612', 'cmp26120001'], 'CAMPAIGN_STATUS_CD': ['PLANNING', 'CONFIRMED', 'CLOSED', 'CANCELED'], 'CAMPAIGN_START_AT': [T1, T2], 'CAMPAIGN_END_AT': [T1, T2, T3], **{c: [None, 0, 1] for c in CAMT}, 'UTM_CAMPAIGN_VAL': [None, '26fw_outer', '26FW', '_x', 'a b', ''], 'CANCEL_REASON_DESC': [None, '취소'], 'ROW_VER': [-1, 0]}
c0 = dict({c: None for c in CAM}, CAMPAIGN_NO='CMP26120001', CAMPAIGN_STATUS_CD='PLANNING', CAMPAIGN_START_AT=T1, CAMPAIGN_END_AT=T3, ROW_VER=0); CB = [c0, dict(c0, CAMPAIGN_STATUS_CD='CANCELED', CANCEL_REASON_DESC='취소', UTM_CAMPAIGN_VAL='26fw_outer')]

CPM = ['ISSUED_COUPON_CNT', 'USED_COUPON_CNT', 'RESTORED_COUPON_CNT', 'EXPIRED_COUPON_CNT', 'REVOKED_COUPON_CNT']
MET = CPM + ['APPLIED_ORDER_CNT', 'APPLIED_MEMBER_CNT', 'FIRST_PURCHASE_ORDER_CNT', 'APPLIED_ITEM_QTY', 'APPLIED_SALES_AMT', 'DISCOUNT_AMT', 'RESTORED_DISCOUNT_AMT', 'ACCRUED_POINT_AMT', 'ACCRUAL_REVERSED_POINT_AMT', 'FREEBIE_GIVEN_QTY', 'FREEBIE_GIVEN_VALUE_AMT', 'FREEBIE_RESTORED_VALUE_AMT', 'BUDGET_ADJUSTED_AMT', 'BUDGET_REJECTED_ORDER_CNT']
def rule_stat(r): return [c for c in MET if c != 'BUDGET_ADJUSTED_AMT' and r[c] < 0]
STA = {c: [-1, 0, 1] for c in MET}

def rule_change(r):
    bad = []; g = lambda c, ok: ok or bad.append(c); t, m, k, v = r['CHANGE_SOURCE_TYPE_CD'], r['STAT_APPLY_METHOD_CD'], r['STAT_METRIC_CD'], r['METRIC_DELTA_VAL']; cor, cou = t == 'STAT_CORRECTION', t == 'COUPON_EVENT'; s = r['PROCESS_STATUS_CD']; at = (r['APPLIED_AT'], r['BATCH_RUN_ID'])
    g('원천 행', n(r['SOURCE_ROW_ID']) if cor or cou else not EXTRA or f(r['SOURCE_ROW_ID'])); g('증감 칸', f(k, v) and v != 0 if m == 'DELTA' else n(k, v)); g('방법', (m == 'DELTA') == (cor or cou)); g('쿠폰 지표', not cou or (k in CPM and f(v) and v > 0))
    g('반영', f(*at) if s == 'APPLIED' else n(*at)); g('시도', r['ATTEMPT_CNT'] >= 0); g('실패면 다음 시도 없음', s != 'FAILED' or n(r['NEXT_ATTEMPT_AT'])); g('정정', cor == f(r['PROCESSED_BY_ADMIN_USER_ID']) and cor == f(r['CORRECTION_REASON_DESC']) and (cor or n(r['SOURCE_STAT_CHANGE_ID'])))
    g('실패 사유', (s != 'FAILED' or f(r['FAILURE_REASON_CD'])) and (s != 'APPLIED' or n(r['FAILURE_REASON_CD'])))   # 글에 없던 규칙. DB가 더 엄격하고 뜻에 맞아 받아들임 (2026-12-25)
    return bad
CHG = {'CHANGE_SOURCE_TYPE_CD': ['ORDER_DISCOUNT', 'ORDER_RESTORE', 'POINT_ACCRUAL', 'FREEBIE', 'BUDGET_EVENT', 'COUPON_EVENT', 'STAT_CORRECTION'], 'SOURCE_ROW_ID': [None, 1], 'STAT_APPLY_METHOD_CD': ['RECALCULATE', 'DELTA'], 'STAT_METRIC_CD': [None, 'ISSUED_COUPON_CNT', 'REVOKED_COUPON_CNT', 'APPLIED_ORDER_CNT', 'DISCOUNT_AMT'],
       'METRIC_DELTA_VAL': [None, -1, 0, 1], 'PROCESS_STATUS_CD': ['PENDING', 'APPLIED', 'FAILED'], 'APPLIED_AT': [None, T2], 'BATCH_RUN_ID': [None, 1], 'ATTEMPT_CNT': [-1, 0, 1], 'NEXT_ATTEMPT_AT': [None, T3], 'FAILURE_REASON_CD': [None, 'OTHER_ERROR'], 'SOURCE_STAT_CHANGE_ID': [None, 1], 'PROCESSED_BY_ADMIN_USER_ID': [None, 1], 'CORRECTION_REASON_DESC': [None, '정정']}
h0 = dict({c: None for c in CHG}, CHANGE_SOURCE_TYPE_CD='ORDER_DISCOUNT', SOURCE_ROW_ID=1, STAT_APPLY_METHOD_CD='RECALCULATE', PROCESS_STATUS_CD='PENDING', ATTEMPT_CNT=0, NEXT_ATTEMPT_AT=T3); h1 = dict(h0, CHANGE_SOURCE_TYPE_CD='COUPON_EVENT', SOURCE_ROW_ID=None, STAT_APPLY_METHOD_CD='DELTA', STAT_METRIC_CD='ISSUED_COUPON_CNT', METRIC_DELTA_VAL=1)
HB = [h0, h1, dict(h1, CHANGE_SOURCE_TYPE_CD='STAT_CORRECTION', STAT_METRIC_CD='DISCOUNT_AMT', METRIC_DELTA_VAL=-1, SOURCE_STAT_CHANGE_ID=1, PROCESSED_BY_ADMIN_USER_ID=1, CORRECTION_REASON_DESC='정정'), dict(h0, PROCESS_STATUS_CD='APPLIED', APPLIED_AT=T2, BATCH_RUN_ID=1, NEXT_ATTEMPT_AT=None, ATTEMPT_CNT=1), dict(h0, PROCESS_STATUS_CD='FAILED', FAILURE_REASON_CD='OTHER_ERROR', NEXT_ATTEMPT_AT=None, ATTEMPT_CNT=1)]

def rule_cpack(r):
    bad = []; g = lambda c, ok: ok or bad.append(c); s = r['STOP_REASON_CD']; d = [r[c] for c in ('DELETED_BY_TYPE_CD', 'DELETED_BY', 'DELETED_AT')]; g('번호', bool(re.match(r'CPK[0-9]{8}\Z', r['COUPON_PACK_NO']))); g('중지', (r['USE_YN'] == 'N') == f(s)); g('기타 상세', s != 'OTHER' or f(r['STOP_DETAIL_DESC']))
    g('중지 일시', f(r['STOPPED_AT']) if f(s) and s != 'PREPARING' else n(r['STOPPED_AT'])); g('삭제', same(*d) and (n(d[2]) or r['USE_YN'] == 'N')); g('삭제는 중지 뒤', not EXTRA or n(d[2]) or s != 'PREPARING'); g('버전', r['ROW_VER'] >= 0); return bad
CPA = {'COUPON_PACK_NO': ['CPK26120001', 'CPK1', 'CPX26120001'], 'USE_YN': Y, 'STOP_REASON_CD': [None, 'PREPARING', 'REPLACED', 'OTHER'], 'STOP_DETAIL_DESC': [None, '상세'], 'STOPPED_AT': [None, T2], 'ROW_VER': [-1, 0], 'DELETED_BY_TYPE_CD': [None, 'ADMIN'], 'DELETED_BY': [None, '7'], 'DELETED_AT': [None, T3]}
q0 = dict({c: None for c in CPA}, COUPON_PACK_NO='CPK26120001', USE_YN='N', STOP_REASON_CD='PREPARING', ROW_VER=0); q1 = dict(q0, STOP_REASON_CD='OTHER', STOP_DETAIL_DESC='상세', STOPPED_AT=T2); QB = [q0, dict(q0, USE_YN='Y', STOP_REASON_CD=None), q1, dict(q1, DELETED_BY_TYPE_CD='ADMIN', DELETED_BY='7', DELETED_AT=T3)]

def rule_limit(r):
    bad = []; g = lambda c, ok: ok or bad.append(c); b, a, L, rs, us, mg, bk = (r[c] for c in ('BASE_DISCOUNT_LIMIT_AMT', 'ADJUSTED_LIMIT_AMT', 'ANNUAL_DISCOUNT_LIMIT_AMT', 'RESERVED_DISCOUNT_AMT', 'USED_DISCOUNT_AMT', 'MERGED_USED_DISCOUNT_AMT', 'RESTORED_DISCOUNT_AMT'))
    g('연도', 2020 <= r['DISCOUNT_YEAR_VAL'] <= 2100); g('음수', min(b, L, rs, us, mg, bk) >= 0); g('적용 한도', L == b + a); g('한도 안', rs + us <= L); g('병합', (r['LIMIT_STATUS_CD'] == 'MERGED') == f(r['MERGED_INTO_DISCOUNT_LIMIT_ID'])); g('버전', r['ROW_VER'] >= 0)
    g('조정 짝', same(*[r[c] for c in ('LIMIT_ADJUST_REASON_CD', 'LIMIT_ADJUSTED_BY_ADMIN_USER_ID', 'LIMIT_ADJUSTED_AT')]) and (a == 0 or f(r['LIMIT_ADJUST_REASON_CD']))); return bad
LIM = {'DISCOUNT_YEAR_VAL': [2019, 2020, 2026, 2100, 2101], 'LIMIT_STATUS_CD': ['AVAILABLE', 'ELIGIBILITY_ENDED', 'MERGED', 'CLOSED'], 'BASE_DISCOUNT_LIMIT_AMT': [-1, 0, 1000], 'ADJUSTED_LIMIT_AMT': [-1001, -100, 0, 500], 'ANNUAL_DISCOUNT_LIMIT_AMT': [-1, 0, 900, 1000, 1500], 'RESERVED_DISCOUNT_AMT': [-1, 0, 400, 1001], 'USED_DISCOUNT_AMT': [-1, 0, 600, 1001],
       'MERGED_USED_DISCOUNT_AMT': [-1, 0, 9999], 'RESTORED_DISCOUNT_AMT': [-1, 0, 100], 'MERGED_INTO_DISCOUNT_LIMIT_ID': [None, 2], 'LIMIT_ADJUST_REASON_CD': [None, 'OTHER'], 'LIMIT_ADJUSTED_BY_ADMIN_USER_ID': [None, 1], 'LIMIT_ADJUSTED_AT': [None, T2], 'ROW_VER': [-1, 0]}
l0 = dict({c: None for c in LIM}, DISCOUNT_YEAR_VAL=2026, LIMIT_STATUS_CD='AVAILABLE', BASE_DISCOUNT_LIMIT_AMT=1000, ADJUSTED_LIMIT_AMT=0, ANNUAL_DISCOUNT_LIMIT_AMT=1000, RESERVED_DISCOUNT_AMT=400, USED_DISCOUNT_AMT=600, MERGED_USED_DISCOUNT_AMT=9999, RESTORED_DISCOUNT_AMT=100, ROW_VER=0)
LB = [l0, dict(l0, LIMIT_STATUS_CD='MERGED', MERGED_INTO_DISCOUNT_LIMIT_ID=2), dict(l0, ADJUSTED_LIMIT_AMT=500, ANNUAL_DISCOUNT_LIMIT_AMT=1500, LIMIT_ADJUST_REASON_CD='OTHER', LIMIT_ADJUSTED_BY_ADMIN_USER_ID=1, LIMIT_ADJUSTED_AT=T2)]
C.TABLES = [('PRM_DISCOUNT_POLICY', rule_policy, POL, PB), ('PRM_CAMPAIGN', rule_campaign, CAM, CB), ('PRM_DISCOUNT_POLICY_DAILY_STAT', rule_stat, STA, [{c: 0 for c in MET}]), ('PRM_DISCOUNT_POLICY_DAILY_STAT_CHANGE', rule_change, CHG, HB), ('PRM_COUPON_PACK', rule_cpack, CPA, QB), ('MBR_EMPLOYEE_ANNUAL_DISCOUNT_LIMIT', rule_limit, LIM, LB)]
if __name__ == '__main__': sys.exit(C.main())
