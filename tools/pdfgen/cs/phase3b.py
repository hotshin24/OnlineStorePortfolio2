# 고객센터 3차에서 다음에 여는 테이블 4개의 확정 설계 (CL-221 A, CL-222 A, CL-204 A, CL-206 A, 사용자 승인 2026-12-25 11:33, 1번 창). phase3.py 끝에서 이 파일을 실행한다.
# 질문 때 번호 CL-219·CL-220은 앞서 배송 질문이 써서 CL-221·CL-222로 옮겼다. 뺀 칸과 까닭은 docs/db/3차재설계/고객센터2_확정표_2026-12-25.md
AP, LR, AT_, PD_ = 'CLM_INQUIRY_APPLICANT', 'CLM_INQUIRY_LEGAL_REQUEST', 'CLM_ANSWER_TEMPLATE', 'CLM_POLICY_DOCUMENT'
_B4 = '사용자 승인 2026-12-25 11:33'
CODES.update({k: LATER_CODES.pop(k) for k in ('PRIVACY_REQUEST_TYPE_CD', 'PRIVACY_RESULT_CD', 'RIGHTS_ACTION_CD')}); CODES['RESULT_NOTIFICATION_CHANNEL_CD'] = LATER_CODES.pop('RESULT_NOTICE_CHANNEL_CD')
CODES['PRIVACY_REQUEST_TYPE_CD'] = [v for v in CODES['PRIVACY_REQUEST_TYPE_CD'] if v[0] != 'TRANSMISSION']   # 전송 요구는 대상인지 법률 검토 전 (CL-90 A)
def _new3(tn, ko, en, pk, pii=False):
    t = dict(t=tn, ko=ko, en=en, pk=pk, part='없음', pii=pii, ldel=False); T.append(t); _BY3[tn] = t
def _txt3(p, ko, en, n, desc='', null='Y'): return (p, ko, en, f'VARCHAR({n})', null, '', '', desc)

# 문의: 비회원도 받는다. 회원 번호가 비어도 되는 때를 DB가 가르지 못하므로(신청인은 다른 테이블) CHECK를 빼고 매일 검증이 본다
_q = _BY3[Q]; _s = '`MEMBER_ID`는 분리 보관이나 파기 뒤에만 NULL (CL-209 A, CL-81 A)'
_q['check'].remove(_s); del P2_SQL[Q, 'ck', _s]
_q['desc'] = _q['desc'].replace('회원의 1:1 문의 1건 = 1행 (CL-43 A). 처음에는 회원만 쓰고, 비회원 문의와 개인정보·권리침해 요구는 전화와 이메일로 받다가 다음 순서에서 연다 (CL-209 A). 신청인, 법정 요구, 평가, 상담 통화는 그때 따로 둔다 (CL-201 A). ',
 '1:1 문의 1건 = 1행 (CL-43 A). 회원의 연락처는 회원 계정에서 읽고, 비회원과 대리인은 신청인 `CLM_INQUIRY_APPLICANT`에 둔다 (CL-221 A). 개인정보 요구와 권리침해 요청의 법정 기한과 결과는 `CLM_INQUIRY_LEGAL_REQUEST` (CL-222 A). ')
assert 'CL-221 A' in _q['desc']
for _g in _q['cols']:
    for _i, _c in enumerate(_g[1]):
        if _c[0] == 'MEMBER_ID': _g[1][_i] = _c[:7] + ('비회원 문의면 NULL이고 신청인 행이 있어야 한다. 회원도 신청인도 없는 문의는 매일 검증이 찾는다 (CL-221 A). 탈퇴 분리 보관이나 파기 뒤에도 NULL (CL-81 A). 연락처는 회원 계정에서 읽고 복사하지 않는다 (CL-79 A).',)
        if _c[0] == 'INQUIRY_KIND_CD': _g[1][_i] = _c[:7] + ('처리 절차가 다른 문의 4종 (CL-44 A). 개인정보 요구와 권리침해면 법정 요구 행이 있어야 한다 (CL-222 A).',)
_l = 'UK `UK_CLM_INQUIRY_ID_KIND` (`INQUIRY_ID`, `INQUIRY_KIND_CD`) (법정 요구 복합 FK의 부모, CL-222 A)'; _q['idx'].append(_l); P2_SQL[Q, 'ix', _l] = [('UK', 'UK_CLM_INQUIRY_ID_KIND', 'INQUIRY_ID, INQUIRY_KIND_CD')]
# 메시지: 어느 답변 문구를 썼는지
_m = _BY3[M_]; _g = next(g for g in _m['cols'] if g[0] == '본문')
_g[1].append(fk('ANSWER_TEMPLATE_ID', '사용한 답변 템플릿 식별 번호', 'Used Answer Template Identifier', AT_, 'Y', desc='상담원이 고른 문구의 그 버전. 고쳐 보냈어도 남긴다. 틀린 문구를 받은 고객을 찾아 정정한다 (CL-204 A, CL-77 A를 바꿈).'))
_s = '답변 템플릿은 상담원 메시지만 (CL-204 A)'; _m['check'].append(_s); P2_SQL[M_, 'ck', _s] = [('CK', 'CK_CLM_INQUIRY_MESSAGE_ANSWER_TEMPLATE', "ANSWER_TEMPLATE_ID IS NULL OR WRITER_TYPE_CD = 'AGENT'")]
_l = 'IX `IX_CLM_INQUIRY_MESSAGE_ANSWER_TEMPLATE_ID` (`ANSWER_TEMPLATE_ID`, `SENT_AT`) (FK, 그 문구로 보낸 답)'; _m['idx'].append(_l); P2_SQL[M_, 'ix', _l] = [('IX', 'IX_CLM_INQUIRY_MESSAGE_ANSWER_TEMPLATE_ID', 'ANSWER_TEMPLATE_ID, SENT_AT')]

# =========================================================== 6. 신청인 (25)
_new3(AP, '문의 신청인 (비회원·대리인)', 'Inquiry Applicant', '공유 PK `INQUIRY_ID` (문의와 1:1)', True)
_put3(AP, '회원 계정에서 읽을 수 없는 신청인의 이름과 연락처. 비회원, 대리인, 결과를 받을 방법을 따로 고른 회원만 1행 (CL-221 A). 문의와 1:1로 나눈 까닭: 문의의 대부분은 회원 본인이라 비어 있고, 개인정보를 한곳에 모아 볼 수 있는 사람과 지우는 때를 이 표 하나로 다룬다. '
 '비회원이 화면에서 내면 휴대폰 인증번호를 확인한 뒤에만 접수한다. 다시 볼 때마다 인증번호를 새로 확인하고, 성공하면 그 문의 하나만 정책값 시간 동안 볼 수 있다. 확인한 표시는 서버가 서명한 쿠키라 행에 남기지 않는다.',
 f'CL-45 A, CL-79 A, CL-87 A, CL-89 A, CL-201 A, CL-221 A, CL-222 A ({_B4})', '문의와 함께 물리 삭제. 문의보다 먼저 지운다', '문의와 같이 (종료 + 3년)',
 [('신청인', [fk('INQUIRY_ID', '1:1 문의 식별 번호', 'Inquiry Identifier', Q, 'N', 'PK'),
   _cd3('APPLICANT_TYPE_CD', '신청인 유형 코드', 'Applicant Type Code', '회원 본인은 결과를 받을 방법만 고른 경우다.'),
   _vc3('APPLICANT_NM', '신청인 이름', 'Applicant Name', 34, '회원 본인이면 NULL. 나머지는 파기 전까지 필수 (CK).'), _vc3('RELATIONSHIP_CN', '정보주체와의 관계', 'Relationship To Data Subject Content', 34, '대리인만 (CK). 예: 어머니, 위임받은 변호사.')]),
  ('연락처', [('MOBILE_PHONE_NUMBER_ENC', '신청인 휴대폰 번호 암호문', 'Applicant Mobile Phone Number Ciphertext', 'VARBINARY(49)', 'Y', '', '', 'AES-256-GCM (선행 5).'), ('MOBILE_PHONE_NUMBER_HASH', '신청인 휴대폰 번호 해시', 'Applicant Mobile Phone Number Hash', 'BINARY(32)', 'Y', '', '', '전화로 다시 물은 고객을 찾고, 하루 접수 수를 센다. 암호문과 짝 (CK).'),
   ('EMAIL_ENC', '신청인 이메일 암호문', 'Applicant Email Ciphertext', 'VARBINARY(283)', 'Y', '', '', '이메일로 들어온 문의. 화면에서는 받지 않는다 (CL-221 A).'), ('EMAIL_HASH', '신청인 이메일 해시', 'Applicant Email Hash', 'BINARY(32)', 'Y', '', '', '암호문과 짝 (CK).'),
   ('HASH_KEY_VER', '해시 키 버전', 'Hash Key Version', 'INT', 'Y', '', '', '해시가 있으면 필수 (CK, 회원 C-25).'), _cd3('RESULT_NOTIFICATION_CHANNEL_CD', '결과 통지 수단 코드', 'Result Notification Channel Code', '고른 수단의 연락처가 있어야 한다. 회원 본인은 계정의 연락처로 보낸다 (CK).', n=20),
   _ts3('MOBILE_PHONE_VERIFIED_AT', '휴대폰 확인 일시', 'Mobile Phone Verified At', '화면 접수 때 인증번호를 확인한 시각. **번호가 그 사람의 것이라는 뜻일 뿐, 개인정보 요구의 본인 확인이 아니다** (CL-222 A 조건). 상담원이 대신 적은 번호는 NULL.')]),
  ('수집 동의', [_ts3('PRIVACY_CONSENTED_AT', '개인정보 수집 동의 일시', 'Privacy Consented At', '화면에서 낸 비회원·대리인은 접수 때 필수(서버). 전화로 받으면 안내한 시각.'), _vc3('PRIVACY_NOTICE_VER', '동의한 수집 고지 버전', 'Privacy Notice Version', 20, '법정 문서 `PRIVACY_NOTICE`의 버전. 동의 일시와 짝 (CK). 문구는 [확인 필요: 법무].')]),
  ('다시 보기', [('LOOKUP_FAILURE_CNT', '다시 보기 실패 횟수', 'Lookup Failure Count', 'INT', 'N', '0', 'CK (0 이상)', '인증번호를 여러 번 다시 받거나 브라우저와 접속 주소를 바꿔도 이어서 센다 (CL-227 수정 A). 성공하거나 잠금이 풀리면 0. 이 두 칸만 고칠 때는 수정 일시를 바꾸지 않는다 (주문 OC-85 A와 같음).'),
   _ts3('LOOKUP_LOCKED_AT', '다시 보기 잠금 일시', 'Lookup Locked At', '실패가 한도에 닿은 시각. 잠긴 동안은 인증번호도 보내지 않는다. 주인은 본인인증(이름과 휴대폰이 신청인과 같음)이나 상담원의 확인 전화로 기다리지 않고 연다 (CL-227 수정 A).')])],
 [('NAME', '이름은 회원 본인이면 NULL, 나머지는 파기 전까지 NOT NULL (CL-79 A)', "(APPLICANT_NM IS NULL) = (APPLICANT_TYPE_CD = 'MEMBER_SELF' OR PII_PURGED_AT IS NOT NULL)"),
  ('RELATIONSHIP', '관계는 대리인만 (CL-87 A)', "RELATIONSHIP_CN IS NULL OR APPLICANT_TYPE_CD IN ('LEGAL_REPRESENTATIVE', 'DELEGATE')"),
  ('CONTACT_PAIR', '암호문과 해시는 짝이고 해시가 있으면 키 버전 NOT NULL (회원 C-25)', "(MOBILE_PHONE_NUMBER_ENC IS NULL) = (MOBILE_PHONE_NUMBER_HASH IS NULL) AND (EMAIL_ENC IS NULL) = (EMAIL_HASH IS NULL) AND (HASH_KEY_VER IS NULL) = (MOBILE_PHONE_NUMBER_HASH IS NULL AND EMAIL_HASH IS NULL)"),
  ('CONTACT', '회원 본인이거나 파기됐으면 연락처 NULL. 나머지는 고른 통지 수단의 연락처 NOT NULL (CL-79 A, CL-89 A)',
   "(CASE WHEN APPLICANT_TYPE_CD = 'MEMBER_SELF' OR PII_PURGED_AT IS NOT NULL THEN MOBILE_PHONE_NUMBER_ENC IS NULL AND EMAIL_ENC IS NULL WHEN RESULT_NOTIFICATION_CHANNEL_CD = 'SMS' THEN MOBILE_PHONE_NUMBER_ENC IS NOT NULL ELSE EMAIL_ENC IS NOT NULL END) IS TRUE"),
  ('CONSENT', '동의 일시와 고지 버전은 짝 (CL-221 A)', "(PRIVACY_CONSENTED_AT IS NULL) = (PRIVACY_NOTICE_VER IS NULL)")],
 [('IX', 'MOBILE_PHONE_NUMBER_HASH', 'MOBILE_PHONE_NUMBER_HASH, CREATED_AT', '(하루 접수 수, 전화 상담)'), ('IX', 'EMAIL_HASH', 'EMAIL_HASH', '(이메일 상담)'), ('IX', 'PII_RETENTION_END_DT', 'PII_RETENTION_END_DT', '(파기 작업)')])

# =========================================================== 7. 법정 요구 (26)
_new3(LR, '문의 법정 요구 (개인정보 요구·권리침해)', 'Inquiry Legal Request', '공유 PK `INQUIRY_ID` (문의와 1:1)')
_put3(LR, '법으로 기한과 통지가 정해진 문의의 기한, 확인, 결과. 문의와 1:1로 나눈 까닭: 전체 문의의 아주 일부에서만 쓰고, 답변 목표(`DUE_AT`)와 달리 고객의 답을 기다려도 멈추지 않는 기한이 따로 필요하다 (CL-222 A). '
 '휴대폰 인증번호만으로는 본인 확인이 끝나지 않으며, 확인 방법 값에도 없다. 대리인은 대리권과 요청 범위를 담당자가 확인한다. 전화만으로 승인하지 않는다. 서류 파일은 받지 않고 무엇으로 확인했는지만 적는다. 실제 숨김은 리뷰 노출 제한이 하고 그 행이 이 문의를 가리킨다.',
 f'CL-44 A, CL-82 A, CL-83 A, CL-86 A~CL-91 A, CL-202, CL-205, CL-222 A ({_B4})', '문의와 함께 물리 삭제. 문의보다 먼저 지운다', '문의와 같이 (종료 + 3년)',
 [('식별', [('INQUIRY_ID', '1:1 문의 식별 번호', 'Inquiry Identifier', ID, 'N', '', f'PK, 복합 FK', '문의와 1:1.'), _cd3('INQUIRY_KIND_CD', '문의 업무 구분 코드', 'Inquiry Kind Code', '문의의 값과 같은 사본. 복합 FK라 일반 문의에는 붙지 못한다. 개인정보 요구와 권리침해만 (CK).')]),
  ('요구', [_cd3('PRIVACY_REQUEST_TYPE_CD', '개인정보 요구 종류 코드', 'Privacy Request Type Code', '개인정보 요구 ⇔ NOT NULL (CK, CL-82 A).', 'Y'), yn('OBJECTION_YN', '이의제기 여부', 'Objection Yes or No', 'N', '앞선 결과에 대한 이의. 개인정보 요구만 (CK). 원래 문의는 문의의 `PARENT_INQUIRY_ID` (CL-88 A).'),
   _vc3('REQUEST_SCOPE_CN', '요청 범위', 'Request Scope Content', 334, '어떤 정보나 게시물에 대한 요구인지. 대리인이면 위임받은 범위를 넘지 않는지 이것과 견준다 (CL-222 A 조건).', 'N'),
   _ts3('LEGAL_DUE_AT', '법정 처리 기한 일시', 'Legal Due At', '개인정보 요구는 접수 + `INQUIRY_POLICY.PRIVACY_REQUEST_LEGAL_DAYS`(10일). 권리침해는 법이 날수 없이 "지체 없이"라고만 해 접수 + 1일로 둔다 [제안]. 고객의 답을 기다려도 멈추지 않는다. 보완 동안 멈출 수 있는지는 [확인 필요: 법무].', 'N')]),
  ('본인·대리권 확인', [_cd3('IDENTITY_VERIFICATION_METHOD_CD', '본인 확인 방법 코드', 'Identity Verification Method Code', '로그인, 본인인증 업체, 담당자의 대리권 확인. 휴대폰 문자 인증은 값에 없다 (CL-222 A 조건).', 'Y'), _ts3('IDENTITY_VERIFIED_AT', '본인 확인 일시', 'Identity Verified At', '확인 방법과 짝 (CK).'),
   _adm3('IDENTITY_VERIFIED_BY_ADMIN_USER_ID', '본인 확인 관리자 식별 번호', 'Identity Verified By Administrator Identifier', '대리권 확인이면 필수 (CK).'),
   _vc3('REPRESENTATION_BASIS_CN', '대리권 확인 내용', 'Representation Basis Content', 334, '무엇을 보고 대리권을 확인했는지. 대리권 확인이면 필수 (CK). 서류의 번호나 주민등록번호는 적지 않는다.')]),
  ('결과', [_cd3('PRIVACY_RESULT_CD', '개인정보 요구 처리 결과 코드', 'Privacy Result Code', '개인정보 요구만 (CK). 수용과 일부 제한은 본인 확인 뒤에만. 확인하지 못하면 거절하고 까닭을 적는다.', 'Y'), _cd3('RIGHTS_ACTION_CD', '권리침해 조치 결과 코드', 'Rights Action Code', '권리침해만 (CK, CL-83 A). 급한 임시조치가 늦지 않게 본인 확인을 조건으로 두지 않는다.', 'Y', n=20),
   _ts3('RESULT_DECIDED_AT', '결과 결정 일시', 'Result Decided At', '결과나 조치와 짝 (CK).'), _vc3('RESULT_REASON_CN', '결과 사유', 'Result Reason Content', 334, '일부 제한·연기·거절, 조치 안 함이면 필수 (CK). 통지에 그대로 들어간다 (CL-86 A).'),
   _ts3('RESULT_NOTIFIED_AT', '결과 통지 일시', 'Result Notified At', '신청인에게 도달한 시각. 결정 이후 (CK).'), _adm3('PROCESSED_BY_ADMIN_USER_ID', '처리 관리자 식별 번호', 'Processed By Administrator Identifier', '결과가 있으면 필수 (CK).')]),
  ('연기', [_vc3('DEFERRAL_REASON_CN', '연기 사유', 'Deferral Reason Content', 334, '뒤의 결과가 결과 사유를 덮어도 남는다.'), ('DEFERRED_UNTIL_DT', '연기 예정 종료 일자', 'Deferred Until Date', 'DATE', 'Y', '', '', '이 날이 다가오면 다시 목록에 오른다.'), _ts3('DEFERRAL_NOTIFIED_AT', '연기 통지 일시', 'Deferral Notified At', '연기했다고 알린 시각.')]),
  ('운영', [rowver()])],
 [('KIND', '개인정보 요구와 권리침해만 (CL-222 A)', "INQUIRY_KIND_CD IN ('PRIVACY_REQUEST', 'RIGHTS_INFRINGEMENT')"),
  ('PRIVACY', '개인정보 요구 ⇔ 요구 종류 NOT NULL. 이의제기와 개인정보 결과는 개인정보 요구만, 권리침해 조치는 권리침해만 (CL-82 A, CL-83 A, CL-88 A)',
   "(INQUIRY_KIND_CD = 'PRIVACY_REQUEST') = (PRIVACY_REQUEST_TYPE_CD IS NOT NULL) AND (OBJECTION_YN = 'N' OR INQUIRY_KIND_CD = 'PRIVACY_REQUEST') AND (PRIVACY_RESULT_CD IS NULL OR INQUIRY_KIND_CD = 'PRIVACY_REQUEST') AND (RIGHTS_ACTION_CD IS NULL OR INQUIRY_KIND_CD = 'RIGHTS_INFRINGEMENT')"),
  ('IDENTITY', '확인 방법과 확인 일시는 짝. 확인 관리자는 확인 일시가 있을 때만. 대리권 확인이면 확인 관리자와 대리권 확인 내용 NOT NULL (CL-222 A 조건)',
   "(IDENTITY_VERIFICATION_METHOD_CD IS NULL) = (IDENTITY_VERIFIED_AT IS NULL) AND (IDENTITY_VERIFIED_BY_ADMIN_USER_ID IS NULL OR IDENTITY_VERIFIED_AT IS NOT NULL) AND (COALESCE(IDENTITY_VERIFICATION_METHOD_CD, '') <> 'REPRESENTATIVE_AUTHORITY' OR (IDENTITY_VERIFIED_BY_ADMIN_USER_ID IS NOT NULL AND REPRESENTATION_BASIS_CN IS NOT NULL))"),
  ('GRANTED_AFTER_IDENTITY', '수용이나 일부 제한은 본인 확인 뒤에만 (CL-222 A 조건)', "COALESCE(PRIVACY_RESULT_CD, '') NOT IN ('ACCEPTED', 'PARTIALLY_LIMITED') OR (IDENTITY_VERIFIED_AT IS NOT NULL AND RESULT_DECIDED_AT >= IDENTITY_VERIFIED_AT)"),
  ('RESULT', '결과나 조치 ⇔ 결정 일시 NOT NULL ⇔ 처리 관리자 NOT NULL. 통지는 결정 이후 (CL-86 A)',
   "(PRIVACY_RESULT_CD IS NOT NULL OR RIGHTS_ACTION_CD IS NOT NULL) = (RESULT_DECIDED_AT IS NOT NULL) AND (RESULT_DECIDED_AT IS NULL) = (PROCESSED_BY_ADMIN_USER_ID IS NULL) AND (RESULT_NOTIFIED_AT IS NULL OR (RESULT_DECIDED_AT IS NOT NULL AND RESULT_NOTIFIED_AT >= RESULT_DECIDED_AT))"),
  ('RESULT_REASON', '일부 제한·연기·거절·조치 안 함이면 결과 사유 NOT NULL (CL-86 A)', "(COALESCE(PRIVACY_RESULT_CD, 'ACCEPTED') = 'ACCEPTED' AND COALESCE(RIGHTS_ACTION_CD, '') <> 'NO_ACTION') OR RESULT_REASON_CN IS NOT NULL"),
  ('DEFERRAL', '연기 사유와 연기 종료 일자는 짝이고 개인정보 요구만. 결과가 연기면 필수. 연기 통지는 사유가 있을 때만 (CL-86 A)',
   "(DEFERRAL_REASON_CN IS NULL) = (DEFERRED_UNTIL_DT IS NULL) AND (DEFERRAL_REASON_CN IS NULL OR INQUIRY_KIND_CD = 'PRIVACY_REQUEST') AND (COALESCE(PRIVACY_RESULT_CD, '') <> 'DEFERRED' OR DEFERRAL_REASON_CN IS NOT NULL) AND (DEFERRAL_NOTIFIED_AT IS NULL OR DEFERRAL_REASON_CN IS NOT NULL)")],
 [('IX', 'INQUIRY_KIND', 'INQUIRY_ID, INQUIRY_KIND_CD', '(복합 FK)'), ('IX', 'LEGAL_DUE', 'RESULT_NOTIFIED_AT, LEGAL_DUE_AT', '(아직 통지하지 않은 요구를 기한 순으로)'), ('IX', 'DEFERRED_UNTIL_DT', 'DEFERRED_UNTIL_DT', '(연기한 요구 다시 보기)'),
  ('IX', 'IDENTITY_VERIFIED_BY', 'IDENTITY_VERIFIED_BY_ADMIN_USER_ID', '(FK)'), ('IX', 'PROCESSED_BY_ADMIN_USER_ID', 'PROCESSED_BY_ADMIN_USER_ID', '(FK)')])
_fk3(LR, 'INQUIRY_KIND', 'INQUIRY_ID, INQUIRY_KIND_CD', Q, 'INQUIRY_ID, INQUIRY_KIND_CD', '(복합 FK, 일반 문의에 붙지 못하게)')

# =========================================================== 8. 답변 템플릿 (23)
def _review3():   # 승인된 글은 고치지 않고 새 버전을 만든다. 답변 문구와 법정 문서가 같은 모양
    return ('검수', [_cd3('REVIEW_STATUS_CD', '검수 상태 코드', 'Review Status Code', '작성 중 → 검수 요청 → 승인 또는 반려. 승인된 행의 글은 고치지 않는다(서버, 매일 검증).', d3='DRAFT'),
      _adm3('WRITTEN_BY_ADMIN_USER_ID', '작성 관리자 식별 번호', 'Written By Administrator Identifier', '승인한 관리자와 달라야 한다 (CK).'), _adm3('REVIEWED_BY_ADMIN_USER_ID', '검수 관리자 식별 번호', 'Reviewed By Administrator Identifier', '승인하거나 반려한 관리자.'),
      _ts3('REVIEWED_AT', '검수 일시', 'Reviewed At', '승인·반려 ⇔ NOT NULL (CK).'), _vc3('REVIEW_COMMENT_CN', '검수 의견', 'Review Comment Content', 334, '반려면 필수 (CK).')])
_cd3_old = _cd3
def _cd3(p, ko, en, desc='', null='N', n=30, d3=''):
    c = _cd3_old(p, ko, en, desc, null, n); return c[:5] + (f"'{d3}'" if d3 else '',) + c[6:]
_put3(AT_, '상담원이 쓰는 공용 답변 문구의 한 버전 = 1행 (CL-77 A, CL-204 A). 회사 이름으로 나가는 약속이라 다른 관리자가 승인해야 쓸 수 있고, 고치면 새 버전이 된다. 메시지가 그 버전을 가리켜 틀린 문구를 받은 고객을 찾는다. 변수는 `#{고객명}`처럼 쓰고 상담원이 채워 보낸다. '
 '예: "환불 기한 안내" 버전 2.', f'선행 4, CL-75 A, CL-77 A, CL-204 A ({_B4})', '승인된 버전은 지우지 않는다(보낸 메시지의 근거). 승인 전 초안만 물리 삭제', '그 버전을 가리키는 메시지가 있는 동안',
 [('식별', [_o('ANSWER_TEMPLATE_ID', AT_), _vc3('ANSWER_TEMPLATE_CD', '답변 템플릿 코드', 'Answer Template Code', 30, '같은 문구의 여러 버전을 묶는 이름. 영문 대문자·숫자·밑줄 (CK). 예: `REFUND_PERIOD`.', 'N'),
   ('TEMPLATE_VERSION_NO', '템플릿 버전 번호', 'Template Version Number', 'INT', 'N', '', 'CK (1 이상)', '코드마다 1부터.'), _o('INQUIRY_TYPE_GROUP_CD', AT_)]),
  ('내용', [_o('TEMPLATE_TITLE_NM', AT_), _o('TEMPLATE_BODY_CN', AT_), ('TEMPLATE_VARIABLE_JSON', '템플릿 변수 목록', 'Template Variable JSON', 'JSON', 'Y', '', '', '본문에 쓴 변수 이름의 배열. 저장할 때 본문과 맞는지, 보낼 때 모두 채웠는지 본다.'), _vc3('CHANGE_REASON_CN', '변경 사유', 'Change Reason Content', 167, '앞 버전을 왜 고쳤는지. 버전 2부터 필수 (CK).')]),
  _review3(),
  ('사용', [_ts3('APPLY_START_AT', '사용 시작 일시', 'Apply Start At', '승인 뒤에만 (CK). 이 시각부터 상담 화면에 나온다.'), _ts3('APPLY_END_AT', '사용 종료 일시', 'Apply End At', '새 버전을 시작하면 같은 시각으로 끝낸다. 행사 문구는 미리 정한다.'), _o('SORT_SN', AT_), rowver()])],
 [('CODE', '코드 형식 (영문 대문자·숫자·밑줄)', "REGEXP_LIKE(ANSWER_TEMPLATE_CD, '^[A-Z][A-Z0-9_]*$', 'c')"),
  ('REVIEW', '승인·반려 ⇔ 검수 일시 NOT NULL ⇔ 검수 관리자 NOT NULL. 작성자와 다름. 반려면 의견 NOT NULL (CL-204 A)',
   "(REVIEW_STATUS_CD IN ('APPROVED', 'REJECTED')) = (REVIEWED_AT IS NOT NULL) AND (REVIEWED_AT IS NULL) = (REVIEWED_BY_ADMIN_USER_ID IS NULL) AND WRITTEN_BY_ADMIN_USER_ID IS NOT NULL AND (REVIEWED_BY_ADMIN_USER_ID IS NULL OR REVIEWED_BY_ADMIN_USER_ID <> WRITTEN_BY_ADMIN_USER_ID) AND (REVIEW_STATUS_CD <> 'REJECTED' OR REVIEW_COMMENT_CN IS NOT NULL)"),
  ('APPLY', '사용 시작은 승인된 버전만, 검수 이후. 종료는 시작 이후 (CL-204 A)', "(APPLY_START_AT IS NULL OR (REVIEW_STATUS_CD = 'APPROVED' AND APPLY_START_AT >= REVIEWED_AT)) AND (APPLY_END_AT IS NULL OR (APPLY_START_AT IS NOT NULL AND APPLY_END_AT > APPLY_START_AT))"),
  ('CHANGE_REASON', '버전 2부터 변경 사유 NOT NULL', "TEMPLATE_VERSION_NO = 1 OR CHANGE_REASON_CN IS NOT NULL"),
  ('VARIABLE', '변수 목록은 JSON 배열', "TEMPLATE_VARIABLE_JSON IS NULL OR JSON_TYPE(TEMPLATE_VARIABLE_JSON) = 'ARRAY'")],
 [('UK', 'CD_VERSION', 'ANSWER_TEMPLATE_CD, TEMPLATE_VERSION_NO', '(업무 키)'), ('IX', 'TYPE_SORT', 'INQUIRY_TYPE_GROUP_CD, SORT_SN', '(상담 화면)'), ('IX', 'WRITTEN_BY_ADMIN_USER_ID', 'WRITTEN_BY_ADMIN_USER_ID', '(FK)'), ('IX', 'REVIEWED_BY_ADMIN_USER_ID', 'REVIEWED_BY_ADMIN_USER_ID', '(FK)')])
_BY3[AT_]['ldel'] = False
_l = 'UK `UK_CLM_ANSWER_TEMPLATE_OPEN` ((CASE WHEN `APPLY_START_AT` IS NOT NULL AND `APPLY_END_AT` IS NULL THEN `ANSWER_TEMPLATE_CD` END)) (함수 UK, 끝나는 때가 없는 버전은 코드마다 하나)'; _BY3[AT_]['idx'].append(_l)
P2_SQL[AT_, 'ix', _l] = [('UK', 'UK_CLM_ANSWER_TEMPLATE_OPEN', '(CASE WHEN APPLY_START_AT IS NOT NULL AND APPLY_END_AT IS NULL THEN ANSWER_TEMPLATE_CD END)')]

# =========================================================== 9. 법정 문서 (23)
_put3(PD_, '이용약관, 개인정보 처리방침, 수집·이용 고지, 선택 동의 안내문, 법정대리인 동의 안내문의 한 버전 = 1행 (CL-78 A, CL-206 A). 다른 관리자가 승인하고, 게시한 뒤에는 고치지도 지우지도 않는다. 회원 동의 `MBR_CONSENT.TERMS_VER`와 비회원 동의가 이 버전을 값으로 가리킨다. '
 '올린 날과 시행일의 간격이 적어 둔 공지 일수보다 짧으면 DB가 거절한다. 며칠이 필요한지는 문서마다 담당자가 적는다 [확인 필요: 법무]. 첫 버전 `2026-12-01`은 고객 앱의 정적 쪽에 있던 글을 옮긴 것이다.',
 f'회원 17-2·C-93·C-284 A·C-299 A, 전시 PM-75 A, CL-78 A, CL-206 A ({_B4})', '게시한 뒤에는 지우지 않는다(동의 증빙). 게시 전 초안만 물리 삭제', '영구 (그 버전에 동의한 기록의 근거)',
 [('식별', [_o('POLICY_DOCUMENT_ID', PD_), _o('DOCUMENT_KIND_CD', PD_, cons='CK (값 목록)'), _o('CONSENT_ITEM_CD', PD_, cons='CK (값 목록)'),
   _o('DOCUMENT_VER', PD_, cons='UK (함수), CK (형식)', desc='날짜 모양 `YYYY-MM-DD`. 회원 `TERMS_VER`와 같은 값 (회원 C-299 A).')]),
  ('내용', [_o('DOCUMENT_BODY_CN', PD_), _o('DOCUMENT_BODY_HASH', PD_), _o('CHANGE_SUMMARY_DESC', PD_, desc='이전 버전과 달라진 점과 고객에게 불리한지. 공지에 그대로 쓴다. 첫 버전은 NULL.')]),
  _review3(),
  ('시행', [_o('PUBLISHED_AT', PD_, cons='', desc='고객이 볼 수 있게 올린 시각. 승인 뒤에만 (CK). 시행 전에는 "바뀔 내용"으로 보인다.'), ('REQUIRED_NOTICE_DAY_CNT', '필요한 사전 공지 일수', 'Required Notice Day Count', 'INT', 'N', '', 'CK (0 이상)', '기본값을 두지 않는다. 담당자가 문서마다 적고 승인자가 확인한다. 7일·30일 같은 기준은 [확인 필요: 법무].'),
   _o('EFFECTIVE_AT', PD_, cons=''), _o('PRIOR_NOTICE_ID', PD_, desc='바뀐다고 알린 전시 공지 `PRM_NOTICE` 값 참조. 게시할 때 공지를 함께 올린다 (CL-206 A). 첫 버전은 NULL.'),
   _ts3('PUBLICATION_CANCELED_AT', '게시 취소 일시', 'Publication Canceled At', '시행 전에 잘못을 찾아 내린 때. 시행된 버전은 취소하지 못한다 (CK). 까닭은 관리자 작업 로그.')]),
  ('운영', [rowver()])],
 [('CONSENT_ITEM', '선택 동의 안내문 ⇔ 동의 항목 NOT NULL (CL-78 A)', "(DOCUMENT_KIND_CD = 'CONSENT_NOTICE') = (CONSENT_ITEM_CD IS NOT NULL)"),
  ('DOCUMENT_VER', '버전은 `YYYY-MM-DD` 모양 (회원 C-299 A)', "REGEXP_LIKE(DOCUMENT_VER, '^[0-9]{4}-[0-9]{2}-[0-9]{2}$', 'c')"),
  ('REVIEW', '승인·반려 ⇔ 검수 일시 NOT NULL. 작성 관리자가 있으면 검수 관리자도 짝이고 서로 다름. 작성 관리자가 없는 것은 처음 옮긴 글뿐. 반려면 의견 NOT NULL (CL-206 A)',
   "(REVIEW_STATUS_CD IN ('APPROVED', 'REJECTED')) = (REVIEWED_AT IS NOT NULL) AND (CASE WHEN WRITTEN_BY_ADMIN_USER_ID IS NULL THEN REVIEWED_BY_ADMIN_USER_ID IS NULL AND DOCUMENT_VER = '2026-12-01' ELSE (REVIEWED_AT IS NULL) = (REVIEWED_BY_ADMIN_USER_ID IS NULL) AND (REVIEWED_BY_ADMIN_USER_ID IS NULL OR REVIEWED_BY_ADMIN_USER_ID <> WRITTEN_BY_ADMIN_USER_ID) END) IS TRUE AND (REVIEW_STATUS_CD <> 'REJECTED' OR REVIEW_COMMENT_CN IS NOT NULL)"),
  ('PUBLISHED', '게시는 승인된 버전만, 검수 이후 (CL-206 A)', "PUBLISHED_AT IS NULL OR (REVIEW_STATUS_CD = 'APPROVED' AND PUBLISHED_AT >= REVIEWED_AT)"),
  ('NOTICE_PERIOD', '게시 일자 + 필요한 공지 일수 ≤ 시행 일자 (CL-206 A)', "PUBLISHED_AT IS NULL OR DATE(PUBLISHED_AT) + INTERVAL REQUIRED_NOTICE_DAY_CNT DAY <= DATE(EFFECTIVE_AT)"),
  ('PUBLICATION_CANCELED', '게시 취소는 게시한 뒤, 시행 전까지만 (CL-206 A)', "PUBLICATION_CANCELED_AT IS NULL OR (PUBLISHED_AT IS NOT NULL AND PUBLICATION_CANCELED_AT >= PUBLISHED_AT AND PUBLICATION_CANCELED_AT < EFFECTIVE_AT)")],
 [('IX', 'KIND_EFFECTIVE', 'DOCUMENT_KIND_CD, CONSENT_ITEM_CD, EFFECTIVE_AT', '(지금 시행 중인 버전)'), ('IX', 'WRITTEN_BY_ADMIN_USER_ID', 'WRITTEN_BY_ADMIN_USER_ID', '(FK)'), ('IX', 'REVIEWED_BY_ADMIN_USER_ID', 'REVIEWED_BY_ADMIN_USER_ID', '(FK)')])
for _n, _c, _s in [('KIND_ITEM_VER', 'DOCUMENT_VER', '같은 문서의 같은 버전은 하나, 반려와 취소는 빼고'), ('KIND_ITEM_EFFECTIVE', 'EFFECTIVE_AT', '같은 문서가 같은 때 두 개 시행되지 않게')]:
    _e = f"(CASE WHEN REVIEW_STATUS_CD <> 'REJECTED' AND PUBLICATION_CANCELED_AT IS NULL THEN DOCUMENT_KIND_CD END), (COALESCE(CONSENT_ITEM_CD, '')), {_c}"
    _l = f'UK `UK_CLM_POLICY_DOCUMENT_{_n}` ({_e}) (함수 UK, {_s})'; _BY3[PD_]['idx'].append(_l); P2_SQL[PD_, 'ix', _l] = [('UK', f'UK_CLM_POLICY_DOCUMENT_{_n}', _e)]

# =========================================================== 코드 값과 정책값
CODES['APPLICANT_TYPE_CD'] = vals(('GUEST', '비회원', 'Guest', ''), ('MEMBER_SELF', '회원 본인', 'Member', '결과를 받을 방법만 고름'), ('LEGAL_REPRESENTATIVE', '법정대리인', 'Legal Representative', '대리권 확인 필요 (CL-87 A)'), ('DELEGATE', '위임 대리인', 'Delegate', '대리권과 위임 범위 확인 필요 (CL-87 A)'))
CODES['IDENTITY_VERIFICATION_METHOD_CD'] = vals(('MEMBER_LOGIN', '회원 로그인', 'Member Login', '비밀번호를 다시 확인'), ('IDENTITY_VERIFICATION', '본인인증', 'Identity Verification', '본인인증 업체로 이름과 생년월일까지 확인. 휴대폰 문자 인증번호와 다르다'), ('REPRESENTATIVE_AUTHORITY', '대리권 확인', 'Representative Authority', '담당자가 대리권과 요청 범위를 확인. 전화만으로는 안 됨 (CL-222 A 조건)'))
CODES['REVIEW_STATUS_CD'] = vals(('DRAFT', '작성 중', 'Draft', ''), ('REVIEW_REQUESTED', '검수 요청', 'Review Requested', ''), ('APPROVED', '승인', 'Approved', ''), ('REJECTED', '반려', 'Rejected', '의견 필수'))
_LP = {r[0]: r for r in LATER_POLICY}; _r = _LP['PRIVACY_REQUEST_LEGAL_DAYS']
POLICY.append((_r[0], _r[1], _r[2], '10', _r[4], 'CL-82 A, CL-222 A', '접수한 날부터 세는 달력일 (개인정보 보호법 시행령 41조 5항 등). 고객의 답을 기다려도 멈추지 않는다'))
_OK = '사용자 승인 2026-12-25 12:08'
POLICY += [('GUEST_VERIFICATION_VALID_PERIOD', '비회원 인증번호 유효 시간', 'Guest Verification Valid Period', '3', 'MINUTE', 'CL-221 A, ' + _OK, '보낼 때 만료 시각을 행에 적는다. 값을 바꿔도 이미 보낸 번호는 그대로'),
 ('GUEST_VERIFICATION_ATTEMPT_LIMIT', '비회원 인증 실패 한도', 'Guest Verification Attempt Limit', '5', 'COUNT', 'CL-221 A, ' + _OK, '인증번호를 틀릴 수 있는 횟수. 다시 받아도 이어서 센다'),
 ('GUEST_LOOKUP_LOCK_PERIOD', '비회원 다시 보기 잠금 시간', 'Guest Lookup Lock Period', '30', 'MINUTE', 'CL-221 A, ' + _OK, '한도만큼 틀리면 잠그고, 지나면 저절로 풀린다. 문의와 휴대폰 번호에 걸리고, 주인은 본인인증으로 바로 연다 (CL-227 수정 A)'),
 ('GUEST_ACCESS_VALID_PERIOD', '비회원 확인 뒤 볼 수 있는 시간', 'Guest Access Valid Period', '30', 'MINUTE', 'CL-221 A, ' + _OK, '확인한 그 문의 하나만. 끝나는 때를 쿠키에 적어 값을 바꿔도 이미 연 화면은 그대로'),
 ('GUEST_INQUIRY_DAILY_LIMIT', '비회원 하루 문의 한도', 'Guest Inquiry Daily Limit', '5', 'PIECE', 'CL-221 A, ' + _OK, '휴대폰 번호 하나가 하루에 낼 수 있는 문의')]
CONFIRM = [c for c in CONFIRM if c[0] not in ('정책값', '테이블 이름')] + [
 ('법률 검토', '비회원 수집 고지 문구, 보완 동안 법정 기한이 멈추는지, 권리침해 요청의 "지체 없이"를 며칠로 볼지(지금 접수 + 1일 [제안]), 약관 공지 일수.', '`CLM_INQUIRY_APPLICANT`, `CLM_INQUIRY_LEGAL_REQUEST`, `CLM_POLICY_DOCUMENT`'),
 ('평가와 상담 통화', '만족도와 악성 표시(CL-224), 채팅과 전화 연결(CL-226)은 답 대기.', '테이블 없음')]
_ORD4 = [Q, AP, LR, M_, A_, N_, F_, AT_, PD_]; T.sort(key=lambda t: _ORD4.index(t['t']))
TABLE_GROUPS = [('1:1 문의', [Q, AP, LR, M_, A_]), ('상품 Q&A', [N_]), ('안내 마스터', [F_, AT_, PD_])]
PHASE = {t['t']: '3차' for t in T}
