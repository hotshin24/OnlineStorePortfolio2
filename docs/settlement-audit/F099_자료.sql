-- C42-004: 검수 DB 전용. 운영/공유 검수 DB에 적용하지 않는다.
-- 1번이 별도 검수 DB의 복구 가능한 스냅샷을 먼저 확보한다.
-- 아래 NULL을 그 별도 DB 이름으로 직접 바꿔야 INSERT가 가능하다.
-- 기본은 전부 ROLLBACK. HTTP 시험은 다른 연결이라 COMMIT 전 행을 볼 수 없다.
-- HTTP 시험이 필요하면 검토 후 마지막 ROLLBACK만 COMMIT으로 바꾼 사본을 실행한다.
-- HTTP 시험 후에는 해당 별도 DB를 사전 스냅샷으로 복원한다.
-- API가 남긴 원장/이력을 임의 DELETE하지 않는다. 은행/송금/매출인식 배치 조작 없음.
SET @f099_allowed_db = NULL;
SET @f099_ym = '202610';
START TRANSACTION;
SELECT DATABASE() AS actual_db, @f099_allowed_db AS allowed_db,
       CLOSING_YM, SETTLEMENT_CLOSING_STATUS_CD, HANDED_OVER_AT
  FROM SCM_SETTLEMENT_MONTHLY_CLOSING ORDER BY CLOSING_YM FOR UPDATE;
-- 종료 월이며 기존 월이 없고, 뒤에 닫힌 월이 없고, 앞의 열린 월도 없어야 한다.
-- full_review의 202611(회계전달), 202612(미래 가마감)가 있으면 0행: 정상적인 보호 결과.
-- 그 자료를 UPDATE해서 통과시키지 않는다. 1번/33번의 별도 검수 자료가 필요하다.
INSERT INTO SCM_SETTLEMENT_MONTHLY_CLOSING
  (CLOSING_YM, CREATED_BY_TYPE_CD, CREATED_BY, CREATED_AT)
SELECT @f099_ym, 'SYSTEM', 'C42-004-F099', CURRENT_TIMESTAMP(6)
 WHERE DATABASE() = @f099_allowed_db
   AND @f099_ym REGEXP '^[0-9]{4}(0[1-9]|1[0-2])$'
   AND @f099_ym < DATE_FORMAT(CURRENT_DATE(), '%Y%m')
   AND NOT EXISTS (SELECT 1 FROM SCM_SETTLEMENT_MONTHLY_CLOSING
                    WHERE CLOSING_YM = @f099_ym
                       OR (CLOSING_YM > @f099_ym AND SETTLEMENT_CLOSING_STATUS_CD <> 'OPEN')
                       OR (CLOSING_YM < @f099_ym AND SETTLEMENT_CLOSING_STATUS_CD = 'OPEN'));
SELECT ROW_COUNT() AS inserted_rows_must_be_1;
SELECT MIN(CLOSING_YM) AS openYm FROM SCM_SETTLEMENT_MONTHLY_CLOSING
 WHERE SETTLEMENT_CLOSING_STATUS_CD = 'OPEN';
-- 이 SQL은 열린 달만 준비한다. 같은 달 재고마감/승인 기초잔액/원가/조정은 만들지 않는다.
-- GET 상세 checks와 F099.mjs의 모든 preflight를 별도 확인해야 한다.
-- F099.mjs는 마지막 need(false) 때문에 준비가 맞아도 성공하지 않는 사전 점검이다.
ROLLBACK;
