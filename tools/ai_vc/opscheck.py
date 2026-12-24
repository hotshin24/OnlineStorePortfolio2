"""관제센터 무결성 탭의 값과 DB를 비교한다. 화면이 읽는 API(/api/admin/ops/integrity)를 부르고, 같은 값을 DB에서 따로 구한다 (격리 DB shop-vc)
python3 opscheck.py run <결과.json> | --test
도메인 색의 이름과 화면 글자는 보지 않는다. 화면이 이 값을 그대로 그리는지는 사람이 본다"""
import json, os, subprocess, sys, time
from toolcheck import H, VC, jobrules, query, seen
RUN = "SELECT r.BATCH_RUN_ID AS id, j.JOB_CD AS job, r.BATCH_RUN_STATUS_CD AS st, r.STARTED_AT >= NOW() - INTERVAL 20 HOUR AS fresh, JSON_EXTRACT(r.RESULT_SUMMARY_JSON, '$.checks') AS js FROM SYS_BATCH_RUN r JOIN SYS_BATCH_JOB j ON j.BATCH_JOB_ID = r.BATCH_JOB_ID"
EXC = "SELECT STOCK_EXCEPTION_TYPE_CD AS t, STOCK_EXCEPTION_STATUS_CD AS s, COUNT(*) AS n FROM INV_STOCK_EXCEPTION GROUP BY 1, 2"
REC = "SELECT RECONCILIATION_RUN_ID AS id, RECONCILIATION_TYPE_CD AS t, RECONCILIATION_TARGET_CD AS g, RECONCILIATION_RUN_STATUS_CD AS s, ACTUAL_COMPARISON_CNT AS c, DIFFERENCE_CNT AS d, NEW_EXCEPTION_CNT AS n FROM INV_RECONCILIATION_RUN WHERE RECONCILIATION_RUN_STATUS_CD <> 'RUNNING'"
def want(runs, J, missing=(), known=0):
    """규칙마다 (작업, 규칙) → (상태, 위반 수). 위반이 있으면 결함, 마지막 실행에서 끝까지 보아 0이면 정상, 나머지는 미검증. 마지막 실행이 못 본 규칙은 그 앞 성공의 수를 함께 보인다"""
    assert known == 0, '정상 예외가 생겼다. 이 비교에 더해야 한다'
    out, jobs = {}, {}
    for job in [j for j in J if j != '재고 예외']:
        L = sorted((r for r in runs if r['job'] == job), key=lambda r: -int(r['id'])); done = [r for r in L if r['st'] not in ('RUNNING', 'SKIPPED')]; last = done[0] if done else None; ok = next((r for r in done if r['st'] == 'SUCCEEDED'), None)
        assert all(r['fresh'] == '1' for r in (last, ok) if r), '20시간이 지난 실행이 있어 "오래됨"을 따로 셈해야 한다'
        jobs[job] = (last and int(last['id']), last and last['st'], any(r['st'] == 'RUNNING' for r in L)); f = {}
        for r, new in ((ok, 0), (last, 1)):
            if not r: continue
            mine = {}
            for x in json.loads(r['js'] or 'null') or []: mine.setdefault(x['rule'], []).append(x)
            for rule, xs in mine.items():
                n = None if any(not isinstance(x.get('violations'), int) for x in xs) else sum(x['violations'] for x in xs); good = all(map(seen, xs))
                if rule in f and not good and not n: f[rule] = (f[rule][0], False)
                else: f[rule] = (n, bool(good and (new or r is last)))
        for rule in J[job] | set(f): n, good = f.get(rule, (None, False)); out[job, rule] = ('DEFECT' if n else 'NORMAL' if good else 'UNVERIFIED', n)
    for d, rule in missing:
        if rule not in {k[1] for k in out}: out[None, rule] = ('UNVERIFIED', None)
    return out, jobs
def compare(v, runs, exc, rec, J, missing, known=0):
    bad = []; W, jobs = want(runs, J, missing, known); G = {(r['jobCd'], r['ruleCd']): (r['status'], r['violations']) for d in v['domains'] for r in d['rules']}
    for k in sorted(set(W) | set(G), key=str):
        if W.get(k) != G.get(k): bad.append(f'규칙 {k}: DB {W.get(k)} / 관제 {G.get(k)}')
    g = {j['jobCd']: (j['lastRunId'], j['lastStatus'], bool(j['running'])) for j in v['jobs']}
    if g != jobs: bad.append(f'작업: DB에만 {set(jobs.items()) - set(g.items())} / 관제에만 {set(g.items()) - set(jobs.items())}')
    e, ge = {(x['t'], x['s'], int(x['n'])) for x in exc}, {(x['typeCd'], x['statusCd'], x['cnt']) for x in v['stockExceptions']}
    if e != ge: bad.append(f'재고 예외: DB에만 {e - ge} / 관제에만 {ge - e}')
    top = {}
    for x in rec:
        if int(x['id']) > int(top.get((x['t'], x['g']), dict(id=0))['id']): top[x['t'], x['g']] = x
    a, b = {(*k, x['s'], int(x['c']), int(x['d']), int(x['n'])) for k, x in top.items()}, {(x['typeCd'], x['targetCd'], x['status'], x['comparedCnt'], x['differenceCnt'], x['newExceptionCnt']) for x in v['recons'] if x.get('status')}
    if a != b: bad.append(f'재고 대사: DB에만 {a - b} / 관제에만 {b - a}')
    opened = sum(int(x['n']) for x in exc if x['s'] == 'CHECKING')
    for d in v['domains']:
        n = lambda s: sum(r['status'] == s for r in d['rules']); c = (d['defectCnt'], d['normalCnt'], d['knownExceptionCnt'], d['unverifiedCnt'] + d['notBuiltCnt']); w = (n('DEFECT'), n('NORMAL'), n('KNOWN_EXCEPTION'), n('UNVERIFIED'))
        if c != w: bad.append(f"{d['domain']} 합계: 줄에서 센 것 {w} / 관제 {c}")
        if d['domain'] == 'STOCK' and d['openExceptionCnt'] != opened: bad.append(f"확인 중 재고 예외: DB {opened} / 관제 {d['openExceptionCnt']}")
        if d['status'] == 'NORMAL' and (w[0] or w[3] or d['domain'] == 'STOCK' and opened): bad.append(f"{d['domain']}: 결함이나 미검증이 있는데 정상으로 보임 {w}")
    return bad, W
def tsv(name): return [l.split('\t') for l in open(f'{VC}/src/backend/src/main/resources/ops/{name}', encoding='utf-8').read().splitlines() if l.strip() and not l.startswith('#')][1:]
def run(out):
    js = 'import path from "node:path"; const { admin } = await import(process.argv[1] + "/api.mjs"); const a = await admin(process.argv[2] + "/out/admin.json"); process.stdout.write(JSON.stringify(await a.call("GET", "/api/admin/ops/integrity")));'
    for i in range(4):   # 관제는 값을 잠시 붙잡아 둔다. 읽은 때가 비교를 시작한 뒤인 값만 쓴다
        t0 = query('SELECT DATE_FORMAT(NOW(), "%Y-%m-%dT%H:%i:%s") AS t')[0]['t'] if i == 0 else t0; time.sleep(35 if i else 0)
        r = json.loads(subprocess.run(['node', '--input-type=module', '-e', js, H, VC], capture_output=True, text=True, check=True).stdout)
        if r['value'] and not r['stale'] and r['readAt'] >= t0: break
    else: sys.exit('관제의 새 값을 받지 못함')
    json.dump(r, open(out, 'w', encoding='utf-8'), ensure_ascii=False); bad, W = compare(r['value'], query(RUN), query(EXC), query(REC), jobrules(), [x[:2] for x in tsv('missing_rules.tsv')], len(tsv('known_exceptions.tsv')))
    n = {s: sum(w[0] == s for w in W.values()) for s in ('DEFECT', 'NORMAL', 'UNVERIFIED')}
    for b in bad: print('다름', b[:400])
    print(f"관제와 DB {'다름 ' + str(len(bad)) + '곳' if bad else '같음'}: 규칙 {len(W)}개 (결함 {n['DEFECT']}, 정상 {n['NORMAL']}, 미검증 {n['UNVERIFIED']})"); return 1 if bad else 0
def test():
    J = {'INV_RECON': {'A', 'B', 'C'}, '재고 예외': {'Z'}}; r = lambda i, st, *c: dict(id=str(i), job='INV_RECON', st=st, fresh='1', js=json.dumps([dict(rule=x, violations=n) for x, n in c]) if c else None)
    W, jobs = want([r(1, 'SUCCEEDED', ('A', 0), ('B', 2), ('C', 0)), r(2, 'FAILED', ('A', 0)), r(3, 'SKIPPED'), r(4, 'RUNNING')], J, [('STOCK', 'M')])
    assert W == {('INV_RECON', 'A'): ('NORMAL', 0), ('INV_RECON', 'B'): ('DEFECT', 2), ('INV_RECON', 'C'): ('UNVERIFIED', 0), (None, 'M'): ('UNVERIFIED', None)} and jobs == {'INV_RECON': (2, 'FAILED', True)}, W
    assert want([], J)[0]['INV_RECON', 'A'] == ('UNVERIFIED', None)
    rows = [dict(jobCd=k[0], ruleCd=k[1], status=s, violations=n) for k, (s, n) in W.items()]; d = dict(domain='STOCK', status='DEFECT', rules=rows, defectCnt=1, normalCnt=1, knownExceptionCnt=0, unverifiedCnt=1, notBuiltCnt=1, openExceptionCnt=2)
    v = dict(domains=[d], jobs=[dict(jobCd='INV_RECON', lastRunId=2, lastStatus='FAILED', running=1)], stockExceptions=[dict(typeCd='X', statusCd='CHECKING', cnt=2)], recons=[dict(typeCd='T', targetCd='G', status='COMPLETED', comparedCnt=5, differenceCnt=1, newExceptionCnt=0)])
    A = ([r(1, 'SUCCEEDED', ('A', 0), ('B', 2), ('C', 0)), r(2, 'FAILED', ('A', 0)), r(4, 'RUNNING')], [dict(t='X', s='CHECKING', n='2')], [dict(id='9', t='T', g='G', s='COMPLETED', c='5', d='1', n='0'), dict(id='3', t='T', g='G', s='FAILED', c='0', d='0', n='0')], J, [('STOCK', 'M')])
    assert compare(v, *A)[0] == [], compare(v, *A)[0]
    for part in (dict(domains=[dict(d, status='NORMAL')]), dict(domains=[dict(d, openExceptionCnt=0)]), dict(domains=[dict(d, defectCnt=0)]), dict(domains=[dict(d, rules=rows[1:])]), dict(jobs=[]), dict(stockExceptions=[]), dict(recons=[])): assert compare(dict(v, **part), *A)[0], part
    print('관제 비교 자체 시험 통과')
if __name__ == '__main__': test() if sys.argv[1] == '--test' else sys.exit(run(sys.argv[2]))
