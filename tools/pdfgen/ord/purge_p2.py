"""주문 2차 표(비회원 주문 상세, 주문 부가 정보)를 주문 삭제와 개인정보 파기에 넣는 단계 (15번).
10년 삭제: ddl/next/purge.py의 STEPS. 개인정보 파기: ddl/next/procs.py의 V207. 결제하지 않은 주문의 30일 삭제: 문의 단계(cs/purge_p3.py)를 담은 글에 더한다.
파기는 주문 상세와 같은 트랜잭션이고 보유 기간도 주문 상세를 따른다 (OC-133 B)."""
_DEL = "DELETE FROM ORD_GUEST_ORDER_DETAIL WHERE ORDER_ID = {0};\n{1}DELETE FROM ORD_ORDER_SUPPLEMENT WHERE ORDER_ID = {0};\n"
STEPS = [('비회원 주문 상세와 주문 부가 정보', 'BEFORE_ORDER', '2차', 'OC-133 B, OC-390 A, OC-393 A', '\n  ' + _DEL.format('p_order', '  '))]
_BY = "UPDATED_BY_TYPE_CD = 'BATCH', UPDATED_BY = 'ORD_PII_PURGE', UPDATED_AT = NOW(6)"
PII_SLOT = '              SET v_orders = v_orders + 1;\n'
PII_SQL = f"""
              UPDATE ORD_GUEST_ORDER_DETAIL
                 SET ORDERER_NM = NULL, ORDERER_MOBILE_PHONE_NUMBER_ENC = NULL, ORDERER_MOBILE_PHONE_NUMBER_HASH = NULL, ORDERER_EMAIL_ENC = NULL,
                     GUEST_IDENTITY_CI_HASH = NULL, GUEST_IDENTITY_VERIFICATION_PROVIDER_CD = NULL, GUEST_IDENTITY_VERIFICATION_TRANSACTION_NO = NULL, GUEST_IDENTITY_VERIFIED_AT = NULL,
                     GUEST_ORDER_PASSWORD_HASH = NULL, GUEST_CART_KEY_HASH = NULL, PII_PURGED_AT = NOW(6), {_BY}
               WHERE ORDER_ID = v_id AND PII_PURGED_AT IS NULL;
              UPDATE ORD_ORDER_SUPPLEMENT
                 SET GIFT_RECIPIENT_NM = NULL, GIFT_RECIPIENT_MOBILE_PHONE_NUMBER_ENC = NULL, GIFT_RECIPIENT_MOBILE_PHONE_NUMBER_HASH = NULL, GIFT_MESSAGE_CN = NULL, GIFT_ACCEPT_TOKEN_HASH = NULL,
                     PII_PURGED_AT = COALESCE(PII_PURGED_AT, NOW(6)), {_BY}
               WHERE ORDER_ID = v_id;
"""
EXPIRED_SLOT = '                DELETE FROM ORD_MEMBER_ORDER_DETAIL WHERE ORDER_ID = v_id;\n'
EXPIRED_SQL = '                ' + _DEL.format('v_id', '                ')
