-- V156__scm_supply_transfer_inspection_decision.sql: 4차 테이블 0개, 앞 테이블 4개 고침
-- tools/pdfgen/ddl/gen_next.py가 단일 출처에서 만든다. 손으로 고치지 않는다.
-- 근거: IC-603 A, WC-439 A, WC-440 A (2026-12-25 11:54 승인)

SET NAMES utf8mb4;

ALTER TABLE INV_SUPPLY_LEDGER
  DROP CHECK CK_INV_SUPPLY_LEDGER_SUPPLY_LEDGER_REASON_CD,
  DROP CHECK CK_INV_SUPPLY_LEDGER_DIRECTION,
  MODIFY COLUMN LEDGER_KEY_VAL VARCHAR(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL COMMENT '원장 중복 방지 키 | Operating Supply Ledger Idempotency Key Value | 사유별 형식: PACK:{사용 일자}:{운영자재 현재고 ID}(하루 한 번, IC-529 A, 창고 WC-166 B), REPAIR:{클레임 상품 ID}:{운영자재 현재고 ID}(수선 클레임 상품마다 부자재 하나에 1행, 클레임 CL-29 A·CL-30 A, IC-511 A) 등. 기초 재고는 OPENING:{운영자재 현재고 ID}로 현재고 행마다 1회다 (IC-497 A). 업무 일자와 상관없이 한 번만이다 (IC-401 A). 창고 이동은 TRANSFER_OUT:{이동 번호}(이동마다 한 번), TRANSFER_IN:{이동 번호}:{요청 키}(같은 요청을 두 번 보내도 한 번) (IC-603 A).',
  ADD COLUMN STOCK_TRANSFER_NO VARCHAR(13) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NULL COMMENT '재고 이동 번호 | Stock Transfer Number | ST + 연월일 6자리 + - + 순번 4자리. 이동 하나의 보냄, 받음, 분실 정리, 파손 폐기, 정정이 모두 같은 번호를 갖는다 (IC-603 A).' AFTER REASON_NOTE_CN,
  ADD COLUMN COUNTERPART_SUPPLY_STOCK_ID BIGINT NULL COMMENT '상대 창고의 운영자재 현재고 식별 번호 | Counterpart Supply Stock Identifier | 보낸 줄이면 받을 창고, 받은 줄이면 보낸 창고. 같은 품목의 다른 창고인지는 앱 검사 (IC-603 A).' AFTER STOCK_TRANSFER_NO,
  ADD CONSTRAINT CK_INV_SUPPLY_LEDGER_SUPPLY_LEDGER_REASON_CD CHECK (SUPPLY_LEDGER_REASON_CD IN ('PURCHASE_INBOUND', 'PACKAGING_USE', 'REPAIR_MATERIAL_USE', 'DISPOSAL', 'STOCKTAKE_ADJUSTMENT', 'OPENING_STOCK', 'VENDOR_RETURN', 'BULK_SALE', 'TRANSFER_OUT', 'TRANSFER_IN')),
  ADD CONSTRAINT CK_INV_SUPPLY_LEDGER_DIRECTION CHECK (SUPPLY_LEDGER_REASON_CD = 'STOCKTAKE_ADJUSTMENT' OR (SUPPLY_LEDGER_REASON_CD IN ('PURCHASE_INBOUND', 'OPENING_STOCK', 'TRANSFER_IN') AND (CASE WHEN REVERSED_SUPPLY_LEDGER_ID IS NULL THEN NORMAL_DELTA_QTY ELSE -NORMAL_DELTA_QTY END) > 0) OR (SUPPLY_LEDGER_REASON_CD NOT IN ('PURCHASE_INBOUND', 'OPENING_STOCK', 'TRANSFER_IN') AND (CASE WHEN REVERSED_SUPPLY_LEDGER_ID IS NULL THEN NORMAL_DELTA_QTY ELSE -NORMAL_DELTA_QTY END) < 0)),
  ADD CONSTRAINT CK_INV_SUPPLY_LEDGER_TRANSFER_COUNTERPART CHECK ((SUPPLY_LEDGER_REASON_CD IN ('TRANSFER_OUT', 'TRANSFER_IN')) = (COUNTERPART_SUPPLY_STOCK_ID IS NOT NULL) AND (COUNTERPART_SUPPLY_STOCK_ID IS NULL OR COUNTERPART_SUPPLY_STOCK_ID <> SUPPLY_STOCK_ID)),
  ADD CONSTRAINT CK_INV_SUPPLY_LEDGER_TRANSFER_NO_REASON CHECK ((SUPPLY_LEDGER_REASON_CD NOT IN ('TRANSFER_OUT', 'TRANSFER_IN') OR STOCK_TRANSFER_NO IS NOT NULL) AND (STOCK_TRANSFER_NO IS NULL OR SUPPLY_LEDGER_REASON_CD IN ('TRANSFER_OUT', 'TRANSFER_IN', 'STOCKTAKE_ADJUSTMENT', 'DISPOSAL'))),
  ADD CONSTRAINT CK_INV_SUPPLY_LEDGER_STOCK_TRANSFER_NO CHECK (STOCK_TRANSFER_NO IS NULL OR STOCK_TRANSFER_NO REGEXP '^ST[0-9]{6}-[0-9]{4}$'),
  ADD KEY IX_INV_SUPPLY_LEDGER_STOCK_TRANSFER_NO (STOCK_TRANSFER_NO),
  ADD KEY IX_INV_SUPPLY_LEDGER_COUNTERPART_SUPPLY_STOCK_ID (COUNTERPART_SUPPLY_STOCK_ID);

ALTER TABLE INV_SUPPLY_MONTHLY_SNAPSHOT
  DROP CHECK CK_INV_SUPPLY_MONTHLY_SNAPSHOT_MONTH_BALANCE,
  ADD COLUMN MONTH_TRANSFER_NET_QTY INT NOT NULL DEFAULT 0 COMMENT '월 창고 이동 순증감 수량 | Month Warehouse Transfer Net Quantity | 받은 수 − 보낸 수. 모든 창고를 더한 값이 0이 아니면 그만큼 이동 중이다 (IC-603 A). 앞 달의 잘못을 이번 달에 되돌리면 음수가 될 수 있다 (IC-601 A, IC-550 A와 같은 규칙).' AFTER MONTH_BULK_SALE_QTY,
  ADD CONSTRAINT CK_INV_SUPPLY_MONTHLY_SNAPSHOT_MONTH_BALANCE CHECK (NORMAL_QTY = OPENING_NORMAL_QTY + MONTH_INITIAL_STOCK_QTY + MONTH_PURCHASE_QTY - MONTH_PACKAGING_USE_QTY - MONTH_REPAIR_USE_QTY - MONTH_SCRAP_QTY - MONTH_VENDOR_RETURN_QTY - MONTH_BULK_SALE_QTY + MONTH_ADJUST_NORMAL_QTY + MONTH_TRANSFER_NET_QTY);

ALTER TABLE SCM_DELIVERY_RECEIPT
  ADD COLUMN INSPECTION_DECISION_JSON JSON NULL COMMENT '검수 대금 판단 기록 JSON | Inspection Payment Decision JSON | 불량의 지급 보류·승인, 합격 간주와 그 예외, 통지를 판단마다 하나씩 뒤에만 더하는 배열. 앞 판단을 고치거나 지우지 않는다. 항목마다 순번, 종류(DEFECT_PAYMENT 불량 대금, DEEMED_PASSED 합격 간주, NOTICE 통지, REVERSAL 앞 판단을 바꿈), 대상 수량, 귀책(반품 귀책 코드), 지급 판단(PAY, HOLD), 까닭, 증빙 파일 경로와 지문, 담당자, 승인자(담당자와 다름), 판단 일시, 바꾼 앞 순번. 자유 글만으로는 저장할 수 없다. 서버가 행을 잠그고 모양, 앞 항목이 그대로인지, 살아 있는 판단의 수량 합이 받은 수량을 넘지 않는지 본다. 합격 간주는 합격 수량에 더하지 않아 판매 재고가 되지 않는다 (WC-440 A).' AFTER INSPECTION_NOTICE_FILE_URL,
  ADD CONSTRAINT CK_SCM_DELIVERY_RECEIPT_INSPECTION_DECISION CHECK (INSPECTION_DECISION_JSON IS NULL OR JSON_LENGTH(INSPECTION_DECISION_JSON) >= 1);

ALTER TABLE SCM_SUPPLIER_PAYMENT
  MODIFY COLUMN TRANSFER_ATTEMPT_JSON JSON NULL COMMENT '끝난 송금 시도 기록 | Finished Transfer Attempts | 실패하거나 은행이 돌려보낸 시도마다 하나: 이체 번호, 시작·끝 일시, 시작한 사람, 결과, 까닭, 확인한 사람. 다시 보낼 번호를 받을 때 앞 번호가 여기 남는다. 지우거나 고치지 않고 뒤에만 더한다 (WC-436의 2026-12-25 조건). 성공한 시도도 적는다. 시도마다 이체 번호, 결과, 증거 파일 경로와 지문, 시각, 적은 사람. 성공을 적은 뒤 은행이 돌려보내면 같은 번호에 반송을 이어 적는다. 다음 번호는 기록 수가 아니라 서로 다른 이체 번호의 수로 정한다. 키: transferReferenceNo, startedAt, startedByAdminUserId, endedAt, result(PAID, FAILED, RETURNED), confirmedByAdminUserId, reason(실패와 반송만), evidenceFilePath와 evidenceSha256(PAID만). 화면 응답에는 파일 경로를 주지 않는다.',
  COMMENT='협력사 지급 건 | Supplier Payment | 협력사에 보내는 돈 1건 = 1행: 선급·잔금·월 정산·지연 이자 (WC-241 A, WC-242 A, WC-263 A). 법정 지급 기한은 하도급 적용 협력사만이고 기산은 수령일 또는 약정 세금계산서 발행일이다 (하도급법 13조 1항). 재무 담당이 지급을 요청하고 다른 사람인 재무 승인자가 승인한다 (WC-268 A). 송금은 기업 뱅킹에서 하고(시스템 밖), 완료는 정산 계좌 거래 대사가 "생산 협력사 대금"으로 확인한다 (WC-244 A, 정산 WC-39 A). 증빙(세금계산서·인보이스)은 이 행에 둔다 (WC-245 A). 예: 한빛어패럴 10월 월 정산 9,120,000원, 기산 10-31, 법정 기한 12-30, 약정 지급일 11-30. 국내 원화부터 연다. 상태는 작성 → 협력사 확인 → 지급 요청 → 승인 → 송금 중 → 지급 완료(사람이 확인) → 은행 대사 완료다. 결과를 모르면 결과 불명으로 두고 다시 보내지 않는다. 은행에서 나가지 않았거나 돌아온 것을 확인하면 실패로 바꾸고, 협력사 확인으로 돌아가 요청과 승인을 다시 받는다. 사람이 확인한 완료는 저절로 은행 대사 완료가 되지 않는다 (WC-436 조건부 A, 2026-12-25). 받을 계좌는 승인된 협력사 지급 계좌의 ID로 적고, 승인할 때와 송금을 시작할 때 그 계좌가 아직 승인 상태인지 다시 본다 (WC-428 C). 지급에 담을 수 있는 매입 행: 국내와 입고 기준은 검수를 마친 수량만, 계약의 지급 조건이 선적 기준이거나 선급·잔금이면 출항해 확정한 행(키 CONFIRM:SHIPMENT:)도 담는다. 선급금은 유형 PREPAYMENT이고 매입 행을 담지 않는다. 선적 기준 대금은 BALANCE나 MONTHLY이고 매입 행을 담으므로 둘이 섞이지 않는다. 한 매입 행은 한 지급에만 담긴다. 출항 뒤 나온 불량은 업체 반품의 차감 행으로만 빼고, 근거 행 없이 금액을 줄일 수 없다. 계약 조건과 선적 증빙(선하증권 번호)이 없으면 서버가 막는다 (WC-439 A).';

-- FK (자식과 부모가 이 파일에서 모두 갖춰진 것)
ALTER TABLE INV_SUPPLY_LEDGER ADD CONSTRAINT FK_INV_SUPPLY_LEDGER_COUNTERPART_SUPPLY_STOCK_ID FOREIGN KEY (COUNTERPART_SUPPLY_STOCK_ID) REFERENCES INV_SUPPLY_STOCK (SUPPLY_STOCK_ID);
