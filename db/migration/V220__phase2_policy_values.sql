-- V220__phase2_policy_values.sql: 2차 기능이 읽는 기준값 28개
-- tools/pdfgen/common/sysvals_p2.py가 단일 출처에서 만든다. 손으로 고치지 않는다.
-- 근거: 공통코드 CM-58 A (2026-12-25 12:08 승인), 장바구니 줄 수는 주문 OC-369 A

SET NAMES utf8mb4;

-- ORDER_POLICY 12개
INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(102343, 1544, 'ORDER_POLICY', 'CART_MEMBER_MAX_ROWS', '회원 장바구니 행 수 상한', 'Member Cart Max Rows', '애플리케이션이 담을 때 검사. (2-5 A, OC-369 A).', 30, 'Y', '50', 'COUNT', 'INTEGER', NULL, NULL, 'SYSTEM', 'FLYWAY:V220'),
(102344, 1544, 'ORDER_POLICY', 'CART_GUEST_MAX_ROWS', '비회원 키당 장바구니 행 수 상한', 'Guest Cart Max Rows', '회원과 따로. (OC-40 A, OC-369 A).', 40, 'Y', '50', 'COUNT', 'INTEGER', NULL, NULL, 'SYSTEM', 'FLYWAY:V220'),
(102359, 1544, 'ORDER_POLICY', 'GIFT_ADDRESS_INPUT_DAYS', '선물 배송지 입력 기한 일수', 'Gift Address Input Days', '결제 완료 일시 + 이 값. (OC-113 A, CM-58 A).', 210, 'Y', '7', 'DAY', 'INTEGER', '3', '14', 'SYSTEM', 'FLYWAY:V220'),
(102360, 1544, 'ORDER_POLICY', 'GIFT_LINK_MAX_SEND', '선물 링크 최대 발송 횟수', 'Gift Link Max Sends', '처음 발송 포함. (OC-112 A, CM-58 A).', 220, 'Y', '5', 'COUNT', 'INTEGER', '1', '10', 'SYSTEM', 'FLYWAY:V220'),
(102361, 1544, 'ORDER_POLICY', 'GIFT_LINK_MIN_INTERVAL', '선물 링크 다시 보내기 최소 간격', 'Gift Link Min Resend Interval', 'OC-112 A, CM-58 A', 230, 'Y', '10', 'MINUTE', 'INTEGER', '1', '60', 'SYSTEM', 'FLYWAY:V220'),
(102362, 1544, 'ORDER_POLICY', 'GUEST_LOOKUP_LOCK_COUNT', '비회원 조회 잠금 실패 횟수', 'Guest Lookup Lock Failure Count', 'OC-23 A, CM-58 A', 240, 'Y', '5', 'COUNT', 'INTEGER', '3', '10', 'SYSTEM', 'FLYWAY:V220'),
(102363, 1544, 'ORDER_POLICY', 'GUEST_LOOKUP_LOCK_PERIOD', '비회원 조회 잠금 시간', 'Guest Lookup Lock Period', 'OC-23 A, CM-58 A', 250, 'Y', '30', 'MINUTE', 'INTEGER', '10', '1440', 'SYSTEM', 'FLYWAY:V220'),
(102364, 1544, 'ORDER_POLICY', 'GUEST_LOOKUP_FAIL_RESET', '비회원 조회 실패 횟수 초기화 시간', 'Guest Lookup Failure Reset', 'OC-86 A, CM-58 A', 260, 'Y', '1440', 'MINUTE', 'INTEGER', '60', '10080', 'SYSTEM', 'FLYWAY:V220'),
(102365, 1544, 'ORDER_POLICY', 'GUEST_LOOKUP_IP_FAIL_LIMIT', 'IP별 조회 실패 허용 횟수', 'Guest Lookup IP Failure Limit', '판정에 쓴 값은 시도 로그에 사본 (OC-188 A) (OC-87 B, CM-58 A).', 270, 'Y', '20', 'COUNT', 'INTEGER', '10', '100', 'SYSTEM', 'FLYWAY:V220'),
(102366, 1544, 'ORDER_POLICY', 'GUEST_LOOKUP_IP_WINDOW', 'IP 실패 집계 시간', 'Guest Lookup IP Window', 'OC-87 B, CM-58 A', 280, 'Y', '60', 'MINUTE', 'INTEGER', '10', '1440', 'SYSTEM', 'FLYWAY:V220'),
(102367, 1544, 'ORDER_POLICY', 'GUEST_LOOKUP_IP_BLOCK_PERIOD', 'IP 차단 시간', 'Guest Lookup IP Block Period', 'OC-176 A, OC-177 A, CM-58 A', 290, 'Y', '60', 'MINUTE', 'INTEGER', '10', '1440', 'SYSTEM', 'FLYWAY:V220'),
(102368, 1544, 'ORDER_POLICY', 'GUEST_LOOKUP_CAPTCHA_COUNT', '자동 입력 방지 확인 요구 실패 횟수', 'Guest Lookup CAPTCHA Failure Count', 'OC-185 A, CM-58 A', 300, 'Y', '3', 'COUNT', 'INTEGER', '1', '10', 'SYSTEM', 'FLYWAY:V220');

-- PAYMENT_POLICY 3개
INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(102375, 1545, 'PAYMENT_POLICY', 'ADDITIONAL_PAYMENT_TIMEOUT', '추가 결제 미완료 만료 시간', 'Additional Payment Timeout', '추가 결제는 클레임과 함께 2차. (PYC-17 B, CM-58 A).', 50, 'Y', '72', 'HOUR', 'INTEGER', '24', '168', 'SYSTEM', 'FLYWAY:V220'),
(102389, 1545, 'PAYMENT_POLICY', 'PAYOUT_TRANSFER_RETRY_MAX', '예치금 출금 이체 재시도 횟수', 'Deposit Withdrawal Transfer Retry Max', '은행이 그런 거래가 없다고 최종 확인한 때만 같은 중복 방지 키로 다시 보낸다. 결과를 모르는 동안에는 보내지 않는다. (PYC-95 A, CM-58 A).', 210, 'Y', '3', 'COUNT', 'INTEGER', '0', '5', 'SYSTEM', 'FLYWAY:V220'),
(102397, 1545, 'PAYMENT_POLICY', 'RECON_UNRESOLVED_ALERT_DAYS', '미해결 불일치 알림 일수', 'Unresolved Mismatch Alert Days', '7-3 B, CM-58 A', 290, 'Y', '3', 'DAY', 'INTEGER', '1', '14', 'SYSTEM', 'FLYWAY:V220');

-- DELIVERY_POLICY 1개
INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(102408, 1546, 'DELIVERY_POLICY', 'WAYBILL_LOCK_WAIT_SECONDS', '송장번호 이름 잠금 대기 시간', 'Waybill Number Named Lock Wait', 'GET_LOCK 대기. (DC-158 A, CM-30 A, CM-58 A).', 100, 'Y', '5', 'SECOND', 'INTEGER', '1', '30', 'SYSTEM', 'FLYWAY:V220');

-- STOCK_POLICY 2개
INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(102416, 1547, 'STOCK_POLICY', 'STALE_HOLD_DAYS', '오래된 보류 일수', 'Stale Hold Days', '해제 예정일이 없는 보류 건. (IC-56 A, CM-29 A, CM-58 A).', 80, 'Y', '30', 'DAY', 'INTEGER', '7', '180', 'SYSTEM', 'FLYWAY:V220'),
(102420, 1547, 'STOCK_POLICY', 'INBOUND_MOVE_CONSENT_DUE', '입고 차수 이동 동의 응답 기한', 'Inbound Plan Move Consent Due', '입고 차수 이동은 2차. (IC-293 A, CM-58 A).', 120, 'Y', '3', 'DAY', 'INTEGER', '1', '14', 'SYSTEM', 'FLYWAY:V220');

-- MEMBER_POLICY 2개
INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(100520, 1055, 'MEMBER_POLICY', 'RETURN_ABUSE_RATE', '반품 남용 검토 반품률', 'Return Abuse Review Rate', '고객 귀책이 확인된 반품만 센다. 화면에 표시만 하고 자동으로 제재하지 않는다 (CM-58 A) ().', 80, 'Y', '50', 'PERCENT', 'DECIMAL', '20', '100', 'SYSTEM', 'FLYWAY:V220'),
(102982, 1055, 'MEMBER_POLICY', 'UNSUBSCRIBE_LINK_VALID_PERIOD', '수신거부 링크 유효 기간', 'Unsubscribe Link Valid Period', '광고 메시지의 로그인 없는 수신거부 링크(서명 토큰)를 받는 기간. 지난 뒤에도 로그인 없이 거부할 수 있는 다른 길을 둔다 (C-268 A, CM-58 A, 2차) ().', 210, 'Y', '90', 'DAY', 'INTEGER', '30', '365', 'SYSTEM', 'FLYWAY:V220');

-- SYSTEM_POLICY 6개
INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(102648, 1602, 'SYSTEM_POLICY', 'VERIFICATION_VALID_PERIOD_REFUND_ACCOUNT_ONE_WON', '인증번호 유효 시간 (환불 계좌 1원 인증)', 'Verification Expiry (Refund Account One-Won)', '발급 일시 + 이 값 = 만료 일시. 허용 범위 3 ~ 30 (공통코드 CM-56 A). (SY-16 A, CM-58 A).', 20, 'Y', '10', 'MINUTE', 'INTEGER', '3', '30', 'SYSTEM', 'FLYWAY:V220'),
(102649, 1602, 'SYSTEM_POLICY', 'VERIFICATION_VALID_PERIOD_GIFT_RECIPIENT', '인증번호 유효 시간 (선물 받는 사람 확인)', 'Verification Expiry (Gift Recipient)', '발급 일시 + 이 값 = 만료 일시. 허용 범위 3 ~ 30 (공통코드 CM-56 A). (SY-16 A, CM-58 A).', 30, 'Y', '5', 'MINUTE', 'INTEGER', '3', '30', 'SYSTEM', 'FLYWAY:V220'),
(102651, 1602, 'SYSTEM_POLICY', 'VERIFICATION_VALID_PERIOD_GUEST_ORDER_PASSWORD_RESET', '인증번호 유효 시간 (비회원 조회 비밀번호 재설정)', 'Verification Expiry (Guest Order Password Reset)', '발급 일시 + 이 값 = 만료 일시. 허용 범위 3 ~ 30 (공통코드 CM-56 A). (SY-16 A, CM-58 A).', 50, 'Y', '5', 'MINUTE', 'INTEGER', '3', '30', 'SYSTEM', 'FLYWAY:V220'),
(102653, 1602, 'SYSTEM_POLICY', 'VERIFICATION_ATTEMPT_LIMIT_REFUND_ACCOUNT_ONE_WON', '인증 시도 한도 (환불 계좌 1원 인증)', 'Verification Attempt Limit (Refund Account One-Won)', '발급 때 행에 복사. 다시 받아도 틀린 횟수를 0으로 되돌리지 않는다. 허용 범위 3 ~ 10 (공통코드 CM-56 A). (SY-16 A, SY-17 A, CM-58 A).', 70, 'Y', '5', 'COUNT', 'INTEGER', '3', '10', 'SYSTEM', 'FLYWAY:V220'),
(102654, 1602, 'SYSTEM_POLICY', 'VERIFICATION_ATTEMPT_LIMIT_GIFT_RECIPIENT', '인증 시도 한도 (선물 받는 사람 확인)', 'Verification Attempt Limit (Gift Recipient)', '발급 때 행에 복사. 다시 받아도 틀린 횟수를 0으로 되돌리지 않는다. 허용 범위 3 ~ 10 (공통코드 CM-56 A). (SY-16 A, SY-17 A, CM-58 A).', 80, 'Y', '5', 'COUNT', 'INTEGER', '3', '10', 'SYSTEM', 'FLYWAY:V220'),
(102656, 1602, 'SYSTEM_POLICY', 'VERIFICATION_ATTEMPT_LIMIT_GUEST_ORDER_PASSWORD_RESET', '인증 시도 한도 (비회원 조회 비밀번호 재설정)', 'Verification Attempt Limit (Guest Order Password Reset)', '발급 때 행에 복사. 다시 받아도 틀린 횟수를 0으로 되돌리지 않는다. 허용 범위 3 ~ 10 (공통코드 CM-56 A). (SY-16 A, SY-17 A, CM-58 A).', 100, 'Y', '5', 'COUNT', 'INTEGER', '3', '10', 'SYSTEM', 'FLYWAY:V220');

-- CLAIM_POLICY 2개
INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(102938, 1680, 'CLAIM_POLICY', 'CLAIM_APPROVAL_DUE_BUSINESS_DAYS', '관리자 승인 처리 기한 (영업일)', 'Claim Approval Due Business Days', '영업일 수. 내부 운영 기준이며 넘기면 알리기만 하고 신청을 거절하지 않는다 (CL-11 A, CM-58 A)', 50, 'Y', '2', 'DAY', 'INTEGER', '1', '5', 'SYSTEM', 'FLYWAY:V220'),
(102940, 1680, 'CLAIM_POLICY', 'CLAIM_PAYMENT_WAIT_LIMIT_DAYS', '추가 결제 대기 기한', 'Claim Payment Wait Limit Days', '교환 배송비·수선비·부족분 추가 결제를 기다리는 일수. 지나면 자동 철회. ADDITIONAL_PAYMENT_TIMEOUT(72시간)과 같은 때 끝난다 (CL-16 A (반영 해석), CM-58 A)', 70, 'Y', '3', 'DAY', 'INTEGER', '1', '7', 'SYSTEM', 'FLYWAY:V220');
