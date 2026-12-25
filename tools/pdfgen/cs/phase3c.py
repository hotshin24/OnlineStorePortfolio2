# 상담 평가 (CL-224 A, 16칸 예외 승인, 사용자 승인 2026-12-25 11:57, 12:20 IM-1419 B). phase3b.py 다음에 phase3.py가 실행한다. "임의로 컬럼을 늘리지 마라"
EV = 'CLM_INQUIRY_EVALUATION'
_new3(EV, '상담 평가 (만족도와 악성 표시)', 'Inquiry Evaluation', '공유 PK `INQUIRY_ID` (문의와 1:1)')
_put3(EV, '문의 한 건의 고객 만족도와 상담원의 악성 표시. 둘은 서로 영향을 주지 않는다: 낮은 점수로 악성 표시를 하지 못하고, 화면에서도 함께 보이지 않는다 (CL-224 A 조건 8). 문의와 1:1로 나눈 까닭: 문의 행은 처리하며 자주 잠기고, 평가는 끝난 뒤 고객이 따로 쓴다. '
 '16칸인 까닭: 쓰는 것만 담는다 (사용자 예외 승인). 악성 표시를 거두면 `ABUSE_` 다섯 칸을 비우고, 누가 언제 왜 거두었는지와 사유 코드를 같은 트랜잭션의 관리자 작업 로그에 남긴다(상세의 글은 고객 이름이 섞일 수 있어 옮기지 않음). 상담원별 점수는 만들지 않는다.',
 'CL-58 A, CL-84 A, CL-224 A (사용자 승인 2026-12-25 11:57), IM-1419 B (12:20)', '물리 삭제. 문의를 파기할 때 메시지보다 먼저', '문의와 같이',
 [('식별', [fk('INQUIRY_ID', '문의 식별 번호', 'Inquiry Identifier', Q, extra='PK', desc='상담이 끝날 때 만들거나, 그 전에 악성 표시를 하면 그때 만든다.')]),
  ('만족도', [_ts3('SATISFACTION_DUE_AT', '만족도 작성 기한 일시', 'Satisfaction Due At', '상담원의 답이 있는 일반·A/S 문의가 끝날 때 끝난 때 + 정책값 7일. 값이 있으면 물어본 문의이고, 달마다의 응답률은 그 달에 끝난 물어본 문의로 나눈다. 다시 문의해 열리면 아직 남기지 않은 것만 비우고, 끝날 때 다시 적는다. 정책값을 바꿔도 이미 적은 기한은 그대로.'),
   ('SATISFACTION_SCORE_VAL', '만족도 점수', 'Satisfaction Score', 'TINYINT', 'Y', '', '', '1~5. 문의마다 한 번이고 고치지 못한다. 관리자가 넣을 수 없다 (앱).'),
   _txt3('SATISFACTION_COMMENT_CN', '만족도 의견', 'Satisfaction Comment', 167, '쓰지 않아도 된다. 탈퇴 분리 보관 때 비운다. 연락처 모양은 상품 문의와 같은 규칙으로 막는다 (앱).'), _ts3('SATISFACTION_SUBMITTED_AT', '만족도 작성 일시', 'Satisfaction Submitted At', '기한 안에서만 (CK).')]),
  ('악성 표시', [('ABUSE_INQUIRY_MESSAGE_ID', '악성 표시 대상 메시지 식별 번호', 'Abuse Inquiry Message Identifier', ID, 'Y', '', '복합 FK', '욕설이나 협박이 든 그 글. 고객이 쓴 글만 (앱 검사 + 매일 검증). (`ABUSE_INQUIRY_MESSAGE_ID`, `INQUIRY_ID`) → 메시지 UK라 다른 문의의 글을 가리키지 못한다.'),
   _cd3('ABUSE_REASON_CD', '악성 표시 사유 코드', 'Abuse Reason Code', '불만이나 낮은 점수는 사유가 되지 않는다. 회원의 이용을 막지 않는다.', 'Y'), _txt3('ABUSE_DETAIL_CN', '악성 표시 상세', 'Abuse Detail Content', 167, '기타면 필수 (CK). 탈퇴 분리 보관 때 정해진 문구로 바꾼다.'),
   _adm3('ABUSE_MARKED_BY_ADMIN_USER_ID', '악성 표시 관리자 식별 번호', 'Abuse Marked By Administrator Identifier', '표시한 상담원.'), _ts3('ABUSE_MARKED_AT', '악성 표시 일시', 'Abuse Marked At', '제재를 검토할 때 되풀이를 본다.')])],
 [('SCORE', '`SATISFACTION_SCORE_VAL IS NULL OR SATISFACTION_SCORE_VAL BETWEEN 1 AND 5` (CL-58 A)', 'SATISFACTION_SCORE_VAL IS NULL OR SATISFACTION_SCORE_VAL BETWEEN 1 AND 5'),
  ('SATISFACTION', '점수 ⇔ 작성 일시. 의견은 점수가 있을 때만. 작성은 기한이 있고 기한 안에서만 (CL-224 A)', "(SATISFACTION_SCORE_VAL IS NULL) = (SATISFACTION_SUBMITTED_AT IS NULL) AND (SATISFACTION_COMMENT_CN IS NULL OR SATISFACTION_SCORE_VAL IS NOT NULL) AND (SATISFACTION_SUBMITTED_AT IS NULL OR (SATISFACTION_DUE_AT IS NOT NULL AND SATISFACTION_SUBMITTED_AT <= SATISFACTION_DUE_AT))"),
  ('ABUSE', '악성 표시의 메시지, 사유, 관리자, 일시는 함께 NULL이거나 함께 NOT NULL. 상세는 표시가 있을 때만이고 기타면 필수 (CL-224 A)', "(ABUSE_INQUIRY_MESSAGE_ID IS NULL) = (ABUSE_MARKED_AT IS NULL) AND (ABUSE_REASON_CD IS NULL) = (ABUSE_MARKED_AT IS NULL) AND (ABUSE_MARKED_BY_ADMIN_USER_ID IS NULL) = (ABUSE_MARKED_AT IS NULL) AND (ABUSE_DETAIL_CN IS NULL OR ABUSE_MARKED_AT IS NOT NULL) AND (ABUSE_REASON_CD IS NULL OR ABUSE_REASON_CD <> 'OTHER' OR ABUSE_DETAIL_CN IS NOT NULL)")],
 [('IX', 'ABUSE_MESSAGE', 'ABUSE_INQUIRY_MESSAGE_ID, INQUIRY_ID', '(복합 FK)'), ('IX', 'ABUSE_MARKED_AT', 'ABUSE_MARKED_AT', '(악성 표시한 문의만 보기)'), ('IX', 'ABUSE_MARKED_BY_ADMIN_USER_ID', 'ABUSE_MARKED_BY_ADMIN_USER_ID', '(FK)')])
_l = 'UK `UK_CLM_INQUIRY_MESSAGE_ID_INQUIRY` (`INQUIRY_MESSAGE_ID`, `INQUIRY_ID`) (상담 평가 복합 FK의 부모, CL-224 A)'
if not any('(`INQUIRY_MESSAGE_ID`, `INQUIRY_ID`)' in x for x in _BY3[M_]['idx']): _BY3[M_]['idx'].append(_l); P2_SQL[M_, 'ix', _l] = [('UK', 'UK_CLM_INQUIRY_MESSAGE_ID_INQUIRY', 'INQUIRY_MESSAGE_ID, INQUIRY_ID')]
_l = f'FK `FK_{EV}_ABUSE_MESSAGE` (`ABUSE_INQUIRY_MESSAGE_ID`, `INQUIRY_ID`) → `{M_}` (`INQUIRY_MESSAGE_ID`, `INQUIRY_ID`) (같은 문의의 글만)'; _BY3[EV]['idx'].append(_l)
P2_SQL[EV, 'ix', _l] = [('FK', f'FK_{EV}_ABUSE_MESSAGE', 'ABUSE_INQUIRY_MESSAGE_ID, INQUIRY_ID', M_, 'INQUIRY_MESSAGE_ID, INQUIRY_ID')]
CODES['ABUSE_REASON_CD'] = vals(('INSULT', '욕설·비방', 'Insult', ''), ('THREAT', '협박', 'Threat', ''), ('SEXUAL', '성적인 말', 'Sexual Remark', ''), ('REPEATED', '같은 글 되풀이', 'Repeated Message', ''), ('OTHER', '기타', 'Other', '상세 필수'))
POLICY += [('SATISFACTION_PERIOD', '만족도 작성 기간', 'Satisfaction Period', '7', 'DAY', 'CL-224 A', '상담이 끝난 뒤 남길 수 있는 기간. 끝날 때 기한을 적어 두므로 값을 바꿔도 이미 물어본 문의는 그대로'),
 ('SATISFACTION_MIN_SAMPLE', '만족도 적은 표본 기준', 'Satisfaction Minimum Sample', '10', 'COUNT', 'IM-1419 B', '한 달의 응답이 이보다 적으면 평균 옆에 표본이 적다고 알린다. 저장한 값은 바뀌지 않는다')]
CONFIRM = [(c if c[0] != '평가와 상담 통화' else ('상담 통화', '채팅과 전화 연결은 1~4차에 만들지 않음 (CL-226 A).', '테이블 없음')) for c in CONFIRM]
_ORD4.insert(3, EV); T.sort(key=lambda t: _ORD4.index(t['t'])); TABLE_GROUPS[0][1].append(EV); PHASE = {t['t']: '3차' for t in T}
