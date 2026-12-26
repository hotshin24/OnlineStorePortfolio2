-- STB-123: 큰 DB 복사본에 V46을 올리기 전후에 볼 것 (20번이 쓰고 5번이 재고 판정한다)
-- 복사본에서만 쓴다. 모두 읽기다. ①②는 V46 바로 앞과 바로 뒤에 같은 것을 돌려 결과를 견준다(그 사이에 다른 V 파일이 끼면 안 된다).

-- ① 한도를 정한 상품. 앞뒤가 같아야 한다
SELECT COUNT(*) AS styles, SUM(DISCOUNT_LIMIT_RT IS NOT NULL) AS with_limit, SUM(DISCOUNT_LIMIT_RT = 0) AS limit_zero, MIN(DISCOUNT_LIMIT_RT) AS min_rt, MAX(DISCOUNT_LIMIT_RT) AS max_rt,
       (SELECT ATTR1_VAL FROM SYS_CODE WHERE CODE_GROUP_CD = 'PRODUCT_POLICY' AND CODE_CD = 'MAX_DISCOUNT_RATE_DEFAULT') AS company_default
  FROM PRD_STYLE;

-- ② 지금 한도를 넘는 할인을 상태마다 센다. 앞뒤가 같아야 한다 (V46은 가격을 고치지 않는다)
--    WAITING_APPROVAL: 새 규칙에서 승인이 막힌다. RESERVED: 적용하는 때에 막힌다. RUNNING: 끝날 때까지 이어진다
--    정가는 할인이 시작하는 때의 것으로 셈한다. 할인 도중에 정가가 바뀌는 것은 이 조회가 보지 않는다(서버는 본다)
SELECT s.state, COUNT(*) AS price_rows, COUNT(DISTINCT s.STYLE_ID) AS styles, SUM(s.sale * 100 < s.list_amt * (100 - s.limit_rt)) AS over_limit_rows,
       ROUND(MAX(CASE WHEN s.sale * 100 < s.list_amt * (100 - s.limit_rt) THEN 100 - s.sale * 100 / s.list_amt END), 2) AS deepest_over_rt
  FROM (SELECT h.STYLE_ID, h.SALE_PRICE_AMT AS sale,
               COALESCE((SELECT l.LIST_PRICE_AMT FROM PRD_PRICE_HIST l WHERE l.STYLE_ID = h.STYLE_ID AND l.PRICE_ROW_TYPE_CD = 'LIST_PRICE' AND l.REVOKED_AT IS NULL AND l.APPLY_START_AT <= h.APPLY_START_AT
                          ORDER BY l.APPLY_START_AT DESC, l.PRICE_HIST_ID DESC LIMIT 1), st.LIST_PRICE_AMT) AS list_amt,
               COALESCE(st.DISCOUNT_LIMIT_RT, (SELECT CAST(ATTR1_VAL AS UNSIGNED) FROM SYS_CODE WHERE CODE_GROUP_CD = 'PRODUCT_POLICY' AND CODE_CD = 'MAX_DISCOUNT_RATE_DEFAULT')) AS limit_rt,
               CASE WHEN h.APPLIED_AT IS NOT NULL THEN 'RUNNING' WHEN r.PRICE_CHANGE_APPROVAL_STATUS_CD = 'PENDING' THEN 'WAITING_APPROVAL' ELSE 'RESERVED' END AS state
          FROM PRD_PRICE_HIST h
          JOIN PRD_STYLE st ON st.STYLE_ID = h.STYLE_ID
          JOIN PRD_PRICE_CHANGE_REQUEST r ON r.PRICE_CHANGE_REQUEST_ID = h.PRICE_CHANGE_REQUEST_ID
         WHERE h.PRICE_ROW_TYPE_CD = 'SALE_PRICE' AND h.PRICE_CHANGE_REASON_CD <> 'RESTORE' AND h.REVOKED_AT IS NULL AND h.ENDED_AT IS NULL
           AND r.PRICE_CHANGE_REQUEST_STATUS_CD = 'REQUESTED' AND r.PRICE_CHANGE_APPROVAL_STATUS_CD IN ('PENDING', 'APPROVED', 'NOT_REQUIRED')) s
 GROUP BY s.state ORDER BY s.state;

-- ②-1 결재를 기다리는 종료 연장 (가격 행이 아니라 다른 표에 있다)
SELECT COUNT(*) AS waiting_end_changes, COALESCE(SUM(e.AFTER_APPLY_END_AT > e.BEFORE_APPLY_END_AT), 0) AS extensions
  FROM PRD_PRICE_APPLY_END_CHANGE e WHERE e.APPLY_END_CHANGE_STATUS_CD = 'PENDING';

-- ③ 뒤에만: 새 칸은 모두 비고, 새 표는 비고, 회사 기본은 값이 그대로이며 화면에서 고칠 수 없어야 한다 (0, 0, 앞의 값, N)
-- SELECT (SELECT COUNT(*) FROM PRD_STYLE WHERE DISCOUNT_LIMIT_APPLY_END_AT IS NOT NULL) AS end_at_filled, (SELECT COUNT(*) FROM PRD_DISCOUNT_LIMIT_CHANGE_REQUEST) AS request_rows,
--        ATTR1_VAL, ADMIN_VALUE_EDIT_YN FROM SYS_CODE WHERE CODE_GROUP_CD = 'PRODUCT_POLICY' AND CODE_CD = 'MAX_DISCOUNT_RATE_DEFAULT';
