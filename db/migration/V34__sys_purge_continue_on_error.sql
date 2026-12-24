-- V34__sys_purge_continue_on_error.sql: 정리 작업 2개가 한 테이블에서 실패해도 나머지를 계속하게 함 (STB-86, 정책 배치 BT-19 A·BT-32 A)
-- 손으로 쓴 파일. V14의 SYS_RETENTION_PURGE_RUN과 PARTITION_MAINTENANCE_RUN을 지우고 다시 만든다. 이벤트, 작업 행, 지우는 조건, 보관 기간은 그대로다.
-- 전에는 첫 오류에서 작업이 '실패'로 끝나 뒤 테이블이 그날(파티션은 그달) 정리되지 않았다.
-- 지금은 테이블마다 오류를 따로 받는다. 실패한 테이블은 실패 건 목록에 TABLE:{테이블}로 남기고 실패 건수에 1씩 더한다. 이미 지운 행은 그대로 둔다(1,000행씩 확정).
--   모두 성공: SUCCEEDED / 하나 이상 실패: PARTIALLY_FAILED / 모두 실패: FAILED (앱 배치 BatchRunner와 같은 뜻)
-- 결과 요약에서 실패한 테이블의 파티션 수는 NULL이다. 실패하기 전에 더하거나 지운 파티션은 되돌아가지 않고, 다음 실행이 남은 것부터 한다.

SET NAMES utf8mb4;

DROP PROCEDURE SYS_RETENTION_PURGE_RUN;
DROP PROCEDURE PARTITION_MAINTENANCE_RUN;

DELIMITER $$

-- 테이블 하나의 실패를 실행 행에 남긴다 (배치 BT-6 A, BT-19 A). 오류 문구는 남기지 않고 오류 번호만 둔다 (값이 섞일 수 있음, BT-29 A)
CREATE PROCEDURE SYS_BATCH_RUN_TABLE_FAILED(IN p_run_id BIGINT, IN p_table VARCHAR(100), IN p_errno INT)
BEGIN
  UPDATE SYS_BATCH_RUN r JOIN SYS_BATCH_JOB j ON j.BATCH_JOB_ID = r.BATCH_JOB_ID
     SET r.FAILURE_CNT = r.FAILURE_CNT + 1, r.TARGET_CNT = r.TARGET_CNT + 1, r.LAST_PROGRESS_AT = NOW(6),
         r.FAILED_ITEM_JSON = JSON_ARRAY_APPEND(COALESCE(r.FAILED_ITEM_JSON, JSON_ARRAY()), '$', JSON_OBJECT('key', CONCAT('TABLE:', p_table), 'error', CAST(p_errno AS CHAR))),
         r.UPDATED_BY_TYPE_CD = 'BATCH', r.UPDATED_BY = j.JOB_CD, r.UPDATED_AT = NOW(6)
   WHERE r.BATCH_RUN_ID = p_run_id AND r.BATCH_RUN_STATUS_CD = 'RUNNING';
END$$

-- 시스템 보관 기한 정리 SYS_RETENTION_PURGE (매일 04:55): 조건은 V14와 같다 (SY-13 A, SY-19 A, SY-73 A, SY-74 A, SY-80 A, BT-32 A)
CREATE PROCEDURE SYS_RETENTION_PURGE_RUN(IN p_trigger VARCHAR(20), IN p_admin BIGINT, IN p_base_dt DATE, IN p_rerun_of BIGINT)
BEGIN
  DECLARE v_run BIGINT DEFAULT NULL;
  DECLARE n INT DEFAULT 0;
  DECLARE v_failed INT DEFAULT 0;
  DECLARE v_codes INT DEFAULT 0;
  DECLARE v_members INT DEFAULT 0;
  DECLARE v_styles INT DEFAULT 0;
  DECLARE v_archives INT DEFAULT 0;
  DECLARE k_code INT;
  DECLARE k_member INT;
  DECLARE EXIT HANDLER FOR SQLEXCEPTION
  BEGIN
    GET DIAGNOSTICS CONDITION 1 @bat_errno = MYSQL_ERRNO, @bat_msg = MESSAGE_TEXT;
    CALL SYS_BATCH_RUN_END(v_run, 'FAILED', CONCAT(@bat_errno, ': ', @bat_msg), NULL);
  END;
  CALL SYS_BATCH_RUN_START('SYS_RETENTION_PURGE', COALESCE(p_base_dt, CURDATE()), p_trigger, p_admin, p_rerun_of, v_run);
  IF v_run IS NOT NULL THEN
    BEGIN
      DECLARE EXIT HANDLER FOR SQLEXCEPTION
      BEGIN
        GET DIAGNOSTICS CONDITION 1 @bat_errno = MYSQL_ERRNO;
        SET v_failed = v_failed + 1; CALL SYS_BATCH_RUN_TABLE_FAILED(v_run, 'SYS_VERIFICATION_CODE', @bat_errno);
      END;
      CALL SYS_POLICY_INT('SYSTEM_POLICY', 'VERIFICATION_CODE_RETENTION_PERIOD', k_code);
      REPEAT
        DELETE FROM SYS_VERIFICATION_CODE WHERE COALESCE(VERIFIED_AT, INVALIDATED_AT, EXPIRES_AT) < NOW(6) - INTERVAL k_code DAY LIMIT 1000;
        SET n = ROW_COUNT(); SET v_codes = v_codes + n; CALL SYS_BATCH_RUN_PROGRESS(v_run, n);
      UNTIL n < 1000 END REPEAT;
    END;
    BEGIN
      DECLARE EXIT HANDLER FOR SQLEXCEPTION
      BEGIN
        GET DIAGNOSTICS CONDITION 1 @bat_errno = MYSQL_ERRNO;
        SET v_failed = v_failed + 1; CALL SYS_BATCH_RUN_TABLE_FAILED(v_run, 'SYS_STATUS_HIST(MBR_MEMBER)', @bat_errno);
      END;
      CALL SYS_POLICY_INT('SYSTEM_POLICY', 'MEMBER_STATUS_HIST_RETENTION_PERIOD', k_member);
      REPEAT
        DELETE FROM SYS_STATUS_HIST
         WHERE TARGET_TABLE_NM = 'MBR_MEMBER'
           AND TARGET_ROW_ID IN (SELECT MEMBER_ID FROM MBR_MEMBER WHERE MEMBER_STATUS_CD = 'WITHDRAWN' AND WITHDRAWN_AT < CURDATE() - INTERVAL k_member YEAR) LIMIT 1000;
        SET n = ROW_COUNT(); SET v_members = v_members + n; CALL SYS_BATCH_RUN_PROGRESS(v_run, n);
      UNTIL n < 1000 END REPEAT;
    END;
    BEGIN
      DECLARE EXIT HANDLER FOR SQLEXCEPTION
      BEGIN
        GET DIAGNOSTICS CONDITION 1 @bat_errno = MYSQL_ERRNO;
        SET v_failed = v_failed + 1; CALL SYS_BATCH_RUN_TABLE_FAILED(v_run, 'SYS_STATUS_HIST(PRD_STYLE)', @bat_errno);
      END;
      REPEAT
        DELETE FROM SYS_STATUS_HIST
         WHERE TARGET_TABLE_NM = 'PRD_STYLE'
           AND TARGET_ROW_ID IN (SELECT SOURCE_ROW_ID FROM SYS_RETIRED_KEY WHERE RETIRED_KEY_TYPE_CD = 'STYLE_NO' AND SOURCE_TABLE_NM = 'PRD_STYLE'
                                AND RETIREMENT_REASON_CD = 'PRE_APPROVAL_DELETE' AND CREATED_AT < CURDATE() - INTERVAL 1 YEAR) LIMIT 1000;
        SET n = ROW_COUNT(); SET v_styles = v_styles + n; CALL SYS_BATCH_RUN_PROGRESS(v_run, n);
      UNTIL n < 1000 END REPEAT;
    END;
    BEGIN
      DECLARE EXIT HANDLER FOR SQLEXCEPTION
      BEGIN
        GET DIAGNOSTICS CONDITION 1 @bat_errno = MYSQL_ERRNO;
        SET v_failed = v_failed + 1; CALL SYS_BATCH_RUN_TABLE_FAILED(v_run, 'SYS_PII_ARCHIVE', @bat_errno);
      END;
      REPEAT
        DELETE FROM SYS_PII_ARCHIVE WHERE PII_RETENTION_END_DT < CURDATE() LIMIT 1000;
        SET n = ROW_COUNT(); SET v_archives = v_archives + n; CALL SYS_BATCH_RUN_PROGRESS(v_run, n);
      UNTIL n < 1000 END REPEAT;
    END;
    CALL SYS_BATCH_RUN_END(v_run, CASE v_failed WHEN 0 THEN 'SUCCEEDED' WHEN 4 THEN 'FAILED' ELSE 'PARTIALLY_FAILED' END,
         IF(v_failed = 0, NULL, CONCAT('실패한 단계 ', v_failed, '개 (전체 4개), 실패 건 목록 참조')),
         JSON_OBJECT('verificationCodes', v_codes, 'memberStatusHists', v_members, 'deletedStyleStatusHists', v_styles, 'piiArchives', v_archives));
  END IF;
END$$

-- 월 파티션 추가·제거 PARTITION_MAINTENANCE (매월 1일 01:00): 대상 테이블과 보관 기간은 V14와 같다 (BT-19 A, BT-34 A, SY-11 A, SY-43 A, C-261 A)
CREATE PROCEDURE PARTITION_MAINTENANCE_RUN(IN p_trigger VARCHAR(20), IN p_admin BIGINT, IN p_base_dt DATE, IN p_rerun_of BIGINT)
BEGIN
  DECLARE v_run BIGINT DEFAULT NULL;
  DECLARE i INT DEFAULT 1;
  DECLARE v_failed INT DEFAULT 0;
  DECLARE v_table VARCHAR(64);
  DECLARE v_group, v_key VARCHAR(50);
  DECLARE v_unit, v_keep, v_added, v_dropped INT;
  DECLARE v_summary JSON DEFAULT JSON_OBJECT();
  DECLARE EXIT HANDLER FOR SQLEXCEPTION
  BEGIN
    GET DIAGNOSTICS CONDITION 1 @bat_errno = MYSQL_ERRNO, @bat_msg = MESSAGE_TEXT;
    CALL SYS_BATCH_RUN_END(v_run, 'FAILED', CONCAT(@bat_errno, ': ', @bat_msg), NULL);
  END;
  CALL SYS_BATCH_RUN_START('PARTITION_MAINTENANCE', COALESCE(p_base_dt, CURDATE()), p_trigger, p_admin, p_rerun_of, v_run);
  IF v_run IS NOT NULL THEN
    WHILE i <= 5 DO
      -- 정책값의 단위: 년이면 12, 개월이면 1. 다운로드 대상 상세는 접속 기록과 같은 기간이다 (SY-11 A)
      SET v_table = ELT(i, 'SYS_PII_ACCESS_LOG', 'MBR_EXTERNAL_IDENTITY_LOG', 'SYS_ADMIN_ACTION_LOG', 'SYS_DATA_CHANGE_LOG', 'SYS_PII_ACCESS_LOG_SUBJECT'),
          v_group = IF(i = 2, 'PII_RETENTION_REASON', 'SYSTEM_POLICY'), v_unit = IF(i = 2, 1, 12),
          v_key = ELT(i, 'PII_ACCESS_LOG_RETENTION_PERIOD', 'EXTERNAL_INTERFACE_LOG', 'ADMIN_ACTION_LOG_RETENTION_PERIOD', 'DATA_CHANGE_LOG_RETENTION_PERIOD', 'PII_ACCESS_LOG_RETENTION_PERIOD'),
          v_added = NULL, v_dropped = NULL;
      BEGIN
        DECLARE EXIT HANDLER FOR SQLEXCEPTION
        BEGIN
          GET DIAGNOSTICS CONDITION 1 @bat_errno = MYSQL_ERRNO;
          SET v_failed = v_failed + 1, v_added = NULL, v_dropped = NULL; CALL SYS_BATCH_RUN_TABLE_FAILED(v_run, v_table, @bat_errno);
        END;
        CALL SYS_POLICY_INT(v_group, v_key, v_keep);
        CALL SYS_PARTITION_MAINTAIN(v_table, v_keep * v_unit, v_added, v_dropped);
        CALL SYS_BATCH_RUN_PROGRESS(v_run, v_added + v_dropped);
      END;
      SET v_summary = JSON_SET(v_summary, CONCAT('$.', v_table), JSON_OBJECT('added', v_added, 'dropped', v_dropped)), i = i + 1;
    END WHILE;
    CALL SYS_BATCH_RUN_END(v_run, CASE v_failed WHEN 0 THEN 'SUCCEEDED' WHEN 5 THEN 'FAILED' ELSE 'PARTIALLY_FAILED' END,
         IF(v_failed = 0, NULL, CONCAT('실패한 테이블 ', v_failed, '개 (전체 5개), 실패 건 목록 참조')), v_summary);
  END IF;
END$$

DELIMITER ;
