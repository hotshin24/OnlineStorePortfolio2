"""주문 생성 뒤 마무리 (대용량 DB, 2026-12-20)
1) 재고: 현재고 수량 = 원장 합계가 되게 기초 재고 원장을 맞춤, 예약·할당은 남은 확보 합계
2) 통계: 2024~2026은 주문에서 계산(V15 계산 프로시저), 2020~2023 매출은 연도 매출로 나눠 넣고, 회원 통계는 회원 행에서 계산"""
import calendar, datetime as D
from db import q

YEAR_REV = {2020: 80_000_000_000, 2021: 80_000_000_000, 2022: 170_000_000_000, 2023: 250_000_000_000}
MONTH_W = [0.07, 0.06, 0.08, 0.08, 0.08, 0.07, 0.07, 0.06, 0.08, 0.10, 0.13, 0.12]
CH = [('PC', 0.25), ('MOBILE_WEB', 0.45), ('APP', 0.30)]


def stock():
    q("""DROP TABLE IF EXISTS scl_led;
CREATE TABLE scl_led ENGINE=InnoDB AS
SELECT STOCK_ID, SUM(NORMAL_DELTA_QTY) n, SUM(INSPECTION_PENDING_DELTA_QTY) ip, SUM(DEFECTIVE_DELTA_QTY) d, SUM(HOLD_DELTA_QTY) h, MAX(LEDGER_KEY_VAL = CONCAT('OPENING:', STOCK_ID)) has_open
  FROM INV_STOCK_LEDGER WHERE LEDGER_KEY_VAL <> CONCAT('OPENING:', STOCK_ID) GROUP BY STOCK_ID;
ALTER TABLE scl_led ADD PRIMARY KEY (STOCK_ID);
DROP TABLE IF EXISTS scl_cmt;
CREATE TABLE scl_cmt ENGINE=InnoDB AS
SELECT STOCK_ID, SUM(CASE WHEN STOCK_COMMITMENT_STATUS_CD = 'RESERVED' THEN REMAINING_COMMITTED_QTY ELSE 0 END) r,
       SUM(CASE WHEN STOCK_COMMITMENT_STATUS_CD = 'ALLOCATED' THEN REMAINING_COMMITTED_QTY ELSE 0 END) a
  FROM INV_STOCK_COMMITMENT WHERE STOCK_COMMITMENT_STATUS_CD IN ('RESERVED', 'ALLOCATED') GROUP BY STOCK_ID;
ALTER TABLE scl_cmt ADD PRIMARY KEY (STOCK_ID);""", owner=True)
    # 남길 정상 재고: 지금 값이 할당보다 작으면 할당 + 5
    q("""DROP TABLE IF EXISTS scl_new;
CREATE TABLE scl_new ENGINE=InnoDB AS
SELECT s.STOCK_ID, COALESCE(c.r, 0) r, COALESCE(c.a, 0) a,
  IF(COALESCE(c.r, 0) + COALESCE(c.a, 0) > 0, GREATEST(s.NORMAL_QTY, COALESCE(c.r, 0) + COALESCE(c.a, 0) + s.SAFETY_STOCK_QTY + 5), s.NORMAL_QTY) nq
FROM INV_STOCK s LEFT JOIN scl_cmt c ON c.STOCK_ID = s.STOCK_ID;
ALTER TABLE scl_new ADD PRIMARY KEY (STOCK_ID);
UPDATE INV_STOCK s JOIN scl_new x ON x.STOCK_ID = s.STOCK_ID
   SET s.SOLD_OUT_AT = IF(s.FIRST_SELLABLE_AT IS NOT NULL AND GREATEST(x.nq - x.r - x.a - s.SAFETY_STOCK_QTY, 0) = 0, COALESCE(s.SOLD_OUT_AT, NOW(6)), NULL),
       s.NORMAL_QTY = x.nq, s.RESERVED_QTY = x.r, s.ALLOCATED_QTY = x.a;""", owner=True)
    q("""UPDATE INV_STOCK s JOIN scl_led l ON l.STOCK_ID = s.STOCK_ID SET s.DEFECTIVE_QTY = GREATEST(s.DEFECTIVE_QTY, l.d);""", owner=True)
    # 기초 재고 원장: 있으면 고치고, 없으면 만든다 (그 SKU 스타일 최초 공개 직전 시각)
    q("""UPDATE INV_STOCK_LEDGER o JOIN INV_STOCK s ON s.STOCK_ID = o.STOCK_ID LEFT JOIN scl_led l ON l.STOCK_ID = o.STOCK_ID
   SET o.NORMAL_DELTA_QTY = s.NORMAL_QTY - COALESCE(l.n, 0), o.DEFECTIVE_DELTA_QTY = s.DEFECTIVE_QTY - COALESCE(l.d, 0),
       o.INSPECTION_PENDING_DELTA_QTY = s.INSPECTION_PENDING_QTY - COALESCE(l.ip, 0), o.HOLD_DELTA_QTY = s.HOLD_QTY - COALESCE(l.h, 0)
 WHERE o.LEDGER_KEY_VAL = CONCAT('OPENING:', o.STOCK_ID);""", owner=True)
    tpl = q("SELECT STOCK_LEDGER_ID i FROM INV_STOCK_LEDGER WHERE LEDGER_KEY_VAL LIKE 'OPENING:%' ORDER BY 1 LIMIT 1")[0]['i']
    cols = [r['c'] for r in q("SELECT COLUMN_NAME c FROM information_schema.COLUMNS WHERE TABLE_SCHEMA='shop' AND TABLE_NAME='INV_STOCK_LEDGER' AND EXTRA NOT LIKE '%GENERATED%' AND COLUMN_NAME <> 'STOCK_LEDGER_ID' ORDER BY ORDINAL_POSITION")]
    over = {'STOCK_ID': 's.STOCK_ID', 'LEDGER_KEY_VAL': "CONCAT('OPENING:', s.STOCK_ID)",
            'NORMAL_DELTA_QTY': 's.NORMAL_QTY - l.n', 'DEFECTIVE_DELTA_QTY': 's.DEFECTIVE_QTY - l.d',
            'INSPECTION_PENDING_DELTA_QTY': 's.INSPECTION_PENDING_QTY - l.ip', 'HOLD_DELTA_QTY': 's.HOLD_QTY - l.h',
            'PHYSICAL_TOTAL_DELTA_QTY': '(s.NORMAL_QTY - l.n) + (s.DEFECTIVE_QTY - l.d) + (s.INSPECTION_PENDING_QTY - l.ip) + (s.HOLD_QTY - l.h)',
            'BUSINESS_DT': 'DATE(st.FIRST_DISPLAYED_AT - INTERVAL 1 DAY)', 'CREATED_AT': 'st.FIRST_DISPLAYED_AT - INTERVAL 1 DAY'}
    sel = ', '.join(over.get(c, f't.{c}') for c in cols)
    q(f"""INSERT INTO INV_STOCK_LEDGER ({', '.join(cols)})
SELECT {sel} FROM INV_STOCK s JOIN scl_led l ON l.STOCK_ID = s.STOCK_ID AND l.has_open = 0
  JOIN PRD_SKU k ON k.SKU_ID = s.SKU_ID JOIN PRD_STYLE_COLOR sc ON sc.STYLE_COLOR_ID = k.STYLE_COLOR_ID JOIN PRD_STYLE st ON st.STYLE_ID = sc.STYLE_ID
  JOIN INV_STOCK_LEDGER t ON t.STOCK_LEDGER_ID = {tpl}
 WHERE NOT EXISTS (SELECT 1 FROM INV_STOCK_LEDGER x WHERE x.LEDGER_KEY_VAL = CONCAT('OPENING:', s.STOCK_ID));""", owner=True)
    bad = q("""SELECT COUNT(*) n FROM INV_STOCK s JOIN (SELECT STOCK_ID, SUM(NORMAL_DELTA_QTY) n, SUM(DEFECTIVE_DELTA_QTY) d FROM INV_STOCK_LEDGER GROUP BY STOCK_ID) l
  ON l.STOCK_ID = s.STOCK_ID WHERE l.n <> s.NORMAL_QTY OR l.d <> s.DEFECTIVE_QTY""")[0]['n']
    print('재고 ≠ 원장 합계:', bad)


def months(a, b):
    y, m = a
    while (y, m) <= b:
        last = calendar.monthrange(y, m)[1]
        s = D.date(y, m, 1); e = D.date(y, m, last)
        yield s, min(e, D.date(2026, 12, 19))
        y, m = (y + 1, 1) if m == 12 else (y, m + 1)


def stats():
    sales_cols = ("SALES_DT, SALES_CHANNEL_CD, PAID_ORDER_CNT, PAID_ITEM_QTY, REFUND_CNT, PRODUCT_SALES_AMT, GRADE_DISCOUNT_AMT, COUPON_DISCOUNT_AMT, "
                  "PROMOTION_DISCOUNT_AMT, EMPLOYEE_DISCOUNT_AMT, PAYMENT_METHOD_DISCOUNT_AMT, DELIVERY_FEE_AMT, PAID_AMT, PG_PAID_AMT, DEPOSIT_USED_AMT, "
                  "POINT_USED_AMT, CANCEL_REFUND_AMT, NET_SALES_AMT, GUEST_PAID_ORDER_CNT, GUEST_NET_SALES_AMT")
    mem_cols = ("STAT_DT, JOIN_CHANNEL_CD, JOIN_CNT, WITHDRAWAL_CONFIRMED_CNT, DORMANT_CONVERTED_CNT, DORMANT_RELEASED_CNT, ACTIVE_MEMBER_CNT, "
                "DORMANT_MEMBER_CNT, WITHDRAWAL_PENDING_MEMBER_CNT, SUSPENDED_MEMBER_CNT, GRADE_MEMBER_COUNT_JSON")
    q("CALL SYS_BATCH_RUN_START('SYS_STAT_DAILY_AGGREGATE', '2026-12-19', 'MANUAL', 1, NULL, @r); CREATE TABLE IF NOT EXISTS scl_run (id BIGINT); DELETE FROM scl_run; INSERT INTO scl_run VALUES (@r);", owner=True)
    run = q("SELECT id FROM scl_run")[0]['id']
    print('통계 실행 번호', run)
    q("DELETE FROM SYS_STAT_DAILY_SALES WHERE SALES_DT < '2026-12-20'; DELETE FROM SYS_STAT_DAILY_MEMBER WHERE STAT_DT < '2026-12-20'; DELETE FROM PRD_SALES_DAILY_STAT WHERE SALES_DT < '2026-12-20';", owner=True)
    for s, e in months((2020, 3), (2026, 12)):
        sql = [f"CALL SYS_STAT_MEMBER_CALC('{s}', '{e}', NOW(6), 0);",
               f"INSERT INTO SYS_STAT_DAILY_MEMBER ({mem_cols}, AGGREGATED_AT, BATCH_RUN_ID, CREATED_BY_TYPE_CD, CREATED_BY) SELECT {mem_cols}, NOW(6), {run}, 'BATCH', 'SYS_STAT_DAILY_AGGREGATE' FROM tmp_stat_member;"]
        if s.year >= 2024:
            sql += [f"CALL SYS_STAT_SALES_CALC('{s}', '{e}', NOW(6), 0);",
                    f"INSERT INTO SYS_STAT_DAILY_SALES ({sales_cols}, AGGREGATED_AT, BATCH_RUN_ID, CREATED_BY_TYPE_CD, CREATED_BY) SELECT {sales_cols}, NOW(6), {run}, 'BATCH', 'SYS_STAT_DAILY_AGGREGATE' FROM tmp_stat_sales;",
                    f"CALL PRD_SALES_CALC('{s}', '{e}', NOW(6), 0);",
                    "INSERT INTO PRD_SALES_DAILY_STAT (SALES_DT, SKU_ID, STYLE_ID, STYLE_COLOR_ID, ORDER_QTY, ORDER_AMT, CANCELED_QTY, CANCEL_AMT, AGGREGATED_AT, CREATED_BY_TYPE_CD, CREATED_BY) "
                    "SELECT SALES_DT, SKU_ID, STYLE_ID, STYLE_COLOR_ID, ORDER_QTY, ORDER_AMT, CANCELED_QTY, CANCEL_AMT, NOW(6), 'BATCH', 'PRD_SALES_AGGREGATE' FROM tmp_prd_sales;"]
        else:
            sql.append(old_sales(s, e, run))
        q('\n'.join(sql), owner=True)
        print(s.strftime('%Y-%m'), end=' ', flush=True)
    q(f"CALL SYS_BATCH_RUN_END({run}, 'SUCCEEDED', NULL, JSON_OBJECT('note', '대용량 DB 통계 일괄 계산 2020-03~2026-12-19'))", owner=True)
    print()


def old_sales(s, e, run):
    """2020~2023: 연도 매출 × 달 가중치를 날마다(요일 차이) 채널별로 나눔. 평균 객단가 67만 원, 환불 12%"""
    y, m = s.year, s.month
    days = (e - s).days + 1
    w = MONTH_W[m - 1]
    if y == 2020: w = w / sum(MONTH_W[2:]) if m >= 3 else 0
    net_m = YEAR_REV[y] * w
    rows = []
    for k in range(days):
        d = s + D.timedelta(days=k)
        f = [1.0, 0.95, 0.95, 1.0, 1.05, 1.15, 1.1][d.weekday()]
        rows.append((d, f))
    tot = sum(f for _, f in rows)
    out = []
    for d, f in rows:
        for ch, cs in CH:
            net = round(net_m * f / tot * cs, -1)
            paid = round(net / 0.88, -1); refund = paid - net
            cnt = max(1, round(paid / 670000)); rcnt = round(cnt * 0.12)
            vat = 0
            out.append(f"('{d}', '{ch}', {cnt}, {cnt}, {rcnt}, {paid}, 0, 0, 0, 0, 0, 0, {paid}, {paid}, 0, 0, {refund}, {net}, 0, 0)")
    return (f"INSERT INTO SYS_STAT_DAILY_SALES (SALES_DT, SALES_CHANNEL_CD, PAID_ORDER_CNT, PAID_ITEM_QTY, REFUND_CNT, PRODUCT_SALES_AMT, GRADE_DISCOUNT_AMT, "
            "COUPON_DISCOUNT_AMT, PROMOTION_DISCOUNT_AMT, EMPLOYEE_DISCOUNT_AMT, PAYMENT_METHOD_DISCOUNT_AMT, DELIVERY_FEE_AMT, PAID_AMT, PG_PAID_AMT, "
            "DEPOSIT_USED_AMT, POINT_USED_AMT, CANCEL_REFUND_AMT, NET_SALES_AMT, GUEST_PAID_ORDER_CNT, GUEST_NET_SALES_AMT, AGGREGATED_AT, "
            "BATCH_RUN_ID, CREATED_BY_TYPE_CD, CREATED_BY) VALUES " + ',\n'.join(r[:-1] + f", NOW(6), {run}, 'BATCH', 'SYS_STAT_DAILY_AGGREGATE')" for r in out) + ';')


if __name__ == '__main__':
    import sys
    for step in sys.argv[1:]:
        globals()[step]()
