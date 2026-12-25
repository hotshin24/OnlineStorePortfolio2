# 회원 개인 설정 확정 설계 38칸 (C-326 A, 사용자 승인 2026-12-25 11:01, 원문 docs/db/2차재설계/확정설계_회원.md). data.py 끝에서 phase3.py 다음에 실행한다. 17번
# 승인 조건: 칸마다 목적과 쓰기 시작하는 때를 적는다. 쓰지 않는 칸은 NULL이나 정해진 기본값만 둔다. 카드번호와 인증정보 원문은 넣지 않는다.
# 뺀 칸 2개: 연속 결제 실패 횟수와 최근 결제 실패 일시 (결제 실패는 결제 표에서 센다). 더한 칸 3개: 결제 비밀번호 변경 일시, 환불 계좌 변경 일시, 행 버전.
_BY2 = {t['t']: t for t in T}
X = 'MBR_MEMBER_SETTING'
SETTING_REMOVED = [c for c in _BY2[X]['cols'] if c[0] in ('CONSECUTIVE_PAYMENT_FAIL_CNT', 'LAST_PAYMENT_FAILED_AT')]; assert len(SETTING_REMOVED) == 2
_BY2[X]['cols'] = [('CONSECUTIVE_PAYMENT_PIN_FAILURE_CNT',) + c[1:] if c[0] == 'PAYMENT_PIN_FAIL_CNT' else c for c in _BY2[X]['cols'] if c not in SETTING_REMOVED]   # 이름 NS-124 A
_PIN, _CR, _RA, _BODY, _ON = '원클릭 결제를 열 때', '현금영수증을 열 때', '예치금 출금을 열 때', '체형 저장 기능을 열 때', '표를 만들 때'
def _s(n, why, when, **k): return dict(n=n, desc=f'{why} 쓰기 시작: {when}.', **k)
_p2(X, 38, 'C-326 A', [
 ('식별', [_s('MEMBER_ID', '누구의 설정인지. 회원 1명에 1행 (C-168 C).', _ON)]),
 ('결제 비밀번호', [_s('PAYMENT_PIN_HASH', '원클릭 결제 때 본인 확인. Argon2id 결과 문자열만 넣고 6자리 원문은 어디에도 남기지 않는다 (CK, 41-1 D). 탈퇴 신청 즉시 NULL (47-2 B).', _PIN, cons='CK (테이블 수준)'),
   _ts2('PAYMENT_PIN_CHANGED_AT', '결제 비밀번호 변경 일시', 'Payment PIN Changed At', f'바꾼 직후의 부정 사용을 찾는다. 해시와 함께 있거나 함께 NULL (CK). 쓰기 시작: {_PIN}.', ck='CK (테이블 수준)'),
   _s('CONSECUTIVE_PAYMENT_PIN_FAILURE_CNT', '연속으로 틀린 횟수. 5회면 잠금 (41-2 A), 성공하면 0. 로그인 실패 횟수와 이름을 맞췄다 (NS-124 A).', _PIN, en='Consecutive Payment PIN Failure Count'),
   _s('PAYMENT_PIN_LOCKED_AT', '잠긴 때. NULL이면 잠기지 않음. 본인인증으로만 푼다.', _PIN, cons='CK (테이블 수준)')]),
 ('결제 기본값', [_s('LAST_SAVED_PAYMENT_METHOD_ID', '다음 결제 때 먼저 고를 카드. 카드번호가 아니라 저장 결제수단 행의 번호다. 그 행을 지우면 DB가 NULL로 바꾼다. 그 회원의 결제수단인지는 앱 검사 + 매일 검증 (C-67 A).', _PIN, cons='FK → `MBR_SAVED_PAYMENT_METHOD`'),
   _s('CASH_RECEIPT_PURPOSE_CD', '현금영수증 용도를 다시 입력하지 않게 (44-1 D). 용도, 유형, 번호는 셋 다 있거나 셋 다 NULL (CK).', _CR),
   _s('CASH_RECEIPT_IDENTIFIER_TYPE_CD', typ='VARCHAR(30)', why='아래 번호가 휴대폰, 현금영수증 전용 카드, 사업자번호 중 무엇인지.', when=_CR),
   _s('CASH_RECEIPT_IDENTIFIER_NUMBER_ENC', '위 번호의 암호문 (25-1 B). 신용카드와 체크카드 번호는 받지 않는다. 앱이 유형마다 형식을 검사한다.', _CR, cons='CK (테이블 수준)')]),
 ('환불 계좌', [_s('REFUND_BANK_CD', '예치금 출금과 계좌 환불을 보낼 은행. 공통코드 은행 그룹의 값. 은행, 번호, 예금주, 변경 일시는 넷 다 있거나 넷 다 NULL (CK).', _RA, typ='VARCHAR(20)', cons='CK (테이블 수준)'),
   _s('REFUND_ACCOUNT_NUMBER_ENC', '보낼 계좌번호의 암호문. 원문은 두지 않는다.', _RA, cons='CK (테이블 수준)'), _s('REFUND_ACCOUNT_HOLDER_NM', '본인 계좌인지 확인하는 예금주 이름 (평문, C-72).', _RA, cons='CK (테이블 수준)'),
   _ts2('REFUND_ACCOUNT_CHANGED_AT', '환불 계좌 변경 일시', 'Refund Account Changed At', f'계정을 빼앗아 계좌를 바꾸고 바로 출금하는 것을 찾는다. 쓰기 시작: {_RA}.', ck='CK (테이블 수준)'),
   _s('REFUND_ACCOUNT_VERIFIED_AT', '1원 인증을 마친 때 (43-2 C). 인증번호는 여기에 두지 않는다. 계좌를 바꾸면 비운다.', _RA, cons='CK (테이블 수준)'),
   _s('REFUND_ACCOUNT_VERIFICATION_RESULT_CD', typ='VARCHAR(30)', why='보내도 되는 계좌인지. 계좌를 바꾸면 비운다. 개명하면 재인증 필요로 바꾸고 앞선 인증 일시는 남긴다 (C-17).', when=_RA)]),
 ('알림·개인화 설정', [_s('RESTOCK_NOTIFICATION_YN', '재입고 알림을 신청한 회원에게 보내기 직전에 확인한다. 정보성 (18-2).', _ON), _s('LAUNCH_NOTIFICATION_YN', '발매 알림을 신청한 회원에게 보내기 직전에 확인한다. 꺼져 있어도 신청은 남긴다 (C-250 A).', _ON),
   _s('REVIEW_REQUEST_NOTIFICATION_YN', '켠 회원에게만 상품평 작성 요청을 보낸다. 적립과 혜택 문구는 넣지 않는다 (C-282 A).', _ON + '. 보내는 작업은 상품평을 열 때', ko='상품평 작성 요청 알림 수신 여부'),
   _s('POINT_EXPIRATION_NOTIFICATION_YN', '적립금이 사라지기 전에 안내를 받을지.', '적립금 소멸 안내를 열 때'), _s('GRADE_CHANGE_NOTIFICATION_YN', '등급이 바뀔 때 안내를 받을지.', '등급 월 배치를 열 때'),
   _s('PRICE_DROP_NOTIFICATION_YN', '찜한 상품의 가격이 내리면 받을지. 광고라서 이 값과 광고 수신 동의가 둘 다 Y일 때만 보낸다 (18-2).', '찜 가격 인하 알림을 열 때', ko='찜 상품 가격 인하 알림 수신 여부'),
   _s('PERSONALIZATION_REJECTED_YN', 'Y면 취향 추론과 개인화 정렬에서 뺀다 (38-10-2).', '개인화 추천을 열 때')]),
 ('체형', [_s('HEIGHT_CM_VAL', '사이즈 추천에 쓰는 키. 체형 동의가 있을 때만 넣고, 거두면 NULL (24-7 C).', _BODY), _s('WEIGHT_KG_VAL', '사이즈 추천에 쓰는 몸무게. 체형 동의가 있을 때만 넣고, 거두면 NULL.', _BODY),
   _s('BODY_REVIEW_DISCLOSURE_CD', '상품평에 체형을 어떻게 보일지 (24-8 B). 체형이 없으면 쓰이지 않는다.', '상품평에 체형을 보일 때', ko='상품평 체형 공개 범위 코드'),
   *[_s(f'USUAL_{k}_SIZE_CD', f'사이즈 추천에 쓰는 평소 {w} 사이즈. 공통코드 {g} 사이즈 그룹에서 회원이 고를 수 있는 값만 (앱 검사, R-7 C). 체형 동의를 거두면 NULL.', _BODY) for k, w, g in (('TOP', '상의', '상의'), ('BOTTOM', '하의', '하의'), ('WAIST', '허리', '허리'), ('SHOE', '신발', '신발'))],
   *[_s(f'{k}_SIZE_ADJUSTMENT_VAL', f'{w} 사이즈 피드백으로 계산한 보정. -1이면 한 사이즈 작게, 0이면 보정 없음 (24-11-3). 체형 동의를 거두면 0.', '사이즈 추천을 열 때') for k, w in (('TOP', '상의'), ('BOTTOM', '하의'))]]),
 ('운영', [('ROW_VER', '행 버전', 'Row Version', 'BIGINT', 'N', '0', 'CK (>= 0)', f'두 화면에서 함께 고칠 때 나중 저장이 앞의 것을 덮지 않게 한다. 쓰기 시작: {_ON}.')])],
 [_ck2(X, 'PAYMENT_PIN_HASH', '결제 비밀번호는 Argon2id 해시만. 6자리 원문이 저장되는 것을 막음 (C-326 A 조건)', "PAYMENT_PIN_HASH IS NULL OR REGEXP_LIKE(PAYMENT_PIN_HASH, '^[$]argon2id[$]', 'c')"),
  _ck2(X, 'PAYMENT_PIN', '해시와 변경 일시는 함께 있거나 함께 NULL. 해시가 없으면 실패 횟수 0, 잠금 일시 NULL', "(PAYMENT_PIN_HASH IS NULL) = (PAYMENT_PIN_CHANGED_AT IS NULL) AND (PAYMENT_PIN_HASH IS NOT NULL OR (CONSECUTIVE_PAYMENT_PIN_FAILURE_CNT = 0 AND PAYMENT_PIN_LOCKED_AT IS NULL))"),
  _ck2(X, 'CASH_RECEIPT', '현금영수증 용도, 유형, 번호는 셋 다 있거나 셋 다 NULL', "(CASH_RECEIPT_PURPOSE_CD IS NULL) = (CASH_RECEIPT_IDENTIFIER_TYPE_CD IS NULL) AND (CASH_RECEIPT_PURPOSE_CD IS NULL) = (CASH_RECEIPT_IDENTIFIER_NUMBER_ENC IS NULL)"),
  _ck2(X, 'REFUND_ACCOUNT', '환불 계좌의 은행, 번호, 예금주, 변경 일시는 넷 다 있거나 넷 다 NULL. 계좌가 없으면 인증 결과와 인증 일시도 NULL', "(REFUND_BANK_CD IS NULL) = (REFUND_ACCOUNT_NUMBER_ENC IS NULL) AND (REFUND_BANK_CD IS NULL) = (REFUND_ACCOUNT_HOLDER_NM IS NULL) AND (REFUND_BANK_CD IS NULL) = (REFUND_ACCOUNT_CHANGED_AT IS NULL) AND (REFUND_BANK_CD IS NOT NULL OR (REFUND_ACCOUNT_VERIFICATION_RESULT_CD IS NULL AND REFUND_ACCOUNT_VERIFIED_AT IS NULL))"),
  _ck2(X, 'REFUND_ACCOUNT_VERIFIED', '인증 성공이면 인증 일시가 있고 계좌 변경 일시 이후. 결과가 없거나 실패면 인증 일시 NULL. 재인증 필요는 앞선 인증 일시를 남김',
       "(CASE WHEN REFUND_ACCOUNT_VERIFICATION_RESULT_CD = 'VERIFIED' THEN REFUND_ACCOUNT_VERIFIED_AT IS NOT NULL AND REFUND_ACCOUNT_CHANGED_AT IS NOT NULL AND REFUND_ACCOUNT_VERIFIED_AT >= REFUND_ACCOUNT_CHANGED_AT WHEN REFUND_ACCOUNT_VERIFICATION_RESULT_CD = 'REVERIFICATION_REQUIRED' THEN TRUE ELSE REFUND_ACCOUNT_VERIFIED_AT IS NULL END) IS TRUE")],
 [_ix2(X, 'LAST_SAVED_PAYMENT_METHOD_ID', 'LAST_SAVED_PAYMENT_METHOD_ID', '(FK, 저장 결제수단을 지울 때)')],
 '회원 1명에 1행인 개인 설정. 결제 비밀번호와 결제 기본값, 환불 계좌, 알림 수신, 체형을 둔다 (C-168 C, C-326 A). 표는 한 번에 만들지만 기능을 열기 전의 칸은 NULL이나 정해진 기본값만 두고, 칸마다 쓰기 시작하는 때를 설명에 적었다. '
 '카드번호와 인증정보 원문은 두지 않는다. 가입할 때 함께 만들고 탈퇴가 확정되면 지운다. 읽는 쪽은 행이 없으면 만들고 읽는다.')
