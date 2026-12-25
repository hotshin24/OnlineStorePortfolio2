# 회원 취향 점수 21칸과 개인화 켬·초기화 (C-404 조건부 B 11:57, 화면 12:13, 취향연동 12:20, 사용자 승인 2026-12-25). setting.py 다음에 실행한다. 9번
# 개인 설정의 "개인화 거부 여부"를 "개인화를 켠 때"로 바꾸는 것은 C-407의 답을 기다린다. 규칙은 docs/db/3차재설계/취향_확정표_2026-12-25.md
_BY2 = {t['t']: t for t in T}
X = 'MBR_PREFERENCE'
_BY2[X]['ko'], _BY2[X]['en'] = '회원 취향 (직접 고른 관심과 구매로 계산한 점수)', 'Member Preference (Selected Interest and Purchase-Based Score)'
_p2(X, 21, 'C-404 B', [
 ('식별', ['PREFERENCE_ID', {'n': 'MEMBER_ID', 'cons': 'FK → `MBR_MEMBER`'}]),
 ('대상', [{'n': 'PREFERENCE_DIMENSION_CD', 'cons': 'CK (값 목록)', 'desc': '상품 분류, 컬러 계열. 소재는 원단 표를 열 때 더한다. 가격대, 사이즈, 성별은 몸이나 형편을 짐작하게 되어 두지 않는다 (C-404 B 조건).'},
   {'n': 'TARGET_CD', 'cons': '', 'desc': '컬러 계열이면 공통코드 `COLOR_FAMILY`의 값. 분류면 NULL (CK).'},
   {'n': 'CATEGORY_ID', 'cons': 'FK → `PRD_CATEGORY`', 'desc': '분류면 필수. 구매로 계산한 것은 중분류(예: 니트), 직접 고른 것은 회원이 고른 분류. 사용 중지된 분류는 새로 고를 수 없고, 있던 행은 추천에 쓰지 않는다 (C-251 A).'},
   {'n': 'PREFERENCE_SOURCE_CD', 'cons': 'CK (값 목록)', 'desc': '직접 고름, 구매로 계산. 둘은 따로 저장하고 함께 보인다. 본 상품, 찾은 말, 찜, 장바구니, AI와 나눈 말은 쓰지 않는다 (C-404 B 조건).'}]),
 ('점수와 근거', [{'n': 'PREFERENCE_SCORE_VAL', 'cons': 'CK (0~100)', 'desc': '직접 고른 것은 정책값 `PREFERENCE_SELECTED_SCORE`(80). 계산한 것은 0에서 100 사이. 순서를 정하는 데만 쓰고 가격, 할인, 쿠폰, 배송비를 정하는 코드는 읽지 않는다.'},
   _tx2('SCORE_RULE_VER', '점수 규칙 버전', 'Score Rule Version', 30, '계산한 행만. 정책값 `PREFERENCE_RULE_VER`의 사본. 규칙이나 기준값이 바뀌면 올라가고, 다음 계산에서 모두 새 버전이 된다. 예: 1.'),
   {'n': 'LAST_CALCULATED_AT', 'null': 'Y', 'dflt': '', 'desc': '계산한 행만. 화면의 "Updated on …".'},
   _ts2('CALCULATION_BASE_FROM_AT', '계산에 넣은 구매의 시작 일시', 'Calculation Base From At', '계산한 행만. 최근 12개월과 "처음부터 다시"를 누른 때 가운데 늦은 것. 이보다 앞선 구매는 넣지 않았다는 근거.'),
   ('PURCHASE_ORDER_CNT', '계산에 넣은 주문 수', 'Purchase Order Count', 'INT', 'N', '0', 'CK (>= 0)', '구매 확정한 주문 가운데 이 대상의 상품이 하나라도 남은 주문의 수. 화면의 "4 orders".'),
   ('RETURN_EXCLUDED_ORDER_CNT', '반품으로 뺀 주문 수', 'Return Excluded Order Count', 'INT', 'N', '0', 'CK (>= 0)', '고객이 마음을 바꿔 모두 돌려보내 없던 일로 친 주문의 수. 점수를 깎지 않는다. 불량이나 오배송으로 돌려보낸 것은 산 것으로 센다.'),
   _ts2('FIRST_PURCHASED_AT', '첫 구매 확정 일시', 'First Purchased At', '계산에 넣은 것 가운데 처음. "Based on 3 purchases since Jun 2026".'), _ts2('LAST_PURCHASED_AT', '마지막 구매 확정 일시', 'Last Purchased At', '계산에 넣은 것 가운데 마지막.')]),
 ('직접 고름', [_ts2('SELECTED_AT', '직접 고른 일시', 'Selected At', '직접 고른 행만. 개인화를 끄거나 처음부터 다시 해도 이 행은 남는다.')])],
 [_ck2(X, 'TARGET', '분류면 분류 번호만, 컬러 계열이면 코드만', "(PREFERENCE_DIMENSION_CD = 'CATEGORY') = (CATEGORY_ID IS NOT NULL) AND (CATEGORY_ID IS NULL) = (TARGET_CD IS NOT NULL)"),
  _ck2(X, 'SOURCE', '직접 고른 행은 고른 일시만 있고 근거가 없음. 계산한 행은 규칙 버전, 계산 일시, 시작 일시, 첫·마지막 구매가 모두 있고 주문이 1건 이상',
       "(CASE PREFERENCE_SOURCE_CD WHEN 'EXPLICIT' THEN SELECTED_AT IS NOT NULL AND SCORE_RULE_VER IS NULL AND LAST_CALCULATED_AT IS NULL AND CALCULATION_BASE_FROM_AT IS NULL AND PURCHASE_ORDER_CNT = 0 AND RETURN_EXCLUDED_ORDER_CNT = 0 AND FIRST_PURCHASED_AT IS NULL AND LAST_PURCHASED_AT IS NULL "
       "ELSE SELECTED_AT IS NULL AND SCORE_RULE_VER IS NOT NULL AND LAST_CALCULATED_AT IS NOT NULL AND CALCULATION_BASE_FROM_AT IS NOT NULL AND PURCHASE_ORDER_CNT >= 1 AND FIRST_PURCHASED_AT IS NOT NULL AND LAST_PURCHASED_AT IS NOT NULL END) IS TRUE"),
  _ck2(X, 'PURCHASE_PERIOD', '시작 일시 ≤ 첫 구매 ≤ 마지막 구매 ≤ 계산 일시', 'FIRST_PURCHASED_AT IS NULL OR (CALCULATION_BASE_FROM_AT <= FIRST_PURCHASED_AT AND FIRST_PURCHASED_AT <= LAST_PURCHASED_AT AND LAST_PURCHASED_AT <= LAST_CALCULATED_AT)')],
 [_ix2(X, 'MEMBER_TARGET', "MEMBER_ID, PREFERENCE_DIMENSION_CD, (COALESCE(TARGET_CD, '')), (COALESCE(CATEGORY_ID, 0)), PREFERENCE_SOURCE_CD", '(회원의 한 대상에 출처마다 하나)', True), _ix2(X, 'CATEGORY_ID', 'CATEGORY_ID', '(FK)')],
 '회원이 직접 고른 관심과, 개인화를 켠 회원의 구매로 계산한 점수. 점수는 밤마다 구매 이력에서 처음부터 다시 계산하므로 앞의 점수에 더하거나 빼지 않는다 (C-404 B). 상품을 보이는 순서에만 쓰고 AI 업체에 보내지 않는다. '
 '예: 회원 1, 니트, 66.67점, 12개월 안의 주문 4건.')
_BY2[X].update(delete='물리 삭제. 개인화를 끄거나 처음부터 다시 하면 계산한 행을 바로 지운다. 탈퇴가 확정되면 모두 지운다 (C-242 A)', keep='개인화를 켠 동안')
CODES['PREFERENCE_DIMENSION_CD'] = [('CATEGORY', '상품 분류', 'Category', '`CATEGORY_ID` 사용', 1), ('COLOR_FAMILY', '컬러 계열', 'Color Family', '`TARGET_CD` = 공통코드 `COLOR_FAMILY`', 2)]
CODES['PREFERENCE_SOURCE_CD'] = [('EXPLICIT', '직접 고름', 'Explicit', '', 1), ('INFERRED', '구매로 계산', 'Inferred', '', 2)]
X = 'MBR_MEMBER_SETTING'
SETTING_REMOVED_C407 = [c for c in _BY2[X]['cols'] if c[0] == 'PERSONALIZATION_REJECTED_YN']; assert len(SETTING_REMOVED_C407) == 1
_i = _BY2[X]['cols'].index(SETTING_REMOVED_C407[0])
_BY2[X]['cols'][_i:_i + 1] = [
 _ts2('PERSONALIZATION_ENABLED_AT', '개인화를 켠 일시', 'Personalization Enabled At', 'NULL이면 꺼짐이고 처음 값이다 (IM-1572 A). 켜고 거둔 이력은 동의 기록 `MBR_CONSENT`(항목 `PURCHASE_PERSONALIZATION`)에 한 번에 한 줄씩 남고, 이 칸은 같은 트랜잭션에서 맞추는 지금 값이다 (C-407 A 조건). 켠 회원만 구매로 점수를 계산한다. 끄면 NULL로 바꾸고 같은 트랜잭션에서 계산한 점수를 지운다. 쓰기 시작: 취향 점수를 열 때.'),
 _ts2('PREFERENCE_RESET_AT', '취향 점수 초기화 일시', 'Preference Reset At', '"처음부터 다시"를 누른 마지막 때. 누를 때마다의 이력은 데이터 변경 로그에 남는다 (C-407 A 조건). 이보다 앞선 구매는 다시 켜도 계산에 넣지 않는다. 쓰기 시작: 취향 점수를 열 때.')]
