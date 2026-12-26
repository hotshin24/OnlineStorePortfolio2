-- 읽기 전용. 화면과 동일한 기간/세션 시간대를 1번이 지정한다. 종료 시각은 미포함.
SET @from = '2026-12-01 00:00:00';
SET @to = '2026-12-27 00:00:00';
-- 결제 차이: 통계 PAID_AMT - 대시보드 paidAmt = 예치금 + 적립금.
-- 통계의 상품 상세 INNER JOIN에 들어가지 못하는 주문도 표시해 정의 외 누락을 구분한다.
WITH paid AS (
 SELECT o.ORDER_ID, o.ORDER_NO, o.PAYMENT_COMPLETED_AT, o.SALES_CHANNEL_CD,
        o.PAYMENT_AMT AS dashboard_paid, o.DEPOSIT_USED_AMT, o.POINT_USED_AMT,
        EXISTS (SELECT 1 FROM ORD_ORDER_ITEM i JOIN ORD_ORDER_ITEM_DETAIL d
                  ON d.ORDER_ITEM_ID = i.ORDER_ITEM_ID WHERE i.ORDER_ID = o.ORDER_ID) AS stat_eligible
 FROM ORD_ORDER o
 WHERE o.PAYMENT_COMPLETED_AT >= @from AND o.PAYMENT_COMPLETED_AT < @to
   AND NOT EXISTS (SELECT 1 FROM ORD_MEMBER_ORDER_DETAIL m
                   WHERE m.ORDER_ID = o.ORDER_ID AND m.ORDER_TEST_ACCOUNT_YN = 'Y')
), compared AS (
 SELECT paid.*, IF(stat_eligible, dashboard_paid + DEPOSIT_USED_AMT + POINT_USED_AMT, 0) AS stat_paid
 FROM paid
)
SELECT compared.*, stat_paid - dashboard_paid AS paid_gap,
       SUM(stat_paid - dashboard_paid) OVER () AS period_paid_gap
 FROM compared ORDER BY PAYMENT_COMPLETED_AT, ORDER_ID;
-- 환불은 ST-17만으로 단정 불가: 대시보드는 완료 실결제 환불액,
-- 통계는 총환불액이며 테스트/미결제 주문/탈퇴 예치금 환불을 제외한다.
-- 복원액과 완료액의 차이를 거래마다 함께 출력한다(복원액을 곧 차이라고 가정하지 않음).
WITH refunds AS (
 SELECT r.REFUND_REQUEST_ID, r.ORDER_ID, o.ORDER_NO, r.COMPLETED_AT,
        r.PAYMENT_REFUND_REASON_CD, r.REFUND_TOTAL_AMT,
        r.PAYMENT_REFUND_COMPLETED_AMT AS dashboard_refund,
        r.PAYMENT_REFUND_AMT, r.POINT_RESTORE_AMT, r.DEPOSIT_RESTORE_AMT,
        CASE WHEN o.PAYMENT_COMPLETED_AT IS NOT NULL
          AND COALESCE(m.ORDER_TEST_ACCOUNT_YN, 'N') = 'N'
          AND COALESCE(r.PAYMENT_REFUND_REASON_CD, '') <> 'WITHDRAWAL_DEPOSIT_REFUND'
          THEN r.REFUND_TOTAL_AMT ELSE 0 END AS stat_refund
 FROM PAY_REFUND_REQUEST r
 LEFT JOIN ORD_ORDER o ON o.ORDER_ID = r.ORDER_ID
 LEFT JOIN ORD_MEMBER_ORDER_DETAIL m ON m.ORDER_ID = o.ORDER_ID
 WHERE r.REFUND_REQUEST_STATUS_CD = 'COMPLETED'
   AND r.COMPLETED_AT >= @from AND r.COMPLETED_AT < @to
)
SELECT refunds.*, stat_refund - dashboard_refund AS refund_gap,
       SUM(stat_refund - dashboard_refund) OVER () AS period_refund_gap
 FROM refunds ORDER BY COMPLETED_AT, REFUND_REQUEST_ID;
-- paid_gap 합 2000, refund_gap 합 1000인지 부호까지 확인하고 해당 거래 ID를 저장한다.
-- 화면 차이가 반대 방향이면 부호도 반대. 일치 전에는 '범위 차이로 설명 완료'로 쓰지 않는다.
