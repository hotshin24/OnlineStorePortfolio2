"""가상 고객(#11-A)이 상한에 닿은 까닭을 단계 기록에서 가린다 (사용자 지시 2026-12-24: 상한 도달을 무조건 환경 오류로 보지 않는다).
모델에게 묻지 않고 코드가 정한다. 아래 기준 숫자는 [초안]이고 첫 실제 시험 뒤 고친다.
쓰는 법: python3 vc_limit_cause.py <runs/시험번호 폴더>   (steps.jsonl 한 줄 = 한 단계, run.json의 end·used)
단계의 칸: n, url, action, error, inputTokens, net[]. 있으면 더 정확함: screenHash(행동 전 화면), focus(키보드 초점), waitMs(모델 답을 기다린 시간), modelError
"""
import collections, json, os, sys
LIMITS = ('CALL_LIMIT', 'TOKEN_LIMIT', 'COST_LIMIT', 'TIMEOUT')
LOOP, FAILED, NEAR_END, WAIT, RETRY = .30, .25, .90, .50, .15
NAVIGATE = ('key:Tab', 'key:Shift+Tab', 'key:Arrow')           # 키보드 전용 고객이 여러 번 누르는 것이 정상인 행동
CAUSE = {'ENVIRONMENT': ('환경', '4번. 고친 뒤 회차를 올려 다시'), 'LOOP': ('반복 행동', '7번(지시문). 화면이 안 바뀌었으면 6번도 확인'),
         'CONTEXT': ('컨텍스트 관리 실패', '4번(화면 요약), 7번(목표 토큰)'), 'NORMAL': ('정상 소진', '없음. 과제가 길면 시나리오를 나눔')}

def classify(end, steps, used, keyboard=False):
    """→ None(상한이 아님) 또는 {cause, name, to, facts}. 위에서부터 먼저 맞는 것이 원인이고, 나머지 숫자는 facts에 함께 남긴다"""
    if end not in LIMITS: return None
    S = [s for s in steps if 'n' in s]; n = len(S); cap = 50 if keyboard else 40; target = 120_000 / cap
    seen, repeat, unchanged = collections.Counter(), 0, 0
    for i, s in enumerate(S):
        act = str(s.get('action')).split(' ')[0]
        if act.startswith(NAVIGATE) and 'focus' not in s: continue
        k = (s.get('url'), s.get('action'), s.get('value'), s.get('focus'), s.get('screenHash')); seen[k] += 1
        repeat += seen[k] >= 3                                  # 같은 화면에서 같은 행동을 세 번째 할 때부터
        if i + 1 < n and 'screenHash' in s and s['screenHash'] == S[i + 1].get('screenHash') and not act.startswith(NAVIGATE): unchanged += 1
    fail = sum(bool(s.get('error')) for s in S); inp = [s.get('inputTokens') or 0 for s in S]; avg = sum(inp) / max(n, 1)
    total = sum((s.get('ms') or 0) + (s.get('waitMs') or 0) for s in S); wait = sum(s.get('waitMs') or 0 for s in S)
    f = dict(steps=n, cap=cap, repeatedRate=round(repeat / max(n, 1), 2), failedRate=round(fail / max(n, 1), 2), unchangedScreens=unchanged,
             avgInput=round(avg), targetInput=round(target), maxInput=max(inp, default=0), firstInput=inp[0] if inp else 0, lastInput=inp[-1] if inp else 0,
             retries=used.get('retries', 0), modelWaitRate=round(wait / total, 2) if total else None, estimated=bool(used.get('estimated')))
    late = n >= NEAR_END * cap
    if n == 0 or (S and S[-1].get('modelError')) or f['retries'] > RETRY * cap or (end == 'TIMEOUT' and (f['modelWaitRate'] or 0) > WAIT): c = 'ENVIRONMENT'
    elif f['repeatedRate'] >= LOOP or f['failedRate'] >= FAILED: c = 'LOOP'
    elif end in ('TOKEN_LIMIT', 'COST_LIMIT') and not late: c = 'CONTEXT'    # 단계가 남았는데 토큰이 먼저 닿음 = 한 단계가 목표보다 큼
    else: c = 'NORMAL'
    return dict(cause=c, name=CAUSE[c][0], to=CAUSE[c][1], facts=f)

def selftest():
    go = lambda k, tok, **x: [dict(n=i + 1, url=f'/p{i}', action=f'a{i} link', inputTokens=tok, ms=2000, **{a: b(i) if callable(b) else b for a, b in x.items()}) for i in range(k)]
    same = lambda k, tok: [dict(s, url='/bag', action='a1 button') for s in go(k, tok)]; u = {}
    T = [('NORMAL', 'CALL_LIMIT', go(40, 2500), u, False), ('LOOP', 'CALL_LIMIT', same(40, 2500), u, False), ('LOOP', 'TOKEN_LIMIT', same(12, 9000), u, False),
         ('CONTEXT', 'TOKEN_LIMIT', go(11, 11000), u, False), ('NORMAL', 'TOKEN_LIMIT', go(37, 3200), dict(estimated=True), False),
         ('LOOP', 'CALL_LIMIT', go(40, 2500, error=lambda i: 'x' if i % 3 == 0 else None), u, False), ('ENVIRONMENT', 'TIMEOUT', go(15, 2500, waitMs=30000), u, False),
         ('NORMAL', 'TIMEOUT', go(30, 2500, waitMs=1500), u, False), ('ENVIRONMENT', 'TIMEOUT', go(5, 2500)[:-1] + [dict(go(5, 2500)[-1], modelError='TIMEOUT')], u, False),
         ('ENVIRONMENT', 'CALL_LIMIT', go(32, 2500), dict(retries=8), False), ('ENVIRONMENT', 'TIMEOUT', [], u, False),
         ('NORMAL', 'CALL_LIMIT', [dict(s, url='/', action='key:Tab press Tab') for s in go(50, 2000)], u, True),
         ('LOOP', 'CALL_LIMIT', [dict(s, url='/', action='key:Tab press Tab', focus=f'f{i % 4}') for i, s in enumerate(go(50, 2000))], u, True)]
    for want, end, steps, used, kb in T:
        got = classify(end, steps, used, kb); assert got['cause'] == want, (want, end, got)
    assert classify('done', go(5, 100), u) is None and classify('give_up', go(5, 100), u) is None
    print('상한 원인 가리기 자체 시험', len(T) + 2, '개 통과')

if __name__ == '__main__':
    if len(sys.argv) < 2: selftest(); sys.exit()
    d = sys.argv[1]; r = json.load(open(os.path.join(d, 'run.json'), encoding='utf-8')); s = [json.loads(l) for l in open(os.path.join(d, 'steps.jsonl'), encoding='utf-8') if l.strip()]
    print(json.dumps(classify(r.get('end'), s, r.get('used') or {}, bool(r.get('keyboard'))), ensure_ascii=False, indent=1))
