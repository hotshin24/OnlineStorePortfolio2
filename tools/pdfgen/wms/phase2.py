# 사은품 품목 2차 (WC-274 A, IC-554 A와 같은 행 버전, 2026-12-25). data.py 끝에서 이 파일을 실행한다 (15번).
# 원문은 docs/db/2차재설계/초안_주문_사은품품목.md 7장. 새 칸과 코드 값의 이름은 NS-122 A(2026-12-25 11:01)로 확정.
_X = 'SCM_FREEBIE_ITEM'; _t2 = next(t for t in T if t['t'] == _X)
P2_SQL = {}; P2_COUNT = {_X: 27}
def _ck(n, s, e): P2_SQL[_X, 'ck', s] = [('CK', f'CK_{_X}_{n}', e)]; return s
def _ix(n, cols, w, uk=False): k = 'UK' if uk else 'IX'; s = f'{k} `{k}_{_X}_{n}` ({cols}) {w}'; P2_SQL[_X, 'ix', s] = [(k, f'{k}_{_X}_{n}', cols)]; return s
def _app(s): P2_SQL[_X, 'ck', s] = [('APP', s), ('BATCH', s)]; return s
_kc = next(cs for g, cs in _t2['cols'] if any(c[0] == 'KC_CERTIFICATION_NO' for c in cs))
_kc[:0] = [
    ('KC_CERTIFICATION_TARGET_CD', 'KC 인증 대상 판단 코드', 'KC Certification Target Judgment Code', 'VARCHAR(20)', 'N', "'UNVERIFIED'", 'CK (값 목록)',
     '인증이 필요한 품목인지에 대한 관리자의 판단. 미확인이면 사용할 수 없다 (WC-274 A). 법적 판단이 아니라 확인했다는 기록이다. 예: USB 선풍기는 대상, 에코백은 대상 아님.'),
    fk('KC_TARGET_VERIFIED_BY_ADMIN_USER_ID', 'KC 대상 확인 관리자 ID', 'KC Target Verifying Administrator Identifier', 'SYS_ADMIN_USER', 'Y', '', '대상인지와, 대상이면 인증번호가 유효한지를 함께 확인한 관리자. 판단이 미확인이 아니면 필수 (WC-274 A).'),
    ('KC_TARGET_VERIFIED_AT', 'KC 대상 확인 일시', 'KC Target Verified At', TS, 'Y', '', '', '확인한 시각. 확인 관리자와 짝 (WC-274 A).')]
next(cs for g, cs in _t2['cols'] if any(c[0] == 'USE_YN' for c in cs)).append(
    ('ROW_VER', '행 버전', 'Row Version (Optimistic Lock)', 'BIGINT', 'N', '0', 'CK (>= 0)', '화면에서 본 값과 다르면 저장하지 않는다. 고칠 때마다 1 올린다 (WC-274 A).'))
_t2['cols'] = [(g, [c[:6] + (('' if c[0] in ('BARCODE_VAL', 'ITEM_STOP_REASON_CN') else 'FK → `SYS_EXTERNAL_VENDOR`' if c[0] == 'DEFAULT_VENDOR_ID' else 'CK (테이블 수준)' if c[0] in ('FREEBIE_ITEM_CD', 'FREEBIE_VALUE_AMT') else c[6]),) + c[7:] for c in cs]) for g, cs in _t2['cols']]
_t2['basis'] += ', WC-274 A'
_t2['check'] = [
    _ck('FREEBIE_ITEM_CD', '품목 코드는 FG + 숫자 4자리 (WC-104 A)', "REGEXP_LIKE(FREEBIE_ITEM_CD, '^FG[0-9]{4}$', 'c')"),
    _ck('FREEBIE_VALUE_AMT', '고지 가액 >= 0 (WC-113 A)', 'FREEBIE_VALUE_AMT >= 0'),
    _ck('ITEM_STOP_REASON', '사용 여부 N ⇔ 중지 사유 NOT NULL. 사용 여부 Y이면 상세 사유도 NULL. 사유가 기타이면 상세 사유 NOT NULL (WC-123 A)', "(USE_YN = 'N') = (ITEM_STOP_REASON_CD IS NOT NULL) AND (USE_YN = 'N' OR ITEM_STOP_REASON_CN IS NULL) AND (ITEM_STOP_REASON_CD IS NULL OR ITEM_STOP_REASON_CD <> 'OTHER' OR ITEM_STOP_REASON_CN IS NOT NULL)"),
    _ck('KC_TARGET_VERIFIED', '미확인 ⇔ 확인 관리자와 확인 일시가 모두 NULL. 확인했으면 둘 다 NOT NULL (WC-274 A)', "(KC_CERTIFICATION_TARGET_CD = 'UNVERIFIED') = (KC_TARGET_VERIFIED_BY_ADMIN_USER_ID IS NULL) AND (KC_CERTIFICATION_TARGET_CD = 'UNVERIFIED') = (KC_TARGET_VERIFIED_AT IS NULL)"),
    _ck('KC_BEFORE_USE', '사용 여부 Y이면 미확인이 아니고, 대상이면 인증번호 NOT NULL (WC-274 A)', "USE_YN = 'N' OR KC_CERTIFICATION_TARGET_CD = 'NOT_TARGET' OR (KC_CERTIFICATION_TARGET_CD = 'TARGET' AND KC_CERTIFICATION_NO IS NOT NULL)"),
    _app('인증번호를 바꾸면 판단을 미확인으로 되돌리고 사용을 멈춘다. 다시 확인해야 줄 수 있다 (WC-274 A의 유효성 조건)'),
    _app('사용 여부 N인 품목은 새 사은품 행사, 새 현재고 행, 새 주문 사은품에 쓰지 않는다. 가리키는 행이 있으면 삭제하지 않는다 (WC-123 A, WC-124 A)')]
_t2['idx'] = [_ix('FREEBIE_ITEM_CD', 'FREEBIE_ITEM_CD', '(재사용 금지, WC-104 A)', True), _ix('BARCODE_VAL', 'BARCODE_VAL', '(NULL은 여러 행, WC-105 A)', True),
              _ix('DEFAULT_VENDOR_ID', 'DEFAULT_VENDOR_ID', '(FK, WC-118 A)'), _ix('KC_TARGET_VERIFIED_BY_ADMIN_USER_ID', 'KC_TARGET_VERIFIED_BY_ADMIN_USER_ID', '(FK)')]
CODES['KC_CERTIFICATION_TARGET_CD'] = [('UNVERIFIED', '미확인', 'Unverified', '아직 확인하지 않음. 새 행의 기본값이고 이 상태로는 쓸 수 없다 (WC-274 A)', 1),
    ('TARGET', '대상', 'Target', '인증이 필요한 품목. 인증번호가 있어야 쓸 수 있다', 2), ('NOT_TARGET', '대상 아님', 'Not Target', '인증이 필요 없는 품목으로 확인함', 3)]
_got = sum(len(cs) for _, cs in _t2['cols']) + 9
assert _got == 27, _got
