"""V75를 원본에서 만든다: 결제 2차가 쓰는 정책값 7개와 상태 이력 대상 2개 (배송 dlv/sysvals_p2.py와 같은 방식).
값이 정해지지 않은 정책값 3개(추가 결제 만료 시간, 출금 이체 재시도 횟수, 미해결 불일치 알림 일수)는 답이 온 뒤에 넣는다.
사용: python3 tools/pdfgen/pay/sysvals_p2.py > db/migration/V75__pay_system_values.sql"""
import os, subprocess, sys, tempfile
R = os.path.dirname(os.path.dirname(os.path.abspath(__file__))); D = os.path.join(R, 'ddl'); sys.path.insert(0, D)
import codes as C
S = C.generators(tempfile.mkdtemp(), upto='sys')['sys']; q = C.q; BY = "'SYSTEM', 'FLYWAY:V75'"
KEYS = ['ADMIN_GRANT_APPROVAL_LIMIT_AMT', 'ADMIN_GRANT_SUM_DAYS', 'POINT_RESTORE_GRACE_DAYS', 'LEDGER_RETENTION', 'PG_API_LOG_RETENTION', 'RECON_RETENTION', 'PG_PERF_AGG_RETENTION']
pol = subprocess.run([sys.executable, os.path.join(D, 'next', 'policy_check.py'), '--sql', 'V75', 'PAYMENT_POLICY', *KEYS], capture_output=True, text=True, stdin=subprocess.DEVNULL).stdout
pol = pol[pol.index('INSERT INTO SYS_CODE'):]; pol = pol[:pol.index(';\n') + 1]; INS = pol.split(' VALUES', 1)[0] + ' VALUES\n'
T = ('PAY_RECONCILIATION_MISMATCH', 'PAY_DEPOSIT_PAYOUT_REQUEST')
hist = ['(' + ', '.join([str(S['CODEID']['STATUS_HIST_TARGET', r[0]]), str(S['GID']['STATUS_HIST_TARGET']), "'STATUS_HIST_TARGET'", q(r[0]), q(r[1]), q(r[2]), q(C.cut(C.clean(r[3]), 500)), str(r[4]), "'Y'"] + ['NULL'] * 5 + [BY]) + ')' for r in S['CODES']['TARGET_TABLE_NM'] if r[0] in T]
assert len(hist) == 2 and pol.count('FLYWAY:V75') == len(KEYS)
print(f"""-- V75__pay_system_values.sql: 결제 2차가 쓰는 정책값 {len(KEYS)}개, 상태 이력 대상 2개
-- tools/pdfgen/pay/sysvals_p2.py가 단일 출처에서 만든다. 손으로 고치지 않는다.
-- 근거: PYC-230 A(50,000원, 30일), CM-55 A, 12-4 A, 11-2 A, 7-6 B, PYC-231 A, PYC-234 A, PYC-237 A

SET NAMES utf8mb4;

-- PAYMENT_POLICY 정책값
{pol}

-- STATUS_HIST_TARGET 상태 이력 대상
{INS}""" + ',\n'.join(hist) + ';')
