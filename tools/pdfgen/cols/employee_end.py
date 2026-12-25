# 임직원 자격 종료 27칸 (회원 C-351 A, 이름 NS-132 A, 사용자 승인 2026-12-25 15:13). preference.py 다음에 실행한다. 15번
# 원문은 docs/db/2차구현/질문_임직원자격종료_C-351.md, 타입과 규칙은 docs/db/2차재설계/확정설계_회원.md 맨 끝.
X = 'MBR_EMPLOYEE_ELIGIBILITY_TERMINATION'
T.append(dict(t=X, ko='임직원 자격 종료', en='Employee Eligibility Termination', cols=[], idx=[], check=[], basis='C-333 A, C-335 조건부 A', pk='대리 PK `AUTO_INCREMENT`', cache='-', part='없음',
 desc='', delete='회원의 임직원 연간 할인 한도 행과 같은 때 지운다. 법률·세무 확인 뒤 확정한다', keep='연간 할인 한도 행과 같음 [확인 필요]'))
_BY2 = {t['t']: t for t in T}
_ct = lambda p, ko, en, desc: (p, ko, en, 'INT', 'N', '0', 'CK (>= 0)', desc)
_p2(X, 27, 'C-351 A, NS-132 A', [
 ('식별·상태', [('EMPLOYEE_ELIGIBILITY_TERMINATION_ID', '임직원 자격 종료 식별 번호', 'Employee Eligibility Termination Identifier', ID, 'N', '', 'PK', ''),
   ('MEMBER_ID', '회원 식별 번호', 'Member Identifier', ID, 'N', '', 'FK → `MBR_MEMBER`', ''),
   _cd2('TERMINATION_REASON_CD', '종료 사유 코드', 'Termination Reason Code', '정상 만료, 퇴사, 거짓 인증, 강제 취소.', ck='CK (값 목록), CK (테이블 수준)'),
   _cd2('TERMINATION_STATUS_CD', '종료 상태 코드', 'Termination Status Code', '확인 중이면 새 임직원 할인만 막고 이미 한 거래는 바꾸지 않는다. 끝남이 되어야 자격이 끝난다.', n=20, ck='CK (값 목록), CK (테이블 수준)')]),
 ('끝난 자격의 사본', [_ts2('EMPLOYEE_VERIFIED_AT', '임직원 인증 일시', 'Employee Verified At', '끝나기 전 자격의 사본. 자격 표에서는 지워진다.', 'N'),
   ('EMPLOYEE_REVERIFICATION_DUE_DT', '임직원 재인증 기한', 'Employee Reverification Due Date', 'DATE', 'N', '', '', '끝나기 전 자격의 사본.'),
   ('EMPLOYEE_ANNUAL_DISCOUNT_LIMIT_ID', '임직원 연간 할인 한도 식별 번호', 'Employee Annual Discount Limit Identifier', ID, 'Y', '', 'FK → `MBR_EMPLOYEE_ANNUAL_DISCOUNT_LIMIT`', '그해의 한도. 한도 행이 없으면 비운다.')]),
 ('까닭과 근거', [_tx2('TERMINATION_REASON_CN', '종료 사유 내용', 'Termination Reason Content', 334, '정상 만료가 아니면 필수.', ck='CK (테이블 수준)'),
   _tx2('EVIDENCE_CN', '근거 내용', 'Evidence Content', 334, '무엇으로 확인했는지. 거짓 인증과 강제 취소는 필수. 파일과 다른 사람의 개인정보는 받지 않는다.', ck='CK (테이블 수준)'),
   _ts2('DISCOUNT_BLOCKED_AT', '할인 차단 일시', 'Discount Blocked At', '확인을 시작한 때. 바로 끝났으면 끝난 때.', 'N')]),
 ('요청과 결정', [_ad2('REQUESTED_BY_ADMIN_USER_ID', '요청 관리자 식별 번호', 'Requested By Administrator Identifier', '정상 만료만 비운다.', 'CK (테이블 수준)'), _ts2('REQUESTED_AT', '요청 일시', 'Requested At', ck='CK (테이블 수준)'),
   _ad2('DECIDED_BY_ADMIN_USER_ID', '결정 관리자 식별 번호', 'Decided By Administrator Identifier', '올린 관리자와 달라야 한다.', 'CK (테이블 수준)'), _ts2('DECIDED_AT', '결정 일시', 'Decided At', ck='CK (테이블 수준)'),
   _tx2('DECISION_REASON_CN', '결정 사유 내용', 'Decision Reason Content', 334, '받아들이지 않으면 필수.', ck='CK (테이블 수준)'), _ts2('TERMINATED_AT', '자격 종료 일시', 'Terminated At', '끝남일 때만.', ck='CK (테이블 수준)')]),
 ('끝낼 때의 주문', [_ct('PAYMENT_PENDING_ORDER_CNT', '결제 대기 주문 수', 'Payment Pending Order Count', '만료시킨 주문.'), _ct('HELD_ORDER_CNT', '보류한 주문 수', 'Held Order Count', '결제했지만 보내지 않아 `EMPLOYEE_ELIGIBILITY_REVIEW`로 보류한 주문.'),
   _ct('SHIPPED_ORDER_CNT', '출고된 주문 수', 'Shipped Order Count', '기록만 한다. 돌려받는다는 뜻이 아니다.'), _am2('SHIPPED_DISCOUNT_AMT', '출고된 주문의 임직원 할인 금액', 'Shipped Order Employee Discount Amount', '기록만 한다.')]),
 ('버전', [_RV2])],
 [_ck2(X, 'STATUS', '정상 만료와 퇴사는 끝남만 된다. 확인을 거치는 것은 거짓 인증과 강제 취소뿐', "TERMINATION_REASON_CD NOT IN ('EXPIRED', 'RESIGNED') OR TERMINATION_STATUS_CD = 'TERMINATED'"),
  _ck2(X, 'REQUESTER', '정상 만료 ⇔ 요청 관리자 NULL. 요청 관리자와 요청 일시는 짝', "(TERMINATION_REASON_CD = 'EXPIRED') = (REQUESTED_BY_ADMIN_USER_ID IS NULL) AND (REQUESTED_BY_ADMIN_USER_ID IS NULL) = (REQUESTED_AT IS NULL)"),
  _ck2(X, 'DECIDER', '거짓 인증·강제 취소이고 확인 중이 아님 ⇔ 결정 관리자 NOT NULL. 결정 관리자와 결정 일시는 짝이고, 요청 관리자와 다르며, 결정은 요청보다 앞설 수 없음 (올린 사람과 정한 사람을 나눔)',
       "(TERMINATION_REASON_CD IN ('FALSE_VERIFICATION', 'ADMIN_REVOKED') AND TERMINATION_STATUS_CD <> 'REVIEWING') = (DECIDED_BY_ADMIN_USER_ID IS NOT NULL) AND (DECIDED_BY_ADMIN_USER_ID IS NULL) = (DECIDED_AT IS NULL) "
       "AND (DECIDED_BY_ADMIN_USER_ID IS NULL OR (REQUESTED_BY_ADMIN_USER_ID IS NOT NULL AND REQUESTED_AT IS NOT NULL AND DECIDED_BY_ADMIN_USER_ID <> REQUESTED_BY_ADMIN_USER_ID AND DECIDED_AT >= REQUESTED_AT))"),
  _ck2(X, 'REASON', '정상 만료가 아니면 사유, 거짓 인증·강제 취소면 근거, 받아들이지 않으면 결정 사유가 있음. 빈칸만은 안 됨',
       "(TERMINATION_REASON_CD = 'EXPIRED' OR COALESCE(TRIM(TERMINATION_REASON_CN), '') <> '') AND (TERMINATION_REASON_CD NOT IN ('FALSE_VERIFICATION', 'ADMIN_REVOKED') OR COALESCE(TRIM(EVIDENCE_CN), '') <> '') AND (TERMINATION_STATUS_CD <> 'REJECTED' OR COALESCE(TRIM(DECISION_REASON_CN), '') <> '')"),
  _ck2(X, 'TERMINATED_AT', '끝남 ⇔ 자격 종료 일시 NOT NULL. 종료는 할인 차단과 결정보다 앞설 수 없음', "(TERMINATION_STATUS_CD = 'TERMINATED') = (TERMINATED_AT IS NOT NULL) AND (TERMINATED_AT IS NULL OR (TERMINATED_AT >= DISCOUNT_BLOCKED_AT AND (DECIDED_AT IS NULL OR TERMINATED_AT >= DECIDED_AT)))"),
  _ck2(X, 'ORDER_IMPACT', '확인 중이거나 받아들이지 않았으면 주문 수와 금액이 모두 0 (확정 전에는 이미 한 거래를 바꾸지 않음)', "TERMINATION_STATUS_CD = 'TERMINATED' OR (PAYMENT_PENDING_ORDER_CNT = 0 AND HELD_ORDER_CNT = 0 AND SHIPPED_ORDER_CNT = 0 AND SHIPPED_DISCOUNT_AMT = 0)")],
 [_ix2(X, 'REVIEWING_MEMBER_ID', "(CASE WHEN TERMINATION_STATUS_CD = 'REVIEWING' THEN MEMBER_ID END)", '(함수 인덱스: 한 회원의 확인은 한 번에 하나)', True),
  _ix2(X, 'MEMBER_ID', 'MEMBER_ID', '(FK, 회원의 종료 이력)'), _ix2(X, 'EMPLOYEE_ANNUAL_DISCOUNT_LIMIT_ID', 'EMPLOYEE_ANNUAL_DISCOUNT_LIMIT_ID', '(FK)'),
  _ix2(X, 'REQUESTED_BY_ADMIN_USER_ID', 'REQUESTED_BY_ADMIN_USER_ID', '(FK)'), _ix2(X, 'DECIDED_BY_ADMIN_USER_ID', 'DECIDED_BY_ADMIN_USER_ID', '(FK)'),
  _app2('회원 행을 배타로 잠근 뒤 확인을 시작하고 정한다. 새 임직원 할인은 `REVIEWING` 행이 없을 때만 준다. 확인 중에는 다시 인증을 받지 않는다'), _app2('한도 행은 같은 회원의 것이다')],
 '임직원 자격을 끝낸 일과 끝낼지 확인하는 일마다 1행 (C-351 A). 의심과 확정을 나눈다: 확인 중에는 새 임직원 할인만 막고, 다른 관리자가 정해야 자격이 끝난다. 끝나기 전과 뒤의 상태는 범용 상태 이력에 남긴다. '
 '예: 정하늘이 거짓 인증을 올리고 박서준이 근거를 보고 받아들이면, 그때 자격이 끝나고 결제한 주문 2건이 보류된다.')
CODES['TERMINATION_REASON_CD'] = [('EXPIRED', '정상 만료', 'Expired', '재인증 기한이 지남. 배치가 끝낸다', 1), ('RESIGNED', '퇴사', 'Resigned', '최고 관리자가 바로 끝낸다 (C-333 A)', 2),
                                  ('FALSE_VERIFICATION', '거짓 인증', 'False Verification', '다른 관리자의 승인이 필요', 3), ('ADMIN_REVOKED', '강제 취소', 'Administrator Revoked', '다른 관리자의 승인이 필요', 4)]
CODES['TERMINATION_STATUS_CD'] = [('REVIEWING', '확인 중', 'Reviewing', '새 임직원 할인만 막음', 1), ('TERMINATED', '끝남', 'Terminated', '자격이 끝남', 2), ('REJECTED', '받아들이지 않음', 'Rejected', '할인이 다시 열림', 3)]
CODES['CONSENT_ITEM_CD'] = CODES['CONSENT_ITEM_CD'] + [('EMPLOYEE_RESALE_RESTRICTION', '본인 사용·재판매 제한', 'Employee Resale Restriction', '임직원 할인을 받을 때만 묻는다. 문구의 기간이 정해지기 전에는 켜지 않는다 (C-336 조건부 A, NS-132 A)', len(CODES['CONSENT_ITEM_CD']) + 1)]
