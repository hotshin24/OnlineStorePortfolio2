#!/usr/bin/env python3
"""개발 대화 원본을 외장에 증분 백업한다. 저장소에 올리지 않는다(비밀번호·개인정보가 있을 수 있음).
- 대화 파일은 뒤에 덧붙는 방식이라, 앞부분이 같으면 새로 늘어난 만큼만 덧붙인다. 앞이 달라졌거나 짧아졌으면 옛 것을 '옛판'에 두고 새로 복사한다.
- 원본이 지워져도 백업은 지우지 않는다. 원본은 읽기만 한다."""
import os, sys, time, shutil, hashlib, fcntl
H = os.path.expanduser('~'); D = '/Volumes/Extreme SSD/fastcampus/기록보존'; M = D + '/증분/지금'; O = D + '/증분/옛판'
if not os.path.isdir(D): sys.exit('외장 SSD가 연결되지 않음')
if '--hook' in sys.argv:   # 세션의 자동 실행: 30분 안에 했으면 넘기고, 아니면 뒤에서 돌린다 (세션을 기다리게 하지 않음)
    r = D + '/증분/기록.txt'
    if os.path.exists(r) and time.time() - os.path.getmtime(r) < 1800: sys.exit(0)
    import subprocess
    subprocess.Popen(['nice', '-n', '10', sys.executable, os.path.abspath(__file__)], stdin=subprocess.DEVNULL, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, start_new_session=True); sys.exit(0)
lock = open(os.path.join('/tmp', 'devlog_backup_%d.lock' % os.getuid()), 'w')
try: fcntl.flock(lock, fcntl.LOCK_EX | fcntl.LOCK_NB)
except OSError: sys.exit('이미 도는 중')
P = H + '/.claude/projects'
src = [P + '/' + d for d in os.listdir(P) if d.startswith('-Volumes-Extreme-SSD-fastcampus') and 'Java' not in d]
src += [H + '/' + a + '/file-history' for a in ['.claude'] + ['.claude-account%d' % i for i in range(2, 8)]]
src.append('/Volumes/Extreme SSD/fastcampus/OnlineStorePortfolio2/대화기록')
n = dict(new=0, add=0, same=0, changed=0, err=0); wrote = 0; stamp = time.strftime('%Y%m%d_%H%M')
def tail(f, end, k=65536):
    f.seek(max(0, end - k)); return f.read(min(k, end))
def copy(s, d):
    global wrote
    os.makedirs(os.path.dirname(d), exist_ok=True); t = d + '.part'; shutil.copyfile(s, t); os.replace(t, d); wrote += os.path.getsize(d)
for root in src:
    for b, ds, fs in os.walk(root):
        for f in fs:
            if f.startswith('._') or f == '.DS_Store': continue
            s = os.path.join(b, f); d = M + '/' + (s[len(H) + 1:] if s.startswith(H) else '대화기록/' + os.path.relpath(s, root))
            try:
                z = os.path.getsize(s)
                if not os.path.exists(d): copy(s, d); n['new'] += 1; continue
                y = os.path.getsize(d)
                with open(s, 'rb') as a, open(d, 'rb') as c: ok = y <= z and tail(a, y) == tail(c, y)
                if ok and y == z: n['same'] += 1; continue
                if ok:
                    with open(s, 'rb') as a, open(d, 'ab') as c:
                        a.seek(y); left = z - y
                        while left > 0:
                            x = a.read(min(1 << 20, left))
                            if not x: break
                            c.write(x); left -= len(x); wrote += len(x)
                    n['add'] += 1; continue
                e = O + '/' + stamp + d[len(M):]; os.makedirs(os.path.dirname(e), exist_ok=True); shutil.move(d, e); copy(s, d); n['changed'] += 1
            except OSError as x: n['err'] += 1; print('읽지 못함', s[-80:], x)
r = '%s 새 파일 %d, 덧붙임 %d, 그대로 %d, 앞이 바뀜 %d, 오류 %d, 쓴 양 %.1fMB' % (time.strftime('%F %T'), n['new'], n['add'], n['same'], n['changed'], n['err'], wrote / 1e6)
print(r); open(D + '/증분/기록.txt', 'a').write(r + '\n')
if '--check' in sys.argv:   # 바뀌지 않는 옛 대화를 처음부터 끝까지 견준다
    bad = c = 0
    for b, ds, fs in os.walk(P + '/-Volumes-Extreme-SSD-fastcampus-OnlineStorePortfolio2'):
        for f in fs:
            s = os.path.join(b, f)
            if f.startswith('._') or time.time() - os.path.getmtime(s) < 86400: continue
            h = []
            for q in (s, M + '/' + s[len(H) + 1:]):
                g = hashlib.sha256()
                with open(q, 'rb') as x:
                    for k in iter(lambda: x.read(1 << 20), b''): g.update(k)
                h.append(g.digest())
            c += 1; bad += h[0] != h[1]
    print('하루 넘게 안 바뀐 파일 %d개를 끝까지 대조, 다른 것 %d' % (c, bad))
