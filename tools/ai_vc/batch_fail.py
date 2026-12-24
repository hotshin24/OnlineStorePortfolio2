"""끝까지 돌지 못한 매일 검증 5줄을 격리 DB에 넣었다 지운다 (STB-61의 실제 DB 확인). 새로 만든 DB에는 실패·중단 실행이 없어 0 = 0이 되기 때문이다
python3 batch_fail.py put | drop | --test
**시험을 위해 만든 줄이고 실제로 일어난 실패가 아니다.** 실행 서버 이름 vc-made로 구분한다. 넣기 전에 guard.sh로 shop-vc인지 확인한다"""
import json, os, subprocess, sys
from toolcheck import H, jobrules, counts
JOBS = [('PRD_DAILY_CHECK', 'FAILED', 1), ('ORD_DAILY_CHECK', 'ABORTED', None), ('PAY_DAILY_CHECK', 'PARTIALLY_FAILED', 3), ('SYS_DAILY_CHECK', 'SKIPPED', None), ('DLV_DAILY_CHECK', 'RUNNING', 0)]
def sql(J):
    o = []
    for job, st, n in JOBS:
        rules = sorted(J[job]); js = None if n is None else json.dumps(dict(checks=[dict(rule=r, violations=0) for r in rules[:n]]))
        q = 'NULL' if js is None else "'" + js + "'"; end = 'NULL' if st == 'RUNNING' else 'NOW(6)'; t, f = (len(rules), 1) if st in ('FAILED', 'PARTIALLY_FAILED') else (0, 0)
        o.append(f"INSERT INTO SYS_BATCH_RUN (BATCH_JOB_ID, BATCH_RUN_STATUS_CD, ENDED_AT, EXECUTION_TRIGGER_CD, TARGET_CNT, SUCCESS_CNT, FAILURE_CNT, ERROR_SUMMARY_CN, RESULT_SUMMARY_JSON, EXECUTION_SERVER_NM, CREATED_BY_TYPE_CD, CREATED_BY) SELECT j.BATCH_JOB_ID, '{st}', {end}, 'SCHEDULED', {t}, {n or 0}, {f}, {repr('made for test') if f or st == 'ABORTED' else 'NULL'}, {q}, 'vc-made', 'SYSTEM', 'vc' FROM SYS_BATCH_JOB j WHERE j.JOB_CD = '{job}';")
    return o
def run(s):
    subprocess.run(['bash', H + '/guard.sh'], check=True, stdout=subprocess.DEVNULL)
    r = subprocess.run(['docker', 'exec', '-i', '-e', 'MYSQL_PWD=e2e-root', 'shop-vc', 'mysql', '-uroot', '-N', '--default-character-set=utf8mb4', 'shop'], input=s, capture_output=True, text=True); sys.exit(r.stderr[-400:]) if r.returncode else None; return r.stdout.strip()
def test():
    J = jobrules(H + '/../../backend/src/main/resources/ai/rule_guide.tsv'); S = sql(J); assert len(S) == 5 and all(J[j] for j, *_ in JOBS)
    assert len(J['PAY_DAILY_CHECK']) > 3 and len(J['PRD_DAILY_CHECK']) > 1; print('실패 실행 만들기 자체 시험 통과')
if __name__ == '__main__':
    a = sys.argv[1]
    if a == '--test': test()
    elif a == 'put': print('넣음', run('START TRANSACTION;' + '\n'.join(sql(jobrules())) + "COMMIT; SELECT COUNT(*) FROM SYS_BATCH_RUN WHERE EXECUTION_SERVER_NM = 'vc-made';"))
    elif a == 'drop': print('남은 줄', run("DELETE FROM SYS_BATCH_RUN WHERE EXECUTION_SERVER_NM = 'vc-made'; SELECT COUNT(*) FROM SYS_BATCH_RUN WHERE EXECUTION_SERVER_NM = 'vc-made';"))
    else: sys.exit(2)
