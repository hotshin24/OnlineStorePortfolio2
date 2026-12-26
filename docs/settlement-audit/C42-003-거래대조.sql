-- 읽기 전용. 1번/40번이 사진과 같은 판·날짜의 원장에서 실행해 결과를 보관한다.
-- 2026-12-26은 촬영일. 과거 사진 판과 다른 DB의 값으로 과거 차이를 확정하지 않는다.
WITH bounds AS (SELECT CAST('2026-12-26 00:00:00' AS DATETIME) f,
                       CAST('2026-12-27 00:00:00' AS DATETIME) t),
paid AS (
 SELECT o.ORDER_ID, o.ORDER_NO, o.SALES_CHANNEL_CD, o.PAYMENT_COMPLETED_AT,
        o.PAYMENT_AMT, o.DEPOSIT_USED_AMT, o.POINT_USED_AMT,
        NOT EXISTS (SELECT 1 FROM ORD_MEMBER_ORDER_DETAIL d
                    WHERE d.ORDER_ID=o.ORDER_ID AND d.ORDER_TEST_ACCOUNT_YN='Y') AS notTest,
        EXISTS (SELECT 1 FROM ORD_ORDER_ITEM i JOIN ORD_ORDER_ITEM_DETAIL dt ON dt.ORDER_ITEM_ID=i.ORDER_ITEM_ID
                 WHERE i.ORDER_ID=o.ORDER_ID) AS hasStatItem
   FROM ORD_ORDER o CROSS JOIN bounds b
  WHERE o.PAYMENT_COMPLETED_AT >= b.f AND o.PAYMENT_COMPLETED_AT < b.t
), contributions AS (
 SELECT p.*, IF(notTest, PAYMENT_AMT, 0) AS dashboardAmt,
        IF(notTest AND hasStatItem, PAYMENT_AMT+DEPOSIT_USED_AMT+POINT_USED_AMT, 0) AS statAmt
   FROM paid p
), totals AS (
 SELECT c.*, statAmt-dashboardAmt AS difference,
        SUM(dashboardAmt) OVER () AS dashboardTotal, SUM(statAmt) OVER () AS statTotal
   FROM contributions c
)
SELECT * FROM totals WHERE difference <> 0 ORDER BY ORDER_ID;

WITH bounds AS (SELECT CAST('2026-12-26 00:00:00' AS DATETIME) f,
                       CAST('2026-12-27 00:00:00' AS DATETIME) t),
refunds AS (
 SELECT r.REFUND_REQUEST_ID, r.ORDER_ID, o.ORDER_NO, r.COMPLETED_AT, r.PAYMENT_REFUND_REASON_CD,
        r.PAYMENT_REFUND_COMPLETED_AMT, r.POINT_RESTORE_COMPLETED_AMT, r.DEPOSIT_RESTORE_COMPLETED_AMT,
        r.REFUND_TOTAL_AMT,
        r.PAYMENT_REFUND_COMPLETED_AMT AS dashboardAmt,
        IF(o.PAYMENT_COMPLETED_AT IS NOT NULL
           AND COALESCE(r.PAYMENT_REFUND_REASON_CD,'') <> 'WITHDRAWAL_DEPOSIT_REFUND'
           AND NOT EXISTS (SELECT 1 FROM ORD_MEMBER_ORDER_DETAIL d
                            WHERE d.ORDER_ID=r.ORDER_ID AND d.ORDER_TEST_ACCOUNT_YN='Y'),
           r.REFUND_TOTAL_AMT, 0) AS statAmt
   FROM PAY_REFUND_REQUEST r JOIN ORD_ORDER o ON o.ORDER_ID=r.ORDER_ID CROSS JOIN bounds b
  WHERE r.REFUND_REQUEST_STATUS_CD='COMPLETED' AND r.COMPLETED_AT >= b.f AND r.COMPLETED_AT < b.t
), totals AS (
 SELECT r.*, statAmt-dashboardAmt AS difference,
        SUM(dashboardAmt) OVER () AS dashboardTotal, SUM(statAmt) OVER () AS statTotal
   FROM refunds r
)
SELECT * FROM totals WHERE difference <> 0 ORDER BY REFUND_REQUEST_ID;
-- 통계 화면이 저장행을 사용한 날짜는 SYS_STAT_DAILY_SALES도 원장 위 결과와 별도 대조한다.
-- 차이 합이 2,000/1,000원이어도 거래별 복원·사용액, 제외 주문을 확인하기 전 범위 차이로 확정하지 않는다.
