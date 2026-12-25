"""회원 태그, 검색어 기록, 비회원 개인정보 요구(V300~V308)를 실제 MySQL에서 확인한다 (GitHub, 약 2분). 17번 세션. 태그검색 확정표 6장, 비회원개인정보 확정표 4장
사용: python3 tools/pdfgen/ddl/next/test_tag_db.py"""
import json, os, subprocess, sys, threading, time
HERE = os.path.dirname(os.path.abspath(__file__)); sys.path.insert(0, os.path.dirname(HERE))
import testdata_sql as TS, verify as V, verify_next as VN
fail = 0
def say(n, ok, more=''):
    global fail; fail += not ok; print('○' if ok else '×', n, '' if ok else f'→ {str(more)[:900]}', flush=True)
no = lambda f: int(os.path.basename(f)[1:].split('__')[0]); m = V.start(); one = lambda q: m.run(q)[0].strip()
def do(n, q): e = m.run(q)[1]; say(n, not e, e)
def both(a, b):
    # 앞의 것이 잠금을 쥔 채 1초 기다리는 동안 뒤의 것이 시작한다
    r = [None, None]
    def go(i, q, wait): time.sleep(0.4 * i); r[i] = m.run('SET TRANSACTION ISOLATION LEVEL READ COMMITTED; START TRANSACTION; ' + q + (' DO SLEEP(1); ' if wait else '') + ' COMMIT;')
    t = [threading.Thread(target=go, args=(0, a, True)), threading.Thread(target=go, args=(1, b, False))]
    [x.start() for x in t]; [x.join() for x in t]; return r
try:
    fs = sorted(VN.vfiles(), key=no); er = [(os.path.basename(f), e) for f in fs for e in m.run(open(f, encoding='utf-8').read())[1][:2]]; say('V 파일 전부 오류 0', not er, er)
    sql, n, _w, _m, _l = VN.rows_sql(TS.migration_columns(VN.MIG)); e = m.run(sql, force=True)[1]; say(f'테스트 데이터 {n}행 오류 0', not e, e[:3])
    print('— 태그'); MT = 'MBR_MEMBER_TAG'
    tag = lambda who: f"INSERT INTO {MT} (MEMBER_ID, TAG_ID, TAG_ASSIGNMENT_METHOD_CD, ASSIGNED_AT, ASSIGNED_BY_ADMIN_USER_ID, ASSIGNMENT_REASON_CN, CREATED_BY_TYPE_CD, CREATED_BY) VALUES (1, 2, 'MANUAL', NOW(6), {who}, '이어서 응대', 'ADMIN', '{who}'); "
    r = both(tag(7), tag(9)); say('뗀 태그를 두 관리자가 함께 다시 붙임 → 하나만', one(f'SELECT COUNT(*) FROM {MT} WHERE MEMBER_ID = 1 AND TAG_ID = 2 AND RELEASED_AT IS NULL;') == '1' and not r[0][1] and '1062' in str(r[1][1]), r)
    off = f"UPDATE {MT} SET RELEASED_AT = NOW(6), TAG_RELEASE_REASON_CD = 'PERSONALIZATION_OFF' WHERE MEMBER_ID = 1 AND TAG_ID = 1 AND RELEASED_AT IS NULL; SELECT ROW_COUNT(); "
    adm = f"UPDATE {MT} SET RELEASED_AT = NOW(6), TAG_RELEASE_REASON_CD = 'ADMIN', RELEASED_BY_ADMIN_USER_ID = 7 WHERE MEMBER_ID = 1 AND TAG_ID = 1 AND RELEASED_AT IS NULL; SELECT ROW_COUNT(); "
    r = both(off, adm); say('개인화를 거두는 것과 관리자가 떼는 것이 함께 → 하나만', one(f'SELECT TAG_RELEASE_REASON_CD FROM {MT} WHERE MEMBER_TAG_ID = 1;') == 'PERSONALIZATION_OFF' and r[1][0].strip() == '0', r)
    print('— 법정 요구: 통과해야 하는 것'); LR = 'CLM_INQUIRY_LEGAL_REQUEST'
    back = f"UPDATE {LR} SET IDENTITY_VERIFICATION_METHOD_CD = NULL, IDENTITY_VERIFIED_AT = NULL, IDENTITY_VERIFIED_BY_ADMIN_USER_ID = NULL, VERIFICATION_DETAIL_CN = NULL, OBJECTION_WAIT_UNTIL_AT = NULL, APPROVED_BY_ADMIN_USER_ID = NULL, APPROVED_AT = NULL, LEGAL_RETENTION_CHECK_CN = NULL, PRIVACY_RESULT_CD = NULL, RESULT_DECIDED_AT = NULL, RESULT_REASON_CN = NULL, PROCESSED_BY_ADMIN_USER_ID = NULL, RESULT_NOTIFIED_AT = NULL, RESULT_VIEW_EXPIRES_AT = NULL, RESULT_FIRST_VIEWED_AT = NULL WHERE INQUIRY_ID = 7;"
    do('휴대폰 본인인증이면 승인 없이 수용', f"UPDATE {LR} SET IDENTITY_VERIFICATION_METHOD_CD = 'IDENTITY_VERIFICATION', IDENTITY_VERIFIED_AT = '2026-11-21 10:00:00', PRIVACY_RESULT_CD = 'ACCEPTED', RESULT_DECIDED_AT = '2026-11-22 10:00:00', PROCESSED_BY_ADMIN_USER_ID = 7 WHERE INQUIRY_ID = 7;"); do('되돌림', back)
    weak = "IDENTITY_VERIFICATION_METHOD_CD = 'RECORD_MATCH', IDENTITY_VERIFIED_AT = '2026-11-21 10:00:00', IDENTITY_VERIFIED_BY_ADMIN_USER_ID = 7, VERIFICATION_DETAIL_CN = '맞춰 봄', OBJECTION_WAIT_UNTIL_AT = '2026-11-24 10:00:00'"
    do('기록 대조로 확인한 요구의 거절은 승인 없이', f"UPDATE {LR} SET {weak}, PRIVACY_RESULT_CD = 'REFUSED', RESULT_REASON_CN = '확인되지 않음', RESULT_DECIDED_AT = '2026-11-22 10:00:00', PROCESSED_BY_ADMIN_USER_ID = 7 WHERE INQUIRY_ID = 7;"); do('되돌림', back)
    do('기록 대조, 이의 대기, 다른 관리자의 승인, 통지까지', f"UPDATE {LR} SET {weak}, APPROVED_BY_ADMIN_USER_ID = 9, APPROVED_AT = '2026-11-24 11:00:00', LEGAL_RETENTION_CHECK_CN = '주문은 남김', PRIVACY_RESULT_CD = 'ACCEPTED', RESULT_DECIDED_AT = '2026-11-25 10:00:00', PROCESSED_BY_ADMIN_USER_ID = 7, RESULT_NOTIFIED_AT = '2026-11-25 11:00:00', RESULT_VIEW_EXPIRES_AT = '2026-12-02 11:00:00' WHERE INQUIRY_ID = 7;")
    see = lambda t: f"UPDATE {LR} SET RESULT_FIRST_VIEWED_AT = '{t}' WHERE INQUIRY_ID = 7 AND RESULT_FIRST_VIEWED_AT IS NULL; SELECT ROW_COUNT(); "
    r = both(see('2026-11-26 10:00:00'), see('2026-11-26 10:00:01')); say('두 창에서 함께 열기 → 처음 본 때는 하나', one(f'SELECT RESULT_FIRST_VIEWED_AT FROM {LR} WHERE INQUIRY_ID = 7;').startswith('2026-11-26 10:00:00') and r[1][0].strip() == '0', r)
    print('— 월 파티션 정리 (V306)'); PL = 'SYS_SEARCH_KEYWORD_LOG'
    parts = lambda t: one(f"SELECT GROUP_CONCAT(PARTITION_NAME ORDER BY PARTITION_ORDINAL_POSITION) FROM information_schema.PARTITIONS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = '{t}';")
    a = parts(PL); do('정리 작업을 실제로 한 번', "CALL PARTITION_MAINTENANCE_RUN('SCHEDULED', NULL, CURDATE(), NULL);")
    st, js = (m.run("SELECT BATCH_RUN_STATUS_CD, RESULT_SUMMARY_JSON FROM SYS_BATCH_RUN r JOIN SYS_BATCH_JOB j USING (BATCH_JOB_ID) WHERE j.JOB_CD = 'PARTITION_MAINTENANCE' ORDER BY BATCH_RUN_ID DESC LIMIT 1;")[0].strip().split('\t') + ['{}'])[:2]
    d = json.loads(js); say(f'표 11개가 모두 됨: {st}', st == 'SUCCEEDED' and len(d) == 11 and all(v['added'] is not None for v in d.values()), (st, js))
    print('  검색어 기록의 파티션:', a, '→', parts(PL), flush=True)
    # 1년이 지난 달이 지워지는지: 서버의 날짜를 14개월 뒤로 두고 같은 도우미를 부른다
    e = m.run(f"SET TIMESTAMP = UNIX_TIMESTAMP(CURDATE() + INTERVAL 14 MONTH); CALL SYS_PARTITION_MAINTAIN('{PL}', 12, @a, @b); SELECT @a, @b;"); p = parts(PL); say('14개월 뒤에는 지난 달이 지워지고 다음 달이 생김', not e[1] and 'p202612' not in p and 'pmax' in p and one(f'SELECT COUNT(*) FROM {PL};') == '0', (e, p))
finally: subprocess.run(['docker', 'rm', '-f', '-v', V.NAME], capture_output=True)
print('실패', fail); sys.exit(1 if fail else 0)
