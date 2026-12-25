"""차수 계획표 (2026-12-13 차수-1 B~차수-11 B, reviewelio24 계정): 1차가 아닌 테이블의 차수(2·3·4차) 단일 출처.

1차 테이블은 각 도메인 `PHASE`(회원은 `cols/order.py`)가 그대로 정한다. 1차가 아닌 테이블은 도메인 렌더러가 `phase_of(테이블)`로 이 표를 읽는다.
2차 = 쇼핑몰 완성, 3차 = 마케팅·고객 응대, 4차 = 공급망·정산 (차수-2 A). 테이블을 더하면 여기에도 넣는다(없으면 check()가 멈춤).
"""
P2 = (
    # 회원 계정 완성·주문 금액 (차수-10 A)
    'MBR_MEMBER_ELIGIBILITY',  # 배송지 MBR_DELIVERY_ADDRESS는 2026-12-20 C-311 A로 1차
    'MBR_MEMBER_SETTING',
    'MBR_LEGAL_GUARDIAN_CONSENT', 'MBR_SANCTION', 'MBR_ACCOUNT_MERGE_HIST', 'MBR_PROFILE_IMAGE', 'MBR_EMPLOYEE_ANNUAL_DISCOUNT_LIMIT',
    # 장바구니, 비회원 주문·선물 (차수-2 A, 차수-4 A)
    'ORD_CART', 'ORD_GUEST_ORDER_DETAIL', 'ORD_ORDER_SUPPLEMENT', 'ORD_GUEST_LOOKUP_ATTEMPT_LOG',
    # 적립금·예치금·결제 완성·PG 대사 (차수-3 A, 차수-10 A)
    'PAY_POINT_LEDGER', 'PAY_DEPOSIT_LEDGER', 'PAY_DEPOSIT_PAYOUT_REQUEST', 'PAY_TAX_INVOICE', 'PAY_CHARGEBACK',
    'PAY_PG_API_LOG', 'PAY_RECONCILIATION_RUN', 'PAY_RECONCILIATION_MISMATCH', 'PAY_PG_INCIDENT', 'PAY_PG_METRIC_5MIN',  # 저장 결제수단·현금영수증·결제 부가 정보는 2026-12-19 차수-17로 1차 (결제 PYC-220 재확인 A, PYC-224 A, PYC-225 A, 회원 C-304 A). 쓰는 때는 차수-18로 다시 2차 (1차 생성 · 2차 사용)
    # 재고: 스냅샷·보류·월 마감·안전 재고 이력, 사은품 (차수-2 A, 차수-6 A, 차수-10 A)
    'INV_STOCK_HOLD', 'INV_SAFETY_STOCK_HIST', 'INV_STOCK_SNAPSHOT', 'INV_MONTHLY_CLOSING', 'INV_FREEBIE_STOCK', 'INV_FREEBIE_LEDGER', 'INV_FREEBIE_MONTHLY_SNAPSHOT',
    # 배송: 회수, 추적, 사고, 운임, 도서산간, 연동 로그 (차수-2 A, 차수-10 A)
    'DLV_SHIPMENT_TRACKING_EVENT', 'DLV_WAYBILL_ACCIDENT', 'DLV_PICKUP_REQUEST', 'DLV_PICKUP_REQUEST_ITEM', 'DLV_PICKUP', 'DLV_PICKUP_WAYBILL', 'DLV_PICKUP_WAYBILL_ITEM',
    'DLV_PICKUP_TRACKING_EVENT', 'DLV_PICKUP_WAYBILL_ACCIDENT', 'DLV_PICKUP_STATUS_HIST', 'DLV_COURIER_RATE', 'DLV_REMOTE_AREA_POSTCODE', 'DLV_COURIER_INTERFACE_LOG',
    'DLV_ACCIDENT_APPROVAL_REQUEST',  # 배송 사고 승인 요청 (DC-281 A, 2026-12-25)
    # 프로모션 (차수-3 A), 클레임 (차수-2 A), 사은품 품목 (차수-6 A)
    'PRM_CAMPAIGN', 'PRM_DISCOUNT_POLICY', 'PRM_DISCOUNT_POLICY_TARGET', 'PRM_MEMBER_COUPON', 'PRM_MEMBER_COUPON_HIST', 'PRM_COUPON_PACK', 'PRM_COUPON_PACK_ITEM',
    'PRM_DISCOUNT_POLICY_RULE', 'PRM_DISCOUNT_POLICY_BUDGET_LEDGER', 'PRM_DISCOUNT_POLICY_DAILY_STAT', 'PRM_DISCOUNT_POLICY_APPROVAL_HIST', 'PRM_DISCOUNT_POLICY_DAILY_STAT_CHANGE',  # 2차 재설계로 생긴 5개 (PM-155 B~PM-159 A, PM-175 A)
    # 클레임 4개는 2026-12-20 차수-20으로 1차 (고객 반품 신청, 클레임 CL-107 A)
    'SCM_FREEBIE_ITEM',
    'MBR_EMPLOYEE_ELIGIBILITY_TERMINATION',  # 회원 C-351 A (2026-12-25)
    'SYS_EVIDENCE_RETENTION_EXTENSION',  # 회원 C-343 A (2026-12-25)
)
P3 = (
    # 마케팅·추천 (차수-10 A)
    'MBR_TAG', 'MBR_MEMBER_TAG', 'MBR_WISHLIST_ITEM', 'MBR_PRODUCT_NOTIFICATION_REQUEST', 'MBR_RECENTLY_VIEWED_ITEM',
    'MBR_PREFERENCE', 'MBR_ADVERTISING_PLATFORM_SHARE_HIST',
    # 상품 콘텐츠·검색 (차수-10 A)
    'PRD_FABRIC', 'PRD_STYLE_FABRIC', 'PRD_STYLE_MEDIA_USAGE', 'PRD_STYLE_FUNCTIONAL_CLAIM', 'PRD_STYLE_RELATION', 'PRD_SEARCH_INDEX_OUTBOX',
    # 검색·앱 운영 (차수-10 A)
    'SYS_SEARCH_KEYWORD_LOG', 'SYS_APP_VERSION', 'SYS_IP_ACCESS_EXCEPTION',
    # 전시·리뷰 (차수-2 A), 고객센터 (차수-5 B)
    'PRM_DISPLAY_CATEGORY', 'PRM_DISPLAY_RULE', 'PRM_DISPLAY_EXCEPTION', 'PRM_DISPLAY_MAPPING', 'PRM_DISPLAY_MAPPING_OUTBOX', 'PRM_EXHIBITION',
    'PRM_EXHIBITION_SECTION', 'PRM_DISPLAY_PAGE', 'PRM_DISPLAY_SECTION', 'PRM_DISPLAY_SECTION_ITEM', 'PRM_DISPLAY_CONTENT', 'PRM_DISPLAY_CONTENT_PRODUCT',
    'PRM_NOTICE', 'PRM_DISPLAY_TARGET', 'PRM_SEARCH_DICTIONARY', 'PRM_DISPLAY_PUBLISH_HIST',
    'PRM_REVIEW', 'PRM_REVIEW_WRITER_SNAPSHOT', 'PRM_REVIEW_MODERATION', 'PRM_REVIEW_MEDIA', 'PRM_REVIEW_REPORT', 'PRM_REVIEW_HELPFUL', 'PRM_REVIEW_REWARD',
    'CLM_INQUIRY', 'CLM_INQUIRY_APPLICANT', 'CLM_INQUIRY_LEGAL_REQUEST', 'CLM_INQUIRY_EVALUATION', 'CLM_INQUIRY_MESSAGE', 'CLM_INQUIRY_ATTACHMENT', 'CLM_PRODUCT_QNA', 'CLM_FAQ', 'CLM_ANSWER_TEMPLATE', 'CLM_POLICY_DOCUMENT',
)
P4 = (
    # 운영자재 (차수-6 A), 창고 본 설계 (차수-7 A)
    'SCM_SUPPLY_ITEM', 'INV_SUPPLY_STOCK', 'INV_SUPPLY_LEDGER', 'INV_SUPPLY_MONTHLY_SNAPSHOT',
    'SCM_ZONE', 'SCM_STOCK_LOT', 'SCM_LOCATION_STOCK', 'SCM_STOCK_MOVEMENT', 'SCM_RECEIPT', 'SCM_RECEIPT_LINE', 'SCM_RECEIPT_INSPECTION',
    'SCM_RECEIPT_INSPECTION_LINE', 'SCM_PICKING', 'SCM_PICKING_LINE', 'SCM_PACK_VERIFICATION', 'SCM_RELOCATION', 'SCM_RELOCATION_LINE',
    'SCM_STOCKTAKE', 'SCM_STOCKTAKE_LINE', 'SCM_DISPOSAL_WORK', 'SCM_DISPOSAL_WORK_LINE', 'SCM_SET_WORK', 'SCM_SET_WORK_STANDARD',
    # 생산·소싱 (차수-2 A)
    'SCM_SUPPLIER', 'SCM_SUPPLIER_BANK_ACCOUNT', 'SCM_CARGO_LOSS_CLAIM', 'SCM_MATERIAL', 'SCM_STYLE_BOM', 'SCM_MATERIAL_PRICE', 'SCM_MATERIAL_LEDGER', 'SCM_MATERIAL_STOCK', 'SCM_STYLE_TARGET_COST',
    'SCM_SET_COST_ALLOCATION', 'SCM_PRODUCTION_PLAN', 'SCM_PURCHASE_ORDER', 'SCM_PURCHASE_ORDER_LINE', 'SCM_PURCHASE_ORDER_CHANGE',
    'SCM_PURCHASE_ORDER_DOCUMENT', 'SCM_DELIVERY_CONFIRMATION', 'SCM_DELIVERY_RECEIPT', 'SCM_FACTORY_INSPECTION', 'SCM_VENDOR_RETURN',
    'SCM_EXCHANGE_RATE', 'SCM_CARGO_SHIPMENT', 'SCM_CARGO_SHIPMENT_ITEM', 'SCM_RECEIPT_COST', 'SCM_LANDED_COST_CHARGE', 'SCM_PURCHASE_LEDGER',
    'SCM_SUPPLIER_PAYMENT', 'SCM_PRODUCTION_SCHEDULE', 'SCM_COLOR_LOT_INSPECTION', 'SCM_COLOR_SWATCH', 'SCM_SEASON_PLAN',
    # 정산 (차수-2 A)
    'SCM_SETTLEMENT_REVENUE_LEDGER', 'SCM_SETTLEMENT_MONTHLY_REVENUE', 'SCM_SETTLEMENT_FREIGHT_COST_ALLOCATION', 'SCM_SETTLEMENT_ITEM_MONTHLY_COST',
    'SCM_SETTLEMENT_ADJUSTMENT_LEDGER', 'SCM_SETTLEMENT_ADJUSTMENT_REQUEST', 'SCM_SETTLEMENT_CLOSING_REOPENING', 'CLM_POST_SALE_REFUND_DETAIL', 'SCM_SETTLEMENT_EXTERNAL_FILE', 'SCM_SETTLEMENT_EXTERNAL_FILE_LINE', 'SCM_SETTLEMENT_PG_TRANSACTION',
    'SCM_SETTLEMENT_PG_PAYOUT', 'SCM_SETTLEMENT_PG_FEE_CONTRACT', 'SCM_SETTLEMENT_BANK_TRANSACTION', 'SCM_SETTLEMENT_RECONCILIATION_RUN',
    'SCM_SETTLEMENT_RECONCILIATION_DIFFERENCE', 'SCM_SETTLEMENT_AFFILIATE', 'SCM_SETTLEMENT_AFFILIATE_PAYOUT', 'SCM_SETTLEMENT_MONTHLY_CLOSING',
    'SCM_SETTLEMENT_MONTHLY_BALANCE', 'SCM_SETTLEMENT_MONTHLY_VAT', 'SCM_SETTLEMENT_JOURNAL_SUMMARY', 'SCM_SETTLEMENT_OPENING_BALANCE',
)
PLAN = {**{t: '2차' for t in P2}, **{t: '3차' for t in P3}, **{t: '4차' for t in P4}}
assert len(PLAN) == len(P2) + len(P3) + len(P4), '두 차수에 들어간 테이블이 있음'
# 정책명세 글자 색 (차수-9 B): 1차 초록은 그대로, 2·3·4차는 차수마다 한 색
COLOR = {'1차': '#1a7f37', '2차': '#1f4e9e', '3차': '#8a4b08', '4차': '#6f42c1'}
LATER = ('2차', '3차', '4차')


def phase_of(table, first=None):
    """1차 테이블은 각 도메인 PHASE(first)에 있으면 '1차', 아니면 이 표의 차수."""
    if first is not None and str(first.get(table, '')).startswith('1차'): return '1차'
    assert table in PLAN, f'차수 계획표에 없는 테이블: {table}'
    return PLAN[table]


def later(phase):
    """'n차 생성 (m차 사용)'·FK 제약 차수 계산용: 늦은 차수 (차수-8 A)."""
    return max(phase, key=lambda p: int(p[0])) if isinstance(phase, (list, tuple)) else phase


def earliest(phases):
    """여러 곳에서 쓰는 값·그룹의 차수: 가장 빠른 차수 (3단계 운영 기반, 2026-12-15). 'n차 생성 (m차 사용)' 같은 문자열은 앞 숫자로 센다."""
    ps = [str(p) for p in phases]
    return min(ps, key=lambda p: int(p[0])) if ps else '2차'


def check():
    """모든 도메인의 1차가 아닌 테이블이 표에 하나씩 있는지 확인한다."""
    import os, sys
    here = os.path.dirname(os.path.abspath(__file__)); sys.path.insert(0, os.path.join(here, '..', 'ddl'))
    import model as M
    seen = set()
    for f in ['cols', 'prd', 'ord', 'pay', 'inv', 'dlv', 'sys', 'ntf', 'adm', 'bat', 'common', 'stat', 'wms', 'clm', 'cs', 'prm', 'dsp', 'rvw', 'stl', 'sou']:
        m = M._load(f); ph = M._load('cols', 'order.py').PHASE if f == 'cols' else getattr(m, 'PHASE', {})
        for t in (t['t'] for t in m.T):
            if str(ph.get(t, '')).startswith('1차'): assert t not in PLAN, f'1차 테이블이 계획표에 있음: {t}'; continue
            seen.add(t); assert t in PLAN, f'계획표에 없음: {f} {t}'
    extra = set(PLAN) - seen
    assert not extra, f'없는 테이블: {sorted(extra)}'
    return {p: sum(1 for v in PLAN.values() if v == p) for p in LATER}


if __name__ == '__main__':
    print(check())

# 정의서·정책명세 안내 문장 (차수-1 B, 도메인 렌더러가 "나머지는 2차" 자리에 쓴다)
NOTE = ('나머지는 차수 계획표(`tools/pdfgen/util/phase_plan.py`, 차수-1~차수-11, 2026-12-13)의 2차(쇼핑몰 완성), '
        '3차(마케팅·고객 응대), 4차(공급망·정산)다')
NOTE_HTML = NOTE.replace('`tools/pdfgen/util/phase_plan.py`', '<code>tools/pdfgen/util/phase_plan.py</code>')  # il()을 거치지 않는 HTML 문장용
POLICY_NOTE = ('1차가 아닌 항은 차수 계획표(차수-1~차수-11, 2026-12-13)에 따라 파란 글자가 2차(쇼핑몰 완성), '
               '갈색 글자가 3차(마케팅·고객 응대), 보라 글자가 4차(공급망·정산)다 (차수-9 B). 이 항들은 설계이고, 아직 만들지 않은 기능이다.')


def tphase(table, first):
    """도메인 렌더러의 테이블 차수: first(도메인 PHASE)가 1차면 '1차', 아니면 계획표 (차수-1 B)."""
    return '1차' if str(first.get(table, '')).startswith('1차') else PLAN[table]


def name_note(table):
    """ERD 상자의 이름 표시 (2026-12-25): 1차 테이블 이름은 공통 명명 정책(NS-1~NS-116)으로 확정해 DB에 만들었고, 2~4차는 아직 후보다."""
    if table not in PLAN: return ''
    return f', {PLAN[table]}' + ('' if table.startswith('MBR_') else ', 이름 후보')  # 회원은 2차 이후 테이블 이름도 설계 때 확정했다
