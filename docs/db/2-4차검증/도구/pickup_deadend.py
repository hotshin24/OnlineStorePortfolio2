# 회수 수량 설계(DC-244 A, DC-249 A, DC-250 A)에 끝낼 수 없는 상태가 있는지 모든 순서를 따라가 본다.
# 23번(독립 검증)이 확정설계_배송.md 6·7·10-9·12장의 글만 보고 따로 만든 모형이다. 8번의 pick3.py를 가져다 쓰지 않는다.
# 모형 시험이다: MySQL, 동시 실행, 실제 코드는 보지 않는다.
# 사용: python3 docs/db/2-4차검증/도구/pickup_deadend.py
#
# 실제 물건을 따로 센다: 고객 집에 남은 수(home). 기사는 빈손이면 가져갈 것이 없어 방문 실패가 된다(가정).
# 상태 = (취소, home, 박스들, 끝)   박스 = (접수 수량, 'B' 접수 | 'F' 실패 | 센 수량)
import sys
MAXBOX = 3

def nums(req, s):
    can, home, boxes, end = s
    booked = sum(b for b, r in boxes if r != 'F')
    counted = sum(r for b, r in boxes if isinstance(r, int))
    arrived = min(counted, req - can)                     # 6장: 센 수량 합계와 (요청 - 취소) 중 작은 값
    return booked, counted, arrived, counted - arrived

def moves(req, s, recalc):
    can, home, boxes, end = s
    if end: return
    booked, counted, arrived, excess = nums(req, s)
    left = req - can - booked                             # 6장: 더 접수할 수 있는 수량
    if len(boxes) < MAXBOX:
        for q in range(1, left + 1): yield ('접수 %d' % q, (can, home, boxes + ((q, 'B'),), ''))
    for i, (b, r) in enumerate(boxes):
        if r != 'B': continue
        put = lambda x: boxes[:i] + ((b, x),) + boxes[i + 1:]
        yield ('박스%d 방문 실패' % (i + 1), (can, home, put('F'), ''))
        for c in range(1, home + 1): yield ('박스%d 도착, 센 수량 %d' % (i + 1, c), (can, home - c, put(c), ''))
    for q in range(1, left + 1):                          # 접수하지 않은 수량만 취소
        n = (can + q, home, boxes, 'X' if can + q == req and booked == 0 else '')
        if recalc or can + q + arrived <= req:            # 10-9 ①②: 취소 + 도착 <= 요청
            if can + q == req and n[3] == '': continue    # ⑤ 취소 = 요청이면 취소 상태여야 하는데 박스가 살아 있음
            yield ('취소 %d' % q, n)
    if boxes and all(r != 'B' for b, r in boxes) and booked and can + booked == req and can < req:
        yield ('완료', (can, home, boxes, 'C'))           # 10-9 ④

def explore(req, recalc):
    start = (0, req, (), ''); prev = {start: None}; todo = [start]; back = {}
    while todo:
        s = todo.pop(0)
        for name, n in moves(req, s, recalc):
            back.setdefault(n, []).append(s)
            if n not in prev: prev[n] = (s, name); todo.append(n)
    ok = {s for s in prev if s[3]}; todo = list(ok)       # 끝 상태에서 거꾸로
    while todo:
        for p in back.get(todo.pop(), []):
            if p not in ok: ok.add(p); todo.append(p)
    path = lambda s: [] if prev[s] is None else path(prev[s][0]) + [prev[s][1]]
    # 박스 수 상한 때문에 막힌 것은 결함으로 세지 않는다
    dead = [s for s in prev if s not in ok and (len(s[2]) < MAXBOX or req - s[0] - nums(req, s)[0] == 0)]
    # 집에 남은 것이 없는데(모두 실제로 돌아왔는데) 일부만 도착으로 인정하고 끝난 경우
    short = [s for s in prev if s[3] == 'C' and s[1] == 0 and nums(req, s)[2] < req]
    # 집에 남은 물건이 없는데 접수할 수량이 남은 상태: 정직하게는 완료로 갈 길이 없는지
    def finishes(s, seen=None):
        seen = seen or set(); st = [s]
        while st:
            x = st.pop()
            if x in seen: continue
            seen.add(x)
            if x[3] == 'C' and nums(req, x)[2] == req: return True
            st += [n for _, n in moves(req, x, recalc)]
        return False
    stuck = [s for s in prev if not s[3] and s[1] == 0 and all(r != 'B' for b, r in s[2]) and s[0] == 0 and nums(req, s)[2] == req and not finishes(s)]
    return len(prev), dead, short, stuck, path

if __name__ == '__main__':
    for recalc, label in ((False, '취소할 때 도착 수량을 다시 계산하지 않음'), (True, '취소할 때 도착 수량을 다시 계산함(6장의 식 그대로)')):
        print('==', label)
        for req in (1, 2, 3):
            n, dead, short, stuck, path = explore(req, recalc)
            print(f'요청 {req}: 상태 {n}개, 어떤 끝에도 못 가는 상태 {len(dead)}, 모두 돌아왔는데 일부만 인정하고 끝남 {len(short)}, 모두 돌아왔는데 전부 인정하고 끝낼 수 없음 {len(stuck)}')
            for t, l in (('막힘', dead), ('일부만 인정', short), ('전부 인정 불가', stuck)):
                if l: x = min(l, key=lambda s: len(path(s))); print('   예(%s): %s -> 접수 %d, 센 수 %d, 도착 %d, 초과 %d' % ((t, ' → '.join(path(x))) + nums(req, x)))
