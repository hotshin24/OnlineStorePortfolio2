# INV DDL 대응 파일 (구현 결정 IM-10 A, IM-11 A). ddl/gen.py --stub이 키를 더하고, 값은 손으로 적는다.
# 값: [('CK', 이름, 식) | ('UK'|'IX', 이름, '컬럼, 컬럼' 또는 '(식)') | ('FK', 이름, '컬럼', 부모 테이블, '부모 컬럼')
#      | ('APP'|'BATCH'|'NOTE', 설명) | ('AUTO', 설명)] 의 목록. None = 아직 안 옮김. APP 앱 검사, BATCH 매일 검증, NOTE 설명, AUTO 다른 칸에서 만듦.
# 키 해시는 정의서 문장 sha1 앞 10자라, 문장이 바뀌면 새 키가 생기고 옛 키는 --stub 출력에 "사라진 키"로 나온다.
ROWS = {
    # AVAILABLE_QTY >= 0 (3-3 A). 수량 컬럼 7개는 각각 >= 0 (2-6 A). 생성 컬럼 3개는 세지 않는다
    ('INV_STOCK', 'ck', '80d0e46c00'): None,
    # FIRST_SELLABLE_AT IS NOT NULL AND GENERAL_ORDERABLE_QTY = 0이면 SOLD_OUT_AT NOT NULL, 아니면 NULL (IC-1 A, IC-17 A, IC-71 A).
    #  FIRST_SELLABLE_AT이 NULL이면 조건이 거짓이라 SOLD_OUT_AT은 NULL이어야 한다. 이 CK를 건다: 수량·안전 재고를 바꾸는 모든 UPDATE가 같은 문장에서 SOLD_OUT_AT, FIR
    # ST_SELLABLE_AT, STOCK_QUANTITY_CHANGED_AT을 고친다. 어디서 모아 고칠지는 백엔드 설계 때 정한다 (IC-73 A, 넘김 사항)
    ('INV_STOCK', 'ck', '95bff1e814'): None,
    # GENERAL_ORDERABLE_QTY > 0이면 FIRST_SELLABLE_AT NOT NULL (한 번 채우면 비우지 않음, IC-71 A)
    ('INV_STOCK', 'ck', '2d5d628e4f'): None,
    # SAFETY_STOCK_MANUAL_YN = 'Y' OR SAFETY_STOCK_MANUAL_END_DT IS NULL (수동 지정 N이면 종료일 NULL, IC-129 B)
    ('INV_STOCK', 'ck', '0f019f1728'): None,
    # STOCK_GRADE_CANDIDATE_CD와 STOCK_GRADE_CANDIDATE_MONTH_CNT는 둘 다 NULL이거나 둘 다 NOT NULL. 후보는 COALESCE(STOCK_GRADE_CD, NONE)과
    #  달라야 한다 (IC-458 A)
    ('INV_STOCK', 'ck', 'f91a610e72'): None,
    # UK UK_INV_STOCK_SKU_WAREHOUSE (SKU_ID, WAREHOUSE_ID) (IC-42 B로 SKU만 남아 일반 UK). SKU만으로 찾는 조회(상품 상세의 창고 합계)와 PRD_SKU FK 인덱
    # 스를 이 UK가 맡는다 (IC-74 A)
    ('INV_STOCK', 'ix', 'c54ad32747'): None,
    # IX LOCATION_ID (FK, 로케이션을 지우거나 사용 중지하기 전 검사, IC-353 재확인 A)
    ('INV_STOCK', 'ix', '87ad6a6ed6'): None,
    # UK (STOCK_ID, SKU_ID): 입고 예정 복합 FK 2개가 가리키는 키. 현재고 ID가 PK라 중복은 생기지 않고, 이동의 출발·도착 현재고가 같은 SKU임을 DB가 막는다 (IC-366 A)
    ('INV_STOCK', 'ix', 'fe7ea83bdc'): None,
    # LAST_OUTBOUND_AT에는 인덱스를 두지 않는다 (IC-75 A). 오래된 보류 감시는 보류 건 테이블에서 한다 (IC-56 A)
    ('INV_STOCK', 'ix', '04957f4589'): None,
    # 사유별 재고를 바꾼 처리: 처리 컬럼 8개(SHIPMENT_ID~STOCK_EXCEPTION_ID) 중 사유에 맞는 하나만 NOT NULL, 나머지는 NULL (2-4 A). 보류 설정·보류 해제는 STOCK_HOL
    # D_ID, 불량 전환은 보류 증감 ≠ 0이면 STOCK_HOLD_ID이고 = 0(정상에서의 전환, 처리 기록 없음, 행위자는 CREATED_BY)이면 모두 NULL (IC-55 A, IC-85 A, IC-86 A).
    #  기초 재고와 불량 해제는 모두 NULL (IC-82 A, IC-98 A). 반송 입고는 WAYBILL_ID, 반송 검수는 RECEIPT_INSPECTION_ID (IC-94 A). 고객 직접 반품 입고는 RECEI
    # PT_ID (IC-107 A). 창고 이동 출고·입고는 모두 NULL이고, 이동 중 분실을 정리하는 이동 입고만 STOCK_EXCEPTION_ID (WMS 이동 작업 연결은 WMS 설계 때, IC-358 C, IC-
    # 362 B, IC-367 A). 세트 풀기 출고·입고와 되묶기 출고·입고는 모두 NULL (IC-373 A, IC-377 B). 정정 행과 재기록 행은 원래 행과 같은 처리 컬럼을 채운다 (IC-88 A)
    ('INV_STOCK_LEDGER', 'ck', 'dafb2d2f8b'): None,
    # 사유별 증감 방향: 사유마다 + / − / 0인 버킷을 고정한다. REVERSED_STOCK_LEDGER_ID가 NOT NULL이면 방향을 모두 반대로 본다 (T-6 B). 기초 재고는 정상·불량 >= 0, 검수 대
    # 기·보류 = 0 (IC-82 A). 처분 3사유(폐기, 업체 반품, 일괄 매각)는 정상 ≤ 0, 불량 ≤ 0, 둘 중 하나 이상 < 0, 검수 대기·보류 = 0이라 한 작업에 섞인 정상·불량을 한 행에 담는다 (IC
    # -97 A, IC-104 A, 7-4 A 변경). 반송 입고와 고객 직접 반품 입고는 검수 대기 +, 반송 검수는 검수 대기 −·정상 +·불량 + (IC-94 A). 불량 해제는 불량 −·정상 + (IC-98 A).
    #  창고 이동 출고는 정상·불량 ≤ 0이고 하나 이상 < 0, 창고 이동 입고는 정상·불량 ≥ 0이고 하나 이상 > 0, 둘 다 검수 대기·보류 = 0: 보류는 해제한 뒤, 검수 대기는 검수를 끝낸 뒤 옮긴다 (IC-
    # 358 C, IC-367 A). 세트 풀기 출고(세트 행)와 되묶기 출고(낱개 행)는 정상 ≤ 0, 세트 풀기 입고(낱개 행)와 되묶기 입고(세트 행)는 정상 ≥ 0, 넷 다 검수 대기·불량·보류 = 0 (IC-37
    # 3 A, IC-375 A, IC-377 B)
    ('INV_STOCK_LEDGER', 'ck', '007aaab130'): None,
    # 증감 4개가 모두 0인 행은 막는다
    ('INV_STOCK_LEDGER', 'ck', 'a8a03a3b67'): None,
    # 상태 이동 사유(입고 검수, 반품 검수, 반송 검수, 보류 설정, 보류 해제, 불량 전환, 불량 해제, 수선 복귀)는 PHYSICAL_TOTAL_DELTA_QTY = 0. 정정 행도 합이 0이라 같은 식으로 통과한다
    #  (IC-87 A, IC-94 A, IC-98 A)
    ('INV_STOCK_LEDGER', 'ck', '886d8e7381'): None,
    # 사유가 생산 입고, 입고 검수, 창고 이동 입고이면 INBOUND_PLAN_ID NOT NULL, 아니면 NULL (T-5 A, IC-6 A, IC-358 C. 창고 이동 출고는 NULL, IC-365 B)
    ('INV_STOCK_LEDGER', 'ck', '5cd5c75f68'): None,
    # 사유가 창고 이동 출고이면 TRANSFER_INBOUND_PLAN_ID NOT NULL, 아니면 NULL (IC-365 B)
    ('INV_STOCK_LEDGER', 'ck', '11590e437b'): None,
    # 보류 설정·보류 해제·불량 전환·불량 해제이거나 정정 행(REVERSED_STOCK_LEDGER_ID NOT NULL)이면 REASON_NOTE_CN NOT NULL (IC-5 A, IC-16 A, IC-55 A, 
    # IC-98 A)
    ('INV_STOCK_LEDGER', 'ck', 'a724456b00'): None,
    # 사유가 판매·재발송·비주문 출고이면 SHIPMENT_REQUEST_ID NOT NULL, 아니면 NULL (IC-106 A)
    ('INV_STOCK_LEDGER', 'ck', '5d5e1812c5'): None,
    # REVERSED_STOCK_LEDGER_ID IS NULL OR REPOSTED_FROM_STOCK_LEDGER_ID IS NULL (한 행이 정정 행이면서 재기록 행일 수 없다. 둘 다 채우면 방향 CHECK가 재
    # 기록 값을 반대로 읽는다. 재기록 행이 다시 틀리면 그 재기록 행을 정정한다, IC-117 A)
    ('INV_STOCK_LEDGER', 'ck', '88d092c495'): None,
    # ADJUSTMENT_DETAIL_REASON_CD는 실사 조정일 때만 NOT NULL. STOCKTAKE_ID는 실사 조정이 아니면 NULL (IC-91 A)
    ('INV_STOCK_LEDGER', 'ck', '7a3ca31cb9'): None,
    # 사유가 실사 조정이면 REQUESTED_ADMIN_ID, APPROVAL_THRESHOLD_QTY NOT NULL. 실사 조정이 아니면 이 둘과 APPROVED_ADMIN_ID가 모두 NULL이다: 다른 사유 행에 
    # 승인자가 있으면 막는다 (IC-110 A, IC-111 A, IC-118 A)
    ('INV_STOCK_LEDGER', 'ck', '02e35ea26a'): None,
    # APPROVED_ADMIN_ID IS NULL OR APPROVED_ADMIN_ID <> REQUESTED_ADMIN_ID (자기 승인 금지, IC-110 A). 승인 관리자가 NULL(기준 이하)이면 통과한다
    ('INV_STOCK_LEDGER', 'ck', 'c525d6542e'): None,
    # 실사 조정이고 GREATEST(GREATEST(NORMAL_DELTA_QTY,0) + GREATEST(INSPECTION_PENDING_DELTA_QTY,0) + GREATEST(DEFECTIVE_DELTA_QTY,
    # 0) + GREATEST(HOLD_DELTA_QTY,0), -(LEAST(NORMAL_DELTA_QTY,0) + LEAST(INSPECTION_PENDING_DELTA_QTY,0) + LEAST(DEFECTIVE_D
    # ELTA_QTY,0) + LEAST(HOLD_DELTA_QTY,0))) > APPROVAL_THRESHOLD_QTY이면 APPROVED_ADMIN_ID NOT NULL. 비교 수량은 늘어난 합과 줄어든 합(절대값) 
    # 중 큰 값이라 버킷 사이 이동을 한 번만 센다. 정정 행은 부호만 반대라 같은 값으로 통과한다 (IC-111 A)
    ('INV_STOCK_LEDGER', 'ck', '4f81ca6001'): None,
    # 실사 조정 세부 사유가 분실·파손·이동 중 분실이면 PHYSICAL_TOTAL_DELTA_QTY < 0 (이동 중 분실 IC-362 B), 초과 발견이면 > 0. 입력 오류 정정·원인 불명은 제한 없음. 정정 행은 
    # 반대로 본다 (IC-113 A)
    ('INV_STOCK_LEDGER', 'ck', '004dc18032'): None,
    # 사유가 불량 전환이면 DEFECT_REASON_CD NOT NULL, 아니면 NULL (IC-114 A)
    ('INV_STOCK_LEDGER', 'ck', 'a5d092e522'): None,
    # BUSINESS_DT <= DATE(CREATED_AT) (8-2 C)
    ('INV_STOCK_LEDGER', 'ck', '8ffa32771a'): None,
    # IX (STOCK_ID, BUSINESS_DT) (수불부 조회: 현재고 + 기간)
    ('INV_STOCK_LEDGER', 'ix', 'f047073fe6'): None,
    # IX INBOUND_PLAN_ID, STOCK_EXCEPTION_ID, STOCK_HOLD_ID (FK, 입고 예정·예외·보류 건 삭제 전 검사, T-2 A, T-3 A, IC-57 A, IC-92 A)
    ('INV_STOCK_LEDGER', 'ix', '4d8026fbe6'): None,
    # IX TRANSFER_INBOUND_PLAN_ID (FK, 입고 예정 삭제 전 검사와 내부 대사 ⑥의 이동별 출발 합계, IC-365 B)
    ('INV_STOCK_LEDGER', 'ix', '75c6f0ae0b'): None,
    # IX 재고를 바꾼 처리 컬럼 6개 (값 참조, 처리에서 원장을 찾는 조회와 매일 검증. 업무 일자를 모르는 조회다, IC-92 A)
    ('INV_STOCK_LEDGER', 'ix', 'b2eb6e9e53'): None,
    # UK LEDGER_KEY_VAL, UK REVERSED_STOCK_LEDGER_ID (업무 일자와 상관없이 한 번만, IC-92 A, IC-400 A)
    ('INV_STOCK_LEDGER', 'ix', 'a35c1bad54'): None,
    # IX BUSINESS_DT (월 마감 행 수·증감 합계 대조(IC-253 A, IC-329 A)와 신고기한 + 5년 삭제 배치가 그 달·그 해 행만 읽는다. 파티션을 없애 반영 때 더한 인덱스, IC-400 A, I
    # C-409 A로 둠)
    ('INV_STOCK_LEDGER', 'ix', '76806c4389'): None,
    # 대상 2개(ORDER_ITEM_ID, SHIPMENT_REQUEST_ITEM_ID) 중 정확히 하나만 NOT NULL (4-2 A, 4-10 A, IC-45 C)
    ('INV_STOCK_COMMITMENT', 'ck', '3bef02f982'): None,
    # REMAINING_COMMITTED_QTY >= 0. 종결 ⇔ REMAINING_COMMITTED_QTY = 0 (양방향: 종결이면 0, 0이면 종결. 4-3 A, IC-150 A)
    ('INV_STOCK_COMMITMENT', 'ck', '390d31e8e7'): None,
    # 입고 예정 예약·입고 대기이면 INBOUND_PLAN_ID NOT NULL, 예약·할당·차수 배정 대기·종결이면 NULL (6-2 A, IC-153 A, IC-176 B, IC-181 A)
    ('INV_STOCK_COMMITMENT', 'ck', '6923b6a9d3'): None,
    # 차수 배정 대기이면 INBOUND_PLAN_WAIT_AT, INBOUND_PLAN_WAIT_DUE_DT NOT NULL. 다른 상태는 값이 있어도 통과 (IC-180 A, IC-181 A)
    ('INV_STOCK_COMMITMENT', 'ck', '351f943d80'): None,
    # 할당이면 ALLOCATED_AT NOT NULL. 종결이면 CLOSED_AT NOT NULL, 아니면 NULL
    ('INV_STOCK_COMMITMENT', 'ck', 'ffa6f20dc7'): None,
    # RELEASED_QTY > 0이면 RELEASE_REASON_CD NOT NULL
    ('INV_STOCK_COMMITMENT', 'ck', 'd7549c4bd2'): None,
    # 사유별 대상 (IC-188 A, IC-240 A): 결제 만료·결제 실패·새 주문으로 대체·주문 취소·선물 옵션 변경·출고 전 옵션 변경·선물 거절·선물 입력 기한 경과·차수 배정 대기 만료이면 ORDER_ITEM_
    # ID NOT NULL, 출고 요청 취소이면 SHIPMENT_REQUEST_ITEM_ID NOT NULL, 결품·관리자 정정·공급 곤란·창고 이동 전환은 둘 다(공급 곤란은 IC-240 A로 옮김, 창고 이동 전환 I
    # C-359 A). RELEASE_REASON_CD가 NULL이면 통과
    ('INV_STOCK_COMMITMENT', 'ck', '48e733593d'): None,
    # RELEASED_QTY > 0 ⇔ LAST_RELEASED_AT NOT NULL. SHIPPED_QTY > 0 ⇔ LAST_SHIPPED_AT NOT NULL (IC-172 A)
    ('INV_STOCK_COMMITMENT', 'ck', 'a7d4d908db'): None,
    # ALLOCATED_AT이 NOT NULL이면 FIRST_ALLOCATED_AT NOT NULL이고 FIRST_ALLOCATED_AT <= ALLOCATED_AT. ALLOCATED_AT이 NULL이면 FIRST_AL
    # LOCATED_AT도 NULL (IC-172 A)
    ('INV_STOCK_COMMITMENT', 'ck', 'd858eed1cf'): None,
    # 입고 대기이면 WAITING_INBOUND_AT NOT NULL. 다른 상태는 NULL이어도 값이 남아 있어도 통과 (IC-171 A)
    ('INV_STOCK_COMMITMENT', 'ck', 'e253bcc200'): None,
    # SAFETY_STOCK_USED_QTY BETWEEN 0 AND COMMITTED_QTY (IC-164 A)
    ('INV_STOCK_COMMITMENT', 'ck', 'fd62840a22'): None,
    # 예약·입고 예정 예약이면 FIRST_ALLOCATED_AT, WAITING_INBOUND_AT, INBOUND_PLAN_WAIT_AT이 모두 NULL이고 SHIPPED_QTY = 0 (결제가 끝난 확보는 예약으로 돌
    # 아가지 않음, IC-191 A)
    ('INV_STOCK_COMMITMENT', 'ck', '3962e5bff9'): None,
    # SHIPPED_QTY > 0이면 FIRST_ALLOCATED_AT NOT NULL (출고는 할당에서만, 1-5 A, IC-191 A)
    ('INV_STOCK_COMMITMENT', 'ck', 'e7eeba2004'): None,
    # 입고 예정 예약이면 INITIAL_INBOUND_PLAN_ID NOT NULL (처음부터 입고분을 잡은 행만, IC-192 A)
    ('INV_STOCK_COMMITMENT', 'ck', 'b33c52480b'): None,
    # INITIAL_INBOUND_PLAN_ID가 NOT NULL이면 ORDER_ITEM_ID NOT NULL이고 SAFETY_STOCK_USED_QTY = 0 (예약 판매는 주문만, 현재고를 쓰지 않음, IC-192 A
    # )
    ('INV_STOCK_COMMITMENT', 'ck', '8a04bd685c'): None,
    # 예약·입고 예정 예약이면 SAFETY_STOCK_USED_QTY = 0 (일반 주문 가능 수량 조건으로만 잡음, IC-192 A)
    ('INV_STOCK_COMMITMENT', 'ck', '679a6e545a'): None,
    # 예약·입고 예정 예약·차수 배정 대기이면 ORDER_ITEM_ID NOT NULL (출고 요청 상품은 할당으로 시작, 차수 배정 대기는 주문 상품만, IC-193 A)
    ('INV_STOCK_COMMITMENT', 'ck', 'f0de2ff5da'): None,
    # 차수 배정 대기이면 FIRST_ALLOCATED_AT 또는 WAITING_INBOUND_AT이 NOT NULL (결제를 마친 할당·입고 대기만 진입, IC-179 A, IC-193 A)
    ('INV_STOCK_COMMITMENT', 'ck', 'fa722b4e0d'): None,
    # IX STOCK_ID (FK. MySQL은 FK 컬럼을 앞에 둔 인덱스가 반드시 있어야 해 둔다. 현재고는 지우지 않아(T-4 A) Oracle 때는 따로 두지 않았다, IC-403 A로 FK 유지)
    ('INV_STOCK_COMMITMENT', 'ix', 'adca22c887'): None,
    # IX 함수 인덱스 ((CASE WHEN STOCK_COMMITMENT_STATUS_CD <> 'CLOSED' THEN STOCK_ID END)) (진행 중 확보만, 내부 대사 ②, IC-156 A)
    ('INV_STOCK_COMMITMENT', 'ix', 'aa7e927994'): None,
    # IX 함수 인덱스 ((CASE WHEN STOCK_COMMITMENT_STATUS_CD IN ('RESERVED', 'RESERVED_INBOUND') THEN COMMITTED_AT END)) (오래 남은 예약 감
    # 시, 신호 1, 결제 만료 배치. 두 예약 상태, IC-156 A, IC-176 B)
    ('INV_STOCK_COMMITMENT', 'ix', '706b91e02e'): None,
    # IX 함수 인덱스 ((CASE WHEN STOCK_COMMITMENT_STATUS_CD = 'WAITING_INBOUND_PLAN' THEN INBOUND_PLAN_WAIT_AT END)) (새 입고 예정에 거는 순
    # 서, 기한 만료 배치, IC-181 A)
    ('INV_STOCK_COMMITMENT', 'ix', 'de9051195d'): None,
    # IX INBOUND_PLAN_ID (FK, 내부 대사 ③, 입고 때 할당 순서, 입고 예정 삭제 전 검사. 종결이면 NULL, IC-153 A, IC-156 A)
    ('INV_STOCK_COMMITMENT', 'ix', '9ed4be5aa3'): None,
    # IX 함수 인덱스 ((CASE WHEN STOCK_COMMITMENT_STATUS_CD = 'WAITING_INBOUND' THEN WAITING_INBOUND_AT END)) (오래된 입고 대기 감시, IC-165
    #  B)
    ('INV_STOCK_COMMITMENT', 'ix', '810a8c7e26'): None,
    # IX INITIAL_INBOUND_PLAN_ID (FK, 입고 예정 삭제 전 검사, IC-172 A)
    ('INV_STOCK_COMMITMENT', 'ix', '606f3c87f1'): None,
    # IX ORDER_ITEM_ID, SHIPMENT_REQUEST_ITEM_ID (값 참조, 종결 행까지 보는 이력 조회. 진행 중 조회는 아래 UK, IC-156 A)
    ('INV_STOCK_COMMITMENT', 'ix', '62ca64fc9d'): None,
    # UK 함수 인덱스 UNIQUE ((CASE WHEN STOCK_COMMITMENT_STATUS_CD <> 'CLOSED' THEN ORDER_ITEM_ID END)) (주문 상품마다 진행 중 확보 1행, 4-9 A,
    #  IC-403 A)
    ('INV_STOCK_COMMITMENT', 'ix', 'bb7bbdc1b8'): None,
    # UK 함수 인덱스 UNIQUE ((CASE WHEN STOCK_COMMITMENT_STATUS_CD <> 'CLOSED' THEN SHIPMENT_REQUEST_ITEM_ID END)) (출고 요청 상품마다 진행 중
    #  확보 1행, IC-152 A, IC-403 A)
    ('INV_STOCK_COMMITMENT', 'ix', '3b5cfe6875'): None,
    # IX COMMITTED_AT (확보 일시 + 5년 삭제 배치. 파티션을 없애 반영 때 더한 인덱스, IC-403 A, IC-409 A로 둠)
    ('INV_STOCK_COMMITMENT', 'ix', 'f2b168c1db'): None,
    # 함수 인덱스는 조회가 같은 CASE 식을 써야 탄다 (백엔드 넘김, IC-156 A)
    ('INV_STOCK_COMMITMENT', 'ix', 'be5abb37df'): None,
    # 해제이면 RELEASE_REASON_CD NOT NULL, TO_INBOUND_PLAN_ID NULL. 해제가 아니면 RELEASE_REASON_CD NULL
    ('INV_STOCK_COMMITMENT_EVENT', 'ck', '23bf3259e5'): None,
    # 입고 대기 전환이면 TO_INBOUND_PLAN_ID NOT NULL (해제·전환 전 차수는 해제·전환 전 상태 CK가 NULL로 막는다, IC-201 A)
    ('INV_STOCK_COMMITMENT_EVENT', 'ck', '03bfe64e13'): None,
    # 입고 차수 이동이면 둘 다 NOT NULL이고 서로 다름
    ('INV_STOCK_COMMITMENT_EVENT', 'ck', '7b104604e3'): None,
    # 출고 되돌림·차수 배정 대기 전환·기한 연장·실물 전환·실물 조기 할당이면 TO_INBOUND_PLAN_ID NULL (해제·전환 전 차수는 해제·전환 전 상태 CK가 맞춘다, IC-181 A, IC-205 A, I
    # C-235 A~IC-237 A)
    ('INV_STOCK_COMMITMENT_EVENT', 'ck', 'bc5b9080e4'): None,
    # RELEASE_REASON_CD가 GIFT_OPTION_CHANGED, OPTION_CHANGED, WAREHOUSE_TRANSFER이면 REPLACEMENT_STOCK_COMMITMENT_ID NOT NULL (창
    # 고 이동 전환 IC-359 A). 유형이 출고 되돌림이면 NULL이어도 값이 있어도 통과하되, 값이 있으면 해제·전환 전 상태가 ALLOCATED (종결 행 되돌림은 할당인 진행 중 확보에 담음). 그 밖에는 NUL
    # L (4-9 A, IC-182 A, IC-244 A)
    ('INV_STOCK_COMMITMENT_EVENT', 'ck', '0f1aacbbc2'): None,
    # 유형이 SHIPMENT_REVERSAL이면 EVENT_KEY_VAL LIKE 'LEDGER_REV:%' (원장 반대 행과 짝, 재고 안에서 이름이 확정된 접두어, IC-245 A, IC-228 B)
    ('INV_STOCK_COMMITMENT_EVENT', 'ck', 'fa4f3de5e8'): None,
    # 해제·전환 유형별 해제·전환 전·후 상태 (IC-201 A, IC-205 A, IC-235 A~IC-237 A): 해제는 해제·전환 전이 종결이 아니고 해제·전환 후는 해제·전환 전과 같거나 CLOSED, 출고 되돌
    # 림은 ALLOCATED·WAITING_INBOUND·WAITING_INBOUND_PLAN → 같은 상태, 입고 대기 전환은 ALLOCATED·WAITING_INBOUND_PLAN → WAITING_INBOUND, 입
    # 고 차수 이동은 WAITING_INBOUND·RESERVED_INBOUND → 같은 상태, 차수 배정 대기 전환은 ALLOCATED·WAITING_INBOUND → WAITING_INBOUND_PLAN, 기한 연장은
    #  WAITING_INBOUND_PLAN → 같은 상태, 실물 전환은 WAITING_INBOUND → ALLOCATED 또는 RESERVED_INBOUND → RESERVED, 실물 조기 할당은 WAITING_INBO
    # UND·WAITING_INBOUND_PLAN → ALLOCATED. 현재고 재배정(자리만)은 허용 값에서 뺀다 (IC-238 A)
    ('INV_STOCK_COMMITMENT_EVENT', 'ck', '13142b3a33'): None,
    # 해제·전환 전 상태가 WAITING_INBOUND·RESERVED_INBOUND이면 FROM_INBOUND_PLAN_ID NOT NULL, RESERVED·ALLOCATED·WAITING_INBOUND_PLAN이면 
    # NULL (IC-153 A를 DB가 지킴, IC-201 A)
    ('INV_STOCK_COMMITMENT_EVENT', 'ck', '395e0a218f'): None,
    # 해제 사유가 ADMIN_CORRECTION이면 STOCK_APPLIED_YN NOT NULL, 아니면 NULL. 해제·전환 전 상태가 WAITING_INBOUND_PLAN이면 STOCK_APPLIED_YN은 NULL
    # 이거나 N (IC-202 A)
    ('INV_STOCK_COMMITMENT_EVENT', 'ck', 'ce0c571f41'): None,
    # 해제 사유가 ADMIN_CORRECTION이면 TRIM(EVENT_NOTE_CN) IS NOT NULL. NULL이면 막는다 (IC-203 A)
    ('INV_STOCK_COMMITMENT_EVENT', 'ck', 'e9f43e0a21'): None,
    # 해제 사유가 ADMIN_CORRECTION이면 AFTER_STATUS_CD = 'CLOSED' (남은 수량 전부 해제, 판정 CK와 해제·전환 수량이 맞게, IC-226 A)
    ('INV_STOCK_COMMITMENT_EVENT', 'ck', 'b549bac2b7'): None,
    # 해제 사유별 해제·전환 전 상태 (IC-227 A): PAYMENT_EXPIRED·PAYMENT_FAILED·REPLACED_BY_NEW_ORDER는 RESERVED·RESERVED_INBOUND, OUT_OF_ST
    # OCK은 RESERVED·ALLOCATED, SUPPLY_UNAVAILABLE은 RESERVED_INBOUND·WAITING_INBOUND, INBOUND_PLAN_WAIT_EXPIRED는 WAITING_INBOUN
    # D_PLAN, SHIPMENT_REQUEST_CANCELED는 ALLOCATED·WAITING_INBOUND(IC-193 A), GIFT_REJECTED·GIFT_TIMEOUT·GIFT_OPTION_CHANGED·O
    # PTION_CHANGED는 결제를 마친 ALLOCATED·WAITING_INBOUND·WAITING_INBOUND_PLAN(옵션 변경을 어느 상태까지 허용할지는 주문 규칙), ORDER_CANCELED·ADMIN_C
    # ORRECTION은 종결 외 모두, WAREHOUSE_TRANSFER는 RESERVED·ALLOCATED (IC-359 A)
    ('INV_STOCK_COMMITMENT_EVENT', 'ck', '27616f5792'): None,
    # 해제 사유가 ADMIN_CORRECTION이면 EVENT_KEY_VAL LIKE 'RECON:%' (재고 예외를 찾는 길, IC-185 A, IC-228 B. 다른 도메인 이름이 들어가는 접두어는 정책명세 규칙으로 
    # 둔다)
    ('INV_STOCK_COMMITMENT_EVENT', 'ck', 'b7b6990827'): None,
    # 해제 사유가 GIFT_OPTION_CHANGED, OPTION_CHANGED, WAREHOUSE_TRANSFER이면 AFTER_STATUS_CD = 'CLOSED' (원래 행을 종결한 뒤 새 확보, 4-9 A, IC
    # -182 A, IC-212 A, 창고 이동 전환 IC-359 A)
    ('INV_STOCK_COMMITMENT_EVENT', 'ck', '38305ab861'): None,
    # REPLACEMENT_STOCK_COMMITMENT_ID <> STOCK_COMMITMENT_ID (자기 참조 금지, NULL이면 통과, IC-212 A)
    ('INV_STOCK_COMMITMENT_EVENT', 'ck', '3d34292a50'): None,
    # 해제 사유가 ADMIN_CORRECTION이고 STOCK_APPLIED_YN = 'Y'이면 APPROVED_ADMIN_ID NOT NULL. 관리자 정정이 아니면 NULL (IC-214 A)
    ('INV_STOCK_COMMITMENT_EVENT', 'ck', 'a005a68f18'): None,
    # CREATED_BY_TYPE_CD <> 'ADMIN' OR APPROVED_ADMIN_ID IS NULL OR CAST(APPROVED_ADMIN_ID AS CHAR) <> CREATED_BY (자기 승인 금지, 문
    # 자열 비교라 형 변환 오류 없음, IC-247 A)
    ('INV_STOCK_COMMITMENT_EVENT', 'ck', '0c59fcc7f9'): None,
    # 해제 사유가 ADMIN_CORRECTION이고 해제·전환 전 상태가 WAITING_INBOUND_PLAN이 아니면 CHECKED_BUCKET_QTY, OTHER_ACTIVE_COMMITTED_QTY 둘 다 NOT N
    # ULL, 그 밖에는 둘 다 NULL (IC-215 A)
    ('INV_STOCK_COMMITMENT_EVENT', 'ck', 'd7f57a35b6'): None,
    # STOCK_APPLIED_YN = 'Y'이면 CHECKED_BUCKET_QTY - OTHER_ACTIVE_COMMITTED_QTY = EVENT_QTY, N이고 두 값이 NOT NULL이면 CHECKED_BUCKET
    # _QTY = OTHER_ACTIVE_COMMITTED_QTY (IC-200 A 판정과 숫자 일치, IC-215 A)
    ('INV_STOCK_COMMITMENT_EVENT', 'ck', '53f81c5046'): None,
    # 해제이면 AFTER_REMAINING_COMMITTED_QTY = BEFORE_REMAINING_COMMITTED_QTY - EVENT_QTY, 출고 되돌림이면 = BEFORE_REMAINING_COMMITTED_Q
    # TY + EVENT_QTY, 그 밖의 유형이면 BEFORE_REMAINING_COMMITTED_QTY = EVENT_QTY AND AFTER_REMAINING_COMMITTED_QTY = EVENT_QTY (IC-4
    # 22 A)
    ('INV_STOCK_COMMITMENT_EVENT', 'ck', 'a2f2006d2d'): None,
    # (AFTER_STATUS_CD = 'CLOSED') = (AFTER_REMAINING_COMMITTED_QTY = 0) (종결 ⇔ 남은 0, IC-422 A)
    ('INV_STOCK_COMMITMENT_EVENT', 'ck', 'd3432aef9c'): None,
    # REVERSED_WAYBILL_ID·REVERSED_SHIPMENT_REQUEST_ITEM_ID는 함께 NULL이거나 함께 NOT NULL이고, 값이 있으면 유형이 SHIPMENT_REVERSAL (IC-423 A)
    ('INV_STOCK_COMMITMENT_EVENT', 'ck', '40846c1fb7'): None,
    # (STOCK_COMMITMENT_EVENT_TYPE_CD = 'INBOUND_PLAN_MOVE') = (INBOUND_PLAN_MOVE_REASON_CD IS NOT NULL) (IC-426 A)
    ('INV_STOCK_COMMITMENT_EVENT', 'ck', 'd45e7eefbe'): None,
    # 유형이 TO_ON_HAND이거나 입고 차수 이동 사유가 INSPECTION_SHORTFALL·PRIOR_COMMITMENT_BLOCKED이거나, 유형이 RELEASE이고 해제 사유가 SUPPLY_UNAVAILABLE
    # 이고 EVENT_KEY_VAL LIKE 'INSPECT_SHORT:%'이면 INSPECTION_NORMAL_QTY_LEFT_AT_DECISION NOT NULL (검수 양품 부족 해제 IC-485 A, 다른 해제는 
    # NULL 허용), 유형이 TO_ON_HAND·INBOUND_PLAN_MOVE·RELEASE가 아니면 NULL. 유형이 TO_ON_HAND이면 EVENT_QTY <= INSPECTION_NORMAL_QTY_LEFT_A
    # T_DECISION (IC-427 A)
    ('INV_STOCK_COMMITMENT_EVENT', 'ck', '93e5689ad9'): None,
    # (INBOUND_PLAN_MOVE_REASON_CD <=> 'PRIOR_COMMITMENT_BLOCKED') = (BLOCKING_STOCK_COMMITMENT_ID IS NOT NULL), BLOCKING_STOC
    # K_COMMITMENT_ID <> STOCK_COMMITMENT_ID (NULL이면 통과, IC-428 A)
    ('INV_STOCK_COMMITMENT_EVENT', 'ck', 'c5fdaa9255'): None,
    # (STOCK_COMMITMENT_EVENT_TYPE_CD = 'EARLY_ON_HAND') = (GENERAL_ORDERABLE_QTY_BEFORE_EARLY_ALLOC IS NOT NULL), 값이 있으면 EVEN
    # T_QTY <= GENERAL_ORDERABLE_QTY_BEFORE_EARLY_ALLOC (IC-429 A)
    ('INV_STOCK_COMMITMENT_EVENT', 'ck', '27ff9ae423'): None,
    # UK (STOCK_COMMITMENT_ID, EVENT_KEY_VAL) (재시도 이중 반영 방지). 앞 컬럼이 확보 ID라 확보별 조회, FK 검사, 확보 삭제 배치를 겸한다. 따로 두던 IX STOCK_COMMIT
    # MENT_ID는 뺐다 (IC-232 A)
    ('INV_STOCK_COMMITMENT_EVENT', 'ix', '46553fcdc4'): None,
    # IX FROM_INBOUND_PLAN_ID, TO_INBOUND_PLAN_ID (FK, 입고 예정 삭제 전 검사)
    ('INV_STOCK_COMMITMENT_EVENT', 'ix', 'f5b280db88'): None,
    # IX CREATED_AT (주문의 통지 판정이 새 이력을 읽고(IC-218 C), 기간별 집계, IC-223 A)
    ('INV_STOCK_COMMITMENT_EVENT', 'ix', '46ac46f05d'): None,
    # IX (REVERSED_WAYBILL_ID, REVERSED_SHIPMENT_REQUEST_ITEM_ID) (값 참조, 운송장 줄의 되돌림 조회, IC-423 A)
    ('INV_STOCK_COMMITMENT_EVENT', 'ix', '3a2d743779'): None,
    # 대상 3개(STOCK_ID, FREEBIE_STOCK_ID, SUPPLY_STOCK_ID) 중 정확히 하나만 NOT NULL (IC-49 C)
    ('INV_INBOUND_PLAN', 'ck', '8166499ad0'): None,
    # STOCK_ID가 NULL이면 COMMITTED_QTY, INSPECTED_NORMAL_QTY, INSPECTED_DEFECTIVE_QTY가 0 (예약 판매·입고 검수는 판매 상품만, IC-49 C)
    ('INV_INBOUND_PLAN', 'ck', '4491b33419'): None,
    # 창고 이동이면 STOCK_ID, FROM_STOCK_ID NOT NULL, STOCK_ID <> FROM_STOCK_ID, PURCHASE_ORDER_LINE_ID NULL. 생산·구매 입고이면 FROM_STOCK_
    # ID NULL (IC-358 C, IC-366 A)
    ('INV_INBOUND_PLAN', 'ck', '76c37518ee'): None,
    # STOCK_ID가 NOT NULL이면 SKU_ID NOT NULL, NULL이면 SKU_ID NULL (IC-366 A)
    ('INV_INBOUND_PLAN', 'ck', 'e877d238fe'): None,
    # 창고 이동이면 COMMITTED_QTY <= GREATEST(TRANSFER_SHIPPED_QTY - COALESCE(TRANSFER_LOST_QTY, 0) - INSPECTED_NORMAL_QTY - INSPECT
    # ED_DEFECTIVE_QTY, 0) (이동 확보는 실제로 실린 수량까지, 출발 트랜잭션은 출발 수량까지만 확보를 넘김, IC-473 A)
    ('INV_INBOUND_PLAN', 'ck', '55df0c60be'): None,
    # COMMITTED_QTY <= GREATEST(PLANNED_QTY - INSPECTED_NORMAL_QTY - INSPECTED_DEFECTIVE_QTY, 0) (6-2 A, IC-8 A). 검수 양품이 확보보다 
    # 적으면 남는 확보는 5-9 A로 다음 차수에 옮기거나 해제한 뒤 검수 누계를 늘린다
    ('INV_INBOUND_PLAN', 'ck', '7183e43e8e'): None,
    # PLANNED_DT > FIRST_PLANNED_DT이면 DELAY_REASON_CD NOT NULL (T-9 A)
    ('INV_INBOUND_PLAN', 'ck', 'd1a866c1ca'): None,
    # INSPECTED_NORMAL_QTY + INSPECTED_DEFECTIVE_QTY <= RECEIVED_QTY (IC-6 A)
    ('INV_INBOUND_PLAN', 'ck', '3d4f92637c'): None,
    # 완료·취소이면 CLOSED_AT NOT NULL, 아니면 NULL. 취소·완료이면 COMMITTED_QTY = 0 (배정된 확보를 다음 차수로 옮기거나 해제한 뒤, 5-9 A)
    ('INV_INBOUND_PLAN', 'ck', '43ccb762eb'): None,
    # 창고 이동이 아니면 TRANSFER_SHIPPED_QTY = 0. 창고 이동이면 TRANSFER_SHIPPED_QTY <= PLANNED_QTY이고 RECEIVED_QTY + COALESCE(TRANSFER_LOST
    # _QTY, 0) <= TRANSFER_SHIPPED_QTY (실제 출발보다 많이 입고하지 못함, 분실 정리 전 NULL은 0으로 봄, IC-466 B)
    ('INV_INBOUND_PLAN', 'ck', '61f1099374'): None,
    # 창고 이동이고 QTY_SETTLED_AT이 NOT NULL이면 RECEIVED_QTY + TRANSFER_LOST_QTY = TRANSFER_SHIPPED_QTY이고 UNRECEIVED_CANCELED_QTY = P
    # LANNED_QTY - TRANSFER_SHIPPED_QTY (출발하지 않은 수량만 취소, 정리 전 NULL은 통과, IC-466 B)
    ('INV_INBOUND_PLAN', 'ck', 'b47cbcb8e6'): None,
    # RECEIVED_QTY <= PLANNED_QTY: 초과분은 받기 전에 예정 수량을 늘린다 (IC-444 A, 확인 사항 "예정보다 많은 입고"를 닫음)
    ('INV_INBOUND_PLAN', 'ck', '27f28a0b67'): None,
    # 완료·취소이면 INBOUND_CLOSE_REASON_CD NOT NULL, 아니면 NULL. 취소이면 사유 PLAN_WITHDRAWN·OTHER, 완료이면 그 밖. FULL_RECEIPT이면 생산·구매 입고는 REC
    # EIVED_QTY = PLANNED_QTY, 창고 이동은 RECEIVED_QTY = TRANSFER_SHIPPED_QTY, PLAN_WITHDRAWN이면 RECEIVED_QTY = 0, SUPPLY_SHORTAGE는
    #  생산·구매 입고, TRANSFER_SHORTAGE는 창고 이동이고 RECEIVED_QTY < TRANSFER_SHIPPED_QTY (사유가 NULL이면 조합 검사는 통과, IC-435 A, 창고 이동은 출발 수량 
    # 기준 IC-477 A)
    ('INV_INBOUND_PLAN', 'ck', 'a8615b6477'): None,
    # 잔량 정리 4개(UNRECEIVED_CANCELED_QTY, ROLLED_OVER_QTY, TRANSFER_LOST_QTY, QTY_SETTLED_AT)는 모두 NULL이거나 모두 NOT NULL. QTY_SETTL
    # ED_AT이 NOT NULL이면 CLOSED_AT IS NOT NULL AND QTY_SETTLED_AT >= CLOSED_AT AND PLANNED_QTY - RECEIVED_QTY = UNRECEIVED_CANC
    # ELED_QTY + ROLLED_OVER_QTY + TRANSFER_LOST_QTY. 생산·구매 입고이면 분실 0, 창고 이동이면 이월 0 (정리 전 NULL은 통과, IC-436 A)
    ('INV_INBOUND_PLAN', 'ck', 'b434dd95a5'): None,
    # ROLLED_OVER_QTY > 0이면 ROLLED_TO_INBOUND_PLAN_ID NOT NULL, 아니면(0·NULL) NULL. STOCK_ID가 NULL(사은품·운영자재)이면 ROLLED_OVER_QTY는 
    # 0 또는 NULL (IC-437 B)
    ('INV_INBOUND_PLAN', 'ck', '33e9652406'): None,
    # 생산·구매 입고이면 TRANSFER_ARRIVAL_DUE_AT NULL (IC-438 B)
    ('INV_INBOUND_PLAN', 'ck', 'cade9c5c41'): None,
    # RECEIVED_QTY = 0이면 FIRST_RECEIVED_AT·LAST_RECEIVED_AT NULL, 1 이상이면 둘 다 NOT NULL이고 FIRST_RECEIVED_AT <= LAST_RECEIVED_AT.
    #  INSPECTION_COMPLETED_AT이 NOT NULL이면 RECEIVED_QTY >= 1 AND RECEIVED_QTY = INSPECTED_NORMAL_QTY + INSPECTED_DEFECTIVE_QTY
    #  (NULL이면 통과, IC-439 A)
    ('INV_INBOUND_PLAN', 'ck', '23a7bd8b1a'): None,
    # PREORDER_SUSPENDED_AT과 PREORDER_SUSPEND_REASON_CD는 둘 다 NULL이거나 둘 다 NOT NULL. NOT NULL이면 STOCK_ID NOT NULL이고 생산·구매 입고 (IC
    # -442 A)
    ('INV_INBOUND_PLAN', 'ck', 'fca316867c'): None,
    # PREORDER_OPEN_QTY가 NOT NULL이면 STOCK_ID NOT NULL이고 생산·구매 입고 (NULL이면 통과, IC-443 A)
    ('INV_INBOUND_PLAN', 'ck', '622d382c0e'): None,
    # OWNER_ADMIN_ID와 OWNER_ASSIGNED_AT은 둘 다 NULL이거나 둘 다 NOT NULL (IC-446 A)
    ('INV_INBOUND_PLAN', 'ck', 'cf804c2a50'): None,
    # UK 3개: (STOCK_ID, INBOUND_ROUND_NO), (FREEBIE_STOCK_ID, INBOUND_ROUND_NO), (SUPPLY_STOCK_ID, INBOUND_ROUND_NO) (일반 복합 UK
    # . 한 행에는 대상 ID 하나만 있고 MySQL은 NULL이 든 행을 UK 비교에서 빼므로 다른 대상의 행끼리 막지 않는다. IC-399 A, IC-49 C의 함수 기반 UK에서 바뀜, MY-8 A)
    ('INV_INBOUND_PLAN', 'ix', '480a30a9b7'): None,
    # UK (INBOUND_PLAN_ID, STOCK_ID): 판매 상품 확보와 수불 원장의 복합 FK가 가리키는 키. 입고 예정 ID가 PK라 중복은 생기지 않고, 다른 SKU의 입고 예정에 걸거나 근거로 적는 것을 D
    # B가 막는다 (IC-199 A)
    ('INV_INBOUND_PLAN', 'ix', '553f8b9aa0'): None,
    # UK (INBOUND_PLAN_ID, FROM_STOCK_ID): 수불 원장 이동 출고의 복합 FK (TRANSFER_INBOUND_PLAN_ID, STOCK_ID)가 가리키는 키 (IC-365 B). 생산 입고 행
    # 은 FROM_STOCK_ID가 NULL이라 UK 검사에서 빠진다
    ('INV_INBOUND_PLAN', 'ix', '19cc5f5d2f'): None,
    # 복합 FK (STOCK_ID, SKU_ID) → INV_STOCK UK (STOCK_ID, SKU_ID), 복합 FK (FROM_STOCK_ID, SKU_ID) → 같은 UK (도착·출발 현재고가 같은 SKU, IC
    # -366 A). 어느 한 컬럼이 NULL이면 검사하지 않는다
    ('INV_INBOUND_PLAN', 'ix', '1d3571769d'): None,
    # IX FREEBIE_STOCK_ID, SUPPLY_STOCK_ID, FROM_STOCK_ID (FK). 복합 FK (STOCK_ID, SKU_ID)·(FROM_STOCK_ID, SKU_ID)는 MySQL이 FK 컬럼
    # 을 앞에 둔 인덱스를 요구해 IX (STOCK_ID, SKU_ID)·(FROM_STOCK_ID, SKU_ID)를 둔다 (FK를 만들 때 없으면 MySQL이 저절로 만든다)
    ('INV_INBOUND_PLAN', 'ix', 'b8c935093d'): None,
    # IX PURCHASE_ORDER_LINE_ID (값 참조)
    ('INV_INBOUND_PLAN', 'ix', '51f5ef05e6'): None,
    # 복합 자기 FK (ROLLED_TO_INBOUND_PLAN_ID, STOCK_ID) → 이 테이블 UK (INBOUND_PLAN_ID, STOCK_ID): 잔량을 같은 현재고의 차수로만 넘김 (IC-437 B). 어
    # 느 한 컬럼이 NULL이면 검사하지 않는다. MySQL이 요구하는 FK 인덱스 IX (ROLLED_TO_INBOUND_PLAN_ID, STOCK_ID)를 둔다
    ('INV_INBOUND_PLAN', 'ix', '910f0daf87'): None,
    # IX WMS_INBOUND_ORDER_ID (값 참조, IC-447 A)
    ('INV_INBOUND_PLAN', 'ix', 'efb96403eb'): None,
    # IX OWNER_ADMIN_ID (값 참조, 담당자별 미결 목록, IC-446 A)
    ('INV_INBOUND_PLAN', 'ix', '6456608c5c'): None,
    # IX (INBOUND_PLAN_STATUS_CD, PLANNED_DT) (예정일 지난 미입고 감시, 신호 4)
    ('INV_INBOUND_PLAN', 'ix', '38ee97c2f0'): None,
    # 대상 5개(STOCK_ID, FREEBIE_STOCK_ID, SUPPLY_STOCK_ID, STOCK_COMMITMENT_ID, INBOUND_PLAN_ID) 중 유형에 맞는 하나만 NOT NULL (T-1 A, I
    # C-48 A, 선행 6). 유형-대상 조합은 CK로 고정한다
    ('INV_STOCK_EXCEPTION', 'ck', '04a1f65c07'): None,
    # 대사 유형이면 FIRST_RECONCILIATION_RUN_ID, LAST_RECONCILIATION_RUN_ID, RECONCILIATION_BUCKET_CD, RECONCILIATION_DT, BOOK_QTY, 
    # COMPARED_QTY, LAST_BOOK_QTY, LAST_COMPARED_QTY NOT NULL, 아니면 모두 NULL (8-8 후속 B, IC-13 A, IC-66 C, IC-68 C)
    ('INV_STOCK_EXCEPTION', 'ck', '32aaf267ed'): None,
    # 수량 구분이 HOLD_SET·HOLD_RELEASE·HOLD_TO_DEFECT이면 유형이 내부 대사 ⑤이고 STOCK_HOLD_ID·STOCK_ID NOT NULL, 그 밖이면 STOCK_HOLD_ID NULL (I
    # C-349 A)
    ('INV_STOCK_EXCEPTION', 'ck', '536edfe7d9'): None,
    # 조정 완료·조정 없음은 대사·현장 발견 유형만, 처리 완료는 감시 신호 유형만 (7-7 A)
    ('INV_STOCK_EXCEPTION', 'ck', 'f9903a1939'): None,
    # INV·WMS 대사 유형이 아니면 WMS_LOCATION_QTY_JSON NULL (IC-360 B)
    ('INV_STOCK_EXCEPTION', 'ck', '64246aca81'): None,
    # 수량 구분이 TRANSFER_SHIPPED·TRANSFER_RECEIVED이면 유형이 내부 대사 ⑥이고 INBOUND_PLAN_ID NOT NULL (IC-361 B)
    ('INV_STOCK_EXCEPTION', 'ck', 'f6a9069fc5'): None,
    # 확인 중이 아니면 HANDLED_ADMIN_ID, HANDLED_AT NOT NULL
    ('INV_STOCK_EXCEPTION', 'ck', '88e7c2e25b'): None,
    # IX STOCK_ID, STOCK_HOLD_ID, FREEBIE_STOCK_ID, SUPPLY_STOCK_ID, INBOUND_PLAN_ID, FIRST_RECONCILIATION_RUN_ID, LAST_RECONC
    # ILIATION_RUN_ID (FK), STOCK_COMMITMENT_ID (값 참조)
    ('INV_STOCK_EXCEPTION', 'ix', '5e352fe3ac'): None,
    # IX (STOCK_EXCEPTION_STATUS_CD, DETECTED_AT) (미처리 목록, 신호 5)
    ('INV_STOCK_EXCEPTION', 'ix', '36438917bb'): None,
    # UK 함수 인덱스: 확인 중일 때만 (유형, 대상 ID, 보류 건 ID, 대사 비교 수량 구분) (같은 대상·유형·버킷의 확인 중 행을 하나로, 배치가 매일 다시 찾아도 새로 만들지 않음). 수량 구분·보류 건 ID
    # 가 NULL이면 식 안에서 COALESCE로 고정 값으로 바꾼다 (IC-11 A, IC-349 A, MY-8 A)
    ('INV_STOCK_EXCEPTION', 'ix', '7db67149f2'): None,
    # RECONCILIATION_TYPE_CD는 대사 7개 값만, 유형-대상 조합 고정 (⑥ = 입고 예정, IC-361 B)
    ('INV_RECONCILIATION_RUN', 'ck', 'dd453bfd5a'): None,
    # 실행 중이면 ENDED_AT, 건수 5개(예정, 비교, 미비교, 차이, 새 예외), COUNTERPART_ONLY_CNT, MAX_ABS_DIFFERENCE_QTY, TOTAL_ABS_DIFFERENCE_QTY, O
    # PEN_WMS_TASK_CNT, FAILURE_REASON_CD, FAILURE_CN 모두 NULL (IC-346 A)
    ('INV_RECONCILIATION_RUN', 'ck', '16e813f00c'): None,
    # 완료이면 ENDED_AT, COMPARISON_CUTOFF_AT, 건수 5개, MAX_ABS_DIFFERENCE_QTY, TOTAL_ABS_DIFFERENCE_QTY NOT NULL, EXPECTED_COMPARIS
    # ON_CNT = COMPARED_CNT + SKIPPED_COMPARISON_CNT, NEW_EXCEPTION_CNT <= DIFFERENCE_CNT <= COMPARED_CNT, MAX_ABS_DIFFERENCE_
    # QTY <= TOTAL_ABS_DIFFERENCE_QTY, FAILURE_REASON_CD·FAILURE_CN NULL (IC-65 B, IC-332 A, IC-333 A, IC-346 A, IC-347 A)
    ('INV_RECONCILIATION_RUN', 'ck', '4689b99359'): None,
    # 실패이면 ENDED_AT, FAILURE_REASON_CD, FAILURE_CN NOT NULL, NEW_EXCEPTION_CNT NULL. 예정·비교·미비교·차이는 계산한 데까지 채울 수 있다 (IC-345 A, 
    # IC-346 A)
    ('INV_RECONCILIATION_RUN', 'ck', '3f227b4aa5'): None,
    # INV·WMS 대사 완료이면 COUNTERPART_ONLY_CNT, OPEN_WMS_TASK_CNT NOT NULL, 내부 대사이면 둘 다 NULL (IC-334 A, IC-341 A)
    ('INV_RECONCILIATION_RUN', 'ck', '7dc216773d'): None,
    # COMPARISON_CUTOFF_AT >= STARTED_AT (NULL이면 통과, IC-340 A)
    ('INV_RECONCILIATION_RUN', 'ck', '86d87b588e'): None,
    # RECONCILIATION_SCOPE_CD = ALL이면 SCOPE_FILTER_JSON NULL, 아니면 NOT NULL (IC-339 A)
    ('INV_RECONCILIATION_RUN', 'ck', '58bdd2d7fe'): None,
    # EXECUTION_TRIGGER_CD = RETRY이면 RETRY_OF_RECONCILIATION_RUN_ID NOT NULL, 아니면 NULL (IC-337 A)
    ('INV_RECONCILIATION_RUN', 'ck', 'aaccfd7d0f'): None,
    # EXECUTION_TRIGGER_CD가 SCHEDULED·AFTER_RECLOSE이면 BATCH_EXECUTION_ID NOT NULL (IC-348 A)
    ('INV_RECONCILIATION_RUN', 'ck', '70fa122ab9'): None,
    # IX (RECONCILIATION_DT, RECONCILIATION_TYPE_CD, RECONCILIATION_TARGET_CD) (기준일별 실행 조회, 최근 실행 찾기, IC-344 A)
    ('INV_RECONCILIATION_RUN', 'ix', 'c273086d66'): None,
    # UK RECONCILIATION_RUN_KEY_VAL (같은 실행 요청의 재전달, IC-336 A)
    ('INV_RECONCILIATION_RUN', 'ix', '05ae7db226'): None,
    # UK 함수 인덱스: 실행 중일 때만 (RECONCILIATION_TYPE_CD, RECONCILIATION_TARGET_CD, RECONCILIATION_SCOPE_CD) (같은 대사의 동시 실행 막기, 전체 대사와
    #  일부 대사는 함께 돌 수 있음, IC-336 A, IC-339 A)
    ('INV_RECONCILIATION_RUN', 'ix', 'd71431e069'): None,
    # IX RETRY_OF_RECONCILIATION_RUN_ID, BATCH_EXECUTION_ID (값 참조, IC-337 A, IC-348 A)
    ('INV_RECONCILIATION_RUN', 'ix', '78375e066f'): None,
    # APPLY_END_DT >= APPLY_START_DT (종료일이 NULL이면 통과)
    ('INV_STOCK_GRADE_STANDARD', 'ck', '3354576552'): None,
    # STANDARD_GRADE_CD = NONE ⇔ SALES_TOP_CUMULATIVE_RT IS NULL (IC-312 A)
    ('INV_STOCK_GRADE_STANDARD', 'ck', 'b2ecb82cc4'): None,
    # GRADE_STANDARD_CHANGE_REASON_CD = INITIAL ⇔ PREVIOUS_GRADE_STANDARD_ID IS NULL. 사유가 기타·입력 오류 정정이면 GRADE_STANDARD_CHANGE_
    # REASON_CN NOT NULL (IC-449 A, IC-450 A)
    ('INV_STOCK_GRADE_STANDARD', 'ck', 'df958d1694'): None,
    # APPROVED_ADMIN_ID와 APPROVED_AT은 둘 다 NULL이거나 둘 다 NOT NULL. 사유가 최초 등록이 아니면 NOT NULL (IC-451 A)
    ('INV_STOCK_GRADE_STANDARD', 'ck', 'a911072b35'): None,
    # REVIEW_DUE_DT >= APPLY_START_DT (NULL이면 통과, IC-452 A)
    ('INV_STOCK_GRADE_STANDARD', 'ck', 'c2acdf31eb'): None,
    # 등급 없음이면 등급 산정 규칙 10개 NULL. A·B·C이면 계산 기준·관측 개월·판매 수량 기준·비교 범위·동점 규칙·상향·하향 개월 NOT NULL. CUMULATIVE_BOUNDARY_RULE_CD NOT N
    # ULL ⇔ GRADE_BAND_BASIS_CD = SALES_QTY_SHARE. MIN_COHORT_SKU_CNT는 GRADE_COHORT_SCOPE_CD = MID_CATEGORY일 때만 값 (IC-454 A~IC
    # -458 A)
    ('INV_STOCK_GRADE_STANDARD', 'ck', 'cfb64f9333'): None,
    # 등급 없음이면 두 산정 방식은 고정 수량. 안전 재고가 판매 일수 기준 ⇔ SAFETY_STOCK_COVER_DAY_VAL NOT NULL, 고정 수량이면 최소·최대 NULL, SAFETY_STOCK_MIN_QTY 
    # <= SAFETY_STOCK_MAX_QTY (어느 한쪽이 NULL이면 통과) (IC-460 A)
    ('INV_STOCK_GRADE_STANDARD', 'ck', 'd65c750af8'): None,
    # 리오더가 조달 소요 기준 ⇔ REORDER_CALC_LEAD_DAY_CNT NOT NULL (IC-461 A)
    ('INV_STOCK_GRADE_STANDARD', 'ck', '3d4d1f84f2'): None,
    # DEFAULTS_APPLIED_AT과 DEFAULTS_APPLIED_STOCK_CNT는 둘 다 NULL이거나 둘 다 NOT NULL, DEFAULTS_APPLIED_AT >= CREATED_AT (IC-463 A)
    ('INV_STOCK_GRADE_STANDARD', 'ck', '70b9a633fa'): None,
    # UK1 (STANDARD_GRADE_CD, APPLY_START_DT) (같은 등급의 같은 시작일 버전은 하나)
    ('INV_STOCK_GRADE_STANDARD', 'ix', 'b327c3b958'): None,
    # UK2 (STOCK_GRADE_STANDARD_ID, STANDARD_GRADE_CD): 복합 자기 FK가 가리키는 키 (IC-449 A)
    ('INV_STOCK_GRADE_STANDARD', 'ix', '0be319eb37'): None,
    # 복합 자기 FK (PREVIOUS_GRADE_STANDARD_ID, STANDARD_GRADE_CD) → UK2: 직전 버전은 같은 등급만 (IC-449 A). NULL이면 검사하지 않는다. MySQL이 요구하는 F
    # K 인덱스 IX (PREVIOUS_GRADE_STANDARD_ID, STANDARD_GRADE_CD)를 둔다
    ('INV_STOCK_GRADE_STANDARD', 'ix', 'ea85873574'): None,
    # 여러 행 조건 (발행 때 앱 검사 + 매일 검증, IC-453 C): A·B·C는 같은 적용 시작일로 함께 있고, 같은 시작일 세 행의 등급 산정 규칙 10개 값이 같으며, 0 < A 상한 < B 상한 < C 상한 
    # = 100. 직전 버전은 자기 행이 아니다 (IC-449 A)
    ('INV_STOCK_GRADE_STANDARD', 'ix', '377912c3bb'): None,
    # 여러 행 조건 (애플리케이션 검사 + 매일 검증): 같은 등급의 적용 기간(시작일 ~ 종료일, 종료일 NULL은 계속)은 겹치지 않는다. 지난 버전 행(종료일이 오늘보다 이른 행)은 고치지 않는다 (IC-314 B)
    ('INV_STOCK_GRADE_STANDARD', 'ix', 'a988f00bad'): None,
}
COL = {
    # 확보 수량 중 안전 재고에서 나온 수량 (IC-164 A). 재발송·결품 대체는 안전 재고까지 쓴다 (5-1 B). 확보를 잡는 현재고 UPDATE 직후 같은 트랜잭션에서 그 행을 다시 읽어 갱신 후 값으로 LEAS
    # T(:n, GREATEST(SAFETY_STOCK_QTY - (NORMAL_QTY - RESERVED_QTY - ALLOCATED_QTY), 0))을 계산해 넣는다(IC-190 A, MySQL에 RETURNING이 
    # 없어 IC-406 A). 일반 주문 가능 수량은 0 아래를 잘라내 갱신 후 값에 n을 더해도 확보 전
    ('INV_STOCK_COMMITMENT', 'SAFETY_STOCK_USED_QTY', 'CK (>= 0, <= `COMMITTED_QTY`)'): None,
    # INV·WMS 대사 유형만 채우고 다른 유형은 NULL (CK, IC-360 B). WMS가 준 그때의 로케이션별 수량. 처음 값만 남기고 다시 찾아도 바꾸지 않는다 (IC-68 C와 같은 방식). INV·WMS 대
    # 사여도 WMS가 선반별 수량을 주지 못하면 NULL (1차는 WMS가 없어 늘 NULL, 제안). 예: [{"loc":"A-01-03","qty":19},{"loc":"C-05-02","qty":12}].
    ('INV_STOCK_EXCEPTION', 'WMS_LOCATION_QTY_JSON', 'CK'): None,
    # 산정 연월을 포함한 직전 N개 달력월의 판매로 산정한다 (IC-455 A, IC-4 A의 "지난 3개월"). A·B·C NOT NULL, 등급 없음 NULL (CK). 예: 산정 연월 202611, 3이면 2026-
    # 09-01~11-30.
    ('INV_STOCK_GRADE_STANDARD', 'SALES_LOOKBACK_MONTH_CNT', 'CK (1~24)'): None,
    # 중분류 비교일 때 판매 SKU가 이보다 적은 중분류는 전체 SKU 집단에 넣어 계산한다 (IC-457 A). NULL이면 제한 없음. 전체 SKU 비교이거나 등급 없음이면 NULL (CK). 예: 5이고 니트 베스트
    #  중분류가 2개면 전체 집단으로.
    ('INV_STOCK_GRADE_STANDARD', 'MIN_COHORT_SKU_CNT', 'CK (>= 2)'): None,
}
GEN = {
}
TABLE = {}
