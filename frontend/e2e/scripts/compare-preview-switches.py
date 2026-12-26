#!/usr/bin/env python3
"""검수 스위치만 정적으로 비교한다. 셸 실행·환경 변수·비밀 파일 접근 없음.
사용: python3 frontend/e2e/scripts/compare-preview-switches.py /path/to/s1
차이는 이름과 양쪽 값을 출력하고 종료 1, 읽기/형식 오류는 종료 2.
AI 전용 스위치 차이도 숨기지 않는다. PREVIEW_NOTE는 안내 표시라 제외한다.
"""
import json
import re
import shlex
import sys
from pathlib import Path


def wanted(key):
    return (key.startswith('NEXT_PUBLIC_') and key != 'NEXT_PUBLIC_PREVIEW_NOTE'
            or key.startswith('SHOP_') and key.endswith('_ENABLED')
            or key == 'SPRING_APPLICATION_JSON')


def read_switches(path):
    values = {}
    for line in path.read_text().splitlines():
        if line.startswith('export '):
            for token in shlex.split(line[7:], comments=True):
                key, sep, value = token.partition('=')
                if sep and wanted(key):
                    values[key] = value
        else:
            match = re.fullmatch(r'\s+([A-Z][A-Z_0-9]*):\s*(.*?)\s*', line)
            if match and wanted(match[1]):
                raw = match[2]
                # 현재 workflow의 단일행 인용 scalar만 허용한다.
                if len(raw) < 2 or raw[0] not in "\"'" or raw[-1] != raw[0]:
                    raise ValueError(f'{path}: {match[1]}: 인용 scalar 필요')
                values[match[1]] = raw[1:-1]
    if not values:
        raise ValueError(f'{path}: 비교할 스위치 없음')
    if 'SPRING_APPLICATION_JSON' in values:
        terms = json.loads(values.pop('SPRING_APPLICATION_JSON'))
        values['shop.member.terms-versions.EMPLOYEE_RESALE_RESTRICTION'] = (
            terms['shop']['member']['terms-versions']['EMPLOYEE_RESALE_RESTRICTION'])
    return values


def main():
    if len(sys.argv) != 2:
        raise ValueError('s1 폴더 경로 하나를 지정하세요')
    s1 = Path(sys.argv[1])
    references = [(s1 / 'preview-run/env-full.sh'),
                  (s1 / 'preview/.github/workflows/preview-build.yml')]
    expected = {}
    errors = 0
    for path in references:
        for key, value in read_switches(path).items():
            if key in expected and expected[key][0] != value:
                print(f'{key}\t{expected[key][1]}={expected[key][0]!r}\t{path}={value!r}')
                errors += 1
            expected[key] = (value, path)
    workflows = Path(__file__).resolve().parents[3] / '.github/workflows'
    for name in ('accept.yml', 'accept_ai.yml', 'accept_빠른.yml'):
        path = workflows / name
        actual = read_switches(path)
        for key, (value, reference) in sorted(expected.items()):
            if actual.get(key) != value:
                print(f'{key}\t{reference}={value!r}\t{path}={actual.get(key, "<없음>")!r}')
                errors += 1
        for key in sorted(actual.keys() - expected.keys()):
            print(f'{key}\t검수=<없음>\t{path}={actual[key]!r}')
            errors += 1
    print(f'비교 완료: 시험 흐름 3개, 검수 스위치 {len(expected)}개, 차이 {errors}개')
    return 1 if errors else 0


if __name__ == '__main__':
    try:
        sys.exit(main())
    except (OSError, ValueError, KeyError) as error:
        print(f'비교 실패: {error}', file=sys.stderr)
        sys.exit(2)
