"""2026-12-13 확인 목록 1차 잔여 항목 정리 질문 원문(orig_2026-12-13-confrest.md)을 결정 기록 튜플로 만든다 (choineiu24 계정). 상품 PC-350 (질문 때 번호 PC-349)."""
import os, re, sys
HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
from q1210 import _entry
CTX = ('경위: 2026-12-13 choineiu24 계정. 결제 정책값 [예] 확정 커밋(`89a7573`) 뒤 사용자 "다른 계정 검토하고 다음 설계 제안" → 제안 B(확인 목록에 남은 1차 잔여 항목) "b" → '
       '12개를 원본과 대조해 이미 끝난 9개는 [닫힘] 표시만 붙이고 질문 1개, 답 "a", 추천안. 기록 주: 질문 때 번호 PC-349는 같은 시각 hotshin24 계정이 상품 [예] 값 확정에 먼저 써서 PC-350으로 기록. 원문 전체는 `tools/pdfgen/handoff/orig_2026-12-13-confrest.md`.\n\n')
_S = re.sub(r'\*\*추천: ([A-C])\.\*\*', r'**추천 \1.**', open(os.path.join(HERE, 'orig_2026-12-13-confrest.md'), encoding='utf-8').read())
SECS = {m.group(1): (m.group(2).strip(), m.group(3).strip()) for m in re.finditer(
    r'^### (PC-\d+)\. ([^\n]+)\n(.*?)(?=^### |^---|^# |\Z)', _S, re.S | re.M)}
_i = _S.index('## 대조 결과')
LIST = _S[_i:_S.index('## 질문', _i)].strip()
assert sorted(SECS) == ['PC-350'], sorted(SECS)
def entry(no, target, ref):
    return _entry(SECS, LIST, CTX, no, target, 'A', '"a"', ref, None)
