"""V67을 원본에서 만든다: 할인 정책의 정책값 그룹과 값 4개, 상태 이력 대상 1개, 데이터 변경 대상 8개.
공통코드 파일(plan.py의 codes)은 도메인 정책 그룹과, 앞 차수 그룹에 더한 이런 값을 다루지 않아 따로 만든다 (배송 dlv/sysvals_p2.py와 같은 방식).
결재 기준 금액 APPROVAL_BUDGET_AMT_LIMIT는 사용자 답(쿠폰-3) 전이라 넣지 않는다. 배치 작업, 권한, 알림 문구는 그 기능의 코드가 생길 때 따로 넣는다.
사용: python3 tools/pdfgen/prm/sysvals_p2.py > db/migration/V67__prm_mbr_system_values.sql"""
import glob, os, re, sys, tempfile
H = os.path.dirname(os.path.abspath(__file__)); R = os.path.dirname(H); MIG = os.path.join(os.path.dirname(os.path.dirname(R)), 'db', 'migration')
sys.path.insert(0, os.path.join(R, 'ddl'))
import codes as C
G = C.generators(tempfile.mkdtemp()); S, P = G['sys'], G['prm']; q = C.q; BY = "'SYSTEM', 'FLYWAY:V67'"
HIST = {'PRM_CAMPAIGN'}; TB = {'PRM_DISCOUNT_POLICY', 'PRM_DISCOUNT_POLICY_RULE', 'MBR_EMPLOYEE_ANNUAL_DISCOUNT_LIMIT'}
RANGE = {'GRADE_EXCLUSION_RELEASE_DAYS': ('0', '90'), 'GRADE_EXCLUSION_DISCOUNT_RT': ('1', '100'), 'BUDGET_AGGREGATION_INTERVAL': ('1', '60'), 'APPROVAL_DISCOUNT_RT_LIMIT': ('1', '100')}   # 화면에서 고칠 때의 최소·최대 [제안]
sql = ''.join(open(f, encoding='utf-8').read() for f in glob.glob(os.path.join(MIG, 'V6[1-4]__*.sql')))
cols = {t: set(re.findall(r'^  ([A-Z_0-9]+) ', re.search(r'CREATE TABLE %s \(\n(.*?)\n\) ' % t, sql, re.S)[1], re.M)) for t in TB}
def row(i, g, gc, cd, ko, en, desc, sort, edit, at):
    return '(' + ', '.join([str(i), str(g), q(gc), q(cd), q(C.clean(ko)), q(C.clean(en)), q(C.cut(desc, 500)), str(sort), q(edit)] + [q(x) for x in at] + [BY]) + ')'
hist = [row(S['CODEID']['STATUS_HIST_TARGET', r[0]], S['GID']['STATUS_HIST_TARGET'], 'STATUS_HIST_TARGET', r[0], r[1], r[2], r[3], r[4], 'Y', [None] * 5) for r in S['CODES']['TARGET_TABLE_NM'] if r[0] in HIST]
D = [r for r in S['DCT'] if r[1] in TB]
assert len(hist) == 1 and len(D) == 8 and all(r[2] in cols[r[1]] for r in D), D   # 옮겨지거나 이름이 바뀐 칸을 가리키면 멈춘다
dct = [row(S['CODEID']['DATA_CHANGE_TARGET', r[0]], S['GID']['DATA_CHANGE_TARGET'], 'DATA_CHANGE_TARGET', r[0], r[3], r[4], r[6], r[8], 'N', [r[1], r[2], r[5], r[7], None]) for r in D]
pol = [row(P['CODEID']['PROMOTION_POLICY', k], P['PGID'], 'PROMOTION_POLICY', k, ko, en, f'{desc} ({basis}).', n * 10, 'Y', [val, unit, 'INTEGER', *RANGE[k]]) for n, (k, ko, en, val, unit, basis, desc) in enumerate(P['POLICY'], 1) if val]
assert len(pol) == 4
INS = 'INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES\n'
print(f"""-- V67__prm_mbr_system_values.sql: 할인 정책값 4개, 상태 이력 대상 1개, 데이터 변경 대상 8개
-- tools/pdfgen/prm/sysvals_p2.py가 단일 출처에서 만든다. 손으로 고치지 않는다.
-- 근거: PM-18 A, PM-36 B, PM-37 A, PM-38 A, PM-47 A, PM-154 A, PM-160 A, PM-170 A, C-312 A, 시스템 SY-53 A
-- 결재 기준 금액(APPROVAL_BUDGET_AMT_LIMIT)은 사용자 답을 기다려 넣지 않았다.

SET NAMES utf8mb4;

-- PROMOTION_POLICY 정책값. 최소와 최대는 제안값이다
INSERT INTO SYS_CODE_GROUP (CODE_GROUP_ID, CODE_GROUP_CD, CODE_GROUP_NM, CODE_GROUP_ENGLISH_NM, OWNER_DOMAIN_CD, ATTR1_NM, ATTR1_TYPE_CD, ATTR2_NM, ATTR2_TYPE_CD, ATTR2_REF_GROUP_CD, ATTR3_NM, ATTR3_TYPE_CD, ATTR3_REF_GROUP_CD, ATTR4_NM, ATTR4_TYPE_CD, ATTR5_NM, ATTR5_TYPE_CD, CODE_GROUP_DESC, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
({P['PGID']}, 'PROMOTION_POLICY', '프로모션 정책 기준값', 'Promotion Policy Threshold', 'PRM', '정책값', 'TEXT', '단위', 'CODE', 'POLICY_UNIT', '값 형식', 'CODE', 'ATTR_VALUE_TYPE', '허용 최소', 'TEXT', '허용 최대', 'TEXT', '배치·애플리케이션 판단 기준값 (CM-15 A~CM-17 A)', {BY});
{INS}""" + ',\n'.join(pol) + ';\n\n-- STATUS_HIST_TARGET 상태 이력 대상\n' + INS + hist[0] + ';\n\n-- DATA_CHANGE_TARGET 데이터 변경 로그 대상 항목\n' + INS + ',\n'.join(dct) + ';')
