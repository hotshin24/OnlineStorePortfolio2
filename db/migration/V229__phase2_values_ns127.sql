-- V229__phase2_values_ns127.sql: 2차 기준값 16개, 회사 이메일 도메인 그룹 1개, 알림 종류 4개와 문구 8개
-- tools/pdfgen/common/sysvals_p2.py가 만든다. 손으로 고치지 않는다. 알림 종류의 값 목록 검사는 V221
-- 근거: NS-127 A (2026-12-25 13:03 승인). 허용 범위의 최소·최대는 제안값이다. 회사 이메일 도메인 그룹은 값 없이 만들고, 관리자가 화면에서 더한다(값이 없으면 누구도 임직원으로 인정되지 않는다)

SET NAMES utf8mb4;

-- MEMBER_POLICY 10개
INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(106621, 1055, 'MEMBER_POLICY', 'EMPLOYEE_DISCOUNT_RATE', '임직원 할인율', 'Employee Discount Rate', '새 주문부터. 주문할 때 할인액을 주문에 저장하므로 바꿔도 이미 있는 주문은 그대로다. 허용 범위 0 ~ 50 (공통코드 CM-56 A). (주문 PM-204 A, NS-127 A).', 160, 'Y', '30', 'PERCENT', 'INTEGER', '0', '50', 'SYSTEM', 'FLYWAY:V229'),
(106622, 1055, 'MEMBER_POLICY', 'EMPLOYEE_ANNUAL_DISCOUNT_LIMIT_AMT', '임직원 연간 할인 한도', 'Employee Annual Discount Limit', '그해 한도 행을 만들 때 복사한다. 이미 만든 사람은 관리자가 조정한다. 허용 범위 0 ~ 10000000 (공통코드 CM-56 A). (회원 C-331 A, NS-127 A).', 170, 'Y', '2000000', 'KRW', 'INTEGER', '0', '10000000', 'SYSTEM', 'FLYWAY:V229'),
(106623, 1055, 'MEMBER_POLICY', 'EMPLOYEE_TAX_FREE_RATE', '임직원 할인 비과세 비율', 'Employee Discount Tax-Free Rate', '법이 정한 값이라 법이 바뀔 때만 고친다. 시가의 이 비율과 비과세 금액 가운데 큰 쪽까지 비과세 (세무 확인 필요). 화면에서 고칠 수 없고 Flyway로만 바꾼다 (구현 IM-571 B). (회원 C-331 A, NS-127 A).', 180, 'N', '20', 'PERCENT', 'INTEGER', NULL, NULL, 'SYSTEM', 'FLYWAY:V229'),
(106624, 1055, 'MEMBER_POLICY', 'EMPLOYEE_TAX_FREE_LIMIT_AMT', '임직원 할인 비과세 금액', 'Employee Discount Tax-Free Amount', '법이 정한 값이라 법이 바뀔 때만 고친다 (세무 확인 필요). 화면에서 고칠 수 없고 Flyway로만 바꾼다 (구현 IM-571 B). (회원 C-331 A, NS-127 A).', 190, 'N', '2400000', 'KRW', 'INTEGER', NULL, NULL, 'SYSTEM', 'FLYWAY:V229'),
(106625, 1055, 'MEMBER_POLICY', 'EMPLOYEE_REVERIFICATION_ALERT_DAYS', '임직원 재인증 알림 일수', 'Employee Reverification Alert Days', '재인증 기한 이 일수 전에 알린다. 허용 범위 1 ~ 60 (공통코드 CM-56 A). (회원 C-334 A, NS-127 A).', 200, 'Y', '14', 'DAY', 'INTEGER', '1', '60', 'SYSTEM', 'FLYWAY:V229'),
(106626, 1055, 'MEMBER_POLICY', 'RETURN_ABUSE_PERIOD_DAYS', '반품 남용 검토 기간', 'Return Abuse Review Period Days', '최근 이 일수 동안의 반품을 센다. 허용 범위 30 ~ 365 (공통코드 CM-56 A). (공통코드 CM-58 A, NS-127 A).', 210, 'Y', '180', 'DAY', 'INTEGER', '30', '365', 'SYSTEM', 'FLYWAY:V229'),
(106627, 1055, 'MEMBER_POLICY', 'RETURN_ABUSE_MIN_ITEM_COUNT', '반품 남용 검토 최소 상품 수', 'Return Abuse Review Minimum Item Count', '구매한 상품이 이보다 적으면 반품률을 보이지 않는다. 허용 범위 1 ~ 100 (공통코드 CM-56 A). (공통코드 CM-58 A, NS-127 A).', 220, 'Y', '10', 'COUNT', 'INTEGER', '1', '100', 'SYSTEM', 'FLYWAY:V229'),
(106628, 1055, 'MEMBER_POLICY', 'PROFILE_IMAGE_APPEAL_DUE_DAYS', '프로필 이미지 이의 신청 기한', 'Profile Image Appeal Due Days', '반려한 날부터 이의를 받는 일수. 허용 범위 7 ~ 30 (공통코드 CM-56 A). (회원 C-328 A, NS-127 A).', 230, 'Y', '30', 'DAY', 'INTEGER', '7', '30', 'SYSTEM', 'FLYWAY:V229'),
(106629, 1055, 'MEMBER_POLICY', 'PROFILE_IMAGE_REVIEW_DUE_DAYS', '프로필 이미지 이의 심사 목표', 'Profile Image Review Due Days', '이의를 받은 날부터 심사를 끝낼 목표 일수. 넘기면 알린다. 허용 범위 1 ~ 30 (공통코드 CM-56 A). (회원 C-328 A, NS-127 A).', 240, 'Y', '14', 'DAY', 'INTEGER', '1', '30', 'SYSTEM', 'FLYWAY:V229'),
(106630, 1055, 'MEMBER_POLICY', 'PROFILE_IMAGE_REJECTED_RETENTION_PERIOD', '반려한 프로필 이미지 최대 보관 기간', 'Rejected Profile Image Retention Period', '이의와 심사가 끝나지 않아도 이 일수가 지나면 파일을 지운다. 화면에서 고칠 수 없고 Flyway로만 바꾼다 (구현 IM-571 B). (회원 C-328 A, NS-127 A).', 250, 'N', '60', 'DAY', 'INTEGER', NULL, NULL, 'SYSTEM', 'FLYWAY:V229');

-- DELIVERY_POLICY 2개
INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(106631, 1546, 'DELIVERY_POLICY', 'PICKUP_COUNT_DUE_BUSINESS_DAYS', '도착한 회수 박스를 세는 목표 (영업일)', 'Pickup Count Due Business Days', '영업일 수. 도착한 날부터 세며 넘기면 알린다. 허용 범위 1 ~ 5 (공통코드 CM-56 A). (배송 DC-246 A, NS-127 A).', 160, 'Y', '1', 'DAY', 'INTEGER', '1', '5', 'SYSTEM', 'FLYWAY:V229'),
(106632, 1546, 'DELIVERY_POLICY', 'REMOTE_AREA_RECHECK_DAYS', '도서산간 기준 재확인 주기', 'Remote Area Recheck Days', '확인한 날부터 이 일수가 지난 기준을 다시 확인하라고 알린다. 허용 범위 30 ~ 365 (공통코드 CM-56 A). (배송 DC-255 A, NS-127 A).', 170, 'Y', '180', 'DAY', 'INTEGER', '30', '365', 'SYSTEM', 'FLYWAY:V229');

-- CLAIM_POLICY 1개
INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(106633, 1680, 'CLAIM_POLICY', 'CLAIM_PICKUP_EXPIRY_NOTICE_DAYS', '회수 만료 전 안내 일수', 'Claim Pickup Expiry Notice Days', '회수 기한 이 일수 전에 고객에게 알린다. 허용 범위 1 ~ 7 (공통코드 CM-56 A). (NS-127 A).', 70, 'Y', '3', 'DAY', 'INTEGER', '1', '7', 'SYSTEM', 'FLYWAY:V229');

-- PAYMENT_POLICY 1개
INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(106634, 1545, 'PAYMENT_POLICY', 'TAX_INVOICE_INQUIRY_HOURS', '세금계산서 발급 결과 조회 시각', 'Tax Invoice Inquiry Hours', '발급을 요청하고 결과를 모르면 이 시간 뒤에 다시 묻는다. 허용 범위 1 ~ 72 (공통코드 CM-56 A). (결제 PYC-232 A, NS-127 A).', 360, 'Y', '24', 'HOUR', 'INTEGER', '1', '72', 'SYSTEM', 'FLYWAY:V229');

-- PROMOTION_POLICY 2개
INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(106635, 1695, 'PROMOTION_POLICY', 'COUPON_PACK_CATCH_UP_DAYS', '쿠폰팩 늦은 발급 기간', 'Coupon Pack Catch-Up Days', '발급 배치가 멈췄던 날의 쿠폰을 이 일수 안에서 채워 준다. 허용 범위 0 ~ 30 (공통코드 CM-56 A). (쿠폰 PM-197 A, NS-127 A).', 60, 'Y', '7', 'DAY', 'INTEGER', '0', '30', 'SYSTEM', 'FLYWAY:V229'),
(106636, 1695, 'PROMOTION_POLICY', 'DISCOUNT_STAT_CHANGE_RETENTION_PERIOD', '할인 통계 재계산 기록 보관 기간', 'Discount Statistics Change Retention Period', '이 일수가 지난 재계산 기록을 지운다. 화면에서 고칠 수 없고 Flyway로만 바꾼다 (구현 IM-571 B). (할인 PM-189 A, NS-127 A).', 70, 'N', '90', 'DAY', 'INTEGER', NULL, NULL, 'SYSTEM', 'FLYWAY:V229');

INSERT INTO SYS_CODE_GROUP (CODE_GROUP_ID, CODE_GROUP_CD, CODE_GROUP_NM, CODE_GROUP_ENGLISH_NM, OWNER_DOMAIN_CD, CODE_GROUP_DESC, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(2254, 'EMPLOYEE_EMAIL_DOMAIN', '회사 이메일 도메인', 'Employee Email Domain', 'MBR', '임직원으로 인정하는 회사 이메일의 @ 뒤 주소. 코드 이름에 주소를 적는다. 여기에 없는 주소로는 임직원 인증을 할 수 없다. 회사 이메일 인증만으로 실제 재직이 확인된 것은 아니다 (회원 C-332 A, NS-127 A)', 'SYSTEM', 'FLYWAY:V229');

INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, USE_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(106641, 1641, 'NOTIFICATION_TYPE', 'MBR_EMPLOYEE_REVERIFICATION_DUE', '임직원 재인증 안내', 'Employee Reverification Due Notice', '광고성 N · 대체 순서 ALIMTALK → LMS · 우선순위 4 · 보관 정책값 기본 (12개월) (회원 C-334 A, NS-127 A (기한 14일 전 1번))', 630, 'Y', 'N', 'ALIMTALK,LMS', NULL, '4', NULL, 'SYSTEM', 'FLYWAY:V229'),
(106642, 1641, 'NOTIFICATION_TYPE', 'MBR_EMPLOYEE_ELIGIBILITY_ENDED', '임직원 자격 종료 안내', 'Employee Eligibility Ended Notice', '광고성 N · 대체 순서 ALIMTALK → LMS · 우선순위 4 · 보관 정책값 기본 (12개월) (회원 C-334 A, NS-127 A)', 640, 'Y', 'N', 'ALIMTALK,LMS', NULL, '4', NULL, 'SYSTEM', 'FLYWAY:V229'),
(106643, 1641, 'NOTIFICATION_TYPE', 'MBR_ACCOUNT_MERGE_REQUESTED', '계정 합치기 신청 안내', 'Account Merge Requested Notice', '광고성 N · 대체 순서 ALIMTALK → LMS · 우선순위 4 · 보관 정책값 기본 (12개월) (회원 C-337 B, NS-127 A (본인이 신청하지 않았으면 알릴 수 있게))', 650, 'Y', 'N', 'ALIMTALK,LMS', NULL, '4', NULL, 'SYSTEM', 'FLYWAY:V229'),
(106644, 1641, 'NOTIFICATION_TYPE', 'MBR_ACCOUNT_MERGE_COMPLETED', '계정 합치기 결과 안내', 'Account Merge Completed Notice', '광고성 N · 대체 순서 ALIMTALK → LMS · 우선순위 4 · 보관 정책값 기본 (12개월) (회원 C-337 B, NS-127 A (없어진 계정의 연락처는 지우기 전에 발송 행에 담는다))', 660, 'Y', 'N', 'ALIMTALK,LMS', NULL, '4', NULL, 'SYSTEM', 'FLYWAY:V229');

INSERT INTO SYS_NOTIFICATION_TEMPLATE (NOTIFICATION_TEMPLATE_ID, NOTIFICATION_TYPE_CD, NOTIFICATION_CHANNEL_CD, TEMPLATE_VER, TEMPLATE_APPROVAL_STATUS_CD, APPROVED_AT, USE_START_AT, EXTERNAL_VENDOR_ID, VENDOR_TEMPLATE_CD, TITLE_CN, BODY_CN, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(83, 'MBR_EMPLOYEE_REVERIFICATION_DUE', 'ALIMTALK', 1, 'APPROVED', '2026-09-01 09:00:00', '2026-09-01 09:00:00', 5, 'mbr_employee_reverification_due_v1', NULL, '[예시몰] 임직원 재인증 안내\n#{재인증기한}까지 회사 이메일을 다시 확인해 주세요.\n기한이 지나면 임직원 할인을 쓸 수 없습니다. 이미 하신 주문은 그대로입니다.', 'SYSTEM', 'FLYWAY:V229'),
(84, 'MBR_EMPLOYEE_REVERIFICATION_DUE', 'LMS', 1, 'APPROVED', '2026-09-01 09:00:00', '2026-09-01 09:00:00', 5, 'lms_mbr_employee_reverification_due_v1', '[예시몰] 임직원 재인증 안내', '[예시몰] 임직원 재인증 안내\n#{재인증기한}까지 회사 이메일을 다시 확인해 주세요.\n기한이 지나면 임직원 할인을 쓸 수 없습니다. 이미 하신 주문은 그대로입니다.', 'SYSTEM', 'FLYWAY:V229'),
(85, 'MBR_EMPLOYEE_ELIGIBILITY_ENDED', 'ALIMTALK', 1, 'APPROVED', '2026-09-01 09:00:00', '2026-09-01 09:00:00', 5, 'mbr_employee_eligibility_ended_v1', NULL, '[예시몰] 임직원 자격 종료 안내\n임직원 할인 자격이 #{종료일자}에 끝났습니다.\n이미 하신 주문은 그대로입니다. 다시 쓰시려면 회사 이메일을 확인해 주세요.', 'SYSTEM', 'FLYWAY:V229'),
(86, 'MBR_EMPLOYEE_ELIGIBILITY_ENDED', 'LMS', 1, 'APPROVED', '2026-09-01 09:00:00', '2026-09-01 09:00:00', 5, 'lms_mbr_employee_eligibility_ended_v1', '[예시몰] 임직원 자격 종료 안내', '[예시몰] 임직원 자격 종료 안내\n임직원 할인 자격이 #{종료일자}에 끝났습니다.\n이미 하신 주문은 그대로입니다. 다시 쓰시려면 회사 이메일을 확인해 주세요.', 'SYSTEM', 'FLYWAY:V229'),
(87, 'MBR_ACCOUNT_MERGE_REQUESTED', 'ALIMTALK', 1, 'APPROVED', '2026-09-01 09:00:00', '2026-09-01 09:00:00', 5, 'mbr_account_merge_requested_v1', NULL, '[예시몰] 계정 합치기 신청 안내\n두 계정을 하나로 합치는 신청을 받았습니다.\n신청 번호: #{신청번호}\n본인이 신청하지 않았으면 바로 고객센터로 알려 주세요. 확인이 끝나기 전에는 합치지 않습니다.', 'SYSTEM', 'FLYWAY:V229'),
(88, 'MBR_ACCOUNT_MERGE_REQUESTED', 'LMS', 1, 'APPROVED', '2026-09-01 09:00:00', '2026-09-01 09:00:00', 5, 'lms_mbr_account_merge_requested_v1', '[예시몰] 계정 합치기 신청 안내', '[예시몰] 계정 합치기 신청 안내\n두 계정을 하나로 합치는 신청을 받았습니다.\n신청 번호: #{신청번호}\n본인이 신청하지 않았으면 바로 고객센터로 알려 주세요. 확인이 끝나기 전에는 합치지 않습니다.', 'SYSTEM', 'FLYWAY:V229'),
(89, 'MBR_ACCOUNT_MERGE_COMPLETED', 'ALIMTALK', 1, 'APPROVED', '2026-09-01 09:00:00', '2026-09-01 09:00:00', 5, 'mbr_account_merge_completed_v1', NULL, '[예시몰] 계정 합치기 결과 안내\n두 계정을 하나로 합쳤습니다.\n완료 일시: #{완료일시}\n남은 계정으로 다시 로그인해 주세요. 주문과 적립금은 남은 계정에서 볼 수 있습니다.', 'SYSTEM', 'FLYWAY:V229'),
(90, 'MBR_ACCOUNT_MERGE_COMPLETED', 'LMS', 1, 'APPROVED', '2026-09-01 09:00:00', '2026-09-01 09:00:00', 5, 'lms_mbr_account_merge_completed_v1', '[예시몰] 계정 합치기 결과 안내', '[예시몰] 계정 합치기 결과 안내\n두 계정을 하나로 합쳤습니다.\n완료 일시: #{완료일시}\n남은 계정으로 다시 로그인해 주세요. 주문과 적립금은 남은 계정에서 볼 수 있습니다.', 'SYSTEM', 'FLYWAY:V229'),
(91, 'CLM_WITHDRAWN', 'ALIMTALK', 1, 'APPROVED', '2026-09-01 09:00:00', '2026-09-01 09:00:00', 5, 'clm_withdrawn_v1', NULL, '[예시몰] 반품 신청 종료 안내\n반품 신청이 끝났습니다.\n주문번호: #{주문번호}\n상품: #{상품명}\n까닭: #{철회사유}\n반품할 수 있는 기간이 남아 있으면 주문 상세에서 다시 신청할 수 있습니다.', 'SYSTEM', 'FLYWAY:V229'),
(92, 'CLM_WITHDRAWN', 'LMS', 1, 'APPROVED', '2026-09-01 09:00:00', '2026-09-01 09:00:00', 5, 'lms_clm_withdrawn_v1', '[예시몰] 반품 신청 종료 안내', '[예시몰] 반품 신청 종료 안내\n반품 신청이 끝났습니다.\n주문번호: #{주문번호}\n상품: #{상품명}\n까닭: #{철회사유}\n반품할 수 있는 기간이 남아 있으면 주문 상세에서 다시 신청할 수 있습니다.', 'SYSTEM', 'FLYWAY:V229'),
(93, 'CLM_REJECTED', 'ALIMTALK', 1, 'APPROVED', '2026-09-01 09:00:00', '2026-09-01 09:00:00', 5, 'clm_rejected_v1', NULL, '[예시몰] 반품 거절 안내\n신청하신 반품 가운데 아래 상품은 환불해 드리지 못합니다.\n주문번호: #{주문번호}\n상품: #{상품명}\n수량: #{거절수량}개\n까닭: #{거절사유}\n이의가 있으면 고객센터로 알려 주세요. 전화와 이메일은 사이트의 배송·반품 안내에 있습니다.', 'SYSTEM', 'FLYWAY:V229'),
(94, 'CLM_REJECTED', 'LMS', 1, 'APPROVED', '2026-09-01 09:00:00', '2026-09-01 09:00:00', 5, 'lms_clm_rejected_v1', '[예시몰] 반품 거절 안내', '[예시몰] 반품 거절 안내\n신청하신 반품 가운데 아래 상품은 환불해 드리지 못합니다.\n주문번호: #{주문번호}\n상품: #{상품명}\n수량: #{거절수량}개\n까닭: #{거절사유}\n이의가 있으면 고객센터로 알려 주세요. 전화와 이메일은 사이트의 배송·반품 안내에 있습니다.', 'SYSTEM', 'FLYWAY:V229');

-- 기한이 지난 회수의 자동 철회 (클레임 CL-216 A, 배치 BT-38 A)
INSERT INTO SYS_BATCH_JOB (BATCH_JOB_ID, JOB_CD, JOB_NM, JOB_DESC, OWNER_DOMAIN_CD, EXECUTION_MEANS_CD, USE_YN, EXECUTION_LIMIT_MINUTE_CNT, NO_PROGRESS_LIMIT_MINUTE_CNT, SCHEDULE_DESC, EXPECTED_INTERVAL_MINUTE_CNT, ONCE_PER_BASE_DATE_YN, AUTO_RETRY_CNT, PII_PURGE_YN, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(96, 'CLM_AUTO_WITHDRAW', '클레임 기한 경과 자동 철회 (회수 기한, 추가 결제 대기 기한)', '클레임 기한 경과 자동 철회. 고객 책임이 확인된 회수만 철회하고 나머지는 관리자 확인으로 올린다 (클레임 CL-9 A, CL-216 A, BT-38 A)', 'CLM', 'APPLICATION', 'Y', 10, 5, '1시간마다', 60, 'N', 0, 'N', 'SYSTEM', 'FLYWAY:V229');
