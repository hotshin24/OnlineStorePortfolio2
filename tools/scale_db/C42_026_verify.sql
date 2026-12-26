-- C42-026 / 1번 실행용. 맥북 실행 금지. 정지된 shop_big 사본에서 실행.
-- s1/hot + V347 선행 필수. V353~355 적용 전/후 같은 변수로 EXPLAIN 부분을 각각 수집한다.
-- 이 파일의 기준 시각은 고정하며 캐시를 새 값처럼 반환하지 않는다.
-- 동의 비교는 현재 행이 회원 C-198 A대로 최신 시각/ID를 가리키는 자료가 전제다.
-- 전체 이력 기준 SQL은 70초 실패 가능: 512MB 서버가 아닌 여유 있는 검증 사본에서 대조한다.
-- 동의부터 좁은 자료/CTE 시험을 먼저 돌리고 대용량 대조는 한 조회씩 실행한다.
SET @from = '2026-12-21 00:00:00.000000';
SET @prevFrom = '2026-12-14 00:00:00.000000';
SET @to = '2026-12-28 00:00:00.000000';
SET @statFrom = DATE('2026-12-27');
SET @statTo = DATE('2026-12-27');
SET @until = CAST('2026-12-27 04:46:40.193016' AS DATETIME(6));
SET @end = LEAST(TIMESTAMP(@statTo + INTERVAL 1 DAY), @until);
START TRANSACTION WITH CONSISTENT SNAPSHOT;

-- 1. 회원 계산: 시간은 CALL 전체도 재고, 아래 3개 실행 계획도 각각 수집한다.
CALL SYS_STAT_MEMBER_CALC(@statFrom, @statTo, @until, 1);

EXPLAIN ANALYZE
SELECT e.dt, e.ch, SUM(e.k = 'J') AS j, SUM(e.k = 'W') AS w, SUM(e.k = 'D') AS dc, SUM(e.k = 'R') AS dr
      FROM (SELECT DATE(m.JOINED_AT) AS dt, a.JOIN_CHANNEL_CD AS ch, 'J' AS k FROM MBR_MEMBER m JOIN MBR_JOIN_ATTRIBUTION a ON a.MEMBER_ID = m.MEMBER_ID
             WHERE m.TEST_ACCOUNT_YN = 'N' AND m.JOINED_AT >= @statFrom AND m.JOINED_AT < @end
            UNION ALL
            SELECT DATE(m.WITHDRAWN_AT), a.JOIN_CHANNEL_CD, 'W' FROM MBR_MEMBER m JOIN MBR_JOIN_ATTRIBUTION a ON a.MEMBER_ID = m.MEMBER_ID
             WHERE m.TEST_ACCOUNT_YN = 'N' AND m.WITHDRAWN_AT >= @statFrom AND m.WITHDRAWN_AT < @end
            UNION ALL
            SELECT DATE(m.DORMANT_CONVERTED_AT), a.JOIN_CHANNEL_CD, 'D' FROM MBR_MEMBER m JOIN MBR_JOIN_ATTRIBUTION a ON a.MEMBER_ID = m.MEMBER_ID
             WHERE m.TEST_ACCOUNT_YN = 'N' AND m.DORMANT_CONVERTED_AT >= @statFrom AND m.DORMANT_CONVERTED_AT < @end
            UNION ALL
            SELECT DATE(m.DORMANT_RELEASED_AT), a.JOIN_CHANNEL_CD, 'R' FROM MBR_MEMBER m JOIN MBR_JOIN_ATTRIBUTION a ON a.MEMBER_ID = m.MEMBER_ID
             WHERE m.TEST_ACCOUNT_YN = 'N' AND m.DORMANT_RELEASED_AT >= @statFrom AND m.DORMANT_RELEASED_AT < @end) e
     GROUP BY e.dt, e.ch;

EXPLAIN ANALYZE
SELECT a.JOIN_CHANNEL_CD AS ch, SUM(m.MEMBER_STATUS_CD = 'ACTIVE') AS act, SUM(m.MEMBER_STATUS_CD = 'DORMANT') AS dor,
           SUM(m.MEMBER_STATUS_CD = 'WITHDRAWAL_PENDING') AS pen, SUM(m.MEMBER_STATUS_CD = 'SUSPENDED') AS sus
      FROM MBR_MEMBER m JOIN MBR_JOIN_ATTRIBUTION a ON a.MEMBER_ID = m.MEMBER_ID
     WHERE m.TEST_ACCOUNT_YN = 'N'
     GROUP BY a.JOIN_CHANNEL_CD;

EXPLAIN ANALYZE
SELECT g.ch, JSON_OBJECTAGG(g.cd, g.cnt) AS js
      FROM (SELECT a.JOIN_CHANNEL_CD AS ch, gr.GRADE_CD AS cd, COUNT(*) AS cnt
              FROM MBR_MEMBER m JOIN MBR_JOIN_ATTRIBUTION a ON a.MEMBER_ID = m.MEMBER_ID JOIN MBR_GRADE gr ON gr.GRADE_ID = m.GRADE_ID
             WHERE m.TEST_ACCOUNT_YN = 'N' AND m.MEMBER_STATUS_CD = 'ACTIVE'
             GROUP BY a.JOIN_CHANNEL_CD, gr.GRADE_CD) g
     GROUP BY g.ch;

-- CALL 결과와 원천 집계 대조. mismatch 3개 모두 0이어야 한다.
-- 누락 행까지 확인: 날짜당 PC/MOBILE_WEB/APP 3행이어야 한다.
SELECT COUNT(*) AS actualRows, (DATEDIFF(@statTo, @statFrom) + 1) * 3 AS expectedRows FROM tmp_stat_member;
SELECT 'memberEvents' AS comparison, COUNT(*) AS mismatch
FROM tmp_stat_member t LEFT JOIN (SELECT e.dt, e.ch, SUM(e.k = 'J') AS j, SUM(e.k = 'W') AS w, SUM(e.k = 'D') AS dc, SUM(e.k = 'R') AS dr
      FROM (SELECT DATE(m.JOINED_AT) AS dt, a.JOIN_CHANNEL_CD AS ch, 'J' AS k FROM MBR_MEMBER m JOIN MBR_JOIN_ATTRIBUTION a ON a.MEMBER_ID = m.MEMBER_ID
             WHERE m.TEST_ACCOUNT_YN = 'N' AND m.JOINED_AT >= @statFrom AND m.JOINED_AT < @end
            UNION ALL
            SELECT DATE(m.WITHDRAWN_AT), a.JOIN_CHANNEL_CD, 'W' FROM MBR_MEMBER m JOIN MBR_JOIN_ATTRIBUTION a ON a.MEMBER_ID = m.MEMBER_ID
             WHERE m.TEST_ACCOUNT_YN = 'N' AND m.WITHDRAWN_AT >= @statFrom AND m.WITHDRAWN_AT < @end
            UNION ALL
            SELECT DATE(m.DORMANT_CONVERTED_AT), a.JOIN_CHANNEL_CD, 'D' FROM MBR_MEMBER m JOIN MBR_JOIN_ATTRIBUTION a ON a.MEMBER_ID = m.MEMBER_ID
             WHERE m.TEST_ACCOUNT_YN = 'N' AND m.DORMANT_CONVERTED_AT >= @statFrom AND m.DORMANT_CONVERTED_AT < @end
            UNION ALL
            SELECT DATE(m.DORMANT_RELEASED_AT), a.JOIN_CHANNEL_CD, 'R' FROM MBR_MEMBER m JOIN MBR_JOIN_ATTRIBUTION a ON a.MEMBER_ID = m.MEMBER_ID
             WHERE m.TEST_ACCOUNT_YN = 'N' AND m.DORMANT_RELEASED_AT >= @statFrom AND m.DORMANT_RELEASED_AT < @end) e
     GROUP BY e.dt, e.ch) x ON x.dt=t.STAT_DT AND x.ch=t.JOIN_CHANNEL_CD
WHERE NOT (t.JOIN_CNT <=> COALESCE(x.j,0)) OR NOT (t.WITHDRAWAL_CONFIRMED_CNT <=> COALESCE(x.w,0))
 OR NOT (t.DORMANT_CONVERTED_CNT <=> COALESCE(x.dc,0)) OR NOT (t.DORMANT_RELEASED_CNT <=> COALESCE(x.dr,0));
SELECT 'memberStatus' AS comparison, COUNT(*) AS mismatch
FROM tmp_stat_member t LEFT JOIN (SELECT a.JOIN_CHANNEL_CD AS ch, SUM(m.MEMBER_STATUS_CD = 'ACTIVE') AS act, SUM(m.MEMBER_STATUS_CD = 'DORMANT') AS dor,
           SUM(m.MEMBER_STATUS_CD = 'WITHDRAWAL_PENDING') AS pen, SUM(m.MEMBER_STATUS_CD = 'SUSPENDED') AS sus
      FROM MBR_MEMBER m JOIN MBR_JOIN_ATTRIBUTION a ON a.MEMBER_ID = m.MEMBER_ID
     WHERE m.TEST_ACCOUNT_YN = 'N'
     GROUP BY a.JOIN_CHANNEL_CD) x ON x.ch=t.JOIN_CHANNEL_CD
WHERE NOT (t.ACTIVE_MEMBER_CNT <=> COALESCE(x.act,0)) OR NOT (t.DORMANT_MEMBER_CNT <=> COALESCE(x.dor,0))
 OR NOT (t.WITHDRAWAL_PENDING_MEMBER_CNT <=> COALESCE(x.pen,0)) OR NOT (t.SUSPENDED_MEMBER_CNT <=> COALESCE(x.sus,0));
SELECT 'memberGrade' AS comparison, COUNT(*) AS mismatch
FROM tmp_stat_member t LEFT JOIN (SELECT g.ch, JSON_OBJECTAGG(g.cd, g.cnt) AS js
      FROM (SELECT a.JOIN_CHANNEL_CD AS ch, gr.GRADE_CD AS cd, COUNT(*) AS cnt
              FROM MBR_MEMBER m JOIN MBR_JOIN_ATTRIBUTION a ON a.MEMBER_ID = m.MEMBER_ID JOIN MBR_GRADE gr ON gr.GRADE_ID = m.GRADE_ID
             WHERE m.TEST_ACCOUNT_YN = 'N' AND m.MEMBER_STATUS_CD = 'ACTIVE'
             GROUP BY a.JOIN_CHANNEL_CD, gr.GRADE_CD) g
     GROUP BY g.ch) x ON x.ch=t.JOIN_CHANNEL_CD
WHERE NOT (t.GRADE_ACTIVE_MEMBER_CNT_JSON <=> COALESCE(x.js, JSON_OBJECT()));

-- buyers: 변경 전/후 실행 계획. 첫 구매자 SQL은 동일하며 색인만 달라진다.
EXPLAIN ANALYZE
SELECT COALESCE(SUM(b.periodCd = 'CUR'), 0) AS buyerCnt,
               COALESCE(SUM(b.periodCd = 'CUR' AND NOT EXISTS (SELECT 1 FROM ORD_ORDER p WHERE p.MEMBER_ID = b.MEMBER_ID
                   AND p.ORDERED_AT < @from AND p.PAYMENT_COMPLETED_AT < @from)), 0) AS firstCnt,
               COALESCE(SUM(b.periodCd = 'PREV'), 0) AS prevBuyerCnt,
               COALESCE(SUM(b.periodCd = 'PREV' AND NOT EXISTS (SELECT 1 FROM ORD_ORDER p WHERE p.MEMBER_ID = b.MEMBER_ID
                   AND p.ORDERED_AT < @prevFrom AND p.PAYMENT_COMPLETED_AT < @prevFrom)), 0) AS prevFirstCnt
          FROM (SELECT DISTINCT o.MEMBER_ID, IF(o.PAYMENT_COMPLETED_AT >= @from, 'CUR', 'PREV') AS periodCd
                  FROM ORD_ORDER o
                 WHERE o.PAYMENT_COMPLETED_AT >= @prevFrom AND o.PAYMENT_COMPLETED_AT < @to
                   AND o.MEMBER_ID IS NOT NULL AND  NOT EXISTS (SELECT 1 FROM ORD_MEMBER_ORDER_DETAIL t WHERE t.ORDER_ID = o.ORDER_ID AND t.ORDER_TEST_ACCOUNT_YN = 'Y') ) b;
EXPLAIN ANALYZE
SELECT COALESCE(SUM(b.periodCd = 'CUR'), 0) AS buyerCnt,
               COALESCE(SUM(b.periodCd = 'CUR' AND NOT EXISTS (SELECT 1 FROM ORD_ORDER p WHERE p.MEMBER_ID = b.MEMBER_ID
                   AND p.ORDERED_AT < @from AND p.PAYMENT_COMPLETED_AT < @from)), 0) AS firstCnt,
               COALESCE(SUM(b.periodCd = 'PREV'), 0) AS prevBuyerCnt,
               COALESCE(SUM(b.periodCd = 'PREV' AND NOT EXISTS (SELECT 1 FROM ORD_ORDER p WHERE p.MEMBER_ID = b.MEMBER_ID
                   AND p.ORDERED_AT < @prevFrom AND p.PAYMENT_COMPLETED_AT < @prevFrom)), 0) AS prevFirstCnt
          FROM (SELECT DISTINCT o.MEMBER_ID, IF(o.PAYMENT_COMPLETED_AT >= @from, 'CUR', 'PREV') AS periodCd
                  FROM ORD_ORDER o
                 WHERE o.PAYMENT_COMPLETED_AT >= @prevFrom AND o.PAYMENT_COMPLETED_AT < @to
                   AND o.MEMBER_ID IS NOT NULL AND  NOT EXISTS (SELECT 1 FROM ORD_MEMBER_ORDER_DETAIL t WHERE t.ORDER_ID = o.ORDER_ID AND t.ORDER_TEST_ACCOUNT_YN = 'Y') ) b;
DROP TEMPORARY TABLE IF EXISTS c42026_buyers_before;
CREATE TEMPORARY TABLE c42026_buyers_before AS
SELECT COALESCE(SUM(b.periodCd = 'CUR'), 0) AS buyerCnt,
               COALESCE(SUM(b.periodCd = 'CUR' AND NOT EXISTS (SELECT 1 FROM ORD_ORDER p WHERE p.MEMBER_ID = b.MEMBER_ID
                   AND p.ORDERED_AT < @from AND p.PAYMENT_COMPLETED_AT < @from)), 0) AS firstCnt,
               COALESCE(SUM(b.periodCd = 'PREV'), 0) AS prevBuyerCnt,
               COALESCE(SUM(b.periodCd = 'PREV' AND NOT EXISTS (SELECT 1 FROM ORD_ORDER p WHERE p.MEMBER_ID = b.MEMBER_ID
                   AND p.ORDERED_AT < @prevFrom AND p.PAYMENT_COMPLETED_AT < @prevFrom)), 0) AS prevFirstCnt
          FROM (SELECT DISTINCT o.MEMBER_ID, IF(o.PAYMENT_COMPLETED_AT >= @from, 'CUR', 'PREV') AS periodCd
                  FROM ORD_ORDER o
                 WHERE o.PAYMENT_COMPLETED_AT >= @prevFrom AND o.PAYMENT_COMPLETED_AT < @to
                   AND o.MEMBER_ID IS NOT NULL AND  NOT EXISTS (SELECT 1 FROM ORD_MEMBER_ORDER_DETAIL t WHERE t.ORDER_ID = o.ORDER_ID AND t.ORDER_TEST_ACCOUNT_YN = 'Y') ) b;
DROP TEMPORARY TABLE IF EXISTS c42026_buyers_after;
CREATE TEMPORARY TABLE c42026_buyers_after AS
SELECT COALESCE(SUM(b.periodCd = 'CUR'), 0) AS buyerCnt,
               COALESCE(SUM(b.periodCd = 'CUR' AND NOT EXISTS (SELECT 1 FROM ORD_ORDER p WHERE p.MEMBER_ID = b.MEMBER_ID
                   AND p.ORDERED_AT < @from AND p.PAYMENT_COMPLETED_AT < @from)), 0) AS firstCnt,
               COALESCE(SUM(b.periodCd = 'PREV'), 0) AS prevBuyerCnt,
               COALESCE(SUM(b.periodCd = 'PREV' AND NOT EXISTS (SELECT 1 FROM ORD_ORDER p WHERE p.MEMBER_ID = b.MEMBER_ID
                   AND p.ORDERED_AT < @prevFrom AND p.PAYMENT_COMPLETED_AT < @prevFrom)), 0) AS prevFirstCnt
          FROM (SELECT DISTINCT o.MEMBER_ID, IF(o.PAYMENT_COMPLETED_AT >= @from, 'CUR', 'PREV') AS periodCd
                  FROM ORD_ORDER o
                 WHERE o.PAYMENT_COMPLETED_AT >= @prevFrom AND o.PAYMENT_COMPLETED_AT < @to
                   AND o.MEMBER_ID IS NOT NULL AND  NOT EXISTS (SELECT 1 FROM ORD_MEMBER_ORDER_DETAIL t WHERE t.ORDER_ID = o.ORDER_ID AND t.ORDER_TEST_ACCOUNT_YN = 'Y') ) b;
SELECT 'buyers' AS comparison, COUNT(*) AS mismatch FROM c42026_buyers_before b CROSS JOIN c42026_buyers_after a WHERE NOT (b.buyerCnt <=> a.buyerCnt AND b.firstCnt <=> a.firstCnt AND b.prevBuyerCnt <=> a.prevBuyerCnt AND b.prevFirstCnt <=> a.prevFirstCnt);

-- consents: 변경 전/후 실행 계획. 첫 구매자 SQL은 동일하며 색인만 달라진다.
EXPLAIN ANALYZE
WITH bounds AS (
            SELECT CAST(@to AS DATETIME(6)) AS toAt, CAST(@from AS DATETIME(6)) AS fromAt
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
EXPLAIN ANALYZE
WITH bounds AS (
            SELECT CAST(@to AS DATETIME(6)) AS toAt, CAST(@from AS DATETIME(6)) AS fromAt
        ), changedKeys AS (
            -- 끝 이후 변경도 포함: 과거 기간을 조회할 때 현재 행을 과거 값으로 오인하지 않는다.
            SELECT DISTINCT c.MEMBER_ID, c.CONSENT_ITEM_CD
              FROM MBR_CONSENT c
             WHERE c.CONSENT_ITEM_CD IN ('ADVERTISING_SMS', 'ADVERTISING_EMAIL', 'NIGHT_ADVERTISING')
               AND c.CONSENT_CHANGED_AT >= (SELECT fromAt FROM bounds)
        ), latestChoice AS (
            SELECT c.MEMBER_ID, c.CONSENT_ITEM_CD, c.AGREED_YN, c.CONSENT_CHANGED_AT
              FROM MBR_CONSENT c
             WHERE c.CURRENT_YN = 'Y'
               AND c.CONSENT_ITEM_CD IN ('ADVERTISING_SMS', 'ADVERTISING_EMAIL', 'NIGHT_ADVERTISING')
               AND c.CONSENT_CHANGED_AT < (SELECT fromAt FROM bounds)
            UNION ALL
            SELECT e.MEMBER_ID, e.CONSENT_ITEM_CD, e.AGREED_YN, e.CONSENT_CHANGED_AT
              FROM changedKeys k
              JOIN MBR_CONSENT e ON e.CONSENT_ID = (
                   SELECT c.CONSENT_ID FROM MBR_CONSENT c
                    WHERE c.MEMBER_ID = k.MEMBER_ID AND c.CONSENT_ITEM_CD = k.CONSENT_ITEM_CD
                      AND c.CONSENT_CHANGED_AT < (SELECT toAt FROM bounds)
                    ORDER BY c.CONSENT_CHANGED_AT DESC, c.CONSENT_ID DESC LIMIT 1)
        ), previousChoice AS (
            SELECT e.MEMBER_ID, e.CONSENT_ITEM_CD, e.AGREED_YN,
                   CASE WHEN e.CONSENT_CHANGED_AT < (SELECT fromAt FROM bounds) THEN e.AGREED_YN
                        ELSE (SELECT c.AGREED_YN FROM MBR_CONSENT c
                               WHERE c.MEMBER_ID = e.MEMBER_ID AND c.CONSENT_ITEM_CD = e.CONSENT_ITEM_CD
                                 AND c.CONSENT_CHANGED_AT < (SELECT fromAt FROM bounds)
                               ORDER BY c.CONSENT_CHANGED_AT DESC, c.CONSENT_ID DESC LIMIT 1)
                   END AS previousAgreedYn
              FROM latestChoice e
              JOIN MBR_MEMBER m ON m.MEMBER_ID = e.MEMBER_ID
             WHERE m.MEMBER_STATUS_CD IN ('ACTIVE', 'DORMANT', 'WITHDRAWAL_PENDING', 'SUSPENDED')
               AND m.TEST_ACCOUNT_YN = 'N'
        ), totals AS (
            SELECT p.CONSENT_ITEM_CD AS itemCd, SUM(p.AGREED_YN = 'Y') AS agreedCnt,
                   SUM(p.AGREED_YN = 'Y' AND COALESCE(p.previousAgreedYn, 'N') = 'N') AS todayAgreedCnt,
                   SUM(p.AGREED_YN = 'N' AND COALESCE(p.previousAgreedYn, 'N') = 'Y') AS todayRevokedCnt
              FROM previousChoice p GROUP BY p.CONSENT_ITEM_CD
        )
        SELECT codes.itemCd, COALESCE(t.agreedCnt, 0) AS agreedCnt,
               COALESCE(t.todayAgreedCnt, 0) AS todayAgreedCnt, COALESCE(t.todayRevokedCnt, 0) AS todayRevokedCnt
          FROM (SELECT 'ADVERTISING_SMS' AS itemCd UNION ALL SELECT 'ADVERTISING_EMAIL'
                UNION ALL SELECT 'NIGHT_ADVERTISING') codes
          LEFT JOIN totals t ON t.itemCd = codes.itemCd;
DROP TEMPORARY TABLE IF EXISTS c42026_consents_before;
CREATE TEMPORARY TABLE c42026_consents_before AS
WITH bounds AS (
            SELECT CAST(@to AS DATETIME(6)) AS toAt, CAST(@from AS DATETIME(6)) AS fromAt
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
DROP TEMPORARY TABLE IF EXISTS c42026_consents_after;
CREATE TEMPORARY TABLE c42026_consents_after AS
WITH bounds AS (
            SELECT CAST(@to AS DATETIME(6)) AS toAt, CAST(@from AS DATETIME(6)) AS fromAt
        ), changedKeys AS (
            -- 끝 이후 변경도 포함: 과거 기간을 조회할 때 현재 행을 과거 값으로 오인하지 않는다.
            SELECT DISTINCT c.MEMBER_ID, c.CONSENT_ITEM_CD
              FROM MBR_CONSENT c
             WHERE c.CONSENT_ITEM_CD IN ('ADVERTISING_SMS', 'ADVERTISING_EMAIL', 'NIGHT_ADVERTISING')
               AND c.CONSENT_CHANGED_AT >= (SELECT fromAt FROM bounds)
        ), latestChoice AS (
            SELECT c.MEMBER_ID, c.CONSENT_ITEM_CD, c.AGREED_YN, c.CONSENT_CHANGED_AT
              FROM MBR_CONSENT c
             WHERE c.CURRENT_YN = 'Y'
               AND c.CONSENT_ITEM_CD IN ('ADVERTISING_SMS', 'ADVERTISING_EMAIL', 'NIGHT_ADVERTISING')
               AND c.CONSENT_CHANGED_AT < (SELECT fromAt FROM bounds)
            UNION ALL
            SELECT e.MEMBER_ID, e.CONSENT_ITEM_CD, e.AGREED_YN, e.CONSENT_CHANGED_AT
              FROM changedKeys k
              JOIN MBR_CONSENT e ON e.CONSENT_ID = (
                   SELECT c.CONSENT_ID FROM MBR_CONSENT c
                    WHERE c.MEMBER_ID = k.MEMBER_ID AND c.CONSENT_ITEM_CD = k.CONSENT_ITEM_CD
                      AND c.CONSENT_CHANGED_AT < (SELECT toAt FROM bounds)
                    ORDER BY c.CONSENT_CHANGED_AT DESC, c.CONSENT_ID DESC LIMIT 1)
        ), previousChoice AS (
            SELECT e.MEMBER_ID, e.CONSENT_ITEM_CD, e.AGREED_YN,
                   CASE WHEN e.CONSENT_CHANGED_AT < (SELECT fromAt FROM bounds) THEN e.AGREED_YN
                        ELSE (SELECT c.AGREED_YN FROM MBR_CONSENT c
                               WHERE c.MEMBER_ID = e.MEMBER_ID AND c.CONSENT_ITEM_CD = e.CONSENT_ITEM_CD
                                 AND c.CONSENT_CHANGED_AT < (SELECT fromAt FROM bounds)
                               ORDER BY c.CONSENT_CHANGED_AT DESC, c.CONSENT_ID DESC LIMIT 1)
                   END AS previousAgreedYn
              FROM latestChoice e
              JOIN MBR_MEMBER m ON m.MEMBER_ID = e.MEMBER_ID
             WHERE m.MEMBER_STATUS_CD IN ('ACTIVE', 'DORMANT', 'WITHDRAWAL_PENDING', 'SUSPENDED')
               AND m.TEST_ACCOUNT_YN = 'N'
        ), totals AS (
            SELECT p.CONSENT_ITEM_CD AS itemCd, SUM(p.AGREED_YN = 'Y') AS agreedCnt,
                   SUM(p.AGREED_YN = 'Y' AND COALESCE(p.previousAgreedYn, 'N') = 'N') AS todayAgreedCnt,
                   SUM(p.AGREED_YN = 'N' AND COALESCE(p.previousAgreedYn, 'N') = 'Y') AS todayRevokedCnt
              FROM previousChoice p GROUP BY p.CONSENT_ITEM_CD
        )
        SELECT codes.itemCd, COALESCE(t.agreedCnt, 0) AS agreedCnt,
               COALESCE(t.todayAgreedCnt, 0) AS todayAgreedCnt, COALESCE(t.todayRevokedCnt, 0) AS todayRevokedCnt
          FROM (SELECT 'ADVERTISING_SMS' AS itemCd UNION ALL SELECT 'ADVERTISING_EMAIL'
                UNION ALL SELECT 'NIGHT_ADVERTISING') codes
          LEFT JOIN totals t ON t.itemCd = codes.itemCd;
SELECT 'consents' AS comparison, COUNT(*) AS mismatch FROM c42026_consents_before b LEFT JOIN c42026_consents_after a ON a.itemCd=b.itemCd WHERE a.itemCd IS NULL OR NOT (b.agreedCnt <=> a.agreedCnt AND b.todayAgreedCnt <=> a.todayAgreedCnt AND b.todayRevokedCnt <=> a.todayRevokedCnt);
SELECT 'consentsExtra' AS comparison, COUNT(*) AS mismatch FROM c42026_consents_after a LEFT JOIN c42026_consents_before b ON a.itemCd=b.itemCd WHERE b.itemCd IS NULL;

-- 다시 실행할 경계: from/to = 12-26/12-27(종료 이후 변경), 12-27/12-28, 12-28/12-29(미래),
-- prevFrom/from/to = 12-14/12-21/12-28. 실제 기간·동일 시각·탈퇴·테스트 계정은 DB 시험도 실행한다.
-- 한 조회 3초 목표는 실제 EXPLAIN ANALYZE actual time과 CALL 벽시계로 판정한다.
ROLLBACK;
