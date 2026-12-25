# 회원 태그 (C-401 A와 조건, 사용자 승인 2026-12-25 11:33). data.py 끝에서 preference.py 다음에 실행한다 (9번)
# 초안에서 뺀 칸과 까닭은 docs/db/3차재설계/태그검색_확정표_2026-12-25.md
X = 'MBR_TAG'
_p2(X, 19, 'C-401 A (사용자 승인 2026-12-25 11:33)', [
 ('식별', ['TAG_ID', 'TAG_CD', 'TAG_NM', _cd2('TAG_TYPE_CD', '태그 유형 코드', 'Tag Type Code', '구매 관심, 응대, 행사 참여. 응대 태그는 상담과 배송에서만 보고 기획전과 쿠폰의 대상으로 쓰지 못한다. 건강, 종교, 형편, 가족처럼 민감한 것을 나누는 유형은 두지 않는다 (C-401 조건).'), {'n': 'TAG_DESC', 'null': 'N', 'desc': '무엇에 쓰는 태그이고 누구에게 붙이는지. 회원이 물으면 그대로 답할 수 있게 적는다.'}]),
 ('부여 기준', [_cd2('TAG_ASSIGNMENT_METHOD_CD', '태그 부여 방식 코드', 'Tag Assignment Method Code', '손으로, 조건으로. 하나의 태그에 섞지 않는다. 그래서 작업이 사람이 붙인 것을 떼는 일이 없다.', d="'MANUAL'"),
   ('ASSIGNMENT_RULE_JSON', '자동 부여 조건', 'Assignment Rule JSON', 'JSON', 'Y', '', '', '`{"days":365,"categoryPath":"OUTER","orderCnt":3}`. 쓸 수 있는 재료는 구매 확정한 주문의 분류, 브랜드, 시즌, 기간, 주문 수뿐이다(앱 검사). 쓴 금액, 사이즈, 성별, 나이, 주소, 상담 내용, 반품 횟수는 재료로 쓰지 못한다.'),
   ('ASSIGNMENT_RULE_VER', '부여 조건 버전', 'Assignment Rule Version', 'INT', 'N', '0', 'CK (>= 0)', '조건을 고칠 때마다 1 오른다. 회원 태그 행이 붙을 때의 값을 적는다. 앞의 조건과 고친 관리자는 데이터 변경 로그에 남는다.'),
   ('DEFAULT_VALID_DAY_CNT', '기본 유효 일수', 'Default Valid Day Count', 'INT', 'Y', '', 'CK (>= 1)', '붙은 뒤 며칠 두는지. NULL이면 기한 없음. 행사 태그는 필수 (CK).')]),
 ('운영', [_ad2('RESPONSIBLE_ADMIN_USER_ID', '담당 관리자 식별 번호', 'Responsible Administrator Identifier', '기준이 이상할 때 물어볼 사람.'), 'USE_YN', _tx2('STOP_REASON_CN', '사용 중지 사유', 'Stop Reason Content', 167, '사용 N이면 필수 (CK). 멈추면 새로 붙지 않고, 기획전과 쿠폰의 대상 판단에서도 바로 빠진다.'), _RV2])],
 [_ck2(X, 'ASSIGNMENT_RULE', '조건 방식 ⇔ 조건 있음, 버전 1 이상 ⇔ 구매 관심 유형. 구매 관심은 손으로 붙이지 못한다 (C-408 A 조건)', "(TAG_ASSIGNMENT_METHOD_CD = 'RULE') = (ASSIGNMENT_RULE_JSON IS NOT NULL) AND (TAG_ASSIGNMENT_METHOD_CD = 'RULE') = (ASSIGNMENT_RULE_VER >= 1) AND (TAG_ASSIGNMENT_METHOD_CD = 'RULE') = (TAG_TYPE_CD = 'PURCHASE_INTEREST')"),
  _ck2(X, 'CAMPAIGN_VALID', '행사 태그는 기본 유효 일수 필수', "TAG_TYPE_CD <> 'CAMPAIGN' OR DEFAULT_VALID_DAY_CNT IS NOT NULL"),
  _ck2(X, 'STOP_REASON', '사용 여부 N ⇔ 중지 사유 있음', "(USE_YN = 'N') = (STOP_REASON_CN IS NOT NULL)")],
 [_ix2(X, 'TAG_CD', 'TAG_CD', '(재사용 금지)', True), _ix2(X, 'RESPONSIBLE_ADMIN_USER_ID', 'RESPONSIBLE_ADMIN_USER_ID', '(FK)')],
 '회원을 나누는 태그의 이름과 붙이는 기준 (C-401 A). 구매로 붙는 태그는 개인화를 켠 회원에게만 붙고, 거두면 바로 떨어진다 (C-408 A). 손으로 붙이거나, 정한 조건으로 매일 붙인다. 기획전을 보일 회원을 고르는 데 쓰고 가격을 다르게 하는 데는 쓰지 않는다. 불리한 대우를 하려고 나누지 않는다. 예: 아우터 관심, 최근 365일 아우터 주문 3건, 조건 버전 2.')
X = 'MBR_MEMBER_TAG'
_p2(X, 22, 'C-401 A (사용자 승인 2026-12-25 11:33)', [
 ('식별', [('MEMBER_TAG_ID', '회원 태그 부여 고유 식별 번호', 'Member Tag Assignment Unique Identifier', ID, 'N', '', 'PK', '떼었다가 다시 붙이면 새 행이다.'), {'n': 'MEMBER_ID', 'cons': 'FK → `MBR_MEMBER`'}, {'n': 'TAG_ID', 'cons': 'FK → `MBR_TAG`'}]),
 ('부여', [_cd2('TAG_ASSIGNMENT_METHOD_CD', '태그 부여 방식 코드', 'Tag Assignment Method Code', '손으로, 조건으로. 붙일 때 태그의 값을 옮긴다. 붙은 회원이 있는 태그의 방식은 바꾸지 못한다 (앱 검사).'), _ts2('ASSIGNED_AT', '부여 일시', 'Assigned At', '언제부터 대상이었는지 답한다.', 'N'), _ad2('ASSIGNED_BY_ADMIN_USER_ID', '부여 관리자 식별 번호', 'Assigned By Administrator Identifier', '손으로 붙였으면 필수 (CK).'),
   _tx2('ASSIGNMENT_REASON_CN', '부여 사유', 'Assignment Reason Content', 167, '손으로 붙였으면 필수 (CK). 민감한 것을 적지 않는다. 예: 수선 문의가 잦아 전담 상담 요청.'),
   ('ASSIGNMENT_RULE_VER', '적용한 부여 조건 버전', 'Applied Assignment Rule Version', 'INT', 'Y', '', 'CK (>= 1)', '조건으로 붙었으면 필수 (CK).'), ('ASSIGNMENT_BASIS_JSON', '부여 근거 값', 'Assignment Basis JSON', 'JSON', 'Y', '', '', '`{"orderCnt":3,"from":"2025-12-25"}`. 회원이 "왜 저에게?"라고 물으면 답할 근거. 이름, 연락처, 주문 번호는 넣지 않는다.'),
   ('ASSIGNMENT_BATCH_RUN_ID', '부여 배치 실행 식별 번호', 'Assignment Batch Run Identifier', ID, 'Y', '', '', '값 참조. 잘못 돈 작업이 붙인 것만 되돌린다.'), _ts2('LAST_RULE_MATCHED_AT', '마지막 조건 일치 일시', 'Last Rule Matched At', '밤 작업이 다시 보아 아직 맞은 마지막 때. 맞지 않으면 그날 뗀다.'), _ts2('VALID_UNTIL_AT', '유효 종료 일시', 'Valid Until At', '붙을 때 기본 유효 일수로 적는다. 읽는 곳도 이 시각을 보므로 작업이 늦어도 쓰이지 않는다.')]),
 ('해제', [_ts2('RELEASED_AT', '해제 일시', 'Released At', 'NULL이면 붙어 있다. 떼어도 행을 남기고 1년 뒤에 지운다.'), _cd2('TAG_RELEASE_REASON_CD', '태그 해제 사유 코드', 'Tag Release Reason Code', '왜 뗐는지. 해제하면 필수 (CK).', 'Y'), _ad2('RELEASED_BY_ADMIN_USER_ID', '해제 관리자 식별 번호', 'Released By Administrator Identifier', '손으로 뗐으면 필수 (CK).'),
   ('RELEASE_BATCH_RUN_ID', '해제 배치 실행 식별 번호', 'Release Batch Run Identifier', ID, 'Y', '', '', '값 참조. 잘못 돈 작업이 뗀 것을 찾는다.')])],
 [_ck2(X, 'ASSIGNMENT', '손으로 ⇔ 관리자와 사유 있음. 조건으로 ⇔ 조건 버전과 근거 있음', "(CASE TAG_ASSIGNMENT_METHOD_CD WHEN 'MANUAL' THEN ASSIGNED_BY_ADMIN_USER_ID IS NOT NULL AND ASSIGNMENT_REASON_CN IS NOT NULL AND ASSIGNMENT_RULE_VER IS NULL AND ASSIGNMENT_BASIS_JSON IS NULL AND ASSIGNMENT_BATCH_RUN_ID IS NULL ELSE ASSIGNED_BY_ADMIN_USER_ID IS NULL AND ASSIGNMENT_RULE_VER IS NOT NULL AND ASSIGNMENT_BASIS_JSON IS NOT NULL END) IS TRUE"),
  _ck2(X, 'RELEASE', '해제 일시 ⇔ 해제 사유. 관리자가 뗐을 때만 해제 관리자. 해제와 유효 종료는 부여 이후', "(RELEASED_AT IS NULL) = (TAG_RELEASE_REASON_CD IS NULL) AND (RELEASED_BY_ADMIN_USER_ID IS NOT NULL) = (COALESCE(TAG_RELEASE_REASON_CD, '') = 'ADMIN') AND (RELEASED_AT IS NULL OR RELEASED_AT >= ASSIGNED_AT) AND (VALID_UNTIL_AT IS NULL OR VALID_UNTIL_AT > ASSIGNED_AT)")],
 [_ix2(X, 'OPEN', 'MEMBER_ID, TAG_ID, (CASE WHEN RELEASED_AT IS NULL THEN 1 END)', '(함수 UK, 회원과 태그마다 붙어 있는 것 하나)', True), _ix2(X, 'TAG_OPEN', 'TAG_ID, RELEASED_AT, MEMBER_ID', '(FK, 태그가 붙은 회원 고르기와 세기)'), _ix2(X, 'VALID_UNTIL_AT', 'VALID_UNTIL_AT', '(기한 지난 것 떼기)'), _ix2(X, 'RELEASED_AT', 'RELEASED_AT', '(1년 지난 것 지우기)'),
  _ix2(X, 'ASSIGNED_BY_ADMIN_USER_ID', 'ASSIGNED_BY_ADMIN_USER_ID', '(FK)'), _ix2(X, 'RELEASED_BY_ADMIN_USER_ID', 'RELEASED_BY_ADMIN_USER_ID', '(FK)')],
 '회원에게 태그를 붙인 일 1번 = 1행 (C-401 A). 떼도 지우지 않고 까닭과 때를 적어, 지난달 기획전이 왜 이 회원에게 보였는지 답한다. 탈퇴가 확정되면 바로 지운다. 예: 회원 1, 아우터 관심, 조건 버전 2, 주문 3건, 12월 25일 밤에 붙음.')
_BY2[X].update(pk='대리 PK `AUTO_INCREMENT` (다시 붙이면 새 행이라 복합 PK를 바꿈)', delete='뗀 뒤 1년이 지나면 매일 작업이 나눠서 지운다. 탈퇴가 확정되면 바로 (28-4)', keep='뗀 뒤 1년')
CODES['TAG_TYPE_CD'] = [('PURCHASE_INTEREST', '구매 관심', 'Purchase Interest', '산 것으로 본 관심. 조건으로만 붙고 개인화를 켠 회원에게만 (C-408 A)', 1), ('SERVICE', '응대', 'Service', '상담과 배송에서만 본다. 전시·쿠폰 대상이 될 수 없다', 2), ('CAMPAIGN', '행사 참여', 'Campaign', '유효 일수 필수', 3)]
CODES['TAG_ASSIGNMENT_METHOD_CD'] = [('MANUAL', '손으로', 'Manual', '', 1), ('RULE', '조건으로', 'Rule', '매일 밤', 2)]
CODES['TAG_RELEASE_REASON_CD'] = [('CONDITION_UNMET', '조건에서 벗어남', 'Condition Unmet', '', 1), ('EXPIRED', '기한 지남', 'Expired', '', 2), ('ADMIN', '관리자가 뗌', 'Admin', '관리자 필수', 3), ('TAG_STOPPED', '태그 사용 중지', 'Tag Stopped', '', 4), ('RULE_CHANGED', '조건 바뀜', 'Rule Changed', '새 조건에 맞지 않음', 5), ('ACCOUNT_MERGED', '계정 합침', 'Account Merged', '남는 계정에 이미 있음', 6), ('PERSONALIZATION_OFF', '개인화 끔', 'Personalization Off', '회원이 거두는 트랜잭션에서 바로 (C-408 A)', 7)]
