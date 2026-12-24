-- V58__dlv_pickup_target_comment.sql: 2차 테이블 0개, 앞 테이블 1개 고침
-- tools/pdfgen/ddl/gen_next.py가 단일 출처에서 만든다. 손으로 고치지 않는다.
-- 근거: 배송 DC-272 A (2026-12-25 승인, docs/db/2차구현/질문_회수목표일_DC-272.md)

SET NAMES utf8mb4;

ALTER TABLE DLV_PICKUP_REQUEST
  MODIFY COLUMN INTERNAL_PICKUP_TARGET_DT DATE NOT NULL COMMENT '내부 목표 회수 접수 일자 | Internal Pickup Booking Target Date | 요청일 + 원인별 N영업일(PICKUP_REASON_CD ATTR1 정책값). 만들 때 계산해 저장하고 고치지 않는다 (DC-54 A와 같은 방식). 넘기면 예외 수동 처리(내부 목표 초과). 처음 값은 반품·교환·수선 모두 1영업일이다. 회사 안의 목표라 고객 약속이나 법정 기한으로 쓰지 않는다 (DC-272 A).';
