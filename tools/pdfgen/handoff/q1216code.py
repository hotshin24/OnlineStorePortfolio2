"""2026-12-16 공통코드·정책값 구현 질문 원문(orig_2026-12-16-code.md)을 결정 기록 칸으로 나눈다 (bellashoes24 계정 질문, hotshin24 계정 반영).
공통코드 결정 기록(CM-56)과 시스템 결정 기록(SY-78)이 entry로 읽고, 구현 결정(IM-566~IM-573)은 impl/decision.txt에 같은 원문을 옮겼다.
질문 때 번호 IM-552~IM-559는 그사이 wyffashion 계정이 같은 번호를 먼저 커밋해(관리자 02 주문) 기록 번호를 +14로 옮겼다 (IM-560~IM-565는 wyffashion 계정이 질문 중)."""
import os, re, sys
HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
from q1210 import _entry, _split
RENUM = {f'IM-{n}': f'IM-{n + 14}' for n in range(552, 560)}
CTX = ('경위: 2026-12-16 bellashoes24 계정. 사용자 "ddh096200 계정 검토하고 이어서 작업해" → ddh096200 계정이 한도로 멈춘 "다른 계정 검토하고 백엔드 다음 진행 제안해."를 이어 제안 A(공통코드·정책값) "a" → '
       '질문 10개 3개 그룹, 답 "a, a, a/ a, a, a, b/ a, a, a", 모두 추천안(구현 IM-571만 B) → CM-56 A의 허용 범위 표를 내어 답 "a... 정책값만 따로 모아서 pdf 만들어놔". '
       '스크래치 작업 트리에서 설계 원본·시드·DDL을 고치고 앱 코드를 쓰던 중 주간 한도로 멈춘 것을 hotshin24 계정이 사용자 "bellashoes24 계정 검토하고 이어서 진행해."로 이어 반영. '
       '질문 때 번호 IM-552~IM-559는 그사이 wyffashion 계정이 같은 번호를 먼저 커밋해 IM-566~IM-573으로 기록(기록 주). 원문 전체는 `tools/pdfgen/handoff/orig_2026-12-16-code.md`.\n\n')
_S = re.sub(r'\*\*추천: ([A-C])\.\*\*', r'**추천 \1.**', open(os.path.join(HERE, 'orig_2026-12-16-code.md'), encoding='utf-8').read())
SECS = {m.group(1): (m.group(2).strip(), m.group(3).strip()) for m in re.finditer(
    r'^### ((?:IM|CM|SY)-\d+) ([^\n]+)\n(.*?)(?=^### |^---|^## |\Z)', _S, re.S | re.M)}
_i = _S.index('## 대조에서 찾은 점')
LIST = _S[_i:_S.index('\n---', _i)].strip()
_j = _S.index('## 허용 범위 제안')
RANGES = _S[_j:_S.index('[사용자 답]', _j)].strip()
assert sorted(SECS) == sorted(['IM-552', 'IM-553', 'CM-56', 'IM-554', 'IM-555', 'IM-556', 'IM-557', 'IM-558', 'SY-78', 'IM-559']), sorted(SECS)
ANS = '"a, a, a/ a, a, a, b/ a, a, a"'
def entry(no, target, ref):
    """CM-56·SY-78. CM-56에 경위·질문 목록을 붙이고 SY-78은 CM-56을 가리킨다"""
    e = _entry(SECS, LIST, CTX, no, target, 'A', ANS + (' (그룹 1)' if no == 'CM-56' else ' (그룹 3)'), ref, None if no == 'CM-56' else '공통코드 CM-56')
    return e
