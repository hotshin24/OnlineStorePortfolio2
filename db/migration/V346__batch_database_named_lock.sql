-- DB 단위 배치 잠금. DATABASE()는 이 저장 프로시저가 속한 DB이며 이름은 64자 이내다.
-- 적용 전에 기존 배치를 모두 종료한다. 구 이름과 새 이름을 섞어 실행하지 않는다.
SET NAMES utf8mb4;
DELIMITER $$

DROP PROCEDURE IF EXISTS SYS_BATCH_RUN_START$$
CREATE PROCEDURE SYS_BATCH_RUN_START(IN p_job_cd VARCHAR(50), IN p_base_dt DATE, IN p_trigger VARCHAR(20), IN p_admin BIGINT,
                                     IN p_rerun_of BIGINT, OUT p_run_id BIGINT)
BEGIN
  DECLARE v_job_id BIGINT DEFAULT NULL;
  DECLARE v_use CHAR(1);
  DECLARE v_once CHAR(1);
  DECLARE v_trigger VARCHAR(20) DEFAULT COALESCE(p_trigger, 'SCHEDULED');
  DECLARE v_attempt INT DEFAULT 1;
  DECLARE v_skip VARCHAR(200) DEFAULT NULL;
  DECLARE v_locked INT DEFAULT 0;
  DECLARE v_dup INT DEFAULT 0;
  DECLARE CONTINUE HANDLER FOR 1062 SET v_dup = 1;
  SET p_run_id = NULL;
  SELECT BATCH_JOB_ID, USE_YN, ONCE_PER_BASE_DATE_YN INTO v_job_id, v_use, v_once
    FROM SYS_BATCH_JOB WHERE JOB_CD = p_job_cd AND DELETED_AT IS NULL;
  IF v_job_id IS NULL THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'batch job row missing';
  END IF;
  IF p_base_dt IS NOT NULL AND p_base_dt > CURDATE() THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'batch base date after today';
  END IF;
  IF p_rerun_of IS NOT NULL THEN
    SET v_attempt = NULL;
    SELECT ATTEMPT_SN + 1 INTO v_attempt FROM SYS_BATCH_RUN WHERE BATCH_RUN_ID = p_rerun_of AND BATCH_JOB_ID = v_job_id;
    IF v_attempt IS NULL THEN
      SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'rerun target missing';
    END IF;
  END IF;
  IF v_use <> 'Y' THEN
    SET v_skip = '작업 사용 중지 (USE_YN = N)';
  ELSEIF COALESCE(GET_LOCK(CONCAT('BAT:', LEFT(SHA2(CONCAT(DATABASE(), ':', p_job_cd), 256), 60)), 0), 0) <> 1 THEN
    SET v_skip = '다른 실행이 잠금을 쥐고 있음 (GET_LOCK)';
  ELSE
    SET v_locked = 1;
    IF p_rerun_of IS NOT NULL AND EXISTS (SELECT 1 FROM SYS_BATCH_RUN WHERE RERUN_OF_BATCH_RUN_ID = p_rerun_of AND BATCH_JOB_ID = v_job_id AND BATCH_RUN_STATUS_CD <> 'SKIPPED') THEN
      SET v_skip = '이미 재실행된 실행 (구현 IM-434 A)';
    ELSE
      INSERT INTO SYS_BATCH_RUN (BATCH_JOB_ID, BATCH_RUN_STATUS_CD, STARTED_AT, LAST_PROGRESS_AT, EXECUTION_TRIGGER_CD, EXECUTED_BY_ADMIN_USER_ID,
             RERUN_OF_BATCH_RUN_ID, ATTEMPT_SN, BASE_DT, ONCE_PER_BASE_DATE_YN, EXECUTION_SERVER_NM, CREATED_BY_TYPE_CD, CREATED_BY)
      VALUES (v_job_id, 'RUNNING', NOW(6), NOW(6), v_trigger, p_admin, p_rerun_of, v_attempt, p_base_dt, v_once, 'DB_EVENT', 'BATCH', p_job_cd);
      IF v_dup = 1 THEN
        SET v_skip = '같은 기준 일자 실행이 이미 있음 (BT-14 A)';
      ELSE
        SET p_run_id = LAST_INSERT_ID();
      END IF;
    END IF;
  END IF;
  IF v_skip IS NOT NULL THEN
    IF v_locked = 1 THEN
      DO RELEASE_LOCK(CONCAT('BAT:', LEFT(SHA2(CONCAT(DATABASE(), ':', p_job_cd), 256), 60)));
    END IF;
    INSERT INTO SYS_BATCH_RUN (BATCH_JOB_ID, BATCH_RUN_STATUS_CD, STARTED_AT, ENDED_AT, LAST_PROGRESS_AT, EXECUTION_TRIGGER_CD, EXECUTED_BY_ADMIN_USER_ID,
           RERUN_OF_BATCH_RUN_ID, ATTEMPT_SN, BASE_DT, ONCE_PER_BASE_DATE_YN, ERROR_SUMMARY_CN, EXECUTION_SERVER_NM, CREATED_BY_TYPE_CD, CREATED_BY)
    VALUES (v_job_id, 'SKIPPED', NOW(6), NOW(6), NOW(6), v_trigger, p_admin, p_rerun_of, v_attempt, p_base_dt, v_once, v_skip, 'DB_EVENT', 'BATCH', p_job_cd);
  END IF;
END$$

DROP PROCEDURE IF EXISTS SYS_BATCH_RUN_END$$
CREATE PROCEDURE SYS_BATCH_RUN_END(IN p_run_id BIGINT, IN p_status VARCHAR(20), IN p_error TEXT, IN p_summary JSON)
BEGIN
  DECLARE v_job_cd VARCHAR(50) DEFAULT NULL;
  SELECT j.JOB_CD INTO v_job_cd FROM SYS_BATCH_RUN r JOIN SYS_BATCH_JOB j ON j.BATCH_JOB_ID = r.BATCH_JOB_ID WHERE r.BATCH_RUN_ID = p_run_id;
  UPDATE SYS_BATCH_RUN
     SET BATCH_RUN_STATUS_CD = p_status, ENDED_AT = NOW(6), LAST_PROGRESS_AT = NOW(6),
         ERROR_SUMMARY_CN = LEFT(REGEXP_REPLACE(REGEXP_REPLACE(p_error, '''[^'']*''', '?'), '"[^"]*"', '?'), 1000),
         RESULT_SUMMARY_JSON = p_summary, UPDATED_BY_TYPE_CD = 'BATCH', UPDATED_BY = v_job_cd, UPDATED_AT = NOW(6)
   WHERE BATCH_RUN_ID = p_run_id AND BATCH_RUN_STATUS_CD = 'RUNNING';
  IF v_job_cd IS NOT NULL THEN
    DO RELEASE_LOCK(CONCAT('BAT:', LEFT(SHA2(CONCAT(DATABASE(), ':', v_job_cd), 256), 60)));
  END IF;
END$$

DELIMITER ;
