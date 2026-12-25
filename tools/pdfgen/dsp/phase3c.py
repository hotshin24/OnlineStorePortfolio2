# 전시에서 뒤이어 여는 테이블 3개: 매거진·룩북·코디와 사진 속 상품 (PM-404 B, 사용자 승인 2026-12-25 11:57, 12:13 조건), 검색 사전 (검색-임시 A 11:33, 검색-방식 수정 B 12:27, PM-419 A 11:57). phase3.py 끝에서 실행한다.
# 뺀 칸과 까닭은 docs/db/3차재설계/전시상담2_확정표_2026-12-25.md
C_, CP, SD = 'PRM_DISPLAY_CONTENT', 'PRM_DISPLAY_CONTENT_PRODUCT', 'PRM_SEARCH_DICTIONARY'
_B5 = '사용자 승인 2026-12-25 11:57'
_s, _a = _wf(C_)
_put3(C_, '코디 사진, 룩북, 매거진 1개 = 1행 (PM-69 A, PM-404 B). 글과 사진은 본문 블록 JSON에, 나온 상품은 콘텐츠 상품에 둔다. 저장하면 언제나 작성 상태이고, 공개 중에 고쳐도 고객은 앞에 승인한 판을 본다 (PM-85 A). 다른 관리자가 승인한다. 예: `CNT2612-0001` "출근룩 코디 5가지" 매거진.',
 f'주문 OC-36 B, OC-352 A, PM-69 A~PM-72 A, PM-78 A, PM-85 A~PM-87 A, PM-90 A, PM-98 A, PM-149 A, PM-404 B ({_B5}, 12:13 조건)',
 '상태로 종료·철회한다. 마지막 게시 버전의 최소 보존 일시가 지나면 일 배치가 콘텐츠 상품 → 상태 이력 → 콘텐츠 번호를 `SYS_RETIRED_KEY`로 → 이 행 순서로 지운다. 장바구니가 가리키면 그 칸을 먼저 비운다 (PM-86 A, PM-89 A). 작성 중 행은 논리 삭제', '게시 종료 + 6개월 이상 (PM-86 A)',
 [('식별', [_o('DISPLAY_CONTENT_ID', C_), _o('CONTENT_NO', C_, cons=''), _o('CONTENT_TYPE_CD', C_, desc='코디(사진 한 장), 룩북, 매거진 (PM-404 B). 스냅과 영상은 열지 않는다.'), _o('CAMPAIGN_ID', C_)]),
  ('제목·본문', [_o('CONTENT_TITLE_NM', C_), _o('SUMMARY_DESC', C_), _vc3('THUMBNAIL_IMAGE_URL', '목록 이미지 경로', 'Thumbnail Image URL', 500, '작성 상태에서만 비울 수 있다 (CK). 스토리지 경로만 저장 (PM-67 A).'),
   _vc3('THUMBNAIL_ALTERNATIVE_TEXT_CN', '목록 이미지 대체 텍스트', 'Thumbnail Alternative Text', 167, '화면 읽기 프로그램이 읽는 설명. 작성 상태에서만 비울 수 있다 (CK).'),
   _o('BODY_BLOCK_JSON', C_, desc='글, 사진(경로, 대체 텍스트, 설명), 상품 묶음 블록의 배열. 블록마다 바뀌지 않는 키가 있고 콘텐츠 상품이 그 키를 가리킨다 (PM-71 A). 글은 글자 그대로 두고 HTML을 넣지 않는다. 스타일 번호는 여기에 두지 않는다. 리뷰 사진을 쓴 블록은 출처 키 `reviewMediaId`를 두고, 저장과 승인 때 마케팅 활용 동의를 본다 (PM-149 A).'),
   ('BODY_SCHEMA_VER', '본문 JSON 구조 버전', 'Body Schema Version', 'INT', 'N', '1', 'CK (1 이상)', '블록 모양이 바뀌면 올린다.')]),
  ('사진 사용', [_ts3('USAGE_ALLOWED_UNTIL_AT', '사진 사용 허용 종료 일시', 'Usage Allowed Until At', '모델 초상권과 촬영물 계약이 끝나는 때. NULL이면 끝이 없음. 지나면 승인할 수 없고(앱), 공개 중이면 1분 작업이 종료로 바꾸고 담당에게 알린다 (PM-72 A, 12:13 조건). 화면을 그릴 때도 다시 본다. 쓴 리뷰 사진의 동의를 거두면 그 시각으로 당긴다 (PM-149 A).'), _o('USAGE_CONDITION_MEMO_CN', C_)]),
  ('대가 표시', [_o('SPONSORED_YN', C_, cons='CK (Y/N)'), _o('SPONSORSHIP_DISCLOSURE_DESC', C_, cons='')]),
  ('노출', [_o('DISPLAY_START_AT', C_, null='Y', desc='고객에게 보이기 시작하는 시각. 작성 상태에서만 비울 수 있다 (CK).'), _o('DISPLAY_END_AT', C_, cons='', desc='지나면 종료. 시작보다 뒤.'), _o('DISPLAY_CHANNEL_JSON', C_, cons='')]),
  ('상태', _s), ('검수', _a), ('운영', [rowver()])],
 [('CONTENT_NO', '`REGEXP_LIKE(CONTENT_NO, \'^CNT[0-9]{4}-[0-9]{4}$\', \'c\')` (PM-69 A)', "REGEXP_LIKE(CONTENT_NO, '^CNT[0-9]{4}-[0-9]{4}$', 'c')"), _per(), _ch(),
  ('REQUIRED', '작성 상태가 아니면 목록 이미지, 그 설명, 노출 시작이 모두 있어야 한다 (12:13 임시저장 조건)', "DISPLAY_STATUS_CD = 'DRAFT' OR (THUMBNAIL_IMAGE_URL IS NOT NULL AND THUMBNAIL_ALTERNATIVE_TEXT_CN IS NOT NULL AND DISPLAY_START_AT IS NOT NULL)"),
  ('SPONSORSHIP', '`(SPONSORED_YN = \'Y\') = (SPONSORSHIP_DISCLOSURE_DESC IS NOT NULL)` (PM-98 A)', "(SPONSORED_YN = 'Y') = (SPONSORSHIP_DISCLOSURE_DESC IS NOT NULL)")] + _wfck(),
 [('UK', 'CONTENT_NO', 'CONTENT_NO', ''), ('IX', 'CAMPAIGN_ID', 'CAMPAIGN_ID', '(FK)'), ('IX', 'USAGE_ALLOWED_UNTIL_AT', 'USAGE_ALLOWED_UNTIL_AT', '(사용 기한 작업)')] + _wfix('DISPLAY_START_AT'))
_put3(CP, '코디 사진이나 매거진에 나온 상품 (PM-70 A, PM-404 B). 15칸: 쓰는 칸만 두었고 20칸 미만은 PM-207 A로 예외 승인(13:13). 사진 위 자리는 사진 크기에 대한 비율이라 PC와 휴대폰에서 같은 곳을 가리킨다. 고객에게는 점과 함께 상품 목록도 언제나 보인다 (12:13 조건). 판매 중지나 품절은 읽을 때 상품에서 다시 확인한다. 저장할 때 목록을 통째로 바꾼다.',
 f'PM-61 A, PM-70 A, PM-404 B ({_B5}, 12:13 조건)', '물리 삭제. 콘텐츠를 저장할 때 바꾸고, 콘텐츠를 지울 때 먼저', '콘텐츠와 같이. 고객에게 보인 상품 목록은 게시 버전 이력에 남는다',
 [('식별', [_o('DISPLAY_CONTENT_PRODUCT_ID', CP), _o('DISPLAY_CONTENT_ID', CP), ('BODY_BLOCK_KEY_VAL', '본문 블록 키', 'Body Block Key Value', 'VARCHAR(50)', 'N', '', '', '이 상품이 나오는 본문 블록의 키. 그 키의 블록이 있는지는 저장 때 앱이 본다.')]),
  ('상품', [_o('STYLE_ID', CP), _o('STYLE_COLOR_ID', CP, null='N', desc='사진 속 컬러. (`STYLE_ID`, `STYLE_COLOR_ID`) → 상품 스타일 컬러 UK.'), ('WORN_SKU_ID', '착용 사이즈 SKU 식별 번호', 'Worn SKU Identifier', ID, 'Y', '', '복합 FK', '모델이 입은 사이즈. "모델 착용 M". (`WORN_SKU_ID`, `STYLE_COLOR_ID`) → 상품 SKU UK라 다른 컬러의 사이즈를 적지 못한다.')]),
  ('자리', [_o('TAG_POSITION_X_RT', CP, cons='', desc='사진 왼쪽에서 % (0~100, 소수 둘째 자리). 가로와 세로는 함께 있거나 함께 없다.'), _o('TAG_POSITION_Y_RT', CP, cons='', desc='사진 위에서 %.'), _o('SORT_SN', CP, desc='블록 안 상품 목록의 순서.')])],
 [('POSITION', '가로·세로 자리는 함께 NULL이거나 함께 0~100 (PM-70 A)', '(TAG_POSITION_X_RT IS NULL) = (TAG_POSITION_Y_RT IS NULL) AND (TAG_POSITION_X_RT IS NULL OR (TAG_POSITION_X_RT BETWEEN 0 AND 100 AND TAG_POSITION_Y_RT BETWEEN 0 AND 100))')],
 [('UK', 'BLOCK_COLOR', 'DISPLAY_CONTENT_ID, BODY_BLOCK_KEY_VAL, STYLE_COLOR_ID', '(한 블록에 같은 컬러는 한 번)'), ('IX', 'WORN_SKU', 'WORN_SKU_ID, STYLE_COLOR_ID', '(복합 FK)'), ('IX', 'STYLE_COLOR', 'STYLE_ID, STYLE_COLOR_ID', '(복합 FK, 상품 상세 "이 상품 코디")')])
_fk3(CP, 'STYLE_COLOR', 'STYLE_ID, STYLE_COLOR_ID', 'PRD_STYLE_COLOR', 'STYLE_ID, STYLE_COLOR_ID', '(같은 스타일의 컬러만)')
_fk3(CP, 'WORN_SKU', 'WORN_SKU_ID, STYLE_COLOR_ID', 'PRD_SKU', 'SKU_ID, STYLE_COLOR_ID', '(그 컬러의 사이즈만)')
_BY3[SD]['ldel'] = False   # 지우지 않고 끝냄으로 바꾼다. 앞 상태로 되돌릴 수 있어야 한다 (13:03 조건 8)
_put3(SD, '동의어, 추천 검색어, 금칙어 (PM-83 A). 상품 검색은 MySQL로 하므로 쓰는 중이 되면 바로 쓴다. 검색 방식을 나중에 바꿔도 같은 사전을 쓴다 (검색-방식 수정 B). 내용은 고치지 않고 새 행으로 다시 낸다: 새 행이 쓰는 중이 되는 트랜잭션이 앞 행을 끝낸다. 되돌리기는 지금 행을 끝내고 앞 행을 다시 쓰는 중으로 바꾼다. '
 '금칙어는 넣은 사람이 아닌 관리자가 승인해야 쓰이고, 그만 쓰는 것은 바로 된다 (IM-1421 A). 상품평과 상품 Q&A는 저장을 막고, 1:1 문의는 막지 않고 상담원에게 표시만 한다 (IM-1422 A). 금칙어는 욕설 같은 표현만이고, "별로예요", "환불" 같은 불만의 말은 넣지 않는다. 예: 동의어 "트위드 자켓" → ["트위드 재킷"].',
 'PM-83 A, PM-84 A, PM-116 A, 검색-임시 A (11:33), PM-419 A (11:57), 검색-방식 수정 B (12:27), IM-1421 A·IM-1422 A와 조건 8 (13:03)', '물리 삭제하지 않는다. 그만 쓰면 끝냄 상태로 바꾼다', '계속. 왜 막았는지 답할 근거와 되돌릴 앞 상태',
 [('단어', [_o('SEARCH_DICTIONARY_ID', SD), _o('DICTIONARY_TYPE_CD', SD), _o('KEYWORD_VAL', SD), _o('NORMALIZED_KEYWORD_VAL', SD, desc='공백과 기호를 빼고 소문자로 (앱). 같은 단어를 찾고 금칙어를 견줄 때 쓴다.'),
   _o('TARGET_KEYWORD_JSON', SD, cons='', desc='동의어면 필수 배열. 예: `["트위드 재킷", "트위드재킷"]`.'), yn('BIDIRECTIONAL_YN', '양방향 동의어 여부', 'Bidirectional Yes or No', 'N', '자켓 ↔ 재킷은 양방향, 아우터 → 코트는 한 방향(코트를 찾는데 아우터 전부가 나오지 않게). 동의어만 Y.'),
   _o('ACTIVE_KEYWORD_KEY_VAL', SD, typ='VARCHAR(80)', desc="`CASE WHEN DICTIONARY_STATUS_CD IN ('REVIEW_REQUESTED', 'ACTIVE') THEN CONCAT(DICTIONARY_TYPE_CD, ':', DICTIONARY_STATUS_CD, ':', NORMALIZED_KEYWORD_VAL) END`. 같은 유형·단어는 쓰는 중에 하나, 승인 대기에 하나.")]),
  ('금칙어', [_cd3('BLOCKED_REASON_CD', '금칙어 사유 코드', 'Blocked Keyword Reason Code', '금칙어면 필수. 불만이나 부정적인 말을 막는 사유는 없다 (PM-419 A 조건).', 'Y'),
   _cd3('MATCH_METHOD_CD', '금칙어 찾는 방법 코드', 'Match Method Code', '금칙어면 필수. 띄어 쓴 낱말 하나와 같을 때만, 또는 글자가 들어 있으면.', 'Y'),
   ('EXCEPTION_KEYWORD_JSON', '예외 낱말 목록', 'Exception Keyword JSON', 'JSON', 'Y', '', '', '금칙어가 들어 있어도 되는 말. 예: 금칙어 "새끼"의 예외 `["새끼손가락"]`. 예외를 지운 뒤 남은 글에서 금칙어를 찾는다.'),
   yn('SEARCH_APPLIED_YN', '검색 적용 여부', 'Search Applied Yes or No', 'N', '추천 검색어와 검색어 기록 화면에서 숨긴다. 찾기 자체는 막지 않는다.'), yn('REVIEW_APPLIED_YN', '상품평 적용 여부', 'Review Applied Yes or No', 'N', '상품평과 판매자 답글을 저장할 때 막는다. 어느 말이 걸렸는지 보여 준다.'),
   yn('QNA_APPLIED_YN', '상품 문의 적용 여부', 'Product Q&A Applied Yes or No', 'N', '모두가 보는 상품 Q&A의 질문과 답을 저장할 때 막는다.'), yn('INQUIRY_APPLIED_YN', '1:1 문의 표시 여부', 'Inquiry Applied Yes or No', 'N', '막지 않고 상담원 화면에 "거친 말이 있음"만 보인다. 욕설이 있어도 환불이나 개인정보 요구는 접수한다 (IM-1422 A).')]),
  ('노출', [_o('SORT_SN', SD), _o('DISPLAY_START_AT', SD), _o('DISPLAY_END_AT', SD, cons='')]),
  ('등록·승인', [_cd3('DICTIONARY_STATUS_CD', '사전 상태 코드', 'Dictionary Status Code', '승인 대기, 쓰는 중, 반려, 끝냄. 동의어와 추천 검색어는 바로 쓰는 중. 바꿀 때마다 관리자 작업 로그 1행. UPDATE 조건에 이전 상태를 넣는다.', n=20), _ts3('STATUS_CHANGED_AT', '상태 변경 일시', 'Status Changed At', '마지막 상태 변경 시각.', 'N'),
   _vc3('REGISTRATION_REASON_CN', '등록 사유', 'Registration Reason Content', 167, '금칙어면 필수 (CK). 왜 막는지 답할 근거. 예: 결과 없는 검색어 주 120회.'), _adm3('REGISTERED_BY_ADMIN_USER_ID', '등록 관리자 식별 번호', 'Registered By Administrator Identifier', '이 행을 낸 관리자.'),
   _ts3('IMPACT_CHECKED_AT', '영향 확인 일시', 'Impact Checked At', '낼 때 서버가 최근 글에 견줘 본 때. 금칙어면 필수 (13:03 조건 8).'), ('IMPACT_CHECKED_CNT', '영향 확인 글 수', 'Impact Checked Count', 'INT', 'Y', '', '', '견줘 본 최근 글의 수. 예: 1,240.'),
   ('IMPACT_MATCHED_CNT', '영향 받는 글 수', 'Impact Matched Count', 'INT', 'Y', '', '', '그 가운데 걸리는 수. 예: 87. 승인하는 사람이 너무 넓은 낱말을 알아차린다. 걸린 글은 저장하지 않고 화면에서 그때 찾는다.'),
   _adm3('REVIEWED_BY_ADMIN_USER_ID', '승인·반려 관리자 식별 번호', 'Reviewed By Administrator Identifier', '금칙어를 승인하거나 돌려보낸 관리자. 등록 관리자와 다르다 (CK).', 'Y'), _ts3('REVIEWED_AT', '승인·반려 일시', 'Reviewed At', '승인·반려 관리자와 함께 NULL / NOT NULL.'), _vc3('REJECTION_REASON_CN', '반려 사유', 'Rejection Reason Content', 167, '반려면 필수.'),
   fk('PREVIOUS_SEARCH_DICTIONARY_ID', '앞 행 식별 번호', 'Previous Search Dictionary Identifier', SD, 'Y', desc='이 행이 대신하는 행. 고친 이력을 잇고, 되돌릴 때 이 행을 다시 쓴다. 처음 넣은 것은 NULL.'), rowver()])],
 [_per(), ('SYNONYM', '`(DICTIONARY_TYPE_CD = \'SYNONYM\') = (TARGET_KEYWORD_JSON IS NOT NULL)`이고 1개 이상인 배열. 양방향은 동의어만 (PM-83 A)', "(DICTIONARY_TYPE_CD = 'SYNONYM') = (TARGET_KEYWORD_JSON IS NOT NULL) AND (TARGET_KEYWORD_JSON IS NULL OR (JSON_TYPE(TARGET_KEYWORD_JSON) = 'ARRAY' AND JSON_LENGTH(TARGET_KEYWORD_JSON) >= 1)) AND (BIDIRECTIONAL_YN = 'N' OR DICTIONARY_TYPE_CD = 'SYNONYM')"),
  ('BLOCKED', '금칙어 ⇔ 사유 코드 ⇔ 찾는 방법. 금칙어면 등록 사유 필수이고 정규화한 단어가 두 글자 이상. 예외 낱말과 적용 여부는 금칙어만 (PM-419 A)', "(DICTIONARY_TYPE_CD = 'BLOCKED') = (BLOCKED_REASON_CD IS NOT NULL) AND (DICTIONARY_TYPE_CD = 'BLOCKED') = (MATCH_METHOD_CD IS NOT NULL) AND (DICTIONARY_TYPE_CD <> 'BLOCKED' OR (REGISTRATION_REASON_CN IS NOT NULL AND CHAR_LENGTH(NORMALIZED_KEYWORD_VAL) >= 2)) AND (DICTIONARY_TYPE_CD = 'BLOCKED' OR (EXCEPTION_KEYWORD_JSON IS NULL AND SEARCH_APPLIED_YN = 'N' AND REVIEW_APPLIED_YN = 'N' AND QNA_APPLIED_YN = 'N' AND INQUIRY_APPLIED_YN = 'N'))"),
  ('IMPACT', '금칙어 ⇔ 영향 확인 일시와 두 수가 모두 있음. 걸리는 수는 견줘 본 수 이하 (13:03 조건 8)', "(DICTIONARY_TYPE_CD = 'BLOCKED') = (IMPACT_CHECKED_AT IS NOT NULL) AND (IMPACT_CHECKED_AT IS NULL) = (IMPACT_CHECKED_CNT IS NULL) AND (IMPACT_CHECKED_AT IS NULL) = (IMPACT_MATCHED_CNT IS NULL) AND (IMPACT_CHECKED_CNT IS NULL OR (IMPACT_MATCHED_CNT >= 0 AND IMPACT_MATCHED_CNT <= IMPACT_CHECKED_CNT))"),
  ('REVIEW', '금칙어가 쓰는 중이거나 반려면 승인·반려 관리자 필수이고 등록 관리자와 다름. 승인 대기면 없음. 금칙어가 아니면 승인 칸을 쓰지 않고 승인 대기·반려 상태가 없음. 반려 ⇔ 반려 사유 (IM-1421 A)', "(REVIEWED_BY_ADMIN_USER_ID IS NULL) = (REVIEWED_AT IS NULL) AND (REVIEWED_BY_ADMIN_USER_ID IS NULL OR REVIEWED_BY_ADMIN_USER_ID <> REGISTERED_BY_ADMIN_USER_ID) AND (DICTIONARY_STATUS_CD <> 'REVIEW_REQUESTED' OR REVIEWED_AT IS NULL) AND (CASE WHEN DICTIONARY_TYPE_CD = 'BLOCKED' THEN DICTIONARY_STATUS_CD NOT IN ('ACTIVE', 'REJECTED') OR REVIEWED_AT IS NOT NULL ELSE REVIEWED_AT IS NULL AND DICTIONARY_STATUS_CD IN ('ACTIVE', 'ENDED') END) IS TRUE AND (DICTIONARY_STATUS_CD = 'REJECTED') = (REJECTION_REASON_CN IS NOT NULL)")],
 [('UK', 'ACTIVE_KEYWORD_KEY_VAL', 'ACTIVE_KEYWORD_KEY_VAL', '(같은 유형·단어는 쓰는 중 하나, 승인 대기 하나)'), ('IX', 'TYPE_STATUS_SORT', 'DICTIONARY_TYPE_CD, DICTIONARY_STATUS_CD, SORT_SN', '(유형마다 쓰는 중인 것 읽기, 승인 대기 목록)'), ('IX', 'REGISTERED_BY_ADMIN_USER_ID', 'REGISTERED_BY_ADMIN_USER_ID', '(FK)'),
  ('IX', 'REVIEWED_BY_ADMIN_USER_ID', 'REVIEWED_BY_ADMIN_USER_ID', '(FK)'), ('IX', 'PREVIOUS_SEARCH_DICTIONARY_ID', 'PREVIOUS_SEARCH_DICTIONARY_ID', '(자기 FK)')])
CODES['DICTIONARY_STATUS_CD'] = vals(('REVIEW_REQUESTED', '승인 대기', 'Review Requested', '금칙어만'), ('ACTIVE', '쓰는 중', 'Active', ''), ('REJECTED', '반려', 'Rejected', '금칙어만. 사유 필수'), ('ENDED', '끝냄', 'Ended', '그만 쓰거나 새 행으로 바뀜. 되돌리면 다시 쓰는 중'))
CODES['MATCH_METHOD_CD'] = vals(('EXACT_WORD', '그 낱말만', 'Exact Word', '띄어 쓴 낱말 하나와 같을 때'), ('CONTAINS', '글자가 들어 있으면', 'Contains', '예외 낱말을 함께 살핀다'))
CODES['CONTENT_TYPE_CD'] = vals(('LOOK', '코디', 'Look', '사진 한 장'), ('MAGAZINE', '매거진', 'Magazine', ''), ('LOOKBOOK', '룩북', 'Lookbook', ''))   # 스냅·영상의 번호는 비워 둔다
CODES['BLOCKED_REASON_CD'] = vals(('PROFANITY', '욕설·비방', 'Profanity', ''), ('SEXUAL', '성적인 말', 'Sexual Expression', ''), ('HATE', '차별·혐오', 'Hate Expression', ''), ('ILLEGAL_ADVERTISEMENT', '불법 광고', 'Illegal Advertisement', '도박, 성매매 등'))
exec(compile(open(os.path.join(os.path.dirname(os.path.abspath(__file__)), 'phase3d.py'), encoding='utf-8').read(), 'phase3d.py', 'exec'))
