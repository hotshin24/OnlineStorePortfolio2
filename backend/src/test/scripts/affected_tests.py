#!/usr/bin/env python3
"""Read-only affected-test plan. No test is executed; --final always selects all."""
import argparse
import json
from pathlib import Path
import re
import subprocess

ROOT = Path(__file__).resolve().parents[4]


def plan(changed, final=False):
    specs = sorted(str(p.relative_to(ROOT)) for p in (ROOT / 'frontend/e2e').rglob('*.spec.ts'))
    java = {str(p.relative_to(ROOT)): p for p in (ROOT / 'backend/src/test/java').rglob('*Test.java')}
    all_tests = specs + sorted(java)
    chosen = {}
    def add(paths, reason):
        for path in paths:
            chosen.setdefault(path, []).append(reason)
    full = final or not changed
    reasons = ['최종 후보: 전체 시험' if final else '변경 없음: 안전하게 전체 시험'] if full else []
    for path in changed:
        if path in all_tests:
            add([path], '변경된 시험 파일')
        elif path.startswith('frontend/customer/'):
            add([p for p in specs if '/customer/' in p or '/mock/' in p], '고객 앱 변경: 고객 전체 + mock 전체')
        elif path.startswith('frontend/admin/'):
            add([p for p in specs if '/admin/' in p or '/mock/' in p], '관리자 앱 변경: 관리자 전체 + mock 전체')
        elif path.startswith('backend/src/main/java/com/shop/') and path.endswith('.java'):
            # Java references alone cannot prove Spring runtime/SQL isolation.
            # Retain every integration test; narrow only pure unit tests by references.
            sources = {str(p.relative_to(ROOT)): p.read_text() for p in (ROOT / 'backend/src').rglob('*.java')}
            if path not in sources:
                full = True
                reasons.append('삭제/이름 변경 Java: 전체 시험')
                continue
            references = {p: set(re.findall(r'\b[A-Z]\w*\b', text)) for p, text in sources.items()}
            names = {Path(path).stem}
            reached = {path}
            while True:
                extra = {p for p, refs in references.items() if p not in reached and refs & names}
                if not extra:
                    break
                reached.update(extra)
                names.update(Path(p).stem for p in extra)
            add([p for p in java if p in reached], 'Java 이름 참조의 역방향 전이 관계')
            add([p for p in java if re.search(r'extends\s+|@SpringBootTest|@(?:DataJdbc|DataJpa|WebMvc|Mybatis)Test', sources[p])], '동적 DI/DB 경계: 기반 클래스·통합 시험 유지')
            if not any(p in java for p in reached):
                add(java, '시험 참조를 확정하지 못함: 서버 전체')
            # A server contract can affect both clients, even without a TS import.
            add(specs, '서버 변경: API 계약을 쓰는 화면 전체')
        elif path.endswith(('.md', '.tsv')) and (path.startswith('docs/') or path.startswith('jobs/')):
            pass
        else:
            full = True
            reasons.append('공통 설정/자료/미분류 변경: ' + path)
    # Never remove app-account, concurrency or authorization coverage in a partial plan.
    protected = re.compile(r'AppAccount|DbAccounts|Concurrent|Concurrency|Race|Storm|ManyCancels|Permission|Role|Isolation|Auth|accounts\.spec|member-isolation|perm-ai|session-coverage', re.I)
    if changed:
        add([p for p in all_tests if protected.search(p)], '앱 DB 계정·동시성·권한 필수 회귀')
    if full:
        add(all_tests, '; '.join(reasons))
    return {'mode': 'full' if full else 'affected', 'changed': changed,
            'selected': [{'file': p, 'reasons': chosen[p]} for p in sorted(chosen)],
            'excluded': [{'file': p, 'reason': '변경 앱/Java 참조 밖의 시험(최종 후보에서는 전체 실행)'} for p in all_tests if p not in chosen]}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--base', help='git diff 기준 커밋; 지정하지 않으면 명시한 --file 필요')
    parser.add_argument('--file', action='append', default=[], help='저장소 기준 변경 경로; 반복 가능')
    parser.add_argument('--final', action='store_true')
    args = parser.parse_args()
    changed = list(args.file)
    if args.base:
        # Include both old and new paths for renames; reject a malformed revision.
        subprocess.run(['git', 'rev-parse', '--verify', args.base + '^{commit}'], cwd=ROOT, check=True, stdout=subprocess.DEVNULL)
        raw = subprocess.check_output(['git', 'diff', '--no-renames', '--name-only', '-z', args.base, '--'], cwd=ROOT)
        changed += raw.decode().split('\0')
        changed += subprocess.check_output(['git', 'ls-files', '--others', '--exclude-standard', '-z'], cwd=ROOT).decode().split('\0')
    changed = sorted(set(p.removeprefix('./') for p in changed if p))
    if any(Path(p).is_absolute() or '..' in Path(p).parts for p in changed):
        parser.error('--file은 저장소 안의 상대 경로여야 합니다')
    print(json.dumps(plan(changed, args.final), ensure_ascii=False, indent=2))


if __name__ == '__main__':
    main()
