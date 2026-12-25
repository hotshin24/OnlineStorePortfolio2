# 창고 4차: 선반 창고 12개 표와 입고·처분 작업의 유일 키 (10번 2026-12-25). data.py 끝에서 실행한다.
# 사용자 승인: WC-401~405 A, 407 A (11:20), WC-442 A (11:54), 이름은 WC-427 A (09:57). docs/db/2-4차구현/01_승인묶음.md
_B4 = _P4.by(T)
_t4 = lambda n: _B4['SCM_' + n]
_WL = lambda *p: {f'{x}LOCATION_ID': f'{x}WAREHOUSE_LOCATION_ID' for x in p}
for _n, _m in (('LOCATION_STOCK', _WL('')), ('STOCK_MOVEMENT', dict(_WL('FROM_', 'TO_'), MOVED_ADMIN_USER_ID='MOVED_BY_ADMIN_USER_ID')), ('PICKING', dict(_RA, **_WL('PACKING_'))),
               ('PICKING_LINE', dict(_WL('INSTRUCTED_', 'PICKED_'), PICKED_ADMIN_USER_ID='PICKED_BY_ADMIN_USER_ID', SORTED_ADMIN_USER_ID='SORTED_BY_ADMIN_USER_ID', CONFIRM_METHOD_CD='ITEM_VERIFICATION_METHOD_CD')),
               ('PACK_VERIFICATION', {'WAYBILL_ID': 'SHIPMENT_WAYBILL_ID', 'VERIFIED_ADMIN_USER_ID': 'VERIFIED_BY_ADMIN_USER_ID'}), ('RELOCATION', _RA),
               ('RELOCATION_LINE', dict(_WL('FROM_', 'RECOMMENDED_', 'TO_'), MOVED_ADMIN_USER_ID='MOVED_BY_ADMIN_USER_ID', CONFIRM_METHOD_CD='ITEM_VERIFICATION_METHOD_CD')),
               ('STOCKTAKE', dict(_RA, CONFIRMED_ADMIN_USER_ID='CONFIRMED_BY_ADMIN_USER_ID')), ('SET_WORK', _RA), ('SET_WORK_STANDARD', {'STANDARD_VERSION_SN': 'STANDARD_VER'}),
               ('STOCKTAKE_LINE', dict(_WL(''), FIRST_COUNTED_ADMIN_USER_ID='FIRST_COUNTED_BY_ADMIN_USER_ID', SECOND_COUNTED_ADMIN_USER_ID='SECOND_COUNTED_BY_ADMIN_USER_ID'))):
    _P4.rename(_t4(_n), _m)
CODES['ITEM_VERIFICATION_METHOD_CD'] = CODES.pop('CONFIRM_METHOD_CD')
for _n in ('LOCATION_STOCK', 'PICKING', 'RELOCATION', 'STOCKTAKE', 'SET_WORK'): _P4.edit(_t4(_n), 'ROW_VER', typ='BIGINT')
_c = lambda n, ko, en, typ, null, ck, d, dflt='': (n, ko, en, typ, null, dflt, ck, d)
_yes = 'CK (테이블 수준)'
def _more(t, g, cs):  # 있는 그룹 g 끝에 칸을 붙이고, 없으면 그룹을 새로 만든다
    for i, (a, b) in enumerate(t['cols']):
        if a == g: t['cols'][i] = (a, list(b) + cs); return
    t['cols'].append((g, cs))
def _work(st):  # 작업 헤더의 상태 규칙을 SQL 식으로
    return [f"`({st} = 'COMPLETED') = (COMPLETED_AT IS NOT NULL)` (WC-140 B)", f"`({st} = 'CANCELED') = (CANCELED_AT IS NOT NULL) AND ({st} <> 'CANCELED' OR CANCEL_REASON_CN IS NOT NULL)` (WC-140 B)",
            '`(RESPONSIBLE_ADMIN_USER_ID IS NULL) = (RESPONSIBLE_ASSIGNED_AT IS NULL)` (WC-141 A)']
_no = lambda n, p: f"`REGEXP_LIKE({n}, '^{p}[0-9]{{6}}-[0-9]{{4}}$')` (WC-142 A)"

# 구역 18 → 22 (WC-404 A)
_z = _t4('ZONE')
_more(_z, '사용 상태', [_c('ZONE_STOP_REASON_CD', '구역 사용 중지 사유 코드', 'Zone Stop Reason Code', 'VARCHAR(30)', 'Y', 'CK (값 목록), CK (테이블 수준)', '사용 중지이면 필수 (WC-404 A).'),
  _c('ZONE_STOP_REASON_CN', '구역 사용 중지 상세 사유', 'Zone Stop Reason', 'VARCHAR(167)', 'Y', _yes, '사유가 기타이면 필수 (WC-404 A).')])
_more(_z, '성격', [_c('MAX_PICKER_CNT', '동시 피킹 작업 인원 한도', 'Maximum Concurrent Picker Count', 'INT', 'Y', 'CK (1 이상)', '이 구역에서 함께 진행할 수 있는 피킹 작업 수. 비면 한도 없음. 피킹을 시작할 때 구역 행을 잠그고 센다 (WC-404 A).')])
_more(_z, '동시 수정', [_c('ROW_VER', '행 버전', 'Row Version', 'BIGINT', 'N', 'CK (0 이상)', '관리자가 저장할 때마다 1 올린다 (WC-404 A).', '0')])
_z['check'] += ["`(USE_YN = 'N') = (ZONE_STOP_REASON_CD IS NOT NULL) AND (ZONE_STOP_REASON_CD IS NULL OR ZONE_STOP_REASON_CD <> 'OTHER' OR ZONE_STOP_REASON_CN IS NOT NULL) AND (ZONE_STOP_REASON_CN IS NULL OR ZONE_STOP_REASON_CD IS NOT NULL)` (WC-404 A)"]
CODES['ZONE_STOP_REASON_CD'] = _v4(('LAYOUT_CHANGED', '배치 변경', 'Layout Changed', ''), ('MAINTENANCE', '보수', 'Maintenance', ''), ('MERGED', '다른 구역과 합침', 'Merged', ''), ('OTHER', '기타', 'Other', '상세 사유 필수'))

# 선반 재고 18 → 21 (WC-403 A)
_l = _t4('LOCATION_STOCK')
_more(_l, '실사', [_c('COUNTING_STOCKTAKE_LINE_ID', '세는 중인 실사 줄 식별 번호', 'Counting Stocktake Line Identifier', 'BIGINT', 'Y', 'FK → `SCM_STOCKTAKE_LINE`, UK, CK (테이블 수준)', '채워져 있으면 이 줄은 피킹, 보충, 자리 정리, 적치, 처분, 출발이 건드리지 못한다. 실사 시작과 피킹 지시가 이 행 하나를 조건부 UPDATE로 다투어 먼저 온 쪽만 된다 (WC-403 A).')])
_more(_l, '수량', [_c('FIRST_STOCKED_AT', '처음 놓인 일시', 'First Stocked At', 'DATETIME(6)', 'N', '', '오래 묵은 선반 재고를 찾고, 제조연월이 같을 때 먼저 꺼낼 순서 (WC-403 A).'),
  _c('LAST_MOVED_AT', '마지막 이동 일시', 'Last Moved At', 'DATETIME(6)', 'N', '', '수량이 바뀔 때마다 고친다. 움직이지 않는 선반 찾기 (WC-403 A).')])
_l['check'] = [x for x in _l['check']] + ["`COUNTING_STOCKTAKE_LINE_ID IS NULL OR PICK_RESERVED_QTY = 0` (세는 선반에는 잡은 수량이 있을 수 없다. 잡힌 선반은 셀 수 없고, 세는 선반은 잡을 수 없음을 DB가 막는다, WC-403 A)",
  '`LAST_MOVED_AT >= FIRST_STOCKED_AT`',
  '실사 시작: 로케이션 행을 `FOR UPDATE`로 잠근 뒤 그 로케이션의 선반 재고를 `UPDATE … WHERE COUNTING_STOCKTAKE_LINE_ID IS NULL AND PICK_RESERVED_QTY = 0`으로 표시한다. 한 줄이라도 안 되면 모두 되돌리고 409. 선반에 물건을 새로 넣는 일(적치, 보충, 되돌리기)도 로케이션 행을 먼저 잠그고 세는 중인 줄이 없는지 본다',
  '실사가 끝나거나 취소되면 같은 트랜잭션에서 표시를 비운다. 서버가 꺼져도 표시는 남으므로 저절로 풀지 않는다. 창고 책임자가 사유를 적고 푼다(작업 로그). 그 줄의 장부 수량, 시작 일시, 센 수량은 비워 처음부터 다시 센다. 하루를 넘긴 표시는 매일 검증이 알린다 (WC-403 A의 2026-12-25 조건)']
_l['idx'] += ['UK `UK_SCM_LOCATION_STOCK_COUNTING_STOCKTAKE_LINE_ID` (`COUNTING_STOCKTAKE_LINE_ID`, FK)']

# 선반 이동 기록 22 → 24 (WC-401 A, WC-448 A 2026-12-25 12:27)
_m4 = _t4('STOCK_MOVEMENT')
_more(_m4, '근거 작업', [_c('CLAIM_ITEM_ID', '수선 클레임 상품 식별 번호', 'Repair Claim Item Identifier', 'BIGINT', 'Y', 'IX (값 참조, FK 없음), CK (테이블 수준)', '부자재를 쓴 수선 클레임 상품. 운영자재 원장의 같은 칸과 값이 같다. 원장 행, 현재고, 선반 재고, 이 행을 한 트랜잭션에서 고친다 (WC-401 A).'),
 _c('STOCK_TRANSFER_NO', '재고 이동 번호', 'Stock Transfer Number', 'VARCHAR(13)', 'Y', '', 'CK (형식), CK (테이블 수준)', '운영자재를 다른 창고로 보내거나 받은 이동. 운영자재 원장의 같은 칸과 값이 같다. 이동 중 수량은 원장의 보냄 − 받음 − 정리이고 선반에는 없다. 원장 행, 현재고, 선반 재고, 이 행을 한 트랜잭션에서 고치고 하나라도 안 되면 모두 되돌린다 (WC-448 A).')])
_BASIS = ('RECEIPT_LINE_ID', 'RELOCATION_LINE_ID', 'PICKING_LINE_ID', 'STOCKTAKE_LINE_ID', 'DISPOSAL_WORK_LINE_ID', 'SET_WORK_ID', 'CLAIM_ITEM_ID', 'STOCK_TRANSFER_NO')
_IN, _OUT, _INNER = "('RECEIVING', 'INITIAL', 'SET_BREAKDOWN', 'SET_ASSEMBLY')", "('DEPARTURE', 'DISPOSAL', 'PACKAGING_USE', 'REPAIR_MATERIAL_USE', 'SUPPLY_TRANSFER_OUT')", "('PUTAWAY', 'REPLENISHMENT', 'REARRANGEMENT', 'PICK_RETURN', 'PICKING')"
_m4['check'] = [
 '`(FROM_WAREHOUSE_LOCATION_ID IS NOT NULL OR TO_WAREHOUSE_LOCATION_ID IS NOT NULL) AND (FROM_WAREHOUSE_LOCATION_ID IS NULL OR TO_WAREHOUSE_LOCATION_ID IS NULL OR FROM_WAREHOUSE_LOCATION_ID <> TO_WAREHOUSE_LOCATION_ID)` (WC-170 A)',
 '`' + ' + '.join(f'({x} IS NOT NULL)' for x in _BASIS) + " = CASE WHEN STOCK_MOVEMENT_REASON_CD = 'PACKAGING_USE' THEN 0 ELSE 1 END` (근거는 하나, 포장재 차감은 없음, WC-166 B, WC-170 A)",
 "`(STOCK_MOVEMENT_REASON_CD = 'PACKAGING_USE') = (PACKAGING_USAGE_DT IS NOT NULL)` (WC-166 B)",
 "`(STOCK_MOVEMENT_REASON_CD = 'RECEIVING') = (RECEIPT_LINE_ID IS NOT NULL) AND (STOCK_MOVEMENT_REASON_CD IN ('PUTAWAY', 'REPLENISHMENT', 'REARRANGEMENT', 'PICK_RETURN')) = (RELOCATION_LINE_ID IS NOT NULL) AND (STOCK_MOVEMENT_REASON_CD IN ('PICKING', 'DEPARTURE')) = (PICKING_LINE_ID IS NOT NULL) AND (STOCK_MOVEMENT_REASON_CD IN ('STOCKTAKE', 'INITIAL')) = (STOCKTAKE_LINE_ID IS NOT NULL) "
 "AND (STOCK_MOVEMENT_REASON_CD = 'DISPOSAL') = (DISPOSAL_WORK_LINE_ID IS NOT NULL) AND (STOCK_MOVEMENT_REASON_CD IN ('SET_BREAKDOWN', 'SET_ASSEMBLY')) = (SET_WORK_ID IS NOT NULL) AND (STOCK_MOVEMENT_REASON_CD = 'REPAIR_MATERIAL_USE') = (CLAIM_ITEM_ID IS NOT NULL) AND (STOCK_MOVEMENT_REASON_CD IN ('SUPPLY_TRANSFER_OUT', 'SUPPLY_TRANSFER_IN')) = (STOCK_TRANSFER_NO IS NOT NULL)` (사유마다 근거가 정해짐, WC-170 A, WC-401 A, WC-448 A)",
 f"`REVERSED_STOCK_MOVEMENT_ID IS NOT NULL OR ((STOCK_MOVEMENT_REASON_CD NOT IN ('RECEIVING', 'INITIAL', 'SUPPLY_TRANSFER_IN') OR FROM_WAREHOUSE_LOCATION_ID IS NULL) AND (STOCK_MOVEMENT_REASON_CD NOT IN {_OUT} OR TO_WAREHOUSE_LOCATION_ID IS NULL) AND (STOCK_MOVEMENT_REASON_CD NOT IN {_INNER} OR (FROM_WAREHOUSE_LOCATION_ID IS NOT NULL AND TO_WAREHOUSE_LOCATION_ID IS NOT NULL)))` (들어옴, 나감, 창고 안 이동의 방향. 되돌리는 행은 반대)",
 "`STOCK_TRANSFER_NO IS NULL OR (STOCK_TRANSFER_NO REGEXP '^TF[0-9]{6}-[0-9]{4}$' AND (FROM_WAREHOUSE_LOCATION_ID IS NULL) <> (TO_WAREHOUSE_LOCATION_ID IS NULL))` (운영자재 창고 이동은 나가거나 들어오거나 하나, WC-448 A)",
 '되돌리는 행은 원래 행과 로트, 수량, 사유가 같고 두 선반이 서로 바뀐다 (서버 + 매일 검증)']
_m4['idx'] += ['IX `IX_SCM_STOCK_MOVEMENT_CLAIM_ITEM_ID` (`CLAIM_ITEM_ID`)', 'IX `IX_SCM_STOCK_MOVEMENT_STOCK_TRANSFER_NO` (`STOCK_TRANSFER_NO`)']
CODES['STOCK_MOVEMENT_REASON_CD'] = list(CODES['STOCK_MOVEMENT_REASON_CD']) + [('REPAIR_MATERIAL_USE', '수선 사용', 'Repair Material Use', '선반 → 밖. 근거는 수선 클레임 상품 (WC-401 A)', len(CODES['STOCK_MOVEMENT_REASON_CD']) + 1), ('SUPPLY_TRANSFER_OUT', '운영자재 이동 보냄', 'Supply Transfer Out', '선반 → 밖. 근거는 재고 이동 번호 (WC-448 A)', len(CODES['STOCK_MOVEMENT_REASON_CD']) + 2), ('SUPPLY_TRANSFER_IN', '운영자재 이동 받음', 'Supply Transfer In', '밖 → 입고장. 근거는 재고 이동 번호 (WC-448 A)', len(CODES['STOCK_MOVEMENT_REASON_CD']) + 3)]

# 피킹, 피킹 줄: 칸은 그대로, 규칙을 SQL 식으로
_t4('PICKING')['check'] = _work('WORK_STATUS_CD') + [_no('PICKING_NO', 'PK')]
_t4('PICKING_LINE')['check'] = ['`(SHIPMENT_REQUEST_ITEM_ID IS NULL) <> (TRANSFER_INBOUND_PLAN_ID IS NULL)` (WC-160 A, WC-171 A)', '`PICKED_QTY + SHORTAGE_QTY <= INSTRUCTED_QTY` (WC-162 A)',
 '`(PICKED_QTY = 0) = (PICKED_AT IS NULL) AND (PICKED_QTY = 0 OR (PICKED_WAREHOUSE_LOCATION_ID IS NOT NULL AND PICKED_STOCK_LOT_ID IS NOT NULL AND PICKED_BY_ADMIN_USER_ID IS NOT NULL AND ITEM_VERIFICATION_METHOD_CD IS NOT NULL))` (WC-161 A)',
 "`(PICKING_LINE_STATUS_CD = 'SHORTAGE') = (SHORTAGE_QTY >= 1) AND (SHORTAGE_QTY >= 1) = (SHORTAGE_NOTICE_NO IS NOT NULL)` (WC-162 A. 지시보다 적게 꺼낸 나머지는 새 줄로 나눈다)",
 "`(INSTRUCTED_WAREHOUSE_LOCATION_ID IS NULL) = (INSTRUCTED_STOCK_LOT_ID IS NULL) AND (PICKING_LINE_STATUS_CD <> 'WAITING' OR INSTRUCTED_WAREHOUSE_LOCATION_ID IS NOT NULL)` (WC-161 A)",
 "`(PICKING_LINE_STATUS_CD = 'DEPARTED') = (DEPARTED_AT IS NOT NULL) AND (DEPARTED_AT IS NULL OR PICKED_QTY >= 1)` (WC-179 A)", '`(SORTED_AT IS NULL) = (SORTED_BY_ADMIN_USER_ID IS NULL)` (WC-159 A)',
 '피킹 지시: 선반 재고를 `UPDATE … WHERE COUNTING_STOCKTAKE_LINE_ID IS NULL AND ON_HAND_QTY - PICK_RESERVED_QTY >= 지시 수량`으로 잡는다. 0행이면 다음 선반 (WC-403 A)']

# 포장 확인 기록 15 → 23 (WC-404 A 6칸, WC-442 A 2칸)
_v = _t4('PACK_VERIFICATION')
_more(_v, '확인', [_c('VERIFICATION_RESULT_CD', '포장 확인 결과 코드', 'Pack Verification Result Code', 'VARCHAR(30)', 'N', 'CK (값 목록), CK (테이블 수준)', '통과와 경고 승인만 출발할 수 있다. 수량이 다르면 경고로 넘길 수 없고 다시 담거나 결품으로 처리한다 (WC-404 A).'),
  _c('EXPECTED_ITEM_QTY', '담아야 할 상품 수량', 'Expected Item Quantity', 'INT', 'N', 'CK (1 이상)', '그때의 운송장 상품 수량 사본 (WC-404 A).'),
  _c('VERIFIED_ITEM_QTY', '확인한 상품 수량', 'Verified Item Quantity', 'INT', 'N', 'CK (0 이상)', '스캔과 수기를 더한 수 (WC-404 A).'),
  _c('REVERIFICATION_REASON_CN', '다시 확인한 사유', 'Reverification Reason', 'VARCHAR(167)', 'Y', _yes, '두 번째 확인부터 필수 (WC-404 A).')])
_more(_v, '무게', [_c('WEIGHT_TOLERANCE_GRAM_VAL', '적용 무게 허용 차이 (그램)', 'Applied Weight Tolerance in Grams', 'INT', 'Y', 'CK (0 이상), CK (테이블 수준)', '확인할 때의 정책값으로 계산한 허용 차이. 예상 무게와 함께 채운다 (WC-404 A).')])
_more(_v, '경고 승인', [_c('OVERRIDE_REASON_CN', '경고를 넘긴 사유', 'Override Reason', 'VARCHAR(167)', 'Y', _yes, '경고 승인이면 필수 (WC-404 A).'),
  _c('OVERRIDE_APPROVED_BY_ADMIN_USER_ID', '경고 승인 관리자 식별 번호', 'Override Approved By Administrator Identifier', 'BIGINT', 'Y', 'FK → `SYS_ADMIN_USER`, CK (테이블 수준)', '창고 책임자. 확인한 사람이 아니어야 한다 (WC-442 A).'),
  _c('OVERRIDE_APPROVED_AT', '경고 승인 일시', 'Override Approved At', 'DATETIME(6)', 'Y', _yes, '무게 다름인 행을 조건부 UPDATE로 경고 승인으로 바꾼 시각 (WC-442 A).')])
_v['check'] = ["`(VERIFICATION_RESULT_CD = 'QTY_MISMATCH') = (VERIFIED_ITEM_QTY <> EXPECTED_ITEM_QTY)` (수량이 다르면 통과도 경고 승인도 안 됨, WC-404 A)",
 '`(WEIGHT_TOLERANCE_GRAM_VAL IS NULL) = (EXPECTED_WEIGHT_GRAM_VAL IS NULL)`',
 "`VERIFICATION_RESULT_CD <> 'PASSED' OR MEASURED_WEIGHT_GRAM_VAL IS NULL OR EXPECTED_WEIGHT_GRAM_VAL IS NULL OR ABS(MEASURED_WEIGHT_GRAM_VAL - EXPECTED_WEIGHT_GRAM_VAL) <= WEIGHT_TOLERANCE_GRAM_VAL` (허용을 넘으면 통과가 될 수 없음, WC-404 A)",
 "`VERIFICATION_RESULT_CD NOT IN ('WEIGHT_MISMATCH', 'PASSED_WITH_WARNING') OR (MEASURED_WEIGHT_GRAM_VAL IS NOT NULL AND EXPECTED_WEIGHT_GRAM_VAL IS NOT NULL AND ABS(MEASURED_WEIGHT_GRAM_VAL - EXPECTED_WEIGHT_GRAM_VAL) > WEIGHT_TOLERANCE_GRAM_VAL)` (WC-404 A)",
 "`(VERIFICATION_RESULT_CD = 'PASSED_WITH_WARNING') = (OVERRIDE_APPROVED_AT IS NOT NULL) AND (OVERRIDE_APPROVED_AT IS NULL) = (OVERRIDE_APPROVED_BY_ADMIN_USER_ID IS NULL) AND (OVERRIDE_APPROVED_AT IS NULL) = (OVERRIDE_REASON_CN IS NULL)` (승인자, 일시, 사유는 함께, WC-442 A)",
 '`OVERRIDE_APPROVED_BY_ADMIN_USER_ID IS NULL OR OVERRIDE_APPROVED_BY_ADMIN_USER_ID <> VERIFIED_BY_ADMIN_USER_ID` (자기 승인 금지, WC-442 A)',
 '`PACK_VERIFICATION_SN = 1 OR REVERIFICATION_REASON_CN IS NOT NULL` (WC-404 A)']
_v['idx'] += ['IX `IX_SCM_PACK_VERIFICATION_OVERRIDE_APPROVED_BY` (`OVERRIDE_APPROVED_BY_ADMIN_USER_ID`, FK)']
CODES['VERIFICATION_RESULT_CD'] = _v4(('PASSED', '통과', 'Passed', ''), ('QTY_MISMATCH', '수량 다름', 'Quantity Mismatch', '출발할 수 없음'), ('WEIGHT_MISMATCH', '무게 다름', 'Weight Mismatch', '승인하거나 다시 확인할 때까지 출발할 수 없음'), ('PASSED_WITH_WARNING', '경고 승인', 'Passed with Warning', '무게가 다르지만 다른 관리자가 승인'))

# 선반 이동 작업, 실사
_t4('RELOCATION')['check'] = _work('WORK_STATUS_CD') + [_no('RELOCATION_NO', 'MV')] + [x for x in _t4('RELOCATION')['check'] if x.startswith('여러 행')]
_t4('RELOCATION_LINE')['check'] = ['`MOVED_QTY <= INSTRUCTED_QTY AND (MOVED_QTY = 0) = (MOVED_AT IS NULL) AND (MOVED_QTY = 0 OR (TO_WAREHOUSE_LOCATION_ID IS NOT NULL AND MOVED_BY_ADMIN_USER_ID IS NOT NULL AND ITEM_VERIFICATION_METHOD_CD IS NOT NULL))` (WC-149 A)',
 '`TO_WAREHOUSE_LOCATION_ID IS NULL OR TO_WAREHOUSE_LOCATION_ID <> FROM_WAREHOUSE_LOCATION_ID`', '나온 선반과 들어갈 선반 가운데 하나라도 세는 중이면 옮기지 않는다. 두 로케이션 행을 번호 순으로 잠그고 본다 (WC-403 A)']
_t4('STOCKTAKE')['check'] = _work('STOCKTAKE_STATUS_CD') + [_no('STOCKTAKE_NO', 'ST'), "`STOCKTAKE_STATUS_CD <> 'COMPLETED' OR CONFIRMED_BY_ADMIN_USER_ID IS NOT NULL` (WC-189 A)"]
_t4('STOCKTAKE_LINE')['check'] = ['`COUNT_STARTED_AT IS NOT NULL OR (BOOK_QTY IS NULL AND FIRST_COUNTED_QTY IS NULL)` (WC-176 A)',
 '`(FIRST_COUNTED_QTY IS NULL) = (FIRST_COUNTED_AT IS NULL) AND (FIRST_COUNTED_QTY IS NULL) = (FIRST_COUNTED_BY_ADMIN_USER_ID IS NULL) AND (SECOND_COUNTED_QTY IS NULL) = (SECOND_COUNTED_AT IS NULL) AND (SECOND_COUNTED_QTY IS NULL) = (SECOND_COUNTED_BY_ADMIN_USER_ID IS NULL)` (WC-177 A)',
 '`SECOND_COUNTED_QTY IS NULL OR (FIRST_COUNTED_QTY IS NOT NULL AND SECOND_COUNTED_BY_ADMIN_USER_ID <> FIRST_COUNTED_BY_ADMIN_USER_ID)` (WC-177 A)',
 '`(CONFIRMED_QTY IS NULL) = (LINE_CONFIRMED_AT IS NULL) AND (CONFIRMED_QTY IS NULL OR (FIRST_COUNTED_QTY IS NOT NULL AND CONFIRMED_QTY = COALESCE(SECOND_COUNTED_QTY, FIRST_COUNTED_QTY) AND (BOOK_QTY IS NULL OR FIRST_COUNTED_QTY = BOOK_QTY OR SECOND_COUNTED_QTY IS NOT NULL)))` (WC-177 A)',
 '전환 실사가 아닌데 장부 수량이 비어 있으면 서버와 매일 검증이 막는다 (WC-188 A)']

# 세트 가공 작업과 기준 (WC-404 A)
_w = _t4('SET_WORK')
_P4.edit(_w, 'SET_QTY', cons='CK (0 이상), CK (테이블 수준)', add='정정 작업이면 바른 최종 수량이고 0일 수 있다. 원래 작업의 되돌림은 재고 원장의 정정 행이 맡는다.')
_w['check'] = _work('WORK_STATUS_CD') + [_no('SET_WORK_NO', 'SW'), "`WORK_STATUS_CD <> 'COMPLETED' OR CHECK_RESULT_JSON IS NOT NULL` (WC-183 A)", '`SET_QTY >= 1 OR ORIGINAL_SET_WORK_ID IS NOT NULL` (전부 되돌리는 정정만 0, WC-143 A)']
_P4.swap(_w, 'idx', 'IX `IX_SCM_SET_WORK_ORIGINAL', 'UK `UK_SCM_SET_WORK_ORIGINAL_SET_WORK_ID` (`ORIGINAL_SET_WORK_ID`, FK) (한 작업은 한 번만 정정. 다시 고치려면 마지막 정정을 가리킨다, WC-143 A)')
_s = _t4('SET_WORK_STANDARD')
_more(_s, '적용', [_c('CHANGE_REASON_CN', '기준 변경 사유', 'Standard Change Reason', 'VARCHAR(334)', 'N', '', '새 버전을 만든 까닭 (WC-404 A).'),
  _c('APPROVED_BY_ADMIN_USER_ID', '승인 관리자 식별 번호', 'Approved By Administrator Identifier', 'BIGINT', 'Y', 'FK → `SYS_ADMIN_USER`, CK (테이블 수준)', '창고 책임자. 만든 사람과 다른지는 서버가 본다 (WC-404 A).'),
  _c('APPROVED_AT', '승인 일시', 'Approved At', 'DATETIME(6)', 'Y', _yes, '비어 있으면 작업에 쓰지 못한다 (WC-404 A).')])
_s['check'] += ['`(APPROVED_BY_ADMIN_USER_ID IS NULL) = (APPROVED_AT IS NULL) AND (APPLY_END_AT IS NULL OR APPROVED_AT IS NOT NULL)` (WC-404 A)']
_P4.swap(_s, 'idx', 'UK 함수 인덱스: `UK_SCM_SET_WORK_STANDARD_CURRENT`', 'UK 함수 인덱스: `UK_SCM_SET_WORK_STANDARD_CURRENT` `((CASE WHEN APPLY_END_AT IS NULL AND APPROVED_AT IS NOT NULL THEN COALESCE(STYLE_ID, 0) END))` (지금 쓰는 버전은 대상마다 하나. 승인 전 새 버전은 지금 버전과 함께 있을 수 있다, WC-184 A, WC-404 A)')
_s['idx'] += ['IX `IX_SCM_SET_WORK_STANDARD_APPROVED_BY` (`APPROVED_BY_ADMIN_USER_ID`, FK)']

# 입고 작업: 운송장마다 하나 (WC-402 A). 처분 작업: 정정은 한 번 (WC-405 A)
_r = _t4('RECEIPT')
_P4.swap(_r, 'idx', 'IX `IX_SCM_RECEIPT_PICKUP_WAYBILL_ID`', 'IX `IX_SCM_RECEIPT_PICKUP_WAYBILL_ID` (`PICKUP_WAYBILL_ID`, FK)')
_r['idx'] += ["UK 함수 인덱스: `UK_SCM_RECEIPT_PICKUP_WAYBILL_ACTIVE` `((CASE WHEN ORIGINAL_RECEIPT_ID IS NULL AND WORK_STATUS_CD <> 'CANCELED' THEN PICKUP_WAYBILL_ID END))` (회수 운송장마다 입고 작업 하나. 취소와 정정은 뺌, WC-402 A)",
 "UK 함수 인덱스: `UK_SCM_RECEIPT_RETURNED_WAYBILL_ACTIVE` `((CASE WHEN ORIGINAL_RECEIPT_ID IS NULL AND WORK_STATUS_CD <> 'CANCELED' THEN RETURNED_SHIPMENT_WAYBILL_ID END))` (반송된 출고 운송장도 같음, WC-402 A)"]
_P4.swap(_DW, 'idx', 'IX `IX_SCM_DISPOSAL_WORK_ORIGINAL', 'UK `UK_SCM_DISPOSAL_WORK_ORIGINAL_DISPOSAL_WORK_ID` (`ORIGINAL_DISPOSAL_WORK_ID`, FK) (한 작업은 한 번만 정정, WC-405 A)')
_DW['check'] += ['매각 정정 작업의 매각 금액 3칸은 바른 최종 금액이고 0일 수 있다. 완료한 원래 작업은 고치지 않는다. 정산의 손실·조정 원장이 원래 줄을 되돌리는 줄과 새 줄을 넣는다. 세금계산서 칸에는 수정세금계산서 번호를 적는다 (WC-405 A)']
for _n, _b in (('ZONE', 'WC-404 A'), ('LOCATION_STOCK', 'WC-403 A'), ('STOCK_MOVEMENT', 'WC-401 A, WC-448 A'), ('PACK_VERIFICATION', 'WC-404 A, WC-442 A'), ('SET_WORK_STANDARD', 'WC-404 A'), ('RECEIPT', 'WC-402 A'), ('DISPOSAL_WORK', 'WC-405 A')): _t4(_n)['basis'] += ', ' + _b
P4_COUNT5 = {'SCM_ZONE': 22, 'SCM_LOCATION_STOCK': 21, 'SCM_STOCK_MOVEMENT': 24, 'SCM_PICKING': 24, 'SCM_PICKING_LINE': 31, 'SCM_PACK_VERIFICATION': 23, 'SCM_RELOCATION': 21, 'SCM_RELOCATION_LINE': 20, 'SCM_STOCKTAKE': 24, 'SCM_STOCKTAKE_LINE': 21, 'SCM_SET_WORK': 28, 'SCM_SET_WORK_STANDARD': 22}
for _n, _k in P4_COUNT5.items(): assert _P4.count(_B4[_n]) == _k, (_n, _P4.count(_B4[_n]), _k)
