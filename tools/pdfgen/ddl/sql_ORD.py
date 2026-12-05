# ORD DDL 대응 파일 (구현 결정 IM-10 A, IM-11 A). ddl/gen.py --stub이 키를 더하고, 값은 손으로 적는다.
# 값: [('CK', 이름, 식) | ('UK'|'IX', 이름, '컬럼, 컬럼' 또는 '(식)') | ('FK', 이름, '컬럼', 부모 테이블, '부모 컬럼')
#      | ('APP'|'BATCH'|'NOTE', 설명) | ('AUTO', 설명)] 의 목록. None = 아직 안 옮김. APP 앱 검사, BATCH 매일 검증, NOTE 설명, AUTO 다른 칸에서 만듦.
# 키 해시는 정의서 문장 sha1 앞 10자라, 문장이 바뀌면 새 키가 생기고 옛 키는 --stub 출력에 "사라진 키"로 나온다.
ROWS = {
    # PAYMENT_AMT = PRODUCT_TOTAL_AMT − COUPON_DISCOUNT_AMT − PROMOTION_DISCOUNT_AMT − GRADE_DISCOUNT_AMT − EMPLOYEE_DISCOUNT_
    # AMT − POINT_USED_AMT − DEPOSIT_USED_AMT + BASE_DELIVERY_FEE_AMT + REMOTE_AREA_DELIVERY_FEE_AMT − DELIVERY_FEE_DISCOUNT_A
    # MT (6-1 A)
    ('ORD_ORDER', 'ck', '25b1700588'): None,
    # DELIVERY_FEE_DISCOUNT_AMT <= BASE_DELIVERY_FEE_AMT + REMOTE_AREA_DELIVERY_FEE_AMT (6-6 A)
    ('ORD_ORDER', 'ck', 'a583411bb8'): None,
    # COUPON_DISCOUNT_AMT + PROMOTION_DISCOUNT_AMT + GRADE_DISCOUNT_AMT + EMPLOYEE_DISCOUNT_AMT <= PRODUCT_TOTAL_AMT (OC-98 A)
    ('ORD_ORDER', 'ck', '489a971f34'): None,
    # GUEST_ORDER_YN = Y이면 GRADE_DISCOUNT_AMT, EMPLOYEE_DISCOUNT_AMT, POINT_USED_AMT, DEPOSIT_USED_AMT = 0 (주문 당시 기준, 연결과 무관, 
    # OC-98 A)
    ('ORD_ORDER', 'ck', '90cd6b1d01'): None,
    # DELIVERY_FEE_DISCOUNT_AMT > 0 ⇔ DELIVERY_FEE_DISCOUNT_REASON_CD NOT NULL (OC-93 A)
    ('ORD_ORDER', 'ck', '99ffd67972'): None,
    # (DELIVERY_FEE_DISCOUNT_REASON_CD IS NOT NULL AND DELIVERY_FEE_DISCOUNT_REASON_CD = 'COUPON') ⇔ DELIVERY_FEE_MEMBER_COUPO
    # N_ID IS NOT NULL (OC-93 A). 사유가 NULL(할인 없음)이면 왼쪽이 거짓이라 쿠폰 ID도 NULL이어야 한다. IS NOT NULL을 함께 써서 사유 NULL에서 조건이 UNKNOWN으로 통과하
    # 지 않게 한다 (OC-304 A, 지시 규칙 4)
    ('ORD_ORDER', 'ck', '6e8334146d'): None,
    # DELIVERY_FEE_DISCOUNT_REASON_CD = 'FREE_THRESHOLD'이면 FREE_DELIVERY_THRESHOLD_AMT NOT NULL (OC-98 A)
    ('ORD_ORDER', 'ck', '7ad783d486'): None,
    # PG_TAXABLE_AMT + PG_TAX_EXEMPT_AMT = PAYMENT_AMT (6-7 A, OC-19 A)
    ('ORD_ORDER', 'ck', 'f167de15b3'): None,
    # PG_VAT_AMT = TRUNCATE(PG_TAXABLE_AMT / 11, 0) (10/110, 원 미만 버림, 6-7 A, OC-98 A)
    ('ORD_ORDER', 'ck', '0ff69e48d6'): None,
    # HOLD_AT NOT NULL ⇔ HOLD_REASON_CD NOT NULL (마지막 보류 기록, 7-6 A, OC-72 A)
    ('ORD_ORDER', 'ck', 'a7b97a319c'): None,
    # HOLD_RELEASED_AT NOT NULL ⇔ HOLD_RELEASE_REASON_CD NOT NULL (마지막 해제 기록, OC-124 C)
    ('ORD_ORDER', 'ck', '61f384acf3'): None,
    # HOLD_RELEASED_AT이 NULL이면 HOLD_RELEASED_ADMIN_ID NULL. HOLD_RELEASE_REASON_CD = ORDER_CLOSED이면 HOLD_RELEASED_ADMIN_ID NUL
    # L (자동 해제, OC-124 C). 사유가 NULL(해제 전)이면 두 번째 조건은 통과한다
    ('ORD_ORDER', 'ck', 'ec44c7d8f9'): None,
    # HOLD_RELEASED_AT NOT NULL이면 HOLD_AT NOT NULL이고 HOLD_RELEASED_AT >= HOLD_AT (OC-72 A). 보류 중(HOLD_YN = Y)이면 사유·보류 일시가 있고 해
    # 제 일시는 없다는 조건은 생성 컬럼 정의와 이 두 CHECK로 성립한다
    ('ORD_ORDER', 'ck', 'aefbdd3fb6'): None,
    # ORDER_STATUS_CD = 'PAYMENT_EXPIRED' ⇔ PAYMENT_EXPIRED_AT NOT NULL (OC-68 A)
    ('ORD_ORDER', 'ck', 'f5d364c8d7'): None,
    # ORDER_STATUS_CD가 결제 대기·결제 만료가 아니면 ⇔ PAYMENT_COMPLETED_AT NOT NULL (OC-68 A). 두 조건으로 결제 완료·만료 일시가 함께 채워지지 않는다
    ('ORD_ORDER', 'ck', 'd4b1c64fd5'): None,
    # PAYMENT_DUE_AT > ORDERED_AT (OC-68 A)
    ('ORD_ORDER', 'ck', '62a57ced87'): None,
    # TAX_INVOICE_REQUESTED_YN = Y ⇔ TAX_INVOICE_REQUESTED_AT NOT NULL (OC-25 B)
    ('ORD_ORDER', 'ck', '9490416593'): None,
    # GUEST_ORDER_YN = N이면 MEMBER_ID NOT NULL (OC-31 B. 비회원 전용 컬럼 조건은 ORD_GUEST_ORDER_DETAIL의 테이블 간 조건, OC-131 A, OC-228 C)
    ('ORD_ORDER', 'ck', '10334e5663'): None,
    # MINOR_ORDER_YN = Y이면 GUEST_ORDER_YN = N (OC-120 A. 성년 도달일 조건은 ORD_ORDER_SUPPLEMENT의 테이블 간 조건, OC-131 A)
    ('ORD_ORDER', 'ck', '6fbf247cc5'): None,
    # UK UK_ORD_ORDER_ORDER_NO
    ('ORD_ORDER', 'ix', '4cf6be40e4'): None,
    # IX IX_ORD_ORDER_HOLD_RELEASED_ADMIN_ID (FK, OC-306 A)
    ('ORD_ORDER', 'ix', '099e3b6124'): None,
    # 테이블 간 조건 (OC-267 A): 회원 주문 상세 ORDER_GRADE_FREE_SHIPPING_YN = Y이고 배송비 할인이 있으면 사유는 GRADE_BENEFIT, 사유가 GRADE_BENEFIT이면 그 값이
    #  Y (애플리케이션 검사 + 매일 검증 배치)
    ('ORD_ORDER', 'ix', 'b5e8062cb3'): None,
    # IX IX_ORD_ORDER_ORDERED_AT (10년 삭제 배치, OC-254 A, 반영 때 더한 제안)
    ('ORD_ORDER', 'ix', 'f8211c5ea4'): None,
    # UK UK_ORD_ORDER_ORDER_REQUEST_KEY_VAL
    ('ORD_ORDER', 'ix', '94902343ec'): None,
    # IX IX_ORD_ORDER_MEMBER_ID_ORDERED_AT (회원 주문 목록. 고객 주문 목록은 기간 선택 필수: 기본 최근 3개월, 최대 기간은 정책값, OC-90 A)
    ('ORD_ORDER', 'ix', '8261cb8f58'): None,
    # IX IX_ORD_ORDER_PAYMENT_PENDING_DUE_AT (만료 배치, 함수 인덱스 ((CASE WHEN ORDER_STATUS_CD = 'PAYMENT_PENDING' THEN PAYMENT_DUE_A
    # T END)), 결제 대기 행만 값, OC-70 A, OC-78 A)
    ('ORD_ORDER', 'ix', 'a7d1163ad3'): None,
    # IX IX_ORD_ORDER_ORIGINAL_ORDER_ID (원주문 연결 조회, FK 없음, OC-77 B, OC-78 A)
    ('ORD_ORDER', 'ix', '04b885049b'): None,
    # IX IX_ORD_ORDER_ORDER_STATUS_CD_ORDERED_AT (관리자 상태별 목록, 기간 조건 필수, OC-82 A)
    ('ORD_ORDER', 'ix', '1b919a314b'): None,
    # IX IX_ORD_ORDER_HOLD_REASON_CD (보류 목록, 함수 인덱스 ((CASE WHEN HOLD_AT IS NOT NULL AND HOLD_RELEASED_AT IS NULL THEN HOLD_REA
    # SON_CD END)), 보류 중인 행만 값, HOLD_YN과 같은 식, OC-75 A, OC-78 A)
    ('ORD_ORDER', 'ix', 'c7a50b4d62'): None,
    # 테이블 간 조건 (OC-131 A): 모든 주문에 ORD_ORDER_DETAIL 행이 1개 있다. 주문을 만드는 트랜잭션에서 함께 만든다 (OC-130 B)
    ('ORD_ORDER', 'ix', '0d581a6c48'): None,
    # 테이블 간 조건 (OC-131 A, OC-229 A): GUEST_ORDER_YN = N이면 ORD_MEMBER_ORDER_DETAIL 행, Y이면 ORD_GUEST_ORDER_DETAIL 행이 1개 있고 다른 쪽 
    # 행은 없다 (OC-228 C)
    ('ORD_ORDER', 'ix', '2bc356c40c'): None,
    # 테이블 간 조건 (OC-131 A): GIFT_ORDER_YN, MINOR_ORDER_YN 중 하나라도 Y이면 ORD_ORDER_SUPPLEMENT 행이 있다. 부가 정보 행이 있으면 두 여부 중 하나가 Y이거나 사
    # 은품(FREEBIE_ITEM_ID)이 있다 (OC-129 A, OC-141 A, OC-228 C)
    ('ORD_ORDER', 'ix', '41741dbdb4'): None,
    # ORDER_CONTENT_CONFIRMED_AT NOT NULL ⇔ APPLIED_TERMS_VER NOT NULL (OC-120 A)
    ('ORD_ORDER_DETAIL', 'ck', 'b97bfd4360'): None,
    # CONTRACT_DOCUMENT_ISSUED_AT NOT NULL ⇔ CONTRACT_DOCUMENT_TEMPLATE_VER, CONTRACT_DOCUMENT_CHANNEL_CD NOT NULL (OC-119 A, 
    # OC-120 A)
    ('ORD_ORDER_DETAIL', 'ck', '0e9be780ff'): None,
    # ENTRANCE_ACCESS_ENC NOT NULL이면 ENTRANCE_ACCESS_METHOD_CD IN ('PASSWORD', 'OTHER') (파기 뒤에는 암호문만 NULL, OC-100 A)
    ('ORD_ORDER_DETAIL', 'ck', 'b229ef1a08'): None,
    # IX IX_ORD_ORDER_DETAIL_DELIVERY_ADDRESS_HASH
    ('ORD_ORDER_DETAIL', 'ix', 'bec38618c0'): None,
    # IX IX_ORD_ORDER_DETAIL_CONTRACT_DOCUMENT_UNISSUED (서면 미교부 주문, 함수 인덱스 ((CASE WHEN CONTRACT_DOCUMENT_ISSUED_AT IS NULL THE
    # N ORDER_ID END)). 결제 완료 여부는 ORD_ORDER와 조인해 거른다(결제 대기·만료 주문도 담기지만 만료 주문은 정책값 일수 뒤 지워진다), OC-117 A, OC-131 A)
    ('ORD_ORDER_DETAIL', 'ix', '3affdda8d7'): None,
    # IX IX_ORD_ORDER_DETAIL_RECIPIENT_MOBILE_PHONE_NUMBER_HASH (수령인 권리 요청, OC-101 A)
    ('ORD_ORDER_DETAIL', 'ix', '1d62c729ff'): None,
    # IX IX_ORD_ORDER_DETAIL_PII_RETENTION_END_DT (파기 배치, OC-78 A, OC-133 B)
    ('ORD_ORDER_DETAIL', 'ix', '5dfcb56b43'): None,
    # 테이블 간 조건 (OC-131 A): ORD_ORDER.ORDER_STATUS_CD가 결제 대기·결제 만료가 아니면 ORDER_CONTENT_CONFIRMED_AT NOT NULL (3-7 A)
    ('ORD_ORDER_DETAIL', 'ix', '0a1c6058de'): None,
    # 테이블 간 조건 (OC-131 A): ORDER_CONTENT_CONFIRMED_AT <= ORD_ORDER.PAYMENT_COMPLETED_AT (둘 다 있을 때, 결제 전 확인, OC-120 A)
    ('ORD_ORDER_DETAIL', 'ix', 'c64b804c34'): None,
    # 테이블 간 조건 (OC-131 A): ORD_ORDER.REMOTE_AREA_DELIVERY_FEE_AMT > 0 ⇔ REMOTE_AREA_CD NOT NULL이고 'NONE'이 아님 (OC-98 A)
    ('ORD_ORDER_DETAIL', 'ix', '0c50f3e093'): None,
    # 테이블 간 조건 (OC-131 A): (ORD_ORDER.GIFT_ORDER_YN = N 또는 ORD_ORDER_SUPPLEMENT.GIFT_ACCEPTED_AT NOT NULL)이고 PII_PURGED_AT IS 
    # NULL이면 수령인 이름, 수령인 휴대폰 암호문·해시, 우편번호, 도로명 주소, 법정동 코드, 수령 장소, 도서산간 구분 NOT NULL. 상세 주소는 회원 쪽도 선택이라 빼고, 공동현관·배송 요청은 일찍 지우는 값
    # 이라 뺀다 (선행 7, OC-84 A와 같은 형식, OC-103 A)
    ('ORD_ORDER_DETAIL', 'ix', 'd95e69477d'): None,
    # ORDER_MANUAL_GRADE_YN = Y ⇔ ORDER_MANUAL_GRADE_END_DT NOT NULL (OC-264 A)
    ('ORD_MEMBER_ORDER_DETAIL', 'ck', 'ad998b5054'): None,
    # ORDER_MEMBER_TYPE_CD = VIP_MANUAL ⇔ ORDER_MANUAL_VIP_END_DT NOT NULL (OC-264 A)
    ('ORD_MEMBER_ORDER_DETAIL', 'ck', 'd0b519ef07'): None,
    # ORDER_INFLUENCER_QUALIFICATION_END_DT NOT NULL이면 ORDER_MEMBER_TYPE_CD = INFLUENCER (OC-264 A)
    ('ORD_MEMBER_ORDER_DETAIL', 'ck', 'c824179664'): None,
    # ORDER_EMPLOYEE_YN, ORDER_COUPON_POINT_RESTRICTED_YN, ORDER_RECENT_TWELVE_MONTH_PURCHASE_CONFIRMED_AMT는 모두 NULL이거나 모두 NOT
    #  NULL (같은 2차 테이블에서 함께 복사, OC-264 A, 반영 때 더한 제안)
    ('ORD_MEMBER_ORDER_DETAIL', 'ck', 'eb147edb1c'): None,
    # ORDER_EMPLOYEE_REVERIFICATION_DUE_DT NOT NULL ⇔ (ORDER_EMPLOYEE_YN IS NOT NULL AND ORDER_EMPLOYEE_YN = Y). 임직원 여부가 NULL이
    # 면 기한도 NULL (OC-264 A)
    ('ORD_MEMBER_ORDER_DETAIL', 'ck', 'c325928663'): None,
    # (ORDER_EMPLOYEE_YN IS NOT NULL AND ORDER_EMPLOYEE_YN = Y) ⇔ EMPLOYEE_ANNUAL_DISCOUNT_LIMIT_ID, ORDER_EMPLOYEE_ANNUAL_LIM
    # IT_AMT, EMPLOYEE_USED_BEFORE_ORDER_AMT, EMPLOYEE_DISCOUNT_RESULT_CD 모두 NOT NULL. 아니면(N 또는 NULL) 4개 모두 NULL (OC-265 A)
    ('ORD_MEMBER_ORDER_DETAIL', 'ck', 'fa574e0b26'): None,
    # EMPLOYEE_USED_BEFORE_ORDER_AMT IS NULL OR (ORDER_EMPLOYEE_ANNUAL_LIMIT_AMT IS NOT NULL AND EMPLOYEE_USED_BEFORE_ORDER_AM
    # T <= ORDER_EMPLOYEE_ANNUAL_LIMIT_AMT) (OC-265 A)
    ('ORD_MEMBER_ORDER_DETAIL', 'ck', 'db0911053a'): None,
    # GRADE_DISCOUNT_RESULT_CD = ALL_EXCLUDED이면 GRADE_DISCOUNT_BASE_AMT = 0, IN (APPLIED, PARTIALLY_EXCLUDED)이면 GRADE_DISCOUNT
    # _BASE_AMT > 0 (OC-266 A)
    ('ORD_MEMBER_ORDER_DETAIL', 'ck', '6cc74366f5'): None,
    # GRADE_DISCOUNT_RESULT_CD = NO_GRADE_BENEFIT이면 ORDER_GRADE_DISCOUNT_RT = 0 (OC-266 A, 반영 때 더한 제안)
    ('ORD_MEMBER_ORDER_DETAIL', 'ck', '67e7fe6a8a'): None,
    # GRADE_POINT_RESULT_CD = NO_BASE_AMOUNT이면 GRADE_POINT_BASE_AMT = 0 (OC-266 A)
    ('ORD_MEMBER_ORDER_DETAIL', 'ck', '1e6136c440'): None,
    # GRADE_POINT_RESULT_CD = NO_GRADE_BENEFIT이면 ORDER_GRADE_POINT_ACCUMULATION_RT = 0 (OC-266 A, 반영 때 더한 제안)
    ('ORD_MEMBER_ORDER_DETAIL', 'ck', 'ec350ae699'): None,
    # GRADE_POINT_RESULT_CD = RESTRICTED이면 ORDER_COUPON_POINT_RESTRICTED_YN IS NOT NULL AND ORDER_COUPON_POINT_RESTRICTED_YN =
    #  Y (OC-266 A, 반영 때 더한 제안)
    ('ORD_MEMBER_ORDER_DETAIL', 'ck', 'a0f9b255f8'): None,
    # 체형 6개 중 하나라도 NOT NULL이면 ORDER_BODY_CONSENT_ID NOT NULL (OC-268 A)
    ('ORD_MEMBER_ORDER_DETAIL', 'ck', '56355ad5cc'): None,
    # BODY_SNAPSHOT_PURGED_AT NOT NULL이면 체형 6개와 ORDER_BODY_CONSENT_ID 모두 NULL (OC-268 A)
    ('ORD_MEMBER_ORDER_DETAIL', 'ck', '94c9df3369'): None,
    # IX IX_ORD_MEMBER_ORDER_DETAIL_ORDER_GRADE_ID (등급 기준 FK, OC-261 A)
    ('ORD_MEMBER_ORDER_DETAIL', 'ix', '70a74ddb01'): None,
    # IX IX_ORD_MEMBER_ORDER_DETAIL_EMPLOYEE_ANNUAL_DISCOUNT_LIMIT_ID (임직원 한도 FK, OC-265 A)
    ('ORD_MEMBER_ORDER_DETAIL', 'ix', '07db4f844b'): None,
    # IX IX_ORD_MEMBER_ORDER_DETAIL_ORDER_BODY_CONSENT_ID (동의 FK, 철회 때 대상 주문 찾기, OC-268 A)
    ('ORD_MEMBER_ORDER_DETAIL', 'ix', 'bf9492aa42'): None,
    # 테이블 간 조건 (OC-131 A, OC-229 A): ORD_ORDER.GUEST_ORDER_YN = N ⇔ 이 행이 있다. 비회원 주문에는 이 행이 없다 (나중에 회원에 연결해도, OC-230 A)
    ('ORD_MEMBER_ORDER_DETAIL', 'ix', '4f52c2d4b3'): None,
    # 테이블 간 조건 (OC-266 A): 주문 GRADE_DISCOUNT_AMT = 주문 상품 등급 할인 합, 등급 할인 대상 금액·할인율과 맞음 (애플리케이션 검사 + 매일 검증 배치)
    ('ORD_MEMBER_ORDER_DETAIL', 'ix', '4e020413e3'): None,
    # UNIT_PRICE_AMT = SALE_PRICE_AMT + SKU_EXTRA_PRICE_AMT, SALE_PRICE_AMT <= LIST_PRICE_AMT (5-2 C)
    ('ORD_ORDER_ITEM', 'ck', '16a5f2155b'): None,
    # PRODUCT_AMT = UNIT_PRICE_AMT × ORDER_QTY
    ('ORD_ORDER_ITEM', 'ck', 'c572e0cacb'): None,
    # ITEM_PAYMENT_AMT >= 0 (6-1 A. 결제 분담액 식은 테이블 간 조건, OC-231 A)
    ('ORD_ORDER_ITEM', 'ck', '793b0a5376'): None,
    # WITHDRAWAL_RESTRICTION_CD와 WITHDRAWAL_RESTRICTION_NOTICE_CN은 함께 NULL이거나 함께 NOT NULL (5-9 A)
    ('ORD_ORDER_ITEM', 'ck', '059bf18126'): None,
    # COLOR_CD REGEXP '^[A-Z0-9]{2,4}$' (utf8mb4_bin이라 대소문자를 구분, 상품 PRD_COLOR CHECK와 같음, OC-330 A)
    ('ORD_ORDER_ITEM', 'ck', '51b0b55967'): None,
    # EMPLOYEE_PURCHASE_MARKET_PRICE_AMT NOT NULL이면 EMPLOYEE_PURCHASE_MARKET_PRICE_AMT >= ITEM_PAYMENT_AMT (OC-28 A)
    ('ORD_ORDER_ITEM', 'ck', '36fa5283a8'): None,
    # ADDED_SOURCE_TYPE_CD에 맞는 FK 하나만 NOT NULL: EXHIBITION → EXHIBITION_ID, CONTENT → DISPLAY_CONTENT_ID, AFFILIATE → AFFILIAT
    # E_ID, DIRECT → 셋 다 NULL (OC-34 B, OC-36 B)
    ('ORD_ORDER_ITEM', 'ck', '39eb91400a'): None,
    # UK UK_ORD_ORDER_ITEM_ORDER_ID_SKU_ID (4-2 A)
    ('ORD_ORDER_ITEM', 'ix', '2470778fe5'): None,
    # UK UK_ORD_ORDER_ITEM_ORDER_ID_ORDER_ITEM_SN
    ('ORD_ORDER_ITEM', 'ix', 'f50689bf12'): None,
    # UK UK_ORD_ORDER_ITEM_ORDER_ITEM_NO
    ('ORD_ORDER_ITEM', 'ix', '72d8f5c0b1'): None,
    # UK UK_ORD_ORDER_ITEM_ORDER_ITEM_ID_ORDER_QTY (주문 상품 상세 복합 FK의 대상, OC-243 A)
    ('ORD_ORDER_ITEM', 'ix', 'a419e9bf2f'): None,
    # UK UK_ORD_ORDER_ITEM_ORDER_ID_ORDER_ITEM_ID (ORDER_ID, ORDER_ITEM_ID) (주문 처리 기록 대상 주문 상품 복합 FK의 대상, 다른 주문의 상품을 막음, OC-30
    # 5 A)
    ('ORD_ORDER_ITEM', 'ix', '2d63c926c4'): None,
    # IX IX_ORD_ORDER_ITEM_SKU_ID (FK)
    ('ORD_ORDER_ITEM', 'ix', 'b3e744c3b8'): None,
    # IX IX_ORD_ORDER_ITEM_STYLE_ID (FK)
    ('ORD_ORDER_ITEM', 'ix', '26170106dd'): None,
    # IX IX_ORD_ORDER_ITEM_PRICE_HIST_ID (FK)
    ('ORD_ORDER_ITEM', 'ix', 'bd3cc19b60'): None,
    # IX IX_ORD_ORDER_ITEM_EXHIBITION_ID, IX_ORD_ORDER_ITEM_DISPLAY_CONTENT_ID, IX_ORD_ORDER_ITEM_AFFILIATE_ID (경로별 매출·수수료 정산,
    #  FK 연결 뒤)
    ('ORD_ORDER_ITEM', 'ix', '60ba708592'): None,
    # 테이블 간 조건 (OC-131 A, OC-231 A): ITEM_PAYMENT_AMT = PRODUCT_AMT − ORD_ORDER_ITEM_DETAIL의 (ITEM_DISCOUNT_AMT + ITEM_PURCHAS
    # E_POINT_USED_AMT + ITEM_OTHER_POINT_USED_AMT + ITEM_DEPOSIT_USED_AMT). 할인 배분과 결제 분담액은 주문을 만드는 트랜잭션에서 함께 쓰고 결제 요청 전에 두 행을
    #  함께 읽어 검사하며, 매일 검증 배치가 어긋난 행을 찾는다 (6-1 A, OC-157 A)
    ('ORD_ORDER_ITEM', 'ix', '9d1c7253d9'): None,
    # 테이블 간 조건 (OC-131 A, OC-231 A): 모든 주문 상품에 ORD_ORDER_ITEM_DETAIL 행이 하나 있다. 주문 상품과 같은 트랜잭션에서 만든다
    ('ORD_ORDER_ITEM', 'ix', '96ed0bc709'): None,
    # 테이블 간 조건 (OC-303 A): 상품·가격 소속. 주문 생성·옵션 변경(OC-21 A) 트랜잭션과 결제 요청 전에 애플리케이션이 검사하고 매일 검증 배치가 찾는다. ① SKU_ID의 스타일 컬러의 스타일 = S
    # TYLE_ID ② PRICE_HIST_ID 행은 같은 스타일의 판매가 행(PRICE_ROW_TYPE_CD = SALE_PRICE, SKU 미지정)이고, 주문 일시에 SKU의 스타일 컬러로 지정된 판매가 행이 유효하면
    #  반드시 그 행, 없을 때만 컬러 지정 없는 스타일 판매가 행 (상품 PC-65 A의 컬러 판매가 우선과 같은 규칙, OC-308 A. 검사와 매일 검증이 이 순서로 행을 직접 골라 ID와 금액을 비교한다) ③ 주문
    #  일시가 그 행의 적용 시작~종료 안 ④ SALE_PRICE_AMT = 그 행 판매가, LIST_PRICE_AMT = 같은 시각 유효한 정가 행, SKU_EXTRA_PRICE_AMT = 같은 시각 그 SKU의 추가 
    # 금액 행(없으면 0). 예: 블랙 M SKU에 네이비 컬러 특가 행을 붙이면 ②에서 거절. 블랙 특가 8만 원과 스타일 판매가 10만 원이 함께 유효한데 10만 원 행을 붙여도 거절 (OC-308 A)
    ('ORD_ORDER_ITEM', 'ix', 'dbe4127ccf'): None,
    # 테이블 간 조건 (OC-327 A, OC-333 A): 상품 판매 조건. 주문 생성·옵션 변경·결제 요청 전에 애플리케이션이 검사한다. ① 스타일 FIRST_DISPLAYED_AT NOT NULL(컬러 옵션이면 스타
    # 일 컬러 FIRST_DISPLAYED_AT도), 판매 상태, 판매·공개 기간 안 (상품 PC-304 A) ② 같은 SKU 수량 합 ≤ 스타일 1회 한도와 SKU 1회 한도 PRD_SKU.PER_ORDER_LIMIT_
    # QTY 중 작은 값 (상품 PC-143 A) ③ 예약 판매면 컬러·SKU 신규 예약 접수 중지 PREORDER_SUSPENDED_AT가 둘 다 NULL (상품 PC-130 A, PC-141 A). 매일 검증 배치는 
    # 주문 일시가 그 스타일·컬러 최초 공개 일시보다 이른 주문 상품을 찾는다. 예: 공개 배치가 10:05에 커밋한 니트를 10:02에 URL로 주문하면 ①에서 거절
    ('ORD_ORDER_ITEM', 'ix', '54bb4ad467'): None,
    # 배송 서비스 유형 (OC-325 A): DELIVERY_SERVICE_TYPE_CD = GUARANTEED_ARRIVAL이면 GUARANTEED_ARRIVAL_DT NOT NULL, = STANDARD이면 NULL
    ('ORD_ORDER_ITEM_DETAIL', 'ck', '44ab01937d'): None,
    # CANCELED_QTY + RETURNED_QTY <= ORDER_QTY (1-6 A. 주문 수량 사본으로 이 행에서 막는다, OC-232 B)
    ('ORD_ORDER_ITEM_DETAIL', 'ck', '06332dc3b3'): None,
    # 상태와 수량 조합 (7-2 C, OC-244 A): ORDER_ITEM_STATUS_CD = CANCELED이면 CANCELED_QTY = ORDER_QTY, = RETURNED이면 RETURNED_QTY > 0 A
    # ND CANCELED_QTY + RETURNED_QTY = ORDER_QTY, 그 밖의 상태면 CANCELED_QTY + RETURNED_QTY < ORDER_QTY
    ('ORD_ORDER_ITEM_DETAIL', 'ck', '76019940bb'): None,
    # 결제 전 상태 (OC-244 A): ORDER_ITEM_STATUS_CD IN (PAYMENT_PENDING, PAYMENT_EXPIRED, GIFT_ACCEPT_PENDING)이면 CANCELED_QTY = 0 A
    # ND RETURNED_QTY = 0
    ('ORD_ORDER_ITEM_DETAIL', 'ck', '3b0b09948c'): None,
    # 출처 ID와 할인액 짝 (5개: 상품 쿠폰, 장바구니 쿠폰, 프로모션, 결제 수단 행사, 임직원): (ID IS NULL AND 금액 = 0) OR (ID IS NOT NULL AND 금액 > 0). 금액은 NOT 
    # NULL이라 ID가 NULL이면 금액 0만 통과한다 (OC-155 A)
    ('ORD_ORDER_ITEM_DETAIL', 'ck', '1217a1f382'): None,
    # PURCHASE_CONFIRMED_AT과 PURCHASE_CONFIRMATION_METHOD_CD는 함께 NULL이거나 함께 NOT NULL (7-5 A)
    ('ORD_ORDER_ITEM_DETAIL', 'ck', '50ccf034f5'): None,
    # 확정 방식이 AUTO이면 DELIVERED_AT IS NOT NULL AND PURCHASE_CONFIRMED_AT >= DATE(DELIVERED_AT) + INTERVAL 8 DAY (받은 날 다음 날부터 7일이
    #  지난 0시). 배송 완료 일시가 NULL이면 막는다. 정책값 N이 7보다 작게 잘못 바뀌어도 자동 확정을 거절한다 (7-5 A, 전자상거래법 17조 1항, OC-195 B) [확인 필요: 법률 검토, 초일 불산입 
    # 기산]
    ('ORD_ORDER_ITEM_DETAIL', 'ck', 'edd92f1470'): None,
    # IX IX_ORD_ORDER_ITEM_DETAIL_SUPPLY_ACTION_DUE_DT (공급 기한 감시, 8-4 A)
    ('ORD_ORDER_ITEM_DETAIL', 'ix', 'a406dd70a3'): None,
    # IX IX_ORD_ORDER_ITEM_DETAIL_ORDER_ITEM_STATUS_CD_DELIVERED_AT (자동 구매 확정)
    ('ORD_ORDER_ITEM_DETAIL', 'ix', 'a163d47de7'): None,
    # IX IX_ORD_ORDER_ITEM_DETAIL_PRODUCT_MEMBER_COUPON_ID, IX_ORD_ORDER_ITEM_DETAIL_CART_MEMBER_COUPON_ID, IX_ORD_ORDER_ITEM_
    # DETAIL_PROMOTION_ID, IX_ORD_ORDER_ITEM_DETAIL_PAYMENT_METHOD_PROMOTION_ID, IX_ORD_ORDER_ITEM_DETAIL_EMPLOYEE_ANNUAL_DISC
    # OUNT_LIMIT_ID (반품 때 쿠폰 복원, 행사별 정산, OC-152 A)
    ('ORD_ORDER_ITEM_DETAIL', 'ix', '601545b3f7'): None,
    # 행 간 조건 (OC-153 A): 한 주문(ORD_ORDER_ITEM.ORDER_ID로 묶음)의 CART_MEMBER_COUPON_ID는 모두 같은 값이거나 NULL (애플리케이션 검사 + 매일 검증 배치)
    ('ORD_ORDER_ITEM_DETAIL', 'ix', '62b85826bb'): None,
    # FK FK_ORD_ORDER_ITEM_DETAIL_ORDER_ITEM_ID_ORDER_QTY (ORDER_ITEM_ID, ORDER_QTY) → ORD_ORDER_ITEM UK3. 단일 FK(ORDER_ITEM_ID
    # )와 따로 둔다. OC-232 B의 테이블 간 조건(사본 = 원본)을 DB가 대신 막는다 (OC-243 A)
    ('ORD_ORDER_ITEM_DETAIL', 'ix', '84976117b7'): None,
    # PREVIOUS_STATUS_CD IS NULL ⇔ NEW_STATUS_CD = PAYMENT_PENDING (첫 행만, 결제 대기로 돌아가는 전이는 없음, OC-168 A)
    ('ORD_ORDER_ITEM_STATUS_HIST', 'ck', '1aeb378f80'): None,
    # PREVIOUS_STATUS_CD <> NEW_STATUS_CD. 이전 상태가 NULL이면 UNKNOWN이라 통과하고, 이는 첫 행에 맞다 (OC-168 A)
    ('ORD_ORDER_ITEM_STATUS_HIST', 'ck', '02dfc156e7'): None,
    # 사유가 OTHER·CORRECTION이면 STATUS_CHANGE_REASON_CN NOT NULL (OC-166 B, OC-167 A)
    ('ORD_ORDER_ITEM_STATUS_HIST', 'ck', '2d4a4863bd'): None,
    # 사유가 DELIVERY_UPDATE이고 CREATED_BY_TYPE_CD = ADMIN이면 STATUS_CHANGE_REASON_CN NOT NULL (관리자 입력 시각의 근거, OC-196 C)
    ('ORD_ORDER_ITEM_STATUS_HIST', 'ck', 'df8baa3700'): None,
    # 사유와 원인 짝 (OC-167 A, OC-171 A, OC-191 B, OC-194 A): ORDER_CREATED ⇔ PREVIOUS_STATUS_CD IS NULL, PAYMENT_ID NOT NULL ⇔ 사유 
    # PAYMENT_APPROVED·PAYMENT_FAILED, SHIPMENT_REQUEST_ID NOT NULL ⇔ SHIPMENT_REQUESTED·OUT_OF_STOCK_CANCELED, SHIPMENT_REQUE
    # ST_ITEM_ID NOT NULL ⇔ OUT_OF_STOCK_CANCELED 또는 결품으로 다시 판정한 배송 완료(OC-273 A), SHIPMENT_ID NOT NULL ⇔ DELIVERY_UPDATE, CLAI
    # M_ID NOT NULL ⇔ CLAIM_COMPLETED 또는 2차 고객 취소로 다시 판정한 배송 완료(OC-273 A), REPLACEMENT_ORDER_ID NOT NULL ⇔ REPLACED_BY_NEW_ORD
    # ER, BATCH_RUN_ID NOT NULL ⇔ AUTO_CONFIRMATION·GIFT_TIMEOUT 또는 (PAYMENT_TIMEOUT AND PAYMENT_EXPIRY_TRIGGER_CD IS NOT NULL
    #  AND PAYMENT_EXPIRY_TRIGGER_CD = EXPIRY_BATCH) (OC-191 B, OC-194 A, OC-285 A로 승인 직전 기한 확인 만료는 NULL. 처리 계기 비교에 IS NOT NUL
    # L을 함께 써서 계기가 NULL인 행에서 조건이 UNKNOWN이 되지 않게 한다, 지시 규칙 4). 나머지 사유(CORRECTION 포함, OC-276 C)는 원인 7개와 결품 처리 키가 모두 NULL
    ('ORD_ORDER_ITEM_STATUS_HIST', 'ck', '6acf2b26f3'): None,
    # 결품 원인 (OC-273 A, 문장은 OC-298 A로 세 갈래로 나눠 씀, 식은 그대로): 공통으로 OUT_OF_STOCK_PROCESS_KEY_VAL IS NULL ⇔ SHIPMENT_REQUEST_ITEM_ID
    #  IS NULL. ① 사유 OUT_OF_STOCK_CANCELED(전량 결품 취소) → 키 NOT NULL. ② DELIVERY_JUDGMENT_TRIGGER_CD IS NOT NULL AND DELIVERY_JUD
    # GMENT_TRIGGER_CD = CANCEL_QTY_INCREASED(취소 증가로 배송 완료 다시 판정) → (키 IS NOT NULL AND CLAIM_ID IS NULL) OR (키 IS NULL AND CLA
    # IM_ID IS NOT NULL). ③ ①·②가 아닌 행 → 키 NULL
    ('ORD_ORDER_ITEM_STATUS_HIST', 'ck', 'dc50697553'): None,
    # 결제 기한 경과 처리 계기 (OC-285 A): (STATUS_CHANGE_REASON_CD = PAYMENT_TIMEOUT) ⇔ PAYMENT_EXPIRY_TRIGGER_CD IS NOT NULL
    ('ORD_ORDER_ITEM_STATUS_HIST', 'ck', '382dfdfdf6'): None,
    # 이번 변경 출고 수량 (OC-288 A): (STATUS_CHANGE_REASON_CD = DELIVERY_UPDATE AND NEW_STATUS_CD = SHIPPED)이면 CHANGE_SHIPPED_QTY IS 
    # NOT NULL AND CHANGE_SHIPPED_QTY >= 1, 아니면 CHANGE_SHIPPED_QTY IS NULL
    ('ORD_ORDER_ITEM_STATUS_HIST', 'ck', 'e0e789ab31'): None,
    # 이번 변경 반품 수량 (OC-294 A): (STATUS_CHANGE_REASON_CD = CLAIM_COMPLETED AND NEW_STATUS_CD = RETURNED)이면 CHANGE_RETURNED_QTY I
    # S NOT NULL AND CHANGE_RETURNED_QTY >= 1, 아니면 CHANGE_RETURNED_QTY IS NULL
    ('ORD_ORDER_ITEM_STATUS_HIST', 'ck', 'aa3b6d8832'): None,
    # (STATUS_CHANGE_REASON_CD = CORRECTION) ⇔ STATUS_CORRECTION_TYPE_CD IS NOT NULL (OC-275 A)
    ('ORD_ORDER_ITEM_STATUS_HIST', 'ck', '4e944d7452'): None,
    # 이번 변경 취소 수량 (OC-282 A): (STATUS_CHANGE_REASON_CD = OUT_OF_STOCK_CANCELED OR (DELIVERY_JUDGMENT_TRIGGER_CD IS NOT NULL AN
    # D DELIVERY_JUDGMENT_TRIGGER_CD = CANCEL_QTY_INCREASED))이면 CHANGE_CANCELED_QTY IS NOT NULL AND CHANGE_CANCELED_QTY >= 1, 
    # 아니면 CHANGE_CANCELED_QTY IS NULL. 판정 계기 비교에 IS NOT NULL을 함께 써서, 판정 계기가 NULL인 행에서 조건이 UNKNOWN이 되어 잘못 채운 수량이 통과하지 않게 한다 (지시
    #  규칙 4)
    ('ORD_ORDER_ITEM_STATUS_HIST', 'ck', '96bff35b7d'): None,
    # (STATUS_CHANGE_REASON_CD = AUTO_CONFIRMATION) ⇔ AUTO_CONFIRM_BASIS_DELIVERED_AT IS NOT NULL (OC-283 C)
    ('ORD_ORDER_ITEM_STATUS_HIST', 'ck', 'e33dd40e12'): None,
    # 자동 구매 확정 기준 행 (OC-293 A): 사유 AUTO_CONFIRMATION이면 (AUTO_CONFIRM_BASIS_STATUS_HIST_ID IS NULL) <> (AUTO_CONFIRM_BASIS_ORDE
    # R_RECORD_ID IS NULL) (정확히 하나), 아니면 AUTO_CONFIRM_BASIS_STATUS_HIST_ID IS NULL AND AUTO_CONFIRM_BASIS_ORDER_RECORD_ID IS N
    # ULL
    ('ORD_ORDER_ITEM_STATUS_HIST', 'ck', 'd2aff02660'): None,
    # 근거 고객 문의 (OC-297 A): CS_INQUIRY_ID IS NULL OR CREATED_BY_TYPE_CD = ADMIN
    ('ORD_ORDER_ITEM_STATUS_HIST', 'ck', '5a383234bd'): None,
    # 미수령 재확정 근거 (OC-299 A, OC-300 A, OC-312 A, OC-313 A): ① (STATUS_CORRECTION_TYPE_CD IS NOT NULL AND STATUS_CORRECTION_TYPE
    # _CD = RECEIPT_SHORTAGE)이면 PREVIOUS_STATUS_CD = DELIVERED AND NEW_STATUS_CD = SHIPPED AND 근거 4개(SHORTAGE_RECONFIRM_WAYBIL
    # L_ID, SHORTAGE_RECONFIRM_SHIPMENT_REQUEST_ITEM_ID, SHORTAGE_RECONFIRMED_AT, SHORTAGE_DELTA_QTY) IS NOT NULL AND SHORTAGE
    # _DELTA_QTY >= 1 ② (DELIVERY_JUDGMENT_TRIGGER_CD IS NOT NULL AND DELIVERY_JUDGMENT_TRIGGER_CD = SHORTAGE_QTY_DECREASED)이면
    #  PREVIOUS_STATUS_CD = SHIPPED AND 근거 4개 IS NOT NULL AND SHORTAGE_DELTA_QTY <= −1 ③ 그 밖에는 근거 4개 IS NULL. 유형·계기가 NULL인 행은 
    # ①·② 왼쪽이 거짓이라 ③으로 간다 (지시 규칙 4)
    ('ORD_ORDER_ITEM_STATUS_HIST', 'ck', 'f0066ced7f'): None,
    # 배송 완료 판정 짝 (OC-270 A, OC-271 A, OC-272 A, OC-289 A~OC-291 A): (STATUS_CHANGE_REASON_CD = DELIVERY_UPDATE AND NEW_STATUS_
    # CD = DELIVERED)이면 DELIVERY_JUDGMENT_TRIGGER_CD, DELIVERY_BASIS_WAYBILL_ID, JUDGMENT_DELIVERED_QTY, JUDGMENT_REQUIRED_QTY
    # , JUDGMENT_CONTRIBUTING_WAYBILL_CNT, JUDGMENT_CONFIRMED_SHORTAGE_QTY, JUDGMENT_RESHIP_DELIVERED_QTY, JUDGMENT_DAMAGE_RES
    # HIP_EXCLUDED_QTY 8개 모두 NOT NULL, 아니면 8개 모두 NULL
    ('ORD_ORDER_ITEM_STATUS_HIST', 'ck', 'c98c912056'): None,
    # JUDGMENT_REQUIRED_QTY IS NULL OR (JUDGMENT_REQUIRED_QTY >= 1 AND JUDGMENT_DELIVERED_QTY IS NOT NULL AND JUDGMENT_DELIVER
    # ED_QTY >= JUDGMENT_REQUIRED_QTY). 필요 수량이 NULL인 행은 위 짝 CHECK가 인도 수량도 NULL로 막는다 (OC-272 A, 지시 규칙 4)
    ('ORD_ORDER_ITEM_STATUS_HIST', 'ck', '8a52872126'): None,
    # 판정 추가 수량 (OC-289 A~OC-291 A): JUDGMENT_REQUIRED_QTY IS NULL OR (JUDGMENT_CONTRIBUTING_WAYBILL_CNT >= 1 AND JUDGMENT_CONF
    # IRMED_SHORTAGE_QTY >= 0 AND JUDGMENT_RESHIP_DELIVERED_QTY >= 0 AND JUDGMENT_RESHIP_DELIVERED_QTY <= JUDGMENT_DELIVERED_Q
    # TY AND JUDGMENT_DAMAGE_RESHIP_EXCLUDED_QTY >= 0). 필요 수량이 NOT NULL이면 위 짝 CHECK로 네 값도 NOT NULL이라 비교가 UNKNOWN이 되지 않는다 (지시 규
    # 칙 4)
    ('ORD_ORDER_ITEM_STATUS_HIST', 'ck', '7ccbfbf79a'): None,
    # 여러 행 규칙 (매일 검증, 7-4 B): 직전 행의 다음 상태 = 이번 행의 이전 상태, CORRECTION 행은 직전 행을 정확히 되돌린 전이(이전·다음 상태가 직전 행과 반대)만 허용 (OC-166 B). 정정
    #  유형 DISPATCH_VOIDED이면 직전 행의 원인 출고에 배송 쪽 출고 확정 무효 기록이 있다 (OC-275 A). 근거 운송장은 원인 출고에 속하고 이 주문 상품을 담았다 (OC-271 A). 결품 원인 출고
    #  요청 상품의 대상 주문 상품 = 이 행의 주문 상품이고, 피킹 결품 키(DLV_PICK:)의 가운데 출고 요청 상품 ID = 원인 출고 요청 상품 ID (다르면 오류, OC-319 A). 이번 변경 취소 수량 = 
    # 재고 확보 해제 수량(2차 고객 취소는 클레임 상품 취소 수량) (OC-282 A). 확보는 ① 출고 요청 상품 ID가 원인 출고 요청 상품인 확보, 없으면 ② 이 주문 상품 ID로 잡은 확보 순서로 찾고 그 확보의
    #  같은 결품 처리 키 해제 이력을 더한다(검수 결품 키는 같은 입고 예정의 여러 주문 상품이 함께 씀, 재고 IC-483 A, OC-323 A). 이번 변경 출고 수량 = 원인 출고 운송장 상품 중 이 주문 상품 줄
    # 의 포장 수량 합계 (OC-288 A). 판정 추가 수량은 판정 행이 생긴 다음 날 검증에서 운송장 상품의 확정 미수령 수량·재발송 근거별 인도 수량과 대조한다 (OC-289 A~OC-291 A). 판정 대상 운송장
    #  상품 줄 중 하나라도 확정 일시(SHORTAGE_CONFIRMED_AT)나 배송 완료 반영이 판정 행의 CREATED_AT보다 뒤면 그 판정 행은 대조 불가로 집계한다 (OC-314 A). 자동 확정 기준 이력 행
    # 은 자동 확정 행 바로 앞 이력 행(다음 상태 배송 완료)이고 업무 발생 일시 = 기준 배송 완료 일시, 기준 처리 기록 행은 그 뒤 같은 주문·같은 주문 상품의 FULFILLMENT_TIME_CORRECTION 행
    #  중 변경 후 JSON에 DELIVERED_AT이 있는 가장 늦은 행이고 변경 후 배송 완료 일시 = 기준 일시 (OC-293 A, OC-302 A, OC-309 A). 미수령 재확정 근거가 있는 행: 근거 출고 요
    # 청 상품의 대상 주문 상품 = 이 행의 주문 상품(다르면 오류, OC-318 A). 같으면 (근거 운송장, 근거 출고 요청 상품) 줄의 SHORTAGE_CONFIRMED_AT = SHORTAGE_RECONFIRMED
    # _AT일 때 확정 미수령 − 직전 확정 미수령 = SHORTAGE_DELTA_QTY, 다르면 대조 불가로 집계. 대조 기준은 사본이고 CREATED_AT은 쓰지 않는다 (OC-300 A, OC-313 A, OC-32
    # 0 A, 배송 DC-162 A). 이번 변경 반품 수량 = 클레임 상품 반품 수량 (2차, OC-294 A)
    ('ORD_ORDER_ITEM_STATUS_HIST', 'ck', 'd007998bb5'): None,
    # 현재 상태 규칙 (매일 검증, OC-245 A): 모든 주문 상품에 첫 행(ORDER_CREATED)이 있고, 주문 상품 상세의 현재 상태 = 행 버전이 가장 큰 이력 행의 다음 상태. 상태 외 갱신에도 행 버전이 
    # 오르므로 현재 행 버전과 마지막 이력 버전이 같을 필요는 없다
    ('ORD_ORDER_ITEM_STATUS_HIST', 'ck', '7e206bd50d'): None,
    # UK UK_ORD_ORDER_ITEM_STATUS_HIST_ORDER_ITEM_ID_ROW_VER (ORDER_ITEM_ID, ORDER_ITEM_ROW_VER), 주문 상품 FK 인덱스를 겸함 (OC-161 B)
    ('ORD_ORDER_ITEM_STATUS_HIST', 'ix', '76afa0ed71'): None,
    # UK UK_ORD_ORDER_ITEM_STATUS_HIST_ORDER_ITEM_ID_OISH_ID (원래 이름 UK_ORD_ORDER_ITEM_STATUS_HIST_ORDER_ITEM_ID_ORDER_ITEM_STA
    # TUS_HIST_ID, MY-6 A) (ORDER_ITEM_ID, ORDER_ITEM_STATUS_HIST_ID): 자동 구매 확정 기준 이력 복합 FK가 가리키는 대상 (OC-293 A)
    ('ORD_ORDER_ITEM_STATUS_HIST', 'ix', '26b8c42c46'): None,
    # IX IX_ORD_ORDER_ITEM_STATUS_HIST_ORDER_ITEM_ID_ACB_SH_ID (원래 이름 IX_ORD_ORDER_ITEM_STATUS_HIST_ORDER_ITEM_ID_AUTO_CONFIRM
    # _BASIS_STATUS_HIST_ID, MY-6 A) (ORDER_ITEM_ID, AUTO_CONFIRM_BASIS_STATUS_HIST_ID): 같은 테이블 복합 FK FK_ORD_ORDER_ITEM_STATUS
    # _HIST_ORDER_ITEM_ID_ACB_SH_ID의 인덱스 (OC-293 A)
    ('ORD_ORDER_ITEM_STATUS_HIST', 'ix', '51ee5e4b83'): None,
    # IX IX_ORD_ORDER_ITEM_STATUS_HIST_AUTO_CONFIRM_BASIS_ORDER_RECORD_ID (FK 2차, OC-293 A)
    ('ORD_ORDER_ITEM_STATUS_HIST', 'ix', '8bad13a9aa'): None,
}
COL = {
    # 주문 일자 8자리 + 하이픈 + 무작위 6자리 (예: 20261124-K3F8QZ), 하이픈 포함 15자로 저장. 무작위 부분은 영문 대문자·숫자에서 헷갈리는 글자(0, O, 1, I, L)를 뺀 31개 문자. CK
    #  형식: ^[0-9]{8}-[2-9A-HJKMNP-Z]{6}$. 앞 8자리는 한국 시간 기준 ORDERED_AT의 일자다 (OC-67 A). UK 충돌 때 다시 만든다. 재사용하지 않는다 (3-2 B, 선행 4, O
    # C-59 A).
    ('ORD_ORDER', 'ORDER_NO', 'CK (형식)'): None,
    # 주소 검색 API가 주는 법정동 코드. 시도·시군구 생성 컬럼의 원천이다 (OC-102 A).
    ('ORD_ORDER_DETAIL', 'LEGAL_DONG_CD', 'CK (숫자 10자리)'): None,
    # 같은 시점에 복사한다. 반품 반환·한도 조정 뒤에도 당시 남은 한도를 설명한다 (OC-265 A).
    ('ORD_MEMBER_ORDER_DETAIL', 'EMPLOYEE_USED_BEFORE_ORDER_AMT', 'CK (0 ~ 한도)'): None,
    ('ORD_MEMBER_ORDER_DETAIL', 'WEIGHT_KG_VAL', 'CK (25~250)'): None,
}
GEN = {
}
TABLE = {}
