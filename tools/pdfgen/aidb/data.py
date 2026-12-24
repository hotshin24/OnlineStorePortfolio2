# AI 공통 테이블·컬럼 정의 (운영 기반 묶음의 "AI" 부, 접두어 SYS_AI_). 2번 세션.
# 근거: AI 결정 AI-1~AI-27, AI-75~AI-96 (원문 tools/pdfgen/ai/decision.txt), 명명 NS-116 A.
# 2026-12-24 사용자 승인: 설정 버전 38, 대화 24, 실행 39, 모델 호출 27, 도구 호출 29칸 (전체 157칸). 칸이나 제약을 바꾸려면 다시 승인을 받는다.
# 모든 AI 테이블은 공통 컬럼을 포함해 20~40칸이어야 한다 (사용자 지시 2026-12-22, 예외 없음). 끝의 검사가 지킨다.
# DDL은 V28__sys_ai.sql (ddl/model.py TAIL). 기존 V1~V27은 바꾸지 않는다.
# 컬럼: (물리명, 한글 논리명, 영문 논리명, 타입, NULL(N=NOT NULL, Y=허용), 기본값, 제약, 설명)
T = []
def table(**kw):
    kw.setdefault('idx', []); kw.setdefault('check', []); kw.setdefault('pii', False); kw.setdefault('ldel', False)
    T.append(kw)


# ============================================================ AI 에이전트 설정 버전
table(t='SYS_AI_AGENT_VERSION', ko='AI 에이전트 설정 버전', en='AI Agent Configuration Version',
 desc='지시문·모델·도구·단가·상한의 한 벌. 원본은 코드이고 배포할 때 등록한다. 사용을 시작한 뒤에는 상태와 사용 종료 일시만 바뀐다. 지우지 않는다 (AI-82 A).',
 basis='AI-82 A, 83-2 B, 83-4 B, 85 B, 88 A, 91 B',
 pk='대리 PK `AI_AGENT_VERSION_ID` `AUTO_INCREMENT` (MY-1 A)',
 delete='지우지 않는다. 실행이 가리키는 버전이 남아 있어야 단가와 지시문을 다시 확인할 수 있다 (AI-82 A)',
 part='없음 (다른 행이 FK로 가리키거나 부모와 함께 지움, MY-7 A)', keep='영구. 비밀 값과 개인정보를 넣지 않는다',
 cols=[
  ('식별·상태', [
   ('AI_AGENT_VERSION_ID', 'AI 에이전트 버전 식별 번호', 'AI Agent Version Identifier', 'BIGINT', 'N', '', 'PK',
    ''),
   ('AI_AGENT_CD', 'AI 에이전트 코드', 'AI Agent Code', 'VARCHAR(50)', 'N', '', 'UK (인덱스 행), CK (값 목록)',
    '에이전트 10개'),
   ('AGENT_VER', '버전 번호', 'Agent Version', 'INT', 'N', '', 'UK (인덱스 행), CK (1 이상)',
    '에이전트마다 1부터'),
   ('AGENT_VERSION_STATUS_CD', '버전 상태 코드', 'Agent Version Status Code', 'VARCHAR(20)', 'N', "'REGISTERED'", 'UK (인덱스 행), CK (값 목록)',
    '등록 → 사용 중 → 사용 종료'),
   ('CHANGE_REASON_CN', '변경 사유', 'Change Reason Content', 'VARCHAR(500)', 'N', '', '',
    '무엇을 왜 바꿨는지'),
  ]),
  ('내용', [
   ('INSTRUCTION_CN', '지시문', 'Instruction Content', 'TEXT', 'N', '', '',
    '사본. 비밀 값은 넣지 않음'),
   ('MODEL_VENDOR_CD', '모델 업체 코드', 'Model Vendor Code', 'VARCHAR(30)', 'N', '', 'CK (값 목록)',
    '앤트로픽 또는 가짜 모델. API 키는 어디에도 적지 않음'),
   ('MODEL_NM', '모델 이름', 'Model Name', 'VARCHAR(100)', 'N', '', '',
    '업체의 모델 ID'),
   ('MODEL_OPTION_JSON', '모델 설정', 'Model Option JSON', 'JSON', 'Y', '', '',
    '생각 수준 등'),
   ('TOOL_LIST_JSON', '도구 목록', 'Tool List JSON', 'JSON', 'N', '', '',
    '이름, 설명, 인자 모양, 돌려줄 칸'),
   ('RESULT_SCHEMA_JSON', '결과 형식', 'Result Schema JSON', 'JSON', 'N', '', '',
    '마지막 답의 모양'),
   ('CONTENT_HASH', '내용 해시', 'Content Hash', 'BINARY(32)', 'N', '', '',
    '지시문~결과 형식과 단가·상한의 SHA-256. 매일 검증이 다시 계산'),
   ('APPLICATION_VER', '배포한 코드 버전', 'Application Version', 'VARCHAR(50)', 'N', '', '',
    '커밋'),
  ]),
  ('단가', [
   ('CURRENCY_CD', '통화 코드', 'Currency Code', 'CHAR(3)', 'N', "'USD'", 'CK (테이블 수준)',
    '비용·단가의 통화 (AI-88 A)'),
   ('INPUT_TOKEN_UNIT_PRICE_AMT', '입력 토큰 단가', 'Input Token Unit Price Amount', 'DECIMAL(12,6)', 'N', '', 'CK (0 이상)',
    '100만 토큰당'),
   ('OUTPUT_TOKEN_UNIT_PRICE_AMT', '출력 토큰 단가', 'Output Token Unit Price Amount', 'DECIMAL(12,6)', 'N', '', 'CK (0 이상)',
    '100만 토큰당'),
   ('CACHE_READ_TOKEN_UNIT_PRICE_AMT', '캐시 읽기 토큰 단가', 'Cache Read Token Unit Price Amount', 'DECIMAL(12,6)', 'N', '', 'CK (0 이상)',
    '100만 토큰당'),
   ('CACHE_WRITE_TOKEN_UNIT_PRICE_AMT', '캐시 쓰기 토큰 단가', 'Cache Write Token Unit Price Amount', 'DECIMAL(12,6)', 'N', '', 'CK (0 이상)',
    '100만 토큰당'),
   ('UNIT_PRICE_VERIFIED_DT', '단가 확인 일자', 'Unit Price Verified Date', 'DATE', 'N', '', '',
    '공식 요금표를 본 날'),
  ]),
  ('상한', [
   ('MODEL_CALL_LIMIT_CNT', '모델 호출 상한 수', 'Model Call Limit Count', 'INT', 'N', '', 'CK (1 이상)',
    '8, 가상 고객은 50'),
   ('TOOL_CALL_LIMIT_CNT', '도구 호출 상한 수', 'Tool Call Limit Count', 'INT', 'N', '', 'CK (0 이상)',
    '12'),
   ('CHILD_RUN_LIMIT_CNT', '자식 실행 상한 수', 'Child Run Limit Count', 'INT', 'N', '0', 'CK (테이블 수준)',
    '나누지 않는 에이전트는 0'),
   ('RUN_INPUT_TOKEN_LIMIT_CNT', '실행 누적 입력 토큰 상한 수', 'Run Input Token Limit Count', 'INT', 'N', '', 'CK (테이블 수준)',
    '가상 고객은 고객마다'),
   ('RUN_OUTPUT_TOKEN_LIMIT_CNT', '실행 누적 출력 토큰 상한 수', 'Run Output Token Limit Count', 'INT', 'N', '', 'CK (테이블 수준)',
    ''),
   ('REQUEST_INPUT_TOKEN_LIMIT_CNT', '요청 한 번의 입력 토큰 상한 수', 'Request Input Token Limit Count', 'INT', 'N', '', 'CK (테이블 수준)',
    '10만 미만 (AI-83-4)'),
   ('REQUEST_OUTPUT_TOKEN_LIMIT_CNT', '요청 한 번의 출력 토큰 상한 수', 'Request Output Token Limit Count', 'INT', 'N', '', 'CK (1 이상)',
    ''),
   ('MODEL_CALL_TIMEOUT_SECOND_CNT', '모델 호출 제한 시간(초)', 'Model Call Timeout Second Count', 'INT', 'N', '', 'CK (1 이상)',
    '60'),
   ('RUN_TIMEOUT_SECOND_CNT', '실행 제한 시간(초)', 'Run Timeout Second Count', 'INT', 'N', '', 'CK (1 이상)',
    '120, 가상 고객은 600'),
   ('RUN_COST_LIMIT_AMT', '실행 비용 상한 금액', 'Run Cost Limit Amount', 'DECIMAL(12,6)', 'N', '', 'CK (테이블 수준)',
    '접수할 때 예약하는 금액'),
  ]),
  ('사용 기간', [
   ('USE_STARTED_AT', '사용 시작 일시', 'Use Started At', 'DATETIME(6)', 'Y', '', 'CK (테이블 수준)',
    ''),
   ('USE_STARTED_BY_ADMIN_USER_ID', '사용 시작 관리자 식별 번호', 'Use Started By Administrator Identifier', 'BIGINT', 'Y', '', 'FK → `SYS_ADMIN_USER`',
    '최고 관리자'),
   ('USE_ENDED_AT', '사용 종료 일시', 'Use Ended At', 'DATETIME(6)', 'Y', '', 'CK (테이블 수준)',
    ''),
  ]),
 ],
 check=[
  "`CURRENCY_CD = 'USD'` (비용 통화는 달러, AI-88 A)",
  '`CHILD_RUN_LIMIT_CNT BETWEEN 0 AND 4` (AI-83-2 B)',
  '`RUN_INPUT_TOKEN_LIMIT_CNT BETWEEN 1 AND 120000 AND RUN_OUTPUT_TOKEN_LIMIT_CNT BETWEEN 1 AND 8000` (AI-83-4 B)',
  '`REQUEST_INPUT_TOKEN_LIMIT_CNT BETWEEN 1 AND 99999` (요청 한 번은 10만 토큰 미만, AI-83-4 B)',
  '`RUN_COST_LIMIT_AMT > 0` (접수할 때 예약하는 금액)',
  "`(AGENT_VERSION_STATUS_CD = 'REGISTERED' AND USE_STARTED_AT IS NULL AND USE_STARTED_BY_ADMIN_USER_ID IS NULL AND USE_ENDED_AT IS NULL) OR (AGENT_VERSION_STATUS_CD = 'IN_USE' AND USE_STARTED_AT IS NOT NULL AND USE_STARTED_BY_ADMIN_USER_ID IS NOT NULL AND USE_ENDED_AT IS NULL) OR (AGENT_VERSION_STATUS_CD = 'ENDED' AND USE_STARTED_AT IS NOT NULL AND USE_STARTED_BY_ADMIN_USER_ID IS NOT NULL AND USE_ENDED_AT IS NOT NULL AND USE_ENDED_AT >= USE_STARTED_AT)` (상태와 사용 기간, AI-82 A)",
  '[앱·검증] 사용을 시작한 버전의 내용을 고치지 않음 (매일 검증이 내용 해시로 대조)',
  '[앱·검증] 같은 에이전트의 마지막 버전과 내용 해시가 같으면 새로 등록하지 않음. 예전 내용으로 되돌릴 때는 새 버전을 만들어 사용 기간이 겹치거나 지워지지 않게 함',
 ],
 idx=[
  'UK `UK_SYS_AI_AGENT_VERSION_AI_AGENT_CD_AGENT_VER` (`AI_AGENT_CD`, `AGENT_VER`) (에이전트마다 버전 번호 하나)',
  "UK `UK_SYS_AI_AGENT_VERSION_IN_USE` ((CASE WHEN AGENT_VERSION_STATUS_CD = 'IN_USE' THEN AI_AGENT_CD END)) (에이전트마다 사용 중은 하나, AI-82 A)",
  'IX `IX_SYS_AI_AGENT_VERSION_USE_STARTED_BY_ADMIN_USER_ID` (`USE_STARTED_BY_ADMIN_USER_ID`) (FK)',
 ])

# ============================================================ AI 대화
table(t='SYS_AI_CONVERSATION', ko='AI 대화', en='AI Conversation',
 desc='이어 묻는 질문들의 묶음. 질문과 답은 두지 않는다. 자식 실행에는 대화가 없다. 실행이 모두 지워지면 함께 지운다.',
 basis='AI-1 B, 75 B, 81 A, 84 A, 86 A',
 pk='대리 PK `AI_CONVERSATION_ID` `AUTO_INCREMENT` (MY-1 A)',
 delete='실행이 모두 지워지면 같은 작업이 지운다. 회원 탈퇴가 확정되면 회원 연결을 끊는다',
 part='없음 (다른 행이 FK로 가리키거나 부모와 함께 지움, MY-7 A)', keep='마지막 실행과 같이 1년',
 cols=[
  ('식별', [
   ('AI_CONVERSATION_ID', 'AI 대화 식별 번호', 'AI Conversation Identifier', 'BIGINT', 'N', '', 'PK',
    ''),
   ('CONVERSATION_NO', '대화 번호', 'Conversation Number', 'VARCHAR(40)', 'N', '', 'UK (인덱스 행)',
    '짐작할 수 없는 무작위 값. 남의 것이면 404'),
  ]),
  ('이용자·에이전트', [
   ('AI_USER_TYPE_CD', '이용자 유형 코드', 'AI User Type Code', 'VARCHAR(20)', 'N', '', 'CK (값 목록)',
    '회원, 관리자 (AI-84 A, 86 A)'),
   ('MEMBER_ID', '회원 식별 번호', 'Member Identifier', 'BIGINT', 'Y', '', 'FK → `MBR_MEMBER`',
    '탈퇴 확정 때 비움'),
   ('ADMIN_USER_ID', '관리자 식별 번호', 'Administrator Identifier', 'BIGINT', 'Y', '', 'FK → `SYS_ADMIN_USER`',
    ''),
   ('AI_AGENT_CD', 'AI 에이전트 코드', 'AI Agent Code', 'VARCHAR(50)', 'N', '', 'CK (값 목록)',
    '대화 하나는 에이전트 하나'),
   ('SALES_CHANNEL_CD', '판매 채널 코드', 'Sales Channel Code', 'VARCHAR(20)', 'Y', '', 'CK (값 목록)',
    '고객이면 PC·모바일 웹·앱'),
  ]),
  ('시작한 곳', [
   ('START_SCREEN_FUNCTION_CD', '시작 화면 기능 코드', 'Start Screen Function Code', 'VARCHAR(50)', 'N', '', '',
    '대화를 연 화면'),
   ('START_TARGET_TABLE_NM', '시작 대상 테이블 이름', 'Start Target Table Name', 'VARCHAR(64)', 'Y', '', 'CK (테이블 수준)',
    '값 참조, FK 없음 (AI-1 B)'),
   ('START_TARGET_ROW_ID', '시작 대상 행 식별 번호', 'Start Target Row Identifier', 'BIGINT', 'Y', '', 'CK (테이블 수준)',
    '예: 보고 있던 상품'),
  ]),
  ('상태·시각', [
   ('AI_CONVERSATION_STATUS_CD', '대화 상태 코드', 'AI Conversation Status Code', 'VARCHAR(20)', 'N', "'OPEN'", 'CK (값 목록)',
    '열림, 닫힘'),
   ('STARTED_AT', '시작 일시', 'Started At', 'DATETIME(6)', 'N', '', '',
    ''),
   ('LAST_QUESTION_AT', '마지막 질문 일시', 'Last Question At', 'DATETIME(6)', 'N', '', '',
    ''),
   ('EXPIRES_AT', '이어 묻기 만료 일시', 'Expires At', 'DATETIME(6)', 'N', '', '',
    '지나면 새 대화로 시작'),
   ('CLOSED_AT', '닫힌 일시', 'Closed At', 'DATETIME(6)', 'Y', '', 'CK (테이블 수준)',
    ''),
   ('CLOSE_REASON_CD', '닫힌 사유 코드', 'Close Reason Code', 'VARCHAR(30)', 'Y', '', 'CK (값 목록)',
    '사용자, 만료, 회원 탈퇴, 권한 회수'),
  ]),
  ('집계·탈퇴', [
   ('QUESTION_CNT', '질문 수', 'Question Count', 'INT', 'N', '0', 'CK (0 이상)',
    '목록 표시와 대화 길이 제한'),
   ('MEMBER_UNLINKED_AT', '회원 연결 해제 일시', 'Member Unlinked At', 'DATETIME(6)', 'Y', '', 'CK (테이블 수준)',
    '탈퇴로 회원 칸을 비운 때'),
  ]),
 ],
 check=[
  "`(AI_USER_TYPE_CD = 'ADMIN' AND ADMIN_USER_ID IS NOT NULL AND MEMBER_ID IS NULL AND MEMBER_UNLINKED_AT IS NULL AND SALES_CHANNEL_CD IS NULL) OR (AI_USER_TYPE_CD = 'MEMBER' AND ADMIN_USER_ID IS NULL AND SALES_CHANNEL_CD IS NOT NULL AND (MEMBER_ID IS NULL) = (MEMBER_UNLINKED_AT IS NOT NULL))` (회원은 탈퇴로 연결을 끊은 때만 비움, AI-84 A)",
  "`(AI_CONVERSATION_STATUS_CD = 'OPEN' AND CLOSED_AT IS NULL AND CLOSE_REASON_CD IS NULL) OR (AI_CONVERSATION_STATUS_CD = 'CLOSED' AND CLOSED_AT IS NOT NULL AND CLOSE_REASON_CD IS NOT NULL)` (닫힌 일시와 사유)",
  '`(START_TARGET_TABLE_NM IS NULL) = (START_TARGET_ROW_ID IS NULL)` (함께 있거나 함께 없음, AI-1 B)',
  '[앱·검증] 실행의 이용자가 대화의 이용자와 같음 (앱 검사 + 매일 검증)',
 ],
 idx=[
  'UK `UK_SYS_AI_CONVERSATION_CONVERSATION_NO` (`CONVERSATION_NO`) (화면이 쓰는 번호)',
  'IX `IX_SYS_AI_CONVERSATION_MEMBER_ID_LAST_QUESTION_AT` (`MEMBER_ID`, `LAST_QUESTION_AT`) (FK, 내 대화)',
  'IX `IX_SYS_AI_CONVERSATION_ADMIN_USER_ID_LAST_QUESTION_AT` (`ADMIN_USER_ID`, `LAST_QUESTION_AT`) (FK, 내 대화)',
 ])

# ============================================================ AI 실행
table(t='SYS_AI_RUN', ko='AI 실행', en='AI Run',
 desc='질문 하나 = 1행. 질문과 답의 본문은 이 테이블에만 있다. 본문은 30일 뒤 비우고 행은 1년 뒤 지운다 (AI-75 B, 80 A).',
 basis='AI-1 B, 75 B, 77 B, 78 B, 80 A, 83-3 B, 91 B',
 pk='대리 PK `AI_RUN_ID` `AUTO_INCREMENT` (MY-1 A)',
 delete='파기 작업이 접수 1년 뒤 도구 호출 → 모델 호출 → 자식 실행 → 실행 순서로 지운다. 본문과 내용 해시는 30일 뒤 NULL, 회원 탈퇴가 확정되면 바로 NULL (AI-80 A)',
 part='없음 (다른 행이 FK로 가리키거나 부모와 함께 지움, MY-7 A)', keep='본문 30일, 행 1년 (정책값)',
 pii=True, pii_nn=True,  # 보유 사유·기산일·만료일은 접수할 때 모두 채운다
 cols=[
  ('식별·관계', [
   ('AI_RUN_ID', 'AI 실행 식별 번호', 'AI Run Identifier', 'BIGINT', 'N', '', 'PK',
    ''),
   ('RUN_NO', '실행 번호', 'Run Number', 'VARCHAR(40)', 'N', '', 'UK (인덱스 행)',
    '화면이 쓰는 무작위 값'),
   ('AI_CONVERSATION_ID', 'AI 대화 식별 번호', 'AI Conversation Identifier', 'BIGINT', 'Y', '', 'FK → `SYS_AI_CONVERSATION`',
    '이어 묻지 않는 실행과 자식은 없음'),
   ('PARENT_AI_RUN_ID', '부모 AI 실행 식별 번호', 'Parent AI Run Identifier', 'BIGINT', 'Y', '', '복합 FK, UK (인덱스 행)',
    '자식 실행만'),
   ('CHILD_SN', '자식 순번', 'Child Sequence', 'INT', 'N', '0', 'UK (인덱스 행), CK (테이블 수준)',
    '보통 실행 0, 자식은 1부터'),
   ('PARENT_CHILD_SN', '부모의 자식 순번', 'Parent Child Sequence', 'INT', 'Y', '', '생성 컬럼 (STORED)',
    '`CASE WHEN PARENT_AI_RUN_ID IS NOT NULL THEN 0 END`. 부모가 있으면 늘 0. 자식의 자식을 막는 데만 씀'),
   ('AI_AGENT_VERSION_ID', 'AI 에이전트 버전 식별 번호', 'AI Agent Version Identifier', 'BIGINT', 'N', '', 'FK → `SYS_AI_AGENT_VERSION`',
    '접수 때 정하고 바꾸지 않음'),
  ]),
  ('이용자·요청', [
   ('AI_USER_TYPE_CD', '이용자 유형 코드', 'AI User Type Code', 'VARCHAR(20)', 'N', '', 'CK (값 목록)',
    '회원, 관리자'),
   ('MEMBER_ID', '회원 식별 번호', 'Member Identifier', 'BIGINT', 'Y', '', 'FK → `MBR_MEMBER`, UK (인덱스 행)',
    '탈퇴 확정 때 비움'),
   ('ADMIN_USER_ID', '관리자 식별 번호', 'Administrator Identifier', 'BIGINT', 'Y', '', 'FK → `SYS_ADMIN_USER`, UK (인덱스 행)',
    ''),
   ('REQUEST_KEY_VAL', '요청 키', 'Request Key Value', 'VARCHAR(64)', 'Y', '', 'UK (인덱스 행)',
    '같은 요청 두 번을 막음. 자식은 없음'),
   ('REQUEST_CONTENT_HASH', '요청 내용 해시', 'Request Content Hash', 'BINARY(32)', 'Y', '', 'CK (테이블 수준)',
    '질문이 들어가 HMAC. 본문과 함께 지움'),
   ('HASH_KEY_VER', '해시 키 버전', 'Hash Key Version', 'VARCHAR(10)', 'Y', '', 'CK (테이블 수준)',
    ''),
  ]),
  ('화면·대상', [
   ('SCREEN_FUNCTION_CD', '화면 기능 코드', 'Screen Function Code', 'VARCHAR(50)', 'Y', '', '',
    '질문한 화면. 자식은 없음'),
   ('TARGET_TABLE_NM', '대상 테이블 이름', 'Target Table Name', 'VARCHAR(64)', 'Y', '', 'CK (테이블 수준)',
    '값 참조 (AI-1 B)'),
   ('TARGET_ROW_ID', '대상 행 식별 번호', 'Target Row Identifier', 'BIGINT', 'Y', '', 'CK (테이블 수준)',
    '예: 보고 있던 가격 변경 요청'),
  ]),
  ('상태·시각', [
   ('AI_RUN_STATUS_CD', '실행 상태 코드', 'AI Run Status Code', 'VARCHAR(30)', 'N', "'ACCEPTED'", 'IX, CK (값 목록)',
    '접수, 실행 중, 성공, 일부 성공, 실패, 취소'),
   ('FAILURE_REASON_CD', '실패 사유 코드', 'Failure Reason Code', 'VARCHAR(30)', 'Y', '', 'CK (값 목록)',
    '12개'),
   ('PROGRESS_STEP_CD', '진행 단계 코드', 'Progress Step Code', 'VARCHAR(50)', 'Y', '', '',
    '화면의 "조회하는 중" 문구'),
   ('ACCEPTED_AT', '접수 일시', 'Accepted At', 'DATETIME(6)', 'N', '', 'IX',
    '하루 한도와 1년 보관의 기준'),
   ('STARTED_AT', '시작 일시', 'Started At', 'DATETIME(6)', 'Y', '', 'CK (테이블 수준)',
    '제한 시간은 여기서부터'),
   ('ENDED_AT', '종료 일시', 'Ended At', 'DATETIME(6)', 'Y', '', 'CK (테이블 수준)',
    ''),
   ('EXPIRES_AT', '만료 일시', 'Expires At', 'DATETIME(6)', 'N', '', 'IX',
    '호출마다 늘림. 지나면 서버 중단으로 닫음'),
   ('CANCEL_REQUESTED_AT', '취소 요청 일시', 'Cancel Requested At', 'DATETIME(6)', 'Y', '', '',
    ''),
  ]),
  ('비용', [
   ('AI_BUDGET_TYPE_CD', '예산 구분 코드', 'AI Budget Type Code', 'VARCHAR(20)', 'N', '', 'IX, CK (값 목록)',
    '고객, 관리자, 시험. 하루 한도의 몫'),
   ('EXPECTED_COST_AMT', '예상 비용', 'Expected Cost Amount', 'DECIMAL(12,6)', 'N', '0', 'CK (0 이상)',
    '이 행이 책임지는 최대 금액. 접수 때 예약'),
   ('ACTUAL_COST_AMT', '실제 비용', 'Actual Cost Amount', 'DECIMAL(12,6)', 'N', '0', 'CK (0 이상)',
    '이 행이 책임지는 실제 금액'),
  ]),
  ('본문', [
   ('QUESTION_ENC', '질문 본문 (암호문)', 'Question Ciphertext', 'VARBINARY(3029)', 'Y', '', 'CK (테이블 수준)',
    '1,000자(화면 상한). 30일 뒤 NULL'),
   ('ANSWER_ENC', '답 본문 (암호문)', 'Answer Ciphertext', 'LONGBLOB', 'Y', '', 'CK (테이블 수준)',
    '답 JSON 전체. 30일 뒤 NULL'),
  ]),
 ],
 check=[
  '`(CHILD_SN = 0 AND PARENT_AI_RUN_ID IS NULL AND REQUEST_KEY_VAL IS NOT NULL) OR (CHILD_SN >= 1 AND PARENT_AI_RUN_ID IS NOT NULL AND REQUEST_KEY_VAL IS NULL AND AI_CONVERSATION_ID IS NULL)` (보통 실행과 자식 실행의 모양, AI-78 B)',
  "`(AI_USER_TYPE_CD = 'ADMIN' AND ADMIN_USER_ID IS NOT NULL AND MEMBER_ID IS NULL) OR (AI_USER_TYPE_CD = 'MEMBER' AND ADMIN_USER_ID IS NULL AND (MEMBER_ID IS NOT NULL OR PII_PURGED_AT IS NOT NULL))` (회원은 본문을 파기한 때만 비움, AI-80 A·84 A)",
  "`(AI_BUDGET_TYPE_CD = 'CUSTOMER') = (AI_USER_TYPE_CD = 'MEMBER')` (고객 몫은 회원만, AI-83-3 B)",
  "`(AI_RUN_STATUS_CD IN ('SUCCEEDED', 'PARTIALLY_SUCCEEDED', 'FAILED', 'CANCELED')) = (ENDED_AT IS NOT NULL)` (종료 상태와 종료 일시)",
  "`(AI_RUN_STATUS_CD = 'FAILED') = (FAILURE_REASON_CD IS NOT NULL)` (실패와 실패 사유)",
  "`AI_RUN_STATUS_CD NOT IN ('RUNNING', 'SUCCEEDED', 'PARTIALLY_SUCCEEDED') OR STARTED_AT IS NOT NULL` (시작한 실행의 시작 일시)",
  '`PII_PURGED_AT IS NULL OR (QUESTION_ENC IS NULL AND ANSWER_ENC IS NULL AND REQUEST_CONTENT_HASH IS NULL)` (파기하면 본문과 내용 해시가 모두 없음, AI-80 A)',
  '`(REQUEST_CONTENT_HASH IS NULL) = (HASH_KEY_VER IS NULL)` (함께 있거나 함께 없음)',
  '`(TARGET_TABLE_NM IS NULL) = (TARGET_ROW_ID IS NULL)` (함께 있거나 함께 없음, AI-1 B)',
  '[앱·검증] 상태는 이전 상태를 조건으로 한 UPDATE로만 바꿈',
  '[앱·검증] 오늘 쓴 돈 = 끝난 행은 실제 비용, 아니면 예상 비용의 합. 접수를 한 줄로 세우고 확인함',
  '[앱·검증] 한 사람 동시 1건과 하루 횟수: 정책값이라 접수 때 확인',
  '[앱·검증] 부모와 자식의 실제 비용 합 = 그 아래 모든 모델 호출 비용의 합 (매일 검증). 표시·광고 점검은 부모가 전부 갖고 자식은 0, 가상 고객은 자식이 갖고 부모는 0 (AI-91 B)',
  '[앱·검증] 30일 지난 본문 0건, 탈퇴 회원 본문 0건 (매일 검증)',
 ],
 idx=[
  'UK `UK_SYS_AI_RUN_RUN_NO` (`RUN_NO`) (화면이 쓰는 번호)',
  'UK `UK_SYS_AI_RUN_MEMBER_ID_REQUEST_KEY_VAL` (`MEMBER_ID`, `REQUEST_KEY_VAL`) (같은 요청 두 번을 막음, AI-77 B)',
  'UK `UK_SYS_AI_RUN_ADMIN_USER_ID_REQUEST_KEY_VAL` (`ADMIN_USER_ID`, `REQUEST_KEY_VAL`) (같은 요청 두 번을 막음, AI-77 B)',
  'UK `UK_SYS_AI_RUN_PARENT_AI_RUN_ID_CHILD_SN` (`PARENT_AI_RUN_ID`, `CHILD_SN`) (부모 안 자식 순번)',
  'UK `UK_SYS_AI_RUN_AI_RUN_ID_CHILD_SN` (`AI_RUN_ID`, `CHILD_SN`) (부모 복합 FK가 가리킴)',
  'IX `IX_SYS_AI_RUN_PARENT_AI_RUN_ID_PARENT_CHILD_SN` (`PARENT_AI_RUN_ID`, `PARENT_CHILD_SN`) (복합 자기 FK → `SYS_AI_RUN` (`AI_RUN_ID`, `CHILD_SN`): 부모의 자식 순번이 0이라 자식은 부모가 될 수 없음, AI-78 B)',
  'IX `IX_SYS_AI_RUN_AI_CONVERSATION_ID` (`AI_CONVERSATION_ID`) (FK)',
  'IX `IX_SYS_AI_RUN_AI_AGENT_VERSION_ID` (`AI_AGENT_VERSION_ID`) (FK)',
  'IX `IX_SYS_AI_RUN_AI_BUDGET_TYPE_CD_ACCEPTED_AT` (`AI_BUDGET_TYPE_CD`, `ACCEPTED_AT`) (하루 한도 합계, AI-83-3 B)',
  'IX `IX_SYS_AI_RUN_AI_RUN_STATUS_CD_EXPIRES_AT` (`AI_RUN_STATUS_CD`, `EXPIRES_AT`) (만료된 실행 정리)',
  'IX `IX_SYS_AI_RUN_MEMBER_ID_ACCEPTED_AT` (`MEMBER_ID`, `ACCEPTED_AT`) (하루 횟수)',
  'IX `IX_SYS_AI_RUN_ADMIN_USER_ID_ACCEPTED_AT` (`ADMIN_USER_ID`, `ACCEPTED_AT`) (하루 횟수)',
  'IX `IX_SYS_AI_RUN_ACCEPTED_AT` (`ACCEPTED_AT`) (1년 지난 행 삭제)',
  'IX `IX_SYS_AI_RUN_PII_PURGED_AT_PII_RETENTION_END_DT` (`PII_PURGED_AT`, `PII_RETENTION_END_DT`) (30일 지난 본문 파기)',
 ])

# ============================================================ AI 모델 호출
table(t='SYS_AI_MODEL_CALL', ko='AI 모델 호출', en='AI Model Call',
 desc='모델을 실제로 부를 때마다 1행. 부르기 바로 전에 넣고 끝나면 고친다. 요청과 답의 글은 두지 않는다.',
 basis='AI-75 B, 83-4 B, 85 B, 88 A, 90 B',
 pk='대리 PK `AI_MODEL_CALL_ID` `AUTO_INCREMENT` (MY-1 A)',
 delete='실행 행과 함께 지운다',
 part='없음 (다른 행이 FK로 가리키거나 부모와 함께 지움, MY-7 A)', keep='실행과 같음 (1년)',
 cols=[
  ('식별·순서', [
   ('AI_MODEL_CALL_ID', 'AI 모델 호출 식별 번호', 'AI Model Call Identifier', 'BIGINT', 'N', '', 'PK',
    ''),
   ('AI_RUN_ID', 'AI 실행 식별 번호', 'AI Run Identifier', 'BIGINT', 'N', '', 'FK → `SYS_AI_RUN`, UK (인덱스 행)',
    ''),
   ('CALL_SN', '실행 안 호출 순번', 'Call Sequence', 'INT', 'N', '', 'UK (인덱스 행), CK (1 이상)',
    '모델·도구 호출이 번호 하나를 이어 씀'),
   ('MODEL_TURN_SN', '모델 차례 순번', 'Model Turn Sequence', 'INT', 'N', '', 'UK (인덱스 행), CK (1 이상)',
    '몇 번째 단계인지. 다시 불러도 같은 차례'),
   ('RETRY_OF_AI_MODEL_CALL_ID', '다시 부른 원래 호출 식별 번호', 'Retry Of AI Model Call Identifier', 'BIGINT', 'Y', '', '복합 FK',
    '재시도일 때만'),
   ('ATTEMPT_SN', '시도 차수', 'Attempt Sequence', 'INT', 'N', '1', 'UK (인덱스 행), CK (테이블 수준)',
    '재시도는 1번까지 (AI-85 B)'),
  ]),
  ('업체 응답', [
   ('RESPONDED_MODEL_NM', '답한 모델 이름', 'Responded Model Name', 'VARCHAR(100)', 'Y', '', '',
    '업체가 돌려준 값'),
   ('VENDOR_REQUEST_NO', '업체 요청 번호', 'Vendor Request Number', 'VARCHAR(100)', 'Y', '', '',
    '업체에 문의할 때'),
  ]),
  ('상태·시각', [
   ('MODEL_CALL_STATUS_CD', '모델 호출 상태 코드', 'Model Call Status Code', 'VARCHAR(20)', 'N', "'REQUESTED'", 'CK (값 목록)',
    '요청, 성공, 실패'),
   ('STOP_REASON_CD', '답이 끝난 사유 코드', 'Stop Reason Code', 'VARCHAR(20)', 'Y', '', 'CK (값 목록)',
    '정상, 도구 요청, 길이 상한, 거절'),
   ('FAILURE_REASON_CD', '실패 사유 코드', 'Failure Reason Code', 'VARCHAR(30)', 'Y', '', 'CK (값 목록)',
    '10개'),
   ('VENDOR_RESULT_CODE_RAW_VAL', '업체 응답 코드 원래 값', 'Vendor Result Code Raw Value', 'VARCHAR(50)', 'Y', '', '',
    '오류 글은 저장하지 않음'),
   ('PERMIT_WAIT_MILLISECOND_CNT', '허가 대기 시간(밀리초)', 'Permit Wait Millisecond Count', 'INT', 'N', '0', 'CK (0 이상)',
    '느린 까닭이 우리 대기인지 업체인지 가름'),
   ('REQUESTED_AT', '요청 일시', 'Requested At', 'DATETIME(6)', 'N', '', '',
    ''),
   ('RESPONDED_AT', '응답 일시', 'Responded At', 'DATETIME(6)', 'Y', '', 'CK (테이블 수준)',
    '실패했거나 중단된 때도 넣음'),
  ]),
  ('사용량·비용', [
   ('INPUT_TOKEN_CNT', '입력 토큰 수', 'Input Token Count', 'INT', 'N', '', 'CK (0 이상)',
    '시작 때 상한값, 답이 오면 실제 값'),
   ('OUTPUT_TOKEN_CNT', '출력 토큰 수', 'Output Token Count', 'INT', 'N', '', 'CK (0 이상)',
    '위와 같음'),
   ('CACHE_READ_TOKEN_CNT', '캐시 읽기 토큰 수', 'Cache Read Token Count', 'INT', 'N', '0', 'CK (0 이상)',
    ''),
   ('CACHE_WRITE_TOKEN_CNT', '캐시 쓰기 토큰 수', 'Cache Write Token Count', 'INT', 'N', '0', 'CK (0 이상)',
    ''),
   ('USAGE_VERIFIED_YN', '사용량 확인 여부', 'Usage Verified Flag', 'CHAR(1)', 'N', "'N'", 'CK (Y/N)',
    'N이면 상한값으로 적은 추정'),
   ('COST_AMT', '비용', 'Cost Amount', 'DECIMAL(12,6)', 'N', '', 'CK (0 이상)',
    '토큰 4종 × 버전 단가를 더한 뒤 6자리 올림'),
  ]),
 ],
 check=[
  '`(ATTEMPT_SN = 1 AND RETRY_OF_AI_MODEL_CALL_ID IS NULL) OR (ATTEMPT_SN = 2 AND RETRY_OF_AI_MODEL_CALL_ID IS NOT NULL)` (재시도는 1번까지, AI-85 B)',
  "`(MODEL_CALL_STATUS_CD = 'REQUESTED') = (RESPONDED_AT IS NULL)` (끝나면 응답 일시)",
  "`(MODEL_CALL_STATUS_CD = 'FAILED') = (FAILURE_REASON_CD IS NOT NULL)` (실패와 실패 사유)",
  "`MODEL_CALL_STATUS_CD <> 'SUCCEEDED' OR (STOP_REASON_CD IS NOT NULL AND USAGE_VERIFIED_YN = 'Y')` (성공이면 끝난 사유와 실제 사용량)",
  '[앱·검증] 시작할 때 토큰과 비용에 상한값을 먼저 적음. 도중에 서버가 꺼져도 쓴 돈이 적게 잡히지 않음. 재시도 행도 같음 (3번 확인)',
  '[앱·검증] 비용 재계산 (매일 검증). 사용량 확인 Y: 토큰 4종 × 각 단가. N: 입력 토큰 × (입력·캐시 읽기·캐시 쓰기 가운데 가장 비싼 단가) + 출력 토큰 × 출력 단가. 호출마다 6자리 올림',
 ],
 idx=[
  'UK `UK_SYS_AI_MODEL_CALL_AI_RUN_ID_CALL_SN` (`AI_RUN_ID`, `CALL_SN`) (실행 안 순번)',
  'UK `UK_SYS_AI_MODEL_CALL_AI_MODEL_CALL_ID_AI_RUN_ID` (`AI_MODEL_CALL_ID`, `AI_RUN_ID`) (복합 FK가 가리킴)',
  'UK `UK_SYS_AI_MODEL_CALL_AI_RUN_ID_MODEL_TURN_SN_ATTEMPT_SN` (`AI_RUN_ID`, `MODEL_TURN_SN`, `ATTEMPT_SN`) (같은 차례를 두 번 부르지 않음, AI-90 B)',
  'IX `IX_SYS_AI_MODEL_CALL_RETRY_OF_AI_MODEL_CALL_ID_AI_RUN_ID` (`RETRY_OF_AI_MODEL_CALL_ID`, `AI_RUN_ID`) (복합 자기 FK → `SYS_AI_MODEL_CALL` (`AI_MODEL_CALL_ID`, `AI_RUN_ID`): 같은 실행의 호출만)',
 ])

# ============================================================ AI 도구 호출
table(t='SYS_AI_TOOL_CALL', ko='AI 도구 호출', en='AI Tool Call',
 desc='도구를 부를 때마다 1행. 권한 관문에서 거절된 것도 남긴다. 조회 결과 전체는 두지 않는다 (AI-3 C).',
 basis='AI-2 C, 3 C, 4 B, 75 B, 76 A',
 pk='대리 PK `AI_TOOL_CALL_ID` `AUTO_INCREMENT` (MY-1 A)',
 delete='실행 행과 함께 지운다',
 part='없음 (다른 행이 FK로 가리키거나 부모와 함께 지움, MY-7 A)', keep='실행과 같음 (1년)',
 cols=[
  ('식별·순서', [
   ('AI_TOOL_CALL_ID', 'AI 도구 호출 식별 번호', 'AI Tool Call Identifier', 'BIGINT', 'N', '', 'PK',
    ''),
   ('AI_RUN_ID', 'AI 실행 식별 번호', 'AI Run Identifier', 'BIGINT', 'N', '', 'FK → `SYS_AI_RUN`, UK (인덱스 행)',
    ''),
   ('CALL_SN', '실행 안 호출 순번', 'Call Sequence', 'INT', 'N', '', 'UK (인덱스 행), CK (1 이상)',
    '모델 호출과 이어 씀'),
   ('AI_MODEL_CALL_ID', '요청한 AI 모델 호출 식별 번호', 'AI Model Call Identifier', 'BIGINT', 'Y', '', '복합 FK, UK (인덱스 행)',
    '코드가 직접 부르면 없음'),
   ('REPLY_CALL_SN', '답 안의 호출 순서', 'Reply Call Sequence', 'INT', 'Y', '', 'CK (1 이상)',
    '모델이 답에 적은 차례'),
   ('MODEL_CALL_REF_VAL', '모델이 준 호출 번호', 'Model Call Reference Value', 'VARCHAR(100)', 'Y', '', 'UK (인덱스 행)',
    ''),
  ]),
  ('도구·권한', [
   ('TOOL_CD', '도구 코드', 'Tool Code', 'VARCHAR(50)', 'N', '', 'CK (테이블 수준)',
    '목록에 없는 도구 이름은 적지 않고 UNKNOWN'),
   ('AI_EXECUTION_LEVEL_CD', 'AI 실행 수준 코드', 'AI Execution Level Code', 'VARCHAR(30)', 'Y', '', 'CK (값 목록)',
    '조회, 분석, 제안, 승인 뒤 실행. 자동 실행은 DB가 막음 (AI-4 B). 없는 도구만 비움'),
   ('MENU_CD', '메뉴 코드', 'Menu Code', 'VARCHAR(50)', 'Y', '', '',
    '확인한 권한. 공개 자료는 없음'),
   ('PERMISSION_ACTION_CD', '권한 동작 코드', 'Permission Action Code', 'VARCHAR(20)', 'Y', '', 'CK (값 목록)',
    '메뉴와 함께 있음'),
   ('REJECTION_REASON_CD', '거절 사유 코드', 'Rejection Reason Code', 'VARCHAR(30)', 'Y', '', 'CK (값 목록)',
    '이용자, 없는 도구, 인자, 권한, 담당 범위'),
   ('APPLIED_SCOPE_JSON', '적용한 담당 범위', 'Applied Scope JSON', 'JSON', 'Y', '', '',
    '전체 여부, 창고·브랜드 번호'),
   ('PARAMETER_JSON', '인자', 'Parameter JSON', 'JSON', 'Y', '', 'CK (테이블 수준)',
    '코드·번호·기간만. 검사 전에는 없음'),
   ('FREE_TEXT_CHARACTER_CNT', '자유 글 인자 글자 수', 'Free Text Character Count', 'INT', 'Y', '', 'CK (0 이상)',
    '글 대신 길이만'),
  ]),
  ('상태·시각', [
   ('TOOL_CALL_STATUS_CD', '도구 호출 상태 코드', 'Tool Call Status Code', 'VARCHAR(20)', 'N', "'RUNNING'", 'CK (값 목록)',
    '실행 중, 성공, 실패, 거절'),
   ('FAILURE_REASON_CD', '실패 사유 코드', 'Failure Reason Code', 'VARCHAR(30)', 'Y', '', 'CK (값 목록)',
    '지금 바쁨, 조회 실패, 중단'),
   ('STARTED_AT', '시작 일시', 'Started At', 'DATETIME(6)', 'N', '', '',
    ''),
   ('ENDED_AT', '종료 일시', 'Ended At', 'DATETIME(6)', 'Y', '', 'CK (테이블 수준)',
    ''),
  ]),
  ('결과·근거', [
   ('RESULT_CNT', '결과 건수', 'Result Count', 'INT', 'Y', '', 'CK (0 이상)',
    '조건에 맞는 전체 건수'),
   ('SENT_CHARACTER_CNT', '모델에 보낸 글자 수', 'Sent Character Count', 'INT', 'Y', '', 'CK (0 이상)',
    '비용이 커진 까닭을 찾음'),
   ('RESULT_TRUNCATED_YN', '결과 잘림 여부', 'Result Truncated Flag', 'CHAR(1)', 'N', "'N'", 'CK (Y/N)',
    '줄 수 상한에 걸림'),
   ('QUERY_BASE_AT', '자료 기준 일시', 'Query Base At', 'DATETIME(6)', 'Y', '', '',
    '답에 "몇 시 기준"으로 보임'),
   ('EVIDENCE_JSON', '근거', 'Evidence JSON', 'JSON', 'Y', '', 'CK (테이블 수준)',
    '답에 쓴 줄만: 테이블, 행 번호, 행 버전, 값 (AI-2 C). 실행이 끝나는 트랜잭션에서 이미 끝난 이 행에 적음'),
  ]),
 ],
 check=[
  "`TOOL_CD = 'UNKNOWN' OR REGEXP_LIKE(TOOL_CD, '^[a-z][a-z0-9_]{1,49}$', 'c')` (목록에 없는 도구는 UNKNOWN)",
  "`(AI_EXECUTION_LEVEL_CD IS NULL) = (TOOL_CD = 'UNKNOWN')` (없는 도구만 실행 수준이 없음)",
  "`TOOL_CD <> 'UNKNOWN' OR (TOOL_CALL_STATUS_CD <> 'SUCCEEDED' AND (REJECTION_REASON_CD IS NULL OR REJECTION_REASON_CD = 'TOOL'))` (없는 도구는 성공할 수 없음)",
  '`(AI_MODEL_CALL_ID IS NULL) = (REPLY_CALL_SN IS NULL) AND (AI_MODEL_CALL_ID IS NULL) = (MODEL_CALL_REF_VAL IS NULL)` (코드가 직접 부르면 셋 다 없음)',
  '`(MENU_CD IS NULL) = (PERMISSION_ACTION_CD IS NULL)` (함께 있거나 함께 없음, AI-76 A)',
  "`(TOOL_CALL_STATUS_CD = 'RUNNING') = (ENDED_AT IS NULL)` (끝나면 종료 일시)",
  "`(TOOL_CALL_STATUS_CD = 'FAILED') = (FAILURE_REASON_CD IS NOT NULL)` (실패와 실패 사유)",
  "`(TOOL_CALL_STATUS_CD = 'REJECTED') = (REJECTION_REASON_CD IS NOT NULL)` (거절과 거절 사유)",
  "`TOOL_CALL_STATUS_CD <> 'SUCCEEDED' OR (PARAMETER_JSON IS NOT NULL AND RESULT_CNT IS NOT NULL)` (성공이면 인자와 결과 건수)",
  "`EVIDENCE_JSON IS NULL OR (JSON_TYPE(EVIDENCE_JSON) = 'ARRAY' AND JSON_LENGTH(EVIDENCE_JSON) <= 50)` (근거는 50줄까지, AI-2 C)",
  '[앱·검증] 모델 호출과 도구 호출의 순번이 서로 겹치지 않음 (매일 검증)',
  '[앱·검증] 끝난 실행에 실행 중인 호출이 남지 않음 (매일 검증)',
  '[앱·검증] 근거와 인자에 이름·연락처·주소가 없음: 도구가 돌려줄 칸을 정해 두어 막음',
 ],
 idx=[
  'UK `UK_SYS_AI_TOOL_CALL_AI_RUN_ID_CALL_SN` (`AI_RUN_ID`, `CALL_SN`) (실행 안 순번)',
  'UK `UK_SYS_AI_TOOL_CALL_AI_MODEL_CALL_ID_MODEL_CALL_REF_VAL` (`AI_MODEL_CALL_ID`, `MODEL_CALL_REF_VAL`) (같은 도구 호출 두 번을 막음)',
  'IX `IX_SYS_AI_TOOL_CALL_AI_MODEL_CALL_ID_AI_RUN_ID` (`AI_MODEL_CALL_ID`, `AI_RUN_ID`) (복합 FK → `SYS_AI_MODEL_CALL` (`AI_MODEL_CALL_ID`, `AI_RUN_ID`): 다른 실행의 호출을 가리킬 수 없음)',
 ])

TABLE_GROUPS = [
 ('설정', ['SYS_AI_AGENT_VERSION']),
 ('대화·실행', ['SYS_AI_CONVERSATION', 'SYS_AI_RUN']),
 ('호출', ['SYS_AI_MODEL_CALL', 'SYS_AI_TOOL_CALL']),
]

# 코드 값: (코드, 한글, 영문, 설명, 정렬). 실패 사유는 테이블마다 다르다(CODES_BY_TABLE)
def vals(*v): return [(a, b, c, d, i) for i, (a, b, c, d) in enumerate(v, 1)]
G = {
 'AI_AGENT': vals(('OPERATIONS_ASSISTANT', '운영 도우미', 'Operations Assistant', ''), ('DAILY_CHECK_EXPLAINER', '매일 검증 해설', 'Daily Check Explainer', ''), ('DESIGN_DOC', '설계 문서', 'Design Doc', ''), ('SALES_ANALYST', '매출 분석', 'Sales Analyst', ''), ('PRODUCT_FINDER', '상품 찾기', 'Product Finder', ''), ('SIZE_HELPER', '사이즈', 'Size Helper', ''), ('PRODUCT_DRAFT', '상품 등록 초안', 'Product Draft', ''), ('PRICE_REVIEW', '가격 결재', 'Price Review', ''), ('AD_LABEL_REVIEW', '표시·광고 점검', 'Ad Label Review', ''), ('VIRTUAL_CUSTOMER', '가상 고객', 'Virtual Customer', ''),
  ('VOICE_SHOPPING', '음성 쇼핑·주문', 'Voice Shopping', ''), ('IMAGE_PRODUCT_FINDER', '이미지 상품 검색', 'Image Product Finder', ''), ('STYLIST', '스타일리스트', 'Stylist', ''),
  ('BUSINESS_SIMULATOR', '경영 시뮬레이터', 'Business Simulator', ''), ('OPERATIONS_MEETING', '운영 회의실', 'Operations Meeting', '')),
 'AI_AGENT_VERSION_STATUS': vals(('REGISTERED', '등록', 'Registered', ''), ('IN_USE', '사용 중', 'In Use', ''), ('ENDED', '사용 종료', 'Ended', '')),
 'AI_USER_TYPE': vals(('MEMBER', '회원', 'Member', ''), ('ADMIN', '관리자', 'Admin', '')),
 'AI_BUDGET_TYPE': vals(('CUSTOMER', '고객', 'Customer', ''), ('ADMIN', '관리자', 'Admin', ''), ('TEST', '시험', 'Test', '')),
 'AI_CONVERSATION_STATUS': vals(('OPEN', '열림', 'Open', ''), ('CLOSED', '닫힘', 'Closed', '')),
 'AI_CONVERSATION_CLOSE_REASON': vals(('USER_CLOSED', '사용자', 'User Closed', ''), ('EXPIRED', '만료', 'Expired', ''), ('MEMBER_WITHDRAWN', '회원 탈퇴', 'Member Withdrawn', ''), ('ACCESS_REVOKED', '권한 회수', 'Access Revoked', '')),
 'AI_RUN_STATUS': vals(('ACCEPTED', '접수', 'Accepted', ''), ('RUNNING', '실행 중', 'Running', ''), ('SUCCEEDED', '성공', 'Succeeded', ''), ('PARTIALLY_SUCCEEDED', '일부 성공', 'Partially Succeeded', ''), ('FAILED', '실패', 'Failed', ''), ('CANCELED', '취소', 'Canceled', '')),
 'AI_RUN_FAILURE_REASON': vals(('MODEL_ERROR', '모델 오류', 'Model Error', ''), ('MODEL_REFUSED', '모델 거절', 'Model Refused', ''), ('ANSWER_CUT', '답이 끊김', 'Answer Cut', ''), ('BAD_REPLY', '형식 오류', 'Bad Reply', ''), ('TIMEOUT', '시간 초과', 'Timeout', ''), ('CALL_LIMIT', '호출 수 상한', 'Call Limit', ''), ('TOKEN_LIMIT', '토큰 상한', 'Token Limit', ''), ('COST_LIMIT', '비용 상한', 'Cost Limit', ''), ('SPEND_LIMIT', '업체 지출 한도', 'Spend Limit', ''), ('SUBJECT_REVOKED', '권한 회수', 'Subject Revoked', ''), ('SERVER_STOPPED', '서버 중단', 'Server Stopped', ''), ('INTERNAL', '내부 오류', 'Internal', '')),
 'AI_MODEL_CALL_STATUS': vals(('REQUESTED', '요청', 'Requested', ''), ('SUCCEEDED', '성공', 'Succeeded', ''), ('FAILED', '실패', 'Failed', '')),
 'AI_MODEL_STOP_REASON': vals(('END', '정상', 'End', ''), ('TOOL_USE', '도구 요청', 'Tool Use', ''), ('LENGTH', '길이 상한', 'Length', ''), ('REFUSED', '거절', 'Refused', '')),
 'AI_MODEL_CALL_FAILURE_REASON': vals(('RATE_LIMIT', '속도 제한', 'Rate Limit', ''), ('OVERLOADED', '과부하', 'Overloaded', ''), ('CONNECTION', '연결 끊김', 'Connection', ''), ('SERVER_ERROR', '업체 오류', 'Server Error', ''), ('TIMEOUT', '시간 초과', 'Timeout', ''), ('SPEND_LIMIT', '지출 한도', 'Spend Limit', ''), ('REFUSED', '거절', 'Refused', ''), ('BAD_REPLY', '형식 오류', 'Bad Reply', ''), ('BAD_REQUEST', '잘못된 요청', 'Bad Request', ''), ('INTERRUPTED', '중단', 'Interrupted', '')),
 'AI_TOOL_CALL_STATUS': vals(('RUNNING', '실행 중', 'Running', ''), ('SUCCEEDED', '성공', 'Succeeded', ''), ('FAILED', '실패', 'Failed', ''), ('REJECTED', '거절', 'Rejected', '')),
 'AI_TOOL_REJECTION_REASON': vals(('SUBJECT', '이용자', 'Subject', ''), ('TOOL', '없는 도구', 'Tool', ''), ('ARGUMENT', '인자', 'Argument', ''), ('PERMISSION', '권한', 'Permission', ''), ('SCOPE', '담당 범위', 'Scope', '')),
 'AI_TOOL_CALL_FAILURE_REASON': vals(('BUSY', '지금 바쁨', 'Busy', ''), ('QUERY_FAILED', '조회 실패', 'Query Failed', ''), ('INTERRUPTED', '중단', 'Interrupted', '')),
 'AI_EXECUTION_LEVEL': vals(('QUERY', '조회', 'Query', ''), ('ANALYSIS', '분석', 'Analysis', ''), ('PROPOSAL', '제안', 'Proposal', ''), ('APPROVED_EXECUTION', '승인 뒤 실행', 'Approved Execution', ''), ('AUTO_EXECUTION', '자동 실행', 'Auto Execution', '정의만 두고 쓰지 않는다. 테이블 CHECK에 없어 DB가 막는다 (AI-4 B)')),
 'AI_MODEL_VENDOR': vals(('ANTHROPIC', '앤트로픽', 'Anthropic', ''), ('FAKE', '가짜 모델', 'Fake', '')),
}
_AL = lambda g, *skip: [v for v in G[g] if v[0] not in skip]
CODES = {
 'AI_AGENT_CD': _AL('AI_AGENT'),
 'AGENT_VERSION_STATUS_CD': _AL('AI_AGENT_VERSION_STATUS'),
 'MODEL_VENDOR_CD': _AL('AI_MODEL_VENDOR'),
 'AI_USER_TYPE_CD': _AL('AI_USER_TYPE'),
 'AI_CONVERSATION_STATUS_CD': _AL('AI_CONVERSATION_STATUS'),
 'CLOSE_REASON_CD': _AL('AI_CONVERSATION_CLOSE_REASON'),
 'AI_RUN_STATUS_CD': _AL('AI_RUN_STATUS'),
 'AI_BUDGET_TYPE_CD': _AL('AI_BUDGET_TYPE'),
 'MODEL_CALL_STATUS_CD': _AL('AI_MODEL_CALL_STATUS'),
 'STOP_REASON_CD': _AL('AI_MODEL_STOP_REASON'),
 'AI_EXECUTION_LEVEL_CD': _AL('AI_EXECUTION_LEVEL', 'AUTO_EXECUTION'),  # 자동 실행은 공통코드에 정의만 두고 DB가 막는다 (AI-4 B)
 'TOOL_CALL_STATUS_CD': _AL('AI_TOOL_CALL_STATUS'),
 'REJECTION_REASON_CD': _AL('AI_TOOL_REJECTION_REASON'),
 'SALES_CHANNEL_CD': vals(('PC', 'PC', 'PC', ''), ('MOBILE_WEB', '모바일 웹', 'Mobile Web', ''), ('APP', '앱', 'App', '')),
 'PERMISSION_ACTION_CD': vals(*[(a, b, a.replace('_', ' ').title(), '') for a, b in (('READ', '조회'), ('WRITE', '등록·수정'), ('DELETE', '삭제'), ('APPROVE', '승인'), ('DOWNLOAD', '개인정보 다운로드'), ('EXPORT', '자료 내려받기'), ('PII_UNMASK', '가림 해제'))]),
}
CODES_BY_TABLE = {('SYS_AI_RUN', 'FAILURE_REASON_CD'): G['AI_RUN_FAILURE_REASON'], ('SYS_AI_MODEL_CALL', 'FAILURE_REASON_CD'): G['AI_MODEL_CALL_FAILURE_REASON'], ('SYS_AI_TOOL_CALL', 'FAILURE_REASON_CD'): G['AI_TOOL_CALL_FAILURE_REASON']}
GROUP_OF = {'AI_AGENT_CD': 'AI_AGENT', 'AGENT_VERSION_STATUS_CD': 'AI_AGENT_VERSION_STATUS', 'MODEL_VENDOR_CD': 'AI_MODEL_VENDOR', 'AI_USER_TYPE_CD': 'AI_USER_TYPE', 'AI_CONVERSATION_STATUS_CD': 'AI_CONVERSATION_STATUS', 'CLOSE_REASON_CD': 'AI_CONVERSATION_CLOSE_REASON', 'AI_RUN_STATUS_CD': 'AI_RUN_STATUS', 'AI_BUDGET_TYPE_CD': 'AI_BUDGET_TYPE', 'MODEL_CALL_STATUS_CD': 'AI_MODEL_CALL_STATUS', 'STOP_REASON_CD': 'AI_MODEL_STOP_REASON', 'AI_EXECUTION_LEVEL_CD': 'AI_EXECUTION_LEVEL', 'TOOL_CALL_STATUS_CD': 'AI_TOOL_CALL_STATUS', 'REJECTION_REASON_CD': 'AI_TOOL_REJECTION_REASON'}
GROUP_OF_TABLE = {('SYS_AI_RUN', 'FAILURE_REASON_CD'): 'AI_RUN_FAILURE_REASON', ('SYS_AI_MODEL_CALL', 'FAILURE_REASON_CD'): 'AI_MODEL_CALL_FAILURE_REASON', ('SYS_AI_TOOL_CALL', 'FAILURE_REASON_CD'): 'AI_TOOL_CALL_FAILURE_REASON'}
REUSE = {'SALES_CHANNEL_CD': 'SALES_CHANNEL', 'PERMISSION_ACTION_CD': 'PERMISSION_ACTION'}  # 회원·관리자 그룹을 원래 번호로 쓴다
PHASE = {t['t']: '1차' for t in T}  # 차수 구분은 업무 도메인의 것이고, AI는 집중 개발(2026-12-24)로 지금 만든다
PHASE_COL = {}
CONFIRMED_TABLES = {t['t'] for t in T}  # 2026-12-24 사용자 승인
CONFIRMED_GROUPS = set()

for _t in T:
    _n = sum(len(c) for _g, c in _t['cols']) + 6 + (4 if _t['pii'] else 0)
    assert 20 <= _n <= 40, (_t['t'], _n, 'AI 테이블은 전체 컬럼 20~40개')
DDL_BASIS = 'AI 결정 AI-75~AI-91, 명명 NS-116 A, 2026-12-24 사용자 승인 (157칸)'

# ---- 정책값 (AI-83 A 묶음, AI-80 A). 하루 금액은 2026-12-24에 확정한 처음 값이고 시험 뒤 조정한다
# (키, 한글, 영문, 값, 단위, 형식, 근거, 설명)
POLICY = [
 ('MEMBER_DAILY_RUN_LIMIT', '회원 하루 실행 횟수', 'Member Daily Run Limit', '30', 'COUNT', 'INTEGER', 'AI-83 A', '회원 한 사람이 하루에 시작할 수 있는 AI 실행 수. 접수할 때 확인한다. 허용 범위는 [제안]'),
 ('ADMIN_DAILY_RUN_LIMIT', '관리자 하루 실행 횟수', 'Administrator Daily Run Limit', '100', 'COUNT', 'INTEGER', 'AI-83 A', '관리자 한 사람이 하루에 시작할 수 있는 AI 실행 수. 접수할 때 확인한다. 허용 범위는 [제안]'),
 ('DAILY_COST_LIMIT', '하루 전체 비용 한도', 'Daily Total Cost Limit', '10', 'USD', 'DECIMAL', 'AI-83 A, AI-88 A', '하루에 쓸 수 있는 AI 비용 전체. 끝난 실행의 실제 비용과 진행 중인 실행의 예상 비용을 더해 확인한다'),
 ('CUSTOMER_DAILY_COST_LIMIT', '고객 몫 하루 비용 한도', 'Customer Daily Cost Limit', '4', 'USD', 'DECIMAL', 'AI-83 A, AI-88 A', '고객용 에이전트가 하루에 쓸 수 있는 비용'),
 ('ADMIN_DAILY_COST_LIMIT', '관리자 몫 하루 비용 한도', 'Administrator Daily Cost Limit', '4', 'USD', 'DECIMAL', 'AI-83 A, AI-88 A', '관리자용 에이전트가 하루에 쓸 수 있는 비용'),
 ('TEST_DAILY_COST_LIMIT', '시험 몫 하루 비용 한도', 'Test Daily Cost Limit', '2', 'USD', 'DECIMAL', 'AI-83 A, AI-88 A', '가상 고객 시험이 하루에 쓸 수 있는 비용'),
 ('CONTENT_RETENTION_PERIOD', '질문·답 본문 보관 기간', 'Content Retention Period', '30', 'DAY', 'INTEGER', 'AI-80 A', '실행을 접수한 날부터 이 기간이 지나면 질문·답 본문과 내용 해시를 비운다'),
 ('RUN_RETENTION_PERIOD', '실행 기록 보관 기간', 'Run Retention Period', '12', 'MONTH', 'INTEGER', 'AI-80 A', '실행을 접수한 날부터 이 기간이 지나면 실행과 딸린 호출 기록을 지운다'),
 ('RUN_QUEUE_WAIT_LIMIT', '실시간 실행 접수 대기 한도', 'Real-Time Run Queue Wait Limit', '30', 'SECOND', 'INTEGER', 'AI-95 B', '실시간 실행이 접수된 뒤 차례를 기다리는 최대 시간. 넘으면 모델을 부르지 않고 시간 초과 실패로 끝내고 예약한 비용을 돌려준다. 뒤에서 도는 실행과 가상 고객에는 쓰지 않는다'),
]
POLICY_LATE = ['RUN_QUEUE_WAIT_LIMIT']  # 번호를 매긴 뒤 더한 정책값: 먼저 매긴 번호를 지키려고 맨 끝 번호를 받는다
# 다른 부의 그룹에 더하는 값: 원래 그룹 번호를 쓰고 값 번호만 이 블록에서 받는다
ADDED = {'POLICY_UNIT': vals(('USD', '달러', 'US Dollar', 'AI 비용. 업체가 달러로 청구한다 (AI-88 A)')),
         'PII_RETENTION_REASON': vals(('AI_CONTENT', 'AI 질문·답', 'AI Question and Answer', 'AI 실행 접수일부터 정책값 AI_POLICY.CONTENT_RETENTION_PERIOD (AI-80 A)'))}
# ---- 공통코드 번호: 회원 V9 블록(그룹 1942, 값 104760까지) 다음. 그룹 자리 1980까지, 값 자리 104960까지. 더할 때는 끝에 더해 기존 번호를 지킨다
AI_FIRST_G, AI_LAST_G, AI_FIRST_C, AI_LAST_C = 1943, 1980, 104761, 104960
GROUP_NM = {'AI_AGENT': ('AI 에이전트', 'AI Agent'), 'AI_AGENT_VERSION_STATUS': ('AI 에이전트 버전 상태', 'AI Agent Version Status'), 'AI_USER_TYPE': ('AI 이용자 유형', 'AI User Type'),
 'AI_BUDGET_TYPE': ('AI 비용 몫', 'AI Budget Type'), 'AI_CONVERSATION_STATUS': ('AI 대화 상태', 'AI Conversation Status'), 'AI_CONVERSATION_CLOSE_REASON': ('AI 대화 종료 사유', 'AI Conversation Close Reason'),
 'AI_RUN_STATUS': ('AI 실행 상태', 'AI Run Status'), 'AI_RUN_FAILURE_REASON': ('AI 실행 실패 사유', 'AI Run Failure Reason'), 'AI_MODEL_CALL_STATUS': ('AI 모델 호출 상태', 'AI Model Call Status'),
 'AI_MODEL_STOP_REASON': ('AI 모델 종료 사유', 'AI Model Stop Reason'), 'AI_MODEL_CALL_FAILURE_REASON': ('AI 모델 호출 실패 사유', 'AI Model Call Failure Reason'), 'AI_TOOL_CALL_STATUS': ('AI 도구 호출 상태', 'AI Tool Call Status'),
 'AI_TOOL_REJECTION_REASON': ('AI 도구 거절 사유', 'AI Tool Rejection Reason'), 'AI_TOOL_CALL_FAILURE_REASON': ('AI 도구 호출 실패 사유', 'AI Tool Call Failure Reason'), 'AI_EXECUTION_LEVEL': ('AI 도구 실행 수준', 'AI Execution Level'),
 'AI_MODEL_VENDOR': ('AI 모델 업체', 'AI Model Vendor')}
assert list(GROUP_NM) == list(G)
GID = {g: AI_FIRST_G + i for i, g in enumerate(list(G) + ['AI_POLICY'])}
_n = iter(range(AI_FIRST_C, AI_LAST_C + 1))
AGENT_LATE = ['VOICE_SHOPPING', 'IMAGE_PRODUCT_FINDER', 'STYLIST', 'BUSINESS_SIMULATOR', 'OPERATIONS_MEETING']  # 번호를 매긴 뒤 더한 에이전트 (AI-96)
CODEID = {(g, v[0]): next(_n) for g in G for v in G[g] if not (g == 'AI_AGENT' and v[0] in AGENT_LATE)}
CODEID.update({('AI_POLICY', r[0]): next(_n) for r in POLICY if r[0] not in POLICY_LATE})
CODEID.update({(g, v[0]): next(_n) for g in ADDED for v in ADDED[g]})
CODEID.update({('AI_POLICY', k): next(_n) for k in POLICY_LATE})
CODEID.update({('AI_AGENT', k): next(_n) for k in AGENT_LATE})
assert max(GID.values()) <= AI_LAST_G

CONFIRM = [
 ('탈퇴 회원 본문 비우기', '회원 탈퇴가 확정되면 본문을 바로 비우고 회원 연결을 끊는 일은 탈퇴 확정 앱 배치에 넣는다. 30일·1년 정리는 V31의 DB 이벤트가 한다 (AI-80 A)', '실행, 대화'),
 ('동시 중복 요청 시험', '같은 요청 키 두 번, 같은 단계 두 번이 동시에 올 때 하나만 남는지 구현 뒤 시험한다 (AI-77 B, AI-90 B)', '실행, 모델 호출'),
 ('제안·승인 테이블', '이번 범위에서는 만들지 않는다. 사람이 기존 화면에서 직접 저장한다 (AI-79 A). 28일 이후 다시 정한다', '-'),
]
