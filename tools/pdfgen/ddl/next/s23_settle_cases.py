# 23번 독립 시험: 정산(V157)에 틀린 값과 옳은 값을 넣는다. 합치지 않는 가지, GitHub Actions에서만 돈다. 기대의 뜻은 s23_account_cases.py와 같다
import os, sys
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import test_p4_upgrade as T, s23_account_cases as B
X, ST = T.X, T.ST
RL, MR, AL, IC, JS, BK, RR, DF, AP, CL, FA, VT, MB = [ST + x for x in 'REVENUE_LEDGER MONTHLY_REVENUE ADJUSTMENT_LEDGER ITEM_MONTHLY_COST JOURNAL_SUMMARY BANK_TRANSACTION RECONCILIATION_RUN RECONCILIATION_DIFFERENCE AFFILIATE_PAYOUT MONTHLY_CLOSING FREIGHT_COST_ALLOCATION MONTHLY_VAT MONTHLY_BALANCE'.split()]
NOP = "SELECT 1 INTO @x;"


def copy(t, pk, src, **k):
    """행 하나를 베껴 칸 몇 개만 바꿔 넣는다"""
    cs = [c for c in B_COLS[t] if c != pk]
    return f"INSERT INTO {t} ({', '.join(cs)}) SELECT {', '.join(str(k.get(c, c)) for c in cs)} FROM {t} WHERE {pk} = {src};"


def columns():
    import re
    d = {}
    for f in T.VN.vfiles():
        if T.N.vno(f) not in (157, 162, 166): continue
        for t, body in re.findall(r'CREATE TABLE (\w+) \((.*?)\n\)', open(f, encoding='utf8').read(), re.S):
            d[t] = [m[1] for l in body.split('\n') if (m := re.match(r'  ([A-Z][A-Z0-9_]+) (?!KEY)', l)) and m[1] not in ('CONSTRAINT', 'PRIMARY', 'UNIQUE', 'KEY') and ' GENERATED ' not in l]
    d[AL] += ['CURRENCY_CD', 'FOREIGN_AMT']
    return d


B_COLS = columns()
RET = 'REVENUE_LEDGER_ID = 3'
run = lambda sn, st, **k: copy(RR, 'SETTLEMENT_RUN_ID', 4, RUN_SN=sn, SETTLEMENT_RUN_STATUS_CD=f"'{st}'", **({'FINISHED_AT': 'NULL'} if st == 'RUNNING' else {}), **k)
FIX = lambda amt, key="'CORRECT:1'", org=1, **k: copy(AL, 'ADJUSTMENT_LEDGER_ID', 1, LEDGER_KEY_VAL=key, ADJUSTMENT_AMT=amt, CORRECTION_YN="'Y'", ORIGINAL_ADJUSTMENT_LEDGER_ID=org, **k)
LOSS = copy(AL, 'ADJUSTMENT_LEDGER_ID', 1, LEDGER_KEY_VAL="'S23:LOSS'", ADJUSTMENT_TYPE_CD="'CHARGEBACK_LOSS'", ORIGINAL_YM="'202611'", ADJUSTMENT_AMT=50000) + ' SET @l = LAST_INSERT_ID();'
REC = lambda amt, n: copy(AL, 'ADJUSTMENT_LEDGER_ID', 1, LEDGER_KEY_VAL=f"'S23:REC{n}'", ADJUSTMENT_TYPE_CD="'LOSS_RECOVERY'", ORIGINAL_YM="'202611'", ADJUSTMENT_AMT=amt, ORIGINAL_ADJUSTMENT_LEDGER_ID='@l')
MATCH_AGAIN = copy(BK, 'BANK_TRANSACTION_ID', 1, BANK_TRANSACTION_NO="'S23-1'")

CASES = [
 # 매출
 ('반품 수량은 1벌인데 금액을 두 배로 뺌', X(RL, 'GROSS_SALES_AMT = -218000, NET_REVENUE_AMT = -218000, SUPPLY_REVENUE_AMT = -208091', RET) + X(MR, 'NET_REVENUE_AMT = 225000, SUPPLY_REVENUE_AMT = 194636, GROSS_SALES_AMT = 250000, RETURN_REVENUE_AMT = -218000', '1=1'), '규칙'),
 ('반품 행의 수량이 더하기', X(RL, 'RECOGNIZED_QTY = 1', RET) + X(MR, 'RECOGNIZED_QTY = 3', '1=1'), '막힘'),
 ('반품인데 매출이 늘어남', X(RL, 'GROSS_SALES_AMT = 109000, NET_REVENUE_AMT = 109000, VAT_AMT = 9909, SUPPLY_REVENUE_AMT = 99091', RET) + X(MR, 'NET_REVENUE_AMT = 552000, VAT_AMT = 50182, SUPPLY_REVENUE_AMT = 501818, GROSS_SALES_AMT = 577000', '1=1'), '막힘'),
 ('인식 행의 수량이 빼기', X(RL, 'RECOGNIZED_QTY = -1', 'REVENUE_LEDGER_ID = 1') + X(MR, 'RECOGNIZED_QTY = -1', '1=1'), '막힘'),
 ('다른 주문 상품의 매출에서 반품을 뺌', X(RL, 'ORIGINAL_REVENUE_LEDGER_ID = 1', RET), '규칙'),
 ('반품을 다시 반품 (원래 행이 인식이 아님)', copy(RL, 'REVENUE_LEDGER_ID', 3, LEDGER_KEY_VAL="'RETURN:99'", ORIGINAL_REVENUE_LEDGER_ID=3) + X(MR, 'NET_REVENUE_AMT = 225000, SUPPLY_REVENUE_AMT = 204545, VAT_AMT = 20455, GROSS_SALES_AMT = 250000, RETURN_REVENUE_AMT = -218000, COST_AMT = 75750, FREIGHT_COST_AMT = 8800, RECOGNIZED_QTY = 0, LEDGER_ROW_CNT = 4', '1=1'), '규칙'),
 ('원가가 단가 × 수량과 다름', X(RL, 'COST_AMT = 90000', 'REVENUE_LEDGER_ID = 1') + X(MR, 'COST_AMT = 90000', '1=1'), '규칙'),
 ('매출 단가가 그 달의 품목 원가와 다름', X(RL, 'UNIT_COST_AMT = 90000, COST_AMT = 90000', 'REVENUE_LEDGER_ID = 1') + X(MR, 'COST_AMT = 90000', '1=1'), '규칙'),
 ('과세 상품인데 부가세 0원', X(RL, 'VAT_AMT = 0, SUPPLY_REVENUE_AMT = 334000', 'REVENUE_LEDGER_ID = 1') + X(MR, 'VAT_AMT = 0, SUPPLY_REVENUE_AMT = 334000', '1=1'), '규칙'),
 ('반품이 가리키는 원래 달이 원래 행의 달과 다름', X(RL, "ORIGINAL_RECOGNITION_YM = '202610'", RET), '규칙'),
 ('마감한 10월에 일어난 일을 11월에 인식 (WC-21 A)', X(RL, "OCCURRED_AT = '2026-10-12 13:40:00'", 'REVENUE_LEDGER_ID = 1'), 'OK'),
 ('12월에 일어난 일을 11월로 당겨 인식', X(RL, "OCCURRED_AT = '2026-12-02 13:40:00'", 'REVENUE_LEDGER_ID = 1'), '규칙'),
 ('월 매출의 할인과 총액을 1만 원씩 함께 부풀림', X(MR, 'GROSS_SALES_AMT = 369000, DISCOUNT_AMT = 30000', '1=1'), '규칙'),
 ('월 매출의 반품액이 원장과 다름', X(MR, 'RETURN_REVENUE_AMT = -10000', '1=1'), '규칙'),
 ('운임이 배분 표와 다름', X(RL, 'FREIGHT_COST_AMT = 9148', 'REVENUE_LEDGER_ID = 1') + X(MR, 'FREIGHT_COST_AMT = 12800', '1=1'), '규칙'),
 ('마감한 10월에 매출을 더 넣음', copy(RL, 'REVENUE_LEDGER_ID', 1, LEDGER_KEY_VAL="'RECOGNIZE:S23'", RECOGNITION_YM="'202610'", ORIGINAL_RECOGNITION_YM="'202610'", OCCURRED_AT="'2026-10-12 10:00:00'"), '규칙'),
 # 원가, 부가세, 잔액, 전기
 ('판 수량은 맞는데 매출원가가 원장과 1만 원 다름', X(IC, 'COST_OF_GOODS_SOLD_AMT = 108000, CLOSING_AMT = 3616000', 'ITEM_MONTHLY_COST_ID = 1'), '규칙'),
 ('판 수량이 원장과 다름', X(IC, 'SOLD_QTY = 2, OTHER_OUT_QTY = 1', 'ITEM_MONTHLY_COST_ID = 1'), '규칙'),
 ('월말 단가가 평균 단가의 두 배', X(IC, 'AVERAGE_UNIT_COST_AMT = 49000', 'ITEM_MONTHLY_COST_ID = 1'), '규칙'),
 ('부가세가 공급가액의 10%가 아님', X(VT, 'VAT_AMT = 53000, ISSUED_VAT_AMT = 95545', "VAT_EVIDENCE_TYPE_CD = 'CARD_SLIP'"), '규칙'),
 ('부가세의 발행 − 취소가 합계와 다름', X(VT, 'SUPPLY_AMT = 640000', "VAT_EVIDENCE_TYPE_CD = 'CARD_SLIP'"), '막힘'),
 ('전기 자료의 매출을 양쪽에 1만 원씩 부풀림', X(JS, 'JOURNAL_AMT = 344000', 'JOURNAL_SUMMARY_ID = 1') + X(JS, 'JOURNAL_AMT = 313636', 'JOURNAL_SUMMARY_ID = 2'), '규칙'),
 ('배송 중 운임의 월말 잔액이 배분 표와 다름', X(MB, 'EARNED_AMT = 9300, CLOSING_BALANCE_AMT = 3500, LEDGER_TOTAL_AMT = 3500', "BALANCE_TYPE_CD = 'UNRECOGNIZED_FREIGHT'"), '규칙'),
 # 조정
 ('조정 30만 원을 그대로 되돌림', FIX(-300000), 'OK'),
 ('정정 금액이 원래와 다름', FIX(-200000), '규칙'),
 ('정정이 같은 부호라 두 배가 됨', FIX(300000), '막힘'),
 ('정정을 다시 정정', FIX(-300000) + ' SET @c = LAST_INSERT_ID();' + FIX(300000, "'CORRECT:2'", '@c'), '규칙'),
 ('손실 5만 원 가운데 3만 원, 2만 원 회수', LOSS + REC(-30000, 1) + REC(-20000, 2), 'OK'),
 ('손실 5만 원보다 많은 6만 원을 회수', LOSS + REC(-60000, 1), '규칙'),
 # 대사
 ('S-3 같은 기간의 두 번째 대사 (첫 대사는 끝남)', run(2, 'COMPLETED', DIFFERENCE_CNT=0, DIFFERENCE_AMT=0) + ' SET @r = LAST_INSERT_ID();' + X(RR, 'SUPERSEDED_BY_SETTLEMENT_RUN_ID = @r', 'SETTLEMENT_RUN_ID = 4'), 'OK'),
 ('S-3 같은 기간, 같은 순번의 대사 둘', run(1, 'RUNNING'), 'DB'),
 ('S-3 같은 기간의 대사 둘이 함께 도는 중 (순번 2와 3)', run(2, 'RUNNING') + run(3, 'RUNNING'), 'OK'),
 ('S-3 새 대사가 끝났는데 앞 대사를 대체하지 않음', run(2, 'COMPLETED'), '규칙'),
 ('끝난 대사가 자기보다 앞선 대사로 대체됨', run(2, 'COMPLETED') + ' SET @r = LAST_INSERT_ID();' + X(RR, 'SUPERSEDED_BY_SETTLEMENT_RUN_ID = 4', 'SETTLEMENT_RUN_ID = @r'), '규칙'),
 ('대사의 차이 건수가 실제 차이 행과 다름', X(RR, 'DIFFERENCE_CNT = 1', 'SETTLEMENT_RUN_ID = 4'), '규칙'),
 # 마감
 ('열린 차이가 있는데 0건으로 적고 마감', T.CLOSE11, '규칙'),
 ('열린 차이를 까닭과 함께 적고 마감', T.CLOSE11.replace('OPEN_DIFFERENCE_CNT = 0', "OPEN_DIFFERENCE_CNT = (SELECT n FROM (SELECT COUNT(*) n FROM " + DF + " WHERE DIFFERENCE_STATUS_CD IN ('OPEN', 'IN_PROGRESS')) q), CLOSING_NOTE_CN = '12월에 확인'"), 'OK'),
 ('10월을 다시 열어 둔 채 11월을 마감', X(CL, "SETTLEMENT_CLOSING_STATUS_CD = 'PRE_CLOSED', CLOSED_AT = NULL, CLOSED_BY_ADMIN_USER_ID = NULL, OPEN_DIFFERENCE_CNT = NULL, HANDED_OVER_AT = NULL, HANDED_OVER_BY_ADMIN_USER_ID = NULL, CLOSE_CANCEL_CNT = 1, CLOSE_CANCEL_REASON_CN = '다시 봄'", 'SETTLEMENT_CLOSING_ID = 1') + T.CLOSE11, '규칙'),
 # 은행, 제휴
 ('같은 PG 지급을 입금 두 줄과 맞춤', MATCH_AGAIN, '막힘'),
 ('PG 입금이라면서 협력사 지급을 가리킴', X(BK, "MATCHED_TABLE_NM = 'SCM_SUPPLIER_PAYMENT'", 'BANK_TRANSACTION_ID = 1'), '규칙'),
 ('예치금 출금액이 은행 거래와 다름', X(BK, 'TRANSACTION_AMT = 30000', 'BANK_TRANSACTION_ID = 2'), '규칙'),
 ('제휴 수수료가 매출 × 요율과 다름', X(AP, 'COMMISSION_AMT = 90000, PAYABLE_AMT = 90000, NET_PAYOUT_AMT = 97000', 'AFFILIATE_PAYOUT_ID = 4'), '규칙'),
 ('개인 제휴처인데 소득세를 떼지 않음', X(AP, 'INCOME_TAX_AMT = 0, LOCAL_INCOME_TAX_AMT = 0, NET_PAYOUT_AMT = 30000', 'AFFILIATE_PAYOUT_ID = 3'), '막힘'),
 ('제휴 지급을 요청한 사람이 승인', X(AP, 'APPROVED_BY_ADMIN_USER_ID = 9', 'AFFILIATE_PAYOUT_ID = 4'), '막힘'),
 ('제휴 지급의 앞 달 이월을 빠뜨림', X(AP, 'CARRIED_IN_AMT = 0, PAYABLE_AMT = 40000, NET_PAYOUT_AMT = 39010', 'AFFILIATE_PAYOUT_ID = 3'), '규칙'),
]

LC = 'SCM_CARGO_LOSS_CLAIM'
ITEM = lambda **k: "LOSS_ITEM_JSON = JSON_ARRAY(JSON_OBJECT(" + ', '.join(f"'{a}', {b}" for a, b in {**dict(cargoShipmentItemId=1, lostQty=20, claimForeignAmt=1240, adjustmentLedgerId=2), **k}.items()) + "))"
NEW = lambda **k: copy(LC, 'CARGO_LOSS_CLAIM_ID', 1, CARGO_LOSS_CLAIM_NO="'LC2612-0009'", **k)
FRESH = dict(ACCEPTED_FOREIGN_AMT='NULL', DECIDED_DT='NULL', DECISION_REASON_CN='NULL', RECEIVED_FOREIGN_AMT=0, RECEIVED_KRW_AMT=0, LOSS_CLAIM_STATUS_CD="'SUBMITTED'")
CASES += [
 # 해외 운송 손실 청구 (V162, WC-453 A)
 ('손실 청구: 증빙 목록이 비었는데 청구함 (하나 이상이어야 함)', X(LC, 'EVIDENCE_JSON = JSON_ARRAY()', '1=1'), '막힘'),
 ('손실 청구: 실은 30개보다 많은 40개를 잃었다고 청구', X(LC, ITEM(lostQty=40), '1=1'), '규칙'),
 ('손실 청구: 잃은 수량이 0', X(LC, ITEM(lostQty=0), '1=1'), '규칙'),
 ('손실 청구: 없는 손실 줄을 가리킴', X(LC, ITEM(adjustmentLedgerId=9999), '1=1'), '규칙'),
 ('손실 청구: 손실이 아닌 10월 택배비 조정을 가리킴', X(LC, ITEM(adjustmentLedgerId=1), '1=1'), '규칙'),
 ('손실 청구: 같은 손실로 보험금을 두 번 청구', NEW(**FRESH), '규칙'),
 ('손실 청구: 첫 청구를 취소하고 다시 청구', X(AL, 'SOURCE_ROW_ID = NULL, SOURCE_TABLE_NM = NULL', '1=0') + NEW(**{**FRESH, 'LOSS_CLAIM_STATUS_CD': "'CANCELED'", 'CLOSED_AT': "'2026-12-01 10:00:00'", 'CLOSE_REASON_CN': "'잘못 냄'"}), 'OK'),
 ('손실 청구: 회수 줄이 다른 손실에서 뺌', X(AL, 'ORIGINAL_ADJUSTMENT_LEDGER_ID = 1', 'ADJUSTMENT_LEDGER_ID = 3'), '규칙'),
 ('손실 청구: 받은 원화가 원장보다 1만 원 많음', X(LC, 'RECEIVED_KRW_AMT = 850000', '1=1'), '규칙'),
 ('손실 청구: 받은 600달러의 원화가 환율로 셈한 값의 열 배', X(LC, 'RECEIVED_KRW_AMT = 8400000', '1=1') + X(AL, 'ADJUSTMENT_AMT = -8400000', 'ADJUSTMENT_LEDGER_ID = 3'), '규칙'),
 ('손실 청구: 작성한 사람이 승인', X(LC, 'APPROVED_BY_ADMIN_USER_ID = 9', '1=1'), '막힘'),
 ('손실 청구: 승인보다 먼저 청구함', X(LC, "SUBMITTED_DT = '2026-11-28'", '1=1'), '규칙'),
 ('손실 청구: 다른 선적의 상품을 청구', X(LC, ITEM(cargoShipmentItemId=9999), '1=1'), '규칙'),
 # 외화 회수금과 수수료 (WC-455 A)
 ('회수: 달러 청구의 회수 줄에 통화와 외화가 비었음', X(AL, 'CURRENCY_CD = NULL, FOREIGN_AMT = NULL', 'ADJUSTMENT_LEDGER_ID = 3') , '규칙'),
 ('회수: 통화와 외화가 비었고 청구의 외화도 0 (원화만 남음)', X(AL, 'CURRENCY_CD = NULL, FOREIGN_AMT = NULL', 'ADJUSTMENT_LEDGER_ID = 3') + X(LC, 'RECEIVED_FOREIGN_AMT = 0', '1=1'), '막힘'),
 ('회수: 통장 금액이 1원 다름', X(BK, 'TRANSACTION_AMT = 830001', 'BANK_TRANSACTION_ID = 4'), '규칙'),
 ('회수: 통장 입금은 맞췄는데 원장의 줄이 다른 은행 거래를 가리킴', X(AL, "LEDGER_KEY_VAL = 'LOSS_RECOVERY:LC2611-0001:OPERATING:OP20261210-9999:2'", 'ADJUSTMENT_LEDGER_ID = 3'), '규칙'),
 ('회수: 수수료 줄이 없음 (통장은 830,000원)', "DELETE FROM " + AL + " WHERE ADJUSTMENT_LEDGER_ID = 4;", '규칙'),
 ('회수: 수수료 줄이 없고 회수도 830,000원으로 적음 (수수료를 숨김, 환율은 5% 안)', "DELETE FROM " + AL + " WHERE ADJUSTMENT_LEDGER_ID = 4;" + X(AL, 'ADJUSTMENT_AMT = -830000', 'ADJUSTMENT_LEDGER_ID = 3') + X(LC, 'RECEIVED_KRW_AMT = 830000', '1=1'), 'OK'),
 ('회수: 환율이 기준율과 10% 다름 (수수료와 통장은 맞음)', X(AL, 'ADJUSTMENT_AMT = -930000', 'ADJUSTMENT_LEDGER_ID = 3') + X(LC, 'RECEIVED_KRW_AMT = 930000', '1=1') + X(BK, 'TRANSACTION_AMT = 920000', 'BANK_TRANSACTION_ID = 4'), '규칙'),
 ('회수: 기준율을 찾을 수 없는 날의 외화 회수', X(AL, "OCCURRED_AT = '2020-01-02 10:00:00'", 'ADJUSTMENT_LEDGER_ID = 3'), '규칙'),
 ('회수: 정정 줄의 외화가 원래 줄과 다름', copy(AL, 'ADJUSTMENT_LEDGER_ID', 3, LEDGER_KEY_VAL="'CORRECTION:3'", ADJUSTMENT_AMT=840000, FOREIGN_AMT=500, CORRECTION_YN="'Y'", ORIGINAL_ADJUSTMENT_LEDGER_ID=3), '규칙'),
 ('회수: 수수료를 두 번 적음 (키만 다름)', copy(AL, 'ADJUSTMENT_LEDGER_ID', 4, LEDGER_KEY_VAL="'RECOVERY_FEE:LC2611-0001:OPERATING:OP20261210-0001:2'"), '규칙'),
 ('회수: 수수료가 다른 청구를 가리킴', X(AL, 'SOURCE_ROW_ID = 9999', 'ADJUSTMENT_LEDGER_ID = 4'), '규칙'),
 ('회수: 수수료가 회수보다 큼 (통장은 나간 것이 됨)', X(AL, 'ADJUSTMENT_AMT = 850000', 'ADJUSTMENT_LEDGER_ID = 4'), '규칙'),
 ('회수: 두 번째 입금 400달러 560,000원, 수수료 없음', copy(AL, 'ADJUSTMENT_LEDGER_ID', 3, LEDGER_KEY_VAL="'LOSS_RECOVERY:LC2611-0001:OPERATING:OP20261220-0002:2'", ADJUSTMENT_AMT=-560000, FOREIGN_AMT=-400)
  + copy(BK, 'BANK_TRANSACTION_ID', 4, BANK_TRANSACTION_NO="'OP20261220-0002'", TRANSACTION_AMT=560000) + X(LC, "RECEIVED_FOREIGN_AMT = 1000, RECEIVED_KRW_AMT = 1400000, LOSS_CLAIM_STATUS_CD = 'RECEIVED', CLOSED_AT = '2026-12-20 12:00:00'", '1=1'), 'OK'),
]

# 조정 요청 (V166, IM-1603 A). 위의 사례는 원장만 바꾸므로, 승인된 요청을 원장에 맞춰 다시 만들어 요청 규칙이 먼저 걸리지 않게 한다
AQ = ST + 'ADJUSTMENT_REQUEST'
_QC = 'LEDGER_KEY_VAL ADJUSTMENT_TYPE_CD ADJUSTMENT_AMT CURRENCY_CD FOREIGN_AMT ADJUSTMENT_YM ORIGINAL_YM ACCOUNT_CD CORRECTION_YN ORIGINAL_ADJUSTMENT_LEDGER_ID RECONCILIATION_DIFFERENCE_ID SOURCE_TABLE_NM SOURCE_ROW_ID OCCURRED_AT REASON_CN REQUESTED_BY_ADMIN_USER_ID'.replace(' ', ', ')
# 외화 회수의 입금 확인서(CARGO_RECOVERY_SLIP)는 원장과 통장에서 거꾸로 만들어, 앞의 사례에서 이 규칙이 먼저 걸리지 않게 한다. 확인서가 틀린 사례는 아래에 따로 있다
_K = lambda n: f"SUBSTRING_INDEX(SUBSTRING_INDEX({AL}.LEDGER_KEY_VAL, ':', {n}), ':', -1)"
_SLIP = (f"IF({AL}.FOREIGN_AMT IS NULL, JSON_ARRAY(JSON_OBJECT('path', 's23.pdf')), JSON_ARRAY(JSON_OBJECT('path', 's23.pdf', 'bankRate', ROUND({AL}.ADJUSTMENT_AMT / {AL}.FOREIGN_AMT, 6), "
         f"'feeAmt', COALESCE((SELECT SUM(f.ADJUSTMENT_AMT) FROM {AL} f WHERE f.LEDGER_KEY_VAL = CONCAT('RECOVERY_FEE:', {_K(2)}, ':', {_K(3)}, ':', {_K(4)})), 0), "
         f"'depositAmt', (SELECT b.TRANSACTION_AMT FROM {BK} b WHERE b.COMPANY_ACCOUNT_CD = {_K(3)} AND b.BANK_TRANSACTION_NO = {_K(4)}))))")
_DEL = f"DELETE FROM {AQ} WHERE ADJUSTMENT_REQUEST_STATUS_CD = 'APPROVED';"
_INS = (f"INSERT INTO {AQ} (ADJUSTMENT_REQUEST_NO, ADJUSTMENT_REQUEST_STATUS_CD, {_QC}, EVIDENCE_JSON, REQUESTED_AT, DECIDED_BY_ADMIN_USER_ID, DECIDED_AT, ADJUSTMENT_LEDGER_ID, CREATED_BY_TYPE_CD, CREATED_BY) "
        f"SELECT CONCAT('AR9901-', LPAD(ADJUSTMENT_LEDGER_ID, 4, '0')), 'APPROVED', {_QC}, {_SLIP}, OCCURRED_AT, APPROVED_BY_ADMIN_USER_ID, APPROVED_AT, ADJUSTMENT_LEDGER_ID, 'BATCH', 'S23' "
        f"FROM {AL} WHERE APPROVED_BY_ADMIN_USER_ID IS NOT NULL AND ADJUSTMENT_TYPE_CD <> 'FOREIGN_EXCHANGE_DIFFERENCE' AND (ADJUSTMENT_TYPE_CD <> 'BULK_SALE' OR CORRECTION_YN = 'Y');")
CASES = [(d, (_DEL + s + _INS) if AL in s else s, w) for d, s, w in CASES]
Q1 = 'ADJUSTMENT_REQUEST_ID = 1'
AF = 'AFFILIATE_PAYOUT_ID = 1'
CASES += [
 ('회수: 청구액을 다 받았는데 환율이 올라 원화가 손실보다 큼 (1,240달러, 1,440원)', _DEL + X(LC, "ACCEPTED_FOREIGN_AMT = 1240, DECISION_REASON_CN = NULL, RECEIVED_FOREIGN_AMT = 1240, RECEIVED_KRW_AMT = 1785600, LOSS_CLAIM_STATUS_CD = 'RECEIVED', CLOSED_AT = '2026-12-20 12:00:00'", '1=1')
  + X(AL, 'FOREIGN_AMT = -1240, ADJUSTMENT_AMT = -1785600', 'ADJUSTMENT_LEDGER_ID = 3') + X(BK, 'TRANSACTION_AMT = 1775600', 'BANK_TRANSACTION_ID = 4') + _INS, 'OK'),
 ('요청: 승인된 뒤 금액을 바꿈', X(AQ, 'ADJUSTMENT_AMT = 310000', Q1), '규칙'),
 ('요청: 승인된 뒤 사유를 바꿈', X(AQ, "REASON_CN = '다른 까닭'", Q1), '규칙'),
 ('요청: 승인된 뒤 발생 일시를 바꿈', X(AQ, 'OCCURRED_AT = OCCURRED_AT - INTERVAL 1 DAY', Q1), '규칙'),
 ('요청: 승인된 뒤 대사 차이 건을 바꿈', X(AQ, 'RECONCILIATION_DIFFERENCE_ID = IF(RECONCILIATION_DIFFERENCE_ID <=> 2, 1, 2)', Q1), '규칙'),
 ('요청: 결정 일시가 원장의 승인 일시와 다름', X(AQ, 'DECIDED_AT = DECIDED_AT + INTERVAL 1 DAY', Q1), '규칙'),
 ('요청: 올리기 전에 승인함', X(AQ, "REQUESTED_AT = '2027-01-01 10:00:00'", Q1), '막힘'),
 ('요청: 사람이 직접 올린 요청의 증빙이 []', X(AQ, 'EVIDENCE_JSON = JSON_ARRAY()', 'ADJUSTMENT_REQUEST_ID = 11'), '막힘'),
 ('요청: 사람이 직접 올린 요청의 증빙이 없음', X(AQ, 'EVIDENCE_JSON = NULL', 'ADJUSTMENT_REQUEST_ID = 11'), '막힘'),
 ('요청: 사람이 직접 올린 요청의 증빙이 배열이 아님', X(AQ, "EVIDENCE_JSON = JSON_OBJECT('path', 'a.pdf')", 'ADJUSTMENT_REQUEST_ID = 11'), '막힘'),
 ('요청: 외화 회수의 요청에 증빙이 없음 (WC-455 A 뒤로는 확인서가 있어야 함)', X(AQ, 'EVIDENCE_JSON = NULL', 'ADJUSTMENT_REQUEST_ID = 3'), '규칙'),
 ('회수: 외화로 손실보다 많이 받음 (1,300달러를 받고 1,240달러는 손실)', _DEL + X(LC, "ACCEPTED_FOREIGN_AMT = 1240, DECISION_REASON_CN = NULL, RECEIVED_FOREIGN_AMT = 1300, RECEIVED_KRW_AMT = 1807000, LOSS_CLAIM_STATUS_CD = 'OVER_RECEIVED'", '1=1')
  + X(AL, 'FOREIGN_AMT = -1300, ADJUSTMENT_AMT = -1807000', 'ADJUSTMENT_LEDGER_ID = 3') + X(BK, 'TRANSACTION_AMT = 1797000', 'BANK_TRANSACTION_ID = 4') + _INS, '규칙'),
 ('요청: 요청한 사람이 승인', X(AQ, 'DECIDED_BY_ADMIN_USER_ID = REQUESTED_BY_ADMIN_USER_ID', Q1), '막힘'),
 ('요청: 요청한 사람을 지우고 승인 (관리자가 만든 줄)', X(AQ, "REQUESTED_BY_ADMIN_USER_ID = NULL, CREATED_BY_TYPE_CD = 'ADMIN'", Q1), '막힘'),
 ('요청: 승인된 요청을 대기로 되돌림', X(AQ, "ADJUSTMENT_REQUEST_STATUS_CD = 'REQUESTED', DECIDED_BY_ADMIN_USER_ID = NULL, DECIDED_AT = NULL, ADJUSTMENT_LEDGER_ID = NULL", Q1), '막힘'),
 ('요청: 승인된 요청을 지움', f"DELETE FROM {AQ} WHERE {Q1};", '규칙'),
 ('요청: 같은 내용을 대기로 또 올림', copy(AQ, 'ADJUSTMENT_REQUEST_ID', 11, ADJUSTMENT_REQUEST_NO="'AR2612-9001'"), '막힘'),
 ('요청: 반려된 뒤 같은 내용을 다시 올림 (대기 건은 거둠)', X(AQ, "ADJUSTMENT_REQUEST_STATUS_CD = 'WITHDRAWN', DECIDED_BY_ADMIN_USER_ID = 9, DECIDED_AT = '2026-12-06 10:00:00', DECISION_REASON_CN = '거둠'", 'ADJUSTMENT_REQUEST_ID = 11') + copy(AQ, 'ADJUSTMENT_REQUEST_ID', 11, ADJUSTMENT_REQUEST_NO="'AR2612-9001'", ADJUSTMENT_REQUEST_STATUS_CD="'REQUESTED'", DECIDED_BY_ADMIN_USER_ID='NULL', DECIDED_AT='NULL', DECISION_REASON_CN='NULL'), 'OK'),
 ('제휴: 지급 완료인데 맞은 출금이 없음', f"DELETE FROM {BK} WHERE BANK_TRANSACTION_ID = 5;", '규칙'),
 ('제휴: 지급액과 출금이 1원 다름', X(BK, 'TRANSACTION_AMT = 145051', 'BANK_TRANSACTION_ID = 5'), '규칙'),
 ('제휴: 이체 번호가 다름', X(BK, "TRANSFER_REFERENCE_NO = 'AF2610-9999'", 'BANK_TRANSACTION_ID = 5'), '규칙'),
 ('제휴: 같은 지급을 출금 두 건과 맞춤 (두 번 보냄)', copy(BK, 'BANK_TRANSACTION_ID', 5, BANK_TRANSACTION_NO="'S23-AF'"), '막힘'),
 ('제휴: 지급을 입금과 맞춤', X(BK, "BANK_DIRECTION_CD = 'DEPOSIT'", 'BANK_TRANSACTION_ID = 5'), '막힘'),
]

# 입금 확인서 (CARGO_RECOVERY_SLIP)와 덜 받고 종결한 청구 (27번 5cb6f2816)
Q3 = 'ADJUSTMENT_REQUEST_ID = 3'
EV = lambda *o: 'EVIDENCE_JSON = JSON_ARRAY(' + ', '.join(o) + ')'
SL = lambda r=1400, f=10000, d=830000: f"JSON_OBJECT('path', 's.pdf', 'bankRate', {r}, 'feeAmt', {f}, 'depositAmt', {d})"
WAIT = lambda ev, **k: copy(AQ, 'ADJUSTMENT_REQUEST_ID', 3, ADJUSTMENT_REQUEST_NO="'AR2612-9002'", LEDGER_KEY_VAL="'LOSS_RECOVERY:LC2611-0001:OPERATING:OP20261220-0002:2'", ADJUSTMENT_AMT=-560000, FOREIGN_AMT=-400, ADJUSTMENT_REQUEST_STATUS_CD="'REQUESTED'",
  DECIDED_BY_ADMIN_USER_ID='NULL', DECIDED_AT='NULL', DECISION_REASON_CN='NULL', ADJUSTMENT_LEDGER_ID='NULL', EVIDENCE_JSON=ev, **k)
SHORT = X(LC, "LOSS_CLAIM_STATUS_CD = 'CLOSED_SHORT', CLOSED_AT = '2026-12-15 10:00:00', CLOSE_REASON_CN = '일부만 지급', CLOSE_APPROVED_BY_ADMIN_USER_ID = 12", 'CARGO_LOSS_CLAIM_ID = 1')
def again(usd, krw, claim):
    """첫 청구에서 600달러를 받고 끝낸 뒤 새 청구로 usd를 받음. 요청과 확인서, 통장까지 모두 앞뒤가 맞는 자료"""
    return (_DEL + SHORT + NEW(LOSS_ITEM_JSON=f"JSON_ARRAY(JSON_OBJECT('cargoShipmentItemId', 1, 'lostQty', 20, 'claimForeignAmt', {claim}, 'adjustmentLedgerId', 2))", CLAIM_FOREIGN_AMT=claim, CLAIM_KRW_AMT=claim * 1390, CLOSE_APPROVED_BY_ADMIN_USER_ID="NULL", ACCEPTED_FOREIGN_AMT=usd, DECISION_REASON_CN='NULL',
      RECEIVED_FOREIGN_AMT=usd, RECEIVED_KRW_AMT=krw, LOSS_CLAIM_STATUS_CD="'RECEIVED'", CLOSED_AT="'2026-12-20 12:00:00'", CLOSE_REASON_CN='NULL') + ' SET @c = LAST_INSERT_ID();'
      + copy(AL, 'ADJUSTMENT_LEDGER_ID', 3, LEDGER_KEY_VAL="'LOSS_RECOVERY:LC2612-0009:OPERATING:OP20261220-0002:2'", ADJUSTMENT_AMT=-krw, FOREIGN_AMT=-usd, SOURCE_ROW_ID='@c')
      + copy(BK, 'BANK_TRANSACTION_ID', 4, BANK_TRANSACTION_NO="'OP20261220-0002'", TRANSACTION_AMT=krw, MATCHED_ROW_ID='@c') + _INS)
CASES += [
 ('확인서: 수수료를 숨기고 830,000원만 적었는데 확인서는 옳음', _DEL + f"DELETE FROM {AL} WHERE ADJUSTMENT_LEDGER_ID = 4;" + X(AL, 'ADJUSTMENT_AMT = -830000', 'ADJUSTMENT_LEDGER_ID = 3') + X(LC, 'RECEIVED_KRW_AMT = 830000', '1=1') + _INS
  + X(AQ, EV(SL()), "LEDGER_KEY_VAL LIKE 'LOSS_RECOVERY:LC2611-0001:%'"), '규칙'),
 ('확인서: 환율의 자릿수를 잘못 옮김 (14,000)', X(AQ, EV(SL(r=14000)), Q3), '규칙'),
 ('확인서: 환율이 0', X(AQ, EV(SL(r=0)), Q3), '규칙'),
 ('확인서: 확인서가 두 장이고 둘째 장의 환율이 다름', X(AQ, EV(SL(), SL(r=1390)), Q3), '규칙'),
 ('확인서: 둘째 장에 환율이 없고 수수료가 50,000원', X(AQ, EV(SL(), "JSON_OBJECT('path', 'b.pdf', 'feeAmt', 50000)"), Q3), '규칙'),
 ('확인서: 세 값이 두 장에 나뉘어 있음', X(AQ, EV("JSON_OBJECT('path', 'a.pdf', 'bankRate', 1400)", "JSON_OBJECT('path', 'b.pdf', 'feeAmt', 10000, 'depositAmt', 830000)"), Q3), '규칙'),
 ('확인서: 앞에 값이 없는 다른 증빙이 있음', X(AQ, EV("JSON_OBJECT('path', 'photo.jpg')", SL()), Q3), 'OK'),
 ('확인서: 값이 글자 "1400"', X(AQ, EV(SL("'1400'", "'10000'", "'830000'")), Q3), 'OK'),
 ('확인서: 값이 쉼표가 든 글자 "1,400"', X(AQ, EV(SL("'1,400'")), Q3), '규칙'),
 ('확인서: 승인 전 요청의 환율이 다름', WAIT(f"JSON_ARRAY({SL(1390, 0, 560000)})"), '규칙'),
 ('확인서: 승인 전 요청에 확인서가 없음', WAIT("JSON_ARRAY(JSON_OBJECT('path', 'a.pdf'))"), '규칙'),
 ('확인서: 승인 전의 옳은 요청 (통장은 아직)', WAIT(f"JSON_ARRAY({SL(1400, 0, 560000)})"), 'OK'),
 ('다시 청구: 600달러를 받고 끝낸 뒤 남은 640달러를 새 청구로 받음', again(640, 896000, 640), 'OK'),
 ('다시 청구: 600달러를 받고 끝낸 뒤 1,240달러를 또 받음 (손실보다 600달러 많음)', again(1240, 1736000, 1240), '규칙'),
]


if __name__ == '__main__':
    B.CASES = CASES
    B.main()
