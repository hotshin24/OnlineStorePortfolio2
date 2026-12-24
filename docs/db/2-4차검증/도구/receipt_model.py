# 발주 -> 입고 -> 검수 -> 재고 원장의 기대값 (모형, DB와 서버 없음). 23번이 4차 첫 줄 문서만 읽고 만들었다.
# 처리마다 "읽기"와 "쓰기"를 갈라 두 사람의 차례를 모두 섞는다. 지키는 규칙을 하나씩 꺼서 무엇이 틀어지는지 본다.
import itertools
PLAN, REAL = 100, 100          # 발주 100장, 실제로 온 것도 100장 (40장과 60장으로 두 번)

def merge(a, b):               # 두 사람의 읽기/쓰기 순서를 지키며 섞는 모든 방법
    n = len(a) + len(b)
    for pos in itertools.combinations(range(n), len(a)):
        ia, ib = iter(a), iter(b)
        yield [next(ia) if i in pos else next(ib) for i in range(n)]

def run(order, lock, planck):
    """order: ('r'|'w', 처리 번호). lock이면 한 처리의 읽기와 쓰기 사이에 남이 끼지 못한다"""
    st = dict(plan=0, pend=0, normal=0, defect=0, done=set(), ledger=0); seen = {}
    jobs = run.jobs
    if lock: order = [x for j in dict.fromkeys(j for _, j in order) for x in (('r', j), ('w', j))]   # 먼저 잡은 쪽이 끝난 뒤에 다음 사람이 읽는다
    for k, j in order:
        kind, wid, a, b = jobs[j]
        if k == 'r': seen[j] = (wid in st['done'], st['plan'], st['pend']); continue
        was, plan, pend = seen[j]
        if was: continue
        if kind == 'arrive':
            if plan + a > PLAN or (planck and st['plan'] + a > PLAN): continue
            st['plan'] += a; st['pend'] += a; st['ledger'] += a
        else:
            if pend < a + b or st['pend'] < a + b and planck: continue
            st['pend'] -= a + b; st['normal'] += a; st['defect'] += b
        st['done'].add(wid)
    return st

def table(title, jobs, bad):
    run.jobs = jobs; print(title)
    for name, l, c in (('잠그고, DB 규칙도 있음', 1, 1), ('잠그지 않고 DB 규칙만', 0, 1), ('둘 다 없음', 0, 0)):
        n = m = 0
        for o in merge([('r', 0), ('w', 0)], [('r', 1), ('w', 1)]):
            n += 1; m += bad(run(o, l, c))
        print(f'   {name}: 차례 {n}가지 중 틀린 것 {m}')
wrong = lambda real: (lambda s: s['plan'] != real or s['pend'] + s['normal'] + s['defect'] != real or min(s['pend'], s['normal']) < 0)
table('1. 같은 입고 작업(40장)을 두 사람이 함께 완료. 맞는 답 40', [('arrive', 'R1', 40, 0)] * 2, wrong(40))
table('2. 두 번 눌러 같은 도착(40장)의 입고 작업이 두 개 생기고 둘 다 완료. 맞는 답 40', [('arrive', 'R1', 40, 0), ('arrive', 'R2', 40, 0)], wrong(40))
table('3. 40장과 60장이 따로 도착해 함께 완료. 맞는 답 100', [('arrive', 'R1', 40, 0), ('arrive', 'R2', 60, 0)], wrong(100))
def insp(s): return s['normal'] + s['defect'] > 100 or s['pend'] < 0
def two(l, c):
    n = m = 0
    for o in merge([('r', 0), ('w', 0)], [('r', 1), ('w', 1)]):
        run.jobs = [('inspect', 'I1', 57, 3), ('inspect', 'I2', 60, 0), ('arrive', 'R0', 100, 0)]
        s = run([('r', 2), ('w', 2)] + o, l, c); n += 1; m += insp(s)
    return n, m
print('4. 검수 대기 100장을 두 검수가 60장씩 완료. 맞는 답: 하나만')
for name, l, c in (('잠그고, DB 규칙도 있음', 1, 1), ('잠그지 않고 DB 규칙만', 0, 1), ('둘 다 없음', 0, 0)): print('  ', name, '차례 %d가지 중 틀린 것 %d' % two(l, c))
