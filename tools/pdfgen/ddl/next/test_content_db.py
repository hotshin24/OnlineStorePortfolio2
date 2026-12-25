"""고객센터(V278)와 매거진·검색 사전·상담 평가·답글 숨김(V281)에서 통과해야 하는 것과 동시에 오는 것을 실제 MySQL에서 본다 (GitHub, 약 2분). 17번 세션
거절되어야 하는 것은 neg_CS2.sql, neg_CNT.sql. 서버가 없어 이 표에 쓰는 문장만 서버의 차례(리뷰 → 노출 제한·신고)로 실행한다.
사용: python3 tools/pdfgen/ddl/next/test_content_db.py"""
import os, subprocess, sys, time
from concurrent.futures import ThreadPoolExecutor
HERE = os.path.dirname(os.path.abspath(__file__)); sys.path.insert(0, os.path.dirname(HERE))
import testdata_sql as TS, verify as V, verify_next as VN
fail = 0
def say(n, ok, more=''):
    global fail; fail += not ok; print('○' if ok else '×', n, '' if ok else f'→ {str(more)[:600]}', flush=True)
m = V.start(); U = 'SET NAMES utf8mb4; SET SESSION TRANSACTION ISOLATION LEVEL READ COMMITTED; START TRANSACTION; '; W = ' DO SLEEP(3); '
one = lambda q: m.run(q)[0].strip()
def do(name, q): e = m.run(U + q + ' COMMIT;')[1]; say(name, not e, e)
def both(a, b):
    def late(): time.sleep(1); return m.run(U + b + ' COMMIT;')
    with ThreadPoolExecutor(2) as ex: x = ex.submit(lambda: m.run(U + a + W + ' COMMIT;')); y = ex.submit(late); return x.result(), y.result()
LQ, PD, RM, RR, EV, SD = 'CLM_INQUIRY_LEGAL_REQUEST', 'CLM_POLICY_DOCUMENT', 'PRM_REVIEW_MODERATION', 'PRM_REVIEW_REPORT', 'CLM_INQUIRY_EVALUATION', 'PRM_SEARCH_DICTIONARY'
def rep(member, at, admin=7): return (f"INSERT INTO {RR} (REVIEW_ID, REPORTER_MEMBER_ID, REPORTED_EDIT_CNT, REPORT_REASON_CD, REPORT_TARGET_CD, REPORT_RESULT_CD, SALES_CHANNEL_CD, REPORTED_REPLY_WRITTEN_AT, REPORTED_REPLY_WRITER_ADMIN_USER_ID, CREATED_BY_TYPE_CD, CREATED_BY) "
    f"VALUES (1, {member}, 1, 'ABUSIVE', 'SELLER_REPLY', 'PENDING', 'APP', '{at}', {admin}, 'MEMBER', '{member}'); ")
# 신고를 넣고, 지금 답글과 같은 신고만 세어 다섯이면 숨긴다. 앞의 리뷰 행 잠금이 줄을 세운다
def hide(target='SELLER_REPLY'): return (f"INSERT INTO {RM} (REVIEW_ID, MODERATION_TARGET_CD, MODERATION_SN, MODERATION_TRIGGER_CD, HIDDEN_REASON_CD, HIDDEN_AT, REPORT_CNT, MODERATION_STATUS_CD, CREATED_BY_TYPE_CD, CREATED_BY) "
    f"SELECT 1, '{target}', (SELECT COALESCE(MAX(MODERATION_SN), 0) + 1 FROM {RM} x WHERE x.REVIEW_ID = 1), 'REPORT_ACCUMULATED', 'REPORT_ACCUMULATED', NOW(6), 5, 'ACTIVE', 'SYSTEM', 'app' FROM PRM_REVIEW v WHERE v.REVIEW_ID = 1 "
    f"AND (SELECT COUNT(*) FROM {RR} r WHERE r.REVIEW_ID = 1 AND r.REPORT_TARGET_CD = 'SELLER_REPLY' AND r.REPORT_RESULT_CD = 'PENDING' AND r.REPORTED_REPLY_WRITTEN_AT = COALESCE(v.SELLER_REPLY_UPDATED_AT, v.SELLER_REPLIED_AT)) >= 5 "
    f"AND NOT EXISTS (SELECT 1 FROM {RM} y WHERE y.REVIEW_ID = 1 AND y.MODERATION_TARGET_CD = '{target}' AND y.MODERATION_STATUS_CD = 'ACTIVE'); ")
LOCK = 'SELECT REVIEW_ID FROM PRM_REVIEW WHERE REVIEW_ID = 1 FOR UPDATE; '; A1, A2 = '2026-11-18 10:00:00.000000', '2026-11-19 10:00:00.000000'
HID = f"SELECT COUNT(*) FROM {RM} WHERE REVIEW_ID = 1 AND MODERATION_TARGET_CD = 'SELLER_REPLY' AND MODERATION_STATUS_CD = 'ACTIVE';"
reset = lambda n: do(f'답글 하나와 신고 {n}개', f"DELETE FROM {RM} WHERE REVIEW_ID = 1 AND MODERATION_TARGET_CD = 'SELLER_REPLY'; DELETE FROM {RR} WHERE REVIEW_ID = 1; UPDATE PRM_REVIEW SET SELLER_REPLY_CN = '감사합니다', SELLER_REPLIED_AT = '{A1}', "
    f"SELLER_REPLY_UPDATED_AT = NULL, SELLER_REPLIED_BY_ADMIN_USER_ID = 7 WHERE REVIEW_ID = 1; " + ''.join(rep(9000 + i, A1) for i in range(1, n + 1)))
try:
    er = [(os.path.basename(f), x) for f in VN.vfiles() for x in m.run(open(f, encoding='utf-8').read())[1][:2]]; say('V 파일 전부 오류 0', not er, er)
    sql, n, _w, _m, _l = VN.rows_sql(TS.migration_columns(VN.MIG)); e = m.run(sql, force=True)[1]; say(f'테스트 데이터 {n}행 오류 0', not e, e[:3])
    cols = one("SELECT GROUP_CONCAT(COLUMN_NAME) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'MBR_MEMBER' AND EXTRA NOT LIKE '%GENERATED%';").split(','); ov = {'CI_HASH': "UNHEX(SHA2(UUID(), 256))", 'ANALYTICS_IDENTIFIER_VAL': 'UUID()'}
    e = m.run('SET NAMES utf8mb4; ' + ''.join(f"INSERT INTO MBR_MEMBER ({', '.join(cols)}) SELECT {', '.join({'MEMBER_ID': str(9000 + i), 'MEMBER_NO': f"'M99999{90000 + i}'"}.get(c) or ov.get(c, c) for c in cols)} FROM MBR_MEMBER WHERE MEMBER_ID = 3; " for i in range(1, 8)))[1]; say('신고할 회원 7명', not e, e)
    print('— 통과해야 하는 것: 고객센터')
    say('권리침해는 본인 확인 없이 임시조치', one(f"SELECT CONCAT(RIGHTS_ACTION_CD, IDENTITY_VERIFIED_AT IS NULL) FROM {LQ} WHERE INQUIRY_ID = 6;") == 'TEMP_MEASURE1')
    do('개인정보 요구를 본인 확인 없이 거절', f"UPDATE {LQ} SET PRIVACY_RESULT_CD = 'REFUSED', RESULT_REASON_CN = '본인임을 확인하지 못함', RESULT_DECIDED_AT = '2026-11-25 10:00:00', PROCESSED_BY_ADMIN_USER_ID = 7 WHERE INQUIRY_ID = 7;")
    do('게시를 취소한 약관과 같은 버전을 다시', f"UPDATE {PD} SET PUBLICATION_CANCELED_AT = '2026-12-20 10:00:00' WHERE POLICY_DOCUMENT_ID = 11; INSERT INTO {PD} (DOCUMENT_KIND_CD, DOCUMENT_VER, DOCUMENT_BODY_CN, DOCUMENT_BODY_HASH, REVIEW_STATUS_CD, WRITTEN_BY_ADMIN_USER_ID, REQUIRED_NOTICE_DAY_CNT, EFFECTIVE_AT, CREATED_BY_TYPE_CD, CREATED_BY) "
       "SELECT DOCUMENT_KIND_CD, DOCUMENT_VER, '<p>fixed</p>', UNHEX(SHA2('fixed', 256)), 'DRAFT', 7, 30, EFFECTIVE_AT, 'ADMIN', '7' FROM " + PD + " WHERE POLICY_DOCUMENT_ID = 11;")
    do('회원도 신청인도 없는 문의는 DB가 막지 않음', 'DELETE FROM CLM_INQUIRY_APPLICANT WHERE INQUIRY_ID = 6;')
    q = one('SELECT GROUP_CONCAT(INQUIRY_ID) FROM CLM_INQUIRY i WHERE MEMBER_ID IS NULL AND NOT EXISTS (SELECT 1 FROM CLM_INQUIRY_APPLICANT a WHERE a.INQUIRY_ID = i.INQUIRY_ID);'); say('매일 검증의 조회가 그 문의만 찾음', q == '6', q)
    print('— 통과해야 하는 것: 콘텐츠, 사전, 평가')
    do('빈 작성 상태를 저장', "INSERT INTO PRM_DISPLAY_CONTENT (CONTENT_NO, CONTENT_TYPE_CD, CONTENT_TITLE_NM, BODY_BLOCK_JSON, DISPLAY_STATUS_CD, STATUS_CHANGED_AT, WRITTEN_BY_ADMIN_USER_ID, CREATED_BY_TYPE_CD, CREATED_BY) VALUES ('CNT2612-0099', 'LOOKBOOK', '겨울 룩북', '[]', 'DRAFT', NOW(6), 7, 'ADMIN', '7');")
    do('만족도의 의견만 비움', f"UPDATE {EV} SET SATISFACTION_COMMENT_CN = NULL WHERE INQUIRY_ID = 1;")
    C = 'DICTIONARY_TYPE_CD, KEYWORD_VAL, NORMALIZED_KEYWORD_VAL, BLOCKED_REASON_CD, MATCH_METHOD_CD, REVIEW_APPLIED_YN, QNA_APPLIED_YN, REGISTRATION_REASON_CN, REGISTERED_BY_ADMIN_USER_ID, IMPACT_CHECKED_AT, IMPACT_CHECKED_CNT, IMPACT_MATCHED_CNT, CREATED_BY_TYPE_CD, CREATED_BY'
    new = lambda i, st='REVIEW_REQUESTED': f"INSERT INTO {SD} (SEARCH_DICTIONARY_ID, DICTIONARY_STATUS_CD, STATUS_CHANGED_AT, PREVIOUS_SEARCH_DICTIONARY_ID, {C}) SELECT {i}, '{st}', NOW(6), 3, {C} FROM {SD} WHERE SEARCH_DICTIONARY_ID = 3; "
    end = lambda i: f"UPDATE {SD} SET DICTIONARY_STATUS_CD = 'ENDED', STATUS_CHANGED_AT = NOW(6) WHERE SEARCH_DICTIONARY_ID = {i} AND DICTIONARY_STATUS_CD = 'ACTIVE'; "
    ok = lambda i, st='REVIEW_REQUESTED': f"UPDATE {SD} SET DICTIONARY_STATUS_CD = 'ACTIVE', STATUS_CHANGED_AT = NOW(6), REVIEWED_BY_ADMIN_USER_ID = 9, REVIEWED_AT = COALESCE(REVIEWED_AT, NOW(6)) WHERE SEARCH_DICTIONARY_ID = {i} AND DICTIONARY_STATUS_CD = '{st}'; SELECT ROW_COUNT(); "
    act = lambda: one(f"SELECT GROUP_CONCAT(SEARCH_DICTIONARY_ID) FROM {SD} WHERE NORMALIZED_KEYWORD_VAL = '카톡문의주세요' AND DICTIONARY_STATUS_CD = 'ACTIVE';")
    do('쓰는 중인 금칙어의 새 행이 승인을 기다림', new(50)); say('그동안 앞 행이 그대로 쓰임', act() == '3', act())
    do('승인하며 앞 행을 끝냄', end(3) + ok(50)); say('새 행만 쓰임', act() == '50', act())
    do('되돌리기: 지금 행을 끝내고 앞 행을 다시', end(50) + ok(3, 'ENDED')); say('앞 행이 쓰임', act() == '3', act())
    do('그만 쓴 뒤 같은 말을 다시 넣음', end(3) + new(51)); do('승인', ok(51)); say('다시 넣은 행이 쓰임', act() == '51', act())
    print('— 통과해야 하는 것: 답글'); reset(1)
    do('처리 전인 답글 신고', 'DO 0;'); do('답글을 고친 뒤 같은 회원이 다시 신고', f"UPDATE PRM_REVIEW SET SELLER_REPLY_UPDATED_AT = '{A2}' WHERE REVIEW_ID = 1; " + rep(9001, A2))
    do('상품평 전체와 답글이 함께 숨겨짐', ''.join(f"INSERT INTO {RM} (REVIEW_ID, MODERATION_TARGET_CD, MODERATION_SN, MODERATION_TRIGGER_CD, HIDDEN_REASON_CD, HIDDEN_AT, HIDDEN_BY_ADMIN_USER_ID, REPORT_CNT, MODERATION_STATUS_CD, CREATED_BY_TYPE_CD, CREATED_BY) VALUES (1, '{t}', {n_}, 'ADMIN', 'ABUSIVE', NOW(6), 9, 0, 'ACTIVE', 'ADMIN', '9'); " for t, n_ in (('REVIEW', 90), ('SELLER_REPLY', 91))))
    do('비움', f"DELETE FROM {RM} WHERE REVIEW_ID = 1 AND MODERATION_SN >= 90;")
    print('— 동시에'); reset(4)
    r = both(LOCK + rep(9005, A1) + hide(), LOCK + rep(9006, A1) + hide()); say('다섯째와 여섯째 신고가 함께 → 숨김은 하나', one(HID) == '1' and not r[0][1] and not r[1][1], (one(HID), r))
    reset(4); r = both(LOCK + f"UPDATE PRM_REVIEW SET SELLER_REPLY_CN = '고친 답', SELLER_REPLY_UPDATED_AT = '{A2}' WHERE REVIEW_ID = 1; ", LOCK + rep(9005, A1) + hide()); say('답글을 고치는 중에 옛 답글의 다섯째 신고 → 새 답글은 숨지 않음', one(HID) == '0' and not r[0][1] and not r[1][1], (one(HID), r))
    reset(5); r = both(hide(), hide()); say('잠그지 않고 함께 숨기면 → 유일 키가 하나만 남김', one(HID) == '1', (one(HID), r))
    s = lambda v: f"UPDATE {EV} SET SATISFACTION_SCORE_VAL = {v}, SATISFACTION_SUBMITTED_AT = '2026-11-20 09:00:00' WHERE INQUIRY_ID = 3 AND SATISFACTION_SCORE_VAL IS NULL; SELECT ROW_COUNT(); "
    r = both(s(5), s(1)); say('만족도를 두 창에서 함께 → 하나만', one(f'SELECT SATISFACTION_SCORE_VAL FROM {EV} WHERE INQUIRY_ID = 3;') == '5' and r[1][0].strip() == '0', r)
    a = f"UPDATE {EV} SET ABUSE_INQUIRY_MESSAGE_ID = NULL, ABUSE_REASON_CD = NULL, ABUSE_DETAIL_CN = NULL, ABUSE_MARKED_BY_ADMIN_USER_ID = NULL, ABUSE_MARKED_AT = NULL WHERE INQUIRY_ID = 2 AND ABUSE_MARKED_AT = '2026-11-18 16:20:00'; SELECT ROW_COUNT(); "
    r = both(a, f"UPDATE {EV} SET ABUSE_REASON_CD = 'INSULT', ABUSE_MARKED_AT = '2026-11-18 16:30:00' WHERE INQUIRY_ID = 2 AND ABUSE_MARKED_AT = '2026-11-18 16:20:00'; SELECT ROW_COUNT(); "); say('악성 표시를 거두는 것과 고치는 것이 함께 → 뒤의 것은 0행(서버는 409)', r[1][0].strip() == '0' and not r[1][1], r)
    m.run(f"DELETE FROM {SD} WHERE SEARCH_DICTIONARY_ID >= 50;"); LK = f"SELECT SEARCH_DICTIONARY_ID FROM {SD} WHERE NORMALIZED_KEYWORD_VAL = '카톡문의주세요' ORDER BY SEARCH_DICTIONARY_ID FOR UPDATE; "
    do('승인 대기 행 하나 (같은 말의 대기는 하나뿐)', new(60)); e = m.run(new(61))[1]; say('같은 말의 두 번째 대기는 거절', '1062' in str(e), e)
    r = both(LK + end(3) + ok(60), LK + end(3) + ok(60)); say('두 사람이 함께 승인 → 하나만', act() == '60' and r[1][0].strip().split('\n')[-1] == '0', (act(), r))
    r = both(LK + end(60), LK + ok(60)); say('그만 쓰기와 승인이 함께 → 뒤의 것은 0행(서버는 409)', act() in ('', 'NULL') and r[1][0].strip().split('\n')[-1] == '0', (act(), r))
    m.run(U + f"DELETE FROM {RM} WHERE REVIEW_ID = 1; DELETE FROM {RR} WHERE REVIEW_ID = 1; " + rep(9001, A1) + 'COMMIT;')
    r = both(f"UPDATE {RR} SET REPORT_RESULT_CD = 'CANCELED', PROCESSED_AT = NOW(6) WHERE REVIEW_ID = 1 AND REPORT_RESULT_CD = 'PENDING'; SELECT ROW_COUNT(); ", f"UPDATE {RR} SET REPORT_RESULT_CD = 'DISMISSED', PROCESSED_AT = NOW(6), PROCESSED_BY_ADMIN_USER_ID = 9, PROCESS_COMMENT_CN = '문제 없음' WHERE REVIEW_ID = 1 AND REPORT_RESULT_CD = 'PENDING'; SELECT ROW_COUNT(); ")
    say('신고 취소와 담당자 처리가 함께 → 하나만', one(f'SELECT REPORT_RESULT_CD FROM {RR} WHERE REVIEW_ID = 1;') == 'CANCELED' and r[1][0].strip() == '0', r)
    print('— 메인과 메뉴'); DP, DC = 'PRM_DISPLAY_PAGE', 'PRM_DISPLAY_CATEGORY'
    x = one(f"SELECT CONCAT((SELECT COUNT(*) FROM {DC} WHERE CREATED_BY = 'FLYWAY:V292'), '/', (SELECT COUNT(*) FROM PRM_DISPLAY_RULE WHERE CREATED_BY = 'FLYWAY:V292'), '/', (SELECT COUNT(*) FROM PRD_CATEGORY WHERE CREATED_BY = 'FLYWAY'));"); say('관리 분류 88개가 메뉴 88개와 조건 88개로', x == '88/88/88', x)
    np = lambda v, st, at: f"INSERT INTO {DP} (PAGE_TYPE_CD, PAGE_VER, PAGE_NM, CHANGE_REASON_CN, DISPLAY_START_AT, DISPLAY_STATUS_CD, STATUS_CHANGED_AT, WRITTEN_BY_ADMIN_USER_ID, REVOCATION_REASON_CN, APPROVED_BY_ADMIN_USER_ID, APPROVED_AT, CREATED_BY_TYPE_CD, CREATED_BY) SELECT 'HOME', {v}, 'x', 'x', '{at}', '{st}', NOW(6), 7, IF('{st}' = 'REVOKED', 'x', NULL), IF('{st}' = 'SCHEDULED', 9, NULL), IF('{st}' = 'SCHEDULED', NOW(6), NULL), 'ADMIN', '7' FROM DUAL; "
    do('작성 중인 두 판이 같은 시각', np(11, 'DRAFT', '2027-02-01') + np(12, 'DRAFT', '2027-02-01')); do('철회한 판과 같은 시각의 새 판', np(13, 'REVOKED', '2027-03-01') + np(14, 'SCHEDULED', '2027-03-01')); do('끝이 없는 두 판이 다른 시각에 시작', np(15, 'SCHEDULED', '2027-04-01') + np(16, 'SCHEDULED', '2027-05-01'))
    ap = lambda v: f"UPDATE {DP} SET DISPLAY_STATUS_CD = 'SCHEDULED', APPROVED_BY_ADMIN_USER_ID = 9, APPROVED_AT = NOW(6) WHERE PAGE_TYPE_CD = 'HOME' AND PAGE_VER = {v}; "
    r = both(ap(11), ap(12)); n = one(f"SELECT COUNT(*) FROM {DP} WHERE APPROVED_START_AT = '2027-02-01';"); say('같은 시각의 두 판을 함께 승인 → 하나만', n == '1' and '1062' in str(r[1][1]), (n, r))
    print('— 사진 외부 게시'); MU = 'PRD_STYLE_MEDIA_USAGE'
    wd = f"UPDATE {MU} SET USAGE_STATUS_CD = 'CANCELED' WHERE REVIEW_MEDIA_ID = 1 AND USAGE_STATUS_CD = 'PLANNED'; UPDATE {MU} SET USAGE_STATUS_CD = 'TAKEDOWN_REQUESTED', TAKEDOWN_REQUESTED_AT = '2026-12-29 10:00:00', TAKEDOWN_REASON_CD = 'RIGHTS_WITHDRAWN', RIGHTS_END_AT = '2026-12-29 10:00:00' WHERE REVIEW_MEDIA_ID = 1 AND USAGE_STATUS_CD = 'POSTED'; "
    r = both(f"UPDATE {MU} SET USAGE_STATUS_CD = 'POSTED', POSTED_AT = '2026-12-28 10:00:00' WHERE STYLE_MEDIA_USAGE_ID = 5 AND USAGE_STATUS_CD = 'PLANNED'; ", wd); x = one(f'SELECT USAGE_STATUS_CD FROM {MU} WHERE STYLE_MEDIA_USAGE_ID = 5;'); say('올리는 중에 동의를 거둠 → 내림 요청으로', x == 'TAKEDOWN_REQUESTED' and not r[1][1], (x, r))
finally: subprocess.run(['docker', 'rm', '-f', '-v', V.NAME], capture_output=True)
print('실패', fail); sys.exit(1 if fail else 0)
