# 본인인증을 못 하는 비회원의 개인정보 요구 (CL-228, CL-229 조건부 A, CL-231 A와 조건, 사용자 승인 2026-12-25). phase3.py 다음에 data.py 끝에서 실행한다 (9번)
# **법률과 보안 검증이 끝나기 전에는 켜지 않는다.** 스위치는 정책값 `GUEST_PRIVACY_ALTERNATIVE_YN`(처음 값 N, 화면에서 고치지 못함)
_WEAK = "IDENTITY_VERIFICATION_METHOD_CD IN ('RECORD_MATCH', 'DELIVERY_ADDRESS_MAIL')"
_lr = _BY3[LR]
def _after3(name, *cs):
    for _g, cols in _lr['cols']:
        for i, c in enumerate(cols):
            if c[0] == name: cols[i + 1:i + 1] = list(cs); return
    raise AssertionError(name)
_after3('REPRESENTATION_BASIS_CN',
 _vc3('VERIFICATION_DETAIL_CN', '본인 확인 내용', 'Verification Detail Content', 334, '무엇을 견주었는지. 기록 대조나 배송지 우편이면 필수 (CK). 예: 주문 조회 비밀번호 맞음, 결제 카드사·날짜·금액 맞음 / 등기 번호 1234, 12월 27일 보냄. 고객이 답한 값 자체는 적지 않는다 (CL-229 A).'),
 _ts3('OBJECTION_WAIT_UNTIL_AT', '이의 대기 종료 일시', 'Objection Wait Until At', '주문에 적힌 연락처로 "요구를 받았습니다"를 보낸 때 + 정책값 3일. 이때까지 본인이 아니라는 답이 오면 멈춘다. 이 시각 전에는 DB가 수용을 거절한다 (CL-229 A). 값을 바꿔도 이미 적은 때는 그대로.'))
_after3('RESULT_DECIDED_AT',
 _adm3('APPROVED_BY_ADMIN_USER_ID', '수용 승인 관리자 식별 번호', 'Acceptance Approved By Administrator Identifier', '본인을 확인하지 않은 다른 관리자 (CK). 기록 대조나 배송지 우편으로 확인한 요구를 수용할 때 필수.'), _ts3('APPROVED_AT', '수용 승인 일시', 'Acceptance Approved At', '이의 대기가 끝난 뒤에만 (CK).'),
 _vc3('LEGAL_RETENTION_CHECK_CN', '법정 보존 확인 내용', 'Legal Retention Check Content', 334, '지우기 전에 법으로 남겨야 하는 것을 본 결과. 예: 주문과 결제는 2031-11-20까지 남김(전자상거래법), 배송 연락처는 지움. 고객에게 그대로 알린다.'))
_after3('RESULT_NOTIFIED_AT', _ts3('RESULT_VIEW_EXPIRES_AT', '결과 열람 만료 일시', 'Result View Expires At', '이때까지 한 번 볼 수 있다. 통지할 때 그때의 정책값으로 적으므로 정책값을 바꿔도 이미 보낸 것은 그대로다 (CL-232 B). 보안 사고면 관리자가 이 한 건의 시각을 지금으로 당겨 폐기한다. '
  '앞의 시각과 폐기한 때, 사람, 까닭은 데이터 변경 로그와 관리자 작업 로그에 같은 트랜잭션으로 남긴다. 화면은 읽을 때마다 이 시각을 본다.'), _ts3('RESULT_FIRST_VIEWED_AT', '결과를 처음 본 일시', 'Result First Viewed At', '보기 요구의 정보를 확인 번호로 연 때. 한 번 열면 닫히므로 값이 있으면 다시 열 수 없다. 메일을 실제로 열 수 있었다는 확인일 뿐이고 본인 확인은 `IDENTITY_VERIFIED_AT`이 따로 말한다 (CL-231 A 조건).'))
for _n, _s, _e in (
 ('WEAK_IDENTITY', '기록 대조와 배송지 우편은 본인인증보다 약하므로 확인 관리자, 확인 내용, 이의 대기 종료가 모두 있어야 함 (CL-229 A)', f"COALESCE({_WEAK}, FALSE) = FALSE OR (IDENTITY_VERIFIED_BY_ADMIN_USER_ID IS NOT NULL AND VERIFICATION_DETAIL_CN IS NOT NULL AND OBJECTION_WAIT_UNTIL_AT IS NOT NULL AND INQUIRY_KIND_CD = 'PRIVACY_REQUEST')"),
 ('WEAK_GRANTED', '기록 대조와 배송지 우편으로 확인한 요구의 수용·일부 제한은 다른 관리자의 승인과 법정 보존 확인이 있고 이의 대기가 끝난 뒤에만 (CL-229 A, CL-231 A 조건)',
  f"COALESCE({_WEAK}, FALSE) = FALSE OR COALESCE(PRIVACY_RESULT_CD, '') NOT IN ('ACCEPTED', 'PARTIALLY_LIMITED') OR (APPROVED_AT IS NOT NULL AND LEGAL_RETENTION_CHECK_CN IS NOT NULL AND APPROVED_AT >= OBJECTION_WAIT_UNTIL_AT AND RESULT_DECIDED_AT >= APPROVED_AT)"),
 ('APPROVED', '승인 관리자와 승인 일시는 짝. 확인한 사람과 다른 사람이고 확인 뒤', '(APPROVED_AT IS NULL) = (APPROVED_BY_ADMIN_USER_ID IS NULL) AND (APPROVED_AT IS NULL OR (IDENTITY_VERIFIED_AT IS NOT NULL AND APPROVED_AT >= IDENTITY_VERIFIED_AT AND APPROVED_BY_ADMIN_USER_ID <> COALESCE(IDENTITY_VERIFIED_BY_ADMIN_USER_ID, 0)))'),
 ('RESULT_VIEW_EXPIRES', '열람 만료는 수용·일부 제한한 보기 요구에만, 통지 이후 (CL-232 B)', "RESULT_VIEW_EXPIRES_AT IS NULL OR (COALESCE(PRIVACY_REQUEST_TYPE_CD, '') = 'VIEW' AND COALESCE(PRIVACY_RESULT_CD, '') IN ('ACCEPTED', 'PARTIALLY_LIMITED') AND RESULT_NOTIFIED_AT IS NOT NULL AND RESULT_VIEW_EXPIRES_AT >= RESULT_NOTIFIED_AT)"),
 ('RESULT_VIEWED', '결과를 본 때는 수용·일부 제한한 보기 요구만, 통지 이후이고 만료 전', "RESULT_FIRST_VIEWED_AT IS NULL OR (RESULT_VIEW_EXPIRES_AT IS NOT NULL AND RESULT_FIRST_VIEWED_AT < RESULT_VIEW_EXPIRES_AT AND COALESCE(PRIVACY_REQUEST_TYPE_CD, '') = 'VIEW' AND COALESCE(PRIVACY_RESULT_CD, '') IN ('ACCEPTED', 'PARTIALLY_LIMITED') AND RESULT_NOTIFIED_AT IS NOT NULL AND RESULT_FIRST_VIEWED_AT >= RESULT_NOTIFIED_AT)")):
    _lr['check'].append(_s); P2_SQL[LR, 'ck', _s] = [('CK', f'CK_{LR}_{_n}', _e)]
_l = f'IX `IX_{LR}_APPROVED_BY_ADMIN_USER_ID` (`APPROVED_BY_ADMIN_USER_ID`) (FK)'; _lr['idx'].append(_l); P2_SQL[LR, 'ix', _l] = [('IX', f'IX_{LR}_APPROVED_BY_ADMIN_USER_ID', 'APPROVED_BY_ADMIN_USER_ID')]
CODES['IDENTITY_VERIFICATION_METHOD_CD'] = CODES['IDENTITY_VERIFICATION_METHOD_CD'] + [
 ('RECORD_MATCH', '기록 대조', 'Record Match', '주문이나 문의에 남은 기록과 대조. 주문 조회 비밀번호, 잊었으면 결제 내용. 다른 관리자의 승인과 이의 대기가 더 필요 (CL-229 A)', len(CODES['IDENTITY_VERIFICATION_METHOD_CD']) + 1),
 ('DELIVERY_ADDRESS_MAIL', '배송지 등기 우편', 'Delivery Address Mail', '비밀번호, 휴대폰, 이메일을 모두 잃은 고객. 배송지로 보낸 번호를 받음 (CL-231 A)', len(CODES['IDENTITY_VERIFICATION_METHOD_CD']) + 2)]
_OKE = 'CL-229 A, CL-231 A, CL-232 B, 사용자 승인 2026-12-25'
P3E_POLICY = ('PRIVACY_OBJECTION_WAIT_DAYS', 'PRIVACY_RESULT_VIEW_DAYS', 'GUEST_PRIVACY_ALTERNATIVE_YN')
POLICY += [(P3E_POLICY[0], '개인정보 요구 이의 대기 일수', 'Privacy Objection Wait Days', '3', 'DAY', _OKE, '본인인증을 못 한 요구를 받은 뒤 본인의 이의를 기다리는 날. 받을 때 끝나는 때를 적어 두므로 값을 바꿔도 이미 받은 요구는 그대로'),
 (P3E_POLICY[1], '개인정보 결과를 볼 수 있는 일수', 'Privacy Result View Days', '7', 'DAY', _OKE, '통지한 때부터 한 번 볼 수 있는 기간. 통지할 때 끝나는 때를 적어 두므로 값을 바꿔도 이미 보낸 것은 그대로 (CL-232 B). 지나면 다시 요구한다'),
 (P3E_POLICY[2], '본인인증을 못 하는 비회원의 요구 받기', 'Guest Privacy Alternative Verification', 'N', '', _OKE, '**법률과 보안 검증이 끝나기 전에는 N이고 관리자 화면에서 바꾸지 못한다.** N이면 기록 대조와 배송지 우편으로 확인할 수 없고 담당자가 보완 요청으로 답한다')]
# CL-225 조건부 B: PDF는 서버가 쪽마다 그림으로 바꿔 첨부 행을 만들고 원본을 버린다. 표는 바뀌지 않는다(쪽 1개 = 첨부 1행, 원본 이름은 .pdf 그대로)
P3PDF_POLICY = ('INQUIRY_PDF_ENABLED_YN', 'INQUIRY_PDF_MAX_PAGE_CNT')
POLICY += [(P3PDF_POLICY[0], '문의 PDF 첨부 받기', 'Inquiry PDF Attachment Enabled', 'N', '', 'CL-225 조건부 B, 사용자 승인 2026-12-25', '바꾸는 도구를 네트워크와 파일이 막힌 곳에서 돌리는 것까지 보안 검증이 끝나기 전에는 N이고 관리자 화면에서 바꾸지 못한다'),
 (P3PDF_POLICY[1], '문의 PDF 최대 쪽 수', 'Inquiry PDF Maximum Page Count', '20', 'PIECE', 'CL-225 조건부 B, 사용자 승인 2026-12-25', '메시지마다 PDF 1개. 크기는 INQUIRY_ATTACHMENT_MAX_SIZE(10MB)를 함께 쓴다. 넘으면 받지 않는다. 이미 받은 것은 그대로')]
