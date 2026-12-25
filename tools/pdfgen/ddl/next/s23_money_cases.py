# 23번 독립 시험: 27번의 금액 규칙 15개에 다른 틀린 값을 넣어 본다. (사례, 문장, 근거). DB가 받아 준 틀린 값을 규칙이 하나도 찾지 못하면 "놓침"이다. 합치지 않는 가지
import re, sys, os
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import test_p4_upgrade as T
VN, V, N = T.VN, T.V, T.N
P2 = "UPDATE SCM_SUPPLIER_PAYMENT SET LEDGER_TOTAL_KRW_AMT = {0}, SUPPLY_AMT = {0}, VAT_AMT = FLOOR({0}/10), PAYMENT_KRW_AMT = {0} + FLOOR({0}/10), PAYMENT_FOREIGN_AMT = {0} + FLOOR({0}/10) WHERE SUPPLIER_PAYMENT_ID = 2;"
CASES = [
 ('매입 확정 금액이 발주 단가 × 수량보다 2만 원 크고 지급도 그대로 따라감', "UPDATE SCM_PURCHASE_LEDGER SET FOREIGN_AMT = 380000, KRW_AMT = 380000 WHERE PURCHASE_LEDGER_ID = 2;" + P2.format(362000), '단가'),
 ('매입 확정 수량 25개, 받은 것은 20개', "UPDATE SCM_PURCHASE_LEDGER SET LEDGER_QTY = 25 WHERE PURCHASE_LEDGER_ID = 2;", 'I-6'),
 ('매입 원장의 협력사가 발주의 협력사와 다름', "UPDATE SCM_PURCHASE_LEDGER SET SUPPLIER_VENDOR_ID = 96 WHERE PURCHASE_LEDGER_ID IN (2, 3);", '협력사'),
 ('A 협력사 지급에 B 협력사의 원장이 묶임', "UPDATE SCM_PURCHASE_LEDGER SET SUPPLIER_PAYMENT_ID = 2 WHERE PURCHASE_LEDGER_ID = 1;" + P2.format(3942000) + "UPDATE SCM_SUPPLIER_PAYMENT SET SUPPLIER_PAYMENT_TYPE_CD = 'LATE_INTEREST', BASE_SUPPLIER_PAYMENT_ID = 2, DUE_BASE_TYPE_CD = 'ACTUAL_PAYMENT', DUE_BASE_DT = '2027-01-14', LEGAL_DUE_DT = '2027-01-04', LATE_INTEREST_RT = 15 WHERE SUPPLIER_PAYMENT_ID = 4;", '협력사'),
 ('취소한 지급이 매입 원장을 놓지 않음 (그 매입은 다시 지급되지 못함)', "UPDATE SCM_SUPPLIER_PAYMENT SET SUPPLIER_PAYMENT_STATUS_CD = 'CANCELED' WHERE SUPPLIER_PAYMENT_ID = 3;", 'I-10'),
 ('입고 원가의 상품 금액이 매입 원장과 다름', "UPDATE SCM_RECEIPT_COST SET GOODS_FOREIGN_AMT = 370000, GOODS_KRW_AMT = 370000, TOTAL_COST_AMT = 2030000, CONFIRMED_UNIT_COST_AMT = 101500 WHERE RECEIPT_COST_ID = 1;", '원가'),
 ('원가 수량 25개, 받은 것은 20개', "UPDATE SCM_RECEIPT_COST SET RECEIPT_QTY = 25, CONFIRMED_UNIT_COST_AMT = 80800 WHERE RECEIPT_COST_ID = 1;", 'I-6'),
 ('원가의 부대비가 없는 청구 번호를 가리킴', "UPDATE SCM_RECEIPT_COST SET LANDED_COST_JSON = JSON_SET(LANDED_COST_JSON, '$.DOMESTIC_FREIGHT.\"청구\"', JSON_ARRAY(999)) WHERE RECEIPT_COST_ID = 1;", 'I-8'),
 ('국내 운송비 청구를 원가에는 관세로 나눔', "UPDATE SCM_RECEIPT_COST SET LANDED_COST_JSON = JSON_OBJECT('CUSTOMS_DUTY', JSON_OBJECT('금액', 40000, '청구', JSON_ARRAY(1))) WHERE RECEIPT_COST_ID = 1;", 'I-8'),
 ('취소한 청구가 원가에 그대로 남음', "UPDATE SCM_LANDED_COST_CHARGE SET CHARGE_STATUS_CD = 'CANCELED', CANCEL_REASON_CN = '중복 청구', ALLOCATED_AT = NULL WHERE LANDED_COST_CHARGE_ID = 1;", 'I-8'),
 ('부대비 청구의 환율이 고시와 다름', "UPDATE SCM_LANDED_COST_CHARGE SET EXCHANGE_RATE_VAL = 1500, CHARGE_KRW_AMT = 450000 WHERE LANDED_COST_CHARGE_ID = 2;", 'WC-413'),
 ('선급 상계의 환율이 고시와 다름', "UPDATE SCM_PURCHASE_LEDGER SET EXCHANGE_RATE_VAL = 1500, KRW_AMT = -837000 WHERE PURCHASE_LEDGER_ID = 5;", 'WC-413'),
 ('확인하지 않은 수기 매매기준율로 매입 확정', "UPDATE SCM_EXCHANGE_RATE SET RATE_INPUT_METHOD_CD = 'MANUAL' WHERE EXCHANGE_RATE_ID = 2;", 'WC-413'),
 ('달러로 산 상품을 엔화 과세환율로 신고', "UPDATE SCM_EXCHANGE_RATE SET CURRENCY_CD = 'JPY' WHERE EXCHANGE_RATE_ID = 3;", 'WC-413'),
 ('상품과 선적의 관세가 함께 10만 원 (세율 13%면 389,750원)', "UPDATE SCM_CARGO_SHIPMENT_ITEM SET CUSTOMS_DUTY_AMT = 100000 WHERE CARGO_SHIPMENT_ITEM_ID = 1; UPDATE SCM_CARGO_SHIPMENT SET CUSTOMS_DUTY_AMT = 100000 WHERE CARGO_SHIPMENT_ID = 1;", 'I-7'),
 ('과세 상품 금액이 1,860달러 × 과세환율보다 작고 합계만 맞음', "UPDATE SCM_CARGO_SHIPMENT_ITEM SET GOODS_CUSTOMS_AMT = 2000000, CUSTOMS_VALUE_KRW_AMT = 2416400 WHERE CARGO_SHIPMENT_ITEM_ID = 1; UPDATE SCM_CARGO_SHIPMENT SET CUSTOMS_VALUE_KRW_AMT = 2416400 WHERE CARGO_SHIPMENT_ID = 1;", 'I-7'),
 ('30개 발주에 40개를 선적', "UPDATE SCM_CARGO_SHIPMENT_ITEM SET SHIPPED_QTY = 40 WHERE CARGO_SHIPMENT_ITEM_ID = 1;", 'I-4'),
 ('업체 반품의 합의 금액 18,000원과 다른 28,000원을 뺌', "UPDATE SCM_PURCHASE_LEDGER SET FOREIGN_AMT = -28000, KRW_AMT = -28000 WHERE PURCHASE_LEDGER_ID = 3;" + P2.format(332000), 'WC-408'),
 ('하도급 발주의 매입을 하도급이 아닌 것으로 적음', "UPDATE SCM_PURCHASE_LEDGER SET SUBCONTRACT_ACT_APPLIED_YN = 'N' WHERE PURCHASE_LEDGER_ID = 2;", 'WC-405'),
 ('운영자재 월 자료의 사유가 틀림: 구매 500을 구매 400, 조정 100으로', "UPDATE INV_SUPPLY_MONTHLY_SNAPSHOT SET MONTH_PURCHASE_QTY = 400, MONTH_ADJUST_NORMAL_QTY = 100 WHERE SUPPLY_MONTHLY_SNAPSHOT_ID = 1;", 'I-3'),
 ('운영자재 11월 자료 없이 12월이 월초 0에서 시작', "INSERT INTO INV_SUPPLY_MONTHLY_SNAPSHOT (SUPPLY_STOCK_ID, SNAPSHOT_YM, NORMAL_QTY, OPENING_NORMAL_QTY, MONTH_ADJUST_NORMAL_QTY, CREATED_BY_TYPE_CD, CREATED_BY) VALUES (1, '202612', 498, 0, 498, 'SYSTEM', 'TEST');", 'I-3'),
 ('운영자재 정정이 원래 1장이 아니라 3장을 되돌림', "INSERT INTO INV_SUPPLY_LEDGER (SUPPLY_STOCK_ID, SUPPLY_LEDGER_REASON_CD, LEDGER_KEY_VAL, BUSINESS_DT, NORMAL_DELTA_QTY, REVERSED_SUPPLY_LEDGER_ID, REASON_NOTE_CN, CREATED_BY_TYPE_CD, CREATED_BY, CREATED_AT) VALUES (1, 'PACKAGING_USE', 'REVERSAL:S23', '2026-11-14', 3, 2, '잘못 뺌', 'SYSTEM', 'TEST', '2026-11-14 10:00:00'); UPDATE INV_SUPPLY_STOCK SET NORMAL_QTY = 501 WHERE SUPPLY_STOCK_ID = 1;", 'IC-602'),
]


def checked(e):   # 제약이 아닌 오류(1146 표 없음 등)는 "막음"이 아니라 시험 무효 (27번이 찾음)
    c = re.search(r'ERROR (\d+)', e[0]) if e else None
    if e and (not c or c.group(1) not in ('1048', '1062', '1364', '1451', '1452', '3819')): sys.exit('[S23] 시험 무효, 제약이 아닌 오류: ' + e[0][:300])
    return e


def main():
    fs = [f for f in VN.vfiles() if N.vno(f) <= 169 or 314 <= N.vno(f) <= 349]; m = V.start(); tally = {}
    try:
        m.run('CREATE DATABASE p4money;', db=None); e = T.load(m, 'p4money', fs)
        if e: sys.exit('끝까지 만들지 못함: ' + e)
        _o, e = m.run(VN.rows_sql(T.columns(fs))[0], db='p4money', force=True)
        if e: sys.exit(f'테스트 행을 넣지 못함: {e[0]}')
        chk = 'SET NAMES utf8mb4;\n' + T.read(T.SQL)
        def hits(b):
            o, e = m.run('SET NAMES utf8mb4; START TRANSACTION;\n' + b + getattr(T, 'PROOF', '') + '\n' + chk + 'ROLLBACK;\n', db='p4money')
            return [x.split('\t')[0] for x in o.splitlines() if x.split('\t')[-1] != '0'], checked(e)
        base = hits(''); print('고치지 않은 자료:', base)
        if base[1]: sys.exit('[S23] 시험 무효: 고치지 않은 자료에서 규칙이 오류')
        for i, (d, s, why) in enumerate(CASES, 1):
            r, e = hits(s); k = 'DB가 막음' if e else '찾음' if r else '놓침'; tally[k] = tally.get(k, 0) + 1
            print(f'[S23] {i:2} {k} | {d} | {why} | {(e[0] if e else ", ".join(r))}'[:420])
        print('[S23] 합계', tally)
    finally:
        import subprocess; subprocess.run(['docker', 'rm', '-f', '-v', V.NAME], capture_output=True)


if __name__ == '__main__': main()
