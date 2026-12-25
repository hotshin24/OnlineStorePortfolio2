-- V89__code_inv_phase2.sql: 공통코드 그룹 13개, 값 70개, 사용 칸 34개. 앞 번호까지 만든 테이블이 쓰는 것 가운데 아직 없는 것
-- tools/pdfgen/ddl/gen_next.py가 단일 출처에서 만든다. 손으로 고치지 않는다.
-- 근거: IC-550 A~IC-555 A, WC-274 A, 공통코드 CM-9 A·CM-13 A

SET NAMES utf8mb4;

INSERT INTO SYS_CODE_GROUP (CODE_GROUP_ID, CODE_GROUP_CD, CODE_GROUP_NM, CODE_GROUP_ENGLISH_NM, OWNER_DOMAIN_CD, ATTR1_NM, ATTR1_TYPE_CD, ATTR1_REF_GROUP_CD, ATTR2_NM, ATTR2_TYPE_CD, ATTR2_REF_GROUP_CD, ATTR3_NM, ATTR3_TYPE_CD, ATTR3_REF_GROUP_CD, ATTR4_NM, ATTR4_TYPE_CD, ATTR4_REF_GROUP_CD, ATTR5_NM, ATTR5_TYPE_CD, ATTR5_REF_GROUP_CD, CODE_GROUP_DESC, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(1465, 'STOCK_HOLD_REASON', '보류 사유', 'Hold Reason', 'INV', NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V89'),
(1466, 'HOLD_ORIGIN_TYPE', '보류 발생 경로', 'Hold Origin Type', 'INV', NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V89'),
(1467, 'HOLD_STATUS', '보류 상태', 'Hold Status', 'INV', NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V89'),
(1468, 'HOLD_PRIORITY', '보류 처리 우선순위', 'Hold Priority', 'INV', NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V89'),
(1469, 'SAFETY_STOCK_CHANGE_REASON', '안전 재고 변경 사유', 'Safety Stock Change Reason', 'INV', NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V89'),
(1470, 'SAFETY_STOCK_CHANGE_CHANNEL', '안전 재고 변경 경로', 'Safety Stock Change Channel', 'INV', NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V89'),
(1471, 'ADMIN_CHANGE_REASON', '관리자 변경 사유', 'Administrator Change Reason', 'INV', NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V89'),
(1480, 'MONTHLY_CLOSING_STATUS', '월 마감 상태', 'Monthly Closing Status', 'INV', NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V89'),
(1499, 'FREEBIE_ISSUE_STATUS', '사은품 증정 운영 상태', 'Free Gift Issue Status', 'INV', NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V89'),
(1500, 'ISSUE_STOP_REASON', '사은품 증정 중지 사유', 'Free Gift Issue Stop Reason', 'INV', NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V89'),
(1501, 'FREEBIE_LEDGER_REASON', '사은품 수불 사유', 'Free Gift Ledger Reason', 'INV', NULL, 'TEXT', NULL, '사유 묶음', 'YN', NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V89'),
(1527, 'KC_CERTIFICATION_TARGET', 'KC 인증 대상 판단', 'KC Certification Target Judgment', 'SCM', NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V89'),
(1524, 'ITEM_STOP_REASON', '품목 사용 중지 사유', 'Item Stop Reason', 'SCM', NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V89');

-- STOCK_HOLD_REASON 보류 사유
INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(102083, 1465, 'STOCK_HOLD_REASON', 'QUALITY_CHECK', '품질 확인', 'Quality Check', NULL, 10, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V89'),
(102084, 1465, 'STOCK_HOLD_REASON', 'PHOTO_SHOOT', '촬영 대기', 'Waiting for Photo Shoot', '상품 촬영용으로 빼 둔 실물', 20, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V89'),
(102085, 1465, 'STOCK_HOLD_REASON', 'OTHER', '기타', 'Other', NULL, 30, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V89');

-- HOLD_ORIGIN_TYPE 보류 발생 경로
INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(102086, 1466, 'HOLD_ORIGIN_TYPE', 'WAREHOUSE_FINDING', '창고 현장 발견', 'Warehouse Finding', '피킹·검품 중 창고에서 발견. 보류 계기 문서 없음 (IC-299 A)', 10, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V89'),
(102087, 1466, 'HOLD_ORIGIN_TYPE', 'CUSTOMER_COMPLAINT', '고객 불만', 'Customer Complaint', '고객 문의를 조사하다 막음. 보류 계기 고객 문의 필수 (IC-300 A)', 20, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V89'),
(102088, 1466, 'HOLD_ORIGIN_TYPE', 'RECEIPT_INSPECTION', '입고 검수', 'Receipt Inspection', '입고 검수 결과로 같은 입고분 중 정상에 들어간 실물을 막음. 보류 계기 입고 검수 필수', 30, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V89'),
(102089, 1466, 'HOLD_ORIGIN_TYPE', 'RETURN_INSPECTION', '반품 검수', 'Return Inspection', '반품 검수 결과로 같은 SKU를 막음. 보류 계기 반품 검수 필수', 40, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V89'),
(102090, 1466, 'HOLD_ORIGIN_TYPE', 'PHOTO_REQUEST', '촬영 요청', 'Photo Shoot Request', '촬영용으로 정상품 일부를 빼 둠. 보류 계기 문서 없음', 50, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V89'),
(102277, 1466, 'HOLD_ORIGIN_TYPE', 'LOT_SHIPMENT_STOP', '로트 출고 중지', 'Lot Shipment Stop', '창고 로트의 출고 중지를 켜며 그 로트 수량을 막음. 보류 계기 로트 필수 (창고 WC-133 B, IC-534 A, 2차)', 60, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V89'),
(102091, 1466, 'HOLD_ORIGIN_TYPE', 'OTHER', '기타', 'Other', '위 경로에 맞지 않음. 메모에 적는다', 70, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V89');

-- HOLD_STATUS 보류 상태
INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(102092, 1467, 'HOLD_STATUS', 'OPEN', '진행', 'Open', '남은 보류 수량이 있다', 10, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V89'),
(102093, 1467, 'HOLD_STATUS', 'CLOSED', '종결', 'Closed', '남은 보류 수량이 0 (IC-54 A)', 20, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V89');

-- HOLD_PRIORITY 보류 처리 우선순위
INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(102094, 1468, 'HOLD_PRIORITY', 'NORMAL', '일반', 'Normal', '통상 순서로 확인 (기본값, IC-305 A)', 10, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V89'),
(102095, 1468, 'HOLD_PRIORITY', 'URGENT', '긴급', 'Urgent', '담당자가 당일 확인이 필요하다고 판정. 예: 여러 주문에서 같은 이염 신고', 20, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V89');

-- SAFETY_STOCK_CHANGE_REASON 안전 재고 변경 사유
INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(102096, 1469, 'SAFETY_STOCK_CHANGE_REASON', 'NEW_ROW_DEFAULT', '신규 행 기본값', 'New Row Default', 'SKU 등록 때 현재고 행을 만들며 재고 등급 기준의 기본값(새 행은 보통 등급 없음 행)을 채움 (2-2 A, IC-4 A, IC-309 A)', 10, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V89'),
(102097, 1469, 'SAFETY_STOCK_CHANGE_REASON', 'GRADE_DEFAULT', '등급 기본값 적용', 'Grade Default Applied', '월 등급 배치(행위자 BATCH, CK)가 수동 지정 N인 행에 새 등급 기본값을 적용 (IC-19 A)', 20, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V89'),
(102098, 1469, 'SAFETY_STOCK_CHANGE_REASON', 'CALCULATED_SAFETY_STOCK', '계산값 적용', 'Calculated Safety Stock Applied', '월 등급 배치(행위자 BATCH, CK)가 안전 재고 산정 방식이 판매 일수 기준인 등급의 수동 지정 N인 출고 센터 행에 SKU별 계산값(최소·최대 적용)을 넣음. 등급이 함께 바뀌면 이전 등급도 남긴다 (IC-460 A)', 30, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V89'),
(102099, 1469, 'SAFETY_STOCK_CHANGE_REASON', 'NO_GRADE_DEFAULT', '등급 없음 기본값', 'No-Grade Default Applied', '월 등급 배치(행위자 BATCH, CK)에서 등급이 NULL(판매 이력 없음)이 된 수동 지정 N인 행에 재고 등급 기준의 등급 없음(NONE) 행 기본값을 적용. 적용 등급 NULL (IC-77 B, IC-312 A)', 40, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V89'),
(102100, 1469, 'SAFETY_STOCK_CHANGE_REASON', 'POLICY_DEFAULT_CHANGE', '기본값 변경 적용', 'Policy Default Change Applied', '재고 등급 기준에 새 버전 행을 만들면 그 등급(등급 없음이면 등급 NULL)이고 수동 지정 N인 행에 새 값을 적용. 적용 시작일이 오늘이면 등록 작업(행위자 ADMIN), 미래면 그날 일 배치(행위자 BATCH)가 적용하고, 작업 키는 GRADE_STD:{기준 ID}:. 실제로 바뀐 행만 남긴다 (IC-128 A, IC-315 A)', 50, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V89'),
(102101, 1469, 'SAFETY_STOCK_CHANGE_REASON', 'ADMIN_EDIT', '관리자 수정', 'Administrator Edit', '관리자가 값이나 수동 지정 종료일을 직접 고침(종료일만 고쳐도 해당, 원복은 작업 원복, IC-130 A). 수동 지정 Y, 메모·관리자 변경 사유 필수 (IC-136 B). 특정 실물을 빼 두는 품질 확인·촬영 대기는 이 값이 아니라 보류로 (IC-148 A)', 60, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V89'),
(102102, 1469, 'SAFETY_STOCK_CHANGE_REASON', 'DEFAULT_RESTORE', '기본값 복귀', 'Default Restored', '관리자가 수동 지정을 Y에서 N으로 직접 되돌리고 등급(또는 공통) 기본값을 적용. 관리자만 (CK, IC-134 A). 관리자 변경 사유 필수, 메모는 선택(사유가 기타면 필수, IC-149 A) (IC-146 A)', 70, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V89'),
(102103, 1469, 'SAFETY_STOCK_CHANGE_REASON', 'MANUAL_EXPIRED', '수동 지정 만료 복귀', 'Manual Setting Expired', '수동 지정 종료일이 지나 일 배치가 Y에서 N으로 되돌리고 기본값을 적용. 행위자 BATCH, 작업 키 MANUAL_END_BATCH:… (IC-129 B, IC-134 A)', 80, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V89'),
(102104, 1469, 'SAFETY_STOCK_CHANGE_REASON', 'OPERATION_REVERT', '작업 원복', 'Operation Reverted', '관리자가 지난 관리자 작업 하나를 되돌림(행위자 ADMIN, CK, IC-138 B). 원복 대상 작업 키, 메모, 관리자 변경 사유 필수. 그 작업 뒤 변경이 없는 현재고만 (IC-132 A, IC-133 A)', 90, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V89');

-- SAFETY_STOCK_CHANGE_CHANNEL 안전 재고 변경 경로
INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(102105, 1470, 'SAFETY_STOCK_CHANGE_CHANNEL', 'SINGLE_SCREEN', '단건 화면', 'Single Screen', '관리자가 화면에서 현재고 한 행을 고침', 10, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V89'),
(102106, 1470, 'SAFETY_STOCK_CHANGE_CHANNEL', 'BULK_FILTER', '조건 선택 일괄', 'Bulk by Filter', '화면에서 조건(분류, 등급, 창고 등)으로 대상을 골라 한 번에 고침. 대상을 잘못 고르면 관리자 변경 사유 적용 대상 선택 오류로 바로잡는다', 20, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V89'),
(102107, 1470, 'SAFETY_STOCK_CHANGE_CHANNEL', 'BULK_FILE', '파일 업로드 일괄', 'Bulk by File Upload', '엑셀 등 파일을 올려 한 번에 고침. 원본 행 번호 필수 (CK)', 30, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V89'),
(102108, 1470, 'SAFETY_STOCK_CHANGE_CHANNEL', 'MIGRATION', '이관', 'Migration', '이전 시스템의 수동 값을 옮긴 관리자 수정 행(행위자 BATCH, 작업 키 MIGRATION:, IC-137 A)', 40, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V89');

-- ADMIN_CHANGE_REASON 관리자 변경 사유
INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(102109, 1471, 'ADMIN_CHANGE_REASON', 'CS_RESERVE_ADJUSTMENT', '고객 대응 확보분 조정', 'Customer Service Reserve Adjustment', '교환·재발송·결품 대체에 쓸 확보분을 늘리거나 줄임 (5-1 B가 이 업무에 안전 재고를 쓰게 함). 신상품 출시 초기의 사이즈 교환 대비 상향도 여기다(예: 공통 기본값 2인 새 패딩 L을 6으로, IC-141 B). 판단에 쓴 안전 재고 사용량 집계 기간·수량 필수 (CK, IC-414 A)', 10, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V89'),
(102110, 1471, 'ADMIN_CHANGE_REASON', 'PROMOTION_PREP', '기획전 대비', 'Promotion Preparation', '기획전 대비 상향, 행사 연장·단축에 따른 종료일 변경. 기획전 취소로 되돌리는 것은 운영 계획 철회', 20, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V89'),
(102111, 1471, 'ADMIN_CHANGE_REASON', 'STAGED_RELEASE', '단계 오픈 물량', 'Staged Release', '인기 상품을 나눠 팔 때 다음 오픈분을 묶어 둠. 오픈 시각에 관리자가 직접 내린다(종료일은 날짜뿐이라 시각을 정해 풀 수 없다). 예: 패딩 L 800장 중 300장을 2차 오픈용으로 2 → 302, 12/10 20:00에 2로 (IC-143 A). 해제 예정 일시·수량을 적고, 예정만 바꾼 행도 남긴다 (IC-417 A)', 30, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V89'),
(102112, 1471, 'ADMIN_CHANGE_REASON', 'MARKETING_RESERVE', '마케팅 출고 예정분', 'Marketing Reserve', '협찬·화보·임직원 샘플처럼 비주문 출고가 예정된 물량을 출고 요청 전에 미리 남김. 출고 요청을 만들면 바로 할당되므로(4-10 A) 그때 내린다. 예: 다음 주 협찬 30장으로 5 → 35 (IC-142 A)', 40, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V89'),
(102113, 1471, 'ADMIN_CHANGE_REASON', 'DEMAND_FORECAST_CHANGE', '수요 예측 변경', 'Demand Forecast Change', '시즌 전환이나 판매 추세 변화로 조정', 50, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V89'),
(102114, 1471, 'ADMIN_CHANGE_REASON', 'REPLENISHMENT_DISRUPTION', '입고 차질 대비', 'Replenishment Disruption', '생산·입고 날짜가 밀리거나 입고 수량이 줄어 다음 입고까지 임시 상향. 지연인지 부족인지는 생산·입고 기록이 갖는다 (IC-140 B). 근거 입고 예정을 한 건으로 특정하면 그 ID와 당시 예정일·미도착 수량을 남긴다 (IC-415 A)', 60, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V89'),
(102115, 1471, 'ADMIN_CHANGE_REASON', 'STOCK_DISCREPANCY_BUFFER', '재고 불일치 대비', 'Stock Discrepancy Buffer', '대사 차이나 현장 발견으로 장부 수량이 의심될 때, 재고 예외가 확인 중인 동안 일부를 묶어 초과 판매를 막음. 실사 조정이 끝나면 내린다. 어느 예외인지는 관련 재고 예외 ID에 (필수, CK, IC-418 A로 IC-144 A의 메모에서 바뀜)', 70, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V89'),
(102116, 1471, 'ADMIN_CHANGE_REASON', 'CLEARANCE_RELEASE', '정리 판매 해제', 'Clearance Release', '시즌 종료·단종을 앞두고 남은 물량을 일반 판매에 풀려고 하향', 80, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V89'),
(102117, 1471, 'ADMIN_CHANGE_REASON', 'PLAN_WITHDRAWAL', '운영 계획 철회', 'Plan Withdrawal', '올렸던 운영 계획(기획전, 협찬, 단계 오픈 등)이 취소되어 되돌림. 보통 작업 원복이나 기본값 복귀에 쓴다. 예: 12/5 기획전 취소로 12/1 상향을 원복 (IC-145 A)', 90, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V89'),
(102118, 1471, 'ADMIN_CHANGE_REASON', 'SCOPE_SELECTION_ERROR', '적용 대상 선택 오류', 'Scope Selection Error', '일괄 작업의 대상 SKU를 잘못 골라 바로잡음. 예: 겨울 패딩에만 올릴 것을 아우터 500개 전체에 올림. 대상은 맞고 수량·종료일을 잘못 넣었으면 입력 오류 정정 (IC-145 A)', 100, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V89'),
(102119, 1471, 'ADMIN_CHANGE_REASON', 'MANUAL_ENTRY_CORRECTION', '입력 오류 정정', 'Manual Entry Correction', '대상은 맞는데 수량이나 종료일을 잘못 넣은 것을 바로잡음. 예: 5를 50으로 넣은 것을 고침', 110, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V89'),
(102120, 1471, 'ADMIN_CHANGE_REASON', 'OTHER', '기타', 'Other', '위 사유에 맞지 않음(이관 포함, 집계 때 작업 키 MIGRATION:으로 뺀다, IC-147 B). 메모에 이유를 적는다(기본값 복귀에서도 필수, CK, IC-149 A)', 120, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V89');

-- MONTHLY_CLOSING_STATUS 월 마감 상태
INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(102169, 1480, 'MONTHLY_CLOSING_STATUS', 'OPEN', '미마감', 'Not Closed', '아직 마감하지 않은 달. 업무 일자를 넣을 수 있다 (IC-262 A)', 10, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V89'),
(102170, 1480, 'MONTHLY_CLOSING_STATUS', 'PRE_CLOSED', '가마감', 'Pre-Closed', '월말 뒤 늦은 처리만 받는 단계. 원장 사유 코드의 ATTR2가 Y인 사유만 넣을 수 있다. 거치지 않고 바로 마감해도 되고, 가마감 취소로 미마감에 돌아갈 수 있다 (IC-264 A, IC-267 A)', 20, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V89'),
(102171, 1480, 'MONTHLY_CLOSING_STATUS', 'CLOSED', '마감', 'Closed', '업무 일자를 넣을 수 없다 (8-2 C)', 30, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V89'),
(102172, 1480, 'MONTHLY_CLOSING_STATUS', 'REVISION_ALLOWED', '수정 입력 허용', 'Revision Allowed', '마감한 달을 마감 수정 승인으로 다시 열어 업무 일자를 넣을 수 있다 (IC-260 B, IC-262 A). 재마감하면 마감으로 돌아가고 그 달 이후 스냅샷을 다시 계산한다', 40, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V89'),
(102173, 1480, 'MONTHLY_CLOSING_STATUS', 'FINALIZED', '결산 확정', 'Finalized', '회계 결산이 끝나 잠근 달. 업무 일자를 넣을 수 없고 마감 수정도 할 수 없으며 되돌리지 않는다. 오류는 미마감 달에 넣는다: 원장 오기는 정정·재기록, 실물 차이는 2차 실사 조정 (IC-265 A, IC-287 A)', 50, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V89');

-- FREEBIE_ISSUE_STATUS 사은품 증정 운영 상태
INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(102253, 1499, 'FREEBIE_ISSUE_STATUS', 'ACTIVE', '증정 중', 'Active', '새 주문에 준다. 신규 증정 가능 수량 = 정상 − 예약 − 안전 재고, 최소 0 (IC-382 A, IC-383 A)', 10, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V89'),
(102254, 1499, 'FREEBIE_ISSUE_STATUS', 'PAUSED', '일시 중지', 'Paused', '잠시 멈춘다. 다시 증정 중으로 돌린다. 사유 필수. 예: 실사 중, 품질 확인 (IC-382 A)', 20, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V89'),
(102255, 1499, 'FREEBIE_ISSUE_STATUS', 'ENDED', '증정 종료', 'Ended', '이 창고에서 이 사은품을 더 주지 않는다. 사유 필수. 남은 정상 수량은 처분 대상이다. 증정 기간은 프로모션이 갖는다 (IC-382 A, IC-394 B)', 30, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V89');

-- ISSUE_STOP_REASON 사은품 증정 중지 사유
INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(102256, 1500, 'ISSUE_STOP_REASON', 'STOCKTAKE', '실사 중', 'Stocktake', '선반 전수 확인 동안 (IC-382 A)', 10, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V89'),
(102257, 1500, 'ISSUE_STOP_REASON', 'QUALITY_CHECK', '품질 확인', 'Quality Check', '오염·불량 신고를 확인하는 동안. 기존 예약분의 출고·해제는 운영자가 따로 처리 (IC-382 A)', 20, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V89'),
(102258, 1500, 'ISSUE_STOP_REASON', 'WAREHOUSE_STOP', '창고 작업 중단', 'Warehouse Operation Stop', '창고 작업을 잠시 멈춤 (IC-382 A)', 30, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V89'),
(102259, 1500, 'ISSUE_STOP_REASON', 'ITEM_END', '품목 운영 종료', 'Item End', '이 창고에서 이 사은품 운영을 끝냄. 잔량 처분 (IC-382 A, IC-394 B)', 40, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V89'),
(102260, 1500, 'ISSUE_STOP_REASON', 'OTHER', '기타', 'Other', '사유 설명 필수 (CK, IC-382 A)', 50, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V89');

-- FREEBIE_LEDGER_REASON 사은품 수불 사유
INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(102261, 1501, 'FREEBIE_LEDGER_REASON', 'PURCHASE_INBOUND', '구매 입고', 'Purchase Inbound', '정상 +. 속한 입고 예정 필수 (IC-49 C). 재고를 바꾼 처리 창고 입고는 4차부터, 2·3차는 비움 (차수-15 A)', 10, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V89'),
(102262, 1501, 'FREEBIE_LEDGER_REASON', 'ORDER_SHIPMENT', '주문 출고', 'Order Shipment', '정상 −. 재고를 바꾼 처리 배송 출고. 예약도 함께 − (IC-45 C). ATTR1 [확인 필요: 판촉비 등]', 20, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V89'),
(102263, 1501, 'FREEBIE_LEDGER_REASON', 'RETURN_INBOUND_NORMAL', '반품 입고 (정상)', 'Return Inbound (Normal)', '정상 +. 재고를 바꾼 처리 회수 운송장 (IC-44 B)', 30, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V89'),
(102264, 1501, 'FREEBIE_LEDGER_REASON', 'RETURN_INBOUND_DEFECTIVE', '반품 입고 (불량)', 'Return Inbound (Defective)', '불량 +. 재고를 바꾼 처리 회수 운송장 (IC-44 B)', 40, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V89'),
(102265, 1501, 'FREEBIE_LEDGER_REASON', 'DEFECT_TRANSFER', '불량 전환', 'Defect Transfer', '정상 −, 불량 +. 처리 기록 없음, 사유 설명 필수', 50, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V89'),
(102266, 1501, 'FREEBIE_LEDGER_REASON', 'DISPOSAL', '폐기', 'Disposal', '불량 −. 재고를 바꾼 처리 창고 처분 작업은 4차부터, 2·3차는 비우고 사유 설명 필수 (차수-15 A)', 60, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V89'),
(102267, 1501, 'FREEBIE_LEDGER_REASON', 'VENDOR_RETURN', '업체 반품', 'Vendor Return', '불량 −. 재고를 바꾼 처리 창고 처분 작업은 4차부터, 2·3차는 비우고 사유 설명 필수 (차수-15 A)', 70, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V89'),
(102268, 1501, 'FREEBIE_LEDGER_REASON', 'STOCKTAKE_ADJUSTMENT', '실사 조정', 'Stocktake Adjustment', '정상·불량 ±. 재고를 바꾼 처리 재고 예외 (7-7 A, IC-48 A)', 80, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V89'),
(102274, 1501, 'FREEBIE_LEDGER_REASON', 'OPENING_STOCK', '기초 재고', 'Opening Stock', '정상 +, 불량 +(각 0 이상). 재고를 바꾼 처리 5개와 속한 입고 예정 모두 NULL. 사은품 현재고 행마다 1회, 키 OPENING:{사은품 현재고 ID}. 2차 시작 때 이미 창고에 있는 사은품을 넣는다. ATTR2 N (IC-497 A, 판매 상품 IC-82 A와 같은 방식)', 90, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V89'),
(105381, 1501, 'FREEBIE_LEDGER_REASON', 'COURIER_RETURN_INBOUND_NORMAL', '반송 입고 (정상)', 'Courier Return Inbound (Normal)', '정상 +. 배달하지 못해 돌아온 출고 상자의 사은품. 재고를 바꾼 처리 출고 운송장. ATTR2 Y (IC-553 A)', 100, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V89'),
(105382, 1501, 'FREEBIE_LEDGER_REASON', 'COURIER_RETURN_INBOUND_DEFECTIVE', '반송 입고 (불량)', 'Courier Return Inbound (Defective)', '불량 +. 배달하지 못해 돌아온 출고 상자의 사은품. 재고를 바꾼 처리 출고 운송장. ATTR2 Y (IC-553 A)', 110, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V89');

-- KC_CERTIFICATION_TARGET KC 인증 대상 판단
INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(103777, 1527, 'KC_CERTIFICATION_TARGET', 'UNVERIFIED', '미확인', 'Unverified', '아직 확인하지 않음. 새 행의 기본값이고 이 상태로는 쓸 수 없다 (WC-274 A)', 10, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V89'),
(103778, 1527, 'KC_CERTIFICATION_TARGET', 'TARGET', '대상', 'Target', '인증이 필요한 품목. 인증번호가 있어야 쓸 수 있다', 20, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V89'),
(103779, 1527, 'KC_CERTIFICATION_TARGET', 'NOT_TARGET', '대상 아님', 'Not Target', '인증이 필요 없는 품목으로 확인함', 30, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V89');

-- ITEM_STOP_REASON 품목 사용 중지 사유
INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(103761, 1524, 'ITEM_STOP_REASON', 'PREPARING', '준비 중', 'Preparing', '등록 뒤 가액·사진 등을 갖추기 전. 새 행의 기본값 (WC-123 A)', 10, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V89'),
(103762, 1524, 'ITEM_STOP_REASON', 'OPERATION_ENDED', '운영 종료', 'Operation Ended', '시즌·행사가 끝나 새로 쓰지 않음. 남은 재고는 재발송·사용에 씀', 20, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V89'),
(103763, 1524, 'ITEM_STOP_REASON', 'REPLACED', '대체 품목으로 교체', 'Replaced by Another Item', '다른 품목으로 바꿈. 박스 규격 교체 등', 30, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V89'),
(103764, 1524, 'ITEM_STOP_REASON', 'OTHER', '기타', 'Other', '상세 사유 필수 (CHECK)', 40, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V89');

-- 그룹을 쓰는 업무 컬럼 (CM-13 A, CM-14 A)
INSERT INTO SYS_CODE_GROUP_COLUMN (CODE_GROUP_ID, TABLE_NM, COLUMN_NM, CHECK_CONSTRAINT_YN, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(1527, 'SCM_FREEBIE_ITEM', 'KC_CERTIFICATION_TARGET_CD', 'Y', 'SYSTEM', 'FLYWAY:V89'),
(1524, 'SCM_FREEBIE_ITEM', 'ITEM_STOP_REASON_CD', 'Y', 'SYSTEM', 'FLYWAY:V89'),
(1183, 'SCM_FREEBIE_ITEM', 'CREATED_BY_TYPE_CD', 'Y', 'SYSTEM', 'FLYWAY:V89'),
(1183, 'SCM_FREEBIE_ITEM', 'UPDATED_BY_TYPE_CD', 'Y', 'SYSTEM', 'FLYWAY:V89'),
(1183, 'SCM_FREEBIE_ITEM', 'DELETED_BY_TYPE_CD', 'Y', 'SYSTEM', 'FLYWAY:V89'),
(1499, 'INV_FREEBIE_STOCK', 'FREEBIE_ISSUE_STATUS_CD', 'Y', 'SYSTEM', 'FLYWAY:V89'),
(1500, 'INV_FREEBIE_STOCK', 'ISSUE_STOP_REASON_CD', 'Y', 'SYSTEM', 'FLYWAY:V89'),
(1183, 'INV_FREEBIE_STOCK', 'CREATED_BY_TYPE_CD', 'Y', 'SYSTEM', 'FLYWAY:V89'),
(1183, 'INV_FREEBIE_STOCK', 'UPDATED_BY_TYPE_CD', 'Y', 'SYSTEM', 'FLYWAY:V89'),
(1501, 'INV_FREEBIE_LEDGER', 'FREEBIE_LEDGER_REASON_CD', 'Y', 'SYSTEM', 'FLYWAY:V89'),
(1463, 'INV_FREEBIE_LEDGER', 'ADJUSTMENT_DETAIL_REASON_CD', 'Y', 'SYSTEM', 'FLYWAY:V89'),
(1464, 'INV_FREEBIE_LEDGER', 'DEFECT_REASON_CD', 'Y', 'SYSTEM', 'FLYWAY:V89'),
(1183, 'INV_FREEBIE_LEDGER', 'CREATED_BY_TYPE_CD', 'Y', 'SYSTEM', 'FLYWAY:V89'),
(1183, 'INV_FREEBIE_LEDGER', 'UPDATED_BY_TYPE_CD', 'Y', 'SYSTEM', 'FLYWAY:V89'),
(1183, 'INV_FREEBIE_MONTHLY_SNAPSHOT', 'CREATED_BY_TYPE_CD', 'Y', 'SYSTEM', 'FLYWAY:V89'),
(1183, 'INV_FREEBIE_MONTHLY_SNAPSHOT', 'UPDATED_BY_TYPE_CD', 'Y', 'SYSTEM', 'FLYWAY:V89'),
(1465, 'INV_STOCK_HOLD', 'HOLD_REASON_CD', 'Y', 'SYSTEM', 'FLYWAY:V89'),
(1466, 'INV_STOCK_HOLD', 'HOLD_ORIGIN_TYPE_CD', 'Y', 'SYSTEM', 'FLYWAY:V89'),
(1467, 'INV_STOCK_HOLD', 'HOLD_STATUS_CD', 'Y', 'SYSTEM', 'FLYWAY:V89'),
(1468, 'INV_STOCK_HOLD', 'HOLD_PRIORITY_CD', 'Y', 'SYSTEM', 'FLYWAY:V89'),
(1183, 'INV_STOCK_HOLD', 'CREATED_BY_TYPE_CD', 'Y', 'SYSTEM', 'FLYWAY:V89'),
(1183, 'INV_STOCK_HOLD', 'UPDATED_BY_TYPE_CD', 'Y', 'SYSTEM', 'FLYWAY:V89'),
(1469, 'INV_SAFETY_STOCK_HIST', 'SAFETY_STOCK_CHANGE_REASON_CD', 'Y', 'SYSTEM', 'FLYWAY:V89'),
(1470, 'INV_SAFETY_STOCK_HIST', 'SAFETY_STOCK_CHANGE_CHANNEL_CD', 'Y', 'SYSTEM', 'FLYWAY:V89'),
(1461, 'INV_SAFETY_STOCK_HIST', 'APPLIED_STOCK_GRADE_CD', 'Y', 'SYSTEM', 'FLYWAY:V89'),
(1461, 'INV_SAFETY_STOCK_HIST', 'BEFORE_STOCK_GRADE_CD', 'Y', 'SYSTEM', 'FLYWAY:V89'),
(1471, 'INV_SAFETY_STOCK_HIST', 'ADMIN_CHANGE_REASON_CD', 'Y', 'SYSTEM', 'FLYWAY:V89'),
(1183, 'INV_SAFETY_STOCK_HIST', 'CREATED_BY_TYPE_CD', 'Y', 'SYSTEM', 'FLYWAY:V89'),
(1183, 'INV_SAFETY_STOCK_HIST', 'UPDATED_BY_TYPE_CD', 'Y', 'SYSTEM', 'FLYWAY:V89'),
(1183, 'INV_STOCK_SNAPSHOT', 'CREATED_BY_TYPE_CD', 'Y', 'SYSTEM', 'FLYWAY:V89'),
(1183, 'INV_STOCK_SNAPSHOT', 'UPDATED_BY_TYPE_CD', 'Y', 'SYSTEM', 'FLYWAY:V89'),
(1480, 'INV_MONTHLY_CLOSING', 'MONTHLY_CLOSING_STATUS_CD', 'Y', 'SYSTEM', 'FLYWAY:V89'),
(1183, 'INV_MONTHLY_CLOSING', 'CREATED_BY_TYPE_CD', 'Y', 'SYSTEM', 'FLYWAY:V89'),
(1183, 'INV_MONTHLY_CLOSING', 'UPDATED_BY_TYPE_CD', 'Y', 'SYSTEM', 'FLYWAY:V89');
