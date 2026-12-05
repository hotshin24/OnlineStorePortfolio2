# PAY DDL 대응 파일 (구현 결정 IM-10 A, IM-11 A). ddl/gen.py --stub이 키를 더하고, 값은 손으로 적는다.
# 값: [('CK', 이름, 식) | ('UK'|'IX', 이름, '컬럼, 컬럼' 또는 '(식)') | ('FK', 이름, '컬럼', 부모 테이블, '부모 컬럼')
#      | ('APP'|'BATCH'|'NOTE', 설명) | ('AUTO', 설명)] 의 목록. None = 아직 안 옮김. APP 앱 검사, BATCH 매일 검증, NOTE 설명, AUTO 다른 칸에서 만듦.
# 키 해시는 정의서 문장 sha1 앞 10자라, 문장이 바뀌면 새 키가 생기고 옛 키는 --stub 출력에 "사라진 키"로 나온다.
ROWS = {
    # 상태 전이는 허용 목록 테이블이 아니라 정책명세의 전이표로 관리하고 UPDATE 조건에 넣는다 (3-5 C)
    ('PAY_PAYMENT', 'ck', '104486d7f3'): None,
    # PAYMENT_STATUS_CD = APPROVED이면 APPROVED_AT, PG_TRANSACTION_NO NOT NULL. 여기에 ABNORMAL_APPROVAL_YN = N이면 REQUEST_AMT = APP
    # ROVED_AMT + CARD_ISSUER_INSTANT_DISCOUNT_AMT + EASY_PAY_PROVIDER_INSTANT_DISCOUNT_AMT + PG_INSTANT_DISCOUNT_AMT (10-1 A,
    #  PYC-11 A, PYC-15 A, PYC-52 A)
    ('PAY_PAYMENT', 'ck', 'b796df2848'): None,
    # PAYMENT_STATUS_CD = FAILED이면 FAILED_AT NOT NULL. EXPIRED이면 EXPIRED_AT NOT NULL (PYC-81 A)
    ('PAY_PAYMENT', 'ck', '451ad11221'): None,
    # PAYMENT_FAILURE_REASON_CD NOT NULL ⇔ 상태가 FAILED·EXPIRED이거나, 상태가 APPROVED이고 ABNORMAL_APPROVAL_YN = Y (3-8 A, PYC-24 A, PY
    # C-30 A)
    ('PAY_PAYMENT', 'ck', '05f59dcf72'): None,
    # ABNORMAL_APPROVAL_YN = Y이면 상태가 APPROVED (PYC-30 A)
    ('PAY_PAYMENT', 'ck', 'd6c7ab8a84'): None,
    # 상태가 FAILED이면 PAYMENT_FAILURE_REASON_CD IN (USER_ABORTED, PG_DECLINED, AUTHENTICATION_FAILED, SAVED_CARD_INVALID, CARRIER
    # _LIMIT_EXCEEDED, AMOUNT_MISMATCH, FDS_BLOCKED, ATTEMPT_LIMIT_EXCEEDED, MINOR_LIMIT_EXCEEDED, PAYMENT_METHOD_MISMATCH, DU
    # PLICATE_PAYMENT, PG_ERROR, OTHER). 상태가 EXPIRED이면 IN (DEPOSIT_DEADLINE_PASSED, APPROVAL_TIME_LIMIT_PASSED, ADDITIONAL_PAY
    # MENT_TIMEOUT, ORDER_EXPIRED, REPLACED_BY_NEW_ATTEMPT, ADDITIONAL_PAYMENT_CAUSE_WITHDRAWN, OTHER). 이상 승인 행은 이전 사유를 두므로 제한
    # 하지 않는다 (PYC-40 A)
    ('PAY_PAYMENT', 'ck', '92b07c62aa'): None,
    # 상태가 FAILED·EXPIRED이고 사유가 우리 판정 사유(AMOUNT_MISMATCH, FDS_BLOCKED, ATTEMPT_LIMIT_EXCEEDED, MINOR_LIMIT_EXCEEDED, PAYMENT_ME
    # THOD_MISMATCH, DUPLICATE_PAYMENT, APPROVAL_TIME_LIMIT_PASSED, ADDITIONAL_PAYMENT_TIMEOUT, REPLACED_BY_NEW_ATTEMPT, ADDIT
    # IONAL_PAYMENT_CAUSE_WITHDRAWN)이면 RESULT_CONFIRM_ROUTE_CD = INTERNAL_DECISION. 반대 방향은 걸지 않는다 (PYC-41 B)
    ('PAY_PAYMENT', 'ck', '0a4687ff9d'): None,
    # RESULT_CONFIRM_ROUTE_CD NOT NULL ⇔ 상태가 APPROVED·FAILED·EXPIRED (PYC-29 A, PYC-46 A)
    ('PAY_PAYMENT', 'ck', '3f030f3839'): None,
    # RESULT_CONFIRM_ROUTE_CD = INTERNAL_DECISION이면 상태가 FAILED·EXPIRED (PYC-46 A)
    ('PAY_PAYMENT', 'ck', '9b1a5ca17a'): None,
    # RESULT_CONFIRM_ROUTE_CD = BROWSER_RETURN이면 상태가 FAILED이고 PAYMENT_FAILURE_REASON_CD IN (USER_ABORTED, PG_DECLINED, AUTHENT
    # ICATION_FAILED, SAVED_CARD_INVALID, CARRIER_LIMIT_EXCEEDED, PG_ERROR, OTHER) (PYC-44 A)
    ('PAY_PAYMENT', 'ck', 'b6c5cbe0d0'): None,
    # ABNORMAL_PREV_CONFIRM_ROUTE_CD NOT NULL ⇔ ABNORMAL_APPROVAL_YN = Y이고 (FAILED_AT NOT NULL 또는 EXPIRED_AT NOT NULL). 사유가 아니
    # 라 실제로 실패·만료를 거쳤는지로 판단하므로, 만료 뒤 금액이 다른 늦은 승인(사유 AMOUNT_MISMATCH)도 이전 경로를 남긴다 (PYC-47 B, PYC-52 A, PYC-81 A)
    ('PAY_PAYMENT', 'ck', 'd97f8bf79b'): None,
    # TAXABLE_SUPPLY_AMT + VAT_AMT + TAX_FREE_AMT = REQUEST_AMT (행을 만들 때부터 항상, 6-8 A, PYC-68 A)
    ('PAY_PAYMENT', 'ck', 'c2ef998d8a'): None,
    # 상태가 APPROVED가 아니면 APPROVED_AMT, 즉시 할인 3종, CANCELED_AMT, CANCEL_PENDING_AMT, OUTSIDE_PG_REFUNDED_AMT = 0이고 PG_BALANCE_AMT
    # , PARTIAL_CANCELABLE_YN NULL (PYC-70 A, PYC-72 A, PYC-85 A)
    ('PAY_PAYMENT', 'ck', 'a5b034613b'): None,
    # AUTHENTICATED_AMT NOT NULL이고 AUTHENTICATED_AMT ≠ REQUEST_AMT이면 PAYMENT_FAILURE_REASON_CD = AMOUNT_MISMATCH (사유 NULL 포함: 
    # 금액이 다른 인증 행은 인증 상태로 둘 수 없고 실패나 이상 승인으로만 저장한다. 실패 행과 이상 승인 행, 3-3 A, PYC-70 A, PYC-82 A)
    ('PAY_PAYMENT', 'ck', '187c659fe7'): None,
    # UK UK_PAY_PAYMENT_ORDER_ID_PAYMENT_SN (ORDER_ID, PAYMENT_SN), UK_PAY_PAYMENT_PAYMENT_NO, UK_PAY_PAYMENT_PAYMENT_REQUEST_
    # KEY_VAL (11-1 A)
    ('PAY_PAYMENT', 'ix', 'babbd11709'): None,
    # UK UK_PAY_PAYMENT_PG_TRANSACTION_NO (PG_CD, PG_TRANSACTION_NO). 거래번호가 없는 행(준비·실패)은 MySQL이 NULL 행을 중복 검사에서 빼므로 식이 필요 없다 (
    # 2-8 B, PYC-150 A)
    ('PAY_PAYMENT', 'ix', 'a8d7ad5742'): None,
    # UK UK_PAY_PAYMENT_ORDER_ACTIVE (함수 UK, PYC-150 A): UNIQUE ((CASE WHEN PAYMENT_PURPOSE_CD = 'ORDER' AND ABNORMAL_APPROVAL
    # _YN = 'N' AND (PAYMENT_STATUS_CD IN ('APPROVED', 'UNKNOWN', 'WAITING_DEPOSIT') OR (PAYMENT_STATUS_CD = 'AUTHENTICATED' A
    # ND APPROVAL_REQUESTED_AT IS NOT NULL)) THEN ORDER_ID END)). 승인 요청을 보낸 인증 완료 행도 넣어, 같은 주문의 두 번째 승인 요청 선점이 UK에 걸린다 (2-2 C,
    #  3-7 A, 3-8 A, 4-1 A, PYC-102 B)
    ('PAY_PAYMENT', 'ix', '07ef7180b5'): None,
    # IX IX_PAY_PAYMENT_NEXT_INQUIRY_AT (함수 인덱스: 상태 UNKNOWN인 행만, 3-7 A)
    ('PAY_PAYMENT', 'ix', '299f3950ef'): None,
    # IX IX_PAY_PAYMENT_ADDITIONAL_PENDING (함수 인덱스: CASE WHEN PAYMENT_PURPOSE_CD = 'ADDITIONAL' AND PAYMENT_STATUS_CD IN ('REA
    # DY', 'AUTHENTICATED') THEN CREATED_AT END, 추가 결제 만료 배치, PYC-17 B)
    ('PAY_PAYMENT', 'ix', '48362f9b0d'): None,
    # IX: (MEMBER_ID, CREATED_AT), (PAYMENT_REQUEST_IP, CREATED_AT) (9-2 A, 카드 식별 값 인덱스는 결제 수단 상세로), (MEMBER_ID, APPROVED_AT) 
    # (9-4 A), (CREATED_AT) (대사·감시, 11-1 A). 실패 행만 담는 함수 인덱스로 바꾸지 않고 일반 복합 인덱스로 둔다 (PYC-184 A)
    ('PAY_PAYMENT', 'ix', '4d5990c600'): None,
    # IX IX_PAY_PAYMENT_PII_RETENTION_END_DT (파기 배치)
    ('PAY_PAYMENT', 'ix', '3a6d537f5c'): None,
    # MANUAL_CHECK_REQUIRED_YN = Y ⇔ MANUAL_CHECK_REASON_CD NOT NULL (PYC-18 A)
    ('PAY_PAYMENT_PROCESSING', 'ck', '5539568d94'): None,
    # MANUAL_CHECK_RESOLVED_AT NOT NULL ⇔ MANUAL_CHECK_RESOLVER_ADMIN_USER_ID NOT NULL. 완료 일시가 있으면 MANUAL_CHECK_REQUIRED_YN = 
    # Y (PYC-19 A)
    ('PAY_PAYMENT_PROCESSING', 'ck', '25015e2221'): None,
    # PAYMENT_WINDOW_TYPE_CD = DIRECT_EASY_PAY이면 EASY_PAY_PROVIDER_CD NOT NULL (행을 만들 때부터, PYC-83 A)
    ('PAY_PAYMENT_PROCESSING', 'ck', 'c2ef3764cf'): None,
    # SETTLEMENT_METHOD_CD = CARD_DIRECT ⇔ CARD_MERCHANT_NO NOT NULL. 정산 방식이 NULL이면 가맹점번호도 NULL (1-7 C, PYC-76 A, PYC-80 A)
    ('PAY_PAYMENT_PROCESSING', 'ck', 'e2215df931'): None,
    # 애플리케이션 검사 + 매일 검증 배치 (결제와 결제 처리 정보에 걸친 조건, PYC-109 B, PYC-89 A). 어긋난 행은 결제 예외 수동 처리로 올린다: PAYMENT_METHOD_CD = ONE_CLICK이
    # 면 SAVED_PAYMENT_METHOD_ID NOT NULL, MID_PURPOSE_CD = BILLING (1-4 A, 8-2 B). 본인 확인 부분은 결제 수단 상세의 애플리케이션 검사 (PYC-89 A)
    ('PAY_PAYMENT_PROCESSING', 'ck', 'a1a2346427'): None,
    # 애플리케이션 검사 + 매일 검증 배치 (결제와 결제 처리 정보에 걸친 조건, PYC-109 B, PYC-89 A). 어긋난 행은 결제 예외 수동 처리로 올린다: PAYMENT_METHOD_CD NULL이면 PAYME
    # NT_WINDOW_TYPE_CD = PG_INTEGRATED이고 상태가 READY·AUTHENTICATED·UNKNOWN·FAILED·EXPIRED 중 하나 (승인·입금 대기면 NOT NULL, PYC-79 B)
    ('PAY_PAYMENT_PROCESSING', 'ck', '87535e0ad5'): None,
    # 애플리케이션 검사 + 매일 검증 배치 (결제와 결제 처리 정보에 걸친 조건, PYC-109 B, PYC-89 A). 어긋난 행은 결제 예외 수동 처리로 올린다: PAYMENT_METHOD_CD = EASY_PAY이고
    #  승인이면 (EASY_PAY_PROVIDER_CD 또는 PG_EASY_PAY_PROVIDER_RAW_VAL), EASY_PAY_INNER_METHOD_CD NOT NULL (본인 확인 주체는 결제 수단 상세의 애플리
    # 케이션 검사, PYC-89 A). 승인 전에는 간편결제사만 있을 수 있다. 수단이 NOT NULL이고 간편결제가 아니면 간편결제 컬럼 모두 NULL (2-5 A, PYC-60 A, PYC-63 A, PYC-79 B)
    ('PAY_PAYMENT_PROCESSING', 'ck', '7f9f95ed77'): None,
    # 애플리케이션 검사 + 매일 검증 배치 (결제와 결제 처리 정보에 걸친 조건, PYC-109 B, PYC-89 A). 어긋난 행은 결제 예외 수동 처리로 올린다: PAYMENT_METHOD_CD = EASY_PAY이고
    #  승인이면 EASY_PAY_INNER_CARD_AMT, EASY_PAY_INNER_CASH_AMT NOT NULL이고 합 = APPROVED_AMT. 앱에서 고른 수단이 CARD이면 현금성 0, MONEY·POINT
    # ·ACCOUNT이면 카드 0, MIXED이면 둘 다 > 0 (2-5 A, PYC-61 A)
    ('PAY_PAYMENT_PROCESSING', 'ck', '79f91d6f0d'): None,
    # 애플리케이션 검사 + 매일 검증 배치 (결제와 결제 처리 정보에 걸친 조건, PYC-109 B, PYC-89 A). 어긋난 행은 결제 예외 수동 처리로 올린다: PAYMENT_WINDOW_TYPE_CD = BILLI
    # NG ⇔ PAYMENT_METHOD_CD = ONE_CLICK. DIRECT_CARD이면 CARD, DIRECT_EASY_PAY이면 EASY_PAY (상태와 관계없이, 행을 만들 때부터) (PYC-66 A, PYC-
    # 83 A)
    ('PAY_PAYMENT_PROCESSING', 'ck', '7f2dce9cbe'): None,
    # 애플리케이션 검사 + 매일 검증 배치 (결제와 결제 처리 정보에 걸친 조건, PYC-109 B, PYC-89 A). 어긋난 행은 결제 예외 수동 처리로 올린다: 상태가 APPROVED이면 PG_APPROVAL_TRA
    # NSACTION_NO, SETTLEMENT_METHOD_CD NOT NULL (PYC-74 A, PYC-76 A)
    ('PAY_PAYMENT_PROCESSING', 'ck', '36ca57dc7e'): None,
    # 애플리케이션 검사 + 매일 검증 배치 (결제와 결제 처리 정보에 걸친 조건, PYC-109 B, PYC-89 A). 어긋난 행은 결제 예외 수동 처리로 올린다: SETTLEMENT_METHOD_CD = CARD_DI
    # RECT이면 PAYMENT_METHOD_CD IN (CARD, ONE_CLICK)이고 수단이 NULL이면 막는다 (1-7 C, PYC-76 A). 간편결제 안의 카드 정산 방식은 [확인 필요: 계약 PG]
    ('PAY_PAYMENT_PROCESSING', 'ck', '56954978e5'): None,
    # 애플리케이션 검사 + 매일 검증 배치 (결제와 결제 처리 정보에 걸친 조건, PYC-109 B, PYC-89 A). 어긋난 행은 결제 예외 수동 처리로 올린다: MID_PURPOSE_CD = BILLING ⇔ PAY
    # MENT_METHOD_CD = ONE_CLICK. 수단이 NULL이면 BILLING일 수 없다 (2-6 A, PYC-76 A, PYC-80 A)
    ('PAY_PAYMENT_PROCESSING', 'ck', '81cd1d490e'): None,
    # 애플리케이션 검사 + 매일 검증 배치 (결제와 결제 처리 정보에 걸친 조건, PYC-109 B, PYC-89 A). 어긋난 행은 결제 예외 수동 처리로 올린다: RESULT_CONFIRM_ROUTE_CD = MANU
    # AL이면 RESULT_CONFIRM_REASON_CN, MANUAL_CHECK_RESOLVED_AT NOT NULL (3-2 C, PYC-48 A)
    ('PAY_PAYMENT_PROCESSING', 'ck', '336ec2a66c'): None,
    # 애플리케이션 검사 + 매일 검증 배치 (결제와 결제 처리 정보에 걸친 조건, PYC-109 B, PYC-89 A). 어긋난 행은 결제 예외 수동 처리로 올린다: 결제 상태가 APPROVED가 아니면 CASH_RECE
    # IPT_TARGET_AMT = 0 (PYC-70 A)
    ('PAY_PAYMENT_PROCESSING', 'ck', '9133e502da'): None,
    # 애플리케이션 검사 + 매일 검증 배치 (결제와 결제 처리 정보에 걸친 조건, PYC-109 B, PYC-89 A). 어긋난 행은 결제 예외 수동 처리로 올린다: CASH_RECEIPT_TARGET_AMT <= APP
    # ROVED_AMT (PYC-70 A). 결제 수단별로 더 좁힌다: CARD·ONE_CLICK·MOBILE_PHONE이면 0, EASY_PAY이면 <= EASY_PAY_INNER_CASH_AMT, VIRTUAL_ACC
    # OUNT·ACCOUNT_TRANSFER는 승인 금액 이하 그대로. 카드 전표와 현금영수증의 중복 발급을 막는다 (부가가치세법 33조 2항, PYC-84 A). 휴대폰 결제가 현금영수증 대상이 아닌지는 [확인 필요: 
    # 세무]
    ('PAY_PAYMENT_PROCESSING', 'ck', 'c593ddf562'): None,
    # IX IX_PAY_PAYMENT_PROCESSING_MANUAL_CHECK_OPEN (함수 인덱스: CASE WHEN MANUAL_CHECK_REQUIRED_YN = 'Y' AND MANUAL_CHECK_RESOLV
    # ED_AT IS NULL THEN CREATED_AT END, 미처리 예외 목록, PYC-19 A) (결제 테이블에서 옮김, CREATED_AT은 결제 행과 같은 트랜잭션의 생성 일시)
    ('PAY_PAYMENT_PROCESSING', 'ix', '910fb73305'): None,
    # IX IX_PAY_PAYMENT_PROCESSING_MANUAL_CHECK_RESOLVER_ADMIN_USER_ID (FK), IX_PAY_PAYMENT_PROCESSING_SAVED_PAYMENT_METHOD_ID
    #  (FK 없음, 8-2 B)
    ('PAY_PAYMENT_PROCESSING', 'ix', 'fff8f46df3'): None,
    # INSTALLMENT_MONTHS_CNT = 0이면 INTEREST_FREE_TYPE_CD = NONE. 유형이 NONE이 아니면 부담 주체 NOT NULL. PARTIAL이면 회차 수 NOT NULL이고 할부 개월
    # 보다 작음 (10-2 A)
    ('PAY_PAYMENT_METHOD_DETAIL', 'ck', '853ff97913'): None,
    # 애플리케이션 검사 + 매일 검증 배치 (테이블을 넘는 조건, PYC-89 A, 주문 OC-131 A와 같은 방식). 어긋난 행은 결제 예외 수동 처리로 올린다: 승인이고 (PAYMENT_METHOD_CD IN (CA
    # RD, ONE_CLICK)이거나 EASY_PAY_INNER_METHOD_CD IN (CARD, MIXED))이면 (CARD_COMPANY_CD 또는 PG_CARD_COMPANY_RAW_VAL), MASKED_CARD
    # _NUMBER_VAL, CARD_APPROVAL_NO NOT NULL (2-5 A, PYC-62 A). 승인번호는 [확인 필요: 계약 PG]
    ('PAY_PAYMENT_METHOD_DETAIL', 'ck', 'a1222a6816'): None,
    # 애플리케이션 검사 + 매일 검증 배치 (테이블을 넘는 조건, PYC-89 A, 주문 OC-131 A와 같은 방식). 어긋난 행은 결제 예외 수동 처리로 올린다: PAYMENT_METHOD_CD IN (CARD, ON
    # E_CLICK)이고 승인이면 IDENTITY_VERIFICATION_METHOD_CD NOT NULL이고 NONE이 아님 (9-5 A)
    ('PAY_PAYMENT_METHOD_DETAIL', 'ck', '534c600f22'): None,
    # 애플리케이션 검사 + 매일 검증 배치 (테이블을 넘는 조건, PYC-89 A, 주문 OC-131 A와 같은 방식). 어긋난 행은 결제 예외 수동 처리로 올린다: PAYMENT_METHOD_CD가 VIRTUAL_ACC
    # OUNT가 아니면(NULL 포함) 가상계좌 컬럼 모두 NULL. MOBILE_PHONE이 아니면(NULL 포함) 휴대폰 컬럼 모두 NULL (2-4 A, PYC-79 B)
    ('PAY_PAYMENT_METHOD_DETAIL', 'ck', '0f234423f5'): None,
    # 애플리케이션 검사 + 매일 검증 배치 (테이블을 넘는 조건, PYC-89 A, 주문 OC-131 A와 같은 방식). 어긋난 행은 결제 예외 수동 처리로 올린다: PAYMENT_METHOD_CD = ONE_CLICK이
    # 면 IDENTITY_VERIFIER_CD = MERCHANT, IDENTITY_VERIFICATION_METHOD_CD = PAYMENT_PIN (1-4 A, 9-5 A)
    ('PAY_PAYMENT_METHOD_DETAIL', 'ck', '17d2cac58d'): None,
    # 애플리케이션 검사 + 매일 검증 배치 (테이블을 넘는 조건, PYC-89 A, 주문 OC-131 A와 같은 방식). 어긋난 행은 결제 예외 수동 처리로 올린다: PAYMENT_METHOD_CD = EASY_PAY이고
    #  승인이면 IDENTITY_VERIFIER_CD = EASY_PAY_PROVIDER (2-5 A, 9-5 A)
    ('PAY_PAYMENT_METHOD_DETAIL', 'ck', '6d06107b50'): None,
    # IX (PG_CARD_IDENTIFIER_VAL, CREATED_AT) (카드별 실패 집계 9-2 A, 결제 테이블에서 옮김, PYC-88 C)
    ('PAY_PAYMENT_METHOD_DETAIL', 'ix', '7284f212df'): None,
    # IX IX_PAY_PAYMENT_METHOD_DETAIL_DEPOSIT_DUE_AT (DEPOSIT_DUE_AT). 입금 만료 배치는 최근 기한 범위와 결제 상태 WAITING_DEPOSIT을 조인해 찾는다 (4-2
    #  A, 결제 테이블의 함수 인덱스 인덱스를 대신함, PYC-88 C) [제안]
    ('PAY_PAYMENT_METHOD_DETAIL', 'ix', '5ed619f3e0'): None,
    # 근거는 CLAIM_ID, ORDER_CHANGE_HIST_ID, PAYMENT_REFUND_REASON_CD 중 정확히 하나 (1-3 A, 선행 6)
    ('PAY_REFUND_REQUEST', 'ck', '535b24245a'): None,
    # 사유 결품 환불 ⇔ 근거 출고 요청 상품과 결품 처리 키 있음 (PYC-158 A): (PAYMENT_REFUND_REASON_CD IS NOT NULL AND PAYMENT_REFUND_REASON_CD = 'OU
    # T_OF_STOCK_REFUND' AND SHIPMENT_REQUEST_ITEM_ID IS NOT NULL AND OUT_OF_STOCK_PROCESS_KEY_VAL IS NOT NULL) OR (SHIPMENT_R
    # EQUEST_ITEM_ID IS NULL AND OUT_OF_STOCK_PROCESS_KEY_VAL IS NULL AND (PAYMENT_REFUND_REASON_CD IS NULL OR PAYMENT_REFUND_
    # REASON_CD <> 'OUT_OF_STOCK_REFUND')). 결품 처리 키도 함께 비어야 한다. 사유가 NULL(클레임·주문 변경 근거)이면 출고 요청 상품도 NULL이어야 통과한다 (PYC-103 B)
    ('PAY_REFUND_REQUEST', 'ck', '9aa49a0651'): None,
    # PG_REFUND_AMT + POINT_RESTORE_AMT + DEPOSIT_RESTORE_AMT = REFUND_TOTAL_AMT (5-3 A)
    ('PAY_REFUND_REQUEST', 'ck', 'c97ea0c872'): None,
    # 원결제 환불 지시 금액 > 0 ⇔ 대상 결제 있음: (PG_REFUND_AMT > 0 AND TARGET_PAYMENT_ID IS NOT NULL) OR (PG_REFUND_AMT = 0 AND TARGET_PAYM
    # ENT_ID IS NULL). 금액은 NOT NULL이라 NULL 비교가 없다 (PYC-139 A)
    ('PAY_REFUND_REQUEST', 'ck', 'cd2217149a'): None,
    # 완료 누계는 0 이상 각 지시 금액 이하: PAYMENT_REFUND_COMPLETED_AMT BETWEEN 0 AND PG_REFUND_AMT AND POINT_RESTORE_COMPLETED_AMT BETWEEN
    #  0 AND POINT_RESTORE_AMT AND DEPOSIT_RESTORE_COMPLETED_AMT BETWEEN 0 AND DEPOSIT_RESTORE_AMT (모두 NOT NULL, PYC-143 A)
    ('PAY_REFUND_REQUEST', 'ck', '47d99f8b80'): None,
    # 완료 ⇔ 세 수단 모두 지시 = 완료: (REFUND_REQUEST_STATUS_CD = 'COMPLETED' AND COMPLETED_AT IS NOT NULL AND PAYMENT_REFUND_COMPLETED_
    # AMT = PG_REFUND_AMT AND POINT_RESTORE_COMPLETED_AMT = POINT_RESTORE_AMT AND DEPOSIT_RESTORE_COMPLETED_AMT = DEPOSIT_REST
    # ORE_AMT) OR (REFUND_REQUEST_STATUS_CD <> 'COMPLETED' AND COMPLETED_AT IS NULL AND PAYMENT_REFUND_COMPLETED_AMT + POINT_R
    # ESTORE_COMPLETED_AMT + DEPOSIT_RESTORE_COMPLETED_AMT < REFUND_TOTAL_AMT). 세 누계가 다 차면 같은 문장에서 완료로 바꾼다. 원천과 누계가 어긋나면 누계를 원
    # 천 기준으로 고친다. 고친 누계가 세 수단 모두 지시 금액과 같으면 같은 UPDATE에서 완료 상태·완료 일시를 넣고 보류 사유·보류 시작 일시·다음 처리 예정 일시를 비우며 상태 변경 일시를 고친다(보류·다음 처리
    #  CHECK와 함께 지킴, PYC-162 A, PYC-168 A). 잔액이 남으면 누계만 고치고 보류(금액 대사 필요)로 둔다 (PYC-143 A, 1-3 A의 "완료이면 완료 일시" CHECK를 넓힘)
    ('PAY_REFUND_REQUEST', 'ck', '5f74e533ef'): None,
    # 실패이면 완료 누계 3개가 모두 0 (PYC-140 A)
    ('PAY_REFUND_REQUEST', 'ck', '0b3e49feaa'): None,
    # 보류 ⇔ 보류 사유와 보류 시작 일시가 모두 있음: (REFUND_REQUEST_STATUS_CD = 'ON_HOLD' AND REFUND_HOLD_REASON_CD IS NOT NULL AND REFUND_HOLD
    # _STARTED_AT IS NOT NULL) OR (REFUND_REQUEST_STATUS_CD <> 'ON_HOLD' AND REFUND_HOLD_REASON_CD IS NULL AND REFUND_HOLD_STA
    # RTED_AT IS NULL) (PYC-141 A)
    ('PAY_REFUND_REQUEST', 'ck', '4b546c48cc'): None,
    # 다음 처리 예정 일시: 상태 REQUESTED이면 NOT NULL, ON_HOLD·COMPLETED·FAILED·PARTIALLY_FAILED이면 NULL, PROCESSING은 둘 다 허용 (취소 행 결과를 기다리
    # 는 중이면 NULL) (PYC-142 A)
    ('PAY_REFUND_REQUEST', 'ck', '3e04d39937'): None,
    # 환급 기한: REFUND_DUE_DT IS NULL OR (REFUND_BASE_DT IS NOT NULL AND REFUND_DUE_DT >= REFUND_BASE_DT). 기한이 NULL이면 통과, 기한이 있는데
    #  기산일이 NULL이면 막는다 (PYC-144 A)
    ('PAY_REFUND_REQUEST', 'ck', 'a5a3e2fb3a'): None,
    # IX IX_PAY_REFUND_REQUEST_ORDER_ID_ORDER_CHANGE_HIST_ID (ORDER_ID, ORDER_CHANGE_HIST_ID) (주문 FK와 처리 기록 복합 FK를 겸함, 주문 OC-2
    # 60 A로 주문 ID 단일 인덱스·변경 이력 단일 인덱스를 합침), IX_PAY_REFUND_REQUEST_CLAIM_ID, IX_PAY_REFUND_REQUEST_TARGET_PAYMENT_ID (FK)
    ('PAY_REFUND_REQUEST', 'ix', 'd49dec6fe6'): None,
    # UK UK_PAY_REFUND_REQUEST_REFUND_REQUEST_KEY_VAL (PYC-138 A)
    ('PAY_REFUND_REQUEST', 'ix', '3a37360e9f'): None,
    # UK UK_PAY_REFUND_REQUEST_SHIPMENT_REQ_ITEM_ID_OOS_PROCESS_KEY_VAL (SHIPMENT_REQUEST_ITEM_ID, OUT_OF_STOCK_PROCESS_KEY_VA
    # L) (원래 이름 UK_PAY_REFUND_REQUEST_SHIPMENT_REQUEST_ITEM_ID_OUT_OF_STOCK_PROCESS_KEY_VAL, MY-6 A). 두 컬럼 중 하나라도 NULL인 행(클레임·
    # 주문 변경 근거)은 MySQL이 중복으로 보지 않아 결품 환불 행에만 걸린다. 같은 출고 요청 상품의 다른 결품 통지는 받고, 같은 통지는 막는다 (PYC-157 A, PYC-103 B의 단독 UK를 바꿈). 환불 
    # 요청은 배송 결품 확정·재고 해제·주문 취소 수량 증가와 같은 트랜잭션에서 저장하므로, 같은 결품 통지가 다시 오면 재고 해제 요청 키 UK 위반으로 함께 롤백되어 새 요청이 생기지 않는다. 이 UK는 그 밖의 경로
    # 로 두 번 만드는 것을 막는다 (주문 OC-248 A)
    ('PAY_REFUND_REQUEST', 'ix', '2b066835c7'): None,
    # IX IX_PAY_REFUND_REQUEST_NEXT_PROCESS_AT (함수 인덱스: NEXT_PROCESS_AT이 있는 행만). 처리기는 이 값이 지난 행을 잠그고 선점 기한으로 미룬다 (PYC-142 A, 상
    # 태 기준 처리 대상 인덱스를 바꿈)
    ('PAY_REFUND_REQUEST', 'ix', '8b96914a1c'): None,
    # IX IX_PAY_REFUND_REQUEST_HOLD_REASON_CD (함수 인덱스: 보류 행만, 사유별 운영 목록, PYC-141 A), IX_PAY_REFUND_REQUEST_REFUND_DUE_DT (함수 인
    # 덱스: 완료·실패가 아닌 행만, 기한 임박 감시, PYC-144 A)
    ('PAY_REFUND_REQUEST', 'ix', 'bbdf55eec1'): None,
    # IX 예외 수동 처리 (함수 인덱스: 상태 PARTIALLY_FAILED인 행만)
    ('PAY_REFUND_REQUEST', 'ix', '95a9e5250a'): None,
    # TAXABLE_SUPPLY_AMT + VAT_AMT + TAX_FREE_AMT = CANCEL_AMT (6-8 A, PYC-68 A)
    ('PAY_PAYMENT_CANCEL', 'ck', '49c78ac8b7'): None,
    # CANCEL_PROCESS_STATUS_CD = COMPLETED이면 COMPLETED_AT NOT NULL (5-9 A)
    ('PAY_PAYMENT_CANCEL', 'ck', '1a9c492595'): None,
    # CHARGEBACK_ID NOT NULL ⇔ 사유 CHARGEBACK (5-2 A, 9-3 A, PYC-182 A)
    ('PAY_PAYMENT_CANCEL', 'ck', 'a0babb9ae5'): None,
    # REFUND_METHOD_CD = CHARGEBACK ⇔ 사유 CHARGEBACK (9-3 A)
    ('PAY_PAYMENT_CANCEL', 'ck', '0383615721'): None,
    # 사유 MANUAL_ADJUSTMENT·FDS_REVIEW_CANCEL이면 MANUAL_CANCEL_MEMO_CN NOT NULL (5-2 A, PYC-183 A)
    ('PAY_PAYMENT_CANCEL', 'ck', '5b09a1e809'): None,
    # 사유와 환불 요청 근거가 맞아야 한다: CLAIM_REFUND ⇔ 요청 CLAIM_ID, ORDER_CHANGE_ADJUSTMENT ⇔ 요청 ORDER_CHANGE_HIST_ID, 나머지는 요청 사유가 같은 이름(결
    # 품 취소 → OUT_OF_STOCK_REFUND, FDS 검토 뒤 취소 → MANUAL_ADJUSTMENT). 테이블이 달라 애플리케이션 검사 + 매일 검증 배치 (PYC-182 A)
    ('PAY_PAYMENT_CANCEL', 'ck', 'f8f0a96a11'): None,
    # UK UK_PAY_PAYMENT_CANCEL_PAYMENT_ID_CANCEL_SN, UK_PAY_PAYMENT_CANCEL_CANCEL_NO
    ('PAY_PAYMENT_CANCEL', 'ix', 'd71b6a4a42'): None,
    # UK UK_PAY_PAYMENT_CANCEL_CANCEL_REQUEST_KEY_VAL (5-1 B)
    ('PAY_PAYMENT_CANCEL', 'ix', '09a696114c'): None,
    # IX IX_PAY_PAYMENT_CANCEL_NEXT_INQUIRY_AT (함수 인덱스: NEXT_INQUIRY_AT이 있는 행만), IX_PAY_PAYMENT_CANCEL_NEXT_RETRY_AT (함수 인덱스: 
    # 상태 REQUESTED·UNKNOWN·FAILED이고 NEXT_RETRY_AT이 있는 행만, 5-9 A). 예외 수동 처리로 넘길 때 같은 트랜잭션에서 NEXT_RETRY_AT을 비우고, 배치는 잠근 뒤 상세의 수동
    #  처리 표시를 다시 확인한다 (PYC-123 A)
    ('PAY_PAYMENT_CANCEL', 'ix', 'b61dc3bea4'): None,
    # IX IX_PAY_PAYMENT_CANCEL_CHARGEBACK_ID (FK), IX_PAY_PAYMENT_CANCEL_PII_RETENTION_END_DT
    ('PAY_PAYMENT_CANCEL', 'ix', 'c2c1049b59'): None,
    # IX IX_PAY_PAYMENT_CANCEL_REFUND_REQUEST_ID (FK, PYC-165 B)
    ('PAY_PAYMENT_CANCEL', 'ix', 'fee873ba40'): None,
    # REFUND_DEDUCTION_AMT > 0 ⇔ REFUND_DEDUCTION_REASON_CD NOT NULL
    ('PAY_PAYMENT_CANCEL_DETAIL', 'ck', 'dd78bb72cb'): None,
    # MANUAL_CHECK_REQUIRED_YN = Y ⇔ CANCEL_MANUAL_CHECK_REASON_CD NOT NULL. MANUAL_CHECK_RESOLVED_AT NOT NULL ⇔ MANUAL_CHECK_
    # RESOLVER_ADMIN_USER_ID NOT NULL이고, 완료 일시가 있으면 처리 필요 Y (PYC-20 A)
    ('PAY_PAYMENT_CANCEL_DETAIL', 'ck', 'b241af610d'): None,
    # 애플리케이션 검사 + 매일 검증 배치 (결제 취소와 결제 취소 상세에 걸친 조건, PYC-125 A, PYC-89 A). 어긋난 행은 결제 예외 수동 처리로 올린다: REFUND_METHOD_CD = BANK_TRA
    # NSFER이면 환불 계좌 컬럼 NOT NULL(파기 전). DEPOSIT_CREDIT이면 DEPOSIT_CREDIT_CONSENTED_AT NOT NULL (5-5 A, 5-6 A)
    ('PAY_PAYMENT_CANCEL_DETAIL', 'ck', '2f60f4cf41'): None,
    # 애플리케이션 검사 + 매일 검증 배치 (결제 취소와 결제 취소 상세에 걸친 조건, PYC-125 A, PYC-89 A). 어긋난 행은 결제 예외 수동 처리로 올린다: 환불 방법이 BANK_TRANSFER이고 처리 상
    # 태가 COMPLETED이면 ACCOUNT_HOLDER_VERIFY_RESULT_CD = MATCHED (5-6 A)
    ('PAY_PAYMENT_CANCEL_DETAIL', 'ck', '799562e902'): None,
    # IX IX_PAY_PAYMENT_CANCEL_DETAIL_REFUND_DUE_DT (함수 인덱스: 이행 전 행만, 5-8 A, 결제 취소 테이블에서 옮김)
    ('PAY_PAYMENT_CANCEL_DETAIL', 'ix', 'f31ad2fb04'): None,
    # IX IX_PAY_PAYMENT_CANCEL_DETAIL_MANUAL_CHECK_OPEN (함수 인덱스: 처리 필요 Y이고 완료 전인 행만 CREATED_AT), IX_PAY_PAYMENT_CANCEL_DETAIL_
    # MANUAL_CHECK_RESOLVER_ADMIN_USER_ID (FK) (PYC-20 A). 결제 취소 테이블에서 옮김, CREATED_AT은 취소 행과 같은 트랜잭션의 생성 일시
    ('PAY_PAYMENT_CANCEL_DETAIL', 'ix', 'a93d26a433'): None,
    # PG_SETTING_TYPE_CD = ROUTING이면 PG_CD, ROUTING_SCOPE_CD, PG_MID_VAL, MID_PURPOSE_CD, PRIORITY_SN, EFFECTIVE_START_AT NOT 
    # NULL이고 PRIORITY_SN >= 1, 카드사 계약·코드 대응 컬럼은 모두 NULL (PYC-99 B)
    ('PAY_PG_SETTING', 'ck', '0fb5ca8893'): None,
    # PG_SETTING_TYPE_CD = CARD_CONTRACT이면 CARD_COMPANY_CD, SETTLEMENT_METHOD_CD, EFFECTIVE_START_AT NOT NULL, PG_CD와 라우팅·코드 대
    # 응 컬럼은 모두 NULL (PYC-99 B, PYC-1 B)
    ('PAY_PG_SETTING', 'ck', '2181a0ee7b'): None,
    # PG_SETTING_TYPE_CD = CODE_MAPPING이면 PG_CD, PG_CODE_GROUP_CD, PG_CODE_VAL, STANDARD_CODE_VAL, OUTBOUND_USE_YN NOT NULL, 적
    # 용 기간과 라우팅·카드사 계약 컬럼은 모두 NULL (PYC-99 B, PYC-2 B)
    ('PAY_PG_SETTING', 'ck', '891c7961d2'): None,
    # ROUTING_SCOPE_CD = PAYMENT_METHOD이면 PAYMENT_METHOD_CD NOT NULL. PG_WINDOW이면 PAYMENT_METHOD_CD, EASY_PAY_PROVIDER_CD NULL
    # 이고 MID_PURPOSE_CD = GENERAL (PYC-100 A)
    ('PAY_PG_SETTING', 'ck', 'e883603075'): None,
    # PAYMENT_METHOD_CD = EASY_PAY ⇔ EASY_PAY_PROVIDER_CD NOT NULL (수단 NULL이면 간편결제사도 NULL)
    ('PAY_PG_SETTING', 'ck', 'c3bb2bf270'): None,
    # 라우팅 행이면 PAYMENT_METHOD_CD = ONE_CLICK ⇔ MID_PURPOSE_CD = BILLING. 수단이 NULL(통합 결제창)이면 BILLING일 수 없다. 결제 행의 같은 CHECK와 짝이다 
    # (PYC-104 A, 2-6 A)
    ('PAY_PG_SETTING', 'ck', 'a373fec06a'): None,
    # SETTLEMENT_METHOD_CD = CARD_DIRECT ⇔ CARD_MERCHANT_NO NOT NULL
    ('PAY_PG_SETTING', 'ck', 'e0fe973285'): None,
    # EFFECTIVE_END_AT IS NULL OR EFFECTIVE_END_AT > EFFECTIVE_START_AT (종료 NULL이면 통과)
    ('PAY_PG_SETTING', 'ck', '4d05b97c65'): None,
    # 같은 카드사의 계약 기간은 겹치지 않음 (애플리케이션 검사)
    ('PAY_PG_SETTING', 'ck', 'e1cc4f4748'): None,
    # 라우팅 우선순위 중복과 카드사 계약 기간 겹침은 행이 아직 없는 키에서도 두 등록이 함께 통과하지 않도록, 등록·수정 트랜잭션이 업무 키 이름 잠금 GET_LOCK('이름', 대기 초)(이름 PAY_PG_SETTIN
    # G:ROUTING:{범위}:{수단}:{간편결제사} 또는 PAY_PG_SETTING:CARD_CONTRACT:{카드사}, 64자를 넘으면 PAY_PG_SETTING: + 키의 SHA-256 앞 40자)을 잡은 뒤 검사
    # 하고 저장한다. MySQL 이름 잠금은 커밋 때 풀리지 않으므로 애플리케이션이 커밋·롤백 뒤 finally에서 RELEASE_LOCK을 부른다. 연결이 끊기면 저절로 풀린다 (PYC-105 A, PYC-155 A)
    ('PAY_PG_SETTING', 'ck', 'c999fd1c60'): None,
    # IX 라우팅 조회 (함수 인덱스: 라우팅이고 사용 중이며 삭제되지 않은 행만 (ROUTING_SCOPE_CD, PAYMENT_METHOD_CD, EASY_PAY_PROVIDER_CD, PRIORITY_SN), PYC
    # -99 B)
    ('PAY_PG_SETTING', 'ix', 'd4f3aa70c1'): None,
    # IX 카드사 계약 조회 (함수 인덱스: 카드사 계약 행만 (CARD_COMPANY_CD, EFFECTIVE_START_AT))
    ('PAY_PG_SETTING', 'ix', 'fec1090389'): None,
    # UK 받는 방향 (함수 UK: 코드 대응이고 삭제되지 않은 행만 값. UNIQUE ((CASE WHEN PG_SETTING_TYPE_CD = 'CODE_MAPPING' AND DELETED_AT IS NULL THE
    # N PG_CD END), (CASE … THEN PG_CODE_GROUP_CD END), (CASE … THEN PG_CODE_VAL END)), 세 칸의 조건은 같다, PYC-2 B, PYC-150 A)
    ('PAY_PG_SETTING', 'ix', '4f0d14ace0'): None,
    # UK 보내는 방향 (함수 UK: 코드 대응이고 OUTBOUND_USE_YN = Y이며 삭제되지 않은 행만 값. UNIQUE ((CASE WHEN PG_SETTING_TYPE_CD = 'CODE_MAPPING' AND
    #  OUTBOUND_USE_YN = 'Y' AND DELETED_AT IS NULL THEN PG_CD END), (CASE … THEN PG_CODE_GROUP_CD END), (CASE … THEN STANDARD
    # _CODE_VAL END)), 세 칸의 조건은 같다, PYC-2 B, PYC-150 A)
    ('PAY_PG_SETTING', 'ix', '608d8eb349'): None,
    # WEBHOOK_PROCESSING_STATUS_CD IN (RECEIVED, INQUIRY_FAILED, WAITING_MATCH) ⇔ NEXT_RETRY_AT NOT NULL. 상태는 NOT NULL이라 NULL 
    # 비교가 없다 (PYC-107 A, PYC-130 A)
    ('PAY_PG_WEBHOOK_INBOX', 'ck', 'c7faa5af4a'): None,
    # WEBHOOK_PROCESSING_STATUS_CD IN (IGNORED, WAITING_MATCH, NEEDS_REVIEW) ⇔ WEBHOOK_PROCESSING_REASON_CD NOT NULL (PYC-130 
    # A)
    ('PAY_PG_WEBHOOK_INBOX', 'ck', '17b09bb981'): None,
    # WEBHOOK_PROCESSING_STATUS_CD = NEEDS_REVIEW이면 REVIEW_REQUIRED_AT NOT NULL이고 REVIEW_RESOLVED_AT IS NULL. REVIEW_RESOLVED_
    # AT NOT NULL ⇔ REVIEW_RESOLVER_ADMIN_USER_ID NOT NULL, REVIEW_RESOLVED_AT NOT NULL이면 REVIEW_REQUIRED_AT NOT NULL (NULL이면 
    # 막는다) (PYC-130 A)
    ('PAY_PG_WEBHOOK_INBOX', 'ck', '623e28f3ab'): None,
    # WEBHOOK_PROCESSING_STATUS_CD = SIGNATURE_INVALID ⇔ SIGNATURE_VERIFICATION_RESULT_CD = INVALID. WEBHOOK_PROCESSING_STATUS
    # _CD = APPLIED이면 SIGNATURE_VERIFICATION_RESULT_CD IN (VALID, NOT_APPLICABLE): 검증 전 행은 적용할 수 없다 (PYC-128 B)
    ('PAY_PG_WEBHOOK_INBOX', 'ck', '07304bc659'): None,
    # WEBHOOK_VERIFICATION_METHOD_CD = NONE ⇔ SIGNATURE_VERIFICATION_RESULT_CD = NOT_APPLICABLE. SIGNATURE_VERIFICATION_RESULT
    # _CD = PENDING이면 WEBHOOK_VERIFICATION_METHOD_CD = ISSUED_SECRET_VALUE이고 WEBHOOK_VERIFICATION_VALUE_HASH NOT NULL (NULL이면 
    # 막는다) (PYC-128 B, PYC-134 A)
    ('PAY_PG_WEBHOOK_INBOX', 'ck', 'e2997c7568'): None,
    # SIGNATURE_VERIFICATION_RESULT_CD IN (VALID, INVALID) ⇔ VERIFIED_AT NOT NULL (PYC-134 A)
    ('PAY_PG_WEBHOOK_INBOX', 'ck', '3d8d0b32ed'): None,
    # LAST_FAILURE_STAGE_CD NOT NULL ⇔ LAST_FAILURE_CODE_VAL NOT NULL. WEBHOOK_PROCESSING_STATUS_CD = INQUIRY_FAILED이면 LAST_FA
    # ILURE_STAGE_CD NOT NULL (NULL이면 막는다) (PYC-131 A)
    ('PAY_PG_WEBHOOK_INBOX', 'ck', '4d3d05fbb4'): None,
    # MATCHED_PAYMENT_CANCEL_ID NOT NULL이면 MATCHED_PAYMENT_ID NOT NULL (취소 ID가 NULL이면 통과) (PYC-133 A)
    ('PAY_PG_WEBHOOK_INBOX', 'ck', '587fa13622'): None,
    # UK UK_PAY_PG_WEBHOOK_INBOX_DEDUPLICATION (함수 UK, PYC-152 A): UNIQUE ((CASE WHEN WEBHOOK_PROCESSING_STATUS_CD <> 'SIGNATU
    # RE_INVALID' THEN PG_CD END), (CASE WHEN WEBHOOK_PROCESSING_STATUS_CD <> 'SIGNATURE_INVALID' THEN DEDUPLICATION_KEY_VAL E
    # ND)). 서명 불일치 행은 키를 차지하지 않아, 같은 이벤트 ID의 진짜 웹훅이 뒤에 와도 저장된다. 발급 검증 값 방식은 키에 검증 값 해시가 들어가 검증 대기 중에도 가짜와 키가 다르다 (PYC-128 B). 
    # (11-2 A, PYC-106 A, PYC-152 A)
    ('PAY_PG_WEBHOOK_INBOX', 'ix', 'af86f25e38'): None,
    # IX IX_PAY_PG_WEBHOOK_INBOX_RECEIVED_AT (12개월 삭제 배치, PYC-152 A, 반영 때 더한 제안)
    ('PAY_PG_WEBHOOK_INBOX', 'ix', 'c9084edd8a'): None,
    # IX 처리 대상 (함수 인덱스: 상태 RECEIVED·INQUIRY_FAILED·WAITING_MATCH인 행만 NEXT_RETRY_AT). 새로 받은 행도 NEXT_RETRY_AT이 있어 이 인덱스에 든다 (PYC
    # -107 A). 처리기가 잡으면 NEXT_RETRY_AT이 처리 제한 시간 뒤로 밀려 멈춘 행만 다시 나타난다 (PYC-129 B)
    ('PAY_PG_WEBHOOK_INBOX', 'ix', '9bff9da25c'): None,
    # IX 운영 검토 목록 (함수 인덱스: 상태 NEEDS_REVIEW인 행만 REVIEW_REQUIRED_AT) (PYC-130 A)
    ('PAY_PG_WEBHOOK_INBOX', 'ix', 'b731e27ba6'): None,
    # IX: MATCHED_PAYMENT_ID, MATCHED_PAYMENT_CANCEL_ID (PYC-133 A), (PG_CD, PG_EVENT_ID_VAL) (PG 문의·키 규칙 변경 전후 대조, PYC-132 A)
    # , REVIEW_RESOLVER_ADMIN_USER_ID (FK)
    ('PAY_PG_WEBHOOK_INBOX', 'ix', '4f2cb39f46'): None,
}
COL = {
    # 주문번호(하이픈 포함 15자) + 결제 시도 차수 3자리 = 18자 (예: 20261124-K3F8QZ001). PG 주문번호로 보낸다. 재사용 금지 (2-8 B). CK: REGEXP_LIKE(PAYMENT_NO,
    #  '^[0-9]{8}-[2-9A-HJKMNP-Z]{6}[0-9]{3}$') (주문번호 CK와 같은 형식, PYC-22 A). [확인 필요: 계약 PG 주문번호 허용 문자·길이 (토스는 영문·숫자·-·_, 6~64자)
    # ]
    ('PAY_PAYMENT', 'PAYMENT_NO', 'CK (형식)'): None,
    # REGEXP_LIKE(MASKED_CARD_NUMBER_VAL, '\*') (8-1 A). 원클릭은 저장 결제수단의 값을 복사 (8-2 B). 회원 도메인과 같은 이름.
    ('PAY_PAYMENT_METHOD_DETAIL', 'MASKED_CARD_NUMBER_VAL', 'CK (`*` 포함)'): None,
    # 일시불 0 (2-4 A, 10-2 A).
    ('PAY_PAYMENT_METHOD_DETAIL', 'INSTALLMENT_MONTHS_CNT', 'CK (0~36)'): None,
    # 이 요청의 취소 행이 완료될 때 같은 트랜잭션에서 더한다 (취소 행 완료 전이 때만 더하므로 같은 응답을 다시 받아도 늘지 않는다). 결과 불명 금액은 넣지 않는다 (PYC-143 A).
    ('PAY_REFUND_REQUEST', 'PAYMENT_REFUND_COMPLETED_AMT', 'CK (0 ~ 원결제 환불 지시 금액)'): None,
    # 이 요청을 가리키는 적립금 원장 복원이 확정될 때 같은 트랜잭션에서 더한다. 구매 적립 회수는 넣지 않는다 (PYC-143 A).
    ('PAY_REFUND_REQUEST', 'POINT_RESTORE_COMPLETED_AMT', 'CK (0 ~ 적립금 복원 지시 금액)'): None,
    # 주문 때 쓴 예치금의 복원이 확정될 때 더한다. 원결제를 예치금으로 받은 환불은 원결제 환불 완료 누계에만 넣는다 (PYC-143 A).
    ('PAY_REFUND_REQUEST', 'DEPOSIT_RESTORE_COMPLETED_AMT', 'CK (0 ~ 예치금 복원 지시 금액)'): None,
}
GEN = {
}
TABLE = {}
