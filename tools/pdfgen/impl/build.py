# 구현 결정(IM-n, 2026-12-05 구현 단계 0단계) 기록: 결정 하나당 HTML 하나 → Chrome PDF → docs/pdf/결정/구현결정/
# dbms/build.py를 복사해 만들었다 (IM-9 A).
# 원문은 decision.txt (scope/decision.txt와 같은 형식: @@번호, #title, #target, #what, #ex, #opt X 세 줄(방식, 장점, 단점), #rec, #reason, #choice, #answer, #apply).
# 대화의 선택지 표는 칸 안 줄바꿈을 한 줄로 옮겼다. 화면 모양은 재고 결정 PDF와 같다 (inv/decision.py의 one, CSS).
# 사용: python3 tools/pdfgen/impl/build.py <출력폴더>
import os, re, sys
H = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.join(H, '..', 'inv'))
from decision import CSS, EXTRA_CSS, il, one

DAY = '2026-12-05'
DAYS = {n: '2026-12-06' for n in ('IM-16', 'IM-17', 'IM-18', 'IM-19', 'IM-20', 'IM-21', 'IM-22', 'IM-23', 'IM-24', 'IM-25', 'IM-26', 'IM-27', 'IM-28', 'IM-29', 'IM-30', 'IM-31', 'IM-32', 'IM-33', 'IM-34', 'IM-35', 'IM-36', 'IM-37', 'IM-38', 'IM-39', 'IM-40', 'IM-41', 'IM-42', 'IM-43', 'IM-44', 'IM-45', 'IM-46', 'IM-47', 'IM-48', 'IM-49', 'IM-50', 'IM-51', 'IM-52', 'IM-53', 'IM-54', 'IM-55', 'IM-56', 'IM-57', 'IM-58', 'IM-59', 'IM-60', 'IM-61', 'IM-62', 'IM-63', 'IM-64', 'IM-65', 'IM-66', 'IM-67', 'IM-68', 'IM-69', 'IM-70', 'IM-71', 'IM-72', 'IM-73', 'IM-74', 'IM-75', 'IM-76', 'IM-77', 'IM-78', 'IM-79', 'IM-80')}
DAYS.update({f'IM-{n}': '2026-12-07' for n in range(81, 114)})
DAYS.update({f'IM-{n}': '2026-12-08' for n in range(114, 139)})
DAYS.update({f'IM-{n}': '2026-12-09' for n in range(139, 147)})
DAYS.update({f'IM-{n}': '2026-12-10' for n in range(147, 212)})
DAYS.update({f'IM-{n}': '2026-12-11' for n in range(212, 225)})
DAYS.update({f'IM-{n}': '2026-12-12' for n in range(225, 283)})
DAYS.update({f'IM-{n}': '2026-12-13' for n in range(283, 495)})
DAYS.update({f'IM-{n}': '2026-12-14' for n in range(495, 510)})
DAYS.update({f'IM-{n}': '2026-12-14' for n in range(510, 517)})
DAYS.update({f'IM-{n}': '2026-12-15' for n in range(517, 522)})   # 질문 12-14, 답 12-15 (IM-504~IM-509는 choineiu24 계정 커밋 전)
DAYS.update({f'IM-{n}': '2026-12-16' for n in range(522, 531)})   # 감사 기록 조회, 질문 때 IM-517~IM-525
DAYS.update({f'IM-{n}': '2026-12-16' for n in range(531, 534)})   # 고객 10 정적 쪽
DAYS.update({f'IM-{n}': '2026-12-16' for n in range(534, 538)})   # 고객 11 수신 동의
DAYS.update({f'IM-{n}': '2026-12-16' for n in range(538, 544)})   # 관리자 01 기반
DAYS.update({f'IM-{n}': '2026-12-16' for n in range(544, 552)})   # 영업일 달력·외부 업체, 질문 때 IM-538~IM-545
DAYS.update({f'IM-{n}': '2026-12-16' for n in range(552, 558)})   # 관리자 02 주문
DAYS.update({f'IM-{n}': '2026-12-16' for n in range(558, 566)})   # 관리자 화면용 데모 주문, 열람 사유 칸, 관리자 03 결제
DAYS['IM-574'] = '2026-12-16'   # 관리자 03 결제 처리 확인 방식, 질문 때 IM-566
DAYS['IM-575'] = '2026-12-16'   # 관리자 03 상세 쪽의 탭
DAYS.update({f'IM-{n}': '2026-12-16' for n in range(576, 581)})   # 관리자 04 출고·배송
DAYS.update({f'IM-{n}': '2026-12-16' for n in range(581, 587)})   # 관리자 05 재고
DAYS.update({f'IM-{n}': '2026-12-16' for n in range(587, 593)})   # 관리자 06 창고 이동·세트 풀기·되묶기
DAYS.update({f'IM-{n}': '2026-12-16' for n in range(566, 574)})   # 공통코드·정책값, 질문 때 IM-552~IM-559 (bellashoes24 계정 질문, hotshin24 계정 반영)
DAYS.update({f'IM-{n}': '2026-12-17' for n in range(593, 600)})   # 관리자 07 상품 등록·검수
DAYS.update({f'IM-{n}': '2026-12-17' for n in range(600, 611)})   # 1차 배치 작업 8개 (IM-593~IM-599는 관리자 07)
DAYS.update({f'IM-{n}': '2026-12-17' for n in range(611, 619)})   # 관리자 08 (IM-618 실측 규칙 포함) 상품 이미지·수정 검수·판매 상태·세트 구성
DAYS.update({f'IM-{n}': '2026-12-17' for n in range(626, 632)})   # 관리자 09 가격 변경 요청·결재
DAYS.update({f'IM-{n}': '2026-12-17' for n in range(639, 645)})   # 관리자 10 상품 마스터
DAYS.update({f'IM-{n}': '2026-12-17' for n in range(658, 664)})   # 관리자 11 창고·로케이션·기초 재고·재고 등급 기준
DAYS.update({f'IM-{n}': '2026-12-17' for n in range(677, 683)})   # 관리자 12 회원 관리
DAYS.update({f'IM-{n}': '2026-12-17' for n in range(697, 705)})   # 관리자 13 운영 설정 (질문 때 IM-683~IM-690)
DAYS.update({f'IM-{n}': '2026-12-17' for n in range(705, 709)})   # 회원·주문 개인정보 다운로드 버튼
DAYS.update({f'IM-{n}': '2026-12-18' for n in range(716, 722)})   # 관리자 14 운영 (배치·알림, 질문 때 IM-709~IM-714)
DAYS.update({f'IM-{n}': '2026-12-18' for n in range(722, 728)})   # 관리자 15 계정·역할
DAYS.update({f'IM-{n}': '2026-12-18' for n in range(729, 735)})   # 관리자 16 감사 기록
DAYS.update({f'IM-{n}': '2026-12-18' for n in range(739, 746)})   # 관리자 17 통계
DAYS.update({f'IM-{n}': '2026-12-18' for n in range(746, 749)})   # 상품 보관 정리 (질문 때 IM-739~IM-741)
DAYS['IM-728'] = '2026-12-18'   # 출고 상세의 반품 확인
DAYS.update({f'IM-{n}': '2026-12-18' for n in range(735, 739)})   # 시스템 매일 검증 (질문 때 IM-729~IM-732)
DAYS.update({f'IM-{n}': '2026-12-17' for n in range(709, 715)})   # 1차 전체 흐름 통합 테스트
DAYS['IM-715'] = '2026-12-18'   # 판매 시작 전이
DAYS.update({f'IM-{n}': '2026-12-17' for n in range(619, 626)})   # 창고·로케이션, 기초 재고, 질문 때 IM-611~IM-617
DAYS.update({f'IM-{n}': '2026-12-17' for n in range(670, 677)})   # 회원 수동 등급, 질문 때 IM-658~IM-664
DAYS.update({f'IM-{n}': '2026-12-17' for n in range(690, 697)})   # 회원·주문 개인정보 다운로드
DAYS.update({f'IM-{n}': '2026-12-17' for n in range(650, 658)})   # 결제·출고 엑셀, 배치 작업 운영 칸
DAYS.update({f'IM-{n}': '2026-12-17' for n in range(632, 639)})   # 재고 등급 기준 API
DAYS.update({f'IM-{n}': '2026-12-18' for n in range(749, 753)})   # 고객 12 오류·빈 쪽
DAYS.update({f'IM-{n}': '2026-12-18' for n in range(753, 757)})   # 관리자 18 오류 쪽
DAYS.update({f'IM-{n}': '2026-12-18' for n in range(765, 768)})   # 관리자 19 넓은 화면 점검
DAYS.update({f'IM-{n}': '2026-12-18' for n in range(768, 773)})   # 고객 13 유입 경로 수집 · 관리자 20 유입 경로 통계
DAYS.update({f'IM-{n}': '2026-12-18' for n in range(782, 787)})   # 관리자 21 가격 변경 엑셀 업로드
DAYS.update({f'IM-{n}': '2026-12-18' for n in range(790, 795)})   # 관리자 22 공급 기한 목록
DAYS.update({f'IM-{n}': '2026-12-18' for n in range(757, 765)})   # 가입 유입 경로 (질문 때 IM-753~IM-760)
DAYS.update({f'IM-{n}': '2026-12-18' for n in range(773, 782)})   # 가격 변경 엑셀 업로드 (질문 때 IM-765~IM-773)
DAYS.update({f'IM-{n}': '2026-12-18' for n in range(787, 790)})   # 잠금 조회 스냅샷 점검 (질문 때 IM-782~IM-784)
DAYS.update({f'IM-{n}': '2026-12-19' for n in range(795, 803)})   # 출발 전 되돌리기 (작업 취소, 출발 전 취소, 송장 재발번)
DAYS.update({f'IM-{n}': '2026-12-19' for n in range(803, 807)})   # 관리자 23 좁은 화면 넘침과 꺾임
DAYS.update({f'IM-{n}': '2026-12-19' for n in range(807, 813)})   # 관리자 24 출발 전 되돌리기
DAYS.update({f'IM-{n}': '2026-12-19' for n in range(840, 850)})   # 프론트엔드 자동 테스트 1단계
DAYS.update({f'IM-{n}': '2026-12-19' for n in range(821, 829)})   # 출고 확정 무효와 출고 일시 정정, 질문 때 IM-807~IM-814
DAYS.update({f'IM-{n}': '2026-12-19' for n in range(829, 840)})   # 1차 경계 질문 (bellashoes24, 경위는 시스템 SY-80)
DAYS.update({f'IM-{n}': '2026-12-19' for n in range(851, 859)})   # 비어 있던 작은 기능 4개 (reviewelio24)
DAYS.update({f'IM-{n}': '2026-12-19' for n in range(859, 866)})   # 탈퇴 회원 주문 정보 분리 보관 (choineiu24)
DAYS.update({f'IM-{n}': '2026-12-19' for n in range(866, 873)})   # 배송 지연 안내·비주문 출고·신고 가액 (choineiu24 질문, bellashoes24 마무리)
DAYS.update({f'IM-{n}': '2026-12-19' for n in range(873, 881)})   # 결제 반복 실패 제한, PG 설정 API
DAYS.update({f'IM-{n}': '2026-12-20' for n in range(925, 955)})   # 소셜 로그인 1차 (회원 C-309), IM-931 동의 화면 작은 창, IM-932 가입 첫 화면, IM-933~IM-937 관리자 28 오늘 요약·표, IM-938~IM-942 관리자 29 홈, IM-943~IM-947 관리자 30 색·그래프, IM-948 관리자 31 셀렉트, IM-949~IM-950 관리자 32 결제·환불 조건, IM-951~IM-953 관리자 33 대시보드, IM-954 고객 16 주문 조회
DAYS.update({f'IM-{n}': '2026-12-20' for n in range(955, 958)})   # 고객 17 Address Book·체크아웃 저장 주소 (nif, 회원 C-311 A)
DAYS['IM-958'] = '2026-12-21'   # 관리자 35 반품 목록 (choineiu24)
DAYS.update({f'IM-{n}': '2026-12-21' for n in range(959, 970)})   # 1차 안정화 파기 묶음·정책값·확인 (hotshin24 1번 세션, 질문 때 P1~P8·C1~C3)
DAYS['IM-881'] = '2026-12-19'   # CI가 도는 때 다시 정함 (IM-848 B 변경)
DAYS.update({f'IM-{n}': '2026-12-19' for n in range(882, 886)})   # 회원 계정 대신 처리 (choineiu24)
DAYS.update({f'IM-{n}': '2026-12-19' for n in range(886, 893)})   # 관리자 25 PG 설정, 주문 재판매 의심·재고 불량 전환, 고객 상품 메타 정보 (hotshin24, 질문 때 번호 없음)
DAYS.update({f'IM-{n}': '2026-12-19' for n in range(893, 901)})   # 1차 백엔드 남은 11개 중 질문 8개 (choineiu24 질문, ddh096200 마무리, 질문 때 질문 1~8)
DAYS.update({f'IM-{n}': '2026-12-19' for n in range(901, 907)})   # 1차 마무리 프론트: 회원 대신 처리·유출 대응·운영 단추·재출시 연결·세트 링크 (hotshin24)
DAYS.update({f'IM-{n}': '2026-12-20' for n in range(907, 911)})   # 관리자 27 출고 확정 무효·출고 일시 정정 (hotshin24)
DAYS.update({f'IM-{n}': '2026-12-20' for n in range(911, 917)})   # 매출 규모 대용량 DB (hotshin24)
DAYS.update({f'IM-{n}': '2026-12-20' for n in range(917, 925)})   # 대용량 사이트 정리·고객 사이트 웹접근성 (hotshin24)
DAYS.update({f'IM-{n}': '2026-12-21' for n in range(970, 975)})   # 회원 → 재고 잠금 순서·잠금 충돌 재시도 (3번 세션)
DAYS.update({f'IM-{n}': '2026-12-22' for n in range(990, 992)})   # 결제 완료 일시·회원 가입일 인덱스 (2번 세션)
DAYS['IM-992'] = '2026-12-24'   # 쓰지 않는 정책값 9개 수정 막기 (질문 1번 세션 Q31, 반영 2번 세션)
DAYS['IM-1110'] = '2026-12-24'   # 주문 요청 내용 해시에서 받는 사람 정보를 뺌 (7번 세션, 질문 없이 수정)
DAYS.update({'IM-993': '2026-12-24'})   # 도서산간 주문 차단 (2번 세션)
DAYS.update({'IM-1090': '2026-12-24', 'IM-1091': '2026-12-24'})   # AI 매출 비교 결함 (11번 세션, 질문 없이 수정)
DAYS.update({f'IM-{n}': '2026-12-24' for n in (1021, 1026, 1027, 1028, 1029, 1030)})   # 오류 로그·탈퇴 회원 AI 기록·끝난 답의 확인·긴 숫자·재발송 결품·관리자 질문의 전화번호 (3번 세션)
DAYS.update({f'IM-{n}': '2026-12-24' for n in range(1000, 1009)})   # AI 화면·결제 결과 불명·출고 마감 표시 (6번 세션)
CHANGED = {'IM-56': '2026-12-19 IM-839 A로 라우팅·카드사 계약·코드 대응 행을 손 SQL이 아니라 관리자 API와 화면으로 등록한다. PG 설정 테이블에서 읽는 것은 그대로다. 아래 본문은 당시 기록이다.',
           'IM-42': '2026-12-16 IM-568 A로 "n개 남음" 기준값을 설정 파일이 아니라 공통코드 정책값에서 읽는다. 값 5개는 그대로다. 아래 본문은 당시 기록이다.',
           'IM-67': '2026-12-16 IM-549 A로 택배사를 업체 ID가 아니라 업체 코드(`shop.delivery.carrier-vendor-cd`)로 찾는다. 어댑터 모양은 그대로다. 아래 본문은 당시 기록이다.',
           'IM-182': '2026-12-17 IM-618 A로 소분류에 측정 부위가 없으면(잡화 등) 검수 요청 때 사이즈별 실측을 요구하지 않는다. 검사하는 때는 그대로다. 아래 본문은 당시 기록이다.',
           'IM-285': '2026-12-13 IM-292 A(다시 확인한 질문)로 출발 때 넘기는 재고 확보는 결제가 끝난 것만이다. 결제 대기 확보는 출발 창고에 남는다. 아래 본문은 당시 기록이다.',
           'IM-371': '2026-12-15 IM-518 A로 비밀번호 재설정 링크의 기본 주소가 `/account/reset-password`에서 `/reset-password`로 바뀌었다. 주소 뒤에 토큰을 붙이는 방식은 그대로다. 아래 본문은 당시 기록이다.',
           'IM-392': '2026-12-13 IM-460 A(주문 OC-373 B)로 무료배송 기준을 채워 배송비를 면제받은 주문이 반품 뒤 기준 아래로 내려가면, 면제받은 기본 배송비를 그 반품 환불에서 한 번 뺀다. 상품 금액 계산식은 그대로다. 아래 본문은 당시 기록이다.',
           'IM-403': '2026-12-13 IM-456 A(주문 OC-376 A)로 보류와 해제를 주문 처리 기록에도 1행씩 남긴다. 관리자 작업 로그는 그대로 남긴다. 아래 본문은 당시 기록이다.',
           'IM-405': '2026-12-13 IM-456 A(주문 OC-376 A)로 바꾸기 전 배송지를 주문 처리 기록에 암호문으로 남긴다. 작업 로그에 바뀐 항목 이름만 남기는 것은 그대로다. 아래 본문은 당시 기록이다.',
           'IM-592': '2026-12-19 IM-906 A로 데모 세트를 고객 앱에 공개한다. 부산 재고와 이동 5건은 그대로다. 아래 본문은 당시 기록이다.',
           'IM-617': '2026-12-20 시안 상품을 모두 올리면서 원피스 판매 중지 데모 단계를 뺐다(질문 없이 사용자 지시 "사이트에 상품 다 올려."를 옮긴 것). 나머지 데모 단계는 그대로다. 아래 본문은 당시 기록이다.',
           'IM-770': '2026-12-20 IM-910 A로 기기 운영체제를 가입뿐 아니라 회원 주문에도 보낸다. 판정 방법은 그대로다. 아래 본문은 당시 기록이다.',
           'IM-941': '2026-12-20 IM-947 A로 오른쪽 칸의 바로가기를 뺐다. 내 정보와 실패 목록은 그대로다. 아래 본문은 당시 기록이다.',
           'IM-458': '2026-12-21 IM-959 A·IM-960 A·IM-961 A로 500건 묶음을 대상이 없을 때까지 반복하고(마감 = 작업 행 실행 한도 − 5분, 남으면 남은 건수 기록), 지울 수 없는 주문 다음 ID부터 계속 보며, 건너뜀은 성공으로 끝내고 앞 10건 주문번호를 결과 요약에 남긴다. 재고 확보를 남겨 두는 것은 재고 8-9 B를 따른 것이라 그대로다(IM-967 확인). 아래 본문은 당시 기록이다.',
           'IM-459': '2026-12-21 IM-959 A·IM-962 A로 500건 묶음을 대상이 없을 때까지 반복하고, 출고 개인정보 파기도 500행 묶음마다 커밋한다. 아래 본문은 당시 기록이다.',
           'IM-848': '2026-12-19 IM-881 B로 main 푸시 가운데 backend/·frontend/·db/ 아래 파일이나 워크플로 파일이 바뀐 푸시에서만 돈다. 문서만 바꾼 푸시는 건너뛴다. 아래 본문은 당시 기록이다.',
           'IM-234': '2026-12-17 IM-601 A로 최대 3번은 관리자가 다시 보낸 것만 센다. 배치의 자동 재발송 3번은 따로 센다. 아래 본문은 당시 기록이다.',
           'IM-232': '2026-12-17 IM-602 A로 계약 서면은 자동 재발송이 남아 있는 동안 최종 실패 알림을 보내지 않는다. 다른 법정 통지는 그대로다. 아래 본문은 당시 기록이다.',
           'IM-561': '2026-12-16 IM-575 A로 탭은 목록 3개(결제·환불 요청·예외 처리함)에만 두고 결제 상세·환불 요청 상세에서는 뺐다. 아래 본문은 당시 기록이다.',
           'IM-445': '2026-12-15 관리자 AD-52 A(역할 사용 재개 이력 유형 `ROLE_RESUMED`)를 받아 재개는 작업 로그 대신 권한 변경 이력 1행을 남긴다. 본문 사유는 없어도 되고 없으면 권한 구조 변경이다. 아래 본문은 당시 기록이다.',
           'IM-462': '2026-12-13 IM-467 A로 시안처럼 팝업이 기본이 되었다. 헤더 Sign in·장바구니 Checkout이 팝업을 열고, /login·/join 주소로 바로 들어오면 같은 폼을 쪽으로 보인다. 아래 본문은 당시 기록이다.',
            'IM-355': '2026-12-13 IM-363 B로 성별 조건은 그 성별 상품만 돌려준다. 공용 상품은 성별 조건이 없을 때(All)만 보인다. 아래 본문은 당시 기록이다.',
           'IM-353': '2026-12-13 IM-360~IM-362로 순서를 시안처럼 남성 → 여성으로, View all 링크를 빼고, 헤더를 히어로 위에 겹치고(IM-361 A), 문구를 시안 구성으로 새로 썼다(IM-362 B). 아래 본문은 당시 기록이다.',
           'IM-326': '2026-12-13 IM-331 A로 법인세 신고기한을 다음 해 04-30으로 고쳤다(공통코드 CM-52 A, 외부감사 법인 신고기한 연장). 2027년 출고 행은 2033-04-30 뒤에 지운다. 아래 본문은 당시 기록이다.',
           'IM-158': '2026-12-13 IM-324 A·IM-325 A로 스타일 전체 특가도 앞당기기·처음 종료 정하기를 받는다(상품 PC-345 A). '
                     '새 복귀 행을 서버가 만들고, 앞당기기는 기존 복귀 행을 다른 변경으로 대체 철회, 결재 없음. 아래 본문은 당시 기록이다.',
           'IM-266': '2026-12-13 IM-323 A로 판매 중지 사유에 `LEGAL_ISSUE`(법령 위반·리콜)를 더해 6개다(상품 PC-346 A). 아래 본문은 당시 기록이다.',
           'IM-7': '2026-12-08 IM-115 A로 관리자는 JWT를 쓰지 않고 관리자 설계(AD-15 A)대로 DB 세션 쿠키(`SYS_ADMIN_SESSION`) + CSRF(IM-123 A)로 바꿨다. 관리자 JWT 키·설정은 지웠다. 회원 부분(짧은 JWT + DB 리프레시 토큰)은 그대로다. 아래 본문은 당시 기록이다.',
           'IM-120': '2026-12-13 IM-313 A로 시드는 1차 관리자 메뉴 전부(역할 8, 권한 55, 역할별 권한 113, AD-45 A)를 넣고, '
                     '권한 이름은 관리자 메뉴 체계(AD-36 A)대로 바꿨다(`SHIPMENT` → `DLV_SHIPMENT`). 아래 본문은 당시 기록이다.',
           'IM-281': '2026-12-13 IM-313 A로 권한 이름이 (`INV_STOCK`, `WRITE`)로 바뀌었다(관리자 AD-36 A, 재고 조정 메뉴는 재고 현황 메뉴에 합침). 아래 본문은 당시 기록이다.',
           'IM-304': '2026-12-13 IM-314 A로 승인 권한 이름이 (`INV_STOCK`, `APPROVE`)로 바뀌었다(관리자 메뉴 체계 AD-36 A에 동작을 더함, 관리자 설계 넘김). '
                     '최고 관리자 역할에만 주는 것은 그대로다. 아래 본문은 당시 기록이다.',
           'IM-84': '2026-12-07 재고 IC-518 B(다른 계정 구현 넘김 받기, `983be4e`)로 피킹 결품 때 정상 수량을 그대로 두지 않고 같은 트랜잭션에서 실사 조정 원장(세부 사유 `PICK_SHORTAGE`, 키 `DLV_PICK:{출고 요청 상품 ID}:{결품 통지 번호}:{현재고 ID}`)으로 정상 −n 한다. 구현은 IM-97~IM-100으로 바꿈. 아래 본문은 당시 기록이다.'}


def load():
    recs = []
    for blk in open(os.path.join(H, 'decision.txt'), encoding='utf-8').read().split('@@')[1:]:
        lines = blk.split('\n'); no = lines[0].strip(); f = {}; opts = []; key = None; buf = []
        def flush():
            if key is None: return
            txt = '\n'.join(buf).strip('\n')
            if key.startswith('opt'):
                m, p, c = txt.split('\n'); opts.append((key[4:], m, p, c))
            else: f[key] = txt
        for ln in lines[1:]:
            if ln.startswith('#'):
                flush(); k, _, v = ln[1:].partition(' ')
                if k == 'opt': key = 'opt ' + v; buf = []
                else: key = k; buf = [v] if v else []
            else: buf.append(ln)
        flush()
        recs.append((no, f['title'], f['target'], f['what'], f['ex'], opts, f['rec'], f['reason'].replace('\n', ' '),
                     f['choice'], f['answer'], f['apply'].replace('\n', ' ')))
    return recs


def plain(h):
    """사용자에게 묻지 않은 결함 수정: 빈 선택지 표와 "추천 없음", "추천과 다른 선택이다"를 뺀다"""
    h, n = re.subn(r'<table><tr><th[^>]*>선택지</th>.*?</table><div><b>추천 없음\.</b></div>', '', h, flags=re.S)
    assert n == 1
    return h.replace('<p><b>추천과 다른 선택이다.</b></p>', '')


def main(out):
    os.makedirs(out, exist_ok=True)
    for c in load():
        no, ti, tg = c[0], c[1], c[2]
        day = DAYS.get(no, DAY)
        meta = f'자체 브랜드 패션 온라인몰 DB 설계 · 구현 결정 · {tg.replace("`", "")} · {day} 대화로 결정'
        body = (f'<h1>구현 결정 {no}. {il(ti)}</h1><div class="meta">{meta}</div>'
                '<div class="box">질문, 설명·예시, 선택지, 추천 이유는 당시 대화 원문 그대로이고, 반영은 답을 받은 뒤 알린 내용이다. '
                '굵은 기호가 추천안, 파란 행이 고른 안이다. 2026-12-05 사용자 답 "a"(IM-9 A)로 대화 원문을 옮겨 적었다(대화의 제목 줄은 굵은 글씨로).</div>'
                + (f'<div class="box" style="border:2px solid #c00;color:#900"><b>변경 안내</b><br>{il(CHANGED[no])}</div>' if no in CHANGED else '') + (one(c) if c[5] else plain(one(c))))
        pad = re.sub(r'-(\d)$', r'-0\1', no)
        n = f"구현결정_{pad}_{re.sub(r'[^0-9A-Za-z가-힣]', '', ti)}"
        open(os.path.join(out, n + '.html'), 'w', encoding='utf-8').write(
            f'<!doctype html><html lang="ko"><head><meta charset="utf-8"><title>구현 결정 {no}. {il(ti)}</title>'
            f'<style>{CSS}{EXTRA_CSS} code{{overflow-wrap:break-word;word-break:break-word}}</style></head><body>{body}</body></html>')
        print(n)


if __name__ == '__main__':
    main(sys.argv[1])
