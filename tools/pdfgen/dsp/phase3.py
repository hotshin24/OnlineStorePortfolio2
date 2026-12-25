# 전시 3차에서 먼저 여는 테이블 5개의 확정 설계 (PM-406 A 조건부, 사용자 승인 2026-12-25 08:26, 1번 창). data.py 끝에서 이 파일을 실행한다.
# 기획전, 기획전 섹션, 넣을 상품(편입 예외), 공지, 게시 버전 이력. 상품은 담당자가 직접 고르는 방식만 연다. 나머지 11개는 앞쪽 정의 그대로 두고 아직 만들지 않는다.
# 칸 수를 맞추려고 두는 칸은 없다 (같은 승인의 조건 8). 뺀 칸과 까닭은 docs/db/3차재설계/기획전공지_확정표_2026-12-25.md
# CHECK·인덱스 문장과 SQL을 한 자리에 적는다. `python3 tools/pdfgen/util/p2_sql.py dsp`가 SQL을 ddl/next/sql_dsp.py로 옮긴다.
_BY3 = {t['t']: t for t in T}
_OLD3 = {tn: {c[0]: c for g in t['cols'] for c in g[1]} for tn, t in _BY3.items()}
P2_SQL = {}   # {(테이블, 'ck'|'ix', 문장): [SQL 항목]}
X, S, E_, N_, H_ = 'PRM_EXHIBITION', 'PRM_EXHIBITION_SECTION', 'PRM_DISPLAY_EXCEPTION', 'PRM_NOTICE', 'PRM_DISPLAY_PUBLISH_HIST'
_F3 = ('p', 'ko', 'en', 'typ', 'null', 'dflt', 'cons', 'desc')

def _o(name, tn=X, **kw):
    """앞쪽 정의의 칸을 가져와 준 값만 바꾼다"""
    k = dict(zip(_F3, _OLD3[tn][name])); assert set(kw) <= set(k), kw; k.update(kw); return tuple(k[x] for x in _F3)
def _ts3(p, ko, en, desc='', null='Y'): return (p, ko, en, TS, null, '', '', desc)
def _vc3(p, ko, en, n, desc='', null='Y'): return (p, ko, en, f'VARCHAR({n})', null, '', '', desc)
def _cd3(p, ko, en, desc='', null='N', n=30): return (p, ko, en, f'VARCHAR({n})', null, '', 'CK (값 목록)', desc)
def _adm3(p, ko, en, desc='', null='N'): return fk(p, ko, en, 'SYS_ADMIN_USER', null, '', desc)

def _put3(tn, desc, basis, delete, keep, cols, check, idx):
    t = _BY3[tn]; t.update(desc=desc, basis=basis, delete=delete, keep=keep, cols=cols); t['check'], t['idx'] = [], []
    for n, s, e in check:
        assert (tn, 'ck', s) not in P2_SQL, s; t['check'].append(s); P2_SQL[tn, 'ck', s] = [('CK', f'CK_{tn}_{n}', e)]
    for kind, n, cs, s in idx:
        full = f'{kind}_{tn}_{n}'; line = f'{kind} `{full}` ({"`" + cs + "`" if "(" in cs else ", ".join("`" + x + "`" for x in cs.split(", "))}){" " + s if s else ""}'
        t['idx'].append(line); P2_SQL[tn, 'ix', line] = [(kind, full, cs)]
def _fk3(tn, n, cs, parent, pcs, s):
    line = f'FK `FK_{tn}_{n}` ({", ".join("`" + x + "`" for x in cs.split(", "))}) → `{parent}` ({", ".join("`" + x + "`" for x in pcs.split(", "))}) {s}'
    _BY3[tn]['idx'].append(line); P2_SQL[tn, 'ix', line] = [('FK', f'FK_{tn}_{n}', cs, parent, pcs)]

_B3 = '사용자 승인 2026-12-25'
_CHSQL = 'DISPLAY_CHANNEL_JSON IS NULL OR JSON_SCHEMA_VALID(\'{"type":"array","minItems":1,"uniqueItems":true,"items":{"enum":["PC","MOBILE_WEB","APP"]}}\', DISPLAY_CHANNEL_JSON)'
_ch = lambda: ('CHANNEL', _CH_CK, _CHSQL)
_per = lambda: ('DISPLAY_PERIOD', _PER_CK, 'DISPLAY_END_AT IS NULL OR (DISPLAY_START_AT IS NOT NULL AND DISPLAY_END_AT > DISPLAY_START_AT)')
def _wf(tn):   # 상태·검수 칸 (기획전과 공지가 같다)
    return ([_o('DISPLAY_STATUS_CD', tn, desc='작성, 검수 대기, 예약, 공개, 종료, 철회, 긴급 숨김 (PM-59 A, PM-406 A 조건 13). 고객 화면은 이 행이 아니라 진행 중인 게시 버전을 읽으므로, 공개 중에 고쳐 검수를 기다리는 동안에도 승인된 내용이 보인다 (PM-85 A). '
               '숨기는 방법은 상태 하나다 (사용 여부 없음, PM-406 A). 상태 변경마다 `SYS_STATUS_HIST` 1행. UPDATE 조건에 이전 상태를 넣는다.'),
             _o('STATUS_CHANGED_AT', tn),
             _vc3('REVOCATION_REASON_CN', '철회·긴급 숨김 사유', 'Revocation or Emergency Hide Reason Content', 167, '철회나 긴급 숨김이면 필수, 아니면 NULL. 긴급 숨김에서 다시 검수를 요청하면 비운다. 누가 언제 왜 숨겼는지는 `SYS_STATUS_HIST`와 관리자 작업 로그에 남는다.')],
            [_adm3('WRITTEN_BY_ADMIN_USER_ID', '작성 관리자 식별 번호', 'Written By Administrator Identifier', '지금 내용을 쓴 관리자. 검수를 요청할 때 요청한 관리자로 바꾼다 (자기가 고친 내용을 자기가 승인하지 못하게, PM-78 A).'),
             _ts3('REVIEW_REQUESTED_AT', '검수 요청 일시', 'Review Requested At', '검수 대기면 필수. 오래 기다리는 검수를 찾는다.'),
             _vc3('REJECTION_REASON_CN', '검수 반려 사유', 'Rejection Reason Content', 167, '돌려보낸 이유. 작성 상태에서만 있고, 다시 요청하면 비운다.'),
             _adm3('APPROVED_BY_ADMIN_USER_ID', '승인 관리자 식별 번호', 'Approved By Administrator Identifier', '예약·공개·종료면 필수. 작성·검수 대기·긴급 숨김이면 NULL이라, 긴급 숨김을 승인 없이 공개로 되돌리는 UPDATE를 DB가 거절한다 (PM-406 A 조건 13). 작성 관리자와 다르다.', 'Y'),
             _ts3('APPROVED_AT', '승인 일시', 'Approved At', '승인 관리자와 함께 NULL / NOT NULL.')])
def _wfck():
    return [('REVOCATION', '`REVOCATION_REASON_CN`은 상태가 철회·긴급 숨김일 때만 있고 그때는 필수 (PM-59 A, PM-406 A)', "(DISPLAY_STATUS_CD IN ('REVOKED', 'EMERGENCY_HIDDEN')) = (REVOCATION_REASON_CN IS NOT NULL)"),
            ('REVIEW_REQUESTED', '검수 대기면 `REVIEW_REQUESTED_AT` 필수 (PM-406 A)', "DISPLAY_STATUS_CD <> 'IN_REVIEW' OR REVIEW_REQUESTED_AT IS NOT NULL"),
            ('REJECTION', '`REJECTION_REASON_CN`은 작성 상태에서만 (PM-406 A)', "REJECTION_REASON_CN IS NULL OR DISPLAY_STATUS_CD = 'DRAFT'"),
            ('APPROVAL', '예약·공개·종료면 승인 관리자와 일시 필수, 작성·검수 대기·긴급 숨김이면 둘 다 NULL. 둘은 함께 있거나 함께 없다 (PM-78 A, PM-406 A 조건 13)',
             "(APPROVED_BY_ADMIN_USER_ID IS NULL) = (APPROVED_AT IS NULL) AND (DISPLAY_STATUS_CD NOT IN ('SCHEDULED', 'PUBLISHED', 'ENDED') OR APPROVED_AT IS NOT NULL) AND (DISPLAY_STATUS_CD NOT IN ('DRAFT', 'IN_REVIEW', 'EMERGENCY_HIDDEN') OR APPROVED_AT IS NULL)"),
            ('APPROVER', '작성 관리자와 승인 관리자는 다르다 (PM-78 A)', 'APPROVED_BY_ADMIN_USER_ID IS NULL OR APPROVED_BY_ADMIN_USER_ID <> WRITTEN_BY_ADMIN_USER_ID'),
            ('DELETED', '논리 삭제는 작성 상태에서만. 진행 중 게시 버전이 있으면 지우지 못한다 (앱 검사 + 매일 검증) (PM-89 A)', "DELETED_AT IS NULL OR DISPLAY_STATUS_CD = 'DRAFT'")]
def _wfix(col): return [('IX', 'STATUS_START', f'DISPLAY_STATUS_CD, {col}', '(기간 도래 작업, 목록)'), ('IX', 'WRITTEN_BY_ADMIN_USER_ID', 'WRITTEN_BY_ADMIN_USER_ID', '(FK)'), ('IX', 'APPROVED_BY_ADMIN_USER_ID', 'APPROVED_BY_ADMIN_USER_ID', '(FK)')]

# =========================================================== 1. 기획전 (34)
_s, _a = _wf(X)
_put3(X,
 '기획전·컬렉션·세일·브랜드 위크·신상품 화면 1개 = 1행 (PM-56 A). 화면은 섹션(탭)으로 나눈다 (PM-57 A). 담당자가 상품을 직접 고르고 다른 관리자가 승인한다 (PM-406 A). 할인 정책과 위시리스트가 FK로, 주문 상품은 값 참조 + 번호 사본으로 가리킨다 (PM-60 A, PM-87 A). '
 '예: `EXH2611-0004` "블랙프라이데이" 세일.',
 f'상품 결정 10 B, 프로모션 PM-30 A·PM-31 B, 주문 OC-36 B, PM-56 A~PM-62 B, PM-76 A~PM-79 A, PM-85 A~PM-90 A, PM-95 A, PM-406 A ({_B3})',
 '상태로 종료·철회한다. 마지막 게시 버전의 최소 보존 일시가 지나고 가리키는 할인 정책·위시리스트가 없으면 일 배치가 넣을 상품 → 섹션 → 상태 이력 → 기획전 번호를 `SYS_RETIRED_KEY`로 → 이 행 순서로 지운다 (PM-86 A, PM-88 A, PM-89 A). 작성 중 행은 논리 삭제',
 '게시 종료 + 6개월 이상, 연결된 할인 정책이 없어진 뒤 (PM-86 A, PM-88 A)',
 [('식별', [_o('EXHIBITION_ID', desc='섹션, 할인 정책 `EXHIBITION_ID`, 위시리스트 `SOURCE_EXHIBITION_ID`가 FK로, 주문 상품 `EXHIBITION_ID`·안전 재고 이력은 값으로 가리킨다 (PM-87 A, PM-88 A).'),
   _o('EXHIBITION_NO', cons=''), _o('EXHIBITION_TYPE_CD'), _o('CAMPAIGN_ID')]),
  ('이름·표시', [_o('EXHIBITION_NM'), _o('CUSTOMER_DISPLAY_NM'), _o('SUMMARY_DESC'), _o('BENEFIT_NOTICE_DESC'), _o('BENEFIT_MAX_DISCOUNT_RT', cons=''),
   _vc3('PC_BANNER_IMAGE_URL', 'PC 대표 이미지 경로', 'PC Banner Image URL', 500, '목록 카드·상단 이미지. 스토리지 경로만 저장 (PM-67 A). 두 이미지는 함께 있거나 함께 없다.'),
   _vc3('MOBILE_BANNER_IMAGE_URL', '모바일 대표 이미지 경로', 'Mobile Banner Image URL', 500, '모바일 웹·앱 공용 (선행 10, PM-67 A).')]),
  ('노출', [_o('DISPLAY_START_AT', desc='고객에게 보이기 시작하는 시각. 기간 도래 작업이 예약 → 공개로 바꾸고 게시 버전을 만든다 (PM-59 A).'), _o('DISPLAY_END_AT', cons='', desc='지나면 종료. 시작보다 뒤.'), _o('DISPLAY_CHANNEL_JSON', cons='')]),
  ('상태', _s),
  ('상품 상세 노출', [_o('DETAIL_PAGE_DISPLAY_YN'), _o('DETAIL_PAGE_PRIORITY_SN', cons='')]),
  ('검수', _a), ('운영', [rowver()])],
 [('EXHIBITION_NO', '`REGEXP_LIKE(EXHIBITION_NO, \'^EXH[0-9]{4}-[0-9]{4}$\', \'c\')` (PM-56 A)', "REGEXP_LIKE(EXHIBITION_NO, '^EXH[0-9]{4}-[0-9]{4}$', 'c')"), _per(), _ch(),
  ('BENEFIT_MAX_DISCOUNT_RT', '`BENEFIT_MAX_DISCOUNT_RT IS NULL OR BENEFIT_MAX_DISCOUNT_RT BETWEEN 0.1 AND 100` (PM-95 A)', 'BENEFIT_MAX_DISCOUNT_RT IS NULL OR BENEFIT_MAX_DISCOUNT_RT BETWEEN 0.1 AND 100'),
  ('BANNER_IMAGE', 'PC·모바일 대표 이미지는 함께 있거나 함께 없다 (PM-67 A)', '(PC_BANNER_IMAGE_URL IS NULL) = (MOBILE_BANNER_IMAGE_URL IS NULL)'),
  ('DETAIL_PAGE', '`(DETAIL_PAGE_DISPLAY_YN = \'Y\') = (DETAIL_PAGE_PRIORITY_SN IS NOT NULL)`이고 우선순위는 0 이상 (PM-62 B)',
   "(DETAIL_PAGE_DISPLAY_YN = 'Y') = (DETAIL_PAGE_PRIORITY_SN IS NOT NULL) AND (DETAIL_PAGE_PRIORITY_SN IS NULL OR DETAIL_PAGE_PRIORITY_SN >= 0)")] + _wfck(),
 [('UK', 'EXHIBITION_NO', 'EXHIBITION_NO', ''), ('IX', 'CAMPAIGN_ID', 'CAMPAIGN_ID', '(FK)')] + _wfix('DISPLAY_START_AT'))

# =========================================================== 2. 기획전 섹션 (21)
_put3(S,
 '기획전 화면의 탭 (PM-57 A). 탭 없는 기획전도 기본 섹션 1행을 둔다. 처음에는 담당자가 상품을 직접 고르는 수동 구성만 쓴다 (PM-406 A). 볼 수 있는 상품이 없는 탭은 화면이 숨긴다. 예: 블랙프라이데이 "아우터" 탭.',
 f'PM-57 A, PM-58 C, PM-76 A, PM-80 A, PM-406 A ({_B3})',
 '물리 삭제. 한 번이라도 공개한 기획전의 섹션은 지우지 않고 노출 기간·사용 여부로 내린다 (앱 검사). 기획전을 물리 삭제할 때 함께 (PM-89 A)', '기획전과 같이',
 [('식별', [_o('EXHIBITION_SECTION_ID', S, desc='넣을 상품이 가리킨다.'), _o('EXHIBITION_ID', S, desc='섹션과 넣을 상품을 고칠 때 이 기획전 행을 먼저 잠그고, 공개 중이면 다시 검수를 거친다.'), _o('SECTION_NM', S)]),
  ('표시', [_vc3('SECTION_DESC', '섹션 설명', 'Section Description', 167, '탭 아래 한 줄.'), _vc3('PC_IMAGE_URL', 'PC 섹션 이미지 경로', 'PC Section Image URL', 500, '탭마다 다른 대표 이미지. 두 이미지는 함께 있거나 함께 없다.'),
   _vc3('MOBILE_IMAGE_URL', '모바일 섹션 이미지 경로', 'Mobile Section Image URL', 500), _vc3('ALTERNATIVE_TEXT_CN', '대체 텍스트', 'Alternative Text Content', 167, '이미지가 있으면 필수 (웹접근성).')]),
  ('구성', [_o('SORT_SN', S), _o('COMPOSITION_METHOD_CD', S, desc='수동, 조건 (PM-58 C). 처음에는 앱이 수동만 받는다. 조건은 편입 규칙을 여는 때 쓴다 (PM-406 A).'), _o('DEFAULT_SORT_METHOD_CD', S)]),
  ('노출', [_o('DISPLAY_START_AT', S), _o('DISPLAY_END_AT', S, cons=''), _o('DISPLAY_CHANNEL_JSON', S, cons=''), _o('USE_YN', S)]), ('운영', [rowver()])],
 [_per(), _ch(), ('IMAGE', 'PC·모바일 이미지는 함께 있거나 함께 없고, 있으면 대체 텍스트 필수 (PM-406 A)',
   '(PC_IMAGE_URL IS NULL) = (MOBILE_IMAGE_URL IS NULL) AND (PC_IMAGE_URL IS NULL OR ALTERNATIVE_TEXT_CN IS NOT NULL)')],
 [('IX', 'EXHIBITION_ID', 'EXHIBITION_ID, SORT_SN', '(FK, 탭 순서)')])

# =========================================================== 3. 넣을 상품 (21)
_put3(E_,
 '기획전 섹션에 담당자가 직접 넣은 상품, 맨 앞 고정(핀) 행 (PM-51 C, PM-58 C, PM-81 A, PM-406 A). 전시 카테고리도 나중에 이 테이블을 함께 쓴다 (PM-93 A). 섹션은 컬러 하나만 넣을 수 있다. 판매 종료·숨김 상품 행은 남기고 조회 때 거른다 (PM-61 A). 예: "아우터" 탭의 코트 블랙, 핀 1번.',
 f'PM-51 C, PM-53 A, PM-58 C, PM-61 A, PM-81 A, PM-93 A, PM-406 A ({_B3})',
 '물리 삭제 (설정 행). 고객에게 보인 목록은 게시 버전 이력에 남는다', '섹션과 같이',
 [('식별·부모', [_o('DISPLAY_EXCEPTION_ID', E_), _o('DISPLAY_CATEGORY_ID', E_, cons='FK → `PRM_DISPLAY_CATEGORY`', desc='전시 카테고리를 열기 전에는 늘 NULL. FK 제약은 그 테이블이 생길 때 건다 (PM-93 A, PM-406 A).'),
   _o('EXHIBITION_SECTION_ID', E_, cons='FK → `PRM_EXHIBITION_SECTION`'), _o('PARENT_KEY_VAL', E_)]),
  ('대상 상품', [_o('STYLE_ID', E_), _o('STYLE_COLOR_ID', E_, cons='복합 FK'), _o('COLOR_KEY_ID', E_), _o('INCLUSION_TYPE_CD', E_)]),
  ('순서·고정', [_o('MANUAL_SORT_SN', E_, cons='', desc='탭 안의 상품 순서. 제외 행은 NULL.'), _o('PIN_SN', E_, cons='', desc='맨 앞 고정 순서 (1 이상, PM-81 A). NULL이면 고정 없음. 같은 섹션에서 같은 순서의 기간이 겹치는지는 기획전 행을 잠근 뒤 앱이 검사하고 매일 다시 본다. 겹치면 ID가 작은 행이 앞이다.'),
   _o('PIN_START_AT', E_, cons=''), _o('PIN_END_AT', E_, cons='')]),
  ('적용', [_ts3('APPLY_END_AT', '적용 종료 일시', 'Apply End At', '이 시각이 지나면 그 상품이 빠진다. 조회 조건에서 거르므로 작업이 늦어도 맞다. NULL이면 계속.'), _o('EXCEPTION_REASON_CN', E_)]), ('운영', [rowver()])],
 [('PARENT', _PAR_CK, '(DISPLAY_CATEGORY_ID IS NULL) <> (EXHIBITION_SECTION_ID IS NULL)'),
  ('COLOR', '컬러는 기획전 섹션에서만 (PM-53 A)', 'STYLE_COLOR_ID IS NULL OR EXHIBITION_SECTION_ID IS NOT NULL'),
  ('SORT', '순서는 0 이상, 핀 순서는 1 이상, 제외 행은 둘 다 NULL (PM-51 C, PM-81 A)',
   "(MANUAL_SORT_SN IS NULL OR MANUAL_SORT_SN >= 0) AND (PIN_SN IS NULL OR PIN_SN >= 1) AND (INCLUSION_TYPE_CD <> 'EXCLUDE' OR (MANUAL_SORT_SN IS NULL AND PIN_SN IS NULL))"),
  ('PIN_PERIOD', '핀 순서가 없으면 핀 기간도 없고, 종료는 시작보다 뒤 (PM-81 A)', '(PIN_SN IS NOT NULL OR (PIN_START_AT IS NULL AND PIN_END_AT IS NULL)) AND (PIN_START_AT IS NULL OR PIN_END_AT IS NULL OR PIN_END_AT > PIN_START_AT)')],
 [('UK', 'PARENT_STYLE_COLOR', 'PARENT_KEY_VAL, STYLE_ID, COLOR_KEY_ID', '(같은 상품을 한 탭에 두 번 넣지 못함)'), ('IX', 'DISPLAY_CATEGORY_ID', 'DISPLAY_CATEGORY_ID', '(FK)'), ('IX', 'EXHIBITION_SECTION_ID', 'EXHIBITION_SECTION_ID', '(FK)'),
  ('IX', 'STYLE_ID', 'STYLE_ID, STYLE_COLOR_ID', '(FK 둘, 상품 상세의 기획전 링크)')])
_fk3(E_, 'STYLE_COLOR', 'STYLE_ID, STYLE_COLOR_ID', 'PRD_STYLE_COLOR', 'STYLE_ID, STYLE_COLOR_ID', '(다른 스타일의 컬러를 막음, 상품 PC-266 A)')

# =========================================================== 4. 공지 (26)
_s, _a = _wf(N_)
_put3(N_,
 '고객 공지 (PM-75 A). 개인정보 유출 공지는 연락처를 모르는 대상에게 알리려고 30일 이상 게시하고 그 안에는 철회·종료·긴급 숨김을 DB가 막는다 (시스템 SY-44 A, 알림 NT-31 A, PM-406 A). 내용이 틀렸으면 고쳐서 다른 관리자의 승인을 받아 새 게시 버전으로 바꾼다. 게시 시작·종료는 관리자 작업 로그 `PII_BREACH_RESPONSE`로도 남긴다. '
 '예: 2026-12-11 09:00~2027-01-10 09:00 유출 공지 `PIB20261210-01`.',
 f'시스템 SY-44 A, 알림 NT-31 A, 개인정보 보호법 34조, PM-75 A, PM-78 A, PM-85 A, PM-142 A, PM-406 A ({_B3})',
 '상태로 종료. 마지막 게시 버전 최소 보존 일시가 지나면 일 배치가 상태 이력과 함께 지운다 (PM-86 A). 작성 중 행은 논리 삭제', '게시 종료 + 6개월 이상 (PM-86 A)',
 [('식별', [_o('NOTICE_ID', N_), _o('NOTICE_TYPE_CD', N_, desc='일반, 이벤트 결과, 개인정보 유출 (PM-75 A), 리뷰 운영 정책 (리뷰 PM-142 A), 약관·처리방침 변경 (PM-406 A).'), _o('PII_BREACH_INCIDENT_NO', N_, cons='')]),
  ('내용', [_o('NOTICE_TITLE_NM', N_), _o('NOTICE_BODY_CN', N_), _o('TOP_FIXED_YN', N_, cons='CK (Y/N)', desc='Y면 목록 맨 위. 유출 공지는 Y만.')]),
  ('게시', [_o('POST_START_AT', N_, desc='기간 도래 작업이 이 시각에 공개로 바꾼다.'), _o('POST_END_AT', N_, cons='', desc='NULL이면 계속. 유출 공지는 필수이고 시작 + 30일 이상 (SY-44 A).')]),
  ('상태', _s), ('검수', _a), ('운영', [rowver()])],
 [('POST_PERIOD', '`POST_END_AT IS NULL OR POST_END_AT > POST_START_AT`', 'POST_END_AT IS NULL OR POST_END_AT > POST_START_AT'),
  ('PII_BREACH', '유출 공지면 종료 일시가 있고 시작 + 30일 이상이며 상단 고정 (SY-44 A, PM-75 A)',
   "NOTICE_TYPE_CD <> 'PII_BREACH' OR (POST_END_AT IS NOT NULL AND POST_END_AT >= POST_START_AT + INTERVAL 30 DAY AND TOP_FIXED_YN = 'Y')"),
  ('PII_BREACH_KEEP', '유출 공지는 긴급 숨김이 될 수 없고, 종료·철회는 시작 + 30일이 지난 뒤에만 (PM-75 A, PM-406 A)',
   "NOTICE_TYPE_CD <> 'PII_BREACH' OR (DISPLAY_STATUS_CD <> 'EMERGENCY_HIDDEN' AND (DISPLAY_STATUS_CD NOT IN ('ENDED', 'REVOKED') OR STATUS_CHANGED_AT >= POST_START_AT + INTERVAL 30 DAY))"),
  ('INCIDENT_NO', '사고 번호는 유출 공지에만 있고 필수이며 형식 `PIB` + 8자리 + `-` + 2자리 (SY-44 A)',
   "(NOTICE_TYPE_CD = 'PII_BREACH') = (PII_BREACH_INCIDENT_NO IS NOT NULL) AND (PII_BREACH_INCIDENT_NO IS NULL OR REGEXP_LIKE(PII_BREACH_INCIDENT_NO, '^PIB[0-9]{8}-[0-9]{2}$', 'c'))")] + _wfck(),
 _wfix('POST_START_AT'))

# =========================================================== 5. 게시 버전 이력 (27)
_put3(H_,
 '기획전·공지를 공개할 때마다 그때 고객이 본 내용 1행 (PM-85 A, 표시·광고 증빙). 고객 화면은 진행 중 버전을 읽는다. 다시 승인하면 한 트랜잭션에서 대상 행을 잠그고 → 이전 버전을 닫고 → 새 버전을 넣는다. 진행 중 버전은 대상당 1개. 긴급 숨김은 버전을 닫기만 한다. '
 '예: 블랙프라이데이 v1 "최대 50%" → v2 "최대 40%", 두 행 모두 종료 + 6개월까지 보존.',
 f'전자상거래법 시행령 6조 1항 1호, 상품 PC-194 A·PC-204 A·PC-301 A, PM-47 A, PM-78 A, PM-85 A, PM-86 A, PM-406 A ({_B3})',
 '물리 삭제. 최소 보존 일시가 지나고 보존 연장 사유가 없는 행을 일 배치가 지운다 (PM-86 A). 원본 행은 마지막 버전이 지워지기 전에 지우지 않는다', '게시 종료 + 6개월 이상 (PM-86 A)',
 [('식별·대상', [_o('DISPLAY_PUBLISH_HIST_ID', H_), _o('EXHIBITION_ID', H_), _o('DISPLAY_CONTENT_ID', H_, desc='전시 콘텐츠를 열기 전에는 늘 NULL (PM-406 A).'), _o('NOTICE_ID', H_), _o('PUBLISH_TARGET_KEY_VAL', H_)]),
  ('버전·기간', [_o('PUBLISH_VER_NO', H_, p='PUBLISH_VER', en='Publish Version'), _o('PUBLISH_START_AT', H_, desc='이 버전이 보이기 시작한 시각.'),
   _o('PUBLISH_END_AT', H_, cons='', desc='새 버전, 종료, 철회, 긴급 숨김의 시각. NULL이면 진행 중.'), _o('OPEN_VERSION_KEY_VAL', H_),
   _cd3('PUBLISH_CHANGE_REASON_CD', '게시 변경 사유 코드', 'Publish Change Reason Code', '최초, 문구 수정, 혜택 변경, 오류 정정, 다시 공개. 버전 1만 최초다.'),
   _vc3('PUBLISH_CHANGE_REASON_CN', '게시 변경 상세', 'Publish Change Reason Content', 167, '오류 정정이면 필수.'),
   ('CHANGED_ITEM_KEY_JSON', '바뀐 항목 목록', 'Changed Item Key JSON', 'JSON', 'Y', '', '', '바뀐 내용 키의 배열. 최초면 NULL, 아니면 필수. 다시 공개한 내용이 그대로면 빈 배열.'),
   _cd3('PUBLISH_END_REASON_CD', '게시 종료 사유 코드', 'Publish End Reason Code', '새 버전, 기간 종료, 철회, 긴급 숨김. 종료하면 필수.', 'Y')]),
  ('내용', [_o('CONTENT_SNAPSHOT_JSON', H_, p='CONTENT_JSON', en='Content JSON', desc='고객에게 보인 이름·혜택 문구·이미지 경로·본문, 섹션과 상품 목록, 기획전이면 승인 때 계산한 할인율 근거 (PM-85 A, PM-95 A). 이미지 파일은 보존 일시까지 지우지 않는다.'),
   ('CONTENT_SCHEMA_VER', '내용 JSON 구조 버전', 'Content Schema Version', 'INT', 'N', '1', 'CK (1 이상)', '몇 년 뒤에도 옛 JSON을 읽는다.'), _o('CONTENT_HASH', H_, desc='사본 JSON의 정규화 SHA-256. 공개 중에 같은 내용을 다시 승인하면 새 버전을 만들지 않는다.')]),
  ('책임·보존', [_adm3('WRITTEN_BY_ADMIN_USER_ID', '작성 관리자 식별 번호', 'Written By Administrator Identifier', '이 버전의 작성 관리자. 원본 행은 다음 작성 때 덮어쓴다.'), _adm3('APPROVED_BY_ADMIN_USER_ID', '승인 관리자 식별 번호', 'Approved By Administrator Identifier', '이 버전을 승인한 관리자 (PM-78 A).'),
   _ts3('APPROVED_AT', '승인 일시', 'Approved At', null='N'), _o('RETAIN_UNTIL_AT', H_, cons='', desc='종료할 때 종료 + 정책값 `DISPLAY_POLICY.PUBLISH_RETENTION_PERIOD`(6개월) (PM-86 A).'),
   _vc3('RETENTION_HOLD_REASON_CN', '보존 연장 사유', 'Retention Hold Reason Content', 167, '분쟁 중이면 적는다. 있으면 보존 일시가 지나도 지우지 않는다.')])],
 [('TARGET', '대상 세 칸(`EXHIBITION_ID`, `DISPLAY_CONTENT_ID`, `NOTICE_ID`) 중 정확히 하나 NOT NULL (선행 6)', '(EXHIBITION_ID IS NOT NULL) + (DISPLAY_CONTENT_ID IS NOT NULL) + (NOTICE_ID IS NOT NULL) = 1'),
  ('PERIOD', '`PUBLISH_END_AT IS NULL OR PUBLISH_END_AT >= PUBLISH_START_AT`', 'PUBLISH_END_AT IS NULL OR PUBLISH_END_AT >= PUBLISH_START_AT'),
  ('END', '종료 일시, 종료 사유, 최소 보존 일시는 함께 있거나 함께 없다 (PM-86 A, PM-406 A)', '(PUBLISH_END_AT IS NULL) = (PUBLISH_END_REASON_CD IS NULL) AND (PUBLISH_END_AT IS NULL) = (RETAIN_UNTIL_AT IS NULL)'),
  ('RETAIN', '`RETAIN_UNTIL_AT IS NULL OR RETAIN_UNTIL_AT >= PUBLISH_END_AT + INTERVAL 6 MONTH` (PM-86 A)', 'RETAIN_UNTIL_AT IS NULL OR RETAIN_UNTIL_AT >= PUBLISH_END_AT + INTERVAL 6 MONTH'),
  ('CHANGE', '버전 1만 최초이고, 최초가 아니면 바뀐 항목 목록 필수, 오류 정정이면 상세 필수 (PM-406 A)',
   "(PUBLISH_VER = 1) = (PUBLISH_CHANGE_REASON_CD = 'INITIAL') AND (PUBLISH_VER = 1) = (CHANGED_ITEM_KEY_JSON IS NULL) AND (PUBLISH_CHANGE_REASON_CD <> 'ERROR_CORRECTION' OR PUBLISH_CHANGE_REASON_CN IS NOT NULL)"),
  ('APPROVER', '이 버전의 작성 관리자와 승인 관리자는 다르다 (PM-78 A)', 'APPROVED_BY_ADMIN_USER_ID <> WRITTEN_BY_ADMIN_USER_ID')],
 [('UK', 'TARGET_VER', 'PUBLISH_TARGET_KEY_VAL, PUBLISH_VER', ''), ('UK', 'OPEN_VERSION_KEY_VAL', 'OPEN_VERSION_KEY_VAL', '(진행 중 버전은 대상당 1개)'), ('IX', 'RETAIN_UNTIL_AT', 'RETAIN_UNTIL_AT', '(보관 정리)'),
  ('IX', 'WRITTEN_BY_ADMIN_USER_ID', 'WRITTEN_BY_ADMIN_USER_ID', '(FK)'), ('IX', 'APPROVED_BY_ADMIN_USER_ID', 'APPROVED_BY_ADMIN_USER_ID', '(FK)')])

# =========================================================== 코드 값
CODES['DISPLAY_STATUS_CD'] = vals(*[(a, b, c, d) for a, b, c, d, _i in _STATUS if a != 'WITHDRAWN'], ('REVOKED', '철회', 'Revoked', '사유 필수. 되돌리지 않는다'),
                                  ('EMERGENCY_HIDDEN', '긴급 숨김', 'Emergency Hidden', '잘못된 게시물을 승인 없이 바로 숨김. 사유 필수. 다시 보이려면 검수와 승인을 다시 거친다 (PM-406 A 조건 13)'))
CODES['NOTICE_TYPE_CD'] = CODES['NOTICE_TYPE_CD'] + [('TERMS_CHANGE', '약관·처리방침 변경', 'Terms or Privacy Policy Change', '바뀌기 전에 미리 알림 (PM-406 A)', 5)]
CODES['PUBLISH_CHANGE_REASON_CD'] = vals(('INITIAL', '최초', 'Initial', ''), ('WORDING_CHANGE', '문구 수정', 'Wording Change', '이름, 설명, 이미지, 상품 구성'), ('BENEFIT_CHANGE', '혜택 변경', 'Benefit Change', '할인율·기간·조건'),
                                         ('ERROR_CORRECTION', '오류 정정', 'Error Correction', '상세 필수'), ('REPUBLISHED', '다시 공개', 'Republished', '긴급 숨김이나 종료 뒤 다시 승인'))
CODES['PUBLISH_END_REASON_CD'] = vals(('NEW_VERSION', '새 버전', 'New Version', ''), ('PERIOD_ENDED', '기간 종료', 'Period Ended', ''), ('REVOKED', '철회', 'Revoked', ''), ('EMERGENCY_HIDDEN', '긴급 숨김', 'Emergency Hidden', ''))
LATE_VALS3 = [('DISPLAY_STATUS_CD', 'EMERGENCY_HIDDEN'), ('NOTICE_TYPE_CD', 'TERMS_CHANGE')]
exec(compile(open(os.path.join(os.path.dirname(os.path.abspath(__file__)), 'phase3c.py'), encoding='utf-8').read(), 'phase3c.py', 'exec'))
