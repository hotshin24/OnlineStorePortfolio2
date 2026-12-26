#!/usr/bin/env python3
"""공식판정표의 기능별 근거판으로 보수적인 재검증 영향표를 만든다."""
import argparse
import csv
import hashlib
import io
import re
import subprocess
from collections import Counter
from pathlib import Path

parser = argparse.ArgumentParser()
parser.add_argument('--repo', type=Path, required=True)
parser.add_argument('--official', type=Path, required=True)
parser.add_argument('--output', type=Path, required=True)
args = parser.parse_args()


def git(*parts):
    return subprocess.check_output(['git', '-C', str(args.repo), *parts]).decode()


raw = args.official.read_bytes()
rows = list(csv.DictReader(io.StringIO(raw.decode()), delimiter='\t'))
assert len(rows) == 102
assert {r['기능ID'] for r in rows} == {f'F{i:03}' for i in range(1, 103)}
args.output.mkdir(parents=True, exist_ok=True)
bases = {}
for row in rows:
    # "현 검수판"이 아니라 실제 검증 근거판을 우선한다.
    text = row['통합판']
    match = re.search(r'검증 근거판\s+([0-9a-f]{9,40})', text)
    if not match:
        match = re.match(r'([0-9a-f]{9,40})', text)
    if not match:
        raise ValueError(f"근거판 미확정: {row['기능ID']}")
    bases[row['기능ID']] = match[1]

cache = {}
counts = {}
for target in ('3b14f3884', '6e49cf768'):
    output = args.output / f'변경영향_{target}.tsv'
    categories = Counter()
    with output.open('w') as stream:
        writer = csv.writer(stream, delimiter='\t', lineterminator='\n')
        writer.writerow(['기능 번호', '바뀐 파일', '직접 영향/간접/없음', '까닭', '다시 볼 시험'])
        for row in rows:
            base = bases[row['기능ID']] if target == '3b14f3884' else '3b14f3884'
            key = (base, target)
            if key not in cache:
                cache[key] = sorted(filter(None, git('diff', '--name-only', '-z', base, target).split('\0')))
            changed = cache[key]
            # 파일명만으로 미영향을 증명할 수 없으므로 변경이 있으면 직접 영향.
            # 바뀐 파일 칸은 실제 의존 확정 목록이 아닌 해당 행의 전체 후보 집합.
            category = '직접 영향' if changed else '없음'
            categories[category] += 1
            evidence = row['자동화 시험(파일, 결과, 실행 번호)'] + ' ' + row['백엔드']
            tests = sorted(set(re.findall(r'(?:[\w./-]+\.spec\.ts|[\w./-]+Test\.java)', evidence)))
            if changed:
                reason = (f"{row['기능']} / 근거판 {base} → {target}: {len(changed)}개 파일 변경; "
                          '바뀐 파일은 해당 비교의 전체 영향 후보(확정 의존 목록 아님). '
                          '공통 시험·자료·워크플로 변경을 포함하며 기능별 전이 의존 미증명; '
                          '불확실하면 직접 영향 지시 적용. 제품 결함 또는 새 판 통과 판정 아님')
                retest = ('; '.join(tests) if tests else '기능 대응 자동 시험 식별 보완 필요')
                retest += '; 공식판정표 해당 기능의 현장 처리·재조회 스크립트; 새 판 공통 준비·DB 권한·동시성·권한 회귀 시험(생략 금지)'
            else:
                reason = f"{row['기능']} / 근거판 {base} → {target}: git diff 파일 0개; 동일판이므로 판 사이 변경 없음(기존 판정 유지 여부는31번)"
                retest = '판 사이 변경으로 추가되는 시험 없음; 기존 미검증·실패·현장 검증 요구는 유지'
            writer.writerow([row['기능ID'], '; '.join(changed) or '(없음)', category, reason, retest])
    counts[target] = dict(categories)

manifest = [
    '# C36-027 변경 영향표 산출 근거',
    f'- 입력: {args.official}',
    f'- 입력 SHA256: {hashlib.sha256(raw).hexdigest()}',
    '- 기능별 근거판 분포: ' + str(dict(Counter(bases.values()))),
    '- 첫 표는 통합판 칸의 검증 근거판 우선(5c2d6c525 포함), 두 번째는 고정 3b14f3884 기준.',
    '- 바뀐 파일 칸은 각 비교의 전체 변경 후보. 직접 영향은 보수적인 재검증 대상이며 실제 제품 의존 확정 주장이 아님.',
    '- 실행하지 않은 시험을 통과로 기재하지 않음. 외부 CI 실행 없음; 실행 번호 없음(정적 비교).',
]
for (base, target), changed in cache.items():
    manifest.append(f'- {base} ({git("rev-parse", base).strip()}) → {target} ({git("rev-parse", target).strip()}): {len(changed)}개')
for target, count in counts.items():
    with (args.output / f'변경영향_{target}.tsv').open() as stream:
        generated = list(csv.DictReader(stream, delimiter='\t'))
    assert len(generated) == 102
    assert {r['기능 번호'] for r in generated} == set(bases)
    manifest.append(f'- {target}: 102행, 고유 기능ID 102개, 분류 {count}')
(args.output / 'C36-027_산출근거.md').write_text('\n'.join(manifest) + '\n')
print('\n'.join(manifest))
