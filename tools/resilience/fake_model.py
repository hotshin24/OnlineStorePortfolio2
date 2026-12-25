"""5번의 가짜 모델 서버를 복사해 끝맺는 답만 앱이 받는 모양으로 바꾼 것 (원본: perf_session5/ai_2026-12-24/fake_llm.py). 원본 설명은 아래."""
"""가짜 모델 서버 (비용 0). POST /v1/messages 의 요청·응답 모양만 흉내 낸다. 외부로 나가지 않고 127.0.0.1에만 연다.
사용: fake_llm.py [포트=8497]. 설정 POST /_config, 집계 GET /_stats, 초기화 POST /_reset
설정: ttft_ms(첫 글자까지 중앙값), sigma(로그정규 퍼짐), tok_per_s, calls(도구를 부르는 횟수 + 마지막 답), tools(한 번에 부를 도구 수), out(출력 토큰), cache_read·cache_5m·cache_1h(입력 가운데 비율 0~1), seed, drip_s(답 본문을 이 시간에 걸쳐 조금씩 보냄),
      fault: {"429":p, "529":p, "500":p, "hang":p, "cut":p, "drop":p, "spend":p} (p=확률). 같은 seed면 같은 순서로 같은 결과"""
import sys, json, time, uuid, math, random, threading
from http.server import ThreadingHTTPServer, BaseHTTPRequestHandler
ANSWER = json.dumps(dict(text='가짜 모델의 답입니다.', tables=[], links=[], checkPoints=[], drafts=[], products=[], sources=[]), ensure_ascii=False)   # AiAnswerReader가 받는 모양
BASE = dict(ttft_ms=800, sigma=.35, tok_per_s=80, calls=3, tools=1, out=300, cache_read=0, cache_5m=0, cache_1h=0, seed=1, hang_s=120, drip_s=0, fault={}); CFG = dict(BASE); LK = threading.Lock(); ST = {}
def reset(): ST.update(requests=0, now=0, peak=0, faults={}, out_tokens=0, in_tokens=0, cache_control=0)
reset()
class H(BaseHTTPRequestHandler):
    protocol_version = 'HTTP/1.1'
    def log_message(s, *a): pass
    def js(s, code, o, hdr=None):
        b = json.dumps(o).encode(); s.send_response(code); s.send_header('Content-Type', 'application/json'); s.send_header('Content-Length', str(len(b))); [s.send_header(k, v) for k, v in (hdr or {}).items()]; s.end_headers(); s.wfile.write(b)
    def do_GET(s): s.js(200, dict(ST, config=CFG)) if s.path == '/_stats' else s.js(404, {})
    def do_POST(s):
        raw = s.rfile.read(int(s.headers.get('Content-Length') or 0)) or b'{}'; body = json.loads(raw)
        if s.path == '/_config': CFG.clear(); CFG.update(BASE); CFG.update(body); return s.js(200, CFG)
        if s.path == '/_reset': reset(); return s.js(200, {})
        if s.path != '/v1/messages': return s.js(404, dict(type='error', error=dict(type='not_found_error', message=s.path)))
        with LK: ST['cache_control'] += b'"cache_control"' in raw; ST['requests'] += 1; n = ST['requests']; ST['now'] += 1; ST['peak'] = max(ST['peak'], ST['now'])
        try: s.answer(body, n, dict(CFG))
        except (BrokenPipeError, ConnectionResetError): s.fault('client_closed')
        finally:
            with LK: ST['now'] -= 1
    def fault(s, k):
        with LK: ST['faults'][k] = ST['faults'].get(k, 0) + 1
    def answer(s, b, n, c):
        r = random.Random(f"{c['seed']}:{n}"); x = r.random(); acc = 0; rid = {'request-id': f'req_fake_{uuid.uuid4().hex}'}
        for k, p in c['fault'].items():
            acc += p
            if x < acc:
                s.fault(k); err = lambda t, m, **d: dict(type='error', error=dict(type=t, message=m, **d), request_id=rid['request-id'])
                if k == '429': return s.js(429, err('rate_limit_error', 'fake rate limit'), dict(rid, **{'retry-after': '1'}))
                if k == 'spend': return s.js(429, err('rate_limit_error', 'fake spend cap', details=dict(error_code='enforced_spend_limit_reached')), rid)   # retry-after 없음: 다시 시도하면 안 된다
                if k == '529': return s.js(529, err('overloaded_error', 'fake overloaded'), rid)
                if k == '500': return s.js(500, err('api_error', 'fake error'), rid)
                if k == 'cut': s.close_connection = True; return      # 요청을 받고 답 없이 끊음
                if k == 'hang': time.sleep(c['hang_s']); s.close_connection = True; return
        ntool = sum(1 for m in b.get('messages', []) if m['role'] == 'user' and isinstance(m['content'], list) and any(y.get('type') == 'tool_result' for y in m['content']))
        last = ntool >= c['calls'] - 1 or not b.get('tools'); inp = len(json.dumps(b, ensure_ascii=False)) // 3; cr, c5, c1 = (int(inp * c[k]) for k in ('cache_read', 'cache_5m', 'cache_1h'))
        usage = dict(input_tokens=inp - cr - c5 - c1, cache_read_input_tokens=cr, cache_creation_input_tokens=c5 + c1, cache_creation=dict(ephemeral_5m_input_tokens=c5, ephemeral_1h_input_tokens=c1), output_tokens=c['out'])
        with LK: ST['out_tokens'] += c['out']; ST['in_tokens'] += inp
        blocks = [dict(type='text', text=ANSWER)] if last else [dict(type='tool_use', id=f'toolu_{n}_{i}', name=b['tools'][i % len(b['tools'])]['name'], input={}) for i in range(c['tools'])]
        stop = 'end_turn' if last else 'tool_use'; time.sleep(c['ttft_ms'] * math.exp(r.gauss(0, c['sigma'])) / 1000); gen = c['out'] / c['tok_per_s']
        msg = dict(id=f'msg_fake_{uuid.uuid4().hex}', type='message', role='assistant', model=b.get('model'), content=blocks, stop_reason=stop, stop_sequence=None, usage=usage)
        if not b.get('stream') and c['drip_s']:
            d = json.dumps(msg).encode(); s.send_response(200); s.send_header('Content-Type', 'application/json'); s.send_header('Content-Length', str(len(d))); s.end_headers()
            for z in range(20): s.wfile.write(d[len(d) * z // 20:len(d) * (z + 1) // 20]); s.wfile.flush(); time.sleep(c['drip_s'] / 20)
            return
        if not b.get('stream'): time.sleep(gen); return s.js(200, msg, rid)
        s.send_response(200); s.send_header('Content-Type', 'text/event-stream'); s.send_header('Connection', 'close'); s.send_header('request-id', rid['request-id']); s.end_headers(); s.close_connection = True
        def ev(t, **d): s.wfile.write(f'event: {t}\ndata: {json.dumps(dict(type=t, **d), ensure_ascii=False)}\n\n'.encode()); s.wfile.flush()
        ev('message_start', message=dict(msg, content=[], stop_reason=None, usage=dict(usage, output_tokens=1)))
        for i, k in enumerate(blocks):
            ev('content_block_start', index=i, content_block=dict(type='text', text='') if last else dict(k, input={}))
            for z in range(4):
                time.sleep(gen / len(blocks) / 4); ev('content_block_delta', index=i, delta=dict(type='text_delta', text='답 ') if last else dict(type='input_json_delta', partial_json='{}' if z == 3 else ''))
                if x > 1 - c['fault'].get('drop', 0) and z == 1: s.fault('drop'); return      # 중간에 끊김: message_stop 없음
            ev('content_block_stop', index=i)
        ev('message_delta', delta=dict(stop_reason=stop, stop_sequence=None), usage=dict(output_tokens=c['out'])); ev('message_stop')
def serve(port): ThreadingHTTPServer.request_queue_size = 256; h = ThreadingHTTPServer(('127.0.0.1', port), H); h.daemon_threads = True; return h
if __name__ == '__main__': serve(int(sys.argv[1]) if len(sys.argv) > 1 else 8497).serve_forever()
