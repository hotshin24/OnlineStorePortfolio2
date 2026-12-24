"""D23-1: 두 박스 몫을 한 박스에 넣고 다른 박스가 빈손일 때 (DC-268 질문). 모든 경우를 세는 모형. DB는 쓰지 않는다.
박스마다 (접수 b, 실제로 든 수 c, 회수 실패 f). 실패한 박스는 비어서 접수에서 빠진다(DC-154 A, DC-157 A). 취소는 없다고 본다.
옛 규칙: 완료 = 접수 = 요청이고 도착 + 미도착 = 요청. 새 규칙(A): 도착 + 미도착 = 요청이고 미도착 <= 센 박스들에서 모자란 수의 합."""
import itertools
old = new = n = bad = 0; ex = []
for R in range(1, 5):
    for k in range(1, 4):
        for bs in itertools.product(range(1, R + 1), repeat=k):
            if sum(bs) != R: continue
            for cs in itertools.product(range(0, R + 1), repeat=k):
                if sum(cs) > R: continue
                for fs in itertools.product((0, 1), repeat=k):
                    if any(f and c for f, c in zip(fs, cs)): continue
                    n += 1; booked = sum(b for b, f in zip(bs, fs) if not f); arr = sum(cs); rest = R - arr
                    short = sum(max(b - c, 0) for b, c, f in zip(bs, cs, fs) if not f); over = sum(max(c - b, 0) for b, c, f in zip(bs, cs, fs) if not f)
                    o = booked == R; w = rest <= short; old += o; new += w
                    assert not o or w                      # 옛 규칙으로 끝나던 것은 새 규칙으로도 끝난다
                    if rest == 0: assert w                 # 다 도착했으면 늘 끝난다
                    if w: assert rest <= booked            # DB CHECK (미도착 <= 접수)가 앱 규칙을 막지 않는다
                    if not w: assert R - booked - over > 0 # 끝나지 않으면 다시 접수하거나 취소할 상품이 실제로 남아 있다
                    if rest == 0 and not o: bad += 1; ex.append((R, bs, cs, fs))
print('경우', n, '옛 규칙으로 끝남', old, '새 규칙으로 끝남', new, '| 다 도착했는데 옛 규칙으로 못 끝남', bad, '예', ex[:2])
