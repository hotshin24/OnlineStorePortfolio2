"""2차 기준값(CM-58 A)의 V 파일과 반품 사유 변경 안내(NS-126 A)의 값·문구 V 파일을 원본에서 만든다.
사용: python3 tools/pdfgen/common/sysvals_p2.py   (V220, V222, V226을 db/migration에 쓴다. next에 합친 뒤에는 다시 만들지 않는다. V221, V225는 next/plan.py)"""
import os, re, subprocess, sys, tempfile
H = os.path.dirname(os.path.abspath(__file__)); D = os.path.join(os.path.dirname(H), 'ddl'); MIG = os.path.join(os.path.dirname(os.path.dirname(os.path.dirname(H))), 'db', 'migration')
sys.path.insert(0, D)
import codes as C
q = C.q; G = C.generators(tempfile.mkdtemp())
OLD = '\n'.join(open(os.path.join(MIG, f), encoding='utf-8').read() for f in os.listdir(MIG) if re.match(r'V\d+__', f) and not f.startswith(('V220_', 'V222_', 'V226_', 'V229_', 'V233_', 'V334_')))
KEYS = {
 'ORDER_POLICY': ['CART_MEMBER_MAX_ROWS', 'CART_GUEST_MAX_ROWS', 'GIFT_ADDRESS_INPUT_DAYS', 'GIFT_LINK_MAX_SEND', 'GIFT_LINK_MIN_INTERVAL', 'GUEST_LOOKUP_LOCK_COUNT', 'GUEST_LOOKUP_LOCK_PERIOD', 'GUEST_LOOKUP_FAIL_RESET',
                  'GUEST_LOOKUP_IP_FAIL_LIMIT', 'GUEST_LOOKUP_IP_WINDOW', 'GUEST_LOOKUP_IP_BLOCK_PERIOD', 'GUEST_LOOKUP_CAPTCHA_COUNT'],
 'PAYMENT_POLICY': ['ADDITIONAL_PAYMENT_TIMEOUT', 'PAYOUT_TRANSFER_RETRY_MAX', 'RECON_UNRESOLVED_ALERT_DAYS'],
 'DELIVERY_POLICY': ['WAYBILL_LOCK_WAIT_SECONDS'], 'STOCK_POLICY': ['STALE_HOLD_DAYS', 'INBOUND_MOVE_CONSENT_DUE'],
 'MEMBER_POLICY': ['RETURN_ABUSE_RATE', 'UNSUBSCRIBE_LINK_VALID_PERIOD'],
 'SYSTEM_POLICY': [f'VERIFICATION_{a}_{b}' for a in ('VALID_PERIOD', 'ATTEMPT_LIMIT') for b in ('REFUND_ACCOUNT_ONE_WON', 'GIFT_RECIPIENT', 'GUEST_ORDER_PASSWORD')],   # 마지막 것은 NS-128 A
}
CLAIM = {'CLAIM_APPROVAL_DUE_BUSINESS_DAYS': ('1', '5'), 'CLAIM_PAYMENT_WAIT_LIMIT_DAYS': ('1', '7')}   # 허용 범위 (CM-58 A)
def run(ver, gc, keys):
    for k in keys: assert len(k) <= 50, (k, len(k))
    for k in keys: assert f"'{gc}', '{k}'" not in OLD, (gc, k, '이미 앞 V 파일에 있음')
    return subprocess.run([sys.executable, os.path.join(D, 'next', 'policy_check.py'), '--sql', ver, gc, *keys], capture_output=True, text=True, check=True).stdout.strip()
parts = [f'-- {gc} {len(k)}개\n{run("V220", gc, k)}' for gc, k in KEYS.items()]
head = parts[0].split('\n')[1].split(' VALUES', 1)[0] + ' VALUES\n'; K = G['clm']; rows = []
for r in K['POLICY']:
    if r[0] in CLAIM:
        assert f"'CLAIM_POLICY', '{r[0]}'" not in OLD
        so = (K['POLICY'].index(r) + 1) * 10
        rows.append('(' + ', '.join([str(K['CODEID']['CLAIM_POLICY', r[0]]), str(K['PGID']), q('CLAIM_POLICY'), q(r[0]), q(C.clean(r[1])), q(C.clean(r[2])), q(C.cut(f'{r[6]} ({r[5]})', 500)), str(so), "'Y'", q(r[3]), q(r[4]), q('INTEGER'), *map(q, CLAIM[r[0]]), "'SYSTEM'", "'FLYWAY:V220'"]) + ')')
parts.append(f'-- CLAIM_POLICY {len(rows)}개\n' + head + ',\n'.join(rows) + ';')
n = sum(map(len, KEYS.values())) + len(rows)
FROZEN = ('V220_', 'V222_', 'V226_', 'V229_', 'V233_')   # 이미 합친 파일. 뒤에 값이 늘면 정렬 번호가 밀려 다시 쓰지 않는다
def out(f, s):
    if f.startswith(FROZEN) and os.path.exists(os.path.join(MIG, f)): return
    open(os.path.join(MIG, f), 'w', encoding='utf-8').write(s); print(f, len(s))
out('V220__phase2_policy_values.sql', f'''-- V220__phase2_policy_values.sql: 2차 기능이 읽는 기준값 {n}개
-- tools/pdfgen/common/sysvals_p2.py가 단일 출처에서 만든다. 손으로 고치지 않는다.
-- 근거: 공통코드 CM-58 A (2026-12-25 12:08 승인), 장바구니 줄 수는 주문 OC-369 A

SET NAMES utf8mb4;

''' + '\n\n'.join(parts) + '\n')
# 반품 사유 변경 안내: 공통코드 1행, 문구 2행
N = G['ntf']; x = next(v for v in N['CODES']['NOTIFICATION_TYPE_CD'] if v[0] == 'CLM_REASON_CHANGED'); so = (N['CODES']['NOTIFICATION_TYPE_CD'].index(x) + 1) * 10
gn = next(g[0] for g in N['G'] if g[1] == 'NOTIFICATION_TYPE_CD')
m = re.search(r"^\(\d+, (\d+), 'NOTIFICATION_TYPE', 'CLM_COMPLETED', .*?, \d+, ('Y', 'N', 'ALIMTALK,LMS', NULL, '4', NULL), ", OLD, re.M)
code = f"({N['CODEID'][gn, x[0]]}, {m[1]}, 'NOTIFICATION_TYPE', '{x[0]}', {q(C.clean(x[1]))}, {q(C.clean(x[2]))}, {q(C.cut(C.clean(x[3]), 500))}, {so}, {m[2]}, 'SYSTEM', 'FLYWAY:V222')"
BODY = '''[예시몰] 반품 사유 변경 안내
주문번호: #{주문번호}
신청하신 사유: #{신청사유}
확인한 사유: #{확정사유}
확인 내용: #{판단근거}
환불 예정 금액: #{환불금액}원
뺀 금액: #{차감내역}
확인한 내용이 다르면 고객센터로 알려 주세요. 이의를 내셔도 환불은 늦어지지 않으며, 결과에 따라 차액을 더 돌려드립니다.'''
b = "'" + BODY.replace("'", "''").replace('\n', '\\n') + "'"
out('V222__clm_reason_changed_notice.sql', f'''-- V222__clm_reason_changed_notice.sql: 반품 사유 변경 안내의 공통코드 1행과 문구 2행
-- tools/pdfgen/common/sysvals_p2.py가 만든다. 손으로 고치지 않는다. 알림 종류의 값 목록 검사는 V221
-- 근거: NS-126 A (2026-12-25 12:08 승인). 담는 것: 앞뒤 사유, 판단 근거, 환불 예정 금액, 뺀 내역, 이의 방법. 이의가 있어도 환불 기한을 늦추지 않는다

SET NAMES utf8mb4;

INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, USE_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
{code};

INSERT INTO SYS_NOTIFICATION_TEMPLATE (NOTIFICATION_TEMPLATE_ID, NOTIFICATION_TYPE_CD, NOTIFICATION_CHANNEL_CD, TEMPLATE_VER, TEMPLATE_APPROVAL_STATUS_CD, APPROVED_AT, USE_START_AT, EXTERNAL_VENDOR_ID, VENDOR_TEMPLATE_CD, TITLE_CN, BODY_CN, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(81, 'CLM_REASON_CHANGED', 'ALIMTALK', 1, 'APPROVED', '2026-09-01 09:00:00', '2026-09-01 09:00:00', 5, 'clm_reason_changed_v1', NULL, {b}, 'SYSTEM', 'FLYWAY:V222'),
(82, 'CLM_REASON_CHANGED', 'LMS', 1, 'APPROVED', '2026-09-01 09:00:00', '2026-09-01 09:00:00', 5, 'lms_clm_reason_changed_v1', '[예시몰] 반품 사유 변경 안내', {b}, 'SYSTEM', 'FLYWAY:V222');
''')
# 임직원 회사 이메일 확인 (회원 C-332 A): 인증 목적 1개와 정책값 2개
P = G['sys']; v = next(x for x in P['CODES']['VERIFICATION_PURPOSE_CD'] if x[0] == 'EMPLOYEE_COMPANY_EMAIL'); so = (P['CODES']['VERIFICATION_PURPOSE_CD'].index(v) + 1) * 10
gid = re.search(r"^\(\d+, (\d+), 'VERIFICATION_PURPOSE', 'ADMIN_LOGIN', ", OLD, re.M)[1]
out('V226__employee_email_values.sql', f'''-- V226__employee_email_values.sql: 임직원 회사 이메일 확인의 인증 목적 1개와 기준값 2개
-- tools/pdfgen/common/sysvals_p2.py가 만든다. 손으로 고치지 않는다. 인증 목적의 값 목록 검사는 V225
-- 근거: 회원 C-332 A (2026-12-25 12:13 승인). 회사 이메일 인증은 그 메일을 받을 수 있다는 뜻일 뿐 실제 재직을 다 확인한 것이 아니다

SET NAMES utf8mb4;

INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, USE_YN, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
({P['CODEID']['VERIFICATION_PURPOSE', v[0]]}, {gid}, 'VERIFICATION_PURPOSE', '{v[0]}', {q(C.clean(v[1]))}, {q(C.clean(v[2]))}, {q(C.cut(C.clean(v[3]), 500))}, {so}, 'Y', 'SYSTEM', 'FLYWAY:V226');

{run('V226', 'SYSTEM_POLICY', ['VERIFICATION_VALID_PERIOD_EMPLOYEE_COMPANY_EMAIL', 'VERIFICATION_ATTEMPT_LIMIT_EMPLOYEE_COMPANY_EMAIL'])}
''')
# 2차 기준값 16개, 회사 이메일 도메인 그룹, 임직원·계정 합치기 안내 4종 (NS-127 A)
import policy_ns127 as N2
def vals(gc, lst=N2.V, off=0, ver='V229'):
    g = [v for v in lst if v[0] == gc]; r = []
    top = max(int(x) for x in re.findall(rf"^\(\d+, \d+, '{gc}', .*?, (\d+), '[YN]', (?:NULL|'[^']*'), '[A-Z_]+', ", OLD, re.M))
    gid = re.search(rf"^\(\d+, (\d+), '{gc}', ", OLD, re.M)[1]
    for n, (_, cd, ko, en, val, unit, desc, basis, _u) in enumerate(g, 1):
        a, b = C.PR.rng(gc, cd); r.append('(' + ', '.join([str(N2.ID[(gc, cd)]), gid, q(gc), q(cd), q(ko), q(en), q(f'{desc}.{C.PR.note(gc, cd)} ({basis}).'), str(top + (off + n) * 10), q(C.PR.edit_yn(gc, cd)), q(val), q(unit), q('INTEGER'), q(a or None), q(b or None), q('SYSTEM'), q(f'FLYWAY:{ver}')]) + ')')
    return f'-- {gc} {len(g)}개\n' + head.replace('\n', '\n', 1) + ',\n'.join(r) + ';'
NOTI = [
 ('MBR_EMPLOYEE_REVERIFICATION_DUE', '임직원 재인증 안내', '#{재인증기한}까지 회사 이메일을 다시 확인해 주세요.\\n기한이 지나면 임직원 할인을 쓸 수 없습니다. 이미 하신 주문은 그대로입니다.'),
 ('MBR_EMPLOYEE_ELIGIBILITY_ENDED', '임직원 자격 종료 안내', '임직원 할인 자격이 #{종료일자}에 끝났습니다.\\n이미 하신 주문은 그대로입니다. 다시 쓰시려면 회사 이메일을 확인해 주세요.'),
 ('MBR_ACCOUNT_MERGE_REQUESTED', '계정 합치기 신청 안내', '두 계정을 하나로 합치는 신청을 받았습니다.\\n신청 번호: #{신청번호}\\n본인이 신청하지 않았으면 바로 고객센터로 알려 주세요. 확인이 끝나기 전에는 합치지 않습니다.'),
 ('MBR_ACCOUNT_MERGE_COMPLETED', '계정 합치기 결과 안내', '두 계정을 하나로 합쳤습니다.\\n완료 일시: #{완료일시}\\n남은 계정으로 다시 로그인해 주세요. 주문과 적립금은 남은 계정에서 볼 수 있습니다.'),
 ('CLM_PICKUP_EXPIRY_NOTICE', '회수 기한 안내', '#{회수기한}까지 회수되지 않으면 반품 신청이 끝납니다.\\n주문번호: #{주문번호}\\n상품: #{상품명}\\n상품을 문 앞에 준비해 주세요. 날짜나 주소를 바꾸시려면 고객센터로 알려 주세요.'),
 ('PAY_POINT_EXPIRY_NOTICE', '적립금 소멸 예정 안내', '적립금 #{소멸금액}원이 #{소멸일자}에 사라집니다.\\n오늘 #{기준시각} 기준이며, 그 전에 쓰시면 금액이 달라집니다. 남은 적립금은 내 계정에서 볼 수 있습니다.'),
]
ts = []; cs = []; tid = 83
m0 = re.search(r"^\(\d+, (\d+), 'NOTIFICATION_TYPE', 'DLV_SHIPPED', ", OLD, re.M)[1]
for t, ti, bd in NOTI:
    x = next(v for v in N['CODES']['NOTIFICATION_TYPE_CD'] if v[0] == t); so = (N['CODES']['NOTIFICATION_TYPE_CD'].index(x) + 1) * 10
    cs.append(f"({N['CODEID'][gn, t]}, {m0}, 'NOTIFICATION_TYPE', '{t}', {q(C.clean(x[1]))}, {q(C.clean(x[2]))}, {q(C.cut(C.clean(x[3]), 500))}, {so}, {m[2]}, 'SYSTEM', 'FLYWAY:V229')")
    for ch, pre, title in (('ALIMTALK', '', 'NULL'), ('LMS', 'lms_', f"'[예시몰] {ti}'")):
        ts.append(f"({tid}, '{t}', '{ch}', 1, 'APPROVED', '2026-09-01 09:00:00', '2026-09-01 09:00:00', 5, '{pre}{t.lower()}_v1', {title}, '[예시몰] {ti}\\n{bd}', 'SYSTEM', 'FLYWAY:V229')"); tid += 1
# 기한이 지난 회수의 자동 철회 (CL-216 A): 배치 작업 행과 철회 결과 문구
for ch, pre, title in (('ALIMTALK', '', 'NULL'), ('LMS', 'lms_', "'[예시몰] 반품 신청 종료 안내'")):
    ts.append(f"({tid}, 'CLM_WITHDRAWN', '{ch}', 1, 'APPROVED', '2026-09-01 09:00:00', '2026-09-01 09:00:00', 5, '{pre}clm_withdrawn_v1', {title}, '[예시몰] 반품 신청 종료 안내\\n반품 신청이 끝났습니다.\\n주문번호: #{{주문번호}}\\n상품: #{{상품명}}\\n까닭: #{{철회사유}}\\n반품할 수 있는 기간이 남아 있으면 주문 상세에서 다시 신청할 수 있습니다.', 'SYSTEM', 'FLYWAY:V229')"); tid += 1
# 심사에서 받아들이지 않은 상품의 거절 안내 (CL-220 조건부 A)
for ch, pre, title in (('ALIMTALK', '', 'NULL'), ('LMS', 'lms_', "'[예시몰] 반품 거절 안내'")):
    ts.append(f"({tid}, 'CLM_REJECTED', '{ch}', 1, 'APPROVED', '2026-09-01 09:00:00', '2026-09-01 09:00:00', 5, '{pre}clm_rejected_v1', {title}, '[예시몰] 반품 거절 안내\\n신청하신 반품 가운데 아래 상품은 환불해 드리지 못합니다.\\n주문번호: #{{주문번호}}\\n상품: #{{상품명}}\\n수량: #{{거절수량}}개\\n까닭: #{{거절사유}}\\n이의가 있으면 고객센터로 알려 주세요. 전화와 이메일은 사이트의 배송·반품 안내에 있습니다.', 'SYSTEM', 'FLYWAY:V229')"); tid += 1
out('V229__phase2_values_ns127.sql', f'''-- V229__phase2_values_ns127.sql: 2차 기준값 {len(N2.V)}개, 회사 이메일 도메인 그룹 1개, 알림 종류 6개와 문구, 배치 작업 1개
-- tools/pdfgen/common/sysvals_p2.py가 만든다. 손으로 고치지 않는다. 알림 종류의 값 목록 검사는 V221
-- 근거: NS-127 A, NS-129 A, NS-130 A (2026-12-25 승인). 허용 범위의 최소·최대는 제안값이다. 회사 이메일 도메인 그룹은 값 없이 만들고, 관리자가 화면에서 더한다(값이 없으면 누구도 임직원으로 인정되지 않는다)

SET NAMES utf8mb4;

''' + '\n\n'.join(vals(gc) for gc in dict.fromkeys(v[0] for v in N2.V)) + f'''

INSERT INTO SYS_CODE_GROUP (CODE_GROUP_ID, CODE_GROUP_CD, CODE_GROUP_NM, CODE_GROUP_ENGLISH_NM, OWNER_DOMAIN_CD, CODE_GROUP_DESC, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(2254, 'EMPLOYEE_EMAIL_DOMAIN', '회사 이메일 도메인', 'Employee Email Domain', 'MBR', '임직원으로 인정하는 회사 이메일의 @ 뒤 주소. 코드 이름에 주소를 적는다. 여기에 없는 주소로는 임직원 인증을 할 수 없다. 회사 이메일 인증만으로 실제 재직이 확인된 것은 아니다 (회원 C-332 A, NS-127 A)', 'SYSTEM', 'FLYWAY:V229');

INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, USE_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
{(","+chr(10)).join(cs)};

INSERT INTO SYS_NOTIFICATION_TEMPLATE (NOTIFICATION_TEMPLATE_ID, NOTIFICATION_TYPE_CD, NOTIFICATION_CHANNEL_CD, TEMPLATE_VER, TEMPLATE_APPROVAL_STATUS_CD, APPROVED_AT, USE_START_AT, EXTERNAL_VENDOR_ID, VENDOR_TEMPLATE_CD, TITLE_CN, BODY_CN, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
{(","+chr(10)).join(ts)};

-- 기한이 지난 회수의 자동 철회 (클레임 CL-216 A, 배치 BT-38 A)
INSERT INTO SYS_BATCH_JOB (BATCH_JOB_ID, JOB_CD, JOB_NM, JOB_DESC, OWNER_DOMAIN_CD, EXECUTION_MEANS_CD, USE_YN, EXECUTION_LIMIT_MINUTE_CNT, NO_PROGRESS_LIMIT_MINUTE_CNT, SCHEDULE_DESC, EXPECTED_INTERVAL_MINUTE_CNT, ONCE_PER_BASE_DATE_YN, AUTO_RETRY_CNT, PII_PURGE_YN, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(96, 'CLM_AUTO_WITHDRAW', '클레임 기한 경과 자동 철회 (회수 기한, 추가 결제 대기 기한)', '클레임 기한 경과 자동 철회. 고객 책임이 확인된 회수만 철회하고 나머지는 관리자 확인으로 올린다 (클레임 CL-9 A, CL-216 A, BT-38 A)', 'CLM', 'APPLICATION', 'Y', 10, 5, '1시간마다', 60, 'N', 0, 'N', 'SYSTEM', 'FLYWAY:V229');
''')

# V233: 서류 연장의 상한 2개(C-350 A), 결산 확정 권한(NS-131 A), 계정 합치기 승인 권한(AD-64 A)
PM = [(99, 'INV_CLOSING_FINALIZATION', 'READ', '재고 결산 확정', 76), (100, 'INV_CLOSING_FINALIZATION', 'APPROVE', '재고 결산 확정', 76)]
rq = re.search(r"\(\d+, 'MBR_REQUEST', 'WRITE', '([^']+)', (\d+), ", OLD)
PM.append((101, 'MBR_REQUEST', 'APPROVE', rq[1], int(rq[2])))
out('V233__evidence_limit_closing_finalization.sql', f'''-- V233__evidence_limit_closing_finalization.sql: 신원 서류 연장의 상한 2개, 재고 결산 확정 권한 2개, 계정 합치기 승인 권한 1개
-- tools/pdfgen/common/sysvals_p2.py가 만든다. 손으로 고치지 않는다
-- 근거: 회원 C-350 A, 이름 NS-131 A, 관리자 AD-63 A·AD-64 A (2026-12-25 14:52 승인)
-- 세 권한 모두 최고 관리자만 받는다. 자기가 올린 신청을 승인하지 못하는 것과 서류를 신청 한 건 단위로만 여는 것은 서버가 막는다

SET NAMES utf8mb4;

{vals('MEMBER_POLICY', N2.NEXT, sum(v[0] == 'MEMBER_POLICY' for v in N2.V), 'V233')}

INSERT INTO SYS_ADMIN_PERMISSION (ADMIN_PERMISSION_ID, MENU_CD, PERMISSION_ACTION_CD, MENU_NM, MENU_SORT_SN, USE_YN, INTERNET_ISOLATION_REQUIRED_YN, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
''' + ',\n'.join(f"({i}, '{m}', '{a}', '{n}', {o}, 'Y', 'N', 'SYSTEM', 'FLYWAY:V233')" for i, m, a, n, o in PM) + ''';

-- 1 최고 관리자
INSERT INTO SYS_ADMIN_ROLE_PERMISSION (ADMIN_ROLE_ID, ADMIN_PERMISSION_ID, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
''' + ',\n'.join(f"(1, {p[0]}, 'SYSTEM', 'FLYWAY:V233')" for p in PM) + ''';
''')

# V334: 분실 의심 반품의 먼저 환불 (CL-234 A). 정책값 4개, 이력 까닭 2개, 알림 1종, 문구 3행, 배치 작업 1행
CL = G['clm']; rn = lambda c: next(v for v in CL['CODES']['STATUS_CHANGE_REASON_CD'] if v[0] == c)
x = next(v for v in N['CODES']['NOTIFICATION_TYPE_CD'] if v[0] == 'CLM_LOSS_CHECKING'); so = (N['CODES']['NOTIFICATION_TYPE_CD'].index(x) + 1) * 10
rg = re.search(r"^\(\d+, (\d+), 'CLAIM_STATUS_CHANGE_REASON', 'LOST_CLAIM_OBJECTED', .*?, (\d+), 'Y', ", OLD, re.M)
CHK = "[예시몰] 반품 상품 확인 중 안내\\n주문번호: #{주문번호}\\n상품: #{상품명}\\n확인하는 수량: #{확인수량}개\\n보내신 반품 상품을 확인하고 있습니다. #{예정일}까지 결과를 알려 드리겠습니다.\\n따로 하실 일은 없습니다. 상품을 보낼 때의 사진이나 접수증이 있으면 고객센터로 보내 주셔도 됩니다."
OVD = "<p>목표일이 지난 분실 심사가 #{기한지남건수}건 있습니다. 가장 오래된 목표일은 #{가장오래된목표일}입니다. 저절로 거절되거나 환불되지 않으니 심사를 끝내 주세요.</p><p>#{목록}</p>"
TC = 'INSERT INTO SYS_NOTIFICATION_TEMPLATE (NOTIFICATION_TEMPLATE_ID, NOTIFICATION_TYPE_CD, NOTIFICATION_CHANNEL_CD, TEMPLATE_VER, TEMPLATE_APPROVAL_STATUS_CD, APPROVED_AT, USE_START_AT, EXTERNAL_VENDOR_ID, VENDOR_TEMPLATE_CD, TITLE_CN, BODY_CN, CREATED_BY_TYPE_CD, CREATED_BY) VALUES'
AT = "'APPROVED', '2026-09-01 09:00:00', '2026-09-01 09:00:00'"
CC = 'INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, USE_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES'
out('V334__clm_loss_refund_values.sql', f'''-- V334__clm_loss_refund_values.sql: 분실 의심 반품의 먼저 환불. 기준값 {len(N2.LOSS)}개, 이력 까닭 2개, 알림 종류 1개와 문구 3행, 배치 작업 1개
-- tools/pdfgen/common/sysvals_p2.py가 만든다. 손으로 고치지 않는다. 값 목록 검사는 V333
-- 근거: 클레임 CL-234 A (2026-12-25 15:31 승인, docs/db/2차구현/질문_분실환불과_택배사배상_CL-234.md). 허용 범위의 최소·최대는 제안값이다. 자동으로 나가는 돈의 상한은 화면에서 고치지 않는다
-- 저절로 환불하는 일은 서버 설정이 꺼져 있으면 돌지 않는다 (28일 전에는 켜지 않는다)

SET NAMES utf8mb4;

{vals('CLAIM_POLICY', N2.LOSS, sum(v[0] == 'CLAIM_POLICY' for v in N2.V), 'V334')}

{CC}
({CL['CODEID']['CLAIM_STATUS_CHANGE_REASON', 'LOST_AUTO_REFUNDED']}, {rg[1]}, 'CLAIM_STATUS_CHANGE_REASON', 'LOST_AUTO_REFUNDED', {q(rn('LOST_AUTO_REFUNDED')[1])}, {q(rn('LOST_AUTO_REFUNDED')[2])}, {q(rn('LOST_AUTO_REFUNDED')[3])}, {int(rg[2]) + 10}, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V334'),
({CL['CODEID']['CLAIM_STATUS_CHANGE_REASON', 'LOST_REFUND_HELD']}, {rg[1]}, 'CLAIM_STATUS_CHANGE_REASON', 'LOST_REFUND_HELD', {q(rn('LOST_REFUND_HELD')[1])}, {q(rn('LOST_REFUND_HELD')[2])}, {q(rn('LOST_REFUND_HELD')[3])}, {int(rg[2]) + 20}, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V334'),
({N['CODEID'][gn, x[0]]}, {m0}, 'NOTIFICATION_TYPE', '{x[0]}', {q(C.clean(x[1]))}, {q(C.clean(x[2]))}, {q(C.cut(C.clean(x[3]), 500))}, {so}, {m[2]}, 'SYSTEM', 'FLYWAY:V334');

{TC}
(191, 'CLM_LOSS_CHECKING', 'ALIMTALK', 1, {AT}, 5, 'clm_loss_checking_v1', NULL, '{CHK}', 'SYSTEM', 'FLYWAY:V334'),
(192, 'CLM_LOSS_CHECKING', 'LMS', 1, {AT}, 5, 'lms_clm_loss_checking_v1', '[예시몰] 반품 상품 확인 중 안내', '{CHK}', 'SYSTEM', 'FLYWAY:V334'),
(193, 'CLM_DEADLINE_ALERT', 'EMAIL', 1, {AT}, NULL, NULL, '[예시몰] 기한이 지난 분실 심사 #{{기한지남건수}}건', '{OVD}', 'SYSTEM', 'FLYWAY:V334');

INSERT INTO SYS_BATCH_JOB (BATCH_JOB_ID, JOB_CD, JOB_NM, JOB_DESC, OWNER_DOMAIN_CD, EXECUTION_MEANS_CD, USE_YN, EXECUTION_LIMIT_MINUTE_CNT, NO_PROGRESS_LIMIT_MINUTE_CNT, SCHEDULE_DESC, EXPECTED_INTERVAL_MINUTE_CNT, ONCE_PER_BASE_DATE_YN, AUTO_RETRY_CNT, PII_PURGE_YN, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(76, 'CLM_LOSS_REFUND', '분실 의심 반품의 먼저 환불·보류 (심사 기한 경과 알림)', '회수 중 없어진 것으로 보이는 상품을 기한 안에 먼저 환불하거나, 보류할 까닭이 있으면 심사로 보낸다. 심사 목표일을 넘긴 것은 관리자에게 날마다 알린다 (클레임 CL-234 A, CL-220 A)', 'CLM', 'APPLICATION', 'Y', 10, 5, '매일 09:40', 1440, 'Y', 0, 'N', 'SYSTEM', 'FLYWAY:V334');
''')
