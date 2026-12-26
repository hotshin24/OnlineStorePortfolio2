-- V117__review_reply_change_target.sql: 판매자 답글의 고친 이력을 남기는 데이터 변경 대상 1행 (3차, 17번). 손으로 쓴 파일
-- 근거: 리뷰 PM-129 A·PM-431 A, 시스템 SY-59 A. 번호는 설계 원본 tools/pdfgen/sys/data.py의 차례(DCT_0082, 103680) 그대로다.

SET NAMES utf8mb4;

INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(103680, 1601, 'DATA_CHANGE_TARGET', 'DCT_0082', '리뷰 · 판매자 답글', 'Review · Seller Reply', '리뷰 PM-129 A, SY-59 A', 820, 'N', 'PRM_REVIEW', 'SELLER_REPLY_CN', 'VALUE', '3차', NULL, 'SYSTEM', 'FLYWAY:V117');
