# 운영 회의실과 새 에이전트 이름이 V28 테이블에 담기는지 (docs/db/AI추가에이전트5_DB검토_2026-12-24.md 3장). 임시 컨테이너 하나, 약 1분. 앱은 쓰지 않는다.
# 사용: python3 tools/pdfgen/ddl/test_ai_meeting.py   (실패가 있으면 종료 코드 1)
import glob, os, re, subprocess, sys
HERE = os.path.dirname(os.path.abspath(__file__)); ROOT = os.path.dirname(os.path.dirname(os.path.dirname(HERE))); sys.path.insert(0, HERE)
import verify as V
V.NAME = 'shop-meeting'; bad = 0
def ok(n, c, got=''):
    global bad; bad += not c; print(('○ ' if c else '× ') + n + ('' if c else f'  → {got}'), flush=True)
m = V.start(); A = "'SYSTEM','t'"
def ver(i, cd, child=0): return ("INSERT INTO SYS_AI_AGENT_VERSION (AI_AGENT_VERSION_ID,AI_AGENT_CD,AGENT_VER,CHANGE_REASON_CN,INSTRUCTION_CN,MODEL_VENDOR_CD,MODEL_NM,TOOL_LIST_JSON,RESULT_SCHEMA_JSON,CONTENT_HASH,APPLICATION_VER,INPUT_TOKEN_UNIT_PRICE_AMT,OUTPUT_TOKEN_UNIT_PRICE_AMT,CACHE_READ_TOKEN_UNIT_PRICE_AMT,CACHE_WRITE_TOKEN_UNIT_PRICE_AMT,UNIT_PRICE_VERIFIED_DT,MODEL_CALL_LIMIT_CNT,TOOL_CALL_LIMIT_CNT,CHILD_RUN_LIMIT_CNT,RUN_INPUT_TOKEN_LIMIT_CNT,RUN_OUTPUT_TOKEN_LIMIT_CNT,REQUEST_INPUT_TOKEN_LIMIT_CNT,REQUEST_OUTPUT_TOKEN_LIMIT_CNT,MODEL_CALL_TIMEOUT_SECOND_CNT,RUN_TIMEOUT_SECOND_CNT,RUN_COST_LIMIT_AMT,CREATED_BY_TYPE_CD,CREATED_BY) "
    f"VALUES ({i},'{cd}',900,'x','x','FAKE','f','[]','{{}}',REPEAT('a',32),'x',0,0,0,0,'2026-12-24',8,12,{child},120000,8000,99999,2000,60,120,0.02,{A});")
def run(i, v, parent=None, sn=0, st='SUCCEEDED', why='NULL', cost=0, conv='NULL'): return ("INSERT INTO SYS_AI_RUN (AI_RUN_ID,RUN_NO,AI_CONVERSATION_ID,AI_AGENT_VERSION_ID,PARENT_AI_RUN_ID,CHILD_SN,AI_USER_TYPE_CD,ADMIN_USER_ID,REQUEST_KEY_VAL,AI_RUN_STATUS_CD,FAILURE_REASON_CD,ACCEPTED_AT,STARTED_AT,ENDED_AT,EXPIRES_AT,AI_BUDGET_TYPE_CD,ACTUAL_COST_AMT,QUESTION_ENC,ANSWER_ENC,PII_RETENTION_REASON_CD,PII_RETENTION_BASE_DT,PII_RETENTION_END_DT,CREATED_BY_TYPE_CD,CREATED_BY) "
    f"VALUES ({i},'r{i}',{conv},{v},{parent or 'NULL'},{sn},'ADMIN',1,{'NULL' if parent else repr('k' + str(i))},'{st}',{why},NOW(6),NOW(6),NOW(6),NOW(6),'ADMIN',{cost},'q',REPEAT('a',60000),'AI_CONTENT',CURDATE(),CURDATE()+INTERVAL 30 DAY,{A});")
def model(i, r, sn, cost): return f"INSERT INTO SYS_AI_MODEL_CALL (AI_MODEL_CALL_ID,AI_RUN_ID,CALL_SN,MODEL_TURN_SN,REQUESTED_AT,INPUT_TOKEN_CNT,OUTPUT_TOKEN_CNT,COST_AMT,MODEL_CALL_STATUS_CD,RESPONDED_AT,STOP_REASON_CD,USAGE_VERIFIED_YN,CREATED_BY_TYPE_CD,CREATED_BY) VALUES ({i},{r},{sn},{sn},NOW(6),100,20,{cost},'SUCCEEDED',NOW(6),'END','Y',{A});"
try:
    fs = sorted((f for f in glob.glob(os.path.join(ROOT, 'db/migration/V*.sql')) if not os.path.basename(f).startswith('._')), key=lambda f: int(re.search(r'V(\d+)__', f)[1]))
    e = m.run('\n'.join(open(f, encoding='utf-8').read() + '\nDELIMITER ;' for f in fs))[1]; ok('V 파일 오류 0', not e, e[:2])
    e = m.run(open(os.path.join(ROOT, 'backend/src/test/resources/db/testdata/afterMigrate.sql'), encoding='utf-8').read())[1]; ok('테스트 데이터 오류 0', not e, e[:2])
    for i, cd in enumerate(['VOICE_SHOPPING', 'IMAGE_PRODUCT_FINDER', 'STYLIST', 'BUSINESS_SIMULATOR']): e = m.run(ver(910 + i, cd))[1]; ok(f'{cd} 설정 버전 등록', not e, e)
    base = ver(900, 'OPERATIONS_MEETING', 4) + ver(901, 'SALES_ANALYST') + ver(902, 'OPERATIONS_ASSISTANT') + ver(903, 'PRICE_REVIEW') + ver(904, 'DAILY_CHECK_EXPLAINER')
    base += f"INSERT INTO SYS_AI_CONVERSATION (AI_CONVERSATION_ID,CONVERSATION_NO,AI_USER_TYPE_CD,ADMIN_USER_ID,AI_AGENT_CD,START_SCREEN_FUNCTION_CD,STARTED_AT,LAST_QUESTION_AT,EXPIRES_AT,CREATED_BY_TYPE_CD,CREATED_BY) VALUES (900,'c','ADMIN',1,'OPERATIONS_MEETING','S',NOW(6),NOW(6),NOW(6),{A});"
    base += run(900, 900, cost=0.006, conv=900) + ''.join(run(900 + i, 900 + i, 900, i, *(('FAILED', "'TIMEOUT'") if i == 4 else ())) for i in range(1, 5)) + model(900, 900, 1, 0.001) + model(905, 900, 2, 0.001) + ''.join(model(900 + i, 900 + i, 1, 0.001) for i in range(1, 5))
    e = m.run(base)[1]; ok('총괄 1 + 서로 다른 자식 4(하나는 시간 초과) + 보고서가 들어감', not e, e)
    q = lambda s: m.run(s)[0].strip()
    ok('자식마다 상태·토큰·비용이 나옴', len(q('SELECT r.CHILD_SN, v.AI_AGENT_CD, r.AI_RUN_STATUS_CD, SUM(x.INPUT_TOKEN_CNT), SUM(x.COST_AMT) FROM SYS_AI_RUN r JOIN SYS_AI_AGENT_VERSION v USING (AI_AGENT_VERSION_ID) JOIN SYS_AI_MODEL_CALL x ON x.AI_RUN_ID=r.AI_RUN_ID WHERE r.PARENT_AI_RUN_ID=900 GROUP BY 1,2,3;').split('\n')) == 4)
    chk = {n: s for n, s in re.findall(r'^-- (C\d+) \|.+\n(SELECT .+;)$', open(os.path.join(HERE, 'security_checks.sql'), encoding='utf-8').read(), re.M)}
    ok('부모가 비용을 갖는 방식이 무결성 조회와 맞음 (C05, C06, C12)', [q(chk[c]) for c in ('C05', 'C06', 'C12')] == ['0', '0', '0'])
    for n, sql, want in [('자식의 자식은 거부', run(990, 901, 901, 1), '1452'), ('같은 자식 순번 두 번은 거부', run(991, 901, 900, 1), '1062'), ('자식 상한 5로 등록은 거부', ver(950, 'STYLIST', 5).replace(',900,', ',950,', 1), '3819'), ('출력 상한 8,001은 거부', ver(951, 'STYLIST').replace('120000,8000', '120000,8001').replace(',900,', ',951,', 1), '3819')]:
        e = m.run('START TRANSACTION;' + sql + 'ROLLBACK;')[1]; ok(n, bool(e) and want in e[0], e)
    e = m.run('START TRANSACTION;' + run(992, 901, 900, 5) + 'ROLLBACK;')[1]; ok('다섯째 자식은 DB가 막지 않음 (앱이 지킬 것, 문서와 같음)', not e, e)
    print('모두 통과' if not bad else f'실패 {bad}개')
finally: subprocess.run(['docker', 'rm', '-f', '-v', V.NAME], capture_output=True)
sys.exit(1 if bad else 0)
