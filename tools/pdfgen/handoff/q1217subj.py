"""2026-12-17 개인정보 접속 기록 대상 질문 원문(orig_2026-12-17-piisubj.md)을 결정 기록 튜플로 만든다 (bellashoes24 계정, 주문 OC-382, 시스템 SY-79)."""
import os, re, sys
HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
from q1210 import _entry
CTX = ('경위: 2026-12-17 bellashoes24 계정. 사용자 "다른 계정 검토하고 설계 1차 중 마무리 안 된거 작업 정리해줘." → 남은 일 A·B·C 보고 → "a" → '
       '다시 대조해 A의 첫 두 줄(다운로드 대상 상세를 1차로 당긴 결정 번호가 없고 문서가 낡음)은 틀렸음을 알림(SY-10 A부터 1차, 수 요약표도 최신) → '
       '질문 2개 1개 그룹, 답 "a, a", 모두 추천안. 원문 전체는 `tools/pdfgen/handoff/orig_2026-12-17-piisubj.md`.\n\n')
_S = open(os.path.join(HERE, 'orig_2026-12-17-piisubj.md'), encoding='utf-8').read()
SECS = {m.group(1): (m.group(2).strip(), m.group(3).strip()) for m in re.finditer(
    r'^### ((?:OC|SY)-\d+)\. ([^\n]+)\n(.*?)(?=^### |^---|\Z)', _S, re.S | re.M)}
_i = _S.index('**질문 목록**')
_a = _S.index('질문을 낼 때 알린 말(원문)')
CTX += _S[_a:_i].strip() + '\n\n'
LIST = _S[_i:_S.index('\n---', _i)].strip()
def entry(no, target, ref):
    return _entry(SECS, LIST, CTX, no, target, 'A', '"a, a"', ref, None if no == 'OC-382' else '주문 OC-382')
assert sorted(SECS) == ['OC-382', 'SY-79'], sorted(SECS)
