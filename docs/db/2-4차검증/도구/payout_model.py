# 예치금 출금과 관리자 지급 승인의 기대값 (모형, DB와 서버 없음). PYC-230 A+합계, PYC-231 A와 08:14 조건 9·10. 23번이 글만 읽고 만들었다.
import itertools
def payout(ev, reserve, look, dedup):
    """잔액 70,000에서 35,000 출금. 서버가 하는 규칙을 하나씩 꺼 본다. reserve 요청 때 잔액을 잡음, look 결과를 모르면 은행에 먼저 물음, dedup 은행이 같은 번호를 한 번만 받음"""
    bal, hold, req, bank, bad = 70000, 0, {}, [], set()
    def send(k):
        r = req[k]; late = ev_late.pop(0) if ev_late else 'ok'          # ok 답 옴, lost 나갔는데 답 없음, none 안 나갔고 답 없음, slow 나가는 중이라 은행도 아직 모름
        if late != 'none' and not (dedup and k in bank): bank.append(k)
        r['s'] = 'DONE' if late == 'ok' else 'UNKNOWN'; r['slow'] = late == 'slow'
    ev_late = [e[1] for e in ev if e[0] == 'net']
    for e in ev:
        if e[0] == 'ask':
            k = e[1]
            if k in req: continue                                       # 요청 키 UK
            if (bal - hold if reserve else bal) >= 35000: req[k] = dict(s='WAIT'); hold += 35000
        elif e[0] == 'send':
            for k, r in req.items():
                if r['s'] == 'WAIT': send(k); break
        elif e[0] == 'retry':                                           # 다시 켜졌거나 재시도 작업
            for k, r in req.items():
                if r['s'] != 'UNKNOWN': continue
                if look and k in bank and not r['slow']: r['s'] = 'DONE'
                elif look and r['slow']: r['slow'] = False              # 은행이 "처리 중이거나 모름": 기다린다
                else: send(k)
                break
        elif e[0] == 'settle':
            for k, r in req.items():
                if r['s'] == 'DONE' and not r.get('paid'): r['paid'] = True; bal -= 35000; hold -= 35000
        if bal < 0: bad.add('잔액이 0보다 작음')
    if any(bank.count(k) > 1 for k in bank): bad.add('같은 출금이 두 번 나감')
    if len(bank) * 35000 > 70000: bad.add('잔액보다 많이 나감')
    return bad

def main():
    acts = [('ask', 1), ('ask', 1), ('ask', 2), ('ask', 3), ('send',), ('retry',), ('settle',)]
    seqs = [s for n in (4, 5, 6) for s in itertools.product(acts[1:], repeat=n) if s[0][0] == 'ask']
    nets = [[('net', a), ('net', b)] for a in ('ok', 'lost', 'none', 'slow') for b in ('ok', 'lost')]
    print(f'출금: 일의 차례 {len(seqs):,}가지 × 은행 답 {len(nets)}가지')
    for name, k in (('규칙 모두', (1, 1, 1)), ('잔액을 잡아 두지 않음', (0, 1, 1)), ('결과를 모를 때 묻지 않고 다시 보냄', (1, 0, 0)), ('묻지 않지만 은행이 같은 번호를 막음', (1, 0, 1)), ('묻지만 은행이 같은 번호를 막지 않음', (1, 1, 0))):
        c = {}
        for s in seqs:
            for n in nets:
                for b in payout(list(s) + n, *k): c[b] = c.get(b, 0) + 1
        print('  ', name, c or '나쁜 결과 0')
    # 관리자 지급: 승인 없이 나간 30일 합계
    lim, worst = 50000, {}
    for name, own, merge in (('이번 금액만 봄', 0, 0), ('회원 30일 합계', 1, 0), ('합계 + 합친 옛 계정과 다른 이름의 지급도', 1, 1)):
        top = 0
        for g in itertools.product((10000, 30000, 50000), ('적립금', '예치금'), ('계정1', '계정2(뒤에 합침)'), repeat=3):
            free, seen = 0, []
            for i in range(0, 9, 3):
                a, kind, acc = g[i:i + 3]
                s = sum(x for x, k2, c2 in seen if merge or (k2 == kind and c2 == acc)) if own else 0
                if a + s <= lim: free += a; seen.append((a, kind, acc))
            top = max(top, free)
        worst[name] = top
    print('승인 없이 한 사람에게 30일 안에 나갈 수 있는 최대 금액 (지급 세 번까지):', worst)
main()
