# 생산·소싱 4차: 해외 조달과 생산 관리 11개 표, 그리고 앞 표에 닿는 것 (10번 2026-12-25). data.py 끝에서 phase4b.py 다음에 실행한다.
# 사용자 승인 2026-12-25 09:57 (1번 창): WC-409 A, WC-413 A, WC-414 A, WC-429 수정 A, WC-415 A, WC-427 A. 조건 1~6. "컬럼 수를 맞추기 위한 불필요한 컬럼은 추가하지 마라."
_ER, _CS, _CI, _LC, _TC, _PP4, _DC, _FI, _PS, _SW, _SE = (_B4['SCM_' + n] for n in ('EXCHANGE_RATE', 'CARGO_SHIPMENT', 'CARGO_SHIPMENT_ITEM', 'LANDED_COST_CHARGE', 'STYLE_TARGET_COST', 'PRODUCTION_PLAN',
    'DELIVERY_CONFIRMATION', 'FACTORY_INSPECTION', 'PRODUCTION_SCHEDULE', 'COLOR_SWATCH', 'SEASON_PLAN'))
_FXT = 'DECIMAL(18,6)'
_FXN = '통화 1단위당 원화. 고시가 100단위면 100으로 나눈 값이라 소수 6자리까지 그대로 담긴다. 원화 금액 = 외화 금액 × 이 값, 원 미만 반올림 (WC-413 A).'
for _t, _n in ((_PO, 'PLAN_EXCHANGE_RATE_VAL'), (_RC, 'GOODS_EXCHANGE_RATE_VAL'), (_LG, 'EXCHANGE_RATE_VAL'), (_CS, 'CUSTOMS_EXCHANGE_RATE_VAL'), (_LC, 'EXCHANGE_RATE_VAL')): _P4.edit(_t, _n, typ=_FXT, add=_FXN)
# --- 환율 (WC-413 A)
_P4.edit(_ER, 'EXCHANGE_RATE_VAL', add='고시한 숫자 그대로. 다른 표에는 단위 수량으로 나눠 복사한다 (WC-413 A).')
_aft(_ER, 'APPLY_END_DT', [dt('RATE_NOTICE_DT', '고시 일자', 'Rate Notice Date', '고시한 날. 토요일 발주는 금요일 고시를 쓰므로 적용일과 다를 수 있다 (WC-413 A).', null='N')])
_ER['cols'].append(('정정·확인', [
  fk('CORRECTED_EXCHANGE_RATE_ID', '정정 대상 환율 식별 번호', 'Corrected Exchange Rate Identifier', 'SCM_EXCHANGE_RATE', 'Y', 'UK', '잘못 넣은 환율을 지우지 않고 새 행으로 바로잡는다. 이미 확정한 거래가 복사한 값은 바꾸지 않는다 (WC-413 A).'),
  txt('CORRECTION_REASON_CN', '정정 사유', 'Correction Reason', 167, '정정이면 필수 (WC-413 A).'),
  adm('VERIFIED_BY_ADMIN_USER_ID', '확인 관리자 식별 번호', 'Verified By Administrator Identifier', '손으로 넣은 환율을 확인한 사람. 넣은 사람과 다른지는 앱이 검사한다 (WC-413 A).'),
  ts('VERIFIED_AT', '확인 일시', 'Verified At', '손으로 넣은 환율은 확인하기 전까지 쓰지 않는다 (WC-413 A).')]))
_ER['check'] += ["`RATE_NOTICE_DT <= APPLY_START_DT`", "`(CORRECTED_EXCHANGE_RATE_ID IS NULL) = (CORRECTION_REASON_CN IS NULL)`", "`(VERIFIED_BY_ADMIN_USER_ID IS NULL) = (VERIFIED_AT IS NULL)`"]
_P4.swap(_ER, 'idx', 'UK `UK_SCM_EXCHANGE_RATE_CURRENCY_TYPE_START`', 'UK `UK_SCM_EXCHANGE_RATE_CURRENCY_TYPE_START` ((`CURRENCY_CD`), (`EXCHANGE_RATE_TYPE_CD`), (`APPLY_START_DT`), (COALESCE(`CORRECTED_EXCHANGE_RATE_ID`, 0))) (처음 값은 하나, 정정은 원래 행마다 하나)')
_ER['idx'] += ['UK `UK_SCM_EXCHANGE_RATE_CORRECTED_EXCHANGE_RATE_ID` (`CORRECTED_EXCHANGE_RATE_ID`) (한 행은 한 번만 정정)', 'IX `IX_SCM_EXCHANGE_RATE_VERIFIED_BY_ADMIN_USER_ID` (`VERIFIED_BY_ADMIN_USER_ID`, FK)']
# --- 선적 (WC-409 A, WC-427 A)
_P4.take(_CS, ['HS_CODE_JSON', 'CUSTOMS_VALUE_COMPOSITION_JSON'])
_P4.rename(_CS, {'SHIPMENT_ID': 'CARGO_SHIPMENT_ID', 'BL_NO': 'BILL_OF_LADING_NO', 'ETA_AT': 'EXPECTED_ARRIVAL_AT'})
_CS['idx'] = [s.replace('_CARGO_SHIPMENT_BL_NO`', '_CARGO_SHIPMENT_BILL_OF_LADING_NO`') for s in _CS['idx']]
_CS['desc'] += ' 과세가격, 관세, 수입 부가세는 수입신고서의 합계이고 선적 상품 합계와 같아야 한다. 다르면 통관 완료 일자를 넣을 수 없다(선적 행을 잠그고 앱 검사 + 매일 검증, WC-409 A).'
# --- 선적 상품 (WC-409 A)
_P4.rename(_CI, {'SHIPMENT_ITEM_ID': 'CARGO_SHIPMENT_ITEM_ID', 'SHIPMENT_ID': 'CARGO_SHIPMENT_ID'})
_CI['cols'].append(('통관', [txt('HS_CODE_NO', '품목별 세번', 'HS Code Number', 12, '관세율을 정하는 번호 (WC-409 A).'),
  ('CUSTOMS_DUTY_RT', '관세율', 'Customs Duty Rate', 'DECIMAL(5,2)', 'Y', '', 'CK (0~100)', '실제로 적용된 세율. 근거가 있어야 넣을 수 있다 (WC-409 A).'),
  txt('DUTY_RATE_EVIDENCE_CN', '관세율 확인 근거', 'Duty Rate Evidence', 167, '수입신고필증 번호와 란, 원산지 증명서 번호처럼 이 세율을 확인한 근거 (WC-409 A의 2026-12-25 조건).')]
  + [won(p, ko, en, d, null='Y', ck='CK (0 이상)') for p, ko, en, d in (
  ('GOODS_CUSTOMS_AMT', '과세가격 중 상품 대가', 'Customs Value Goods Amount', '원화. 과세환율로 바꾼 값 (WC-409 A).'), ('FREIGHT_CUSTOMS_AMT', '과세가격 중 운임', 'Customs Value Freight Amount', ''),
  ('INSURANCE_CUSTOMS_AMT', '과세가격 중 보험료', 'Customs Value Insurance Amount', ''), ('PROVIDED_MATERIAL_CUSTOMS_AMT', '과세가격 중 사급 자재 가산액', 'Customs Value Provided Material Amount', '공장에 준 원단 값도 과세가격에 든다 (WC-265 A).'),
  ('OTHER_CUSTOMS_AMT', '과세가격 중 기타 가산액', 'Customs Value Other Amount', ''), ('CUSTOMS_VALUE_KRW_AMT', '상품별 과세가격', 'Item Customs Value Amount', '위 다섯 금액의 합 (WC-409 A).'),
  ('CUSTOMS_DUTY_AMT', '상품별 관세', 'Item Customs Duty Amount', '신고필증의 실제 관세. 세율로 계산한 값과 다를 수 있어 따로 적는다 (WC-409 A).'), ('IMPORT_VAT_AMT', '상품별 수입 부가세', 'Item Import VAT Amount', '원가에는 넣지 않는다 (WC-409 A).'))]))
_CI['check'] += ["`(CUSTOMS_VALUE_KRW_AMT IS NOT NULL) + (GOODS_CUSTOMS_AMT IS NOT NULL) + (FREIGHT_CUSTOMS_AMT IS NOT NULL) + (INSURANCE_CUSTOMS_AMT IS NOT NULL) + (PROVIDED_MATERIAL_CUSTOMS_AMT IS NOT NULL) + (OTHER_CUSTOMS_AMT IS NOT NULL) + (CUSTOMS_DUTY_AMT IS NOT NULL) + (IMPORT_VAT_AMT IS NOT NULL) + (CUSTOMS_DUTY_RT IS NOT NULL) + (HS_CODE_NO IS NOT NULL) IN (0, 10)` (통관 값은 모두 있거나 모두 없음)",
 "`CUSTOMS_VALUE_KRW_AMT IS NULL OR CUSTOMS_VALUE_KRW_AMT = GOODS_CUSTOMS_AMT + FREIGHT_CUSTOMS_AMT + INSURANCE_CUSTOMS_AMT + PROVIDED_MATERIAL_CUSTOMS_AMT + OTHER_CUSTOMS_AMT` (과세가격 = 구성 합)",
 "`CUSTOMS_DUTY_RT IS NULL OR (DUTY_RATE_EVIDENCE_CN IS NOT NULL AND TRIM(DUTY_RATE_EVIDENCE_CN) <> '')` (근거 없이 세율을 정하지 않음, 빈 글자도 거절, WC-409 A)"]
# --- 부대비 청구 (WC-414 A)
_P4.rename(_LC, {'SHIPMENT_ID': 'CARGO_SHIPMENT_ID'})
_P4.edit(_LC, 'EVIDENCE_NO', null='N', add='같은 청구를 두 번 넣지 못하게 하는 번호라 필수다. 번호가 없는 증빙은 `{작성 일자}-{금액}`으로 적는다 (WC-414 A).')
_aft(_LC, 'BILLED_DT', [dt('EVIDENCE_ISSUED_DT', '증빙 작성 일자', 'Evidence Issued Date', '세금계산서의 작성 일자. 부가세를 넣을 달 (WC-414 A).')])
_aft(_LC, 'CHARGE_KRW_AMT', [won('VAT_AMT', '청구 부가세', 'Charge VAT Amount', '청구에 든 부가세. 원가에 넣지 않는다. 청구 금액 칸은 부가세를 뺀 값이다 (WC-414 A).', ck='CK (0 이상)')])
_LC['cols'].append(('상태', [cd('CHARGE_STATUS_CD', '부대비 청구 상태 코드', 'Landed Cost Charge Status Code', d="'RECEIVED'", ck='CK (값 목록), CK (테이블 수준)', desc='받음 → 배분 완료, 또는 취소. 원가를 확정한 뒤에는 취소하지 않고 손실·조정 원장으로 바로잡는다 (WC-414 A).'),
  txt('CANCEL_REASON_CN', '취소 사유', 'Cancel Reason', 167, '취소면 필수 (WC-414 A).'), rowver()])); _P4.edit(_LC, 'ROW_VER', typ=_BIG)
_LC['check'] += ["`(CHARGE_STATUS_CD = 'CANCELED') = (CANCEL_REASON_CN IS NOT NULL)`", "`(CHARGE_STATUS_CD = 'ALLOCATED') = (ALLOCATED_AT IS NOT NULL)`", "`CURRENCY_CD <> 'KRW' OR CHARGE_FOREIGN_AMT = CHARGE_KRW_AMT` (원화는 두 금액이 같음)"]
_LC['idx'].append("UK 함수 인덱스: `UK_SCM_LANDED_COST_CHARGE_EVIDENCE` `((CASE WHEN CHARGE_STATUS_CD <> 'CANCELED' THEN CONCAT(BILLING_VENDOR_ID, ':', LANDED_COST_TYPE_CD, ':', EVIDENCE_LINE_SN, ':', EVIDENCE_NO) END))` (같은 곳의 같은 증빙은 비용 종류와 청구서 줄마다 한 번, WC-414 A)")
# --- 목표 원가 (WC-415 A)
_P4.take(_TC, ['TARGET_COST_RT']); _P4.rename(_TC, {'COST_VER_NO': 'COST_VER', 'APPROVED_ADMIN_USER_ID': 'APPROVED_BY_ADMIN_USER_ID'})
_aft(_TC, 'COST_VER', [cd('PRODUCTION_METHOD_CD', '전제 생산 방식 코드', 'Assumed Production Method Code', desc='임가공과 완사입은 원단비 구성이 다르다 (WC-415 A).'), txt('VERSION_REASON_CN', '버전 작성 사유', 'Version Reason', 334, '왜 목표를 바꿨는지. 앞 버전은 그대로 남는다 (WC-415 A).', null='N')])
_aft(_TC, 'LABOR_COST_AMT', [won0('EXPECTED_LANDED_COST_AMT', '예상 부대비', 'Expected Landed Cost Amount', '해외 생산의 운임과 관세 예상. 확정 원가의 부대비와 비교한다 (WC-415 A).')])
_aft(_TC, 'APPROVED_AT', [adm('REQUESTED_BY_ADMIN_USER_ID', '작성 관리자 식별 번호', 'Requested By Administrator Identifier', '승인한 관리자와 달라야 한다 (WC-415 A).', null='N')])
_P4.swap(_TC, 'check', '`TARGET_COST_AMT =', '`TARGET_COST_AMT = FABRIC_COST_AMT + TRIM_COST_AMT + LABOR_COST_AMT + EXPECTED_LANDED_COST_AMT + OTHER_COST_AMT`')
_TC['check'].append('`APPROVED_BY_ADMIN_USER_ID IS NULL OR APPROVED_BY_ADMIN_USER_ID <> REQUESTED_BY_ADMIN_USER_ID` (작성 ≠ 승인, WC-415 A)')
_TC['idx'].append('IX `IX_SCM_STYLE_TARGET_COST_REQUESTED_BY_ADMIN_USER_ID` (`REQUESTED_BY_ADMIN_USER_ID`, FK)')
# --- 생산 계획 (WC-415 A의 2026-12-25 조건: 최초 계획과 변경 계획 보존)
_P4.rename(_PP4, {'PRODUCTION_ROUND_NO': 'PRODUCTION_ROUND_SN', 'PLAN_REASON_DESC': 'PLAN_REASON_CN', 'OWNER_ADMIN_USER_ID': 'RESPONSIBLE_ADMIN_USER_ID', 'APPROVED_ADMIN_USER_ID': 'APPROVED_BY_ADMIN_USER_ID'}); _P4.edit(_PP4, 'ROW_VER', typ=_BIG)
_aft(_PP4, 'TARGET_INBOUND_DT', [('INITIAL_PLANNED_QTY', '처음 승인한 계획 수량', 'Initial Planned Quantity', 'INT', 'Y', '', 'CK (0 초과)', '처음 승인할 때 계획 수량을 복사하고 다시 바꾸지 않는다 (WC-415 A의 2026-12-25 조건).'),
  dt('INITIAL_TARGET_INBOUND_DT', '처음 승인한 목표 입고일', 'Initial Target Inbound Date', '처음 승인할 때 복사하고 다시 바꾸지 않는다 (WC-415 A의 2026-12-25 조건).')])
_PP4['check'] += ['`(APPROVED_AT IS NULL) OR (INITIAL_PLANNED_QTY IS NOT NULL)` (승인하면 처음 값 필수)']
_PP4['desc'] += ' 승인한 뒤 수량이나 목표일을 바꾸면 다시 승인을 받고, 바꾸기 전과 뒤의 값과 사유는 데이터 변경 로그 `SYS_DATA_CHANGE_LOG`에 남는다. 실제 수량은 이 계획을 가리키는 발주 줄의 입고 수량 합계다 (WC-415 A의 2026-12-25 조건).'
# --- 납기 확인, 공장 검품, 공정 일정, 기준 견본, 시즌 계획 (WC-415 A)
_P4.rename(_DC, {'DELAY_REASON_DESC': 'DELAY_REASON_CN', 'CONFIRMED_ADMIN_USER_ID': 'CONFIRMED_BY_ADMIN_USER_ID'})
_aft(_DC, 'CONFIRMED_DUE_DT', [dt('PREVIOUS_DUE_DT', '바로 앞 예정일', 'Previous Due Date', '며칠 밀렸는지. 지연 배상 계산의 근거 (WC-415 A).'), cnt('CONFIRMED_QTY', '확답 수량', 'Confirmed Quantity', '"100장 중 60장만 먼저" 같은 확답. 전부면 비운다 (WC-415 A).', null='Y')])
_DC['cols'].append(('확인 증빙', [cd('CONFIRMATION_CHANNEL_CD', '확인 방법 코드', 'Confirmation Channel Code', desc='전화, 이메일, 메신저, 방문 (WC-415 A).'), txt('EVIDENCE_FILE_URL', '확인 증빙 경로', 'Evidence File URL', 500, '대금을 깎는 근거로 쓰는 행이라 증빙을 둔다 (WC-243 A, WC-415 A).'),
  ts('PLAN_APPLIED_AT', '입고 예정 반영 일시', 'Plan Applied At', '이 확답으로 입고 예정일을 고친 일시 (WC-415 A).')]))
_P4.rename(_FI, {'INSPECTION_PLACE_DESC': 'INSPECTION_PLACE_CN'})
_aft(_PS, 'PRODUCTION_STEP_CD', [('STEP_SORT_SN', '공정 순서', 'Step Sort Sequence', 'INT', 'N', '', 'CK (1 이상)', '선염은 원단 전에 염색하는 것처럼 발주마다 순서가 다르다 (WC-415 A).'), fk('STEP_SUPPLIER_VENDOR_ID', '공정 담당 협력사 식별 번호', 'Step Supplier Vendor Identifier', 'SCM_SUPPLIER', 'Y', desc='재단과 봉제를 다른 곳에 맡길 때. 비우면 발주의 협력사 (WC-415 A).')])
_aft(_PS, 'PLANNED_DT', [dt('INITIAL_PLANNED_DT', '처음 예정 일자', 'Initial Planned Date', '처음 넣은 예정일. 예정을 고쳐도 바꾸지 않는다 (WC-415 A).', null='N')])
_aft(_PS, 'ACTUAL_DT', [cnt('COMPLETED_QTY', '완료 수량', 'Completed Quantity', '봉제 240장 중 150장처럼 지금까지 끝난 수량 (WC-415 A).', null='Y'), cd('DELAY_REASON_CD', '지연 사유 코드', 'Delay Reason Code', 'Y', n=20, desc='납기 확인과 같은 그룹 (WC-415 A).'),
  ts('LAST_CHECKED_AT', '마지막 확인 일시', 'Last Checked At', '확인한 지 오래된 공정을 찾는 값 (WC-415 A).'), adm('CHECKED_BY_ADMIN_USER_ID', '확인 관리자 식별 번호', 'Checked By Administrator Identifier', '마지막으로 확인한 사람 (WC-415 A).')])
_PS['check'].append('`(LAST_CHECKED_AT IS NULL) = (CHECKED_BY_ADMIN_USER_ID IS NULL)`'); _P4.edit(_PS, 'ROW_VER', typ=_BIG)
_PS['idx'] += ['IX `IX_SCM_PRODUCTION_SCHEDULE_STEP_SUPPLIER_VENDOR_ID` (`STEP_SUPPLIER_VENDOR_ID`, FK)', 'IX `IX_SCM_PRODUCTION_SCHEDULE_CHECKED_BY_ADMIN_USER_ID` (`CHECKED_BY_ADMIN_USER_ID`, FK)']
_P4.rename(_SW, {'STANDARD_REVISION_NO': 'COLOR_STANDARD_VER', 'DISPOSE_REASON_DESC': 'DISPOSAL_REASON_CN'}); _P4.edit(_SW, 'ROW_VER', typ=_BIG)
_aft(_SW, 'MADE_DT', [dt('LAST_VERIFIED_DT', '마지막 색 확인 일자', 'Last Verified Date', '견본은 색이 바랜다. 기준으로 쓸 수 있는지 확인한 날 (WC-415 A).'), dt('NEXT_VERIFICATION_DUE_DT', '다음 색 확인 기한', 'Next Verification Due Date', '이 날이 지난 견본은 로트 판정에 쓰기 전에 다시 확인한다 (WC-415 A).')])
_P4.rename(_SE, {'OWNER_ADMIN_USER_ID': 'RESPONSIBLE_ADMIN_USER_ID'}); _P4.edit(_SE, 'ROW_VER', typ=_BIG)
_aft(_SE, 'PURCHASE_BUDGET_AMT', [cnt('PLANNED_STYLE_CNT', '계획 스타일 수', 'Planned Style Count', '예산을 몇 개 디자인에 쓸지 (WC-415 A).', null='Y'), cnt('PLANNED_PRODUCTION_QTY', '계획 생산 수량', 'Planned Production Quantity', '생산 계획 합계와 비교한다 (WC-415 A).', null='Y')])
_SE['cols'].append(('승인', [adm('APPROVED_BY_ADMIN_USER_ID', '예산 승인 관리자 식별 번호', 'Budget Approved By Administrator Identifier', '승인 전에는 발주 결재에서 예산을 비교하지 않는다 (WC-415 A).'), ts('APPROVED_AT', '예산 승인 일시', 'Budget Approved At', '예산을 고치면 비운다 (WC-415 A).')]))
_SE['check'].append('`(APPROVED_BY_ADMIN_USER_ID IS NULL) = (APPROVED_AT IS NULL) AND (APPROVED_BY_ADMIN_USER_ID IS NULL OR RESPONSIBLE_ADMIN_USER_ID IS NULL OR APPROVED_BY_ADMIN_USER_ID <> RESPONSIBLE_ADMIN_USER_ID)` (담당 ≠ 승인, WC-415 A)')
_SE['idx'].append('IX `IX_SCM_SEASON_PLAN_APPROVED_BY_ADMIN_USER_ID` (`APPROVED_BY_ADMIN_USER_ID`, FK)')
# --- 선급금을 준 발주의 취소 (WC-429 수정 A): 취소 요청과 정산 완료를 나눈다. 칸은 늘지 않는다
_v = [x[:4] for x in CODES['PURCHASE_ORDER_STATUS_CD']]; _k = [x[0] for x in _v].index('CANCELED')
_v[_k:_k] = [('CANCELING', '취소 정산 중', 'Canceling', '취소를 받아 새 생산과 납품을 멈춤. 선급금이 반환되거나 승인된 상계로 0이 되면 취소로 끝남')]; CODES['PURCHASE_ORDER_STATUS_CD'] = vals(*_v)
_PO['check'].append("`PURCHASE_ORDER_STATUS_CD <> 'CANCELING' OR (CONFIRMED_AT IS NOT NULL AND CANCEL_REASON_CN IS NOT NULL)` (확정한 발주만 취소 정산, 사유 필수, WC-429 수정 A)")
_PO['desc'] += ' 선급금을 준 발주를 취소하면 "취소 정산 중"이 되어 새 생산과 납품이 멈추고, 선급금 잔액이 0이 된 뒤에만 "취소"로 끝난다 (WC-429 수정 A).'
_v = [x[:4] for x in CODES['PURCHASE_LEDGER_EVENT_CD']]; _v.append(('PREPAYMENT_REFUND', '선급 반환', 'Prepayment Refund', '협력사가 돌려준 선급금. 갚을 돈이 아니라 지급에 담지 않음'))
CODES['PURCHASE_LEDGER_EVENT_CD'] = vals(*_v)
_P4.swap(_LG, 'check', "`PURCHASE_LEDGER_EVENT_CD NOT IN ('DEDUCTION', 'PREPAYMENT_OFFSET')", "`PURCHASE_LEDGER_EVENT_CD NOT IN ('DEDUCTION', 'PREPAYMENT_OFFSET', 'PREPAYMENT_REFUND') OR FOREIGN_AMT < 0`")
_P4.swap(_LG, 'check', "`(PURCHASE_LEDGER_EVENT_CD = 'PREPAYMENT_OFFSET') =", "`(PURCHASE_LEDGER_EVENT_CD IN ('PREPAYMENT_OFFSET', 'PREPAYMENT_REFUND')) = (PREPAYMENT_SUPPLIER_PAYMENT_ID IS NOT NULL)`")
_LG['check'].append("`PURCHASE_LEDGER_EVENT_CD <> 'PREPAYMENT_REFUND' OR SUPPLIER_PAYMENT_ID IS NULL` (선급 반환은 지급에 담지 않음, WC-429 수정 A)")
_LG['desc'] += (' 선급 반환 키는 `PREPAYMENT_REFUND:{선급 지급 건 ID}:{회사 계좌}:{입금 은행 거래번호}`라 같은 입금을 두 번 넣지 못한다. 여러 번에 나눠 돌려받으면 행이 여러 개다. 원화 금액은 실제 들어온 원화이고, 보낼 때의 환율과의 차이는 정산 손실·조정 원장의 환차손익이다. '
                '선급 잔액 = 보낸 선급 − 상계 − 반환이고 0보다 작아질 수 없다(선급 지급 건을 잠그고 앱 검사 + 매일 검증, WC-429 수정 A).')
P4_LATE_VALS2 += [('PURCHASE_ORDER_STATUS', 'CANCELING'), ('PURCHASE_LEDGER_EVENT', 'PREPAYMENT_REFUND')]
CODES['CONFIRMATION_CHANNEL_CD'] = vals(('PHONE', '전화', 'Phone', ''), ('EMAIL', '이메일', 'Email', ''), ('MESSENGER', '메신저', 'Messenger', ''), ('VISIT', '방문', 'Visit', ''))
CODES['CHARGE_STATUS_CD'] = vals(('RECEIVED', '받음', 'Received', ''), ('ALLOCATED', '배분 완료', 'Allocated', '원가에 나눠 넣음'), ('CANCELED', '취소', 'Canceled', '사유 필수. 원가 확정 전까지만'))
P4_LATE_GROUPS2 = ('CONFIRMATION_CHANNEL_CD', 'CHARGE_STATUS_CD')
for _t, _b in ((_ER, 'WC-413 A'), (_CS, 'WC-409 A, WC-427 A'), (_CI, 'WC-409 A, WC-427 A'), (_LC, 'WC-414 A, WC-427 A'), (_TC, 'WC-415 A, WC-427 A'), (_PP4, 'WC-415 A, WC-427 A'), (_DC, 'WC-415 A, WC-427 A'), (_FI, 'WC-427 A'), (_PS, 'WC-415 A'), (_SW, 'WC-415 A, WC-427 A'),
               (_SE, 'WC-415 A, WC-427 A'), (_PO, 'WC-429 수정 A, WC-413 A'), (_LG, 'WC-429 수정 A, WC-413 A'), (_RC, 'WC-413 A')): _t['basis'] += ', ' + _b
# --- 23번 대조로 더한 규칙 (2026-12-25, docs/db/2-4차검증/13_해외조달_원단_이동_기대값.md 1장)
_aft(_LC, 'EVIDENCE_NO', [('EVIDENCE_LINE_SN', '청구서 줄 번호', 'Evidence Line Sequence', 'INT', 'N', '1', 'UK, CK (테이블 수준)', '청구서 한 장에 선적이 둘이면 1, 2로 나눠 적는다. 기본값이 1이라 같은 청구를 실수로 다시 넣으면 막힌다 (WC-414 A).')])
_LC['check'] += ["`EVIDENCE_LINE_SN >= 1`", "`EVIDENCE_NO <> '' AND CHAR_LENGTH(EVIDENCE_NO) = CHAR_LENGTH(TRIM(EVIDENCE_NO)) AND EVIDENCE_NO = UPPER(EVIDENCE_NO)` (앞뒤 빈칸과 소문자를 막아 같은 증빙이 다른 글자로 두 번 들어가지 않음, WC-414 A)",
 "`EXCHANGE_RATE_VAL IS NULL OR ABS(CHARGE_KRW_AMT - CHARGE_FOREIGN_AMT * EXCHANGE_RATE_VAL) < 1` (원화 = 외화 × 환율. 청구한 곳의 반올림이나 버림 차이 1원 미만만 허용, WC-413 A)"]
_CS['check'] += ["`CLEARED_DT IS NULL OR (IMPORT_DECLARATION_NO IS NOT NULL AND DECLARED_DT IS NOT NULL AND DECLARED_DT <= CLEARED_DT)` (수리 전에 신고, WC-409 A)"]
_P4.swap(_PP4, 'check', '`(APPROVED_AT IS NULL) OR (INITIAL_PLANNED_QTY', '`APPROVED_AT IS NULL OR (INITIAL_PLANNED_QTY IS NOT NULL AND INITIAL_TARGET_INBOUND_DT IS NOT NULL AND TARGET_INBOUND_DT IS NOT NULL)` (승인하면 처음 수량과 처음 목표일 필수, WC-415 A)')
_FI['check'].append("`SAMPLE_QTY >= 1` (하나도 보지 않고 판정하지 않음)")
_PO['desc'] += ' 일부를 받은 뒤 남은 줄을 취소했는데 선급금이 받은 물건 값보다 많으면 이때도 "취소 정산 중"이 되고, 선급 잔액이 0이 되면 "입고 완료"로 끝난다 (WC-429 수정 A의 조건 4, 2026-12-25 23번이 찾음).'
P4_COUNT3 = {'SCM_EXCHANGE_RATE': 20, 'SCM_CARGO_SHIPMENT': 27, 'SCM_CARGO_SHIPMENT_ITEM': 22, 'SCM_LANDED_COST_CHARGE': 26, 'SCM_STYLE_TARGET_COST': 22, 'SCM_PRODUCTION_PLAN': 23, 'SCM_DELIVERY_CONFIRMATION': 20, 'SCM_FACTORY_INSPECTION': 22, 'SCM_PRODUCTION_SCHEDULE': 20, 'SCM_COLOR_SWATCH': 21, 'SCM_SEASON_PLAN': 22}
for _n, _k in P4_COUNT3.items(): assert _P4.count(_B4[_n]) == _k, (_n, _P4.count(_B4[_n]), _k)
