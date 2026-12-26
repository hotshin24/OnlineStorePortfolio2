# 판매 후 환불 상세 (정산 WC-466 A, 사용자 2026-12-25 15:47). data.py 끝에서 실행한다. 글: docs/db/4차재설계/확정_반품금액상세.md
# 다른 세션이 clm/data.py를 고치는 중이라 합칠 때 부딪히지 않게 파일을 나눴다
_won = lambda n, ko, en, d, k='': (n, ko, en, 'DECIMAL(15,0)', 'N', '0', 'CK (0 이상)' + (', CK (테이블 수준)' if k == '' else k), d)
T.append(dict(t='CLM_POST_SALE_REFUND_DETAIL', ko='판매 후 환불 상세', en='Post-Sale Refund Detail',
 desc='**이미 매출이 된 상품**의 환불 한 번 = 1행 (WC-466 A, WC-469 A, WC-470 A). 담는 것: ① 돌아온 반품 ② 돌려보내다 잃어버린 상품 ③ 구매 확정 뒤 받지 못한 것으로 확인된 상품. **배송 전 취소, 배송 전 결품, 구매 확정 전 미수령의 환불은 담지 않는다**(아직 매출이 아니라 뺄 것이 없다). 환불 합계가 어떻게 나왔는지를 칸으로 남긴다. 두 식이 맞지 않으면 저장되지 않는다: 판매 금액에서 할인과 적립금, 예치금을 빼면 상품 환불액이고, 상품 환불액에서 배송비와 적립 부족분을 빼고 돌려준 배송비를 더하면 실제 환불액이다. '
  '환불이 0원이어도 남는다. **한 번 적은 줄은 고치지도 지우지도 않는다**(앱의 DB 계정에 INSERT와 SELECT만). 틀렸으면 정정 줄을 새로 넣고, 순번이 가장 큰 줄이 지금 값이다. 반품을 확인하는 트랜잭션이 환불 요청과 함께 만든다. '
  '예: 39,000원짜리를 반품해 다시 받은 무료배송비 3,000원과 반품 배송비 3,000원을 빼고 33,000원을 돌려줌.',
 basis='WC-466 A~WC-471 A', pk='대리 PK `POST_SALE_REFUND_DETAIL_ID` `AUTO_INCREMENT`', delete='주문 10년 삭제 배치가 클레임 상품과 환불 요청보다 먼저 지운다. 정정 줄부터', part='없음', keep='주문과 같음 (10년)',
 cols=[
  ('식별', [
   ('POST_SALE_REFUND_DETAIL_ID', '판매 후 환불 상세 고유 식별 번호', 'Post-Sale Refund Detail Unique Identifier', 'BIGINT', 'N', '', 'PK', '정산 매출 원장의 반품 줄이 키로 쓴다'),
   ('REFUND_PROCESS_KEY_VAL', '환불 처리 키', 'Refund Process Key Value', 'VARCHAR(100)', 'N', '', 'UK (일부)', '환불 요청 키와 같은 값. `WITHDRAW:{주문 상품 ID}:{순번}`, `WITHDRAW_LOST:{클레임 상품 ID}`, 심사로 받아들인 분실은 끝에 `:REVIEW`, 미수령은 `MISSING_REFUND:{운송장 ID}:{출고 요청 상품 ID}:{누계 수량}`. 같은 요청이 되풀이되거나 동시에 와도 한 줄'),
   ('CORRECTION_SN', '정정 순번', 'Correction Sequence Number', 'INT', 'N', '0', 'UK (일부), CK (0 이상), CK (테이블 수준)', '0 = 처음 적은 줄. 정정할 때마다 1씩 오름'),
   ('REFUND_PROCESS_TYPE_CD', '환불 처리 유형 코드', 'Refund Process Type Code', 'VARCHAR(30)', 'N', '', 'CK (값 목록), CK (테이블 수준)', '도착, 회수 중 분실, 심사로 받아들인 분실, 구매 확정 뒤 미수령'),
   ('ORDER_ITEM_ID', '주문 상품 식별 번호', 'Order Item Identifier', 'BIGINT', 'N', '', 'FK → `ORD_ORDER_ITEM`, 복합 FK → `DLV_SHIPMENT_REQUEST_ITEM` (출고 요청 상품과 함께)', ''),
   ('CLAIM_ITEM_ID', '클레임 상품 식별 번호', 'Claim Item Identifier', 'BIGINT', 'Y', '', 'FK → `CLM_CLAIM_ITEM`, CK (테이블 수준)', '**미수령만 비운다**(WC-469 A). 이 도착으로 처리한 신청 상품. 한 번에 도착한 것이 신청 두 건에 걸치면 먼저 접수한 것. 나뉜 수량은 클레임 이력에 있다'),
   ('RETURN_SN', '반품 순번', 'Return Sequence Number', 'INT', 'N', '', 'CK (0 이상), CK (테이블 수준)', '그 주문 상품의 몇 번째 도착인지. 분실과 미수령은 0'),
   ('SOURCE_SHIPMENT_WAYBILL_ID', '근거 운송장 식별 번호', 'Source Shipment Waybill Identifier', 'BIGINT', 'Y', '', '복합 FK → `DLV_SHIPMENT_WAYBILL_ITEM` (출고 요청 상품과 함께), CK (테이블 수준)', '미수령만. 상품이 빠졌던 상자. 안 온 수량, 까닭, 확인한 관리자와 때, 배송 사고는 그 상자의 상품 줄에 있다 (WC-471 A)'),
   ('SOURCE_SHIPMENT_REQUEST_ITEM_ID', '근거 출고 요청 상품 식별 번호', 'Source Shipment Request Item Identifier', 'BIGINT', 'Y', '', '복합 FK 둘, CK (테이블 수준)', '미수령만. 그 상자의 어느 상품인지 (WC-471 A)'),
  ]),
  ('수량·상품 금액', [
   ('REFUNDED_QTY', '환불 수량', 'Refunded Quantity', 'INT', 'N', '', 'CK (1 이상)', '반품이면 도착한 수량, 분실이면 돌아오지 않은 수량, 미수령이면 받지 못한 수량'),
   _won('GROSS_SALES_AMT', '판매 금액', 'Gross Sales Amount', '주문 단가 × 환불 수량'),
   _won('COUPON_DISCOUNT_AMT', '쿠폰 할인 몫', 'Coupon Discount Amount', '상품 쿠폰과 장바구니 쿠폰'),
   _won('OTHER_DISCOUNT_AMT', '그 밖의 할인 몫', 'Other Discount Amount', '프로모션, 결제 수단, 등급, 임직원 할인'),
   _won('POINT_RESTORE_AMT', '되돌린 적립금', 'Point Restore Amount', '이 상품에 쓴 적립금의 몫. 돈이 아니라 적립금으로 돌려준다'),
   _won('DEPOSIT_RESTORE_AMT', '되돌린 예치금', 'Deposit Restore Amount', '이 상품에 쓴 예치금의 몫'),
   ('ROUNDING_DIFF_AMT', '끝수', 'Rounding Difference Amount', 'DECIMAL(15,0)', 'N', '0', 'CK (테이블 수준)', '판매 금액에서 나머지 몫을 모두 뺀 것. 몫마다 원 미만을 버려 생긴다. 어느 몫에도 붙이지 않고 이 칸에만 두며, 그 주문 상품의 마지막 회차에서 반대로 풀려 다 반품하면 합이 0이다'),
   _won('ITEM_REFUND_AMT', '상품 환불액', 'Item Refund Amount', '배송비를 더하거나 빼기 전, 결제 수단으로 돌려줄 상품의 몫'),
  ]),
  ('더하고 뺀 금액', [
   _won('WAIVED_DELIVERY_FEE_DEDUCTION_AMT', '다시 받은 무료배송비', 'Waived Delivery Fee Deduction Amount', '반품으로 무료배송 조건이 깨져 뺀 처음 배송비'),
   _won('RETURN_DELIVERY_FEE_DEDUCTION_AMT', '고객 부담 반품 배송비', 'Return Delivery Fee Deduction Amount', '도서산간 추가를 뺀 금액'),
   _won('REMOTE_AREA_FEE_DEDUCTION_AMT', '고객 부담 도서산간 추가 배송비', 'Remote Area Fee Deduction Amount', ''),
   _won('POINT_SHORTAGE_DEDUCTION_AMT', '거두지 못한 적립금', 'Point Shortage Deduction Amount', '거둬야 할 구매 적립을 이미 써서 환불에서 뺀 금액 (WC-468 A). 상품 매출 감소와 따로 적는다'),
   _won('ORIGINAL_DELIVERY_FEE_REFUND_AMT', '돌려준 처음 배송비', 'Original Delivery Fee Refund Amount', '주문 전체가 판매자 잘못일 때 마지막 반품에 더한 금액'),
   _won('PAYMENT_REFUND_AMT', '실제 환불액', 'Payment Refund Amount', '결제 수단으로 돌려줄 금액. 처음 줄은 환불 요청의 금액과 같다. 0원이면 환불 요청이 없을 수 있다'),
   ('REFUND_REQUEST_ID', '환불 요청 식별 번호', 'Refund Request Identifier', 'BIGINT', 'Y', '', 'FK → `PAY_REFUND_REQUEST`, CK (테이블 수준)', '환불한 날은 이 요청의 완료 일시에서 읽는다. 처음 줄은 돌려줄 돈도 적립금도 없으면 NULL. 정정 줄은 앞 줄과 같은 값'),
  ]),
  ('날짜·판단', [
   ('ARRIVED_DT', '상품 도착 일자', 'Arrived Date', 'DATE', 'Y', '', 'CK (테이블 수준)', '창고에 도착한 날. 분실과 미수령이면 NULL'),
   ('REFUND_CONFIRMED_AT', '환불 확정 일시', 'Refund Confirmed At', 'DATETIME(6)', 'N', '', '', '반품이면 검수를 확정한 때, 분실이면 분실을 받아들인 때, 미수령이면 환불을 정한 때'),
   ('CONFIRMED_BY_ADMIN_USER_ID', '확정 관리자 식별 번호', 'Confirmed By Administrator Identifier', 'BIGINT', 'Y', '', 'FK → `SYS_ADMIN_USER`, CK (테이블 수준)', '배치가 처리한 분실만 NULL'),
   ('CONFIRMED_REASON_CD', '확정 사유 코드', 'Confirmed Reason Code', 'VARCHAR(30)', 'Y', '', 'CK (값 목록), CK (테이블 수준)', '금액을 셈할 때 쓴 사유. 클레임 사유 그룹. **미수령만 비운다.** 까닭은 상자의 상품 줄에 있다'),
  ]),
  ('정정', [
   ('PREVIOUS_POST_SALE_REFUND_DETAIL_ID', '앞 판매 후 환불 상세 식별 번호', 'Previous Post-Sale Refund Detail Identifier', 'BIGINT', 'Y', '', '복합 FK → `CLM_POST_SALE_REFUND_DETAIL` (처리 키, 주문 상품과 함께), UK, CK (테이블 수준)', '정정이면 바로 앞 줄. 같은 반품의 줄만 가리킬 수 있고, 한 줄은 한 번만 정정된다'),
   ('CORRECTION_REASON_CN', '정정 사유', 'Correction Reason', 'VARCHAR(334)', 'Y', '', 'CK (테이블 수준)', '정정이면 필수. 정정 줄은 기록만 고친다. 돈을 더 주거나 돌려받는 일은 하지 않는다'),
  ]),
 ],
 check=[
  "`(REFUND_PROCESS_TYPE_CD <> 'ARRIVAL' OR REFUND_PROCESS_KEY_VAL = CONCAT('WITHDRAW:', ORDER_ITEM_ID, ':', RETURN_SN)) AND (REFUND_PROCESS_TYPE_CD <> 'COURIER_LOST' OR REFUND_PROCESS_KEY_VAL = CONCAT('WITHDRAW_LOST:', CLAIM_ITEM_ID)) AND (REFUND_PROCESS_TYPE_CD <> 'LOSS_REVIEWED' OR REFUND_PROCESS_KEY_VAL = CONCAT('WITHDRAW_LOST:', CLAIM_ITEM_ID, ':REVIEW'))` (반품과 분실의 키에 든 번호가 칸과 같음, 2026-12-25 23번)",
  "`(REFUND_PROCESS_TYPE_CD = 'MISSING_AFTER_PURCHASE_CONFIRM') = (CLAIM_ITEM_ID IS NULL) AND (CLAIM_ITEM_ID IS NULL) = (CONFIRMED_REASON_CD IS NULL)` (신청 상품과 확정 사유는 미수령만 비움, WC-469 A)",
  "`(REFUND_PROCESS_TYPE_CD = 'MISSING_AFTER_PURCHASE_CONFIRM') = (SOURCE_SHIPMENT_WAYBILL_ID IS NOT NULL) AND (SOURCE_SHIPMENT_WAYBILL_ID IS NULL) = (SOURCE_SHIPMENT_REQUEST_ITEM_ID IS NULL)` (미수령은 상자와 그 상품 줄 필수, WC-471 A)",
  "`REFUND_PROCESS_TYPE_CD <> 'MISSING_AFTER_PURCHASE_CONFIRM' OR (REGEXP_LIKE(REFUND_PROCESS_KEY_VAL, CONCAT('^MISSING_REFUND:', SOURCE_SHIPMENT_WAYBILL_ID, ':', SOURCE_SHIPMENT_REQUEST_ITEM_ID, ':[1-9][0-9]{0,5}$')) AND WAIVED_DELIVERY_FEE_DEDUCTION_AMT + RETURN_DELIVERY_FEE_DEDUCTION_AMT + REMOTE_AREA_FEE_DEDUCTION_AMT + POINT_SHORTAGE_DEDUCTION_AMT = 0)` (키의 상자와 상품이 두 칸과 같음. 받지 못한 상품이라 고객 부담은 없음)",
  '`GROSS_SALES_AMT - COUPON_DISCOUNT_AMT - OTHER_DISCOUNT_AMT - POINT_RESTORE_AMT - DEPOSIT_RESTORE_AMT - ROUNDING_DIFF_AMT = ITEM_REFUND_AMT` (판매 금액에서 상품 환불액까지, WC-466 A)',
  '`ITEM_REFUND_AMT - WAIVED_DELIVERY_FEE_DEDUCTION_AMT - RETURN_DELIVERY_FEE_DEDUCTION_AMT - REMOTE_AREA_FEE_DEDUCTION_AMT - POINT_SHORTAGE_DEDUCTION_AMT + ORIGINAL_DELIVERY_FEE_REFUND_AMT = PAYMENT_REFUND_AMT` (상품 환불액에서 실제 환불액까지, WC-466 A)',
  '`WAIVED_DELIVERY_FEE_DEDUCTION_AMT + RETURN_DELIVERY_FEE_DEDUCTION_AMT + REMOTE_AREA_FEE_DEDUCTION_AMT + POINT_SHORTAGE_DEDUCTION_AMT <= ITEM_REFUND_AMT` (뺀 금액은 상품 환불액을 넘지 않음)',
  '`ROUNDING_DIFF_AMT BETWEEN -1000 AND 10` (마지막 회차는 앞에서 버린 것을 한꺼번에 풀어 회차 수만큼 음수가 된다. 정확한 폭은 주문 수량을 아는 서버와 매일 확인이 본다)',
  "`(REFUND_PROCESS_TYPE_CD = 'ARRIVAL') = (ARRIVED_DT IS NOT NULL) AND (REFUND_PROCESS_TYPE_CD = 'ARRIVAL') = (RETURN_SN >= 1)` (도착만 도착 일자와 순번이 있음)",
  "`CONFIRMED_BY_ADMIN_USER_ID IS NOT NULL OR (REFUND_PROCESS_TYPE_CD = 'COURIER_LOST' AND CREATED_BY_TYPE_CD = 'BATCH')` (사람이 확인하지 않은 것은 배치가 처리한 분실뿐)",
  '`CORRECTION_SN > 0 OR (PAYMENT_REFUND_AMT = 0 AND POINT_RESTORE_AMT = 0 AND DEPOSIT_RESTORE_AMT = 0) = (REFUND_REQUEST_ID IS NULL)` (처음 줄은 돌려줄 것이 하나라도 있으면 환불 요청 필수. 정정 줄은 기록만 고치므로 앞 줄의 환불 요청을 그대로 옮긴다)',
  '`(CORRECTION_SN = 0) = (PREVIOUS_POST_SALE_REFUND_DETAIL_ID IS NULL) AND (CORRECTION_SN = 0) = (CORRECTION_REASON_CN IS NULL)` (정정 줄은 앞 줄과 사유 필수)'],
 idx=[
  'FK `FK_CLM_POST_SALE_REFUND_DETAIL_SOURCE_WAYBILL_ITEM` (`SOURCE_SHIPMENT_WAYBILL_ID`, `SOURCE_SHIPMENT_REQUEST_ITEM_ID`) → `DLV_SHIPMENT_WAYBILL_ITEM` (`SHIPMENT_WAYBILL_ID`, `SHIPMENT_REQUEST_ITEM_ID`) (복합 FK. 그 상자에 실제로 담긴 상품만, WC-471 A)',
  'FK `FK_CLM_POST_SALE_REFUND_DETAIL_SOURCE_ORDER_ITEM` (`SOURCE_SHIPMENT_REQUEST_ITEM_ID`, `ORDER_ITEM_ID`) → `DLV_SHIPMENT_REQUEST_ITEM` (`SHIPMENT_REQUEST_ITEM_ID`, `ORDER_ITEM_ID`) (복합 FK. 다른 주문 상품의 배송을 잇지 못함, WC-471 A)',
  'IX `IX_CLM_POST_SALE_REFUND_DETAIL_SOURCE_WAYBILL_ITEM` (`SOURCE_SHIPMENT_WAYBILL_ID`, `SOURCE_SHIPMENT_REQUEST_ITEM_ID`) (FK)',
  'IX `IX_CLM_POST_SALE_REFUND_DETAIL_SOURCE_ORDER_ITEM` (`SOURCE_SHIPMENT_REQUEST_ITEM_ID`, `ORDER_ITEM_ID`) (FK)',
  'UK `UK_CLM_POST_SALE_REFUND_DETAIL_KEY_CORRECTION` (`REFUND_PROCESS_KEY_VAL`, `CORRECTION_SN`) (되풀이와 동시 요청 방지)',
  'UK `UK_CLM_POST_SALE_REFUND_DETAIL_PREVIOUS` (`PREVIOUS_POST_SALE_REFUND_DETAIL_ID`, `REFUND_PROCESS_KEY_VAL`, `ORDER_ITEM_ID`) (한 줄은 한 번만 정정. 뒤의 두 칸은 복합 FK가 앞 줄과 같게 묶으므로 세 칸이어도 뜻이 같고, FK 인덱스를 겸함)',
  'UK `UK_CLM_POST_SALE_REFUND_DETAIL_ID_KEY` (`POST_SALE_REFUND_DETAIL_ID`, `REFUND_PROCESS_KEY_VAL`, `ORDER_ITEM_ID`) (정정 줄 복합 FK의 부모)',
  'FK `FK_CLM_POST_SALE_REFUND_DETAIL_PREVIOUS` (`PREVIOUS_POST_SALE_REFUND_DETAIL_ID`, `REFUND_PROCESS_KEY_VAL`, `ORDER_ITEM_ID`) → `CLM_POST_SALE_REFUND_DETAIL` (`POST_SALE_REFUND_DETAIL_ID`, `REFUND_PROCESS_KEY_VAL`, `ORDER_ITEM_ID`) (복합 FK. 다른 반품의 줄을 정정 대상으로 가리키지 못함)',
  'IX `IX_CLM_POST_SALE_REFUND_DETAIL_ORDER_ITEM_ID` (`ORDER_ITEM_ID`, FK)',
  'IX `IX_CLM_POST_SALE_REFUND_DETAIL_CLAIM_ITEM_ID` (`CLAIM_ITEM_ID`, FK)',
  'IX `IX_CLM_POST_SALE_REFUND_DETAIL_REFUND_REQUEST_ID` (`REFUND_REQUEST_ID`, FK)',
  'IX `IX_CLM_POST_SALE_REFUND_DETAIL_CONFIRMED_BY` (`CONFIRMED_BY_ADMIN_USER_ID`, FK)',
  'IX `IX_CLM_POST_SALE_REFUND_DETAIL_CONFIRMED_AT` (`REFUND_CONFIRMED_AT`) (정산이 새 반품을 찾음)'],
 pii=False, ldel=False))
next(ns for g, ns in TABLE_GROUPS if g == '클레임 상품').append('CLM_POST_SALE_REFUND_DETAIL')
PHASE['CLM_POST_SALE_REFUND_DETAIL'] = '4차'
CODES['REFUND_PROCESS_TYPE_CD'] = [('ARRIVAL', '도착', 'Arrival', '창고에 도착해 검수함', 1), ('COURIER_LOST', '회수 중 분실', 'Courier Lost', '택배사가 분실을 인정함', 2), ('LOSS_REVIEWED', '심사로 받아들인 분실', 'Loss Accepted by Review', '택배사가 답하지 않아 우리가 받아들임', 3), ('MISSING_AFTER_PURCHASE_CONFIRM', '구매 확정 뒤 미수령', 'Missing after Purchase Confirmation', '구매가 확정된 뒤 처음부터 받지 못한 것으로 확인됨 (WC-469 A)', 4)]
