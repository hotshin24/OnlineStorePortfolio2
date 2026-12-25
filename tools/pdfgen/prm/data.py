# 프로모션(PRM) 도메인 테이블·컬럼 정의 (제안, 확정 전). 할인 정책(쿠폰·즉시 할인·함께 구매·결제 수단 행사·사은품·이벤트 적립), 회원 쿠폰, 쿠폰팩, 캠페인 (모두 2차).
# 근거: 선행 4·6·7·8·10·12·15, 결제 1-2 A·10-3 B·10-4 B, 주문 1-4 A·OC-153 A, 회원 C-160·C-162, 프로모션 컬럼 검토 PM-1~PM-49 (2026-12-06). 테이블 이름은 후보다.
# 컬럼: (물리명, 한글 논리명, 영문 논리명, 타입, NULL(N=NOT NULL, Y=허용), 기본값, 제약, 설명)
# 테이블의 cols는 [(컬럼 그룹 이름, [컬럼...]), ...] 순서 그대로가 규칙 8 순서다 (8-C A: 그룹도 중요도 순).
import os, sys, importlib.util
ID = 'BIGINT'
YN = 'CHAR(1)'
TS = 'DATETIME(6)'
AMT = 'DECIMAL(15,0)'
NOW = 'CURRENT_TIMESTAMP(6)'

def yn(p, ko, en, d, desc, ck='CK (Y/N)'):
    return (p, ko, en, YN, 'N', f"'{d}'", ck, desc)

def fk(p, ko, en, target, null='N', extra='', desc=''):
    return (p, ko, en, ID, null, '', f'FK → `{target}`' + (', ' + extra if extra else ''), desc)

def ref(p, ko, en, null='Y', desc=''):
    return (p, ko, en, ID, null, '', '값 참조 (FK 없음)', desc)

def cd(p, ko, en, null='N', desc='', n=30, ck='CK (값 목록)'):
    return (p, ko, en, f'VARCHAR({n})', null, '', ck, desc)

def qty(p, ko, en, desc, null='N', df='0', ck='CK (0 이상)'):
    return (p, ko, en, 'INT', null, df, ck, desc)

def amt(p, ko, en, desc, null='N', df='0', ck='CK (0 이상)'):
    return (p, ko, en, AMT, null, df, ck, desc)

def ts(p, ko, en, desc, null='Y', ck=''):
    return (p, ko, en, TS, null, '', ck, desc)

T = []
def table(**kw):
    kw.setdefault('idx', []); kw.setdefault('check', []); kw.setdefault('pii', False); kw.setdefault('ldel', False)
    T.append(kw)

_ADM = '관리자 FK 제약은 관리자 테이블 뒤 별도 Flyway 파일 (구현결정 IM-8 A).'
_FRB = 'FK → `SCM_FREEBIE_ITEM`'  # PM-151 A (2026-12-12): 창고 WC-101~WC-128로 마스터가 생겨 FK

# =========================================================== 1. 캠페인
table(t='PRM_CAMPAIGN', ko='프로모션 캠페인', en='Promotion Campaign', ldel=True,
 desc='여러 할인 정책·외부 게시 건·광고 발송을 묶는 마케팅 캠페인 (PM-31 B). 캠페인 1 : N 할인 정책이라 규칙 5의 1:N이다. '
      '상품 외부 게시 건(PC-177 A)과 알림 광고 대량 발송(NT-27 A, 3차)이 캠페인 ID를 가리킨다(상품·알림 넘김). 성과(매출·할인 비용) 집계 단위다. '
      '예: "26FW 겨울 아우터 캠페인" 11-15~12-31, 예산 3억 원 — "코트 20% 즉시 할인", 무료배송 쿠폰, 인스타그램 게시물 12건, 알림톡 광고 발송 2회.',
 basis='PM-31 B, PM-40 A, 선행 4',
 pk='대리 PK `CAMPAIGN_ID` `AUTO_INCREMENT` (MY-1 A)',
 delete='논리 삭제 (마스터, 선행 4). 가리키는 할인 정책·외부 게시 건이 없어진 뒤 1년이 지나면 일 배치가 물리 삭제 (PM-40 A)',
 part='없음', keep='가리키는 행이 없어진 뒤 1년 (PM-40 A)',
 cols=[
 ('식별·이름', [
  ('CAMPAIGN_ID', '캠페인 고유 식별 번호', 'Campaign Unique Identifier', ID, 'N', '', 'PK',
   '할인 정책 `CAMPAIGN_ID`가 FK로 가리킨다. 상품 외부 게시 건·알림 광고 발송은 각 도메인을 다시 열 때 FK를 건다 (PM-31 B 넘김).'),
  ('CAMPAIGN_NM', '캠페인 이름', 'Campaign Name', 'VARCHAR(100)', 'N', '', '', '관리자 화면과 성과 집계에 쓰는 이름. 고객에게 보이지 않는다. 예: 26FW 겨울 아우터 캠페인.'),
 ]),
 ('기간·예산·목표', [
  ts('CAMPAIGN_START_AT', '캠페인 시작 일시', 'Campaign Start At', '집계 기간 시작.', null='N'),
  ts('CAMPAIGN_END_AT', '캠페인 종료 일시', 'Campaign End At', '집계 기간 끝. 시작보다 뒤 (CK).', null='N', ck='CK (테이블 수준)'),
  amt('CAMPAIGN_BUDGET_AMT', '캠페인 예산 금액', 'Campaign Budget Amount', '할인·광고 비용을 합친 계획 예산(원). 할인 정책 예산(PM-36 B)과 달리 자동으로 막지 않고 집계 비교에만 쓴다. NULL이면 예산 없음.', null='Y', df=''),
  ('CAMPAIGN_GOAL_DESC', '캠페인 목표', 'Campaign Goal Description', 'VARCHAR(334)', 'Y', '', '', '목표 매출·신규 회원 수 등 문장. 예: 아우터 매출 30억 원, 신규 가입 5,000명.'),
 ]),
 ('담당', [
  fk('RESPONSIBLE_ADMIN_USER_ID', '캠페인 담당 관리자 식별 번호', 'Campaign Responsible Administrator Identifier', 'SYS_ADMIN_USER', 'Y', desc='마케팅 담당자 (PM-31 B). ' + _ADM),
 ]),
 ('운영', [
  yn('USE_YN', '사용 여부', 'Use Yes or No', 'Y', '새 할인 정책을 이 캠페인에 묶을 수 있는지. N이어도 이미 묶인 정책은 그대로 (선행 4).'),
 ]),
 ],
 idx=['IX `IX_PRM_CAMPAIGN_CAMPAIGN_START_AT` (`CAMPAIGN_START_AT`) (기간 조회)',
      'IX `IX_PRM_CAMPAIGN_RESPONSIBLE_ADMIN_USER_ID` (`RESPONSIBLE_ADMIN_USER_ID`, FK)'],
 check=['`CAMPAIGN_END_AT` > `CAMPAIGN_START_AT` (PM-31 B)'])

# =========================================================== 2. 할인 정책
_TYPES_COUPON = "('PRODUCT_COUPON', 'CART_COUPON', 'DELIVERY_FEE_COUPON')"
table(t='PRM_DISCOUNT_POLICY', ko='할인 정책', en='Discount Policy', ldel=True,
 desc='쿠폰·즉시 할인·함께 구매 할인·결제 수단 행사·사은품 행사·이벤트 적립을 한 테이블에 담고 유형 코드로 나눈다 (PM-1 A, PM-2 A). 유형마다 쓰는 컬럼은 테이블 수준 CHECK로 막는다. '
      '주문 상품 상세의 프로모션 `PRODUCT_DISCOUNT_POLICY_ID`·결제 수단 행사 `PAYMENT_METHOD_DISCOUNT_POLICY_ID`와 주문 부가 정보의 사은품 근거 `PROMOTION_ID`가 이 테이블을 가리키고(2차 FK, 주문 넘김), '
      '각 칸에 맞는 유형인지는 애플리케이션 검사 + 매일 검증이다. 회원 등급의 생일 쿠폰 `BIRTHDAY_COUPON_DISCOUNT_POLICY_ID`도 가리킨다. 대상·제외 상품과 등급은 할인 정책 대상 `PRM_DISCOUNT_POLICY_TARGET` (PM-16 A). '
      '시작 뒤에는 종료 일시·발급 한도 늘림·예산·사용 여부·표시 문구만 고친다 (PM-37 A). 예: `PRM26120001` "니트 10% 쿠폰"(상품 쿠폰, 정률 10%, 최대 5,000원, 발급 후 30일).',
 basis='선행 15, 결제 1-2 A·10-4 B, 주문 OC-153 A, PM-1 A~PM-6 A, PM-9 A, PM-10 B, PM-17 A~PM-19 A, PM-25 A~PM-27 A, PM-29 A~PM-31 B, PM-34 A~PM-39 A',
 pk='대리 PK `DISCOUNT_POLICY_ID` `AUTO_INCREMENT` (MY-1 A). 업무 키는 정책 번호 `PROMOTION_NO` UK (PM-6 A)',
 delete='발급·적용 전에만 논리 삭제 (PM-39 A, 정책 번호는 지우기 전에 `SYS_RETIRED_KEY`). 시작된 정책은 `USE_YN = N` + 중지 사유로 멈춘다. 가리키는 회원 쿠폰·주문 행이 없어진 뒤 1년이 지나면 일 배치가 물리 삭제 (PM-40 A). 고객에게 보인 정책은 정책 종료(또는 중지) + 6개월 전에는 지우지 않는다(표시·광고 기록, 전자상거래법 시행령 6조 1항 1호, PM-47 A)',
 part='없음 (회원 쿠폰·주문이 FK로 가리킴, MY-7 A)', keep='가리키는 행이 없어진 뒤 1년, 고객에게 보였으면 종료 + 6개월 이상 (PM-40 A, PM-47 A)',
 cols=[
 ('식별', [
  ('DISCOUNT_POLICY_ID', '할인 정책 고유 식별 번호', 'Discount Policy Unique Identifier', ID, 'N', '', 'PK',
   '회원 쿠폰·대상·쿠폰팩 구성이 FK로 가리킨다. 주문 상품 상세 `PRODUCT_DISCOUNT_POLICY_ID`·`PAYMENT_METHOD_DISCOUNT_POLICY_ID`, 주문 부가 정보 `PROMOTION_ID`, 회원 등급 `BIRTHDAY_COUPON_DISCOUNT_POLICY_ID`도 가리킨다 (주문 컬럼 이름이 달라도 같은 테이블, PM-41 A).'),
  ('PROMOTION_NO', '정책 번호', 'Promotion Number', 'VARCHAR(11)', 'N', '', 'UK, CK (형식)',
   '`PRM` + 생성 연월 4자리(YYMM) + 순번 4자리 (CK `REGEXP_LIKE(PROMOTION_NO, \'^PRM[0-9]{8}$\', \'c\')`, 반영 때 제안 1). 순번은 같은 달 최대값 + 1이고 이름 잠금 `GET_LOCK` 안에서 채번한다. '
   '고객센터·정산 대사가 이 번호로 찾는다. 재사용 금지: 지우기 전에 `SYS_RETIRED_KEY`로 옮긴다(재사용 금지 유형 값은 시스템 넘김, PM-6 A). 예: `PRM26120001`.'),
  cd('DISCOUNT_POLICY_TYPE_CD', '할인 정책 유형 코드', 'Discount Policy Type Code',
     desc='상품 쿠폰, 장바구니 쿠폰, 배송비 쿠폰, 즉시 할인, 함께 구매 할인, 결제 수단 행사, 사은품 행사, 이벤트 적립 (PM-2 A). 주문 출처 칸(OC-153 A)·주문당 사은품 1종(OC-139 A)·결제 적립 원장(1-2 A)과 하나씩 맞는다. 행을 만든 뒤 바꾸지 않는다.'),
  fk('CAMPAIGN_ID', '캠페인 식별 번호', 'Campaign Identifier', 'PRM_CAMPAIGN', 'Y', desc='묶이는 캠페인 (PM-31 B). NULL이면 캠페인 없음.'),
  fk('EXHIBITION_ID', '기획전 식별 번호', 'Exhibition Identifier', 'PRM_EXHIBITION', 'Y',
     desc='이 혜택이 걸린 기획전 (PM-30 A, 주문 OC-45 C 닫음). 전시 설계 때 FK → 전시 기획전(같은 마케팅·전시 묶음, PM-60 A). 2차 생성 (3차 사용): 기획전이 3차라 컬럼은 2차, 값과 FK 제약은 3차부터다 (차수-8 A). 이 정책이 남아 있으면 기획전을 물리 삭제하지 않는다 (PM-88 A). NULL이면 기획전과 무관.'),
 ]),
 ('이름·표시', [
  ('MANAGEMENT_NM', '관리 이름', 'Management Name', 'VARCHAR(100)', 'N', '', '', '내부용 이름. 고객 화면에 내보내지 않는다 (PM-6 A). 예: 26FW 니트 재구매 고객 10%.'),
  ('CUSTOMER_DISPLAY_NM', '고객 표시 이름', 'Customer Display Name', 'VARCHAR(50)', 'N', '', '', '쿠폰함·주문서·상품 화면에 보이는 이름 (PM-6 A). 시작 뒤에도 고칠 수 있다 (PM-37 A). 고친 이전·이후 값은 시스템 데이터 변경 로그에 남긴다(표시·광고 기록, 시스템 `DATA_CHANGE_TARGET` 넘김, PM-47 A). 예: 니트 10% 할인 쿠폰.'),
  ('NOTICE_DESC', '유의 사항', 'Notice Description', 'VARCHAR(667)', 'Y', '', 'CK (테이블 수준)', '고객에게 보이는 제외 상품·중복 불가 등 안내 (PM-6 A). 사은품 행사면 필수 (CK, PM-43 A). 사은품 행사는 최소 구매 금액, 대체 사은품, 수량 한정이면 "소진 시 종료"가 들어가야 저장한다 (앱 검사, 부당 표시·광고 고시 16-가·나, PM-43 A). 시작 뒤 고친 이전·이후 값은 데이터 변경 로그 (PM-47 A). 예: 세일 상품 제외, 다른 상품 쿠폰과 중복 불가.'),
 ]),
 ('혜택', [
  cd('BENEFIT_METHOD_CD', '혜택 방식 코드', 'Benefit Method Code', 'Y',
     desc='정액, 정률, 무료배송 (PM-3 A). 사은품 행사는 NULL, 그 밖의 유형은 필수 (CK). 무료배송은 배송비 쿠폰만 (CK).', ck='CK (값 목록), CK (테이블 수준)'),
  amt('DISCOUNT_AMT', '할인 금액', 'Discount Amount', '정액이면 1원 이상 필수, 아니면 NULL (CK, PM-3 A). 이벤트 적립의 정액 적립금도 이 컬럼 (PM-26 A).', null='Y', df='', ck='CK (테이블 수준)'),
  ('DISCOUNT_RT', '할인율', 'Discount Rate', 'DECIMAL(4,1)', 'Y', '', 'CK (테이블 수준)',
   '퍼센트 숫자, 소수 첫째 자리까지 (CM-31 A). 정률이면 0.1~100 필수, 아니면 NULL (CK, PM-3 A). 금액은 원 미만 내림. 이벤트 적립의 적립률도 이 컬럼 (PM-26 A).'),
  amt('MAX_DISCOUNT_AMT', '최대 할인 금액', 'Maximum Discount Amount', '정률일 때만 쓰는 상한 (PM-3 A). NULL이면 상한 없음. 정률이 아니면 NULL (CK). 예: 10%, 최대 5,000원.', null='Y', df='', ck='CK (테이블 수준)'),
  amt('MIN_PURCHASE_AMT', '최소 구매 금액', 'Minimum Purchase Amount',
      '대상 상품 판매가 합계(쿠폰·프로모션 적용 전) 기준 (PM-4 A). 0이면 조건 없음. 주문 3-8 C의 최소 결제 금액(PG 결제 금액 규칙)과 다르다. 예: 50,000원 이상.'),
 ]),
 ('기간', [
  ts('POLICY_START_AT', '정책 시작 일시', 'Policy Start At',
     '쿠폰 유형은 발급 시작, 그 밖의 유형은 적용 시작 (PM-5 A). 결재가 필요한 정책은 승인 전에 시작하지 않는다 (PM-38 A).', null='N'),
  ts('POLICY_END_AT', '정책 종료 일시', 'Policy End At',
     '쿠폰 유형은 발급 종료, 그 밖의 유형은 적용 종료 (PM-5 A). 시작보다 뒤 (CK). 시작 뒤에도 앞당김·연장을 할 수 있고 이미 발급된 쿠폰 만료는 바뀌지 않는다 (PM-37 A).', null='N', ck='CK (테이블 수준)'),
  cd('USAGE_PERIOD_METHOD_CD', '쿠폰 사용 기간 방식 코드', 'Coupon Usage Period Method Code', 'Y',
     desc='고정 종료 일시, 발급 후 n일 (PM-5 A). 쿠폰 유형만 필수, 그 밖은 NULL (CK). 발급할 때 회원 쿠폰 행에 실제 사용 시작·만료 일시를 복사한다.', ck='CK (값 목록), CK (테이블 수준)'),
  ts('USAGE_END_AT', '쿠폰 사용 종료 일시 (고정)', 'Coupon Fixed Usage End At', '방식이 고정 종료 일시면 필수, 아니면 NULL (CK). 예: 블랙프라이데이 쿠폰 12-01 23:59:59.', ck='CK (테이블 수준)'),
  qty('USAGE_DAY_CNT', '발급 후 사용 일수', 'Usage Days After Issue', '방식이 발급 후 n일이면 1 이상 필수, 아니면 NULL (CK). 예: 생일 쿠폰 30일.', null='Y', df='', ck='CK (테이블 수준)'),
 ]),
 ('발급', [
  cd('DEFAULT_ISSUE_METHOD_CD', '기본 발급 방식 코드', 'Default Issue Method Code', 'Y',
     desc='자동 발급, 다운로드, 코드 입력, 관리자 지급 (PM-9 A). 쿠폰 유형만 필수. 실제 경로는 회원 쿠폰 행의 발급 경로이고 관리자 지급·클레임 보상은 어느 정책이든 쓸 수 있다.', ck='CK (값 목록), CK (테이블 수준)'),
  ('PUBLIC_COUPON_CD', '공용 쿠폰 코드', 'Public Coupon Code', 'VARCHAR(30)', 'Y', '', 'UK, CK (테이블 수준)',
   '고객이 입력하는 공용 코드 (PM-10 B). 대문자·숫자만 저장하고 입력은 대문자로 바꿔 찾는다 (CK `REGEXP_LIKE(PUBLIC_COUPON_CD, \'^[A-Z0-9]{4,30}$\', \'c\')`). '
   '기본 발급 방식이 코드 입력이면 필수, 아니면 NULL (CK). 1회용 난수 코드 테이블은 두지 않는다. 재사용 금지 값은 아니다. 예: `WINTER26`.'),
  qty('MAX_ISSUE_QTY', '총 발급 한도', 'Maximum Issue Quantity', 'NULL이면 무제한 (PM-34 A). 쿠폰 유형만. 시작 뒤에는 늘리기만 한다 (PM-37 A). 예: 선착순 1,000장.', null='Y', df='', ck='CK (1 이상), CK (테이블 수준)'),
  qty('ISSUED_QTY', '발급 누계', 'Issued Quantity',
      '발급 트랜잭션의 조건부 UPDATE `ISSUED_QTY = ISSUED_QTY + 1 … AND (MAX_ISSUE_QTY IS NULL OR ISSUED_QTY < MAX_ISSUE_QTY)`, 0행이면 소진 (PM-34 A). 회수·만료로 줄이지 않는다. '
      '매일 검증이 회원 쿠폰 행 수와 대조한다. 한도 ≥ 누계 (CK). 이 UPDATE는 `ROW_VER`를 올리지 않는다.', ck='CK (0 이상), CK (테이블 수준)'),
  qty('PER_MEMBER_ISSUE_LIMIT_QTY', '1인 발급 한도', 'Per Member Issue Limit Quantity',
      'NULL이면 무제한 (PM-35 A). 발급 트랜잭션이 회원 행을 먼저 잠그고 (정책, 회원, 발급 일시) 인덱스로 기간 안 행 수(회수된 행 포함)를 센다.', null='Y', df='', ck='CK (1 이상), CK (테이블 수준)'),
  cd('PER_MEMBER_LIMIT_PERIOD_CD', '1인 한도 기간 단위 코드', 'Per Member Limit Period Code', 'Y',
     desc='전체, 연, 월 (PM-35 A). 1인 한도와 함께 NULL / NOT NULL (CK). 생일 쿠폰은 연, 월 쿠폰팩 정책은 월.', ck='CK (값 목록), CK (테이블 수준)'),
 ]),
 ('예산', [
  amt('BUDGET_AMT', '예산 금액', 'Budget Amount', '할인·적립 금액 합계 예산(원). NULL이면 예산 없음 (PM-36 B). 결재 기준 금액을 넘으면 결재 필요 (PM-38 A).', null='Y', df='', ck='CK (1 이상)'),
  amt('BUDGET_USED_AMT', '예산 사용 금액 집계', 'Budget Used Amount', '주기 집계 배치가 주문·적립 원장에서 이 정책 금액을 합쳐 쓰는 캐시 (PM-36 B, 집계 주기는 정책값 `BUDGET_AGGREGATION_INTERVAL`). 주문 트랜잭션은 이 행을 잠그지 않는다.'),
  ts('BUDGET_AGGREGATED_AT', '예산 집계 일시', 'Budget Aggregated At', '마지막 집계 시각. 예산이 없으면 NULL.'),
  ts('BUDGET_EXCEEDED_AT', '예산 초과 감지 일시', 'Budget Exceeded At',
     '집계 배치가 사용 금액 ≥ 예산을 처음 본 시각. 같은 트랜잭션에서 `USE_YN = N`·중지 사유 예산 초과로 바꾸고 담당자에게 알린다 (PM-36 B). 집계 주기 동안의 소액 초과는 허용.'),
 ]),
 ('회원 조건', [
  qty('NEW_MEMBER_JOIN_DAY_CNT', '신규 가입 일수 조건', 'New Member Join Days Condition', '가입 n일 이내 회원만 (PM-19 A). NULL이면 조건 없음.', null='Y', df='', ck='CK (1 이상)'),
  yn('FIRST_PURCHASE_ONLY_YN', '첫 구매 회원만 여부', 'First Purchase Only Yes or No', 'N', '구매 확정 주문이 없는 회원만 (PM-19 A).'),
  yn('EMPLOYEE_EXCLUDED_YN', '임직원 제외 여부', 'Employee Excluded Yes or No', 'N', 'Y면 임직원 회원(`EMPLOYEE_YN = Y`)은 받지·쓰지 못한다 (PM-19 A).'),
  yn('REJOIN_RESTRICTION_APPLIED_YN', '신규 혜택 제한 적용 여부', 'Rejoin Benefit Restriction Applied Yes or No', 'N',
     'Y면 회원 상세의 재가입 신규 혜택 제한 만료일이 지나지 않은 회원은 받지 못한다 (회원 39-2, PM-19 A). 테스트 계정은 이 값과 관계없이 늘 제외 (회원 C-23).'),
 ]),
 ('중복', [
  yn('GRADE_DISCOUNT_STACKABLE_YN', '등급 할인 중복 허용 여부', 'Grade Discount Stackable Yes or No', 'Y', 'N이면 등급 할인과 이 할인 중 고객에게 유리한 하나만 (PM-25 A).'),
  yn('EMPLOYEE_DISCOUNT_STACKABLE_YN', '임직원 할인 중복 허용 여부', 'Employee Discount Stackable Yes or No', 'Y', 'N이면 임직원 할인과 이 할인 중 고객에게 유리한 하나만 (PM-25 A).'),
 ]),
 ('이벤트 적립 (유형 이벤트 적립만)', [
  cd('ACCRUAL_TRIGGER_CD', '적립 계기 코드', 'Accrual Trigger Code', 'Y',
     desc='구매 확정, 리뷰 작성, 포토 리뷰 작성, 가입 (PM-26 A). 리뷰 계기 2개는 리뷰가 열리는 3차부터 쓴다 (차수-8 A). 이벤트 적립이면 필수, 아니면 NULL (CK). 결제 적립 원장 적립 행에 근거 정책 ID를 남긴다(결제 넘김). '
          '리뷰 계기(리뷰 작성, 포토 리뷰 작성)면 임직원 제외 Y (CK, PM-150 A). 리뷰 계기 정책에는 별점·내용 조건을 두지 않는다(그런 칸 없음, 리뷰 PM-146 A).', ck='CK (값 목록), CK (테이블 수준)'),
  qty('POINT_VALID_MONTH_CNT', '적립금 유효 개월', 'Point Valid Months', '이벤트 적립이면 1 이상 필수, 아니면 NULL (CK, PM-26 A).', null='Y', df='', ck='CK (테이블 수준)'),
 ]),
 ('결제 수단 조건 (유형 결제 수단 행사만)', [
  cd('CONDITION_PAYMENT_METHOD_CD', '조건 결제 수단 코드', 'Condition Payment Method Code', 'Y',
     desc='결제 수단 1개 (PM-27 A). 값은 회원 그룹 `PAYMENT_METHOD` 재사용, 값 목록 CK를 함께 고친다. 결제 수단 행사면 필수이고 가상계좌·계좌이체는 거부 (CK, 여신전문금융업법 19조 1항, 결제 10-4 B), 아니면 NULL. 할인 비용은 늘 우리 부담.',
     ck='CK (값 목록), CK (테이블 수준)'),
  cd('CONDITION_CARD_COMPANY_CD', '조건 카드사 코드', 'Condition Card Company Code', 'Y',
     desc='선택. 값은 회원 그룹 `CARD_COMPANY` 재사용. 조건 결제 수단이 카드·원클릭일 때만 (CK). 카드사 여러 곳 행사는 정책을 여러 개로 (PM-27 A).', ck='CK (값 목록), CK (테이블 수준)'),
  cd('CONDITION_EASY_PAY_PROVIDER_CD', '조건 간편결제사 코드', 'Condition Easy Pay Provider Code', 'Y',
     desc='선택. 값은 결제 그룹 `EASY_PAY_PROVIDER` 재사용(질문 표에는 "회원 그룹 재사용"으로 적었으나 이 그룹은 결제 소유). 조건 결제 수단이 간편결제일 때만 (CK). 예: 토스페이.', ck='CK (값 목록), CK (테이블 수준)'),
 ]),
 ('사은품 (유형 사은품 행사만)', [
  ('FREEBIE_ITEM_ID', '사은품 식별 번호', 'Free Gift Item Identifier', ID, 'Y', '', _FRB + ', CK (테이블 수준)',
   '줄 사은품 (PM-29 A). 사은품 행사면 필수, 아니면 NULL (CK). 창고 사은품 품목 마스터를 FK로 가리킨다(재고 `FREEBIE_ITEM_ID`와 같은 대상, PM-151 A). 사용 여부 N인 품목은 새 행사에 걸지 않는다(앱 검사, 창고 WC-123 A). 증정 기간 = 정책 기간.'),
  ('SUBSTITUTE_FREEBIE_ITEM_ID', '대체 사은품 식별 번호', 'Substitute Free Gift Item Identifier', ID, 'Y', '', _FRB + ', CK (테이블 수준)',
   '사은품 재고가 없을 때 주는 것 1개 (PM-29 A). 둘 다 없으면 사은품 없이 주문하고 주문서에 안내. 사은품 행사가 아니면 NULL, 사은품과 같으면 안 됨 (CK). 사은품과 같이 FK (PM-151 A). 행사 중 사은품이 사용 중지되면 새 주문은 사용 중인 대체 사은품을 받는다 (PM-152 A).'),
  qty('FREEBIE_QTY', '증정 수량', 'Free Gift Quantity', '사은품 행사면 1 이상 필수, 아니면 NULL (CK).', null='Y', df='', ck='CK (테이블 수준)'),
 ]),
 ('결재', [
  yn('APPROVAL_REQUIRED_YN', '결재 필요 여부', 'Approval Required Yes or No', 'N',
     '할인율이 정책값 `APPROVAL_DISCOUNT_RT_LIMIT`를 넘거나 예산이 `APPROVAL_BUDGET_AMT_LIMIT`를 넘으면 저장 때 Y (PM-38 A, 앱 판단). 시작 전에는 다시 계산한다.'),
  cd('APPROVAL_STATUS_CD', '결재 상태 코드', 'Approval Status Code', 'Y',
     desc='대기, 승인, 반려 (PM-38 A). 결재 필요면 필수, 아니면 NULL (CK). 승인 전에는 시작하지 않는다.', ck='CK (값 목록), CK (테이블 수준)'),
  fk('AUTHOR_ADMIN_USER_ID', '작성 관리자 식별 번호', 'Author Administrator Identifier', 'SYS_ADMIN_USER', desc='정책을 등록한 관리자. ' + _ADM),
  fk('APPROVAL_ADMIN_USER_ID', '결재 관리자 식별 번호', 'Approval Administrator Identifier', 'SYS_ADMIN_USER', 'Y', 'CK (테이블 수준)',
     desc='승인·반려한 관리자. 작성 관리자와 달라야 한다 (CK, PM-38 A). 상태가 승인·반려면 필수. ' + _ADM),
  ts('APPROVAL_PROCESSED_AT', '결재 처리 일시', 'Approval Processed At', '결재 관리자와 함께 NULL / NOT NULL (CK).', ck='CK (테이블 수준)'),
 ]),
 ('운영', [
  yn('USE_YN', '사용 여부', 'Use Yes or No', 'Y', 'N이면 새 발급·새 적용만 막고, 이미 발급된 쿠폰은 만료까지 쓴다 (PM-39 A).'),
  cd('STOP_REASON_CD', '사용 중지 사유 코드', 'Stop Reason Code', 'Y',
     desc='정상 조기 종료, 입력 오류, 예산 초과, 기타 (PM-39 A, PM-36 B). `USE_YN = N`이면 필수, Y면 NULL (CK).', ck='CK (값 목록), CK (테이블 수준)'),
  ('STOP_DETAIL_DESC', '사용 중지 상세', 'Stop Detail Description', 'VARCHAR(334)', 'Y', '', '', '중지 경위. 기타면 필수(앱 검사).'),
  ts('STOPPED_AT', '사용 중지 일시', 'Stopped At', '`USE_YN = N`과 함께 NOT NULL (CK).', ck='CK (테이블 수준)'),
  yn('ISSUED_COUPON_REVOKED_YN', '발급분 회수 여부', 'Issued Coupon Revoked Yes or No', 'N',
     '긴급 중지 때 사용 가능 쿠폰을 회수했으면 Y (PM-39 A). 같은 트랜잭션에서 사용 가능 회원 쿠폰을 `REVOKED`(사유 정책 중지)로 바꾸고 이력을 남긴다. 사용 중지가 아니면 N (CK).', ck='CK (Y/N), CK (테이블 수준)'),
  ('ROW_VER', '행 버전', 'Row Version', 'INT', 'N', '0', 'CK (0 이상)', '관리자 화면 수정 충돌 검사. 발급 누계·예산 집계 UPDATE는 올리지 않는다. 시작 뒤 고칠 수 있는 컬럼은 PM-37 A 목록뿐(앱 검사), 변경은 데이터 변경 로그(시스템 넘김).'),
 ]),
 ],
 idx=['UK `UK_PRM_DISCOUNT_POLICY_PROMOTION_NO` (`PROMOTION_NO`) (PM-6 A)',
      'UK `UK_PRM_DISCOUNT_POLICY_PUBLIC_COUPON_CD` (`PUBLIC_COUPON_CD`) (PM-10 B, NULL은 여러 행)',
      'IX `IX_PRM_DISCOUNT_POLICY_TYPE_PERIOD` (`DISCOUNT_POLICY_TYPE_CD`, `USE_YN`, `POLICY_START_AT`, `POLICY_END_AT`) (적용 중 정책 찾기, 원래 이름 `IX_PRM_DISCOUNT_POLICY_DISCOUNT_POLICY_TYPE_CD_USE_YN_POLICY_START_AT`)',
      'IX `IX_PRM_DISCOUNT_POLICY_CAMPAIGN_ID` (`CAMPAIGN_ID`, FK)',
      'IX `IX_PRM_DISCOUNT_POLICY_EXHIBITION_ID` (`EXHIBITION_ID`, FK, PM-60 A)',
      'IX `IX_PRM_DISCOUNT_POLICY_AUTHOR_ADMIN_USER_ID` (`AUTHOR_ADMIN_USER_ID`, FK)',
      'IX `IX_PRM_DISCOUNT_POLICY_APPROVAL_ADMIN_USER_ID` (`APPROVAL_ADMIN_USER_ID`, FK)',
      'IX `IX_PRM_DISCOUNT_POLICY_FREEBIE_ITEM_ID` (`FREEBIE_ITEM_ID`), `IX_PRM_DISCOUNT_POLICY_SUBSTITUTE_FREEBIE_ITEM_ID` (`SUBSTITUTE_FREEBIE_ITEM_ID`) (FK, PM-151 A)',
      '테이블 간 조건 (PM-1 A): 주문 상품 상세 `PRODUCT_DISCOUNT_POLICY_ID`는 즉시 할인·함께 구매 할인, `PAYMENT_METHOD_DISCOUNT_POLICY_ID`는 결제 수단 행사, 주문 부가 정보 `PROMOTION_ID`는 사은품 행사, 회원 쿠폰은 쿠폰 유형 정책만 (애플리케이션 검사 + 매일 검증)',
      '테이블 간 조건 (PM-24 A): 함께 구매 할인은 포함 대상 행에 구성 그룹 번호가 2개 이상 (애플리케이션 검사 + 매일 검증)'],
 check=['`POLICY_END_AT` > `POLICY_START_AT` (PM-5 A)',
        '`DISCOUNT_POLICY_TYPE_CD = \'FREEBIE\'`이면 `BENEFIT_METHOD_CD IS NULL`, 아니면 `BENEFIT_METHOD_CD IS NOT NULL`. `BENEFIT_METHOD_CD = \'FREE_SHIPPING\'`이면 유형은 `DELIVERY_FEE_COUPON` (PM-3 A)',
        '`BENEFIT_METHOD_CD = \'FIXED_AMOUNT\'`이면 `DISCOUNT_AMT IS NOT NULL AND DISCOUNT_AMT >= 1 AND DISCOUNT_RT IS NULL AND MAX_DISCOUNT_AMT IS NULL`, '
        '`\'RATE\'`이면 `DISCOUNT_RT IS NOT NULL AND DISCOUNT_RT BETWEEN 0.1 AND 100 AND DISCOUNT_AMT IS NULL`, `\'FREE_SHIPPING\'`이거나 NULL이면 셋 다 NULL (PM-3 A)',
        f'유형이 쿠폰 {_TYPES_COUPON}이면 `USAGE_PERIOD_METHOD_CD IS NOT NULL AND DEFAULT_ISSUE_METHOD_CD IS NOT NULL`, 아니면 사용 기간 3개·기본 발급 방식·공용 코드·총 발급 한도·1인 한도 2개가 NULL이고 `ISSUED_QTY = 0` (PM-5 A, PM-9 A)',
        '`USAGE_PERIOD_METHOD_CD = \'FIXED_END\'`이면 `USAGE_END_AT IS NOT NULL AND USAGE_DAY_CNT IS NULL`, `\'DAYS_AFTER_ISSUE\'`이면 `USAGE_DAY_CNT IS NOT NULL AND USAGE_DAY_CNT >= 1 AND USAGE_END_AT IS NULL` (PM-5 A)',
        '`DEFAULT_ISSUE_METHOD_CD = \'CODE_ENTRY\'` ⇔ `PUBLIC_COUPON_CD IS NOT NULL` (PM-10 B)',
        '`MAX_ISSUE_QTY IS NULL OR ISSUED_QTY <= MAX_ISSUE_QTY` (PM-34 A)',
        '`PER_MEMBER_ISSUE_LIMIT_QTY`와 `PER_MEMBER_LIMIT_PERIOD_CD`는 함께 NULL / NOT NULL (PM-35 A)',
        '`DISCOUNT_POLICY_TYPE_CD = \'POINT_ACCRUAL\'`이면 `ACCRUAL_TRIGGER_CD IS NOT NULL AND POINT_VALID_MONTH_CNT IS NOT NULL AND POINT_VALID_MONTH_CNT >= 1 AND BENEFIT_METHOD_CD IN (\'FIXED_AMOUNT\', \'RATE\')`, 아니면 두 컬럼 NULL (PM-26 A)',
        '`ACCRUAL_TRIGGER_CD IS NULL OR ACCRUAL_TRIGGER_CD NOT IN (\'REVIEW_WRITTEN\', \'PHOTO_REVIEW_WRITTEN\') OR EMPLOYEE_EXCLUDED_YN = \'Y\'` (PM-150 A, 리뷰 PM-145 A)',
        '`DISCOUNT_POLICY_TYPE_CD = \'PAYMENT_METHOD_DISCOUNT\'`이면 `CONDITION_PAYMENT_METHOD_CD IS NOT NULL AND CONDITION_PAYMENT_METHOD_CD NOT IN (\'VIRTUAL_ACCOUNT\', \'ACCOUNT_TRANSFER\')`, 아니면 조건 3개 NULL (PM-27 A, 결제 10-4 B)',
        '`CONDITION_CARD_COMPANY_CD IS NULL OR CONDITION_PAYMENT_METHOD_CD IN (\'CARD\', \'ONE_CLICK\')`, `CONDITION_EASY_PAY_PROVIDER_CD IS NULL OR CONDITION_PAYMENT_METHOD_CD = \'EASY_PAY\'` (PM-27 A)',
        '`DISCOUNT_POLICY_TYPE_CD = \'FREEBIE\'`이면 `FREEBIE_ITEM_ID IS NOT NULL AND FREEBIE_QTY IS NOT NULL AND FREEBIE_QTY >= 1`, 아니면 사은품 3개 NULL. '
        '`SUBSTITUTE_FREEBIE_ITEM_ID IS NULL OR SUBSTITUTE_FREEBIE_ITEM_ID <> FREEBIE_ITEM_ID` (PM-29 A)',
        '`DISCOUNT_POLICY_TYPE_CD <> \'FREEBIE\' OR NOTICE_DESC IS NOT NULL` (사은품 행사는 유의 사항 필수, PM-43 A)',
        '`APPROVAL_REQUIRED_YN = \'Y\'` ⇔ `APPROVAL_STATUS_CD IS NOT NULL`. `APPROVAL_STATUS_CD IN (\'APPROVED\', \'REJECTED\')` ⇔ `APPROVAL_ADMIN_USER_ID IS NOT NULL AND APPROVAL_PROCESSED_AT IS NOT NULL` (NULL 상태면 둘 다 NULL, PM-38 A)',
        '`APPROVAL_ADMIN_USER_ID IS NULL OR APPROVAL_ADMIN_USER_ID <> AUTHOR_ADMIN_USER_ID` (작성자와 결재자는 다른 관리자, PM-38 A)',
        '`USE_YN = \'N\'` ⇔ `STOP_REASON_CD IS NOT NULL AND STOPPED_AT IS NOT NULL`. `USE_YN = \'Y\'`이면 `ISSUED_COUPON_REVOKED_YN = \'N\'` (PM-39 A)'])

# =========================================================== 3. 할인 정책 대상
table(t='PRM_DISCOUNT_POLICY_TARGET', ko='할인 정책 대상', en='Discount Policy Target',
 desc='할인 정책 × 대상 1건 × 포함/제외 = 1행 (PM-16 A). 대상 유형(스타일, 관리 분류, 브랜드, 시즌, 회원 등급)마다 FK 컬럼을 두고 유형에 맞는 하나만 채운다 (배타 CHECK, 선행 6). '
      '제외가 포함보다 우선하고, 상품 대상 행이 하나도 없으면 전 상품이 대상이다. 회원 등급 행이 없으면 모든 등급. 상품 판매 상세의 쿠폰 제외 `COUPON_EXCLUDED_YN`은 상품·장바구니 쿠폰에만 이 표보다 우선한다 (PM-17 A, 상품 31 C). '
      '함께 구매 할인은 포함 행에 구성 그룹 번호와 최소 수량을 둔다 (PM-24 A). 예: "코트 20% 즉시 할인" — 포함 관리 분류 아우터 > 코트, 제외 브랜드 "어반 라인", 제외 스타일 `MS26CTW003`.',
 basis='상품 31 C, 선행 6, PM-16 A, PM-17 A, PM-19 A, PM-24 A, PM-37 A',
 pk='대리 PK `DISCOUNT_POLICY_TARGET_ID` `AUTO_INCREMENT` (구성 그룹 번호·최소 수량을 가지는 행이라 대리 PK + UK, 선행 1)',
 delete='정책 시작 전에는 물리 삭제로 고친다. 시작 뒤에는 바꾸지 않는다 (PM-37 A). 정책을 물리 삭제할 때 먼저 지운다 (PM-40 A)',
 part='없음', keep='정책과 같이 (PM-40 A)',
 cols=[
 ('식별', [
  ('DISCOUNT_POLICY_TARGET_ID', '할인 정책 대상 고유 식별 번호', 'Discount Policy Target Unique Identifier', ID, 'N', '', 'PK', ''),
  fk('DISCOUNT_POLICY_ID', '할인 정책 식별 번호', 'Discount Policy Identifier', 'PRM_DISCOUNT_POLICY', extra='UK'),
  cd('TARGET_TYPE_CD', '대상 유형 코드', 'Target Type Code', desc='스타일, 관리 분류, 브랜드, 시즌, 회원 등급 (PM-16 A). 유형에 맞는 FK 하나만 채운다 (CK).', ck='CK (값 목록), UK'),
  cd('INCLUSION_TYPE_CD', '포함·제외 구분 코드', 'Inclusion Type Code', desc='포함, 제외 (PM-16 A). 제외가 우선. 회원 등급 제외 행은 그 등급을 빼는 뜻.'),
 ]),
 ('대상 (유형에 맞는 하나만)', [
  fk('STYLE_ID', '대상 스타일 식별 번호', 'Target Style Identifier', 'PRD_STYLE', 'Y', 'CK (테이블 수준)'),
  fk('CATEGORY_ID', '대상 관리 분류 식별 번호', 'Target Category Identifier', 'PRD_CATEGORY', 'Y', 'CK (테이블 수준)', desc='대·중·소 어느 단계든. 하위 분류를 모두 포함한다(경로 키 앞부분 일치, 앱 판단).'),
  fk('BRAND_ID', '대상 브랜드 식별 번호', 'Target Brand Identifier', 'PRD_BRAND', 'Y', 'CK (테이블 수준)', desc='브랜드면 그 아래 라인도 포함 (앱 판단).'),
  fk('SEASON_ID', '대상 시즌 식별 번호', 'Target Season Identifier', 'PRD_SEASON', 'Y', 'CK (테이블 수준)'),
  fk('GRADE_ID', '대상 회원 등급 식별 번호', 'Target Member Grade Identifier', 'MBR_GRADE', 'Y', 'CK (테이블 수준)',
     desc='등급 기준 버전 행. 판정은 등급 코드로 한다 (PM-19 A, 반영 해석: 버전이 바뀌어도 같은 등급 코드면 대상).'),
  ('TARGET_KEY_ID', '대상 식별 번호 (생성)', 'Target Key Identifier', ID, 'N', '', 'UK, 생성 컬럼 (STORED)',
   '`COALESCE(STYLE_ID, CATEGORY_ID, BRAND_ID, SEASON_ID, GRADE_ID)` (MY-10 A). UK (`DISCOUNT_POLICY_ID`, `TARGET_TYPE_CD`, `TARGET_KEY_ID`)로 같은 대상을 포함·제외 두 번 넣지 못한다.'),
 ]),
 ('함께 구매 (유형 함께 구매 할인의 포함 행만)', [
  qty('BUNDLE_GROUP_NO', '구성 그룹 번호', 'Bundle Group Number', '같은 번호끼리 한 구성 그룹 (PM-24 A). 예: 1 재킷 그룹, 2 팬츠 그룹. 함께 구매 할인의 포함 상품 행만 1 이상, 아니면 NULL (CK, 유형은 앱 검사).', null='Y', df='', ck='CK (테이블 수준)'),
  qty('BUNDLE_MIN_QTY', '구성 그룹 최소 수량', 'Bundle Group Minimum Quantity', '그룹마다 이 수량 이상 담으면 짝 1개 (PM-24 A). 구성 그룹 번호와 함께 NULL / NOT NULL (CK).', null='Y', df='', ck='CK (테이블 수준)'),
 ]),
 ],
 idx=['UK `UK_PRM_DISCOUNT_POLICY_TARGET_POLICY_TYPE_KEY` (`DISCOUNT_POLICY_ID`, `TARGET_TYPE_CD`, `TARGET_KEY_ID`) (원래 이름 `UK_PRM_DISCOUNT_POLICY_TARGET_DISCOUNT_POLICY_ID_TARGET_TYPE_CD_TARGET_KEY_ID`)',
      'IX `IX_PRM_DISCOUNT_POLICY_TARGET_STYLE_ID` (`STYLE_ID`), `IX_PRM_DISCOUNT_POLICY_TARGET_CATEGORY_ID` (`CATEGORY_ID`), `IX_PRM_DISCOUNT_POLICY_TARGET_BRAND_ID` (`BRAND_ID`), '
      '`IX_PRM_DISCOUNT_POLICY_TARGET_SEASON_ID` (`SEASON_ID`), `IX_PRM_DISCOUNT_POLICY_TARGET_GRADE_ID` (`GRADE_ID`) (FK, "이 상품에 쓸 수 있는 쿠폰" 역조회, PM-16 A)'],
 check=['`TARGET_TYPE_CD`에 맞는 FK 하나만 NOT NULL: `STYLE` → `STYLE_ID`, `CATEGORY` → `CATEGORY_ID`, `BRAND` → `BRAND_ID`, `SEASON` → `SEASON_ID`, `MEMBER_GRADE` → `GRADE_ID` (배타 CHECK, 선행 6, PM-16 A)',
        '`BUNDLE_GROUP_NO`와 `BUNDLE_MIN_QTY`는 함께 NULL / NOT NULL이고 NOT NULL이면 둘 다 1 이상, `INCLUSION_TYPE_CD = \'INCLUDE\'`, `TARGET_TYPE_CD <> \'MEMBER_GRADE\'` (PM-24 A)'])

# =========================================================== 4. 회원 쿠폰
table(t='PRM_MEMBER_COUPON', ko='회원 쿠폰', en='Member Coupon',
 desc='회원이 받은 쿠폰 1장 = 1행 (선행 15, PM-7 A). 상태는 사용 가능·예약·사용·만료·회수 5개이고 동시 사용은 조건부 UPDATE로 막는다. 발급 때 정책의 사용 기간을 실제 사용 시작·만료 일시로 복사한다 (PM-5 A). '
      '주문 상품 상세 `PRODUCT_MEMBER_COUPON_ID`·`CART_MEMBER_COUPON_ID`, 주문 `DELIVERY_FEE_MEMBER_COUPON_ID`, 장바구니 `SELECTED_MEMBER_COUPON_ID`가 가리킨다(2차 FK, 주문 넘김). '
      '복원은 같은 행 `USED` → `AVAILABLE`, 만료 일시 그대로 (PM-13 A). 경위는 회원 쿠폰 이력. 예: 회원 1001의 "니트 10% 쿠폰" — 12-01 다운로드, 12-03 주문 1 예약 → 사용, 12-10 반품으로 복원, 12-31 만료.',
 basis='선행 15, 주문 1-4 A, 클레임 CL-21 A, PM-5 A, PM-7 A, PM-9 A, PM-11 B, PM-12 A~PM-15 B, PM-33 B, PM-35 A, PM-39 A, PM-40 A',
 pk='대리 PK `MEMBER_COUPON_ID` `AUTO_INCREMENT`',
 delete='물리 삭제 (회원 소유 목록, 선행 4). 사용된 쿠폰과 이력은 주문 10년 삭제 배치가 주문 상품을 지운 뒤 함께 지운다. 사용되지 않은 쿠폰(만료·회수)은 만료·회수 + 1년 뒤 일 배치 (PM-40 A). 탈퇴 확정 트랜잭션은 그 회원의 사용되지 않은 쿠폰(사용 가능·만료·회수)과 이력을 바로 지운다. 사용된 쿠폰은 주문과 함께 남긴다 (개인정보 보호법 21조 1항, PM-46 A, PM-14 A의 탈퇴 회수를 바꿈). 주문 행(주문 상품 상세 쿠폰 2칸, 주문 배송비 쿠폰)이 가리키는 쿠폰은 사용되지 않았어도(취소로 복원된 뒤 만료 등) 미사용 1년 정리와 탈퇴 확정 삭제에서 빼고 주문 10년 삭제 배치가 지운다. 장바구니만 가리키면 장바구니 칸을 먼저 비우고 지운다 (주문 FK, PM-48 A, 주문 OC-343 A·OC-344 A)',
 part='없음 (주문 상품 상세·장바구니가 FK로 가리킴, MY-7 A)', keep='사용 쿠폰과 주문 행이 가리키는 쿠폰은 주문과 같이 10년, 그 밖의 미사용은 만료·회수 + 1년, 탈퇴 확정이면 즉시 (PM-40 A, PM-46 A, PM-48 A)',
 cols=[
 ('식별', [
  ('MEMBER_COUPON_ID', '회원 쿠폰 고유 식별 번호', 'Member Coupon Unique Identifier', ID, 'N', '', 'PK', '고객 화면 쿠폰함·상담 조회 번호로도 쓴다.'),
  fk('DISCOUNT_POLICY_ID', '할인 정책 식별 번호', 'Discount Policy Identifier', 'PRM_DISCOUNT_POLICY', extra='IX', desc='쿠폰 유형 정책만 (앱 검사 + 매일 검증, PM-1 A).'),
  fk('MEMBER_ID', '보유 회원 식별 번호', 'Holder Member Identifier', 'MBR_MEMBER', extra='IX',
     desc='계정 병합이면 흡수 계정 쿠폰의 이 값을 남는 계정으로 바꾸고 이력 1행 (PM-14 A). 탈퇴 확정이면 사용되지 않은 행은 지우고 사용된 행만 남는다 (PM-46 A).'),
 ]),
 ('상태', [
  cd('COUPON_STATUS_CD', '회원 쿠폰 상태 코드', 'Member Coupon Status Code',
     desc='사용 가능, 예약(결제 대기), 사용, 만료, 회수 (PM-7 A). 바꿀 때 UPDATE 조건에 이전 상태를 둔다(0행이면 거절, PM-12 A).'),
  ts('STATUS_CHANGED_AT', '상태 변경 일시', 'Status Changed At', '마지막 상태 변경 시각. 미사용 쿠폰 1년 삭제 기산(만료·회수)에 쓴다 (PM-40 A).', null='N'),
 ]),
 ('기간 (발급 때 복사)', [
  ts('USAGE_START_AT', '사용 시작 일시', 'Usage Start At', '발급 일시 또는 정책이 정한 시작 (PM-5 A).', null='N'),
  ts('EXPIRES_AT', '만료 일시', 'Expires At', '정책의 고정 종료 일시 또는 발급 + n일 (PM-5 A). 정책을 고쳐도 바뀌지 않는다. 사용 시작보다 뒤 (CK). 만료 배치가 지난 사용 가능 행을 `EXPIRED`로.', null='N', ck='CK (테이블 수준)'),
 ]),
 ('발급', [
  cd('ISSUE_ROUTE_CD', '발급 경로 코드', 'Issue Route Code',
     desc='가입, 첫 구매, 생일, 등급 쿠폰팩, 다운로드, 코드 입력, 관리자 지급, 클레임 보상 (PM-9 A). 경로별 사용률 집계에 쓴다. UTM은 두지 않는다 (PM-33 B).'),
  ts('ISSUED_AT', '발급 일시', 'Issued At', '1인 한도 기간 계산 기준 (PM-35 A).', null='N'),
  ('COUPON_PACK_ID', '근거 쿠폰팩 식별 번호', 'Basis Coupon Pack Identifier', ID, 'Y', '', '복합 FK → `PRM_COUPON_PACK_ITEM` PK, CK (테이블 수준)',
     '경로가 등급 쿠폰팩이면 필수, 아니면 NULL (CK). (`COUPON_PACK_ID`, `COUPON_PACK_APPLY_YM`, `DISCOUNT_POLICY_ID`) 복합 FK → 쿠폰팩 월별 구성 PK라 그 달 구성에 없는 정책은 발급하지 못한다 (PM-11 B).'),
  ('COUPON_PACK_APPLY_YM', '근거 쿠폰팩 적용 연월', 'Basis Coupon Pack Apply Year Month', 'VARCHAR(6)', 'Y', '', '복합 FK, CK (테이블 수준)', '쿠폰팩 ID와 함께 NULL / NOT NULL (CK). 예: `202612`.'),
  ref('CLAIM_ID', '근거 클레임 식별 번호', 'Basis Claim Identifier',
      desc='경로가 클레임 보상이면 필수, 아니면 NULL (CK, 클레임 CL-31 A). 클레임과 삭제 시점이 달라(주문 10년 / 미사용 1년) 값 참조, 클레임 매일 검증이 대조 (PM-9 A).'),
  fk('ISSUE_ADMIN_USER_ID', '지급 관리자 식별 번호', 'Granting Administrator Identifier', 'SYS_ADMIN_USER', 'Y', 'CK (테이블 수준)',
     desc='경로가 관리자 지급이면 필수, 아니면 NULL (CK). ' + _ADM),
 ]),
 ('예약·사용 (주문 사본)', [
  ref('RESERVED_ORDER_ID', '예약 주문 식별 번호', 'Reserved Order Identifier',
      desc='결제 대기 주문 생성 트랜잭션이 채운다 (PM-12 A). 상태가 예약이면 필수. 사용 가능으로 돌아가면 NULL. 주문 삭제 순서 때문에 값 참조(주문 상품이 이 행을 FK로 가리킴, PM-40 A).'),
  ts('RESERVED_AT', '예약 일시', 'Reserved At', '예약 주문 ID와 함께 NULL / NOT NULL (CK).', ck='CK (테이블 수준)'),
  ref('USED_ORDER_ID', '사용 주문 식별 번호', 'Used Order Identifier',
      desc='결제 완료 때 예약 주문 ID를 옮긴다 (PM-12 A). 상태가 사용이면 필수, 아니면 NULL (CK). 복원(PM-13 A)하면 NULL로 돌리고 앞선 사용은 이력에 남는다.'),
  ts('USED_AT', '사용 일시', 'Used At', '사용 주문 ID와 함께 NULL / NOT NULL (CK).', ck='CK (테이블 수준)'),
 ]),
 ('회수', [
  cd('REVOKE_REASON_CD', '회수 사유 코드', 'Revoke Reason Code', 'Y',
     desc='병합 한도, 정책 중지, 관리자 회수 (PM-14 A, PM-39 A). 탈퇴는 회수하지 않고 행을 지운다 (PM-46 A). 상태가 회수면 필수, 아니면 NULL (CK).', ck='CK (값 목록), CK (테이블 수준)'),
 ]),
 ],
 idx=['IX `IX_PRM_MEMBER_COUPON_MEMBER_STATUS_EXPIRES` (`MEMBER_ID`, `COUPON_STATUS_CD`, `EXPIRES_AT`) (쿠폰함·주문서, 원래 이름 `IX_PRM_MEMBER_COUPON_MEMBER_ID_COUPON_STATUS_CD_EXPIRES_AT`)',
      'IX `IX_PRM_MEMBER_COUPON_POLICY_MEMBER_ISSUED` (`DISCOUNT_POLICY_ID`, `MEMBER_ID`, `ISSUED_AT`) (1인 한도, PM-35 A, 원래 이름 `IX_PRM_MEMBER_COUPON_DISCOUNT_POLICY_ID_MEMBER_ID_ISSUED_AT`)',
      'IX `IX_PRM_MEMBER_COUPON_STATUS_EXPIRES` (`COUPON_STATUS_CD`, `EXPIRES_AT`) (만료 배치, 원래 이름 `IX_PRM_MEMBER_COUPON_COUPON_STATUS_CD_EXPIRES_AT`)',
      'IX `IX_PRM_MEMBER_COUPON_STATUS_CHANGED_AT` (`COUPON_STATUS_CD`, `STATUS_CHANGED_AT`) (미사용 1년 삭제, PM-40 A)',
      'FK `FK_PRM_MEMBER_COUPON_COUPON_PACK_ITEM` (`COUPON_PACK_ID`, `COUPON_PACK_APPLY_YM`, `DISCOUNT_POLICY_ID`) → `PRM_COUPON_PACK_ITEM` PK (PM-11 B)',
      'IX `IX_PRM_MEMBER_COUPON_COUPON_PACK_ID` (`COUPON_PACK_ID`, `COUPON_PACK_APPLY_YM`, `DISCOUNT_POLICY_ID`) (복합 FK)',
      'IX `IX_PRM_MEMBER_COUPON_RESERVED_ORDER_ID` (`RESERVED_ORDER_ID`), `IX_PRM_MEMBER_COUPON_USED_ORDER_ID` (`USED_ORDER_ID`) (결제 만료·취소 때 찾기, 값 참조)',
      'IX `IX_PRM_MEMBER_COUPON_CLAIM_ID` (`CLAIM_ID`, 값 참조), `IX_PRM_MEMBER_COUPON_ISSUE_ADMIN_USER_ID` (`ISSUE_ADMIN_USER_ID`, FK)',
      '테이블 간 조건: 사용 상태 행은 주문 상품 상세·주문의 쿠폰 칸이 가리키고, 예약·사용 주문 ID는 실제 주문이다 (애플리케이션 검사 + 매일 검증, PM-12 A)'],
 check=['`EXPIRES_AT` > `USAGE_START_AT` (PM-5 A)',
        '`COUPON_STATUS_CD = \'RESERVED\'` ⇔ `RESERVED_ORDER_ID IS NOT NULL`. `RESERVED_ORDER_ID`와 `RESERVED_AT`은 함께 NULL / NOT NULL (PM-12 A)',
        '`COUPON_STATUS_CD = \'USED\'` ⇔ `USED_ORDER_ID IS NOT NULL`. `USED_ORDER_ID`와 `USED_AT`은 함께 NULL / NOT NULL (PM-7 A, PM-13 A)',
        '`COUPON_STATUS_CD = \'REVOKED\'` ⇔ `REVOKE_REASON_CD IS NOT NULL` (PM-14 A, PM-39 A)',
        '`ISSUE_ROUTE_CD = \'GRADE_COUPON_PACK\'` ⇔ `COUPON_PACK_ID IS NOT NULL`. `COUPON_PACK_ID`와 `COUPON_PACK_APPLY_YM`은 함께 NULL / NOT NULL (PM-11 B)',
        '`ISSUE_ROUTE_CD = \'CLAIM_COMPENSATION\'` ⇔ `CLAIM_ID IS NOT NULL`. `ISSUE_ROUTE_CD = \'ADMIN_GRANT\'` ⇔ `ISSUE_ADMIN_USER_ID IS NOT NULL` (PM-9 A)'])

# =========================================================== 5. 회원 쿠폰 이력
table(t='PRM_MEMBER_COUPON_HIST', ko='회원 쿠폰 이력', en='Member Coupon History',
 desc='회원 쿠폰의 발급·예약·예약 해제·사용·복원·만료·회수·병합 이동 사건 1번 = 1행 (선행 15, PM-8 A). 관련 주문·주문 상품·클레임 ID와 행위자를 남긴다. '
      '복원 뒤 다시 쓰인 쿠폰의 앞선 사용 주문이 여기에만 남는다. 예: 쿠폰 501 — 발급, 예약(주문 1), 사용(주문 1), 복원(클레임 C20261210-…), 예약(주문 2), 사용(주문 2) 6행.',
 basis='선행 15, PM-8 A, PM-12 A~PM-14 A, PM-39 A',
 pk='대리 PK `MEMBER_COUPON_HIST_ID` `AUTO_INCREMENT`',
 delete='지우지 않고 회원 쿠폰을 지울 때 먼저 함께 지운다 (PM-40 A). 탈퇴 확정 때 사용되지 않은 쿠폰의 이력도 함께 (PM-46 A). 주문 행이 가리키는 쿠폰의 이력은 주문 10년 삭제 때 (PM-48 A)',
 part='없음 (행 단위로 회원 쿠폰과 함께 지움, MY-7 A)', keep='회원 쿠폰과 같이 (PM-40 A)',
 cols=[
 ('식별', [
  ('MEMBER_COUPON_HIST_ID', '회원 쿠폰 이력 고유 식별 번호', 'Member Coupon History Unique Identifier', ID, 'N', '', 'PK', ''),
  fk('MEMBER_COUPON_ID', '회원 쿠폰 식별 번호', 'Member Coupon Identifier', 'PRM_MEMBER_COUPON', extra='IX'),
 ]),
 ('사건', [
  cd('COUPON_EVENT_TYPE_CD', '쿠폰 사건 유형 코드', 'Coupon Event Type Code',
     desc='발급, 예약, 예약 해제, 사용, 복원, 만료, 회수, 병합 이동 (PM-8 A).'),
  cd('BEFORE_STATUS_CD', '이전 쿠폰 상태 코드', 'Before Coupon Status Code', 'Y', '발급 행은 NULL. 값 목록은 `COUPON_STATUS_CD` 재사용, 값 목록 CK를 함께 고친다.'),
  cd('AFTER_STATUS_CD', '다음 쿠폰 상태 코드', 'After Coupon Status Code', desc='병합 이동 행은 이전 상태와 같다. 값 목록은 `COUPON_STATUS_CD` 재사용.'),
  ts('OCCURRED_AT', '사건 발생 일시', 'Occurred At', '처리 시각.', null='N'),
  ('EVENT_DETAIL_DESC', '사건 상세', 'Event Detail Description', 'VARCHAR(334)', 'Y', '', '', '관리자 회수·지급 경위 등.'),
 ]),
 ('관련 거래 (값 참조)', [
  ref('ORDER_ID', '관련 주문 식별 번호', 'Related Order Identifier', desc='예약·예약 해제·사용·복원(전체 취소) 행 (PM-12 A, PM-13 A). 주문 삭제 순서 때문에 값 참조.'),
  ref('ORDER_ITEM_ID', '관련 주문 상품 식별 번호', 'Related Order Item Identifier', desc='상품 쿠폰이 걸린 주문 상품 (PM-8 A).'),
  ref('CLAIM_ID', '관련 클레임 식별 번호', 'Related Claim Identifier', desc='클레임 복원·보상 발급 행 (클레임 CL-21 A, CL-31 A).'),
  ref('BEFORE_MEMBER_ID', '이동 전 회원 식별 번호', 'Before Member Identifier', desc='병합 이동 행의 흡수 계정 (PM-14 A). 병합 이동이면 필수, 아니면 NULL (CK).'),
 ]),
 ],
 idx=['IX `IX_PRM_MEMBER_COUPON_HIST_MEMBER_COUPON_ID` (`MEMBER_COUPON_ID`, `OCCURRED_AT`) (FK, 쿠폰별 경위)',
      'IX `IX_PRM_MEMBER_COUPON_HIST_ORDER_ID` (`ORDER_ID`), `IX_PRM_MEMBER_COUPON_HIST_CLAIM_ID` (`CLAIM_ID`) (주문·클레임 대조, 값 참조)'],
 check=['`COUPON_EVENT_TYPE_CD = \'ISSUED\'` ⇔ `BEFORE_STATUS_CD IS NULL` (PM-8 A)',
        '`COUPON_EVENT_TYPE_CD IN (\'RESERVED\', \'RESERVATION_RELEASED\', \'USED\')`이면 `ORDER_ID IS NOT NULL` (PM-12 A)',
        '`COUPON_EVENT_TYPE_CD = \'MEMBER_MERGED\'` ⇔ `BEFORE_MEMBER_ID IS NOT NULL` (PM-14 A)'])

# =========================================================== 6. 쿠폰팩
table(t='PRM_COUPON_PACK', ko='쿠폰팩', en='Coupon Pack', ldel=True,
 desc='등급 월 쿠폰팩 마스터 (회원 C-160, PM-11 B). 회원 등급 `GRADE_COUPON_PACK_ID`가 가리키고, 매월 1일 발급 배치가 그 달 구성(쿠폰팩 월별 구성)을 읽어 등급 회원에게 쿠폰을 준다(배치 넘김). '
      '예: "VIP 월 쿠폰팩" — 12월 10% 쿠폰 2장 + 무료배송 쿠폰 3장, 1월 15% 쿠폰 1장 + 무료배송 쿠폰 3장.',
 basis='회원 C-160, PM-11 B, PM-40 A, 선행 4',
 pk='대리 PK `COUPON_PACK_ID` `AUTO_INCREMENT`',
 delete='논리 삭제 (마스터, 선행 4). 등급 행이 가리키면 사용 중지만. 가리키는 등급·회원 쿠폰이 없어진 뒤 1년이 지나면 물리 삭제 (PM-40 A)',
 part='없음', keep='가리키는 행이 없어진 뒤 1년 (PM-40 A)',
 cols=[
 ('식별·이름', [
  ('COUPON_PACK_ID', '쿠폰팩 고유 식별 번호', 'Coupon Pack Unique Identifier', ID, 'N', '', 'PK', '회원 등급 `GRADE_COUPON_PACK_ID`가 FK로 가리킨다.'),
  ('COUPON_PACK_NM', '쿠폰팩 이름', 'Coupon Pack Name', 'VARCHAR(50)', 'N', '', '', '고객 쿠폰함에 보이는 묶음 이름. 예: VIP 월 쿠폰팩.'),
  ('COUPON_PACK_DESC', '쿠폰팩 설명', 'Coupon Pack Description', 'VARCHAR(334)', 'Y', '', '', '내부 설명.'),
 ]),
 ('운영', [
  yn('USE_YN', '사용 여부', 'Use Yes or No', 'Y', 'N이면 월 발급 배치가 이 팩을 건너뛴다 (PM-11 B).'),
 ]),
 ])

# =========================================================== 7. 쿠폰팩 월별 구성
table(t='PRM_COUPON_PACK_ITEM', ko='쿠폰팩 월별 구성', en='Coupon Pack Monthly Item',
 desc='쿠폰팩 × 적용 연월 × 할인 정책 = 1행, 장수 (PM-11 B). 발급 배치는 그 달 행만 읽고, 다음 달 구성을 미리 넣어 두며, 지난 달 구성은 그대로 남는다(지난 달 행은 고치지 않음, 앱 검사). '
      '회원 쿠폰이 (쿠폰팩, 연월, 정책) 복합 FK로 가리킨다. 예: VIP 팩 `202612` — 니트 10% 정책 2장, 무료배송 정책 3장.',
 basis='회원 C-160, PM-11 B, 선행 1(단순 연결은 복합 PK)',
 pk='복합 PK (`COUPON_PACK_ID`, `APPLY_YM`, `DISCOUNT_POLICY_ID`) (단순 연결, 선행 1)',
 delete='발급 전 연월 행만 물리 삭제로 고친다. 발급된 연월은 회원 쿠폰이 가리켜 남는다. 쿠폰팩을 물리 삭제할 때 함께 (PM-40 A)',
 part='없음', keep='쿠폰팩과 같이 (PM-40 A)',
 cols=[
 ('식별', [
  fk('COUPON_PACK_ID', '쿠폰팩 식별 번호', 'Coupon Pack Identifier', 'PRM_COUPON_PACK', extra='PK'),
  ('APPLY_YM', '적용 연월', 'Apply Year Month', 'VARCHAR(6)', 'N', '', 'PK, CK (YYYYMM)', '이 구성을 발급할 달 (PM-11 B). 예: `202612`.'),
  fk('DISCOUNT_POLICY_ID', '할인 정책 식별 번호', 'Discount Policy Identifier', 'PRM_DISCOUNT_POLICY', extra='PK',
     desc='쿠폰 유형 정책만 (앱 검사 + 매일 검증). 정책의 1인 한도 기간 단위는 월로 둔다 (PM-35 A).'),
 ]),
 ('구성', [
  qty('ISSUE_QTY', '발급 장수', 'Issue Quantity', '이 달에 회원 1명에게 줄 장수 (1 이상).', df='1', ck='CK (1 이상)'),
 ]),
 ],
 idx=['IX `IX_PRM_COUPON_PACK_ITEM_DISCOUNT_POLICY_ID` (`DISCOUNT_POLICY_ID`, FK)'])

TABLE_GROUPS = [
 ('할인 정책', ['PRM_CAMPAIGN', 'PRM_DISCOUNT_POLICY', 'PRM_DISCOUNT_POLICY_TARGET']),
 ('회원 쿠폰', ['PRM_MEMBER_COUPON', 'PRM_MEMBER_COUPON_HIST']),
 ('쿠폰팩', ['PRM_COUPON_PACK', 'PRM_COUPON_PACK_ITEM']),
]

def vals(*v): return [(a, b, c, d, i) for i, (a, b, c, d) in enumerate(v, 1)]

def _load(rel, name):
    p = os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', rel)
    spec = importlib.util.spec_from_file_location(name, p)
    m = importlib.util.module_from_spec(spec); spec.loader.exec_module(m); return m

_COUPON_STATUS = vals(
   ('AVAILABLE', '사용 가능', 'Available', '발급·예약 해제·복원 뒤'),
   ('RESERVED', '예약', 'Reserved', '결제 대기 주문에 확보 (PM-12 A). 예약 주문 ID 필수'),
   ('USED', '사용', 'Used', '결제 완료. 사용 주문 ID 필수'),
   ('EXPIRED', '만료', 'Expired', '만료 일시 경과 (만료 배치, 결제 만료 때 만료 일시가 지났으면 바로)'),
   ('REVOKED', '회수', 'Revoked', '병합 한도·정책 중지·관리자 회수. 회수 사유 필수 (탈퇴는 행을 지움, PM-46 A)'))
CODES = {
 'DISCOUNT_POLICY_TYPE_CD': vals(
   ('PRODUCT_COUPON', '상품 쿠폰', 'Product Coupon', '주문 상품 상세 `PRODUCT_MEMBER_COUPON_ID` 칸'),
   ('CART_COUPON', '장바구니 쿠폰', 'Cart Coupon', '주문 상품 상세 `CART_MEMBER_COUPON_ID` 칸 (주문 전체에 배분)'),
   ('DELIVERY_FEE_COUPON', '배송비 쿠폰', 'Delivery Fee Coupon', '주문 `DELIVERY_FEE_MEMBER_COUPON_ID` 칸'),
   ('INSTANT_DISCOUNT', '즉시 할인', 'Instant Discount', '주문 상품 상세 `PRODUCT_DISCOUNT_POLICY_ID` 칸'),
   ('BUNDLE_DISCOUNT', '함께 구매 할인', 'Bundle Discount', '주문 상품 상세 `PRODUCT_DISCOUNT_POLICY_ID` 칸, 자동 적용 (OC-33 A, PM-24 A)'),
   ('PAYMENT_METHOD_DISCOUNT', '결제 수단 행사', 'Payment Method Discount', '주문 상품 상세 `PAYMENT_METHOD_DISCOUNT_POLICY_ID` 칸 (결제 10-4 B)'),
   ('FREEBIE', '사은품 행사', 'Free Gift Promotion', '주문 부가 정보 `PROMOTION_ID` 칸 (OC-139 A)'),
   ('POINT_ACCRUAL', '이벤트 적립', 'Event Point Accrual', '결제 적립 원장 이벤트 사유 행의 근거 (결제 1-2 A, PM-26 A)')),
 'BENEFIT_METHOD_CD': vals(
   ('FIXED_AMOUNT', '정액', 'Fixed Amount', '할인 금액 필수'),
   ('RATE', '정률', 'Rate', '할인율 필수, 최대 할인 금액 선택. 원 미만 내림'),
   ('FREE_SHIPPING', '무료배송', 'Free Shipping', '배송비 쿠폰만')),
 'USAGE_PERIOD_METHOD_CD': vals(
   ('FIXED_END', '고정 종료 일시', 'Fixed End', '쿠폰 사용 종료 일시 필수'),
   ('DAYS_AFTER_ISSUE', '발급 후 n일', 'Days After Issue', '발급 후 사용 일수 필수')),
 'DEFAULT_ISSUE_METHOD_CD': vals(
   ('AUTO', '자동 발급', 'Automatic', '가입·첫 구매·생일·쿠폰팩 배치나 사건이 발급'),
   ('DOWNLOAD', '다운로드', 'Download', '고객이 쿠폰 받기'),
   ('CODE_ENTRY', '코드 입력', 'Code Entry', '공용 쿠폰 코드 필수 (PM-10 B)'),
   ('ADMIN_GRANT', '관리자 지급', 'Administrator Grant', '상담원·관리자가 회원을 골라 지급')),
 'PER_MEMBER_LIMIT_PERIOD_CD': vals(
   ('ALL', '전체 기간', 'Entire Period', '정책 기간 전체에서 n장'),
   ('YEAR', '연', 'Year', '발급 일시의 달력 연도마다 n장 (생일 쿠폰)'),
   ('MONTH', '월', 'Month', '발급 일시의 달마다 n장 (월 쿠폰팩)')),
 'ACCRUAL_TRIGGER_CD': vals(
   ('PURCHASE_CONFIRMED', '구매 확정', 'Purchase Confirmed', '구매 확정 때 적립'),
   ('REVIEW_WRITTEN', '리뷰 작성', 'Review Written', '일반 리뷰'),
   ('PHOTO_REVIEW_WRITTEN', '포토 리뷰 작성', 'Photo Review Written', '사진이 있는 리뷰'),
   ('JOIN', '가입', 'Join', '가입 완료 때')),
 'CONDITION_PAYMENT_METHOD_CD': [],  # 아래에서 회원 그룹 값으로 채움
 'CONDITION_CARD_COMPANY_CD': [],
 'CONDITION_EASY_PAY_PROVIDER_CD': [],
 'APPROVAL_STATUS_CD': vals(
   ('PENDING', '결재 대기', 'Pending', '시작하지 않음'),
   ('APPROVED', '승인', 'Approved', '결재 관리자·일시 필수'),
   ('REJECTED', '반려', 'Rejected', '고쳐서 다시 올리면 대기로 (앱)')),
 'STOP_REASON_CD': vals(
   ('PLANNED_END', '정상 조기 종료', 'Planned Early End', '발급분은 만료까지 사용'),
   ('INPUT_ERROR', '입력 오류', 'Input Error', '긴급 중지. 발급분 회수를 함께 고를 수 있음 (PM-39 A)'),
   ('BUDGET_EXCEEDED', '예산 초과', 'Budget Exceeded', '예산 집계 배치가 멈춤 (PM-36 B)'),
   ('OTHER', '기타', 'Other', '상세 필수 (앱)')),
 'TARGET_TYPE_CD': vals(
   ('STYLE', '스타일', 'Style', '`STYLE_ID`'),
   ('CATEGORY', '관리 분류', 'Category', '`CATEGORY_ID`, 하위 분류 포함'),
   ('BRAND', '브랜드', 'Brand', '`BRAND_ID`, 하위 라인 포함'),
   ('SEASON', '시즌', 'Season', '`SEASON_ID`'),
   ('MEMBER_GRADE', '회원 등급', 'Member Grade', '`GRADE_ID` (PM-19 A)')),
 'INCLUSION_TYPE_CD': vals(
   ('INCLUDE', '포함', 'Include', ''),
   ('EXCLUDE', '제외', 'Exclude', '포함보다 우선')),
 'COUPON_STATUS_CD': _COUPON_STATUS,
 'ISSUE_ROUTE_CD': vals(
   ('JOIN', '가입', 'Join', '가입 완료 트랜잭션'),
   ('FIRST_PURCHASE', '첫 구매', 'First Purchase', '첫 구매 확정 뒤'),
   ('BIRTHDAY', '생일', 'Birthday', '등급 생일 쿠폰 정책 (회원 25-2)'),
   ('GRADE_COUPON_PACK', '등급 쿠폰팩', 'Grade Coupon Pack', '월 발급 배치. 쿠폰팩 근거 필수'),
   ('DOWNLOAD', '다운로드', 'Download', ''),
   ('CODE_ENTRY', '코드 입력', 'Code Entry', '공용 쿠폰 코드'),
   ('ADMIN_GRANT', '관리자 지급', 'Administrator Grant', '지급 관리자 필수'),
   ('CLAIM_COMPENSATION', '클레임 보상', 'Claim Compensation', '근거 클레임 필수 (CL-31 A)')),
 'REVOKE_REASON_CD': vals(
   ('MERGE_LIMIT', '병합 한도', 'Merge Limit Exceeded', '계정 병합 뒤 1인 한도를 넘는 쪽 (PM-14 A)'),
   ('POLICY_STOPPED', '정책 중지', 'Policy Stopped', '긴급 중지 발급분 회수 (PM-39 A)'),
   ('ADMIN_REVOKED', '관리자 회수', 'Administrator Revoked', '잘못 지급 등')),
 'COUPON_EVENT_TYPE_CD': vals(
   ('ISSUED', '발급', 'Issued', ''),
   ('RESERVED', '예약', 'Reserved', '결제 대기 주문'),
   ('RESERVATION_RELEASED', '예약 해제', 'Reservation Released', '결제 만료·실패 (만료 일시가 지났으면 다음 상태 만료)'),
   ('USED', '사용', 'Used', '결제 완료'),
   ('RESTORED', '복원', 'Restored', '전체 취소·반품 (PM-13 A, CL-21 A)'),
   ('EXPIRED', '만료', 'Expired', '만료 배치'),
   ('REVOKED', '회수', 'Revoked', ''),
   ('MEMBER_MERGED', '병합 이동', 'Member Merged', '이동 전 회원 필수 (PM-14 A)')),
 'BEFORE_STATUS_CD': _COUPON_STATUS,
 'AFTER_STATUS_CD': _COUPON_STATUS,
}

# 다른 도메인 그룹 재사용 값 (원래 번호): 결제 수단·카드사는 회원 그룹(결제 정의서가 같은 값으로 재사용), 간편결제사는 결제 그룹. 값은 결제 단일 출처에서 읽는다.
_PAY = _load('pay/data.py', 'pay_data_for_prm')
CODES['CONDITION_EASY_PAY_PROVIDER_CD'] = list(_PAY.CODES['EASY_PAY_PROVIDER_CD'])
CODES['CONDITION_CARD_COMPANY_CD'] = list(_PAY.CODES['CARD_COMPANY_CD'])
CODES['CONDITION_PAYMENT_METHOD_CD'] = list(_PAY.CODES['PAYMENT_METHOD_CD'])
CODE_PHASE = {('ACCRUAL_TRIGGER_CD', v): '3차' for v in ('REVIEW_WRITTEN', 'PHOTO_REVIEW_WRITTEN')}  # 리뷰가 3차라 리뷰 적립 계기 값도 3차 (차수-2 A, 차수-8 A)

# 프로모션 정책값 (공통코드 정책 그룹 `PROMOTION_POLICY`, CM-15 A·CM-17 A 형식: ATTR1 값, ATTR2 단위). 값은 모두 제안값, 정하지 않은 것은 빈 값 (CM-26 A).
# (코드, 한글, 영문, 값, 단위, 근거, 설명)
POLICY = [
 ('GRADE_EXCLUSION_RELEASE_DAYS', '등급 할인 제외 발매 일수', 'Grade Discount Exclusion Release Days', '7', 'DAY', '회원 C-162, PM-18 A', '발매(첫 판매 시작) 뒤 이 일수 안의 상품은 등급 할인을 자동으로 뺀다. 제안값'),
 ('GRADE_EXCLUSION_DISCOUNT_RT', '등급 할인 제외 할인율', 'Grade Discount Exclusion Discount Rate', '50', 'PERCENT', '회원 C-162, PM-18 A', '판매가 할인율이 이 값 이상이면 등급 할인을 자동으로 뺀다. 제안값'),
 ('BUDGET_AGGREGATION_INTERVAL', '예산 집계 주기', 'Budget Aggregation Interval', '10', 'MINUTE', 'PM-36 B', '예산 사용 금액 집계 배치 주기. 제안값'),
 ('APPROVAL_DISCOUNT_RT_LIMIT', '결재 필요 할인율 한도', 'Approval Discount Rate Limit', '50', 'PERCENT', 'PM-38 A', '정률 할인율이 이 값을 넘으면 결재 필요. 제안값'),
 ('APPROVAL_BUDGET_AMT_LIMIT', '결재 필요 예산 금액', 'Approval Budget Amount Limit', '10000000', 'KRW', 'PM-38 A, 쿠폰-3 A', '할인 비용이 이 금액을 넘으면 결재 필요. 처음 정책값'),
 ('STAT_RECALCULATION_DAYS', '할인 실적 다시 계산 일수', 'Discount Statistics Recalculation Days', '35', 'DAY', 'PM-173 A', '날마다 첫 집계가 최근 이 일수의 할인 실적을 원본으로 다시 계산해 어긋난 값을 바로잡는다'),
 ('STAT_CLOSE_MONTHS', '할인 실적 확정 개월', 'Discount Statistics Close Months', '48', 'MONTH', 'PM-189 A', '집계 일자에서 이 개월 수가 지나면 검증하고 실적을 확정한다. 가장 먼저 지워지는 원본(재고 확보 기록 5년)보다 먼저여야 한다'),
]

CONFIRMED_GROUPS = set()
CONFIRMED_TABLES = set()

CONFIRM = [
 ('테이블 이름', '7개 모두 후보 (`PRM_DISCOUNT_POLICY`, `PRM_DISCOUNT_POLICY_TARGET`, `PRM_MEMBER_COUPON`, `PRM_MEMBER_COUPON_HIST`, `PRM_COUPON_PACK`, `PRM_COUPON_PACK_ITEM`, `PRM_CAMPAIGN`, PM-41 A).', '테이블 7개'),
 ('정책값', '`PROMOTION_POLICY` 5개는 제안값이고 결재 필요 예산 금액은 [미정]이다. 출시 전에 정한다 (CM-26 A).', '`PROMOTION_POLICY`'),
 ('다른 도메인 반영 [닫힘]', '2026-12-20 닫음: 넘긴 일이 모두 반영됐다: 주문 OC-343~OC-345, 상품 PC-320~PC-323, 재고 IC-512, 결제 PYC-203~PYC-204, 회원 C-271~C-272, 시스템 SY-52~SY-54, 배치 BT-42~BT-43, 알림 NT-41~NT-43, 전시 PM-60 A.', '정책명세 넘김 사항'),
 ('2차 DDL', '모두 2차라 1차 DDL(63개)에 없다 (PM-41 A). DDL 대응 파일은 2차 때 만든다. 테스트 데이터는 컬럼 검토용으로만 만들었다(DB 적재 검증은 2차).', '구현 2차'),
]

PHASE = {t['t']: '2차' for t in T}  # 차수 계획표 util/phase_plan.py와 같음 (차수-1 B)
PHASE_COL = {('PRM_DISCOUNT_POLICY', 'EXHIBITION_ID'): '2차 생성 (3차 사용)'}  # 기획전이 3차 (차수-8 A)

# 2차 확정 12개 (PM-154~PM-186)는 phase2.py가 위 정의를 고쳐 만든다 (2026-12-25)
exec(compile(open(os.path.join(os.path.dirname(os.path.abspath(__file__)), 'phase2.py'), encoding='utf-8').read(), 'phase2.py', 'exec'))
