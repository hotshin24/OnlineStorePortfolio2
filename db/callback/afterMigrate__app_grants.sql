-- 앱 계정 권한 (시스템 결정 SY-29 A, 2026-12-17 구현). Flyway가 마이그레이션 뒤마다 소유 계정으로 실행하므로 새 테이블에도 저절로 붙는다.
-- 앱 계정: 모든 테이블 조회, 프로시저 실행, 테이블별 추가·수정·삭제. 접속 기록·작업 로그·데이터 변경 로그는 추가·조회만 (위조·변조 방지, 안전성 확보조치 기준 8조 3항).
-- 재고 원장도 추가·조회만 (STB-117, 2026-12-25 사용자 승인 원장권한 A): 잘못 적은 행은 고치지 않고 되돌리는 행과 다시 적는 행을 더한다.
-- 로그 보관 기한 정리는 소유 계정이 정의자인 이벤트 프로시저만 한다. 테이블 구조 변경 권한과 Flyway 이력 변경 권한도 주지 않는다.
DROP PROCEDURE IF EXISTS SYS_GRANT_APP;
DELIMITER //
CREATE PROCEDURE SYS_GRANT_APP()
BEGIN
  DECLARE v_done INT DEFAULT 0;
  DECLARE v_table VARCHAR(64);
  DECLARE v_append TINYINT;
  DECLARE c CURSOR FOR SELECT TABLE_NAME FROM information_schema.TABLES
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_TYPE = 'BASE TABLE' AND TABLE_NAME <> 'flyway_schema_history';
  DECLARE CONTINUE HANDLER FOR NOT FOUND SET v_done = 1;
  -- 예전에 DB 전체 권한을 준 계정이면 거둔다
  SET @g = CONCAT('REVOKE IF EXISTS INSERT, UPDATE, DELETE, CREATE, DROP, REFERENCES, INDEX, ALTER, CREATE TEMPORARY TABLES, LOCK TABLES, CREATE VIEW, SHOW VIEW, CREATE ROUTINE, ALTER ROUTINE, EVENT, TRIGGER ON `', DATABASE(), '`.* FROM ''${appUser}''@''%''');
  PREPARE s FROM @g; EXECUTE s; DEALLOCATE PREPARE s;
  SET @g = CONCAT('GRANT SELECT, EXECUTE ON `', DATABASE(), '`.* TO ''${appUser}''@''%''');
  PREPARE s FROM @g; EXECUTE s; DEALLOCATE PREPARE s;
  OPEN c;
  l: LOOP
    FETCH c INTO v_table;
    IF v_done = 1 THEN LEAVE l; END IF;
    SET v_append = v_table IN ('SYS_PII_ACCESS_LOG', 'SYS_PII_ACCESS_LOG_SUBJECT', 'SYS_ADMIN_ACTION_LOG', 'SYS_DATA_CHANGE_LOG', 'INV_STOCK_LEDGER');
    -- GRANT는 더하기만 한다. 앞의 배포에서 표마다 준 수정·삭제 권한은 따로 거둬야 이미 쓰던 DB에서도 없어진다 (5번이 찾음, 2026-12-25)
    IF v_append THEN
      SET @g = CONCAT('REVOKE IF EXISTS UPDATE, DELETE ON `', DATABASE(), '`.`', v_table, '` FROM ''${appUser}''@''%''');
      PREPARE s FROM @g; EXECUTE s; DEALLOCATE PREPARE s;
    END IF;
    SET @g = CONCAT('GRANT ', IF(v_append, 'INSERT', 'INSERT, UPDATE, DELETE'), ' ON `', DATABASE(), '`.`', v_table, '` TO ''${appUser}''@''%''');
    PREPARE s FROM @g; EXECUTE s; DEALLOCATE PREPARE s;
  END LOOP;
  CLOSE c;
END//
DELIMITER ;
CALL SYS_GRANT_APP();
DROP PROCEDURE SYS_GRANT_APP;
