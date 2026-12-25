# 생산·소싱 4차: 협력사 지급 계좌와 지급 건의 계좌 칸 (10번 2026-12-25). data.py 끝에서 phase4d.py 다음에 실행한다.
# 사용자 승인 2026-12-25 11:25 (1번 창): 계좌표 A(38칸), 지급건계좌칸 A(40칸), 연락처유예 A(30일), WC-428 C. 조건 13개는 docs/db/2-4차구현/01_승인묶음.md
_SPL = _B4['SCM_SUPPLIER']
_BA = dict(t='SCM_SUPPLIER_BANK_ACCOUNT', ko='협력사 지급 계좌', en='Supplier Bank Account',
 desc='협력사가 대금을 받는 계좌. 행 하나가 한 계좌의 한 버전이다 (WC-428 C). 은행, 번호, 예금주, 통화가 바뀌면 앞 행을 고치지 않고 버전을 올린 새 행을 만들어 확인과 승인을 다시 받는다. '
  '등록, 독립 확인, 승인은 서로 다른 세 사람이 각자 로그인해 누른다. 승인하는 순간 같은 시각으로 앞 버전을 끝낸다. 실제 계좌, 은행 연동, 송금은 하지 않고 미리 정한 합성 계좌 목록에 있는 번호만 받는다. '
  '예: 한빛어패럴이 거래 은행을 바꿔 계좌 1의 버전 2를 등록하고, 생산 담당이 계약서의 대표 전화로 확인한 뒤 재무 승인자가 승인.',
 basis='WC-428 C, 선행 5 (암호화), WC-257 A', pk='대리 PK `SUPPLIER_BANK_ACCOUNT_ID` `AUTO_INCREMENT`. (협력사, 계좌 순번, 버전) UK',
 delete='지우지 않는다. 상태로 끝내고 민감정보만 비운다', part='없음',
 keep='계좌번호 암호문, 마스킹 번호, HMAC, 예금주, 확인 연락처는 계좌를 끝내고 그 계좌로 나갈 지급이 모두 끝난 뒤 정책값 `SUPPLIER_CONTACT_RETENTION`(12개월), 반려는 30일. 행은 그 계좌를 적은 지급 건과 같은 날까지',
 cols=[('식별', [('SUPPLIER_BANK_ACCOUNT_ID', '협력사 지급 계좌 ID', 'Supplier Bank Account Identifier', 'BIGINT', 'N', '', 'PK', ''),
   fk('SUPPLIER_VENDOR_ID', '협력사 식별 번호', 'Supplier Identifier', 'SCM_SUPPLIER', extra='UK'),
   ('ACCOUNT_SN', '계좌 순번', 'Account Sequence Number', 'INT', 'N', '', 'UK, CK (1 이상)', '협력사의 몇 번째 계좌인지. 예: 원화 1, 달러 2.'),
   ('ACCOUNT_VER', '계좌 버전', 'Account Version', 'INT', 'N', '1', 'UK, CK (1 이상)', '같은 순번의 몇 번째 내용인지.')]),
  ('계좌', [('CURRENCY_CD', '통화 코드', 'Currency Code', 'CHAR(3)', 'N', '', 'CK (값 목록)', '이 계좌로 받는 통화.'),
   ('BANK_CD', '은행 코드', 'Bank Code', 'VARCHAR(20)', 'Y', '', 'CK (테이블 수준)', '국내 은행. 회원 은행 그룹 `BANK` 재사용 (값 목록은 회원 공통코드).'),
   ('BANK_IDENTIFIER_CD', '해외 은행 식별 코드', 'Bank Identifier Code', 'VARCHAR(11)', 'Y', '', 'CK (테이블 수준)', 'SWIFT 코드 8자리 또는 11자리. 국내 은행 코드와 둘 중 하나만.'),
   ('ACCOUNT_NUMBER_ENC', '계좌번호 암호문', 'Account Number Ciphertext', 'VARBINARY(105)', 'Y', '', 'CK (테이블 수준)', 'AES-256-GCM. 첫 바이트가 키 버전이라 키를 바꿔도 옛 값을 읽는다 (선행 5). 번호 앞에 `협력사 ID:계좌 순번:버전|`을 붙여 함께 암호화하고, 풀 때 이 행의 값과 다르면 거절한다. 암호문을 다른 협력사 행으로 옮겨도 쓰이지 않는다. 번호는 34자까지.'),
   ('MASKED_ACCOUNT_NO', '마스킹 계좌번호', 'Masked Account Number', 'VARCHAR(40)', 'Y', '', 'CK (테이블 수준)', '파기하면 비운다. 그 뒤 화면에는 "계좌 1, 버전 2"만 보인다. 화면에는 이 값만 보인다. 확인하는 사람의 화면에는 이것도 보이지 않는다.'),
   ('ACCOUNT_NUMBER_HASH', '계좌번호 HMAC', 'Account Number HMAC', 'BINARY(32)', 'Y', '', 'CK (테이블 수준)', '같은 번호인지 비교할 때만 쓴다. HMAC-SHA256이고 암호화와 다른 키를 쓴다. 키가 없으면 번호를 하나씩 대입해 알아낼 수 없다.'),
   ('HASH_KEY_VER', 'HMAC 키 버전', 'HMAC Key Version', 'VARCHAR(10)', 'Y', '', 'CK (테이블 수준)', '키를 바꾸면 암호문을 풀어 새 키로 다시 계산한다.'),
   ('ACCOUNT_HOLDER_NM', '예금주 이름', 'Account Holder Name', 'VARCHAR(100)', 'Y', '', 'CK (테이블 수준)', ''),
   txt('ACCOUNT_HOLDER_DIFFERENCE_REASON_CN', '예금주가 다른 까닭', 'Account Holder Difference Reason', 167, '예금주가 협력사 이름과 다르면 필수 (앱 검사).')]),
  ('사용', [cd('SUPPLIER_BANK_ACCOUNT_STATUS_CD', '계좌 상태 코드', 'Supplier Bank Account Status Code', n=20, d="'REGISTERED'", ck='CK (값 목록), CK (테이블 수준)', desc='등록 → 확인됨 → 승인 → 종료. 반려, 사용 중지. 변경은 `SYS_STATUS_HIST`.'),
   ts('APPLY_START_AT', '적용 시작 일시', 'Apply Start At', '승인한 시각. 이 시각부터 쓴다.', ck='CK (테이블 수준)'),
   ts('APPLY_END_AT', '적용 종료 일시', 'Apply End At', '이 시각 앞까지 쓴다(이 시각은 들어가지 않음). 새 버전의 시작 일시와 같은 값이라 겹치지도 비지도 않는다.', ck='CK (테이블 수준)')]),
  ('변경 요청', [ts('CHANGE_REQUESTED_AT', '변경 요청 일시', 'Change Requested At', '협력사가 계좌를 알려 온 시각.', null='N'),
   txt('CHANGE_REASON_CN', '등록·변경 사유', 'Change Reason', 334, '어떤 길로 무엇을 요청했는지. 예: 거래 은행을 바꿨다는 메일.', null='N')]),
  ('독립 확인', [cd('VERIFICATION_METHOD_CD', '확인 방법 코드', 'Verification Method Code', 'Y', n=20, ck='CK (값 목록), CK (테이블 수준)', desc='메일 답장은 값에 없다.'),
   cd('VERIFICATION_CONTACT_SOURCE_CD', '확인 연락처 출처 코드', 'Verification Contact Source Code', 'Y', ck='CK (값 목록), CK (테이블 수준)', desc='변경 요청에 적힌 번호는 값에 없다. 새 협력사나 저장된 연락처가 30일 안에 바뀐 협력사는 계약서나 공공 등록 정보로 확인한다.'),
   ts('VERIFICATION_CONTACT_CONFIRMED_AT', '연락처 확인 일시', 'Verification Contact Confirmed At', '그 연락처가 맞다고 확인된 시각. 저장된 담당자와 계약서는 변경 요청보다 앞서야 한다 (CHECK). 저장된 담당자는 정책값 `SUPPLIER_CONTACT_HOLD_DAYS`(30일)보다 더 앞서야 한다 (서버 검사). 공공 등록 정보는 우리가 따로 찾아본 시각.', ck='CK (테이블 수준)'),
   ('MASKED_VERIFICATION_CONTACT_NO', '마스킹 확인 연락처', 'Masked Verification Contact Number', 'VARCHAR(40)', 'Y', '', 'CK (테이블 수준)', '원문은 두지 않는다.'),
   adm('VERIFIED_BY_ADMIN_USER_ID', '확인 관리자 식별 번호', 'Verified By Administrator Identifier', '등록자, 승인자와 모두 다른 사람 (CHECK).'),
   ts('VERIFIED_AT', '확인 일시', 'Verified At', '', ck='CK (테이블 수준)'),
   txt('VERIFICATION_RESULT_CN', '확인 내용', 'Verification Result', 334, '통화한 사람은 이름 없이 직책만 적는다. 협력사가 불러 준 번호와 등록한 번호의 HMAC이 같을 때만 저장된다.')]),
  ('등록·승인', [adm('REGISTERED_BY_ADMIN_USER_ID', '등록 관리자 식별 번호', 'Registered By Administrator Identifier', '재무 담당.', null='N'),
   adm('APPROVED_BY_ADMIN_USER_ID', '승인 관리자 식별 번호', 'Approved By Administrator Identifier', '재무 승인자. 등록자, 확인자와 모두 다른 사람 (CHECK).'),
   ts('APPROVED_AT', '승인 일시', 'Approved At', '', ck='CK (테이블 수준)'),
   txt('STATUS_CHANGE_REASON_CN', '반려·중지·종료 사유', 'Status Change Reason', 167, '그 세 상태면 필수 (CHECK).')]),
  ('파기', [dt('PII_RETENTION_END_DT', '파기 예정 일자', 'Personal Information Retention End Date', '종료하거나 반려할 때 정한다.'),
   ts('PII_PURGED_AT', '파기 일시', 'Personal Information Purged At', '암호문, 마스킹 번호, HMAC, 예금주, 확인 연락처를 비운 시각. 다시 채울 수 없다.', ck='CK (테이블 수준)')]),
  ('동시 수정', [('ROW_VER', '행 버전', 'Row Version', 'BIGINT', 'N', '0', 'CK (0 이상)', '확인, 승인, 중지 때 1 올리고 `WHERE ROW_VER = ?`로 동시 처리를 막는다.')])],
 check=["`ACCOUNT_VER >= 1 AND ACCOUNT_SN >= 1`",
  "`(BANK_CD IS NULL) <> (BANK_IDENTIFIER_CD IS NULL)` (국내 또는 해외 하나)",
  "`BANK_IDENTIFIER_CD IS NULL OR REGEXP_LIKE(BANK_IDENTIFIER_CD, '^[A-Z0-9]{8}([A-Z0-9]{3})?$')`",
  "`(ACCOUNT_NUMBER_ENC IS NULL) = (PII_PURGED_AT IS NOT NULL) AND (ACCOUNT_NUMBER_HASH IS NULL) = (PII_PURGED_AT IS NOT NULL) AND (HASH_KEY_VER IS NULL) = (PII_PURGED_AT IS NOT NULL) AND (ACCOUNT_HOLDER_NM IS NULL) = (PII_PURGED_AT IS NOT NULL) AND (MASKED_ACCOUNT_NO IS NULL) = (PII_PURGED_AT IS NOT NULL)` (파기 전에는 모두 있고, 파기하면 모두 비움)",
  "`PII_PURGED_AT IS NULL OR (SUPPLIER_BANK_ACCOUNT_STATUS_CD IN ('ENDED', 'REJECTED') AND MASKED_VERIFICATION_CONTACT_NO IS NULL)` (끝난 계좌만 파기)",
  "`(VERIFIED_AT IS NOT NULL) + (VERIFICATION_METHOD_CD IS NOT NULL) + (VERIFICATION_CONTACT_SOURCE_CD IS NOT NULL) + (VERIFICATION_CONTACT_CONFIRMED_AT IS NOT NULL) + (VERIFIED_BY_ADMIN_USER_ID IS NOT NULL) + (VERIFICATION_RESULT_CN IS NOT NULL) IN (0, 6)` (확인 기록은 모두 있거나 모두 없음)",
  "`(MASKED_VERIFICATION_CONTACT_NO IS NOT NULL) = (VERIFIED_AT IS NOT NULL AND PII_PURGED_AT IS NULL)` (확인했으면 연락처도, 파기하면 비움)",
  "`VERIFIED_BY_ADMIN_USER_ID IS NULL OR VERIFIED_BY_ADMIN_USER_ID <> REGISTERED_BY_ADMIN_USER_ID` (등록자 ≠ 확인자)",
  "`APPROVED_BY_ADMIN_USER_ID IS NULL OR (VERIFIED_BY_ADMIN_USER_ID IS NOT NULL AND APPROVED_BY_ADMIN_USER_ID <> REGISTERED_BY_ADMIN_USER_ID AND APPROVED_BY_ADMIN_USER_ID <> VERIFIED_BY_ADMIN_USER_ID)` (세 사람이 모두 다름, 확인 없이 승인 불가)",
  "`VERIFICATION_CONTACT_SOURCE_CD IS NULL OR VERIFICATION_CONTACT_SOURCE_CD = 'OFFICIAL_REGISTRY' OR VERIFICATION_CONTACT_CONFIRMED_AT < CHANGE_REQUESTED_AT` (요청보다 먼저 확인된 연락처)",
  "`VERIFIED_AT IS NULL OR (VERIFIED_AT >= CHANGE_REQUESTED_AT AND VERIFIED_AT >= VERIFICATION_CONTACT_CONFIRMED_AT)`",
  "`(APPROVED_BY_ADMIN_USER_ID IS NULL) = (APPROVED_AT IS NULL) AND (APPROVED_AT IS NULL OR APPROVED_AT >= VERIFIED_AT)`",
  "`(SUPPLIER_BANK_ACCOUNT_STATUS_CD IN ('APPROVED', 'SUSPENDED', 'ENDED')) = (APPROVED_AT IS NOT NULL) AND (APPROVED_AT IS NULL) = (APPLY_START_AT IS NULL)` (승인한 계좌만 쓰고, 멈추고, 끝냄)",
  "`SUPPLIER_BANK_ACCOUNT_STATUS_CD <> 'VERIFIED' OR VERIFIED_AT IS NOT NULL`",
  "`(SUPPLIER_BANK_ACCOUNT_STATUS_CD = 'ENDED') = (APPLY_END_AT IS NOT NULL)` (끝난 계좌만 종료 일시가 있음)",
  "`APPLY_END_AT IS NULL OR (APPLY_START_AT IS NOT NULL AND APPLY_END_AT > APPLY_START_AT)`",
  "`SUPPLIER_BANK_ACCOUNT_STATUS_CD NOT IN ('REJECTED', 'SUSPENDED', 'ENDED') OR STATUS_CHANGE_REASON_CN IS NOT NULL`"],
 idx=['UK `UK_SCM_SUPPLIER_BANK_ACCOUNT_VENDOR_ACCOUNT_VER` (`SUPPLIER_VENDOR_ID`, `ACCOUNT_SN`, `ACCOUNT_VER`)',
  'UK `UK_SCM_SUPPLIER_BANK_ACCOUNT_ID_VENDOR` (`SUPPLIER_BANK_ACCOUNT_ID`, `SUPPLIER_VENDOR_ID`) (지급 건의 복합 FK가 가리킴)',
  "UK 함수 인덱스: `UK_SCM_SUPPLIER_BANK_ACCOUNT_IN_USE` `((CASE WHEN SUPPLIER_BANK_ACCOUNT_STATUS_CD IN ('APPROVED', 'SUSPENDED') THEN CONCAT(SUPPLIER_VENDOR_ID, ':', ACCOUNT_SN) END))` (같은 계좌에서 끝나지 않은 승인본은 하나)",
  "UK 함수 인덱스: `UK_SCM_SUPPLIER_BANK_ACCOUNT_PENDING` `((CASE WHEN SUPPLIER_BANK_ACCOUNT_STATUS_CD IN ('REGISTERED', 'VERIFIED') THEN CONCAT(SUPPLIER_VENDOR_ID, ':', ACCOUNT_SN) END))` (심사 중인 버전도 하나)",
  'IX `IX_SCM_SUPPLIER_BANK_ACCOUNT_ACCOUNT_NUMBER_HASH` (`ACCOUNT_NUMBER_HASH`) (다른 협력사가 같은 번호를 쓰는지)',
  'IX `IX_SCM_SUPPLIER_BANK_ACCOUNT_REGISTERED_BY_ADMIN_USER_ID` (`REGISTERED_BY_ADMIN_USER_ID`, FK)', 'IX `IX_SCM_SUPPLIER_BANK_ACCOUNT_VERIFIED_BY_ADMIN_USER_ID` (`VERIFIED_BY_ADMIN_USER_ID`, FK)',
  'IX `IX_SCM_SUPPLIER_BANK_ACCOUNT_APPROVED_BY_ADMIN_USER_ID` (`APPROVED_BY_ADMIN_USER_ID`, FK)', 'IX `IX_SCM_SUPPLIER_BANK_ACCOUNT_PII_RETENTION_END_DT` (`PII_RETENTION_END_DT`) (파기 배치)'],
 pii=False, ldel=False)
T.append(_BA); _B4[_BA['t']] = _BA; next(ns for g, ns in TABLE_GROUPS if g == '원가·대금').append(_BA['t']); PHASE[_BA['t']] = '4차'
CODES['SUPPLIER_BANK_ACCOUNT_STATUS_CD'] = vals(('REGISTERED', '등록', 'Registered', '확인을 기다림'), ('VERIFIED', '확인됨', 'Verified', '승인을 기다림'), ('APPROVED', '승인', 'Approved', '지급에 쓰는 계좌'),
  ('SUSPENDED', '사용 중지', 'Suspended', '사기가 의심돼 멈춤. 다시 쓰려면 새 버전'), ('ENDED', '종료', 'Ended', '새 버전이 승인됐거나 쓰지 않음'), ('REJECTED', '반려', 'Rejected', '확인하지 못했거나 승인하지 않음'))
CODES['VERIFICATION_METHOD_CD'] = vals(('PHONE', '전화', 'Phone', '우리가 저장한 번호로 건 전화'), ('VISIT', '방문', 'Visit', ''), ('VIDEO_CALL', '화상 통화', 'Video Call', ''))
CODES['VERIFICATION_CONTACT_SOURCE_CD'] = vals(('SUPPLIER_CONTACT', '저장된 담당자', 'Stored Supplier Contact', '30일 안에 바뀌지 않은 것만'), ('CONTRACT', '계약서', 'Contract', '계약서 원본에 적힌 대표 번호'),
  ('OFFICIAL_REGISTRY', '공공 등록 정보', 'Official Registry', '사업자 등록 정보, 법인 등기, 해외 상공 등록처럼 협력사가 아닌 곳에서 찾은 번호'))
P4_LATE_GROUPS3 = ('SUPPLIER_BANK_ACCOUNT_STATUS_CD', 'VERIFICATION_METHOD_CD', 'VERIFICATION_CONTACT_SOURCE_CD')
# --- 지급 건: 계좌 ID를 더하고 지연 일수를 뺌 (40칸 그대로). 지연 이자 행이 그때의 법정 기한과 실제 지급일을 스스로 갖는다 (조건 9)
_P4.take(_SP, ['OVERDUE_DAY_CNT'])
_aft(_SP, 'SUPPLIER_VENDOR_ID', [('SUPPLIER_BANK_ACCOUNT_ID', '협력사 지급 계좌 ID', 'Supplier Bank Account Identifier', 'BIGINT', 'Y', '', '복합 FK → `SCM_SUPPLIER_BANK_ACCOUNT` (협력사와 함께), CK (테이블 수준)',
  '지급을 요청할 때 그때 승인된 계좌 버전을 적는다. 행 하나가 한 버전이라 버전도 함께 정해진다. 계좌가 바뀌어도 이 값은 저절로 바뀌지 않는다 (WC-428 C).')])
CODES['DUE_BASE_TYPE_CD'] = CODES['DUE_BASE_TYPE_CD'] + [('ACTUAL_PAYMENT', '실제 지급일', 'Actual Payment Date', '지연 이자 행만. 이자를 센 마지막 날', len(CODES['DUE_BASE_TYPE_CD']) + 1)]
P4_LATE_VALS3 = [('SUPPLIER_PAYMENT_DUE_BASE', 'ACTUAL_PAYMENT'), ('SOURCING_POLICY', 'SUPPLIER_CONTACT_HOLD_DAYS')]
# 하도급 판정의 회사 전제 (NS-123 A, 사용자 승인 2026-12-25 11:10, WC-438 A)
_CP = [('COMPANY_ANNUAL_REVENUE_AMT', '회사 직전 연도 매출액', 'Company Annual Revenue Amount', '375000000000', 'KRW', 'WC-438 A, NS-123 A', '2025년 3,750억 원(회사 전제). 2조 원을 넘으면 중견기업 발주도 하도급법 적용'),
 ('COMPANY_BUSINESS_GROUP_YN', '상호출자제한기업집단 소속 여부', 'Company Business Group Yes or No', 'N', '', 'WC-438 A, NS-123 A', 'Y이면 중견기업 발주도 하도급법 적용'),
 ('COMPANY_PREMISE_CONFIRMED_DT', '회사 전제 확인 일자', 'Company Premise Confirmed Date', '2026-12-25', '', 'WC-438 A, NS-123 A', '매출액과 기업집단 여부를 확인한 날. 1년이 지나면 매일 검증이 알림')]
P4_LATE_VALS4 = [('SOURCING_POLICY', r[0]) for r in _CP]  # 번호는 계좌 그룹 뒤
POLICY.append(('SUPPLIER_CONTACT_HOLD_DAYS', '바뀐 협력사 연락처 확인 사용 유예 일수', 'Supplier Contact Hold Days', '30', 'DAY', 'WC-428 C', '이 일수 안에 바뀐 연락처로는 계좌를 확인하지 못한다. 연락처를 먼저 바꾸고 계좌를 바꾸는 사기를 막는다'))
POLICY += _CP
_P4.edit(_SP, 'DUE_BASE_DT', add='지연 이자 행이면 원래 지급을 실제로 보낸 날의 사본. 지연 일수 = 이 일자 − 법정 지급 기한이고, 두 값이 이 행에 있어 원래 지급이 나중에 고쳐져도 같은 일수가 나온다 (2026-12-25 조건 9).')
_P4.edit(_SP, 'LEGAL_DUE_DT', add='지연 이자 행이면 원래 지급의 그때 법정 기한 사본.')
_P4.swap(_SP, 'check', "`(SUPPLIER_PAYMENT_TYPE_CD = 'PREPAYMENT') = (PURCHASE_ORDER_ID", "`(SUPPLIER_PAYMENT_TYPE_CD = 'PREPAYMENT') = (PURCHASE_ORDER_ID IS NOT NULL) AND (BASE_SUPPLIER_PAYMENT_ID IS NOT NULL) + (LATE_INTEREST_RT IS NOT NULL) = CASE WHEN SUPPLIER_PAYMENT_TYPE_CD = 'LATE_INTEREST' THEN 2 ELSE 0 END` (지연 이자 칸은 모두 있거나 모두 없음)")
_P4.swap(_SP, 'check', "`LEGAL_DUE_DT IS NULL OR AGREED_PAYMENT_DT", "`LEGAL_DUE_DT IS NULL OR SUPPLIER_PAYMENT_TYPE_CD = 'LATE_INTEREST' OR AGREED_PAYMENT_DT <= LEGAL_DUE_DT` (약정 ≤ 법정, WC-244 A. 지연 이자는 기한이 지난 뒤에 생김)")
_SP['check'] += ["`CASE WHEN SUPPLIER_PAYMENT_TYPE_CD = 'LATE_INTEREST' THEN DUE_BASE_TYPE_CD IS NOT NULL AND DUE_BASE_TYPE_CD = 'ACTUAL_PAYMENT' AND DUE_BASE_DT IS NOT NULL AND LEGAL_DUE_DT IS NOT NULL AND DUE_BASE_DT > LEGAL_DUE_DT ELSE DUE_BASE_TYPE_CD IS NULL OR DUE_BASE_TYPE_CD <> 'ACTUAL_PAYMENT' END` (지연 일수를 이 행만으로 다시 셈, 조건 9)",
 "`SUPPLIER_PAYMENT_STATUS_CD IN ('DRAFT', 'SUPPLIER_CONFIRMED', 'CANCELED') OR SUPPLIER_BANK_ACCOUNT_ID IS NOT NULL` (요청부터는 받을 계좌 필수, WC-428 C)"]
_SP['check'].append("`SUPPLIER_PAYMENT_STATUS_CD NOT IN ('PAID', 'RECONCILED') OR (TRANSFER_ATTEMPT_JSON IS NOT NULL AND JSON_LENGTH(TRANSFER_ATTEMPT_JSON) >= 1)` (은행 증거 없이 송금 완료 금지, 사용자 조건 2026-12-25 11:26)")
_P4.edit(_SP, 'TRANSFER_ATTEMPT_JSON', add='성공한 시도도 적는다. 시도마다 이체 번호, 결과, 증거 파일 경로와 지문, 시각, 적은 사람. 성공을 적은 뒤 은행이 돌려보내면 같은 번호에 반송을 이어 적는다. 다음 번호는 기록 수가 아니라 서로 다른 이체 번호의 수로 정한다.')
_SP['idx'].append('IX `IX_SCM_SUPPLIER_PAYMENT_BANK_ACCOUNT` (`SUPPLIER_BANK_ACCOUNT_ID`, `SUPPLIER_VENDOR_ID`, FK) (계좌가 바뀌면 다시 볼 지급)')
_SP['desc'] += ' 받을 계좌는 승인된 협력사 지급 계좌의 ID로 적고, 승인할 때와 송금을 시작할 때 그 계좌가 아직 승인 상태인지 다시 본다 (WC-428 C).'
_SP['basis'] += ', WC-428 C'
P4_COUNT3 = {'SCM_SUPPLIER_BANK_ACCOUNT': 38, 'SCM_SUPPLIER_PAYMENT': 40}
for _n, _k in P4_COUNT3.items(): assert _P4.count(_B4[_n]) == _k, (_n, _P4.count(_B4[_n]), _k)
