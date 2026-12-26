-- 격리 DB의 읽기 전용 관측 계정으로 실행. 개인정보/본문/로그 JSON은 출력하지 않는다.
-- obs_action_counts: 준비 전후 건수 차이. 조회 자체도 감사 행을 만들 수 있다.
SELECT 'obs_action_counts' AS observation, RESULT_CD, COUNT(*) AS rows_count
FROM SYS_ADMIN_ACTION_LOG GROUP BY RESULT_CD;
-- obs_access_counts
SELECT 'obs_access_counts' AS observation, ACCESS_TYPE_CD, COUNT(*) AS rows_count
FROM SYS_PII_ACCESS_LOG GROUP BY ACCESS_TYPE_CD;
-- obs_point_totals: 전체 격리 DB 범위. 아래 signed는 유효 잔액과 동일한 뜻이 아니다.
SELECT 'obs_point_totals' AS observation, POINT_LEDGER_STATUS_CD,
 COUNT(*) AS rows_count, COALESCE(SUM(POINT_AMT),0) AS signed_total,
 COALESCE(SUM(REMAINING_AMT),0) AS remaining_total
FROM PAY_POINT_LEDGER GROUP BY POINT_LEDGER_STATUS_CD;
-- obs_deposit_totals
SELECT 'obs_deposit_totals' AS observation, COUNT(*) AS rows_count,
 COALESCE(SUM(DEPOSIT_AMT),0) AS signed_total,
 COALESCE(SUM(REMAINING_AMT),0) AS remaining_total FROM PAY_DEPOSIT_LEDGER;
-- obs_refund_states: 완료 상태를 확인하기 전에는 환불 완료라고 판정하지 않는다.
SELECT 'obs_refund_states' AS observation, REFUND_REQUEST_STATUS_CD, COUNT(*) AS rows_count
FROM PAY_REFUND_REQUEST GROUP BY REFUND_REQUEST_STATUS_CD;
