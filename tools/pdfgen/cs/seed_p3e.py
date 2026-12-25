"""V302 본인인증을 못 하는 비회원의 개인정보 요구의 기준 행: 정책값 3개와 알림 문구. 값은 cs/phase3e.py에서 읽는다. 9번 세션
사용: python3 tools/pdfgen/cs/seed_p3e.py db/migration/V302__clm_guest_privacy_alternative_seed.sql   (번호는 파일 이름에서 읽는다)"""
import importlib.util, json, os, re, sys, tempfile
HERE = os.path.dirname(os.path.abspath(__file__)); R = os.path.dirname(HERE); sys.path.insert(0, os.path.join(R, 'ddl'))
import codes as C
F = os.path.basename(sys.argv[1]); V = 'FLYWAY:' + re.match(r'V\d+', F).group(0)
s = importlib.util.spec_from_file_location('seed_cs', os.path.join(HERE, 'data.py')); sys.path.insert(0, HERE); D = importlib.util.module_from_spec(s); s.loader.exec_module(D); sys.path.pop(0)
W = tempfile.mkdtemp(); C.generators(W)
G = next(json.load(open(os.path.join(d, 'code_ids_cs.json'), encoding='utf-8'))['groups'] for d, _s, f in os.walk(W) if 'code_ids_cs.json' in f)['INQUIRY_POLICY']
q = lambda x: 'NULL' if x in (None, '') else str(x) if isinstance(x, int) else "'" + str(x).replace(chr(92), chr(92) * 2).replace("'", "''") + "'"
row = lambda *a: '(' + ', '.join(map(q, a)) + ", 'SYSTEM', '" + V + "')"
RANGE = {'PRIVACY_OBJECTION_WAIT_DAYS': ('INTEGER', '1', '7', 'Y'), 'PRIVACY_RESULT_VIEW_DAYS': ('INTEGER', '1', '30', 'Y'), 'GUEST_PRIVACY_ALTERNATIVE_YN': ('YN', None, None, 'N')}   # 스위치는 Flyway 파일로만 켠다
P = [r for r in D.POLICY if r[0] in RANGE]; assert len(P) == 3 and next(r for r in P if r[0].endswith('_YN'))[3] == 'N', '법률과 보안 검증 전에는 켜지 않는다'
T0 = '2026-12-25 12:00:00'
B = '[예시몰] 개인정보에 관한 요구를 받았습니다. 문의 번호: #{문의번호}. 본인이 요구하신 것이 아니면 #{이의기한}까지 고객센터 #{문의처}로 알려 주세요. 알려 주시면 처리를 멈춥니다.'
o = [f'-- {F}: 정책값 3개, 변경 기록 대상 1개, 알림 문구 2개', '-- tools/pdfgen/cs/seed_p3e.py가 만든다. 손으로 고치지 않는다.',
 '-- 근거: 고객센터 CL-229 A, CL-231 A, CL-232 B와 조건 (사용자 승인 2026-12-25). 스위치 GUEST_PRIVACY_ALTERNATIVE_YN은 N: 법률과 보안 검증이 끝나기 전에는 켜지 않는다', '', 'SET NAMES utf8mb4;', '',
 'INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES',
 ',\n'.join(row(G['codes'][r[0]], G['gid'], 'INQUIRY_POLICY', r[0], r[1], r[2], f'{r[6]} ({r[5]}).'.replace('**', ''), 300 + k * 10, RANGE[r[0]][3], r[3], r[4], *RANGE[r[0]][:3]) for k, r in enumerate(P)) + ';', '',
 '-- 보안 사고로 열람 한 건을 폐기하면 앞의 만료 시각이 여기에 남는다 (CL-232 B)',
 'INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES',
 row(106106, 1601, 'DATA_CHANGE_TARGET', 'DCT_0192', '법정 요구 · 결과 열람 만료 일시', 'Result View Expires At', '관리자가 발급 한 건을 폐기할 때 (CL-232 B)', 1920, 'N', 'CLM_INQUIRY_LEGAL_REQUEST', 'RESULT_VIEW_EXPIRES_AT', 'VALUE', '3차', None) + ';', '',
 '-- 무엇을 요구했는지와 개인정보는 적지 않는다. 실제 발송은 별도 승인 전까지 하지 않는다',
 'INSERT INTO SYS_NOTIFICATION_TEMPLATE (NOTIFICATION_TEMPLATE_ID, NOTIFICATION_TYPE_CD, NOTIFICATION_CHANNEL_CD, TEMPLATE_VER, TEMPLATE_APPROVAL_STATUS_CD, APPROVED_AT, USE_START_AT, EXTERNAL_VENDOR_ID, VENDOR_TEMPLATE_CD, TITLE_CN, BODY_CN, CREATED_BY_TYPE_CD, CREATED_BY) VALUES',
 ',\n'.join(row(188 + k, 'CLM_PRIVACY_REQUEST_RECEIVED', c, 1, 'APPROVED', T0, T0, 5 if vc else None, vc, '[예시몰] 개인정보 요구를 받았습니다', b) for k, (c, vc, b) in enumerate((('SMS', 'sms_privacy_received_v1', B), ('EMAIL', None, '<p>' + B.replace('. ', '.</p><p>') + '</p>')))) + ';', '']
open(sys.argv[1], 'w', encoding='utf-8').write('\n'.join(o))
