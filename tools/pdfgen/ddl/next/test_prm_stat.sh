#!/bin/bash
# V212 할인 실적 집계 시험. verify.py가 테스트 데이터까지 넣고 남겨 둔 컨테이너(shop-verify)에서 돈다 (15번)
cd "$(dirname "$0")/../../../.."
q(){ docker exec -i -e MYSQL_PWD="$(cat /tmp/s15pw)" shop-verify mysql -uroot -N --default-character-set=utf8mb4 "$@" verify; }
echo "== 시험용으로 CHECK 끄기"; echo "SELECT CONCAT('ALTER TABLE ', TABLE_NAME, ' ALTER CHECK ', CONSTRAINT_NAME, ' NOT ENFORCED;') FROM information_schema.TABLE_CONSTRAINTS WHERE TABLE_SCHEMA='verify' AND CONSTRAINT_TYPE='CHECK' AND TABLE_NAME IN ('ORD_ORDER_ITEM_DETAIL','INV_STOCK_LEDGER','ORD_ORDER','ORD_ORDER_ITEM','ORD_ORDER_ITEM_STATUS_HIST')" | q | q
echo "== 시험"; q --force < tools/pdfgen/ddl/next/test_prm_stat.sql 2>&1 | tee /tmp/prm_stat.txt
echo "== 동시 ①: 다른 집계가 잡은 기록은 건너뜀"
echo "CALL T_CHG(101,'2026-12-19','COUPON_HIST:C1','ISSUED_COUPON_CNT',1,0); CALL T_CHG(101,'2026-12-19','COUPON_HIST:C2','ISSUED_COUPON_CNT',1,0); CALL T_CHG(101,'2026-12-19','COUPON_HIST:C3','ISSUED_COUPON_CNT',1,0);" | q
(echo "SET SESSION TRANSACTION ISOLATION LEVEL READ COMMITTED; START TRANSACTION; SELECT COUNT(*) FROM (SELECT 1 FROM PRM_DISCOUNT_POLICY_DAILY_STAT_CHANGE WHERE CHANGE_EVENT_KEY_VAL IN ('COUPON_HIST:C1','COUPON_HIST:C2') FOR UPDATE) x; DO SLEEP(5); ROLLBACK;" | q) & sleep 2
echo "CALL PRM_STAT_APPLY_DUE(1,@a,@f); SELECT '도중 반영/실패 (기대 1 0)',@a,@f;" | q; wait
echo "CALL PRM_STAT_APPLY_DUE(1,@a,@f); SELECT '뒤에 반영/실패 (기대 2 0)',@a,@f; SELECT '합계 (기대 3)', ISSUED_COUPON_CNT FROM PRM_DISCOUNT_POLICY_DAILY_STAT WHERE DISCOUNT_POLICY_ID=101 AND STAT_DT='2026-12-19';" | q
echo "== 동시 ②: 집계 4개 + 새 기록을 넣는 세션 2개"
for w in 1 2; do (for i in $(seq 1 400); do echo "CALL T_CHG(101,'2026-12-$((10+i%8))','COUPON_HIST:W$w-$i','USED_COUPON_CNT',1,0);"; done | q --force 2>&1 | sort | uniq -c) & done
for a in 1 2 3 4; do (for i in $(seq 1 12); do echo "CALL PRM_STAT_APPLY_DUE(1,@a,@f); SELECT '집계$a', @a, @f; DO SLEEP(0.1);"; done | q --force 2>&1 | awk '{x+=$2;f+=$3;n=$1} END{print n, "반영", x, "실패", f}') & done; wait
echo "UPDATE PRM_DISCOUNT_POLICY_DAILY_STAT_CHANGE SET NEXT_ATTEMPT_AT=NULL WHERE PROCESS_STATUS_CD='PENDING'; CALL PRM_STAT_APPLY_DUE(1,@a,@f); SELECT '남은 것 반영', @a, @f;
SELECT '사용 합계 (기대 800)', SUM(METRIC_DELTA_VAL) FROM PRM_DISCOUNT_POLICY_DAILY_STAT_CHANGE WHERE CHANGE_EVENT_KEY_VAL LIKE 'COUPON_HIST:W%' AND PROCESS_STATUS_CD='APPLIED';
SELECT '날짜마다 실적-기록 차이 (기대 0행)', s.STAT_DT, s.USED_COUPON_CNT, c.n FROM PRM_DISCOUNT_POLICY_DAILY_STAT s JOIN (SELECT STAT_DT, SUM(METRIC_DELTA_VAL) n FROM PRM_DISCOUNT_POLICY_DAILY_STAT_CHANGE WHERE CHANGE_EVENT_KEY_VAL LIKE 'COUPON_HIST:W%' GROUP BY STAT_DT) c ON c.STAT_DT=s.STAT_DT WHERE s.DISCOUNT_POLICY_ID=101 AND s.USED_COUPON_CNT<>c.n;" | q | tee /tmp/prm_stat2.txt
# 하나라도 다르거나 오류면 실패로 끝낸다
bad=$(grep -c -E "^(다름|ERROR)" /tmp/prm_stat.txt); ok=$(grep -c "^OK" /tmp/prm_stat.txt); sum=$(awk -F'\t' '/사용 합계/{print $2}' /tmp/prm_stat2.txt); gap=$(grep -c "실적-기록 차이" /tmp/prm_stat2.txt)
echo "할인 실적 시험: 맞음 $ok, 다름·오류 $bad, 동시 처리 합계 $sum(800이어야 함), 어긋난 날짜 $gap"
[ "$bad" = 0 ] && [ "$ok" -ge 45 ] && [ "$sum" = 800 ] && [ "$gap" = 0 ]
