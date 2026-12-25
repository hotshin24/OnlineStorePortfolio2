# 생산·소싱 4차: 해외 운송 손실의 청구 표 (WC-449 B, WC-453 A, 사용자 2026-12-25 12:27·12:46). 10번. data.py 끝에서 phase4h.py 다음에 실행한다.
_CL = dict(t='SCM_CARGO_LOSS_CLAIM', ko='해외 운송 손실 청구', en='Cargo Loss Claim',
 desc='해외 운송에서 잃은 물건의 보험금, 관세 환급, 운송사 배상을 청구하고 받는 일 1건 = 1행 (WC-453 A). 받은 돈의 원천은 정산 손실·조정 원장 하나다. 은행 거래 행과 이 행을 차례로 잠그고, 입금마다 원래 손실 줄별로 회수 줄을 넣고, 받은 합계를 원장에서 다시 세어 적는다(한 트랜잭션). '
  '원장 키는 `LOSS_RECOVERY:{청구 번호}:{회사 계좌}:{은행 거래번호}:{원래 줄 번호}`라 같은 입금은 한 번만 들어간다. 인정한 금액보다 많이 들어오면 넘는 몫을 키 끝에 `:EXCESS`를 붙인 줄로 나눠 적고 상태가 "더 받음"이 된다. 상대가 더 인정한 것이면 증빙과 함께 인정한 금액을 올리고, 잘못 보낸 돈이면 돌려보낸 뒤 그 줄을 정정 행으로 되돌린다. '
  '환율 차이는 청구 원화와 실제 받은 원화의 차이로 보이고 청구액을 고치지 않는다. 덜 받고 끝내려면 따로 승인받는다. 회계 처리를 검토하기 전에는 서버가 원장 줄을 막는다 [확인 필요: 회계]. 예: 1,240달러 청구, 1,000달러 인정, 600달러와 400달러로 나눠 받음.',
 basis='WC-445 조건부 A, WC-449 B, WC-453 A', pk='대리 PK `CARGO_LOSS_CLAIM_ID` `AUTO_INCREMENT`. 업무 키는 청구 번호', delete='지우지 않는다. 상태로 끝낸다', part='없음', keep='이 청구를 가리키는 손실·조정 원장과 같은 날까지. 원장과 이어지지 않은 것은 종결 뒤 정책값 `TRADE_DOCUMENT_RETENTION_OVERSEAS`(84개월) (WC-264 A, WC-426 A)',
 cols=[
  ('식별', [
   ('CARGO_LOSS_CLAIM_ID', '운송 손실 청구 고유 식별 번호', 'Cargo Loss Claim Unique Identifier', 'BIGINT', 'N', '', 'PK', ''),
   ('CARGO_LOSS_CLAIM_NO', '운송 손실 청구 번호', 'Cargo Loss Claim Number', 'VARCHAR(11)', 'N', '', 'UK, CK (형식)', '`LC` + YYMM + `-` + 순번 4자리. 예: `LC2612-0001`'),
   ('CARGO_SHIPMENT_ID', '해외 선적 식별 번호', 'Cargo Shipment Identifier', 'BIGINT', 'N', '', 'FK → `SCM_CARGO_SHIPMENT`', '물건을 잃은 선적(B/L)'),
   ('LOSS_CLAIM_TYPE_CD', '손실 청구 유형 코드', 'Loss Claim Type Code', 'VARCHAR(30)', 'N', '', 'CK (값 목록)', '보험금 / 관세 환급 / 운송사 배상'),
   ('COUNTERPARTY_VENDOR_ID', '청구 상대 업체 식별 번호', 'Counterparty Vendor Identifier', 'BIGINT', 'N', '', 'FK → `SYS_EXTERNAL_VENDOR`', '보험사, 관세사(세관에 대신 신청), 포워더'),
  ]),
  ('잃은 물건', [
   ('LOSS_ITEM_JSON', '잃은 상품과 청구 내역', 'Loss Items JSON', 'JSON', 'N', '', '', '선적 상품마다 잃은 수량, 청구액, 손실·조정 원장의 원래 손실 줄 번호. 키: cargoShipmentItemId, lostQty, claimForeignAmt(청구 통화), adjustmentLedgerId. 낸 뒤에는 고치지 않는다. 합계가 청구액과 같은지는 서버와 매일 검증이 본다'),
   ('LOSS_CONFIRMED_DT', '손실 확인 일자', 'Loss Confirmed Date', 'DATE', 'N', '', '', '잃었다고 확인한 날. 기한을 세는 근거'),
  ]),
  ('금액', [
   ('CURRENCY_CD', '청구 통화 코드', 'Currency Code', 'CHAR(3)', 'N', '', 'CK (값 목록)', '공통코드 `CURRENCY`'),
   ('CLAIM_FOREIGN_AMT', '청구액 (청구 통화)', 'Claim Amount in Claim Currency', 'DECIMAL(18,4)', 'N', '', 'CK (0 초과)', '우리가 달라고 한 돈'),
   ('CLAIM_EXCHANGE_RATE_VAL', '청구일 환율', 'Claim Exchange Rate Value', 'DECIMAL(18,6)', 'Y', '', 'CK (0 초과)', '원화면 NULL'),
   ('CLAIM_KRW_AMT', '청구액 (원화)', 'Claim Amount in Korean Won', 'DECIMAL(15,0)', 'N', '', 'CK (0 초과)', ''),
   ('ACCEPTED_FOREIGN_AMT', '상대가 인정한 금액 (청구 통화)', 'Accepted Amount in Claim Currency', 'DECIMAL(18,4)', 'Y', '', 'CK (0 이상)', '답이 오기 전에는 NULL. 거절이면 0'),
   ('RECEIVED_FOREIGN_AMT', '실제 받은 금액 합계 (청구 통화)', 'Received Amount in Claim Currency', 'DECIMAL(18,4)', 'N', '0', 'CK (0 이상)', '이 청구를 가리키는 손실·조정 원장 회수 줄의 외화 합(`FOREIGN_AMT`, 부호를 뒤집음). 원화 청구면 원화 합과 같다. 손으로 적지 않고 원장에 줄을 넣는 트랜잭션이 다시 세어 적으며 매일 검증이 견준다 (WC-455 A)'),
   ('RECEIVED_KRW_AMT', '실제 받은 금액 합계 (원화)', 'Received Amount in Korean Won', 'DECIMAL(15,0)', 'N', '0', 'CK (0 이상)', '들어온 날의 실제 원화 합계이고 은행 수수료를 빼기 전이다. 통장에 찍힌 금액 = 회수 합 − 수수료 합(`RECOVERY_FEE` 줄). 손으로 적지 않고, 손실·조정 원장에 줄을 넣는 트랜잭션이 이 청구의 회수 줄을 다시 세어 적는다. 매일 검증이 다시 견준다'),
  ]),
  ('진행', [
   ('LOSS_CLAIM_STATUS_CD', '손실 청구 상태 코드', 'Loss Claim Status Code', 'VARCHAR(30)', 'N', "'DRAFT'", 'CK (값 목록)', '작성 → 청구함 → 답 받음 → 일부 받음 → 다 받음. 더 받음, 덜 받고 종결, 취소도 있다'),
   ('CLAIM_DUE_DT', '청구 기한', 'Claim Due Date', 'DATE', 'N', '', 'IX', '이날까지 내야 한다. 다가오면 알림'),
   ('CLAIM_DUE_BASIS_CN', '기한의 근거', 'Claim Due Basis Content', 'VARCHAR(167)', 'N', '', '', '보험 약관 조항, 운송 계약, 관세 법령. 기간 자체는 [확인 필요: 계약과 법무]'),
   ('SUBMITTED_DT', '청구한 일자', 'Submitted Date', 'DATE', 'Y', '', 'CK (테이블 수준)', ''),
   ('COUNTERPARTY_CLAIM_NO', '상대의 접수 번호', 'Counterparty Claim Number', 'VARCHAR(50)', 'Y', '', '', '보험사 사고 번호, 환급 신청 번호'),
   ('DECIDED_DT', '답 받은 일자', 'Decided Date', 'DATE', 'Y', '', 'CK (테이블 수준)', ''),
   ('DECISION_REASON_CN', '인정과 거절 사유', 'Decision Reason Content', 'VARCHAR(334)', 'Y', '', 'CK (테이블 수준)', '청구액보다 적게 인정하면 필수'),
  ]),
  ('증빙', [
   ('EVIDENCE_JSON', '증빙 파일 목록', 'Evidence Files JSON', 'JSON', 'Y', '', 'CK (테이블 수준)', '종류, 경로, 지문(SHA-256), 올린 사람과 시각. 더하기만 하고 지우지 않는다. 청구하려면 하나 이상'),
  ]),
  ('승인', [
   ('REQUESTED_BY_ADMIN_USER_ID', '청구 요청 관리자 식별 번호', 'Requested By Administrator Identifier', 'BIGINT', 'Y', '', 'FK → `SYS_ADMIN_USER`', ''),
   ('REQUESTED_AT', '청구 요청 일시', 'Requested At', 'DATETIME(6)', 'Y', '', '', ''),
   ('APPROVED_BY_ADMIN_USER_ID', '청구 승인 관리자 식별 번호', 'Approved By Administrator Identifier', 'BIGINT', 'Y', '', 'FK → `SYS_ADMIN_USER`', '요청한 사람과 달라야 한다'),
   ('APPROVED_AT', '청구 승인 일시', 'Approved At', 'DATETIME(6)', 'Y', '', '', ''),
  ]),
  ('종결', [
   ('CLOSED_AT', '종결 일시', 'Closed At', 'DATETIME(6)', 'Y', '', 'CK (테이블 수준)', '다 받음, 덜 받고 종결, 취소면 필수'),
   ('CLOSE_REASON_CN', '종결 사유', 'Close Reason Content', 'VARCHAR(167)', 'Y', '', 'CK (테이블 수준)', '덜 받고 종결, 취소면 필수'),
   ('CLOSE_APPROVED_BY_ADMIN_USER_ID', '포기 승인 관리자 식별 번호', 'Close Approved By Administrator Identifier', 'BIGINT', 'Y', '', 'FK → `SYS_ADMIN_USER`', '덜 받고 끝낼 때만. 돈을 포기하는 일이라 따로 승인한다. 승인자는 청구를 요청한 사람과 다르다'),
  ]),
  ('관리', [
   ('RESPONSIBLE_ADMIN_USER_ID', '담당 관리자 식별 번호', 'Responsible Administrator Identifier', 'BIGINT', 'N', '', 'FK → `SYS_ADMIN_USER`', '기한 알림을 받는 사람'),
   ('ROW_VER', '행 버전', 'Row Version', 'BIGINT', 'N', '0', 'CK (0 이상)', ''),
  ]),
 ],
 check=[
  "`CARGO_LOSS_CLAIM_NO REGEXP '^LC[0-9]{4}-[0-9]{4}$'` (번호 형식)",
  "`(CURRENCY_CD = 'KRW') = (CLAIM_EXCHANGE_RATE_VAL IS NULL) AND (CURRENCY_CD <> 'KRW' OR (CLAIM_FOREIGN_AMT = CLAIM_KRW_AMT AND RECEIVED_FOREIGN_AMT = RECEIVED_KRW_AMT))` (원화는 환율이 없고 두 금액이 같음)",
  '`CLAIM_EXCHANGE_RATE_VAL IS NULL OR ABS(CLAIM_KRW_AMT - CLAIM_FOREIGN_AMT * CLAIM_EXCHANGE_RATE_VAL) <= 1` (원화 = 외화 × 환율)',
  '`(RECEIVED_FOREIGN_AMT = 0) = (RECEIVED_KRW_AMT = 0)` (둘 다 0이거나 둘 다 0이 아님)',
  "`(LOSS_CLAIM_STATUS_CD IN ('DRAFT', 'CANCELED') OR (SUBMITTED_DT IS NOT NULL AND APPROVED_AT IS NOT NULL AND EVIDENCE_JSON IS NOT NULL)) AND (LOSS_CLAIM_STATUS_CD <> 'DRAFT' OR SUBMITTED_DT IS NULL)` (승인과 증빙 없이 청구할 수 없음)",
  "`LOSS_CLAIM_STATUS_CD IN ('DRAFT', 'CANCELED') OR (EVIDENCE_JSON IS NOT NULL AND JSON_TYPE(EVIDENCE_JSON) = 'ARRAY' AND JSON_LENGTH(EVIDENCE_JSON) >= 1)` (빈 목록으로는 청구할 수 없음, 23번이 찾음)",
  '`SUBMITTED_DT IS NULL OR (APPROVED_AT IS NOT NULL AND SUBMITTED_DT >= DATE(APPROVED_AT))` (승인보다 먼저 청구할 수 없음, 23번이 찾음)',
  '`(DECIDED_DT IS NULL) = (ACCEPTED_FOREIGN_AMT IS NULL) AND (DECIDED_DT IS NULL OR (SUBMITTED_DT IS NOT NULL AND DECIDED_DT >= SUBMITTED_DT))` (답은 청구한 뒤에)',
  '`ACCEPTED_FOREIGN_AMT IS NULL OR ACCEPTED_FOREIGN_AMT >= CLAIM_FOREIGN_AMT OR DECISION_REASON_CN IS NOT NULL` (적게 인정하면 사유)',
  '`(RECEIVED_FOREIGN_AMT > COALESCE(ACCEPTED_FOREIGN_AMT, 0)) = (LOSS_CLAIM_STATUS_CD = \'OVER_RECEIVED\')` (인정한 금액보다 많이 들어왔으면 반드시 "더 받음"이고, 그 상태로는 끝낼 수 없음)',
  "`LOSS_CLAIM_STATUS_CD NOT IN ('DRAFT', 'SUBMITTED') OR RECEIVED_FOREIGN_AMT = 0` (답 전에는 받은 돈이 없음)",
  "`LOSS_CLAIM_STATUS_CD <> 'DECIDED' OR (ACCEPTED_FOREIGN_AMT IS NOT NULL AND RECEIVED_FOREIGN_AMT = 0)` (답 받음)",
  "`LOSS_CLAIM_STATUS_CD <> 'PARTIALLY_RECEIVED' OR (ACCEPTED_FOREIGN_AMT IS NOT NULL AND RECEIVED_FOREIGN_AMT > 0 AND RECEIVED_FOREIGN_AMT < ACCEPTED_FOREIGN_AMT)` (일부 받음)",
  "`LOSS_CLAIM_STATUS_CD <> 'RECEIVED' OR (ACCEPTED_FOREIGN_AMT IS NOT NULL AND ACCEPTED_FOREIGN_AMT > 0 AND RECEIVED_FOREIGN_AMT = ACCEPTED_FOREIGN_AMT)` (다 받음)",
  "`LOSS_CLAIM_STATUS_CD <> 'CANCELED' OR RECEIVED_FOREIGN_AMT = 0` (받은 돈이 있으면 취소할 수 없음)",
  "`(LOSS_CLAIM_STATUS_CD IN ('RECEIVED', 'CLOSED_SHORT', 'CANCELED')) = (CLOSED_AT IS NOT NULL) AND (LOSS_CLAIM_STATUS_CD NOT IN ('CLOSED_SHORT', 'CANCELED') OR CLOSE_REASON_CN IS NOT NULL)` (종결 칸)",
  "`(LOSS_CLAIM_STATUS_CD = 'CLOSED_SHORT') = (CLOSE_APPROVED_BY_ADMIN_USER_ID IS NOT NULL) AND (CLOSE_APPROVED_BY_ADMIN_USER_ID IS NULL OR REQUESTED_BY_ADMIN_USER_ID IS NULL OR CLOSE_APPROVED_BY_ADMIN_USER_ID <> REQUESTED_BY_ADMIN_USER_ID)` (포기는 따로 승인, 자기 승인 금지)",
  '`(REQUESTED_BY_ADMIN_USER_ID IS NULL) = (REQUESTED_AT IS NULL) AND (APPROVED_BY_ADMIN_USER_ID IS NULL) = (APPROVED_AT IS NULL) AND (APPROVED_BY_ADMIN_USER_ID IS NULL OR (REQUESTED_BY_ADMIN_USER_ID IS NOT NULL AND APPROVED_BY_ADMIN_USER_ID <> REQUESTED_BY_ADMIN_USER_ID))` (자기 승인 금지)',
  '잃은 상품 목록의 금액 합 = 청구액, 상대 업체의 유형(보험사, 관세사, 포워더), 받은 합계 = 원장 합계는 서버와 매일 검증이 본다'],
 idx=['UK `UK_SCM_CARGO_LOSS_CLAIM_CARGO_LOSS_CLAIM_NO` (`CARGO_LOSS_CLAIM_NO`)', 'IX `IX_SCM_CARGO_LOSS_CLAIM_STATUS_DUE` (`LOSS_CLAIM_STATUS_CD`, `CLAIM_DUE_DT`) (기한 알림)', 'IX `IX_SCM_CARGO_LOSS_CLAIM_CARGO_SHIPMENT_ID` (`CARGO_SHIPMENT_ID`, FK)', 'IX `IX_SCM_CARGO_LOSS_CLAIM_COUNTERPARTY_VENDOR_ID` (`COUNTERPARTY_VENDOR_ID`, FK)', 'IX `IX_SCM_CARGO_LOSS_CLAIM_REQUESTED_BY_ADMIN_USER_ID` (`REQUESTED_BY_ADMIN_USER_ID`, FK)', 'IX `IX_SCM_CARGO_LOSS_CLAIM_APPROVED_BY_ADMIN_USER_ID` (`APPROVED_BY_ADMIN_USER_ID`, FK)', 'IX `IX_SCM_CARGO_LOSS_CLAIM_CLOSE_APPROVED_BY_ADMIN_USER_ID` (`CLOSE_APPROVED_BY_ADMIN_USER_ID`, FK)', 'IX `IX_SCM_CARGO_LOSS_CLAIM_RESPONSIBLE_ADMIN_USER_ID` (`RESPONSIBLE_ADMIN_USER_ID`, FK)'],
 pii=False, ldel=False)
T.append(_CL); _B4[_CL['t']] = _CL; next(ns for g, ns in TABLE_GROUPS if g == '원가·대금').append(_CL['t']); PHASE[_CL['t']] = '4차'
CODES['LOSS_CLAIM_TYPE_CD'] = vals(('INSURANCE', '보험금', 'Insurance', '화물 보험사에 청구'), ('DUTY_REFUND', '관세 환급', 'Duty Refund', '관세사를 거쳐 세관에 신청'), ('CARRIER_COMPENSATION', '운송사 배상', 'Carrier Compensation', '포워더나 운송사에 청구'))
CODES['LOSS_CLAIM_STATUS_CD'] = vals(('DRAFT', '작성', 'Draft', '승인 전'), ('SUBMITTED', '청구함', 'Submitted', '답을 기다림'), ('DECIDED', '답 받음', 'Decided', '인정한 금액이 정해짐. 아직 받은 돈 없음'), ('PARTIALLY_RECEIVED', '일부 받음', 'Partially Received', ''),
  ('RECEIVED', '다 받음', 'Received', '인정한 금액 = 받은 금액'), ('OVER_RECEIVED', '더 받음', 'Over Received', '인정한 금액보다 많이 들어옴. 정리하기 전에는 끝낼 수 없음'), ('CLOSED_SHORT', '덜 받고 종결', 'Closed Short', '거절되거나 포기. 다른 관리자의 승인 필수'), ('CANCELED', '취소', 'Canceled', '받은 돈이 없을 때만'))
P4_LATE_GROUPS7 = ('LOSS_CLAIM_TYPE_CD', 'LOSS_CLAIM_STATUS_CD')
assert _P4.count(_CL) == 37, _P4.count(_CL)
# 운임 청구서가 안 온 입고 (WC-454 조건부 A, 12:46): 새 칸 없음
_P4.edit(_B4['SCM_RECEIPT_COST'], 'LANDED_COST_JSON', add='청구서가 아직 없으면 그 유형 아래 `추정`에 금액과 근거를 적는다: 문서 종류(견적서 또는 계약), 문서 번호, 파일 번호, 지문, 넣은 관리자, 승인 관리자, 승인 일시. 승인 관리자는 넣은 관리자와 달라야 하고(서버 + 매일 검증) 승인 전에는 계산에 넣지 않는다 (WC-454 조건부 A).')
_B4['SCM_RECEIPT_COST']['desc'] = _B4['SCM_RECEIPT_COST']['desc'].replace('임시인 채로 달을 닫는 방법은 WC-454로 여쭙는다.', '견적서나 계약의 금액을 다른 관리자가 승인했으면 임시 원가에 쓸 수 있고, 추정이 남은 달은 가마감까지만 된다. 근거 없는 비율이나 0원으로는 채우지 않는다. 가마감한 뒤 청구서가 오면 이미 쓴 추정은 고치지 않고 차액을 손실·조정 원장 `LANDED_COST:{부대비 청구 ID}`에 적은 뒤 확정한다 (WC-454 조건부 A, 확정 마감 허용 여부는 [확인 필요: 회계]).')
assert 'WC-454 조건부 A' in _B4['SCM_RECEIPT_COST']['desc']
_o = '입고를 완료할 때 임시로 만들고, 그 입고 줄의 검수를 모두 마친 트랜잭션이 확정한다.'; assert _o in _B4['SCM_RECEIPT_COST']['desc']
_B4['SCM_RECEIPT_COST']['desc'] = _B4['SCM_RECEIPT_COST']['desc'].replace(_o, '입고를 완료할 때 임시로 만든다. 그 입고 줄의 검수를 모두 마치고 꼭 와야 할 비용도 모두 왔을 때, 둘 가운데 늦은 쪽의 트랜잭션이 확정한다. '
 '꼭 와야 할 비용: 본선 인도(FOB)는 해상이나 항공 운임과 관세, 운임·보험료 포함 인도(CIF)는 관세, 관세 지급 인도와 국내 납품은 없음. 관세는 통관 완료 뒤 신고필증의 관세가 0원이면 온 것으로 본다. 추정은 온 것으로 치지 않아 임시로 남는다 (WC-454 조건부 A).')
_P4.edit(_B4['SCM_RECEIPT_COST'], 'LANDED_COST_JSON', add='승인 전 금액은 `추정` 안의 `제안금액`에만 두고, 승인하면 그 유형의 `금액`에 넣는다.')
