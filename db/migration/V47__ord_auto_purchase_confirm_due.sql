-- V47__ord_auto_purchase_confirm_due.sql: 자동 구매 확정 예정일을 주문 상품마다 저장 (주문 OC-396 A, 공통코드 CM-60 B, 안정화 과제 STB-126)
-- 손으로 쓴 파일이다 (DDL 생성기 출력 아님). 근거: docs/db/2차구현/설계안_구매확정예정일_CM-60.md
-- 이미 배송 완료인 상품은 배송 완료 때의 기준 일수를 기록으로 알 수 있을 때만 채운다. 모르면 비워 두고 지어내지 않는다 (2026-12-25 13:13 조건).
-- 이미 구매 확정된 상품은 손대지 않는다.

SET NAMES utf8mb4;

ALTER TABLE ORD_ORDER_ITEM_DETAIL
  ADD COLUMN AUTO_PURCHASE_CONFIRM_DUE_DT DATE NULL COMMENT '자동 구매 확정 예정일 | Auto Purchase Confirmation Due Date | 이날 0시부터 자동으로 확정할 수 있다. 배송 완료로 바뀌는 트랜잭션이 배송 완료 날짜 + 그때의 기준 일수 + 1일로 저장하고, 기준 일수가 바뀌어도 고치지 않는다. 배송 완료를 되돌려도 비우지 않고, 다시 완료되면 남은 날과 새로 계산한 날 가운데 늦은 날로 한다. 배송 완료인데 비어 있으면 이 칸이 생기기 전에 완료되어 그때의 기준을 모르는 상품이다 (OC-396 A)' AFTER DELIVERED_AT;

-- 기준 일수의 근거: ① 배송 완료 전의 마지막 변경 기록의 바꾼 뒤 값 ② 없으면 배송 완료 뒤 첫 변경 기록의 바꾸기 전 값 ③ 기록이 없고 값이 한 번도 고쳐지지 않았으면 지금 값
SET @code_id = (SELECT CODE_ID FROM SYS_CODE WHERE CODE_GROUP_CD = 'ORDER_POLICY' AND CODE_CD = 'AUTO_PURCHASE_CONFIRM_DAYS');
SET @policy_since = (SELECT CREATED_AT FROM SYS_CODE WHERE CODE_ID = @code_id);
SET @unchanged_days = (SELECT IF(UPDATED_AT IS NULL, ATTR1_VAL, NULL) FROM SYS_CODE WHERE CODE_ID = @code_id);

UPDATE ORD_ORDER_ITEM_DETAIL d
  JOIN (SELECT x.ORDER_ITEM_ID,
               CAST(COALESCE(
                 (SELECT l.AFTER_VALUE_JSON->>'$.ATTR1_VAL' FROM SYS_DATA_CHANGE_LOG l
                   WHERE l.TARGET_TABLE_NM = 'SYS_CODE' AND l.TARGET_ROW_ID = @code_id AND JSON_CONTAINS(l.CHANGED_COLUMN_JSON, '"ATTR1_VAL"') AND l.LOGGED_AT <= x.DELIVERED_AT
                   ORDER BY l.LOGGED_AT DESC, l.DATA_CHANGE_LOG_ID DESC LIMIT 1),
                 (SELECT l.BEFORE_VALUE_JSON->>'$.ATTR1_VAL' FROM SYS_DATA_CHANGE_LOG l
                   WHERE l.TARGET_TABLE_NM = 'SYS_CODE' AND l.TARGET_ROW_ID = @code_id AND JSON_CONTAINS(l.CHANGED_COLUMN_JSON, '"ATTR1_VAL"') AND l.LOGGED_AT > x.DELIVERED_AT
                   ORDER BY l.LOGGED_AT, l.DATA_CHANGE_LOG_ID LIMIT 1),
                 @unchanged_days) AS CHAR) AS DAYS_VAL
          FROM ORD_ORDER_ITEM_DETAIL x
         WHERE x.ORDER_ITEM_STATUS_CD = 'DELIVERED' AND x.DELIVERED_AT >= @policy_since) b ON b.ORDER_ITEM_ID = d.ORDER_ITEM_ID
   SET d.AUTO_PURCHASE_CONFIRM_DUE_DT = DATE(d.DELIVERED_AT) + INTERVAL b.DAYS_VAL + 1 DAY
 WHERE b.DAYS_VAL REGEXP '^[0-9]{1,2}$' AND b.DAYS_VAL + 0 BETWEEN 7 AND 30;

-- 예정일은 배송 완료 날짜 + 8일보다 이르지 않다. 자동으로 확정했으면 예정일보다 이르지 않다 (예정일이 비어 있으면 V9의 "배송 완료 + 8일" 검사가 지킨다)
ALTER TABLE ORD_ORDER_ITEM_DETAIL
  ADD CONSTRAINT CK_ORD_ORDER_ITEM_DETAIL_AUTO_CONFIRM_DUE CHECK (AUTO_PURCHASE_CONFIRM_DUE_DT IS NULL OR ((DELIVERED_AT IS NULL OR AUTO_PURCHASE_CONFIRM_DUE_DT >= DATE(DELIVERED_AT) + INTERVAL 8 DAY)
    AND (COALESCE(PURCHASE_CONFIRMATION_METHOD_CD, '') <> 'AUTO' OR (PURCHASE_CONFIRMED_AT IS NOT NULL AND PURCHASE_CONFIRMED_AT >= AUTO_PURCHASE_CONFIRM_DUE_DT)))),
  ADD KEY IX_ORD_ORDER_ITEM_DETAIL_ORDER_ITEM_STATUS_CD_CONFIRM_DUE_DT (ORDER_ITEM_STATUS_CD, AUTO_PURCHASE_CONFIRM_DUE_DT);
