-- V38__purge_keep_unfinished.sql: 정리 작업 3개가 끝나지 않은 일이 있는 행을 지우지 않게 함 (안정화 과제 STB-93)
-- 손으로 쓴 파일이다 (DDL 생성기 출력 아님). 사용자 조건(2026-12-25, 결정 대기 37번 답): 지우는 대상에 끝나지 않은 업무와 보존 의무가 있는 기록이 없어야 한다.
-- 기간과 지우는 표는 그대로이고 빼는 조건만 더했다. 근거와 시험은 docs/db/stabilization/파기대상_검증_2026-12-25.md
--  · 결제 만료 주문 30일 삭제(V17): 승인됐거나 결과를 모르는 결제, 열린 예외 처리, 처리 안 된 웹훅이 있으면 남김
--  · 주문 10년 삭제(V26): 끝나지 않은 환불·반품 신청·결제, 열린 예외 처리, 처리 안 된 웹훅이 있으면 남김. 지우는 순서(ORD_TEN_YEAR_PURGE_ONE)는 바꾸지 않음
--  · 배치 실행 이력(V26): 돌고 있는 실행이 다시 돌리는 원래 실행은 남김
-- 남긴 주문 수는 결과 요약의 skippedUnfinishedOrders에 적는다.

SET NAMES utf8mb4;

DROP PROCEDURE ORD_EXPIRED_ORDER_PURGE_RUN;
DROP PROCEDURE ORD_TEN_YEAR_PURGE_RUN;
DROP PROCEDURE BATCH_RUN_PURGE_RUN;

DELIMITER $$

CREATE PROCEDURE ORD_EXPIRED_ORDER_PURGE_RUN(IN p_trigger VARCHAR(20), IN p_admin BIGINT, IN p_base_dt DATE, IN p_rerun_of BIGINT)
BEGIN
  DECLARE v_run BIGINT DEFAULT NULL;
  DECLARE v_today DATE DEFAULT CURDATE();   -- 실행 내내 같은 기준 날짜 (2번 설계 확정 1장)
  DECLARE v_deleted INT DEFAULT 0;
  DECLARE v_skipped INT DEFAULT 0;
  DECLARE v_unfinished INT DEFAULT 0;   -- 끝나지 않은 일이 있어 남긴 주문
  DECLARE v_lockfail INT DEFAULT 0;
  DECLARE v_skipped_nos JSON;
  DECLARE v_last BIGINT DEFAULT 0;
  DECLARE v_n INT DEFAULT 0;
  DECLARE v_batches INT DEFAULT 0;
  DECLARE v_batch_deleted INT DEFAULT 0;
  DECLARE v_deadline DATETIME(6);
  DECLARE v_stopped INT DEFAULT 0;
  DECLARE v_remaining INT DEFAULT 0;
  DECLARE EXIT HANDLER FOR SQLEXCEPTION
  BEGIN
    GET DIAGNOSTICS CONDITION 1 @bat_errno = MYSQL_ERRNO, @bat_msg = MESSAGE_TEXT;
    ROLLBACK;
    DROP TEMPORARY TABLE IF EXISTS TMP_ORD_EXP_ORDER, TMP_ORD_EXP_HOOK;
    CALL SYS_BATCH_RUN_END(v_run, 'FAILED', CONCAT(@bat_errno, ': ', @bat_msg),
         JSON_OBJECT('deletedOrders', v_deleted, 'skippedReferencedOrders', v_skipped, 'skippedUnfinishedOrders', v_unfinished, 'skippedOrderNos', COALESCE(v_skipped_nos, JSON_ARRAY()),
                     'lockTimeoutOrders', v_lockfail, 'batchCnt', v_batches));
  END;
  SET SESSION TRANSACTION ISOLATION LEVEL READ COMMITTED;   -- 대상 고르기가 원본 행을 잠그지 않게 (머리 주석 "격리 수준")
  SET v_skipped_nos = JSON_ARRAY();
  CALL SYS_BATCH_RUN_START('ORD_EXPIRED_ORDER_PURGE', COALESCE(p_base_dt, v_today), p_trigger, p_admin, p_rerun_of, v_run);
  IF v_run IS NOT NULL THEN
    SELECT r.STARTED_AT + INTERVAL GREATEST(j.EXECUTION_LIMIT_MINUTE_CNT - 5, 0) MINUTE INTO v_deadline
      FROM SYS_BATCH_RUN r JOIN SYS_BATCH_JOB j ON j.BATCH_JOB_ID = r.BATCH_JOB_ID WHERE r.BATCH_RUN_ID = v_run;
    -- 커서를 열어 둔 채 지우지 않도록 묶음마다 대상 번호를 먼저 담는다
    DROP TEMPORARY TABLE IF EXISTS TMP_ORD_EXP_ORDER, TMP_ORD_EXP_HOOK;
    CREATE TEMPORARY TABLE TMP_ORD_EXP_ORDER (ORDER_ID BIGINT PRIMARY KEY) ENGINE = InnoDB;
    -- 처리가 끝나지 않은 PG 웹훅이 가리키는 주문. 결제번호에는 인덱스가 없어 실행마다 한 번만 모은다
    CREATE TEMPORARY TABLE TMP_ORD_EXP_HOOK (ORDER_ID BIGINT PRIMARY KEY) ENGINE = InnoDB;
    INSERT IGNORE INTO TMP_ORD_EXP_HOOK
      SELECT p.ORDER_ID FROM PAY_PG_WEBHOOK_INBOX w JOIN PAY_PAYMENT p ON p.PAYMENT_NO = w.PAYMENT_NO
       WHERE w.WEBHOOK_PROCESSING_STATUS_CD NOT IN ('APPLIED', 'IGNORED', 'SIGNATURE_INVALID') AND p.ORDER_ID IS NOT NULL
      UNION
      SELECT p.ORDER_ID FROM PAY_PG_WEBHOOK_INBOX w JOIN PAY_PAYMENT p ON p.PAYMENT_ID = w.MATCHED_PAYMENT_ID
       WHERE w.WEBHOOK_PROCESSING_STATUS_CD NOT IN ('APPLIED', 'IGNORED', 'SIGNATURE_INVALID') AND p.ORDER_ID IS NOT NULL;
    each_batch: LOOP
      IF v_batches > 0 AND NOW(6) >= v_deadline THEN
        SET v_stopped = 1;
        LEAVE each_batch;
      END IF;
      DELETE FROM TMP_ORD_EXP_ORDER;
      -- 키 범위 커서: 앞 묶음에서 건너뛴 주문 다음 ID부터 (IM-960 A)
      INSERT INTO TMP_ORD_EXP_ORDER
        SELECT o.ORDER_ID FROM ORD_ORDER o JOIN ORD_ORDER_DETAIL d ON d.ORDER_ID = o.ORDER_ID
         WHERE o.ORDER_STATUS_CD = 'PAYMENT_EXPIRED' AND d.PII_RETENTION_END_DT < v_today AND o.ORDER_ID > v_last
         ORDER BY o.ORDER_ID LIMIT 500;
      SET v_n = ROW_COUNT();
      SET v_batches = v_batches + 1;
      IF v_n = 0 THEN LEAVE each_batch; END IF;
      SET v_batch_deleted = 0;

      BEGIN
        DECLARE v_id BIGINT;
        DECLARE v_end INT DEFAULT 0;
        DECLARE c2 CURSOR FOR SELECT ORDER_ID FROM TMP_ORD_EXP_ORDER ORDER BY ORDER_ID;
        DECLARE CONTINUE HANDLER FOR NOT FOUND SET v_end = 1;
        OPEN c2;
        each_order: LOOP
          FETCH c2 INTO v_id;
          IF v_end = 1 THEN LEAVE each_order; END IF;
          one_order: BEGIN
            -- 이 주문만 되돌리고 다음으로 (잠금 대기 한도·교착)
            DECLARE EXIT HANDLER FOR 1205, 1213
            BEGIN
              ROLLBACK;
              SET v_lockfail = v_lockfail + 1;
            END;
            START TRANSACTION;
            -- 주문 행을 잠그고 아직 대상인지 다시 본다
            IF EXISTS (SELECT 1 FROM ORD_ORDER o JOIN ORD_ORDER_DETAIL d ON d.ORDER_ID = o.ORDER_ID
                        WHERE o.ORDER_ID = v_id AND o.ORDER_STATUS_CD = 'PAYMENT_EXPIRED' AND d.PII_RETENTION_END_DT < v_today FOR UPDATE) THEN
              IF EXISTS (SELECT 1 FROM SYS_NOTIFICATION_SEND WHERE ORDER_ID = v_id)
                 OR EXISTS (SELECT 1 FROM PAY_REFUND_REQUEST WHERE ORDER_ID = v_id)
                 OR EXISTS (SELECT 1 FROM PAY_PAYMENT_REFUND c JOIN PAY_PAYMENT p ON p.PAYMENT_ID = c.PAYMENT_ID WHERE p.ORDER_ID = v_id) THEN
                SET v_skipped = v_skipped + 1;
                IF JSON_LENGTH(v_skipped_nos) < 10 THEN
                  SET v_skipped_nos = JSON_ARRAY_APPEND(v_skipped_nos, '$', (SELECT ORDER_NO FROM ORD_ORDER WHERE ORDER_ID = v_id));
                END IF;
              -- 끝나지 않은 일: 승인됐거나 결과를 모르는 결제, 열린 예외 처리, 처리 안 된 웹훅
              ELSEIF EXISTS (SELECT 1 FROM PAY_PAYMENT WHERE ORDER_ID = v_id AND PAYMENT_STATUS_CD IN ('APPROVED', 'UNKNOWN', 'AUTHENTICATED', 'WAITING_DEPOSIT'))
                 OR EXISTS (SELECT 1 FROM PAY_PAYMENT p JOIN PAY_PAYMENT_PROCESSING x ON x.PAYMENT_ID = p.PAYMENT_ID
                             WHERE p.ORDER_ID = v_id AND x.MANUAL_CHECK_REQUIRED_YN = 'Y' AND x.MANUAL_CHECK_RESOLVED_AT IS NULL)
                 OR EXISTS (SELECT 1 FROM TMP_ORD_EXP_HOOK WHERE ORDER_ID = v_id) THEN
                SET v_unfinished = v_unfinished + 1;
                IF JSON_LENGTH(v_skipped_nos) < 10 THEN
                  SET v_skipped_nos = JSON_ARRAY_APPEND(v_skipped_nos, '$', (SELECT ORDER_NO FROM ORD_ORDER WHERE ORDER_ID = v_id));
                END IF;
              ELSE
                INSERT INTO SYS_RETIRED_KEY (RETIRED_KEY_TYPE_CD, RETIRED_KEY_VAL, SOURCE_TABLE_NM, SOURCE_ROW_ID, RETIREMENT_REASON_CD, SOURCE_CREATED_AT,
                                              CREATED_BY_TYPE_CD, CREATED_BY, CREATED_AT)
                  SELECT 'ORDER_NO', ORDER_NO, 'ORD_ORDER', ORDER_ID, 'PAYMENT_EXPIRED_DELETE', CREATED_AT, 'BATCH', 'ORD_EXPIRED_ORDER_PURGE', NOW(6)
                    FROM ORD_ORDER WHERE ORDER_ID = v_id;
                INSERT INTO SYS_RETIRED_KEY (RETIRED_KEY_TYPE_CD, RETIRED_KEY_VAL, SOURCE_TABLE_NM, SOURCE_ROW_ID, RETIREMENT_REASON_CD, SOURCE_CREATED_AT,
                                              CREATED_BY_TYPE_CD, CREATED_BY, CREATED_AT)
                  SELECT 'PAYMENT_NO', PAYMENT_NO, 'PAY_PAYMENT', PAYMENT_ID, 'PAYMENT_EXPIRED_DELETE', CREATED_AT, 'BATCH', 'ORD_EXPIRED_ORDER_PURGE', NOW(6)
                    FROM PAY_PAYMENT WHERE ORDER_ID = v_id;
                DELETE FROM PAY_CASH_RECEIPT WHERE PAYMENT_ID IN (SELECT PAYMENT_ID FROM PAY_PAYMENT WHERE ORDER_ID = v_id) ORDER BY CASH_RECEIPT_ID DESC;
                DELETE FROM PAY_PAYMENT_SUPPLEMENT WHERE PAYMENT_ID IN (SELECT PAYMENT_ID FROM PAY_PAYMENT WHERE ORDER_ID = v_id);
                DELETE FROM PAY_PAYMENT_PROCESSING WHERE PAYMENT_ID IN (SELECT PAYMENT_ID FROM PAY_PAYMENT WHERE ORDER_ID = v_id);
                DELETE FROM PAY_PAYMENT_METHOD_DETAIL WHERE PAYMENT_ID IN (SELECT PAYMENT_ID FROM PAY_PAYMENT WHERE ORDER_ID = v_id);
                DELETE FROM PAY_PAYMENT WHERE ORDER_ID = v_id;
                DELETE FROM ORD_ORDER_ITEM_DETAIL WHERE ORDER_ITEM_ID IN (SELECT ORDER_ITEM_ID FROM ORD_ORDER_ITEM WHERE ORDER_ID = v_id);
                DELETE FROM ORD_ORDER_ITEM_STATUS_HIST WHERE ORDER_ITEM_ID IN (SELECT ORDER_ITEM_ID FROM ORD_ORDER_ITEM WHERE ORDER_ID = v_id)
                 ORDER BY ORDER_ITEM_STATUS_HIST_ID DESC;
                DELETE FROM ORD_ORDER_RECORD WHERE ORDER_ID = v_id ORDER BY ORDER_RECORD_ID DESC;
                DELETE FROM ORD_ORDER_ITEM WHERE ORDER_ID = v_id;
                DELETE FROM ORD_MEMBER_ORDER_DETAIL WHERE ORDER_ID = v_id;
                DELETE FROM ORD_ORDER_DETAIL WHERE ORDER_ID = v_id;
                DELETE FROM ORD_ORDER WHERE ORDER_ID = v_id;
                SET v_deleted = v_deleted + 1;
                SET v_batch_deleted = v_batch_deleted + 1;
              END IF;
            END IF;
            COMMIT;
          END one_order;
        END LOOP;
        CLOSE c2;
      END;
      SELECT MAX(ORDER_ID) INTO v_last FROM TMP_ORD_EXP_ORDER;
      CALL SYS_BATCH_RUN_PROGRESS(v_run, v_batch_deleted);
      IF v_n < 500 THEN LEAVE each_batch; END IF;
    END LOOP;
    DROP TEMPORARY TABLE IF EXISTS TMP_ORD_EXP_ORDER, TMP_ORD_EXP_HOOK;
    IF v_stopped = 1 THEN
      SELECT COUNT(*) INTO v_remaining FROM ORD_ORDER o JOIN ORD_ORDER_DETAIL d ON d.ORDER_ID = o.ORDER_ID
       WHERE o.ORDER_STATUS_CD = 'PAYMENT_EXPIRED' AND d.PII_RETENTION_END_DT < v_today AND o.ORDER_ID > v_last;
      IF v_remaining = 0 THEN SET v_stopped = 0; END IF;
    END IF;
    -- 실패 건수 = 남은 대상 + 잠금 대기, 건너뜀 = 참조가 있어 건너뛴 주문 (CK_SYS_BATCH_RUN_PARTIAL_FAILED, CK_SYS_BATCH_RUN_COUNTS)
    UPDATE SYS_BATCH_RUN SET FAILURE_CNT = v_remaining + v_lockfail, SKIP_CNT = v_skipped + v_unfinished,
                             TARGET_CNT = SUCCESS_CNT + v_remaining + v_lockfail + v_skipped + v_unfinished
     WHERE BATCH_RUN_ID = v_run;
    CALL SYS_BATCH_RUN_END(v_run, IF(v_stopped = 1 OR v_lockfail > 0, 'PARTIALLY_FAILED', 'SUCCEEDED'),
         NULLIF(CONCAT_WS('; ', IF(v_stopped = 1, CONCAT('시간 한도로 멈춤, 남은 ', v_remaining, '건'), NULL),
                              IF(v_lockfail > 0, CONCAT('잠금 대기로 건너뜀 ', v_lockfail, '건'), NULL)), ''),
         JSON_OBJECT('deletedOrders', v_deleted, 'skippedReferencedOrders', v_skipped, 'skippedUnfinishedOrders', v_unfinished, 'skippedOrderNos', v_skipped_nos,
                     'lockTimeoutOrders', v_lockfail, 'remainingCnt', v_remaining, 'stoppedByTimeLimit', IF(v_stopped = 1, CAST('true' AS JSON), CAST('false' AS JSON)), 'batchCnt', v_batches));
  END IF;
END$$

CREATE PROCEDURE ORD_TEN_YEAR_PURGE_RUN(IN p_trigger VARCHAR(20), IN p_admin BIGINT, IN p_base_dt DATE, IN p_rerun_of BIGINT)
BEGIN
  DECLARE v_run BIGINT DEFAULT NULL;
  DECLARE v_last BIGINT DEFAULT 0;
  DECLARE v_id BIGINT;
  DECLARE v_orders INT DEFAULT 0;
  DECLARE v_ships INT DEFAULT 0;
  DECLARE v_refs INT DEFAULT 0;
  DECLARE v_pii INT DEFAULT 0;
  DECLARE v_open INT DEFAULT 0;   -- 끝나지 않은 일이 있어 남긴 주문
  DECLARE v_result VARCHAR(20);
  DECLARE v_n INT DEFAULT 0;
  DECLARE EXIT HANDLER FOR SQLEXCEPTION
  BEGIN
    GET DIAGNOSTICS CONDITION 1 @bat_errno = MYSQL_ERRNO, @bat_msg = MESSAGE_TEXT;
    ROLLBACK;
    DROP TEMPORARY TABLE IF EXISTS TMP_ORD10_SHIPMENT;
    CALL SYS_BATCH_RUN_END(v_run, 'FAILED', CONCAT(@bat_errno, ': ', @bat_msg), JSON_OBJECT('deletedOrders', v_orders, 'deletedShipments', v_ships));
  END;
  CALL SYS_BATCH_RUN_START('ORD_TEN_YEAR_PURGE', COALESCE(p_base_dt, CURDATE()), p_trigger, p_admin, p_rerun_of, v_run);
  IF v_run IS NOT NULL THEN
    DROP TEMPORARY TABLE IF EXISTS TMP_ORD10_SHIPMENT;
    CREATE TEMPORARY TABLE TMP_ORD10_SHIPMENT (SHIPMENT_ID BIGINT PRIMARY KEY) ENGINE = InnoDB;
    each_order: LOOP
      -- 10년이 지난 다음 주문 (건너뛴 주문을 다시 잡지 않게 번호 순으로 나아간다)
      SET v_id = (SELECT MIN(ORDER_ID) FROM ORD_ORDER WHERE ORDER_ID > v_last AND ORDERED_AT < CURDATE() - INTERVAL 10 YEAR);
      IF v_id IS NULL THEN LEAVE each_order; END IF;
      SET v_last = v_id;
      START TRANSACTION;
      SELECT ORDER_ID INTO @ord_lock FROM ORD_ORDER WHERE ORDER_ID = v_id FOR UPDATE;
      IF NOT EXISTS (SELECT 1 FROM ORD_ORDER_DETAIL WHERE ORDER_ID = v_id AND PII_PURGED_AT IS NOT NULL) THEN
        SET v_result = 'PII'; SET v_pii = v_pii + 1;   -- 개인정보 파기가 먼저다 (ORD_PII_PURGE)
      -- 끝나지 않은 일: 환불, 반품 신청, 결과를 모르는 결제, 열린 예외 처리(결제, 환불, 출고 요청, 출고, 운송장), 처리 안 된 웹훅
      ELSEIF EXISTS (SELECT 1 FROM PAY_REFUND_REQUEST WHERE ORDER_ID = v_id AND REFUND_REQUEST_STATUS_CD <> 'COMPLETED')
          OR EXISTS (SELECT 1 FROM CLM_CLAIM WHERE ORDER_ID = v_id AND CLAIM_STATUS_CD NOT IN ('COMPLETED', 'WITHDRAWN', 'REJECTED'))
          OR EXISTS (SELECT 1 FROM PAY_PAYMENT WHERE ORDER_ID = v_id AND PAYMENT_STATUS_CD IN ('UNKNOWN', 'AUTHENTICATED', 'WAITING_DEPOSIT'))
          OR EXISTS (SELECT 1 FROM PAY_PAYMENT p JOIN PAY_PAYMENT_PROCESSING x ON x.PAYMENT_ID = p.PAYMENT_ID
                      WHERE p.ORDER_ID = v_id AND x.MANUAL_CHECK_REQUIRED_YN = 'Y' AND x.MANUAL_CHECK_RESOLVED_AT IS NULL)
          OR EXISTS (SELECT 1 FROM PAY_PAYMENT p JOIN PAY_PAYMENT_REFUND c ON c.PAYMENT_ID = p.PAYMENT_ID JOIN PAY_PAYMENT_REFUND_DETAIL x ON x.PAYMENT_REFUND_ID = c.PAYMENT_REFUND_ID
                      WHERE p.ORDER_ID = v_id AND x.MANUAL_CHECK_REQUIRED_YN = 'Y' AND x.MANUAL_CHECK_RESOLVED_AT IS NULL)
          OR EXISTS (SELECT 1 FROM PAY_PAYMENT p JOIN PAY_PG_WEBHOOK_INBOX w ON w.MATCHED_PAYMENT_ID = p.PAYMENT_ID
                      WHERE p.ORDER_ID = v_id AND w.WEBHOOK_PROCESSING_STATUS_CD NOT IN ('APPLIED', 'IGNORED', 'SIGNATURE_INVALID'))
          OR EXISTS (SELECT 1 FROM DLV_SHIPMENT_REQUEST WHERE ORDER_ID = v_id AND MANUAL_CHECK_FLAGGED_AT IS NOT NULL AND MANUAL_CHECK_RESOLVED_AT IS NULL)
          OR EXISTS (SELECT 1 FROM DLV_SHIPMENT_REQUEST r JOIN DLV_SHIPMENT_REQUEST_ITEM i ON i.SHIPMENT_REQUEST_ID = r.SHIPMENT_REQUEST_ID
                       JOIN DLV_SHIPMENT_WAYBILL_ITEM wi ON wi.SHIPMENT_REQUEST_ITEM_ID = i.SHIPMENT_REQUEST_ITEM_ID
                       JOIN DLV_SHIPMENT_WAYBILL w ON w.SHIPMENT_WAYBILL_ID = wi.SHIPMENT_WAYBILL_ID JOIN DLV_SHIPMENT s ON s.SHIPMENT_ID = w.SHIPMENT_ID
                      WHERE r.ORDER_ID = v_id AND ((w.MANUAL_CHECK_FLAGGED_AT IS NOT NULL AND w.MANUAL_CHECK_RESOLVED_AT IS NULL)
                                                OR (s.MANUAL_CHECK_FLAGGED_AT IS NOT NULL AND s.MANUAL_CHECK_RESOLVED_AT IS NULL))) THEN
        SET v_result = 'UNFINISHED'; SET v_open = v_open + 1;
      ELSE
        CALL ORD_TEN_YEAR_PURGE_ONE(v_id, v_result, v_n);
        IF v_result = 'DELETED' THEN SET v_orders = v_orders + 1; SET v_ships = v_ships + v_n;
        ELSE SET v_refs = v_refs + 1; END IF;
      END IF;
      COMMIT;
      IF v_orders > 0 AND v_orders MOD 500 = 0 AND v_result = 'DELETED' THEN CALL SYS_BATCH_RUN_PROGRESS(v_run, 500); END IF;
    END LOOP;
    CALL SYS_BATCH_RUN_PROGRESS(v_run, v_orders MOD 500);
    DROP TEMPORARY TABLE IF EXISTS TMP_ORD10_SHIPMENT;
    CALL SYS_BATCH_RUN_END(v_run, 'SUCCEEDED', NULL,
         JSON_OBJECT('deletedOrders', v_orders, 'deletedShipments', v_ships, 'skippedReferencedOrders', v_refs, 'skippedUnfinishedOrders', v_open, 'skippedPersonalInfoNotPurged', v_pii));
  END IF;
END$$

CREATE PROCEDURE BATCH_RUN_PURGE_RUN(IN p_trigger VARCHAR(20), IN p_admin BIGINT, IN p_base_dt DATE, IN p_rerun_of BIGINT)
BEGIN
  DECLARE v_run BIGINT DEFAULT NULL;
  DECLARE n INT DEFAULT 0;
  DECLARE v_deleted INT DEFAULT 0;
  DECLARE k_default INT;
  DECLARE k_pii INT;
  DECLARE EXIT HANDLER FOR SQLEXCEPTION
  BEGIN
    GET DIAGNOSTICS CONDITION 1 @bat_errno = MYSQL_ERRNO, @bat_msg = MESSAGE_TEXT;
    DROP TEMPORARY TABLE IF EXISTS TMP_BATCH_RUN;
    CALL SYS_BATCH_RUN_END(v_run, 'FAILED', CONCAT(@bat_errno, ': ', @bat_msg), JSON_OBJECT('deletedRuns', v_deleted));
  END;
  CALL SYS_BATCH_RUN_START('BATCH_RUN_PURGE', COALESCE(p_base_dt, CURDATE()), p_trigger, p_admin, p_rerun_of, v_run);
  IF v_run IS NOT NULL THEN
    CALL SYS_POLICY_INT('BATCH_POLICY', 'DEFAULT_RUN_RETENTION_PERIOD', k_default);
    CALL SYS_POLICY_INT('BATCH_POLICY', 'PII_PURGE_RUN_RETENTION_PERIOD', k_pii);
    DROP TEMPORARY TABLE IF EXISTS TMP_BATCH_RUN;
    CREATE TEMPORARY TABLE TMP_BATCH_RUN (BATCH_RUN_ID BIGINT PRIMARY KEY) ENGINE = InnoDB;
    INSERT INTO TMP_BATCH_RUN
      WITH RECURSIVE
      -- 돌고 있는 실행과 그 실행이 다시 돌리는 원래 실행들은 남긴다
      keep_run AS (
        SELECT BATCH_RUN_ID, RERUN_OF_BATCH_RUN_ID FROM SYS_BATCH_RUN WHERE BATCH_RUN_STATUS_CD = 'RUNNING'
        UNION
        SELECT p.BATCH_RUN_ID, p.RERUN_OF_BATCH_RUN_ID FROM SYS_BATCH_RUN p JOIN keep_run k ON k.RERUN_OF_BATCH_RUN_ID = p.BATCH_RUN_ID),
      x AS (
        SELECT r.BATCH_RUN_ID FROM SYS_BATCH_RUN r JOIN SYS_BATCH_JOB j ON j.BATCH_JOB_ID = r.BATCH_JOB_ID
         WHERE r.STARTED_AT < CURDATE() - INTERVAL (CASE WHEN j.PII_PURGE_YN = 'Y' THEN k_pii ELSE COALESCE(j.RUN_RETENTION_MONTH_CNT, k_default) END) MONTH
           AND r.BATCH_RUN_ID NOT IN (SELECT BATCH_RUN_ID FROM keep_run)
        UNION
        SELECT c.BATCH_RUN_ID FROM SYS_BATCH_RUN c JOIN x ON c.RERUN_OF_BATCH_RUN_ID = x.BATCH_RUN_ID)
      SELECT BATCH_RUN_ID FROM x;
    -- 재실행은 원래 실행보다 번호가 크므로 큰 번호부터 지운다
    REPEAT
      DELETE FROM SYS_BATCH_RUN WHERE BATCH_RUN_ID IN (SELECT BATCH_RUN_ID FROM TMP_BATCH_RUN) ORDER BY BATCH_RUN_ID DESC LIMIT 1000;
      SET n = ROW_COUNT(); SET v_deleted = v_deleted + n; CALL SYS_BATCH_RUN_PROGRESS(v_run, n);
    UNTIL n < 1000 END REPEAT;
    DROP TEMPORARY TABLE IF EXISTS TMP_BATCH_RUN;
    CALL SYS_BATCH_RUN_END(v_run, 'SUCCEEDED', NULL, JSON_OBJECT('deletedRuns', v_deleted));
  END IF;
END$$

DELIMITER ;
