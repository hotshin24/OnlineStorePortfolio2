# 창고 4차 다음 줄 2개 표: 처분 작업, 처분 작업 줄 (10번 2026-12-25). 사용자 승인 2026-12-25 08:26: WC-436 조건부 A, WC-404 A(처분 작업 줄만)
_DW, _DL = _B4['SCM_DISPOSAL_WORK'], _B4['SCM_DISPOSAL_WORK_LINE']
_P4.rename(_DW, dict(_RA, REQUESTED_ADMIN_USER_ID='REQUESTED_BY_ADMIN_USER_ID', APPROVED_ADMIN_USER_ID='APPROVED_BY_ADMIN_USER_ID', REJECT_REASON_CN='REJECTION_REASON_CN')); _P4.edit(_DW, 'ROW_VER', typ='BIGINT')
_DW['desc'] += ' 처음에는 업체 반품만 연다. 업체 반품·차감 건이 승인된 뒤에만 만들 수 있고(그 행을 잠그고 확인), 완료 트랜잭션이 재고와 매입 원장을 함께 줄인다 (WC-411 A, WC-436 조건부 A).'
_P4.rename(_DL, {'FROM_LOCATION_ID': 'FROM_WAREHOUSE_LOCATION_ID', 'TO_LOCATION_ID': 'TO_WAREHOUSE_LOCATION_ID'})
_DL['cols'].append(('반출 기록', [
  ('DISPOSED_STOCK_STATUS_CD', '처분 당시 재고 상태 코드', 'Disposed Stock Status Code', 'VARCHAR(30)', 'Y', '', 'CK (값 목록), CK (테이블 수준)', '정상 또는 불량. 재고에 넣지 않고 돌려보내는 줄은 비운다 (WC-404 A).'),
  ('DEFECT_REASON_CD', '불량 사유 코드', 'Defect Reason Code', 'VARCHAR(30)', 'Y', '', 'CK (값 목록), CK (테이블 수준)', '불량일 때만. 재고 불량 사유 그룹을 함께 쓴다 (WC-404 A).'),
  ('CARRIED_OUT_AT', '줄 반출 일시', 'Line Carried Out At', 'DATETIME(6)', 'Y', '', 'CK (테이블 수준)', '이 줄의 물건을 내준 시각 (WC-404 A).'),
  ('CARRIED_OUT_BY_ADMIN_USER_ID', '반출 관리자 식별 번호', 'Carried Out By Administrator Identifier', 'BIGINT', 'Y', '', 'FK → `SYS_ADMIN_USER`', '실제로 내준 사람. 협력사가 덜 받았다고 할 때 확인할 기록 (WC-404 A).'),
  ('STOCK_LEDGER_KEY_VAL', '재고 원장 키', 'Stock Ledger Key Value', 'VARCHAR(100)', 'Y', '', '값 참조 (FK 없음)', '이 줄을 반영한 재고 원장 행의 중복 방지 키 (WC-404 A).')]))
_P4.swap(_DL, 'check', '`(STOCK_LOT_ID IS NULL) =', '`(STOCK_LOT_ID IS NULL) = (FROM_WAREHOUSE_LOCATION_ID IS NULL) AND (STOCK_LOT_ID IS NULL) <> (RECEIPT_LINE_ID IS NULL)` (WC-182 A)')
_P4.swap(_DL, 'check', '`REVERSED_DISPOSAL_WORK_LINE_ID IS NULL`', '`(REVERSED_DISPOSAL_WORK_LINE_ID IS NULL AND DISPOSED_QTY >= 1) OR (REVERSED_DISPOSAL_WORK_LINE_ID IS NOT NULL AND DISPOSED_QTY <= -1)` (WC-143 A)')
_DL['check'] += ["`(CARRIED_OUT_AT IS NULL) = (CARRIED_OUT_BY_ADMIN_USER_ID IS NULL)` (WC-404 A)",
                 "`(STOCK_LOT_ID IS NULL) = (DISPOSED_STOCK_STATUS_CD IS NULL)` (재고에서 나간 줄이면 상태 필수, WC-404 A)",
                 "`DEFECT_REASON_CD IS NULL OR (DISPOSED_STOCK_STATUS_CD IS NOT NULL AND DISPOSED_STOCK_STATUS_CD = 'DEFECTIVE')` (WC-404 A)",
                 "`STOCK_LEDGER_KEY_VAL IS NULL OR (STOCK_LOT_ID IS NOT NULL AND CARRIED_OUT_AT IS NOT NULL)` (WC-404 A)"]
_DL['idx'] += ['IX `IX_SCM_DISPOSAL_WORK_LINE_CARRIED_OUT_BY_ADMIN_USER_ID` (`CARRIED_OUT_BY_ADMIN_USER_ID`, FK)', 'IX `IX_SCM_DISPOSAL_WORK_LINE_STOCK_LEDGER_KEY_VAL` (`STOCK_LEDGER_KEY_VAL`)']
_v4 = lambda *v: [(a, b, c, d, i) for i, (a, b, c, d) in enumerate(v, 1)]
CODES['DISPOSED_STOCK_STATUS_CD'] = _v4(('NORMAL', '정상', 'Normal', ''), ('DEFECTIVE', '불량', 'Defective', ''))
CODES['DEFECT_REASON_CD'] = _v4(('STAIN', '오염', 'Stain', ''), ('DAMAGE', '파손', 'Damage', ''), ('SEWING', '봉제', 'Sewing', ''), ('FABRIC', '원단', 'Fabric', ''), ('PRINT', '인쇄', 'Print', ''), ('HARDWARE', '부자재', 'Hardware', ''), ('OTHER', '기타', 'Other', ''))
for _t, _b in ((_DW, 'WC-411 A, WC-436 조건부 A'), (_DL, 'WC-404 A, WC-436 조건부 A')): _t['basis'] += ', ' + _b
P4_COUNT2 = {'SCM_DISPOSAL_WORK': 35, 'SCM_DISPOSAL_WORK_LINE': 20}
for _n, _k in P4_COUNT2.items(): assert _P4.count(_B4[_n]) == _k, (_n, _P4.count(_B4[_n]), _k)
