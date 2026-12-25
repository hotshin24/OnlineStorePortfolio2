"""V205를 원본에서 만든다: 이미 가입한 회원의 자격·실적 처음 행, 상태 이력 대상 2개 (15번, 2026-12-25).
사용: python3 tools/pdfgen/cols/seed_p2.py > db/migration/V205__mbr_eligibility_rows.sql"""
import os, sys, tempfile
R = os.path.dirname(os.path.dirname(os.path.abspath(__file__))); sys.path.insert(0, os.path.join(R, 'ddl'))
import codes as C
S = C.generators(tempfile.mkdtemp(), upto='sys')['sys']; q = C.q; BY = "'SYSTEM', 'FLYWAY:V205'"
T = ('MBR_ACCOUNT_MERGE_HIST', 'MBR_PROFILE_IMAGE')
rows = ['(' + ', '.join([str(S['CODEID']['STATUS_HIST_TARGET', r[0]]), str(S['GID']['STATUS_HIST_TARGET']), "'STATUS_HIST_TARGET'", q(r[0]), q(r[1]), q(r[2]), q(C.cut(C.clean(r[3]), 500)), str(r[4]), "'Y'"] + ['NULL'] * 5 + [BY]) + ')'
        for r in S['CODES']['TARGET_TABLE_NM'] if r[0] in T]
assert len(rows) == 2
print("""-- V205__mbr_eligibility_rows.sql: 이미 가입한 회원의 자격·실적 처음 행, 상태 이력 대상 2개
-- tools/pdfgen/cols/seed_p2.py가 만든다. 손으로 고치지 않는다.
-- 근거: 회원 C-171 A(회원마다 1행), C-322 A, C-318 A, C-320 A
-- 임직원 아님, 제한 없음, 실적 0으로 시작한다. 실적은 다음 배치가 채운다.
-- 유효한 제재가 있는 회원은 다음 제한 변경 일시를 지금으로 둔다. 읽는 쪽은 그 시각이 지났으면 캐시를 믿지 않고 제재를 다시 읽는다.

SET NAMES utf8mb4;

INSERT INTO MBR_MEMBER_ELIGIBILITY (MEMBER_ID, NEXT_RESTRICTION_CHANGE_AT, CREATED_BY_TYPE_CD, CREATED_BY)
SELECT m.MEMBER_ID, CASE WHEN EXISTS (SELECT 1 FROM MBR_SANCTION s WHERE s.MEMBER_ID = m.MEMBER_ID AND s.SANCTION_STATUS_CD = 'ACTIVE') THEN NOW(6) END, 'SYSTEM', 'FLYWAY:V205'
  FROM MBR_MEMBER m
 WHERE NOT EXISTS (SELECT 1 FROM MBR_MEMBER_ELIGIBILITY e WHERE e.MEMBER_ID = m.MEMBER_ID);

-- STATUS_HIST_TARGET 상태 이력 대상
INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
""" + ',\n'.join(rows) + ';')
