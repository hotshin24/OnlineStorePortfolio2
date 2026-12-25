-- V306__sys_search_log_partitions.sql: 월 파티션 관리에 검색어 기록(1년)을 더함 (SYSTEM_POLICY의 SEARCH_KEYWORD_LOG_RETENTION: SY-23 A, 검색-임시 A)
-- tools/pdfgen/ddl/next/procs.py가 1차 프로시저에 문장을 끼워 만든다. 손으로 고치지 않는다 (주인 2번, 문장은 8번).

SET NAMES utf8mb4;


-- V34__sys_purge_continue_on_error.sql의 PARTITION_MAINTENANCE_RUN에 더함
DROP PROCEDURE PARTITION_MAINTENANCE_RUN;
DELIMITER $$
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
    WHILE i <= 11 DO
      -- 정책값의 단위: 년이면 12, 개월이면 1. 다운로드 대상 상세는 접속 기록과 같은 기간이다 (SY-11 A)
      SET v_table = ELT(i, 'SYS_PII_ACCESS_LOG', 'MBR_EXTERNAL_IDENTITY_LOG', 'SYS_ADMIN_ACTION_LOG', 'SYS_DATA_CHANGE_LOG', 'SYS_PII_ACCESS_LOG_SUBJECT',
                        'DLV_COURIER_INTERFACE_LOG', 'DLV_SHIPMENT_TRACKING_EVENT', 'DLV_PICKUP_TRACKING_EVENT',
                        'PAY_PG_API_LOG', 'PAY_PG_METRIC_5MIN', 'SYS_SEARCH_KEYWORD_LOG'),
          v_group = CASE i WHEN 2 THEN 'PII_RETENTION_REASON' WHEN 6 THEN 'DELIVERY_POLICY' WHEN 9 THEN 'PAYMENT_POLICY' WHEN 10 THEN 'PAYMENT_POLICY' ELSE 'SYSTEM_POLICY' END, v_unit = IF(i IN (2, 6, 7, 8, 9), 1, 12),
          v_key = ELT(i, 'PII_ACCESS_LOG_RETENTION_PERIOD', 'EXTERNAL_INTERFACE_LOG', 'ADMIN_ACTION_LOG_RETENTION_PERIOD', 'DATA_CHANGE_LOG_RETENTION_PERIOD', 'PII_ACCESS_LOG_RETENTION_PERIOD', 'COURIER_LOG_RETENTION',
                      NULL, NULL, 'PG_API_LOG_RETENTION', 'PG_PERF_AGG_RETENTION', 'SEARCH_KEYWORD_LOG_RETENTION'),
          v_added = NULL, v_dropped = NULL;
      BEGIN
        DECLARE EXIT HANDLER FOR SQLEXCEPTION
        BEGIN
          GET DIAGNOSTICS CONDITION 1 @bat_errno = MYSQL_ERRNO;
          SET v_failed = v_failed + 1, v_added = NULL, v_dropped = NULL; CALL SYS_BATCH_RUN_TABLE_FAILED(v_run, v_table, @bat_errno);
        END;
        -- 추적 이벤트 2개는 정책값 없이 12개월로 정해져 있다 (DC-14 B, DC-191 A)
        IF v_key IS NULL THEN SET v_keep = 12; ELSE CALL SYS_POLICY_INT(v_group, v_key, v_keep); END IF;
        CALL SYS_PARTITION_MAINTAIN(v_table, v_keep * v_unit, v_added, v_dropped);
        CALL SYS_BATCH_RUN_PROGRESS(v_run, v_added + v_dropped);
      END;
      SET v_summary = JSON_SET(v_summary, CONCAT('$.', v_table), JSON_OBJECT('added', v_added, 'dropped', v_dropped)), i = i + 1;
    END WHILE;
    CALL SYS_BATCH_RUN_END(v_run, CASE v_failed WHEN 0 THEN 'SUCCEEDED' WHEN 11 THEN 'FAILED' ELSE 'PARTIALLY_FAILED' END,
         IF(v_failed = 0, NULL, CONCAT('실패한 테이블 ', v_failed, '개 (전체 11개), 실패 건 목록 참조')), v_summary);
  END IF;
END$$
DELIMITER ;
