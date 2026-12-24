"""AI 자율 쇼핑 대회: 네 고객의 기록을 비교 자료 하나로 모은다 (4번 세션). 성공은 고객의 말이 아니라 verify.py의 DB 판정
python3 contest.py <회차, 예 r11> [<저장소 밖 보관 폴더>]   runs/<회차>-*/ 를 읽어 contest.json과 contest.md를 만든다
python3 contest.py --test"""
import datetime, json, os, re, sys
PEOPLE = [('P1', 'S13'), ('P4', 'S14'), ('P5', 'S05'), ('P7', 'S06')]; REAL = ('claude-haiku-5-5', 'claude-sonnet-5-6')
NM = {'P1': '선물을 고르는 30대', 'P4': '키보드만 쓰는 고객', 'P5': '급한 모바일 고객', 'P7': '망설이는 고객'}
GOAL = {'S13': '20만 원 안의 액세서리 선물 사기', 'S14': '키보드만으로 30만 원 안에서 사기', 'S05': '휴대폰으로 70만 원 안에서 빨리 사기', 'S06': '결제를 한 번 취소했다가 다시 결제해 사기'}
RULE = '성공한 고객만 순위에 넣는다. 단계가 적은 차례, 같으면 걸린 시간이 짧은 차례. 과제가 서로 달라 모델이나 고객의 실력 순위는 아니다'
def route(steps):
    o = []
    for s in steps:
        if o and o[-1]['path'] == s['path']: o[-1]['steps'] += 1; o[-1]['elapsedMs'] += s['elapsedMs'] or 0
        else: o.append(dict(path=s['path'], steps=1, elapsedMs=s['elapsedMs'] or 0))
    return o
def build(no, got):
    """got = {시험 번호: (view.json, run.json) 또는 None}"""
    C = []
    for p, s in PEOPLE:
        run = f'{no}-{p}-{s}-1'; g = got.get(run)
        if not g: C.append(dict(testNo=run, personaCd=p, scenarioCd=s, goalNm=GOAL[s], started=False, success=None, rank=None, personaNm=NM[p])); continue
        v, r = g; c = v['customer']
        C.append(dict(c, goalNm=GOAL[s], started=True, success={'PASSED': True, None: None, 'UNDECIDED': None, 'ENVIRONMENT': None}.get(c['verdictCd'], False), rank=None, elapsedMs=r.get('ms'), route=route(v['steps']), steps=v['steps'], problems=[dict(kind=f['kind'], where=f['where'], note=f.get('evidence')) for f in r.get('findings') or []], commit=r['condition']['commit']))
    on = [c for c in C if c['started']]; models = sorted({c['modelNm'] for c in on}); commits = sorted({c['commit'] for c in on}); real = bool(on) and all(m in REAL for m in models)
    notes = []
    if len(models) > 1: notes.append('모델이 서로 다름: ' + ', '.join(models))
    if len(commits) > 1: notes.append('프로그램 버전이 서로 다름: ' + ', '.join(commits))
    if on and not real: notes.append('실제 AI의 기록이 아니라 순위를 매기지 않음')
    if len(on) < 4: notes.append(f'시작하지 않은 고객 {4 - len(on)}명')
    if real and len(models) == len(commits) == 1:
        done = sorted((c for c in on if c['success']), key=lambda c: (c['used']['steps'], c['elapsedMs']))
        for i, c in enumerate(done): c['rank'] = done[i - 1]['rank'] if i and (c['used']['steps'], c['elapsedMs']) == (done[i - 1]['used']['steps'], done[i - 1]['elapsedMs']) else i + 1
    ends = [c['finishedAt'] for c in on if c['finishedAt']]
    return dict(contestNo=no, recorded=True, openedAt=min((c['startedAt'] for c in on), default=None), closedAt=max(ends) if len(ends) == len(on) and ends else None, modelNm=models[0] if len(models) == 1 else None, fake=not real, commit=commits[0] if len(commits) == 1 else None, environmentNm='가상 고객 shop-vc', rankRule=RULE, notes=notes,
        total=dict(costUsd=round(sum(c['used']['costUsd'] for c in on), 6), inputTokens=sum(c['used']['inputTokens'] for c in on), outputTokens=sum(c['used']['outputTokens'] for c in on)), customers=C)
def md(d):
    o = [f"# AI 자율 쇼핑 대회 {d['contestNo']}", '', f"녹화한 결과입니다. 실행 {d['openedAt']} ~ {d['closedAt']}, 모델 {d['modelNm'] or '섞임'}{' (가짜 또는 대본)' if d['fake'] else ''}, 프로그램 {d['commit']}", '', d['rankRule'] + '.', *['- ' + n for n in d['notes']], '', '| 순위 | 고객 | 과제 | 결과 (DB로 확인) | 단계 | 시간 | 토큰 | 비용 | 찾은 문제 |', '|---|---|---|---|---:|---:|---:|---:|---|']
    for c in d['customers']:
        o.append(f"| {c['rank'] or '-'} | {c.get('personaNm') or c['personaCd']} | {c['goalNm']} | " + ('시작 안 함 | - | - | - | - | - |' if not c['started'] else f"{'성공' if c['success'] else '판정 안 됨' if c['success'] is None else '실패'}{': ' + c['verdictNote'] if c['verdictNote'] else ''} | {c['used']['steps']} | {(c['elapsedMs'] or 0) / 1000:.0f}초 | {c['used']['inputTokens'] + c['used']['outputTokens']:,} | ${c['used']['costUsd']:.4f} | {'; '.join(p['kind'] + ' ' + p['where'] for p in c['problems']) or '없음'} |"))
    return '\n'.join(o) + '\n'
def test():
    def one(p, s, steps, ms, ok='PASSED', model='claude-haiku-5-5', commit='aaa'): return f'r11-{p}-{s}-1', ({'customer': dict(testNo='x', personaCd=p, personaNm=p, scenarioCd=s, modelNm=model, verdictCd=ok, verdictNote=None, startedAt='2026-12-27T10:00:00', finishedAt='2026-12-27T10:05:00', used=dict(steps=steps, costUsd=0.01, inputTokens=10, outputTokens=1)), 'steps': [dict(path='/', elapsedMs=1), dict(path='/', elapsedMs=2), dict(path='/bag', elapsedMs=None)]}, dict(ms=ms, condition=dict(commit=commit), findings=[]))
    G = dict([one('P1', 'S13', 20, 5), one('P4', 'S14', 30, 5), one('P5', 'S05', 20, 4), one('P7', 'S06', 9, 1, 'MODEL_MISTAKE')]); d = build('r11', G); assert [c['rank'] for c in d['customers']] == [2, 3, 1, None] and not d['fake']; assert d['customers'][0]['route'][0] == dict(path='/', steps=2, elapsedMs=3); assert '실패' in md(d) and '2026-12-27T10:00:00' in md(d)
    F = dict(G); F.update([one('P5', 'S05', 20, 4, model='fake')]); d = build('r11', F); assert d['fake'] and all(c['rank'] is None for c in d['customers']) and len(d['notes']) == 2
    F = dict(G); F.update([one('P5', 'S05', 20, 4, commit='bbb')]); assert all(c['rank'] is None for c in build('r11', F)['customers'])
    F = dict(G); F.update([one('P5', 'S05', 20, 4, 'ENVIRONMENT')]); d = build('r11', F); assert d['customers'][2]['success'] is None and d['customers'][2]['rank'] is None
    del F['r11-P4-S14-1']; d = build('r11', F); assert not d['customers'][1]['started'] and '시작 안 함' in md(d); assert build('r11', {})['openedAt'] is None
    F = dict([one('P1', 'S13', 20, 5), one('P4', 'S14', 20, 5), one('P5', 'S05', 21, 4)]); assert [c['rank'] for c in build('r11', F)['customers']][:3] == [1, 1, 3]; print('대회 자료 자체 시험 통과')
if __name__ == '__main__':
    if sys.argv[1] == '--test': test(); sys.exit()
    no = sys.argv[1]; assert re.fullmatch(r'r\d{2}', no); D = os.environ.get('VC_DATA') or os.path.expanduser('~/OnlineStorePortfolio2-data/2026-12-24_ai_scenarios/vc'); L = lambda f: json.load(open(f, encoding='utf-8')); got = {}
    for p, s in PEOPLE:
        d = f'{D}/runs/{no}-{p}-{s}-1'
        if os.path.exists(d + '/view.json') and os.path.exists(d + '/run.json'): got[f'{no}-{p}-{s}-1'] = (L(d + '/view.json'), L(d + '/run.json'))
    r = build(no, got); out = sys.argv[2] if len(sys.argv) > 2 else os.path.expanduser('~/OnlineStorePortfolio2-data/2026-12-28_presentation/contest'); os.makedirs(out, exist_ok=True); f = f"{out}/{no}_{datetime.datetime.now():%Y%m%d-%H%M%S}"
    json.dump(r, open(f + '.json', 'w', encoding='utf-8'), ensure_ascii=False, indent=1); open(f + '.md', 'w', encoding='utf-8').write(md(r)); print(md(r), '\n저장:', f + '.json')
