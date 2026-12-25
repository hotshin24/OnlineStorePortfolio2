# 주문 2차 2개 (2026-12-25): 비회원 주문 상세 25칸 (OC-390 A, NS-125 A), 주문 부가 정보 37칸 (OC-393 A, OC-392 B). data.py 끝에서 이 파일을 실행한다 (15번).
# 원문은 docs/db/2차재설계/확정설계_비회원주문.md, 칸마다의 필요성은 docs/db/2차구현/주문부가정보_칸별근거.md
# CHECK·인덱스 SQL은 `python3 tools/pdfgen/util/p2_sql.py ord`가 ddl/next/sql_ord.py로 옮긴다.
_BY2 = {t['t']: t for t in T}
P2_SQL, P2_COUNT = {}, {}
def _set(tn, n, basis, check, idx):
    t = _BY2[tn]; t['basis'] += ', ' + basis
    for k, key, rows in (('ck', 'check', check), ('ix', 'idx', idx)):
        t[key] = [s for s, _ in rows]
        for s, x in rows: assert (tn, k, s) not in P2_SQL, s; P2_SQL[tn, k, s] = x
    got = sum(len(cs) for _, cs in t['cols']) + 6; assert got == n, (tn, got, n); P2_COUNT[tn] = n
def _ck(tn, n, s, e): return (s, [('CK', f'CK_{tn}_{n}', e)])
def _ix(tn, n, cols, s='', uk=False): k = 'UK' if uk else 'IX'; return (f'{k} `{k}_{tn}_{n}` ({cols}){" " + s if s else ""}', [(k, f'{k}_{tn}_{n}', cols)])
def _app(s): return (s, [('APP', s), ('BATCH', s)])
def _pair(*c): return ' AND '.join(f'({c[0]} IS NULL) = ({x} IS NULL)' for x in c[1:])

X = 'ORD_GUEST_ORDER_DETAIL'
_BY2[X]['cols'] = [(g, [('GUEST_LOOKUP_FAILURE_CNT',) + c[1:] if c[0] == 'GUEST_LOOKUP_FAIL_CNT' else c for c in cs if c[0] != 'MEMBER_LINK_METHOD_CD']) for g, cs in _BY2[X]['cols']]
_RETIRED_CODES = {'MEMBER_LINK_METHOD_CD': CODES.pop('MEMBER_LINK_METHOD_CD')}   # OC-390 A로 뺀 칸. 공통코드 번호는 비워 두어 뒤 번호를 지킨다 (ord/cmm.py)
_old = {k: [s for s in _BY2[X]['idx'] if s.startswith('테이블 간')] for k in 'a'}['a']
_set(X, 25, 'OC-390 A, NS-125 A',
 [_ck(X, 'GUEST_IDENTITY', '본인인증 업체, 거래번호, 인증 일시는 셋 다 있거나 셋 다 비움. CI 해시가 있으면 인증 일시도 있음 (파기한 뒤에는 비움)', _pair('GUEST_IDENTITY_VERIFICATION_PROVIDER_CD', 'GUEST_IDENTITY_VERIFICATION_TRANSACTION_NO', 'GUEST_IDENTITY_VERIFIED_AT') + ' AND (GUEST_IDENTITY_CI_HASH IS NULL OR GUEST_IDENTITY_VERIFIED_AT IS NOT NULL)'),
  _ck(X, 'GUEST_PRIVACY_NOTICE', '개인정보 처리 고지 확인 일시와 처리방침 버전은 함께 있거나 함께 비움', _pair('GUEST_PRIVACY_NOTICE_CONFIRMED_AT', 'GUEST_PRIVACY_POLICY_VER'))],
 [_ix(X, 'GUEST_IDENTITY_CI_HASH', 'GUEST_IDENTITY_CI_HASH', '(회원 연결 목록, OC-83 A)'), _ix(X, 'ORDERER_MOBILE_PHONE_NUMBER_HASH', 'ORDERER_MOBILE_PHONE_NUMBER_HASH', '(비회원 주문 재판매 합산, 8-3 A, OC-227 B)'), *[_app(s) for s in _old]])

X = 'ORD_ORDER_SUPPLEMENT'
_c3 = [('CONDITION_PAYMENT_METHOD_CD', '결제 할인 조건의 결제 수단 코드', 'Discount Condition Payment Method Code', 'VARCHAR(30)', 'Y', '', 'CK (값 목록), CK (테이블 수준)', '주문할 때 적용한 결제 할인의 조건을 그대로 적은 값. 정책을 나중에 고쳐도 결제 시작과 승인은 이 값으로 확인한다 (OC-392 B). 결제 할인이 없으면 NULL. 예: ○○카드 5% 할인으로 산 주문은 CARD.'),
       ('CONDITION_EASY_PAY_PROVIDER_CD', '결제 할인 조건의 간편결제 제공사 코드', 'Discount Condition Easy Pay Provider Code', 'VARCHAR(30)', 'Y', '', 'CK (값 목록), CK (테이블 수준)', '조건이 특정 간편결제일 때만 있다 (CK).'),
       ('CONDITION_CARD_COMPANY_CD', '결제 할인 조건의 카드사 코드', 'Discount Condition Card Company Code', 'VARCHAR(30)', 'Y', '', 'CK (값 목록), CK (테이블 수준)', '조건이 특정 카드사일 때만 있다 (CK).')]
_t = _BY2[X]; _i = [g for g, _ in _t['cols']].index('사은품') + 1
_t['cols'].insert(_i, ('결제 할인 조건 (주문 당시)', _c3))
import importlib.util as _iu, os as _o2, sys as _s2
def _vals(folder, col):
    p = _o2.path.join(_o2.path.dirname(_o2.path.dirname(_o2.path.abspath(__file__))), folder); keep = list(_s2.path); _s2.path.insert(0, p)
    try:
        s = _iu.spec_from_file_location(f'_ord2_{folder}', _o2.path.join(p, 'data.py')); m = _iu.module_from_spec(s); s.loader.exec_module(m); return list(m.CODES[col])
    finally: _s2.path[:] = keep
CODES['CONDITION_PAYMENT_METHOD_CD'], CODES['CONDITION_CARD_COMPANY_CD'], CODES['CONDITION_EASY_PAY_PROVIDER_CD'] = [_vals('pay', c) for c in ('PAYMENT_METHOD_CD', 'CARD_COMPANY_CD', 'EASY_PAY_PROVIDER_CD')]
REUSE.update(CONDITION_PAYMENT_METHOD_CD='PAYMENT_METHOD (회원)', CONDITION_CARD_COMPANY_CD='CARD_COMPANY (회원)', CONDITION_EASY_PAY_PROVIDER_CD='EASY_PAY_PROVIDER (결제)')
_old = [s for s in _t['idx'] if s.startswith('테이블 간')]
_FB = ['FREEBIE_ITEM_ID', 'FREEBIE_QTY', 'FREEBIE_UNIT_VALUE_AMT', 'FREEBIE_STOCK_ID', 'FREEBIE_RESERVATION_STATUS_CD', 'FREEBIE_RESERVATION_CHANGED_AT']
_pr = next(c[0] for g, cs in _t['cols'] if g == '사은품' for c in cs if c[0] not in _FB)
_set(X, 37, 'OC-393 A, OC-392 B',
 [_ck(X, 'GIFT_DECISION', '선물은 수락과 거절 가운데 하나만. 수락했으면 본인 확인 일시가 있음 (OC-111 A, OC-114 A)', '(GIFT_ACCEPTED_AT IS NULL OR GIFT_REJECTED_AT IS NULL) AND (GIFT_ACCEPTED_AT IS NULL OR GIFT_RECIPIENT_VERIFIED_AT IS NOT NULL)'),
  _ck(X, 'MINOR_ORDER', '성년 도달 일자, 취소권 고지 일시, 법정대리인 동의는 셋 다 있거나 셋 다 비움 (9-3 A)', _pair('ADULTHOOD_DT', 'MINOR_CANCELLATION_RIGHT_NOTIFIED_AT', 'LEGAL_GUARDIAN_CONSENT_ID')),
  _ck(X, 'GUARDIAN_LIMIT', '미성년 주문이 아니면 월 한도와 그 달 합계 NULL. 한도가 있으면 그 달 합계도 있음 (9-5 B, OC-120 A)', '(ADULTHOOD_DT IS NOT NULL OR (GUARDIAN_MONTHLY_LIMIT_AMT IS NULL AND MONTH_USED_BEFORE_ORDER_AMT IS NULL)) AND (GUARDIAN_MONTHLY_LIMIT_AMT IS NULL OR MONTH_USED_BEFORE_ORDER_AMT IS NOT NULL)'),
  _ck(X, 'FREEBIE', '사은품 여섯 칸은 모두 있거나 모두 비움 (OC-139 A, OC-340 A, OC-362 A, OC-363 A)', _pair(*_FB)),
  _ck(X, 'FREEBIE_AMOUNT', '사은품 수량은 1 이상, 가액은 0 이상 (사은품이 없으면 통과)', '(FREEBIE_QTY IS NULL OR FREEBIE_QTY >= 1) AND (FREEBIE_UNIT_VALUE_AMT IS NULL OR FREEBIE_UNIT_VALUE_AMT >= 0)'),
  _ck(X, 'FREEBIE_POLICY', '사은품이 없으면 근거 정책도 NULL (OC-139 A)', f'FREEBIE_ITEM_ID IS NOT NULL OR {_pr} IS NULL'),
  _ck(X, 'CONDITION', '카드사 조건은 카드 결제일 때만, 간편결제 제공사 조건은 간편결제일 때만 (OC-392 B, 프로모션 PM-27 A)', "(CONDITION_CARD_COMPANY_CD IS NULL OR (CONDITION_PAYMENT_METHOD_CD IS NOT NULL AND CONDITION_PAYMENT_METHOD_CD IN ('CARD', 'ONE_CLICK'))) AND (CONDITION_EASY_PAY_PROVIDER_CD IS NULL OR (CONDITION_PAYMENT_METHOD_CD IS NOT NULL AND CONDITION_PAYMENT_METHOD_CD = 'EASY_PAY'))")],
 [_ix(X, 'GIFT_ACCEPT_TOKEN_HASH', 'GIFT_ACCEPT_TOKEN_HASH', uk=True), _ix(X, _pr, _pr, '(FK, OC-343 A)'), _ix(X, 'FREEBIE_ITEM_ID', 'FREEBIE_ITEM_ID', '(FK, OC-358 A)'), _ix(X, 'FREEBIE_STOCK_ID', 'FREEBIE_STOCK_ID', '(FK, OC-362 A)'),
  _ix(X, 'GIFT_RECIPIENT_MOBILE_PHONE_NUMBER_HASH', 'GIFT_RECIPIENT_MOBILE_PHONE_NUMBER_HASH', '(받은 선물함, OC-110 A)'),
  _ix(X, 'GIFT_PENDING_INPUT_DUE_AT', '(CASE WHEN GIFT_ACCEPTED_AT IS NULL AND GIFT_REJECTED_AT IS NULL THEN GIFT_ADDRESS_INPUT_DUE_AT END)', '(선물 기한 배치, OC-70 A)'), _ix(X, 'LEGAL_GUARDIAN_CONSENT_ID', 'LEGAL_GUARDIAN_CONSENT_ID', '(FK, OC-78 A)'),
  *[_app(s) for s in _old], _app('결제 할인이 있는 주문이면 조건의 결제 수단이 있고, 결제 시작과 승인에서 실제 수단과 카드사가 이 조건과 같은지 서버가 확인한다 (OC-392 B)')])
