# wms 2~4차 DDL 대응 파일. ROWS는 util/p2_sql.py wms가 wms/phase2.py에서 만든다. 손으로 고치지 않는다.
ROWS = {
    # 품목 코드는 FG + 숫자 4자리 (WC-104 A)
    ('SCM_FREEBIE_ITEM', 'ck', '7837367b56'): [('CK', 'CK_SCM_FREEBIE_ITEM_FREEBIE_ITEM_CD', "REGEXP_LIKE(FREEBIE_ITEM_CD, '^FG[0-9]{4}$', 'c')")],
    # 고지 가액 >= 0 (WC-113 A)
    ('SCM_FREEBIE_ITEM', 'ck', 'a89d26dff5'): [('CK', 'CK_SCM_FREEBIE_ITEM_FREEBIE_VALUE_AMT', 'FREEBIE_VALUE_AMT >= 0')],
    # 사용 여부 N ⇔ 중지 사유 NOT NULL. 사용 여부 Y이면 상세 사유도 NULL. 사유가 기타이면 상세 사유 NOT NULL (WC-123 A)
    ('SCM_FREEBIE_ITEM', 'ck', '0897886edd'): [('CK',
  'CK_SCM_FREEBIE_ITEM_ITEM_STOP_REASON',
  "(USE_YN = 'N') = (ITEM_STOP_REASON_CD IS NOT NULL) AND (USE_YN = 'N' OR ITEM_STOP_REASON_CN IS NULL) AND (ITEM_STOP_REASON_CD IS NULL OR ITEM_STOP_REASON_CD <> 'OTHER' OR ITEM_STOP_REASON_CN IS "
  'NOT NULL)')],
    # 미확인 ⇔ 확인 관리자와 확인 일시가 모두 NULL. 확인했으면 둘 다 NOT NULL (WC-274 A)
    ('SCM_FREEBIE_ITEM', 'ck', '83303a822f'): [('CK',
  'CK_SCM_FREEBIE_ITEM_KC_TARGET_VERIFIED',
  "(KC_CERTIFICATION_TARGET_CD = 'UNVERIFIED') = (KC_TARGET_VERIFIED_BY_ADMIN_USER_ID IS NULL) AND (KC_CERTIFICATION_TARGET_CD = 'UNVERIFIED') = (KC_TARGET_VERIFIED_AT IS NULL)")],
    # 사용 여부 Y이면 미확인이 아니고, 대상이면 인증번호 NOT NULL (WC-274 A)
    ('SCM_FREEBIE_ITEM', 'ck', '9741a8c43e'): [('CK', 'CK_SCM_FREEBIE_ITEM_KC_BEFORE_USE', "USE_YN = 'N' OR KC_CERTIFICATION_TARGET_CD = 'NOT_TARGET' OR (KC_CERTIFICATION_TARGET_CD = 'TARGET' AND KC_CERTIFICATION_NO IS NOT NULL)")],
    # 인증번호를 바꾸면 판단을 미확인으로 되돌리고 사용을 멈춘다. 다시 확인해야 줄 수 있다 (WC-274 A의 유효성 조건)
    ('SCM_FREEBIE_ITEM', 'ck', '970b2c5480'): [('APP', '인증번호를 바꾸면 판단을 미확인으로 되돌리고 사용을 멈춘다. 다시 확인해야 줄 수 있다 (WC-274 A의 유효성 조건)'), ('BATCH', '인증번호를 바꾸면 판단을 미확인으로 되돌리고 사용을 멈춘다. 다시 확인해야 줄 수 있다 (WC-274 A의 유효성 조건)')],
    # 사용 여부 N인 품목은 새 사은품 행사, 새 현재고 행, 새 주문 사은품에 쓰지 않는다. 가리키는 행이 있으면 삭제하지 않는다 (WC-123 A, WC-124 A)
    ('SCM_FREEBIE_ITEM', 'ck', '7a9bffda9d'): [('APP', '사용 여부 N인 품목은 새 사은품 행사, 새 현재고 행, 새 주문 사은품에 쓰지 않는다. 가리키는 행이 있으면 삭제하지 않는다 (WC-123 A, WC-124 A)'),
 ('BATCH', '사용 여부 N인 품목은 새 사은품 행사, 새 현재고 행, 새 주문 사은품에 쓰지 않는다. 가리키는 행이 있으면 삭제하지 않는다 (WC-123 A, WC-124 A)')],
    # UK UK_SCM_FREEBIE_ITEM_FREEBIE_ITEM_CD (FREEBIE_ITEM_CD) (재사용 금지, WC-104 A)
    ('SCM_FREEBIE_ITEM', 'ix', '2a99d52539'): [('UK', 'UK_SCM_FREEBIE_ITEM_FREEBIE_ITEM_CD', 'FREEBIE_ITEM_CD')],
    # UK UK_SCM_FREEBIE_ITEM_BARCODE_VAL (BARCODE_VAL) (NULL은 여러 행, WC-105 A)
    ('SCM_FREEBIE_ITEM', 'ix', '9de2f6b3f9'): [('UK', 'UK_SCM_FREEBIE_ITEM_BARCODE_VAL', 'BARCODE_VAL')],
    # IX IX_SCM_FREEBIE_ITEM_DEFAULT_VENDOR_ID (DEFAULT_VENDOR_ID) (FK, WC-118 A)
    ('SCM_FREEBIE_ITEM', 'ix', '323259a0ef'): [('IX', 'IX_SCM_FREEBIE_ITEM_DEFAULT_VENDOR_ID', 'DEFAULT_VENDOR_ID')],
    # IX IX_SCM_FREEBIE_ITEM_KC_TARGET_VERIFIED_BY_ADMIN_USER_ID (KC_TARGET_VERIFIED_BY_ADMIN_USER_ID) (FK)
    ('SCM_FREEBIE_ITEM', 'ix', '47fc089769'): [('IX', 'IX_SCM_FREEBIE_ITEM_KC_TARGET_VERIFIED_BY_ADMIN_USER_ID', 'KC_TARGET_VERIFIED_BY_ADMIN_USER_ID')],
}
COL = {}
GEN = {}
TABLE = {}
