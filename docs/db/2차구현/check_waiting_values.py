# 새 FK가 걸릴 1차 칸 10개에 이미 값이 든 INSERT·UPDATE가 있는지 본다 (시드, 데모, 테스트 데이터, 위반 사례, 백엔드 코드). DB 필요 없음.
# 사용(저장소 루트): python3 docs/db/2차구현/check_waiting_values.py
import glob, os, re, sys
R = os.path.dirname(os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__)))))
C = {'BIRTHDAY_COUPON_DISCOUNT_POLICY_ID', 'GRADE_COUPON_PACK_ID', 'INSTANT_DISCOUNT_POLICY_ID', 'DELIVERY_FEE_MEMBER_COUPON_ID', 'EMPLOYEE_ANNUAL_DISCOUNT_LIMIT_ID',
     'PRODUCT_MEMBER_COUPON_ID', 'CART_MEMBER_COUPON_ID', 'PRODUCT_DISCOUNT_POLICY_ID', 'PAYMENT_METHOD_DISCOUNT_POLICY_ID'}
def split(s):
    """괄호 안 값 목록을 쉼표로 나눈다 (문자열·안쪽 괄호를 지킴)"""
    out, cur, q, d, i = [], '', False, 0, 0
    while i < len(s):
        ch = s[i]
        if q:
            cur += ch
            if ch == '\\': cur += s[i + 1]; i += 1
            elif ch == "'":
                if s[i + 1:i + 2] == "'": cur += "'"; i += 1
                else: q = False
        elif ch == "'": q = True; cur += ch
        elif ch == '(': d += 1; cur += ch
        elif ch == ')':
            if d == 0: return out + [cur.strip()], i
            d -= 1; cur += ch
        elif ch == ',' and d == 0: out.append(cur.strip()); cur = ''
        else: cur += ch
        i += 1
    raise ValueError('닫는 괄호 없음')
fs = [f for p in ('db/**/*.sql', 'backend/src/test/resources/**/*.sql', 'tools/pdfgen/ddl/neg/*.sql') for f in glob.glob(os.path.join(R, p), recursive=True) if '/._' not in f]
for f in sorted(set(fs)):
    s = open(f, encoding='utf-8').read(); seen = filled = 0; bad = []
    for m in re.finditer(r'INSERT INTO (\w+)\s*\(([^)]*)\)\s*VALUES\s*', s):
        cols = [x.strip(' `\n') for x in m.group(2).split(',')]; ix = [i for i, c in enumerate(cols) if c in C]
        if not ix: continue
        p = m.end()
        while s[p:p + 1] == '(':
            v, n = split(s[p + 1:]); p += n + 2; assert len(v) == len(cols), (f, m.group(1), len(v), len(cols))
            for i in ix:
                seen += 1
                if v[i] != 'NULL': filled += 1; bad.append(f'{m.group(1)}.{cols[i]} = {v[i]}')
            p += re.match(r'[\s,]*', s[p:]).end()
    up = [l.strip()[:150] for l in s.split('\n') if re.search(r'\bUPDATE\b', l) and any(c + ' =' in l for c in C)]
    if seen or up: print(os.path.relpath(f, R), ' 본 칸', seen, ' 값 있음', filled); [print('   ', b) for b in sorted(set(bad))]; [print('    UPDATE', u) for u in up]
print('\n백엔드 코드에서 이 칸을 말하는 곳')
for f in glob.glob(os.path.join(R, 'backend/src/**/*'), recursive=True):
    if f.endswith(('.java', '.xml')) and '/._' not in f:
        for n, l in enumerate(open(f, encoding='utf-8'), 1):
            if any(re.search(r'\b' + c + r'\b', l) for c in C): print(' ', os.path.relpath(f, R), n, l.strip()[:140])
