# 4차 V136~V142를 실제 MySQL로 보는 두 가지 시험 (27번 세션). verify_next.py는 빈 DB만 보므로 여기서 따로 본다.
#   가. 자료가 든 DB에 얹기: V135까지 만든 DB에 테스트 행을 넣은 뒤 V136부터 4차 끝까지를 차례로 넣는다
#      ① 뒤 표를 기다리던 칸에 값이 있으면 아무것도 만들지 않고 멈추는지 ② 그 값을 비우면 오류 없이 들어가는지 ③ 앞 표의 행과 값이 그대로인지, 파일마다 걸린 시간
#   나. 금액 검증 SQL (check_p4_money.sql): 테스트 자료에서 모두 0인지, 값을 일부러 틀리게 고치면 그 규칙이 찾는지 (사례마다 되돌림)
# 사용: python3 tools/pdfgen/ddl/next/test_p4_upgrade.py [--static]    Docker가 필요하다. 맥북에서는 돌리지 않고 GitHub에서 돌린다
import os, re, shutil, sys, tempfile, time
from concurrent.futures import ThreadPoolExecutor
HERE = os.path.dirname(os.path.abspath(__file__)); sys.path.insert(0, os.path.dirname(HERE))
import verify_next as VN
import verify as V, gen_next as N, testdata_sql as TS
FIRST, LAST = 136, 142;   # V150(업체 반품 감액 서면)은 승인된 하도급 반품이 이미 있으면 새 규칙에 걸려 들어가지 않는다. V153은 '다'에서 따로 본다. 4차를 열기 전에만 넣는다
SQL = os.path.join(HERE, 'check_p4_money.sql')
# (사례, 틀리게 고치는 문장, 찾아야 할 규칙). CHECK는 모두 지키는 값이다. 곧 DB가 막지 못하는 잘못이다
BREAK = [
 ('선적 관세를 상품 합계보다 1원 크게', "UPDATE SCM_CARGO_SHIPMENT SET CUSTOMS_DUTY_AMT = CUSTOMS_DUTY_AMT + 1 WHERE CARGO_SHIPMENT_ID = 1;", 'CARGO_CUSTOMS_SUM'),
 ('과세환율 자리에 매매기준율 행', "UPDATE SCM_CARGO_SHIPMENT SET CUSTOMS_EXCHANGE_RATE_ID = 2 WHERE CARGO_SHIPMENT_ID = 1;", 'CUSTOMS_RATE_COPY'),
 ('고시 단위로 나누지 않고 복사', "UPDATE SCM_EXCHANGE_RATE SET RATE_UNIT_QTY = 100 WHERE EXCHANGE_RATE_ID = 3;", 'CUSTOMS_RATE_COPY'),
 ('매입 원장에 고시와 다른 환율', "UPDATE SCM_PURCHASE_LEDGER SET EXCHANGE_RATE_VAL = 1393, KRW_AMT = 2590980 WHERE PURCHASE_LEDGER_ID = 4;", 'LEDGER_RATE_COPY'),
 ('입고 원가에 고시와 다른 환율', "UPDATE SCM_RECEIPT_COST SET CURRENCY_CD = 'USD', GOODS_FOREIGN_AMT = 200, GOODS_EXCHANGE_RATE_VAL = 1800, GOODS_RATE_BASE_DT = '2026-11-20' WHERE RECEIPT_COST_ID = 1;", 'RECEIPT_COST_RATE_COPY'),
 ('과세환율 기간이 겹침', "INSERT INTO SCM_EXCHANGE_RATE (CURRENCY_CD, EXCHANGE_RATE_TYPE_CD, APPLY_START_DT, APPLY_END_DT, RATE_NOTICE_DT, EXCHANGE_RATE_VAL, RATE_UNIT_QTY, RATE_SOURCE_CD, RATE_INPUT_METHOD_CD, CREATED_BY_TYPE_CD, CREATED_BY) VALUES ('USD', 'CUSTOMS_RATE', '2026-11-25', '2026-12-01', '2026-11-20', 1390, 1, 'CUSTOMS_NOTICE', 'BATCH', 'SYSTEM', 'TEST');", 'RATE_PERIOD_OVERLAP'),
 ('확인하지 않은 수기 환율로 통관', "UPDATE SCM_EXCHANGE_RATE SET RATE_INPUT_METHOD_CD = 'MANUAL' WHERE EXCHANGE_RATE_ID = 3;", 'RATE_UNVERIFIED_USED'),
 ('선적 상품이 다른 발주 줄을 가리킴', "UPDATE SCM_CARGO_SHIPMENT_ITEM SET PURCHASE_ORDER_LINE_ID = 9001 WHERE CARGO_SHIPMENT_ITEM_ID = 1;", 'CARGO_ITEM_ORDER_LINE'),
 ('보낸 선급 558달러보다 많은 559달러 상계', "UPDATE SCM_PURCHASE_LEDGER SET FOREIGN_AMT = -559, KRW_AMT = -778408 WHERE PURCHASE_LEDGER_ID = 5;", 'PREPAYMENT_BALANCE'),
 ('지급에 묶인 매입 원장이 1원 큼', "UPDATE SCM_PURCHASE_LEDGER SET FOREIGN_AMT = 360001, KRW_AMT = 360001 WHERE PURCHASE_LEDGER_ID = 2;", 'PAYMENT_LEDGER_SUM'),
 ('차감 18,000원을 17,000원만 되돌림', "INSERT INTO SCM_PURCHASE_LEDGER (LEDGER_KEY_VAL, PURCHASE_LEDGER_EVENT_CD, SUPPLIER_VENDOR_ID, PURCHASE_ORDER_LINE_ID, LEDGER_QTY, CURRENCY_CD, FOREIGN_AMT, KRW_AMT, OCCURRED_AT, SUBCONTRACT_ACT_APPLIED_YN, ORIGINAL_PURCHASE_LEDGER_ID, CREATED_BY_TYPE_CD, CREATED_BY) VALUES ('CORRECT:3', 'CORRECTION', 92, 9001, 0, 'KRW', 17000, 17000, '2026-11-09 10:00:00', 'Y', 3, 'SYSTEM', 'TEST');", 'LEDGER_CORRECTION_REVERSED'),
 ('부대비 내역이 합계보다 1원 작음', "UPDATE SCM_RECEIPT_COST SET LANDED_COST_JSON = JSON_SET(LANDED_COST_JSON, '$.DOMESTIC_FREIGHT.\"금액\"', 39999) WHERE RECEIPT_COST_ID = 1;", 'LANDED_COST_JSON_SUM'),
 ('원가에 나누지 않은 관세를 배분 완료로', "UPDATE SCM_LANDED_COST_CHARGE SET CHARGE_STATUS_CD = 'ALLOCATED', ALLOCATED_AT = '2026-11-28 10:00:00' WHERE LANDED_COST_CHARGE_ID = 3;", 'LANDED_COST_GROUP_SUM'),
 ('운영자재 현재고가 원장보다 1장 많음', "UPDATE INV_SUPPLY_STOCK SET NORMAL_QTY = 499 WHERE SUPPLY_STOCK_ID = 1;", 'SUPPLY_STOCK_LEDGER'),
 ('운영자재 11월 월초가 10월 월말과 다름', "INSERT INTO INV_SUPPLY_MONTHLY_SNAPSHOT (SUPPLY_STOCK_ID, SNAPSHOT_YM, NORMAL_QTY, OPENING_NORMAL_QTY, MONTH_PACKAGING_USE_QTY, CREATED_BY_TYPE_CD, CREATED_BY) VALUES (1, '202611', 498, 499, 1, 'SYSTEM', 'TEST');", 'SUPPLY_SNAPSHOT_CARRY'),
 ('운영자재 월말이 원장보다 1장 많음', "UPDATE INV_SUPPLY_MONTHLY_SNAPSHOT SET NORMAL_QTY = 501, MONTH_PURCHASE_QTY = 501 WHERE SUPPLY_MONTHLY_SNAPSHOT_ID = 1;", 'SUPPLY_SNAPSHOT_REASON'),
 # 23번이 만든 다른 틀린 값(D23-33)에서 놓친 것을 보고 더함
 ('확인하지 않은 수기 매매기준율로 매입 확정', "UPDATE SCM_EXCHANGE_RATE SET RATE_INPUT_METHOD_CD = 'MANUAL' WHERE EXCHANGE_RATE_ID = 2;", 'LEDGER_RATE_COPY'),
 ('선급 상계의 환율이 상계한 날의 고시와 다름', "UPDATE SCM_PURCHASE_LEDGER SET EXCHANGE_RATE_VAL = 1385, KRW_AMT = -772830 WHERE PURCHASE_LEDGER_ID = 5;", 'LEDGER_RATE_COPY'),
 ('매입 확정 금액이 단가 × 수량보다 1만 원 작음', "UPDATE SCM_PURCHASE_LEDGER SET FOREIGN_AMT = 350000, KRW_AMT = 350000 WHERE PURCHASE_LEDGER_ID = 2;", 'LEDGER_CONFIRM_AMT'),
 ('받은 20장을 19장으로 매입 확정', "UPDATE SCM_PURCHASE_LEDGER SET LEDGER_QTY = 19, FOREIGN_AMT = 342000, KRW_AMT = 342000 WHERE PURCHASE_LEDGER_ID = 2;", 'LEDGER_CONFIRM_QTY'),
 ('실은 30장을 29장으로 매입 확정', "UPDATE SCM_PURCHASE_LEDGER SET LEDGER_QTY = 29 WHERE PURCHASE_LEDGER_ID = 4;", 'LEDGER_CONFIRM_QTY'),
 ('차감 행의 협력사만 발주와 다름', "UPDATE SCM_PURCHASE_LEDGER SET SUPPLIER_VENDOR_ID = 96 WHERE PURCHASE_LEDGER_ID = 3;", 'LEDGER_ORDER_COPY'),
 ('지급 건의 협력사가 묶인 원장과 다름', "UPDATE SCM_SUPPLIER_PAYMENT SET SUPPLIER_VENDOR_ID = 96 WHERE SUPPLIER_PAYMENT_ID = 3;", 'PAYMENT_LEDGER_OWNER'),
 ('지급을 취소했는데 원장 두 줄을 놓지 않음', "UPDATE SCM_SUPPLIER_PAYMENT SET SUPPLIER_PAYMENT_STATUS_CD = 'CANCELED' WHERE SUPPLIER_PAYMENT_ID = 3;", 'CANCELED_PAYMENT_LEDGER'),
 ('끝난 업체 반품의 차감 행이 없음', "DELETE FROM SCM_PURCHASE_LEDGER WHERE PURCHASE_LEDGER_ID = 3;", 'VENDOR_RETURN_DEDUCTION'),
 ('원가의 상품 금액이 단가 × 수량보다 1천 원 작음', "UPDATE SCM_RECEIPT_COST SET GOODS_FOREIGN_AMT = 359000, GOODS_KRW_AMT = 359000, TOTAL_COST_AMT = 2019000, CONFIRMED_UNIT_COST_AMT = 100950 WHERE RECEIPT_COST_ID = 1;", 'RECEIPT_COST_SOURCE'),
 ('원가가 배분 전인 관세 청구를 가리킴', "UPDATE SCM_RECEIPT_COST SET LANDED_COST_JSON = JSON_SET(LANDED_COST_JSON, '$.DOMESTIC_FREIGHT.\"청구\"', JSON_ARRAY(3)) WHERE RECEIPT_COST_ID = 1;", 'LANDED_COST_CHARGE_REF'),
 ('부대비 청구에 고시와 다른 환율', "UPDATE SCM_LANDED_COST_CHARGE SET EXCHANGE_RATE_VAL = 1392.5, CHARGE_KRW_AMT = 417750 WHERE LANDED_COST_CHARGE_ID = 2;", 'CHARGE_RATE_COPY'),
 ('엔화 과세환율로 달러 상품을 신고', "UPDATE SCM_EXCHANGE_RATE SET CURRENCY_CD = 'JPY' WHERE EXCHANGE_RATE_ID = 3;", 'CUSTOMS_RATE_CURRENCY'),
 ('예정 30장보다 많은 31장을 선적', "UPDATE SCM_CARGO_SHIPMENT_ITEM SET SHIPPED_QTY = 31 WHERE CARGO_SHIPMENT_ITEM_ID = 1;", 'CARGO_SHIPPED_QTY'),
 ('운영자재 10월 자료 다음이 12월', "INSERT INTO INV_SUPPLY_MONTHLY_SNAPSHOT (SUPPLY_STOCK_ID, SNAPSHOT_YM, NORMAL_QTY, OPENING_NORMAL_QTY, CREATED_BY_TYPE_CD, CREATED_BY) VALUES (1, '202612', 498, 498, 'SYSTEM', 'TEST');", 'SUPPLY_SNAPSHOT_GAP'),
 ('운영자재 정정이 1장이 아니라 2장을 되돌림', "INSERT INTO INV_SUPPLY_LEDGER (SUPPLY_STOCK_ID, SUPPLY_LEDGER_REASON_CD, LEDGER_KEY_VAL, BUSINESS_DT, NORMAL_DELTA_QTY, REVERSED_SUPPLY_LEDGER_ID, REASON_NOTE_CN, CREATED_BY_TYPE_CD, CREATED_BY) VALUES (1, 'PACKAGING_USE', 'REVERSAL:T27', '2026-11-14', 2, 3, '잘못 뺌', 'SYSTEM', 'TEST');", 'SUPPLY_REVERSAL'),
 ('상품 과세가격이 단가 × 수량 × 과세환율과 다름', "UPDATE SCM_CARGO_SHIPMENT_ITEM SET GOODS_CUSTOMS_AMT = GOODS_CUSTOMS_AMT - 1000, FREIGHT_CUSTOMS_AMT = FREIGHT_CUSTOMS_AMT + 1000 WHERE CARGO_SHIPMENT_ITEM_ID = 1;", 'NOTICE_CUSTOMS_GOODS'),
 ('상품과 선적의 관세가 함께 1만 원 작음', "UPDATE SCM_CARGO_SHIPMENT_ITEM SET CUSTOMS_DUTY_AMT = 379750 WHERE CARGO_SHIPMENT_ITEM_ID = 1; UPDATE SCM_CARGO_SHIPMENT SET CUSTOMS_DUTY_AMT = 379750 WHERE CARGO_SHIPMENT_ID = 1;", 'NOTICE_CUSTOMS_DUTY'),
]
INS = "INSERT INTO SCM_LANDED_COST_CHARGE (BILLING_VENDOR_ID, LANDED_COST_TYPE_CD, PURCHASE_ORDER_ID, CURRENCY_CD, CHARGE_FOREIGN_AMT, CHARGE_KRW_AMT, EVIDENCE_NO, EVIDENCE_LINE_SN, BILLED_DT, CREATED_BY_TYPE_CD, CREATED_BY) VALUES (92, 'DOMESTIC_FREIGHT', 4, 'KRW', 10000, 10000, '20261105-HB-0031', %d, '2026-11-26', 'SYSTEM', 'TEST');"
GOOD = [  # 받아야 하고 규칙에도 걸리지 않아야 하는 것
 ('청구서 한 장의 둘째 줄을 다른 발주로', INS % 2),
 ('취소한 청구를 같은 번호와 줄로 다시 넣음', INS % 2 + " UPDATE SCM_LANDED_COST_CHARGE SET CHARGE_STATUS_CD = 'CANCELED', CANCEL_REASON_CN = '금액 틀림' WHERE EVIDENCE_LINE_SN = 2; " + INS % 2),
]
# 받은 20장 가운데 12장만 검수해 먼저 지급하는 나눔 (해석2 B). %s = 남는 쪽의 (수량, 금액, 발생 일시)
SPLIT = ("INSERT INTO SCM_PURCHASE_LEDGER (LEDGER_KEY_VAL, PURCHASE_LEDGER_EVENT_CD, SUPPLIER_VENDOR_ID, PURCHASE_ORDER_LINE_ID, INBOUND_PLAN_ID, RECEIPT_LINE_ID, LEDGER_QTY, CURRENCY_CD, FOREIGN_AMT, KRW_AMT, OCCURRED_AT, SUBCONTRACT_ACT_APPLIED_YN, SUPPLIER_PAYMENT_ID, ORIGINAL_PURCHASE_LEDGER_ID, CREATED_BY_TYPE_CD, CREATED_BY) VALUES "
 "('CORRECTION:2', 'CORRECTION', 92, 9001, 1, 1, -20, 'KRW', -360000, -360000, '2026-11-28 10:00:00', 'Y', NULL, 2, 'SYSTEM', 'TEST'), ('CONFIRM:RECEIPT:1:2:1', 'CONFIRM', 92, 9001, 1, 1, 12, 'KRW', 216000, 216000, '2026-11-05 10:00:00', 'Y', NULL, NULL, 'SYSTEM', 'TEST'), "
 "('CONFIRM:RECEIPT:1:2:2', 'CONFIRM', 92, 9001, 1, 1, %s, 'KRW', %s, %s, '%s', 'Y', NULL, NULL, 'SYSTEM', 'TEST');")
GOOD.append(('받은 20장의 매입을 12장과 8장으로 나눔', SPLIT % (8, 144000, 144000, '2026-11-05 10:00:00')))
BREAK += [('나눈 매입의 합이 받은 20장보다 1장 적음', SPLIT % (7, 126000, 126000, '2026-11-05 10:00:00'), 'LEDGER_CONFIRM_QTY'),
 ('나눈 매입의 남은 쪽을 뒤늦은 날짜로 적어 지급 기한이 늘어남', SPLIT % (8, 144000, 144000, '2026-11-28 10:00:00'), 'LEDGER_SPLIT_COPY')]
# 새 지급 9번. %s = 지급 금액과 원장 합계
PAY9 = "INSERT INTO SCM_SUPPLIER_PAYMENT (SUPPLIER_PAYMENT_ID, SUPPLIER_PAYMENT_NO, SUPPLIER_VENDOR_ID, SUPPLIER_PAYMENT_TYPE_CD, CURRENCY_CD, PAYMENT_FOREIGN_AMT, LEDGER_TOTAL_KRW_AMT, SUBCONTRACT_ACT_APPLIED_YN, DUE_BASE_TYPE_CD, DUE_BASE_DT, LEGAL_DUE_DT, AGREED_PAYMENT_DT, PAYMENT_MEANS_CD, CREATED_BY_TYPE_CD, CREATED_BY) VALUES (9, 'SP2612-0009', 92, 'MONTHLY', 'KRW', %s, %s, 'Y', 'RECEIPT_DATE', '2026-11-05', '2027-01-04', '2026-12-30', 'BANK_TRANSFER', 'SYSTEM', 'TEST');"
# 지연 이자 9번. 원래 기한 2027-01-04, 치른 날 2027-01-14로 적음. %s = 원래 지급
LATE = "INSERT INTO SCM_SUPPLIER_PAYMENT (SUPPLIER_PAYMENT_ID, SUPPLIER_PAYMENT_NO, SUPPLIER_VENDOR_ID, SUPPLIER_PAYMENT_TYPE_CD, BASE_SUPPLIER_PAYMENT_ID, LATE_INTEREST_RT, CURRENCY_CD, PAYMENT_FOREIGN_AMT, SUBCONTRACT_ACT_APPLIED_YN, DUE_BASE_TYPE_CD, DUE_BASE_DT, LEGAL_DUE_DT, AGREED_PAYMENT_DT, PAYMENT_MEANS_CD, CREATED_BY_TYPE_CD, CREATED_BY) VALUES (9, 'SP2701-0009', 92, 'LATE_INTEREST', %s, 15.5, 'KRW', 1600, 'Y', 'ACTUAL_PAYMENT', '2027-01-14', '2027-01-04', '2027-01-20', 'BANK_TRANSFER', 'SYSTEM', 'TEST');"
PAID_LATE = "UPDATE SCM_SUPPLIER_PAYMENT SET SUPPLIER_BANK_ACCOUNT_ID = 3, REQUESTED_AT = '2027-01-10 10:00:00', APPROVED_AT = '2027-01-11 10:00:00', PAID_AT = '2027-01-14 11:00:00' WHERE SUPPLIER_PAYMENT_ID = 2;"
# 지급 2번을 요청 상태로 되돌림
REQ2 = "UPDATE SCM_SUPPLIER_PAYMENT SET SUPPLIER_PAYMENT_STATUS_CD = 'REQUESTED', APPROVED_BY_ADMIN_USER_ID = NULL, APPROVED_AT = NULL, PAID_AT = NULL, PAID_BY_ADMIN_USER_ID = NULL, TRANSFER_REFERENCE_NO = NULL, TRANSFER_ATTEMPT_JSON = NULL WHERE SUPPLIER_PAYMENT_ID = 2;"
PURGE2 = "UPDATE SCM_SUPPLIER_BANK_ACCOUNT SET ACCOUNT_NUMBER_ENC = NULL, ACCOUNT_NUMBER_HASH = NULL, HASH_KEY_VER = NULL, ACCOUNT_HOLDER_NM = NULL, MASKED_ACCOUNT_NO = NULL, MASKED_VERIFICATION_CONTACT_NO = NULL, PII_PURGED_AT = '2027-12-13 04:00:00' WHERE SUPPLIER_BANK_ACCOUNT_ID = 2;"
OK2 = SPLIT % (8, 144000, 144000, '2026-11-05 10:00:00')
BIND = "UPDATE SCM_PURCHASE_LEDGER SET SUPPLIER_PAYMENT_ID = 9 WHERE LEDGER_KEY_VAL IN (%s);"
BREAK += [('치른 매입을 나눈 뒤 되돌린 행 없이 남는 8장만 다시 지급', OK2 + PAY9 % (144000, 144000) + BIND % "'CONFIRM:RECEIPT:1:2:2'", 'LEDGER_REVERSAL_UNSETTLED'),
 ('출항 때 매입한 선적의 입고 예정이 입고 줄 매입에도 쓰임', "UPDATE SCM_CARGO_SHIPMENT_ITEM SET INBOUND_PLAN_ID = 6 WHERE CARGO_SHIPMENT_ITEM_ID = 1;", 'LEDGER_DOUBLE_BASIS'),
 ('받은 7장의 매입이 없음', "DELETE FROM SCM_PURCHASE_LEDGER WHERE LEDGER_KEY_VAL = 'CONFIRM:RECEIPT:2';", 'LEDGER_MISSING'),
 ('출항한 30장의 매입이 없음', "DELETE FROM SCM_PURCHASE_LEDGER WHERE LEDGER_KEY_VAL = 'CONFIRM:SHIPMENT:1';", 'LEDGER_MISSING'),
 ('받은 7장의 입고 원가가 없음', "DELETE FROM SCM_RECEIPT_COST WHERE RECEIPT_LINE_ID = 2;", 'RECEIPT_COST_MISSING'),
 ('출항한 날보다 하루 늦게 적은 매입', "UPDATE SCM_PURCHASE_LEDGER SET OCCURRED_AT = '2026-11-21 18:00:00' WHERE PURCHASE_LEDGER_ID = 4;", 'LEDGER_OCCURRED_DATE'),
 ('법정 기한이 기산일부터 61일', "UPDATE SCM_SUPPLIER_PAYMENT SET LEGAL_DUE_DT = '2027-01-05' WHERE SUPPLIER_PAYMENT_ID = 2;", 'PAYMENT_LEGAL_DUE'),
 ('기산일이 받은 날보다 하루 늦음', "UPDATE SCM_SUPPLIER_PAYMENT SET DUE_BASE_DT = '2026-11-06' WHERE SUPPLIER_PAYMENT_ID = 2;", 'PAYMENT_LEGAL_DUE'),
 ('기한 안에 치른 지급에 지연 이자', LATE % 2, 'NOTICE_LATE_INTEREST_DATES'),
 ('다른 협력사의 지급에 붙은 지연 이자', LATE % 4, 'LATE_INTEREST_BASE'),
 ('선급의 발주가 다른 협력사의 것', "UPDATE SCM_SUPPLIER_PAYMENT SET PURCHASE_ORDER_ID = 2 WHERE SUPPLIER_PAYMENT_ID = 1;", 'PREPAYMENT_ORDER'),
 ('업체 반품의 하도급 여부가 발주와 다름', "UPDATE SCM_VENDOR_RETURN SET SUBCONTRACT_ACT_APPLIED_YN = 'N' WHERE VENDOR_RETURN_ID = 1;", 'VENDOR_RETURN_COPY'),
 ('관세 청구가 신고한 관세보다 1천 원 많음', "UPDATE SCM_LANDED_COST_CHARGE SET CHARGE_FOREIGN_AMT = 390750, CHARGE_KRW_AMT = 390750 WHERE LANDED_COST_CHARGE_ID = 3;", 'NOTICE_DUTY_CHARGE')]
BREAK += [('끝난 버전의 기간이 새 버전과 하루 겹침', "UPDATE SCM_SUPPLIER_BANK_ACCOUNT SET APPLY_END_AT = '2026-12-13 09:30:00' WHERE SUPPLIER_BANK_ACCOUNT_ID = 2;", 'BANK_ACCOUNT_PERIOD'),
 ('요청할 때 아직 승인되지 않은 새 계좌로 지급', "UPDATE SCM_SUPPLIER_PAYMENT SET SUPPLIER_BANK_ACCOUNT_ID = 3 WHERE SUPPLIER_PAYMENT_ID = 2;", 'PAYMENT_BANK_ACCOUNT'),
 ('달러 계좌로 원화를 지급', "UPDATE SCM_SUPPLIER_BANK_ACCOUNT SET CURRENCY_CD = 'USD' WHERE SUPPLIER_BANK_ACCOUNT_ID = 4;", 'PAYMENT_BANK_ACCOUNT'),
 ('요청한 뒤 계좌가 바뀜', REQ2, 'NOTICE_PAYMENT_ACCOUNT_CHANGED'), ('요청한 지급이 남았는데 계좌를 파기', REQ2 + PURGE2, 'BANK_ACCOUNT_PURGED_EARLY')]
A = "UPDATE SCM_SUPPLIER_BANK_ACCOUNT SET %s WHERE SUPPLIER_BANK_ACCOUNT_ID = %d;"
SUSPEND4 = A % ("SUPPLIER_BANK_ACCOUNT_STATUS_CD = 'SUSPENDED', STATUS_CHANGE_REASON_CN = '사기 의심'", 4)
HIST4 = " INSERT INTO SYS_STATUS_HIST (TARGET_TABLE_NM, TARGET_ROW_ID, STATUS_COLUMN_NM, BEFORE_STATUS_CD, AFTER_STATUS_CD, CHANGED_AT, CREATED_BY_TYPE_CD, CREATED_BY) VALUES ('SCM_SUPPLIER_BANK_ACCOUNT', 4, 'SUPPLIER_BANK_ACCOUNT_STATUS_CD', 'APPROVED', 'SUSPENDED', '%s', 'SYSTEM', 'TEST');"
BREAK += [('사기가 의심돼 멈춘 다음 날 요청해 송금까지 마침', SUSPEND4 + HIST4 % '2026-10-27 10:00:00', 'PAYMENT_BANK_ACCOUNT'), ('멈춘 기록이 없는 중지 계좌로 지급', SUSPEND4, 'PAYMENT_BANK_ACCOUNT'),
 ('요청한 뒤, 송금하기 전에 멈춘 계좌로 보냄', SUSPEND4 + HIST4 % '2026-10-29 10:00:00', 'PAYMENT_SENT_ACCOUNT'), ('요청한 뒤, 송금하기 전에 끝난 계좌로 보냄', A % ("APPLY_END_AT = '2026-11-29 09:30:00'", 2), 'PAYMENT_SENT_ACCOUNT'),
 ('끝난 계좌에 파기 예정 일자가 없음', A % ('PII_RETENTION_END_DT = NULL', 2), 'BANK_ACCOUNT_NO_PURGE_DATE'), ('파기 예정 일자가 지났는데 번호가 남음', A % ("PII_RETENTION_END_DT = '2020-01-01'", 2), 'NOTICE_BANK_ACCOUNT_PURGE_DUE'),
 ('두 협력사의 계좌번호가 같음', "SET @h = (SELECT ACCOUNT_NUMBER_HASH FROM SCM_SUPPLIER_BANK_ACCOUNT WHERE SUPPLIER_BANK_ACCOUNT_ID = 3); " + A % ('ACCOUNT_NUMBER_HASH = @h', 4), 'NOTICE_ACCOUNT_NUMBER_SHARED')]
GOOD += [('송금을 마친 뒤에 멈춘 계좌', SUSPEND4 + HIST4 % '2026-11-02 10:00:00')]
GOOD += [('기한 뒤에 치른 지급에 열흘치 지연 이자', PAID_LATE + LATE % 2), ('지급이 모두 끝난 계좌를 파기', PURGE2)]
GOOD += [('치른 매입을 나눈 뒤 되돌린 행과 두 행을 같은 지급에', OK2 + PAY9 % (126000, 126000) + BIND % "'CORRECTION:2', 'CONFIRM:RECEIPT:1:2:1', 'CONFIRM:RECEIPT:1:2:2', 'CONFIRM:RECEIPT:2'"),
 ('치른 매입이 있는 발주의 다음 납품을 새 지급에', PAY9 % (126000, 126000) + BIND % "'CONFIRM:RECEIPT:2'")]
# 발주 4의 운송비 1만 원 가운데 도착한 7장 몫만 나눔. %s = 나눈 금액, 합계, 장당 원가
PART = INS % 2 + " UPDATE SCM_RECEIPT_COST SET LANDED_COST_JSON = JSON_OBJECT('DOMESTIC_FREIGHT', JSON_OBJECT('금액', {0}, '청구', JSON_ARRAY(LAST_INSERT_ID()))), LANDED_COST_AMT = {0}, TOTAL_COST_AMT = {1}, CONFIRMED_UNIT_COST_AMT = {2} WHERE RECEIPT_LINE_ID = 2;"
BREAK += [('운송비 1만 원을 1만 1천 원으로 나눔', PART.format(11000, 137000, 19571.4286), 'LANDED_COST_GROUP_SUM'),
 ('일부만 나눴는데 배분 완료로 적음', PART.format(7000, 133000, 19000) + " UPDATE SCM_LANDED_COST_CHARGE SET CHARGE_STATUS_CD = 'ALLOCATED', ALLOCATED_AT = '2026-11-28 10:00:00' WHERE EVIDENCE_LINE_SN = 2;", 'LANDED_COST_GROUP_SUM'),
 ('다른 발주의 운송비를 원가에 넣음', PART.format(7000, 133000, 19000) + " UPDATE SCM_LANDED_COST_CHARGE SET PURCHASE_ORDER_ID = 2 WHERE EVIDENCE_LINE_SN = 2;", 'LANDED_COST_CHARGE_REF'),
 ('다 도착하고 원가도 확정했는데 3천 원이 남음', PART.format(7000, 133000, 19000) + " UPDATE SCM_RECEIPT_COST SET COST_STATUS_CD = 'CONFIRMED', CONFIRMED_AT = '2026-11-28 10:00:00' WHERE RECEIPT_LINE_ID = 2;", 'NOTICE_LANDED_COST_LEFT')]
GOOD.append(('원가를 확정하기 전에 도착한 몫만 나눔', PART.format(7000, 133000, 19000)))
# ---- 정산, 협력사 반환과 서로 지움, 운영자재 이동, 계좌의 남은 빈 곳 (V156~V159, D23-45)
ST = 'SCM_SETTLEMENT_'
X = lambda t, s, w: f'UPDATE {t} SET {s} WHERE {w};'
P2 = lambda s: X('SCM_SUPPLIER_PAYMENT', s, 'SUPPLIER_PAYMENT_ID = 2')
LATE_TWICE = LATE % 2 + ' ' + (LATE % 2).replace('VALUES (9, \'SP2701-0009\'', 'VALUES (10, \'SP2701-0010\'')
CHG = "INSERT INTO SYS_DATA_CHANGE_LOG (LOGGED_AT, TARGET_TABLE_NM, TARGET_ROW_ID, CHANGED_COLUMN_JSON, CHANGE_CHANNEL_CD, CREATED_BY_TYPE_CD, CREATED_BY) VALUES ('%s', 'SCM_SUPPLIER', 92, JSON_ARRAY('CONTACT_JSON_ENC'), 'SCREEN', 'ADMIN', '9');"
EST = lambda rq, ap, no="'Q-2026-11'": ("UPDATE SCM_RECEIPT_COST SET LANDED_COST_JSON = JSON_OBJECT('DOMESTIC_FREIGHT', JSON_OBJECT('금액', 7000, '추정', JSON_OBJECT('문서종류', 'QUOTE', '문서번호', %s, '파일번호', 'est/1', '지문', 'ab', '요청관리자', %s, '승인관리자', %s, '승인일시', '2026-11-27 10:00:00'))), LANDED_COST_AMT = 7000, TOTAL_COST_AMT = 133000, CONFIRMED_UNIT_COST_AMT = 19000 WHERE RECEIPT_LINE_ID = 2;" % (no, rq, ap))
CLOSE11 = X(ST + 'MONTHLY_CLOSING', "SETTLEMENT_CLOSING_STATUS_CD = 'CLOSED', CLOSED_AT = '2026-12-05 16:00:00', CLOSED_BY_ADMIN_USER_ID = 12, OPEN_DIFFERENCE_CNT = 0", 'SETTLEMENT_CLOSING_ID = 2')
EV = '\'{"fileRef": "bank/1", "sha256": "ab", "receivedAmt": %d, "receivedAt": "2026-12-20T10:00:00", "companyAccountCd": "OPERATING"}\''
RF = ("INSERT INTO SCM_PURCHASE_LEDGER (PURCHASE_LEDGER_ID, LEDGER_KEY_VAL, PURCHASE_LEDGER_EVENT_CD, SUPPLIER_VENDOR_ID, PURCHASE_ORDER_LINE_ID, LEDGER_QTY, CURRENCY_CD, FOREIGN_AMT, KRW_AMT, OCCURRED_AT, SUBCONTRACT_ACT_APPLIED_YN, BANK_EVIDENCE_JSON, CREATED_BY_TYPE_CD, CREATED_BY) "
      "VALUES (900, 'SUPPLIER_REFUND:OPERATING:OP20261220-0001', 'SUPPLIER_REFUND', 92, 9001, 0, 'KRW', 10000, 10000, '2026-12-20 10:00:00', 'Y', " + EV + ", 'ADMIN', '9');")
RF_REV = " INSERT INTO SCM_PURCHASE_LEDGER (LEDGER_KEY_VAL, PURCHASE_LEDGER_EVENT_CD, SUPPLIER_VENDOR_ID, PURCHASE_ORDER_LINE_ID, LEDGER_QTY, CURRENCY_CD, FOREIGN_AMT, KRW_AMT, OCCURRED_AT, SUBCONTRACT_ACT_APPLIED_YN, ORIGINAL_PURCHASE_LEDGER_ID, CREATED_BY_TYPE_CD, CREATED_BY) VALUES ('CORRECTION:900', 'CORRECTION', 92, 9001, 0, 'KRW', -10000, -10000, '2026-12-21 10:00:00', 'Y', 900, 'ADMIN', '9');"
NET9 = " INSERT INTO SCM_SUPPLIER_PAYMENT (SUPPLIER_PAYMENT_ID, SUPPLIER_PAYMENT_NO, SUPPLIER_VENDOR_ID, SUPPLIER_PAYMENT_TYPE_CD, CURRENCY_CD, PAYMENT_FOREIGN_AMT, LEDGER_TOTAL_KRW_AMT, SUBCONTRACT_ACT_APPLIED_YN, AGREED_PAYMENT_DT, PAYMENT_MEANS_CD, CREATED_BY_TYPE_CD, CREATED_BY) VALUES (9, 'SP2612-0009', 92, 'NETTING', 'KRW', 0, 0, 'Y', '2026-12-30', 'BANK_TRANSFER', 'SYSTEM', 'TEST'); UPDATE SCM_PURCHASE_LEDGER SET SUPPLIER_PAYMENT_ID = 9 WHERE LEDGER_KEY_VAL IN ('SUPPLIER_REFUND:OPERATING:OP20261220-0001', 'CORRECTION:900');"
# 운영자재 이동: 이천 현재고 1번에서 부산 새 현재고 9번으로. mv(현재고, 사유, 키, 수량)
STOCK9 = "INSERT INTO INV_SUPPLY_STOCK (SUPPLY_STOCK_ID, WAREHOUSE_ID, SUPPLY_ITEM_ID, NORMAL_QTY, CREATED_BY_TYPE_CD, CREATED_BY) VALUES (9, 2, 701, 0, 'SYSTEM', 'TEST'); "
def mv(stk, rs, key, n, rev='NULL', day='2026-12-24', extra=('', '')):
    cp = {'TRANSFER_OUT': 9, 'TRANSFER_IN': 1}.get(rs, 'NULL')
    return (f"INSERT INTO INV_SUPPLY_LEDGER (SUPPLY_STOCK_ID, SUPPLY_LEDGER_REASON_CD, LEDGER_KEY_VAL, BUSINESS_DT, NORMAL_DELTA_QTY, STOCK_TRANSFER_NO, COUNTERPART_SUPPLY_STOCK_ID, REVERSED_SUPPLY_LEDGER_ID{extra[0]}, CREATED_BY_TYPE_CD, CREATED_BY) VALUES ({stk}, '{rs}', '{key}', '{day}', {n}, 'TF261226-0001', {cp}, {rev}{extra[1]}, 'ADMIN', '21'); "
            f"UPDATE INV_SUPPLY_STOCK SET NORMAL_QTY = NORMAL_QTY + ({n}) WHERE SUPPLY_STOCK_ID = {stk}; ")
SENT = STOCK9 + mv(1, 'TRANSFER_OUT', 'TRANSFER_OUT:TF261226-0001', -100); GOT = lambda n, k: mv(9, 'TRANSFER_IN', 'TRANSFER_IN:TF261226-0001:' + k, n)
PO = ST + 'PG_PAYOUT'; NEG2 = lambda how: X(PO, f"APPROVED_AMT = 0, CANCELED_AMT = 109000, FEE_TOTAL_AMT = -2398, FEE_VAT_TOTAL_AMT = -218, TRANSACTION_CNT = 1, EXPECTED_PAYOUT_AMT = 0, SHORTFALL_AMT = -106602, NEGATIVE_SETTLEMENT_METHOD_CD = '{how}', NEGATIVE_SETTLEMENT_BASIS_JSON = JSON_OBJECT('contractNo', 'C-1', 'contractVersion', '3', 'clauseNo', '7-2')", 'PG_PAYOUT_ID = 2') + ' ' + X(ST + 'PG_TRANSACTION', 'PG_PAYOUT_ID = 3', 'PG_TRANSACTION_ID = 4')
PO3 = "INSERT INTO SCM_SETTLEMENT_PG_PAYOUT (PG_PAYOUT_ID, EXTERNAL_VENDOR_ID, PG_MID_VAL, PAYOUT_DT, PG_PAYOUT_STATUS_CD, EXPECTED_PAYOUT_AMT, APPROVED_AMT, CANCELED_AMT, FEE_TOTAL_AMT, FEE_VAT_TOTAL_AMT, TRANSACTION_CNT, CARRIED_IN_AMT, HELD_CHANGE_AMT, HELD_BALANCE_AMT, CREATED_BY_TYPE_CD, CREATED_BY) VALUES (3, 71, 'monowave01', '2026-12-02', 'EXPECTED', %d, 718000, 0, 15796, 1436, 1, %d, 0, 0, 'BATCH', 'TEST'); "
BREAK += [('송금 기록이 실패뿐인데 지급 완료', P2("TRANSFER_ATTEMPT_JSON = JSON_ARRAY(JSON_OBJECT('transferReferenceNo', 'SP2611-0001', 'result', 'FAILED'))"), 'PAYMENT_PAID_ATTEMPT'),
 ('송금 기록이 목록이 아님', P2("TRANSFER_ATTEMPT_JSON = JSON_OBJECT('transferReferenceNo', 'SP2611-0001', 'result', 'PAID')"), 'PAYMENT_PAID_ATTEMPT'),
 ('지연 이자 1,600원을 16,000원으로', PAID_LATE + LATE.replace(', 1600,', ', 16000,') % 2, 'NOTICE_LATE_INTEREST_AMT'), ('한 지급에 지연 이자가 두 번', PAID_LATE + LATE_TWICE, 'LATE_INTEREST_TWICE'),
 ('열흘 전에 바뀐 연락처로 계좌를 확인', CHG % '2026-11-30 10:00:00', 'BANK_ACCOUNT_CONTACT_HOLD'), ('버전 2 없이 버전 3', A % ('ACCOUNT_VER = 3', 3), 'BANK_ACCOUNT_VERSION_GAP'),
 ('승인하기 전부터 쓴 계좌', A % ("APPLY_START_AT = '2026-09-03 11:00:00'", 4), 'BANK_ACCOUNT_DATE_ORDER'), ('끝나기 전에 파기', PURGE2 + A % ("PII_PURGED_AT = '2026-12-01 04:00:00'", 2), 'BANK_ACCOUNT_DATE_ORDER'),
 ('없는 은행 코드', A % ("BANK_CD = 'NO_SUCH_BANK'", 4), 'BANK_ACCOUNT_BANK_CODE'),
 ('확인을 마쳤는데 등록 상태', A % ("SUPPLIER_BANK_ACCOUNT_STATUS_CD = 'REGISTERED', APPROVED_BY_ADMIN_USER_ID = NULL, APPROVED_AT = NULL, APPLY_START_AT = NULL", 3), 'NOTICE_BANK_ACCOUNT_LEFT_REGISTERED'),
 ('운임 추정을 넣은 사람이 승인', EST(9, 9), 'LANDED_ESTIMATE_APPROVAL'), ('승인 없는 운임 추정', EST(9, 'NULL'), 'LANDED_ESTIMATE_APPROVAL'), ('없는 관리자가 승인한 추정', EST(9, 0), 'LANDED_ESTIMATE_APPROVAL'), ('승인 일시가 빈 글자', EST(9, 12).replace("'2026-11-27 10:00:00'", "''"), 'LANDED_ESTIMATE_APPROVAL'),
 ('0원으로 적은 추정', EST(9, 12).replace("'금액', 7000", "'금액', 0").replace('LANDED_COST_AMT = 7000, TOTAL_COST_AMT = 133000, CONFIRMED_UNIT_COST_AMT = 19000', 'LANDED_COST_AMT = 0, TOTAL_COST_AMT = 126000, CONFIRMED_UNIT_COST_AMT = 18000'), 'LANDED_ESTIMATE_APPROVAL'),
 ('연락처를 확인한 때가 요청 열흘 전', A % ("VERIFICATION_CONTACT_CONFIRMED_AT = '2026-11-30 10:00:00'", 3), 'BANK_ACCOUNT_CONTACT_HOLD'), ('견적서 번호가 없는 추정', EST(9, 12, 'NULL'), 'LANDED_ESTIMATE_DOCUMENT'), ('견적서 번호가 공백뿐', EST(9, 12, "'   '"), 'LANDED_ESTIMATE_DOCUMENT'),
 ('추정이 남은 달을 마감', EST(9, 12) + CLOSE11, 'LANDED_ESTIMATE_CLOSED'), ('월 원가가 추정인데 마감', X(ST + 'ITEM_MONTHLY_COST', "COST_BASIS_STATUS_CD = 'ESTIMATED'", 'ITEM_MONTHLY_COST_ID = 2') + CLOSE11, 'LANDED_ESTIMATE_CLOSED'),
 ('은행에는 9천 원이 왔는데 1만 원을 돌려받음', RF % 9000, 'SUPPLIER_REFUND_RECEIVED'), ('돌려받은 1만 원만 담은 서로 지움', RF % 11000 + NET9, 'PAYMENT_LEDGER_SUM'),
 ('100장을 보내고 101장을 받음', SENT + GOT(60, 'a') + GOT(41, 'b'), 'SUPPLY_TRANSFER'), ('보내지 않은 이동을 받음', STOCK9 + GOT(10, 'a'), 'SUPPLY_TRANSFER'),
 ('세트 비율의 합이 99', X('SCM_SET_COST_ALLOCATION', 'ALLOCATION_RT = 59', 'COMPONENT_SKU_ID = 7'), 'SET_COST_RATIO'), ('끝수를 받는 낱개가 없음', X('SCM_SET_COST_ALLOCATION', "REMAINDER_ABSORB_YN = 'N'", 'COMPONENT_SKU_ID = 7'), 'SET_COST_RATIO'),
 ('차변이 대변보다 1원 많음', X(ST + 'JOURNAL_SUMMARY', 'JOURNAL_AMT = 334001', 'JOURNAL_SUMMARY_ID = 1'), 'SETTLE_JOURNAL_BALANCE'),
 ('앞 달 행이 있는데 잇지 않음', "INSERT INTO SCM_SETTLEMENT_MONTHLY_BALANCE (BALANCE_YM, BALANCE_TYPE_CD, SETTLEMENT_CLOSING_ID, OPENING_BALANCE_AMT, CLOSING_BALANCE_AMT, LEDGER_TOTAL_AMT, LEDGER_ROW_CNT, CALCULATED_AT, CREATED_BY_TYPE_CD, CREATED_BY) VALUES ('202612', 'DEPOSIT', 2, 1, 1, 0, 0, '2027-01-01 05:35:00', 'BATCH', 'TEST');", 'SETTLE_BALANCE_CHAIN'),
 ('다음 달 월초 수량이 앞 달 월말보다 1개 많음', "INSERT INTO SCM_SETTLEMENT_ITEM_MONTHLY_COST (COST_YM, SKU_ID, COST_BASIS_STATUS_CD, AVERAGE_UNIT_COST_AMT, OPENING_QTY, OPENING_AMT, INBOUND_QTY, INBOUND_AMT, SOLD_QTY, COST_OF_GOODS_SOLD_AMT, OTHER_OUT_QTY, OTHER_OUT_AMT, CLOSING_QTY, IN_TRANSIT_QTY, CLOSING_AMT, CALCULATED_AT, CREATED_BY_TYPE_CD, CREATED_BY) VALUES ('202612', 1, 'CONFIRMED', 98000, 38, 3626000, 0, 0, 0, 0, 0, 0, 38, 0, 3626000, '2027-01-01 05:30:30', 'BATCH', 'TEST');", 'SETTLE_ITEM_COST_CARRY'),
 ('월 매출의 원가가 원장보다 1원 많음', X(ST + 'MONTHLY_REVENUE', 'COST_AMT = 98001', 'MONTHLY_REVENUE_ID = 1'), 'SETTLE_REVENUE_SUM'), ('원장의 한 줄이 다른 채널로 바뀜', X(ST + 'REVENUE_LEDGER', "SALES_CHANNEL_CD = 'PC'", 'REVENUE_LEDGER_ID = 1'), 'SETTLE_REVENUE_SUM'),
 ('1벌을 판 매출에서 2벌을 반품', X(ST + 'REVENUE_LEDGER', 'RECOGNIZED_QTY = -2', 'REVENUE_LEDGER_ID = 3'), 'SETTLE_RETURN_QTY'),
 ('PG 승인 합계가 건별 합보다 1원 많음', X(PO, 'APPROVED_AMT = 718001, EXPECTED_PAYOUT_AMT = 595603', 'PG_PAYOUT_ID = 2'), 'SETTLE_PG_PAYOUT_SUM'),
 ('따로 보내기로 한 모자란 돈을 다음 지급에서도 뺌', PO3 % (595602, -106602) + NEG2('SEPARATE_BILLING'), 'SETTLE_PG_SHORTFALL_ONCE'), ('이월하기로 한 모자란 돈을 빼지 않음', PO3 % (702204, 0) + NEG2('CARRY_OVER'), 'SETTLE_PG_SHORTFALL_ONCE'),
 ('맡아 둔 돈의 잔액이 늘어난 만큼 늘지 않음', X(PO, 'HELD_CHANGE_AMT = 50000, EXPECTED_PAYOUT_AMT = 545602', 'PG_PAYOUT_ID = 2'), 'SETTLE_PG_HELD'),
 ('앞 달에 넘긴 1만 원을 9천 원만 뺌', X(ST + 'AFFILIATE_PAYOUT', 'CARRIED_IN_AMT = -9000, PAYABLE_AMT = 31000, NET_PAYOUT_AMT = 30010', 'AFFILIATE_PAYOUT_ID = 3'), 'SETTLE_AFFILIATE_CARRY'),
 ('은행 입금이 PG 지급보다 1원 적음', X(ST + 'BANK_TRANSACTION', 'TRANSACTION_AMT = 433253', 'BANK_TRANSACTION_ID = 1'), 'SETTLE_BANK_MATCH_AMT')]
GOOD += [('석 달 전에 바뀐 연락처로 계좌를 확인', CHG % '2026-09-10 10:00:00'), ('다른 관리자가 승인한 운임 추정, 달은 가마감', EST(9, 12)),
 ('돌려받은 돈과 되돌린 행을 서로 지움', RF % 11000 + RF_REV + NET9),
 ('이동 100장을 60, 35장 받고 5장 분실 정리', SENT + GOT(60, 'a') + GOT(35, 'b') + GOT(5, 'loss') + mv(9, 'STOCKTAKE_ADJUSTMENT', 'STOCKTAKE_ADJUSTMENT:TF261226-0001', -5, extra=(", STOCK_EXCEPTION_ID, REQUESTED_BY_ADMIN_USER_ID, APPROVAL_THRESHOLD_QTY, ADJUSTMENT_DETAIL_REASON_CD", ", (SELECT MIN(STOCK_EXCEPTION_ID) FROM INV_STOCK_EXCEPTION), 21, 10, 'TRANSFER_LOSS'"))),
 ('아직 40장이 이동 중', SENT + GOT(60, 'a')), ('받기 전에 이동을 취소', SENT + mv(1, 'TRANSFER_OUT', 'REVERSAL:TF261226-0001', 100, '(SELECT x FROM (SELECT MAX(SUPPLY_LEDGER_ID) x FROM INV_SUPPLY_LEDGER) z)', extra=(', REASON_NOTE_CN', ", '보내지 않기로 함'"))),
 ('모자란 PG 돈을 다음 지급에서 한 번 뺌', PO3 % (595602, -106602) + NEG2('CARRY_OVER'))]
CL = lambda s: X('SCM_CARGO_LOSS_CLAIM', s, 'CARGO_LOSS_CLAIM_ID = 1')
BREAK += [('원장에는 84만 원인데 청구에는 90만 원을 받았다고 적음 (L-6)', CL('RECEIVED_KRW_AMT = 900000'), 'CARGO_CLAIM_RECEIVED'), ('잃은 상품의 합이 청구액보다 1달러 적음', CL("LOSS_ITEM_JSON = JSON_SET(LOSS_ITEM_JSON, '$[0].claimForeignAmt', 1239)"), 'CARGO_CLAIM_ITEMS'),
 ('다른 선적의 상품을 잃었다고 적음', CL("LOSS_ITEM_JSON = JSON_SET(LOSS_ITEM_JSON, '$[0].cargoShipmentItemId', 999)"), 'CARGO_CLAIM_ITEMS'), ('보험금을 포워더에게 청구', CL('COUNTERPARTY_VENDOR_ID = 93'), 'CARGO_CLAIM_COUNTERPARTY'),
 ('원장에는 600달러인데 청구에는 610달러를 받았다고 적음', CL('RECEIVED_FOREIGN_AMT = 610'), 'CARGO_CLAIM_RECEIVED'), ('수수료 1만 원을 9천 원으로 적음', X('SCM_SETTLEMENT_ADJUSTMENT_LEDGER', 'ADJUSTMENT_AMT = 9000', 'ADJUSTMENT_LEDGER_ID = 4'), 'CARGO_CLAIM_BANK'),
 ('맞춘 입금이 없는 회수 줄', "DELETE FROM SCM_SETTLEMENT_BANK_TRANSACTION WHERE BANK_TRANSACTION_ID = 4;", 'CARGO_CLAIM_BANK'), ('달러 청구인데 유로로 받았다고 적음', X('SCM_SETTLEMENT_ADJUSTMENT_LEDGER', "CURRENCY_CD = 'EUR'", 'ADJUSTMENT_LEDGER_ID = 3'), 'CARGO_CLAIM_CURRENCY'),
 ('600달러를 60달러로 적음', X('SCM_SETTLEMENT_ADJUSTMENT_LEDGER', 'FOREIGN_AMT = -60', 'ADJUSTMENT_LEDGER_ID = 3'), 'CARGO_CLAIM_RATE'),
 ('견줄 고시 환율이 없음', X('SCM_SETTLEMENT_ADJUSTMENT_LEDGER', "OCCURRED_AT = '2026-10-01 10:00:00'", 'ADJUSTMENT_LEDGER_ID = 3'), 'CARGO_CLAIM_RATE')]
def CP(t, pk, src, **k):
    # 행 하나를 베껴 칸 몇 개만 바꿔 넣는다
    body = next(b for f in VN.vfiles() for b in re.findall(r'CREATE TABLE ' + t + r' \((.*?)\n\)', open(f, encoding='utf8').read(), re.S))
    cs = [c for c, r in re.findall(r'^  ([A-Z][A-Z0-9_]+) (.*)$', body, re.M) if c not in ('CONSTRAINT', 'PRIMARY', 'UNIQUE', 'KEY', pk) and ' GENERATED ' not in r]
    return f"INSERT INTO {t} ({', '.join(cs)}) SELECT {', '.join(str(k.get(c, c)) for c in cs)} FROM {t} WHERE {pk} = {src};"


# 23번이 넣어 보고 걸리지 않는다고 알린 것 (docs/db/2-4차검증/20_정산_매일확인_빈곳.md)
RL, MR, AL, RN = [ST + x for x in ('REVENUE_LEDGER', 'MONTHLY_REVENUE', 'ADJUSTMENT_LEDGER', 'RECONCILIATION_RUN')]
R1, R3, IC1 = 'REVENUE_LEDGER_ID = 1', 'REVENUE_LEDGER_ID = 3', 'ITEM_MONTHLY_COST_ID = 1'
FIX = lambda amt, key="'CORRECT:1'", org=1: CP(AL, 'ADJUSTMENT_LEDGER_ID', 1, LEDGER_KEY_VAL=key, ADJUSTMENT_AMT=amt, CORRECTION_YN="'Y'", ORIGINAL_ADJUSTMENT_LEDGER_ID=org)
BREAK += [('같은 PG 지급을 입금 두 줄과 맞춤', CP(ST + 'BANK_TRANSACTION', 'BANK_TRANSACTION_ID', 1, BANK_TRANSACTION_NO="'T-1'"), 'SETTLE_BANK_PAYOUT_TWICE'),
 ('조정 30만 원을 20만 원만 되돌림', FIX(-200000), 'SETTLE_ADJUST_REVERSAL'), ('되돌림이 같은 부호라 두 배가 됨', FIX(300000), 'SETTLE_ADJUST_REVERSAL'),
 ('되돌린 것을 다시 되돌림', FIX(-300000) + ' SET @c = LAST_INSERT_ID(); ' + FIX(300000, "'CORRECT:2'", '@c'), 'SETTLE_ADJUST_REVERSAL'),
 ('손실 172만 원보다 많은 180만 원을 회수', CP(AL, 'ADJUSTMENT_LEDGER_ID', 3, LEDGER_KEY_VAL="'T:REC'", ADJUSTMENT_AMT=-1800000, SOURCE_TABLE_NM='NULL', SOURCE_ROW_ID='NULL'), 'SETTLE_LOSS_OVER_RECOVERY'),
 ('1벌을 반품했는데 2벌 값을 뺌', X(RL, 'GROSS_SALES_AMT = -218000, NET_REVENUE_AMT = -218000, SUPPLY_REVENUE_AMT = -208091', R3), 'SETTLE_RETURN_PAIR'),
 ('다른 주문 상품의 매출에서 반품을 뺌', X(RL, 'ORIGINAL_REVENUE_LEDGER_ID = 1', R3), 'SETTLE_RETURN_PAIR'), ('원래 달이 원래 행의 달과 다름', X(RL, "ORIGINAL_RECOGNITION_YM = '202610'", R3), 'SETTLE_RETURN_PAIR'),
 ('반품을 다시 반품', CP(RL, 'REVENUE_LEDGER_ID', 3, LEDGER_KEY_VAL="'RETURN:99'", ORIGINAL_REVENUE_LEDGER_ID=3), 'SETTLE_RETURN_PAIR'),
 ('원가가 단가 × 수량과 다름', X(RL, 'COST_AMT = 90000', R1), 'SETTLE_LEDGER_COST'), ('매출 단가가 그 달 품목 원가와 다름', X(RL, 'UNIT_COST_AMT = 90000, COST_AMT = 90000', R1), 'SETTLE_LEDGER_COST'),
 ('과세 상품인데 부가세 0원', X(RL, 'VAT_AMT = 0, SUPPLY_REVENUE_AMT = 334000', R1), 'SETTLE_LEDGER_VAT'), ('12월에 배송 완료했는데 11월 매출', X(RL, "OCCURRED_AT = '2026-12-02 13:40:00'", R1), 'SETTLE_LEDGER_MONTH'),
 ('마감하지 않은 9월의 매출을 11월에 적음', X(RL, "OCCURRED_AT = '2026-09-12 13:40:00'", R1), 'SETTLE_LEDGER_MONTH'),
 ('마감한 10월에 매출을 더 넣음', CP(RL, 'REVENUE_LEDGER_ID', 1, LEDGER_KEY_VAL="'RECOGNIZE:T'", RECOGNITION_YM="'202610'", ORIGINAL_RECOGNITION_YM="'202610'", OCCURRED_AT="'2026-10-12 10:00:00'"), 'SETTLE_CLOSED_MONTH_ADDED'),
 ('총액과 할인을 1만 원씩 함께 부풀림', X(MR, 'GROSS_SALES_AMT = 369000, DISCOUNT_AMT = 30000', '1=1'), 'SETTLE_REVENUE_DETAIL'), ('월 매출의 반품액이 원장과 다름', X(MR, 'RETURN_REVENUE_AMT = -10000', '1=1'), 'SETTLE_REVENUE_DETAIL'),
 ('운임이 배분 표와 다름', X(RL, 'FREIGHT_COST_AMT = 9148', R1), 'SETTLE_LEDGER_FREIGHT'), ('배송 중 운임의 잔액이 배분 표와 다름', X(ST + 'MONTHLY_BALANCE', 'EARNED_AMT = 9300, CLOSING_BALANCE_AMT = 3500, LEDGER_TOTAL_AMT = 3500', "BALANCE_TYPE_CD = 'UNRECOGNIZED_FREIGHT'"), 'SETTLE_FREIGHT_BALANCE'),
 ('매출원가가 원장과 1만 원 다름', X(ST + 'ITEM_MONTHLY_COST', 'COST_OF_GOODS_SOLD_AMT = 108000, CLOSING_AMT = 3616000', IC1), 'SETTLE_ITEM_COST_LEDGER'), ('판 수량이 원장과 다름', X(ST + 'ITEM_MONTHLY_COST', 'SOLD_QTY = 2, OTHER_OUT_QTY = 1', IC1), 'SETTLE_ITEM_COST_LEDGER'),
 ('평균 단가가 월초 + 입고와 다름', X(ST + 'ITEM_MONTHLY_COST', 'AVERAGE_UNIT_COST_AMT = 49000', IC1), 'SETTLE_ITEM_COST_LEDGER'),
 ('전기 자료의 매출을 양쪽에 1만 원씩 부풀림', X(ST + 'JOURNAL_SUMMARY', 'JOURNAL_AMT = JOURNAL_AMT + 10000', 'JOURNAL_SUMMARY_ID IN (1, 2)'), 'SETTLE_JOURNAL_SOURCE'),
 ('열린 차이가 있는데 0건으로 적고 마감', CLOSE11, 'SETTLE_CLOSE_OPEN_DIFF'),
 ('10월을 다시 열어 둔 채 11월을 마감', X(ST + 'MONTHLY_CLOSING', "SETTLEMENT_CLOSING_STATUS_CD = 'PRE_CLOSED', CLOSED_AT = NULL, CLOSED_BY_ADMIN_USER_ID = NULL, OPEN_DIFFERENCE_CNT = NULL, HANDED_OVER_AT = NULL, HANDED_OVER_BY_ADMIN_USER_ID = NULL, CLOSE_CANCEL_CNT = 1, CLOSE_CANCEL_REASON_CN = '다시 봄'", 'SETTLEMENT_CLOSING_ID = 1') + ' ' + CLOSE11, 'SETTLE_CLOSE_ORDER'),
 ('새 대사가 끝났는데 앞 대사를 대체하지 않음', CP(RN, 'SETTLEMENT_RUN_ID', 4, RUN_SN=2), 'SETTLE_RUN_SUPERSEDE'),
 ('앞선 대사로 대체됨', CP(RN, 'SETTLEMENT_RUN_ID', 4, RUN_SN=2) + ' SET @r = LAST_INSERT_ID(); ' + X(RN, 'SUPERSEDED_BY_SETTLEMENT_RUN_ID = 4', 'SETTLEMENT_RUN_ID = @r'), 'SETTLE_RUN_SUPERSEDE'),
 ('차이 건수가 실제 행과 다름', X(RN, 'DIFFERENCE_CNT = 1', 'SETTLEMENT_RUN_ID = 4'), 'SETTLE_RUN_DIFF_CNT'),
 ('월 부가세가 10%가 아님', X(ST + 'MONTHLY_VAT', 'VAT_AMT = 53000, ISSUED_VAT_AMT = 95545', "VAT_EVIDENCE_TYPE_CD = 'CARD_SLIP'"), 'SETTLE_VAT_RATE'),
 ('제휴 수수료가 매출 × 율과 다름', X(ST + 'AFFILIATE_PAYOUT', 'COMMISSION_AMT = 90000, PAYABLE_AMT = 90000, NET_PAYOUT_AMT = 97000', 'AFFILIATE_PAYOUT_ID = 4'), 'SETTLE_AFFILIATE_CALC'),
 ('개인 제휴처인데 소득세를 떼지 않음', X(ST + 'AFFILIATE_PAYOUT', 'INCOME_TAX_AMT = 0, LOCAL_INCOME_TAX_AMT = 0, NET_PAYOUT_AMT = 30000', 'AFFILIATE_PAYOUT_ID = 3'), 'SETTLE_AFFILIATE_CALC')]
JS_ = lambda k, v: CL(f"LOSS_ITEM_JSON = JSON_SET(LOSS_ITEM_JSON, '$[0].{k}', {v})")
AGAIN = lambda **k: CP('SCM_CARGO_LOSS_CLAIM', 'CARGO_LOSS_CLAIM_ID', 1, **{**dict(CARGO_LOSS_CLAIM_NO="'LC2612-0009'", LOSS_CLAIM_STATUS_CD="'DECIDED'", RECEIVED_FOREIGN_AMT=0, RECEIVED_KRW_AMT=0), **k})
BREAK += [('실은 수량보다 많이 잃었다고 청구', JS_('lostQty', 100000), 'CARGO_CLAIM_LOST_QTY'), ('잃은 수량이 0', JS_('lostQty', 0), 'CARGO_CLAIM_LOST_QTY'), ('없는 손실 줄을 가리킴', JS_('adjustmentLedgerId', 9999), 'CARGO_CLAIM_LOSS_LINE'),
 ('손실이 아닌 줄(10월 조정)을 가리킴', JS_('adjustmentLedgerId', 1), 'CARGO_CLAIM_LOSS_LINE'), ('같은 손실로 보험금을 두 번 청구', AGAIN(), 'CARGO_CLAIM_TWICE'), ('회수 줄이 다른 손실에서 뺌', X('SCM_SETTLEMENT_ADJUSTMENT_LEDGER', 'ORIGINAL_ADJUSTMENT_LEDGER_ID = 1', 'ADJUSTMENT_LEDGER_ID = 3'), 'CARGO_CLAIM_RECOVERY_LINE'),
 ('600달러의 원화가 열 배', X('SCM_SETTLEMENT_ADJUSTMENT_LEDGER', 'ADJUSTMENT_AMT = -8400000', 'ADJUSTMENT_LEDGER_ID = 3'), 'CARGO_CLAIM_RATE')]
GOOD += [('같은 손실의 관세 환급을 관세사에게 따로 청구', AGAIN(LOSS_CLAIM_TYPE_CD="'DUTY_REFUND'", COUNTERPARTY_VENDOR_ID=94)),
 ('취소한 뒤 같은 손실을 다시 청구', AGAIN(LOSS_CLAIM_STATUS_CD="'CANCELED'", CLOSED_AT="'2026-12-09 10:00:00'", CLOSE_REASON_CN="'잘못 만듦'"))]
RQ = ST + 'ADJUSTMENT_REQUEST'
BREAK += [('승인된 요청은 30만 원인데 원장은 다름', X(RQ, 'ADJUSTMENT_AMT = 290000', 'ADJUSTMENT_REQUEST_ID = 1'), 'ADJUST_REQUEST_SAME'), ('원장의 승인자와 요청의 판단자가 다름', X(RQ, 'DECIDED_BY_ADMIN_USER_ID = 1', 'ADJUSTMENT_REQUEST_ID = 1'), 'ADJUST_REQUEST_SAME'),
 ('요청 없이 승인된 원장 줄', FIX(-300000), 'ADJUST_REQUEST_REQUIRED'), ('제휴 지급 완료인데 이체 번호가 다름', X(ST + 'BANK_TRANSACTION', "TRANSFER_REFERENCE_NO = 'AF2610-0009'", 'BANK_TRANSACTION_ID = 5'), 'SETTLE_AFFILIATE_PAID'),
 ('제휴 지급 완료인데 맞춘 출금이 없음', 'DELETE FROM SCM_SETTLEMENT_BANK_TRANSACTION WHERE BANK_TRANSACTION_ID = 5;', 'SETTLE_AFFILIATE_PAID')]
GUARD = re.compile(r'FROM (\w+) WHERE (\w+) IS NOT NULL\) THEN SIGNAL')
read = lambda f: open(f, encoding='utf-8').read()
fail = []


def bad(x): fail.append(x); print('   ×', x)


def columns(fs):
    with tempfile.TemporaryDirectory() as d:
        for f in fs: shutil.copy(f, d)
        return TS.migration_columns(d)


def load(m, db, fs):
    for f in fs:
        _o, e = m.run(read(f), db=db)
        if e: return f'{os.path.basename(f)}: {e[0]}'


def prints(m, db, tabs):
    # 표마다 행 수와 모든 칸의 확인 값. 소수 자리만 늘어난 칸은 같은 값으로 본다
    o, _ = m.run(f"SELECT TABLE_NAME, COLUMN_NAME, DATA_TYPE FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = '{db}' AND GENERATION_EXPRESSION = '' ORDER BY TABLE_NAME, ORDINAL_POSITION;", db=db)
    cols = {}
    for ln in o.splitlines():
        t, c, ty = ln.split('\t')
        if t in tabs and c in tabs[t]: cols.setdefault(t, []).append(f"HEX({c})" if 'binary' in ty or 'blob' in ty else f'CAST({c} AS DECIMAL(40,10))' if ty == 'decimal' else f'CAST({c} AS CHAR)')
    q = ''.join(f"SELECT '{t}', COUNT(*), COALESCE(SUM(CONV(LEFT(SHA2(CONCAT_WS('|', {', '.join(f'COALESCE({c}, CHAR(1))' for c in cs)}), 256), 12), 16, 10)), 0) FROM {t};\n" for t, cs in sorted(cols.items()))
    o, e = m.run('SET NAMES utf8mb4;\n' + q, db=db)
    if e: bad(f'확인 값을 구하지 못함: {e[0]}')
    return {x.split('\t')[0]: tuple(x.split('\t')[1:]) for x in o.splitlines()}


def upgrade(m, db, fs):
    log = []; pre = [f for f in fs if N.vno(f) < FIRST]; new = [f for f in fs if FIRST <= N.vno(f) <= LAST]
    e = load(m, db, pre)
    if e: return bad('V135까지 만들지 못함: ' + e)
    have = columns(pre); sql, n, _w, _m, _l = VN.rows_sql(have)
    _o, e = m.run(sql, db=db, force=True)
    if e: return bad(f'V135 DB에 테스트 행을 넣지 못함: {e[0]}')
    print(f'가. V135까지의 DB에 테스트 행 {n}개')
    touched = {t for f in new for t in re.findall(r'^(?:INSERT INTO|UPDATE) (\w+)', read(f), re.M)}
    base = None
    for f in new:
        s = read(f); name = os.path.basename(f); g = GUARD.findall(s)
        if g:
            cnt = {f'{t}.{c}': int(m.run(f'SELECT COUNT(*) FROM {t} WHERE {c} IS NOT NULL;', db=db)[0] or 0) for t, c in g}
            before = m.run('SHOW TABLES;', db=db)[0]; _o, e = m.run(s, db=db)
            if any(cnt.values()):
                if e and 'has rows before' in e[0] and m.run('SHOW TABLES;', db=db)[0] == before: print(f'   ○ {name}: 기다리던 칸에 값 {sum(cnt.values())}개가 있어 만들지 않고 멈춤')
                else: bad(f'{name}: 기다리던 칸에 값이 있는데 멈추지 않음 ({e[:1]})')
            else: bad(f'{name}: 멈추는 시험에 쓸 값이 테스트 행에 없음')
            # 값을 비운다. 비우면 CHECK에 걸리는 행은 지운다 (그 행은 뒤 표가 있어야만 생기는 행이다)
            gone = 0
            for t, c in g:   # IGNORE: CHECK에 걸리는 행만 건너뛰고 나머지는 비운다. 남은 행만 지운다
                o, e = m.run(f'SET FOREIGN_KEY_CHECKS = 0; UPDATE IGNORE {t} SET {c} = NULL WHERE {c} IS NOT NULL; DELETE FROM {t} WHERE {c} IS NOT NULL; SELECT ROW_COUNT();', db=db)
                if e: bad(f'{t}.{c}를 비우지 못함: {e[0]}')
                gone += int(o or 0)
            print(f'     값을 비움, 비울 수 없어 지운 행 {gone}개'); base = prints(m, db, have)
            print('     고칠 앞 표에 남은 행:', ', '.join(f'{t} {base[t][0]}' for t in sorted(set(re.findall(r'^ALTER TABLE (\w+)', s, re.M)) & set(base))))
        t0 = time.time(); _o, e = m.run(s, db=db)
        if e: return bad(f'{name}: {e[0]}')
        print(f'   ○ {name}: 오류 0, {time.time() - t0:.1f}초')
        now = prints(m, db, have); diff = [t for t in base if base[t] != now.get(t) and t not in touched]
        if diff: bad(f'{name} 뒤에 값이 바뀐 앞 표: {diff}')
        less = [t for t in touched & set(base) if int(now[t][0]) < int(base[t][0])]
        if less: bad(f'{name} 뒤에 행이 준 앞 표: {less}')
    o, _ = m.run(f"SELECT COUNT(*) FROM information_schema.TABLES WHERE TABLE_SCHEMA = '{db}';", db=db)
    print(f'   앞 표 {len(base)}개의 행과 값이 그대로 (기준 행이 더해지는 {len(touched & set(base))}개는 줄지 않은 것만 봄), 표 {o.strip()}개')
    if int(o) != len(columns(pre + new)): bad('표의 수가 빈 DB에 만든 것과 다름')


def money(m, db, fs):
    e = load(m, db, fs)
    if e: return bad('끝까지 만들지 못함: ' + e)
    sql, n, _w, _m, _l = VN.rows_sql(columns(fs)); _o, e = m.run(sql, db=db, force=True)
    if e: return bad(f'테스트 행을 넣지 못함: {e[0]}')
    chk = 'SET NAMES utf8mb4;\n' + read(SQL)
    def hits(before=''):
        o, e = m.run(before + chk + 'ROLLBACK;\n', db=db)
        return {x.split('\t')[0]: int(x.split('\t')[1]) for x in o.splitlines()}, e
    r, e = hits(); names = re.findall(r'^-- \[(\w+)\]', read(SQL), re.M)
    print(f'나. 금액 규칙 {len(names)}개, 테스트 행 {n}개')
    if e or sorted(r) != sorted(names): return bad(f'규칙을 모두 돌리지 못함: {e[:1]} {sorted(set(names) - set(r))}')
    for k, v in r.items():
        if v: bad(f'고치지 않은 자료인데 {k} {v}건')
    for d, s, rule in BREAK:
        x, e = hits('SET NAMES utf8mb4; START TRANSACTION;\n' + s + '\n')
        if e: bad(f'{d}: 사례 문장이 실패 {e[0]}')
        elif not x.get(rule): bad(f'{d}: {rule}이 찾지 못함')
        else: print(f'   ○ {d} → {", ".join(k for k, v in x.items() if v)}')
    for d, s in GOOD:
        x, e = hits('SET NAMES utf8mb4; START TRANSACTION;\n' + s + '\n')
        if e or any(x.values()): bad(f'{d}: 받아야 하는데 {e[:1]} {[k for k, v in x.items() if v]}')
        else: print(f'   ○ 받음: {d}')
    # 되돌린 입고 줄에 남은 원가는 세지 않는다: 7장에 운송비 1만 원을 다 나눈 뒤 그 줄을 되돌리고 새 줄이 다시 1만 원을 받음
    have = columns(fs)
    def copy(t, pk, src, **ch):
        cs = [c for c in have[t] if c != pk]; return f"INSERT INTO {t} ({', '.join(cs)}) SELECT {', '.join(str(ch.get(c, c)) for c in cs)} FROM {t} WHERE {src};"
    q = (PART.format(10000, 136000, 19428.5714) + ' SET @c = (SELECT MAX(LANDED_COST_CHARGE_ID) FROM SCM_LANDED_COST_CHARGE);' + copy('SCM_RECEIPT_LINE', 'RECEIPT_LINE_ID', 'RECEIPT_LINE_ID = 2', RECEIPT_LINE_SN=91, COUNTED_QTY=-7, RECEIVED_QTY=-7, REVERSED_RECEIPT_LINE_ID=2)
         + copy('SCM_RECEIPT_LINE', 'RECEIPT_LINE_ID', 'RECEIPT_LINE_ID = 2', RECEIPT_LINE_SN=92) + copy('SCM_RECEIPT_COST', 'RECEIPT_COST_ID', 'RECEIPT_LINE_ID = 2', RECEIPT_LINE_ID='(SELECT RECEIPT_LINE_ID FROM SCM_RECEIPT_LINE WHERE RECEIPT_LINE_SN = 92)')
         + " UPDATE SCM_LANDED_COST_CHARGE SET CHARGE_STATUS_CD = 'ALLOCATED', ALLOCATED_AT = '2026-11-28 10:00:00' WHERE LANDED_COST_CHARGE_ID = @c;")
    x, e = hits('SET NAMES utf8mb4; START TRANSACTION;\n' + q + '\n')
    if e or x.get('LANDED_COST_GROUP_SUM') != 0: bad(f'되돌린 입고 줄의 원가를 두 번 셈: {e[:1]} {x.get("LANDED_COST_GROUP_SUM")}')
    else: print('   ○ 되돌린 입고 줄에 남은 원가는 부대비 합계에 세지 않음')
    for k in sorted(set(names) - {b[2] for b in BREAK}): bad(f'{k}을 시험하는 사례가 없음')
    r2, _e = hits()
    if r2 != r: bad('되돌린 뒤의 결과가 처음과 다름')


def bank(m, db, fs):
    # 다. 이미 요청했거나 치른 지급이 있으면 V153은 아무것도 만들지 않고 멈추고, 없으면 들어간다
    f = next(x for x in fs if N.vno(x) == 153); pre = [x for x in fs if N.vno(x) < 153]
    e = load(m, db, pre)
    if e: return bad('V152까지 만들지 못함: ' + e)
    have = columns(pre); _o, e = m.run(VN.rows_sql(have)[0], db=db, force=True)
    if e: return bad(f'V152 DB에 테스트 행을 넣지 못함: {e[0]}')
    was = m.run('SHOW TABLES;', db=db)[0]; keep = prints(m, db, have); _o, e = m.run(read(f), db=db)
    if not e or 'no approved bank account' not in e[0] or m.run('SHOW TABLES;', db=db)[0] != was or prints(m, db, have) != keep: return bad(f'V153이 치른 지급 앞에서 멈추지 않음 {e[:1]}')
    print('다. V153: 치른 지급 3건이 있어 만들지 않고 멈춤, 표와 값 그대로')
    _o, e = m.run('SET FOREIGN_KEY_CHECKS = 0; UPDATE SCM_PURCHASE_LEDGER SET SUPPLIER_PAYMENT_ID = NULL; DELETE FROM SCM_SUPPLIER_PAYMENT;', db=db)
    if e: return bad(f'지급을 비우지 못함 {e[0]}')
    keep = prints(m, db, have); _o, e = m.run(read(f), db=db)
    if e: return bad(f'지급이 없는데 V153이 들어가지 않음: {e[0]}')
    now = prints(m, db, {t: c for t, c in have.items() if t != 'SCM_SUPPLIER_PAYMENT'})
    if any(now[t] != keep[t] for t in now): bad('V153 뒤에 앞 표의 값이 바뀜')
    print('   지급이 없으면 오류 없이 들어가고 앞 표의 값은 그대로')


def race(m, db):
    # 라. 두 사람이 동시에 (문서 8장 A-2, A-3, A-4, A-9). 서버가 쓸 문장 모양 그대로, 첫 사람이 잠금을 쥔 채 1.5초 뒤에 저장한다
    def two(a, b, gap=0.5):
        with ThreadPoolExecutor(2) as ex:
            x = ex.submit(m.run, a, db); time.sleep(gap); y = ex.submit(m.run, b, db); return x.result(), y.result()
    one = lambda q: m.run(q, db=db)[0].strip()
    T, W = 'SET NAMES utf8mb4; START TRANSACTION; ', ' DO SLEEP(1.5); COMMIT;'
    # 다음 버전은 둘 다 3으로 센다 (잠그지 않고 셌을 때의 가장 나쁜 경우)
    new = ("INSERT INTO SCM_SUPPLIER_BANK_ACCOUNT (SUPPLIER_VENDOR_ID, ACCOUNT_SN, ACCOUNT_VER, CURRENCY_CD, BANK_CD, ACCOUNT_NUMBER_ENC, MASKED_ACCOUNT_NO, ACCOUNT_NUMBER_HASH, HASH_KEY_VER, ACCOUNT_HOLDER_NM, SUPPLIER_BANK_ACCOUNT_STATUS_CD, CHANGE_REQUESTED_AT, CHANGE_REASON_CN, VERIFICATION_METHOD_CD, VERIFICATION_CONTACT_SOURCE_CD, "
           "VERIFICATION_CONTACT_CONFIRMED_AT, MASKED_VERIFICATION_CONTACT_NO, VERIFIED_BY_ADMIN_USER_ID, VERIFIED_AT, VERIFICATION_RESULT_CN, REGISTERED_BY_ADMIN_USER_ID, CREATED_BY_TYPE_CD, CREATED_BY) VALUES (92, 1, 3, 'KRW', '088', X'01', '000-****-**0003', UNHEX(SHA2('T3', 256)), '1', '한빛어패럴', 'VERIFIED', '2026-12-20 10:00:00', '거래 은행을 바꿈', "
           "'PHONE', 'CONTRACT', '2026-08-20 10:00:00', '02-****-1234', 7, '2026-12-21 10:00:00', '일치', 9, 'SYSTEM', 'TEST');")
    (_o, e1), (_o, e2) = two(T + new + W, T + new + ' COMMIT;')
    n = one('SELECT COUNT(*) FROM SCM_SUPPLIER_BANK_ACCOUNT WHERE SUPPLIER_VENDOR_ID = 92 AND ACCOUNT_VER = 3;')
    if e1 or not e2 or '1062' not in e2[0] or n != '1': return bad(f'A-2 같은 새 버전 두 개: {e1[:1]} {e2[:1]} {n}행')
    print('라. A-2 같은 새 버전을 동시에 등록 → 하나만 저장, 둘째는 중복 오류')
    v3 = one('SELECT SUPPLIER_BANK_ACCOUNT_ID FROM SCM_SUPPLIER_BANK_ACCOUNT WHERE SUPPLIER_VENDOR_ID = 92 AND ACCOUNT_VER = 3;')
    ok = lambda at: (f"SELECT SUPPLIER_BANK_ACCOUNT_ID FROM SCM_SUPPLIER_BANK_ACCOUNT WHERE SUPPLIER_VENDOR_ID = 92 AND ACCOUNT_SN = 1 ORDER BY SUPPLIER_BANK_ACCOUNT_ID FOR UPDATE; SET @go = (SELECT COUNT(*) FROM SCM_SUPPLIER_BANK_ACCOUNT WHERE SUPPLIER_BANK_ACCOUNT_ID = {v3} AND SUPPLIER_BANK_ACCOUNT_STATUS_CD = 'VERIFIED' AND ROW_VER = 0 FOR UPDATE); "
        f"UPDATE SCM_SUPPLIER_BANK_ACCOUNT SET SUPPLIER_BANK_ACCOUNT_STATUS_CD = 'ENDED', APPLY_END_AT = '{at}', STATUS_CHANGE_REASON_CN = '버전 3으로 바뀜', ROW_VER = ROW_VER + 1 WHERE @go = 1 AND SUPPLIER_VENDOR_ID = 92 AND ACCOUNT_SN = 1 AND SUPPLIER_BANK_ACCOUNT_STATUS_CD = 'APPROVED'; SELECT CONCAT('끝냄 ', ROW_COUNT()); "
        f"UPDATE SCM_SUPPLIER_BANK_ACCOUNT SET SUPPLIER_BANK_ACCOUNT_STATUS_CD = 'APPROVED', APPROVED_BY_ADMIN_USER_ID = 12, APPROVED_AT = '{at}', APPLY_START_AT = '{at}', ROW_VER = ROW_VER + 1 WHERE @go = 1 AND SUPPLIER_BANK_ACCOUNT_ID = {v3}; SELECT CONCAT('승인 ', ROW_COUNT());")
    (o1, e1), (o2, e2) = two(T + ok('2026-12-22 10:00:00') + W, T + ok('2026-12-22 10:00:05') + ' COMMIT;')
    if e1 or e2 or '끝냄 1' not in o1 or '승인 1' not in o1 or '끝냄 0' not in o2 or '승인 0' not in o2: return bad(f'A-3 동시 승인: {o1.split()} {e1[:1]} / {o2.split()} {e2[:1]}')
    print('   A-3 같은 버전을 동시에 승인 → 앞 버전 종료 1번, 승인 1번')
    # 승인된 계좌를 사용 중지하는 사이에 지급을 요청. 요청은 계좌 행에서 기다렸다가 쓸 계좌가 없어 저장하지 못한다
    ask = ("SET @acc = (SELECT SUPPLIER_BANK_ACCOUNT_ID FROM SCM_SUPPLIER_BANK_ACCOUNT WHERE SUPPLIER_VENDOR_ID = 92 AND ACCOUNT_SN = 1 AND SUPPLIER_BANK_ACCOUNT_STATUS_CD = 'APPROVED' FOR SHARE); " + PAY9 % (1000, 1000)
           + " UPDATE SCM_SUPPLIER_PAYMENT SET SUPPLIER_PAYMENT_STATUS_CD = 'REQUESTED', SUPPLIER_BANK_ACCOUNT_ID = @acc, SUPPLY_AMT = 1000, VAT_AMT = 0, PAYMENT_KRW_AMT = 1000, REQUESTED_BY_ADMIN_USER_ID = 9, REQUESTED_AT = '2026-12-23 10:00:00' WHERE SUPPLIER_PAYMENT_ID = 9;")
    stop = f"UPDATE SCM_SUPPLIER_BANK_ACCOUNT SET SUPPLIER_BANK_ACCOUNT_STATUS_CD = 'SUSPENDED', STATUS_CHANGE_REASON_CN = '사기 의심' WHERE SUPPLIER_BANK_ACCOUNT_ID = {v3};"
    (_o, e1), (_o, e2) = two(T + stop + W, T + ask + ' COMMIT;')
    n = one('SELECT COUNT(*) FROM SCM_SUPPLIER_PAYMENT WHERE SUPPLIER_PAYMENT_ID = 9;')
    if e1 or not e2 or 'BANK_ACCOUNT' not in e2[0] or n != '0': return bad(f'A-4 중지와 지급 요청: {e1[:1]} {e2[:1]} {n}행')
    print('   A-4 계좌를 멈추는 사이의 지급 요청 → 기다렸다가 거절')
    e = m.run('SET NAMES utf8mb4; ' + PAID_LATE + LATE % 2 + ' ' + PAID_LATE.replace('01-14', '01-07') + " UPDATE SCM_SUPPLIER_PAYMENT SET LEGAL_DUE_DT = '2027-01-03' WHERE SUPPLIER_PAYMENT_ID = 2;", db=db)[1]
    o = one("SELECT DATEDIFF(DUE_BASE_DT, LEGAL_DUE_DT), PAYMENT_FOREIGN_AMT + 0 FROM SCM_SUPPLIER_PAYMENT WHERE SUPPLIER_PAYMENT_ID = 9;").split()
    if e or o[0] != '10' or float(o[1]) != 1600: return bad(f'A-9 이자 행: {e[:1]} {o}')
    print('   A-9 원래 지급의 기한과 지급일을 고친 뒤에도 이자 행은 10일, 1,600원 그대로')


def race2(m, db):
    # 마. 정산과 운영자재 이동의 동시 처리 (문서 S-4, S-7, 이동 5장). 서버가 쓸 문장 모양 그대로
    def two(a, b, gap=0.5):
        with ThreadPoolExecutor(2) as ex:
            x = ex.submit(m.run, a, db); time.sleep(gap); y = ex.submit(m.run, b, db); return x.result(), y.result()
    one = lambda q: m.run(q, db=db)[0].strip()
    T, W = 'SET NAMES utf8mb4; START TRANSACTION; ', ' DO SLEEP(1.5); COMMIT;'
    # 100장 가운데 60장을 받아 40장이 이동 중. 두 사람이 30장씩 받는다. 보낸 줄을 먼저 잠그고 남은 수를 센 뒤에만 넣는다
    e = m.run(T + SENT + GOT(60, 'a') + 'COMMIT;', db=db)[1]
    if e: return bad(f'이동을 만들지 못함 {e[0]}')
    def take(k):
        return ("SELECT SUPPLY_LEDGER_ID FROM INV_SUPPLY_LEDGER WHERE LEDGER_KEY_VAL = 'TRANSFER_OUT:TF261226-0001' FOR UPDATE; SET @left = (SELECT -SUM(NORMAL_DELTA_QTY) FROM INV_SUPPLY_LEDGER WHERE STOCK_TRANSFER_NO = 'TF261226-0001' AND SUPPLY_LEDGER_REASON_CD IN ('TRANSFER_OUT', 'TRANSFER_IN') FOR SHARE); "
                f"INSERT INTO INV_SUPPLY_LEDGER (SUPPLY_STOCK_ID, SUPPLY_LEDGER_REASON_CD, LEDGER_KEY_VAL, BUSINESS_DT, NORMAL_DELTA_QTY, STOCK_TRANSFER_NO, COUNTERPART_SUPPLY_STOCK_ID, CREATED_BY_TYPE_CD, CREATED_BY) SELECT 9, 'TRANSFER_IN', 'TRANSFER_IN:TF261226-0001:{k}', '2026-12-24', 30, 'TF261226-0001', 1, 'ADMIN', '21' FROM DUAL WHERE @left >= 30; SELECT CONCAT('받음 ', ROW_COUNT());")
    (o1, e1), (o2, e2) = two(T + take('b') + W, T + take('c') + ' COMMIT;'); n = one("SELECT SUM(NORMAL_DELTA_QTY) FROM INV_SUPPLY_LEDGER WHERE SUPPLY_LEDGER_REASON_CD = 'TRANSFER_IN';")
    if e1 or e2 or '받음 1' not in o1 or '받음 0' not in o2 or n != '90': return bad(f'이동 동시에 받음: {o1.split()} {e1[:1]} / {o2.split()} {e2[:1]} {n}장')
    print('마. 40장이 남은 이동을 두 사람이 30장씩 받음 → 한 사람만, 모두 90장')
    _o, e = m.run('SET NAMES utf8mb4; ' + GOT(1, 'b'), db=db)
    if not e or '1062' not in e[0]: return bad(f'같은 요청을 두 번 받음 {e[:1]}')
    print('   같은 받기 요청을 다시 보냄 → 중복 오류')
    fix = lambda k: f"INSERT INTO SCM_SETTLEMENT_ADJUSTMENT_LEDGER (LEDGER_KEY_VAL, ADJUSTMENT_TYPE_CD, ADJUSTMENT_AMT, ADJUSTMENT_YM, ORIGINAL_YM, ACCOUNT_CD, REASON_CN, OCCURRED_AT, REQUESTED_BY_ADMIN_USER_ID, APPROVED_BY_ADMIN_USER_ID, APPROVED_AT, CORRECTION_YN, ORIGINAL_ADJUSTMENT_LEDGER_ID, CREATED_BY_TYPE_CD, CREATED_BY) VALUES ('CORRECTION:1:{k}', 'CLOSED_MONTH_ADJUSTMENT', -300000, '202612', '202610', 'FREIGHT_EXPENSE', '잘못 넣음', '2026-12-10 10:00:00', 9, 12, '2026-12-10 11:00:00', 'Y', 1, 'ADMIN', '9');"
    (_o, e1), (_o, e2) = two(T + fix('a') + W, T + fix('b') + ' COMMIT;')
    if e1 or not e2 or '1062' not in e2[0]: return bad(f'S-7 같은 조정을 동시에 정정: {e1[:1]} {e2[:1]}')
    print('   S-7 같은 조정 줄을 두 사람이 동시에 정정 → 하나만')
    again = "INSERT INTO SCM_SETTLEMENT_RECONCILIATION_DIFFERENCE (DIFFERENCE_KEY_VAL, SETTLEMENT_RUN_ID, LAST_SETTLEMENT_RUN_ID, DIFFERENCE_TYPE_CD, DIFFERENCE_STATUS_CD, DIFFERENCE_AMT, FIRST_DETECTED_AT, LAST_DETECTED_AT, RECURRENCE_SN, PREVIOUS_RECONCILIATION_DIFFERENCE_ID, CREATED_BY_TYPE_CD, CREATED_BY) SELECT DIFFERENCE_KEY_VAL, 2, 2, DIFFERENCE_TYPE_CD, 'OPEN', 300, '2027-01-03 10:00:00', '2027-01-03 10:00:00', 2, 1, 'BATCH', 'TEST' FROM SCM_SETTLEMENT_RECONCILIATION_DIFFERENCE WHERE RECONCILIATION_DIFFERENCE_ID = 1;"
    (_o, e1), (_o, e2) = two(T + again + W, T + again + ' COMMIT;')
    if e1 or not e2 or '1062' not in e2[0]: return bad(f'S-4 재발 행 두 개: {e1[:1]} {e2[:1]}')
    print('   S-4 해결한 차이를 두 대사가 동시에 다시 찾음 → 재발 행 하나')


def race3(m, db):
    # 바. 운송 손실 청구(L-2~L-5)와 정산의 남은 동시 처리(S-3, S-6, S-8, S-10). 격리 수준은 앱과 같은 READ COMMITTED
    def two(a, b, gap=0.5):
        with ThreadPoolExecutor(2) as ex:
            x = ex.submit(m.run, a, db); time.sleep(gap); y = ex.submit(m.run, b, db); return x.result(), y.result()
    one = lambda q: m.run(q, db=db)[0].strip(); LV = 'SET SESSION TRANSACTION ISOLATION LEVEL READ COMMITTED; '
    T, W = 'SET NAMES utf8mb4; ' + LV + 'START TRANSACTION; ', ' DO SLEEP(1.5); COMMIT;'
    now = lambda: one("SELECT CONCAT_WS(' ', LOSS_CLAIM_STATUS_CD, CAST(RECEIVED_FOREIGN_AMT AS SIGNED), RECEIVED_KRW_AMT) FROM SCM_CARGO_LOSS_CLAIM WHERE CARGO_LOSS_CLAIM_ID = 1;")
    led = lambda: one("SELECT COUNT(*), -SUM(ADJUSTMENT_AMT) FROM SCM_SETTLEMENT_ADJUSTMENT_LEDGER WHERE ADJUSTMENT_TYPE_CD = 'LOSS_RECOVERY' AND SOURCE_TABLE_NM = 'SCM_CARGO_LOSS_CLAIM';").split()
    # 입금을 맞춤: 청구 행을 잠그고, 끝난 청구가 아니면 회수 줄을 넣고, 원장에서 원화를 다시 세어 적는다
    def pay(bank, usd, krw, tail=''):
        return ("SET @go = (SELECT COUNT(*) FROM SCM_CARGO_LOSS_CLAIM WHERE CARGO_LOSS_CLAIM_ID = 1 AND LOSS_CLAIM_STATUS_CD IN ('DECIDED', 'PARTIALLY_RECEIVED', 'OVER_RECEIVED') FOR UPDATE); "
         f"INSERT INTO SCM_SETTLEMENT_ADJUSTMENT_LEDGER (LEDGER_KEY_VAL, ADJUSTMENT_TYPE_CD, ADJUSTMENT_AMT, ADJUSTMENT_YM, ORIGINAL_YM, ACCOUNT_CD, SOURCE_TABLE_NM, SOURCE_ROW_ID, ORIGINAL_ADJUSTMENT_LEDGER_ID, CURRENCY_CD, FOREIGN_AMT, REASON_CN, OCCURRED_AT, REQUESTED_BY_ADMIN_USER_ID, APPROVED_BY_ADMIN_USER_ID, APPROVED_AT, CREATED_BY_TYPE_CD, CREATED_BY) SELECT 'LOSS_RECOVERY:LC2611-0001:OPERATING:{bank}:2{tail}', 'LOSS_RECOVERY', -{krw}, '202612', '202611', 'LOSS', 'SCM_CARGO_LOSS_CLAIM', 1, 2, 'USD', -{usd}, '보험금', '2026-12-20 10:00:00', 9, 12, '2026-12-20 11:00:00', 'ADMIN', '9' FROM DUAL WHERE @go = 1; "
         "SELECT -SUM(ADJUSTMENT_AMT), -SUM(FOREIGN_AMT) INTO @k, @f FROM SCM_SETTLEMENT_ADJUSTMENT_LEDGER WHERE ADJUSTMENT_TYPE_CD = 'LOSS_RECOVERY' AND SOURCE_TABLE_NM = 'SCM_CARGO_LOSS_CLAIM' AND SOURCE_ROW_ID = 1; "
         "UPDATE SCM_CARGO_LOSS_CLAIM SET RECEIVED_FOREIGN_AMT = @f, RECEIVED_KRW_AMT = @k, LOSS_CLAIM_STATUS_CD = CASE WHEN @f > ACCEPTED_FOREIGN_AMT THEN 'OVER_RECEIVED' WHEN @f = ACCEPTED_FOREIGN_AMT THEN 'RECEIVED' ELSE 'PARTIALLY_RECEIVED' END, "
         "CLOSED_AT = IF(@f = ACCEPTED_FOREIGN_AMT, '2026-12-20 12:00:00', NULL), ROW_VER = ROW_VER + 1 WHERE CARGO_LOSS_CLAIM_ID = 1 AND @go = 1; SELECT CONCAT('적음 ', ROW_COUNT());")
    (_o, e1), (_o, e2) = two(T + pay('OP1', 100, 140000) + W, T + pay('OP1', 100, 140000) + ' COMMIT;')
    if e1 or not e2 or '1062' not in e2[0] or now() != 'PARTIALLY_RECEIVED 700 980000': return bad(f'L-2 같은 입금 두 번: {e1[:1]} {e2[:1]} {now()}')
    print('바. L-2 같은 입금을 두 사람이 동시에 맞춤 → 원장 한 줄')
    (_o, e1), (_o, e2) = two(T + pay('OP2', 50, 70000) + W, T + pay('OP3', 50, 70500) + ' COMMIT;')
    if e1 or e2 or now() != 'PARTIALLY_RECEIVED 800 1120500' or led()[1] != '1120500': return bad(f'L-3 입금 두 개: {e1[:1]} {e2[:1]} {now()} {led()}')
    print('   L-3 입금 두 개를 동시에 → 둘 다 들어가고 받은 합계 = 원장 합계')
    drop = "UPDATE SCM_CARGO_LOSS_CLAIM SET LOSS_CLAIM_STATUS_CD = 'CLOSED_SHORT', CLOSED_AT = '2026-12-21 10:00:00', CLOSE_REASON_CN = '나머지 포기', CLOSE_APPROVED_BY_ADMIN_USER_ID = 12, ROW_VER = ROW_VER + 1 WHERE CARGO_LOSS_CLAIM_ID = 1 AND ROW_VER = %s; SELECT CONCAT('포기 ', ROW_COUNT());"
    v = one('SELECT ROW_VER FROM SCM_CARGO_LOSS_CLAIM WHERE CARGO_LOSS_CLAIM_ID = 1;')
    (_o, e1), (o2, e2) = two(T + pay('OP4', 50, 70000) + W, T + drop % v + ' COMMIT;')
    if e1 or e2 or '포기 0' not in o2 or now() != 'PARTIALLY_RECEIVED 850 1190500': return bad(f'L-4 받는 중에 포기: {e1[:1]} {o2.split()} {e2[:1]} {now()}')
    print('   L-4 받는 중에 다른 사람이 포기 → 포기는 0행(409)')
    e = m.run(T + pay('OP5', 150, 210000) .replace("'RECEIVED' ELSE", "'RECEIVED' ELSE") + ' COMMIT;', db=db)[1]; a = now()
    if e or not a.startswith('RECEIVED 1000'): return bad(f'다 받음이 되지 않음: {e[:1]} {a}')
    # 다 받은 뒤 들어온 돈은 지금 문장 모양으로는 넣지 못한다. 한 번에 넘게 들어온 경우를 시험하려고 마지막 입금을 되돌리고 200달러로 받는다
    e = m.run(T + "DELETE FROM SCM_SETTLEMENT_ADJUSTMENT_LEDGER WHERE LEDGER_KEY_VAL LIKE '%:OP5:%'; UPDATE SCM_CARGO_LOSS_CLAIM SET LOSS_CLAIM_STATUS_CD = 'PARTIALLY_RECEIVED', CLOSED_AT = NULL, RECEIVED_FOREIGN_AMT = 850, RECEIVED_KRW_AMT = 1190500 WHERE CARGO_LOSS_CLAIM_ID = 1; " + pay('OP6', 150, 210000) + " UPDATE SCM_CARGO_LOSS_CLAIM SET LOSS_CLAIM_STATUS_CD = 'PARTIALLY_RECEIVED', CLOSED_AT = NULL, RECEIVED_FOREIGN_AMT = 999 WHERE CARGO_LOSS_CLAIM_ID = 1; " + pay('OP6', 50, 70000, ':EXCESS') + ' COMMIT;', db=db)[1]
    if e or not now().startswith('OVER_RECEIVED 1050'): return bad(f'L-5 넘게 받음: {e[:1]} {now()}')
    e = m.run("UPDATE SCM_CARGO_LOSS_CLAIM SET CLOSED_AT = '2026-12-22 10:00:00' WHERE CARGO_LOSS_CLAIM_ID = 1;", db=db)[1]
    if not e: return bad('L-5 더 받음으로 끝낼 수 있음')
    e = m.run(T + "INSERT INTO SCM_SETTLEMENT_ADJUSTMENT_LEDGER (LEDGER_KEY_VAL, ADJUSTMENT_TYPE_CD, ADJUSTMENT_AMT, ADJUSTMENT_YM, ORIGINAL_YM, ACCOUNT_CD, SOURCE_TABLE_NM, SOURCE_ROW_ID, ORIGINAL_ADJUSTMENT_LEDGER_ID, CURRENCY_CD, FOREIGN_AMT, CORRECTION_YN, REASON_CN, OCCURRED_AT, REQUESTED_BY_ADMIN_USER_ID, APPROVED_BY_ADMIN_USER_ID, APPROVED_AT, CREATED_BY_TYPE_CD, CREATED_BY) SELECT CONCAT('CORRECTION:', ADJUSTMENT_LEDGER_ID), ADJUSTMENT_TYPE_CD, -ADJUSTMENT_AMT, '202612', '202611', ACCOUNT_CD, SOURCE_TABLE_NM, SOURCE_ROW_ID, ADJUSTMENT_LEDGER_ID, CURRENCY_CD, -FOREIGN_AMT, 'Y', '잘못 보낸 돈을 돌려보냄', '2026-12-22 10:00:00', 9, 12, '2026-12-22 11:00:00', 'ADMIN', '9' FROM SCM_SETTLEMENT_ADJUSTMENT_LEDGER WHERE LEDGER_KEY_VAL LIKE '%:EXCESS'; "
      "SELECT -SUM(ADJUSTMENT_AMT), -SUM(FOREIGN_AMT) INTO @k, @f FROM SCM_SETTLEMENT_ADJUSTMENT_LEDGER WHERE ADJUSTMENT_TYPE_CD = 'LOSS_RECOVERY' AND SOURCE_TABLE_NM = 'SCM_CARGO_LOSS_CLAIM' AND SOURCE_ROW_ID = 1; UPDATE SCM_CARGO_LOSS_CLAIM SET RECEIVED_FOREIGN_AMT = @f, RECEIVED_KRW_AMT = @k, LOSS_CLAIM_STATUS_CD = 'RECEIVED', CLOSED_AT = '2026-12-22 11:00:00' WHERE CARGO_LOSS_CLAIM_ID = 1; COMMIT;", db=db)[1]
    if e or now() != 'RECEIVED 1000 1400500' or led()[1] != '1400500': return bad(f'L-5 돌려보냄: {e[:1]} {now()} {led()}')
    print('   L-5 넘게 받으면 끝내지 못하고, 돌려보내 정정하면 인정한 금액으로 돌아옴')
    fee = CP('SCM_SETTLEMENT_ADJUSTMENT_LEDGER', 'ADJUSTMENT_LEDGER_ID', 4, LEDGER_KEY_VAL="'RECOVERY_FEE:LC2611-0001:OPERATING:OP1'")
    (_o, e1), (_o, e2) = two(T + fee + W, T + fee + ' COMMIT;')
    if e1 or not e2 or '1062' not in e2[0]: return bad(f'L-8 같은 수수료 두 번: {e1[:1]} {e2[:1]}')
    print('   L-8 같은 입금의 수수료를 두 사람이 동시에 적음 → 한 줄')
    # 같은 조정 요청을 두 사람이 동시에 승인 (IM-1603 A): 요청 행을 잠그고, 기다리는 것이면 원장 줄을 넣고 승인으로
    okq = ("SET @go = (SELECT COUNT(*) FROM SCM_SETTLEMENT_ADJUSTMENT_REQUEST WHERE ADJUSTMENT_REQUEST_ID = 11 AND ADJUSTMENT_REQUEST_STATUS_CD = 'REQUESTED' FOR UPDATE); "
      "INSERT INTO SCM_SETTLEMENT_ADJUSTMENT_LEDGER (LEDGER_KEY_VAL, ADJUSTMENT_TYPE_CD, ADJUSTMENT_AMT, ADJUSTMENT_YM, ORIGINAL_YM, ACCOUNT_CD, REASON_CN, OCCURRED_AT, REQUESTED_BY_ADMIN_USER_ID, APPROVED_BY_ADMIN_USER_ID, APPROVED_AT, CREATED_BY_TYPE_CD, CREATED_BY) SELECT LEDGER_KEY_VAL, ADJUSTMENT_TYPE_CD, ADJUSTMENT_AMT, ADJUSTMENT_YM, ORIGINAL_YM, ACCOUNT_CD, REASON_CN, OCCURRED_AT, REQUESTED_BY_ADMIN_USER_ID, 12, '2026-12-06 10:00:00', 'ADMIN', '12' FROM SCM_SETTLEMENT_ADJUSTMENT_REQUEST WHERE ADJUSTMENT_REQUEST_ID = 11 AND @go = 1; SET @l = LAST_INSERT_ID(); "
      "UPDATE SCM_SETTLEMENT_ADJUSTMENT_REQUEST SET ADJUSTMENT_REQUEST_STATUS_CD = 'APPROVED', DECIDED_BY_ADMIN_USER_ID = 12, DECIDED_AT = '2026-12-06 10:00:00', ADJUSTMENT_LEDGER_ID = @l, ROW_VER = ROW_VER + 1 WHERE ADJUSTMENT_REQUEST_ID = 11 AND @go = 1; SELECT CONCAT('승인 ', ROW_COUNT());")
    (o1, e1), (o2, e2) = two(T + okq + W, T + okq + ' COMMIT;'); n = one("SELECT COUNT(*) FROM SCM_SETTLEMENT_ADJUSTMENT_LEDGER WHERE LEDGER_KEY_VAL = 'MANUAL:20261205-01';")
    if e1 or e2 or '승인 1' not in o1 or '승인 0' not in o2 or n != '1': return bad(f'같은 요청 동시 승인: {o1.split()} {e1[:1]} / {o2.split()} {e2[:1]} {n}')
    print('   같은 조정 요청을 두 사람이 동시에 승인 → 한 번만, 원장 한 줄')
    # S-3 같은 기간 대사 두 개가 같은 차이를 찾음. 열린 차이가 있으면 같은 행의 횟수를 올린다
    find = "INSERT INTO SCM_SETTLEMENT_RECONCILIATION_DIFFERENCE (DIFFERENCE_KEY_VAL, SETTLEMENT_RUN_ID, LAST_SETTLEMENT_RUN_ID, DIFFERENCE_TYPE_CD, DIFFERENCE_STATUS_CD, DIFFERENCE_AMT, FIRST_DETECTED_AT, LAST_DETECTED_AT, CREATED_BY_TYPE_CD, CREATED_BY) VALUES ('COURIER_BILL:41:S3', %d, %d, 'BOX_SIZE_MISMATCH', 'OPEN', 300, '2027-01-03 10:00:00', '2027-01-03 10:00:00', 'BATCH', 'TEST') ON DUPLICATE KEY UPDATE LAST_SETTLEMENT_RUN_ID = %d, DETECTED_CNT = DETECTED_CNT + 1, ROW_VER = ROW_VER + 1;"
    (_o, e1), (_o, e2) = two(T + find % (1, 1, 1) + W, T + find % (2, 2, 2) + ' COMMIT;'); n = one("SELECT CONCAT(COUNT(*), ' ', MAX(DETECTED_CNT)) FROM SCM_SETTLEMENT_RECONCILIATION_DIFFERENCE WHERE DIFFERENCE_KEY_VAL = 'COURIER_BILL:41:S3';")
    if e1 or e2 or n != '1 2': return bad(f'S-3 대사 두 개: {e1[:1]} {e2[:1]} {n}')
    print('   S-3 같은 기간 대사 두 개를 동시에 → 같은 차이는 한 행, 횟수 2')
    # S-6 담당자가 보는 동안 배치가 금액을 고침 (WC-424 A)
    D = "WHERE DIFFERENCE_KEY_VAL = 'COURIER_BILL:41:S3'"; v = one(f'SELECT ROW_VER FROM SCM_SETTLEMENT_RECONCILIATION_DIFFERENCE {D};')
    (_o, e1), (o2, e2) = two(T + f'UPDATE SCM_SETTLEMENT_RECONCILIATION_DIFFERENCE SET DIFFERENCE_AMT = 500, DETECTED_CNT = DETECTED_CNT + 1, ROW_VER = ROW_VER + 1 {D};' + W, T + f"UPDATE SCM_SETTLEMENT_RECONCILIATION_DIFFERENCE SET DIFFERENCE_STATUS_CD = 'RESOLVED', RESOLVED_AT = '2027-01-04 10:00:00', DIFFERENCE_RESOLUTION_CD = 'COUNTERPART_CORRECTED', RESPONSIBLE_ADMIN_USER_ID = 9, ROW_VER = ROW_VER + 1 {D} AND ROW_VER = {v}; SELECT CONCAT('해결 ', ROW_COUNT()); COMMIT;")
    if e1 or e2 or '해결 0' not in o2: return bad(f'S-6 담당자와 배치: {e1[:1]} {o2.split()} {e2[:1]}')
    print('   S-6 담당자가 보는 동안 배치가 금액을 고침 → 담당자의 저장은 0행(409)')
    # S-8 같은 세트의 새 비율 두 벌을 동시에 승인. 세트 상품 행을 먼저 잠그고 승인된 합을 다시 센다
    m.run("INSERT INTO SCM_SET_COST_ALLOCATION (SET_SKU_ID, COMPONENT_SKU_ID, APPLY_START_DT, COMPONENT_QTY, ALLOCATION_RT, REMAINDER_ABSORB_YN, ALLOCATION_BASIS_CD, BASIS_UNIT_AMT, ALLOCATION_STATUS_CD, REQUESTED_BY_ADMIN_USER_ID, CREATED_BY_TYPE_CD, CREATED_BY) SELECT SET_SKU_ID, COMPONENT_SKU_ID, '2027-02-01', COMPONENT_QTY, ALLOCATION_RT, REMAINDER_ABSORB_YN, ALLOCATION_BASIS_CD, BASIS_UNIT_AMT, 'DRAFT', 9, 'ADMIN', '9' FROM SCM_SET_COST_ALLOCATION WHERE APPLY_START_DT = '2026-11-01';", db=db)
    okset = ("SELECT SKU_ID FROM PRD_SKU WHERE SKU_ID = 6 FOR UPDATE; SET @s = (SELECT COALESCE(SUM(ALLOCATION_RT), 0) FROM SCM_SET_COST_ALLOCATION WHERE SET_SKU_ID = 6 AND APPLY_START_DT = '2027-02-01' AND ALLOCATION_STATUS_CD = 'APPROVED'); "
             "UPDATE SCM_SET_COST_ALLOCATION SET ALLOCATION_STATUS_CD = 'APPROVED', APPROVED_BY_ADMIN_USER_ID = 12, APPROVED_AT = '2027-01-20 10:00:00' WHERE SET_SKU_ID = 6 AND APPLY_START_DT = '2027-02-01' AND @s = 0; SELECT CONCAT('승인 ', ROW_COUNT());")
    (o1, e1), (o2, e2) = two(T + okset + W, T + okset + ' COMMIT;'); n = one("SELECT SUM(ALLOCATION_RT) + 0 FROM SCM_SET_COST_ALLOCATION WHERE APPLY_START_DT = '2027-02-01' AND ALLOCATION_STATUS_CD = 'APPROVED';")
    if e1 or e2 or '승인 2' not in o1 or '승인 0' not in o2 or float(n or 0) != 100: return bad(f'S-8 세트 승인 두 개: {o1.split()} {e1[:1]} / {o2.split()} {e2[:1]} {n}')
    print('   S-8 같은 세트를 두 사람이 동시에 승인 → 한 번만, 비율 합 100')
    # S-10 맡아 둔 10만 원을 두 사람이 7만 원씩 풂. 마지막 지급 행을 잠그고 잔액을 센다
    P = 'SCM_SETTLEMENT_PG_PAYOUT'; col = '(EXTERNAL_VENDOR_ID, PG_MID_VAL, PAYOUT_DT, PG_PAYOUT_STATUS_CD, EXPECTED_PAYOUT_AMT, APPROVED_AMT, CANCELED_AMT, FEE_TOTAL_AMT, FEE_VAT_TOTAL_AMT, TRANSACTION_CNT, HELD_CHANGE_AMT, HELD_BALANCE_AMT, CREATED_BY_TYPE_CD, CREATED_BY)'
    e = m.run(f"INSERT INTO {P} {col} VALUES (71, 'S10', '2027-01-01', 'EXPECTED', 0, 100000, 0, 0, 0, 0, 100000, 100000, 'BATCH', 'TEST');", db=db)[1]
    if e: return bad(f'S-10 자료 {e[0]}')
    free = lambda d: (f"SELECT PG_PAYOUT_ID, HELD_BALANCE_AMT INTO @i, @h FROM {P} WHERE EXTERNAL_VENDOR_ID = 71 AND PG_MID_VAL = 'S10' ORDER BY PAYOUT_DT DESC, PG_PAYOUT_ID DESC LIMIT 1 FOR UPDATE; SELECT HELD_BALANCE_AMT INTO @h FROM {P} WHERE EXTERNAL_VENDOR_ID = 71 AND PG_MID_VAL = 'S10' ORDER BY PAYOUT_DT DESC, PG_PAYOUT_ID DESC LIMIT 1 FOR UPDATE; "
      f"INSERT INTO {P} {col} SELECT 71, 'S10', '{d}', 'EXPECTED', 70000, 0, 0, 0, 0, 0, -70000, @h - 70000, 'BATCH', 'TEST' FROM DUAL WHERE @h >= 70000; SELECT CONCAT('풂 ', ROW_COUNT());")
    (o1, e1), (o2, e2) = two(T + free('2027-01-02') + W, T + free('2027-01-03') + ' COMMIT;'); n = one(f"SELECT MIN(HELD_BALANCE_AMT) FROM {P} WHERE PG_MID_VAL = 'S10';")
    if e1 or e2 or '풂 1' not in o1 or '풂 0' not in o2 or n != '30000': return bad(f'S-10 보류 두 번 풂: {o1.split()} {e1[:1]} / {o2.split()} {e2[:1]} {n}')
    e = m.run(f"INSERT INTO {P} {col} VALUES (71, 'S10', '2027-01-04', 'EXPECTED', 40000, 0, 0, 0, 0, 0, -40000, -10000, 'BATCH', 'TEST');", db=db)[1]
    if not e: return bad('S-10 잔액보다 많이 풀 수 있음')
    print('   S-10 맡아 둔 10만 원을 두 사람이 7만 원씩 풂 → 한 사람만, 잔액보다 많이는 DB가 거절')


def main():
    fs = VN.vfiles(); fs = [f for f in fs if N.vno(f) <= 169]
    names = re.findall(r'^-- \[(\w+)\]', read(SQL), re.M); sel = re.findall(r"^SELECT '(\w+)'", read(SQL), re.M)
    if names != sel or {b[2] for b in BREAK} != set(names): sys.exit(f'규칙 이름과 사례가 맞지 않음: {set(names) ^ {b[2] for b in BREAK}}')
    print(f'V 파일 {len(fs)}개, 규칙 {len(names)}개, 틀리게 고치는 사례 {len(BREAK)}개')
    if '--static' in sys.argv: return
    m = V.start()
    try:
        m.run('SET GLOBAL event_scheduler = OFF; CREATE DATABASE p4up; CREATE DATABASE p4money; CREATE DATABASE p4bank;', db=None)
        with ThreadPoolExecutor(2) as ex:   # 두 DB는 서로 상관이 없어 함께 만든다
            for j in [ex.submit(upgrade, m, 'p4up', fs), ex.submit(money, m, 'p4money', fs)]: j.result()
        bank(m, 'p4bank', fs)
        if not fail: race(m, 'p4money')
        if not fail: race2(m, 'p4money')
        if not fail: race3(m, 'p4money')
    finally:
        import subprocess; subprocess.run(['docker', 'rm', '-f', '-v', V.NAME], capture_output=True)
    print('모두 통과' if not fail else f'실패 {len(fail)}'); sys.exit(1 if fail else 0)


if __name__ == '__main__':
    main()
