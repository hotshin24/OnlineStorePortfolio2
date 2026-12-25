-- V84__code_clm_lost_claim_reason.sql: 공통코드 그룹 0개, 값 4개, 사용 칸 0개. 앞 번호까지 만든 테이블이 쓰는 것 가운데 아직 없는 것
-- tools/pdfgen/ddl/gen_next.py가 단일 출처에서 만든다. 손으로 고치지 않는다.
-- 근거: 클레임 CL-220 A, 이름 NS-121 A (2026-12-25 승인), 공통코드 CM-9 A

SET NAMES utf8mb4;

-- CLAIM_STATUS_CHANGE_REASON 클레임 상태 변경 사유 (있던 그룹에 더함)
INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(102947, 1679, 'CLAIM_STATUS_CHANGE_REASON', 'LOST_CLAIM_REVIEW_REQUESTED', '분실 주장 심사 요청', 'Lost Claim Review Requested', '택배사가 분실을 부인한 상품을 고객이 보냈다고 할 때 증거와 함께 심사를 요청. 2차부터 (CL-220 A)', 170, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V84'),
(102948, 1679, 'CLAIM_STATUS_CHANGE_REASON', 'LOST_CLAIM_APPROVED', '분실 주장 승인', 'Lost Claim Approved', '승인한 관리자는 요청한 사람이 아니다. 2차부터 (CL-220 A)', 180, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V84'),
(102949, 1679, 'CLAIM_STATUS_CHANGE_REASON', 'LOST_CLAIM_REJECTED', '분실 주장 거절', 'Lost Claim Rejected', '까닭과 이의를 내는 방법을 고객에게 알림. 2차부터 (CL-220 A)', 190, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V84'),
(102950, 1679, 'CLAIM_STATUS_CHANGE_REASON', 'LOST_CLAIM_OBJECTED', '분실 주장 이의 접수', 'Lost Claim Objected', '다시 심사할 때는 처음에 결정한 사람이 아닌 사람이 결정. 2차부터 (CL-220 A)', 200, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V84');
