-- V17__ord_batch_events.sql: 주문 정리 작업 2개 (배치 BT-66 A·BT-67 A, 구현 결정 IM-458 A·IM-459 A)
-- 이 파일은 생성기 출력이 아니라 손으로 쓴 구현 파일이다 (V14~V16과 같은 방식). 작업 행은 V13 시드, 실행 이력은 V14 공통 프로시저가 쓴다.
--   ORD_EXPIRED_ORDER_PURGE (매일 03:45): 결제 만료 주문 중 보관 예정일(만료일 + 30일, 공통코드 CM-42 A)이 지난 주문을 지운다 (주문 3-5 A, IM-458 A).
--     주문 1건 = 트랜잭션 1개. 대상은 ORDER_ID 키 범위로 500건씩 고르기를 대상이 없을 때까지 반복한다(구현 IM-959 A, IM-960 A: 건너뛴 주문 다음 ID부터 계속 봄). 주문번호·결제번호는 재사용 금지 값(SYS_RETIRED_KEY, 사유 PAYMENT_EXPIRED_DELETE)으로 옮기고
--     결제 처리 정보·결제 수단 상세·결제 → 주문 상품 상세·상태 이력·처리 기록·주문 상품 → 회원 주문 상세·주문 상세 → 주문 순으로 지운다.
--     알림 발송·환불 요청·결제 취소가 가리키는 주문은 건너뛰고 결과 요약에 센다(건너뜀만 있으면 성공, 앞 10건 주문번호, IM-961 A). 재고 확보는 주문 상품 ID를 값으로만 가리켜 남는다.
--   ORD_PII_PURGE (매일 03:50): 주문 상세의 파기 예정일이 지난 주문의 개인정보를 같은 날 같은 트랜잭션에서 NULL로 바꾼다 (주문 10-1 A, IM-459 A).
--     대상 칸(고정 목록, 정의서와 대조하는 테스트가 있음): 주문 상세 수령인 이름·휴대폰 암호문·해시, 상세 주소, 공동현관 출입, 배송 요청, 배송지 해시 /
--     처리 기록 변경 전 개인정보 암호문 / 결제 수단 상세 휴대폰 암호문 / 출고 수령인 이름·휴대폰·상세 주소·배송 요청(출고 예정일은 묶인 주문이 모두 끝났을 때만 채워져
--     묶인 주문 중 가장 늦은 날이라, 그날이 지난 출고만). 도로명 주소·금액·상태·회원 ID는 남긴다. 탈퇴 회원 주문 분리 보관(SYS_PII_ARCHIVE)은 2차.
-- 두 작업 공통 (구현 IM-959 A, IM-962 A, 3번 세션 2026-12-22):
--   설계: docs/db/stabilization/2번_V17파기설계확정_2026-12-22.md. 기준 날짜는 실행 시작 때 한 번 읽은 CURDATE().
--   마감 = 실행 시작 + GREATEST(작업 행 EXECUTION_LIMIT_MINUTE_CNT − 5, 0)분. 단계(주문·출고)마다 두 번째 묶음부터 시작 전에 본다(단계마다 최소 한 묶음).
--   마감으로 멈추고 대상이 남으면 PARTIALLY_FAILED, 오류 요약 "시간 한도로 멈춤, 남은 n건", 결과 요약 remainingCnt·stoppedByTimeLimit.
--   주문 하나가 잠금 대기 한도(1205)·교착(1213)에 걸리면 그 주문만 되돌리고 lockTimeoutOrders로 센 뒤 다음 주문으로 넘어간다(실행은 PARTIALLY_FAILED, 다음 날 다시 집음).
--   격리 수준: 두 프로시저는 맨 앞에서 세션을 READ COMMITTED로 바꾼다(앱 연결과 같음, IM-787 A). 이벤트 세션은 서버 기본 REPEATABLE READ라
--     INSERT INTO 임시 테이블 … SELECT가 원본 행에 공유 잠금을 걸어, 주문 상세나 출고 하나가 오래 잠겨 있으면 1205가 주문별 처리기 밖에서 나 실행 전체가 FAILED였다
--     (1번 교차 검증 2026-12-24). READ COMMITTED에서는 대상 고르기가 잠그지 않고, 잠긴 주문은 주문별 처리기가 하나만 건너뛴다. 잠근 뒤 대상인지 다시 보는 것은 그대로다.
--   묶음마다 SYS_BATCH_RUN_PROGRESS로 진행 시각을 고친다(진행 정체 감시). 출고 개인정보는 SHIPMENT_ID 범위 500행 묶음마다 커밋한다.
-- 예: 2026-12-01 결제 만료 주문은 2026-12-31이 지난 2027-01-01 03:45에 지워진다. 2026-12-05 구매 확정 주문은 2031-12-05가 지난 다음 날 03:50에 개인정보를 지운다.

DELIMITER $$

CREATE PROCEDURE ORD_EXPIRED_ORDER_PURGE_RUN(IN p_trigger VARCHAR(20), IN p_admin BIGINT, IN p_base_dt DATE, IN p_rerun_of BIGINT)
BEGIN
  DECLARE v_run BIGINT DEFAULT NULL;
  DECLARE v_today DATE DEFAULT CURDATE();   -- 실행 내내 같은 기준 날짜 (2번 설계 확정 1장)
  DECLARE v_deleted INT DEFAULT 0;
  DECLARE v_skipped INT DEFAULT 0;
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
    DROP TEMPORARY TABLE IF EXISTS TMP_ORD_EXP_ORDER;
    CALL SYS_BATCH_RUN_END(v_run, 'FAILED', CONCAT(@bat_errno, ': ', @bat_msg),
         JSON_OBJECT('deletedOrders', v_deleted, 'skippedReferencedOrders', v_skipped, 'skippedOrderNos', COALESCE(v_skipped_nos, JSON_ARRAY()),
                     'lockTimeoutOrders', v_lockfail, 'batchCnt', v_batches));
  END;
  SET SESSION TRANSACTION ISOLATION LEVEL READ COMMITTED;   -- 대상 고르기가 원본 행을 잠그지 않게 (머리 주석 "격리 수준")
  SET v_skipped_nos = JSON_ARRAY();
  CALL SYS_BATCH_RUN_START('ORD_EXPIRED_ORDER_PURGE', COALESCE(p_base_dt, v_today), p_trigger, p_admin, p_rerun_of, v_run);
  IF v_run IS NOT NULL THEN
    SELECT r.STARTED_AT + INTERVAL GREATEST(j.EXECUTION_LIMIT_MINUTE_CNT - 5, 0) MINUTE INTO v_deadline
      FROM SYS_BATCH_RUN r JOIN SYS_BATCH_JOB j ON j.BATCH_JOB_ID = r.BATCH_JOB_ID WHERE r.BATCH_RUN_ID = v_run;
    -- 커서를 열어 둔 채 지우지 않도록 묶음마다 대상 번호를 먼저 담는다
    DROP TEMPORARY TABLE IF EXISTS TMP_ORD_EXP_ORDER;
    CREATE TEMPORARY TABLE TMP_ORD_EXP_ORDER (ORDER_ID BIGINT PRIMARY KEY) ENGINE = InnoDB;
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
    DROP TEMPORARY TABLE IF EXISTS TMP_ORD_EXP_ORDER;
    IF v_stopped = 1 THEN
      SELECT COUNT(*) INTO v_remaining FROM ORD_ORDER o JOIN ORD_ORDER_DETAIL d ON d.ORDER_ID = o.ORDER_ID
       WHERE o.ORDER_STATUS_CD = 'PAYMENT_EXPIRED' AND d.PII_RETENTION_END_DT < v_today AND o.ORDER_ID > v_last;
      IF v_remaining = 0 THEN SET v_stopped = 0; END IF;
    END IF;
    -- 실패 건수 = 남은 대상 + 잠금 대기, 건너뜀 = 참조가 있어 건너뛴 주문 (CK_SYS_BATCH_RUN_PARTIAL_FAILED, CK_SYS_BATCH_RUN_COUNTS)
    UPDATE SYS_BATCH_RUN SET FAILURE_CNT = v_remaining + v_lockfail, SKIP_CNT = v_skipped,
                             TARGET_CNT = SUCCESS_CNT + v_remaining + v_lockfail + v_skipped
     WHERE BATCH_RUN_ID = v_run;
    CALL SYS_BATCH_RUN_END(v_run, IF(v_stopped = 1 OR v_lockfail > 0, 'PARTIALLY_FAILED', 'SUCCEEDED'),
         NULLIF(CONCAT_WS('; ', IF(v_stopped = 1, CONCAT('시간 한도로 멈춤, 남은 ', v_remaining, '건'), NULL),
                              IF(v_lockfail > 0, CONCAT('잠금 대기로 건너뜀 ', v_lockfail, '건'), NULL)), ''),
         JSON_OBJECT('deletedOrders', v_deleted, 'skippedReferencedOrders', v_skipped, 'skippedOrderNos', v_skipped_nos,
                     'lockTimeoutOrders', v_lockfail, 'remainingCnt', v_remaining, 'stoppedByTimeLimit', IF(v_stopped = 1, CAST('true' AS JSON), CAST('false' AS JSON)), 'batchCnt', v_batches));
  END IF;
END$$

CREATE PROCEDURE ORD_PII_PURGE_RUN(IN p_trigger VARCHAR(20), IN p_admin BIGINT, IN p_base_dt DATE, IN p_rerun_of BIGINT)
BEGIN
  DECLARE v_run BIGINT DEFAULT NULL;
  DECLARE v_today DATE DEFAULT CURDATE();   -- 실행 내내 같은 기준 날짜 (2번 설계 확정 1장)
  DECLARE v_orders INT DEFAULT 0;
  DECLARE v_ships INT DEFAULT 0;
  DECLARE v_lockfail INT DEFAULT 0;
  DECLARE v_last BIGINT DEFAULT 0;
  DECLARE v_slast BIGINT DEFAULT 0;
  DECLARE v_hi BIGINT;
  DECLARE v_n INT DEFAULT 0;
  DECLARE v_cnt INT DEFAULT 0;
  DECLARE v_batches INT DEFAULT 0;
  DECLARE v_ship_batches INT DEFAULT 0;
  DECLARE v_batch_orders INT DEFAULT 0;
  DECLARE v_deadline DATETIME(6);
  DECLARE v_stopped INT DEFAULT 0;
  DECLARE v_ship_lockfail INT DEFAULT 0;
  DECLARE v_ship_stopped INT DEFAULT 0;
  DECLARE v_rem_orders INT DEFAULT 0;
  DECLARE v_rem_ships INT DEFAULT 0;
  DECLARE EXIT HANDLER FOR SQLEXCEPTION
  BEGIN
    GET DIAGNOSTICS CONDITION 1 @bat_errno = MYSQL_ERRNO, @bat_msg = MESSAGE_TEXT;
    ROLLBACK;
    DROP TEMPORARY TABLE IF EXISTS TMP_ORD_PII_ORDER;
    DROP TEMPORARY TABLE IF EXISTS TMP_ORD_PII_SHIP;
    CALL SYS_BATCH_RUN_END(v_run, 'FAILED', CONCAT(@bat_errno, ': ', @bat_msg),
         JSON_OBJECT('purgedOrders', v_orders, 'purgedShipments', v_ships, 'lockTimeoutOrders', v_lockfail,
                     'batchCnt', v_batches + v_ship_batches, 'orderBatchCnt', v_batches, 'shipmentBatchCnt', v_ship_batches));
  END;
  SET SESSION TRANSACTION ISOLATION LEVEL READ COMMITTED;   -- 대상 고르기가 원본 행을 잠그지 않게 (머리 주석 "격리 수준")
  CALL SYS_BATCH_RUN_START('ORD_PII_PURGE', COALESCE(p_base_dt, v_today), p_trigger, p_admin, p_rerun_of, v_run);
  IF v_run IS NOT NULL THEN
    SELECT r.STARTED_AT + INTERVAL GREATEST(j.EXECUTION_LIMIT_MINUTE_CNT - 5, 0) MINUTE INTO v_deadline
      FROM SYS_BATCH_RUN r JOIN SYS_BATCH_JOB j ON j.BATCH_JOB_ID = r.BATCH_JOB_ID WHERE r.BATCH_RUN_ID = v_run;
    DROP TEMPORARY TABLE IF EXISTS TMP_ORD_PII_ORDER;
    CREATE TEMPORARY TABLE TMP_ORD_PII_ORDER (ORDER_ID BIGINT PRIMARY KEY) ENGINE = InnoDB;
    order_batch: LOOP
      IF v_batches > 0 AND NOW(6) >= v_deadline THEN
        SET v_stopped = 1;
        LEAVE order_batch;
      END IF;
      DELETE FROM TMP_ORD_PII_ORDER;
      INSERT INTO TMP_ORD_PII_ORDER
        SELECT ORDER_ID FROM ORD_ORDER_DETAIL WHERE PII_RETENTION_END_DT < v_today AND PII_PURGED_AT IS NULL AND ORDER_ID > v_last
         ORDER BY ORDER_ID LIMIT 500;
      SET v_n = ROW_COUNT();
      SET v_batches = v_batches + 1;
      IF v_n = 0 THEN LEAVE order_batch; END IF;
      SET v_batch_orders = 0;

      BEGIN
        DECLARE v_id BIGINT;
        DECLARE v_end INT DEFAULT 0;
        DECLARE c2 CURSOR FOR SELECT ORDER_ID FROM TMP_ORD_PII_ORDER ORDER BY ORDER_ID;
        DECLARE CONTINUE HANDLER FOR NOT FOUND SET v_end = 1;
        OPEN c2;
        each_order: LOOP
          FETCH c2 INTO v_id;
          IF v_end = 1 THEN LEAVE each_order; END IF;
          one_order: BEGIN
            DECLARE EXIT HANDLER FOR 1205, 1213
            BEGIN
              ROLLBACK;
              SET v_lockfail = v_lockfail + 1;
            END;
            START TRANSACTION;
            -- 주문 행 → 주문 상세 순으로 잠그고 다시 본다 (잠금 순서 주문 → 결제 → 출고)
            SELECT ORDER_ID INTO @ord_lock FROM ORD_ORDER WHERE ORDER_ID = v_id FOR UPDATE;
            UPDATE ORD_ORDER_DETAIL
               SET RECIPIENT_NM = NULL, RECIPIENT_MOBILE_PHONE_NUMBER_ENC = NULL, RECIPIENT_MOBILE_PHONE_NUMBER_HASH = NULL,
                   DETAIL_ADDRESS_ENC = NULL, ENTRANCE_ACCESS_ENC = NULL, DELIVERY_REQUEST_ENC = NULL, DELIVERY_ADDRESS_HASH = NULL,
                   PII_PURGED_AT = NOW(6), UPDATED_BY_TYPE_CD = 'BATCH', UPDATED_BY = 'ORD_PII_PURGE', UPDATED_AT = NOW(6)
             WHERE ORDER_ID = v_id AND PII_RETENTION_END_DT < v_today AND PII_PURGED_AT IS NULL;
            IF ROW_COUNT() = 1 THEN
              UPDATE ORD_ORDER_RECORD
                 SET BEFORE_PERSONAL_VALUE_ENC = NULL, PII_PURGED_AT = NOW(6), UPDATED_BY_TYPE_CD = 'BATCH', UPDATED_BY = 'ORD_PII_PURGE', UPDATED_AT = NOW(6)
               WHERE ORDER_ID = v_id AND PII_PURGED_AT IS NULL;
              UPDATE PAY_PAYMENT_METHOD_DETAIL m JOIN PAY_PAYMENT p ON p.PAYMENT_ID = m.PAYMENT_ID
                 SET m.MOBILE_PHONE_NUMBER_ENC = NULL, m.UPDATED_BY_TYPE_CD = 'BATCH', m.UPDATED_BY = 'ORD_PII_PURGE', m.UPDATED_AT = NOW(6)
               WHERE p.ORDER_ID = v_id AND m.MOBILE_PHONE_NUMBER_ENC IS NOT NULL;
              UPDATE PAY_PAYMENT
                 SET PII_PURGED_AT = NOW(6), UPDATED_BY_TYPE_CD = 'BATCH', UPDATED_BY = 'ORD_PII_PURGE', UPDATED_AT = NOW(6)
               WHERE ORDER_ID = v_id AND PII_PURGED_AT IS NULL;
              UPDATE PAY_PAYMENT_REFUND c JOIN PAY_PAYMENT p ON p.PAYMENT_ID = c.PAYMENT_ID
                 SET c.PII_PURGED_AT = NOW(6), c.UPDATED_BY_TYPE_CD = 'BATCH', c.UPDATED_BY = 'ORD_PII_PURGE', c.UPDATED_AT = NOW(6)
               WHERE p.ORDER_ID = v_id AND c.PII_PURGED_AT IS NULL;
              SET v_orders = v_orders + 1;
              SET v_batch_orders = v_batch_orders + 1;
            END IF;
            COMMIT;
          END one_order;
        END LOOP;
        CLOSE c2;
      END;
      SELECT MAX(ORDER_ID) INTO v_last FROM TMP_ORD_PII_ORDER;
      CALL SYS_BATCH_RUN_PROGRESS(v_run, v_batch_orders);
      IF v_n < 500 THEN LEAVE order_batch; END IF;
    END LOOP;
    DROP TEMPORARY TABLE IF EXISTS TMP_ORD_PII_ORDER;

    -- 출고: 파기 예정일은 묶인 주문이 모두 끝났을 때 가장 늦은 날로만 채워지므로 그날이 지난 출고만 (구현 IM-457 A).
    -- SHIPMENT_ID 범위 500행 묶음마다 커밋하고 주문 단계와 같은 마감을 쓴다 (구현 IM-962 A)
    CREATE TEMPORARY TABLE TMP_ORD_PII_SHIP (SHIPMENT_ID BIGINT PRIMARY KEY) ENGINE = InnoDB;
    ship_batch: LOOP
      -- 출고 단계도 첫 묶음은 마감과 관계없이 처리한다 (2번 설계 확정 1장)
      IF v_ship_batches > 0 AND NOW(6) >= v_deadline THEN
        SET v_ship_stopped = 1;
        LEAVE ship_batch;
      END IF;
      DELETE FROM TMP_ORD_PII_SHIP;
      INSERT INTO TMP_ORD_PII_SHIP
        SELECT SHIPMENT_ID FROM DLV_SHIPMENT WHERE PII_RETENTION_END_DT < v_today AND PII_PURGED_AT IS NULL AND SHIPMENT_ID > v_slast
         ORDER BY SHIPMENT_ID LIMIT 500;
      SET v_n = ROW_COUNT();
      SET v_ship_batches = v_ship_batches + 1;
      IF v_n = 0 THEN LEAVE ship_batch; END IF;
      SET v_cnt = 0;
      one_batch: BEGIN
        DECLARE EXIT HANDLER FOR 1205, 1213
        BEGIN
          ROLLBACK;
          SET v_ship_lockfail = 1;
        END;
        START TRANSACTION;
        UPDATE DLV_SHIPMENT
           SET RECIPIENT_NM = NULL, RECIPIENT_MOBILE_PHONE_NUMBER_ENC = NULL, DETAIL_ADDRESS_ENC = NULL, DELIVERY_REQUEST_ENC = NULL,
               PII_PURGED_AT = NOW(6), UPDATED_BY_TYPE_CD = 'BATCH', UPDATED_BY = 'ORD_PII_PURGE', UPDATED_AT = NOW(6)
         WHERE SHIPMENT_ID IN (SELECT SHIPMENT_ID FROM TMP_ORD_PII_SHIP) AND PII_RETENTION_END_DT < v_today AND PII_PURGED_AT IS NULL;
        SET v_cnt = ROW_COUNT();
        COMMIT;
      END one_batch;
      IF v_ship_lockfail = 1 THEN LEAVE ship_batch; END IF;
      SET v_ships = v_ships + v_cnt;
      SELECT MAX(SHIPMENT_ID) INTO v_slast FROM TMP_ORD_PII_SHIP;
      CALL SYS_BATCH_RUN_PROGRESS(v_run, v_cnt);
      IF v_n < 500 THEN LEAVE ship_batch; END IF;
    END LOOP;
    DROP TEMPORARY TABLE IF EXISTS TMP_ORD_PII_SHIP;
    IF v_stopped = 1 OR v_ship_stopped = 1 OR v_ship_lockfail = 1 THEN
      SELECT COUNT(*) INTO v_rem_orders FROM ORD_ORDER_DETAIL WHERE PII_RETENTION_END_DT < v_today AND PII_PURGED_AT IS NULL AND ORDER_ID > v_last;
      SELECT COUNT(*) INTO v_rem_ships FROM DLV_SHIPMENT WHERE PII_RETENTION_END_DT < v_today AND PII_PURGED_AT IS NULL AND SHIPMENT_ID > v_slast;
      SET v_stopped = IF(v_rem_orders + v_rem_ships > 0 AND (v_stopped = 1 OR v_ship_stopped = 1), 1, 0);
    END IF;
    UPDATE SYS_BATCH_RUN SET FAILURE_CNT = v_rem_orders + v_rem_ships + v_lockfail,
                             TARGET_CNT = SUCCESS_CNT + v_rem_orders + v_rem_ships + v_lockfail
     WHERE BATCH_RUN_ID = v_run;
    CALL SYS_BATCH_RUN_END(v_run, IF(v_stopped = 1 OR v_ship_lockfail = 1 OR v_lockfail > 0, 'PARTIALLY_FAILED', 'SUCCEEDED'),
         NULLIF(CONCAT_WS('; ', IF(v_stopped = 1, CONCAT('시간 한도로 멈춤, 남은 ', v_rem_orders + v_rem_ships, '건'), NULL),
                              IF(v_lockfail > 0, CONCAT('잠금 대기로 건너뜀 ', v_lockfail, '건'), NULL),
                              IF(v_ship_lockfail = 1, CONCAT('잠금 대기로 출고 묶음 멈춤, 남은 출고 ', v_rem_ships, '건'), NULL)), ''),
         JSON_OBJECT('purgedOrders', v_orders, 'purgedShipments', v_ships, 'lockTimeoutOrders', v_lockfail,
                     'remainingCnt', v_rem_orders + v_rem_ships, 'remainingOrders', v_rem_orders, 'remainingShipments', v_rem_ships,
                     'stoppedByTimeLimit', IF(v_stopped = 1, CAST('true' AS JSON), CAST('false' AS JSON)), 'batchCnt', v_batches + v_ship_batches,
                     'orderBatchCnt', v_batches, 'shipmentBatchCnt', v_ship_batches));
  END IF;
END$$

DELIMITER ;

-- 이벤트 (배치 작업 목록 주기 매일 03:45·03:50, BT-66 A·BT-67 A)
CREATE EVENT EV_ORD_EXPIRED_ORDER_PURGE ON SCHEDULE EVERY 1 DAY STARTS TIMESTAMP(CURDATE() + INTERVAL 1 DAY, '03:45:00')
  COMMENT '결제 만료 주문 삭제 (BT-66 A)' DO CALL ORD_EXPIRED_ORDER_PURGE_RUN('SCHEDULED', NULL, CURDATE(), NULL);
CREATE EVENT EV_ORD_PII_PURGE ON SCHEDULE EVERY 1 DAY STARTS TIMESTAMP(CURDATE() + INTERVAL 1 DAY, '03:50:00')
  COMMENT '주문·결제·출고 개인정보 파기 (BT-67 A)' DO CALL ORD_PII_PURGE_RUN('SCHEDULED', NULL, CURDATE(), NULL);
