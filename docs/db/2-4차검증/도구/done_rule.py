# DC-268(회수 완료 규칙)의 후보 규칙을 모든 순서로 돌려 견준다. 모형이다: MySQL, 동시 실행, 서버 코드는 보지 않는다.
# 사용: python3 docs/db/2-4차검증/도구/done_rule.py [최대 요청 수량] [최대 박스 수]
# 상태 = (취소, 고객 집에 남은 수, 박스들, 끝). 박스 = (접수 수량, 'B' 접수 | 'F' 회수 실패 | 센 수량)
#   R = 요청 - 취소, B = 실패하지 않은 박스의 접수 합, T = 센 수량 합, 도착 = min(T, R), 미도착 = R - 도착
#   모자람 S = 박스마다 max(접수 - 센, 0)의 합, 넘침 E = 박스마다 max(센 - 접수, 0)의 합
# 셈하는 것
#   막힘      : 어떤 끝에도 갈 수 없는 상태
#   덜 인정   : 다 왔고 취소한 적이 없는데 완료로 갈 수 없음 (D23-1)
#   근거 없음 : 미도착으로 끝냈는데, 다른 박스의 넘침으로 메운 뒤 남는 모자람(S - min(S, E))이 그보다 적음. 확정설계 7장 4번 식이 깨짐
#   도착 취소 : 취소가 이미 도착한 수량을 줄임
import sys
def n(req, s):
    can, home, bx, _ = s; R = req - can
    B = sum(b for b, r in bx if r != 'F'); c = [(b, r) for b, r in bx if isinstance(r, int)]; T = sum(r for b, r in c)
    S = sum(max(b - r, 0) for b, r in c); E = sum(max(r - b, 0) for b, r in c); arr = min(T, R)
    return R, B, T, S, E, arr, R - arr
RULE = {'지금 (취소 + 접수 = 요청)': (lambda R, B, S, E, na: B == R, False),
        '8번의 A (미도착 <= 접수, 미도착 <= 모자람의 합)': (lambda R, B, S, E, na: na <= B and na <= S, True),
        '23번의 A2 (미도착 = 0 이거나 취소 + 접수 = 요청)': (lambda R, B, S, E, na: na == 0 or B == R, True)}
def moves(req, s, ok, capped, MB):
    can, home, bx, end = s
    if end: return
    R, B, T, S, E, arr, na = n(req, s); left = R - B if not capped else min(R - B, R - arr)
    if len(bx) < MB:
        for q in range(1, left + 1): yield f'접수 {q}', (can, home, bx + ((q, 'B'),), '')
    for i, (b, r) in enumerate(bx):
        if r != 'B': continue
        put = lambda x: bx[:i] + ((b, x),) + bx[i + 1:]
        yield f'박스{i + 1} 회수 실패', (can, home, put('F'), '')
        for c in range(home + 1): yield f'박스{i + 1} 도착, 센 수 {c}', (can, home - c, put(c), '')
    for q in range(1, left + 1):
        if can + q == req and B: continue
        yield f'취소 {q}', (can + q, home, bx, 'X' if can + q == req else '')
    if bx and all(r != 'B' for b, r in bx) and B and R and ok(R, B, S, E, na): yield '완료', (can, home, bx, 'C')
def run(req, ok, capped, MB):
    s0 = (0, req, (), ''); prev = {s0: None}; todo = [s0]; back = {}; cut = 0
    for s in todo:
        for name, t in moves(req, s, ok, capped, MB):
            back.setdefault(t, []).append(s)
            if name.startswith('취소') and n(req, t)[5] < n(req, s)[5]: cut += 1
            if t not in prev: prev[t] = (s, name); todo.append(t)
    def reach(goal):
        g = set(goal); st = list(g)
        while st:
            for p in back.get(st.pop(), []):
                if p not in g: g.add(p); st.append(p)
        return g
    path = lambda s: [] if prev[s] is None else path(prev[s][0]) + [prev[s][1]]
    live = lambda s: not s[3] and (len(s[2]) < MB or any(r == 'B' for b, r in s[2]))   # 박스 수 상한 때문에 막힌 것은 빼고 센다
    ends = reach(s for s in prev if s[3]); full = reach(s for s in prev if s[3] == 'C' and n(req, s)[5] == req)
    dead = [s for s in prev if s not in ends and live(s)]
    short = [s for s in prev if not s[3] and s[0] == 0 and s[1] == 0 and n(req, s)[5] == req and s not in full]
    bad = [s for s in prev if s[3] == 'C' and (lambda v: v[6] > v[3] - min(v[3], v[4]))(n(req, s))]
    return len(prev), dead, short, bad, cut, path
if __name__ == '__main__':
    Q = int(sys.argv[1]) if len(sys.argv) > 1 else 4; MB = int(sys.argv[2]) if len(sys.argv) > 2 else 4
    for name, (ok, capped) in RULE.items():
        print('==', name)
        for req in range(1, Q + 1):
            c, dead, short, bad, cut, path = run(req, ok, capped, MB)
            print(f'요청 {req}: 상태 {c:,}, 막힘 {len(dead)}, 덜 인정 {len(short)}, 근거 없음 {len(bad)}, 도착 취소 {cut}')
            for t, l in (('막힘', dead), ('덜 인정', short), ('근거 없음', bad)):
                if l and req <= 3:
                    x = min(l, key=lambda s: len(path(s))); v = n(req, x); print(f'   예({t}): {" → ".join(path(x))}   접수 {v[1]}, 센 {v[2]}, 모자람 {v[3]}, 넘침 {v[4]}, 도착 {v[5]}, 미도착 {v[6]}, 집에 남음 {x[1]}')
