"""2차 기준값(CM-58 A)의 V 파일과 반품 사유 변경 안내(NS-126 A)의 값·문구 V 파일을 원본에서 만든다.
사용: python3 tools/pdfgen/common/sysvals_p2.py   (V220, V222, V226을 db/migration에 쓴다. next에 합친 뒤에는 다시 만들지 않는다. V221, V225는 next/plan.py)"""
import os, re, subprocess, sys, tempfile
H = os.path.dirname(os.path.abspath(__file__)); D = os.path.join(os.path.dirname(H), 'ddl'); MIG = os.path.join(os.path.dirname(os.path.dirname(os.path.dirname(H))), 'db', 'migration')
sys.path.insert(0, D)
import codes as C
q = C.q; G = C.generators(tempfile.mkdtemp())
OLD = '\n'.join(open(os.path.join(MIG, f), encoding='utf-8').read() for f in os.listdir(MIG) if re.match(r'V\d+__', f) and not f.startswith(('V220_', 'V222_', 'V226_')))
KEYS = {
 'ORDER_POLICY': ['CART_MEMBER_MAX_ROWS', 'CART_GUEST_MAX_ROWS', 'GIFT_ADDRESS_INPUT_DAYS', 'GIFT_LINK_MAX_SEND', 'GIFT_LINK_MIN_INTERVAL', 'GUEST_LOOKUP_LOCK_COUNT', 'GUEST_LOOKUP_LOCK_PERIOD', 'GUEST_LOOKUP_FAIL_RESET',
                  'GUEST_LOOKUP_IP_FAIL_LIMIT', 'GUEST_LOOKUP_IP_WINDOW', 'GUEST_LOOKUP_IP_BLOCK_PERIOD', 'GUEST_LOOKUP_CAPTCHA_COUNT'],
 'PAYMENT_POLICY': ['ADDITIONAL_PAYMENT_TIMEOUT', 'PAYOUT_TRANSFER_RETRY_MAX', 'RECON_UNRESOLVED_ALERT_DAYS'],
 'DELIVERY_POLICY': ['WAYBILL_LOCK_WAIT_SECONDS'], 'STOCK_POLICY': ['STALE_HOLD_DAYS', 'INBOUND_MOVE_CONSENT_DUE'],
 'MEMBER_POLICY': ['RETURN_ABUSE_RATE', 'UNSUBSCRIBE_LINK_VALID_PERIOD'],
 'SYSTEM_POLICY': [f'VERIFICATION_{a}_{b}' for a in ('VALID_PERIOD', 'ATTEMPT_LIMIT') for b in ('REFUND_ACCOUNT_ONE_WON', 'GIFT_RECIPIENT')],   # 비회원 조회 비밀번호 재설정의 두 값은 이름이 52·53자라 CODE_CD VARCHAR(50)에 들어가지 않는다. 이름은 NS-128 답 대기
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
def out(f, s): open(os.path.join(MIG, f), 'w', encoding='utf-8').write(s); print(f, len(s))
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
