# 마케팅·전시 2차 확정 설계 12개 (PM-154~PM-186, 2026-12-24 확정, 2026-12-25 반영). data.py 끝에서 이 파일을 실행한다.
# 원문은 docs/db/2차재설계/확정설계_마케팅전시.md. data.py 앞쪽의 정의를 이름으로 가져와 순서와 바뀐 칸만 여기에 적는다.
# CHECK·인덱스 문장과 SQL을 한 자리에 적는다. `python3 tools/pdfgen/util/p2_sql.py prm`이 SQL을 ddl/next/sql_prm.py로 옮긴다.
# 이름 5개와 행 버전 타입은 답을 기다린다(결정 대기 39번). 답이 A면 아래 두 스위치만 True로 바꾸고 다시 만든다.
P2_NEW_NAMES = True    # 질문 2
P2_ROW_VER_BIGINT = True   # 쿠폰-1 A (2026-12-25)
P2_RENAME = {'PROMOTION_NO': 'DISCOUNT_POLICY_NO', 'AUTHOR_ADMIN_USER_ID': 'REGISTERED_BY_ADMIN_USER_ID', 'COUPON_PACK_NM': 'CUSTOMER_DISPLAY_NM',
             'REVOKE_REASON_CD': 'REVOCATION_REASON_CD', 'ISSUE_ADMIN_USER_ID': 'ISSUED_BY_ADMIN_USER_ID'}
_BY2 = {t['t']: t for t in T}
P2_SQL = {}    # {(테이블, 'ck'|'ix', 문장): [SQL 항목]}
P2_COUNT = {}  # 확정 문서의 컬럼 수 (공통 포함)
_F = ('p', 'ko', 'en', 'typ', 'null', 'dflt', 'cons', 'desc')

def _old(src, name, **kw):
    c = next(c for g in _BY2[src]['cols0'] for c in g[1] if c[0] == name)
    k = dict(zip(_F, c)); add = kw.pop('add', '')
    assert set(kw) <= set(k), kw
    k.update(kw)
    if add: k['desc'] = (str(k['desc']) + ' ' + add).strip()
    return tuple(k[x] for x in _F)

def _apply(tn, n, basis, cols, check, idx, gone=(), src=None, **kw):
    """cols의 문자열은 원래 칸 그대로, dict는 원래 칸을 고침({'n': 이름, ...}), tuple은 새 칸. src는 칸을 가져올 다른 테이블"""
    t = _BY2.get(tn); new = t is None
    if new: t = dict(t=tn, idx=[], check=[], pii=False, ldel=False, part='없음', basis='', cols=[]); T.append(t); _BY2[tn] = t
    t['cols0'] = t['cols']
    used = set(); out = []
    for g, cs in cols:
        r = []
        for c in cs:
            if isinstance(c, str): used.add(c); c = _old(src or tn, c)
            elif isinstance(c, dict): c = dict(c); nm0 = c.pop('n'); used.add(nm0); c = _old(src or tn, nm0, **c)
            r.append(c); used.add(c[0])
        out.append((g, r))
    if not new:
        names = {c[0] for g in t['cols0'] for c in g[1]}
        assert names - used == set(gone), (tn, names - used, gone)
    t['cols'] = out; t['basis'] = (t['basis'] + ', ' if t['basis'] else '') + basis
    t.update(kw)
    for k, rows in (('ck', check), ('ix', idx)):
        t['check' if k == 'ck' else 'idx'] = [s for s, _ in rows]
        for s, x in rows: assert (tn, k, s) not in P2_SQL, s; P2_SQL[tn, k, s] = x
    P2_COUNT[tn] = n
    got = sum(len(cs) for _, cs in out) + 6 + (3 if t['ldel'] else 0)
    assert got == n, (tn, got, n)

def _ck(tn, n, s, e): return (s, [('CK', f'CK_{tn}_{n}', e)])
def _ix(tn, n, cols, s='', uk=False): k = 'UK' if uk else 'IX'; return (f'{k} `{k}_{tn}_{n}` ({cols}){" " + s if s else ""}', [(k, f'{k}_{tn}_{n}', cols)])
def _cfk(tn, n, cols, p, pc, s=''): return (f'복합 FK ({cols}) → `{p}` ({pc}){" " + s if s else ""}', [('FK', f'FK_{tn}_{n}', cols, p, pc)])
def _app(s, *k): return (s, [(x, s) for x in (k or ('APP', 'BATCH'))])
def _d(c, v): return c[:5] + (v,) + c[6:]
def _tx(p, ko, en, n, desc='', null='Y', ck=''): return (p, ko, en, f'VARCHAR({n})', null, '', ck, desc)
def _rv(p='ROW_VER', ko='행 버전', en='Row Version', desc='', null='N', d='0', ck='CK (0 이상)'): return (p, ko, en, 'INT', null, d, ck, desc)
_CP = "('PRODUCT_COUPON', 'CART_COUPON', 'DELIVERY_FEE_COUPON')"
_TYPE_COPY = '정의 행의 유형 사본. 이 테이블 안에서 유형별 CHECK를 걸기 위해 둔다. 복합 FK가 정의와 다른 유형을 막는다.'
_VREF = '값 참조 (FK 없음)'

# ---------------------------------------------------------------- 1. 캠페인 28 (PM-170 A)
X = 'PRM_CAMPAIGN'
_apply(X, 28, 'PM-170 A', [
 ('식별·이름', ['CAMPAIGN_ID',
   _tx('CAMPAIGN_NO', '캠페인 번호', 'Campaign Number', 11, '`CMP` + 생성 연월 4자리(YYMM) + 순번 4자리. 채번은 정책 번호와 같다. 재사용 금지: 지우기 전에 `SYS_RETIRED_KEY`로 옮긴다. 예: `CMP26110001`.', 'N', 'CK (테이블 수준)'),
   'CAMPAIGN_NM', cd('CAMPAIGN_TYPE_CD', '캠페인 유형 코드', 'Campaign Type Code', desc='시즌 세일, 신상품 출시, 브랜드, 기념일, 고객관리, 재고 소진 (PM-170 A).')]),
 ('상태·기간', [_d(cd('CAMPAIGN_STATUS_CD', '캠페인 상태 코드', 'Campaign Status Code', desc='기획 중 → 확정 → 종료, 기획 중·확정 → 취소. 이력은 `SYS_STATUS_HIST`. 할인 정책은 기획 중·확정 캠페인에만 묶는다(앱 검사).'), "'PLANNING'"),
   ts('STATUS_CHANGED_AT', '상태 변경 일시', 'Status Changed At', '', null='N'), 'CAMPAIGN_START_AT', 'CAMPAIGN_END_AT']),
 ('예산·목표', [
   amt('DISCOUNT_BUDGET_AMT', '할인 예산 금액', 'Discount Budget Amount', '계획 비교용이라 저장이나 주문을 막지 않는다. 화면이 묶인 정책의 비용과 비교한다. NULL이면 예산 없음.', 'Y', '', 'CK (1 이상)'),
   amt('ADVERTISING_BUDGET_AMT', '광고비 예산 금액', 'Advertising Budget Amount', 'NULL이면 예산 없음.', 'Y', '', 'CK (1 이상)'),
   amt('TARGET_SALES_AMT', '목표 매출 금액', 'Target Sales Amount', '', 'Y', '', 'CK (1 이상)'),
   qty('TARGET_NEW_MEMBER_CNT', '목표 신규 가입 수', 'Target New Member Count', '', 'Y', '', 'CK (1 이상)'),
   {'n': 'CAMPAIGN_GOAL_DESC', 'desc': '숫자로 적을 수 없는 목표. 매출과 가입 수는 목표 칸에 적는다.'},
   _tx('TARGET_CUSTOMER_DESC', '대상 고객 설명', 'Target Customer Description', 334, '예: 최근 1년 아우터를 산 30대 여성.'),
   _tx('UTM_CAMPAIGN_VAL', 'UTM 캠페인 값', 'UTM Campaign Value', 200, '광고 주소의 `utm_campaign` 값. 가입 유입 경로와 주문의 같은 값으로 이 캠페인의 성과를 찾는다. 소문자·숫자·`_`·`.`·`-`만. 예: `26fw_outer`.', 'Y', 'CK (테이블 수준)')]),
 ('담당·결과', ['RESPONSIBLE_ADMIN_USER_ID',
   _tx('RESULT_SUMMARY_DESC', '결과 요약', 'Result Summary Description', 667, '끝난 뒤 적는 회고.'),
   _tx('CANCEL_REASON_DESC', '취소 사유', 'Cancel Reason Description', 334, '취소면 필수, 아니면 NULL (CK).', 'Y', 'CK (테이블 수준)'),
   _rv(desc='관리자 화면 수정 충돌 검사.')])],
 [_ck(X, 'CAMPAIGN_NO', "`CAMPAIGN_NO`는 `CMP` + 숫자 8자리", "REGEXP_LIKE(CAMPAIGN_NO, '^CMP[0-9]{8}$', 'c')"),
  _ck(X, 'PERIOD', '`CAMPAIGN_END_AT` > `CAMPAIGN_START_AT`', 'CAMPAIGN_END_AT > CAMPAIGN_START_AT'),
  _ck(X, 'UTM_CAMPAIGN_VAL', '`UTM_CAMPAIGN_VAL`은 소문자나 숫자로 시작하고 소문자·숫자·`_`·`.`·`-`만 (NULL이면 통과)', "REGEXP_LIKE(UTM_CAMPAIGN_VAL, '^[a-z0-9][a-z0-9_.-]*$', 'c')"),
  _ck(X, 'CANCEL_REASON', '취소 상태 ⇔ `CANCEL_REASON_DESC IS NOT NULL`', "(CAMPAIGN_STATUS_CD = 'CANCELED') = (CANCEL_REASON_DESC IS NOT NULL)")],
 [_ix(X, 'CAMPAIGN_NO', 'CAMPAIGN_NO', uk=True), _ix(X, 'UTM_CAMPAIGN_VAL', 'UTM_CAMPAIGN_VAL', '(NULL은 여러 행)', True),
  _ix(X, 'CAMPAIGN_START_AT', 'CAMPAIGN_START_AT', '(기간 조회)'), _ix(X, 'RESPONSIBLE_ADMIN_USER_ID', 'RESPONSIBLE_ADMIN_USER_ID', '(FK)')],
 gone=('CAMPAIGN_BUDGET_AMT', 'USE_YN'))

# ---------------------------------------------------------------- 2. 할인 정책 (정의) 35
X = P = 'PRM_DISCOUNT_POLICY'; R = 'PRM_DISCOUNT_POLICY_RULE'
_RULE_OLD = ['NEW_MEMBER_JOIN_DAY_CNT', 'FIRST_PURCHASE_ONLY_YN', 'EMPLOYEE_EXCLUDED_YN', 'REJOIN_RESTRICTION_APPLIED_YN', 'USAGE_PERIOD_METHOD_CD', 'USAGE_END_AT', 'USAGE_DAY_CNT', 'DEFAULT_ISSUE_METHOD_CD',
             'PUBLIC_COUPON_CD', 'MAX_ISSUE_QTY', 'ISSUED_QTY', 'PER_MEMBER_ISSUE_LIMIT_QTY', 'PER_MEMBER_LIMIT_PERIOD_CD', 'ACCRUAL_TRIGGER_CD', 'POINT_VALID_MONTH_CNT', 'CONDITION_PAYMENT_METHOD_CD', 'CONDITION_CARD_COMPANY_CD',
             'CONDITION_EASY_PAY_PROVIDER_CD', 'FREEBIE_ITEM_ID', 'SUBSTITUTE_FREEBIE_ITEM_ID', 'FREEBIE_QTY', 'BUDGET_AMT', 'BUDGET_USED_AMT']
_apply(X, 35, 'PM-159 A~PM-161 A, PM-164 A, PM-168 A, PM-169 A', [
 ('식별', ['DISCOUNT_POLICY_ID', {'n': 'PROMOTION_NO', 'cons': 'CK (테이블 수준)'}, {'n': 'DISCOUNT_POLICY_TYPE_CD', 'add': '적용 규칙·회원 쿠폰·쿠폰팩 구성이 이 값의 사본을 복합 FK로 가리킨다 (PM-159 A).'}, 'CAMPAIGN_ID', 'EXHIBITION_ID']),
 ('이름·표시', ['MANAGEMENT_NM', 'CUSTOMER_DISPLAY_NM', 'NOTICE_DESC']),
 ('혜택', ['BENEFIT_METHOD_CD', 'DISCOUNT_AMT', 'DISCOUNT_RT', 'MAX_DISCOUNT_AMT', 'MIN_PURCHASE_AMT']),
 ('기간', ['POLICY_START_AT', 'POLICY_END_AT']),
 ('중복', ['GRADE_DISCOUNT_STACKABLE_YN', 'EMPLOYEE_DISCOUNT_STACKABLE_YN']),
 ('결재', [{'n': 'APPROVAL_REQUIRED_YN', 'desc': '할인율 한도나 최대 할인 비용 한도를 넘거나 비용을 계산할 수 없으면 Y (PM-171 A, PM-174 A, 앱 판단).'},
         {'n': 'APPROVAL_STATUS_CD', 'desc': '대기, 승인, 반려, 요청 회수 (PM-168 A). 결재 필요면 필수, 아니면 NULL (CK). 결재 이력 마지막 회차의 상태와 같다(매일 검증). 결재한 사람과 일시는 결재 이력에 있다.'},
         {'n': 'AUTHOR_ADMIN_USER_ID', 'desc': '정책의 업무상 등록 책임자. 실제로 행을 만든 사람 `CREATED_BY`와 뜻이 다르다. ' + _ADM}]),
 ('운영', [{'n': 'USE_YN', 'desc': '관리자가 멈추는 칸 (PM-164 A). 예산 소진은 적용 규칙의 `BUDGET_EXHAUSTED_AT`으로 따로 본다. N이면 새 발급과 새 적용만 막는다.'},
         {'n': 'STOP_REASON_CD', 'desc': '정상 조기 종료, 입력 오류, 기타 (PM-164 A). `USE_YN = N`이면 필수, Y면 NULL (CK).'}, 'STOP_DETAIL_DESC', 'STOPPED_AT', 'ISSUED_COUPON_REVOKED_YN',
         {'n': 'ROW_VER', 'desc': '정의, 적용 규칙의 관리자 칸, 대상을 고칠 때와 결재 요청·결정 때 1 올린다. 예산·발급 누계 처리는 올리지 않는다 (PM-168 A).'}])],
 [_ck(X, 'PROMOTION_NO', '`PROMOTION_NO`는 `PRM` + 숫자 8자리', "REGEXP_LIKE(PROMOTION_NO, '^PRM[0-9]{8}$', 'c')"),
  _ck(X, 'PERIOD', '`POLICY_END_AT` > `POLICY_START_AT` (PM-5 A)', 'POLICY_END_AT > POLICY_START_AT'),
  _ck(X, 'BENEFIT_METHOD', '사은품 행사면 `BENEFIT_METHOD_CD IS NULL`, 아니면 NOT NULL. 무료배송은 배송비 쿠폰만 (PM-3 A)',
      "(DISCOUNT_POLICY_TYPE_CD = 'FREEBIE' AND BENEFIT_METHOD_CD IS NULL) OR (DISCOUNT_POLICY_TYPE_CD <> 'FREEBIE' AND BENEFIT_METHOD_CD IS NOT NULL AND (BENEFIT_METHOD_CD <> 'FREE_SHIPPING' OR DISCOUNT_POLICY_TYPE_CD = 'DELIVERY_FEE_COUPON'))"),
  _ck(X, 'BENEFIT_VALUE', '정액이면 할인 금액 1 이상만, 정률이면 할인율 0.1~100과 선택으로 최대 할인 금액(1 이상, NULL은 상한 없음), 무료배송이거나 방식이 NULL이면 셋 다 NULL (PM-3 A)',
      "(BENEFIT_METHOD_CD IS NOT NULL AND BENEFIT_METHOD_CD = 'FIXED_AMOUNT' AND DISCOUNT_AMT IS NOT NULL AND DISCOUNT_AMT >= 1 AND DISCOUNT_RT IS NULL AND MAX_DISCOUNT_AMT IS NULL)"
      " OR (BENEFIT_METHOD_CD IS NOT NULL AND BENEFIT_METHOD_CD = 'RATE' AND DISCOUNT_RT IS NOT NULL AND DISCOUNT_RT BETWEEN 0.1 AND 100 AND DISCOUNT_AMT IS NULL "
      "AND (MAX_DISCOUNT_AMT IS NULL OR MAX_DISCOUNT_AMT >= 1))"
      " OR ((BENEFIT_METHOD_CD IS NULL OR BENEFIT_METHOD_CD = 'FREE_SHIPPING') AND DISCOUNT_AMT IS NULL AND DISCOUNT_RT IS NULL AND MAX_DISCOUNT_AMT IS NULL)"),
  _ck(X, 'NOTICE_DESC', '사은품 행사면 `NOTICE_DESC` 필수 (PM-43 A)', "DISCOUNT_POLICY_TYPE_CD <> 'FREEBIE' OR NOTICE_DESC IS NOT NULL"),
  _ck(X, 'APPROVAL', '결재 필요 ⇔ `APPROVAL_STATUS_CD IS NOT NULL` (PM-38 A)', "(APPROVAL_REQUIRED_YN = 'Y') = (APPROVAL_STATUS_CD IS NOT NULL)"),
  _ck(X, 'STOP', '`USE_YN = N` ⇔ 중지 사유와 중지 일시 NOT NULL (PM-39 A)', "(USE_YN = 'N') = (STOP_REASON_CD IS NOT NULL) AND (USE_YN = 'N') = (STOPPED_AT IS NOT NULL)"),
  _ck(X, 'COUPON_REVOKED', '발급분 회수는 쿠폰 3종이고 중지된 정책만 (PM-39 A)', f"ISSUED_COUPON_REVOKED_YN = 'N' OR (USE_YN = 'N' AND DISCOUNT_POLICY_TYPE_CD IN {_CP})")],
 [_ix(X, 'PROMOTION_NO', 'PROMOTION_NO', '(PM-6 A)', True), _ix(X, 'POLICY_TYPE', 'DISCOUNT_POLICY_ID, DISCOUNT_POLICY_TYPE_CD', '(유형 사본 복합 FK의 대상, PM-159 A)', True),
  _ix(X, 'TYPE_PERIOD', 'DISCOUNT_POLICY_TYPE_CD, USE_YN, POLICY_START_AT, POLICY_END_AT', '(적용 중 정책 찾기)'), _ix(X, 'CAMPAIGN_ID', 'CAMPAIGN_ID', '(FK)'), _ix(X, 'EXHIBITION_ID', 'EXHIBITION_ID', '(FK, 제약은 3차)'),
  _ix(X, 'AUTHOR_ADMIN_USER_ID', 'AUTHOR_ADMIN_USER_ID', '(FK)'),
  _app('적용 규칙 행이 없는 정책은 없다. 정의와 적용 규칙은 한 트랜잭션에서 INSERT하고 매일 검증한다 (PM-159 A)'),
  _app('결재 상태는 결재 이력 마지막 회차와 같고, 결재가 필요한데 승인되지 않은 정책은 시작하지 않는다 (PM-168 A)')],
 gone=_RULE_OLD + ['BUDGET_AGGREGATED_AT', 'BUDGET_EXCEEDED_AT', 'APPROVAL_ADMIN_USER_ID', 'APPROVAL_PROCESSED_AT'],
 desc='쿠폰·즉시 할인·함께 구매 할인·결제 수단 행사·사은품 행사·이벤트 적립의 정의 (PM-1 A, PM-2 A). 이름, 혜택, 기간, 결재, 중지처럼 관리자가 고치는 값만 두고, 조건·발급·예산 누계는 1:1인 적용 규칙 `PRM_DISCOUNT_POLICY_RULE`에 둔다 (PM-159 A). '
      '주문 상품 상세, 주문 부가 정보, 회원 등급의 생일 쿠폰이 이 행을 가리킨다. 예: `PRM26120001` "니트 10% 쿠폰"(상품 쿠폰, 정률 10%, 최대 5,000원).')

# ---------------------------------------------------------------- 3. 적용 규칙 38 (신설, 1:1)
X = R
_apply(X, 38, 'PM-154 A, PM-159 A~PM-164 A', [
 ('식별', [('DISCOUNT_POLICY_ID', '할인 정책 식별 번호', 'Discount Policy Identifier', ID, 'N', '', 'PK, 복합 FK', '정의와 1:1인 공유 PK. 모든 정책에 1행이고 정의와 한 트랜잭션에서 넣는다.'),
         cd('DISCOUNT_POLICY_TYPE_CD', '할인 정책 유형 코드 (사본)', 'Discount Policy Type Code Copy', desc=_TYPE_COPY)]),
 ('회원 조건', _RULE_OLD[:4]), ('사용 기간', _RULE_OLD[4:7]),
 ('발급', ['DEFAULT_ISSUE_METHOD_CD', {'n': 'PUBLIC_COUPON_CD', 'cons': 'CK (테이블 수준)'}, 'MAX_ISSUE_QTY', 'ISSUED_QTY', 'PER_MEMBER_ISSUE_LIMIT_QTY', 'PER_MEMBER_LIMIT_PERIOD_CD']),
 ('이벤트 적립', _RULE_OLD[13:15]), ('결제 수단 조건', _RULE_OLD[15:18]), ('사은품', _RULE_OLD[18:21]),
 ('예산', [{'n': 'BUDGET_AMT', 'desc': '할인·적립·사은품 비용 예산(원). NULL이면 예산 없음. 시작한 뒤에는 없음과 있음을 서로 바꾸지 않는다(앱 검사, PM-163).'},
   amt('BUDGET_RESERVED_AMT', '예산 예약 누계', 'Budget Reserved Amount', '결제 대기 주문이 잡은 금액. 예산 원장 INSERT와 같은 트랜잭션에서 조건부 UPDATE로 고친다 (PM-163).'),
   {'n': 'BUDGET_USED_AMT', 'ko': '예산 사용 누계', 'desc': '결제가 끝난 금액 누계. 예산 원장 INSERT와 같은 트랜잭션에서 고친다. 예약 + 사용 ≤ 예산 (CK, PM-163).'},
   amt('BUDGET_EXHAUSTION_BASE_AMT', '예산 소진 판정 기준 금액', 'Budget Exhaustion Base Amount', '남은 예산이 이 금액보다 작으면 소진으로 본다. 사은품은 가액 × 수량, 정액 적립은 그 금액, 그 밖은 1원.', 'Y', '', ''),
   ts('BUDGET_EXHAUSTED_AT', '예산 소진 일시', 'Budget Exhausted At', '누계 UPDATE 안에서 계산한다. NULL이면 쓸 수 있다 (PM-164 A).'),
   ts('BUDGET_STATUS_CHANGED_AT', '예산 상태 변경 일시', 'Budget Status Changed At', '가격 배치가 할인 캐시를 다시 만들 정책을 찾는 데 쓴다.'),
   amt('BUDGET_ARCHIVED_USED_AMT', '이월 사용 금액', 'Budget Archived Used Amount', '지운 예산 원장의 사용 금액 합계. 대사는 이 값 + 남은 원장 합계 = 사용 누계.'),
   ref('BUDGET_ARCHIVED_LEDGER_ID', '이월 기준 원장 식별 번호', 'Budget Archived Ledger Identifier', desc='어디까지 지우고 이월했는지.'),
   ts('BUDGET_ARCHIVED_AT', '이월 일시', 'Budget Archived At', '')])],
 [_ck(X, 'COUPON', '쿠폰 3종이면 사용 기간 방식과 기본 발급 방식 필수, 아니면 쿠폰 칸이 모두 NULL이고 `ISSUED_QTY = 0` (PM-5 A, PM-9 A)',
      f"(DISCOUNT_POLICY_TYPE_CD IN {_CP} AND USAGE_PERIOD_METHOD_CD IS NOT NULL AND DEFAULT_ISSUE_METHOD_CD IS NOT NULL) OR (DISCOUNT_POLICY_TYPE_CD NOT IN {_CP} AND USAGE_PERIOD_METHOD_CD IS NULL AND USAGE_END_AT IS NULL AND USAGE_DAY_CNT IS NULL"
      " AND DEFAULT_ISSUE_METHOD_CD IS NULL AND PUBLIC_COUPON_CD IS NULL AND MAX_ISSUE_QTY IS NULL AND PER_MEMBER_ISSUE_LIMIT_QTY IS NULL AND PER_MEMBER_LIMIT_PERIOD_CD IS NULL AND ISSUED_QTY = 0)"),
  _ck(X, 'USAGE_PERIOD', '고정 종료면 종료 일시만, 발급 후 n일이면 일수 1 이상만, 방식이 NULL이면 둘 다 NULL (PM-5 A)',
      "(USAGE_PERIOD_METHOD_CD IS NULL AND USAGE_END_AT IS NULL AND USAGE_DAY_CNT IS NULL) OR (USAGE_PERIOD_METHOD_CD IS NOT NULL AND USAGE_PERIOD_METHOD_CD = 'FIXED_END' AND USAGE_END_AT IS NOT NULL AND USAGE_DAY_CNT IS NULL)"
      " OR (USAGE_PERIOD_METHOD_CD IS NOT NULL AND USAGE_PERIOD_METHOD_CD = 'DAYS_AFTER_ISSUE' AND USAGE_DAY_CNT IS NOT NULL AND USAGE_DAY_CNT >= 1 AND USAGE_END_AT IS NULL)"),
  _ck(X, 'PUBLIC_COUPON', '코드 입력 방식 ⇔ `PUBLIC_COUPON_CD IS NOT NULL`. 코드는 대문자·숫자 4~30자 (PM-10 B)',
      "(DEFAULT_ISSUE_METHOD_CD IS NOT NULL AND DEFAULT_ISSUE_METHOD_CD = 'CODE_ENTRY') = (PUBLIC_COUPON_CD IS NOT NULL) AND (PUBLIC_COUPON_CD IS NULL OR REGEXP_LIKE(PUBLIC_COUPON_CD, '^[A-Z0-9]{4,30}$', 'c'))"),
  _ck(X, 'ISSUE_LIMIT', '`ISSUED_QTY` ≤ `MAX_ISSUE_QTY` (한도가 NULL이면 통과, PM-34 A)', 'MAX_ISSUE_QTY IS NULL OR ISSUED_QTY <= MAX_ISSUE_QTY'),
  _ck(X, 'MEMBER_LIMIT', '1인 발급 한도와 기간 단위는 함께 NULL이거나 함께 NOT NULL (PM-35 A)', '(PER_MEMBER_ISSUE_LIMIT_QTY IS NULL) = (PER_MEMBER_LIMIT_PERIOD_CD IS NULL)'),
  _ck(X, 'ACCRUAL', '이벤트 적립이면 적립 계기와 유효 개월 1 이상 필수, 아니면 둘 다 NULL (PM-26 A)',
      "(DISCOUNT_POLICY_TYPE_CD = 'POINT_ACCRUAL' AND ACCRUAL_TRIGGER_CD IS NOT NULL AND POINT_VALID_MONTH_CNT IS NOT NULL AND POINT_VALID_MONTH_CNT >= 1) OR (DISCOUNT_POLICY_TYPE_CD <> 'POINT_ACCRUAL' AND ACCRUAL_TRIGGER_CD IS NULL AND POINT_VALID_MONTH_CNT IS NULL)"),
  _ck(X, 'REVIEW_EMPLOYEE', '리뷰 적립 계기면 임직원 제외 Y (PM-150 A)', "ACCRUAL_TRIGGER_CD IS NULL OR ACCRUAL_TRIGGER_CD NOT IN ('REVIEW_WRITTEN', 'PHOTO_REVIEW_WRITTEN') OR EMPLOYEE_EXCLUDED_YN = 'Y'"),
  _ck(X, 'PAYMENT_METHOD', '결제 수단 행사면 조건 결제 수단 필수이고 가상계좌·계좌이체 거부, 아니면 조건 3개 NULL (PM-27 A)',
      "(DISCOUNT_POLICY_TYPE_CD = 'PAYMENT_METHOD_DISCOUNT' AND CONDITION_PAYMENT_METHOD_CD IS NOT NULL AND CONDITION_PAYMENT_METHOD_CD NOT IN ('VIRTUAL_ACCOUNT', 'ACCOUNT_TRANSFER'))"
      " OR (DISCOUNT_POLICY_TYPE_CD <> 'PAYMENT_METHOD_DISCOUNT' AND CONDITION_PAYMENT_METHOD_CD IS NULL AND CONDITION_CARD_COMPANY_CD IS NULL AND CONDITION_EASY_PAY_PROVIDER_CD IS NULL)"),
  _ck(X, 'PAYMENT_DETAIL', '카드사 조건은 카드·원클릭일 때만, 간편결제사 조건은 간편결제일 때만 (PM-27 A)',
      "(CONDITION_CARD_COMPANY_CD IS NULL OR (CONDITION_PAYMENT_METHOD_CD IS NOT NULL AND CONDITION_PAYMENT_METHOD_CD IN ('CARD', 'ONE_CLICK'))) AND (CONDITION_EASY_PAY_PROVIDER_CD IS NULL OR (CONDITION_PAYMENT_METHOD_CD IS NOT NULL AND CONDITION_PAYMENT_METHOD_CD = 'EASY_PAY'))"),
  _ck(X, 'FREEBIE', '사은품 행사면 사은품과 증정 수량 1 이상 필수, 아니면 사은품 3개 NULL. 대체 사은품은 사은품과 다름 (PM-29 A)',
      "((DISCOUNT_POLICY_TYPE_CD = 'FREEBIE' AND FREEBIE_ITEM_ID IS NOT NULL AND FREEBIE_QTY IS NOT NULL AND FREEBIE_QTY >= 1) OR (DISCOUNT_POLICY_TYPE_CD <> 'FREEBIE' AND FREEBIE_ITEM_ID IS NULL AND SUBSTITUTE_FREEBIE_ITEM_ID IS NULL AND FREEBIE_QTY IS NULL))"
      " AND (SUBSTITUTE_FREEBIE_ITEM_ID IS NULL OR SUBSTITUTE_FREEBIE_ITEM_ID <> FREEBIE_ITEM_ID)"),
  _ck(X, 'BUDGET_LIMIT', '예약 누계 + 사용 누계 ≤ 예산 (예산이 NULL이면 통과, PM-163)', 'BUDGET_AMT IS NULL OR BUDGET_RESERVED_AMT + BUDGET_USED_AMT <= BUDGET_AMT'),
  _ck(X, 'BUDGET_NONE', '예산이 없으면 누계는 0이고 소진·이월 칸은 비어 있음',
      'BUDGET_AMT IS NOT NULL OR (BUDGET_RESERVED_AMT = 0 AND BUDGET_USED_AMT = 0 AND BUDGET_EXHAUSTION_BASE_AMT IS NULL AND BUDGET_EXHAUSTED_AT IS NULL AND BUDGET_STATUS_CHANGED_AT IS NULL AND BUDGET_ARCHIVED_USED_AMT = 0 AND BUDGET_ARCHIVED_LEDGER_ID IS NULL AND BUDGET_ARCHIVED_AT IS NULL)'),
  _ck(X, 'BUDGET_ARCHIVED', '이월 사용 금액 ≤ 사용 누계', 'BUDGET_ARCHIVED_USED_AMT <= BUDGET_USED_AMT')],
 [_cfk(X, 'DISCOUNT_POLICY_TYPE', 'DISCOUNT_POLICY_ID, DISCOUNT_POLICY_TYPE_CD', P, 'DISCOUNT_POLICY_ID, DISCOUNT_POLICY_TYPE_CD', '(유형 사본이 정의와 같음)'),
  _ix(X, 'POLICY_TYPE', 'DISCOUNT_POLICY_ID, DISCOUNT_POLICY_TYPE_CD', '(복합 FK)'), _ix(X, 'PUBLIC_COUPON_CD', 'PUBLIC_COUPON_CD', '(NULL은 여러 행, PM-10 B)', True),
  _ix(X, 'FREEBIE_ITEM_ID', 'FREEBIE_ITEM_ID', '(FK, 제약은 사은품 품목이 생길 때)'), _ix(X, 'SUBSTITUTE_FREEBIE_ITEM_ID', 'SUBSTITUTE_FREEBIE_ITEM_ID', '(FK, 제약은 사은품 품목이 생길 때)'),
  _app('예산 누계 = 이월 사용 금액 + 남은 예산 원장 합계', 'BATCH')],
 src=P, ko='할인 정책 적용 규칙', en='Discount Policy Rule', pk='공유 PK `DISCOUNT_POLICY_ID` (정의와 1:1)', delete='정의를 지울 때 먼저 지운다', keep='정의와 같이',
 desc='할인 정책의 적용 조건과 발급·예산 누계 (PM-159 A). 정의와 1:1이고 모든 정책에 1행이다. 주문이 자주 고치는 누계를 관리자가 고치는 정의와 떼어, 주문이 이 행만 잠그게 한다. 누계 UPDATE는 `UPDATED_*`를 고치지 않는다(주문 OC-85 A와 같은 예외). '
      '예: 예산 1,000만 원인 정책에 결제 대기 50만 원, 결제 완료 720만 원이면 남은 예산 230만 원.')

# ---------------------------------------------------------------- 4. 예산 원장 27 (신설)
X = L = 'PRM_DISCOUNT_POLICY_BUDGET_LEDGER'
_apply(X, 27, 'PM-163, PM-164 A~PM-166 A', [
 ('식별', [('DISCOUNT_POLICY_BUDGET_LEDGER_ID', '예산 원장 고유 식별 번호', 'Discount Policy Budget Ledger Unique Identifier', ID, 'N', '', 'PK', ''),
         fk('DISCOUNT_POLICY_ID', '할인 정책 식별 번호', 'Discount Policy Identifier', R, desc='정의가 아니라 적용 규칙 행을 가리킨다. 정의를 가리키면 관리자 저장과 교착할 수 있다.'),
         cd('BUDGET_EVENT_TYPE_CD', '예산 사건 유형 코드', 'Budget Event Type Code', desc='예약, 거절, 확정, 해제, 환원, 적립, 적립 취소, 정정.'),
         _tx('BUDGET_EVENT_KEY_VAL', '예산 사건 키', 'Budget Event Key Value', 100, '정책 안에서 같은 사건을 한 번만 받는다. 확정과 해제는 같은 키 `SETTLE:{주문 ID}`를 써서 둘 다 일어날 수 없다. 예: `RESERVE:1001`, `RESTORE:5001:2`.', 'N', 'CK (테이블 수준)'),
         cd('BUDGET_EVENT_REASON_CD', '예산 사건 사유 코드', 'Budget Event Reason Code', 'Y', '결제 기한 경과, 결제 최종 실패, 결제 전 취소, 예산 부족, 취소, 반품, 관리자 정정.')]),
 ('금액', [amt('REQUESTED_AMT', '요청 금액', 'Requested Amount', '', df=''),
         amt('RESERVED_DELTA_AMT', '예약 누계 증감', 'Reserved Delta Amount', '부호는 사건 유형이 정한다 (CK).', df='', ck='CK (테이블 수준)'), amt('USED_DELTA_AMT', '사용 누계 증감', 'Used Delta Amount', '부호는 사건 유형이 정한다 (CK).', df='', ck='CK (테이블 수준)'),
         amt('RESERVED_AFTER_AMT', '반영 뒤 예약 누계', 'Reserved After Amount', '', df=''), amt('USED_AFTER_AMT', '반영 뒤 사용 누계', 'Used After Amount', '', df=''), amt('BUDGET_AMT', '사건 당시 예산 금액', 'Budget Amount at Event', '', df='', ck='CK (1 이상)')]),
 ('원천', [('SOURCE_BUDGET_LEDGER_ID', '원래 예산 원장 식별 번호', 'Source Budget Ledger Identifier', ID, 'Y', '', '복합 FK 2개', '확정·해제는 예약 행, 환원은 확정 행, 적립 취소는 적립 행. 같은 정책·같은 주문의 행만 가리킨다. 주문 ID가 NULL인 적립 취소는 원래 행이 있는지만 FK가 보고, 정책이 같은지와 원래 행이 적립인지는 앱 검사와 매일 검증이 본다.'),
         ref('ORDER_ID', '주문 식별 번호', 'Order Identifier'), ref('ORDER_ITEM_ID', '주문 상품 식별 번호', 'Order Item Identifier'), ref('PAYMENT_ID', '결제 식별 번호', 'Payment Identifier'), ref('MEMBER_COUPON_ID', '회원 쿠폰 식별 번호', 'Member Coupon Identifier'),
         ref('POINT_LEDGER_ID', '적립금 원장 식별 번호', 'Point Ledger Identifier'), ref('BATCH_RUN_ID', '배치 실행 식별 번호', 'Batch Run Identifier'), fk('PROCESSED_BY_ADMIN_USER_ID', '처리 관리자 식별 번호', 'Processed By Administrator Identifier', 'SYS_ADMIN_USER', 'Y', desc='정정이면 필수 (CK).')]),
 ('사건', [ts('OCCURRED_AT', '사건 발생 일시', 'Occurred At', '', null='N'), _tx('EVENT_DETAIL_DESC', '사건 상세', 'Event Detail Description', 334, '정정이면 필수 (CK).')])],
 [_ck(X, 'EVENT_KEY', '사건 키의 앞부분이 유형과 맞음. 확정과 해제는 둘 다 `SETTLE:`, 환원은 `RESTORE:`나 `RESTORE_FREEBIE:`',
      "BUDGET_EVENT_KEY_VAL REGEXP (CASE BUDGET_EVENT_TYPE_CD WHEN 'RESERVED' THEN '^RESERVE:' WHEN 'REJECTED' THEN '^REJECT:' WHEN 'SETTLED' THEN '^SETTLE:' WHEN 'RELEASED' THEN '^SETTLE:' WHEN 'RESTORED' THEN '^RESTORE(_FREEBIE)?:' WHEN 'ACCRUED' THEN '^ACCRUE:' WHEN 'ACCRUAL_REVERSED' THEN '^ACCRUE_REVERSE:' ELSE '^ADJUST:' END)"),
  _ck(X, 'DELTA_SIGN', '증감의 부호: 예약은 예약 +, 거절은 둘 다 0, 확정은 예약 −·사용 +, 해제는 예약 −, 환원은 사용 −, 적립은 사용 +, 적립 취소는 사용 −, 정정은 자유. 0원은 어느 쪽이든 받음',
      "(CASE BUDGET_EVENT_TYPE_CD WHEN 'RESERVED' THEN RESERVED_DELTA_AMT >= 0 AND USED_DELTA_AMT = 0 WHEN 'REJECTED' THEN RESERVED_DELTA_AMT = 0 AND USED_DELTA_AMT = 0 WHEN 'SETTLED' THEN RESERVED_DELTA_AMT <= 0 AND USED_DELTA_AMT >= 0"
      " WHEN 'RELEASED' THEN RESERVED_DELTA_AMT <= 0 AND USED_DELTA_AMT = 0 WHEN 'RESTORED' THEN RESERVED_DELTA_AMT = 0 AND USED_DELTA_AMT <= 0 WHEN 'ACCRUED' THEN RESERVED_DELTA_AMT = 0 AND USED_DELTA_AMT >= 0 WHEN 'ACCRUAL_REVERSED' THEN RESERVED_DELTA_AMT = 0 AND USED_DELTA_AMT <= 0 ELSE TRUE END) IS TRUE"),
  _ck(X, 'ORDER', '예약·거절·확정·해제·환원이면 주문 ID 필수', "BUDGET_EVENT_TYPE_CD NOT IN ('RESERVED', 'REJECTED', 'SETTLED', 'RELEASED', 'RESTORED') OR ORDER_ID IS NOT NULL"),
  _ck(X, 'ORDER_ITEM', '환원이면 주문 상품 ID 필수. 사은품 환원(`RESTORE_FREEBIE:`)은 주문 단위라 예외', "BUDGET_EVENT_TYPE_CD <> 'RESTORED' OR ORDER_ITEM_ID IS NOT NULL OR BUDGET_EVENT_KEY_VAL REGEXP '^RESTORE_FREEBIE:'"),
  _ck(X, 'PAYMENT', '확정이면 결제 ID 필수', "BUDGET_EVENT_TYPE_CD <> 'SETTLED' OR PAYMENT_ID IS NOT NULL"),
  _ck(X, 'POINT_LEDGER', '적립·적립 취소면 적립금 원장 ID 필수', "BUDGET_EVENT_TYPE_CD NOT IN ('ACCRUED', 'ACCRUAL_REVERSED') OR POINT_LEDGER_ID IS NOT NULL"),
  _ck(X, 'EVENT_REASON', '사건과 까닭의 짝: 거절은 예산 부족, 해제는 결제 기한 경과·최종 실패·결제 전 취소, 환원은 취소·반품, 정정은 관리자 정정. 예약·확정·적립·적립 취소는 비움 (PM-188 A)',
      "(CASE WHEN BUDGET_EVENT_TYPE_CD = 'REJECTED' THEN BUDGET_EVENT_REASON_CD = 'BUDGET_SHORTAGE' WHEN BUDGET_EVENT_TYPE_CD = 'RELEASED' THEN BUDGET_EVENT_REASON_CD IN ('PAYMENT_EXPIRED', 'PAYMENT_FAILED', 'CANCELED_BEFORE_PAYMENT')"
      " WHEN BUDGET_EVENT_TYPE_CD = 'RESTORED' THEN BUDGET_EVENT_REASON_CD IN ('ORDER_CANCELED', 'ORDER_RETURNED') WHEN BUDGET_EVENT_TYPE_CD = 'ADJUSTED' THEN BUDGET_EVENT_REASON_CD = 'ADMIN_ADJUSTMENT' ELSE BUDGET_EVENT_REASON_CD IS NULL END) IS TRUE"),
  _ck(X, 'ADJUSTMENT', '정정이면 처리 관리자와 사건 상세 필수', "BUDGET_EVENT_TYPE_CD <> 'ADJUSTED' OR (PROCESSED_BY_ADMIN_USER_ID IS NOT NULL AND EVENT_DETAIL_DESC IS NOT NULL)")],
 [_ix(X, 'EVENT_KEY', 'DISCOUNT_POLICY_ID, BUDGET_EVENT_KEY_VAL', '(같은 사건을 한 번만)', True), _ix(X, 'SOURCE_TARGET', 'DISCOUNT_POLICY_BUDGET_LEDGER_ID, DISCOUNT_POLICY_ID, ORDER_ID', '(원래 원장 복합 FK의 대상)', True),
  _cfk(X, 'SOURCE_LEDGER', 'SOURCE_BUDGET_LEDGER_ID, DISCOUNT_POLICY_ID, ORDER_ID', L, 'DISCOUNT_POLICY_BUDGET_LEDGER_ID, DISCOUNT_POLICY_ID, ORDER_ID', '(자기 참조)'), _ix(X, 'SOURCE_LEDGER', 'SOURCE_BUDGET_LEDGER_ID, DISCOUNT_POLICY_ID, ORDER_ID', '(복합 FK)'),
  _cfk(X, 'SOURCE_ROW', 'SOURCE_BUDGET_LEDGER_ID', L, 'DISCOUNT_POLICY_BUDGET_LEDGER_ID', '(자기 참조, 주문이 NULL인 적립 취소도 원래 행이 있는지 봄)'),
  _ix(X, 'ORDER_ID', 'ORDER_ID', '(주문 처리와 10년 삭제 때 찾기, 값 참조)'), _ix(X, 'POINT_LEDGER_ID', 'POINT_LEDGER_ID', '(적립금 원장 삭제 때 찾기, 값 참조)'), _ix(X, 'PROCESSED_BY', 'PROCESSED_BY_ADMIN_USER_ID', '(FK)'),
  _app('환원 합계는 확정 금액을 넘지 않는다. 같은 키의 내용이 다르면 409 `BUDGET_EVENT_CONFLICT`')],
 ko='할인 정책 예산 원장', en='Discount Policy Budget Ledger', pk='대리 PK `DISCOUNT_POLICY_BUDGET_LEDGER_ID` `AUTO_INCREMENT`',
 delete='주문 10년 삭제, 적립금 원장 삭제 때 함께 지운다. 그 전에 같은 트랜잭션에서 적용 규칙의 이월 3칸을 고친다', keep='원천 주문·적립금 원장과 같이',
 desc='예산이 있는 정책의 예산 증감 1건 = 1행 (PM-163). 원장 INSERT와 적용 규칙의 누계 UPDATE는 한 트랜잭션이다. 고치거나 지우지 않고 반대 행으로 정정한다. 예: 주문 1001이 할인 5,000원 예약 → 결제 완료로 확정 → 1개 반품으로 2,500원 환원, 3행.')

# ---------------------------------------------------------------- 5. 일별 실적 30 (신설)
X = 'PRM_DISCOUNT_POLICY_DAILY_STAT'
_STAT = [('ISSUED_COUPON_CNT', '발급 장수', 'Issued Coupon Count'), ('USED_COUPON_CNT', '사용 장수', 'Used Coupon Count'), ('RESTORED_COUPON_CNT', '복원 장수', 'Restored Coupon Count'), ('EXPIRED_COUPON_CNT', '만료 장수', 'Expired Coupon Count'), ('REVOKED_COUPON_CNT', '회수 장수', 'Revoked Coupon Count'),
         ('APPLIED_ORDER_CNT', '적용 주문 수', 'Applied Order Count'), ('APPLIED_MEMBER_CNT', '적용 회원 수', 'Applied Member Count'), ('FIRST_PURCHASE_ORDER_CNT', '첫 구매 주문 수', 'First Purchase Order Count'), ('APPLIED_ITEM_QTY', '적용 상품 수량', 'Applied Item Quantity'),
         ('APPLIED_SALES_AMT', '적용 상품 판매가 합계', 'Applied Sales Amount'), ('DISCOUNT_AMT', '할인 금액', 'Discount Amount'), ('RESTORED_DISCOUNT_AMT', '환원 할인 금액', 'Restored Discount Amount'), ('ACCRUED_POINT_AMT', '적립 금액', 'Accrued Point Amount'), ('ACCRUAL_REVERSED_POINT_AMT', '적립 취소 금액', 'Accrual Reversed Point Amount'),
         ('FREEBIE_GIVEN_QTY', '사은품 증정 수량', 'Free Gift Given Quantity'), ('FREEBIE_GIVEN_VALUE_AMT', '사은품 증정 가액', 'Free Gift Given Value Amount'), ('FREEBIE_RESTORED_VALUE_AMT', '사은품 환원 가액', 'Free Gift Restored Value Amount'), ('BUDGET_ADJUSTED_AMT', '예산 정정 금액', 'Budget Adjusted Amount'), ('BUDGET_REJECTED_ORDER_CNT', '예산 부족 거절 주문 수', 'Budget Rejected Order Count'),
         ('FIRST_PAID_CUSTOMER_CNT', '최초 결제 고객 수', 'First Paid Customer Count'), ('FIRST_CONFIRMED_CUSTOMER_CNT', '최초 구매 확정 고객 수', 'First Confirmed Customer Count')]
_SD = {'APPLIED_MEMBER_CNT': '날짜끼리 더할 수 없다(같은 회원이 여러 날에 있음).', 'BUDGET_ADJUSTED_AMT': '부호가 있다.', 'FIRST_PURCHASE_ORDER_CNT': '첫 구매 할인을 받은 주문 수.',
       'FIRST_PAID_CUSTOMER_CNT': '가입 뒤 처음 결제한 주문에 이 할인이 쓰인 회원 수. 결제한 날에 센다. 취소해도 줄이지 않는다 (PM-194 A).', 'FIRST_CONFIRMED_CUSTOMER_CNT': '가입 뒤 처음 구매 확정한 주문에 이 할인이 쓰인 회원 수. 확정한 날에 세고, 모두 반품되면 그날 뺀다. 하루 숫자는 음수일 수 있다 (PM-194 A).'}
_apply(X, 32, 'PM-155 B, PM-167, PM-178 A, PM-194 A', [
 ('식별', [fk('DISCOUNT_POLICY_ID', '할인 정책 식별 번호', 'Discount Policy Identifier', P, extra='PK'), ('STAT_DT', '집계 일자', 'Statistics Date', 'DATE', 'N', '', 'PK', '사건이 일어난 날.')]),
 ('쿠폰 장수 (증감으로만 고침)', [qty(a, b, c, _SD.get(a, '')) for a, b, c in _STAT[:5]]),
 ('주문·금액 (원본에서 재계산)', [(amt if a.endswith('_AMT') else qty)(a, b, c, _SD.get(a, ''), ck='' if a in ('BUDGET_ADJUSTED_AMT', 'FIRST_PAID_CUSTOMER_CNT', 'FIRST_CONFIRMED_CUSTOMER_CNT') else 'CK (0 이상)') for a, b, c in _STAT[5:]]),
 ('집계', [ts('AGGREGATED_AT', '집계 일시', 'Aggregated At', '', null='N'), ref('BATCH_RUN_ID', '집계 배치 실행 식별 번호', 'Batch Run Identifier', 'N'),
         ts('RECALCULATION_CLOSED_AT', '재계산 마감 일시', 'Recalculation Closed At', '원본을 지우기 시작한 날짜에 넣는다. 값이 있으면 재계산하지 않고 증감으로만 정정한다. 한 번 넣으면 지우지 않는다 (PM-178 A).')])],
 [], [_app('전 기간의 (할인 − 환원 할인 + 사은품 가액 − 환원 가액 + 적립 − 적립 취소 + 예산 정정) 합계 = 예산 사용 누계', 'BATCH')],
 ko='할인 정책 일별 실적', en='Discount Policy Daily Statistics', pk='복합 PK (`DISCOUNT_POLICY_ID`, `STAT_DT`)', delete='정책을 지울 때 먼저 지운다', keep='정책과 같이. 회원을 알아볼 값이 없다',
 desc='할인 정책 × 날짜 = 1행인 실적 (PM-155 B). 통계 화면과 AI는 이 테이블만 읽는다. 쿠폰 장수 5개는 변경 기록의 증감을 더하고, 나머지 16개는 원본에서 그 날짜를 통째로 다시 계산한다 (PM-177 A). 예: 정책 11, 12-01, 발급 120장, 사용 45장, 할인 225,000원.')

# ---------------------------------------------------------------- 6. 결재 이력 32 (신설)
X = 'PRM_DISCOUNT_POLICY_APPROVAL_HIST'
_RQ = ' (요청 당시)'
_apply(X, 33, 'PM-157 A, PM-168 A, PM-169 A, PM-174 A, PM-193 A', [
 ('식별', [('DISCOUNT_POLICY_APPROVAL_HIST_ID', '결재 이력 고유 식별 번호', 'Discount Policy Approval History Unique Identifier', ID, 'N', '', 'PK', ''), fk('DISCOUNT_POLICY_ID', '할인 정책 식별 번호', 'Discount Policy Identifier', P),
         qty('APPROVAL_ROUND_SN', '결재 회차', 'Approval Round Sequence', '정책 안에서 1부터.', df='', ck='CK (1 이상)')]),
 ('요청', [cd('APPROVAL_REQUEST_TYPE_CD', '결재 요청 유형 코드', 'Approval Request Type Code', desc='최초 시작, 시작 전 변경, 시작 뒤 변경.'), cd('APPROVAL_STATUS_CD', '결재 상태 코드', 'Approval Status Code', desc='대기, 승인, 반려, 요청 회수. 대기는 정책마다 하나 (함수 UK).'),
         cd('APPROVAL_TRIGGER_CD', '결재 필요 사유 코드', 'Approval Trigger Code', n=50, desc='할인율 초과, 비용 초과, 비용 계산 불가, 할인율·비용 초과, 할인율 초과·비용 계산 불가.', ck='CK (값 목록), CK (테이블 수준)'),
         fk('REQUESTED_BY_ADMIN_USER_ID', '요청 관리자 식별 번호', 'Requested By Administrator Identifier', 'SYS_ADMIN_USER'), ts('REQUESTED_AT', '요청 일시', 'Requested At', '', null='N'), _tx('REQUEST_REASON_DESC', '요청 사유', 'Request Reason Description', 334, '', 'N'),
         _rv('REQUESTED_POLICY_ROW_VER', '요청 당시 정책 행 버전', 'Requested Policy Row Version', '요청하면서 올린 뒤의 값. 정책이 이 값일 때만 결정할 수 있다.', d='')]),
 ('요청 내용', [('DISCOUNT_RT', '할인율' + _RQ, 'Discount Rate at Request', 'DECIMAL(4,1)', 'Y', '', '', ''), amt('DISCOUNT_AMT', '할인 금액' + _RQ, 'Discount Amount at Request', '', 'Y', '', ''), amt('MAX_DISCOUNT_AMT', '최대 할인 금액' + _RQ, 'Maximum Discount Amount at Request', '', 'Y', '', ''), amt('BUDGET_AMT', '예산 금액' + _RQ, 'Budget Amount at Request', '', 'Y', '', ''),
              ts('POLICY_START_AT', '정책 시작 일시' + _RQ, 'Policy Start At at Request', '', null='N'), ts('POLICY_END_AT', '정책 종료 일시' + _RQ, 'Policy End At at Request', '', null='N'),
              ('TARGET_JSON', '대상 목록' + _RQ, 'Target JSON at Request', 'JSON', 'N', '', '', '포함·제외 대상과 구성 그룹.'), ('RULE_JSON', '적용 규칙' + _RQ, 'Rule JSON at Request', 'JSON', 'N', '', '', '따로 칸이 있는 할인율, 금액, 예산, 기간은 넣지 않는다.'),
              ('APPROVAL_LIMIT_DISCOUNT_RT', '할인율 결재 한도' + _RQ, 'Approval Limit Discount Rate', 'DECIMAL(4,1)', 'N', '', '', '정책값 `APPROVAL_DISCOUNT_RT_LIMIT`의 사본.'), amt('APPROVAL_LIMIT_BUDGET_AMT', '예산 결재 한도' + _RQ, 'Approval Limit Budget Amount', '정책값 `APPROVAL_BUDGET_AMT_LIMIT`의 사본. 처음 값 1,000만 원 (쿠폰-3 A).', df='')]),
 ('결정', [fk('DECIDED_BY_ADMIN_USER_ID', '결정 관리자 식별 번호', 'Decided By Administrator Identifier', 'SYS_ADMIN_USER', 'Y', 'CK (테이블 수준)', '승인·반려면 요청자와 다른 관리자, 요청 회수면 요청자 본인 (CK).'), ts('DECIDED_AT', '결정 일시', 'Decided At', '시작 뒤 변경은 적용 일시와 같다.', ck='CK (테이블 수준)'),
         cd('REJECTION_REASON_CD', '반려 사유 코드', 'Rejection Reason Code', 'Y', '반려면 필수, 아니면 NULL (CK, PM-187 B).', ck='CK (값 목록), CK (테이블 수준)'), _tx('DECISION_COMMENT_DESC', '결정 의견', 'Decision Comment Description', 334, '반려면 필수 (CK, PM-187 B). 승인이나 회수에서는 고른다.')]),
 ('비용', [cd('DISCOUNT_COST_BASIS_CD', '최대 할인 비용 산정 근거 코드' + _RQ, 'Discount Cost Basis Code at Request', desc='예산 금액, 발급 한도, 계산 불가 3가지 (PM-174 A).', ck='CK (값 목록), CK (테이블 수준)'),
         amt('MAX_DISCOUNT_COST_AMT', '최대 할인 비용' + _RQ, 'Maximum Discount Cost Amount at Request', '계산할 수 없으면 NULL이고 0원으로 적지 않는다 (CK).', 'Y', '', 'CK (0 이상), CK (테이블 수준)'),
         amt('COMBINED_DISCOUNT_COST_AMT', '합쳐 본 할인 비용' + _RQ, 'Combined Discount Cost Amount at Request', '이번 비용에 결재받지 않은 다른 할인의 비용을 더한 값. 같은 담당자의 최근 등록분 합계와 같은 캠페인 합계 가운데 큰 쪽 (PM-193 A). 이번 비용을 계산할 수 없으면 NULL.', 'Y', '', 'CK (0 이상), CK (테이블 수준)')])],
 [_ck(X, 'MAX_DISCOUNT_AMT', '최대 할인 금액의 사본은 할인율이 있을 때만, 넣으면 1 이상 (정책과 같은 규칙)', "MAX_DISCOUNT_AMT IS NULL OR (DISCOUNT_RT IS NOT NULL AND MAX_DISCOUNT_AMT >= 1)"),
  _ck(X, 'DECISION', '대기면 결정 관리자·일시 NULL, 아니면 둘 다 필수. 승인·반려는 요청자와 다른 사람, 요청 회수는 요청자 본인. 결정 일시 ≥ 요청 일시',
      "(APPROVAL_STATUS_CD = 'PENDING' AND DECIDED_BY_ADMIN_USER_ID IS NULL AND DECIDED_AT IS NULL) OR (APPROVAL_STATUS_CD <> 'PENDING' AND DECIDED_BY_ADMIN_USER_ID IS NOT NULL AND DECIDED_AT IS NOT NULL AND DECIDED_AT >= REQUESTED_AT AND (APPROVAL_STATUS_CD = 'REVOKED') = (DECIDED_BY_ADMIN_USER_ID = REQUESTED_BY_ADMIN_USER_ID))"),
  _ck(X, 'REJECTION', '반려 ⇔ 반려 사유. 반려면 결정 의견도 필수 (PM-187 B)', "(APPROVAL_STATUS_CD = 'REJECTED') = (REJECTION_REASON_CD IS NOT NULL) AND (REJECTION_REASON_CD IS NULL OR (DECISION_COMMENT_DESC IS NOT NULL AND TRIM(DECISION_COMMENT_DESC) <> ''))"),
  _ck(X, 'COST_BASIS', '근거가 예산 금액·발급 한도 ⇔ 최대 할인 비용 NOT NULL (PM-174 A)', "(DISCOUNT_COST_BASIS_CD IN ('BUDGET_AMOUNT', 'ISSUE_LIMIT')) = (MAX_DISCOUNT_COST_AMT IS NOT NULL)"),
  _ck(X, 'COMBINED_COST', '합쳐 본 비용은 이번 비용이 있을 때만, 이번 비용 이상 (PM-193 A)', 'COMBINED_DISCOUNT_COST_AMT IS NULL OR (MAX_DISCOUNT_COST_AMT IS NOT NULL AND COMBINED_DISCOUNT_COST_AMT >= MAX_DISCOUNT_COST_AMT)'),
  _ck(X, 'TRIGGER_BASIS', '비용 계산 불가가 든 결재 사유 ⇔ 산정 근거가 계산 불가 (PM-174 A)', "(APPROVAL_TRIGGER_CD IN ('COST_NOT_CALCULABLE', 'RATE_EXCEEDED_COST_NOT_CALCULABLE')) = (DISCOUNT_COST_BASIS_CD NOT IN ('BUDGET_AMOUNT', 'ISSUE_LIMIT'))")],
 [_ix(X, 'ROUND', 'DISCOUNT_POLICY_ID, APPROVAL_ROUND_SN', uk=True), (f'함수 UK `UK_{X}_PENDING` (대기 요청은 정책마다 하나)', [('UK', f'UK_{X}_PENDING', "(CASE WHEN APPROVAL_STATUS_CD = 'PENDING' THEN DISCOUNT_POLICY_ID END)")]),
  _ix(X, 'STATUS_REQUESTED', 'APPROVAL_STATUS_CD, REQUESTED_AT', '(결재 대기 목록)'), _ix(X, 'REQUESTED_BY', 'REQUESTED_BY_ADMIN_USER_ID', '(FK)'), _ix(X, 'DECIDED_BY', 'DECIDED_BY_ADMIN_USER_ID', '(FK)'),
  _app('결정할 때 지금 정책 값과 요청 내용을 비교하고 다르면 409. 결재 대기 중에는 정책을 고치지 않는다', 'APP')],
 ko='할인 정책 결재 이력', en='Discount Policy Approval History', pk='대리 PK `DISCOUNT_POLICY_APPROVAL_HIST_ID` `AUTO_INCREMENT`', delete='정책을 지울 때 먼저 지운다', keep='정책과 같이',
 desc='할인 정책의 결재 요청 1회 = 1행 (PM-157 A). 요청 당시의 값과 한도를 함께 남겨 무엇을 승인했는지 다시 볼 수 있다. 예: 60% 할인 정책을 김하늘이 올리고 박서준이 반려, 45%로 고쳐 다시 올려 승인, 2행.')

# ---------------------------------------------------------------- 7. 대상 24
X = TG = 'PRM_DISCOUNT_POLICY_TARGET'
_ONE = [('STYLE', 'STYLE_ID'), ('STYLE_COLOR', 'STYLE_COLOR_ID'), ('CATEGORY', 'CATEGORY_ID'), ('BRAND', 'BRAND_ID'), ('SEASON', 'SEASON_ID'), ('MEMBER_GRADE', 'GRADE_ID'), ('BUNDLE_GROUP', 'DEFINED_BUNDLE_GROUP_NO')]
_KEY = f"COALESCE({', '.join(c for _, c in _ONE)})"
_apply(X, 24, 'PM-169 A, PM-172 A', [
 ('식별', ['DISCOUNT_POLICY_TARGET_ID', {'n': 'DISCOUNT_POLICY_ID', 'cons': f'FK → `{P}`'}, {'n': 'TARGET_TYPE_CD', 'cons': 'CK (값 목록)', 'desc': '스타일, 스타일 컬러, 관리 분류, 브랜드, 시즌, 회원 등급, 구성 그룹 정의 (PM-169 A, PM-172 A). 유형에 맞는 칸 하나만 채운다 (CK).'}, 'INCLUSION_TYPE_CD']),
 ('대상 (유형에 맞는 하나만)', ['STYLE_ID', fk('STYLE_COLOR_ID', '대상 스타일 컬러 식별 번호', 'Target Style Color Identifier', 'PRD_STYLE_COLOR', 'Y', 'CK (테이블 수준)'), 'CATEGORY_ID', 'BRAND_ID', 'SEASON_ID', 'GRADE_ID',
   {'n': 'TARGET_KEY_ID', 'cons': '생성 컬럼 (STORED)', 'desc': f'`{_KEY}`. 같은 대상이 열린 채 두 번 들어가지 못하게 하는 UK에 쓴다.'},
   cd('EXCLUSION_REASON_CD', '제외 사유 코드', 'Exclusion Reason Code', 'Y', '신상품, 한정판, 이미 특가, 마진 부족, 브랜드 요청, 기타. 제외면 필수 (CK).', ck='CK (값 목록), CK (테이블 수준)')]),
 ('함께 구매', [qty('DEFINED_BUNDLE_GROUP_NO', '정의한 구성 그룹 번호', 'Defined Bundle Group Number', '구성 그룹 정의 행만 1 이상 (PM-172 A). 예: 1 재킷, 2 팬츠.', 'Y', '', 'CK (테이블 수준)'), _tx('BUNDLE_GROUP_NM', '구성 그룹 표시 이름', 'Bundle Group Name', 30, '정의 행만 필수. 예: 재킷.', 'Y', 'CK (테이블 수준)'),
             {'n': 'BUNDLE_MIN_QTY', 'desc': '정의 행만 1 이상 (PM-172 A). 그룹마다 이 수량 이상 담으면 짝 1개.'}, {'n': 'BUNDLE_GROUP_NO', 'ko': '속한 구성 그룹 번호', 'cons': '복합 FK', 'desc': '상품 대상 행이 속한 그룹. 같은 정책의 정의 행을 가리킨다 (PM-172 A).'}]),
 ('적용 기간', [ts('TARGET_APPLY_START_AT', '대상 적용 시작 일시', 'Target Apply Start At', '서버가 정한다. 정책 시작 전에 넣은 대상은 정책 시작 일시, 시작 뒤에 더한 대상은 처리 시각 (PM-169 A).', null='N'), ts('TARGET_APPLY_END_AT', '대상 적용 종료 일시', 'Target Apply End At', '시작 뒤 뺀 대상은 지우지 않고 처리 시각을 넣는다. 정의 행은 늘 NULL (CK).', ck='CK (테이블 수준)')])],
 [_ck(X, 'EXCLUSIVE', '대상 유형에 맞는 칸 하나만 NOT NULL (배타 CHECK, 선행 6)', ' AND '.join(f"(TARGET_TYPE_CD = '{v}') = ({c} IS NOT NULL)" for v, c in _ONE)),
  _ck(X, 'EXCLUSION_REASON', '제외 ⇔ 제외 사유 필수', "(INCLUSION_TYPE_CD = 'EXCLUDE') = (EXCLUSION_REASON_CD IS NOT NULL)"),
  _ck(X, 'BUNDLE_DEFINITION', '정의 행이면 그룹 번호 1 이상·이름·최소 수량 1 이상 필수, 속한 그룹 NULL, 포함, 종료 NULL. 정의 행이 아니면 앞의 세 칸 NULL (PM-172 A)',
      "(TARGET_TYPE_CD = 'BUNDLE_GROUP' AND DEFINED_BUNDLE_GROUP_NO IS NOT NULL AND DEFINED_BUNDLE_GROUP_NO >= 1 AND BUNDLE_GROUP_NM IS NOT NULL AND BUNDLE_MIN_QTY IS NOT NULL AND BUNDLE_MIN_QTY >= 1 AND BUNDLE_GROUP_NO IS NULL AND INCLUSION_TYPE_CD = 'INCLUDE' AND TARGET_APPLY_END_AT IS NULL)"
      " OR (TARGET_TYPE_CD <> 'BUNDLE_GROUP' AND DEFINED_BUNDLE_GROUP_NO IS NULL AND BUNDLE_GROUP_NM IS NULL AND BUNDLE_MIN_QTY IS NULL)"),
  _ck(X, 'BUNDLE_MEMBER', '속한 그룹이 있으면 포함이고 대상 유형이 회원 등급이 아님 (PM-172 A)', "BUNDLE_GROUP_NO IS NULL OR (INCLUSION_TYPE_CD = 'INCLUDE' AND TARGET_TYPE_CD <> 'MEMBER_GRADE')"),
  _ck(X, 'APPLY_PERIOD', '적용 종료 일시는 시작보다 뒤 (NULL이면 통과)', 'TARGET_APPLY_END_AT IS NULL OR TARGET_APPLY_END_AT > TARGET_APPLY_START_AT')],
 [_ix(X, 'BUNDLE_GROUP', 'DISCOUNT_POLICY_ID, DEFINED_BUNDLE_GROUP_NO', '(정의 행만, NULL은 여러 행)', True), _cfk(X, 'BUNDLE_GROUP', 'DISCOUNT_POLICY_ID, BUNDLE_GROUP_NO', TG, 'DISCOUNT_POLICY_ID, DEFINED_BUNDLE_GROUP_NO', '(자기 참조)'), _ix(X, 'BUNDLE_MEMBER', 'DISCOUNT_POLICY_ID, BUNDLE_GROUP_NO', '(복합 FK)'),
  (f'함수 UK `UK_{X}_OPEN` (종료되지 않은 같은 대상은 하나)', [('UK', f'UK_{X}_OPEN', 'DISCOUNT_POLICY_ID, TARGET_TYPE_CD, (CASE WHEN TARGET_APPLY_END_AT IS NULL THEN TARGET_KEY_ID END)')]),
  *[_ix(X, c, c, '(FK, 이 상품에 걸린 정책 찾기)') for _, c in _ONE[:6]],
  _app('같은 대상의 적용 기간은 겹치지 않는다. 정책 행을 잠근 뒤 확인하고 매일 검증한다'), _app('구성 그룹은 함께 구매 정책에만 2개 이상 두고 그룹마다 상품이 있다. 시작한 뒤에는 묶음의 번호·이름·최소 수량을 바꾸지 않는다')],
 delete='정책 시작 전에는 지우고 다시 넣는다. 시작 뒤에는 지우지 않고 적용 종료 일시를 넣는다 (PM-169 A). 정책을 지울 때 먼저 지운다')

# ---------------------------------------------------------------- 8. 쿠폰팩 22
X = K = 'PRM_COUPON_PACK'
_apply(X, 22, 'PM-181 A', [
 ('식별·이름', ['COUPON_PACK_ID', _tx('COUPON_PACK_NO', '쿠폰팩 번호', 'Coupon Pack Number', 11, '`CPK` + 생성 연월 4자리(YYMM) + 순번 4자리. 재사용 금지.', 'N', 'CK (테이블 수준)'), cd('COUPON_PACK_TYPE_CD', '쿠폰팩 유형 코드', 'Coupon Pack Type Code', desc='등급 월, 가입, 첫 구매. 만든 뒤 바꾸지 않는다.'),
   _tx('MANAGEMENT_NM', '관리 이름', 'Management Name', 100, '관리자용 이름.', 'N'), {'n': 'COUPON_PACK_NM', 'ko': '고객 표시 이름', 'en': 'Customer Display Name'}, 'COUPON_PACK_DESC']),
 ('운영', [yn('ISSUE_NOTIFICATION_YN', '발급 알림 여부', 'Issue Notification Yes or No', 'Y', '광고 수신에 동의한 회원에게만 보낸다.'), fk('RESPONSIBLE_ADMIN_USER_ID', '담당 관리자 식별 번호', 'Responsible Administrator Identifier', 'SYS_ADMIN_USER', 'Y'),
   {'n': 'USE_YN', 'dflt': "'N'", 'desc': '만들면 사용 전이다. 확인된 구성이 1개 이상이어야 Y로 바꾼다(앱 검사).'}, _d(cd('STOP_REASON_CD', '사용 중지 사유 코드', 'Stop Reason Code', 'Y', '사용 시작 전, 다른 팩으로 교체, 운영 종료, 입력 오류, 기타. `USE_YN = N`이면 필수 (CK).', ck='CK (값 목록), CK (테이블 수준)'), "'PREPARING'"),
   _tx('STOP_DETAIL_DESC', '사용 중지 상세', 'Stop Detail Description', 334, '기타면 필수 (CK).'), ts('STOPPED_AT', '사용 중지 일시', 'Stopped At', '사유가 사용 시작 전이 아니면 필수 (CK).', ck='CK (테이블 수준)'), _rv(desc='관리자 화면 수정 충돌 검사.')])],
 [_ck(X, 'COUPON_PACK_NO', '`COUPON_PACK_NO`는 `CPK` + 숫자 8자리', "REGEXP_LIKE(COUPON_PACK_NO, '^CPK[0-9]{8}$', 'c')"),
  _ck(X, 'STOP', '사용 중지 ⇔ 중지 사유. 사유가 사용 시작 전이 아니면 중지 일시 필수, 기타면 상세 필수', "(USE_YN = 'N') = (STOP_REASON_CD IS NOT NULL) AND (STOP_REASON_CD IS NOT NULL AND STOP_REASON_CD <> 'PREPARING') = (STOPPED_AT IS NOT NULL) AND (STOP_REASON_CD IS NULL OR STOP_REASON_CD <> 'OTHER' OR STOP_DETAIL_DESC IS NOT NULL)"),
  _ck(X, 'DELETED', '삭제 3칸은 함께 NULL이거나 함께 NOT NULL. 중지된 팩만 삭제', "(DELETED_AT IS NULL) = (DELETED_BY IS NULL) AND (DELETED_AT IS NULL) = (DELETED_BY_TYPE_CD IS NULL) AND (DELETED_AT IS NULL OR USE_YN = 'N')")],
 [_ix(X, 'COUPON_PACK_NO', 'COUPON_PACK_NO', uk=True), _ix(X, 'PACK_TYPE', 'COUPON_PACK_ID, COUPON_PACK_TYPE_CD', '(구성의 유형 사본 복합 FK의 대상)', True),
  (f'함수 UK `UK_{X}_ACTIVE` (쓰는 가입 팩과 첫 구매 팩은 각각 하나)', [('UK', f'UK_{X}_ACTIVE', "(CASE WHEN COUPON_PACK_TYPE_CD <> 'GRADE_MONTHLY' AND USE_YN = 'Y' AND DELETED_AT IS NULL THEN COUPON_PACK_TYPE_CD END)")]), _ix(X, 'RESPONSIBLE_ADMIN_USER_ID', 'RESPONSIBLE_ADMIN_USER_ID', '(FK)'),
  _app('회원 등급이 가리키는 팩은 삭제하지 않는다', 'APP')],
 desc='쿠폰 여러 장을 묶어 주는 팩 (회원 C-160, PM-181 A). 등급 월 팩은 매월 1일, 가입 팩은 가입한 뒤, 첫 구매 팩은 첫 구매 확정 뒤에 준다. 어떤 쿠폰을 몇 장 줄지는 쿠폰팩 구성에 둔다. 예: "VIP 월 쿠폰팩" = 10% 쿠폰 2장 + 무료배송 쿠폰 3장.')

# ---------------------------------------------------------------- 9. 쿠폰팩 구성 24
X = KI = 'PRM_COUPON_PACK_ITEM'
_apply(X, 24, 'PM-182 A~PM-184 A', [
 ('식별', [('COUPON_PACK_ITEM_ID', '쿠폰팩 구성 고유 식별 번호', 'Coupon Pack Item Unique Identifier', ID, 'N', '', 'PK', ''), ('COUPON_PACK_ID', '쿠폰팩 식별 번호', 'Coupon Pack Identifier', ID, 'N', '', '복합 FK', ''),
         cd('COUPON_PACK_TYPE_CD', '쿠폰팩 유형 코드 (사본)', 'Coupon Pack Type Code Copy', desc='유형별 CHECK에 쓴다.'), ('DISCOUNT_POLICY_ID', '할인 정책 식별 번호', 'Discount Policy Identifier', ID, 'N', '', '복합 FK', '쿠폰 3종 정책만 (복합 FK와 CK).'), cd('DISCOUNT_POLICY_TYPE_CD', '할인 정책 유형 코드 (사본)', 'Discount Policy Type Code Copy', desc=_TYPE_COPY, ck='CK (테이블 수준)')]),
 ('구성', [('APPLY_START_DT', '적용 시작 일자', 'Apply Start Date', 'DATE', 'N', '', 'CK (테이블 수준)', '등급 월 팩은 1일 (CK).'), ('APPLY_END_DT', '적용 종료 일자', 'Apply End Date', 'DATE', 'Y', '', 'CK (테이블 수준)', 'NULL이면 계속. 등급 월 팩은 말일 (CK).'), {'n': 'ISSUE_QTY', 'desc': '회원 1명에게 한 번에 줄 장수.'},
         qty('ISSUE_DELAY_DAY_CNT', '발급 지연 일수', 'Issue Delay Days', '가입이나 첫 구매 확정 뒤 며칠 뒤에 줄지. 0~90일 [제안], 등급 월 팩은 0 (CK, PM-183 A).', ck='CK (테이블 수준)'), qty('SORT_SN', '정렬 순서', 'Sort Sequence', '', df='1', ck='CK (1 이상)')]),
 ('확인', [fk('REGISTERED_BY_ADMIN_USER_ID', '등록 관리자 식별 번호', 'Registered By Administrator Identifier', 'SYS_ADMIN_USER'), fk('VERIFIED_BY_ADMIN_USER_ID', '확인 관리자 식별 번호', 'Verified By Administrator Identifier', 'SYS_ADMIN_USER', 'Y', 'CK (테이블 수준)', '등록 관리자와 다른 사람 (CK, PM-184 A).'), ts('VERIFIED_AT', '확인 일시', 'Verified At', '', ck='CK (테이블 수준)'),
         _rv('VERIFIED_ROW_VER', '확인한 행 버전', 'Verified Row Version', '최초 발급 전에는 지금 행 버전과 같아야 한다. 구성을 고치면 확인 3칸을 비워야 저장된다 (CK).', 'Y', '', 'CK (테이블 수준)'), ts('FIRST_ISSUED_AT', '최초 발급 일시', 'First Issued At', '값이 있으면 정책·기간 시작·장수·지연을 고치지 않는다(앱 검사).', ck='CK (테이블 수준)')]),
 ('중지', [cd('STOP_REASON_CD', '구성 중지 사유 코드', 'Item Stop Reason Code', 'Y', '입력 오류, 정책 중지, 예산, 기타.', ck='CK (값 목록), CK (테이블 수준)'), ts('STOPPED_AT', '구성 중지 일시', 'Stopped At', '', ck='CK (테이블 수준)'), _rv()])],
 [_ck(X, 'POLICY_TYPE', '정책 유형은 쿠폰 3종', f'DISCOUNT_POLICY_TYPE_CD IN {_CP}'), _ck(X, 'ISSUE_DELAY', '발급 지연 일수 0~90 [제안]', 'ISSUE_DELAY_DAY_CNT BETWEEN 0 AND 90'), _ck(X, 'APPLY_PERIOD', '적용 종료 일자 ≥ 시작 일자 (NULL이면 통과)', 'APPLY_END_DT IS NULL OR APPLY_END_DT >= APPLY_START_DT'),
  _ck(X, 'GRADE_MONTHLY', '등급 월 팩이면 지연 0, 시작은 1일, 종료는 말일', "COUPON_PACK_TYPE_CD <> 'GRADE_MONTHLY' OR (ISSUE_DELAY_DAY_CNT = 0 AND DAYOFMONTH(APPLY_START_DT) = 1 AND (APPLY_END_DT IS NULL OR APPLY_END_DT = LAST_DAY(APPLY_END_DT)))"),
  _ck(X, 'VERIFIED', '확인 3칸은 함께 NULL이거나 함께 NOT NULL. 확인자는 등록자와 다름. 최초 발급 전이면 확인한 행 버전 = 행 버전. 발급된 구성은 확인되어 있음 (PM-184 A)',
      '(VERIFIED_BY_ADMIN_USER_ID IS NULL) = (VERIFIED_AT IS NULL) AND (VERIFIED_AT IS NULL) = (VERIFIED_ROW_VER IS NULL) AND (VERIFIED_AT IS NULL OR FIRST_ISSUED_AT IS NOT NULL OR VERIFIED_ROW_VER = ROW_VER) AND (VERIFIED_BY_ADMIN_USER_ID IS NULL OR VERIFIED_BY_ADMIN_USER_ID <> REGISTERED_BY_ADMIN_USER_ID) AND (FIRST_ISSUED_AT IS NULL OR VERIFIED_AT IS NOT NULL)'),
  _ck(X, 'STOP', '중지 사유와 중지 일시는 함께 NULL이거나 함께 NOT NULL', '(STOP_REASON_CD IS NULL) = (STOPPED_AT IS NULL)')],
 [_cfk(X, 'COUPON_PACK', 'COUPON_PACK_ID, COUPON_PACK_TYPE_CD', K, 'COUPON_PACK_ID, COUPON_PACK_TYPE_CD'), _cfk(X, 'DISCOUNT_POLICY', 'DISCOUNT_POLICY_ID, DISCOUNT_POLICY_TYPE_CD', P, 'DISCOUNT_POLICY_ID, DISCOUNT_POLICY_TYPE_CD'),
  _ix(X, 'COUPON_PACK', 'COUPON_PACK_ID, COUPON_PACK_TYPE_CD', '(복합 FK)'), _ix(X, 'DISCOUNT_POLICY', 'DISCOUNT_POLICY_ID, DISCOUNT_POLICY_TYPE_CD', '(복합 FK)'), _ix(X, 'ITEM_POLICY', 'COUPON_PACK_ITEM_ID, DISCOUNT_POLICY_ID', '(회원 쿠폰 복합 FK의 대상)', True),
  (f'함수 UK `UK_{X}_START` (중지되지 않은 같은 팩·정책·시작 일자는 하나)', [('UK', f'UK_{X}_START', 'COUPON_PACK_ID, DISCOUNT_POLICY_ID, (CASE WHEN STOPPED_AT IS NULL THEN APPLY_START_DT END)')]), _ix(X, 'REGISTERED_BY_ADMIN_USER_ID', 'REGISTERED_BY_ADMIN_USER_ID', '(FK)'), _ix(X, 'VERIFIED_BY_ADMIN_USER_ID', 'VERIFIED_BY_ADMIN_USER_ID', '(FK)'),
  _app('중지되지 않은 같은 팩·정책의 적용 기간은 겹치지 않는다. 팩 행을 잠근 뒤 확인하고 매일 검증한다')],
 gone=('APPLY_YM',), ko='쿠폰팩 구성', en='Coupon Pack Item', pk='대리 PK `COUPON_PACK_ITEM_ID` `AUTO_INCREMENT` (PM-182 A)', delete='발급 전에만 지운다. 발급된 구성은 회원 쿠폰이 가리켜 남기고 중지한다',
 desc='쿠폰팩에 든 쿠폰 1종 = 1행 (PM-182 A). 적용 기간, 장수, 지연 일수를 두고, 다른 관리자가 확인한 구성만 발급한다. 예: VIP 팩, 니트 10% 쿠폰 2장, 2026-12-01부터 계속.')

# ---------------------------------------------------------------- 10. 회원 쿠폰 28
X = MC = 'PRM_MEMBER_COUPON'
_apply(X, 28, 'PM-176 A, PM-179 A, PM-183 A, PM-185 A', [
 ('식별', ['MEMBER_COUPON_ID', {'n': 'DISCOUNT_POLICY_ID', 'cons': '복합 FK', 'desc': '쿠폰 유형 정책만 (복합 FK와 CK).'}, cd('DISCOUNT_POLICY_TYPE_CD', '할인 정책 유형 코드 (사본)', 'Discount Policy Type Code Copy', desc=_TYPE_COPY, ck='CK (테이블 수준)'), {'n': 'MEMBER_ID', 'cons': 'FK → `MBR_MEMBER`'}]),
 ('상태', ['COUPON_STATUS_CD', 'STATUS_CHANGED_AT', 'USAGE_START_AT', 'EXPIRES_AT']),
 ('발급', ['ISSUE_ROUTE_CD', _tx('ISSUE_KEY_VAL', '발급 중복 방지 키', 'Issue Key Value', 100, '`{경로}:{업무 사건}:{발급 회차}:{순번}`. 같은 키면 이미 발급한 쿠폰을 돌려준다 (PM-176 A). 예: `PACK:3:11:1001:202612:2`.', 'N'), 'ISSUED_AT',
         ('COUPON_PACK_ITEM_ID', '근거 쿠폰팩 구성 식별 번호', 'Coupon Pack Item Identifier', ID, 'Y', '', '복합 FK', '팩으로 받은 쿠폰의 구성. (구성, 정책) 복합 FK라 구성과 다른 정책은 넣지 못한다.'), 'CLAIM_ID', 'ISSUE_ADMIN_USER_ID']),
 ('예약·사용 (주문 사본)', ['RESERVED_ORDER_ID', 'RESERVED_AT', 'USED_ORDER_ID', 'USED_AT']), ('회수·버전', ['REVOKE_REASON_CD', _rv(desc='상태나 회원이 바뀔 때마다 1 올리고 같은 트랜잭션에서 이력 1행을 넣는다.')]),
 ('발급 근거 사건', [ts('ISSUE_SOURCE_OCCURRED_AT', '발급 근거 사건 일시', 'Issue Source Occurred At', '가입 완료 일시나 첫 구매 확정 일시. 지연 발급의 기준일 (PM-183 A).', ck='CK (테이블 수준)'), ref('ISSUE_SOURCE_ORDER_ID', '발급 근거 주문 식별 번호', 'Issue Source Order Identifier', desc='첫 구매 쿠폰이면 필수 (CK).')])],
 [_ck(X, 'POLICY_TYPE', '정책 유형은 쿠폰 3종', f'DISCOUNT_POLICY_TYPE_CD IN {_CP}'), _ck(X, 'USAGE_PERIOD', '`EXPIRES_AT` > `USAGE_START_AT` (PM-5 A)', 'EXPIRES_AT > USAGE_START_AT'),
  _ck(X, 'RESERVED', '예약 상태 ⇔ 예약 주문 ID. 예약 주문 ID와 예약 일시는 짝 (PM-12 A)', "(COUPON_STATUS_CD = 'RESERVED') = (RESERVED_ORDER_ID IS NOT NULL) AND (RESERVED_ORDER_ID IS NULL) = (RESERVED_AT IS NULL)"),
  _ck(X, 'USED', '사용 상태 ⇔ 사용 주문 ID. 사용 주문 ID와 사용 일시는 짝 (PM-7 A, PM-13 A)', "(COUPON_STATUS_CD = 'USED') = (USED_ORDER_ID IS NOT NULL) AND (USED_ORDER_ID IS NULL) = (USED_AT IS NULL)"),
  _ck(X, 'REVOKED', '회수 상태 ⇔ 회수 사유 (PM-14 A, PM-39 A)', "(COUPON_STATUS_CD = 'REVOKED') = (REVOKE_REASON_CD IS NOT NULL)"),
  _ck(X, 'ISSUE_PACK', '등급 쿠폰팩 경로면 근거 구성 필수. 구성은 등급 쿠폰팩·가입·첫 구매 경로에만', "(ISSUE_ROUTE_CD <> 'GRADE_COUPON_PACK' OR COUPON_PACK_ITEM_ID IS NOT NULL) AND (COUPON_PACK_ITEM_ID IS NULL OR ISSUE_ROUTE_CD IN ('GRADE_COUPON_PACK', 'JOIN', 'FIRST_PURCHASE'))"),
  _ck(X, 'ISSUE_BASIS', '클레임 보상 ⇔ 클레임 ID, 관리자 지급 ⇔ 지급 관리자 (PM-9 A)', "(ISSUE_ROUTE_CD = 'CLAIM_COMPENSATION') = (CLAIM_ID IS NOT NULL) AND (ISSUE_ROUTE_CD = 'ADMIN_GRANT') = (ISSUE_ADMIN_USER_ID IS NOT NULL)"),
  _ck(X, 'ISSUE_SOURCE', '가입·첫 구매 ⇔ 근거 사건 일시, 첫 구매 ⇔ 근거 주문 (PM-183 A)', "(ISSUE_ROUTE_CD IN ('JOIN', 'FIRST_PURCHASE')) = (ISSUE_SOURCE_OCCURRED_AT IS NOT NULL) AND (ISSUE_ROUTE_CD = 'FIRST_PURCHASE') = (ISSUE_SOURCE_ORDER_ID IS NOT NULL)")],
 [_ix(X, 'ISSUE_KEY_VAL', 'ISSUE_KEY_VAL', '(같은 발급을 한 번만)', True), _cfk(X, 'DISCOUNT_POLICY', 'DISCOUNT_POLICY_ID, DISCOUNT_POLICY_TYPE_CD', P, 'DISCOUNT_POLICY_ID, DISCOUNT_POLICY_TYPE_CD'), _ix(X, 'DISCOUNT_POLICY', 'DISCOUNT_POLICY_ID, DISCOUNT_POLICY_TYPE_CD', '(복합 FK)'),
  _cfk(X, 'COUPON_PACK_ITEM', 'COUPON_PACK_ITEM_ID, DISCOUNT_POLICY_ID', KI, 'COUPON_PACK_ITEM_ID, DISCOUNT_POLICY_ID'), _ix(X, 'COUPON_PACK_ITEM', 'COUPON_PACK_ITEM_ID, DISCOUNT_POLICY_ID', '(복합 FK)'),
  _ix(X, 'MEMBER_STATUS_EXPIRES', 'MEMBER_ID, COUPON_STATUS_CD, EXPIRES_AT', '(쿠폰함·주문서)'), _ix(X, 'POLICY_MEMBER_ISSUED', 'DISCOUNT_POLICY_ID, MEMBER_ID, ISSUED_AT', '(1인 한도, PM-35 A)'), _ix(X, 'STATUS_EXPIRES', 'COUPON_STATUS_CD, EXPIRES_AT', '(만료 배치)'), _ix(X, 'STATUS_CHANGED_AT', 'COUPON_STATUS_CD, STATUS_CHANGED_AT', '(미사용 1년 삭제, PM-40 A)'),
  _ix(X, 'RESERVED_ORDER_ID', 'RESERVED_ORDER_ID', '(값 참조)'), _ix(X, 'USED_ORDER_ID', 'USED_ORDER_ID', '(값 참조)'), _ix(X, 'CLAIM_ID', 'CLAIM_ID', '(값 참조)'), _ix(X, 'ISSUE_ADMIN_USER_ID', 'ISSUE_ADMIN_USER_ID', '(FK)'),
  _app('쿠폰마다 이력 행 수 = `ROW_VER` + 1이고, 마지막 이력의 다음 상태 = 지금 상태', 'BATCH')],
 gone=('COUPON_PACK_ID', 'COUPON_PACK_APPLY_YM'))

# ---------------------------------------------------------------- 11. 회원 쿠폰 이력 21
X = 'PRM_MEMBER_COUPON_HIST'
_TR = [('ISSUED', 'BEFORE_STATUS_CD IS NULL', "= 'AVAILABLE'"), ('RESERVED', 'AVAILABLE', "= 'RESERVED'"), ('RESERVATION_RELEASED', 'RESERVED', "IN ('AVAILABLE', 'EXPIRED')"), ('USED', 'RESERVED', "= 'USED'"), ('RESTORED', 'USED', "= 'AVAILABLE'"), ('EXPIRED', 'AVAILABLE', "= 'EXPIRED'"), ('REVOKED', 'AVAILABLE', "= 'REVOKED'"), ('MEMBER_MERGED', 'AVAILABLE', "= 'AVAILABLE'")]
_apply(X, 21, 'PM-180 A', [
 ('식별', ['MEMBER_COUPON_HIST_ID', {'n': 'MEMBER_COUPON_ID', 'cons': 'FK → `PRM_MEMBER_COUPON`'}, _rv('AFTER_MEMBER_COUPON_ROW_VER', '반영 직후 쿠폰 행 버전', 'After Member Coupon Row Version', '발급은 0이고 그 뒤 1씩 이어진다. 빠진 이력을 찾는 데 쓴다.', d='')]),
 ('사건', ['COUPON_EVENT_TYPE_CD', cd('COUPON_EVENT_REASON_CD', '쿠폰 사건 사유 코드', 'Coupon Event Reason Code', 'Y', '예약 해제 3개, 복원 2개, 회수 3개. 그 밖의 사건은 NULL (CK, PM-180 A).', ck='CK (값 목록), CK (테이블 수준)'), 'BEFORE_STATUS_CD', 'AFTER_STATUS_CD', 'OCCURRED_AT', 'EVENT_DETAIL_DESC']),
 ('관련 거래 (값 참조)', [{'n': 'ORDER_ID', 'desc': '예약·예약 해제·사용·복원이면 필수 (CK).'}, 'ORDER_ITEM_ID', 'CLAIM_ID', 'BEFORE_MEMBER_ID', ref('BATCH_RUN_ID', '배치 실행 식별 번호', 'Batch Run Identifier'), fk('PROCESSED_BY_ADMIN_USER_ID', '처리 관리자 식별 번호', 'Processed By Administrator Identifier', 'SYS_ADMIN_USER', 'Y', desc='관리자 회수면 필수 (CK).')])],
 [_ck(X, 'ROW_VERSION', '발급 ⇔ 행 버전 0. 행 버전은 0 이상', "(COUPON_EVENT_TYPE_CD = 'ISSUED') = (AFTER_MEMBER_COUPON_ROW_VER = 0)"),
  _ck(X, 'TRANSITION', '사건마다 이전·다음 상태의 짝이 정해져 있음 (PM-180 A)', '(CASE COUPON_EVENT_TYPE_CD ' + ' '.join(f"WHEN '{e}' THEN {b if ' ' in b else f'BEFORE_STATUS_CD IS NOT NULL AND BEFORE_STATUS_CD = {chr(39)}{b}{chr(39)}'} AND AFTER_STATUS_CD {a}" for e, b, a in _TR) + ' ELSE FALSE END) IS TRUE'),
  _ck(X, 'REASON', '예약 해제·복원·회수는 정해진 사유 필수, 그 밖은 NULL (PM-180 A)',
      "(CASE COUPON_EVENT_TYPE_CD WHEN 'RESERVATION_RELEASED' THEN COUPON_EVENT_REASON_CD IN ('PAYMENT_EXPIRED', 'PAYMENT_FAILED', 'CANCELED_BEFORE_PAYMENT') WHEN 'RESTORED' THEN COUPON_EVENT_REASON_CD IN ('ORDER_CANCELED', 'ORDER_RETURNED') WHEN 'REVOKED' THEN COUPON_EVENT_REASON_CD IN ('MERGE_LIMIT', 'POLICY_STOPPED', 'ADMIN_REVOKED') ELSE COUPON_EVENT_REASON_CD IS NULL END) IS TRUE"),
  _ck(X, 'ORDER', '예약·예약 해제·사용·복원이면 주문 ID 필수 (PM-12 A)', "COUPON_EVENT_TYPE_CD NOT IN ('RESERVED', 'RESERVATION_RELEASED', 'USED', 'RESTORED') OR ORDER_ID IS NOT NULL"),
  _ck(X, 'MEMBER_MERGED', '병합 이동 ⇔ 이동 전 회원 ID (PM-14 A)', "(COUPON_EVENT_TYPE_CD = 'MEMBER_MERGED') = (BEFORE_MEMBER_ID IS NOT NULL)"),
  _ck(X, 'ADMIN_REVOKED', '관리자 회수면 처리 관리자 필수', "COUPON_EVENT_REASON_CD IS NULL OR COUPON_EVENT_REASON_CD <> 'ADMIN_REVOKED' OR PROCESSED_BY_ADMIN_USER_ID IS NOT NULL")],
 [_ix(X, 'COUPON_ROW_VERSION', 'MEMBER_COUPON_ID, AFTER_MEMBER_COUPON_ROW_VER', '(FK 겸용)', True), _ix(X, 'ORDER_ID', 'ORDER_ID', '(값 참조)'), _ix(X, 'CLAIM_ID', 'CLAIM_ID', '(값 참조)'), _ix(X, 'BATCH_RUN_ID', 'BATCH_RUN_ID', '(값 참조)'), _ix(X, 'PROCESSED_BY_ADMIN_USER_ID', 'PROCESSED_BY_ADMIN_USER_ID', '(FK)')])

# ---------------------------------------------------------------- 12. 실적 변경 기록 25 (신설)
X = SC = 'PRM_DISCOUNT_POLICY_DAILY_STAT_CHANGE'
_SK = 'DISCOUNT_POLICY_DAILY_STAT_CHANGE_ID'
_apply(X, 25, 'PM-175 A, PM-177 A, PM-186 A', [
 ('식별', [(_SK, '실적 변경 기록 고유 식별 번호', 'Discount Policy Daily Statistics Change Unique Identifier', ID, 'N', '', 'PK', ''), fk('DISCOUNT_POLICY_ID', '할인 정책 식별 번호', 'Discount Policy Identifier', R, desc='적용 규칙 행을 가리킨다.'), ('STAT_DT', '집계 일자', 'Statistics Date', 'DATE', 'N', '', '', '사건이 일어난 날. 오래된 날짜도 된다.'),
         _tx('CHANGE_EVENT_KEY_VAL', '변경 사건 키', 'Change Event Key Value', 100, '회원 ID, 회원 쿠폰 ID, 발급 키를 쓰지 않는다. 탈퇴한 회원을 거꾸로 찾지 못하게 하기 위해서다. 예: `ORDER:1001:11`, `COUPON_HIST:9001`.', 'N')]),
 ('변경', [cd('CHANGE_SOURCE_TYPE_CD', '변경 원천 유형 코드', 'Change Source Type Code', desc='주문 할인, 취소·반품 환원, 적립, 사은품, 예산 사건, 쿠폰 사건, 실적 정정.'), ref('SOURCE_ROW_ID', '원천 행 식별 번호', 'Source Row Identifier', desc='쿠폰 사건과 실적 정정은 NULL (CK).'), cd('STAT_APPLY_METHOD_CD', '실적 반영 방법 코드', 'Statistics Apply Method Code', desc='재계산, 증감.'),
         cd('STAT_METRIC_CD', '실적 지표 코드', 'Statistics Metric Code', 'Y', '증감이면 필수. 값은 일별 실적의 칸 이름과 같다.', ck='CK (값 목록), CK (테이블 수준)'), amt('METRIC_DELTA_VAL', '지표 증감 값', 'Metric Delta Value', '증감이면 필수이고 0이 아니다. 쿠폰 사건은 양수 (CK).', 'Y', '', 'CK (테이블 수준)')]),
 ('처리', [_d(cd('PROCESS_STATUS_CD', '처리 상태 코드', 'Process Status Code', desc='대기, 반영, 실패. "처리 중"은 두지 않는다.'), "'PENDING'"), ts('APPLIED_AT', '반영 일시', 'Applied At', '', ck='CK (테이블 수준)'), ref('BATCH_RUN_ID', '반영 배치 실행 식별 번호', 'Batch Run Identifier'), qty('ATTEMPT_CNT', '시도 횟수', 'Attempt Count', ''), ts('NEXT_ATTEMPT_AT', '다음 시도 일시', 'Next Attempt At', '실패로 끝나면 NULL (CK).', ck='CK (테이블 수준)'),
         cd('FAILURE_REASON_CD', '실패 사유 코드', 'Failure Reason Code', 'Y', '원천 불완전, 지표 음수, 원천 없음, 그 밖의 오류.', ck='CK (값 목록), CK (테이블 수준)'), _tx('ERROR_DESC', '오류 요약', 'Error Description', 334, '오류 코드와 가린 문구만. SQL과 인자 값은 적지 않는다.')]),
 ('정정', [('SOURCE_STAT_CHANGE_ID', '정정 대상 변경 기록 식별 번호', 'Source Statistics Change Identifier', ID, 'Y', '', '복합 FK', '정정만. 같은 정책·같은 날짜의 기록만 가리킨다.'), fk('PROCESSED_BY_ADMIN_USER_ID', '정정 관리자 식별 번호', 'Processed By Administrator Identifier', 'SYS_ADMIN_USER', 'Y', 'CK (테이블 수준)'), _tx('CORRECTION_REASON_DESC', '정정 사유', 'Correction Reason Description', 334, '이름이나 연락처를 적지 않는다.', 'Y', 'CK (테이블 수준)')])],
 [_ck(X, 'METHOD', '재계산이면 지표·증감 NULL, 증감이면 둘 다 필수이고 0이 아님. 증감은 쿠폰 사건과 실적 정정만 (PM-177 A)',
      "(STAT_APPLY_METHOD_CD = 'RECALCULATE' AND STAT_METRIC_CD IS NULL AND METRIC_DELTA_VAL IS NULL AND CHANGE_SOURCE_TYPE_CD NOT IN ('COUPON_EVENT', 'STAT_CORRECTION')) OR (STAT_APPLY_METHOD_CD = 'DELTA' AND STAT_METRIC_CD IS NOT NULL AND METRIC_DELTA_VAL IS NOT NULL AND METRIC_DELTA_VAL <> 0 AND CHANGE_SOURCE_TYPE_CD IN ('COUPON_EVENT', 'STAT_CORRECTION'))"),
  _ck(X, 'COUPON_EVENT', '쿠폰 사건이면 쿠폰 장수 지표 5개 중 하나이고 증감은 양수', "CHANGE_SOURCE_TYPE_CD <> 'COUPON_EVENT' OR (METRIC_DELTA_VAL IS NOT NULL AND METRIC_DELTA_VAL > 0 AND STAT_METRIC_CD IS NOT NULL AND STAT_METRIC_CD IN ('ISSUED_COUPON_CNT', 'USED_COUPON_CNT', 'RESTORED_COUPON_CNT', 'EXPIRED_COUPON_CNT', 'REVOKED_COUPON_CNT'))"),
  _ck(X, 'SOURCE_ROW', '쿠폰 사건과 실적 정정이면 원천 행 ID NULL', "CHANGE_SOURCE_TYPE_CD NOT IN ('COUPON_EVENT', 'STAT_CORRECTION') OR SOURCE_ROW_ID IS NULL"),
  _ck(X, 'CORRECTION', '실적 정정 ⇔ 정정 관리자와 정정 사유. 정정 대상은 정정만', "(CHANGE_SOURCE_TYPE_CD = 'STAT_CORRECTION') = (PROCESSED_BY_ADMIN_USER_ID IS NOT NULL) AND (PROCESSED_BY_ADMIN_USER_ID IS NULL) = (CORRECTION_REASON_DESC IS NULL) AND (SOURCE_STAT_CHANGE_ID IS NULL OR CHANGE_SOURCE_TYPE_CD = 'STAT_CORRECTION')"),
  _ck(X, 'STATUS', '대기면 반영 칸 NULL, 반영이면 반영 일시와 배치 실행 필수, 실패면 사유 필수이고 다음 시도 NULL',
      "(PROCESS_STATUS_CD = 'PENDING' AND APPLIED_AT IS NULL AND BATCH_RUN_ID IS NULL) OR (PROCESS_STATUS_CD = 'APPLIED' AND APPLIED_AT IS NOT NULL AND BATCH_RUN_ID IS NOT NULL AND FAILURE_REASON_CD IS NULL) OR (PROCESS_STATUS_CD = 'FAILED' AND APPLIED_AT IS NULL AND BATCH_RUN_ID IS NULL AND FAILURE_REASON_CD IS NOT NULL "
      "AND NEXT_ATTEMPT_AT IS NULL)"),
  _ck(X, 'ACTOR', '생성·수정 행위자 유형은 `SYSTEM`, `BATCH`, `ADMIN`만. 회원을 거꾸로 찾지 못하게 함 (PM-186 A)', "CREATED_BY_TYPE_CD IN ('SYSTEM', 'BATCH', 'ADMIN') AND (UPDATED_BY_TYPE_CD IS NULL OR UPDATED_BY_TYPE_CD IN ('SYSTEM', 'BATCH', 'ADMIN'))")],
 [_ix(X, 'EVENT_KEY', 'CHANGE_EVENT_KEY_VAL', '(같은 사건을 한 번만)', True), _ix(X, 'SOURCE_TARGET', f'{_SK}, DISCOUNT_POLICY_ID, STAT_DT', '(정정 대상 복합 FK의 대상)', True), _cfk(X, 'SOURCE_CHANGE', 'SOURCE_STAT_CHANGE_ID, DISCOUNT_POLICY_ID, STAT_DT', SC, f'{_SK}, DISCOUNT_POLICY_ID, STAT_DT', '(자기 참조)'),
  _ix(X, 'SOURCE_CHANGE', 'SOURCE_STAT_CHANGE_ID, DISCOUNT_POLICY_ID, STAT_DT', '(복합 FK)'), _ix(X, 'PENDING', f'PROCESS_STATUS_CD, NEXT_ATTEMPT_AT, {_SK}', '(집계 대기)'), _ix(X, 'POLICY_DATE', 'DISCOUNT_POLICY_ID, STAT_DT, PROCESS_STATUS_CD', '(날짜별 대기 확인)'), _ix(X, 'PROCESSED_BY', 'PROCESSED_BY_ADMIN_USER_ID', '(FK)'),
  _app('쿠폰 장수 5개 = 반영된 증감 합계. 마감 전 날짜의 나머지 지표 = 원본 재계산 값', 'BATCH')],
 ko='할인 정책 일별 실적 변경 기록', en='Discount Policy Daily Statistics Change', pk=f'대리 PK `{_SK}` `AUTO_INCREMENT`', delete='재계산 기록은 반영 뒤 90일 [제안]. 쿠폰 사건과 정정은 일별 실적과 같이 남긴다 (PM-186 A)', keep='재계산 90일 [제안], 증감은 일별 실적과 같이',
 desc='일별 실적을 다시 계산하거나 더하라는 기록 (PM-175 A). 업무 데이터를 바꾸는 트랜잭션이 함께 넣어, 늦게 커밋된 변경도 집계에서 빠지지 않는다. 예: 쿠폰 1장 사용 → 사용 장수 +1 기록 1행, 주문 할인 → 그 날짜 재계산 기록 1행.')

TABLE_GROUPS = [('할인 정책', ['PRM_CAMPAIGN', P, R, TG, 'PRM_DISCOUNT_POLICY_APPROVAL_HIST']), ('예산·실적', [L, 'PRM_DISCOUNT_POLICY_DAILY_STAT', SC]), ('쿠폰팩', [K, KI]), ('회원 쿠폰', [MC, 'PRM_MEMBER_COUPON_HIST'])]
PHASE = {t['t']: '2차' for t in T}

# ---------------------------------------------------------------- 공통코드. 확정 문서는 한글 이름과 개수를 정했다. 영문 값과, 문서에 목록이 없는 반려 사유는 새로 지은 것이다 [제안]
def _v(s): return [(a.strip(), b.strip(), c.strip(), '', i) for i, (a, b, c) in enumerate((x.split('|') for x in s.split(';')), 1)]
CODES.update({
 'CAMPAIGN_TYPE_CD': _v('SEASON_SALE|시즌 세일|Season Sale;NEW_ARRIVAL|신상품 출시|New Arrival;BRAND|브랜드|Brand;ANNIVERSARY|기념일|Anniversary;CUSTOMER_RETENTION|고객관리|Customer Retention;STOCK_CLEARANCE|재고 소진|Stock Clearance'),
 'CAMPAIGN_STATUS_CD': _v('PLANNING|기획 중|Planning;CONFIRMED|확정|Confirmed;CLOSED|종료|Closed;CANCELED|취소|Canceled'),
 'BUDGET_EVENT_TYPE_CD': _v('RESERVED|예약|Reserved;REJECTED|거절|Rejected;SETTLED|확정|Settled;RELEASED|해제|Released;RESTORED|환원|Restored;ACCRUED|적립|Accrued;ACCRUAL_REVERSED|적립 취소|Accrual Reversed;ADJUSTED|정정|Adjusted'),
 'BUDGET_EVENT_REASON_CD': _v('PAYMENT_EXPIRED|결제 기한 경과|Payment Expired;PAYMENT_FAILED|결제 최종 실패|Payment Failed;CANCELED_BEFORE_PAYMENT|결제 전 취소|Canceled Before Payment;BUDGET_SHORTAGE|예산 부족|Budget Shortage;ORDER_CANCELED|취소|Order Canceled;ORDER_RETURNED|반품|Order Returned;ADMIN_ADJUSTMENT|관리자 정정|Administrator Adjustment'),
 'APPROVAL_REQUEST_TYPE_CD': _v('INITIAL_START|최초 시작|Initial Start;CHANGE_BEFORE_START|시작 전 변경|Change Before Start;CHANGE_AFTER_START|시작 뒤 변경|Change After Start'),
 'APPROVAL_TRIGGER_CD': _v('RATE_EXCEEDED|할인율 초과|Rate Exceeded;COST_EXCEEDED|비용 초과|Cost Exceeded;COST_NOT_CALCULABLE|비용 계산 불가|Cost Not Calculable;RATE_COST_EXCEEDED|할인율·비용 초과|Rate and Cost Exceeded;RATE_EXCEEDED_COST_NOT_CALCULABLE|할인율 초과·비용 계산 불가|Rate Exceeded and Cost Not Calculable'),
 'REJECTION_REASON_CD': _v('DISCOUNT_TOO_HIGH|할인 과다|Discount Too High;COST_TOO_HIGH|비용 과다|Cost Too High;TARGET_INAPPROPRIATE|대상 부적절|Target Inappropriate;INSUFFICIENT_BASIS|근거 부족|Insufficient Basis;OTHER|기타|Other'),
 'DISCOUNT_COST_BASIS_CD': _v('BUDGET_AMOUNT|예산 금액|Budget Amount;ISSUE_LIMIT|발급 한도|Issue Limit;NO_ISSUE_LIMIT|계산 불가 (발급 한도 없음)|No Issue Limit;NO_MAX_DISCOUNT|계산 불가 (최대 할인액 없음)|No Maximum Discount;NO_BUDGET|계산 불가 (예산 없는 쿠폰 외 할인)|No Budget'),
 'EXCLUSION_REASON_CD': _v('NEW_ARRIVAL|신상품|New Arrival;LIMITED_EDITION|한정판|Limited Edition;ALREADY_DISCOUNTED|이미 특가|Already Discounted;LOW_MARGIN|마진 부족|Low Margin;BRAND_REQUEST|브랜드 요청|Brand Request;OTHER|기타|Other'),
 'COUPON_PACK_TYPE_CD': _v('GRADE_MONTHLY|등급 월|Grade Monthly;JOIN|가입|Join;FIRST_PURCHASE|첫 구매|First Purchase'),
 'COUPON_EVENT_REASON_CD': _v('PAYMENT_EXPIRED|결제 기한 경과|Payment Expired;PAYMENT_FAILED|결제 최종 실패|Payment Failed;CANCELED_BEFORE_PAYMENT|결제 전 취소|Canceled Before Payment;ORDER_CANCELED|주문 취소|Order Canceled;ORDER_RETURNED|반품|Order Returned;MERGE_LIMIT|병합 한도|Merge Limit Exceeded;POLICY_STOPPED|정책 중지|Policy Stopped;ADMIN_REVOKED|관리자 회수|Administrator Revoked'),
 'CHANGE_SOURCE_TYPE_CD': _v('ORDER_DISCOUNT|주문 할인|Order Discount;ORDER_RESTORE|취소·반품 환원|Order Restore;POINT_ACCRUAL|적립|Point Accrual;FREEBIE|사은품|Free Gift;BUDGET_EVENT|예산 사건|Budget Event;COUPON_EVENT|쿠폰 사건|Coupon Event;STAT_CORRECTION|실적 정정|Statistics Correction'),
 'STAT_APPLY_METHOD_CD': _v('RECALCULATE|재계산|Recalculate;DELTA|증감|Delta'),
 'STAT_METRIC_CD': [(a, b, c, '', i) for i, (a, b, c) in enumerate(_STAT, 1)],
 'PROCESS_STATUS_CD': _v('PENDING|대기|Pending;APPLIED|반영|Applied;FAILED|실패|Failed'),
 'FAILURE_REASON_CD': _v('SOURCE_INCOMPLETE|원천 불완전|Source Incomplete;NEGATIVE_METRIC|지표 음수|Negative Metric;SOURCE_NOT_FOUND|원천 없음|Source Not Found;OTHER_ERROR|그 밖의 오류|Other Error')})
CODES['APPROVAL_STATUS_CD'] = CODES['APPROVAL_STATUS_CD'] + [('REVOKED', '요청 회수', 'Revoked', '요청한 관리자가 거둠 (PM-168 A)', 4)]
CODES['STOP_REASON_CD'] = [v for v in CODES['STOP_REASON_CD'] if v[0] != 'BUDGET_EXCEEDED']   # PM-164 A
CODES['TARGET_TYPE_CD'] = CODES['TARGET_TYPE_CD'] + [('STYLE_COLOR', '스타일 컬러', 'Style Color', '`STYLE_COLOR_ID` (PM-169 A)', 6), ('BUNDLE_GROUP', '구성 그룹 정의', 'Bundle Group', '함께 구매 묶음의 정의 행 (PM-172 A)', 7)]
CODES_BY_TABLE = {(K, 'STOP_REASON_CD'): _v('PREPARING|사용 시작 전|Preparing;REPLACED|다른 팩으로 교체|Replaced;OPERATION_ENDED|운영 종료|Operation Ended;INPUT_ERROR|입력 오류|Input Error;OTHER|기타|Other'),
                  (KI, 'STOP_REASON_CD'): _v('INPUT_ERROR|입력 오류|Input Error;POLICY_STOPPED|정책 중지|Policy Stopped;BUDGET|예산|Budget;OTHER|기타|Other')}
GROUP_BY_TABLE = {(K, 'STOP_REASON_CD'): ('COUPON_PACK_STOP_REASON', '쿠폰팩 사용 중지 사유', 'Coupon Pack Stop Reason'), (KI, 'STOP_REASON_CD'): ('COUPON_PACK_ITEM_STOP_REASON', '쿠폰팩 구성 중지 사유', 'Coupon Pack Item Stop Reason')}

# ---------------------------------------------------------------- 답을 기다리는 이름과 타입
if P2_ROW_VER_BIGINT:
    for _t in T: _t['cols'] = [(g, [c[:3] + ('BIGINT',) + c[4:] if c[0].endswith('ROW_VER') else c for c in cs]) for g, cs in _t['cols']]
if P2_NEW_NAMES:
    import re as _re
    def _rn(x, t=None):
        if isinstance(x, str):
            for a, b in P2_RENAME.items(): x = _re.sub(rf'(?<![A-Z0-9]){a}(?![A-Z0-9_])', b, x)   # 제약 이름 뒤쪽에 든 것도 바꾼다
            return x
        if isinstance(x, (list, tuple)): return type(x)(_rn(y) for y in x)
        if isinstance(x, dict): return {_rn(k): _rn(v) for k, v in x.items()}
        return x
    for _t in T: _t.pop('cols0', None); _t.update(_rn(dict(_t)))
    P2_SQL = _rn(P2_SQL); CODES = _rn(CODES)
for _t in T: _t.pop('cols0', None)

# 코드 값이 칸보다 길면 저장할 때 1406으로 거절된다 (2026-12-25 결재 필요 사유 33자가 30자 칸에 있던 것을 23번이 찾음)
for _t in T:
    for _, _cs in _t['cols']:
        for _c in _cs:
            if _c[3].startswith('VARCHAR(') and _c[0] in CODES:
                _long = [v[0] for v in CODES[_c[0]] if len(v[0]) > int(_c[3][8:-1])]
                assert not _long, (_t['t'], _c[0], _c[3], _long)
