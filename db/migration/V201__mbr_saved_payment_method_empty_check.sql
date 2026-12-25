-- 저장 결제수단을 34칸으로 바꾸기 전에 표가 비어 있는지 확인한다 (회원 C-329 A, 사용자 승인 2026-12-25 11:41). 손으로 쓴 파일
-- 까닭: ALTER TABLE은 되돌릴 수 없다. 새 필수 칸(가맹점 ID, 빌링키 해시)은 지어낼 수 없는 값이라 있던 행을 채워 넣지 않는다.
-- 한 행이라도 있으면 여기서 멈추고, 뒤의 V202(저장 결제수단과 회원 동의 표)는 실행되지 않는다. 이 파일은 아무것도 바꾸지 않는다.
-- 1차에는 이 표에 행을 넣는 기능이 없다 (C-308).

DROP PROCEDURE IF EXISTS MBR_SAVED_PAYMENT_METHOD_EMPTY_CHECK;
DELIMITER //
CREATE PROCEDURE MBR_SAVED_PAYMENT_METHOD_EMPTY_CHECK()
BEGIN
  IF EXISTS (SELECT 1 FROM MBR_SAVED_PAYMENT_METHOD) THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'MBR_SAVED_PAYMENT_METHOD has rows. C-329 A: stop before V202, nothing changed';
  END IF;
END //
DELIMITER ;
CALL MBR_SAVED_PAYMENT_METHOD_EMPTY_CHECK();
DROP PROCEDURE MBR_SAVED_PAYMENT_METHOD_EMPTY_CHECK;
