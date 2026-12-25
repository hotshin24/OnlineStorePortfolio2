"""V309 문의 PDF 첨부의 정책값 2개. 값은 cs/phase3e.py에서 읽는다. 9번 세션
사용: python3 tools/pdfgen/cs/seed_pdf.py db/migration/V309__clm_inquiry_pdf_seed.sql   (번호는 파일 이름에서 읽는다)"""
import importlib.util, json, os, re, sys, tempfile
HERE = os.path.dirname(os.path.abspath(__file__)); R = os.path.dirname(HERE); sys.path.insert(0, os.path.join(R, 'ddl'))
import codes as C
F = os.path.basename(sys.argv[1]); V = 'FLYWAY:' + re.match(r'V\d+', F).group(0)
s = importlib.util.spec_from_file_location('seed_cs', os.path.join(HERE, 'data.py')); sys.path.insert(0, HERE); D = importlib.util.module_from_spec(s); s.loader.exec_module(D); sys.path.pop(0)
W = tempfile.mkdtemp(); C.generators(W)
G = next(json.load(open(os.path.join(d, 'code_ids_cs.json'), encoding='utf-8'))['groups'] for d, _s, f in os.walk(W) if 'code_ids_cs.json' in f)['INQUIRY_POLICY']
q = lambda x: 'NULL' if x in (None, '') else str(x) if isinstance(x, int) else "'" + str(x).replace(chr(92), chr(92) * 2).replace("'", "''") + "'"
row = lambda *a: '(' + ', '.join(map(q, a)) + ", 'SYSTEM', '" + V + "')"
RANGE = {'INQUIRY_PDF_ENABLED_YN': ('YN', None, None, 'N'), 'INQUIRY_PDF_MAX_PAGE_CNT': ('INTEGER', '1', '20', 'Y')}   # 스위치는 Flyway 파일로만 켠다
P = [r for r in D.POLICY if r[0] in RANGE]; assert len(P) == 2 and P[0][3] == 'N'
o = [f'-- {F}: 정책값 2개', '-- tools/pdfgen/cs/seed_pdf.py가 만든다. 손으로 고치지 않는다.',
 '-- 근거: 고객센터 CL-225 조건부 B (사용자 승인 2026-12-25 11:57). 스위치 INQUIRY_PDF_ENABLED_YN은 N: 격리해서 바꾸는 것까지 보안 검증이 끝나기 전에는 켜지 않는다', '', 'SET NAMES utf8mb4;', '',
 'INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES',
 ',\n'.join(row(G['codes'][r[0]], G['gid'], 'INQUIRY_POLICY', r[0], r[1], r[2], f'{r[6]} ({r[5]}).', 340 + k * 10, RANGE[r[0]][3], r[3], r[4], *RANGE[r[0]][:3]) for k, r in enumerate(P)) + ';', '']
open(sys.argv[1], 'w', encoding='utf-8').write('\n'.join(o))
