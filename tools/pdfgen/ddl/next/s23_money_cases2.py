# 23번 독립 시험: 27번의 금액 규칙 31개에 두 번째로 다른 틀린 값을 넣어 본다. (사례, 문장, 근거). DB가 받아 준 틀린 값을 규칙이 하나도 찾지 못하면 "놓침"이다. 합치지 않는 가지
import re, sys, os
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import test_p4_upgrade as T
VN, V, N = T.VN, T.V, T.N
L = ("INSERT INTO SCM_PURCHASE_LEDGER (LEDGER_KEY_VAL, PURCHASE_LEDGER_EVENT_CD, SUPPLIER_VENDOR_ID, PURCHASE_ORDER_LINE_ID, INBOUND_PLAN_ID, RECEIPT_LINE_ID, LEDGER_QTY, CURRENCY_CD, FOREIGN_AMT, EXCHANGE_RATE_VAL, KRW_AMT, OCCURRED_AT, SUBCONTRACT_ACT_APPLIED_YN, CREATED_BY_TYPE_CD, CREATED_BY) VALUES ")
PAY = ("INSERT INTO SCM_SUPPLIER_PAYMENT (SUPPLIER_PAYMENT_ID, SUPPLIER_PAYMENT_NO, SUPPLIER_VENDOR_ID, SUPPLIER_PAYMENT_TYPE_CD, CURRENCY_CD, PAYMENT_FOREIGN_AMT, LEDGER_TOTAL_KRW_AMT, SUBCONTRACT_ACT_APPLIED_YN, DUE_BASE_TYPE_CD, DUE_BASE_DT, LEGAL_DUE_DT, AGREED_PAYMENT_DT, PAYMENT_MEANS_CD, BASE_SUPPLIER_PAYMENT_ID, LATE_INTEREST_RT, CREATED_BY_TYPE_CD, CREATED_BY) VALUES ")
SPLIT = T.SPLIT % (8, 144000, 144000, '2026-11-05 10:00:00')
CASES = [
 ('이미 지급한 매입 20장을 12장과 8장으로 나눈 뒤, 되돌린 줄은 빼고 12장만 다시 지급에 묶음 (216,000원을 두 번 줌)', SPLIT + PAY + "(9, 'SP2612-0009', 92, 'MONTHLY', 'KRW', 216000, 216000, 'Y', 'RECEIPT_DATE', '2026-11-05', '2027-01-04', '2026-12-30', 'BANK_TRANSFER', NULL, NULL, 'SYSTEM', 'TEST'); UPDATE SCM_PURCHASE_LEDGER SET SUPPLIER_PAYMENT_ID = 9 WHERE LEDGER_KEY_VAL = 'CONFIRM:RECEIPT:1:2:1';", 'I-10'),
 ('배가 떠날 때 산 것으로 적은 30장을 창고에 들어올 때 또 삼 (같은 물건의 매입이 두 번)', "UPDATE SCM_RECEIPT_LINE SET COUNTED_QTY = 30, RECEIVED_QTY = 30 WHERE RECEIPT_LINE_ID = 5;" + L + "('CONFIRM:RECEIPT:5', 'CONFIRM', 91, 9002, 2, 5, 30, 'USD', 1860, 1392.5, 2590050, '2026-11-20 18:00:00', 'N', 'SYSTEM', 'TEST');", 'WC-240'),
 ('되돌린 행의 금액은 맞는데 수량을 20이 아니라 19만 되돌림', SPLIT.replace('1, 1, -20,', '1, 1, -19,'), 'I-6'),
 ('11월 5일에 받은 물건의 매입을 11월 28일로 적음 (지급 기한의 기산이 늦어짐)', "UPDATE SCM_PURCHASE_LEDGER SET OCCURRED_AT = '2026-11-28 10:00:00' WHERE PURCHASE_LEDGER_ID = 2;", 'WC-240'),
 ('하도급 지급의 기산일을 받은 날이 아니라 23일 뒤로 적어 법정 기한도 늦춤', "UPDATE SCM_SUPPLIER_PAYMENT SET DUE_BASE_DT = '2026-11-28', LEGAL_DUE_DT = '2027-01-27' WHERE SUPPLIER_PAYMENT_ID = 2;", 'WC-263'),
 ('법정 지급 기한이 기산일부터 60일이 아니라 91일', "UPDATE SCM_SUPPLIER_PAYMENT SET LEGAL_DUE_DT = '2027-02-04' WHERE SUPPLIER_PAYMENT_ID = 2;", 'WC-263'),
 ('다른 발주의 국내 운송비를 이 발주의 입고 원가에 넣음 (종류와 합계는 맞음)', "UPDATE SCM_LANDED_COST_CHARGE SET PURCHASE_ORDER_ID = 4 WHERE LANDED_COST_CHARGE_ID = 1;", 'I-8'),
 ('관세 청구 489,750원, 신고한 관세는 389,750원', "UPDATE SCM_LANDED_COST_CHARGE SET CHARGE_FOREIGN_AMT = 489750, CHARGE_KRW_AMT = 489750 WHERE LANDED_COST_CHARGE_ID = 3;", 'I-7'),
 ('선급을 보낸 발주가 다른 협력사의 발주', "UPDATE SCM_SUPPLIER_PAYMENT SET PURCHASE_ORDER_ID = 3 WHERE SUPPLIER_PAYMENT_ID = 1;", 'WC-429'),
 ('업체 반품은 9003번 줄의 것인데 대금은 9001번 줄에서 뺌', "UPDATE SCM_VENDOR_RETURN SET PURCHASE_ORDER_LINE_ID = 9003 WHERE VENDOR_RETURN_ID = 1;", 'WC-411'),
 ('업체 반품의 합의는 18,000달러인데 18,000원을 뺌', "UPDATE SCM_VENDOR_RETURN SET CURRENCY_CD = 'USD' WHERE VENDOR_RETURN_ID = 1;", 'WC-411'),
 ('기한보다 먼저 준 대금에 지연 이자 10일치를 줌', PAY + "(9, 'SP2612-0009', 92, 'LATE_INTEREST', 'KRW', 1600, 0, 'Y', 'ACTUAL_PAYMENT', '2027-01-14', '2027-01-04', '2027-01-20', 'BANK_TRANSFER', 2, 15.5, 'SYSTEM', 'TEST');", 'WC-263'),
]
GOOD = [
 ('나눈 매입의 되돌린 줄과 두 줄을 같은 지급에 함께 묶음 (더 줄 돈 0원, 초안)', SPLIT),
 ('업체 반품의 합의를 18,000원에서 17,000원으로 고치고 되돌린 뒤 다시 뺌', "UPDATE SCM_VENDOR_RETURN SET AGREED_DEDUCTION_AMT = 17000, DIFFERENCE_APPROVED_BY_ADMIN_USER_ID = 9 WHERE VENDOR_RETURN_ID = 1; INSERT INTO SCM_PURCHASE_LEDGER (LEDGER_KEY_VAL, PURCHASE_LEDGER_EVENT_CD, SUPPLIER_VENDOR_ID, PURCHASE_ORDER_LINE_ID, CURRENCY_CD, FOREIGN_AMT, KRW_AMT, OCCURRED_AT, DEDUCTION_REASON_CD, VENDOR_RETURN_ID, DEDUCTION_CONDITION_KEY_VAL, SUBCONTRACT_ACT_APPLIED_YN, SUPPLIER_AGREED_AT, DEDUCTION_NOTICE_ISSUED_AT, ORIGINAL_PURCHASE_LEDGER_ID, CREATED_BY_TYPE_CD, CREATED_BY) VALUES ('CORRECTION:3', 'CORRECTION', 92, 9001, 'KRW', 18000, 18000, '2026-12-01 10:00:00', NULL, NULL, NULL, 'Y', NULL, NULL, 3, 'SYSTEM', 'TEST'), ('DEDUCT:RETURN:1:2', 'DEDUCTION', 92, 9001, 'KRW', -17000, -17000, '2026-12-01 10:00:00', 'DEFECT', 1, 'DEFECT', 'Y', '2026-12-01 09:00:00', '2026-12-01 09:30:00', NULL, 'SYSTEM', 'TEST');"),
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
        for d, s in GOOD:
            r, e = hits(s); print(f"[S23] 옳은 값 {'DB가 막음' if e else '잘못 걸림' if r else '걸리지 않음'} | {d} | {(e[0] if e else ', '.join(r))}"[:420])
        print('[S23] 받았는데 매입이 없는 입고 줄:', m.run("SELECT GROUP_CONCAT(r.RECEIPT_LINE_ID) FROM SCM_RECEIPT_LINE r WHERE r.RECEIVED_QTY > 0 AND NOT EXISTS (SELECT 1 FROM SCM_PURCHASE_LEDGER l WHERE l.RECEIPT_LINE_ID = r.RECEIPT_LINE_ID);", db='p4money')[0])
    finally:
        import subprocess; subprocess.run(['docker', 'rm', '-f', '-v', V.NAME], capture_output=True)


if __name__ == '__main__': main()
