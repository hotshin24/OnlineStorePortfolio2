-- V14__sys_batch_events.sql: 배치 이벤트 공통 프로시저와 DB 이벤트 작업 6개 (구현 결정 IM-209 A·IM-210 A, 수동 실행·재실행 인자 IM-433 A, 알림 보관 정리 IM-225 A, 회원 개인정보 파기·데이터 변경 로그 파티션 IM-239 A·IM-243 A, 배치 BT-1 A·BT-4 A·BT-18 A·BT-19 A·BT-22 A·BT-29 A·BT-30 A, MY-12 A)
-- 이 파일은 생성기 출력이 아니라 손으로 쓴 구현 파일이다 (ddl/gen.py는 V1~V12, ddl/seed.py는 V13).
-- 작업 행(SYS_BATCH_JOB)은 V13 시드에 있고, 실행 이력(SYS_BATCH_RUN)은 공통 프로시저가 쓴다. 행위자는 BATCH + 작업 코드 (BT-22 A).
-- 정책값은 공통코드(SYS_CODE)에서 읽는다 (구현 IM-571 B, SYS_POLICY_INT). 삭제에 쓰는 보관 기간은 화면에서 고칠 수 없고(ADMIN_VALUE_EDIT_YN = N) Flyway로만 바꾼다. 처음 값:
--   종료 세션 90일, 회수·종료 부여 행 1년, 권한 변경 이력 3년 (관리자 ADMIN_POLICY, AD-11 A·AD-15 A·AD-20 A)
--   인증번호 행 7일 (시스템 SYSTEM_POLICY VERIFICATION_ROW_RETENTION, SY-19 A)
--   알림 발송 행은 행마다 채운 보관 기한 일시(RETAIN_UNTIL_AT, 결과 확정 + 알림 종류 보관 개월, NT-23 A)를 따른다
--   접속 기록 3년, 관리자 작업 로그 3년, 데이터 변경 로그 3년, 외부 인증 연동 로그 1년 (기록한 달의 말일부터, SY-11 A·SY-43 A·C-261 A·BT-30 A, 작업 로그는 구현 IM-215 A, 변경 로그는 IM-239 A로 더함)
--   재가입 판별 해시는 재가입 신규 혜택 제한 만료일 다음 날부터 지운다 (회원 28-2, C-100 A·C-140 A)

DELIMITER $$

-- 정책값 읽기 (구현 IM-571 B): 그룹·키의 ATTR1_VAL. 행이 없거나 값이 비면 오류로 알려 그 작업을 실패로 끝낸다(기본값으로 지우지 않는다).
-- 함수가 아니라 프로시저인 이유: binlog를 켠 서버에서 앱 계정은 저장 함수를 만들 수 없다 (MySQL 오류 1419)
CREATE PROCEDURE SYS_POLICY_TEXT(IN p_group VARCHAR(50), IN p_code VARCHAR(50), OUT p_val VARCHAR(200))
BEGIN
  DECLARE v_msg VARCHAR(128);
  SET p_val = (SELECT c.ATTR1_VAL FROM SYS_CODE c WHERE c.CODE_GROUP_CD = p_group COLLATE utf8mb4_bin AND c.CODE_CD = p_code COLLATE utf8mb4_bin);
  IF p_val IS NULL THEN
    SET v_msg = CONCAT('policy value missing: ', p_group, '.', p_code);
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = v_msg;
  END IF;
END$$
CREATE PROCEDURE SYS_POLICY_INT(IN p_group VARCHAR(50), IN p_code VARCHAR(50), OUT p_val INT)
BEGIN
  DECLARE v_text VARCHAR(200);
  DECLARE v_msg VARCHAR(128);
  SET p_val = NULL;
  CALL SYS_POLICY_TEXT(p_group, p_code, v_text);
  IF v_text NOT REGEXP '^[0-9]{1,9}$' THEN
    SET v_msg = CONCAT('policy value not an integer: ', p_group, '.', p_code);
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = v_msg;
  END IF;
  SET p_val = v_text;
END$$

-- 실행 시작 (BT-18 A): 작업 사용 중지·GET_LOCK 실패·같은 기준 일자 실행이 이미 있음·이미 재실행된 실행이면 건너뜀 행만 남기고 p_run_id = NULL.
-- 실행 계기·실행 관리자·원래 실행은 수동 실행·재실행 API가 넘긴다 (배치 BT-57 A, 구현 IM-433 A). 정기 이벤트는 ('SCHEDULED', NULL, …, NULL).
-- 재실행 차수 = 원래 실행 차수 + 1 (BT-15 A). 기준 일자는 오늘 이후면 거부한다 (BT-57 A)
CREATE PROCEDURE SYS_BATCH_RUN_START(IN p_job_cd VARCHAR(50), IN p_base_dt DATE, IN p_trigger VARCHAR(20), IN p_admin BIGINT,
                                     IN p_rerun_of BIGINT, OUT p_run_id BIGINT)
BEGIN
  DECLARE v_job_id BIGINT DEFAULT NULL;
  DECLARE v_use CHAR(1);
  DECLARE v_once CHAR(1);
  DECLARE v_trigger VARCHAR(20) DEFAULT COALESCE(p_trigger, 'SCHEDULED');
  DECLARE v_attempt INT DEFAULT 1;
  DECLARE v_skip VARCHAR(200) DEFAULT NULL;
  DECLARE v_locked INT DEFAULT 0;
  DECLARE v_dup INT DEFAULT 0;
  DECLARE CONTINUE HANDLER FOR 1062 SET v_dup = 1;
  SET p_run_id = NULL;
  SELECT BATCH_JOB_ID, USE_YN, ONCE_PER_BASE_DATE_YN INTO v_job_id, v_use, v_once
    FROM SYS_BATCH_JOB WHERE JOB_CD = p_job_cd AND DELETED_AT IS NULL;
  IF v_job_id IS NULL THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'batch job row missing';
  END IF;
  IF p_base_dt IS NOT NULL AND p_base_dt > CURDATE() THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'batch base date after today';
  END IF;
  IF p_rerun_of IS NOT NULL THEN
    SET v_attempt = NULL;
    SELECT ATTEMPT_SN + 1 INTO v_attempt FROM SYS_BATCH_RUN WHERE BATCH_RUN_ID = p_rerun_of AND BATCH_JOB_ID = v_job_id;
    IF v_attempt IS NULL THEN
      SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'rerun target missing';
    END IF;
  END IF;
  IF v_use <> 'Y' THEN
    SET v_skip = '작업 사용 중지 (USE_YN = N)';
  ELSEIF GET_LOCK(CONCAT('BAT:', p_job_cd), 0) <> 1 THEN
    SET v_skip = '다른 실행이 잠금을 쥐고 있음 (GET_LOCK)';
  ELSE
    SET v_locked = 1;
    IF p_rerun_of IS NOT NULL AND EXISTS (SELECT 1 FROM SYS_BATCH_RUN WHERE RERUN_OF_BATCH_RUN_ID = p_rerun_of AND BATCH_JOB_ID = v_job_id AND BATCH_RUN_STATUS_CD <> 'SKIPPED') THEN
      SET v_skip = '이미 재실행된 실행 (구현 IM-434 A)';
    ELSE
      INSERT INTO SYS_BATCH_RUN (BATCH_JOB_ID, BATCH_RUN_STATUS_CD, STARTED_AT, LAST_PROGRESS_AT, EXECUTION_TRIGGER_CD, EXECUTED_BY_ADMIN_USER_ID,
             RERUN_OF_BATCH_RUN_ID, ATTEMPT_SN, BASE_DT, ONCE_PER_BASE_DATE_YN, EXECUTION_SERVER_NM, CREATED_BY_TYPE_CD, CREATED_BY)
      VALUES (v_job_id, 'RUNNING', NOW(6), NOW(6), v_trigger, p_admin, p_rerun_of, v_attempt, p_base_dt, v_once, 'DB_EVENT', 'BATCH', p_job_cd);
      IF v_dup = 1 THEN
        SET v_skip = '같은 기준 일자 실행이 이미 있음 (BT-14 A)';
      ELSE
        SET p_run_id = LAST_INSERT_ID();
      END IF;
    END IF;
  END IF;
  IF v_skip IS NOT NULL THEN
    IF v_locked = 1 THEN
      DO RELEASE_LOCK(CONCAT('BAT:', p_job_cd));
    END IF;
    INSERT INTO SYS_BATCH_RUN (BATCH_JOB_ID, BATCH_RUN_STATUS_CD, STARTED_AT, ENDED_AT, LAST_PROGRESS_AT, EXECUTION_TRIGGER_CD, EXECUTED_BY_ADMIN_USER_ID,
           RERUN_OF_BATCH_RUN_ID, ATTEMPT_SN, BASE_DT, ONCE_PER_BASE_DATE_YN, ERROR_SUMMARY_CN, EXECUTION_SERVER_NM, CREATED_BY_TYPE_CD, CREATED_BY)
    VALUES (v_job_id, 'SKIPPED', NOW(6), NOW(6), NOW(6), v_trigger, p_admin, p_rerun_of, v_attempt, p_base_dt, v_once, v_skip, 'DB_EVENT', 'BATCH', p_job_cd);
  END IF;
END$$

-- 진행 (BT-8 A): 처리한 건수를 대상·성공에 더하고 마지막 진행 일시
CREATE PROCEDURE SYS_BATCH_RUN_PROGRESS(IN p_run_id BIGINT, IN p_cnt INT)
BEGIN
  UPDATE SYS_BATCH_RUN r JOIN SYS_BATCH_JOB j ON j.BATCH_JOB_ID = r.BATCH_JOB_ID
     SET r.LAST_PROGRESS_AT = NOW(6), r.TARGET_CNT = r.TARGET_CNT + p_cnt, r.SUCCESS_CNT = r.SUCCESS_CNT + p_cnt,
         r.UPDATED_BY_TYPE_CD = 'BATCH', r.UPDATED_BY = j.JOB_CD, r.UPDATED_AT = NOW(6)
   WHERE r.BATCH_RUN_ID = p_run_id AND r.BATCH_RUN_STATUS_CD = 'RUNNING';
END$$

-- 끝 (BT-18 A, BT-29 A): 오류 문구의 따옴표 안 값을 ?로 바꾸고 1,000자로 자른다. 결과 요약 JSON. 잠금을 푼다
CREATE PROCEDURE SYS_BATCH_RUN_END(IN p_run_id BIGINT, IN p_status VARCHAR(20), IN p_error TEXT, IN p_summary JSON)
BEGIN
  DECLARE v_job_cd VARCHAR(50) DEFAULT NULL;
  SELECT j.JOB_CD INTO v_job_cd FROM SYS_BATCH_RUN r JOIN SYS_BATCH_JOB j ON j.BATCH_JOB_ID = r.BATCH_JOB_ID WHERE r.BATCH_RUN_ID = p_run_id;
  UPDATE SYS_BATCH_RUN
     SET BATCH_RUN_STATUS_CD = p_status, ENDED_AT = NOW(6), LAST_PROGRESS_AT = NOW(6),
         ERROR_SUMMARY_CN = LEFT(REGEXP_REPLACE(REGEXP_REPLACE(p_error, '''[^'']*''', '?'), '"[^"]*"', '?'), 1000),
         RESULT_SUMMARY_JSON = p_summary, UPDATED_BY_TYPE_CD = 'BATCH', UPDATED_BY = v_job_cd, UPDATED_AT = NOW(6)
   WHERE BATCH_RUN_ID = p_run_id AND BATCH_RUN_STATUS_CD = 'RUNNING';
  IF v_job_cd IS NOT NULL THEN
    DO RELEASE_LOCK(CONCAT('BAT:', v_job_cd));
  END IF;
END$$

-- 관리자 세션·부여 행·권한 이력 정리 SYS_ADMIN_RETENTION_PURGE (매일 04:40, AD-11 A, AD-14 A, AD-15 A, AD-20 A). 1,000행씩 나눠 지운다 (11-3)
CREATE PROCEDURE SYS_ADMIN_RETENTION_PURGE_RUN(IN p_trigger VARCHAR(20), IN p_admin BIGINT, IN p_base_dt DATE, IN p_rerun_of BIGINT)
BEGIN
  DECLARE v_run BIGINT DEFAULT NULL;
  DECLARE n INT DEFAULT 0;
  DECLARE v_sessions INT DEFAULT 0;
  DECLARE v_roles INT DEFAULT 0;
  DECLARE v_scopes INT DEFAULT 0;
  DECLARE v_hists INT DEFAULT 0;
  DECLARE k_session, k_grant, k_hist INT;
  DECLARE EXIT HANDLER FOR SQLEXCEPTION
  BEGIN
    GET DIAGNOSTICS CONDITION 1 @bat_errno = MYSQL_ERRNO, @bat_msg = MESSAGE_TEXT;
    CALL SYS_BATCH_RUN_END(v_run, 'FAILED', CONCAT(@bat_errno, ': ', @bat_msg), NULL);
  END;
  CALL SYS_BATCH_RUN_START('SYS_ADMIN_RETENTION_PURGE', COALESCE(p_base_dt, CURDATE()), p_trigger, p_admin, p_rerun_of, v_run);
  IF v_run IS NOT NULL THEN
    CALL SYS_POLICY_INT('ADMIN_POLICY', 'ENDED_SESSION_RETENTION_PERIOD', k_session);
    CALL SYS_POLICY_INT('ADMIN_POLICY', 'REVOKED_GRANT_RETENTION_PERIOD', k_grant);
    CALL SYS_POLICY_INT('ADMIN_POLICY', 'ACCESS_RIGHT_CHANGE_HIST_RETENTION_PERIOD', k_hist);
    REPEAT
      DELETE FROM SYS_ADMIN_SESSION WHERE ENDED_AT < NOW(6) - INTERVAL k_session DAY LIMIT 1000;
      SET n = ROW_COUNT(); SET v_sessions = v_sessions + n; CALL SYS_BATCH_RUN_PROGRESS(v_run, n);
    UNTIL n < 1000 END REPEAT;
    REPEAT
      DELETE FROM SYS_ADMIN_USER_ROLE
       WHERE (REVOKED_AT IS NOT NULL AND REVOKED_AT < NOW(6) - INTERVAL k_grant YEAR) OR (REVOKED_AT IS NULL AND VALID_TO_AT < NOW(6) - INTERVAL k_grant YEAR) LIMIT 1000;
      SET n = ROW_COUNT(); SET v_roles = v_roles + n; CALL SYS_BATCH_RUN_PROGRESS(v_run, n);
    UNTIL n < 1000 END REPEAT;
    REPEAT
      DELETE FROM SYS_ADMIN_USER_SCOPE
       WHERE (REVOKED_AT IS NOT NULL AND REVOKED_AT < NOW(6) - INTERVAL k_grant YEAR) OR (REVOKED_AT IS NULL AND VALID_TO_AT < NOW(6) - INTERVAL k_grant YEAR) LIMIT 1000;
      SET n = ROW_COUNT(); SET v_scopes = v_scopes + n; CALL SYS_BATCH_RUN_PROGRESS(v_run, n);
    UNTIL n < 1000 END REPEAT;
    REPEAT
      DELETE FROM SYS_ADMIN_ACCESS_RIGHT_CHANGE_HIST WHERE PROCESSED_AT < NOW(6) - INTERVAL k_hist YEAR LIMIT 1000;
      SET n = ROW_COUNT(); SET v_hists = v_hists + n; CALL SYS_BATCH_RUN_PROGRESS(v_run, n);
    UNTIL n < 1000 END REPEAT;
    CALL SYS_BATCH_RUN_END(v_run, 'SUCCEEDED', NULL,
         JSON_OBJECT('sessions', v_sessions, 'userRoles', v_roles, 'userScopes', v_scopes, 'permissionChangeHists', v_hists));
  END IF;
END$$

-- 퇴사 관리자 연락처 파기 SYS_ADMIN_RETIRED_PII_PURGE (매일 03:35, AD-7 A, AD-27 A): 파기 예정일이 지난 퇴사 계정의 휴대폰·이메일 암호문·해시 NULL
CREATE PROCEDURE SYS_ADMIN_RETIRED_PII_PURGE_RUN(IN p_trigger VARCHAR(20), IN p_admin BIGINT, IN p_base_dt DATE, IN p_rerun_of BIGINT)
BEGIN
  DECLARE v_run BIGINT DEFAULT NULL;
  DECLARE n INT DEFAULT 0;
  DECLARE v_users INT DEFAULT 0;
  DECLARE EXIT HANDLER FOR SQLEXCEPTION
  BEGIN
    GET DIAGNOSTICS CONDITION 1 @bat_errno = MYSQL_ERRNO, @bat_msg = MESSAGE_TEXT;
    CALL SYS_BATCH_RUN_END(v_run, 'FAILED', CONCAT(@bat_errno, ': ', @bat_msg), NULL);
  END;
  CALL SYS_BATCH_RUN_START('SYS_ADMIN_RETIRED_PII_PURGE', COALESCE(p_base_dt, CURDATE()), p_trigger, p_admin, p_rerun_of, v_run);
  IF v_run IS NOT NULL THEN
    REPEAT
      UPDATE SYS_ADMIN_USER
         SET MOBILE_PHONE_NUMBER_ENC = NULL, MOBILE_PHONE_NUMBER_HASH = NULL, EMAIL_ENC = NULL, EMAIL_HASH = NULL, PII_PURGED_AT = NOW(6),
             UPDATED_BY_TYPE_CD = 'BATCH', UPDATED_BY = 'SYS_ADMIN_RETIRED_PII_PURGE', UPDATED_AT = NOW(6)
       WHERE ADMIN_USER_STATUS_CD = 'RETIRED' AND PII_RETENTION_END_DT < CURDATE() AND PII_PURGED_AT IS NULL LIMIT 1000;
      SET n = ROW_COUNT(); SET v_users = v_users + n; CALL SYS_BATCH_RUN_PROGRESS(v_run, n);
    UNTIL n < 1000 END REPEAT;
    CALL SYS_BATCH_RUN_END(v_run, 'SUCCEEDED', NULL, JSON_OBJECT('purgedUsers', v_users));
  END IF;
END$$

-- 회원 개인정보 파기 MBR_PII_PURGE (매일 03:30, 선행 7·11, 구현 IM-243 A): 재가입 판별 해시, 등급 변경 이력 3년, 탈퇴 확정 + 5년 지난 동의 행(C-305 C).
-- 만료일 당일까지 제한하고 다음 날부터 지운다 (C-140 A). 법정대리인 동의 등 다른 파기 단계는 그 테이블이 생길 때 더한다
CREATE PROCEDURE MBR_PII_PURGE_RUN(IN p_trigger VARCHAR(20), IN p_admin BIGINT, IN p_base_dt DATE, IN p_rerun_of BIGINT)
BEGIN
  DECLARE v_run BIGINT DEFAULT NULL;
  DECLARE n INT DEFAULT 0;
  DECLARE v_rejoin INT DEFAULT 0;
  DECLARE v_grade INT DEFAULT 0;
  DECLARE v_consent INT DEFAULT 0;
  DECLARE EXIT HANDLER FOR SQLEXCEPTION
  BEGIN
    GET DIAGNOSTICS CONDITION 1 @bat_errno = MYSQL_ERRNO, @bat_msg = MESSAGE_TEXT;
    CALL SYS_BATCH_RUN_END(v_run, 'FAILED', CONCAT(@bat_errno, ': ', @bat_msg), NULL);
  END;
  CALL SYS_BATCH_RUN_START('MBR_PII_PURGE', COALESCE(p_base_dt, CURDATE()), p_trigger, p_admin, p_rerun_of, v_run);
  IF v_run IS NOT NULL THEN
    REPEAT
      UPDATE MBR_MEMBER
         SET REJOIN_CHECK_CI_HASH = NULL, UPDATED_BY_TYPE_CD = 'BATCH', UPDATED_BY = 'MBR_PII_PURGE', UPDATED_AT = NOW(6)
       WHERE MEMBER_STATUS_CD = 'WITHDRAWN' AND REJOIN_CHECK_CI_HASH IS NOT NULL AND REJOIN_BENEFIT_RESTRICTION_END_DT < CURDATE() LIMIT 1000;
      SET n = ROW_COUNT(); SET v_rejoin = v_rejoin + n; CALL SYS_BATCH_RUN_PROGRESS(v_run, n);
    UNTIL n < 1000 END REPEAT;
    -- 등급 변경 이력 3년 (C-167 B, C-235 B, 구현 IM-671 A). 수동 등급이 살아 있는 회원의 행은 되돌릴 등급을 찾아야 해서 남긴다
    REPEAT
      DELETE FROM MBR_MEMBER_GRADE_CHANGE_HIST
       WHERE CHANGED_AT < NOW(6) - INTERVAL 3 YEAR
         AND MEMBER_ID NOT IN (SELECT MEMBER_ID FROM MBR_MEMBER WHERE MANUAL_GRADE_YN = 'Y') LIMIT 1000;
      SET n = ROW_COUNT(); SET v_grade = v_grade + n; CALL SYS_BATCH_RUN_PROGRESS(v_run, n);
    UNTIL n < 1000 END REPEAT;
    -- 동의 행: 탈퇴 확정 + 5년 (28-13 C, C-118 A, C-305 C). 탈퇴 때 비우지 못한 주문의 체형 동의 참조가 남아 있으면 그 행은 남긴다 (OC-268 A)
    REPEAT
      DELETE FROM MBR_CONSENT
       WHERE MEMBER_ID IN (SELECT MEMBER_ID FROM MBR_MEMBER WHERE MEMBER_STATUS_CD = 'WITHDRAWN' AND WITHDRAWN_AT < CURDATE() - INTERVAL 5 YEAR)
         AND NOT EXISTS (SELECT 1 FROM ORD_MEMBER_ORDER_DETAIL o WHERE o.ORDER_BODY_CONSENT_ID = MBR_CONSENT.CONSENT_ID) LIMIT 1000;
      SET n = ROW_COUNT(); SET v_consent = v_consent + n; CALL SYS_BATCH_RUN_PROGRESS(v_run, n);
    UNTIL n < 1000 END REPEAT;
    CALL SYS_BATCH_RUN_END(v_run, 'SUCCEEDED', NULL, JSON_OBJECT('rejoinCiHashCleared', v_rejoin, 'gradeChangeHists', v_grade, 'consents', v_consent));
  END IF;
END$$

-- 시스템 보관 기한 정리 SYS_RETENTION_PURGE (매일 04:55, SY-19 A, BT-32 A, IM-210 A): 인증번호 7일, 탈퇴 회원의 상태 이력(탈퇴 확정 + 3년, SY-73 A),
-- 승인 전에 지운 스타일의 상태 이력(삭제 + 1년, SY-74 A. 승인 전에는 컬러·SKU 이력이 생기지 않는다). 나머지 대상의 이력은 원래 행을 지우는 작업이 함께 지운다.
-- 분리 보관은 파기 예정일이 지난 행을 지운다 (SY-13 A, SY-80 A)
CREATE PROCEDURE SYS_RETENTION_PURGE_RUN(IN p_trigger VARCHAR(20), IN p_admin BIGINT, IN p_base_dt DATE, IN p_rerun_of BIGINT)
BEGIN
  DECLARE v_run BIGINT DEFAULT NULL;
  DECLARE n INT DEFAULT 0;
  DECLARE v_codes INT DEFAULT 0;
  DECLARE v_members INT DEFAULT 0;
  DECLARE v_styles INT DEFAULT 0;
  DECLARE v_archives INT DEFAULT 0;
  DECLARE k_code INT;
  DECLARE k_member INT;
  DECLARE EXIT HANDLER FOR SQLEXCEPTION
  BEGIN
    GET DIAGNOSTICS CONDITION 1 @bat_errno = MYSQL_ERRNO, @bat_msg = MESSAGE_TEXT;
    CALL SYS_BATCH_RUN_END(v_run, 'FAILED', CONCAT(@bat_errno, ': ', @bat_msg), NULL);
  END;
  CALL SYS_BATCH_RUN_START('SYS_RETENTION_PURGE', COALESCE(p_base_dt, CURDATE()), p_trigger, p_admin, p_rerun_of, v_run);
  IF v_run IS NOT NULL THEN
    CALL SYS_POLICY_INT('SYSTEM_POLICY', 'VERIFICATION_CODE_RETENTION_PERIOD', k_code);
    REPEAT
      DELETE FROM SYS_VERIFICATION_CODE WHERE COALESCE(VERIFIED_AT, INVALIDATED_AT, EXPIRES_AT) < NOW(6) - INTERVAL k_code DAY LIMIT 1000;
      SET n = ROW_COUNT(); SET v_codes = v_codes + n; CALL SYS_BATCH_RUN_PROGRESS(v_run, n);
    UNTIL n < 1000 END REPEAT;
    CALL SYS_POLICY_INT('SYSTEM_POLICY', 'MEMBER_STATUS_HIST_RETENTION_PERIOD', k_member);
    REPEAT
      DELETE FROM SYS_STATUS_HIST
       WHERE TARGET_TABLE_NM = 'MBR_MEMBER'
         AND TARGET_ROW_ID IN (SELECT MEMBER_ID FROM MBR_MEMBER WHERE MEMBER_STATUS_CD = 'WITHDRAWN' AND WITHDRAWN_AT < CURDATE() - INTERVAL k_member YEAR) LIMIT 1000;
      SET n = ROW_COUNT(); SET v_members = v_members + n; CALL SYS_BATCH_RUN_PROGRESS(v_run, n);
    UNTIL n < 1000 END REPEAT;
    REPEAT
      DELETE FROM SYS_STATUS_HIST
       WHERE TARGET_TABLE_NM = 'PRD_STYLE'
         AND TARGET_ROW_ID IN (SELECT SOURCE_ROW_ID FROM SYS_RETIRED_KEY WHERE RETIRED_KEY_TYPE_CD = 'STYLE_NO' AND SOURCE_TABLE_NM = 'PRD_STYLE'
                              AND RETIREMENT_REASON_CD = 'PRE_APPROVAL_DELETE' AND CREATED_AT < CURDATE() - INTERVAL 1 YEAR) LIMIT 1000;
      SET n = ROW_COUNT(); SET v_styles = v_styles + n; CALL SYS_BATCH_RUN_PROGRESS(v_run, n);
    UNTIL n < 1000 END REPEAT;
    REPEAT
      DELETE FROM SYS_PII_ARCHIVE WHERE PII_RETENTION_END_DT < CURDATE() LIMIT 1000;
      SET n = ROW_COUNT(); SET v_archives = v_archives + n; CALL SYS_BATCH_RUN_PROGRESS(v_run, n);
    UNTIL n < 1000 END REPEAT;
    CALL SYS_BATCH_RUN_END(v_run, 'SUCCEEDED', NULL,
         JSON_OBJECT('verificationCodes', v_codes, 'memberStatusHists', v_members, 'deletedStyleStatusHists', v_styles, 'piiArchives', v_archives));
  END IF;
END$$

-- 알림 발송 보관 기한 정리 SYS_NOTIFICATION_PURGE (매일 04:50, NT-3 B, NT-23 A, 구현 IM-225 A): 같은 발송 키의 행이 모두 보관 기한을 넘었을 때 함께 지운다.
-- 결과가 끝나지 않은 행(보관 기한 NULL)이 하나라도 있는 발송 키는 남긴다. 대체 발송 자기 FK 때문에 시도 순번이 큰 행부터 지운다. 발송 키 500개씩
CREATE PROCEDURE SYS_NOTIFICATION_PURGE_RUN(IN p_trigger VARCHAR(20), IN p_admin BIGINT, IN p_base_dt DATE, IN p_rerun_of BIGINT)
BEGIN
  DECLARE v_run BIGINT DEFAULT NULL;
  DECLARE n INT DEFAULT 0;
  DECLARE v_keys INT DEFAULT 0;
  DECLARE v_rows INT DEFAULT 0;
  DECLARE EXIT HANDLER FOR SQLEXCEPTION
  BEGIN
    GET DIAGNOSTICS CONDITION 1 @bat_errno = MYSQL_ERRNO, @bat_msg = MESSAGE_TEXT;
    DROP TEMPORARY TABLE IF EXISTS tmp_ntf_purge_key;
    CALL SYS_BATCH_RUN_END(v_run, 'FAILED', CONCAT(@bat_errno, ': ', @bat_msg), NULL);
  END;
  CALL SYS_BATCH_RUN_START('SYS_NOTIFICATION_PURGE', COALESCE(p_base_dt, CURDATE()), p_trigger, p_admin, p_rerun_of, v_run);
  IF v_run IS NOT NULL THEN
    REPEAT
      DROP TEMPORARY TABLE IF EXISTS tmp_ntf_purge_key;
      CREATE TEMPORARY TABLE tmp_ntf_purge_key (SEND_KEY_VAL VARCHAR(200) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin PRIMARY KEY);
      INSERT INTO tmp_ntf_purge_key (SEND_KEY_VAL)
        SELECT SEND_KEY_VAL FROM SYS_NOTIFICATION_SEND
         GROUP BY SEND_KEY_VAL
        HAVING SUM(RETAIN_UNTIL_AT IS NULL OR RETAIN_UNTIL_AT >= NOW(6)) = 0
         LIMIT 500;
      SET n = ROW_COUNT(); SET v_keys = v_keys + n;
      DELETE FROM SYS_NOTIFICATION_SEND WHERE SEND_KEY_VAL IN (SELECT SEND_KEY_VAL FROM tmp_ntf_purge_key) ORDER BY SEND_ATTEMPT_SN DESC;
      SET v_rows = v_rows + ROW_COUNT(); CALL SYS_BATCH_RUN_PROGRESS(v_run, n);
    UNTIL n < 500 END REPEAT;
    DROP TEMPORARY TABLE IF EXISTS tmp_ntf_purge_key;
    CALL SYS_BATCH_RUN_END(v_run, 'SUCCEEDED', NULL, JSON_OBJECT('sendKeys', v_keys, 'sendRows', v_rows));
  END IF;
END$$

-- 테이블 하나의 월 파티션 추가·제거 (BT-19 A, BT-30 A, 회원 C-237 A): 이번 달 + 미리 만드는 개월 수(SYSTEM_POLICY PARTITION_PRECREATE_MONTHS, 3)까지 pmax를 나눠 더하고,
-- 파티션 달의 말일 + 보관 개월이 오늘보다 앞인 파티션을 지운다. 파티션 이름은 pYYYYMM (VALUES LESS THAN 다음 달 1일)
CREATE PROCEDURE SYS_PARTITION_MAINTAIN(IN p_table VARCHAR(64), IN p_keep_months INT, OUT p_added INT, OUT p_dropped INT)
BEGIN
  DECLARE v_last DATE DEFAULT NULL;
  DECLARE v_target DATE;
  DECLARE v_name VARCHAR(64);
  DECLARE k_ahead INT;
  CALL SYS_POLICY_INT('SYSTEM_POLICY', 'PARTITION_PRECREATE_MONTHS', k_ahead);
  SET p_added = 0, p_dropped = 0;
  SELECT MAX(STR_TO_DATE(CONCAT(SUBSTRING(PARTITION_NAME, 2), '01'), '%Y%m%d')) INTO v_last
    FROM information_schema.PARTITIONS
   WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = p_table AND PARTITION_NAME REGEXP '^p[0-9]{6}$';
  IF v_last IS NULL THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'no monthly partition';
  END IF;
  SET v_target = DATE_FORMAT(CURDATE(), '%Y-%m-01') + INTERVAL k_ahead MONTH;
  WHILE v_last < v_target DO
    SET v_last = v_last + INTERVAL 1 MONTH;
    SET @bat_sql = CONCAT('ALTER TABLE ', p_table, ' REORGANIZE PARTITION pmax INTO (PARTITION p', DATE_FORMAT(v_last, '%Y%m'),
                          ' VALUES LESS THAN (''', DATE_FORMAT(v_last + INTERVAL 1 MONTH, '%Y-%m-%d'), '''), PARTITION pmax VALUES LESS THAN (MAXVALUE))');
    PREPARE bat_stmt FROM @bat_sql;
    EXECUTE bat_stmt;
    DEALLOCATE PREPARE bat_stmt;
    SET p_added = p_added + 1;
  END WHILE;
  drop_loop: LOOP
    SET v_name = NULL;
    SELECT PARTITION_NAME INTO v_name FROM information_schema.PARTITIONS
     WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = p_table AND PARTITION_NAME REGEXP '^p[0-9]{6}$'
       AND LAST_DAY(STR_TO_DATE(CONCAT(SUBSTRING(PARTITION_NAME, 2), '01'), '%Y%m%d')) + INTERVAL p_keep_months MONTH < CURDATE()
     ORDER BY PARTITION_NAME LIMIT 1;
    IF v_name IS NULL THEN
      LEAVE drop_loop;
    END IF;
    SET @bat_sql = CONCAT('ALTER TABLE ', p_table, ' DROP PARTITION ', v_name);
    PREPARE bat_stmt FROM @bat_sql;
    EXECUTE bat_stmt;
    DEALLOCATE PREPARE bat_stmt;
    SET p_dropped = p_dropped + 1;
  END LOOP;
END$$

-- 월 파티션 추가·제거 PARTITION_MAINTENANCE (매월 1일 01:00, BT-19 A, BT-34 A): 1차 DDL의 월 파티션 테이블 4개 (관리자 작업 로그는 IM-215 A, 데이터 변경 로그는 IM-239 A). 대상 목록은 이 프로시저에 둔다
CREATE PROCEDURE PARTITION_MAINTENANCE_RUN(IN p_trigger VARCHAR(20), IN p_admin BIGINT, IN p_base_dt DATE, IN p_rerun_of BIGINT)
BEGIN
  DECLARE v_run BIGINT DEFAULT NULL;
  DECLARE a1 INT DEFAULT 0;
  DECLARE d1 INT DEFAULT 0;
  DECLARE a2 INT DEFAULT 0;
  DECLARE d2 INT DEFAULT 0;
  DECLARE a3 INT DEFAULT 0;
  DECLARE d3 INT DEFAULT 0;
  DECLARE a4 INT DEFAULT 0;
  DECLARE d4 INT DEFAULT 0;
  DECLARE a5 INT DEFAULT 0;
  DECLARE d5 INT DEFAULT 0;
  DECLARE k_pii, k_ext, k_act, k_chg INT;
  DECLARE EXIT HANDLER FOR SQLEXCEPTION
  BEGIN
    GET DIAGNOSTICS CONDITION 1 @bat_errno = MYSQL_ERRNO, @bat_msg = MESSAGE_TEXT;
    CALL SYS_BATCH_RUN_END(v_run, 'FAILED', CONCAT(@bat_errno, ': ', @bat_msg), NULL);
  END;
  CALL SYS_BATCH_RUN_START('PARTITION_MAINTENANCE', COALESCE(p_base_dt, CURDATE()), p_trigger, p_admin, p_rerun_of, v_run);
  IF v_run IS NOT NULL THEN
    CALL SYS_POLICY_INT('SYSTEM_POLICY', 'PII_ACCESS_LOG_RETENTION_PERIOD', k_pii);                 -- 년
    CALL SYS_POLICY_INT('PII_RETENTION_REASON', 'EXTERNAL_INTERFACE_LOG', k_ext);           -- 개월
    CALL SYS_POLICY_INT('SYSTEM_POLICY', 'ADMIN_ACTION_LOG_RETENTION_PERIOD', k_act);              -- 년
    CALL SYS_POLICY_INT('SYSTEM_POLICY', 'DATA_CHANGE_LOG_RETENTION_PERIOD', k_chg);               -- 년
    CALL SYS_PARTITION_MAINTAIN('SYS_PII_ACCESS_LOG', k_pii * 12, a1, d1);
    CALL SYS_BATCH_RUN_PROGRESS(v_run, a1 + d1);
    CALL SYS_PARTITION_MAINTAIN('MBR_EXTERNAL_IDENTITY_LOG', k_ext, a2, d2);
    CALL SYS_BATCH_RUN_PROGRESS(v_run, a2 + d2);
    CALL SYS_PARTITION_MAINTAIN('SYS_ADMIN_ACTION_LOG', k_act * 12, a3, d3);
    CALL SYS_BATCH_RUN_PROGRESS(v_run, a3 + d3);
    CALL SYS_PARTITION_MAINTAIN('SYS_DATA_CHANGE_LOG', k_chg * 12, a4, d4);
    CALL SYS_BATCH_RUN_PROGRESS(v_run, a4 + d4);
    CALL SYS_PARTITION_MAINTAIN('SYS_PII_ACCESS_LOG_SUBJECT', k_pii * 12, a5, d5);           -- 다운로드 대상 상세는 접속 기록과 같은 기간 (SY-11 A)
    CALL SYS_BATCH_RUN_PROGRESS(v_run, a5 + d5);
    CALL SYS_BATCH_RUN_END(v_run, 'SUCCEEDED', NULL,
         JSON_OBJECT('SYS_PII_ACCESS_LOG', JSON_OBJECT('added', a1, 'dropped', d1),
                     'MBR_EXTERNAL_IDENTITY_LOG', JSON_OBJECT('added', a2, 'dropped', d2),
                     'SYS_ADMIN_ACTION_LOG', JSON_OBJECT('added', a3, 'dropped', d3),
                     'SYS_DATA_CHANGE_LOG', JSON_OBJECT('added', a4, 'dropped', d4),
                     'SYS_PII_ACCESS_LOG_SUBJECT', JSON_OBJECT('added', a5, 'dropped', d5)));
  END IF;
END$$

DELIMITER ;

-- 이벤트 (작업 목록의 주기, BT-11 A). event_scheduler = ON (db/conf/my.cnf)
CREATE EVENT EV_MBR_PII_PURGE ON SCHEDULE EVERY 1 DAY STARTS TIMESTAMP(CURDATE() + INTERVAL 1 DAY, '03:30:00')
  COMMENT '회원 개인정보 파기 (선행 7, C-140 A)' DO CALL MBR_PII_PURGE_RUN('SCHEDULED', NULL, CURDATE(), NULL);
CREATE EVENT EV_SYS_ADMIN_RETIRED_PII_PURGE ON SCHEDULE EVERY 1 DAY STARTS TIMESTAMP(CURDATE() + INTERVAL 1 DAY, '03:35:00')
  COMMENT '퇴사 관리자 연락처 파기 (AD-7 A)' DO CALL SYS_ADMIN_RETIRED_PII_PURGE_RUN('SCHEDULED', NULL, CURDATE(), NULL);
CREATE EVENT EV_SYS_ADMIN_RETENTION_PURGE ON SCHEDULE EVERY 1 DAY STARTS TIMESTAMP(CURDATE() + INTERVAL 1 DAY, '04:40:00')
  COMMENT '관리자 세션·부여 행·권한 이력 정리 (AD-11 A, AD-15 A, AD-20 A)' DO CALL SYS_ADMIN_RETENTION_PURGE_RUN('SCHEDULED', NULL, CURDATE(), NULL);
CREATE EVENT EV_SYS_NOTIFICATION_PURGE ON SCHEDULE EVERY 1 DAY STARTS TIMESTAMP(CURDATE() + INTERVAL 1 DAY, '04:50:00')
  COMMENT '알림 발송 보관 기한 정리 (NT-23 A)' DO CALL SYS_NOTIFICATION_PURGE_RUN('SCHEDULED', NULL, CURDATE(), NULL);
CREATE EVENT EV_SYS_RETENTION_PURGE ON SCHEDULE EVERY 1 DAY STARTS TIMESTAMP(CURDATE() + INTERVAL 1 DAY, '04:55:00')
  COMMENT '시스템 보관 기한 정리 (SY-19 A)' DO CALL SYS_RETENTION_PURGE_RUN('SCHEDULED', NULL, CURDATE(), NULL);
CREATE EVENT EV_PARTITION_MAINTENANCE ON SCHEDULE EVERY 1 MONTH STARTS TIMESTAMP(DATE_FORMAT(CURDATE(), '%Y-%m-01') + INTERVAL 1 MONTH, '01:00:00')
  COMMENT '월 파티션 추가·제거 (BT-19 A)' DO CALL PARTITION_MAINTENANCE_RUN('SCHEDULED', NULL, CURDATE(), NULL);
