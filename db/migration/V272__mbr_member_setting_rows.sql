-- V272__mbr_member_setting_rows.sql: 이미 가입한 회원마다 개인 설정 1행 (C-326 A, C-171 A). 손으로 쓴 파일
-- 탈퇴가 확정된 회원은 뺀다(설정 행을 지우는 것이 규칙, C-172 A). 휴면, 탈퇴 유예, 정지, 병합된 회원은 넣는다.
-- 값은 모두 표의 기본값이다. 체형, 계좌, 결제 비밀번호 칸은 비어 있다.
-- 두 번 실행해도 이미 있는 행은 건드리지 않는다. 이 파일 뒤에 가입한 회원의 행은 가입 서버가 만든다.

SET NAMES utf8mb4;
SET SESSION TRANSACTION ISOLATION LEVEL READ COMMITTED;

INSERT INTO MBR_MEMBER_SETTING (MEMBER_ID, CREATED_BY_TYPE_CD, CREATED_BY)
SELECT m.MEMBER_ID, 'SYSTEM', 'FLYWAY:V272'
  FROM MBR_MEMBER m
 WHERE m.MEMBER_STATUS_CD <> 'WITHDRAWN'
   AND NOT EXISTS (SELECT 1 FROM MBR_MEMBER_SETTING s WHERE s.MEMBER_ID = m.MEMBER_ID);
