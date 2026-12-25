"""V79를 원본에서 만든다: 회수 재접수 한도, 회수 기한, 배송비 면제 사유 값 1개, 출고 승인 권한 1개.
사용: python3 tools/pdfgen/dlv/sysvals_p2b.py > db/migration/V79__dlv_limit_values.sql   (next에 합친 뒤에는 다시 만들지 않는다)"""
import os, re, subprocess, sys, tempfile
H = os.path.dirname(os.path.abspath(__file__)); D = os.path.join(os.path.dirname(H), 'ddl'); MIG = os.path.join(os.path.dirname(os.path.dirname(os.path.dirname(H))), 'db', 'migration')
sys.path.insert(0, D)
import codes as C
V = 'V79'; q = C.q; BY = f"'SYSTEM', 'FLYWAY:{V}'"; GEN = C.generators(tempfile.mkdtemp()); K = GEN['clm']; PG = 'CLAIM_POLICY'
sql = {f: open(os.path.join(MIG, f), encoding='utf-8').read() for f in os.listdir(MIG) if re.match(r'V\d+__', f) and not f.startswith((V, '._'))}; allsql = '\n'.join(sql.values())
pol = subprocess.run([sys.executable, os.path.join(D, 'next', 'policy_check.py'), '--sql', V, 'DELIVERY_POLICY', 'PICKUP_RETRY_MAX'], capture_output=True, text=True, check=True).stdout.strip()
INS = pol.split(' VALUES', 1)[0] + ' VALUES\n'
p = next(r for r in K['POLICY'] if r[0] == 'CLAIM_PICKUP_LIMIT_DAYS'); gid = K['PGID']; sort = (K['POLICY'].index(p) + 1) * 10
assert "'CLAIM_POLICY'" not in allsql, 'CLAIM_POLICY 그룹이 이미 앞 파일에 있음'
grp = ("INSERT INTO SYS_CODE_GROUP (CODE_GROUP_ID, CODE_GROUP_CD, CODE_GROUP_NM, CODE_GROUP_ENGLISH_NM, OWNER_DOMAIN_CD, ATTR1_NM, ATTR1_TYPE_CD, ATTR2_NM, ATTR2_TYPE_CD, ATTR2_REF_GROUP_CD, ATTR3_NM, ATTR3_TYPE_CD, ATTR3_REF_GROUP_CD, "
       "ATTR4_NM, ATTR4_TYPE_CD, ATTR5_NM, ATTR5_TYPE_CD, CODE_GROUP_DESC, CREATED_BY_TYPE_CD, CREATED_BY) VALUES\n"
       f"({gid}, 'CLAIM_POLICY', '클레임 정책 기준값', 'Claim Policy Threshold', 'CLM', '정책값', 'TEXT', '단위', 'CODE', 'POLICY_UNIT', '값 형식', 'CODE', 'ATTR_VALUE_TYPE', '허용 최소', 'TEXT', '허용 최대', 'TEXT', '배치·애플리케이션 판단 기준값 (CM-15 A~CM-17 A)', {BY});")
def code(i, g, gc, cd, ko, en, desc, so, at): return '(' + ', '.join([str(i), str(g), q(gc), q(cd), q(C.clean(ko)), q(C.clean(en)), q(C.cut(desc, 500)), str(so), "'Y'"] + [q(x) for x in at] + [BY]) + ')'
lim = code(K['CODEID'][PG, p[0]], gid, PG, p[0], p[1], p[2], f'{p[6]} ({p[5]})', sort, [p[3], p[4], 'INTEGER', '7', '30'])
vs = K['CODES']['SHIPPING_FEE_WAIVER_REASON_CD']; v = next(x for x in vs if x[0] == 'SAME_PICKUP_CHARGED'); G = 'CLAIM_SHIPPING_FEE_WAIVER_REASON'
wv = code(K['CODEID'][G, v[0]], K['GID'][G], G, v[0], v[1], v[2], v[3], (vs.index(v) + 1) * 10, [None] * 5)
for i in (K['CODEID'][PG, p[0]], K['CODEID'][G, v[0]]): assert not re.search(r'^\(%d, \d+, ' % i, allsql, re.M), ('이미 쓴 번호', i)
m = re.search(r"\(\d+, 'DLV_SHIPMENT', 'READ', ('[^']+'), (\d+), 'Y', 'N'", allsql); assert m and not re.search(r"^\(86, '", allsql, re.M)
print(f"""-- {V}__dlv_limit_values.sql: 회수 재접수 한도, 회수 기한, 배송비 면제 사유 값 1개, 출고 승인 권한 1개
-- tools/pdfgen/dlv/sysvals_p2b.py가 단일 출처에서 만든다. 손으로 고치지 않는다.
-- 근거: 배송 DC-267 A, 클레임 CL-216 A·CL-217 A, 관리자 AD-57 B (2026-12-25 승인)

SET NAMES utf8mb4;

-- DELIVERY_POLICY 회수 실패 뒤 다시 접수하는 횟수
{pol}

-- CLAIM_POLICY 회수 기한(달력 날짜). 최소와 최대는 제안값이다
{grp}
{INS}{lim};

-- {G} 한 박스로 보낸 다른 클레임에서 배송비를 받음
{INS}{wv};

-- 배상 감액과 중복 청구의 승인 (최고 관리자만)
INSERT INTO SYS_ADMIN_PERMISSION (ADMIN_PERMISSION_ID, MENU_CD, PERMISSION_ACTION_CD, MENU_NM, MENU_SORT_SN, USE_YN, INTERNET_ISOLATION_REQUIRED_YN, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(86, 'DLV_SHIPMENT', 'APPROVE', {m[1]}, {m[2]}, 'Y', 'N', {BY});
INSERT INTO SYS_ADMIN_ROLE_PERMISSION (ADMIN_ROLE_ID, ADMIN_PERMISSION_ID, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(1, 86, {BY});""")
