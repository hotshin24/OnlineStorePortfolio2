# 함께 구매(재킷 + 팬츠) 짝 고르기의 기대값 (모형, DB와 서버 없음). 확정설계_마케팅전시 8-4의 1·5·6번을 글로만 읽고 만들었다. 낱개마다 푼다.
import itertools, random, sys
from discount_calc import split
def pay(items, sel, rate):
    """items: (종류, 값, 즉시 할인 %, 상품 쿠폰 %). 짝에 든 낱개는 함께 구매만, 나머지는 즉시 할인만. 그 뒤 상품 쿠폰. 낼 돈"""
    p = [x[1] for x in items]; d = [0 if i in sel else x[1] * x[2] // 100 for i, x in enumerate(items)]
    s = sorted(sel)
    if s:
        t = sum(p[i] for i in s) * rate // 100
        for i, v in zip(s, split(t, [p[i] for i in s], [p[i] for i in s])): d[i] += v
    return sum(p) - sum(d) - sum((p[i] - d[i]) * x[3] // 100 for i, x in enumerate(items))
def cands(items):
    A = [i for i, x in enumerate(items) if x[0] == 'A']; B = [i for i, x in enumerate(items) if x[0] == 'B']
    for k in range(min(len(A), len(B)) + 1):
        for a in itertools.combinations(A, k):
            for b in itertools.combinations(B, k): yield a + b
def greedy(items, key):
    A, B = ([i for i in sorted(range(len(items)), key=lambda i: key(items[i], i)) if items[i][0] == t] for t in 'AB'); k = min(len(A), len(B)); return tuple(A[:k] + B[:k])
def main():
    ex = [('A', 299000, 0, 50), ('A', 290000, 0, 0), ('B', 99000, 0, 0)]
    print('8번의 예: 비싼 재킷과 짝', pay(ex, (0, 2), 10), ' 덜 비싼 재킷과 짝', pay(ex, (1, 2), 10), ' 가장 적은 값', min(pay(ex, s, 10) for s in cands(ex)))
    r = random.Random(23); n = 4000; bad = {'비싼 것부터': 0, '두 가지만 견줌': 0, '두 가지 + 짝을 짓지 않음': 0}; worst = dict.fromkeys(bad, 0)
    for _ in range(n):
        it = [(t, r.randrange(29, 300) * 1000, r.choice((0, 0, 10, 20, 30)), r.choice((0, 0, 0, 10, 50))) for t in 'AB' for _ in range(r.randint(1, 4))]; rate = r.choice((10, 15, 20))
        best = min(pay(it, s, rate) for s in cands(it)); e = pay(it, greedy(it, lambda x, i: (-x[1], i)), rate); l = min(e, pay(it, greedy(it, lambda x, i: (x[2] + x[3], -x[1], i)), rate))
        for k, v in (('비싼 것부터', e), ('두 가지만 견줌', l), ('두 가지 + 짝을 짓지 않음', min(l, pay(it, (), rate)))):
            bad[k] += v > best; worst[k] = max(worst[k], v - best)
    print(f'무작위 장바구니 {n:,}개 (재킷 1~4벌, 팬츠 1~4벌, 즉시 할인과 쿠폰을 섞음)')
    for k in bad: print(f'   {k}: 가장 유리하지 않은 것 {bad[k]:,}개 ({bad[k] / n:.0%}), 고객이 더 내는 돈 최대 {worst[k]:,}원')
    m = 0
    for a in range(1, 30):
        c = sum(__import__("math").comb(a, k) ** 2 for k in range(a + 1))
        if c > 1000: m = a; break
    print(f'   값과 할인이 모두 다른 낱개라면 재킷 {m}벌, 팬츠 {m}벌부터 후보가 1,000가지를 넘음')

# ---- 줄 단위의 기대값 (16번 해석: 주문 상품 한 줄은 정책 하나. 짝에 든 줄의 남은 수량은 즉시 할인도 받지 않는다)
def pay_line(L, q, rate):
    """L: (종류, 낱개 값, 수량, 즉시 %, 쿠폰 %, 등급 금액), q: 줄마다 짝에 든 수량. 낼 돈"""
    sale = [x[1] * x[2] for x in L]; room = [s - x[5] for s, x in zip(sale, L)]; at = [i for i in range(len(L)) if q[i]]
    d = [0 if q[i] else min(sale[i] * x[3] // 100, room[i]) for i, x in enumerate(L)]
    if at:
        w = [L[i][1] * q[i] for i in at]; cap = [min(a, room[i]) for a, i in zip(w, at)]
        for i, v in zip(at, split(sum(w) * rate // 100, w, cap)): d[i] = v
    return sum(sale[i] - d[i] - x[5] - min((sale[i] - d[i]) * x[4] // 100, room[i] - d[i]) for i, x in enumerate(L))
def ways(L, kind, need):
    I = [i for i, x in enumerate(L) if x[0] == kind]
    for c in itertools.product(*[range(L[i][2] + 1) for i in I]):
        if sum(c) == need: yield dict(zip(I, c))
def best_line(L, ma, mb, rate):
    c = [pay_line(L, [0] * len(L), rate)]; k = 0
    while True:
        k += 1; new = [pay_line(L, [{**a, **b}[i] for i in range(len(L))], rate) for a in ways(L, 'A', k * ma) for b in ways(L, 'B', k * mb)]
        if not new: return min(c), len(c) - 1
        c += new
def cases(path):
    r = random.Random(196); out = []
    while len(out) < 4000:
        L = []
        for t in ['A'] * r.randint(1, 3) + ['B'] * r.randint(1, 2):
            u, n = r.randrange(9000, 300000, r.choice((1, 10, 1000))), r.randint(1, 3); L.append((t, u, n, r.choice((0, 0, 10, 20, 30)), r.choice((0, 0, 10, 50)), u * n * 5 // 100 if r.random() < .3 else 0))
        ma, mb, rate = r.choice(((1, 1), (1, 1), (1, 2), (2, 1))) + (r.choice((10, 15, 20, 35)),); b, k = best_line(L, ma, mb, rate)
        if 0 < k <= 900: out.append('\t'.join([';'.join(','.join(map(str, x)) for x in L), str(ma), str(mb), str(rate), str(b)]))
    open(path, 'w').write('\n'.join(out) + '\n'); print(len(out), '개를', path)
if len(sys.argv) > 1: cases(sys.argv[1])
else: main()
