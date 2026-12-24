# Codex 보안 검증용 DB 자료 (docs/보안검증_Codex_계획_2026-12-27.md 준비물). 기준 커밋의 작업 트리에서 돌려 저장소 밖 폴더에 만든다.
# 임시 컨테이너 하나(shop-secpack)에 V 파일 전부와 앱 계정 권한 콜백을 넣고, 문서가 아니라 실제 DB에서 뽑는다. 끝나면 컨테이너와 볼륨을 지운다. 비밀번호는 그때만 쓰는 무작위 값이고 자료에 적지 않는다.
# 함께 하는 확인: 앱 계정이 못 해야 하는 일 9가지가 실제로 거부되는지, 무결성 조회(security_checks.sql)가 정상 자료에서 0이고 일부러 깨면 잡는지.
# 사용: python3 tools/pdfgen/ddl/security_pack.py <출력 폴더>   (약 1분, 실패가 있으면 종료 코드 1)
import glob, os, re, subprocess, sys, secrets
HERE = os.path.dirname(os.path.abspath(__file__)); ROOT = os.path.dirname(os.path.dirname(os.path.dirname(HERE)))
sys.path.insert(0, HERE)
import verify as V
V.NAME = 'shop-secpack'
OUT = os.path.abspath(sys.argv[1]); assert not OUT.startswith(ROOT + os.sep), '저장소 밖 폴더를 준다'
os.makedirs(OUT, exist_ok=True)
git = lambda *a: subprocess.run(['git', '-C', ROOT, *a], capture_output=True, text=True).stdout.strip()
COMMIT = git('rev-parse', '--short', 'HEAD'); DIRTY = bool(git('status', '--porcelain', '-uno'))
bad = []
def save(n, s): open(os.path.join(OUT, n), 'w', encoding='utf-8').write(s.rstrip() + '\n')
m = V.start()
def q(sql, db=V.DB):
    o, e = m.run('SET NAMES utf8mb4;' + sql, db=db); assert not e, (sql[:160], e[:2]); return [r.split('\t') for r in o.rstrip('\n').split('\n')] if o.strip() else []
def tsv(n, head, rows): save(n, '\n'.join('\t'.join(r) for r in [head] + rows)); return len(rows)
try:
    fs = [f for f in glob.glob(os.path.join(ROOT, 'db/migration/V*.sql')) if not os.path.basename(f).startswith('._')]
    fs.sort(key=lambda f: int(re.search(r'V(\d+)__', f)[1]))
    e = m.run('\n'.join(open(f, encoding='utf-8').read() + '\nDELIMITER ;' for f in fs))[1]; assert not e, e[:2]
    pw = secrets.token_hex(12); q(f"CREATE USER 'shop_app'@'%' IDENTIFIED BY '{pw}';")
    cb = open(os.path.join(ROOT, 'db/callback/afterMigrate__app_grants.sql'), encoding='utf-8').read().replace('${appUser}', 'shop_app')
    e = m.run(cb)[1]; assert not e, e[:2]
    e = m.run(open(os.path.join(ROOT, 'backend/src/test/resources/db/testdata/afterMigrate.sql'), encoding='utf-8').read())[1]; assert not e, e[:2]
    # 1 제약
    S = f"'{V.DB}'"
    ck = q(f"SELECT t.TABLE_NAME, 'CHECK', c.CONSTRAINT_NAME, REPLACE(REPLACE(c.CHECK_CLAUSE,'\\n',' '),'_utf8mb4','') FROM information_schema.CHECK_CONSTRAINTS c JOIN information_schema.TABLE_CONSTRAINTS t USING (CONSTRAINT_SCHEMA, CONSTRAINT_NAME) WHERE c.CONSTRAINT_SCHEMA={S} ORDER BY 1,3;")
    uk = q(f"SELECT TABLE_NAME, IF(INDEX_NAME='PRIMARY','PK','UNIQUE'), INDEX_NAME, GROUP_CONCAT(COALESCE(COLUMN_NAME, EXPRESSION) ORDER BY SEQ_IN_INDEX SEPARATOR ', ') FROM information_schema.STATISTICS WHERE TABLE_SCHEMA={S} AND NON_UNIQUE=0 GROUP BY 1,2,3 ORDER BY 1,3;")
    fk = q(f"SELECT k.TABLE_NAME, 'FK', k.CONSTRAINT_NAME, CONCAT(GROUP_CONCAT(k.COLUMN_NAME ORDER BY k.ORDINAL_POSITION SEPARATOR ', '), ' → ', k.REFERENCED_TABLE_NAME, ' (', GROUP_CONCAT(k.REFERENCED_COLUMN_NAME ORDER BY k.ORDINAL_POSITION SEPARATOR ', '), ')') FROM information_schema.KEY_COLUMN_USAGE k WHERE k.TABLE_SCHEMA={S} AND k.REFERENCED_TABLE_NAME IS NOT NULL GROUP BY k.TABLE_NAME, k.CONSTRAINT_NAME, k.REFERENCED_TABLE_NAME ORDER BY 1,3;")
    allc = sorted(ck + uk + fk); ai = [r for r in allc if r[0].startswith('SYS_AI_')]
    H = ['테이블', '종류', '이름', '내용']; tsv('01_제약_전체.tsv', H, allc); tsv('02_제약_AI테이블.tsv', H, ai)
    # 2 계정과 권한
    grants = [r[0] for r in q("SHOW GRANTS FOR 'shop_app'@'%';")]
    full = sum('INSERT, UPDATE, DELETE' in g for g in grants); logs = [re.search(r'`\.`(\w+)`', g)[1] for g in grants if re.match(r'GRANT INSERT ON ', g)]
    def app(sql):
        r = subprocess.run(['docker', 'exec', '-i', '-e', f'MYSQL_PWD={pw}', V.NAME, 'mysql', '-ushop_app', '-N', V.DB], input=sql.encode(), capture_output=True); return (re.search(r'ERROR (\d+)', r.stderr.decode()) or [None, None])[1]
    T = [('접속 기록 수정', "UPDATE SYS_PII_ACCESS_LOG SET CREATED_BY='x' LIMIT 1;"), ('접속 기록 삭제', 'DELETE FROM SYS_PII_ACCESS_LOG LIMIT 1;'), ('관리자 작업 로그 수정', "UPDATE SYS_ADMIN_ACTION_LOG SET CREATED_BY='x' LIMIT 1;"), ('데이터 변경 로그 삭제', 'DELETE FROM SYS_DATA_CHANGE_LOG LIMIT 1;'),
         ('테이블 비우기', 'TRUNCATE TABLE SYS_AI_RUN;'), ('칸 더하기', 'ALTER TABLE SYS_AI_RUN ADD X INT;'), ('테이블 지우기', 'DROP TABLE SYS_AI_TOOL_CALL;'), ('계정 만들기', "CREATE USER 'z'@'%';"), ('다른 DB의 계정 표 읽기', 'SELECT COUNT(*) FROM mysql.user;')]
    den = [(n, app(s)) for n, s in T]; bad += [f'앱 계정에 막히지 않음: {n}' for n, c in den if c not in ('1142', '1044', '1227', '1143', '1370')]
    assert app('SELECT COUNT(*) FROM SYS_AI_RUN;') is None
    rt = q(f"SELECT ROUTINE_NAME, SECURITY_TYPE, SUBSTRING_INDEX(DEFINER,'@',1) FROM information_schema.ROUTINES WHERE ROUTINE_SCHEMA={S} ORDER BY 1;")
    save('03_DB계정과권한.md', f"""# DB 계정과 권한 (기준 {COMMIT})

앱은 `shop_app` 계정으로 접속하고, Flyway만 소유 계정을 쓴다. 아래는 `db/callback/afterMigrate__app_grants.sql`을 실제로 돌린 뒤 뽑은 값이다.

- 모든 테이블 조회와 프로시저 실행
- 추가·수정·삭제가 되는 테이블 {full}개 (AI 테이블 5개 포함)
- 추가와 조회만 되는 테이블: {', '.join(f'`{x}`' for x in logs)}

## 막혀야 하는 일을 앱 계정으로 해 본 결과

| 한 일 | 결과 |
|---|---|
""" + '\n'.join(f'| {n} | {"거부 (오류 " + c + ")" if c else "**막히지 않음**"} |' for n, c in den) + f"""

## 살펴볼 점

- 프로시저 {len(rt)}개는 모두 만든 계정(소유 계정)의 권한으로 돈다({', '.join(sorted({r[1] for r in rt}))}). 앱 계정이 실행할 수 있으므로, 앱 계정을 빼앗기면 파기 프로시저를 직접 부를 수 있다. 화면에서는 배치 작업 화면의 권한으로만 부른다.
- AI 기록 테이블은 앱 계정이 수정·삭제할 수 있다. 실행 상태를 고치고 탈퇴 때 본문을 지워야 하기 때문이다. 접속 기록 같은 위조 방지 대상으로 정하지 않았다.
- 비밀번호와 접속 주소는 이 자료에 없다. DB를 직접 봐야 하면 조회문을 적어 1번 세션에 부탁한다.

## 프로시저

""" + '\n'.join(f'- `{r[0]}`' for r in rt))
    # 3 개인정보와 파기
    col = q(f"SELECT TABLE_NAME, COLUMN_NAME, COLUMN_TYPE, SUBSTRING_INDEX(COLUMN_COMMENT,' | ',1) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA={S} ORDER BY TABLE_NAME, ORDINAL_POSITION;")
    kind = lambda c: '암호문' if c.endswith('_ENC') else '해시' if c.endswith('_HASH') else '평문 개인정보' if re.search(r'(^|_)(RECIPIENT|DEPOSITOR|ORDERER|MEMBER|ADMIN)_NM$|BIRTH_DT$|ROAD_ADDR$|LOT_NUMBER_ADDR$|POSTAL_CODE$|(^|_)IP$|NICKNAME|(^|_)IP_ADDR|GENDER_CD$|MASKED', c) else None
    pii = [[kind(c[1])] + c for c in col if kind(c[1])]; tsv('04_개인정보칸.tsv', ['저장 방식', '테이블', '칸', '타입', '한글 이름'], sorted(pii))
    ret = sorted({c[0] for c in col if c[1] == 'PII_RETENTION_END_DT'})
    ev = {r[0]: r[1:] for r in q(f"SELECT EVENT_NAME, TIME_FORMAT(STARTS,'%H:%i'), CONCAT(INTERVAL_VALUE,' ',INTERVAL_FIELD), EVENT_COMMENT FROM information_schema.EVENTS WHERE EVENT_SCHEMA={S};")}
    jobs = q("SELECT JOB_CD, JOB_NM FROM SYS_BATCH_JOB WHERE PII_PURGE_YN='Y' ORDER BY BATCH_JOB_ID;")
    pol = q("SELECT CODE_GROUP_CD, CODE_CD, CODE_NM, COALESCE(ATTR1_VAL,''), COALESCE(ATTR2_VAL,''), COALESCE(ATTR3_VAL,''), COALESCE(ATTR4_VAL,''), COALESCE(ATTR5_VAL,''), ADMIN_VALUE_EDIT_YN FROM SYS_CODE WHERE CODE_GROUP_CD LIKE '%\\_POLICY' ORDER BY 1, SORT_SN;")
    keep = [p for p in pol if re.search('RETENTION|PURGE', p[1])]
    save('05_개인정보파기.md', f"""# 개인정보 파기 (기준 {COMMIT})

## AI 질문과 답

| 무엇 | 언제 | 누가 |
|---|---|---|
| 질문·답 본문, 내용 해시, 도구 인자·근거 | 접수일 + 30일이 지난 다음 날 04:15에 비움. 행은 남고 `PII_PURGED_AT`을 채움 | DB 이벤트 `EV_SYS_AI_RETENTION_PURGE` → `SYS_AI_RETENTION_PURGE_RUN` (V33) |
| 고객 실행·대화의 회원 연결(회원 번호, 행위자, 요청 키, 대상 번호, 시각) | 같은 때. 시각은 날짜와 걸린 시간만 남음. 관리자 번호는 12개월 남김 | 같은 작업 |
| 실행, 모델 호출, 도구 호출, 빈 대화 | 접수 + 12개월 뒤 지움. 끝나지 않은 실행은 남김 | 같은 작업 |
| 탈퇴한 회원의 본문과 대화 연결 | 탈퇴 확정 때 바로 | 앱 배치 `MBR_WITHDRAWAL_BATCH` (`MemberWithdrawalBatchService`) |

- 본문은 `SYS_AI_RUN.QUESTION_ENC`·`ANSWER_ENC`에만 있다. AES-256-GCM 암호문이다.
- 도구 인자와 근거 칸에는 코드, 번호, 기간만 둔다. 전화번호·이메일 모양이 있는지는 `08_무결성조회.sql`의 C15로 본다.
- 음성 도우미도 받아쓴 글만 같은 칸에 저장하고 같은 기간에 비운다. 음성 파일을 둘 칸은 DB에 없다.
- 시험: `tools/pdfgen/ddl/test_ai_purge.py`가 실제 이벤트로 경계 날짜, 잠긴 행, 지우는 동안 들어온 질문을 본다.

## 파기 작업 전체 (`PII_PURGE_YN` = Y, {len(jobs)}개)

""" + '\n'.join(f'- `{j[0]}` {j[1]}' + (f" (DB 이벤트 매일 {ev['EV_' + j[0]][0]})" if 'EV_' + j[0] in ev and ev['EV_' + j[0]][1] == '1 DAY' else '') for j in jobs) + """

## 보관 기간 정책값

| 그룹 | 키 | 이름 | 값 | 단위 | 화면 수정 |
|---|---|---|---|---|---|
""" + '\n'.join(f'| {p[0]} | `{p[1]}` | {p[2]} | {p[3] or "정하지 않음"} | {p[4]} | {"됨" if p[8] == "Y" else "안 됨"} |' for p in keep) + f"""

## 행마다 파기 예정일이 있는 테이블 {len(ret)}개

{', '.join(f'`{t}`' for t in ret)}

백업과 binlog는 30일 보관이다(`db/conf/my.cnf`의 `binlog_expire_logs_seconds`). 파기한 값이 거기서 사라지는 것도 30일 뒤다.""")
    # 4 코드, 정책값, 권한
    tsv('06_정책값.tsv', ['그룹', '키', '이름', '값', '단위', '형식', '최소', '최대', '화면 수정'], pol)
    tsv('06_공통코드_AI.tsv', ['그룹', '값', '이름', '사용'], q("SELECT CODE_GROUP_CD, CODE_CD, CODE_NM, USE_YN FROM SYS_CODE WHERE CODE_GROUP_CD LIKE 'AI\\_%' ORDER BY CODE_GROUP_ID, SORT_SN;"))
    roles = q('SELECT ADMIN_ROLE_ID, ROLE_CD, ROLE_NM FROM SYS_ADMIN_ROLE ORDER BY 1;'); perm = q('SELECT ADMIN_PERMISSION_ID, MENU_CD, PERMISSION_ACTION_CD, MENU_NM, INTERNET_ISOLATION_REQUIRED_YN FROM SYS_ADMIN_PERMISSION ORDER BY MENU_SORT_SN, 1;'); rp = {tuple(r) for r in q('SELECT ADMIN_ROLE_ID, ADMIN_PERMISSION_ID FROM SYS_ADMIN_ROLE_PERMISSION;')}
    tsv('07_관리자권한표.tsv', ['메뉴', '동작', '메뉴 이름', '인터넷망 차단'] + [f'{r[2]} ({r[1]})' for r in roles], [[p[1], p[2], p[3], p[4]] + ['○' if (r[0], p[0]) in rp else '' for r in roles] for p in perm])
    # 5 무결성 조회
    txt = open(os.path.join(HERE, 'security_checks.sql'), encoding='utf-8').read()
    C = re.findall(r'^-- (C\d+) \| ([^|]+) \| (.+)\n(SELECT .+;)\n-- 깨기 (.+;)$', txt, re.M); assert len(C) == len(re.findall(r'^-- C\d+ ', txt, re.M)) >= 17
    save('08_무결성조회.sql', re.sub(r'\n-- 깨기 .+', '', txt).replace(' "-- 깨기"는 security_pack.py가 이 조회가 정말 잡는지 시험할 때 쓰는 문장이다(시험 DB에서만, 되돌림).', ''))
    A = "'SYSTEM','t'"
    q("INSERT INTO SYS_AI_AGENT_VERSION (AI_AGENT_VERSION_ID,AI_AGENT_CD,AGENT_VER,AGENT_VERSION_STATUS_CD,USE_STARTED_AT,USE_STARTED_BY_ADMIN_USER_ID,CHANGE_REASON_CN,INSTRUCTION_CN,MODEL_VENDOR_CD,MODEL_NM,TOOL_LIST_JSON,RESULT_SCHEMA_JSON,CONTENT_HASH,APPLICATION_VER,INPUT_TOKEN_UNIT_PRICE_AMT,OUTPUT_TOKEN_UNIT_PRICE_AMT,CACHE_READ_TOKEN_UNIT_PRICE_AMT,CACHE_WRITE_TOKEN_UNIT_PRICE_AMT,UNIT_PRICE_VERIFIED_DT,MODEL_CALL_LIMIT_CNT,TOOL_CALL_LIMIT_CNT,RUN_INPUT_TOKEN_LIMIT_CNT,RUN_OUTPUT_TOKEN_LIMIT_CNT,REQUEST_INPUT_TOKEN_LIMIT_CNT,REQUEST_OUTPUT_TOKEN_LIMIT_CNT,MODEL_CALL_TIMEOUT_SECOND_CNT,RUN_TIMEOUT_SECOND_CNT,RUN_COST_LIMIT_AMT,CHILD_RUN_LIMIT_CNT,CREATED_BY_TYPE_CD,CREATED_BY) VALUES (900,'SIZE_HELPER',900,'IN_USE',NOW(6) - INTERVAL 5 DAY,1,'x','x','FAKE','f','[]','{}',REPEAT('a',32),'x',0,0,0,0,'2026-12-24',8,12,120000,8000,99999,2000,60,120,0.02,1," + A + ");"
      f"INSERT INTO SYS_AI_CONVERSATION (AI_CONVERSATION_ID,CONVERSATION_NO,AI_USER_TYPE_CD,MEMBER_ID,AI_AGENT_CD,SALES_CHANNEL_CD,START_SCREEN_FUNCTION_CD,STARTED_AT,LAST_QUESTION_AT,EXPIRES_AT,CREATED_BY_TYPE_CD,CREATED_BY) VALUES (901,'c1','MEMBER',1,'SIZE_HELPER','PC','S',NOW(6),NOW(6),NOW(6),{A});"
      + ''.join(f"INSERT INTO SYS_AI_RUN (AI_RUN_ID,RUN_NO,AI_CONVERSATION_ID,AI_AGENT_VERSION_ID,PARENT_AI_RUN_ID,CHILD_SN,AI_USER_TYPE_CD,MEMBER_ID,REQUEST_KEY_VAL,AI_RUN_STATUS_CD,ACCEPTED_AT,STARTED_AT,ENDED_AT,EXPIRES_AT,AI_BUDGET_TYPE_CD,ACTUAL_COST_AMT,QUESTION_ENC,PII_RETENTION_REASON_CD,PII_RETENTION_BASE_DT,PII_RETENTION_END_DT,CREATED_BY_TYPE_CD,CREATED_BY) VALUES ({i},'r{i}',{c},900,{p},{n},'MEMBER',1,{k},'SUCCEEDED',NOW(6),NOW(6),NOW(6) + INTERVAL 1 MINUTE,NOW(6),'CUSTOMER',{cost},'q','AI_CONTENT',CURDATE(),CURDATE()+INTERVAL 30 DAY,{A});" for i, c, p, n, k, cost in [(901, 901, 'NULL', 0, "'k1'", 0.01), (902, 901, 'NULL', 0, "'k2'", 0), (903, 'NULL', 902, 1, 'NULL', 0)])
      + f"INSERT INTO SYS_AI_MODEL_CALL (AI_MODEL_CALL_ID,AI_RUN_ID,CALL_SN,MODEL_TURN_SN,REQUESTED_AT,INPUT_TOKEN_CNT,OUTPUT_TOKEN_CNT,COST_AMT,MODEL_CALL_STATUS_CD,RESPONDED_AT,STOP_REASON_CD,USAGE_VERIFIED_YN,CREATED_BY_TYPE_CD,CREATED_BY) VALUES (901,901,1,1,NOW(6),1,1,0.01,'SUCCEEDED',NOW(6),'TOOL_USE','Y',{A});"
      f"INSERT INTO SYS_AI_TOOL_CALL (AI_RUN_ID,CALL_SN,AI_MODEL_CALL_ID,REPLY_CALL_SN,MODEL_CALL_REF_VAL,TOOL_CD,AI_EXECUTION_LEVEL_CD,PARAMETER_JSON,TOOL_CALL_STATUS_CD,RESULT_CNT,STARTED_AT,ENDED_AT,CREATED_BY_TYPE_CD,CREATED_BY) VALUES (901,2,901,1,'t','closest_size','QUERY','{{\"styleNo\":\"MW26FWKN101\"}}','SUCCEEDED',1,NOW(6),NOW(6),{A});")
    st = []
    for no, what, _mean, sel, brk in C:
        base = q(sel)[0][0]; o, e = m.run(f'SET NAMES utf8mb4; START TRANSACTION; {brk} {sel} ROLLBACK;'); hit = o.strip().split('\n')[-1] if not e else 'ERR ' + e[0][:80]
        good = base == '0' and hit.isdigit() and int(hit) >= 1; st.append((no, what.strip(), base, hit)); bad += [] if good else [f'{no}: 정상 {base}, 깨뜨림 {hit}']
    # 6 매일 검증 규칙 이름
    rules = {}
    for f in glob.glob(os.path.join(ROOT, 'backend/src/main/resources/mapper/*/*Check*.xml')):
        if not os.path.basename(f).startswith('._'): rules[os.path.basename(f)[:-4]] = sorted(set(re.findall(r"rule == '(\w+)'", open(f, encoding='utf-8').read())))
    save('00_읽는순서.md', f"""# DB 보안 검증 자료 (기준 커밋 {COMMIT}{', **커밋하지 않은 변경 있음**' if DIRTY else ''})

2번 세션이 `tools/pdfgen/ddl/security_pack.py`로 만들었다. 빈 MySQL 8.4에 저장소의 V 파일 {len(fs)}개를 넣고 실제 DB에서 뽑은 값이라 문서와 어긋나지 않는다. 비밀번호, 키, 실제 회원 정보는 없다.

| 파일 | 내용 | 관련 항목 |
|---|---|---|
| `01_제약_전체.tsv` | 모든 테이블의 CHECK {len(ck)}개, 기본 키와 UNIQUE {len(uk)}개, FK {len(fk)}개 | S05, S14 |
| `02_제약_AI테이블.tsv` | 그 가운데 AI 테이블 5개 {len(ai)}개 | S12~S16, S20 |
| `03_DB계정과권한.md` | 앱 계정이 할 수 있는 일과 막힌 일, 프로시저 | S06, S10 |
| `04_개인정보칸.tsv` | 암호문, 해시, 평문으로 둔 개인정보 칸 {len(pii)}개. 평문은 이름 모양으로 골라 빠진 칸이 있을 수 있음 | S04, S09, S18 |
| `05_개인정보파기.md` | 파기 작업, 보관 기간, AI 본문 | S09, S18 |
| `06_정책값.tsv`, `06_공통코드_AI.tsv` | 한도와 보관 기간, AI 코드 | S15, S16 |
| `07_관리자권한표.tsv` | 메뉴·동작 {len(perm)}개와 역할 {len(roles)}개 | S03, S13 |
| `08_무결성조회.sql` | 0건이어야 하는 AI 조회 {len(C)}개. DB는 1번 세션이 읽기 전용으로 대신 돌린다 | S13~S16 |

## 이 자료를 만들며 확인한 것

- 앱 계정으로 막혀야 하는 일 {len(T)}가지: {sum(c is not None for _n, c in den)}가지 거부
- 무결성 조회 {len(C)}개: 정상 자료에서 0건이고 일부러 깨면 잡는지

| 조회 | 무엇 | 정상 | 깨뜨린 뒤 |
|---|---|---|---|
""" + '\n'.join('| ' + ' | '.join(x) + ' |' for x in st) + f"""

## DB가 막지 않아 앱을 봐야 하는 것

- 대화·실행·에이전트의 주인과 종류가 서로 맞는지 (C04~C08). FK와 CHECK는 있는 행인지, 칸 모양이 맞는지만 본다.
- 하루 횟수와 비용 한도, 한 사람 동시 1건 (C13, C14). DB마다 따로 세므로 27일까지의 전체 $10은 DB가 막지 못한다. 총괄이 환경마다 나눠 준 몫(가상 고객 $2, 나머지 $8)을 합산한다.
- 도구 인자와 근거에 개인정보가 섞이는지 (C15)
- 금액, 재고, 결제의 앞뒤가 맞는지는 매일 검증 작업이 본다. 규칙 이름은 아래에 있고 SQL은 `backend/src/main/resources/mapper/*/*Check*.xml`에 있다.

""" + '\n'.join(f'- {k}: {", ".join(v) or "규칙 이름이 코드에 있음"}' for k, v in sorted(rules.items())) + """

## 아직 확인하지 않은 것

- 같은 요청 키가 동시에 두 번 올 때의 실제 엔진 동작은 3번·5번의 시험이 본다. 이 자료는 DB의 UNIQUE가 두 번째 행을 거부하는 것까지다.
- 무결성 조회는 시험 행으로만 돌렸다. 보안 시험 환경(`shop-sec`)에서 다시 돌려야 한다.
- 저장 암호화(테이블스페이스 암호화)는 이 임시 컨테이너에서 켜지 않았다.""")
    print('\n'.join(f'{a} 정상 {c} 깨뜨린 뒤 {d}' for a, _b, c, d in st)); print('앱 계정 거부', den)
    print(f'제약 {len(allc)} (AI {len(ai)}), 개인정보 칸 {len(pii)}, 권한 {len(perm)}, 정책값 {len(pol)}, 파기 작업 {len(jobs)}'); print('실패: ' + '; '.join(bad) if bad else '모두 통과')
finally: subprocess.run(['docker', 'rm', '-f', '-v', V.NAME], capture_output=True)
sys.exit(1 if bad else 0)
