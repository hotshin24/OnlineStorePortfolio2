-- V88__inv_hold_closing.sql: 2차 테이블 4개
-- tools/pdfgen/ddl/gen_next.py가 단일 출처에서 만든다. 손으로 고치지 않는다.
-- 근거: IC-551 A, IC-552 A, IC-555 A, IC-297 A, IC-605 A, NS-122 A

SET NAMES utf8mb4;

-- 뒤 차수를 기다리던 칸에 값이 들어 있으면 아무것도 만들지 않고 멈춘다
DROP PROCEDURE IF EXISTS NEXT_FK_PRECHECK;
DELIMITER $$
CREATE PROCEDURE NEXT_FK_PRECHECK()
BEGIN
  IF EXISTS (SELECT 1 FROM INV_STOCK_LEDGER WHERE STOCK_HOLD_ID IS NOT NULL) THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'INV_STOCK_LEDGER.STOCK_HOLD_ID has rows before INV_STOCK_HOLD exists'; END IF;
  IF EXISTS (SELECT 1 FROM INV_STOCK_LEDGER WHERE STOCK_HOLD_ID IS NOT NULL AND STOCK_ID IS NOT NULL) THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'INV_STOCK_LEDGER.STOCK_HOLD_ID, STOCK_ID has rows before INV_STOCK_HOLD exists'; END IF;
  IF EXISTS (SELECT 1 FROM INV_STOCK_EXCEPTION WHERE STOCK_HOLD_ID IS NOT NULL) THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'INV_STOCK_EXCEPTION.STOCK_HOLD_ID has rows before INV_STOCK_HOLD exists'; END IF;
END$$
DELIMITER ;
CALL NEXT_FK_PRECHECK();
DROP PROCEDURE NEXT_FK_PRECHECK;

CREATE TABLE INV_STOCK_HOLD (
  STOCK_HOLD_ID BIGINT NOT NULL AUTO_INCREMENT COMMENT '보류 건 고유 식별 번호 | Stock Hold Case Unique Identifier | 원장의 보류 설정·해제·불량 전환 행이 (STOCK_HOLD_ID, STOCK_ID) 복합 FK로 가리킨다 (IC-55 A, IC-297 A).',
  STOCK_ID BIGINT NOT NULL COMMENT '현재고 식별 번호 | Stock on Hand Identifier | 보류한 판매 상품 현재고 행. UK1은 원장 복합 FK의 대상이라 다른 현재고의 보류 건을 가리키는 원장 행을 막는다 (IC-297 A, IC-199 A와 같은 방식).',
  HOLD_REASON_CD VARCHAR(30) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL COMMENT '보류 사유 코드 | Hold Reason Code | 품질 확인, 촬영 대기, 기타 (3-6 A). 원장에서 이 테이블로 옮겼다 (IC-55 A). 왜 막는지(해제 판단 기준)이고, 어디서 시작했는지는 발생 경로 코드다.',
  HOLD_ORIGIN_TYPE_CD VARCHAR(30) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL COMMENT '보류 발생 경로 코드 | Hold Origin Type Code | 창고 현장 발견, 고객 불만, 입고 검수, 반품 검수, 촬영 요청, 로트 출고 중지(IC-534 A, 2차), 기타 (IC-299 A). 사유와 따로 둔다. 예: 고객 불만 + 품질 확인.',
  HOLD_STATUS_CD VARCHAR(30) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL COMMENT '보류 상태 코드 | Hold Status Code | 진행 / 종결 (IC-54 A). 남은 수량이 0이 되는 UPDATE에서 종결로 바꾼다. 진행 ⇔ 남은 수량 > 0 (CK, IC-296 A).',
  REMAINING_HOLD_QTY INT GENERATED ALWAYS AS (HOLD_QTY - RELEASED_NORMAL_QTY - DEFECT_TRANSFERRED_QTY) VIRTUAL NOT NULL COMMENT '남은 보류 수량 (생성 컬럼) | Remaining Hold Quantity (Generated) | GENERATED ALWAYS AS (HOLD_QTY - RELEASED_NORMAL_QTY - DEFECT_TRANSFERRED_QTY) VIRTUAL (IC-54 A). 진행 중 건의 합이 현재고 HOLD_QTY와 같다(내부 대사 ⑤). 예: 20 − 18 − 2 = 0이면 종결.',
  HOLD_QTY INT NOT NULL COMMENT '보류 수량 | Hold Quantity | 보류를 설정한 수량. 보류 설정 원장을 정정·재기록할 때만 같은 트랜잭션에서 재기록 수량으로 고친다(처음 값은 원장의 원래 행과 정정 행에 남는다). 정정 뒤 남은 수량이 음수면 거절한다 (IC-294 A). 예: 20개 등록, 정상 해제 10·불량 전환 2 뒤 18개로 바로잡으면 보류 수량 18, 남은 수량 6. 더 보류할 물건은 새 건으로 만든다 (IC-295 A).',
  RELEASED_NORMAL_QTY INT NOT NULL DEFAULT 0 COMMENT '정상 해제 수량 | Released to Normal Quantity | 보류 해제(보류 −, 정상 +) 원장의 누계 (IC-54 A).',
  DEFECT_TRANSFERRED_QTY INT NOT NULL DEFAULT 0 COMMENT '불량 전환 수량 | Transferred to Defective Quantity | 보류에서의 불량 전환(보류 −, 불량 +) 원장의 누계 (IC-54 A).',
  SOURCE_INQUIRY_ID BIGINT NULL COMMENT '보류 계기가 된 고객 문의 식별 번호 | Hold-Triggering Customer Inquiry Identifier | 1:1 문의 CLM_INQUIRY를 가리키는 FK (고객센터 CL-53 A, IC-523 A). 발생 경로가 고객 불만이 아니면 NULL (CK). 고객 불만이면 보류 건을 만드는 트랜잭션이 필수로 확인하고(앱 검사, IC-300 A의 필수 CHECK를 IC-523 A로 바꿈. 문의가 3차라 2차에는 문의 ID 없이 만들고 접수 경로·내용을 보류 사유 상세에 적으며, 필수 검사는 3차부터 켠다, 차수-12 A), 문의가 종료 + 3년에 파기되면 문의 파기 배치가 이 칸을 NULL로 바꾼다(보류 건은 종결 + 5년까지 남음). 예: 보풀 신고 문의 5521.',
  RECEIPT_INSPECTION_ID BIGINT NULL COMMENT '보류 계기가 된 입고 검수 식별 번호 | Hold-Triggering Receipt Inspection Identifier | 발생 경로가 입고 검수이면 필수, 그 밖에는 NULL (CK, IC-300 A). 검수에서 불량이 나와 같은 입고분 중 이미 정상에 들어간 실물을 막을 때. 원장과 같은 이름이고 대상은 창고 입고 검수 작업 SCM_RECEIPT_INSPECTION(값 참조, IC-533 A).',
  CLAIM_ITEM_ID BIGINT NULL COMMENT '보류 계기가 된 반품 검수 클레임 상품 식별 번호 | Hold-Triggering Return Inspection Claim Item Identifier | 발생 경로가 반품 검수이면 필수, 그 밖에는 NULL (CK, IC-300 A). 원장과 같은 이름이고 값은 검수한 클레임 상품 ID다 (클레임 CL-29 A, IC-507 A, 전 이름 CLAIM_INSPECTION_ID).',
  STOCK_LOT_ID BIGINT NULL COMMENT '보류 계기가 된 로트 식별 번호 | Hold-Triggering Stock Lot Identifier | 창고 로트 SCM_STOCK_LOT(4차)의 출고 중지를 켜는 트랜잭션이 보류 건을 만들 때 채운다 (창고 WC-133 B, IC-534 A). 발생 경로가 로트 출고 중지이면 필수, 그 밖에는 NULL (CK). 값 참조, FK 없음(로트 보관 기간이 다름). 보류 수량은 그 로트의 그 창고 선반 수량 중 할당되지 않은 수량이고, 할당분은 피킹에서만 빠진다. 출고 중지를 끄는 트랜잭션이 이 보류 건을 정상 해제로, 불량 판정이면 불량 전환으로 닫는다. 예: 코트 블랙 M 로트 LT261220-0003 이천 40장.',
  HOLD_STARTED_AT DATETIME(6) NOT NULL COMMENT '보류 시작 일시 | Hold Started At | 보류 설정 원장과 같은 트랜잭션에서 채운다. 현재고의 근사값 HOLD_SINCE_AT(IC-2 B)을 대신한다 (IC-56 A).',
  EXPECTED_RELEASE_DT DATE NULL COMMENT '해제 예정일 | Expected Release Date | 지나면 오래된 보류(신호 6)로 본다. NULL이면 시작 일시 + 기준 일수(정책값 STOCK_POLICY.STALE_HOLD_DAYS)로 본다 (IC-56 A). 예: 촬영 대기 12/20. 바꿀 때마다 변경 횟수를 1 올린다 (IC-303 A).',
  INITIAL_EXPECTED_RELEASE_DT DATE NULL COMMENT '최초 해제 예정일 | Initial Expected Release Date | 등록 때 해제 예정일을 복사하고 바꾸지 않는다. 등록 때 미정이었으면 NULL이고 나중에 일정을 잡아도 NULL이다 (IC-303 A). 예: 처음 12/4, 지금 12/20.',
  EXPECTED_RELEASE_CHANGE_CNT INT NOT NULL DEFAULT 0 COMMENT '해제 예정일 변경 횟수 | Expected Release Date Change Count | 등록 뒤 해제 예정일을 바꾼 횟수. 미정에서 일정을 잡은 것도 센다 (IC-303 A). 예: 12/4 → 12/10 → 12/20이면 2.',
  CLOSED_AT DATETIME(6) NULL COMMENT '종결 일시 | Closed At | 상태가 종결이면 NOT NULL (CK). 시작 일시보다 이를 수 없다 (CK, IC-296 A). 보존 기간의 기준이다 (IC-57 A).',
  OWNER_ADMIN_USER_ID BIGINT NULL COMMENT '담당 관리자 식별 번호 | Owner Administrator Identifier | 보류를 확인하고 풀 담당자 (3-6 B 안의 담당). 배정 일시와 짝 (CK, IC-304 A). 관리자 SYS_ADMIN_USER.ADMIN_USER_ID FK (관리자 AD-1 A, IC-513 A).',
  OWNER_ASSIGNED_AT DATETIME(6) NULL COMMENT '현재 담당 배정 일시 | Current Owner Assigned At | 지금 담당이 배정된 시각. 담당을 바꿀 때마다 갱신한다. 담당 관리자와 함께 NULL이거나 함께 NOT NULL (CK, IC-304 A). 예: 12/1 시작 건을 12/5 10:00에 넘겨받음.',
  NEXT_REVIEW_AT DATETIME(6) NULL COMMENT '다음 검토 예정 일시 | Next Review Due At | 담당자가 다시 볼 시각. 등록·검토 때 잡는다. 해제 예정일이 미정이어도 검토 대기열에 올린다 (IC-305 A). 예: 세탁 시험 결과 확인 12/6 10:00.',
  HOLD_PRIORITY_CD VARCHAR(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL DEFAULT 'NORMAL' COMMENT '보류 처리 우선순위 코드 | Hold Priority Code | 일반 / 긴급 (IC-305 A). 예: 여러 주문에서 같은 이염 신고가 들어온 건은 긴급.',
  LAST_REVIEWED_AT DATETIME(6) NULL COMMENT '마지막 검토 일시 | Last Reviewed At | 담당자가 검토 결과를 저장한 시각. 수량이 바뀌지 않는 "계속 보류" 판단을 남긴다(원장에는 남지 않음). 마지막 검토 관리자와 함께 NULL이거나 함께 NOT NULL (CK, IC-306 B).',
  LAST_REVIEWED_BY_ADMIN_USER_ID BIGINT NULL COMMENT '마지막 검토 관리자 식별 번호 | Last Reviewed Administrator Identifier | 마지막으로 검토한 관리자. 지금 담당과 다를 수 있다 (IC-306 B). 관리자 SYS_ADMIN_USER.ADMIN_USER_ID FK (관리자 AD-1 A, IC-513 A).',
  LAST_REVIEW_NOTE_CN VARCHAR(167) NULL COMMENT '마지막 검토 메모 | Last Review Note | 마지막 검토에서 보류를 이어간 이유 (IC-306 B). 예: "세탁 후 이염 재확인 필요".',
  RELEASE_CRITERIA_CN VARCHAR(167) NULL COMMENT '해제 판단 기준 | Release Criteria | 무엇을 확인하면 해제하는지. 담당이 바뀌어도 인수인계된다 (IC-306 B). 예: "샘플 3개 세탁 후 이염 없음 확인".',
  HOLD_NOTE_CN VARCHAR(167) NOT NULL COMMENT '보류 메모 | Hold Note | 모든 보류 건에 적는다(목록에서 건을 구분하는 제목 역할, IC-302 A, IC-5 A의 "기타이면 필수"를 넓힘). 해제 때의 설명은 원장의 사유 설명에 적는다. 예: "고객 불만 3건으로 보풀 확인".',
  ROW_VER BIGINT NOT NULL DEFAULT 0 COMMENT '행 버전 | Row Version | 관리자 화면 수정(담당, 해제 예정일, 다음 검토, 우선순위, 검토 기록)은 WHERE ROW_VER = 읽은 값으로 저장하고 1 올린다. 수량 갱신도 1 올린다 (IC-308 A).',
  CREATED_BY_TYPE_CD VARCHAR(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL COMMENT '생성 행위자 유형 코드 | Created By Actor Type Code | MEMBER, ADMIN, SYSTEM, BATCH, EXTERNAL, GUEST (선행 결정 8).',
  CREATED_BY VARCHAR(100) NOT NULL COMMENT '생성 행위자 식별 값 | Created By Actor Identifier | 유형에 따른 회원 ID, 관리자 ID, 업체 코드 등.',
  CREATED_AT DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '행 생성 일시 | Created At',
  UPDATED_BY_TYPE_CD VARCHAR(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NULL COMMENT '최종 수정 행위자 유형 코드 | Updated By Actor Type Code | 수정 전에는 NULL (규칙 1).',
  UPDATED_BY VARCHAR(100) NULL COMMENT '최종 수정 행위자 식별 값 | Updated By Actor Identifier | 수정 전에는 NULL (규칙 1).',
  UPDATED_AT DATETIME(6) NULL COMMENT '행 최종 수정 일시 | Updated At | 수정 전에는 NULL (규칙 1).',
  CONSTRAINT PK_INV_STOCK_HOLD PRIMARY KEY (STOCK_HOLD_ID),
  CONSTRAINT CK_INV_STOCK_HOLD_HOLD_REASON_CD CHECK (HOLD_REASON_CD IN ('QUALITY_CHECK', 'PHOTO_SHOOT', 'OTHER')),
  CONSTRAINT CK_INV_STOCK_HOLD_HOLD_ORIGIN_TYPE_CD CHECK (HOLD_ORIGIN_TYPE_CD IN ('WAREHOUSE_FINDING', 'CUSTOMER_COMPLAINT', 'RECEIPT_INSPECTION', 'RETURN_INSPECTION', 'PHOTO_REQUEST', 'LOT_SHIPMENT_STOP', 'OTHER')),
  CONSTRAINT CK_INV_STOCK_HOLD_HOLD_STATUS_CD CHECK (HOLD_STATUS_CD IN ('OPEN', 'CLOSED')),
  CONSTRAINT CK_INV_STOCK_HOLD_REMAINING_HOLD_QTY CHECK (REMAINING_HOLD_QTY >= 0),
  CONSTRAINT CK_INV_STOCK_HOLD_HOLD_QTY CHECK (HOLD_QTY >= 1),
  CONSTRAINT CK_INV_STOCK_HOLD_RELEASED_NORMAL_QTY CHECK (RELEASED_NORMAL_QTY >= 0),
  CONSTRAINT CK_INV_STOCK_HOLD_DEFECT_TRANSFERRED_QTY CHECK (DEFECT_TRANSFERRED_QTY >= 0),
  CONSTRAINT CK_INV_STOCK_HOLD_EXPECTED_RELEASE_CHANGE_CNT CHECK (EXPECTED_RELEASE_CHANGE_CNT >= 0),
  CONSTRAINT CK_INV_STOCK_HOLD_HOLD_PRIORITY_CD CHECK (HOLD_PRIORITY_CD IN ('NORMAL', 'URGENT')),
  CONSTRAINT CK_INV_STOCK_HOLD_ROW_VER CHECK (ROW_VER >= 0),
  CONSTRAINT CK_INV_STOCK_HOLD_CREATED_BY_TYPE_CD CHECK (CREATED_BY_TYPE_CD IN ('MEMBER', 'ADMIN', 'SYSTEM', 'BATCH', 'EXTERNAL', 'GUEST')),
  CONSTRAINT CK_INV_STOCK_HOLD_UPDATED_BY_TYPE_CD CHECK (UPDATED_BY_TYPE_CD IN ('MEMBER', 'ADMIN', 'SYSTEM', 'BATCH', 'EXTERNAL', 'GUEST')),
  CONSTRAINT CK_INV_STOCK_HOLD_STATUS CHECK ((HOLD_STATUS_CD = 'OPEN') = (HOLD_QTY - RELEASED_NORMAL_QTY - DEFECT_TRANSFERRED_QTY > 0) AND (HOLD_STATUS_CD = 'CLOSED') = (CLOSED_AT IS NOT NULL)),
  CONSTRAINT CK_INV_STOCK_HOLD_CLOSED_AT CHECK (CLOSED_AT >= HOLD_STARTED_AT),
  CONSTRAINT CK_INV_STOCK_HOLD_EXPECTED_RELEASE_DT CHECK ((EXPECTED_RELEASE_DT IS NULL OR EXPECTED_RELEASE_DT >= DATE(HOLD_STARTED_AT)) AND (INITIAL_EXPECTED_RELEASE_DT IS NULL OR INITIAL_EXPECTED_RELEASE_DT >= DATE(HOLD_STARTED_AT))),
  CONSTRAINT CK_INV_STOCK_HOLD_ORIGIN_DOCUMENT CHECK ((CASE WHEN HOLD_ORIGIN_TYPE_CD = 'RECEIPT_INSPECTION' THEN SOURCE_INQUIRY_ID IS NULL AND RECEIPT_INSPECTION_ID IS NOT NULL AND CLAIM_ITEM_ID IS NULL AND STOCK_LOT_ID IS NULL WHEN HOLD_ORIGIN_TYPE_CD = 'RETURN_INSPECTION' THEN SOURCE_INQUIRY_ID IS NULL AND RECEIPT_INSPECTION_ID IS NULL AND CLAIM_ITEM_ID IS NOT NULL AND STOCK_LOT_ID IS NULL WHEN HOLD_ORIGIN_TYPE_CD = 'LOT_SHIPMENT_STOP' THEN SOURCE_INQUIRY_ID IS NULL AND RECEIPT_INSPECTION_ID IS NULL AND CLAIM_ITEM_ID IS NULL AND STOCK_LOT_ID IS NOT NULL WHEN HOLD_ORIGIN_TYPE_CD = 'CUSTOMER_COMPLAINT' THEN RECEIPT_INSPECTION_ID IS NULL AND CLAIM_ITEM_ID IS NULL AND STOCK_LOT_ID IS NULL ELSE SOURCE_INQUIRY_ID IS NULL AND RECEIPT_INSPECTION_ID IS NULL AND CLAIM_ITEM_ID IS NULL AND STOCK_LOT_ID IS NULL END) IS TRUE),
  CONSTRAINT CK_INV_STOCK_HOLD_OWNER CHECK ((OWNER_ADMIN_USER_ID IS NULL) = (OWNER_ASSIGNED_AT IS NULL)),
  CONSTRAINT CK_INV_STOCK_HOLD_LAST_REVIEWED CHECK ((LAST_REVIEWED_AT IS NULL) = (LAST_REVIEWED_BY_ADMIN_USER_ID IS NULL)),
  KEY IX_INV_STOCK_HOLD_STOCK_ID (STOCK_ID),
  UNIQUE KEY UK_INV_STOCK_HOLD_STOCK_HOLD_ID_STOCK_ID (STOCK_HOLD_ID, STOCK_ID),
  KEY IX_INV_STOCK_HOLD_STATUS_EXPECTED_RELEASE_DT (HOLD_STATUS_CD, EXPECTED_RELEASE_DT),
  KEY IX_INV_STOCK_HOLD_STATUS_NEXT_REVIEW_AT (HOLD_STATUS_CD, NEXT_REVIEW_AT),
  KEY IX_INV_STOCK_HOLD_SOURCE_INQUIRY_ID (SOURCE_INQUIRY_ID),
  KEY IX_INV_STOCK_HOLD_RECEIPT_INSPECTION_ID (RECEIPT_INSPECTION_ID),
  KEY IX_INV_STOCK_HOLD_CLAIM_ITEM_ID (CLAIM_ITEM_ID),
  KEY IX_INV_STOCK_HOLD_STOCK_LOT_ID (STOCK_LOT_ID),
  KEY IX_INV_STOCK_HOLD_OWNER_ADMIN_USER_ID (OWNER_ADMIN_USER_ID),
  KEY IX_INV_STOCK_HOLD_LAST_REVIEWED_BY_ADMIN_USER_ID (LAST_REVIEWED_BY_ADMIN_USER_ID)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='보류 건 (판매 상품을 잠시 팔지 않는 건) | Stock Hold Case | 판매 상품 현재고의 보류 1건마다 1행 (IC-52 C, 3-6 A 변경). 예: 12/1 니트 L 20개를 보풀 확인으로 보류. 현재고의 HOLD_QTY는 진행 중 보류 건의 남은 수량 합계다(내부 대사 ⑤). 일부 해제와 불량 전환은 누계 컬럼으로 남기고, 해제 하나하나의 기록은 원장 행이 이 건을 가리켜 남긴다 (IC-54 A, IC-55 A). 보류 설정·해제·불량 전환 원장, 현재고 UPDATE와 같은 트랜잭션에서 고친다. 보류 수량은 그때의 판매 가능 수량(정상 − 예약 − 할당)까지다. 넘으면 판매 가능 CHECK가 막고, 예약·할당을 풀지 않는다. 예: 정상 10, 예약 8이면 2개까지 (IC-72 A). 보류를 시작한 경로와 보류 계기 문서, 담당·검토 일정을 함께 둔다 (2026-12-02 IC-294~IC-308). 매일 대사가 건별로 원장과 맞춰 본다: 보류 설정 원장 순합계 = 보류 수량, 보류 해제 합계 = 정상 해제 수량, 불량 전환 합계 = 불량 전환 수량 (IC-298 B).';
-- [APP] 고객 불만이면 SOURCE_INQUIRY_ID는 3차부터 필수. 문의를 파기하면 NULL이 되므로 CHECK에 두지 않음 (IC-523 A, 차수-12 A)
-- [BATCH] 현재고의 보류 수량 = 진행 중 보류 건의 남은 수량 합계 (내부 대사 ⑤). 건마다 원장의 설정·해제·불량 전환 합계와도 같다 (IC-298 B)

CREATE TABLE INV_SAFETY_STOCK_HIST (
  SAFETY_STOCK_HIST_ID BIGINT NOT NULL AUTO_INCREMENT COMMENT '안전 재고 변경 이력 고유 식별 번호 | Safety Stock Change History Unique Identifier',
  STOCK_ID BIGINT NOT NULL COMMENT '현재고 식별 번호 | Stock on Hand Identifier',
  SAFETY_STOCK_CHANGE_REASON_CD VARCHAR(30) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL COMMENT '안전 재고 변경 사유 코드 | Safety Stock Change Reason Code | 신규 행 기본값, 등급 기본값 적용, 등급 없음 기본값, 기본값 변경 적용, 관리자 수정, 기본값 복귀, 수동 지정 만료 복귀, 작업 원복 8개 (IC-59 A, IC-77 B, IC-128 A, IC-133 A, IC-134 A).',
  CHANGE_OPERATION_KEY_VAL VARCHAR(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL COMMENT '변경 작업 키 | Change Operation Key | 한 번의 작업이 만든 행은 같은 값이다 (IC-124 A). 관리자 요청(단건, 일괄 수정, 기본값 복귀, 작업 원복)은 화면이 요청마다 발급하는 UUID(36자, 원장 요청 키와 같은 방식). 기본값 변경 적용은 적용 시작일이 오늘이든 미래든 GRADE_STD:{기준 ID}:이다(재고 등급 기준 행 등록 자체는 이 이력을 만들지 않는다, IC-315 A, IC-420 A). 등급 배치는 GRADE_BATCH:{실행 연월}:{실행 순번}, 수동 지정 종료 배치는 MANUAL_END_BATCH:{실행 일자}:{실행 순번}, 신규 행 기본값은 NEW_ROW:{SKU ID}. 예: 12/1 겨울 행사 대비 300건 일괄 상향은 모두 같은 UUID라, 같은 시간대의 단건 수정과 갈리고 그 300건만 되돌릴 수 있다. 되돌릴 때는 그 작업 뒤(생성 일시) 다른 변경 이력이 없는 현재고만 되돌린다(예: 12/5 따로 25로 고친 패딩 L은 건너뜀, IC-132 A). 원복 작업도 요청 하나가 UUID 하나이고, 되돌린 작업의 키는 원복 대상 작업 키에 남는다 (IC-133 A). 이관할 수동 값이 있으면 신규 행 기본값 + 관리자 수정 두 행으로 넣고, 관리자 수정 행의 키는 MIGRATION:{실행 일자}로 한다 (IC-137 A). 같은 현재고에 같은 작업 키는 한 번만이다(UK (STOCK_ID, 이 값), IC-288 B, IC-402 A). 늦게 다시 온 같은 요청은 UK 위반을 받아 기존 처리로 응답하므로, 그사이 다른 관리자가 고친 값을 덮어쓰지 않는다. 작업 단위 조회도 이 UK를 쓴다. 배치 키 형식은 위 형식 그대로 쓴다 (IC-514 A).',
  SAFETY_STOCK_CHANGE_CHANNEL_CD VARCHAR(30) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NULL COMMENT '안전 재고 변경 경로 코드 | Safety Stock Change Channel Code | 관리자 작업이 들어온 경로: 단건 화면, 조건 선택 일괄, 파일 업로드 일괄, 이관 (IC-419 A). 사유가 관리자 수정·기본값 복귀·작업 원복이면 NOT NULL, 자동 사유(신규 행, 등급 배치, 기본값 변경 적용, 만료 복귀)는 NULL (CK). 이관 행(관리자 수정, 행위자 BATCH, IC-137 A)은 이관. 예: 아우터 조건으로 고른 일괄 수정에 셔츠가 섞인 것(관리자 변경 사유 적용 대상 선택 오류)은 조건 선택 일괄 행만 모아 본다.',
  BULK_SOURCE_ROW_NO INT NULL COMMENT '일괄 업로드 원본 행 번호 | Bulk Upload Source Row Number | 파일 업로드 일괄이면 업로드 파일의 줄 번호(머리글 다음 줄이 1), 그 밖에는 NULL (CK, IC-419 A). 예: 12/1 엑셀 300줄 일괄 상향 중 147번째 줄의 패딩 L이 5가 아니라 50으로 들어간 것을 원본 파일과 대조한다.',
  BEFORE_SAFETY_STOCK_QTY INT NULL COMMENT '이전 안전 재고 수량 | Before Safety Stock Quantity | 신규 행 기본값이면 NULL, 아니면 NOT NULL (CK).',
  AFTER_SAFETY_STOCK_QTY INT NOT NULL COMMENT '새 안전 재고 수량 | After Safety Stock Quantity | 바뀐 뒤의 값. 예: 5 → 8의 8.',
  NORMAL_QTY_AT_CHANGE INT NOT NULL COMMENT '변경 시점 정상 수량 | Normal Quantity at Change | 변경 시점 판매 가능 수량과 같은 시점(현재고 UPDATE 직후 같은 트랜잭션에서 다시 읽기, IC-406 A)의 NORMAL_QTY (IC-410 A). 정상 − 예약 − 할당 = 변경 시점 판매 가능 수량 (CK). 신규 행 기본값이면 0 (CK). 예: 판매 가능이 똑같이 8이어도 (가) 정상 12, 예약 0, 할당 4와 (나) 정상 30, 예약 10, 할당 12를 가린다. (나)는 결제 대기 10장이 만료되면 다시 팔 수 있다. 변경 시점 판매 가능 수량은 저장하지 않고 정상 − 예약 − 할당으로 계산한다 (IC-552 A).',
  RESERVED_QTY_AT_CHANGE INT NOT NULL COMMENT '변경 시점 예약 수량 | Reserved Quantity at Change | 같은 시점의 RESERVED_QTY(결제 대기 주문이 잡은 수량, 풀리면 돌아온다) (IC-410 A). 신규 행 기본값이면 0 (CK).',
  ALLOCATED_QTY_AT_CHANGE INT NOT NULL COMMENT '변경 시점 할당 수량 | Allocated Quantity at Change | 같은 시점의 ALLOCATED_QTY(결제 완료·출고 요청에 배정된 수량, 나갈 물량) (IC-410 A). 신규 행 기본값이면 0 (CK).',
  OTHER_WAREHOUSE_ORDERABLE_QTY_AT_CHANGE INT NULL COMMENT '변경 시점 다른 창고 일반 주문 가능 수량 합계 | Other Warehouse General Orderable Quantity at Change | 같은 SKU의 다른 창고 현재고 행 일반 주문 가능 수량 합계 (IC-412 A). 고객 화면의 남은 수량·품절은 모든 창고 합계로 보므로(IC-355 B) 이 변경이 고객 품절을 만들었는지 답한다. 같은 트랜잭션에서 다른 창고 행을 FOR SHARE로 읽어 합산하고, 다른 창고 행이 없으면 0. 여러 창고를 한 작업으로 함께 바꾸면 NULL이고 같은 작업 키 행을 모아 본다. 예: 패딩 L 이천 6 → 0이어도 부산이 4면 고객 화면은 10 → 4라 품절이 아니다. 부산이 0이었으면 이 변경이 고객 품절을 만들었다.',
  BEFORE_SOLD_OUT_AT DATETIME(6) NULL COMMENT '변경 전 품절 시작 일시 | Before Sold Out Since | 변경 직전 이 현재고 행의 SOLD_OUT_AT. 품절이 아니었거나 신규 행이면 NULL (IC-411 B). 현재고 값은 다시 판매 가능해지면 지워지므로 여기 남긴다. 변경 후 품절 시작 일시는 저장하지 않고 계산한다: 최초 판매 가능 일시가 있고 변경 후 일반 주문 가능(GREATEST(변경 시점 판매 가능 − 새 안전 재고, 0))이 0이면 이 값, 이 값이 NULL이면 이 행의 CREATED_AT, 0보다 크면 NULL(현재고 품절 시작 일시 CK와 같은 규칙). 예: 09:10부터 품절이던 니트 M 이천을 14:00에 8 → 2로 내려 판매를 재개하면 이 값은 09:10이라 4시간 50분 품절이 남는다.',
  BEFORE_MANUAL_YN CHAR(1) NULL COMMENT '이전 수동 지정 여부 | Before Manually Set Flag | 신규 행 기본값이면 NULL. 기본값 복귀와 수동 지정 만료 복귀는 Y (IC-19 A, IC-134 A).',
  AFTER_MANUAL_YN CHAR(1) NOT NULL COMMENT '새 수동 지정 여부 | After Manually Set Flag | 관리자 수정이면 Y, 등급 기본값 적용·등급 없음 기본값·기본값 변경 적용·기본값 복귀·수동 지정 만료 복귀·신규 행 기본값이면 N (IC-128 A, IC-134 A). 작업 원복은 대상 작업 행의 이전 수동 지정 여부와 같다 (IC-133 A).',
  BEFORE_MANUAL_END_DT DATE NULL COMMENT '이전 수동 지정 종료일 | Before Manual Setting End Date | 바뀌기 전 현재고의 안전 재고 수동 지정 종료일 (IC-130 A). 종료일이 없었거나 신규 행이면 NULL. 이전 수동 지정 여부가 N이면 NULL (CK, 현재고 CK와 같은 규칙).',
  AFTER_MANUAL_END_DT DATE NULL COMMENT '새 수동 지정 종료일 | After Manual Setting End Date | 바뀐 뒤의 종료일 (IC-130 A). 새 수동 지정 여부가 N이면 NULL (CK). 지난 날짜는 넣을 수 없다(>= DATE(CREATED_AT), 오늘은 허용, CK, IC-135 A). 현재고는 오늘 날짜를 CHECK에 쓸 수 없어 같은 트랜잭션의 이 행이 대신 막는다. 관리자가 종료일만 직접 고쳐도 1행이고 사유는 관리자 수정(메모 필수)이다. 그 작업을 원복하면 작업 원복이다(예: 12/22 "12/20 연장 원복"은 1/15 → 12/31, 값 그대로, IC-133 A). 예: 12/1 패딩 L 5 → 20, 종료일 12/31(이전 NULL, 새 12/31) → 12/20 종료일만 1/15로 연장(값 20 → 20, Y → Y, 12/31 → 1/15, 메모 "행사 연장") → 1/16 배치 수동 지정 만료 복귀(20 → 5, Y → N, 1/15 → NULL, IC-134 A).',
  APPLIED_STOCK_GRADE_CD VARCHAR(10) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NULL COMMENT '적용 재고 등급 코드 | Applied Stock Grade Code | 등급 기본값 적용이면 NOT NULL (CK). 기본값 복귀, 수동 지정 만료 복귀, 수동 지정 N으로 되돌린 작업 원복, 신규 행 기본값, 기본값 변경 적용은 그때 등급이 있으면 채운다(등급 없음이면 NULL). 예: B → A로 올라 A 기본값 8을 적용. 값 목록은 INV_STOCK.STOCK_GRADE_CD와 같다. 값 목록 CK를 함께 고친다.',
  BEFORE_STOCK_GRADE_CD VARCHAR(10) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NULL COMMENT '이전 재고 등급 코드 | Before Stock Grade Code | 등급 기본값 적용·등급 없음 기본값이면 현재고를 고치기 전 등급(판매 이력 없음이었으면 NULL). 다른 사유이면 NULL (CK, IC-126 C). 예: B → A면 B, C → 판매 이력 없음이면 C. 안전 재고가 바뀐 행에만 남아 등급 이력으로는 불완전하다. 등급 추세는 2차 재고 스냅샷에 등급을 넣을지 그 테이블 검토 때 본다(진행메모). 값 목록은 INV_STOCK.STOCK_GRADE_CD와 같다. 값 목록 CK를 함께 고친다.',
  STOCK_GRADE_EVALUATION_YM_AT_CHANGE VARCHAR(6) NULL COMMENT '변경 시점 재고 등급 산정 연월 | Stock Grade Evaluation Year-Month at Change | 변경 시점 현재고의 STOCK_GRADE_EVALUATION_YM을 복사한다. 아직 산정하지 않았으면 NULL (IC-413 A). 적용 등급이 NULL인 행이 "산정했는데 판매 이력 없음"인지 "아직 산정 전"인지 가린다. 예: 12/3 관리자 수정 두 행이 모두 적용 등급 NULL이어도 니트 M은 202611(판매 이력 없음), 11/20 등록한 신상 코트는 NULL(산정 전).',
  POLICY_DEFAULT_SAFETY_STOCK_QTY INT NOT NULL COMMENT '변경 당시 정책 기본 안전 재고 수량 | Policy Default Safety Stock Quantity at Change | 넣는 순간 그 행에 적용되는 정책 기본값(재고 등급 기준의 등급 기본값, 등급 없으면 등급 없음 행)을 복사한다 (IC-127 B, IC-309 A). 어느 버전 행에서 왔는지는 적용 등급과 변경 일시로 찾는다 (IC-314 B). 관리자 수정과 수동 지정 Y로 되돌린 작업 원복이 아닌 사유는 새 안전 재고 수량과 같다 (CK, IC-133 A). 예: A등급 기본값 8일 때 관리자가 7 → 10으로 올리면 8이 남아 정책보다 2개 더 잡았음을 안다. 나중에 기본값을 12로 바꿔도 당시 판단이 남는다.',
  ADMIN_CHANGE_REASON_CD VARCHAR(30) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NULL COMMENT '관리자 변경 사유 코드 | Administrator Change Reason Code | 관리자가 왜 바꿨나를 고르는 업무 사유 (IC-136 B). 관리자 수정·작업 원복·기본값 복귀이면 NOT NULL, 다른 사유이면 NULL (CK, IC-146 A). 메모는 관리자 수정·작업 원복에서 필수이고, 기본값 복귀는 기타를 골랐을 때만 필수다 (CK, IC-149 A). 작업 원복 행은 원래 작업의 이유가 아니라 되돌리는 이유를 고른다 (IC-145 A). 예: 12/1 기획전 대비 상향 → 기획전 대비, 12/5 기획전 취소로 원복 → 운영 계획 철회, 12/3 생산 지연으로 상향 → 입고 차질 대비, 5를 50으로 잘못 넣은 것을 고침 → 입력 오류 정정, 이관 → 기타(집계 때 작업 키 MIGRATION:으로 뺀다, IC-147 B). 분기 말 "기획전 때문에 올린 건"을 바로 센다. 특정 실물을 빼 두는 품질 확인·촬영 대기는 안전 재고가 아니라 보류(보류 사유 품질 확인, 촬영 대기)로 처리한다 (IC-148 A).',
  REVERTED_OPERATION_KEY_VAL VARCHAR(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NULL COMMENT '원복 대상 작업 키 | Reverted Operation Key | 작업 원복이 되돌린 작업의 변경 작업 키 (IC-133 A). 작업 원복이면 NOT NULL, 아니면 NULL (CK). 인덱스는 두지 않는다. 대상은 관리자 작업(관리자 수정, 기본값 복귀)만이고 자동 작업은 되돌리지 않는다(애플리케이션 검사). 되돌리는 값은 대상 행의 이전 수동 지정 여부로 정한다: Y였으면 이전 값과 이전 종료일, N이었으면 지금 기본값·N·종료일 NULL. 그 작업 뒤 다른 변경이 있거나 옛 종료일이 이미 지난 현재고는 건너뛴다. 예: 12/1 일괄 상향(UUID a1…)을 12/10 원복하면 패딩 L(5 → 20, N → Y)은 20 → 8(그사이 바뀐 기본값), Y → N이고 이 컬럼은 a1…이다. 니트 M(7 → 15, Y → Y)은 15 → 7, Y 유지.',
  CHANGE_NOTE_CN VARCHAR(167) NULL COMMENT '변경 메모 | Change Note | 관리자 수정·작업 원복이면 NOT NULL (CK, IC-59 A, IC-133 A). 예: "겨울 행사 대비 상향", 종료일만 바꾸면 "행사 연장, 1/15까지" (IC-130 A), 원복이면 "12/1 일괄 상향 취소".',
  SAFETY_USAGE_WINDOW_START_AT DATETIME(6) NULL COMMENT '안전 재고 사용량 집계 시작 일시 | Safety Stock Usage Window Start At | 관리자가 판단에 쓴 안전 재고 사용량 집계 기간의 시작 (IC-414 A). 집계 3개는 함께 NULL이거나 함께 값이고 시작 < 끝 (CK). 관리자 변경 사유가 고객 대응 확보분 조정이면 필수 (CK), 다른 사유는 선택. 예: 12/5 10:00 니트 M 이천 5 → 12, 근거 "11/28 10:00 ~ 12/5 10:00 교환·재발송에 안전 재고 9장 사용".',
  SAFETY_USAGE_WINDOW_END_AT DATETIME(6) NULL COMMENT '안전 재고 사용량 집계 종료 일시 | Safety Stock Usage Window End At | 집계 기간의 끝. 끝 시각은 기간에 넣지 않는다(시작 <= 확보 일시 < 끝) (IC-414 A).',
  SAFETY_STOCK_USED_QTY_IN_WINDOW INT NULL COMMENT '집계 기간 안전 재고 사용 수량 | Safety Stock Used Quantity in Window | 같은 현재고의 출고용 재고 확보 행 중 확보 일시가 집계 기간 안인 행의 SAFETY_STOCK_USED_QTY 합계를 화면이 계산해 넣은 값 (IC-414 A). 확보 순간 값이라 그 뒤 해제된 확보도 들어간다. 0이면 0. 확보 행과 다시 맞는지는 매일 검증이 본다. 예: 같은 7일 셔츠 S는 0장이라 5 → 3으로 내렸다.',
  RELATED_INBOUND_PLAN_ID BIGINT NULL COMMENT '관련 입고 예정 식별 번호 | Related Inbound Plan Identifier | 입고 차질 대비 조정의 근거가 된 입고 예정 한 건 (IC-415 A). 관리자 변경 사유가 입고 차질 대비일 때만 값이 있고, 한 건으로 특정하지 못하면 NULL (CK). 같은 현재고의 입고 예정인지는 애플리케이션 검사 + 매일 검증. 이 행이 가리키는 입고 예정은 삭제 배치가 지우지 않는다(입고 예정 삭제 조건). 예: 12/3 니트 M 2차 입고(ID 42) 지연 우려로 5 → 15.',
  INBOUND_PLANNED_DT_AT_CHANGE DATE NULL COMMENT '변경 시점 입고 예정일 | Inbound Planned Date at Change | 관련 입고 예정의 그때 PLANNED_DT 복사 (IC-415 A). 입고 예정일은 밀리면 덮어쓰므로 당시 판단을 여기 남긴다. 관련 입고 예정 ID와 함께 NULL이거나 함께 값 (CK). 예: 12/3에 12/28이었는데 1/2에 1/5로 바뀌어도 12/28이 남는다.',
  INBOUND_UNRECEIVED_QTY_AT_CHANGE INT NULL COMMENT '변경 시점 입고 미도착 수량 | Inbound Unreceived Quantity at Change | 관련 입고 예정의 그때 예정 수량 − 입고 수량 (IC-415 A). 관련 입고 예정 ID와 함께 NULL이거나 함께 값 (CK). 예: 60장 중 0장 도착이면 60, 40장 도착 뒤라면 20.',
  PLANNED_RELEASE_AT DATETIME(6) NULL COMMENT '단계 오픈 해제 예정 일시 | Planned Release At | 단계 오픈 물량(관리자 변경 사유 STAGED_RELEASE)으로 묶은 물량을 다음에 풀 예정 시각 (IC-417 A). 해제 예정 수량과 함께 NULL이거나 함께 값이고, 관리자 변경 사유가 단계 오픈 물량일 때만 값이 있다 (CK). 예정만 바꿔도(값 그대로) 관리자 수정 1행을 넣을 수 있다(변경 없음 CK의 예외). 지금 유효한 예정은 그 현재고의 마지막 단계 오픈 행이고, 예정 시각이 지났는데 안전 재고가 그대로인 행을 매일 점검한다. 시각에 맞춰 내리는 것은 관리자다(IC-143 A). 예: 12/1 패딩 M 2 → 302(12/10 20:00에 100장), 12/8 12/11 20:00으로 미룸(302 그대로), 12/11 20:00 302 → 202(다음 12/15 20:00에 200장).',
  PLANNED_RELEASE_QTY INT NULL COMMENT '단계 오픈 해제 예정 수량 | Planned Release Quantity | 해제 예정 일시에 풀 수량 (IC-417 A). 예: 안전 재고 302 중 20:00에 100장만 풀고 202는 다음 오픈과 고객 대응을 위해 둔다.',
  RELATED_STOCK_EXCEPTION_ID BIGINT NULL COMMENT '관련 재고 예외 식별 번호 | Related Stock Exception Identifier | 재고 불일치 대비 조정의 근거가 된 재고 예외 (IC-418 A, IC-144 A 변경). 관리자 변경 사유가 재고 불일치 대비이면 NOT NULL, 아니면 NULL (CK). FK 없이 값 참조: 조정으로 이어지지 않은 재고 예외는 처리 완료 + 1년 뒤 지워지지만 이 이력은 5년 남는다. 같은 현재고의 예외인지는 저장 때 애플리케이션이 확인한다. 매일 점검이 "처리가 끝난 예외인데 안전 재고를 내리지 않은 행"을 찾는다. 예: 12/3 재고 예외 77번(장부 차이 5장)으로 3 → 8, 12/7 조정 완료인데 12/20에도 8.',
  RELATED_EXHIBITION_ID BIGINT NULL COMMENT '관련 기획전 식별 번호 | Related Exhibition Identifier | 기획전 대비 상향(관리자 변경 사유 PROMOTION_PREP)의 대상 기획전 (프로모션 PM-32 A, IC-512 A, IC-416 B 변경). 기획전 대비가 아니면 NULL(CK), 기획전 대비라도 기획전이 정해지기 전이면 NULL 허용. FK 없이 기획전 PRM_EXHIBITION의 값 참조(전시 PM-88 A, IC-524 A): 기획전은 종료 + 6개월 뒤 지울 수 있고 이력은 그 뒤에도 남으므로 FK를 걸지 않는다. 재고 매일 점검이 기획전 행이 남아 있는 동안 있는지 대조한다. 기획전별 상향 행 집계에 쓴다. 예: 12/1 겨울 아우터 기획전 7 대비 코트 BK-M 5 → 15.',
  CREATED_BY_TYPE_CD VARCHAR(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL COMMENT '생성 행위자 유형 코드 | Created By Actor Type Code | MEMBER, ADMIN, SYSTEM, BATCH, EXTERNAL, GUEST (선행 결정 8).',
  CREATED_BY VARCHAR(100) NOT NULL COMMENT '생성 행위자 식별 값 | Created By Actor Identifier | 유형에 따른 회원 ID, 관리자 ID, 업체 코드 등.',
  CREATED_AT DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '행 생성 일시 | Created At',
  UPDATED_BY_TYPE_CD VARCHAR(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NULL COMMENT '최종 수정 행위자 유형 코드 | Updated By Actor Type Code | 수정 전에는 NULL (규칙 1).',
  UPDATED_BY VARCHAR(100) NULL COMMENT '최종 수정 행위자 식별 값 | Updated By Actor Identifier | 수정 전에는 NULL (규칙 1).',
  UPDATED_AT DATETIME(6) NULL COMMENT '행 최종 수정 일시 | Updated At | 수정 전에는 NULL (규칙 1).',
  CONSTRAINT PK_INV_SAFETY_STOCK_HIST PRIMARY KEY (SAFETY_STOCK_HIST_ID),
  CONSTRAINT CK_INV_SAFETY_STOCK_HIST_SAFETY_STOCK_CHANGE_REASON_CD CHECK (SAFETY_STOCK_CHANGE_REASON_CD IN ('NEW_ROW_DEFAULT', 'GRADE_DEFAULT', 'CALCULATED_SAFETY_STOCK', 'NO_GRADE_DEFAULT', 'POLICY_DEFAULT_CHANGE', 'ADMIN_EDIT', 'DEFAULT_RESTORE', 'MANUAL_EXPIRED', 'OPERATION_REVERT')),
  CONSTRAINT CK_INV_SAFETY_STOCK_HIST_SAFETY_STOCK_CHANGE_CHANNEL_CD CHECK (SAFETY_STOCK_CHANGE_CHANNEL_CD IN ('SINGLE_SCREEN', 'BULK_FILTER', 'BULK_FILE', 'MIGRATION')),
  CONSTRAINT CK_INV_SAFETY_STOCK_HIST_BULK_SOURCE_ROW_NO CHECK (BULK_SOURCE_ROW_NO >= 1),
  CONSTRAINT CK_INV_SAFETY_STOCK_HIST_BEFORE_SAFETY_STOCK_QTY CHECK (BEFORE_SAFETY_STOCK_QTY >= 0),
  CONSTRAINT CK_INV_SAFETY_STOCK_HIST_AFTER_SAFETY_STOCK_QTY CHECK (AFTER_SAFETY_STOCK_QTY >= 0),
  CONSTRAINT CK_INV_SAFETY_STOCK_HIST_NORMAL_QTY_AT_CHANGE CHECK (NORMAL_QTY_AT_CHANGE >= 0),
  CONSTRAINT CK_INV_SAFETY_STOCK_HIST_RESERVED_QTY_AT_CHANGE CHECK (RESERVED_QTY_AT_CHANGE >= 0),
  CONSTRAINT CK_INV_SAFETY_STOCK_HIST_ALLOCATED_QTY_AT_CHANGE CHECK (ALLOCATED_QTY_AT_CHANGE >= 0),
  CONSTRAINT CK_INV_SAFETY_STOCK_HIST_OTHER_WAREHOUSE_ORDERABLE_QTY_AT_CHANGE CHECK (OTHER_WAREHOUSE_ORDERABLE_QTY_AT_CHANGE >= 0),
  CONSTRAINT CK_INV_SAFETY_STOCK_HIST_BEFORE_MANUAL_YN CHECK (BEFORE_MANUAL_YN IN ('Y', 'N')),
  CONSTRAINT CK_INV_SAFETY_STOCK_HIST_AFTER_MANUAL_YN CHECK (AFTER_MANUAL_YN IN ('Y', 'N')),
  CONSTRAINT CK_INV_SAFETY_STOCK_HIST_APPLIED_STOCK_GRADE_CD CHECK (APPLIED_STOCK_GRADE_CD IN ('A', 'B', 'C')),
  CONSTRAINT CK_INV_SAFETY_STOCK_HIST_BEFORE_STOCK_GRADE_CD CHECK (BEFORE_STOCK_GRADE_CD IN ('A', 'B', 'C')),
  CONSTRAINT CK_INV_SAFETY_STOCK_HIST_STOCK_GRADE_EVALUATION_YM_AT_CHANGE CHECK (STOCK_GRADE_EVALUATION_YM_AT_CHANGE REGEXP '^[0-9]{4}(0[1-9]|1[0-2])$'),
  CONSTRAINT CK_INV_SAFETY_STOCK_HIST_POLICY_DEFAULT_SAFETY_STOCK_QTY CHECK (POLICY_DEFAULT_SAFETY_STOCK_QTY >= 0),
  CONSTRAINT CK_INV_SAFETY_STOCK_HIST_ADMIN_CHANGE_REASON_CD CHECK (ADMIN_CHANGE_REASON_CD IN ('CS_RESERVE_ADJUSTMENT', 'PROMOTION_PREP', 'STAGED_RELEASE', 'MARKETING_RESERVE', 'DEMAND_FORECAST_CHANGE', 'REPLENISHMENT_DISRUPTION', 'STOCK_DISCREPANCY_BUFFER', 'CLEARANCE_RELEASE', 'PLAN_WITHDRAWAL', 'SCOPE_SELECTION_ERROR', 'MANUAL_ENTRY_CORRECTION', 'OTHER')),
  CONSTRAINT CK_INV_SAFETY_STOCK_HIST_SAFETY_STOCK_USED_QTY_IN_WINDOW CHECK (SAFETY_STOCK_USED_QTY_IN_WINDOW >= 0),
  CONSTRAINT CK_INV_SAFETY_STOCK_HIST_INBOUND_UNRECEIVED_QTY_AT_CHANGE CHECK (INBOUND_UNRECEIVED_QTY_AT_CHANGE >= 0),
  CONSTRAINT CK_INV_SAFETY_STOCK_HIST_PLANNED_RELEASE_QTY CHECK (PLANNED_RELEASE_QTY >= 1),
  CONSTRAINT CK_INV_SAFETY_STOCK_HIST_CREATED_BY_TYPE_CD CHECK (CREATED_BY_TYPE_CD IN ('MEMBER', 'ADMIN', 'SYSTEM', 'BATCH', 'EXTERNAL', 'GUEST')),
  CONSTRAINT CK_INV_SAFETY_STOCK_HIST_UPDATED_BY_TYPE_CD CHECK (UPDATED_BY_TYPE_CD IN ('MEMBER', 'ADMIN', 'SYSTEM', 'BATCH', 'EXTERNAL', 'GUEST')),
  CONSTRAINT CK_INV_SAFETY_STOCK_HIST_BEFORE_VALUES CHECK ((SAFETY_STOCK_CHANGE_REASON_CD = 'NEW_ROW_DEFAULT') = (BEFORE_SAFETY_STOCK_QTY IS NULL) AND (SAFETY_STOCK_CHANGE_REASON_CD = 'NEW_ROW_DEFAULT') = (BEFORE_MANUAL_YN IS NULL) AND (SAFETY_STOCK_CHANGE_REASON_CD <> 'NEW_ROW_DEFAULT' OR BEFORE_MANUAL_END_DT IS NULL)),
  CONSTRAINT CK_INV_SAFETY_STOCK_HIST_NEW_ROW CHECK (SAFETY_STOCK_CHANGE_REASON_CD <> 'NEW_ROW_DEFAULT' OR (NORMAL_QTY_AT_CHANGE = 0 AND RESERVED_QTY_AT_CHANGE = 0 AND ALLOCATED_QTY_AT_CHANGE = 0 AND BEFORE_SOLD_OUT_AT IS NULL AND AFTER_MANUAL_YN = 'N')),
  CONSTRAINT CK_INV_SAFETY_STOCK_HIST_AVAILABLE CHECK ((NORMAL_QTY_AT_CHANGE - RESERVED_QTY_AT_CHANGE - ALLOCATED_QTY_AT_CHANGE) >= 0),
  CONSTRAINT CK_INV_SAFETY_STOCK_HIST_AUTO_REASON CHECK ((CASE WHEN SAFETY_STOCK_CHANGE_REASON_CD IN ('GRADE_DEFAULT', 'CALCULATED_SAFETY_STOCK') THEN BEFORE_MANUAL_YN = 'N' AND AFTER_MANUAL_YN = 'N' AND APPLIED_STOCK_GRADE_CD IS NOT NULL AND CREATED_BY_TYPE_CD = 'BATCH' WHEN SAFETY_STOCK_CHANGE_REASON_CD = 'NO_GRADE_DEFAULT' THEN BEFORE_MANUAL_YN = 'N' AND AFTER_MANUAL_YN = 'N' AND APPLIED_STOCK_GRADE_CD IS NULL AND CREATED_BY_TYPE_CD = 'BATCH' WHEN SAFETY_STOCK_CHANGE_REASON_CD = 'POLICY_DEFAULT_CHANGE' THEN BEFORE_MANUAL_YN = 'N' AND AFTER_MANUAL_YN = 'N' ELSE TRUE END) IS TRUE),
  CONSTRAINT CK_INV_SAFETY_STOCK_HIST_ADMIN_REASON CHECK ((CASE WHEN SAFETY_STOCK_CHANGE_REASON_CD = 'ADMIN_EDIT' THEN AFTER_MANUAL_YN = 'Y' AND CHANGE_NOTE_CN IS NOT NULL WHEN SAFETY_STOCK_CHANGE_REASON_CD = 'DEFAULT_RESTORE' THEN BEFORE_MANUAL_YN = 'Y' AND AFTER_MANUAL_YN = 'N' AND CREATED_BY_TYPE_CD = 'ADMIN' WHEN SAFETY_STOCK_CHANGE_REASON_CD = 'OPERATION_REVERT' THEN CHANGE_NOTE_CN IS NOT NULL AND CREATED_BY_TYPE_CD = 'ADMIN' ELSE TRUE END) IS TRUE),
  CONSTRAINT CK_INV_SAFETY_STOCK_HIST_MANUAL_EXPIRED CHECK ((SAFETY_STOCK_CHANGE_REASON_CD <> 'MANUAL_EXPIRED' OR (CREATED_BY_TYPE_CD = 'BATCH' AND BEFORE_MANUAL_YN = 'Y' AND AFTER_MANUAL_YN = 'N' AND BEFORE_MANUAL_END_DT IS NOT NULL AND BEFORE_MANUAL_END_DT < DATE(CREATED_AT)))),
  CONSTRAINT CK_INV_SAFETY_STOCK_HIST_REVERTED_OPERATION CHECK ((SAFETY_STOCK_CHANGE_REASON_CD = 'OPERATION_REVERT') = (REVERTED_OPERATION_KEY_VAL IS NOT NULL)),
  CONSTRAINT CK_INV_SAFETY_STOCK_HIST_ADMIN_CHANGE_REASON CHECK ((SAFETY_STOCK_CHANGE_REASON_CD IN ('ADMIN_EDIT', 'DEFAULT_RESTORE', 'OPERATION_REVERT')) = (ADMIN_CHANGE_REASON_CD IS NOT NULL) AND (ADMIN_CHANGE_REASON_CD IS NULL OR ADMIN_CHANGE_REASON_CD <> 'OTHER' OR CHANGE_NOTE_CN IS NOT NULL)),
  CONSTRAINT CK_INV_SAFETY_STOCK_HIST_AFTER_MANUAL_END_DT CHECK (AFTER_MANUAL_END_DT IS NULL OR AFTER_MANUAL_END_DT >= DATE(CREATED_AT)),
  CONSTRAINT CK_INV_SAFETY_STOCK_HIST_MANUAL_END CHECK ((AFTER_MANUAL_END_DT IS NULL OR AFTER_MANUAL_YN = 'Y') AND (BEFORE_MANUAL_END_DT IS NULL OR (BEFORE_MANUAL_YN IS NOT NULL AND BEFORE_MANUAL_YN = 'Y'))),
  CONSTRAINT CK_INV_SAFETY_STOCK_HIST_CHANGED CHECK (BEFORE_SAFETY_STOCK_QTY IS NULL OR BEFORE_SAFETY_STOCK_QTY <> AFTER_SAFETY_STOCK_QTY OR BEFORE_MANUAL_YN <> AFTER_MANUAL_YN OR NOT (BEFORE_MANUAL_END_DT <=> AFTER_MANUAL_END_DT) OR (SAFETY_STOCK_CHANGE_REASON_CD = 'ADMIN_EDIT' AND ADMIN_CHANGE_REASON_CD <=> 'STAGED_RELEASE' AND PLANNED_RELEASE_AT IS NOT NULL)),
  CONSTRAINT CK_INV_SAFETY_STOCK_HIST_USAGE_WINDOW CHECK (((SAFETY_USAGE_WINDOW_START_AT IS NULL) = (SAFETY_USAGE_WINDOW_END_AT IS NULL)) AND ((SAFETY_USAGE_WINDOW_START_AT IS NULL) = (SAFETY_STOCK_USED_QTY_IN_WINDOW IS NULL)) AND (SAFETY_USAGE_WINDOW_START_AT IS NULL OR SAFETY_USAGE_WINDOW_START_AT < SAFETY_USAGE_WINDOW_END_AT) AND (ADMIN_CHANGE_REASON_CD IS NULL OR ADMIN_CHANGE_REASON_CD <> 'CS_RESERVE_ADJUSTMENT' OR SAFETY_USAGE_WINDOW_START_AT IS NOT NULL)),
  CONSTRAINT CK_INV_SAFETY_STOCK_HIST_RELATED_INBOUND_PLAN CHECK (((RELATED_INBOUND_PLAN_ID IS NULL) = (INBOUND_PLANNED_DT_AT_CHANGE IS NULL)) AND ((RELATED_INBOUND_PLAN_ID IS NULL) = (INBOUND_UNRECEIVED_QTY_AT_CHANGE IS NULL)) AND (RELATED_INBOUND_PLAN_ID IS NULL OR ADMIN_CHANGE_REASON_CD <=> 'REPLENISHMENT_DISRUPTION')),
  CONSTRAINT CK_INV_SAFETY_STOCK_HIST_PLANNED_RELEASE CHECK (((PLANNED_RELEASE_AT IS NULL) = (PLANNED_RELEASE_QTY IS NULL)) AND (PLANNED_RELEASE_AT IS NULL OR ADMIN_CHANGE_REASON_CD <=> 'STAGED_RELEASE')),
  CONSTRAINT CK_INV_SAFETY_STOCK_HIST_RELATED_STOCK_EXCEPTION CHECK ((ADMIN_CHANGE_REASON_CD <=> 'STOCK_DISCREPANCY_BUFFER') = (RELATED_STOCK_EXCEPTION_ID IS NOT NULL)),
  CONSTRAINT CK_INV_SAFETY_STOCK_HIST_RELATED_EXHIBITION CHECK (RELATED_EXHIBITION_ID IS NULL OR ADMIN_CHANGE_REASON_CD <=> 'PROMOTION_PREP'),
  CONSTRAINT CK_INV_SAFETY_STOCK_HIST_CHANNEL CHECK ((SAFETY_STOCK_CHANGE_REASON_CD IN ('ADMIN_EDIT', 'DEFAULT_RESTORE', 'OPERATION_REVERT')) = (SAFETY_STOCK_CHANGE_CHANNEL_CD IS NOT NULL) AND (SAFETY_STOCK_CHANGE_CHANNEL_CD <=> 'BULK_FILE') = (BULK_SOURCE_ROW_NO IS NOT NULL)),
  CONSTRAINT CK_INV_SAFETY_STOCK_HIST_POLICY_DEFAULT CHECK (SAFETY_STOCK_CHANGE_REASON_CD = 'ADMIN_EDIT' OR (SAFETY_STOCK_CHANGE_REASON_CD = 'OPERATION_REVERT' AND AFTER_MANUAL_YN = 'Y') OR POLICY_DEFAULT_SAFETY_STOCK_QTY = AFTER_SAFETY_STOCK_QTY),
  CONSTRAINT CK_INV_SAFETY_STOCK_HIST_BEFORE_STOCK_GRADE CHECK (BEFORE_STOCK_GRADE_CD IS NULL OR SAFETY_STOCK_CHANGE_REASON_CD IN ('GRADE_DEFAULT', 'NO_GRADE_DEFAULT', 'CALCULATED_SAFETY_STOCK')),
  UNIQUE KEY UK_INV_SAFETY_STOCK_HIST_STOCK_ID_CHANGE_OPERATION_KEY_VAL (STOCK_ID, CHANGE_OPERATION_KEY_VAL),
  KEY IX_INV_SAFETY_STOCK_HIST_STOCK_ID_CREATED_AT (STOCK_ID, CREATED_AT),
  KEY IX_INV_SAFETY_STOCK_HIST_RELATED_INBOUND_PLAN_ID (RELATED_INBOUND_PLAN_ID),
  KEY IX_INV_SAFETY_STOCK_HIST_RELATED_STOCK_EXCEPTION_ID (RELATED_STOCK_EXCEPTION_ID),
  KEY IX_INV_SAFETY_STOCK_HIST_RELATED_EXHIBITION_ID (RELATED_EXHIBITION_ID)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='안전 재고 변경 이력 | Safety Stock Change History | 판매 상품 현재고의 안전 재고, 수동 지정 여부, 수동 지정 종료일 중 하나라도 바뀔 때마다 1행 (IC-53 C, IC-58 A, IC-130 A). "왜 8이 됐나"를 사유, 적용 등급, 수동 지정 여부의 변화로 답한다 (IC-59 A). "이 변경 때문에 품절이 됐나"는 변경 시점 판매 가능 수량으로(IC-123 A), "한 번의 작업으로 바뀐 행"은 변경 작업 키로(IC-124 A) 답한다. 값·수동 지정 여부·종료일이 모두 그대로인 행은 남기지 않는다 (IC-125 A, IC-130 A). 현재고 UPDATE와 같은 트랜잭션에서 넣고 고치지 않는다. 변경자는 시스템 컬럼(CREATED_BY_TYPE_CD: 관리자 ADMIN, 등급 배치 BATCH)이 남긴다. 리오더 기준은 남기지 않는다 (IC-58 A).';

CREATE TABLE INV_STOCK_SNAPSHOT (
  STOCK_SNAPSHOT_ID BIGINT NOT NULL AUTO_INCREMENT COMMENT '재고 스냅샷 고유 식별 번호 | Stock Snapshot Unique Identifier',
  STOCK_ID BIGINT NOT NULL COMMENT '현재고 식별 번호 | Stock on Hand Identifier | 현재고 행. MySQL 파티션 테이블이라 FK를 걸지 않는다 (IC-404 A, MY-7 A). 스냅샷 배치가 현재고에서 읽어 만들어 없는 ID가 들어가지 않고, 매일 검증 배치가 확인한다. 현재고 행은 지우지 않는다 (T-4 A).',
  SNAPSHOT_DT DATE NOT NULL COMMENT '스냅샷 일자 | Snapshot Date | 마감 시각 기준 하루 (마감 시각은 공통코드 정책값 STOCK_POLICY.DAILY_CLOSING_TIME). (STOCK_ID, SNAPSHOT_DT) UK. 파티션 키라 PK에 들어간다 (IC-405 A).',
  MONTH_END_YN CHAR(1) NOT NULL DEFAULT 'N' COMMENT '월말 스냅샷 여부 | Month-End Snapshot Flag | Y면 모든 현재고 행을 남긴 월말 행이고 결산 확정 + 10년 보존한다 (8-6 C, IC-292 A).',
  CAPTURED_AT DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '읽은 일시 | Captured At | 배치가 현재고를 실제로 읽은 시각 (IC-78 A). 예약·할당·안전 재고는 이 시각의 값이다. 예: 마감 0시, 배치 00:05이면 00:05. 실물 4개는 원장으로 마감 시각 값으로 되돌려 이 값과 상관없다.',
  NORMAL_QTY INT NOT NULL DEFAULT 0 COMMENT '정상 수량 | Normal Quantity',
  INSPECTION_PENDING_QTY INT NOT NULL DEFAULT 0 COMMENT '검수 대기 수량 | Inspection Pending Quantity',
  DEFECTIVE_QTY INT NOT NULL DEFAULT 0 COMMENT '불량 수량 | Defective Quantity',
  HOLD_QTY INT NOT NULL DEFAULT 0 COMMENT '보류 수량 | Hold Quantity',
  RESERVED_QTY INT NOT NULL DEFAULT 0 COMMENT '예약 수량 | Reserved Quantity',
  ALLOCATED_QTY INT NOT NULL DEFAULT 0 COMMENT '할당 수량 | Allocated Quantity',
  SAFETY_STOCK_QTY INT NOT NULL DEFAULT 0 COMMENT '안전 재고 수량 | Safety Stock Quantity | 그날의 안전 재고 (8-1 A).',
  MONTH_TO_DATE_INBOUND_QTY INT NOT NULL DEFAULT 0 COMMENT '월 누계 입고 수량 | Month-to-Date Inbound Quantity | 그 달 1일부터 스냅샷 일자까지 생산 입고·반품 입고·고객 직접 반품 입고·반송 입고·기초 재고 합계 (IC-7 A, IC-84 A, IC-94 A, IC-107 A). 기초 재고는 1차에 입고 대신 쓰는 경로라 입고로 센다. 월말 행에서는 그 달 전체 합계라 10년 보존되는 월 수불부가 된다. 정정 행은 원래 사유에 넣어 순액이다. 음수일 수 있다: 마감한 앞 달의 오류를 이번 달에 되돌린 몫이 이번 달 실적보다 큰 경우다 (IC-551 A). 예: 11월 출고 2장을 12-01에 취소하면 −2.',
  MONTH_TO_DATE_OUTBOUND_QTY INT NOT NULL DEFAULT 0 COMMENT '월 누계 출고 수량 | Month-to-Date Outbound Quantity | 판매·재발송·비주문 출고로 나간 수 (양수로 적음, IC-7 A). 음수일 수 있다: 마감한 앞 달의 오류를 이번 달에 되돌린 몫이 이번 달 실적보다 큰 경우다 (IC-551 A). 예: 11월 출고 2장을 12-01에 취소하면 −2.',
  MONTH_TO_DATE_DISPOSAL_QTY INT NOT NULL DEFAULT 0 COMMENT '월 누계 처분 수량 | Month-to-Date Disposal Quantity | 폐기·업체 반품·일괄 매각으로 나간 수 (양수로 적음, IC-7 A). 음수일 수 있다: 마감한 앞 달의 오류를 이번 달에 되돌린 몫이 이번 달 실적보다 큰 경우다 (IC-551 A). 예: 11월 출고 2장을 12-01에 취소하면 −2.',
  MONTH_TO_DATE_ADJUST_QTY INT NOT NULL DEFAULT 0 COMMENT '월 누계 조정 수량 | Month-to-Date Adjustment Quantity | 실사 조정의 증감 합계 (부호 있음, IC-7 A). 포장재 사용·수선 사용은 운영자재 원장으로 옮겼다 (IC-46 A). 검수·보류·불량 전환·수선 복귀 같은 상태 이동은 실물 합계를 바꾸지 않아(원장 CK, IC-87 A) 넣지 않는다. 내부 대사 ④: 전월말 실물 합계 + 입고 − 출고 − 처분 + 조정 + 창고 이동 + 세트 전환 = 당월말 실물 합계 (IC-380 A).',
  MONTH_TO_DATE_TRANSFER_NET_QTY INT NOT NULL DEFAULT 0 COMMENT '월 누계 창고 이동 순증감 수량 | Month-to-Date Warehouse Transfer Net Quantity | 그 달 1일부터 스냅샷 일자까지 창고 이동 출고(−)와 창고 이동 입고(+)의 실물 합계 증감 (부호 있음, IC-380 A, IC-358 C). 회사 안 이동이라 입고·출고에 넣지 않는다. 예: 부산 코트 행 11월 이동 출고 5 → −5.',
  MONTH_TO_DATE_SET_CONVERSION_NET_QTY INT NOT NULL DEFAULT 0 COMMENT '월 누계 세트 전환 순증감 수량 | Month-to-Date Set Conversion Net Quantity | 그 달 1일부터 스냅샷 일자까지 세트 풀기 출고·되묶기 출고(−)와 세트 풀기 입고·되묶기 입고(+)의 실물 합계 증감 (부호 있음, IC-380 A, IC-373 A, IC-377 B). 예: 세트 행 풀기 3 → −3, 상의 행 +3.',
  CREATED_BY_TYPE_CD VARCHAR(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL COMMENT '생성 행위자 유형 코드 | Created By Actor Type Code | MEMBER, ADMIN, SYSTEM, BATCH, EXTERNAL, GUEST (선행 결정 8).',
  CREATED_BY VARCHAR(100) NOT NULL COMMENT '생성 행위자 식별 값 | Created By Actor Identifier | 유형에 따른 회원 ID, 관리자 ID, 업체 코드 등.',
  CREATED_AT DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '행 생성 일시 | Created At',
  UPDATED_BY_TYPE_CD VARCHAR(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NULL COMMENT '최종 수정 행위자 유형 코드 | Updated By Actor Type Code | 수정 전에는 NULL (규칙 1).',
  UPDATED_BY VARCHAR(100) NULL COMMENT '최종 수정 행위자 식별 값 | Updated By Actor Identifier | 수정 전에는 NULL (규칙 1).',
  UPDATED_AT DATETIME(6) NULL COMMENT '행 최종 수정 일시 | Updated At | 수정 전에는 NULL (규칙 1).',
  CONSTRAINT PK_INV_STOCK_SNAPSHOT PRIMARY KEY (STOCK_SNAPSHOT_ID, SNAPSHOT_DT),
  CONSTRAINT CK_INV_STOCK_SNAPSHOT_MONTH_END_YN CHECK (MONTH_END_YN IN ('Y', 'N')),
  CONSTRAINT CK_INV_STOCK_SNAPSHOT_NORMAL_QTY CHECK (NORMAL_QTY >= 0),
  CONSTRAINT CK_INV_STOCK_SNAPSHOT_INSPECTION_PENDING_QTY CHECK (INSPECTION_PENDING_QTY >= 0),
  CONSTRAINT CK_INV_STOCK_SNAPSHOT_DEFECTIVE_QTY CHECK (DEFECTIVE_QTY >= 0),
  CONSTRAINT CK_INV_STOCK_SNAPSHOT_HOLD_QTY CHECK (HOLD_QTY >= 0),
  CONSTRAINT CK_INV_STOCK_SNAPSHOT_RESERVED_QTY CHECK (RESERVED_QTY >= 0),
  CONSTRAINT CK_INV_STOCK_SNAPSHOT_ALLOCATED_QTY CHECK (ALLOCATED_QTY >= 0),
  CONSTRAINT CK_INV_STOCK_SNAPSHOT_SAFETY_STOCK_QTY CHECK (SAFETY_STOCK_QTY >= 0),
  CONSTRAINT CK_INV_STOCK_SNAPSHOT_CREATED_BY_TYPE_CD CHECK (CREATED_BY_TYPE_CD IN ('MEMBER', 'ADMIN', 'SYSTEM', 'BATCH', 'EXTERNAL', 'GUEST')),
  CONSTRAINT CK_INV_STOCK_SNAPSHOT_UPDATED_BY_TYPE_CD CHECK (UPDATED_BY_TYPE_CD IN ('MEMBER', 'ADMIN', 'SYSTEM', 'BATCH', 'EXTERNAL', 'GUEST')),
  UNIQUE KEY UK_INV_STOCK_SNAPSHOT_STOCK_ID_SNAPSHOT_DT (STOCK_ID, SNAPSHOT_DT)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='재고 스냅샷 (판매 상품 일별·월말 수량) | Stock Snapshot | 매일 마감 시각에 그날 원장 변화가 있었거나 수량이 바뀐(현재고 STOCK_QUANTITY_CHANGED_AT이 그날 0시 이후, 다음 날 포함) 행만, 월말에는 모든 행을 남긴다 (8-1 A, IC-14 A, IC-24 A, IC-78 A). 배치가 마감 시각보다 늦게 돌면 실물 4개는 읽은 값에서 마감 시각 이후 원장(업무 일자가 다음 날인 행)을 빼서 마감 시각 값으로 되돌리고, 예약·할당·안전 재고는 읽은 시점 값을 남기며 읽은 시각을 CAPTURED_AT에 둔다 (IC-78 A). 예약·할당·안전 재고만 바뀐 날도 남고, 등급·기준만 바뀐 날은 남지 않는다. 그 달의 사유별 누계 수불을 함께 남겨 월말 행이 10년짜리 월 수불부가 된다 (IC-7 A). 특정 날짜 수량은 그 날 이전의 가장 가까운 스냅샷 + 그 사이 원장(업무 일자)으로 계산하며, 원장이 실물만 담으므로 실물 4개에만 해당한다 (IC-80 A). 늦게 돈 행은 실물(마감 시각)과 예약·할당·안전 재고(CAPTURED_AT)의 시점이 달라 이 행에서 판매 가능을 계산하지 않는다. 예: 자정 정상 10·예약 8, 00:05 정상 15·예약 12이면 행에는 정상 10, 예약 12가 남는다 (IC-80 A). 월 마감을 수정하면 그 달 이후 스냅샷의 실물 4개와 월 누계 6개(IC-380 A)만 원장으로 다시 계산해 고치고, 예약·할당·안전 재고는 당시 값을 둔다. 그 뒤 내부 대사 ①④를 그 달부터 다시 돌린다 (8-2 C, IC-15 A). 그래서 스냅샷에는 판매 가능 CHECK를 두지 않는다(정정한 실물이 당시 예약보다 적을 수 있다). MySQL Event Scheduler 저장 프로시저가 만든다 (선행 11, MY-12 A). 사은품·운영자재는 월말 스냅샷 테이블을 따로 둔다 (IC-47 B). 그날의 수량이 0보다 작게 계산되는 재고는 행을 만들지 않고 재고 예외로 남긴다. 0으로 고치지 않으며, 바로잡기 전에는 그 달을 마감할 수 없다 (IC-605 A).'
PARTITION BY RANGE COLUMNS (SNAPSHOT_DT) (
  PARTITION p202612 VALUES LESS THAN ('2027-01-01'),
  PARTITION p202701 VALUES LESS THAN ('2027-02-01'),
  PARTITION p202702 VALUES LESS THAN ('2027-03-01'),
  PARTITION p202703 VALUES LESS THAN ('2027-04-01'),
  PARTITION p202704 VALUES LESS THAN ('2027-05-01'),
  PARTITION pmax VALUES LESS THAN (MAXVALUE)
);
-- [BATCH] 월말 스냅샷의 등식: 앞 달 월말 실물 합계 + 입고 − 출고 − 처분 + 조정 + 창고 이동 + 세트 전환 = 이번 달 월말 실물 합계 (내부 대사 ④, IC-380 A). 월 누계 여섯 칸은 부호 있음

CREATE TABLE INV_MONTHLY_CLOSING (
  MONTHLY_CLOSING_ID BIGINT NOT NULL AUTO_INCREMENT COMMENT '재고 월 마감 고유 식별 번호 | Inventory Monthly Closing Unique Identifier',
  CLOSING_YM VARCHAR(6) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL COMMENT '마감 연월 | Closing Year-Month | 예: 202612. 회사 단위라 창고 컬럼이 없다 (T-11 A). 행은 매월 20일부터 말일까지 매일 배치가 다음 달 행이 없으면 미마감으로 만들고(있으면 UK에 걸려 아무것도 하지 않음), 말일 배치까지 실패하면 알린다 (IC-250 A, IC-276 A). 첫 달은 기초 재고를 넣을 때 만들고, 테이블에서 가장 이른 달이 첫 달이다. 첫 달보다 앞 달의 행은 만들 수 없다 (IC-272 A). 행이 없는 달은 원장을 넣을 수 없다.',
  MONTHLY_CLOSING_STATUS_CD VARCHAR(30) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL COMMENT '월 마감 상태 코드 | Monthly Closing Status Code | 미마감, 가마감, 마감, 수정 입력 허용, 결산 확정 (8-2 C, IC-262 A, IC-264 A, IC-265 A). 전이: 미마감 → 가마감·마감, 가마감 → 마감·미마감(가마감 취소), 마감 → 수정 입력 허용·결산 확정, 수정 입력 허용 → 마감, 결산 확정은 끝 (IC-267 A). 원장은 "행이 있고 미마감·수정 입력 허용"인 달은 모든 사유, 가마감 달은 원장 사유 코드의 ATTR2가 Y(가마감 입력 가능)인 사유만 넣고, 판정은 원장 3개가 같은 공통 조회로 한다(입력 가능 여부 생성 컬럼은 두지 않음, IC-259 B).',
  CLOSED_AT DATETIME(6) NULL COMMENT '마감 일시 | Closed At | 마지막으로 마감한 시각. 마감·수정 입력 허용·결산 확정이면 NOT NULL, 미마감·가마감이면 NULL (CK, IC-252 A).',
  FIRST_CLOSED_AT DATETIME(6) NULL COMMENT '최초 마감 일시 | First Closed At | 처음 마감한 시각. 처음 마감할 때 채우고 고치지 않는다. 마감 지연 지표("익월 N영업일 안에 마감했나")와 회계에 넘긴 기준 시점은 이 값으로 본다. 마감·수정 입력 허용·결산 확정이면 NOT NULL이고 마감 일시 이하, 미마감·가마감이면 NULL (CK, IC-252 A, T-9 A의 최초 예정일과 같은 방식).',
  CLOSED_BY_ADMIN_USER_ID BIGINT NULL COMMENT '마감 관리자 식별 번호 | Closing Administrator Identifier | 마지막으로 마감한 관리자. 마감·수정 입력 허용·결산 확정이면 NOT NULL (CK, IC-252 A). 관리자 SYS_ADMIN_USER.ADMIN_USER_ID FK (관리자 AD-1 A, IC-513 A).',
  CLOSED_LEDGER_ROW_CNT BIGINT NULL COMMENT '마감 대조 원장 행 수 | Closed Ledger Row Count | 마감할 때 COUNT로 센 그 달 업무 일자의 판매 상품 수불 원장 행 수 (IC-253 A). 거래가 없는 달은 0 (IC-274 A). 재마감하면 새로 센다. 마감·수정 입력 허용·결산 확정이면 NOT NULL, 미마감·가마감이면 NULL (CK). 마감한 달의 행은 정상이라면 바뀌지 않으므로(정정은 미마감 달 업무 일자) 일 배치(MySQL Event Scheduler)가 마감·결산 확정 달을 다시 세어 다르면 재고 예외를 열기 전에는 배치 실행 이력과 알림, 연 뒤에는 재고 예외로 남긴다 (IC-329 A). 원장의 업무 일자 인덱스로 그 달 행만 읽는다 (IC-400 A). 원장 행이 남아 있는 달(IC-291 A의 보존 기간 이내)만 다시 세고, 대조값은 10년 남겨 월 수불부의 근거로 쓴다 (IC-274 A).',
  CLOSED_LEDGER_NET_QTY BIGINT NULL COMMENT '마감 대조 원장 실물 증감 합계 | Closed Ledger Net Physical Quantity | 같은 행들의 실물 4칸 증감 합계(정상 + 검수 대기 + 불량 + 보류, 부호 있음) (IC-253 A). COALESCE(SUM(...), 0)으로 세어 거래가 없는 달은 0 (계산식이라 CHECK의 일괄 NVL 금지와 무관, IC-274 A). NULL 조건과 대조 방식은 행 수와 같다. 사은품·운영자재 원장은 월말 스냅샷이 사유별 수불을 남기므로 대조값을 두지 않는다.',
  OPEN_EXCEPTION_CNT INT NULL COMMENT '마감 때 확인 중 재고 예외 수 | Open Stock Exception Count at Closing | 마감할 때 그 달까지 감지되어 확인 중인 재고 예외 수 (IC-254 A). 재고 예외를 열기 전에는 NULL (IC-329 A). 0보다 크면 마감 메모 필수 (CK). 미마감·가마감이면 NULL (CK, IC-275 A). 확인 중 예외가 있어도 마감은 막지 않는다.',
  CLOSING_NOTE_CN VARCHAR(334) NULL COMMENT '마감 메모 | Closing Note | 미해결 차이를 안고 마감한 근거 등 (IC-254 A). 확인 중 재고 예외 수가 0보다 크면 TRIM(CLOSING_NOTE_CN) IS NOT NULL (CK, 예외 수가 NULL이면 통과). 미마감·가마감이면 NULL (CK, IC-275 A, 가마감 중 미결 사항은 상태 이력이나 관리자 작업 로그). 재마감하면 새 메모로 덮어쓴다(이전 메모는 상태 이력).',
  PRE_CLOSED_AT DATETIME(6) NULL COMMENT '가마감 일시 | Pre-Closed At | 마지막으로 가마감한 시각 (IC-264 A). 가마감이면 NOT NULL, 미마감이면 NULL(가마감 취소 때 비움, 경위는 상태 이력). 마감한 뒤에는 마지막 가마감 값을 남긴다 (CK). 최초 마감 일시보다 앞이어야 한다(둘 중 하나가 NULL이면 통과, CK, IC-269 A). 가마감을 거치지 않고 마감한 달은 NULL (IC-267 A).',
  PRE_CLOSED_BY_ADMIN_USER_ID BIGINT NULL COMMENT '가마감 관리자 식별 번호 | Pre-Closing Administrator Identifier | 마지막으로 가마감한 관리자 (IC-264 A). NULL 조건은 가마감 일시와 같다: 상태와 상관없이 둘 다 있거나 둘 다 없다 (CK, IC-281 A). 관리자 SYS_ADMIN_USER.ADMIN_USER_ID FK (관리자 AD-1 A, IC-513 A).',
  FINALIZED_AT DATETIME(6) NULL COMMENT '결산 확정 일시 | Finalized At | 회계 결산(법인세 신고·감사)이 끝나 이 달을 잠근 시각 (IC-265 A). 결산 확정이면 NOT NULL이고 마감 일시보다 뒤, 아니면 NULL (CK). 되돌리지 않으며, 그 뒤 찾은 오류 중 원장 오기는 같은 사유의 정정·재기록 행을 미마감 달 업무 일자로 넣는다. 원장 없이 실물이 다른 차이는 실사 조정을 열기 전에는 원장으로 넣지 않고 마감 메모·관리자 작업 로그에 남겨 실사 조정을 열 때 넣는다 (IC-287 A, IC-329 A). 앞 달이 결산 확정이어야(첫 달은 예외, IC-272 A), 재계산 대기가 아니어야(CK, IC-271 A, IC-283 A), 같은 달 정산 월 마감 SCM_SETTLEMENT_MONTHLY_CLOSING이 결산 확정이어야(앱 검사 + 매일 검증, IC-528 A) 확정할 수 있다. 관리자가 화면에서 확정한다 (IC-270 A, IC-329 A).',
  FINALIZED_BY_ADMIN_USER_ID BIGINT NULL COMMENT '결산 확정 관리자 식별 번호 | Finalizing Administrator Identifier | 결산 확정한 관리자 (IC-265 A). 결산 확정이면 NOT NULL, 아니면 NULL (CK). 누가 언제 확정을 요청하는지는 정산 넘김. 관리자 SYS_ADMIN_USER.ADMIN_USER_ID FK (관리자 AD-1 A, IC-513 A).',
  CLOSING_REVISION_CNT INT NOT NULL DEFAULT 0 COMMENT '마감 수정 횟수 | Closing Revision Count | 이 달을 마감 수정한 횟수 (IC-252 A). 마감 수정을 승인할 때 CLOSING_REVISION_CNT + 1(상대값). 관리자 작업 로그(3년)가 지워진 뒤에도 10년 남는다. 미마감·가마감이면 0, 수정 입력 허용이면 1 이상, 0이면 수정 입력 허용 일시 NULL (CK). 확정본 버전은 두지 않는다(마감 상태에서 마감 수정 횟수 + 1과 같음).',
  CLOSING_REVISION_REASON_CN VARCHAR(334) NULL COMMENT '마감 수정 사유 | Closing Revision Reason | 상태가 수정 입력 허용이면 NOT NULL (CK). 재마감해도 마지막 마감 수정 사유를 남긴다. 이전 마감 수정 사유는 상태 이력(SYS_STATUS_HIST)으로 본다 (IC-256 A).',
  CLOSING_REVISION_REQUESTED_BY_ADMIN_USER_ID BIGINT NULL COMMENT '마감 수정 요청 관리자 식별 번호 | Closing Revision Requesting Administrator Identifier | 마감 수정을 요청한 관리자 (IC-251 A). 수정 입력 허용이면 NOT NULL이고 승인 관리자와 같을 수 없다 (자기 승인 금지 CK, 원장 실사 조정 IC-110 A와 같은 방식). 승인과 수정 입력 허용은 한 트랜잭션이라 요청 일시는 두지 않는다(관리자 작업 로그). 관리자 SYS_ADMIN_USER.ADMIN_USER_ID FK (관리자 AD-1 A, IC-513 A).',
  CLOSING_REVISION_APPROVED_BY_ADMIN_USER_ID BIGINT NULL COMMENT '마감 수정 승인 관리자 식별 번호 | Closing Revision Approving Administrator Identifier | 상태가 수정 입력 허용이면 NOT NULL (CK). 요청 관리자와 같을 수 없다 (IC-251 A). 관리자 SYS_ADMIN_USER.ADMIN_USER_ID FK (관리자 AD-1 A, IC-513 A).',
  REVISION_ALLOWED_AT DATETIME(6) NULL COMMENT '수정 입력 허용 일시 | Revision Allowed At | 마지막으로 수정 입력을 허용한 시각. 상태가 수정 입력 허용이면 NOT NULL이고 마감 일시보다 뒤, 재마감하면 마감 일시가 이 값보다 뒤 (CK, IC-252 A). 마감 수정 횟수가 0이면 NULL.',
  SNAPSHOT_RECALCULATED_AT DATETIME(6) NULL COMMENT '스냅샷 재계산 완료 일시 | Snapshot Recalculated At | 재마감한 뒤 그 달 이후 스냅샷 재계산이 끝난 시각 (IC-255 A). 마감 수정 횟수가 0이면 NULL (CK). 마감 상태이고 마감 수정 횟수 1 이상이며 이 값이 NULL이거나 마감 일시보다 앞이면 "재계산 대기"로 보고, 내부 대사 ①④는 그 달부터 건너뛰며 결산 확정도 할 수 없다 (IC-271 A). 재고 스냅샷을 아직 만들지 않는 동안에는 다시 계산할 스냅샷이 없으므로 재마감 트랜잭션이 이 값을 재마감 시각(= 마감 일시)으로 바로 채운다 (IC-271 재확인 A, IC-329 A). 두 컬럼에는 한 번 읽은 같은 시각을 넣는다(CURRENT_TIMESTAMP(6)을 두 문장에서 따로 부르면 결산 확정 CHECK에 막힘, IC-283 A). 스냅샷을 만든 뒤에는 재계산 배치가 스냅샷 반영과 이 값 기록을 한 트랜잭션에서 하고, 그 앞에서 시작 때 읽은 마감 수정 횟수·마감 일시가 그대로인지 확인해 다르면 반영하지 않는다.',
  CREATED_BY_TYPE_CD VARCHAR(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL COMMENT '생성 행위자 유형 코드 | Created By Actor Type Code | MEMBER, ADMIN, SYSTEM, BATCH, EXTERNAL, GUEST (선행 결정 8).',
  CREATED_BY VARCHAR(100) NOT NULL COMMENT '생성 행위자 식별 값 | Created By Actor Identifier | 유형에 따른 회원 ID, 관리자 ID, 업체 코드 등.',
  CREATED_AT DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '행 생성 일시 | Created At',
  UPDATED_BY_TYPE_CD VARCHAR(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NULL COMMENT '최종 수정 행위자 유형 코드 | Updated By Actor Type Code | 수정 전에는 NULL (규칙 1).',
  UPDATED_BY VARCHAR(100) NULL COMMENT '최종 수정 행위자 식별 값 | Updated By Actor Identifier | 수정 전에는 NULL (규칙 1).',
  UPDATED_AT DATETIME(6) NULL COMMENT '행 최종 수정 일시 | Updated At | 수정 전에는 NULL (규칙 1).',
  CONSTRAINT PK_INV_MONTHLY_CLOSING PRIMARY KEY (MONTHLY_CLOSING_ID),
  CONSTRAINT CK_INV_MONTHLY_CLOSING_CLOSING_YM CHECK (CLOSING_YM REGEXP '^[0-9]{4}(0[1-9]|1[0-2])$'),
  CONSTRAINT CK_INV_MONTHLY_CLOSING_MONTHLY_CLOSING_STATUS_CD CHECK (MONTHLY_CLOSING_STATUS_CD IN ('OPEN', 'PRE_CLOSED', 'CLOSED', 'REVISION_ALLOWED', 'FINALIZED')),
  CONSTRAINT CK_INV_MONTHLY_CLOSING_CLOSED_LEDGER_ROW_CNT CHECK (CLOSED_LEDGER_ROW_CNT >= 0),
  CONSTRAINT CK_INV_MONTHLY_CLOSING_OPEN_EXCEPTION_CNT CHECK (OPEN_EXCEPTION_CNT >= 0),
  CONSTRAINT CK_INV_MONTHLY_CLOSING_CLOSING_REVISION_CNT CHECK (CLOSING_REVISION_CNT >= 0),
  CONSTRAINT CK_INV_MONTHLY_CLOSING_CREATED_BY_TYPE_CD CHECK (CREATED_BY_TYPE_CD IN ('MEMBER', 'ADMIN', 'SYSTEM', 'BATCH', 'EXTERNAL', 'GUEST')),
  CONSTRAINT CK_INV_MONTHLY_CLOSING_UPDATED_BY_TYPE_CD CHECK (UPDATED_BY_TYPE_CD IN ('MEMBER', 'ADMIN', 'SYSTEM', 'BATCH', 'EXTERNAL', 'GUEST')),
  CONSTRAINT CK_INV_MONTHLY_CLOSING_CLOSED_VALUES CHECK ((CASE WHEN MONTHLY_CLOSING_STATUS_CD IN ('OPEN', 'PRE_CLOSED') THEN CLOSED_AT IS NULL AND FIRST_CLOSED_AT IS NULL AND CLOSED_BY_ADMIN_USER_ID IS NULL AND CLOSED_LEDGER_ROW_CNT IS NULL AND CLOSED_LEDGER_NET_QTY IS NULL AND REVISION_ALLOWED_AT IS NULL AND OPEN_EXCEPTION_CNT IS NULL AND CLOSING_NOTE_CN IS NULL AND CLOSING_REVISION_CNT = 0 ELSE CLOSED_AT IS NOT NULL AND FIRST_CLOSED_AT IS NOT NULL AND CLOSED_BY_ADMIN_USER_ID IS NOT NULL AND CLOSED_LEDGER_ROW_CNT IS NOT NULL AND CLOSED_LEDGER_NET_QTY IS NOT NULL AND FIRST_CLOSED_AT <= CLOSED_AT END) IS TRUE),
  CONSTRAINT CK_INV_MONTHLY_CLOSING_REVISION_ALLOWED CHECK ((CASE WHEN MONTHLY_CLOSING_STATUS_CD = 'REVISION_ALLOWED' THEN CLOSING_REVISION_CNT >= 1 AND REVISION_ALLOWED_AT > CLOSED_AT WHEN MONTHLY_CLOSING_STATUS_CD IN ('CLOSED', 'FINALIZED') THEN (REVISION_ALLOWED_AT IS NULL OR CLOSED_AT > REVISION_ALLOWED_AT) ELSE TRUE END) IS TRUE),
  CONSTRAINT CK_INV_MONTHLY_CLOSING_REVISION_VALUES CHECK ((CASE WHEN CLOSING_REVISION_CNT = 0 THEN REVISION_ALLOWED_AT IS NULL AND CLOSING_REVISION_REASON_CN IS NULL AND CLOSING_REVISION_REQUESTED_BY_ADMIN_USER_ID IS NULL AND CLOSING_REVISION_APPROVED_BY_ADMIN_USER_ID IS NULL AND SNAPSHOT_RECALCULATED_AT IS NULL ELSE REVISION_ALLOWED_AT IS NOT NULL AND CLOSING_REVISION_REASON_CN IS NOT NULL AND CLOSING_REVISION_REQUESTED_BY_ADMIN_USER_ID IS NOT NULL AND CLOSING_REVISION_APPROVED_BY_ADMIN_USER_ID IS NOT NULL AND CHAR_LENGTH(TRIM(CLOSING_REVISION_REASON_CN)) > 0 END) IS TRUE),
  CONSTRAINT CK_INV_MONTHLY_CLOSING_REVISION_APPROVER CHECK (CLOSING_REVISION_REQUESTED_BY_ADMIN_USER_ID IS NULL OR CLOSING_REVISION_APPROVED_BY_ADMIN_USER_ID IS NULL OR CLOSING_REVISION_REQUESTED_BY_ADMIN_USER_ID <> CLOSING_REVISION_APPROVED_BY_ADMIN_USER_ID),
  CONSTRAINT CK_INV_MONTHLY_CLOSING_CLOSING_NOTE CHECK ((OPEN_EXCEPTION_CNT IS NULL OR OPEN_EXCEPTION_CNT = 0 OR CHAR_LENGTH(TRIM(COALESCE(CLOSING_NOTE_CN, ''))) > 0)),
  CONSTRAINT CK_INV_MONTHLY_CLOSING_PRE_CLOSED CHECK (((PRE_CLOSED_AT IS NULL) = (PRE_CLOSED_BY_ADMIN_USER_ID IS NULL)) AND (MONTHLY_CLOSING_STATUS_CD <> 'PRE_CLOSED' OR PRE_CLOSED_AT IS NOT NULL) AND (MONTHLY_CLOSING_STATUS_CD <> 'OPEN' OR PRE_CLOSED_AT IS NULL)),
  CONSTRAINT CK_INV_MONTHLY_CLOSING_PRE_CLOSED_AT CHECK (PRE_CLOSED_AT < FIRST_CLOSED_AT),
  CONSTRAINT CK_INV_MONTHLY_CLOSING_FINALIZED CHECK ((MONTHLY_CLOSING_STATUS_CD = 'FINALIZED') = (FINALIZED_AT IS NOT NULL) AND (MONTHLY_CLOSING_STATUS_CD = 'FINALIZED') = (FINALIZED_BY_ADMIN_USER_ID IS NOT NULL) AND (FINALIZED_AT IS NULL OR FINALIZED_AT > CLOSED_AT)),
  CONSTRAINT CK_INV_MONTHLY_CLOSING_FINALIZED_RECALCULATED CHECK (MONTHLY_CLOSING_STATUS_CD <> 'FINALIZED' OR CLOSING_REVISION_CNT = 0 OR (SNAPSHOT_RECALCULATED_AT IS NOT NULL AND SNAPSHOT_RECALCULATED_AT >= CLOSED_AT)),
  UNIQUE KEY UK_INV_MONTHLY_CLOSING_CLOSING_YM (CLOSING_YM),
  KEY IX_INV_MONTHLY_CLOSING_PRE_CLOSED_BY_ADMIN_USER_ID (PRE_CLOSED_BY_ADMIN_USER_ID),
  KEY IX_INV_MONTHLY_CLOSING_CLOSED_BY_ADMIN_USER_ID (CLOSED_BY_ADMIN_USER_ID),
  KEY IX_INV_MONTHLY_CLOSING_FINALIZED_BY_ADMIN_USER_ID (FINALIZED_BY_ADMIN_USER_ID),
  KEY IX_INV_MONTHLY_CLOSING_REVISION_REQUESTED_BY_ADMIN_USER_ID (CLOSING_REVISION_REQUESTED_BY_ADMIN_USER_ID),
  KEY IX_INV_MONTHLY_CLOSING_REVISION_APPROVED_BY_ADMIN_USER_ID (CLOSING_REVISION_APPROVED_BY_ADMIN_USER_ID)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='재고 월 마감 | Inventory Monthly Closing | 한 달에 1행 (회사 단위, T-11 A). 판매 상품 수불 원장, 사은품 원장, 운영자재 원장 3개를 함께 막는다 (IC-47 B). 마감한 달에는 원장 업무 일자를 넣을 수 없고, 승인을 받아 마감 수정하면(수정 입력 허용) 넣을 수 있다 (8-2 C, IC-260 B). 수정 입력 허용 달을 재마감하면 그 달 이후 스냅샷(사은품·운영자재 월말 스냅샷 포함)을 다시 계산한다. 행은 매월 20일부터 말일까지 매일 배치가 다음 달 행이 없으면 미마감으로 만들고(IC-276 A), 행이 없는 달은 원장을 넣을 수 없다 (IC-250 A). 원장 입력과 상태 변경(가마감, 가마감 취소, 마감, 마감 수정, 결산 확정)의 경합은 행 잠금 규칙으로 막는다: 원장 입력은 그 달 행을 SELECT … FOR SHARE(두 달이면 연월 오름차순), 상태 변경은 모든 행을 연월 순서로 SELECT … FOR UPDATE (IC-249 A, IC-249 재확인 A의 테이블 잠금을 IC-407 A로 바꿈. MySQL에는 테이블 잠금 모드가 없다). 마감은 앞 달부터, 마감 수정은 가장 최근 마감 달만 한다 (IC-257 A). 늦은 처리를 거르는 가마감(IC-264 A, 거칠지는 선택, IC-267 A)과, 회계 결산이 끝나 되돌리지 않는 결산 확정(IC-265 A)이 있다. 상태가 바뀔 때마다 SYS_STATUS_HIST에 1행을 남긴다 (IC-256 A, 선행 6). 회계 마감과 맞추는 일은 정산 넘김 사항이다. 2차를 여는 날에는 1차 첫 원장의 달부터 다음 달까지 행을 모두 미마감으로 먼저 만들고, 그 뒤에 원장 저장이 마감을 확인하게 한다. 담당자가 앞 달부터 차례로 마감한다 (IC-555 A).';
-- [APP] 마감은 앞 달부터, 마감 수정은 가장 최근 마감 달만, 결산 확정은 앞 달이 결산 확정이어야 (IC-257 A, IC-272 A)
-- [APP] 원장은 그 달의 행이 있고 미마감·수정 입력 허용일 때만 넣는다. 가마감 달은 가마감 입력 가능 사유만. 행을 공유 잠금으로 읽은 뒤 판단 (IC-250 A, IC-259 B, IC-407 A)
-- [BATCH] 원장은 그 달의 행이 있고 미마감·수정 입력 허용일 때만 넣는다. 가마감 달은 가마감 입력 가능 사유만. 행을 공유 잠금으로 읽은 뒤 판단 (IC-250 A, IC-259 B, IC-407 A)

-- FK (자식과 부모가 이 파일에서 모두 갖춰진 것)
ALTER TABLE INV_STOCK_LEDGER ADD CONSTRAINT FK_INV_STOCK_LEDGER_STOCK_HOLD_ID FOREIGN KEY (STOCK_HOLD_ID) REFERENCES INV_STOCK_HOLD (STOCK_HOLD_ID);
ALTER TABLE INV_STOCK_LEDGER ADD CONSTRAINT FK_INV_STOCK_LEDGER_STOCK_HOLD_STOCK FOREIGN KEY (STOCK_HOLD_ID, STOCK_ID) REFERENCES INV_STOCK_HOLD (STOCK_HOLD_ID, STOCK_ID);
ALTER TABLE INV_STOCK_EXCEPTION ADD CONSTRAINT FK_INV_STOCK_EXCEPTION_STOCK_HOLD_ID FOREIGN KEY (STOCK_HOLD_ID) REFERENCES INV_STOCK_HOLD (STOCK_HOLD_ID);
ALTER TABLE INV_STOCK_HOLD ADD CONSTRAINT FK_INV_STOCK_HOLD_STOCK_ID FOREIGN KEY (STOCK_ID) REFERENCES INV_STOCK (STOCK_ID);
ALTER TABLE INV_STOCK_HOLD ADD CONSTRAINT FK_INV_STOCK_HOLD_OWNER_ADMIN_USER_ID FOREIGN KEY (OWNER_ADMIN_USER_ID) REFERENCES SYS_ADMIN_USER (ADMIN_USER_ID);
ALTER TABLE INV_STOCK_HOLD ADD CONSTRAINT FK_INV_STOCK_HOLD_LAST_REVIEWED_BY_ADMIN_USER_ID FOREIGN KEY (LAST_REVIEWED_BY_ADMIN_USER_ID) REFERENCES SYS_ADMIN_USER (ADMIN_USER_ID);
ALTER TABLE INV_SAFETY_STOCK_HIST ADD CONSTRAINT FK_INV_SAFETY_STOCK_HIST_STOCK_ID FOREIGN KEY (STOCK_ID) REFERENCES INV_STOCK (STOCK_ID);
ALTER TABLE INV_SAFETY_STOCK_HIST ADD CONSTRAINT FK_INV_SAFETY_STOCK_HIST_RELATED_INBOUND_PLAN_ID FOREIGN KEY (RELATED_INBOUND_PLAN_ID) REFERENCES INV_INBOUND_PLAN (INBOUND_PLAN_ID);
ALTER TABLE INV_MONTHLY_CLOSING ADD CONSTRAINT FK_INV_MONTHLY_CLOSING_CLOSED_BY_ADMIN_USER_ID FOREIGN KEY (CLOSED_BY_ADMIN_USER_ID) REFERENCES SYS_ADMIN_USER (ADMIN_USER_ID);
ALTER TABLE INV_MONTHLY_CLOSING ADD CONSTRAINT FK_INV_MONTHLY_CLOSING_PRE_CLOSED_BY_ADMIN_USER_ID FOREIGN KEY (PRE_CLOSED_BY_ADMIN_USER_ID) REFERENCES SYS_ADMIN_USER (ADMIN_USER_ID);
ALTER TABLE INV_MONTHLY_CLOSING ADD CONSTRAINT FK_INV_MONTHLY_CLOSING_FINALIZED_BY_ADMIN_USER_ID FOREIGN KEY (FINALIZED_BY_ADMIN_USER_ID) REFERENCES SYS_ADMIN_USER (ADMIN_USER_ID);
ALTER TABLE INV_MONTHLY_CLOSING ADD CONSTRAINT FK_INV_MONTHLY_CLOSING_CLOSING_REVISION_REQUESTED_BY_ADMI_7c8178 FOREIGN KEY (CLOSING_REVISION_REQUESTED_BY_ADMIN_USER_ID) REFERENCES SYS_ADMIN_USER (ADMIN_USER_ID);
ALTER TABLE INV_MONTHLY_CLOSING ADD CONSTRAINT FK_INV_MONTHLY_CLOSING_CLOSING_REVISION_APPROVED_BY_ADMIN_ae22ba FOREIGN KEY (CLOSING_REVISION_APPROVED_BY_ADMIN_USER_ID) REFERENCES SYS_ADMIN_USER (ADMIN_USER_ID);
