"""Operator-only test payment audit. No payment approval/cancel API is called."""
import argparse
import base64
import datetime as dt
import hashlib
import hmac
import json
import os
import re
import subprocess
import sys
import time
import urllib.parse
import urllib.request
import uuid
from decimal import Decimal


class NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        raise ValueError('리다이렉트 거절')


def http(url, headers, body=None):
    req = urllib.request.Request(url, data=body, headers=headers)
    with urllib.request.build_opener(NoRedirect()).open(req, timeout=10) as response:
        return response.read(1024 * 1024)


def toss(number):
    key = os.environ.get('SHOP_TOSS_SECRET_KEY', '')
    if not key.startswith(('test_sk_', 'test_gsk_')) or 'live' in key.lower():
        raise ValueError('테스트 시크릿 키 환경 변수 필요')
    auth = base64.b64encode((key + ':').encode()).decode()
    pg = json.loads(http('https://api.tosspayments.com/v1/payments/orders/' +
                         urllib.parse.quote(number, safe=''), {'Authorization': 'Basic ' + auth}))
    if pg.get('orderId') != number or not pg.get('paymentKey'):
        raise ValueError('토스 조회 식별값 불일치')
    return pg


# Explicit field lists avoid exporting customer, memo, account or request key data.
SECTIONS = {
    'payment': ('PAY_PAYMENT x', 'x.PAYMENT_ID=p.PAYMENT_ID',
                'PAYMENT_NO PG_CD PG_TRANSACTION_NO PAYMENT_STATUS_CD REQUEST_AMT APPROVED_AMT PG_CANCELED_AMT PG_BALANCE_AMT OUTSIDE_PG_REFUNDED_AMT REFUND_PENDING_AMT RESULT_CONFIRM_ROUTE_CD'),
    'processing': ('PAY_PAYMENT_PROCESSING x', 'x.PAYMENT_ID=p.PAYMENT_ID',
                   'PG_ENVIRONMENT_CD PG_PAYMENT_STATUS_RAW_VAL MANUAL_CHECK_REQUIRED_YN MANUAL_CHECK_REASON_CD'),
    'orders': ('ORD_ORDER x', 'x.ORDER_ID=p.ORDER_ID', 'ORDER_ID ORDER_NO ORDER_STATUS_CD PAYMENT_AMT PAYMENT_COMPLETED_AT'),
    'requests': ('PAY_REFUND_REQUEST x', 'x.ORDER_ID=p.ORDER_ID',
                 'REFUND_REQUEST_ID TARGET_PAYMENT_ID REFUND_REQUEST_STATUS_CD PAYMENT_REFUND_AMT PAYMENT_REFUND_COMPLETED_AMT'),
    'refunds': ('PAY_PAYMENT_REFUND x', 'x.PAYMENT_ID=p.PAYMENT_ID',
                'CANCEL_NO REFUND_METHOD_CD PAYMENT_REFUND_PROCESS_STATUS_CD REFUND_AMT PG_CANCEL_TRANSACTION_NO'),
    'stock': ('INV_STOCK_COMMITMENT x JOIN ORD_ORDER_ITEM i ON i.ORDER_ITEM_ID=x.ORDER_ITEM_ID',
              'i.ORDER_ID=p.ORDER_ID', 'STOCK_COMMITMENT_ID ORDER_ITEM_ID STOCK_COMMITMENT_STATUS_CD COMMITTED_QTY SHIPPED_QTY RELEASED_QTY REMAINING_COMMITTED_QTY'),
    'revenue': ('SCM_SETTLEMENT_REVENUE_LEDGER x', 'x.ORDER_ID=p.ORDER_ID',
                'REVENUE_LEDGER_ID REVENUE_EVENT_CD ORDER_ITEM_ID REFUND_REQUEST_ID GROSS_SALES_AMT NET_REVENUE_AMT OCCURRED_AT'),
    'webhooks': ('PAY_PG_WEBHOOK_INBOX x', "x.PAYMENT_NO=p.PAYMENT_NO AND x.PG_CD='TOSS_PAYMENTS'",
                 'PG_WEBHOOK_INBOX_ID PG_TRANSMISSION_ID_VAL DUPLICATE_RECEIPT_CNT WEBHOOK_PROCESSING_STATUS_CD WEBHOOK_PROCESSING_REASON_CD PROCESSED_AT MATCHED_PAYMENT_ID')
}


def query(number):
    if not re.fullmatch(r'[0-9]{8}-[2-9A-HJKMNP-Z]{6}[0-9]{3}', number):
        raise ValueError('결제번호 형식 확인 필요')
    parts = ['SET SESSION MAX_EXECUTION_TIME=10000;',
             'SET TRANSACTION ISOLATION LEVEL REPEATABLE READ;',
             'START TRANSACTION WITH CONSISTENT SNAPSHOT, READ ONLY;']
    for name, (table, condition, fields) in SECTIONS.items():
        pairs = ','.join("'%s',x.%s" % (field, field) for field in fields.split())
        parts.append("SELECT JSON_OBJECT('section','%s','row',JSON_OBJECT(%s)) FROM %s "
                     "JOIN PAY_PAYMENT p ON %s WHERE p.PAYMENT_NO='%s';" %
                     (name, pairs, table, condition, number))
    return '\n'.join(parts + ['ROLLBACK;'])


def mysql(sql):
    # mysql reads host/user/password from MYSQL_* / MYSQL_PWD, never argv.
    env = dict(os.environ, MYSQL_HISTFILE='/dev/null')
    args = ['mysql', '--no-defaults', '--batch', '--raw', '--skip-column-names', '--connect-timeout=10']
    for var, flag in [('MYSQL_HOST', '--host'), ('MYSQL_PORT', '--port'),
                      ('MYSQL_USER', '--user'), ('MYSQL_DATABASE', '--database')]:
        if not env.get(var):
            raise ValueError('MYSQL_HOST/PORT/USER/DATABASE 환경 변수 필요')
        args += [flag, env[var]]
    result = subprocess.run(args, input=sql, text=True, capture_output=True,
                            timeout=30, check=True, env=env)
    return result.stdout


def resolve_order(number):
    if not re.fullmatch(r'[0-9]{8}-[2-9A-HJKMNP-Z]{6}', number):
        raise ValueError('주문번호 형식 확인 필요')
    sql = ("SET SESSION MAX_EXECUTION_TIME=10000; "
           "START TRANSACTION READ ONLY; "
           "SELECT p.PAYMENT_NO FROM PAY_PAYMENT p JOIN ORD_ORDER o ON o.ORDER_ID=p.ORDER_ID "
           "WHERE o.ORDER_NO='%s' AND p.APPROVED_AMT>0; ROLLBACK;" % number)
    rows = mysql(sql).splitlines()
    if len(rows) != 1:
        raise ValueError('주문의 승인 결제 단일 행 필요')
    query(rows[0])
    if rows[0][:-3] != number:
        raise ValueError('주문 결제번호 불일치')
    return rows[0]


def database(number):
    output = mysql(query(number))
    data = {name: [] for name in SECTIONS}
    for line in output.splitlines():
        item = json.loads(line)
        data[item['section']].append(item['row'])
    validate_db(data)
    return data


def validate_db(db):
    if len(db['payment']) != 1 or len(db['processing']) != 1 or len(db['orders']) != 1:
        raise ValueError('결제/처리/주문 단일 행 필요')
    if db['processing'][0]['PG_ENVIRONMENT_CD'] != 'PG_TEST' or db['payment'][0]['PG_CD'] != 'TOSS_PAYMENTS':
        raise ValueError('토스 테스트 결제만 허용')


def money(value):
    return Decimal(str(value))


def compare(pg, db):
    validate_db(db)
    p = db['payment'][0]
    cancels = [c for c in (pg.get('cancels') or []) if c.get('cancelStatus') == 'DONE']
    canceled = sum((money(c['cancelAmount']) for c in cancels), Decimal(0))
    after_card_discount = money((pg.get('discount') or {}).get('amount', pg['totalAmount']))
    easy_discount = money((pg.get('easyPay') or {}).get('discountAmount', 0))
    state = {'DONE': 'APPROVED', 'PARTIAL_CANCELED': 'APPROVED', 'CANCELED': 'APPROVED',
             'READY': 'READY', 'IN_PROGRESS': 'AUTHENTICATED', 'WAITING_FOR_DEPOSIT': 'WAITING_DEPOSIT',
             'ABORTED': 'FAILED', 'EXPIRED': 'EXPIRED'}.get(pg['status'])
    approved = after_card_discount - easy_discount if state == 'APPROVED' else Decimal(0)
    pairs = [('결제번호', pg['orderId'], p['PAYMENT_NO']),
             ('거래번호', pg['paymentKey'], p['PG_TRANSACTION_NO']),
             ('요청금액', money(pg['totalAmount']), money(p['REQUEST_AMT'])),
             ('승인금액', approved, money(p['APPROVED_AMT'])),
             ('취소누계', canceled, money(p['PG_CANCELED_AMT'])),
             ('잔액', money(pg['balanceAmount']), money(p['PG_BALANCE_AMT'])),
             ('결제상태', state, p['PAYMENT_STATUS_CD'])]
    refunds = [r for r in db['refunds'] if r['REFUND_METHOD_CD'] == 'PG_CANCEL'
               and r['PAYMENT_REFUND_PROCESS_STATUS_CD'] == 'COMPLETED']
    pairs.append(('완료취소합계', canceled, sum((money(r['REFUND_AMT']) for r in refunds), Decimal(0))))
    pairs.append(('완료취소거래', sorted(c['transactionKey'] for c in cancels),
                  sorted(r['PG_CANCEL_TRANSACTION_NO'] or '' for r in refunds)))
    checks = [dict(field=n, toss=x, db=y, equal=x == y and x is not None) for n, x, y in pairs]
    return dict(matches=all(c['equal'] for c in checks), checks=checks,
                scope='금액·상태·취소 대조. 주문·재고·환불요청·매출은 아래 행을 운영자가 판독',
                db=db, toss={k: pg.get(k) for k in ('orderId', 'status', 'totalAmount', 'balanceAmount')})


def public_report(report):
    # Keep equality evidence while omitting provider transaction credentials.
    hidden = {'PG_TRANSACTION_NO', 'PG_CANCEL_TRANSACTION_NO'}
    out = dict(report)
    out['db'] = {name: [{k: v for k, v in row.items() if k not in hidden}
                        for row in rows] for name, rows in report['db'].items()}
    out['checks'] = [{k: v for k, v in check.items()
                      if check['field'] not in ('거래번호', '완료취소거래') or k not in ('toss', 'db')}
                     for check in report['checks']]
    return out


def webhook(pg):
    return dict(eventType='PAYMENT_STATUS_CHANGED',
                createdAt=dt.datetime.now(dt.timezone.utc).isoformat(), data=pg)


def receiver(base):
    u = urllib.parse.urlsplit(base)
    if u.scheme != 'https' or not u.hostname or u.username or u.password or u.query or u.fragment or u.path not in ('', '/'):
        raise ValueError('수신 서버의 HTTPS 기본 주소 필요')
    return base.rstrip('/') + '/api/pg/webhooks/TOSS_PAYMENTS'


def processed(rows):
    return any(r['WEBHOOK_PROCESSING_STATUS_CD'] == 'APPLIED' or
               (r['WEBHOOK_PROCESSING_STATUS_CD'] == 'IGNORED' and
                r.get('WEBHOOK_PROCESSING_REASON_CD') == 'ALREADY_APPLIED') for r in rows)


def simulate(number, pg, base, wait):
    url = receiver(base)
    transmission = 'audit-' + uuid.uuid4().hex
    body = json.dumps(webhook(pg), ensure_ascii=False, separators=(',', ':')).encode()
    stamp = dt.datetime.now(dt.timezone.utc).isoformat()
    headers = {'Content-Type': 'application/json', 'tosspayments-webhook-transmission-id': transmission,
               'tosspayments-webhook-transmission-time': stamp, 'tosspayments-webhook-transmission-retried-count': '0'}
    secret = os.environ.get('SHOP_TOSS_WEBHOOK_SECURITY_KEY', '')
    if secret:
        signature = hmac.new(secret.encode(), body + b':' + stamp.encode(), hashlib.sha256).digest()
        headers['tosspayments-webhook-signature'] = 'v1:' + base64.b64encode(signature).decode()
    http(url, headers, body)
    deadline = time.monotonic() + wait
    while True:
        db = database(number)
        rows = [r for r in db['webhooks'] if r['PG_TRANSMISSION_ID_VAL'] == transmission]
        if processed(rows):
            report = compare(toss(number), db)
            report['simulation'] = dict(processed=True, transmission=transmission, receipt=rows,
                                        realDeliveryVerified=False)
            return report
        if time.monotonic() >= deadline:
            raise ValueError('모의 수신 처리 미확인: 배치·중복 수신함·운영 검토 상태 확인 필요')
        time.sleep(min(3, max(0, deadline - time.monotonic())))


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('payment_no')
    parser.add_argument('--order-no', action='store_true', help='인자를 우리 주문번호로 해석')
    parser.add_argument('--send-webhook', action='store_true', help='테스트 서버 수신함과 후속 업무 상태가 바뀔 수 있음')
    parser.add_argument('--wait-seconds', type=int, default=90)
    args = parser.parse_args()
    try:
        if not 0 <= args.wait_seconds <= 300:
            raise ValueError('대기 시간은 0~300초')
        if args.order_no:
            args.payment_no = resolve_order(args.payment_no)
        query(args.payment_no)
        db = database(args.payment_no)
        pg = toss(args.payment_no)
        report = compare(pg, db)
        if args.send_webhook:
            if not report['matches']:
                raise ValueError('대조 불일치: 모의 전송 전에 확인 필요')
            report = simulate(args.payment_no, pg, os.environ.get('SHOP_TOSS_AUDIT_BASE_URL', ''), args.wait_seconds)
        print(json.dumps(public_report(report), ensure_ascii=False, indent=2, default=str))
        return 0 if report['matches'] else 1
    except Exception:
        # Exceptions can contain connection strings, keys or provider response bodies.
        print('확인 실패: 환경 변수·결제번호·연결·대조 및 수신함 상태를 확인하세요. 비밀값과 응답 원문은 출력하지 않습니다.', file=sys.stderr)
        return 2


if __name__ == '__main__':
    sys.exit(main())
