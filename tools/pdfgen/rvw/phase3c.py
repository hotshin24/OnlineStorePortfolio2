# 상품평 3차에서 뒤이어 더하는 칸 (사용자 승인 2026-12-25 11:57 PM-417 B, 12:20 답글-숨김 조건부 B). phase3.py 끝에서 이 파일을 실행한다.
# 뺀 칸과 까닭은 docs/db/3차재설계/전시상담2_확정표_2026-12-25.md
def _grp(tn, g): return next(x for x in _BY3[tn]['cols'] if x[0] == g)[1]
def _addck(tn, n, s, e): _BY3[tn]['check'].append(s); P2_SQL[tn, 'ck', s] = [('CK', f'CK_{tn}_{n}', e)]
def _swapix(tn, old, n, cs, s):
    i = next(k for k, x in enumerate(_BY3[tn]['idx']) if f'`UK_{tn}_{old}`' in x); del P2_SQL[tn, 'ix', _BY3[tn]['idx'][i]]
    line = f'UK `UK_{tn}_{n}` ({cs}) {s}'; _BY3[tn]['idx'][i] = line; P2_SQL[tn, 'ix', line] = [('UK', f'UK_{tn}_{n}', cs)]
# 1. 체형 공개 (PM-417 B): 이 리뷰에 보일지는 쓸 때 고른다. 몸무게는 받지 않는다
_g = _grp(S, '체형'); _k = [c[0] for c in _g].index('BODY_CONSENT_ID') + 1
_g.insert(_k, yn('BODY_DISCLOSED_YN', '체형 공개 여부', 'Body Information Disclosed Yes or No', 'N', '이 리뷰에 키와 평소 사이즈를 보일지 작성자가 쓸 때 고른다. 고르지 않으면 보이지 않는다 (PM-417 B). 적지 않아도 리뷰를 쓸 수 있다. 회원 설정의 공개 범위는 처음 값으로만 쓴다. 동의를 거두면 체형을 지우며 N으로 바꾼다.'))
_grp(S, '체형')[:] = [c[:7] + (('받지 않는다. 언제나 NULL (PM-417 B, CK).' if c[0] == 'WEIGHT_KG_VAL' else c[7].replace('공개 범위는 리뷰 행에 두지 않고 조회 때 회원 설정 `BODY_REVIEW_DISCLOSURE_CD`를 읽는다 (PM-109 A, 회원 24-8).', '보일지는 `BODY_DISCLOSED_YN` (PM-417 B, PM-109 A를 바꿈).')),) for c in _g]
_addck(S, 'BODY_DISCLOSED', '공개 Y는 작성자 본인의 체형이고 값이 하나라도 있을 때만 (PM-417 B)', f"BODY_DISCLOSED_YN = 'N' OR (WEARER_TYPE_CD = 'WRITER' AND BODY_CONSENT_ID IS NOT NULL AND NOT ({_NOBODY}))")
_addck(S, 'NO_WEIGHT', '몸무게는 받지 않는다 (PM-417 B)', 'WEIGHT_KG_VAL IS NULL')
# 2. 판매자 답글의 임시 숨김 (답글-숨김 조건부 B): 노출 제한 표를 함께 쓴다. 상품평의 상태는 바뀌지 않는다
_g = _grp(M_, '식별'); _k = [c[0] for c in _g].index('REVIEW_MEDIA_ID')
_g.insert(_k, _cd3('MODERATION_TARGET_CD', '노출 제한 대상 코드', 'Moderation Target Code', '리뷰 전체, 사진 한 장, 판매자 답글. 답글 행은 리뷰의 `CURRENT_REVIEW_MODERATION_ID`에 넣지 않고 상품평의 상태, 별점, 집계를 바꾸지 않는다 (12-25 12:20 조건).', d="'REVIEW'"))
_addck(M_, 'TARGET', '대상이 사진 ⇔ `REVIEW_MEDIA_ID` NOT NULL. 답글이면 권리침해 임시조치와 이의제기 칸은 쓰지 않는다',
 "(MODERATION_TARGET_CD = 'MEDIA') = (REVIEW_MEDIA_ID IS NOT NULL) AND (MODERATION_TARGET_CD <> 'SELLER_REPLY' OR (TEMP_MEASURE_END_AT IS NULL AND RIGHTS_REQUEST_RECEIVED_AT IS NULL AND OBJECTION_AT IS NULL))")
_swapix(M_, 'ACTIVE', 'ACTIVE', "(CASE WHEN MODERATION_STATUS_CD = 'ACTIVE' THEN REVIEW_ID END), MODERATION_TARGET_CD, (COALESCE(REVIEW_MEDIA_ID, 0))", '(함수 UK, 진행 중은 리뷰 전체에 하나·사진마다 하나·답글에 하나, PM-430 A)')
_g = _grp(P, '신고'); _k = [c[0] for c in _g].index('REVIEW_MEDIA_ID') + 1
_g[_k:_k] = [_ts3('REPORTED_REPLY_WRITTEN_AT', '신고 당시 답글 작성 일시', 'Reported Reply Written At', '신고할 때 보던 답글을 마지막으로 고친 때(고친 적이 없으면 처음 쓴 때). 지금 답글과 같은 신고만 숨길지 셀 때 센다. 답글이 바뀌면 같은 회원도 다시 신고할 수 있다.'),
 _adm3('REPORTED_REPLY_WRITER_ADMIN_USER_ID', '신고 당시 답글 작성 관리자 식별 번호', 'Reported Reply Writer Administrator Identifier', '신고당한 답글을 쓰거나 마지막으로 고친 관리자. 답글을 고치면 리뷰 행의 작성자가 바뀌므로 신고 때 적어 둔다. 이 관리자는 그 신고를 처리하지 못한다 (CK).')]
_addck(P, 'REPLY', '대상이 답글 ⇔ 신고 당시 답글의 작성 일시와 작성 관리자 NOT NULL', "(REPORT_TARGET_CD = 'SELLER_REPLY') = (REPORTED_REPLY_WRITTEN_AT IS NOT NULL) AND (REPORT_TARGET_CD = 'SELLER_REPLY') = (REPORTED_REPLY_WRITER_ADMIN_USER_ID IS NOT NULL)")
_addck(P, 'REPLY_WRITER', '답글 신고의 처리 관리자 ≠ 그 답글의 작성 관리자. 처리하기 전에는 통과 (12-25 12:20 조건)', 'PROCESSED_BY_ADMIN_USER_ID IS NULL OR REPORTED_REPLY_WRITER_ADMIN_USER_ID IS NULL OR PROCESSED_BY_ADMIN_USER_ID <> REPORTED_REPLY_WRITER_ADMIN_USER_ID')
_swapix(P, 'ONCE', 'ONCE', "REVIEW_ID, REPORTER_MEMBER_ID, REPORT_TARGET_CD, (CASE WHEN REPORT_TARGET_CD = 'SELLER_REPLY' THEN 0 ELSE REPORTED_EDIT_CNT END), (COALESCE(REVIEW_MEDIA_ID, 0)), (COALESCE(REPORTED_REPLY_WRITTEN_AT, TIMESTAMP '1970-01-01 00:00:00'))", '(함수 UK, 글·사진은 글이 바뀌면, 답글은 답글이 바뀌면 다시, PM-410 A)')
_l = f'IX `IX_{P}_REPLY_WRITER` (`REPORTED_REPLY_WRITER_ADMIN_USER_ID`) (FK)'; _BY3[P]['idx'].append(_l); P2_SQL[P, 'ix', _l] = [('IX', f'IX_{P}_REPLY_WRITER', 'REPORTED_REPLY_WRITER_ADMIN_USER_ID')]
CODES['MODERATION_TARGET_CD'] = vals(('REVIEW', '리뷰 전체', 'Review', '기본'), ('MEDIA', '사진', 'Media', '그 사진 한 장'), ('SELLER_REPLY', '판매자 답글', 'Seller Reply', '고객의 상품평은 그대로'))
POLICY.append(('REVIEW_REPLY_REPORT_MIN_JOIN_DAYS', '답글 신고를 세는 최소 가입 일수', 'Reply Report Minimum Join Days', '7', 'DAY', '답글-숨김 조건부 B', '가입한 지 이 일수가 안 된 회원의 답글 신고는 자동 숨김에 세지 않는다. 신고는 받아 담당자에게 보인다. 이미 숨긴 것은 값을 바꿔도 그대로'))
# 신고 취소 (12-25 13:13 조건 4): 칸은 늘리지 않고 결과 값 하나. 취소해도 이미 숨긴 것은 담당자가 판단할 때까지 그대로 둔다
CODES['REPORT_RESULT_CD'] = CODES['REPORT_RESULT_CD'] + [('CANCELED', '신고 취소', 'Canceled', '담당자가 처리하기 전에 신고한 회원이 거둠. 처리 일시가 거둔 때다. 세지 않고, 같은 글을 다시 신고하지 못한다', 4)]
_s = next(x for x in _BY3[P]['check'] if x.startswith('결과가 대기 ⇔')); _BY3[P]['check'].remove(_s); _e = P2_SQL.pop((P, 'ck', _s))[0][2]
_s = _s.replace('기각이면 처리 의견 NOT NULL', '기각이면 처리 의견 NOT NULL. 회원이 취소하면 처리 관리자 없음'); _BY3[P]['check'].append(_s)
P2_SQL[P, 'ck', _s] = [('CK', f'CK_{P}_PROCESSED', _e + " AND (REPORT_RESULT_CD <> 'CANCELED' OR PROCESSED_BY_ADMIN_USER_ID IS NULL)")]
