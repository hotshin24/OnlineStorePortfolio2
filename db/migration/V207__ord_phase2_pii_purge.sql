-- V207__ord_phase2_pii_purge.sql: 주문 개인정보 파기에 비회원 주문자와 선물 받는 사람을 더함 (OC-133 B, OC-390 A, OC-393 A). 문장은 15번
-- tools/pdfgen/ddl/next/procs.py가 1차 프로시저에 문장을 끼워 만든다. 손으로 고치지 않는다 (주인 2번, 문장은 8번).

SET NAMES utf8mb4;


-- V17__ord_batch_events.sql의 ORD_PII_PURGE_RUN에 더함
DROP PROCEDURE ORD_PII_PURGE_RUN;
DELIMITER $$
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
    -- [2차 회수, 비회원 주문, 주문 부가 정보의 개인정보]
              UPDATE DLV_PICKUP_REQUEST
                 SET SENDER_NM = NULL, SENDER_MOBILE_PHONE_NUMBER_ENC = NULL, DETAIL_ADDRESS_ENC = NULL, PICKUP_REQUEST_ENC = NULL, PII_PURGED_AT = NOW(6), UPDATED_BY_TYPE_CD = 'BATCH', UPDATED_BY = 'ORD_PII_PURGE', UPDATED_AT = NOW(6)
               WHERE ORDER_ID = v_id AND PII_PURGED_AT IS NULL;
              UPDATE DLV_PICKUP
                 SET SENDER_NM = NULL, SENDER_MOBILE_PHONE_NUMBER_ENC = NULL, DETAIL_ADDRESS_ENC = NULL, PICKUP_REQUEST_ENC = NULL, PII_PURGED_AT = NOW(6), UPDATED_BY_TYPE_CD = 'BATCH', UPDATED_BY = 'ORD_PII_PURGE', UPDATED_AT = NOW(6)
               WHERE PII_PURGED_AT IS NULL AND PICKUP_ID IN (SELECT m.PICKUP_ID FROM (
                  SELECT x.CURRENT_PICKUP_ID AS PICKUP_ID, x.PICKUP_REQUEST_ID FROM DLV_PICKUP_REQUEST x WHERE x.CURRENT_PICKUP_ID IS NOT NULL AND x.ORDER_ID = v_id
                  UNION SELECT h.SOURCE_PICKUP_ID, h.PICKUP_REQUEST_ID FROM DLV_PICKUP_STATUS_HIST h JOIN DLV_PICKUP_REQUEST x ON x.PICKUP_REQUEST_ID = h.PICKUP_REQUEST_ID WHERE h.SOURCE_PICKUP_ID IS NOT NULL AND x.ORDER_ID = v_id
                  UNION SELECT w.PICKUP_ID, i.PICKUP_REQUEST_ID FROM DLV_PICKUP_WAYBILL w JOIN DLV_PICKUP_WAYBILL_ITEM wi ON wi.PICKUP_WAYBILL_ID = w.PICKUP_WAYBILL_ID
                         JOIN DLV_PICKUP_REQUEST_ITEM i ON i.PICKUP_REQUEST_ITEM_ID = wi.PICKUP_REQUEST_ITEM_ID JOIN DLV_PICKUP_REQUEST x ON x.PICKUP_REQUEST_ID = i.PICKUP_REQUEST_ID WHERE 1 = 1 AND x.ORDER_ID = v_id) m)
                 AND NOT EXISTS (SELECT 1 FROM DLV_PICKUP_REQUEST o WHERE o.CURRENT_PICKUP_ID = DLV_PICKUP.PICKUP_ID AND o.PII_PURGED_AT IS NULL)
                 AND NOT EXISTS (SELECT 1 FROM DLV_PICKUP_STATUS_HIST h JOIN DLV_PICKUP_REQUEST o ON o.PICKUP_REQUEST_ID = h.PICKUP_REQUEST_ID WHERE h.SOURCE_PICKUP_ID = DLV_PICKUP.PICKUP_ID AND o.PII_PURGED_AT IS NULL)
                 AND NOT EXISTS (SELECT 1 FROM DLV_PICKUP_WAYBILL w JOIN DLV_PICKUP_WAYBILL_ITEM wi ON wi.PICKUP_WAYBILL_ID = w.PICKUP_WAYBILL_ID JOIN DLV_PICKUP_REQUEST_ITEM i ON i.PICKUP_REQUEST_ITEM_ID = wi.PICKUP_REQUEST_ITEM_ID
                                   JOIN DLV_PICKUP_REQUEST o ON o.PICKUP_REQUEST_ID = i.PICKUP_REQUEST_ID WHERE w.PICKUP_ID = DLV_PICKUP.PICKUP_ID AND o.PII_PURGED_AT IS NULL);

              UPDATE ORD_GUEST_ORDER_DETAIL
                 SET ORDERER_NM = NULL, ORDERER_MOBILE_PHONE_NUMBER_ENC = NULL, ORDERER_MOBILE_PHONE_NUMBER_HASH = NULL, ORDERER_EMAIL_ENC = NULL,
                     GUEST_IDENTITY_CI_HASH = NULL, GUEST_IDENTITY_VERIFICATION_PROVIDER_CD = NULL, GUEST_IDENTITY_VERIFICATION_TRANSACTION_NO = NULL, GUEST_IDENTITY_VERIFIED_AT = NULL,
                     GUEST_ORDER_PASSWORD_HASH = NULL, GUEST_CART_KEY_HASH = NULL, PII_PURGED_AT = NOW(6), UPDATED_BY_TYPE_CD = 'BATCH', UPDATED_BY = 'ORD_PII_PURGE', UPDATED_AT = NOW(6)
               WHERE ORDER_ID = v_id AND PII_PURGED_AT IS NULL;
              UPDATE ORD_ORDER_SUPPLEMENT
                 SET GIFT_RECIPIENT_NM = NULL, GIFT_RECIPIENT_MOBILE_PHONE_NUMBER_ENC = NULL, GIFT_RECIPIENT_MOBILE_PHONE_NUMBER_HASH = NULL, GIFT_MESSAGE_CN = NULL, GIFT_ACCEPT_TOKEN_HASH = NULL,
                     PII_PURGED_AT = COALESCE(PII_PURGED_AT, NOW(6)), UPDATED_BY_TYPE_CD = 'BATCH', UPDATED_BY = 'ORD_PII_PURGE', UPDATED_AT = NOW(6)
               WHERE ORDER_ID = v_id;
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
