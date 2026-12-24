"""D23-1: 두 박스 몫을 한 박스에 넣고 다른 박스가 빈손일 때 (DC-268 질문). 모든 경우를 세는 모형. DB는 쓰지 않는다.
박스마다 (접수 b, 실제로 든 수 c, 회수 실패 f). 실패한 박스는 비어서 접수에서 빠진다(DC-154 A, DC-157 A). 접수 합은 요청보다 적을 수 있다(아직 접수하지 않은 상품은 고객에게 있음). 취소는 없다고 본다.
지금 규칙: 도착 + 미도착 = 요청이고 접수 = 요청. 처음 제안: 접수 = 요청 대신 남은 수 <= 모자란 수의 합 (틀림). 고친 규칙(23번 제안): 미도착 = 0 또는 접수 = 요청."""
import itertools
n = old = first = new = stuck = wrong = 0; ex = []
for R in range(1, 5):
    for k in range(1, 4):
        for bs in itertools.product(range(1, R + 1), repeat=k):
            if sum(bs) > R: continue
            for cs in itertools.product(range(0, R + 1), repeat=k):
                if sum(cs) > R: continue
                for fs in itertools.product((0, 1), repeat=k):
                    if any(f and c for f, c in zip(fs, cs)): continue
                    n += 1; booked = sum(b for b, f in zip(bs, fs) if not f); arr = sum(cs); rest = R - arr
                    short = sum(max(b - c, 0) for b, c, f in zip(bs, cs, fs) if not f); over = sum(max(c - b, 0) for b, c, f in zip(bs, cs, fs) if not f)
                    o = booked == R; w1 = rest <= short; w2 = rest == 0 or o; old += o; first += w1; new += w2
                    left = rest - max(short - over, 0)          # 모자란 수를 다른 박스의 초과로 먼저 채우고(확정설계 7장), 그래도 설명되지 않는 수 = 고객에게 있는 상품
                    assert not o or w2                          # 지금 끝나던 것은 고친 규칙으로도 끝난다
                    assert not w2 or left <= 0                  # 고객에게 상품이 남아 있는데 끝내지 않는다
                    if not w2: assert min(R - booked, R - arr) > 0  # 끝나지 않으면 다시 접수하거나 취소할 수 있는 수가 남아 있다
                    stuck += rest == 0 and not o
                    if w1 and left > 0: wrong += 1; ex.append((R, bs, cs, fs))
print('경우', n, '지금 규칙으로 끝남', old, '고친 규칙으로 끝남', new, '| 다 도착했는데 지금 규칙으로 못 끝남', stuck, '| 처음 제안이 고객에게 상품이 있는데 끝낸 경우', wrong, ex[:1])
