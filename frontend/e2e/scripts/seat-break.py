"""실제 AI 자리를 켜는 도중에 끊어 본다 (13번, 가짜 업체). 문이 곧 닫히고 가짜 모델로 돌아와야 한다.  python3 seat-break.py [ctrlc|close|kill9|stuck ...]"""
import os, pty, signal, subprocess, sys, time
D = os.path.dirname(os.path.abspath(__file__)); L = os.path.join(D, "../.logs"); SEAT = os.path.join(D, "real-seat.sh"); bad = 0
def ports(*ps): return [p for p in ps if subprocess.run(["lsof", "-nP", "-t", f"-iTCP:{p}", "-sTCP:LISTEN"], capture_output=True).stdout]
def wait(what, sec, f):
    t = time.time()
    while time.time() - t < sec:
        if f(): return time.time() - t
        time.sleep(.2)
    raise SystemExit(f"FAIL {what}: {sec}초 안에 되지 않음")
def row(ok, text):
    global bad; bad += not ok; print("통과" if ok else "틀림", text, flush=True)
def fresh(name, since): p = os.path.join(L, name); return os.path.exists(p) and os.path.getmtime(p) >= since
def on():
    pid, fd = pty.fork()
    if pid == 0:   # 뒤에서 돌리면 신호를 무시하게 물려받아 터미널에서 하는 것과 달라진다
        for s in (signal.SIGHUP, signal.SIGINT, signal.SIGTERM): signal.signal(s, signal.SIG_DFL)
        os.execvp("bash", ["bash", SEAT, "on", "--rehearsal"])
    os.set_blocking(fd, False); return pid, fd
def drain(fd):
    try:
        while os.read(fd, 65536): pass
    except OSError: pass
WHEN = {"ctrlc": ("문만 열렸을 때 Ctrl-C", lambda s: ports(8398)), "close": ("서버를 바꾸는 중에 창 닫기", lambda s: fresh("seat-server.log", s) and ports(8398) and not ports(8199)), "kill9": ("1:1을 확인하는 중에 강제로 꺼짐", lambda s: fresh("seat-hidden.log", s))}
SHUT = {"close"}   # 창 닫기로 끊는 것. 나머지는 Ctrl-C
for i, d in enumerate((0, .3, .6, 1, 1.5, 2, 2.5, 3, 3.5, 4)):
    if i % 2: SHUT.add(f"swap{i}")
    WHEN[f"swap{i}"] = (f"새 서버가 자리를 열기 전, {d}초 뒤에 {'창 닫기' if i % 2 else 'Ctrl-C'}", lambda s, d=d: fresh("seat-server.log", s) and ports(8398) and not ports(8199) and (time.sleep(d) or True))
for k in sys.argv[1:] or [*WHEN, "stuck"]:
    if k == "stuck":   # 문이 끄라는 신호를 듣지 않으면 "더는 돈이 나가지 않습니다"라고 말하지 않는다
        p = subprocess.Popen([sys.executable, "-c", "import signal,time;signal.signal(signal.SIGTERM,signal.SIG_IGN);time.sleep(600)"]); time.sleep(1)
        open(os.path.join(L, "seat.gate.pid"), "w").write(str(p.pid)); open(os.path.join(L, "seat.pids"), "a").close()
        r = subprocess.run(["bash", SEAT, "off"], capture_output=True, text=True); o = r.stdout + r.stderr
        row(r.returncode != 0 and "더는 돈이" not in o and "닫히지 않았습니다" in o and bool(ports(8199)), f"문이 꺼지지 않을 때의 끄기: 끝값 {r.returncode}, {o.strip()[-90:]}"); p.kill(); p.wait(); os.remove(os.path.join(L, "seat.gate.pid")); os.remove(os.path.join(L, "seat.pids")); continue
    name, ready = WHEN[k]; since = time.time(); pid, fd = on()
    def step():
        drain(fd); done, st = os.waitpid(pid, os.WNOHANG)
        if done: raise SystemExit(f"FAIL {name}: 끊기 전에 끝남 {st}")
        return ready(since)
    wait(name, 240, step); t = time.time()
    if k != "kill9" and k not in SHUT: os.write(fd, b"\x03")
    elif k in SHUT: os.close(fd)
    else: os.kill(pid, signal.SIGKILL)
    shut = wait(name + ": 문 닫힘", 60, lambda: (drain(fd) if k not in SHUT else None) or not ports(8398) and (time.sleep(.5) or not ports(8398))); again = wait(name + ": 되돌림", 300, lambda: (drain(fd) if k not in SHUT else None) or not os.path.exists(os.path.join(L, "seat.starting")) and ports(8199))
    # 읽지 않은 글이 남으면 터미널의 프로그램이 끝나지 못한다
    def gone():
        if k not in SHUT: drain(fd)
        try: return os.waitpid(pid, os.WNOHANG)[0]
        except ChildProcessError: return True
    wait(name + ": 끝남", 30, gone)
    if k not in SHUT: os.close(fd)
    left = ports(8397, 8398, 5197); marks = [f for f in ("seat.pids", "seat.gate.pid", "seat.starting") if os.path.exists(os.path.join(L, f))]; bar = os.path.exists(os.path.join(D, "../../admin/dist-show/index.html.fake"))
    # 되돌린 서버가 보통의 끄기 신호를 듣는가: 무시하게 물려받으면 그 뒤로 켜지도 끄지도 못한다
    srv = subprocess.run(["lsof", "-nP", "-t", "-iTCP:8199", "-sTCP:LISTEN"], capture_output=True, text=True).stdout.split(); env = subprocess.run(["ps", "eww", "-o", "command=", "-p", srv[0]], capture_output=True, text=True).stdout if srv else ""
    mode = [w.split("=")[1] for w in env.split() if w.startswith("SHOP_AI_MODEL_MODE=")]; java = subprocess.run("ps -axo command= | grep -c '[s]eat.jar --server.port=8199'", shell=True, capture_output=True, text=True).stdout.strip()
    row(mode == ["FAKE"] and java == "1", f"{name}: 남은 서버는 테스트 모델 하나 (방식 {mode}, 떠 있는 서버 {java}개)")
    r = subprocess.run(["bash", SEAT, "fake"], capture_output=True, text=True); row(r.returncode == 0 and bool(ports(8199)), f"{name}: 그 뒤에도 서버를 끄고 다시 띄울 수 있음 (끝값 {r.returncode}) {r.stderr.strip()[-120:]}")
    if k != "kill9": row(fresh("seat-undo.log", t), f"{name}: 되돌리는 길을 지남")
    row(shut < 15 and not left and not marks and not bar, f"{name}: 문이 닫히기까지 {shut:.1f}초, 테스트 모델로 돌아오기까지 {again:.0f}초, 남은 포트 {left}, 남은 표식 {marks}")
sys.exit(bool(bad))
