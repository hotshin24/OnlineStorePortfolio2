-- V318__pay_pg_environment.sql: 4차 테이블 0개, 앞 테이블 1개 고침
-- tools/pdfgen/ddl/gen_next.py가 단일 출처에서 만든다. 손으로 고치지 않는다.
-- 근거: WC-462 A (2026-12-25 15:31 승인, docs/db/4차재설계/확정_다시열기와결제구분.md 3장). 20번의 서버와 같은 판에만 넣는다

SET NAMES utf8mb4;

-- 뒤 차수를 기다리던 칸에 값이 들어 있으면 아무것도 만들지 않고 멈춘다
DROP PROCEDURE IF EXISTS NEXT_FK_PRECHECK;
DELIMITER $$
CREATE PROCEDURE NEXT_FK_PRECHECK()
BEGIN
  IF EXISTS (SELECT 1 FROM PAY_PAYMENT_PROCESSING WHERE PG_RECEIPT_URL <> '' AND PG_RECEIPT_URL NOT LIKE 'https://fake-pg.local/%') THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Some payments have receipt addresses that need checking before they can be classified'; END IF;
END$$
DELIMITER ;
CALL NEXT_FK_PRECHECK();
DROP PROCEDURE NEXT_FK_PRECHECK;

ALTER TABLE PAY_PAYMENT_PROCESSING
  ADD COLUMN PG_ENVIRONMENT_CD VARCHAR(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL COMMENT 'PG 연결 구분 코드 | PG Environment Code | 이 결제를 어느 연결로 처리했는지. 서버가 결제 행을 만들 때 연결한 결제사 어댑터가 알려 준 값을 적는다. 화면과 요청 본문으로 받지 않고 기본값이 없다. 한 번 적으면 바꾸지 못한다(앱의 DB 계정에 이 칸을 고칠 권한을 주지 않음). 실제 정산은 LIVE만 넣는다. 시험 계정이라도 실제 돈이 오갔으면 LIVE다. 취소와 환불은 이 결제의 값을 따른다 (WC-462 A).' AFTER CASH_RECEIPT_TARGET_AMT;

-- 이미 있는 행
UPDATE PAY_PAYMENT_PROCESSING SET PG_ENVIRONMENT_CD = 'FAKE';

ALTER TABLE PAY_PAYMENT_PROCESSING
  ADD CONSTRAINT CK_PAY_PAYMENT_PROCESSING_PG_ENVIRONMENT_CD CHECK ((PG_ENVIRONMENT_CD IN ('LIVE', 'PG_TEST', 'FAKE')) AND (PG_ENVIRONMENT_CD NOT LIKE '% '));
