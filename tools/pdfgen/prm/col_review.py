# 프로모션(PRM) 컬럼 검토 결정 기록 (PM-n, 2026-12-06). clm/col_review.py 방식.
# 질문 원문은 줄이지 않고 orig/*.md(대화에서 낸 메시지 그대로)에 두고, 이 파일이 그 원문을 질문별로 나눠 결정 튜플을 만든다.
#   orig/0_패턴검토.md: 패턴 검토 원문 (PM-1 경위에 붙임)
#   orig/1_그룹1.md ~ 9_그룹8.md: PM-1~PM-41 결정 단계 질문 원문 (그룹 6은 6-1·6-2 두 메시지, 그룹 1 메시지에 전체 질문 목록)
#   orig/10_반영범위.md: 답을 모두 받은 뒤 알린 반영 범위·제안 4개 (PM-41 반영 칸에 붙임, 답 "반영해")
#   orig/13_넘김질문1.md, 14_넘김질문2.md: 프로모션 넘김 받기 1 질문 원문 (2026-12-06, 상품 PC-320~PC-323·주문 OC-343~OC-345·PM-48~PM-49, 13은 그룹 1 상품 메시지(질문 목록), 14는 그룹 2 메시지, PM 결정은 14에서 읽음)
#   orig/11_법률그룹1.md, 12_법률그룹2.md: 법률 검토 질문 PM-42~PM-47 원문 (2026-12-06, 그룹 "법률 1"·"법률 2", 앞 메시지에 법령 대조 결과와 질문 목록)
# 튜플: (번호, 제목, 대상, 경위(마크다운 원문), 선택지[(기호, 방식, 장점, 단점)], 추천, 이유, 선택, 답변, 반영)
# 사용: python3 col_review.py <출력.html>  (render.py가 C를 읽어 범위 PM-1~PM-n을 표시한다)
import sys, os, html, re
HERE = os.path.dirname(os.path.abspath(__file__))
def _rd(n): return open(os.path.join(HERE, 'orig', n), encoding='utf-8').read()
ORIG = {k: _rd(n) for k, n in [(0, '0_패턴검토.md'), (1, '1_그룹1.md'), (2, '2_그룹2.md'), (3, '3_그룹3.md'), (4, '4_그룹4.md'),
                                (5, '5_그룹5.md'), (6, '6_그룹6-1.md'), (7, '7_그룹6-2.md'), (8, '8_그룹7.md'), (9, '9_그룹8.md'), (10, '10_반영범위.md'),
                                (11, '11_법률그룹1.md'), (12, '12_법률그룹2.md'),
                                (13, '13_넘김질문1.md'), (14, '14_넘김질문2.md')]}
ANS = {1: 'a, a, a, a, a, a', 2: 'a, a, a, b, b, a', 3: 'a, a, b,', 4: 'a, a, a, a, a', 5: 'a, a, b, a, a,', 6: 'a, a, a, a', 7: 'a, b, a, b', 8: 'a, a, b,', 9: 'a, a, a, a, a', 11: 'a, a, a,', 12: 'a, a, a', 14: 'a, a, a, a, a'}
ANS_SEL = {14: ['A', 'A']}  # 그룹 2 답 5개 중 PM-48·PM-49 (앞 3개는 주문 OC-343~OC-345)
GNAME = {1: '할인 정의', 2: '쿠폰 발급·사용', 3: '쿠폰 사후 처리', 4: '대상·제외', 5: '중복·주문 반영', 6: '적립·결제 수단·사은품 (6-1)', 7: '기획전·캠페인 (6-2)', 8: '한도·동시성', 9: '이력·보관', 11: '법률 검토 표시·광고', 12: '법률 검토 알림·개인정보·기록', 14: '넘김 받기 1 주문·프로모션'}
GLABEL = {6: '6-1', 7: '6-2', 8: '7', 9: '8', 11: '법률 1', 12: '법률 2', 14: '넘김 2'}
P_, TG, MC, MH, CP, CI, CA = '`PRM_DISCOUNT_POLICY`', '`PRM_DISCOUNT_POLICY_TARGET`', '`PRM_MEMBER_COUPON`', '`PRM_MEMBER_COUPON_HIST`', '`PRM_COUPON_PACK`', '`PRM_COUPON_PACK_ITEM`', '`PRM_CAMPAIGN`'
TARGET = {
 'PM-1': f'{P_} 구조', 'PM-2': f'{P_} `DISCOUNT_POLICY_TYPE_CD`', 'PM-3': f'{P_} 혜택 그룹', 'PM-4': f'{P_} `MIN_PURCHASE_AMT`', 'PM-5': f'{P_} 기간 그룹, {MC} 기간 사본',
 'PM-6': f'{P_} `PROMOTION_NO`, 이름·표시 그룹', 'PM-7': f'{MC} `COUPON_STATUS_CD`, 예약·사용 사본', 'PM-8': f'{MH}', 'PM-9': f'{MC} `ISSUE_ROUTE_CD`, 근거 ID, {P_} `DEFAULT_ISSUE_METHOD_CD`',
 'PM-10': f'{P_} `PUBLIC_COUPON_CD`', 'PM-11': f'{CP}, {CI}', 'PM-12': '주문 예약·확정·환원, 잠금 순서', 'PM-13': '쿠폰 복원', 'PM-14': f'{MC} 회수, 병합',
 'PM-15': '주문 장바구니 `SELECTED_MEMBER_COUPON_ID` FK', 'PM-16': f'{TG}', 'PM-17': '상품 `COUPON_EXCLUDED_YN` 적용 범위', 'PM-18': '등급 할인 제외 판정, 정책값', 'PM-19': f'{P_} 회원 조건 그룹',
 'PM-20': '판매 채널 조건', 'PM-21': '프로모션 판정 순서', 'PM-22': '사은품 행사 판정 순서', 'PM-23': '상품 표시 가격 캐시 (상품 넘김)', 'PM-24': f'{TG} 구성 그룹', 'PM-25': f'{P_} 중복 그룹',
 'PM-26': f'{P_} 이벤트 적립 그룹', 'PM-27': f'{P_} 결제 수단 조건 그룹', 'PM-28': '결제 `MERCHANT_FUNDED_EXTERNAL_PROMOTION_CD` 값 목록', 'PM-29': f'{P_} 사은품 그룹',
 'PM-30': f'기획전 소속, {P_} `EXHIBITION_ID`', 'PM-31': f'{CA}', 'PM-32': '재고 안전 재고 변경 이력 기획전 ID (재고 넘김)', 'PM-33': f'{MC} UTM',
 'PM-34': f'{P_} `MAX_ISSUE_QTY`, `ISSUED_QTY`', 'PM-35': f'{P_} 1인 한도', 'PM-36': f'{P_} 예산 그룹', 'PM-37': '정책 변경 범위, 데이터 변경 로그', 'PM-38': f'{P_} 결재 그룹',
 'PM-39': f'{P_} 운영 그룹, 논리 삭제', 'PM-40': '보관·삭제', 'PM-41': '테이블 7개, 차수',
 'PM-42': '즉시 할인 표시 비교 기준가 (상품 넘김)', 'PM-43': f'{P_} `NOTICE_DESC` (사은품 행사)', 'PM-44': '즉시 할인 표시 가격 캐시 종료 (상품 넘김)',
 'PM-45': '쿠폰 알림 종류 (알림 넘김)', 'PM-46': f'{MC}, {MH} 탈퇴 확정 삭제', 'PM-47': f'{P_} 고객 표시 문구 변경 기록 (시스템 넘김)',
 'PM-48': f'{MC} 삭제 방식·보유 기간', 'PM-49': '클레임 정책명세 넘김(프로모션) 닫기',
}
REF = {
 'PM-1': '할인 정책 한 테이블 `PRM_DISCOUNT_POLICY`(후보)에 유형 코드, 유형별 필수·금지 컬럼은 테이블 수준 CHECK. 주문 `PROMOTION_ID`·`PAYMENT_METHOD_PROMOTION_ID`·사은품 근거는 같은 테이블을 가리키고 칸별 유형은 앱 검사 + 매일 검증(테이블 간 조건 행). 대상 매핑 하나를 모든 유형이 씀.',
 'PM-2': '유형 8개(`PRODUCT_COUPON`, `CART_COUPON`, `DELIVERY_FEE_COUPON`, `INSTANT_DISCOUNT`, `BUNDLE_DISCOUNT`, `PAYMENT_METHOD_DISCOUNT`, `FREEBIE`, `POINT_ACCRUAL`), 공통코드 `DISCOUNT_POLICY_TYPE`. 값 설명에 주문 칸.',
 'PM-3': '혜택 방식 3개(정액·정률·무료배송), 할인 금액 `DECIMAL(15,0)`, 할인율 `DECIMAL(4,1)` 퍼센트 숫자 0.1~100(CM-31 A), 최대 할인 금액, 원 미만 내림, 방식별 짝 CHECK, 무료배송은 배송비 쿠폰만 CHECK. 구간형은 정책 여러 개.',
 'PM-4': '`MIN_PURCHASE_AMT` 하나, 대상 상품 판매가 합계(적용 전) 기준, 0이면 조건 없음. 주문 3-8 C와 다르다고 설명에 적음.',
 'PM-5': '정책 시작·종료(쿠폰은 발급, 그 밖은 적용), 사용 기간 방식 2개(고정 종료 / 발급 후 n일)와 짝 컬럼, 회원 쿠폰에 사용 시작·만료 일시 사본. 반영 해석: 정책 기간 컬럼 하나를 쿠폰은 발급 기간, 그 밖의 유형은 적용 기간으로 씀.',
 'PM-6': '`PROMOTION_NO` UK, 형식은 반영 때 제안 1(`PRM` + YYMM + 순번 4자리, `VARCHAR(11)`, `GET_LOCK` 채번) CK, 재사용 금지(`SYS_RESERVED_KEY` 새 유형은 시스템 넘김), 관리 이름·고객 표시 이름·유의 사항.',
 'PM-7': '상태 5개(`AVAILABLE`, `RESERVED`, `USED`, `EXPIRED`, `REVOKED`), 예약·사용 주문 ID 사본(주문 삭제 순서 때문에 값 참조)과 일시, 상태 ⇔ 사본 CHECK.',
 'PM-8': '`PRM_MEMBER_COUPON_HIST`(후보): 사건 유형 8개, 이전·다음 상태, 주문·주문 상품·클레임 ID(값 참조), 병합 이동 전 회원, 행위자는 시스템 컬럼.',
 'PM-9': '회원 쿠폰 발급 경로 8개, 근거 쿠폰팩(복합 FK)·클레임(값 참조)·지급 관리자, 경로 ⇔ 근거 CHECK. 정책에 기본 발급 방식 4개.',
 'PM-10': '공용 쿠폰 코드 `PUBLIC_COUPON_CD` UK, 대문자·숫자 4~30자 CK, 코드 입력 방식 ⇔ 코드 CHECK. 1회용 코드 테이블 없음.',
 'PM-11': '`PRM_COUPON_PACK`(마스터, 논리 삭제)과 `PRM_COUPON_PACK_ITEM`(복합 PK 팩 × 적용 연월 × 정책, 장수). 회원 쿠폰이 (팩, 연월, 정책) 복합 FK로 구성 행을 가리킴(반영 해석).',
 'PM-12': '정책명세 "주문 예약·확정·환원" 조: 잠금 회원 → 주문 → 회원 쿠폰(ID 순), 조건부 UPDATE, 결제 완료 → 사용, 만료·실패 → 사용 가능 또는 만료, 사건마다 이력 1행.',
 'PM-13': '같은 행 `USED` → `AVAILABLE`, 만료 일시 그대로, 만료가 지났으면 복원하지 않음, 복원 이력 1행(클레임 ID 또는 취소 주문 ID). 배송비 쿠폰 전체 취소도 같음.',
 'PM-14': '회수 사유 4개(탈퇴·병합 한도·정책 중지·관리자 회수), 탈퇴 확정 트랜잭션 회수, 휴면 그대로, 병합은 `MEMBER_ID` 변경 + 병합 이동 이력(이동 전 회원 필수 CK). 회원 넘김. [변경] 같은 날 PM-46 A로 탈퇴 확정은 사용되지 않은 쿠폰을 회수하지 않고 행·이력을 지우게 바뀌어 회수 사유 `MEMBER_WITHDRAWN`을 뺐다.',
 'PM-15': '장바구니 `SELECTED_MEMBER_COUPON_ID` → `PRM_MEMBER_COUPON` FK(2차, `SET NULL` 없음, MY-9 A), 장바구니·주문서를 열 때 쓸 수 없으면 NULL(주문 넘김).',
 'PM-16': '`PRM_DISCOUNT_POLICY_TARGET`(후보): 대상 유형 5개 FK 배타 CHECK, 포함·제외(제외 우선), 생성 컬럼 `TARGET_KEY_ID` STORED와 UK (정책, 유형, 대상), FK 인덱스 5개(역조회).',
 'PM-17': '상품 `COUPON_EXCLUDED_YN`은 상품·장바구니 쿠폰에만. 정책명세 "대상과 제외" 조.',
 'PM-18': '한정판 상품 플래그, 발매 일수·할인율 자동 판정 정책값 `GRADE_EXCLUSION_RELEASE_DAYS` 7·`GRADE_EXCLUSION_DISCOUNT_RT` 50(반영 때 제안 2, 새 그룹 `PROMOTION_POLICY`, 상품 정책 그룹은 고치지 않음), 원천 표기는 주문 OC-266 A.',
 'PM-19': '정책 컬럼 4개(신규 가입 일수, 첫 구매만, 임직원 제외, 신규 혜택 제한 적용), 등급은 대상 매핑 회원 등급 행, 테스트 계정 늘 제외(정책명세).',
 'PM-20': '채널 컬럼 없음. 정책명세에 "모든 정책은 세 채널 공통" 항.',
 'PM-21': '정책명세 "중복과 판정 순서" 조: 배분 할인 금액 큰 것 → 종료 이른 것 → 정책 번호 작은 것.',
 'PM-22': '같은 조: 사은품 가액 큰 것 → 종료 이른 것 → 정책 번호 작은 것, 재고 없으면 대체 사은품.',
 'PM-23': '프로모션 쪽 컬럼 없음. 상품 넘김: 스타일 컬러 표시 가격 캐시·적용 정책 ID·갱신 일시, 정책 시작·종료·대상 변경 때 배치 갱신. [보완] 같은 날 PM-42 A(비교 기준가·기준 시점)와 PM-44 A(적용 종료 일시, 조회 때 비교)로 상품 캐시 넘김이 늘었다. [반영] 같은 날 상품 PC-320~PC-322로 상품 컬러 행에 비교 기준가·즉시 할인 캐시 컬럼.',
 'PM-24': '대상 매핑 행에 구성 그룹 번호·최소 수량(함께 구매 할인의 포함 상품 행만 CHECK), 금액 비율 배분, 짝 수만큼, 테이블 간 조건(구성 그룹 2개 이상).',
 'PM-25': '`GRADE_DISCOUNT_STACKABLE_YN`·`EMPLOYEE_DISCOUNT_STACKABLE_YN` 기본 Y.',
 'PM-26': '적립 계기 4개(반영 해석: 구매 확정, 리뷰 작성, 포토 리뷰 작성, 가입), 적립금 유효 개월, 금액은 혜택 컬럼 재사용, CHECK. 결제 넘김: 적립 원장 행 근거 정책 ID.',
 'PM-27': '조건 결제 수단(회원 `PAYMENT_METHOD` 재사용)·카드사(회원 `CARD_COMPANY`)·간편결제사(결제 `EASY_PAY_PROVIDER`, 질문의 "회원 그룹"은 결제 소유라 고쳐 적음), 가상계좌·계좌이체 거부 CHECK, 카드사·간편결제사 짝 CHECK.',
 'PM-28': '프로모션 쪽 컬럼 없음. 결제 넘김: 공통코드 그룹(결제 소유, 관리자 화면 수정 허용, ATTR 제공사·시작일·종료일). 소유는 반영 때 제안 3대로 지금 결제, 정산이 쓰면 `CMM`(정산 넘김).',
 'PM-29': '사은품 ID·대체 사은품 ID(FK 예정 `WMS_FREEBIE_ITEM` 후보)·증정 수량, 유형 CHECK, 대체 ≠ 사은품 CHECK, 둘 다 없으면 사은품 없이 주문(정책명세). [보완] 같은 날 PM-43 A로 사은품 행사는 유의 사항 필수 CHECK와 문구 앱 검사.'
   ' [보완] 2026-12-12 PM-151 A로 사은품·대체 사은품 칸은 창고 사은품 품목 `SCM_FREEBIE_ITEM`을 가리키는 FK다.',
 'PM-30': '`EXHIBITION_ID` 값 참조(전시 설계 때 FK), 주문 OC-45 C 닫힘은 주문 넘김, 전시 넘김. [반영] 같은 날 주문 OC-345 A로 장바구니·주문 상품 기획전 ID 설명. [반영] 2026-12-07 전시 PM-60 A로 FK → `PRM_EXHIBITION`(할인 정책 정의서를 함께 고침), PM-88 A로 정책이 남아 있으면 기획전 삭제 불가.',
 'PM-31': '`PRM_CAMPAIGN`(후보, 논리 삭제): 이름, 기간, 예산, 목표, 담당 관리자. 할인 정책 `CAMPAIGN_ID` FK. 상품 외부 게시 건·알림 광고 발송은 넘김. [반영] 같은 날 상품 PC-323 A로 외부 게시 건 `CAMPAIGN_ID` FK.',
 'PM-32': '재고 넘김: 안전 재고 변경 이력 기획전 ID 컬럼(값 참조, 전시 설계 때 FK).'
   ' [변경] 재고 IC-512 A로 칸을 두었고, 2026-12-10 재고 IC-524 A로 FK로 바꾸지 않고 값 참조 그대로 둔다(재고 매일 점검이 기획전이 있는지 대조).',
 'PM-33': 'UTM 컬럼 없음.',
 'PM-34': '`MAX_ISSUE_QTY`·`ISSUED_QTY`, 조건부 UPDATE, 한도 ≥ 누계 CK, 매일 검증(배치 넘김).',
 'PM-35': '`PER_MEMBER_ISSUE_LIMIT_QTY`·`PER_MEMBER_LIMIT_PERIOD_CD`(전체·연·월) 짝 CHECK, 인덱스 (정책, 회원, 발급 일시).',
 'PM-36': '예산·사용 금액 집계·집계 일시·초과 감지 일시, 집계 주기 정책값 `BUDGET_AGGREGATION_INTERVAL` 10분(제안 2), 초과면 사용 중지 사유 예산 초과 + 알림(배치·알림 넘김).',
 'PM-37': '정책명세 "정책 변경" 조, `ROW_VER`(화면 수정만), 시스템 넘김(`DATA_CHANGE_TARGET`). [보완] 같은 날 PM-47 A로 데이터 변경 대상에 고객 표시 이름·유의 사항도 넣는다(시스템 넘김).',
 'PM-38': '결재 필요 여부·상태 3개·작성 관리자·결재 관리자·처리 일시, 작성자 ≠ 결재자 CHECK, 정책값 `APPROVAL_DISCOUNT_RT_LIMIT` 50·`APPROVAL_BUDGET_AMT_LIMIT` [미정](제안 2).',
 'PM-39': '`USE_YN`·중지 사유 4개·상세·일시·발급분 회수 여부, 논리 삭제는 시작 전만, 회수 사유 정책 중지.',
 'PM-40': '테이블마다 삭제 방식·보유 기간 칸, 배치 넘김(미사용 쿠폰 1년 정리, 마스터 1년 정리), 주문 넘김(10년 삭제 배치 순서: 주문 상품 → 회원 쿠폰 이력 → 회원 쿠폰). [변경] 같은 날 PM-46 A로 탈퇴 확정 회원의 사용되지 않은 쿠폰은 1년을 기다리지 않고 바로 지우고, PM-47 A로 고객에게 보인 정책은 종료 + 6개월 전에는 지우지 않는다. [보완] 같은 날 PM-48 A로 주문 행이 가리키는 사용되지 않은 쿠폰은 미사용 1년 정리에서 빼고 주문 10년 삭제 때 지운다.',
 'PM-41': '테이블 7개 모두 2차, 이름 후보. 1차 DDL(63개)·구현 영향 없음. 주문 `PROMOTION_ID`가 `PRM_DISCOUNT_POLICY`를 가리킨다는 설명은 주문 넘김.',
 'PM-42': '프로모션 쪽 컬럼 없음. 상품 넘김: 표시 가격 캐시에 비교 기준가·기준 시점(정책 시작 또는 대상 추가 전 20일 안 최저 판매가, 지금 판매가가 더 높으면 그 최저가), 화면에 "○월 ○일 이전 20일 최저가 대비". 정책명세 "표시·광고" 조. 같은 고시 3-가(1)에 따라 상품 화면의 정가 대비 할인율도 정가가 20일 이상 팔린 가격이어야 한다는 점을 상품 넘김에 함께 적음.',
 'PM-43': '`PRM_DISCOUNT_POLICY` CHECK `DISCOUNT_POLICY_TYPE_CD <> FREEBIE OR NOTICE_DESC IS NOT NULL`, `NOTICE_DESC` 설명에 앱 검사(최소 구매 금액, 대체 사은품, 수량 한정이면 "소진 시 종료"). 정책명세 사은품 행사·표시·광고 조. 테스트 데이터 정책 301은 유의 사항이 있어 그대로.',
 'PM-44': '프로모션 쪽 컬럼 없음. 상품 넘김: 표시 가격 캐시에 적용 종료 일시, 상품 조회식이 지났으면 캐시 할인을 무시, 종료 시각 스케줄러 갱신(가격 반영과 같은 방식). 정책명세 "표시·광고" 조.',
 'PM-45': '프로모션 쪽 컬럼 없음. 알림 넘김: 알림 종류 `PRM_COUPON_ISSUED`(광고성, 2차)·`PRM_COUPON_EXPIRING`(정보성, 2차, 템플릿에 상품·행사 문구 금지, [확인 필요: 법무]). 정책명세 "표시·광고" 조와 `OPEN`.',
 'PM-46': '`PRM_MEMBER_COUPON`·`PRM_MEMBER_COUPON_HIST` 삭제 방식·보유 기간 칸, 회수 사유 값 `MEMBER_WITHDRAWN`을 뺌(회수 사유 3개, 이 뒤 코드 번호가 하나씩 당겨짐, 2차라 다른 도메인이 가리키지 않음), 정책명세 탈퇴 항, 회원 넘김(탈퇴 확정 트랜잭션), 테스트 데이터 생일 쿠폰 8803을 탈퇴 확정 회원 5에서 회원 3으로. [보완] 같은 날 PM-48 A로 주문 행이 가리키는 쿠폰은 탈퇴 확정 때 지우지 않고 주문 10년 삭제 때 지운다.',
 'PM-47': '`CUSTOMER_DISPLAY_NM`·`NOTICE_DESC` 설명, 할인 정책 삭제 방식·보유 기간 칸(고객에게 보였으면 종료 + 6개월 이상), 시스템 넘김(`DATA_CHANGE_TARGET`에 두 컬럼 이전·이후 값), 정책명세 정책 변경·보관 조.',
 'PM-48': '`PRM_MEMBER_COUPON` 삭제 방식·보유 기간 칸: 주문 행(주문 상품 상세 쿠폰 2칸, 주문 배송비 쿠폰)이 가리키는 쿠폰은 사용되지 않았어도 미사용 1년 정리와 탈퇴 확정 삭제에서 빼고 주문 10년 삭제 때 지움, 장바구니만 가리키면 장바구니 칸을 먼저 비우고 지움. `PRM_MEMBER_COUPON_HIST`도 같음. 정책명세 탈퇴·보관 항. PM-40·PM-46에 [보완]. 주문 OC-343 A와 짝(주문 넘김 [반영]).',
 'PM-49': '닫음. 클레임 넘김(프로모션) "쿠폰 복원(걸린 상품 전체 취소·반품, 유효기간 남음)과 고객 보상 쿠폰 발급 (CL-21 A, CL-31 A)"은 PM-13 A(같은 행 복원, 만료 지났으면 복원 안 함, 복원 이력)와 PM-9 A(발급 경로 `CLAIM_COMPENSATION` + 클레임 ID 값 참조)로 이미 반영됨. 클레임 정책명세 줄의 [반영] 표시는 wyffashion 계정이 그 파일을 고치는 중이라 그 계정 커밋 뒤에 붙인다.',
}
def _sections(md):
    out = []
    for m in re.finditer(r'^### (PM-\d+)\.? ([^\n]+)\n(.*?)(?=^### |^---|^# |\Z)', md, re.S | re.M):
        out.append((m.group(1), m.group(2).strip(), m.group(3).strip()))
    return out
def _opts(body):
    rows = [l for l in body.split('\n') if l.startswith('| ')]
    assert rows and (rows[0].startswith('| 선택지') or rows[0].startswith('| | 방식')), body[:80]
    o = []
    for l in [r for r in rows[1:] if not re.match(r'^\|\s*-', r)]:
        c = [x.strip() for x in l.strip().strip('|').split(' | ')]
        assert len(c) == 4, l
        o.append((c[0].strip('*'), c[1], c[2], c[3]))
    return o
def _rec(body):
    m = re.search(r'^\*\*추천:? ([A-C])[.:]\*\*(.*)\Z', body, re.M | re.S)
    return m.group(1), m.group(2).strip()
def _why(body):
    return re.split(r'\n\| 선택지', body)[0].strip()

C = []
_first = {}
GROUP_OF = {}  # 결정 번호 → 그룹 (util/split_decisions.py가 그룹 첫 결정을 찾을 때)
for g in list(range(1, 10)) + [11, 12, 14]:
    md_ = ORIG[g]; secs = _sections(md_); ans = ANS_SEL.get(g) or [x.strip().upper() for x in ANS[g].split(',') if x.strip()]
    assert len(secs) == len(ans), (g, len(secs), ans)
    head = md_.split('### PM-')[0].strip() if g != 14 else ORIG[13].split('## 그룹 1')[0].strip()
    for k, ((no, ti, body), a) in enumerate(zip(secs, ans)):
        rec, rs = _rec(body)
        rs = re.split(r'\n\n그룹 \d 답을 주시면', rs)[0].strip()  # 메시지 끝 안내 문장은 추천 이유가 아님
        why = _why(body)
        if k == 0:
            pre = f'[그룹 {GLABEL.get(g, g)} 질문 메시지 앞부분 원문]\n{head}\n\n[질문 원문]\n'
            if g == 14:
                pre = ('경위: choineiu24 계정, 프로모션 법률 검토 커밋(`5aad604`) 뒤 사용자 "다른 계정 검토하고 다음 작업 제안해(구현 범위 제외)" → 제안 A(프로모션 넘김 받기 1: 상품·주문 + 클레임 넘김 닫기) "a" → 질문 9개 그룹 2개(그룹 1 상품 PC-320~PC-323 답 "a, a, a, a", 그룹 2 주문 OC-343~OC-345·PM-48~PM-49 답 "a, a, a, a, a") (2026-12-06). 상품·주문 질문 원문은 각 도메인 결정 기록에 있다. 아래 앞부분은 그룹 1 메시지의 질문 목록 원문이다.\n\n' + pre)
            if g == 11:
                pre = ('경위: choineiu24 계정, 프로모션 커밋(`fcd4e8a`) 뒤 사용자 "프로모션 도메인 중 법률검토, 설계패턴, 용어집, 정책명세, 화면 중 빠진거 진행해." → 빠진 것은 법률 검토·용어집·화면이라 법률 검토부터 법령 원문(`docs/pdf/법률/`) 대조 → 빈 곳 6개를 질문 PM-42~PM-47 2개 그룹으로 (2026-12-06).\n\n' + pre)
            if g == 1:
                pre = ('경위: choineiu24 계정, 사용자 "다른 계정 검토하고 다음 작업 제안해(구현 단계 제외)" → 제안 D(프로모션 PRM 설계) "d" → 다른 도메인 결정·정책명세 넘김 사항을 모은 뒤 패턴 검토(아래 원문) → "다음 진행" → 결정 단계 질문 41개 8개 그룹(그룹 6은 6-1·6-2로 나눠 9개 메시지) (2026-12-06).\n\n'
                       '[패턴 검토 원문 (2026-12-06)]\n' + ORIG[0].strip() + '\n\n' + pre)
            why = pre + why
            _first[g] = no
        else:
            why = f'그룹 {GLABEL.get(g, g)}의 앞부분 원문은 {_first[g]} 경위.\n\n[질문 원문]\n' + why
        GROUP_OF[no] = g
        ref = REF[no]
        if no == 'PM-41':
            ref += '\n\n[답을 모두 받은 뒤 알린 반영 범위·제안 원문 (답 "반영해")]\n' + ORIG[10].strip()
        C.append((no, ti, TARGET[no], why, _opts(body), rec, rs, a, f'그룹 {GLABEL.get(g, g)} ({GNAME[g]}) 답 "{ANS[g]}" ({no} {a})' + (', 추천안' if a == rec else ''), ref))
assert [c[0] for c in C] == [f'PM-{i}' for i in range(1, len(C) + 1)], [c[0] for c in C]
CHANGED = {}

CSS = open(os.path.join(HERE, '..', 'ord', 'style.css'), encoding='utf-8').read().replace('size: A4 landscape', 'size: A4')
CSS += '\ncode { overflow-wrap:anywhere; } .md table { margin:4px 0 6px; } .md ul { margin:2px 0 2px 16px; padding:0; } .md h3, .md h4 { font-size:9.6pt; margin:8px 0 3px; font-weight:400; color:#1f4e79; }'
def il(s):
    s = html.escape(str(s)); p = s.split('`')
    s = ''.join(f'<code>{x}</code>' if i % 2 else x for i, x in enumerate(p))
    s = re.sub(r'\*\*(.+?)\*\*', r'<b>\1</b>', s)
    s = s.replace('&lt;br&gt;', '<br>')  # 표 칸 안 줄바꿈은 원문 그대로 <br>
    return re.sub(r'\[(확인 필요[^\]]*)\]', r'<span class="warn">[\1]</span>', s)
def md(text):  # 원문 마크다운을 그대로 HTML로 (제목, 목록, 표, 굵게, 코드)
    out = []; lines = text.split('\n'); i = 0
    while i < len(lines):
        l = lines[i]
        if l.startswith('|'):
            rows = []
            while i < len(lines) and lines[i].startswith('|'):
                rows.append([x.strip() for x in lines[i].strip().strip('|').split(' | ')]); i += 1
            t = '<table>' + '<tr>' + ''.join(f'<th>{il(x)}</th>' for x in rows[0]) + '</tr>'
            t += ''.join('<tr>' + ''.join(f'<td>{il(x)}</td>' for x in r) + '</tr>' for r in rows[2:])
            out.append(t + '</table>'); continue
        m = re.match(r'^( *)(?:- |\d+\. )(.*)$', l)
        if m:
            items = []
            while i < len(lines):
                m = re.match(r'^( *)(- |\d+\. )(.*)$', lines[i])
                if not m: break
                items.append((len(m.group(1)) // 2, (m.group(2) if m.group(2) != '- ' else '') + m.group(3))); i += 1
            s = ''; d = -1
            for lv, x in items:
                while d < lv: s += '<ul>'; d += 1
                while d > lv: s += '</ul>'; d -= 1
                s += f'<li>{il(x)}</li>'
            out.append(s + '</ul>' * (d + 1)); continue
        m = re.match(r'^(#{1,4}) (.*)$', l)
        if m: out.append(f'<h4>{il(m.group(2))}</h4>')
        elif l.strip() == '---': out.append('<hr>')
        elif l.strip(): out.append(f'<p style="margin:3px 0">{il(l)}</p>')
        i += 1
    return '<div class="md">' + ''.join(out) + '</div>'
def one(c):  # 결정 하나 (전체 기록과 결정별 PDF가 함께 씀)
    (no, ti, tg, why, opts, rec, rs, sel, ans, ref) = c
    b = []
    b.append(f'<h2 class="t">{no}. {il(ti)}</h2><table class="info"><tr><td>대상</td><td>{il(tg)}</td></tr><tr><td>경위·질문 원문</td><td>{md(why)}</td></tr></table>')
    b.append('<table><tr><th style="width:44px">선택지</th><th>방식</th><th>장점</th><th>단점</th></tr>')
    for (l, m, p, n) in opts:
        st = ' style="background:#e3eefb"' if l == sel else ''
        b.append(f'<tr{st}><td class="n"{" style=font-weight:700" if l == rec else ""}>{l}</td><td>{il(m)}</td><td>{il(p)}</td><td>{il(n)}</td></tr>')
    b.append(f'</table><p><b>추천: {rec}.</b> {il(rs)}</p>')
    b.append(f'<table class="info"><tr><td>선택</td><td>{sel or "답변 전"}</td></tr><tr><td>사용자 답변</td><td>{il(ans)}</td></tr><tr><td>반영</td><td>{md(ref)}</td></tr></table>')
    return ''.join(b)


if __name__ == '__main__':
    done = sum(1 for c in C if c[7])
    nb = sum(1 for c in C if c[7] != c[5])
    b = ['<h1>프로모션 (PRM) 컬럼 검토 결정 (PM-1~PM-%d)</h1>' % len(C),
         f'<div class="meta">자체 브랜드 패션 온라인몰 DB 설계 · MySQL 8.4 LTS (MY-1~MY-14) · 2026-12-06 · {done}개 결정, {len(C)-done}개 답변 전 · 추천과 다른 선택 {nb}개 (모두 추천안)</div>',
         '<div class="box">프로모션 도메인 테이블 7개(모두 2차)의 결정이다. 패턴 검토(축 8개, 세부 40개) 뒤 결정 단계에서 8개 그룹(그룹 6은 6-1·6-2)으로 물은 질문이다 (2026-12-06). '
         '패턴 검토 원문과 전체 질문 목록은 PM-1 경위에 있고, 질문 원문은 대화에서 낸 메시지를 줄이지 않고 옮겼다. 답을 모두 받은 뒤 알린 반영 범위와 제안 4가지(정책 번호 형식, 정책값 위치, 외부 적립 행사 코드 그룹 소유, 설계패턴 문서)는 PM-41 반영 칸에 있다. PM-42~PM-47은 같은 날 법률 검토(법령 원문 대조)에서 물은 질문이고 법령 대조 결과와 질문 목록은 PM-42 경위에 있다. PM-48~PM-49는 같은 날 프로모션 넘김 받기 1(상품 PC-320~PC-323, 주문 OC-343~OC-345와 함께)에서 물은 질문이고 질문 목록은 PM-48 경위에 있다. 굵은 기호가 추천안이고, 추천은 참고용이다. 고른 안은 파란 행이다.</div>',
         '<h2>목록</h2><table><tr><th>번호</th><th>제목</th><th>대상</th><th>추천</th><th>선택</th></tr>']
    for c in C:
        b.append(f'<tr><td class="n">{c[0]}</td><td>{il(c[1])}</td><td>{il(c[2])}</td><td class="n">{c[5]}</td><td class="n">{c[7] or "답변 전"}</td></tr>')
    b.append('</table>')
    for c in C:
        b.append(one(c))
    html_ = f'<!doctype html><html lang="ko"><head><meta charset="utf-8"><title>프로모션 컬럼 검토 결정</title><style>{CSS} body{{font-size:9.4pt}} h2.t{{page-break-before:auto;margin-top:22px}}</style></head><body>{"".join(b)}</body></html>'
    open(sys.argv[1], 'w', encoding='utf-8').write(html_)
    print(len(C))
