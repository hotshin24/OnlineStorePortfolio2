#!/usr/bin/env python3
"""AI 서비스 검증 표(backend/src/main/resources/ai/verification.tsv)에 적을 소스 지문을 센다 (센터-2 A).

  python3 tools/ai_verification.py <커밋> [서비스 ...]     검증한 커밋의 소스 지문과 지시문 버전
  python3 tools/ai_verification.py --files <커밋|WORK> <출력>   빌드가 넣는 source_files.tsv와 같은 파일 (Gradle 없이 시험할 때)

앱(AiVerificationService.sources)과 Gradle(aiSources)이 같은 방법으로 센다. 설정 지문은 앱의 시험(AiVerificationTest)이 알려 준다.
"""
import hashlib, os, subprocess, sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
MAIN = 'backend/src/main/'


def git(*a):
    return subprocess.run(['git', '-C', ROOT, *a], check=True, capture_output=True).stdout


def rules():
    with open(os.path.join(ROOT, MAIN, 'resources/ai/verification_sources.tsv'), encoding='utf-8') as f:
        return [l.rstrip('\n').split('\t') for l in f if l.strip() and not l.startswith('#')]


def counted(path, rs):
    return any(path.startswith(r[0]) for r in rs) and not path.startswith(('java/com/shop/ai/verify/', 'resources/ai/verification')) \
        and not os.path.basename(path).startswith('._') and os.path.basename(path) != '.DS_Store'


def files(commit, rs):
    if commit == 'WORK':
        base = os.path.join(ROOT, MAIN)
        paths = [os.path.relpath(os.path.join(d, n), base) for d, _, ns in os.walk(base) for n in ns]
        read = lambda p: open(os.path.join(base, p), 'rb').read()
    else:
        paths = [p[len(MAIN):] for p in git('ls-tree', '-r', '--name-only', commit, MAIN).decode().splitlines()]
        read = lambda p: git('show', f'{commit}:{MAIN}{p}')
    return {p: hashlib.sha256(read(p)).hexdigest() for p in sorted(paths) if counted(p, rs)}


def bundles(fs, rs, codes):
    out = {c: '' for c in codes}
    for path in sorted(fs):
        best = max((r for r in rs if path.startswith(r[0])), key=lambda r: len(r[0]))
        for c in codes if best[1] == '*' else best[1].split(','):
            if c in out:
                out[c] += f'{path}\t{fs[path]}\n'
    return {c: hashlib.sha256(s.encode()).hexdigest()[:16] for c, s in out.items()}


if __name__ == '__main__':
    rs = rules()
    if sys.argv[1] == '--files':
        with open(sys.argv[3], 'w', encoding='utf-8') as f:
            f.writelines(f'{p}\t{h}\n' for p, h in files(sys.argv[2], rs).items())
    else:
        fs = files(sys.argv[1], rs)
        codes = sys.argv[2:] or sorted({c for r in rs if r[1] != '*' for c in r[1].split(',')})
        for c, h in bundles(fs, rs, codes).items():
            print(c, h, fs.get(f'resources/ai/{c}.txt', '-')[:12], sep='\t')
