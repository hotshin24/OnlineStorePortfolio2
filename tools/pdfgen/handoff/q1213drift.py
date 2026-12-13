"""2026-12-13 구현이 앞서 간 설계 반영과 1차 고객 검색·메뉴 질문 원문(orig_2026-12-13-drift.md)을 결정 기록 튜플로 만든다 (choineiu24 계정).
재고 IC-540~IC-543, 관리자 AD-46, 상품 PC-351~PC-352. 경위·질문 목록은 IC-540에 한 번만 붙인다."""
import os, re, sys
HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
from q1210 import _entry
CTX = ('경위: 2026-12-13 choineiu24 계정. 사용자 "ddh096200 에서 언급한 프론트엔드 들어가기 전에 처리해야 할 것.. 설계 파트 검토해봐" → ddh096200 계정이 정리한 설계 파트(구현이 앞서 간 것 3개, 비어 있는 설계 3개, 문서만 2개)를 원본과 대조: '
       '계정 찾기·비밀번호 재설정·휴대폰 변경은 회원 설계에 1차로 이미 있어 구현 파트로 넘기고, 목록에 없던 일반 실사 조정 1차 사용(IC-542)과 실사 뒤 확보 부족 처리(IC-543)를 더함 → "진행해" → 질문 7개 2개 그룹, '
       '답 "a, a, a, a/ a, a, a", 모두 추천안. 원문 전체는 `tools/pdfgen/handoff/orig_2026-12-13-drift.md`.\n\n')
_S = re.sub(r'\*\*추천: ([A-C])\.\*\*', r'**추천 \1.**', open(os.path.join(HERE, 'orig_2026-12-13-drift.md'), encoding='utf-8').read())
SECS = {m.group(1): (m.group(2).strip(), m.group(3).strip()) for m in re.finditer(
    r'^### ((?:IC|AD|PC)-\d+)\. ([^\n]+)\n(.*?)(?=^### |^---|^## |^# |\Z)', _S, re.S | re.M)}
_i = _S.index('## 질문 목록')
LIST = _S[_i:_S.index('\n---', _i)].strip()
G1 = ('IC-540', 'IC-541', 'IC-542', 'IC-543')
assert sorted(SECS) == sorted(G1 + ('AD-46', 'PC-351', 'PC-352')), sorted(SECS)
def entry(no, target, ref):
    ans = '"a, a, a, a" (그룹 1)' if no in G1 else '"a, a, a" (그룹 2)'
    return _entry(SECS, LIST, CTX, no, target, 'A', ans, ref, None if no == 'IC-540' else '재고 IC-540')
