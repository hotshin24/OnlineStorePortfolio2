-- V315__scm_settlement_job_seed.sql: 정산 배치 작업 6개의 행
-- tools/pdfgen/sou/seed_p4.py가 단일 출처에서 만든다. 손으로 고치지 않는다.
-- 근거: WC-51 A, BT-49 A. 작업의 서버 코드(20번)와 같은 판에 넣는다. 코드 없이 행만 있으면 배치 시험이 실패한다.
-- 사용 안 함으로 넣고 준비된 작업부터 화면에서 켠다. 상태 변경 일시를 비워 멈춘 작업 알림(24시간)이 가지 않는다.

SET NAMES utf8mb4;

INSERT INTO SYS_BATCH_JOB (BATCH_JOB_ID, JOB_CD, JOB_NM, JOB_DESC, OWNER_DOMAIN_CD, EXECUTION_MEANS_CD, USE_YN, STOP_REASON_CN, EXECUTION_LIMIT_MINUTE_CNT, NO_PROGRESS_LIMIT_MINUTE_CNT, SCHEDULE_DESC, EXPECTED_INTERVAL_MINUTE_CNT, ONCE_PER_BASE_DATE_YN, AUTO_RETRY_CNT, AUTO_RETRY_INTERVAL_MINUTE_CNT, PII_PURGE_YN, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(130, 'SCM_SETTLEMENT_REVENUE', '정산 매출 인식 (배송 완료·취소·반품 사건을 매출 인식 원장으로, 운임 배분)', '정산 매출 인식 (배송 완료·취소·반품 사건을 매출 인식 원장으로, 운임 배분) (정산 WC-19 C, WC-31 A, WC-51 A, WC-62 A, WC-63 B, BT-49 A)', 'SCM', 'APPLICATION', 'N', '정산 서버가 준비되기 전이라 켜지 않음', 60, 10, '매일 02:30', 1440, 'Y', 0, NULL, 'N', 'SYSTEM', 'FLYWAY:V315'),
(131, 'SCM_SETTLEMENT_PG_RECON', 'PG 정산 자료 수집·대사 (건별 내역·지급 합계 ↔ 결제·취소)', 'PG 정산 자료 수집·대사 (건별 내역·지급 합계 ↔ 결제·취소) (정산 WC-24 A, WC-25 A, WC-27 A, WC-51 A, BT-49 A)', 'SCM', 'APPLICATION', 'N', '정산 서버가 준비되기 전이라 켜지 않음', 60, 10, '매일 05:00', 1440, 'Y', 2, 15, 'N', 'SYSTEM', 'FLYWAY:V315'),
(132, 'SCM_SETTLEMENT_BANK_RECON', '회사 계좌 거래 대사 (PG 지급·이체 참조 번호 ↔ 계좌 거래)', '회사 계좌 거래 대사 (PG 지급·이체 참조 번호 ↔ 계좌 거래) (정산 WC-36 A, WC-51 A, 결제 PYC-212 A, BT-49 A)', 'SCM', 'APPLICATION', 'N', '정산 서버가 준비되기 전이라 켜지 않음', 60, 10, '매일 06:30', 1440, 'Y', 2, 15, 'N', 'SYSTEM', 'FLYWAY:V315'),
(133, 'SCM_SETTLEMENT_DAILY_CHECK', '정산 매일 검증 (값 참조 대상, 원장 합계, 마감 달 변경 없음)', '정산 매일 검증 (값 참조 대상, 원장 합계, 마감 달 변경 없음) (정산 WC-51 A, 재고 IC-528 A, BT-49 A)', 'SCM', 'APPLICATION', 'N', '정산 서버가 준비되기 전이라 켜지 않음', 60, 10, '매일 07:00', 1440, 'Y', 0, NULL, 'N', 'SYSTEM', 'FLYWAY:V315'),
(134, 'SCM_SETTLEMENT_MONTHLY', '정산 월 집계·마감 준비 (월 매출·원가·부가세·잔액, 가마감)', '정산 월 집계·마감 준비 (월 매출·원가·부가세·잔액, 가마감) (정산 WC-38 A, WC-43 A, WC-45 A, WC-51 A, WC-60 A, BT-49 A)', 'SCM', 'APPLICATION', 'N', '정산 서버가 준비되기 전이라 켜지 않음', 120, 10, '매월 1일 05:30', 44640, 'Y', 0, NULL, 'N', 'SYSTEM', 'FLYWAY:V315'),
(135, 'SCM_SETTLEMENT_PURGE', '정산 보관 기한 정리 (장부 10년, 계좌 거래 내역)', '정산 보관 기한 정리 (장부 10년, 계좌 거래 내역) (정산 WC-49 A, WC-57 A, BT-49 A·BT-50 A)', 'SCM', 'DB_EVENT', 'N', '정산 서버가 준비되기 전이라 켜지 않음', 60, 10, '매월 1일 06:00', 44640, 'Y', 0, NULL, 'N', 'SYSTEM', 'FLYWAY:V315');
