#!/usr/bin/env python3
# 공용 작업 폴더에서 파일이나 이력을 바꾸는 git 명령을 실행 전에 막는다 (12-25 안전-1 A, 1번).
# Claude Code의 PreToolUse(Bash) 검사. 판단하지 못하면 막지 않고 기록만 한다. 완전한 격리가 아니다:
# 파이썬 안에서 부르는 git, 다른 프로그램, 파일을 직접 쓰는 것은 보지 않는다.
import json, os, re, shlex, sys, time
SHARED = os.path.realpath('/Volumes/Extreme SSD/fastcampus/OnlineStorePortfolio2')
LOG = '/Volumes/Extreme SSD/fastcampus/stability_session1/guard.log'
OWNER = 'ed6b24d1-8a3e-4640-bddf-518557a3a0b5'   # 1번의 대화
BAD = {'reset', 'checkout', 'switch', 'restore', 'clean', 'stash', 'rebase', 'merge', 'pull', 'commit', 'am', 'cherry-pick', 'revert', 'rm', 'mv', 'apply'}
READONLY = {('stash', 'list'), ('stash', 'show'), ('apply', '--check'), ('apply', '--stat')}
RUN = {'bash', 'sh', 'zsh', 'source', '.'}

def log(kind, sid, why, cmd):
    try:
        with open(LOG, 'a', encoding='utf-8') as f: f.write('\t'.join([time.strftime('%m-%d %H:%M:%S'), kind, sid[:8], why, ' '.join(cmd.split())[:200]]) + '\n')
    except OSError: pass

def expand(s, env):
    s = re.sub(r'\$\{?(\w+)\}?', lambda m: env.get(m[1], os.environ.get(m[1], m[0])), s)
    return os.path.expanduser(s)

def inside(d): 
    r = os.path.realpath(d); return r == SHARED or r.startswith(SHARED + os.sep)

def top(d):   # 공용 폴더 안에 있는 다른 저장소나 작업 트리는 공용이 아니다
    r = os.path.realpath(d)
    while r != SHARED and len(r) > 1:
        if os.path.exists(os.path.join(r, '.git')): return r
        r = os.path.dirname(r)
    return r

def scan(cmd, cwd, env, depth=0):
    """막아야 하면 까닭을, 판단하지 못하면 '?까닭'을 돌려준다"""
    unsure = None; stack = []
    cmd = re.sub(r"<<-?\s*(['\"]?)(\w+)\1.*?\n.*?\n\2(?=\n|$)", ' ', cmd, flags=re.S)
    try:
        lx = shlex.shlex(cmd.replace('\\\n', ' ').replace('\n', ' ; '), posix=True, punctuation_chars=';&|()'); lx.whitespace_split = True; lx.commenters = ''
        toks = list(lx)
    except ValueError: return '?따옴표를 풀지 못함' if re.search(r'\bgit\b', cmd) and inside(cwd) else None
    seg = []; segs = []
    for t in toks + [';']:
        if t and set(t) <= set(';&|()'):
            if seg: segs.append(seg)
            segs.append(t); seg = []
        else: seg.append(t)
    for s in segs:
        if isinstance(s, str):
            for c in s:
                if c == '(': stack.append(cwd)
                elif c == ')' and stack: cwd = stack.pop()
            continue
        a = list(s)
        while a and (re.match(r'^\w+=', a[0]) or a[0] in ('sudo', 'env', 'command', 'exec', 'time', 'nice', 'nohup', 'then', 'do', 'else', '{', '!', 'if', 'while', 'until')):
            m = re.match(r'^(\w+)=(.*)$', a[0], re.S)
            if m: env = {**env, m[1]: expand(m[2], env)}
            a.pop(0)
        if not a: continue
        w = os.path.basename(a[0])
        if w in ('cd', 'pushd'):
            p = expand(a[1], env) if len(a) > 1 and a[1] != '--' else os.path.expanduser('~')
            if '$' in p or '`' in p: unsure = 'cd 자리를 알 수 없음'; cwd = '?'; continue
            n = p if os.path.isabs(p) else os.path.join(cwd, p)
            if os.path.isdir(n): cwd = n      # 없는 폴더면 옮겨지지 않은 것으로 본다 (12-25 사고)
            continue
        if w == 'git':
            d = cwd; i = 1
            while i < len(a) and a[i].startswith('-'):
                if a[i] == '-C' and i + 1 < len(a): p = expand(a[i+1], env); d = p if os.path.isabs(p) else os.path.join(d, p); i += 2
                elif a[i].startswith('--work-tree'): p = a[i].split('=', 1)[1] if '=' in a[i] else a[i+1]; d = expand(p, env); i += 1 if '=' in a[i] else 2
                elif a[i] in ('-c', '--git-dir', '--namespace'): i += 2
                else: i += 1
            sub = a[i] if i < len(a) else ''; nxt = a[i+1] if i + 1 < len(a) else ''
            if sub not in BAD or (sub, nxt) in READONLY: continue
            if '?' in d[:1] or '$' in d: unsure = f'git {sub}의 자리를 알 수 없음'; continue
            if inside(d) and top(d) == SHARED: return f'git {sub}'
        elif w == 'eval' or (w in RUN and '-c' in a[1:3]):
            body = ' '.join(a[1:]) if w == 'eval' else a[a.index('-c') + 1] if a.index('-c') + 1 < len(a) else ''
            if depth < 3:
                r = scan(body, cwd, env, depth + 1)
                if r and r[0] != '?': return r
                unsure = unsure or (r and r[1:])
        elif w in RUN or a[0].endswith('.sh'):
            f = expand(next((x for x in (a[1:] if w in RUN else a) if not x.startswith('-')), ''), env)
            f = f if os.path.isabs(f) else os.path.join(cwd, f)
            if depth < 3 and os.path.isfile(f) and os.path.getsize(f) < 200000 and cwd != '?':
                r = scan(open(f, encoding='utf-8', errors='replace').read(), cwd, env, depth + 1)
                if r and r[0] != '?': return r + ' (스크립트 ' + os.path.basename(f) + ')'
        elif w == 'xargs' and 'git' in a: unsure = 'xargs git'
    return '?' + unsure if unsure else None

def main():
    j = json.load(sys.stdin); cmd = j.get('tool_input', {}).get('command', '') or ''
    if 'git' not in cmd and '.sh' not in cmd: return 0
    sid = j.get('session_id', ''); r = scan(cmd, j.get('cwd') or os.getcwd(), {})
    if not r: return 0
    if r[0] == '?': log('모름', sid, r[1:], cmd); return 0
    if sid == OWNER and 'SHARED_FOLDER_OK=1' in cmd: log('1번예외', sid, r, cmd); return 0
    log('막음', sid, r, cmd)
    print(f'막음: 공용 작업 폴더에서 {r}은(는) 하지 않습니다. 앞의 cd가 실패했는지(폴더가 지워졌는지) 보고, `cd 자기폴더 && …`나 `git -C 자기폴더 …`로 하세요. 꼭 필요하면 1번에 부탁하세요.', file=sys.stderr)
    return 2
if __name__ == '__main__':
    try: sys.exit(main())
    except Exception as e: log('오류', '', repr(e), ''); sys.exit(0)
