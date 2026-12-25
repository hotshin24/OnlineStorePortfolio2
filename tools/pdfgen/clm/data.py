# 클레임(CLM) 도메인 테이블·컬럼 정의 (제안, 확정 전). 고객 취소·반품·교환·수선·보증 환급·고객 보상 (2차).
# 근거: 주문 1-1 A(결제 뒤 취소는 클레임), 1-6 A, 4-5 A, 6-2 A, 선행 4·6·7·8, MY-7 A, 클레임 컬럼 검토 CL-1~CL-42 (2026-12-06). 테이블 이름은 후보다.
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

# =========================================================== 1. 클레임
table(t='CLM_CLAIM', ko='클레임', en='Claim',
 desc='고객 신청 하나 중 한 유형 = 1행 (CL-1 A). 주문 1건 안이고 상품은 클레임 상품 N행이다. 한 화면에서 반품과 교환을 함께 신청하면 유형마다 클레임을 만들고 신청 묶음 번호로 함께 보여 준다. '
      '유형은 취소·반품·교환·수선·보증 환급·고객 보상 6개 (CL-2 A)이고 유형별 필수·금지 컬럼은 CHECK로 막는다. 금액·환급·환불 계좌는 1:1 클레임 정산 상세 `CLM_CLAIM_SETTLEMENT`에 둔다 (CL-41 A). '
      '주문·결제·배송·재고가 클레임 ID를 가리킨다: 결제 환불 요청·추가 결제 원인은 FK(2차, CL-38 A), 배송 출고·회수 요청, 주문 상태 이력, 재고 원장은 값 참조 + 매일 검증 (CL-39 A). 배송 사고는 클레임을 가리키지 않고 클레임이 사고를 가리킨다 (배송 DC-219 A, CL-96 A). '
      '예: 반품 `C20261206-731905` — 니트 1벌 단순 변심, 자동 승인, 회수 → 검수 → 환불 → 완료.',
 basis='주문 1-1 A, 4-5 A, 6-2 A, 선행 6-1, CL-1 A~CL-5 A, CL-7 A, CL-9 A, CL-11 A, CL-15 A~CL-17 A, CL-25 A, CL-28 A, CL-30 A, CL-31 A, CL-34 A, CL-37 A, CL-41 A',
 pk='대리 PK `CLAIM_ID` `AUTO_INCREMENT` (MY-1 A). 업무 키는 클레임 번호 `CLAIM_NO` UK (CL-3 A)',
 delete='지우지 않는다(상태 코드로 끝냄, 선행 4). 주문 10년 삭제 배치가 주문 행보다 먼저 상태 이력 → 클레임 상품 → 정산 상세 → 클레임 순으로 지운다 (CL-40 A). 클레임 번호는 재사용 금지라 지우기 전에 `SYS_RETIRED_KEY`로 옮긴다 (CL-3 A)',
 part='없음 (결제 환불 요청·추가 결제가 FK로 가리킴, MY-7 A)', keep='주문과 같이 10년 (주문 10-10 C, CL-40 A)',
 cols=[
 ('식별', [
  ('CLAIM_ID', '클레임 고유 식별 번호', 'Claim Unique Identifier', ID, 'N', '', 'PK',
   '결제 환불 요청 `PAY_REFUND_REQUEST.SOURCE_CLAIM_ID`와 추가 결제 원인 `SOURCE_CLAIM_ID`가 FK로 가리킨다 (2차, CL-38 A). 배송·주문·재고는 값 참조 (CL-39 A).'),
  ('CLAIM_NO', '클레임 번호', 'Claim Number', 'VARCHAR(16)', 'N', '', 'UK, CK (형식)',
   '`C` + 접수일 8자리 + `-` + 무작위 6자리 (CK `REGEXP_LIKE(CLAIM_NO, \'^C[0-9]{8}-[0-9]{6}$\', \'c\')`, CL-3 A). UK가 충돌하면 다시 만든다. 주문번호와 모양이 달라 상담 때 구분된다. 재사용 금지. 예: `C20261206-731905`.'),
  fk('ORDER_ID', '주문 식별 번호', 'Order Identifier', 'ORD_ORDER', desc='클레임 1건은 주문 1건 안이다 (CL-1 A).'),
  cd('CLAIM_TYPE_CD', '클레임 유형 코드', 'Claim Type Code',
     desc='취소, 반품, 교환, 수선, 보증 환급, 고객 보상 (CL-2 A). 유형마다 쓰는 컬럼은 테이블 수준 CHECK와 정책명세 상태 전이표가 정한다. 행을 만든 뒤 바꾸지 않는다(교환 → 반품은 새 클레임, CL-17 A).'),
  ('REQUEST_GROUP_NO', '클레임 신청 묶음 번호', 'Claim Request Group Number', 'VARCHAR(16)', 'N', '', 'CK (형식)',
   '한 화면에서 여러 유형을 함께 신청하면 같은 값 (CL-1 A). 묶음의 첫 클레임 번호를 쓴다(혼자면 자기 번호). 화면 묶음 표시와 회수 합치기 판단에만 쓴다. 예: 반품 `C20261206-731905`와 교환 클레임이 같은 값.'),
  ('CONVERTED_FROM_CLAIM_ID', '전환 원래 클레임 식별 번호', 'Converted From Claim Identifier', ID, 'Y', '', 'FK → `CLM_CLAIM` (자기 참조)',
   '교환 불가로 반품이 된 클레임(CL-17 A)과 수선 불가로 보증 환급이 된 클레임(CL-30 A)이 원래 클레임을 가리킨다. 원래 클레임은 철회(사유 교환 불가·수선 불가)로 끝난다. '
   '같은 주문인지, 원래 클레임이 끝났는지는 애플리케이션 검사 + 매일 검증. 새 클레임은 회수를 다시 만들지 않고 원래 클레임의 회수·검수 결과를 쓴다(반영 해석: 검수 수량은 원래 클레임 상품에서 복사, 재고 반품 검수 원장은 다시 쓰지 않음).'),
 ]),
 ('신청자', [
  cd('APPLICANT_TYPE_CD', '클레임 신청자 유형 코드', 'Claim Applicant Type Code',
     desc='회원, 비회원 주문자, 선물 받는 사람, 관리자 대리 (CL-4 A). 선물 받는 사람은 교환만 신청한다 (CK, 주문 OC-6 A).'),
  fk('MEMBER_ID', '신청 회원 식별 번호', 'Applicant Member Identifier', 'MBR_MEMBER', 'Y',
     desc='신청자가 회원이면 채운다. 비회원 주문자·선물 받는 사람이면 NULL (CL-4 A). 회원 주문을 관리자가 대리 접수하면 주문 회원을 채운다.'),
  fk('PROXY_ADMIN_USER_ID', '대리 접수 관리자 식별 번호', 'Proxy Applicant Administrator Identifier', 'SYS_ADMIN_USER', 'Y', 'CK (테이블 수준)',
     desc='신청자 유형이 관리자 대리면 필수, 아니면 NULL (CK, CL-4 A). 전화·상담 접수. ' + _ADM),
  ts('REQUESTED_AT', '클레임 접수 일시', 'Claim Requested At', '신청 행 INSERT 시각. 클레임 번호의 날짜 8자리는 이 일시의 날짜다.', null='N'),
 ]),
 ('상태', [
  cd('CLAIM_STATUS_CD', '클레임 상태 코드', 'Claim Status Code',
     desc='접수, 승인, 회수 중, 검수 중, 처리 중, 완료, 철회, 거절 8개 (CL-7 A). 유형마다 거칠 수 없는 상태는 CHECK(취소는 회수 중·검수 중 금지, 고객 보상은 회수 중·검수 중 금지). '
          '전이는 정책명세 전이표 + UPDATE 조건에 이전 상태(0행이면 거절, 배송 DC-174 A와 같음). 상품 행이 모두 결과를 가지면 승인 합계 0 → 거절, 1 이상 → 완료로 판정한다 (CL-8 A).'),
  ts('STATUS_CHANGED_AT', '클레임 상태 변경 일시', 'Claim Status Changed At', '상태가 실제로 바뀐 시각. 상태 이력 행의 업무 발생 일시와 같다 (CL-10 A).', null='N'),
  yn('AUTO_APPROVAL_YN', '자동 승인 여부', 'Auto Approval Yes or No', 'N',
     '단순 변심·사이즈 사유이고 신청 기한 안, 청약철회 제한 아님이면 Y로 접수 즉시 승인 (CL-25 A, CL-33 A). 불량·오배송·표시 광고와 다름·보증 환급·수선·고객 보상은 관리자 승인.'),
  ts('APPROVED_AT', '클레임 승인 일시', 'Claim Approved At', '승인 트랜잭션 시각. 회수 요청·교환 재고 확보·교환 재발송 출고 요청을 같은 트랜잭션에서 만든다 (CL-13 A, CL-25 A).'),
  fk('APPROVED_BY_ADMIN_USER_ID', '승인 관리자 식별 번호', 'Approved By Administrator Identifier', 'SYS_ADMIN_USER', 'Y', 'CK (테이블 수준)',
     desc='관리자 승인이면 필수, 자동 승인이면 NULL (CK, CL-25 A). ' + _ADM),
  ts('COMPLETED_AT', '클레임 완료 일시', 'Claim Completed At', '완료·철회·거절로 끝난 시각. 끝 상태면 NOT NULL, 아니면 NULL (CK). 개인정보 보유 기간의 기산 (CL-40 A).', ck='CK (테이블 수준)'),
  ('ROW_VER', '행 버전', 'Row Version', 'INT', 'N', '1', 'CK (1 이상)',
   '상태·담당·금액 판정을 고칠 때마다 1 올린다(조건부 UPDATE). 상태 이력의 반영 직후 행 버전과 UK로 묶인다 (CL-10 A).'),
 ]),
 ('철회·거절', [
  ts('WITHDRAWN_AT', '클레임 철회 일시', 'Claim Withdrawn At', '철회 상태면 필수 (CK, CL-9 A). 고객 철회는 회수 운송장 집화 전(취소는 처리 중 전)까지만 받는다.', ck='CK (테이블 수준)'),
  cd('WITHDRAWAL_REASON_CD', '클레임 철회 사유 코드', 'Claim Withdrawal Reason Code', 'Y',
     '고객 요청, 회수 기한 경과(자동), 추가 결제 기한 경과(자동), 교환 불가(반품 전환), 수선 불가(보증 환급 전환) (CL-9 A, CL-16 A, CL-17 A, CL-30 A). 철회 상태면 필수, 아니면 NULL (CK).', ck='CK (값 목록), CK (테이블 수준)'),
  cd('WITHDRAWAL_ACTOR_TYPE_CD', '클레임 철회 행위자 유형 코드', 'Claim Withdrawal Actor Type Code', 'Y',
     '고객 철회는 회원·비회원, 자동 철회는 배치, 전환 철회는 관리자 (CL-9 A). 값 목록은 회원 그룹 `ACTOR_TYPE`(행위자 유형, 회원 C-227 A) 재사용, 값 목록 CK를 함께 고친다. 철회 사유와 함께 NULL / NOT NULL (CK).', n=20, ck='CK (값 목록), CK (테이블 수준)'),
  cd('REJECTION_REASON_CD', '클레임 거절 사유 코드', 'Claim Rejection Reason Code', 'Y',
     '청약철회 제한, 신청 기한 경과, 고객 사용·훼손, 미도착, 기타 (CL-9 A, CL-27 A, CL-33 A). 거절 상태면 필수, 아니면 NULL (CK).', ck='CK (값 목록), CK (테이블 수준)'),
  ('REJECTION_DETAIL_DESC', '클레임 거절 상세 사유', 'Claim Rejection Detail Description', 'VARCHAR(334)', 'Y', '', 'CK (테이블 수준)',
   '거절 사유와 함께 필수 (CK, CL-9 A). 고객 화면에 보인다. 예: 소매 안쪽 화장품 얼룩으로 사용 흔적 확인.'),
  fk('REJECTED_BY_ADMIN_USER_ID', '거절 관리자 식별 번호', 'Rejected By Administrator Identifier', 'SYS_ADMIN_USER', 'Y', 'CK (테이블 수준)',
     desc='거절 상태면 필수 (CK, CL-9 A). ' + _ADM),
 ]),
 ('담당·기한', [
  fk('RESPONSIBLE_ADMIN_USER_ID', '클레임 담당 관리자 식별 번호', 'Claim Responsible Administrator Identifier', 'SYS_ADMIN_USER', 'Y',
     desc='기한 감시 알림을 받는 관리자 (CL-11 A). NULL이면 클레임 역할 관리자 전체에 알린다. 담당 배정은 주문 행을 잠그지 않고 클레임 행만 고친다 (CL-37 A 예외). ' + _ADM),
  ts('ASSIGNED_AT', '담당 배정 일시', 'Assigned At', '담당 관리자를 정한 시각. 담당과 함께 NULL / NOT NULL (CK, CL-11 A).', ck='CK (테이블 수준)'),
  ts('APPROVAL_DUE_AT', '승인 처리 기한 일시', 'Approval Due At', '관리자 승인이 필요한 클레임의 승인 기한. 접수 때 영업일 달력(`SYS_BUSINESS_CALENDAR`)과 정책값 `CLAIM_APPROVAL_DUE_BUSINESS_DAYS`로 계산해 저장한다 (CL-11 A). 자동 승인이면 NULL.'),
  ts('PICKUP_DUE_AT', '회수 기한 일시', 'Pickup Due At',
     '승인 일시 + 정책값 `CLAIM_PICKUP_LIMIT_DAYS`. 이때까지 회수 운송장이 집화되지 않으면 일 배치가 자동 철회한다 (CL-9 A, CL-25 A). 맞교환이면 이 기한이 지나도 철회하지 않고 관리자 확인 목록에 올린다 (CL-15 A). 회수가 없는 유형·고객 직접 발송이면 NULL.'),
 ]),
 ('귀책', [
  cd('FAULT_PARTY_CD', '확정 귀책 코드', 'Confirmed Fault Party Code', 'Y',
     '고객, 판매자, 택배사 (CL-28 A). 상품 행 확정 사유의 기본 귀책(`CLAIM_REASON` `ATTR1`)으로 판매자 > 택배사 > 고객 순으로 정한다. 반품 배송비, 무료 횟수 차감, 1인 한도 복원이 이 값을 따른다. 검수 완료(회수 없는 유형은 승인) 때 채운다.', n=20),
  fk('FAULT_CONFIRMED_BY_ADMIN_USER_ID', '귀책 확정 관리자 식별 번호', 'Fault Confirmed By Administrator Identifier', 'SYS_ADMIN_USER', 'Y',
     desc='귀책을 확정한 관리자. 자동 승인 반품의 기본 귀책은 NULL (CL-28 A). ' + _ADM),
  ts('FAULT_CONFIRMED_AT', '귀책 확정 일시', 'Fault Confirmed At', '귀책 코드와 함께 NULL / NOT NULL (CK).', ck='CK (테이블 수준)'),
 ]),
 ('회수·교환', [
  cd('PICKUP_METHOD_CD', '회수 방식 코드', 'Pickup Method Code', 'Y',
     '택배 회수(배송 회수 요청을 만듦), 고객 직접 발송(회수 요청 없음. 2·3차는 관리자가 창고 도착 일자와 검수 수량을 바로 넣고(차수-13 A), 4차부터 미확인 입고 연결, CL-26 A). 반품·교환·수선·보증 환급만 채우고 취소·고객 보상은 NULL (CK).', ck='CK (값 목록), CK (테이블 수준)'),
  yn('PREPAID_EXCHANGE_YN', '맞교환 여부', 'Prepaid Exchange Yes or No', 'N',
     'Y면 교환 재발송 출고 요청에 선행 회수를 넣지 않고 바로 보낸다 (배송 DC-34 A). 교환이고 확정 귀책이 판매자(오출고·불량)일 때만 Y (CK, CL-15 A).', ck='CK (Y/N), CK (테이블 수준)'),
  fk('PREPAID_EXCHANGE_ADMIN_USER_ID', '맞교환 승인 관리자 식별 번호', 'Prepaid Exchange Administrator Identifier', 'SYS_ADMIN_USER', 'Y', 'CK (테이블 수준)',
     desc='맞교환 여부가 Y면 필수, N이면 NULL (CK, CL-15 A). ' + _ADM),
 ]),
 ('고객 부담 배송비', [
  amt('CUSTOMER_SHIPPING_FEE_AMT', '고객 부담 배송비', 'Customer Shipping Fee Amount',
      '반품은 주문에 저장된 반품 배송비 편도, 교환은 편도 × 2 (주문 OC-94 A, CL-16 A, CL-19 A). 확정 귀책이 판매자·택배사이거나 무료 처리 사유가 있으면 0. 교환은 추가 결제(교환 배송비)로 받은 뒤 승인하고, 반품은 환불액에서 뺀다(정산 상세).'),
  amt('REMOTE_AREA_SHIPPING_FEE_AMT', '도서산간 추가 배송비', 'Remote Area Shipping Fee Amount',
      '도서산간 주문이면 편도 추가 배송비 × 회수·재발송 횟수 (CL-16 A). 추가 결제 사유는 도서산간 추가 배송비 (결제 5-10 A).'),
  cd('SHIPPING_FEE_WAIVER_REASON_CD', '배송비 면제 사유 코드', 'Shipping Fee Waiver Reason Code', 'Y',
     '판매자 귀책, 택배사 귀책, 등급 월 무료 횟수, 등급 무료배송 (CL-16 A, CL-19 A, CL-34 A, 주문 OC-267 A). 면제면 고객 부담 배송비 0.', ck='CK (값 목록), CK (테이블 수준)'),
 ]),
 ('등급 무료 교환·반품', [
  yn('FREE_COUNT_USED_YN', '월 무료 교환·반품 사용 여부', 'Monthly Free Return Exchange Used Yes or No', 'N',
     '이번 클레임이 등급 월 무료 횟수를 썼으면 Y (CL-34 A). 고객 귀책 단순 변심·사이즈 사유만 차감한다. 철회·거절되면 N으로 되돌린다. 신청 회원 행을 잠근 뒤 센다 (CL-37 A).'),
  ('FREE_COUNT_MONTHLY_LIMIT_CNT', '판정 당시 월 무료 횟수', 'Monthly Free Count Limit at Judgment', 'INT', 'Y', '', 'CK (0 이상)',
   '신청 당시 회원 등급의 `MONTHLY_FREE_RETURN_EXCHANGE_LIMIT_CNT` 사본 (CL-34 A, 신청 당시 기준). 0은 없음, NULL은 무제한(회원 C-161 A와 같은 뜻). 주문 당시 사본(주문 OC-262 A)은 참고용.'),
  ('FREE_COUNT_USE_SN', '이번 달 무료 사용 순번', 'Monthly Free Use Sequence Number', 'INT', 'Y', '', 'CK (테이블 수준)',
   '사용 여부 Y면 신청 월 안에서 몇 번째 사용인지(1 이상), N이면 NULL (CK). 이번 달 사용 수 = 같은 회원·같은 신청 월의 진행·완료 클레임 중 사용 Y인 수 (CL-34 A).'),
 ]),
 ('수선 (유형이 수선일 때만)', [
  cd('REPAIR_CHARGE_TYPE_CD', '수선 비용 구분 코드', 'Repair Charge Type Code', 'Y',
     '무상(품질보증 기간 안 하자), 유상(고객 부주의) (CL-30 A, 소비자분쟁해결기준 별표 3). 유형이 수선이면 필수, 아니면 NULL (CK).', n=20, ck='CK (값 목록), CK (테이블 수준)'),
  amt('REPAIR_FEE_AMT', '수선비', 'Repair Fee Amount',
      '유상이면 1 이상이고 추가 결제(새 사유 "수선비", 결제 넘김)로 받은 뒤 수선한다. 무상이면 0 (CK, CL-30 A).', ck='CK (0 이상), CK (테이블 수준)'),
  cd('REPAIR_PLACE_CD', '수선처 구분 코드', 'Repair Place Code', 'Y', '내부 수선실, 외부 수선 업체 (CL-30 A). 유형이 수선이면 필수 (CK).', n=20, ck='CK (값 목록), CK (테이블 수준)'),
  fk('REPAIR_VENDOR_ID', '외부 수선 업체 식별 번호', 'Repair Vendor Identifier', 'SYS_EXTERNAL_VENDOR', 'Y', 'CK (테이블 수준)',
     desc='수선처가 외부 업체면 필수, 아니면 NULL (CK, CL-30 A). 업체 PK `EXTERNAL_VENDOR_ID`를 가리킨다(이름만 다른 FK, 시스템 SY-20 A).'),
  ts('REPAIR_STARTED_AT', '수선 시작 일시', 'Repair Started At', '검수에서 수선 가능으로 보고 수선처에 넘긴 시각 (CL-30 A).'),
  ts('REPAIR_COMPLETED_AT', '수선 완료 일시', 'Repair Completed At', '수선 완료 트랜잭션에서 수선 재발송 출고 요청(배송 DC-43 B)을 만들고 완료 알림을 넘긴다. 시작 일시 이후 (CK).', ck='CK (테이블 수준)'),
  ('REPAIR_DESC', '수선 내용', 'Repair Description', 'VARCHAR(334)', 'Y', '', '', '예: 앞판 둘째 단추 교체, 실 보강.'),
 ]),
 ('고객 보상 (유형이 고객 보상일 때만)', [
  cd('COMPENSATION_CAUSE_CD', '보상 원인 코드', 'Compensation Cause Code', 'Y',
     '배송 사고, 출고 지연, 도착 보장 위반, 기타 (CL-31 A). 유형이 고객 보상이면 필수, 아니면 NULL (CK).', ck='CK (값 목록), CK (테이블 수준)'),
  ref('COMPENSATION_WAYBILL_ACCIDENT_ID', '보상 원인 출고 운송장 사고 식별 번호', 'Compensation Source Waybill Accident Identifier',
      desc='원인이 배송 사고(출고)면 배송 `DLV_WAYBILL_ACCIDENT` PK 값 (CL-31 A). 사고 1 : 클레임 N이고, 사고의 보상 클레임은 이 칸으로만 찾는다(배송 DC-219 A, CL-97 A). 사고가 있는지와 그 사고 운송장에 이 클레임의 주문 상품이 들어 있는지 매일 검증한다 (CL-96 A).'),
  ref('COMPENSATION_PICKUP_WAYBILL_ACCIDENT_ID', '보상 원인 회수 운송장 사고 식별 번호', 'Compensation Source Pickup Waybill Accident Identifier',
      desc='원인이 회수 중 분실·훼손이면 배송 `DLV_PICKUP_WAYBILL_ACCIDENT` PK 값 (CL-31 A). 사고 1 : 클레임 N이고, 사고의 보상 클레임은 이 칸으로만 찾는다(배송 DC-219 A, CL-97 A). 사고가 있는지와 그 회수 요청의 주문이 이 클레임의 주문인지 매일 검증한다 (CL-96 A).'),
  cd('COMPENSATION_MEANS_CD', '보상 수단 코드', 'Compensation Means Code', 'Y',
     '적립금, 예치금, 쿠폰, 보상품, 원결제 부분 환불 (CL-31 A). 적립금·예치금은 결제 원장 사유(결제 넘김), 쿠폰은 프로모션 넘김, 보상품은 클레임 상품 행이 비주문 출고(유형 보상품, 배송 DC-42 A)의 원천, 부분 환불은 환불 요청. 유형이 고객 보상이면 필수 (CK).', ck='CK (값 목록), CK (테이블 수준)'),
  amt('COMPENSATION_AMT', '보상 금액', 'Compensation Amount', '적립금·예치금·부분 환불이면 1 이상, 쿠폰·보상품이면 0 (쿠폰 금액은 프로모션, 보상품은 상품 행) (CK, CL-31 A). 예: 도착 보장 위반 적립금 3,000원.', ck='CK (0 이상), CK (테이블 수준)'),
 ]),
 ],
 idx=['UK `UK_CLM_CLAIM_CLAIM_NO` (`CLAIM_NO`) (재사용 금지, CL-3 A)',
      'UK `UK_CLM_CLAIM_CLAIM_ID_ORDER_ID` (`CLAIM_ID`, `ORDER_ID`) (고객센터 1:1 문의 복합 FK 대상, 고객센터 CL-51 A)',
      'IX `IX_CLM_CLAIM_ORDER_ID` (`ORDER_ID`, FK, 주문별 클레임 목록·진행 중 클레임 확인 CL-36 A)',
      'IX `IX_CLM_CLAIM_MEMBER_ID_REQUESTED_AT` (`MEMBER_ID`, `REQUESTED_AT`) (FK, 내 클레임 목록·월 무료 횟수 집계 CL-34 A)',
      'IX `IX_CLM_CLAIM_REQUEST_GROUP_NO` (`REQUEST_GROUP_NO`) (신청 묶음, CL-1 A)',
      'IX `IX_CLM_CLAIM_STATUS_PICKUP_DUE_AT` (`CLAIM_STATUS_CD`, `PICKUP_DUE_AT`) (회수 기한 자동 철회, CL-9 A)',
      'IX `IX_CLM_CLAIM_RESPONSIBLE_ADMIN_USER_ID_STATUS` (`RESPONSIBLE_ADMIN_USER_ID`, `CLAIM_STATUS_CD`) (FK, 담당자 처리 목록·기한 감시, CL-11 A)',
      'IX `IX_CLM_CLAIM_CONVERTED_FROM_CLAIM_ID` (`CONVERTED_FROM_CLAIM_ID`, FK)',
      'IX `IX_CLM_CLAIM_PROXY_ADMIN_USER_ID` (`PROXY_ADMIN_USER_ID`, FK)', 'IX `IX_CLM_CLAIM_APPROVED_BY_ADMIN_USER_ID` (`APPROVED_BY_ADMIN_USER_ID`, FK)',
      'IX `IX_CLM_CLAIM_REJECTED_BY_ADMIN_USER_ID` (`REJECTED_BY_ADMIN_USER_ID`, FK)', 'IX `IX_CLM_CLAIM_FAULT_CONFIRMED_BY_ADMIN_USER_ID` (`FAULT_CONFIRMED_BY_ADMIN_USER_ID`, FK)',
      'IX `IX_CLM_CLAIM_PREPAID_EXCHANGE_ADMIN_USER_ID` (`PREPAID_EXCHANGE_ADMIN_USER_ID`, FK)', 'IX `IX_CLM_CLAIM_REPAIR_VENDOR_ID` (`REPAIR_VENDOR_ID`, FK)',
      'IX `IX_CLM_CLAIM_COMPENSATION_WAYBILL_ACCIDENT_ID` (`COMPENSATION_WAYBILL_ACCIDENT_ID`, 값 참조)',
      'IX `IX_CLM_CLAIM_COMPENSATION_PICKUP_WAYBILL_ACCIDENT_ID` (`COMPENSATION_PICKUP_WAYBILL_ACCIDENT_ID`, 값 참조, 회수 사고 화면의 보상 클레임, CL-97 A)'],
 check=['`APPLICANT_TYPE_CD = \'GIFT_RECIPIENT\'`이면 `CLAIM_TYPE_CD = \'EXCHANGE\'` (CL-4 A, 주문 OC-6 A). `APPLICANT_TYPE_CD = \'ADMIN_PROXY\'`이면 `PROXY_ADMIN_USER_ID IS NOT NULL`, 아니면 NULL',
        '`CLAIM_TYPE_CD IN (\'CANCEL\', \'COMPENSATION\')`이면 `CLAIM_STATUS_CD NOT IN (\'COLLECTING\', \'INSPECTING\')`이고 `PICKUP_METHOD_CD IS NULL`. 그 밖의 유형은 `CLAIM_STATUS_CD = \'REQUESTED\'`일 때만 회수 방식 NULL 허용 (CL-7 A, CL-26 A)',
        '`CLAIM_STATUS_CD IN (\'COMPLETED\', \'WITHDRAWN\', \'REJECTED\')`이면 `COMPLETED_AT IS NOT NULL`, 아니면 NULL',
        '`CLAIM_STATUS_CD = \'WITHDRAWN\'`이면 `WITHDRAWN_AT`, `WITHDRAWAL_REASON_CD`, `WITHDRAWAL_ACTOR_TYPE_CD` 모두 NOT NULL, 아니면 모두 NULL (CL-9 A)',
        '`CLAIM_STATUS_CD = \'REJECTED\'`이면 `REJECTION_REASON_CD`, `REJECTION_DETAIL_DESC`, `REJECTED_BY_ADMIN_USER_ID` 모두 NOT NULL, 아니면 모두 NULL (CL-9 A)',
        '`APPROVED_AT IS NOT NULL AND AUTO_APPROVAL_YN = \'N\'`이면 `APPROVED_BY_ADMIN_USER_ID IS NOT NULL`. `AUTO_APPROVAL_YN = \'Y\'`이면 `APPROVED_BY_ADMIN_USER_ID IS NULL` (CL-25 A)',
        '`RESPONSIBLE_ADMIN_USER_ID`와 `ASSIGNED_AT`, `FAULT_PARTY_CD`와 `FAULT_CONFIRMED_AT`은 각각 함께 NULL / NOT NULL (CL-11 A, CL-28 A)',
        '`PREPAID_EXCHANGE_YN = \'Y\'`이면 `CLAIM_TYPE_CD = \'EXCHANGE\'`, `FAULT_PARTY_CD = \'SELLER\'`, `PREPAID_EXCHANGE_ADMIN_USER_ID IS NOT NULL`. N이면 관리자 NULL (CL-15 A, 귀책 NULL이면 Y를 막음)',
        '`SHIPPING_FEE_WAIVER_REASON_CD IS NOT NULL`이면 `CUSTOMER_SHIPPING_FEE_AMT = 0 AND REMOTE_AREA_SHIPPING_FEE_AMT = 0` (CL-16 A, CL-19 A)',
        '`FREE_COUNT_USED_YN = \'Y\'`이면 `FREE_COUNT_USE_SN IS NOT NULL AND FREE_COUNT_USE_SN >= 1`, N이면 `FREE_COUNT_USE_SN IS NULL` (CL-34 A)',
        '`CLAIM_TYPE_CD = \'REPAIR\'`이면 `REPAIR_CHARGE_TYPE_CD`, `REPAIR_PLACE_CD` NOT NULL, 아니면 수선 그룹 모두 NULL이고 `REPAIR_FEE_AMT = 0`. `REPAIR_CHARGE_TYPE_CD = \'PAID\'`이면 `REPAIR_FEE_AMT >= 1`, `\'FREE\'`이면 0. '
        '`REPAIR_PLACE_CD = \'EXTERNAL_VENDOR\'`이면 `REPAIR_VENDOR_ID IS NOT NULL`, 아니면 NULL. `REPAIR_COMPLETED_AT IS NOT NULL`이면 `REPAIR_STARTED_AT IS NOT NULL AND REPAIR_COMPLETED_AT >= REPAIR_STARTED_AT` (CL-30 A)',
        '`CLAIM_TYPE_CD = \'COMPENSATION\'`이면 `COMPENSATION_CAUSE_CD`, `COMPENSATION_MEANS_CD` NOT NULL, 아니면 보상 그룹 모두 NULL이고 `COMPENSATION_AMT = 0`. '
        '`COMPENSATION_MEANS_CD IN (\'POINT\', \'DEPOSIT\', \'PARTIAL_REFUND\')`이면 `COMPENSATION_AMT >= 1`, `\'COUPON\'`, `\'COMPENSATION_ITEM\'`이면 0 (CL-31 A)',
        '테이블 간 조건 (앱 검사 + 매일 검증, CL-39 A): 전환 원래 클레임이 같은 주문이고 철회(교환 불가·수선 불가)로 끝났는지, 환불이 있는 유형(취소·반품·보증 환급, 고객 보상 중 부분 환불)에 정산 상세 행이 있는지, 자기 자신을 가리키지 않는지(자기 `AUTO_INCREMENT` 컬럼은 CHECK에 못 씀). '
        '보상 원인 사고가 있고 그 사고 운송장에 이 클레임의 주문 상품이 들어 있는지(회수 사고는 회수 요청의 주문), 사고는 운송장과 함께 5년 뒤 지워지므로 아직 완료되지 않았거나 최근 완료된 클레임만 (CL-96 A)'])

# =========================================================== 2. 클레임 정산 상세 (1:1)
table(t='CLM_CLAIM_SETTLEMENT', ko='클레임 정산 상세 (클레임과 1:1)', en='Claim Settlement Detail', pii=True,
 desc='환불이 있는 클레임(취소·반품·보증 환급, 고객 보상 중 원결제 부분 환불)의 금액 계산·환급 기한·지연배상·환불 계좌를 1행에 둔다 (CL-41 A, 규칙 5 예외: 클레임과 1:1 공유 PK). '
      '상태 흐름(클레임 행)과 돈 계산(이 행)을 고치는 시점이 달라 행 잠금 범위를 나눈다. 1:1 조건은 앱 검사 + 매일 검증. '
      '상품별 출처별 금액은 클레임 상품 행에 두고 이 행에는 합계와 클레임 전체 차감 항목을 둔다 (CL-18 A). 수단별 환불 지시 금액으로 결제 환불 요청을 결제마다 1건 만든다 (CL-22 A). '
      '예: 코트 반품 환불 120,000원 − 재청구 기본 배송비 3,000원 − 반품 배송비 3,500원 = PG 환불 113,500원.',
 basis='CL-18 A~CL-24 A, CL-40 A, CL-41 A, 결제 1-3 A·5-3 A·5-8 A, 주문 OC-96 A·OC-267 A, 회원 43-4, 전자상거래법 18조 2항, 시행령 21조의3',
 pk='`CLAIM_ID` 공유 PK (`AUTO_INCREMENT` 없음, CL-41 A)',
 delete='클레임 행과 함께 주문 10년 삭제 배치가 지운다 (CL-40 A). 환불 계좌번호 암호문은 환불 완료 트랜잭션에서 NULL, 계좌 마스킹·예금주는 완료 + 5년 뒤 일 배치가 NULL (회원 43-4, 개인정보 보유 공통 컬럼)',
 part='없음', keep='클레임과 같이 10년. 환불 계좌 개인정보는 완료 + 5년 (전자상거래법 시행령 6조, CL-40 A)',
 cols=[
 ('식별', [
  fk('CLAIM_ID', '클레임 식별 번호', 'Claim Identifier', 'CLM_CLAIM', extra='PK',
     desc='클레임과 1:1 (CL-41 A). 환불이 있는 유형만 행이 있다(앱 검사 + 매일 검증).'),
 ]),
 ('수단별 환불 지시', [
  amt('PG_REFUND_AMT', 'PG 환불 지시 금액', 'PG Refund Instruction Amount',
      '상품 행 결제 분담 환불 합계 − 차감(①번 수단) (CL-19 A, CL-22 A). 결제마다 나눠 환불 요청을 만든다 (결제 PYC-139 A).'),
  amt('DEPOSIT_RESTORE_AMT', '예치금 복원 지시 금액', 'Deposit Restore Instruction Amount', '상품 행 예치금 복원 합계 − 차감(②번 수단).'),
  amt('POINT_RESTORE_AMT', '적립금 복원 지시 금액', 'Point Restore Instruction Amount',
      '상품 행 구매 적립·기타 적립 적립금 복원 합계 − 차감(③번 수단). 원래 적립 건 복원·유예 새 적립 행은 결제가 처리한다 (결제 PYC-164 A, CL-21 A).'),
  amt('ADDITIONAL_PAYMENT_REQUIRED_AMT', '부족분 추가 결제 금액', 'Additional Payment Required Amount',
      '세 수단을 모두 차감해도 모자란 배송비·차감액. 1 이상이면 추가 결제(새 사유 "반품 배송비", 결제 넘김)를 받은 뒤 처리한다 (CL-19 A).'),
 ]),
 ('상품 행 합계', [
  amt('ITEM_PAYMENT_REFUND_TOTAL_AMT', '결제 분담 환불 합계', 'Item Payment Refund Total Amount', '클레임 상품 `ITEM_PAYMENT_REFUND_AMT` 합계 (CL-18 A, 앱 검사 + 매일 검증).'),
  amt('DEPOSIT_RESTORE_TOTAL_AMT', '예치금 복원 합계', 'Deposit Restore Total Amount', '클레임 상품 `DEPOSIT_RESTORE_AMT` 합계.'),
  amt('POINT_RESTORE_TOTAL_AMT', '적립금 복원 합계', 'Point Restore Total Amount', '클레임 상품 구매 적립·기타 적립 복원액 합계.'),
  amt('EARNED_POINT_CANCEL_TOTAL_AMT', '적립 예정 취소 합계', 'Earned Point Cancel Total Amount', '클레임 상품 `EARNED_POINT_CANCEL_AMT` 합계. 결제가 예정 원장 행을 취소한다 (CL-21 A).'),
 ]),
 ('차감 항목', [
  amt('REBILLED_DELIVERY_FEE_AMT', '재청구 기본 배송비', 'Rebilled Delivery Fee Amount',
      '반품으로 남은 금액(상품 금액 − 상품 할인)이 무료배송 기준 아래로 내려가면 무료였던 기본 배송비 (주문 OC-96 A, CL-19 A). 주문 당시 등급 무료배송 회원이면 0 (주문 OC-267 A).'),
  amt('RETURN_SHIPPING_FEE_DEDUCTION_AMT', '반품 배송비 차감액', 'Return Shipping Fee Deduction Amount',
      '클레임 행의 고객 부담 배송비 + 도서산간 추가 배송비 중 환불에서 빼는 금액 (CL-19 A). 교환 배송비는 추가 결제라 여기 넣지 않는다.'),
  amt('FREEBIE_UNRETURNED_DEDUCTION_AMT', '사은품 미반환 차감액', 'Unreturned Free Gift Deduction Amount',
      '사은품 클레임 상품 행의 미반환 수량 × 주문에 저장된 사은품 가액 (CL-20 A, 가액 사본은 주문 넘김).'),
  amt('POINT_RECOVERY_SHORTAGE_DEDUCTION_AMT', '적립금 회수 부족 차감액', 'Point Recovery Shortage Deduction Amount',
      '확정 적립금 회수액이 회원 적립금 잔액보다 큰 부족분 (CL-21 A).'),
  amt('PG_DEDUCTION_AMT', 'PG 환불 차감액', 'PG Refund Deduction Amount', '차감 합계를 ① PG ② 예치금 ③ 적립금 순으로 뺀 금액 중 ① (CL-19 A).'),
  amt('DEPOSIT_DEDUCTION_AMT', '예치금 복원 차감액', 'Deposit Restore Deduction Amount', '② 예치금에서 뺀 금액.'),
  amt('POINT_DEDUCTION_AMT', '적립금 복원 차감액', 'Point Restore Deduction Amount', '③ 적립금에서 뺀 금액.'),
 ]),
 ('쿠폰·적립·임직원 한도', [
  yn('COUPON_RESTORE_YN', '쿠폰 복원 여부', 'Coupon Restore Yes or No', 'N',
     '그 쿠폰이 걸린 주문 상품이 이 클레임으로 모두 취소·반품되고 유효기간이 남았으면 Y (CL-21 A). 부분 반품의 쿠폰 배분액은 환불하지 않고 상품 행 환원액으로만 기록한다. 복원 실행은 프로모션 넘김.'),
  amt('CONFIRMED_POINT_RECOVERY_AMT', '확정 적립금 회수액', 'Confirmed Point Recovery Amount', '이미 확정된 구매 적립금 중 반품 수량만큼 회수할 금액 (CL-21 A, 구매 확정 뒤 반품 CL-36 A).'),
  amt('EMPLOYEE_LIMIT_RESTORE_AMT', '임직원 할인 한도 되돌림 금액', 'Employee Discount Limit Restore Amount', '주문한 연도 한도 행에서 빼는 금액 (주문 6-9 A, CL-21 A).'),
 ]),
 ('과세', [
  amt('TAXABLE_REFUND_AMT', '과세 환불액', 'Taxable Refund Amount', '과세 상품 행 환불액 − 과세 차감 항목 (CL-24 A). 사은품 미반환 차감은 과세 대상에서 뺀다. PG 부분 취소의 과세 금액으로 넘긴다.'),
  amt('TAX_FREE_REFUND_AMT', '면세 환불액', 'Tax Free Refund Amount', '면세 상품 행 환불액 (CL-24 A).'),
  amt('VAT_REFUND_AMT', '부가세 환불액', 'Value Added Tax Refund Amount', '과세 환불액 × 10/110, 원 미만 버림 (주문 6-7 A와 같은 식). 결제가 현금영수증 부분 취소·수정세금계산서에 쓴다 (주문 OC-25 B).'),
 ]),
 ('환급 기한·지연배상', [
  ts('REFUND_BASE_AT', '환급 기산 일시', 'Refund Base At',
     '반품은 회수 완료 일시 사본(배송 DC-21 A), 고객 직접 반품은 관리자가 넣은 창고 도착 일자(2·3차, 차수-13 A) 또는 미확인 입고 연결 일시(4차부터), 출고 전 취소는 승인 일시 (CL-23 A). 환불 요청을 만들 때 채운다.'),
  ts('REFUND_DUE_AT', '환급 기한 일시', 'Refund Due At', '기산일부터 정책값 `REFUND_DEADLINE_BUSINESS_DAYS`(3영업일, 18조 2항) 뒤, 영업일 달력으로 계산해 저장 (CL-11 A, CL-23 A). 일 배치 감시가 담당자에게 알린다.'),
  ts('REFUND_COMPLETED_AT', '환급 완료 일시', 'Refund Completed At', '이 클레임의 환불 요청이 모두 완료된 시각(결제 결과 반영, CL-22 A). 이 트랜잭션에서 지연배상금을 계산하고 계좌번호 암호문을 비운다.'),
  ('DELAY_DAY_CNT', '환급 지연 일수', 'Refund Delay Day Count', 'INT', 'Y', '', 'CK (0 이상)', '환급 완료 일자 − 환급 기한 일자, 0 이하면 0 (CL-23 A). 환급 완료 때 채운다.'),
  amt('DELAY_COMPENSATION_AMT', '지연배상금', 'Delay Compensation Amount',
      '지연 대상 금액 × 정책값 `DELAY_COMPENSATION_RATE`(연 15%, 시행령 21조의3) × 지연 일수 ÷ 365, 원 미만 버림 (CL-23 A). 예치금 적립으로 준다(결제 예치금 원장 사유, 결제 넘김). 0이면 지급 행 없음.'),
  ts('DELAY_COMPENSATION_PAID_AT', '지연배상금 지급 일시', 'Delay Compensation Paid At', '지연배상금이 1 이상이면 지급(예치금 원장 행) 트랜잭션 시각, 0이면 NULL (CK).', ck='CK (테이블 수준)'),
 ]),
 ('환불 계좌 (계좌 환불일 때만)', [
  ('REFUND_BANK_CD', '환불 계좌 은행 코드', 'Refund Account Bank Code', 'VARCHAR(10)', 'Y', '', '',
   '원결제가 가상계좌 등 PG로 되돌릴 수 없는 결제일 때 받은 계좌 (회원 43-4, CL-40 A). `SYS_CODE` 은행 그룹(회원 `BANK`) 재사용, 값 행은 펼치지 않는다(은행 표준 코드, 결제 `REFUND_BANK_CD`와 같음).'),
  ('REFUND_ACCOUNT_NO_ENC', '환불 계좌번호 암호문', 'Refund Account Number Encrypted', 'VARBINARY(93)', 'Y', '', '',
   '계좌번호 평문 최대 64자 + 29바이트 (선행 5). 환불 완료 트랜잭션에서 NULL로 바꾼다 (회원 43-4, CL-40 A).'),
  ('REFUND_ACCOUNT_NO_MASKED_VAL', '환불 계좌번호 마스킹 값', 'Refund Account Number Masked Value', 'VARCHAR(64)', 'Y', '', '',
   '분쟁 대응용. 완료 + 5년 뒤 일 배치가 NULL (회원 43-4, 전자상거래법 시행령 6조 청약철회 기록). 예: `123-**-***901`.'),
  ('REFUND_ACCOUNT_HOLDER_NM', '환불 계좌 예금주명', 'Refund Account Holder Name', 'VARCHAR(34)', 'Y', '', '',
   '평문 + 저장 암호화 (선행 5, 회원 C-72). 완료 + 5년 뒤 NULL.'),
 ]),
 ],
 idx=['테이블 간 조건 (앱 검사 + 매일 검증, CL-18 A, CL-39 A): 상품 행 합계 4개가 클레임 상품 합계와 같다. `PG_REFUND_AMT = ITEM_PAYMENT_REFUND_TOTAL_AMT − PG_DEDUCTION_AMT` 등 수단별 지시 = 합계 − 차감'],
 check=['`PG_DEDUCTION_AMT + DEPOSIT_DEDUCTION_AMT + POINT_DEDUCTION_AMT + ADDITIONAL_PAYMENT_REQUIRED_AMT = REBILLED_DELIVERY_FEE_AMT + RETURN_SHIPPING_FEE_DEDUCTION_AMT + FREEBIE_UNRETURNED_DEDUCTION_AMT + POINT_RECOVERY_SHORTAGE_DEDUCTION_AMT` (차감 배분 = 차감 합계, CL-19 A)',
        '`PG_REFUND_AMT + PG_DEDUCTION_AMT = ITEM_PAYMENT_REFUND_TOTAL_AMT`, `DEPOSIT_RESTORE_AMT + DEPOSIT_DEDUCTION_AMT = DEPOSIT_RESTORE_TOTAL_AMT`, `POINT_RESTORE_AMT + POINT_DEDUCTION_AMT = POINT_RESTORE_TOTAL_AMT` (CL-18 A, CL-19 A)',
        '`ADDITIONAL_PAYMENT_REQUIRED_AMT >= 1`이면 `PG_REFUND_AMT = 0 AND DEPOSIT_RESTORE_AMT = 0 AND POINT_RESTORE_AMT = 0` (세 수단을 다 쓴 뒤에만 부족분, CL-19 A)',
        '`TAXABLE_REFUND_AMT + TAX_FREE_REFUND_AMT = PG_REFUND_AMT + DEPOSIT_RESTORE_AMT + POINT_RESTORE_AMT`, `VAT_REFUND_AMT = TRUNCATE(TAXABLE_REFUND_AMT / 11, 0)` (CL-24 A)',
        '`REFUND_COMPLETED_AT IS NOT NULL`이면 `REFUND_ACCOUNT_NO_ENC IS NULL`이고 `DELAY_DAY_CNT IS NOT NULL` (CL-23 A, CL-40 A)',
        '`DELAY_COMPENSATION_AMT >= 1`이면 `DELAY_DAY_CNT >= 1`. `DELAY_COMPENSATION_PAID_AT IS NOT NULL`이면 `DELAY_COMPENSATION_AMT >= 1` (CL-23 A)',
        '`REFUND_DUE_AT IS NOT NULL`이면 `REFUND_BASE_AT IS NOT NULL AND REFUND_DUE_AT >= REFUND_BASE_AT`'])

# =========================================================== 3. 클레임 상품
table(t='CLM_CLAIM_ITEM', ko='클레임 상품', en='Claim Item',
 desc='클레임 하나의 대상 줄 = 1행. 주문 상품(반품·교환·취소·수선·보증 환급), 사은품 반환(배송 DC-46 A, CL-20 A), 보상품(CL-31 A) 중 하나를 가리킨다. '
      '신청·승인·거절 수량과 처리 결과(CL-8 A), 고객 사유와 확정 사유(CL-5 A), 사진 JSON(CL-6 B), 교환 SKU(CL-13 A), 검수 결과 수량(CL-27 A), 고객 직접 반품 입고 연결(CL-26 A), '
      '신청 판정 근거 사본(CL-32 A, CL-33 A), 1인 한도 복원(CL-35 A), 출처별 환원 금액(CL-18 A)을 둔다. 배송 출고·회수 요청 상품과 재고 반품 검수 원장이 이 PK를 값으로 가리킨다 (CL-29 A, CL-39 A). '
      '예: 니트 네이비 M 2벌 반품 신청 → 검수 정상 1·고객 귀책 거절 1 → 승인 1, 거절 1, 결과 일부 승인.',
 basis='CL-5 A, CL-6 B, CL-8 A, CL-12 A~CL-14 A, CL-18 A, CL-20 A, CL-21 A, CL-24 A, CL-26 A, CL-27 A, CL-29 A, CL-31 A~CL-33 A, CL-35 A, 주문 1-6 A, OC-12 B, 배송 DC-46 A',
 pk='대리 PK `CLAIM_ITEM_ID` `AUTO_INCREMENT`',
 delete='클레임과 함께 주문 10년 삭제 배치가 지운다 (CL-40 A). 사유 상세·사진은 완료 + 3년 뒤 일 배치가 NULL로 바꾸고 파기 일시를 채운다 (소비자 불만·분쟁 처리 기록, 전자상거래법 시행령 6조)',
 part='없음', keep='클레임과 같이 10년. 사유 상세·사진은 완료 + 3년 (CL-40 A)',
 cols=[
 ('식별·대상', [
  ('CLAIM_ITEM_ID', '클레임 상품 고유 식별 번호', 'Claim Item Unique Identifier', ID, 'N', '', 'PK',
   '배송 출고·회수 요청 상품 `CLAIM_ITEM_ID`, 재고 반품 검수·수선 사용 원장의 처리 ID가 값으로 가리킨다 (CL-29 A, CL-39 A).'),
  fk('CLAIM_ID', '클레임 식별 번호', 'Claim Identifier', 'CLM_CLAIM'),
  cd('CLAIM_ITEM_KIND_CD', '클레임 상품 대상 구분 코드', 'Claim Item Kind Code',
     desc='주문 상품, 사은품 반환, 보상품 (CL-20 A, CL-31 A). 구분마다 채우는 대상 컬럼이 정해진다 (CK, 선행 6 배타 참조).', n=20),
  fk('ORDER_ITEM_ID', '대상 주문 상품 식별 번호', 'Target Order Item Identifier', 'ORD_ORDER_ITEM', 'Y', 'CK (테이블 수준)',
     desc='대상 구분이 주문 상품이면 필수, 아니면 NULL (CK). 클레임 트랜잭션은 이 주문 상품의 상세 행(`ORD_ORDER_ITEM_DETAIL`)을 잠그고 취소·반품 수량을 증감한다 (주문 1-6 A, OC-231 A, CL-37 A). 주문이 클레임의 주문과 같은지는 앱 검사 + 매일 검증.'),
  ref('FREEBIE_ORDER_ID', '대상 사은품 주문 식별 번호', 'Target Free Gift Order Identifier',
      desc='대상 구분이 사은품 반환이면 필수, 아니면 NULL (CK). 값은 주문 부가 정보 `ORD_ORDER_SUPPLEMENT` PK(`ORDER_ID`, 주문당 사은품 1종, 주문 OC-139 A, 배송 `FREEBIE_ORDER_ID`와 같은 방식).'),
  fk('SKU_ID', '클레임 대상 SKU 식별 번호', 'Claim Target SKU Identifier', 'PRD_SKU', 'Y', 'CK (테이블 수준)',
     desc='주문 상품이면 주문 상품의 SKU 사본, 보상품이면 보낼 SKU (CL-31 A), 사은품 반환이면 NULL (CK). 회수 요청 상품·재고 원장과 대조한다.'),
 ]),
 ('수량·처리 결과', [
  qty('REQUESTED_QTY', '신청 수량', 'Requested Quantity', '1 이상 (CK). 주문 상품이면 주문 수량 − 취소 − 반품 − 진행 중 클레임 수량 이하(앱 검사, CL-8 A).', df='', ck='CK (1 이상)'),
  qty('APPROVED_QTY', '승인 수량', 'Approved Quantity', '주문 상품 상세의 취소·반품 수량에 이 값만 더한다 (주문 1-6 A, CL-8 A). 교환·수선·보증 환급은 수량을 바꾸지 않는다.'),
  qty('REJECTED_QTY', '거절 수량', 'Rejected Quantity', '고객 귀책 거절 + 미도착 (CL-27 A). 거절분은 고객에게 반송한다.'),
  cd('ITEM_RESULT_CD', '클레임 상품 처리 결과 코드', 'Claim Item Result Code',
     desc='대기, 승인, 일부 승인, 거절 (CL-8 A). 대기가 아니면 승인 + 거절 = 신청 (CK). 모든 상품 행이 대기가 아니면 헤더 상태를 판정한다.', n=20),
 ]),
 ('사유·증빙', [
  cd('CUSTOMER_REASON_CD', '고객 선택 사유 코드', 'Customer Selected Reason Code',
     desc='고객(또는 대리 접수 관리자)이 고른 사유 (CL-5 A). 값은 공통코드 그룹 `CLAIM_REASON`(`ATTR1` 기본 귀책, `ATTR2` 쓸 수 있는 유형). 사이즈 작음·큼 세분 (회원 24-11).'),
  cd('CONFIRMED_REASON_CD', '관리자 확정 사유 코드', 'Admin Confirmed Reason Code', 'Y',
     '검수·판정 뒤 관리자가 확정한 사유 (CL-5 A). 같은 그룹 `CLAIM_REASON` 재사용, 값 목록 CK를 함께 고친다(고객 선택 사유 컬럼). 귀책·배송비·무료 횟수·한도 복원은 이 값을 따른다. 승인 뒤 결과가 대기가 아니면 필수 (CK).', ck='CK (값 목록), CK (테이블 수준)'),
  ('REASON_DETAIL_DESC', '고객 사유 상세', 'Customer Reason Detail Description', 'VARCHAR(334)', 'Y', '', '',
   '고객이 쓴 설명 (CL-6 B). 완료 + 3년 뒤 NULL (CL-40 A). 예: 코트 왼쪽 소매 실밥이 풀렸어요.'),
  ('EVIDENCE_PHOTO_JSON', '사진 증빙 목록', 'Evidence Photo JSON', 'JSON', 'Y', '', '',
   '신청 사진과 검수 사진, 각 항목에 경로·크기·해시·올린 일시·올린 주체(고객/검수), 신청 사진 최대 정책값 `EVIDENCE_PHOTO_MAX_COUNT`(5)장 (앱 검사, CL-6 B, CL-27 A). 완료 + 3년 뒤 NULL과 파일 삭제 (CL-40 A).'),
  ts('REASON_DETAIL_PURGED_AT', '사유 상세·사진 파기 일시', 'Reason Detail Purged At',
     '일 배치가 사유 상세·사진을 NULL로 바꾼 시각 (CL-40 A). 반영 해석: 정산 상세가 없는 유형(교환·수선)도 사진이 있어 파기 기록을 상품 행에 둔다.'),
 ]),
 ('교환 (유형이 교환일 때만)', [
  fk('EXCHANGE_SKU_ID', '교환 SKU 식별 번호', 'Exchange SKU Identifier', 'PRD_SKU', 'Y', 'CK (테이블 수준)',
     desc='교환으로 보낼 SKU (CL-13 A). 같은 스타일의 다른 SKU만(앱 검사 + 매일 검증, CL-12 A). 승인 트랜잭션에서 교환 재발송 출고 요청과 재고 확보를 만든다. 유형이 교환이고 주문 상품 행이면 필수, 아니면 NULL (CK).'),
  amt('ORIGINAL_UNIT_PRICE_AMT', '원래 주문 단가', 'Original Unit Price Amount', '판정 근거 사본: 주문 상품의 최종 단가 (CL-14 A). 교환이 아니면 0.'),
  amt('EXCHANGE_SKU_PRICE_AMT', '교환 SKU 당시 가격', 'Exchange SKU Price at Request', '판정 근거 사본: 신청 당시 교환 SKU 최종 판매가(컬러 판매가 + 추가 금액). 원래 단가와 같을 때만 교환을 받는다 (CK, CL-14 A). 교환이 아니면 0.', ck='CK (0 이상), CK (테이블 수준)'),
 ]),
 ('검수 결과', [
  qty('INSPECTED_NORMAL_QTY', '검수 정상 수량', 'Inspected Normal Quantity', '새 상품 상태로 돌아온 수량. 재고 정상 + (반품 검수 원장, CL-27 A, CL-29 A).'),
  qty('INSPECTED_SELLER_DEFECT_QTY', '검수 판매자 귀책 불량 수량', 'Inspected Seller Fault Defect Quantity', '제조 불량 등 판매자 귀책 불량. 환불·교환은 승인하고 재고 불량 + (CL-27 A).'),
  qty('INSPECTED_CUSTOMER_REJECT_QTY', '검수 고객 귀책 거절 수량', 'Inspected Customer Fault Rejected Quantity', '사용 흔적·훼손. 거절하고 고객에게 반송 (CL-27 A).'),
  qty('INSPECTED_NOT_ARRIVED_QTY', '검수 미도착 수량', 'Inspected Not Arrived Quantity', '신청했지만 상자에 없던 수량. 거절 (CL-27 A).'),
  qty('CONFIRMED_COURIER_LOST_QTY', '확정 택배사 분실 수량', 'Confirmed Courier Lost Quantity', '회수 중 택배사가 잃어버린 것으로 확정한 수량. 택배사가 분실을 인정했거나, 다툼이 있을 때 다른 관리자가 승인했거나, 보류할 까닭이 없어 회사가 먼저 환불한 것만(CL-234 A). 승인 수량에 들고 환불하며 재고에는 넣지 않는다. 2차부터 씀 (CL-219 A, CL-220 A).'),
  fk('INSPECTED_BY_ADMIN_USER_ID', '검수 관리자 식별 번호', 'Inspected By Administrator Identifier', 'SYS_ADMIN_USER', 'Y', 'CK (테이블 수준)', desc='검수 일시와 함께 NULL / NOT NULL (CK). 다만 상자째 오지 않아 회사가 먼저 환불한 상품은 확인한 사람이 없으므로 비운다 (CL-234 A). ' + _ADM),
  ts('INSPECTED_AT', '검수 일시', 'Inspected At', '검수 결과 등록 트랜잭션 시각. 이 트랜잭션에서 재고 반품 검수 원장(키 `RETURN_INSPECTION:{클레임 상품 ID}:{현재고 ID}`)을 쓴다 (CL-29 A). 2·3차의 고객 직접 반품은 대신 고객 철회 반품 원장 `CONSUMER_WITHDRAWAL_RETURN`을 쓴다 (차수-13 A). 재검수는 값을 고치고 정정 원장·상태 이력·데이터 변경 로그.', ck='CK (테이블 수준)'),
  ('INSPECTION_MEMO_DESC', '검수 메모', 'Inspection Memo Description', 'VARCHAR(334)', 'Y', '', '', '예: 왼쪽 소매 안쪽 화장품 얼룩.'),
 ]),
 ('고객 직접 반품 입고 연결', [
  ('UNIDENTIFIED_INBOUND_NO', '미확인 입고 번호', 'Unidentified Inbound Number', 'VARCHAR(13)', 'Y', '', 'CK (형식), CK (테이블 수준)',
   '1차 생성 (4차 사용): 창고 입고 줄이 4차라 2·3차에는 비운다 (차수-13 A). 창고가 받은 미확인 입고의 번호 (재고 7-3 A, CL-26 A). 창고 입고 줄 `SCM_RECEIPT_LINE.UNIDENTIFIED_INBOUND_NO`(UK)의 값을 가리키는 값 참조다. 형식은 `UI` + 연월일 6자리 + `-` + 순번 4자리(CK `^UI[0-9]{6}-[0-9]{4}$`, 창고와 같은 길이·형식, CL-99 A, 창고 WC-147 A). '
   '미확인 입고는 창고 입고 줄의 클레임 칸을 비우고 이 번호로만 잇는다. 한 입고를 여러 상품 행에 나눌 수 있다(CL-26 A). 회수 운송장으로 온 반품은 창고 입고 줄이 클레임 상품을 FK로 가리킨다 (CL-100 A, 창고 WC-154 A). 클레임 회수 방식이 고객 직접 발송일 때만 채운다. 예: `UI261212-0002`.'),
  qty('LINKED_INBOUND_QTY', '연결 입고 수량', 'Linked Inbound Quantity', '1차 생성 (4차 사용). 미확인 입고 중 이 상품 행에 연결한 수량. 입고 번호가 있으면 1 이상, 없으면 0 (CK). 한 입고를 여러 상품 행에 나눠 연결한 합계 ≤ 입고 수량은 앱 검사 + 매일 검증 (CL-26 A).', ck='CK (0 이상), CK (테이블 수준)'),
  fk('INBOUND_LINKED_BY_ADMIN_USER_ID', '입고 연결 관리자 식별 번호', 'Inbound Linked By Administrator Identifier', 'SYS_ADMIN_USER', 'Y', 'CK (테이블 수준)', desc='1차 생성 (4차 사용). 입고 번호와 함께 NULL / NOT NULL (CK). ' + _ADM),
  ts('INBOUND_LINKED_AT', '입고 연결 일시', 'Inbound Linked At', '1차 생성 (4차 사용). 연결 트랜잭션 시각. 재고 고객 직접 반품 입고 원장과 같은 트랜잭션이고, 환급 기산 일시가 된다 (CL-23 A, CL-26 A).', ck='CK (테이블 수준)'),
 ]),
 ('신청 판정 근거 사본', [
  ts('WITHDRAWAL_BASE_AT', '신청 기한 기산 일시', 'Request Deadline Base At', '배송 완료 일시 사본 (CL-32 A). 출고 전이면 NULL. 나중에 배송 완료를 정정해도 고치지 않는다.'),
  ts('REQUEST_DEADLINE_AT', '신청 기한 일시', 'Request Deadline At', '적용 근거의 기한 (CL-32 A). 출고 전 취소면 NULL.'),
  cd('WITHDRAWAL_BASIS_CD', '신청 적용 근거 코드', 'Request Applied Basis Code', 'Y',
     '단순 변심 7일(17조 1항), 표시·광고와 다름 3개월·30일(17조 3항), 품질보증 1년, 출고 전 취소 (CL-32 A, CL-36 A). 주문 상품 행이면 필수 (CK).', ck='CK (값 목록), CK (테이블 수준)'),
  cd('DEADLINE_JUDGMENT_CD', '기한 판정 결과 코드', 'Deadline Judgment Code', 'Y',
     '기한 안, 기한 밖 관리자 예외 (CL-32 A). 주문 상품 행이면 필수 (CK).', n=20, ck='CK (값 목록), CK (테이블 수준)'),
  ('DEADLINE_EXCEPTION_REASON_DESC', '기한 예외 사유', 'Deadline Exception Reason Description', 'VARCHAR(334)', 'Y', '', 'CK (테이블 수준)',
   '판정이 기한 밖 관리자 예외면 필수, 아니면 NULL (CK, CL-32 A).'),
  cd('RESTRICTION_JUDGMENT_CD', '청약철회 제한 판정 코드', 'Withdrawal Restriction Judgment Code', 'Y',
     '해당 없음, 제한 적용 거절, 고지 미흡으로 철회 허용, 표시·광고 사유로 허용 (CL-33 A, 17조 2·3항). 주문 상품에 제한 사유 사본이 있으면 자동 승인하지 않는다. 제한 적용 거절이면 주문 고지 문구 사본이 있어야 한다(앱 검사).', ck='CK (값 목록), CK (테이블 수준)'),
 ]),
 ('1인 구매 한도', [
  qty('PURCHASE_LIMIT_RESTORE_QTY', '1인 구매 한도 복원 수량', 'Purchase Limit Restore Quantity',
      '확정 귀책이 판매자·택배사이고 유형이 반품인 승인 수량, 아니면 0 (CL-35 A, 주문 OC-12 B). 검수 완료 트랜잭션에서 채운다. 주문의 한도 계산이 (회원 또는 CI, SKU·스타일)로 이 합계를 읽는다(주문 넘김).'),
 ]),
 ('출처별 환원 금액 (주문 상품 상세와 같은 축)', [
  amt('ITEM_PAYMENT_REFUND_AMT', '결제 분담 환불액', 'Item Payment Refund Amount',
      '주문 상품 결제 분담액 × 승인 수량 ÷ 주문 수량(내림), 마지막 반품은 줄 금액 − 앞선 클레임 누계 (CL-18 A).'),
  amt('PRODUCT_COUPON_REVERSAL_AMT', '상품 쿠폰 할인 환원액', 'Product Coupon Discount Reversal Amount', '같은 식으로 나눈 상품 쿠폰 할인액. 환불하지 않고 기록만 (CL-21 A).'),
  amt('CART_COUPON_REVERSAL_AMT', '장바구니 쿠폰 할인 환원액', 'Cart Coupon Discount Reversal Amount', '장바구니 쿠폰 배분액 환원 (CL-21 A).'),
  amt('PROMOTION_REVERSAL_AMT', '프로모션 할인 환원액', 'Promotion Discount Reversal Amount', ''),
  amt('PAYMENT_METHOD_DISCOUNT_REVERSAL_AMT', '결제 수단 행사 할인 환원액', 'Payment Method Discount Reversal Amount', ''),
  amt('GRADE_DISCOUNT_REVERSAL_AMT', '등급 할인 환원액', 'Grade Discount Reversal Amount', ''),
  amt('EMPLOYEE_DISCOUNT_REVERSAL_AMT', '임직원 할인 환원액', 'Employee Discount Reversal Amount', '정산 상세 임직원 한도 되돌림의 근거 (CL-21 A).'),
  amt('PURCHASE_POINT_RESTORE_AMT', '구매 적립 적립금 복원액', 'Purchase-Earned Point Restore Amount', '주문 상품 구매 적립 적립금 사용 배분액 환원 (CL-18 A).'),
  amt('OTHER_POINT_RESTORE_AMT', '기타 적립 적립금 복원액', 'Other-Earned Point Restore Amount', ''),
  amt('DEPOSIT_RESTORE_AMT', '예치금 복원액', 'Deposit Restore Amount', ''),
  amt('EARNED_POINT_CANCEL_AMT', '적립 예정 취소액', 'Earned Point Cancel Amount', '주문 상품 적립 예정 금액 × 승인 수량 비율 (CL-21 A).'),
  cd('TAXATION_TYPE_CD', '과세 구분 코드 사본', 'Taxation Type Code Copy', 'Y',
     '주문 상품 `TAXATION_TYPE_CD` 사본 (CL-24 A). 상품 코드 그룹 `TAXATION_TYPE` 재사용, 값 목록 CK를 함께 고친다. 주문 상품 행이면 필수 (CK).', n=20, ck='CK (값 목록), CK (테이블 수준)'),
 ]),
 ],
 idx=['IX `IX_CLM_CLAIM_ITEM_CLAIM_ID` (`CLAIM_ID`, FK)',
      'IX `IX_CLM_CLAIM_ITEM_ORDER_ITEM_ID` (`ORDER_ITEM_ID`, FK, 진행 중 클레임 상품 확인: 자동 구매 확정 건너뜀 CL-36 A·신청 수량 검사)',
      'IX `IX_CLM_CLAIM_ITEM_SKU_ID` (`SKU_ID`, FK)', 'IX `IX_CLM_CLAIM_ITEM_EXCHANGE_SKU_ID` (`EXCHANGE_SKU_ID`, FK)',
      'IX `IX_CLM_CLAIM_ITEM_FREEBIE_ORDER_ID` (`FREEBIE_ORDER_ID`, 값 참조)',
      'UK `UK_CLM_CLAIM_ITEM_CLAIM_ITEM_ID_UNIDENTIFIED_INBOUND_NO` (`CLAIM_ITEM_ID`, `UNIDENTIFIED_INBOUND_NO`) (같은 입고 이중 연결 방지, CL-26 A, 재고 IC-119 A. 상품 행마다 입고 번호 컬럼이 하나라 행 단위로 막힌다)',
      'IX `IX_CLM_CLAIM_ITEM_UNIDENTIFIED_INBOUND_NO` (`UNIDENTIFIED_INBOUND_NO`) (한 입고의 연결 합계 검사, CL-26 A)',
      'IX `IX_CLM_CLAIM_ITEM_INSPECTED_BY_ADMIN_USER_ID` (`INSPECTED_BY_ADMIN_USER_ID`, FK)', 'IX `IX_CLM_CLAIM_ITEM_INBOUND_LINKED_BY_ADMIN_USER_ID` (`INBOUND_LINKED_BY_ADMIN_USER_ID`, FK)',
      'IX `IX_CLM_CLAIM_ITEM_REASON_DETAIL_PURGE` (`REASON_DETAIL_PURGED_AT`) (3년 파기 배치, CL-40 A)'],
 check=['`CLAIM_ITEM_KIND_CD = \'ORDER_ITEM\'`이면 `ORDER_ITEM_ID`, `SKU_ID` NOT NULL이고 `FREEBIE_ORDER_ID` NULL. `\'FREEBIE_RETURN\'`이면 `FREEBIE_ORDER_ID` NOT NULL, `ORDER_ITEM_ID`, `SKU_ID` NULL. `\'COMPENSATION_ITEM\'`이면 `SKU_ID` NOT NULL, `ORDER_ITEM_ID`, `FREEBIE_ORDER_ID` NULL (선행 6, CL-20 A, CL-31 A)',
        '`APPROVED_QTY + REJECTED_QTY <= REQUESTED_QTY`. `ITEM_RESULT_CD <> \'PENDING\'`이면 `APPROVED_QTY + REJECTED_QTY = REQUESTED_QTY`. `\'APPROVED\'`이면 `REJECTED_QTY = 0`, `\'REJECTED\'`이면 `APPROVED_QTY = 0`, `\'PARTIALLY_APPROVED\'`이면 둘 다 1 이상 (CL-8 A)',
        '`INSPECTED_AT IS NOT NULL`이면 `INSPECTED_NORMAL_QTY + INSPECTED_SELLER_DEFECT_QTY + INSPECTED_CUSTOMER_REJECT_QTY + INSPECTED_NOT_ARRIVED_QTY + CONFIRMED_COURIER_LOST_QTY = REQUESTED_QTY`, '
        '`APPROVED_QTY = INSPECTED_NORMAL_QTY + INSPECTED_SELLER_DEFECT_QTY + CONFIRMED_COURIER_LOST_QTY`, `REJECTED_QTY = INSPECTED_CUSTOMER_REJECT_QTY + INSPECTED_NOT_ARRIVED_QTY`. NULL이면 검수 수량 4개와 확정 분실 수량 모두 0 (CL-27 A, CL-219 A)',
        "`REGEXP_LIKE(UNIDENTIFIED_INBOUND_NO, '^UI[0-9]{6}-[0-9]{4}$')` (NULL이면 통과, CL-99 A)",
        '`INSPECTED_AT`과 `INSPECTED_BY_ADMIN_USER_ID`, `UNIDENTIFIED_INBOUND_NO`와 `INBOUND_LINKED_BY_ADMIN_USER_ID`·`INBOUND_LINKED_AT`은 각각 함께 NULL / NOT NULL. 다만 확정 분실 수량이 1 이상이고 나머지 검수 수량 4개가 모두 0이면 검수 관리자만 비어도 된다 (CL-234 A). 입고 번호가 있으면 `LINKED_INBOUND_QTY >= 1`, 없으면 0 (CL-26 A, CL-27 A)',
        '`ITEM_RESULT_CD <> \'PENDING\' AND CLAIM_ITEM_KIND_CD = \'ORDER_ITEM\'`이면 `CONFIRMED_REASON_CD IS NOT NULL` (CL-5 A)',
        '`EXCHANGE_SKU_ID IS NOT NULL`이면 `EXCHANGE_SKU_PRICE_AMT = ORIGINAL_UNIT_PRICE_AMT AND ORIGINAL_UNIT_PRICE_AMT >= 1`, NULL이면 두 금액 0 (CL-14 A). 교환 클레임의 주문 상품 행이면 교환 SKU 필수(앱 검사, 유형은 클레임 행)',
        '`CLAIM_ITEM_KIND_CD = \'ORDER_ITEM\'`이면 `WITHDRAWAL_BASIS_CD`, `DEADLINE_JUDGMENT_CD`, `RESTRICTION_JUDGMENT_CD`, `TAXATION_TYPE_CD` NOT NULL. `DEADLINE_JUDGMENT_CD = \'ADMIN_EXCEPTION\'`이면 `DEADLINE_EXCEPTION_REASON_DESC IS NOT NULL`, 아니면 NULL (CL-32 A, CL-33 A)',
        '`PURCHASE_LIMIT_RESTORE_QTY <= APPROVED_QTY` (CL-35 A)',
        '테이블 간 조건 (앱 검사 + 매일 검증, CL-39 A): 교환 SKU가 원래 SKU와 같은 스타일, 주문 상품이 클레임의 주문, 완료 클레임 승인 수량 합 = 주문 상품 상세 취소·반품 수량, 검수 수량 = 재고 반품 검수 원장 증감(2·3차의 고객 직접 반품은 고객 철회 반품 원장 증감, 차수-13 A), 한 미확인 입고 연결 합계 ≤ 창고 입고 줄 받은 수량(CL-100 A), 검수 수량 합계(정상 + 판매자 불량 + 고객 귀책 거절) ≤ 연결된 창고 입고 받은 수량(검수 저장 때 앱 검사, CL-101 A)'])

# =========================================================== 4. 클레임 상태 이력
table(t='CLM_CLAIM_STATUS_HIST', ko='클레임 상태 이력', en='Claim Status History',
 desc='클레임 상태 변경 1번 = 1행, 상품 행 처리 결과가 바뀐 경우도 1행 (CL-10 A, 선행 6-1 대량 도메인 전용 이력). 반영 직후 클레임 행 버전을 남겨 UK (클레임, 행 버전)로 묶는다. '
      '잘못 바꾼 상태는 정정 행으로 직전 행을 되돌린다(주문 상태 이력 방식). 예: 니트 반품 접수·승인·회수 중·검수 중·처리 중·완료 6행 + 1벌 거절 결과 1행.',
 basis='선행 6-1, CL-7 A, CL-10 A, 주문 상태 이력의 반영 직후 행 버전·정정 행 방식',
 pk='대리 PK `CLAIM_STATUS_HIST_ID` `AUTO_INCREMENT`',
 delete='지우지 않는다(정정 행으로 고침). 주문 10년 삭제 배치가 클레임보다 먼저 지운다 (CL-40 A)',
 part='없음 (정정 자기 FK, MY-7 A)', keep='클레임과 같이 10년',
 cols=[
 ('식별', [
  ('CLAIM_STATUS_HIST_ID', '클레임 상태 이력 고유 식별 번호', 'Claim Status History Unique Identifier', ID, 'N', '', 'PK', ''),
  fk('CLAIM_ID', '클레임 식별 번호', 'Claim Identifier', 'CLM_CLAIM'),
  fk('CLAIM_ITEM_ID', '클레임 상품 식별 번호', 'Claim Item Identifier', 'CLM_CLAIM_ITEM', 'Y',
     desc='상품 행 처리 결과가 바뀐 행만 채운다 (CL-10 A). 같은 클레임의 상품인지는 앱 검사 + 매일 검증.'),
 ]),
 ('상태 변경', [
  cd('BEFORE_STATUS_CD', '이전 클레임 상태 코드', 'Before Claim Status Code', 'Y', '첫 행(접수)은 NULL. 값 목록은 `CLAIM_STATUS_CD` 재사용, 값 목록 CK를 함께 고친다.', ck='CK (값 목록)'),
  cd('AFTER_STATUS_CD', '다음 클레임 상태 코드', 'After Claim Status Code', desc='상품 결과만 바뀐 행은 이전 상태와 같다. 값 목록은 `CLAIM_STATUS_CD` 재사용.'),
  cd('STATUS_CHANGE_REASON_CD', '클레임 상태 변경 사유 코드', 'Claim Status Change Reason Code',
     desc='접수, 자동 승인, 관리자 승인, 회수 집화, 창고 도착, 검수 완료, 환불 요청, 재발송 요청, 수선 시작, 처리 완료, 고객 철회, 자동 철회, 전환 철회, 관리자 거절, 상품 결과 변경, 정정, 분실 주장 심사 요청·승인·거절·이의 접수, 분실 의심 먼저 환불·환불 보류 (CL-10 A, CL-220 A, CL-234 A).'),
  ('STATUS_CHANGE_DETAIL_DESC', '클레임 상태 변경 상세', 'Claim Status Change Detail Description', 'VARCHAR(334)', 'Y', '', 'CK (테이블 수준)', '정정 행이면 필수 (CK).'),
  ts('OCCURRED_AT', '업무 발생 일시', 'Business Occurred At', '회수 집화·창고 도착은 배송 이벤트 시각, 그 밖은 처리 시각.', null='N'),
  ('CLAIM_ROW_VER', '반영 직후 클레임 행 버전', 'Claim Row Version After Change', 'INT', 'N', '', 'CK (1 이상)', '이 변경을 반영한 직후 `CLM_CLAIM.ROW_VER` (CL-10 A). UK (`CLAIM_ID`, `CLAIM_ROW_VER`).'),
 ]),
 ('상품 결과 (상품 결과 변경 행만)', [
  ('ITEM_APPROVED_QTY', '반영 직후 상품 승인 수량', 'Item Approved Quantity After Change', 'INT', 'Y', '', 'CK (테이블 수준)', '상품 ID가 있으면 필수(0 이상), 없으면 NULL (CK).'),
  ('ITEM_REJECTED_QTY', '반영 직후 상품 거절 수량', 'Item Rejected Quantity After Change', 'INT', 'Y', '', 'CK (테이블 수준)', '상품 ID와 함께 NULL / NOT NULL (CK).'),
 ]),
 ('정정', [
  ('CORRECTED_STATUS_HIST_ID', '정정 대상 이력 식별 번호', 'Corrected Status History Identifier', ID, 'Y', '', '복합 FK → 같은 테이블 UK (`CLAIM_STATUS_HIST_ID`, `CLAIM_ID`), CK (테이블 수준)',
   '정정 행이 되돌리는 직전 행 (CL-10 A, 주문 상태 이력 방식). 복합 자기 FK (`CORRECTED_STATUS_HIST_ID`, `CLAIM_ID`)라 다른 클레임 행을 가리킬 수 없다. 사유가 정정이면 필수, 아니면 NULL (CK).'),
 ]),
 ],
 idx=['UK `UK_CLM_CLAIM_STATUS_HIST_CLAIM_ID_CLAIM_ROW_VER` (`CLAIM_ID`, `CLAIM_ROW_VER`) (반영 직후 행 버전, CL-10 A)',
      'UK `UK_CLM_CLAIM_STATUS_HIST_ID_CLAIM_ID` (`CLAIM_STATUS_HIST_ID`, `CLAIM_ID`) (정정 복합 자기 FK 대상)',
      'FK `FK_CLM_CLAIM_STATUS_HIST_CORRECTED_STATUS_HIST_ID` (`CORRECTED_STATUS_HIST_ID`, `CLAIM_ID`) → `CLM_CLAIM_STATUS_HIST` (`CLAIM_STATUS_HIST_ID`, `CLAIM_ID`) (복합 자기 FK)',
      'IX `IX_CLM_CLAIM_STATUS_HIST_CORRECTED_STATUS_HIST_ID` (`CORRECTED_STATUS_HIST_ID`, `CLAIM_ID`) (FK)',
      'IX `IX_CLM_CLAIM_STATUS_HIST_CLAIM_ITEM_ID` (`CLAIM_ITEM_ID`, FK)'],
 check=['`STATUS_CHANGE_REASON_CD = \'CORRECTION\'`이면 `CORRECTED_STATUS_HIST_ID IS NOT NULL AND STATUS_CHANGE_DETAIL_DESC IS NOT NULL`, 아니면 `CORRECTED_STATUS_HIST_ID IS NULL` (CL-10 A)',
        '`CLAIM_ITEM_ID IS NOT NULL`이면 `ITEM_APPROVED_QTY IS NOT NULL AND ITEM_APPROVED_QTY >= 0 AND ITEM_REJECTED_QTY IS NOT NULL AND ITEM_REJECTED_QTY >= 0`, NULL이면 둘 다 NULL (CL-10 A)',
        '`STATUS_CHANGE_REASON_CD = \'ITEM_RESULT_CHANGED\'`이면 `CLAIM_ITEM_ID IS NOT NULL` (CL-10 A)'])

TABLE_GROUPS = [
 ('클레임', ['CLM_CLAIM', 'CLM_CLAIM_SETTLEMENT']),
 ('클레임 상품', ['CLM_CLAIM_ITEM']),
 ('클레임 이력', ['CLM_CLAIM_STATUS_HIST']),
]

def vals(*v): return [(a, b, c, d, i) for i, (a, b, c, d) in enumerate(v, 1)]

# 다른 도메인 그룹 재사용 값 (원래 번호): 행위자 유형(회원 ACTOR_TYPE), 과세 구분(상품 TAXATION_TYPE). 값은 원래 단일 출처에서 읽는다.
def _load(rel, name):
    p = os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', rel)
    spec = importlib.util.spec_from_file_location(name, p)
    m = importlib.util.module_from_spec(spec); spec.loader.exec_module(m); return m
_ORD = _load('ord/data.py', 'ord_data_for_clm')
_ACTOR = [('MEMBER', '회원', 'Member', ''), ('ADMIN', '관리자', 'Administrator', ''), ('SYSTEM', '시스템', 'System', ''),
          ('BATCH', '배치', 'Batch', ''), ('EXTERNAL', '외부 연동', 'External', ''), ('GUEST', '비회원', 'Guest', '')]

_STATUS = vals(
   ('REQUESTED', '접수', 'Requested', '신청 행. 교환·수선 유상·반품 부족분은 추가 결제를 받을 때까지 머문다 (CL-16 A)'),
   ('APPROVED', '승인', 'Approved', '자동·관리자 승인. 회수 요청·교환 재고 확보를 만든 상태 (CL-25 A)'),
   ('COLLECTING', '회수 중', 'Collecting', '회수 운송장 집화 뒤. 고객 철회는 이 전까지만 (CL-9 A). 취소·고객 보상은 거치지 않음'),
   ('INSPECTING', '검수 중', 'Inspecting', '창고 도착(회수 완료) 뒤 검수 대기 (CL-27 A)'),
   ('PROCESSING', '처리 중', 'Processing', '환불 요청·교환 재발송·수선 진행 (CL-7 A, CL-22 A)'),
   ('COMPLETED', '완료', 'Completed', '상품 행이 모두 결과를 갖고 승인 합계 1 이상, 환불·재발송·수선이 끝남 (CL-8 A)'),
   ('WITHDRAWN', '철회', 'Withdrawn', '고객 철회·자동 철회·전환 철회 (CL-9 A, CL-17 A)'),
   ('REJECTED', '거절', 'Rejected', '관리자 거절 또는 상품 행 승인 합계 0 (CL-8 A, CL-9 A)'))

CODES = {
 'CLAIM_TYPE_CD': vals(
   ('CANCEL', '취소', 'Cancel', '결제 뒤 출고 전 취소 (주문 1-1 A). 회수·검수 없음'),
   ('RETURN', '반품', 'Return', '청약철회·표시 광고와 다름 반품. 승인 수량을 주문 반품 수량에 더함'),
   ('EXCHANGE', '교환', 'Exchange', '같은 스타일 다른 SKU, 같은 가격만 (CL-12 A, CL-14 A). 수량 그대로 (주문 1-6 A)'),
   ('REPAIR', '수선', 'Repair', '무상·유상 수선 (배송 DC-39 B, CL-30 A)'),
   ('WARRANTY_REFUND', '보증 환급', 'Warranty Refund', '품질보증 기간 하자로 수선·교환이 안 될 때 환급. 반품 수량에 세지 않음 (주문 OC-63 C, OC-64 A)'),
   ('COMPENSATION', '고객 보상', 'Customer Compensation', '배송 사고·지연·도착 보장 위반 보상 (배송 DC-42 A, CL-31 A)')),
 'APPLICANT_TYPE_CD': vals(
   ('MEMBER', '회원', 'Member', '회원 본인 신청'),
   ('GUEST_ORDERER', '비회원 주문자', 'Guest Orderer', '비회원 주문 조회 뒤 신청'),
   ('GIFT_RECIPIENT', '선물 받는 사람', 'Gift Recipient', '사이즈 교환만 (주문 OC-6 A, CK)'),
   ('ADMIN_PROXY', '관리자 대리', 'Administrator Proxy', '전화·상담 접수. 대리 접수 관리자 필수 (CK)')),
 'CLAIM_STATUS_CD': _STATUS,
 'WITHDRAWAL_REASON_CD': vals(
   ('CUSTOMER_REQUEST', '고객 요청', 'Customer Request', '회수 운송장 집화 전(취소는 처리 중 전)까지만 (CL-9 A)'),
   ('PICKUP_DEADLINE_EXPIRED', '회수 기한 경과', 'Pickup Deadline Expired', '승인 뒤 정책값 일수 안에 집화가 없어 일 배치가 자동 철회 (CL-9 A)'),
   ('PAYMENT_DEADLINE_EXPIRED', '추가 결제 기한 경과', 'Additional Payment Deadline Expired', '교환 배송비·수선비·부족분 추가 결제를 기한 안에 하지 않아 자동 철회 (CL-16 A, 반영 해석: 정책값 `CLAIM_PAYMENT_WAIT_LIMIT_DAYS`)'),
   ('EXCHANGE_UNAVAILABLE', '교환 불가', 'Exchange Unavailable', '교환 SKU를 보낼 수 없어 고객 동의로 반품 전환 (CL-17 A)'),
   ('REPAIR_UNAVAILABLE', '수선 불가', 'Repair Unavailable', '수선할 수 없어 보증 환급으로 전환 (CL-30 A)')),
 'WITHDRAWAL_ACTOR_TYPE_CD': vals(*_ACTOR),
 'REJECTION_REASON_CD': vals(
   ('WITHDRAWAL_RESTRICTED', '청약철회 제한', 'Withdrawal Restricted', '사전 고지한 제한 사유 (17조 2항, CL-33 A). 주문 고지 문구 사본 필수(앱 검사)'),
   ('REQUEST_DEADLINE_PASSED', '신청 기한 경과', 'Request Deadline Passed', '적용 근거의 기한이 지남 (CL-32 A)'),
   ('CUSTOMER_DAMAGE', '고객 사용·훼손', 'Customer Use or Damage', '검수에서 고객 귀책 거절 (CL-27 A)'),
   ('NOT_ARRIVED', '미도착', 'Not Arrived', '신청 상품이 회수 상자에 없음 (CL-27 A)'),
   ('OTHER', '기타', 'Other', '상세 사유 필수')),
 'FAULT_PARTY_CD': vals(
   ('CUSTOMER', '고객', 'Customer', '단순 변심·사이즈. 반품 배송비 고객 부담, 무료 횟수 차감 (CL-28 A)'),
   ('SELLER', '판매자', 'Seller', '불량·오출고(배송 DC-38 A)·표시 광고와 다름. 고객 부담 0, 한도 복원'),
   ('CARRIER', '택배사', 'Carrier', '배송 중 훼손·분실. 고객 부담 0, 택배사 청구는 배송 사고')),
 'PICKUP_METHOD_CD': vals(
   ('COURIER_PICKUP', '택배 회수', 'Courier Pickup', '승인 때 배송 회수 요청을 만듦 (CL-25 A)'),
   ('CUSTOMER_SEND', '고객 직접 발송', 'Customer Send', '회수 요청 없음. 2·3차는 관리자 도착 확인과 검수로 처리 (차수-13 A), 4차부터 미확인 입고를 연결 (CL-26 A)')),
 'SHIPPING_FEE_WAIVER_REASON_CD': vals(
   ('SELLER_FAULT', '판매자 귀책', 'Seller Fault', '확정 귀책 판매자 (CL-28 A)'),
   ('CARRIER_FAULT', '택배사 귀책', 'Carrier Fault', '확정 귀책 택배사'),
   ('GRADE_FREE_COUNT', '등급 월 무료 횟수', 'Grade Monthly Free Count', '월 무료 교환·반품 사용 (CL-34 A)'),
   ('GRADE_FREE_SHIPPING', '등급 무료배송', 'Grade Free Shipping', '주문 당시 등급 무료배송 회원의 재청구 기본 배송비 면제 (주문 OC-267 A)'),
   ('SAME_PICKUP_CHARGED', '같은 회수에서 이미 부과', 'Already Charged in Same Pickup', '한 박스로 보낸 다른 클레임에서 배송비를 받음. 2차부터 (배송 DC-261 A, CL-217 A)')),
 'REPAIR_CHARGE_TYPE_CD': vals(
   ('FREE', '무상', 'Free of Charge', '품질보증 기간 안 하자 (소비자분쟁해결기준 별표 3)'),
   ('PAID', '유상', 'Paid', '고객 부주의 등. 수선비 추가 결제 뒤 수선 (CL-30 A)')),
 'REPAIR_PLACE_CD': vals(
   ('INTERNAL', '내부 수선실', 'Internal Repair Room', ''),
   ('EXTERNAL_VENDOR', '외부 수선 업체', 'External Repair Vendor', '외부 업체 FK 필수 (CK)')),
 'COMPENSATION_CAUSE_CD': vals(
   ('DELIVERY_ACCIDENT', '배송 사고', 'Delivery Accident', '출고·회수 운송장 사고 (배송 DC-15 A)'),
   ('SHIPMENT_DELAY', '출고 지연', 'Shipment Delay', '법정·약정 출고 기한 지연'),
   ('ARRIVAL_GUARANTEE_BREACH', '도착 보장 위반', 'Arrival Guarantee Breach', '약정 도착 일자 위반 (주문 OC-106 A, OC-325 A)'),
   ('OTHER', '기타', 'Other', '')),
 'COMPENSATION_MEANS_CD': vals(
   ('POINT', '적립금', 'Point', '결제 적립금 원장 사유 (결제 넘김)'),
   ('DEPOSIT', '예치금', 'Deposit', '결제 예치금 원장 사유 (결제 넘김)'),
   ('COUPON', '쿠폰', 'Coupon', '프로모션 넘김'),
   ('COMPENSATION_ITEM', '보상품', 'Compensation Item', '클레임 상품 행(보상품) → 비주문 출고 (배송 DC-42 A)'),
   ('PARTIAL_REFUND', '원결제 부분 환불', 'Partial Refund', '환불 요청 (정산 상세)')),
 'CLAIM_ITEM_KIND_CD': vals(
   ('ORDER_ITEM', '주문 상품', 'Order Item', '주문 상품 FK 필수'),
   ('FREEBIE_RETURN', '사은품 반환', 'Free Gift Return', '사은품 주문 값 필수 (배송 DC-46 A, CL-20 A)'),
   ('COMPENSATION_ITEM', '보상품', 'Compensation Item', '보낼 SKU 필수 (CL-31 A)')),
 'ITEM_RESULT_CD': vals(
   ('PENDING', '대기', 'Pending', '아직 판정 전'),
   ('APPROVED', '승인', 'Approved', '신청 수량 모두 승인'),
   ('PARTIALLY_APPROVED', '일부 승인', 'Partially Approved', '승인·거절 모두 1 이상 (CL-8 A)'),
   ('REJECTED', '거절', 'Rejected', '승인 0')),
 'CUSTOMER_REASON_CD': vals(
   ('SIMPLE_CHANGE_OF_MIND', '단순 변심', 'Simple Change of Mind', '기본 귀책 고객. 쓸 수 있는 유형 취소·반품·교환'),
   ('SIZE_TOO_SMALL', '사이즈 작음', 'Size Too Small', '기본 귀책 고객 (회원 24-11). 반품·교환'),
   ('SIZE_TOO_LARGE', '사이즈 큼', 'Size Too Large', '기본 귀책 고객 (회원 24-11). 반품·교환'),
   ('COLOR_DESIGN_DIFFERENT', '색상·디자인 다름', 'Color or Design Different', '기본 귀책 고객 (화면과 실물 차이 주장은 검수 뒤 표시·광고와 다름으로 확정 가능). 반품·교환'),
   ('DEFECTIVE', '불량', 'Defective', '기본 귀책 판매자. 반품·교환·수선·보증 환급'),
   ('WRONG_DELIVERY', '오배송', 'Wrong Delivery', '기본 귀책 판매자 (오출고, 배송 DC-38 A). 반품·교환'),
   ('DELIVERY_DELAY', '배송 지연', 'Delivery Delay', '기본 귀책 판매자. 취소·반품·고객 보상'),
   ('DAMAGED_IN_TRANSIT', '배송 중 훼손', 'Damaged in Transit', '기본 귀책 택배사. 반품·교환·고객 보상'),
   ('MISREPRESENTATION', '표시·광고와 다름', 'Misrepresentation', '기본 귀책 판매자 (17조 3항, 구매 확정 뒤 3개월, CL-36 A). 반품·교환'),
   ('OTHER', '기타', 'Other', '기본 귀책 고객. 모든 유형')),
 'WITHDRAWAL_BASIS_CD': vals(
   ('SIMPLE_CHANGE_7D', '단순 변심 7일', 'Simple Change 7 Days', '공급받은 날부터 7일 (전자상거래법 17조 1항)'),
   ('MISREPRESENTATION_3M', '표시·광고와 다름 3개월·30일', 'Misrepresentation 3 Months or 30 Days', '공급받은 날부터 3개월, 안 날부터 30일 (17조 3항, CL-36 A)'),
   ('WARRANTY_1Y', '품질보증 1년', 'Warranty 1 Year', '의류 품질보증 기간 (소비자분쟁해결기준, 주문 OC-64 A)'),
   ('BEFORE_SHIPMENT', '출고 전 취소', 'Before Shipment', '출고 전 결제 취소. 기한 없음')),
 'DEADLINE_JUDGMENT_CD': vals(
   ('WITHIN_DEADLINE', '기한 안', 'Within Deadline', ''),
   ('ADMIN_EXCEPTION', '기한 밖 관리자 예외', 'Administrator Exception', '예외 사유 필수 (CK, CL-32 A)')),
 'RESTRICTION_JUDGMENT_CD': vals(
   ('NOT_APPLICABLE', '해당 없음', 'Not Applicable', '주문 상품에 제한 사유 사본 없음'),
   ('RESTRICTED_REJECTED', '제한 적용 거절', 'Restricted and Rejected', '사전 고지된 제한 (17조 2항). 주문 고지 문구 사본 필수(앱 검사)'),
   ('NOTICE_INSUFFICIENT_ALLOWED', '고지 미흡으로 허용', 'Allowed for Insufficient Notice', '제한 사유가 있어도 고지가 없거나 부족 (17조 2항 단서)'),
   ('MISREPRESENTATION_ALLOWED', '표시·광고 사유로 허용', 'Allowed for Misrepresentation', '제한과 관계없이 받음 (17조 3항)')),
 'TAXATION_TYPE_CD': list(_ORD.CODES['TAXATION_TYPE_CD']),
 'BEFORE_STATUS_CD': _STATUS,
 'AFTER_STATUS_CD': _STATUS,
 'STATUS_CHANGE_REASON_CD': vals(
   ('REQUESTED', '접수', 'Requested', '첫 행'), ('AUTO_APPROVED', '자동 승인', 'Auto Approved', 'CL-25 A'), ('ADMIN_APPROVED', '관리자 승인', 'Admin Approved', ''),
   ('PICKUP_COLLECTED', '회수 집화', 'Pickup Collected', '배송 회수 운송장 집화'), ('WAREHOUSE_ARRIVED', '창고 도착', 'Warehouse Arrived', '회수 완료, 고객 직접 반품 도착 확인 (2·3차, 차수-13 A) 또는 미확인 입고 연결 (4차부터)'),
   ('INSPECTION_COMPLETED', '검수 완료', 'Inspection Completed', 'CL-27 A'), ('REFUND_REQUESTED', '환불 요청', 'Refund Requested', 'CL-22 A'),
   ('RESHIPMENT_REQUESTED', '재발송 요청', 'Reshipment Requested', '교환·수선 재발송 출고 요청'), ('REPAIR_STARTED', '수선 시작', 'Repair Started', 'CL-30 A'),
   ('PROCESS_COMPLETED', '처리 완료', 'Process Completed', '환불 완료·재발송 출고·보상 지급'), ('CUSTOMER_WITHDRAWN', '고객 철회', 'Customer Withdrawn', 'CL-9 A'),
   ('AUTO_WITHDRAWN', '자동 철회', 'Auto Withdrawn', '회수·추가 결제 기한 경과'), ('CONVERSION_WITHDRAWN', '전환 철회', 'Conversion Withdrawn', '교환 불가·수선 불가 (CL-17 A, CL-30 A)'),
   ('ADMIN_REJECTED', '관리자 거절', 'Admin Rejected', ''), ('ITEM_RESULT_CHANGED', '상품 결과 변경', 'Item Result Changed', '상품 ID 필수 (CK)'),
   ('CORRECTION', '정정', 'Correction', '직전 행을 되돌림. 정정 대상·상세 필수 (CK)'),
   ('LOST_CLAIM_REVIEW_REQUESTED', '분실 주장 심사 요청', 'Lost Claim Review Requested', '택배사가 분실을 부인한 상품을 고객이 보냈다고 할 때 증거와 함께 심사를 요청. 2차부터 (CL-220 A)'),
   ('LOST_CLAIM_APPROVED', '분실 주장 승인', 'Lost Claim Approved', '승인한 관리자는 요청한 사람이 아니다. 2차부터 (CL-220 A)'),
   ('LOST_CLAIM_REJECTED', '분실 주장 거절', 'Lost Claim Rejected', '까닭과 이의를 내는 방법을 고객에게 알림. 2차부터 (CL-220 A)'),
   ('LOST_CLAIM_OBJECTED', '분실 주장 이의 접수', 'Lost Claim Objected', '다시 심사할 때는 처음에 결정한 사람이 아닌 사람이 결정. 2차부터 (CL-220 A)'),
   ('LOST_AUTO_REFUNDED', '분실 의심 먼저 환불', 'Lost Item Auto Refunded', '가져간 기록이 있고 보류할 까닭이 없어 택배사의 답과 상관없이 회사가 기한 안에 환불. 2차부터 (CL-234 A)'),
   ('LOST_REFUND_HELD', '분실 의심 환불 보류', 'Lost Item Refund Held', '보류할 까닭이 있어 심사로 보냄. 까닭은 상세에 적음. 2차부터 (CL-234 A)')),
}
CONFIRMED_REASON_REUSE = 'CUSTOMER_REASON_CD'
CODES['CONFIRMED_REASON_CD'] = CODES['CUSTOMER_REASON_CD']
CODE_PHASE = {}

# 클레임 정책값 (공통코드 정책 그룹 `CLAIM_POLICY`, CM-15 A·CM-17 A 형식: ATTR1 값, ATTR2 단위). 값을 정하지 않은 것은 빈 값 (CM-26 A).
# (코드, 한글, 영문, 값, 단위, 근거, 설명)
POLICY = [
 ('SIMPLE_CHANGE_WITHDRAWAL_DAYS', '단순 변심 청약철회 기간', 'Simple Change Withdrawal Days', '7', 'DAY', '전자상거래법 17조 1항, CL-32 A', '공급받은 날부터. 법정 최소 기간'),
 ('MISREPRESENTATION_SUPPLY_MONTHS', '표시·광고와 다름 공급일 기준 기간', 'Misrepresentation Supply Months', '3', 'MONTH', '17조 3항, CL-36 A', '공급받은 날부터'),
 ('MISREPRESENTATION_AWARE_DAYS', '표시·광고와 다름 안 날 기준 기간', 'Misrepresentation Aware Days', '30', 'DAY', '17조 3항, CL-36 A', '그 사실을 안 날부터'),
 ('WARRANTY_PERIOD', '의류 품질보증 기간', 'Apparel Warranty Period', '12', 'MONTH', '소비자분쟁해결기준, 주문 OC-64 A', '보증 환급·무상 수선 판정'),
 ('CLAIM_APPROVAL_DUE_BUSINESS_DAYS', '관리자 승인 처리 기한 (영업일)', 'Claim Approval Due Business Days', '2', 'DAY', 'CL-11 A, CM-58 A', '영업일 수. 내부 운영 기준이며 넘기면 알리기만 하고 신청을 거절하지 않는다'),
 ('CLAIM_PICKUP_LIMIT_DAYS', '회수 기한', 'Claim Pickup Limit Days', '14', 'DAY', 'CL-9 A, CL-25 A, CL-216 A', '승인 뒤 이 일수(달력 날짜) 안에 집화되지 않으면 끝냄. 고객 책임이 확인된 것만 자동 철회하고 나머지는 관리자 확인 (CL-216 A)'),
 ('CLAIM_PAYMENT_WAIT_LIMIT_DAYS', '추가 결제 대기 기한', 'Claim Payment Wait Limit Days', '3', 'DAY', 'CL-16 A (반영 해석), CM-58 A', '교환 배송비·수선비·부족분 추가 결제를 기다리는 일수. 지나면 자동 철회. `ADDITIONAL_PAYMENT_TIMEOUT`(72시간)과 같은 때 끝난다'),
 ('REFUND_DEADLINE_BUSINESS_DAYS', '환급 기한 (영업일)', 'Refund Deadline Business Days', '3', 'DAY', '전자상거래법 18조 2항, CL-23 A', '반환받은 날부터 영업일 수'),
 ('DELAY_COMPENSATION_RATE', '지연배상금 연 이율', 'Delay Compensation Annual Rate', '15', 'PERCENT', '전자상거래법 시행령 21조의3, CL-23 A', '연 15%. 지연 대상 금액 × 이율 × 일수 ÷ 365'),
 ('EVIDENCE_PHOTO_MAX_COUNT', '신청 사진 최대 장수', 'Evidence Photo Max Count', '5', 'PIECE', 'CL-6 B', '클레임 상품 1행당'),
 ('REASON_DETAIL_RETENTION_PERIOD', '사유 상세·사진 보관 기간', 'Reason Detail Retention Period', '3', 'YEAR', '전자상거래법 시행령 6조(소비자 불만·분쟁 처리 기록), CL-40 A', '클레임 완료 일시부터'),
 ('REFUND_ACCOUNT_RETENTION_PERIOD', '환불 계좌 마스킹 값 보관 기간', 'Refund Account Retention Period', '5', 'YEAR', '전자상거래법 시행령 6조(청약철회 기록), 회원 43-4, CL-40 A', '클레임 완료 일시부터. 암호문은 환불 완료 즉시 NULL'),
]

CONFIRMED_GROUPS = set()
CONFIRMED_TABLES = set()

CONFIRM = [
 ('테이블 이름', '4개 모두 후보 (`CLM_CLAIM`, `CLM_CLAIM_SETTLEMENT`, `CLM_CLAIM_ITEM`, `CLM_CLAIM_STATUS_HIST`, CL-41 A).', '테이블 4개'),
 ('정책값', '[닫힘] 관리자 승인 기한 2영업일, 추가 결제 대기 기한 3일은 CM-58 A, 회수 기한 14일은 CL-216 A로 정했다.', '`CLAIM_POLICY`'),
 ('다른 도메인 반영 [닫힘]', '2026-12-20 닫음: 넘긴 일이 모두 반영됐다: 결제 PYC-198~PYC-202, 주문 OC-340~OC-342, 배송 DC-192~DC-195, 재고 IC-507~IC-511, 프로모션 PM-49, 알림 NT-38~NT-40, 배치 BT-37~BT-41, 회원 C-269~C-270, 시스템 SY-50~SY-51.', '정책명세 넘김 사항'),
 ('1차 DDL', '2026-12-20 클레임 CL-107 A·차수-20으로 4개 테이블을 1차로 당겨 1차 DDL에 넣는다. 그전에는 모두 2차였다 (CL-42 A).', '구현'),
]

PHASE = {t['t']: '1차' for t in T}  # 1차 고객 반품 신청 (2026-12-20 차수-20, 클레임 CL-107 A). 그전은 2차 (차수-1 B)
# 창고 입고(4차)가 열려야 채우는 칸 (차수-8 A, 차수-13 A)
PHASE_COL = {('CLM_CLAIM_ITEM', c): '1차 생성 (4차 사용)' for c in ('UNIDENTIFIED_INBOUND_NO', 'LINKED_INBOUND_QTY', 'INBOUND_LINKED_BY_ADMIN_USER_ID', 'INBOUND_LINKED_AT')}

# 1차 고객 반품 신청 (2026-12-20 클레임 CL-107~CL-116): 1차에 쓰지 않는 칸은 "1차 생성 (2차 사용)", 정산 상세는 테이블째 행을 쓰지 않음 (CL-116 A)
_P1_UNUSED = {
 'CLM_CLAIM': ('CONVERTED_FROM_CLAIM_ID', 'REJECTION_REASON_CD', 'REJECTION_DETAIL_DESC', 'REJECTED_BY_ADMIN_USER_ID', 'RESPONSIBLE_ADMIN_USER_ID', 'ASSIGNED_AT',
               'APPROVAL_DUE_AT', 'PICKUP_DUE_AT', 'FAULT_CONFIRMED_BY_ADMIN_USER_ID', 'PREPAID_EXCHANGE_YN', 'PREPAID_EXCHANGE_ADMIN_USER_ID',
               'CUSTOMER_SHIPPING_FEE_AMT', 'REMOTE_AREA_SHIPPING_FEE_AMT', 'FREE_COUNT_USED_YN', 'FREE_COUNT_MONTHLY_LIMIT_CNT', 'FREE_COUNT_USE_SN',
               'REPAIR_CHARGE_TYPE_CD', 'REPAIR_FEE_AMT', 'REPAIR_PLACE_CD', 'REPAIR_VENDOR_ID', 'REPAIR_STARTED_AT', 'REPAIR_COMPLETED_AT', 'REPAIR_DESC',
               'COMPENSATION_CAUSE_CD', 'COMPENSATION_WAYBILL_ACCIDENT_ID', 'COMPENSATION_PICKUP_WAYBILL_ACCIDENT_ID', 'COMPENSATION_MEANS_CD', 'COMPENSATION_AMT'),
 'CLM_CLAIM_ITEM': ('FREEBIE_ORDER_ID', 'EVIDENCE_PHOTO_JSON', 'EXCHANGE_SKU_ID', 'ORIGINAL_UNIT_PRICE_AMT', 'EXCHANGE_SKU_PRICE_AMT',
                    'INSPECTED_NORMAL_QTY', 'INSPECTED_SELLER_DEFECT_QTY', 'INSPECTED_CUSTOMER_REJECT_QTY', 'INSPECTED_NOT_ARRIVED_QTY', 'CONFIRMED_COURIER_LOST_QTY', 'INSPECTED_BY_ADMIN_USER_ID',
                    'INSPECTED_AT', 'INSPECTION_MEMO_DESC', 'DEADLINE_EXCEPTION_REASON_DESC', 'PURCHASE_LIMIT_RESTORE_QTY',
                    'ITEM_PAYMENT_REFUND_AMT', 'PRODUCT_COUPON_REVERSAL_AMT', 'CART_COUPON_REVERSAL_AMT', 'PROMOTION_REVERSAL_AMT', 'PAYMENT_METHOD_DISCOUNT_REVERSAL_AMT',
                    'GRADE_DISCOUNT_REVERSAL_AMT', 'EMPLOYEE_DISCOUNT_REVERSAL_AMT', 'PURCHASE_POINT_RESTORE_AMT', 'OTHER_POINT_RESTORE_AMT', 'DEPOSIT_RESTORE_AMT',
                    'EARNED_POINT_CANCEL_AMT'),
 'CLM_CLAIM_STATUS_HIST': ('CORRECTED_STATUS_HIST_ID',),
}
_P1_UNUSED['CLM_CLAIM_SETTLEMENT'] = tuple(c[0] for t in T if t['t'] == 'CLM_CLAIM_SETTLEMENT' for g, cs in t['cols'] for c in cs if c[0] != 'CLAIM_ID')
for _t, _cs in _P1_UNUSED.items():
    _have = {c[0] for t in T if t['t'] == _t for g, cs in t['cols'] for c in cs}
    for _c in _cs:
        assert _c in _have, (_t, _c)
        PHASE_COL.setdefault((_t, _c), '1차 생성 (2차 사용)')
# 1차에 쓰는 코드 값 (CL-108~CL-114 A). 나머지 값은 2차
_P1_VALS = {
 'CLAIM_TYPE_CD': {'RETURN'}, 'APPLICANT_TYPE_CD': {'MEMBER', 'ADMIN_PROXY'}, 'CLAIM_STATUS_CD': {'REQUESTED', 'APPROVED', 'COMPLETED', 'WITHDRAWN'},
 'WITHDRAWAL_REASON_CD': {'CUSTOMER_REQUEST'}, 'WITHDRAWAL_ACTOR_TYPE_CD': {'MEMBER', 'ADMIN'}, 'FAULT_PARTY_CD': {'CUSTOMER', 'SELLER'},
 'PICKUP_METHOD_CD': {'CUSTOMER_SEND'}, 'CLAIM_ITEM_KIND_CD': {'ORDER_ITEM'}, 'ITEM_RESULT_CD': {'PENDING', 'APPROVED', 'PARTIALLY_APPROVED'},
 'CUSTOMER_REASON_CD': {'SIMPLE_CHANGE_OF_MIND', 'SIZE_TOO_SMALL', 'SIZE_TOO_LARGE', 'COLOR_DESIGN_DIFFERENT', 'DEFECTIVE', 'WRONG_DELIVERY', 'MISREPRESENTATION', 'OTHER'}, 'WITHDRAWAL_BASIS_CD': {'SIMPLE_CHANGE_7D', 'MISREPRESENTATION_3M'},
 'DEADLINE_JUDGMENT_CD': {'WITHIN_DEADLINE'}, 'RESTRICTION_JUDGMENT_CD': {'NOT_APPLICABLE'},
 'STATUS_CHANGE_REASON_CD': {'REQUESTED', 'AUTO_APPROVED', 'PROCESS_COMPLETED', 'CUSTOMER_WITHDRAWN'},
}
for _c, _keep in _P1_VALS.items():
    _all = {v[0] for v in CODES[_c]}; assert _keep <= _all, (_c, _keep - _all)
    for _v in _all - _keep: CODE_PHASE[(_c, _v)] = '2차'
