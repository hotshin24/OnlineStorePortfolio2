"""2026-12-13 고객 화면 마무리 중 탈퇴 화면 빈 곳 질문 원문(orig_2026-12-13-wd.md)을 결정 기록 튜플로 만든다 (choineiu24 계정). 회원 C-297~C-298."""
import os, sys
HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
from q1210 import make
CTX = ('경위: 2026-12-13 choineiu24 계정. 고객 화면 커밋(`f3ad7c0`) 뒤 사용자 "설계 쪽 남은 작업 진행 제안해" → 제안 A(고객 화면 마무리) "a" → '
       '회원 계정 ④ 탈퇴 화면에 정하지 않은 곳으로 남은 두 곳을 질문 2개 1개 그룹, 답 "a, a", 모두 추천안. 원문 전체는 `tools/pdfgen/handoff/orig_2026-12-13-wd.md`.\n\n')
_E = make('orig_2026-12-13-wd.md', CTX)
def entry(no, target, ref):
    return _E(no, target, 'A', '"a, a" (그룹 1)', ref, None if no == 'C-297' else 'C-297')
