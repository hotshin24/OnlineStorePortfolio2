# DLV DDL 대응 파일 (구현 결정 IM-10 A, IM-11 A). ddl/gen.py --stub이 키를 더하고, 값은 손으로 적는다.
# 값: [('CK', 이름, 식) | ('UK'|'IX', 이름, '컬럼, 컬럼' 또는 '(식)') | ('FK', 이름, '컬럼', 부모 테이블, '부모 컬럼')
#      | ('APP'|'BATCH'|'NOTE', 설명) | ('AUTO', 설명)] 의 목록. None = 아직 안 옮김. APP 앱 검사, BATCH 매일 검증, NOTE 설명, AUTO 다른 칸에서 만듦.
# 키 해시는 정의서 문장 sha1 앞 10자라, 문장이 바뀌면 새 키가 생기고 옛 키는 --stub 출력에 "사라진 키"로 나온다.
ROWS = {
    # CLAIM_ID: 원인이 교환 재발송·수선 재발송이면 NOT NULL, 주문이면 NULL, 사고 재발송·반송 재발송·출고 누락 재발송이면 제약 없음 (NULL이면 통과). 비주문 출고이면 유형이 보상품일 때 NOT 
    # NULL, 다른 유형이면 NULL
    ('DLV_SHIPMENT_REQUEST', 'ck', '734340df4e'): None,
    # ORDER_ID: 원인이 비주문 출고이면 NULL, 다른 원인이면 NOT NULL (DC-40 A)
    ('DLV_SHIPMENT_REQUEST', 'ck', 'c76a56b920'): None,
    # NON_ORDER_TYPE_CD, NON_ORDER_REASON_DESC: 원인이 비주문 출고이면 NOT NULL, 다른 원인이면 NULL (DC-45 A). MEMBER_ID: 원인이 비주문 출고가 아니면 NULL
    #  (비주문이면 NULL이어도 통과) (DC-42 A)
    ('DLV_SHIPMENT_REQUEST', 'ck', 'd7758d0295'): None,
    # SOURCE_WAYBILL_ACCIDENT_ID: 원인이 사고 재발송이면 NOT NULL, 다른 원인이면 NULL
    ('DLV_SHIPMENT_REQUEST', 'ck', '4667f16de7'): None,
    # SOURCE_WAYBILL_ID: 원인이 반송 재발송·출고 누락 재발송이면 NOT NULL, 다른 원인이면 NULL (DC-33 A, DC-37 A)
    ('DLV_SHIPMENT_REQUEST', 'ck', 'dd5ebf88ec'): None,
    # PRECEDING_PICKUP_REQUEST_ID: 원인이 교환 재발송이 아니면 NULL (교환 재발송이면 NULL이어도 통과 = 맞교환). 상태가 회수 도착 대기이면 NOT NULL (DC-34 A). 선행 회수 
    # 요청이 회수 완료가 되면 대기를 푼다 (DC-58 A)
    ('DLV_SHIPMENT_REQUEST', 'ck', '5baf5eb42b'): None,
    # DEADLINE_BASE_DT, LEGAL_SHIP_DEADLINE_DT: 원인이 주문이면 둘 다 NOT NULL, 원인이 비주문 출고이면 둘 다 NULL. 둘 다 있으면 기한 >= 기산일
    ('DLV_SHIPMENT_REQUEST', 'ck', '279a29b53a'): None,
    # GUARANTEED_ARRIVAL_DT, GUARANTEE_SHIP_CUTOFF_AT: 서비스 유형이 도착 보장이면 둘 다 NOT NULL, 일반이면 둘 다 NULL (DC-4 A, DC-55 A)
    ('DLV_SHIPMENT_REQUEST', 'ck', 'e75fa55246'): None,
    # INTERNAL_SHIP_TARGET_DT: 원인이 주문이면 NULL, 다른 원인이면 NOT NULL (DC-54 A)
    ('DLV_SHIPMENT_REQUEST', 'ck', '4f4c905a06'): None,
    # ORIGINAL_AGREED_SUPPLY_DT, AGREED_SUPPLY_BASIS_CD: AGREED_SUPPLY_DT가 NOT NULL이면 둘 다 NOT NULL, NULL이면 둘 다 NULL (DC-56 A, 
    # DC-57 A)
    ('DLV_SHIPMENT_REQUEST', 'ck', 'bf025d923f'): None,
    # HOLD_RELEASED_AT이 NOT NULL이면 HELD_AT NOT NULL이고 해제 >= 보류. HELD_AT이 NULL이면 SHIPMENT_HOLD_REASON_CD도 NULL
    ('DLV_SHIPMENT_REQUEST', 'ck', 'e9138acbf5'): None,
    # 보류 중 ⇔ 남은 보류: (HELD_AT IS NOT NULL AND HOLD_RELEASED_AT IS NULL) ⇔ ACTIVE_HOLD_CNT > 0 (양방향, DC-149 A). HOLD_RELEASED_AT
    # 이 NOT NULL이면 ACTIVE_HOLD_CNT = 0 (DC-142 A)
    ('DLV_SHIPMENT_REQUEST', 'ck', '46180dca89'): None,
    # 상태가 취소이면 CANCELED_AT, 취소 사유 NOT NULL. 다른 상태이면 둘 다 NULL
    ('DLV_SHIPMENT_REQUEST', 'ck', 'de505d9ba8'): None,
    # REQUEST_COMPLETED_AT: 상태가 출고 완료이면 NOT NULL이고 >= REQUESTED_AT, 다른 상태이면 NULL (DC-49 A)
    ('DLV_SHIPMENT_REQUEST', 'ck', '47b86b5a0d'): None,
    # WAREHOUSE_RELEASED_AT: 상태가 창고 작업 중·일부 출고·출고 완료이면 NOT NULL (다른 상태는 NULL이어도 통과) (DC-49 A)
    ('DLV_SHIPMENT_REQUEST', 'ck', 'befc598c34'): None,
    # 상태가 출고 가능일 대기이면 AGREED_SUPPLY_DT NOT NULL (DC-51 A)
    ('DLV_SHIPMENT_REQUEST', 'ck', 'f1b77d1351'): None,
    # 예외 수동 처리: 사유와 표시 일시는 둘 다 NULL이거나 둘 다 NOT NULL. 완료 일시가 NOT NULL이면 표시 일시 NOT NULL이고 완료 >= 표시
    ('DLV_SHIPMENT_REQUEST', 'ck', 'b321bf410f'): None,
    # UK SHIPMENT_REQUEST_KEY_VAL (생성 중복 방지, DC-31 A)
    ('DLV_SHIPMENT_REQUEST', 'ix', 'cc46a0d21e'): None,
    # UK (SHIPMENT_REQUEST_ID, REQUEST_REASON_CD) (요청 상품의 복합 FK 대상, DC-5 A 후속 A)
    ('DLV_SHIPMENT_REQUEST', 'ix', '073c5ba7d8'): None,
    # IX ORDER_ID, CLAIM_ID (FK 없는 값 참조, 5-1 B), WAREHOUSE_ID (FK, DC-66 A), SOURCE_WAYBILL_ACCIDENT_ID, SOURCE_WAYBILL_ID, PR
    # ECEDING_PICKUP_REQUEST_ID (FK), MEMBER_ID (값 참조)
    ('DLV_SHIPMENT_REQUEST', 'ix', '854c3cd74f'): None,
    # IX (SHIPMENT_REQUEST_STATUS_CD, SHIP_DUE_DT) (기한 임박·초과 감시, 세부 5-9)
    ('DLV_SHIPMENT_REQUEST', 'ix', 'ca1e25650f'): None,
    # IX (SHIPMENT_REQUEST_STATUS_CD, STATUS_CHANGED_AT) (상태 정체 감시, DC-49 A)
    ('DLV_SHIPMENT_REQUEST', 'ix', '445a591968'): None,
    # IX IX_DLV_SHIPMENT_REQUEST_MANUAL_CHECK_OPEN (함수 인덱스 ((CASE WHEN MANUAL_CHECK_FLAGGED_AT IS NOT NULL AND MANUAL_CHECK_RE
    # SOLVED_AT IS NULL THEN MANUAL_CHECK_FLAGGED_AT END)), 예외 처리함)
    ('DLV_SHIPMENT_REQUEST', 'ix', '6fae04bc81'): None,
    # 대상 3개(ORDER_ITEM_ID, FREEBIE_ORDER_ID, CLAIM_ITEM_ID): 원인이 비주문 출고이면 셋 다 NULL, 다른 원인이면 정확히 하나만 NOT NULL (선행 6, DC-40 A)
    ('DLV_SHIPMENT_REQUEST_ITEM', 'ck', '7eddf7a183'): None,
    # 실물 2개(SKU_ID, FREEBIE_ITEM_ID) 중 정확히 하나만 NOT NULL. FREEBIE_ORDER_ID가 NOT NULL이면 FREEBIE_ITEM_ID NOT NULL, ORDER_ITEM_ID가
    #  NOT NULL이면 SKU_ID NOT NULL (DC-67 A)
    ('DLV_SHIPMENT_REQUEST_ITEM', 'ck', '32cee38dc4'): None,
    # PACKED_TOTAL_QTY + OUT_OF_STOCK_QTY + CANCELED_QTY + CANCEL_PENDING_QTY <= REQUEST_QTY, SHIPPED_QTY <= PACKED_TOTAL_QTY 
    # (DC-111 A, DC-109 A. 출고 수량은 포장 수량 합계에 들어 있어 따로 더하지 않는다)
    ('DLV_SHIPMENT_REQUEST_ITEM', 'ck', '484550977d'): None,
    # RESHIP_BASIS_CD: 원인이 출고 누락 재발송이면 SHORTAGE, 반송 재발송이면 WHOLE_BOX, 사고 재발송이면 NOT NULL(값 셋 중 하나), 다른 원인이면 NULL (DC-106 A)
    ('DLV_SHIPMENT_REQUEST_ITEM', 'ck', '11c33d75e0'): None,
    # OUT_OF_STOCK_QTY = 0이면 OUT_OF_STOCK_EVENT_CNT = 0이고 LAST_OUT_OF_STOCK_AT, LAST_OUT_OF_STOCK_REASON_CD가 NULL. 1 이상이면 횟수 >
    # = 1이고 두 컬럼 NOT NULL (DC-107 A, DC-108 A)
    ('DLV_SHIPMENT_REQUEST_ITEM', 'ck', 'ac5e5b60ba'): None,
    # CANCEL_PENDING_QTY = 0이면 CANCEL_PENDING_SINCE_AT NULL, 1 이상이면 NOT NULL (DC-109 A)
    ('DLV_SHIPMENT_REQUEST_ITEM', 'ck', '9117f10004'): None,
    # CANCELED_QTY = 0이면 LAST_CANCELED_AT, LAST_CANCEL_REASON_CD가 NULL, 1 이상이면 둘 다 NOT NULL. LAST_CANCEL_REASON_CD <> OUT_OF_S
    # TOCK (NULL이면 통과) (DC-110 B)
    ('DLV_SHIPMENT_REQUEST_ITEM', 'ck', 'c91e60c2e2'): None,
    # 원인 × 대상 구분 TARGET_TYPE_CD (DC-5 A 후속 A, DC-48 B): 주문·출고 누락 재발송 = ORDER_ITEM·ORDER_FREEBIE / 교환·수선 재발송 = CLAIM_ITEM / 비주문
    #  출고 = NONE / 사고·반송 재발송 = NONE이 아님 (원래 행과 같은 구분인지는 애플리케이션이 ORIGINAL_SHIPMENT_REQUEST_ITEM_ID로 검사)
    ('DLV_SHIPMENT_REQUEST_ITEM', 'ck', 'f028dcc2c5'): None,
    # ORIGINAL_WAYBILL_ID, ORIGINAL_SHIPMENT_REQUEST_ITEM_ID: 둘 다 NULL이거나 둘 다 NOT NULL. 원인이 사고·반송·출고 누락 재발송이면 NOT NULL, 다른 원인이
    # 면 NULL (DC-47 B)
    ('DLV_SHIPMENT_REQUEST_ITEM', 'ck', '084ab6e004'): None,
    # FK FK_DLV_SHIPMENT_REQUEST_ITEM_REQUEST_REASON (SHIPMENT_REQUEST_ID, REQUEST_REASON_CD) → DLV_SHIPMENT_REQUEST UK (부모 값과
    #  같게 보장, DC-5 A 후속 A)
    ('DLV_SHIPMENT_REQUEST_ITEM', 'ix', '9a4c48722b'): None,
    # FK FK_DLV_SHIPMENT_REQUEST_ITEM_ORIGINAL (ORIGINAL_WAYBILL_ID, ORIGINAL_SHIPMENT_REQUEST_ITEM_ID) → DLV_WAYBILL_ITEM PK 
    # (DC-47 B)
    ('DLV_SHIPMENT_REQUEST_ITEM', 'ix', 'cfa74cf679'): None,
    # UK 함수 인덱스 3개 (같은 요청 안 같은 대상·같은 원래 줄 중복 방지, DC-114 A·재확인 A): (SHIPMENT_REQUEST_ID, ORDER_ITEM_ID, (COALESCE(ORIGINAL_SHIP
    # MENT_REQUEST_ITEM_ID, 0))), (SHIPMENT_REQUEST_ID, FREEBIE_ORDER_ID, (COALESCE(ORIGINAL_SHIPMENT_REQUEST_ITEM_ID, 0))), (
    # SHIPMENT_REQUEST_ID, CLAIM_ITEM_ID, (COALESCE(ORIGINAL_SHIPMENT_REQUEST_ITEM_ID, 0))). 대상이 NULL인 행은 걸리지 않는다. 원래 줄이 없으면 0
    # 이라 같은 대상 두 줄을 막고, 재발송은 원래 줄마다 한 줄을 허용한다(합포장 박스 전체 재발송)
    ('DLV_SHIPMENT_REQUEST_ITEM', 'ix', '2da85874f4'): None,
    # IX SHIPMENT_REQUEST_ID (FK), SKU_ID (FK), ORDER_ITEM_ID, FREEBIE_ORDER_ID, CLAIM_ITEM_ID (값 참조), (ORIGINAL_WAYBILL_ID, O
    # RIGINAL_SHIPMENT_REQUEST_ITEM_ID) (FK)
    ('DLV_SHIPMENT_REQUEST_ITEM', 'ix', '5e1a5205f0'): None,
    # 상태가 출발 대기·출발 전 취소이면 SHIPPED_AT NULL, 다른 상태이면 SHIPPED_AT NOT NULL (DC-64 A, DC-115 A)
    ('DLV_SHIPMENT', 'ck', '40a7ef5b09'): None,
    # 상태가 배송 완료이면 DELIVERED_AT NOT NULL
    ('DLV_SHIPMENT', 'ck', '443c1b04a5'): None,
    # CLOSED_AT: 상태가 배송 완료·반송 완료·분실·혼합 종결·출발 전 취소·출고 확정 무효이면 NOT NULL, 다른 상태이면 NULL (DC-116 A)
    ('DLV_SHIPMENT', 'ck', 'c0dc307496'): None,
    # 운송장 결과 수: DELIVERED_WAYBILL_CNT + RETURNED_WAYBILL_CNT + LOST_WAYBILL_CNT <= VALID_WAYBILL_CNT. 상태가 배송 완료이면 배송 수 = 유효 수 
    # > 0, 반송 완료이면 반송 수 = 유효 수 > 0, 분실이면 분실 수 = 유효 수 > 0, 혼합 종결이면 세 수 합 = 유효 수 > 0이고 셋 중 어느 것도 유효 수와 같지 않음, 출고·배송 중·일부 배송 완료·반
    # 송 중이면 세 수 합 < 유효 수 (DC-117 A, DC-116 A)
    ('DLV_SHIPMENT', 'ck', 'faa8a8e0b1'): None,
    # CANCEL_REQUESTED_AT, SHIPMENT_CANCEL_REASON_CD는 둘 다 NULL이거나 둘 다 NOT NULL. 상태가 출발 대기·출발 전 취소가 아니면 둘 다 NULL. 상태가 출발 전 취소이면
    #  둘 다 NOT NULL이고 CANCELED_AT NOT NULL, 다른 상태이면 CANCELED_AT NULL (DC-115 A)
    ('DLV_SHIPMENT', 'ck', 'ae0400929e'): None,
    # DISPATCH_VOIDED_AT, DISPATCH_VOID_REASON_CD: 상태가 출고 확정 무효이면 둘 다 NOT NULL, 다른 상태이면 둘 다 NULL (DC-119 A)
    ('DLV_SHIPMENT', 'ck', 'c1925aa8b9'): None,
    # 예외 수동 처리: 출고 요청과 같은 규칙 (DC-120 A)
    ('DLV_SHIPMENT', 'ck', 'f583694337'): None,
    # REMOTE_AREA_CD = NONE이면 REMOTE_AREA_POSTCODE_ID NULL, 다른 값이면 NOT NULL
    ('DLV_SHIPMENT', 'ck', 'a947239005'): None,
    # IX REMOTE_AREA_POSTCODE_ID, WAREHOUSE_ID (FK, DC-66 A), (SHIPMENT_STATUS_CD, SHIPPED_AT)
    ('DLV_SHIPMENT', 'ix', '92d12185b7'): None,
    # IX (SHIPMENT_STATUS_CD, STATUS_CHANGED_AT) (정체 목록, DC-121 A)
    ('DLV_SHIPMENT', 'ix', '02c231e4d8'): None,
    # IX IX_DLV_SHIPMENT_MANUAL_CHECK_OPEN (함수 인덱스, 출고 요청과 같은 식, DC-120 A)
    ('DLV_SHIPMENT', 'ix', '4209e016ae'): None,
    # IX PII_RETENTION_END_DT (파기 배치, 선행 7)
    ('DLV_SHIPMENT', 'ix', '9b272c534a'): None,
    # 상태가 배송 완료이면 DELIVERED_AT NOT NULL. DELIVERED_AT이 NULL이면 근거 코드·위치·수령 방법·인도 증빙 참조값도 NULL (DC-138 A)
    ('DLV_WAYBILL', 'ck', 'c05fe65e10'): None,
    # MANUAL_DELIVERY_BASIS_DESC, MANUAL_DELIVERY_INPUT_AT, MANUAL_DELIVERY_INPUT_ADMIN_ID는 모두 NULL이거나 모두 NOT NULL이고, NOT NULL
    # 이면 DELIVERED_AT NOT NULL (DC-70 A)
    ('DLV_WAYBILL', 'ck', 'd4a402b7d8'): None,
    # COURIER_RATE_ID, BASE_FREIGHT_AMT, SURCHARGE_FREIGHT_AMT, FREIGHT_BEARER_CD는 모두 NULL이거나 모두 NOT NULL (포장 전에는 NULL)
    ('DLV_WAYBILL', 'ck', '2810552173'): None,
    # PACK_VERIFIED_AT, PACK_VERIFIED_ADMIN_ID, PACK_VERIFICATION_METHOD_CD는 모두 NULL이거나 모두 NOT NULL (DC-77 B)
    ('DLV_WAYBILL', 'ck', 'a9dfd3fcf2'): None,
    # 예외 수동 처리: 출고 요청과 같은 규칙
    ('DLV_WAYBILL', 'ck', '3d47a7bbde'): None,
    # IX SHIPMENT_ID, EXTERNAL_VENDOR_ID, COURIER_RATE_ID (FK)
    ('DLV_WAYBILL', 'ix', 'aad9d24b92'): None,
    # IX (WAYBILL_STATUS_CD, STATUS_EVENT_OCCURRED_AT) (추적 멈춤 감지, 세부 4-10)
    ('DLV_WAYBILL', 'ix', '5120f887fa'): None,
    # IX IX_DLV_WAYBILL_MANUAL_CHECK_OPEN (함수 인덱스, 출고 요청과 같은 식)
    ('DLV_WAYBILL', 'ix', '0212d674fd'): None,
    # CONFIRMED_SHORTAGE_QTY >= 0, DAMAGED_QTY >= 0, CONFIRMED_SHORTAGE_QTY + DAMAGED_QTY <= PACKED_QTY (DC-73 B)
    ('DLV_WAYBILL_ITEM', 'ck', 'b4826c2824'): None,
    # SHORTAGE_CONFIRMED_AT, SHORTAGE_CONFIRMED_ADMIN_ID, SHORTAGE_CAUSE_CD, SHORTAGE_CONFIRM_BASIS_DESC는 모두 NULL이거나 모두 NOT NU
    # LL. 모두 NULL이면 두 수량과 PREVIOUS_CONFIRMED_SHORTAGE_QTY는 0 (DC-73 B, DC-162 A)
    ('DLV_WAYBILL_ITEM', 'ck', '52ad8a0f46'): None,
    # SHORTAGE_CAUSE_CD가 NOT NULL이면: CONFIRMED_SHORTAGE_QTY = 0이면 NO_SHORTAGE, 1 이상이면 NO_SHORTAGE가 아님 (DC-125 A)
    ('DLV_WAYBILL_ITEM', 'ck', '8a6b65e884'): None,
    # DAMAGE_CAUSE_CD: DAMAGED_QTY >= 1이면 NOT NULL, 0이면 NULL (DC-125 A)
    ('DLV_WAYBILL_ITEM', 'ck', 'bf45a8f287'): None,
    # 재발송 캐시: SHORTAGE_RESHIPPED_QTY <= CONFIRMED_SHORTAGE_QTY, DAMAGE_RESHIPPED_QTY <= DAMAGED_QTY, WHOLE_BOX_RESHIPPED_QTY <
    # = PACKED_QTY, 모두 >= 0 (DC-123 A, DC-103 재확인 B)
    ('DLV_WAYBILL_ITEM', 'ck', 'a4c9dd5960'): None,
    # SHORTAGE_RESHIPPED_QTY + DAMAGE_RESHIPPED_QTY + WHOLE_BOX_RESHIPPED_QTY + UNDELIVERED_CANCELED_QTY <= PACKED_QTY, UNDELI
    # VERED_CANCELED_QTY >= 0 (DC-128 A)
    ('DLV_WAYBILL_ITEM', 'ck', '7bd1441188'): None,
    # RETURNED_QTY >= 0 AND RETURNED_QTY <= PACKED_QTY (NULL이면 통과, 반송이 아닌 줄, DC-104 A)
    ('DLV_WAYBILL_ITEM', 'ck', 'c4a1b8045a'): None,
    # 반송 수량 확정: RETURNED_QTY와 RETURNED_QTY_STATUS_CD는 둘 다 NULL이거나 둘 다 NOT NULL. 상태가 FINALIZED이면 확정 일시·관리자·배정 근거 모두 NOT NULL, 다
    # 른 상태이면 모두 NULL (DC-127 A)
    ('DLV_WAYBILL_ITEM', 'ck', 'bd2194a53c'): None,
    # WAYBILL_ACCIDENT_ID: SHORTAGE_CAUSE_CD = COURIER_PARTIAL_LOSS도 DAMAGE_CAUSE_CD = COURIER_DAMAGE도 아니면 NULL (SHORTAGE_CAUS
    # E_CD가 NULL이면 통과, DC-105 A, DC-125 A)
    ('DLV_WAYBILL_ITEM', 'ck', 'd122739d68'): None,
    # SHIPMENT_REVERSED_QTY >= 0, SHIPMENT_REVERSED_QTY <= CONFIRMED_SHORTAGE_QTY, 1 이상이면 SHORTAGE_CAUSE_CD = WAREHOUSE_OMISSI
    # ON이고 SHIPMENT_REVERSED_AT NOT NULL, 0이면 SHIPMENT_REVERSED_AT NULL (DC-126 A)
    ('DLV_WAYBILL_ITEM', 'ck', '7a9af82637'): None,
    # IX SHIPMENT_REQUEST_ITEM_ID (FK, PK 두 번째 컬럼)
    ('DLV_WAYBILL_ITEM', 'ix', '280f41169b'): None,
    # IX STOCK_COMMITMENT_ID (값 참조, 출고 되돌림 조회, DC-75 A)
    ('DLV_WAYBILL_ITEM', 'ix', 'e007a61669'): None,
    # IX WAYBILL_ACCIDENT_ID (FK, DC-105 A)
    ('DLV_WAYBILL_ITEM', 'ix', '5ca76f745d'): None,
    # 테이블 간 조건 (DC-175 A, DC-177 A): 묶음 불가 줄. 출고 요청 상품 BUNDLE_DELIVERY_YN = N인 줄이 든 운송장에는 그 줄 하나만 있다(송장 취소가 아닌 운송장). 운송장 상품 줄을
    #  더하는 트랜잭션과 포장 확인 트랜잭션에서 애플리케이션이 검사해 거부하고, 매일 검증 배치가 N 줄과 다른 줄이 같은 운송장에 있는 행을 찾는다. 예: 향수(N)와 니트를 한 박스에 담고 포장 확인을 누르면 거부
    ('DLV_WAYBILL_ITEM', 'ix', '5da2c06db5'): None,
    # SHIPMENT_REQUEST_ID와 SHIPMENT_ID 중 정확히 하나만 NOT NULL (선행 6)
    ('DLV_STATUS_HIST', 'ck', '54ac6c5674'): None,
    # 전·후 상태 값: 요청 대상이면 출고 요청 상태 값, 출고 대상이면 출고 상태 값 (BEFORE_STATUS_CD가 NULL이면 통과)
    ('DLV_STATUS_HIST', 'ck', '46a65e490e'): None,
    # 사건 유형 (DC-140 A): 최초 생성 ⇔ BEFORE_STATUS_CD NULL. 상태 전이이면 전 상태 NOT NULL이고 전 ≠ 후. 보류 적용·해제, 출발 전 취소 요청·철회이면 전 = 후 (NULL이면 
    # 막음). 보류 사건은 SHIPMENT_REQUEST_ID NOT NULL, 출발 전 취소 사건은 SHIPMENT_ID NOT NULL
    ('DLV_STATUS_HIST', 'ck', 'c6a25002dc'): None,
    # 보류 (DC-142 A): 보류 적용 ⇔ SHIPMENT_HOLD_REASON_CD NOT NULL. 보류 해제 ⇔ RELEASED_STATUS_HIST_ID, HOLD_RELEASE_REASON_CD 둘 다 NOT
    #  NULL. 보류 적용·해제 ⇔ AFTER_ACTIVE_HOLD_CNT NOT NULL
    ('DLV_STATUS_HIST', 'ck', '87bb9027d2'): None,
    # 정정 (DC-144 A): 정정 ⇔ CORRECTED_STATUS_HIST_ID, STATUS_CORRECTION_TYPE_CD 둘 다 NOT NULL
    ('DLV_STATUS_HIST', 'ck', 'da10f78a26'): None,
    # 원인 (DC-143 A): 출고 대상이면 SOURCE_SHIPMENT_ID NULL. SOURCE_TRACKING_EVENT_ID가 NOT NULL이면 SOURCE_WAYBILL_ID NOT NULL. OUT_OF_
    # STOCK_PROCESS_KEY_VAL이 NOT NULL이면 SOURCE_SHIPMENT_REQUEST_ITEM_ID NOT NULL
    ('DLV_STATUS_HIST', 'ck', 'f5818512ad'): None,
    # 판정 수량 (DC-146 A, DC-151 A): 사건 유형이 최초 생성·상태 전이·정정이면 요청 대상은 요청 수량 2개 NOT NULL·운송장 수 4개 NULL, 출고 대상은 운송장 수 4개 NOT NULL·요청 
    # 수량 2개 NULL. 보류 적용·해제, 출발 전 취소 요청·철회이면 6개 모두 NULL. 배송 완료 + 반송 완료 + 분실 <= 유효 (NULL이면 통과)
    ('DLV_STATUS_HIST', 'ck', 'ddf15591e3'): None,
    # UK1 (SHIPMENT_REQUEST_ID, TARGET_ROW_VER), UK2 (SHIPMENT_ID, TARGET_ROW_VER) (DC-141 A), UK3 RELEASED_STATUS_HIST_ID (DC
    # -142 A)
    ('DLV_STATUS_HIST', 'ix', '11dffa373e'): None,
    # IX (SHIPMENT_REQUEST_ID, CHANGED_AT), (SHIPMENT_ID, CHANGED_AT) (FK)
    ('DLV_STATUS_HIST', 'ix', 'dce22ac7f6'): None,
    # IX SOURCE_SHIPMENT_ID, SOURCE_WAYBILL_ID, SOURCE_SHIPMENT_REQUEST_ITEM_ID, SOURCE_WAYBILL_ACCIDENT_ID, CORRECTED_STATUS_
    # HIST_ID (FK), SOURCE_TRACKING_EVENT_ID, SOURCE_ORDER_RECORD_ID, BATCH_RUN_ID (값 참조) (DC-143 A, DC-144 A)
    ('DLV_STATUS_HIST', 'ix', 'fee51bc8e0'): None,
}
COL = {
    # 부모 출고 요청 취소 사유 SHIPMENT_REQUEST_CANCEL_REASON_CD의 값 목록을 재사용한다(값 목록 CK를 함께 고친다). 결품은 줄에서는 결품 수량으로 남으므로 CK로 막는다. 일시와 함께 NU
    # LL / NOT NULL (CK) (DC-110 B).
    ('DLV_SHIPMENT_REQUEST_ITEM', 'LAST_CANCEL_REASON_CD', 'CK (값 목록, 결품 제외)'): None,
    # 창고 작업 지시서와 출고 확인에 쓰는 유일한 배송 업무 번호 (DC-1 B). 재사용 금지. 출고 생성일 8자리 + 하이픈 + 무작위 6자리 (예: 20261205-K3F8QZ), 하이픈 포함 15자. 무작위 부분은
    #  영문 대문자·숫자에서 헷갈리는 글자(0, O, 1, I, L)를 뺀 31개 문자. CK 형식: ^[0-9]{8}-[2-9A-HJKMNP-Z]{6}$. 앞 8자리는 한국 시간 기준 CREATED_AT의 일자다. UK
    #  충돌 때 애플리케이션이 다시 만든다. 주문번호와 같은 규칙이다 (DC-172 A, 주문 OC-5
    ('DLV_SHIPMENT', 'SHIPMENT_NO', 'CK (형식)'): None,
    # 반송 완료된 박스에서 이 줄의 상품이 창고로 돌아온 수량. 반송이 아니면 NULL. 반송 완료 처리 때 담은 수량으로 채우고, WMS가 센 결과가 다르면 정정한다(정정 경위는 관리자 작업 로그). 합포장 박스에 같은
    #  SKU가 두 주문으로 들어 있어도 주문 상품 줄별로 남아, 반송 재발송을 하지 않을 때의 취소·환급 수량과 반송 재발송 수량의 근거가 된다 (DC-104 A, DC-33 A). 재고 원장의 반송 입고는 운송장 + 
    # SKU 단위다 (재고 IC-94 A). 임시값인지 확정값인지는 반송 수량 상태가 가른다 (DC-127 A).
    ('DLV_WAYBILL_ITEM', 'RETURNED_QTY', 'CK (>= 0, <= `PACKED_QTY`)'): None,
}
GEN = {
}
TABLE = {}
