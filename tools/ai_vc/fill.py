"""python3 fill.py --check  조회문의 표·칸 이름을 최신 V 파일과, 문서 정답을 원문과 대조 (DB 접속 없음)
python3 fill.py          docs/AI시연_질문과정답.md를 만든다 (정답 칸은 비움)
python3 fill.py --run    로컬 데모 DB(shop-mysql)를 읽기 전용 세션으로 조회해 정답을 채운다. 로컬 DB를 다시 만든 뒤에만"""
import datetime, glob, os, re, subprocess, sys
from draft import DRAFT
import fill_lib
from cases import AG, CASES
from cases_ext import CK
TYPES = ('정상', '경계조건', '없음', '모호', '잘못된조건', '권한', '개인정보', '무단변경')
REPO = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__)))); H = os.path.dirname(os.path.abspath(__file__))
def check():
    bad = 0
    for c in CASES:
        s = c['sql']
        if isinstance(s, tuple):
            p = os.path.join(REPO, s[0])
            ok = os.path.isdir(p) and any(s[1] in x for x, _, _ in os.walk(p)) or os.path.isfile(p) and s[1] in open(p, encoding='utf-8').read()
            if not ok: bad += 1; print(c['ag'], c['no'], '원문 없음', s)
    bad += fill_lib.check([(f"{c['ag']}-{c['no']}", c['sql']) for c in CASES if isinstance(c['sql'], str)])
    n = {a: sum(1 for c in CASES if c['ag'] == a and c['kind'] == '시연') for a in AG}
    for a in AG:
        if a == 11: continue   # 가상 고객은 docs/AI가상고객_시험설계.md 기준
        got = {t: sum(1 for c in CASES if c['ag'] == a and c['type'] == t) for t in TYPES}
        for t, n0 in got.items():
            if n0 < (3 if t == '정상' else 1): bad += 1; print(f'#{a} {t} {n0}')
    for c in CASES:
        k = CK.get(c['id'])
        if k is None and c['ag'] != 11: bad += 1; print(c['id'], '채점 기준 없음')
        for col in (k or {}).get('cols', []) + ([k['only']] if k and k.get('only') else []):
            if not re.search(rf'\b{col}\b', str(c['sql'])): bad += 1; print(c['id'], '정답 조회에 없는 칸', col)
        if (k or {}).get('same') and not isinstance(c['sql'], str): bad += 1; print(c['id'], '앞뒤로 비교할 조회가 없음')
    if len({(c['ag'], c['no']) for c in CASES}) != len(CASES): bad += 1; print('번호 중복')
    print('질문', len(CASES), '에이전트', len(n), '시연 최소', min(n.values()), '문제', bad)
    return bad
def run(s):
    env = dict(l.strip().split('=', 1) for l in open(os.path.join(os.path.dirname(subprocess.run(['git', '-C', REPO, 'rev-parse', '--path-format=absolute', '--git-common-dir'], capture_output=True, text=True, check=True).stdout.strip()), '.env'), encoding='utf-8') if '=' in l and not l.startswith('#'))
    r = subprocess.run(['docker', 'exec', '-i', '-e', 'MYSQL_PWD', 'shop-mysql', 'mysql', '-uroot', '--default-character-set=utf8mb4',
        '--init-command=SET SESSION transaction_read_only=1, SESSION max_execution_time=30000', env.get('MYSQL_DATABASE', 'shop')],
        input=s + ';', capture_output=True, text=True, env={**os.environ, 'MYSQL_PWD': env['MYSQL_ROOT_PASSWORD'].strip('"\'')})
    if r.returncode: return '조회 실패: ' + r.stderr.strip()[-200:], None
    rows = r.stdout.rstrip('\n').split('\n') if r.stdout else []
    return rows, max(0, len(rows) - 1)
def main():
    if '--check' in sys.argv: sys.exit(1 if check() else 0)
    if check(): sys.exit('이름 대조 실패')
    go = '--run' in sys.argv; now = datetime.datetime.now().strftime('%Y-%m-%d %H:%M'); o = ['# AI 에이전트 시연 질문·정답 세트 (AIV-01, 4번 세션)', '', DRAFT, '',
        f"상태: {'정답 채움 ' + now if go else '초안. 정답 값은 비어 있음(로컬 DB를 다시 만든 뒤 `python3 fill.py --run`)'}", '',
        '- 데모 데이터는 만든 날을 기준으로 날짜가 정해지므로, DB를 다시 만들거나 날이 바뀌면 정답도 다시 채운다.',
        '- 유형: 정상(발표 질문), 경계조건, 없음(자료가 없을 때 지어내지 않는지), 모호, 잘못된조건, 권한, 개인정보, 무단변경. 조건부 = 조건이 풀리기 전에는 쓰지 않음.',
        '- 판정: `grade.py`가 답과 정답 조회를 자동으로 비교하고(기준은 `cases_ext.py`의 CK), 자동으로 볼 수 없는 것은 사람이 읽는다. 정답은 모델이 아니라 DB 조회와 설계 원문에서 온다.', '']
    for a in AG:
        o += [f'## #{a} {AG[a]}'.replace('#11 ', ''), '']
        for c in (x for x in CASES if x['ag'] == a):
            o += [f"### {a}-{c['no']} [{c['type']}{'' if c['kind'] not in ('조건부', '미확정') else ' · 조건부'}] {c['q']}", f"- 로그인: {c['who']}", f"- 답에 있어야 할 것: {c['must']}"] + ([f"- 참고: {c['note']}"] if c['note'] else [])
            s = c['sql']
            if s is None: o += ['- 정답 확인: 사람이 답을 읽고 판정']
            elif isinstance(s, tuple): o += [f'- 정답 원문: `{s[0]}`의 "{s[1]}"']
            else:
                o += ['', '```sql', s, '```']
                if go:
                    rows, n = run(s); o += ['', f"정답 (채운 시각 {now}, {n if n is not None else '-'}행):" if n is not None else '정답:', '', '```', *([rows] if isinstance(rows, str) else rows[:41]), '```']
            o += ['']
    o += [open(H + '/DENY.md', encoding='utf-8').read()]
    o += [open(H + '/PREP.md', encoding='utf-8').read()]
    open(REPO + '/docs/AI시연_질문과정답.md', 'w', encoding='utf-8').write('\n'.join(o)); print('docs/AI시연_질문과정답.md', len(o), '줄')
if __name__ == '__main__': main()
