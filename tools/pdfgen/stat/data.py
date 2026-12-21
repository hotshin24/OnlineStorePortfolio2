# 통계(ST) 테이블·컬럼 정의 (제안, 확정 전). 운영 기반 묶음(SYS) 안의 새 부 "통계" (ST-1 A, DG-6 B).
# 근거: 통계 결정 ST-1~ST-38 (2026-12-10, 질문 원문 orig/*.md, ST-36~ST-38은 법률 검토), 선행결정 10·11·12, MY-7 A, MY-12 A. 테이블 이름은 후보다 (ST-2 A).
# 컬럼: (물리명, 한글 논리명, 영문 논리명, 타입, NULL(N=NOT NULL, Y=허용), 기본값, 제약, 설명)
# 테이블의 cols는 [(컬럼 그룹 이름, [컬럼...]), ...] 순서 그대로가 규칙 8 순서다 (8-C A: 그룹도 중요도 순).
ID = 'BIGINT'
TS = 'DATETIME(6)'
NOW = 'CURRENT_TIMESTAMP(6)'
AMT = 'DECIMAL(15,0)'

def amt(p, ko, en, desc, ck='CK (0 이상)'):
    return (p, ko, en, AMT, 'N', '0', ck, desc)

def cnt(p, ko, en, desc, ck='CK (0 이상)'):
    return (p, ko, en, 'INT', 'N', '0', ck, desc)

T = []
def table(**kw):
    kw.setdefault('idx', []); kw.setdefault('check', []); kw.setdefault('pii', False); kw.setdefault('ldel', False)
    T.append(kw)

_AGG = [
 ('AGGREGATED_AT', '통계 집계 일시', 'Statistics Aggregated At', TS, 'N', '', '',
  '이 행을 마지막으로 만든(다시 만든) 배치의 처리 시각 (ST-21 A). 재집계(ST-8 A)는 날짜 범위를 지우고 다시 넣으므로 시스템 컬럼 `CREATED_AT`도 같은 날 바뀐다. 예: 2026-12-11 01:30:12.'),
 ('BATCH_RUN_ID', '배치 실행 ID', 'Batch Run Identifier', ID, 'N', '', '값 참조 (FK 없음)',
  '이 행을 만든 배치 실행 `SYS_BATCH_RUN.BATCH_RUN_ID` (ST-21 A, 배치 BT-21 A의 값 참조). 숫자가 바뀐 이유를 실행 이력의 건수·파라미터와 바로 잇는다. 수동 재실행도 구분된다. 예: 5021.'),
]
_TEST = '테스트 계정 주문은 뺀다(회원 주문 상세의 주문 당시 사본 `ORDER_TEST_ACCOUNT_YN = Y`, ST-25 A).'

# =========================================================== 1. 일 매출 통계
table(t='SYS_STAT_DAILY_SALES', ko='일 매출 통계', en='Daily Sales Statistics',
 desc='결제 완료 일자 × 판매 채널마다 1행 (ST-9 A), 하루 3행. 매일 01:30 DB 이벤트가 전날과 최근 7일(정책값 `STAT_REAGGREGATE_DAYS`)의 날짜 범위를 지우고 원천(주문·결제)에서 다시 넣는다 (ST-5 A, ST-7 A, ST-8 A). '
      '매출 기준 시각은 주문의 결제 완료 일시이고(ST-14 A), 그날 생긴 취소·환불은 그날 행의 취소·환불 금액에 더한다(발생일 기준, ST-20 B). 오늘 숫자는 저장하지 않고 화면이 원천을 같은 조회식으로 직접 읽는다 (ST-6 A). '
      '건수·금액만 두고 회원을 가리키는 값이 없어 개인정보가 아니다 (ST-26 A, 개인정보 보호법 58조의2, ST-36 A). 과세·면세는 나누지 않는다(정산 설계, ST-16 B). '
      '예: 12-10 `APP` 행 — 결제 완료 8건, 상품 판매가 1,000,000원, 등급 할인 30,000원, 쿠폰 할인 50,000원, 배송비 6,000원, 결제 금액 926,000원(PG 896,000, 예치금 20,000, 적립금 10,000), 취소·환불 56,000원, 순매출 870,000원.',
 basis='ST-3 A, ST-5 A~ST-9 A, ST-14 A~ST-21 A, ST-25 A~ST-30 A, ST-36 A',
 pk='복합 PK (`SALES_DT`, `SALES_CHANNEL_CD`) (ST-9 A). 대리 PK를 두지 않는다(아무도 가리키지 않는 집계 행이고 날짜 범위로 지우고 다시 넣음)',
 delete='지우지 않는다 (ST-29 A, 상품 판매 일 집계와 같음). 재집계 배치만 정책값 일수 범위의 행을 지우고 다시 넣는다 (ST-8 A)',
 part='없음, FK 없음 (ST-28 A). 10년이면 약 11,000행', keep='영구 (개인정보 없음, 법정 보존 의무 없음, ST-29 A, 2026-12-10 법률 검토)',
 cols=[
 ('식별', [
  ('SALES_DT', '매출 일자', 'Sales Date', 'DATE', 'N', '', 'PK',
   '주문 결제 완료 일시 `ORD_ORDER.PAYMENT_COMPLETED_AT`의 날짜 (ST-14 A, KST). 결제 기한이 지나 만료된 주문은 들어가지 않는다. 상품 판매 일 집계도 같은 결제 완료 일자 기준이다(상품 PC-335 A). 예: 12-09 23:50 주문 → 12-10 00:05 결제 완료는 12-10.'),
  ('SALES_CHANNEL_CD', '판매 채널 코드', 'Sales Channel Code', 'VARCHAR(20)', 'N', '', 'PK, CK (값 목록)',
   '주문의 판매 채널 `ORD_ORDER.SALES_CHANNEL_CD` (ST-9 A). 회원 그룹 `SALES_CHANNEL`(1001) 재사용 (선행 10, 값 목록 CK를 함께 고친다). 주문이 없는 날도 채널마다 0 행을 넣어 추이 화면이 날짜를 빠뜨리지 않는다.'),
 ]),
 ('건수·수량', [
  cnt('PAID_ORDER_CNT', '결제 완료 주문 건수', 'Paid Order Count', '그날 결제를 마친 주문 수 (ST-15 A). ' + _TEST + ' 예: 8.'),
  cnt('PAID_ITEM_QTY', '결제 완료 주문 상품 수량', 'Paid Order Item Quantity', '그 주문들의 주문 상품 주문 수량 합 (ST-15 A). 예: 11.'),
  cnt('REFUND_REQUEST_COMPLETED_CNT', '환불 요청 완료 건수', 'Cancellation and Refund Completed Count',
      '그날 완료된 환불 요청 수 (ST-20 B). 1차는 피킹 결품 환불(결제 IM-81 A 계열)만이고 2차에 클레임 환불이 더해진다. 결제 완료로 센 주문의 환불만 센다(이상 승인 자동 취소처럼 주문을 결제 완료로 세지 않은 돈은 뺌, 반영 해석). 예: 1.'),
 ]),
 ('상품 판매가·할인·배송비', [
  amt('PRODUCT_SALES_AMT', '상품 판매가 합계', 'Product Sales Amount',
      '주문 `PRODUCT_TOTAL_AMT`(판매가 + SKU 추가 금액 × 수량)의 합 (ST-15 A). 정가 기준이 아니다(주문 6-1 A). 예: 1,000,000원.'),
  amt('GRADE_DISCOUNT_AMT', '등급 할인 금액', 'Grade Discount Amount', '주문 `GRADE_DISCOUNT_AMT`의 합 (ST-15 A). 예: 30,000원.'),
  amt('COUPON_DISCOUNT_AMT', '쿠폰 할인 금액', 'Coupon Discount Amount', '주문 `COUPON_DISCOUNT_AMT`의 합 (ST-15 A, 쿠폰은 2차라 1차 값은 0). 예: 50,000원.'),
  amt('PROMOTION_DISCOUNT_AMT', '프로모션 할인 금액', 'Promotion Discount Amount', '주문 `PROMOTION_DISCOUNT_AMT`의 합 (ST-15 A, 프로모션은 2차라 1차 값은 0).'),
  amt('EMPLOYEE_DISCOUNT_AMT', '임직원 할인 금액', 'Employee Discount Amount', '주문 `EMPLOYEE_DISCOUNT_AMT`의 합 (ST-15 A).'),
  amt('PAYMENT_METHOD_DISCOUNT_AMT', '결제 수단 행사 할인 금액', 'Payment Method Discount Amount',
      '주문 상품 상세 `ITEM_PAYMENT_METHOD_DISCOUNT_AMT`의 합 (ST-15 A). 주문 행에 합계 컬럼이 없어 주문 상품 상세에서 더한다.'),
  amt('DELIVERY_FEE_AMT', '배송비 금액', 'Delivery Fee Amount',
      '주문 `BASE_DELIVERY_FEE_AMT` + `REMOTE_AREA_DELIVERY_FEE_AMT` − `DELIVERY_FEE_DISCOUNT_AMT`의 합 (고객이 낸 배송비, ST-15 A). 예: 6,000원.'),
 ]),
 ('결제 금액·수단', [
  amt('PAID_AMT', '결제 금액 합계', 'Paid Amount',
      'PG 결제 금액 + 예치금 사용 + 적립금 사용 (CHECK, ST-15 A). 적립금·예치금도 결제 수단으로 보고 순매출에 넣는다 (ST-17 A). 예: 926,000원.'),
  amt('PG_PAID_AMT', 'PG 결제 금액', 'PG Paid Amount', '주문 `PAYMENT_AMT`(PG 결제 금액 합계)의 합 (ST-15 A). 예: 896,000원.'),
  amt('DEPOSIT_USED_AMT', '예치금 사용 금액', 'Deposit Used Amount', '주문 `DEPOSIT_USED_AMT`의 합 (ST-17 A, 고객 돈). 예: 20,000원.'),
  amt('POINT_USED_AMT', '적립금 사용 금액', 'Point Used Amount', '주문 `POINT_USED_AMT`의 합 (ST-17 A, 몰이 준 혜택). 회계 처리(매출 에누리 여부)는 정산 설계 때 (ST-19 A). 예: 10,000원.'),
 ]),
 ('취소·환불·순매출', [
  amt('REFUND_TOTAL_AMT', '환불 완료 금액', 'Cancellation and Refund Amount (Including Point and Deposit Restoration)',
      '그날 완료된 환불 요청 `PAY_REFUND_REQUEST.REFUND_TOTAL_AMT`의 합 (완료 일시 `COMPLETED_AT`의 날짜, 채널은 그 주문의 채널, ST-20 B). 원래 결제일 행은 바꾸지 않는다. 결제일 기준 반품률은 2차 클레임 통계 (ST-4 A). 예: 12-01 결제한 코트 239,000원이 12-12 결품 환불되면 12-12 행에 더함.'),
  amt('NET_SALES_AMT', '순매출 금액', 'Net Sales Amount',
      '결제 금액 합계 − 취소·환불 금액 (CHECK, ST-15 A, ST-20 B). 환불이 큰 날은 음수일 수 있다(0 이상 CHECK 없음). 정산 매출과 정의가 다르다(기준 시각·적립금·반품 반영 일자, 대사는 정산 설계, ST-19 A). 예: 870,000원.', ck=''),
 ]),
 ('비회원', [
  cnt('GUEST_PAID_ORDER_CNT', '비회원 결제 완료 주문 건수', 'Guest Paid Order Count',
      '결제 완료 주문 중 비회원 주문(`GUEST_ORDER_YN = Y`) 수 (ST-18 A). 회원 몫 = 전체 − 비회원. 결제 완료 주문 건수 이하 (CHECK). 비회원 주문에는 테스트 표시가 없어 모두 넣는다. 예: 3.', ck='CK (0 이상), CK (테이블 수준)'),
  amt('GUEST_NET_SALES_AMT', '비회원 순매출 금액', 'Guest Net Sales Amount',
      '비회원 주문의 결제 금액 − 그날 완료된 비회원 주문 환불 (ST-18 A, ST-20 B). 음수일 수 있다. 비회원 몫의 할인·수단별 금액은 두지 않는다. 예: 310,000원.', ck=''),
 ]),
 ('집계', _AGG),
 ],
 check=['`PAID_AMT = PG_PAID_AMT + DEPOSIT_USED_AMT + POINT_USED_AMT` (ST-15 A, ST-17 A)',
        '`NET_SALES_AMT = PAID_AMT - REFUND_TOTAL_AMT` (ST-20 B)',
        '`GUEST_PAID_ORDER_CNT <= PAID_ORDER_CNT` (ST-18 A)'])

# =========================================================== 2. 일 회원 통계
table(t='SYS_STAT_DAILY_MEMBER', ko='일 회원 통계', en='Daily Member Statistics',
 desc='통계 일자 × 가입 판매 채널마다 1행 (ST-11 A), 하루 3행. 그날 가입·탈퇴 확정·휴면 전환·휴면 해제 수와 그날 끝 기준 상태별 회원 수·등급 분포를 남긴다. '
      '탈퇴 확정으로 회원 상세 행이 지워지고(회원 C-189 B) 지난 날의 누적 수는 원천에서 다시 만들 수 없어서 스냅샷으로 둔다(재고 스냅샷과 같은 이유). '
      '회원 ID를 두지 않아 개인정보가 아니고, 탈퇴 뒤에도 누적 수·등급 분포를 남기는 것은 파기 대상이 아니다 (ST-26 A, 개인정보 보호법 58조의2·21조, ST-36 A). 테스트 계정(회원 `TEST_ACCOUNT_YN = Y`)은 뺀다 (ST-25 A). '
      '예: 12-10 `APP` 행 — 가입 3명, 탈퇴 확정 0명, 휴면 전환 1명, 그날 끝 정상 12,050명.',
 basis='ST-3 A, ST-5 A, ST-7 A, ST-8 A, ST-11 A, ST-21 A, ST-22 B, ST-25 A~ST-30 A, ST-36 A',
 pk='복합 PK (`STAT_DT`, `JOIN_CHANNEL_CD`) (ST-11 A, ST-30 A)',
 delete='지우지 않는다 (ST-29 A). 재집계는 사건 수 4개만 다시 계산한다(아래 상태별 수 설명, 반영 해석)',
 part='없음, FK 없음 (ST-28 A)', keep='영구 (개인정보 없음, ST-29 A)',
 cols=[
 ('식별', [
  ('STAT_DT', '통계 일자', 'Statistics Date', 'DATE', 'N', '', 'PK', '사건(가입·탈퇴 확정·휴면 전환·해제)이 일어난 날짜, 상태별 수는 그날 끝 기준 (ST-11 A, KST).'),
  ('JOIN_CHANNEL_CD', '가입 채널 코드', 'Join Sales Channel Code', 'VARCHAR(20)', 'N', '', 'PK, CK (값 목록)',
   '회원 가입 유입 경로 `MBR_JOIN_ATTRIBUTION.JOIN_CHANNEL_CD`(탈퇴 뒤에도 통계용으로 유지, 회원 28-1) (ST-11 A). 회원 그룹 `SALES_CHANNEL`(1001) 재사용 (값 목록 CK를 함께 고친다). 매출 표(ST-9 A)와 채널 기준이 같다.'),
 ]),
 ('그날 사건 수', [
  cnt('JOIN_CNT', '가입 회원 수', 'Joined Member Count', '그날 가입 `MBR_MEMBER.JOINED_AT` (ST-11 A). 예: 3.'),
  cnt('WITHDRAWAL_CONFIRMED_CNT', '탈퇴 확정 회원 수', 'Withdrawal Confirmed Member Count', '그날 탈퇴 확정 `WITHDRAWN_AT` (탈퇴 신청·유예는 세지 않음, ST-11 A). 예: 0.'),
  cnt('DORMANT_CONVERTED_CNT', '휴면 전환 회원 수', 'Dormant Converted Member Count', '그날 휴면 전환 `DORMANT_CONVERTED_AT` (ST-11 A). 예: 1.'),
  cnt('DORMANT_RELEASED_CNT', '휴면 해제 회원 수', 'Dormant Released Member Count', '그날 휴면 해제 `DORMANT_RELEASED_AT` (ST-11 A). 예: 0.'),
 ]),
 ('그날 끝 상태별 회원 수', [
  cnt('ACTIVE_MEMBER_CNT', '정상 회원 수', 'Active Member Count',
      '상태 `ACTIVE` 회원 수 (ST-11 A). 그날 행을 처음 만드는 실행(다음 날 01:30)이 집계 시각의 회원 상태로 센다. 00:00~01:30 사이에 바뀐 회원은 다음 날 행의 사건 수에 들어간다. 지난 날의 상태는 원천에서 다시 만들 수 없으므로 재집계(ST-8 A)는 이 칸과 아래 상태별 수·등급 분포를 고치지 않는다(반영 해석). 예: 12,050.'),
  cnt('DORMANT_MEMBER_CNT', '휴면 회원 수', 'Dormant Member Count', '상태 `DORMANT` 회원 수 (ST-11 A).'),
  cnt('WITHDRAWAL_PENDING_MEMBER_CNT', '탈퇴 유예 회원 수', 'Withdrawal Pending Member Count', '상태 `WITHDRAWAL_PENDING` 회원 수 (ST-11 A).'),
  cnt('SUSPENDED_MEMBER_CNT', '정지 회원 수', 'Suspended Member Count', '상태 `SUSPENDED` 회원 수 (ST-11 A). 탈퇴·병합된 회원은 세지 않는다.'),
  ('GRADE_ACTIVE_MEMBER_CNT_JSON', '등급별 정상 회원 수', 'Grade Member Count JSON', 'JSON', 'N', '', '',
   '그날 끝 정상 회원의 등급별 수. 키 = 회원 등급 코드 `MBR_GRADE.GRADE_CD`, 값 = 회원 수 (ST-22 B). 등급이 늘어도 컬럼은 그대로다. 합계 = 정상 회원 수는 DB CHECK로 지킬 수 없어 시스템 매일 검증이 대조한다 (ST-35 A). 성별·연령대는 두지 않는다(외부 분석 도구, 선행 12). '
   '예: `{"WELCOME":7500,"SILVER":3100,"GOLD":1200,"PLATINUM":220,"BLACK":30}`.'),
 ]),
 ('집계', _AGG),
 ])

TABLE_GROUPS = [
 ('매출 통계', ['SYS_STAT_DAILY_SALES']),
 ('회원 통계', ['SYS_STAT_DAILY_MEMBER']),
]

def vals(*v): return [(a, b, c, d, i) for i, (a, b, c, d) in enumerate(v, 1)]
_CH = vals(('PC', 'PC', 'PC', ''), ('MOBILE_WEB', '모바일 웹', 'Mobile Web', ''), ('APP', '앱', 'App', ''))
CODES = {'SALES_CHANNEL_CD': _CH, 'JOIN_CHANNEL_CD': list(_CH)}
REUSE = {'SALES_CHANNEL_CD': 'SALES_CHANNEL', 'JOIN_CHANNEL_CD': 'SALES_CHANNEL'}  # 회원 그룹 1001 재사용 (원래 번호)
CODE_PHASE = {}

# 통계 정책값 (공통코드 정책 그룹 `STAT_POLICY`, CM-15 A·CM-17 A 형식: ATTR1 값, ATTR2 단위). 두 값은 질문의 제안값이었고 2026-12-13 공통코드 CM-51 A로 확정했다.
# (코드, 한글, 영문, 값, 단위, 근거, 설명)
POLICY = [
 ('STAT_REAGGREGATE_DAYS', '통계 재집계 일수', 'Statistics Reaggregate Days', '7', 'DAY', 'ST-8 A',
  '매일 배치가 전날과 함께 다시 집계하는 최근 일수. 늦게 확정된 결제 결과(결과 불명 → 승인)를 원래 결제일 행에 반영한다. 그보다 오래된 날짜는 관리자 수동 재실행 (배치 BT-13 A). CM-51 A로 확정'),
 ('STAT_UTM_QUERY_MAX_PERIOD', 'UTM 조회 최대 기간', 'UTM Query Max Period', '3', 'MONTH', 'ST-23 A',
  '통계 화면이 주문·가입 행의 UTM 컬럼을 바로 묶어 조회할 때 한 번에 고를 수 있는 최대 기간. 캠페인 성과 분석은 외부 분석 도구 (선행 12). CM-51 A로 확정'),
]
import os as _pro, sys as _prs; _prs.path.insert(0, _pro.path.join(_pro.path.dirname(_pro.path.abspath(__file__)), '..', 'util')); import policy_range as _PR  # 허용 범위 (공통코드 CM-56 A, 구현 IM-571 B)
POLICY = _PR.apply('STAT_POLICY', POLICY, 6)

CONFIRMED_GROUPS = set()
CONFIRMED_TABLES = set()

CONFIRM = [
 ('테이블 이름', '2개 모두 후보 (`SYS_STAT_DAILY_SALES`, `SYS_STAT_DAILY_MEMBER`, ST-2 A). 아무도 가리키지 않아 이름을 바꿔도 FK는 없다.', '테이블 2개'),
 ('처리방침 문구', '처리방침 이용 목적의 "서비스 이용 통계 작성(개인을 알아볼 수 없는 집계만 저장)" 문구는 수집 목적 안의 이용이라는 회사 해석이다 (ST-36 A). [확인 필요: 법무] 처리방침 본문은 고객센터 법정 문서(3차, 1차는 정적 쪽 CL-103 A)에 넘김.', '처리방침'),
 ('구현 단계 [닫힘]', '2026-12-13 닫음 (확인 목록 정리, 회원 C-292 경위): 구현 IM-212~IM-224로 두 테이블·작업·권한·집계 프로시저를 만들었다.', '구현 넘김'),
]

PHASE = {t['t']: '1차' for t in T}
PHASE_COL = {}

# 2차 이후 통계 목록 (ST-4 A): 테이블은 그 차수 때 그 원천 도메인 결정과 함께 설계한다. 정책명세 부록이 읽는다.
# 차수는 원천 도메인 차수 (3단계 운영 기반 2026-12-15, 차수 계획 차수-2 A): 클레임·프로모션 2차, 리뷰·고객센터·전시 3차, 원가·이익·창고 작업 4차
LATER_STATS_PHASE = {'클레임 통계': '2차', '프로모션 통계': '2차', '리뷰 통계': '3차', '고객센터 통계': '3차', '전시 통계': '3차', '원가·이익 통계': '4차', '창고 작업 통계': '4차'}
# (통계, 원천, 지표 예)
LATER_STATS = [
 ('클레임 통계', '클레임 `CLM_CLAIM`·클레임 상품', '반품률·교환율, 사유별 건수, 결제일 기준 반품률(ST-20 B로 일 매출은 발생일 기준)'),
 ('프로모션 통계', '할인 정책·회원 쿠폰·주문 상품 상세 출처별 할인', '쿠폰 발급·사용률, 정책별 할인 비용'),
 ('리뷰 통계', '리뷰·리뷰 미디어', '작성률, 평점 분포, 포토 리뷰 비중'),
 ('고객센터 통계', '1:1 문의·상품 Q&A', '문의 수, 유형별 건수, 처리 시간, 기한 경과'),
 ('전시 통계', '기획전·편성 섹션·주문 상품 기획전 번호 사본', '기획전 매출 기여'),
 ('원가·이익 통계', '정산 매출 인식 원장(순매출·원가, 결산 확정한 달만), 상품 시즌 목표 이익률 `PRD_SEASON.TARGET_GROSS_MARGIN_RT`', '원가, 매출 총이익, 이익률 (ST-15 A에서 뺀 C안). 시즌 × 브랜드 매출총이익률과 목표 이익률 비교 (상품 PC-246 A, 생산·소싱 WC-251 A, ST-39 A)'),
 ('창고 작업 통계', '창고 작업 헤더·줄(입고·검수·피킹·선반 이동·실사·처분·세트 작업, 처리 시각과 목표 시각), 포장 확인 기록', '창고·구역·작업 종류·일자별 처리량, 처리 시간, 지연 건수. 작업자(관리자) 차원은 두지 않고 개인별 평가에 쓰지 않음, [확인 필요: 법무] (창고 WC-192 A, ST-40 A)'),
]
