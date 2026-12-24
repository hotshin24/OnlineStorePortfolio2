# AI 기록 보관 정리(V31, V33 SYS_AI_RETENTION_PURGE_RUN) 시험. verify.py의 임시 컨테이너 하나에 저장소의 V 파일을 모두(손으로 쓴 파일 포함) 번호 순서로 넣고 실제 DB 이벤트로 돌린다.
# 확인: 경계 날짜, 끝나지 않은 실행, 삭제 순서, 500건 넘는 묶음, 잠긴 행 건너뛰기와 재실행, 지우는 동안 들어온 질문, 정책값이 잘못됐을 때 아무것도 지우지 않음.
#       [5] 30일 뒤 남은 행에서 회원 번호·주문번호·요청 키를 값으로 찾아 0건인지(고객·관리자·탈퇴 회원), 시각이 날짜로 줄었는지, 비용 합계가 같은지. 날짜를 옮긴 시험이라 30일을 실제로 기다린 것은 아니다.
# 사용: python3 tools/pdfgen/ddl/test_ai_purge.py   (약 1~2분, 실패가 있으면 종료 코드 1)
import glob, html, json, os, re, subprocess, sys, time
HERE = os.path.dirname(os.path.abspath(__file__)); ROOT = os.path.dirname(os.path.dirname(os.path.dirname(HERE)))
sys.path.insert(0, HERE)
import verify as V
bad = 0
def ok(name, cond, got=''):
    global bad; bad += not cond; print(('○ ' if cond else '× ') + name + ('' if cond else f'  → {got}'), flush=True)
m = V.start()
def q(sql):
    o, e = m.run('SET NAMES utf8mb4;' + sql); assert not e, (sql[:200], e); return o.strip()
def one(sql): return int(q(sql))
def bg(sql): return subprocess.Popen(['docker', 'exec', '-i', '-e', f'MYSQL_PWD={m.pw}', V.NAME, 'mysql', '-uroot', '-N', '--force', '--default-character-set=utf8mb4', V.DB], stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=subprocess.PIPE), sql
def go(p): p[0].stdin.write(p[1].encode()); p[0].stdin.close(); return p[0]
B = "'SYSTEM','t'"; CUT = "CURDATE() - INTERVAL 12 MONTH"
def run_(i, conv, acc, end='ACCEPTED', parent=None, sn=0, enddt=None, st='SUCCEEDED'):
    done = st == 'SUCCEEDED'
    return (f"INSERT INTO SYS_AI_RUN (AI_RUN_ID,RUN_NO,AI_CONVERSATION_ID,AI_AGENT_VERSION_ID,PARENT_AI_RUN_ID,CHILD_SN,AI_USER_TYPE_CD,MEMBER_ID,REQUEST_KEY_VAL,REQUEST_CONTENT_HASH,HASH_KEY_VER,AI_RUN_STATUS_CD,ACCEPTED_AT,STARTED_AT,ENDED_AT,EXPIRES_AT,AI_BUDGET_TYPE_CD,QUESTION_ENC,ANSWER_ENC,PII_RETENTION_REASON_CD,PII_RETENTION_BASE_DT,PII_RETENTION_END_DT,CREATED_BY_TYPE_CD,CREATED_BY) "
            f"SELECT {i},'r{i}',{conv or 'NULL'},900,{parent or 'NULL'},{sn},'MEMBER',1,{'NULL' if parent else repr('k'+str(i))},REPEAT('a',32),'1','{st}',a,a,{'a' if done else 'NULL'},a,'CUSTOMER','q','ans','AI_CONTENT',DATE(a),{enddt or 'DATE(a) + INTERVAL 30 DAY'},{B} FROM (SELECT {acc} a) z;")
def conv_(i, at): return f"INSERT INTO SYS_AI_CONVERSATION (AI_CONVERSATION_ID,CONVERSATION_NO,AI_USER_TYPE_CD,MEMBER_ID,AI_AGENT_CD,SALES_CHANNEL_CD,START_SCREEN_FUNCTION_CD,STARTED_AT,LAST_QUESTION_AT,EXPIRES_AT,CREATED_BY_TYPE_CD,CREATED_BY) SELECT {i},'c{i}','MEMBER',1,'SIZE_HELPER','PC','S',a,a,a,{B} FROM (SELECT {at} a) z;"
def calls_(r, k): return (f"INSERT INTO SYS_AI_MODEL_CALL (AI_MODEL_CALL_ID,AI_RUN_ID,CALL_SN,MODEL_TURN_SN,ATTEMPT_SN,RETRY_OF_AI_MODEL_CALL_ID,REQUESTED_AT,INPUT_TOKEN_CNT,OUTPUT_TOKEN_CNT,COST_AMT,CREATED_BY_TYPE_CD,CREATED_BY) VALUES ({k},{r},1,1,1,NULL,NOW(6),1,1,0,{B}),({k+1},{r},2,1,2,{k},NOW(6),1,1,0,{B});"
                         f"INSERT INTO SYS_AI_TOOL_CALL (AI_RUN_ID,CALL_SN,AI_MODEL_CALL_ID,REPLY_CALL_SN,MODEL_CALL_REF_VAL,TOOL_CD,AI_EXECUTION_LEVEL_CD,STARTED_AT,CREATED_BY_TYPE_CD,CREATED_BY) VALUES ({r},3,{k+1},1,'t','closest_size','QUERY',NOW(6),{B});")
def clean():
    q("DELETE FROM SYS_AI_TOOL_CALL; DELETE FROM SYS_AI_MODEL_CALL WHERE RETRY_OF_AI_MODEL_CALL_ID IS NOT NULL; DELETE FROM SYS_AI_MODEL_CALL; DELETE FROM SYS_AI_RUN WHERE CHILD_SN>0; DELETE FROM SYS_AI_RUN; DELETE FROM SYS_AI_CONVERSATION; SET FOREIGN_KEY_CHECKS=0; DELETE r FROM SYS_BATCH_RUN r JOIN SYS_BATCH_JOB j USING (BATCH_JOB_ID) WHERE j.JOB_CD='SYS_AI_RETENTION_PURGE'; SET FOREIGN_KEY_CHECKS=1;")
N = 0
def event(args="'SCHEDULED', NULL, CURDATE(), NULL", wait=True):
    """진짜 DB 이벤트로 한 번 돌리고 마지막 실행 행을 돌려준다"""
    global N; N += 1
    q(f"CREATE EVENT EV_T{N} ON SCHEDULE AT CURRENT_TIMESTAMP DO CALL SYS_AI_RETENTION_PURGE_RUN({args});")
    if wait: return result()
def result():
    for _ in range(240):
        o = q("SELECT CONCAT_WS('|',BATCH_RUN_ID,BATCH_RUN_STATUS_CD,TARGET_CNT,SUCCESS_CNT,FAILURE_CNT,SKIP_CNT,COALESCE(RESULT_SUMMARY_JSON,'{}'),COALESCE(ERROR_SUMMARY_CN,'')) FROM SYS_BATCH_RUN r JOIN SYS_BATCH_JOB j USING (BATCH_JOB_ID) WHERE j.JOB_CD='SYS_AI_RETENTION_PURGE' ORDER BY BATCH_RUN_ID DESC LIMIT 1;")
        if o and '|RUNNING|' not in o:
            a = o.split('|', 6); js, _, er = a[6].rpartition('|')
            return dict(id=int(a[0]), st=a[1], t=int(a[2]), s=int(a[3]), f=int(a[4]), k=int(a[5]), j=json.loads(js), e=er)
        time.sleep(.25)
    raise SystemExit('이벤트가 끝나지 않음')
try:
    err = []
    for f in sorted((f for f in glob.glob(os.path.join(ROOT, 'db/migration/V*.sql')) if not os.path.basename(f).startswith('._')), key=lambda f: int(re.search(r'V(\d+)__', f)[1])):
        e = m.run(open(f, encoding='utf-8').read())[1]; err += [(os.path.basename(f), x) for x in e[:2]]
    ok('V 파일 전부(손으로 쓴 파일 포함) 오류 0', not err, err)
    e = m.run(open(os.path.join(ROOT, 'backend/src/test/resources/db/testdata/afterMigrate.sql'), encoding='utf-8').read())[1]; ok('테스트 데이터 오류 0', not e, e[:2])
    ok('정기 이벤트: 매일 04:15', q("SELECT CONCAT(INTERVAL_VALUE,INTERVAL_FIELD,TIME(STARTS),STATUS) FROM information_schema.EVENTS WHERE EVENT_NAME='EV_SYS_AI_RETENTION_PURGE';") == '1DAY04:15:00ENABLED')
    q("INSERT INTO SYS_AI_AGENT_VERSION (AI_AGENT_VERSION_ID,AI_AGENT_CD,AGENT_VER,CHANGE_REASON_CN,INSTRUCTION_CN,MODEL_VENDOR_CD,MODEL_NM,TOOL_LIST_JSON,RESULT_SCHEMA_JSON,CONTENT_HASH,APPLICATION_VER,INPUT_TOKEN_UNIT_PRICE_AMT,OUTPUT_TOKEN_UNIT_PRICE_AMT,CACHE_READ_TOKEN_UNIT_PRICE_AMT,CACHE_WRITE_TOKEN_UNIT_PRICE_AMT,UNIT_PRICE_VERIFIED_DT,MODEL_CALL_LIMIT_CNT,TOOL_CALL_LIMIT_CNT,RUN_INPUT_TOKEN_LIMIT_CNT,RUN_OUTPUT_TOKEN_LIMIT_CNT,REQUEST_INPUT_TOKEN_LIMIT_CNT,REQUEST_OUTPUT_TOKEN_LIMIT_CNT,MODEL_CALL_TIMEOUT_SECOND_CNT,RUN_TIMEOUT_SECOND_CNT,RUN_COST_LIMIT_AMT,CREATED_BY_TYPE_CD,CREATED_BY) VALUES (900,'SIZE_HELPER',900,'x','x','FAKE','f','[]','{}',REPEAT('a',32),'x',0,0,0,0,'2026-12-24',8,12,120000,8000,99999,2000,60,120,0.02," + B + ");")
    print('\n[1] 경계 날짜, 삭제 순서, 끝나지 않은 실행')
    q(''.join([conv_(1, f'{CUT} - INTERVAL 1 DAY'), conv_(2, f'{CUT} - INTERVAL 1 DAY'), conv_(3, f'{CUT} - INTERVAL 1 DAY'), conv_(4, 'NOW(6)'), conv_(5, 'NOW(6)'),
       run_(1, 5, 'CURDATE() - INTERVAL 31 DAY'), run_(2, 5, 'CURDATE() - INTERVAL 30 DAY'), run_(3, 5, 'CURDATE() - INTERVAL 40 DAY', st='RUNNING'),
       run_(10, 1, f'{CUT} - INTERVAL 1 MICROSECOND'), run_(11, None, f'{CUT} + INTERVAL 1 HOUR', parent=10, sn=1), run_(12, None, f'{CUT} + INTERVAL 1 HOUR', parent=10, sn=2), calls_(10, 100), calls_(11, 110), calls_(12, 120),
       run_(20, 2, f'TIMESTAMP({CUT})'), calls_(20, 200), run_(21, 2, f'{CUT} - INTERVAL 5 DAY'),
       run_(30, None, f'{CUT} - INTERVAL 9 DAY'), run_(31, None, f'{CUT} - INTERVAL 9 DAY', parent=30, sn=1, st='RUNNING')]))
    r = event(); print('   ', r)
    has = lambda i: one(f'SELECT COUNT(*) FROM SYS_AI_RUN WHERE AI_RUN_ID={i};') == 1
    body = lambda i: one(f'SELECT QUESTION_ENC IS NOT NULL OR ANSWER_ENC IS NOT NULL OR REQUEST_CONTENT_HASH IS NOT NULL OR PII_PURGED_AT IS NULL FROM SYS_AI_RUN WHERE AI_RUN_ID={i};') == 1
    ok('성공으로 끝남', r['st'] == 'SUCCEEDED', r)
    ok('31일 된 본문은 비움', has(1) and not body(1)); ok('30일째 본문은 남김', body(2)); ok('멈춘 실행도 본문은 비우고 행은 남김', has(3) and not body(3))
    ok('1년 지난 실행과 자식 2건 삭제', not has(10) and not has(11) and not has(12)); ok('딸린 모델·도구 호출 삭제, 남은 실행의 호출은 그대로', q('SELECT GROUP_CONCAT(DISTINCT AI_RUN_ID) FROM SYS_AI_MODEL_CALL;') == '20' and q('SELECT GROUP_CONCAT(DISTINCT AI_RUN_ID) FROM SYS_AI_TOOL_CALL;') == '20')
    ok('딱 1년 된 실행은 남김', has(20)); ok('같은 대화의 더 오래된 실행만 삭제', not has(21))
    ok('자식이 끝나지 않은 실행은 남기고 건너뜀 1로 셈', has(30) and has(31) and r['j']['unfinishedRuns'] == 1 and r['k'] == 1, r)
    ok('빈 옛 대화 2개만 삭제', q('SELECT GROUP_CONCAT(AI_CONVERSATION_ID ORDER BY 1) FROM SYS_AI_CONVERSATION;') == '2,4,5', q('SELECT GROUP_CONCAT(AI_CONVERSATION_ID) FROM SYS_AI_CONVERSATION;'))
    ok('설정 버전은 그대로', one('SELECT COUNT(*) FROM SYS_AI_AGENT_VERSION;') == 1); ok('결과 숫자가 맞음', r['j']['deletedRuns'] == 4 and r['j']['deletedConversations'] == 2 and r['f'] == 0, r)
    r2 = event(); ok('같은 날 두 번째는 건너뜀', r2['st'] == 'SKIPPED', r2)

    print('\n[2] 1,300건, 지우는 동안 새 질문 300건')
    clean(); q("SET SESSION cte_max_recursion_depth=5000;" + "INSERT INTO SYS_AI_CONVERSATION (AI_CONVERSATION_ID,CONVERSATION_NO,AI_USER_TYPE_CD,MEMBER_ID,AI_AGENT_CD,SALES_CHANNEL_CD,START_SCREEN_FUNCTION_CD,STARTED_AT,LAST_QUESTION_AT,EXPIRES_AT,CREATED_BY_TYPE_CD,CREATED_BY) WITH RECURSIVE s AS (SELECT 1 n UNION ALL SELECT n+1 FROM s WHERE n<1300) SELECT 1000+n,CONCAT('b',n),'MEMBER',1,'SIZE_HELPER','PC','S',a,a,a," + B + f" FROM s, (SELECT {CUT} - INTERVAL 2 DAY a) z;"
      + "INSERT INTO SYS_AI_RUN (AI_RUN_ID,RUN_NO,AI_CONVERSATION_ID,AI_AGENT_VERSION_ID,AI_USER_TYPE_CD,MEMBER_ID,REQUEST_KEY_VAL,AI_RUN_STATUS_CD,ACCEPTED_AT,STARTED_AT,ENDED_AT,EXPIRES_AT,AI_BUDGET_TYPE_CD,QUESTION_ENC,PII_RETENTION_REASON_CD,PII_RETENTION_BASE_DT,PII_RETENTION_END_DT,CREATED_BY_TYPE_CD,CREATED_BY) SELECT AI_CONVERSATION_ID,CONCAT('b',AI_CONVERSATION_ID),AI_CONVERSATION_ID,900,'MEMBER',1,CONCAT('b',AI_CONVERSATION_ID),'SUCCEEDED',STARTED_AT,STARTED_AT,STARTED_AT,STARTED_AT,'CUSTOMER','q','AI_CONTENT',DATE(STARTED_AT),DATE(STARTED_AT)+INTERVAL 30 DAY," + B + " FROM SYS_AI_CONVERSATION WHERE AI_CONVERSATION_ID>1000;"
      + "INSERT INTO SYS_AI_MODEL_CALL (AI_RUN_ID,CALL_SN,MODEL_TURN_SN,REQUESTED_AT,INPUT_TOKEN_CNT,OUTPUT_TOKEN_CNT,COST_AMT,CREATED_BY_TYPE_CD,CREATED_BY) SELECT AI_RUN_ID,1,1,NOW(6),1,1,0," + B + " FROM SYS_AI_RUN WHERE AI_RUN_ID>1000;")
    w = go(bg('SET SESSION TRANSACTION ISOLATION LEVEL READ COMMITTED; SET SESSION innodb_lock_wait_timeout=5;' + conv_(9000, 'NOW(6)') + '\n'.join(run_(10000 + i, 9000, 'NOW(6)') + ('' if i % 20 else ' DO SLEEP(0.05);') for i in range(300))))
    r = event(); o, e = w.communicate(); print('   ', r)
    ok('1,300건 모두 비우고 지움', r['st'] == 'SUCCEEDED' and r['j']['purgedContents'] == 1300 and r['j']['deletedRuns'] == 1300 and r['j']['deletedConversations'] == 1300, r)
    ok('새 질문 300건이 오류 없이 모두 남고 본문도 그대로', one('SELECT COUNT(*) FROM SYS_AI_RUN WHERE AI_RUN_ID>=10000 AND QUESTION_ENC IS NOT NULL;') == 300 and b'ERROR' not in e, e[-300:])

    n = one(f"SELECT COUNT(*) FROM SYS_AI_RUN a JOIN SYS_BATCH_RUN b ON b.BATCH_RUN_ID={r['id']} WHERE a.AI_RUN_ID>=10000 AND a.CREATED_AT BETWEEN b.STARTED_AT AND b.ENDED_AT;")
    ok(f'새 질문이 실제로 지우는 도중에 들어옴 ({n}건)', n >= 10, n)
    print('\n[3] 잠긴 행, 지우려는 대화에 들어온 질문')
    clean(); q(''.join([conv_(i, f'{CUT} - INTERVAL 1 DAY') for i in (1, 2, 3)] + [run_(1, 1, f'{CUT} - INTERVAL 3 DAY'), run_(2, 2, f'{CUT} - INTERVAL 3 DAY'), run_(4, None, 'CURDATE() - INTERVAL 50 DAY'), calls_(2, 20)]))
    # 다른 작업이 실행 4의 행을 잡고 있고, 빈 대화 3에는 아직 커밋하지 않은 새 질문이 있다
    h = go(bg('SET SESSION TRANSACTION ISOLATION LEVEL READ COMMITTED; START TRANSACTION; SELECT 1 FROM SYS_AI_RUN WHERE AI_RUN_ID=4 FOR UPDATE;' + 'UPDATE SYS_AI_CONVERSATION SET LAST_QUESTION_AT=NOW(6) WHERE AI_CONVERSATION_ID=3;' + run_(50, 3, 'NOW(6)') + 'DO SLEEP(8); COMMIT;')); time.sleep(2)
    t = time.time(); r = event(); el = time.time() - t; print('   ', r, f'{el:.1f}초')
    ok('잠긴 행을 기다리지 않음', el < 5, el); ok('나머지는 지우고 일부 실패로 알림', r['st'] == 'PARTIALLY_FAILED' and r['j']['deletedRuns'] == 2 and '잠겨' in r['e'], r)
    o, e = h.communicate(); ok('들어오던 질문과 그 대화가 남음', b'ERROR' not in e and has(50) and one('SELECT COUNT(*) FROM SYS_AI_CONVERSATION WHERE AI_CONVERSATION_ID=3;') == 1, e)
    r = event(f"'RERUN', 7, CURDATE(), {r['id']}"); print('   ', r); ok('재실행이 남은 본문을 비움', r['st'] == 'SUCCEEDED' and not body(4) and body(50), r)
    # 호출 행이 오래 잠겨 있으면 1단계(내용 비우기)와 2단계(지우기)가 각각 그 묶음을 되돌린다. 남은 것 3 = 비울 실행, 지울 실행, 회원이 남은 대화
    clean(); q(conv_(1, f'{CUT} - INTERVAL 1 DAY') + run_(1, 1, f'{CUT} - INTERVAL 3 DAY') + calls_(1, 10) + 'SET GLOBAL innodb_lock_wait_timeout=2;')
    h = go(bg('START TRANSACTION; SELECT 1 FROM SYS_AI_MODEL_CALL WHERE AI_MODEL_CALL_ID=10 FOR UPDATE; DO SLEEP(15); COMMIT;')); time.sleep(1)
    r = event(); h.communicate(); print('   ', r)
    ok('호출 행 잠금 대기: 묶음을 되돌려 반쪽 삭제가 없음', r['st'] == 'PARTIALLY_FAILED' and r['j']['lockTimeoutBatches'] == 2 and r['j']['remainingCnt'] == 3 and body(1) and has(1) and one('SELECT COUNT(*) FROM SYS_AI_TOOL_CALL;') == 1 and one('SELECT COUNT(*) FROM SYS_AI_MODEL_CALL;') == 2, r)

    print('\n[4] 정책값이 잘못되면 지우지 않음')
    clean(); q(run_(1, None, f'{CUT} - INTERVAL 3 DAY') + "UPDATE SYS_CODE SET ATTR1_VAL='0' WHERE CODE_GROUP_CD='AI_POLICY' AND CODE_CD='RUN_RETENTION_PERIOD';")
    r = event(); print('   ', r); ok('실패로 끝나고 실행과 본문이 그대로', r['st'] == 'FAILED' and has(1) and body(1), r)
    ok('앱 연결과 같은 격리 수준으로 바꿔 도는지: 프로시저 첫 문장', 'READ COMMITTED' in q("SELECT ROUTINE_DEFINITION FROM information_schema.ROUTINES WHERE ROUTINE_NAME='SYS_AI_RETENTION_PURGE_RUN';").split('SYS_BATCH_RUN_START')[0])
    q("UPDATE SYS_CODE SET ATTR1_VAL='12' WHERE CODE_GROUP_CD='AI_POLICY' AND CODE_CD='RUN_RETENTION_PERIOD';")

    print('\n[5] 30일 뒤 남은 행에서 사람을 찾을 수 없는지')
    clean(); MB, OR, KEY, VR, REF, RNO, CNO = 987654321, '20261101-QZX7K9', 'cust-key-55501', 'req-vendor-77123', 'toolu-88412', 'runno-91', 'talkno-92'
    AI = ['SYS_AI_CONVERSATION', 'SYS_AI_RUN', 'SYS_AI_MODEL_CALL', 'SYS_AI_TOOL_CALL']
    who = f"'MEMBER','{MB}'"
    def person(i, conv, days, tm, kind='MEMBER', parent=None, st='SUCCEEDED', gone=False):
        a = f"TIMESTAMP(CURDATE() - INTERVAL {days} DAY, '{tm}')"; m, by = (MB, who) if kind == 'MEMBER' else ('NULL', "'ADMIN','7'"); done = st == 'SUCCEEDED'
        if gone: m, by = 'NULL', "'MEMBER','WITHDRAWN'"
        body = ("NULL,NULL,NULL,NULL,'2026-11-20 00:00:00'" if gone else "'q','ans',REPEAT('a',32),'1',NULL")
        return (f"INSERT INTO SYS_AI_RUN (AI_RUN_ID,RUN_NO,AI_CONVERSATION_ID,AI_AGENT_VERSION_ID,PARENT_AI_RUN_ID,CHILD_SN,AI_USER_TYPE_CD,MEMBER_ID,ADMIN_USER_ID,REQUEST_KEY_VAL,TARGET_TABLE_NM,TARGET_ROW_ID,AI_RUN_STATUS_CD,ACCEPTED_AT,STARTED_AT,ENDED_AT,EXPIRES_AT,AI_BUDGET_TYPE_CD,ACTUAL_COST_AMT,QUESTION_ENC,ANSWER_ENC,REQUEST_CONTENT_HASH,HASH_KEY_VER,PII_PURGED_AT,PII_RETENTION_REASON_CD,PII_RETENTION_BASE_DT,PII_RETENTION_END_DT,CREATED_BY_TYPE_CD,CREATED_BY,CREATED_AT) "
                f"SELECT {i},'{RNO}-{i}',{conv or 'NULL'},900,{parent or 'NULL'},{1 if parent else 0},'{kind}',{m},{7 if kind == 'ADMIN' else 'NULL'},{'NULL' if parent else repr(f'{KEY}-{i}')},'ORD_ORDER',{MB},'{st}',a,a + INTERVAL 1 SECOND,{'a + INTERVAL 9 SECOND' if done else 'NULL'},a + INTERVAL 60 SECOND,'{'CUSTOMER' if kind == 'MEMBER' else 'ADMIN'}',0.0{i % 9 + 1},{body},'AI_CONTENT',DATE(a),DATE(a)+INTERVAL 30 DAY,{by},a FROM (SELECT {a} a) z;"
                f"INSERT INTO SYS_AI_MODEL_CALL (AI_MODEL_CALL_ID,AI_RUN_ID,CALL_SN,MODEL_TURN_SN,VENDOR_REQUEST_NO,REQUESTED_AT,INPUT_TOKEN_CNT,OUTPUT_TOKEN_CNT,COST_AMT,CREATED_BY_TYPE_CD,CREATED_BY,UPDATED_BY_TYPE_CD,UPDATED_BY) SELECT {i},{i},1,1,'{VR}',a + INTERVAL 2 SECOND,1,1,0,{by},{by} FROM (SELECT {a} a) z;"
                f"INSERT INTO SYS_AI_TOOL_CALL (AI_RUN_ID,CALL_SN,AI_MODEL_CALL_ID,REPLY_CALL_SN,MODEL_CALL_REF_VAL,TOOL_CD,AI_EXECUTION_LEVEL_CD,TOOL_CALL_STATUS_CD,PARAMETER_JSON,EVIDENCE_JSON,RESULT_CNT,STARTED_AT,ENDED_AT,CREATED_BY_TYPE_CD,CREATED_BY,UPDATED_BY_TYPE_CD,UPDATED_BY) SELECT {i},2,{i},1,'{REF}','order_lookup','QUERY','SUCCEEDED',JSON_OBJECT('orderNo','{OR}'),JSON_ARRAY(JSON_OBJECT('orderNo','{OR}')),1,a + INTERVAL 3 SECOND,a + INTERVAL 5 SECOND,{by},{by} FROM (SELECT {a} a) z;")
    def talk(i, days): return f"INSERT INTO SYS_AI_CONVERSATION (AI_CONVERSATION_ID,CONVERSATION_NO,AI_USER_TYPE_CD,MEMBER_ID,AI_AGENT_CD,SALES_CHANNEL_CD,START_SCREEN_FUNCTION_CD,START_TARGET_TABLE_NM,START_TARGET_ROW_ID,STARTED_AT,LAST_QUESTION_AT,EXPIRES_AT,CREATED_BY_TYPE_CD,CREATED_BY,UPDATED_BY_TYPE_CD,UPDATED_BY) SELECT {i},'{CNO}-{i}','MEMBER',{MB},'SIZE_HELPER','PC','S','ORD_ORDER',{MB},a,a,a,{who},{who} FROM (SELECT TIMESTAMP(CURDATE() - INTERVAL {days} DAY, '14:03:07.123456') a) z;"
    q('SET FOREIGN_KEY_CHECKS=0;' + talk(1, 31) + talk(2, 1) + talk(3, 40)
      + person(1, 1, 31, '23:59:59.999999') + person(2, None, 31, '23:59:59.999999', parent=1)     # 31일, 자식 실행도
      + person(3, None, 30, '00:00:00.000001') + person(4, None, 29, '23:59:59')                    # 30일째, 29일
      + person(5, 2, 33, '14:03:07.654321') + person(6, 2, 1, '14:03:07.123456')                    # 어제까지 이어진 대화의 옛 실행과 새 실행
      + person(7, None, 35, '10:10:10.5', kind='ADMIN') + person(8, None, 36, '11:11:11.25', gone=True)   # 관리자, 탈퇴한 회원(인자·근거가 남아 있음)
      + person(9, 3, 40, '09:09:09.9') + person(10, None, 34, '08:08:08', st='RUNNING')             # V31이 이미 본문만 비운 행, 끝나지 않은 실행
      + "UPDATE SYS_AI_RUN SET QUESTION_ENC=NULL,ANSWER_ENC=NULL,REQUEST_CONTENT_HASH=NULL,HASH_KEY_VER=NULL,PII_PURGED_AT=NOW(6) WHERE AI_RUN_ID=9;"
      + "UPDATE SYS_AI_TOOL_CALL SET QUERY_BASE_AT = CAST(DATE_FORMAT(STARTED_AT,'%Y-%m-%d %H:%i:%s') AS DATETIME(6)) WHERE CALL_SN % 2 = 1 OR AI_RUN_ID IN (1,5);")   # 앱은 초 단위로 잘라 넣는다 (5번이 찾음)
    qba = "SELECT GROUP_CONCAT(DISTINCT CONCAT_WS('/', AI_RUN_ID, DATE_FORMAT(QUERY_BASE_AT,'%Y-%m-%d')) ORDER BY 1) FROM SYS_AI_TOOL_CALL WHERE QUERY_BASE_AT IS NOT NULL AND AI_RUN_ID IN (1,2,5,8,9);"; b0 = q(qba)
    cost = lambda: q("SELECT GROUP_CONCAT(x ORDER BY x) FROM (SELECT CONCAT_WS('/',d,b,COUNT(*),SUM(c)) x FROM (SELECT DATE(ACCEPTED_AT) d, AI_BUDGET_TYPE_CD b, ACTUAL_COST_AMT c FROM SYS_AI_RUN) y GROUP BY d,b) z;")
    # 앱의 매일 검증 규칙(AI_CONTENT_OVERDUE)을 매퍼에서 그대로 꺼내 쓴다: 정리와 검증이 '남았다'를 같은 뜻으로 보는지
    xml = open(os.path.join(ROOT, 'backend/src/main/resources/mapper/ai/AiCheckMapper.xml'), encoding='utf-8').read()
    rule = html.unescape(re.search(r"rule == 'AI_CONTENT_OVERDUE'\">(.*?)</when>", xml, re.S)[1]).replace('#{today}', 'CURDATE()')
    overdue = lambda: set(q(f'SELECT GROUP_CONCAT(ID ORDER BY ID) FROM ({rule}) z;').split(','))
    o0 = overdue(); ok('정리 전에는 매일 검증이 지난 행을 찾음', {'5', '7', '8', '9', '10', 'C3'} <= o0 and not o0 & {'3', '4', '6', 'C2'}, o0)
    c0 = cost(); r = event(); print('   ', r)
    ok('정리한 뒤 매일 검증에 남는 것은 끝나지 않은 실행 하나뿐', overdue() == {'10'}, overdue())
    def dump(runs, convs=''):
        out = ''
        for t in AI:
            col = q(f"SELECT GROUP_CONCAT(CONCAT('COALESCE(CAST(`',COLUMN_NAME,'` AS CHAR),\\'\\')')) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='{t}';".replace("GROUP_CONCAT(", "/*+ SET_VAR(group_concat_max_len=100000) */ GROUP_CONCAT(", 1))
            ids = convs if t == 'SYS_AI_CONVERSATION' else runs
            if ids: out += q(f"SELECT CONCAT_WS('~',{col}) FROM {t} WHERE {'AI_CONVERSATION_ID' if t == 'SYS_AI_CONVERSATION' else 'AI_RUN_ID'} IN ({ids});") + '\n'
        return out
    d = dump('1,2,5,8,9', '1,3'); found = [v for v in (str(MB), OR, KEY, VR, REF, RNO, CNO, '14:03:07', '23:59:59', '09:09:09', '11:11:11') if v in d]
    ok('고객·탈퇴 회원의 31일 지난 행: 회원 번호, 주문번호, 요청 키, 업체 번호, 실행·대화 번호 글자, 시각이 값으로 하나도 없음', r['st'] == 'SUCCEEDED' and len(d) > 500 and not found, (found, r))
    keep = dump('3,4,6', '2'); ok('30일째, 29일, 어제 것은 그대로', keep.count(str(MB)) >= 20 and keep.count(OR) == 6 and one('SELECT COUNT(*) FROM SYS_AI_RUN WHERE AI_RUN_ID IN (3,4,6) AND MEMBER_ID IS NOT NULL AND QUESTION_ENC IS NOT NULL AND PII_PURGED_AT IS NULL;') == 3, keep[:600])
    d = dump('7'); ok('관리자 실행: 내용과 고객 주문번호는 없고 관리자 번호와 시각은 남음', OR not in d and q("SELECT CONCAT_WS('|',ADMIN_USER_ID,CREATED_BY,TIME(ACCEPTED_AT),QUESTION_ENC IS NULL) FROM SYS_AI_RUN WHERE AI_RUN_ID=7;") == '7|7|10:10:10.500000|1', d[:600])
    ok('자료 기준 일시: 날짜는 그대로이고 시각의 흔적이 없음', b0 and b0 == q(qba) and one("SELECT COUNT(*) FROM SYS_AI_TOOL_CALL WHERE AI_RUN_ID IN (1,2,5,8,9) AND QUERY_BASE_AT <> DATE(QUERY_BASE_AT);") == 0, (b0, q(qba)))
    ok('걸린 시간은 그대로', q("SELECT GROUP_CONCAT(CONCAT_WS('/',TIME_FORMAT(ACCEPTED_AT,'%H%i%s%f'),TIMESTAMPDIFF(MICROSECOND,ACCEPTED_AT,STARTED_AT),TIMESTAMPDIFF(MICROSECOND,STARTED_AT,ENDED_AT)) ORDER BY AI_RUN_ID) FROM SYS_AI_RUN WHERE AI_RUN_ID IN (1,5);") == '000000000000/1000000/8000000,000000000000/1000000/8000000')
    ok('날짜별 비용과 횟수가 정리 앞뒤로 같음', cost() == c0, (c0, cost()))
    ok('이어지는 대화의 옛 실행은 대화에서 떨어지고, 끝난 대화는 이어진 채 회원만 없음', q('SELECT GROUP_CONCAT(COALESCE(AI_CONVERSATION_ID,0) ORDER BY AI_RUN_ID) FROM SYS_AI_RUN WHERE AI_RUN_ID IN (1,5,6,9);') == '1,0,2,3')
    ok('끝나지 않은 실행은 내용만 비우고 주인은 남김', q('SELECT CONCAT_WS("|",MEMBER_ID,QUESTION_ENC IS NULL) FROM SYS_AI_RUN WHERE AI_RUN_ID=10;') == f'{MB}|1' and OR not in dump('10'))
    before = dump('1,2,5,7,8,9', '1,3'); r = event(f"'RERUN', 7, CURDATE(), {r['id']}"); ok('다시 돌려도 바뀌는 것이 없음', r['st'] == 'SUCCEEDED' and r['j']['purgedContents'] == 0 and r['j']['unlinkedConversations'] == 0 and dump('1,2,5,7,8,9', '1,3') == before, r)
    q("UPDATE SYS_AI_RUN SET AI_RUN_STATUS_CD='FAILED',FAILURE_REASON_CD='SERVER_STOPPED',ENDED_AT=EXPIRES_AT WHERE AI_RUN_ID=10;"); r = event(f"'RERUN', 7, CURDATE(), {r['id']}"); ok('닫힌 뒤에는 연결도 끊음', r['j']['purgedContents'] == 1 and str(MB) not in dump('10'), r)
    if '--big' in sys.argv:   # 이미 정리한 실행 10만 건 위에서 하룻밤에 걸리는 시간 (도구 호출 30만)
        clean(); print('\n[6] 이미 정리한 실행 10만 건 + 새 대상 1,000건')
        q("SET SESSION cte_max_recursion_depth=200000; SET FOREIGN_KEY_CHECKS=0; INSERT INTO SYS_AI_RUN (AI_RUN_ID,RUN_NO,AI_AGENT_VERSION_ID,AI_USER_TYPE_CD,MEMBER_ID,REQUEST_KEY_VAL,AI_RUN_STATUS_CD,ACCEPTED_AT,STARTED_AT,ENDED_AT,EXPIRES_AT,AI_BUDGET_TYPE_CD,PII_PURGED_AT,PII_RETENTION_REASON_CD,PII_RETENTION_BASE_DT,PII_RETENTION_END_DT,CREATED_BY_TYPE_CD,CREATED_BY)"
          " WITH RECURSIVE s AS (SELECT 1 n UNION ALL SELECT n+1 FROM s WHERE n<101000) SELECT n,CONCAT('b',n),900,'MEMBER',IF(n>100000,1,NULL),CONCAT('b',n),'SUCCEEDED',a,a,a,a,'CUSTOMER',IF(n>100000,NULL,NOW(6)),'AI_CONTENT',DATE(a),DATE(a)+INTERVAL 30 DAY,'SYSTEM','t' FROM (SELECT n, TIMESTAMP(CURDATE() - INTERVAL 40 + n % 300 DAY, IF(n>100000,'10:00:01','00:00:00')) a FROM s) z;"
          "INSERT INTO SYS_AI_TOOL_CALL (AI_RUN_ID,CALL_SN,TOOL_CD,AI_EXECUTION_LEVEL_CD,TOOL_CALL_STATUS_CD,PARAMETER_JSON,RESULT_CNT,STARTED_AT,ENDED_AT,CREATED_BY_TYPE_CD,CREATED_BY) SELECT r.AI_RUN_ID,k.c,'order_lookup','QUERY','SUCCEEDED',IF(r.AI_RUN_ID>100000,JSON_OBJECT('a',1),JSON_OBJECT()),1,r.ACCEPTED_AT,r.ACCEPTED_AT,'SYSTEM','t' FROM SYS_AI_RUN r JOIN (SELECT 1 c UNION SELECT 2 UNION SELECT 3) k; ANALYZE TABLE SYS_AI_RUN, SYS_AI_TOOL_CALL;")
        t = time.time(); r = event(); print('   ', r, f'{time.time() - t:.1f}초'); ok('새 대상 1,000건만 정리', r['st'] == 'SUCCEEDED' and r['j']['purgedContents'] == 1000, r)
        t = time.time(); r = event(f"'RERUN', 7, CURDATE(), {r['id']}"); ok(f'할 일이 없는 밤 {time.time() - t:.1f}초', r['j']['purgedContents'] == 0, r)
    print('\n모두 통과' if not bad else f'\n실패 {bad}개')
finally: subprocess.run(['docker', 'rm', '-f', '-v', V.NAME], capture_output=True)
sys.exit(1 if bad else 0)
