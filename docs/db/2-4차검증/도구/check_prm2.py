# 할인·쿠폰·회원 2차의 둘째 묶음(적용 규칙, 대상, 쿠폰팩 구성, 회원 제재)의 CHECK를 두 길로 견준다 (23번, 모형). 방식은 check_prm.py와 같다.
# 규칙은 확정 글(확정설계_마케팅전시 2·6·13장, 확정설계_회원 2장)과 옛 정의(prm/data.py 테이블 수준 CHECK 문장)를 읽고, V 파일의 업무 CHECK를 보기 전에 썼다.
# 사용: python3 check_prm2.py <V61~V64가 든 폴더>
import calendar, os, sys
sys.dont_write_bytecode = True; sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
EXTRA = '--extra' in os.environ.get('CHECK_PRM', '')      # 글에 적히지 않은 제재 규칙까지 본다
import check_prm as P                                      # load, 표 목록 바꾸기를 함께 쓴다
C = P.C; n, f, same, T1, T2, T3 = C.n, C.f, C.same, C.T1, C.T2, C.T3
ge1 = lambda x: x is None or x >= 1
CP = ('PRODUCT_COUPON', 'CART_COUPON', 'DELIVERY_FEE_COUPON')

def rule_rule(r):
    bad = []; g = lambda c, ok: ok or bad.append(c); t = r['DISCOUNT_POLICY_TYPE_CD']; cp = t in CP
    m, d, e = r['USAGE_PERIOD_METHOD_CD'], r['USAGE_DAY_CNT'], r['USAGE_END_AT']; iss = r['DEFAULT_ISSUE_METHOD_CD']; mx, q = r['MAX_ISSUE_QTY'], r['ISSUED_QTY']; L, Lp = r['PER_MEMBER_ISSUE_LIMIT_QTY'], r['PER_MEMBER_LIMIT_PERIOD_CD']
    g('쿠폰 칸', f(m, iss) if cp else n(m, d, e, iss, r['PUBLIC_COUPON_CD'], mx, L, Lp) and q == 0)
    g('사용 기간', {'FIXED_END': f(e) and n(d), 'DAYS_AFTER_ISSUE': n(e) and f(d) and d >= 1, None: n(e, d)}[m]); g('공용 코드', (iss == 'CODE_ENTRY') == f(r['PUBLIC_COUPON_CD']))
    g('한도', ge1(mx) and q >= 0 and (mx is None or q <= mx) and ge1(L) and same(L, Lp)); g('가입 일수', ge1(r['NEW_MEMBER_JOIN_DAY_CNT']))
    a, v = r['ACCRUAL_TRIGGER_CD'], r['POINT_VALID_MONTH_CNT']; g('적립', f(a, v) and v >= 1 if t == 'POINT_ACCRUAL' else n(a, v)); g('리뷰 적립은 임직원 제외', a not in ('REVIEW_WRITTEN', 'PHOTO_REVIEW_WRITTEN') or r['EMPLOYEE_EXCLUDED_YN'] == 'Y')
    p, c, z = r['CONDITION_PAYMENT_METHOD_CD'], r['CONDITION_CARD_COMPANY_CD'], r['CONDITION_EASY_PAY_PROVIDER_CD']
    g('결제 수단', f(p) and p not in ('VIRTUAL_ACCOUNT', 'ACCOUNT_TRANSFER') if t == 'PAYMENT_METHOD_DISCOUNT' else n(p, c, z)); g('카드·간편', (n(c) or p in ('CARD', 'ONE_CLICK')) and (n(z) or p == 'EASY_PAY'))
    fi, su, fq = r['FREEBIE_ITEM_ID'], r['SUBSTITUTE_FREEBIE_ITEM_ID'], r['FREEBIE_QTY']; g('사은품', (f(fi, fq) and fq >= 1) if t == 'FREEBIE' else n(fi, su, fq)); g('대체 다름', n(su) or su != fi)
    b, re, us, ba, ex, ch, ar, al, at = (r['BUDGET_' + x] for x in ('AMT', 'RESERVED_AMT', 'USED_AMT', 'EXHAUSTION_BASE_AMT', 'EXHAUSTED_AT', 'STATUS_CHANGED_AT', 'ARCHIVED_USED_AMT', 'ARCHIVED_LEDGER_ID', 'ARCHIVED_AT'))
    g('예산', ge1(b) and min(re, us, ar) >= 0 and ar <= us and (b is None or re + us <= b)); g('예산 없음', f(b) or (re == us == ar == 0 and n(ba, ex, ch, al, at)))
    return bad
Y = ['Y', 'N']; AM = [None, -1, 0, 1000]
RUL = {'DISCOUNT_POLICY_TYPE_CD': [*CP, 'INSTANT_DISCOUNT', 'BUNDLE_DISCOUNT', 'PAYMENT_METHOD_DISCOUNT', 'FREEBIE', 'POINT_ACCRUAL'], 'NEW_MEMBER_JOIN_DAY_CNT': [None, 0, 1], 'EMPLOYEE_EXCLUDED_YN': Y,
       'USAGE_PERIOD_METHOD_CD': [None, 'FIXED_END', 'DAYS_AFTER_ISSUE'], 'USAGE_END_AT': [None, T3], 'USAGE_DAY_CNT': [None, 0, 1], 'DEFAULT_ISSUE_METHOD_CD': [None, 'AUTO', 'DOWNLOAD', 'CODE_ENTRY', 'ADMIN_GRANT'], 'PUBLIC_COUPON_CD': [None, 'WINTER26'],
       'MAX_ISSUE_QTY': [None, 0, 1, 5], 'ISSUED_QTY': [-1, 0, 1, 6], 'PER_MEMBER_ISSUE_LIMIT_QTY': [None, 0, 1], 'PER_MEMBER_LIMIT_PERIOD_CD': [None, 'MONTH'], 'ACCRUAL_TRIGGER_CD': [None, 'JOIN', 'REVIEW_WRITTEN', 'PHOTO_REVIEW_WRITTEN'], 'POINT_VALID_MONTH_CNT': [None, 0, 12],
       'CONDITION_PAYMENT_METHOD_CD': [None, 'CARD', 'ONE_CLICK', 'EASY_PAY', 'VIRTUAL_ACCOUNT', 'ACCOUNT_TRANSFER', 'MOBILE_PHONE'], 'CONDITION_CARD_COMPANY_CD': [None, 'SHINHAN'], 'CONDITION_EASY_PAY_PROVIDER_CD': [None, 'NAVER_PAY'],
       'FREEBIE_ITEM_ID': [None, 1, 2], 'SUBSTITUTE_FREEBIE_ITEM_ID': [None, 1, 2], 'FREEBIE_QTY': [None, 0, 1], 'BUDGET_AMT': AM, 'BUDGET_RESERVED_AMT': [-1, 0, 400, 1001], 'BUDGET_USED_AMT': [-1, 0, 600, 1001], 'BUDGET_EXHAUSTION_BASE_AMT': [None, 1], 'BUDGET_EXHAUSTED_AT': [None, T1],
       'BUDGET_STATUS_CHANGED_AT': [None, T1], 'BUDGET_ARCHIVED_USED_AMT': [-1, 0, 100, 700], 'BUDGET_ARCHIVED_LEDGER_ID': [None, 1], 'BUDGET_ARCHIVED_AT': [None, T1]}
z = dict({c: None for c in RUL}, EMPLOYEE_EXCLUDED_YN='N', ISSUED_QTY=0, BUDGET_RESERVED_AMT=0, BUDGET_USED_AMT=0, BUDGET_ARCHIVED_USED_AMT=0)
r1 = dict(z, DISCOUNT_POLICY_TYPE_CD='CART_COUPON', USAGE_PERIOD_METHOD_CD='FIXED_END', USAGE_END_AT=T3, DEFAULT_ISSUE_METHOD_CD='DOWNLOAD', MAX_ISSUE_QTY=5, ISSUED_QTY=1, PER_MEMBER_ISSUE_LIMIT_QTY=1, PER_MEMBER_LIMIT_PERIOD_CD='MONTH')
RB = [r1, dict(z, DISCOUNT_POLICY_TYPE_CD='PRODUCT_COUPON', USAGE_PERIOD_METHOD_CD='DAYS_AFTER_ISSUE', USAGE_DAY_CNT=1, DEFAULT_ISSUE_METHOD_CD='CODE_ENTRY', PUBLIC_COUPON_CD='WINTER26'), dict(z, DISCOUNT_POLICY_TYPE_CD='INSTANT_DISCOUNT'),
      dict(z, DISCOUNT_POLICY_TYPE_CD='INSTANT_DISCOUNT', BUDGET_AMT=1000, BUDGET_RESERVED_AMT=400, BUDGET_USED_AMT=600, BUDGET_ARCHIVED_USED_AMT=100, BUDGET_EXHAUSTION_BASE_AMT=1, BUDGET_EXHAUSTED_AT=T1, BUDGET_STATUS_CHANGED_AT=T1, BUDGET_ARCHIVED_LEDGER_ID=1, BUDGET_ARCHIVED_AT=T1),
      dict(z, DISCOUNT_POLICY_TYPE_CD='PAYMENT_METHOD_DISCOUNT', CONDITION_PAYMENT_METHOD_CD='CARD', CONDITION_CARD_COMPANY_CD='SHINHAN'), dict(z, DISCOUNT_POLICY_TYPE_CD='FREEBIE', FREEBIE_ITEM_ID=1, SUBSTITUTE_FREEBIE_ITEM_ID=2, FREEBIE_QTY=1),
      dict(z, DISCOUNT_POLICY_TYPE_CD='POINT_ACCRUAL', ACCRUAL_TRIGGER_CD='JOIN', POINT_VALID_MONTH_CNT=12)]

FKC = {'STYLE': 'STYLE_ID', 'STYLE_COLOR': 'STYLE_COLOR_ID', 'CATEGORY': 'CATEGORY_ID', 'BRAND': 'BRAND_ID', 'SEASON': 'SEASON_ID', 'MEMBER_GRADE': 'GRADE_ID'}
def rule_target(r):
    bad = []; g = lambda c, ok: ok or bad.append(c); t, inc, no = r['TARGET_TYPE_CD'], r['INCLUSION_TYPE_CD'], r['BUNDLE_GROUP_NO']; d = [r[c] for c in ('DEFINED_BUNDLE_GROUP_NO', 'BUNDLE_GROUP_NM', 'BUNDLE_MIN_QTY')]
    g('대상 하나', all(f(r[c]) == (k == t) for k, c in FKC.items())); g('제외 사유', (inc == 'EXCLUDE') == f(r['EXCLUSION_REASON_CD'])); g('기간', n(r['TARGET_APPLY_END_AT']) or r['TARGET_APPLY_END_AT'] > r['TARGET_APPLY_START_AT'])
    g('정의 행', f(*d) and d[0] >= 1 and d[2] >= 1 and n(no, r['TARGET_APPLY_END_AT']) and inc == 'INCLUDE' if t == 'BUNDLE_GROUP' else n(*d)); g('속한 행', n(no) or (inc == 'INCLUDE' and t != 'MEMBER_GRADE' and t != 'BUNDLE_GROUP' and (not EXTRA or no >= 1)))
    return bad
TAR = {'TARGET_TYPE_CD': [*FKC, 'BUNDLE_GROUP'], 'INCLUSION_TYPE_CD': ['INCLUDE', 'EXCLUDE'], **{c: [None, 1] for c in FKC.values()}, 'EXCLUSION_REASON_CD': [None, 'LOW_MARGIN'], 'DEFINED_BUNDLE_GROUP_NO': [None, 0, 1], 'BUNDLE_GROUP_NM': [None, '상의'],
       'BUNDLE_MIN_QTY': [None, 0, 1], 'BUNDLE_GROUP_NO': [None, 0, 1], 'TARGET_APPLY_START_AT': [T1, T2], 'TARGET_APPLY_END_AT': [None, T1, T2]}
t0 = dict({c: None for c in TAR}, INCLUSION_TYPE_CD='INCLUDE', TARGET_APPLY_START_AT=T1); TB = [dict(t0, TARGET_TYPE_CD=k, **{c: 1}) for k, c in FKC.items()]
TB += [dict(TB[0], INCLUSION_TYPE_CD='EXCLUDE', EXCLUSION_REASON_CD='LOW_MARGIN', TARGET_APPLY_END_AT=T2), dict(TB[0], BUNDLE_GROUP_NO=1), dict(t0, TARGET_TYPE_CD='BUNDLE_GROUP', DEFINED_BUNDLE_GROUP_NO=1, BUNDLE_GROUP_NM='상의', BUNDLE_MIN_QTY=1)]

def rule_pack(r):
    bad = []; g = lambda c, ok: ok or bad.append(c); mon = r['COUPON_PACK_TYPE_CD'] == 'GRADE_MONTHLY'; s, e = r['APPLY_START_DT'], r['APPLY_END_DT']; w, at, v = r['VERIFIED_BY_ADMIN_USER_ID'], r['VERIFIED_AT'], r['VERIFIED_ROW_VER']
    last = e is None or int(e[8:]) == calendar.monthrange(int(e[:4]), int(e[5:7]))[1]
    g('유형', r['DISCOUNT_POLICY_TYPE_CD'] in CP); g('기간', e is None or e >= s); g('월 팩 1일·말일', not mon or (s[8:] == '01' and last)); g('장수·순서', r['ISSUE_QTY'] >= 1 and r['SORT_SN'] >= 1 and r['ROW_VER'] >= 0)
    g('지연', 0 <= r['ISSUE_DELAY_DAY_CNT'] <= 90 and (not mon or r['ISSUE_DELAY_DAY_CNT'] == 0)); g('확인 짝', same(w, at, v)); g('다른 사람', n(w) or w != r['REGISTERED_BY_ADMIN_USER_ID'])
    g('확인한 버전', n(v) or f(r['FIRST_ISSUED_AT']) or v == r['ROW_VER']); g('발급은 확인 뒤', n(r['FIRST_ISSUED_AT']) or f(w, at, v)); g('중지 짝', same(r['STOP_REASON_CD'], r['STOPPED_AT']))
    return bad
PAK = {'COUPON_PACK_TYPE_CD': ['GRADE_MONTHLY', 'JOIN', 'FIRST_PURCHASE'], 'DISCOUNT_POLICY_TYPE_CD': [*CP, 'FREEBIE'], 'APPLY_START_DT': ['2027-01-01', '2027-01-15', '2028-02-01'], 'APPLY_END_DT': [None, '2026-12-31', '2027-01-01', '2027-01-15', '2027-02-28', '2028-02-28', '2028-02-29', '2028-04-30'],
       'ISSUE_QTY': [0, 1], 'ISSUE_DELAY_DAY_CNT': [-1, 0, 1, 90, 91], 'SORT_SN': [0, 1], 'REGISTERED_BY_ADMIN_USER_ID': [1, 2], 'VERIFIED_BY_ADMIN_USER_ID': [None, 1, 2], 'VERIFIED_AT': [None, T1], 'VERIFIED_ROW_VER': [None, 0, 1, 2], 'FIRST_ISSUED_AT': [None, T2], 'STOP_REASON_CD': [None, 'OTHER'], 'STOPPED_AT': [None, T3], 'ROW_VER': [-1, 0, 1, 2]}
k0 = dict({c: None for c in PAK}, COUPON_PACK_TYPE_CD='GRADE_MONTHLY', DISCOUNT_POLICY_TYPE_CD='CART_COUPON', APPLY_START_DT='2027-01-01', ISSUE_QTY=1, ISSUE_DELAY_DAY_CNT=0, SORT_SN=1, REGISTERED_BY_ADMIN_USER_ID=1, ROW_VER=0)
k1 = dict(k0, COUPON_PACK_TYPE_CD='JOIN', APPLY_START_DT='2027-01-15', ISSUE_DELAY_DAY_CNT=1, VERIFIED_BY_ADMIN_USER_ID=2, VERIFIED_AT=T1, VERIFIED_ROW_VER=1, ROW_VER=1); KB = [k0, dict(k0, APPLY_START_DT='2028-02-01', APPLY_END_DT='2028-02-29'), k1, dict(k1, FIRST_ISSUED_AT=T2, ROW_VER=2), dict(k0, STOP_REASON_CD='OTHER', STOPPED_AT=T3)]

def rule_sanction(r):
    bad = []; g = lambda c, ok: ok or bad.append(c); s, auto = r['SANCTION_STATUS_CD'], r['SANCTION_SOURCE_CD'] == 'AUTO'; rq, ap = r['REQUESTED_BY_ADMIN_USER_ID'], r['APPROVED_BY_ADMIN_USER_ID']; rel = [r[c] for c in ('RELEASED_AT', 'RELEASED_BY_TYPE_CD', 'RELEASED_BY', 'RELEASE_REASON_CD')]
    g('기간', n(r['SANCTION_END_AT']) or r['SANCTION_END_AT'] > r['SANCTION_START_AT']); g('근거 짝', same(r['EVIDENCE_TARGET_TYPE_CD'], r['EVIDENCE_TARGET_ID'])); g('자동', auto == f(r['AUTO_RULE_KEY_VAL']) and (not auto or f(r['EVIDENCE_JSON']))); g('요청자', auto or f(rq))
    g('승인 짝', same(ap, r['APPROVED_AT'])); g('다른 사람', n(ap) or n(rq) or ap != rq); g('이의 짝', same(r['APPEAL_RESULT_CD'], r['APPEAL_DECIDED_AT']) and (not EXTRA or n(r['APPEAL_DECIDED_AT']) or f(r['APPEALED_AT']))); g('해제 짝', same(*rel) and (not EXTRA or (s == 'RELEASED') == f(rel[0])))
    g('승인 필수', s not in (('ACTIVE', 'RELEASED', 'ENDED') if EXTRA else ('ACTIVE',)) or not (r['RESTRICTION_TYPE_CD'] == 'ACCOUNT_SUSPENSION' or n(r['SANCTION_END_AT'])) or f(ap)); g('대기는 승인 전', not EXTRA or s != 'PENDING' or n(ap))
    return bad                                              # 회원에게 보이는 사유는 탈퇴하면 비우므로 여기서 필수로 보지 않는다
SAN = {'RESTRICTION_TYPE_CD': ['ORDER', 'PAYMENT', 'ACCOUNT_SUSPENSION'], 'SANCTION_SOURCE_CD': ['ADMIN', 'AUTO'], 'SANCTION_STATUS_CD': ['PENDING', 'ACTIVE', 'REJECTED', 'RELEASED', 'ENDED'], 'SANCTION_START_AT': [T1, T2], 'SANCTION_END_AT': [None, T1, T2, T3], 'CUSTOMER_NOTICE_CN': [None, '안내'],
       'EVIDENCE_TARGET_TYPE_CD': [None, 'ORDER'], 'EVIDENCE_TARGET_ID': [None, 1], 'EVIDENCE_JSON': [None, '{}'], 'AUTO_RULE_KEY_VAL': [None, 'PAYMENT_FAIL:1:1'], 'REQUESTED_BY_ADMIN_USER_ID': [None, 1, 2], 'APPROVED_BY_ADMIN_USER_ID': [None, 1, 2], 'APPROVED_AT': [None, T1], 'APPEALED_AT': [None, T2],
       'APPEAL_RESULT_CD': [None, 'UPHELD'], 'APPEAL_DECIDED_AT': [None, T3], 'RELEASED_AT': [None, T2], 'RELEASED_BY_TYPE_CD': [None, 'ADMIN'], 'RELEASED_BY': [None, '7'], 'RELEASE_REASON_CD': [None, 'MISJUDGMENT'], 'ROW_VER': [0]}
s0 = dict({c: None for c in SAN}, RESTRICTION_TYPE_CD='ORDER', SANCTION_SOURCE_CD='ADMIN', SANCTION_STATUS_CD='ACTIVE', SANCTION_START_AT=T1, SANCTION_END_AT=T3, CUSTOMER_NOTICE_CN='안내', REQUESTED_BY_ADMIN_USER_ID=1, ROW_VER=0)
s1 = dict(s0, RESTRICTION_TYPE_CD='ACCOUNT_SUSPENSION', SANCTION_END_AT=None, APPROVED_BY_ADMIN_USER_ID=2, APPROVED_AT=T1)
SB = [s0, s1, dict(s0, SANCTION_STATUS_CD='PENDING', SANCTION_END_AT=None), dict(s0, SANCTION_SOURCE_CD='AUTO', RESTRICTION_TYPE_CD='PAYMENT', REQUESTED_BY_ADMIN_USER_ID=None, AUTO_RULE_KEY_VAL='PAYMENT_FAIL:1:1', EVIDENCE_JSON='{}'),
      dict(s0, SANCTION_STATUS_CD='RELEASED', RELEASED_AT=T2, RELEASED_BY_TYPE_CD='ADMIN', RELEASED_BY='7', RELEASE_REASON_CD='MISJUDGMENT'), dict(s0, SANCTION_STATUS_CD='ENDED', APPEALED_AT=T2, APPEAL_RESULT_CD='UPHELD', APPEAL_DECIDED_AT=T3)]
C.TABLES = [('PRM_DISCOUNT_POLICY_RULE', rule_rule, RUL, RB), ('PRM_DISCOUNT_POLICY_TARGET', rule_target, TAR, TB), ('PRM_COUPON_PACK_ITEM', rule_pack, PAK, KB), ('MBR_SANCTION', rule_sanction, SAN, SB)]
if __name__ == '__main__': sys.exit(C.main())
