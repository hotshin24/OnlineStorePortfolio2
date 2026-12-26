"""Run after building customer with BACKEND_URL=http://127.0.0.1:19467 while it is offline.
NEXT_DIST_DIR=.next-c32-067 python3 frontend/customer/scripts/check-c32-067.py
No browser, database, or real payment is used.
"""
import http.server
import json
import os
from pathlib import Path
import subprocess
import threading
import time
import urllib.request

class Backend(http.server.BaseHTTPRequestHandler):
    def do_GET(self):
        if self.path in ('/api/categories', '/api/menus'):
            body = [{"pathKey": "c32-recovered", "name": "C32 recovered category", "styleCnt": 1, "children": []}]
        elif self.path == '/api/products/delivery-policy':
            body = {"baseDeliveryFeeAmt": 4321, "freeShippingThresholdAmt": 98765, "returnDeliveryFeeAmt": 4321, "withdrawalDays": 13}
        elif self.path.startswith('/api/products?'):
            body = {"items": [], "nextCursor": None, "totalCount": 0}
        else:
            self.send_response(404)
            self.end_headers()
            return
        self.send_response(200)
        self.send_header('Content-Type', 'application/json')
        self.end_headers()
        self.wfile.write(json.dumps(body).encode())
    def log_message(self, *_):
        pass

app = Path(__file__).resolve().parents[1]
server = http.server.ThreadingHTTPServer(('127.0.0.1', 19467), Backend)
threading.Thread(target=server.serve_forever, daemon=True).start()
env = dict(os.environ, BACKEND_URL='http://127.0.0.1:19467')
env.setdefault('NEXT_DIST_DIR', '.next-c32-067')
with open('/tmp/c32-067-runtime.log', 'w') as log:
    proc = subprocess.Popen(['node', 'node_modules/next/dist/bin/next', 'start', '--port', '19468', '--hostname', '127.0.0.1'], cwd=app, env=env, stdout=log, stderr=log)
    try:
        for _ in range(100):
            try:
                # Readiness only: do not visit the route under test before its first request.
                urllib.request.urlopen('http://127.0.0.1:19468/robots.txt', timeout=2).read()
                break
            except Exception:
                time.sleep(.2)
        for route in ('/checkout', '/shipping-returns'):
            html = urllib.request.urlopen('http://127.0.0.1:19468' + route, timeout=30).read().decode()
            assert html.count('C32 recovered category') >= 2, route + ': header/footer missing'
            if route == '/shipping-returns':
                assert '4,321' in html and '13 days' in html, 'delivery policy missing'
            print('PASS first request:', route, 'header/footer and live policy')
    finally:
        proc.terminate()
        proc.wait(timeout=10)
        server.shutdown()
