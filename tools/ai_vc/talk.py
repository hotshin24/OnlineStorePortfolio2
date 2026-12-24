"""발표에 넣을 토막을 실제 결과로 고른다 (4번 세션). 결과가 없거나 틀렸으면 완료로 말하지 못하게 한다
python3 talk.py            지금 넣을 수 있는 토막, 말할 수 있는 말, 시간, 모자란 것
python3 talk.py --test
13번·14번이 주는 것: docs/아키텍처고도화/시험결과_13번.jsonl, 시험결과_14번.jsonl. 한 줄에 결과 하나:
{"block":"RACE","result":"PASS|FAIL","commit":"8자 이상","at":"2026-12-26 10:00","env":"격리 DB shop-chaos, 맥북 한 대","model":"없음|가짜|모델 이름","accelerated":false,"runs":3,"values":{...},"evidence":"파일 이름","note":""}
accelerated: 시각을 앞당기는 등 실제보다 빨리 돌린 시험이면 true. 그런 결과와 이 칸이 없는 결과는 실제 시간의 결과로 쓰지 않는다 (13번 관제 화면과 같은 뜻)"""
import glob, json, os, re, sys
from board import APP, SVC, TSV, done, read
D = os.path.join(os.path.dirname(os.path.abspath(__file__)), '../../docs/아키텍처고도화')
# 토막: (이름, 초, 맡은 곳, 값마다의 통과 조건). 조건은 계획서 6장·7장의 것이고 여기서 새로 정하지 않는다. 26일 정오에 기준이 바뀌면 계획서를 따라 고친다
Z, ONE = (lambda v: v == 0), (lambda v: v == 1)
# RESTART의 7분은 서버를 끈 때부터이고, 재기 전에 정했다(작업판 4장: 만료 5분 + 정리 1분 + 여유 1분). 결과를 보고 바꾸지 않는다
SYS = {
 'OPS_AI': ('AI 에이전트 실행 관제', 60, '13번', dict(callsMatchDb=lambda v: v is True, noPermissionStatus=lambda v: v == 403, bodyExposed=Z)),
 'OPS_SYSTEM': ('실시간 서버·DB 모니터링', 45, '13번', dict(requestsMatch=lambda v: v is True, noPermissionStatus=lambda v: v == 403, publicActuator=Z, p95IncreasePct=lambda v: v <= 5)),
 'INTEGRITY': ('무결성 관제', 45, '13번', dict(unverifiedShownAsNormal=Z, noPermissionStatus=lambda v: v == 403)),
 'RACE': ('동시 주문과 재고', 75, '14번', dict(buyers=lambda v: v == 50, sold=ONE, stockNegative=Z, duplicateOrders=Z, duplicatePayments=Z)),
 'DEADLOCK': ('교착을 고치기 전과 후 (그림)', 30, '14번', dict(deadlocksBefore=lambda v: v >= 1, deadlocksAfter=Z, errors500After=Z, brokenRules=Z)),   # 고치기 전에 재현되지 않았으면 0이 됐다고 말할 수 없다
 'MODEL_DOWN': ('외부 모델 장애와 업무 격리', 90, '14번', dict(orderSuccessPct=lambda v: v == 100, p95Ratio=lambda v: v <= 1.2, unclosedRuns=Z, doubleCost=Z)),
 'RESTART': ('서버 재시작과 실행 기록 복구', 60, '14번', dict(kills=lambda v: v >= 1, closedWithinMin=lambda v: v <= 7, openCommitments=Z, duplicatePayments=Z, missingReservations=Z)),
}
# 말이 한 걸음만 커져도 틀리는 토막은 할 말과 하지 않을 말을 정해 둔다. 숫자는 결과 줄에서 채운다
SAY = {'DEADLOCK': ('"같은 회원이 동시에 넣은 주문 {sameMemberOrders:,}건, 같은 조건에서 교착이 {deadlocksBefore:,}건에서 {deadlocksAfter}건이 됐습니다. 일부러 만든 극단 조건입니다." 하지 않을 말: 운영에서 주문의 절반이 실패했다, 운영 처리량, 지금 코드로 다시 쟀다', ('sameMemberOrders',))}
AI = [('상품 찾기', 90), ('음성 쇼핑·주문', 150), ('운영 회의실', 120), ('AI 자율 쇼핑 대회', 135)]; BASE = 240
def check(r):
    """한 줄의 모자란 것. 빈 목록이면 통과로 쓸 수 있음"""
    if r.get('block') not in SYS: return [f"모르는 토막 {r.get('block')}"]
    bad = [f'{k} 없음' for k in ('commit', 'at', 'env', 'model', 'runs', 'evidence') if not r.get(k)]; v = r.get('values') or {}
    if not re.fullmatch(r'[0-9a-f]{8,40}', str(r.get('commit', ''))): bad.append('커밋 형식')
    for k, ok in SYS[r['block']][3].items():
        if k not in v: bad.append(f'{k} 값 없음')
        else:
            try: ok(v[k]) or bad.append(f'{k} = {v[k]} (기준에 못 미침)')
            except TypeError: bad.append(f'{k} = {v[k]} (숫자가 아님)')
    bad += [f'{k} 값 없음 (발표할 말에 씀)' for k in SAY.get(r['block'], ('', ()))[1] if not isinstance(v.get(k), int)]
    if r.get('result') != 'PASS': bad.append(f"결과 {r.get('result')}")
    if r.get('accelerated') is not False: bad.append('시각을 앞당겨 돌린 결과라 실제 시간의 통과가 아님' if r.get('accelerated') is True else 'accelerated 없음')
    return bad
def load(): return [json.loads(l) for f in sorted(glob.glob(D + '/시험결과_1[34]번.jsonl')) for l in open(f, encoding='utf-8') if l.strip()]
def pick(R, rows, apps, head=None):
    """→ [(이름, 초, 말할 수 있는 말, 까닭)]"""
    o = []
    for k, (n, s, who, _) in SYS.items():
        B = [x for x in reversed(R) if x.get('block') == k]; r = next((x for x in B if x.get('accelerated') is False), B[0] if B else None)   # 앞당긴 결과가 뒤에 와도 실제 시간의 마지막 결과를 쓴다
       
        if not r: o.append((n, 0, '뺌', f'{who} 결과 없음')); continue
        b = check(r); o.append((n, 0, '뺌. "하지 않음" 또는 "기준에 못 미침"으로만 말함', '; '.join(b)) if b else (n, s, f"\"{r['at']}, {r['env']}, 모델 {r['model']}, {r['runs']}번\"과 함께 " + (SAY[k][0].format(**r['values']) if k in SAY else '결과를 말함'), '' if not head or head.startswith(r['commit'][:8]) else f"발표 커밋과 다름({r['commit'][:8]}). 다시 재거나 그때의 커밋을 밝힘"))
    for n, s in AI:
        ok, lack = done(rows, apps, n); m = any(r['서비스'] == n and r['구분'] == 'MODEL' for r in rows); a = '사용자 승인' not in lack
        o.append((n, s, '완료라고 말함', '') if ok else (n, s, '"검증 전"이라고 밝히고 보임', '모자란 것: ' + ', '.join(lack)) if a and m else (n, 0, '뺌', '모자란 것: ' + ', '.join(lack)))
    return o
def test():
    good = dict(DEADLOCK=dict(deadlocksBefore=5, deadlocksAfter=0, errors500After=0, brokenRules=0, sameMemberOrders=1200), RACE=dict(buyers=50, sold=1, stockNegative=0, duplicateOrders=0, duplicatePayments=0), RESTART=dict(kills=3, closedWithinMin=4, openCommitments=0, duplicatePayments=0, missingReservations=0), MODEL_DOWN=dict(orderSuccessPct=100, p95Ratio=1.1, unclosedRuns=0, doubleCost=0), OPS_AI=dict(callsMatchDb=True, noPermissionStatus=403, bodyExposed=0), OPS_SYSTEM=dict(requestsMatch=True, noPermissionStatus=403, publicActuator=0, p95IncreasePct=3), INTEGRITY=dict(unverifiedShownAsNormal=0, noPermissionStatus=403))
    L = lambda k, **v: dict(block=k, result='PASS', commit='abcdef12', at='t', env='e', model='없음', accelerated=False, runs=3, evidence='f', values={**good[k], **v}); assert all(check(L(k)) == [] for k in SYS) and set(good) == set(SYS)
    assert check(L('RACE', sold=2)) and check(L('RACE', stockNegative=1)) and check(L('RESTART', closedWithinMin=8)) and not check(L('RESTART', closedWithinMin=7)) and check(L('MODEL_DOWN', orderSuccessPct=99)) and check(dict(L('RACE'), result='FAIL')) and check(dict(L('RACE'), commit='')) and check(dict(L('RACE'), values={})) and check(dict(L('OPS_AI'), block='X')) and check(L('RACE', sold='1건'))
    p = {x[0]: x for x in pick([L('RACE')], [], [], 'abcdef1234')}; assert p['동시 주문과 재고'][1] == 75 and not p['동시 주문과 재고'][3] and p['무결성 관제'][1] == 0 and p['운영 회의실'][2] == '뺌'; assert pick([L('RACE')], [], [], 'ffffffff00')[3][3]; 
    fast, bare = dict(L('RESTART'), accelerated=True), L('RESTART'); del bare['accelerated']; assert check(fast) and check(bare) and not check(L('RESTART'))
    q = lambda R: {x[0]: x for x in pick(R, [], [])}['서버 재시작과 실행 기록 복구']; assert q([fast])[1] == 0 and '앞당겨' in q([fast])[3] and q([L('RESTART'), fast])[1] == 60 and q([L('RESTART', kills=0), fast])[1] == 0
    assert check(L('DEADLOCK', deadlocksBefore=0)) and check(L('DEADLOCK', deadlocksAfter=1)) and check(L('DEADLOCK', errors500After=1)) and check(L('DEADLOCK', brokenRules=1)) and check(L('DEADLOCK', sameMemberOrders=None))
    d = {x[0]: x for x in pick([L('DEADLOCK')], [], [], 'ffffffff00')}['교착을 고치기 전과 후 (그림)']; assert d[1] == 30 and '1,200건' in d[2] and '5건에서 0건' in d[2] and '극단 조건' in d[2] and '발표 커밋과 다름' in d[3]; print('발표 고르기 자체 시험 통과')
if __name__ == '__main__':
    if '--test' in sys.argv: test(); sys.exit()
    import subprocess; h = subprocess.run(['git', '-C', D, 'rev-parse', 'HEAD'], capture_output=True, text=True).stdout.strip(); P = pick(load(), read(TSV), read(APP), h); t = BASE + sum(x[1] for x in P)
    print('공통 | 4분 | 늘 넣음'); [print(f"{n} | {f'{s // 60}분 {s % 60}초' if s else '-'} | {say}{' | ' + why if why else ''}") for n, s, say, why in P]; print(f'합계 {t // 60}분 {t % 60}초'); print('완료라고 말할 수 있는 서비스:', ', '.join(s for s in SVC if done(read(TSV), read(APP), s)[0]) or '없음')
