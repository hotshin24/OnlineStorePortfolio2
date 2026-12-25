-- V111__ord_cart_purge.sql: 장바구니 보관 기간 정책값 2개, 줄 수 상한 2개, 오래된 장바구니 정리 작업 (2차, 17번). 손으로 쓴 파일
-- 근거: 주문 2-4 A, OC-123 (회원 90일, 비회원 30일). 마지막으로 담거나 바꾼 때부터 센다. 열어 보기만 한 것은 세지 않는다.
-- 줄 수 상한은 회원과 비회원 모두 50 (1차에서 정한 값, OC-369 A). 담을 때만 검사하고, 로그인하며 합쳐 50을 넘어도 지우지 않는다.
-- 이 작업은 서버의 BatchAdminService.PROCEDURES에 'ORD_CART_PURGE'가 있어야 관리자 화면에서 실행된다. 26번의 서버와 함께 합친다.

SET NAMES utf8mb4;

INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(102341, 1544, 'ORDER_POLICY', 'CART_MEMBER_RETENTION', '회원 장바구니 보관 기간', 'Member Cart Retention', '마지막으로 담거나 바꾼 일시부터. 화면에서 고칠 수 없고 Flyway로만 바꾼다 (구현 IM-571 B). (2-4 A, OC-123).', 10, 'N', '90', 'DAY', 'INTEGER', NULL, NULL, 'SYSTEM', 'FLYWAY:V111'),
(102342, 1544, 'ORDER_POLICY', 'CART_GUEST_RETENTION', '비회원 장바구니 보관 기간', 'Guest Cart Retention', '마지막으로 담거나 바꾼 일시부터. 화면에서 고칠 수 없고 Flyway로만 바꾼다 (구현 IM-571 B). (2-4 A, OC-123).', 20, 'N', '30', 'DAY', 'INTEGER', NULL, NULL, 'SYSTEM', 'FLYWAY:V111'),
(102343, 1544, 'ORDER_POLICY', 'CART_MEMBER_MAX_ROWS', '회원 장바구니 행 수 상한', 'Member Cart Max Rows', '애플리케이션이 담을 때 검사. (2-5 A, OC-369 A).', 30, 'Y', '50', 'COUNT', 'INTEGER', NULL, NULL, 'SYSTEM', 'FLYWAY:V111'),
(102344, 1544, 'ORDER_POLICY', 'CART_GUEST_MAX_ROWS', '비회원 키당 장바구니 행 수 상한', 'Guest Cart Max Rows', '회원과 따로. (OC-40 A, OC-369 A).', 40, 'Y', '50', 'COUNT', 'INTEGER', NULL, NULL, 'SYSTEM', 'FLYWAY:V111');

INSERT INTO SYS_BATCH_JOB (BATCH_JOB_ID, JOB_CD, JOB_NM, JOB_DESC, OWNER_DOMAIN_CD, EXECUTION_MEANS_CD, USE_YN, EXECUTION_LIMIT_MINUTE_CNT, NO_PROGRESS_LIMIT_MINUTE_CNT, SCHEDULE_DESC, EXPECTED_INTERVAL_MINUTE_CNT, ONCE_PER_BASE_DATE_YN, AUTO_RETRY_CNT, PII_PURGE_YN, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(67, 'ORD_CART_PURGE', '오래된 장바구니 정리', '오래된 장바구니 정리 (주문 2-4 A, OC-123, OC-251 A)', 'ORD', 'DB_EVENT', 'Y', 30, 10, '매일 04:05', 1440, 'Y', 0, 'N', 'SYSTEM', 'FLYWAY:V111');

DELIMITER $$

CREATE PROCEDURE ORD_CART_PURGE_RUN(IN p_trigger VARCHAR(20), IN p_admin BIGINT, IN p_base_dt DATE, IN p_rerun_of BIGINT)
BEGIN
  DECLARE v_run BIGINT DEFAULT NULL;
  DECLARE n INT DEFAULT 0;
  DECLARE v_member INT DEFAULT 0;
  DECLARE v_guest INT DEFAULT 0;
  DECLARE k_member INT;
  DECLARE k_guest INT;
  DECLARE EXIT HANDLER FOR SQLEXCEPTION
  BEGIN
    GET DIAGNOSTICS CONDITION 1 @bat_errno = MYSQL_ERRNO, @bat_msg = MESSAGE_TEXT;
    CALL SYS_BATCH_RUN_END(v_run, 'FAILED', CONCAT(@bat_errno, ': ', @bat_msg), JSON_OBJECT('deletedMemberRows', v_member, 'deletedGuestRows', v_guest));
  END;
  CALL SYS_BATCH_RUN_START('ORD_CART_PURGE', COALESCE(p_base_dt, CURDATE()), p_trigger, p_admin, p_rerun_of, v_run);
  IF v_run IS NOT NULL THEN
    CALL SYS_POLICY_INT('ORDER_POLICY', 'CART_MEMBER_RETENTION', k_member);
    CALL SYS_POLICY_INT('ORDER_POLICY', 'CART_GUEST_RETENTION', k_guest);
    -- 한 문장이 한 트랜잭션이다. 지우는 순간의 마지막 활동 시각을 보므로, 그사이 고객이 다시 담은 행은 남는다
    REPEAT
      DELETE FROM ORD_CART WHERE GUEST_CART_KEY_HASH IS NOT NULL AND LAST_CART_ACTIVITY_AT < CURDATE() - INTERVAL k_guest DAY ORDER BY LAST_CART_ACTIVITY_AT LIMIT 1000;
      SET n = ROW_COUNT(); SET v_guest = v_guest + n; CALL SYS_BATCH_RUN_PROGRESS(v_run, n);
    UNTIL n < 1000 END REPEAT;
    REPEAT
      DELETE FROM ORD_CART WHERE MEMBER_ID IS NOT NULL AND LAST_CART_ACTIVITY_AT < CURDATE() - INTERVAL k_member DAY ORDER BY LAST_CART_ACTIVITY_AT LIMIT 1000;
      SET n = ROW_COUNT(); SET v_member = v_member + n; CALL SYS_BATCH_RUN_PROGRESS(v_run, n);
    UNTIL n < 1000 END REPEAT;
    CALL SYS_BATCH_RUN_END(v_run, 'SUCCEEDED', NULL, JSON_OBJECT('deletedMemberRows', v_member, 'deletedGuestRows', v_guest));
  END IF;
END$$

DELIMITER ;

CREATE EVENT EV_ORD_CART_PURGE ON SCHEDULE EVERY 1 DAY STARTS TIMESTAMP(CURDATE() + INTERVAL 1 DAY, '04:05:00')
  COMMENT '오래된 장바구니 정리 (OC-123)' DO CALL ORD_CART_PURGE_RUN('SCHEDULED', NULL, CURDATE(), NULL);
