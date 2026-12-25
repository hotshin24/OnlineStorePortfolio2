"""값 목록 검사(CHECK … IN)를 여러 파일이 다시 쓸 때, 뒤 파일이 앞 파일의 값을 빠뜨렸는지 본다 (2번).
빠뜨리면 그 값이 든 행이 있을 때 마이그레이션이 3819로 멈추고, 행이 없으면 새 값이 조용히 막힌다.
일부러 줄인 것은 ALLOW에 까닭과 함께 적는다. 쓰기: python3 tools/pdfgen/ddl/next/check_lists.py [V 파일 폴더]
"""
import collections
import os
import re
import sys

# {(검사 이름, 파일 번호): {값: 까닭}}
ALLOW = {('CK_MBR_SAVED_PAYMENT_METHOD_PAYMENT_METHOD_CD', 202): dict.fromkeys(
    ('ACCOUNT_TRANSFER', 'GIFT_CERTIFICATE', 'MOBILE_PHONE', 'ONE_CLICK', 'VIRTUAL_ACCOUNT'),
    '저장하는 결제 수단을 줄임 (C-319 A). V201이 표가 비어 있는지 먼저 확인한다')}
D = sys.argv[1] if len(sys.argv) > 1 else os.path.join(os.path.dirname(os.path.abspath(__file__)), '../../../../db/migration')
files = sorted((int(re.match(r'V(\d+)__', f)[1]), f) for f in os.listdir(D) if re.match(r'V\d+__', f))
last, bad, seen = {}, 0, collections.Counter()
for no, f in files:
    s = open(os.path.join(D, f), encoding='utf-8').read()
    for name, vals in re.findall(r"CONSTRAINT (CK_\w+) CHECK \(\w+ IN \(((?:'[^']*'(?:, ?)?)+)\)\)", s):
        now = set(re.findall(r"'([^']*)'", vals)); seen[name] += 1
        if name in last:
            gone = last[name][1] - now - set(ALLOW.get((name, no), {}))
            if gone: bad += 1; print(f'✗ {f}: {name}에 V{last[name][0]}의 값이 없음: {sorted(gone)}')
        last[name] = (no, now)
print(f'다시 쓴 검사 {sum(1 for v in seen.values() if v > 1)}개, 빠진 것 {bad}개')
sys.exit(1 if bad else 0)
