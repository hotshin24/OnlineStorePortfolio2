-- V156__scm_supply_transfer_inspection_decision.sql: 4차 테이블 0개, 앞 테이블 8개 고침
-- tools/pdfgen/ddl/gen_next.py가 단일 출처에서 만든다. 손으로 고치지 않는다.
-- 근거: IC-603 A, WC-439 A, WC-440 A (2026-12-25 11:54 승인), WC-446 A (12:08), WC-452 A (12:34), WC-402 A, WC-405 A (11:20)

SET NAMES utf8mb4;

ALTER TABLE INV_SUPPLY_LEDGER
  DROP CHECK CK_INV_SUPPLY_LEDGER_SUPPLY_LEDGER_REASON_CD,
  DROP CHECK CK_INV_SUPPLY_LEDGER_DIRECTION,
  MODIFY COLUMN LEDGER_KEY_VAL VARCHAR(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL COMMENT '원장 중복 방지 키 | Operating Supply Ledger Idempotency Key Value | 사유별 형식: PACK:{사용 일자}:{운영자재 현재고 ID}(하루 한 번, IC-529 A, 창고 WC-166 B), REPAIR:{클레임 상품 ID}:{운영자재 현재고 ID}(수선 클레임 상품마다 부자재 하나에 1행, 클레임 CL-29 A·CL-30 A, IC-511 A) 등. 기초 재고는 OPENING:{운영자재 현재고 ID}로 현재고 행마다 1회다 (IC-497 A). 업무 일자와 상관없이 한 번만이다 (IC-401 A). 창고 이동은 TRANSFER_OUT:{이동 번호}(이동마다 한 번), TRANSFER_IN:{이동 번호}:{요청 키}(같은 요청을 두 번 보내도 한 번) (IC-603 A).',
  ADD COLUMN STOCK_TRANSFER_NO VARCHAR(13) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NULL COMMENT '재고 이동 번호 | Stock Transfer Number | TF + 연월일 6자리 + - + 순번 4자리. 이동 하나의 보냄, 받음, 분실 정리, 파손 폐기, 정정이 모두 같은 번호를 갖는다 (IC-603 A).' AFTER REASON_NOTE_CN,
  ADD COLUMN COUNTERPART_SUPPLY_STOCK_ID BIGINT NULL COMMENT '상대 창고의 운영자재 현재고 식별 번호 | Counterpart Supply Stock Identifier | 보낸 줄이면 받을 창고, 받은 줄이면 보낸 창고. 같은 품목의 다른 창고인지는 앱 검사 (IC-603 A).' AFTER STOCK_TRANSFER_NO,
  ADD CONSTRAINT CK_INV_SUPPLY_LEDGER_SUPPLY_LEDGER_REASON_CD CHECK (SUPPLY_LEDGER_REASON_CD IN ('PURCHASE_INBOUND', 'PACKAGING_USE', 'REPAIR_MATERIAL_USE', 'DISPOSAL', 'STOCKTAKE_ADJUSTMENT', 'OPENING_STOCK', 'VENDOR_RETURN', 'BULK_SALE', 'TRANSFER_OUT', 'TRANSFER_IN')),
  ADD CONSTRAINT CK_INV_SUPPLY_LEDGER_DIRECTION CHECK (SUPPLY_LEDGER_REASON_CD = 'STOCKTAKE_ADJUSTMENT' OR (SUPPLY_LEDGER_REASON_CD IN ('PURCHASE_INBOUND', 'OPENING_STOCK', 'TRANSFER_IN') AND (CASE WHEN REVERSED_SUPPLY_LEDGER_ID IS NULL THEN NORMAL_DELTA_QTY ELSE -NORMAL_DELTA_QTY END) > 0) OR (SUPPLY_LEDGER_REASON_CD NOT IN ('PURCHASE_INBOUND', 'OPENING_STOCK', 'TRANSFER_IN') AND (CASE WHEN REVERSED_SUPPLY_LEDGER_ID IS NULL THEN NORMAL_DELTA_QTY ELSE -NORMAL_DELTA_QTY END) < 0)),
  ADD CONSTRAINT CK_INV_SUPPLY_LEDGER_TRANSFER_COUNTERPART CHECK ((SUPPLY_LEDGER_REASON_CD IN ('TRANSFER_OUT', 'TRANSFER_IN')) = (COUNTERPART_SUPPLY_STOCK_ID IS NOT NULL) AND (COUNTERPART_SUPPLY_STOCK_ID IS NULL OR COUNTERPART_SUPPLY_STOCK_ID <> SUPPLY_STOCK_ID)),
  ADD CONSTRAINT CK_INV_SUPPLY_LEDGER_TRANSFER_NO_REASON CHECK ((SUPPLY_LEDGER_REASON_CD NOT IN ('TRANSFER_OUT', 'TRANSFER_IN') OR STOCK_TRANSFER_NO IS NOT NULL) AND (STOCK_TRANSFER_NO IS NULL OR SUPPLY_LEDGER_REASON_CD IN ('TRANSFER_OUT', 'TRANSFER_IN', 'STOCKTAKE_ADJUSTMENT', 'DISPOSAL'))),
  ADD CONSTRAINT CK_INV_SUPPLY_LEDGER_STOCK_TRANSFER_NO CHECK (STOCK_TRANSFER_NO IS NULL OR STOCK_TRANSFER_NO REGEXP '^TF[0-9]{6}-[0-9]{4}$'),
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
  DROP CHECK CK_SCM_SUPPLIER_PAYMENT_SUPPLIER_PAYMENT_TYPE_CD,
  DROP CHECK CK_SCM_SUPPLIER_PAYMENT_PAYMENT_FOREIGN_AMT,
  DROP CHECK CK_SCM_SUPPLIER_PAYMENT_SUBCONTRACT_DUE,
  DROP CHECK CK_SCM_SUPPLIER_PAYMENT_TRANSFER_STARTED,
  DROP CHECK CK_SCM_SUPPLIER_PAYMENT_BANK_ACCOUNT,
  DROP CHECK CK_SCM_SUPPLIER_PAYMENT_PAID_TRANSFER_RECORD,
  MODIFY COLUMN PAYMENT_FOREIGN_AMT DECIMAL(18,4) NOT NULL DEFAULT 0 COMMENT '지급 금액 (거래 통화) | Payment Amount | 근거 원장 행 합계 (앱 검사). 지연 이자는 계산 금액. 서로 지움만 0이다 (WC-446 A).',
  MODIFY COLUMN TRANSFER_ATTEMPT_JSON JSON NULL COMMENT '끝난 송금 시도 기록 | Finished Transfer Attempts | 실패하거나 은행이 돌려보낸 시도마다 하나: 이체 번호, 시작·끝 일시, 시작한 사람, 결과, 까닭, 확인한 사람. 다시 보낼 번호를 받을 때 앞 번호가 여기 남는다. 지우거나 고치지 않고 뒤에만 더한다 (WC-436의 2026-12-25 조건). 성공한 시도도 적는다. 시도마다 이체 번호, 결과, 증거 파일 경로와 지문, 시각, 적은 사람. 성공을 적은 뒤 은행이 돌려보내면 같은 번호에 반송을 이어 적는다. 다음 번호는 기록 수가 아니라 서로 다른 이체 번호의 수로 정한다. 키: transferReferenceNo, startedAt, startedByAdminUserId, endedAt, result(PAID, FAILED, RETURNED), confirmedByAdminUserId, reason(실패와 반송만), evidenceFilePath와 evidenceSha256(PAID만). 화면 응답에는 파일 경로를 주지 않는다.',
  MODIFY COLUMN VAT_AMT DECIMAL(15,0) NULL COMMENT '세액 | VAT Amount | 서로 지움이면 협력사가 돌려준 세액 (WC-446 A).',
  ADD CONSTRAINT CK_SCM_SUPPLIER_PAYMENT_SUPPLIER_PAYMENT_TYPE_CD CHECK (SUPPLIER_PAYMENT_TYPE_CD IN ('PREPAYMENT', 'BALANCE', 'MONTHLY', 'LATE_INTEREST', 'NETTING')),
  ADD CONSTRAINT CK_SCM_SUPPLIER_PAYMENT_PAYMENT_FOREIGN_AMT CHECK (PAYMENT_FOREIGN_AMT >= 0),
  ADD CONSTRAINT CK_SCM_SUPPLIER_PAYMENT_SUBCONTRACT_DUE CHECK (SUBCONTRACT_ACT_APPLIED_YN = 'N' OR SUPPLIER_PAYMENT_TYPE_CD IN ('PREPAYMENT', 'LATE_INTEREST', 'NETTING') OR (DUE_BASE_TYPE_CD IS NOT NULL AND DUE_BASE_DT IS NOT NULL AND LEGAL_DUE_DT IS NOT NULL)),
  ADD CONSTRAINT CK_SCM_SUPPLIER_PAYMENT_TRANSFER_STARTED CHECK ((SUPPLIER_PAYMENT_TYPE_CD <> 'NETTING' AND SUPPLIER_PAYMENT_STATUS_CD IN ('SENDING', 'RESULT_UNKNOWN', 'FAILED', 'PAID', 'RECONCILED')) = (TRANSFER_REFERENCE_NO IS NOT NULL)),
  ADD CONSTRAINT CK_SCM_SUPPLIER_PAYMENT_BANK_ACCOUNT CHECK (SUPPLIER_PAYMENT_TYPE_CD = 'NETTING' OR SUPPLIER_PAYMENT_STATUS_CD IN ('DRAFT', 'SUPPLIER_CONFIRMED', 'CANCELED') OR SUPPLIER_BANK_ACCOUNT_ID IS NOT NULL),
  ADD CONSTRAINT CK_SCM_SUPPLIER_PAYMENT_PAID_TRANSFER_RECORD CHECK (SUPPLIER_PAYMENT_TYPE_CD = 'NETTING' OR SUPPLIER_PAYMENT_STATUS_CD NOT IN ('PAID', 'RECONCILED') OR (TRANSFER_ATTEMPT_JSON IS NOT NULL AND JSON_LENGTH(TRANSFER_ATTEMPT_JSON) >= 1)),
  ADD CONSTRAINT CK_SCM_SUPPLIER_PAYMENT_NETTING CHECK ((SUPPLIER_PAYMENT_TYPE_CD = 'NETTING') = (PAYMENT_FOREIGN_AMT = 0) AND (SUPPLIER_PAYMENT_TYPE_CD <> 'NETTING' OR (LEDGER_TOTAL_KRW_AMT = 0 AND SUPPLIER_PAYMENT_STATUS_CD NOT IN ('SENDING', 'RESULT_UNKNOWN', 'FAILED', 'RECONCILED') AND TRANSFER_REFERENCE_NO IS NULL AND TRANSFER_ATTEMPT_JSON IS NULL AND SUPPLIER_BANK_ACCOUNT_ID IS NULL))),
  COMMENT='협력사 지급 건 | Supplier Payment | 협력사에 보내는 돈 1건 = 1행: 선급·잔금·월 정산·지연 이자 (WC-241 A, WC-242 A, WC-263 A). 법정 지급 기한은 하도급 적용 협력사만이고 기산은 수령일 또는 약정 세금계산서 발행일이다 (하도급법 13조 1항). 재무 담당이 지급을 요청하고 다른 사람인 재무 승인자가 승인한다 (WC-268 A). 송금은 기업 뱅킹에서 하고(시스템 밖), 완료는 정산 계좌 거래 대사가 "생산 협력사 대금"으로 확인한다 (WC-244 A, 정산 WC-39 A). 증빙(세금계산서·인보이스)은 이 행에 둔다 (WC-245 A). 예: 한빛어패럴 10월 월 정산 9,120,000원, 기산 10-31, 법정 기한 12-30, 약정 지급일 11-30. 국내 원화부터 연다. 상태는 작성 → 협력사 확인 → 지급 요청 → 승인 → 송금 중 → 지급 완료(사람이 확인) → 은행 대사 완료다. 결과를 모르면 결과 불명으로 두고 다시 보내지 않는다. 은행에서 나가지 않았거나 돌아온 것을 확인하면 실패로 바꾸고, 협력사 확인으로 돌아가 요청과 승인을 다시 받는다. 사람이 확인한 완료는 저절로 은행 대사 완료가 되지 않는다 (WC-436 조건부 A, 2026-12-25). 받을 계좌는 승인된 협력사 지급 계좌의 ID로 적고, 승인할 때와 송금을 시작할 때 그 계좌가 아직 승인 상태인지 다시 본다 (WC-428 C). 지급에 담을 수 있는 매입 행: 국내와 입고 기준은 검수를 마친 수량만, 계약의 지급 조건이 선적 기준이거나 선급·잔금이면 출항해 확정한 행(키 CONFIRM:SHIPMENT:)도 담는다. 선급금은 유형 PREPAYMENT이고 매입 행을 담지 않는다. 선적 기준 대금은 BALANCE나 MONTHLY이고 매입 행을 담으므로 둘이 섞이지 않는다. 한 매입 행은 한 지급에만 담긴다. 출항 뒤 나온 불량은 업체 반품의 차감 행으로만 빼고, 근거 행 없이 금액을 줄일 수 없다. 계약 조건과 선적 증빙(선하증권 번호)이 없으면 서버가 막는다 (WC-439 A). 서로 지움(WC-446 A): 매입 행의 합이 0원일 때만 만들고, 요청자와 다른 관리자가 승인하면 같은 트랜잭션에서 완료한다. 송금 상태, 이체 번호, 계좌를 쓰지 않아 돈을 보내는 화면에 나오지 않는다.';

ALTER TABLE SCM_PURCHASE_LEDGER
  DROP CHECK CK_SCM_PURCHASE_LEDGER_PURCHASE_LEDGER_EVENT_CD,
  DROP CHECK CK_SCM_PURCHASE_LEDGER_KRW_ROUNDING,
  MODIFY COLUMN LEDGER_KEY_VAL VARCHAR(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL COMMENT '원장 중복 방지 키 | Ledger Idempotency Key | 형식: CONFIRM:{RECEIPT 또는 SHIPMENT 또는 MATERIAL}:{대상 ID}, 부분 지급으로 나눈 행은 끝에 :{뒤집은 원장 ID}:{1 또는 2}, DEDUCT:{RETURN 또는 DELAY 또는 CHANGE}:{근거 ID}:{순번}(깎을 금액을 바꿔 다시 넣으면 순번이 오른다), OFFSET:{선급 지급 건 ID}:{발주 라인 ID}, PREPAYMENT_REFUND:…, CORRECTION:{원래 원장 ID}. 서버와 같은 글이다 (2026-12-25). 협력사 반환은 SUPPLIER_REFUND:{받은 회사 계좌}:{은행 거래번호}라 같은 입금을 두 번 적지 못한다 (WC-446 A).',
  ADD COLUMN BANK_EVIDENCE_JSON JSON NULL COMMENT '은행 입금 증빙 | Bank Evidence JSON | 협력사 반환과 선급 반환에 필수. 키: fileRef(비공개 저장소의 파일 번호, 공개 주소 아님), sha256(파일 지문), receivedAmt(실제 입금액, 부가세 포함), receivedAt(입금 시각), companyAccountCd(받은 회사 계좌 코드), counterpartLast4(보낸 계좌의 뒤 네 자리만). 원장 행처럼 고치지 않는다. 파일이 틀렸으면 행을 뒤집고 새로 넣는다. 파일은 받을 때 종류, 크기, 지문을 확인하고, 재무 권한이 있는 관리자만 열며, 열 때마다 지문을 다시 비교하고 관리자 작업 로그에 남긴다 (WC-452 A).' AFTER ORIGINAL_PURCHASE_LEDGER_ID,
  ADD CONSTRAINT CK_SCM_PURCHASE_LEDGER_PURCHASE_LEDGER_EVENT_CD CHECK (PURCHASE_LEDGER_EVENT_CD IN ('CONFIRM', 'DEDUCTION', 'PREPAYMENT_OFFSET', 'CORRECTION', 'PREPAYMENT_REFUND', 'SUPPLIER_REFUND')),
  ADD CONSTRAINT CK_SCM_PURCHASE_LEDGER_KRW_ROUNDING CHECK (EXCHANGE_RATE_VAL IS NULL OR PURCHASE_LEDGER_EVENT_CD IN ('PREPAYMENT_REFUND', 'SUPPLIER_REFUND', 'CORRECTION') OR ABS(KRW_AMT - FOREIGN_AMT * EXCHANGE_RATE_VAL) <= 1),
  ADD CONSTRAINT CK_SCM_PURCHASE_LEDGER_SUPPLIER_REFUND CHECK (PURCHASE_LEDGER_EVENT_CD <> 'SUPPLIER_REFUND' OR (FOREIGN_AMT > 0 AND LEDGER_QTY = 0 AND RECEIPT_LINE_ID IS NULL AND CARGO_SHIPMENT_ITEM_ID IS NULL AND MATERIAL_LEDGER_ID IS NULL)),
  ADD CONSTRAINT CK_SCM_PURCHASE_LEDGER_BANK_EVIDENCE CHECK ((PURCHASE_LEDGER_EVENT_CD IN ('SUPPLIER_REFUND', 'PREPAYMENT_REFUND')) = (BANK_EVIDENCE_JSON IS NOT NULL) AND (BANK_EVIDENCE_JSON IS NULL OR (JSON_EXTRACT(BANK_EVIDENCE_JSON, '$.fileRef') IS NOT NULL AND JSON_EXTRACT(BANK_EVIDENCE_JSON, '$.sha256') IS NOT NULL AND JSON_EXTRACT(BANK_EVIDENCE_JSON, '$.receivedAmt') IS NOT NULL AND JSON_EXTRACT(BANK_EVIDENCE_JSON, '$.receivedAt') IS NOT NULL AND JSON_EXTRACT(BANK_EVIDENCE_JSON, '$.companyAccountCd') IS NOT NULL))),
  COMMENT='매입 확정 원장 | Purchase Ledger | 협력사에 갚을 돈의 증감 1건 = 1행: 매입 확정, 차감, 선급 상계, 정정(반대 행) (WC-240 A, WC-242 A, WC-243 A). 확정 시점은 인도 조건으로 정한다(FOB·CIF = 출항, DDP·국내 = 입고). 지급 건이 정해지면 그 FK를 채운다 (WC-241 A). 차감 행은 근거(업체 반품, 납기 확인, 발주 변경) 하나와 협력사 합의, 하도급 적용이면 위탁 때 적은 감액 조건 키와 감액 서면(사전 발급)이 필수다 (하도급법 11조, WC-262 A). 예: 사이공가먼트 10-08 출항 확정 USD 3,720, 선급 상계 −USD 1,116 → 잔금 USD 2,604. 정정은 원래 행의 금액과 수량을 그대로 뒤집은 행이고, 바른 값은 새 확정·차감 행으로 다시 넣는다. 원래 행이 지급 건에 담기지 않았을 때는 둘을 같은 지급에 담고, 이미 지급했으면 다음 지급에 담는다. 지급 건 번호는 비어 있을 때만 채우는 조건부 UPDATE라 한 행이 두 지급에 들어가지 않는다 (WC-407 A, WC-436 조건부 A). 선급 반환 키는 PREPAYMENT_REFUND:{선급 지급 건 ID}:{회사 계좌}:{입금 은행 거래번호}라 같은 입금을 두 번 넣지 못한다. 여러 번에 나눠 돌려받으면 행이 여러 개다. 원화 금액은 실제 들어온 원화이고, 보낼 때의 환율과의 차이는 정산 손실·조정 원장의 환차손익이다. 선급 잔액 = 보낸 선급 − 상계 − 반환이고 0보다 작아질 수 없다(선급 지급 건을 잠그고 앱 검사 + 매일 검증, WC-429 수정 A). 국내 매입은 입고 줄마다 받은 수량 전체를 확정하고, 일부만 검수해 먼저 지급하면 그 행을 뒤집고 검수한 수량과 남은 수량 두 행으로 나눈다(키 끝 :{뒤집은 원장 ID}:1, :2). 발생 일시와 환율은 원래 행 그대로다. 뒤집히지 않은 확정 행의 수량 합 = 받은 수량은 매일 검증이 본다 (2026-12-25 해석2 B). 원 미만은 음수도 0 쪽으로 버린다 (WC-434 A). 협력사 반환(WC-446 A): 은행 입금 증빙이 있을 때만 넣고, 원래 지급 건과 차감 행은 고치지 않는다. 나눠 돌려주면 입금마다 한 행이다. 협력사 행을 잠그고 "반환 합 ≤ 닫지 않은 음수의 합"을 확인한다. 금액은 부가세를 뺀 값이고, 돌려받은 세액은 이 행들을 닫는 서로 지움 지급 건의 세액 칸에 수정세금계산서 번호와 함께 적는다. 은행에 들어온 돈 = 반환 금액 + 세액은 정산 대사가 본다 [확인 필요: 세무].';

ALTER TABLE SCM_RECEIPT
  ADD UNIQUE KEY UK_SCM_RECEIPT_PICKUP_WAYBILL_ACTIVE ((CASE WHEN ORIGINAL_RECEIPT_ID IS NULL AND WORK_STATUS_CD <> 'CANCELED' THEN PICKUP_WAYBILL_ID END)),
  ADD UNIQUE KEY UK_SCM_RECEIPT_RETURNED_WAYBILL_ACTIVE ((CASE WHEN ORIGINAL_RECEIPT_ID IS NULL AND WORK_STATUS_CD <> 'CANCELED' THEN RETURNED_SHIPMENT_WAYBILL_ID END));

ALTER TABLE SCM_DISPOSAL_WORK
  DROP KEY IX_SCM_DISPOSAL_WORK_ORIGINAL_DISPOSAL_WORK_ID,
  ADD UNIQUE KEY UK_SCM_DISPOSAL_WORK_ORIGINAL_DISPOSAL_WORK_ID (ORIGINAL_DISPOSAL_WORK_ID);

ALTER TABLE SCM_RECEIPT_COST
  MODIFY COLUMN LANDED_COST_JSON JSON NULL COMMENT '부대비 유형별 배분액 | Landed Cost Allocation by Type | 유형별 원화 금액과 근거 청구 ID (WC-237 A). 예: {"SEA_FREIGHT":{"금액":138000,"청구":[51]}}.',
  COMMENT='입고 원가 (확정 매입 단가) | Receipt Cost | 재고 입고 예정(판매 상품·사은품·운영자재) 1건 또는 자재 원장 입고 행 1건에 1행: 상품 대가(외화·환율·원화) + 임가공 사급 자재 사용 원가 + 부대비 배분 = 확정 원화 단가 (WC-236 A, WC-239 A). 정산 품목 월 원가(월 총평균)가 재고 입고 원장 → 입고 예정 → 이 행으로 단가를 읽는다 (재고 6-5 A, 정산 WC-45 A·WC-60 A). 청구가 오지 않은 부대비가 있으면 임시로 두고 확정하지 않는다. 표준 비율은 시뮬레이션 전용이라 여기에 쓰지 않는다(기준값-4차 A, WC-238 A 변경). 임시인 채로 달을 닫는 방법은 WC-454로 여쭙는다. 마감 뒤에 온 청구는 정산 조정 원장으로 넘긴다. 예: 코트 2차 60장 — 상품 대가 USD 62 × 1,380.00 = 85,560원, 운임 2,300원, 관세 11,100원 → 98,960원. 입고를 완료할 때 임시로 만들고, 그 입고 줄의 검수를 모두 마친 트랜잭션이 확정한다. 확정한 행은 고치지 않는다 (WC-407 A).';

-- FK (자식과 부모가 이 파일에서 모두 갖춰진 것)
ALTER TABLE INV_SUPPLY_LEDGER ADD CONSTRAINT FK_INV_SUPPLY_LEDGER_COUNTERPART_SUPPLY_STOCK_ID FOREIGN KEY (COUNTERPART_SUPPLY_STOCK_ID) REFERENCES INV_SUPPLY_STOCK (SUPPLY_STOCK_ID);
