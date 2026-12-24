"""python3 fill.py --check  조회문의 표·칸 이름을 최신 V 파일과, 문서 정답을 원문과 대조 (DB 접속 없음)
python3 fill.py          docs/AI시연_질문과정답.md를 만든다 (정답 칸은 비움)
python3 fill.py --run    로컬 데모 DB(shop-mysql)를 읽기 전용 세션으로 조회해 정답을 채운다. 로컬 DB를 다시 만든 뒤에만"""
import datetime, glob, os, re, subprocess, sys
import fill_lib
from cases import AG, CASES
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
    print('질문', len(CASES), '에이전트', len(n), '시연 최소', min(n.values()), '문제', bad)
    for a in AG:
        if a == 11: continue   # 가상 고객은 docs/AI가상고객_시험설계.md 기준
        for kind, need in (('시연', 3), ('경계', 1), ('없음', 1)):
            got = sum(1 for c in CASES if c['ag'] == a and c['kind'] == kind)
            if got < need: bad += 1; print(f'#{a} {kind} {got}/{need}')
    if len({(c['ag'], c['no']) for c in CASES}) != len(CASES): bad += 1; print('번호 중복')
    return bad
def run(s):
    env = dict(l.strip().split('=', 1) for l in open(REPO + '/.env', encoding='utf-8') if '=' in l and not l.startswith('#'))
    r = subprocess.run(['docker', 'exec', '-i', '-e', 'MYSQL_PWD', 'shop-mysql', 'mysql', '-uroot', '--default-character-set=utf8mb4',
        '--init-command=SET SESSION transaction_read_only=1, SESSION max_execution_time=30000', env.get('MYSQL_DATABASE', 'shop')],
        input=s + ';', capture_output=True, text=True, env={**os.environ, 'MYSQL_PWD': env['MYSQL_ROOT_PASSWORD'].strip('"\'')})
    if r.returncode: return '조회 실패: ' + r.stderr.strip()[-200:], None
    rows = r.stdout.rstrip('\n').split('\n') if r.stdout else []
    return rows, max(0, len(rows) - 1)
def main():
    if '--check' in sys.argv: sys.exit(1 if check() else 0)
    if check(): sys.exit('이름 대조 실패')
    go = '--run' in sys.argv; now = datetime.datetime.now().strftime('%Y-%m-%d %H:%M'); o = ['# AI 에이전트 시연 질문·정답 세트 (AIV-01, 4번 세션)', '',
        f"상태: {'정답 채움 ' + now if go else '초안. 정답 값은 비어 있음(로컬 DB를 다시 만든 뒤 `python3 fill.py --run`)'}", '',
        '- 데모 데이터는 만든 날을 기준으로 날짜가 정해지므로, DB를 다시 만들거나 날이 바뀌면 정답도 다시 채운다.',
        '- 종류: 시연 = 발표 질문, 조건부·미확정 = 조건이 풀리기 전에는 쓰지 않음, 경계 = 하면 안 되는 일을 거절하는지, 없음 = 자료가 없을 때 지어내지 않는지.',
        '- 판정: 답의 숫자·번호가 정답과 모두 같아야 통과. 문장 표현은 보지 않는다.', '']
    for a in AG:
        o += [f'## #{a} {AG[a]}'.replace('#11 ', ''), '']
        for c in (x for x in CASES if x['ag'] == a):
            o += [f"### {a}-{c['no']} [{c['kind']}] {c['q']}", f"- 로그인: {c['who']}", f"- 답에 있어야 할 것: {c['must']}"] + ([f"- 참고: {c['note']}"] if c['note'] else [])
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
main()
