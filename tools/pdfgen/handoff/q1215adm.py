"""2026-12-15 구현이 관리자 설계로 넘긴 일 질문 원문(orig_2026-12-15-admimpl.md)을 결정 기록 튜플로 만든다 (reviewelio24 계정, AD-52~AD-53)."""
import os, sys
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from q1210 import make
CTX = ('경위: 2026-12-15 reviewelio24 계정. 사용자 "다른 계정 검토하고 설계 다음 진행 제안해." → 차수 계획 3단계 제안에 "차수 계획은 다른 계정에서 하고 있다" → '
       '다시 낸 제안 A(구현 관리자 계정 관리 마무리 IM-442~IM-449가 관리자 설계로 넘긴 일: 역할 재개 이력 유형 IM-445, 정기 점검 완료 권한 IM-447, 계정 조회 접속 기록 사유 IM-444) "a" → '
       'IM-447은 이미 고른 구현 결정이라 묻지 않고 질문 2개 1개 그룹, 답 "a, a", 모두 추천안. 원문 전체는 `tools/pdfgen/handoff/orig_2026-12-15-admimpl.md`.\n\n')
_e = make('orig_2026-12-15-admimpl.md', CTX)
def entry(no, target, ref):
    return _e(no, target, 'A', '"a, a"', ref, None if no == 'AD-52' else 'AD-52')
