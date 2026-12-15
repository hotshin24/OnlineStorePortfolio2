"""2026-12-15 광고 수신 동의 처리 결과 통지 빈 곳 질문 원문(orig_2026-12-15-adnotice.md)을 결정 기록 튜플로 만든다 (reviewelio24 계정).
회원 C-301, 알림 NT-62~NT-63, 배치 BT-69. 경위·질문 목록은 C-301에 한 번만 붙인다."""
import os, sys
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from q1210 import make
CTX = ('경위: 2026-12-15 reviewelio24 계정. 사용자 "다른 계정 검토하고 차수 외 설계 다음 진행 제안해" → 제안 A(광고 수신 동의 처리 결과 통지의 빈 곳: 발송 키가 회원 C-267 A와 알림 정의서에서 다름, '
       '여러 항목을 한 통지로 묶는 규칙·문구·요청이 빠진 행의 감시가 없음)와 B(결제·주문 화면의 옛 내용) "a,b 진행" → '
       '질문 4개 1개 그룹, 답 "a, a, a, a", 모두 추천안. 원문 전체는 `tools/pdfgen/handoff/orig_2026-12-15-adnotice.md`.\n\n')
_e = make('orig_2026-12-15-adnotice.md', CTX)
def entry(no, target, ref):
    return _e(no, target, 'A', '"a, a, a, a"', ref, None if no == 'C-301' else '회원 C-301')
