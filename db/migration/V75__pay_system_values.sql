-- V75__pay_system_values.sql: 결제 2차가 쓰는 정책값 7개, 상태 이력 대상 2개
-- tools/pdfgen/pay/sysvals_p2.py가 단일 출처에서 만든다. 손으로 고치지 않는다.
-- 근거: PYC-230 A(50,000원, 30일), CM-55 A, 12-4 A, 11-2 A, 7-6 B, PYC-231 A, PYC-234 A, PYC-237 A

SET NAMES utf8mb4;

-- PAYMENT_POLICY 정책값
INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(102387, 1545, 'PAYMENT_POLICY', 'POINT_RESTORE_GRACE_DAYS', '복원 적립금 유예 기한', 'Restored Point Grace Days', '원본의 "기본 30일" (CM-55 A로 확정) (12-3 A, CM-55 A).', 190, 'Y', '30', 'DAY', 'INTEGER', NULL, NULL, 'SYSTEM', 'FLYWAY:V75'),
(102388, 1545, 'PAYMENT_POLICY', 'LEDGER_RETENTION', '적립금·예치금 원장 보관 기간', 'Point and Deposit Ledger Retention', '화면에서 고칠 수 없고 Flyway로만 바꾼다 (구현 IM-571 B). (12-4 A).', 200, 'N', '5', 'YEAR', 'INTEGER', NULL, NULL, 'SYSTEM', 'FLYWAY:V75'),
(102390, 1545, 'PAYMENT_POLICY', 'PG_API_LOG_RETENTION', 'PG 호출 로그 보관 기간', 'PG API Log Retention', '화면에서 고칠 수 없고 Flyway로만 바꾼다 (구현 IM-571 B). (11-2 A).', 220, 'N', '12', 'MONTH', 'INTEGER', NULL, NULL, 'SYSTEM', 'FLYWAY:V75'),
(102396, 1545, 'PAYMENT_POLICY', 'RECON_RETENTION', '대사 실행·불일치 보관 기간', 'Reconciliation Retention', '화면에서 고칠 수 없고 Flyway로만 바꾼다 (구현 IM-571 B). (11-2 A).', 280, 'N', '5', 'YEAR', 'INTEGER', NULL, NULL, 'SYSTEM', 'FLYWAY:V75'),
(102398, 1545, 'PAYMENT_POLICY', 'PG_PERF_AGG_RETENTION', 'PG 5분 성능 집계 보관 기간', 'PG 5-Minute Metric Retention', '화면에서 고칠 수 없고 Flyway로만 바꾼다 (구현 IM-571 B). (7-6 B).', 300, 'N', '3', 'YEAR', 'INTEGER', NULL, NULL, 'SYSTEM', 'FLYWAY:V75'),
(102436, 1545, 'PAYMENT_POLICY', 'ADMIN_GRANT_APPROVAL_LIMIT_AMT', '적립금 관리자 지급의 승인 기준 금액', 'Administrator Point Grant Approval Limit', '이번 금액과 최근 기간 동안 승인 없이 준 금액의 합계가 이 값을 넘으면 다른 관리자의 승인. 예치금은 금액과 무관하게 언제나 승인(AD-60) 화면에서 고칠 수 없고 Flyway로만 바꾼다 (구현 IM-571 B). (PYC-230 A).', 340, 'N', '50000', 'KRW', 'INTEGER', NULL, NULL, 'SYSTEM', 'FLYWAY:V75'),
(102437, 1545, 'PAYMENT_POLICY', 'ADMIN_GRANT_SUM_DAYS', '적립금 관리자 지급을 합하는 기간', 'Administrator Point Grant Sum Period', '회원으로 합한다. 합쳐진 계정에서 준 금액도 넣는다. (PYC-230 A).', 350, 'Y', '30', 'DAY', 'INTEGER', '1', '365', 'SYSTEM', 'FLYWAY:V75');

-- STATUS_HIST_TARGET 상태 이력 대상
INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(105236, 1581, 'STATUS_HIST_TARGET', 'PAY_RECONCILIATION_MISMATCH', '대사 불일치', 'Reconciliation Mismatch', '해결 상태 MISMATCH_RESOLUTION_STATUS_CD (결제 PYC-234 A, 해결 이력). 보관: 원래 행과 같이. 2차', 130, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V75'),
(105237, 1581, 'STATUS_HIST_TARGET', 'PAY_DEPOSIT_PAYOUT_REQUEST', '예치금 출금 요청', 'Deposit Payout Request', '출금 상태 PAYOUT_STATUS_CD (결제 PYC-231 A, 완료 뒤 되돌아온 이력 PYC-237 A). 보관: 원래 행과 같이. 2차', 140, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V75');
