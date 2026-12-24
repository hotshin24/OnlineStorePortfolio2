-- V31__sys_ai_batch_events.sql: AI 기록 보관 정리 작업 (AI-80 A, 삭제에 쓰는 보관 기간은 Flyway로만 바꿈: 구현 IM-571 B)
-- 이 파일은 생성기 출력이 아니라 손으로 쓴 구현 파일이다 (V14~V17·V26과 같은 방식). 실행 이력은 V14 공통 프로시저가 쓴다.
--   SYS_AI_RETENTION_PURGE (매일 04:15). 세 단계를 차례로 한다.
--     1 본문 비우기: 보유 만료일(접수일 + 30일, 접수할 때 앱이 채움)이 지난 실행의 질문·답·내용 해시를 비우고 파기 일시를 남긴다. 실행 상태를 가리지 않는다(멈춘 실행의 본문도 남기지 않음).
--     2 기록 지우기: 접수한 지 정책값 AI_POLICY.RUN_RETENTION_PERIOD(12개월)가 지난 보통 실행을 자식 실행과 함께 지운다.
--       순서는 도구 호출 → 모델 호출(재시도 먼저) → 자식 실행 → 실행. 실행이나 자식 가운데 끝나지 않은 것이 있으면 지우지 않고 건너뜀으로 센다.
--     3 빈 대화 지우기: 마지막 질문이 같은 기간보다 오래됐고 남은 실행이 없는 대화.
--   설정 버전은 지우지 않는다. 회원 탈퇴 때 본문을 바로 비우고 회원 연결을 끊는 일은 탈퇴 확정 앱 배치가 한다.
-- 공통 (V17과 같음, 구현 IM-959 A·IM-962 A):
--   기준 날짜는 실행 시작 때 한 번 읽은 CURDATE(). 맨 앞에서 READ COMMITTED로 바꾼다(이벤트 세션의 기본은 REPEATABLE READ라 대상 고르기가 원본 행을 잠금).
--   대상은 ID 범위로 500건씩 고르고 묶음마다 트랜잭션 하나다. 다른 트랜잭션이 잡고 있는 행은 기다리지 않고 건너뛴다(SKIP LOCKED). 다음 날 다시 고른다.
--   자식·호출 행에서 잠금 대기 한도(1205)나 교착(1213)이 나면 그 묶음만 되돌리고 다음 묶음으로 간다.
--   마감 = 실행 시작 + (실행 한도 − 5)분. 단계마다 두 번째 묶음부터 본다. 남은 대상이 있으면 PARTIALLY_FAILED.
-- 예: 2026-12-24에 접수한 실행은 보유 만료일이 2027-01-23이라 2027-01-24 04:15에 본문이 비고, 2027-12-25 04:15에 행이 지워진다.

SET NAMES utf8mb4;

-- 작업 행 1개 (tools/pdfgen/bat/data.py의 JOBS와 같은 값, ddl/seed.py hand_check가 대조)
INSERT INTO SYS_BATCH_JOB (BATCH_JOB_ID, JOB_CD, JOB_NM, JOB_DESC, OWNER_DOMAIN_CD, EXECUTION_MEANS_CD, USE_YN, USE_STATUS_CHANGED_AT, STOP_REASON_CN, EXECUTION_LIMIT_MINUTE_CNT, NO_PROGRESS_LIMIT_MINUTE_CNT, RESPONSIBLE_ADMIN_USER_ID, SCHEDULE_DESC, EXPECTED_INTERVAL_MINUTE_CNT, ONCE_PER_BASE_DATE_YN, AUTO_RETRY_CNT, PII_PURGE_YN, LOCK_EXPIRES_AT, LOCK_OWNER_INSTANCE_NM, CURRENT_BATCH_RUN_ID, LAST_ALERTED_AT, LAST_ALERT_REASON_CD, CREATED_BY_TYPE_CD, CREATED_BY, CREATED_AT, UPDATED_BY_TYPE_CD, UPDATED_BY, UPDATED_AT) VALUES (51, 'SYS_AI_RETENTION_PURGE', 'AI 기록 보관 정리 (질문·답 본문 30일 → 실행 기록 1년)', 'AI 기록 보관 정리 (질문·답 본문 30일 → 실행 기록 1년) (AI-80 A, 구현 IM-571 B)', 'SYS', 'DB_EVENT', 'Y', NULL, NULL, 30, 10, NULL, '매일 04:15', 1440, 'Y', 0, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY', '2026-10-01 00:00:00', NULL, NULL, NULL);

DELIMITER $$

CREATE PROCEDURE SYS_AI_RETENTION_PURGE_RUN(IN p_trigger VARCHAR(20), IN p_admin BIGINT, IN p_base_dt DATE, IN p_rerun_of BIGINT)
BEGIN
  DECLARE v_run BIGINT DEFAULT NULL;
  DECLARE v_today DATE DEFAULT CURDATE();
  DECLARE k_month INT;
  DECLARE v_cut DATETIME(6);
  DECLARE v_deadline DATETIME(6);
  DECLARE v_contents INT DEFAULT 0;
  DECLARE v_runs INT DEFAULT 0;
  DECLARE v_convs INT DEFAULT 0;
  DECLARE v_unfinished INT DEFAULT 0;
  DECLARE v_lockfail INT DEFAULT 0;
  DECLARE v_remaining INT DEFAULT 0;
  DECLARE v_last BIGINT DEFAULT 0;
  DECLARE v_n INT DEFAULT 0;
  DECLARE v_d INT DEFAULT 0;
  DECLARE v_batches INT DEFAULT 0;
  DECLARE v_stopped INT DEFAULT 0;
  DECLARE EXIT HANDLER FOR SQLEXCEPTION
  BEGIN
    GET DIAGNOSTICS CONDITION 1 @bat_errno = MYSQL_ERRNO, @bat_msg = MESSAGE_TEXT;
    ROLLBACK;
    DROP TEMPORARY TABLE IF EXISTS TMP_AI_ROOT, TMP_AI_CHILD;
    CALL SYS_BATCH_RUN_END(v_run, 'FAILED', CONCAT(@bat_errno, ': ', @bat_msg),
         JSON_OBJECT('purgedContents', v_contents, 'deletedRuns', v_runs, 'deletedConversations', v_convs));
  END;
  SET SESSION TRANSACTION ISOLATION LEVEL READ COMMITTED;
  CALL SYS_BATCH_RUN_START('SYS_AI_RETENTION_PURGE', COALESCE(p_base_dt, v_today), p_trigger, p_admin, p_rerun_of, v_run);
  IF v_run IS NOT NULL THEN
    CALL SYS_POLICY_INT('AI_POLICY', 'RUN_RETENTION_PERIOD', k_month);
    IF k_month < 1 THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'AI run retention must be at least 1 month'; END IF;
    SET v_cut = v_today - INTERVAL k_month MONTH;
    SELECT r.STARTED_AT + INTERVAL GREATEST(j.EXECUTION_LIMIT_MINUTE_CNT - 5, 0) MINUTE INTO v_deadline
      FROM SYS_BATCH_RUN r JOIN SYS_BATCH_JOB j ON j.BATCH_JOB_ID = r.BATCH_JOB_ID WHERE r.BATCH_RUN_ID = v_run;
    DROP TEMPORARY TABLE IF EXISTS TMP_AI_ROOT, TMP_AI_CHILD;
    CREATE TEMPORARY TABLE TMP_AI_ROOT (ID BIGINT PRIMARY KEY) ENGINE = InnoDB;    -- 이번 묶음의 대상 (단계마다 다시 씀)
    CREATE TEMPORARY TABLE TMP_AI_CHILD (ID BIGINT PRIMARY KEY) ENGINE = InnoDB;   -- 2단계: 대상의 자식 실행

    -- 1 본문 비우기
    contents: LOOP
      IF v_batches > 0 AND NOW(6) >= v_deadline THEN SET v_stopped = 1; LEAVE contents; END IF;
      DELETE FROM TMP_AI_ROOT;
      START TRANSACTION;
      INSERT INTO TMP_AI_ROOT
        SELECT AI_RUN_ID FROM SYS_AI_RUN
         WHERE PII_PURGED_AT IS NULL AND PII_RETENTION_END_DT < v_today AND AI_RUN_ID > v_last
         ORDER BY AI_RUN_ID LIMIT 500 FOR UPDATE SKIP LOCKED;
      SET v_n = ROW_COUNT();
      UPDATE SYS_AI_RUN r JOIN TMP_AI_ROOT t ON t.ID = r.AI_RUN_ID
         SET r.QUESTION_ENC = NULL, r.ANSWER_ENC = NULL, r.REQUEST_CONTENT_HASH = NULL, r.HASH_KEY_VER = NULL, r.PII_PURGED_AT = NOW(6),
             r.UPDATED_BY_TYPE_CD = 'BATCH', r.UPDATED_BY = 'SYS_AI_RETENTION_PURGE', r.UPDATED_AT = NOW(6);
      COMMIT;
      SET v_batches = v_batches + 1, v_contents = v_contents + v_n;
      CALL SYS_BATCH_RUN_PROGRESS(v_run, v_n);
      IF v_n < 500 THEN LEAVE contents; END IF;
      SELECT MAX(ID) INTO v_last FROM TMP_AI_ROOT;
    END LOOP;

    -- 2 기록 지우기: 보통 실행(CHILD_SN = 0)과 그 자식을 함께
    SET v_last = 0, v_batches = 0;
    runs: LOOP
      IF v_batches > 0 AND NOW(6) >= v_deadline THEN SET v_stopped = 1; LEAVE runs; END IF;
      DELETE FROM TMP_AI_ROOT; DELETE FROM TMP_AI_CHILD;
      SET v_d = 0, v_n = 0;
      one_batch: BEGIN
        DECLARE EXIT HANDLER FOR 1205, 1213
        BEGIN
          ROLLBACK;
          SET v_d = 0, v_lockfail = v_lockfail + 1;
        END;
        -- 대상 번호는 트랜잭션 밖에서 담아 되돌려져도 다음 묶음의 시작 번호를 안다
        INSERT INTO TMP_AI_ROOT
          SELECT r.AI_RUN_ID FROM SYS_AI_RUN r
           WHERE r.CHILD_SN = 0 AND r.ACCEPTED_AT < v_cut AND r.ENDED_AT IS NOT NULL AND r.AI_RUN_ID > v_last
             AND NOT EXISTS (SELECT 1 FROM SYS_AI_RUN c WHERE c.PARENT_AI_RUN_ID = r.AI_RUN_ID AND c.ENDED_AT IS NULL)
           ORDER BY r.AI_RUN_ID LIMIT 500;
        SELECT COUNT(*), COALESCE(MAX(ID), v_last) INTO v_n, v_last FROM TMP_AI_ROOT;
        START TRANSACTION;
        INSERT INTO TMP_AI_CHILD SELECT c.AI_RUN_ID FROM SYS_AI_RUN c JOIN TMP_AI_ROOT t ON t.ID = c.PARENT_AI_RUN_ID;
        DELETE x FROM SYS_AI_TOOL_CALL x JOIN TMP_AI_CHILD t ON t.ID = x.AI_RUN_ID;
        DELETE x FROM SYS_AI_TOOL_CALL x JOIN TMP_AI_ROOT t ON t.ID = x.AI_RUN_ID;
        DELETE x FROM SYS_AI_MODEL_CALL x JOIN TMP_AI_CHILD t ON t.ID = x.AI_RUN_ID WHERE x.RETRY_OF_AI_MODEL_CALL_ID IS NOT NULL;
        DELETE x FROM SYS_AI_MODEL_CALL x JOIN TMP_AI_ROOT t ON t.ID = x.AI_RUN_ID WHERE x.RETRY_OF_AI_MODEL_CALL_ID IS NOT NULL;
        DELETE x FROM SYS_AI_MODEL_CALL x JOIN TMP_AI_CHILD t ON t.ID = x.AI_RUN_ID;
        DELETE x FROM SYS_AI_MODEL_CALL x JOIN TMP_AI_ROOT t ON t.ID = x.AI_RUN_ID;
        DELETE r FROM SYS_AI_RUN r JOIN TMP_AI_CHILD t ON t.ID = r.AI_RUN_ID;
        SET v_d = ROW_COUNT();
        DELETE r FROM SYS_AI_RUN r JOIN TMP_AI_ROOT t ON t.ID = r.AI_RUN_ID;
        SET v_d = v_d + ROW_COUNT();
        COMMIT;
      END one_batch;
      SET v_batches = v_batches + 1, v_runs = v_runs + v_d;
      CALL SYS_BATCH_RUN_PROGRESS(v_run, v_d);
      IF v_n < 500 THEN LEAVE runs; END IF;
    END LOOP;

    -- 3 빈 대화 지우기. 대화 행을 먼저 잠근 뒤 다음 문장에서 남은 실행이 없는지 다시 본다(그 사이 들어온 질문을 놓치지 않게)
    SET v_last = 0, v_batches = 0;
    convs: LOOP
      IF v_batches > 0 AND NOW(6) >= v_deadline THEN SET v_stopped = 1; LEAVE convs; END IF;
      DELETE FROM TMP_AI_ROOT;
      START TRANSACTION;
      INSERT INTO TMP_AI_ROOT
        SELECT c.AI_CONVERSATION_ID FROM SYS_AI_CONVERSATION c
         WHERE c.LAST_QUESTION_AT < v_cut AND c.AI_CONVERSATION_ID > v_last
           AND NOT EXISTS (SELECT 1 FROM SYS_AI_RUN r WHERE r.AI_CONVERSATION_ID = c.AI_CONVERSATION_ID)
         ORDER BY c.AI_CONVERSATION_ID LIMIT 500 FOR UPDATE OF c SKIP LOCKED;
      SET v_n = ROW_COUNT();
      DELETE c FROM SYS_AI_CONVERSATION c JOIN TMP_AI_ROOT t ON t.ID = c.AI_CONVERSATION_ID
       WHERE NOT EXISTS (SELECT 1 FROM SYS_AI_RUN r WHERE r.AI_CONVERSATION_ID = c.AI_CONVERSATION_ID);
      SET v_d = ROW_COUNT();
      COMMIT;
      SET v_batches = v_batches + 1, v_convs = v_convs + v_d;
      CALL SYS_BATCH_RUN_PROGRESS(v_run, v_d);
      IF v_n < 500 THEN LEAVE convs; END IF;
      SELECT MAX(ID) INTO v_last FROM TMP_AI_ROOT;
    END LOOP;
    DROP TEMPORARY TABLE IF EXISTS TMP_AI_ROOT, TMP_AI_CHILD;

    -- 끝나지 않아 남긴 실행과, 이번에 지웠어야 하는데 남은 것 (잠겨 있던 행, 마감으로 못 본 행)
    SELECT COUNT(*) INTO v_unfinished FROM SYS_AI_RUN r
     WHERE r.CHILD_SN = 0 AND r.ACCEPTED_AT < v_cut
       AND (r.ENDED_AT IS NULL OR EXISTS (SELECT 1 FROM SYS_AI_RUN c WHERE c.PARENT_AI_RUN_ID = r.AI_RUN_ID AND c.ENDED_AT IS NULL));
    SELECT (SELECT COUNT(*) FROM SYS_AI_RUN WHERE PII_PURGED_AT IS NULL AND PII_RETENTION_END_DT < v_today)
         + (SELECT COUNT(*) FROM SYS_AI_RUN r WHERE r.CHILD_SN = 0 AND r.ACCEPTED_AT < v_cut AND r.ENDED_AT IS NOT NULL
               AND NOT EXISTS (SELECT 1 FROM SYS_AI_RUN c WHERE c.PARENT_AI_RUN_ID = r.AI_RUN_ID AND c.ENDED_AT IS NULL))
         + (SELECT COUNT(*) FROM SYS_AI_CONVERSATION c WHERE c.LAST_QUESTION_AT < v_cut
               AND NOT EXISTS (SELECT 1 FROM SYS_AI_RUN r WHERE r.AI_CONVERSATION_ID = c.AI_CONVERSATION_ID)) INTO v_remaining;
    UPDATE SYS_BATCH_RUN SET FAILURE_CNT = v_remaining, SKIP_CNT = v_unfinished, TARGET_CNT = SUCCESS_CNT + v_remaining + v_unfinished
     WHERE BATCH_RUN_ID = v_run;
    CALL SYS_BATCH_RUN_END(v_run, IF(v_remaining > 0, 'PARTIALLY_FAILED', 'SUCCEEDED'),
         IF(v_remaining > 0, CONCAT(IF(v_stopped = 1, '시간 한도로 멈춤, 남은 ', '잠겨 있어 남은 '), v_remaining, '건'), NULL),
         JSON_OBJECT('purgedContents', v_contents, 'deletedRuns', v_runs, 'deletedConversations', v_convs, 'unfinishedRuns', v_unfinished,
                     'lockTimeoutBatches', v_lockfail, 'remainingCnt', v_remaining, 'stoppedByTimeLimit', IF(v_stopped = 1, CAST('true' AS JSON), CAST('false' AS JSON))));
  END IF;
END$$

DELIMITER ;

CREATE EVENT EV_SYS_AI_RETENTION_PURGE ON SCHEDULE EVERY 1 DAY STARTS TIMESTAMP(CURDATE() + INTERVAL 1 DAY, '04:15:00')
  COMMENT 'AI 기록 보관 정리 (AI-80 A)' DO CALL SYS_AI_RETENTION_PURGE_RUN('SCHEDULED', NULL, CURDATE(), NULL);
