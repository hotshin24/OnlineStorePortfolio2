# 생산·소싱 4차: WC-439 A, WC-440 A, WC-441 A (사용자 2026-12-25 11:54). 10번. data.py 끝에서 phase4f.py 다음에 실행한다.
_DR4, _CL4, _SP4 = _B4['SCM_DELIVERY_RECEIPT'], _B4['SCM_COLOR_LOT_INSPECTION'], _B4['SCM_SUPPLIER_PAYMENT']
_DR4['cols'][-1][1].append(('INSPECTION_DECISION_JSON', '검수 대금 판단 기록 JSON', 'Inspection Payment Decision JSON', 'JSON', 'Y', '', 'CK (테이블 수준)',
  '불량의 지급 보류·승인, 합격 간주와 그 예외, 통지를 판단마다 하나씩 뒤에만 더하는 배열. 앞 판단을 고치거나 지우지 않는다. 항목마다 순번, 종류(DEFECT_PAYMENT 불량 대금, DEEMED_PASSED 합격 간주, NOTICE 통지, REVERSAL 앞 판단을 바꿈), '
  '대상 수량, 귀책(반품 귀책 코드), 지급 판단(PAY, HOLD), 까닭, 증빙 파일 경로와 지문, 담당자, 승인자(담당자와 다름), 판단 일시, 바꾼 앞 순번. 자유 글만으로는 저장할 수 없다. '
  '서버가 행을 잠그고 모양, 앞 항목이 그대로인지, 살아 있는 판단의 수량 합이 받은 수량을 넘지 않는지 본다. 합격 간주는 합격 수량에 더하지 않아 판매 재고가 되지 않는다 (WC-440 A).'))
_DR4['check'].append("`INSPECTION_DECISION_JSON IS NULL OR JSON_LENGTH(INSPECTION_DECISION_JSON) >= 1` (빈 기록 금지, WC-440 A)")
_aft(_CL4, 'MEASURED_BY_ADMIN_USER_ID', [cd('COLOR_MEASUREMENT_CONDITION_CD', '색상 측정 조건 코드', 'Color Measurement Condition Code', n=20,
  desc='광원, 관찰자 각도, 정반사 처리(측정 방식)를 한 값에 담는다. 값 목록은 상품 컬러 마스터와 같다. 기준 색을 잰 조건과 다르면 서버가 거절한다. 색차 계산 기준은 칸이 필요 없다: 색차 칸이 CIEDE2000 한 가지이고 가중치는 1:1:1이다 (WC-441 A).')])
_CL4['check'].append("`COLOR_MEASUREMENT_CONDITION_CD <> 'OTHER' OR JUDGMENT_MEMO_CN IS NOT NULL` (기타 조건이면 메모 필수, WC-441 A)")
CODES['COLOR_MEASUREMENT_CONDITION_CD'] = vals(('D65_10_SCI', 'D65 광원·10° 관찰자·정반사 포함', 'D65 10 Degree SCI', '기본 측정 조건'), ('D65_10_SCE', 'D65 광원·10° 관찰자·정반사 제외', 'D65 10 Degree SCE', '광택 원단 외관 비교'),
  ('TL84_10_SCI', 'TL84 광원·10° 관찰자·정반사 포함', 'TL84 10 Degree SCI', '형광등 조명 비교'), ('OTHER', '기타', 'Other', '조건은 판정 메모에 적는다'))
REUSE['COLOR_MEASUREMENT_CONDITION_CD'] = ('PRD', 'COLOR_MEASUREMENT_CONDITION')
_SP4['desc'] += (' 지급에 담을 수 있는 매입 행: 국내와 입고 기준은 검수를 마친 수량만, 계약의 지급 조건이 선적 기준이거나 선급·잔금이면 출항해 확정한 행(키 `CONFIRM:SHIPMENT:`)도 담는다. 선급금은 유형 `PREPAYMENT`이고 매입 행을 담지 않는다. '
  '선적 기준 대금은 `BALANCE`나 `MONTHLY`이고 매입 행을 담으므로 둘이 섞이지 않는다. 한 매입 행은 한 지급에만 담긴다. 출항 뒤 나온 불량은 업체 반품의 차감 행으로만 빼고, 근거 행 없이 금액을 줄일 수 없다. 계약 조건과 선적 증빙(선하증권 번호)이 없으면 서버가 막는다 (WC-439 A).')
_P4.edit(_SP4, 'TRANSFER_ATTEMPT_JSON', add='키: transferReferenceNo, startedAt, startedByAdminUserId, endedAt, result(PAID, FAILED, RETURNED), confirmedByAdminUserId, reason(실패와 반송만), evidenceFilePath와 evidenceSha256(PAID만). 화면 응답에는 파일 경로를 주지 않는다.')
for _n, _k in (('SCM_DELIVERY_RECEIPT', 24), ('SCM_COLOR_LOT_INSPECTION', 30)):
    assert _P4.count(_B4[_n]) == _k, (_n, _P4.count(_B4[_n]), _k)
    for _c in [v for k, v in list(globals().items()) if k.startswith('P4_COUNT') and isinstance(v, dict)]:
        if _n in _c: _c[_n] = _k
