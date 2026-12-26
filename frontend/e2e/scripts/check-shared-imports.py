#!/usr/bin/env python3
"""브라우저/서버 없이 e2e 공통 모듈의 상대 경로 named import/export를 대조한다."""
from pathlib import Path
import re

root = Path(__file__).resolve().parents[1]
errors = []
checked = 0
for source in sorted(root.rglob('*')):
    if source.suffix not in {'.ts', '.mjs'} or any(p in source.parts for p in ('node_modules', '.auth', 'test-results', 'playwright-report')):
        continue
    text = source.read_text()
    for names, relative in re.findall(r'import\s+(?:type\s+)?\{([^}]+)\}\s+from\s+["\'](\.[^"\']+)["\']', text):
        base = source.parent / relative
        target = next((p for p in [base, Path(str(base) + '.ts'), Path(str(base) + '.mjs'), base / 'index.ts'] if p.is_file()), None)
        if target is None:
            errors.append(f'{source.relative_to(root)}: 모듈 없음 {relative}')
            continue
        if not target.resolve().is_relative_to(root / 'lib'):
            continue
        exported = target.read_text()
        declarations = set(re.findall(r'export\s+(?:async\s+)?(?:function|class|const|let|type|interface|enum)\s+(\w+)', exported))
        for group in re.findall(r'export\s+(?:type\s+)?\{([^}]+)\}', exported):
            for item in group.split(','):
                declarations.add(re.sub(r'^type\s+', '', item.strip()).split(' as ')[-1].strip())
        for item in names.split(','):
            name = re.sub(r'^type\s+', '', item.strip()).split(' as ')[0].strip()
            if not name:
                continue
            checked += 1
            if name not in declarations:
                errors.append(f'{source.relative_to(root)}: {relative}에서 {name} export 없음')
print(f'공통 named import {checked}개 대조, 오류 {len(errors)}개')
for error in errors:
    print(error)
raise SystemExit(bool(errors))
