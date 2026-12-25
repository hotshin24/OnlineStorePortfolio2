# 생산·소싱 4차 첫 줄 6개 표 (10번 2026-12-25). data.py 끝에서 실행한다. 근거: docs/db/4차재설계/핵심한줄_협력사부터재고입고.md
# 사용자 승인 2026-12-25 08:18 (1번 창): WC-435 조건부 A(11개 표), 대기-50 조건부 A(08:26, 생산 계획), WC-406 A(서면 조건을 발주서로), WC-415 A(발주 변경 5칸), WC-427 A(이름)
import p4_core as _P4
_B4 = _P4.by(T)
_PO, _PL, _PC, _PD, _DR, _SU = (_B4['SCM_' + n] for n in ('PURCHASE_ORDER', 'PURCHASE_ORDER_LINE', 'PURCHASE_ORDER_CHANGE', 'PURCHASE_ORDER_DOCUMENT', 'DELIVERY_RECEIPT', 'SUPPLIER'))
_BIG = 'BIGINT'
# --- WC-406 A: 서면 조건 8칸을 발주에서 발주서로
_MV = _P4.take(_PO, ['PROVIDED_MATERIAL_JSON', 'INSPECTION_METHOD_DESC', 'PAYMENT_METHOD_DESC', 'DEDUCTION_CONDITION_JSON', 'QUOTATION_FILE_JSON', 'PRICE_LINKAGE_CD', 'PRICE_LINKAGE_REASON_DESC', 'PRICE_LINKAGE_JSON'])
_P4.swap(_PO, 'check', "`PRODUCTION_METHOD_CD IS NULL OR PRODUCTION_METHOD_CD <> 'CMT'", None)
_P4.swap(_PO, 'check', "`SUBCONTRACT_ACT_APPLIED_YN = 'N' OR (INSPECTION_METHOD_DESC", None)
_P4.swap(_PO, 'check', "`(PRICE_LINKAGE_CD = 'NOT_LINKED_AGREED')", None)
_P4.rename(_PO, {'WRITER_ADMIN_USER_ID': 'WRITTEN_BY_ADMIN_USER_ID', 'APPROVED_ADMIN_USER_ID': 'APPROVED_BY_ADMIN_USER_ID', 'CANCEL_REASON_DESC': 'CANCEL_REASON_CN'})
# --- 대기-50 조건부 A (2026-12-25 08:26): 국내 원화 발주에서만 생산 계획을 비울 수 있다. 가짜 계획을 만들지 않는다 (WC-220 A 변경)
_P4.swap(_PO, 'check', "`(PURCHASE_ORDER_TYPE_CD = 'PRODUCTION') = (STYLE_ID", "`(PURCHASE_ORDER_TYPE_CD = 'PRODUCTION') = (STYLE_ID IS NOT NULL AND PRODUCTION_METHOD_CD IS NOT NULL AND MANUFACTURING_COUNTRY_CD IS NOT NULL)` (생산 칸, WC-220 A)")
_PO['check'].append("`PRODUCTION_PLAN_ID IS NULL OR PURCHASE_ORDER_TYPE_CD = 'PRODUCTION'` (계획은 생산 발주만)")
_PO['check'].append("`PURCHASE_ORDER_TYPE_CD <> 'PRODUCTION' OR PRODUCTION_PLAN_ID IS NOT NULL OR (CURRENCY_CD = 'KRW' AND INCOTERMS_CD = 'DOMESTIC')` (국내 원화 발주만 계획 없이, 대기-50 조건부 A)")
_P4.edit(_PO, 'PRODUCTION_PLAN_ID', add='국내 원화 발주는 비울 수 있다. 비었으면 "계획 없이 낸 발주"라는 뜻이고, 가짜 계획을 만들어 채우지 않는다. 생산 계획 기능을 열면 그 시작 시각 뒤에 확정하는 발주부터 앱이 필수로 확인하고, 앞의 발주는 비운 채 둔다 (대기-50 조건부 A, WC-220 A 변경).')
# --- 발주서
_P4.rename(_PD, {'DOCUMENT_VER_NO': 'DOCUMENT_VER', 'FILE_PATH_VAL': 'FILE_URL', 'ISSUED_ADMIN_USER_ID': 'ISSUED_BY_ADMIN_USER_ID'})
for _n in ('FILE_URL', 'FILE_HASH', 'ISSUED_AT', 'ISSUE_METHOD_CD', 'ISSUED_BY_ADMIN_USER_ID', 'SIGN_METHOD_CD'): _P4.edit(_PD, _n, null='Y', dflt='', add='작성 중에는 비운다. 발급한 뒤에는 고치지 않는다 (WC-406 A).')
_PD['cols'][0][1].append(cd('DOCUMENT_STATUS_CD', '발주서 상태 코드', 'Purchase Order Document Status Code', d="'DRAFT'", ck='CK (값 목록), CK (테이블 수준)', desc='작성 중, 발급, 대체됨. 발주를 결재하는 사람은 작성 중인 이 버전의 조건을 보고 결재하고, 확정 트랜잭션이 발급으로 바꾼다. 새 버전을 발급하면 앞 버전은 대체됨이 된다 (WC-406 A).'))
_PD['cols'].append(('서면 조건', [c if c[0] not in ('INSPECTION_METHOD_DESC', 'PAYMENT_METHOD_DESC', 'PRICE_LINKAGE_REASON_DESC') else (c[0][:-4] + 'CN',) + c[1:] for c in _MV]))
_PD['cols'][-1][1].append(yn('SUBCONTRACT_ACT_APPLIED_YN', '하도급법 적용 여부', 'Subcontract Act Applied Flag', 'N', '발주 행의 사본. 조건이 필수인지를 이 행의 CHECK로 지키려고 둔다 (WC-406 A).', ck='CK (Y/N), CK (테이블 수준)'))
_PD['cols'].append(('동시 수정', [rowver()]))
_PD['check'] += [
 "`DOCUMENT_STATUS_CD = 'DRAFT' OR (ISSUED_AT IS NOT NULL AND FILE_URL IS NOT NULL AND FILE_HASH IS NOT NULL AND ISSUE_METHOD_CD IS NOT NULL AND ISSUED_BY_ADMIN_USER_ID IS NOT NULL AND SIGN_METHOD_CD IS NOT NULL)` (발급하면 파일과 발급 정보 필수, WC-406 A)",
 "`SUBCONTRACT_ACT_APPLIED_YN = 'N' OR DOCUMENT_STATUS_CD = 'DRAFT' OR (INSPECTION_METHOD_CN IS NOT NULL AND PAYMENT_METHOD_CN IS NOT NULL AND PRICE_LINKAGE_CD IS NOT NULL)` (서면 기재사항, WC-259 A·WC-260 A, WC-406 A로 발주서에서 확인)",
 "`(PRICE_LINKAGE_CD = 'NOT_LINKED_AGREED') = (PRICE_LINKAGE_REASON_CN IS NOT NULL) AND (PRICE_LINKAGE_CD = 'LINKED') = (PRICE_LINKAGE_JSON IS NOT NULL)` (연동 구분이 NULL이면 통과)"]
_PD['idx'].append("UK 함수 인덱스: `UK_SCM_PURCHASE_ORDER_DOCUMENT_ISSUED` `((CASE WHEN DOCUMENT_STATUS_CD = 'ISSUED' THEN PURCHASE_ORDER_ID END))` (지금 효력 있는 발주서는 하나, WC-406 A)")
# --- 발주 줄
_P4.rename(_PL, {'LINE_NO': 'PURCHASE_ORDER_LINE_SN', 'COLOR_STANDARD_REVISION_NO': 'COLOR_STANDARD_VER'})
_P4.edit(_PL, 'ORDER_QTY', dflt='')
_P4.swap(_PL, 'check', "`(FABRIC_ID IS NOT NULL OR MATERIAL_ID IS NOT NULL) OR (ORDER_QTY", "`(FABRIC_ID IS NOT NULL OR MATERIAL_ID IS NOT NULL) OR (ORDER_QTY = ROUND(ORDER_QTY, 0) AND CANCELED_QTY = ROUND(CANCELED_QTY, 0) AND RECEIVED_QTY = ROUND(RECEIVED_QTY, 0))` (원단·부자재가 아니면 발주·취소·입고 수량 모두 정수, 23번 지적 2026-12-25)")
_P4.swap(_PL, 'check', '`(SKU_ID IS NOT NULL) = (FABRIC_COST_AMT', '`(FABRIC_COST_AMT IS NOT NULL) + (TRIM_COST_AMT IS NOT NULL) + (LABOR_COST_AMT IS NOT NULL) + (OTHER_COST_AMT IS NOT NULL) = CASE WHEN SKU_ID IS NOT NULL THEN 4 ELSE 0 END` (원가 구성은 SKU 라인만, 넷 다 필수. 하나라도 비면 합을 비교할 수 없음, 2026-12-25 17번이 찾음)')
# --- WC-415 A: 발주 변경
_P4.rename(_PC, {'CHANGE_REASON_DESC': 'CHANGE_REASON_CN', 'APPROVED_ADMIN_USER_ID': 'APPROVED_BY_ADMIN_USER_ID'})
_PC['cols'][0][1].append(cd('CHANGE_STATUS_CD', '발주 변경 상태 코드', 'Purchase Order Change Status Code', d="'REQUESTED'", ck='CK (값 목록), CK (테이블 수준)', desc='요청 → 협력사 합의 → 결재 → 반영. 받아들이지 않으면 반려 (WC-415 A).'))
_PC['cols'][1][1].append(('AMOUNT_CHANGE_AMT', '발주 금액 증감 (거래 통화)', 'Order Amount Change', 'DECIMAL(18,4)', 'N', '0', '', '이 변경으로 발주 금액이 늘고 준 값. 줄면 음수 (WC-415 A).'))
_PC['cols'][2][1][:0] = [adm('REQUESTED_BY_ADMIN_USER_ID', '요청 등록 관리자 식별 번호', 'Requested By Administrator Identifier', '이 변경을 등록한 관리자. 결재한 관리자와 달라야 한다 (WC-415 A).', null='N'),
                         ts('REQUEST_RECEIVED_AT', '변경 요청 접수 일시', 'Request Received At', '협력사가 원가 조정을 신청했으면 신청을 받은 때. 협의를 시작할 기한을 여기서 센다 (WC-415 A).', null='N')]
_PC['cols'][2][1].append(txt('REJECTION_REASON_CN', '반려 사유', 'Rejection Reason', 334, '반려일 때만 (WC-415 A).'))
_PC['check'] += ["`(CHANGE_STATUS_CD = 'APPLIED') = (APPLIED_AT IS NOT NULL)` (WC-415 A)", "`(CHANGE_STATUS_CD = 'REJECTED') = (REJECTION_REASON_CN IS NOT NULL)` (WC-415 A)",
 "`APPROVED_BY_ADMIN_USER_ID IS NULL OR APPROVED_BY_ADMIN_USER_ID <> REQUESTED_BY_ADMIN_USER_ID` (요청 ≠ 결재, WC-415 A)", "`CHANGE_STATUS_CD <> 'APPROVED' OR APPROVED_AT IS NOT NULL` (WC-415 A)"]
_PC['idx'].append('IX `IX_SCM_PURCHASE_ORDER_CHANGE_REQUESTED_BY_ADMIN_USER_ID` (`REQUESTED_BY_ADMIN_USER_ID`, FK)')
# --- 납품 수령 기록 이름
_P4.rename(_DR, {'RECEIPT_CERT_ISSUED_AT': 'RECEIPT_CERTIFICATE_ISSUED_AT', 'RECEIPT_CERT_FILE_PATH_VAL': 'RECEIPT_CERTIFICATE_FILE_URL', 'RECEIPT_CERT_FILE_HASH': 'RECEIPT_CERTIFICATE_FILE_HASH', 'INSPECTION_NOTICE_FILE_PATH_VAL': 'INSPECTION_NOTICE_FILE_URL'})
_P4.swap(_DR, 'check', '`INSPECTION_NOTIFIED_AT IS NULL OR', '`INSPECTION_NOTIFIED_AT IS NULL OR (INSPECTION_RESULT_CD IS NOT NULL AND INSPECTION_COMPLETED_DT IS NOT NULL AND INSPECTION_PASSED_QTY IS NOT NULL AND INSPECTION_FAILED_QTY IS NOT NULL AND INSPECTION_PASSED_QTY + INSPECTION_FAILED_QTY = RECEIVED_QTY)` (수량을 비우고 통지할 수 없음, 2026-12-25 17번이 찾음)')
for _t, _b in ((_SU, 'WC-435 A, WC-427 A'), (_PO, 'WC-435 A, WC-406 A, WC-427 A'), (_PL, 'WC-435 A, WC-427 A'), (_PC, 'WC-415 A, WC-427 A'), (_PD, 'WC-406 A, WC-427 A'), (_DR, 'WC-435 A, WC-427 A')): _t['basis'] += ', ' + _b
_PO['desc'] += ' 작성 중인 발주와 줄, 발주서 조건은 작성자만 고치고, 결재를 올린 뒤에는 아무도 고치지 않는다(돌려받아야 고침). 그래서 고친 사람이 결재할 수 없다 (본인 결재 금지, 2026-12-25 조건).'
_PC['desc'] += ' 변경 내용은 요청 상태에서 등록한 사람만 고친다. 협력사가 합의한 뒤에는 고치지 않고 새 변경을 등록한다 (본인 결재 금지, 2026-12-25 조건).'
_PD['desc'] += ' 발급한 버전의 조건과 파일은 고치지 않고, 조건이 바뀌면 변경 발주서로 새 버전을 만든다. 조건 칸의 UPDATE는 상태가 작성 중일 때만 되게 하고 매일 검증이 확인한다 (WC-406 A, 2026-12-25 조건).'
for _t in (_SU, _PO, _PL, _PD): _P4.edit(_t, 'ROW_VER', typ=_BIG)
CODES['CHANGE_STATUS_CD'] = vals(('REQUESTED', '요청', 'Requested', ''), ('AGREED', '협력사 합의', 'Agreed', ''), ('APPROVED', '결재', 'Approved', ''), ('APPLIED', '반영', 'Applied', '발주와 입고 예정을 고침'), ('REJECTED', '반려', 'Rejected', '사유 필수'))
CODES['DOCUMENT_STATUS_CD'] = vals(('DRAFT', '작성 중', 'Draft', ''), ('ISSUED', '발급', 'Issued', '발주마다 하나'), ('SUPERSEDED', '대체됨', 'Superseded', '새 버전이 나온 앞 버전'))
P4_LATE_GROUPS = ('CHANGE_STATUS_CD', 'DOCUMENT_STATUS_CD')  # 번호는 블록 끝에서 받아 앞 번호를 지킨다
P4_COUNT = {'SCM_SUPPLIER': 38, 'SCM_PURCHASE_ORDER': 37, 'SCM_PURCHASE_ORDER_LINE': 28, 'SCM_PURCHASE_ORDER_CHANGE': 23, 'SCM_PURCHASE_ORDER_DOCUMENT': 31, 'SCM_DELIVERY_RECEIPT': 23}
for _n, _k in P4_COUNT.items(): assert _P4.count(_B4[_n]) == _k, (_n, _P4.count(_B4[_n]), _k)
