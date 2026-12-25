# 생산·소싱 4차: 원단과 부자재 6개 표, 그리고 발주 줄의 발주 단위 (10번 2026-12-25). data.py 끝에서 phase4c.py 다음에 실행한다.
# 사용자 승인 2026-12-25 09:57 (1번 창): WC-410 A, WC-415 A(부자재 마스터), WC-416 A, WC-417 A, WC-427 A, WC-430 A. 조건 6~10
_MA, _BO, _MP, _ML, _MS, _CL = (_B4['SCM_' + n] for n in ('MATERIAL', 'STYLE_BOM', 'MATERIAL_PRICE', 'MATERIAL_LEDGER', 'MATERIAL_STOCK', 'COLOR_LOT_INSPECTION'))
for _t in (_MA, _BO, _MP, _MS): _P4.edit(_t, 'ROW_VER', typ=_BIG)
# --- 부자재 마스터: 기본 공급처는 단가 행 하나로만 정한다
_P4.take(_MA, ['DEFAULT_SUPPLIER_VENDOR_ID']); _P4.swap(_MA, 'idx', 'IX `IX_SCM_MATERIAL_DEFAULT_SUPPLIER_VENDOR_ID`', None)
_aft(_MA, 'USE_YN', [ts('USE_STATUS_CHANGED_AT', '사용 상태 변경 일시', 'Use Status Changed At', '언제부터 못 쓰는지 (WC-415 A).', null='N'), cd('MATERIAL_STOP_REASON_CD', '부자재 사용 중지 사유 코드', 'Material Stop Reason Code', 'Y', ck='CK (값 목록), CK (테이블 수준)', desc='사용 여부가 N이면 필수 (WC-415 A).'),
  txt('MATERIAL_STOP_REASON_CN', '부자재 사용 중지 상세 사유', 'Material Stop Reason Content', 167, '기타면 필수 (WC-415 A).'), fk('SUBSTITUTE_MATERIAL_ID', '대체 부자재 식별 번호', 'Substitute Material Identifier', 'SCM_MATERIAL', 'Y', desc='단종된 지퍼 대신 쓸 것. 리오더 때 자재 명세를 고칠 근거. 자기 자신이 아닌지는 앱 검사 (WC-415 A).')])
_MA['check'] += ["`(USE_YN = 'N') = (MATERIAL_STOP_REASON_CD IS NOT NULL)`", "`MATERIAL_STOP_REASON_CD IS NULL OR MATERIAL_STOP_REASON_CD <> 'OTHER' OR MATERIAL_STOP_REASON_CN IS NOT NULL`"]
_MA['idx'].append('IX `IX_SCM_MATERIAL_SUBSTITUTE_MATERIAL_ID` (`SUBSTITUTE_MATERIAL_ID`, FK)')
# --- 자재 명세: 원단 부위 (WC-430 A)
_P4.rename(_BO, {'USAGE_PART_DESC': 'USAGE_PART_NM'})
_aft(_BO, 'USAGE_PART_NM', [cd('FABRIC_PART_CD', '원단 부위 코드', 'Fabric Part Code', 'Y', n=20, ck='CK (값 목록), CK (테이블 수준)', desc='겉감, 안감, 충전재, 배색·부속. 고객에게 보이는 스타일 원단(3차)과 같은 그룹이라 부위와 컬러마다 같은 원단인지 자동으로 대조한다 (WC-430 A).')])
_BO['check'].append("`(MATERIAL_TYPE_CD = 'FABRIC') = (FABRIC_PART_CD IS NOT NULL)` (원단이면 부위 필수, WC-430 A)")
_BO['desc'] += ' 옷 발주를 확정할 때 (스타일 컬러, 부위)마다 스타일 원단과 대조하고 결과를 일치, 불일치, 확인 못 함으로 나눈다. 한쪽에 자료가 없으면 일치가 아니라 확인 못 함이고, 불일치와 확인 못 함은 결재자가 사유를 적어야 확정된다 (WC-430 A의 2026-12-25 조건).'
# --- 자재 원장
_P4.edit(_ML, 'LOT_NO', null='N', dflt="'NONE'", add='로트가 없는 부자재는 NONE. 원단은 실제 로트 번호가 있어야 한다 (WC-410 A).')
_ML['check'].append("`MATERIAL_TYPE_CD <> 'FABRIC' OR LOT_NO <> 'NONE'` (원단은 로트 필수, WC-410 A)")
_P4.swap(_ML, 'idx', 'IX `IX_SCM_MATERIAL_LEDGER_ORIGINAL`', 'UK `UK_SCM_MATERIAL_LEDGER_ORIGINAL` (`ORIGINAL_MATERIAL_LEDGER_ID`) (한 행은 한 번만 정정)')
_ML['desc'] += ' 입고, 지급, 반납 키의 끝은 화면이 보낸 요청 키다. 서버가 순번을 새로 매기면 다시 보낸 요청이 다른 키가 되어 두 번 들어간다 (2026-12-25 확정판).'
# --- 자재 현재고: 로트마다 한 행 (WC-410 A)
_aft(_MS, 'STORAGE_VENDOR_ID', [('LOT_NO', '염색 로트 번호', 'Dye Lot Number', 'VARCHAR(30)', 'N', "'NONE'", 'UK, CK (테이블 수준)', '같은 블랙이라도 염색 로트가 다르면 한 옷에 섞지 못한다. 로트가 없는 부자재는 NONE (WC-410 A).'),
  cd('LOT_QUALITY_STATUS_CD', '로트 품질 상태 코드', 'Lot Quality Status Code', n=20, ck='CK (값 목록), CK (테이블 수준)', desc='마지막으로 승인된 색 판정을 옮긴 값. 합격, 조건부 합격, 검사 없음만 공장에 지급하거나 생산에 쓸 수 있다. 검사 대기와 불합격은 막는다 (WC-410 A의 2026-12-25 조건).')])
_aft(_MS, 'AVERAGE_UNIT_COST_AMT', [won0('STOCK_COST_AMT', '재고 금액', 'Stock Cost Amount', '원장 금액의 합계. 평균 단가만 두면 반올림이 쌓여 벌어진다 (WC-410 A).')])
_aft(_MS, 'LAST_LEDGER_AT', [ts('LAST_USED_AT', '마지막 사용 일시', 'Last Used At', '공장에 오래 남은 자재를 거둘 대상 (WC-410 A).'), ts('LAST_COUNTED_AT', '마지막 실사 일시', 'Last Counted At', '공장 보관분을 다시 셀 때 (WC-410 A).')])
_MS['check'] += ["`MATERIAL_TYPE_CD <> 'FABRIC' OR (LOT_NO <> 'NONE' AND LOT_QUALITY_STATUS_CD <> 'NOT_REQUIRED')` (원단은 로트와 색 검사 필수, WC-410 A)", "`STOCK_QTY > 0 OR STOCK_COST_AMT = 0` (다 쓰면 금액도 0. 남는 끝전은 마지막 사용 행이 가져감)"]
_P4.swap(_MS, 'idx', 'UK `UK_SCM_MATERIAL_STOCK_ITEM_STORAGE`', 'UK `UK_SCM_MATERIAL_STOCK_ITEM_STORAGE` ((`MATERIAL_TYPE_CD`), (COALESCE(`FABRIC_ID`, 0)), (COALESCE(`MATERIAL_ID`, 0)), (`STORAGE_TYPE_CD`), (COALESCE(`STORAGE_VENDOR_ID`, 0)), (`LOT_NO`)) (로트마다 한 행, WC-410 A)')
# --- 컬러 로트 판정: 잴 때마다 한 행 (WC-417 A)
_P4.rename(_CL, dict({f'{a}_{x}_VAL': f'{a}_CIELAB_{x}_VAL' for a in ('MEASURED', 'STANDARD') for x in 'LAB'}, MEASURED_ADMIN_USER_ID='MEASURED_BY_ADMIN_USER_ID', STANDARD_REVISION_NO='COLOR_STANDARD_VER'))
_CL['idx'] = [s.replace('_MEASURED_ADMIN`', '_MEASURED_BY_ADMIN_USER_ID`') for s in _CL['idx']]
_aft(_CL, 'COLOR_ID', [fk('SUPPLIER_VENDOR_ID', '원단 공급 협력사 식별 번호', 'Supplier Vendor Identifier', 'SCM_SUPPLIER', extra='UK', desc='로트 번호는 협력사가 매겨 서로 겹칠 수 있다 (WC-417 A).')])
_aft(_CL, 'LOT_NO', [('INSPECTION_SN', '판정 순번', 'Inspection Sequence', 'INT', 'N', '1', 'UK, CK (1 이상)', '재염색한 뒤 다시 잰 결과는 새 행이다. 앞의 결과를 고치지 않는다 (WC-417 A).')])
_CL['cols'].append(('승인', [adm('APPROVED_BY_ADMIN_USER_ID', '판정 승인 관리자 식별 번호', 'Judgment Approved By Administrator Identifier', '잰 사람과 달라야 한다. 승인된 판정만 재고의 품질 상태를 바꾼다 (WC-417 A의 2026-12-25 조건).'), ts('APPROVED_AT', '판정 승인 일시', 'Judgment Approved At', '재고에 옮길 때는 측정 일시가 가장 늦은 승인 판정을 쓴다. 앞서 잰 결과가 늦게 승인돼도 상태를 되돌리지 않는다 (WC-417 A의 2026-12-25 조건).')]))
_CL['check'].append('`(APPROVED_BY_ADMIN_USER_ID IS NULL) = (APPROVED_AT IS NULL) AND (APPROVED_BY_ADMIN_USER_ID IS NULL OR APPROVED_BY_ADMIN_USER_ID <> MEASURED_BY_ADMIN_USER_ID)` (측정 ≠ 승인, WC-417 A)')
_P4.swap(_CL, 'idx', 'UK `UK_SCM_COLOR_LOT_INSPECTION_FABRIC_COLOR_LOT`', 'UK `UK_SCM_COLOR_LOT_INSPECTION_FABRIC_COLOR_LOT` (`FABRIC_ID`, `COLOR_ID`, `SUPPLIER_VENDOR_ID`, `LOT_NO`, `INSPECTION_SN`) (WC-417 A)')
_CL['idx'] += ['IX `IX_SCM_COLOR_LOT_INSPECTION_SUPPLIER_VENDOR_ID` (`SUPPLIER_VENDOR_ID`, FK)', 'IX `IX_SCM_COLOR_LOT_INSPECTION_APPROVED_BY_ADMIN_USER_ID` (`APPROVED_BY_ADMIN_USER_ID`, FK)']
# --- 발주 줄: 발주 단위와 환산 수량 (WC-416 A), 혼용률 버전 (WC-430 A)
_aft(_PL, 'STOCK_UNIT_CD', [cd('ORDER_UNIT_CD', '발주 단위 코드', 'Order Unit Code', n=10, d="'EA'", desc='협력사가 파는 단위. 발주 수량, 취소 수량, 단가는 이 단위로 적는다. 예: 묶음 (WC-416 A).'),
  qty('ORDER_UNIT_CONVERSION_QTY', '발주 단위당 재고 수량', 'Order Unit Conversion Quantity', '1묶음 = 100장이면 100. 옷은 1. 발주를 확정한 뒤 바꾸지 않는다 (WC-416 A).', ck='CK (0 초과), CK (테이블 수준)')])
_P4.edit(_PL, 'ORDER_UNIT_CONVERSION_QTY', dflt='1'); _P4.edit(_PL, 'RECEIVED_QTY', add='재고 단위로 센다. 3묶음(300장)을 발주해 250장이 왔으면 250 (WC-416 A).')
_aft(_PL, 'FABRIC_ID', [('FABRIC_COMPOSITION_VER', '원단 혼용률 버전', 'Fabric Composition Version', 'INT', 'Y', '', 'CK (테이블 수준)', '원단을 발주할 때의 혼용률 버전 사본. 나중에 80%가 70%로 바뀌어도 이 원단이 어느 쪽인지 안다. 버전을 모르면 비우고, 대조 결과는 확인 못 함이 된다 (WC-430 A).')])
_PL['check'] += ['`ORDER_UNIT_CONVERSION_QTY > 0 AND (SKU_ID IS NULL OR ORDER_UNIT_CONVERSION_QTY = 1)` (옷은 장으로 발주, WC-416 A)', '`FABRIC_COMPOSITION_VER IS NULL OR FABRIC_ID IS NOT NULL` (WC-430 A)']
_PL['desc'] += (' 입고 예정 수량 = (발주 − 취소) × 발주 단위당 재고 수량이다. 나눠 온 물건의 대금은 누계로 계산한다. (이번까지 받은 수량 ÷ 환산 수량 × 단가)를 통화 단위로 반올림한 뒤 앞서 확정한 금액을 뺀다. 마지막 입고인지 몰라도 합계가 청구서와 같다 (WC-416 A의 2026-12-25 조건).')
CODES['MATERIAL_STOP_REASON_CD'] = vals(('SUPPLY_ENDED', '공급 종료', 'Supply Ended', ''), ('QUALITY_ISSUE', '품질 문제', 'Quality Issue', ''), ('REPLACED', '다른 부자재로 바꿈', 'Replaced', ''), ('OTHER', '기타', 'Other', '상세 사유 필수'))
CODES['FABRIC_PART_CD'] = vals(('SHELL', '겉감', 'Shell', ''), ('LINING', '안감', 'Lining', ''), ('FILLING', '충전재', 'Filling', ''), ('TRIM', '배색·부속', 'Trim', ''))
CODES['LOT_QUALITY_STATUS_CD'] = vals(('NOT_REQUIRED', '검사 없음', 'Not Required', '부자재'), ('WAITING', '검사 대기', 'Waiting', '쓸 수 없음'), ('PASSED', '합격', 'Passed', ''), ('CONDITIONAL', '조건부 합격', 'Conditional', ''), ('FAILED', '불합격', 'Failed', '쓸 수 없음'))
CODES['ORDER_UNIT_CD'] = vals(('EA', '개', 'Each', ''), ('M', '미터', 'Meter', ''), ('YD', '야드', 'Yard', ''), ('KG', '킬로그램', 'Kilogram', ''), ('ROLL', '롤', 'Roll', ''), ('BUNDLE', '묶음', 'Bundle', ''), ('BOX', '상자', 'Box', ''))
P4_LATE_GROUPS2 += ('MATERIAL_STOP_REASON_CD', 'LOT_QUALITY_STATUS_CD', 'ORDER_UNIT_CD')
REUSE['FABRIC_PART_CD'] = ('PRD', 'FABRIC_PART')  # 상품 스타일 원단과 같은 그룹, 원래 번호 (WC-430 A)
for _t, _b in ((_MA, 'WC-415 A'), (_BO, 'WC-430 A, WC-427 A'), (_ML, 'WC-410 A'), (_MS, 'WC-410 A'), (_CL, 'WC-417 A, WC-427 A'), (_PL, 'WC-416 A, WC-430 A')): _t['basis'] += ', ' + _b
P4_COUNT['SCM_PURCHASE_ORDER_LINE'] = 31
P4_COUNT4 = {'SCM_MATERIAL': 22, 'SCM_STYLE_BOM': 23, 'SCM_MATERIAL_PRICE': 22, 'SCM_MATERIAL_LEDGER': 25, 'SCM_MATERIAL_STOCK': 22, 'SCM_COLOR_LOT_INSPECTION': 29, 'SCM_PURCHASE_ORDER_LINE': 31}
for _n, _k in P4_COUNT4.items(): assert _P4.count(_B4[_n]) == _k, (_n, _P4.count(_B4[_n]), _k)
# --- 23번이 실제 MySQL에서 찾은 빈 곳 (2026-12-25, GitHub 51699483077). 칸은 늘지 않는다
_SP, _CG = _B4['SCM_SUPPLIER_PAYMENT'], _B4['SCM_PURCHASE_ORDER_CHANGE']
_LG['check'] += [
 "`(FOREIGN_AMT >= 0 AND KRW_AMT >= 0) OR (FOREIGN_AMT <= 0 AND KRW_AMT <= 0)` (외화와 원화의 부호가 같음)",
 "`EXCHANGE_RATE_VAL IS NULL OR PURCHASE_LEDGER_EVENT_CD IN ('PREPAYMENT_REFUND', 'CORRECTION') OR ABS(KRW_AMT - FOREIGN_AMT * EXCHANGE_RATE_VAL) <= 1` (원화 = 외화 × 환율. 선급 반환은 실제 들어온 원화라 빼고, 정정은 원래 행을 뒤집은 값인지 서버와 매일 검증이 본다)"]
_P4.swap(_LG, 'check', "`(PURCHASE_LEDGER_EVENT_CD = 'DEDUCTION') = (DEDUCTION_REASON_CD", "`PURCHASE_LEDGER_EVENT_CD <> 'DEDUCTION' OR (DEDUCTION_REASON_CD IS NOT NULL AND SUPPLIER_AGREED_AT IS NOT NULL AND (VENDOR_RETURN_ID IS NOT NULL) + (DELIVERY_CONFIRMATION_ID IS NOT NULL) + (PURCHASE_ORDER_CHANGE_ID IS NOT NULL) = 1)` (차감 근거 하나, WC-243 A)")
_LG['check'].append("`PURCHASE_LEDGER_EVENT_CD = 'DEDUCTION' OR COALESCE(DEDUCTION_REASON_CD, SUPPLIER_AGREED_AT, VENDOR_RETURN_ID, DELIVERY_CONFIRMATION_ID, PURCHASE_ORDER_CHANGE_ID, DEDUCTION_CONDITION_KEY_VAL, DEDUCTION_NOTICE_ISSUED_AT, DEDUCTION_NOTICE_FILE_URL) IS NULL` (차감이 아니면 차감 칸을 모두 비움)")
_RC['check'].append("`GOODS_EXCHANGE_RATE_VAL IS NULL OR ABS(GOODS_KRW_AMT - GOODS_FOREIGN_AMT * GOODS_EXCHANGE_RATE_VAL) <= 1` (원화 = 외화 × 환율)")
_P4.swap(_SP, 'check', "`(SUPPLIER_PAYMENT_TYPE_CD = 'PREPAYMENT') =", "`(SUPPLIER_PAYMENT_TYPE_CD = 'PREPAYMENT') = (PURCHASE_ORDER_ID IS NOT NULL) AND (BASE_SUPPLIER_PAYMENT_ID IS NOT NULL) + (OVERDUE_DAY_CNT IS NOT NULL) + (LATE_INTEREST_RT IS NOT NULL) = CASE WHEN SUPPLIER_PAYMENT_TYPE_CD = 'LATE_INTEREST' THEN 3 ELSE 0 END` (지연 이자 칸은 모두 있거나 모두 없음)")
_P4.swap(_SP, 'check', "`SUPPLIER_PAYMENT_STATUS_CD <> 'PAID' OR PAID_BY", "`(SUPPLIER_PAYMENT_STATUS_CD IN ('PAID', 'RECONCILED')) = (PAID_BY_ADMIN_USER_ID IS NOT NULL)` (은행 대사 완료도 사람이 확인한 지급 완료를 거침)")
_SP['check'].append("`(REQUESTED_BY_ADMIN_USER_ID IS NULL) = (REQUESTED_AT IS NULL) AND (SUPPLIER_PAYMENT_STATUS_CD IN ('DRAFT', 'SUPPLIER_CONFIRMED', 'CANCELED') OR REQUESTED_AT IS NOT NULL)` (요청부터는 요청자와 요청 일시 필수)")
_PO['check'].append("`CONFIRMED_AT IS NULL OR APPROVED_AT IS NOT NULL` (결재 없이 확정하지 않음)")
_CG['check'].append("`CHANGE_STATUS_CD IN ('REQUESTED', 'REJECTED') OR SUPPLIER_AGREED_AT IS NOT NULL` (합의부터는 합의 일시 필수)")
# --- 23번이 확정_원단과운영자재.md에서 찾은 빈 곳 (2026-12-25)
_CL['check'].append("`LOT_JUDGMENT_CD <> 'PASSED' OR DELTA_E00_VAL <= TOLERANCE_DELTA_E_VAL` (허용보다 큰 색차는 합격이 될 수 없음, WC-410 A)")
_P4.swap(_ML, 'check', "`MATERIAL_LEDGER_REASON_CD <> 'CORRECTION' OR ORIGINAL", "`(MATERIAL_LEDGER_REASON_CD = 'CORRECTION') = (ORIGINAL_MATERIAL_LEDGER_ID IS NOT NULL) AND CHANGE_QTY <> 0` (정정이면 원래 행 필수, 아니면 비움. 0은 거절. 원래 행의 반대 수량인지는 서버와 매일 검증)")
for _c in ('UNIT_COST_AMT', 'COST_AMT'): _P4.edit(_ML, _c, null='N', add='현재고의 재고 금액이 이 값의 합이라 모든 행에 필수다. 돈을 치르지 않은 자재는 0 (WC-410 A).')
_ML['check'].append("`COST_AMT = 0 OR (COST_AMT > 0) = (CHANGE_QTY > 0)` (금액과 수량의 부호가 같음)")
_PL['check'].append("`FABRIC_ID IS NOT NULL OR MATERIAL_ID IS NOT NULL OR ORDER_UNIT_CONVERSION_QTY = ROUND(ORDER_UNIT_CONVERSION_QTY, 0)` (사은품·운영자재는 정수로 센다, WC-416 A)")
_PL['desc'] += ' 받은 것이 있는 줄의 단가를 바꿀 때는 아직 시작하지 않은 발주 단위만 새 줄로 옮긴다. 원래 줄은 옮긴 만큼 취소 수량을 늘리고 옛 단가를 그대로 둔다 (누계 금액이 앞서 받은 물건에 새 단가를 매기지 않게).'
# --- 27번이 V133·V136을 읽고 찾은 빈 곳 (2026-12-25)
_SP['check'].append("`CURRENCY_CD = 'KRW' OR SUPPLIER_PAYMENT_STATUS_CD NOT IN ('PAID', 'RECONCILED') OR PAYMENT_KRW_AMT IS NOT NULL` (외화도 지급을 마치면 실제 나간 원화 필수, 환차손익의 근거)")
_LC['check'].append("`(LATE_CHARGE_YN = 'N' OR CHARGE_STATUS_CD <> 'ALLOCATED') AND (LATE_CHARGE_YN = 'Y' OR SETTLEMENT_ADJUSTMENT_KEY_VAL IS NULL)` (늦은 청구는 확정한 원가에 다시 나누지 않고 정산 조정으로만 감, WC-414 A)")
_CS['check'].append("`IMPORT_DECLARATION_NO IS NULL OR CUSTOMS_EXCHANGE_RATE_ID IS NOT NULL` (신고한 과세환율이 어느 고시인지 필수, WC-413 A)")
_ER['idx'] += ['UK `UK_SCM_EXCHANGE_RATE_ID_CURRENCY_TYPE` (`EXCHANGE_RATE_ID`, `CURRENCY_CD`, `EXCHANGE_RATE_TYPE_CD`) (정정 행 복합 FK의 부모)',
 'FK `FK_SCM_EXCHANGE_RATE_CORRECTED_EXCHANGE_RATE_ID` (`CORRECTED_EXCHANGE_RATE_ID`, `CURRENCY_CD`, `EXCHANGE_RATE_TYPE_CD`) → `SCM_EXCHANGE_RATE` (`EXCHANGE_RATE_ID`, `CURRENCY_CD`, `EXCHANGE_RATE_TYPE_CD`) (복합 FK. 다른 통화나 다른 유형의 환율을 정정 대상으로 가리키지 못함, WC-413 A)']
_ER['desc'] += (' 매일 검증: 다른 표에 복사한 환율이 고시 ÷ 고시 단위와 같고(100엔 920.5원이면 9.205), 통화가 같고, 과세환율은 과세환율 유형, 원가와 매입 원장은 매매기준율이며, 기준일이 적용 기간 안인지 본다. 서버는 화면이 보낸 환율을 쓰지 않고 이 행에서 계산해 복사한다.')
# --- 환율 정정 FK는 세 칸짜리 하나와 유일 키 하나로 (27번 요청)
_P4.edit(_ER, 'CORRECTED_EXCHANGE_RATE_ID', cons='복합 FK → `SCM_EXCHANGE_RATE` (통화, 유형과 함께), UK')
_P4.swap(_ER, 'idx', 'UK `UK_SCM_EXCHANGE_RATE_CORRECTED_EXCHANGE_RATE_ID`', 'UK `UK_SCM_EXCHANGE_RATE_CORRECTED_EXCHANGE_RATE_ID` (`CORRECTED_EXCHANGE_RATE_ID`, `CURRENCY_CD`, `EXCHANGE_RATE_TYPE_CD`) (한 행은 한 번만 정정. 통화와 유형은 복합 FK가 원래 행과 같게 묶으므로 세 칸이어도 뜻이 같고, FK 인덱스를 겸함)')
# --- 업체 반품: 하도급 감액 서면 (28번이 찾음). 원장은 창고가 내보낼 때 생기므로 승인할 때 적어 둘 자리가 있어야 한다 (WC-262 A, 하도급법 11조 3항 "미리 주어야 한다")
_VR4 = _B4['SCM_VENDOR_RETURN']
_VR4['cols'].append(('감액 서면', [
  ('DEDUCTION_CONDITION_KEY_VAL', '근거 감액 조건 키', 'Deduction Condition Key', 'VARCHAR(30)', 'Y', '', 'CK (테이블 수준)', '발주서의 감액 조건 목록에 있는 키. 매입 원장 차감 행에 복사한다 (WC-262 A, 하도급법 11조 2항 1호).'),
  ts('DEDUCTION_NOTICE_ISSUED_AT', '감액 서면 발급 일시', 'Deduction Notice Issued At', '차감 행이 생기는 때보다 앞서야 한다(서버 검사 + 매일 검증). 매입 원장 차감 행에 복사한다 (WC-262 A, 하도급법 11조 3항).', ck='CK (테이블 수준)'),
  ('DEDUCTION_NOTICE_FILE_URL', '감액 서면 경로', 'Deduction Notice File Path', 'VARCHAR(500)', 'Y', '', 'CK (테이블 수준)', '사유와 기준, 물량, 금액, 방법, 정당성 (하도급법 시행령 7조의2).')]))
_VR4['check'].append("`SUBCONTRACT_ACT_APPLIED_YN = 'N' OR DEDUCTION_AMT = 0 OR VENDOR_RETURN_STATUS_CD NOT IN ('APPROVED', 'CARRIED_OUT', 'COMPLETED') OR (DEDUCTION_CONDITION_KEY_VAL IS NOT NULL AND DEDUCTION_NOTICE_ISSUED_AT IS NOT NULL AND DEDUCTION_NOTICE_FILE_URL IS NOT NULL)` (하도급 차감은 서면 없이 승인하지 못함, WC-262 A)")
_VR4['basis'] += ', WC-262 A'
P4_COUNT2['SCM_VENDOR_RETURN'] = 35
assert _P4.count(_VR4) == 35, _P4.count(_VR4)
# --- 2026-12-25 11:18 답: 해석2 B(검수한 수량만 부분 지급), WC-434 A. 새 칸 없음, 설명만
_LG['desc'] += ' 국내 매입은 입고 줄마다 받은 수량 전체를 확정하고, 일부만 검수해 먼저 지급하면 그 행을 뒤집고 검수한 수량과 남은 수량 두 행으로 나눈다(키 끝 `:{뒤집은 원장 ID}:1`, `:2`). 발생 일시와 환율은 원래 행 그대로다. 뒤집히지 않은 확정 행의 수량 합 = 받은 수량은 매일 검증이 본다 (2026-12-25 해석2 B). 원 미만은 음수도 0 쪽으로 버린다 (WC-434 A).'
_P4.edit(_LG, 'LEDGER_KEY_VAL', desc='형식: `CONFIRM:{RECEIPT 또는 SHIPMENT 또는 MATERIAL}:{대상 ID}`, 부분 지급으로 나눈 행은 끝에 `:{뒤집은 원장 ID}:{1 또는 2}`, '
    '`DEDUCT:{RETURN 또는 DELAY 또는 CHANGE}:{근거 ID}:{순번}`(깎을 금액을 바꿔 다시 넣으면 순번이 오른다), `OFFSET:{선급 지급 건 ID}:{발주 라인 ID}`, `PREPAYMENT_REFUND:…`, `CORRECTION:{원래 원장 ID}`. 서버와 같은 글이다 (2026-12-25).')
