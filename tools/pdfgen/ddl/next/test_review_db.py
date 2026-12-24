"""상품평 V90~V94를 실제 MySQL에서 확인한다 (Docker 차례 안에서, 약 1분). 17번 세션
① 집계가 게시와 신고 누적 숨김만 세는지, 재출시 묶음을 합치는지, 고친 것이 없으면 행을 바꾸지 않는지
② 여러 문장으로 된 정상 흐름(숨김, 이의 인정 뒤 재게시, 권리침해가 풀리며 다음 회차, 탈퇴, 작성자 삭제)이 제약에 걸리지 않는지
사용: python3 tools/pdfgen/ddl/next/test_review_db.py"""
import os, subprocess, sys
HERE = os.path.dirname(os.path.abspath(__file__)); sys.path.insert(0, os.path.dirname(HERE))
import testdata_sql as TS, verify as V, verify_next as VN
fail = 0
def say(n, ok, more=''):
    global fail; fail += not ok; print('○' if ok else '×', n, '' if ok else f'→ {str(more)[:500]}', flush=True)
RUN = "CALL PRM_REVIEW_AGGREGATE_RUN('MANUAL', 1, NULL, NULL);"
GET = "SELECT CONCAT_WS('/', REVIEW_CNT, IFNULL(REVIEW_AVERAGE_RATING_VAL, '-'), SIZE_FEEDBACK_SMALL_CNT, SIZE_FEEDBACK_TRUE_TO_SIZE_CNT, SIZE_FEEDBACK_LARGE_CNT) FROM PRD_STYLE_SALE_DETAIL WHERE STYLE_ID = {};"
HIDE = ("INSERT INTO PRM_REVIEW_MODERATION (REVIEW_MODERATION_ID, REVIEW_ID, MODERATION_SN, MODERATION_TRIGGER_CD, HIDDEN_REASON_CD, HIDDEN_AT, HIDDEN_BY_ADMIN_USER_ID, REPORT_CNT, CREATED_BY_TYPE_CD, CREATED_BY{c}) VALUES ({i}, 1, {i}, '{t}', '{r}', NOW(6), {a}, {n}, 'SYSTEM', 'TEST'{v});"
        "UPDATE PRM_REVIEW SET REVIEW_STATUS_CD = 'HIDDEN', CURRENT_REVIEW_MODERATION_ID = {i}, STATUS_CHANGED_AT = NOW(6), AGGREGATE_CHANGED_AT = NOW(6) WHERE REVIEW_ID = 1;")
hide = lambda i, t, r, a='NULL', n=0, c='', v='': HIDE.format(i=i, t=t, r=r, a=a, n=n, c=c, v=v)
SHOW = "UPDATE PRM_REVIEW SET REVIEW_STATUS_CD = 'PUBLISHED', CURRENT_REVIEW_MODERATION_ID = NULL, STATUS_CHANGED_AT = NOW(6), AGGREGATE_CHANGED_AT = NOW(6) WHERE REVIEW_ID = 1;"
CLOSE = "UPDATE PRM_REVIEW_MODERATION SET MODERATION_STATUS_CD = 'REPUBLISHED', CLOSED_AT = NOW(6){} WHERE REVIEW_MODERATION_ID = {};"
m = V.start()
try:
    m.run('SET GLOBAL event_scheduler = ON;', db=None)   # 켠 채로 넣어, 만든 순간 도는 이벤트가 있으면 찾는다
    er = [(os.path.basename(f), x) for f in VN.vfiles() for x in m.run(open(f, encoding='utf-8').read())[1][:2]]; say('V 파일 전부 오류 0', not er, er)
    o = m.run('DO SLEEP(3); SELECT COUNT(*) FROM SYS_BATCH_RUN;')[0].strip(); say('파일을 넣은 직후 저절로 돈 작업이 없음', o == '0', o); m.run('SET GLOBAL event_scheduler = OFF;', db=None)
    sql, n, _w, _m, _l = VN.rows_sql(TS.migration_columns(VN.MIG)); e = m.run(sql, force=True)[1]; say(f'테스트 데이터 {n}행 오류 0', not e, e[:3])
    def step(name, q, want, style=1):   # 커밋하면서 이어 간다
        e1 = m.run('SET NAMES utf8mb4;START TRANSACTION;' + q + 'COMMIT;')[1] if q else []; e2 = m.run(RUN)[1]; o = m.run(GET.format(style))[0].strip()
        say(f'{name}: {o}', not e1 and not e2 and o == want, (e1, e2, f'기대 {want}'))
    step('처음 집계, 게시 1건', '', '1/5.0/0/1/0'); step('반품으로 숨긴 것은 세지 않음', '', '0/-/0/0/0', 2)
    q = "SELECT UPDATED_AT FROM PRD_STYLE_SALE_DETAIL WHERE STYLE_ID = 1;"; a = m.run(q)[0]; m.run(RUN); say('바뀐 것이 없으면 상품 행을 고치지 않음', a == m.run(q)[0])
    step('신고 누적으로 자동 숨긴 것은 계속 셈 (PM-133 A)', hide(3, 'REPORT_ACCUMULATED', 'REPORT_ACCUMULATED', n=5), '1/5.0/0/1/0')
    OBJ = ", OBJECTION_AT = NOW(6), OBJECTION_RESULT_CD = 'ACCEPTED', OBJECTION_PROCESSED_AT = NOW(6), OBJECTION_PROCESSED_BY_ADMIN_USER_ID = 9"
    step('이의를 인정해 재게시', CLOSE.format(OBJ, 3) + SHOW, '1/5.0/0/1/0')
    step('관리자가 숨기면 빠짐', hide(4, 'ADMIN', 'ABUSIVE', 7), '0/-/0/0/0')
    step('재게시', CLOSE.format('', 4) + SHOW, '1/5.0/0/1/0')
    step('권리침해 임시조치', hide(5, 'RIGHTS_REQUEST', 'RIGHTS_INFRINGEMENT_TEMP', 7, c=', HIDDEN_REASON_CN, RIGHTS_REQUEST_RECEIVED_AT, TEMP_MEASURE_END_AT', v=", '전화 요청', NOW(6) - INTERVAL 1 HOUR, NOW(6) + INTERVAL 30 DAY - INTERVAL 1 MINUTE"), '0/-/0/0/0')
    step('가림이 풀리며 같은 트랜잭션에서 신고 누적 회차를 엶', CLOSE.format('', 5) + hide(6, 'REPORT_ACCUMULATED', 'REPORT_ACCUMULATED', n=5), '1/5.0/0/1/0')
    step('재출시 상품도 묶음의 값을 받음', 'UPDATE PRD_STYLE SET ORIGINAL_STYLE_ID = 1 WHERE STYLE_ID = 4; UPDATE PRM_REVIEW SET AGGREGATE_CHANGED_AT = NOW(6) WHERE REVIEW_ID = 1;', '1/5.0/0/1/0', 4)
    e = m.run("SET NAMES utf8mb4; START TRANSACTION; UPDATE PRM_REVIEW SET MEMBER_ID = NULL, WRITER_DEIDENTIFIED_AT = CURDATE(), CREATED_BY = 'WITHDRAWN', UPDATED_BY = 'WITHDRAWN' WHERE REVIEW_ID = 1; COMMIT;")[1]; say('탈퇴 비식별화', not e, e)
    step('작성자 삭제', "UPDATE PRM_REVIEW_MODERATION SET MODERATION_STATUS_CD = 'CLOSED_BY_WRITER_DELETION', CLOSED_AT = NOW(6) WHERE REVIEW_MODERATION_ID = 6;"
         "UPDATE PRM_REVIEW SET REVIEW_STATUS_CD = 'DELETED_BY_WRITER', CURRENT_REVIEW_MODERATION_ID = NULL, STATUS_CHANGED_AT = NOW(6), CONTENT_PURGE_DUE_AT = NOW(6) + INTERVAL 30 DAY, AGGREGATE_CHANGED_AT = NOW(6) WHERE REVIEW_ID = 1;", '0/-/0/0/0')
    o = m.run("SELECT CONCAT(r.BATCH_RUN_STATUS_CD, ' ', COUNT(*)) FROM SYS_BATCH_RUN r JOIN SYS_BATCH_JOB j ON j.BATCH_JOB_ID = r.BATCH_JOB_ID WHERE j.JOB_CD = 'PRM_REVIEW_AGGREGATE' GROUP BY r.BATCH_RUN_STATUS_CD;")[0].split('\n'); say(f'실행 기록이 모두 성공: {[x for x in o if x]}', [x.split()[0] for x in o if x] == ['SUCCEEDED'], o)
finally: subprocess.run(['docker', 'rm', '-f', '-v', V.NAME], capture_output=True)
print('실패', fail); sys.exit(1 if fail else 0)
