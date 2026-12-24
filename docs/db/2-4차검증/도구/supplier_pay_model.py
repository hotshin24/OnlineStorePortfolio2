# 협력사 대금 초안의 규칙을 글 그대로 옮겨 넣어 본다 (SQLite. NULL이면 통과하는 것은 MySQL과 같지만 실제 MySQL은 아님). 23번
import sqlite3
D = sqlite3.connect(':memory:')
D.execute("""CREATE TABLE PAY (CUR, TYPE, ST, PAY_KRW, PAY_CUR, LEDGER, VAT, REQ, APP,
 CHECK (CUR <> 'KRW' OR TYPE NOT IN ('BALANCE','MONTHLY') OR PAY_KRW IS NULL OR PAY_KRW = LEDGER + COALESCE(VAT, 0)))""")
D.execute("CREATE TABLE RET (ST, BY_, APP, APP_AT, CHECK (ST NOT IN ('APPROVED','COMPLETED') OR APP_AT IS NOT NULL), CHECK (APP IS NULL OR APP <> BY_))")
def put(what, t, v, want):
    try: D.execute(f"INSERT INTO {t} VALUES ({','.join('?' * len(v))})", v); got = '들어감'
    except sqlite3.IntegrityError: got = '거절'
    print(f"{'  ' if got == want else '✗ '}{what}: 맞는 답 {want}, 초안의 규칙 {got}")
L = 6650000
put('원장 665만 + 부가세 66.5만 = 731.5만', 'PAY', ('KRW', 'BALANCE', 'APPROVED', 7315000, 7315000, L, 665000, 1, 2), '들어감')
put('부가세 칸은 채우고 665만만 보냄', 'PAY', ('KRW', 'BALANCE', 'APPROVED', L, L, L, 665000, 1, 2), '거절')
put('부가세 칸을 비우고 665만만 보냄', 'PAY', ('KRW', 'BALANCE', 'APPROVED', L, L, L, None, 1, 2), '거절')
put('원화 금액을 비운 채 승인', 'PAY', ('KRW', 'BALANCE', 'APPROVED', None, 9990000, L, 665000, 1, 2), '거절')
put('원화 지급인데 두 금액 칸이 서로 다름', 'PAY', ('KRW', 'BALANCE', 'APPROVED', 7315000, 73150000, L, 665000, 1, 2), '거절')
put('승인한 사람 없이 업체 반품 완료', 'RET', ('COMPLETED', 1, None, '2026-12-25'), '거절')
put('쓴 사람이 업체 반품을 승인', 'RET', ('APPROVED', 1, 1, '2026-12-25'), '거절')
print('다시 보내기: 7,315,000원을 SP2611-0001로 보냈는데 답이 없다')
for r in ('나갔음', '돌아왔음'):
    for rule, resend in (('모르면 -2로 다시 보냄', True), ('돌아온 것을 확인한 뒤에만 -2', r == '돌아왔음')):
        print(f'   실제로는 {r} / {rule}: 협력사가 받은 돈 {(r == "나갔음") * 7315000 + resend * 7315000:,}원')
