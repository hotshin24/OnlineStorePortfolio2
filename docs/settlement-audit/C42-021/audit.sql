-- C42-021 / MySQL 8 / 1번만 실행. 복사 완료·양쪽 쓰기 중지 상태에서 실행.
-- 원본 shop과 shop_expo가 같은 MySQL에 있어야 함. 통계/재고를 보정하지 않음.
USE shop_expo;
SET SESSION max_execution_time=55000;
SET SESSION group_concat_max_len=16777216;
SET time_zone='+09:00';
SET @from=COALESCE(@from,'2020-01-01'), @until=COALESCE(@until,'2026-12-28');
START TRANSACTION WITH CONSISTENT SNAPSHOT, READ ONLY;
-- 모든 표의 정확한 행 수. 원본 전용/대상 전용도 NULL로 드러냄.
SELECT GROUP_CONCAT(CONCAT('SELECT ',QUOTE(t.TABLE_NAME),' table_name,',
 IF(t.has_source,CONCAT('(SELECT COUNT(*) FROM shop.`',t.TABLE_NAME,'`)'),'NULL'),' source_rows,',
 IF(t.has_target,CONCAT('(SELECT COUNT(*) FROM shop_expo.`',t.TABLE_NAME,'`)'),'NULL'),' copied_rows') SEPARATOR ' UNION ALL ') INTO @q
FROM (SELECT TABLE_NAME,MAX(TABLE_SCHEMA='shop') has_source,MAX(TABLE_SCHEMA='shop_expo') has_target
 FROM information_schema.tables WHERE TABLE_SCHEMA IN ('shop','shop_expo') AND TABLE_TYPE='BASE TABLE' GROUP BY TABLE_NAME) t;
PREPARE audit_stmt FROM @q;
EXECUTE audit_stmt;
DEALLOCATE PREPARE audit_stmt;
-- 양쪽에 있는 모든 숫자 금액 칸. 누락 칸은 별도 출력. 각 칸을 독립 합산해 조인 증폭 방지.
SELECT c.TABLE_SCHEMA,c.TABLE_NAME,c.COLUMN_NAME,'missing_peer_amount_column' issue
FROM information_schema.columns c LEFT JOIN information_schema.columns p
 ON p.TABLE_SCHEMA=IF(c.TABLE_SCHEMA='shop','shop_expo','shop') AND p.TABLE_NAME=c.TABLE_NAME AND p.COLUMN_NAME=c.COLUMN_NAME
WHERE c.TABLE_SCHEMA IN ('shop','shop_expo') AND c.COLUMN_NAME REGEXP '_AMT$' AND p.COLUMN_NAME IS NULL;
SELECT GROUP_CONCAT(CONCAT('SELECT ',QUOTE(CONCAT(c.TABLE_NAME,'.',c.COLUMN_NAME)), ' amount_column,',
 '(SELECT COALESCE(SUM(`',c.COLUMN_NAME,'`),0) FROM shop.`',c.TABLE_NAME,'`) source_amount,',
 '(SELECT COALESCE(SUM(`',c.COLUMN_NAME,'`),0) FROM shop_expo.`',c.TABLE_NAME,'`) copied_amount') SEPARATOR ' UNION ALL ') INTO @q
FROM information_schema.columns c JOIN information_schema.columns p
 ON p.TABLE_SCHEMA='shop_expo' AND p.TABLE_NAME=c.TABLE_NAME AND p.COLUMN_NAME=c.COLUMN_NAME
WHERE c.TABLE_SCHEMA='shop' AND c.COLUMN_NAME REGEXP '_AMT$' AND c.DATA_TYPE IN ('decimal','bigint','int','smallint','mediumint','tinyint','double','float');
PREPARE audit_stmt FROM @q;
EXECUTE audit_stmt;
DEALLOCATE PREPARE audit_stmt;
-- ST 결제 완료일/환불 완료일 기준. 정산 인식 매출과 혼동하지 않음.
WITH events AS (
 SELECT o.PAYMENT_COMPLETED_AT dt,o.PAYMENT_AMT+o.DEPOSIT_USED_AMT+o.POINT_USED_AMT paid,0 refund,1 orders
 FROM ORD_ORDER o LEFT JOIN ORD_MEMBER_ORDER_DETAIL m USING(ORDER_ID)
 WHERE o.PAYMENT_COMPLETED_AT>=@from AND o.PAYMENT_COMPLETED_AT<@until AND COALESCE(m.ORDER_TEST_ACCOUNT_YN,'N')='N'
 UNION ALL
 SELECT r.COMPLETED_AT,0,r.REFUND_TOTAL_AMT,0 FROM PAY_REFUND_REQUEST r JOIN ORD_ORDER o USING(ORDER_ID)
 LEFT JOIN ORD_MEMBER_ORDER_DETAIL m USING(ORDER_ID)
 WHERE r.COMPLETED_AT>=@from AND r.COMPLETED_AT<@until AND r.REFUND_REQUEST_STATUS_CD='COMPLETED'
 AND COALESCE(r.PAYMENT_REFUND_REASON_CD,'')<>'WITHDRAWAL_DEPOSIT_REFUND'
 AND o.PAYMENT_COMPLETED_AT IS NOT NULL AND COALESCE(m.ORDER_TEST_ACCOUNT_YN,'N')='N'
), all_values AS (
 SELECT dt,paid source_paid,refund source_refund,orders source_orders,0 stored_paid,0 stored_refund,0 stored_orders,0 stored_net FROM events
 UNION ALL
 SELECT SALES_DT,0,0,0,PAID_AMT,REFUND_TOTAL_AMT,PAID_ORDER_CNT,NET_SALES_AMT FROM SYS_STAT_DAILY_SALES WHERE SALES_DT>=@from AND SALES_DT<@until
), periods AS (
 SELECT 'YEAR' period_type,DATE_FORMAT(dt,'%Y') period_key,v.* FROM all_values v
 UNION ALL SELECT 'MONTH',DATE_FORMAT(dt,'%Y-%m'),v.* FROM all_values v
)
SELECT period_type,period_key,SUM(source_orders) source_orders,SUM(stored_orders) stored_orders,
 SUM(source_paid) source_paid,SUM(stored_paid) stored_paid,SUM(source_paid-stored_paid) paid_delta,
 SUM(source_refund) source_refund,SUM(stored_refund) stored_refund,SUM(source_refund-stored_refund) refund_delta,
 SUM(source_paid-source_refund-stored_net) net_delta
FROM periods GROUP BY period_type,period_key ORDER BY period_type,period_key;

-- shop: 원본 기대 200건은 실제 출력으로 확인; 200건만으로 동일 판정 금지.
WITH ledger AS (
 SELECT STOCK_ID,SUM(NORMAL_DELTA_QTY) n,SUM(INSPECTION_PENDING_DELTA_QTY) i,SUM(DEFECTIVE_DELTA_QTY) d,SUM(HOLD_DELTA_QTY) h,COUNT(*) cnt
 FROM shop.INV_STOCK_LEDGER GROUP BY STOCK_ID
), differences AS (
 SELECT s.STOCK_ID,s.NORMAL_QTY-COALESCE(l.n,0) n,s.INSPECTION_PENDING_QTY-COALESCE(l.i,0) i,
 s.DEFECTIVE_QTY-COALESCE(l.d,0) d,s.HOLD_QTY-COALESCE(l.h,0) h,l.cnt IS NULL missing_ledger
 FROM shop.INV_STOCK s LEFT JOIN ledger l USING(STOCK_ID)
) SELECT * FROM differences WHERE n<>0 OR i<>0 OR d<>0 OR h<>0 OR missing_ledger;

-- shop_expo: 원본 기대 200건은 실제 출력으로 확인; 200건만으로 동일 판정 금지.
WITH ledger AS (
 SELECT STOCK_ID,SUM(NORMAL_DELTA_QTY) n,SUM(INSPECTION_PENDING_DELTA_QTY) i,SUM(DEFECTIVE_DELTA_QTY) d,SUM(HOLD_DELTA_QTY) h,COUNT(*) cnt
 FROM shop_expo.INV_STOCK_LEDGER GROUP BY STOCK_ID
), differences AS (
 SELECT s.STOCK_ID,s.NORMAL_QTY-COALESCE(l.n,0) n,s.INSPECTION_PENDING_QTY-COALESCE(l.i,0) i,
 s.DEFECTIVE_QTY-COALESCE(l.d,0) d,s.HOLD_QTY-COALESCE(l.h,0) h,l.cnt IS NULL missing_ledger
 FROM shop_expo.INV_STOCK s LEFT JOIN ledger l USING(STOCK_ID)
) SELECT * FROM differences WHERE n<>0 OR i<>0 OR d<>0 OR h<>0 OR missing_ledger;

WITH source_ledger AS (
 SELECT STOCK_ID,SUM(NORMAL_DELTA_QTY) n,SUM(INSPECTION_PENDING_DELTA_QTY) i,SUM(DEFECTIVE_DELTA_QTY) d,SUM(HOLD_DELTA_QTY) h,COUNT(*) cnt
 FROM shop.INV_STOCK_LEDGER GROUP BY STOCK_ID
), source_diff AS (
 SELECT s.STOCK_ID,s.NORMAL_QTY-COALESCE(l.n,0) n,s.INSPECTION_PENDING_QTY-COALESCE(l.i,0) i,
 s.DEFECTIVE_QTY-COALESCE(l.d,0) d,s.HOLD_QTY-COALESCE(l.h,0) h,l.cnt IS NULL missing_source_ledger
 FROM shop.INV_STOCK s LEFT JOIN source_ledger l USING(STOCK_ID)
), target_ledger AS (
 SELECT STOCK_ID,SUM(NORMAL_DELTA_QTY) n,SUM(INSPECTION_PENDING_DELTA_QTY) i,SUM(DEFECTIVE_DELTA_QTY) d,SUM(HOLD_DELTA_QTY) h,COUNT(*) cnt
 FROM shop_expo.INV_STOCK_LEDGER GROUP BY STOCK_ID
), target_diff AS (
 SELECT s.STOCK_ID,s.NORMAL_QTY-COALESCE(l.n,0) n,s.INSPECTION_PENDING_QTY-COALESCE(l.i,0) i,
 s.DEFECTIVE_QTY-COALESCE(l.d,0) d,s.HOLD_QTY-COALESCE(l.h,0) h,l.cnt IS NULL missing_target_ledger
 FROM shop_expo.INV_STOCK s LEFT JOIN target_ledger l USING(STOCK_ID)
), keys_all AS (SELECT STOCK_ID FROM source_diff UNION SELECT STOCK_ID FROM target_diff)
SELECT 'stock_baseline_changed' check_name,k.STOCK_ID,a.n source_normal,b.n copied_normal,a.i source_inspection,b.i copied_inspection,
 a.d source_defective,b.d copied_defective,a.h source_hold,b.h copied_hold,a.missing_source_ledger,b.missing_target_ledger
FROM keys_all k LEFT JOIN source_diff a USING(STOCK_ID) LEFT JOIN target_diff b USING(STOCK_ID)
WHERE a.STOCK_ID IS NULL OR b.STOCK_ID IS NULL OR NOT(a.n<=>b.n) OR NOT(a.i<=>b.i) OR NOT(a.d<=>b.d) OR NOT(a.h<=>b.h)
 OR a.missing_source_ledger<>b.missing_target_ledger;
-- 변경 순서는 시각 대신 AFTER_ORDER_ITEM_ROW_VER. 이력 없는 상품도 표시.
WITH ranked AS (
 SELECT h.*,ROW_NUMBER() OVER(PARTITION BY ORDER_ITEM_ID ORDER BY AFTER_ORDER_ITEM_ROW_VER DESC,ORDER_ITEM_STATUS_HIST_ID DESC) rn
 FROM ORD_ORDER_ITEM_STATUS_HIST h
)
SELECT d.ORDER_ITEM_ID,d.ORDER_ITEM_STATUS_CD,h.AFTER_STATUS_CD,h.AFTER_ORDER_ITEM_ROW_VER,d.ROW_VER
FROM ORD_ORDER_ITEM_DETAIL d LEFT JOIN ranked h ON h.ORDER_ITEM_ID=d.ORDER_ITEM_ID AND h.rn=1
WHERE h.ORDER_ITEM_ID IS NULL OR NOT(d.ORDER_ITEM_STATUS_CD<=>h.AFTER_STATUS_CD);
ROLLBACK;
