# 재고 2차 7개 (IC-550 A, IC-551 A, IC-552 A, IC-553 A, IC-554 A, IC-555 A, 2026-12-25). data.py 끝에서 이 파일을 실행한다 (15번).
# 원문은 docs/db/2차재설계/초안_재고.md. 새 칸과 바꾼 이름은 NS-122 A(2026-12-25 11:01)로 확정.
# CHECK·인덱스 SQL은 `python3 tools/pdfgen/util/p2_sql.py inv`가 ddl/next/sql_inv.py로 옮긴다.
import re as _re
_BY2 = {t['t']: t for t in T}
P2_SQL = {}    # {(테이블, 'ck'|'ix', 문장): [SQL 항목]}
P2_COUNT = {}  # 컬럼 수 (공통 포함)

# 1차에서 이미 정한 이름을 따른다 (NS-122 A)
_REN = {
    'INV_STOCK_HOLD': {'CS_INQUIRY_ID': 'SOURCE_INQUIRY_ID', 'LAST_REVIEWED_ADMIN_USER_ID': 'LAST_REVIEWED_BY_ADMIN_USER_ID'},
    'INV_SAFETY_STOCK_HIST': {'STOCK_GRADE_EVAL_YM_AT_CHANGE': 'STOCK_GRADE_EVALUATION_YM_AT_CHANGE'},
    'INV_STOCK_SNAPSHOT': {f'MTD_{x}_QTY': f'MONTH_TO_DATE_{x}_QTY' for x in ('INBOUND', 'OUTBOUND', 'DISPOSAL', 'ADJUST', 'TRANSFER_NET', 'SET_CONVERSION_NET')},
    'INV_MONTHLY_CLOSING': {f'{x}_ADMIN_USER_ID': f'{x}_BY_ADMIN_USER_ID' for x in ('PRE_CLOSED', 'CLOSED', 'FINALIZED', 'CLOSING_REVISION_REQUESTED', 'CLOSING_REVISION_APPROVED')},
    'INV_FREEBIE_STOCK': {'LOCATION_ID': 'WAREHOUSE_LOCATION_ID', 'ISSUE_STOP_REASON_DESC': 'ISSUE_STOP_REASON_CN'},
    'INV_FREEBIE_LEDGER': {'REQUESTED_ADMIN_USER_ID': 'REQUESTED_BY_ADMIN_USER_ID', 'APPROVED_ADMIN_USER_ID': 'APPROVED_BY_ADMIN_USER_ID'},
}
def _rn(x, rx, m):
    if isinstance(x, str): return rx.sub(lambda k: m[k[1]], x)
    if isinstance(x, (list, tuple)): return type(x)(_rn(y, rx, m) for y in x)
    return x
for _t, _m in _REN.items():
    _rx = _re.compile(r'(?<![A-Z_])(' + '|'.join(sorted(_m, key=len, reverse=True)) + r')(?![A-Z0-9_])')
    for _k in list(_BY2[_t]):
        if _k != 't': _BY2[_t][_k] = _rn(_BY2[_t][_k], _rx, _m)
PHASE_COL = {(t, _REN.get(t, {}).get(c, c)): v for (t, c), v in PHASE_COL.items()}
UNCONFIRMED_COLS = {(t, _REN.get(t, {}).get(c, c)) for t, c in UNCONFIRMED_COLS}

def _mod(tn, n, basis, add=(), drop=(), alter=None, desc=None, check=(), idx=(), end=''):
    t = _BY2[tn]
    for name in drop:
        for g, cs in t['cols']: cs[:] = [c for c in cs if c[0] != name]
    t['cols'] = [(g, cs) for g, cs in t['cols'] if cs]
    for after, col in add:
        g = next(cs for _, cs in t['cols'] if any(c[0] == after for c in cs)); g.insert([c[0] for c in g].index(after) + 1, col)
    for name, f in (alter or {}).items():
        g = next(cs for _, cs in t['cols'] if any(c[0] == name for c in cs)); i = [c[0] for c in g].index(name); g[i] = f(g[i])
    for name, extra in (desc or {}).items():
        g = next(cs for _, cs in t['cols'] if any(c[0] == name for c in cs)); i = [c[0] for c in g].index(name); g[i] = g[i][:7] + ((g[i][7] + ' ' + extra).strip(),)
    t['desc'] += end; t['basis'] += ', ' + basis
    for k, key, rows in (('ck', 'check', check), ('ix', 'idx', idx)):
        t[key] = [s for s, _ in rows]
        for s, x in rows: assert (tn, k, s) not in P2_SQL, s; P2_SQL[tn, k, s] = x
    got = sum(len(cs) for _, cs in t['cols']) + 6
    assert got == n, (tn, got, n); P2_COUNT[tn] = n

def _ck(tn, n, s, e): return (s, [('CK', f'CK_{tn}_{n}', e)])
def _ix(tn, n, cols, s='', uk=False): k = 'UK' if uk else 'IX'; return (f'{k} `{k}_{tn}_{n}` ({cols}){" " + s if s else ""}', [(k, f'{k}_{tn}_{n}', cols)])
def _app(s, *k): return (s, [(x, s) for x in (k or ('APP', 'BATCH'))])
def _case(col, *rows, other='TRUE'): return '(CASE ' + ' '.join('WHEN ' + (f"{col} = '{v}'" if isinstance(v, str) else f"{col} IN (" + ', '.join(f"'{x}'" for x in v) + ')') + f' THEN {e}' for v, e in rows) + f' ELSE {other} END) IS TRUE'
def _null(*c): return ' AND '.join(f'{x} IS NULL' for x in c)
def _set(*c): return ' AND '.join(f'{x} IS NOT NULL' for x in c)
def _cons(new): return lambda c: c[:6] + (new,) + c[7:]

# ---------------------------------------------------------------- 1. 보류 건 34 (그대로)
X = 'INV_STOCK_HOLD'; _D = ['SOURCE_INQUIRY_ID', 'RECEIPT_INSPECTION_ID', 'CLAIM_ITEM_ID', 'STOCK_LOT_ID']
def _only(c): return ' AND '.join(f'{x} IS {"NOT " if x == c else ""}NULL' for x in _D)
_mod(X, 34, 'NS-122 A', check=[
    _ck(X, 'STATUS', '진행 ⇔ 남은 보류 수량 > 0이고 종결 일시 NULL. 종결 ⇔ 남은 보류 수량 0이고 종결 일시 NOT NULL (IC-296 A)', "(HOLD_STATUS_CD = 'OPEN') = (HOLD_QTY - RELEASED_NORMAL_QTY - DEFECT_TRANSFERRED_QTY > 0) AND (HOLD_STATUS_CD = 'CLOSED') = (CLOSED_AT IS NOT NULL)"),
    _ck(X, 'CLOSED_AT', '종결 일시 >= 보류 시작 일시 (NULL이면 통과, IC-296 A)', 'CLOSED_AT >= HOLD_STARTED_AT'),
    _ck(X, 'EXPECTED_RELEASE_DT', '해제 예정일과 최초 해제 예정일은 보류를 시작한 날보다 이를 수 없음 (각각 NULL이면 통과)', '(EXPECTED_RELEASE_DT IS NULL OR EXPECTED_RELEASE_DT >= DATE(HOLD_STARTED_AT)) AND (INITIAL_EXPECTED_RELEASE_DT IS NULL OR INITIAL_EXPECTED_RELEASE_DT >= DATE(HOLD_STARTED_AT))'),
    _ck(X, 'ORIGIN_DOCUMENT', '발생 경로와 보류 계기 문서 (IC-300 A, IC-523 A, IC-534 A): 입고 검수면 `RECEIPT_INSPECTION_ID`만, 반품 검수면 `CLAIM_ITEM_ID`만, 로트 출고 중지면 `STOCK_LOT_ID`만 NOT NULL. 고객 불만이면 `SOURCE_INQUIRY_ID` 말고는 모두 NULL. 나머지 경로는 넷 다 NULL',
        _case('HOLD_ORIGIN_TYPE_CD', ('RECEIPT_INSPECTION', _only('RECEIPT_INSPECTION_ID')), ('RETURN_INSPECTION', _only('CLAIM_ITEM_ID')), ('LOT_SHIPMENT_STOP', _only('STOCK_LOT_ID')), ('CUSTOMER_COMPLAINT', _null(*_D[1:])), other=_null(*_D))),
    _app('고객 불만이면 `SOURCE_INQUIRY_ID`는 3차부터 필수. 문의를 파기하면 NULL이 되므로 CHECK에 두지 않음 (IC-523 A, 차수-12 A)', 'APP'),
    _ck(X, 'OWNER', '담당 관리자와 배정 일시는 함께 있거나 함께 NULL (IC-304 A)', '(OWNER_ADMIN_USER_ID IS NULL) = (OWNER_ASSIGNED_AT IS NULL)'),
    _ck(X, 'LAST_REVIEWED', '마지막 검토 일시와 검토 관리자는 함께 있거나 함께 NULL (IC-306 B)', '(LAST_REVIEWED_AT IS NULL) = (LAST_REVIEWED_BY_ADMIN_USER_ID IS NULL)'),
    _app('현재고의 보류 수량 = 진행 중 보류 건의 남은 수량 합계 (내부 대사 ⑤). 건마다 원장의 설정·해제·불량 전환 합계와도 같다 (IC-298 B)', 'BATCH')],
  idx=[_ix(X, 'STOCK_ID', 'STOCK_ID', '(FK, 현재고의 진행 중 보류 건과 내부 대사 ⑤)'), _ix(X, 'STOCK_HOLD_ID_STOCK_ID', 'STOCK_HOLD_ID, STOCK_ID', '(원장 복합 FK의 대상, IC-297 A)', True),
       _ix(X, 'STATUS_EXPECTED_RELEASE_DT', 'HOLD_STATUS_CD, EXPECTED_RELEASE_DT', '(오래된 보류 감시, IC-56 A)'), _ix(X, 'STATUS_NEXT_REVIEW_AT', 'HOLD_STATUS_CD, NEXT_REVIEW_AT', '(검토 대기열, IC-305 A)')]
      + [_ix(X, c, c, w) for c, w in zip(_D, ('(FK, 문의 파기 때 비울 행 찾기, IC-523 A)', '(값 참조, IC-300 A)', '(값 참조, IC-300 A)', '(값 참조, IC-534 A)'))]
      + [_ix(X, 'OWNER_ADMIN_USER_ID', 'OWNER_ADMIN_USER_ID', '(FK)'), _ix(X, 'LAST_REVIEWED_BY_ADMIN_USER_ID', 'LAST_REVIEWED_BY_ADMIN_USER_ID', '(FK)')],
  alter={'REMAINING_HOLD_QTY': _cons('생성 컬럼 (VIRTUAL), CK (>= 0)'), 'HOLD_QTY': _cons('CK (>= 1)'), 'NEXT_REVIEW_AT': _cons(''), 'STOCK_HOLD_ID': _cons('PK'), 'STOCK_ID': _cons('FK → `INV_STOCK`'),
         'SOURCE_INQUIRY_ID': _cons('FK → `CLM_INQUIRY`'), 'ROW_VER': _cons('CK (>= 0)'), **{c: _cons('FK 없음') for c in _D[1:]}})

# ---------------------------------------------------------------- 2. 안전 재고 변경 이력 41 → 40 (IC-552 A)
X = 'INV_SAFETY_STOCK_HIST'; R1 = 'SAFETY_STOCK_CHANGE_REASON_CD'; A1 = 'ADMIN_CHANGE_REASON_CD'; _AV = '(NORMAL_QTY_AT_CHANGE - RESERVED_QTY_AT_CHANGE - ALLOCATED_QTY_AT_CHANGE)'
_ADM3 = "('ADMIN_EDIT', 'DEFAULT_RESTORE', 'OPERATION_REVERT')"
_mod(X, 40, 'IC-552 A, NS-122 A', drop=['AVAILABLE_QTY_AT_CHANGE'],
  desc={'NORMAL_QTY_AT_CHANGE': '변경 시점 판매 가능 수량은 저장하지 않고 정상 − 예약 − 할당으로 계산한다 (IC-552 A).'},
  check=[
    _ck(X, 'BEFORE_VALUES', '신규 행 기본값 ⇔ 이전 안전 재고와 이전 수동 지정 여부가 NULL. 신규 행이면 이전 종료일도 NULL (IC-130 A)', f"({R1} = 'NEW_ROW_DEFAULT') = (BEFORE_SAFETY_STOCK_QTY IS NULL) AND ({R1} = 'NEW_ROW_DEFAULT') = (BEFORE_MANUAL_YN IS NULL) AND ({R1} <> 'NEW_ROW_DEFAULT' OR BEFORE_MANUAL_END_DT IS NULL)"),
    _ck(X, 'NEW_ROW', '신규 행 기본값이면 정상·예약·할당 0, 변경 전 품절 시작 일시 NULL, 새 수동 지정 여부 N (IC-131 A, IC-410 A, IC-411 B, IC-125 A)', f"{R1} <> 'NEW_ROW_DEFAULT' OR (NORMAL_QTY_AT_CHANGE = 0 AND RESERVED_QTY_AT_CHANGE = 0 AND ALLOCATED_QTY_AT_CHANGE = 0 AND BEFORE_SOLD_OUT_AT IS NULL AND AFTER_MANUAL_YN = 'N')"),
    _ck(X, 'AVAILABLE', '정상 − 예약 − 할당 >= 0 (IC-410 A, IC-552 A)', f'{_AV} >= 0'),
    _ck(X, 'AUTO_REASON', '등급 기본값·계산값·등급 없음 기본값이면 이전·새 수동 지정 여부가 모두 N이고 행위자는 BATCH. 등급 기본값과 계산값은 적용 등급 NOT NULL, 등급 없음은 NULL. 기본값 변경 적용이면 이전·새 수동 지정 여부가 모두 N (IC-138 B, IC-77 B, IC-460 A, IC-128 A)',
        _case(R1, (('GRADE_DEFAULT', 'CALCULATED_SAFETY_STOCK'), "BEFORE_MANUAL_YN = 'N' AND AFTER_MANUAL_YN = 'N' AND APPLIED_STOCK_GRADE_CD IS NOT NULL AND CREATED_BY_TYPE_CD = 'BATCH'"),
              ('NO_GRADE_DEFAULT', "BEFORE_MANUAL_YN = 'N' AND AFTER_MANUAL_YN = 'N' AND APPLIED_STOCK_GRADE_CD IS NULL AND CREATED_BY_TYPE_CD = 'BATCH'"), ('POLICY_DEFAULT_CHANGE', "BEFORE_MANUAL_YN = 'N' AND AFTER_MANUAL_YN = 'N'"))),
    _ck(X, 'ADMIN_REASON', '관리자 수정이면 새 수동 지정 여부 Y와 메모 NOT NULL. 기본값 복귀이면 이전 Y, 새 N, 행위자 ADMIN. 작업 원복이면 메모 NOT NULL과 행위자 ADMIN (IC-134 A, IC-138 B)',
        _case(R1, ('ADMIN_EDIT', "AFTER_MANUAL_YN = 'Y' AND CHANGE_NOTE_CN IS NOT NULL"), ('DEFAULT_RESTORE', "BEFORE_MANUAL_YN = 'Y' AND AFTER_MANUAL_YN = 'N' AND CREATED_BY_TYPE_CD = 'ADMIN'"), ('OPERATION_REVERT', "CHANGE_NOTE_CN IS NOT NULL AND CREATED_BY_TYPE_CD = 'ADMIN'"))),
    _ck(X, 'MANUAL_EXPIRED', '수동 지정 만료 복귀이면 행위자 BATCH, 이전 Y, 새 N, 이전 종료일이 만든 날보다 앞 (IC-134 A)', f"({R1} <> 'MANUAL_EXPIRED' OR (CREATED_BY_TYPE_CD = 'BATCH' AND BEFORE_MANUAL_YN = 'Y' AND AFTER_MANUAL_YN = 'N' AND BEFORE_MANUAL_END_DT IS NOT NULL AND BEFORE_MANUAL_END_DT < DATE(CREATED_AT)))"),
    _ck(X, 'REVERTED_OPERATION', '작업 원복 ⇔ 원복 대상 작업 키 NOT NULL (IC-133 A)', f"({R1} = 'OPERATION_REVERT') = (REVERTED_OPERATION_KEY_VAL IS NOT NULL)"),
    _ck(X, 'ADMIN_CHANGE_REASON', '관리자 수정·작업 원복·기본값 복귀 ⇔ 관리자 변경 사유 NOT NULL. 사유가 기타이면 메모 NOT NULL (IC-136 B, IC-146 A, IC-149 A)', f"({R1} IN {_ADM3}) = ({A1} IS NOT NULL) AND ({A1} IS NULL OR {A1} <> 'OTHER' OR CHANGE_NOTE_CN IS NOT NULL)"),
    _ck(X, 'AFTER_MANUAL_END_DT', '새 종료일은 만든 날보다 이를 수 없음 (오늘은 허용, IC-135 A)', 'AFTER_MANUAL_END_DT IS NULL OR AFTER_MANUAL_END_DT >= DATE(CREATED_AT)'),
    _ck(X, 'MANUAL_END', '수동 지정이 N이면 종료일 NULL (이전 값과 새 값 각각, IC-130 A)', "(AFTER_MANUAL_END_DT IS NULL OR AFTER_MANUAL_YN = 'Y') AND (BEFORE_MANUAL_END_DT IS NULL OR (BEFORE_MANUAL_YN IS NOT NULL AND BEFORE_MANUAL_YN = 'Y'))"),
    _ck(X, 'CHANGED', '안전 재고, 수동 지정 여부, 종료일이 모두 그대로인 행은 막음. 신규 행과 단계 오픈 예정만 바꾼 관리자 수정은 통과 (IC-125 A, IC-130 A, IC-417 A)',
        f"BEFORE_SAFETY_STOCK_QTY IS NULL OR BEFORE_SAFETY_STOCK_QTY <> AFTER_SAFETY_STOCK_QTY OR BEFORE_MANUAL_YN <> AFTER_MANUAL_YN OR NOT (BEFORE_MANUAL_END_DT <=> AFTER_MANUAL_END_DT) OR ({R1} = 'ADMIN_EDIT' AND {A1} <=> 'STAGED_RELEASE' AND PLANNED_RELEASE_AT IS NOT NULL)"),
    _ck(X, 'USAGE_WINDOW', '안전 재고 사용량 집계 세 칸은 모두 있거나 모두 NULL이고 시작 < 끝. 고객 대응 확보분 조정이면 필수 (IC-414 A)',
        f"((SAFETY_USAGE_WINDOW_START_AT IS NULL) = (SAFETY_USAGE_WINDOW_END_AT IS NULL)) AND ((SAFETY_USAGE_WINDOW_START_AT IS NULL) = (SAFETY_STOCK_USED_QTY_IN_WINDOW IS NULL)) AND (SAFETY_USAGE_WINDOW_START_AT IS NULL OR SAFETY_USAGE_WINDOW_START_AT < SAFETY_USAGE_WINDOW_END_AT) AND ({A1} IS NULL OR {A1} <> 'CS_RESERVE_ADJUSTMENT' OR SAFETY_USAGE_WINDOW_START_AT IS NOT NULL)"),
    _ck(X, 'RELATED_INBOUND_PLAN', '관련 입고 예정 세 칸은 모두 있거나 모두 NULL이고, 있으면 관리자 변경 사유가 입고 차질 대비 (IC-415 A)',
        f"((RELATED_INBOUND_PLAN_ID IS NULL) = (INBOUND_PLANNED_DT_AT_CHANGE IS NULL)) AND ((RELATED_INBOUND_PLAN_ID IS NULL) = (INBOUND_UNRECEIVED_QTY_AT_CHANGE IS NULL)) AND (RELATED_INBOUND_PLAN_ID IS NULL OR {A1} <=> 'REPLENISHMENT_DISRUPTION')"),
    _ck(X, 'PLANNED_RELEASE', '단계 오픈 해제 예정 일시와 수량은 함께 있거나 함께 NULL이고, 있으면 관리자 변경 사유가 단계 오픈 물량 (IC-417 A)', f"((PLANNED_RELEASE_AT IS NULL) = (PLANNED_RELEASE_QTY IS NULL)) AND (PLANNED_RELEASE_AT IS NULL OR {A1} <=> 'STAGED_RELEASE')"),
    _ck(X, 'RELATED_STOCK_EXCEPTION', '재고 불일치 대비 ⇔ 관련 재고 예외 NOT NULL (IC-418 A)', f"({A1} <=> 'STOCK_DISCREPANCY_BUFFER') = (RELATED_STOCK_EXCEPTION_ID IS NOT NULL)"),
    _ck(X, 'RELATED_EXHIBITION', '관련 기획전은 기획전 대비 행에만 (IC-512 A)', f"RELATED_EXHIBITION_ID IS NULL OR {A1} <=> 'PROMOTION_PREP'"),
    _ck(X, 'CHANNEL', '관리자 수정·기본값 복귀·작업 원복 ⇔ 변경 경로 NOT NULL. 파일 업로드 일괄 ⇔ 원본 행 번호 NOT NULL (IC-419 A)', f"({R1} IN {_ADM3}) = (SAFETY_STOCK_CHANGE_CHANNEL_CD IS NOT NULL) AND (SAFETY_STOCK_CHANGE_CHANNEL_CD <=> 'BULK_FILE') = (BULK_SOURCE_ROW_NO IS NOT NULL)"),
    _ck(X, 'POLICY_DEFAULT', '관리자 수정과 수동 지정 Y로 되돌린 작업 원복이 아니면 새 안전 재고 = 그때의 정책 기본값. 계산값 적용은 계산한 값을 정책 기본값 칸에 넣는다 (IC-127 B, IC-133 A, IC-460 A)', f"{R1} = 'ADMIN_EDIT' OR ({R1} = 'OPERATION_REVERT' AND AFTER_MANUAL_YN = 'Y') OR POLICY_DEFAULT_SAFETY_STOCK_QTY = AFTER_SAFETY_STOCK_QTY"),
    _ck(X, 'BEFORE_STOCK_GRADE', '이전 재고 등급은 등급 기본값·등급 없음 기본값·계산값 적용 행에만 (IC-126 C, IC-460 A)', f"BEFORE_STOCK_GRADE_CD IS NULL OR {R1} IN ('GRADE_DEFAULT', 'NO_GRADE_DEFAULT', 'CALCULATED_SAFETY_STOCK')")],
  idx=[_ix(X, 'STOCK_ID_CHANGE_OPERATION_KEY_VAL', 'STOCK_ID, CHANGE_OPERATION_KEY_VAL', '(같은 작업의 재요청 막기, IC-288 B)', True), _ix(X, 'STOCK_ID_CREATED_AT', 'STOCK_ID, CREATED_AT', '(현재고별 변경 경위)'),
       _ix(X, 'RELATED_INBOUND_PLAN_ID', 'RELATED_INBOUND_PLAN_ID', '(FK, IC-415 A)'), _ix(X, 'RELATED_STOCK_EXCEPTION_ID', 'RELATED_STOCK_EXCEPTION_ID', '(값 참조, 처리가 끝난 예외 점검, IC-418 A)'),
       _ix(X, 'RELATED_EXHIBITION_ID', 'RELATED_EXHIBITION_ID', '(값 참조, 기획전별 집계, IC-512 A)')],
  alter={'RELATED_INBOUND_PLAN_ID': _cons('FK → `INV_INBOUND_PLAN`'), 'RELATED_STOCK_EXCEPTION_ID': _cons('FK 없음'), 'RELATED_EXHIBITION_ID': _cons('FK 없음')})

# ---------------------------------------------------------------- 3. 재고 스냅샷 24 (IC-551 A)
X = 'INV_STOCK_SNAPSHOT'; _M3 = [f'MONTH_TO_DATE_{x}_QTY' for x in ('INBOUND', 'OUTBOUND', 'DISPOSAL')]
_mod(X, 24, 'IC-551 A, NS-122 A', alter={**{c: _cons('') for c in _M3}, 'STOCK_ID': _cons('FK 없음')},
  desc={c: '음수일 수 있다: 마감한 앞 달의 오류를 이번 달에 되돌린 몫이 이번 달 실적보다 큰 경우다 (IC-551 A). 예: 11월 출고 2장을 12-01에 취소하면 −2.' for c in _M3},
  check=[_app('월말 스냅샷의 등식: 앞 달 월말 실물 합계 + 입고 − 출고 − 처분 + 조정 + 창고 이동 + 세트 전환 = 이번 달 월말 실물 합계 (내부 대사 ④, IC-380 A). 월 누계 여섯 칸은 부호 있음', 'BATCH')],
  idx=[_ix(X, 'STOCK_ID_SNAPSHOT_DT', 'STOCK_ID, SNAPSHOT_DT', '(파티션 키 포함, 현재고별 조회, IC-404 A)', True)])

# ---------------------------------------------------------------- 4. 월 마감 26 (IC-555 A는 여는 절차)
X = 'INV_MONTHLY_CLOSING'; S = 'MONTHLY_CLOSING_STATUS_CD'; _CL = ['CLOSED_AT', 'FIRST_CLOSED_AT', 'CLOSED_BY_ADMIN_USER_ID', 'CLOSED_LEDGER_ROW_CNT', 'CLOSED_LEDGER_NET_QTY']
_RV = ['REVISION_ALLOWED_AT', 'CLOSING_REVISION_REASON_CN', 'CLOSING_REVISION_REQUESTED_BY_ADMIN_USER_ID', 'CLOSING_REVISION_APPROVED_BY_ADMIN_USER_ID']
_mod(X, 26, 'IC-555 A, NS-122 A', end=' 2차를 여는 날에는 1차 첫 원장의 달부터 다음 달까지 행을 모두 미마감으로 먼저 만들고, 그 뒤에 원장 저장이 마감을 확인하게 한다. 담당자가 앞 달부터 차례로 마감한다 (IC-555 A).',
  check=[
    _ck(X, 'CLOSED_VALUES', '미마감·가마감이면 마감 값 다섯 칸과 예외 수, 메모, 수정 입력 허용 일시가 모두 NULL이고 수정 횟수 0. 마감·수정 입력 허용·결산 확정이면 마감 값 다섯 칸이 모두 NOT NULL이고 최초 마감 <= 마감 (IC-252 A, IC-253 A, IC-275 A)',
        _case(S, (('OPEN', 'PRE_CLOSED'), _null(*_CL, 'REVISION_ALLOWED_AT', 'OPEN_EXCEPTION_CNT', 'CLOSING_NOTE_CN') + ' AND CLOSING_REVISION_CNT = 0'), other=_set(*_CL) + ' AND FIRST_CLOSED_AT <= CLOSED_AT')),
    _ck(X, 'REVISION_ALLOWED', '수정 입력 허용이면 수정 횟수 1 이상이고 허용 일시 > 마감 일시. 마감·결산 확정이고 허용 일시가 있으면 마감 일시 > 허용 일시 (IC-251 A, IC-252 A)',
        _case(S, ('REVISION_ALLOWED', 'CLOSING_REVISION_CNT >= 1 AND REVISION_ALLOWED_AT > CLOSED_AT'), (('CLOSED', 'FINALIZED'), '(REVISION_ALLOWED_AT IS NULL OR CLOSED_AT > REVISION_ALLOWED_AT)'))),
    _ck(X, 'REVISION_VALUES', '수정 횟수 0 ⇔ 허용 일시, 사유, 요청 관리자, 승인 관리자가 모두 NULL (사유는 빈칸 금지). 0이면 재계산 완료 일시도 NULL (IC-282 A)',
        f"(CASE WHEN CLOSING_REVISION_CNT = 0 THEN {_null(*_RV, 'SNAPSHOT_RECALCULATED_AT')} ELSE {_set(*_RV)} AND CHAR_LENGTH(TRIM(CLOSING_REVISION_REASON_CN)) > 0 END) IS TRUE"),
    _ck(X, 'REVISION_APPROVER', '마감 수정의 요청 관리자와 승인 관리자는 다름 (IC-251 A)', 'CLOSING_REVISION_REQUESTED_BY_ADMIN_USER_ID IS NULL OR CLOSING_REVISION_APPROVED_BY_ADMIN_USER_ID IS NULL OR CLOSING_REVISION_REQUESTED_BY_ADMIN_USER_ID <> CLOSING_REVISION_APPROVED_BY_ADMIN_USER_ID'),
    _ck(X, 'CLOSING_NOTE', '확인 중 예외 수 > 0이면 마감 메모 NOT NULL (빈칸 금지, 예외 수가 NULL이거나 0이면 통과, IC-254 A)', '(OPEN_EXCEPTION_CNT IS NULL OR OPEN_EXCEPTION_CNT = 0 OR CHAR_LENGTH(TRIM(COALESCE(CLOSING_NOTE_CN, \'\'))) > 0)'),
    _ck(X, 'PRE_CLOSED', '가마감 일시와 관리자는 함께 있거나 함께 NULL. 가마감이면 NOT NULL, 미마감이면 NULL (IC-264 A, IC-281 A)', f"((PRE_CLOSED_AT IS NULL) = (PRE_CLOSED_BY_ADMIN_USER_ID IS NULL)) AND ({S} <> 'PRE_CLOSED' OR PRE_CLOSED_AT IS NOT NULL) AND ({S} <> 'OPEN' OR PRE_CLOSED_AT IS NULL)"),
    _ck(X, 'PRE_CLOSED_AT', '가마감 일시 < 최초 마감 일시 (하나라도 NULL이면 통과, IC-269 A)', 'PRE_CLOSED_AT < FIRST_CLOSED_AT'),
    _ck(X, 'FINALIZED', '결산 확정 ⇔ 결산 확정 일시와 관리자 NOT NULL. 결산 확정 일시 > 마감 일시 (IC-265 A)', f"({S} = 'FINALIZED') = (FINALIZED_AT IS NOT NULL) AND ({S} = 'FINALIZED') = (FINALIZED_BY_ADMIN_USER_ID IS NOT NULL) AND (FINALIZED_AT IS NULL OR FINALIZED_AT > CLOSED_AT)"),
    _ck(X, 'FINALIZED_RECALCULATED', '마감을 수정한 달은 스냅샷 재계산이 끝나야 결산 확정 (IC-271 A, IC-283 A)', f"{S} <> 'FINALIZED' OR CLOSING_REVISION_CNT = 0 OR (SNAPSHOT_RECALCULATED_AT IS NOT NULL AND SNAPSHOT_RECALCULATED_AT >= CLOSED_AT)"),
    _app('마감은 앞 달부터, 마감 수정은 가장 최근 마감 달만, 결산 확정은 앞 달이 결산 확정이어야 (IC-257 A, IC-272 A)', 'APP'),
    _app('원장은 그 달의 행이 있고 미마감·수정 입력 허용일 때만 넣는다. 가마감 달은 가마감 입력 가능 사유만. 행을 공유 잠금으로 읽은 뒤 판단 (IC-250 A, IC-259 B, IC-407 A)')],
  idx=[_ix(X, 'CLOSING_YM', 'CLOSING_YM', '(달마다 1행, IC-276 A)', True)] + [_ix(X, c.replace('CLOSING_REVISION', 'REVISION'), c, '(FK)') for c in ('PRE_CLOSED_BY_ADMIN_USER_ID', 'CLOSED_BY_ADMIN_USER_ID', 'FINALIZED_BY_ADMIN_USER_ID', 'CLOSING_REVISION_REQUESTED_BY_ADMIN_USER_ID', 'CLOSING_REVISION_APPROVED_BY_ADMIN_USER_ID')],
  alter={'CLOSING_YM': _cons('CK (YYYYMM)')})

# ---------------------------------------------------------------- 5. 사은품 현재고 28 → 29 (IC-554 A)
X = 'INV_FREEBIE_STOCK'; _FQ = 'NORMAL_QTY - RESERVED_QTY - SAFETY_STOCK_QTY'
_mod(X, 29, 'IC-554 A, NS-122 A', add=[('ISSUE_STATUS_CHANGED_AT', ('ROW_VER', '행 버전', 'Row Version (Optimistic Lock)', 'BIGINT', 'N', '0', 'CK (>= 0)', '관리자가 증정 상태, 안전 재고, 리오더 기준, 대표 로케이션을 고칠 때 화면에서 본 값과 다르면 저장하지 않고, 저장하면 1 올린다. 주문이 예약을 늘리고 줄이는 UPDATE는 올리지 않는다 (IC-554 A).'))],
  check=[
    _ck(X, 'STOP_REASON', '증정 중 ⇔ 중지 사유 NULL. 사유가 기타이면 설명 NOT NULL (IC-382 A)', "(FREEBIE_ISSUE_STATUS_CD = 'ACTIVE') = (ISSUE_STOP_REASON_CD IS NULL) AND (ISSUE_STOP_REASON_CD IS NULL OR ISSUE_STOP_REASON_CD <> 'OTHER' OR ISSUE_STOP_REASON_CN IS NOT NULL)"),
    _ck(X, 'DEPLETED_AT', '최초 증정 가능 일시가 있고 정상 − 예약 − 안전 재고 <= 0 ⇔ 소진 시작 일시 NOT NULL (IC-386 A)', f'(FIRST_ISSUABLE_AT IS NOT NULL AND {_FQ} <= 0) = (DEPLETED_AT IS NOT NULL)'),
    _ck(X, 'FIRST_ISSUABLE_AT', '정상 − 예약 − 안전 재고 > 0이면 최초 증정 가능 일시 NOT NULL (IC-386 A)', f'{_FQ} <= 0 OR FIRST_ISSUABLE_AT IS NOT NULL'),
    _ck(X, 'DEFECTIVE_SINCE_AT', '불량 수량 > 0 ⇔ 불량 보관 시작 일시 NOT NULL (IC-387 A)', '(DEFECTIVE_QTY > 0) = (DEFECTIVE_SINCE_AT IS NOT NULL)'),
    _app('대표 로케이션은 같은 창고의, 보관·피킹 용도의, 사용 중인 로케이션 (IC-389 A)'),
    _app('예약 수량 = 주문 부가 정보에서 예약 중인 사은품 수량의 합계 (내부 대사 ⑦, IC-537 A)', 'BATCH')],
  idx=[_ix(X, 'WAREHOUSE_ID_FREEBIE_ITEM_ID', 'WAREHOUSE_ID, FREEBIE_ITEM_ID', '(창고마다 사은품 1행)', True), _ix(X, 'WAREHOUSE_LOCATION_ID', 'WAREHOUSE_LOCATION_ID', '(FK, 로케이션을 쓰지 않게 하기 전 검사, IC-389 A)'), _ix(X, 'FREEBIE_ITEM_ID', 'FREEBIE_ITEM_ID', '(FK, IC-525 A)')],
  alter={'WAREHOUSE_ID': _cons('FK → `SCM_WAREHOUSE`'), 'WAREHOUSE_LOCATION_ID': _cons('FK → `SCM_WAREHOUSE_LOCATION`'), 'GENERAL_ISSUABLE_QTY': lambda c: c[:7] + (c[7].replace('FREEBIE_ISSUE_STATUS_CD = ACTIVE', "FREEBIE_ISSUE_STATUS_CD = 'ACTIVE'"),)})

# ---------------------------------------------------------------- 6. 사은품 원장 26 → 27 (IC-553 A)
X = 'INV_FREEBIE_LEDGER'; R1 = 'FREEBIE_LEDGER_REASON_CD'; _P = ['RECEIPT_ID', 'SHIPMENT_ID', 'WAYBILL_ID', 'CLAIM_ITEM_ID', 'DISPOSAL_WORK_ID', 'STOCK_EXCEPTION_ID']
def _pick(*ok, need=True):   # ok 가운데 정확히 하나(need=False면 많아야 하나), 나머지는 NULL
    n = ' + '.join(f'({x} IS NOT NULL)' for x in ok); return _null(*[x for x in _P if x not in ok]) + (f' AND {n} = 1' if need and len(ok) > 1 else f' AND {ok[0]} IS NOT NULL' if need else '')
def _sgn(c): return f'(CASE WHEN REVERSED_FREEBIE_LEDGER_ID IS NULL THEN {c} ELSE -{c} END)'
_N, _DF = _sgn('NORMAL_DELTA_QTY'), _sgn('DEFECTIVE_DELTA_QTY')
_RET = ('RETURN_INBOUND_NORMAL', 'COURIER_RETURN_INBOUND_NORMAL'); _RED = ('RETURN_INBOUND_DEFECTIVE', 'COURIER_RETURN_INBOUND_DEFECTIVE')
_mod(X, 27, 'IC-553 A, NS-122 A',
  add=[('WAYBILL_ID', ('CLAIM_ITEM_ID', '재고를 바꾼 클레임 상품 식별 번호', 'Stock-Changing Claim Item Identifier', ID, 'Y', '', 'FK 없음', '고객이 직접 부친 반품의 사은품을 넣을 때, 그 사은품 반환 클레임 상품 (CL-20 A, IC-553 A). 회수 운송장이 없는 정상 반품의 근거다. 근거를 모르는 물건은 반품으로 넣지 않고 실사 조정(초과 발견)으로 넣는다.'))],
  alter={R1: lambda c: c[:3] + ('VARCHAR(40)',) + c[4:], **{c: _cons('FK 없음') for c in _P if c not in ('CLAIM_ITEM_ID', 'STOCK_EXCEPTION_ID')}, 'REVERSED_FREEBIE_LEDGER_ID': _cons('FK 없음'), 'LEDGER_KEY_VAL': _cons(''), 'APPROVAL_THRESHOLD_QTY': _cons('CK (>= 0)')},
  desc={'WAYBILL_ID': '반품 입고면 회수 운송장, 반송 입고면 돌아온 출고 운송장이다. 어느 쪽인지는 사유로 가린다 (IC-553 A, IC-539 A와 같은 방식).',
        'LEDGER_KEY_VAL': '고객 직접 반송은 `DIRECT_RETURN_INBOUND:{사유 코드}:{클레임 상품 ID}:{사은품 현재고 ID}`, 반송 입고는 `COURIER_RETURN_INBOUND:{사유 코드}:{운송장 ID}:{사은품 현재고 ID}`다. 정상과 불량이 함께 있으면 두 행이라 사유 코드를 넣는다 (IC-553 A).'},
  check=[
    _ck(X, 'SOURCE', '사유에 맞는 처리 칸만 NOT NULL. 반품 입고는 `WAYBILL_ID`(회수 운송장)와 `CLAIM_ITEM_ID` 중 정확히 하나, 반송 입고는 `WAYBILL_ID`만 (IC-553 A). 구매 입고와 폐기·업체 반품은 창고 작업 번호가 NULL이어도 됨(4차부터 앱 검사로 필수, 차수-15 A). 불량 전환과 기초 재고는 모두 NULL',
        _case(R1, ('PURCHASE_INBOUND', _pick('RECEIPT_ID', need=False)), ('ORDER_SHIPMENT', _pick('SHIPMENT_ID')), (('RETURN_INBOUND_NORMAL', 'RETURN_INBOUND_DEFECTIVE'), _pick('WAYBILL_ID', 'CLAIM_ITEM_ID')),
              (('COURIER_RETURN_INBOUND_NORMAL', 'COURIER_RETURN_INBOUND_DEFECTIVE'), _pick('WAYBILL_ID')), (('DISPOSAL', 'VENDOR_RETURN'), _pick('DISPOSAL_WORK_ID', need=False)), ('STOCKTAKE_ADJUSTMENT', _pick('STOCK_EXCEPTION_ID')), other=_null(*_P))),
    _ck(X, 'SIGN', '사유별 증감 방향. 정정 행은 반대로 본다. 실사 조정은 방향 없음',
        _case(R1, ('PURCHASE_INBOUND', f'{_N} > 0 AND DEFECTIVE_DELTA_QTY = 0'), ('ORDER_SHIPMENT', f'{_N} < 0 AND DEFECTIVE_DELTA_QTY = 0'), (_RET, f'{_N} > 0 AND DEFECTIVE_DELTA_QTY = 0'), (_RED, f'{_DF} > 0 AND NORMAL_DELTA_QTY = 0'),
              ('DEFECT_TRANSFER', f'{_N} < 0 AND NORMAL_DELTA_QTY + DEFECTIVE_DELTA_QTY = 0'), (('DISPOSAL', 'VENDOR_RETURN'), f'{_DF} < 0 AND NORMAL_DELTA_QTY = 0'), ('OPENING_STOCK', f'{_N} >= 0 AND {_DF} >= 0'))),
    _ck(X, 'NOT_ZERO', '증감 두 칸이 모두 0인 행은 막음', 'NORMAL_DELTA_QTY <> 0 OR DEFECTIVE_DELTA_QTY <> 0'),
    _ck(X, 'INBOUND_PLAN_ID', '구매 입고 ⇔ 입고 예정 NOT NULL (IC-49 C, IC-498 A)', f"({R1} = 'PURCHASE_INBOUND') = (INBOUND_PLAN_ID IS NOT NULL)"),
    _ck(X, 'BUSINESS_DT', '업무 일자는 만든 날보다 늦을 수 없음', 'BUSINESS_DT <= DATE(CREATED_AT)'),
    _ck(X, 'ADJUSTMENT', '실사 조정 ⇔ 세부 사유, 요청 관리자, 승인 기준 수량 NOT NULL. 실사 조정이 아니면 승인 관리자도 NULL (IC-110 A, IC-118 A)', f"({R1} = 'STOCKTAKE_ADJUSTMENT') = (ADJUSTMENT_DETAIL_REASON_CD IS NOT NULL) AND ({R1} = 'STOCKTAKE_ADJUSTMENT') = (REQUESTED_BY_ADMIN_USER_ID IS NOT NULL) AND ({R1} = 'STOCKTAKE_ADJUSTMENT') = (APPROVAL_THRESHOLD_QTY IS NOT NULL) AND ({R1} = 'STOCKTAKE_ADJUSTMENT' OR APPROVED_BY_ADMIN_USER_ID IS NULL)"),
    _ck(X, 'APPROVER', '승인 관리자는 요청 관리자와 다름. 늘어난 합과 줄어든 합 중 큰 값이 기준을 넘으면 승인 관리자 필수 (IC-110 A, IC-111 A)',
        '(APPROVED_BY_ADMIN_USER_ID IS NULL OR APPROVED_BY_ADMIN_USER_ID <> REQUESTED_BY_ADMIN_USER_ID) AND (APPROVAL_THRESHOLD_QTY IS NULL OR APPROVED_BY_ADMIN_USER_ID IS NOT NULL OR GREATEST(GREATEST(NORMAL_DELTA_QTY, 0) + GREATEST(DEFECTIVE_DELTA_QTY, 0), -(LEAST(NORMAL_DELTA_QTY, 0) + LEAST(DEFECTIVE_DELTA_QTY, 0))) <= APPROVAL_THRESHOLD_QTY)'),
    _ck(X, 'ADJUSTMENT_SIGN', '세부 사유가 분실·파손이면 합계 증감 < 0, 초과 발견이면 > 0. 정정 행은 반대로 본다 (IC-113 A, IC-115 A)', f"(ADJUSTMENT_DETAIL_REASON_CD IS NULL OR ADJUSTMENT_DETAIL_REASON_CD NOT IN ('LOSS', 'DAMAGE') OR {_N} + {_DF} < 0) AND (ADJUSTMENT_DETAIL_REASON_CD IS NULL OR ADJUSTMENT_DETAIL_REASON_CD <> 'FOUND' OR {_N} + {_DF} > 0)"),
    _ck(X, 'DEFECT_REASON', '불량 전환 ⇔ 불량 사유 NOT NULL (IC-114 A)', f"({R1} = 'DEFECT_TRANSFER') = (DEFECT_REASON_CD IS NOT NULL)"),
    _ck(X, 'REASON_NOTE', '불량 전환과 정정 행, 처분 작업 번호가 없는 폐기·업체 반품이면 사유 설명 NOT NULL (차수-15 A)', f"REASON_NOTE_CN IS NOT NULL OR ({R1} <> 'DEFECT_TRANSFER' AND REVERSED_FREEBIE_LEDGER_ID IS NULL AND ({R1} NOT IN ('DISPOSAL', 'VENDOR_RETURN') OR DISPOSAL_WORK_ID IS NOT NULL))"),
    _app('정정 행은 원래 행과 같은 현재고, 같은 사유, 반대 증감 (T-6 B)'),
    _app('사은품 현재고의 정상·불량 = 원장 증감의 합계', 'BATCH')],
  idx=[_ix(X, 'FREEBIE_STOCK_ID_BUSINESS_DT', 'FREEBIE_STOCK_ID, BUSINESS_DT', '(현재고별 수불, 월말 스냅샷)'), _ix(X, 'LEDGER_KEY_VAL', 'LEDGER_KEY_VAL', '(같은 사건을 한 번만, IC-401 A)', True), _ix(X, 'REVERSED_FREEBIE_LEDGER_ID', 'REVERSED_FREEBIE_LEDGER_ID', '(한 행은 한 번만 정정, IC-401 A)', True)]
      + [_ix(X, c, c, w) for c, w in (('INBOUND_PLAN_ID', '(FK)'), ('STOCK_EXCEPTION_ID', '(FK)'), ('REQUESTED_BY_ADMIN_USER_ID', '(FK)'), ('APPROVED_BY_ADMIN_USER_ID', '(FK)'), ('RECEIPT_ID', '(값 참조)'), ('SHIPMENT_ID', '(값 참조)'), ('WAYBILL_ID', '(값 참조)'), ('CLAIM_ITEM_ID', '(값 참조, IC-553 A)'), ('DISPOSAL_WORK_ID', '(값 참조)'))])

# ---------------------------------------------------------------- 7. 사은품 월말 스냅샷 15 → 24 (IC-550 A, IC-604 A)
X = 'INV_FREEBIE_MONTHLY_SNAPSHOT'
def _q(p, ko, en, desc): return (p, ko, en, QTY, 'N', '0', '', desc)
_t = _BY2[X]; _t['cols'] = [(g, [c for c in cs if c[0] not in ('MONTH_INBOUND_QTY', 'MONTH_DISPOSAL_QTY', 'MONTH_ADJUST_QTY')]) for g, cs in _t['cols']]
_mod(X, 24, 'IC-550 A, IC-551 A, IC-604 A, NS-122 A',
  add=[('DEFECTIVE_QTY', qty('OPENING_NORMAL_QTY', '월초 정상 수량', 'Opening Normal Quantity', '앞 달 월말의 정상 수량. 첫 달은 0. 앞 달 행과 같은지는 매일 검증이 본다 (IC-550 A).')),
       ('OPENING_NORMAL_QTY', qty('OPENING_DEFECTIVE_QTY', '월초 불량 수량', 'Opening Defective Quantity', '앞 달 월말의 불량 수량. 첫 달은 0 (IC-550 A).')),
       ('MONTH_OUTBOUND_QTY', _q('MONTH_INITIAL_NORMAL_QTY', '월 기초 재고 입력 수량 (정상)', 'Monthly Initial Stock Entry Quantity (Normal)', '기초 재고로 처음 넣은 정상 수량. 구매가 아니라 나눈다 (IC-550 A).')),
       ('MONTH_INITIAL_NORMAL_QTY', _q('MONTH_INITIAL_DEFECTIVE_QTY', '월 기초 재고 입력 수량 (불량)', 'Monthly Initial Stock Entry Quantity (Defective)', '기초 재고로 처음 넣은 불량 수량 (IC-604 A).')),
       ('MONTH_INITIAL_DEFECTIVE_QTY', _q('MONTH_PURCHASE_QTY', '월 구매 입고 수량', 'Monthly Purchase Inbound Quantity', '구매 원가와 견준다 (IC-550 A).')),
       ('MONTH_PURCHASE_QTY', _q('MONTH_RETURN_NORMAL_QTY', '월 반품·반송 입고 수량 (정상)', 'Monthly Return Inbound Quantity (Normal)', '다시 줄 수 있는 수 (IC-550 A).')),
       ('MONTH_RETURN_NORMAL_QTY', _q('MONTH_RETURN_DEFECTIVE_QTY', '월 반품·반송 입고 수량 (불량)', 'Monthly Return Inbound Quantity (Defective)', '못 쓰게 돌아온 수 (IC-550 A).')),
       ('MONTH_RETURN_DEFECTIVE_QTY', _q('MONTH_DEFECT_TRANSFER_QTY', '월 불량 전환 수량', 'Monthly Defect Transfer Quantity', '정상에서 불량으로 옮긴 수 (IC-550 A).')),
       ('MONTH_DEFECT_TRANSFER_QTY', _q('MONTH_SCRAP_QTY', '월 폐기 수량', 'Monthly Scrap Quantity', '버린 수 (IC-550 A).')),
       ('MONTH_SCRAP_QTY', _q('MONTH_VENDOR_RETURN_QTY', '월 업체 반품 수량', 'Monthly Vendor Return Quantity', '업체에 돌려보낸 수. 돌려받을 금액의 근거라 폐기와 나눈다 (IC-550 A).')),
       ('MONTH_VENDOR_RETURN_QTY', _q('MONTH_ADJUST_NORMAL_QTY', '월 조정 수량 (정상)', 'Monthly Adjustment Quantity (Normal)', '실사 조정으로 바뀐 정상 수량. 부호 있음 (IC-550 A).')),
       ('MONTH_ADJUST_NORMAL_QTY', _q('MONTH_ADJUST_DEFECTIVE_QTY', '월 조정 수량 (불량)', 'Monthly Adjustment Quantity (Defective)', '실사 조정으로 바뀐 불량 수량. 부호 있음 (IC-550 A).'))],
  alter={'MONTH_OUTBOUND_QTY': _cons(''), 'SNAPSHOT_YM': _cons('CK (YYYYMM)')},
  end=' 월 수량은 음수일 수 있다: 앞 달 오류를 이번 달에 되돌린 몫이 더 큰 경우다. 월초와 월말 수량은 0 아래로 내려가지 않는다 (IC-551 A).',
  check=[
    _ck(X, 'NORMAL_BALANCE', '정상 = 월초 정상 + 기초 재고 + 구매 + 반품(정상) − 출고 − 불량 전환 + 조정(정상) (IC-550 A)', 'NORMAL_QTY = OPENING_NORMAL_QTY + MONTH_INITIAL_NORMAL_QTY + MONTH_PURCHASE_QTY + MONTH_RETURN_NORMAL_QTY - MONTH_OUTBOUND_QTY - MONTH_DEFECT_TRANSFER_QTY + MONTH_ADJUST_NORMAL_QTY'),
    _ck(X, 'DEFECTIVE_BALANCE', '불량 = 월초 불량 + 기초 재고(불량) + 반품(불량) + 불량 전환 − 폐기 − 업체 반품 + 조정(불량) (IC-550 A, IC-604 A)', 'DEFECTIVE_QTY = OPENING_DEFECTIVE_QTY + MONTH_INITIAL_DEFECTIVE_QTY + MONTH_RETURN_DEFECTIVE_QTY + MONTH_DEFECT_TRANSFER_QTY - MONTH_SCRAP_QTY - MONTH_VENDOR_RETURN_QTY + MONTH_ADJUST_DEFECTIVE_QTY'),
    _app('월초 수량 = 앞 달 행의 월말 수량. 월 수량 = 그 달 원장의 사유별 합계 (IC-550 A)', 'BATCH')],
  idx=[_ix(X, 'FREEBIE_STOCK_ID_SNAPSHOT_YM', 'FREEBIE_STOCK_ID, SNAPSHOT_YM', '(FK, 달마다 1행)', True)])

# ---------------------------------------------------------------- 코드 값
CODES['FREEBIE_LEDGER_REASON_CD'] = list(CODES['FREEBIE_LEDGER_REASON_CD']) + [
    ('COURIER_RETURN_INBOUND_NORMAL', '반송 입고 (정상)', 'Courier Return Inbound (Normal)', '정상 +. 배달하지 못해 돌아온 출고 상자의 사은품. 재고를 바꾼 처리 출고 운송장. `ATTR2` Y (IC-553 A)', 10),
    ('COURIER_RETURN_INBOUND_DEFECTIVE', '반송 입고 (불량)', 'Courier Return Inbound (Defective)', '불량 +. 배달하지 못해 돌아온 출고 상자의 사은품. 재고를 바꾼 처리 출고 운송장. `ATTR2` Y (IC-553 A)', 11)]
CODES['ISSUE_STOP_REASON_CD'] = [('OTHER',) + tuple(v[1:2]) + ('Other',) + tuple(v[3:]) if v[0] == 'ETC' else v for v in CODES['ISSUE_STOP_REASON_CD']]

for _t in T:
    for _, _cs in _t['cols']:
        for _c in _cs:
            if _c[3].startswith('VARCHAR(') and _c[0] in CODES:
                _long = [v[0] for v in CODES[_c[0]] if len(v[0]) > int(_c[3][8:-1])]
                assert not _long, (_t['t'], _c[0], _c[3], _long)

# 1차 원장이 같은 재고의 보류 건만 가리키게 (IC-297 A). 1차에는 보류 건 표가 없어 걸지 못했던 복합 FK
_s = 'FK (`STOCK_HOLD_ID`, `STOCK_ID`) → `INV_STOCK_HOLD` UK1. 다른 재고의 보류 건을 가리키는 원장 행을 막는다 (IC-297 A)'
_BY2['INV_STOCK_LEDGER']['idx'].append(_s)
P2_SQL['INV_STOCK_LEDGER', 'ix', _s] = [('FK', 'FK_INV_STOCK_LEDGER_STOCK_HOLD_STOCK', 'STOCK_HOLD_ID, STOCK_ID', 'INV_STOCK_HOLD', 'STOCK_HOLD_ID, STOCK_ID')]

# 음수가 되는 날은 0으로 고치지 않는다 (IC-605 A)
_BY2['INV_STOCK_SNAPSHOT']['desc'] += ' 그날의 수량이 0보다 작게 계산되는 재고는 행을 만들지 않고 재고 예외로 남긴다. 0으로 고치지 않으며, 바로잡기 전에는 그 달을 마감할 수 없다 (IC-605 A).'
_BY2['INV_FREEBIE_MONTHLY_SNAPSHOT']['desc'] += ' 월말이 0보다 작게 계산되면 행을 만들지 않고 재고 예외로 남긴다 (IC-605 A).'
