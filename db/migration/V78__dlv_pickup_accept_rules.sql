-- V78__dlv_pickup_accept_rules.sql: 2차 테이블 0개, 앞 테이블 2개 고침
-- tools/pdfgen/ddl/gen_next.py가 단일 출처에서 만든다. 손으로 고치지 않는다.
-- 근거: 배송 DC-269 A, 클레임 CL-217 A (2026-12-25 승인, docs/db/2차재설계/확정설계_배송.md 28장)

SET NAMES utf8mb4;

ALTER TABLE DLV_PICKUP_WAYBILL
  DROP CHECK CK_DLV_PICKUP_WAYBILL_PICKED_UP_AT,
  MODIFY COLUMN EXPECTED_DELIVERY_DT DATE NULL COMMENT '창고 도착 예정 일자 | Expected Warehouse Arrival Date | 집화할 때 집화 일자(집화 소식 없이 이동 이벤트가 먼저 오면 그 이벤트의 날짜, DC-269 A) + 기본 2일(가정) + 지역별 회수 추가 일수로 계산한다. 택배 집화가 없는 날은 건너뛴다. 집화 전에는 NULL. 전부 멸실 사고의 기산 일자다 (DC-255 A, DC-259 A).';

ALTER TABLE CLM_CLAIM
  DROP CHECK CK_CLM_CLAIM_SHIPPING_FEE_WAIVER_REASON_CD,
  ADD CONSTRAINT CK_CLM_CLAIM_SHIPPING_FEE_WAIVER_REASON_CD CHECK (SHIPPING_FEE_WAIVER_REASON_CD IN ('SELLER_FAULT', 'CARRIER_FAULT', 'GRADE_FREE_COUNT', 'GRADE_FREE_SHIPPING', 'SAME_PICKUP_CHARGED'));
