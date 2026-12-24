# AI 기록 보관 정리(V31 SYS_AI_RETENTION_PURGE_RUN) 시험. verify.py의 임시 컨테이너 하나에 저장소의 V 파일을 모두(손으로 쓴 파일 포함) 번호 순서로 넣고 실제 DB 이벤트로 돌린다.
# 확인: 경계 날짜, 끝나지 않은 실행, 삭제 순서, 500건 넘는 묶음, 잠긴 행 건너뛰기와 재실행, 지우는 동안 들어온 질문, 정책값이 잘못됐을 때 아무것도 지우지 않음.
# 사용: python3 tools/pdfgen/ddl/test_ai_purge.py   (약 1~2분, 실패가 있으면 종료 코드 1)
import glob, json, os, re, subprocess, sys, time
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
    q("DELETE FROM SYS_AI_TOOL_CALL; DELETE FROM SYS_AI_MODEL_CALL WHERE RETRY_OF_AI_MODEL_CALL_ID IS NOT NULL; DELETE FROM SYS_AI_MODEL_CALL; DELETE FROM SYS_AI_RUN WHERE CHILD_SN>0; DELETE FROM SYS_AI_RUN; DELETE FROM SYS_AI_CONVERSATION; DELETE r FROM SYS_BATCH_RUN r JOIN SYS_BATCH_JOB j USING (BATCH_JOB_ID) WHERE j.JOB_CD='SYS_AI_RETENTION_PURGE' AND r.RERUN_OF_BATCH_RUN_ID IS NOT NULL; DELETE r FROM SYS_BATCH_RUN r JOIN SYS_BATCH_JOB j USING (BATCH_JOB_ID) WHERE j.JOB_CD='SYS_AI_RETENTION_PURGE';")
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
    h = go(bg('SET SESSION TRANSACTION ISOLATION LEVEL READ COMMITTED; START TRANSACTION; SELECT 1 FROM SYS_AI_RUN WHERE AI_RUN_ID=4 FOR UPDATE;' + run_(50, 3, 'NOW(6)') + 'DO SLEEP(8); COMMIT;')); time.sleep(2)
    t = time.time(); r = event(); el = time.time() - t; print('   ', r, f'{el:.1f}초')
    ok('잠긴 행을 기다리지 않음', el < 5, el); ok('나머지는 지우고 일부 실패로 알림', r['st'] == 'PARTIALLY_FAILED' and r['j']['deletedRuns'] == 2 and '잠겨' in r['e'], r)
    o, e = h.communicate(); ok('들어오던 질문과 그 대화가 남음', b'ERROR' not in e and has(50) and one('SELECT COUNT(*) FROM SYS_AI_CONVERSATION WHERE AI_CONVERSATION_ID=3;') == 1, e)
    r = event(f"'RERUN', 7, CURDATE(), {r['id']}"); print('   ', r); ok('재실행이 남은 본문을 비움', r['st'] == 'SUCCEEDED' and not body(4) and body(50), r)
    # 2단계에서 호출 행이 오래 잠겨 있으면 그 묶음만 되돌린다
    clean(); q(conv_(1, f'{CUT} - INTERVAL 1 DAY') + run_(1, 1, f'{CUT} - INTERVAL 3 DAY') + calls_(1, 10) + 'SET GLOBAL innodb_lock_wait_timeout=2;')
    h = go(bg('START TRANSACTION; SELECT 1 FROM SYS_AI_MODEL_CALL WHERE AI_MODEL_CALL_ID=10 FOR UPDATE; DO SLEEP(7); COMMIT;')); time.sleep(1)
    r = event(); h.communicate(); print('   ', r)
    ok('호출 행 잠금 대기: 묶음을 되돌려 반쪽 삭제가 없음', r['st'] == 'PARTIALLY_FAILED' and r['j']['lockTimeoutBatches'] == 1 and has(1) and one('SELECT COUNT(*) FROM SYS_AI_TOOL_CALL;') == 1 and one('SELECT COUNT(*) FROM SYS_AI_MODEL_CALL;') == 2, r)

    print('\n[4] 정책값이 잘못되면 지우지 않음')
    clean(); q(run_(1, None, f'{CUT} - INTERVAL 3 DAY') + "UPDATE SYS_CODE SET ATTR1_VAL='0' WHERE CODE_GROUP_CD='AI_POLICY' AND CODE_CD='RUN_RETENTION_PERIOD';")
    r = event(); print('   ', r); ok('실패로 끝나고 실행과 본문이 그대로', r['st'] == 'FAILED' and has(1) and body(1), r)
    ok('앱 연결과 같은 격리 수준으로 바꿔 도는지: 프로시저 첫 문장', 'READ COMMITTED' in q("SELECT ROUTINE_DEFINITION FROM information_schema.ROUTINES WHERE ROUTINE_NAME='SYS_AI_RETENTION_PURGE_RUN';").split('SYS_BATCH_RUN_START')[0])
    print('\n모두 통과' if not bad else f'\n실패 {bad}개')
finally: subprocess.run(['docker', 'rm', '-f', '-v', V.NAME], capture_output=True)
sys.exit(1 if bad else 0)
