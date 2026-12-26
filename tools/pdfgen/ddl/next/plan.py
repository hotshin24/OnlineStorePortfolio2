# 2~4차 V 파일 목록 (Flyway 번호는 2번 세션이 준다. 2차 V50~89, 3차 V90~129와 V180~199, 4차 V130~169)
# 파일 하나 = 함께 승인받아 함께 만드는 테이블 묶음. 위에서 아래로, 번호 순서로 적는다.
#   file    : V 파일 이름
#   basis   : 사용자가 승인한 결정 번호. 비어 있으면 만들지 않고 멈춘다
#   tables  : [(단일 출처 폴더, 테이블), ...]  부모를 먼저
#   changes : 이미 있는 테이블(1차, 앞 파일)에서 이 파일이 바꿀 것 [(테이블, 칸·제약·인덱스 이름), ...]. 이름 대신 '*'면 그 테이블의 바뀐 것 모두
#   merged  : True면 next에 합친 파일. 다시 만들지 않고 db/migration의 파일을 그대로 읽는다. 뒤에 바뀐 것은 새 번호 파일의 changes에 적는다
#   drops   : changes 가운데 지워도 되는 칸 [(테이블, 칸), ...]. 여기에 적지 않은 칸이 원본에서 빠지면 멈춘다
#   stop    : [(SELECT, 영어 까닭), ...]. 그 행이 하나라도 있으면 아무것도 만들지 않고 멈춘다
#   codes   : True면 공통코드 파일. 앞 번호까지 만든 테이블이 쓰는 그룹·값·사용 칸 가운데 아직 없는 것을 넣는다 (tables·changes와 함께 쓰지 않는다)
# FK는 적지 않는다. 자식과 부모가 모두 생기는 첫 파일에 도구가 넣는다(1차 표가 기다리던 FK도).
UNITS = [
 {'file': 'V50__dlv_phase2.sql', 'merged': True, 'basis': '배송 DC-237 A~DC-266 A (2026-12-24 승인, docs/db/2차재설계/확정설계_배송.md)',
  'tables': [('dlv', x) for x in ('DLV_COURIER_RATE', 'DLV_REMOTE_AREA_POSTCODE', 'DLV_PICKUP_REQUEST', 'DLV_PICKUP_REQUEST_ITEM', 'DLV_PICKUP', 'DLV_PICKUP_WAYBILL', 'DLV_PICKUP_WAYBILL_ACCIDENT', 'DLV_PICKUP_WAYBILL_ITEM',
                                  'DLV_WAYBILL_ACCIDENT', 'DLV_PICKUP_STATUS_HIST', 'DLV_SHIPMENT_TRACKING_EVENT', 'DLV_PICKUP_TRACKING_EVENT', 'DLV_COURIER_INTERFACE_LOG')]},
 {'file': 'V51__code_dlv_phase2.sql', 'merged': True, 'basis': '배송 DC-237 A~DC-266 A (2026-12-24 승인), 공통코드 CM-9 A·CM-13 A', 'codes': True},
 # V54(사고 알림 일수의 허용 범위, DC-270 A)는 손으로 쓴 기준 행 파일이라 여기에 적지 않는다
 {'file': 'V56__dlv_pickup_cancel_reasons.sql', 'merged': True, 'basis': '배송 DC-273 B (2026-12-25 11:26 승인, docs/db/2차구현/질문_접수취소사유_DC-273.md)',
  'changes': [('DLV_PICKUP', 'CK_DLV_PICKUP_PICKUP_CANCEL_REASON_CD'), ('DLV_PICKUP_REQUEST', 'CK_DLV_PICKUP_REQUEST_PICKUP_REQUEST_CANCEL_REASON_CD'),
              ('DLV_PICKUP_REQUEST_ITEM', 'CK_DLV_PICKUP_REQUEST_ITEM_LAST_CANCEL_REASON_CD')]},
 # V57(사고의 정책값·대상 값, 회수 목표 일수)은 dlv/sysvals_p2.py가 만드는 기준 행 파일이라 여기에 적지 않는다
 {'file': 'V58__dlv_pickup_target_comment.sql', 'merged': True, 'basis': '배송 DC-272 A (2026-12-25 승인, docs/db/2차구현/질문_회수목표일_DC-272.md)',
  'changes': [('DLV_PICKUP_REQUEST', 'INTERNAL_PICKUP_TARGET_DT')]},
    # 15번: 마케팅·전시 12개와 회원 2개. V60(등급 쿠폰 칸 비우기)과 V67(기준 행)은 손으로 쓰는 파일이라 여기에 적지 않는다
    {'file': 'V61__prm_policy.sql', 'merged': True, 'basis': 'PM-154 A, PM-159 A~PM-161 A, PM-163, PM-164 A, PM-168 A~PM-170 A',
     'tables': [('prm', 'PRM_CAMPAIGN'), ('prm', 'PRM_DISCOUNT_POLICY'), ('prm', 'PRM_DISCOUNT_POLICY_RULE')]},
    {'file': 'V62__prm_policy_detail.sql', 'merged': True, 'basis': 'PM-155 B, PM-157 A, PM-163~PM-169 A, PM-172 A, PM-174 A, PM-175 A, PM-177 A, PM-178 A, PM-186 A',
     'tables': [('prm', 'PRM_DISCOUNT_POLICY_TARGET'), ('prm', 'PRM_DISCOUNT_POLICY_APPROVAL_HIST'), ('prm', 'PRM_DISCOUNT_POLICY_BUDGET_LEDGER'),
                ('prm', 'PRM_DISCOUNT_POLICY_DAILY_STAT'), ('prm', 'PRM_DISCOUNT_POLICY_DAILY_STAT_CHANGE')]},
    {'file': 'V63__prm_coupon.sql', 'merged': True, 'basis': 'PM-176 A, PM-179 A~PM-185 A',
     'tables': [('prm', 'PRM_COUPON_PACK'), ('prm', 'PRM_COUPON_PACK_ITEM'), ('prm', 'PRM_MEMBER_COUPON'), ('prm', 'PRM_MEMBER_COUPON_HIST')]},
    {'file': 'V64__mbr_phase2.sql', 'merged': True, 'basis': 'C-312 A~C-315 A',
     'tables': [('cols', 'MBR_EMPLOYEE_ANNUAL_DISCOUNT_LIMIT'), ('cols', 'MBR_SANCTION')]},
    {'file': 'V65__prm_sys_values.sql', 'merged': True, 'basis': 'PM-170 A, PM-181 A (재사용 금지 번호 유형 2개)',
     'changes': [('SYS_RETIRED_KEY', 'CK_SYS_RETIRED_KEY_RETIRED_KEY_TYPE_CD')]},
    {'file': 'V66__code_prm_mbr_phase2.sql', 'merged': True, 'basis': 'PM-154 A~PM-186 A, C-312 A~C-315 A, 공통코드 CM-9 A·CM-13 A', 'codes': True},
    {'file': 'V69__pay_ledger.sql', 'merged': True, 'basis': 'PYC-229 A~PYC-231 A, PYC-237 A, PYC-240 A, WC-432 A, NS-119 B', 'tables': [('pay', x) for x in ('PAY_DEPOSIT_PAYOUT_REQUEST', 'PAY_POINT_LEDGER', 'PAY_DEPOSIT_LEDGER')]},
    {'file': 'V70__pay_issue.sql', 'merged': True, 'basis': 'PYC-232 A(현금영수증 칸 1개), PYC-236 A(1차 표 두 곳의 검사)', 'tables': [('pay', 'PAY_TAX_INVOICE')], 'changes': [('PAY_CASH_RECEIPT', 'ISSUE_REQUEST_NO'), ('PAY_CASH_RECEIPT', 'CK_PAY_CASH_RECEIPT_ISSUE_REQUEST_NO'), ('PAY_CASH_RECEIPT', 'UK_PAY_CASH_RECEIPT_ISSUE_REQUEST_NO'), ('PAY_CASH_RECEIPT', 'CK_PAY_CASH_RECEIPT_CASH_RECEIPT_PROCESS_STATUS_CD'), ('PAY_PAYMENT_REFUND_DETAIL', 'CK_PAY_PAYMENT_REFUND_DETAIL_TRANSFER_REFERENCE_NO')]},
    {'file': 'V71__pay_dispute_reconcile.sql', 'merged': True, 'basis': 'PYC-233 A, PYC-234 A, WC-424 A', 'tables': [('pay', x) for x in ('PAY_CHARGEBACK', 'PAY_RECONCILIATION_RUN', 'PAY_RECONCILIATION_MISMATCH', 'PAY_PG_INCIDENT')]},
    {'file': 'V72__pay_pg_log.sql', 'merged': True, 'basis': 'PYC-235 A', 'tables': [('pay', 'PAY_PG_API_LOG'), ('pay', 'PAY_PG_METRIC_5MIN')]},
 {'file': 'V73__code_dlv_pickup_cancel_reasons.sql', 'merged': True, 'basis': '배송 DC-273 B (2026-12-25 11:26 승인), 공통코드 CM-9 A', 'codes': True},
    {'file': 'V74__code_pay_phase2.sql', 'merged': True, 'basis': 'PYC-229 A~PYC-240 A, 공통코드 CM-9 A·CM-13 A', 'codes': True},
 # 8번: 08:14 답 가운데 표가 바뀌는 것. 기준 행은 V79(dlv/sysvals_p2b.py가 만든다)
 {'file': 'V78__dlv_pickup_accept_rules.sql', 'merged': True, 'basis': '배송 DC-269 A (2026-12-25 승인, docs/db/2차재설계/확정설계_배송.md 28장)',
  'changes': [('DLV_PICKUP_WAYBILL', 'CK_DLV_PICKUP_WAYBILL_PICKED_UP_AT'), ('DLV_PICKUP_WAYBILL', 'EXPECTED_DELIVERY_DT')]},
 {'file': 'V80__clm_courier_lost_qty.sql', 'merged': True, 'basis': '클레임 CL-217 A, CL-219 A, CL-220 A, 이름 NS-120 A (2026-12-25 승인, docs/db/2차구현/질문_회수분실환불_CL-219.md)',
  'changes': [('CLM_CLAIM', 'CK_CLM_CLAIM_SHIPPING_FEE_WAIVER_REASON_CD'), ('CLM_CLAIM_ITEM', 'CONFIRMED_COURIER_LOST_QTY'),
              ('CLM_CLAIM_ITEM', 'CK_CLM_CLAIM_ITEM_CONFIRMED_COURIER_LOST_QTY'), ('CLM_CLAIM_ITEM', 'CK_CLM_CLAIM_ITEM_INSPECTION')]},
 {'file': 'V81__code_clm_waiver_reason.sql', 'merged': True, 'basis': '클레임 CL-217 A, 이름 NS-120 A (2026-12-25 승인), 공통코드 CM-9 A', 'codes': True},
 {'file': 'V83__clm_lost_claim_reason.sql', 'merged': True, 'basis': '클레임 CL-220 A, 이름 NS-121 A (2026-12-25 승인, docs/db/2차구현/질문_회수분실부인_CL-220_이름_NS-120.md)',
  'changes': [('CLM_CLAIM_STATUS_HIST', 'STATUS_CHANGE_REASON_CD'), ('CLM_CLAIM_STATUS_HIST', 'CK_CLM_CLAIM_STATUS_HIST_STATUS_CHANGE_REASON_CD')]},
 {'file': 'V84__code_clm_lost_claim_reason.sql', 'merged': True, 'basis': '클레임 CL-220 A, 이름 NS-121 A (2026-12-25 승인), 공통코드 CM-9 A', 'codes': True},
 # 15번: 재고 7개와 사은품 품목
 {'file': 'V87__inv_freebie_item.sql', 'merged': True, 'basis': 'WC-274 A, IC-550 A, IC-551 A, IC-553 A, IC-554 A, IC-604 A, NS-122 A', 'tables': [('wms', 'SCM_FREEBIE_ITEM')] + [('inv', x) for x in ('INV_FREEBIE_STOCK', 'INV_FREEBIE_LEDGER', 'INV_FREEBIE_MONTHLY_SNAPSHOT')]},
 {'file': 'V88__inv_hold_closing.sql', 'merged': True, 'basis': 'IC-551 A, IC-552 A, IC-555 A, IC-297 A, IC-605 A, NS-122 A', 'tables': [('inv', x) for x in ('INV_STOCK_HOLD', 'INV_SAFETY_STOCK_HIST', 'INV_STOCK_SNAPSHOT', 'INV_MONTHLY_CLOSING')]},
 {'file': 'V89__code_inv_phase2.sql', 'merged': True, 'basis': 'IC-550 A~IC-555 A, WC-274 A, 공통코드 CM-9 A·CM-13 A', 'codes': True},
 {'file': 'V90__prm_review.sql', 'merged': True, 'basis': '리뷰 PM-407 A, PM-409 A, PM-410 A, PM-412 A, PM-416 A, PM-425 A, PM-427 A, PM-430 A (사용자 승인 2026-12-25 07:30), PM-415 A (07:35), AD-56 A, PM-422 A, PM-424 A',
  'tables': [('rvw', x) for x in ('PRM_REVIEW', 'PRM_REVIEW_WRITER_SNAPSHOT', 'PRM_REVIEW_MODERATION', 'PRM_REVIEW_MEDIA', 'PRM_REVIEW_REPORT', 'PRM_REVIEW_HELPFUL')]},
 {'file': 'V91__code_prm_review.sql', 'merged': True, 'basis': '위와 같음, 공통코드 CM-9 A·CM-13 A', 'codes': True},
 # 9번: 고객센터에서 먼저 여는 5개. V97(기준 행)과 V98(미결제 주문 삭제)은 손으로 쓰는 파일이라 여기에 적지 않는다
 {'file': 'V95__clm_inquiry.sql', 'merged': True, 'basis': '고객센터 CL-209 A(조건부), CL-201 A, CL-211 A, CL-215 A, 고객-임시 A(조건부) (사용자 승인 2026-12-25 08:26)',
  'tables': [('cs', x) for x in ('CLM_INQUIRY', 'CLM_INQUIRY_MESSAGE', 'CLM_INQUIRY_ATTACHMENT', 'CLM_PRODUCT_QNA', 'CLM_FAQ')]},
 {'file': 'V96__code_clm_inquiry.sql', 'merged': True, 'basis': '위와 같음, 공통코드 CM-9 A·CM-13 A', 'codes': True},
 # 9번: 찜과 상품 알림 신청. V101(기준 행)은 손으로 쓰는 파일이라 여기에 적지 않는다
 {'file': 'V99__mbr_wishlist_notification.sql', 'merged': True, 'basis': '회원 C-402 A (사용자 승인 2026-12-25 08:26), 상품 PC-347 A',
  'tables': [('cols', 'MBR_WISHLIST_ITEM'), ('cols', 'MBR_PRODUCT_NOTIFICATION_REQUEST')],
  'changes': [('PRD_SKU', 'UK_PRD_SKU_SKU_ID_STYLE_COLOR_ID'), ('SYS_NOTIFICATION_SEND', 'CK_SYS_NOTIFICATION_SEND_BUSINESS_REF_TYPE_CD')]},
 {'file': 'V100__code_mbr_wishlist_notification.sql', 'merged': True, 'basis': '위와 같음, 공통코드 CM-9 A·CM-13 A', 'codes': True},
 # 9번: 기획전과 공지. V104(기준 행)는 손으로 쓰는 파일이라 여기에 적지 않는다
 {'file': 'V102__prm_exhibition_notice.sql', 'merged': True, 'basis': '전시 PM-406 A(조건부) (사용자 승인 2026-12-25 08:26)',
  'tables': [('dsp', x) for x in ('PRM_EXHIBITION', 'PRM_EXHIBITION_SECTION', 'PRM_DISPLAY_EXCEPTION', 'PRM_NOTICE', 'PRM_DISPLAY_PUBLISH_HIST')]},
 {'file': 'V103__code_prm_exhibition_notice.sql', 'merged': True, 'basis': '위와 같음, 공통코드 CM-9 A·CM-13 A', 'codes': True},
    # 17번: V95~V104가 합쳐진 뒤 시험에서 저장되는 것을 확인한 빈 곳 (GitHub 51703910982)
    {'file': 'V105__clm_inquiry_rules.sql', 'merged': True, 'basis': '고객센터 CL-211 A(답변 뒤 7일), CL-48 A(상품 Q&A의 대상). 칸은 그대로',
     'changes': [('CLM_INQUIRY', '*'), ('CLM_PRODUCT_QNA', '*')]},
    # 17번: 4차 핵심 11개 (협력사 → 발주 → 입고·검수 → 로트). 설계 원본은 10번의 sou/phase4.py, wms/phase4.py. 사용자 승인 2026-12-25 08:18
    {'file': 'V130__scm_core.sql', 'merged': True, 'basis': 'WC-435 A, WC-406 A, WC-415 A, WC-427 A + 대기-50 조건부 A (2026-12-25 승인)',
     'tables': [('sou', x) for x in ('SCM_SUPPLIER', 'SCM_PURCHASE_ORDER', 'SCM_PURCHASE_ORDER_LINE', 'SCM_PURCHASE_ORDER_CHANGE', 'SCM_PURCHASE_ORDER_DOCUMENT')]
               + [('wms', x) for x in ('SCM_RECEIPT', 'SCM_RECEIPT_LINE', 'SCM_STOCK_LOT', 'SCM_RECEIPT_INSPECTION', 'SCM_RECEIPT_INSPECTION_LINE')] + [('sou', 'SCM_DELIVERY_RECEIPT')]},
    {'file': 'V131__code_scm_core.sql', 'merged': True, 'basis': '위와 같음, 공통코드 CM-9 A·CM-13 A', 'codes': True},
    # 다음 줄 6개 (업체 반품 → 처분 → 원가 → 지급 → 매입 원장). 원본은 10번의 sou/phase4b.py, wms/phase4b.py
    {'file': 'V133__scm_cost_payment.sql', 'merged': True, 'basis': 'WC-436 조건부 A, WC-407 A, WC-408 A, WC-411 A, WC-404 A (2026-12-25 08:26), WC-437 A (09:50)',
     'tables': [('sou', 'SCM_VENDOR_RETURN'), ('wms', 'SCM_DISPOSAL_WORK'), ('wms', 'SCM_DISPOSAL_WORK_LINE'), ('sou', 'SCM_RECEIPT_COST'), ('sou', 'SCM_SUPPLIER_PAYMENT'), ('sou', 'SCM_PURCHASE_LEDGER')]},
    {'file': 'V134__code_scm_cost_payment.sql', 'merged': True, 'basis': '위와 같음, 공통코드 CM-9 A·CM-13 A', 'codes': True},
    # 해외 조달과 생산 관리 11개. 원본은 10번의 sou/phase4c.py
    {'file': 'V136__scm_production_import.sql', 'merged': True, 'basis': 'WC-409 A, WC-413 A, WC-414 A, WC-415 A, WC-427 A, WC-429 수정 A (2026-12-25 09:47 승인)',
     'tables': [('sou', x) for x in ('SCM_EXCHANGE_RATE', 'SCM_SEASON_PLAN', 'SCM_STYLE_TARGET_COST', 'SCM_PRODUCTION_PLAN', 'SCM_CARGO_SHIPMENT', 'SCM_CARGO_SHIPMENT_ITEM', 'SCM_LANDED_COST_CHARGE', 'SCM_DELIVERY_CONFIRMATION', 'SCM_FACTORY_INSPECTION', 'SCM_PRODUCTION_SCHEDULE', 'SCM_COLOR_SWATCH')],
     'changes': [(x, '*') for x in ('SCM_PURCHASE_ORDER', 'SCM_PURCHASE_ORDER_LINE', 'SCM_PURCHASE_ORDER_CHANGE', 'SCM_RECEIPT_COST', 'SCM_SUPPLIER_PAYMENT', 'SCM_PURCHASE_LEDGER')]},  # 발주 단위·환산 수량·혼용률 버전 (WC-416 A, WC-430 A)
    {'file': 'V137__code_scm_production_import.sql', 'merged': True, 'basis': '위와 같음, 공통코드 CM-9 A·CM-13 A', 'codes': True},
    # 부자재 마스터와 운영자재. 원본은 10번의 sou/phase4d.py, wms/phase4c.py, inv/phase4.py. 창고 이동(IC-603)은 답 대기라 없음. 자재 명세·단가·원장·현재고·로트 판정은 3차 원단 표 뒤
    {'file': 'V139__scm_supply.sql', 'merged': True, 'basis': 'WC-415 A, WC-416 A, WC-427 A, IC-601 A, IC-602 A (2026-12-25 09:47 승인)',
     'tables': [('sou', 'SCM_MATERIAL'), ('wms', 'SCM_SUPPLY_ITEM'), ('inv', 'INV_SUPPLY_STOCK'), ('inv', 'INV_SUPPLY_LEDGER'), ('inv', 'INV_SUPPLY_MONTHLY_SNAPSHOT')]},
    {'file': 'V140__code_scm_supply.sql', 'merged': True, 'basis': '위와 같음, 공통코드 CM-9 A·CM-13 A', 'codes': True},
    # 27번: 하도급 감액 서면을 승인할 때 적는 칸 3개. 앞 파일과 따로 넣고 뺄 수 있게 나눔
    {'file': 'V150__scm_vendor_return_deduction_notice.sql', 'merged': True, 'basis': 'WC-262 A (하도급 감액은 서면을 미리 줌)',
     'changes': [('SCM_VENDOR_RETURN', '*')]},
    # 27번: 협력사 지급 계좌와 지급 건의 계좌 칸. 원본은 10번의 sou/phase4e.py
    {'file': 'V153__scm_supplier_bank_account.sql', 'merged': True, 'basis': 'WC-428 C, 계좌표 A, 지급건계좌칸 A (2026-12-25 11:29 승인)',
     'tables': [('sou', 'SCM_SUPPLIER_BANK_ACCOUNT')], 'changes': [('SCM_SUPPLIER_PAYMENT', '*')], 'drops': [('SCM_SUPPLIER_PAYMENT', 'OVERDUE_DAY_CNT')],
     'stop': [("SELECT 1 FROM SCM_SUPPLIER_PAYMENT WHERE SUPPLIER_PAYMENT_STATUS_CD NOT IN ('DRAFT', 'SUPPLIER_CONFIRMED', 'CANCELED')", 'Requested or paid supplier payments have no approved bank account'),
              ("SELECT 1 FROM SCM_SUPPLIER_PAYMENT WHERE SUPPLIER_PAYMENT_TYPE_CD = 'LATE_INTEREST'", 'Late interest rows need their due date and paid date copied first')]},
    {'file': 'V154__code_scm_supplier_bank_account.sql', 'merged': True, 'basis': '위와 같음, 공통코드 CM-9 A·CM-13 A', 'codes': True},
    # 27번: 운영자재 창고 이동, 월 자료의 이동 칸, 검수 대금 판단 기록, 협력사 반환과 서로 지움, 입고·처분 정정의 유일 키. 원본은 10번의 inv/phase4.py, sou/phase4g.py
    {'file': 'V156__scm_supply_transfer_inspection_decision.sql', 'merged': True, 'basis': 'IC-603 A, WC-439 A, WC-440 A (2026-12-25 11:54 승인), WC-446 A (12:08), WC-452 A (12:34), WC-402 A, WC-405 A (11:20)',
     'changes': [('INV_SUPPLY_LEDGER', '*'), ('INV_SUPPLY_MONTHLY_SNAPSHOT', '*'), ('SCM_DELIVERY_RECEIPT', '*'), ('SCM_SUPPLIER_PAYMENT', '*'), ('SCM_PURCHASE_LEDGER', '*'), ('SCM_RECEIPT', '*'), ('SCM_DISPOSAL_WORK', '*'), ('SCM_RECEIPT_COST', '*')]},
    # 27번: 정산 20개와 세트 원가 배분. 원본은 10번의 stl/phase4.py, sou/phase4f.py
    {'file': 'V157__scm_settlement.sql', 'merged': True, 'basis': 'WC-405 A, WC-412 A, WC-418~WC-425 A, WC-427 A, WC-431~WC-434 A, WC-443 A, WC-444 A, WC-447 A, WC-450 A (2026-12-25 08:12~12:27 승인)',
     'tables': [('stl', 'SCM_SETTLEMENT_' + x) for x in ('AFFILIATE', 'EXTERNAL_FILE', 'MONTHLY_CLOSING', 'PG_FEE_CONTRACT', 'PG_PAYOUT', 'PG_TRANSACTION', 'REVENUE_LEDGER', 'FREIGHT_COST_ALLOCATION', 'EXTERNAL_FILE_LINE', 'BANK_TRANSACTION', 'RECONCILIATION_RUN', 'RECONCILIATION_DIFFERENCE', 'ADJUSTMENT_LEDGER', 'ITEM_MONTHLY_COST', 'MONTHLY_REVENUE', 'MONTHLY_BALANCE', 'MONTHLY_VAT', 'JOURNAL_SUMMARY', 'AFFILIATE_PAYOUT', 'OPENING_BALANCE')] + [('sou', 'SCM_SET_COST_ALLOCATION')]},
    {'file': 'V158__code_scm_settlement.sql', 'merged': True, 'basis': '위의 두 파일과 같음, 공통코드 CM-9 A·CM-13 A', 'codes': True},
    # 27번: 해외 운송 손실 청구와 그 값을 쓰는 앞 표. 원본은 10번의 sou/phase4i.py
    {'file': 'V162__scm_cargo_loss_claim.sql', 'merged': True, 'basis': 'WC-455 A(외화 회수금 2칸, 회수 수수료), WC-449 B, WC-453 A, WC-454 조건부 A (2026-12-25 12:27, 12:46 승인)', 'tables': [('sou', 'SCM_CARGO_LOSS_CLAIM')],
     'changes': [('SYS_EXTERNAL_VENDOR', '*'), ('SCM_SETTLEMENT_BANK_TRANSACTION', '*'), ('SCM_RECEIPT_COST', '*'), ('SCM_SETTLEMENT_ADJUSTMENT_LEDGER', '*')]},
    {'file': 'V163__code_scm_cargo_loss_claim.sql', 'merged': True, 'basis': '위와 같음, 공통코드 CM-9 A·CM-13 A', 'codes': True},
 {'file': 'V165__scm_settlement_revenue_sign.sql', 'merged': True, 'basis': '10번이 정함 2026-12-25. 매출 인식 원장의 칸 뜻(반품은 음수, 배송비 줄은 수량 0)을 CHECK로', 'tables': [], 'changes': [('SCM_SETTLEMENT_REVENUE_LEDGER', '*')]},
 {'file': 'V166__scm_settlement_adjustment_request.sql', 'merged': True, 'basis': 'IM-1603 A, IM-1604 A (2026-12-25 14:18 승인: 조정 요청 32칸, 자기 승인 금지, 은행 거래의 방향이 맞을 때만 지급 완료), WC-453 A(운송 손실의 증빙과 승인 뒤 청구)', 'tables': [('stl', 'SCM_SETTLEMENT_ADJUSTMENT_REQUEST')],
  'changes': [('SCM_SETTLEMENT_BANK_TRANSACTION', '*'), ('SCM_CARGO_LOSS_CLAIM', '*')]},
 {'file': 'V167__code_scm_settlement_adjustment_request.sql', 'merged': True, 'basis': 'IM-1603 A, 공통코드 CM-9 A·CM-13 A', 'codes': True},
    # 15번: 2차의 남은 것 (번호 V200~V219는 2번이 줌). V201은 손으로 쓴 파일(저장 결제수단이 비어 있는지 확인), V205는 기준 행이라 여기에 적지 않는다
    {'file': 'V200__prm_budget_reason.sql', 'merged': True, 'basis': 'PM-188 A (2026-12-25 11:26 승인)', 'changes': [('PRM_DISCOUNT_POLICY_BUDGET_LEDGER', 'CK_PRM_DISCOUNT_POLICY_BUDGET_LEDGER_EVENT_REASON')]},
    {'file': 'V202__mbr_saved_payment_method.sql', 'merged': True, 'basis': 'C-319 A (11:18), C-329 A (11:41)', 'changes': [('MBR_SAVED_PAYMENT_METHOD', '*'), ('MBR_SAVED_PAYMENT_METHOD', 'FK_MBR_SAVED_PAYMENT_METHOD_CONSENT_ID'), ('MBR_CONSENT', '*')]},
    {'file': 'V203__mbr_ord_phase2.sql', 'merged': True, 'basis': 'C-318 A, C-320 A~C-322 A, C-327 A, C-328 조건부 A, NS-125 A, OC-390 A, OC-393 A (2026-12-25 승인)',
     'tables': [('cols', x) for x in ('MBR_ACCOUNT_MERGE_HIST', 'MBR_PROFILE_IMAGE', 'MBR_LEGAL_GUARDIAN_CONSENT', 'MBR_MEMBER_ELIGIBILITY')] + [('ord', 'ORD_GUEST_ORDER_DETAIL'), ('ord', 'ORD_ORDER_SUPPLEMENT')]},
    {'file': 'V204__code_mbr_ord_phase2.sql', 'merged': True, 'basis': '위와 같음, 공통코드 CM-9 A·CM-13 A', 'codes': True},
    # V200~V204는 2번과 26번에 넘긴 뒤라 못박는다. V212, V215는 손으로 쓴 파일이라 여기에 적지 않는다
    {'file': 'V211__mbr_merge_evidence.sql', 'merged': True, 'basis': 'C-338 A (2026-12-25 13:03 승인), 확정설계_회원.md 3장', 'changes': [('MBR_ACCOUNT_MERGE_HIST', '*')]},
    {'file': 'V213__pay_withdrawal_forfeiture.sql', 'merged': True, 'basis': 'PYC-244 B (2026-12-25 13:03 승인), 확정설계_결제.md 끝', 'changes': [('PAY_POINT_LEDGER', '*')]},
    {'file': 'V214__code_merge_forfeiture.sql', 'merged': True, 'basis': '위와 같음, 공통코드 CM-9 A·CM-13 A', 'codes': True},
    {'file': 'V215__pay_point_damage_return_fee.sql', 'merged': True, 'basis': 'NS-129 A (2026-12-25 14:08 승인), PYC-247 A (13:51 승인)', 'changes': [('PAY_POINT_LEDGER', '*')]},
 # 8번: 알림 종류 하나(NS-126 A). 값과 문구는 V222(common/sysvals_p2.py). 뒤에 알림 종류를 더하는 파일도 모든 값을 담아야 한다
    {'file': 'V218__comment_sales_stat.sql', 'merged': True, 'basis': 'STB-111 (V42)의 설명 (2번)', 'changes': [('PRD_SKU_SALES_DAILY_STAT', '*')]},
 {'file': 'V221__clm_reason_changed_type.sql', 'merged': True, 'basis': 'NS-126 A (2026-12-25 12:08 승인, docs/db/2차구현/남은답_2차_2026-12-25.md)',
  'changes': [('SYS_NOTIFICATION_TEMPLATE', 'CK_SYS_NOTIFICATION_TEMPLATE_NOTIFICATION_TYPE_CD'), ('SYS_NOTIFICATION_SEND', 'CK_SYS_NOTIFICATION_SEND_NOTIFICATION_TYPE_CD')]},
 # 8번: 배송 사고 승인 요청
 {'file': 'V223__dlv_accident_approval.sql', 'merged': True, 'basis': '배송 DC-281 A (2026-12-25 12:41 승인, docs/db/2차구현/질문_사고승인목록_DC-281.md). DC-282 A(13:03): 31칸', 'tables': [('dlv', 'DLV_ACCIDENT_APPROVAL_REQUEST')]},
 {'file': 'V224__code_dlv_accident_approval.sql', 'merged': True, 'basis': '배송 DC-281 A, DC-282 A, 공통코드 CM-9 A', 'codes': True},
 # 8번: 임직원. 인증 목적 하나를 더하고, 합친 계정이 한도를 넘은 채 주문할 수 있게 1차 주문 표의 검사 하나를 뺀다. 값은 V226(common/sysvals_p2.py)
 {'file': 'V225__employee_email_and_limit.sql', 'merged': True, 'basis': '회원 C-332 A, 주문 OC-394 A (2026-12-25 12:13 승인, docs/db/2차구현/질문_임직원할인.md)',
  'changes': [('SYS_VERIFICATION_CODE', 'CK_SYS_VERIFICATION_CODE_VERIFICATION_PURPOSE_CD'), ('ORD_MEMBER_ORDER_DETAIL', '*')]},
    {'file': 'V231__code_pay_point_damage_return_fee.sql', 'merged': True, 'basis': 'NS-129 A, PYC-247 A, 공통코드 CM-9 A·CM-13 A (V215의 값)', 'codes': True},
    {'file': 'V232__sys_evidence_retention_extension.sql', 'merged': True, 'basis': 'C-343 A (2026-12-25 14:18 승인), 확정설계_회원.md 끝', 'tables': [('sys', 'SYS_EVIDENCE_RETENTION_EXTENSION')]},
    {'file': 'V234__pay_card_deposit_refund.sql', 'merged': True, 'basis': 'PYC-253 A (2026-12-25 14:18 승인), 확정설계_결제.md 끝', 'changes': [('PAY_PAYMENT_REFUND_DETAIL', '*'), ('PAY_PAYMENT_REFUND_DETAIL', 'FK_PAY_PAYMENT_REFUND_DETAIL_TRANSFER_REQUESTED_BY_ADMIN_USER_ID'), ('PAY_PAYMENT_REFUND_DETAIL', 'FK_PAY_PAYMENT_REFUND_DETAIL_TRANSFER_APPROVED_BY_ADMIN_USER_ID'),
        ('PAY_PAYMENT_REFUND_DETAIL', 'FK_PAY_PAYMENT_REFUND_DETAIL_REJECTED_PAYMENT_REFUND_ID'), ('PAY_DEPOSIT_LEDGER', '*'), ('PAY_REFUND_REQUEST', '*'), ('PAY_PAYMENT_REFUND', '*')]},
    {'file': 'V235__code_evidence_card_refund.sql', 'merged': True, 'basis': 'C-343 A, PYC-253 A, 공통코드 CM-9 A·CM-13 A', 'codes': True},
    # 17번: 회원 개인 설정. 원본은 cols/setting.py. V272(기존 회원마다 1행)은 손으로 쓰는 파일이라 여기에 적지 않는다
    {'file': 'V270__mbr_member_setting.sql', 'basis': '회원 C-326 A (사용자 승인 2026-12-25 11:01)', 'tables': [('cols', 'MBR_MEMBER_SETTING')],
     'on_delete': {'FK_MBR_MEMBER_SETTING_LAST_SAVED_PAYMENT_METHOD_ID': 'SET NULL'}},
    {'file': 'V271__code_mbr_member_setting.sql', 'basis': '위와 같음, 공통코드 CM-9 A·CM-13 A', 'codes': True},
    # 17번: 장바구니. SQL은 ord/cart_sql.py. 전시 콘텐츠(3차)와 제휴처(4차)의 FK는 그 표가 생기는 파일에 도구가 넣는다. V275(기준 행)은 여기에 적지 않는다
    {'file': 'V273__ord_cart.sql', 'basis': 'OC-15 B~OC-56 B, OC-251 A, OC-343 A, OC-352 A, OC-389 A (2026-12-25 11:11 승인)', 'tables': [('ord', 'ORD_CART')]},
    {'file': 'V274__code_ord_cart.sql', 'basis': '위와 같음, 공통코드 CM-9 A·CM-13 A', 'codes': True},
    # 9번: 리뷰 적립. 번호는 2번이 준 V276~V119에서 씀. 부모(할인 정책 V61, 적립금 원장 V69는 값 참조)가 먼저 있어야 한다
    {'file': 'V276__prm_review_reward.sql', 'basis': '리뷰 PM-408 A (사용자 승인 2026-12-25 11:26)', 'tables': [('rvw', 'PRM_REVIEW_REWARD')]},
    {'file': 'V277__code_prm_review_reward.sql', 'basis': '위와 같음, 공통코드 CM-9 A·CM-13 A', 'codes': True},
 # 9번: 고객센터의 나머지 4개. V280(기준 행: 첫 약관·처리방침, 권한, 정책값)은 손으로 쓰는 파일이라 여기에 적지 않는다
 {'file': 'V278__clm_applicant_legal_document.sql', 'merged': True, 'basis': '고객센터 CL-221 A, CL-222 A, CL-204 A, CL-206 A (사용자 승인 2026-12-25 11:33)',
  'tables': [('cs', x) for x in ('CLM_INQUIRY_APPLICANT', 'CLM_INQUIRY_LEGAL_REQUEST', 'CLM_ANSWER_TEMPLATE', 'CLM_POLICY_DOCUMENT')],
  'changes': [('CLM_INQUIRY', '*'), ('CLM_INQUIRY_MESSAGE', '*'), ('PRM_REVIEW_MODERATION', 'RIGHTS_REQUEST_INQUIRY_ID'), ('SYS_VERIFICATION_CODE', '*'), ('MBR_EXTERNAL_IDENTITY_LOG', '*'), ('SYS_NOTIFICATION_SEND', 'CK_SYS_NOTIFICATION_SEND_RECIPIENT'), ('SYS_NOTIFICATION_SEND', 'RECIPIENT_TYPE_CD'), ('SYS_NOTIFICATION_SEND', 'CK_SYS_NOTIFICATION_SEND_RECIPIENT_TYPE_CD')]},
 {'file': 'V279__code_clm_applicant_legal_document.sql', 'merged': True, 'basis': '위와 같음, 공통코드 CM-9 A·CM-13 A', 'codes': True},
 # 9번: 매거진·룩북, 검색 사전, 상담 평가와 상품평의 새 칸. V283(기준 행)은 손으로 쓰는 파일이라 여기에 적지 않는다
 {'file': 'V281__prm_content_dictionary_evaluation.sql', 'merged': True, 'basis': '전시 PM-404 B, PM-419 A, 검색-임시 A, 고객센터 CL-224 A, 리뷰 PM-417 B (사용자 승인 2026-12-25 11:33, 11:57), 답글-숨김 조건부 B (12:20)',
  'tables': [('dsp', 'PRM_DISPLAY_CONTENT'), ('dsp', 'PRM_DISPLAY_CONTENT_PRODUCT'), ('dsp', 'PRM_SEARCH_DICTIONARY'), ('cs', 'CLM_INQUIRY_EVALUATION')],
  'changes': [('CLM_INQUIRY_MESSAGE', '*'), ('SYS_PII_ACCESS_LOG', 'CK_SYS_PII_ACCESS_LOG_SUBJECT_TYPE_CD'), ('SYS_PII_ACCESS_LOG_SUBJECT', 'CK_SYS_PII_ACCESS_LOG_SUBJECT_SUBJECT_TYPE_CD'), ('PRM_REVIEW_WRITER_SNAPSHOT', '*'), ('PRM_REVIEW_MODERATION', '*'), ('PRM_REVIEW_REPORT', '*')],
  'stop': [('SELECT 1 FROM PRM_REVIEW_WRITER_SNAPSHOT WHERE WEIGHT_KG_VAL IS NOT NULL', 'Reviews keep no weight. Clear PRM_REVIEW_WRITER_SNAPSHOT.WEIGHT_KG_VAL first'),
           ("SELECT 1 FROM PRM_REVIEW_REPORT r JOIN PRM_REVIEW v ON v.REVIEW_ID = r.REVIEW_ID WHERE r.REPORT_TARGET_CD = 'SELLER_REPLY' AND v.SELLER_REPLIED_AT IS NULL", 'Reply reports without a reply cannot be filled'),
           ("SELECT 1 FROM PRM_REVIEW_REPORT r JOIN PRM_REVIEW v ON v.REVIEW_ID = r.REVIEW_ID WHERE r.REPORT_TARGET_CD = 'SELLER_REPLY' AND r.PROCESSED_BY_ADMIN_USER_ID = v.SELLER_REPLIED_BY_ADMIN_USER_ID", 'A reply report was processed by the reply writer')],
  'fill': {'PRM_REVIEW_MODERATION': "UPDATE PRM_REVIEW_MODERATION SET MODERATION_TARGET_CD = 'MEDIA' WHERE REVIEW_MEDIA_ID IS NOT NULL",
           'PRM_REVIEW_REPORT': "UPDATE PRM_REVIEW_REPORT r JOIN PRM_REVIEW v ON v.REVIEW_ID = r.REVIEW_ID SET r.REPORTED_REPLY_WRITTEN_AT = COALESCE(IF(v.SELLER_REPLY_UPDATED_AT <= r.CREATED_AT, v.SELLER_REPLY_UPDATED_AT, NULL), v.SELLER_REPLIED_AT), r.REPORTED_REPLY_WRITER_ADMIN_USER_ID = v.SELLER_REPLIED_BY_ADMIN_USER_ID WHERE r.REPORT_TARGET_CD = 'SELLER_REPLY'"}},
 {'file': 'V282__code_prm_content_dictionary_evaluation.sql', 'basis': '위와 같음, 공통코드 CM-9 A·CM-13 A', 'codes': True},
 # 9번: 사진 외부 게시 건. V286(기준 행)은 여기에 적지 않는다
 {'file': 'V284__prd_media_usage.sql', 'basis': '상품 PC-405 A (사용자 승인 2026-12-25 11:57), IM-1420 A와 조건 7 (13:03)', 'tables': [('prd', 'PRD_STYLE_MEDIA_USAGE')]},
 {'file': 'V285__code_prd_media_usage.sql', 'basis': '위와 같음, 공통코드 CM-9 A·CM-13 A', 'codes': True},
 # 9번: 연관 상품. 관리자가 고른 것만 저장한다. 19칸은 사용자의 예외 승인 (PC-406 A)
 {'file': 'V287__prd_style_relation.sql', 'basis': '상품 PC-403 A (사용자 승인 2026-12-25 11:57), PC-406 A (19칸 예외)', 'tables': [('prd', 'PRD_STYLE_RELATION')]},
 {'file': 'V288__code_prd_style_relation.sql', 'basis': '위와 같음, 공통코드 CM-9 A·CM-13 A', 'codes': True},
 # 9번: 메인 편성, 전시 메뉴. V292(기준 행)는 여기에 적지 않는다
 {'file': 'V290__prm_main_menu.sql', 'merged': True, 'basis': '전시 PM-199 A, PM-401 A (사용자 승인 2026-12-25 11:33)',
   'tables': [('dsp', 'PRM_DISPLAY_CATEGORY'), ('dsp', 'PRM_DISPLAY_RULE'), ('dsp', 'PRM_DISPLAY_PAGE'), ('dsp', 'PRM_DISPLAY_SECTION'), ('dsp', 'PRM_DISPLAY_SECTION_ITEM')]},
 {'file': 'V291__code_prm_main_menu.sql', 'basis': '위와 같음, 공통코드 CM-9 A·CM-13 A', 'codes': True},
 # 9번: 취향 점수. 개인 설정의 칸 셋(C-407 A)은 아직 합치지 않은 V270이 처음부터 최종 모양으로 만든다. V295(기준 행)는 여기에 적지 않는다
 {'file': 'V293__mbr_preference.sql', 'merged': True, 'basis': '회원 C-404 B (사용자 승인 2026-12-25 11:57), IM-1572 A (12:13), C-407 A와 조건 (14시대)', 'tables': [('cols', 'MBR_PREFERENCE')],
  'changes': [('MBR_CONSENT', '*'), ('CLM_POLICY_DOCUMENT', '*')]},
 {'file': 'V294__code_mbr_preference.sql', 'merged': True, 'basis': '위와 같음, 공통코드 CM-9 A·CM-13 A', 'codes': True},
 # 9번: 원단과 기능성 표시. V298(기준 행)은 여기에 적지 않는다
 {'file': 'V296__prd_fabric_claim.sql', 'merged': True, 'basis': '상품 PC-401 A와 조건 (사용자 승인 2026-12-25 11:33)', 'tables': [('prd', 'PRD_FABRIC'), ('prd', 'PRD_STYLE_FABRIC'), ('prd', 'PRD_STYLE_FUNCTIONAL_CLAIM')]},
 {'file': 'V297__code_prd_fabric_claim.sql', 'basis': '위와 같음, 공통코드 CM-9 A·CM-13 A', 'codes': True},
 # V162 뒤에 원본에서만 바뀐 설명 하나 (17번이 합치다 찾음. 27번의 표)
 {'file': 'V299__comment_scm_bank_matched_table.sql', 'basis': '정산 WC-455 A의 설명', 'changes': [('SCM_SETTLEMENT_BANK_TRANSACTION', 'MATCHED_TABLE_NM')]},
 # 9번: 본인인증을 못 하는 비회원의 개인정보 요구. 법률과 보안 검증 전에는 켜지 않는다. V302(기준 행)는 여기에 적지 않는다
 {'file': 'V300__clm_guest_privacy_alternative.sql', 'merged': True, 'basis': '고객센터 CL-229 A, CL-231 A, CL-232 B와 조건 (사용자 승인 2026-12-25). 법률과 보안 검증 전에는 켜지 않음', 'tables': [],
  'changes': [('CLM_INQUIRY_LEGAL_REQUEST', '*'), ('SYS_VERIFICATION_CODE', '*'), ('SYS_NOTIFICATION_SEND', '*'), ('SYS_NOTIFICATION_TEMPLATE', '*')]},
 {'file': 'V301__code_clm_guest_privacy_alternative.sql', 'merged': True, 'basis': '위와 같음, 공통코드 CM-9 A·CM-13 A', 'codes': True},
 # 9번: 회원 태그와 노출 대상, 검색어 기록. V305(기준 행)는 여기에 적지 않는다
 {'file': 'V303__mbr_tag_search_log.sql', 'basis': '회원 C-401 A, 검색-임시 A와 조건 (사용자 승인 2026-12-25 11:33)', 'tables': [('cols', 'MBR_TAG'), ('cols', 'MBR_MEMBER_TAG'), ('dsp', 'PRM_DISPLAY_TARGET'), ('sys', 'SYS_SEARCH_KEYWORD_LOG')]},
 {'file': 'V304__code_mbr_tag_search_log.sql', 'basis': '위와 같음, 공통코드 CM-9 A·CM-13 A', 'codes': True},
 # 9번: 찜 가격 인하 알림의 칸 3개. V308(기준 행)은 여기에 적지 않는다. 발송 스위치는 N
 {'file': 'V307__mbr_wishlist_price_drop.sql', 'basis': '회원 C-406 조건부 A (사용자 승인 2026-12-25 11:57)', 'changes': [('MBR_WISHLIST_ITEM', '*')]},
    # 17번: 선반 창고 12개. 원본은 10번의 wms/phase4d.py. 선반 이동 기록은 WC-448의 답으로 칸이 늘 수 있어 파일을 나눔. 입고·처분 작업의 새 유일 키 3개는 27번의 V156
    {'file': 'V310__scm_shelf.sql', 'basis': 'WC-401 A~WC-405 A, WC-442 A, WC-427 A (사용자 승인 2026-12-25 11:20, 11:54, 09:57)',
     'tables': [('wms', x) for x in ('SCM_ZONE', 'SCM_SET_WORK_STANDARD', 'SCM_PICKING', 'SCM_PICKING_LINE', 'SCM_RELOCATION', 'SCM_RELOCATION_LINE', 'SCM_STOCKTAKE', 'SCM_STOCKTAKE_LINE', 'SCM_SET_WORK', 'SCM_LOCATION_STOCK', 'SCM_PACK_VERIFICATION')]},
    {'file': 'V311__scm_stock_movement.sql', 'basis': 'WC-401 A, WC-427 A (위와 같음)', 'tables': [('wms', 'SCM_STOCK_MOVEMENT')]},
    {'file': 'V312__code_scm_shelf.sql', 'basis': '위와 같음, 공통코드 CM-9 A·CM-13 A', 'codes': True},
 # 27번: 정산 달 다시 열기와 정산 전 판매의 반품. 원본은 10번의 stl/phase4.py. 계정(V314), 정책값과 값 하나(V319 뒤쪽)는 sou/seed_p4.py가 만든다
 {'file': 'V316__scm_settlement_closing_reopening.sql', 'merged': True, 'basis': 'WC-460 A (2026-12-25 15:31 승인, docs/db/4차재설계/확정_다시열기와결제구분.md 1장)', 'tables': [('stl', 'SCM_SETTLEMENT_CLOSING_REOPENING')], 'changes': [('SCM_SETTLEMENT_MONTHLY_CLOSING', '*')],
  'fill': {'SCM_SETTLEMENT_MONTHLY_CLOSING': "UPDATE SCM_SETTLEMENT_MONTHLY_CLOSING SET CLOSING_VERSION_NO = 1 WHERE SETTLEMENT_CLOSING_STATUS_CD <> 'OPEN'"}},
 {'file': 'V317__scm_settlement_pre_opening_return.sql', 'merged': True, 'basis': 'WC-461 A (2026-12-25 15:31 승인, 같은 문서 2장), 부가세 끝수와 원래 연월의 설명은 WC-459 B', 'changes': [('SCM_SETTLEMENT_REVENUE_LEDGER', '*'), ('SCM_SETTLEMENT_BANK_TRANSACTION', '*')]},   # 은행 거래는 설명만
 {'file': 'V318__pay_pg_environment.sql', 'basis': 'WC-462 A (2026-12-25 15:31 승인, docs/db/4차재설계/확정_다시열기와결제구분.md 3장). 20번의 서버와 같은 판에만 넣는다', 'changes': [('PAY_PAYMENT_PROCESSING', '*')],
  'stop': [("SELECT 1 FROM PAY_PAYMENT_PROCESSING WHERE PG_RECEIPT_URL <> '' AND PG_RECEIPT_URL NOT LIKE 'https://fake-pg.local/%'", 'Some payments have receipt addresses that need checking before they can be classified')],
  'fill': {'PAY_PAYMENT_PROCESSING': "UPDATE PAY_PAYMENT_PROCESSING SET PG_ENVIRONMENT_CD = 'FAKE'"}},
 {'file': 'V319__code_scm_settlement_closing_reopening.sql', 'merged': True, 'basis': 'WC-460 A, WC-461 A, 공통코드 CM-9 A·CM-13 A', 'codes': True, 'later': ['PAY_PAYMENT_PROCESSING']},
 {'file': 'V320__code_pay_pg_environment.sql', 'basis': 'WC-462 A, 공통코드 CM-9 A·CM-13 A', 'codes': True},
 # 27번: 판매 후 환불 상세와 조정의 상대 계정. 원본은 10번의 clm/post_sale_refund.py, stl/phase4.py. V324는 2번의 10년 삭제, V325(정책값과 계정)는 sou/seed_p4.py
 # V321은 1차 표에 키를 더해 큰 DB에서 오래 걸릴 수 있으므로 혼자 둔다. 실패하면 이 파일만 다시 돌린다
 {'file': 'V321__dlv_shipment_request_item_order_key.sql', 'basis': 'WC-471 A (2026-12-25 16:13 승인, docs/db/4차재설계/확정_반품금액상세.md)', 'changes': [('DLV_SHIPMENT_REQUEST_ITEM', '*')]},
 {'file': 'V322__clm_post_sale_refund_detail.sql', 'basis': 'WC-466 A~WC-471 A (2026-12-25 15:48, 16:06, 16:13 승인, docs/db/4차재설계/확정_반품금액상세.md)', 'tables': [('clm', 'CLM_POST_SALE_REFUND_DETAIL')], 'changes': [('SCM_SETTLEMENT_REVENUE_LEDGER', '*')]},
 {'file': 'V323__code_clm_post_sale_refund_detail.sql', 'basis': 'WC-466 A, WC-468 A, WC-469 A, 공통코드 CM-9 A·CM-13 A', 'codes': True},
 {'file': 'V326__scm_settlement_adjustment_counter_account.sql', 'basis': 'WC-472 A (2026-12-25 16:13 승인)', 'changes': [('SCM_SETTLEMENT_ADJUSTMENT_LEDGER', '*'), ('SCM_SETTLEMENT_ADJUSTMENT_REQUEST', '*')],
  'stop': [('SELECT 1 FROM SCM_SETTLEMENT_ADJUSTMENT_LEDGER', 'Adjustment rows need a counter account chosen by finance first'), ('SELECT 1 FROM SCM_SETTLEMENT_ADJUSTMENT_REQUEST', 'Adjustment requests need a counter account chosen by finance first')]},   # 이미 있는 줄의 상대 계정은 짐작해 채우지 않는다
 {'file': 'V327__scm_settlement_accounting_policy_version.sql', 'basis': 'WC-474 A (2026-12-25 16:20 승인, 칸 3개는 16:23 확인)', 'changes': [('SCM_SETTLEMENT_MONTHLY_CLOSING', '*'), ('SCM_SETTLEMENT_CLOSING_REOPENING', '*')],
  'stop': [("SELECT 1 FROM SCM_SETTLEMENT_MONTHLY_CLOSING WHERE SETTLEMENT_CLOSING_STATUS_CD <> 'OPEN'", 'Closed months need the accounting policy version they were made with'), ('SELECT 1 FROM SCM_SETTLEMENT_CLOSING_REOPENING', 'Reopening rows need the accounting policy version of the closed amounts')]},   # 이미 마감한 달의 기준은 짐작해 채우지 않는다
 # 27번: 31번의 독립 시험(51758143022)이 찾은 것. 검사만 다시 건다. V329는 1차 표라 큰 DB에서 오래 걸릴 수 있어 혼자 둔다
 {'file': 'V328__strict_format_checks.sql', 'basis': '형식 검사가 끝 줄바꿈을, 값 목록이 뒤 빈칸을 지나게 하던 결함 (31번 2026-12-25, 1번 지시, STB-137). 새 규칙이 아니라 이미 승인된 검사의 뜻대로', 'changes': [('DLV_REMOTE_AREA_POSTCODE', '*'), ('DLV_PICKUP_REQUEST', '*'), ('DLV_PICKUP', '*'), ('PRM_CAMPAIGN', '*'), ('PRM_DISCOUNT_POLICY', '*'), ('PRM_DISCOUNT_POLICY_RULE', '*'), ('PRM_COUPON_PACK', '*'), ('PAY_DEPOSIT_PAYOUT_REQUEST', '*'), ('SCM_FREEBIE_ITEM', '*'), ('INV_FREEBIE_MONTHLY_SNAPSHOT', '*'), ('INV_SAFETY_STOCK_HIST', '*'), ('INV_MONTHLY_CLOSING', '*'), ('CLM_INQUIRY', '*'), ('PRM_EXHIBITION', '*'), ('PRM_NOTICE', '*'), ('SCM_PURCHASE_ORDER', '*'), ('SCM_RECEIPT', '*'), ('SCM_RECEIPT_LINE', '*'), ('SCM_STOCK_LOT', '*'), ('SCM_RECEIPT_INSPECTION', '*'), ('SCM_VENDOR_RETURN', '*'), ('SCM_DISPOSAL_WORK', '*'), ('SCM_SUPPLIER_PAYMENT', '*'), ('SCM_PURCHASE_LEDGER', '*'), ('SCM_MATERIAL', '*'), ('SCM_SUPPLY_ITEM', '*'), ('INV_SUPPLY_LEDGER', '*'), ('INV_SUPPLY_MONTHLY_SNAPSHOT', '*'), ('SCM_SUPPLIER_BANK_ACCOUNT', '*'), ('SCM_SETTLEMENT_AFFILIATE', '*'), ('SCM_SETTLEMENT_EXTERNAL_FILE', '*'), ('SCM_SETTLEMENT_PG_FEE_CONTRACT', '*'), ('SCM_SETTLEMENT_PG_PAYOUT', '*'), ('SCM_SETTLEMENT_PG_TRANSACTION', '*'), ('SCM_SETTLEMENT_FREIGHT_COST_ALLOCATION', '*'), ('SCM_SETTLEMENT_EXTERNAL_FILE_LINE', '*'), ('SCM_SETTLEMENT_BANK_TRANSACTION', '*'), ('SCM_SETTLEMENT_RECONCILIATION_RUN', '*'), ('SCM_SETTLEMENT_RECONCILIATION_DIFFERENCE', '*'), ('SCM_SETTLEMENT_ITEM_MONTHLY_COST', '*'), ('SCM_SETTLEMENT_MONTHLY_REVENUE', '*'), ('SCM_SETTLEMENT_MONTHLY_BALANCE', '*'), ('SCM_SETTLEMENT_MONTHLY_VAT', '*'), ('SCM_SETTLEMENT_JOURNAL_SUMMARY', '*'), ('SCM_SETTLEMENT_AFFILIATE_PAYOUT', '*'), ('SCM_SETTLEMENT_OPENING_BALANCE', '*'), ('SCM_CARGO_LOSS_CLAIM', '*')]},
 {'file': 'V329__strict_format_checks_pay_payment_refund_detail.sql', 'basis': '위와 같음', 'changes': [('PAY_PAYMENT_REFUND_DETAIL', '*')]},
 # 15번: 임직원 자격 종료
 {'file': 'V330__mbr_employee_eligibility_termination.sql', 'merged': True, 'basis': '회원 C-351 A, NS-132 A (사용자 승인 2026-12-25 15:13), 확정설계_회원.md 끝', 'tables': [('cols', 'MBR_EMPLOYEE_ELIGIBILITY_TERMINATION')],
  'changes': [('MBR_CONSENT', '*'), ('CLM_POLICY_DOCUMENT', '*'), ('ORD_ORDER', '*')]},
 {'file': 'V331__code_employee_eligibility_termination.sql', 'merged': True, 'basis': '위와 같음, 공통코드 CM-9 A·CM-13 A', 'codes': True},
 # 27번: V328과 같은 일. 3차 표라 V170~V313 뒤에 둔다
 {'file': 'V335__strict_format_checks_phase3_tables.sql', 'basis': 'V328과 같음', 'changes': [('CLM_ANSWER_TEMPLATE', '*'), ('CLM_POLICY_DOCUMENT', 'CK_CLM_POLICY_DOCUMENT_DOCUMENT_VER'), ('PRM_DISPLAY_CONTENT', '*'), ('PRM_DISPLAY_CATEGORY', '*'), ('PRM_DISPLAY_PAGE', '*'), ('PRM_DISPLAY_SECTION', '*'), ('PRM_DISPLAY_SECTION_ITEM', '*'), ('PRD_STYLE_FABRIC', '*')]},
]

# 손으로 쓴 기준 행 파일이 넣는 행 가운데 testdata/rows.py에도 있는 것: {테이블: 행을 받아 참·거짓을 주는 함수}
# 여기에 적지 않으면 테스트 데이터가 같은 행을 또 넣어 중복 오류가 난다. 배치 작업·권한처럼 1차 시드가 모든 행을 맡는 테이블은 적지 않아도 된다(seed.py SEED)
SEEDED = {
}

# 1차 시드가 넣은 행을 뒤 V 파일이 고친 칸: {테이블: {칸: 고친 뒤 값, None은 NULL}}. verify_next.py가 시드 행을 테스트 행과 견줄 때 이 값으로 본다
CHANGED_SEED = {
    'MBR_GRADE': {'GRADE_COUPON_PACK_ID': None, 'BIRTHDAY_COUPON_DISCOUNT_POLICY_ID': None, 'UPDATED_BY_TYPE_CD': 'SYSTEM', 'UPDATED_BY': 'FLYWAY'},  # V60 (쿠폰-2 A)
}
