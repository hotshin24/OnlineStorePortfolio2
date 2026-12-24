"""스레드 방식 비교 실행 (구현 IM-1073). DB 없음, 가짜 모델. CPU를 많이 쓰므로 본 측정은 1번이 배정한 때에만: thread_compare.py <작업 폴더> --assigned
--assigned 없이는 확인용으로 아주 조금만 돌리고 결과를 남기지 않는다. 조건마다 JVM을 새로 띄우고 두 방식을 번갈아 잰다"""
import json, os, re, statistics, subprocess, sys, threading, time
import fake_model
from shop import beside, tool
HERE = os.path.dirname(os.path.abspath(__file__)); w = sys.argv[1]; real = '--assigned' in sys.argv
cp, java = open(w + '/cp.txt').read(), open(w + '/cp.txt.java').read(); h = fake_model.serve(0); port = h.server_address[1]; threading.Thread(target=h.serve_forever, daemon=True).start()
swap = float(re.search(r'used = ([0-9.]+)M', subprocess.run(['sysctl', '-n', 'vm.swapusage'], capture_output=True, text=True).stdout)[1])
if real and swap > 8192: sys.exit(f'스왑이 {swap:.0f}MB로 8GB를 넘음. 재지 않음 (1번과 정함, 12-24)')
near = beside(); rounds, cases = (3, [(n, ms) for n in (6, 30, 100) for ms in (500, 5000)]) if real else (1, [(6, 200)]); out = []
for n, ms in cases:
    runs = n * max(3, 6000 // ms); tool(port, '/_config', dict(ttft_ms=ms, sigma=0, out=10, tok_per_s=1000, calls=1))
    for i in range(rounds):
        for mode in ('platform', 'virtual')[::1 if i % 2 == 0 else -1]:
            tool(port, '/_reset', {}); r = subprocess.run([java, '-Xmx1g', '-cp', cp, 'com.shop.resilience.ThreadCompare', mode, str(n), str(runs), f'http://127.0.0.1:{port}'], capture_output=True, text=True, timeout=300)
            x = json.loads(r.stdout.strip().split('\n')[-1]) | dict(modelMs=ms, round=i, sentToModel=tool(port, '/_stats')['requests'], load1=round(os.getloadavg()[0], 1)); out.append(x); print(x, flush=True)
            assert x['succeeded'] == runs and x['sentToModel'] == runs + min(n, 6), '모델이 센 수와 다름'
if real:
    json.dump(dict(at=time.strftime('%Y-%m-%d %H:%M'), commit=subprocess.run(['git', '-C', HERE, 'rev-parse', '--short=8', 'HEAD'], capture_output=True, text=True).stdout.strip(), runs=rounds, beside=near, rows=out), open(f'{w}/THREADS_{time.strftime("%m%d_%H%M%S")}.json', 'w')); print('저장함')
