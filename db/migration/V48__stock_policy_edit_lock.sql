-- V48__stock_policy_edit_lock.sql: 실사 조정 승인 기준 수량을 관리자 화면과 API에서 바꾸지 못하게 한다 (CM-61 A, 2026-12-25 사용자, STB-127). 손으로 쓴 파일이다. 기존 V 파일은 바꾸지 않는다.
-- 까닭: 한 사람이 기준을 올린 뒤 승인 없이 큰 조정을 하고 다시 내릴 수 있다. 바꾸려면 새 V 파일로 한다(Git에 누가, 왜, 언제가 남는다).
-- 값과 허용 범위는 그대로다. 기본 최대 할인율은 V46이 막는다.
SET NAMES utf8mb4;

UPDATE SYS_CODE SET ADMIN_VALUE_EDIT_YN = 'N', CODE_DESC = CONCAT(TRIM(TRAILING '.' FROM CODE_DESC), '. 승인 기준이라 화면과 API로 고칠 수 없고 Flyway로만 바꾼다 (CM-61 A)'),
       UPDATED_BY_TYPE_CD = 'SYSTEM', UPDATED_BY = 'FLYWAY:V48', UPDATED_AT = CURRENT_TIMESTAMP(6), ROW_VER = ROW_VER + 1
 WHERE CODE_GROUP_CD = 'STOCK_POLICY' AND CODE_CD = 'STOCKTAKE_APPROVAL_QTY' AND ADMIN_VALUE_EDIT_YN = 'Y';
