# 전시에서 세 번째로 여는 테이블 5개: 메인 편성 페이지·섹션·아이템 (PM-199 A), 전시 카테고리와 편입 규칙 (PM-401 A). 사용자 승인 2026-12-25 11:33. phase3c.py 끝에서 실행한다.
# 뺀 칸과 까닭은 docs/db/3차재설계/메인메뉴_확정표_2026-12-25.md. 편입 결과 캐시와 편입 아웃박스는 만들지 않는다 (목록을 열 때 바로 계산, PM-401 A).
PG, SC, IT, DC, DR = 'PRM_DISPLAY_PAGE', 'PRM_DISPLAY_SECTION', 'PRM_DISPLAY_SECTION_ITEM', 'PRM_DISPLAY_CATEGORY', 'PRM_DISPLAY_RULE'
_B6 = '사용자 승인 2026-12-25 11:33'
_OLD3[PG]['DISPLAY_STATUS_CD'], _OLD3[PG]['STATUS_CHANGED_AT'] = _OLD3[C_]['DISPLAY_STATUS_CD'], _OLD3[C_]['STATUS_CHANGED_AT']
_s, _a = _wf(PG)
_s[0] = _o('DISPLAY_STATUS_CD', PG, desc='작성, 검수 대기, 예약, 공개, 종료, 철회, 긴급 숨김. 한 화면 전체를 한 번에 승인한다 (PM-199 A). 고객 화면은 예약이나 공개이면서 시작했고 끝나지 않은 판 가운데 시작이 가장 늦은 것이라, 작업이 늦어도 제때 바뀐다. 긴급 숨김이면 그 앞 판이 바로 보인다. 상태 변경마다 `SYS_STATUS_HIST` 1행. UPDATE 조건에 이전 상태를 넣는다.')
_put3(PG, '메인 화면의 판 하나 = 1행 (PM-63 A, PM-199 A). 고칠 때마다 앞 판을 베낀 새 판을 만들고 다른 관리자가 한 화면 전체를 승인한다. 승인한 판은 고치지 않으므로 이 행과 섹션·아이템이 그대로 "그때 보인 화면"의 기록이다(게시 버전 이력을 따로 만들지 않음). '
 '지금은 메인만 연다. 카테고리 메인·브랜드관·랜딩은 유형과 대상 칸만 있고 서버가 거절한다. 보일 판이 없거나 API가 실패하면 고객 앱의 설정값을 보인다. 예: 메인 7판 "겨울 코트", 12-02 00:00부터.',
 f'PM-63 A, PM-64 A, PM-68 A, PM-78 A, PM-199 A ({_B6})',
 '종료·철회한 판은 종료 + 6개월 뒤 일 배치가 아이템 → 섹션 → 상태 이력 → 이 행 순서로 지운다. 뒤 판이 앞 판으로 가리키면 그 칸을 먼저 비운다. 작성 중 행은 논리 삭제', '종료 + 6개월 이상 (PM-86 A)',
 [('식별', [_o('DISPLAY_PAGE_ID', PG), _o('PAGE_TYPE_CD', PG), _o('DISPLAY_CATEGORY_ID', PG), _o('BRAND_ID', PG), _o('LANDING_PATH_KEY_VAL', PG, cons=''),
   ('PAGE_KEY_VAL', '화면 키 (생성)', 'Page Key Value', 'VARCHAR(80)', 'N', '', '생성 컬럼 (STORED)', "`CONCAT(PAGE_TYPE_CD, ':', COALESCE(CAST(DISPLAY_CATEGORY_ID AS CHAR), CAST(BRAND_ID AS CHAR), LANDING_PATH_KEY_VAL, '0'))`. 같은 화면의 판을 묶는다. 메인은 `HOME:0`."),
   ('PAGE_VER', '판 번호', 'Page Version', 'INT', 'N', '', 'CK (1 이상)', '같은 화면 안에서 1부터. 두 사람이 동시에 새 판을 만들면 UK가 하나를 막고 다시 매긴다.'), _o('PAGE_NM', PG),
   fk('PREVIOUS_DISPLAY_PAGE_ID', '베낀 앞 판 식별 번호', 'Previous Display Page Identifier', PG, 'Y', desc='이 판을 만들 때 베낀 판. 승인하는 사람이 무엇이 바뀌었는지 견준다. 되돌리기는 예전 판을 베낀 새 판이다.'),
   _vc3('CHANGE_REASON_CN', '바꾼 내용과 이유', 'Change Reason Content', 167, '작성 상태에서만 비울 수 있다 (CK). 예: 블랙프라이데이가 끝나 겨울 코트로 바꿈.')]),
  ('검색·공유', [_vc3('META_TITLE_NM', '검색용 제목', 'Meta Title Name', 100, '검색 결과와 브라우저 탭의 제목. 상품 상세와 같은 이름. NULL이면 앱의 기본 제목.'), _vc3('META_DESC', '검색용 설명', 'Meta Description', 200, 'NULL이면 앱의 기본 설명.'), _vc3('SHARE_IMAGE_URL', '공유 대표 이미지 경로', 'Share Image URL', 500, '메신저로 보낸 링크의 그림. NULL이면 앱의 기본 그림.')]),
  ('노출', [_ts3('DISPLAY_START_AT', '노출 시작 일시', 'Display Start At', '이 시각부터 보인다. 작성 상태에서만 비울 수 있다 (CK).'), _ts3('DISPLAY_END_AT', '노출 종료 일시', 'Display End At', '이 시각이 되면 그 앞 판으로 돌아간다. NULL이면 다음 판이 시작할 때까지. 시작보다 뒤 (CK). 예: 사흘 동안만 쓰는 행사 화면.'),
   ('APPROVED_START_AT', '승인된 시작 일시 (생성)', 'Approved Start At', TS, 'Y', '', '생성 컬럼 (STORED)', "`CASE WHEN DISPLAY_STATUS_CD IN ('SCHEDULED', 'PUBLISHED') THEN DISPLAY_START_AT END`. UK로 같은 화면에서 같은 시각에 시작하는 승인된 판을 하나로 막는다.")]),
  ('상태', _s), ('검수', _a), ('운영', [_o('RESPONSIBLE_ADMIN_USER_ID', PG), rowver()[:7] + ('섹션이나 아이템만 고쳐도 올린다. 두 담당자가 같은 판을 열어 두면 늦게 저장한 쪽이 거절된다.',)])],
 [('TARGET', '메인은 대상 칸이 모두 NULL, 카테고리 메인은 전시 카테고리만, 브랜드관은 브랜드만, 랜딩은 경로 키만 (PM-64 A)',
   "(PAGE_TYPE_CD = 'CATEGORY_MAIN') = (DISPLAY_CATEGORY_ID IS NOT NULL) AND (PAGE_TYPE_CD = 'BRAND') = (BRAND_ID IS NOT NULL) AND (PAGE_TYPE_CD = 'LANDING') = (LANDING_PATH_KEY_VAL IS NOT NULL)"),
  ('LANDING_PATH', '랜딩 경로 키는 영문 소문자·숫자·하이픈 2~50자', "LANDING_PATH_KEY_VAL IS NULL OR REGEXP_LIKE(LANDING_PATH_KEY_VAL, '^[a-z0-9-]{2,50}$', 'c')"), _per(),
  ('REQUIRED', '작성 상태가 아니면 노출 시작과 바꾼 이유가 있어야 한다', "DISPLAY_STATUS_CD = 'DRAFT' OR (DISPLAY_START_AT IS NOT NULL AND CHANGE_REASON_CN IS NOT NULL)")] + _wfck(),
 [('UK', 'PAGE_VER', 'PAGE_KEY_VAL, PAGE_VER', ''), ('UK', 'APPROVED_START', 'PAGE_KEY_VAL, APPROVED_START_AT', '(지금 보일 판 찾기. 같은 시각에 시작하는 승인된 판은 하나)'), ('IX', 'DISPLAY_CATEGORY_ID', 'DISPLAY_CATEGORY_ID', '(FK)'), ('IX', 'BRAND_ID', 'BRAND_ID', '(FK)'),
  ('IX', 'PREVIOUS_DISPLAY_PAGE_ID', 'PREVIOUS_DISPLAY_PAGE_ID', '(자기 FK)'), ('IX', 'RESPONSIBLE_ADMIN_USER_ID', 'RESPONSIBLE_ADMIN_USER_ID', '(FK)')] + _wfix('DISPLAY_START_AT'))
_put3(SC, '메인 화면의 한 구역 (PM-63 A, PM-199 A). 다섯 가지: 배너, 직접 고른 상품 줄, 저절로 채우는 신상품 줄, 기획전 줄, 글. 페이지가 작성 상태일 때만 고친다(서버가 페이지 행을 잠그고 확인, 매일 검증이 승인 뒤 고쳐진 행을 찾음). 숨기려면 새 판에서 뺀다. 예: "Men\'s New In" 신상품 줄 8개.',
 f'PM-63 A, PM-65 B, PM-68 A, PM-76 A, PM-199 A ({_B6})', '물리 삭제. 작성 중에 저장할 때 바꾸고, 페이지를 지울 때 먼저', '페이지와 같이',
 [('식별', [_o('DISPLAY_SECTION_ID', SC), _o('DISPLAY_PAGE_ID', SC), _o('SECTION_TYPE_CD', SC, cons='CK (값 목록)', desc='배너, 직접 고른 상품 줄, 저절로 채우는 신상품 줄, 기획전 줄, 글 (PM-199 A). 아이템이 사본과 복합 FK로 같은 유형을 강제한다.'),
   _cd3('BANNER_LAYOUT_CD', '배너 모양 코드', 'Banner Layout Code', '배너면 필수. 맨 위 큰 사진, 사진 왼쪽, 사진 오른쪽, 여러 칸. 지금 메인의 모양 그대로다.', 'Y', 20)]),
  ('표시', [_o('SECTION_TITLE_NM', SC), _o('SECTION_TEXT_CN', SC, cons='', desc='제목 아래 글. 글 구역이면 필수. HTML을 넣지 않는다.'), _o('SORT_SN', SC), _vc3('MORE_LINK_URL', '전체 보기 주소', 'More Link URL', 500, '"View all"이 여는 우리 사이트 안의 주소. NULL이면 단추가 없다.')]),
  ('신상품 줄', [_o('AUTO_SOURCE_DISPLAY_CATEGORY_ID', SC, desc='이 메뉴의 상품에서만 고른다. NULL이면 모든 상품. 신상품 줄만 (CK).'), ('AUTO_TARGET_GENDER_CD', '신상품 줄 대상 성별 코드', 'Automatic Target Gender Code', 'VARCHAR(10)', 'Y', '', 'CK (값 목록)', '이 성별의 상품만. 지금 메인의 "Men\'s New In"과 같다. 상품의 대상 성별과 같은 값 목록이다. NULL이면 가리지 않음.'),
   _o('AUTO_ITEM_LIMIT_CNT', SC, cons='', desc='신상품 줄이면 필수. 1~40. 상품이 모자라면 있는 만큼만 보인다.')]),
  ('노출', [_o('DISPLAY_START_AT', SC, desc='이 구역만 늦게 시작할 때. NULL이면 페이지와 같이.'), _o('DISPLAY_END_AT', SC, cons='', desc='이 구역만 먼저 끝낼 때. NULL이면 페이지와 같이.'), _o('DISPLAY_CHANNEL_JSON', SC, cons='', desc='NULL이면 모든 채널. 예: 앱 설치 안내는 `["MOBILE_WEB"]`.')])],
 [_per(), _ch(), ('LAYOUT', '배너 ⇔ 배너 모양 있음', "(SECTION_TYPE_CD = 'BANNER') = (BANNER_LAYOUT_CD IS NOT NULL)"), ('TEXT', '글 구역이면 글 필수', "SECTION_TYPE_CD <> 'TEXT' OR SECTION_TEXT_CN IS NOT NULL"),
  ('AUTO', '신상품 줄 ⇔ 개수 있음(1~40). 메뉴와 성별은 신상품 줄만 (PM-65 B, PM-199 A)', "(SECTION_TYPE_CD = 'AUTO') = (AUTO_ITEM_LIMIT_CNT IS NOT NULL) AND (AUTO_ITEM_LIMIT_CNT IS NULL OR AUTO_ITEM_LIMIT_CNT BETWEEN 1 AND 40) AND (SECTION_TYPE_CD = 'AUTO' OR (AUTO_SOURCE_DISPLAY_CATEGORY_ID IS NULL AND AUTO_TARGET_GENDER_CD IS NULL))"),
  ('MORE_LINK', '전체 보기 주소는 `/`로 시작하는 사이트 안 주소만', "MORE_LINK_URL IS NULL OR REGEXP_LIKE(MORE_LINK_URL, '^/([A-Za-z0-9?#_-].*)?$', 'c')")],
 [('UK', 'ID_TYPE', 'DISPLAY_SECTION_ID, SECTION_TYPE_CD', '(아이템 복합 FK가 가리킴, PM-65 B)'), ('IX', 'PAGE_SORT', 'DISPLAY_PAGE_ID, SORT_SN', '(FK, 화면 순서)'), ('IX', 'AUTO_SOURCE_DISPLAY_CATEGORY_ID', 'AUTO_SOURCE_DISPLAY_CATEGORY_ID', '(FK)')])
_put3(IT, '구역 안의 배너·상품·기획전 한 칸 (PM-63 A). 여는 곳은 상품, 기획전, 매거진, 메뉴, 주소 가운데 정확히 하나다 (PM-66 A). 읽을 때마다 대상을 다시 본다: 판매 중지·단종·숨김 상품, 끝났거나 숨긴 기획전과 매거진은 그 칸을 뺀다. 그래서 승인한 판을 고치지 않아도 끝난 세일 배너가 남지 않는다 (PM-96 A의 결과를 읽을 때 지킴). 품절 상품은 "Sold out"으로 남긴다. 예: 배너 1번 = 블랙프라이데이 기획전.',
 f'선행 6, PM-61 A, PM-65 B, PM-66 A, PM-67 A, PM-96 A, PM-199 A ({_B6})', '물리 삭제. 작성 중에 저장할 때 바꾸고, 섹션을 지울 때 먼저', '페이지와 같이',
 [('식별', [_o('DISPLAY_SECTION_ITEM_ID', IT), _o('DISPLAY_SECTION_ID', IT), _o('SECTION_TYPE_CD', IT, cons='CK (값 목록), 복합 FK', desc='부모 섹션 유형 사본. 복합 FK로 부모와 같아야 한다 (PM-65 B). 글과 신상품 줄에는 아이템을 둘 수 없다 (CK).')]),
  ('여는 곳', [_o('STYLE_ID', IT, cons='FK → `PRD_STYLE`'), _o('STYLE_COLOR_ID', IT), _o('EXHIBITION_ID', IT, cons='FK → `PRM_EXHIBITION`'), _o('DISPLAY_CONTENT_ID', IT, cons='FK → `PRM_DISPLAY_CONTENT`', desc='매거진·룩북. 배너만.'), _o('LINK_DISPLAY_CATEGORY_ID', IT, cons='FK → `PRM_DISPLAY_CATEGORY`', desc='메뉴로 가는 배너. 메뉴가 중지되면 후속 메뉴로 넘긴다.'),
   _vc3('LINK_URL', '여는 주소', 'Link URL', 500, '우리 사이트 안의 주소(`/`로 시작)나 `https://` 주소 (CK). 배너만.')]),
  ('표시', [_o('ITEM_TITLE_NM', IT, typ='VARCHAR(100)', desc='배너의 제목. NULL이면 대상 이름.'), _vc3('ITEM_TEXT_CN', '아이템 글', 'Item Text Content', 667, '배너 제목 아래 글. HTML을 넣지 않는다.'), _vc3('BUTTON_LABEL_NM', '단추 글자', 'Button Label Name', 50, '예: Shop the collection. NULL이면 단추 없이 배너 전체가 링크.'),
   _vc3('PC_IMAGE_URL', 'PC 이미지 경로', 'PC Image URL', 500, '배너면 필수 (PM-67 A). 상품·기획전 줄은 NULL이면 대상의 대표 이미지.'), _vc3('MOBILE_IMAGE_URL', '모바일 이미지 경로', 'Mobile Image URL', 500, '모바일 웹과 앱이 함께 쓴다. 배너면 필수 (PM-67 A).'), _o('ALTERNATIVE_TEXT_CN', IT, cons=''), _o('SORT_SN', IT)]),
  ('노출', [_o('DISPLAY_START_AT', IT, desc='이 칸만 늦게 시작할 때. NULL이면 구역과 같이.'), _o('DISPLAY_END_AT', IT, cons='', desc='이 칸만 먼저 끝낼 때. 시작보다 뒤.')])],
 [_per(), ('TARGET', '여는 곳 다섯(상품, 기획전, 매거진, 메뉴, 주소) 가운데 정확히 하나. 컬러는 상품이 있을 때만 (선행 6, PM-66 A)', '(STYLE_ID IS NOT NULL) + (EXHIBITION_ID IS NOT NULL) + (DISPLAY_CONTENT_ID IS NOT NULL) + (LINK_DISPLAY_CATEGORY_ID IS NOT NULL) + (LINK_URL IS NOT NULL) = 1 AND (STYLE_COLOR_ID IS NULL OR STYLE_ID IS NOT NULL)'),
  ('TYPE_TARGET', '상품 줄은 상품만, 기획전 줄은 기획전만, 배너는 아무거나, 글과 신상품 줄에는 행이 없음 (PM-65 B)', "(CASE SECTION_TYPE_CD WHEN 'BANNER' THEN TRUE WHEN 'PRODUCT_LIST' THEN STYLE_ID IS NOT NULL WHEN 'EXHIBITION_LIST' THEN EXHIBITION_ID IS NOT NULL ELSE FALSE END) IS TRUE"),
  ('IMAGE', '배너면 PC와 모바일 이미지 필수. 이미지가 하나라도 있으면 대체 텍스트 필수 (PM-67 A)', "(SECTION_TYPE_CD <> 'BANNER' OR (PC_IMAGE_URL IS NOT NULL AND MOBILE_IMAGE_URL IS NOT NULL)) AND ((PC_IMAGE_URL IS NULL AND MOBILE_IMAGE_URL IS NULL) OR ALTERNATIVE_TEXT_CN IS NOT NULL)"),
  ('LINK', '주소는 `/`로 시작하는 사이트 안 주소나 `https://`만. `//`로 시작하는 남의 주소와 `javascript:`를 막는다', "LINK_URL IS NULL OR REGEXP_LIKE(LINK_URL, '^(/([A-Za-z0-9?#_-].*)?|https://.+)$', 'c')")],
 [('IX', 'SECTION_SORT', 'DISPLAY_SECTION_ID, SORT_SN', '(화면 순서)'), ('IX', 'SECTION_TYPE', 'DISPLAY_SECTION_ID, SECTION_TYPE_CD', '(복합 FK)'), ('IX', 'STYLE_COLOR', 'STYLE_ID, STYLE_COLOR_ID', '(FK 둘, 판매 중지 상품이 든 편성 찾기)'), ('IX', 'EXHIBITION_ID', 'EXHIBITION_ID', '(FK)'), ('IX', 'DISPLAY_CONTENT_ID', 'DISPLAY_CONTENT_ID', '(FK)'), ('IX', 'LINK_DISPLAY_CATEGORY_ID', 'LINK_DISPLAY_CATEGORY_ID', '(FK)')])
_fk3(IT, 'SECTION_TYPE', 'DISPLAY_SECTION_ID, SECTION_TYPE_CD', SC, 'DISPLAY_SECTION_ID, SECTION_TYPE_CD', '(부모와 같은 유형, PM-65 B)')
_fk3(IT, 'STYLE_COLOR', 'STYLE_ID, STYLE_COLOR_ID', 'PRD_STYLE_COLOR', 'STYLE_ID, STYLE_COLOR_ID', '(같은 스타일의 컬러만)')
_dep = lambda n: f"REGEXP_LIKE({n}, '^[a-z0-9-]{{2,20}}$', 'c')"
_put3(DC, '고객 메뉴 (예: 아우터 > 코트). 상품을 관리하는 분류와 따로 둔다 (PM-401 A). 상품은 여기에 저장하지 않고 편입 규칙과 예외로 목록을 열 때 고른다. 부모 번호 없이 경로로 트리를 이룬다 (PM-50 A). 처음에는 관리 분류와 같은 모양으로 채워(V292) 지금 메뉴가 그대로 보인다.',
 f'상품 결정 5 C, PM-50 A, PM-51 C, PM-55 A, PM-80 A, PM-401 A ({_B6})', '사용 중지가 기본이다 (PM-55 A). 논리 삭제는 규칙·예외·편성이 가리키지 않을 때만. 경로는 지우기 전에 `SYS_RETIRED_KEY`로 옮긴다', '논리 삭제 뒤 1년 (선행 4)',
 [('경로', [_o('DISPLAY_CATEGORY_ID', DC), _o('DEPTH1_CD', DC, cons='', desc='영문 소문자·숫자·하이픈 2~20자. 고객 주소의 첫 칸. 예: `outer`.'), _o('DEPTH2_CD', DC, cons=''), _o('DEPTH3_CD', DC, cons=''), _o('DISPLAY_CATEGORY_PATH_KEY_VAL', DC, desc="`CONCAT_WS('/', DEPTH1_CD, DEPTH2_CD, DEPTH3_CD)` (MY-10 A). 고객 주소 `/category/{경로}`. 옛 주소의 대문자 경로는 소문자로 바꿔 이 메뉴로 넘긴다. 지운 경로는 다시 쓰지 않는다. 예: `outer/coat`."), _o('PARENT_PATH_KEY_VAL', DC, cons='생성 컬럼 (STORED)')]),
  ('표시', [_o('DISPLAY_CATEGORY_NM', DC, desc='관리자 화면에서 쓰는 이름. 예: 코트.'), _o('DISPLAY_CATEGORY_EN_NM', DC, null='N', desc='고객 메뉴에 보이는 이름. 고객 화면이 영문이라 필수. 예: Coats.'), _o('SORT_SN', DC), _o('DEFAULT_SORT_METHOD_CD', DC, dflt="'NEW'")]),
  ('사용 상태', [_o('USE_YN', DC, desc='N이면 메뉴에서 사라지고, 그 주소로 들어오면 후속 메뉴로 넘긴다. 하위부터 중지한다(앱 검사).'), _o('USE_STATUS_CHANGED_AT', DC), _o('STOP_REASON_CD', DC, cons='CK (값 목록)'), _vc3('STOP_REASON_CN', '사용 중지 상세', 'Stop Reason Content', 167, '기타면 필수 (CK).'), _o('SUCCESSOR_DISPLAY_CATEGORY_ID', DC)]),
  ('운영', [_o('RESPONSIBLE_ADMIN_USER_ID', DC), rowver()])],
 [('DEPTH', '경로 칸의 형식(영문 소문자·숫자·하이픈 2~20자). 3단계면 2단계 필수 (PM-50 A)', f"{_dep('DEPTH1_CD')} AND (DEPTH2_CD IS NULL OR {_dep('DEPTH2_CD')}) AND (DEPTH3_CD IS NULL OR (DEPTH2_CD IS NOT NULL AND {_dep('DEPTH3_CD')}))"),
  ('STOP', '사용 여부 N ⇔ 중지 사유 있음. 기타면 상세 필수. 후속 메뉴는 중지했을 때만 (PM-55 A)', "(USE_YN = 'N') = (STOP_REASON_CD IS NOT NULL) AND (STOP_REASON_CD IS NULL OR STOP_REASON_CD <> 'OTHER' OR STOP_REASON_CN IS NOT NULL) AND (USE_YN = 'N' OR (SUCCESSOR_DISPLAY_CATEGORY_ID IS NULL AND STOP_REASON_CN IS NULL))")],
 [('UK', 'PATH_KEY_VAL', 'DISPLAY_CATEGORY_PATH_KEY_VAL', ''), ('IX', 'PARENT_PATH_SORT', 'PARENT_PATH_KEY_VAL, SORT_SN', '(하위 메뉴 순서, 자기 FK)'), ('IX', 'SUCCESSOR_DISPLAY_CATEGORY_ID', 'SUCCESSOR_DISPLAY_CATEGORY_ID', '(자기 FK)'), ('IX', 'RESPONSIBLE_ADMIN_USER_ID', 'RESPONSIBLE_ADMIN_USER_ID', '(FK)')])
_fk3(DC, 'PARENT_PATH_KEY_VAL', 'PARENT_PATH_KEY_VAL', DC, 'DISPLAY_CATEGORY_PATH_KEY_VAL', '(자기 참조, 상위 메뉴가 있어야 함)')
_put3(DR, '메뉴나 기획전 탭에 어떤 상품을 넣을지 정하는 조건 하나 (PM-52 B, PM-401 A). 결과를 쌓지 않고 목록을 열 때 계산하므로 상품을 고치면 바로 맞는다. 같은 종류끼리는 "또는", 다른 종류끼리는 "그리고", 빼기가 넣기보다 앞선다. 예: 신상품 메뉴 = 시즌 26FW(12-31까지)와 27SS(01-01부터) 두 행.',
 f'PM-51 C, PM-52 B, PM-58 C, PM-93 A, PM-401 A ({_B6}), 선행 6', '물리 삭제 (설정 행). 바꾸기 전과 뒤는 관리자 작업 로그의 참고 값에 남긴다. 부모를 지울 때 함께', '부모와 같이',
 [('부모', [_o('DISPLAY_RULE_ID', DR), _o('DISPLAY_CATEGORY_ID', DR, cons='FK → `PRM_DISPLAY_CATEGORY`'), _o('EXHIBITION_SECTION_ID', DR, cons='FK → `PRM_EXHIBITION_SECTION`', desc='조건으로 채우는 기획전 탭. 직접 고르는 탭에는 규칙을 둘 수 없다 (앱 검사 + 매일 검증).'), _o('PARENT_KEY_VAL', DR)]),
  ('조건', [_o('RULE_CONDITION_TYPE_CD', DR), _o('INCLUSION_TYPE_CD', DR), _o('CATEGORY_ID', DR, cons='FK → `PRD_CATEGORY`'), _o('TARGET_GENDER_CD', DR, cons='CK (값 목록)'), _o('BRAND_ID', DR, cons='FK → `PRD_BRAND`'), _o('SEASON_ID', DR, cons='FK → `PRD_SEASON`'), _o('COLOR_ID', DR, cons='FK → `PRD_COLOR`'), _o('CONDITION_KEY_VAL', DR)]),
  ('적용', [_ts3('APPLY_START_AT', '적용 시작 일시', 'Apply Start At', '시즌 전환을 미리 넣어 둔다. NULL이면 바로. 목록을 열 때의 시각으로 보므로 작업이 필요 없다.'), _ts3('APPLY_END_AT', '적용 종료 일시', 'Apply End At', '이 시각부터 조건에서 빠진다. 시작보다 뒤. NULL이면 계속.'), yn('USE_YN', '사용 여부', 'Use Yes or No', 'Y', '지우지 않고 잠시 끈다. 조건이 모두 꺼진 메뉴는 상품이 없는 것으로 본다(전체 상품이 아님).'),
   _vc3('REGISTRATION_REASON_CN', '등록 사유', 'Registration Reason Content', 167, '빼는 조건이면 필수 (CK). 이유를 모르면 나중에 지우지 못한다.'), _adm3('REGISTERED_BY_ADMIN_USER_ID', '등록 관리자 식별 번호', 'Registered By Administrator Identifier', '처음에 시스템이 넣은 행만 NULL.', 'Y'), rowver()])],
 [('PARENT', _PAR_CK, '(DISPLAY_CATEGORY_ID IS NULL) <> (EXHIBITION_SECTION_ID IS NULL)'),
  ('CONDITION', '조건 종류에 맞는 대상 칸 하나만 있음 (PM-52 B)', "(RULE_CONDITION_TYPE_CD = 'CATEGORY') = (CATEGORY_ID IS NOT NULL) AND (RULE_CONDITION_TYPE_CD = 'GENDER') = (TARGET_GENDER_CD IS NOT NULL) AND (RULE_CONDITION_TYPE_CD = 'BRAND') = (BRAND_ID IS NOT NULL) AND (RULE_CONDITION_TYPE_CD = 'SEASON') = (SEASON_ID IS NOT NULL) AND (RULE_CONDITION_TYPE_CD = 'COLOR') = (COLOR_ID IS NOT NULL)"),
  ('COLOR', '컬러 조건은 기획전 탭에서만 (PM-58 C)', "RULE_CONDITION_TYPE_CD <> 'COLOR' OR EXHIBITION_SECTION_ID IS NOT NULL"), ('APPLY_PERIOD', '적용 종료는 시작보다 뒤', 'APPLY_START_AT IS NULL OR APPLY_END_AT IS NULL OR APPLY_END_AT > APPLY_START_AT'),
  ('EXCLUDE_REASON', '빼는 조건이면 등록 사유 필수', "INCLUSION_TYPE_CD <> 'EXCLUDE' OR REGISTRATION_REASON_CN IS NOT NULL"), ('REGISTERED_BY', '등록 관리자는 시스템이 넣은 행만 NULL', "REGISTERED_BY_ADMIN_USER_ID IS NOT NULL OR CREATED_BY_TYPE_CD = 'SYSTEM'")],
 [('UK', 'PARENT_TYPE_KEY', 'PARENT_KEY_VAL, RULE_CONDITION_TYPE_CD, CONDITION_KEY_VAL', '(같은 조건을 한 메뉴에 두 번 넣지 못함)')] + [('IX', x, x, '(FK)') for x in ('DISPLAY_CATEGORY_ID', 'EXHIBITION_SECTION_ID', 'CATEGORY_ID', 'BRAND_ID', 'SEASON_ID', 'COLOR_ID', 'REGISTERED_BY_ADMIN_USER_ID')])
CODES['SECTION_TYPE_CD'] = vals(('BANNER', '배너', 'Banner', 'PC·모바일 이미지 필수'), ('PRODUCT_LIST', '직접 고른 상품 줄', 'Product List', ''), ('EXHIBITION_LIST', '기획전 줄', 'Exhibition List', ''), ('TEXT', '글', 'Text', '아이템 없음'), ('AUTO', '신상품 줄 (저절로)', 'New Arrival List', '아이템 없음. 처음 공개한 때가 늦은 순'))   # 콘텐츠 목록의 번호는 비워 둔다
CODES['BANNER_LAYOUT_CD'] = vals(('HERO', '맨 위 큰 사진', 'Hero', ''), ('IMAGE_LEFT', '사진 왼쪽, 글 오른쪽', 'Image Left', ''), ('IMAGE_RIGHT', '글 왼쪽, 사진 오른쪽', 'Image Right', ''), ('TILE', '여러 칸', 'Tile', '분류 타일, 두 칸 컬렉션'))
CODES['AUTO_TARGET_GENDER_CD'] = list(CODES['TARGET_GENDER_CD'])
del CODES['AUTO_SORT_METHOD_CD']
exec(compile(open(os.path.join(os.path.dirname(os.path.abspath(__file__)), 'phase3t.py'), encoding='utf-8').read(), 'phase3t.py', 'exec'))
