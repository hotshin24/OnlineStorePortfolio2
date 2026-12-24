"""V57을 원본에서 만든다: 배송 사고가 쓰는 정책값 3개, 상태 이력 대상 2개, 데이터 변경 대상 12개, 회수 원인 3개의 내부 목표 영업일 수.
공통코드 파일(plan.py의 codes)은 정책값과, 앞 차수 그룹에 더한 이런 값을 다루지 않아 따로 만든다.
사용: python3 tools/pdfgen/dlv/sysvals_p2.py > db/migration/V57__dlv_accident_values.sql   (next에 합친 뒤에는 다시 만들지 않는다)"""
import os, re, subprocess, sys, tempfile
H = os.path.dirname(os.path.abspath(__file__)); R = os.path.dirname(H); D = os.path.join(R, 'ddl'); MIG = os.path.join(os.path.dirname(os.path.dirname(R)), 'db', 'migration')
sys.path.insert(0, D)
import codes as C
S = C.generators(tempfile.mkdtemp(), upto='sys')['sys']; q = C.q; BY = "'SYSTEM', 'FLYWAY:V57'"
TB = ('DLV_WAYBILL_ACCIDENT', 'DLV_PICKUP_WAYBILL_ACCIDENT')
v50 = open(os.path.join(MIG, 'V50__dlv_phase2.sql'), encoding='utf-8').read()
cols = {t: set(re.findall(r'^  ([A-Z_0-9]+) ', re.search(r'CREATE TABLE %s \(\n(.*?)\n\) ' % t, v50, re.S)[1], re.M)) for t in TB}
def row(gc, cd, ko, en, desc, sort, edit, at):
    return '(' + ', '.join([str(S['CODEID'][gc, cd]), str(S['GID'][gc]), q(gc), q(cd), q(C.clean(ko)), q(C.clean(en)), q(C.cut(desc, 500)), str(sort), q(edit)] + [q(x) for x in at] + [BY]) + ')'
hist = [row('STATUS_HIST_TARGET', r[0], r[1], r[2], r[3], r[4], 'Y', [None] * 5) for r in S['CODES']['TARGET_TABLE_NM'] if r[0] in TB]
dct = [r for r in S['DCT'] if r[1] in TB]
assert len(hist) == 2 and len(dct) == 12 and all(r[2] in cols[r[1]] for r in dct), dct   # 이름이 바뀐 칸을 가리키면 멈춘다
dct = [row('DATA_CHANGE_TARGET', r[0], r[3], r[4], r[6], r[8], 'N', [r[1], r[2], r[5], r[7], None]) for r in dct]
pol = subprocess.run([sys.executable, os.path.join(D, 'next', 'policy_check.py'), '--sql', 'V57', 'DELIVERY_POLICY', 'ACCIDENT_NOTICE_PERIOD', 'COMPENSATION_DUE_PERIOD', 'COURIER_LIABILITY_PERIOD'],
                     capture_output=True, text=True, check=True).stdout.strip()
INS = pol.split(' VALUES', 1)[0] + ' VALUES\n'
W = C.generators(tempfile.mkdtemp(), upto='sys')['dlv']['CODES']['PICKUP_REASON_CD']
tgt = [(r[0], re.search(r'`ATTR1` = (\d+)', r[3])[1], C.cut(r[3], 500)) for r in W]; assert len(tgt) == 3
upd = '\n'.join(f"UPDATE SYS_CODE SET ATTR1_VAL = {q(n)}, CODE_DESC = {q(d)}, UPDATED_BY_TYPE_CD = 'SYSTEM', UPDATED_BY = 'FLYWAY:V57', UPDATED_AT = CURRENT_TIMESTAMP(6) WHERE CODE_GROUP_CD = 'PICKUP_REASON' AND CODE_CD = {q(c)};" for c, n, d in tgt)
print(f"""-- V57__dlv_accident_values.sql: 배송 사고가 쓰는 정책값 3개, 상태 이력 대상 2개, 데이터 변경 대상 12개, 회수 원인 3개의 내부 목표 영업일 수
-- tools/pdfgen/dlv/sysvals_p2.py가 단일 출처에서 만든다. 손으로 고치지 않는다.
-- 근거: 배송 DC-242 A (2026-12-24 승인), 시스템 SY-64 A·SY-65 A, 차수-16 A, 배송 DC-272 A (2026-12-25 승인)

SET NAMES utf8mb4;

-- DELIVERY_POLICY 정책값: 사고를 등록할 때 이 값으로 기한을 계산해 저장한다. 세 값은 가정이다
{pol}

-- STATUS_HIST_TARGET 상태 이력 대상
{INS}""" + ',\n'.join(hist) + ';\n\n-- DATA_CHANGE_TARGET 데이터 변경 로그 대상 항목\n' + INS + ',\n'.join(dct) + ';\n\n-- PICKUP_REASON 회수 접수의 내부 목표 영업일 수 (V51이 넣은 행). 고객 약속이나 법정 기한이 아니다\n' + upd)
