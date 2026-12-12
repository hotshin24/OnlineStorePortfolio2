"""2026-12-13 공통코드 법률 검토 질문 원문(orig_2026-12-13-cmlaw.md)을 결정 기록 튜플로 만든다 (choineiu24 계정). 공통코드 CM-52~CM-53."""
import os, re, sys
HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
from q1210 import _entry
CTX = ('경위: 2026-12-13 choineiu24 계정. 넘김 남은 일 정리 커밋(`86c7cab`) 뒤 사용자 "다른 계정 검토하고 다음 설계 작업 제안해." → 제안 C(공통코드 법률 검토, 2026-12-06 "필요한 도메인 설계 후 진행"으로 미룬 일) "c" → '
       '`docs/pdf/법률/` 원문(전자상거래법·시행령, 법인세법, 국세기본법, 소득세법 시행령, 통신비밀보호법 시행령)과 공통코드 정책값 대조 → 질문 2개, 답 "a, a", 모두 추천안. 원문 전체는 `tools/pdfgen/handoff/orig_2026-12-13-cmlaw.md`.\n\n')
_S = re.sub(r'\*\*추천: ([A-C])\.\*\*', r'**추천 \1.**', open(os.path.join(HERE, 'orig_2026-12-13-cmlaw.md'), encoding='utf-8').read())
SECS = {m.group(1): (m.group(2).strip(), m.group(3).strip()) for m in re.finditer(
    r'^### (CM-\d+)\. ([^\n]+)\n(.*?)(?=^### |^---|^# |\Z)', _S, re.S | re.M)}
_i = _S.index('법령 원문과 대조를')
LIST = _S[_i:_S.index('\n---', _i)].strip()
assert sorted(SECS) == ['CM-52', 'CM-53'], sorted(SECS)
def entry(no, target, ref):
    return _entry(SECS, LIST, CTX, no, target, 'A', '"a, a"', ref, None if no == 'CM-52' else '공통코드 CM-52')
