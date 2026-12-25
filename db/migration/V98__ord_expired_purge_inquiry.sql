-- V98__ord_expired_purge_inquiry.sql: 결제하지 않은 주문의 30일 삭제에 고객센터 문의 단계를 넣는다 (CL-215 A, CL-208 A, 사용자 승인 2026-12-25 08:26)
-- tools/pdfgen/cs/purge_p3.py가 V38__purge_keep_unfinished.sql의 ORD_EXPIRED_ORDER_PURGE_RUN에서 만든다. 손으로 고치지 않는다. 이벤트 EV_ORD_EXPIRED_ORDER_PURGE는 이름으로 부르므로 그대로다.
-- 바뀐 것: ① 문의에 시스템 메시지를 남기고 주문 칸을 비운 뒤 주문을 지운다 ② 주문 하나의 오류는 그 주문만 되돌리고 나머지를 계속한다(전에는 실행 전체가 실패).

SET NAMES utf8mb4;
DROP PROCEDURE ORD_EXPIRED_ORDER_PURGE_RUN;
DELIMITER $$
CREATE PROCEDURE ORD_EXPIRED_ORDER_PURGE_RUN(IN p_trigger VARCHAR(20), IN p_admin BIGINT, IN p_base_dt DATE, IN p_rerun_of BIGINT)
BEGIN
  DECLARE v_run BIGINT DEFAULT NULL;
  DECLARE v_today DATE DEFAULT CURDATE();   -- 실행 내내 같은 기준 날짜 (2번 설계 확정 1장)
  DECLARE v_deleted INT DEFAULT 0;
  DECLARE v_skipped INT DEFAULT 0;
  DECLARE v_unfinished INT DEFAULT 0;   -- 끝나지 않은 일이 있어 남긴 주문
  DECLARE v_lockfail INT DEFAULT 0;
  DECLARE v_errfail INT DEFAULT 0;
  DECLARE v_err_nos JSON;
  DECLARE v_inquiries INT DEFAULT 0;
  DECLARE v_batch_inquiries INT DEFAULT 0;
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
                     'lockTimeoutOrders', v_lockfail, 'errorOrders', v_errfail, 'errorOrderIds', COALESCE(v_err_nos, JSON_ARRAY()), 'unlinkedInquiries', v_inquiries, 'batchCnt', v_batches));
  END;
  SET SESSION TRANSACTION ISOLATION LEVEL READ COMMITTED;   -- 대상 고르기가 원본 행을 잠그지 않게 (머리 주석 "격리 수준")
  SET v_skipped_nos = JSON_ARRAY();
  SET v_err_nos = JSON_ARRAY();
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
            -- 그 밖의 오류도 이 주문만 되돌리고 다음 주문으로 간다 (CL-215 A 조건: 하나의 오류가 전체 파기를 멈추지 않게)
            DECLARE EXIT HANDLER FOR SQLEXCEPTION
            BEGIN
              GET DIAGNOSTICS CONDITION 1 @bat_errno = MYSQL_ERRNO;
              ROLLBACK;
              SET v_errfail = v_errfail + 1;
              IF JSON_LENGTH(v_err_nos) < 10 THEN
                SET v_err_nos = JSON_ARRAY_APPEND(v_err_nos, '$', JSON_OBJECT('orderId', v_id, 'errno', @bat_errno));
              END IF;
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
                -- [3차] 문의 (CL-215 A): 번호 순으로 잠그고, 고객과 상담원에게 보이는 시스템 메시지를 남긴 뒤 주문 칸만 비운다. 주문번호·이름·주소·금액은 남기지 않는다 (CL-208 A)
                INSERT INTO CLM_INQUIRY_MESSAGE (INQUIRY_ID, WRITER_TYPE_CD, CUSTOMER_VISIBLE_YN, SYSTEM_EVENT_CD, SYSTEM_EVENT_JSON, SENT_AT, CREATED_BY_TYPE_CD, CREATED_BY, CREATED_AT)
                  SELECT q.INQUIRY_ID, 'SYSTEM', 'Y', 'UNPAID_ORDER_DELETED',
                         JSON_OBJECT('expiredDt', DATE_FORMAT(o.PAYMENT_EXPIRED_AT, '%Y-%m-%d'), 'deletedDt', DATE_FORMAT(v_today, '%Y-%m-%d'),
                                     'paymentFailureReasonCd', (SELECT p.PAYMENT_FAILURE_REASON_CD FROM PAY_PAYMENT p WHERE p.ORDER_ID = o.ORDER_ID ORDER BY p.PAYMENT_ID DESC LIMIT 1),
                                     'salesChannelCd', o.SALES_CHANNEL_CD), NOW(6), 'BATCH', 'ORD_EXPIRED_ORDER_PURGE', NOW(6)
                    FROM ORD_ORDER o JOIN CLM_INQUIRY q ON q.ORDER_ID = o.ORDER_ID WHERE o.ORDER_ID = v_id ORDER BY q.INQUIRY_ID FOR UPDATE;
                SET v_batch_inquiries = ROW_COUNT();
                UPDATE CLM_INQUIRY SET ORDER_ID = NULL, ORDER_ITEM_ID = NULL, CLAIM_ID = NULL, ROW_VER = ROW_VER + 1,
                                       UPDATED_BY_TYPE_CD = 'BATCH', UPDATED_BY = 'ORD_EXPIRED_ORDER_PURGE', UPDATED_AT = NOW(6)
                 WHERE ORDER_ID = v_id ORDER BY INQUIRY_ID;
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
                SET v_inquiries = v_inquiries + v_batch_inquiries;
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
    UPDATE SYS_BATCH_RUN SET FAILURE_CNT = v_remaining + v_lockfail + v_errfail, SKIP_CNT = v_skipped + v_unfinished,
                             TARGET_CNT = SUCCESS_CNT + v_remaining + v_lockfail + v_errfail + v_skipped + v_unfinished
     WHERE BATCH_RUN_ID = v_run;
    CALL SYS_BATCH_RUN_END(v_run, IF(v_stopped = 1 OR v_lockfail > 0 OR v_errfail > 0, 'PARTIALLY_FAILED', 'SUCCEEDED'),
         NULLIF(CONCAT_WS('; ', IF(v_stopped = 1, CONCAT('시간 한도로 멈춤, 남은 ', v_remaining, '건'), NULL),
                              IF(v_lockfail > 0, CONCAT('잠금 대기로 건너뜀 ', v_lockfail, '건'), NULL),
                              IF(v_errfail > 0, CONCAT('오류로 건너뜀 ', v_errfail, '건'), NULL)), ''),
         JSON_OBJECT('deletedOrders', v_deleted, 'skippedReferencedOrders', v_skipped, 'skippedUnfinishedOrders', v_unfinished, 'skippedOrderNos', v_skipped_nos,
                     'lockTimeoutOrders', v_lockfail, 'errorOrders', v_errfail, 'errorOrderIds', COALESCE(v_err_nos, JSON_ARRAY()), 'unlinkedInquiries', v_inquiries, 'remainingCnt', v_remaining, 'stoppedByTimeLimit', IF(v_stopped = 1, CAST('true' AS JSON), CAST('false' AS JSON)), 'batchCnt', v_batches));
  END IF;
END$$
DELIMITER ;
