"""수집한 숫자 TSV의 대조만 수행. 기능 완료·증거 진위·독립 검증을 판정하지 않는다."""
import csv
import re
import sys
from decimal import Decimal, InvalidOperation

REQUIRED = ('feature', 'metric', 'candidate', 'snapshot', 'period', 'scope',
            'screen_ref', 'api_ref', 'ledger_ref')


def check(rows):
    errors, seen, context = [], set(), None
    if not rows:
        return ['증거 0행: 판정 불가']
    for i, row in enumerate(rows, 1):
        prefix = f'{i}행'
        if any(not str(row.get(k) or '').strip() for k in REQUIRED):
            errors.append(f'{prefix}: 출처/비교 조건 누락')
        if row.get('feature') not in ('F052', 'F053', 'F099', 'F100'):
            errors.append(f'{prefix}: 대상 기능 아님')
        if not re.fullmatch(r'[0-9a-f]{40}', row.get('candidate', '')):
            errors.append(f'{prefix}: 전체 후보 SHA 필요')
        current = (row.get('candidate'), row.get('snapshot'))
        if context is None:
            context = current
        elif context != current:
            errors.append(f'{prefix}: 후보/자료 판 혼합')
        key = tuple(row.get(k) for k in ('feature', 'metric', 'period', 'scope'))
        if key in seen:
            errors.append(f'{prefix}: 중복 지표')
        seen.add(key)
        try:
            values = [Decimal(row.get(k, '')) for k in ('screen', 'api', 'ledger')]
            if not all(v.is_finite() for v in values) or len(set(values)) != 1:
                errors.append(f'{prefix}: 숫자 불일치 또는 비유한 값')
        except (InvalidOperation, TypeError, ValueError):
            errors.append(f'{prefix}: 숫자 누락/형식 오류')
    return errors


if __name__ == '__main__':
    with open(sys.argv[1], encoding='utf-8', newline='') as source:
        errors = check(list(csv.DictReader(source, delimiter='\t')))
    print('\n'.join(errors) if errors else '제공된 숫자만 일치: 기능 완료 판정 아님')
    sys.exit(bool(errors))
