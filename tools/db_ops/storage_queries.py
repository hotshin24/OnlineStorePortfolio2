"""저장 용량 관제의 조회문 (2번, 2026-12-25). 읽기만 한다. 지우거나 줄이는 문장은 없다.
  SIZE   크기: 이름, 필요한 권한, SQL
  PURGE  보관 기간이 지나 다음 정리 작업이 지울(또는 비울) 행: 표, 무엇을, 정리 작업, 근거 정책값, SQL 조건
정리 작업의 조건은 db/migration V14·V16·V17·V26·V31(V33)과 상품 보관 정리(앱)에서 옮겼다. 조건이 바뀌면 여기도 고친다.
세는 법: 조건에 맞는 행을 CAP+1개까지만 센다. CAP을 넘으면 "CAP개 이상"으로 보인다. 큰 표를 끝까지 세지 않으려는 것이다.
  다만 LIMIT은 맞는 행이 많을 때만 일찍 멈춘다. 맞는 행이 적고 조건에 쓸 인덱스가 없으면 표를 다 읽는다. 어느 것인지는 docs/아키텍처고도화/저장용량_조회와권한_2번.md 3장에 있다.
사용: python3 tools/db_ops/storage_queries.py <컨테이너> <환경 파일> [--purge] [--explain]    환경 파일은 MYSQL_USER, MYSQL_PASSWORD, MYSQL_DATABASE를 가진 .env
"""
import re, subprocess, sys, time
CAP = 10000
P = lambda g, c: f"(SELECT CAST(ATTR1_VAL AS UNSIGNED) FROM SYS_CODE WHERE CODE_GROUP_CD = '{g}' AND CODE_CD = '{c}')"

SIZE = [
 ('표별 크기 (어림)', '표에 대한 SELECT', """SELECT TABLE_NAME, SUBSTRING_INDEX(TABLE_NAME, '_', 1) AS DOMAIN, ENGINE, TABLE_ROWS AS ESTIMATED_ROWS, DATA_LENGTH, INDEX_LENGTH, DATA_LENGTH + INDEX_LENGTH AS TOTAL_LENGTH, DATA_FREE, UPDATE_TIME
  FROM information_schema.TABLES WHERE TABLE_SCHEMA = DATABASE() AND TABLE_TYPE = 'BASE TABLE' ORDER BY TOTAL_LENGTH DESC"""),
 ('도메인별 합계', '표에 대한 SELECT', """SELECT SUBSTRING_INDEX(TABLE_NAME, '_', 1) AS DOMAIN, COUNT(*) AS TABLES, SUM(TABLE_ROWS) AS ESTIMATED_ROWS, SUM(DATA_LENGTH) AS DATA_LENGTH, SUM(INDEX_LENGTH) AS INDEX_LENGTH, SUM(DATA_LENGTH + INDEX_LENGTH) AS TOTAL_LENGTH
  FROM information_schema.TABLES WHERE TABLE_SCHEMA = DATABASE() AND TABLE_TYPE = 'BASE TABLE' GROUP BY DOMAIN ORDER BY TOTAL_LENGTH DESC"""),
 ('파티션별 크기', '표에 대한 SELECT', """SELECT TABLE_NAME, PARTITION_NAME, PARTITION_DESCRIPTION, TABLE_ROWS AS ESTIMATED_ROWS, DATA_LENGTH + INDEX_LENGTH AS TOTAL_LENGTH
  FROM information_schema.PARTITIONS WHERE TABLE_SCHEMA = DATABASE() AND PARTITION_NAME IS NOT NULL ORDER BY TABLE_NAME, PARTITION_ORDINAL_POSITION"""),
 ('통계 값의 나이 한도', '없음', "SELECT @@information_schema_stats_expiry AS STATS_EXPIRY_SECONDS, @@innodb_stats_persistent_sample_pages AS SAMPLE_PAGES"),
 ('표 파일의 실제 크기', 'PROCESS', """SELECT SUBSTRING_INDEX(SUBSTRING_INDEX(REPLACE(NAME, '#P#', '#p#'), '/', -1), '#p#', 1) AS TABLE_NAME, COUNT(*) AS FILES, SUM(FILE_SIZE) AS FILE_SIZE, SUM(ALLOCATED_SIZE) AS ALLOCATED_SIZE
  FROM information_schema.INNODB_TABLESPACES WHERE NAME LIKE CONCAT(DATABASE(), '/%') GROUP BY TABLE_NAME ORDER BY FILE_SIZE DESC"""),
 ('Undo, 임시, 시스템 공간', 'PROCESS', "SELECT NAME, SPACE_TYPE, FILE_SIZE, ALLOCATED_SIZE, STATE FROM information_schema.INNODB_TABLESPACES WHERE SPACE_TYPE IN ('Undo', 'System') OR NAME IN ('innodb_temporary', 'innodb_system', 'mysql')"),
 ('세션 임시 공간', 'PROCESS', "SELECT COUNT(*) AS FILES, SUM(SIZE) AS SIZE, SUM(STATE = 'ACTIVE') AS ACTIVE_FILES FROM information_schema.INNODB_SESSION_TEMP_TABLESPACES"),
 ('Redo', '없음 (설정값)', "SELECT @@innodb_redo_log_capacity AS REDO_CAPACITY"),
 ('Redo 파일', 'performance_schema SELECT', "SELECT COUNT(*) AS FILES, SUM(SIZE_IN_BYTES) AS SIZE FROM performance_schema.innodb_redo_log_files"),
 ('Binlog', 'REPLICATION CLIENT', "SHOW BINARY LOGS"),
 ('Binlog 보관', '없음 (설정값)', "SELECT @@binlog_expire_logs_seconds AS BINLOG_EXPIRE_SECONDS, @@max_binlog_size AS MAX_BINLOG_SIZE"),
]

PURGE = [  # 표, 무엇, 정리 작업, 보관 기간, 조건 (쓰는 인덱스는 --explain)
 ('SYS_VERIFICATION_CODE', '인증번호 행 삭제', 'SYS_RETENTION_PURGE', 'SYSTEM_POLICY.VERIFICATION_CODE_RETENTION_PERIOD', f"COALESCE(VERIFIED_AT, INVALIDATED_AT, EXPIRES_AT) < NOW(6) - INTERVAL {P('SYSTEM_POLICY','VERIFICATION_CODE_RETENTION_PERIOD')} DAY"),
 ('SYS_PII_ARCHIVE', '분리 보관 행 삭제', 'SYS_RETENTION_PURGE', '행마다 만료일', 'PII_RETENTION_END_DT < CURDATE()'),
 ('SYS_STATUS_HIST', '탈퇴 회원의 상태 이력 삭제', 'SYS_RETENTION_PURGE', 'SYSTEM_POLICY.MEMBER_STATUS_HIST_RETENTION_PERIOD', f"TARGET_TABLE_NM = 'MBR_MEMBER' AND TARGET_ROW_ID IN (SELECT MEMBER_ID FROM MBR_MEMBER WHERE MEMBER_STATUS_CD = 'WITHDRAWN' AND WITHDRAWN_AT < CURDATE() - INTERVAL {P('SYSTEM_POLICY','MEMBER_STATUS_HIST_RETENTION_PERIOD')} YEAR)"),
 ('SYS_NOTIFICATION_SEND', '알림 발송 행 삭제', 'SYS_NOTIFICATION_PURGE', '행마다 보관 만료', 'RETAIN_UNTIL_AT < NOW(6)'),
 ('SYS_ADMIN_SESSION', '끝난 관리자 세션 삭제', 'SYS_ADMIN_RETENTION_PURGE', 'ADMIN_POLICY.ENDED_SESSION_RETENTION_PERIOD', f"ENDED_AT < NOW(6) - INTERVAL {P('ADMIN_POLICY','ENDED_SESSION_RETENTION_PERIOD')} DAY"),
 ('SYS_ADMIN_ACCESS_RIGHT_CHANGE_HIST', '권한 변경 이력 삭제', 'SYS_ADMIN_RETENTION_PURGE', 'ADMIN_POLICY.ACCESS_RIGHT_CHANGE_HIST_RETENTION_PERIOD', f"PROCESSED_AT < NOW(6) - INTERVAL {P('ADMIN_POLICY','ACCESS_RIGHT_CHANGE_HIST_RETENTION_PERIOD')} YEAR"),
 ('SYS_BATCH_RUN', '배치 실행 이력 삭제 (매월)', 'BATCH_RUN_PURGE', 'BATCH_POLICY.DEFAULT_RUN_RETENTION_PERIOD (파기 작업은 36개월)', f"STARTED_AT < CURDATE() - INTERVAL {P('BATCH_POLICY','DEFAULT_RUN_RETENTION_PERIOD')} MONTH"),
 ('MBR_DEVICE_SESSION', '오래 쓰지 않은 웹 기기 삭제 (토큰은 계열마다 따로 봄)', 'MBR_RETENTION_PURGE', 'MEMBER_POLICY.REFRESH_TOKEN_FAMILY_RETENTION_PERIOD', f"DEVICE_SESSION_TYPE_CD = 'DEVICE' AND SALES_CHANNEL_CD IN ('PC', 'MOBILE_WEB') AND LAST_ACCESSED_AT < NOW(6) - INTERVAL {P('MEMBER_POLICY','REFRESH_TOKEN_FAMILY_RETENTION_PERIOD')} DAY"),
 ('MBR_MEMBER', '탈퇴 회원의 재가입 판별 해시 비움', 'MBR_PII_PURGE', '행마다 제한 만료일', "MEMBER_STATUS_CD = 'WITHDRAWN' AND REJOIN_CHECK_CI_HASH IS NOT NULL AND REJOIN_BENEFIT_RESTRICTION_END_DT < CURDATE()"),
 ('MBR_MEMBER_GRADE_CHANGE_HIST', '등급 변경 이력 삭제 (수동 등급 회원은 남김)', 'MBR_PII_PURGE', '3년', 'CHANGED_AT < NOW(6) - INTERVAL 3 YEAR'),
 ('ORD_ORDER_DETAIL', '주문 개인정보 비움', 'ORD_PII_PURGE', '행마다 만료일 (거래 5년)', 'PII_RETENTION_END_DT < CURDATE() AND PII_PURGED_AT IS NULL'),
 ('DLV_SHIPMENT', '출고 개인정보 비움', 'ORD_PII_PURGE', '행마다 만료일', 'PII_RETENTION_END_DT < CURDATE() AND PII_PURGED_AT IS NULL'),
 ('ORD_ORDER', '10년 지난 주문과 딸린 행 삭제 (매월)', 'ORD_TEN_YEAR_PURGE', '10년', 'ORDERED_AT < CURDATE() - INTERVAL 10 YEAR'),
 ('PAY_PAYMENT', '결제 요청 IP 비움', 'ORD_REQUEST_IP_PURGE', 'PAYMENT_POLICY.PAYMENT_REQUEST_IP_RETENTION_PERIOD', f"PAYMENT_REQUEST_IP IS NOT NULL AND CREATED_AT < CURDATE() - INTERVAL {P('PAYMENT_POLICY','PAYMENT_REQUEST_IP_RETENTION_PERIOD')} MONTH"),
 ('PAY_PG_WEBHOOK_INBOX', '처리한 웹훅 삭제', 'PAY_WEBHOOK_INBOX_PURGE', 'PAYMENT_POLICY.WEBHOOK_INBOX_RETENTION_PERIOD', f"WEBHOOK_PROCESSING_STATUS_CD IN ('APPLIED', 'IGNORED', 'SIGNATURE_INVALID') AND RECEIVED_AT < CURDATE() - INTERVAL {P('PAYMENT_POLICY','WEBHOOK_INBOX_RETENTION_PERIOD')} MONTH"),
 ('DLV_SHIPMENT_REQUEST', '출고 없이 취소된 요청 삭제', 'DLV_CANCELED_REQUEST_PURGE', '5년', "SHIPMENT_REQUEST_STATUS_CD = 'CANCELED' AND CANCELED_AT < CURDATE() - INTERVAL 5 YEAR"),
 ('INV_STOCK_COMMITMENT', '끝난 재고 확보와 이력 삭제', 'INV_COMMITMENT_PURGE', '5년', "COMMITTED_AT < CURDATE() - INTERVAL 5 YEAR AND STOCK_COMMITMENT_STATUS_CD = 'CLOSED'"),
 ('INV_STOCK_EXCEPTION', '끝난 재고 예외 삭제 (원장이 가리키면 남김)', 'INV_RETENTION_PURGE', '1년', "STOCK_EXCEPTION_STATUS_CD <> 'CHECKING' AND PROCESSED_AT < CURDATE() - INTERVAL 1 YEAR"),
 ('INV_RECONCILIATION_RUN', '재고 대사 실행 삭제', 'INV_RETENTION_PURGE', '5년', 'RECONCILIATION_DT < CURDATE() - INTERVAL 5 YEAR'),
 ('INV_INBOUND_PLAN', '닫힌 입고 예정 삭제 (가리키는 행이 있으면 남김)', 'INV_RETENTION_PURGE', '5년', 'CLOSED_AT < CURDATE() - INTERVAL 5 YEAR'),
 ('SYS_AI_RUN', 'AI 질문과 답 비움', 'SYS_AI_RETENTION_PURGE', 'AI_POLICY.CONTENT_RETENTION_PERIOD (행마다 만료일)', 'PII_RETENTION_END_DT < CURDATE() AND PII_PURGED_AT IS NULL'),
]
def count_sql(t, c): return f'SELECT COUNT(*) FROM (SELECT 1 FROM {t} WHERE {c} LIMIT {CAP + 1}) z'


def main():
    con, envf = sys.argv[1:3]
    env = dict(re.findall(r'^(\w+)=(.*)$', open(envf, encoding='utf-8').read(), re.M)); db = env.get('MYSQL_DATABASE', 'shop')
    def run(sql):
        t = time.time()
        r = subprocess.run(['docker', 'exec', '-i', '-e', 'MYSQL_PWD=' + env['MYSQL_PASSWORD'], con, 'mysql', '-u' + env['MYSQL_USER'], '--batch', '--default-character-set=utf8mb4', db],
                           input=f'SET SESSION TRANSACTION READ ONLY; SET SESSION max_execution_time = 60000; SELECT NOW(6) AS A INTO @a; {sql};\nSELECT CONCAT("#MS ", TIMESTAMPDIFF(MICROSECOND, @a, NOW(6)) DIV 1000) AS "";', capture_output=True, text=True)
        out = r.stdout.strip().split('\n'); ms = next((l[4:] for l in out if l.startswith('#MS')), '?')
        return [l.split('\t') for l in out if l and not l.startswith('#MS')], ms, r.stderr.strip()[:200]
    if '--purge' not in sys.argv:
        for name, priv, sql in SIZE:
            rows, ms, err = run(sql); print(f'\n[{name}] 권한 {priv}, {ms}ms' + (f'  오류: {err}' if err else ''))
            for r in rows[:8]: print('   ', ' | '.join(r))
    else:
        for t, what, job, keep, c in PURGE:
            rows, ms, err = run(count_sql(t, c)); n = rows[-1][0] if rows and not err else '오류'
            line = f'{t}: {what} [{job}] {n}행 {ms}ms' + (f'  {err}' if err else '')
            if '--explain' in sys.argv:
                e, _m, _e = run('EXPLAIN ' + count_sql(t, c)); h = e[0] if e else []
                for x in e[1:]:
                    d = dict(zip(h, x))
                    if d.get('table') == t: line += f"  | {d['type']} {d['key']} 예상 {d['rows']}행"
            print(line)
if __name__ == '__main__': main()
