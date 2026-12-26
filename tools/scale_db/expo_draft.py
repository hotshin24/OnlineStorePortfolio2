"""C42-010: DB에 접속하지 않는 발표 날짜 연결 초안. 출력은 실행 승인이 아니다.
옛 gen_orders/finish/clone/db는 import하지 않는다(.env 읽기/제약 해제 방지).
"""
import argparse
import datetime as dt
import json
from decimal import Decimal, ROUND_FLOOR

START = dt.datetime(2026, 12, 21)
END = dt.datetime(2026, 12, 28)
WEEKDAY = [100, 95, 95, 100, 105, 115, 110]
# 가상 행사 가중치. 실제 관측치/확정 회계 기준이 아니며 오너 검수 대상.
EVENT = {'2026-12-24': 110, '2026-12-25': 120}
# 최신 V340 DDL에서 확인한 이름. V341/342 수령 뒤 추가 칸/필수값 대조가 필요하다.
COLUMNS = {
    'ORD_ORDER': ['ORDER_ID', 'ORDER_NO', 'ORDER_REQUEST_KEY_VAL', 'PAYMENT_COMPLETED_AT'],
    'ORD_MEMBER_ORDER_DETAIL': ['ORDER_ID', 'ORDER_TEST_ACCOUNT_YN'],
    'ORD_ORDER_ITEM': ['ORDER_ITEM_ID', 'ORDER_ID', 'SKU_ID'],
    'PAY_PAYMENT': ['PAYMENT_ID', 'ORDER_ID', 'APPROVED_AMT', 'REFUNDABLE_AMT'],
    'PAY_PAYMENT_REFUND': ['PAYMENT_REFUND_ID', 'PAYMENT_ID', 'REFUND_AMT'],
    'PAY_PAYMENT_REFUND_DETAIL': ['PAYMENT_REFUND_ID'],
    'PAY_REFUND_REQUEST': ['REFUND_REQUEST_ID', 'REFUND_TOTAL_AMT'],
    'DLV_SHIPMENT_WAYBILL': ['SHIPMENT_WAYBILL_ID', 'SHIPMENT_WAYBILL_STATUS_CD'],
    'DLV_SHIPMENT_WAYBILL_ITEM': ['SHIPMENT_WAYBILL_ID', 'SHIPMENT_REQUEST_ITEM_ID', 'NET_SHIPPED_QTY'],
    'PRD_STYLE_DISPLAY_CONTENT_HIST': ['STYLE_DISPLAY_CONTENT_HIST_ID', 'STYLE_ID'],
    'PRD_SKU_SALES_DAILY_STAT': ['SALES_DT', 'SKU_ID', 'RETURNED_QTY'],
    'SYS_STAT_DAILY_SALES': ['SALES_DT', 'SALES_CHANNEL_CD', 'REFUND_TOTAL_AMT'],
    'SCM_SETTLEMENT_REVENUE_LEDGER': ['REVENUE_LEDGER_ID', 'REFUND_REQUEST_ID', 'COST_AMT'],
}


def allocate(total, weights):
    exact = [Decimal(total) * w / sum(weights) for w in weights]
    values = [int(x.to_integral_value(rounding=ROUND_FLOOR)) for x in exact]
    rank = sorted(range(len(values)), key=lambda i: (-(exact[i] - values[i]), i))
    for i in rank[:total - sum(values)]:
        values[i] += 1
    return values


def request_key(day, sequence):
    # 같은 날 부분 재실행도 같은 순번으로 시작하여 중복 생성 방지. 주문번호와 별개.
    return f'expo-202612-v1:{day}:{sequence:06d}'


def plan(until):
    if until.tzinfo is not None or not END <= until <= END + dt.timedelta(hours=12):
        raise ValueError('KST 현지시각 2026-12-28 00:00~12:00만 허용')
    days = [START + dt.timedelta(days=i) for i in range(7)]
    weights = [Decimal(WEEKDAY[d.weekday()] * EVENT.get(str(d.date()), 100)) for d in days]
    counts = allocate(2150 * 7, weights)
    result = []
    for d, n in zip(days, counts):
        result.append({'day': str(d.date()), 'until_exclusive': (d + dt.timedelta(days=1)).isoformat(),
                       'orders': n, 'net_target_won': n * 600000,
                       'key_first': request_key(str(d.date()), 0), 'event_weight': EVENT.get(str(d.date()), 100)})
    if until > END:
        n = 2150 * int((until - END).total_seconds()) // 86400
        result.append({'day': str(END.date()), 'until_exclusive': until.isoformat(),
                       'orders': n, 'net_target_won': n * 600000,
                       'key_first': request_key(str(END.date()), 0), 'event_weight': 100})
    return result


def preflight_sql():
    pairs = [(t, c) for t, cols in COLUMNS.items() for c in cols]
    required = '\nUNION ALL\n'.join(f"SELECT '{t}' AS t, '{c}' AS c" for t, c in pairs)
    return """-- 초안: 출력 모두 0이어야 함. mysql --force 금지. shop-expo 격리 확인은 1번.
SET SESSION max_execution_time = 55000;
SELECT 'missing_v342' AS check_name, NOT EXISTS (
 SELECT 1 FROM flyway_schema_history WHERE version = '342' AND success = 1) AS bad_count, 0 AS amount_delta;
WITH required AS (""" + required + """)
SELECT 'missing_column' AS check_name, COUNT(*) AS bad_count, 0 AS amount_delta
FROM required r LEFT JOIN information_schema.COLUMNS c
 ON c.TABLE_SCHEMA = DATABASE() AND c.TABLE_NAME = r.t AND c.COLUMN_NAME = r.c
WHERE c.COLUMN_NAME IS NULL;
-- 버전 하나가 있다고 앞 버전 성공이 보장되지는 않음: 실패 이력도 확인.
SELECT 'failed_migration' AS check_name, COUNT(*) AS bad_count, 0 AS amount_delta
FROM flyway_schema_history WHERE success = 0;
"""


def aggregate_sql(day):
    if not START.date() <= dt.date.fromisoformat(day) < END.date():
        raise ValueError('저장 통계는 12-21~27만. 28일 오늘은 원천 실시간 조회')
    return ("-- 정식 배치만. 재집계 범위 정책이 12-21까지 포함하는지 먼저 확인.\n"
            f"CALL SYS_STAT_DAILY_AGGREGATE_RUN('MANUAL', NULL, '{day}', NULL);\n"
            f"CALL PRD_SALES_AGGREGATE_RUN('MANUAL', NULL, '{day}', NULL);\n")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--until', default='2026-12-28T00:00:00')
    parser.add_argument('--emit', choices=['plan', 'preflight', 'aggregate'], default='plan')
    args = parser.parse_args()
    rows = plan(dt.datetime.fromisoformat(args.until))
    if args.emit == 'preflight':
        print(preflight_sql(), end='')
    elif args.emit == 'aggregate':
        # ST-6: 28일 아침은 오늘 원천 조회. 저장 배치는 전날까지만.
        print(aggregate_sql(min(rows[-1]['day'], '2026-12-27')), end='')
    else:
        print(json.dumps({'stage': 'DRAFT_BLOCKED_V342_AND_SERVICE_ADAPTER', 'timezone': 'Asia/Seoul',
                          'net_definition': 'PG+deposit+point at payment completion minus completed total refunds',
                          'days': rows}, ensure_ascii=False, indent=2))

if __name__ == '__main__':
    main()
