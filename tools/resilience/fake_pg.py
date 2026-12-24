"""서버 밖의 가짜 결제사 (구현 IM-1070). 우리 서버를 강제로 꺼도 승인 사실이 남는다: 답하기 전에 SQLite 파일에 먼저 적는다.
127.0.0.1에만 열고 실제 결제사로는 아무것도 보내지 않는다. 사용: fake_pg.py <장부 파일> [포트=8498]
POST /confirm {pgCd, paymentKey, orderId, amount} · /cancel {paymentKey, cancelNo, amount} · /inquire {paymentKey|orderId} · /inquire-cancel {cancelNo}
장애: POST /_fault {"op": "confirm", "mode": "...", "times": n, "ms": 0}. 정한 횟수만큼만 넣고 스스로 풀린다
  silent_after = 승인을 장부에 적고 답하지 않음 (돈은 나갔는데 우리는 모름) · silent_before = 적지 않고 답하지 않음 · decline = 거절 · delay = ms만큼 늦게 답함"""
import json, sqlite3, sys, threading, time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

HOLD_S = 90      # 답하지 않을 때 연결을 쥐고 있는 시간 (앱의 제한 시간보다 길다)


class Ledger:
    def __init__(s, path):
        s.db = sqlite3.connect(path, check_same_thread=False, isolation_level=None); s.lk = threading.Lock()
        s.db.execute('PRAGMA journal_mode=WAL'); s.db.execute('PRAGMA synchronous=FULL')
        s.db.executescript("""CREATE TABLE IF NOT EXISTS approval(payment_key TEXT PRIMARY KEY, order_id TEXT, amount INT, at TEXT);
          CREATE TABLE IF NOT EXISTS cancel(cancel_no TEXT PRIMARY KEY, payment_key TEXT, amount INT, at TEXT);
          CREATE TABLE IF NOT EXISTS call(id INTEGER PRIMARY KEY, op TEXT, ref TEXT, fault TEXT, at TEXT)""")

    def one(s, q, *a): return s.db.execute(q, a).fetchone()

    def call(s, op, ref, fault):
        with s.lk: s.db.execute('INSERT INTO call(op, ref, fault, at) VALUES(?,?,?,?)', (op, ref, fault, now()))

    def approve(s, key, order, amount):
        with s.lk:
            s.db.execute('INSERT OR IGNORE INTO approval VALUES(?,?,?,?)', (key, order, amount, now()))
            return s.one('SELECT payment_key, order_id, amount, at FROM approval WHERE payment_key=?', key)

    def cancel(s, key, no, amount):
        """같은 취소번호는 한 번만 취소한다. 남은 금액보다 크면 None"""
        with s.lk:
            r = s.one('SELECT cancel_no, amount, at FROM cancel WHERE cancel_no=?', no)
            if r: return r
            a = s.one('SELECT amount FROM approval WHERE payment_key=?', key)
            if not a or s.canceled(key) + amount > a[0]: return None
            s.db.execute('INSERT INTO cancel VALUES(?,?,?,?)', (no, key, amount, now()))
            return s.one('SELECT cancel_no, amount, at FROM cancel WHERE cancel_no=?', no)

    def canceled(s, key): return s.one('SELECT COALESCE(SUM(amount),0) FROM cancel WHERE payment_key=?', key)[0]


def now(): return time.strftime('%Y-%m-%dT%H:%M:%S+09:00', time.gmtime(time.time() + 9 * 3600))


class H(BaseHTTPRequestHandler):
    protocol_version = 'HTTP/1.1'

    def log_message(s, *a): pass

    def js(s, code, o):
        b = json.dumps(o, ensure_ascii=False).encode(); s.send_response(code); s.send_header('Content-Type', 'application/json'); s.send_header('Content-Length', str(len(b))); s.end_headers(); s.wfile.write(b)

    def do_GET(s):
        L = s.server.ledger
        if s.path != '/_stats': return s.js(404, {})
        with L.lk: s.js(200, dict(approvals=L.one('SELECT COUNT(*) FROM approval')[0], cancels=L.one('SELECT COUNT(*) FROM cancel')[0], calls=dict(L.db.execute('SELECT op, COUNT(*) FROM call GROUP BY op')), fault=s.server.fault))

    def do_POST(s):
        b = json.loads(s.rfile.read(int(s.headers.get('Content-Length') or 0)) or b'{}'); L, op = s.server.ledger, s.path[1:]
        if op == '_fault':
            if b and b.get('mode') not in ('silent_after', 'silent_before', 'decline', 'delay'): return s.js(400, dict(code='UNKNOWN_FAULT'))
            s.server.fault = dict(op='confirm', times=1, ms=0) | b if b else {}; return s.js(200, s.server.fault)
        if op not in ('confirm', 'cancel', 'inquire', 'inquire-cancel'): return s.js(404, dict(code='NOT_FOUND'))
        with L.lk:
            f = s.server.fault; mode = f['mode'] if f and f['op'] == op and f['times'] > 0 else None
            if mode: f['times'] -= 1
        L.call(op, b.get('cancelNo') or b.get('paymentKey') or b.get('orderId'), mode)
        if mode == 'delay': time.sleep(f['ms'] / 1000)
        if mode == 'silent_before': return s.silence()
        if mode == 'decline': return s.js(400, dict(code='REJECT_CARD_PAYMENT', message='거절'))
        code, out = s.handle_op(L, op, b)
        s.silence() if mode == 'silent_after' else s.js(code, out)

    def silence(s): time.sleep(HOLD_S); s.close_connection = True

    def handle_op(s, L, op, b):
        if op == 'confirm': return 200, pay(L.approve(b['paymentKey'], b['orderId'], b['amount']), 0)
        if op == 'cancel':
            r = L.cancel(b['paymentKey'], b['cancelNo'], b['amount']); return (200, dict(cancelNo=r[0], amount=r[1], at=r[2])) if r else (400, dict(code='NOT_CANCELABLE_AMOUNT', message='취소할 수 없는 금액'))
        with L.lk:
            if op == 'inquire-cancel':
                r = L.one('SELECT cancel_no, amount, at FROM cancel WHERE cancel_no=?', b['cancelNo']); return (200, dict(cancelNo=r[0], amount=r[1], at=r[2])) if r else (404, dict(code='NOT_FOUND_CANCEL'))
            k = b.get('paymentKey'); r = L.one('SELECT payment_key, order_id, amount, at FROM approval WHERE ' + ('payment_key=?' if k else 'order_id=?'), k or b.get('orderId'))
            return (200, pay(r, L.canceled(r[0]))) if r else (404, dict(code='NOT_FOUND_PAYMENT'))


def pay(r, canceled): return dict(paymentKey=r[0], orderId=r[1], amount=r[2], balance=r[2] - canceled, at=r[3])


def serve(path, port):
    ThreadingHTTPServer.request_queue_size = 256; h = ThreadingHTTPServer(('127.0.0.1', port), H); h.daemon_threads = True; h.ledger = Ledger(path); h.fault = {}; return h


if __name__ == '__main__': serve(sys.argv[1], int(sys.argv[2]) if len(sys.argv) > 2 else 8498).serve_forever()
