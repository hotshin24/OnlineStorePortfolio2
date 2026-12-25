-- V150__scm_vendor_return_deduction_notice.sql: 4차 테이블 0개, 앞 테이블 1개 고침
-- tools/pdfgen/ddl/gen_next.py가 단일 출처에서 만든다. 손으로 고치지 않는다.
-- 근거: WC-262 A (하도급 감액은 서면을 미리 줌)

SET NAMES utf8mb4;

ALTER TABLE SCM_VENDOR_RETURN
  ADD COLUMN DEDUCTION_CONDITION_KEY_VAL VARCHAR(30) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NULL COMMENT '근거 감액 조건 키 | Deduction Condition Key | 발주서의 감액 조건 목록에 있는 키. 매입 원장 차감 행에 복사한다 (WC-262 A, 하도급법 11조 2항 1호).' AFTER ROW_VER,
  ADD COLUMN DEDUCTION_NOTICE_ISSUED_AT DATETIME(6) NULL COMMENT '감액 서면 발급 일시 | Deduction Notice Issued At | 차감 행이 생기는 때보다 앞서야 한다(서버 검사 + 매일 검증). 매입 원장 차감 행에 복사한다 (WC-262 A, 하도급법 11조 3항).' AFTER DEDUCTION_CONDITION_KEY_VAL,
  ADD COLUMN DEDUCTION_NOTICE_FILE_URL VARCHAR(500) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NULL COMMENT '감액 서면 경로 | Deduction Notice File Path | 사유와 기준, 물량, 금액, 방법, 정당성 (하도급법 시행령 7조의2).' AFTER DEDUCTION_NOTICE_ISSUED_AT,
  ADD CONSTRAINT CK_SCM_VENDOR_RETURN_DEDUCTION_NOTICE CHECK (SUBCONTRACT_ACT_APPLIED_YN = 'N' OR DEDUCTION_AMT = 0 OR VENDOR_RETURN_STATUS_CD NOT IN ('APPROVED', 'CARRIED_OUT', 'COMPLETED') OR (DEDUCTION_CONDITION_KEY_VAL IS NOT NULL AND DEDUCTION_NOTICE_ISSUED_AT IS NOT NULL AND DEDUCTION_NOTICE_FILE_URL IS NOT NULL));
