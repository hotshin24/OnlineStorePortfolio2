"""2차 기준값 21개의 단일 출처 (NS-127 A 16개, NS-130 A 3개, 2026-12-25 승인). 여러 도메인의 정책 그룹에 더하는 값이라 한 곳에 둔다.
번호 106621~106639는 2번이 나눔(106621~106660). ddl/codes.py의 policies()가 읽어 정책값 목록과 V 파일에 넣는다. 허용 범위와 화면 수정 금지는 util/policy_range.py"""
# (그룹, 키, 한글, 영문, 값, 단위, 설명, 근거, 쓰는 테이블)
V = [
 ('MEMBER_POLICY', 'EMPLOYEE_DISCOUNT_RATE', '임직원 할인율', 'Employee Discount Rate', '30', 'PERCENT', '새 주문부터. 주문할 때 할인액을 주문에 저장하므로 바꿔도 이미 있는 주문은 그대로다', '주문 PM-204 A, NS-127 A', 'MBR_EMPLOYEE_ANNUAL_DISCOUNT_LIMIT'),
 ('MEMBER_POLICY', 'EMPLOYEE_ANNUAL_DISCOUNT_LIMIT_AMT', '임직원 연간 할인 한도', 'Employee Annual Discount Limit', '2000000', 'KRW', '그해 한도 행을 만들 때 복사한다. 이미 만든 사람은 관리자가 조정한다', '회원 C-331 A, NS-127 A', 'MBR_EMPLOYEE_ANNUAL_DISCOUNT_LIMIT'),
 ('MEMBER_POLICY', 'EMPLOYEE_TAX_FREE_RATE', '임직원 할인 비과세 비율', 'Employee Discount Tax-Free Rate', '20', 'PERCENT', '법이 정한 값이라 법이 바뀔 때만 고친다. 시가의 이 비율과 비과세 금액 가운데 큰 쪽까지 비과세 (세무 확인 필요)', '회원 C-331 A, NS-127 A', 'MBR_EMPLOYEE_ANNUAL_DISCOUNT_LIMIT'),
 ('MEMBER_POLICY', 'EMPLOYEE_TAX_FREE_LIMIT_AMT', '임직원 할인 비과세 금액', 'Employee Discount Tax-Free Amount', '2400000', 'KRW', '법이 정한 값이라 법이 바뀔 때만 고친다 (세무 확인 필요)', '회원 C-331 A, NS-127 A', 'MBR_EMPLOYEE_ANNUAL_DISCOUNT_LIMIT'),
 ('MEMBER_POLICY', 'EMPLOYEE_REVERIFICATION_ALERT_DAYS', '임직원 재인증 알림 일수', 'Employee Reverification Alert Days', '14', 'DAY', '재인증 기한 이 일수 전에 알린다', '회원 C-334 A, NS-127 A', 'MBR_MEMBER_ELIGIBILITY'),
 ('MEMBER_POLICY', 'RETURN_ABUSE_PERIOD_DAYS', '반품 남용 검토 기간', 'Return Abuse Review Period Days', '180', 'DAY', '최근 이 일수 동안의 반품을 센다', '공통코드 CM-58 A, NS-127 A', 'MBR_SANCTION'),
 ('MEMBER_POLICY', 'RETURN_ABUSE_MIN_ITEM_COUNT', '반품 남용 검토 최소 상품 수', 'Return Abuse Review Minimum Item Count', '10', 'COUNT', '구매한 상품이 이보다 적으면 반품률을 보이지 않는다', '공통코드 CM-58 A, NS-127 A', 'MBR_SANCTION'),
 ('MEMBER_POLICY', 'PROFILE_IMAGE_APPEAL_DUE_DAYS', '프로필 이미지 이의 신청 기한', 'Profile Image Appeal Due Days', '30', 'DAY', '반려한 날부터 이의를 받는 일수', '회원 C-328 A, NS-127 A', 'MBR_PROFILE_IMAGE'),
 ('MEMBER_POLICY', 'PROFILE_IMAGE_REVIEW_DUE_DAYS', '프로필 이미지 이의 심사 목표', 'Profile Image Review Due Days', '14', 'DAY', '이의를 받은 날부터 심사를 끝낼 목표 일수. 넘기면 알린다', '회원 C-328 A, NS-127 A', 'MBR_PROFILE_IMAGE'),
 ('MEMBER_POLICY', 'PROFILE_IMAGE_REJECTED_RETENTION_PERIOD', '반려한 프로필 이미지 최대 보관 기간', 'Rejected Profile Image Retention Period', '60', 'DAY', '이의와 심사가 끝나지 않아도 이 일수가 지나면 파일을 지운다', '회원 C-328 A, NS-127 A', 'MBR_PROFILE_IMAGE'),
 ('DELIVERY_POLICY', 'PICKUP_COUNT_DUE_BUSINESS_DAYS', '도착한 회수 박스를 세는 목표 (영업일)', 'Pickup Count Due Business Days', '1', 'DAY', '영업일 수. 도착한 날부터 세며 넘기면 알린다', '배송 DC-246 A, NS-127 A', 'DLV_PICKUP_WAYBILL'),
 ('DELIVERY_POLICY', 'REMOTE_AREA_RECHECK_DAYS', '도서산간 기준 재확인 주기', 'Remote Area Recheck Days', '180', 'DAY', '확인한 날부터 이 일수가 지난 기준을 다시 확인하라고 알린다', '배송 DC-255 A, NS-127 A', 'DLV_REMOTE_AREA_POSTCODE'),
 ('CLAIM_POLICY', 'CLAIM_PICKUP_EXPIRY_NOTICE_DAYS', '회수 만료 전 안내 일수', 'Claim Pickup Expiry Notice Days', '3', 'DAY', '회수 기한 이 일수 전에 고객에게 알린다', 'NS-127 A', 'CLM_CLAIM'),
 ('PAYMENT_POLICY', 'TAX_INVOICE_INQUIRY_HOURS', '세금계산서 발급 결과 조회 시각', 'Tax Invoice Inquiry Hours', '24', 'HOUR', '발급을 요청하고 결과를 모르면 이 시간 뒤에 다시 묻는다', '결제 PYC-232 A, NS-127 A', 'PAY_TAX_INVOICE'),
 ('PROMOTION_POLICY', 'COUPON_PACK_CATCH_UP_DAYS', '쿠폰팩 늦은 발급 기간', 'Coupon Pack Catch-Up Days', '7', 'DAY', '발급 배치가 멈췄던 날의 쿠폰을 이 일수 안에서 채워 준다', '쿠폰 PM-197 A, NS-127 A', 'PRM_COUPON_PACK'),
 ('PROMOTION_POLICY', 'DISCOUNT_STAT_CHANGE_RETENTION_PERIOD', '할인 통계 재계산 기록 보관 기간', 'Discount Statistics Change Retention Period', '90', 'DAY', '이 일수가 지난 재계산 기록을 지운다', '할인 PM-189 A, NS-127 A', 'PRM_DISCOUNT_POLICY_DAILY_STAT_CHANGE'),
 ('PAYMENT_POLICY', 'POINT_EXPIRY_FIRST_NOTICE_DAYS', '적립금 소멸 첫 안내 일수', 'Point Expiry First Notice Days', '30', 'DAY', '적립금이 사라지기 이 일수 전에 처음 알린다. 금액과 상관없이 알리고 같은 날 것은 한 건으로 합친다. 두 번째 안내 일수보다 커야 한다', '결제 PYC-250 B, PYC-251 A, NS-130 A', 'PAY_POINT_LEDGER'),
 ('PAYMENT_POLICY', 'POINT_EXPIRY_SECOND_NOTICE_DAYS', '적립금 소멸 두 번째 안내 일수', 'Point Expiry Second Notice Days', '7', 'DAY', '적립금이 사라지기 이 일수 전에 다시 알린다. 그때 남은 금액을 다시 세고 0원이면 보내지 않는다', '결제 PYC-250 B, NS-130 A', 'PAY_POINT_LEDGER'),
 ('CLAIM_POLICY', 'COURIER_LOSS_REVIEW_DAYS', '택배사 분실 다툼의 심사 목표 일수', 'Courier Loss Review Days', '7', 'DAY', '고객과 택배사의 말이 다를 때 담당자가 정할 목표 일수. 넘기면 알린다', '클레임 CL-220 A, NS-130 A', 'CLM_CLAIM_ITEM'),
]
# 뒤에 더한 값 (C-350 A, NS-131 A, 2026-12-25 14:52 승인). V229는 이미 시험 중이라 V233에 담는다
NEXT = [
 ('MEMBER_POLICY', 'EVIDENCE_EXTENSION_MAX_DAYS', '증빙 연장 한 번의 최대 일수', 'Evidence Extension Maximum Days', '30', 'DAY', '신원 서류의 보관을 한 번에 이 일수까지만 늘린다. 저절로 늘리지 않고 매번 다른 관리자가 승인한다. 까닭이 풀리면 이 일수 전이라도 지운다. 법정 보존 기간이 아니다', '회원 C-350 A, NS-131 A', 'SYS_EVIDENCE_RETENTION_EXTENSION'),
 ('MEMBER_POLICY', 'EVIDENCE_EXTENSION_MAX_COUNT', '증빙 연장 최대 횟수', 'Evidence Extension Maximum Count', '2', 'COUNT', '한 서류의 보관을 이 횟수까지만 늘린다. 이어 간 연장을 모두 센다', '회원 C-350 A, NS-131 A', 'SYS_EVIDENCE_RETENTION_EXTENSION'),
]
# 분실 의심 반품의 먼저 환불 (CL-234 A, 2026-12-25 15:31 승인). 허용 범위는 제안값. V334
LOSS = [
 ('CLAIM_POLICY', 'COURIER_LOSS_REFUND_DUE_BUSINESS_DAYS', '분실 의심 상품의 환불 기한 (영업일)', 'Courier Loss Refund Due Business Days', '3', 'DAY', '영업일 수. 창고가 부족을 확정한 날 또는 멈춤으로 오른 날부터 센다. 이미 정해진 환불 예정일은 바꾸지 않는다', '클레임 CL-234 A', 'CLM_CLAIM_ITEM'),
 ('CLAIM_POLICY', 'COURIER_LOSS_REPEAT_PERIOD_MONTHS', '분실 반복을 보는 기간', 'Courier Loss Repeat Period Months', '12', 'MONTH', '같은 회원이나 같은 회수지에서 최근 이 기간에 없어진 반품을 센다', '클레임 CL-234 A', 'CLM_CLAIM_ITEM'),
 ('CLAIM_POLICY', 'COURIER_LOSS_REPEAT_HOLD_COUNT', '분실 반복 보류 횟수', 'Courier Loss Repeat Hold Count', '1', 'COUNT', '그 기간에 없어진 반품이 이미 이만큼 있었으면 먼저 환불하지 않고 심사한다', '클레임 CL-234 A', 'CLM_CLAIM_ITEM'),
 ('CLAIM_POLICY', 'COURIER_LOSS_AUTO_REFUND_MAX_AMT', '분실 의심 자동 환불 최대 금액', 'Courier Loss Automatic Refund Maximum Amount', '500000', 'KRW', '신청 하나에서 없어진 상품의 환불액 합계가 이 금액을 넘으면 먼저 환불하지 않고 심사한다', '클레임 CL-234 A', 'CLM_CLAIM_ITEM'),
]
ALL = V + NEXT + LOSS
ID = {(v[0], v[1]): 106621 + n for n, v in enumerate(V)}
ID.update({(v[0], v[1]): 106647 + n for n, v in enumerate(NEXT)})
ID.update({(v[0], v[1]): 106654 + n for n, v in enumerate(LOSS)})
assert len(V) == 19 and all(len(v[1]) <= 50 for v in ALL)
