"""NS-119의 답을 한 번에 적용한다: python3 tools/pdfgen/pay/apply_names.py A|B. phase2.py의 기본값, 테스트 자료, 거절 시험의 이름을 바꾼다. 두 번 돌리지 않는다 (15번)"""
import os, sys
os.environ['P2_PAY_NAMES'] = N = sys.argv[1]; assert N in ('A', 'B')
H = os.path.dirname(os.path.abspath(__file__)); G = os.path.dirname(H)
sys.path[:0] = [os.path.join(G, 'util'), os.path.join(G, 'ddl')]
import model as M
m = M._load('pay'); rn = m._rn
p = os.path.join(G, 'ddl', 'next', 'neg_P2PAY.sql'); s = open(p, encoding='utf-8').read(); open(p, 'w', encoding='utf-8').write(rn(s))
p = os.path.join(G, 'testdata', 'rows.py'); L = open(p, encoding='utf-8').read().split('\n')
import re
on = False
for i, x in enumerate(L):   # 새 결제 표의 행만. 1차 결제 표(결제 환불 등)의 같은 이름은 그대로 둔다
    k = re.match(r"R\['(\w+)'\]", x)
    if x.startswith('# 결제 2차 확정'): on = 'all'
    elif k and on != 'all': on = k[1] in m._names
    elif on == 'all' and x.startswith('# ') and '결제 2차' not in x: on = False
    if on: L[i] = rn(x)
open(p, 'w', encoding='utf-8').write('\n'.join(L))
if N == 'B':   # 다른 도메인 원본이 이 표를 부르는 곳 (정책값, 상태 이력 대상, 통계, 정산, 차수 계획표)
    import glob
    for p in glob.glob(os.path.join(G, '*', '*.py')):
        if os.path.basename(p) not in ('data.py', 'phase_plan.py', 'core.py', 'erd_pay.py', 'erd_stl.py', 'code_names.py', 'policy_range.py', 'purge.py') or p.startswith(H): continue
        s = open(p, encoding='utf-8').read(); t = s.replace('PAY_DEPOSIT_WITHDRAWAL_REQUEST', 'PAY_DEPOSIT_PAYOUT_REQUEST').replace('DEPOSIT_WITHDRAWAL_REQUEST_ID', 'DEPOSIT_PAYOUT_REQUEST_ID')
        if t != s: open(p, 'w', encoding='utf-8').write(t); print('  고침', os.path.relpath(p, G))
p = os.path.join(H, 'phase2.py'); s = open(p, encoding='utf-8').read(); a = "os.environ.get('P2_PAY_NAMES', '')"; assert s.count(a) == 1
open(p, 'w', encoding='utf-8').write(s.replace(a, repr(N) + '  # NS-119의 답'))
print('이름', N, '적용. p2_sql.py pay를 다시 돌린다')
