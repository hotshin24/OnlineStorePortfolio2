-- V33__sys_ai_retention_unlink.sql: AI 기록 보관 정리를 넓힘 (사용자 승인 2026-12-24: 개인정보가 든 AI 기록은 30일 뒤 삭제로 통일, 개인정보 없는 비용·실행 통계는 별도 관리)
-- 손으로 쓴 파일. V31의 프로시저를 지우고 다시 만든다. 이벤트(EV_SYS_AI_RETENTION_PURGE, 매일 04:15)와 작업 행, 테이블 칸, 정책값은 그대로다. 이미 쌓인 행에도 다음 04:15부터 적용된다.
-- 바뀐 것은 1단계뿐이다. 2단계(12개월 지난 기록 지우기)와 3단계(빈 대화 지우기)는 V31과 같다.
--   모든 실행(고객·관리자): 질문·답·내용 해시에 더해 도구 호출의 근거를 비우고 인자를 {}로 바꾼다. 인자를 NULL로 하지 않는 것은 성공한 도구 호출에 인자가 있어야 하는 CHECK 때문이다.
--   끝난 고객 실행: 회원 번호, 대상 번호, 업체 요청 번호를 비우고, 실행 번호 글자(RUN_NO)와 요청 키, 업체가 준 호출 번호를 PURGED-{번호}로, 네 테이블의 생성·수정 행위자에 든 회원 번호를 탈퇴 때와 같은 익명 값 WITHDRAWN(수정 행위자는 이 작업)으로 바꾼다. RUN_NO는 앱 로그에 접수 시각과 함께 남아서, 그대로 두면 원래 시각을 되찾을 수 있다.
--     시각은 한 실행의 모든 칸을 접수 시각만큼 당긴다. 접수 일시는 그날 00:00:00이 되고 걸린 시간은 그대로다. 주문이나 접속 시각과 맞춰 보기 어렵게 하려는 것이다.
--     예: 접수 14:03:07, 시작 14:03:08, 종료 14:03:15 → 00:00:00, 00:00:01, 00:00:08
--   고객 대화: 마지막 질문이 30일을 넘으면 회원 번호와 시작 대상을 비우고 대화 번호를 바꾸고 날짜만 남긴다. 아직 이어지는 대화에 든 옛 실행은 대화에서 뗀다.
--   끝나지 않은 고객 실행: 내용만 비운다. 회원 연결은 만료 정리가 실행을 닫은 뒤에 끊는다(도는 실행의 주인을 없애면 주인 확인과 동시 실행 검사가 깨짐).
--   관리자 실행의 관리자 번호는 비용과 책임을 확인하려고 12개월 남긴다.
-- 남는 것: 날짜, 걸린 시간, 에이전트 버전, 모델, 토큰, 비용, 상태, 도구 이름과 건수. 하루 한도와 비용 합계는 접수 날짜와 비용으로 세므로 정리 앞뒤가 같다.
-- 남은 한계: 실행 번호가 차례로 커지고 관리자 실행은 시각이 그대로라, 앞뒤 관리자 실행으로 고객 실행의 시간대를 좁힐 수 있다. 그래서 "익명"이 아니라 "회원과의 연결을 끊은 기록"이다. 익명 값 WITHDRAWN만 보고 탈퇴 회원으로 읽지 않는다.
--   실행 식별 번호(AI_RUN_ID)는 바꿀 수 없고 앱의 오류 로그에 시각과 함께 남는다. 그래서 운영 배포 때 AI 실행 로그는 30일 이하로 따로 보관해야 한다. 지금은 로그 보관 설정이 없다(콘솔로만 나감).
--   앱이 켜진 직후 업체 지출 한도 오류를 찾는 조회는 전체 기간의 종료 일시를 본다. 30일 넘게 풀지 않은 차단은 같은 날 안에서 해제 일시와 앞뒤가 바뀔 수 있다.
-- 이미 날짜만 남긴 행인지는 일시 <> DATE(일시)로 본다. TIME(일시) <> '00:00:00'은 글자로 비교되어 00:00:00.000000도 다르다고 나온다(밤마다 다시 정리하던 결함, 2026-12-25 시험에서 찾음).
-- 되돌릴 수 없다(지운 값은 백업과 binlog의 보관 30일이 지나야 완전히 없어짐).

SET NAMES utf8mb4;

DROP PROCEDURE SYS_AI_RETENTION_PURGE_RUN;

DELIMITER $$

CREATE PROCEDURE SYS_AI_RETENTION_PURGE_RUN(IN p_trigger VARCHAR(20), IN p_admin BIGINT, IN p_base_dt DATE, IN p_rerun_of BIGINT)
BEGIN
  DECLARE v_run BIGINT DEFAULT NULL;
  DECLARE v_today DATE DEFAULT CURDATE();
  DECLARE k_month INT;
  DECLARE v_cut DATETIME(6);
  DECLARE k_day INT;
  DECLARE v_cut_day DATETIME(6);
  DECLARE v_unlinked INT DEFAULT 0;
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
    DROP TEMPORARY TABLE IF EXISTS TMP_AI_ROOT, TMP_AI_CHILD, TMP_AI_WORK;
    CALL SYS_BATCH_RUN_END(v_run, 'FAILED', CONCAT(@bat_errno, ': ', @bat_msg),
         JSON_OBJECT('purgedContents', v_contents, 'unlinkedConversations', v_unlinked, 'deletedRuns', v_runs, 'deletedConversations', v_convs));
  END;
  SET SESSION TRANSACTION ISOLATION LEVEL READ COMMITTED;
  CALL SYS_BATCH_RUN_START('SYS_AI_RETENTION_PURGE', COALESCE(p_base_dt, v_today), p_trigger, p_admin, p_rerun_of, v_run);
  IF v_run IS NOT NULL THEN
    CALL SYS_POLICY_INT('AI_POLICY', 'RUN_RETENTION_PERIOD', k_month);
    IF k_month < 1 THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'AI run retention must be at least 1 month'; END IF;
    CALL SYS_POLICY_INT('AI_POLICY', 'CONTENT_RETENTION_PERIOD', k_day);
    IF k_day < 1 THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'AI content retention must be at least 1 day'; END IF;
    SET v_cut = v_today - INTERVAL k_month MONTH, v_cut_day = v_today - INTERVAL k_day DAY;
    SELECT r.STARTED_AT + INTERVAL GREATEST(j.EXECUTION_LIMIT_MINUTE_CNT - 5, 0) MINUTE INTO v_deadline
      FROM SYS_BATCH_RUN r JOIN SYS_BATCH_JOB j ON j.BATCH_JOB_ID = r.BATCH_JOB_ID WHERE r.BATCH_RUN_ID = v_run;
    DROP TEMPORARY TABLE IF EXISTS TMP_AI_ROOT, TMP_AI_CHILD, TMP_AI_WORK;
    CREATE TEMPORARY TABLE TMP_AI_ROOT (ID BIGINT PRIMARY KEY) ENGINE = InnoDB;    -- 이번 묶음의 대상 (단계마다 다시 씀)
    CREATE TEMPORARY TABLE TMP_AI_CHILD (ID BIGINT PRIMARY KEY) ENGINE = InnoDB;   -- 2단계: 대상의 자식 실행
    CREATE TEMPORARY TABLE TMP_AI_WORK (ID BIGINT PRIMARY KEY, UNLINK_YN CHAR(1) NOT NULL, SHIFT_US BIGINT NOT NULL) ENGINE = InnoDB;   -- 1단계: 잠근 실행, 회원 연결을 끊는지, 시각을 당길 마이크로초

    -- 1 개인정보 비우기
    contents: LOOP
      IF v_batches > 0 AND NOW(6) >= v_deadline THEN SET v_stopped = 1; LEAVE contents; END IF;
      DELETE FROM TMP_AI_ROOT; DELETE FROM TMP_AI_WORK;
      SET v_d = 0, v_n = 0;
      one_batch: BEGIN
        DECLARE EXIT HANDLER FOR 1205, 1213
        BEGIN
          ROLLBACK;
          SET v_d = 0, v_lockfail = v_lockfail + 1;
        END;
        -- 대상 번호는 트랜잭션 밖에서 잠그지 않고 담는다. 잠근 뒤 회원 칸을 다시 읽으므로 그 사이 탈퇴 처리가 끝났어도 맞다
        INSERT INTO TMP_AI_ROOT
          SELECT r.AI_RUN_ID FROM SYS_AI_RUN r
           WHERE r.PII_RETENTION_END_DT < v_today AND r.AI_RUN_ID > v_last
             AND (r.PII_PURGED_AT IS NULL
                OR (r.AI_USER_TYPE_CD = 'MEMBER' AND r.ENDED_AT IS NOT NULL AND (r.MEMBER_ID IS NOT NULL OR r.TARGET_ROW_ID IS NOT NULL OR r.ACCEPTED_AT <> DATE(r.ACCEPTED_AT)))
                OR EXISTS (SELECT 1 FROM SYS_AI_TOOL_CALL x WHERE x.AI_RUN_ID = r.AI_RUN_ID AND (x.EVIDENCE_JSON IS NOT NULL OR JSON_LENGTH(x.PARAMETER_JSON) > 0)))
           ORDER BY r.AI_RUN_ID LIMIT 500;
        SELECT COUNT(*), COALESCE(MAX(ID), v_last) INTO v_n, v_last FROM TMP_AI_ROOT;
        START TRANSACTION;
        INSERT INTO TMP_AI_WORK
          SELECT r.AI_RUN_ID, IF(r.AI_USER_TYPE_CD = 'MEMBER' AND r.ENDED_AT IS NOT NULL, 'Y', 'N'), TIMESTAMPDIFF(MICROSECOND, DATE(r.ACCEPTED_AT), r.ACCEPTED_AT)
            FROM SYS_AI_RUN r JOIN TMP_AI_ROOT t ON t.ID = r.AI_RUN_ID FOR UPDATE OF r SKIP LOCKED;
        SET v_d = ROW_COUNT();
        -- 관리자 실행까지: 질문·답·해시와 도구 호출의 인자·근거 (고객 주문번호가 들 수 있음)
        UPDATE SYS_AI_TOOL_CALL x JOIN TMP_AI_WORK t ON t.ID = x.AI_RUN_ID
           SET x.EVIDENCE_JSON = NULL, x.PARAMETER_JSON = IF(x.PARAMETER_JSON IS NULL, NULL, JSON_OBJECT()),
               x.UPDATED_BY_TYPE_CD = 'BATCH', x.UPDATED_BY = 'SYS_AI_RETENTION_PURGE', x.UPDATED_AT = NOW(6);
        UPDATE SYS_AI_RUN r JOIN TMP_AI_WORK t ON t.ID = r.AI_RUN_ID
           SET r.QUESTION_ENC = NULL, r.ANSWER_ENC = NULL, r.REQUEST_CONTENT_HASH = NULL, r.HASH_KEY_VER = NULL, r.PII_PURGED_AT = NOW(6),
               r.UPDATED_BY_TYPE_CD = 'BATCH', r.UPDATED_BY = 'SYS_AI_RETENTION_PURGE', r.UPDATED_AT = NOW(6);
        -- 끝난 고객 실행: 회원과의 연결을 끊고, 시각을 접수 시각만큼 당겨 날짜와 걸린 시간만 남긴다
        UPDATE SYS_AI_TOOL_CALL x JOIN TMP_AI_WORK t ON t.ID = x.AI_RUN_ID AND t.UNLINK_YN = 'Y'
           SET x.CREATED_BY = IF(x.CREATED_BY_TYPE_CD = 'MEMBER', 'WITHDRAWN', x.CREATED_BY),
               x.MODEL_CALL_REF_VAL = IF(x.MODEL_CALL_REF_VAL IS NULL, NULL, CONCAT('PURGED-', x.CALL_SN)),
               x.STARTED_AT = x.STARTED_AT - INTERVAL t.SHIFT_US MICROSECOND, x.ENDED_AT = x.ENDED_AT - INTERVAL t.SHIFT_US MICROSECOND,
               x.QUERY_BASE_AT = x.QUERY_BASE_AT - INTERVAL t.SHIFT_US MICROSECOND, x.CREATED_AT = x.CREATED_AT - INTERVAL t.SHIFT_US MICROSECOND;
        UPDATE SYS_AI_MODEL_CALL x JOIN TMP_AI_WORK t ON t.ID = x.AI_RUN_ID AND t.UNLINK_YN = 'Y'
           SET x.CREATED_BY = IF(x.CREATED_BY_TYPE_CD = 'MEMBER', 'WITHDRAWN', x.CREATED_BY), x.VENDOR_REQUEST_NO = NULL,
               x.REQUESTED_AT = x.REQUESTED_AT - INTERVAL t.SHIFT_US MICROSECOND, x.RESPONDED_AT = x.RESPONDED_AT - INTERVAL t.SHIFT_US MICROSECOND,
               x.CREATED_AT = x.CREATED_AT - INTERVAL t.SHIFT_US MICROSECOND,
               x.UPDATED_BY_TYPE_CD = 'BATCH', x.UPDATED_BY = 'SYS_AI_RETENTION_PURGE', x.UPDATED_AT = NOW(6);
        -- 아직 이어 묻는 대화에 든 옛 실행은 대화에서 뗀다 (대화 행에 회원 번호가 남아 있으므로)
        UPDATE SYS_AI_RUN r JOIN TMP_AI_WORK t ON t.ID = r.AI_RUN_ID AND t.UNLINK_YN = 'Y' JOIN SYS_AI_CONVERSATION c ON c.AI_CONVERSATION_ID = r.AI_CONVERSATION_ID
           SET r.AI_CONVERSATION_ID = NULL WHERE c.LAST_QUESTION_AT >= v_cut_day;
        UPDATE SYS_AI_RUN r JOIN TMP_AI_WORK t ON t.ID = r.AI_RUN_ID AND t.UNLINK_YN = 'Y'
           SET r.MEMBER_ID = NULL, r.CREATED_BY = IF(r.CREATED_BY_TYPE_CD = 'MEMBER', 'WITHDRAWN', r.CREATED_BY),
               r.RUN_NO = CONCAT('PURGED-', r.AI_RUN_ID), r.REQUEST_KEY_VAL = IF(r.CHILD_SN = 0, CONCAT('PURGED-', r.AI_RUN_ID), NULL), r.TARGET_TABLE_NM = NULL, r.TARGET_ROW_ID = NULL,
               r.ACCEPTED_AT = r.ACCEPTED_AT - INTERVAL t.SHIFT_US MICROSECOND, r.STARTED_AT = r.STARTED_AT - INTERVAL t.SHIFT_US MICROSECOND,
               r.ENDED_AT = r.ENDED_AT - INTERVAL t.SHIFT_US MICROSECOND, r.EXPIRES_AT = r.EXPIRES_AT - INTERVAL t.SHIFT_US MICROSECOND,
               r.CANCEL_REQUESTED_AT = r.CANCEL_REQUESTED_AT - INTERVAL t.SHIFT_US MICROSECOND, r.CREATED_AT = r.CREATED_AT - INTERVAL t.SHIFT_US MICROSECOND;
        COMMIT;
      END one_batch;
      SET v_batches = v_batches + 1, v_contents = v_contents + v_d;
      CALL SYS_BATCH_RUN_PROGRESS(v_run, v_d);
      IF v_n < 500 THEN LEAVE contents; END IF;
    END LOOP;

    -- 1-2 마지막 질문이 30일을 넘긴 고객 대화: 회원과의 연결을 끊고 날짜만 남긴다. 회원이 남은 실행(끝나지 않았거나 잠겨 있던 것)이 있으면 다음에 한다
    SET v_last = 0, v_batches = 0;
    links: LOOP
      IF v_batches > 0 AND NOW(6) >= v_deadline THEN SET v_stopped = 1; LEAVE links; END IF;
      DELETE FROM TMP_AI_ROOT;
      START TRANSACTION;
      INSERT INTO TMP_AI_ROOT
        SELECT c.AI_CONVERSATION_ID FROM SYS_AI_CONVERSATION c
         WHERE c.AI_USER_TYPE_CD = 'MEMBER' AND c.LAST_QUESTION_AT < v_cut_day AND c.AI_CONVERSATION_ID > v_last
           AND (c.MEMBER_ID IS NOT NULL OR c.START_TARGET_ROW_ID IS NOT NULL OR c.STARTED_AT <> DATE(c.STARTED_AT))
           AND NOT EXISTS (SELECT 1 FROM SYS_AI_RUN r WHERE r.AI_CONVERSATION_ID = c.AI_CONVERSATION_ID AND r.MEMBER_ID IS NOT NULL)
         ORDER BY c.AI_CONVERSATION_ID LIMIT 500 FOR UPDATE OF c SKIP LOCKED;
      SET v_n = ROW_COUNT();
      UPDATE SYS_AI_CONVERSATION c JOIN TMP_AI_ROOT t ON t.ID = c.AI_CONVERSATION_ID
         SET c.CLOSE_REASON_CD = COALESCE(c.CLOSE_REASON_CD, 'EXPIRED'), c.CLOSED_AT = DATE(COALESCE(c.CLOSED_AT, c.EXPIRES_AT)), c.AI_CONVERSATION_STATUS_CD = 'CLOSED',
             c.CONVERSATION_NO = CONCAT('PURGED-', c.AI_CONVERSATION_ID), c.MEMBER_ID = NULL, c.MEMBER_UNLINKED_AT = v_today, c.START_TARGET_TABLE_NM = NULL, c.START_TARGET_ROW_ID = NULL,
             c.CREATED_BY = IF(c.CREATED_BY_TYPE_CD = 'MEMBER', 'WITHDRAWN', c.CREATED_BY),
             c.STARTED_AT = DATE(c.STARTED_AT), c.LAST_QUESTION_AT = DATE(c.LAST_QUESTION_AT), c.EXPIRES_AT = DATE(c.EXPIRES_AT), c.CREATED_AT = DATE(c.CREATED_AT),
             c.UPDATED_BY_TYPE_CD = 'BATCH', c.UPDATED_BY = 'SYS_AI_RETENTION_PURGE', c.UPDATED_AT = NOW(6);
      COMMIT;
      SET v_batches = v_batches + 1, v_unlinked = v_unlinked + v_n;
      CALL SYS_BATCH_RUN_PROGRESS(v_run, v_n);
      IF v_n < 500 THEN LEAVE links; END IF;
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
    DROP TEMPORARY TABLE IF EXISTS TMP_AI_ROOT, TMP_AI_CHILD, TMP_AI_WORK;

    -- 끝나지 않아 남긴 실행과, 이번에 지웠어야 하는데 남은 것 (잠겨 있던 행, 마감으로 못 본 행)
    SELECT COUNT(*) INTO v_unfinished FROM SYS_AI_RUN r
     WHERE r.CHILD_SN = 0 AND r.ACCEPTED_AT < v_cut
       AND (r.ENDED_AT IS NULL OR EXISTS (SELECT 1 FROM SYS_AI_RUN c WHERE c.PARENT_AI_RUN_ID = r.AI_RUN_ID AND c.ENDED_AT IS NULL));
    SELECT (SELECT COUNT(*) FROM SYS_AI_RUN r WHERE r.PII_RETENTION_END_DT < v_today
               AND (r.PII_PURGED_AT IS NULL
                OR (r.AI_USER_TYPE_CD = 'MEMBER' AND r.ENDED_AT IS NOT NULL AND (r.MEMBER_ID IS NOT NULL OR r.TARGET_ROW_ID IS NOT NULL OR r.ACCEPTED_AT <> DATE(r.ACCEPTED_AT)))
                OR EXISTS (SELECT 1 FROM SYS_AI_TOOL_CALL x WHERE x.AI_RUN_ID = r.AI_RUN_ID AND (x.EVIDENCE_JSON IS NOT NULL OR JSON_LENGTH(x.PARAMETER_JSON) > 0))))
         + (SELECT COUNT(*) FROM SYS_AI_CONVERSATION c WHERE c.AI_USER_TYPE_CD = 'MEMBER' AND c.MEMBER_ID IS NOT NULL AND c.LAST_QUESTION_AT < v_cut_day)
         + (SELECT COUNT(*) FROM SYS_AI_RUN r WHERE r.CHILD_SN = 0 AND r.ACCEPTED_AT < v_cut AND r.ENDED_AT IS NOT NULL
               AND NOT EXISTS (SELECT 1 FROM SYS_AI_RUN c WHERE c.PARENT_AI_RUN_ID = r.AI_RUN_ID AND c.ENDED_AT IS NULL))
         + (SELECT COUNT(*) FROM SYS_AI_CONVERSATION c WHERE c.LAST_QUESTION_AT < v_cut
               AND NOT EXISTS (SELECT 1 FROM SYS_AI_RUN r WHERE r.AI_CONVERSATION_ID = c.AI_CONVERSATION_ID)) INTO v_remaining;
    UPDATE SYS_BATCH_RUN SET FAILURE_CNT = v_remaining, SKIP_CNT = v_unfinished, TARGET_CNT = SUCCESS_CNT + v_remaining + v_unfinished
     WHERE BATCH_RUN_ID = v_run;
    CALL SYS_BATCH_RUN_END(v_run, IF(v_remaining > 0, 'PARTIALLY_FAILED', 'SUCCEEDED'),
         IF(v_remaining > 0, CONCAT(IF(v_stopped = 1, '시간 한도로 멈춤, 남은 ', '잠겨 있어 남은 '), v_remaining, '건'), NULL),
         JSON_OBJECT('purgedContents', v_contents, 'unlinkedConversations', v_unlinked, 'deletedRuns', v_runs, 'deletedConversations', v_convs, 'unfinishedRuns', v_unfinished,
                     'lockTimeoutBatches', v_lockfail, 'remainingCnt', v_remaining, 'stoppedByTimeLimit', IF(v_stopped = 1, CAST('true' AS JSON), CAST('false' AS JSON))));
  END IF;
END$$

DELIMITER ;
