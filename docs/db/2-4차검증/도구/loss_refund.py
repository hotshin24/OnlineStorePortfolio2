# D23-15·CL-219: 회수 중 분실을 환불에 넣을 때의 돈과 수량 (모형, DB 없음, 사용자 답 전). RefundRequestService.createWithdrawal(20063c9f)의 셈을 옮겼다.
#   지금 = 순번과 앞 회차 수량을 재고 기록에서만 읽음.  고침 = 분실 회차도 순번과 앞 회차에 넣음
#   기대: 다 끝나면 (환불 합계 + 뺀 배송비) = 상품 결제 금액, 회차마다 환불 번호가 다름, 재고에는 온 수량만
import itertools, random
def run(pay, qty, rounds, fee_at, fee, fixed):
    refunds, keys, stock, prior = [], set(), 0, []
    left = qty; deducted = 0; swallowed = False
    for k, (arrived, lost) in enumerate(rounds):
        n = arrived + lost; left -= n; fin = left == 0
        seq = len(prior) + 1; key = seq
        if key in keys: swallowed = True          # 같은 번호면 앞 환불을 그대로 돌려주고 새 환불이 없다
        else:
            keys.add(key); remaining = pay - sum(refunds)
            if fin: remaining -= max(0, sum(pay * q // qty for q in prior) - sum(refunds))
            amt = remaining if fin else min(remaining, pay * n // qty)
            d = min(fee if k == fee_at else 0, max(amt, 0)); amt -= d; deducted += d
            if amt > 0: refunds.append(amt)
        stock += arrived
        if fixed: prior.append(n)
        elif arrived: prior.append(arrived)
    return sum(refunds) + deducted == pay and not swallowed, swallowed, stock
def main():
    r = random.Random(23); tot = 0; bad = {True: 0, False: 0}; sw = 0; ex = None
    for _ in range(50000):
        qty = r.randint(1, 5); pay = r.randint(1, 40) * 5000 + r.randint(0, 9) * 10; left = qty; rounds = []
        while left:
            n = r.randint(1, left); a = r.randint(0, n); rounds.append((a, n - a)); left -= n
        if not any(l for _a, l in rounds): continue
        tot += 1; fa = r.randrange(-1, len(rounds)); 
        for fixed in (False, True):
            ok, s, stock = run(pay, qty, rounds, fa, 3000, fixed)
            assert stock == sum(a for a, _ in rounds)
            if not ok:
                bad[fixed] += 1
                if not fixed: sw += s; ex = min(ex or (99, ), (len(rounds) + qty, pay, qty, rounds, fa, '환불 번호 겹침' if s else '금액 다름'))
    print(f'분실이 든 반품 {tot:,}건. 지금 코드의 셈에 분실만 더하면 틀림 {bad[False]:,} (그중 환불 번호가 겹쳐 환불이 빠짐 {sw:,}), 분실 회차도 세면 틀림 {bad[True]:,}'); print('가장 작은 예 (크기, 결제 금액, 벌 수, [(도착, 분실)], 배송비를 뺀 회차, 까닭)', ex)
main()
