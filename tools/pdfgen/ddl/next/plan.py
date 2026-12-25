# 2~4차 V 파일 목록 (Flyway 번호는 2번 세션이 준다. 2차 V50~89, 3차 V90~129와 V180~199, 4차 V130~169)
# 파일 하나 = 함께 승인받아 함께 만드는 테이블 묶음. 위에서 아래로, 번호 순서로 적는다.
#   file    : V 파일 이름
#   basis   : 사용자가 승인한 결정 번호. 비어 있으면 만들지 않고 멈춘다
#   tables  : [(단일 출처 폴더, 테이블), ...]  부모를 먼저
#   changes : 이미 있는 테이블(1차, 앞 파일)에서 이 파일이 바꿀 것 [(테이블, 칸·제약·인덱스 이름), ...]. 이름 대신 '*'면 그 테이블의 바뀐 것 모두
#   merged  : True면 next에 합친 파일. 다시 만들지 않고 db/migration의 파일을 그대로 읽는다. 뒤에 바뀐 것은 새 번호 파일의 changes에 적는다
#   codes   : True면 공통코드 파일. 앞 번호까지 만든 테이블이 쓰는 그룹·값·사용 칸 가운데 아직 없는 것을 넣는다 (tables·changes와 함께 쓰지 않는다)
# FK는 적지 않는다. 자식과 부모가 모두 생기는 첫 파일에 도구가 넣는다(1차 표가 기다리던 FK도).
UNITS = [
 {'file': 'V50__dlv_phase2.sql', 'merged': True, 'basis': '배송 DC-237 A~DC-266 A (2026-12-24 승인, docs/db/2차재설계/확정설계_배송.md)',
  'tables': [('dlv', x) for x in ('DLV_COURIER_RATE', 'DLV_REMOTE_AREA_POSTCODE', 'DLV_PICKUP_REQUEST', 'DLV_PICKUP_REQUEST_ITEM', 'DLV_PICKUP', 'DLV_PICKUP_WAYBILL', 'DLV_PICKUP_WAYBILL_ACCIDENT', 'DLV_PICKUP_WAYBILL_ITEM',
                                  'DLV_WAYBILL_ACCIDENT', 'DLV_PICKUP_STATUS_HIST', 'DLV_SHIPMENT_TRACKING_EVENT', 'DLV_PICKUP_TRACKING_EVENT', 'DLV_COURIER_INTERFACE_LOG')]},
 {'file': 'V51__code_dlv_phase2.sql', 'merged': True, 'basis': '배송 DC-237 A~DC-266 A (2026-12-24 승인), 공통코드 CM-9 A·CM-13 A', 'codes': True},
 # V57(사고의 정책값·대상 값, 회수 목표 일수)은 dlv/sysvals_p2.py가 만드는 기준 행 파일이라 여기에 적지 않는다
 {'file': 'V58__dlv_pickup_target_comment.sql', 'basis': '배송 DC-272 A (2026-12-25 승인, docs/db/2차구현/질문_회수목표일_DC-272.md)',
  'changes': [('DLV_PICKUP_REQUEST', 'INTERNAL_PICKUP_TARGET_DT')]},
    # 15번: 마케팅·전시 12개와 회원 2개. V60(등급 쿠폰 칸 비우기)과 V67(기준 행)은 손으로 쓰는 파일이라 여기에 적지 않는다
    {'file': 'V61__prm_policy.sql', 'basis': 'PM-154 A, PM-159 A~PM-161 A, PM-163, PM-164 A, PM-168 A~PM-170 A',
     'tables': [('prm', 'PRM_CAMPAIGN'), ('prm', 'PRM_DISCOUNT_POLICY'), ('prm', 'PRM_DISCOUNT_POLICY_RULE')]},
    {'file': 'V62__prm_policy_detail.sql', 'basis': 'PM-155 B, PM-157 A, PM-163~PM-169 A, PM-172 A, PM-174 A, PM-175 A, PM-177 A, PM-178 A, PM-186 A',
     'tables': [('prm', 'PRM_DISCOUNT_POLICY_TARGET'), ('prm', 'PRM_DISCOUNT_POLICY_APPROVAL_HIST'), ('prm', 'PRM_DISCOUNT_POLICY_BUDGET_LEDGER'),
                ('prm', 'PRM_DISCOUNT_POLICY_DAILY_STAT'), ('prm', 'PRM_DISCOUNT_POLICY_DAILY_STAT_CHANGE')]},
    {'file': 'V63__prm_coupon.sql', 'basis': 'PM-176 A, PM-179 A~PM-185 A',
     'tables': [('prm', 'PRM_COUPON_PACK'), ('prm', 'PRM_COUPON_PACK_ITEM'), ('prm', 'PRM_MEMBER_COUPON'), ('prm', 'PRM_MEMBER_COUPON_HIST')]},
    {'file': 'V64__mbr_phase2.sql', 'basis': 'C-312 A~C-315 A',
     'tables': [('cols', 'MBR_EMPLOYEE_ANNUAL_DISCOUNT_LIMIT'), ('cols', 'MBR_SANCTION')]},
    {'file': 'V65__prm_sys_values.sql', 'basis': 'PM-170 A, PM-181 A (재사용 금지 번호 유형 2개)',
     'changes': [('SYS_RETIRED_KEY', 'CK_SYS_RETIRED_KEY_RETIRED_KEY_TYPE_CD')]},
    {'file': 'V66__code_prm_mbr_phase2.sql', 'basis': 'PM-154 A~PM-186 A, C-312 A~C-315 A, 공통코드 CM-9 A·CM-13 A', 'codes': True},
 # 8번: 08:14 답 가운데 표가 바뀌는 것. 기준 행은 V79(dlv/sysvals_p2b.py가 만든다)
 {'file': 'V78__dlv_pickup_accept_rules.sql', 'basis': '배송 DC-269 A (2026-12-25 승인, docs/db/2차재설계/확정설계_배송.md 28장)',
  'changes': [('DLV_PICKUP_WAYBILL', 'CK_DLV_PICKUP_WAYBILL_PICKED_UP_AT'), ('DLV_PICKUP_WAYBILL', 'EXPECTED_DELIVERY_DT')]},
 {'file': 'V80__clm_courier_lost_qty.sql', 'basis': '클레임 CL-217 A, CL-219 A, CL-220 A, 이름 NS-120 A (2026-12-25 승인, docs/db/2차구현/질문_회수분실환불_CL-219.md)',
  'changes': [('CLM_CLAIM', 'CK_CLM_CLAIM_SHIPPING_FEE_WAIVER_REASON_CD'), ('CLM_CLAIM_ITEM', 'CONFIRMED_COURIER_LOST_QTY'),
              ('CLM_CLAIM_ITEM', 'CK_CLM_CLAIM_ITEM_CONFIRMED_COURIER_LOST_QTY'), ('CLM_CLAIM_ITEM', 'CK_CLM_CLAIM_ITEM_INSPECTION')]},
 {'file': 'V81__code_clm_waiver_reason.sql', 'basis': '클레임 CL-217 A, 이름 NS-120 A (2026-12-25 승인), 공통코드 CM-9 A', 'codes': True},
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
    # 17번: 회원 개인 설정. 원본은 cols/setting.py. V108(기존 회원마다 1행)은 손으로 쓰는 파일이라 여기에 적지 않는다
    {'file': 'V106__mbr_member_setting.sql', 'merged': True, 'basis': '회원 C-326 A (사용자 승인 2026-12-25 11:01)', 'tables': [('cols', 'MBR_MEMBER_SETTING')],
     'on_delete': {'FK_MBR_MEMBER_SETTING_LAST_SAVED_PAYMENT_METHOD_ID': 'SET NULL'}},
    {'file': 'V107__code_mbr_member_setting.sql', 'merged': True, 'basis': '위와 같음, 공통코드 CM-9 A·CM-13 A', 'codes': True},
    # 17번: 장바구니. SQL은 ord/cart_sql.py. 전시 콘텐츠(3차)와 제휴처(4차)의 FK는 그 표가 생기는 파일에 도구가 넣는다. V111(기준 행)은 여기에 적지 않는다
    {'file': 'V109__ord_cart.sql', 'merged': True, 'basis': 'OC-15 B~OC-56 B, OC-251 A, OC-343 A, OC-352 A, OC-389 A (2026-12-25 11:11 승인)', 'tables': [('ord', 'ORD_CART')]},
    {'file': 'V110__code_ord_cart.sql', 'merged': True, 'basis': '위와 같음, 공통코드 CM-9 A·CM-13 A', 'codes': True},
    # 9번: 리뷰 적립. 번호는 2번이 준 V112~V119에서 씀. 부모(할인 정책 V61, 적립금 원장 V69는 값 참조)가 먼저 있어야 한다
    {'file': 'V112__prm_review_reward.sql', 'merged': True, 'basis': '리뷰 PM-408 A (사용자 승인 2026-12-25 11:26)', 'tables': [('rvw', 'PRM_REVIEW_REWARD')]},
    {'file': 'V113__code_prm_review_reward.sql', 'merged': True, 'basis': '위와 같음, 공통코드 CM-9 A·CM-13 A', 'codes': True},
 # 9번: 고객센터의 나머지 4개. V116(기준 행: 첫 약관·처리방침, 권한, 정책값)은 손으로 쓰는 파일이라 여기에 적지 않는다
 {'file': 'V114__clm_applicant_legal_document.sql', 'merged': True, 'basis': '고객센터 CL-221 A, CL-222 A, CL-204 A, CL-206 A (사용자 승인 2026-12-25 11:33)',
  'tables': [('cs', x) for x in ('CLM_INQUIRY_APPLICANT', 'CLM_INQUIRY_LEGAL_REQUEST', 'CLM_ANSWER_TEMPLATE', 'CLM_POLICY_DOCUMENT')],
  'changes': [('CLM_INQUIRY', '*'), ('CLM_INQUIRY_MESSAGE', '*'), ('PRM_REVIEW_MODERATION', 'RIGHTS_REQUEST_INQUIRY_ID'), ('SYS_VERIFICATION_CODE', '*'), ('MBR_EXTERNAL_IDENTITY_LOG', '*'), ('ORD_CART', 'RESTOCK_REQUESTED_YN'), ('SYS_NOTIFICATION_SEND', 'CK_SYS_NOTIFICATION_SEND_RECIPIENT'), ('SYS_NOTIFICATION_SEND', 'RECIPIENT_TYPE_CD'), ('SYS_NOTIFICATION_SEND', 'CK_SYS_NOTIFICATION_SEND_RECIPIENT_TYPE_CD')]},
 {'file': 'V115__code_clm_applicant_legal_document.sql', 'merged': True, 'basis': '위와 같음, 공통코드 CM-9 A·CM-13 A', 'codes': True},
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
    {'file': 'V136__scm_production_import.sql', 'basis': 'WC-409 A, WC-413 A, WC-414 A, WC-415 A, WC-427 A, WC-429 수정 A (2026-12-25 09:47 승인)',
     'tables': [('sou', x) for x in ('SCM_EXCHANGE_RATE', 'SCM_SEASON_PLAN', 'SCM_STYLE_TARGET_COST', 'SCM_PRODUCTION_PLAN', 'SCM_CARGO_SHIPMENT', 'SCM_CARGO_SHIPMENT_ITEM', 'SCM_LANDED_COST_CHARGE', 'SCM_DELIVERY_CONFIRMATION', 'SCM_FACTORY_INSPECTION', 'SCM_PRODUCTION_SCHEDULE', 'SCM_COLOR_SWATCH')],
     'changes': [(x, '*') for x in ('SCM_PURCHASE_ORDER', 'SCM_PURCHASE_ORDER_LINE', 'SCM_PURCHASE_ORDER_CHANGE', 'SCM_RECEIPT_COST', 'SCM_SUPPLIER_PAYMENT', 'SCM_PURCHASE_LEDGER')]},  # 발주 단위·환산 수량·혼용률 버전 (WC-416 A, WC-430 A)
    {'file': 'V137__code_scm_production_import.sql', 'basis': '위와 같음, 공통코드 CM-9 A·CM-13 A', 'codes': True},
    # 부자재 마스터와 운영자재. 원본은 10번의 sou/phase4d.py, wms/phase4c.py, inv/phase4.py. 창고 이동(IC-603)은 답 대기라 없음. 자재 명세·단가·원장·현재고·로트 판정은 3차 원단 표 뒤
    {'file': 'V139__scm_supply.sql', 'basis': 'WC-415 A, WC-416 A, WC-427 A, IC-601 A, IC-602 A (2026-12-25 09:47 승인)',
     'tables': [('sou', 'SCM_MATERIAL'), ('wms', 'SCM_SUPPLY_ITEM'), ('inv', 'INV_SUPPLY_STOCK'), ('inv', 'INV_SUPPLY_LEDGER'), ('inv', 'INV_SUPPLY_MONTHLY_SNAPSHOT')]},
    {'file': 'V140__code_scm_supply.sql', 'basis': '위와 같음, 공통코드 CM-9 A·CM-13 A', 'codes': True},
    # 27번: 하도급 감액 서면을 승인할 때 적는 칸 3개. 앞 파일과 따로 넣고 뺄 수 있게 나눔
    {'file': 'V150__scm_vendor_return_deduction_notice.sql', 'basis': 'WC-262 A (하도급 감액은 서면을 미리 줌)',
     'changes': [('SCM_VENDOR_RETURN', '*')]},
 # 9번: 매거진·룩북, 검색 사전, 상담 평가와 상품평의 새 칸. V183(기준 행)은 손으로 쓰는 파일이라 여기에 적지 않는다
 {'file': 'V181__prm_content_dictionary_evaluation.sql', 'basis': '전시 PM-404 B, PM-419 A, 검색-임시 A, 고객센터 CL-224 A, 리뷰 PM-417 B (사용자 승인 2026-12-25 11:33, 11:57), 답글-숨김 조건부 B (12:20)',
  'tables': [('dsp', 'PRM_DISPLAY_CONTENT'), ('dsp', 'PRM_DISPLAY_CONTENT_PRODUCT'), ('dsp', 'PRM_SEARCH_DICTIONARY'), ('cs', 'CLM_INQUIRY_EVALUATION')],
  'changes': [('CLM_INQUIRY_MESSAGE', '*'), ('SYS_PII_ACCESS_LOG', 'CK_SYS_PII_ACCESS_LOG_SUBJECT_TYPE_CD'), ('SYS_PII_ACCESS_LOG_SUBJECT', 'CK_SYS_PII_ACCESS_LOG_SUBJECT_SUBJECT_TYPE_CD'), ('MBR_EXTERNAL_IDENTITY_LOG', 'CK_MBR_EXTERNAL_IDENTITY_LOG_VERIFICATION_PURPOSE_CD'), ('PRM_REVIEW_WRITER_SNAPSHOT', '*'), ('PRM_REVIEW_MODERATION', '*'), ('PRM_REVIEW_REPORT', '*')],
  'stop': [('SELECT 1 FROM PRM_REVIEW_WRITER_SNAPSHOT WHERE WEIGHT_KG_VAL IS NOT NULL', 'Reviews keep no weight. Clear PRM_REVIEW_WRITER_SNAPSHOT.WEIGHT_KG_VAL first'),
           ("SELECT 1 FROM PRM_REVIEW_REPORT r JOIN PRM_REVIEW v ON v.REVIEW_ID = r.REVIEW_ID WHERE r.REPORT_TARGET_CD = 'SELLER_REPLY' AND v.SELLER_REPLIED_AT IS NULL", 'Reply reports without a reply cannot be filled'),
           ("SELECT 1 FROM PRM_REVIEW_REPORT r JOIN PRM_REVIEW v ON v.REVIEW_ID = r.REVIEW_ID WHERE r.REPORT_TARGET_CD = 'SELLER_REPLY' AND r.PROCESSED_BY_ADMIN_USER_ID = v.SELLER_REPLIED_BY_ADMIN_USER_ID", 'A reply report was processed by the reply writer')],
  'fill': {'PRM_REVIEW_MODERATION': "UPDATE PRM_REVIEW_MODERATION SET MODERATION_TARGET_CD = 'MEDIA' WHERE REVIEW_MEDIA_ID IS NOT NULL",
           'PRM_REVIEW_REPORT': "UPDATE PRM_REVIEW_REPORT r JOIN PRM_REVIEW v ON v.REVIEW_ID = r.REVIEW_ID SET r.REPORTED_REPLY_WRITTEN_AT = COALESCE(IF(v.SELLER_REPLY_UPDATED_AT <= r.CREATED_AT, v.SELLER_REPLY_UPDATED_AT, NULL), v.SELLER_REPLIED_AT), r.REPORTED_REPLY_WRITER_ADMIN_USER_ID = v.SELLER_REPLIED_BY_ADMIN_USER_ID WHERE r.REPORT_TARGET_CD = 'SELLER_REPLY'"}},
 {'file': 'V182__code_prm_content_dictionary_evaluation.sql', 'basis': '위와 같음, 공통코드 CM-9 A·CM-13 A', 'codes': True},
 # 9번: 사진 외부 게시 건. V186(기준 행)은 여기에 적지 않는다
 {'file': 'V184__prd_media_usage.sql', 'basis': '상품 PC-405 A (사용자 승인 2026-12-25 11:57), IM-1420 A와 조건 7 (13:03)', 'tables': [('prd', 'PRD_STYLE_MEDIA_USAGE')]},
 {'file': 'V185__code_prd_media_usage.sql', 'basis': '위와 같음, 공통코드 CM-9 A·CM-13 A', 'codes': True},
 # 9번: 연관 상품. 관리자가 고른 것만 저장한다. 19칸은 사용자의 예외 승인 (PC-406 A)
 {'file': 'V187__prd_style_relation.sql', 'basis': '상품 PC-403 A (사용자 승인 2026-12-25 11:57), PC-406 A (19칸 예외)', 'tables': [('prd', 'PRD_STYLE_RELATION')]},
 {'file': 'V188__code_prd_style_relation.sql', 'basis': '위와 같음, 공통코드 CM-9 A·CM-13 A', 'codes': True},
 # 9번: 메인 편성, 전시 메뉴. V192(기준 행)는 여기에 적지 않는다
 {'file': 'V190__prm_main_menu.sql', 'basis': '전시 PM-199 A, PM-401 A (사용자 승인 2026-12-25 11:33)',
   'tables': [('dsp', 'PRM_DISPLAY_CATEGORY'), ('dsp', 'PRM_DISPLAY_RULE'), ('dsp', 'PRM_DISPLAY_PAGE'), ('dsp', 'PRM_DISPLAY_SECTION'), ('dsp', 'PRM_DISPLAY_SECTION_ITEM')]},
 {'file': 'V191__code_prm_main_menu.sql', 'basis': '위와 같음, 공통코드 CM-9 A·CM-13 A', 'codes': True},
]

# 손으로 쓴 기준 행 파일이 넣는 행 가운데 testdata/rows.py에도 있는 것: {테이블: 행을 받아 참·거짓을 주는 함수}
# 여기에 적지 않으면 테스트 데이터가 같은 행을 또 넣어 중복 오류가 난다. 배치 작업·권한처럼 1차 시드가 모든 행을 맡는 테이블은 적지 않아도 된다(seed.py SEED)
SEEDED = {
}

# 1차 시드가 넣은 행을 뒤 V 파일이 고친 칸: {테이블: {칸: 고친 뒤 값, None은 NULL}}. verify_next.py가 시드 행을 테스트 행과 견줄 때 이 값으로 본다
CHANGED_SEED = {
    'MBR_GRADE': {'GRADE_COUPON_PACK_ID': None, 'BIRTHDAY_COUPON_DISCOUNT_POLICY_ID': None, 'UPDATED_BY_TYPE_CD': 'SYSTEM', 'UPDATED_BY': 'FLYWAY'},  # V60 (쿠폰-2 A)
}
