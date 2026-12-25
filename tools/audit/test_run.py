"""결함을 일부러 심은 사본에서 검사가 그것을 찾는지, 검사가 깨졌을 때 맞음으로 보이지 않는지. 사용: python3 -B tools/audit/test_run.py (약 4분, DB 없음)"""
import hashlib, json, os, re, subprocess, sys, tempfile
ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
sh = lambda *a, cwd=ROOT, ok=True: subprocess.run(a, cwd=cwd, capture_output=True, text=True, check=ok)


def plant(d, path, a, b):
    p = f'{d}/{path}'; s = open(p, encoding='utf-8').read(); assert a in s, (path, a); open(p, 'w', encoding='utf-8').write(s.replace(a, b, 1))


def audit(d):
    o = tempfile.mkdtemp(dir=os.path.dirname(d)); r = sh(sys.executable, '-B', 'tools/audit/run.py', o, cwd=d, ok=False); assert os.path.exists(o + '/runs.jsonl'), r.stderr[-800:]
    x = json.loads(open(o + '/runs.jsonl').read()); raw = open(f"{o}/{x['findingsFile']}", 'rb').read(); x['findings'] = [json.loads(l) for l in raw.decode().split('\n') if l]
    assert x['findingsHash'] == 'sha256:' + hashlib.sha256(raw).hexdigest() and all(n == sum(f['count'] for f in x['findings'] if f['result'] == k) for k, n in x['counts'].items()) and len({f['id'] for f in x['findings']}) == len(x['findings']); return r.returncode, x


def main():
    with tempfile.TemporaryDirectory() as t:
        d = t + '/copy'; sh('git', 'worktree', 'add', '-q', '--detach', d, 'HEAD')
        commit = lambda m: sh('git', '-c', 'core.hooksPath=/dev/null', 'commit', '-qam', m, cwd=d)
        try:
            _, clean = audit(d); before = {x['id'] for x in clean['findings']}
            v = open(d + '/db/migration/V10__pay.sql', encoding='utf-8').read(); plant(d, 'db/migration/V10__pay.sql', '  PAYMENT_NO VARCHAR(18)', '  PAYMENT_NO VARCHAR(17)')      # DB의 칸만 짧아짐
            k = 'backend/src/main/java/com/shop/common/code/PolicyKey.java'; plant(d, k, 'PAYMENT_POLICY", "INQUIRY_MAX"', 'PAYMENT_POLICY", "INQUIRY_MAXX"') if 'PAYMENT_POLICY", "INQUIRY_MAX"' in open(d + '/' + k, encoding='utf-8').read() else sys.exit('PolicyKey의 모양이 바뀜: 심을 곳을 고칠 것')
            src = open(d + '/tools/pdfgen/pay/data.py', encoding='utf-8').read(); m = re.search(r"'(VARCHAR\((\d+)\))'", src); plant(d, 'tools/pdfgen/pay/data.py', m.group(0), f"'VARCHAR2({m.group(2)})'")      # MySQL에 없는 타입
            commit('심은 결함'); code, bad = audit(d); new = [x for x in bad['findings'] if x['id'] not in before and x['result'] == 'MISMATCH']
            got = {c: [x for x in new if x['check'] == c] for c in ('documents', 'policies', 'mysql')}
            assert code == 1 and all(got.values()), {c: len(v) for c, v in got.items()}
            hit = [x for x in got['documents'] if x['target']['column'] == 'PAYMENT_NO' and '타입' in x['item']]; e = [e for x in hit for e in x['evidence'] if e['path'].endswith('V10__pay.sql')]; assert e and 'PAYMENT_NO VARCHAR(17)' in open(f"{d}/{e[0]['path']}", encoding='utf-8').read().split('\n')[e[0]['line'] - 1], hit      # 근거를 열면 그 내용이 있다
            assert any('INQUIRY_MAXX' in x['note'] for x in got['policies'])
            assert before <= {x['id'] for x in bad['findings']}, '전부터 있던 발견의 id가 바뀜'
            open(d + '/tools/pdfgen/util/mysql.py', 'a').write('\ndef check_all(): raise RuntimeError("깨진 검사")\n'); commit('깨진 검사'); code, broken = audit(d); row = next(c for c in broken['checks'] if c['check'] == 'mysql')
            assert code == 2 and row['status'] == 'ERROR' and any(x['result'] == 'ERROR' and x['check'] == 'mysql' for x in broken['findings'])
            plant(d, 'tools/pdfgen/util/mysql.py', 'MAXLEN = 64', 'MAXLEN = 63'); assert '커밋하지 않은 변경' in sh(sys.executable, '-B', 'tools/audit/run.py', t + '/no', cwd=d, ok=False).stderr and not os.path.exists(t + '/no')
        finally: sh('git', 'worktree', 'remove', '--force', d, ok=False)
    print('통과: 심은 결함 3종을 모두 찾고, 근거 줄이 맞고, 깨진 검사를 ERROR로 적고, 커밋하지 않은 변경에서는 멈춤')


if __name__ == '__main__': main()
