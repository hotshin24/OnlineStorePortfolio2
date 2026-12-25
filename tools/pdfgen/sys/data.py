# 시스템(SYS) 도메인 테이블·컬럼 정의 (제안, 확정 전). 13개 테이블: 1차 10개, 3차 3개 (SY-25 A, SY-27 A, 차수 계획 차수-10 A).
# 근거: 시스템 컬럼 검토 SY-1~SY-51 (SY-46~SY-49는 2026-12-06 배치·알림 넘김 남은 것, 2026-12-05, SY-29~SY-32는 법률 검토, SY-33~SY-35는 2026-12-06 관리자 화면 질문, SY-36~SY-40은 2026-12-06 확인 사항, SY-41~SY-45는 2026-12-06 관리자·배치·알림 법률 검토 넘김), 선행 4·5·6·7·8·9·10·12·13, 회원 26·27·28·31, MY-7 A. 테이블 이름은 후보다.
# 컬럼: (물리명, 한글 논리명, 영문 논리명, 타입, NULL(N=NOT NULL, Y=허용), 기본값, 제약, 설명)
# 테이블의 cols는 [(컬럼 그룹 이름, [컬럼...]), ...] 순서 그대로가 규칙 8 순서다 (8-C A: 그룹도 중요도 순).
ID = 'BIGINT'
YN = 'CHAR(1)'
TS = 'DATETIME(6)'

def yn(p, ko, en, d, desc):
    return (p, ko, en, YN, 'N', f"'{d}'", 'CK (Y/N)', desc)

T = []
def table(**kw):
    kw.setdefault('idx', []); kw.setdefault('check', []); kw.setdefault('pii', False); kw.setdefault('ldel', False)
    T.append(kw)

ADM_REF = '관리자 계정 `SYS_ADMIN_USER`(관리자 도메인, AD-1)'
MONTH_PART = ('{c} 월 `RANGE COLUMNS` 파티션 + `MAXVALUE` (SY-8 A, MY-7 A, 회원 C-237 A). Event Scheduler가 3개월 앞서 다음 달 파티션을 더하고, 보관 기간이 지난 파티션을 통째로 지운다. 보관 기간은 기록한 달의 말일부터 세고, 매월 1일 작업이 (파티션 달 말일 + 보관 기간) < 오늘인 파티션을 지운다 (SY-43 A, 배치 BT-30 A). '
              '받는 FK가 없다(가리키는 쪽은 값 참조 + 매일 검증)')

# =========================================================== 1. 범용 상태 이력
table(t='SYS_STATUS_HIST', ko='범용 상태 이력', en='Generic Status History',
 desc='전용 상태 이력이 없는 테이블의 상태 컬럼이 바뀔 때마다 1행 (선행 6). 주문·주문 상품처럼 대량인 곳은 전용 이력을 쓴다. '
      '대상은 테이블 물리명 + 행 ID로 가리키고 FK는 걸지 않는다(SY-1 B, 선행 6 "대상별 FK 컬럼"의 예외, 선행결정 6번 변경 안내). 대상 테이블 목록은 공통코드 `STATUS_HIST_TARGET`이다 (SY-4 A). '
      '예: 스타일 5(`MS26STS001`)의 판매 상태 `ON_SALE` → `SUSPENDED`, 사유 품질 문제, 관리자 7번, 12-05 14:00 → (`PRD_STYLE`, 5, `SALE_STATUS_CD`) 1행.',
 basis='SY-1 B, SY-2 A, SY-3 A, SY-4 A, 선행 6, 선행 8, 규칙 5(이력)',
 pk='대리 PK `AUTO_INCREMENT`',
 delete='행 DELETE. 보관 기간은 대상 테이블마다 다르고(`STATUS_HIST_TARGET` 값 행의 `ATTR1`·`ATTR2`), 일 배치가 지난 행을 나눠서 지운다. 회원 대상 행은 탈퇴 확정 + 3년 (SY-3 A, SY-73 A). 나머지 대상은 원래 행과 같이: 상품 마스터는 지우지 않고(승인 전 삭제 스타일만 + 1년, SY-74 A), 표시 내용 이력·입고 예정·2차 대상은 원래 행을 지우는 트랜잭션이 함께 지운다 (SY-57 A, SY-75 A, SY-76 A)',
 part='없음 (상품 표시 내용 이력 `APPROVAL_STATUS_HIST_ID`가 FK로 가리킴, SY-3 A. 파티션 테이블은 FK를 받을 수 없음, MY-7 A)', keep='대상 테이블별 (`STATUS_HIST_TARGET` `ATTR1`)',
 cols=[
 ('식별', [
  ('STATUS_HIST_ID','범용 상태 이력 ID','Generic Status History Unique Identifier',ID,'N','','PK',
   '상품 표시 내용 이력 `PRD_STYLE_DISPLAY_CONTENT_HIST.APPROVAL_STATUS_HIST_ID`가 이 값을 FK로 가리킨다(SY-3 A, 상품 PC-201 A의 값 참조를 FK로 바꾸는 일은 상품을 다시 열 때).'),
 ]),
 ('대상', [
  ('TARGET_TABLE_NM','대상 테이블 물리명','Target Table Physical Name','VARCHAR(64)','N','','값 목록 (공통코드 `STATUS_HIST_TARGET`, CHECK 없음)',
   '상태가 바뀐 행의 테이블. 값은 공통코드 `STATUS_HIST_TARGET`에 있는 테이블만 쓴다(저장 때 앱 검사 + 매일 검증, CM-12 A). 대상이 늘면 값 행만 더한다 (SY-1 B, SY-4 A).'),
  ('TARGET_ROW_ID','대상 행 ID','Target Row Identifier',ID,'N','','IX (FK 없음)',
   '대상 테이블의 PK 값(값 참조). 대상 행이 있는지는 저장 때 같은 트랜잭션에서 앱이 확인하고, 매일 검증 배치가 없는 대상을 찾는다 (SY-1 B). 예: `PRD_STYLE`의 5.'),
  ('STATUS_COLUMN_NM','상태 컬럼 물리명','Status Column Physical Name','VARCHAR(64)','N','',
   '','같은 대상에 상태 컬럼이 여러 개일 때 어느 컬럼인지. 예: 스타일 등록 상태 `REGISTRATION_STATUS_CD`와 판매 상태 `SALE_STATUS_CD` (SY-2 A).'),
 ]),
 ('상태 변경', [
  ('BEFORE_STATUS_CD','변경 전 상태 코드','Before Status Code','VARCHAR(50)','Y','','',
   '바뀌기 전 값. 대상 행의 첫 이력이면 NULL. 값은 그 상태 컬럼의 공통코드 그룹 값이고 DB CHECK는 걸지 않는다(대상마다 그룹이 달라서, 앱 검사 + 매일 검증) (SY-2 A).'),
  ('AFTER_STATUS_CD','변경 후 상태 코드','After Status Code','VARCHAR(50)','N','','','바뀐 뒤 값. 이전 상태와 같은 그룹 (SY-2 A).'),
  ('STATUS_CHANGE_REASON_CD','상태 변경 사유 코드','Status Change Reason Code','VARCHAR(50)','Y','','',
   '대상 상태가 정한 사유 그룹의 값. 예: 시즌 마감 사유 `SEASON_END_REASON`(상품 PC-241 A), 판매 중지 사유 `SALE_SUSPENSION_REASON`(상품 PC-346 A). 사유 그룹이 없는 상태는 NULL. 대상마다 그룹이 달라 DB CHECK 없음 (SY-2 A).'),
  ('STATUS_CHANGE_REASON_CN','상태 변경 상세 사유','Status Change Reason Description','VARCHAR(500)','Y','','',
   '관리자가 적은 문장. 회원 상태 변경에는 개인 사정이 들어갈 수 있어 회원 대상 행은 보관 기간이 지나면 행째 지운다 (SY-3 A).'),
  ('CHANGED_AT','상태 변경 일시','Business Event Occurred At',TS,'N','','',
   '상태가 실제로 바뀐 시각. 기록 시각은 `CREATED_AT`이고, 배치가 늦게 반영하면 둘이 다를 수 있다. 바꾼 사람은 시스템 컬럼 `CREATED_BY_TYPE_CD`·`CREATED_BY`(선행 8) (SY-2 A).'),
  ('SOURCE_REF_VAL','변경 출처 참조 값','Change Source Reference Value','VARCHAR(100)','Y','','',
   '바꾼 화면 기능 코드나 배치 실행 ID 등 추적용 값. 예: `BATCH:812`(배치 실행 812), `ADMIN_ACTION:5501`(관리자 작업 로그 5501) (SY-2 A).'),
 ]),
 ],
 idx=['IX `IX_SYS_STATUS_HIST_TARGET_TABLE_NM_TARGET_ROW_ID_CHANGED_AT` (`TARGET_TABLE_NM`, `TARGET_ROW_ID`, `CHANGED_AT`) (대상별 이력 조회, SY-1 B)',
      'IX `IX_SYS_STATUS_HIST_TARGET_TABLE_NM_CHANGED_AT` (`TARGET_TABLE_NM`, `CHANGED_AT`) (대상 테이블별 보관 기간 삭제 배치, SY-3 A)'],
 check=[])

# =========================================================== 2. 데이터 변경 로그
table(t='SYS_DATA_CHANGE_LOG', ko='데이터 변경 로그', en='Data Change Log',
 desc='지정 항목을 바꾼 저장 1번마다 1행 (SY-5 A). 지정 항목은 공통코드 `DATA_CHANGE_TARGET`의 (테이블, 컬럼) 목록이다 (SY-6 A). '
      '평문 항목은 이전·이후 값을, 암호화 항목과 실명은 키만 넣고 값은 넣지 않는다(변경 사실, 회원 26-1, C-16). 배치가 갱신하는 캐시는 남기지 않는다 (26-2). '
      'DB 권한: 앱 DB 계정은 이 테이블에 INSERT·SELECT만 갖고 UPDATE·DELETE 권한이 없다. 파티션 제거는 Event Scheduler 프로시저 정의자 계정만 한다 '
      '(시행령 30조 1항 5호 다목, 안전성 확보조치 기준 8조 3항 위조·변조 방지, SY-29 A). '
      '관리자 작업이면 관리자 작업 로그 ID를 값으로 가리킨다 (SY-7 A). 예: 회원 1001 닉네임 `봄바람` → `여름비`와 휴대폰 변경을 한 번에 저장 → 1행, 바뀐 컬럼 `["NICKNAME_NM","MOBILE_PHONE_NUMBER_ENC"]`, 이후 값 `{"NICKNAME_NM":"여름비","MOBILE_PHONE_NUMBER_ENC":null}`.',
 basis='SY-5 A, SY-6 A, SY-7 A, SY-8 A, SY-29 A, SY-36 A, 선행 6, 회원 26-1·26-2·26-3, 상품 16 B, 재고 IC-357 C, 공통 CM-16 A·CM-20 A',
 pk='복합 PK (`DATA_CHANGE_LOG_ID` `AUTO_INCREMENT`, `LOGGED_AT`): 파티션 키가 PK에 들어가야 한다 (MY-7 A, 회원 C-236 A)',
 delete='기록한 달의 말일부터 3년이 지난 월 파티션을 통째로 지움 (회원 26-3, SY-8 A, SY-43 A)',
 part=MONTH_PART.format(c='기록 일시 `LOGGED_AT`'), keep='기록한 달의 말일부터 3년 (26-3, SY-43 A)',
 cols=[
 ('식별', [
  ('DATA_CHANGE_LOG_ID','데이터 변경 로그 ID','Data Change Log Unique Identifier',ID,'N','','PK',''),
  ('LOGGED_AT','데이터 변경 기록 일시','Data Change Logged At',TS,'N','CURRENT_TIMESTAMP(6)','PK, 파티션 키',
   '저장 트랜잭션이 기록한 시각. 월 파티션 키 (SY-8 A). INSERT는 이 컬럼을 언제나 직접 넣는다(처리 시각 또는 `DEFAULT` 키워드). '
   '빼서 기본값으로 채우면 MySQL 8.4.13이 다값 인덱스 때문에 오류 3903으로 행을 거부한다 (SY-36 A, IM-15 A와 같은 계열).'),
 ]),
 ('대상', [
  ('TARGET_TABLE_NM','대상 테이블 물리명','Target Table Physical Name','VARCHAR(64)','N','','IX',
   '바뀐 행의 테이블. `DATA_CHANGE_TARGET`의 `ATTR1`에 있는 테이블이다 (SY-5 A, SY-6 A).'),
  ('TARGET_ROW_ID','대상 행 ID','Target Row Identifier',ID,'N','','IX (FK 없음)','바뀐 행의 PK 값(값 참조, SY-1 B와 같은 방식).'),
 ]),
 ('변경 내용', [
  ('CHANGED_COLUMN_JSON','변경 컬럼 목록','Changed Column List','JSON','N','','다값 IX',
   '이번 저장에서 바뀐 지정 항목 컬럼 물리명 배열. 예: `["NICKNAME_NM","EMAIL_ENC"]`. 다값 인덱스로 "닉네임을 바꾼 기록"을 찾는다 (SY-5 A). '
   'MySQL 8.4.13 시험: 월 파티션 테이블에서 다값 인덱스를 만들고 `MEMBER OF`·`JSON_OVERLAPS` 조회가 인덱스를 쓰며 파티션 제거·추가 뒤에도 유지된다 (SY-36 A).'),
  ('BEFORE_VALUE_JSON','변경 전 값','Before Value','JSON','Y','','',
   '컬럼 물리명 → 값. 기록 방식이 값(`VALUE`)인 컬럼만 값을 넣고, 변경 사실(`FACT`, 암호화 항목·실명)인 컬럼은 키만 두고 `null` (SY-5 A, 26-1, C-16, C-72). 처음 만든 행이면 NULL.'),
  ('AFTER_VALUE_JSON','변경 후 값','After Value','JSON','Y','','','같은 규칙. 지운 행이면 NULL (SY-5 A).'),
 ]),
 ('경로·사유', [
  ('CHANGE_CHANNEL_CD','데이터 변경 경로 코드','Data Change Channel Code','VARCHAR(20)','N','','CK (값 목록)',
   '화면, 배치, API 중 어디서 바꿨는지 (SY-5 A). 고객 화면과 관리자 화면은 행위자 유형(시스템 컬럼)으로 나뉜다. Flyway 변경은 Git과 Flyway 적용 이력에 남고 이 로그에는 없다 (CM-20 A).'),
  ('ADMIN_ACTION_LOG_ID','관련 관리자 작업 로그 ID','Related Administrator Action Log Identifier',ID,'Y','','IX (FK 없음)',
   '관리자 작업으로 바뀐 경우 그 작업 로그 행(값 참조). 작업 로그는 파티션 테이블이라 FK를 걸 수 없다 (SY-7 A, SY-8 A). 고객·배치 변경은 NULL.'),
  ('CHANGE_REASON_CN','데이터 변경 상세 사유','Data Change Reason Description','VARCHAR(500)','Y','','','관리자가 적은 변경 사유 (SY-5 A).'),
 ]),
 ],
 idx=['IX `IX_SYS_DATA_CHANGE_LOG_TARGET_TABLE_NM_TARGET_ROW_ID_LOGGED_AT` (`TARGET_TABLE_NM`, `TARGET_ROW_ID`, `LOGGED_AT`) (대상 행의 변경 기록)',
      'IX `IX_SYS_DATA_CHANGE_LOG_CHANGED_COLUMN_JSON` ((CAST(`CHANGED_COLUMN_JSON` AS CHAR(64) ARRAY))) (다값 인덱스, 바뀐 컬럼으로 찾기, SY-5 A)',
      'IX `IX_SYS_DATA_CHANGE_LOG_ADMIN_ACTION_LOG_ID` (`ADMIN_ACTION_LOG_ID`) (작업 로그에서 값 변경 찾기, SY-7 A)'],
 check=[])

# =========================================================== 3. 관리자 작업 로그
table(t='SYS_ADMIN_ACTION_LOG', ko='관리자 작업 로그', en='Administrator Action Log',
 desc='관리자가 화면에서 한 작업 1번마다 1행 (SY-7 A, 선행 6-3, 관리자 세션이 SYS로 넘김). 누가, 어느 화면·기능에서, 어떤 작업을, 무슨 사유로, 결과가 어땠는지를 남긴다. '
      '값이 바뀐 지정 항목은 데이터 변경 로그가 이 행 ID를 값으로 가리킨다. 값 변경 없는 작업(재전송, 예외 수동 처리 확인)도 이 로그에 남는다. 개인정보 조회·다운로드와 로그인은 접속 기록에 남긴다 (SY-9 A). '
      'DB 권한: 앱 DB 계정은 이 테이블에 INSERT·SELECT만 갖고 UPDATE·DELETE 권한이 없다. 파티션 제거는 Event Scheduler 프로시저 정의자 계정만 한다 '
      '(시행령 30조 1항 5호 다목, 안전성 확보조치 기준 8조 3항 위조·변조 방지, SY-29 A). '
      '접속 기록 정기 점검을 마친 일도 작업 유형 `PII_ACCESS_REVIEW` 1행으로 남긴다(대상 NULL, 참고 JSON에 점검 기간·유형별 건수·조치 내용, SY-34 A). '
      '예: 운영자 12번이 결제 3번의 예외를 "PG 대사 확인 완료"로 처리 → (작업 유형 `MANUAL_RESOLVE`, 대상 `PAY_PAYMENT` 3, 결과 `SUCCESS`, 참고 `{"incidentNo":"INC-1205-01"}`).',
 basis='SY-7 A, SY-8 A, SY-29 A, SY-34 A, 선행 6-3, 회원 28-14, 결제 1-5 A·3-2 C·7-5 A, 재고 T-9 A·IC-482 A, 관리자 AD-18 A',
 pk='복합 PK (`ADMIN_ACTION_LOG_ID` `AUTO_INCREMENT`, `LOGGED_AT`) (MY-7 A)',
 delete='기록한 달의 말일부터 3년이 지난 월 파티션을 통째로 지움 (28-14, SY-8 A, SY-43 A)',
 part=MONTH_PART.format(c='기록 일시 `LOGGED_AT`'), keep='기록한 달의 말일부터 3년 (28-14, SY-43 A)',
 cols=[
 ('식별', [
  ('ADMIN_ACTION_LOG_ID','관리자 작업 로그 ID','Administrator Action Log Unique Identifier',ID,'N','','PK',
   '데이터 변경 로그, 접속 기록, 결제 환불 요청(PYC-146 A의 마지막 작업 로그 ID)이 이 값을 값 참조로 가리킨다 (SY-8 A).'),
  ('LOGGED_AT','관리자 작업 기록 일시','Administrator Action Logged At',TS,'N','CURRENT_TIMESTAMP(6)','PK, 파티션 키','월 파티션 키 (SY-8 A).'),
 ]),
 ('작업', [
  ('ADMIN_USER_ID','작업 관리자 ID','Acting Administrator Identifier',ID,'N','','IX (FK 없음)',
   f'작업한 관리자. {ADM_REF}의 PK 값(값 참조, 파티션 테이블이라 FK 없음). 대리 작업도 실제 작업한 관리자 (선행 8).'),
  ('ACTION_TYPE_CD','관리자 작업 유형 코드','Administrator Action Type Code','VARCHAR(30)','N','','값 목록 (CHECK 없음)',
   '한 일의 종류. 도메인이 늘 때 값이 더해지므로 CHECK 대신 앱 검사 + 매일 검증 (CM-12 A). 값 17개 (SY-7 A, SY-34 A, SY-37 B, SY-41 A, SY-42 A, SY-44 A, 통계 ST-33 C, 구현 IM-509 A).'),
  ('SCREEN_FUNCTION_CD','관리자 화면 기능 코드','Administrator Screen Function Code','VARCHAR(50)','N','','',
   '작업한 화면·기능. 관리자 권한 `SYS_ADMIN_PERMISSION`의 메뉴 코드 값을 쓴다(값 참조, 관리자 AD-8 A, AD-36 A). 예: `PAY_PAYMENT`.'),
  ('TARGET_TABLE_NM','작업 대상 테이블 물리명','Action Target Table Physical Name','VARCHAR(64)','Y','','IX',
   '작업한 대상 행의 테이블. 대상이 없는 작업(설정 화면 일괄 저장 등)은 NULL (SY-7 A).'),
  ('TARGET_ROW_ID','작업 대상 행 ID','Action Target Row Identifier',ID,'Y','','IX (FK 없음)','대상 행 PK 값(값 참조). 대상 테이블과 함께 NULL / NOT NULL (CK).'),
 ]),
 ('사유·결과', [
  ('ACTION_REASON_CD','작업 사유 코드','Administrator Action Reason Code','VARCHAR(50)','Y','','',
   '작업 유형이 정한 사유 그룹의 값(예: 결제 예외 처리 사유). 사유 그룹이 없는 작업은 NULL. 그룹이 작업마다 달라 DB CHECK 없음 (SY-7 A).'),
  ('ACTION_REASON_CN','작업 상세 사유','Administrator Action Reason Description','VARCHAR(500)','Y','','','관리자가 적은 사유 문장 (SY-7 A).'),
  ('REQUEST_IP','작업 요청 IP','Action Request IP Address','VARCHAR(45)','N','','','관리자 접속 IP. IPv6까지 45자.'),
  ('RESULT_CD','처리 결과 코드','Processing Result Code','VARCHAR(20)','N','','CK (값 목록)','성공 / 실패 (SY-7 A). 실패면 사유를 참고 JSON에 둔다.'),
  ('REFERENCE_JSON','작업 참고 정보','Action Reference Information','JSON','Y','','',
   '업무별 참고 값. 예: 장애 식별 번호(결제 7-5 A), 바꾼 PG 설정 이름(1-5 A), 이전 예외 처리 기록(3-2 C), 입고 예정일 중간 변경 경로(재고 T-9 A) (SY-7 A).'),
 ]),
 ],
 idx=['IX `IX_SYS_ADMIN_ACTION_LOG_ADMIN_USER_ID_LOGGED_AT` (`ADMIN_USER_ID`, `LOGGED_AT`) (관리자별 작업)',
      'IX `IX_SYS_ADMIN_ACTION_LOG_TARGET_TABLE_NM_TARGET_ROW_ID_LOGGED_AT` (`TARGET_TABLE_NM`, `TARGET_ROW_ID`, `LOGGED_AT`) (대상 행의 작업 이력)'],
 check=['(`TARGET_TABLE_NM` IS NULL AND `TARGET_ROW_ID` IS NULL) OR (`TARGET_TABLE_NM` IS NOT NULL AND `TARGET_ROW_ID` IS NOT NULL) (대상 둘 다 있거나 둘 다 없음)'])

# =========================================================== 4. 개인정보 접속 기록
table(t='SYS_PII_ACCESS_LOG', ko='개인정보 접속 기록', en='Personal Information Access Log',
 desc='관리자의 개인정보 처리 행위 1번마다 1행 (SY-9 A). 조회, 마스킹 해제, 수정, 다운로드, 삭제, 대량 조회와 관리자 로그인·로그아웃·2차 인증 결과(관리자 AD-18 A)를 남긴다. '
      '안전성 확보조치 기준 2조의 접속기록 항목(계정, 접속 일시, 접속지, 처리한 정보주체, 수행 업무)을 담는다. 정보주체는 유형 + 참조 값으로 가리키고(SY-1 B와 같은 값 참조), 개인정보 값 자체는 남기지 않는다(31-1). '
      '대량 조회·다운로드는 조건 원문·기준 시각·건수를 이 행에 두고, 다운로드는 대상 정보주체 목록을 상세 테이블에도 둔다 (SY-10 A, SY-79 A). 상세 조회·가림 해제는 화면이 연 대상(예: `order=20261213-3792MA`, 가림 해제면 고른 항목 그룹)을 조회 조건 원문 칸에 남긴다 (주문 OC-382 A). DB 접근제어 도구 기록과 함께 쓴다 (회원 31-1, C-238 A). '
      'DB 권한: 앱 DB 계정은 이 테이블에 INSERT·SELECT만 갖고 UPDATE·DELETE 권한이 없다. 파티션 제거는 Event Scheduler 프로시저 정의자 계정만 한다 '
      '(시행령 30조 1항 5호 다목, 안전성 확보조치 기준 8조 3항 위조·변조 방지, SY-29 A). '
      '접속 기록 점검 화면과 관리자 작업·데이터 변경 로그 화면의 조회도 이 테이블에 남긴다: 목록은 대량 조회(조건 원문·기준 시각·건수), 상세는 조회 (SY-33 A). 관리자 계정 화면도 같다(상세는 정보주체 `ADMIN_SELF`, 사유는 묻지 않고 `SYSTEM_OPERATION`, 관리자 AD-48 A·AD-53 A). 알림 발송 조회 화면도 같다(상세는 정보주체 회원 또는 비회원 주문, 알림 NT-59 A). '
      '예: 상담원 21번이 10:02에 회원 1001 상세를 "배송지 변경 문의"로 조회 → 1행(`VIEW`, `MEMBER`, `1001`).',
 basis='SY-9 A, SY-10 A, SY-11 A, SY-29 A, SY-30 A, SY-33 A, SY-35 A, 회원 28-14·31-1~31-4·C-238 A, 관리자 AD-18 A, 법률 L5, 안전성 확보조치 기준 2조·8조',
 pk='복합 PK (`PII_ACCESS_LOG_ID` `AUTO_INCREMENT`, `ACCESSED_AT`) (MY-7 A)',
 delete='기록한 달의 말일부터 3년이 지난 월 파티션을 통째로 지움 (SY-43 A). 상세 테이블도 같은 달 파티션을 함께 지운다 (SY-10 A, SY-11 A)',
 part=MONTH_PART.format(c='접속 일시 `ACCESSED_AT`'), keep='기록한 달의 말일부터 3년 (28-14, SY-11 A, SY-43 A, 안전성 확보조치 기준 8조 1항 최소 2년보다 김)',
 cols=[
 ('식별', [
  ('PII_ACCESS_LOG_ID','개인정보 접속 기록 ID','Personal Information Access Log Unique Identifier',ID,'N','','PK',''),
  ('ACCESSED_AT','개인정보 접속 일시','Personal Information Accessed At',TS,'N','CURRENT_TIMESTAMP(6)','PK, 파티션 키','행위가 일어난 시각. 월 파티션 키 (SY-8 A, SY-11 A).'),
 ]),
 ('행위자', [
  ('ADMIN_USER_ID','처리 관리자 ID','Processing Administrator Identifier',ID,'Y','','IX (FK 없음)',
   f'{ADM_REF}의 PK 값(값 참조). 로그인 실패로 관리자를 특정하지 못하면 NULL (SY-9 A, CK).'),
  ('ATTEMPTED_LOGIN_ID_VAL','입력 로그인 ID','Attempted Login Identifier','VARCHAR(100)','Y','','',
   '로그인 성공·실패 행에 관리자가 입력한 아이디. 로그인 계열 업무 유형이면 NOT NULL (CK, SY-9 A, 관리자 AD-18 A).'),
  ('ADMIN_SESSION_ID','관리자 세션 ID','Administrator Session Identifier',ID,'Y','','',
   '관리자 로그인 세션 `SYS_ADMIN_SESSION`의 PK 값(값 참조). 로그인 실패와 세션 전 행은 NULL (SY-9 A).'),
  ('ACCESS_IP','접속 IP','Access IP Address','VARCHAR(45)','N','','','접속지 정보 (2조). IPv6까지 45자.'),
  ('USER_AGENT_VAL','브라우저 User-Agent','Access User Agent','VARCHAR(500)','Y','','','브라우저가 보낸 User-Agent (SY-9 A).'),
 ]),
 ('업무', [
  ('ACCESS_TYPE_CD','개인정보 접속 업무 유형 코드','Personal Information Access Type Code','VARCHAR(30)','N','','CK (값 목록)',
   '수행 업무 (2조, SY-9 A). 관리자 로그인·로그아웃·2차 인증 결과도 이 값으로 남긴다 (관리자 AD-18 A).'),
  ('SCREEN_FUNCTION_CD','관리자 화면 기능 코드','Administrator Screen Function Code','VARCHAR(50)','Y','','',
   '처리한 화면·기능. 관리자 권한의 메뉴 코드 값(값 참조). 로그인 계열은 NULL.'),
  ('ACCESS_REASON_CD','개인정보 조회 사유 코드','Personal Information Access Reason Code','VARCHAR(30)','Y','','CK (값 목록)',
   '조회할 때 언제나 받는 사유 (31-2). 로그인 계열이 아니면 NOT NULL (CK). 값 9개 (SY-9 A, SY-38 B).'),
  ('ACCESS_REASON_CN','개인정보 조회 상세 사유','Personal Information Access Reason Description','VARCHAR(500)','Y','','','사유 문장. 사유가 기타(`OTHER`)이면 NOT NULL (CK).'),
  ('ADMIN_ACTION_LOG_ID','관련 관리자 작업 로그 ID','Related Administrator Action Log Identifier',ID,'Y','','',
   '같은 행위가 관리자 작업 로그에도 남았으면 그 행 ID(값 참조). 예: 수정은 작업 로그와 접속 기록 둘 다 남는다 (SY-9 A).'),
 ]),
 ('정보주체', [
  ('SUBJECT_TYPE_CD','정보주체 유형 코드','Data Subject Type Code','VARCHAR(20)','N','','CK (값 목록)',
   '처리한 정보주체의 종류 (2조 "처리한 정보주체 정보", SY-9 A). 로그인 계열과 대량 조회·다운로드는 `NONE`(다운로드 대상은 상세 테이블, SY-79 A).'),
  ('SUBJECT_REF_VAL','정보주체 참조 값','Data Subject Reference Value','VARCHAR(50)','Y','','IX',
   '회원이면 회원 ID, 비회원 주문이면 주문번호, 관리자 본인이면 관리자 ID (값 참조). 유형이 `NONE`이면 NULL, 아니면 NOT NULL (CK).'),
 ]),
 ('대량 조회', [
  ('QUERY_CONDITION_CN','대량 조회 조건 원문','Bulk Query Condition Text','VARCHAR(2000)','Y','','',
   '화면이 실행한 조회 조건 원문 (31-4, 법률 L5). 예: `grade=VIP&ordered_from=2026-11-05`. 대량 조회·다운로드면 NOT NULL (CK, SY-10 A).'),
  ('QUERY_BASE_AT','대량 조회 기준 시각','Bulk Query Base At',TS,'Y','','','조건을 적용한 기준 시각. 대량 조회·다운로드면 NOT NULL (CK, SY-10 A).'),
  ('SUBJECT_CNT','대상 정보주체 수','Data Subject Count','INT','Y','','CK (>= 0)',
   '대량 조회·다운로드 결과 건수. 다운로드면 상세 행 수와 같다(같은 트랜잭션 기록 + 매일 검증, SY-10 A).'),
 ]),
 ('결과', [
  ('RESULT_CD','처리 결과 코드','Processing Result Code','VARCHAR(20)','N','','CK (값 목록)','성공 / 실패 (SY-9 A). 관리자 작업 로그와 같은 값 목록이다 (값 목록 CK를 함께 고친다).'),
  ('FAILURE_REASON_CD','접속 실패 사유 코드','Access Failure Reason Code','VARCHAR(30)','Y','','CK (값 목록)',
   '실패면 NOT NULL, 성공이면 NULL (CK). 값 7개. 허용 IP 대역은 방화벽·VPN이 막아 앱까지 오지 않으므로 값이 없다 (SY-9 A, SY-39 B, 관리자 AD-17 A·AD-18 A).'),
 ]),
 ],
 idx=['IX `IX_SYS_PII_ACCESS_LOG_ADMIN_USER_ID_ACCESSED_AT` (`ADMIN_USER_ID`, `ACCESSED_AT`) (관리자별 접속 기록 점검, 안전성 확보조치 기준 8조 2항)',
      'IX `IX_SYS_PII_ACCESS_LOG_SUBJECT_TP_CD_SUBJECT_REF_VAL_ACCESSED_AT` (`SUBJECT_TYPE_CD`, `SUBJECT_REF_VAL`, `ACCESSED_AT`) (정보주체별 열람 이력) (원래 이름 `IX_SYS_PII_ACCESS_LOG_SUBJECT_TYPE_CD_SUBJECT_REF_VAL_ACCESSED_AT`)',
      'IX `IX_SYS_PII_ACCESS_LOG_ACCESS_TYPE_CD_ACCESSED_AT` (`ACCESS_TYPE_CD`, `ACCESSED_AT`) (다운로드·로그인 실패 점검)'],
 check=['`ACCESS_TYPE_CD` IN (\'LOGIN_SUCCESS\', \'LOGIN_FAILURE\', \'LOGOUT\', \'MFA_SUCCESS\', \'MFA_FAILURE\')이면 `ATTEMPTED_LOGIN_ID_VAL` IS NOT NULL, 아니면 `ADMIN_USER_ID` IS NOT NULL AND `ACCESS_REASON_CD` IS NOT NULL (로그인 계열 판단, SY-9 A)',
        '`ACCESS_TYPE_CD` IN (\'BULK_VIEW\', \'DOWNLOAD\')이면 `QUERY_CONDITION_CN`, `QUERY_BASE_AT`, `SUBJECT_CNT` 모두 IS NOT NULL (SY-10 A)',
        '`SUBJECT_TYPE_CD` = \'NONE\'이면 `SUBJECT_REF_VAL` IS NULL, 아니면 IS NOT NULL',
        '`RESULT_CD` = \'FAILED\'이면 `FAILURE_REASON_CD` IS NOT NULL, 아니면 IS NULL',
        '`ACCESS_REASON_CD` = \'OTHER\'이면 `ACCESS_REASON_CN` IS NOT NULL (사유가 NULL이면 통과)'])

# =========================================================== 5. 개인정보 접속 대상 상세
table(t='SYS_PII_ACCESS_LOG_SUBJECT', ko='개인정보 다운로드 대상 상세', en='Personal Information Access Log Subject',
 desc='다운로드 1번의 대상 정보주체마다 1행 (SY-10 A, 회원 31-4 "별도 상세 행", 법률 L5). 대량 조회는 상세 행을 남기지 않는다. 정보주체는 부모 접속 기록과 같은 (유형, 참조 값)이다: 회원은 (`MEMBER`, 회원 ID), 비회원 주문은 (`GUEST_ORDER`, 주문번호) (SY-79 A). "회원 1001번 정보가 다운로드된 적이 있나"를 (유형, 참조 값) 인덱스로 찾는다. '
      '부모 접속 기록과 같은 접속 일시 월 파티션이라 FK 대신 같은 트랜잭션 기록 + 매일 검증(부모 행이 있고 대상 수가 같은지)이고, 부모와 같은 달에 함께 지운다. '
      'DB 권한: 앱 DB 계정은 이 테이블에 INSERT·SELECT만 갖고 UPDATE·DELETE 권한이 없다. 파티션 제거는 Event Scheduler 프로시저 정의자 계정만 한다 '
      '(시행령 30조 1항 5호 다목, 안전성 확보조치 기준 8조 3항 위조·변조 방지, SY-29 A). '
      '예: 마케팅 담당 30번이 12-05 15:00에 VIP 4,812명을 엑셀로 내려받음 → 접속 기록 1행 + 이 테이블 4,812행. 2차에 비회원 주문 20건이 든 주문 다운로드면 (`GUEST_ORDER`, 주문번호) 20행이 함께 남는다 (SY-79 A).',
 basis='SY-10 A, SY-11 A, SY-29 A, SY-79 A, 회원 31-4, 법률 L5, MY-7 A',
 pk='복합 PK (`PII_ACCESS_LOG_ID`, `SUBJECT_TYPE_CD`, `SUBJECT_REF_VAL`, `ACCESSED_AT`) (SY-10 A, SY-79 A, 파티션 키 포함)',
 delete='부모 접속 기록과 같은 달 파티션을 함께 지움 (기록한 달의 말일부터 3년, SY-11 A, SY-43 A)',
 part=MONTH_PART.format(c='접속 일시 `ACCESSED_AT`(부모 행 값 복사)'), keep='기록한 달의 말일부터 3년 (SY-11 A, SY-43 A)',
 cols=[
 ('식별', [
  ('PII_ACCESS_LOG_ID','개인정보 접속 기록 ID','Personal Information Access Log Identifier',ID,'N','','PK (FK 없음)',
   '부모 접속 기록 `SYS_PII_ACCESS_LOG` 행(값 참조). 부모가 파티션 테이블이라 FK를 걸 수 없다 (MY-7 A, SY-10 A).'),
  ('SUBJECT_TYPE_CD','정보주체 유형 코드','Data Subject Type Code','VARCHAR(20)','N','','PK, CK (값 목록)',
   '다운로드된 정보주체의 종류 (SY-79 A). 부모 접속 기록 `SUBJECT_TYPE_CD`와 같은 값 목록이다 (값 목록 CK를 함께 고친다). 1차는 `MEMBER`만, 비회원 주문 `GUEST_ORDER`는 2차부터. `NONE`은 쓰지 않는다 (CK).'),
  ('SUBJECT_REF_VAL','정보주체 참조 값','Data Subject Reference Value','VARCHAR(50)','N','','PK, IX (FK 없음)',
   '회원이면 회원 ID, 비회원 주문이면 주문번호 (값 참조, SY-79 A). 회원 행이 지워진 뒤에도 기록은 3년 남는다. 한 회원이 주문 여러 건으로 들어도 1행이다 (구현 IM-690 A).'),
  ('ACCESSED_AT','개인정보 접속 일시','Personal Information Accessed At',TS,'N','','PK, 파티션 키','부모 행의 접속 일시를 그대로 복사 (SY-10 A).'),
 ]),
 ],
 idx=['IX `IX_SYS_PII_ACCESS_LOG_SUBJECT_ST_CD_SR_VAL_ACCESSED_AT` (`SUBJECT_TYPE_CD`, `SUBJECT_REF_VAL`, `ACCESSED_AT`) (정보주체별 다운로드 이력, SY-10 A, SY-79 A) (원래 이름 `IX_SYS_PII_ACCESS_LOG_SUBJECT_SUBJECT_TYPE_CD_SUBJECT_REF_VAL_ACCESSED_AT`)'],
 check=['`SUBJECT_TYPE_CD` <> \'NONE\' (다운로드 대상은 정보주체가 있음, SY-79 A)'])

# =========================================================== 6. 개인정보 분리 보관
table(t='SYS_PII_ARCHIVE', ko='개인정보 분리 보관', en='Personal Information Archive', pii=True,
 desc='다른 테이블에서 옮긴 원래 행 1개마다 1행 (SY-12 A). 옮긴 컬럼을 이름 → 값 JSON으로 묶어 통째로 암호화한다(평문이던 이름·주소도 보관 중에는 암호문). '
      '휴면 회원 원문(이름, 연락처, 법정대리인 이름, 배송지 행 전부), 탈퇴 회원의 거래 기록용 이름·연락처, 탈퇴 회원 주문·결제·문의, 미반환 예치금 연락처를 담는다 (회원 27-3·28-8·28-10·28-11, C-62, C-92, 주문 10-11 A·OC-227 B, 법률 L2-4·L3). '
      '원래 행은 테이블 물리명 + 행 ID(값 참조), 정보주체 회원은 FK다 (SY-13 A). 예: 회원 1001 휴면 → 회원·회원 상세·배송지 55·56 네 행이 각각 1행씩, 해제 때 같은 ID로 되돌린 뒤 이 네 행을 지운다.',
 basis='SY-12 A, SY-13 A, 선행 5·6·7, 회원 27-3·28-8·28-10·28-11·C-25·C-62·C-77·C-92·C-143, 주문 10-11 A·OC-227 B, 법률 L2-4·L3',
 pk='대리 PK `AUTO_INCREMENT`',
 delete='물리 삭제. 휴면 해제는 되돌린 같은 트랜잭션에서, 성년·반환 완료 등 즉시 파기도 그때 지운다. 파기 예정일이 지난 행은 일 배치가 나눠서 DELETE (SY-13 A, 선행 7 11-3)',
 part='없음 (회원 행 FK, 행 단위 보관 기간)', keep='보관 사유별 (보유 공통 컬럼, 휴면은 휴면 기간, 탈퇴 거래 기록 5년, 문의 3년, 미반환 예치금은 반환 즉시)',
 cols=[
 ('식별', [
  ('PII_ARCHIVE_ID','개인정보 분리 보관 ID','Personal Information Archive Unique Identifier',ID,'N','','PK',''),
 ]),
 ('정보주체·사유', [
  ('MEMBER_ID','회원 ID','Data Subject Member Identifier',ID,'Y','','FK → `MBR_MEMBER`',
   '이 원문의 회원. "이 회원의 보관 행 모두"를 찾아 휴면 해제·탈퇴 파기를 한다 (SY-13 A). 비회원 주문 보관이면 NULL. 회원 행은 탈퇴 뒤에도 남아 FK가 유지된다.'),
  ('ARCHIVE_REASON_CD','분리 보관 사유 코드','Archive Reason Code','VARCHAR(30)','N','','CK (값 목록)','왜 옮겼는지 (SY-13 A). 되돌릴 수 있는 것은 휴면뿐이다.'),
 ]),
 ('원래 행', [
  ('SOURCE_TABLE_NM','원본 테이블 물리명','Source Table Physical Name','VARCHAR(64)','N','','IX','원문을 옮겨 온 테이블. 예: `MBR_DELIVERY_ADDRESS` (SY-12 A).'),
  ('SOURCE_ROW_ID','원본 행 ID','Source Row Identifier',ID,'N','','IX (FK 없음)',
   '원래 행 PK 값(값 참조, SY-13 A). 휴면 해제 때 같은 ID로 되돌린다(배송지는 같은 배송지 ID로 다시 INSERT, C-62). 주문 넘김의 "주문 대상 FK"(10-11 A)도 이 값 참조로 바뀐다.'),
 ]),
 ('보관 원문', [
  ('ARCHIVED_PAYLOAD_ENC','보관 원문 암호문','Archived Payload Ciphertext','LONGBLOB','N','','',
   '옮긴 컬럼 이름 → 값 JSON을 AES-256-GCM으로 암호화한 값(키 버전 1 + IV 12 + 태그 16 + 데이터, 선행 5). 원래 `_ENC` 컬럼 값은 복호화해 평문으로 묶은 뒤 함께 암호화한다 (SY-12 A). '
   '휴면 회원 검색은 회원 행에 남긴 조합 해시로 하므로 이 칸을 검색하지 않는다 (C-77).'),
  ('ENCRYPTION_KEY_VER','보관 원문 암호화 키 버전','Archived Payload Encryption Key Version','VARCHAR(20)','N','','',
   'KMS 봉투 암호화 키 버전(선행 5). HMAC 키 교체(C-25) 때 해시를 다시 계산하려면 이 키로 복호화한다.'),
  ('PAYLOAD_SCHEMA_VER','보관 원문 JSON 구조 버전','Archived Payload Schema Version','VARCHAR(20)','N','','',
   '원래 테이블의 컬럼 구성이 바뀌어도 되돌릴 수 있게 JSON 구조 버전을 둔다. 예: `MBR_MEMBER_DETAIL.v3` (SY-12 A).'),
  ('ARCHIVED_AT','분리 보관 일시','Archived At',TS,'N','','','옮긴 시각. 휴면 전환, 탈퇴 확정, 진행 중 주문·클레임이 끝난 시각 등.'),
 ]),
 ],
 idx=['IX `IX_SYS_PII_ARCHIVE_MEMBER_ID_ARCHIVE_REASON_CD` (`MEMBER_ID`, `ARCHIVE_REASON_CD`) (회원 단위 해제·파기, FK 인덱스, SY-13 A)',
      'IX `IX_SYS_PII_ARCHIVE_SOURCE_TABLE_NM_SOURCE_ROW_ID` (`SOURCE_TABLE_NM`, `SOURCE_ROW_ID`) (원래 행으로 찾기)',
      'IX `IX_SYS_PII_ARCHIVE_PII_RETENTION_END_DT` (`PII_RETENTION_END_DT`) (파기 예정일 지난 행 일 배치, 선행 7)'],
 check=['`ARCHIVE_REASON_CD` = \'DORMANT\'이면 `MEMBER_ID` IS NOT NULL (휴면 원문은 회원이 있어야 되돌림)'])

# =========================================================== 7. 재사용 금지 값
table(t='SYS_RETIRED_KEY', ko='재사용 금지 값', en='Reserved Key',
 desc='지운 행의 재사용 금지 값(업무 코드, 번호) 1개마다 1행 (선행 4, SY-14 A). 원래 행을 지우기 전에 같은 트랜잭션에서 옮긴다. 새 값을 만들 때 현재 테이블 UK와 이 테이블을 함께 확인한다(앱 검사, 발번은 부모 행 잠금 뒤). '
      '품번 발번은 "같은 접두어의 현재 품번과 보관 품번 중 최대 일련번호 + 1"(상품 M-9 B)이라 이 UK의 앞부분 범위 검색(`LIKE \'MS26STS%\'`)을 쓴다. 개인정보는 없다. '
      '예: 승인 전에 삭제된 `MS26STS003` → (`STYLE_NO`, `MS26STS003`, `PRD_STYLE`, 원래 ID 9, 사유 승인 전 삭제). 다음 발번은 `MS26STS004`.',
 basis='SY-14 A, SY-15 A, 선행 4, 상품 M-9 B·PC-122 A·PC-223 A·PC-237 A·PC-250 A, 주문 3-5 A·10-10 C, 결제 2-8 B·5-9 A, WMS WC-1 A, 관리자 AD 역할 코드, SY-20 A',
 pk='대리 PK `AUTO_INCREMENT`',
 delete='지우지 않음 (영구, SY-15 A)',
 part='없음', keep='영구 (SY-15 A)',
 cols=[
 ('식별', [
  ('RETIRED_KEY_ID','재사용 금지 값 ID','Reserved Key Unique Identifier',ID,'N','','PK',''),
  ('RETIRED_KEY_TYPE_CD','재사용 금지 값 유형 코드','Reserved Key Type Code','VARCHAR(30)','N','','UK, CK (값 목록)','어느 종류의 값인지 (SY-14 A). 유형이 늘면 값 행만 더한다.'),
  ('RETIRED_KEY_VAL','재사용 금지 값','Reserved Key Value','VARCHAR(100)','N','','UK',
   '원래 값 그대로. 대소문자를 가린다(`utf8mb4_bin`, MY-5 A). (유형, 값) UK가 같은 값을 두 번 옮기는 것을 막는다. 현재 테이블과의 중복은 앱 검사 + 매일 검증 (SY-14 A).'),
 ]),
 ('원래 행', [
  ('SOURCE_TABLE_NM','원본 테이블 물리명','Source Table Physical Name','VARCHAR(64)','N','','','예: `PRD_STYLE` (SY-15 A).'),
  ('SOURCE_ROW_ID','원본 행 ID','Source Row Identifier',ID,'N','','','지운 행의 PK 값(값 참조). 고객센터가 "이 번호가 무엇이었나"를 추적한다 (SY-15 A).'),
  ('RETIREMENT_REASON_CD','재사용 금지 값 이동 사유 코드','Reserved Key Move Reason Code','VARCHAR(30)','N','','CK (값 목록)','왜 원래 행을 지웠는지 (SY-15 A). 옮긴 일시·행위자는 시스템 컬럼.'),
  ('SOURCE_CREATED_AT','원본 행 생성 일시','Source Row Created At',TS,'N','','','원래 행의 `CREATED_AT` (SY-15 A).'),
 ]),
 ],
 idx=['UK `UK_SYS_RETIRED_KEY_RETIRED_KEY_TYPE_CD_RETIRED_KEY_VAL` (`RETIRED_KEY_TYPE_CD`, `RETIRED_KEY_VAL`) (재사용 금지, 접두어 범위 검색, SY-14 A)'],
 check=[])

# =========================================================== 8. 인증번호
table(t='SYS_VERIFICATION_CODE', ko='인증번호', en='Verification Code',
 desc='우리가 보낸 인증번호 1개마다 1행 (SY-16 A, 선행 9: Redis 대신 DB). 이메일 변경, 환불 계좌 1원 인증, 선물 받는 사람 확인, 관리자 로그인 2차 인증, 비회원 주문 조회 비밀번호 재설정을 목적 코드로 담는다. '
      '외부 업체 본인인증(CI)은 회원 외부 인증 연동 로그가 맡는다. 번호는 HMAC 해시로만 두고, 확인은 조건부 UPDATE로 한 번만 성공한다 (SY-17 A). 대상은 유형 + ID 값 참조 (SY-18 A). '
      '예: 선물 받는 사람에게 `482913`(유효 3분, 시도 5회) → 두 번 틀리고 세 번째 성공이면 틀린 횟수 2, 사용 일시 기록. '
      '문자·이메일은 알림 대기열을 거치지 않는다: 이 행을 커밋한 같은 요청이 알림 발송 행(알림 종류 `SYS_VERIFICATION_CODE`, 채널은 이 행의 전달 채널, SY-49 A)을 발송 중으로 넣고 업체를 바로 호출하며, 번호 원문은 그 요청의 메모리에만 있다. 실패해도 재시도·채널 대체 없이 다시 받기로 새 행을 만든다 (SY-47 A).',
 basis='SY-16 A, SY-17 A, SY-18 A, SY-19 A, 선행 5·9·14, 회원 C-8·C-25·43-2 C, 주문 OC-111 A, 관리자 AD-16',
 pk='대리 PK `AUTO_INCREMENT`',
 delete='사용·무효·만료가 된 행은 정책값 일수(예: 7일) 뒤 일 배치가 나눠서 DELETE. 보유 공통 컬럼은 두지 않고 만료 일시가 삭제 기준이다 (SY-19 A, 회원 기기 세션과 같은 방식)',
 part='없음 (받는 FK 없음, 하루 수천 행)', keep='만료·사용·무효 + 정책값 일수 (SY-19 A)',
 cols=[
 ('식별', [
  ('VERIFICATION_CODE_ID','인증번호 ID','Verification Code Unique Identifier',ID,'N','','PK',
   '주문 처리 기록 `VERIFICATION_CODE_ID`(선물 수락, 주문 OC-207 C)가 값으로 가리킨다. 행이 7일 뒤 지워지므로 FK는 걸지 않는다.'),
 ]),
 ('목적·대상', [
  ('VERIFICATION_PURPOSE_CD','인증 목적 코드','Verification Purpose Code','VARCHAR(40)','N','','CK (값 목록)','무엇을 위한 인증인지. 만료 시간·시도 한도는 목적별 정책값 (SY-16 A).'),
  ('VERIFICATION_CHANNEL_CD','인증번호 전달 채널 코드','Verification Delivery Channel Code','VARCHAR(30)','N','','CK (값 목록)','문자, 이메일, 1원 입금 적요 (SY-16 A).'),
  ('VERIFICATION_TARGET_TYPE_CD','인증 대상 유형 코드','Verification Target Type Code','VARCHAR(20)','N','','CK (값 목록)','회원, 관리자, 주문 (SY-18 A), 문의, 그리고 아직 대상 행이 없는 연락처 (고객센터 CL-221 A).'),
  ('TARGET_ID','인증 대상 ID','Verification Target Identifier',ID,'Y','','IX (FK 없음), CK (테이블 수준)',
   '회원 ID, 관리자 ID, 주문 ID, 문의 ID(값 참조). 비회원이 문의를 처음 낼 때는 문의 행이 아직 없어 NULL이고, 앞 번호의 무효 처리와 발송 수는 수신처 해시로 찾는다 (고객센터 CL-221 A). 행이 며칠만 살아 매일 검증 대상에서 뺀다 (SY-18 A). 비회원 조회는 주문번호로 주문을 찾은 뒤 그 주문 ID.'),
 ]),
 ('수신처·대기값', [
  ('RECIPIENT_HASH','수신처 해시','Recipient Hash','BINARY(32)','N','','IX',
   '휴대폰 번호·이메일을 정규화한 HMAC-SHA256 (선행 5). 수신처별 발송 수 제한을 이 값으로 센다 (SY-17 A, SY-18 A). 1원 인증은 계좌 번호 해시.'),
  ('RECIPIENT_ENC','수신처 암호문','Recipient Ciphertext','VARBINARY(283)','N','','','다시 보내기용 수신처 원문 암호문(AES-256-GCM, 이메일 254자 + 29바이트, 회원 이메일과 같은 크기, SY-18 A).'),
  ('HASH_KEY_VER','해시 키 버전','Hash Key Version','VARCHAR(20)','N','','',
   '수신처 해시와 인증번호 해시에 쓴 HMAC 키 버전 (회원 C-25 방식, SY-17 A). 행이 며칠만 살아 키를 바꿔도 다시 계산하지 않는다.'),
  ('PENDING_VALUE_ENC','인증 대기값 암호문','Pending Value Ciphertext','VARBINARY(283)','Y','','',
   '인증이 끝나면 반영할 값. 이메일 변경의 새 주소 암호문이다(인증 전에는 회원 상세에 넣지 않음, 회원 C-8). 목적이 이메일 변경이면 NOT NULL, 아니면 NULL (CK, SY-18 A). 1원 인증은 회원 설정의 계좌를 쓰고 이 칸은 NULL.'),
 ]),
 ('인증번호', [
  ('VERIFICATION_CODE_HASH','인증번호 해시','Verification Code Hash','BINARY(32)','N','','',
   '보낸 번호의 HMAC-SHA256(행의 해시 키 버전). 6자리라 키 없는 해시는 금방 풀리므로 HMAC이다. 원문은 두지 않는다 (SY-17 A).'),
  ('EXPIRES_AT','인증번호 만료 일시','Verification Code Expires At',TS,'N','','IX','발급 시각 + 목적별 정책값. 지나면 확인 UPDATE가 0건이 된다 (SY-17 A).'),
  ('ATTEMPT_LIMIT_CNT','인증 시도 한도','Verification Attempt Limit','INT','N','','CK (>= 1)','발급 때 목적별 정책값을 복사 (SY-17 A). 정책값이 바뀌어도 이미 보낸 번호는 그대로.'),
  ('FAILED_ATTEMPT_CNT','인증 실패 횟수','Verification Failed Attempt Count','INT','N','0','CK (>= 0)',
   '틀릴 때마다 조건부 UPDATE로 1 올린다. 한도에 닿으면 같은 UPDATE에서 무효(`ATTEMPT_EXCEEDED`) (SY-17 A).'),
 ]),
 ('사용·무효', [
  ('VERIFIED_AT','인증 성공 일시','Verified At',TS,'Y','','',
   '확인 성공 시각. 확인은 조건부 UPDATE: `VERIFIED_AT IS NULL AND INVALIDATED_AT IS NULL AND EXPIRES_AT > 지금 AND FAILED_ATTEMPT_CNT < ATTEMPT_LIMIT_CNT AND 해시 일치`일 때만 채우고, 0건이면 실패. 두 탭에서 동시에 확인해도 한 번만 성공한다 (SY-17 A).'),
  ('INVALIDATED_AT','인증번호 무효 일시','Invalidated At',TS,'Y','','',
   '다시 보내기, 시도 초과, 만료 정리, 취소로 더 쓸 수 없게 된 시각. 다시 보내면 같은 목적·대상의 미사용 행을 새 행 INSERT와 같은 트랜잭션에서 무효로 한다 (SY-17 A).'),
  ('INVALIDATION_REASON_CD','인증번호 무효 사유 코드','Invalid Reason Code','VARCHAR(30)','Y','','CK (값 목록)','무효 일시와 함께 NULL / NOT NULL (CK, SY-17 A).'),
 ]),
 ],
 idx=['IX `IX_SYS_VERIFICATION_CODE_VP_CD_VTT_CD_TGT_ID_CREATED_AT` (`VERIFICATION_PURPOSE_CD`, `VERIFICATION_TARGET_TYPE_CD`, `TARGET_ID`, `CREATED_AT`) (다시 보내기 무효 처리, 대상별 발송 수, SY-17 A) (원래 이름 `IX_SYS_VERIFICATION_CODE_VERIFICATION_PURPOSE_CD_VERIFICATION_TARGET_TYPE_CD_TARGET_ID_CREATED_AT`)',
      'IX `IX_SYS_VERIFICATION_CODE_RECIPIENT_HASH_CREATED_AT` (`RECIPIENT_HASH`, `CREATED_AT`) (수신처별 발송 간격·하루 발송 수, SY-17 A)',
      'IX `IX_SYS_VERIFICATION_CODE_EXPIRES_AT` (`EXPIRES_AT`) (삭제 배치, SY-19 A)'],
 check=['`VERIFICATION_PURPOSE_CD` = \'EMAIL_CHANGE\'이면 `PENDING_VALUE_ENC` IS NOT NULL, 아니면 IS NULL (SY-18 A)',
        '(`INVALIDATED_AT` IS NULL AND `INVALIDATION_REASON_CD` IS NULL) OR (`INVALIDATED_AT` IS NOT NULL AND `INVALIDATION_REASON_CD` IS NOT NULL)',
        '`VERIFIED_AT` IS NULL OR `INVALIDATED_AT` IS NULL (성공한 번호는 무효로 바꾸지 않음)',
        '`FAILED_ATTEMPT_CNT` <= `ATTEMPT_LIMIT_CNT`',
        '대상 유형이 연락처 ⇔ `TARGET_ID` IS NULL ⇔ 목적이 비회원 문의 접수 (고객센터 CL-221 A)',
        '`VERIFICATION_PURPOSE_CD` = \'REFUND_ACCOUNT_ONE_WON\'이면 `VERIFICATION_CHANNEL_CD` = \'ONE_WON_TRANSFER_MEMO\', 아니면 그 값이 아님 (1원 입금 적요는 1원 인증만)'])

# =========================================================== 9. 외부 업체
table(t='SYS_EXTERNAL_VENDOR', ko='외부 업체', en='External Vendor', ldel=True,
 desc='계약한 외부 업체 1곳마다 1행 (선행 13-6, 규칙 5의 예외, SY-20 A). PG, 간편결제, 본인인증, 택배, 알림 발송, 광고 플랫폼, 현금영수증·세금계산서 대행, 자동 입력 방지 서비스(주문 OC-185 A)를 담는다. '
      '업체 코드는 행위자 기록(`EXTERNAL` + 업체 코드, 선행 8)과 같은 값이다. 연동 키·비밀값은 두지 않는다(결제는 `PAY_PG_SETTING`, 나머지는 비밀 저장소). '
      '다른 도메인은 지금처럼 업체 ID FK(회원 본인인증 업체·광고 플랫폼, 배송 택배사)와 업체 코드(결제 `PG_CD`, 현금영수증 발행 대행)로 가리키고, 코드 참조는 앱 검사 + 매일 검증 (SY-20 A). '
      '예: 토스페이먼츠 = ID 3, `TOSS_PAYMENTS`. CJ대한통운 = ID 5, `CJ_LOGISTICS`.',
 basis='SY-20 A, 선행 4·8·13, 규칙 5(예외 13-6), 주문 OC-185 A',
 pk='대리 PK `AUTO_INCREMENT`',
 delete='논리 삭제 (마스터, 선행 4). 다른 테이블이 가리키거나 행위자 식별자로 쓴 업체는 물리 삭제하지 않는다. 물리 삭제 때는 업체 코드를 `SYS_RETIRED_KEY`로 옮긴다',
 part='없음 (수십 행)', keep='-',
 cols=[
 ('식별', [
  ('EXTERNAL_VENDOR_ID','외부 업체 ID','External Vendor Unique Identifier',ID,'N','','PK','회원·배송 테이블이 FK로 가리킨다 (SY-20 A).'),
  ('VENDOR_CD','외부 업체 코드','External Vendor Code','VARCHAR(30)','N','','UK',
   '영문 대문자 업체 코드. 예: `TOSS_PAYMENTS`. 행위자 식별자와 결제 `PG_CD`가 이 값을 쓴다. 바꾸거나 재사용하지 않는다 (SY-20 A, 선행 4).'),
  ('VENDOR_TYPE_CD','외부 업체 유형 코드','External Vendor Type Code','VARCHAR(30)','N','','CK (값 목록)','업체가 맡은 업무 (SY-20 A).'),
  ('VENDOR_NM','외부 업체명','External Vendor Name','VARCHAR(50)','N','','','예: 토스페이먼츠. 개인정보 처리방침의 처리 위탁 업체 이름으로도 쓴다.'),
  ('BUSINESS_REGISTRATION_NO','사업자등록번호','Business Registration Number','VARCHAR(12)','Y','','','하이픈 포함 12자. 해외 업체는 NULL.'),
 ]),
 ('계약·담당', [
  ('CONTRACT_START_DT','계약 시작 일자','Contract Start Date','DATE','Y','','',''),
  ('CONTRACT_END_DT','계약 종료 일자','Contract End Date','DATE','Y','','','자동 연장 계약이면 NULL. 두 일자가 모두 있으면 시작 ≤ 종료 (CK).'),
  ('RESPONSIBLE_ADMIN_USER_ID','외부 업체 담당 관리자 ID','Responsible Administrator Identifier',ID,'Y','','FK → `SYS_ADMIN_USER`',
   '계약·장애 연락을 맡은 관리자 (SY-20 A). 퇴사하면 다른 관리자로 바꾼다.'),
  ('CUSTOMER_SERVICE_PHONE_NO','업체 고객센터 전화번호','Vendor Customer Service Phone Number','VARCHAR(20)','Y','','','업체 대표 연락처(개인정보 아님).'),
 ]),
 ('사용', [
  yn('USE_YN','사용 여부','External Vendor In-Use Flag','Y','N이면 새 연동에 쓰지 않는다. 이미 저장된 행은 그대로 가리킨다. 삭제와 별개 (선행 4).'),
  ('STOP_REASON_CN','사용 중지 사유','External Vendor Use Stop Reason','VARCHAR(200)','Y','','','`USE_YN = N`이면 NOT NULL (CK, SY-20 A).'),
  ('MEMO_CN','메모','External Vendor Memo','VARCHAR(1000)','Y','','','운영 메모. 비밀값을 적지 않는다.'),
 ]),
 ],
 idx=['UK `UK_SYS_EXTERNAL_VENDOR_VENDOR_CD` (`VENDOR_CD`) (재사용 금지, 선행 4)',
      'IX `IX_SYS_EXTERNAL_VENDOR_RESPONSIBLE_ADMIN_USER_ID` (`RESPONSIBLE_ADMIN_USER_ID`) (FK)'],
 check=['`CONTRACT_START_DT` IS NULL OR `CONTRACT_END_DT` IS NULL OR `CONTRACT_START_DT` <= `CONTRACT_END_DT` (하나라도 NULL이면 통과)',
        '`USE_YN` = \'N\'이면 `STOP_REASON_CN` IS NOT NULL'])

# =========================================================== 10. 영업일 달력
table(t='SYS_BUSINESS_CALENDAR', ko='업무일 달력', en='Business Calendar',
 desc='모든 날짜마다 1행 (SY-21 A). 법정 영업일, 출고 작업일, 택배 집화일을 따로 둔다. 기한 계산은 "다음 N개 Y 날짜"다. '
      '회사 사정 휴무는 출고 작업만 쉬고 법정 영업일로는 센다(고객에게 불리하게 기한이 늘지 않게). 매년 다음 해 행을 Flyway로 만들고 임시 공휴일은 관리자 화면에서 고친다. 이미 계산해 저장한 기한은 고치지 않는다 (배송 DC-3 A). '
      '예: 2026-12-25 성탄절 (N, N, N, 공휴일), 2027-01-04 시무식 (Y, N, Y, 회사 휴무), 8월 택배 없는 날 (Y, Y, N, 택배 휴무).',
 basis='SY-21 A, SY-32 A, 주문 1-8 A·OC-2 A, 배송 DC-3 A·DC-26 A·DC-54 A',
 pk='자연 PK `CALENDAR_DT` (DATE). 날짜마다 1행이라 대리 PK를 두지 않는다 (규칙 1 대리 PK의 예외, SY-21 A)',
 delete='지우지 않음 (지난 날짜도 기한 재계산·감사에 씀)', part='없음 (1년 365행)', keep='영구',
 cols=[
 ('식별', [
  ('CALENDAR_DT','달력 일자','Calendar Date','DATE','N','','PK','KST 기준 날짜 (MY-4 A).'),
 ]),
 ('구분', [
  yn('BUSINESS_DAY_YN','법정 영업일 여부','Statutory Business Day Flag','Y','주말·공휴일·대체·임시 공휴일이면 N. 공급 기한·환급 기한 같은 법정 "영업일" 계산에 쓴다 (주문 1-8 A). 회사 휴무·택배 휴무는 Y. 회사 휴무를 영업일로 세면 기한이 짧아지는 쪽이라 해석과 관계없이 법정 기한 안이다. '
      '토요일·일요일·공휴일·대체공휴일(관공서의 공휴일에 관한 규정 3조)·노동절(5월 1일, 공휴일에 관한 법률 2조 5호)은 N (SY-32 A)'),
  yn('SHIPMENT_WORK_YN','출고 작업일 여부','Shipping Work Day Flag','Y','창고가 출고하는 날. 회사 휴무면 N (배송 DC-54 A 내부 목표일).'),
  yn('COURIER_PICKUP_YN','택배 집화 가능 여부','Carrier Pickup Available Flag','Y','택배사가 집화하는 날. 택배 없는 날이면 N. 도착 예정일 계산에 쓴다 (배송 DC-26 A).'),
  ('HOLIDAY_NM','휴일명','Holiday Name','VARCHAR(30)','Y','','','예: 성탄절, 시무식, 택배 없는 날. 세 구분이 모두 Y인 날은 NULL.'),
  ('HOLIDAY_TYPE_CD','휴일 구분 코드','Holiday Type Code','VARCHAR(30)','Y','','CK (값 목록)','세 구분이 모두 Y이면 NULL, 하나라도 N이면 NOT NULL (CK, SY-21 A).'),
 ]),
 ],
 idx=[],
 check=['(`BUSINESS_DAY_YN` = \'Y\' AND `SHIPMENT_WORK_YN` = \'Y\' AND `COURIER_PICKUP_YN` = \'Y\' AND `HOLIDAY_TYPE_CD` IS NULL) OR (NOT (`BUSINESS_DAY_YN` = \'Y\' AND `SHIPMENT_WORK_YN` = \'Y\' AND `COURIER_PICKUP_YN` = \'Y\') AND `HOLIDAY_TYPE_CD` IS NOT NULL)'])

# =========================================================== 11. 앱 버전
table(t='SYS_APP_VERSION', ko='앱 버전 기준', en='App Version Policy',
 desc='앱 운영체제마다 1행 (선행 10 전용 테이블, SY-22 B). 최신·권장·최소 지원 버전만 둔다. 앱은 실행할 때 자기 버전을 이 값과 비교해 최소 미만이면 강제 업데이트, 권장 미만이면 안내한다. '
      '회원 기기 세션의 앱 버전(`MBR_DEVICE_SESSION.APP_VER`)도 이 값과 비교한다. 바꾼 경위는 데이터 변경 로그에 남는다 (SY-22 B). 예: iOS (최신 2.3.0, 권장 2.2.0, 최소 2.0.0), Android (2.3.1, 2.2.0, 2.0.0).',
 basis='SY-22 B, 선행 10, SY-5 A',
 pk='대리 PK `AUTO_INCREMENT`', delete='지우지 않음 (운영체제마다 1행)', part='없음 (2행)', keep='-',
 cols=[
 ('식별', [
  ('APP_VERSION_ID','앱 버전 기준 고유 식별 번호','App Version Policy Unique Identifier',ID,'N','','PK',''),
  ('APP_OS_CD','앱 운영체제 코드','App Operating System Code','VARCHAR(20)','N','','UK, CK (값 목록)',
   '회원 운영체제 그룹 `OPERATING_SYSTEM`(1002) 값 가운데 앱이 있는 iOS·Android만 (CK, SY-22 B).'),
 ]),
 ('버전', [
  ('LATEST_APP_VER','최신 앱 버전','Latest App Version','VARCHAR(20)','N','','','스토어에 나온 가장 최근 버전. 예: `2.3.0`.'),
  ('RECOMMENDED_APP_VER','권장 앱 버전','Recommended App Version','VARCHAR(20)','N','','','이보다 낮으면 "새 버전이 있어요" 안내.'),
  ('MIN_SUPPORTED_APP_VER','최소 지원 앱 버전','Minimum Supported App Version','VARCHAR(20)','N','','','이보다 낮으면 강제 업데이트. 버전 비교는 점으로 나눈 숫자 비교(앱이 함). [확인 필요: 세 값의 대소(최소 ≤ 권장 ≤ 최신)는 문자열 비교로 CHECK 불가라 저장 때 앱 검사]'),
 ]),
 ],
 idx=['UK `UK_SYS_APP_VERSION_APP_OS_CD` (`APP_OS_CD`) (운영체제마다 1행, SY-22 B)'],
 check=[])

# =========================================================== 12. 검색어 원본 로그
table(t='SYS_SEARCH_KEYWORD_LOG', ko='검색어 원본 로그', en='Search Keyword Log',
 desc='검색 1번마다 1행 (SY-23 A, 선행 12: 행동 로그는 외부 도구, 검색어 원본만 DB). 결과 0건 검색어, 동의어 작업, 회원별 최근 검색어에 쓴다. '
      '탈퇴 확정 때 회원 ID는 지우지 않고 1년 안에 파티션째 지워진다(처리방침 고지). 검색 기능과 함께 3차(차수 계획 차수-10 A). 예: 회원 1001이 앱에서 "울 코트 블랙" → 결과 12건 1행.',
 basis='SY-23 A, 선행 12, 회원 28-16, MY-7 A',
 pk='복합 PK (`SEARCH_KEYWORD_LOG_ID` `AUTO_INCREMENT`, `SEARCHED_AT`) (MY-7 A)',
 delete='기록한 달의 말일부터 1년이 지난 월 파티션을 통째로 지움 (28-16, SY-23 A, SY-43 A)',
 part=MONTH_PART.format(c='검색 일시 `SEARCHED_AT`'), keep='기록한 달의 말일부터 1년 (28-16, SY-43 A)',
 cols=[
 ('식별', [
  ('SEARCH_KEYWORD_LOG_ID','검색어 로그 고유 식별 번호','Search Keyword Log Unique Identifier',ID,'N','','PK',''),
  ('SEARCHED_AT','검색 일시','Searched At',TS,'N','CURRENT_TIMESTAMP(6)','PK, 파티션 키','월 파티션 키 (SY-23 A).'),
 ]),
 ('검색어', [
  ('SEARCH_KEYWORD_CN','검색어 원문','Search Keyword Raw Text','VARCHAR(100)','N','','','고객이 입력한 그대로 (SY-23 A).'),
  ('NORMALIZED_SEARCH_KEYWORD_CN','정규화 검색어','Normalized Search Keyword','VARCHAR(100)','N','','IX','앞뒤·연속 공백과 대소문자를 정리한 값. 집계 기준 (SY-23 A).'),
  ('RESULT_CNT','검색 결과 건수','Search Result Count','INT','N','','CK (>= 0)','0이면 결과 없는 검색어 집계 대상.'),
  ('FILTER_JSON','적용 필터','Applied Filter','JSON','Y','','','검색과 함께 적용한 필터(분류, 가격대, 사이즈 등). 예: `{"category":"OUTER","size":["M"]}`.'),
 ]),
 ('경로·회원', [
  ('SALES_CHANNEL_CD','판매 채널 코드','Sales Channel Code','VARCHAR(20)','N','','CK (값 목록)','회원 그룹 `SALES_CHANNEL`(1001) 재사용 (선행 10, 값 목록 CK를 함께 고친다).'),
  ('OS_CD','기기 운영체제 코드','Device Operating System Code','VARCHAR(20)','Y','','CK (값 목록)','회원 그룹 `OPERATING_SYSTEM`(1002) 재사용 (값 목록 CK를 함께 고친다). 알 수 없으면 NULL.'),
  ('SEARCH_ENTRY_POINT_CD','검색 화면 위치 코드','Search Entry Point Code','VARCHAR(30)','N','','CK (값 목록)','어디서 검색했는지. 값 6개 (SY-23 A, SY-40 B).'),
  ('MEMBER_ID','검색 회원 식별 번호','Searching Member Identifier',ID,'Y','','IX (FK 없음)','값 참조. 비회원이면 NULL (SY-23 A). 회원이 탈퇴 확정되면 일 배치가 그 회원 행을 NULL로 바꾸고 검색어·건수는 남긴다 (개인정보 보호법 21조 1항, SY-31 A).'),
 ]),
 ],
 idx=['IX `IX_SYS_SEARCH_KEYWORD_LOG_NORM_SEARCH_KEYWORD_CN_SEARCHED_AT` (`NORMALIZED_SEARCH_KEYWORD_CN`, `SEARCHED_AT`) (검색어별 집계) (원래 이름 `IX_SYS_SEARCH_KEYWORD_LOG_NORMALIZED_SEARCH_KEYWORD_CN_SEARCHED_AT`)',
      'IX `IX_SYS_SEARCH_KEYWORD_LOG_MEMBER_ID_SEARCHED_AT` (`MEMBER_ID`, `SEARCHED_AT`) (회원별 최근 검색어)'],
 check=[])

# =========================================================== 13. 접근 IP 예외
table(t='SYS_IP_ACCESS_EXCEPTION', ko='접근 차단 IP 예외', en='IP Access Exception', ldel=True,
 desc='IP·대역 차단에서 뺄 IP 또는 CIDR 대역 1개마다 1행 (SY-27 A, 주문 OC-189 B 넘김). 지금 대상 기능은 비회원 주문 조회 하나다(주문 OC-87 B·OC-176 A·OC-177 A). '
      '판정 순서 맨 앞에서 예외 대역이면 IP·대역 차단만 건너뛰고, 주문별 잠금(비밀번호 틀림 횟수)은 그대로 적용한다. 적용 종료 일시가 필수라 영구 예외는 없다. '
      '관리자 즉시 해제는 테이블을 따로 두지 않고 짧은 종료 일시의 예외 행으로 한다. 변경은 데이터 변경 로그에 남는다. 예: 고객센터 사무실 `203.0.113.10`, 기업 고객 대역 `198.51.100.0/24`.',
 basis='SY-27 A, 주문 OC-87 B·OC-176 A·OC-177 A·OC-187 A·OC-189 B, SY-5 A',
 pk='대리 PK `AUTO_INCREMENT`',
 delete='논리 삭제 (설정, 선행 4). 1년 뒤 물리 삭제',
 part='없음 (수십 행)', keep='논리 삭제 + 1년',
 cols=[
 ('식별', [
  ('IP_ACCESS_EXCEPTION_ID','접근 차단 IP 예외 고유 식별 번호','IP Access Exception Unique Identifier',ID,'N','','PK',''),
  ('TARGET_FUNCTION_CD','예외 대상 기능 코드','Exception Target Function Code','VARCHAR(30)','N','','CK (값 목록)','어느 차단 판정에서 뺄지. 나중에 회원 로그인 차단 예외에도 같은 테이블을 쓴다 (SY-27 A).'),
 ]),
 ('대역', [
  ('IP_RANGE_VAL','IP 또는 CIDR 대역','IP Address or CIDR Range','VARCHAR(50)','N','','','관리자가 입력한 그대로. 예: `203.0.113.10`, `198.51.100.0/24`, IPv6 대역.'),
  ('RANGE_START_ADDRESS_VAL','대역 시작 주소 이진값','Range Start Address Binary Value','VARBINARY(16)','N','','IX',
   '`INET6_ATON`으로 바꾼 시작 주소(IPv4 4바이트, IPv6 16바이트). 판정은 `요청 주소 BETWEEN 시작 AND 끝`이고 길이가 같은 행만 본다 (SY-27 A).'),
  ('RANGE_END_ADDRESS_VAL','대역 끝 주소 이진값','Range End Address Binary Value','VARBINARY(16)','N','','IX','끝 주소. 단일 IP면 시작과 같다. 시작 ≤ 끝, 두 값의 길이가 같다 (CK).'),
 ]),
 ('사유·기간', [
  ('EXCEPTION_REASON_DESC','예외 사유','Exception Reason','VARCHAR(500)','N','','','예: 고객센터 상담원 대리 조회, 단체 선물 기업 고객 (SY-27 A).'),
  ('APPLY_START_AT','예외 적용 시작 일시','Exception Apply Start At',TS,'N','','',''),
  ('APPLY_END_AT','예외 적용 종료 일시','Exception Apply End At',TS,'N','','','필수. 영구 예외를 막는다. 시작보다 늦다 (CK, SY-27 A).'),
  ('REGISTERED_ADMIN_USER_ID','등록 관리자 식별 번호','Registering Administrator Identifier',ID,'N','','FK → `SYS_ADMIN_USER`','예외를 등록한 관리자 (SY-27 A).'),
  yn('USE_YN','IP 예외 사용 여부','IP Exception In-Use Flag','Y','N이면 기간 안이어도 적용하지 않는다. 삭제와 별개 (선행 4).'),
 ]),
 ],
 idx=['IX `IX_SYS_IP_ACCESS_EXCEPTION_TGT_FUNC_CD_RANGE_STRT_ADDRESS_VAL` (`TARGET_FUNCTION_CD`, `RANGE_START_ADDRESS_VAL`) (판정 조회: 시작 ≤ 요청 주소인 행을 찾고 끝 주소로 거름, 수십 행) (원래 이름 `IX_SYS_IP_ACCESS_EXCEPTION_TARGET_FUNCTION_CD_RANGE_START_ADDRESS_VAL`)',
      'IX `IX_SYS_IP_ACCESS_EXCEPTION_REGISTERED_ADMIN_USER_ID` (`REGISTERED_ADMIN_USER_ID`) (FK)'],
 check=['`APPLY_START_AT` < `APPLY_END_AT`',
        'LENGTH(`RANGE_START_ADDRESS_VAL`) = LENGTH(`RANGE_END_ADDRESS_VAL`) AND `RANGE_START_ADDRESS_VAL` <= `RANGE_END_ADDRESS_VAL`'])

TABLE_GROUPS = [
 ('상태 이력·감사 로그', ['SYS_STATUS_HIST', 'SYS_DATA_CHANGE_LOG', 'SYS_ADMIN_ACTION_LOG', 'SYS_PII_ACCESS_LOG', 'SYS_PII_ACCESS_LOG_SUBJECT']),
 ('분리 보관·재사용 금지', ['SYS_PII_ARCHIVE', 'SYS_RETIRED_KEY']),
 ('인증·접근 제어', ['SYS_VERIFICATION_CODE', 'SYS_IP_ACCESS_EXCEPTION']),
 ('기준 정보', ['SYS_EXTERNAL_VENDOR', 'SYS_BUSINESS_CALENDAR', 'SYS_APP_VERSION']),
 ('검색 로그', ['SYS_SEARCH_KEYWORD_LOG']),
]

# ---------------- 코드 값: (코드, 한글, 영문, 설명, 정렬)
def vals(*rows): return [(c, k, e, d, n * 10) for n, (c, k, e, d) in enumerate(rows, 1)]
CODES = {
 'TARGET_TABLE_NM': vals(
  ('MBR_MEMBER', '회원', 'Member', '회원 상태 `MEMBER_STATUS_CD`, 탈퇴 신청·철회 (회원 C-125 A). 보관: 탈퇴 확정 + 3년, 일 배치 (SY-3 A, SY-73 A)'),
  ('PRD_SEASON', '상품 시즌', 'Product Season', '운영 상태 `SEASON_STATUS_CD` (상품 PC-240 A). 보관: 원래 행과 같이. 마스터를 지우지 않으므로 이력도 지우지 않는다. 시즌은 스타일이 가리키면 물리 삭제하지 않는다 (SY-74 A)'),
  ('PRD_STYLE', '상품 스타일', 'Product Style', '판매 등록 검수 상태 `REGISTRATION_STATUS_CD`, 판매 상태 `SALE_STATUS_CD`. 보관: 원래 행과 같이. 마스터를 지우지 않으므로 이력도 지우지 않는다. 승인 전 삭제된 스타일(과 그 컬러·SKU)의 이력만 삭제 + 1년 뒤 일 배치가 지운다 (SY-74 A)'),
  ('PRD_STYLE_COLOR', '상품 스타일 컬러', 'Product Style Color', '컬러 판매 상태, 신규 예약 중지·재개 (상품 PC-130 A). 보관: 원래 행과 같이. 마스터를 지우지 않으므로 이력도 지우지 않는다. 승인 전 삭제된 스타일(과 그 컬러·SKU)의 이력만 삭제 + 1년 뒤 일 배치가 지운다 (SY-74 A)'),
  ('PRD_SKU', '상품 SKU', 'Product SKU', 'SKU 판매 상태, 신규 예약 중지·재개 (상품 PC-140 A). 보관: 원래 행과 같이. 마스터를 지우지 않으므로 이력도 지우지 않는다. 승인 전 삭제된 스타일(과 그 컬러·SKU)의 이력만 삭제 + 1년 뒤 일 배치가 지운다 (SY-74 A)'),
  ('PRD_STYLE_DISPLAY_CONTENT_HIST', '상품 표시 내용 이력', 'Product Display Content History', '표시 내용 검수 상태 (상품 PC-201 A). 표시 내용 이력이 승인 근거로 스타일 대상 행을 FK로 가리킴 (SY-3 A). 보관: 원래 행과 같이, 표시 내용 이력 삭제 배치(최소 보존 일시 경과)가 같은 트랜잭션에서 표시 내용 이력 행 → 그 행 대상 상태 이력 순으로 지운다. 스타일 대상 승인 행은 SY-74 A로 지우지 않아 FK 오류가 없다 (SY-75 A)'),
  ('INV_INBOUND_PLAN', '입고 예정', 'Inbound Plan', '입고 차수 신규 예약 중지 (재고 IC-442 A). 보관: 원래 행과 같이, 입고 예정 삭제 배치(종료 + 5년, 가리키는 행 없을 때)가 같은 트랜잭션에서 함께 지운다 (SY-76 A)'),
  ('MBR_MEMBER_ELIGIBILITY', '회원 자격·실적', 'Member Eligibility', '특수 자격 승인 상태 `QUALIFICATION_APPROVAL_STATUS_CD`, 임직원 자격 `EMPLOYEE_YN` (C-351 A). 2차'),
  ('INV_FREEBIE_STOCK', '사은품 현재고', 'Freebie Stock', '증정 운영 상태 (재고 IC-382~IC-395). 2차'),
  ('INV_MONTHLY_CLOSING', '재고 월 마감', 'Monthly Stock Closing', '월 마감 상태와 정정. 10년 보존 (재고 IC-256 A). 2차'),
  ('PRM_CAMPAIGN', '캠페인', 'Campaign', '캠페인 상태 `CAMPAIGN_STATUS_CD` (프로모션 PM-170 A). 보관: 원래 행과 같이. 2차'),
  ('MBR_SANCTION', '회원 기능별 제재', 'Member Sanction', '제재 상태 `SANCTION_STATUS_CD`와 해제 요청·거절·승인 (회원 C-325 A). 보관: 원래 행과 같이. 2차'),
  ('PAY_RECONCILIATION_MISMATCH', '대사 불일치', 'Reconciliation Mismatch', '해결 상태 `MISMATCH_RESOLUTION_STATUS_CD` (결제 PYC-234 A, 해결 이력). 보관: 원래 행과 같이. 2차'),
  ('PAY_DEPOSIT_PAYOUT_REQUEST', '예치금 출금 요청', 'Deposit Payout Request', '출금 상태 `PAYOUT_STATUS_CD` (결제 PYC-231 A, 완료 뒤 되돌아온 이력 PYC-237 A). 보관: 원래 행과 같이. 2차'),
  ('PRM_EXHIBITION', '기획전', 'Exhibition', '전시 상태 `DISPLAY_STATUS_CD` (전시 PM-59 A). 보관: 원래 행과 같이, 기획전을 물리 삭제하는 트랜잭션이 이력도 지움 (SY-57 A). 3차'),
  ('PRM_DISPLAY_CONTENT', '전시 콘텐츠', 'Display Content', '전시 상태 `DISPLAY_STATUS_CD` (전시 PM-59 A). 보관: 원래 행과 같이 (SY-57 A). 3차'),
  ('PRD_STYLE_FUNCTIONAL_CLAIM', '기능성 표시', 'Functional Claim', '상태 `FUNCTIONAL_CLAIM_STATUS_CD` (상품 PC-401 A). 보관: 원래 행과 같이. 3차'),
  ('PRM_DISPLAY_PAGE', '메인 편성 판', 'Display Page', '전시 상태 `DISPLAY_STATUS_CD` (전시 PM-199 A). 보관: 원래 행과 같이. 3차'),
  ('PRM_NOTICE', '공지', 'Notice', '전시 상태 `DISPLAY_STATUS_CD` (전시 PM-59 A, PM-75 A). 보관: 원래 행과 같이 (SY-57 A). 3차'),
  ('PRM_REVIEW', '리뷰', 'Review', '리뷰 상태 `REVIEW_STATUS_CD` (리뷰 PM-121 A). 보관: 원래 행과 같이, 주문 10년 삭제의 리뷰 단계가 함께 지움 (SY-57 A). 3차'),
  ('CLM_INQUIRY', '1:1 문의', 'One-to-One Inquiry', '문의 상태 `INQUIRY_STATUS_CD` (고객센터 CL-60 A). 보관: 원래 행과 같이, 문의 파기(종료 + 3년) 때 함께 지움 (SY-57 A). 3차'),
  ('SCM_SETTLEMENT_AFFILIATE', '제휴처', 'Affiliate', '제휴 상태 `AFFILIATE_STATUS_CD` (정산 WC-38 A). 보관: 원래 행과 같이 (SY-62 A). 4차'),
  ('SCM_SETTLEMENT_AFFILIATE_PAYOUT', '제휴 지급 대장', 'Affiliate Payout', '지급 상태 `AFFILIATE_PAYOUT_STATUS_CD` (정산 WC-38 A, WC-51 A). 보관: 원래 행과 같이 (SY-62 A). 4차'),
  ('SCM_SETTLEMENT_MONTHLY_CLOSING', '월 정산 마감', 'Monthly Settlement Closing', '정산 마감 상태 `SETTLEMENT_CLOSING_STATUS_CD` (정산 WC-51 A). 보관: 원래 행과 같이 (SY-62 A). 4차'),
  ('DLV_WAYBILL_ACCIDENT', '출고 운송장 사고', 'Waybill Accident', '사고 처리 상태 `ACCIDENT_STATUS_CD` (배송 DC-212 A). 보관: 원래 행과 같이, 운송장을 지울 때 함께 지움 (SY-64 A). 2차'),
  ('DLV_PICKUP_WAYBILL_ACCIDENT', '회수 운송장 사고', 'Pickup Waybill Accident', '사고 처리 상태 `ACCIDENT_STATUS_CD` (배송 DC-212 A). 보관: 원래 행과 같이, 회수 운송장을 지울 때 함께 지움 (SY-64 A). 2차'),
  ('SCM_SUPPLIER', '생산 협력사 상세', 'Production Supplier Detail', '거래 상태 (생산·소싱 WC-206 A). 보관: 원래 행과 같이 (SY-67 A). 4차'),
  ('SCM_PRODUCTION_PLAN', '생산 계획', 'Production Plan', '생산 계획 상태 (생산·소싱 WC-215 A). 보관: 원래 행과 같이 (SY-67 A). 4차'),
  ('SCM_PURCHASE_ORDER', '발주', 'Purchase Order', '발주 상태 (생산·소싱 WC-216 A). 보관: 원래 행과 같이 (SY-67 A). 4차'),
  ('SCM_SUPPLIER_PAYMENT', '협력사 지급 건', 'Supplier Payment', '지급 상태 (생산·소싱 WC-241 A). 보관: 원래 행과 같이 (SY-67 A). 4차'),
  ('SCM_COLOR_SWATCH', '기준 견본', 'Color Reference Swatch', '견본 상태 (생산·소싱 WC-249 A). 보관: 원래 행과 같이 (SY-67 A). 4차'),
  ('SCM_VENDOR_RETURN', '업체 반품', 'Vendor Return', '업체 반품 상태 (생산·소싱 WC-411 A). 보관: 원래 행과 같이 (SY-67 A와 같은 기준). 4차'),
  ('SCM_SUPPLIER_BANK_ACCOUNT', '협력사 지급 계좌', 'Supplier Bank Account', '계좌 상태 (생산·소싱 WC-428 C). 보관: 원래 행과 같이 (SY-67 A와 같은 기준). 4차'),
  ('SCM_CARGO_LOSS_CLAIM', '해외 운송 손실 청구', 'Cargo Loss Claim', '청구 상태 (생산·소싱 WC-453 A). 보관: 원래 행과 같이. 4차'),
  ('SCM_RECEIPT', '창고 입고 작업', 'Warehouse Receipt', '입고 작업 상태 (창고 WC-140 B). 피킹은 남기지 않음. 보관: 원래 행과 같이 (SY-68 A). 4차'),
  ('SCM_RECEIPT_INSPECTION', '창고 입고 검수 작업', 'Receipt Inspection', '검수 작업 상태 (창고 WC-140 B). 피킹은 남기지 않음. 보관: 원래 행과 같이 (SY-68 A). 4차'),
  ('SCM_RELOCATION', '창고 선반 이동 작업', 'Relocation Work', '선반 이동 작업 상태 (창고 WC-140 B). 피킹은 남기지 않음. 보관: 원래 행과 같이 (SY-68 A). 4차'),
  ('SCM_STOCKTAKE', '창고 실사 작업', 'Stocktake Work', '실사 상태, 재실사 대기·확정 대기 포함 (창고 WC-140 B). 피킹은 남기지 않음. 보관: 원래 행과 같이 (SY-68 A). 4차'),
  ('SCM_DISPOSAL_WORK', '창고 처분 작업', 'Disposal Work', '처분 상태, 승인 대기·반려 포함 (창고 WC-140 B). 보관은 정산 장부 기간. 피킹은 남기지 않음. 보관: 원래 행과 같이 (SY-68 A). 4차'),
  ('SCM_SET_WORK', '창고 세트 작업', 'Set Breakdown and Assembly Work', '세트 작업 상태 (창고 WC-140 B). 피킹은 남기지 않음. 보관: 원래 행과 같이 (SY-68 A). 4차'),
  ('MBR_ACCOUNT_MERGE_HIST', '회원 계정 병합 이력', 'Member Account Merge History', '병합 상태 `MERGE_STATUS_CD` (회원 C-318 A). 보관: 원래 행과 같이. 2차'),
  ('MBR_PROFILE_IMAGE', '회원 프로필 이미지', 'Member Profile Image', '심사 상태 `INSPECTION_STATUS_CD` (회원 C-320 A). 보관: 원래 행과 같이. 2차'),
  ('MBR_EMPLOYEE_ELIGIBILITY_TERMINATION', '임직원 자격 종료', 'Employee Eligibility Termination', '종료 상태 `TERMINATION_STATUS_CD` (회원 C-351 A). 보관: 원래 행과 같이. 2차')),
 'CHANGE_CHANNEL_CD': vals(('SCREEN', '화면', 'Screen', '고객·관리자 화면 저장. 누가 바꿨는지는 행위자 유형'), ('BATCH', '배치', 'Batch', '배치가 지정 항목을 바꾼 경우 (캐시는 기록하지 않음, 26-2)'),
                           ('API', 'API', 'API', '외부 연동·웹훅이 바꾼 경우')),
 'ACTION_TYPE_CD': vals(('CREATE', '등록', 'Create', ''), ('UPDATE', '수정', 'Update', '내용 수정. 상태 코드만 바꾸거나 상태와 내용을 함께 바꾸면 `STATUS_CHANGE` (SY-37 B)'),
                        ('STATUS_CHANGE', '상태 변경', 'Status Change', '주문 보류·해제, 출고 취소, 사용 중지 등 상태 코드를 바꾼 작업 (SY-37 B)'), ('DELETE', '삭제', 'Delete', '논리·물리 삭제'),
                        ('APPROVE', '승인', 'Approve', '결재·검수 승인'), ('REJECT', '반려', 'Reject', ''), ('RESEND', '재전송', 'Resend', '결제 취소 재전송 등 값 변경 없는 작업'),
                        ('MANUAL_RESOLVE', '예외 수동 처리', 'Manual Resolve', '결제·배송·재고 예외 완료 (결제 3-2 C)'), ('BULK_UPLOAD', '일괄 업로드', 'Bulk Upload', '엑셀 업로드'),
                        ('PROXY_REQUEST', '대리 접수', 'Proxy Request', '고객 대신 탈퇴·취소 등 접수'), ('SETTING_CHANGE', '설정 변경', 'Setting Change', 'PG 설정 (결제 1-5 A), 정책값 등'),
                        ('PII_ACCESS_REVIEW', '접속 기록 점검 완료', 'PII Access Log Review', '접속 기록 정기 점검을 마침. 대상 NULL, 참고 JSON에 점검 기간·유형별 건수·조치 내용 (SY-34 A, 안전성 확보조치 기준 8조 2항)'),
                        ('PERMISSION_REVIEW', '접근 권한 점검 완료', 'Permission Review', '접근 권한 정기 점검을 마침. 점검 1번에 1행, 대상 NULL, 참고 JSON에 점검 기간·점검한 관리자 수·회수·변경 건수·조치 내용 (SY-41 A, 관리자 AD-25 A, 안전성 확보조치 기준 5조 3항)'),
                        ('PII_PURGE_REVIEW', '파기 결과 확인 완료', 'Personal Information Purge Review', '개인정보 보호책임자가 파기 작업 실행 결과를 확인함. 확인 1번에 1행, 대상 NULL, 참고 JSON에 확인 기간·작업별 실행·성공·실패·처리 건수·조치 (SY-42 A, 배치 BT-31 A, 표준 개인정보 보호지침 10조 4항)'),
                        ('PII_BREACH_RESPONSE', '개인정보 유출 대응', 'Personal Information Breach Response', '유출 사고의 인지·통지 요청·게시 시작·게시 종료·신고 단계마다 1행. 대상 NULL, 참고 JSON에 사고 번호(`PIB` + 인지 일자 8자리 + `-` + 2자리 순번)·단계·대상 수·게시 URL (SY-44 A, 알림 NT-31 A, 개인정보 보호법 34조)'),
                        ('STAT_DOWNLOAD', '통계 다운로드', 'Statistics Download', '통계 화면 엑셀 내려받기. 대상 NULL, 참고 JSON에 화면·기간·행 수. 개인정보가 아니라 접속 기록 대상이 아니다 (통계 ST-33 C, ST-37 A)'),
                        ('DATA_EXPORT', '자료 내려받기', 'Data Export', '개인정보가 없는 관리 화면의 엑셀 내려받기(재고 현황 등, 통계 화면은 `STAT_DOWNLOAD`). 대상 NULL, 참고 JSON에 화면·조건·행 수. 개인정보가 없어 접속 기록 대상이 아니다 (구현 IM-509 A)')),
 'RESULT_CD': vals(('SUCCESS', '성공', 'Success', ''), ('FAILED', '실패', 'Failure', '')),
 'ACCESS_TYPE_CD': vals(('VIEW', '조회', 'View', '단건 조회 (31-1)'), ('UNMASK', '마스킹 해제', 'Unmask', '마스킹된 값을 원문으로 봄'), ('UPDATE', '수정', 'Update', ''),
                        ('DOWNLOAD', '다운로드', 'Download', '엑셀 등 파일 내려받기. 대상 정보주체는 상세 테이블 (31-4, SY-10 A, SY-79 A)'), ('DELETE', '삭제', 'Delete', ''),
                        ('BULK_VIEW', '대량 조회', 'Bulk View', '목록 조회. 조건 원문·기준 시각·건수 (SY-10 A)'),
                        ('LOGIN_SUCCESS', '로그인 성공', 'Login Success', '관리자 AD-18 A'), ('LOGIN_FAILURE', '로그인 실패', 'Login Failure', '관리자 AD-18 A'),
                        ('LOGOUT', '로그아웃', 'Logout', '관리자 AD-18 A. 세션 만료 강제 종료 포함'), ('MFA_SUCCESS', '2차 인증 성공', 'MFA Success', '관리자 AD-16·AD-18 A'),
                        ('MFA_FAILURE', '2차 인증 실패', 'MFA Failure', '관리자 AD-16·AD-18 A')),
 'SUBJECT_TYPE_CD': vals(('MEMBER', '회원', 'Member', '참조 값 = 회원 ID'), ('GUEST_ORDER', '비회원 주문', 'Guest Order', '참조 값 = 주문번호'),
                         ('ADMIN_SELF', '관리자 본인', 'Administrator Self', '참조 값 = 관리자 ID. 관리자 계정 상세를 열 때 (관리자 AD-48 A)'),
                         ('AFFILIATE', '제휴처', 'Affiliate', '참조 값 = 제휴처 ID. 제휴 지급명세서 파일을 만들 때 (관리자 AD-33 A, SY-63 A, 4차)'),
                         ('SUPPLIER', '생산 협력사', 'Production Supplier', '참조 값 = 협력사(외부 업체) ID. 담당자 연락처 가림을 풀 때 (권한 `PII_UNMASK`, 관리자 AD-34 A, SY-67 A, 4차)'), ('NONE', '없음', 'None', '로그인 계열, 대량 조회, 다운로드(다운로드 대상은 상세 테이블). 상세 테이블에는 쓰지 않음 (SY-79 A)')),
 'ACCESS_REASON_CD': vals(('CUSTOMER_INQUIRY', '고객 문의 응대', 'Customer Inquiry', ''), ('ORDER_DELIVERY', '주문·배송 처리', 'Order and Delivery', ''),
                          ('CLAIM', '취소·교환·반품·환불 처리', 'Claim', ''), ('FRAUD_CHECK', '부정 이용 확인', 'Fraud Check', ''),
                          ('LEGAL_REQUEST', '법령에 따른 제공 요청', 'Legal Request', '수사기관 등'), ('MARKETING', '마케팅 대상 추출', 'Marketing', '수신 동의 회원만'),
                          ('SYSTEM_OPERATION', '장애 대응·시스템 운영', 'System Operation', ''),
                          ('DATA_SUBJECT_REQUEST', '정보주체 권리 요청 처리', 'Data Subject Request', '열람·정정·삭제·처리정지 요청 처리 (개인정보 보호법 35~37조, SY-38 B)'), ('OTHER', '기타', 'Other', '사유 상세 필수 (CK)')),
 'FAILURE_REASON_CD': vals(('WRONG_PASSWORD', '비밀번호 불일치', 'Wrong Password', ''), ('ACCOUNT_LOCKED', '계정 잠김', 'Account Locked', ''),
                           ('ACCOUNT_INACTIVE', '사용 중지 계정', 'Account Inactive', '퇴사·중지'), ('UNKNOWN_LOGIN_ID', '없는 아이디', 'Unknown Login ID', ''),
                           ('MFA_CODE_MISMATCH', '인증번호 불일치', 'MFA Code Mismatch', ''), ('MFA_CODE_EXPIRED', '인증번호 만료', 'MFA Code Expired', ''),
                           ('NO_PERMISSION', '권한 없음', 'No Permission', '조회·다운로드 권한 없음')),
 'ARCHIVE_REASON_CD': vals(('DORMANT', '휴면', 'Dormant', '휴면 전환 때 회원 이름·연락처·법정대리인 이름·배송지 (27-3, C-62, C-92). 해제 때 되돌림'),
                           ('WITHDRAWN_TRANSACTION', '탈퇴 거래 기록', 'Withdrawn Transaction Record', '탈퇴 회원 이름·휴대폰·이메일 5년 (28-8, 주문 OC-227 B)'),
                           ('WITHDRAWN_ORDER', '탈퇴 주문', 'Withdrawn Order', '탈퇴 회원 주문의 개인정보 컬럼 (주문 10-11 A)'),
                           ('WITHDRAWN_PAYMENT', '탈퇴 결제', 'Withdrawn Payment', '결제 개인정보 5년 (28-10, 법률 L3)'),
                           ('WITHDRAWN_INQUIRY', '탈퇴 문의', 'Withdrawn Inquiry', '문의·Q&A 본문과 작성자 3년 (28-11). 고객센터 설계 전'),
                           ('UNREFUNDED_DEPOSIT', '미반환 예치금', 'Unrefunded Deposit', '연락용 휴대폰, 출금 요청 연결. 반환 완료 즉시 파기 (법률 L2-4)'),
                           ('AFFILIATE_TAX_RECORD', '제휴 원천징수 기록', 'Affiliate Tax Record', '계약이 끝난 제휴처의 이름·주민등록번호. 회원 ID 없이 원래 행 값 참조로, 신고 기한 + 5년 뒤 파기 (정산 WC-56 A, SY-63 A, 국세기본법 85조의3 2항, 4차)')),
 'RETIRED_KEY_TYPE_CD': vals(('STYLE_NO', '상품 품번', 'Style Number', '상품 PC-122 A, M-9 B (접두어 범위 검색)'), ('BRAND_ABBREVIATION', '브랜드 품번 약어', 'Brand Abbreviation', '상품 PC-223 A'),
                              ('BRAND_SHOP_PATH_KEY', '브랜드관 경로 키', 'Brand Shop Path Key', '상품 PC-223 A'), ('SEASON_ABBREVIATION', '시즌 약어', 'Season Abbreviation', '상품 PC-237 A'),
                              ('COLOR_CD', '컬러 코드', 'Color Code', '상품 PC-250 A'), ('ORDER_NO', '주문번호', 'Order Number', '주문 3-5 A, 10-10 C'),
                              ('PAYMENT_NO', '결제번호', 'Payment Number', '결제 2-8 B'), ('PAYMENT_CANCEL_NO', '취소번호', 'Payment Cancellation Number', '결제 5-9 A'),
                              ('WAREHOUSE_CD', '창고 코드', 'Warehouse Code', 'WMS WC-1 A'), ('ADMIN_ROLE_CD', '관리자 역할 코드', 'Administrator Role Code', '관리자 역할 논리 삭제 (관리자 도메인)'),
                              ('EXTERNAL_VENDOR_CD', '외부 업체 코드', 'External Vendor Code', 'SY-20 A (물리 삭제 때)'),
                              ('BATCH_JOB_CD', '배치 작업 코드', 'Batch Job Code', '배치 BT-9 A, SY-46 A (작업 행 물리 삭제 때)'),
                              ('CLAIM_NO', '클레임 번호', 'Claim Number', '클레임 CL-3 A, 배치 BT-41 A, SY-50 A (주문 10년 삭제 때, 2차)'),
                              ('PROMOTION_NO', '프로모션 정책 번호', 'Promotion Number', '프로모션 PM-6 A, SY-52 A (할인 정책 물리 삭제 때, 2차)'),
                              ('CAMPAIGN_NO', '캠페인 번호', 'Campaign Number', '프로모션 PM-170 A (캠페인 물리 삭제 때, 2차)'),
                              ('COUPON_PACK_NO', '쿠폰팩 번호', 'Coupon Pack Number', '프로모션 PM-181 A (쿠폰팩 물리 삭제 때, 2차)'),
                              ('EXHIBITION_NO', '기획전 번호', 'Exhibition Number', '전시 PM-56 A, SY-56 A (기획전 물리 삭제 때, 3차)'),
                              ('DISPLAY_CONTENT_NO', '전시 콘텐츠 번호', 'Display Content Number', '전시 PM-69 A, SY-56 A (콘텐츠 물리 삭제 때, 3차)'),
                              ('DISPLAY_CATEGORY_PATH', '전시 카테고리 경로 키', 'Display Category Path Key', '고객 주소 `/c/{경로 키}`. 전시 PM-55 A, SY-56 A (3차)'),
                              ('DISPLAY_PAGE_PATH', '편성 페이지 랜딩 경로 키', 'Display Page Landing Path Key', '고객 주소 `/p/{키}`. 전시 PM-64 A, SY-56 A (3차)'),
                              ('INQUIRY_NO', '문의 번호', 'Inquiry Number', '고객센터 CL-46 A, SY-56 A (문의 파기 때, 3차)'),
                              ('FREEBIE_ITEM_CD', '사은품 품목 코드', 'Free Gift Item Code', '창고 WC-104 A, WC-126 A (사은품 품목 논리 삭제 뒤 물리 삭제 때, 2차)'),
                              ('SUPPLY_ITEM_CD', '운영자재 품목 코드', 'Operating Supply Item Code', '창고 WC-104 A, WC-126 A (운영자재 품목 물리 삭제 때, 4차)'),
                              ('AFFILIATE_CD', '제휴처 코드', 'Affiliate Code', '제휴 링크 코드. 옛 링크 주문이 새 제휴처에 잡히지 않게 (정산 WC-38 A, SY-63 A, 제휴처 물리 삭제 때, 4차)'),
                              ('PURCHASE_ORDER_NO', '발주 번호', 'Purchase Order Number', '하도급 서면·세금계산서에 찍힌 번호 (생산·소싱 WC-216 A, SY-66 A, 보관 기한 뒤 발주를 지울 때, 4차)'),
                              ('SUPPLIER_PAYMENT_NO', '협력사 지급 번호', 'Supplier Payment Number', '계좌 대사 이체 참조 번호 (정산 WC-70 A, SY-66 A, 지급 건을 지울 때, 4차)')),
 'RETIREMENT_REASON_CD': vals(('PRE_APPROVAL_DELETE', '승인 전 삭제', 'Pre-Approval Delete', '품번·컬러 코드 등 승인 전 초안 물리 삭제'),
                           ('PAYMENT_EXPIRED_DELETE', '결제 만료 삭제', 'Payment Expired Delete', '결제 만료 주문 보관 기간 뒤 삭제 (주문 3-5 A)'),
                           ('RETENTION_EXPIRED', '보존 기간 만료', 'Retention Expired', '주문 10년 삭제 등 (주문 10-10 C)'),
                           ('MASTER_PHYSICAL_DELETE', '마스터 물리 삭제', 'Master Physical Delete', '논리 삭제 1년 뒤 물리 삭제 (선행 4)')),
 'VERIFICATION_PURPOSE_CD': vals(('EMAIL_CHANGE', '이메일 변경', 'Email Change', '새 주소로 보냄, 대기값 필수 (회원 C-8)'), ('REFUND_ACCOUNT_ONE_WON', '환불 계좌 1원 인증', 'Refund Account One-Won', '입금자명 숫자 (회원 43-2 C)'),
                                 ('GIFT_RECIPIENT', '선물 받는 사람 확인', 'Gift Recipient', '받는 사람 휴대폰 (주문 OC-111 A)'), ('ADMIN_LOGIN', '관리자 로그인', 'Administrator Login', '2차 인증 (관리자 AD-16)'),
                                 ('GUEST_ORDER_PASSWORD_RESET', '비회원 주문 조회 비밀번호 재설정', 'Guest Order Password Reset', '주문 휴대폰 (선행 14)'),
                                 ('EMPLOYEE_COMPANY_EMAIL', '임직원 회사 이메일 확인', 'Employee Company Email', '회사 이메일로 보냄. 받을 수 있다는 뜻일 뿐 실제 재직을 다 확인한 것은 아니다 (회원 C-332 A)'),
                                 ('GUEST_INQUIRY_CREATE', '비회원 문의 접수', 'Guest Inquiry Create', '적은 휴대폰이 신청인의 것인지. 본인 확인은 아니다 (고객센터 CL-221 A)'), ('GUEST_INQUIRY_LOOKUP', '비회원 문의 다시 보기', 'Guest Inquiry Lookup', '문의 하나마다 새로 확인 (고객센터 CL-221 A)'),
                                 ('PRIVACY_RESULT_VIEW', '개인정보 요구 결과 보기', 'Privacy Result View', '메일로만 보낸다. 다시 보기의 번호로는 열리지 않는다 (고객센터 CL-231 A)')),
 'VERIFICATION_CHANNEL_CD': vals(('SMS', '문자', 'SMS', ''), ('EMAIL', '이메일', 'Email', ''), ('ONE_WON_TRANSFER_MEMO', '1원 입금 적요', 'One-Won Transfer Memo', '환불 계좌 1원 인증만 (CK)')),
 'VERIFICATION_TARGET_TYPE_CD': vals(('MEMBER', '회원', 'Member', '이메일 변경, 1원 인증'), ('ADMIN', '관리자', 'Administrator', '관리자 로그인'), ('ORDER', '주문', 'Order', '선물 받는 사람, 비회원 조회'), ('INQUIRY', '문의', 'Inquiry', '비회원 문의 다시 보기 (고객센터 CL-221 A)'), ('CONTACT', '연락처', 'Contact', '대상 행이 아직 없음. 비회원 문의 접수 (고객센터 CL-221 A)')),
 'INVALIDATION_REASON_CD': vals(('RESENT', '다시 보냄', 'Resent', '새 번호를 보내 앞 번호 무효'), ('ATTEMPT_EXCEEDED', '시도 초과', 'Attempt Exceeded', '틀린 횟수가 한도에 닿음'),
                           ('EXPIRED', '만료', 'Expired', '정리 배치가 표시 (만료 확인은 만료 일시로 하므로 표시 전에도 쓸 수 없음)'), ('CANCELED', '취소', 'Canceled', '사용자가 변경을 그만둠'),
                           ('SECURITY_REVOKED', '보안 폐기', 'Security Revoked', '보안 사고로 관리자가 그 발급 한 건을 폐기. 까닭은 관리자 작업 로그 (고객센터 CL-232 B, 3차)')),
 'VENDOR_TYPE_CD': vals(('PG', '전자지급결제대행', 'Payment Gateway', ''), ('EASY_PAY', '간편결제', 'Easy Pay', ''), ('IDENTITY_VERIFICATION', '본인인증', 'Identity Verification', ''),
                        ('COURIER', '택배', 'Courier', ''), ('NOTIFICATION', '알림 발송', 'Notification', '알림톡·문자·이메일·앱 푸시 (선행 13)'),
                        ('AD_PLATFORM', '광고 플랫폼', 'Advertising Platform', '회원 38-10'), ('TAX_DOCUMENT_AGENCY', '현금영수증·세금계산서 대행', 'Tax Document Agency', ''),
                        ('CAPTCHA', '자동 입력 방지', 'CAPTCHA', '주문 OC-185 A (반영 때 더함)'), ('OTHER', '기타', 'Other', ''),
                        ('REPAIR_SHOP', '외부 수선 업체', 'External Repair Shop', '클레임 수선처 외부 업체 FK가 가리키는 행 (클레임 CL-30 A, SY-51 A, 2차)'),
                        ('CONSULTATION_SOLUTION', '상담 솔루션', 'Consultation Solution', '카카오톡 상담 채널·채팅 솔루션. 문의 외부 상담 업체 FK (고객센터 CL-67 A, SY-60 A, 3차)'),
                        ('CALL_SYSTEM', '전화 시스템', 'Call System', '콜센터 전화·녹취 시스템. 문의 통화 번호 (고객센터 CL-68 A, SY-60 A, 3차)'),
                        ('FILE_SCAN', '파일 검사', 'File Scan', '문의 첨부 악성코드 검사 (고객센터 CL-74 A, SY-60 A, 3차)'),
                        ('NON_SALE_ITEM_SUPPLIER', '비판매 품목 공급처', 'Non-Sale Item Supplier', '사은품·운영자재 품목 마스터의 기본 공급처 (창고 WC-118 A, WC-119 A, WC-126 A, 2차). 생산 공급처는 생산·소싱 설계 때'),
                        ('PRODUCTION_SUPPLIER', '생산 협력사', 'Production Supplier', '협력사 상세 `SCM_SUPPLIER`가 가리킬 수 있는 유일한 유형(앱 검사 + 매일 검증) (생산·소싱 WC-202 A, SY-66 A, 4차)'),
                        ('FORWARDER', '포워더', 'Freight Forwarder', '선적 (생산·소싱 WC-233 A, SY-66 A, 4차)'), ('CUSTOMS_BROKER', '관세사', 'Customs Broker', '수입 통관 (생산·소싱 WC-234 A, SY-66 A, 4차)'),
                        ('INSPECTION_AGENCY', '검사 업체', 'Inspection Agency', '공장 출고 전 검품 (생산·소싱 WC-227 A, SY-66 A, 4차)'), ('CARGO_INSURER', '화물 보험사', 'Cargo Insurer', '해외 운송 보험 (생산·소싱 WC-453 A, 4차)')),
 'HOLIDAY_TYPE_CD': vals(('WEEKEND', '주말', 'Weekend', ''), ('PUBLIC_HOLIDAY', '공휴일', 'Public Holiday', ''), ('SUBSTITUTE_HOLIDAY', '대체 공휴일', 'Substitute Holiday', ''),
                         ('TEMPORARY_HOLIDAY', '임시 공휴일', 'Temporary Holiday', '관리자 화면에서 고침'), ('COMPANY_HOLIDAY', '회사 휴무', 'Company Holiday', '법정 영업일은 Y, 출고 작업일만 N'),
                         ('COURIER_HOLIDAY', '택배 휴무', 'Carrier Holiday', '집화만 N. 예: 택배 없는 날')),
 'SEARCH_ENTRY_POINT_CD': vals(('SEARCH_BOX', '검색창 입력', 'Search Box', ''), ('RECENT_KEYWORD', '최근 검색어 선택', 'Recent Keyword', ''),
                               ('POPULAR_KEYWORD', '인기 검색어 선택', 'Popular Keyword', ''), ('AUTOCOMPLETE', '자동완성 선택', 'Autocomplete', ''),
                               ('RELATED_KEYWORD', '연관·추천 검색어 선택', 'Related Keyword', '검색 결과 위의 연관 검색어 (SY-40 B)'), ('TAG_LINK', '검색어 링크', 'Keyword Link', '상품 상세 해시태그, 기획전 배너 검색 링크 (SY-40 B)')),
 'TARGET_FUNCTION_CD': vals(('GUEST_ORDER_LOOKUP', '비회원 주문 조회', 'Guest Order Lookup', '주문 OC-87 B·OC-189 B')),
}
# 다른 도메인 그룹을 재사용하는 컬럼: 값은 원래 그룹 값(코드, 한글, 영문, 설명)을 그대로 쓰고 번호도 원래 번호다.
REUSE = {'SALES_CHANNEL_CD': 'SALES_CHANNEL', 'OS_CD': 'OPERATING_SYSTEM', 'APP_OS_CD': 'OPERATING_SYSTEM'}
CODES['SALES_CHANNEL_CD'] = vals(('PC', 'PC', 'PC', ''), ('MOBILE_WEB', '모바일 웹', 'Mobile Web', ''), ('APP', '앱', 'App', ''))
CODES['OS_CD'] = vals(('IOS', 'iOS', 'iOS', ''), ('ANDROID', '안드로이드', 'Android', ''), ('WINDOWS', '윈도우', 'Windows', ''), ('MACOS', 'macOS', 'macOS', ''), ('OTHER', '기타', 'Other', '리눅스 등'))
CODES['APP_OS_CD'] = [v for v in CODES['OS_CD'] if v[0] in ('IOS', 'ANDROID')]
GROUP_NAME = {'TARGET_TABLE_NM': 'STATUS_HIST_TARGET', 'RESULT_CD': 'PROCESS_RESULT', 'FAILURE_REASON_CD': 'PII_ACCESS_FAILURE_REASON', 'INVALIDATION_REASON_CD': 'VERIFICATION_INVALIDATION_REASON',
              # 공통 명명 정책 (2026-12-21 승인 목록 NS-96~NS-109)
              'CHANGE_CHANNEL_CD': 'DATA_CHANGE_CHANNEL', 'ACTION_TYPE_CD': 'ADMIN_ACTION_TYPE', 'ACCESS_TYPE_CD': 'PII_ACCESS_TYPE', 'ACCESS_REASON_CD': 'PII_ACCESS_REASON',
              'SUBJECT_TYPE_CD': 'PII_SUBJECT_TYPE', 'ARCHIVE_REASON_CD': 'PII_ARCHIVE_REASON', 'VENDOR_TYPE_CD': 'EXTERNAL_VENDOR_TYPE'}
# 개인정보 보유 사유: 회원 그룹 PII_RETENTION_REASON(1007) 값을 그대로 쓰고 정의서에는 참조 행 한 줄 (회원 CMM_BIG 방식)
PII_REF = ('PII_RETENTION_REASON_CD', 'PII_RETENTION_REASON', 1007)

# 컬럼과 묶이지 않는 그룹 (common POLICY_UNIT 방식)
# 데이터 변경 로그 대상 (SY-6 A, 반영 때 재확인 A: 코드는 일련 키, ATTR1 테이블, ATTR2 컬럼, ATTR3 기록 방식, ATTR4 차수)
DATA_CHANGE_RECORD_MODE = [('VALUE', '값 기록', 'Record Value', '평문 지정 항목. 이전·이후 값을 남김 (26-1)'),
                           ('FACT', '변경 사실만', 'Record Change Fact Only', '암호화 항목·실명. 키만 남기고 값은 `null` (26-1, C-16, C-72)')]
DATA_CHANGE_TARGET = [  # (테이블, 컬럼, 한글, 영문, 기록 방식, 근거)
 ('MBR_MEMBER', 'MEMBER_NM', '회원 · 실명', 'Member · Legal Name', 'FACT', '26-1, C-16, C-72'),
 ('MBR_MEMBER_DETAIL', 'NICKNAME_NM', '회원 상세 · 닉네임', 'Member Detail · Nickname', 'VALUE', 'C-26'),
 ('MBR_MEMBER_DETAIL', 'EMAIL_ENC', '회원 상세 · 이메일', 'Member Detail · Email', 'FACT', '26-1'),
 ('MBR_MEMBER_DETAIL', 'MOBILE_PHONE_NUMBER_ENC', '회원 상세 · 휴대폰', 'Member Detail · Mobile Phone', 'FACT', '26-1'),
 ('MBR_MEMBER_DETAIL', 'IDENTITY_REVERIFICATION_REQUIRED_YN', '회원 상세 · 본인인증 재요구', 'Member Detail · Identity Reverification Required', 'VALUE', 'C-27'),
 ('PRD_SKU', 'SIZE_NOTICE_CN', 'SKU · 사이즈 안내 문구', 'SKU · Size Notice', 'VALUE', '상품 PC-148 A, 16 B'),
 ('INV_STOCK', 'WAREHOUSE_LOCATION_ID', '현재고 · 대표 로케이션', 'Stock · Representative Location', 'VALUE', '재고 IC-357 C'),
] + [('SYS_CODE', f'ATTR{i}_VAL', f'공통코드 값 · 추가 속성 {i}', f'Common Code · Attribute {i}', 'VALUE', '공통 CM-16 A, CM-20 A') for i in range(1, 6)]
# 회원 26-1의 1차 지정 항목 8개 (2026-12-06 회원 C-257 B·재확인 A): 기존 번호를 지키려고 sys/cmm.py가 알림 블록 뒤 늦은 블록(DCT_LATE_FIRST_C~)에서 번호를 준다
DCT_LATE = [
 ('MBR_MEMBER', 'BIRTH_DT', '회원 · 생년월일', 'Member · Birth Date', 'FACT', '26-1, 회원 C-257 (2026-12-13 테이블 칸 바로잡음: 생년월일은 회원 행 컬럼, 구현 IM-377 넘김)'),
 ('MBR_MEMBER_DETAIL', 'GENDER_CD', '회원 상세 · 성별', 'Member Detail · Gender', 'FACT', '26-1, 회원 C-257'),
 ('MBR_MEMBER_DETAIL', 'FOREIGNER_YN', '회원 상세 · 외국인 여부', 'Member Detail · Foreigner Flag', 'FACT', '26-1, 회원 C-257'),
 ('MBR_LOGIN_ACCOUNT', 'PASSWORD_HASH', '로그인 계정 · 비밀번호', 'Login Account · Password', 'FACT', '26-1, 회원 C-257'),
 ('MBR_MEMBER', 'MEMBER_TYPE_CD', '회원 · 혜택 유형', 'Member · Benefit Type', 'VALUE', '26-1, 회원 C-257'),
 ('MBR_MEMBER', 'MANUAL_GRADE_YN', '회원 · 수동 등급 여부', 'Member · Manual Grade Flag', 'VALUE', '26-1, 회원 C-257'),
 ('MBR_MEMBER', 'MANUAL_GRADE_END_DT', '회원 · 수동 등급 만료 일자', 'Member · Manual Grade End Date', 'VALUE', '26-1, 회원 C-257'),
 ('MBR_MEMBER', 'MANUAL_GRADE_REASON_CN', '회원 · 수동 등급 지정 사유', 'Member · Manual Grade Reason', 'VALUE', '26-1, 회원 C-257'),
]
# 프로모션 할인 정책의 시작 뒤 바꿀 수 있는 항목 6개 (2026-12-06 SY-53 A, 프로모션 PM-37 A·PM-47 A, 2차): 번호는 늦은 블록 3(103161~, SY-54 A)
DCT_LATE3 = [
 ('PRM_DISCOUNT_POLICY', 'POLICY_END_AT', '할인 정책 · 정책 종료 일시', 'Discount Policy · Policy End At', 'VALUE', '프로모션 PM-37 A, SY-53 A'),
 ('PRM_DISCOUNT_POLICY_RULE', 'MAX_ISSUE_QTY', '할인 정책 · 최대 발급 수량', 'Discount Policy · Max Issue Quantity', 'VALUE', '프로모션 PM-34 A·PM-37 A, SY-53 A, 칸이 적용 규칙으로 옮겨짐 PM-154 A·PM-160 A'),
 ('PRM_DISCOUNT_POLICY_RULE', 'BUDGET_AMT', '할인 정책 · 예산 금액', 'Discount Policy · Budget Amount', 'VALUE', '프로모션 PM-36 B·PM-37 A, SY-53 A, 칸이 적용 규칙으로 옮겨짐 PM-154 A·PM-160 A'),
 ('PRM_DISCOUNT_POLICY', 'USE_YN', '할인 정책 · 사용 여부', 'Discount Policy · Use Flag', 'VALUE', '프로모션 PM-37 A·PM-39 A, SY-53 A'),
 ('PRM_DISCOUNT_POLICY', 'CUSTOMER_DISPLAY_NM', '할인 정책 · 고객 표시 이름', 'Discount Policy · Customer Display Name', 'VALUE', '프로모션 PM-47 A, SY-53 A'),
 ('PRM_DISCOUNT_POLICY', 'NOTICE_DESC', '할인 정책 · 유의 사항', 'Discount Policy · Notice', 'VALUE', '프로모션 PM-47 A, SY-53 A'),
]
# 상품의 1차 지정 항목 29개 (2026-12-07 상품 PC-326 A, 상품 결정 16 B, 시스템 SY-6 A): 번호는 늦은 블록 4(103181~103220)
DCT_LATE4 = [
 ('PRD_STYLE', 'STYLE_NM', '스타일 · 상품명', 'Style · Product Name', 'VALUE', '16 B, 상품 PC-326 A'),
 ('PRD_STYLE_CONTENT', 'ITEM_NOTICE_JSON', '스타일 상세 콘텐츠 · 고시 항목 값', 'Style Content · Item Notice Values', 'FACT', '16 B, 44 B, 상품 PC-326 A'),
 ('PRD_STYLE_SALE_DETAIL', 'PURCHASE_TARGET_CD', '판매 상세 · 구매 대상', 'Sale Detail · Purchase Target', 'VALUE', '16 B, 상품 PC-326 A'),
 ('PRD_STYLE_SALE_DETAIL', 'MIN_PURCHASE_GRADE_CD', '판매 상세 · 구매 가능 최소 회원 등급', 'Sale Detail · Minimum Purchase Grade', 'VALUE', '16 B, 상품 PC-326 A'),
 ('PRD_STYLE_SALE_DETAIL', 'PER_ORDER_LIMIT_QTY', '판매 상세 · 1회 주문 구매 한도', 'Sale Detail · Per-Order Limit', 'VALUE', '16 B, 상품 PC-326 A'),
 ('PRD_STYLE_SALE_DETAIL', 'DAILY_LIMIT_QTY', '판매 상세 · 1인 1일 구매 한도', 'Sale Detail · Daily Limit', 'VALUE', '16 B, 상품 PC-326 A'),
 ('PRD_STYLE_SALE_DETAIL', 'PER_MEMBER_TOTAL_LIMIT_QTY', '판매 상세 · 1인 누적 구매 한도', 'Sale Detail · Per-Member Total Limit', 'VALUE', '16 B, 상품 PC-326 A'),
 ('PRD_STYLE_SALE_DETAIL', 'COUPON_EXCLUDED_YN', '판매 상세 · 쿠폰 적용 제외', 'Sale Detail · Coupon Excluded', 'VALUE', '16 B, 상품 PC-326 A'),
 ('PRD_STYLE_SALE_DETAIL', 'POINT_USE_EXCLUDED_YN', '판매 상세 · 적립금 사용 제외', 'Sale Detail · Point Use Excluded', 'VALUE', '16 B, 상품 PC-326 A'),
 ('PRD_STYLE_SALE_DETAIL', 'POINT_EARN_EXCLUDED_YN', '판매 상세 · 적립금 적립 제외', 'Sale Detail · Point Earn Excluded', 'VALUE', '16 B, 상품 PC-326 A'),
 ('PRD_STYLE_SALE_DETAIL', 'EMPLOYEE_DISCOUNT_EXCLUDED_YN', '판매 상세 · 임직원 할인 제외', 'Sale Detail · Employee Discount Excluded', 'VALUE', '16 B, 상품 PC-326 A'),
 ('PRD_STYLE_SALE_DETAIL', 'GRADE_DISCOUNT_EXCLUDED_YN', '판매 상세 · 등급 할인 제외', 'Sale Detail · Grade Discount Excluded', 'VALUE', '16 B, 상품 PC-326 A'),
 ('PRD_STYLE_SALE_DETAIL', 'CONSUMER_WITHDRAWAL_RESTRICTION_CD', '판매 상세 · 청약철회 제한 사유', 'Sale Detail · Withdrawal Restriction', 'VALUE', '16 B, 상품 PC-326 A'),
 ('PRD_STYLE_SALE_DETAIL', 'CONSUMER_WITHDRAWAL_RESTRICTION_NOTICE_CN', '판매 상세 · 청약철회 제한 고지 문구', 'Sale Detail · Withdrawal Restriction Notice', 'VALUE', '16 B, 상품 PC-326 A'),
 ('PRD_SKU', 'SIZE_MEASUREMENT_OVERRIDE_JSON', 'SKU · 실측 예외', 'SKU · Size Measurement Override', 'VALUE', '상품 PC-148 A, 16 B, 상품 PC-326 A'),
 ('PRD_SET_COMPONENT', 'COMPONENT_ROLE_CD', '세트 구성 · 구성품 역할', 'Set Component · Component Role', 'VALUE', '상품 PC-156 A, 16 B, 상품 PC-326 A'),
 ('PRD_SET_COMPONENT', 'COMPONENT_DISPLAY_NM', '세트 구성 · 구성품 표시 이름', 'Set Component · Component Display Name', 'VALUE', '상품 PC-156 A, 16 B, 상품 PC-326 A'),
 ('PRD_SET_COMPONENT', 'COMPONENT_DISPLAY_SORT_SN', '세트 구성 · 구성품 표시 순서', 'Set Component · Component Display Sort', 'VALUE', '상품 PC-156 A, 16 B, 상품 PC-326 A'),
 ('PRD_SET_COMPONENT', 'COMPONENT_PURCHASE_LINK_YN', '세트 구성 · 구성품 낱개 구매 링크', 'Set Component · Component Purchase Link', 'VALUE', '상품 PC-156 A, 16 B, 상품 PC-326 A'),
 ('PRD_SET_COMPONENT', 'SET_PURCHASE_LINK_YN', '세트 구성 · 세트 구매 링크', 'Set Component · Set Purchase Link', 'VALUE', '상품 PC-156 A, 16 B, 상품 PC-326 A'),
 ('PRD_SET_COMPONENT', 'COMPONENT_PREVIEW_STYLE_MEDIA_ID', '세트 구성 · 구성품 미리보기 미디어', 'Set Component · Component Preview Media', 'VALUE', '상품 PC-156 A, 16 B, 상품 PC-326 A'),
 ('PRD_SET_COMPONENT', 'BREAKDOWN_LABEL_ACTION_CD', '세트 구성 · 풀기 라벨 처리', 'Set Component · Breakdown Label Action', 'VALUE', '상품 PC-156 A, 16 B, 상품 PC-326 A'),
 ('PRD_SET_COMPONENT', 'BREAKDOWN_LABEL_POSITION_CN', '세트 구성 · 풀기 라벨 부착 위치', 'Set Component · Breakdown Label Position', 'VALUE', '상품 PC-156 A, 16 B, 상품 PC-326 A'),
 ('PRD_SET_COMPONENT', 'REPACK_LABEL_ACTION_CD', '세트 구성 · 되묶기 라벨 처리', 'Set Component · Repack Label Action', 'VALUE', '상품 PC-156 A, 16 B, 상품 PC-326 A'),
 ('PRD_SET_COMPONENT', 'BREAKDOWN_WORK_SORT_SN', '세트 구성 · 풀기 작업 순서', 'Set Component · Breakdown Work Sort', 'VALUE', '상품 PC-156 A, 16 B, 상품 PC-326 A'),
 ('PRD_SET_COMPONENT', 'REPACK_WORK_SORT_SN', '세트 구성 · 되묶기 작업 순서', 'Set Component · Repack Work Sort', 'VALUE', '상품 PC-156 A, 16 B, 상품 PC-326 A'),
 ('PRD_SET_COMPONENT', 'BREAKDOWN_WORK_INSTRUCTION_CN', '세트 구성 · 풀기 작업 지시 문구', 'Set Component · Breakdown Work Instruction', 'VALUE', '상품 PC-156 A, 16 B, 상품 PC-326 A'),
 ('PRD_SET_COMPONENT', 'REPACK_WORK_INSTRUCTION_CN', '세트 구성 · 되묶기 작업 지시 문구', 'Set Component · Repack Work Instruction', 'VALUE', '상품 PC-156 A, 16 B, 상품 PC-326 A'),
 ('PRD_STYLE_MEDIA', 'USAGE_STOPPED_AT', '스타일 미디어 · 전체 사용 중지', 'Style Media · Usage Stopped', 'FACT', '상품 PC-173 A, 16 B, 상품 PC-326 A'),
]
# 전시 편성 섹션·아이템의 고객에게 보이는 컬럼 26개와 리뷰 판매자 답글·문의 담당 상담원 (2026-12-10 SY-58 A·SY-59 A, 전시 PM-85 A, 리뷰 PM-129 A, 고객센터 CL-61 A, 3차): 번호는 늦은 블록 5(103641~103700, NT-48 A)
DCT_LATE5 = [
 ('PRM_DISPLAY_SECTION', 'SECTION_TITLE_NM', '편성 섹션 · 섹션 제목', 'Display Section · Section Title', 'VALUE', '전시 PM-85 A, SY-58 A'),
 ('PRM_DISPLAY_SECTION', 'SORT_SN', '편성 섹션 · 섹션 순서', 'Display Section · Section Sort', 'VALUE', '전시 PM-85 A, SY-58 A'),
 ('PRM_DISPLAY_SECTION', 'SECTION_TEXT_CN', '편성 섹션 · 섹션 문구', 'Display Section · Section Text', 'VALUE', '전시 PM-85 A, SY-58 A'),
 ('PRM_DISPLAY_SECTION', 'AUTO_SORT_METHOD_CD', '편성 섹션 · 자동 목록 정렬 방식', 'Display Section · Auto Sort Method', 'VALUE', '전시 PM-85 A, SY-58 A'),
 ('PRM_DISPLAY_SECTION', 'AUTO_SOURCE_DISPLAY_CATEGORY_ID', '편성 섹션 · 자동 목록 원천 카테고리', 'Display Section · Auto Source Display Category', 'VALUE', '전시 PM-85 A, SY-58 A'),
 ('PRM_DISPLAY_SECTION', 'AUTO_ITEM_LIMIT_CNT', '편성 섹션 · 자동 목록 상품 수', 'Display Section · Auto Item Limit', 'VALUE', '전시 PM-85 A, SY-58 A'),
 ('PRM_DISPLAY_SECTION', 'SALES_AGGREGATE_DAY_CNT', '편성 섹션 · 판매량 집계 기간 일수', 'Display Section · Sales Aggregate Days', 'VALUE', '전시 PM-85 A, SY-58 A'),
 ('PRM_DISPLAY_SECTION', 'DISPLAY_START_AT', '편성 섹션 · 노출 시작 일시', 'Display Section · Display Start At', 'VALUE', '전시 PM-85 A, SY-58 A'),
 ('PRM_DISPLAY_SECTION', 'DISPLAY_END_AT', '편성 섹션 · 노출 종료 일시', 'Display Section · Display End At', 'VALUE', '전시 PM-85 A, SY-58 A'),
 ('PRM_DISPLAY_SECTION', 'DISPLAY_CHANNEL_JSON', '편성 섹션 · 노출 채널', 'Display Section · Display Channel', 'VALUE', '전시 PM-85 A, SY-58 A'),
 ('PRM_DISPLAY_SECTION', 'USE_YN', '편성 섹션 · 사용 여부', 'Display Section · Use Flag', 'VALUE', '전시 PM-85 A, SY-58 A'),
 ('PRM_DISPLAY_SECTION_ITEM', 'STYLE_ID', '섹션 아이템 · 대상 스타일', 'Display Section Item · Target Style', 'VALUE', '전시 PM-85 A, SY-58 A'),
 ('PRM_DISPLAY_SECTION_ITEM', 'STYLE_COLOR_ID', '섹션 아이템 · 대상 스타일 컬러', 'Display Section Item · Target Style Color', 'VALUE', '전시 PM-85 A, SY-58 A'),
 ('PRM_DISPLAY_SECTION_ITEM', 'EXHIBITION_ID', '섹션 아이템 · 대상 기획전', 'Display Section Item · Target Exhibition', 'VALUE', '전시 PM-85 A, SY-58 A'),
 ('PRM_DISPLAY_SECTION_ITEM', 'DISPLAY_CONTENT_ID', '섹션 아이템 · 대상 콘텐츠', 'Display Section Item · Target Display Content', 'VALUE', '전시 PM-85 A, SY-58 A'),
 ('PRM_DISPLAY_SECTION_ITEM', 'LINK_DISPLAY_CATEGORY_ID', '섹션 아이템 · 링크 카테고리', 'Display Section Item · Link Display Category', 'VALUE', '전시 PM-85 A, SY-58 A'),
 ('PRM_DISPLAY_SECTION_ITEM', 'EXTERNAL_LINK_URL', '섹션 아이템 · 외부 링크', 'Display Section Item · External Link', 'VALUE', '전시 PM-85 A, SY-58 A'),
 ('PRM_DISPLAY_SECTION_ITEM', 'ITEM_TITLE_NM', '섹션 아이템 · 아이템 문구', 'Display Section Item · Item Title', 'VALUE', '전시 PM-85 A, SY-58 A'),
 ('PRM_DISPLAY_SECTION_ITEM', 'PC_IMAGE_PATH_VAL', '섹션 아이템 · PC 이미지', 'Display Section Item · PC Image', 'VALUE', '전시 PM-85 A, SY-58 A'),
 ('PRM_DISPLAY_SECTION_ITEM', 'MOBILE_IMAGE_PATH_VAL', '섹션 아이템 · 모바일 이미지', 'Display Section Item · Mobile Image', 'VALUE', '전시 PM-85 A, SY-58 A'),
 ('PRM_DISPLAY_SECTION_ITEM', 'ALTERNATIVE_TEXT_CN', '섹션 아이템 · 대체 텍스트', 'Display Section Item · Alternative Text', 'VALUE', '전시 PM-85 A, SY-58 A'),
 ('PRM_DISPLAY_SECTION_ITEM', 'SORT_SN', '섹션 아이템 · 아이템 순서', 'Display Section Item · Item Sort', 'VALUE', '전시 PM-85 A, SY-58 A'),
 ('PRM_DISPLAY_SECTION_ITEM', 'DISPLAY_START_AT', '섹션 아이템 · 노출 시작 일시', 'Display Section Item · Display Start At', 'VALUE', '전시 PM-85 A, SY-58 A'),
 ('PRM_DISPLAY_SECTION_ITEM', 'DISPLAY_END_AT', '섹션 아이템 · 노출 종료 일시', 'Display Section Item · Display End At', 'VALUE', '전시 PM-85 A, SY-58 A'),
 ('PRM_DISPLAY_SECTION_ITEM', 'DISPLAY_CHANNEL_JSON', '섹션 아이템 · 노출 채널', 'Display Section Item · Display Channel', 'VALUE', '전시 PM-85 A, SY-58 A'),
 ('PRM_DISPLAY_SECTION_ITEM', 'USE_YN', '섹션 아이템 · 사용 여부', 'Display Section Item · Use Flag', 'VALUE', '전시 PM-85 A, SY-58 A'),
 ('PRM_REVIEW', 'SELLER_REPLY_CN', '리뷰 · 판매자 답글', 'Review · Seller Reply', 'VALUE', '리뷰 PM-129 A, SY-59 A'),
 ('CLM_INQUIRY', 'ASSIGNED_ADMIN_USER_ID', '1:1 문의 · 담당 상담원', 'Inquiry · Assigned Agent', 'VALUE', '고객센터 CL-61 A, SY-59 A'),
]
# 사은품·운영자재 품목 마스터 (2026-12-12 창고 WC-126 A, WC-109 A·WC-112 A·WC-123 A, 사은품 2차·운영자재 4차): 번호는 늦은 블록 5의 통계 STAT_DOWNLOAD 다음, LATE_VALS7 뒤
DCT_LATE6 = [
 ('SCM_FREEBIE_ITEM', 'FREEBIE_VALUE_AMT', '사은품 품목 · 고지 가액', 'Free Gift Item · Notified Value', 'VALUE', '창고 WC-112 A, WC-126 A'),
 ('SCM_FREEBIE_ITEM', 'DISPLAY_NM', '사은품 품목 · 고객 표시 이름', 'Free Gift Item · Display Name', 'VALUE', '창고 WC-107 A, WC-126 A'),
 ('SCM_FREEBIE_ITEM', 'IMAGE_URL', '사은품 품목 · 대표 이미지', 'Free Gift Item · Representative Image', 'VALUE', '창고 WC-109 A, WC-126 A'),
 ('SCM_FREEBIE_ITEM', 'USE_YN', '사은품 품목 · 사용 여부', 'Free Gift Item · Use Flag', 'VALUE', '창고 WC-123 A, WC-126 A'),
 ('SCM_FREEBIE_ITEM', 'ITEM_STOP_REASON_CD', '사은품 품목 · 사용 중지 사유', 'Free Gift Item · Stop Reason', 'VALUE', '창고 WC-123 A, WC-126 A'),
 ('SCM_SUPPLY_ITEM', 'USE_YN', '운영자재 품목 · 사용 여부', 'Operating Supply Item · Use Flag', 'VALUE', '창고 WC-123 A, WC-126 A'),
 ('SCM_SUPPLY_ITEM', 'ITEM_STOP_REASON_CD', '운영자재 품목 · 사용 중지 사유', 'Operating Supply Item · Stop Reason', 'VALUE', '창고 WC-123 A, WC-126 A'),
]
# 정산 제휴처·PG 수수료 계약 (2026-12-12 SY-62 A, 정산 WC-35 A·WC-38 A, 4차): 번호는 늦은 블록 6(104021~104040)의 LATE_VALS8 뒤
DCT_LATE7 = [
 ('SCM_SETTLEMENT_AFFILIATE', 'COMMISSION_RT', '제휴처 · 현재 수수료율', 'Affiliate · Current Commission Rate', 'VALUE', '정산 WC-38 A, SY-62 A'),
 ('SCM_SETTLEMENT_AFFILIATE', 'NEXT_COMMISSION_RT', '제휴처 · 다음 수수료율', 'Affiliate · Next Commission Rate', 'VALUE', '정산 WC-38 A, SY-62 A'),
 ('SCM_SETTLEMENT_AFFILIATE', 'CONTRACT_END_DT', '제휴처 · 계약 종료 일자', 'Affiliate · Contract End Date', 'VALUE', '정산 WC-38 A, SY-62 A'),
 ('SCM_SETTLEMENT_AFFILIATE', 'ACCOUNT_NUMBER_ENC', '제휴처 · 지급 계좌번호', 'Affiliate · Payout Account Number', 'FACT', '정산 WC-38 A, WC-53 A, SY-62 A'),
 ('SCM_SETTLEMENT_PG_FEE_CONTRACT', 'FEE_RT', 'PG 수수료 계약 · 수수료율', 'PG Fee Contract · Fee Rate', 'VALUE', '정산 WC-35 A, SY-62 A'),
 ('SCM_SETTLEMENT_PG_FEE_CONTRACT', 'INTEREST_FREE_SHARE_JSON', 'PG 수수료 계약 · 무이자 개월별 분담률', 'PG Fee Contract · Interest Free Share Rate', 'VALUE', '정산 WC-35 A, SY-62 A'),
 ('SCM_SETTLEMENT_PG_FEE_CONTRACT', 'APPLY_START_DT', 'PG 수수료 계약 · 적용 시작 일자', 'PG Fee Contract · Apply Start Date', 'VALUE', '정산 WC-35 A, SY-62 A'),
 ('SCM_SETTLEMENT_PG_FEE_CONTRACT', 'APPLY_END_DT', 'PG 수수료 계약 · 적용 종료 일자', 'PG Fee Contract · Apply End Date', 'VALUE', '정산 WC-35 A, SY-62 A'),
]
# 배송 사고 2개 (2026-12-12 SY-65 A, 배송 DC-209 A·DC-214 B·DC-216 A, 2차): 번호는 늦은 블록 7(104061~104080)의 LATE_VALS9 뒤
DCT_LATE8 = [
 ('DLV_WAYBILL_ACCIDENT', 'RESPONSIBLE_ADMIN_USER_ID', '출고 사고 · 담당 관리자', 'Waybill Accident · Responsible Administrator', 'VALUE', '배송 DC-209 A, SY-65 A'),
 ('DLV_WAYBILL_ACCIDENT', 'COMPENSATION_DECIDED_AT', '출고 사고 · 배상 결정 일시', 'Waybill Accident · Compensation Decided At', 'VALUE', '배송 DC-216 A, SY-65 A'),
 ('DLV_WAYBILL_ACCIDENT', 'COMPENSATION_DECISION_CD', '출고 사고 · 배상 결정 코드', 'Waybill Accident · Compensation Decision', 'VALUE', '배송 DC-216 A, SY-65 A'),
 ('DLV_WAYBILL_ACCIDENT', 'COMPENSATION_APPROVED_AMT', '출고 사고 · 승인 배상액', 'Waybill Accident · Approved Compensation Amount', 'VALUE', '배송 DC-216 A, SY-65 A'),
 ('DLV_WAYBILL_ACCIDENT', 'SUPPLEMENT_REQUESTED_AT', '출고 사고 · 보완 요청 일시', 'Waybill Accident · Supplement Requested At', 'VALUE', '배송 DC-214 B, SY-65 A'),
 ('DLV_PICKUP_WAYBILL_ACCIDENT', 'RESPONSIBLE_ADMIN_USER_ID', '회수 사고 · 담당 관리자', 'Pickup Waybill Accident · Responsible Administrator', 'VALUE', '배송 DC-209 A, SY-65 A'),
 ('DLV_PICKUP_WAYBILL_ACCIDENT', 'COMPENSATION_DECIDED_AT', '회수 사고 · 배상 결정 일시', 'Pickup Waybill Accident · Compensation Decided At', 'VALUE', '배송 DC-216 A, SY-65 A'),
 ('DLV_PICKUP_WAYBILL_ACCIDENT', 'COMPENSATION_DECISION_CD', '회수 사고 · 배상 결정 코드', 'Pickup Waybill Accident · Compensation Decision', 'VALUE', '배송 DC-216 A, SY-65 A'),
 ('DLV_PICKUP_WAYBILL_ACCIDENT', 'COMPENSATION_APPROVED_AMT', '회수 사고 · 승인 배상액', 'Pickup Waybill Accident · Approved Compensation Amount', 'VALUE', '배송 DC-216 A, SY-65 A'),
 ('DLV_PICKUP_WAYBILL_ACCIDENT', 'SUPPLEMENT_REQUESTED_AT', '회수 사고 · 보완 요청 일시', 'Pickup Waybill Accident · Supplement Requested At', 'VALUE', '배송 DC-214 B, SY-65 A'),
]
# 생산·소싱 협력사 거래 조건 9칸 (2026-12-12 SY-67 A, 생산·소싱 WC-204 A, 4차): 번호는 늦은 블록 8(104601~104640)의 LATE_VALS10 뒤
_SUP9 = [('PRODUCTION_COUNTRY_CD', '생산 국가', 'Production Country'), ('TRADE_CURRENCY_CD', '거래 통화', 'Trade Currency'), ('PAYMENT_TERM_CD', '결제 조건', 'Payment Term'),
         ('PAYMENT_DAY_CNT', '지급 일수', 'Payment Day Count'), ('PREPAYMENT_RT', '선급 비율', 'Prepayment Rate'), ('INCOTERMS_CD', '기본 인도 조건', 'Default Delivery Term'),
         ('DEFAULT_PRODUCTION_METHOD_CD', '기본 생산 방식', 'Default Production Method'), ('TAX_INVOICE_DAY_AGREED_YN', '세금계산서 발행일 약정 여부', 'Tax Invoice Day Agreed'),
         ('TAX_INVOICE_AGREED_DAY_NO', '약정 세금계산서 발행일', 'Agreed Tax Invoice Day')]
DCT_LATE9 = [('SCM_SUPPLIER', c, f'생산 협력사 · {k}', f'Production Supplier · {e}', 'VALUE', '생산·소싱 WC-204 A, SY-67 A') for c, k, e in _SUP9]
# 2026-12-13 SY-69 A: 정의서가 "옛 값은 변경 로그에서 찾는다"고 적은 상품 마스터 4개·창고·가격 이력 종료 일시 (37개, 모두 1차). 번호는 늦은 블록 9
_MST = [('PRD_BRAND', '상품 브랜드', 'Product Brand', '상품 PC-226 A·PC-229 A·PC-230 A', [
          ('USE_YN', '브랜드 사용 여부', 'In-Use Flag'), ('RESPONSIBLE_ADMIN_USER_ID', '운영 담당 관리자', 'Responsible Administrator'),
          ('QUALITY_ASSURANCE_STANDARD_CN', '품질보증기준 문구', 'Quality Assurance Standard'), ('AFTER_SERVICE_MANAGER_NM', 'A/S 책임자 이름', 'After-Service Manager Name'),
          ('AFTER_SERVICE_PHONE_NO', 'A/S 전화번호', 'After-Service Phone Number')]),
        ('PRD_SEASON', '상품 시즌', 'Product Season', '상품 PC-236 A·PC-242 A', [
          ('USE_YN', '시즌 사용 여부', 'In-Use Flag'), ('RESPONSIBLE_ADMIN_USER_ID', '운영 담당 관리자', 'Responsible Administrator'),
          ('STYLE_NO_ISSUE_UNTIL_DT', '신규 품번 발급 마감 일자', 'New Style Number Issue Until Date'),
          ('FIRST_RELEASE_TARGET_DT', '첫 상품 출시 목표 일자', 'First Release Target Date'), ('LAST_RELEASE_TARGET_DT', '마지막 신규 상품 출시 목표 일자', 'Last New Release Target Date'),
          ('SEASON_OFF_START_DT', '시즌오프 시작 예정 일자', 'Season-Off Start Planned Date'), ('SEASON_OFF_END_DT', '시즌오프 종료 예정 일자', 'Season-Off End Planned Date'),
          ('POST_SEASON_STOCK_REVIEW_DUE_DT', '잔여재고 검토 예정 일자', 'Remaining Stock Review Date'), ('RELEASE_PLAN_CN', '출시 계획 메모', 'Release Plan Content'),
          ('TARGET_NET_SALES_AMT', '순매출 목표 금액', 'Target Net Sales Amount'), ('TARGET_SELL_THROUGH_RT', '재고 판매율 목표', 'Target Sell-Through Rate'),
          ('TARGET_GROSS_MARGIN_RT', '매출총이익률 목표', 'Target Gross Margin Rate')]),
        ('PRD_CATEGORY', '상품 관리 분류', 'Product Category', '상품 PC-213 A·PC-217 A', [
          ('USE_YN', '관리 분류 사용 여부', 'In-Use Flag'), ('RESPONSIBLE_ADMIN_USER_ID', '담당 관리자', 'Responsible Administrator')]),
        ('PRD_COLOR', '상품 컬러', 'Product Color', '상품 PC-251 A·PC-253 A·PC-254 A', [
          ('USE_YN', '컬러 사용 여부', 'In-Use Flag'), ('RESPONSIBLE_ADMIN_USER_ID', '담당 관리자', 'Responsible Administrator'), ('COLOR_HEX_VAL', '컬러칩 HEX 값', 'Color Chip Hex Value'),
          ('EXTERNAL_COLOR_STANDARD_CD', '외부 색 기준 체계', 'External Color Standard System'), ('EXTERNAL_COLOR_REFERENCE_NO', '외부 색 기준 번호', 'External Color Reference Number'),
          ('REFERENCE_CIELAB_L_VAL', '기준 견본 명도 값', 'Reference Lab L Value'), ('REFERENCE_CIELAB_A_VAL', '기준 견본 적색·녹색 축 값', 'Reference Lab a Value'),
          ('REFERENCE_CIELAB_B_VAL', '기준 견본 황색·청색 축 값', 'Reference Lab b Value'), ('COLOR_MEASUREMENT_CONDITION_CD', '색상 측정 조건', 'Color Measurement Condition'),
          ('REFERENCE_SWATCH_IMAGE_URL', '기준 견본 이미지 경로', 'Reference Swatch Image URL')]),
        ('SCM_WAREHOUSE', '창고', 'Warehouse', '창고 WC-2 A·WC-3 A·WC-6 A', [
          ('USE_YN', '창고 사용 여부', 'Use Flag'), ('RESPONSIBLE_ADMIN_USER_ID', '운영 담당 관리자', 'Responsible Administrator'), ('WAYBILL_DISPLAY_NM', '송장 표시 이름', 'Waybill Sender Display Name'),
          ('POSTAL_CODE_VAL', '창고 우편번호', 'Postal Code'), ('ROAD_ADDR', '창고 도로명 주소', 'Road Name Address'), ('DETAIL_ADDR', '창고 상세 주소', 'Detail Address'),
          ('REPRESENTATIVE_PHONE_NO', '창고 대표 전화번호', 'Representative Phone Number')]),
        ('PRD_PRICE_HIST', '상품 가격 이력', 'Product Price History', '상품 PC-66 A', [('APPLY_END_AT', '적용 종료 일시', 'Apply End At')])]
DCT_LATE10 = [(t, c, f'{tk} · {k}', f'{te} · {e}', 'VALUE', f'{b}, SY-69 A') for t, tk, te, b, cs in _MST for c, k, e in cs]
# 배송 사고 받은 금액 2개 (2026-12-15 차수-16 A): 2·3차에는 사고 담당 관리자가 직접 넣는다. 번호는 늦은 블록 9의 LATE_VALS12 뒤 104699~104700
DCT_LATE11 = [
 ('DLV_WAYBILL_ACCIDENT', 'COMPENSATION_RECEIVED_AMT', '출고 사고 · 배상 받은 금액', 'Waybill Accident · Compensation Received Amount', 'VALUE', '배송 DC-217 A, 차수-16 A'),
 ('DLV_PICKUP_WAYBILL_ACCIDENT', 'COMPENSATION_RECEIVED_AMT', '회수 사고 · 배상 받은 금액', 'Pickup Waybill Accident · Compensation Received Amount', 'VALUE', '배송 DC-217 A, 차수-16 A'),
]
# 공통코드 화면이 고치는 칸 9개 (2026-12-16 SY-78 A, 공통코드 CM-20 A): 추가 속성 5개(CM-16 A) 말고도 이름·설명·정렬·사용 여부의 이전·이후 값을 남긴다. 번호는 새 늦은 블록 10 104721~
DCT_LATE12 = [
 ('SYS_CODE', 'CODE_NM', '공통코드 값 · 한글 이름', 'Common Code · Korean Name', 'VALUE', '공통 CM-20 A, SY-78 A'),
 ('SYS_CODE', 'CODE_ENGLISH_NM', '공통코드 값 · 영문 이름', 'Common Code · English Name', 'VALUE', '공통 CM-20 A, SY-78 A'),
 ('SYS_CODE', 'CODE_DESC', '공통코드 값 · 설명', 'Common Code · Description', 'VALUE', '공통 CM-20 A, SY-78 A'),
 ('SYS_CODE', 'SORT_SN', '공통코드 값 · 정렬 순서', 'Common Code · Sort Order', 'VALUE', '공통 CM-20 A, SY-78 A'),
 ('SYS_CODE', 'USE_YN', '공통코드 값 · 사용 여부', 'Common Code · In-Use Flag', 'VALUE', '공통 CM-20 A, SY-78 A'),
 ('SYS_CODE_GROUP', 'CODE_GROUP_NM', '공통코드 그룹 · 한글 이름', 'Common Code Group · Korean Name', 'VALUE', '공통 CM-20 A, SY-78 A'),
 ('SYS_CODE_GROUP', 'CODE_GROUP_ENGLISH_NM', '공통코드 그룹 · 영문 이름', 'Common Code Group · English Name', 'VALUE', '공통 CM-20 A, SY-78 A'),
 ('SYS_CODE_GROUP', 'CODE_GROUP_DESC', '공통코드 그룹 · 설명', 'Common Code Group · Description', 'VALUE', '공통 CM-20 A, SY-78 A'),
 ('SYS_CODE_GROUP', 'USE_YN', '공통코드 그룹 · 사용 여부', 'Common Code Group · In-Use Flag', 'VALUE', '공통 CM-20 A, SY-78 A'),
]
# 임직원 연간 할인 한도의 수동 조정 2개 (2026-12-25, 확정설계_회원.md 1-15 "조정 4칸과 데이터 변경 로그", C-312 A). 번호는 늦은 블록 11의 LATE_VALS13 뒤 105234~
DCT_LATE13 = [
 ('MBR_EMPLOYEE_ANNUAL_DISCOUNT_LIMIT', 'ADJUSTED_LIMIT_AMT', '임직원 할인 한도 · 조정 금액', 'Employee Discount Limit · Adjusted Amount', 'VALUE', '회원 C-312 A'),
 ('MBR_EMPLOYEE_ANNUAL_DISCOUNT_LIMIT', 'LIMIT_ADJUST_REASON_CD', '임직원 할인 한도 · 조정 사유', 'Employee Discount Limit · Adjustment Reason', 'VALUE', '회원 C-312 A'),
]
# 생산 계획과 시즌 예산 3개 (2026-12-25 WC-415 A 조건 5: 최초 계획과 변경 계획을 보존). 번호는 늦은 블록 12의 105911~
DCT_LATE14 = [('SCM_PRODUCTION_PLAN', 'PLANNED_QTY', '생산 계획 · 계획 수량', 'Production Plan · Planned Quantity', 'VALUE', '생산·소싱 WC-415 A'),
              ('SCM_PRODUCTION_PLAN', 'TARGET_INBOUND_DT', '생산 계획 · 목표 입고일', 'Production Plan · Target Inbound Date', 'VALUE', '생산·소싱 WC-415 A'),
              ('SCM_SEASON_PLAN', 'PURCHASE_BUDGET_AMT', '시즌 생산 계획 · 매입 예산', 'Season Plan · Purchase Budget', 'VALUE', '생산·소싱 WC-415 A'),
              # 업체 반품 감액 서면 3개 (2026-12-25 11:01 승인 "업체반품칸 A"의 조건: 증빙의 변경 이력)
              ('SCM_VENDOR_RETURN', 'DEDUCTION_CONDITION_KEY_VAL', '업체 반품 · 근거 감액 조건 키', 'Vendor Return · Deduction Condition Key', 'VALUE', '생산·소싱 WC-262 A, WC-411 A'),
              ('SCM_VENDOR_RETURN', 'DEDUCTION_NOTICE_ISSUED_AT', '업체 반품 · 감액 서면 발급 일시', 'Vendor Return · Deduction Notice Issued At', 'VALUE', '생산·소싱 WC-262 A, WC-411 A'),
              ('SCM_VENDOR_RETURN', 'DEDUCTION_NOTICE_FILE_URL', '업체 반품 · 감액 서면 경로', 'Vendor Return · Deduction Notice File Path', 'VALUE', '생산·소싱 WC-262 A, WC-411 A'),
              # 부대비 청구의 증빙 번호와 줄 번호 (2026-12-25 11:18 승인 "부대비줄번호 A"의 조건, 27번 V152)
              ('SCM_LANDED_COST_CHARGE', 'EVIDENCE_NO', '부대비 청구 · 청구 증빙 번호', 'Landed Cost Charge · Evidence Number', 'VALUE', '생산·소싱 WC-414 A'),
              ('SCM_LANDED_COST_CHARGE', 'EVIDENCE_LINE_SN', '부대비 청구 · 청구서 줄 번호', 'Landed Cost Charge · Evidence Line Sequence', 'VALUE', '생산·소싱 WC-414 A'),
              # 저장된 연락처가 언제 바뀌었는지 (2026-12-25 11:29 연락처유예 A). 값은 남기지 않는다
              ('SCM_SUPPLIER', 'CONTACT_JSON_ENC', '협력사 · 담당자 연락처', 'Supplier · Contact', 'FACT', '생산·소싱 WC-428 C')]
DATA_CHANGE_TARGET = DATA_CHANGE_TARGET + DCT_LATE + DCT_LATE3 + DCT_LATE4 + DCT_LATE5 + DCT_LATE6 + DCT_LATE7 + DCT_LATE8 + DCT_LATE9 + DCT_LATE10 + DCT_LATE11 + DCT_LATE12 + DCT_LATE13 + DCT_LATE14

# 시스템 정책 그룹 SYSTEM_POLICY (SY-26 A, CM-15 A 형식): (키, 한글, 영문, ATTR1 값('' = [미정]), 예시 여부, 단위, 형식, 쓰는 테이블, 근거, 설명, 차수)
_VP = [('EMAIL_CHANGE', '이메일 변경', 'Email Change', '1차'), ('REFUND_ACCOUNT_ONE_WON', '환불 계좌 1원 인증', 'Refund Account One-Won', '2차'),
       ('GIFT_RECIPIENT', '선물 받는 사람 확인', 'Gift Recipient', '2차'), ('ADMIN_LOGIN', '관리자 로그인', 'Administrator Login', '1차'),
       ('GUEST_ORDER_PASSWORD_RESET', '비회원 조회 비밀번호 재설정', 'Guest Order Password Reset', '2차')]
# 구현 설정값을 [예]로 (2026-12-13 CM-40 A): 목적 → (유효 시간 분, 설명 끝 문장). 시도 한도는 두 목적 모두 5회
_VEX = {'ADMIN_LOGIN': ('3', '. 값은 구현 IM-122 A 설정값 [예] (CM-40 A)'), 'EMAIL_CHANGE': ('10', '. 값은 구현 IM-245 A 설정값 [예] (CM-40 A)')}
# 2차 목적 3개의 유효 시간 (CM-58 A). 다시 받으면 앞 번호는 무효이고, 틀린 횟수는 다시 받아도 이어서 센다 (12-25 조건)
_PK = {'GUEST_ORDER_PASSWORD_RESET': 'GUEST_ORDER_PASSWORD'}   # NS-128 A: 공통코드 50자를 넘어 정책값 이름에서만 끝의 RESET을 뺀다. 인증 목적 값은 그대로
_VE2 = {'REFUND_ACCOUNT_ONE_WON': '10', 'GIFT_RECIPIENT': '5', 'GUEST_ORDER_PASSWORD_RESET': '5'}
POLICY = ([(f'VERIFICATION_VALID_PERIOD_{_PK.get(c, c)}', f'{k} 인증번호 유효 시간' if c in _VEX else f'인증번호 유효 시간 ({k})', f'Verification Expiry ({e})', _VEX.get(c, (_VE2.get(c, ''), ''))[0], c in _VEX, 'MINUTE', 'INTEGER', 'SYS_VERIFICATION_CODE', 'SY-16 A' + ('' if c in _VEX else ', CM-58 A'), '발급 일시 + 이 값 = 만료 일시' + _VEX.get(c, ('', ''))[1], ph) for c, k, e, ph in _VP]
          + [(f'VERIFICATION_ATTEMPT_LIMIT_{_PK.get(c, c)}', f'{k} 인증번호 확인 시도 한도' if c in _VEX else f'인증 시도 한도 ({k})', f'Verification Attempt Limit ({e})', '5', c in _VEX, 'COUNT', 'INTEGER', 'SYS_VERIFICATION_CODE', 'SY-16 A, SY-17 A' + ('' if c in _VEX else ', CM-58 A'), '발급 때 행에 복사' + _VEX.get(c, ('', '. 다시 받아도 틀린 횟수를 0으로 되돌리지 않는다'))[1], ph) for c, k, e, ph in _VP]
          + [('VERIFICATION_RESEND_MIN_INTERVAL', '인증번호 다시 보내기 최소 간격', 'Verification Resend Min Interval', '60', True, 'SECOND', 'INTEGER', 'SYS_VERIFICATION_CODE', 'SY-17 A', '같은 수신처 해시의 마지막 행 생성 일시부터. 값은 구현 IM-122 A 설정값 [예] (CM-40 A)', '1차'),
             ('VERIFICATION_DAILY_SEND_LIMIT', '수신처별 하루 인증번호 발송 한도', 'Verification Daily Send Limit', '20', True, 'COUNT', 'INTEGER', 'SYS_VERIFICATION_CODE', 'SY-17 A', '최근 24시간 행 수. 값은 구현 IM-122 A 설정값 [예] (CM-40 A)', '1차'),
             ('VERIFICATION_CODE_RETENTION_PERIOD', '인증번호 보관 기간', 'Verification Row Retention', '7', False, 'DAY', 'INTEGER', 'SYS_VERIFICATION_CODE', 'SY-19 A, SY-77 A', '사용·무효·만료 뒤', '1차'),
             ('MEMBER_STATUS_HIST_RETENTION_PERIOD', '회원 상태 이력 보관 기간', 'Member Status History Retention', '3', False, 'YEAR', 'INTEGER', 'SYS_STATUS_HIST', 'SY-3 A, SY-73 A', '탈퇴 확정부터', '1차'),
             ('DATA_CHANGE_LOG_RETENTION_PERIOD', '데이터 변경 로그 보관 기간', 'Data Change Log Retention', '3', False, 'YEAR', 'INTEGER', 'SYS_DATA_CHANGE_LOG', '회원 26-3, SY-43 A', '월 파티션 제거. 기록한 달의 말일부터 센다', '1차'),
             ('ADMIN_ACTION_LOG_RETENTION_PERIOD', '관리자 작업 로그 보관 기간', 'Administrator Action Log Retention', '3', False, 'YEAR', 'INTEGER', 'SYS_ADMIN_ACTION_LOG', '회원 28-14, SY-43 A', '월 파티션 제거. 기록한 달의 말일부터 센다', '1차'),
             ('PII_ACCESS_LOG_RETENTION_PERIOD', '개인정보 접속 기록 보관 기간', 'PII Access Log Retention', '3', False, 'YEAR', 'INTEGER', 'SYS_PII_ACCESS_LOG', '회원 28-14, SY-11 A', '상세 테이블 함께', '1차'),
             ('SEARCH_KEYWORD_LOG_RETENTION', '검색어 로그 보관 기간', 'Search Keyword Log Retention', '1', False, 'YEAR', 'INTEGER', 'SYS_SEARCH_KEYWORD_LOG', '회원 28-16, SY-23 A, SY-43 A', '월 파티션 제거. 기록한 달의 말일부터 센다', '3차'),
             ('PARTITION_PRECREATE_MONTHS', '월 파티션 미리 만드는 개월 수', 'Partition Pre-Create Months', '3', False, 'MONTH', 'INTEGER', 'SYS_DATA_CHANGE_LOG', '회원 C-237 A, SY-8 A', '네 로그 공통', '1차'),
             ('PII_ACCESS_LOG_REVIEW_CYCLE', '개인정보 접속 기록 점검 주기', 'PII Access Log Review Cycle', '1', False, 'MONTH', 'INTEGER', 'SYS_PII_ACCESS_LOG', 'SY-30 A, SY-77 A', '내부 관리계획이 정하는 주기, 다운로드는 사유 확인 (안전성 확보조치 기준 8조 2항)', '1차'),
             ('PII_ACCESS_REVIEW_WORK_START_TIME', '접속 기록 점검 업무 시작 시각', 'PII Access Review Work Start Time', '08:00', False, 'TIME_OF_DAY', 'TIME', 'SYS_PII_ACCESS_LOG', 'SY-35 A, SY-70 A', '이 시각 전 조회를 업무 시간 밖으로 점검 요약에 표시. 영업일 달력의 법정 영업일이 아닌 날은 하루 종일 업무 시간 밖', '1차'),
             ('PII_ACCESS_REVIEW_WORK_END_TIME', '접속 기록 점검 업무 종료 시각', 'PII Access Review Work End Time', '20:00', False, 'TIME_OF_DAY', 'TIME', 'SYS_PII_ACCESS_LOG', 'SY-35 A, SY-70 A', '이 시각 뒤 조회를 업무 시간 밖으로 표시', '1차'),
             ('PII_ACCESS_REVIEW_BULK_DOWNLOAD_SUBJECT_COUNT', '다량 다운로드 기준 정보주체 수', 'Bulk Download Subject Count Threshold', '1000', False, 'PIECE', 'INTEGER', 'SYS_PII_ACCESS_LOG', 'SY-35 A, SY-71 A', '대상 정보주체 수가 이 값 이상인 다운로드를 따로 표시(명)', '1차'),
             ('PII_ACCESS_REVIEW_AUTHENTICATION_FAILURE_COUNT', '연속 인증 실패 표시 기준 횟수', 'Consecutive Login Failure Review Threshold', '3', False, 'COUNT', 'INTEGER', 'SYS_PII_ACCESS_LOG', 'SY-35 A, SY-72 A', '점검 대상 선정 기준이며 실패 누계가 아니다. 같은 아이디의 로그인·2차 인증 실패가 최종 로그인 성공 없이 이 횟수 이상 이어진 구간을 점검 화면에 표시한다. 잠금 기준보다 낮게 둔다 (SY-72 A, 구현 IM-528 A)', '1차')])
# 임직원 회사 이메일 확인 (회원 C-332 A, 2026-12-25): 이메일 변경과 같은 10분, 5번. 번호는 늦은 블록 12의 105904~105906 (sys/cmm.py)
POLICY += [('VERIFICATION_VALID_PERIOD_EMPLOYEE_COMPANY_EMAIL', '인증번호 유효 시간 (임직원 회사 이메일 확인)', 'Verification Expiry (Employee Company Email)', '10', False, 'MINUTE', 'INTEGER', 'SYS_VERIFICATION_CODE', 'SY-16 A, 회원 C-332 A', '발급 일시 + 이 값 = 만료 일시', '2차'),
           ('VERIFICATION_ATTEMPT_LIMIT_EMPLOYEE_COMPANY_EMAIL', '인증 시도 한도 (임직원 회사 이메일 확인)', 'Verification Attempt Limit (Employee Company Email)', '5', False, 'COUNT', 'INTEGER', 'SYS_VERIFICATION_CODE', 'SY-16 A, SY-17 A, 회원 C-332 A', '발급 때 행에 복사. 다시 받아도 틀린 횟수를 0으로 되돌리지 않는다', '2차')]
LATE_FIXED = {('VERIFICATION_PURPOSE', 'EMPLOYEE_COMPANY_EMAIL'): 105904, ('SYSTEM_POLICY', 'VERIFICATION_VALID_PERIOD_EMPLOYEE_COMPANY_EMAIL'): 105905, ('SYSTEM_POLICY', 'VERIFICATION_ATTEMPT_LIMIT_EMPLOYEE_COMPANY_EMAIL'): 105906}
# CM-51 A (2026-12-13): 구현 설정값 [예](CM-40 A) 6개를 지금 값으로 확정한다
POLICY = [(r[:4] + (False,) + r[5:9] + (r[9].replace(' 설정값 [예] (CM-40 A)', ' 설정값 (CM-40 A, CM-51 A로 확정)'),) + r[10:]) if ' 설정값 [예] (CM-40 A)' in r[9] else r for r in POLICY]
import os as _pro, sys as _prs; _prs.path.insert(0, _pro.path.join(_pro.path.dirname(_pro.path.abspath(__file__)), '..', 'util')); import policy_range as _PR  # 허용 범위 (공통코드 CM-56 A, 구현 IM-571 B)
POLICY = _PR.apply('SYSTEM_POLICY', POLICY, 9)

# 나중에 더한 값 (2026-12-06 SY-34 A·SY-35 A): 기존 CODE_ID를 지키려고 sys/cmm.py가 정책 그룹 뒤에서 이 순서로 번호를 준다. (그룹 키, 값 코드)
LATE_VALS = [('ADMIN_ACTION_TYPE', 'PII_ACCESS_REVIEW'), ('SYSTEM_POLICY', 'PII_ACCESS_REVIEW_WORK_START_TIME'), ('SYSTEM_POLICY', 'PII_ACCESS_REVIEW_WORK_END_TIME'),
             ('SYSTEM_POLICY', 'PII_ACCESS_REVIEW_BULK_DOWNLOAD_SUBJECT_COUNT'), ('SYSTEM_POLICY', 'PII_ACCESS_REVIEW_AUTHENTICATION_FAILURE_COUNT'),
             ('ADMIN_ACTION_TYPE', 'STATUS_CHANGE'), ('PII_ACCESS_REASON', 'DATA_SUBJECT_REQUEST'), ('SEARCH_ENTRY_POINT', 'RELATED_KEYWORD'), ('SEARCH_ENTRY_POINT', 'TAG_LINK')]  # SY-37~SY-40
# 뺀 값 (SY-39 B): 번호를 다시 쓰지 않도록 sys/cmm.py가 그 그룹 값 뒤에서 번호만 건너뛴다. 그룹 키 → 뺀 값 (그룹의 마지막 값이었던 것만)
RETIRED_VALS = {'PII_ACCESS_FAILURE_REASON': ['IP_NOT_ALLOWED']}
# 늦은 블록에 더한 값 (2026-12-06 SY-41 A, SY-42 A, SY-44 A, 번호 위치 SY-45 A): 시스템 값 자리가 차서 sys/cmm.py가 늦은 블록(102801~102820)의 데이터 변경 대상 다음에서 이 순서로 번호를 준다
LATE_VALS2 = [('ADMIN_ACTION_TYPE', 'PERMISSION_REVIEW'), ('ADMIN_ACTION_TYPE', 'PII_PURGE_REVIEW'), ('ADMIN_ACTION_TYPE', 'PII_BREACH_RESPONSE'), ('RETIRED_KEY_TYPE', 'BATCH_JOB_CD'),
              ('RETIRED_KEY_TYPE', 'CLAIM_NO'), ('EXTERNAL_VENDOR_TYPE', 'REPAIR_SHOP')]  # BATCH_JOB_CD는 SY-46 A, 끝 2개는 SY-50 A·SY-51 A (102813·102814)
# 늦은 블록 3 (2026-12-06 SY-54 A): 늦은 블록(102801~102820)에 6자리만 남아, 프로모션 넘김 받기 2의 새 값 7개를 알림 늦은 블록(103141~103160) 뒤 103161~103180에서 받는다.
# 순서: 이 목록(재사용 금지 유형) → 데이터 변경 대상 DCT_LATE3
LATE_VALS3 = [('RETIRED_KEY_TYPE', 'PROMOTION_NO')]  # SY-52 A (103161)
# 늦은 블록 5 (2026-12-10 NT-48 A): 고객센터 블록(103640까지) 뒤 103641~103700. 이 순서 → 데이터 변경 대상 DCT_LATE5 순으로 번호를 준다
LATE_VALS5 = ([('RETIRED_KEY_TYPE', c) for c in ('EXHIBITION_NO', 'DISPLAY_CONTENT_NO', 'DISPLAY_CATEGORY_PATH', 'DISPLAY_PAGE_PATH', 'INQUIRY_NO')]
              + [('STATUS_HIST_TARGET', t) for t in ('PRM_EXHIBITION', 'PRM_DISPLAY_CONTENT', 'PRM_NOTICE', 'PRM_REVIEW', 'CLM_INQUIRY')]
              + [('EXTERNAL_VENDOR_TYPE', c) for c in ('CONSULTATION_SOLUTION', 'CALL_SYSTEM', 'FILE_SCAN')])  # SY-56 A, SY-57 A, SY-60 A
LATE_VALS6 = [('ADMIN_ACTION_TYPE', 'STAT_DOWNLOAD')]  # 통계 ST-33 C (2026-12-10): 늦은 블록 5에서 데이터 변경 대상 뒤 번호(기존 번호 그대로)
LATE_VALS7 = [('RETIRED_KEY_TYPE', 'FREEBIE_ITEM_CD'), ('RETIRED_KEY_TYPE', 'SUPPLY_ITEM_CD'), ('EXTERNAL_VENDOR_TYPE', 'NON_SALE_ITEM_SUPPLIER')]  # 창고 WC-126 A (2026-12-12): 늦은 블록 5에서 STAT_DOWNLOAD 다음, 그 뒤 DCT_LATE6
# 늦은 블록 6 (2026-12-12 SY-62 A·SY-63 A): 늦은 블록 5가 8자리만 남아 정산 블록(104020까지) 뒤 104021~104040에서 받는다. 이 순서 → 데이터 변경 대상 DCT_LATE7
LATE_VALS8 = ([('STATUS_HIST_TARGET', t) for t in ('SCM_SETTLEMENT_AFFILIATE', 'SCM_SETTLEMENT_AFFILIATE_PAYOUT', 'SCM_SETTLEMENT_MONTHLY_CLOSING')]
              + [('RETIRED_KEY_TYPE', 'AFFILIATE_CD'), ('PII_ARCHIVE_REASON', 'AFFILIATE_TAX_RECORD'), ('PII_SUBJECT_TYPE', 'AFFILIATE')])
# 늦은 블록 7 (2026-12-12 SY-64 A·SY-65 A): 늦은 블록 6이 6자리만 남아 배송 늦은 블록 2(104060까지) 뒤 104061~104080에서 받는다. 이 순서 → 데이터 변경 대상 DCT_LATE8
LATE_VALS9 = [('STATUS_HIST_TARGET', t) for t in ('DLV_WAYBILL_ACCIDENT', 'DLV_PICKUP_WAYBILL_ACCIDENT')]
# 늦은 블록 8 (2026-12-12 SY-66 A·SY-67 A, 생산·소싱 넘김 받기): 늦은 블록 7이 8자리만 남아 창고 본 설계 블록(104600까지) 뒤 104601~104640에서 받는다. 이 순서 → 데이터 변경 대상 DCT_LATE9
_SOU_ST = ('SCM_SUPPLIER', 'SCM_PRODUCTION_PLAN', 'SCM_PURCHASE_ORDER', 'SCM_SUPPLIER_PAYMENT', 'SCM_COLOR_SWATCH')
LATE_VALS10 = ([('EXTERNAL_VENDOR_TYPE', c) for c in ('PRODUCTION_SUPPLIER', 'FORWARDER', 'CUSTOMS_BROKER', 'INSPECTION_AGENCY')]
               + [('RETIRED_KEY_TYPE', c) for c in ('PURCHASE_ORDER_NO', 'SUPPLIER_PAYMENT_NO')]
               + [('STATUS_HIST_TARGET', t) for t in _SOU_ST] + [('PII_SUBJECT_TYPE', 'SUPPLIER')])
# 늦은 블록 8 이어서 (2026-12-13 SY-68 A, 창고 본 설계 넘김 받기): 데이터 변경 대상 DCT_LATE9 뒤 104622~에서 받는다(기존 번호 그대로)
_WMS_ST = ('SCM_RECEIPT', 'SCM_RECEIPT_INSPECTION', 'SCM_RELOCATION', 'SCM_STOCKTAKE', 'SCM_DISPOSAL_WORK', 'SCM_SET_WORK')
LATE_VALS11 = [('STATUS_HIST_TARGET', t) for t in _WMS_ST]
LATE_VALS13 = [('STATUS_HIST_TARGET', 'PRM_CAMPAIGN'), ('RETIRED_KEY_TYPE', 'CAMPAIGN_NO'), ('RETIRED_KEY_TYPE', 'COUPON_PACK_NO')]  # 2026-12-25 마케팅·전시 2차 확정 (PM-170 A, PM-181 A): 105231~105240
LATE_VALS14 = [('STATUS_HIST_TARGET', 'SCM_VENDOR_RETURN'), ('STATUS_HIST_TARGET', 'SCM_SUPPLIER_BANK_ACCOUNT'), ('EXTERNAL_VENDOR_TYPE', 'CARGO_INSURER'), ('STATUS_HIST_TARGET', 'SCM_CARGO_LOSS_CLAIM')]  # 2026-12-25 WC-411 A, WC-428 C: 늦은 블록 12 (105901~105940)
LATE_VALS15 = [('STATUS_HIST_TARGET', 'PAY_RECONCILIATION_MISMATCH'), ('STATUS_HIST_TARGET', 'PAY_DEPOSIT_PAYOUT_REQUEST'), ('STATUS_HIST_TARGET', 'MBR_SANCTION')]  # 2026-12-25 결제 2차 확정 (PYC-234 A, PYC-237 A): 늦은 블록 11에서 데이터 변경 대상 DCT_LATE13 뒤(105236~)
LATE_VALS16 = [('STATUS_HIST_TARGET', 'MBR_ACCOUNT_MERGE_HIST'), ('STATUS_HIST_TARGET', 'MBR_PROFILE_IMAGE')]  # 2026-12-25 회원 2차 확정 (C-318 A, C-320 A): 2번이 나눈 106401~106600의 끝 106581~106600
LATE_VALS17 = {('STATUS_HIST_TARGET', 'MBR_EMPLOYEE_ELIGIBILITY_TERMINATION'): 106674}  # 회원 C-351 A (2026-12-25), 번호는 2번이 줌
LATE_VALS12 = [('ADMIN_ACTION_TYPE', 'DATA_EXPORT')]  # 2026-12-15 구현 IM-509 A 넘김: 늦은 블록 9에서 데이터 변경 대상 DCT_LATE10 뒤(104698)

# 차수 (SY-25 A, SY-27 A)
PHASE = {t: '1차' for t in ('SYS_STATUS_HIST', 'SYS_DATA_CHANGE_LOG', 'SYS_ADMIN_ACTION_LOG', 'SYS_PII_ACCESS_LOG', 'SYS_PII_ACCESS_LOG_SUBJECT',
                            'SYS_PII_ARCHIVE', 'SYS_RETIRED_KEY', 'SYS_VERIFICATION_CODE', 'SYS_EXTERNAL_VENDOR', 'SYS_BUSINESS_CALENDAR')}
PHASE_COL = {}
CODE_PHASE = {('TARGET_TABLE_NM', t): '2차' for t in ('MBR_MEMBER_ELIGIBILITY', 'INV_FREEBIE_STOCK', 'INV_MONTHLY_CLOSING')}
CODE_PHASE.update({('RETIRED_KEY_TYPE_CD', 'CLAIM_NO'): '2차', ('VENDOR_TYPE_CD', 'REPAIR_SHOP'): '2차'})  # SY-50 A, SY-51 A
CODE_PHASE.update({('RETIRED_KEY_TYPE_CD', 'PROMOTION_NO'): '2차'})  # SY-52 A
CODE_PHASE.update({('TARGET_TABLE_NM', t): '2차' for _g, t in list(LATE_VALS16) + list(LATE_VALS17)})
CODE_PHASE.update({('RETIRED_KEY_TYPE_CD', 'CAMPAIGN_NO'): '2차', ('RETIRED_KEY_TYPE_CD', 'COUPON_PACK_NO'): '2차', ('TARGET_TABLE_NM', 'PRM_CAMPAIGN'): '2차', ('TARGET_TABLE_NM', 'MBR_SANCTION'): '2차', ('TARGET_TABLE_NM', 'PAY_RECONCILIATION_MISMATCH'): '2차', ('TARGET_TABLE_NM', 'PAY_DEPOSIT_PAYOUT_REQUEST'): '2차'})  # PM-170 A, PM-181 A
CODE_PHASE.update({k: '2차' for k in [('RETIRED_KEY_TYPE_CD', c) for c in ('EXHIBITION_NO', 'DISPLAY_CONTENT_NO', 'DISPLAY_CATEGORY_PATH', 'DISPLAY_PAGE_PATH', 'INQUIRY_NO')]
                   + [('TARGET_TABLE_NM', t) for t in ('PRM_EXHIBITION', 'PRM_DISPLAY_CONTENT', 'PRM_NOTICE', 'PRM_REVIEW', 'CLM_INQUIRY')]
                   + [('VENDOR_TYPE_CD', c) for c in ('CONSULTATION_SOLUTION', 'CALL_SYSTEM', 'FILE_SCAN')]})  # SY-56 A, SY-57 A, SY-60 A
CODE_PHASE.update({('RETIRED_KEY_TYPE_CD', 'FREEBIE_ITEM_CD'): '2차', ('RETIRED_KEY_TYPE_CD', 'SUPPLY_ITEM_CD'): '2차', ('VENDOR_TYPE_CD', 'NON_SALE_ITEM_SUPPLIER'): '2차'})  # 창고 WC-126 A
CODE_PHASE.update({('ARCHIVE_REASON_CD', 'WITHDRAWN_INQUIRY'): '2차', ('ARCHIVE_REASON_CD', 'UNREFUNDED_DEPOSIT'): '2차'})
CODE_PHASE.update({k: '2차' for k in [('TARGET_TABLE_NM', t) for t in ('SCM_SETTLEMENT_AFFILIATE', 'SCM_SETTLEMENT_AFFILIATE_PAYOUT', 'SCM_SETTLEMENT_MONTHLY_CLOSING')]
                   + [('RETIRED_KEY_TYPE_CD', 'AFFILIATE_CD'), ('ARCHIVE_REASON_CD', 'AFFILIATE_TAX_RECORD'), ('SUBJECT_TYPE_CD', 'AFFILIATE')]})  # SY-62 A, SY-63 A
CODE_PHASE.update({('TARGET_TABLE_NM', t): '2차' for t in ('DLV_WAYBILL_ACCIDENT', 'DLV_PICKUP_WAYBILL_ACCIDENT')})  # SY-64 A
CODE_PHASE.update({('TARGET_TABLE_NM', t): '2차' for t in ('SCM_RECEIPT', 'SCM_RECEIPT_INSPECTION', 'SCM_RELOCATION', 'SCM_STOCKTAKE', 'SCM_DISPOSAL_WORK', 'SCM_SET_WORK')})  # SY-68 A
CODE_PHASE.update({k: '2차' for k in [('VENDOR_TYPE_CD', c) for c in ('PRODUCTION_SUPPLIER', 'FORWARDER', 'CUSTOMS_BROKER', 'INSPECTION_AGENCY')]
                   + [('RETIRED_KEY_TYPE_CD', c) for c in ('PURCHASE_ORDER_NO', 'SUPPLIER_PAYMENT_NO')]
                   + [('TARGET_TABLE_NM', t) for t in _SOU_ST] + [('SUBJECT_TYPE_CD', 'SUPPLIER')]})  # SY-66 A, SY-67 A
CODE_PHASE.update({('VERIFICATION_PURPOSE_CD', c): ph for c, k, e, ph in _VP})
CODE_PHASE[('VERIFICATION_PURPOSE_CD', 'EMPLOYEE_COMPANY_EMAIL')] = '2차'  # 회원 C-332 A
CODES['SUBJECT_TYPE_CD'] = CODES['SUBJECT_TYPE_CD'] + [('INQUIRY_APPLICANT', '문의 신청인', 'Inquiry Applicant', '참조 값 = 문의 ID. 비회원이나 대리인의 문의와 개인정보 요구를 열거나 가림을 풀 때 (고객센터 CL-221 A, 고객센터-제안 A 2026-12-25 13:13)', len(CODES['SUBJECT_TYPE_CD']) + 1)]
# 비회원 문의 (2026-12-25 고객센터 CL-221 A): 번호는 9번의 3차 새 블록에서. 유효 시간은 고객센터 정책 그룹 `INQUIRY_POLICY`에 둔다
_LF3 = {('VERIFICATION_PURPOSE', 'GUEST_INQUIRY_CREATE'): 106022, ('VERIFICATION_PURPOSE', 'GUEST_INQUIRY_LOOKUP'): 106023, ('VERIFICATION_PURPOSE', 'PRIVACY_RESULT_VIEW'): 106086, ('VERIFICATION_INVALIDATION_REASON', 'SECURITY_REVOKED'): 106105, ('VERIFICATION_TARGET_TYPE', 'INQUIRY'): 106024, ('VERIFICATION_TARGET_TYPE', 'CONTACT'): 106025, ('PII_SUBJECT_TYPE', 'INQUIRY_APPLICANT'): 106027, ('STATUS_HIST_TARGET', 'PRM_DISPLAY_PAGE'): 106050, ('STATUS_HIST_TARGET', 'PRD_STYLE_FUNCTIONAL_CLAIM'): 106077}
CODE_PHASE.update({({'PII_SUBJECT_TYPE': 'SUBJECT_TYPE_CD', 'STATUS_HIST_TARGET': 'TARGET_TABLE_NM', 'VERIFICATION_INVALIDATION_REASON': 'INVALIDATION_REASON_CD'}.get(g, g + '_CD'), c): '3차' for g, c in _LF3}); LATE_FIXED = LATE_FIXED | _LF3

# 3단계 운영 기반 (2026-12-15, 차수 계획 차수-8 A: 값 차수는 기능 차수): 위 줄들은 결정 때 "2차"로 적었다. 차수 계획표(util/phase_plan.py)에 맞춰 3차(마케팅·고객 응대)·4차(공급망·정산) 값을 바꾼다.
import os as _os2, sys as _sys2; _sys2.path.insert(0, _os2.path.join(_os2.path.dirname(_os2.path.abspath(__file__)), '..', 'util')); import phase_plan as _PP2
CODE_PHASE.update({k: _PP2.PLAN[k[1]] for k in list(CODE_PHASE) if k[0] == 'TARGET_TABLE_NM' and k[1] in _PP2.PLAN})
CODE_PHASE.update({('RETIRED_KEY_TYPE_CD', c): '3차' for c in ('EXHIBITION_NO', 'DISPLAY_CONTENT_NO', 'DISPLAY_CATEGORY_PATH', 'DISPLAY_PAGE_PATH', 'INQUIRY_NO')})
CODE_PHASE.update({('RETIRED_KEY_TYPE_CD', c): '4차' for c in ('SUPPLY_ITEM_CD', 'AFFILIATE_CD', 'PURCHASE_ORDER_NO', 'SUPPLIER_PAYMENT_NO')})
CODE_PHASE.update({('VENDOR_TYPE_CD', c): '3차' for c in ('CONSULTATION_SOLUTION', 'CALL_SYSTEM', 'FILE_SCAN')})
CODE_PHASE.update({('VENDOR_TYPE_CD', c): '4차' for c in ('PRODUCTION_SUPPLIER', 'FORWARDER', 'CUSTOMS_BROKER', 'INSPECTION_AGENCY')})  # NON_SALE_ITEM_SUPPLIER는 사은품(2차)부터 써서 2차
CODE_PHASE.update({('ARCHIVE_REASON_CD', 'WITHDRAWN_INQUIRY'): '3차', ('ARCHIVE_REASON_CD', 'AFFILIATE_TAX_RECORD'): '4차', ('SUBJECT_TYPE_CD', 'AFFILIATE'): '4차', ('SUBJECT_TYPE_CD', 'SUPPLIER'): '4차'})
CONFIRMED_GROUPS = set()
CONFIRMED_TABLES = set()

CONFIRM = [
 ('상태 이력 대상별 보관 기간 [닫힘]', '2026-12-13 닫음: 회원 탈퇴 확정 + 3년(SY-73 A), 상품 마스터는 지우지 않고 승인 전 삭제 스타일만 + 1년(SY-74 A), 표시 내용 이력·입고 예정은 원래 행과 같이(SY-75 A, SY-76 A). 2차 대상은 모두 원래 행과 같이(SY-57 A 등).', '`STATUS_HIST_TARGET`'),
 ('데이터 변경 대상 목록 [1차 닫힘]', '2026-12-13 닫음 (확인 목록 1차 잔여 정리, 상품 PC-350 경위): 1차 남은 것 없음(SY-69 A). 회원 2차 13개는 회원 2차 컬럼 검토 때. 원래 내용: 1차 테이블에서 남은 것은 없다(상품 16 B 항목은 PC-326 A, 상품 마스터·창고·가격 이력 종료 일시는 SY-69 A로 더함). 회원 2차 항목 13개(환불 계좌, 체형, 알림 설정, 임직원 여부)는 회원 2차 컬럼 검토 때 컬럼 단위로 더한다 (회원 C-257 B, SY-26 A 넘김).', '`DATA_CHANGE_TARGET`'),
 ('관리자 테이블 이름', '`SYS_ADMIN_USER`·`SYS_ADMIN_SESSION`·`SYS_ADMIN_PERMISSION`은 관리자 도메인(AD-1~AD-22)의 후보 이름이다. 이름이 바뀌면 FK 문구를 고친다.', '`SYS_EXTERNAL_VENDOR`, `SYS_IP_ACCESS_EXCEPTION`, 로그 3개'),
 ('보유 사유 값 [닫힘]', '2026-12-13 닫음 (확인 목록 1차 잔여 정리, 상품 PC-350 경위): 회원 그룹 `PII_RETENTION_REASON` 재사용으로 정함(SY-13 A). 원래 내용: 분리 보관 행의 개인정보 보유 사유는 회원 그룹 `PII_RETENTION_REASON`(1007, 주문·결제 값 포함)을 그대로 쓰고 정의서에는 참조 행 한 줄만 두었다. 휴면 행은 회원 원래 보유 사유를 따른다.', '`SYS_PII_ARCHIVE`'),
 ('테이블 이름', '13개 테이블 이름은 모두 후보다. `SYS_STATUS_HIST`·`SYS_RETIRED_KEY`·`SYS_PII_ARCHIVE`는 공통 결정에서 쓴 이름이다.', '전체'),
]
CODE_PHASE.update({('TARGET_TABLE_NM', t): '4차' for t in ('SCM_VENDOR_RETURN', 'SCM_SUPPLIER_BANK_ACCOUNT', 'SCM_CARGO_LOSS_CLAIM')}); CODE_PHASE[('VENDOR_TYPE_CD', 'CARGO_INSURER')] = '4차'  # WC-411 A, WC-428 C, WC-453 A
# 검색어 기록 (검색-임시 A, 2026-12-25)
exec(compile(open(_os2.path.join(_os2.path.dirname(_os2.path.abspath(__file__)), 'phase3.py'), encoding='utf-8').read(), 'phase3.py', 'exec'))
GROUP_NAME['SORT_METHOD_CD'] = 'SEARCH_SORT_METHOD'
exec(compile(open(_os2.path.join(_os2.path.dirname(_os2.path.abspath(__file__)), 'phase2.py'), encoding='utf-8').read(), 'sys/phase2.py', 'exec'))  # 2차: 증빙 보관 연장 (C-343 A)
