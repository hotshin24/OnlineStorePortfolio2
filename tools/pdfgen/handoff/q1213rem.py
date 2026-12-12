"""2026-12-13 [일부 반영] 넘김 줄의 남은 일 정리 질문 원문(orig_2026-12-13-rest.md)을 결정 기록 튜플로 만든다 (choineiu24 계정).
상품 PC-347·PC-348, 재고 IC-538, 알림 NT-54, 결제 PYC-216. 경위·질문 목록은 PC-347에 한 번만 붙인다.
같은 날 hotshin24 계정이 같은 이름 q1213rest.py를 자기 질문(orig_2026-12-13-p1rest.md) 도우미로 써서 이 파일 이름을 q1213rem.py로 바꿨다."""
import os, re, sys
HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
from q1210 import _entry
CTX = ('경위: 2026-12-13 choineiu24 계정. 넘김 줄 [반영] 표시 정리 커밋(`61d1fb1`) 뒤 사용자 "다른 계정 검토하고 다음 설계 작업 제안해" → '
       '제안 A([일부 반영] 넘김 줄의 남은 일 정리) "a" → 질문 5개 2개 그룹, 답 그룹 1 "a, a", 그룹 2 "a, b, a", 모두 추천안. '
       '제안 때 질문을 약 8개로 알렸으나 3건은 이미 정한 결정이라 묻지 않고 반영함. 원문 전체는 `tools/pdfgen/handoff/orig_2026-12-13-rest.md`.\n\n')
_S = re.sub(r'\*\*추천: ([A-C])\.\*\*', r'**추천 \1.**', open(os.path.join(HERE, 'orig_2026-12-13-rest.md'), encoding='utf-8').read())
SECS = {m.group(1): (m.group(2).strip(), m.group(3).strip()) for m in re.finditer(
    r'^### ((?:PC|IC|NT|PYC)-\d+)\. ([^\n]+)\n(.*?)(?=^### |^---|^# |\Z)', _S, re.S | re.M)}
_i = _S.index('**질문 목록**')
LIST = _S[_i:_S.index('\n---', _i)].strip()
G1 = ('PC-347', 'IC-538')
SEL = {'PC-347': 'A', 'IC-538': 'A', 'PC-348': 'A', 'NT-54': 'B', 'PYC-216': 'A'}
assert sorted(SECS) == sorted(SEL), sorted(SECS)
def entry(no, target, ref):
    ans = '"a, a" (그룹 1)' if no in G1 else '"a, b, a" (그룹 2)'
    return _entry(SECS, LIST, CTX, no, target, SEL[no], ans, ref, None if no == 'PC-347' else '상품 PC-347')
