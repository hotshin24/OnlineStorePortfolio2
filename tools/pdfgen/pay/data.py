# 결제 도메인 테이블·컬럼 정의 (제안, 확정 전)
# 근거: 결제 도메인 결정 1-1~12-5 (docs/pdf/결정/결제결정/), 컬럼 검토 PYC-1~PYC-15. 테이블 이름은 모두 후보다.
# 컬럼: (물리명, 한글 논리명, 영문 논리명, 타입, NULL(N=NOT NULL, Y=허용), 기본값, 제약, 설명)
# 테이블의 cols는 [(컬럼 그룹 이름, [컬럼...]), ...] 순서 그대로가 규칙 8 순서다 (8-C A: 그룹도 중요도 순).
ID = 'BIGINT'
YN = 'CHAR(1)'
TS = 'DATETIME(6)'
AMT = 'DECIMAL(15,0)'
PG = 'VARCHAR(30)'

def yn(p, ko, en, d, desc):
    return (p, ko, en, YN, 'N', f"'{d}'", 'CK (Y/N)', desc)

def fk(p, ko, en, target, null='N', extra='', desc=''):
    return (p, ko, en, ID, null, '', f'FK → `{target}`' + (', ' + extra if extra else ''), desc)

def ref(p, ko, en, null='Y', desc=''):
    # FK를 걸지 않는 식별자 (지우는 시점이 서로 달라 값으로만 두는 기록, PYC-154 A)
    return (p, ko, en, ID, null, '', 'IX (FK 없음)', desc)

def amt(p, ko, en, desc='', null='N', d='0', ck='CK (>= 0)'):
    return (p, ko, en, AMT, null, d, ck, desc)

def cd(p, ko, en, null='N', desc='', n=20, ck='CK (값 목록)'):
    return (p, ko, en, f'VARCHAR({n})', null, '', ck, desc)

def pgcd(p='PG_CD', ko='PG 업체 코드', en='Payment Gateway Vendor Code', null='N', desc=''):
    return (p, ko, en, PG, null, '', '', (desc + ' ' if desc else '') + '외부 업체 마스터 `SYS_EXTERNAL_VENDOR.VENDOR_CD` 코드 참조, FK 없음. 앱 검사 + 매일 검증이 없는 코드를 찾는다 (시스템 SY-20 A, PYC-206 A).')

T = []
def table(**kw):
    kw.setdefault('idx', []); kw.setdefault('check', []); kw.setdefault('pii', False); kw.setdefault('ldel', False)
    T.append(kw)

KEEP5 = '개인정보: 행별 파기 예정일 = max(이 행의 법정 기한, 주문의 파기 예정일) (8-6 A). 행: 주문과 함께 지운다 (주문 일시 + 10년, 주문 10년 삭제 배치, PYC-151 A)'

# =========================================================== 1. 결제
table(t='PAY_PAYMENT', ko='결제 (PG 결제 시도 단위)', en='Payment',
 desc='PG 결제 시도 1건당 1행. PG를 부르기 전에 "준비" 상태로 만들고, 실패·만료도 남긴다. 수단별 상세는 컬럼 그룹으로 한 테이블에 둔다. 적립금·예치금 사용분은 담지 않는다 (주문 할인 배분).',
 basis='1-4 A, 1-5 A, 1-7 C, 2-1 A~2-8 B, 3-1 B~3-8 A, 4-1 A~4-5 A, 5-1 B, 5-4 A, 5-10 A, 6-1 C, 6-2 A, 6-7 A~6-9 A, 8-1 A~8-6 A, 9-1 A~9-5 A, 10-1 A~10-4 B, 11-1 A',
 pk='대리 PK `AUTO_INCREMENT`', cache='-',
 delete='삭제하지 않음 (거래). 주문 10년 삭제 배치와 결제 만료 주문 삭제가 자식부터 함께 지운다 (PYC-151 A). 지우기 전 결제번호를 `SYS_RETIRED_KEY`로 옮긴다 (2-8 B)',
 part='없음 (PYC-151 A, 11-1 A 변경). MySQL에는 참조 파티션이 없고 파티션 테이블은 FK를 걸 수도 받을 수도 없어, 결제 거래 테이블 10개는 파티션 없이 FK를 지킨다 (MY-7 A, 주문 OC-254 A와 같음)', keep=KEEP5, pii=True,
 cols=[
 ('식별', [
  ('PAYMENT_ID','결제 ID','Payment Unique Identifier',ID,'N','','PK',''),
  fk('ORDER_ID','주문 ID','Paid Order Identifier','ORD_ORDER','N','UK1','11-1 A의 참조 파티션 키였고, PYC-151 A로 파티션을 없앤 뒤에는 FK만 남는다.'),
  ('PAYMENT_SN','결제 시도 차수','Payment Attempt Number per Order','INT','N','','UK1, CK (1~999)','한 주문에서 결제 행을 만들 때마다 1, 2, 3…으로 붙는 번호. 재시도와 추가 결제(교환 배송비 등)도 한 번의 시도로 센다. 결제번호 끝 3자리가 이 값이다. 주문당 시도 상한(9-2 A) 검사에 쓴다 (2-8 B). 주문 행을 `FOR UPDATE`로 잠근 뒤 그 주문의 최대 차수 + 1로 채번한다 (잠금 순서 3-6 A·주문 OC-71 A, PYC-21 A).'),
  ('PAYMENT_NO','결제번호','Payment Number (Business Key Sent to PG)','VARCHAR(18)','N','','UK, CK (형식)','주문번호(하이픈 포함 15자) + 결제 시도 차수 3자리 = 18자 (예: `20261124-K3F8QZ001`). PG 주문번호로 보낸다. 재사용 금지 (2-8 B). '
   'CK: `REGEXP_LIKE(PAYMENT_NO, \'^[0-9]{8}-[2-9A-HJKMNP-Z]{6}[0-9]{3}$\')` (주문번호 CK와 같은 형식, PYC-22 A). [확인 필요: 계약 PG 주문번호 허용 문자·길이 (토스는 영문·숫자·`-`·`_`, 6~64자)]'),
  cd('PAYMENT_PURPOSE_CD','결제 용도 코드','Payment Purpose Code',desc='최초 주문 결제 / 추가 결제 (2-2 C, 5-10 A).'),
  ('PAYMENT_REQUEST_KEY_VAL','결제 요청 중복 방지 키','Payment Request Idempotency Key','VARCHAR(64)','N','','UK','클라이언트가 결제 요청마다 만드는 키. 같은 키로 다시 오면 기존 행을 돌려주고, 같은 키인데 주문 ID나 결제 용도가 다르면 오류를 낸다 (3-4 A, PYC-23 A). 길이는 주문 요청 키와 같다.'),
  ref('MEMBER_ID','회원 ID','Paying Member Identifier (Copied from Order)',desc='비회원은 NULL. 회원·카드·IP별 실패 횟수 집계에 쓴다 (9-2 A). FK 없음.'),
 ]),
 ('상태·결과', [
  cd('PAYMENT_STATUS_CD','결제 상태 코드','Payment Status Code',desc='상태 전이는 앞으로만 가는 조건부 UPDATE로 바꾼다 (3-1 B, 3-5 C). 예외 전이 2개: 만료 → 승인, 실패 → 승인. PG 조회로 승인이 확인된 뒤늦은 승인에만 허용하고, 이상 승인 여부를 Y로 바꾸며 바로 자동 취소한다. 이전 실패·만료 사유와 일시는 지우지 않는다 (3-8 A, PYC-24 A).'),
  ('PAYMENT_REFUND_STATUS_CD','결제 환불 상태 코드','Payment Cancellation Status Code (Derived)','VARCHAR(20)','N','','생성 컬럼 (VIRTUAL), CK (값 목록)','`GENERATED ALWAYS AS (CASE WHEN PG_CANCELED_AMT + OUTSIDE_PG_REFUNDED_AMT = 0 THEN \'NONE\' WHEN REFUND_PENDING_AMT = 0 AND PG_CANCELED_AMT + OUTSIDE_PG_REFUNDED_AMT = APPROVED_AMT THEN \'FULL\' ELSE \'PARTIAL\' END) VIRTUAL` (3-1 B). 생성 컬럼의 식은 다른 생성 컬럼(`REFUNDABLE_AMT`)을 가리키지 않고 원래 컬럼으로 쓴다 (MY-10 A). 완료된 취소 기준이다. 취소 처리 중 여부는 상태 값에 넣지 않고 `REFUND_PENDING_AMT` > 0으로 본다 (PYC-25 B).'),
  ('PAYMENT_DISPLAY_STATUS_CD','결제 표시 상태 코드','Payment Display Status Code (Derived, for Business Screens)','VARCHAR(20)','N','','생성 컬럼 (VIRTUAL), CK (값 목록)',
   '고객센터·관리자 결제 목록이 한 컬럼으로 보는 업무 상태. 결제 상태, 취소 처리 중 금액, 취소 누계를 합쳐 위에서부터 먼저 맞는 값을 쓴다 (PYC-32 A). '
   '`GENERATED ALWAYS AS (CASE WHEN PAYMENT_STATUS_CD IN (\'READY\', \'AUTHENTICATED\', \'WAITING_DEPOSIT\') THEN \'UNPAID\' WHEN PAYMENT_STATUS_CD = \'UNKNOWN\' THEN \'CHECKING\' '
   'WHEN PAYMENT_STATUS_CD = \'FAILED\' THEN \'FAILED\' WHEN PAYMENT_STATUS_CD = \'EXPIRED\' THEN \'EXPIRED\' WHEN REFUND_PENDING_AMT > 0 THEN \'REFUND_PENDING\' '
   'WHEN PG_CANCELED_AMT + OUTSIDE_PG_REFUNDED_AMT = APPROVED_AMT THEN \'REFUNDED\' WHEN PG_CANCELED_AMT + OUTSIDE_PG_REFUNDED_AMT > 0 THEN \'PARTIALLY_REFUNDED\' ELSE \'PAID\' END) VIRTUAL`. '
   '생성 컬럼의 식은 다른 생성 컬럼(`PAYMENT_REFUND_STATUS_CD`)을 가리키지 않고 원래 금액 컬럼으로 다시 계산한다 (MY-10 A). 취소 처리 중을 부분 취소보다 앞에 두어 지금 처리할 일이 먼저 보이게 한다. 이미 일부 취소된 사실은 취소 상태와 금액에 남는다. 이상 승인 행(3-8 A)은 취소 처리 중을 거쳐 전체 취소로 보인다.'),
  cd('PAYMENT_FAILURE_REASON_CD','결제 실패·만료 사유 코드','Payment Failure or Expiry Reason Code','Y','실패·만료 사유. 상태가 실패·만료이거나 이상 승인이면 NOT NULL, 아니면 NULL (3-1 B, 9-1 A, 9-2 A, 9-4 A, 10-4 B, PYC-26 A, PYC-30 A). '
   '여러 사유가 함께 맞으면 주문 행을 잠근 뒤 원인 철회 → 새 시도로 대체 → 결제 행 자신의 기한(입금 기한, 승인 제한 시간, 추가 결제 기한) → 주문 만료 순으로 먼저 맞는 값을 쓴다 (PYC-39 A). '
   '`SYS_CODE`의 `ATTR1`은 쓰는 상태(`FAILED` / `EXPIRED` / `ALL`, PYC-40 A), `ATTR2`는 그룹(`CUSTOMER_ACTION` 고객 행동, `PG_DECLINE` 결제사 거절, `MERCHANT_RULE` 우리 규칙 차단, `DEADLINE` 기한 경과, `REPLACEMENT` 대체·철회, `ERROR_OTHER` 오류·기타)이고 정렬은 그룹 순이다 (PYC-42 A). '
   '값을 더하면 상태별 사유 CHECK, 우리 판정 사유 CHECK, `ATTR1`·`ATTR2`를 함께 고친다 (PYC-43 A).',40),
  ('PG_PAYMENT_STATUS_RAW_VAL','PG 원래 결제 상태','PG Raw Payment Status','VARCHAR(30)','Y','','','PG가 준 결제 상태 그대로 (토스: `READY`, `IN_PROGRESS`, `WAITING_FOR_DEPOSIT`, `DONE`, `CANCELED`, `PARTIAL_CANCELED`, `ABORTED`, `EXPIRED`). '
   '승인 응답, 웹훅 뒤 조회, 결과 불명 조회 때마다 덮어쓴다. 원문은 DB에 두지 않으므로(7-1 C) PG 상태의 유일한 기록이다. 우리 상태와 어긋나면 예외 수동 처리(사유 `STATUS_MISMATCH`)로 올린다 (PYC-16 A).'),
  ('PG_RESULT_CODE_RAW_VAL','PG 원래 실패·오류 코드','PG Failure or Error Code (Raw)','VARCHAR(50)','Y','','','실패·오류일 때만 PG가 준 코드 그대로 (토스 `failure.code`). 우리 공통코드가 아니다. 성공 상태는 `PG_PAYMENT_STATUS_RAW_VAL`에 둔다 (PYC-16 A).'),
  ('PG_RESULT_MESSAGE_CN','PG 실패·오류 메시지','PG Failure or Error Message','VARCHAR(334)','Y','','',''),
  cd('RESULT_CONFIRM_ROUTE_CD','결과 확정 경로 코드','Result Confirmation Route Code','Y','동기 응답 / 결제창 복귀 / 웹훅 뒤 조회 / 대사 뒤 조회 / PG 조회 / 우리 판정 / 수동 (3-2 C, 3-5 C, PYC-28 A, PYC-29 A, PYC-44 A). '
   '승인·실패·만료이면 NOT NULL, 그 밖의 상태이면 NULL (PYC-46 A). 이상 승인으로 다시 확정되면 새 경로로 덮어쓰고, 이전 경로는 `BEFORE_ABNORMAL_APPROVAL_RESULT_CONFIRM_ROUTE_CD`로 옮긴다 (PYC-47 B). 이 컬럼과 같은 코드 그룹을 쓰므로 값을 더하면 두 컬럼의 값 목록 CK를 함께 고친다 (PYC-50 A).', n=30),
  ('RESULT_CONFIRM_REASON_CN','수동 확정 사유','Manual Confirmation Reason','VARCHAR(167)','Y','','','확정 경로가 수동일 때 필수 (3-2 C).'),
  yn('ABNORMAL_APPROVAL_YN','이상 승인 여부','Abnormal Approval Flag','N','PG는 승인했지만 우리가 받아들이지 않아 곧바로 취소·환불하는 승인 행. 세 경우다: 만료·실패 뒤에 승인이 확인됨(3-8 A), 자동 승인 수단이 요청과 다른 금액으로 승인함(사유 `AMOUNT_MISMATCH`, 3-3 A, PYC-52 A), '
   '가상계좌에 설정과 다른 금액이 입금됨(사유 `AMOUNT_MISMATCH`, 승인 금액 = 실제 입금액, 4-3 A, PYC-71 A). Y이면 주문당 승인 1건 UK와 승인 금액 CHECK에서 빠진다 (과세 분할 CHECK는 요청 금액 기준이라 그대로 건다, PYC-68 A).'),
  cd('BEFORE_ABNORMAL_APPROVAL_RESULT_CONFIRM_ROUTE_CD','이상 승인 전 결과 확정 경로 코드','Result Confirmation Route Code before Abnormal Approval','Y','이상 승인으로 바뀔 때 그전의 `RESULT_CONFIRM_ROUTE_CD`를 옮겨 둔다. 실패·만료를 거친 뒤 이상 승인이면 NOT NULL(실패·만료 일시로 판단, 만료 뒤 금액이 다른 늦은 승인 포함), 실패·만료 없이 바로 이상 승인이 된 행(자동 승인 금액 불일치, 가상계좌 금액 불일치 입금)과 이상 승인이 아닌 행은 NULL (PYC-52 A, PYC-81 A). '
   'PG 호출 로그는 1년 뒤 지워지므로(11-2 A) 5년 남는 결제 행에 처음 실패·만료를 확정한 경로를 남긴다 (3-2 C 예 4, PYC-47 B).', n=30),
  yn('MANUAL_CHECK_REQUIRED_YN','예외 수동 처리 필요 여부','Payment Exception Manual Handling Required Flag','N','예외 = 자동 흐름으로 끝내지 못했거나 고객 문의로 사람이 봐야 하는 결제(돈, 상태, 외부 등록) (PYC-58 A). 켜는 경로는 사유 코드의 값 목록 (3-7 A, 4-2 A, 4-3 A, 5-7 A). 처리가 끝나도 Y로 남기고, 미처리 여부는 완료 일시가 NULL인지로 본다 (PYC-19 A).'),
  cd('MANUAL_CHECK_REASON_CD','예외 수동 처리 사유 코드','Payment Exception Manual Handling Reason Code','Y','처리 필요가 Y일 때만, 그때 NOT NULL (PYC-18 A). 두 번째로 처리 대상이 되면 덮어쓰고, 이전 처리는 관리자 작업 로그(3-2 C)에 남는다. '
   '정렬은 급한 순서의 그룹 순이고 `SYS_CODE`의 `ATTR2`에 그룹(`MONEY_RISK` 돈 문제, `STATUS_UNCERTAIN` 상태 미확정·불일치, `EXTERNAL_SYNC` 외부 처리 반영, `INQUIRY_OTHER` 문의·기타)을 적는다 (PYC-56 A). 기타가 늘면 새 값으로 올린다 (PYC-43 A와 같은 기준).',30),
  ('MANUAL_CHECK_RESOLVED_AT','예외 수동 처리 완료 일시','Payment Exception Manual Handling Resolved At',TS,'Y','','','PYC-19 A.'),
  fk('MANUAL_CHECK_RESOLVED_BY_ADMIN_USER_ID','예외 수동 처리 관리자 ID','Payment Exception Manual Handling Resolver Administrator Identifier','SYS_ADMIN_USER','Y','','완료 일시와 함께 채운다. 처리 내용은 수동 확정 사유나 관리자 작업 로그에 남긴다 (PYC-19 A).'),
 ]),
 ('결제 수단', [
  cd('PAYMENT_METHOD_CD','결제 수단 코드','Payment Method Code','Y','1-4 A. 주문서에서 고른 수단이면 행을 만들 때 채운다. PG 통합 결제창(결제 위젯 등) 안에서 고르면 결과 응답으로 채우므로 그 전에는 NULL이고, 고객이 창에서 이탈한 실패·만료 행은 끝내 NULL일 수 있다. 승인이면 NOT NULL (PYC-79 B).'),
  cd('PAYMENT_WINDOW_TYPE_CD','결제창 호출 방식 코드','Payment Window Invocation Type Code','N','결제 행을 만들 때 정한다. PG 통합 결제창 / 카드사 바로 호출 / 간편결제 바로 호출 / 빌링(창 없음). 호출 방식별 이탈률·실패 유형 분석에 쓴다 (PYC-66 A).'),
  cd('EASY_PAY_PROVIDER_CD','간편결제사 코드','Easy Pay Provider Code','Y','수단이 간편결제일 때만. 고객이 주문서에서 고른 간편결제사가 있으면 결제 행을 만들 때 채우고, 없으면 승인 응답으로 채운다 (PYC-60 A). 간편결제 바로 호출(`DIRECT_EASY_PAY`)이면 행을 만들 때부터 필수 (PYC-83 A). '
   '삼성페이·애플페이처럼 카드를 토큰으로 바꾼 결제를 PG가 카드로 돌려주면 수단은 `CARD`로 두고, 간편결제사 코드는 PG가 알려 줄 때만 채운다 (2-5 A, PYC-64 A). PG 코드 대응이 없으면 NULL이고 원래 값만 남는다 (PYC-63 A).'),
  ('PG_EASY_PAY_PROVIDER_RAW_VAL','PG 원래 간편결제사 값','PG Raw Easy Pay Provider Value','VARCHAR(10)','Y','','','PG가 준 간편결제사 값 그대로 (토스 `easyPay.provider`). 대응이 없으면 예외 수동 처리(사유 `PG_CODE_UNMAPPED`)로 올리고, 대응을 더한 뒤 코드를 채운다. 카드사 원래 값과 같은 방식 (PYC-63 A).'),
  cd('EASY_PAY_INNER_METHOD_CD','간편결제 내부 결제 수단 코드','Payment Method Chosen in Easy Pay App Code','Y','간편결제사 서비스(앱·웹) 안에서 고객이 실제로 돈을 낸 수단 (예: 카카오페이에 등록한 카드, 카카오페이머니). 간편결제사가 알려 준다 (PYC-67 A). 승인 응답으로 채우므로 승인 전에는 NULL (2-5 A, PYC-60 A).'),
  amt('EASY_PAY_INNER_CARD_AMT','간편결제 카드 금액','Amount Paid by Card in Easy Pay App',null='Y',d='',desc='간편결제이고 승인이면 NOT NULL. 카드로 낸 금액 + 현금성으로 낸 금액 = 승인 금액 (2-5 A, PYC-61 A). PG가 나눠 주지 않으면 앱에서 고른 수단으로 계산해 채운다 (카드면 승인 금액 전부).'),
  amt('EASY_PAY_INNER_CASH_AMT','간편결제 현금성 금액','Amount Paid by Cash-Like Means in Easy Pay App',null='Y',d='',desc='PG가 준 간편결제 현금성 금액(계좌·충전금·충전식 포인트, 토스 `easyPay.amount`). 토스는 적립 포인트·쿠폰을 `easyPay.discountAmount`로 나눠 주므로 이 금액에는 적립 포인트가 섞이지 않는다(토스 기준, 계약 PG가 바뀌면 다시 확인, PYC-176 A). 적립 포인트의 현금영수증 대상 여부는 [확인 필요: 세무] (PYC-65 B). '
   '현금영수증 대상 금액의 근거이고, 몰이 발급하는 계약일 때만 쓴다 (6-2 A).'),
  ref('SAVED_PAYMENT_METHOD_ID','사용한 저장 결제수단 ID','Used Saved Payment Method Identifier (Record Only)',desc='원클릭일 때 `MBR_SAVED_PAYMENT_METHOD`의 ID. 결제수단이 물리 삭제되어도 남는 기록용 값이라 FK를 걸지 않는다 (8-2 B). 빌링키는 복사하지 않는다.'),
 ]),
 ('금액', [
  amt('REQUEST_AMT','결제 요청 금액','Payment Request Amount',ck='CK (> 0)',d='',desc='행을 만들 때 정한 금액. 주문 결제 금액 또는 추가 결제 금액.'),
  amt('AUTHENTICATED_AMT','인증 금액','Authenticated Amount',null='Y',d='',desc='인증 결과로 받은 금액. 승인 전에 요청 금액과 비교한다 (3-3 A). 요청 금액과 다르면 사유가 `AMOUNT_MISMATCH`여야 한다 (CHECK, PYC-70 A).'),
  amt('APPROVED_AMT','승인 금액','Approved Amount',desc='고객이 실제로 낸 돈 = 요청 금액 − 즉시 할인 3종. PG가 할인 전 총액을 주면 PG 응답의 즉시 할인 합을 빼서 넣는다 (PYC-69 A, PG 총액의 뜻은 [확인 필요: 계약 PG]). '
   '취소 가능 잔액, 환불, 현금영수증의 기준. 가상계좌는 입금 확인 금액이고, 설정과 다른 금액이 들어오면 실제 입금액을 넣고 이상 승인으로 둔다 (4-3 A, PYC-71 A). 승인 상태가 아니면 0 (PYC-70 A).'),
  amt('CARD_ISSUER_INSTANT_DISCOUNT_AMT','카드사 부담 즉시 할인 금액','Card Issuer-Funded Instant Discount Amount',desc='PG 승인 응답의 카드사 즉시 할인. 토스 `discount.amount`는 할인액이 아니라 즉시 할인을 적용한 결제 금액이므로, 할인액 = 우리가 PG에 요청한 금액(주문 PG 결제 금액) − `discount.amount`로 구하고 결제 수단이 카드일 때만 이 컬럼에 넣는다 (PYC-174 A). 토스 `card.amount`("카드사에 결제 요청한 금액, 즉시 할인 금액 포함")와의 관계는 [확인 필요: 계약 PG 테스트]. 부담 주체별 금액이라 부담 주체 코드는 두지 않는다 (10-1 A, PYC-11 A, PYC-15 A).'),
  amt('EASY_PAY_PROVIDER_INSTANT_DISCOUNT_AMT','간편결제사 부담 즉시 할인 금액','Easy Pay Provider-Funded Instant Discount Amount',desc='PG 승인 응답의 간편결제사 즉시 할인 (토스 `easyPay.discountAmount`). 카드사 할인과 함께 올 수 있다 (PYC-11 A).'),
  amt('PG_INSTANT_DISCOUNT_AMT','PG 부담 즉시 할인 금액','PG-Funded Instant Discount Amount',desc='PG가 비용을 대는 즉시 할인 (예: 계좌이체 즉시 할인) [확인 필요: 계약 PG]. 10-1 A의 부담 주체 PG를 담는다 (PYC-15 A). 토스 퀵계좌이체 즉시 할인도 `discount`로 오므로, 결제 수단이 계좌이체이면 요청 금액 − `discount.amount`를 이 컬럼에 넣는다 (PYC-174 A).'),
  amt('PG_CANCELED_AMT','PG 취소 누계','Cumulative PG Canceled Amount',desc='완료된 PG 취소 행 금액의 합 (2-7 A, 5-1 B). 취소 행과 같은 트랜잭션에서 바꾼다.'),
  amt('REFUND_PENDING_AMT','환불 처리 중 금액','Cancellation Pending Amount',desc='요청했으나 끝나지 않은 취소 금액 (5-1 B). 결과 불명과 재시도 예정인 명확한 실패도 그대로 잡아 두고, 완료되거나 재시도를 끝낼 때(한도를 넘어 실패로 두고 예외 수동 처리로 넘길 때) 같은 트랜잭션에서 뺀다. 재시도는 금액을 다시 확보하지 않는다 (PYC-161 B). 예외 수동 처리로 넘긴 행을 운영자가 같은 취소번호로 다시 보낼 때는 결제 행을 잠그고 취소 가능 잔액을 확인한 뒤 다시 더한다. 모자라면 보내지 않는다 (PYC-166 A). 같은 행을 두 번 더하지 않도록 취소 행을 조건부 UPDATE(실패·처리 필요 Y·예외 완료 일시 NULL → 요청)로 선점한 요청만 더한다 (PYC-169 A).'),
  amt('OUTSIDE_PG_REFUNDED_AMT','PG 외 환불 누계','Cumulative Refunded Amount outside PG',desc='계좌 송금, 예치금 적립, 차지백 인용으로 돌려준 금액 (5-4 A, 9-3 A).'),
  ('REFUNDABLE_AMT','환불 가능 잔액','Cancelable Remaining Amount (Derived)',AMT,'N','','생성 컬럼 (VIRTUAL), CK (>= 0)','`GENERATED ALWAYS AS (APPROVED_AMT - PG_CANCELED_AMT - REFUND_PENDING_AMT - OUTSIDE_PG_REFUNDED_AMT) VIRTUAL` (2-7 A, 5-1 B). CK로 과다 환불을 막는다.'),
  ('PG_BALANCE_AMT','PG 결제 잔액','PG-Reported Remaining Balance Amount',AMT,'Y','','CK (>= 0)','PG가 준 취소 가능 잔액 (토스 `balanceAmount`). 승인 응답, 취소 응답, 조회 때마다 덮어쓴다. 승인 전에는 NULL (PYC-72 A). '
   '우리 쪽 비교 값은 승인 금액 − PG 취소 누계 (PG 밖 환불은 PG 잔액에 들어가지 않는다). PG 잔액이 할인 전 총액 기준이면 남은 즉시 할인을 더해 비교한다 [확인 필요: 계약 PG]. 다르면 예외 수동 처리(사유 `STATUS_MISMATCH`)로 올리고, PG 취소를 보낼 수 있는 금액은 두 값 중 작은 쪽으로 한다.'),
  ('PG_PARTIAL_CANCELABLE_YN','PG 부분 취소 가능 여부','Partial Cancellation Available Flag',YN,'Y','','CK (Y/N)','PG 승인 응답 값 (PYC-8 A). N이면 부분 환불은 PG에 보내지 않고 바로 PG 밖 환불(계좌 송금·예치금, 5-4 A)로 보낸다. 응답에 이 값이 없는 PG는 NULL이고, 취소를 보내 본 결과로 판단한다. 승인 전에는 NULL (PYC-85 A).'),
  amt('CASH_RECEIPT_TARGET_AMT','현금영수증 대상 금액','Cash Receipt Target Amount',desc='PG 결제 중 현금성 부분만. 승인할 때 정한다 (6-2 A). 카드·원클릭·휴대폰 결제는 0, 간편결제는 앱에서 현금성으로 낸 금액 이하 (PYC-84 A).'),
  amt('TAXABLE_SUPPLY_AMT','과세 공급가액','Taxable Supply Amount',desc='PG로 보낸 값 그대로. 세 금액의 합 = 요청 금액 (6-8 A, PYC-68 A). 즉시 할인의 부담 주체별 세금 처리는 [확인 필요: 세무].'),
  amt('VAT_AMT','부가가치세 금액','Value-Added Tax Amount'),
  amt('TAX_EXEMPT_AMT','면세 금액','Tax-Free Amount'),
 ]),
 ('PG·가맹점', [
  pgcd(desc='실제로 쓴 PG. 설정 행을 FK로 가리키지 않고 값을 복사한다 (2-6 A).'),
  ('PG_MID_VAL','PG 상점 ID (MID)','PG Merchant Identifier (MID)','VARCHAR(50)','N','','','결제 시점에 설정에서 복사 (2-6 A). 반드시 이 회사 명의 (여신전문금융업법 19조 5항).'),
  cd('MID_PURPOSE_CD','MID 용도 코드','MID Purpose Code',desc='일반 / 빌링. 원클릭이면 빌링 (2-6 A).'),
  cd('SETTLEMENT_METHOD_CD','정산 방식 코드','Settlement Method Code','Y','카드 결제는 승인 응답의 카드사로 PG 설정 `PAY_PG_SETTING`의 카드사 계약 행에서 복사한다(1차는 PG 정산, PYC-101 A). 카드가 아니면 PG 정산 (1-7 C, PYC-1 B).'),
  ('CARD_MERCHANT_NO','카드사 가맹점번호','Card Issuer Merchant Number','VARCHAR(20)','Y','','','직가맹일 때만 (1-7 C, CHECK PYC-76 A).'),
  ('MERCHANT_DISPLAY_NM','결제 당시 카드 명세서 가맹점명','Merchant Name Shown on Card Statement (Snapshot)','VARCHAR(34)','Y','','','결제 시점에 결제 수단별 PG 설정의 같은 이름 컬럼에서 복사한다. 고객이 명세서의 가맹점명을 문의할 때 고객센터가 결제 당시 이름으로 답한다 (여신전문금융업법 19조 7항, PYC-78 A).'),
  ('PG_TRANSACTION_NO','PG 결제 거래번호','PG Payment Key (Payment-Level Transaction Number)','VARCHAR(200)','Y','','UK (함수 인덱스)','승인과 모든 취소가 함께 쓰는 키 (토스 `paymentKey`). 승인 1번의 키는 승인 거래 번호, 취소 1번의 키는 취소 행의 취소 거래 번호 (PYC-75 A). 인증·승인 결과로 받는다. UK: `(CASE WHEN PG_TRANSACTION_NO IS NOT NULL THEN PG_CD END, PG_TRANSACTION_NO)` (2-8 B, 선행 13). 길이는 토스 `paymentKey` 최대 200자에 맞춘다 (PYC-6 A).'),
  ('PG_APPROVAL_TRANSACTION_NO','PG 승인 거래번호','PG Approval Transaction Number','VARCHAR(100)','Y','','','승인 1번의 거래 키 (토스 승인 응답의 `transactionKey`). 가상계좌는 입금 확인 때 받는다. 덮어쓰지 않는다. PG 거래 내역의 승인 줄을 이 값으로 맞추고, 취소 줄은 취소 행의 취소 거래 번호로 맞춘다. 길이는 취소 거래 번호와 같다. 승인이면 NOT NULL (PYC-74 A).'),
  ('PG_RECEIPT_URL','PG 매출전표 조회 URL','PG Receipt Inquiry URL','VARCHAR(500)','Y','','','전표 자체는 저장하지 않는다 (6-7 A).'),
 ]),
 ('단계별 일시', [
  ('AUTHENTICATED_AT','인증 완료 일시','Authenticated At',TS,'Y','','','3-2 C.'),
  ('APPROVAL_REQUESTED_AT','승인 요청 선점 일시','Approval Request Claimed At',TS,'Y','','','승인 요청을 보내기 전 `WHERE APPROVAL_REQUESTED_AT IS NULL` 조건부 UPDATE로 채워 한 번만 보낸다 (3-4 A). '
   '이 값이 있는 인증 완료 행은 PG가 돈을 잡았을 수 있는 시도라, 주문당 진행 중 결제 UK에 들어가고 새 시도로 대체·주문 만료가 건너뛴다. 정책값 `PAYMENT_POLICY.APPROVAL_PENDING_TIMEOUT` 시간이 지나면 결과 불명으로 바꿔 조회한다 (PYC-102 B, 3-7 A).'),
  ('APPROVED_AT','승인 일시','Approved At',TS,'Y','','','가상계좌는 입금 확인 일시. 미성년 월 한도는 이 일시의 월로 센다 (9-4 A).'),
  ('FAILED_AT','실패 처리 일시','Failure Processed At',TS,'Y','','','결제 상태를 실패로 바꾼 트랜잭션 시각. 상태가 실패이면 NOT NULL (PYC-223 B).'),
  ('EXPIRED_AT','만료 처리 일시','Expiry Processed At',TS,'Y','','','결제 상태를 만료로 바꾼 트랜잭션 시각(결제 기한 시각이 아님, 만료 배치가 늦으면 기한보다 늦음). 상태가 만료이면 NOT NULL (PYC-223 B).'),
  ('UNKNOWN_OCCURRED_AT','결과 불명 발생 일시','Result Unknown Occurred At',TS,'Y','','','3-7 A.'),
  ('RESULT_CONFIRMED_AT','결과 확정 일시','Result Confirmed At',TS,'Y','','','확정 경로 코드와 함께 채운다 (3-2 C).'),
 ]),
 ('결과 불명 조회', [
  ('INQUIRY_CNT','PG 조회 횟수','PG Inquiry Count','INT','N','0','CK (>= 0)','정책값 `PAYMENT_POLICY.INQUIRY_MAX` 횟수를 넘으면 예외 수동 처리 필요 (3-7 A).'),
  ('NEXT_INQUIRY_AT','다음 PG 조회 예정 일시','Next Inquiry Scheduled At',TS,'Y','','',''),
  ('LAST_INQUIRY_AT','마지막 PG 조회 일시','Last Inquiry At',TS,'Y','','',''),
 ]),
 ('카드', [
  cd('CARD_COMPANY_CD','카드 발급사 코드','Card Issuer Code','Y','PG 코드를 PG 설정 `PAY_PG_SETTING`의 코드 대응 행으로 바꿔 저장 (2-4 A, PYC-2 B, PYC-99 B). 카드 그룹에는 간편결제 앱에서 고른 카드도 담는다 (2-5 A, PYC-62 A). 값 목록은 회원 공통코드 그룹 `CARD_COMPANY`(회원 `MBR_SAVED_PAYMENT_METHOD.CARD_COMPANY_CD`)와 같다 (2026-12-05 답 2 A).'),
  cd('CARD_ACQUIRER_CD','카드 매입사 코드','Card Acquirer Code','Y',''),
  ('PG_CARD_COMPANY_RAW_VAL','PG 원래 카드사 코드','PG Raw Card Issuer Code','VARCHAR(20)','Y','','','PG가 준 카드사 코드 그대로. 대응이 없으면 우리 코드는 NULL이고 이 값만 남으며, 예외 수동 처리(사유 `PG_CODE_UNMAPPED`)로 올리고 대응을 더한 뒤 같은 원래 값을 가진 행의 코드를 채운다. 간편결제사 원래 값과 같은 방식 (PYC-63 A, PYC-185 A).'),
  ('MASKED_CARD_NO','마스킹 카드 번호','PG-Provided Masked Card Number','VARCHAR(30)','Y','','CK (`*` 포함)','`REGEXP_LIKE(MASKED_CARD_NO, \'\\*\')` (8-1 A). 원클릭은 저장 결제수단의 값을 복사 (8-2 B). 회원 도메인과 같은 이름.'),
  cd('CARD_TYPE_CD','카드 종류 코드','Card Type Code','Y','신용 / 체크 / 기프트.'),
  ('CARD_APPROVAL_NO','카드 승인번호','Card Approval Number','VARCHAR(20)','Y','','',''),
  ('PG_CARD_IDENTIFIER_VAL','PG 카드 식별 값','PG Card Identifier Value','VARCHAR(100)','Y','','IX','같은 카드 판별용 PG 토큰. 평문 + 저장 암호화 (8-1 A, 8-3 B). 카드별 실패 집계 (9-2 A).'),
  cd('CARD_OWNER_TYPE_CD','카드 소유 유형 코드','Card Owner Type Code','Y','개인 / 법인 / 미확인. PG 승인 응답 값. 법인카드 결제 고객의 증빙 문의에 쓴다 (PYC-14 A).'),
  ('CARD_POINT_USED_YN','카드 포인트 사용 여부','Card Point Used Flag',YN,'Y','','CK (Y/N)','카드사 포인트로 결제했는지. PG 승인 응답 값 (PYC-14 A). 응답에 없는 PG는 NULL.'),
  ('INSTALLMENT_MONTH_CNT','할부 개월 수','Installment Months Count','INT','Y','','CK (0~36)','일시불 0 (2-4 A, 10-2 A).'),
  cd('INTEREST_FREE_TYPE_CD','무이자 유형 코드','Interest-Free Type Code','Y','10-2 A.'),
  cd('INTEREST_FREE_FUNDER_CD','무이자 부담 주체 코드','Interest-Free Funder Code','Y','가맹점 부담 무이자는 정산 도메인이 수수료를 대사한다 (10-2 A).'),
  ('INTEREST_FREE_INSTALLMENT_CNT','부분 무이자 회차 수','Partial Interest-Free Installment Count','INT','Y','','','부분 무이자일 때만 (10-2 A).'),
 ]),
 ('본인 확인', [
  cd('PAYMENT_AUTHENTICATION_PROVIDER_CD','결제 인증 주체 코드','Identity Verifier Code','Y','카드사·PG / 간편결제사 / 우리 몰 (9-5 A, 여신전문금융업법 19조 2항).'),
  cd('PAYMENT_AUTHENTICATION_METHOD_CD','결제 인증 방식 코드','Identity Verification Method Code','Y','승인된 카드·원클릭은 NOT NULL이고 `NONE`이 아니다 (9-5 A).'),
  ('PG_AUTHENTICATION_RESULT_RAW_VAL','PG 원래 인증 결과','PG Raw Authentication Result','VARCHAR(50)','Y','','',''),
 ]),
 ('가상계좌', [
  cd('VIRTUAL_ACCOUNT_BANK_CD','가상계좌 은행 코드','Virtual Account Bank Code','Y','`SYS_CODE` 은행 그룹(회원 도메인) 재사용.',ck=''),
  ('VIRTUAL_ACCOUNT_NO','가상계좌 번호','Virtual Account Number','VARCHAR(30)','Y','','','회사 수납 계좌라 평문 + 저장 암호화 (8-3 B). 결제 행마다 일회용 (4-1 A).'),
  ('DEPOSIT_DUE_AT','입금 기한 일시','Deposit Due At',TS,'Y','','','지나면 PG 조회로 입금이 없음을 확인한 뒤 만료 (4-2 A).'),
  ('DEPOSITOR_NM','실제 입금자명','Actual Depositor Name','VARCHAR(50)','Y','','','PG 입금 통보로 받은 실제 입금자 이름. 발급 때 PG에 보낸 고객명은 저장하지 않고 주문의 주문자 이름으로 갈음한다 (PYC-12 B). 개인정보. 평문 + 저장 암호화 (C-72 기준). 파기 대상 (8-6 A).'),
  ('VIRTUAL_ACCOUNT_WEBHOOK_SECRET_HASH','가상계좌 웹훅 검증 값 해시','Virtual Account Webhook Secret Hash','BINARY(32)','Y','','','가상계좌 발급 응답의 검증 값(토스 `secret`)을 HMAC-SHA256으로 해시한 값 (PYC-7 A, 선행 5). 입금 웹훅에 실린 값을 같은 방식으로 해시해 비교하고, 결과를 웹훅 수신함 서명 검증 결과에 적는다. 입금 기한 안에서만 쓰므로 키 버전은 두지 않는다. 검증 값을 주지 않는 PG는 NULL.'),
 ]),
 ('계좌이체·휴대폰', [
  cd('TRANSFER_BANK_CD','계좌이체 은행 코드','Account Transfer Bank Code','Y','`SYS_CODE` 은행 그룹 재사용.',ck=''),
  ('MASKED_TRANSFER_ACCOUNT_NO','마스킹 출금 계좌번호','PG-Provided Masked Transfer Account Number','VARCHAR(30)','Y','','','2-4 A.'),
  cd('MOBILE_CARRIER_CD','휴대폰 결제 통신사 코드','Mobile Payment Carrier Code','Y','값 목록은 회원 공통코드 그룹 `MOBILE_CARRIER`(회원 `MBR_MEMBER_DETAIL.MOBILE_CARRIER_CD`)와 같다. PG 코드는 애플리케이션이 바꿔 넣는다 (2026-12-05 답 2 A).'),
  ('MOBILE_PHONE_NUMBER_ENC','휴대폰 결제 번호 암호문','Mobile Payment Phone Number Ciphertext','VARBINARY(49)','Y','','','평문 최대 20바이트 + 29 (선행 5, 8-3 B). 파기 대상.'),
  ('MASKED_MOBILE_PHONE_NO','마스킹 휴대폰 결제 번호','Masked Mobile Payment Phone Number','VARCHAR(20)','Y','','','파기 대상.'),
 ]),
 ('현금영수증 신청', [
  yn('CASH_RECEIPT_REQUESTED_YN','현금영수증 신청 여부','Cash Receipt Requested Flag','N','주문서에서 받는다 (4-5 A, 6-1 C). N이면 정책값 `PAYMENT_POLICY.CASH_RECEIPT_WAIT_DAYS` 일수 뒤 무기명 자진 발급 (6-3 C).'),
  cd('CASH_RECEIPT_PURPOSE_CD','현금영수증 발급 용도 코드','Cash Receipt Purpose Code','Y','회원 기본값 그룹 재사용 (회원 44-1 D).',ck=''),
  cd('CASH_RECEIPT_IDENTIFIER_TYPE_CD','현금영수증 식별 번호 유형 코드','Cash Receipt Identifier Type Code','Y','회원 그룹 재사용.',ck=''),
  ('CASH_RECEIPT_IDENTIFIER_NUMBER_ENC','현금영수증 식별 번호 암호문','Cash Receipt Identifier Number Ciphertext','VARBINARY(49)','Y','','','휴대폰·카드·사업자번호. 회원과 같은 길이 (8-3 B). 파기 대상.'),
  ('MASKED_CASH_RECEIPT_IDENTIFIER_NO','마스킹 현금영수증 식별 번호','Masked Cash Receipt Identifier Number','VARCHAR(20)','Y','','','파기 대상.'),
  ('CASH_RECEIPT_REQUESTED_AT','현금영수증 신청 일시','Cash Receipt Requested At',TS,'Y','','','주문서 또는 입금 뒤 마이페이지 신청 (4-5 A, 6-1 C).'),
  ('CASH_RECEIPT_ISSUE_DUE_DT','현금영수증 발급 기한일','Cash Receipt Issue Due Date','DATE','Y','','IX','신청이 있으면 승인일 + 5일, 없으면 승인일 + 정책값 `PAYMENT_POLICY.CASH_RECEIPT_WAIT_DAYS` 일수(기본 3일). 승인일 + 5일 이하 (6-1 C, 6-3 C). 미발급 감시 배치가 본다.'),
 ]),
 ('부정 결제 판정', [
  cd('FDS_DECISION_CD','FDS 판정 코드','Fraud Detection Decision Code','Y','차단이면 PG를 부르지 않고 실패, 검토면 승인 뒤 주문 보류 (9-1 A).'),
  ('FDS_SCORE_VAL','FDS 점수','Fraud Detection Score','DECIMAL(5,2)','Y','','',''),
  ('FDS_MATCHED_RULE_JSON','FDS 일치 규칙 및 적용 기준값','Matched Fraud Rules with Applied Thresholds','JSON','Y','','','규칙 코드(`FDS_RULE_CD`)와 그때의 기준값 스냅샷 (PYC-4 A).'),
  ('FDS_EVALUATED_AT','FDS 판정 일시','Fraud Detection Evaluated At',TS,'Y','','',''),
  ('PG_FDS_RESULT_RAW_VAL','PG 원래 FDS 판정','PG Raw Fraud Detection Result','VARCHAR(50)','Y','','',''),
 ]),
 ('결제 혜택', [
  ('PG_PROMOTION_CODE_RAW_VAL','PG 원래 행사 코드','PG Promotion Code (Raw)','VARCHAR(50)','Y','','','우리 공통코드가 아니다 (10-1 A).'),
  ('PG_PROMOTION_NM','PG 행사 이름','PG Promotion Name','VARCHAR(67)','Y','','',''),
  ('MERCHANT_FUNDED_EXTERNAL_PROMOTION_CD','자사 부담 외부 적립 행사 코드','Merchant-Funded External Accrual Promotion Code','VARCHAR(30)','Y','','','10-3 B. 값 목록은 결제 소유 공통코드 그룹 `MERCHANT_FUNDED_EXTERNAL_PROMOTION`이다 '
   '(관리자 값 수정 허용, `ATTR1` 간편결제사(`EASY_PAY_PROVIDER` 값), `ATTR2` 시작일, `ATTR3` 종료일, 시드 값 없음, 행사가 생길 때 관리자가 추가). 관리자가 값을 더하므로 CHECK는 걸지 않고 앱 검사(사용 중 값만) + 매일 검증. 정산이 행사별로 값을 쓰게 되면 소유를 `SYS`로 옮긴다. 2026-12-12 정산 설계에는 이 코드를 담는 칸이 없어 결제 소유 그대로다 (프로모션 PM-28 A, PYC-204 A, PYC-214 B).'),
 ]),
 ('결제대금예치', [
  yn('ESCROW_APPLIED_YN','결제대금예치 적용 여부','Escrow Applied Flag','N','주문 1-9 A, 6-9 A.'),
  cd('ESCROW_DELIVERY_REGISTER_STATUS_CD','결제대금예치 배송 등록 상태 코드','Escrow Delivery Registration Status Code','Y','적용일 때만 (6-9 A).'),
  ('ESCROW_TRACKING_NO','결제대금예치 등록 운송장번호','Escrow Registered Invoice Number','VARCHAR(30)','Y','','','나눠서 출고하면 마지막 출고의 송장 (6-9 A).'),
  ('ESCROW_DELIVERY_REGISTERED_AT','결제대금예치 배송 등록 일시','Escrow Delivery Registered At',TS,'Y','','',''),
  ('ESCROW_DELIVERY_REGISTER_RETRY_CNT','결제대금예치 배송 등록 재시도 횟수','Escrow Registration Retry Count','INT','Y','','CK (>= 0)','등록 실패 때 재시도 (6-9 A, 5-9 A와 같은 방식). 적용일 때만. 정책값 `PAYMENT_POLICY.ESCROW_REGISTRATION_RETRY_MAX` 횟수를 넘으면 예외 수동 처리(사유 `ESCROW_REGISTRATION_FAILED`)로 올린다 (PYC-53 A).'),
  ('ESCROW_DELIVERY_REGISTER_NEXT_RETRY_AT','결제대금예치 배송 등록 다음 재시도 일시','Escrow Next Registration Retry At',TS,'Y','','',''),
  ('ESCROW_KEY_VAL','결제대금예치 거래 키','Escrow Transaction Key','VARCHAR(200)','Y','','','PG가 준 결제대금예치 거래 키 (토스 `escrowKey`). 배송 등록·구매 확정 API에 PG 거래번호 대신 이 키를 쓰는 PG를 위해 둔다. 쓰지 않는 PG는 NULL (PYC-13 A). 길이는 [확인 필요: 계약 PG 연동 문서].'),
  cd('ESCROW_CONFIRM_STATUS_CD','결제대금예치 구매 확정 상태 코드','Escrow Purchase Confirmation Status Code','Y','적용일 때만 (6-9 A).'),
  ('ESCROW_CONFIRM_DECIDED_AT','결제대금예치 구매 확정·거절 일시','Escrow Purchase Confirmed or Rejected At',TS,'Y','','',''),
 ]),
 ('추가 결제 원인', [
  cd('ADDITIONAL_PAYMENT_REASON_CD','추가 결제 사유 코드','Additional Payment Reason Code','Y','용도가 추가 결제일 때만 (5-10 A).',30),
  ('SOURCE_CLAIM_ID','추가 결제 원인 클레임 ID','Additional Payment Source Claim Identifier',ID,'Y','','FK → `CLM_CLAIM`','교환 배송비·반품 배송비 부족분·수선비를 받는 클레임. 부모가 2차라 FK 제약은 2차 (1차-6 A, 클레임 CL-38 A, PYC-200 A).'),
  fk('ADDRESS_CHANGE_ORDER_RECORD_ID','추가 결제 원인 배송지 변경 기록 ID','Additional Payment Source Order Change History Identifier','ORD_ORDER_RECORD','Y','','배송지 변경으로 도서산간 차액이 생긴 경우 등 (5-10 A). 주문 처리 기록 `ORD_ORDER_RECORD`의 UK `ADDRESS_CHANGE_ORDER_RECORD_ID`(배송지 변경 행만 값)를 가리킨다 (주문 OC-145 B, OC-252 A). '
   '처리 기록의 주문이 부모 결제의 `ORDER_ID`와 같은지는 저장할 때 애플리케이션이 검사하고 매일 검증 배치가 다시 본다 (주문 OC-260 A).'),
 ]),
 ('미성년·요청 환경', [
  yn('MINOR_LIMIT_APPLIED_YN','미성년 월 한도 적용 여부','Minor Monthly Limit Applied Flag','N','주문의 미성년 주문 여부를 복사. 월 사용액 합산 대상 (9-4 A).'),
  amt('GUARDIAN_MONTHLY_LIMIT_AMT','법정대리인 지정 월 구매 한도','Applied Guardian Monthly Purchase Limit',null='Y',d='',ck='CK (>= 0)',
      desc='추가 결제이고 미성년 한도 적용이면 그 시점 한도를 복사한다. 주문의 `GUARDIAN_MONTHLY_LIMIT_AMT`와 같은 방식이고, 회원 행을 잠근 뒤 합산해 채운다 (9-4 A, PYC-187 A).'),
  amt('MONTH_USED_BEFORE_PAYMENT_AMT','결제 전 당월 결제 누계','Month-to-Date Paid Amount before This Payment',null='Y',d='',ck='CK (>= 0)',
      desc='추가 결제이고 미성년 한도 적용이면 이 결제 전 그 달 사용액(승인 월 기준 순 결제액)을 복사한다. 주문의 `MONTH_USED_BEFORE_ORDER_AMT`와 같은 계산 (9-4 A, PYC-187 A).'),
  ('PAYMENT_REQUEST_IP','결제 요청 IP 주소','Payment Request IP Address','VARCHAR(45)','Y','','IX','평문 + 저장 암호화. 생성 일시부터 정책값 `PAYMENT_POLICY.PAYMENT_REQUEST_IP_RETENTION_PERIOD` 개월(기본 6개월)이 지나면 배치가 NULL (8-5 B, 9-3 A).'),
  ('SALES_CHANNEL_CD','판매 채널 코드','Payment Sales Channel Code','VARCHAR(20)','N','','CK (PC/MOBILE_WEB/APP)','선행 10, 8-5 B.'),
  ('OS_CD','기기 OS 코드','Payment Device Operating System Code','VARCHAR(20)','Y','','','회원 OS 코드 그룹을 함께 쓴다.'),
 ]),
 ],
 idx=['UK `UK_PAY_PAYMENT_ORDER_ID_PAYMENT_SN` (`ORDER_ID`, `PAYMENT_SN`), `UK_PAY_PAYMENT_PAYMENT_NO`, `UK_PAY_PAYMENT_PAYMENT_REQUEST_KEY_VAL` (11-1 A)',
      'UK `UK_PAY_PAYMENT_PG_TRANSACTION_NO` (`PG_CD`, `PG_TRANSACTION_NO`). 거래번호가 없는 행(준비·실패)은 MySQL이 NULL 행을 중복 검사에서 빼므로 식이 필요 없다 (2-8 B, PYC-150 A)',
      'UK `UK_PAY_PAYMENT_ORDER_ACTIVE` (함수 UK, PYC-150 A): `UNIQUE ((CASE WHEN PAYMENT_PURPOSE_CD = \'ORDER\' AND ABNORMAL_APPROVAL_YN = \'N\' AND (PAYMENT_STATUS_CD IN (\'APPROVED\', \'UNKNOWN\', \'WAITING_DEPOSIT\') '
      'OR (PAYMENT_STATUS_CD = \'AUTHENTICATED\' AND APPROVAL_REQUESTED_AT IS NOT NULL)) THEN ORDER_ID END))`. 승인 요청을 보낸 인증 완료 행도 넣어, 같은 주문의 두 번째 승인 요청 선점이 UK에 걸린다 (2-2 C, 3-7 A, 3-8 A, 4-1 A, PYC-102 B)',
      'IX `IX_PAY_PAYMENT_NEXT_INQUIRY_AT` (함수 인덱스: 상태 `UNKNOWN`인 행만, 3-7 A), `IX_PAY_PAYMENT_DEPOSIT_DUE_AT` (함수 인덱스: 상태 `WAITING_DEPOSIT`인 행만, 4-2 A)',
      'IX `IX_PAY_PAYMENT_MANUAL_CHECK_OPEN` (함수 인덱스: `CASE WHEN MANUAL_CHECK_REQUIRED_YN = \'Y\' AND MANUAL_CHECK_RESOLVED_AT IS NULL THEN CREATED_AT END`, 미처리 예외 목록, PYC-19 A), `IX_PAY_PAYMENT_MANUAL_CHECK_RESOLVER_ADMIN_USER_ID` (FK)',
      'IX `IX_PAY_PAYMENT_ADDITIONAL_PENDING` (함수 인덱스: `CASE WHEN PAYMENT_PURPOSE_CD = \'ADDITIONAL\' AND PAYMENT_STATUS_CD IN (\'READY\', \'AUTHENTICATED\') THEN CREATED_AT END`, 추가 결제 만료 배치, PYC-17 B)',
      'IX: (`MEMBER_ID`, `CREATED_AT`), (`PAYMENT_REQUEST_IP`, `CREATED_AT`), (`PG_CARD_IDENTIFIER_VAL`, `CREATED_AT`) (9-2 A), (`MEMBER_ID`, `APPROVED_AT`) (9-4 A), (`CREATED_AT`) (대사·감시, 11-1 A). 실패 행만 담는 함수 인덱스로 바꾸지 않고 일반 복합 인덱스로 둔다 (PYC-184 A)',
      'IX `IX_PAY_PAYMENT_SAVED_PAYMENT_METHOD_ID` (FK 없음, 8-2 B), `IX_PAY_PAYMENT_ORDER_CHANGE_HIST_ID` (FK), `IX_PAY_PAYMENT_PII_RETENTION_END_DT` (파기 배치)'],
 check=['상태 전이는 허용 목록 테이블이 아니라 정책명세의 전이표로 관리하고 UPDATE 조건에 넣는다 (3-5 C)',
        '`PAYMENT_STATUS_CD` = `APPROVED`이면 `APPROVED_AT`, `PG_TRANSACTION_NO` NOT NULL. 여기에 `ABNORMAL_APPROVAL_YN` = N이면 `REQUEST_AMT = APPROVED_AMT + CARD_ISSUER_INSTANT_DISCOUNT_AMT + EASY_PAY_PROVIDER_INSTANT_DISCOUNT_AMT + PG_INSTANT_DISCOUNT_AMT` (10-1 A, PYC-11 A, PYC-15 A, PYC-52 A)',
        '`PAYMENT_STATUS_CD` = `FAILED`이면 `FAILED_AT` NOT NULL. `EXPIRED`이면 `EXPIRED_AT` NOT NULL (PYC-81 A)',
        '`PAYMENT_FAILURE_REASON_CD` NOT NULL ⇔ 상태가 `FAILED`·`EXPIRED`이거나, 상태가 `APPROVED`이고 `ABNORMAL_APPROVAL_YN` = Y (3-8 A, PYC-24 A, PYC-30 A)',
        '`ABNORMAL_APPROVAL_YN` = Y이면 상태가 `APPROVED` (PYC-30 A)',
        '상태가 `FAILED`이면 `PAYMENT_FAILURE_REASON_CD` IN (`USER_ABORTED`, `PG_DECLINED`, `AUTHENTICATION_FAILED`, `SAVED_CARD_INVALID`, `CARRIER_LIMIT_EXCEEDED`, `AMOUNT_MISMATCH`, `FDS_BLOCKED`, `ATTEMPT_LIMIT_EXCEEDED`, `MINOR_LIMIT_EXCEEDED`, `PAYMENT_METHOD_MISMATCH`, `DUPLICATE_PAYMENT`, `PG_ERROR`, `OTHER`). '
        '상태가 `EXPIRED`이면 IN (`DEPOSIT_DEADLINE_PASSED`, `APPROVAL_TIME_LIMIT_PASSED`, `ADDITIONAL_PAYMENT_TIMEOUT`, `ORDER_EXPIRED`, `REPLACED_BY_NEW_ATTEMPT`, `ADDITIONAL_PAYMENT_CAUSE_WITHDRAWN`, `OTHER`). 이상 승인 행은 이전 사유를 두므로 제한하지 않는다 (PYC-40 A)',
        '상태가 `FAILED`·`EXPIRED`이고 사유가 우리 판정 사유(`AMOUNT_MISMATCH`, `FDS_BLOCKED`, `ATTEMPT_LIMIT_EXCEEDED`, `MINOR_LIMIT_EXCEEDED`, `PAYMENT_METHOD_MISMATCH`, `DUPLICATE_PAYMENT`, `APPROVAL_TIME_LIMIT_PASSED`, `ADDITIONAL_PAYMENT_TIMEOUT`, `REPLACED_BY_NEW_ATTEMPT`, `ADDITIONAL_PAYMENT_CAUSE_WITHDRAWN`)이면 `RESULT_CONFIRM_ROUTE_CD` = `INTERNAL_DECISION`. 반대 방향은 걸지 않는다 (PYC-41 B)',
        '`RESULT_CONFIRM_ROUTE_CD` NOT NULL ⇔ 상태가 `APPROVED`·`FAILED`·`EXPIRED` (PYC-29 A, PYC-46 A)',
        '`RESULT_CONFIRM_ROUTE_CD` = `INTERNAL_DECISION`이면 상태가 `FAILED`·`EXPIRED` (PYC-46 A)',
        '`RESULT_CONFIRM_ROUTE_CD` = `BROWSER_RETURN`이면 상태가 `FAILED`이고 `PAYMENT_FAILURE_REASON_CD` IN (`USER_ABORTED`, `PG_DECLINED`, `AUTHENTICATION_FAILED`, `SAVED_CARD_INVALID`, `CARRIER_LIMIT_EXCEEDED`, `PG_ERROR`, `OTHER`) (PYC-44 A)',
        '`BEFORE_ABNORMAL_APPROVAL_RESULT_CONFIRM_ROUTE_CD` NOT NULL ⇔ `ABNORMAL_APPROVAL_YN` = Y이고 (`FAILED_AT` NOT NULL 또는 `EXPIRED_AT` NOT NULL). 사유가 아니라 실제로 실패·만료를 거쳤는지로 판단하므로, 만료 뒤 금액이 다른 늦은 승인(사유 `AMOUNT_MISMATCH`)도 이전 경로를 남긴다 (PYC-47 B, PYC-52 A, PYC-81 A)',
        '`PAYMENT_METHOD_CD` = `ONE_CLICK`이면 `SAVED_PAYMENT_METHOD_ID` NOT NULL, `MID_PURPOSE_CD` = `BILLING`, `PAYMENT_AUTHENTICATION_PROVIDER_CD` = `MERCHANT`, `PAYMENT_AUTHENTICATION_METHOD_CD` = `PAYMENT_PIN` (1-4 A, 8-2 B, 9-5 A)',
        '`PAYMENT_METHOD_CD` NULL이면 `PAYMENT_WINDOW_TYPE_CD` = `PG_INTEGRATED`이고 상태가 `READY`·`AUTHENTICATED`·`UNKNOWN`·`FAILED`·`EXPIRED` 중 하나 (승인·입금 대기면 NOT NULL, PYC-79 B)',
        '`PAYMENT_METHOD_CD` = `EASY_PAY`이고 승인이면 (`EASY_PAY_PROVIDER_CD` 또는 `PG_EASY_PAY_PROVIDER_RAW_VAL`), `EASY_PAY_INNER_METHOD_CD` NOT NULL이고 `PAYMENT_AUTHENTICATION_PROVIDER_CD` = `EASY_PAY_PROVIDER`. 승인 전에는 간편결제사만 있을 수 있다. 수단이 NOT NULL이고 간편결제가 아니면 간편결제 컬럼 모두 NULL (2-5 A, PYC-60 A, PYC-63 A, PYC-79 B)',
        '`PAYMENT_METHOD_CD` = `EASY_PAY`이고 승인이면 `EASY_PAY_INNER_CARD_AMT`, `EASY_PAY_INNER_CASH_AMT` NOT NULL이고 합 = `APPROVED_AMT`. 앱에서 고른 수단이 `CARD`이면 현금성 0, `MONEY`·`POINT`·`ACCOUNT`이면 카드 0, `MIXED`이면 둘 다 > 0 (2-5 A, PYC-61 A)',
        '승인이고 (`PAYMENT_METHOD_CD` IN (`CARD`, `ONE_CLICK`)이거나 `EASY_PAY_INNER_METHOD_CD` IN (`CARD`, `MIXED`))이면 (`CARD_COMPANY_CD` 또는 `PG_CARD_COMPANY_RAW_VAL`), `MASKED_CARD_NO`, `CARD_APPROVAL_NO` NOT NULL (2-5 A, PYC-62 A). 승인번호는 [확인 필요: 계약 PG]',
        '`PAYMENT_WINDOW_TYPE_CD` = `BILLING` ⇔ `PAYMENT_METHOD_CD` = `ONE_CLICK`. `DIRECT_CARD`이면 `CARD`, `DIRECT_EASY_PAY`이면 `EASY_PAY`이고 `EASY_PAY_PROVIDER_CD` NOT NULL (상태와 관계없이, 행을 만들 때부터) (PYC-66 A, PYC-83 A)',
        '`PAYMENT_METHOD_CD` IN (`CARD`, `ONE_CLICK`)이고 승인이면 `PAYMENT_AUTHENTICATION_METHOD_CD` NOT NULL이고 `NONE`이 아님 (9-5 A)',
        '`PAYMENT_METHOD_CD`가 `VIRTUAL_ACCOUNT`가 아니면(NULL 포함) 가상계좌 컬럼 모두 NULL. `MOBILE_PHONE`이 아니면(NULL 포함) 휴대폰 컬럼 모두 NULL (2-4 A, PYC-79 B)',
        '상태가 `APPROVED`이면 `PG_APPROVAL_TRANSACTION_NO`, `SETTLEMENT_METHOD_CD` NOT NULL (PYC-74 A, PYC-76 A)',
        '`SETTLEMENT_METHOD_CD` = `CARD_DIRECT` ⇔ `CARD_MERCHANT_NO` NOT NULL. `CARD_DIRECT`이면 `PAYMENT_METHOD_CD` IN (`CARD`, `ONE_CLICK`)이고 수단이 NULL이면 막는다. 정산 방식이 NULL이면 가맹점번호도 NULL (1-7 C, PYC-76 A, PYC-80 A). 간편결제 안의 카드 정산 방식은 [확인 필요: 계약 PG]',
        '`MID_PURPOSE_CD` = `BILLING` ⇔ `PAYMENT_METHOD_CD` = `ONE_CLICK`. 수단이 NULL이면 `BILLING`일 수 없다 (2-6 A, PYC-76 A, PYC-80 A)',
        '`INSTALLMENT_MONTH_CNT` = 0이면 `INTEREST_FREE_TYPE_CD` = `NONE`. 유형이 `NONE`이 아니면 부담 주체 NOT NULL. `PARTIAL`이면 회차 수 NOT NULL이고 할부 개월보다 작음 (10-2 A)',
        '`PAYMENT_PURPOSE_CD` = `ADDITIONAL`이면 `ADDITIONAL_PAYMENT_REASON_CD` NOT NULL이고 `SOURCE_CLAIM_ID`, `ADDRESS_CHANGE_ORDER_RECORD_ID` 중 하나 이상 NOT NULL. `ORDER`이면 셋 다 NULL (5-10 A)',
        '`CASH_RECEIPT_REQUESTED_YN` = Y이면 용도·식별 번호 유형·신청 일시 NOT NULL (6-1 C). 승인 뒤 `CASH_RECEIPT_ISSUE_DUE_DT` <= 승인일 + 5일 (6-3 C)',
        '`RESULT_CONFIRM_ROUTE_CD` = `MANUAL`이면 `RESULT_CONFIRM_REASON_CN`, `MANUAL_CHECK_RESOLVED_AT` NOT NULL (3-2 C, PYC-48 A)',
        '`MANUAL_CHECK_REQUIRED_YN` = Y ⇔ `MANUAL_CHECK_REASON_CD` NOT NULL (PYC-18 A)',
        '`MANUAL_CHECK_RESOLVED_AT` NOT NULL ⇔ `MANUAL_CHECK_RESOLVED_BY_ADMIN_USER_ID` NOT NULL. 완료 일시가 있으면 `MANUAL_CHECK_REQUIRED_YN` = Y (PYC-19 A)',
        '`ESCROW_APPLIED_YN` = Y이면 수단은 `VIRTUAL_ACCOUNT` 또는 `ACCOUNT_TRANSFER`(수단 NULL이면 막음)이고 두 상태 코드 NOT NULL. N이면 결제대금예치 컬럼 모두 NULL (6-9 A, PYC-80 A)',
        '`TAXABLE_SUPPLY_AMT + VAT_AMT + TAX_EXEMPT_AMT = REQUEST_AMT` (행을 만들 때부터 항상, 6-8 A, PYC-68 A)',
        '상태가 `APPROVED`가 아니면 `APPROVED_AMT`, 즉시 할인 3종, `PG_CANCELED_AMT`, `REFUND_PENDING_AMT`, `OUTSIDE_PG_REFUNDED_AMT`, `CASH_RECEIPT_TARGET_AMT` = 0이고 `PG_BALANCE_AMT`, `PG_PARTIAL_CANCELABLE_YN` NULL (PYC-70 A, PYC-72 A, PYC-85 A)',
        '`CASH_RECEIPT_TARGET_AMT` <= `APPROVED_AMT` (PYC-70 A). 결제 수단별로 더 좁힌다: `CARD`·`ONE_CLICK`·`MOBILE_PHONE`이면 0, `EASY_PAY`이면 <= `EASY_PAY_INNER_CASH_AMT`, `VIRTUAL_ACCOUNT`·`ACCOUNT_TRANSFER`는 승인 금액 이하 그대로. 카드 전표와 현금영수증의 중복 발급을 막는다 (부가가치세법 33조 2항, PYC-84 A). 휴대폰 결제가 현금영수증 대상이 아닌지는 [확인 필요: 세무]',
        '`AUTHENTICATED_AMT` NOT NULL이고 `AUTHENTICATED_AMT` ≠ `REQUEST_AMT`이면 `PAYMENT_FAILURE_REASON_CD` = `AMOUNT_MISMATCH` (사유 NULL 포함: 금액이 다른 인증 행은 인증 상태로 둘 수 없고 실패나 이상 승인으로만 저장한다. 실패 행과 이상 승인 행, 3-3 A, PYC-70 A, PYC-82 A)'])

table(t='PAY_REFUND_REQUEST', ko='환불 요청 (결제·적립금·예치금 환불 지시)', en='Refund Request',
 desc='환불 1건당 1행. 클레임 도메인이 수단별 금액을 정해 요청하고, 결제 도메인이 결제 취소 행과 원장 복원 행을 만든다. 각 행은 이 요청을 가리킨다. 클레임 없는 환불(주문 변경, 자동 취소, 1차 결품 등)도 같은 길로 처리한다 (1-3 A, PYC-103 B).',
 basis='1-3 A, 5-3 A, 선행 6, 컬럼 검토 PYC-103 B, PYC-156~PYC-158', pk='대리 PK `AUTO_INCREMENT`', cache='-',
 delete='삭제하지 않음 (거래). 주문 10년 삭제 배치와 결제 만료 주문 삭제가 자식부터 함께 지운다 (PYC-151 A)',
 part='없음 (PYC-151 A, 11-1 A 변경). MySQL에는 참조 파티션이 없고 파티션 테이블은 FK를 걸 수도 받을 수도 없어, 결제 거래 테이블 10개는 파티션 없이 FK를 지킨다 (MY-7 A, 주문 OC-254 A와 같음)', keep='주문과 같음. 개인정보 없음',
 cols=[
 ('식별', [
  ('REFUND_REQUEST_ID','환불 요청 ID','Refund Request Unique Identifier',ID,'N','','PK',''),
  fk('ORDER_ID','주문 ID','Refunded Order Identifier','ORD_ORDER','N','','처음에는 참조 파티션 키였고, PYC-151 A로 파티션을 없앤 뒤에는 FK만 남는다.'),
  ('REFUND_REQUEST_KEY_VAL','환불 요청 중복 방지 키','Refund Request Idempotency Key','VARCHAR(64)','N','','UK',
   '요청하는 쪽(클레임, 주문 변경, 결제 자동 취소, 운영자 조정)이 원천 업무 키로 만든다. 같은 키로 다시 오면 기존 요청을 돌려주고, '
   '같은 키인데 주문·대상 결제·수단별 금액이 다르면 충돌 오류를 낸다. 길이는 결제·취소 요청 키와 같다 (PYC-138 A). '
   '클레임 환불은 `CLAIM:{클레임 ID}:{결제 ID}`(대상 결제마다 1건, 클레임 CL-22 A, PYC-201 A).'),
  fk('TARGET_PAYMENT_ID','환불 대상 결제 ID','Target Payment Identifier for Original Payment Refund','PAY_PAYMENT','Y','IX',
     '원결제 환불 지시 금액이 0보다 크면 NOT NULL, 0이면(적립금·예치금 복원만) NULL (CHECK). 환불 요청 1건은 대상 결제 1건이다. '
     '원결제와 추가 결제를 함께 환불하면 결제마다 요청을 나눠 만든다. 정상 승인과 이상 승인이 함께 있는 주문도 이 값으로 환불할 결제를 고정한다. '
     '이 요청의 취소 행 `PAYMENT_ID`는 이 값과 같고, 대상 결제의 주문은 이 요청의 주문과 같다 (애플리케이션 검사 + 매일 검증 배치, PYC-139 A). '
     '결제와 환불 요청은 모두 파티션이 없어 FK를 건다 (PYC-151 A).'),
 ]),
 ('근거', [
  ('SOURCE_CLAIM_ID','원인 클레임 ID','Source Claim Identifier',ID,'Y','','FK → `CLM_CLAIM`','환불을 만든 클레임. 출고 전 취소는 승인, 반품·보증 환급은 검수 완료 트랜잭션에서 결제마다 1건 만든다(클레임 CL-22 A). 부모가 2차라 FK 제약은 2차 (1차-6 A, 클레임 CL-38 A, PYC-200 A).'),
  fk('ADDRESS_CHANGE_ORDER_RECORD_ID','원인 배송지 변경 기록 ID','Source Order Change History Identifier','ORD_ORDER_RECORD','Y','복합 FK (`ORDER_ID`, `ADDRESS_CHANGE_ORDER_RECORD_ID`)','주문 처리 기록 `ORD_ORDER_RECORD`의 배송지 변경 행을 가리킨다 (주문 OC-145 B, OC-252 A). '
   '환불 대상 주문 `ORDER_ID`와 함께 복합 FK `FK_PAY_REFUND_REQUEST_ORDER_ID_ADDRESS_CHANGE_ORDER_RECORD_ID`로 처리 기록의 UK (`ORDER_ID`, `ADDRESS_CHANGE_ORDER_RECORD_ID`)를 가리켜, 다른 주문의 처리 기록을 근거로 쓰지 못하게 DB가 막는다. 이 컬럼이 NULL이면 FK를 검사하지 않는다 (주문 OC-260 A).'),
  cd('PAYMENT_REFUND_REASON_CD','결제 자체 환불 사유 코드','Payment-Originated Refund Reason Code','Y','클레임·주문 변경이 아닌 환불 (자동 취소, 만료 뒤 입금, 차지백, PG 관리자 화면 취소 들여오기, 결품(피킹, 실사 부족, 입고 무산, 검수 양품 부족, PYC-190 A), 1차 고객 취소·청약철회(PYC-218 A), 운영자 조정).',30),
  ('SOURCE_SHIPMENT_REQUEST_ITEM_ID','원인 출고 요청 상품 ID','Source Shipment Request Item Identifier (Out-of-Stock)',ID,'Y','','UK (앞 컬럼, FK 없음), CK (테이블 수준)',
      '사유가 결품 환불(`OUT_OF_STOCK_REFUND`)이면 NOT NULL, 아니면 NULL (CHECK). 환불 요청은 (출고 요청 상품, 결품 처리 키)마다 하나다 (PYC-157 A, PYC-103 B의 출고 요청 상품 하나당 하나를 바꿈). '
      '같은 출고 요청 상품에서 결품이 두 번 확정되면 환불 요청도 두 건이다. 이 컬럼의 인덱스는 UK의 앞 컬럼이 겸한다. '
           '주문 상품 상태 이력의 결품 취소 원인(주문 OC-191 B)과 재고 결품 해제가 같은 ID를 쓴다. 배송 도메인 행이라 지우는 시점이 서로 달라 FK 없이 값만 둔다 (PYC-154 A로 이유를 고침, 처음 이유는 배송 파티션 제거) (PYC-103 B, 주문 OC-193 B, 재고 IC-219 A).'),
  ('OUT_OF_STOCK_PROCESS_KEY_VAL','원인 결품 처리 키','Source Out-of-Stock Process Key Value','VARCHAR(100)','Y','','UK (뒤 컬럼), CK (테이블 수준)',
   ('사유가 결품 환불이면 필수, 그 밖에는 NULL (CHECK, PYC-156 A, PYC-158 A). 이 환불을 만든 결품 통지의 키이고, 주문 상품 상태 이력·배송·재고 확보 해제의 결품 처리 키와 같은 값이다 '
    '(피킹 결품 `DLV_PICK:출고 요청 상품 ID:WMS 결품 통지 번호`, 실사 부족 `WMS_COUNT:`, 입고 무산 `PLAN_CANCEL:`, 창고 이동 검수 양품 부족 `INSPECT_SHORT:{입고 예정 ID}:`, 배송 DC-107 재확인 A·DC-169 A, 주문 OC-273 A·OC-322 A, 재고 IC-481 A, PYC-190 A). FK 없는 값이다. 매일 검증은 (출고 요청 상품, 이 키)마다 재고 확보 해제가 반드시 있고 수량·금액이 맞는지 본다. '
    '재고 확보는 출고 요청 상품 ID가 이 줄인 확보, 없으면 줄의 주문 상품 ID로 잡은 확보 순서로 찾고 그 확보의 같은 키 해제 이력을 쓴다(일반 주문 확보는 출고 요청 상품 칸이 비고, 검수 결품 키는 같은 입고 예정의 여러 주문 상품이 함께 씀, 재고 IC-483 A, 주문 OC-323 A, PYC-191 A). 배송은 결품마다 덮어쓰는 누계만 남기므로 출고 요청 상품마다 키별 해제 수량 합계 = 배송 결품 수량, 키 수 = 결품 처리 횟수로 대조한다. '
    '주문 상품 상태 이력은 그 키로 상태가 바뀐 경우(전량 결품 취소, 결품으로 다시 판정)에만 대조한다. 일부 결품은 상태가 바뀌지 않아 이력 행이 없다 (PYC-159 A, PYC-160 A, 주문 OC-315 A, OC-316 A, OC-191 B). '
    '예: 출고 요청 상품 41에서 W-501, W-502 통지로 1벌씩 결품이면 환불 요청 2건, 키는 `DLV_PICK:41:W-501`과 `DLV_PICK:41:W-502`.')),
 ]),
 ('금액·상태', [
  amt('REFUND_TOTAL_AMT','환불 총액','Refund Total Amount',ck='CK (> 0)',d=''),
  amt('PAYMENT_REFUND_AMT','원결제 환불 지시 금액','Original Payment Refund Instruction Amount',desc='대상 결제에서 돌려줄 금액. PG 취소뿐 아니라 계좌 송금과 예치금 적립 환불도 포함하며, 이 요청의 취소 행 합계와 같아야 한다 (5-3 A). '
      '주문 때 쓴 예치금을 되돌리는 예치금 복원 지시 금액과는 다르다. 물리명은 그대로 두고 논리명만 바꿨다 (PYC-145 A).'),
  amt('POINT_RESTORE_AMT','적립금 복원 지시 금액','Point Restore Amount'),
  amt('DEPOSIT_RESTORE_AMT','예치금 복원 지시 금액','Deposit Restore Amount'),
  cd('REFUND_REQUEST_STATUS_CD','환불 요청 상태 코드','Refund Request Status Code',desc='요청 → 처리 중 → 완료 / 실패 / 일부 실패, 어느 단계에서든 보류로 갈 수 있다 (1-3 A, PYC-140 A).'),
  amt('PAYMENT_REFUND_COMPLETED_AMT','원결제 환불 완료 누계','Original Payment Refund Completed Amount',ck='CK (0 ~ 원결제 환불 지시 금액)',
      desc='이 요청의 취소 행이 완료될 때 같은 트랜잭션에서 더한다 (취소 행 완료 전이 때만 더하므로 같은 응답을 다시 받아도 늘지 않는다). 결과 불명 금액은 넣지 않는다 (PYC-143 A).'),
  amt('POINT_RESTORE_COMPLETED_AMT','적립금 복원 완료 누계','Point Restore Completed Amount',ck='CK (0 ~ 적립금 복원 지시 금액)',
      desc='이 요청을 가리키는 적립금 원장 복원이 확정될 때 같은 트랜잭션에서 더한다. 구매 적립 회수는 넣지 않는다 (PYC-143 A).'),
  amt('DEPOSIT_RESTORE_COMPLETED_AMT','예치금 복원 완료 누계','Deposit Restore Completed Amount',ck='CK (0 ~ 예치금 복원 지시 금액)',
      desc='주문 때 쓴 예치금의 복원이 확정될 때 더한다. 원결제를 예치금으로 받은 환불은 원결제 환불 완료 누계에만 넣는다 (PYC-143 A).'),
  ('REFUND_REQUEST_STATUS_CHANGED_AT','환불 요청 상태 변경 일시','Refund Request Status Changed At',TS,'N','CURRENT_TIMESTAMP(6)','',
   '생성과 상태가 바뀔 때만 고친다. 메모 수정 등으로 바뀌는 `UPDATED_AT`과 달리 한 상태에 머문 시간을 잰다 (PYC-146 A).'),
  ('REQUESTED_AT','환불 요청 일시','Refund Requested At',TS,'N','CURRENT_TIMESTAMP(6)','',''),
  ('COMPLETED_AT','환불 완료 일시','Refund Completed At',TS,'Y','','',''),
 ]),
 ('처리 일정·보류', [
  ('NEXT_PROCESS_AT','다음 처리 예정 일시','Refund Request Next Process At',TS,'Y','','IX (함수 인덱스)',
   '접수 때 접수 시각으로 채운다. 처리기가 요청을 잡을 때 선점 기한(지금 + 정책값 `PAYMENT_POLICY.REFUND_REQUEST_PROCESS_TIMEOUT`)으로 미뤄, 취소 행을 만들기 전에 멈춘 요청을 다시 찾는다. '
   '취소 행이 생긴 뒤의 재시도 일정은 취소 행의 다음 재시도 일시가 맡는다. 보류·완료·실패·일부 실패면 NULL, 요청이면 NOT NULL (CHECK, PYC-142 A, PYC-129 B와 같은 방식).'),
  ('FIRST_PROCESS_STARTED_AT','최초 처리 시작 일시','Refund First Process Started At',TS,'Y','','',
   '처리기가 처음 잡은 시각. 다시 처리해도 처음 값을 남겨 접수 대기 시간을 잰다. 시작 전이면 NULL (PYC-142 A).'),
  cd('REFUND_HOLD_REASON_CD','환불 요청 보류 사유 코드','Refund Request Hold Reason Code','Y','상태가 보류이면 NOT NULL, 아니면 NULL (CHECK). 보류를 풀면 비운다 (PYC-141 A).',30),
  ('REFUND_HOLD_STARTED_AT','현재 보류 시작 일시','Current Refund Hold Started At',TS,'Y','','',
   '상태가 보류이면 NOT NULL, 아니면 NULL (CHECK). 같은 보류를 다시 점검해도 처음 시각을 유지한다. 계좌 요청 뒤 경과 일수로 재안내 대상을 고른다 (PYC-141 A).'),
 ]),
 ('환급 기한', [
  ('REFUND_BASE_DT','환급 기산일','Refund Request Refund Base Date','DATE','Y','','',
   '법정 환급 기한의 기산일. 이 요청이 원본이고 취소 상세는 만들 때 복사한다. 기산일을 모르면 계산해 채우지 않고 NULL + 보류 사유 기산일 미확정으로 둔다 '
   '(5-8 A 변경, PYC-144 A). 결품 환불의 기산일은 결제 완료 일자(대금을 지급한 날, 전자상거래법 15조 2항)이고, 결품이 기한 뒤에 나도 지난 기한 그대로 두고 보류 없이 처리한다 (PYC-208 A, 구현 IM-87 A). '
   '1차 고객 취소·청약철회 환불(`CUSTOMER_WITHDRAWAL_REFUND`)은 출고 전 주문 전체 취소면 취소 트랜잭션 일자(청약철회를 한 날), 반품이면 관리자가 반품 확인 때 넣은 창고 도착 일자(재화를 반환받은 날, 배송 완료일 이후·오늘 이전)를 환불 요청을 만들 때 채운다. 새 컬럼은 없다 (전자상거래법 18조 2항 1·3호, PYC-219 B).'),
  ('REFUND_DUE_DT','법정 환급 기한일','Refund Request Statutory Refund Due Date','DATE','Y','','IX (함수 인덱스)',
   '기산일에서 영업일 달력으로 계산한다 (주문 1-8 A). 기산일이 없으면 NULL, 있으면 기한 >= 기산일 (CHECK). 취소 행을 만들기 전에 채워, 계좌를 기다리는 요청도 기한 임박 목록에 나오게 한다 (PYC-144 A).'),
 ]),
 ],
 idx=['IX `IX_PAY_REFUND_REQUEST_ORDER_ID_ADDRESS_CHANGE_ORDER_RECORD_ID` (`ORDER_ID`, `ADDRESS_CHANGE_ORDER_RECORD_ID`) (주문 FK와 처리 기록 복합 FK를 겸함, 주문 OC-260 A로 주문 ID 단일 인덱스·변경 이력 단일 인덱스를 합침), `IX_PAY_REFUND_REQUEST_SOURCE_CLAIM_ID`, `IX_PAY_REFUND_REQUEST_TARGET_PAYMENT_ID` (FK)',
      'UK `UK_PAY_REFUND_REQUEST_REFUND_REQUEST_KEY_VAL` (PYC-138 A)',
      ('UK `UK_PAY_REFUND_REQUEST_SOURCE_SRI_ID_OUT_OF_STOCK_PROCESS_KEY_VAL` (`SOURCE_SHIPMENT_REQUEST_ITEM_ID`, `OUT_OF_STOCK_PROCESS_KEY_VAL`) (원래 이름 `UK_PAY_REFUND_REQUEST_SHIPMENT_REQUEST_ITEM_ID_OUT_OF_STOCK_PROCESS_KEY_VAL`, MY-6 A). '
       '두 컬럼 중 하나라도 NULL인 행(클레임·주문 변경 근거)은 MySQL이 중복으로 보지 않아 결품 환불 행에만 걸린다. 같은 출고 요청 상품의 다른 결품 통지는 받고, 같은 통지는 막는다 (PYC-157 A, PYC-103 B의 단독 UK를 바꿈). '
       '환불 요청은 배송 결품 확정·재고 해제·주문 취소 수량 증가와 같은 트랜잭션에서 저장하므로, 같은 결품 통지가 다시 오면 재고 해제 요청 키 UK 위반으로 함께 롤백되어 새 요청이 생기지 않는다. 이 UK는 그 밖의 경로로 두 번 만드는 것을 막는다 (주문 OC-248 A)'),
      'IX `IX_PAY_REFUND_REQUEST_NEXT_PROCESS_AT` (함수 인덱스: `NEXT_PROCESS_AT`이 있는 행만). 처리기는 이 값이 지난 행을 잠그고 선점 기한으로 미룬다 (PYC-142 A, 상태 기준 처리 대상 인덱스를 바꿈)',
      'IX `IX_PAY_REFUND_REQUEST_HOLD_REASON_CD` (함수 인덱스: 보류 행만, 사유별 운영 목록, PYC-141 A), `IX_PAY_REFUND_REQUEST_REFUND_DUE_DT` (함수 인덱스: 완료·실패가 아닌 행만, 기한 임박 감시, PYC-144 A)',
      'IX 예외 수동 처리 (함수 인덱스: 상태 `PARTIALLY_FAILED`인 행만)'],
 check=['근거는 `SOURCE_CLAIM_ID`, `ADDRESS_CHANGE_ORDER_RECORD_ID`, `PAYMENT_REFUND_REASON_CD` 중 정확히 하나 (1-3 A, 선행 6)',
        '사유 결품 환불 ⇔ 근거 출고 요청 상품과 결품 처리 키 있음 (PYC-158 A): `(PAYMENT_REFUND_REASON_CD IS NOT NULL AND PAYMENT_REFUND_REASON_CD = \'OUT_OF_STOCK_REFUND\' AND SOURCE_SHIPMENT_REQUEST_ITEM_ID IS NOT NULL AND OUT_OF_STOCK_PROCESS_KEY_VAL IS NOT NULL) '
        'OR (SOURCE_SHIPMENT_REQUEST_ITEM_ID IS NULL AND OUT_OF_STOCK_PROCESS_KEY_VAL IS NULL AND (PAYMENT_REFUND_REASON_CD IS NULL OR PAYMENT_REFUND_REASON_CD <> \'OUT_OF_STOCK_REFUND\'))`. 결품 처리 키도 함께 비어야 한다. 사유가 NULL(클레임·주문 변경 근거)이면 출고 요청 상품도 NULL이어야 통과한다 (PYC-103 B)',
        '`PAYMENT_REFUND_AMT + POINT_RESTORE_AMT + DEPOSIT_RESTORE_AMT = REFUND_TOTAL_AMT` (5-3 A)',
        '원결제 환불 지시 금액 > 0 ⇔ 대상 결제 있음: `(PAYMENT_REFUND_AMT > 0 AND TARGET_PAYMENT_ID IS NOT NULL) OR (PAYMENT_REFUND_AMT = 0 AND TARGET_PAYMENT_ID IS NULL)`. 금액은 NOT NULL이라 NULL 비교가 없다 (PYC-139 A)',
        '완료 누계는 0 이상 각 지시 금액 이하: `PAYMENT_REFUND_COMPLETED_AMT BETWEEN 0 AND PAYMENT_REFUND_AMT AND POINT_RESTORE_COMPLETED_AMT BETWEEN 0 AND POINT_RESTORE_AMT AND DEPOSIT_RESTORE_COMPLETED_AMT BETWEEN 0 AND DEPOSIT_RESTORE_AMT` (모두 NOT NULL, PYC-143 A)',
        '완료 ⇔ 세 수단 모두 지시 = 완료: `(REFUND_REQUEST_STATUS_CD = \'COMPLETED\' AND COMPLETED_AT IS NOT NULL AND PAYMENT_REFUND_COMPLETED_AMT = PAYMENT_REFUND_AMT AND POINT_RESTORE_COMPLETED_AMT = POINT_RESTORE_AMT AND DEPOSIT_RESTORE_COMPLETED_AMT = DEPOSIT_RESTORE_AMT) '
        'OR (REFUND_REQUEST_STATUS_CD <> \'COMPLETED\' AND COMPLETED_AT IS NULL AND PAYMENT_REFUND_COMPLETED_AMT + POINT_RESTORE_COMPLETED_AMT + DEPOSIT_RESTORE_COMPLETED_AMT < REFUND_TOTAL_AMT)`. '
        '세 누계가 다 차면 같은 문장에서 완료로 바꾼다. 원천과 누계가 어긋나면 누계를 원천 기준으로 고친다. 고친 누계가 세 수단 모두 지시 금액과 같으면 같은 UPDATE에서 완료 상태·완료 일시를 넣고 보류 사유·보류 시작 일시·다음 처리 예정 일시를 비우며 상태 변경 일시를 고친다(보류·다음 처리 CHECK와 함께 지킴, PYC-162 A, PYC-168 A). 잔액이 남으면 누계만 고치고 보류(금액 대사 필요)로 둔다 (PYC-143 A, 1-3 A의 "완료이면 완료 일시" CHECK를 넓힘)',
        '실패이면 완료 누계 3개가 모두 0 (PYC-140 A)',
        '보류 ⇔ 보류 사유와 보류 시작 일시가 모두 있음: `(REFUND_REQUEST_STATUS_CD = \'ON_HOLD\' AND REFUND_HOLD_REASON_CD IS NOT NULL AND REFUND_HOLD_STARTED_AT IS NOT NULL) OR (REFUND_REQUEST_STATUS_CD <> \'ON_HOLD\' AND REFUND_HOLD_REASON_CD IS NULL AND REFUND_HOLD_STARTED_AT IS NULL)` (PYC-141 A)',
        '다음 처리 예정 일시: 상태 `REQUESTED`이면 NOT NULL, `ON_HOLD`·`COMPLETED`·`FAILED`·`PARTIALLY_FAILED`이면 NULL, `PROCESSING`은 둘 다 허용 (취소 행 결과를 기다리는 중이면 NULL) (PYC-142 A)',
        '환급 기한: `REFUND_DUE_DT IS NULL OR (REFUND_BASE_DT IS NOT NULL AND REFUND_DUE_DT >= REFUND_BASE_DT)`. 기한이 NULL이면 통과, 기한이 있는데 기산일이 NULL이면 막는다 (PYC-144 A)'])

table(t='PAY_PAYMENT_REFUND', ko='결제 환불 (PG 취소·계좌 송금·예치금 적립·차지백)', en='Payment Cancellation',
 desc='결제 1건의 취소·환불 1회당 1행. PG 취소뿐 아니라 계좌 송금, 예치금 적립, PG 관리자 화면 취소 들여오기, 차지백 인용도 같은 행으로 남긴다.',
 basis='5-1 B~5-10 A, 3-3 A, 3-8 A, 4-4 A, 6-4 A, 6-7 A, 6-8 A, 8-3 B, 8-6 A, 9-3 A, 10-1 A, 12-3 A',
 pk='대리 PK `AUTO_INCREMENT`', cache='-',
 delete='삭제하지 않음 (거래). 주문 10년 삭제 배치와 결제 만료 주문 삭제가 자식부터 함께 지운다 (PYC-151 A). 지우기 전 취소번호를 `SYS_RETIRED_KEY`로 옮긴다 (5-9 A)',
 part='없음 (PYC-151 A, 11-1 A 변경). MySQL에는 참조 파티션이 없고 파티션 테이블은 FK를 걸 수도 받을 수도 없어, 결제 거래 테이블 10개는 파티션 없이 FK를 지킨다 (MY-7 A, 주문 OC-254 A와 같음)', keep=KEEP5, pii=True,
 cols=[
 ('식별', [
  ('PAYMENT_REFUND_ID','결제 환불 ID','Payment Cancellation Unique Identifier',ID,'N','','PK',''),
  fk('PAYMENT_ID','환불 대상 결제 ID','Canceled Payment Identifier','PAY_PAYMENT','N','UK1','처음에는 참조 파티션 키였고, PYC-151 A로 파티션을 없앤 뒤에는 FK만 남는다.'),
  ('REFUND_SN','환불 순번','Cancellation Sequence within Payment','INT','N','','UK1, CK (1~999)',''),
  fk('REFUND_REQUEST_ID','환불 요청 ID','Refund Request Identifier','PAY_REFUND_REQUEST','N','IX','이 취소를 만든 환불 요청 (1-3 A). 자동 취소도 결제 사유 환불 요청을 만든다.'),
  ('PAYMENT_REFUND_REQUEST_KEY_VAL','결제 환불 요청 중복 방지 키','Cancellation Request Idempotency Key','VARCHAR(64)','N','','UK','화면·호출 쪽 중복 요청을 막는다. PG 요청 중복은 취소번호가 막는다 (5-1 B, 5-9 A).'),
  ('CANCEL_NO','취소번호','Cancellation Number (Business Key Sent to PG)','VARCHAR(23)','N','','UK','결제번호 + `-C` + 순번 3자리. 응답이 없으면 같은 번호로 조회한 뒤 재시도한다 (5-9 A).'),
 ]),
 ('원인', [
  cd('REFUND_EXECUTION_REASON_CD','환불 실행 사유 코드','Payment Cancellation Reason Code',desc='클레임 환불·주문 변경 차액의 근거(클레임, 주문 처리 기록)는 이 행이 가리키는 환불 요청 `REFUND_REQUEST_ID`에만 둔다. 이 행에는 차지백만 원인 FK로 둔다 (5-2 A, PYC-182 A).',n=30),
  ('MANUAL_REFUND_MEMO_CN','관리자 수동 환불 사유','Manual Cancellation Memo','VARCHAR(334)','Y','','','사유가 운영자 조정이거나 FDS 검토 뒤 취소이면 필수 (5-2 A, PYC-183 A).'),
  fk('SOURCE_CHARGEBACK_ID','원인 차지백 ID','Cancellation Source Chargeback Identifier','PAY_CHARGEBACK','Y','','차지백 인용 (9-3 A). 차지백 회수는 환불 요청 없이도 생기는 원인이라 취소 행에 남긴다 (PYC-182 A).'),
 ]),
 ('처리 상태', [
  cd('PAYMENT_REFUND_PROCESS_STATUS_CD','결제 환불 처리 상태 코드','Cancellation Process Status Code',desc='5-9 A.'),
  ('REQUESTED_AT','환불 실행 요청 일시','Cancellation Requested At',TS,'N','CURRENT_TIMESTAMP(6)','',''),
  ('COMPLETED_AT','환불 완료 일시','Cancellation Completed At',TS,'Y','','','PG·은행이 취소(송금)를 완료로 응답한 시각. 법정 환급 기한 판정은 이 값이 아니라 결제 취소 상세의 환급 이행 일시를 쓴다 (5-8 A, PYC-222 B).'),
  ('FAILED_AT','환불 실패 일시','Cancellation Failed At',TS,'Y','','',''),
  ('RETRY_CNT','환불 재시도 횟수','Cancellation Retry Count','INT','N','0','CK (>= 0)','정책값 `PAYMENT_POLICY.PG_CANCEL_RETRY_MAX` 횟수를 넘으면 예외 수동 처리 (5-9 A).'),
  ('NEXT_RETRY_AT','다음 재시도 예정 일시','Next Retry Scheduled At',TS,'Y','','',''),
  ('INQUIRY_CNT','PG 취소 조회 횟수','PG Cancellation Inquiry Count','INT','N','0','CK (>= 0)','응답이 없을 때 같은 취소번호로 PG 취소 내역을 조회한다 (5-9 A).'),
  ('NEXT_INQUIRY_AT','다음 PG 취소 조회 예정 일시','Next Inquiry Scheduled At',TS,'Y','','','모든 취소 전송(처음 요청, 자동 재시도, 운영자 재전송)은 PG를 부르기 전 커밋하는 트랜잭션에서 지금 + 정책값 `PAYMENT_POLICY.PG_CANCEL_RESPONSE_WAIT`(응답 대기 한도)으로 채우고, 결과를 반영하면 비운다. PG를 부르기 전에 서버가 멈춘 행도 기한이 지나면 조회 배치가 같은 취소번호로 먼저 조회한다(처리됐으면 완료, 거래 없음이면 같은 번호로 다시 요청, PYC-172 A, 5-9 A).'),
  ('LAST_INQUIRY_AT','마지막 PG 취소 조회 일시','Last Inquiry At',TS,'Y','','',''),
  yn('MANUAL_CHECK_REQUIRED_YN','예외 수동 처리 필요 여부','Cancellation Exception Manual Handling Required Flag','N','예외 = 재시도로 끝내지 못했거나 기한 안에 이행하기 어려운 취소·환불 (PYC-59 A). 켜는 경로는 사유 코드의 값 목록 (4-4 A, 5-9 A). 처리가 끝나도 Y로 남긴다 (PYC-20 A).'),
  cd('REFUND_MANUAL_CHECK_REASON_CD','환불 예외 수동 처리 사유 코드','Cancellation Exception Manual Handling Reason Code','Y','처리 필요가 Y일 때만, 그때 NOT NULL (PYC-20 A). 결제 행과 값 목록이 달라 이름을 나눴다 (코드 그룹 이름 = 컬럼 이름).',30),
  ('MANUAL_CHECK_RESOLVED_AT','예외 수동 처리 완료 일시','Cancellation Exception Manual Handling Resolved At',TS,'Y','','','PYC-20 A. 운영자가 같은 취소번호로 재전송하면 재전송 선점 트랜잭션에서 채운다(처리자 = 재전송한 운영자). 다시 명확한 실패가 나면 완료 일시·처리자를 비우고 사유를 새로 넣어 예외를 다시 연다(앞 처리는 관리자 작업 로그, PYC-171 A). 이 값이 비어 있는 예외 행만 환불 요청을 보류시키고, 채우는 트랜잭션에서 그 환불 요청을 다시 판정한다 (PYC-170 A).'),
  fk('MANUAL_CHECK_RESOLVED_BY_ADMIN_USER_ID','예외 수동 처리 관리자 ID','Cancellation Exception Manual Handling Resolver Administrator Identifier','SYS_ADMIN_USER','Y','','완료 일시와 함께 채운다 (PYC-20 A).'),
  ('PG_CANCEL_TRANSACTION_NO','PG 취소 거래번호','PG Cancellation Transaction Number','VARCHAR(100)','Y','','',''),
  ('PG_RESULT_CODE_RAW_VAL','PG 원래 결과 코드','PG Result Code (Raw)','VARCHAR(50)','Y','','',''),
  ('PG_RESULT_MESSAGE_CN','PG 결과 메시지','PG Result Message','VARCHAR(334)','Y','','',''),
  cd('CANCEL_TIME_CARD_ACQUIRE_STATUS_CD','취소 시점 카드 매입 상태 코드','Card Acquisition Status at Cancellation Code','Y','카드 결제의 PG 취소일 때만. 취소 직전 PG 조회나 취소 응답에서 받은 값 (PYC-9 A). 매입 전 취소는 승인 취소라 바로 사라지고, 매입 뒤 취소는 카드사 환불이라 며칠 걸린다는 고객 안내에 쓴다. 한 번 쓰고 바꾸지 않는다.'),
 ]),
 ('금액', [
  amt('REFUND_AMT','결제 환불 금액','Cancellation or Refund Amount',ck='CK (> 0)',d='',desc='결제 행의 취소 가능 잔액 안에서만 (2-7 A).'),
  cd('REFUND_METHOD_CD','환불 방법 코드','Refund Method Code',desc='PG 취소면 결제 행 PG 취소 누계에, 나머지는 PG 밖 환불 누계에 더한다 (5-4 A, 9-3 A).'),
  amt('CARD_ISSUER_INSTANT_DISCOUNT_CANCEL_AMT','카드사 부담 즉시 할인 취소 금액','Card Issuer-Funded Instant Discount Cancellation Amount',desc='이번 취소로 되돌아간 카드사 즉시 할인. PG·카드사 부분 취소 규칙의 결과를 받은 값 (토스 `cancels[].cardDiscountAmount`, 10-1 A, PYC-11 A).'),
  amt('EASY_PAY_PROVIDER_INSTANT_DISCOUNT_CANCEL_AMT','간편결제사 부담 즉시 할인 취소 금액','Easy Pay Provider-Funded Instant Discount Cancellation Amount',desc='토스 `cancels[].easyPayDiscountAmount` (PYC-11 A).'),
  amt('PG_INSTANT_DISCOUNT_CANCEL_AMT','PG 부담 즉시 할인 취소 금액','PG-Funded Instant Discount Cancellation Amount',desc='토스 `cancels[].transferDiscountAmount` 등 PG 부담 할인 (PYC-15 A).'),
  amt('CASH_RECEIPT_TARGET_CANCEL_AMT','현금영수증 대상 취소 금액','Cash Receipt Target Cancellation Amount',desc='6-4 A.'),
  amt('TAXABLE_SUPPLY_AMT','환불 과세 공급가액','Canceled Taxable Supply Amount',desc='마지막 취소가 남은 값을 모두 가져간다 (6-8 A).'),
  amt('VAT_AMT','환불 부가가치세 금액','Canceled Value-Added Tax Amount'),
  amt('TAX_EXEMPT_AMT','환불 면세 금액','Canceled Tax-Free Amount'),
  amt('REFUND_DEDUCTION_AMT','환불 차감 금액','Refund Deduction Amount',desc='교환 배송비·도서산간 비용·적립금 회수 부족분처럼 이 취소에서 뺀 금액의 합계 (5-10 A, 12-3 A). '
   '클레임의 사유별 차감액(반품 배송비, 사은품 미반환, 적립금 회수 부족)과 수단별 차감의 원본은 클레임 정산 상세 `CLM_CLAIM_SETTLEMENT`다 (클레임 CL-19~CL-21 A, PYC-202 A).'),
  cd('REFUND_DEDUCTION_REASON_CD','환불 차감 사유 코드','Refund Deduction Reason Code','Y','차감이 있을 때만. 사유가 둘 이상이면 `MULTIPLE`이고 내역은 클레임 정산 상세 (PYC-202 A).',30),
 ]),
 ('환불 계좌·예치금', [
  cd('REFUND_BANK_CD','환불 계좌 은행 코드','Refund Account Bank Code','Y','계좌 송금일 때만 (5-6 A). `SYS_CODE` 은행 그룹 재사용.',ck=''),
  ('REFUND_ACCOUNT_NUMBER_ENC','환불 계좌번호 암호문','Refund Account Number Ciphertext','VARBINARY(59)','Y','','','회원과 같은 길이 (8-3 B). 파기 대상.'),
  ('MASKED_REFUND_ACCOUNT_NO','마스킹 환불 계좌번호','Masked Refund Account Number','VARCHAR(30)','Y','','','파기 대상.'),
  ('REFUND_ACCOUNT_HOLDER_NM','환불 계좌 예금주명','Refund Account Holder Name','VARCHAR(50)','Y','','','평문 + 저장 암호화 (C-72). 파기 대상.'),
  cd('ACCOUNT_HOLDER_VERIFICATION_RESULT_CD','예금주 조회 결과 코드','Account Holder Verification Result Code','Y','송금 전 예금주 조회 결과 (5-6 A).'),
  ('ACCOUNT_HOLDER_VERIFIED_AT','예금주 조회 일시','Account Holder Verified At',TS,'Y','','','송금 전 예금주 조회 (5-6 A).'),
  ('TRANSFER_REFERENCE_NO','이체 참조 번호','Transfer Reference Number','VARCHAR(50)','Y','','UK','계좌 송금 환불일 때만. 은행을 부르기 전에 우리가 매겨 저장하고 커밋한 번호다. 결과를 모르면 이 번호로 조회하고, 은행에 없을 때만 같은 번호로 다시 보낸다 (PYC-213 A). 예치금 출금 요청과 같은 이름·모양이고, 정산이 이 번호로 회사 계좌 거래와 맞춘다 (정산 WC-37 B). 2차부터 쓴다 (PYC-212 A, PYC-228 A).'),
  ('TRANSFER_STARTED_AT','이체 시작 일시','Transfer Started At',TS,'Y','','','번호를 매겨 이체를 시작한 시각. 이체 참조 번호와 함께 채운다 (CHECK). 2차부터 쓴다 (PYC-212 A, PYC-228 A).'),
  ('TRANSFER_FAILURE_REASON_CN','송금 실패 사유','Bank Transfer Failure Reason','VARCHAR(167)','Y','','','실패하면 이 행을 실패로 두고 새 계좌로 새 취소 행을 만든다 (5-6 A).'),
  ('DEPOSIT_CREDIT_CONSENTED_AT','예치금 환불 동의 일시','Deposit Credit Consent At',TS,'Y','','','환불 방법이 예치금이면 NOT NULL (5-5 A, 4-4 A).'),
 ]),
 ('환불 기한', [
  ('REFUND_BASE_DT','환급 기산일','Refund Base Date','DATE','Y','','','법정 3영업일의 기산일 (5-8 A, 전자상거래법 18조). 취소 행을 만들 때 환불 요청의 환급 기산 일자를 복사한다 (PYC-144 A).'),
  ('REFUND_DUE_DT','법정 환급 기한일','Statutory Refund Due Date','DATE','Y','','','영업일 달력으로 계산 (주문 1-8 A). 취소 행을 만들 때 환불 요청의 기한을 복사한다 (PYC-144 A).'),
  ('REFUND_FULFILLED_AT','환급 이행 일시','Refund Fulfilled At (Deadline Basis)',TS,'Y','','','PG 취소면 취소 요청 일시, 계좌 송금·예치금 적립이면 완료 일시. 법정 환급 기한 판정과 지연 일수의 기준이라 PG 취소에서는 취소 완료 일시보다 이를 수 있다 (예: 10:00 요청, 10:01 완료면 10:00) (5-8 A, PYC-222 B).'),
  ('REFUND_DELAY_DAY_CNT','환급 지연 일수','Refund Delay Days Count','INT','Y','','CK (>= 0)','이행할 때 기록. 지연배상금은 클레임 도메인이 계산한다 (5-8 A).'),
  yn('CUSTOMER_CAUSED_DELAY_YN','고객 사유 지연 여부','Customer-Caused Delay Flag','N','[확인 필요: 법무, 고객 사유 지연의 범위]'),
  ('PG_CANCEL_RECEIPT_URL','PG 취소 전표 조회 URL','PG Cancellation Receipt Inquiry URL','VARCHAR(500)','Y','','','6-7 A.'),
 ]),
 ],
 idx=['UK `UK_PAY_PAYMENT_REFUND_PAYMENT_ID_REFUND_SN`, `UK_PAY_PAYMENT_REFUND_CANCEL_NO`',
      'UK `UK_PAY_PAYMENT_REFUND_PAYMENT_REFUND_REQUEST_KEY_VAL` (5-1 B)',
      'IX `IX_PAY_PAYMENT_REFUND_NEXT_INQUIRY_AT` (함수 인덱스: `NEXT_INQUIRY_AT`이 있는 행만), `IX_PAY_PAYMENT_REFUND_NEXT_RETRY_AT` (함수 인덱스: 상태 `REQUESTED`·`UNKNOWN`·`FAILED`이고 예외 수동 처리이 아닌 행만, 5-9 A), `IX_PAY_PAYMENT_CANCEL_REFUND_DUE_DT` (함수 인덱스: 이행 전 행만, 5-8 A)',
      'IX `IX_PAY_PAYMENT_REFUND_SOURCE_CHARGEBACK_ID` (FK), `IX_PAY_PAYMENT_REFUND_PII_RETENTION_END_DT`',
      'IX `IX_PAY_PAYMENT_CANCEL_MANUAL_CHECK_OPEN` (함수 인덱스: 처리 필요 Y이고 완료 전인 행만 `CREATED_AT`), `IX_PAY_PAYMENT_CANCEL_MANUAL_CHECK_RESOLVER_ADMIN_USER_ID` (FK) (PYC-20 A)'],
 check=['`TAXABLE_SUPPLY_AMT + VAT_AMT + TAX_EXEMPT_AMT = REFUND_AMT` (6-8 A, PYC-68 A)', '`SOURCE_CHARGEBACK_ID` NOT NULL ⇔ 사유 `CHARGEBACK` (5-2 A, 9-3 A, PYC-182 A)',
        '`REFUND_METHOD_CD` = `CHARGEBACK` ⇔ 사유 `CHARGEBACK` (9-3 A)',
        '`REFUND_METHOD_CD` = `BANK_TRANSFER`이면 환불 계좌 컬럼 NOT NULL(파기 전). `DEPOSIT_CREDIT`이면 `DEPOSIT_CREDIT_CONSENTED_AT` NOT NULL (5-5 A, 5-6 A)',
        '`PAYMENT_REFUND_PROCESS_STATUS_CD` = `COMPLETED`이면 `COMPLETED_AT` NOT NULL. 환불 방법이 `BANK_TRANSFER`이고 완료면 `ACCOUNT_HOLDER_VERIFICATION_RESULT_CD` = `MATCHED` (5-6 A)',
        '사유 `MANUAL_ADJUSTMENT`·`FDS_REVIEW_CANCEL`이면 `MANUAL_REFUND_MEMO_CN` NOT NULL (5-2 A, PYC-183 A)',
        '사유와 환불 요청 근거가 맞아야 한다: `CLAIM_REFUND` ⇔ 요청 `CLAIM_ID`, `ORDER_CHANGE_ADJUSTMENT` ⇔ 요청 `ADDRESS_CHANGE_ORDER_RECORD_ID`, 나머지는 요청 사유가 같은 이름(결품 취소 → `OUT_OF_STOCK_REFUND`, FDS 검토 뒤 취소 → `MANUAL_ADJUSTMENT`). 테이블이 달라 애플리케이션 검사 + 매일 검증 배치 (PYC-182 A)',
        '`REFUND_DEDUCTION_AMT` > 0 ⇔ `REFUND_DEDUCTION_REASON_CD` NOT NULL',
        '`MANUAL_CHECK_REQUIRED_YN` = Y ⇔ `REFUND_MANUAL_CHECK_REASON_CD` NOT NULL. `MANUAL_CHECK_RESOLVED_AT` NOT NULL ⇔ `MANUAL_CHECK_RESOLVED_BY_ADMIN_USER_ID` NOT NULL이고, 완료 일시가 있으면 처리 필요 Y (PYC-20 A)'])

# =========================================================== 2. 적립금·예치금
table(t='PAY_POINT_LEDGER', ko='적립금 원장 (적립 행 = 적립 건)', en='Point Ledger',
 desc='적립금 증감 1건당 1행. 적립 행이 곧 적립 건이고 남은 금액과 유효기한을 가진다. 잔액 컬럼은 두지 않고 남은 금액 합계로 계산한다 (12-5 C). 차감 행은 어느 적립 건에서 뺐는지를 차감 내역 JSON에 담는다 (PYC-94 C).',
 basis='선행 15, 1-2 A, 7-4 A, 12-1 A, 12-3 A, 12-4 A(질문 2), 12-5 C, 주문 1-4 A·6-8 A·OC-26 A, 컬럼 검토 PYC-94 C',
 pk='대리 PK `AUTO_INCREMENT`', cache='-',
 delete='삭제하지 않음 (원장). 남은 금액 0이고 마지막 변동 뒤 정책값 `PAYMENT_POLICY.LEDGER_RETENTION` 5년이 지난 건을 나눠서 DELETE. 사용 행은 차감 내역의 건이 모두 지워질 때 함께 지운다 (12-4 A, PYC-94 C) [제안]',
 part='없음 (행별 기한, 12-4 A)', keep='마지막 변동 + 5년 (정책값 `PAYMENT_POLICY.LEDGER_RETENTION`). 개인정보 없음',
 cols=[
 ('식별', [
  ('POINT_LEDGER_ID','적립금 원장 고유 식별 번호','Point Ledger Unique Identifier',ID,'N','','PK',''),
  fk('MEMBER_ID','적립금 소유 회원 식별 번호','Point Owner Member Identifier','MBR_MEMBER','N','IX',''),
 ]),
 ('거래', [
  cd('POINT_TRANSACTION_TYPE_CD','적립금 거래 유형 코드','Point Transaction Type Code',desc='유형별 부호를 CHECK로 검사한다 (12-1 A, 12-3 A).',n=30),
  cd('POINT_LEDGER_STATUS_CD','적립금 원장 상태 코드','Point Ledger Status Code',desc='예정·확정·취소 (선행 15).'),
  amt('POINT_AMT','적립금 증감 금액 (부호 있음)','Signed Point Amount',ck='CK (유형별 부호)',d='',desc='적립·복원은 +, 사용·소멸·회수는 −.'),
  cd('POINT_KIND_CD','적립금 종류 코드','Point Kind Code','Y','구매 적립(자기적립마일리지) / 기타. 적립 행은 NOT NULL, 차감 행은 차감 내역 JSON의 적립 건으로 안다 (주문 OC-26 A).'),
  cd('POINT_ACCRUAL_REASON_CD','적립 사유 코드','Point Accrual Reason Code','Y','적립 행만. 이벤트 적립(프로모션 이벤트 적립 정책, 계기는 구매 확정·리뷰·포토 리뷰·가입)은 `EVENT`이고 근거 할인 정책 `PROMOTION_ID`가 필수 (프로모션 PM-26 A, PYC-203 A). 일회성 행사 지급은 운영자 지급 `ADMIN_GRANT` (배치 BT-43 A).',30),
  ('TRANSACTION_DESC','고객 표시 거래 내용','Customer-Facing Transaction Description','VARCHAR(200)','Y','','','적립금 내역 화면 문구.'),
 ]),
 ('적립 건', [
  ('EXPIRES_DT','유효기한 일자','Expiration Date','DATE','Y','','','적립 행만 NOT NULL. 이 날까지 쓸 수 있다 (12-5 C: 조회 조건 `EXPIRES_DT >= 오늘`).'),
  amt('REMAINING_AMT','적립 건 남은 금액','Accrual Remaining Amount',null='Y',d='',ck='CK (0 ~ POINT_AMT)',desc='적립 행만. 차감·복원 때 같은 트랜잭션에서 바꾼다 (12-1 A). 매일 대사로 검증 (7-4 A).'),
  fk('RESTORED_FROM_POINT_LEDGER_ID','유예 복원 원래 적립 건 식별 번호','Restored-From Accrual Ledger Identifier','PAY_POINT_LEDGER','Y','','기한이 지난 건을 유예 기한으로 다시 준 행(`RESTORE_REISSUE`)만. 종류를 따라간다 (12-3 A). 이 행의 금액은 원래 사용 행 차감 내역의 복원 금액에 넣지 않고, 대사는 이 컬럼과 `REFUND_REQUEST_ID`로 복원 지시 금액에 더한다 (PYC-164 A).'),
  fk('ORIGINAL_POINT_LEDGER_ID','취소·회수 대상 원장 식별 번호','Original Ledger Identifier for Cancellation','PAY_POINT_LEDGER','Y','','적립 취소·회수 행이 가리키는 적립 행.'),
  ('CONFIRMED_AT','확정 일시','Confirmed At',TS,'Y','','','예정 적립이 구매 확정으로 확정된 일시 (주문 6-8 A).'),
  ('CANCELED_AT','취소 일시','Canceled At',TS,'Y','','',''),
 ]),
 ('차감 내역', [
  ('POINT_DEDUCTION_JSON','적립금 차감 내역 (적립 건별)','Point Deduction Detail by Accrual','JSON','Y','','CK (차감 행만 NOT NULL)',
   '사용·소멸·확정 적립 회수·이동 보냄 행이 어느 적립 건에서 얼마를 뺐는지. 항목 = 적립 건 원장 ID, 차감 금액, 복원 금액 '
   '(`[{"accrualLedgerId": 101, "deductedAmt": 2000, "restoredAmt": 0}]`, 키 이름은 제안). 복원 금액은 원래 적립 건에 되돌린 금액만 센다. 유예 기한을 준 새 적립 행으로 준 금액은 넣지 않는다 (PYC-164 A). 차감 기록 테이블 대신 둔다 (PYC-94 C, 12-1 A 변경). '
   '반품 복원은 해당 항목의 복원 금액을 늘리고 원래 적립 건의 남은 금액을 같은 트랜잭션에서 늘린다 (12-3 A). '
   '건 ID가 같은 회원의 적립 행인지, 차감 금액 > 0, 0 ≤ 복원 ≤ 차감, 차감 합 = −`POINT_AMT`는 애플리케이션 검사 + 매일 대사 (7-4 A, PYC-94 재확인 A).'),
 ]),
 ('원인', [
  ref('ORDER_ID','관련 주문 식별 번호','Related Order Identifier',desc='원장은 마지막 변동 + 5년, 주문은 10년으로 지우는 시점이 달라, FK를 걸면 오래 남은 원장 행이 주문 10년 삭제를 막는다. 그래서 FK를 걸지 않는다 (PYC-154 A, 처음 이유는 11-1 A 주문 파티션 제거).'),
  ref('ORDER_ITEM_ID','관련 주문 상품 식별 번호','Related Order Item Identifier',desc='상품별 적립·사용 배분과 맞춘다 (7-4 A).'),
  ref('CLAIM_ID','관련 클레임 식별 번호','Related Claim Identifier',desc='반품 복원·회수 (12-3 A). FK 없음.'),
  ref('REFUND_REQUEST_ID','복원 원인 환불 요청 식별 번호','Restoration Source Refund Request Identifier',desc='환불로 복원·회수한 행 (1-3 A). 원장은 주문과 지우는 시점이 달라 FK를 걸면 주문 10년 삭제가 막히므로 FK 없음 (PYC-154 A, 11-1 A).'),
  fk('PROMOTION_ID','근거 할인 정책 식별 번호','Source Discount Policy Identifier','PRM_DISCOUNT_POLICY','Y','IX',
     '이벤트 적립(`POINT_ACCRUAL_REASON_CD` = `EVENT`) 행이 어느 이벤트 적립 정책에서 나왔는지. 이벤트별 적립금 합계·예산 집계(프로모션 PM-36 B)에 쓴다. 이름은 주문 쪽 프로모션 칸과 같음(주문 OC-343 A). '
     '정책은 가리키는 행이 없어진 뒤 1년이 지나야 지우므로(프로모션 PM-40 A) 원장 행이 남아 있는 동안 정책도 남는다. 부모·자식 모두 2차 (프로모션 PM-26 A, PYC-203 A).'),
 ]),
 ],
 idx=['IX `IX_PAY_POINT_LEDGER_MEMBER_ID_EXPIRES_DT` (함수 인덱스: 확정이고 남은 금액 > 0인 적립 행만, 차감·소멸·잔액 계산, 12-1 A, 12-5 C)',
      'IX `IX_PAY_POINT_LEDGER_MEMBER_ID` (FK, 내역 조회 `MEMBER_ID, CREATED_AT`), `IX_PAY_POINT_LEDGER_ORDER_ID`, `IX_PAY_POINT_LEDGER_ORDER_ITEM_ID`, `IX_PAY_POINT_LEDGER_CLAIM_ID`',
      'IX `IX_PAY_POINT_LEDGER_PROMOTION_ID` (`PROMOTION_ID`) (FK, 이벤트별 적립금 합계, PYC-203 A)',
      'IX 삭제 대상 (함수 인덱스: 남은 금액 0인 적립 행만 `UPDATED_AT`, 12-4 A)',
      'IX `IX_PAY_POINT_LEDGER_DEDUCTION_ACCRUAL` 멀티밸류 (`POINT_DEDUCTION_JSON`의 `accrualLedgerId`): 이 적립 건을 차감한 행 찾기 (반품 복원, 건별 대사, 삭제 대상, PYC-94 C, MySQL 다중값 인덱스 `((CAST(POINT_DEDUCTION_JSON->\'$[*].accrualLedgerId\' AS UNSIGNED ARRAY)))`) [제안]'],
 check=['적립 행(`ACCRUAL`, `RESTORE_REISSUE`, `MOVE_IN`)만 `REMAINING_AMT`, `EXPIRES_DT`, `POINT_KIND_CD` NOT NULL. 나머지는 NULL',
        '`POINT_ACCRUAL_REASON_CD` IN (`CLAIM_COMPENSATION`, `DAMAGE_COMPENSATION`)이면 `CLAIM_ID` NOT NULL (사유가 NULL이면 통과, PYC-199 A)',
        '`POINT_ACCRUAL_REASON_CD` = `EVENT`이면 `PROMOTION_ID` NOT NULL, 다른 사유이면 `PROMOTION_ID` NULL (사유가 NULL인 차감 행은 `PROMOTION_ID` NULL만 통과, PYC-203 A)',
        '유형별 부호: 적립·복원·이동 받음 > 0, 사용·소멸·적립 취소·회수·이동 보냄 < 0. 조정은 0이 아님',
        '`POINT_DEDUCTION_JSON` NOT NULL ⇔ 유형이 `USE`, `EXPIRATION`, `ACCRUAL_CLAWBACK`, `MOVE_OUT` (PYC-94 C. 회수·이동 보냄과 음수 조정의 포함 여부는 [제안])'])

table(t='PAY_DEPOSIT_LEDGER', ko='예치금 원장 (입금 행 = 입금 건)', en='Deposit Ledger',
 desc='예치금 증감 1건당 1행. 입금 행이 곧 입금 건이고 출처와 남은 금액을 가진다. 출금은 현금성 입금 건에서만, 사용은 카드성부터 차감한다 (12-2 A). 차감 행은 어느 입금 건에서 뺐는지를 차감 내역 JSON에 담는다 (PYC-94 C).',
 basis='선행 15, 1-2 A, 4-4 A, 5-5 A, 5-7 A, 7-4 A, 12-2 A, 12-4 A, 12-5 C, 컬럼 검토 PYC-94 C',
 pk='대리 PK `AUTO_INCREMENT`', cache='-',
 delete='삭제하지 않음 (원장). 남은 금액 0이고 마지막 변동 뒤 정책값 `PAYMENT_POLICY.LEDGER_RETENTION` 5년이 지난 건만 나눠서 DELETE (12-4 A)',
 part='없음 (예치금은 유효기한이 없음, 12-4 A)', keep='마지막 변동 + 5년 (정책값 `PAYMENT_POLICY.LEDGER_RETENTION`). 개인정보 없음',
 cols=[
 ('식별', [
  ('DEPOSIT_LEDGER_ID','예치금 원장 고유 식별 번호','Deposit Ledger Unique Identifier',ID,'N','','PK',''),
  fk('MEMBER_ID','예치금 소유 회원 식별 번호','Deposit Owner Member Identifier','MBR_MEMBER','N','IX',''),
 ]),
 ('거래', [
  cd('DEPOSIT_TRANSACTION_TYPE_CD','예치금 거래 유형 코드','Deposit Transaction Type Code',desc='예치금은 들어오는 즉시 확정이라 상태 컬럼이 없다 (12-2 A).',n=30),
  amt('DEPOSIT_AMT','예치금 증감 금액 (부호 있음)','Signed Deposit Amount',ck='CK (유형별 부호)',d=''),
  cd('DEPOSIT_CREDIT_REASON_CD','예치금 입금 사유 코드','Deposit Credit Reason Code','Y','입금 행만.',30),
  ('TRANSACTION_DESC','고객 표시 거래 내용','Customer-Facing Transaction Description','VARCHAR(200)','Y','','',''),
 ]),
 ('입금 건', [
  cd('DEPOSIT_SOURCE_TYPE_CD','예치금 입금 출처 유형 코드','Deposit Source Type Code','Y','입금 행만. 입금을 만든 취소 행의 원 결제 수단으로 정한다 (12-2 A). [확인 필요: 법무, 카드성 출금 제한]'),
  amt('REMAINING_AMT','입금 건 남은 금액','Credit Remaining Amount',null='Y',d='',ck='CK (0 ~ DEPOSIT_AMT)',desc='입금 행만.'),
  fk('ORIGINAL_DEPOSIT_LEDGER_ID','취소 대상 원장 식별 번호','Original Ledger Identifier for Cancellation','PAY_DEPOSIT_LEDGER','Y','',''),
 ]),
 ('차감 내역', [
  ('DEPOSIT_DEDUCTION_JSON','예치금 차감 내역 (입금 건별)','Deposit Deduction Detail by Credit','JSON','Y','','CK (차감 행만 NOT NULL)',
   '사용·출금·과다 환불 회수·이동 보냄 행이 어느 입금 건에서 얼마를 뺐는지. 항목 구조는 적립금 원장과 같다(`creditLedgerId`, `deductedAmt`, `restoredAmt`, 키 이름은 제안). '
   '차감 기록 테이블 대신 둔다 (PYC-94 C). 출금 실패·사용 취소는 이 내역을 따라 같은 입금 건으로 되돌린다 (12-4 A). 출금 항목의 건은 현금성 입금 건이어야 한다(애플리케이션 검사, 12-2 A).'),
 ]),
 ('원인', [
  ref('PAYMENT_ID','관련 결제 식별 번호','Related Payment Identifier',desc='원장은 결제와 지우는 시점이 달라 FK를 걸면 주문 10년 삭제·결제 만료 주문 삭제가 막히므로 FK 없음 (PYC-154 A, 처음 이유는 11-1 A 결제 파티션 제거).'),
  ref('PAYMENT_CANCEL_ID','입금 원인 결제 취소 식별 번호','Credit Source Payment Cancellation Identifier',desc='예치금 환불(5-5 A), 과다 환불 회수(5-7 A). FK 없음.'),
  ref('ORDER_ID','관련 주문 식별 번호','Related Order Identifier'),
  ref('ORDER_ITEM_ID','관련 주문 상품 식별 번호','Related Order Item Identifier'),
  ref('CLAIM_ID','관련 클레임 식별 번호','Related Claim Identifier'),
  ref('REFUND_REQUEST_ID','복원 원인 환불 요청 식별 번호','Restoration Source Refund Request Identifier',desc='환불로 복원한 행 (1-3 A). FK 없음 (11-1 A).'),
  fk('DEPOSIT_WITHDRAWAL_REQUEST_ID','관련 출금 요청 식별 번호','Related Withdrawal Request Identifier','PAY_DEPOSIT_WITHDRAWAL_REQUEST','Y','','출금·출금 취소 행만 (12-4 A).'),
 ]),
 ],
 idx=['IX `IX_PAY_DEPOSIT_LEDGER_MEMBER_ID_SOURCE` (함수 인덱스: 남은 금액 > 0인 입금 행만 (`MEMBER_ID`, `DEPOSIT_SOURCE_TYPE_CD`), 12-5 C)',
      'IX `IX_PAY_DEPOSIT_LEDGER_MEMBER_ID` (FK), `IX_PAY_DEPOSIT_LEDGER_PAYMENT_CANCEL_ID`, `IX_PAY_DEPOSIT_LEDGER_ORDER_ID`, `IX_PAY_DEPOSIT_LEDGER_DEPOSIT_WITHDRAWAL_REQUEST_ID` (FK)',
      'IX `IX_PAY_DEPOSIT_LEDGER_DEDUCTION_CREDIT` 멀티밸류 (`DEPOSIT_DEDUCTION_JSON`의 `creditLedgerId`): 이 입금 건을 차감한 행 찾기 (출금 실패 복원, 건별 대사, PYC-94 C, MySQL 다중값 인덱스 `((CAST(DEPOSIT_DEDUCTION_JSON->\'$[*].creditLedgerId\' AS UNSIGNED ARRAY)))`) [제안]'],
 check=['입금 행(`CREDIT`, `MOVE_IN`)만 `REMAINING_AMT`, `DEPOSIT_SOURCE_TYPE_CD`, `DEPOSIT_CREDIT_REASON_CD` NOT NULL',
        '`DEPOSIT_CREDIT_REASON_CD` IN (`DELAY_COMPENSATION`, `CLAIM_COMPENSATION`)이면 `CLAIM_ID` NOT NULL (사유가 NULL이면 통과, PYC-199 A)',
        '`WITHDRAWAL`, `WITHDRAWAL_CANCEL`이면 `DEPOSIT_WITHDRAWAL_REQUEST_ID` NOT NULL', '유형별 부호 (적립금 원장과 같은 방식)',
        '`DEPOSIT_DEDUCTION_JSON` NOT NULL ⇔ 유형이 `USE`, `WITHDRAWAL`, `OVER_REFUND_RECOVERY`, `MOVE_OUT` (PYC-94 C. 회수·이동 보냄의 포함 여부는 [제안])'])

table(t='PAY_DEPOSIT_WITHDRAWAL_REQUEST', ko='예치금 출금 요청', en='Deposit Withdrawal Request',
 desc='예치금을 계좌로 돌려받는 요청 1건당 1행. 요청 순간 원장에서 차감하고, 최종 실패·취소 때만 출금 취소 행으로 되돌린다 (12-4 A). 일시 오류의 재시도와 결과 미확정 조회는 차감을 유지한 채 요청·이체 중 상태에서 한다 (PYC-95 A). 이체는 결제가 실행하고, 회사 계좌 거래와 맞추는 일은 정산이 한다 (PYC-213 A, 정산 WC-52 A).',
 basis='선행 15, 12-2 A, 12-4 A, 8-3 B, 8-6 A, 회원 28-7·43-2 C, 컬럼 검토 PYC-95 A, PYC-213 A, PYC-215 A', pk='대리 PK `AUTO_INCREMENT`', cache='-',
 delete='삭제하지 않음 (거래). 개인정보는 파기 예정일에 NULL, 행은 원장 보관과 같은 기준으로 삭제', part='없음',
 keep='개인정보: 완료일 + 5년 (8-6 A)', pii=True,
 cols=[
 ('식별', [
  ('DEPOSIT_WITHDRAWAL_REQUEST_ID','예치금 출금 요청 고유 식별 번호','Deposit Withdrawal Request Unique Identifier',ID,'N','','PK',''),
  fk('MEMBER_ID','출금 요청 회원 식별 번호','Requesting Member Identifier','MBR_MEMBER','N','IX',''),
  cd('WITHDRAWAL_REQUEST_TYPE_CD','출금 요청 유형 코드','Withdrawal Request Type Code',desc='고객 요청 / 탈퇴 자동 (회원 28-7).',n=30),
 ]),
 ('상태·금액', [
  cd('WITHDRAWAL_STATUS_CD','출금 처리 상태 코드','Withdrawal Status Code'),
  amt('WITHDRAWAL_AMT','출금 금액','Withdrawal Amount',ck='CK (> 0)',d='',desc='현금성 입금 건 남은 금액 합계 안에서만 (12-2 A).'),
  ('REQUESTED_AT','출금 요청 일시','Withdrawal Requested At',TS,'N','CURRENT_TIMESTAMP(6)','',''),
  ('TRANSFER_STARTED_AT','이체 시작 일시','Transfer Started At',TS,'Y','','','번호를 매겨 이체 중으로 바꾼 시각 (PYC-213 A).'),
  ('COMPLETED_AT','출금 완료 일시','Withdrawal Completed At',TS,'Y','','',''),
  ('FAILED_AT','출금 최종 실패 일시','Withdrawal Final Failure At',TS,'Y','','','최종 실패로 끝날 때만 (PYC-95 A).'),
  ('FAILURE_REASON_CN','출금 실패 사유','Withdrawal Failure Reason','VARCHAR(167)','Y','','','마지막 실패 사유. 일시 오류로 재시도할 때도 덮어쓴다 [제안].'),
  ('RETRY_CNT','이체 재시도 횟수','Transfer Retry Count','INT','N','0','CK (>= 0)','일시 오류로 다시 보낸 횟수. 차감을 유지한 채 센다. 정책값 `PAYMENT_POLICY.PAYOUT_TRANSFER_RETRY_MAX` 횟수를 넘거나 계좌 오류처럼 다시 해도 안 되는 실패면 최종 실패 (PYC-95 A).'),
  ('TRANSFER_REFERENCE_NO','이체 참조 번호','Transfer Reference Number','VARCHAR(50)','Y','','UK','은행을 부르기 전에 우리가 매겨 이체 중 상태와 함께 저장하고 커밋한다. 결과를 모르면 이 번호로 조회하고, 은행에 없을 때만 같은 번호로 다시 보낸다 (PYC-213 A). 정산이 이 번호로 회사 계좌 거래와 맞춘다 (정산 WC-37 B). 계좌 송금 환불 번호와 겹치지 않게 앞 글자로 나눈다 [제안].'),
  ('NEXT_INQUIRY_AT','다음 이체 결과 조회 예정 일시','Next Transfer Inquiry Scheduled At',TS,'Y','','','은행을 부르기 전 커밋하는 트랜잭션에서 채우고, 결과를 반영하거나 예외 수동 처리로 넘기면 비운다 (PYC-215 A, 결제 취소 PYC-172 A와 같은 방식).'),
  ('INQUIRY_CNT','이체 결과 조회 횟수','Transfer Inquiry Count','INT','N','0','CK (>= 0)','이체 결과를 몰라 같은 번호로 은행에 조회한 횟수. 정책값 `PAYMENT_POLICY.INQUIRY_MAX`(PG 조회와 같이 씀)를 넘으면 예외 수동 처리로 넘긴다 (PYC-215 A).'),
 ]),
 ('예외 수동 처리', [
  yn('MANUAL_CHECK_REQUIRED_YN','출금 예외 수동 처리 필요 여부','Withdrawal Exception Manual Handling Required Flag','N','이체 결과를 자동으로 알 수 없어 사람이 은행 화면에서 확인해야 하는 출금. 상태는 이체 중, 예치금 차감도 그대로 둔다(실패로 되돌렸다가 실제로 송금됐으면 두 번 주게 되므로). 처리가 끝나도 Y로 남기고 미처리 여부는 완료 일시로 본다 (PYC-215 A).'),
  cd('WITHDRAWAL_MANUAL_CHECK_REASON_CD','출금 예외 수동 처리 사유 코드','Withdrawal Exception Manual Handling Reason Code','Y','처리 필요가 Y일 때만, 그때 NOT NULL (PYC-215 A). 결제·취소의 사유와 값 목록이 달라 이름을 나눴다.',30),
  ('MANUAL_CHECK_RESOLVED_AT','출금 예외 수동 처리 완료 일시','Withdrawal Exception Manual Handling Resolved At',TS,'Y','','','사람이 은행 화면에서 확인한 결과를 반영한 시각. 송금됐으면 완료로, 안 됐으면 최종 실패로 끝내고 예치금을 되돌린다 (PYC-215 A, PYC-95 A).'),
  fk('MANUAL_CHECK_RESOLVER_ADMIN_USER_ID','출금 예외 수동 처리 관리자 식별 번호','Withdrawal Exception Manual Handling Resolver Administrator Identifier','SYS_ADMIN_USER','Y','','완료 일시와 함께 채운다 (PYC-215 A).'),
 ]),
 ('출금 계좌', [
  cd('BANK_CD','출금 계좌 은행 코드','Withdrawal Account Bank Code','Y','회원 환불 계좌에서 복사. `SYS_CODE` 은행 그룹 재사용.',ck=''),
  ('ACCOUNT_NUMBER_ENC','출금 계좌번호 암호문','Withdrawal Account Number Ciphertext','VARBINARY(59)','Y','','','파기 대상 (8-3 B).'),
  ('MASKED_ACCOUNT_NUMBER_VAL','마스킹 출금 계좌번호','Masked Withdrawal Account Number','VARCHAR(30)','Y','','','파기 대상.'),
  ('ACCOUNT_HOLDER_NM','출금 계좌 예금주 이름','Withdrawal Account Holder Name','VARCHAR(50)','Y','','','평문 + 저장 암호화. 파기 대상.'),
  ('ACCOUNT_VERIFIED_AT','계좌 1원 인증 확인 일시 (복사)','Account One-Won Verification At (Copied)',TS,'Y','','','회원의 인증 완료 일시를 복사 (회원 43-2 C).'),
 ]),
 ],
 idx=['IX `IX_PAY_DEPOSIT_WITHDRAWAL_REQUEST_MEMBER_ID` (FK)', 'IX 처리 대상 (함수 인덱스: 상태 `REQUESTED`·`TRANSFERRING`인 행만. 최종 실패는 재처리하지 않는다, PYC-95 A)', 'IX `IX_PAY_DEPOSIT_WITHDRAWAL_REQUEST_PII_RETENTION_END_DT`',
      'IX `IX_PAY_DEPOSIT_WITHDRAWAL_REQUEST_NEXT_INQUIRY_AT` (`NEXT_INQUIRY_AT`) (결과 조회 배치, PYC-215 A), `IX_PAY_DEPOSIT_WITHDRAWAL_REQUEST_MANUAL_CHECK_OPEN` (함수 인덱스: `CASE WHEN MANUAL_CHECK_REQUIRED_YN = \'Y\' AND MANUAL_CHECK_RESOLVED_AT IS NULL THEN CREATED_AT END`, 미처리 예외 목록, PYC-215 A)',
      'IX `IX_PAY_DEPOSIT_WITHDRAWAL_REQUEST_MCR_ADMIN_USER_ID` (`MANUAL_CHECK_RESOLVER_ADMIN_USER_ID`, FK) (원래 이름 `IX_PAY_DEPOSIT_WITHDRAWAL_REQUEST_MANUAL_CHECK_RESOLVER_ADMIN_USER_ID`, MY-6 A)',
      'UK `UK_PAY_DEPOSIT_WITHDRAWAL_REQUEST_TRANSFER_REFERENCE_NO` (`TRANSFER_REFERENCE_NO`) (NULL 여러 개 허용, PYC-213 A)'],
 check=['상태 `COMPLETED`이면 `COMPLETED_AT` NOT NULL, `FAILED`이면 `FAILED_AT` NOT NULL',
        '`MANUAL_CHECK_REQUIRED_YN` = Y ⇔ `WITHDRAWAL_MANUAL_CHECK_REASON_CD` NOT NULL. `MANUAL_CHECK_RESOLVED_AT` NOT NULL ⇔ `MANUAL_CHECK_RESOLVER_ADMIN_USER_ID` NOT NULL이고, 완료 일시가 있으면 처리 필요 Y. 미처리 예외(Y이고 완료 일시 NULL)이면 상태 `TRANSFERRING`이고 `NEXT_INQUIRY_AT` NULL (PYC-215 A)',
        '애플리케이션 검사 + 매일 대사: 상태 `FAILED`·`CANCELED`이면 같은 요청을 가리키는 출금 취소 원장 행이 있고, `REQUESTED`·`TRANSFERRING`·`COMPLETED`이면 없다 (출금 취소 뒤 다시 송금하는 이중 출금 방지, PYC-95 A)'])

# =========================================================== 3. 증빙
table(t='PAY_CASH_RECEIPT', ko='현금영수증 (발급·취소 1회당 1행)', en='Cash Receipt Issuance',
 desc='현금영수증 발급 1회, 취소 1회당 1행. 신청 정보는 결제 부가 정보에 있고, 이 테이블은 실제 발급·취소 기록이다 (6-1 C). 테이블은 1차에 만들고 2차부터 쓴다 (PYC-228 A, 1차 결제 수단은 카드·간편결제뿐).',
 basis='4-5 A, 6-1 C~6-4 A, 6-6 A, 8-3 B, 8-6 A', pk='대리 PK `AUTO_INCREMENT`', cache='-',
 delete='삭제하지 않음 (거래). 주문 10년 삭제 배치와 결제 만료 주문 삭제가 자식부터 함께 지운다 (PYC-151 A)', part='없음 (PYC-151 A, 11-1 A 변경). MySQL에는 참조 파티션이 없고 파티션 테이블은 FK를 걸 수도 받을 수도 없어, 결제 거래 테이블 10개는 파티션 없이 FK를 지킨다 (MY-7 A, 주문 OC-254 A와 같음)',
 keep='개인정보: 국세 증빙 5년 (법정 신고 기한 기산, 8-6 A). 행: 주문과 함께 지운다 (PYC-151 A)', pii=True,
 cols=[
 ('식별', [
  ('CASH_RECEIPT_ID','현금영수증 ID','Cash Receipt Issuance Unique Identifier',ID,'N','','PK',''),
  fk('PAYMENT_ID','결제 ID','Target Payment Identifier','PAY_PAYMENT','N','','처음에는 참조 파티션 키였고, PYC-151 A로 파티션을 없앤 뒤에는 FK만 남는다.'),
  fk('PAYMENT_REFUND_ID','원인 결제 환불 ID','Source Payment Cancellation Identifier','PAY_PAYMENT_REFUND','Y','','취소에 따라 취소·재발급한 경우 (6-4 A).'),
  fk('ORIGINAL_CASH_RECEIPT_ID','원본 현금영수증 ID','Original Cash Receipt Identifier','PAY_CASH_RECEIPT','Y','','취소 행만.'),
  fk('PREVIOUS_CASH_RECEIPT_ID','직전 현금영수증 ID','Previous Cash Receipt Identifier for Reissue','PAY_CASH_RECEIPT','Y','','전액 취소 뒤 남은 금액으로 재발급한 행이 직전 영수증을 가리킨다 (6-4 A).'),
 ]),
 ('발급', [
  cd('CASH_RECEIPT_ACTION_CD','현금영수증 처리 구분 코드','Cash Receipt Action Code',desc='발급 / 전액 취소 / 부분 취소 (6-4 A).'),
  cd('CASH_RECEIPT_ISSUE_TYPE_CD','현금영수증 발급 유형 코드','Cash Receipt Issue Type Code',desc='고객 신청 / 무기명 자진 발급 (6-3 C).'),
  cd('CASH_RECEIPT_PROCESS_STATUS_CD','현금영수증 처리 상태 코드','Cash Receipt Process Status Code'),
  cd('CASH_RECEIPT_ISSUE_ROUTE_CD','현금영수증 발급 경로 코드','Cash Receipt Issue Route Code',desc='PG 설정의 발급 주체를 복사 (6-1 C).'),
  ('NTS_APPROVAL_NO','국세청 현금영수증 승인번호','National Tax Service Cash Receipt Approval Number','VARCHAR(30)','Y','','',''),
  ('ISSUE_DUE_DT','법정 발급 기한일','Statutory Issue Due Date','DATE','Y','','','현금 수령일부터 5일 (소득세법 시행령 210조의3 13항, 6-3 C).'),
  ('REQUESTED_AT','발급·취소 요청 일시','Issue Requested At',TS,'N','CURRENT_TIMESTAMP(6)','',''),
  ('COMPLETED_AT','발급·취소 완료 일시','Issued or Canceled At',TS,'Y','','',''),
  ('FAILED_AT','발급·취소 실패 일시','Issue Failed At',TS,'Y','','',''),
  ('RETRY_CNT','재시도 횟수','Retry Count','INT','N','0','CK (>= 0)',''),
  ('NEXT_RETRY_AT','다음 재시도 예정 일시','Next Retry Scheduled At',TS,'Y','','',''),
  pgcd(desc='발급을 대행한 PG.'),
  ('PG_RESULT_CODE_RAW_VAL','PG 원래 결과 코드','PG Result Code (Raw)','VARCHAR(50)','Y','','',''),
 ]),
 ('금액', [
  amt('TOTAL_AMT','발급·취소 합계 금액','Total Amount',ck='CK (> 0)',d=''),
  amt('TAXABLE_SUPPLY_AMT','과세 공급가액','Taxable Supply Amount'),
  amt('VAT_AMT','부가가치세 금액','Value-Added Tax Amount'),
  amt('TAX_EXEMPT_AMT','면세 금액','Tax-Free Amount'),
 ]),
 ('식별 번호', [
  cd('CASH_RECEIPT_PURPOSE_CD','현금영수증 발급 용도 코드','Cash Receipt Purpose Code','Y','무기명 자진 발급은 국세청 지정 번호 (6-3 C). 회원 그룹 재사용.',ck=''),
  cd('CASH_RECEIPT_IDENTIFIER_TYPE_CD','현금영수증 식별 번호 유형 코드','Cash Receipt Identifier Type Code','Y','회원 그룹 재사용.',ck=''),
  ('CASH_RECEIPT_IDENTIFIER_NUMBER_ENC','현금영수증 식별 번호 암호문','Cash Receipt Identifier Number Ciphertext','VARBINARY(49)','Y','','','파기 대상 (8-3 B).'),
  ('MASKED_CASH_RECEIPT_IDENTIFIER_NO','마스킹 현금영수증 식별 번호','Masked Cash Receipt Identifier Number','VARCHAR(20)','Y','','','파기 대상.'),
 ]),
 ],
 idx=['IX `IX_PAY_CASH_RECEIPT_PAYMENT_ID` (FK), `IX_PAY_CASH_RECEIPT_PAYMENT_REFUND_ID`, `IX_PAY_CASH_RECEIPT_ORIGINAL_CASH_RECEIPT_ID` (FK)',
      'IX 처리 대상 (함수 인덱스: 상태 `REQUESTED`·`FAILED`인 행만 `NEXT_RETRY_AT`), 기한 감시 (`ISSUE_DUE_DT`, 7-6 B)', 'IX `IX_PAY_CASH_RECEIPT_PII_RETENTION_END_DT`'],
 check=['`CASH_RECEIPT_ACTION_CD`가 취소면 `ORIGINAL_CASH_RECEIPT_ID` NOT NULL, 발급이면 NULL',
        '`TAXABLE_SUPPLY_AMT + VAT_AMT + TAX_EXEMPT_AMT = TOTAL_AMT`', '상태 `ISSUED`이면 `NTS_APPROVAL_NO`, `COMPLETED_AT` NOT NULL'])

table(t='PAY_TAX_INVOICE', ko='세금계산서 발급', en='Tax Invoice Issuance',
 desc='주문 기준 세금계산서 1장당 1행. 수정 세금계산서도 새 행이다. 작성일자는 출고일 기준이고 받는 자 정보는 발급 시점 스냅샷이다 (6-5 A).',
 basis='6-5 A, 6-6 A, 8-3 B, 8-6 A, 주문 OC-25 B', pk='대리 PK `AUTO_INCREMENT`', cache='-',
 delete='삭제하지 않음 (거래). 주문 10년 삭제 배치와 결제 만료 주문 삭제가 자식부터 함께 지운다 (PYC-151 A)', part='없음 (PYC-151 A, 11-1 A 변경). MySQL에는 참조 파티션이 없고 파티션 테이블은 FK를 걸 수도 받을 수도 없어, 결제 거래 테이블 10개는 파티션 없이 FK를 지킨다 (MY-7 A, 주문 OC-254 A와 같음)',
 keep='개인정보: 국세 증빙 5년 (법정 신고 기한 기산, 8-6 A). 사업자번호는 같은 기간 보유', pii=True,
 cols=[
 ('식별', [
  ('TAX_INVOICE_ID','세금계산서 발급 고유 식별 번호','Tax Invoice Unique Identifier',ID,'N','','PK',''),
  fk('ORDER_ID','대상 주문 식별 번호','Target Order Identifier','ORD_ORDER','N','UK1','처음에는 참조 파티션 키였고, PYC-151 A로 파티션을 없앤 뒤에는 FK만 남는다.'),
  ('TAX_INVOICE_SN','주문 안 세금계산서 순번','Tax Invoice Sequence within Order','INT','N','','UK1',''),
  cd('TAX_INVOICE_TYPE_CD','세금계산서 구분 코드','Tax Invoice Type Code',desc='당초 / 수정.'),
  fk('ORIGINAL_TAX_INVOICE_ID','당초 세금계산서 식별 번호','Original Tax Invoice Identifier','PAY_TAX_INVOICE','Y','','수정 세금계산서만.'),
  cd('TAX_INVOICE_AMENDMENT_REASON_CD','수정 사유 코드','Amendment Reason Code','Y','수정만. [확인 필요: 세무, 부가가치세법 시행령 70조 사유 목록]',30),
 ]),
 ('발급 상태', [
  cd('TAX_INVOICE_STATUS_CD','세금계산서 처리 상태 코드','Tax Invoice Status Code'),
  ('WRITE_DT','작성 일자','Write Date','DATE','N','','','출고일 기준 (6-5 A). [확인 필요: 세무, 공급 시기]'),
  ('ISSUE_DUE_DT','발급 기한 일자','Issue Due Date','DATE','Y','','','공급 시기가 속한 달의 다음 달 10일 [확인 필요: 세무].'),
  ('NTS_APPROVAL_NO','국세청 승인번호','National Tax Service Approval Number','VARCHAR(30)','Y','','UK (NULL 제외)',''),
  ('ISSUED_AT','발급 일시','Issued At',TS,'Y','','',''),
  ('NTS_TRANSMITTED_AT','국세청 전송 일시','NTS Transmitted At',TS,'Y','','',''),
  ('ISSUING_VENDOR_CD','발행 대행 업체 코드','Issuing Vendor Code',PG,'Y','','','외부 업체 마스터 코드.'),
  ('VENDOR_RESULT_CD','발행 업체 결과 코드 (원래 값)','Issuing Vendor Result Code (Raw)','VARCHAR(50)','Y','','',''),
 ]),
 ('금액', [
  ('REPRESENTATIVE_ITEM_NM','대표 품목명','Representative Item Name','VARCHAR(67)','N','','','"대표 품목명 외 N건"으로 표시. 품목 줄은 저장하지 않는다 (6-5 A).'),
  ('ITEM_CNT','품목 수','Item Count','INT','N','1','CK (>= 1)',''),
  amt('SUPPLY_AMT','공급가액','Supply Amount',ck='CK (부호: 당초 > 0)',d='',desc='수정은 음수일 수 있다.'),
  amt('VAT_AMT','세액','Tax Amount',ck='',d=''),
  amt('TOTAL_AMT','합계 금액','Total Amount',ck='',d=''),
 ]),
 ('받는 자', [
  ('BUYER_BUSINESS_REGISTRATION_NO','받는 자 사업자등록번호','Buyer Business Registration Number','VARCHAR(10)','N','','IX','공개 정보라 평문 + 저장 암호화 (8-3 B). [확인 필요: 법무, 개인사업자 번호의 개인정보 해당 여부]'),
  ('BUYER_COMPANY_NM','받는 자 상호','Buyer Company Name','VARCHAR(67)','N','','',''),
  ('BUYER_REPRESENTATIVE_NM','받는 자 대표자 이름','Buyer Representative Name','VARCHAR(50)','Y','','','파기 대상 (8-6 A).'),
  ('BUYER_ADDR','받는 자 사업장 주소','Buyer Business Address','VARCHAR(167)','Y','','',''),
  ('BUYER_BUSINESS_TYPE_VAL','받는 자 업태','Buyer Business Type','VARCHAR(34)','Y','','',''),
  ('BUYER_BUSINESS_ITEM_VAL','받는 자 종목','Buyer Business Item','VARCHAR(34)','Y','','',''),
  ('BUYER_EMAIL_ENC','받는 자 이메일 암호문','Buyer Email Ciphertext','VARBINARY(349)','Y','','','이메일은 암호화 대상 (선행 5). 파기 대상.'),
 ]),
 ],
 idx=['UK `UK_PAY_TAX_INVOICE_ORDER_ID_TAX_INVOICE_SN`', 'IX `IX_PAY_TAX_INVOICE_BUYER_BUSINESS_REGISTRATION_NO` (B2B 응대 검색)', 'IX 기한 감시 (함수 인덱스: 발급 전 행만 `ISSUE_DUE_DT`, 7-6 B)', 'IX `IX_PAY_TAX_INVOICE_PII_RETENTION_END_DT`'],
 check=['수정이면 `ORIGINAL_TAX_INVOICE_ID`, `TAX_INVOICE_AMENDMENT_REASON_CD` NOT NULL, 당초면 둘 다 NULL', '`SUPPLY_AMT + VAT_AMT = TOTAL_AMT`',
        '세금계산서를 요청한 주문의 결제 수단은 가상계좌·계좌이체만 (6-6 A, 테이블이 달라 애플리케이션이 주문 행을 잠그고 검사)'])

# =========================================================== 4. 분쟁
table(t='PAY_CHARGEBACK', ko='차지백 사건', en='Chargeback Case',
 desc='카드사 이의 제기 1건당 1행 (결제 1 : 사건 N). 인용되면 결제 취소 행(사유 `CHARGEBACK`)을 만들어 잔액을 줄인다 (9-3 A). 소명 때 낸 파일은 소명 제출 내역 JSON에 차수별로 둔다 (PYC-96 B, 소명 자료 파일 테이블을 합침).',
 basis='9-3 A, 9-5 A, 여신전문금융업법 16조, 선행 6, 컬럼 검토 PYC-5 A(PYC-96 B로 변경)·PYC-96 B·PYC-97 A·PYC-98 A', pk='대리 PK `AUTO_INCREMENT`', cache='-',
 delete='삭제하지 않음 (사건). 주문 10년 삭제 배치와 결제 만료 주문 삭제가 자식부터 함께 지운다 (PYC-151 A)', part='없음 (PYC-151 A, 11-1 A 변경). MySQL에는 참조 파티션이 없고 파티션 테이블은 FK를 걸 수도 받을 수도 없어, 결제 거래 테이블 10개는 파티션 없이 FK를 지킨다 (MY-7 A, 주문 OC-254 A와 같음)', keep='행: 결제와 같음. 개인정보(소명 파일과 그 저장 경로·원본 파일명)는 결제 행의 파기 예정일에 파기 배치가 파일을 지우고 항목의 경로·원본 파일명을 NULL로 바꾼다. 보유 공통 컬럼은 두지 않는다 (PYC-96 B, PYC-91 A와 같은 방식, PYC-98 A)',
 cols=[
 ('식별', [
  ('CHARGEBACK_ID','차지백 사건 고유 식별 번호','Chargeback Case Unique Identifier',ID,'N','','PK',''),
  fk('PAYMENT_ID','대상 결제 식별 번호','Disputed Payment Identifier','PAY_PAYMENT','N','','처음에는 참조 파티션 키였고, PYC-151 A로 파티션을 없앤 뒤에는 FK만 남는다.'),
  ('PG_CASE_NO','PG 사건번호','PG Case Number','VARCHAR(50)','Y','','',''),
 ]),
 ('이의·결과', [
  cd('CHARGEBACK_REASON_CD','이의 사유 코드','Chargeback Reason Code',n=30),
  amt('DISPUTED_AMT','이의 금액','Disputed Amount',ck='CK (> 0)',d='',desc='부분 이의 가능.'),
  cd('CHARGEBACK_RESULT_CD','차지백 결과 코드','Chargeback Result Code'),
  amt('RECOVERED_AMT','회수 금액','Recovered Amount',desc='인용·일부 인용일 때. 정산 차감은 정산 도메인.'),
  ('RECEIVED_AT','접수 일시','Received At',TS,'N','','',''),
  ('RESPONSE_DUE_AT','소명 기한 일시 (현재)','Current Response Due At',TS,'Y','','','지금 지켜야 하는 소명 기한. PG가 보완 자료를 요구하면 결과를 소명 대기로 돌리고 새 기한으로 덮어쓴다 (PYC-97 A). 감시 대상 (7-6 B).'),
  ('RESPONSE_SUBMITTED_AT','소명 제출 일시 (최초)','First Response Submitted At',TS,'Y','','','차수별 제출 일시는 소명 제출 내역 JSON (PYC-96 B).'),
  ('RESULT_AT','결과 일시','Result At',TS,'Y','','',''),
 ]),
 ('소명 제출', [
  ('EVIDENCE_SUBMISSION_JSON','소명 제출 내역 (차수별 파일 목록)','Evidence Submission Detail by Round','JSON','Y','','',
   '사건 행을 만들 때 NULL, PG 제출이 확인될 때 차수를 더한다. 차수 = 제출 차수·제출 일시·파일 목록, 파일 = 종류(`EVIDENCE_FILE_TYPE_CD` 값 목록: `PAYMENT_SUMMARY` 결제·인증 요약, `DELIVERY_PROOF` 배송 증빙, `CONSULTATION_RECORD` 상담 기록, `OTHER` 기타)·저장 경로 키·원본 파일명·크기(바이트)·SHA-256·파기 일시 '
   '(`[{"submissionSn": 1, "submittedAt": "…", "files": [{"fileTypeCd": "DELIVERY_PROOF", "storageKey": "…", "originalFileNm": "…", "sizeVal": 284112, "sha256": "…", "purgedAt": null}]}]`, 키 이름은 제안). '
   '보완 제출과 파기가 겹치지 않게 사건 행을 잠그고 최신 값에 대상 항목만 반영하며, 같은 제출 결과가 다시 와도 차수를 중복으로 더하지 않는다. 파일 종류·SHA-256 필수는 애플리케이션 검사 (PYC-96 B). '
   '파기 때 파일을 지운 항목만 경로·원본 파일명을 NULL로 바꾸고 파기 일시를 채운다. 파기 일시가 빈 항목이 재시도 대상 (PYC-98 A). 소명 자료 파일 테이블(PYC-5 A)을 합쳤다.'),
 ]),
 ('담당', [
  fk('HANDLER_ADMIN_USER_ID','담당 관리자 식별 번호','Handler Administrator Identifier','SYS_ADMIN_USER','Y','','`SYS_ADMIN_USER.ADMIN_USER_ID` (관리자 AD-1 A, PYC-205 A).'),
  ('MEMO_CN','처리 메모','Handling Memo','VARCHAR(1334)','Y','','',''),
 ]),
 ],
 idx=['IX `IX_PAY_CHARGEBACK_PAYMENT_ID` (FK)', 'IX 소명 기한 (함수 인덱스: 결과 `RESPONSE_PENDING`인 행만 `RESPONSE_DUE_AT`, 지금 제출해야 하는 사건, 9-3 A, PYC-97 A)', 'IX `IX_PAY_CHARGEBACK_HANDLER_ADMIN_USER_ID` (FK)'],
 check=['결과가 인용·일부 인용이면 `RECOVERED_AMT` > 0이고 `RESULT_AT` NOT NULL', '`RECOVERED_AMT <= DISPUTED_AMT`',
        '결과가 소명 대기이면 `RESPONSE_DUE_AT` NOT NULL. 결과 대기이면 `RESPONSE_SUBMITTED_AT` NOT NULL (PYC-97 A, 반영하며 정함 [제안])'])

# =========================================================== 5. 설정
table(t='PAY_PG_SETTING', ko='PG 설정 (라우팅·카드사 계약·코드 대응)', en='PG Setting (Routing, Card Issuer Contract, Code Mapping)',
 desc=('결제에 쓰는 PG 설정 1건당 1행. 설정 유형으로 세 가지를 나눈다: PG 라우팅(결제 수단·간편결제사 또는 통합 결제창마다 쓸 PG·MID 후보, 우선순위, 적용 기간, 장애 때 관리자가 끔), '
       '카드사 가맹점 계약(카드사마다 정산 방식·가맹점번호·적용 기간, 승인 응답의 카드사로 찾음), PG 코드 대응(PG마다 다른 카드사·은행·통신사·간편결제사 코드 ↔ 표준 코드). '
       '세 테이블(결제 수단별 PG 설정, 카드사 가맹점 계약, PG 코드 대응)을 합쳤다 (PYC-99 B). 결제 행은 이 행을 FK로 가리키지 않고 값을 복사하므로(2-6 A) 이 테이블을 가리키는 FK가 없다. '
       '유형마다 읽는 시점과 조회 키가 달라 장애 전환은 라우팅 행만, 계약 갱신은 계약 행만 고친다.'),
 basis='1-5 A, 1-7 C, 2-4 A, 2-6 A, 7-5 A, PYC-1 B, PYC-2 B, PYC-79 B, 컬럼 검토 PYC-99 B·PYC-100 A·PYC-101 A·PYC-104 A·PYC-105 A, 여신전문금융업법 19조 5항·7항', pk='대리 PK `AUTO_INCREMENT`', cache='-',
 delete='논리 삭제 (설정)', part='없음', keep='개인정보 없음', ldel=True,
 cols=[
 ('식별', [
  ('PG_SETTING_ID','PG 설정 ID','PG Setting Unique Identifier',ID,'N','','PK','세 테이블의 대리 PK를 대신한다 (PYC-99 B).'),
  cd('PG_SETTING_TYPE_CD','PG 설정 유형 코드','PG Setting Type Code',n=30,desc='라우팅 / 카드사 계약 / 코드 대응. 행을 만들 때 정하고 바꾸지 않는다(바꾸려면 새 행) (PYC-99 B).'),
  pgcd(null='Y',desc='라우팅·코드 대응 행은 NOT NULL, 카드사 계약 행은 NULL(계약은 카드사 기준, PYC-1 B).'),
 ]),
 ('적용·사용', [
  yn('USE_YN','사용 여부','Use Flag','Y','장애 때 라우팅 행을 끈다 (7-5 A). 다른 유형 행은 그대로 둔다.'),
  ('APPLY_START_AT','적용 시작 일시','Effective Start At',TS,'Y','','','라우팅·카드사 계약 행은 NOT NULL, 코드 대응 행은 NULL. 시작 포함 (PYC-99 B).'),
  ('APPLY_END_AT','적용 종료 일시','Effective End At',TS,'Y','','','NULL이면 계속. 종료 미포함 (PYC-99 B).'),
 ]),
 ('라우팅', [
  cd('ROUTING_SCOPE_CD','PG 라우팅 적용 범위 코드','PG Routing Scope Code','Y','라우팅 행만 NOT NULL. 수단 지정(주문서에서 고른 수단) / 통합 결제창(PG 창 안에서 수단을 고름, 수단·간편결제사 NULL, MID 용도 일반) (PYC-100 A, PYC-79 B).'),
  cd('PAYMENT_METHOD_CD','결제 수단 코드','Payment Method Code','Y','범위가 수단 지정인 라우팅 행만 NOT NULL.'),
  cd('EASY_PAY_PROVIDER_CD','간편결제사 코드','Easy Pay Provider Code','Y','수단이 간편결제일 때만.'),
  ('PG_MID_VAL','PG 상점 ID (MID)','PG Merchant ID','VARCHAR(50)','Y','','','라우팅 행만 NOT NULL. 이 회사 명의만 (19조 5항).'),
  cd('MID_PURPOSE_CD','MID 용도 코드','MID Purpose Code','Y','라우팅 행만 NOT NULL.'),
  ('PRIORITY_SN','우선순위','Priority Sequence','INT','Y','','','라우팅 행만 NOT NULL, 1 이상. 같은 범위·수단·간편결제사에서 작은 값이 먼저. 같은 기간에 사용 중인 행끼리 같은 값은 애플리케이션 검사. 아직 행이 없는 경로도 막도록 업무 키 이름 잠금(`GET_LOCK`)을 잡고 검사한다 (PYC-105 A, PYC-155 A).'),
  ('MERCHANT_DISPLAY_NM','카드 명세서 가맹점명','Merchant Display Name','VARCHAR(34)','Y','','','라우팅 행만. PG 계약 정보. CS용 (19조 7항).'),
 ]),
 ('카드사 계약', [
  cd('CARD_COMPANY_CD','카드 발급사 코드','Card Issuer Code','Y','카드사 계약 행만 NOT NULL. 외부 업체 마스터 FK는 [확인 필요: 컬럼 검토 질문, 2-6].'),
  cd('SETTLEMENT_METHOD_CD','정산 방식 코드','Settlement Method Code','Y','카드사 계약 행만 NOT NULL (1-7 C). 1차는 PG 코드 대응이 없어 결제 행에 PG 정산을 채우고 이 행을 읽지 않는다 (PYC-101 A).'),
  ('CARD_MERCHANT_NO','카드사 가맹점번호','Card Issuer Merchant Number','VARCHAR(20)','Y','','','직가맹이면 NOT NULL.'),
 ]),
 ('코드 대응', [
  cd('PG_CODE_GROUP_CD','코드 대응 그룹 코드','Mapped Code Group Code','Y','코드 대응 행만 NOT NULL. 값 `PAYMENT_FAILURE_REASON`이 22자라 `VARCHAR(30)` (DDL 적재 검증에서 발견, PYC-192 A).', n=30),
  ('PG_CODE_RAW_VAL','PG 원래 코드','PG-Side Code Value','VARCHAR(20)','Y','','','코드 대응 행만 NOT NULL.'),
  ('STANDARD_CODE_VAL','표준 코드 값','Standard Code Value','VARCHAR(30)','Y','','','코드 대응 행만 NOT NULL. 그룹에 맞는 `SYS_CODE` 값.'),
  ('OUTBOUND_USE_YN','보낼 때 쓰는 값 여부','Outbound Use Flag',YN,'Y','','CK (Y/N)','코드 대응 행만 NOT NULL(등록할 때 채움). 같은 (PG, 그룹, 표준 코드)에서 하나만 Y.'),
 ]),
 ('메모', [
  ('SETTING_MEMO_CN','설정 메모','Setting Memo Including Change Reason','VARCHAR(334)','Y','','','라우팅 변경 사유와 계약 메모를 합쳤다 (PYC-99 B). 관리자 작업 로그에도 남는다.'),
 ]),
 ],
 idx=['IX 라우팅 조회 (함수 인덱스: 라우팅이고 사용 중이며 삭제되지 않은 행만 (`ROUTING_SCOPE_CD`, `PAYMENT_METHOD_CD`, `EASY_PAY_PROVIDER_CD`, `PRIORITY_SN`), PYC-99 B)',
      'IX 카드사 계약 조회 (함수 인덱스: 카드사 계약 행만 (`CARD_COMPANY_CD`, `APPLY_START_AT`))',
      'UK 받는 방향 (함수 UK: 코드 대응이고 삭제되지 않은 행만 값. `UNIQUE ((CASE WHEN PG_SETTING_TYPE_CD = \'CODE_MAPPING\' AND DELETED_AT IS NULL THEN PG_CD END), (CASE … THEN PG_CODE_GROUP_CD END), (CASE … THEN PG_CODE_RAW_VAL END))`, 세 칸의 조건은 같다, PYC-2 B, PYC-150 A)',
      'UK 보내는 방향 (함수 UK: 코드 대응이고 `OUTBOUND_USE_YN` = Y이며 삭제되지 않은 행만 값. `UNIQUE ((CASE WHEN PG_SETTING_TYPE_CD = \'CODE_MAPPING\' AND OUTBOUND_USE_YN = \'Y\' AND DELETED_AT IS NULL THEN PG_CD END), (CASE … THEN PG_CODE_GROUP_CD END), (CASE … THEN STANDARD_CODE_VAL END))`, 세 칸의 조건은 같다, PYC-2 B, PYC-150 A)'],
 check=['`PG_SETTING_TYPE_CD` = `ROUTING`이면 `PG_CD`, `ROUTING_SCOPE_CD`, `PG_MID_VAL`, `MID_PURPOSE_CD`, `PRIORITY_SN`, `APPLY_START_AT` NOT NULL이고 `PRIORITY_SN` >= 1, 카드사 계약·코드 대응 컬럼은 모두 NULL (PYC-99 B)',
        '`PG_SETTING_TYPE_CD` = `CARD_CONTRACT`이면 `CARD_COMPANY_CD`, `SETTLEMENT_METHOD_CD`, `APPLY_START_AT` NOT NULL, `PG_CD`와 라우팅·코드 대응 컬럼은 모두 NULL (PYC-99 B, PYC-1 B)',
        '`PG_SETTING_TYPE_CD` = `CODE_MAPPING`이면 `PG_CD`, `PG_CODE_GROUP_CD`, `PG_CODE_RAW_VAL`, `STANDARD_CODE_VAL`, `OUTBOUND_USE_YN` NOT NULL, 적용 기간과 라우팅·카드사 계약 컬럼은 모두 NULL (PYC-99 B, PYC-2 B)',
        '`ROUTING_SCOPE_CD` = `PAYMENT_METHOD`이면 `PAYMENT_METHOD_CD` NOT NULL. `PG_WINDOW`이면 `PAYMENT_METHOD_CD`, `EASY_PAY_PROVIDER_CD` NULL이고 `MID_PURPOSE_CD` = `GENERAL` (PYC-100 A)',
        '`PAYMENT_METHOD_CD` = `EASY_PAY` ⇔ `EASY_PAY_PROVIDER_CD` NOT NULL (수단 NULL이면 간편결제사도 NULL)',
        '라우팅 행이면 `PAYMENT_METHOD_CD` = `ONE_CLICK` ⇔ `MID_PURPOSE_CD` = `BILLING`. 수단이 NULL(통합 결제창)이면 `BILLING`일 수 없다. 결제 행의 같은 CHECK와 짝이다 (PYC-104 A, 2-6 A)',
        '`SETTLEMENT_METHOD_CD` = `CARD_DIRECT` ⇔ `CARD_MERCHANT_NO` NOT NULL',
        '`APPLY_END_AT` IS NULL OR `APPLY_END_AT` > `APPLY_START_AT` (종료 NULL이면 통과)',
        '같은 카드사의 계약 기간은 겹치지 않음 (애플리케이션 검사)',
        '라우팅 우선순위 중복과 카드사 계약 기간 겹침은 행이 아직 없는 키에서도 두 등록이 함께 통과하지 않도록, 등록·수정 트랜잭션이 업무 키 이름 잠금 '
        '`GET_LOCK(\'이름\', 대기 초)`(이름 `PAY_PG_SETTING:ROUTING:{범위}:{수단}:{간편결제사}` 또는 `PAY_PG_SETTING:CARD_CONTRACT:{카드사}`, 64자를 넘으면 `PAY_PG_SETTING:` + 키의 SHA-256 앞 40자)을 잡은 뒤 검사하고 저장한다. '
        'MySQL 이름 잠금은 커밋 때 풀리지 않으므로 애플리케이션이 커밋·롤백 뒤 `finally`에서 `RELEASE_LOCK`을 부른다. 연결이 끊기면 저절로 풀린다 (PYC-105 A, PYC-155 A)'])

# =========================================================== 6. 연동·대사·감시
table(t='PAY_PG_API_LOG', ko='PG 호출 요약 로그', en='PG API Call Summary Log',
 desc='우리가 PG API를 부른 1회당 1행. 원문은 두지 않고 외부 로그 도구 추적 값으로 찾아간다 (7-1 C). 결제·취소 ID는 FK 없이 둔다.',
 basis='7-1 C, 7-6 B, 8-4 A, 11-2 A, PYC-3 A, PYC-108 A', pk='복합 PK (`PG_API_LOG_ID` `AUTO_INCREMENT`, `REQUESTED_AT`): MySQL은 파티션 키가 PK에 들어가야 한다 (PYC-153 A, 주문 OC-255 A)', cache='-',
 delete='삭제하지 않음 (로그). 파티션 단위로 제거 (선행 4)', part='월 단위 `RANGE COLUMNS` 파티션 (요청 일시 `REQUESTED_AT`). Event Scheduler 저장 프로시저가 매월 1일 3개월 뒤 파티션을 더하고 보관 기간이 지난 파티션을 지우며, 끝에 `MAXVALUE` 안전 파티션을 둔다 (PYC-153 A, 주문 OC-255 A·회원 C-237 A와 같음). 보관 기간은 기록한 달의 말일부터 세고, 매월 1일 작업이 (파티션 달 말일 + 보관 기간) < 오늘인 파티션을 지운다 (PYC-197 A, 배치 BT-30 A)', keep='기록한 달의 말일부터 12개월 (정책값 `PAYMENT_POLICY.PG_API_LOG_RETENTION`, 11-2 A, 기산 PYC-197 A)',
 cols=[
 ('식별', [
  ('PG_API_LOG_ID','PG 호출 로그 고유 식별 번호','PG API Log Unique Identifier',ID,'N','','PK',''),
  pgcd(),
  cd('PG_API_TYPE_CD','PG API 종류 코드','PG API Type Code',n=30),
  cd('PAYMENT_METHOD_SCOPE_CD','호출 시점 결제 수단 범위 코드','Payment Method Scope Code at Call Time',
     desc='호출한 순간의 결제 수단(6개, 2차에 외부 상품권 `GIFT_CERTIFICATE`, PYC-216 A), 수단과 무관한 API면 `ALL`, 수단이 아직 정해지지 않은 결제의 호출(통합 결제창에서 수단 선택 전 준비 행 조회 등)이면 `UNDETERMINED`. '
          '5분 집계는 이 값으로 그대로 묶어, 다시 집계해도 결과가 같다 (PYC-108 A, 7-6 B).'),
 ]),
 ('결과', [
  cd('API_CALL_RESULT_CD','호출 결과 코드','API Call Result Code'),
  ('PG_RESULT_CD','PG 결과 코드 (PG 원래 값)','PG Result Code (Raw)','VARCHAR(50)','Y','','',''),
  ('PG_RESULT_MESSAGE_CN','PG 결과 메시지','PG Result Message','VARCHAR(334)','Y','','',''),
  ('HTTP_STATUS_VAL','HTTP 상태 값','HTTP Status Value','INT','Y','','','시간 초과면 NULL.'),
  ('REQUESTED_AT','요청 일시','Requested At',TS,'N','','PK2','파티션 키라 PK에 들어간다 (PYC-153 A).'),
  ('RESPONDED_AT','응답 일시','Responded At',TS,'Y','','',''),
  ('ELAPSED_MILLISECOND_CNT','소요 시간 (밀리초)','Elapsed Milliseconds','BIGINT','Y','','CK (>= 0)',''),
 ]),
 ('대상', [
  ref('PAYMENT_ID','관련 결제 식별 번호','Related Payment Identifier'),
  ref('PAYMENT_CANCEL_ID','관련 결제 취소 식별 번호','Related Payment Cancellation Identifier'),
  ref('PG_WEBHOOK_INBOX_ID','호출을 일으킨 웹훅 수신 식별 번호','Triggering PG Webhook Inbox Identifier',
      desc='웹훅을 받고 PG에 조회한 호출이면 그 웹훅 수신함 행. 다른 호출은 NULL. 로그가 월 파티션이라 FK 없이 값으로 두고(MY-7 A), 수신함은 이 로그를 가리키지 않는다 (PYC-136 B, PYC-189 A).'),
  ref('CASH_RECEIPT_ID','관련 현금영수증 발급 식별 번호','Related Cash Receipt Identifier'),
  ('REQUEST_BUSINESS_NO_VAL','요청 업무 번호','Request Business Number','VARCHAR(30)','Y','','IX','결제번호나 취소번호.'),
 ]),
 ('원문 추적', [
  ('EXTERNAL_LOG_TRACE_VAL','외부 로그 추적 값','External Log Trace Value','VARCHAR(100)','Y','','','외부 로그 도구에서 원문을 찾는 키 (7-1 C).'),
  ('MASKING_RULE_VER','적용 허용 목록 버전','Applied Masking Allow-List Version','VARCHAR(30)','Y','','','외부 로그에 남긴 원문에 적용한 가림(허용 목록) 버전. 호출마다 넣는다. 웹훅 수신함과 같은 이름 (PYC-3 A, PYC-136 B, PYC-188 A).'),
 ]),
 ],
 idx=['IX: `PAYMENT_ID`, `PAYMENT_CANCEL_ID`, `PG_WEBHOOK_INBOX_ID` (PYC-189 A), `REQUEST_BUSINESS_NO_VAL`, (`PG_CD`, `REQUESTED_AT`) (성능 집계, 7-6 B)'])

table(t='PAY_PG_WEBHOOK_INBOX', ko='PG 웹훅 수신함', en='PG Webhook Inbox',
 desc='PG 웹훅 1건당 1행. 받으면 먼저 저장(커밋)하고 응답한 뒤, 처리기가 PG에 조회해 반영한다 (7-2 A, 3-5 C). 검증 대기, 대상 매칭 대기, 운영 검토, 실패 단계, PG 이벤트 원천 값을 함께 둔다 (PYC-128~PYC-136).',
 basis='3-5 C, 7-2 A, 11-2 A, PYC-106 A, PYC-107 A, 컬럼 검토 PYC-128~PYC-136', pk='대리 PK `AUTO_INCREMENT`', cache='-',
 delete='삭제하지 않음 (로그). 매일 배치가 받은 지 12개월(정책값 `PAYMENT_POLICY.WEBHOOK_INBOX_RETENTION_PERIOD`)이 지나고 처리가 끝난 행만 나눠서 DELETE한다. 미처리 행(상태 수신·대상 매칭 대기·조회 실패·운영 검토 필요)은 남기고 알린다 (PYC-152 A, 11-2 A·PYC-130 A의 파티션 제거를 바꿈)', part='없음 (PYC-152 A). 파티션을 두면 중복 방지 UK에 수신 일시가 들어가 모든 기간에서 같은 웹훅을 한 번만 저장하지 못하고, 처리 관리자 FK도 걸 수 없다 (MY-7 A)', keep='12개월 (정책값 `PAYMENT_POLICY.WEBHOOK_INBOX_RETENTION_PERIOD`)',
 cols=[
 ('식별', [
  ('PG_WEBHOOK_INBOX_ID','PG 웹훅 수신 ID','PG Webhook Inbox Unique Identifier',ID,'N','','PK',''),
  pgcd(),
  ('DEDUPLICATION_KEY_VAL','중복 방지 키','Deduplication Key','VARCHAR(200)','N','','UK (함수 인덱스)','PG 이벤트 ID, 없으면 (PG, 종류, 거래번호, 상태, PG 시각)의 해시 (7-2 A). '
   '발급 검증 값으로 검증하는 웹훅은 (그 값 + 웹훅 검증 값 해시)의 SHA-256 해시라, 검증 값이 다른 가짜가 진짜 웹훅의 키를 먼저 차지하지 못한다 (PYC-128 B). 서명 불일치 행도 값을 지우지 않고 남기되, 중복 방지 UK에서는 빠진다 (PYC-106 A). 토스 결제 상태 변경 웹훅(`PAYMENT_STATUS_CHANGED`)은 본문에 이벤트 ID가 없어 해시 키를 쓴다. 헤더 `tosspayments-webhook-transmission-id`는 보낼 때마다 새로 붙으므로 키에 쓰지 않는다 (PYC-176 A).'),
  ('DEDUPLICATION_KEY_RULE_VER','중복 방지 키 산정 규칙 버전','Deduplication Key Rule Version','VARCHAR(30)','N','','','키를 만든 규칙의 버전 (정책값 `PAYMENT_POLICY.WEBHOOK_DEDUP_RULE_VER`). 진단용이고 UK에는 넣지 않는다. 규칙을 바꿀 때는 바꾸기 전 키와 같은 이벤트가 같은 키가 되는지 확인한다 (PYC-134 A).'),
  ('WEBHOOK_EVENT_TYPE_RAW_VAL','웹훅 원래 이벤트 유형','Webhook Event Type (Raw)','VARCHAR(50)','N','','',''),
  ('RECEIVED_AT','수신 일시','Received At',TS,'N','CURRENT_TIMESTAMP(6)','IX','12개월 삭제 배치의 기준 (PYC-152 A).'),
  ('RECEIVED_PG_MID_VAL','수신 PG 상점 ID (MID)','Received PG Merchant Identifier (MID)','VARCHAR(50)','Y','','','우리 수신 설정(수신 주소)이나 본문에서 정한 MID. 알 수 없으면 NULL. 이벤트 ID가 MID별 값이면 UK에 넣을지 [확인 필요: 계약 PG] (PYC-134 A).'),
 ]),
 ('처리', [
  cd('WEBHOOK_PROCESSING_STATUS_CD','웹훅 처리 상태 코드','Webhook Processing Status Code'),
  cd('WEBHOOK_PROCESSING_REASON_CD','웹훅 처리 판정 사유 코드','Webhook Processing Reason Code','Y','상태가 무시·대상 매칭 대기·운영 검토 필요일 때 채우고, 다른 상태로 바뀌면 비운다 (PYC-130 A).',30),
  ('PROCESSED_AT','처리 일시','Processed At',TS,'Y','','',''),
  ('RETRY_CNT','처리 재시도 횟수','Processing Retry Count','INT','N','0','CK (>= 0)','조회·반영이 실패할 때마다 1 늘린다. 정책값 `PAYMENT_POLICY.WEBHOOK_RETRY_MAX` 한도를 넘으면 운영 검토 필요(사유 재시도 한도 초과)로 넘긴다 (PYC-130 A).'),
  ('NEXT_RETRY_AT','다음 처리 예정 일시','Next Processing Scheduled At',TS,'Y','','','첫 처리도 포함한다: 수신할 때 수신 일시로 채우고, 조회 실패·대상 매칭 대기면 정책값 `PAYMENT_POLICY.WEBHOOK_RETRY_INTERVAL` 간격 뒤로 미루며, 적용·무시·서명 불일치·운영 검토 필요로 끝나면 비운다 (PYC-107 A). '
   '처리기가 잡을 때 지금 + 처리 제한 시간(정책값 `PAYMENT_POLICY.WEBHOOK_PROCESS_TIMEOUT`)으로 바꿔 선점 기한으로 쓴다. 처리기가 멈추면 그 시각 뒤 처리 대상 인덱스에 다시 나타난다 (PYC-129 B).'),
  ('LAST_ATTEMPT_AT','마지막 처리 시작 일시','Last Processing Attempt Started At',TS,'Y','','','처리기가 조건부 UPDATE로 행을 잡을 때마다 지금으로 바꾼다. 반영 트랜잭션은 이 값이 자기가 잡은 시각과 같을 때만 수신함을 고쳐, 다른 처리기가 인수한 뒤의 늦은 반영을 버린다 (PYC-129 B).'),
 ]),
 ('검증', [
  cd('WEBHOOK_VERIFICATION_METHOD_CD','웹훅 검증 방식 코드','Webhook Verification Method Code','N','수신 설정과 이벤트 종류로 받을 때 정한다 (PYC-134 A).'),
  cd('SIGNATURE_VERIFICATION_RESULT_CD','서명 검증 결과 코드','Signature Verification Result Code','N','발급 검증 값 방식은 받을 때 검증 대기이고, 처리기가 결제 수단 상세의 검증 값 해시와 비교해 판정한다 (PYC-128 B). 관리자가 불일치를 일치로 바꾸는 경로는 두지 않는다.'),
  ('VERIFIED_AT','검증 판정 일시','Verification Decided At',TS,'Y','','','일치·불일치로 판정한 때. 헤더 서명은 수신 일시와 같다. 검증 대기와 해당 없음이면 NULL (PYC-134 A).'),
  ('WEBHOOK_VERIFICATION_VALUE_HASH','웹훅 검증 값 해시','Webhook Verification Value Hash','BINARY(32)','Y','','','웹훅에 실린 검증 값(토스 `secret`)을 결제 수단 상세의 `VIRTUAL_ACCOUNT_WEBHOOK_SECRET_HASH`와 같은 키·방식(HMAC-SHA256)으로 해시한 값. 원문은 저장하지 않는다 (선행 5). '
   '서버가 다시 시작되거나 발급 응답 반영 전에 와도 나중에 비교할 수 있다 (PYC-128 B). 발급 검증 값 방식이 아니면 NULL.'),
 ]),
 ('대상', [
  ('PAYMENT_NO','수신 결제번호','Payment Number in Webhook','VARCHAR(18)','Y','','',''),
  ('PG_TRANSACTION_NO','수신 PG 거래번호','PG Transaction Number in Webhook','VARCHAR(200)','Y','','',''),
  ref('MATCHED_PAYMENT_ID','매칭 결제 ID','Matched Payment Identifier'),
  ('PG_CANCEL_TRANSACTION_NO','수신 PG 취소 거래번호','PG Cancellation Transaction Number in Webhook','VARCHAR(100)','Y','','','PG가 개별 취소 거래번호를 줄 때만. 결제 단위 통지는 NULL (PYC-133 A).'),
  ref('MATCHED_PAYMENT_REFUND_ID','매칭 결제 환불 ID','Matched Payment Cancellation Identifier','Y','추적용. 처리기는 결제 전체를 PG에 조회해 모든 취소를 반영하고(3-5 C), 그 가운데 이 웹훅의 취소 거래번호와 같은 취소 행을 적는다. 원 결제가 찾은 결제와 같은지 애플리케이션이 확인한다 (PYC-133 A).'),
 ]),
 ('실패·운영 검토', [
  cd('LAST_FAILURE_STAGE_CD','마지막 실패 단계 코드','Last Failure Stage Code','Y','처리가 실패하면 채우고, 뒤에 성공해도 남긴다 (PYC-131 A).'),
  ('LAST_FAILURE_CODE_VAL','마지막 실패 코드','Last Failure Code','VARCHAR(100)','Y','','','PG 오류 코드, 없으면 내부 코드(예: `TIMEOUT`, `LOCK_WAIT`) (PYC-131 A).'),
  ('REVIEW_REQUIRED_AT','운영 검토 진입 일시','Review Required At',TS,'Y','','','처음 운영 검토 필요가 될 때 채우고, 재처리 뒤 다시 들어와도 바꾸지 않는다 (PYC-130 A).'),
  ('REVIEW_RESOLVED_AT','운영 검토 완료 일시','Review Resolved At',TS,'Y','','','관리자가 재처리를 지시하거나 종결한 때. 다시 운영 검토 필요가 되면 비운다 (PYC-130 A).'),
  fk('REVIEW_RESOLVED_BY_ADMIN_USER_ID','운영 검토 처리 관리자 ID','Review Resolver Administrator Identifier','SYS_ADMIN_USER','Y','','완료 일시와 함께 채운다. 처리 내용은 관리자 작업 로그에 남긴다 (PYC-130 A).'),
 ]),
 ('PG 이벤트 원천', [
  ('PG_EVENT_ID_VAL','PG 이벤트 ID','PG Event Identifier','VARCHAR(200)','Y','','','PG가 준 원래 값. 중복 방지 키가 해시여도 PG 문의에 이 값을 쓴다. 주지 않으면 NULL (PYC-132 A). 토스 결제 상태 변경 웹훅은 본문에 이벤트 ID가 없어 늘 NULL이고, 헤더의 발송 식별자(`transmission-id`)는 이 컬럼에 넣지 않는다 (PYC-176 A).'),
  ('PG_EVENT_OCCURRED_AT','PG 이벤트 발생 일시','PG Event Occurred At',TS,'Y','','','PG가 준 시각을 한국 시각으로 바꿔 저장 (공통 `_AT` = `TIMESTAMP`). 수신 일시와 비교해 지연을 본다. 주지 않으면 NULL (PYC-132 A).'),
  ('PG_EVENT_STATUS_RAW_VAL','수신 PG 원래 상태','PG Status in Webhook (Raw)','VARCHAR(50)','Y','','','조회 때의 PG 상태(결제 처리 정보 `PG_PAYMENT_STATUS_RAW_VAL`)와 다를 수 있다 (PYC-132 A).'),
  ('PG_TRANSMISSION_ID_VAL','최초 PG 전송 ID','First PG Transmission Identifier','VARCHAR(200)','Y','','','처음 받은 전송의 PG 전송 ID(토스 헤더 `tosspayments-webhook-transmission-id`). PG 콘솔에서 발송 내역을 찾는다 (PYC-135 B).'),
  ('PG_RETRANSMISSION_CNT','최초 수신 시 PG 재전송 횟수','PG Retransmission Count at First Receipt','INT','Y','','CK (>= 0)','PG가 헤더로 주는 재전송 횟수. 주지 않으면 NULL (PYC-135 B).'),
 ]),
 ('진단', [
  ('DUPLICATE_RECEIPT_CNT','중복 수신 횟수','Duplicate Receipt Count','INT','N','0','CK (>= 0)','같은 키의 웹훅이 UK에 막히면 원래 행에서 1 늘리고 커밋한 뒤 응답한다 (PYC-135 B).'),
  ('SENDER_IP','발신 IP 주소','Sender IP Address','VARCHAR(45)','Y','','','서명 불일치 반복 감시 (7-2 A, 7-6 B).'),
  ('EXTERNAL_LOG_TRACE_VAL','외부 로그 추적 값','External Log Trace Value','VARCHAR(100)','Y','','','원문은 외부 로그 도구.'),
  ('WEBHOOK_SCHEMA_VER','웹훅 형식 버전','Webhook Schema Version','VARCHAR(30)','Y','','','PG나 수신 설정이 알려 주는 형식 버전. 형식 전환 기간 진단 (PYC-136 B).'),
  ('MASKING_RULE_VER','적용 허용 목록 버전','Applied Masking Allow-List Version','VARCHAR(30)','Y','','','외부 로그에 남긴 원문의 가림(허용 목록) 버전. PG 호출 요약 로그와 같은 이름 (PYC-136 B).'),
 ]),
 ],
 idx=['UK `UK_PAY_PG_WEBHOOK_INBOX_DEDUPLICATION` (함수 UK, PYC-152 A): `UNIQUE ((CASE WHEN WEBHOOK_PROCESSING_STATUS_CD <> \'SIGNATURE_INVALID\' THEN PG_CD END), (CASE WHEN WEBHOOK_PROCESSING_STATUS_CD <> \'SIGNATURE_INVALID\' THEN DEDUPLICATION_KEY_VAL END))`. '
      '서명 불일치 행은 키를 차지하지 않아, 같은 이벤트 ID의 진짜 웹훅이 뒤에 와도 저장된다. 발급 검증 값 방식은 키에 검증 값 해시가 들어가 검증 대기 중에도 가짜와 키가 다르다 (PYC-128 B). (11-2 A, PYC-106 A, PYC-152 A)', 'IX `IX_PAY_PG_WEBHOOK_INBOX_RECEIVED_AT` (12개월 삭제 배치, PYC-152 A, 반영 때 더한 제안)',
      'IX 처리 대상 (함수 인덱스: 상태 `RECEIVED`·`INQUIRY_FAILED`·`WAITING_MATCH`인 행만 `NEXT_RETRY_AT`). 새로 받은 행도 `NEXT_RETRY_AT`이 있어 이 인덱스에 든다 (PYC-107 A). 처리기가 잡으면 `NEXT_RETRY_AT`이 처리 제한 시간 뒤로 밀려 멈춘 행만 다시 나타난다 (PYC-129 B)',
      'IX 운영 검토 목록 (함수 인덱스: 상태 `NEEDS_REVIEW`인 행만 `REVIEW_REQUIRED_AT`) (PYC-130 A)',
      'IX: `MATCHED_PAYMENT_ID`, `MATCHED_PAYMENT_REFUND_ID` (PYC-133 A), (`PG_CD`, `PG_EVENT_ID_VAL`) (PG 문의·키 규칙 변경 전후 대조, PYC-132 A), `REVIEW_RESOLVED_BY_ADMIN_USER_ID` (FK)'],
 check=['`WEBHOOK_PROCESSING_STATUS_CD` IN (`RECEIVED`, `INQUIRY_FAILED`, `WAITING_MATCH`) ⇔ `NEXT_RETRY_AT` NOT NULL. 상태는 NOT NULL이라 NULL 비교가 없다 (PYC-107 A, PYC-130 A)',
        '`WEBHOOK_PROCESSING_STATUS_CD` IN (`IGNORED`, `WAITING_MATCH`, `NEEDS_REVIEW`) ⇔ `WEBHOOK_PROCESSING_REASON_CD` NOT NULL (PYC-130 A)',
        '`WEBHOOK_PROCESSING_STATUS_CD` = `NEEDS_REVIEW`이면 `REVIEW_REQUIRED_AT` NOT NULL이고 `REVIEW_RESOLVED_AT` IS NULL. `REVIEW_RESOLVED_AT` NOT NULL ⇔ `REVIEW_RESOLVED_BY_ADMIN_USER_ID` NOT NULL, `REVIEW_RESOLVED_AT` NOT NULL이면 `REVIEW_REQUIRED_AT` NOT NULL (NULL이면 막는다) (PYC-130 A)',
        '`WEBHOOK_PROCESSING_STATUS_CD` = `SIGNATURE_INVALID` ⇔ `SIGNATURE_VERIFICATION_RESULT_CD` = `INVALID`. `WEBHOOK_PROCESSING_STATUS_CD` = `APPLIED`이면 `SIGNATURE_VERIFICATION_RESULT_CD` IN (`VALID`, `NOT_APPLICABLE`): 검증 전 행은 적용할 수 없다 (PYC-128 B)',
        '`WEBHOOK_VERIFICATION_METHOD_CD` = `NONE` ⇔ `SIGNATURE_VERIFICATION_RESULT_CD` = `NOT_APPLICABLE`. `SIGNATURE_VERIFICATION_RESULT_CD` = `PENDING`이면 `WEBHOOK_VERIFICATION_METHOD_CD` = `ISSUED_SECRET_VALUE`이고 `WEBHOOK_VERIFICATION_VALUE_HASH` NOT NULL (NULL이면 막는다) (PYC-128 B, PYC-134 A)',
        '`SIGNATURE_VERIFICATION_RESULT_CD` IN (`VALID`, `INVALID`) ⇔ `VERIFIED_AT` NOT NULL (PYC-134 A)',
        '`LAST_FAILURE_STAGE_CD` NOT NULL ⇔ `LAST_FAILURE_CODE_VAL` NOT NULL. `WEBHOOK_PROCESSING_STATUS_CD` = `INQUIRY_FAILED`이면 `LAST_FAILURE_STAGE_CD` NOT NULL (NULL이면 막는다) (PYC-131 A)',
        '`MATCHED_PAYMENT_REFUND_ID` NOT NULL이면 `MATCHED_PAYMENT_ID` NOT NULL (취소 ID가 NULL이면 통과) (PYC-133 A)'])

table(t='PAY_RECONCILIATION_RUN', ko='대사 실행', en='Reconciliation Run',
 desc='대상(PG / 적립금 / 예치금) × 업체 × 거래일 × 차수당 1행. 배치 실행 이력(`BAT`)과 별개의 업무 기록이다 (7-3 B, 7-4 A).',
 basis='1-6 A, 7-3 B, 7-4 A, 11-2 A', pk='대리 PK `AUTO_INCREMENT`', cache='-',
 delete='실행 일자 + 5년(정책값 `PAYMENT_POLICY.RECON_RETENTION`) 뒤 불일치 행과 함께 나눠서 DELETE (11-2 A)', part='없음', keep='5년',
 cols=[
 ('식별', [
  ('RECONCILIATION_RUN_ID','대사 실행 고유 식별 번호','Reconciliation Run Unique Identifier',ID,'N','','PK',''),
  cd('RECONCILIATION_TARGET_CD','대사 대상 코드','Reconciliation Target Code',desc='7-4 A.'),
  pgcd(null='Y',desc='대상이 PG일 때만.'),
  ('TRANSACTION_DT','대사 거래 일자','Reconciled Transaction Date','DATE','N','','UK1',''),
  ('RUN_SN','실행 차수','Run Sequence','INT','N','1','UK1','같은 날을 다시 돌리면 증가.'),
 ]),
 ('실행', [
  cd('RECONCILIATION_RUN_STATUS_CD','대사 실행 상태 코드','Reconciliation Run Status Code'),
  ('STARTED_AT','시작 일시','Started At',TS,'N','','',''),
  ('FINISHED_AT','종료 일시','Finished At',TS,'Y','','',''),
  ('MISMATCH_CNT','불일치 건수','Mismatch Count','INT','N','0','CK (>= 0)',''),
 ]),
 ('원본 파일·합계', [
  ('SOURCE_FILE_NM','PG 거래 파일명','PG Transaction File Name','VARCHAR(255)','Y','','','원본은 파일 보관소 (7-3 B).'),
  ('SOURCE_FILE_HASH','PG 거래 파일 해시 (SHA-256)','PG Transaction File Hash','BINARY(32)','Y','','',''),
  ('OUR_TRANSACTION_CNT','우리 거래 건수','Our Transaction Count','INT','Y','','',''),
  ('PG_TRANSACTION_CNT','PG 거래 건수','PG Transaction Count','INT','Y','','',''),
  amt('OUR_APPROVED_TOTAL_AMT','우리 승인 합계','Our Approved Total Amount',null='Y',d='',ck=''),
  amt('OUR_CANCELED_TOTAL_AMT','우리 취소 합계','Our Canceled Total Amount',null='Y',d='',ck=''),
  amt('PG_APPROVED_TOTAL_AMT','PG 승인 합계','PG Approved Total Amount',null='Y',d='',ck=''),
  amt('PG_CANCELED_TOTAL_AMT','PG 취소 합계','PG Canceled Total Amount',null='Y',d='',ck=''),
 ]),
 ],
 idx=['UK `UK_PAY_RECONCILIATION_RUN_TARGET` (함수 UK: `RECONCILIATION_TARGET_CD`, `(COALESCE(PG_CD, \'\'))`, `TRANSACTION_DT`, `RUN_SN`). 적립금·예치금 대사 행은 `PG_CD`가 NULL이라 일반 UK면 MySQL이 중복 검사에서 빼므로, 빈 문자열로 바꿔 넣어 세 대상 모두 중복을 막는다 (7-4 A, PYC-149 A)'],
 check=['`RECONCILIATION_TARGET_CD` = `PG` ⇔ `PG_CD` NOT NULL (7-4 A)'])

table(t='PAY_RECONCILIATION_MISMATCH', ko='대사 불일치', en='Reconciliation Mismatch',
 desc='대사에서 찾은 불일치 1건당 1행. 양쪽 값과 해결 상태·방법을 남긴다 (7-3 B, 7-4 A). 결제·회원·주문 ID는 FK 없이 둔다.',
 basis='5-7 A, 6-4 A, 6-8 A, 7-3 B, 7-4 A, 11-2 A, 12-5 C', pk='대리 PK `AUTO_INCREMENT`', cache='-',
 delete='실행 행과 함께 나눠서 DELETE', part='없음', keep='5년',
 cols=[
 ('식별', [
  ('RECONCILIATION_MISMATCH_ID','대사 불일치 고유 식별 번호','Reconciliation Mismatch Unique Identifier',ID,'N','','PK',''),
  fk('RECONCILIATION_RUN_ID','대사 실행 식별 번호','Reconciliation Run Identifier','PAY_RECONCILIATION_RUN','N','IX',''),
  cd('MISMATCH_TYPE_CD','불일치 유형 코드','Mismatch Type Code',n=30),
 ]),
 ('해결', [
  cd('MISMATCH_RESOLUTION_STATUS_CD','불일치 해결 상태 코드','Mismatch Resolution Status Code'),
  cd('MISMATCH_RESOLUTION_METHOD_CD','불일치 해결 방법 코드','Mismatch Resolution Method Code','Y','',30),
  ('RESOLVED_AT','해결 일시','Resolved At',TS,'Y','','',''),
  fk('RESOLVER_ADMIN_USER_ID','해결 관리자 식별 번호','Resolver Administrator Identifier','SYS_ADMIN_USER','Y','','수동 해소만.'),
  ('RESOLUTION_MEMO_CN','해결 메모','Resolution Memo','VARCHAR(667)','Y','','',''),
 ]),
 ('대상', [
  ref('PAYMENT_ID','관련 결제 식별 번호','Related Payment Identifier'),
  ref('PAYMENT_CANCEL_ID','관련 결제 취소 식별 번호','Related Payment Cancellation Identifier'),
  ref('MEMBER_ID','관련 회원 식별 번호','Related Member Identifier',desc='적립금·예치금 대사 (7-4 A).'),
  ref('ORDER_ID','관련 주문 식별 번호','Related Order Identifier'),
  ('PG_TRANSACTION_NO','PG 결제 키 (결제 단위 거래번호)','PG Payment Key (Payment-Level Transaction Number)','VARCHAR(200)','Y','','','결제 행과 같은 뜻 (PYC-75 A).'),
 ]),
 ('비교 값', [
  amt('OUR_AMT','우리 쪽 금액','Our Amount',null='Y',d='',ck=''),
  amt('COUNTERPART_AMT','상대 쪽 금액','Counterpart Amount',null='Y',d='',ck='',desc='PG 값, 또는 내부 대사의 비교 대상 값 (원장 합계 등).'),
  ('OUR_STATUS_VAL','우리 쪽 상태','Our Status','VARCHAR(30)','Y','','',''),
  ('COUNTERPART_STATUS_VAL','상대 쪽 상태','Counterpart Status','VARCHAR(30)','Y','','',''),
 ]),
 ],
 idx=['IX `IX_PAY_RECONCILIATION_MISMATCH_RECONCILIATION_RUN_ID` (FK)', 'IX 미해결 감시 (함수 인덱스: 미해결 행만 `CREATED_AT`, 7-3 B)', 'IX `PAYMENT_ID`, `MEMBER_ID`, `ORDER_ID`, `PG_TRANSACTION_NO`', 'IX `IX_PAY_RECONCILIATION_MISMATCH_RESOLVER_ADMIN_USER_ID` (FK)'],
 check=['해결 상태가 미해결이 아니면 `MISMATCH_RESOLUTION_METHOD_CD`, `RESOLVED_AT` NOT NULL', '`MANUALLY_RESOLVED`이면 `RESOLVER_ADMIN_USER_ID` NOT NULL'])

table(t='PAY_PG_INCIDENT', ko='PG 장애 기록', en='PG Incident Record',
 desc=('PG 장애(또는 PG가 미리 공지한 점검) 1건당 1행. 감지는 자동, 등록·조치는 운영자가 하고 그 조치를 남긴다 (7-5 A). '
       '영향 수단이 여럿이면 수단마다 행을 나눈다 [제안] (PYC-116 B). 개별 전환·숨김·원복은 관리자 작업 로그에 장애 식별 번호와 함께 남긴다. '
       '영향 결제는 결제 행의 PG와 승인 요청 일시로 후보를 고르고, 호출 로그(PG, 영향 API, 호출 일시, 결제 ID)로 실제 영향을 확인한다 (PYC-121 C, 7-5 A 변경).'),
 basis='7-5 A, 7-6 B, 컬럼 검토 PYC-114~PYC-121', pk='대리 PK `AUTO_INCREMENT`', cache='-',
 delete='논리 삭제', part='없음', keep='논리 삭제 뒤 1년', ldel=True,
 cols=[
 ('식별', [
  ('PG_INCIDENT_ID','PG 장애 고유 식별 번호','PG Incident Unique Identifier',ID,'N','','PK',''),
  pgcd(),
  cd('INCIDENT_TYPE_CD','장애 유형 코드','Incident Type Code',desc='예기치 않은 장애 / PG가 미리 공지한 점검 (PYC-119 A).'),
  cd('AFFECTED_PAYMENT_METHOD_CD','영향 결제 수단 코드','Affected Payment Method Code','Y','전체면 NULL. 영향 수단이 여럿이면 수단마다 행을 나눈다 [제안] (PYC-116 B).',ck='CK (`PAYMENT_METHOD_CD` 값 목록)'),
  cd('AFFECTED_EASY_PAY_PROVIDER_CD','영향 간편결제사 코드','Affected Easy Pay Provider Code','Y',
     '영향 수단이 간편결제이고 특정 간편결제사만 장애일 때 (예: 카카오페이만). 간편결제 전체면 NULL. PG 설정 라우팅 행의 간편결제사와 같은 단위 (PYC-116 B).',ck='CK (`EASY_PAY_PROVIDER_CD` 값 목록)'),
 ]),
 ('영향 기능', [
  cd('AFFECTED_OPERATION_SCOPE_CD','영향 기능 범위 코드','Affected Operation Scope Code',
     desc='등록할 때 미확인으로 두고, 기능이 확인되면 일부 / 전체로 바꾼다 (PYC-115 A).'),
  ('AFFECTED_OPERATIONS_JSON','영향 기능 목록','Affected PG Operations','JSON','Y','','CK (일부일 때만 NOT NULL)',
   '범위가 일부일 때 영향 API 목록. 값은 `PG_API_TYPE_CD`(5분 집계·호출 로그와 같은 코드). 예: `[{"type":"API","code":"APPROVE"},{"type":"API","code":"INQUIRY"}]`. 빈 목록·중복·허용 코드는 애플리케이션이 쓸 때 검사한다 (PYC-115 A).'),
 ]),
 ('단계별 일시', [
  ('STARTED_AT','장애 시작 일시','Incident Started At',TS,'N','','','장애가 시작된 시각(지표로 거슬러 정한 값). 계획 점검은 공지된 시작 시각.'),
  ('DETECTED_AT','장애 감지 일시','Incident Detected At',TS,'N','','',
   '감시 알림이 처음 온 시각, 또는 운영자가 PG 공지·문의로 처음 안 시각. 계획 점검은 공지를 받은 시각이라 시작보다 앞설 수 있어 시작과의 순서 CHECK는 걸지 않는다 (PYC-114 A, PYC-119 A).'),
  ('ACKNOWLEDGED_AT','장애 대응 접수 일시','Incident Acknowledged At',TS,'Y','','','담당 관리자가 대응을 맡은 시각. 담당 관리자 식별 번호와 함께 채운다. 접수 전이면 NULL (PYC-114 A).'),
  ('FIRST_MITIGATED_AT','최초 조치 적용 일시','First Mitigation Applied At',TS,'Y','','',
   '첫 전환·수단 숨김이 실제로 적용된 시각. 조치 전·조치 없음이면 NULL. 저장 실패나 시도는 관리자 작업 로그에 남긴다 (PYC-114 A).'),
  ('SERVICE_RESTORED_AT','고객 결제 기능 복구 일시','Customer Payment Service Restored At',TS,'Y','','',
   '중단된 고객 결제가 다시 된다고 확인한 시각(대체 PG 승인 성공 등). 원래 PG보다 먼저 복구될 수 있어 종료 일시와의 순서 CHECK는 걸지 않는다. 미복구이거나 조회 전용 장애처럼 결제 중단이 없으면 NULL (PYC-114 A).'),
  ('ENDED_AT','장애 종료 일시','Incident Ended At',TS,'Y','','','원래 PG의 영향 기능이 복구됐다고 확인한 시각 (PYC-114 A).'),
  ('FOLLOW_UP_COMPLETED_AT','장애 후속 처리 확인 완료 일시','Incident Follow-Up Completed At',TS,'Y','','',
   '종료 뒤 결과 불명·미처리 결제 점검을 마친 시각. 남은 건이 처음부터 0건이어도 확인 시각을 남긴다. 점검 전이거나 남은 건이 있으면 NULL (PYC-114 A).'),
 ]),
 ('감지·조치', [
  cd('INCIDENT_DETECTION_METHOD_CD','장애 감지 방법 코드','Incident Detection Method Code'),
  ('DETECTION_EVIDENCE_JSON','장애 감지 근거','Incident Detection Evidence','JSON','Y','','CK (자동 감지면 NOT NULL)',
   '감지 당시 값의 스냅샷: 집계 구간, 지표, 표본 수, 관측값, 당시 기준값. 예: 20:10~20:15 카드 승인 100건 중 실패 40건, 관측 40%, 기준 20%. 기준값이 바뀌거나 5분 집계(3년)가 지워져도 판단 근거가 남는다. PG 공지·수동은 정량 근거가 없으면 NULL (PYC-117 A).'),
  ('INCIDENT_ACTION_CD','장애 조치 코드','Incident Action Code','VARCHAR(20)','N',"'PENDING'",'CK (값 목록)',
   '대표 조치. 등록할 때 결정 전, 조치하지 않기로 하면 조치 없음. 여러 조치(전환 + 숨김, 원복)의 실행자·시각·설정값은 관리자 작업 로그에서 본다 (PYC-118 B, 7-5 A).'),
  fk('HANDLER_ADMIN_USER_ID','담당 관리자 식별 번호','Handler Administrator Identifier','SYS_ADMIN_USER','Y',''),
 ]),
 ('사후 보고', [
  ('PG_INCIDENT_NO','PG 장애 접수 번호','PG-Side Incident Number','VARCHAR(100)','Y','','','PG가 부여한 장애 번호. PG 장애 보고서를 같은 사건에 잇는다. 내부 감지나 번호 없는 공지면 NULL (PYC-120 B).'),
  ('ROOT_CAUSE_CN','확인된 장애 원인','Confirmed Root Cause','VARCHAR(334)','Y','','','원인을 확인하면 적는다. 최초 관측(승인 타임아웃)과 다를 수 있다 (PYC-120 B).'),
  ('IMPACT_SUMMARY_JSON','장애 영향 집계 확정값','Confirmed Incident Impact Summary','JSON','Y','','',
   '보고를 확정할 때 집계 기준·기간과 호출 실패 수, 영향 확인 결제 수, 결과 불명으로 넘어간 결제 수를 남긴다(재시도 호출과 결제 수를 나눔). 호출 로그(12개월)가 지워진 뒤에도 영향 건수가 남는다 (PYC-120 B).'),
  ('MEMO_CN','메모','Memo','VARCHAR(1334)','Y','','',''),
 ]),
 ],
 idx=['IX (`PG_CD`, `STARTED_AT`)', 'IX `IX_PAY_PG_INCIDENT_HANDLER_ADMIN_USER_ID` (FK)'],
 check=['`ENDED_AT` IS NULL OR `ENDED_AT` >= `STARTED_AT`',
        '`ACKNOWLEDGED_AT` IS NULL OR `ACKNOWLEDGED_AT` >= `DETECTED_AT` (PYC-114 A)',
        '`FOLLOW_UP_COMPLETED_AT` NOT NULL이면 `ENDED_AT` IS NOT NULL AND `FOLLOW_UP_COMPLETED_AT` >= `ENDED_AT` (종료가 NULL이면 막음, PYC-114 A)',
        '`AFFECTED_OPERATION_SCOPE_CD` = `SPECIFIED` ⇔ `AFFECTED_OPERATIONS_JSON` IS NOT NULL (PYC-115 A)',
        '`AFFECTED_EASY_PAY_PROVIDER_CD` NOT NULL이면 `AFFECTED_PAYMENT_METHOD_CD` = `EASY_PAY` (수단이 NULL이면 막음, PYC-116 B)',
        '`INCIDENT_DETECTION_METHOD_CD` = `AUTO_ALERT`이면 `DETECTION_EVIDENCE_JSON` IS NOT NULL (PYC-117 A)',
        '`ENDED_AT` NOT NULL이면 `INCIDENT_ACTION_CD` <> `PENDING` (PYC-118 B)',
        '`INCIDENT_TYPE_CD` = `PLANNED_MAINTENANCE`이면 `INCIDENT_DETECTION_METHOD_CD` = `PG_NOTICE` (PYC-119 A)'])

table(t='PAY_PG_METRIC_5MIN', ko='PG 성능 5분 집계', en='PG Performance 5-Minute Metric',
 desc='PG × 수단 × API 종류 × 5분당 1행. DB 배치(MySQL Event Scheduler 저장 프로시저)가 호출 로그에서 집계한다 (MY-12 A). 로그보다 오래 남겨 장기 비교에 쓴다 (7-6 B).',
 basis='7-6 B, 7-5 A, 선행 11', pk='복합 PK (`PG_CD`, `PAYMENT_METHOD_SCOPE_CD`, `PG_API_TYPE_CD`, `AGGREGATION_START_AT`)', cache='-',
 delete='삭제하지 않음 (집계). 파티션 단위로 제거', part='월 단위 `RANGE COLUMNS` 파티션 (집계 시작 일시 `AGGREGATION_START_AT`, PK에 이미 있음). Event Scheduler 저장 프로시저가 매월 1일 3개월 뒤 파티션을 더하고 보관 기간이 지난 파티션을 지우며, 끝에 `MAXVALUE` 안전 파티션을 둔다 (PYC-153 A, 주문 OC-255 A·회원 C-237 A와 같음). 보관 기간은 기록한 달의 말일부터 세고, 매월 1일 작업이 (파티션 달 말일 + 보관 기간) < 오늘인 파티션을 지운다 (PYC-197 A, 배치 BT-30 A)', keep='집계한 달의 말일부터 3년 (정책값 `PAYMENT_POLICY.PG_PERF_AGG_RETENTION`, 기산 PYC-197 A)',
 cols=[
 ('식별', [
  pgcd(),
  cd('PAYMENT_METHOD_SCOPE_CD','집계 결제 수단 범위 코드','Aggregated Payment Method Scope Code',desc='결제 수단 6개(2차에 외부 상품권, PYC-216 A) + 수단과 무관한 API용 `ALL` + 수단 확정 전 `UNDETERMINED`. 호출 로그의 같은 컬럼 값으로 묶는다 (PYC-108 A).'),
  cd('PG_API_TYPE_CD','PG API 종류 코드','PG API Type Code',n=30),
  ('AGGREGATION_START_AT','집계 시작 일시','Aggregation Start At',TS,'N','','PK','5분 단위.'),
 ]),
 ('지표', [
  ('CALL_CNT','호출 수','Call Count','INT','N','0','CK (>= 0)',''),
  ('SUCCESS_CNT','성공 수','Success Count','INT','N','0','CK (<= CALL_CNT)',''),
  ('TIMEOUT_CNT','시간 초과 수','Timeout Count','INT','N','0','CK (>= 0)',''),
  ('AVERAGE_ELAPSED_MILLISECOND_CNT','평균 응답 시간 (밀리초)','Average Elapsed Milliseconds','BIGINT','Y','','',''),
  ('P95_ELAPSED_MILLISECOND_CNT','95 백분위 응답 시간 (밀리초)','95th Percentile Elapsed Milliseconds','BIGINT','Y','','',''),
  ('FAILURE_CODE_COUNT_JSON','실패 코드별 건수','Failure Count by PG Result Code','JSON','Y','','','PG마다 코드가 달라 JSON 한 컬럼 (7-6 B).'),
 ]),
 ])

TABLE_GROUPS = [
 ('결제·환불', ['PAY_PAYMENT', 'PAY_REFUND_REQUEST', 'PAY_PAYMENT_REFUND']),
 ('적립금·예치금', ['PAY_POINT_LEDGER', 'PAY_DEPOSIT_LEDGER', 'PAY_DEPOSIT_WITHDRAWAL_REQUEST']),
 ('증빙', ['PAY_CASH_RECEIPT', 'PAY_TAX_INVOICE']),
 ('분쟁', ['PAY_CHARGEBACK']),
 ('설정', ['PAY_PG_SETTING']),
 ('연동·대사·감시', ['PAY_PG_API_LOG', 'PAY_PG_WEBHOOK_INBOX', 'PAY_RECONCILIATION_RUN', 'PAY_RECONCILIATION_MISMATCH', 'PAY_PG_INCIDENT', 'PAY_PG_METRIC_5MIN']),
]

def vals(*v): return [(a, b, c, d, i) for i, (a, b, c, d) in enumerate(v, 1)]
METHOD = vals(('CARD','카드','Card','PG 결제창'),('ONE_CLICK','원클릭 (저장 카드)','One-Click Saved Card','빌링키 결제'),('EASY_PAY','간편결제','Easy Pay','제공사 코드 필수'),
              ('VIRTUAL_ACCOUNT','가상계좌','Virtual Account',''),('ACCOUNT_TRANSFER','계좌이체','Account Transfer',''),('MOBILE_PHONE','휴대폰 결제','Mobile Phone Payment','1-4 A'),('GIFT_CERTIFICATE','외부 상품권','External Gift Certificate','PG 결제창의 문화상품권 등. 상품권 종류는 PG 응답 원문 로그에만 남긴다. 2차 (PYC-216 A, 회원 45-2)'))
# 카드사·휴대폰 통신사는 회원 공통코드 그룹(`CARD_COMPANY` 1004, `MOBILE_CARRIER` 1024)을 그대로 쓴다: 값·순서·이름을 회원에 맞춤 (2026-12-05 사용자 답 2 A, 전에는 `KB`·`NH`·`LGU`·`MVNO`)
CARD_CO = vals(('SHINHAN','신한카드','Shinhan Card',''),('SAMSUNG','삼성카드','Samsung Card',''),('KB_KOOKMIN','KB국민카드','KB Kookmin Card',''),('HYUNDAI','현대카드','Hyundai Card',''),
               ('LOTTE','롯데카드','Lotte Card',''),('HANA','하나카드','Hana Card',''),('WOORI','우리카드','Woori Card',''),('BC','BC카드','BC Card',''),('NH_NONGHYUP','NH농협카드','NH Nonghyup Card',''),
               ('OTHER','기타','Other','해외 카드 등 [확인 필요: 계약 PG]'))
API = vals(('AUTHENTICATE','인증','Authenticate',''),('APPROVE','승인','Approve',''),('BILLING_APPROVE','빌링 승인','Billing Approve','원클릭'),('INQUIRY','조회','Inquiry','3-5 C, 3-7 A'),
           ('CANCEL','취소','Cancel',''),('VIRTUAL_ACCOUNT_ISSUE','가상계좌 발급','Virtual Account Issue',''),('CASH_RECEIPT_ISSUE','현금영수증 발급','Cash Receipt Issue',''),
           ('CASH_RECEIPT_CANCEL','현금영수증 취소','Cash Receipt Cancel',''),('ESCROW_SHIPMENT_REGISTER','에스크로 배송 등록','Escrow Shipment Register','6-9 A'),('BILLING_KEY_DELETE','빌링키 삭제','Billing Key Delete','회원 47-1 A'))
CONFIRM_ROUTE = vals(('SYNC_RESPONSE','동기 응답','Synchronous Response','우리가 승인 API(빌링 승인 포함)를 호출하고 바로 받은 응답으로 확정. 카드 승인·거절, PG 부정 결제 거절 등. 응답 시간이 넘어 결과 불명이 되면 이 값이 아니다 (3-5 C)'),
  ('BROWSER_RETURN','결제창 복귀','Browser Return','결제창이 실패 결과를 들고 브라우저를 실패 URL로 돌려보낸 것으로 확정. 고객 중단, 인증 실패, 카드사 거절. 고객이 조작할 수 있으므로 실패만 확정하고, 성공해서 돌아오면 승인 요청으로 이어져 동기 응답이 된다 (3-5 C, PYC-44 A)'),
  ('WEBHOOK','웹훅 뒤 조회','Webhook then Inquiry','웹훅을 받고 그 결제를 PG에 조회해 확정. 가상계좌 입금, 비동기 간편결제 결과 등. 웹훅 내용을 그대로 적용하지 않는다 (3-5 C, 7-2 A)'),
  ('RECONCILIATION_INQUIRY','대사 뒤 조회','Reconciliation then Inquiry','거래 대사가 찾은 건을 조회해 반영. 웹훅 유실, 상태 어긋남 등. 웹훅 유실 건을 센다 (7-3 B, PYC-28 A)'),
  ('PG_INQUIRY','PG 조회','PG Inquiry','우리가 PG에 조회해 확정. 결과 불명 조회 배치, 응답 시간 초과 뒤 바로 한 조회, 가상계좌 만료 전 조회, 이상 승인 확인 (3-7 A, 4-2 A)'),
  ('INTERNAL_DECISION','우리 판정','Internal Decision','PG를 부르지 않고 우리 규칙으로 끝냄: 금액 불일치, 부정 결제 차단, 한도 초과, 주문 만료, 승인 제한 시간, 새 시도로 대체 등. 실패·만료만 가능 (PYC-29 A, PYC-41 B, PYC-46 A)'),
  ('MANUAL','수동','Manual','운영자가 PG 문의 등으로 판단해 확정. 확정 사유와 예외 수동 처리(완료 일시, 처리 관리자)가 있어야 한다 (3-2 C, 3-7 A, PYC-48 A)'))
CODES = {
 'PAYMENT_PURPOSE_CD': vals(('ORDER','주문 결제','Order Payment','주문당 승인 1건 UK 대상 (2-2 C)'),('ADDITIONAL','추가 결제','Additional Payment','교환 배송비 등 (5-10 A)')),
 'PAYMENT_STATUS_CD': vals(('READY','준비 (미결제)','Ready (Unpaid)','PG 호출 전 (2-1 A). 업무 용어 병기 (PYC-31 A)'),('AUTHENTICATED','인증 완료 (미결제)','Authenticated (Unpaid)','3-3 A'),('WAITING_DEPOSIT','입금 대기 (미결제)','Waiting for Deposit (Unpaid)','가상계좌 (4-1 A)'),
   ('APPROVED','승인 (결제 완료)','Approved (Paid)','취소 여부는 취소 상태로 본다 (3-1 B)'),('FAILED','실패 (결제 실패)','Failed (Payment Failed)','끝 상태'),('UNKNOWN','결과 불명 (확인 중)','Unknown (Checking)','PG 조회로 확정 (3-7 A)'),('EXPIRED','만료 (결제 기한 경과)','Expired (Payment Deadline Passed)','끝 상태. 조회로 승인이 확인되면 승인으로 바꾼 뒤 자동 취소 (3-5 C, 3-8 A)')),
 'PAYMENT_DISPLAY_STATUS_CD': vals(('UNPAID','미결제','Unpaid','상태 준비·인증 완료·입금 대기'),('CHECKING','확인 중','Checking','상태 결과 불명'),('FAILED','결제 실패','Payment Failed','상태 실패'),
   ('EXPIRED','결제 기한 만료','Payment Expired','상태 만료. 환불이 없으므로 "취소"라고 부르지 않는다'),('REFUND_PENDING','환불 처리 중','Cancellation Pending','승인이고 취소 처리 중 금액 > 0'),
   ('REFUNDED','전체 환불','Fully Canceled','승인이고 PG 취소 누계 + PG 밖 환불 누계 = 승인 금액'),('PARTIALLY_REFUNDED','부분 환불','Partially Canceled','승인이고 취소·환불 누계 > 0'),('PAID','결제 완료','Paid','그 밖의 승인')),
 'PAYMENT_REFUND_STATUS_CD': vals(('NONE','취소 없음','None',''),('PARTIAL','부분 취소','Partially Canceled',''),('FULL','전액 취소','Fully Canceled','')),
 'PAYMENT_FAILURE_REASON_CD': vals(
   ('USER_ABORTED','고객 중단','User Aborted','고객이 결제창을 닫거나 결제를 그만둠 (PG가 중단 결과를 줌) · `ATTR1` FAILED · `ATTR2` CUSTOMER_ACTION'),
   ('PG_DECLINED','PG·카드사 거절','Declined','PG·카드사가 승인을 거절 (한도 초과, 잔액 부족, 정지 카드 등) · `ATTR1` FAILED · `ATTR2` PG_DECLINE'),
   ('AUTHENTICATION_FAILED','인증 실패','Authentication Failed','카드 비밀번호·본인 인증 실패 · `ATTR1` FAILED · `ATTR2` PG_DECLINE'),
   ('SAVED_CARD_INVALID','저장 카드 사용 불가','Saved Card Invalid','원클릭(빌링) 승인이 카드 해지·유효기간 만료로 거절됨. PG 실패 코드를 PG 설정 `PAY_PG_SETTING`의 코드 대응 행으로 바꿔 판단 (8-2 B, PYC-37 A) · `ATTR1` FAILED · `ATTR2` PG_DECLINE'),
   ('CARRIER_LIMIT_EXCEEDED','통신사 한도 초과','Carrier Limit Exceeded','휴대폰 결제가 통신사 한도를 넘어 거절됨 (9-4 A) · `ATTR1` FAILED · `ATTR2` PG_DECLINE'),
   ('AMOUNT_MISMATCH','금액 불일치','Amount Mismatch','인증 금액이 요청 금액과 달라 승인을 부르지 않음 (3-3 A) · `ATTR1` FAILED · `ATTR2` MERCHANT_RULE'),
   ('FDS_BLOCKED','부정 결제 차단','Fraud Blocked','우리 부정 결제 판정이 차단이라 PG를 부르지 않음 (9-1 A) · `ATTR1` FAILED · `ATTR2` MERCHANT_RULE'),
   ('ATTEMPT_LIMIT_EXCEEDED','시도 한도 초과','Attempt Limit Exceeded','주문당 시도 상한이나 회원·카드·IP별 실패 횟수 한도를 넘어 PG를 부르지 않음 (9-2 A) · `ATTR1` FAILED · `ATTR2` MERCHANT_RULE'),
   ('MINOR_LIMIT_EXCEEDED','미성년 월 한도 초과','Minor Monthly Limit Exceeded','미성년 회원의 그 달 사용액이 한도를 넘어 PG를 부르지 않음 (9-4 A) · `ATTR1` FAILED · `ATTR2` MERCHANT_RULE'),
   ('PAYMENT_METHOD_MISMATCH','조건 결제 수단 불일치','Payment Method Mismatch','결제 수단 조건 할인의 조건 수단과 실제 수단이 달라 승인하지 않음 (10-4 B) · `ATTR1` FAILED · `ATTR2` MERCHANT_RULE'),
   ('DUPLICATE_PAYMENT','이미 결제된 주문','Duplicate Payment','승인 전 검사에서 같은 주문의 진행 결제가 이미 있음 (2-2 C) · `ATTR1` FAILED · `ATTR2` MERCHANT_RULE'),
   ('DEPOSIT_DEADLINE_PASSED','입금 기한 경과','Deposit Deadline Passed','가상계좌 입금 기한이 지나 PG 조회로 입금이 없음을 확인 (4-2 A) · `ATTR1` EXPIRED · `ATTR2` DEADLINE'),
   ('APPROVAL_TIME_LIMIT_PASSED','승인 제한 시간 경과','Approval Time Limit Passed','인증 뒤 PG 승인 제한 시간이 지나 PG를 부르지 않고 만료 (PYC-17 B) · `ATTR1` EXPIRED · `ATTR2` DEADLINE'),
   ('ADDITIONAL_PAYMENT_TIMEOUT','추가 결제 미완료 만료','Additional Payment Timeout','생성 + 정책값 `PAYMENT_POLICY.ADDITIONAL_PAYMENT_TIMEOUT` 시간이 지난 추가 결제 행 (PYC-17 B) · `ATTR1` EXPIRED · `ATTR2` DEADLINE'),
   ('ORDER_EXPIRED','주문 만료','Order Expired','주문이 만료(기한 경과, 새 주문으로 대체)되어 결제 행도 함께 만료. 승인 요청 일시가 있는 인증 완료 행이 있는 주문은 만료 배치가 건너뜀 (2-1 A, PYC-26 A, PYC-102 B) · `ATTR1` EXPIRED · `ATTR2` DEADLINE'),
   ('REPLACED_BY_NEW_ATTEMPT','새 시도로 대체','Replaced by New Attempt','같은 주문에 새 결제 행을 만들 때 준비·인증 완료 행을 만료(승인 요청 일시가 있는 인증 완료 행이 있으면 새 시도를 거절, PYC-102 B). 입금 대기는 PG 발급 취소가 성공한 뒤 (가상계좌 은행 변경 포함, 4-1 A, PYC-34 A, PYC-35 A) · `ATTR1` EXPIRED · `ATTR2` REPLACEMENT'),
   ('ADDITIONAL_PAYMENT_CAUSE_WITHDRAWN','추가 결제 원인 철회','Additional Payment Cause Withdrawn','클레임 철회나 주문 변경 취소로 추가 결제가 필요 없어져 준비·인증 완료 행을 바로 만료 (5-10 A, PYC-38 A) · `ATTR1` EXPIRED · `ATTR2` REPLACEMENT'),
   ('PG_ERROR','PG 오류','PG Error','PG 장애·오류 응답 (응답이 아예 없으면 실패가 아니라 결과 불명) · `ATTR1` FAILED · `ATTR2` ERROR_OTHER'),
   ('OTHER','기타','Other','다른 값에 맞지 않음. 세부 원인은 PG 실패 코드·메시지에 남김. 비율을 감시해 반복되면 새 값으로 올림 (PYC-43 A) · `ATTR1` ALL · `ATTR2` ERROR_OTHER')),
 'MANUAL_CHECK_REASON_CD': vals(
   ('DEPOSIT_CORRECTION','은행 입금 정정','Bank Deposit Correction','승인된 가상계좌 입금을 은행이 정정·취소함. 돈 없이 결제 완료된 주문이 출고될 수 있어 가장 급하다. 운영자는 주문 출고를 막고 PG와 입금 사실을 확인한다 (4-2 A) · `ATTR2` MONEY_RISK'),
   ('DEPOSIT_AMOUNT_MISMATCH','설정과 다른 입금 금액','Deposit Amount Mismatch','가상계좌에 설정과 다른 금액이 들어와 이상 승인(사유 `AMOUNT_MISMATCH`, 승인 금액 = 실제 입금액)으로 둠. 주문은 결제 완료가 되지 않는다. 운영자는 고객에게 환불 계좌를 받아 취소 행으로 전액 돌려주고 다시 결제를 안내한다 (4-3 A, PYC-71 A) · `ATTR2` MONEY_RISK'),
   ('INQUIRY_LIMIT_EXCEEDED','조회 한도 초과','Inquiry Limit Exceeded','결과 불명을 최대 횟수까지 조회해도 확정되지 않음. 운영자는 PG에 문의해 수동 확정한다 (3-7 A, PYC-48 A) · `ATTR2` STATUS_UNCERTAIN'),
   ('STATUS_MISMATCH','PG 상태 불일치','PG Status Mismatch','`PG_PAYMENT_STATUS_RAW_VAL`과 우리 상태가 어긋남. 운영자는 PG에 다시 조회해 반영하거나 취소를 들여온다 (PYC-16 A) · `ATTR2` STATUS_UNCERTAIN'),
   ('PG_CODE_UNMAPPED','PG 코드 대응 없음','PG Code Unmapped','PG 결제 상태나 실패 코드가 PG 코드 대응 테이블에 없어 처리하지 못함. 운영자는 대응을 더한 뒤 같은 코드로 걸린 행을 다시 처리한다 (PYC-2 B, PYC-55 A) · `ATTR2` STATUS_UNCERTAIN'),
   ('PG_CONSOLE_CANCEL_CHECK_FAILED','PG 관리자 화면 취소 들여오기 CHECK 위반','PG Console Cancel Import Check Failed','대사가 찾은 PG 관리자 화면 취소를 취소 행으로 들여오다 CHECK에 걸림(잔액 초과 등). 운영자는 금액을 맞춰 들여오거나 PG 쪽을 바로잡는다 (5-7 A) · `ATTR2` EXTERNAL_SYNC'),
   ('ESCROW_REGISTRATION_FAILED','에스크로 배송 등록 실패','Escrow Delivery Registration Failed','결제대금예치 배송 등록 재시도가 정책값 `PAYMENT_POLICY.ESCROW_REGISTRATION_RETRY_MAX` 횟수를 넘음. 등록하지 않으면 구매 확정과 정산이 막힌다. 운영자는 송장을 확인해 PG에 직접 등록한다 (6-9 A, PYC-53 A) · `ATTR2` EXTERNAL_SYNC'),
   ('CUSTOMER_INQUIRY','고객 문의','Customer Inquiry','고객센터 문의(예: 돈은 빠졌는데 주문이 안 됨)로 운영자가 결제 행을 확인·수동 확정함 (PYC-48 A, PYC-54 A) · `ATTR2` INQUIRY_OTHER'),
   ('OTHER','기타','Other','다른 값에 맞지 않음. 내용은 수동 확정 사유나 관리자 작업 로그에 남긴다. 늘면 새 값으로 올린다 (PYC-43 A와 같은 기준) · `ATTR2` INQUIRY_OTHER')),
 'REFUND_MANUAL_CHECK_REASON_CD': vals(('RETRY_LIMIT_EXCEEDED','재시도 한도 초과','Retry Limit Exceeded','5-9 A'),('REFUND_DUE_APPROACHING','환급 기한 임박','Refund Due Approaching','환불 계좌를 받지 못함 (4-4 A)'),('OTHER','기타','Other','')),
 'RESULT_CONFIRM_ROUTE_CD': CONFIRM_ROUTE,
 'BEFORE_ABNORMAL_APPROVAL_RESULT_CONFIRM_ROUTE_CD': CONFIRM_ROUTE,
 'PAYMENT_METHOD_CD': METHOD,
 'PAYMENT_METHOD_SCOPE_CD': vals(*[(v[0], v[1], v[2], v[3]) for v in METHOD], ('ALL','전체 (수단 무관)','All','현금영수증 발급 등'),
   ('UNDETERMINED','수단 확정 전','Undetermined','결제 행의 수단이 아직 없을 때의 호출 (PYC-108 A)')),
 'EASY_PAY_PROVIDER_CD': vals(('NAVER_PAY','네이버페이','Naver Pay',''),('KAKAO_PAY','카카오페이','Kakao Pay',''),('TOSS_PAY','토스페이','Toss Pay',''),('PAYCO','페이코','PAYCO',''),('SAMSUNG_PAY','삼성페이','Samsung Pay','[확인 필요: 계약]'),('APPLE_PAY','애플페이','Apple Pay','PG가 카드로 돌려주면 수단은 `CARD`로 두고 이 값은 PG가 알려 줄 때만 (2-5 A, PYC-64 A) [확인 필요: 계약 PG 지원]')),
 'PAYMENT_WINDOW_TYPE_CD': vals(('PG_INTEGRATED','PG 통합 결제창','PG Integrated Window','주문서에서 고른 수단으로 PG 결제창을 열거나, PG 창(결제 위젯 등) 안에서 수단을 고름. 안에서 고르면 결제 수단은 결과 응답으로 채운다 (PYC-79 B). 가상계좌·계좌이체·휴대폰 결제 포함'),('DIRECT_CARD','카드사 바로 호출','Direct Card Issuer Call','주문서의 카드사 버튼으로 카드사 결제 앱을 바로 엶. 수단 `CARD`'),
   ('DIRECT_EASY_PAY','간편결제 바로 호출','Direct Easy Pay Call','주문서의 간편결제사 버튼으로 바로 엶. 수단 `EASY_PAY`'),('BILLING','빌링 (창 없음)','Billing (No Window)','원클릭. 저장한 빌링키로 서버가 승인 (8-2 B)')),
 'EASY_PAY_INNER_METHOD_CD': vals(('CARD','카드','Card',''),('MONEY','머니 (충전금)','Stored Money','현금성'),('POINT','포인트','Point',''),('ACCOUNT','계좌','Bank Account','현금성'),('MIXED','혼합','Mixed','카드 + 현금성')),
 'MID_PURPOSE_CD': vals(('GENERAL','일반','General',''),('BILLING','빌링','Billing','원클릭')),
 'SETTLEMENT_METHOD_CD': vals(('PG_SETTLEMENT','PG 정산 (하위가맹)','PG Settlement',''),('CARD_DIRECT','카드사 직정산 (직가맹)','Card Issuer Direct','가맹점번호 필수 (1-7 C)')),
 'CARD_COMPANY_CD': CARD_CO, 'CARD_ACQUIRER_CD': CARD_CO,
 'CARD_OWNER_TYPE_CD': vals(('PERSONAL','개인','Personal',''),('CORPORATE','법인','Corporate',''),('UNKNOWN','미확인','Unknown','PG가 구분하지 못함')),
 'CANCEL_TIME_CARD_ACQUIRE_STATUS_CD': vals(('READY','매입 전','Not Yet Acquired','승인 취소. 바로 사라짐'),('REQUESTED','매입 요청','Acquisition Requested',''),('COMPLETED','매입 완료','Acquired','카드사 환불. 며칠 걸림'),('CANCEL_REQUESTED','매입 취소 요청','Acquisition Cancel Requested',''),('CANCELED','매입 취소','Acquisition Canceled','')),
 'CARD_TYPE_CD': vals(('CREDIT','신용','Credit',''),('CHECK','체크','Check (Debit)',''),('GIFT','기프트','Gift','')),
 'INTEREST_FREE_TYPE_CD': vals(('NONE','아님','None',''),('FULL','전체 무이자','Full',''),('PARTIAL','부분 무이자','Partial','')),
 'INTEREST_FREE_FUNDER_CD': vals(('CARD_ISSUER','카드사','Card Issuer',''),('MERCHANT','가맹점 (우리 몰)','Merchant','수수료 추가'),('PG','PG','PG','')),
 'PAYMENT_AUTHENTICATION_PROVIDER_CD': vals(('ISSUER','카드사·PG','Card Issuer or PG',''),('EASY_PAY_PROVIDER','간편결제사','Easy Pay Provider',''),('MERCHANT','우리 몰','Merchant','결제 비밀번호')),
 'PAYMENT_AUTHENTICATION_METHOD_CD': vals(('APP_CARD','앱카드','App Card',''),('ISP','ISP','ISP',''),('SAFE_CLICK','안심클릭','Safe Click',''),('EASY_PAY','간편결제사 인증','Easy Pay Authentication',''),
   ('PAYMENT_PIN','결제 비밀번호','Payment PIN','원클릭 (회원 41-1 D)'),('NONE','비인증','None','[확인 필요: 계약 PG, 없으면 값에서 뺌]')),
 'MOBILE_CARRIER_CD': vals(('SKT','SK텔레콤','SK Telecom',''),('KT','KT','KT',''),('LG_UPLUS','LG유플러스','LG U+',''),
                          ('SKT_MVNO','SKT 알뜰폰','SKT MVNO','SKT 망을 빌려 쓰는 알뜰폰 [확인 필요: 계약 PG가 알뜰폰 망을 구분해 주는지]'),
                          ('KT_MVNO','KT 알뜰폰','KT MVNO','KT 망을 빌려 쓰는 알뜰폰 [확인 필요: 계약 PG가 알뜰폰 망을 구분해 주는지]'),
                          ('LG_UPLUS_MVNO','LG유플러스 알뜰폰','LG U+ MVNO','LG유플러스 망을 빌려 쓰는 알뜰폰 [확인 필요: 계약 PG가 알뜰폰 망을 구분해 주는지]')),
 'FDS_DECISION_CD': vals(('PASS','통과','Pass',''),('REVIEW','검토','Review','승인 뒤 주문 보류 `PAYMENT_REVIEW`'),('BLOCK','차단','Block','PG 호출 안 함')),
 'ESCROW_DELIVERY_REGISTER_STATUS_CD': vals(('PENDING','등록 대기','Pending','마지막 출고 전'),('REGISTERED','등록 완료','Registered',''),('FAILED','등록 실패','Failed','재시도 대상')),
 'ESCROW_CONFIRM_STATUS_CD': vals(('WAITING','확정 대기','Waiting',''),('CONFIRMED','구매 확정','Confirmed',''),('REJECTED','구매 거절','Rejected',''),('AUTO_CONFIRMED','자동 확정','Auto Confirmed','PG 기한 경과')),
 'ACCOUNT_HOLDER_VERIFICATION_RESULT_CD': vals(('MATCHED','일치','Matched','송금 가능'),('MISMATCHED','불일치','Mismatched','계좌 다시 받음'),('ERROR','조회 오류','Error','다시 조회')),
 'CASH_RECEIPT_ISSUE_ROUTE_CD': vals(('PG_AGENT','PG 대행 발급','PG Agent',''),('MERCHANT_DIRECT','자사 직접 발급','Merchant Direct','')),
 'PAYMENT_REFUND_REASON_CD': vals(('AMOUNT_MISMATCH_AUTO_CANCEL','금액 불일치 자동 취소','Amount Mismatch Auto Cancel','3-3 A. 가상계좌 금액 불일치 입금의 환불도 이 값 (PYC-71 A)'),('ABNORMAL_APPROVAL_AUTO_CANCEL','이상 승인 자동 취소','Abnormal Approval Auto Cancel','3-8 A'),('LATE_DEPOSIT_REFUND','만료 뒤 입금 환불','Late Deposit Refund','4-4 A'),('CHARGEBACK','차지백 인용','Chargeback Accepted','9-3 A'),('PG_CONSOLE_CANCEL','PG 관리자 화면 취소 들여오기','PG Console Cancel Import','5-7 A'),
   ('CUSTOMER_WITHDRAWAL_REFUND','고객 취소·청약철회 환불','Customer Withdrawal Refund','1차에 클레임 없이 받는 고객 출고 전 주문 전체 취소(키 `CANCEL:{주문 ID}:{결제 ID}`)와 청약철회 반품(키 `WITHDRAW:{주문 상품 ID}:{순번}`)의 환불. 클레임 ID는 NULL이고 2차에 클레임이 생기면 클레임 환불로 옮긴다 (PYC-218 A, 주문 OC-370 A·OC-371 A)'),
   ('OUT_OF_STOCK_REFUND','결품 환불','Out-of-Stock Refund','결품(피킹, 실사 부족, 입고 무산, 검수 양품 부족) 환불. 원인은 결품 처리 키 접두어로 가린다 (PYC-190 A). (출고 요청 상품, 결품 처리 키) 하나당 하나. `SHIPMENT_REQUEST_ITEM_ID`·`OUT_OF_STOCK_PROCESS_KEY_VAL` 필수 (PYC-103 B, PYC-157 A, PYC-158 A, 주문 OC-193 B)'),('MANUAL_ADJUSTMENT','운영자 조정','Manual Adjustment','')),
 'REFUND_REQUEST_STATUS_CD': vals(('REQUESTED','요청','Requested',''),('PROCESSING','처리 중','Processing',''),('COMPLETED','완료','Completed','세 수단 모두 지시 금액 = 완료 누계 (PYC-143 A)'),
   ('PARTIALLY_FAILED','일부 실패','Partially Failed','일부 이행이 확인됐고 남은 지급 경로가 실패해 사람이 처리해야 함. 예외 수동 처리 (PYC-140 A로 뜻을 좁힘)'),
   ('ON_HOLD','보류','On Hold','계좌 미확보, 실행 결과 미확정 등으로 다음 조치를 진행할 수 없음. 보류 사유·시작 일시 필수 (PYC-140 A)'),
   ('FAILED','실패','Failed','완료된 환불·복원 금액이 0이고 실행 결과를 확인한 뒤 최종 실패로 닫음. 일시 오류·결과 불명은 넣지 않음 (PYC-140 A)')),
 'REFUND_HOLD_REASON_CD': vals(('ACCOUNT_REQUIRED','환불 계좌 필요','Refund Account Required','PG 취소가 안 되고 송금할 계좌가 아직 없음'),
   ('EXECUTION_UNKNOWN','실행 결과 확인 대기','Execution Result Unknown','PG 취소나 송금의 실행 여부가 미확정. 새로 보내지 않고 기존 실행 결과를 먼저 조회. 예외 수동 처리로 넘긴 취소 행(실패·처리 필요 Y·예외 완료 일시 NULL)이 있어 운영자 처리를 기다릴 때도 이 사유 (PYC-167 A, PYC-170 A)'),
   ('DUE_BASE_UNCONFIRMED','환급 기산일 미확정','Refund Base Date Unconfirmed','기한 적용 대상인데 기산일을 정하지 못해 운영 확인 필요 (PYC-144 A). 결품 환불은 결제 완료 일자가 기산일이라 이 사유를 쓰지 않는다 (PYC-208 A)'),
   ('RECONCILIATION_REQUIRED','금액 대사 필요','Reconciliation Required','취소 행·원장 원천과 완료 누계가 맞지 않아 추가 실행을 멈춤 (PYC-143 A)')),
 'ADDITIONAL_PAYMENT_REASON_CD': vals(('EXCHANGE_DELIVERY_FEE','교환 배송비','Exchange Shipping Fee',''),('REMOTE_AREA_FEE','도서산간 추가 배송비','Remote Area Fee',''),('OVER_REFUND_RECOVERY','과다 환불 회수','Over-Refund Recovery','5-7 A'),
   ('RETURN_DELIVERY_FEE','반품 배송비','Return Shipping Fee','환불액에서 뺄 수 없는 반품 배송비 부족분. `CLAIM_ID` 필수 (클레임 CL-19 A, PYC-198 A)'),('REPAIR_FEE','수선비','Repair Fee','유상 수선비. `CLAIM_ID` 필수 (클레임 CL-30 A, PYC-198 A)')),
 'REFUND_EXECUTION_REASON_CD': vals(('CLAIM_REFUND','클레임 환불','Claim Refund','환불 요청의 근거가 클레임 `CLAIM_ID` (PYC-182 A)'),('ORDER_CHANGE_ADJUSTMENT','주문 변경 차액','Order Change Adjustment','환불 요청의 근거가 주문 처리 기록 `ADDRESS_CHANGE_ORDER_RECORD_ID` (PYC-182 A)'),
   ('AMOUNT_MISMATCH_AUTO_CANCEL','금액 불일치 자동 취소','Amount Mismatch Auto Cancel','3-3 A'),('ABNORMAL_APPROVAL_AUTO_CANCEL','이상 승인 자동 취소','Abnormal Approval Auto Cancel','3-8 A'),
   ('LATE_DEPOSIT_REFUND','만료 뒤 입금 환불','Late Deposit Refund','4-4 A'),('PG_CONSOLE_CANCEL','PG 관리자 화면 취소 들여오기','PG Console Cancel Import','5-7 A'),
   ('CHARGEBACK','차지백 인용','Chargeback Accepted','SOURCE_CHARGEBACK_ID 필수 (9-3 A)'),
   ('CUSTOMER_WITHDRAWAL_REFUND','고객 취소·청약철회 취소','Customer Withdrawal Cancel','환불 요청의 사유 고객 취소·청약철회 환불 `CUSTOMER_WITHDRAWAL_REFUND`. 차지백 FK는 NULL (PYC-218 A)'),('OUT_OF_STOCK_REFUND','결품 취소','Out-of-Stock Cancel','환불 요청의 사유 결품 환불(결품 원인 넷, PYC-190 A). 차지백 FK는 NULL (PYC-103 B)'),('FDS_REVIEW_CANCEL','FDS 검토 뒤 취소','Fraud Review Cancel','FDS 판정이 검토(승인 뒤 주문 보류)인 결제를 운영자가 부정으로 보고 취소. 운영자 메모 필수, 차지백 FK는 NULL. 환불 요청 사유는 운영자 조정 `MANUAL_ADJUSTMENT`. FDS 규칙 효과 집계에 쓴다 (9-1 A, PYC-183 A)'),('MANUAL_ADJUSTMENT','운영자 조정','Manual Adjustment','')),
 'PAYMENT_REFUND_PROCESS_STATUS_CD': vals(('REQUESTED','요청','Requested',''),('COMPLETED','완료','Completed',''),('FAILED','실패','Failed','재시도 대상'),('UNKNOWN','결과 불명','Unknown','같은 취소번호로 조회 (5-9 A)')),
 'REFUND_METHOD_CD': vals(('PG_CANCEL','PG 취소','PG Cancel',''),('BANK_TRANSFER','계좌 송금','Bank Transfer','5-4 A'),('DEPOSIT_CREDIT','예치금 적립','Deposit Credit','동의 필요 (5-5 A)'),('CHARGEBACK','차지백 회수','Chargeback','9-3 A')),
 'REFUND_DEDUCTION_REASON_CD': vals(('EXCHANGE_DELIVERY_FEE','교환 배송비','Exchange Shipping Fee',''),('REMOTE_AREA_FEE','도서산간 추가 배송비','Remote Area Fee',''),('POINT_CLAWBACK_SHORTFALL','적립금 회수 부족분','Point Clawback Shortfall','12-3 A'),
   ('RETURN_DELIVERY_FEE','반품 배송비','Return Shipping Fee','클레임 CL-19 A, 2차 (PYC-202 A)'),('FREEBIE_NOT_RETURNED','사은품 미반환','Free Gift Not Returned','클레임 CL-20 A, 2차 (PYC-202 A)'),('MULTIPLE','여러 사유','Multiple Reasons','내역은 클레임 정산 상세 `CLM_CLAIM_SETTLEMENT`, 2차 (PYC-202 A)')),
 'POINT_TRANSACTION_TYPE_CD': vals(('ACCRUAL','적립','Accrual','+'),('USE','사용','Use','−'),('USE_CANCEL','사용 취소 (원래 건 복원)','Use Cancel','+ (12-3 A)'),('EXPIRATION','소멸','Expiration','−'),
   ('ACCRUAL_CANCEL','적립 취소 (예정 취소)','Accrual Cancel','−'),('ACCRUAL_CLAWBACK','확정 적립 회수','Accrual Clawback','− (12-3 A). 리뷰 적립 회수는 그 적립 건 남은 금액 → 다른 적립 건(유효기한 이른 순)에서 빼고, 행 금액은 실제 뺀 금액. 부족분은 컬럼 없이 계산·관리자 알림 (PYC-210 A)'),('RESTORE_REISSUE','유예 기한 복원','Restore Reissue','+ (12-3 A)'),
   ('MOVE_IN','이동 받음','Move In','계정 통합 (회원 29-2 A)'),('MOVE_OUT','이동 보냄','Move Out',''),('ADJUSTMENT','운영자 조정','Adjustment',''),('WITHDRAWAL_FORFEITURE','탈퇴 소멸','Withdrawal Forfeiture','− 탈퇴가 확정되는 트랜잭션에서 남은 적립금을 없앤다. 유효기간이 지난 소멸과 섞지 않는다 (PYC-244 B)'),
  ('RETURN_SHIPPING_FEE_DEDUCTION','반품 배송비 차감','Return Shipping Fee Deduction','− 환불로 되돌린 적립금에서 고객이 낼 반품 배송비를 뺀다. 손해 배상으로 준 적립 건에서는 빼지 않는다. 키 `RETURN_FEE:{환불 요청 번호}` (PYC-247 A, NS-129 A)')),
 'POINT_LEDGER_STATUS_CD': vals(('SCHEDULED','예정','Scheduled','결제 완료 때 (주문 6-8 A)'),('CONFIRMED','확정','Confirmed',''),('CANCELED','취소','Canceled','')),
 'POINT_KIND_CD': vals(('PURCHASE','구매 적립','Purchase-Earned','자기적립마일리지 (주문 OC-26 A)'),('OTHER','기타 적립','Other','이벤트 등')),
 'POINT_ACCRUAL_REASON_CD': vals(('PURCHASE','구매','Purchase',''),('EVENT','이벤트','Event','프로모션 이벤트 적립 정책(계기 구매 확정·리뷰 작성·포토 리뷰 작성·가입)으로 준 적립. 근거 정책 `PROMOTION_ID` 필수. 리뷰 적립도 이 값이고 옛 값 `REVIEW`는 뺐다(번호 빈 자리, PYC-209 A)'),('ADMIN_GRANT','운영자 지급','Admin Grant',''),('RESTORE','유예 복원','Restore','12-3 A'),('MEMBER_MERGE','계정 통합','Member Merge',''),
   ('CLAIM_COMPENSATION','고객 보상','Claim Compensation','우리 책임이 없는데 호의로 준 보상. `CLAIM_ID` 필수 (클레임 CL-31 A, PYC-199 A, NS-129 A)'),
   ('DAMAGE_COMPENSATION','손해 배상','Damage Compensation','우리 책임으로 고객이 입은 손해를 갚은 적립금. 반품 배송비로 빼지 않고 탈퇴로 없애지 않는다. `CLAIM_ID` 필수 (NS-129 A, PYC-247 A)')),
 'DEPOSIT_TRANSACTION_TYPE_CD': vals(('CREDIT','입금','Credit','+'),('USE','사용','Use','−'),('USE_CANCEL','사용 취소','Use Cancel','+'),('WITHDRAWAL','출금','Withdrawal','− (요청 순간, 12-4 A)'),
   ('WITHDRAWAL_CANCEL','출금 취소','Withdrawal Cancel','+ (실패·취소)'),('OVER_REFUND_RECOVERY','과다 환불 회수','Over-Refund Recovery','− (5-7 A)'),('MOVE_IN','이동 받음','Move In',''),('MOVE_OUT','이동 보냄','Move Out',''),('ADJUSTMENT','운영자 조정','Adjustment','')),
 'DEPOSIT_CREDIT_REASON_CD': vals(('REFUND_CREDIT','환불 예치금 적립','Refund Credit','5-5 A'),('VIRTUAL_ACCOUNT_OVERPAYMENT','가상계좌 과오입금','Virtual Account Overpayment','4-4 A'),('ADMIN_ADJUSTMENT','운영자 조정','Admin Adjustment',''),('MEMBER_MERGE','계정 통합','Member Merge',''),
   ('DELAY_COMPENSATION','지연배상금 지급','Delay Compensation','환급 지연배상금(연 15%, 전자상거래법 시행령 21조의3). `CLAIM_ID` 필수 (클레임 CL-23 A, PYC-199 A)'),('CLAIM_COMPENSATION','고객 보상','Claim Compensation','클레임 고객 보상 예치금. `CLAIM_ID` 필수 (클레임 CL-31 A, PYC-199 A)')),
 'DEPOSIT_SOURCE_TYPE_CD': vals(('CARD_LIKE','카드성','Card-Like','카드, 원클릭, 간편결제 앱에서 고른 카드, 휴대폰 결제. 출금 불가 (12-2 A)'),('CASH_LIKE','현금성','Cash-Like','가상계좌, 계좌이체, 간편결제 앱에서 고른 머니·계좌'),('OTHER','기타','Other','운영자 조정 등')),
 'WITHDRAWAL_REQUEST_TYPE_CD': vals(('CUSTOMER_REQUEST','고객 요청','Customer Request',''),('MEMBER_WITHDRAWAL_AUTO','탈퇴 자동 출금','Member Withdrawal Auto','회원 28-7')),
 'WITHDRAWAL_STATUS_CD': vals(('REQUESTED','요청','Requested','일시 오류 뒤 재시도 대기 포함. 차감 유지 (PYC-95 A)'),('TRANSFERRING','이체 중','Transferring','결과 미확정이면 차감을 유지한 채 이체 결과부터 조회 (PYC-95 A)'),('COMPLETED','완료','Completed',''),('FAILED','최종 실패','Final Failure','출금 취소 행으로 복원. 재시도하지 않음 (PYC-95 A)'),('CANCELED','취소','Canceled','출금 취소 행으로 복원')),
 'WITHDRAWAL_MANUAL_CHECK_REASON_CD': vals(('INQUIRY_LIMIT_EXCEEDED','조회 한도 초과','Inquiry Limit Exceeded','같은 번호로 최대 횟수까지 조회해도 이체 결과를 모름 (PYC-215 A)'),('BANK_INQUIRY_UNSUPPORTED','조회를 지원하지 않는 은행','Bank Inquiry Unsupported','우리 이체 참조 번호로 결과 조회를 받지 않는 은행. 응답이 없으면 바로 사람이 확인 (PYC-213 A, PYC-215 A)'),('OTHER','기타','Other','')),
 'CASH_RECEIPT_ACTION_CD': vals(('ISSUE','발급','Issue',''),('CANCEL','전액 취소','Cancel',''),('PARTIAL_CANCEL','부분 취소','Partial Cancel','PG가 지원할 때 (6-4 A)')),
 'CASH_RECEIPT_ISSUE_TYPE_CD': vals(('CUSTOMER_REQUESTED','고객 신청','Customer Requested',''),('SELF_ISSUED','무기명 자진 발급','Self-Issued','6-3 C')),
 'CASH_RECEIPT_PROCESS_STATUS_CD': vals(('REQUESTED','요청','Requested',''),('COMPLETED','완료','Issued',''),('FAILED','실패','Failed','재시도')),
 'TAX_INVOICE_TYPE_CD': vals(('ORIGINAL','당초','Original',''),('AMENDED','수정','Amended','')),
 'TAX_INVOICE_AMENDMENT_REASON_CD': vals(('RETURN_OF_GOODS','환입','Return of Goods',''),('CONTRACT_CANCELLATION','계약 해제','Contract Cancellation',''),('SUPPLY_VALUE_CHANGE','공급가액 변동','Supply Value Change',''),
   ('ENTRY_ERROR_CORRECTION','기재사항 착오 정정','Entry Error Correction',''),('DUPLICATE_ISSUE','착오 이중 발급','Duplicate Issue','')),
 'TAX_INVOICE_STATUS_CD': vals(('REQUESTED','요청','Requested',''),('ISSUED','발급','Issued',''),('TRANSMITTED','국세청 전송','Transmitted',''),('FAILED','실패','Failed','')),
 'CHARGEBACK_REASON_CD': vals(('UNAUTHORIZED_USE','본인 미사용','Unauthorized Use','여신전문금융업법 16조'),('NOT_RECEIVED','상품 미수령','Not Received',''),('NOT_AS_DESCRIBED','상품 상이','Not as Described',''),
   ('DUPLICATE_BILLING','중복 청구','Duplicate Billing',''),('CANCELED_NOT_REFUNDED','취소 미환불','Canceled not Refunded',''),('OTHER','기타','Other','')),
 'CHARGEBACK_RESULT_CD': vals(('RESPONSE_PENDING','소명 대기','Response Pending','접수 뒤, PG 보완 요구 뒤. 소명 기한 감시 대상 (PYC-97 A)'),('AWAITING_RESULT','결과 대기','Awaiting Result','소명 제출 뒤 (PYC-97 A)'),('REJECTED','기각','Rejected','변동 없음'),('ACCEPTED','인용','Accepted','취소 행 생성'),('PARTIALLY_ACCEPTED','일부 인용','Partially Accepted','')),
 'EVIDENCE_FILE_TYPE_CD': vals(('PAYMENT_SUMMARY','결제·인증 요약','Payment Summary',''),('DELIVERY_PROOF','배송 증빙','Delivery Proof',''),('CONSULTATION_RECORD','상담 기록','Consultation Record',''),('OTHER','기타','Other','')),
 'PG_SETTING_TYPE_CD': vals(('ROUTING','PG 라우팅','PG Routing','결제 수단·간편결제사 또는 통합 결제창의 PG·MID 후보 (1-5 A)'),('CARD_CONTRACT','카드사 가맹점 계약','Card Issuer Merchant Contract','카드사별 정산 방식·가맹점번호 (PYC-1 B)'),('CODE_MAPPING','PG 코드 대응','PG Code Mapping','PG 코드 ↔ 표준 코드 (PYC-2 B)')),
 'ROUTING_SCOPE_CD': vals(('PAYMENT_METHOD','수단 지정','Payment Method','주문서에서 고른 수단으로 PG를 고름'),('PG_WINDOW','통합 결제창','PG Integrated Window','PG 창 안에서 수단을 고름. 수단·간편결제사 NULL, 일반 MID (PYC-100 A)')),
 'PG_CODE_GROUP_CD': vals(('CARD_COMPANY','카드사','Card Company',''),('BANK','은행','Bank',''),('MOBILE_CARRIER','통신사','Mobile Carrier',''),('EASY_PAY_PROVIDER','간편결제사','Easy Pay Provider',''),('PAYMENT_FAILURE_REASON','결제 실패 사유','Payment Failure Reason','PG 실패 코드 → 실패·만료 사유 코드. 저장 카드 사용 불가 판단에 쓴다 (PYC-37 A)')),
 'PG_API_TYPE_CD': API,
 'API_CALL_RESULT_CD': vals(('SUCCESS','성공','Success',''),('FAILURE','실패 응답','Failure',''),('TIMEOUT','시간 초과','Timeout',''),('NETWORK_ERROR','통신 오류','Network Error','')),
 'WEBHOOK_PROCESSING_STATUS_CD': vals(('RECEIVED','수신','Received','처리 대상'),('APPLIED','적용','Applied',''),('IGNORED','무시','Ignored','이미 반영 등'),('INQUIRY_FAILED','조회 실패','Inquiry Failed','재시도 대상'),('SIGNATURE_INVALID','서명 불일치','Signature Invalid','조회하지 않음'),
   ('WAITING_MATCH','대상 매칭 대기','Waiting for Match','검증·매칭에 필요한 결제 정보가 아직 없음. 다음 처리 예정 일시가 있다 (PYC-130 A)'),('NEEDS_REVIEW','운영 검토 필요','Needs Review','자동 재시도 없음. 관리자가 재처리를 지시하거나 종결한다 (PYC-130 A)')),
 'WEBHOOK_PROCESSING_REASON_CD': vals(('ALREADY_APPLIED','이미 반영','Already Applied','조회 결과가 이미 반영됨 (대사·다른 웹훅이 먼저)'),('UNSUPPORTED_EVENT','미지원 이벤트','Unsupported Event','처리하지 않는 이벤트 종류'),
   ('TARGET_NOT_FOUND','대상 미발견','Target Not Found','결제나 검증 값 해시를 아직 찾지 못함'),('TARGET_MISMATCH','대상 불일치','Target Mismatch','결제번호와 PG 거래번호가 서로 다른 결제를 가리킴'),
   ('RETRY_EXHAUSTED','재시도 한도 초과','Retry Exhausted','정책값 `PAYMENT_POLICY.WEBHOOK_RETRY_MAX` 한도'),('DUPLICATE','중복','Duplicate','키는 다르지만 같은 PG 이벤트 ID의 행이 이미 적용됨 (예: 키 규칙 버전이 바뀐 전후)')),
 'WEBHOOK_VERIFICATION_METHOD_CD': vals(('HEADER_SIGNATURE','헤더 서명','Header Signature','받을 때 검증'),('ISSUED_SECRET_VALUE','발급 검증 값','Issued Secret Value','가상계좌 입금. 처리 때 결제 수단 상세의 해시와 비교 (PYC-7 A, PYC-128 B)'),('NONE','검증 값 없음','None','PG 조회로만 확인 (3-5 C)')),
 'LAST_FAILURE_STAGE_CD': vals(('VERIFY','검증','Verify',''),('MATCH','매칭','Match',''),('INQUIRY','PG 조회','PG Inquiry',''),('APPLY','결제 반영','Apply','')),
 'SIGNATURE_VERIFICATION_RESULT_CD': vals(('VALID','일치','Valid',''),('INVALID','불일치','Invalid',''),('NOT_APPLICABLE','해당 없음','Not Applicable','검증 방식이 검증 값 없음 (PYC-134 A)'),('PENDING','검증 대기','Pending','발급 검증 값 방식에서 아직 비교하지 않음 (PYC-128 B)')),
 'RECONCILIATION_TARGET_CD': vals(('PG','PG 거래','PG Transactions','7-3 B'),('POINT','적립금','Point','7-4 A'),('DEPOSIT','예치금','Deposit','7-4 A')),
 'RECONCILIATION_RUN_STATUS_CD': vals(('RUNNING','실행 중','Running',''),('COMPLETED','완료','Completed',''),('FAILED','실패','Failed','')),
 'MISMATCH_TYPE_CD': vals(('PG_ONLY','PG에만 있음','PG Only',''),('OURS_ONLY','우리에만 있음','Ours Only','날짜 경계 포함'),('AMOUNT_DIFF','금액 다름','Amount Difference',''),('STATUS_DIFF','상태 다름','Status Difference',''),
   ('TAX_SPLIT_DIFF','과세·면세 분할 다름','Tax Split Difference','6-8 A'),('INTERNAL_SUM_DIFF','취소 합계 ≠ 누계','Internal Sum Difference','2-7 A'),('CASH_RECEIPT_DIFF','현금영수증 금액 다름','Cash Receipt Difference','6-4 A'),
   ('BALANCE_DIFF','남은 금액 ≠ 적립 − 차감','Balance Difference','12-5 C로 정의 변경'),('ALLOCATION_DIFF','배분 ≠ 원장 사용','Allocation Difference','7-4 A'),('RESTORE_MISSING','복원 누락','Restore Missing','7-4 A')),  # 출금 내역 다름 `WITHDRAWAL_DIFF`는 PYC-214 B로 뺌 (나간 돈 대사는 정산, WC-37 B). 번호는 빈 자리 (`pay/cmm.py` `PAY_RETIRED_AFTER`)
 'MISMATCH_RESOLUTION_STATUS_CD': vals(('UNRESOLVED','미해결','Unresolved',''),('AUTO_RESOLVED','자동 해소','Auto Resolved',''),('MANUALLY_RESOLVED','수동 해소','Manually Resolved','')),
 'MISMATCH_RESOLUTION_METHOD_CD': vals(('DATE_BOUNDARY_AUTO','날짜 경계 자동 해소','Date Boundary Auto',''),('PAYMENT_INQUIRY_APPLIED','결제 조회 반영','Payment Inquiry Applied',''),('PG_CANCEL_IMPORTED','PG 취소 들여오기','PG Cancel Imported','5-7 A'),('OPERATOR_ADJUSTMENT','운영자 조정','Operator Adjustment','')),
 'INCIDENT_DETECTION_METHOD_CD': vals(('AUTO_ALERT','자동 감지','Auto Alert','7-6 B 지표'),('PG_NOTICE','PG 공지','PG Notice',''),('MANUAL','수동','Manual','')),
 'INCIDENT_ACTION_CD': vals(('PENDING','결정 전','Pending','등록 기본값. 종료된 장애는 쓸 수 없음 (PYC-118 B)'),('ROUTING_SWITCH','PG 전환','Routing Switch',''),('METHOD_HIDDEN','수단 숨김','Method Hidden',''),
   ('NONE','조치 없음','None','조치하지 않기로 결정함 (PYC-118 B)')),
 'INCIDENT_TYPE_CD': vals(('UNPLANNED','예기치 않은 장애','Unplanned Incident',''),('PLANNED_MAINTENANCE','계획 점검','Planned Maintenance','PG가 미리 공지한 점검. 감지 방법은 PG 공지 (PYC-119 A)')),
 'AFFECTED_OPERATION_SCOPE_CD': vals(('UNKNOWN','영향 기능 미확인','Unknown','등록 기본 상태. 첫 PG 공지에 기능이 빠진 경우'),('SPECIFIED','일부 기능 확인','Specified','영향 기능 목록 JSON 필수'),('ALL','전체 기능 영향 확인','All','전면 중단')),
 'PII_RETENTION_REASON_CD': vals(('ECOMMERCE_PAYMENT_RECORD_5Y','대금 결제 기록 5년','E-Commerce Payment Record 5 Years','전자상거래법 시행령 6조, 기산일 = 거래일'),
   ('TAX_EVIDENCE_5Y_FROM_FILING_DUE','국세 증빙 5년','Tax Evidence 5 Years from Filing Due','국세기본법 85조의3, 기산일 = 법정 신고 기한 [확인 필요: 세무]')),
 'AFFECTED_PAYMENT_METHOD_CD': METHOD,
}
CODES['AFFECTED_EASY_PAY_PROVIDER_CD'] = CODES['EASY_PAY_PROVIDER_CD']  # PYC-116 B
REUSE = {'AFFECTED_EASY_PAY_PROVIDER_CD': 'EASY_PAY_PROVIDER', 'CARD_ACQUIRER_CD': 'CARD_COMPANY', 'AFFECTED_PAYMENT_METHOD_CD': 'PAYMENT_METHOD', 'BEFORE_ABNORMAL_APPROVAL_RESULT_CONFIRM_ROUTE_CD': 'RESULT_CONFIRM_ROUTE'}
# 재사용 컬럼은 값 행을 다시 펼치지 않고, 원래 컬럼을 가리키는 참조 행 하나를 아래에 둔다 (PYC-50 A, PYC-51 A): {컬럼: (원래 테이블, 원래 컬럼)}
REUSE_NO_ROWS = {'BEFORE_ABNORMAL_APPROVAL_RESULT_CONFIRM_ROUTE_CD': ('PAY_PAYMENT', 'RESULT_CONFIRM_ROUTE_CD'),
                 'CARD_ACQUIRER_CD': ('PAY_PAYMENT', 'CARD_COMPANY_CD'),
                 'AFFECTED_PAYMENT_METHOD_CD': ('PAY_PAYMENT', 'PAYMENT_METHOD_CD'),
                 'AFFECTED_EASY_PAY_PROVIDER_CD': ('PAY_PAYMENT', 'EASY_PAY_PROVIDER_CD')}
# 같은 이름의 코드 컬럼이 다른 테이블에 다시 나오면 두 번째부터 값 행을 펼치지 않고 참조 행을 둔다 (PYC-86 A).
# 렌더러가 정의서 순서로 처음 나온 (테이블, 컬럼)을 찾아 가리킨다. 개인정보 보유 사유처럼 공통 컬럼은 제외한다.
SAME_NAME_FOLD = True

CONFIRMED_GROUPS = {('PAY_PAYMENT', '식별'), ('PAY_PAYMENT', '상태·결과'), ('PAY_PAYMENT', '결제 수단'), ('PAY_PAYMENT', '금액'), ('PAY_PAYMENT', 'PG·가맹점')}
CONFIRMED_TABLES = set()
# PG사(또는 PG를 거쳐 카드사·국세청)에서 받는 값과, 계약서·코드표에서 옮겨 적는 PG 값. 정의서에서 번호를 굵게 표시한다 (2026-11-26 사용자 지시).
PG_SOURCED = {(t, c) for t, cs in [
    ('PAY_PAYMENT', 'PG_PAYMENT_STATUS_RAW_VAL PG_RESULT_CODE_RAW_VAL PG_RESULT_MESSAGE_CN PG_TRANSACTION_NO PG_RECEIPT_URL AUTHENTICATED_AMT APPROVED_AMT CARD_ISSUER_INSTANT_DISCOUNT_AMT EASY_PAY_PROVIDER_INSTANT_DISCOUNT_AMT PG_INSTANT_DISCOUNT_AMT '
     'PG_APPROVAL_TRANSACTION_NO PG_BALANCE_AMT AUTHENTICATED_AT APPROVED_AT EASY_PAY_INNER_METHOD_CD EASY_PAY_INNER_CARD_AMT EASY_PAY_INNER_CASH_AMT PG_EASY_PAY_PROVIDER_RAW_VAL '
     'CARD_COMPANY_CD CARD_ACQUIRER_CD PG_CARD_COMPANY_RAW_VAL MASKED_CARD_NO CARD_TYPE_CD CARD_APPROVAL_NO PG_CARD_IDENTIFIER_VAL '
     'INSTALLMENT_MONTH_CNT INTEREST_FREE_TYPE_CD INTEREST_FREE_FUNDER_CD INTEREST_FREE_INSTALLMENT_CNT '
     'PG_AUTHENTICATION_RESULT_RAW_VAL PAYMENT_AUTHENTICATION_METHOD_CD VIRTUAL_ACCOUNT_BANK_CD VIRTUAL_ACCOUNT_NO DEPOSIT_DUE_AT DEPOSITOR_NM '
     'TRANSFER_BANK_CD MASKED_TRANSFER_ACCOUNT_NO MOBILE_CARRIER_CD MOBILE_PHONE_NUMBER_ENC MASKED_MOBILE_PHONE_NO '
     'PG_FDS_RESULT_RAW_VAL PG_PROMOTION_CODE_RAW_VAL PG_PROMOTION_NM ESCROW_CONFIRM_STATUS_CD ESCROW_CONFIRM_DECIDED_AT '
     'SETTLEMENT_METHOD_CD CARD_MERCHANT_NO PG_MID_VAL PG_PARTIAL_CANCELABLE_YN CARD_OWNER_TYPE_CD CARD_POINT_USED_YN VIRTUAL_ACCOUNT_WEBHOOK_SECRET_HASH ESCROW_KEY_VAL'),
    ('PAY_PAYMENT_REFUND', 'PG_CANCEL_TRANSACTION_NO PG_RESULT_CODE_RAW_VAL PG_RESULT_MESSAGE_CN COMPLETED_AT CARD_ISSUER_INSTANT_DISCOUNT_CANCEL_AMT EASY_PAY_PROVIDER_INSTANT_DISCOUNT_CANCEL_AMT PG_INSTANT_DISCOUNT_CANCEL_AMT '
     'PG_CANCEL_RECEIPT_URL ACCOUNT_HOLDER_VERIFICATION_RESULT_CD CANCEL_TIME_CARD_ACQUIRE_STATUS_CD'),
    ('PAY_CASH_RECEIPT', 'NTS_APPROVAL_NO PG_RESULT_CODE_RAW_VAL COMPLETED_AT'),
    ('PAY_CHARGEBACK', 'PG_CASE_NO CHARGEBACK_REASON_CD DISPUTED_AMT RECEIVED_AT RESPONSE_DUE_AT CHARGEBACK_RESULT_CD RECOVERED_AMT RESULT_AT'),
    ('PAY_PG_API_LOG', 'PG_RESULT_CD PG_RESULT_MESSAGE_CN HTTP_STATUS_VAL RESPONDED_AT'),
    ('PAY_PG_WEBHOOK_INBOX', 'DEDUPLICATION_KEY_VAL WEBHOOK_EVENT_TYPE_RAW_VAL PAYMENT_NO PG_TRANSACTION_NO SENDER_IP PG_CANCEL_TRANSACTION_NO PG_EVENT_ID_VAL PG_EVENT_OCCURRED_AT PG_EVENT_STATUS_RAW_VAL '
     'PG_TRANSMISSION_ID_VAL PG_RETRANSMISSION_CNT WEBHOOK_SCHEMA_VER'),
    ('PAY_RECONCILIATION_RUN', 'SOURCE_FILE_NM PG_TRANSACTION_CNT PG_APPROVED_TOTAL_AMT PG_CANCELED_TOTAL_AMT'),
    ('PAY_PG_SETTING', 'PG_MID_VAL MERCHANT_DISPLAY_NM CARD_MERCHANT_NO PG_CODE_RAW_VAL'),
] for c in cs.split()}

CONFIRM = [
 ('테이블 이름', '18개 모두 후보. 주문 도메인처럼 이름 결정 질문을 거쳐 확정한다.', '전체'),
 ('PG·카드사 코드의 외부 업체 마스터 FK [닫힘]', '2026-12-13 닫음 (확인 목록 정리, 회원 C-292 경위): `PG_CD`는 외부 업체 마스터 값 참조로 정했다 (PYC-206 A, 시스템 SY-20 A). 카드사는 회원 공통코드 그룹 `CARD_COMPANY` 재사용.', '`PG_CD` 전체'),
 ('세무·법무·계약 PG', '공급 시기와 작성일자, 수정 사유 목록, 국세 증빙 기산일, 카드성 예치금 출금 제한, 고객 사유 지연, 개인사업자 번호, 간편결제사·통신사·인증 방식 목록.', '빨간 표시 컬럼'),
 ('간편결제 포인트의 현금영수증 대상 여부', '토스는 적립 포인트·쿠폰을 `easyPay.discountAmount`로 나눠 주어 현금성 금액에 섞이지 않는다(PYC-176 A, 계약 PG가 바뀌면 다시 확인). 남은 것은 적립 포인트가 현금영수증 대상인지(세무)다. 대상이면 포인트로 낸 금액 컬럼을 더한다 (PYC-65 B).', '`EASY_PAY_INNER_CASH_AMT`'),
 ('카드 승인번호 수신 여부', '간편결제 앱에서 고른 카드에서도 PG가 카드 승인번호를 주는지. 주지 않으면 카드 정보 CHECK에서 승인번호를 뺀다 (PYC-62 A).', '`CARD_APPROVAL_NO`'),
 ('즉시 할인의 세금 처리', '카드사·간편결제사가 보전하는 즉시 할인이 공급가액에 포함되는지, 우리 부담이 섞인 PG 즉시 할인이 에누리인지. 결과에 따라 요청할 때 보내는 세금 금액 계산이 바뀔 수 있다 (PYC-68 A).', '`TAXABLE_SUPPLY_AMT`, `VAT_AMT`'),
 ('PG 총액과 남은 금액의 뜻', '계약 PG의 총액(토스 `totalAmount`)과 남은 금액(`balanceAmount`)이 즉시 할인 전 금액인지. 승인 금액을 넣는 방법과 남은 금액 비교식이 이것으로 정해진다 (PYC-69 A, PYC-72 A).', '`APPROVED_AMT`, `PG_BALANCE_AMT`'),
 ('간편결제 안의 카드 정산 방식', '계약 PG가 간편결제 안의 카드 결제를 카드사 직정산으로 처리하는지. 그렇다면 직정산 ⇒ 카드·원클릭 CHECK를 넓힌다 (PYC-76 A).', '`SETTLEMENT_METHOD_CD`'),
 ('1차 직가맹 계약 여부', '1차는 PG 코드 대응 없이 모든 카드를 PG 정산으로 채운다 (PYC-101 A). 실제 오픈 범위에 카드사 직가맹 계약이 있으면 1차에 카드사 그룹 코드 대응 행을 넣어(PYC-101 B) 직정산을 쓴다 [확인 필요: 계약 PG·카드사].', '`PAY_PAYMENT.SETTLEMENT_METHOD_CD`'),
 ('은행 이체 조회', '은행이 우리 이체 참조 번호로 결과 조회를 받아 주는지 [확인 필요: 은행 계약]. 받지 않는 은행은 예외 수동 처리(사유 `BANK_INQUIRY_UNSUPPORTED`)로 넘겨 사람이 은행 화면에서 확인한다 (PYC-213 A, PYC-215 A).', '`TRANSFER_REFERENCE_NO`'),
 ('휴대폰 결제의 현금영수증 대상', '휴대폰 결제(통신 요금 청구)는 현금영수증 대상이 아닌 것으로 보고 대상 금액 0 CHECK를 걸었다 (PYC-84 A). 세무 확인 결과가 다르면 CHECK에서 휴대폰을 뺀다.', '`PAY_PAYMENT.CASH_RECEIPT_TARGET_AMT`'),
]

# 차수 (1차 범위, 2026-11-28 사용자 결정, 1차-9 B 2026-11-30 반영. 정의서 차수 칸은 확정 칸 옆, 회원·상품·재고와 같은 형식). 차수 표시는 확정이 아니다.
# 1차 테이블 6개. PG 코드 대응·PG 호출 요약 로그는 1차-9 B로 2차, 나머지도 2차.
# 1차 테이블 안에서 부모가 2차 이후인 FK는 1차-6 A대로 컬럼은 1차, FK 제약은 부모 차수. 차수 칸은 "1차"로 적는다(2026-12-05 사용자 지시 "(FK 2차) 삭제해줘.", 전에는 "1차 (FK 2차)", FK 2차 설명은 정의서 검토 방법 상자). 주문 변경 이력·차지백.
PHASE = {t: '1차' for t in ('PAY_PAYMENT', 'PAY_PG_SETTING', 'PAY_PG_WEBHOOK_INBOX', 'PAY_REFUND_REQUEST', 'PAY_PAYMENT_REFUND')}
PHASE_COL = {(t, 'ADDRESS_CHANGE_ORDER_RECORD_ID'): '1차' for t in ('PAY_PAYMENT', 'PAY_REFUND_REQUEST')}  # 취소 행의 원인 FK는 PYC-182 A로 뺌
PHASE_COL[('PAY_PAYMENT_REFUND', 'SOURCE_CHARGEBACK_ID')] = '1차'
# PG 설정의 코드 대응 컬럼: 테이블은 1차(라우팅·계약), 코드 대응 행은 2차부터 쓴다 (PYC-99 B, 1차-9 B). 차수 칸은 "1차"(2026-12-05 사용자 지시 "1차 생성(2차 사용)도 1차 로 변경해줘.", 전에는 "1차 생성 (2차 사용)", 2차부터 쓴다는 설명은 정의서 검토 방법 상자)
for _c in ('PG_CODE_GROUP_CD', 'PG_CODE_RAW_VAL', 'STANDARD_CODE_VAL', 'OUTBOUND_USE_YN'): PHASE_COL[('PAY_PG_SETTING', _c)] = '1차'
# 1차 테이블 안에서 2차에만 쓰는 컬럼은 1차-4 A 기준으로 확정 검토 때 정한다 (진행메모 1차-9 B 후속).

# =========================================================== 결제 테이블 분리 (PYC-87~PYC-93, 2026-12-01)
# 사용자 지시 "결제 도메인 1 결제 테이블이 컬럼 122개로 너무 무거워. 3~4개 테이블로 나눌 방안 검토해서 제안해."
# 기본 `PAY_PAYMENT` 67 + 1:1 결제 수단 상세 26(1차) + 1:1 결제 부가 정보 29(2차). 옮긴 컬럼 정의는 위 결제 테이블 자리에 두고 여기서 옮긴다.
_P = next(x for x in T if x['t'] == 'PAY_PAYMENT')
_G = dict(_P['cols'])
_KEEP = ['식별', '상태·결과', '결제 수단', '금액', 'PG·가맹점', '단계별 일시', '결과 불명 조회']
_ENV = {c[0]: c for c in _G['미성년·요청 환경']}
# PYC-92 재확인 B: 1차에 쓰는 판매 채널·요청 IP(9-2 A IP별 실패 집계)는 기본에 남긴다
_P['cols'] = [(g, _G[g]) for g in _KEEP] + [('요청 환경', [_ENV['SALES_CHANNEL_CD'], _ENV['PAYMENT_REQUEST_IP']])]
_DETAIL_G = ['카드', '본인 확인', '가상계좌', '계좌이체·휴대폰']
_SUPP_G = [('현금영수증 신청', _G['현금영수증 신청']), ('결제대금예치', _G['결제대금예치']), ('추가 결제 원인', _G['추가 결제 원인']),
           ('부정 결제 판정', _G['부정 결제 판정']), ('미성년 한도·기기', [_ENV['MINOR_LIMIT_APPLIED_YN'], _ENV['GUARDIAN_MONTHLY_LIMIT_AMT'], _ENV['MONTH_USED_BEFORE_PAYMENT_AMT'], _ENV['OS_CD']]), ('결제 혜택', _G['결제 혜택'])]
_DETAIL_C = {c[0] for g in _DETAIL_G for c in _G[g]}
_SUPP_C = {c[0] for g, cs in _SUPP_G for c in cs}

_P['desc'] = ('PG 결제 시도 1건당 1행. PG를 부르기 전에 "준비" 상태로 만들고, 실패·만료도 남긴다. '
              '수단별 상세(카드, 본인 확인, 가상계좌, 계좌이체·휴대폰)는 1:1 결제 수단 상세 `PAY_PAYMENT_METHOD_DETAIL`, '
              '현금영수증 신청·결제대금예치·추가 결제 원인·부정 결제 판정·결제 혜택은 1:1 결제 부가 정보 `PAY_PAYMENT_SUPPLEMENT`(2차)에 둔다 (PYC-87 B, 2-4 A 변경). '
              '적립금·예치금 사용분은 담지 않는다 (주문 할인 배분).')
_P['basis'] += ', 컬럼 검토 PYC-87~PYC-93'
_P['keep'] = KEEP5 + '. 결제 수단 상세·결제 부가 정보의 개인정보도 이 행의 파기 예정일로 같은 트랜잭션에서 함께 파기한다 (PYC-91 A)'

def _rep(lst, old, new):
    i = [k for k, x in enumerate(lst) if old in x]; assert len(i) == 1, old[:60]
    if new is None: return lst.pop(i[0])
    lst[i[0]] = lst[i[0]].replace(old, new); return lst[i[0]]

# 인덱스: 옮긴 컬럼의 인덱스는 새 테이블로
_rep(_P['idx'], ', `IX_PAY_PAYMENT_DEPOSIT_DUE_AT` (함수 인덱스: 상태 `WAITING_DEPOSIT`인 행만, 4-2 A)', '')
_rep(_P['idx'], ', (`PG_CARD_IDENTIFIER_VAL`, `CREATED_AT`) (9-2 A)', ' (9-2 A, 카드 식별 값 인덱스는 결제 수단 상세로)')
_rep(_P['idx'], ', `IX_PAY_PAYMENT_ORDER_CHANGE_HIST_ID` (FK)', '')

# CHECK: 테이블 안 조건만 남기고, 옮긴 컬럼과 걸친 조건은 새 테이블의 애플리케이션 검사로 (PYC-89 A)
_rep(_P['check'], ', `PAYMENT_AUTHENTICATION_PROVIDER_CD` = `MERCHANT`, `PAYMENT_AUTHENTICATION_METHOD_CD` = `PAYMENT_PIN` (1-4 A, 8-2 B, 9-5 A)',
     ' (1-4 A, 8-2 B). 본인 확인 부분은 결제 수단 상세의 애플리케이션 검사 (PYC-89 A)')
_rep(_P['check'], '`EASY_PAY_INNER_METHOD_CD` NOT NULL이고 `PAYMENT_AUTHENTICATION_PROVIDER_CD` = `EASY_PAY_PROVIDER`.', '`EASY_PAY_INNER_METHOD_CD` NOT NULL (본인 확인 주체는 결제 수단 상세의 애플리케이션 검사, PYC-89 A).')
_CK = {k: _rep(_P['check'], k, None) for k in [
    '승인이고 (`PAYMENT_METHOD_CD` IN (`CARD`, `ONE_CLICK`)이거나',
    '`PAYMENT_METHOD_CD` IN (`CARD`, `ONE_CLICK`)이고 승인이면 `PAYMENT_AUTHENTICATION_METHOD_CD`',
    '`PAYMENT_METHOD_CD`가 `VIRTUAL_ACCOUNT`가 아니면(NULL 포함) 가상계좌 컬럼',
    '`INSTALLMENT_MONTH_CNT` = 0이면',
    '`PAYMENT_PURPOSE_CD` = `ADDITIONAL`이면',
    '`CASH_RECEIPT_REQUESTED_YN` = Y이면',
    '`ESCROW_APPLIED_YN` = Y이면']}
_APP = '애플리케이션 검사 + 매일 검증 배치 (테이블을 넘는 조건, PYC-89 A, 주문 OC-131 A와 같은 방식). 어긋난 행은 결제 예외 수동 처리로 올린다: '

table(t='PAY_PAYMENT_METHOD_DETAIL', ko='결제 수단 상세 (결제와 1:1)', en='Payment Method Detail (1:1 with Payment)',
 desc=('결제 1건의 수단별 상세: 카드, 본인 확인, 가상계좌, 계좌이체·휴대폰. PG 응답에 수단 정보가 처음 올 때(승인, 카드 정보가 실린 실패 응답, 가상계좌 발급) 만든다 (PYC-90 B). '
       '이탈·결제창 닫음처럼 수단 정보가 없는 결제에는 행이 없으므로 외부 조인으로 읽는다. 결제 테이블에서 떼어 냈다 (컬럼 검토 PYC-87 B, 지시 규칙 5 예외, 결제 PK 공유, 결제 결정 2-4 A 변경).'),
 basis='결제 컬럼 검토 PYC-87~PYC-93, 2-4 A(PYC-87 B로 변경), 2-5 A, 4-1 A, 4-2 A, 8-1 A, 8-3 B, 9-2 A, 9-5 A, 10-2 A',
 pk='결제 PK 공유 (`PAYMENT_ID`가 PK 겸 FK, `AUTO_INCREMENT` 없음, PYC-87 B)', cache='-',
 delete='결제와 함께 지운다 (주문 10년 삭제 배치, 결제 만료 주문 삭제, PYC-151 A)',
 part='없음 (PYC-151 A, 11-1 A 변경). MySQL에는 참조 파티션이 없고 파티션 테이블은 FK를 걸 수도 받을 수도 없어, 결제 거래 테이블 10개는 파티션 없이 FK를 지킨다 (MY-7 A, 주문 OC-254 A와 같음)',
 keep='행: 결제와 같음. 개인정보(입금자명, 휴대폰 번호)는 결제 행의 보유 컬럼이 정한 파기 예정일에 파기 배치가 NULL로 바꾼다 (PYC-91 A, 8-6 A). 보유 공통 컬럼은 두지 않는다',
 cols=[('식별', [fk('PAYMENT_ID', '결제 ID', 'Payment Identifier', 'PAY_PAYMENT', extra='PK',
                   desc='결제 PK를 그대로 PK로 쓴다. 결제 1건당 최대 1행이 구조로 보장된다 (PYC-87 B). PG 응답에 수단 정보가 처음 올 때 만들고 뒤 응답은 UPDATE (PYC-90 B).')])]
      + [(g, _G[g]) for g in _DETAIL_G],
 idx=['IX (`PG_CARD_IDENTIFIER_VAL`, `CREATED_AT`) (카드별 실패 집계 9-2 A, 결제 테이블에서 옮김, PYC-88 C)',
      'IX `IX_PAY_PAYMENT_METHOD_DETAIL_DEPOSIT_DUE_AT` (`DEPOSIT_DUE_AT`). 입금 만료 배치는 최근 기한 범위와 결제 상태 `WAITING_DEPOSIT`을 조인해 찾는다 (4-2 A, 결제 테이블의 함수 인덱스 인덱스를 대신함, PYC-88 C) [제안]'],
 check=[_CK['`INSTALLMENT_MONTH_CNT` = 0이면'],
        _APP + _CK['승인이고 (`PAYMENT_METHOD_CD` IN (`CARD`, `ONE_CLICK`)이거나'],
        _APP + _CK['`PAYMENT_METHOD_CD` IN (`CARD`, `ONE_CLICK`)이고 승인이면 `PAYMENT_AUTHENTICATION_METHOD_CD`'],
        _APP + _CK['`PAYMENT_METHOD_CD`가 `VIRTUAL_ACCOUNT`가 아니면(NULL 포함) 가상계좌 컬럼'],
        _APP + '`PAYMENT_METHOD_CD` = `ONE_CLICK`이면 `PAYMENT_AUTHENTICATION_PROVIDER_CD` = `MERCHANT`, `PAYMENT_AUTHENTICATION_METHOD_CD` = `PAYMENT_PIN` (1-4 A, 9-5 A)',
        _APP + '`PAYMENT_METHOD_CD` = `EASY_PAY`이고 승인이면 `PAYMENT_AUTHENTICATION_PROVIDER_CD` = `EASY_PAY_PROVIDER` (2-5 A, 9-5 A)'])

table(t='PAY_PAYMENT_SUPPLEMENT', ko='결제 부가 정보 (결제와 1:1)', en='Payment Supplementary Information (1:1 with Payment)',
 desc=('결제 1건의 부가 정보: 현금영수증 신청, 결제대금예치, 추가 결제 원인, 부정 결제 판정, 미성년 한도·기기, 결제 혜택. '
       '테이블은 1차에 만들고 2차부터 쓴다 (PYC-228 A). 2차부터 결제 행과 같은 트랜잭션에서 항상 만들고 (PYC-90 B), 2차를 열 때 1차 결제 몫 행을 한 번에 만든다: 현금영수증 신청·결제대금예치 적용·미성년 한도 적용 여부는 N, 나머지는 NULL (PYC-92 재확인 B). '
       '결제 테이블에서 떼어 냈다 (컬럼 검토 PYC-87 B, 지시 규칙 5 예외, 결제 PK 공유).'),
 basis='결제 컬럼 검토 PYC-87~PYC-93, 5-10 A, 6-1 C, 6-3 C, 6-9 A, 8-3 B, 9-1 A, 9-4 A, 10-1 A, 10-3 B',
 pk='결제 PK 공유 (`PAYMENT_ID`가 PK 겸 FK, `AUTO_INCREMENT` 없음, PYC-87 B)', cache='-',
 delete='결제와 함께 지운다 (주문 10년 삭제 배치, 결제 만료 주문 삭제, PYC-151 A)',
 part='없음 (PYC-151 A, 11-1 A 변경). MySQL에는 참조 파티션이 없고 파티션 테이블은 FK를 걸 수도 받을 수도 없어, 결제 거래 테이블 10개는 파티션 없이 FK를 지킨다 (MY-7 A, 주문 OC-254 A와 같음)',
 keep='행: 결제와 같음. 개인정보(현금영수증 식별 번호)는 결제 행의 보유 컬럼이 정한 파기 예정일에 파기 배치가 NULL로 바꾼다 (PYC-91 A, 8-6 A). 보유 공통 컬럼은 두지 않는다',
 cols=[('식별', [fk('PAYMENT_ID', '결제 ID', 'Payment Identifier', 'PAY_PAYMENT', extra='PK',
                   desc='결제 PK를 그대로 PK로 쓴다. 결제 1건당 1행이 구조로 보장된다 (PYC-87 B). 2차부터 결제 행과 같은 트랜잭션에서 만든다 (PYC-90 B).')])] + _SUPP_G,
 idx=['IX `IX_PAY_PAYMENT_SUPPLEMENT_ADDRESS_CHANGE_ORDER_RECORD_ID` (FK), `IX_PAY_PAYMENT_SUPPLEMENT_SOURCE_CLAIM_ID` (FK, PYC-200 A), `IX_PAY_PAYMENT_SUPPLEMENT_CASH_RECEIPT_ISSUE_DUE_DT` (미발급 감시 배치, 6-3 C)',
      '미성년 월 사용액 합산(9-4 A)은 결제의 (`MEMBER_ID`, `APPROVED_AT`) 인덱스로 고른 행을 이 테이블과 조인해 `MINOR_LIMIT_APPLIED_YN` = Y만 센다 (PYC-88 C)'],
 check=['`CASH_RECEIPT_REQUESTED_YN` = Y이면 용도·식별 번호 유형·신청 일시 NOT NULL (6-1 C)',
        '`ESCROW_APPLIED_YN` = Y이면 두 상태 코드 NOT NULL. N이면 결제대금예치 컬럼 모두 NULL (6-9 A, PYC-80 A)',
        _APP + '승인 뒤 `CASH_RECEIPT_ISSUE_DUE_DT` <= 결제 승인일 + 5일 (6-3 C)',
        _APP + '`ESCROW_APPLIED_YN` = Y이면 결제 수단은 `VIRTUAL_ACCOUNT` 또는 `ACCOUNT_TRANSFER`(수단 NULL이면 막음) (6-9 A)',
        _APP + _CK['`PAYMENT_PURPOSE_CD` = `ADDITIONAL`이면'],
        '`ADDITIONAL_PAYMENT_REASON_CD` IN (`RETURN_DELIVERY_FEE`, `REPAIR_FEE`)이면 `SOURCE_CLAIM_ID` NOT NULL (사유가 NULL이면 통과, PYC-198 A)',
        '`GUARDIAN_MONTHLY_LIMIT_AMT`와 `MONTH_USED_BEFORE_PAYMENT_AMT`는 함께 NULL이거나 함께 NOT NULL. 값이 있으면 `MINOR_LIMIT_APPLIED_YN` = Y (PYC-187 A)',
        _APP + '추가 결제이고 `MINOR_LIMIT_APPLIED_YN` = Y이면 두 복사 값 NOT NULL이고 결제 요청 금액 + `MONTH_USED_BEFORE_PAYMENT_AMT` <= `GUARDIAN_MONTHLY_LIMIT_AMT` (결제 행과 걸친 조건, 9-4 A, PYC-187 A)'])
assert len(_CK['`CASH_RECEIPT_REQUESTED_YN` = Y이면']) and len(_CK['`ESCROW_APPLIED_YN` = Y이면'])  # 위에서 두 문장으로 나눠 다시 씀

# 표 순서: 결제 바로 뒤 (TABLE_GROUPS 순서가 정의서 순서)
TABLE_GROUPS[0] = (TABLE_GROUPS[0][0], ['PAY_PAYMENT', 'PAY_PAYMENT_METHOD_DETAIL', 'PAY_PAYMENT_SUPPLEMENT'] + TABLE_GROUPS[0][1][1:])
PG_SOURCED = {(('PAY_PAYMENT_METHOD_DETAIL' if c in _DETAIL_C else 'PAY_PAYMENT_SUPPLEMENT' if c in _SUPP_C else t) if t == 'PAY_PAYMENT' else t, c) for t, c in PG_SOURCED}
PHASE['PAY_PAYMENT_METHOD_DETAIL'] = '1차'  # PYC-92: 수단 상세 1차, 부가 정보 2차 (재확인 B)
del PHASE_COL[('PAY_PAYMENT', 'ADDRESS_CHANGE_ORDER_RECORD_ID')]  # 추가 결제 원인이 2차 테이블로 가서 FK도 그 테이블과 함께 2차
REUSE_NO_ROWS['CARD_ACQUIRER_CD'] = ('PAY_PAYMENT_METHOD_DETAIL', 'CARD_COMPANY_CD')  # 카드 그룹이 결제 수단 상세로 감 (PYC-87 B)

# =========================================================== 결제 처리 정보 분리 (PYC-109~PYC-113, 2026-12-02)
# 사용자 요청 "검토해"(외부 검토 34+34 분리안). 37+31 안(과세 분할은 기본, PYC-109 B)에서 판매 채널·요청 IP(PYC-110 A)와
# 결과 불명 조회 그룹(PYC-111 A)을 기본에 남겨 기본 43 + 1:1 결제 처리 정보 `PAY_PAYMENT_PROCESSING` 25(1차, PYC-112 B).
# 옮긴 확정 컬럼 23개는 확정을 유지한다 (PYC-113 A, 주문 OC-132 C와 같은 방식).
_G2 = dict(_P['cols'])
_MV = {g: [c for c in _G2[g] if c[0] in s] for g, s in [
    ('상태·결과', {'PG_PAYMENT_STATUS_RAW_VAL', 'PG_RESULT_CODE_RAW_VAL', 'PG_RESULT_MESSAGE_CN', 'RESULT_CONFIRM_REASON_CN',
                 'MANUAL_CHECK_REQUIRED_YN', 'MANUAL_CHECK_REASON_CD', 'MANUAL_CHECK_RESOLVED_AT', 'MANUAL_CHECK_RESOLVED_BY_ADMIN_USER_ID'}),
    ('결제 수단', {'PAYMENT_WINDOW_TYPE_CD', 'EASY_PAY_PROVIDER_CD', 'PG_EASY_PAY_PROVIDER_RAW_VAL', 'EASY_PAY_INNER_METHOD_CD',
                'EASY_PAY_INNER_CARD_AMT', 'EASY_PAY_INNER_CASH_AMT', 'SAVED_PAYMENT_METHOD_ID'}),
    ('PG·가맹점', {'PG_MID_VAL', 'MID_PURPOSE_CD', 'SETTLEMENT_METHOD_CD', 'CARD_MERCHANT_NO', 'MERCHANT_DISPLAY_NM', 'PG_APPROVAL_TRANSACTION_NO', 'PG_RECEIPT_URL'}),
    ('금액', {'CASH_RECEIPT_TARGET_AMT'}), ('단계별 일시', {'AUTHENTICATED_AT'})]}
_PROC_C = {c[0] for cs in _MV.values() for c in cs}
assert len(_PROC_C) == 24, len(_PROC_C)
_P['cols'] = [(g, [c for c in cs if c[0] not in _PROC_C]) for g, cs in _P['cols']]
_P['desc'] = _P['desc'].replace('(PYC-87 B, 2-4 A 변경). ', '(PYC-87 B, 2-4 A 변경). '
    'PG 응답·수동 처리, 결제창·간편결제, MID·정산·전표·현금영수증 대상 금액, 인증 일시는 1:1 결제 처리 정보 `PAY_PAYMENT_PROCESSING`(1차)에 둔다 (PYC-109 B). ')
_P['basis'] += ', PYC-109~PYC-113'

_rep(_P['idx'], ", `IX_PAY_PAYMENT_MANUAL_CHECK_RESOLVER_ADMIN_USER_ID` (FK)", '')
_MCO = _rep(_P['idx'], "IX `IX_PAY_PAYMENT_MANUAL_CHECK_OPEN`", None)
_rep(_P['idx'], "IX `IX_PAY_PAYMENT_SAVED_PAYMENT_METHOD_ID` (FK 없음, 8-2 B), ", 'IX ')
_CK2 = {k: _rep(_P['check'], k, None) for k in [
    '`PAYMENT_METHOD_CD` = `ONE_CLICK`이면 `SAVED_PAYMENT_METHOD_ID` NOT NULL',
    '`PAYMENT_METHOD_CD` NULL이면 `PAYMENT_WINDOW_TYPE_CD`',
    '`PAYMENT_METHOD_CD` = `EASY_PAY`이고 승인이면 (`EASY_PAY_PROVIDER_CD`',
    '`PAYMENT_METHOD_CD` = `EASY_PAY`이고 승인이면 `EASY_PAY_INNER_CARD_AMT`',
    '`PAYMENT_WINDOW_TYPE_CD` = `BILLING` ⇔',
    '상태가 `APPROVED`이면 `PG_APPROVAL_TRANSACTION_NO`',
    '`SETTLEMENT_METHOD_CD` = `CARD_DIRECT` ⇔',
    '`MID_PURPOSE_CD` = `BILLING` ⇔',
    '`RESULT_CONFIRM_ROUTE_CD` = `MANUAL`이면',
    '`MANUAL_CHECK_REQUIRED_YN` = Y ⇔ `MANUAL_CHECK_REASON_CD`',
    '`MANUAL_CHECK_RESOLVED_AT` NOT NULL ⇔',
    '`CASH_RECEIPT_TARGET_AMT` <= `APPROVED_AMT`']}
_rep(_P['check'], '`OUTSIDE_PG_REFUNDED_AMT`, `CASH_RECEIPT_TARGET_AMT` = 0이고', '`OUTSIDE_PG_REFUNDED_AMT` = 0이고')
_PR = '애플리케이션 검사 + 매일 검증 배치 (결제와 결제 처리 정보에 걸친 조건, PYC-109 B, PYC-89 A). 어긋난 행은 결제 예외 수동 처리로 올린다: '

table(t='PAY_PAYMENT_PROCESSING', ko='결제 처리 정보 (결제와 1:1)', en='Payment Processing Information (1:1 with Payment)',
 desc=('결제 1건의 처리 정보: PG 응답·수동 처리, 결제창·간편결제, MID·정산·전표·현금영수증 대상 금액, 인증 일시. '
       '결제 행과 같은 트랜잭션에서 항상 만든다(결제창 방식·MID는 행을 만들 때 정한다). 승인·결과 확정·수동 처리 때 결제 행과 함께 고치며, 잠금 순서는 주문 → 결제 → 결제 처리 정보다. '
       '상태·금액·결과 불명 조회·판매 채널·요청 IP는 결제에 남긴다 (PYC-110 A, PYC-111 A). '
       '결제 테이블에서 떼어 냈다 (컬럼 검토 PYC-109 B, 외부 검토 34+34안에서 과세 분할을 기본에 남긴 안, 지시 규칙 5 예외, 결제 PK 공유, 결제 결정 2-4 A 변경).'),
 basis='결제 컬럼 검토 PYC-109~PYC-113, 2-4 A(PYC-87 B, PYC-109 B로 변경), 1-7 C, 2-5 A, 2-6 A, 3-2 C, 6-2 A, 6-7 A, 8-2 B',
 pk='결제 PK 공유 (`PAYMENT_ID`가 PK 겸 FK, `AUTO_INCREMENT` 없음, PYC-109 B)', cache='-',
 delete='결제와 함께 지운다 (주문 10년 삭제 배치, 결제 만료 주문 삭제, PYC-151 A)',
 part='없음 (PYC-151 A, 11-1 A 변경). MySQL에는 참조 파티션이 없고 파티션 테이블은 FK를 걸 수도 받을 수도 없어, 결제 거래 테이블 10개는 파티션 없이 FK를 지킨다 (MY-7 A, 주문 OC-254 A와 같음)',
 keep='행: 결제와 같음. 개인정보 없음. 보유 공통 컬럼은 두지 않는다 (PYC-91 A)',
 cols=[('식별', [fk('PAYMENT_ID', '결제 ID', 'Payment Identifier', 'PAY_PAYMENT', extra='PK',
                   desc='결제 PK를 그대로 PK로 쓴다. 결제 1건당 1행이 구조로 보장된다. 결제 행과 같은 트랜잭션에서 만든다 (PYC-109 B).')]),
       ('PG 응답·수동 처리', _MV['상태·결과']),
       ('결제창·간편결제', _MV['결제 수단']),
       ('가맹점·정산·증빙', _MV['PG·가맹점'] + _MV['금액']),
       ('인증', _MV['단계별 일시'])],
 idx=[_MCO.replace('IX_PAY_PAYMENT_MANUAL_CHECK_OPEN', 'IX_PAY_PAYMENT_PROCESSING_MANUAL_CHECK_OPEN') + ' (결제 테이블에서 옮김, `CREATED_AT`은 결제 행과 같은 트랜잭션의 생성 일시)',
      'IX `IX_PAY_PAYMENT_PROCESSING_MANUAL_CHECK_RESOLVED_BY_ADMIN_USER_ID` (FK), `IX_PAY_PAYMENT_PROCESSING_SAVED_PAYMENT_METHOD_ID` (FK 없음, 8-2 B)'],
 check=[_CK2['`MANUAL_CHECK_REQUIRED_YN` = Y ⇔ `MANUAL_CHECK_REASON_CD`'],
        _CK2['`MANUAL_CHECK_RESOLVED_AT` NOT NULL ⇔'],
        '`PAYMENT_WINDOW_TYPE_CD` = `DIRECT_EASY_PAY`이면 `EASY_PAY_PROVIDER_CD` NOT NULL (행을 만들 때부터, PYC-83 A)',
        '`SETTLEMENT_METHOD_CD` = `CARD_DIRECT` ⇔ `CARD_MERCHANT_NO` NOT NULL. 정산 방식이 NULL이면 가맹점번호도 NULL (1-7 C, PYC-76 A, PYC-80 A)',
        _PR + _CK2['`PAYMENT_METHOD_CD` = `ONE_CLICK`이면 `SAVED_PAYMENT_METHOD_ID` NOT NULL'],
        _PR + _CK2['`PAYMENT_METHOD_CD` NULL이면 `PAYMENT_WINDOW_TYPE_CD`'],
        _PR + _CK2['`PAYMENT_METHOD_CD` = `EASY_PAY`이고 승인이면 (`EASY_PAY_PROVIDER_CD`'],
        _PR + _CK2['`PAYMENT_METHOD_CD` = `EASY_PAY`이고 승인이면 `EASY_PAY_INNER_CARD_AMT`'],
        _PR + _CK2['`PAYMENT_WINDOW_TYPE_CD` = `BILLING` ⇔'].replace('`DIRECT_EASY_PAY`이면 `EASY_PAY`이고 `EASY_PAY_PROVIDER_CD` NOT NULL', '`DIRECT_EASY_PAY`이면 `EASY_PAY`'),
        _PR + _CK2['상태가 `APPROVED`이면 `PG_APPROVAL_TRANSACTION_NO`'],
        _PR + '`SETTLEMENT_METHOD_CD` = `CARD_DIRECT`이면 `PAYMENT_METHOD_CD` IN (`CARD`, `ONE_CLICK`)이고 수단이 NULL이면 막는다 (1-7 C, PYC-76 A). 간편결제 안의 카드 정산 방식은 [확인 필요: 계약 PG]',
        _PR + _CK2['`MID_PURPOSE_CD` = `BILLING` ⇔'],
        _PR + _CK2['`RESULT_CONFIRM_ROUTE_CD` = `MANUAL`이면'],
        _PR + '결제 상태가 `APPROVED`가 아니면 `CASH_RECEIPT_TARGET_AMT` = 0 (PYC-70 A)',
        _PR + _CK2['`CASH_RECEIPT_TARGET_AMT` <= `APPROVED_AMT`']])
assert '`DIRECT_EASY_PAY`이면 `EASY_PAY`이고' in _CK2['`PAYMENT_WINDOW_TYPE_CD` = `BILLING` ⇔']
assert '`SETTLEMENT_METHOD_CD` = `CARD_DIRECT` ⇔' in _CK2['`SETTLEMENT_METHOD_CD` = `CARD_DIRECT` ⇔']

TABLE_GROUPS[0] = (TABLE_GROUPS[0][0], ['PAY_PAYMENT', 'PAY_PAYMENT_PROCESSING'] + TABLE_GROUPS[0][1][1:])
PG_SOURCED = {(('PAY_PAYMENT_PROCESSING' if c in _PROC_C else t) if t == 'PAY_PAYMENT' else t, c) for t, c in PG_SOURCED}
PHASE['PAY_PAYMENT_PROCESSING'] = '1차'
CONFIRMED_GROUPS |= {('PAY_PAYMENT_PROCESSING', g) for g in ('PG 응답·수동 처리', '결제창·간편결제', '가맹점·정산·증빙')}  # PYC-113 A
for _k, _v in list(REUSE_NO_ROWS.items()):
    if _v[0] == 'PAY_PAYMENT' and _v[1] in _PROC_C: REUSE_NO_ROWS[_k] = ('PAY_PAYMENT_PROCESSING', _v[1])

# =========================================================== 결제 취소 분리 (PYC-122~PYC-127, 2026-12-02)
# 사용자 지시 "5 결제 취소도 테이블이 좀 무겁다. 2개 테이블로 분리하는 방안 검토해." (외부 검토 27+27안).
# 기본 `PAY_PAYMENT_REFUND` 27 + 1:1 결제 취소 상세 `PAY_PAYMENT_REFUND_DETAIL` 27(PK 포함, 1차, 취소 행과 함께 항상 만듦).
_C = next(x for x in T if x['t'] == 'PAY_PAYMENT_REFUND')
_CG = {c[0]: c for g, cs in _C['cols'] for c in cs}
def _pick(names): return [_CG[n] for n in names.split()]
_C['cols'] = [('식별', [c for g, cs in _C['cols'] if g == '식별' for c in cs]),
              ('원인', [c for g, cs in _C['cols'] if g == '원인' for c in cs]),
              ('처리 상태·실행 일정', _pick('PAYMENT_REFUND_PROCESS_STATUS_CD REQUESTED_AT COMPLETED_AT FAILED_AT RETRY_CNT NEXT_RETRY_AT INQUIRY_CNT NEXT_INQUIRY_AT LAST_INQUIRY_AT PG_CANCEL_TRANSACTION_NO')),
              ('금액', _pick('REFUND_AMT REFUND_METHOD_CD TAXABLE_SUPPLY_AMT VAT_AMT TAX_EXEMPT_AMT CASH_RECEIPT_TARGET_CANCEL_AMT'))]
_CD_G = [('PG 응답', _pick('PG_RESULT_CODE_RAW_VAL PG_RESULT_MESSAGE_CN CANCEL_TIME_CARD_ACQUIRE_STATUS_CD')),
         ('예외 수동 처리', _pick('MANUAL_CHECK_REQUIRED_YN REFUND_MANUAL_CHECK_REASON_CD MANUAL_CHECK_RESOLVED_AT MANUAL_CHECK_RESOLVED_BY_ADMIN_USER_ID')),
         ('즉시 할인·차감', _pick('CARD_ISSUER_INSTANT_DISCOUNT_CANCEL_AMT EASY_PAY_PROVIDER_INSTANT_DISCOUNT_CANCEL_AMT PG_INSTANT_DISCOUNT_CANCEL_AMT REFUND_DEDUCTION_AMT REFUND_DEDUCTION_REASON_CD')),
         ('환불 계좌·예치금', _pick('REFUND_BANK_CD REFUND_ACCOUNT_NUMBER_ENC MASKED_REFUND_ACCOUNT_NO REFUND_ACCOUNT_HOLDER_NM ACCOUNT_HOLDER_VERIFICATION_RESULT_CD ACCOUNT_HOLDER_VERIFIED_AT TRANSFER_REFERENCE_NO TRANSFER_STARTED_AT TRANSFER_FAILURE_REASON_CN DEPOSIT_CREDIT_CONSENTED_AT')),
         ('환불 기한·전표', _pick('REFUND_BASE_DT REFUND_DUE_DT REFUND_FULFILLED_AT REFUND_DELAY_DAY_CNT CUSTOMER_CAUSED_DELAY_YN PG_CANCEL_RECEIPT_URL'))]
_CANCEL_DC = {c[0] for g, cs in _CD_G for c in cs}
assert len(_CANCEL_DC) == 28 and sum(len(cs) for g, cs in _C['cols']) == 25  # PYC-182 A로 원인 FK 2개를 뺌 (전에는 27), PYC-212 A로 이체 참조 번호·시작 일시를 더함 (전에는 26)
_C['desc'] += (' PG 응답·예외 수동 처리·즉시 할인 취소·환불 차감·환불 계좌·예치금 동의·환불 기한·전표는 1:1 결제 취소 상세 `PAY_PAYMENT_REFUND_DETAIL`에 둔다 (PYC-122 A). '
               '취소 행과 같은 트랜잭션에서 상세 행도 만든다 (PYC-124 A).')
_C['basis'] += ', 컬럼 검토 PYC-122~PYC-127'
_C['keep'] += '. 결제 취소 상세의 개인정보(환불 계좌·예금주)도 이 행의 파기 예정일로 같은 트랜잭션에서 함께 파기한다 (PYC-91 A와 같은 방식)'

_rep(_C['idx'], ', `IX_PAY_PAYMENT_REFUND_NEXT_RETRY_AT` (함수 인덱스: 상태 `REQUESTED`·`UNKNOWN`·`FAILED`이고 예외 수동 처리이 아닌 행만, 5-9 A), `IX_PAY_PAYMENT_CANCEL_REFUND_DUE_DT` (함수 인덱스: 이행 전 행만, 5-8 A)',
     ', `IX_PAY_PAYMENT_REFUND_NEXT_RETRY_AT` (함수 인덱스: 상태 `REQUESTED`·`UNKNOWN`·`FAILED`이고 `NEXT_RETRY_AT`이 있는 행만, 5-9 A). 예외 수동 처리로 넘길 때 같은 트랜잭션에서 `NEXT_RETRY_AT`을 비우고, 배치는 잠근 뒤 상세의 수동 처리 표시를 다시 확인한다 (PYC-123 A)')
_CMO = _rep(_C['idx'], 'IX `IX_PAY_PAYMENT_CANCEL_MANUAL_CHECK_OPEN`', None)
_CK3 = {k: _rep(_C['check'], k, None) for k in [
    '`REFUND_METHOD_CD` = `BANK_TRANSFER`이면 환불 계좌 컬럼',
    '`PAYMENT_REFUND_PROCESS_STATUS_CD` = `COMPLETED`이면',
    '`REFUND_DEDUCTION_AMT` > 0 ⇔',
    '`MANUAL_CHECK_REQUIRED_YN` = Y ⇔ `REFUND_MANUAL_CHECK_REASON_CD`']}
_C['check'].insert(1, '`PAYMENT_REFUND_PROCESS_STATUS_CD` = `COMPLETED`이면 `COMPLETED_AT` NOT NULL (5-9 A)')
assert '환불 방법이 `BANK_TRANSFER`이고 완료면 `ACCOUNT_HOLDER_VERIFICATION_RESULT_CD` = `MATCHED`' in _CK3['`PAYMENT_REFUND_PROCESS_STATUS_CD` = `COMPLETED`이면']
_CAPP = '애플리케이션 검사 + 매일 검증 배치 (결제 취소와 결제 취소 상세에 걸친 조건, PYC-125 A, PYC-89 A). 어긋난 행은 결제 예외 수동 처리로 올린다: '

table(t='PAY_PAYMENT_REFUND_DETAIL', ko='결제 환불 상세 (결제 환불과 1:1)', en='Payment Cancellation Detail (1:1 with Payment Cancellation)',
 desc=('결제 취소 1행의 상세: PG 응답, 예외 수동 처리, 즉시 할인 취소·환불 차감, 환불 계좌·예치금 동의, 환불 기한·전표. '
       '취소 행과 같은 트랜잭션에서 항상 만든다(환급 기한·차감은 요청 때 정함, PYC-124 A). 송금 실패로 새 계좌에 다시 보낼 때는 새 취소 행과 새 상세 행을 만든다 (5-6 A). '
       '결제 취소 테이블에서 떼어 냈다 (컬럼 검토 PYC-122 A, 지시 규칙 5 예외, 결제 취소 PK 공유).'),
 basis='결제 컬럼 검토 PYC-122~PYC-127, PYC-212 A, PYC-213 A, 4-4 A, 5-5 A, 5-6 A, 5-8 A, 5-9 A, 5-10 A, 6-7 A, 10-1 A',
 pk='결제 취소 PK 공유 (`PAYMENT_REFUND_ID`가 PK 겸 FK, `AUTO_INCREMENT` 없음, PYC-122 A)', cache='-',
 delete='삭제하지 않음 (거래). 결제 취소와 함께 지운다 (주문 10년 삭제 배치, 결제 만료 주문 삭제, PYC-151 A)',
 part='없음 (PYC-151 A, 11-1 A 변경). MySQL에는 참조 파티션이 없고 파티션 테이블은 FK를 걸 수도 받을 수도 없어, 결제 거래 테이블 10개는 파티션 없이 FK를 지킨다 (MY-7 A, 주문 OC-254 A와 같음)',
 keep='행: 결제 취소와 같음. 개인정보(환불 계좌 암호문·마스킹 값, 예금주)는 결제 취소 행의 보유 컬럼이 정한 파기 예정일에 파기 배치가 NULL로 바꾼다 (PYC-91 A와 같은 방식). 보유 공통 컬럼은 두지 않는다',
 cols=[('식별', [fk('PAYMENT_REFUND_ID', '결제 환불 ID', 'Payment Cancellation Identifier', 'PAY_PAYMENT_REFUND', extra='PK',
                   desc='결제 취소 PK를 그대로 PK로 쓴다. 취소 1행당 1행이 구조로 보장된다. 취소 행과 같은 트랜잭션에서 만든다 (PYC-122 A, PYC-124 A).')])] + _CD_G,
 idx=['IX `IX_PAY_PAYMENT_REFUND_DETAIL_REFUND_DUE_DT` (함수 인덱스: 이행 전 행만, 5-8 A, 결제 취소 테이블에서 옮김)',
      _CMO.replace('IX_PAY_PAYMENT_CANCEL_MANUAL_CHECK_OPEN', 'IX_PAY_PAYMENT_REFUND_DETAIL_MANUAL_CHECK_OPEN').replace('IX_PAY_PAYMENT_CANCEL_MANUAL_CHECK_RESOLVER_ADMIN_USER_ID', 'IX_PAY_PAYMENT_REFUND_DETAIL_MCR_ADMIN_USER_ID')
      + '. 결제 취소 테이블에서 옮김, `CREATED_AT`은 취소 행과 같은 트랜잭션의 생성 일시',
      'UK `UK_PAY_PAYMENT_REFUND_DETAIL_TRANSFER_REFERENCE_NO` (`TRANSFER_REFERENCE_NO`) (NULL 여러 개 허용, PYC-212 A)'],
 check=[_CK3['`REFUND_DEDUCTION_AMT` > 0 ⇔'],
        '`(TRANSFER_REFERENCE_NO IS NULL) = (TRANSFER_STARTED_AT IS NULL)` (PYC-212 A)',
        _CAPP + '이체 참조 번호가 있으면 환불 방법이 `BANK_TRANSFER` (PYC-212 A)',
        _CK3['`MANUAL_CHECK_REQUIRED_YN` = Y ⇔ `REFUND_MANUAL_CHECK_REASON_CD`'],
        _CAPP + _CK3['`REFUND_METHOD_CD` = `BANK_TRANSFER`이면 환불 계좌 컬럼'],
        _CAPP + '환불 방법이 `BANK_TRANSFER`이고 처리 상태가 `COMPLETED`이면 `ACCOUNT_HOLDER_VERIFICATION_RESULT_CD` = `MATCHED` (5-6 A)'])

TABLE_GROUPS[0] = (TABLE_GROUPS[0][0], [x for x in TABLE_GROUPS[0][1] if x != 'PAY_PAYMENT_REFUND_DETAIL'])
_tg = TABLE_GROUPS[0][1]; _tg.insert(_tg.index('PAY_PAYMENT_REFUND') + 1, 'PAY_PAYMENT_REFUND_DETAIL')
PG_SOURCED = {(('PAY_PAYMENT_REFUND_DETAIL' if c in _CANCEL_DC else t) if t == 'PAY_PAYMENT_REFUND' else t, c) for t, c in PG_SOURCED}
PHASE['PAY_PAYMENT_REFUND_DETAIL'] = '1차'
PHASE['PAY_CASH_RECEIPT'] = PHASE['PAY_PAYMENT_SUPPLEMENT'] = '1차'  # 2026-12-19 PYC-224 A·PYC-225 A로 1차에 만들고, 쓰는 때는 PYC-228 A로 2차 (1차 생성 · 2차 사용)
P1_UNCONFIRMED_TABLES = {'PAY_CASH_RECEIPT', 'PAY_PAYMENT_SUPPLEMENT'}  # 1차 확정(2026-12-05) 뒤 1차로 당긴 테이블은 행 전체 확정 칸을 비움 (다른 도메인과 같은 장치)

# =========================================================== 값 행 펼치기 (PYC-137 B, 2026-12-02)
# 값 목록 재사용 컬럼(PYC-51 A)과 같은 이름 코드 컬럼(PYC-86 A)도 참조 행으로 접지 않고 값 행을 펼친다.
# 재사용 그룹 표시(`REUSE`)는 그대로 두어 코드 그룹 수에서 빼고, 설명에 원래 컬럼과 값 목록 CK를 함께 고친다고 적는다.
REUSE_ORIGIN = dict(REUSE_NO_ROWS)
# FK 인덱스 (2026-12-05 PYC-165 B): MySQL이 FK에 자동으로 만드는 인덱스를 정의서에 적는다(주문 OC-306 A와 같음). 1차 테이블에 생기는 행은 사용자가 확정하지 않았으므로 확정 칸을 비운다(`UNCONFIRMED_X`, 행 문구의 표시 문자열).
for _t, _c in [('PAY_PAYMENT_REFUND', 'REFUND_REQUEST_ID'), ('PAY_POINT_LEDGER', 'RESTORED_FROM_POINT_LEDGER_ID'), ('PAY_POINT_LEDGER', 'ORIGINAL_POINT_LEDGER_ID'),
               ('PAY_DEPOSIT_LEDGER', 'ORIGINAL_DEPOSIT_LEDGER_ID'), ('PAY_CASH_RECEIPT', 'PREVIOUS_CASH_RECEIPT_ID'), ('PAY_TAX_INVOICE', 'ORIGINAL_TAX_INVOICE_ID')]:
    next(x for x in T if x['t'] == _t)['idx'].append(f'IX `IX_{_t}_{_c}` (FK, PYC-165 B)')
# 1차 확정(`pay/render.py`의 `P1_CONFIRMED`) 뒤 이름·뜻이 바뀐 1차 코드 값: 값 행 확정 칸을 비운다 (2026-12-05 PYC-190 A, 키 (테이블, 컬럼, 값))
UNCONFIRMED_COLS = {('PAY_PAYMENT_REFUND_DETAIL', c) for c in ('TRANSFER_REFERENCE_NO', 'TRANSFER_STARTED_AT')} | {('PAY_PG_SETTING', c) for c in ('APPLY_START_AT', 'APPLY_END_AT')}  # 1차 확정 뒤 더함 (2026-12-12 PYC-212 A). 2026-12-05 PYC-195 A로 PG_CODE_GROUP_CD(PYC-192 A) 확정 (전 값은 git 이력)
# 값 단위 차수 (2026-12-06 PYC-202 A): 1차 테이블 컬럼의 값 중 2차부터 쓰는 값. 정의서 차수 칸과 1차 확정 체크가 이것을 따른다 (키 (테이블, 컬럼, 값))
PHASE_VAL = {('PAY_PAYMENT_REFUND_DETAIL', 'REFUND_DEDUCTION_REASON_CD', v): '2차' for v in ('RETURN_DELIVERY_FEE', 'FREEBIE_NOT_RETURNED', 'MULTIPLE')}
PHASE_VAL.update({(t, c, 'GIFT_CERTIFICATE'): '2차' for t, c in (('PAY_PAYMENT', 'PAYMENT_METHOD_CD'), ('PAY_PG_SETTING', 'PAYMENT_METHOD_CD'), ('PAY_PG_API_LOG', 'PAYMENT_METHOD_SCOPE_CD'), ('PAY_PG_METRIC_5MIN', 'PAYMENT_METHOD_SCOPE_CD'))})  # PYC-216 A (2026-12-13)
UNCONFIRMED_VALS = {('PAY_REFUND_REQUEST', 'PAYMENT_REFUND_REASON_CD', 'CUSTOMER_WITHDRAWAL_REFUND'), ('PAY_PAYMENT_REFUND', 'REFUND_EXECUTION_REASON_CD', 'CUSTOMER_WITHDRAWAL_REFUND')}  # PYC-218 A (2026-12-13) 1차 확정 뒤 더한 값. 2026-12-05 PYC-193 A로 OUT_OF_STOCK_REFUND·OUT_OF_STOCK_REFUND(PYC-190 A) 확정 (전 값은 git 이력)
UNCONFIRMED_X = {'PYC-212 A'}  # 1차 확정 뒤 더한 UK·CHECK (2026-12-12). 2026-12-05 PYC-194 A로 PYC-182 A·PYC-183 A CHECK 행 확정 (전 값은 git 이력)
REUSE_NO_ROWS = {}
SAME_NAME_FOLD = False

# 2차 확정 12개 (PYC-229~PYC-235)는 phase2.py가 위 정의를 고쳐 만든다 (2026-12-25)
import os
exec(compile(open(os.path.join(os.path.dirname(os.path.abspath(__file__)), 'phase2.py'), encoding='utf-8').read(), 'phase2.py', 'exec'))

# =========================================================== 결제의 연결 구분 (정산 WC-462 A, 사용자 2026-12-25 15:30). 1차 표이지만 `next`에만 넣는다
_PP = next(x for x in T if x['t'] == 'PAY_PAYMENT_PROCESSING')
_pg = next(i for i, (g, _) in enumerate(_PP['cols']) if g == '가맹점·정산·증빙')
_PP['cols'][_pg] = (_PP['cols'][_pg][0], list(_PP['cols'][_pg][1]) + [('PG_ENVIRONMENT_CD', 'PG 연결 구분 코드', 'PG Environment Code', 'VARCHAR(20)', 'N', '', 'CK (값 목록)',
    '이 결제를 어느 연결로 처리했는지. 서버가 결제 행을 만들 때 연결한 결제사 어댑터가 알려 준 값을 적는다. 화면과 요청 본문으로 받지 않고 기본값이 없다. 한 번 적으면 바꾸지 못한다(앱의 DB 계정에 이 칸을 고칠 권한을 주지 않음). 실제 정산은 `LIVE`만 넣는다. 시험 계정이라도 실제 돈이 오갔으면 `LIVE`다. 취소와 환불은 이 결제의 값을 따른다 (WC-462 A).')])
_PP['check'].append('DB 권한 + 애플리케이션 검사: 앱 계정은 이 표의 다른 칸만 고칠 수 있고 `PG_ENVIRONMENT_CD`의 UPDATE 권한이 없다. 승인을 요청하기 직전에 지금 연결한 결제사의 구분과 다르면 승인하지 않는다 (WC-462 A)')
CODES['PG_ENVIRONMENT_CD'] = [('LIVE', '실제', 'Live', '실제 상점으로 연결. 실제 돈이 오간다', 1), ('PG_TEST', 'PG 시험', 'PG Test', 'PG가 준 시험 상점으로 연결. 돈이 오가지 않는다', 2), ('FAKE', '가짜', 'Fake', '우리 서버 안의 가짜 결제사. PG에 연결하지 않는다', 3)]
UNCONFIRMED_COLS |= {('PAY_PAYMENT_PROCESSING', 'PG_ENVIRONMENT_CD')}  # 1차 확정 뒤 더함
P2_SQL[('PAY_PAYMENT_PROCESSING', 'ck', _PP['check'][-1])] = [('APP', '앱 계정의 권한은 db/callback/afterMigrate__app_grants.sql, 승인 직전의 확인은 결제 서버 (WC-462 A)')]
