-- V308__mbr_wishlist_price_drop_seed.sql: 스위치 1개(N), 배치 작업 1개, 이메일 문구 1개
-- tools/pdfgen/cols/seed_wish.py가 단일 출처에서 만든다. 손으로 고치지 않는다.
-- 근거: 회원 C-406 조건부 A (사용자 승인 2026-12-25 11:57). 실제 발송은 법무 검토와 별도 승인 전까지 하지 않는다. 그래서 스위치가 N이다

SET NAMES utf8mb4;

INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(106107, 1055, 'MEMBER_POLICY', 'WISH_PRICE_DROP_SEND_YN', '찜 가격 인하 알림 발송 사용', 'Wishlist Price Drop Notification Enabled', 'N이면 신청만 받고 알림을 만들지 않는다. 광고라 법무 검토와 별도 승인 전에는 켜지 않고 Flyway 파일로만 켠다 (C-406 조건부 A)', 220, 'N', 'N', NULL, 'YN', NULL, NULL, 'SYSTEM', 'FLYWAY:V308');

-- 앱이 없어 푸시로 보낼 수 없다. 이메일로 바꾼다
UPDATE SYS_CODE SET ATTR2_VAL = 'EMAIL', CODE_DESC = REPLACE(CODE_DESC, 'APP_PUSH', 'EMAIL') WHERE CODE_ID = 102738;

INSERT INTO SYS_BATCH_JOB (BATCH_JOB_ID, JOB_CD, JOB_NM, JOB_DESC, OWNER_DOMAIN_CD, EXECUTION_MEANS_CD, USE_YN, EXECUTION_LIMIT_MINUTE_CNT, NO_PROGRESS_LIMIT_MINUTE_CNT, SCHEDULE_DESC, EXPECTED_INTERVAL_MINUTE_CNT, ONCE_PER_BASE_DATE_YN, AUTO_RETRY_CNT, PII_PURGE_YN, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(124, 'MBR_WISH_PRICE_DROP_SEND', '찜 가격 인하 알림 만들기 (켠 회원과 상품만, 지금 값 다시 확인)', '찜 가격 인하 알림 만들기 (켠 회원과 상품만, 지금 값 다시 확인) (회원 C-406 A)', 'MBR', 'APPLICATION', 'Y', 10, 5, '10분마다', 10, 'N', 0, 'N', 'SYSTEM', 'FLYWAY:V308');

INSERT INTO SYS_NOTIFICATION_TEMPLATE (NOTIFICATION_TEMPLATE_ID, NOTIFICATION_TYPE_CD, NOTIFICATION_CHANNEL_CD, TEMPLATE_VER, TEMPLATE_APPROVAL_STATUS_CD, APPROVED_AT, USE_START_AT, EXTERNAL_VENDOR_ID, VENDOR_TEMPLATE_CD, TITLE_CN, BODY_CN, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(190, 'MBR_WISH_PRICE_DROP', 'EMAIL', 1, 'APPROVED', '2026-12-25 12:00:00', '2026-12-25 12:00:00', NULL, NULL, '(광고) [예시몰] 찜하신 상품의 가격이 바뀌었습니다', '<p>찜하신 #{상품명} #{컬러명}의 판매가가 #{찜가격}원에서 #{현재가격}원으로 바뀌었습니다. 이 가격은 #{확인시각} 기준이며 바뀔 수 있습니다.</p><p>이 메일은 가격 알림을 켜신 상품에만 보냅니다. 찜 목록에서 상품마다 끌 수 있습니다.</p><p>수신을 원하지 않으시면 <a href="#{수신거부링크}">수신거부</a>를 눌러 주세요. To unsubscribe, click <a href="#{수신거부링크}">unsubscribe</a>.</p>', 'SYSTEM', 'FLYWAY:V308');
