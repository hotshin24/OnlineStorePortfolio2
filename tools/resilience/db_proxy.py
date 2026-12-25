"""앱과 시험 DB 사이의 중계 (구현 IM-1071). 앱은 3368로 붙고 이 프로그램이 시험 DB 3367로 넘긴다. 다른 DB로는 넘기지 않는다.
사용: db_proxy.py [듣는 포트=3368] [DB 포트=3367] [조종 소켓=/tmp/shop-chaos-proxy.sock]
조종: db_proxy.py ctl '{"mode":"cut","for_s":5}'
  pass = 그대로 · cut = 열린 연결을 끊고 새 연결도 거절 · hang = 연결은 둔 채 아무것도 넘기지 않음 · slow = DB의 답을 ms만큼 늦춤
for_s를 주면 그 시간 뒤 스스로 pass로 돌아온다"""
import asyncio, json, os, socket, sys

ALLOWED = {3367}     # shop-chaos. 공유 DB(3306, 3320)와 다른 세션의 DB는 목록에 없어 켜지지 않는다
SOCK = '/tmp/shop-chaos-proxy.sock'


class Proxy:
    def __init__(s, port, target): s.port, s.target, s.mode, s.ms, s.conns, s.open, s.back = port, target, 'pass', 0, set(), None, None; s.stats = dict(accepted=0, refused=0, cut=0)

    async def start(s): s.open = asyncio.Event(); s.open.set(); s.server = await asyncio.start_server(s.accept, '127.0.0.1', s.port); return s

    def set(s, mode, for_s=None, ms=0):
        if mode not in ('pass', 'cut', 'hang', 'slow'): raise ValueError(mode)
        if s.back: s.back.cancel(); s.back = None
        s.mode, s.ms = mode, ms; s.open.clear() if mode == 'hang' else s.open.set()
        if mode == 'cut':
            for w in list(s.conns): w.transport.abort()
        if for_s: s.back = asyncio.get_running_loop().call_later(for_s, s.set, 'pass')

    async def accept(s, r, w):
        if s.mode == 'cut': s.stats['refused'] += 1; w.transport.abort(); return
        s.stats['accepted'] += 1; s.conns.add(w)
        try:
            await s.open.wait(); dr, dw = await asyncio.open_connection('127.0.0.1', s.target)
        except OSError: s.conns.discard(w); w.transport.abort(); return
        s.conns.add(dw)
        try: await asyncio.gather(s.pump(r, dw, False), s.pump(dr, w, True))
        finally:
            if s.mode == 'cut': s.stats['cut'] += 1
            for x in (w, dw): s.conns.discard(x); x.transport.abort()

    async def pump(s, r, w, answer):
        try:
            while b := await r.read(65536):
                await s.open.wait()
                if answer and s.mode == 'slow': await asyncio.sleep(s.ms / 1000)
                w.write(b); await w.drain()
        except (ConnectionError, OSError): pass
        finally: w.close()

    async def control(s, r, w):
        try: o = json.loads(await r.readline()); o and s.set(**o); out = dict(s.stats, mode=s.mode, open=len(s.conns) // 2)
        except (ValueError, TypeError) as e: out = dict(error=str(e))
        w.write(json.dumps(out).encode() + b'\n'); await w.drain(); w.close()


def ctl(o, path=SOCK):
    with socket.socket(socket.AF_UNIX) as c: c.settimeout(5); c.connect(path); c.sendall(json.dumps(o).encode() + b'\n'); return json.loads(c.makefile().readline())


async def main(port, target, path):
    if target not in ALLOWED: sys.exit(f'{target}번 DB에는 장애를 넣지 않는다 (허용: {sorted(ALLOWED)})')
    p = await Proxy(port, target).start()
    if os.path.exists(path): os.unlink(path)
    async with await asyncio.start_unix_server(p.control, path): await p.server.serve_forever()


if __name__ == '__main__':
    a = sys.argv[1:]
    if a[:1] == ['ctl']: print(ctl(json.loads(a[1]) if len(a) > 1 else {}))
    else: asyncio.run(main(int(a[0]) if a else 3368, int(a[1]) if len(a) > 1 else 3367, a[2] if len(a) > 2 else SOCK))
