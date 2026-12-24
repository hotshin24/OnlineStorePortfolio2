-- V35__sys_social_revoke_hourly.sql: 소셜 연결 폐기 재시도가 정한 대로 1시간마다 돌게 함 (구현 IM-929 A)
-- 손으로 쓴 파일. V13 시드가 이 작업을 "기준 일자당 한 번만"으로 넣어, 매시간 불려도 하루의 첫 실행 말고는 모두 건너뛰었다.
-- 그래서 두 번째와 세 번째 시도가 1시간 뒤가 아니라 하루 뒤, 이틀 뒤에 갔다. 시도 횟수(모두 3번)와 지우는 규칙은 그대로다.

UPDATE SYS_BATCH_JOB
   SET ONCE_PER_BASE_DATE_YN = 'N', UPDATED_BY_TYPE_CD = 'SYSTEM', UPDATED_BY = 'FLYWAY:V35', UPDATED_AT = NOW(6)
 WHERE JOB_CD = 'MBR_SOCIAL_TOKEN_REVOKE' AND ONCE_PER_BASE_DATE_YN = 'Y';
