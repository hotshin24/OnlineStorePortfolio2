-- V49__ord_final_status_reached_at.sql: 이미 끝난 주문 상품의 끝 상태 도달 일시를 상태 이력의 시각으로 채운다 (주문 10-9 B, 안정화 과제 STB-130)
-- 손으로 쓴 파일이다 (DDL 생성기 출력 아님). 칸은 V9부터 있었지만 서버가 채우지 않았다. 새로 끝나는 상품은 서버(OrderMapper의 finalStatusReachedAt)가 채운다.
-- 지금 상태로 바뀐 이력 가운데 가장 늦은 시각을 쓰고, 그런 이력이 없으면 비워 둔다. 상태가 그대로인 이력(부분 반품 등)은 보지 않는다.
-- 주문 상품이 많아 번호 50,000개씩 나눠 저장한다. 빈 칸만 채우므로 중간에 멈춰 다시 돌려도 결과가 같다. 수정 행위자·일시와 행 버전은 바꾸지 않는다.

SET NAMES utf8mb4;

DROP PROCEDURE IF EXISTS TMP_V49_FINAL_STATUS;
DELIMITER $$
CREATE PROCEDURE TMP_V49_FINAL_STATUS()
BEGIN
  DECLARE v_from BIGINT DEFAULT 0;
  DECLARE v_max BIGINT;
  SELECT COALESCE(MIN(ORDER_ITEM_ID), 0), COALESCE(MAX(ORDER_ITEM_ID), -1) INTO v_from, v_max FROM ORD_ORDER_ITEM_DETAIL;
  WHILE v_from <= v_max DO
    UPDATE ORD_ORDER_ITEM_DETAIL d
      JOIN (SELECT h.ORDER_ITEM_ID, h.AFTER_STATUS_CD, MAX(h.STATUS_CHANGED_AT) AS REACHED_AT
              FROM ORD_ORDER_ITEM_STATUS_HIST h
             WHERE h.ORDER_ITEM_ID >= v_from AND h.ORDER_ITEM_ID < v_from + 50000
               AND h.AFTER_STATUS_CD IN ('PURCHASE_CONFIRMED', 'CANCELED', 'RETURNED') AND NOT (h.BEFORE_STATUS_CD <=> h.AFTER_STATUS_CD)
             GROUP BY h.ORDER_ITEM_ID, h.AFTER_STATUS_CD) x ON x.ORDER_ITEM_ID = d.ORDER_ITEM_ID AND x.AFTER_STATUS_CD = d.ORDER_ITEM_STATUS_CD
       SET d.FINAL_STATUS_REACHED_AT = x.REACHED_AT
     WHERE d.ORDER_ITEM_ID >= v_from AND d.ORDER_ITEM_ID < v_from + 50000 AND d.FINAL_STATUS_REACHED_AT IS NULL;
    COMMIT;
    SET v_from = v_from + 50000;
  END WHILE;
END$$
DELIMITER ;
CALL TMP_V49_FINAL_STATUS();
DROP PROCEDURE TMP_V49_FINAL_STATUS;
