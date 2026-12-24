# 할인이 겹칠 때의 기대값 (모형, DB와 서버 코드 없음). 확정설계_마케팅전시 8-4(PM-192 A, OC-391 A)를 23번이 읽고 만든 계산. 서버가 나오면 이 값과 견준다.
# 글이 정하지 않은 곳 하나: 장바구니 쿠폰을 상품에 나눌 때 "상품에 남은 금액"에서 등급·임직원 할인을 먼저 빼는가.  RES=True 먼저 뺌, False 빼지 않고 나중에 줄임
import itertools, random, sys
F = lambda a, p: a * p // 100

def split(total, price, room):
    """할인 전 금액의 비율로 나누고, 남은 원과 넘치는 몫은 비싼 상품부터 (같으면 번호가 빠른 것)"""
    s = sum(price); order = sorted(range(len(price)), key=lambda i: (-price[i], i))
    out = [min(total * p // s, r) for p, r in zip(price, room)]; left = min(total, sum(room)) - sum(out)
    for i in order:
        k = min(left, room[i] - out[i]); out[i] += k; left -= k
    return out

def calc(price, inst, prod, cart, paym, grade, emp, RES):
    n = range(len(price)); g = [F(p, grade) for p in price]; e = [min(F(p, emp), p - x) for p, x in zip(price, g)]
    fixed = [a + b for a, b in zip(g, e)]
    I = [F(p, r) for p, r in zip(price, inst)]; P = [min(c, p - i) if c else 0 for c, p, i in zip(prod, price, I)]
    if RES:                                       # 줄이지 않는 할인을 먼저 떼어 놓고 그 안에서만 준다
        I = [min(i, p - f) for i, p, f in zip(I, price, fixed)]; P = [min(c, p - f - i) for c, p, f, i in zip(P, price, fixed, I)]
    room = [p - i - c - (f if RES else 0) for p, i, c, f in zip(price, I, P, fixed)]
    C = split(cart, price, room) if cart else [0 for _ in n]; room = [r - c for r, c in zip(room, C)]
    M = split(paym, price, room) if paym else [0 for _ in n]
    for k in n:                                   # 넘치면 결제 수단 → 장바구니 → 상품 쿠폰 → 즉시
        over = I[k] + P[k] + C[k] + M[k] + fixed[k] - price[k]
        for D in (M, C, P, I):
            if over > 0: t = min(D[k], over); D[k] -= t; over -= t
    return dict(I=I, P=P, C=C, M=M, g=g, e=e, pay=[p - i - c - x - m - f for p, i, c, x, m, f in zip(price, I, P, C, M, fixed)])

def main():
    r = random.Random(23)
    assert calc([200000], [10], [18000], 0, 0, 0, 0, True)['pay'] == [162000]
    a = calc([10000, 10000, 9999], [0] * 3, [0] * 3, 29999, 0, 0, 0, True); assert a['C'] == [10000, 10000, 9999], a
    N = 100000; bad = {}; diff = 0; ex = None; many = 0
    for _ in range(N):
        n = r.randint(1, 4); price = [r.choice([r.randint(1, 40) * 5000, r.randint(10, 40000)]) for _ in range(n)]
        x = (price, [r.choice([0, 0, 10, 30, 70, 90]) for _ in price], [r.choice([0, 0, 0, 5000, 30000]) for _ in price], r.choice([0, 0, 1000, 20000, 77777]), r.choice([0, 0, 3000, 10000]), r.choice([0, 0, 3, 10]), r.choice([0, 0, 0, 30]))
        v = [calc(*x, RES) for RES in (True, False)]
        for RES, c in zip((True, False), v):
            for name, ok in (('상품마다 0원 이상', min(c['pay']) >= 0), ('깎은 합 + 낼 돈 = 상품값', all(sum(c[k][i] for k in 'IPCMge') + c['pay'][i] == p for i, p in enumerate(price))),
                             ('나눈 합 ≤ 쿠폰 금액', sum(c['C']) <= x[3] and sum(c['M']) <= x[4]), ('음수 할인 없음', all(q >= 0 for k in 'IPCMge' for q in c[k])),
                             ('깎을 자리가 남았는데 장바구니 쿠폰을 다 주지 않음', sum(c['C']) == x[3] or sum(c['pay']) == 0 or not x[3])):
                if not ok: bad[(name, RES)] = bad.get((name, RES), 0) + 1
        if sum(v[0]['pay']) != sum(v[1]['pay']):
            diff += 1; key = (n + sum(map(bool, x[1])) + sum(map(bool, x[2])) + bool(x[4]) + bool(x[6]), sum(price)); ex = min(ex or (key, x, v), (key, x, v), key=lambda t: t[0])
        # 부분 반품: 상품마다 낼 돈을 수량으로 버림 나누고 마지막 회차가 맞춤 → 모두 반품하면 낸 돈과 같음
        for pay in v[0]['pay']:
            q = r.randint(1, 5); parts = [pay // q] * (q - 1); parts.append(pay - sum(parts)); many += sum(parts) != pay or min(parts) < 0
    print(f'주문 {N:,}건. 어긋난 것 (이름, 등급·임직원을 먼저 떼어 놓음): {bad}'); print(f'한 벌씩 모두 반품한 환불 합이 낸 돈과 다름 {many}')
    print(f'두 읽는 법의 낼 돈이 다른 주문 {diff:,}건'); k, x, v = ex
    print('가장 단순한 예: 상품값', x[0], '즉시%', x[1], '상품쿠폰', x[2], '장바구니', x[3], '결제수단', x[4], '등급%', x[5], '임직원%', x[6]); print('  먼저 떼어 놓음', v[0]); print('  나중에 줄임  ', v[1])

def first():
    """첫 구매 할인 (PM-190·PM-195): 회원 한 명이 주문 3건. 사건을 모든 차례로 섞는다. 혜택을 쥔 채 살아 있는 주문의 최대 수"""
    st = {'지금 (확정한 주문이 없으면 줌)': 0, 'A (혜택을 쓴 살아 있는 주문이 없을 때만)': 0, 'A인데 회원 행을 잠그지 않음 (둘이 함께 봄)': 0}; tot = 0
    for ev in itertools.product(('주문', '주문', '확정', '취소'), repeat=7):
        tot += 1
        for k in st:
            o = []; i = 0
            while i < len(ev):
                e = ev[i]; live = [x for x in o if x['s'] != 'X']
                if e == '주문' and len(o) < 4:
                    pair = 2 if '잠그지' in k and i + 1 < len(ev) and ev[i + 1] == '주문' else 1
                    give = not any(x['s'] == 'C' for x in o) and (k.startswith('지금') or not any(x['b'] for x in live))
                    o += [dict(s='P', b=give) for _ in range(pair)]; i += pair - 1
                elif e == '확정':
                    for x in o:
                        if x['s'] == 'P': x['s'] = 'C'; break
                elif e == '취소':
                    for x in o:
                        if x['s'] == 'P': x['s'] = 'X'; break
                st[k] = max(st[k], sum(x['b'] and x['s'] != 'X' for x in o)); i += 1
    print(f'첫 구매 할인: 사건 차례 {tot:,}가지, 한 회원이 함께 가질 수 있는 혜택 수', st)
def cases(path, N=6000):
    """서버 계산과 견줄 예. 23번의 계산이 답이다. 혜택은 -(없음), 정액 원, 정률%/최대. 정률의 바탕은 앞 할인을 뺀 금액(등급·임직원은 빼지 않음)"""
    r = random.Random(2512); out = []
    ben = lambda: r.choice(['-', '-', str(r.choice([1, 1000, 5000, 20000, 77777])), f"{r.choice([5, 10, 33, 90, 100])}%", f"{r.choice([10, 50])}%/{r.choice([1, 3000, 10000])}"])
    def amt(b, base):
        if b == '-': return 0
        if '%' not in b: return min(int(b), base)
        q, m = b.split('%'); d = base * int(q) // 100; return min(d, int(m[1:])) if m else d
    for _ in range(N):
        n = r.randint(1, 4); price = [r.choice([r.randint(1, 40) * 5000, r.randint(1, 40000), 10000]) for _ in range(n)]
        gr, em = r.choice([0, 0, 3, 10]), r.choice([0, 0, 30]); g = [F(p, gr) for p in price]; e = [min(F(p, em), p - x) for p, x in zip(price, g)]
        bi, bp = [ben() for _ in price], [ben() for _ in price]; bc, bm = ben(), ben()
        tc, tm = [sorted(r.sample(range(n), r.randint(1, n))) for _ in 'cm']
        base = list(price); room = [p - x - y for p, x, y in zip(price, g, e)]; res = []
        for bs in (bi, bp):
            d = [min(amt(b, a), k) for b, a, k in zip(bs, base, room)]; base = [a - x for a, x in zip(base, d)]; room = [a - x for a, x in zip(room, d)]; res.append(d)
        for b, t in ((bc, tc), (bm, tm)):
            part = split(amt(b, sum(base[i] for i in t)), [price[i] for i in t], [room[i] for i in t]); d = [0] * n
            for i, x in zip(t, part): d[i] = x
            base = [a - x for a, x in zip(base, d)]; room = [a - x for a, x in zip(room, d)]; res.append(d)
        assert min(room) >= 0
        J = lambda v: ','.join(map(str, v)); out.append('\t'.join([J(price), J(g), J(e), J(bi), J(bp), bc, J(tc), bm, J(tm), *map(J, res)]))
    open(path, 'w').write('\n'.join(out) + '\n'); print(len(out), '개를', path)
if __name__ == '__main__':
    if len(sys.argv) > 1: cases(sys.argv[1])
    else: main(); first()
