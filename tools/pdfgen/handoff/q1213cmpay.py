"""2026-12-13 결제 정책값 [예] 확정 질문 원문(orig_2026-12-13-cmpay.md)을 결정 기록 튜플로 만든다 (choineiu24 계정). 공통코드 CM-54~CM-55."""
import os, re, sys
HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
from q1210 import _entry
CTX = ('경위: 2026-12-13 choineiu24 계정. 공통코드 법률 검토 커밋(`4125d84`) 뒤 사용자 "다른 계정 검토하고 다음 설계 작업 제안해" → 제안 B(PG 계약 확인을 기다리던 결제 정책값 [예] 14개 확정, 외부 확인은 하지 않기로 한 사용자 결정에 따름) "b" → '
       '질문 2개, 답 "a, a", 모두 추천안. 원문 전체는 `tools/pdfgen/handoff/orig_2026-12-13-cmpay.md`.\n\n')
_S = re.sub(r'\*\*추천: ([A-C])\.\*\*', r'**추천 \1.**', open(os.path.join(HERE, 'orig_2026-12-13-cmpay.md'), encoding='utf-8').read())
SECS = {m.group(1): (m.group(2).strip(), m.group(3).strip()) for m in re.finditer(
    r'^### (CM-\d+)\. ([^\n]+)\n(.*?)(?=^### |^---|^# |\Z)', _S, re.S | re.M)}
_i = _S.index('결제 정책값 가운데')
LIST = _S[_i:_S.index('\n---', _i)].strip()
assert sorted(SECS) == ['CM-54', 'CM-55'], sorted(SECS)
def entry(no, target, ref):
    return _entry(SECS, LIST, CTX, no, target, 'A', '"a, a"', ref, None if no == 'CM-54' else '공통코드 CM-54')
