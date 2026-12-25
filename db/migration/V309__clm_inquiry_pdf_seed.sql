-- V309__clm_inquiry_pdf_seed.sql: 정책값 2개
-- tools/pdfgen/cs/seed_pdf.py가 만든다. 손으로 고치지 않는다.
-- 근거: 고객센터 CL-225 조건부 B (사용자 승인 2026-12-25 11:57). 스위치 INQUIRY_PDF_ENABLED_YN은 N: 격리해서 바꾸는 것까지 보안 검증이 끝나기 전에는 켜지 않는다

SET NAMES utf8mb4;

INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(106108, 1754, 'INQUIRY_POLICY', 'INQUIRY_PDF_ENABLED_YN', '문의 PDF 첨부 받기', 'Inquiry PDF Attachment Enabled', '바꾸는 도구를 네트워크와 파일이 막힌 곳에서 돌리는 것까지 보안 검증이 끝나기 전에는 N이고 관리자 화면에서 바꾸지 못한다 (CL-225 조건부 B, 사용자 승인 2026-12-25).', 340, 'N', 'N', NULL, 'YN', NULL, NULL, 'SYSTEM', 'FLYWAY:V309'),
(106109, 1754, 'INQUIRY_POLICY', 'INQUIRY_PDF_MAX_PAGE_CNT', '문의 PDF 최대 쪽 수', 'Inquiry PDF Maximum Page Count', '메시지마다 PDF 1개. 크기는 INQUIRY_ATTACHMENT_MAX_SIZE(10MB)를 함께 쓴다. 넘으면 받지 않는다. 이미 받은 것은 그대로 (CL-225 조건부 B, 사용자 승인 2026-12-25).', 350, 'Y', '20', 'PIECE', 'INTEGER', '1', '20', 'SYSTEM', 'FLYWAY:V309');
