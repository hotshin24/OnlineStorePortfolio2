#!/usr/bin/env python3
# 리뷰 적립: 사진 추가 차액(B 방향)과 베스트 재선정. 사건을 무작위로 섞어 늘 지켜야 할 것을 본다 (9번 세션, DB 없음)
# 실행: python3 docs/db/3차재설계/모형시험/리뷰적립_모형.py
import random
WRITE, PHOTO, BEST = 500, 1000, 5000
class Review:
    def __init__(s, photos, guard):
        s.g, s.t, s.ok, s.wait, s.n, s.gone, s.best = guard, 0, photos, 0, 1, False, False   # ok 통과한 사진, wait 검사 대기, n 남은 수량
        s.rows, s.paid = [], 0; s.grant('PHOTO' if photos else 'WRITE', PHOTO if photos else WRITE)
    def grant(s, ty, amt):
        if amt > 0: s.rows.append(dict(ty=ty, amt=amt, back=0)); s.paid += amt
    def claw(s, r, want): r['back'] += min(want, r['amt'] - r['back']) if s.g else want
    def net(s, *ty): return sum(r['amt'] - r['back'] for r in s.rows if r['ty'] in ty)
    def settle(s):  # 저장이 끝난 뒤 한 번만 판단한다
        if s.gone: return
        photoed = any(r['ty'] in ('PHOTO', 'PHOTO_ADDED') for r in s.rows)
        if s.ok and (not photoed if s.g else s.net('WRITE', 'PHOTO', 'PHOTO_ADDED') < PHOTO) and (s.t <= 90 or not s.g):
            s.grant('PHOTO_ADDED', PHOTO - WRITE)
        if not s.ok and not (s.wait and s.g):  # 검사 대기 사진이 있으면 결과가 나올 때까지 거두지 않음
            for r in s.rows:
                if r['ty'] == 'PHOTO' and r['back'] < PHOTO - WRITE: s.claw(r, PHOTO - WRITE - r['back'])
                if r['ty'] == 'PHOTO_ADDED' and r['back'] < r['amt']: s.claw(r, r['amt'])
    def do(s, e):
        if e == 'day': s.t += random.randrange(1, 30)
        elif s.gone: return
        elif e == 'add': s.wait += 1
        elif e == 'pass' and s.wait: s.wait -= 1; s.ok += 1; s.settle()
        elif e == 'block' and s.wait: s.wait -= 1; s.settle()
        elif e == 'del' and s.ok: s.ok -= 1; s.settle()
        elif e == 'swap' and s.ok: s.ok -= 1; s.wait += 1; s.settle()      # 한 번의 저장에서 바꿔 끼움
        elif e == 'best' and not s.best:
            s.best = True; s.grant('BEST', BEST - s.net('BEST') if s.g else BEST)
        elif e == 'unbest': s.best = False                                # 관리자가 해제. 고객 잘못이 아니라 거두지 않음
        elif e == 'fixbest':                                              # 잘못 고른 지급을 취소
            for r in s.rows:
                if r['ty'] == 'BEST': s.claw(r, r['amt'])
            s.best = False
        elif e == 'return':
            for r in s.rows: s.claw(r, r['amt'])
            s.gone = True
E = ['day', 'add', 'pass', 'block', 'del', 'swap', 'best', 'unbest', 'fixbest', 'return']; W = [2, 4, 4, 1, 4, 3, 2, 2, 1, .3]
def run(guard, n=20000):
    bad = {}; random.seed(9); swapped = 0
    for i in range(n):
        r = Review(random.choice([0, 1]), guard); log = []
        for e in random.choices(E, W, k=25):
            before = sum(x['back'] for x in r.rows); r.do(e); log.append(e)
            chk = {'작성·사진 적립의 순액이 포토 금액을 넘음': r.net('WRITE', 'PHOTO', 'PHOTO_ADDED') > PHOTO,
                   '사진 몫을 두 번 이상 지급': sum(x['ty'] in ('PHOTO', 'PHOTO_ADDED') for x in r.rows) > 1,
                   '베스트 순액이 정한 금액을 넘음': r.net('BEST') > BEST,
                   '준 것보다 많이 거둠': any(x['back'] > x['amt'] for x in r.rows),
                   '반품했는데 남은 적립이 있음': r.gone and r.net('WRITE', 'PHOTO', 'PHOTO_ADDED', 'BEST') != 0,
                   '사진을 바꿔 끼우기만 했는데 거둠': e == 'swap' and sum(x['back'] for x in r.rows) > before}
            for k, v in chk.items():
                if v: bad.setdefault(k, ' → '.join(log[-6:]))
    return bad
if __name__ == '__main__':
    a = run(False); print(f'조건 없이 만들면 문제 {len(a)}종류'); [print('  -', k, '|', v) for k, v in a.items()]
    b = run(True); print(f'조건을 넣으면 문제 {len(b)}종류', b or ''); assert len(a) >= 5 and not b; print('통과')
