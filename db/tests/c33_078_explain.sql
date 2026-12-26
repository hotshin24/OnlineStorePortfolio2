-- C33-078: 1번이 대용량 DB에서 순서대로 실행. 자료 변경 없이 EXPLAIN ANALYZE만 수행한다.

SET @c33_from = CURRENT_DATE, @c33_to = CURRENT_DATE + INTERVAL 1 DAY;

-- 1. 홈: 공급 기한 초과 (기존 목록의 복잡한 사유 조인 제거)
EXPLAIN ANALYZE
SELECT COUNT(*)
          FROM ORD_ORDER_ITEM_DETAIL d
          JOIN ORD_ORDER_ITEM i ON i.ORDER_ITEM_ID = d.ORDER_ITEM_ID
          JOIN ORD_ORDER o ON o.ORDER_ID = i.ORDER_ID
          JOIN ORD_ORDER_DETAIL od ON od.ORDER_ID = o.ORDER_ID
         WHERE d.ORDER_ITEM_STATUS_CD IN ('PAID', 'SHIPMENT_REQUESTED', 'SHIPPED')
           AND d.SUPPLY_ACTION_DUE_DT < CURRENT_DATE
           AND d.ORDER_QTY - d.CANCELED_QTY >
               (SELECT COALESCE(SUM(x.SHIPPED_QTY), 0) FROM DLV_SHIPMENT_REQUEST_ITEM x
                 WHERE x.ORDER_ITEM_ID = i.ORDER_ITEM_ID AND x.SHIPMENT_REQUEST_REASON_CD = 'ORDER');

-- 2. 통계/애널리틱스 공통: 실시간 상품 합계
EXPLAIN ANALYZE
SELECT oi.ORDER_ID, SUM(oi.ORDER_QTY) AS qty, SUM(dt.ITEM_PAYMENT_METHOD_DISCOUNT_AMT) AS pmd
              FROM ORD_ORDER o2 FORCE INDEX (IX_ORD_ORDER_PAYMENT_COMPLETED_AT)
              STRAIGHT_JOIN ORD_ORDER_ITEM oi ON oi.ORDER_ID = o2.ORDER_ID
              STRAIGHT_JOIN ORD_ORDER_ITEM_DETAIL dt ON dt.ORDER_ITEM_ID = oi.ORDER_ITEM_ID
             WHERE o2.PAYMENT_COMPLETED_AT >= @c33_from AND o2.PAYMENT_COMPLETED_AT < @c33_to
             GROUP BY oi.ORDER_ID;

-- 3. 통계/애널리틱스 공통: 완료 환불 합계
EXPLAIN ANALYZE
SELECT DATE(r.COMPLETED_AT) AS dt, o.SALES_CHANNEL_CD AS ch, COUNT(*) AS cnt, SUM(r.REFUND_TOTAL_AMT) AS amt,
           SUM(CASE WHEN o.GUEST_ORDER_YN = 'Y' THEN r.REFUND_TOTAL_AMT ELSE 0 END) AS gamt
      FROM PAY_REFUND_REQUEST r
      JOIN ORD_ORDER o ON o.ORDER_ID = r.ORDER_ID
      LEFT JOIN ORD_MEMBER_ORDER_DETAIL md ON md.ORDER_ID = o.ORDER_ID
     WHERE COALESCE(r.PAYMENT_REFUND_REASON_CD, '') <> 'WITHDRAWAL_DEPOSIT_REFUND' AND r.REFUND_REQUEST_STATUS_CD = 'COMPLETED' AND r.COMPLETED_AT >= @c33_from AND r.COMPLETED_AT < @c33_to
       AND o.PAYMENT_COMPLETED_AT IS NOT NULL AND COALESCE(md.ORDER_TEST_ACCOUNT_YN, 'N') = 'N'
     GROUP BY DATE(r.COMPLETED_AT), o.SALES_CHANNEL_CD;

-- 4. 알림: 동의 회원 분모 (미사용 로그인/휴면 조회 제거)
EXPLAIN ANALYZE
SELECT COUNT(*) FROM MBR_MEMBER
         WHERE MEMBER_STATUS_CD IN ('ACTIVE', 'DORMANT', 'WITHDRAWAL_PENDING', 'SUSPENDED') AND TEST_ACCOUNT_YN = 'N';

-- 5. 알림: 동의 상태 비교 (시작 직전 전체 이력 정렬 제거)
EXPLAIN ANALYZE
WITH bounds AS (
            SELECT CAST(@c33_to AS DATETIME(6)) AS toAt, CAST(@c33_from AS DATETIME(6)) AS fromAt
        ), eligible AS (
            SELECT c.MEMBER_ID, c.CONSENT_ITEM_CD, c.AGREED_YN, c.CONSENT_CHANGED_AT, c.CONSENT_ID
              FROM MBR_CONSENT c
              JOIN MBR_MEMBER m ON m.MEMBER_ID = c.MEMBER_ID
             WHERE m.MEMBER_STATUS_CD IN ('ACTIVE', 'DORMANT', 'WITHDRAWAL_PENDING', 'SUSPENDED')
               AND m.TEST_ACCOUNT_YN = 'N'
               AND c.CONSENT_ITEM_CD IN ('ADVERTISING_SMS', 'ADVERTISING_EMAIL', 'NIGHT_ADVERTISING')
               AND c.CONSENT_CHANGED_AT < (SELECT toAt FROM bounds)
        ), latestChoice AS (
            SELECT c.*, ROW_NUMBER() OVER (PARTITION BY c.MEMBER_ID, c.CONSENT_ITEM_CD
                       ORDER BY c.CONSENT_CHANGED_AT DESC, c.CONSENT_ID DESC) AS rn
              FROM eligible c
        ), previousChoice AS (
            SELECT e.MEMBER_ID, e.CONSENT_ITEM_CD,
                   CASE WHEN e.CONSENT_CHANGED_AT < (SELECT fromAt FROM bounds)
                        THEN e.AGREED_YN
                        ELSE (SELECT p.AGREED_YN FROM MBR_CONSENT p
                               WHERE p.MEMBER_ID = e.MEMBER_ID AND p.CONSENT_ITEM_CD = e.CONSENT_ITEM_CD
                                 AND p.CONSENT_CHANGED_AT < (SELECT fromAt FROM bounds)
                               ORDER BY p.CONSENT_CHANGED_AT DESC, p.CONSENT_ID DESC LIMIT 1)
                   END AS AGREED_YN
              FROM latestChoice e WHERE e.rn = 1
        ), totals AS (
            SELECT e.CONSENT_ITEM_CD AS itemCd, SUM(e.AGREED_YN = 'Y') AS agreedCnt,
                   SUM(e.AGREED_YN = 'Y' AND COALESCE(p.AGREED_YN, 'N') = 'N') AS todayAgreedCnt,
                   SUM(e.AGREED_YN = 'N' AND COALESCE(p.AGREED_YN, 'N') = 'Y') AS todayRevokedCnt
              FROM latestChoice e
              LEFT JOIN previousChoice p ON p.MEMBER_ID = e.MEMBER_ID
               AND p.CONSENT_ITEM_CD = e.CONSENT_ITEM_CD
             WHERE e.rn = 1 GROUP BY e.CONSENT_ITEM_CD
        )
        SELECT codes.itemCd, COALESCE(t.agreedCnt, 0) AS agreedCnt,
               COALESCE(t.todayAgreedCnt, 0) AS todayAgreedCnt, COALESCE(t.todayRevokedCnt, 0) AS todayRevokedCnt
          FROM (SELECT 'ADVERTISING_SMS' AS itemCd UNION ALL SELECT 'ADVERTISING_EMAIL'
                UNION ALL SELECT 'NIGHT_ADVERTISING') codes
          LEFT JOIN totals t ON t.itemCd = codes.itemCd;

SET @c33_from = CURRENT_DATE - INTERVAL 29 DAY;

-- 6. 애널리틱스: 가입 유입별 구매 여부 (회원/결제시각 색인)
EXPLAIN ANALYZE
SELECT COALESCE(ja.JOIN_UTM_SOURCE_VAL, CONCAT(ja.REFERRER_DOMAIN_VAL, ' (referral)'), '(direct)') AS sourceVal,
               COUNT(*) AS joinCnt,
               SUM(EXISTS (SELECT 1 FROM ORD_ORDER o WHERE o.MEMBER_ID = m.MEMBER_ID
                             AND o.PAYMENT_COMPLETED_AT >= @c33_from AND o.PAYMENT_COMPLETED_AT < @c33_to)) AS buyerCnt
          FROM MBR_MEMBER m
          LEFT JOIN MBR_JOIN_ATTRIBUTION ja ON ja.MEMBER_ID = m.MEMBER_ID
         WHERE m.CREATED_AT >= @c33_from AND m.CREATED_AT < @c33_to AND m.TEST_ACCOUNT_YN = 'N'
         GROUP BY sourceVal;
