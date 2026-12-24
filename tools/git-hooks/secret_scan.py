#!/usr/bin/env python3
"""커밋에 비밀정보가 들어가는 것을 막는다. 값은 화면에 찍지 않고 파일과 종류만 알린다.
secret_scan.py            스테이징한 것 (pre-commit)
secret_scan.py --tree 커밋 그 커밋의 글 파일 전체
잡는 것: .env의 비밀번호·키 값 그대로, API 키 모양, 개인 키, 올리면 안 되는 경로."""
import os, re, subprocess as S, sys
ENV = '/Volumes/Extreme SSD/fastcampus/OnlineStorePortfolio2/.env'
KEYS = [('Anthropic API 키', rb'sk-ant-[A-Za-z0-9_-]{20,}'), ('API 키', rb'\bsk-(?:proj-)?[A-Za-z0-9]{32,}'), ('GitHub 토큰', rb'\b(?:ghp|gho|ghs|github_pat)_[A-Za-z0-9_]{30,}'),
        ('AWS 키', rb'\bAKIA[0-9A-Z]{16}\b'), ('Claude 대화 원본', rb'"sessionId":"[0-9a-f-]{36}"'), ('개인 키', rb'-----BEGIN (?:RSA |EC |OPENSSH )?PRIVATE KEY-----')]
PATHS = re.compile(r'(^|/)\.env$|keyring.*\.tar$|(^|/)db_keys/|^대화기록/|^docs/pdf/(법률|법률검토|질문|학습)/|^tools/pdfgen/interview/')
def git(*a, inp=None): return S.run(['git', '-c', 'core.quotepath=off', *a], capture_output=True, input=inp).stdout
vals = []
if os.path.exists(ENV):
    for l in open(ENV, encoding='utf-8'):
        if '=' in l and not l.lstrip().startswith('#'):
            k, v = l.split('=', 1); v = v.strip().strip('"\'')
            if re.search('PASSWORD|KEY|SECRET|TOKEN', k) and len(v) >= 8 and not v.startswith('change-me'):   # 예시 값은 비밀이 아님
                vals.append((k, v.encode()))
tree = sys.argv[2] if '--tree' in sys.argv else None
names = (git('ls-tree', '-r', '--name-only', '-z', tree) if tree else git('diff', '--cached', '--name-only', '--diff-filter=ACMR', '-z')).decode().split('\0')
names = [n for n in names if n]; bad = [(n, '올리지 않기로 한 경로') for n in names if PATHS.search(n)]
text = [n for n in names if not re.search(r'\.(pdf|xlsx|png|jpe?g|webp|jar|bundle|tar|gz|woff2?)$', n, re.I)]
p = S.Popen(['git', 'cat-file', '--batch'], stdin=S.PIPE, stdout=S.PIPE)
for n in text:
    p.stdin.write(((tree or '') + ':' + n + '\n').encode()); p.stdin.flush(); h = p.stdout.readline().split()
    if len(h) < 3: continue
    b = p.stdout.read(int(h[2])); p.stdout.read(1)
    bad += [(n, t) for t, r in KEYS if re.search(r, b)] + [(n, '.env의 ' + k) for k, v in vals if v in b]
p.stdin.close()
if '--tree' in sys.argv: print('글 파일 %d개 검사' % len(text))
if bad:
    print('비밀정보로 보이는 것이 있어 멈춤:'); [print(' -', n, '|', t) for n, t in bad[:20]]
    print('실제 비밀이 아니면(예시 값) 1번에 알리고 고친 뒤 다시 커밋한다.'); sys.exit(1)
