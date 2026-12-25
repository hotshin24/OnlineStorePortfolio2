# 장바구니의 DB 구현 (2차, 칸은 OC-15 B~OC-56 B·OC-251 A·OC-343 A·OC-352 A·OC-360 A로 확정된 25개, 지우는 규칙은 OC-389 A). data.py 끝에서 실행한다. 17번
# 문장은 data.py의 것을 쓰고, 여기서는 그 문장마다 SQL을 붙인다. util/p2_sql.py ord가 ddl/next/sql_ord.py로 옮긴다.
# 쿠폰 FK에 SET NULL을 걸지 않는다: CHECK(비회원은 쿠폰 없음)가 그 칸을 써서 MySQL이 거절한다 (MY-9 A). 쿠폰이나 기획전을 지우는 쪽이 칸을 먼저 비운다 (OC-343 A, OC-345 A)
P2_SQL = {}
_c2 = next(t for t in T if t['t'] == 'ORD_CART')
_c2['delete'] = ('물리 삭제 (회원 소유 목록, 선행 4). 결제가 끝나면 주문한 SKU의 행을 지우되, 주문한 뒤 다시 담거나 바꾼 행(`LAST_CART_ACTIVITY_AT` > 주문 일시)은 남긴다 (OC-389 A). '
  '보관 기간(회원 90일, 비회원 30일, 정책값 `ORDER_POLICY.CART_MEMBER_RETENTION`·`ORDER_POLICY.CART_GUEST_RETENTION`, OC-123)이 지나면 배치가 나눠서 삭제')
_CK = {0: [('CK', 'CK_ORD_CART_OWNER', '(MEMBER_ID IS NULL) <> (GUEST_CART_KEY_HASH IS NULL)')],
 1: [('CK', 'CK_ORD_CART_PRICE_DROP_NOTIFIED', '(PRICE_DROP_NOTIFIED_AT IS NULL) = (PRICE_DROP_NOTIFIED_PRICE_AMT IS NULL)')],
 2: [('CK', 'CK_ORD_CART_ADDED_SOURCE', "(ADDED_SOURCE_TYPE_CD = 'EXHIBITION') = (EXHIBITION_ID IS NOT NULL) AND (ADDED_SOURCE_TYPE_CD = 'CONTENT') = (DISPLAY_CONTENT_ID IS NOT NULL) AND (ADDED_SOURCE_TYPE_CD = 'AFFILIATE') = (AFFILIATE_ID IS NOT NULL)")],
 3: [('CK', 'CK_ORD_CART_GUEST_COUPON', 'GUEST_CART_KEY_HASH IS NULL OR SELECTED_MEMBER_COUPON_ID IS NULL')],
 4: [('CK', 'CK_ORD_CART_GUEST_RESTOCK', "GUEST_CART_KEY_HASH IS NULL OR RESTOCK_REQUESTED_YN = 'N'")],
 5: [('CK', 'CK_ORD_CART_SHIPMENT_EXPECTED', 'ADDED_SHIPMENT_EXPECTED_END_DT IS NULL OR (ADDED_SHIPMENT_EXPECTED_DT IS NOT NULL AND ADDED_SHIPMENT_EXPECTED_END_DT >= ADDED_SHIPMENT_EXPECTED_DT)')]}
assert len(_CK) == len(_c2['check'])
for _i, _s in enumerate(_c2['check']): P2_SQL['ORD_CART', 'ck', _s] = _CK[_i]
_IX = [[('UK', 'UK_ORD_CART_MEMBER_ID_SKU_ID', 'MEMBER_ID, SKU_ID')], [('UK', 'UK_ORD_CART_GUEST_CART_KEY_HASH_SKU_ID', 'GUEST_CART_KEY_HASH, SKU_ID')], [('UK', 'UK_ORD_CART_SELECTED_MEMBER_COUPON_ID', 'SELECTED_MEMBER_COUPON_ID')],
 [('IX', 'IX_ORD_CART_LAST_CART_ACTIVITY_AT', 'LAST_CART_ACTIVITY_AT')], [('IX', 'IX_ORD_CART_SKU_ID', 'SKU_ID')], [('IX', 'IX_ORD_CART_EXHIBITION_ID', 'EXHIBITION_ID'), ('IX', 'IX_ORD_CART_DISPLAY_CONTENT_ID', 'DISPLAY_CONTENT_ID')], [('IX', 'IX_ORD_CART_AFFILIATE_ID', 'AFFILIATE_ID')]]
assert len(_IX) == len(_c2['idx']); assert all(x[1] in s for s, v in zip(_c2['idx'], _IX) for x in v)
for _s, _v in zip(_c2['idx'], _IX): P2_SQL['ORD_CART', 'ix', _s] = _v
