-- V24__code_inv.sql: INV 소유 공통코드 그룹 31개, 값 182개 (구현 결정 IM-567 A, 공통코드 CM-11 A). 생성기 tools/pdfgen/ddl/codes.py 출력이라 직접 고치지 않는다.
-- 정식 배포 전까지 다시 만들어 덮어쓴다(IM-4 A). 번호는 도메인 공통코드 생성기가 매긴 그대로다(CM-9 A).
SET NAMES utf8mb4;

INSERT INTO SYS_CODE_GROUP (CODE_GROUP_ID, CODE_GROUP_CD, CODE_GROUP_NM, CODE_GROUP_ENGLISH_NM, OWNER_DOMAIN_CD, ATTR1_NM, ATTR1_TYPE_CD, ATTR1_REF_GROUP_CD, ATTR2_NM, ATTR2_TYPE_CD, ATTR2_REF_GROUP_CD, ATTR3_NM, ATTR3_TYPE_CD, ATTR3_REF_GROUP_CD, ATTR4_NM, ATTR4_TYPE_CD, ATTR4_REF_GROUP_CD, ATTR5_NM, ATTR5_TYPE_CD, ATTR5_REF_GROUP_CD, CODE_GROUP_DESC, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(1461, 'STOCK_GRADE', '재고 등급 (ABC)', 'Stock Grade (ABC)', 'INV', NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(1462, 'STOCK_LEDGER_REASON', '수불 사유', 'Stock Ledger Reason', 'INV', '회계 구분', 'TEXT', NULL, '가마감 입력 가능', 'YN', NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(1463, 'STOCKTAKE_ADJUSTMENT_DETAIL_REASON', '실사 조정 세부 사유', 'Stocktake Adjustment Detail Reason', 'INV', NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(1464, 'DEFECT_REASON', '불량 사유', 'Defect Reason', 'INV', NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(1472, 'STOCK_COMMITMENT_STATUS', '재고 확보 상태', 'Stock Commitment Status', 'INV', NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(1473, 'STOCK_COMMITMENT_RELEASE_REASON', '재고 확보 해제 사유', 'Last Release Reason', 'INV', NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(1474, 'STOCK_COMMITMENT_EVENT_TYPE', '해제·전환 유형', 'Release/Transition Type', 'INV', NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(1475, 'INBOUND_PLAN_MOVE_REASON', '입고 차수 이동 사유', 'Inbound Plan Move Reason', 'INV', NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(1476, 'INBOUND_PLAN_TYPE', '입고 예정 유형', 'Inbound Plan Type', 'INV', NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(1477, 'INBOUND_PLAN_STATUS', '입고 예정 상태', 'Inbound Plan Status', 'INV', NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(1478, 'INBOUND_PLAN_CLOSE_REASON', '입고 차수 종료 사유', 'Inbound Round Close Reason', 'INV', NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(1479, 'INBOUND_PLAN_DELAY_REASON', '입고 지연 사유', 'Inbound Delay Reason', 'INV', NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(1481, 'STOCK_EXCEPTION_TYPE', '재고 예외 유형', 'Stock Exception Type', 'INV', '대상', 'TEXT', NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(1482, 'STOCK_EXCEPTION_STATUS', '재고 예외 상태', 'Stock Exception Status', 'INV', NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(1483, 'STOCK_RECONCILIATION_BUCKET', '재고 대사 비교 수량 구분', 'Reconciliation Compared Bucket', 'INV', NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(1484, 'STOCK_RECONCILIATION_TARGET', '재고 대사 대상 종류', 'Reconciliation Target Kind', 'INV', NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(1485, 'STOCK_RECONCILIATION_SCOPE', '재고 대사 비교 범위', 'Reconciliation Scope', 'INV', NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(1486, 'STOCK_RECONCILIATION_RUN_STATUS', '재고 대사 실행 상태', 'Reconciliation Run Status', 'INV', NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(1487, 'STOCK_RECONCILIATION_RUN_OUTCOME', '재고 대사 결과', 'Reconciliation Run Outcome (Generated)', 'INV', NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(1488, 'STOCK_RECONCILIATION_EXECUTION_TRIGGER', '재고 대사 실행 계기', 'Reconciliation Execution Trigger', 'INV', NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(1489, 'STOCK_RECONCILIATION_FAILURE_REASON', '재고 대사 실패 사유', 'Reconciliation Failure Reason', 'INV', NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(1490, 'STANDARD_GRADE', '기준 등급', 'Standard Grade', 'INV', NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(1491, 'GRADE_BAND_BASIS', '등급 구간 비율 계산 기준', 'Grade Band Basis', 'INV', NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(1492, 'CUMULATIVE_BOUNDARY_RULE', '누계 경계 비교 규칙', 'Cumulative Boundary Rule', 'INV', NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(1493, 'SALES_MEASURE', '등급 산정 판매 수량 기준', 'Sales Measure', 'INV', NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(1494, 'GRADE_COHORT_SCOPE', '등급 비교 대상 범위', 'Grade Cohort Scope', 'INV', NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(1495, 'SALES_TIE_RULE', '판매 수량 동점 처리 규칙', 'Sales Tie Rule', 'INV', NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(1496, 'SAFETY_STOCK_METHOD', '안전 재고 산정 방식', 'Safety Stock Method', 'INV', NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(1497, 'REORDER_POINT_METHOD', '리오더 기준 산정 방식', 'Reorder Point Method', 'INV', NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(1498, 'GRADE_STANDARD_CHANGE_REASON', '등급 기준 개정 사유', 'Grade Standard Change Reason', 'INV', NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(1547, 'STOCK_POLICY', '재고 정책 기준값', 'Stock Policy Threshold', 'INV', '정책값', 'TEXT', NULL, '단위', 'CODE', 'POLICY_UNIT', '값 형식', 'CODE', 'ATTR_VALUE_TYPE', '허용 최소', 'TEXT', NULL, '허용 최대', 'TEXT', NULL, '배치·애플리케이션 판단 기준값 (CM-15 A~CM-17 A)', 'SYSTEM', 'FLYWAY:V24');

-- STOCK_GRADE 재고 등급 (ABC)
INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(102041, 1461, 'STOCK_GRADE', 'A', 'A 등급 (상위 판매)', 'Grade A (Top Sellers)', '지난 3개월 판매 상위. 기준 비율과 등급별 안전 재고·리오더 기준 기본값은 재고 등급 기준 INV_STOCK_GRADE_STANDARD에 있다 (IC-309 A). 값 목록의 원천도 그 테이블이고 공통코드 그룹은 두지 않는다 (IC-313 B)', 10, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102042, 1461, 'STOCK_GRADE', 'B', 'B 등급 (중간)', 'Grade B (Mid Sellers)', NULL, 20, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102043, 1461, 'STOCK_GRADE', 'C', 'C 등급 (하위·장기 체류)', 'Grade C (Slow Movers)', '처분 후보·장기 체류 추출 대상 (LAST_OUTBOUND_AT과 함께)', 30, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24');
-- STOCK_LEDGER_REASON 수불 사유
INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(102044, 1462, 'STOCK_LEDGER_REASON', 'PRODUCTION_INBOUND', '생산 입고', 'Production Inbound', '입고. 검수 대기 +. 재고를 바꾼 처리 WMS 입고, 속한 입고 예정 필수 (6-3 B, T-5 A). ATTR1 해당 없음', 10, 'Y', NULL, 'N', NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102045, 1462, 'STOCK_LEDGER_REASON', 'INBOUND_INSPECTION', '입고 검수', 'Inbound Inspection', '입고. 검수 대기 −, 정상 +, 불량 +. 재고를 바꾼 처리 WMS 입고 검수, 속한 입고 예정 필수 (6-3 B, IC-6 A). ATTR1 해당 없음', 20, 'Y', NULL, 'N', NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102046, 1462, 'STOCK_LEDGER_REASON', 'RETURN_INBOUND', '반품 입고', 'Return Inbound', '입고. 검수 대기 +. 재고를 바꾼 처리 회수 운송장 (7-2 A). ATTR1 해당 없음', 30, 'Y', NULL, 'Y', NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102047, 1462, 'STOCK_LEDGER_REASON', 'DIRECT_RETURN_INBOUND', '고객 직접 반품 입고', 'Customer-Sent Return Inbound', '입고. 검수 대기 +. 고객이 다른 택배로 직접 보낸 반품(배송 운송장 없음, DC-35 B)을 WMS가 미확인 입고로 받아 두었다가 클레임에 연결할 때 넣는다(7-3 A). 재고를 바꾼 처리 WMS 입고. 키는 DIRECT_RETURN_INBOUND:{클레임 상품 ID}:{현재고 ID}(클레임 상품마다 미확인 입고 연결은 한 번이라, 클레임 CL-26 A, IC-509 A. 전에는 연결 요청 키, IC-119 A, IC-122 A). 검수는 반품 검수. ATTR1 해당 없음 (IC-107 A)', 40, 'Y', NULL, 'Y', NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102048, 1462, 'STOCK_LEDGER_REASON', 'RETURN_INSPECTION', '반품 검수', 'Return Inspection', '입고. 검수 대기 −, 정상 +, 불량 +. 재고를 바꾼 처리 클레임 상품 (7-2 A, IC-507 A). ATTR1 해당 없음', 50, 'Y', NULL, 'Y', NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102049, 1462, 'STOCK_LEDGER_REASON', 'COURIER_RETURN_INBOUND', '반송 입고', 'Returned Parcel Inbound', '입고. 검수 대기 +. 재고를 바꾼 처리 반송 완료(COURIER_RETURNED)된 출고 운송장, 반송 완료 처리와 같은 트랜잭션. 키 RETURNED_INBOUND:{운송장 ID}:{현재고 ID} (IC-102 A). 수령 거절·주소 불명 반송은 회수가 아니라 출고의 상태다(배송 세부 2-8). ATTR1 해당 없음 (IC-94 A)', 60, 'Y', NULL, 'Y', NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102050, 1462, 'STOCK_LEDGER_REASON', 'COURIER_RETURN_INSPECTION', '반송 검수', 'Returned Parcel Inspection', '입고. 검수 대기 −, 정상 +, 불량 + (실물 합계 증감 0). 재고를 바꾼 처리는 2·3차에 반송된 출고 운송장(키 RETURNED_INSPECTION:WAYBILL:{운송장 ID}:{현재고 ID}, 관리자가 검수 결과를 넣음, 차수-14 A), 4차부터 창고 입고 검수. ATTR1 해당 없음 (IC-94 A)', 70, 'Y', NULL, 'Y', NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102279, 1462, 'STOCK_LEDGER_REASON', 'CONSUMER_WITHDRAWAL_RETURN', '고객 청약철회 반품', 'Customer Withdrawal Return', '입고. 정상 +, 불량 +(각 0 이상, 하나 이상 > 0), 검수 대기·보류 0. 1차에 클레임·회수 없이 고객이 직접 보낸 청약철회 반품을 관리자 반품 확인 트랜잭션이 넣는다(주문 OC-371 A). 재고를 바꾼 처리 그 주문 상품을 내보낸 출고 SHIPMENT_ID. 키 WITHDRAW_RETURN:{주문 상품 ID}:{순번}:{현재고 ID}. 2차에 클레임이 생기면 택배 회수 반품은 반품 입고·검수로 옮기고, 고객이 직접 보낸 반품(불량·교환 포함)은 창고 입고가 열리는 4차 전까지 클레임 검수 결과 등록 트랜잭션이 이 사유로 넣는다 (차수-13 A). ATTR1 매출원가 되돌림 (IC-544 A)', 80, 'Y', '매출원가 되돌림', 'Y', NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102051, 1462, 'STOCK_LEDGER_REASON', 'SALES_SHIPMENT', '판매 출고', 'Sales Shipment', '출고. 정상 −. 재고를 바꾼 처리 배송 출고 (1-5 A). ATTR1 매출원가', 90, 'Y', '매출원가', 'Y', NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102052, 1462, 'STOCK_LEDGER_REASON', 'RESHIP_SHIPMENT', '재발송 출고', 'Reshipment', '출고. 정상 −. 재고를 바꾼 처리 배송 출고. 교환·사고·반송·누락·수선 재발송. ATTR1 클레임 귀책에 따름 (7-8 A)', 100, 'Y', '클레임 귀책에 따름', 'Y', NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102053, 1462, 'STOCK_LEDGER_REASON', 'NON_ORDER_SHIPMENT', '비주문 출고', 'Non-Order Shipment', '출고. 정상 −. 재고를 바꾼 처리 배송 출고. 회계 구분은 배송 NON_ORDER_TYPE_CD의 ATTR (7-8 A)', 110, 'Y', NULL, 'Y', NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102054, 1462, 'STOCK_LEDGER_REASON', 'HOLD_SET', '보류 설정', 'Hold Set', '상태 이동. 정상 −, 보류 +. 재고를 바꾼 처리 보류 건(사유는 보류 건에, IC-52 C, IC-55 A). ATTR1 해당 없음', 120, 'Y', NULL, 'N', NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102055, 1462, 'STOCK_LEDGER_REASON', 'HOLD_RELEASE', '보류 해제', 'Hold Release', '상태 이동. 보류 −, 정상 +. 재고를 바꾼 처리 보류 건, 정상 해제 누계를 함께 고침 (IC-54 A, IC-55 A). ATTR1 해당 없음', 130, 'Y', NULL, 'N', NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102056, 1462, 'STOCK_LEDGER_REASON', 'DEFECT_TRANSFER', '불량 전환', 'Defect Transfer', '상태 이동. 정상(또는 보류) −, 불량 +. 선반에서 불량을 발견. 보류에서면 재고를 바꾼 처리 보류 건(불량 전환 누계를 함께 고침), 정상에서면 처리 기록 없음 (IC-55 A). ATTR1 해당 없음', 140, 'Y', NULL, 'N', NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102057, 1462, 'STOCK_LEDGER_REASON', 'DEFECT_RELEASE', '불량 해제', 'Defect Release', '상태 이동. 불량 −, 정상 + (실물 합계 증감 0). 수선 없이 재검수로 불량 판정을 되돌림(예: 조명 탓에 오염으로 오인). 처리 기록 없음, 사유 설명 필수, 행위자는 CREATED_BY. 입력 실수는 정정(T-6 B)으로 한다. ATTR1 해당 없음 (IC-98 A)', 150, 'Y', NULL, 'N', NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102058, 1462, 'STOCK_LEDGER_REASON', 'REPAIR_RETURN', '수선 복귀', 'Repair Return', '상태 이동. 불량 −, 정상 +. 재고를 바꾼 처리 WMS 처분 작업 (7-4 A). ATTR1 해당 없음', 160, 'Y', NULL, 'N', NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102059, 1462, 'STOCK_LEDGER_REASON', 'DISPOSAL', '폐기', 'Disposal', '처분. 정상·불량 −, 한 작업에 섞이면 한 행 (IC-97 A, IC-104 A, 팔리지 않은 정상품 포함). 재고를 바꾼 처리 WMS 처분 작업. ATTR1 폐기손실 [확인 필요: 재고 폐기 손금 증빙]', 170, 'Y', '폐기손실', 'N', NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102060, 1462, 'STOCK_LEDGER_REASON', 'VENDOR_RETURN', '업체 반품', 'Vendor Return', '처분. 정상·불량 −, 한 작업에 섞이면 한 행 (IC-97 A, IC-104 A, 과잉 입고분 공장 반품 포함). 재고를 바꾼 처리 WMS 처분 작업. ATTR1 해당 없음 (매입 차감은 SCM·회계)', 180, 'Y', NULL, 'N', NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102061, 1462, 'STOCK_LEDGER_REASON', 'BULK_SALE', '일괄 매각', 'Bulk Sale', '처분. 정상·불량 −, 한 작업에 섞이면 한 행 (IC-97 A, IC-104 A, C등급 이월 정상품 포함). 재고를 바꾼 처리 WMS 처분 작업. ATTR1 매출원가', 190, 'Y', '매출원가', 'N', NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102062, 1462, 'STOCK_LEDGER_REASON', 'STOCKTAKE_ADJUSTMENT', '실사 조정', 'Stocktake Adjustment', '그 밖. 버킷별 ±. 재고를 바꾼 처리 재고 예외, 세부 사유 필수 (7-7 A). ATTR1 감모손실', 200, 'Y', '감모손실', 'Y', NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102063, 1462, 'STOCK_LEDGER_REASON', 'OPENING_STOCK', '기초 재고', 'Opening Stock', '그 밖. 정상 +, 불량 +(각 0 이상), 검수 대기·보류 0. 재고를 바꾼 처리 8개와 속한 입고 예정 모두 NULL. 시스템 오픈 때 품목마다 1행(IC-79 A), 1차 동안은 원장이 한 건도 없는 현재고 행에 행마다 1회(1차-8 A, 현재고 행을 잠근 뒤 애플리케이션이 검사). 키 OPENING:{현재고 ID}. 재고 0인 품목은 원장 없이 현재고만 만들고, 판매 이력이 있으면 적재 경로가 품절 시작 일시를 이전 품절일(없으면 오픈 시각)로 채운다(IC-83 A). 보류할 물건은 정상으로 넣고 2차에 보류 건으로 옮긴다. ATTR1 해당 없음 (IC-82 A)', 210, 'Y', NULL, 'N', NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102064, 1462, 'STOCK_LEDGER_REASON', 'TRANSFER_OUT', '창고 이동 출고', 'Warehouse Transfer Out', '출발 창고 행. 정상·불량 −. 이동 입고 예정은 중복 방지 키로 가리킨다 (IC-358 C, 1-7 A의 자리만을 엶)', 220, 'Y', NULL, 'N', NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102065, 1462, 'STOCK_LEDGER_REASON', 'TRANSFER_IN', '창고 이동 입고', 'Warehouse Transfer In', '도착 창고 행. 도착 검수 결과로 정상·불량 +, 이동 입고 예정 필수. 이동 중 분실 정리 행(재고 예외 필수, 바로 실사 조정 −)도 이 사유 (IC-358 C, IC-362 B)', 230, 'Y', NULL, 'N', NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102066, 1462, 'STOCK_LEDGER_REASON', 'SET_BREAKDOWN_OUT', '세트 풀기 출고', 'Set Breakdown Out', '세트 행(재고 구성 유형 SET). 정상 −, 판매 가능 수량 이내(기존 CK). 처리 기록 없음, 키 SET_BREAKDOWN_OUT:{요청 키}:{현재고 ID} (IC-373 A, IC-374 A, IC-375 A). ATTR1 해당 없음, ATTR2 N', 240, 'Y', NULL, 'N', NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102067, 1462, 'STOCK_LEDGER_REASON', 'SET_BREAKDOWN_IN', '세트 풀기 입고', 'Set Breakdown In', '낱개 행(세트 구성의 구성 SKU, 같은 창고). 정상 + (세트 감소 × 구성 수량). 같은 요청 키 (IC-373 A, IC-376 A). ATTR1 해당 없음, ATTR2 N', 250, 'Y', NULL, 'N', NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102068, 1462, 'STOCK_LEDGER_REASON', 'SET_ASSEMBLY_OUT', '되묶기 출고', 'Set Assembly Out', '낱개 행. 정상 − (세트 증가 × 구성 수량), 판매 가능 수량 이내(기존 CK). 풀어 둔 낱개 짝을 다시 세트로 포장 (IC-377 B). ATTR1 해당 없음, ATTR2 N', 260, 'Y', NULL, 'N', NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102069, 1462, 'STOCK_LEDGER_REASON', 'SET_ASSEMBLY_IN', '되묶기 입고', 'Set Assembly In', '세트 행. 정상 +. 같은 요청 키, 같은 창고 (IC-377 B). ATTR1 해당 없음, ATTR2 N', 270, 'Y', NULL, 'N', NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24');
-- STOCKTAKE_ADJUSTMENT_DETAIL_REASON 실사 조정 세부 사유
INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(102070, 1463, 'STOCKTAKE_ADJUSTMENT_DETAIL_REASON', 'LOSS', '분실', 'Loss', '도난·분실로 보이는 부족. 실물 합계 감소 (IC-113 A)', 10, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102071, 1463, 'STOCKTAKE_ADJUSTMENT_DETAIL_REASON', 'DAMAGE', '파손', 'Damage', '실물이 없어진 파손만(부서져 버린 경우 등). 실물이 남아 있으면 불량 전환 뒤 폐기로 처분해 증빙을 남긴다(7-4 A, IC-113 A). 실물 합계 감소', 20, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102072, 1463, 'STOCKTAKE_ADJUSTMENT_DETAIL_REASON', 'FOUND', '초과 발견', 'Found Surplus', '장부보다 실물이 많음(분실 처리한 물건을 다른 선반에서 찾음 등). 실물 합계 증가 (IC-113 A). 회계 처리 [확인 필요: 감모손실 환입인지 잡이익인지]', 30, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102073, 1463, 'STOCKTAKE_ADJUSTMENT_DETAIL_REASON', 'INPUT_ERROR', '입력 오류 정정', 'Input Error Correction', '정정 반대 행(T-6 B)으로 잡지 못한 오래된 입력 오류', 40, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102074, 1463, 'STOCKTAKE_ADJUSTMENT_DETAIL_REASON', 'UNKNOWN', '원인 불명', 'Unknown Cause', NULL, 50, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102075, 1463, 'STOCKTAKE_ADJUSTMENT_DETAIL_REASON', 'TRANSFER_LOSS', '이동 중 분실', 'Lost in Transfer', '창고 이동에서 출발했지만 도착하지 않은 수량. 도착 창고 행에 이동 입고 +n(정리 행)과 함께 남긴다. 실물 합계 감소 (IC-362 B)', 60, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102276, 1463, 'STOCKTAKE_ADJUSTMENT_DETAIL_REASON', 'PICK_SHORTAGE', '피킹 결품', 'Pick Shortage', '피킹에서 할당된 실물이 선반에 없음. 결품 트랜잭션에서 정상 −n, 원장 키 DLV_PICK:, 승인 기준 적용 안 함(사후 확인), 현장 발견 예외를 함께 엶. 대부분 위치 오류라 도난·분실 LOSS와 나눠 감모손실 판단에 쓴다. 실물 합계 감소 (IC-518 B, IC-520 A, IC-521 A)', 70, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24');
-- DEFECT_REASON 불량 사유
INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(102076, 1464, 'DEFECT_REASON', 'STAIN', '오염', 'Stain', '얼룩, 변색, 화장품·잉크 묻음', 10, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102077, 1464, 'DEFECT_REASON', 'DAMAGE', '파손·찢어짐', 'Damage / Tear', '찢어짐, 구멍, 올 나감', 20, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102078, 1464, 'DEFECT_REASON', 'SEWING', '봉제 불량', 'Sewing Defect', '박음질 풀림, 비뚤어짐', 30, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102079, 1464, 'DEFECT_REASON', 'FABRIC', '원단 불량', 'Fabric Defect', '원단 결함, 보풀, 이염', 40, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102080, 1464, 'DEFECT_REASON', 'PRINT', '인쇄·자수 불량', 'Print / Embroidery Defect', '프린트 벗겨짐, 자수 빠짐', 50, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102081, 1464, 'DEFECT_REASON', 'HARDWARE', '부자재 불량', 'Hardware Defect', '지퍼, 단추, 스냅 불량·탈락', 60, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102082, 1464, 'DEFECT_REASON', 'OTHER', '기타', 'Other', '사유 설명에 내용을 적는다', 70, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24');
-- STOCK_COMMITMENT_STATUS 재고 확보 상태
INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(102121, 1472, 'STOCK_COMMITMENT_STATUS', 'RESERVED', '예약', 'Reserved', '실물을 잡은 결제 대기. 현재고 예약 수량에 들어가고 입고 예정 ID는 NULL (4-3 A, IC-176 B). 다음: 결제 완료 → 할당, 결제 만료·실패·주문 취소·실사 부족 결품 → 종결', 10, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102122, 1472, 'STOCK_COMMITMENT_STATUS', 'RESERVED_INBOUND', '입고 예정 예약', 'Reserved on Inbound Plan', '예약 판매로 입고 예정분을 잡은 결제 대기. 창고 이동 전환의 결제 전 대체 행도 이 상태로 만든다 (IC-359 A). 입고 예정 확보 수량에 들어가고 현재고에는 넣지 않는다 (6-2 A, IC-176 B). 다음: 결제 완료 → 입고 대기, 검수가 결제보다 먼저 끝남 → 예약(입고 예정 ID 비움, IC-154 A), 양품 부족 → 다음 차수(상태 유지), 결제 만료·실패·주문 취소·공급 곤란 → 종결', 20, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102123, 1472, 'STOCK_COMMITMENT_STATUS', 'ALLOCATED', '할당', 'Allocated', '결제 완료 또는 주문 없는 출고 요청. 현재고 할당 수량에 들어간다 (4-5 A, 4-10 A). 다음: 일부 출고·해제(상태 유지), 실물·실사 부족이고 입고 예정 있음 → 입고 대기, 입고 예정 없음·고객 동의 → 차수 배정 대기, 전량 출고·해제·결품·선물 옵션 변경 → 종결', 30, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102124, 1472, 'STOCK_COMMITMENT_STATUS', 'WAITING_INBOUND', '입고 대기', 'Waiting for Inbound', '결제를 마쳤지만 실물이 없어 입고 예정에 걸림 (6-2 A, 4-8 B). 창고 이동 전환의 결제 뒤 대체 행은 이 상태로 만든다 (IC-359 A). 현재고 수량에 넣지 않는다. 다음: 검수 완료 → 할당(6-3 B, 6-4 B), 차수 이동(상태 유지), 차수 취소·다음 차수 없음·고객 동의 → 차수 배정 대기, 공급 곤란·주문 취소 → 종결', 40, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102125, 1472, 'STOCK_COMMITMENT_STATUS', 'WAITING_INBOUND_PLAN', '차수 배정 대기', 'Waiting for Inbound Plan', '결제를 마쳤지만 실물도 기다릴 입고 예정도 없어, 고객 동의를 받아 새 입고 예정을 기다림 (IC-177 B, IC-179 A, IC-180 A). 수량이 어디에도 묶이지 않아 내부 대사 ②③에서 빠진다. 다음: 새 입고 예정에 걸림 → 입고 대기(IC-181 A), 기한 만료·주문 취소 → 종결. 1차에는 입고 예정이 없어 쓰지 않는다(2차 사용)', 50, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102126, 1472, 'STOCK_COMMITMENT_STATUS', 'CLOSED', '종결', 'Closed', '출고 + 해제 = 확보. 끝 상태. 다시 잡을 때는 새 행을 만든다(어느 상태로도 돌아가지 않음)', 60, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24');
-- STOCK_COMMITMENT_RELEASE_REASON 재고 확보 해제 사유
INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(102127, 1473, 'STOCK_COMMITMENT_RELEASE_REASON', 'PAYMENT_EXPIRED', '결제 만료', 'Payment Expired', '주문 3-4 A', 10, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102128, 1473, 'STOCK_COMMITMENT_RELEASE_REASON', 'PAYMENT_FAILED', '결제 실패', 'Payment Failed', 'PG 승인 실패·결제 취소 (주문 PAYMENT_FAILED)', 20, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102129, 1473, 'STOCK_COMMITMENT_RELEASE_REASON', 'REPLACED_BY_NEW_ORDER', '새 주문으로 대체', 'Replaced by New Order', '같은 회원·장바구니로 새 주문을 만들어 이전 결제 대기 주문이 만료됨 (주문 REPLACED_BY_NEW_ORDER, OC-69 B, IC-183 A)', 30, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102130, 1473, 'STOCK_COMMITMENT_RELEASE_REASON', 'ORDER_CANCELED', '주문 취소', 'Order Canceled', '작업 중 취소는 WMS 작업 취소 확인 뒤 해제 (4-7 A)', 40, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102131, 1473, 'STOCK_COMMITMENT_RELEASE_REASON', 'GIFT_OPTION_CHANGED', '선물 옵션 변경', 'Gift Option Changed', '선물 수락 때 옵션 변경. 새 SKU 현재고를 먼저 잡고, 원래 행을 종결한 뒤 새 확보 행을 만든다(진행 중 확보 UK 때문, 4-9 A, IC-151 A)', 50, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102132, 1473, 'STOCK_COMMITMENT_RELEASE_REASON', 'OPTION_CHANGED', '출고 전 옵션 변경', 'Option Changed Before Shipment', '출고 요청 전에 같은 가격의 다른 옵션으로 바꿈 (주문 OC-21 A). 선물 옵션 변경과 같은 순서: 새 SKU 현재고를 먼저 잡고, 원래 행을 종결한 뒤 새 확보 행을 만든다. 해제·전환 이력에 대체 확보 필수 (IC-182 A)', 60, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102133, 1473, 'STOCK_COMMITMENT_RELEASE_REASON', 'GIFT_REJECTED', '선물 거절', 'Gift Rejected', '받는 사람이 선물을 거절해 주문이 취소됨 (주문 GIFT_REJECTED, IC-186 B)', 70, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102134, 1473, 'STOCK_COMMITMENT_RELEASE_REASON', 'GIFT_TIMEOUT', '선물 입력 기한 경과', 'Gift Timeout', '받는 사람이 기한까지 배송지를 입력하지 않아 주문이 취소됨 (주문 GIFT_TIMEOUT, IC-186 B)', 80, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102135, 1473, 'STOCK_COMMITMENT_RELEASE_REASON', 'OUT_OF_STOCK', '결품', 'Out of Stock', '출고 때 실물이 모자라고 기다릴 입고 예정이 없으며, 결제 대기이거나 고객이 차수 배정 대기에 동의하지 않음(1차는 늘 결품). 피킹 결품·실사 결품은 요청 키 접두어 DLV_PICK:, WMS_COUNT:로 가른다 (4-8 B, IC-179 A, IC-180 A, IC-187 A)', 90, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102136, 1473, 'STOCK_COMMITMENT_RELEASE_REASON', 'SHIPMENT_REQUEST_CANCELED', '출고 요청 취소', 'Shipment Request Canceled', '주문 없는 출고 요청(교환·사고·반송·출고 누락 재발송, 비주문 출고)이 출고 전에 취소됨. 교환 철회인지 협찬 취소인지는 출고 요청 원인 코드로 본다 (4-10 A, IC-184 A). 교환 클레임의 철회·거절로 교환 재발송 출고 요청을 취소할 때도 이 값이다 (클레임 CL-13 A, IC-510 A)', 100, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102137, 1473, 'STOCK_COMMITMENT_RELEASE_REASON', 'SUPPLY_UNAVAILABLE', '공급 곤란', 'Supply Unavailable', '예약 판매의 다음 차수가 없거나 차수가 취소됨. 결제를 마친 확보는 고객이 차수 배정 대기에 동의하지 않을 때 (5-9 A, IC-179 A). 다음 차수로 옮긴 확보에서 고객이 새 약정 공급일을 거절하거나 응답 기한까지 답이 없을 때도 (IC-293 A). 출고 요청 상품(교환 재발송 등)은 입고 대기에서 차수가 취소되고 대체 차수가 없을 때(차수 배정 대기는 주문 상품만, IC-240 A). 차수 취소인지 검수 양품 부족인지는 요청 키 접두어 PLAN_CANCEL:, INSPECT_SHORT:로 가른다. 입고 예정의 상태는 나중에 바뀌므로 근거로 쓰지 않는다 (IC-187 A, IC-206 A) 1차는 창고 이동 검수 양품 부족(INSPECT_SHORT:)만이고 나머지는 2차 (IC-471 A). 이 해제는 배송 결품 처리(결품 수량, 주문 취소 수량, 결제 환불 요청)와 한 트랜잭션이고 결품 처리 키는 요청 키와 같다 (IC-476 A)', 110, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102138, 1473, 'STOCK_COMMITMENT_RELEASE_REASON', 'INBOUND_PLAN_WAIT_EXPIRED', '차수 배정 대기 만료', 'Inbound Plan Wait Expired', '차수 배정 대기 기한까지 입고 예정이 생기지 않음. 일 배치가 해제하고 환급 (IC-180 A)', 120, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102139, 1473, 'STOCK_COMMITMENT_RELEASE_REASON', 'WAREHOUSE_TRANSFER', '창고 이동 전환', 'Warehouse Transfer Conversion', '보관 센터 행의 확보를 이동 출발 때 종결하고 도착 창고 행에 새 확보를 만듦(결제 전이면 입고 예정 예약, 결제 뒤면 입고 대기, 이동 입고 예정). 해제·전환 이력에 대체 확보 필수, 해제·전환 후 종결 (IC-359 A)', 130, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102140, 1473, 'STOCK_COMMITMENT_RELEASE_REASON', 'ADMIN_CORRECTION', '관리자 정정', 'Administrator Correction', '내부 대사 ②③이나 원천 대조에서 찾은 잘못 남은 확보를 관리자가 정리함 (8-3 A). 남은 수량 전부를 풀어 종결한다(부분 정정 없음, 수량만 틀린 확보는 원천을 고친 뒤 다시 확보, IC-226 A). 요청 키는 RECON:{재고 예외 ID}:로 시작한다 (IC-185 A). 정정하는 트랜잭션에서 현재고 행을 잠그고 현재고 칸(또는 입고 예정 확보 수량)을 "이 행을 뺀 진행 중 확보 합계"와 비교한다: 이 행을 포함한 합계와 같으면 둘 다 줄이고, 뺀 합계와 같으면 확보 행만 고치고, 둘 다 아니면 정정하지 않고 재고 예외로 남긴다. 대사 종류는 요청 키에 근거로만 남긴다 (IC-194 B, IC-200 A). 대사·재고 예외와 함께 2차 사용 (IC-195 A)', 140, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24');
-- STOCK_COMMITMENT_EVENT_TYPE 해제·전환 유형
INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(102141, 1474, 'STOCK_COMMITMENT_EVENT_TYPE', 'RELEASE', '해제', 'Release', '부분·전체 해제. 해제 사유 필수 (4-3 A). 선물 옵션 변경이면 대체 확보 필수 (4-9 A)', 10, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102142, 1474, 'STOCK_COMMITMENT_EVENT_TYPE', 'SHIPMENT_REVERSAL', '출고 되돌림', 'Shipment Reversal', '출고 확정 뒤 실제로 나가지 않은 수량을 되돌림. 원장 반대 행과 같은 트랜잭션, 요청 키 LEDGER_REV:{반대 원장 ID}:. 상태 그대로 출고 −n·남은 +n: 할당이면 현재고 할당 +n, 입고 대기면 같은 차수 확보 수량 +n(모자라면 되돌리지 않고 재고 예외), 차수 배정 대기면 칸 없음. 종결 행은 되살리지 않고 같은 대상의 진행 중 확보에 담는다: 없으면 새 행(할당 n), 할당이면 확보 수량 +n, 그 밖에는 되돌리지 않고 재고 예외. 이력은 그 행에 남기고 관련 확보에 원래 종결 행을 적는다 (IC-244 A). 출고 수량이 0이 되면 마지막 출고 일시를 비운다 (IC-243 A). 요청 키 접두어는 CK (IC-245 A). 되돌릴 출고를 정하는 일은 배송 (IC-235 A)', 20, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102143, 1474, 'STOCK_COMMITMENT_EVENT_TYPE', 'TO_WAITING_INBOUND', '입고 대기 전환', 'Move to Waiting for Inbound', '두 경로 (IC-239 C): (1) 할당 → 입고 대기: 출고 때 실물 부족으로 현재고 할당 −n, 새 차수 +n (4-8 B, 일부 출고 뒤면 남은 수량 전부, IC-9 A). 요청 키 DLV_PICK:·WMS_COUNT:. (2) 차수 배정 대기 → 입고 대기: 새 입고 예정이 생겨 새 차수 +n만(해제·전환 전 차수 NULL, IC-181 A). 요청 키 PLAN_ASSIGN:. 두 경로는 해제·전환 전 상태로 가른다', 30, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102144, 1474, 'STOCK_COMMITMENT_EVENT_TYPE', 'INBOUND_PLAN_MOVE', '입고 차수 이동', 'Inbound Plan Move', '다음 차수로 옮김. 입고 지연·검수 양품 부족 (5-9 A, IC-8 A). 결제를 마친 확보는 옮긴 뒤 새 약정 공급일에 고객 동의를 받고, 거절하거나 응답 기한(공통코드 정책값 STOCK_POLICY.INBOUND_MOVE_CONSENT_DUE)까지 답이 없으면 공급 곤란으로 해제한다. 동의 기록은 주문·배송이 갖는다 (IC-293 A)', 40, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102145, 1474, 'STOCK_COMMITMENT_EVENT_TYPE', 'TO_WAITING_INBOUND_PLAN', '차수 배정 대기 전환', 'Move to Waiting for Inbound Plan', '할당·입고 대기 확보를 차수 배정 대기로 옮김. 기다릴 입고 예정이 없고 고객이 동의함 (IC-179 A, IC-181 A). 원인은 요청 키 접두어로 가른다 (IC-175 A)', 50, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102146, 1474, 'STOCK_COMMITMENT_EVENT_TYPE', 'WAIT_EXTEND', '차수 배정 대기 기한 연장', 'Inbound Plan Wait Extension', '고객이 다시 동의해 차수 배정 대기 기한을 늦춤: 차수 배정 대기 → 같은 상태, 남은 수량 전부, 증감 없음. 확보 행 기한 일자를 늦추고 당기지 않는다(애플리케이션 검사). 요청 키는 새 동의 기록 ORD_CONSENT:{주문 동의 ID}:, 당시 기한은 동의 기록에 (IC-237 A, IC-224 A, IC-217 B). 업무 일자가 기한 일자 이하인 행만(조건부 UPDATE에서 상태와 기한 재확인, 지난 행은 배치 전이어도 만료, IC-246 A)', 60, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102147, 1474, 'STOCK_COMMITMENT_EVENT_TYPE', 'TO_ON_HAND', '실물 전환', 'Move to On-Hand Stock', '검수 뒤 입고 예정에 배정된 확보를 실물로 옮김: 입고 대기 → 할당, 입고 예정 예약 → 예약. 확보 행의 입고 예정 ID가 비므로 어느 차수 입고분으로 채워졌는지를 해제·전환 전 차수로 남긴다. 요청 키는 WMS_INSPECT:{입고 예정 ID}: (IC-205 A, 접두어 이름은 WMS 설계 때, IC-175 A)', 70, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102148, 1474, 'STOCK_COMMITMENT_EVENT_TYPE', 'EARLY_ON_HAND', '실물 조기 할당', 'Early On-Hand Allocation', '배정된 차수 입고가 아닌 다른 실물(다른 주문 해제분, 반품 검수 양품, 실사 증가, 출고 되돌림)로 결제를 마친 대기 확보를 먼저 채움: 입고 대기 → 할당(전 차수 −n), 차수 배정 대기 → 할당. 실물이 생기는 트랜잭션에서 같은 SKU 대기 확보를 확보 일시 순으로, 남은 수량 전부를 채울 수 있는 행만, 일반 주문 가능 수량(안전 재고 제외) 안에서 옮긴다. 요청 키는 EARLY:{원천 키}(원천 RELEASED:, RETURN_INSPECT:, STOCK_ADJ:, LEDGER_REV:, IC-236 A, IC-242 A). 차수 배정 대기 행은 업무 일자가 기한 일자 이하일 때만(조건부 UPDATE에서 상태와 기한 재확인, IC-246 A)', 80, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102149, 1474, 'STOCK_COMMITMENT_EVENT_TYPE', 'STOCK_REASSIGN', '현재고 재배정', 'Stock Reassignment', '자리만 남김 (IC-238 A). 창고 이동은 해제(창고 이동 전환) + 새 확보로 처리해 이 값을 쓰지 않는다 (IC-359 A). CK 허용 값에서 뺀다. 열 때 정할 것: 확보 STOCK_ID가 바뀌므로 입고 예정 복합 FK(IC-199 A)와의 관계, 해제·전환 전·후 현재고 ID 컬럼 필요 여부', 90, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24');
-- INBOUND_PLAN_MOVE_REASON 입고 차수 이동 사유
INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(102150, 1475, 'INBOUND_PLAN_MOVE_REASON', 'PLAN_DELAYED', '입고 지연', 'Inbound Plan Delayed', '배정된 차수의 예정일이 밀려 다음 차수로 옮김. 요청 키 PLAN_DELAY:', 10, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102151, 1475, 'INBOUND_PLAN_MOVE_REASON', 'INSPECTION_SHORTFALL', '검수 양품 부족', 'Inspection Shortfall', '검수 뒤 남은 양품으로 이 확보를 다 채울 수 없어 옮김(행을 나누지 않음, IC-213 A). 요청 키 WMS_INSPECT:, 남은 양품 필수', 20, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102152, 1475, 'INBOUND_PLAN_MOVE_REASON', 'PRIOR_COMMITMENT_BLOCKED', '앞선 확보 미충족', 'Prior Commitment Blocked', '자기 수량은 채울 수 있었지만 앞선 확보를 다 채우지 못해 순서를 지키려고 함께 옮김 (IC-213 A). 앞선 확보 ID 필수', 30, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102153, 1475, 'INBOUND_PLAN_MOVE_REASON', 'MANUAL_REASSIGNMENT', '관리자 재배정', 'Manual Reassignment', 'MD·관리자가 배정 계획을 바꿔 옮김. 요청 키 PLAN_DELAY:(MD 재배정) 또는 ADMIN:', 40, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24');
-- INBOUND_PLAN_TYPE 입고 예정 유형
INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(102154, 1476, 'INBOUND_PLAN_TYPE', 'PRODUCTION', '생산·구매 입고', 'Production or Purchase Inbound', '판매 상품 생산 입고, 사은품·운영자재 구매 입고 (6-1 A, IC-49 C)', 10, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102155, 1476, 'INBOUND_PLAN_TYPE', 'TRANSFER', '창고 이동', 'Warehouse Transfer', '판매 상품의 창고 간 이동. 도착 창고 행에 만들고 출발 현재고 필수 (IC-358 C)', 20, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24');
-- INBOUND_PLAN_STATUS 입고 예정 상태
INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(102156, 1477, 'INBOUND_PLAN_STATUS', 'PLANNED', '예정', 'Planned', NULL, 10, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102157, 1477, 'INBOUND_PLAN_STATUS', 'PARTIALLY_RECEIVED', '일부 입고', 'Partially Received', '도착 수량이 예정보다 적음. 닫을 때 남은 수량은 다음 차수로 넘기거나 취소하고, 창고 이동은 분실로도 정리한다(잔량 정리 수량, 6-3 B, 5-9 A, IC-436 A)', 20, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102158, 1477, 'INBOUND_PLAN_STATUS', 'COMPLETED', '완료', 'Completed', '끝 상태', 30, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102159, 1477, 'INBOUND_PLAN_STATUS', 'CANCELED', '취소', 'Canceled', '끝 상태. 배정된 확보는 다음 차수로 옮기거나 공급 곤란으로 해제 (5-9 A)', 40, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24');
-- INBOUND_PLAN_CLOSE_REASON 입고 차수 종료 사유
INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(102160, 1478, 'INBOUND_PLAN_CLOSE_REASON', 'FULL_RECEIPT', '전량 입고', 'Full Receipt', '예정 수량을 모두 받고 닫음 (생산·구매 입고는 입고 = 예정, 창고 이동은 입고 = 출발 수량이고 출발하지 않은 수량은 취소 수량, 완료, IC-477 A)', 10, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102161, 1478, 'INBOUND_PLAN_CLOSE_REASON', 'SUPPLY_SHORTAGE', '공급 수량 부족', 'Supply Shortage', '공장이 예정만큼 만들거나 보내지 못해 남은 수량을 받지 않고 닫음 (생산·구매 입고, 완료)', 20, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102162, 1478, 'INBOUND_PLAN_CLOSE_REASON', 'TRANSFER_SHORTAGE', '이동 도착 차이', 'Transfer Shortage', '창고 이동에서 출발한 수량보다 적게 도착한 채 닫음(입고 < 출발 수량, IC-477 A). 분실 수량은 잔량 정리에서 확정 (창고 이동, 완료)', 30, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102163, 1478, 'INBOUND_PLAN_CLOSE_REASON', 'PLAN_REVOKED', '입고 계획 철회', 'Plan Withdrawn', '받기 전에 계획을 철회 (입고 0, 취소)', 40, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102164, 1478, 'INBOUND_PLAN_CLOSE_REASON', 'OTHER', '기타', 'Other', '위에 없는 원인. 내용은 관리자 작업 로그 (완료·취소)', 50, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24');
-- INBOUND_PLAN_DELAY_REASON 입고 지연 사유
INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(102165, 1479, 'INBOUND_PLAN_DELAY_REASON', 'PRODUCTION_DELAY', '생산 지연', 'Production Delay', NULL, 10, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102166, 1479, 'INBOUND_PLAN_DELAY_REASON', 'CARGO_SHIPMENT_DELAY', '선적 지연', 'Shipping Delay', '해외 생산', 20, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102167, 1479, 'INBOUND_PLAN_DELAY_REASON', 'QUALITY_ISSUE', '품질 문제', 'Quality Issue', NULL, 30, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102168, 1479, 'INBOUND_PLAN_DELAY_REASON', 'OTHER', '기타', 'Other', NULL, 40, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24');
-- STOCK_EXCEPTION_TYPE 재고 예외 유형
INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(102174, 1481, 'STOCK_EXCEPTION_TYPE', 'INV_WMS_RECONCILIATION', 'INV·WMS 대사 차이', 'INV-WMS Reconciliation Difference', '대사. 대상 판매 상품·사은품·운영자재 현재고 (IC-48 A). 매일 INV 실물 합계와 WMS 선반 합계 비교 (1-8 A)', 10, 'Y', '판매 상품', NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102175, 1481, 'STOCK_EXCEPTION_TYPE', 'INTERNAL_RECONCILIATION_PHYSICAL', '내부 대사 ① 실물', 'Internal Reconciliation (Physical)', '대사. 대상 현재고. 실물 = 전날 스냅샷 + 당일 원장 (8-3 A)', 20, 'Y', '현재고', NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102176, 1481, 'STOCK_EXCEPTION_TYPE', 'INTERNAL_RECONCILIATION_COMMITMENT', '내부 대사 ② 확보', 'Internal Reconciliation (Commitment)', '대사. 대상 현재고. 예약·할당 = 확보 행 남은 수량 합계', 30, 'Y', '현재고', NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102177, 1481, 'STOCK_EXCEPTION_TYPE', 'INTERNAL_RECONCILIATION_INBOUND_PLAN', '내부 대사 ③ 입고 예정', 'Internal Reconciliation (Inbound Plan)', '대사. 대상 입고 예정. 확보 수량 = 배정된 확보 합계', 40, 'Y', '입고 예정', NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102178, 1481, 'STOCK_EXCEPTION_TYPE', 'INTERNAL_RECONCILIATION_HOLD', '내부 대사 ⑤ 보류', 'Internal Reconciliation (Hold)', '대사. 대상 현재고. 보류 = 진행 중 보류 건의 남은 수량 합계 (IC-52 C). 보류 건별로 보류 설정·정상 해제·불량 전환도 맞춘다 (IC-298 B, 대상 보류 건 IC-349 A)', 50, 'Y', '현재고', NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102179, 1481, 'STOCK_EXCEPTION_TYPE', 'INTERNAL_RECONCILIATION_TRANSFER', '내부 대사 ⑥ 창고 이동', 'Internal Reconciliation (Warehouse Transfer)', '대사. 대상 입고 예정(창고 이동). 진행 중이면 출발 원장 합계 = 출발 수량 캐시 ≤ 예정 수량이고 도착 원장 합계 ≤ 출발 원장 합계, 종결이면 출발 원장 합계 = 도착 원장 합계 (IC-361 B, IC-466 B)', 60, 'Y', '입고 예정', NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102278, 1481, 'STOCK_EXCEPTION_TYPE', 'INTERNAL_RECONCILIATION_FREEBIE', '내부 대사 ⑦ 사은품 예약', 'Internal Reconciliation (Free Gift Reservation)', '대사. 대상 사은품 현재고. 예약 수량 = 주문 부가 정보에서 이 현재고를 가리키고 예약 상태가 예약 중인 사은품 수량 합계 (내부 대사 ②와 같은 방식, 주문 OC-362 A~OC-364 A, IC-537 A)', 70, 'Y', '사은품 현재고', NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102180, 1481, 'STOCK_EXCEPTION_TYPE', 'INTERNAL_RECONCILIATION_MONTHLY', '내부 대사 ④ 월 수불', 'Internal Reconciliation (Monthly Movement)', '대사. 대상 현재고. 비교 구분 실물 합계. 전월말 실물 + 월 누계 입고 − 출고 − 처분 + 조정 + 창고 이동 + 세트 전환 = 당월말 실물 (월 마감 때, IC-7 A, IC-380 A)', 80, 'Y', '현재고', NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102181, 1481, 'STOCK_EXCEPTION_TYPE', 'FIELD_DISCOVERY', '현장 발견', 'Field Discovery', '대상 판매 상품·사은품·운영자재 현재고 (IC-48 A). 대사 없이 창고에서 발견한 차이를 직접 등록 (7-7 A). 피킹 결품은 결품 트랜잭션이 확인 중으로 만들고(같은 현재고에 확인 중 행이 있으면 처리 내용에 덧붙임), 담당자가 위치를 다시 찾아 초과 발견 조정 또는 못 찾음으로 종결한다 (IC-518 B, IC-519 A, IC-522 A). 1차에 담당자가 직접 등록해 실사 조정(분실, 파손, 초과 발견, 입력 오류 정정, 원인 불명)으로 닫는 것도 쓴다 (IC-542 A)', 90, 'Y', '판매 상품', NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102182, 1481, 'STOCK_EXCEPTION_TYPE', 'EXPIRED_RESERVATION', '만료 지난 예약', 'Expired Reservation Remaining', '신호 1. 대상 확보. 만료 배치 실패', 100, 'Y', '확보', NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102183, 1481, 'STOCK_EXCEPTION_TYPE', 'INSPECTION_BACKLOG', '검수 대기 적체', 'Inspection Backlog', '신호 2. 대상 현재고. 기준 일수보다 오래된 생산·반품(고객 직접 반품 포함)·반송 입고분이 아직 검수 대기 (원장 입고 행의 처리 시각으로 판정, IC-2 B, IC-90 B)', 110, 'Y', '현재고', NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102184, 1481, 'STOCK_EXCEPTION_TYPE', 'OVERDUE_INBOUND_PLAN', '예정일 지난 미입고', 'Overdue Inbound Plan', '신호 4. 대상 입고 예정', 120, 'Y', '입고 예정', NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102185, 1481, 'STOCK_EXCEPTION_TYPE', 'LONG_HOLD', '오래된 보류', 'Long Hold', '신호 6. 대상 현재고. 진행 중 보류 건의 해제 예정일이 지났거나, 해제 예정일이 없고 시작 일시 + 기준 일수가 지남 (IC-56 A)', 130, 'Y', '현재고', NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102186, 1481, 'STOCK_EXCEPTION_TYPE', 'RESTOCK_DEMAND', '재입고 수요', 'Restock Demand', '신호 7. 대상 현재고. 살 수 있는 수가 0인데 재입고 신청이 기준 수 이상 (생산 판단 참고)', 140, 'Y', '현재고', NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102187, 1481, 'STOCK_EXCEPTION_TYPE', 'LOW_STOCK', '리오더 기준 도달', 'Reorder Point Reached', '신호 9. 대상 현재고. 판매 가능 + 입고 기간 안 진행 중 입고 예정의 남은 수량(예정 − 검수 양품 − 검수 불량 − 확보, 음수면 0) <= REORDER_POINT_QTY. 사은품은 증정 가능, 운영자재는 정상에 남은 수량(예정 − 입고)을 더한다. 대상 판매 상품·사은품·운영자재 현재고 (IC-3 A, IC-8 A, IC-20 B, IC-49 C)', 150, 'Y', '현재고', NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24');
-- STOCK_EXCEPTION_STATUS 재고 예외 상태
INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(102188, 1482, 'STOCK_EXCEPTION_STATUS', 'CHECKING', '확인 중', 'Checking', NULL, 10, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102189, 1482, 'STOCK_EXCEPTION_STATUS', 'ADJUSTED', '조정 완료', 'Adjusted', '대사·현장 발견. 실사 조정 원장을 넣음 (7-7 A)', 20, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102190, 1482, 'STOCK_EXCEPTION_STATUS', 'NO_ADJUSTMENT', '조정 없음', 'No Adjustment', '대사·현장 발견. 실사 결과 INV가 맞음', 30, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102191, 1482, 'STOCK_EXCEPTION_STATUS', 'RESOLVED', '처리 완료', 'Resolved', '감시 신호', 40, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24');
-- STOCK_RECONCILIATION_BUCKET 재고 대사 비교 수량 구분
INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(102192, 1483, 'STOCK_RECONCILIATION_BUCKET', 'PHYSICAL_TOTAL', '실물 합계', 'Physical Total', 'INV·WMS 대사, 내부 대사 ④. 판매 상품은 PHYSICAL_TOTAL_QTY (IC-12 A, IC-50 A)', 10, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102193, 1483, 'STOCK_RECONCILIATION_BUCKET', 'NORMAL', '정상', 'Normal', '내부 대사 ①', 20, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102194, 1483, 'STOCK_RECONCILIATION_BUCKET', 'INSPECTION_PENDING', '검수 대기', 'Inspection Pending', '내부 대사 ①', 30, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102195, 1483, 'STOCK_RECONCILIATION_BUCKET', 'DEFECTIVE', '불량', 'Defective', '내부 대사 ①', 40, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102196, 1483, 'STOCK_RECONCILIATION_BUCKET', 'HOLD', '보류', 'Hold', '내부 대사 ①⑤', 50, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102197, 1483, 'STOCK_RECONCILIATION_BUCKET', 'RESERVED', '예약', 'Reserved', '내부 대사 ②', 60, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102198, 1483, 'STOCK_RECONCILIATION_BUCKET', 'ALLOCATED', '할당', 'Allocated', '내부 대사 ②', 70, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102199, 1483, 'STOCK_RECONCILIATION_BUCKET', 'INBOUND_PLAN_COMMITTED', '입고 예정 확보', 'Inbound Plan Committed', '내부 대사 ③', 80, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102200, 1483, 'STOCK_RECONCILIATION_BUCKET', 'HOLD_SET', '보류 설정', 'Hold Set', '내부 대사 ⑤ 보류 건별. 보류 설정 원장 순합계 = 보류 건의 보류 수량 (IC-298 B, IC-349 A)', 90, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102201, 1483, 'STOCK_RECONCILIATION_BUCKET', 'HOLD_RELEASE', '정상 해제', 'Hold Released to Normal', '내부 대사 ⑤ 보류 건별. 보류 해제 원장 합계 = 정상 해제 수량 (IC-298 B, IC-349 A)', 100, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102202, 1483, 'STOCK_RECONCILIATION_BUCKET', 'HOLD_TO_DEFECT', '불량 전환', 'Hold Moved to Defective', '내부 대사 ⑤ 보류 건별. 보류에서의 불량 전환 원장 합계 = 불량 전환 수량 (IC-298 B, IC-349 A)', 110, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102203, 1483, 'STOCK_RECONCILIATION_BUCKET', 'TRANSFER_SHIPPED', '이동 출고', 'Transfer Shipped', '내부 대사 ⑥ 진행 중 이동. 장부 = 입고 예정의 출발 수량 캐시, 비교 = 출발 원장 합계. 다르거나 예정보다 많을 때 차이 (IC-361 B, IC-466 B)', 120, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102204, 1483, 'STOCK_RECONCILIATION_BUCKET', 'TRANSFER_RECEIVED', '이동 입고', 'Transfer Received', '내부 대사 ⑥ 종결된 이동. 장부 = 출발 원장 합계, 비교 = 도착 원장 합계(이동 중 분실 정리 행 포함) (IC-361 B, IC-362 B)', 130, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24');
-- STOCK_RECONCILIATION_TARGET 재고 대사 대상 종류
INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(102205, 1484, 'STOCK_RECONCILIATION_TARGET', 'STOCK', '판매 상품 현재고', 'Stock on Hand', 'INV·WMS 대사, 내부 대사 ①②④⑤', 10, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102206, 1484, 'STOCK_RECONCILIATION_TARGET', 'FREEBIE_STOCK', '사은품 현재고', 'Free Gift Stock', 'INV·WMS 대사 (IC-48 A), 내부 대사 ⑦ (IC-537 A)', 20, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102207, 1484, 'STOCK_RECONCILIATION_TARGET', 'SUPPLY_STOCK', '운영자재 현재고', 'Operating Supply Stock', 'INV·WMS 대사 (IC-48 A)', 30, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102208, 1484, 'STOCK_RECONCILIATION_TARGET', 'INBOUND_PLAN', '입고 예정', 'Inbound Plan', '내부 대사 ③⑥', 40, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24');
-- STOCK_RECONCILIATION_SCOPE 재고 대사 비교 범위
INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(102209, 1485, 'STOCK_RECONCILIATION_SCOPE', 'ALL', '전체', 'All', '대상 종류 전체 (IC-339 A). 최근 결과는 이 범위의 실행에서 고른다 (IC-344 A)', 10, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102210, 1485, 'STOCK_RECONCILIATION_SCOPE', 'SKU_LIST', 'SKU 지정', 'SKU List', '지정한 SKU만. 조건은 SCOPE_FILTER_JSON', 20, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102211, 1485, 'STOCK_RECONCILIATION_SCOPE', 'STYLE', '스타일 지정', 'Style', '지정한 스타일의 SKU만. 조건은 SCOPE_FILTER_JSON', 30, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102212, 1485, 'STOCK_RECONCILIATION_SCOPE', 'WAREHOUSE', '창고 지정', 'Warehouse', '지정한 창고의 현재고 행만. 조건은 SCOPE_FILTER_JSON의 창고 ID (IC-369 A). 예: 부산 보관센터 실사 뒤 부산만 재대사', 40, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24');
-- STOCK_RECONCILIATION_RUN_STATUS 재고 대사 실행 상태
INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(102213, 1486, 'STOCK_RECONCILIATION_RUN_STATUS', 'RUNNING', '실행 중', 'Running', NULL, 10, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102214, 1486, 'STOCK_RECONCILIATION_RUN_STATUS', 'COMPLETED', '완료', 'Completed', '건수 3개를 채움', 20, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102215, 1486, 'STOCK_RECONCILIATION_RUN_STATUS', 'FAILED', '실패', 'Failed', '실패 내용을 채움', 30, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24');
-- STOCK_RECONCILIATION_RUN_OUTCOME 재고 대사 결과
INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(102216, 1487, 'STOCK_RECONCILIATION_RUN_OUTCOME', 'MATCHED', '일치', 'Matched', '예정 대상을 모두 비교했고 차이 0 (IC-335 A)', 10, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102217, 1487, 'STOCK_RECONCILIATION_RUN_OUTCOME', 'DIFFERENCE_FOUND', '차이 발견', 'Difference Found', '예정 대상을 모두 비교했고 차이 있음', 20, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102218, 1487, 'STOCK_RECONCILIATION_RUN_OUTCOME', 'NO_TARGET', '비교 대상 없음', 'No Target', '예정 0. 예: 사은품이 없는 날의 사은품 대사, 진행 중 입고 예정이 없는 날의 내부 대사 ③', 30, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102219, 1487, 'STOCK_RECONCILIATION_RUN_OUTCOME', 'PARTIAL', '일부만 비교', 'Partially Compared', '미비교가 1건 이상. 전부 일치로 볼 수 없다', 40, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24');
-- STOCK_RECONCILIATION_EXECUTION_TRIGGER 재고 대사 실행 계기
INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(102220, 1488, 'STOCK_RECONCILIATION_EXECUTION_TRIGGER', 'SCHEDULED', '정기', 'Scheduled', '야간 배치 (IC-337 A). 배치 실행 이력 필수', 10, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102221, 1488, 'STOCK_RECONCILIATION_EXECUTION_TRIGGER', 'MANUAL', '수동', 'Manual', '담당자 재점검', 20, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102222, 1488, 'STOCK_RECONCILIATION_EXECUTION_TRIGGER', 'RETRY', '실패 재실행', 'Retry', '실패한 실행을 다시 돌림. 재실행 대상 필수', 30, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102223, 1488, 'STOCK_RECONCILIATION_EXECUTION_TRIGGER', 'AFTER_RECLOSE', '재마감 뒤 재대사', 'After Reclose', '마감 수정·재마감으로 바뀐 지난 기준일을 다시 대사. 배치 실행 이력 필수', 40, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24');
-- STOCK_RECONCILIATION_FAILURE_REASON 재고 대사 실패 사유
INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(102224, 1489, 'STOCK_RECONCILIATION_FAILURE_REASON', 'SOURCE_READ_FAILED', '비교 자료 읽기 실패', 'Source Read Failed', '장부·WMS·스냅샷·확보를 읽다 실패 (IC-345 A)', 10, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102225, 1489, 'STOCK_RECONCILIATION_FAILURE_REASON', 'COMPARISON_TIMEOUT', '비교 시간 초과', 'Comparison Timeout', '비교 쿼리가 제한 시간을 넘음', 20, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102226, 1489, 'STOCK_RECONCILIATION_FAILURE_REASON', 'RESULT_WRITE_FAILED', '결과 저장 실패', 'Result Write Failed', '완료·재고 예외를 한 트랜잭션으로 저장하다 롤백 (IC-343 A)', 30, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102227, 1489, 'STOCK_RECONCILIATION_FAILURE_REASON', 'ABORTED', '관리자 중단', 'Cancelled by Administrator', '관리자가 실행을 중단', 40, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102228, 1489, 'STOCK_RECONCILIATION_FAILURE_REASON', 'OTHER', '기타', 'Other', '실패 내용에 적음', 50, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24');
-- STANDARD_GRADE 기준 등급
INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(102229, 1490, 'STANDARD_GRADE', 'A', 'A 등급', 'Grade A', '판매 상위 (IC-312 A)', 10, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102230, 1490, 'STANDARD_GRADE', 'B', 'B 등급', 'Grade B', '중간', 20, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102231, 1490, 'STANDARD_GRADE', 'C', 'C 등급', 'Grade C', '하위·장기 체류', 30, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102232, 1490, 'STANDARD_GRADE', 'NONE', '등급 없음', 'No Grade', '판매 이력 없음. 현재고·이력의 등급 NULL을 기본값 찾을 때 이 값으로 읽는다. 판매 상위 누적 비율은 NULL (IC-312 A)', 40, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24');
-- GRADE_BAND_BASIS 등급 구간 비율 계산 기준
INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(102233, 1491, 'GRADE_BAND_BASIS', 'SKU_COUNT_SHARE', 'SKU 순위 비율', 'SKU Count Share', '판매 순위 / SKU 수. 5종 중 1위는 20%', 10, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102234, 1491, 'GRADE_BAND_BASIS', 'SALES_QTY_SHARE', '판매 수량 누계 비율', 'Sales Quantity Share', '판매 수량 누계 / 전체 판매 수량. 경계 규칙 필수 (CK)', 20, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24');
-- CUMULATIVE_BOUNDARY_RULE 누계 경계 비교 규칙
INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(102235, 1492, 'CUMULATIVE_BOUNDARY_RULE', 'BEFORE_ACCUMULATION', '포함 전 누계 기준', 'Before Accumulation', '그 SKU를 넣기 전 누계 < 상한이면 그 등급. 1위는 0%라 늘 A', 10, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102236, 1492, 'CUMULATIVE_BOUNDARY_RULE', 'AFTER_ACCUMULATION', '포함 후 누계 기준', 'After Accumulation', '그 SKU를 넣은 뒤 누계 ≤ 상한이면 그 등급. 1위가 60%면 C', 20, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24');
-- SALES_MEASURE 등급 산정 판매 수량 기준
INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(102237, 1493, 'SALES_MEASURE', 'ORDER_QTY', '주문 수량', 'Order Quantity', '판매 집계 주문 수량', 10, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102238, 1493, 'SALES_MEASURE', 'NET_QTY', '순판매 수량', 'Net Quantity', '주문 − 취소 − 반품', 20, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24');
-- GRADE_COHORT_SCOPE 등급 비교 대상 범위
INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(102239, 1494, 'GRADE_COHORT_SCOPE', 'ALL_SKU', '전체 판매 SKU', 'All SKUs', '모든 판매 SKU를 한 집단으로', 10, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102240, 1494, 'GRADE_COHORT_SCOPE', 'MID_CATEGORY', '관리 중분류별 SKU', 'By Middle Category', '관리 분류 중분류마다 따로. 최소 비교 SKU 수 미만 중분류는 전체 집단으로 (IC-457 A)', 20, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24');
-- SALES_TIE_RULE 판매 수량 동점 처리 규칙
INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(102241, 1495, 'SALES_TIE_RULE', 'SAME_SCORE_GROUP', '동점 동일 등급', 'Same Score Group', '같은 판매량은 같은 순위·누계로 보아 같은 등급', 10, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102242, 1495, 'SALES_TIE_RULE', 'SKU_ID_ASC', 'SKU 번호순', 'SKU ID Ascending', '같은 판매량은 SKU 번호가 작은 쪽이 앞', 20, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24');
-- SAFETY_STOCK_METHOD 안전 재고 산정 방식
INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(102243, 1496, 'SAFETY_STOCK_METHOD', 'FIXED_QTY', '고정 수량', 'Fixed Quantity', '기본 안전 재고 수량을 그대로 (지금 방식)', 10, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102244, 1496, 'SAFETY_STOCK_METHOD', 'SALES_COVER_DAYS', '판매 일수 기준', 'Sales Cover Days', '올림(일평균 판매 × 목표 일수)에 최소·최대 적용', 20, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24');
-- REORDER_POINT_METHOD 리오더 기준 산정 방식
INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(102245, 1497, 'REORDER_POINT_METHOD', 'FIXED_QTY', '고정 수량', 'Fixed Quantity', '기본 리오더 기준을 그대로. NULL이면 감시 안 함', 10, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102246, 1497, 'REORDER_POINT_METHOD', 'LEAD_TIME_DEMAND', '조달 소요 기준', 'Lead Time Demand', '올림(일평균 판매 × 표준 조달 일수) + 그 행 안전 재고', 20, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24');
-- GRADE_STANDARD_CHANGE_REASON 등급 기준 개정 사유
INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(102247, 1498, 'GRADE_STANDARD_CHANGE_REASON', 'INITIAL', '최초 등록', 'Initial', '처음 넣는 버전. 직전 버전·승인 없음 (CK)', 10, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102248, 1498, 'GRADE_STANDARD_CHANGE_REASON', 'BAND_CHANGE', '등급 구간 변경', 'Band Change', '상한 비율을 바꿈. 예: A 20 → 25%', 20, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102249, 1498, 'GRADE_STANDARD_CHANGE_REASON', 'DEFAULT_QTY_CHANGE', '기본 수량 조정', 'Default Quantity Change', '기본 안전 재고·리오더 기준·보관 센터 기본값을 바꿈. 예: A 안전 재고 5 → 8', 30, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102250, 1498, 'GRADE_STANDARD_CHANGE_REASON', 'CALCULATION_RULE_CHANGE', '산정 방식 변경', 'Calculation Rule Change', '등급 산정 규칙·자동 계산 방식을 바꿈. 예: 관측 3 → 6개월', 40, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102251, 1498, 'GRADE_STANDARD_CHANGE_REASON', 'CORRECTION', '입력 오류 정정', 'Correction', '잘못 넣은 버전을 새 버전으로 바꿈. 상세 필수 (CK)', 50, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102252, 1498, 'GRADE_STANDARD_CHANGE_REASON', 'OTHER', '기타', 'Other', '상세 필수 (CK)', 60, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V24');
-- STOCK_POLICY 재고 정책 기준값
INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(102409, 1547, 'STOCK_POLICY', 'REORDER_LEAD_DAYS_SALE', '판매 상품 리오더 입고 기간', 'Reorder Inbound Window (Sale)', '판매 상품 리오더 기준을 계산할 때 쓰는 입고 소요 기간 (IC-20 B, CM-51 A) 화면에서 고칠 수 없고 Flyway로만 바꾼다. 이 기능을 구현하는 차수에 수정 허용을 다시 검토한다 (구현 IM-992 A).', 10, 'N', '30', 'DAY', 'INTEGER', '1', '365', 'SYSTEM', 'FLYWAY:V24'),
(102411, 1547, 'STOCK_POLICY', 'LOW_REMAINING_DISPLAY_QTY', '잔여 수량 표시 기준', 'Low Remaining Display Quantity', 'SKU 판매 가능 합계가 1 이상이고 이 수량 이하이면 상품 상세에 잔여 수량을 보인다 (구현 IM-41 A, CM-51 A)', 20, 'Y', '5', 'PIECE', 'INTEGER', '1', '20', 'SYSTEM', 'FLYWAY:V24'),
(102412, 1547, 'STOCK_POLICY', 'RESTOCK_NOTIFY_MIN_QTY', '재입고 알림 기준 수량', 'Restock Notification Min Quantity', '재입고 알림을 보내는 기준 수량. 재입고 알림은 후속 차수 (5-5 B, CM-51 A) 화면에서 고칠 수 없고 Flyway로만 바꾼다 (구현 IM-965 A).', 30, 'N', '3', 'PIECE', 'INTEGER', NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102413, 1547, 'STOCK_POLICY', 'STOCKTAKE_APPROVAL_QTY', '실사 조정 승인 기준 수량', 'Stocktake Approval Threshold', '원장에 넣을 때 적용 승인 기준 수량으로 복사. 값은 구현 IM-97 A 설정값 (CM-40 A) (CM-51 A로 확정)', 40, 'Y', '10', 'PIECE', 'INTEGER', '1', '1000', 'SYSTEM', 'FLYWAY:V24'),
(102414, 1547, 'STOCK_POLICY', 'DAILY_CLOSING_TIME', '재고 마감 시각', 'Daily Stock Closing Time', '재고 일 마감과 일 스냅샷의 기준 시각. 일 스냅샷은 2차 (8-1 A, CM-51 A) 화면에서 고칠 수 없고 Flyway로만 바꾼다 (구현 IM-965 A).', 50, 'N', '00:00', 'TIME_OF_DAY', 'TIME', NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102415, 1547, 'STOCK_POLICY', 'INSPECTION_BACKLOG_DAYS', '검수 대기 적체 일수', 'Inspection Backlog Days', '입고 뒤 이 일수가 지나도 검수가 끝나지 않으면 검수 대기 적체 감시 신호를 올린다. 감시 신호는 2차 (8-8 B, CM-49 A, IC-540 A) 화면에서 고칠 수 없고 Flyway로만 바꾼다. 이 기능을 구현하는 차수에 수정 허용을 다시 검토한다 (구현 IM-992 A).', 60, 'N', '3', 'DAY', 'INTEGER', '1', '30', 'SYSTEM', 'FLYWAY:V24'),
(102417, 1547, 'STOCK_POLICY', 'RESTOCK_DEMAND_COUNT', '재입고 수요 신호 기준 신청 수', 'Restock Demand Request Count', '품절 SKU의 재입고 알림 신청이 이 수 이상이면 재입고 수요 감시 신호를 올린다. 감시 신호는 2차 (8-8 B, CM-49 A, IC-540 A) 화면에서 고칠 수 없고 Flyway로만 바꾼다 (구현 IM-965 A).', 70, 'N', '30', 'COUNT', 'INTEGER', NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102418, 1547, 'STOCK_POLICY', 'INBOUND_WAIT_DUE_DAYS', '입고 차수 배정 대기 기한', 'Inbound Plan Wait Due Days', '입고 예정 차수 배정을 기다리는 재고 확보의 대기 기한 일수 (IC-180 A, CM-51 A) 화면에서 고칠 수 없고 Flyway로만 바꾼다 (구현 IM-965 A).', 80, 'N', '14', 'DAY', 'INTEGER', NULL, NULL, 'SYSTEM', 'FLYWAY:V24'),
(102419, 1547, 'STOCK_POLICY', 'TRANSFER_ARRIVAL_DUE_HOURS', '창고 이동 도착 확인 기한', 'Warehouse Transfer Arrival Due Hours', '출발 일시 + 이 값. 값은 구현 IM-289 A 설정값 (CM-40 A) (CM-51 A로 확정)', 90, 'Y', '48', 'HOUR', 'INTEGER', '1', '336', 'SYSTEM', 'FLYWAY:V24'),
(102421, 1547, 'STOCK_POLICY', 'CORPORATE_TAX_FILING_DUE', '12월 결산 법인세 신고기한', 'Corporate Tax Filing Due', '월-일. 원장 보관 기산. 외부감사 법인의 신고기한 연장 1개월(법인세법 60조 7항)까지 넣은 가장 늦은 기한이라 연장하지 않은 해에도 한 달 더 보관한다 [확인 필요: 세무] (CM-51 A로 확정) 화면에서 고칠 수 없고 Flyway로만 바꾼다 (구현 IM-571 B).', 100, 'N', '04-30', NULL, 'TEXT', NULL, NULL, 'SYSTEM', 'FLYWAY:V24');

-- 그룹을 쓰는 업무 컬럼 (CM-13 A, CHECK 적용 여부 CM-14 A)
INSERT INTO SYS_CODE_GROUP_COLUMN (CODE_GROUP_ID, TABLE_NM, COLUMN_NM, CHECK_CONSTRAINT_YN, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(1141, 'INV_STOCK', 'STYLE_COMPOSITION_TYPE_CD', 'Y', 'SYSTEM', 'FLYWAY:V24'),
(1461, 'INV_STOCK', 'STOCK_GRADE_CD', 'Y', 'SYSTEM', 'FLYWAY:V24'),
(1490, 'INV_STOCK', 'STOCK_GRADE_CANDIDATE_CD', 'Y', 'SYSTEM', 'FLYWAY:V24'),
(1183, 'INV_STOCK', 'CREATED_BY_TYPE_CD', 'Y', 'SYSTEM', 'FLYWAY:V24'),
(1183, 'INV_STOCK', 'UPDATED_BY_TYPE_CD', 'Y', 'SYSTEM', 'FLYWAY:V24'),
(1462, 'INV_STOCK_LEDGER', 'STOCK_LEDGER_REASON_CD', 'Y', 'SYSTEM', 'FLYWAY:V24'),
(1463, 'INV_STOCK_LEDGER', 'ADJUSTMENT_DETAIL_REASON_CD', 'Y', 'SYSTEM', 'FLYWAY:V24'),
(1464, 'INV_STOCK_LEDGER', 'DEFECT_REASON_CD', 'Y', 'SYSTEM', 'FLYWAY:V24'),
(1183, 'INV_STOCK_LEDGER', 'CREATED_BY_TYPE_CD', 'Y', 'SYSTEM', 'FLYWAY:V24'),
(1183, 'INV_STOCK_LEDGER', 'UPDATED_BY_TYPE_CD', 'Y', 'SYSTEM', 'FLYWAY:V24'),
(1472, 'INV_STOCK_COMMITMENT', 'STOCK_COMMITMENT_STATUS_CD', 'Y', 'SYSTEM', 'FLYWAY:V24'),
(1473, 'INV_STOCK_COMMITMENT', 'RELEASE_REASON_CD', 'Y', 'SYSTEM', 'FLYWAY:V24'),
(1183, 'INV_STOCK_COMMITMENT', 'CREATED_BY_TYPE_CD', 'Y', 'SYSTEM', 'FLYWAY:V24'),
(1183, 'INV_STOCK_COMMITMENT', 'UPDATED_BY_TYPE_CD', 'Y', 'SYSTEM', 'FLYWAY:V24'),
(1474, 'INV_STOCK_COMMITMENT_EVENT', 'STOCK_COMMITMENT_EVENT_TYPE_CD', 'Y', 'SYSTEM', 'FLYWAY:V24'),
(1472, 'INV_STOCK_COMMITMENT_EVENT', 'BEFORE_STATUS_CD', 'Y', 'SYSTEM', 'FLYWAY:V24'),
(1472, 'INV_STOCK_COMMITMENT_EVENT', 'AFTER_STATUS_CD', 'Y', 'SYSTEM', 'FLYWAY:V24'),
(1473, 'INV_STOCK_COMMITMENT_EVENT', 'RELEASE_REASON_CD', 'Y', 'SYSTEM', 'FLYWAY:V24'),
(1475, 'INV_STOCK_COMMITMENT_EVENT', 'INBOUND_PLAN_MOVE_REASON_CD', 'Y', 'SYSTEM', 'FLYWAY:V24'),
(1183, 'INV_STOCK_COMMITMENT_EVENT', 'CREATED_BY_TYPE_CD', 'Y', 'SYSTEM', 'FLYWAY:V24'),
(1183, 'INV_STOCK_COMMITMENT_EVENT', 'UPDATED_BY_TYPE_CD', 'Y', 'SYSTEM', 'FLYWAY:V24'),
(1476, 'INV_INBOUND_PLAN', 'INBOUND_PLAN_TYPE_CD', 'Y', 'SYSTEM', 'FLYWAY:V24'),
(1477, 'INV_INBOUND_PLAN', 'INBOUND_PLAN_STATUS_CD', 'Y', 'SYSTEM', 'FLYWAY:V24'),
(1478, 'INV_INBOUND_PLAN', 'INBOUND_PLAN_CLOSE_REASON_CD', 'Y', 'SYSTEM', 'FLYWAY:V24'),
(1479, 'INV_INBOUND_PLAN', 'DELAY_REASON_CD', 'Y', 'SYSTEM', 'FLYWAY:V24'),
(1142, 'INV_INBOUND_PLAN', 'PREORDER_SUSPENSION_REASON_CD', 'Y', 'SYSTEM', 'FLYWAY:V24'),
(1183, 'INV_INBOUND_PLAN', 'CREATED_BY_TYPE_CD', 'Y', 'SYSTEM', 'FLYWAY:V24'),
(1183, 'INV_INBOUND_PLAN', 'UPDATED_BY_TYPE_CD', 'Y', 'SYSTEM', 'FLYWAY:V24'),
(1481, 'INV_STOCK_EXCEPTION', 'STOCK_EXCEPTION_TYPE_CD', 'Y', 'SYSTEM', 'FLYWAY:V24'),
(1482, 'INV_STOCK_EXCEPTION', 'STOCK_EXCEPTION_STATUS_CD', 'Y', 'SYSTEM', 'FLYWAY:V24'),
(1483, 'INV_STOCK_EXCEPTION', 'RECONCILIATION_BUCKET_CD', 'Y', 'SYSTEM', 'FLYWAY:V24'),
(1183, 'INV_STOCK_EXCEPTION', 'CREATED_BY_TYPE_CD', 'Y', 'SYSTEM', 'FLYWAY:V24'),
(1183, 'INV_STOCK_EXCEPTION', 'UPDATED_BY_TYPE_CD', 'Y', 'SYSTEM', 'FLYWAY:V24'),
(1481, 'INV_RECONCILIATION_RUN', 'RECONCILIATION_TYPE_CD', 'Y', 'SYSTEM', 'FLYWAY:V24'),
(1484, 'INV_RECONCILIATION_RUN', 'RECONCILIATION_TARGET_CD', 'Y', 'SYSTEM', 'FLYWAY:V24'),
(1485, 'INV_RECONCILIATION_RUN', 'RECONCILIATION_SCOPE_CD', 'Y', 'SYSTEM', 'FLYWAY:V24'),
(1486, 'INV_RECONCILIATION_RUN', 'RECONCILIATION_RUN_STATUS_CD', 'Y', 'SYSTEM', 'FLYWAY:V24'),
(1487, 'INV_RECONCILIATION_RUN', 'RUN_OUTCOME_CD', 'N', 'SYSTEM', 'FLYWAY:V24'),
(1488, 'INV_RECONCILIATION_RUN', 'EXECUTION_TRIGGER_CD', 'Y', 'SYSTEM', 'FLYWAY:V24'),
(1489, 'INV_RECONCILIATION_RUN', 'FAILURE_REASON_CD', 'Y', 'SYSTEM', 'FLYWAY:V24'),
(1183, 'INV_RECONCILIATION_RUN', 'CREATED_BY_TYPE_CD', 'Y', 'SYSTEM', 'FLYWAY:V24'),
(1183, 'INV_RECONCILIATION_RUN', 'UPDATED_BY_TYPE_CD', 'Y', 'SYSTEM', 'FLYWAY:V24'),
(1490, 'INV_STOCK_GRADE_STANDARD', 'STANDARD_GRADE_CD', 'Y', 'SYSTEM', 'FLYWAY:V24'),
(1491, 'INV_STOCK_GRADE_STANDARD', 'GRADE_BAND_BASIS_CD', 'Y', 'SYSTEM', 'FLYWAY:V24'),
(1492, 'INV_STOCK_GRADE_STANDARD', 'CUMULATIVE_BOUNDARY_RULE_CD', 'Y', 'SYSTEM', 'FLYWAY:V24'),
(1493, 'INV_STOCK_GRADE_STANDARD', 'SALES_MEASURE_CD', 'Y', 'SYSTEM', 'FLYWAY:V24'),
(1494, 'INV_STOCK_GRADE_STANDARD', 'GRADE_COHORT_SCOPE_CD', 'Y', 'SYSTEM', 'FLYWAY:V24'),
(1495, 'INV_STOCK_GRADE_STANDARD', 'SALES_TIE_RULE_CD', 'Y', 'SYSTEM', 'FLYWAY:V24'),
(1496, 'INV_STOCK_GRADE_STANDARD', 'SAFETY_STOCK_METHOD_CD', 'Y', 'SYSTEM', 'FLYWAY:V24'),
(1497, 'INV_STOCK_GRADE_STANDARD', 'REORDER_POINT_METHOD_CD', 'Y', 'SYSTEM', 'FLYWAY:V24'),
(1498, 'INV_STOCK_GRADE_STANDARD', 'GRADE_STANDARD_CHANGE_REASON_CD', 'Y', 'SYSTEM', 'FLYWAY:V24'),
(1183, 'INV_STOCK_GRADE_STANDARD', 'CREATED_BY_TYPE_CD', 'Y', 'SYSTEM', 'FLYWAY:V24'),
(1183, 'INV_STOCK_GRADE_STANDARD', 'UPDATED_BY_TYPE_CD', 'Y', 'SYSTEM', 'FLYWAY:V24'),
(1183, 'INV_STOCK_GRADE_STANDARD', 'DELETED_BY_TYPE_CD', 'Y', 'SYSTEM', 'FLYWAY:V24');
