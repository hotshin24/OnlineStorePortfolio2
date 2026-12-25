# 23번 독립 시험: 협력사 지급 계좌(V153)에 27번이 넣지 않은 틀린 값과 옳은 값을 넣는다. 합치지 않는 가지, GitHub Actions에서만 돈다.
# 기대 'DB' = 저장할 때 거절, '규칙' = 저장은 되고 금액 규칙이 찾아야 함, 'OK' = 저장되고 아무 규칙에도 걸리지 않음
import re, sys, os
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import test_p4_upgrade as T
VN, V, N = T.VN, T.V, T.N
A = lambda s, i: f"UPDATE SCM_SUPPLIER_BANK_ACCOUNT SET {s} WHERE SUPPLIER_BANK_ACCOUNT_ID = {i};"
P = lambda s, i: f"UPDATE SCM_SUPPLIER_PAYMENT SET {s} WHERE SUPPLIER_PAYMENT_ID = {i};"
S = 'SUPPLIER_BANK_ACCOUNT_STATUS_CD'


def new(vendor=92, sn=2, ver=1, **k):
    v = dict(SUPPLIER_VENDOR_ID=vendor, ACCOUNT_SN=sn, ACCOUNT_VER=ver, CURRENCY_CD="'KRW'", BANK_CD="'088'", ACCOUNT_NUMBER_ENC="X'01'", MASKED_ACCOUNT_NO="'000-****-**0077'",
             ACCOUNT_NUMBER_HASH="UNHEX(SHA2('S23', 256))", HASH_KEY_VER="'1'", ACCOUNT_HOLDER_NM="'한빛어패럴'", CHANGE_REQUESTED_AT="'2026-12-13 10:00:00'", CHANGE_REASON_CN="'새 계좌'",
             REGISTERED_BY_ADMIN_USER_ID=9, CREATED_BY_TYPE_CD="'SYSTEM'", CREATED_BY="'TEST'")
    v.update(k)
    return f"INSERT INTO SCM_SUPPLIER_BANK_ACCOUNT ({', '.join(v)}) VALUES ({', '.join(str(x) for x in v.values())});"


CHK = dict(VERIFICATION_METHOD_CD="'PHONE'", VERIFICATION_CONTACT_SOURCE_CD="'CONTRACT'", VERIFICATION_CONTACT_CONFIRMED_AT="'2026-08-20 10:00:00'",
           MASKED_VERIFICATION_CONTACT_NO="'02-****-1234'", VERIFIED_BY_ADMIN_USER_ID=7, VERIFIED_AT="'2026-12-14 10:00:00'", VERIFICATION_RESULT_CN="'일치'")
VER = {**CHK, S: "'VERIFIED'"}
APP = {**CHK, 'APPROVED_BY_ADMIN_USER_ID': 12, 'APPROVED_AT': "'2026-12-15 10:00:00'", 'APPLY_START_AT': "'2026-12-15 10:00:00'", S: "'APPROVED'"}
END = {'APPLY_END_AT': "'2026-12-20 10:00:00'", 'STATUS_CHANGE_REASON_CN': "'바뀜'", 'PII_RETENTION_END_DT': "'2027-12-20'", S: "'ENDED'"}
cut = lambda d, *ks: {k: v for k, v in d.items() if k not in ks}
UNSENT = "REQUESTED_AT = '2026-12-13 10:00:00', PAID_AT = NULL, PAID_BY_ADMIN_USER_ID = NULL, TRANSFER_REFERENCE_NO = NULL, TRANSFER_ATTEMPT_JSON = NULL, SUPPLIER_PAYMENT_STATUS_CD = 'APPROVED'"

CASES = [('등록만 한 줄', new(), 'OK'), ('확인된 줄', new(**VER), 'OK'), ('승인된 줄', new(**APP), 'OK'), ('종료된 줄', new(**{**APP, **END}), 'OK'),
         ('승인 기록 없이 승인 상태', new(**{**CHK, S: "'APPROVED'"}), 'DB')]
CASES += [(f'승인 상태인데 {k} 비움', new(**cut(APP, k)), 'DB') for k in CHK]
CASES += [(f'확인 상태인데 {k} 비움', new(**cut(VER, k)), 'DB') for k in CHK]
CASES += [
 ('등록 9, 확인 7, 승인 9', new(**{**APP, 'APPROVED_BY_ADMIN_USER_ID': 9}), 'DB'),
 ('등록 9, 확인 7, 승인 7', new(**{**APP, 'APPROVED_BY_ADMIN_USER_ID': 7}), 'DB'),
 ('등록 9, 확인 9', new(**{**VER, 'VERIFIED_BY_ADMIN_USER_ID': 9}), 'DB'),
 ('확인을 다 적고도 등록 상태로 남음', new(**CHK), '규칙'),
 ('확인 상태인데 승인자와 승인 일시가 있음', new(**{**cut(APP, 'APPLY_START_AT'), S: "'VERIFIED'"}), 'DB'),
 ('승인자는 있고 승인 일시가 없음', new(**cut(APP, 'APPROVED_AT')), 'DB'),
 ('쓰기 시작한 때가 승인보다 하루 앞', new(**{**APP, 'APPLY_START_AT': "'2026-12-14 10:00:00'"}), '규칙'),
 ('연락처를 안 때가 변경 요청과 같은 시각', new(**{**VER, 'VERIFICATION_CONTACT_CONFIRMED_AT': "'2026-12-13 10:00:00'"}), 'DB'),
 ('저장된 연락처를 변경 요청 하루 전에 바꿔 둠 (30일 유예, 조건 8)', new(**{**VER, 'VERIFICATION_CONTACT_SOURCE_CD': "'SUPPLIER_CONTACT'", 'VERIFICATION_CONTACT_CONFIRMED_AT': "'2026-12-12 10:00:00'"}), '규칙'),
 ('공식 등록 정보는 요청 뒤에 찾아도 됨', new(**{**VER, 'VERIFICATION_CONTACT_SOURCE_CD': "'OFFICIAL_REGISTRY'", 'VERIFICATION_CONTACT_CONFIRMED_AT': "'2026-12-13 15:00:00'"}), 'OK'),
 ('공식 등록 정보를 확인한 뒤에 찾음', new(**{**VER, 'VERIFICATION_CONTACT_SOURCE_CD': "'OFFICIAL_REGISTRY'", 'VERIFICATION_CONTACT_CONFIRMED_AT': "'2026-12-14 15:00:00'"}), 'DB'),
 ('없는 은행 이름', new(BANK_CD="'NO_SUCH_BANK'"), '규칙'),
 ('반려인데 까닭이 없음', new(**{S: "'REJECTED'"}), 'DB'),
 ('종료인데 까닭이 없음', new(**cut({**APP, **END}, 'STATUS_CHANGE_REASON_CN')), 'DB'),
 ('승인된 적 없이 종료', new(**END), 'DB'),
 ('기간이 겹치는 끝난 버전 (버전 1은 12-12까지, 이 버전은 12-10부터)', new(sn=1, ver=3, **{**APP, **END, 'CHANGE_REQUESTED_AT': "'2026-12-01 10:00:00'", 'VERIFIED_AT': "'2026-12-02 10:00:00'", 'APPROVED_AT': "'2026-12-10 10:00:00'", 'APPLY_START_AT': "'2026-12-10 10:00:00'"}), '규칙'),
 ('버전 2가 없는데 버전 3', new(sn=2, ver=3), '규칙'),
 ('같은 자리에 승인본과 사용 중지본', A(S + " = 'SUSPENDED', STATUS_CHANGE_REASON_CN = '의심'", 3) + new(sn=1, ver=3, **APP), 'DB'),
 ('승인된 계좌의 번호만 제자리에서 바꿈 (조건 3)', A("ACCOUNT_NUMBER_ENC = X'99', ACCOUNT_NUMBER_HASH = UNHEX(SHA2('OTHER', 256)), MASKED_ACCOUNT_NO = '000-****-**9999'", 3), '규칙'),
 ('파기: 예금주만 남음', T.PURGE2.replace(' ACCOUNT_HOLDER_NM = NULL,', ''), 'DB'),
 ('파기: 암호문만 남음', T.PURGE2.replace('ACCOUNT_NUMBER_ENC = NULL, ', ''), 'DB'),
 ('파기: 비교 값만 남음', T.PURGE2.replace('ACCOUNT_NUMBER_HASH = NULL, ', ''), 'DB'),
 ('파기: 확인한 연락처만 남음', T.PURGE2.replace(' MASKED_VERIFICATION_CONTACT_NO = NULL,', ''), 'DB'),
 ('끝나기 전의 때로 파기를 적음', T.PURGE2.replace('2027-12-13 04:00:00', '2026-12-01 04:00:00'), '규칙'),
 ('파기해도 지급의 금액과 계좌 번호표가 남음', T.PURGE2, 'OK'),
 ('승인된 지급의 계좌만 요청 뒤에 바꿈 (조건 4)', P('SUPPLIER_BANK_ACCOUNT_ID = 3, ' + UNSENT, 2), '규칙'),
 ('송금 기록이 빈 목록인 지급 완료', P('TRANSFER_ATTEMPT_JSON = JSON_ARRAY()', 2), 'DB'),
 ('송금 기록이 목록이 아니라 글자인 지급 완료', P("TRANSFER_ATTEMPT_JSON = JSON_QUOTE('성공')", 2), '규칙'),
 ('송금 기록이 모두 실패인데 지급 완료', P("TRANSFER_ATTEMPT_JSON = JSON_ARRAY(JSON_OBJECT('transferReferenceNo', TRANSFER_REFERENCE_NO, 'result', 'FAILED'))", 2), '규칙'),
 ('지연 이자율이 음수', T.PAID_LATE + (T.LATE % 2).replace('15.5', '-15.5'), 'DB'),
 ('지연 이자가 1,600원이 아니라 16,000원', T.PAID_LATE + (T.LATE % 2).replace("1600", "16000"), '규칙'),
 ('한 지급에 지연 이자를 두 번', T.PAID_LATE + T.LATE % 2 + (T.LATE % 2).replace("(9, 'SP2701-0009'", "(10, 'SP2701-0010'"), '규칙'),
]


def E(**o):
    """운임 추정 하나. 이미 든 다른 비용은 두지 않고 27번 시험과 같은 입고 원가에, 값만 다르게"""
    v = {'문서종류': "'QUOTE'", '문서번호': "'Q-1'", '파일번호': "'est/1'", '지문': "'ab'", '요청관리자': '9', '승인관리자': '12', '승인일시': "'2026-11-27 10:00:00'"}
    v.update(o); v = {k: x for k, x in v.items() if x is not None}
    est = 'JSON_OBJECT(' + ', '.join(f"'{k}', {x}" for k, x in v.items()) + ')'
    return ("UPDATE SCM_RECEIPT_COST SET LANDED_COST_JSON = JSON_OBJECT('DOMESTIC_FREIGHT', JSON_OBJECT('금액', 7000, '추정', " + est + ")), LANDED_COST_AMT = 7000, TOTAL_COST_AMT = 133000, "
            "CONFIRMED_UNIT_COST_AMT = 19000 WHERE RECEIPT_LINE_ID = 2;")


CASES += [
 ('운임 추정: 견적서와 다른 관리자의 승인', E(), 'OK'),
 ('운임 추정: 계약서', E(문서종류="'CONTRACT'"), 'OK'),
 ('운임 추정: 요청자와 승인자가 같고 한쪽은 글자', E(승인관리자="'9'"), '규칙'),
 ('운임 추정: 승인자를 0으로', E(승인관리자='0'), '규칙'),
 ('운임 추정: 없는 관리자가 승인', E(승인관리자='987654'), '규칙'),
 ('운임 추정: 승인자는 있고 승인 일시가 빔', E(승인일시=None), '규칙'),
 ('운임 추정: 승인 일시가 빈 글자', E(승인일시="''"), '규칙'),
 ('운임 추정: 요청자가 없음', E(요청관리자=None), '규칙'),
 ('운임 추정: 정해 둔 비율로 계산', E(문서종류="'RATE'"), '규칙'),
 ('운임 추정: 문서번호가 공백뿐', E(문서번호="'   '"), '규칙'),
 ('운임 추정: 파일이 없음', E(파일번호=None), '규칙'),
 ('운임 추정: 추정 표시만 있고 내용이 없음', E(문서종류=None, 문서번호=None, 파일번호=None, 지문=None, 요청관리자=None, 승인관리자=None, 승인일시=None), '규칙'),
 ('운임 추정: 금액 0원으로 닫음', E().replace("'금액', 7000", "'금액', 0").replace('LANDED_COST_AMT = 7000, TOTAL_COST_AMT = 133000, CONFIRMED_UNIT_COST_AMT = 19000', 'LANDED_COST_AMT = 0, TOTAL_COST_AMT = 126000, CONFIRMED_UNIT_COST_AMT = 18000'), '규칙'),
 ('운임 추정: 승인을 기다리는 추정 (금액을 아직 적지 않음, 원가에 넣지 않음)', E(승인관리자=None, 승인일시=None).replace("'금액', 7000, ", '').replace('LANDED_COST_AMT = 7000, TOTAL_COST_AMT = 133000, CONFIRMED_UNIT_COST_AMT = 19000', 'LANDED_COST_AMT = 0, TOTAL_COST_AMT = 126000, CONFIRMED_UNIT_COST_AMT = 18000'), 'OK'),
 ('운임 추정: 승인 일시가 날짜가 아닌 글', E(승인일시="'어제'"), '규칙'),
 ('운임 추정: 음수 금액', E().replace("'금액', 7000", "'금액', -7000").replace('LANDED_COST_AMT = 7000, TOTAL_COST_AMT = 133000, CONFIRMED_UNIT_COST_AMT = 19000', 'LANDED_COST_AMT = -7000, TOTAL_COST_AMT = 119000, CONFIRMED_UNIT_COST_AMT = 17000'), '막힘'),
 ('운임 추정: 추정이 남은 달의 확정 마감', E() + T.CLOSE11, '규칙'),
 ('운임 추정: 추정이 남은 달의 가마감 (자료의 11월은 가마감)', E(), 'OK'),
]


# 승인 기록 (WC-457 A). 비밀키는 서버에만 있어 SQL 규칙은 모양과 순서만 본다. MARK 자리에 27번의 PROOF(그때의 상태에 맞는 기록)를 넣는다
MARK = '/*PROOF*/'
LOG, BA, PM = 'SYS_ADMIN_ACTION_LOG', "'SCM_SUPPLIER_BANK_ACCOUNT'", "'SCM_SUPPLIER_PAYMENT'"
_W = lambda t, i, kind=None: f"TARGET_TABLE_NM = {t} AND TARGET_ROW_ID = {i}" + (f" AND JSON_VALUE(REFERENCE_JSON, '$.proof.kind') = '{kind}'" if kind else '')
_DEL = lambda *a: f"DELETE FROM {LOG} WHERE {_W(*a)};"
_SET = lambda path, v, *a: f"UPDATE {LOG} SET REFERENCE_JSON = JSON_SET(REFERENCE_JSON, '$.proof.{path}', {v}) WHERE {_W(*a)};"
_HIDE2 = A(S + " = 'VERIFIED', APPROVED_BY_ADMIN_USER_ID = NULL, APPROVED_AT = NULL, APPLY_START_AT = NULL", 3)
_REVIVE1 = A(S + " = 'APPROVED', APPLY_END_AT = NULL, STATUS_CHANGE_REASON_CN = NULL, PII_RETENTION_END_DT = NULL", 2) + _DEL(BA, 2, 'ACCOUNT_ENDED')
CASES += [
 ('승인 기록: 아무것도 고치지 않음', MARK, 'OK'),
 ('승인 기록: 새 버전의 승인 칸을 비우고 옛 버전을 되살림 (새 버전의 기록은 남음)', MARK + _HIDE2 + _REVIVE1, '규칙'),
 ('승인 기록: 위와 같고 새 버전의 기록까지 지움 (소유 계정, SQL로는 못 찾는 한계)', MARK + _HIDE2 + _REVIVE1 + _DEL(BA, 3), 'OK'),
 ('승인 기록: 지급의 승인 기록만 지우고 순번과 앞 값을 이어 붙임', MARK + f"SET @m = (SELECT JSON_VALUE(REFERENCE_JSON, '$.proof.mac') FROM {LOG} WHERE {_W(PM, 2, 'PAYMENT_REQUESTED')});" + _DEL(PM, 2, 'PAYMENT_APPROVED') + _SET('seq', 2, PM, 2, 'PAYMENT_STARTED') + _SET('prev', '@m', PM, 2, 'PAYMENT_STARTED'), '규칙'),
 ('승인 기록: 같은 순번의 가짜 줄을 하나 더 넣음 (서버 계정으로도 됨)', MARK + f"INSERT INTO {LOG} (LOGGED_AT, ADMIN_USER_ID, ACTION_TYPE_CD, SCREEN_FUNCTION_CD, TARGET_TABLE_NM, TARGET_ROW_ID, REQUEST_IP, RESULT_CD, REFERENCE_JSON, CREATED_BY_TYPE_CD, CREATED_BY) SELECT LOGGED_AT, ADMIN_USER_ID, ACTION_TYPE_CD, SCREEN_FUNCTION_CD, TARGET_TABLE_NM, TARGET_ROW_ID, REQUEST_IP, RESULT_CD, REFERENCE_JSON, CREATED_BY_TYPE_CD, CREATED_BY FROM {LOG} WHERE {_W(BA, 3)};", '규칙'),
 ('승인 기록: 확인 값이 대문자', MARK + _SET('mac', "REPEAT('A', 64)", BA, 3), '규칙'),
 ('승인 기록: 계좌 번호와 해시를 바꿈 (모양은 맞아 SQL로는 못 찾는 한계, 서버의 몫)', MARK + A("ACCOUNT_NUMBER_ENC = X'0199', ACCOUNT_NUMBER_HASH = UNHEX(SHA2('OTHER2', 256))", 4), 'OK'),
]


def checked(e):   # 제약이 아닌 오류(1146 표 없음 등)는 "막음"이 아니라 시험 무효 (27번이 찾음)
    c = re.search(r'ERROR (\d+)', e[0]) if e else None
    if e and (not c or c.group(1) not in ('1048', '1062', '1364', '1451', '1452', '3819')): sys.exit('[S23] 시험 무효, 제약이 아닌 오류: ' + e[0][:300])
    return e


def main():
    if os.environ.get('GITHUB_ACTIONS') != 'true': sys.exit('GitHub Actions에서만 돌립니다. 이 컴퓨터의 Docker는 쓰지 않습니다.')
    fs = [f for f in VN.vfiles() if N.vno(f) <= 169 or 314 <= N.vno(f) <= 349]; bad = 0
    m = V.start()
    try:
        m.run('CREATE DATABASE p4acc;', db=None); e = T.load(m, 'p4acc', fs)
        if e: sys.exit('끝까지 만들지 못함: ' + e)
        _o, e = m.run(VN.rows_sql(T.columns(fs))[0], db='p4acc', force=True)
        if e: sys.exit(f'테스트 행을 넣지 못함: {e[0]}')
        chk = 'SET NAMES utf8mb4;\n' + T.read(T.SQL)

        def hits(b):
            o, e = m.run('SET NAMES utf8mb4; START TRANSACTION;\n' + (b if MARK in b else b + MARK).replace(MARK, getattr(T, 'PROOF', '')) + '\n' + chk + 'ROLLBACK;\n', db='p4acc')
            return [x.split('\t')[0] for x in o.splitlines() if x.split('\t')[-1] != '0'], checked(e)
        base = set(hits('')[0])
        print('[S23A] 고치지 않은 자료:', sorted(base))
        for i, (d, s, want) in enumerate(CASES, 1):
            r, e = hits(s); r = [x for x in r if x not in base]
            got = 'DB' if e else '규칙' if r else 'OK'
            ok = got == want or want == '막힘' and got != 'OK'; bad += not ok
            print(f"[S23A] {i:2} {'맞음' if ok else '다름'} 기대 {want} 실제 {got} | {d} | {(e[0] if e else ', '.join(r))}"[:460])
        print(f'[S23A] {len(CASES)}개 중 다름 {bad}')
    finally:
        import subprocess; subprocess.run(['docker', 'rm', '-f', '-v', V.NAME], capture_output=True)


if __name__ == '__main__': main()
