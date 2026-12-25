# 생산·소싱 4차: 세트 원가 배분 (WC-412 A, 사용자 2026-12-25 11:20). 10번. data.py 끝에서 phase4e.py 다음에 실행한다.
_SC4 = _B4['SCM_SET_COST_ALLOCATION']
_aft(_SC4, 'COMPONENT_SKU_ID', [('COMPONENT_QTY', '구성 수량', 'Component Quantity', 'INT', 'N', '', 'CK (1 이상)', '세트 하나에 이 구성이 몇 개 드는지. 상품 세트 구성의 구성품 수를 복사한다. 승인할 때와 매일 검증이 지금 구성과 같은지 본다 (WC-412 A).')])
_P4.edit(_SC4, 'ALLOCATION_RT', add='이 구성 **전체**의 몫이다. 한 개 원가 = 세트 원가 × 비율 ÷ 구성 수량 (WC-412 A).')
_P4.edit(_SC4, 'REMAINDER_ABSORB_YN', add='원 미만을 버리고 남은 금액(세트 원가 − 나눈 합)을 이 행이 받는다.')
_aft(_SC4, 'REMAINDER_ABSORB_YN', [cd('ALLOCATION_BASIS_CD', '배분 근거 코드', 'Allocation Basis Code', n=20), ('BASIS_UNIT_AMT', '배분 근거 금액 (1개)', 'Basis Unit Amount', 'DECIMAL(18,4)', 'Y', '', 'CK (0 이상), CK (테이블 수준)', '비율을 다시 계산해 볼 값. 직접 입력이면 비울 수 있다.'),
  txt('ALLOCATION_REASON_CN', '배분 사유', 'Allocation Reason', 334, '직접 입력이면 필수.'), cd('ALLOCATION_STATUS_CD', '배분 상태 코드', 'Allocation Status Code', n=20, d="'DRAFT'", ck='CK (값 목록), CK (테이블 수준)', desc='승인한 비율만 원가 계산에 쓴다. 승인은 같은 세트·시작일의 행을 모두 잠그고 비율 합계 100, 잔차 행 하나, 구성 수량을 확인한 뒤 한 번에 바꾼다.'),
  adm('REQUESTED_BY_ADMIN_USER_ID', '작성 관리자 식별 번호', 'Requested By Administrator Identifier', '', null='N'), adm('APPROVED_BY_ADMIN_USER_ID', '승인 관리자 식별 번호', 'Approved By Administrator Identifier', '작성한 사람이 아니어야 한다 (CHECK).'),
  ts('APPROVED_AT', '승인 일시', 'Approved At', '', ck='CK (테이블 수준)')])
_SC4['check'] = list(_SC4['check']) + ["`(ALLOCATION_STATUS_CD = 'APPROVED') = (APPROVED_AT IS NOT NULL) AND (APPROVED_AT IS NULL) = (APPROVED_BY_ADMIN_USER_ID IS NULL)` (WC-412 A)",
  "`APPROVED_BY_ADMIN_USER_ID IS NULL OR APPROVED_BY_ADMIN_USER_ID <> REQUESTED_BY_ADMIN_USER_ID`", "`ALLOCATION_BASIS_CD <> 'MANUAL' OR ALLOCATION_REASON_CN IS NOT NULL`", "`ALLOCATION_BASIS_CD = 'MANUAL' OR BASIS_UNIT_AMT IS NOT NULL`"]
_SC4['idx'] += ['IX `IX_SCM_SET_COST_ALLOCATION_REQUESTED_BY` (`REQUESTED_BY_ADMIN_USER_ID`, FK)', 'IX `IX_SCM_SET_COST_ALLOCATION_APPROVED_BY` (`APPROVED_BY_ADMIN_USER_ID`, FK)']
CODES['ALLOCATION_BASIS_CD'] = vals(('SALE_PRICE', '낱개 판매가 비율', 'Unit Sale Price Ratio', ''), ('TARGET_COST', '목표 원가 비율', 'Target Cost Ratio', ''), ('MANUAL', '직접 입력', 'Manual', '사유 필수'))
CODES['ALLOCATION_STATUS_CD'] = vals(('DRAFT', '작성', 'Draft', ''), ('APPROVED', '승인', 'Approved', ''))
P4_LATE_GROUPS4 = ('ALLOCATION_BASIS_CD', 'ALLOCATION_STATUS_CD')
assert _P4.count(_SC4) == 20, _P4.count(_SC4)
