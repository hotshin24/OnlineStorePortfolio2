# 배치(BAT) 도메인 테이블·컬럼 정의 (제안, 확정 전). 1차 전에 하는 배치 최소 설계 (구현 전 점검 4번, 공통코드 → 관리자 → 시스템 → 배치 → 알림).
# 근거: 선행결정 11(11-1 C 혼합, 11-2 A 공통 실행 이력, 잠금 테이블), 8(행위자), MY-7 A, MY-12 A, 배치 컬럼 검토 BT-1~BT-36 (2026-12-05, BT-25~BT-31은 2026-12-06 법률 검토, BT-32~BT-36은 같은 날 시스템·알림 넘김 작업). 테이블 이름은 후보다.
# 컬럼: (물리명, 한글 논리명, 영문 논리명, 타입, NULL(N=NOT NULL, Y=허용), 기본값, 제약, 설명)
# 테이블의 cols는 [(컬럼 그룹 이름, [컬럼...]), ...] 순서 그대로가 규칙 8 순서다 (8-C A: 그룹도 중요도 순).
import os, sys, importlib.util
ID = 'BIGINT'
YN = 'CHAR(1)'
TS = 'DATETIME(6)'
NOW = 'CURRENT_TIMESTAMP(6)'

def yn(p, ko, en, d, desc):
    return (p, ko, en, YN, 'N', f"'{d}'", 'CK (Y/N)', desc)

def fk(p, ko, en, target, null='N', extra='', desc=''):
    return (p, ko, en, ID, null, '', f'FK → `{target}`' + (', ' + extra if extra else ''), desc)

def cd(p, ko, en, null='N', desc='', n=20, ck='CK (값 목록)'):
    return (p, ko, en, f'VARCHAR({n})', null, '', ck, desc)

def cnt(p, ko, en, desc, null='N', df='0', ck='CK (0 이상)'):
    return (p, ko, en, 'INT', null, df, ck, desc)

T = []
def table(**kw):
    kw.setdefault('idx', []); kw.setdefault('check', []); kw.setdefault('pii', False); kw.setdefault('ldel', False)
    T.append(kw)

# =========================================================== 1. 배치 작업
table(t='SYS_BATCH_JOB', ko='배치 작업', en='Batch Job',
 desc='배치 작업 하나마다 1행 (BT-2 A). 애플리케이션 배치와 MySQL Event Scheduler 이벤트(선행 11-1 C, MY-12 A)가 같은 작업 목록을 쓴다. '
      '실행 이력 `SYS_BATCH_RUN`이 이 행을 FK로 가리키므로 오타 난 작업 코드로는 실행을 남길 수 없다. 앱 배치의 동시 실행 방지 잠금도 이 행의 잠금 컬럼이 맡아 '
      '선행 11의 "잠금 테이블"을 대신한다 (BT-3 A). 작업 행 추가·이름은 Flyway 시드, 운영 컬럼만 관리자 화면에서 고친다 (BT-12 A). '
      '예: 결제 만료 `ORD_PAYMENT_EXPIRY`(주문, 앱 배치, 5분마다), 파티션 관리 `PARTITION_MAINTENANCE`(배치, DB 이벤트, 매월 1일).',
 basis='선행 11-1 C, 11-2 A, 11, 8, BT-2 A, BT-3 A, BT-9 A~BT-12 A, BT-14 A~BT-17 A, BT-23 A',
 pk='대리 PK `BATCH_JOB_ID` `AUTO_INCREMENT` (BT-20 A). 업무 키는 작업 코드 `JOB_CD` UK',
 delete='논리 삭제 (마스터, 선행 4). 실행 이력이 남아 있는 작업은 사용 중지만 한다. 작업 코드는 재사용 금지라 행을 지우기 전에 `SYS_RETIRED_KEY`로 옮긴다 (BT-9 A)',
 part='없음', keep='논리 삭제 뒤 1년 (선행 4). 실행 이력이 남아 있으면 지우지 않는다', ldel=True,
 cols=[
 ('식별', [
  ('BATCH_JOB_ID', '배치 작업 ID', 'Batch Job Unique Identifier', ID, 'N', '', 'PK', ''),
  ('JOB_CD', '배치 작업 코드', 'Batch Job Code', 'VARCHAR(50)', 'N', '', 'UK, CK (형식)',
   '영문 대문자로 시작하고 영문 대문자·숫자·밑줄 3~50자 (CK `REGEXP_LIKE(JOB_CD, \'^[A-Z][A-Z0-9_]{2,49}$\', \'c\')`, BT-9 A). '
   '배치가 쓴 행의 행위자 `CREATED_BY`·`UPDATED_BY`에 넣는 값이다 (`BATCH` + 이 코드, 선행 8, BT-22 A). 앱 설정·이벤트 정의·로그가 같은 값을 쓴다. 재사용 금지. 예: `ORD_PAYMENT_EXPIRY`.'),
  ('JOB_NM', '배치 작업명', 'Batch Job Name', 'VARCHAR(67)', 'N', '', '',
   '관리자 화면에 보이는 한글 이름. 예: 결제 기한 경과 주문 만료.'),
  ('JOB_DESC', '배치 작업 설명', 'Batch Job Description', 'VARCHAR(334)', 'Y', '', '',
   '무엇을 처리하는지와 근거 결정. 예: 결제 기한이 지난 결제 대기 주문을 만료하고 재고 확보를 해제한다 (주문 OC-194 A).'),
  cd('OWNER_DOMAIN_CD', '소유 도메인 코드', 'Batch Job Owner Domain Prefix Code', n=10,
     desc='작업이 처리하는 업무의 도메인. 값 목록은 공통코드 그룹 `OWNER_DOMAIN`(공통코드 `SYS_CODE_GROUP.OWNER_DOMAIN_CD`)을 재사용한다 (BT-9 A). 값 목록 CK를 함께 고친다. 화면에서 "주문 작업만 보기"에 쓴다.'),
  cd('EXECUTION_MEANS_CD', '배치 실행 수단 코드', 'Batch Execution Means Code',
     desc='DB 이벤트(MySQL Event Scheduler + 저장 프로시저) 또는 애플리케이션 배치 (선행 11-1 C, MY-12 A, BT-9 A). 잠금 방식이 다르다: 앱 배치는 이 행의 잠금 컬럼(BT-3 A), 이벤트는 `GET_LOCK`(BT-4 A).'),
 ]),
 ('운영 (사용·한도·담당)', [
  yn('USE_YN', '사용 여부', 'Batch Job Use Yes or No', 'Y',
     'N이면 정기 실행이 시작하자마자 건너뜀 `SKIPPED` 실행 행만 남기고 끝난다 (BT-10 A, BT-5 A). 예: 택배사 API 장애 동안 배송 추적 대사만 멈춤. 관리자 화면에서 고친다.'),
  ('USE_STATUS_CHANGED_AT', '사용 상태 변경 일시', 'Batch Job Use Status Changed At', TS, 'Y', '', '',
   '사용 여부가 실제로 바뀐 시각 (BT-10 A). 시드 행은 NULL.'),
  ('STOP_REASON_CN', '사용 중지 사유', 'Batch Job Stop Reason Content', 'VARCHAR(500)', 'Y', '', 'CK (테이블 수준)',
   '`USE_YN = N`이면 필수, Y면 NULL (CHECK, BT-10 A). 예: 택배사 API 점검 12-05 09:00~18:00.'),
  ('EXECUTION_LIMIT_MINUTE_CNT', '실행 제한 시간(분)', 'Execution Limit Minute Count', 'INT', 'N', '', 'CK (1 이상)',
   '시작 뒤 이 시간이 지나도 끝나지 않으면 감시가 담당자에게 알린다 (BT-10 A, BT-16 A). 작업마다 걸리는 시간이 달라 작업 행에 둔다. 예: 결제 만료 10분, 재고 대사 60분.'),
  ('NO_PROGRESS_LIMIT_MINUTE_CNT', '진행 정체 제한 시간(분)', 'No Progress Limit Minute Count', 'INT', 'N', '', 'CK (1 이상)',
   '실행 중인데 마지막 진행 일시 뒤 이 시간이 지나면 죽은 실행으로 본다 (BT-10 A, BT-17 A). 앱 배치의 잠금 만료 일시도 진행을 갱신할 때 지금 + 이 시간으로 늘린다 (BT-3 A).'),
  fk('RESPONSIBLE_ADMIN_USER_ID', '배치 담당 관리자 ID', 'Batch Responsible Administrator Identifier', 'SYS_ADMIN_USER', 'Y',
     desc='실패·감시 알림을 받는 관리자 (BT-10 A, BT-16 A). NULL이면 배치 운영 역할을 가진 관리자 전체에 알린다. FK 제약은 관리자 테이블을 만든 뒤 별도 Flyway 파일에서 건다 (구현결정 IM-8 A).'),
 ]),
 ('실행 기준', [
  ('SCHEDULE_DESC', '실행 주기 설명', 'Execution Schedule Description', 'VARCHAR(67)', 'N', '', '',
   '표시용. 일정의 원천은 애플리케이션 설정과 이벤트 정의이고 DB 값으로 실행하지 않는다 (BT-11 A). 예: 매일 02:00, 5분마다.'),
  ('EXPECTED_INTERVAL_MINUTE_CNT', '예상 실행 간격(분)', 'Expected Execution Interval Minute Count', 'INT', 'N', '', 'CK (1 이상)',
   '빠진 실행 감시용 (BT-11 A, BT-16 A): 마지막 시작 일시 + 이 간격 + 감시 여유(정책값) < 지금이면 알린다. 예: 매일 1,440, 5분마다 5, 매월 44,640(31일).'),
  yn('ONCE_PER_BASE_DATE_YN', '기준 일자당 한 번만 실행 여부', 'Once per Base Date Yes or No', 'N',
     'Y이면 같은 기준 일자로 실행 중·성공·일부 실패 행이 하나만 있을 수 있다 (실행 이력 함수 UK, BT-14 A). 실행 행에 사본을 둔다. 예: 재고 일 스냅샷, 월 마감, 개인정보 파기.'),
  ('AUTO_RETRY_CNT', '자동 재시도 횟수', 'Automatic Retry Count', 'INT', 'N', '0', 'CK (0~10)',
   '실패하면 사람 없이 다시 돌리는 횟수 (BT-15 A). 이벤트 작업과 짧은 주기 작업은 0. 예: PG 대사 3.'),
  ('AUTO_RETRY_INTERVAL_MINUTE_CNT', '자동 재시도 간격 (분)', 'Automatic Retry Interval Minute Count', 'INT', 'Y', '', 'CK (테이블 수준)',
   '재시도 횟수가 1 이상이면 필수(1 이상), 0이면 NULL (CHECK, BT-15 A). 예: 10.'),
  ('RUN_RETENTION_MONTH_CNT', '실행 이력 보관 개월 수', 'Run History Retention Month Count', 'INT', 'Y', '', 'CK (1 이상)',
   'NULL이면 정책값 `DEFAULT_RUN_RETENTION_PERIOD`(12개월) (BT-23 A). 개인정보 파기 작업(`PII_PURGE_YN = Y`)은 이 값 대신 정책값 `PII_PURGE_RUN_RETENTION_PERIOD`(36개월)를 쓰고 시드에서 비운다 (BT-26 A). '
   '월 정리 작업이 시작 일시 + 이 기간이 지난 실행 행을 지운다.'),
  yn('PII_PURGE_YN', '개인정보 파기 작업 여부', 'Personal Information Purge Job Yes or No', 'N',
     '개인정보를 지우거나 NULL로 만드는 작업이면 Y (BT-25 A, 개인정보 보호법 21조). 실행 이력 보관 기간(정책값 36개월, BT-26 A), 실패 즉시 알림(BT-27 A), 백업 복원 뒤 다시 파기(BT-28 A)가 이 값을 따른다. '
     '시드 Y 13개(2026-12-13 BT-67 A 기준): 회원 개인정보 파기, 회원 탈퇴 확정, 주문 요청 IP 지움, 주문 10년 삭제, 결제 만료 주문 삭제, 주문·결제·출고 개인정보 파기, 비주문 출고 정리, 출고 없이 취소된 출고 요청 삭제, 관리자 세션·부여 행 정리, 퇴사 관리자 연락처 파기, 알림 발송 정리, 시스템 보관 기한 정리(분리 보관 포함, BT-32 A), 월 파티션 제거(로그·이력).'),
 ]),
 ('동시 실행 잠금 (앱 배치)', [
  ('LOCK_EXPIRES_AT', '배치 잠금 만료 일시', 'Batch Lock Expires At', TS, 'Y', '', 'CK (테이블 수준)',
   '앱 배치가 시작할 때 `UPDATE … WHERE JOB_CD = ? AND (LOCK_EXPIRES_AT IS NULL OR LOCK_EXPIRES_AT < NOW(6))`로 잡는다(1행이면 시작, BT-3 A). '
   '진행을 갱신할 때 지금 + 진행 없음 한도로 늘리고, 끝나면 잠금 컬럼 3개를 함께 비운다. 이벤트 작업은 쓰지 않는다(`GET_LOCK`, BT-4 A). 세 잠금 컬럼은 함께 NULL / NOT NULL (CHECK).'),
  ('LOCK_OWNER_INSTANCE_NM', '배치 잠금 보유 인스턴스명', 'Batch Lock Owner Instance Name', 'VARCHAR(100)', 'Y', '', '',
   '잠금을 잡은 애플리케이션 서버 인스턴스 이름. 예: `app-batch-1`.'),
  ('CURRENT_BATCH_RUN_ID', '현재 배치 실행 ID', 'Current Batch Run Identifier', ID, 'Y', '', '값 참조 (FK 없음)',
   '잠금을 잡은 실행. 다음 실행이 만료된 잠금을 잡을 때 이 실행이 아직 실행 중이면 중단 `ABORTED`로 바꾼 뒤 시작한다 (BT-17 A). '
   '실행 이력과 서로 가리키는 순환 FK를 피하려고 값으로만 둔다 (실행 행은 작업 행 뒤에 만들어짐).'),
 ]),
 ('감시 알림', [
  ('LAST_ALERTED_AT', '마지막 감시 알림 일시', 'Last Monitor Alerted At', TS, 'Y', '', 'CK (테이블 수준)',
   '감시 작업 `BATCH_MONITOR`가 이 작업 문제로 알림(NTF)을 넘긴 마지막 시각 (BT-16 A). 같은 사유를 다시 알리는 간격은 정책값. 알림 사유와 함께 NULL / NOT NULL (CHECK).'),
  cd('LAST_ALERT_REASON_CD', '마지막 감시 알림 사유 코드', 'Last Monitor Alert Reason Code', 'Y',
     '멈춘 실행, 빠진 실행, 연속 실패 (BT-16 A). 감시 결과 테이블은 두지 않는다(감시 이력은 알림 발송 이력).', n=30),
 ]),
 ],
 idx=['UK `UK_SYS_BATCH_JOB_JOB_CD` (`JOB_CD`) (재사용 금지, BT-9 A)',
      'IX `IX_SYS_BATCH_JOB_RESPONSIBLE_ADMIN_USER_ID` (`RESPONSIBLE_ADMIN_USER_ID`, FK)',
      'IX `IX_SYS_BATCH_JOB_OWNER_DOMAIN_CD` (`OWNER_DOMAIN_CD`) (도메인별 작업 목록 화면)'],
 check=['`USE_YN = \'N\'`이면 `STOP_REASON_CN IS NOT NULL`, `USE_YN = \'Y\'`이면 `STOP_REASON_CN IS NULL` (BT-10 A)',
        '`AUTO_RETRY_CNT = 0`이면 `AUTO_RETRY_INTERVAL_MINUTE_CNT IS NULL`, 1 이상이면 `AUTO_RETRY_INTERVAL_MINUTE_CNT IS NOT NULL AND AUTO_RETRY_INTERVAL_MINUTE_CNT >= 1` (BT-15 A, NULL이면 막음)',
        '잠금 3개(`LOCK_EXPIRES_AT`, `LOCK_OWNER_INSTANCE_NM`, `CURRENT_BATCH_RUN_ID`)는 모두 NULL이거나 모두 NOT NULL (BT-3 A)',
        '`EXECUTION_MEANS_CD = \'DB_EVENT\'`이면 잠금 3개가 NULL (이벤트는 `GET_LOCK`, BT-4 A)',
        '`LAST_ALERTED_AT`과 `LAST_ALERT_REASON_CD`는 함께 NULL / NOT NULL (BT-16 A)'])

# =========================================================== 2. 배치 실행 이력
table(t='SYS_BATCH_RUN', ko='배치 실행 이력', en='Batch Run',
 desc='배치가 한 번 돌 때마다 1행 (BT-1 A). 애플리케이션 배치와 DB 이벤트가 같은 테이블에 남긴다 (선행 11-2 A). 처리 건별 행·청크 행은 두지 않고 건수와 실패 건 키(최대 정책값 100개)만 둔다. '
      '재처리는 업무 테이블의 조건부 UPDATE가 같은 결과를 내므로 같은 작업을 다시 돌린다. 재실행은 새 행이고 원래 실행을 같은 작업 안에서 가리킨다 (BT-13 A). '
      '다른 도메인(주문·배송 상태 이력 `BATCH_RUN_ID`, 재고 대사 실행, 회원 위시리스트 예측)은 이 PK를 FK 없이 값으로 가리킨다 (BT-21 A). '
      '예: 결제 만료 실행 812 — 12-05 02:00 정기 시작, 대상 120, 성공 118, 실패 2, 일부 실패.',
 basis='선행 11-2 A, MY-7 A, MY-12 A, BT-1 A, BT-5 A~BT-8 A, BT-13 A~BT-15 A, BT-17 A~BT-23 A',
 pk='대리 PK `BATCH_RUN_ID` `AUTO_INCREMENT` (BT-20 A). 다른 도메인 값 참조 이름과 같다(`BATCH_RUN_ID`, 회원 `PREDICTION_BATCH_RUN_ID`). 재고 `BATCH_EXECUTION_ID`는 재고를 다시 열 때 맞춘다',
 delete='월 정리 작업 `BATCH_RUN_PURGE`가 시작 일시 + 작업의 보관 개월(파기 작업은 정책값 36개월, 그 밖에 NULL이면 정책값 12개월, BT-26 A)이 지난 행을 나눠서 DELETE한다. 지울 행을 원래 실행으로 가리키는 재실행 행도 함께 지운다(같은 작업이라 보관 기간이 같음, BT-23 A)',
 part='없음 (재실행 자기 FK를 받으므로 파티션을 둘 수 없음, MY-7 A, BT-23 A). 하루 약 1,500행, 1년 약 55만 행',
 keep='시작 일시 + 작업의 보관 개월 (기본 12개월, 개인정보 파기 작업은 정책값 36개월, BT-26 A)',
 cols=[
 ('식별', [
  ('BATCH_RUN_ID', '배치 실행 ID', 'Batch Run Unique Identifier', ID, 'N', '', 'PK',
   '다른 도메인이 값으로 가리킨다 (BT-21 A). 매일 검증은 보관 기간 안의 실행만 "가리킨 실행이 있는지" 대조한다.'),
  fk('BATCH_JOB_ID', '배치 작업 ID', 'Batch Job Identifier', 'SYS_BATCH_JOB', desc='어느 작업의 실행인지. 작업 행이 없으면 실행을 시작할 수 없다 (BT-2 A).'),
 ]),
 ('상태', [
  cd('BATCH_RUN_STATUS_CD', '배치 실행 상태 코드', 'Batch Run Status Code',
     desc='실행 중, 성공, 일부 실패, 실패, 중단, 건너뜀 (BT-5 A). 상태 전이는 UPDATE 조건에 이전 상태(`RUNNING`)를 넣어 막는다(0행이면 거절). 끝난 행은 다시 바꾸지 않는다(재처리는 재실행 새 행).'),
  ('STARTED_AT', '실행 시작 일시', 'Batch Run Started At', TS, 'N', NOW, '',
   '시작 행 INSERT 시각. 실행 기록은 업무 트랜잭션 밖에서 먼저 커밋한다 (BT-18 A). 보관 기간 계산의 기준.'),
  ('ENDED_AT', '실행 종료 일시', 'Batch Run Ended At', TS, 'Y', '', 'CK (테이블 수준)',
   '실행 중이면 NULL, 나머지 상태면 NOT NULL (CHECK, BT-5 A). 건너뜀 행은 시작과 같은 시각.'),
  ('LAST_PROGRESS_AT', '마지막 진행 일시', 'Batch Last Progress At', TS, 'N', NOW, '',
   '앱 배치는 묶음(청크)마다, 이벤트는 공통 프로시저 `SYS_BATCH_RUN_PROGRESS`가 갱신한다 (BT-8 A, BT-18 A). 실행 중인데 이 값 + 진행 없음 한도 < 지금이면 죽은 실행이다 (BT-17 A).'),
 ]),
 ('실행 계기', [
  cd('EXECUTION_TRIGGER_CD', '배치 실행 계기 코드', 'Batch Execution Trigger Code',
     desc='정기, 수동, 재실행 (BT-7 A). 자동 재시도도 재실행이다 (BT-15 A).'),
  fk('EXECUTED_BY_ADMIN_USER_ID', '배치 실행 관리자 ID', 'Batch Executed By Administrator Identifier', 'SYS_ADMIN_USER', 'Y',
     extra='CK (테이블 수준)', desc='수동이면 필수, 정기면 NULL, 재실행은 운영자 재실행이면 값·자동 재시도면 NULL (CHECK, BT-7 A를 BT-15 A가 고침). FK 제약은 관리자 테이블 뒤 별도 Flyway 파일 (IM-8 A).'),
  ('RERUN_OF_BATCH_RUN_ID', '원본 배치 실행 ID', 'Rerun of Batch Run Identifier', ID, 'Y', '', '복합 FK → 같은 테이블 UK (`BATCH_RUN_ID`, `BATCH_JOB_ID`), CK (테이블 수준)',
   '재실행이 메우는 원래 실행 (BT-13 A). 복합 자기 FK (`RERUN_OF_BATCH_RUN_ID`, `BATCH_JOB_ID`) → UK (`BATCH_RUN_ID`, `BATCH_JOB_ID`)라 다른 작업의 실행을 가리킬 수 없다. '
   '계기가 재실행이면 NOT NULL, 아니면 NULL (CHECK). 자기 자신을 가리키지 않는 것은 애플리케이션 검사 + 매일 검증(자기 `AUTO_INCREMENT` 컬럼은 CHECK에 못 씀). 원래 행은 고치지 않는다.'),
  ('ATTEMPT_SN', '실행 시도 차수', 'Batch Run Attempt Sequence Number', 'INT', 'N', '1', 'CK (테이블 수준)',
   '첫 실행 1, 재실행은 원래 실행의 차수 + 1 (BT-15 A). 원래 실행이 없으면 1, 있으면 2 이상 (CHECK). 자동 재시도는 작업의 재시도 횟수 + 1까지.'),
  ('BASE_DT', '배치 처리 기준 일자', 'Batch Processing Base Date', 'DATE', 'Y', '', '',
   '날짜 단위 작업만 채운다 (BT-7 A). 예: 재고 일 스냅샷 2026-12-04, 월 작업은 그 달 1일. 하루 한 번 UK(BT-14 A)의 키.'),
  ('PARAMETER_JSON', '배치 실행 파라미터', 'Batch Run Parameter JSON', 'JSON', 'Y', '', '',
   '창고·범위 등 실행 조건 (BT-7 A). 예: `{"warehouse":"ICH01"}`. 개인정보를 넣지 않는다.'),
  yn('ONCE_PER_BASE_DATE_YN', '기준 일자당 한 번만 실행 여부 사본', 'Once per Base Date Yes or No Copy', 'N',
     '시작할 때 작업 행 값을 복사한다 (BT-14 A). 함수 UK가 다른 테이블 값을 쓸 수 없어 사본을 둔다. 작업 행 값이 나중에 바뀌어도 고치지 않는다.'),
 ]),
 ('처리 결과', [
  cnt('TARGET_CNT', '처리 대상 건수', 'Target Count', '처리하려고 읽은 대상 수 (BT-6 A). 예: 120.'),
  cnt('SUCCESS_CNT', '처리 성공 건수', 'Success Count', '예: 118.'),
  cnt('FAILURE_CNT', '처리 실패 건수', 'Failure Count', '일부 실패면 1 이상 (CHECK, BT-5 A). 예: 2.'),
  cnt('SKIP_CNT', '처리 건너뜀 건수', 'Skip Count', '이미 처리됐거나 조건부 UPDATE가 0행인 대상. 끝난 실행은 성공 + 실패 + 건너뜀 ≤ 대상 (CHECK, BT-6 A).'),
  ('ERROR_SUMMARY_CN', '오류 요약', 'Batch Error Summary Content', 'VARCHAR(1000)', 'Y', '', '',
   '사람이 읽을 요약 (BT-6 A). 이벤트는 `GET DIAGNOSTICS`로 받은 오류 번호·문구 (BT-18 A). 오류 문구 속 데이터 값(따옴표 안)은 `?`로 바꿔 오류 번호, 제약·테이블 이름만 남긴다. 공통 프로시저 `SYS_BATCH_RUN_END`와 애플리케이션 배치 공통 코드가 지우고, 값은 애플리케이션 로그에만 둔다 (BT-29 A). 예: `1062 Duplicate entry \'?\' for key \'UK_…\'`. 죽은 실행 정리는 "진행 없음 한도 초과" (BT-17 A). 스택은 애플리케이션 로그에만 둔다. 예: 잠금 대기 시간 초과 2건.'),
  ('FAILED_ITEM_JSON', '실패 건 목록', 'Failed Item JSON', 'JSON', 'Y', '', '',
   '실패한 대상의 키와 오류 코드, 최대 정책값 `FAILED_ITEM_MAX_COUNT`(100)개 (BT-6 A). 예: `[{"key":"ORDER:5531","error":"LOCK_WAIT_TIMEOUT"}]`. '
   '파티션 관리의 실패 테이블은 `TABLE:MBR_EXTERNAL_IDENTITY_LOG` 형식 (BT-19 A). 개인정보를 넣지 않는다(키는 ID).'),
  ('RESULT_SUMMARY_JSON', '배치 결과 요약', 'Batch Result Summary JSON', 'JSON', 'Y', '', '',
   '작업별 추가 숫자 (BT-6 A). 예: 매일 검증 `{"checked":54000,"mismatch":3}`, 파티션 관리 테이블별 더한·지운 파티션과 지운 행 수 추정 (BT-19 A).'),
 ]),
 ('실행 환경', [
  ('EXECUTION_SERVER_NM', '배치 실행 서버명', 'Batch Execution Server Name', 'VARCHAR(100)', 'N', '', '',
   '앱 배치는 인스턴스 이름, 이벤트는 `DB_EVENT` (BT-8 A). 예: `app-batch-1`.'),
  ('APPLICATION_VER', '애플리케이션 버전', 'Application Version', 'VARCHAR(50)', 'Y', '', '',
   '앱 배치의 배포 버전 (BT-8 A). 이벤트는 NULL. 배포 뒤 생긴 실패를 추적한다. 예: `2026.12.05-1`.'),
  ('LOG_TRACE_KEY_VAL', '로그 추적 키', 'Log Trace Key Value', 'VARCHAR(100)', 'Y', '', '',
   '애플리케이션 로그에서 이 실행의 상세(스택)를 찾는 추적 값 (BT-6 A, BT-8 A). 이벤트는 NULL.'),
 ]),
 ],
 idx=['UK `UK_SYS_BATCH_RUN_BATCH_RUN_ID_BATCH_JOB_ID` (`BATCH_RUN_ID`, `BATCH_JOB_ID`) (재실행 복합 자기 FK 대상, BT-13 A)',
      'FK `FK_SYS_BATCH_RUN_RERUN_OF_BATCH_RUN_ID` (`RERUN_OF_BATCH_RUN_ID`, `BATCH_JOB_ID`) → `SYS_BATCH_RUN` (`BATCH_RUN_ID`, `BATCH_JOB_ID`) (복합 자기 FK, 같은 작업만, BT-13 A)',
      'IX `IX_SYS_BATCH_RUN_RERUN_OF_BATCH_RUN_ID` (`RERUN_OF_BATCH_RUN_ID`, `BATCH_JOB_ID`) (FK)',
      'UK `UK_SYS_BATCH_RUN_ONCE_PER_BASE_DT` ((CASE WHEN `BATCH_RUN_STATUS_CD` IN (\'RUNNING\', \'SUCCEEDED\', \'PARTIALLY_FAILED\') AND `BASE_DT` IS NOT NULL '
      'AND `ONCE_PER_BASE_DATE_YN` = \'Y\' AND `EXECUTION_TRIGGER_CD` <> \'RERUN\' THEN `BATCH_JOB_ID` END), `BASE_DT`) (함수 UK, 기준 일자당 한 번만, 재실행은 앱 검사, BT-14 A)',
      'IX `IX_SYS_BATCH_RUN_BATCH_JOB_ID_STARTED_AT` (`BATCH_JOB_ID`, `STARTED_AT`) (FK, 작업별 최근 실행·빠진 실행·연속 실패 감시, BT-16 A)',
      'IX `IX_SYS_BATCH_RUN_STATUS_LAST_PROGRESS_AT` (`BATCH_RUN_STATUS_CD`, `LAST_PROGRESS_AT`) (멈춘 실행 감시, BT-16 A·BT-17 A)',
      'IX `IX_SYS_BATCH_RUN_STARTED_AT` (`STARTED_AT`) (보관 기간 정리, BT-23 A)',
      'IX `IX_SYS_BATCH_RUN_EXECUTED_BY_ADMIN_USER_ID` (`EXECUTED_BY_ADMIN_USER_ID`, FK)'],
 check=['`BATCH_RUN_STATUS_CD = \'RUNNING\'`이면 `ENDED_AT IS NULL`, 그 밖의 상태면 `ENDED_AT IS NOT NULL` (BT-5 A)',
        '`BATCH_RUN_STATUS_CD = \'PARTIALLY_FAILED\'`이면 `FAILURE_CNT >= 1` (BT-5 A)',
        '`BATCH_RUN_STATUS_CD <> \'RUNNING\'`이면 `SUCCESS_CNT + FAILURE_CNT + SKIP_CNT <= TARGET_CNT` (끝난 실행만, 실행 중 갱신을 막지 않음, BT-6 A)',
        '`EXECUTION_TRIGGER_CD = \'RERUN\'`이면 `RERUN_OF_BATCH_RUN_ID IS NOT NULL`, 그 밖의 계기면 `RERUN_OF_BATCH_RUN_ID IS NULL` (BT-13 A)',
        '`EXECUTION_TRIGGER_CD = \'MANUAL\'`이면 `EXECUTED_BY_ADMIN_USER_ID IS NOT NULL`, `\'SCHEDULED\'`이면 `EXECUTED_BY_ADMIN_USER_ID IS NULL`, `\'RERUN\'`은 둘 다 (BT-7 A, BT-15 A)',
        '`RERUN_OF_BATCH_RUN_ID IS NULL`이면 `ATTEMPT_SN = 1`, NOT NULL이면 `ATTEMPT_SN >= 2` (BT-15 A)'])

TABLE_GROUPS = [
 ('배치 작업', ['SYS_BATCH_JOB']),
 ('배치 실행', ['SYS_BATCH_RUN']),
]

def vals(*v): return [(a, b, c, d, i) for i, (a, b, c, d) in enumerate(v, 1)]

# 공통코드 그룹 OWNER_DOMAIN 재사용 (BT-9 A): 값은 공통코드 단일 출처에서 읽는다.
def _load_common():
    p = os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'common', 'data.py')
    spec = importlib.util.spec_from_file_location('common_data_for_bat', p)
    m = importlib.util.module_from_spec(spec); spec.loader.exec_module(m); return m
_CMM = _load_common()

CODES = {
 'OWNER_DOMAIN_CD': list(_CMM.CODES['OWNER_DOMAIN_CD']),
 'EXECUTION_MEANS_CD': vals(
   ('DB_EVENT', 'DB 이벤트', 'Database Event', 'MySQL Event Scheduler + 저장 프로시저. DB만 쓰는 파기·정리·파티션·집계 (선행 11-1 C, MY-12 A). 잠금은 `GET_LOCK`'),
   ('APPLICATION', '애플리케이션 배치', 'Application Batch', '복호화·외부 연동·여러 테이블 업무 로직. 잠금은 작업 행 조건부 UPDATE (BT-3 A)')),
 'LAST_ALERT_REASON_CD': vals(
   ('STALLED_RUN', '멈춘 실행', 'Stalled Run', '실행 중인데 마지막 진행 + 진행 없음 한도 < 지금, 또는 시작 + 실행 한도 < 지금 (BT-16 A)'),
   ('MISSED_RUN', '빠진 실행', 'Missed Run', '마지막 시작 + 기대 간격 + 감시 여유 < 지금. 건너뜀 행도 시작으로 본다 (BT-16 A)'),
   ('CONSECUTIVE_FAILURE', '연속 실패', 'Consecutive Failure', '최근 실행이 정책값 횟수만큼 연속 실패·중단 (재시도까지 모두 실패, BT-15 A·BT-16 A)')),
 'BATCH_RUN_STATUS_CD': vals(
   ('RUNNING', '실행 중', 'Running', '시작 행. 종료 일시 NULL (BT-5 A)'),
   ('SUCCEEDED', '성공', 'Succeeded', '실패 0건으로 끝남'),
   ('PARTIALLY_FAILED', '일부 실패', 'Partially Failed', '끝났고 실패 1건 이상 (CHECK). 파티션 관리에서 한 테이블만 실패한 경우도 (BT-19 A)'),
   ('FAILED', '실패', 'Failed', '오류로 멈춤. 이벤트는 오류 핸들러가 업무 변경을 되돌린 뒤 기록 (BT-18 A)'),
   ('ABORTED', '중단', 'Aborted', '죽은 실행 정리(다음 실행·감시) 또는 운영자 중지 (BT-17 A)'),
   ('SKIPPED', '건너뜀', 'Skipped', '작업 사용 중지(`USE_YN = N`)이거나 이벤트가 `GET_LOCK`을 못 잡음. 빠진 실행과 구분한다 (BT-4 A, BT-5 A)')),
 'EXECUTION_TRIGGER_CD': vals(
   ('SCHEDULED', '정기', 'Scheduled', '앱 스케줄러·이벤트 일정으로 시작. 실행 관리자 NULL'),
   ('MANUAL', '수동', 'Manual', '운영자가 관리자 화면에서 시작. 실행 관리자 필수 (BT-7 A)'),
   ('RERUN', '재실행', 'Rerun', '실패·중단·일부 실패 실행을 다시 돌림. 원래 실행 필수, 자동 재시도면 관리자 NULL (BT-13 A, BT-15 A)')),
}
CODE_PHASE = {}

# 배치 정책값 (공통코드 정책 그룹 `BATCH_POLICY`, CM-15 A·CM-17 A 형식: ATTR1 값, ATTR2 단위). 값을 정하지 않은 것은 빈 값 (CM-26 A).
# (코드, 한글, 영문, 값, 단위, 근거, 설명)
POLICY = [
 ('FAILED_ITEM_MAX_COUNT', '실패 건 목록 최대 개수', 'Failed Item Max Count', '100', 'COUNT', 'BT-6 A', '실행 행 실패 건 JSON에 담는 최대 개수. 넘는 건은 애플리케이션 로그'),
 ('CONSECUTIVE_FAILURE_ALERT_COUNT', '연속 실패 알림 기준 횟수', 'Consecutive Failure Alert Count', '3', 'COUNT', 'BT-16 A', '이 횟수만큼 연속 실패하면 알림. 값은 구현 IM-253 A 설정값 (CM-40 A, CM-51 A로 확정)'),
 ('MISSED_RUN_MARGIN', '빠진 실행 감시 여유 시간', 'Missed Run Margin', '10', 'MINUTE', 'BT-16 A', '마지막 시작 + 기대 간격 + 이 시간 < 지금이면 빠진 실행. 값은 구현 IM-253 A 설정값 (CM-40 A, CM-51 A로 확정)'),
 ('ALERT_REPEAT_INTERVAL', '같은 사유 재알림 간격', 'Alert Repeat Interval', '60', 'MINUTE', 'BT-16 A', '작업 행의 마지막 알림 일시 + 이 시간 안에는 같은 사유로 다시 알리지 않음. 값은 구현 IM-253 A 설정값 (CM-40 A, CM-51 A로 확정)'),
 ('DEFAULT_RUN_RETENTION_PERIOD', '실행 이력 기본 보관 기간', 'Default Run Retention Period', '12', 'MONTH', 'BT-23 A', '작업 행 보관 개월 수가 NULL이면 이 값'),
 ('PII_PURGE_RUN_RETENTION_PERIOD', '개인정보 파기 작업 실행 이력 보관 기간', 'Personal Information Purge Run Retention Period', '36', 'MONTH', 'BT-26 A, 안전성 확보조치 기준 4조 4항', '`PII_PURGE_YN = Y` 작업의 실행 이력 보관 기간. 파기 기록(표준 개인정보 보호지침 10조 3항, 기간 규정 없음)이고 연 1회 이행 점검 증빙 기준 (2026-12-06 법률 검토)'),
 ('PII_PURGE_REVIEW_CYCLE', '파기 결과 확인 주기', 'Personal Information Purge Review Cycle', '1', 'MONTH', 'BT-31 A, 표준 개인정보 보호지침 10조 4항', '개인정보 보호책임자가 파기 작업 실행 이력을 확인하는 간격. 확인 완료는 관리자 작업 로그 작업 유형 `PII_PURGE_REVIEW`'),
]
import os as _pro, sys as _prs; _prs.path.insert(0, _pro.path.join(_pro.path.dirname(_pro.path.abspath(__file__)), '..', 'util')); import policy_range as _PR  # 허용 범위 (공통코드 CM-56 A, 구현 IM-571 B)
POLICY = _PR.apply('BATCH_POLICY', POLICY, 6)

CONFIRMED_GROUPS = set()
CONFIRMED_TABLES = set()

CONFIRM = [
 ('테이블 이름', '2개 모두 후보 (`SYS_BATCH_JOB`, `SYS_BATCH_RUN`, BT-20 A). 다른 도메인은 실행 ID를 값으로만 가리켜 이름을 바꿔도 FK는 없다.', '테이블 2개'),
 ('파기 기록 보관 기간 [닫힘]', '2026-12-06 법률 검토로 닫음: 법정 보관 기간은 없고, 연 1회 내부 관리계획 이행 점검(안전성 확보조치 기준 4조 4항) 증빙 기준으로 정책값 `PII_PURGE_RUN_RETENTION_PERIOD` 36개월 (BT-25 A, BT-26 A).', '`PII_PURGE_YN`'),
 ('정책값 [닫힘]', '2026-12-13 닫음: 구현 설정값을 [예]로 적고(CM-40 A) 지금 값으로 확정했다(공통코드 CM-51 A). 연속 실패 3회, 빠진 실행 여유 10분, 재알림 60분.', '`BATCH_POLICY`'),
 ('1차 작업 목록 [닫힘]', '2026-12-13 닫음 (확인 목록 정리, 회원 C-292 경위): 지금 1차 작업 49개(코드·주기·기대 간격·한도)를 그대로 확정했다. 바꿀 때는 작업 행 UPDATE (BT-56 A). 같은 날 1차 테이블과 대조해 5개를 2차로, 2개를 지워 1차 42개 (BT-58~BT-65), 이어 파기 작업 2개를 더하고 재고 등급 월 산정을 2차로 내려 1차 43개 (BT-66~BT-68). 2026-12-17 재고 등급 기준 적용과 회원 수동 등급 만료 작업을 더해 45개 (BT-71, BT-75). 2026-12-18 재고·상품 보관 정리를 더해 47개 (BT-76, BT-77).', '`SYS_BATCH_JOB` 시드'),
 ('알림 넘김 [닫힘]', '2026-12-13 닫음 (확인 목록 정리, 회원 C-292 경위): 알림 종류 `SYS_BATCH_MONITOR_ALERT`와 알림 작업 4개로 반영됐다 (알림 NT-28 A, 구현 IM-252 A).', 'NTF 도메인'),
 ('공통 프로시저 [닫힘]', '2026-12-13 닫음 (확인 목록 정리, 회원 C-292 경위): 구현 `V14__sys_batch_events.sql`이 공통 프로시저 3개를 만들었다 (구현 IM-209 A, IM-210 A).', '구현 단계'),
]

PHASE = {t['t']: '1차' for t in T}
PHASE_COL = {}

# 1차 작업 목록 (BT-12 A, 정책명세 부록과 테스트 데이터 시드가 읽는다). 넘김 사항에서 모은 제안.
# 다른 도메인 테스트 데이터가 이미 행위자 값으로 쓰는 이름(INV_SNAPSHOT, INV_RECON, INV_GRADE, PAY_RECON, PAY_METRIC, MBR_GRADE_BATCH, MBR_WITHDRAWAL_BATCH, DLV_REQUEST(2026-12-13 BT-64 A로 지움), SYS_ADMIN_INACTIVE_LOCK)은 그대로 작업 코드로 쓴다 (BT-22 A).
# (작업 코드, 이름, 도메인, 실행 수단, 주기 설명, 기대 간격(분), 실행 한도(분), 진행 없음 한도(분), 한 번만, 재시도 횟수, 재시도 간격, 보관 개월, 근거)
# 개인정보 파기 작업(`PII_PURGE_YN = Y`, BT-25 A)은 아래 PII_PURGE_JOBS이고 보관 개월을 비운다(정책값 36개월, BT-26 A).
_D, _M = 'DB_EVENT', 'APPLICATION'
JOBS = [
 ('BATCH_MONITOR', '배치 감시', 'SYS', _M, '5분마다', 5, 3, 3, 'N', 0, None, None, 'BT-16 A'),
 ('BATCH_RUN_PURGE', '배치 실행 이력 정리', 'SYS', _D, '매월 1일 04:00', 44640, 30, 10, 'Y', 0, None, None, 'BT-23 A'),
 ('PARTITION_MAINTENANCE', '월 파티션 추가·제거', 'SYS', _D, '매월 1일 01:00', 44640, 60, 10, 'Y', 0, None, None, 'BT-19 A, 회원 C-237 A, 주문 OC-255 A, 재고 IC-404 A, 시스템 SY-8 A·SY-23 A(시스템 로그 4개, 검색어 로그는 3차), BT-34 A'),
 ('SYS_CODE_DAILY_CHECK', '공통코드 매일 검증', 'SYS', _M, '매일 05:00', 1440, 30, 10, 'Y', 0, None, None, '공통코드 CM-8 A, CM-12 A, CM-14 A'),
 ('MBR_GRADE_BATCH', '회원 등급 월 산정', 'MBR', _D, '매월 1일 03:00', 44640, 120, 10, 'Y', 0, None, None, '회원결정 14-1~14-4'),
 ('MBR_WITHDRAWAL_BATCH', '회원 탈퇴 확정', 'MBR', _M, '매일 03:00', 1440, 60, 10, 'Y', 0, None, None, '회원결정 28, C-189 B. 3차에 검색어 로그를 만들 때 회원 ID NULL 단계 추가 (시스템 SY-31 A, BT-35 A)'),
 ('MBR_PII_PURGE', '회원 개인정보 파기 (재가입 판별 해시, 탈퇴 확정 + 5년 동의 행)', 'MBR', _D, '매일 03:30', 1440, 60, 10, 'Y', 0, None, None, '선행 7, 11, 회원 C-89·C-93·C-96, 28-13 C, C-305 C'),
 ('PRD_PRICE_APPLY', '가격 행 반영·캐시 갱신', 'PRD', _M, '1분마다', 1, 5, 3, 'N', 0, None, None, '상품 PC-77 A, PC-285 A, PC-288 B, PC-290 A'),
 ('PRD_PRICE_APPROVAL_EXPIRY', '가격 결재 기한 경과 정리', 'PRD', _M, '10분마다', 10, 5, 3, 'N', 0, None, None, '상품 PC-63 A, PC-293 A'),
 ('PRD_DISPLAY_START', '상품 공개·판매 시작', 'PRD', _M, '1분마다', 1, 5, 3, 'N', 0, None, None, '상품 PC-300 A, PC-304 A, PC-305 A, PC-308 A, 판매 시작 전이 PC-45 A·PC-126 A·PC-139 A(구현 IM-715 A)'),
 ('PRD_DAILY_CHECK', '상품 매일 검증', 'PRD', _M, '매일 05:10', 1440, 60, 10, 'Y', 0, None, None, '상품 PC-118 A, PC-266 A, PC-297 A'),
 ('ORD_PAYMENT_EXPIRY', '결제 기한 경과 주문 만료', 'ORD', _M, '5분마다', 5, 10, 5, 'N', 0, None, None, '주문 OC-70 A, OC-194 A, OC-285 A'),
 ('ORD_AUTO_PURCHASE_CONFIRM', '자동 구매 확정', 'ORD', _M, '매일 02:00', 1440, 60, 10, 'Y', 0, None, None, '주문 OC-194 A, OC-301 A, OC-309 A'),
 ('ORD_GIFT_INPUT_EXPIRY', '선물 입력 기한 경과 처리', 'ORD', _M, '10분마다', 10, 10, 5, 'N', 0, None, None, '주문 OC-194 A'),
 ('ORD_SUPPLY_DEADLINE_MONITOR', '공급 기한 감시 (관리자 알림, 기한 당일 미출발 출고 요청의 배송 지연 안내)', 'ORD', _M, '매일 09:00', 1440, 30, 10, 'Y', 0, None, None, '주문 OC-247 A, OC-257 A, 배송 DC-232 B'),
 ('ORD_WRITTEN_NOTICE_RESEND', '서면 미교부 주문 다시 보내기', 'ORD', _M, '30분마다', 30, 10, 5, 'N', 0, None, None, '주문 OC-117 A, OC-118 A'),
 ('ORD_REQUEST_IP_PURGE', '주문·결제 요청 IP 지움 (주문 3개월, 결제 6개월)', 'ORD', _D, '매일 03:40', 1440, 30, 10, 'Y', 0, None, None, '주문 OC-92 C, OC-136 A, OC-210 A, OC-211 A, 결제 8-5 B, BT-70 A'),
 ('ORD_TEN_YEAR_PURGE', '주문 10년 삭제', 'ORD', _D, '매월 1일 04:30', 44640, 180, 10, 'Y', 0, None, None, '주문 10-10 C, OC-254 A. 2차에 클레임 단계: 주문 행보다 먼저 클레임 번호를 `SYS_RETIRED_KEY`(유형 `CLAIM_NO`)로 옮긴 뒤 상태 이력 → 클레임 상품 → 정산 상세 → 클레임 순으로 같은 트랜잭션에서 지움 (클레임 CL-3 A·CL-40 A, 시스템 SY-50 A, BT-41 A). 3차에 리뷰 단계: 주문 상품보다 먼저 리뷰 미디어·신고·도움돼요 → 리뷰와 그 리뷰의 상태 이력 (리뷰 PM-140 A, 시스템 SY-57 A, BT-48 A)'),
 ('ORD_DAILY_CHECK', '주문 매일 검증', 'ORD', _M, '매일 05:20', 1440, 60, 10, 'Y', 0, None, None, '주문 OC-131 A, OC-253 A, OC-316 A'),
 ('PAY_RECON', 'PG 대사', 'PAY', _M, '매일 04:00', 1440, 60, 10, 'Y', 3, 10, None, '결제 7-3 B'),
 ('PAY_CANCEL_INQUIRY', '결과 불명 취소 조회·재시도', 'PAY', _M, '1분마다', 1, 5, 3, 'N', 0, None, None, '결제 PYC-123 A, PYC-172 A'),
 ('PAY_METRIC', 'PG 호출 5분 집계', 'PAY', _D, '5분마다', 5, 3, 3, 'N', 0, None, None, '결제 7-6 B, MY-12 A'),
 ('PAY_WEBHOOK_INBOX_PURGE', '웹훅 수신함 1년 정리', 'PAY', _D, '매일 03:50', 1440, 30, 10, 'Y', 0, None, None, '결제 7-1 C, PYC-153 A'),
 ('PAY_DAILY_CHECK', '결제 매일 검증', 'PAY', _M, '매일 05:30', 1440, 60, 10, 'Y', 0, None, None, '결제 PYC-89 A, PYC-160 A'),
 ('DLV_CANCELED_REQUEST_PURGE', '출고 없이 취소된 출고 요청 5년 삭제', 'DLV', _D, '매일 04:10', 1440, 30, 10, 'Y', 0, None, None, '배송 DC-173 A'),
 ('DLV_DAILY_CHECK', '배송 매일 검증', 'DLV', _M, '매일 05:40', 1440, 60, 10, 'Y', 0, None, None, '배송 DC-88 A, DC-174 A, DC-177 A'),
 ('INV_SNAPSHOT', '재고 일 스냅샷', 'INV', _D, '매일 00:10', 1440, 30, 10, 'Y', 0, None, None, '재고 IC-24 A, IC-61 A'),
 ('INV_RECON', '재고 대사', 'INV', _M, '매일 01:00', 1440, 60, 10, 'Y', 2, 15, None, '재고 IC-50 A, IC-51 A, IC-337 A, IC-348 A'),
 ('INV_GRADE', '재고 등급 월 산정', 'INV', _M, '매월 1일 02:30', 44640, 60, 10, 'Y', 0, None, None, '재고 IC-458 A, IC-469 A'),
 ('INV_COMMITMENT_PURGE', '재고 확보 5년 삭제', 'INV', _D, '매일 04:20', 1440, 30, 10, 'Y', 0, None, None, '재고 IC-209 A, IC-403 A'),
 ('SYS_ADMIN_INACTIVE_LOCK', '관리자 장기 미사용 잠금', 'SYS', _M, '매일 03:00', 1440, 10, 5, 'Y', 0, None, None, '관리자 AD-6 A'),
 ('SYS_ADMIN_RETENTION_PURGE', '관리자 세션·부여 행·권한 이력 정리', 'SYS', _D, '매일 04:40', 1440, 10, 5, 'Y', 0, None, None, '관리자 AD-11 A, AD-14 A, AD-15 A, AD-20 A'),
 ('SYS_ADMIN_RETIRED_PII_PURGE', '퇴사 관리자 연락처 파기', 'SYS', _D, '매일 03:35', 1440, 10, 5, 'Y', 0, None, None, '관리자 AD-7 A'),
 ('SYS_NOTIFICATION_SEND', '알림 발송', 'SYS', _M, '10초마다', 1, 3, 2, 'N', 0, None, None, '알림 NT-2 A, NT-14 A, NT-20 A, NT-22 A, NT-28 A'),
 ('SYS_NOTIFICATION_RESULT_INQUIRY', '알림 결과 조회', 'SYS', _M, '5분마다', 5, 5, 3, 'N', 0, None, None, '알림 NT-18 A, NT-28 A'),
 ('SYS_NOTIFICATION_APPLY_RETRY', '알림 결과 업무 반영 다시 처리', 'SYS', _M, '10분마다', 10, 5, 3, 'N', 0, None, None, '알림 NT-19 A, NT-28 A'),
 ('SYS_NOTIFICATION_PURGE', '알림 발송 보관 기한 정리', 'SYS', _D, '매일 04:50', 1440, 60, 10, 'Y', 0, None, None, '알림 NT-23 A, NT-3 B, NT-28 A'),
 # 2026-12-06 시스템·알림 넘김 작업 (BT-32~BT-36). 기존 작업 ID(테스트 데이터 실행 행이 가리킴)를 지키려고 끝에 더한다.
 ('SYS_RETENTION_PURGE', '시스템 보관 기한 정리 (상태 이력, 인증번호, 분리 보관)', 'SYS', _D, '매일 04:55', 1440, 30, 10, 'Y', 0, None, None, '시스템 SY-3 A, SY-13 A, SY-19 A, BT-32 A'),
 ('SYS_DAILY_CHECK', '시스템 매일 검증 (값 참조 대상, 재사용 금지 값, 다운로드 건수)', 'SYS', _M, '매일 05:50', 1440, 60, 10, 'Y', 0, None, None, '시스템 SY-1 B, SY-10 A, SY-14 A, BT-33 A. 통계 단계(최근 n일 통계 행 = 원천 다시 계산, 등급별 수 합계 = 정상 회원 수, 오늘 조회식 = 프로시저 결과, 통계 ST-35 A)'),
 ('SYS_NOTIFICATION_DEADLINE_MONITOR', '알림 법정 기한 감시 (광고 수신 처리 결과 통지)', 'SYS', _M, '매일 09:10', 1440, 10, 5, 'Y', 0, None, None, '알림 NT-36 A, BT-36 A'),
 # 2차 작업 (BT-37 A): 차수는 JOB_PHASE. 테스트 데이터 시드·1차 작업 수는 1차 행만 센다
 ('CLM_AUTO_WITHDRAW', '클레임 기한 경과 자동 철회 (회수 기한, 추가 결제 대기 기한)', 'CLM', _M, '1시간마다', 60, 10, 5, 'N', 0, None, None, '클레임 CL-9 A, CL-16 A, CL-25 A, CL-37 A, BT-38 A'),
 ('CLM_DEADLINE_MONITOR', '클레임 기한 감시 (승인·회수·환급 기한)', 'CLM', _M, '매일 09:20', 1440, 10, 5, 'Y', 0, None, None, '클레임 CL-11 A, CL-23 A, 알림 NT-40 A, BT-39 A'),
 ('CLM_PII_PURGE', '클레임 개인정보 파기 (사유 상세·사진, 환불 계좌 마스킹 값·예금주)', 'CLM', _M, '매일 03:45', 1440, 30, 10, 'Y', 0, None, None, '클레임 CL-40 A, 회원 C-270 A, BT-40 A'),
 ('CLM_DAILY_CHECK', '클레임 매일 검증 (값 참조 대상, 보상 원인 사고의 존재와 주문 일치 등, 3차 문의 단계: 처리 시각 캐시·대상 소속·통지 누락)', 'CLM', _M, '매일 06:00', 1440, 60, 10, 'Y', 0, None, None, '클레임 CL-39 A, 고객센터 CL-96 A, 배송 DC-219 A, BT-37 A, 고객센터 CL-63 A·CL-83 A, BT-48 A, BT-51 A'),
 # 프로모션 작업 (BT-42 A, 2026-12-06, 모두 2차): 테스트 데이터 실행 행의 작업 ID를 지키려고 끝에 더한다
 ('PRM_COUPON_EXPIRE', '회원 쿠폰 만료 (사용 기간이 끝난 발급 쿠폰을 만료로)', 'PRM', _M, '매일 00:10', 1440, 30, 10, 'Y', 0, None, None, '프로모션 PM-5 A, PM-7 A, PM-8 A, BT-42 A'),
 ('PRM_COUPON_PACK_ISSUE', '쿠폰팩 발급', 'PRM', _M, '매일 00:30', 1440, 60, 10, 'Y', 0, None, None, '프로모션 PM-9 A, PM-11 B, PM-183 A, 등급 월 팩은 회원 등급 월 산정 뒤 그 달 1일분만, BT-42 A'),
 ('PRM_BUDGET_AGGREGATE', '할인 정책 예산 사용 금액 집계·초과 정책 사용 중지 (주기는 정책값 `BUDGET_AGGREGATION_INTERVAL`)', 'PRM', _M, '10분마다', 10, 5, 3, 'N', 0, None, None, '프로모션 PM-36 B, 알림 NT-42 A, BT-42 A'),
 ('PRM_DAILY_CHECK', '프로모션 매일 검증 (발급 누계, 대상 칸별 유형, 예약·사용 주문)', 'PRM', _M, '매일 06:10', 1440, 60, 10, 'Y', 0, None, None, '프로모션 PM-12 A, PM-16 A, PM-34 A, BT-42 A'),
 ('PRM_RETENTION_PURGE', '프로모션 보관 정리 (미사용 쿠폰 1년, 끝난 정책 마스터 1년)', 'PRM', _M, '매일 04:40', 1440, 60, 10, 'Y', 0, None, None, '프로모션 PM-40 A, PM-47 A, PM-48 A, BT-42 A'),
 # 구현 5단계에서 더한 결제 작업 2개 (BT-44 A, 2026-12-07, 1차): 1차 행만 세는 시드에서 43·44번이 되도록 끝에 둔다. 근거 문구는 구현 시드(V12)와 같게 둔다
 ('PAY_APPROVAL_INQUIRY', '결과 불명 승인 조회', 'PAY', _M, '1분마다', 1, 5, 3, 'N', 0, None, None, '결제 3-6 A, 3-7 A, 구현 IM-74 A'),
 ('PAY_WEBHOOK_PROCESS', 'PG 웹훅 처리', 'PAY', _M, '1분마다', 1, 5, 3, 'N', 0, None, None, '결제 7-2 A, 3-5 C, PYC-107 A, 구현 IM-74 A'),
 # 구현에서 더한 환불 요청 처리 작업 (BT-45 A, 2026-12-07, 1차): 시드 45번. 근거 문구는 구현 시드(V12)와 같게 둔다
 ('PAY_REFUND_PROCESS', '환불 요청 처리', 'PAY', _M, '1분마다', 1, 5, 3, 'N', 0, None, None, '결제 1-3 A, 5-1 B, 구현 IM-89 A·IM-94 A'),
 # 전시·리뷰·고객센터 2차 작업 11개 (BT-46 A, 2026-12-10): 기존 작업 ID를 지키려고 끝에 둔다. 주기·한도는 제안값
 ('PRM_DISPLAY_PUBLISH', '전시 기간 도래 공개·종료 (기획전·공지)', 'PRM', _M, '1분마다', 1, 5, 3, 'N', 0, None, None, '전시 PM-59 A, PM-91 A, PM-406 A, BT-46 A'),
 ('PRM_DISPLAY_MAPPING', '전시 편입 아웃박스 처리 (편입 결과 캐시 다시 계산)', 'PRM', _M, '1분마다', 1, 10, 5, 'N', 0, None, None, '전시 PM-54 A, PM-94 A, 알림 NT-44 A, BT-46 A'),
 ('PRM_DISPLAY_USAGE_EXPIRE', '사진 사용 권리 종료·사전 알림 (매거진·룩북, 외부 게시 건)', 'PRM', _M, '매일 08:30', 1440, 30, 10, 'Y', 0, None, None, '전시 PM-72 A, 상품 PC-405 A, 알림 NT-44 A, BT-46 A'),
 ('PRM_DISPLAY_PURGE', '전시 보관 정리 (게시 이력 최소 보존 뒤, 끝난 기획전·공지 물리 삭제)', 'PRM', _M, '매일 04:50', 1440, 60, 10, 'Y', 0, None, None, '전시 PM-86 A, PM-89 A, 시스템 SY-56 A·SY-57 A, BT-46 A'),
 ('PRM_DISPLAY_DAILY_CHECK', '전시 매일 검증 (공개 중 기획전 할인율 다시 계산, 상태와 진행 중 게시 버전 대조, 핀 겹침)', 'PRM', _M, '매일 06:20', 1440, 60, 10, 'Y', 0, None, None, '전시 PM-81 A, PM-85 A, PM-95 A, PM-406 A, BT-46 A'),
 ('PRM_REVIEW_AGGREGATE', '리뷰 캐시 집계 (상품 판매 상세 리뷰 캐시 5개)', 'PRM', _D, '10분마다', 10, 5, 3, 'N', 0, None, None, '리뷰 PM-131 A·PM-132 A, BT-46 A'),
 ('PRM_REVIEW_PURGE', '리뷰 정리 (작성자 삭제 내용 비움, 사진 파일 삭제)', 'PRM', _M, '매일 03:50', 1440, 60, 10, 'Y', 0, None, None, '리뷰 PM-123 A, PM-139 A, PM-434 A, PM-436 A, BT-46 A·BT-47 A. 임시조치가 만료돼도 저절로 지우지 않는다 (PM-432 보류)'),
 ('PRM_REVIEW_DAILY_CHECK', '리뷰 매일 검증 (포토 여부·신고·도움돼요 수, 세대 묶음 키, SKU 소속)', 'PRM', _M, '매일 06:30', 1440, 60, 10, 'Y', 0, None, None, '리뷰 PM-118 A, PM-120 A, PM-132 A, BT-46 A'),
 ('CLM_INQUIRY_DEADLINE_MONITOR', '문의 기한 감시 (처리 기한 임박·경과)', 'CLM', _M, '1시간마다', 60, 10, 5, 'N', 0, None, None, '고객센터 CL-62 A, CL-63 A, CL-84 A, 알림 NT-47 A, BT-46 A'),
 ('CLM_INQUIRY_AUTO_CLOSE', '문의 무응답 자동 종료', 'CLM', _M, '매일 00:20', 1440, 30, 10, 'Y', 0, None, None, '고객센터 CL-64 A, BT-46 A'),
 ('CLM_INQUIRY_PURGE', '문의·상품 Q&A 파기 (종료나 답변 + 3년, 첨부 파일 먼저)', 'CLM', _M, '매일 03:55', 1440, 60, 10, 'Y', 0, None, None, '고객센터 CL-80 A, CL-215 A, 시스템 SY-56 A·SY-57 A, BT-46 A·BT-47 A'),
 # 통계 일 집계 (2026-12-10 통계 ST-35 A, 1차): 같은 운영 기반 묶음이라 BT 번호 없이 ST-35 A로 더함. 기존 작업 ID를 지키려고 끝에 둔다(1차 시드 46번)
 ('SYS_STAT_DAILY_AGGREGATE', '통계 일 집계 (일 매출·일 회원, 전날 + 최근 n일 재집계)', 'SYS', _D, '매일 01:30', 1440, 60, 10, 'Y', 0, None, None, '통계 ST-5 A, ST-7 A, ST-8 A, ST-35 A'),
 # 상품 판매 일 집계 (2026-12-10 상품 PC-338 A, 1차): 판매 일 집계를 1차로 당김(PC-334 A). 같은 이유로 BT 번호 없이 상품 결정 근거로 끝에 더함(1차 시드 47번)
 ('PRD_SALES_AGGREGATE', '상품 판매 일 집계 (SKU × 결제 완료 일자, 전날 + 최근 n일 재집계)', 'PRD', _D, '매일 01:20', 1440, 60, 10, 'Y', 0, None, None, '상품 39 D, PC-334 A, PC-337 A, PC-338 A'),
 # 정산·이체 2차 작업 9개 (BT-49 A·BT-50 A, 2026-12-12): 기존 작업 ID를 지키려고 끝에 둔다. 이름·시각은 제안값
 ('SCM_SETTLEMENT_REVENUE', '정산 매출 인식 (배송 완료·취소·반품 사건을 매출 인식 원장으로, 운임 배분)', 'SCM', _M, '매일 02:30', 1440, 60, 10, 'Y', 0, None, None, '정산 WC-19 C, WC-31 A, WC-51 A, WC-62 A, WC-63 B, BT-49 A'),
 ('SCM_SETTLEMENT_PG_RECON', 'PG 정산 자료 수집·대사 (건별 내역·지급 합계 ↔ 결제·취소)', 'SCM', _M, '매일 05:00', 1440, 60, 10, 'Y', 2, 15, None, '정산 WC-24 A, WC-25 A, WC-27 A, WC-51 A, BT-49 A'),
 ('SCM_SETTLEMENT_BANK_RECON', '회사 계좌 거래 대사 (PG 지급·이체 참조 번호 ↔ 계좌 거래)', 'SCM', _M, '매일 06:30', 1440, 60, 10, 'Y', 2, 15, None, '정산 WC-36 A, WC-51 A, 결제 PYC-212 A, BT-49 A'),
 ('SCM_SETTLEMENT_DAILY_CHECK', '정산 매일 검증 (값 참조 대상, 원장 합계, 마감 달 변경 없음)', 'SCM', _M, '매일 07:00', 1440, 60, 10, 'Y', 0, None, None, '정산 WC-51 A, 재고 IC-528 A, BT-49 A'),
 ('SCM_SETTLEMENT_MONTHLY', '정산 월 집계·마감 준비 (월 매출·원가·부가세·잔액, 가마감)', 'SCM', _M, '매월 1일 05:30', 44640, 120, 10, 'Y', 0, None, None, '정산 WC-38 A, WC-43 A, WC-45 A, WC-51 A, WC-60 A, BT-49 A'),
 ('SCM_SETTLEMENT_PURGE', '정산 보관 기한 정리 (장부 10년, 계좌 거래 내역)', 'SCM', _D, '매월 1일 06:00', 44640, 60, 10, 'Y', 0, None, None, '정산 WC-49 A, WC-57 A, BT-49 A·BT-50 A'),
 ('SCM_SETTLEMENT_AFFILIATE_PURGE', '제휴처 개인정보 파기 (계좌·연락처 파기, 이름·주민등록번호 분리 보관)', 'SCM', _M, '매일 04:05', 1440, 30, 10, 'Y', 0, None, None, '정산 WC-56 A, 시스템 SY-63 A, BT-50 A'),
 ('PAY_TRANSFER_SEND', '은행 이체 보내기 (출금 요청·계좌 송금 환불)', 'PAY', _M, '1분마다', 1, 5, 3, 'N', 0, None, None, '결제 PYC-213 A, 정산 WC-52 A, BT-49 A'),
 ('PAY_TRANSFER_INQUIRY', '은행 이체 결과 조회·같은 번호 재전송', 'PAY', _M, '1분마다', 1, 5, 3, 'N', 0, None, None, '결제 PYC-213 A, PYC-172 A, PYC-215 A, BT-49 A'),
 # 배송 사고 기한 감시 2차 작업 1개 (BT-51 A, 2026-12-12): 출고·회수 사고를 한 작업이 함께 본다
 ('DLV_ACCIDENT_DEADLINE_MONITOR', '배송 사고 기한 감시 (통지·보완 기한, 책임 소멸일, 다음 확인 예정일, 출고·회수)', 'DLV', _M, '매일 09:00', 1440, 10, 5, 'Y', 0, None, None, '배송 DC-221 A, 알림 NT-49 A, BT-51 A'),
 # 생산·소싱 2차 작업 6개 (BT-52 A, 2026-12-12): 기존 작업 ID를 지키려고 끝에 둔다. 시각은 질문 표의 제안값
 ('SCM_EXCHANGE_RATE_COLLECT', '환율 수집 (평일 고시 매매기준율, 주 1회 과세환율)', 'SCM', _M, '평일 09:30', 1440, 30, 10, 'Y', 2, 15, None, '생산·소싱 WC-232 A, WC-255 A, BT-52 A'),
 ('SCM_DELAY_MONITOR', '입고 지연 감시 (납기 확인 없이 예정일이 지난 입고 예정, 공정 일정 지연)', 'SCM', _M, '매일 08:00', 1440, 10, 5, 'Y', 0, None, None, '생산·소싱 WC-247 A, WC-255 A, 재고 5-9 A, 알림 NT-50 A, BT-52 A'),
 ('SCM_PAYMENT_DUE_MONITOR', '협력사 지급 기한 감시 (법정 지급 기한 정책값 `PAYMENT_DUE_ALERT_DAYS` 전부터 매일)', 'SCM', _M, '매일 08:10', 1440, 10, 5, 'Y', 0, None, None, '생산·소싱 WC-255 A, WC-263 A, 알림 NT-50 A, BT-52 A'),
 ('SCM_LEADTIME_MONITOR', '리드타임 감시 (약정·실제 리드타임과 재고 등급 표준 조달 일수 차이)', 'SCM', _M, '매주 월 07:00', 10080, 30, 10, 'Y', 0, None, None, '생산·소싱 WC-229 A, WC-255 A, 재고 IC-461 A·IC-532 A, 알림 NT-50 A, BT-52 A'),
 ('SCM_SOURCING_DAILY_CHECK', '생산·소싱 매일 검증 (발주 라인 수량, 발주 제조국, 서면 발급, 협력사 업체 유형 등)', 'SCM', _M, '매일 06:10', 1440, 60, 10, 'Y', 0, None, None, '생산·소싱 WC-224 A, WC-235 A, WC-255 A, WC-259 A, 상품 PC-341 A, 시스템 SY-66 A, BT-52 A'),
 ('SCM_SOURCING_RETENTION_PURGE', '생산·소싱 보관 정리 (협력사 담당자 연락처와 지급 계좌 파기, 보관 기한 지난 서면·원장)', 'SCM', _M, '매일 04:15', 1440, 30, 10, 'Y', 0, None, None, '생산·소싱 WC-255 A, WC-257 A, WC-428 C, 회원 C-290 A, BT-52 A'),
 # 창고 2차 작업 7개 (BT-53 A, 2026-12-13): 기존 작업 ID를 지키려고 끝에 둔다. 시각은 질문 표의 제안값
 ('SCM_REPLENISHMENT_CREATE', '보충 지시 생성 (피킹 칸 수량이 기준 비율 아래, 끝나지 않은 보충이 있으면 만들지 않음)', 'SCM', _M, '한 시간마다 정각', 60, 10, 5, 'N', 0, None, None, '창고 WC-169 A, WC-191 A, BT-53 A'),
 ('SCM_CYCLE_COUNT_CREATE', '순환 실사 작업 생성 (등급별 주기, 하루 칸 수 한도)', 'SCM', _M, '매일 05:30', 1440, 30, 10, 'Y', 0, None, None, '창고 WC-175 A, WC-191 A, BT-53 A'),
 ('SCM_MANUFACTURED_YM_CALC', '스타일 제조연월 계산 (선반 수량 있는 로트의 가장 빠른 제조연월, 바뀌면 고시 표시 내용 교체)', 'SCM', _M, '매일 05:40', 1440, 60, 10, 'Y', 0, None, None, '창고 WC-187 A, WC-191 A, 상품 PC-342 A, BT-53 A'),
 ('SCM_PACKAGING_DEDUCT', '포장재 차감 (전날 출고 운송장 박스 규격 수만큼 운영자재 차감)', 'SCM', _M, '매일 00:30', 1440, 30, 10, 'Y', 0, None, None, '창고 WC-166 B, WC-191 A, 재고 IC-527 A·IC-529 A, 알림 NT-51 A, BT-53 A'),
 ('SCM_WAREHOUSE_DELAY_MONITOR', '창고 작업 지연 감시 (목표 시각을 넘긴 작업, 창고 책임자에게 하루 요약)', 'SCM', _M, '매일 08:20', 1440, 10, 5, 'Y', 0, None, None, '창고 WC-155 A, WC-191 A, WC-192 A, 알림 NT-51 A, BT-53 A'),
 ('SCM_WAREHOUSE_DAILY_CHECK', '창고 매일 검증 (재고 원장 ↔ 창고 작업 대조, 출고 중지 로트 ↔ 보류 건 짝, 선반 재고 합계 등)', 'SCM', _M, '매일 06:20', 1440, 60, 10, 'Y', 0, None, None, '창고 WC-191 A, 재고 IC-533 A·IC-534 A, BT-53 A'),
 ('SCM_WAREHOUSE_RETENTION_PURGE', '창고 보관 정리 (보관 기한 지난 작업·입고·로트 행, 반출 뒤 고객 물품 설명·사진 파기)', 'SCM', _D, '매일 04:20', 1440, 30, 10, 'Y', 0, None, None, '창고 WC-191 A, WC-193 A, WC-266 A, BT-53 A'),
 # 미확인 물품 감시 2차 작업 1개 (BT-54 A, 2026-12-13 창고 법률 검토 넘김)
 ('SCM_UNIDENTIFIED_GOODS_MONITOR', '미확인 물품 감시 (클레임과 잇지 못하고 반출되지 않은 미확인 입고, 입고 7일·그 뒤 30일마다·365일)', 'SCM', _M, '매일 08:30', 1440, 10, 5, 'Y', 0, None, None, '창고 WC-147 A, WC-197 A, WC-199 A, 알림 NT-52 A·NT-53 A, BT-54 A'),
 # 비주문 출고 정리 1차 작업 1개 (배송 DC-229 A, 2026-12-13): 기존 작업 ID를 지키려고 끝에 둔다(1차 48번째)
 ('DLV_NON_ORDER_PURGE', '비주문 출고 정리 (배송 완료 1년 뒤 개인정보 NULL, 법인세 신고기한 + 5년 뒤 행 삭제)', 'DLV', _D, '매일 04:25', 1440, 30, 10, 'Y', 0, None, None, '배송 DC-229 A, DC-41 A, 재고 IC-291 A'),
 ('PAY_MONITOR', '결제 감시 (결과 불명·웹훅 미처리·환불 재시도 밀림, 기타 실패 비율)', 'PAY', 'APPLICATION', '5분마다', 5, 3, 3, 'N', 0, None, None, '결제 PYC-217 A, 7-6 B, BT-55 A'),  # 2026-12-13 1차 작업 끝에 더해 시드 번호를 지킴
 # 2026-12-13 1차 통합 시나리오에서 찾은 파기 작업 2개 (BT-66 A, BT-67 A): 1차 시드 번호를 지키려고 1차 끝(PAY_MONITOR 뒤)에 둔다
 ('ORD_EXPIRED_ORDER_PURGE', '결제 만료 주문 삭제 (만료일 + 30일, 결제 거래 행 포함, 주문번호·결제번호는 재사용 금지 값으로)', 'ORD', _D, '매일 03:45', 1440, 60, 10, 'Y', 0, None, None, '주문 3-5 A, 공통코드 CM-42 A·CM-53 A, 결제 파티션과 행 삭제 1항, BT-66 A, 구현 IM-959 A~IM-961 A: 500건 묶음을 대상이 없을 때까지, 실행 한도 5분 전에 멈춤'),
 ('ORD_PII_PURGE', '주문·결제·출고 개인정보 파기 (파기 예정일, 같은 날 같은 트랜잭션, 탈퇴 회원 주문 분리 보관 포함)', 'ORD', _D, '매일 03:50', 1440, 60, 10, 'Y', 0, None, None, '주문 10-1 A·10-11 A, 결제 보유와 파기 3항, 배송 개인정보 보유와 파기 2·4항, BT-67 A, 구현 IM-959 A·IM-962 A: 500건 묶음을 대상이 없을 때까지, 실행 한도 5분 전에 멈춤'),
 # 2026-12-17 재고 등급 기준 구현에서 더한 작업 (BT-71 A, 구현 IM-634 A): 1차 시드 번호를 지키려고 끝에 둔다
 ('INV_GRADE_STANDARD_APPLY', '재고 등급 기준 새 기본값 적용', 'INV', _M, '매일 00:05', 1440, 10, 5, 'Y', 0, None, None, '재고 IC-315 A, IC-463 A, BT-71 A'),
 # 2026-12-17 회원 수동 등급 구현에서 더한 작업 (BT-75 A, 구현 IM-672 A)
 ('MBR_MANUAL_GRADE_EXPIRY', '회원 수동 등급 만료 (만료일 다음 날 수동 지정 전 등급으로)', 'MBR', _M, '매일 00:10', 1440, 10, 5, 'Y', 0, None, None, '회원 C-165 B, C-303 A, BT-75 A'),
 # 2026-12-18 재고 보관 정리 (BT-76 A, 재고 IC-548 A): 1차 시드 번호를 지키려고 끝에 둔다
 ('INV_RETENTION_PURGE', '재고 보관 정리 (재고 예외 1년 → 대사 실행 5년 → 입고 예정 5년 순, 2차 재고 테이블·원장은 2차에 단계로)', 'INV', _D, '매일 04:30', 1440, 30, 10, 'Y', 0, None, None, '재고 T-2 A, IC-69 A, T-3 A, IC-548 A, BT-76 A'),
 # 2026-12-18 상품 보관 정리 (BT-77 A, 구현 IM-746 A): 파일을 지워야 해서 앱 배치. 1차 시드 번호를 지키려고 끝에 둔다
 ('PRD_RETENTION_PURGE', '상품 보관 정리 (표시 내용 이력 6개월 → 삭제한 사진·영상 파일과 행)', 'PRD', _M, '매일 04:35', 1440, 30, 10, 'Y', 0, None, None, '상품 PC-204 A, PC-179 A, PC-358 B, 시스템 SY-75 A, BT-77 A'),
 # 2026-12-19 회원 보관 정리 (BT-78 A, 회원 C-305 C): 끝난 토큰 계열과 남은 토큰 없는 웹 기기 행. 동의 행 5년 삭제는 MBR_PII_PURGE의 단계. 1차 시드 번호를 지키려고 끝에 둔다
 ('MBR_RETENTION_PURGE', '회원 보관 정리 (끝난 토큰 계열 30일 → 남은 토큰 없는 웹 기기)', 'MBR', _D, '매일 04:45', 1440, 30, 10, 'Y', 0, None, None, '회원 C-113 A, C-119 C, C-305 C, BT-78 A'),
 # 2026-12-19 재판매 의심 자동 보류 구현에서 더한 작업 (BT-79, 구현 IM-853 C): 1차 시드 번호를 지키려고 끝에 둔다
 ('ORD_RESALE_HOLD_MONITOR', '재판매 의심 보류 알림 (보류 중인 주문이 있으면 주문 담당 관리자에게 하루 1건)', 'ORD', _M, '매일 09:05', 1440, 10, 5, 'Y', 0, None, None, '주문 8-3 A, 공통코드 CM-44 A, BT-79'),
 # 2026-12-20 소셜 로그인 1차 (회원 C-309, 구현 IM-929 A): 해제·탈퇴 때 제공자 연결 폐기가 실패한 소셜 로그인 행을 다시 폐기(총 3회, 마지막이면 행 삭제). 1차 시드 번호를 지키려고 끝에 둔다
 ('MBR_SOCIAL_TOKEN_REVOKE', '소셜 연결 폐기 재시도 (실패한 행 1시간마다, 총 3회 뒤 행 삭제)', 'MBR', _M, '1시간마다', 60, 10, 5, 'N', 0, None, None, '회원 C-54, C-194, C-309, 구현 IM-929 A'),
 # 2026-12-24 AI 기록 보관 정리 (AI-80 A): V13을 바꾸지 않고 프로시저·이벤트와 함께 V31에 넣는다 (ddl/seed.py HAND_SEED). 끝에 둔다
 ('SYS_AI_RETENTION_PURGE', 'AI 기록 보관 정리 (질문·답 본문 30일 → 실행 기록 1년)', 'SYS', _D, '매일 04:15', 1440, 30, 10, 'Y', 0, None, None, 'AI-80 A, 구현 IM-571 B'),
 # 2026-12-25 저장 용량 관제 (용량-1 A, BT-81): V13을 바꾸지 않고 손으로 쓴 V37에 넣는다 (ddl/seed.py HAND_SEED). 새벽 파기와 매일 검증이 끝난 뒤의 크기를 적는다. 끝에 둔다
 ('SYS_STORAGE_DAILY_RECORD', '저장 용량 하루 기록', 'SYS', _M, '매일 06:40', 1440, 10, 5, 'Y', 0, None, None, 'BT-81, 구현 IM-1056'),
 # 2026-12-25 상품평 서버를 쓰며 찾은 작업 2개 (3차, V92의 83·84). 끝에 둔다
 ('PRM_REVIEW_HELPFUL_APPLY', '도움돼요 수 반영 (새로 누르거나 취소한 것을 모아서 셈)', 'PRM', _M, '1분마다', 1, 5, 3, 'N', 0, None, None, '리뷰 PM-409 A. 조작 방지 규칙 3개는 REVIEW_HELPFUL_GUARD_YN이 Y일 때만 거른다 (PM-435 A)'),
 ('PRM_REVIEW_TEMP_MEASURE_MONITOR', '권리침해 임시조치 기한 알림 (7일 전, 3일 전부터 매일, 1일 전 최고 관리자 이관, 지난 것은 매일)', 'PRM', _M, '매일 09:15', 1440, 10, 5, 'Y', 0, None, None, '리뷰 PM-143 A, PM-432 보류의 경보. 공개하거나 지우지 않는다'),
 # 상품 알림 (2026-12-25 회원 C-402 A, 3차): 기존 작업 ID를 지키려고 끝에 둔다
 ('MBR_PRODUCT_NOTIFICATION_SEND', '재입고·발매 알림 보내기 (신청 순, 입고 수량 × 배수까지)', 'MBR', _M, '5분마다', 5, 10, 5, 'N', 0, None, None, '상품 R-5 B, 회원 C-249 A, C-402 A'),
 ('MBR_PRODUCT_NOTIFICATION_PURGE', '상품 알림 신청 정리 (보낸 뒤 30일, 보내지 않은 신청의 기한)', 'MBR', _M, '매일 04:15', 1440, 30, 10, 'Y', 0, None, None, '상품 R-1 B, R-3 B, 회원 C-249 A, C-402 A'),
 ('MBR_PREFERENCE_CALCULATE', '회원 취향 점수 다시 계산 (개인화를 켠 회원, 구매 이력에서 처음부터)', 'MBR', _M, '매일 03:20', 1440, 60, 10, 'Y', 0, None, None, '회원 C-404 B, IM-1572 A'),
 ('MBR_WISH_PRICE_DROP_SEND', '찜 가격 인하 알림 만들기 (켠 회원과 상품만, 지금 값 다시 확인)', 'MBR', _M, '10분마다', 10, 10, 5, 'N', 0, None, None, '회원 C-406 A'),
 ('MBR_TAG_APPLY', '회원 태그 붙이기와 떼기 (조건 맞음, 벗어남, 기한, 뗀 뒤 보관 기간)', 'MBR', _M, '매일 03:40', 1440, 60, 10, 'Y', 0, None, None, '회원 C-401 A'),
 ('PRD_FUNCTIONAL_CLAIM_EXPIRE', '기한이 지난 성적서의 기능성 표시 내림, 끝나기 전 알림', 'PRD', _M, '매일 00:15', 1440, 30, 10, 'Y', 0, None, None, '상품 PC-401 A'),
 ('ORD_CART_PURGE', '오래된 장바구니 정리', 'ORD', _D, '매일 04:05', 1440, 30, 10, 'Y', 0, None, None, '주문 2-4 A, OC-123, OC-251 A'),
]
assert len({j[0] for j in JOBS}) == len(JOBS)
PII_PURGE_JOBS = ['SYS_AI_RETENTION_PURGE', 'PARTITION_MAINTENANCE', 'MBR_WITHDRAWAL_BATCH', 'MBR_PII_PURGE', 'ORD_REQUEST_IP_PURGE', 'ORD_TEN_YEAR_PURGE', 'ORD_EXPIRED_ORDER_PURGE', 'ORD_PII_PURGE', 'DLV_CANCELED_REQUEST_PURGE', 'DLV_NON_ORDER_PURGE', 'SYS_ADMIN_RETENTION_PURGE', 'SYS_ADMIN_RETIRED_PII_PURGE', 'SYS_NOTIFICATION_PURGE', 'SYS_RETENTION_PURGE', 'CLM_PII_PURGE', 'PRM_REVIEW_PURGE', 'CLM_INQUIRY_PURGE', 'SCM_SETTLEMENT_PURGE', 'SCM_SETTLEMENT_AFFILIATE_PURGE', 'SCM_SOURCING_RETENTION_PURGE', 'SCM_WAREHOUSE_RETENTION_PURGE']  # BT-25 A, BT-32 A, BT-40 A, BT-50 A, BT-52 A, BT-53 A
assert set(PII_PURGE_JOBS) <= {j[0] for j in JOBS}
# 작업 차수 (BT-37 A, 2026-12-06): 없으면 1차. 2차 작업은 클레임 작업 4개, 프로모션 작업 5개(BT-42 A), 전시·리뷰·고객센터 작업 11개(BT-46 A), 정산·이체 작업 9개(BT-49 A), 배송 사고 감시 1개(BT-51 A), 생산·소싱 작업 6개(BT-52 A)
JOB_PHASE = {c: '2차' for c in ('CLM_AUTO_WITHDRAW', 'CLM_DEADLINE_MONITOR', 'CLM_PII_PURGE', 'CLM_DAILY_CHECK',
                               'PRM_COUPON_EXPIRE', 'PRM_COUPON_PACK_ISSUE', 'PRM_BUDGET_AGGREGATE', 'PRM_DAILY_CHECK', 'PRM_RETENTION_PURGE',
                               'PRM_DISPLAY_PUBLISH', 'PRM_DISPLAY_MAPPING', 'PRM_DISPLAY_USAGE_EXPIRE', 'PRM_DISPLAY_PURGE', 'PRM_DISPLAY_DAILY_CHECK',
                               'PRM_REVIEW_AGGREGATE', 'PRM_REVIEW_PURGE', 'PRM_REVIEW_DAILY_CHECK', 'CLM_INQUIRY_DEADLINE_MONITOR', 'CLM_INQUIRY_AUTO_CLOSE', 'CLM_INQUIRY_PURGE',
                               'SCM_SETTLEMENT_REVENUE', 'SCM_SETTLEMENT_PG_RECON', 'SCM_SETTLEMENT_BANK_RECON', 'SCM_SETTLEMENT_DAILY_CHECK', 'SCM_SETTLEMENT_MONTHLY',
                               'SCM_SETTLEMENT_PURGE', 'SCM_SETTLEMENT_AFFILIATE_PURGE', 'PAY_TRANSFER_SEND', 'PAY_TRANSFER_INQUIRY',
                               'DLV_ACCIDENT_DEADLINE_MONITOR', 'SCM_EXCHANGE_RATE_COLLECT', 'SCM_DELAY_MONITOR', 'SCM_PAYMENT_DUE_MONITOR', 'SCM_LEADTIME_MONITOR',
                               'SCM_SOURCING_DAILY_CHECK', 'SCM_SOURCING_RETENTION_PURGE',
                               'SCM_REPLENISHMENT_CREATE', 'SCM_CYCLE_COUNT_CREATE', 'SCM_MANUFACTURED_YM_CALC', 'SCM_PACKAGING_DEDUCT',
                               'SCM_WAREHOUSE_DELAY_MONITOR', 'SCM_WAREHOUSE_DAILY_CHECK', 'SCM_WAREHOUSE_RETENTION_PURGE',
                               'SCM_UNIDENTIFIED_GOODS_MONITOR')}  # BT-42 A, BT-46 A, BT-49 A, BT-51 A, BT-52 A, BT-53 A, BT-54 A
# 2026-12-13 1차 작업 목록 다시 맞추기: 2차 테이블에 기대는 작업 5개를 2차로(BT-58 A, BT-60 A, BT-61 A, BT-62 A, BT-63 A), 재고 마감 직후 검사는 재고 대사 `INV_RECON`에 합쳐 지우고(BT-59 A), 출고 요청 생성은 결제 완료 트랜잭션이 만들어 지움(BT-64 A). 1차 시드는 다시 매김(BT-65 A)
JOB_PHASE.update({c: '2차' for c in ('INV_SNAPSHOT', 'PAY_RECON', 'PAY_METRIC', 'MBR_GRADE_BATCH', 'ORD_GIFT_INPUT_EXPIRY', 'INV_GRADE')})  # INV_GRADE는 BT-68 A
JOB_PHASE['ORD_CART_PURGE'] = '2차'  # 2026-12-25: 장바구니 (V275, 17번)
# 3단계 운영 기반 (2026-12-15, 차수 계획 차수-2 A·차수-8 A): 작업 차수는 그 작업이 다루는 테이블의 차수. 전시·리뷰·고객센터 작업은 3차, 정산·생산·소싱·창고 작업은 4차.
# 위 줄들은 결정 때 모두 "2차"로 적었다. 클레임·프로모션 쿠폰·결제 이체·배송 사고 작업은 2차 그대로. 미확인 물품 감시는 창고 입고(4차)를 읽어 4차.
JOB_PHASE.update({c: '3차' for c in ('PRM_REVIEW_HELPFUL_APPLY', 'PRM_REVIEW_TEMP_MEASURE_MONITOR')})
JOB_PHASE.update({c: '3차' for c in JOB_PHASE if c.startswith(('PRM_DISPLAY_', 'PRM_REVIEW_', 'CLM_INQUIRY_'))})
JOB_PHASE.update({c: '3차' for c in ('MBR_PRODUCT_NOTIFICATION_SEND', 'MBR_PRODUCT_NOTIFICATION_PURGE', 'MBR_PREFERENCE_CALCULATE', 'MBR_TAG_APPLY', 'MBR_WISH_PRICE_DROP_SEND', 'PRD_FUNCTIONAL_CLAIM_EXPIRE')})
JOB_PHASE.update({c: '4차' for c in JOB_PHASE if c.startswith('SCM_')})
# 2026-12-25 CL-234 A
JOBS.append(('CLM_LOSS_REFUND', '분실 의심 반품의 먼저 환불·보류 (심사 기한 경과 알림)', 'CLM', _M, '매일 09:40', 1440, 10, 5, 'Y', 0, None, None, '클레임 CL-234 A, CL-220 A'))
JOB_PHASE['CLM_LOSS_REFUND'] = '2차'
JOBS_P1 = [j for j in JOBS if JOB_PHASE.get(j[0], '1차') == '1차']
assert len(JOBS_P1) == 52, len(JOBS_P1)  # 2026-12-25 저장 용량 하루 기록 +1, 2026-12-24 AI 기록 보관 정리 +1, 2026-12-20 IM-929 A로 +1, BT-66 A·BT-67 A로 +2, BT-68 A로 −1, BT-71 A·BT-75 A로 +2, BT-76 A·BT-77 A로 +2, BT-78 A로 +1, BT-79로 +1
assert set(JOB_PHASE) <= {j[0] for j in JOBS}
