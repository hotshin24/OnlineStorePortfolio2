# 리뷰 3차 확정 설계 7개 (PM-408 A 리뷰 적립은 11:26 승인, 나머지는 PM-407·409·410·412·416·425·427·430 A, 사용자 승인 2026-12-25 07:30, 1번 창). data.py 끝에서 이 파일을 실행한다.
# 앞쪽의 정의(2026-12-08, 테이블 4개)에서 칸을 이름으로 가져와 순서와 바뀐 칸만 여기에 적는다.
# CHECK·인덱스 문장과 SQL을 한 자리에 적는다. `python3 tools/pdfgen/util/p2_sql.py rvw`가 SQL을 ddl/next/sql_rvw.py로 옮긴다.
_BY3 = {t['t']: t for t in T}
_OLD3 = {tn: {c[0]: c for g in t['cols'] for c in g[1]} for tn, t in _BY3.items()}
P2_SQL = {}   # {(테이블, 'ck'|'ix', 문장): [SQL 항목]}
R, S, M_, D, P, H_ = 'PRM_REVIEW', 'PRM_REVIEW_WRITER_SNAPSHOT', 'PRM_REVIEW_MODERATION', 'PRM_REVIEW_MEDIA', 'PRM_REVIEW_REPORT', 'PRM_REVIEW_HELPFUL'
_F3 = ('p', 'ko', 'en', 'typ', 'null', 'dflt', 'cons', 'desc')

def _o(name, tn=R, **kw):
    """앞쪽 정의의 칸을 가져와 준 값만 바꾼다"""
    k = dict(zip(_F3, _OLD3[tn][name])); assert set(kw) <= set(k), kw; k.update(kw); return tuple(k[x] for x in _F3)
def _ts3(p, ko, en, desc='', null='Y', d=''): return (p, ko, en, TS, null, d, '', desc)
def _vc3(p, ko, en, n, desc='', null='Y'): return (p, ko, en, f'VARCHAR({n})', null, '', '', desc)
def _cd3(p, ko, en, desc='', null='N', d='', n=30): return (p, ko, en, f'VARCHAR({n})', null, d, 'CK (값 목록)', desc)
def _int3(p, ko, en, ck, desc='', null='N', d='', typ='INT'): return (p, ko, en, typ, null, d, ck, desc)
def _adm3(p, ko, en, desc=''): return fk(p, ko, en, 'SYS_ADMIN_USER', 'Y', '', desc)
def _ck3(n, s, e): return (n, s, e)

def _put3(tn, ko, en, desc, basis, pk, delete, keep, cols, check, idx, **kw):
    t = _BY3.get(tn)
    if t is None: t = dict(t=tn, pii=False, ldel=False); T.append(t); _BY3[tn] = t
    t.update(ko=ko, en=en, desc=desc, basis=basis, pk=pk, delete=delete, part='없음', keep=keep, cols=cols, **kw)
    t['check'], t['idx'] = [], []
    for n, s, e in check:
        assert (tn, 'ck', s) not in P2_SQL, s; t['check'].append(s); P2_SQL[tn, 'ck', s] = [('CK', f'CK_{tn}_{n}', e)]
    for kind, n, cs, s in idx:   # 적힌 순서대로 만든다. FK 확인의 잠금 순서가 인덱스 순서를 따른다고 보고 SKU → 스타일 순서로 둔다 (1차 가격·공개 처리와 같음)
        full = f'{kind}_{tn}_{n}'; line = f'{kind} `{full}` ({cs if "(" in cs else ", ".join("`" + x + "`" for x in cs.split(", "))}){" " + s if s else ""}'
        t['idx'].append(line); P2_SQL[tn, 'ix', line] = [(kind, full, cs)]
def _fk3(tn, n, cs, parent, pcs, s):
    line = f'FK `FK_{tn}_{n}` ({", ".join("`" + x + "`" for x in cs.split(", "))}) → `{parent}` ({", ".join("`" + x + "`" for x in pcs.split(", "))}) {s}'
    _BY3[tn]['idx'].append(line); P2_SQL[tn, 'ix', line] = [('FK', f'FK_{tn}_{n}', cs, parent, pcs)]

_B3 = '사용자 승인 2026-12-25'
# =========================================================== 1. 상품 리뷰
_put3(R, '상품 리뷰', 'Product Review',
 '주문 상품 1건 = 리뷰 1개 (`ORDER_ITEM_ID` UK, 선행 17-1 A). 배송 완료부터 정책값 기한 안에 회원만 쓴다 (PM-101 A, PM-102 A, PM-106 A). 수정은 덮어쓰기 (선행 17-6 A). 상태 변경은 `SYS_STATUS_HIST`. '
 '작성 당시 사본, 노출 제한은 따로 둔다 (PM-407 A). 게시만 고객에게 보이고, 작성자 삭제·관리자 삭제·파기 중은 되돌리지 못하는 끝 상태다.',
 f'선행 6-1 C·17, 상품 53 B·PC-21 B, PM-101 A~PM-133 A, PM-137 A~PM-146 A, PM-407 A, PM-410 A, PM-422 A, PM-424 A, IM-1402 A ({_B3})',
 '대리 PK `REVIEW_ID` `AUTO_INCREMENT` (MY-1 A). 업무 키는 주문 상품 `ORDER_ITEM_ID` UK',
 '작성자 삭제·관리자 삭제는 상태로 남겨 다시 쓰지 못하게 한다 (PM-123 A). 주문 10년 삭제가 파기 중으로 바꾼 뒤 자식부터 물리 삭제한다 (PM-140 A)',
 '주문 보관(주문 확정 + 10년)과 같다 (PM-140 A). 탈퇴 확정 때 작성자 비식별화 (PM-139 A)',
 [('식별', [_o('REVIEW_ID', desc='사본·노출 제한·미디어·신고·도움돼요가 가리킨다.'), _o('ORDER_ITEM_ID'), _o('MEMBER_ID')]),
  ('상품', [_o('STYLE_ID'), _o('STYLE_COLOR_ID'), _o('SKU_ID'), _o('REVIEW_GROUP_STYLE_ID')]),
  ('평가', [_o('RATING_VAL', cons='CK (1~5)'), _o('SIZE_FEEDBACK_CD'), _o('DETAIL_RATING_JSON'), _o('REVIEW_BODY_CN'),
   _o('PHOTO_REVIEW_YN', desc='검사를 통과하고 게시 중인 사진이 1장 이상이면 Y (PM-118 A, PM-412 A). 사진 추가·삭제·숨김·검사 결과 트랜잭션이 함께 고치고 매일 검증한다.')]),
  ('상태', [_o('REVIEW_STATUS_CD', desc='게시, 숨김, 작성자 삭제, 관리자 삭제, 파기 중. 숨김 → 게시만 되돌린다. 작성자 삭제·관리자 삭제·파기 중에서는 게시로 돌아가지 못한다. UPDATE 조건에 이전 상태를 넣는다.'),
   _o('STATUS_CHANGED_AT'),
   ('CURRENT_REVIEW_MODERATION_ID', '지금 노출 제한 식별 번호', 'Current Review Moderation Identifier', ID, 'Y', '', '복합 FK', '리뷰 전체를 숨기거나 지운 제한. 사진 한 장의 제한은 가리키지 않는다 (앱 검사 + 매일 검증, PM-430 A). 숨김·관리자 삭제면 필수.'),
   qty('OPEN_REPORT_CNT', '처리 전 신고 회원 수 (캐시)', 'Open Report Count Cache', '지금 판의 유효한 글 신고를 한 서로 다른 회원 수. 유효 = 처리 전이고, `REPORTED_EDIT_CNT`가 지금 `EDIT_CNT`와 같고, 신고한 회원의 허위 확정 신고가 최근 12개월에 3번이 안 됨 (PM-428 A, PM-429 C를 고침). 사진·판매자 답글 신고는 세지 않는다 (PM-410 A, PM-422 A, PM-424 A). 글을 고치면 0부터 다시 센다. 리뷰 행을 잠근 채 회원 수를 다시 세어 넣는다. 정책값 `REVIEW_REPORT_HIDE_CNT`(5) 이상이면 같은 트랜잭션에서 숨긴다.'),
   _o('CONTENT_PURGE_DUE_AT', cons='', desc='작성자 삭제 시각 + 정책값 `REVIEW_DELETED_CONTENT_RETENTION`(30일). 지나면 본문·세부 평가·답글을 비운다 (PM-123 A).'),
   _o('CONTENT_PURGED_AT', cons=''),
   _ts3('PURGE_STARTED_AT', '파기 시작 일시', 'Purge Started At', '10년 삭제가 파기 중으로 바꾼 시각. 상태만 게시로 돌리는 UPDATE를 DB가 거절하고, 멈춘 파기를 찾는다.'),
   _o('WRITER_DEIDENTIFIED_AT', cons='', desc='탈퇴 확정 트랜잭션이 회원 번호와 사본의 체형을 비우고 이 시각을 넣는다 (PM-139 A). 화면은 "탈퇴한 회원".')]),
  ('수정·집계', [_o('LAST_EDITED_AT'), _o('EDIT_CNT', desc='횟수 제한 없음 (PM-127 A). 늘면 바뀐 글이라 같은 회원이 다시 신고할 수 있다 (PM-410 A).'), _o('AGGREGATE_CHANGED_AT'),
   _o('HELPFUL_CNT', desc='눌렀고 제외되지 않았거나 제외가 풀린 행의 수. 누를 때 고치지 않고 1분마다 모아서 반영한다 (PM-409 A). 매일 검증.')]),
  ('판매자 답글', [_o('SELLER_REPLY_CN', desc='답글 1개, 덮어쓰기 (PM-129 A). 답글 규칙(PM-431)을 정하기 전에는 쓰지 않는다 (PM-415 A 조건 6). 내용 변경은 데이터 변경 로그.'), _adm3('SELLER_REPLIED_BY_ADMIN_USER_ID', '답글 작성 관리자 식별 번호', 'Seller Replied By Administrator Identifier', '답글과 함께 NULL / NOT NULL (CK).'),
   _ts3('SELLER_REPLIED_AT', '답글 일시', 'Seller Replied At', '처음 답글 시각.'), _o('SELLER_REPLY_UPDATED_AT')]),
  ('베스트', [_o('BEST_SELECTED_AT', cons='', desc='적립금을 열 때 함께 쓴다. 그 전에는 비운다 (IM-1402 A). 별점과 무관하게 고른다 (PM-146 A).'), _o('BEST_SELECTED_BY_ADMIN_USER_ID', cons='FK → `SYS_ADMIN_USER`')]),
  ('대가 표시', [_o('COMPENSATION_TYPE_CD'), _o('COMPENSATION_DISCLOSURE_DESC')]), ('운영', [rowver()])],
 [_ck3('MODERATION', '상태가 숨김·관리자 삭제 ⇔ `CURRENT_REVIEW_MODERATION_ID` NOT NULL (PM-407 A)', "(REVIEW_STATUS_CD IN ('HIDDEN', 'DELETED_BY_ADMIN')) = (CURRENT_REVIEW_MODERATION_ID IS NOT NULL)"),
  _ck3('CONTENT_PURGE', '작성자 삭제면 `CONTENT_PURGE_DUE_AT` 필수이고 작성자 삭제·파기 중에만 허용. 비움 일시가 있으면 예정 일시 필수. 본문이 NULL ⇔ 비움 일시 NOT NULL (PM-123 A, PM-140 A)',
   "(REVIEW_STATUS_CD <> 'DELETED_BY_WRITER' OR CONTENT_PURGE_DUE_AT IS NOT NULL) AND (CONTENT_PURGE_DUE_AT IS NULL OR REVIEW_STATUS_CD IN ('DELETED_BY_WRITER', 'PURGING')) AND (CONTENT_PURGED_AT IS NULL OR CONTENT_PURGE_DUE_AT IS NOT NULL) AND (REVIEW_BODY_CN IS NULL) = (CONTENT_PURGED_AT IS NOT NULL)"),
  _ck3('PURGE_STARTED', '상태가 파기 중 ⇔ `PURGE_STARTED_AT` NOT NULL (PM-140 A)', "(REVIEW_STATUS_CD = 'PURGING') = (PURGE_STARTED_AT IS NOT NULL)"),
  _ck3('WRITER_DEIDENTIFIED', '`MEMBER_ID` NULL ⇔ `WRITER_DEIDENTIFIED_AT` NOT NULL (PM-139 A)', "(MEMBER_ID IS NULL) = (WRITER_DEIDENTIFIED_AT IS NOT NULL)"),
  _ck3('SELLER_REPLY', '답글·작성 관리자·답글 일시는 함께 NULL이거나 함께 NOT NULL. 수정 일시는 답글이 있을 때만 (PM-129 A)', "(SELLER_REPLY_CN IS NULL) = (SELLER_REPLIED_BY_ADMIN_USER_ID IS NULL) AND (SELLER_REPLY_CN IS NULL) = (SELLER_REPLIED_AT IS NULL) AND (SELLER_REPLY_UPDATED_AT IS NULL OR SELLER_REPLIED_AT IS NOT NULL)"),
  _ck3('BEST_SELECTED', '베스트 선정 일시와 선정 관리자는 함께 NULL이거나 함께 NOT NULL (PM-130 A)', "(BEST_SELECTED_AT IS NULL) = (BEST_SELECTED_BY_ADMIN_USER_ID IS NULL)"),
  _ck3('COMPENSATION', '대가 유형이 없음이 아니다 ⇔ 표시 문구 NOT NULL (PM-137 A)', "(COMPENSATION_TYPE_CD <> 'NONE') = (COMPENSATION_DISCLOSURE_DESC IS NOT NULL)")],
 [('UK', 'ORDER_ITEM_ID', 'ORDER_ITEM_ID', '(선행 17-1 A)'), ('IX', 'MEMBER_ID', 'MEMBER_ID', '(FK, 내 리뷰·탈퇴·병합)'), ('IX', 'SKU_ID', 'SKU_ID', '(FK)'), ('IX', 'STYLE_COLOR', 'STYLE_ID, STYLE_COLOR_ID', '(복합 FK, 컬러별 수)'),
  ('IX', 'GROUP_STATUS_CREATED', 'REVIEW_GROUP_STYLE_ID, REVIEW_STATUS_CD, CREATED_AT', '(최신순)'), ('IX', 'GROUP_STATUS_HELPFUL', 'REVIEW_GROUP_STYLE_ID, REVIEW_STATUS_CD, HELPFUL_CNT', '(도움 많은 순)'),
  ('IX', 'GROUP_STATUS_PHOTO', 'REVIEW_GROUP_STYLE_ID, REVIEW_STATUS_CD, PHOTO_REVIEW_YN', '(포토 필터)'), ('IX', 'AGGREGATE_CHANGED_AT', 'AGGREGATE_CHANGED_AT', '(상품 캐시 배치)'), ('IX', 'CONTENT_PURGE_DUE_AT', 'CONTENT_PURGE_DUE_AT', '(내용 비움 배치)'),
  ('IX', 'CURRENT_MODERATION', 'CURRENT_REVIEW_MODERATION_ID, REVIEW_ID', '(복합 FK)'), ('IX', 'SELLER_REPLIED_BY_ADMIN_USER_ID', 'SELLER_REPLIED_BY_ADMIN_USER_ID', '(FK)'), ('IX', 'BEST_SELECTED_BY_ADMIN_USER_ID', 'BEST_SELECTED_BY_ADMIN_USER_ID', '(FK)')])
_fk3(R, 'STYLE_COLOR', 'STYLE_ID, STYLE_COLOR_ID', 'PRD_STYLE_COLOR', 'STYLE_ID, STYLE_COLOR_ID', '(PM-111 A)')
_fk3(R, 'CURRENT_MODERATION', 'CURRENT_REVIEW_MODERATION_ID, REVIEW_ID', M_, 'REVIEW_MODERATION_ID, REVIEW_ID', '(순환 FK, 다른 리뷰의 제한을 가리키지 못함)')

# =========================================================== 2. 작성 당시 사본
_BODY = ['HEIGHT_CM_VAL', 'WEIGHT_KG_VAL', 'USUAL_TOP_SIZE_CD', 'USUAL_BOTTOM_SIZE_CD', 'USUAL_WAIST_SIZE_CD', 'USUAL_SHOE_SIZE_CD']
_NOBODY = f"COALESCE({', '.join(_BODY[2:])}) IS NULL AND HEIGHT_CM_VAL IS NULL AND WEIGHT_KG_VAL IS NULL"
_put3(S, '리뷰 작성 당시 사본', 'Review Writer Snapshot',
 '리뷰를 쓸 때의 컬러, 사이즈, 등급, 체형. 리뷰와 1:1이고 모든 리뷰에 1행. 1:1로 나눈 근거(규칙 5의 예외, PM-407 A 조건): ① 체형은 동의 철회나 탈퇴 때 본문과 다른 시점에 지운다. 본문 행에 두면 지우는 처리가 목록 화면이 읽는 행을 잠근다. ② 목록·정렬·별점 집계는 본체만 읽는다. ③ 한 표로 두면 40칸을 넘는다. 사본이 없는 리뷰는 매일 검증이 찾는다.',
 f'선행 17-2 B~17-5 B, PM-107 A~PM-111 A, PM-139 A, PM-407 A ({_B3})', '공유 PK `REVIEW_ID` (리뷰와 1:1)', '물리 삭제. 리뷰를 지울 때 먼저', '리뷰와 같이. 체형 6칸은 동의 철회·탈퇴·작성자 삭제 때 먼저 비운다',
 [('식별', [fk('REVIEW_ID', '리뷰 식별 번호', 'Review Identifier', R, extra='PK', desc='리뷰와 같은 트랜잭션에서 만든다.'), ref('SOURCE_CLAIM_ITEM_ID', '교환 클레임 상품 식별 번호', 'Source Exchange Claim Item Identifier', desc='교환으로 바뀐 사이즈의 근거 (PM-107 A). 교환이 아니면 NULL.')]),
  ('상품', [_vc3('COLOR_DISPLAY_NM', '작성 당시 컬러명', 'Color Display Name', 34, '스타일 컬러 `COLOR_DISPLAY_NM` 사본. 예: 차콜 멜란지.', 'N'), _vc3('SIZE_DISPLAY_NM', '작성 당시 사이즈명', 'Size Display Name', 20, '고객 표시 표기 사본. 예: M, 250.', 'N')]),
  ('등급', [_o('GRADE_ID'), _vc3('GRADE_NM', '작성 당시 등급 이름', 'Member Grade Name', 34, '`MBR_GRADE.GRADE_NM` 사본. 예: 골드.')]),
  ('체형', [_cd3('WEARER_TYPE_CD', '착용자 구분 코드', 'Wearer Type Code', '선물 받은 사람의 체형을 작성자의 것으로 보지 않는다.', d="'WRITER'"),
   ref('BODY_CONSENT_ID', '체형 정보 동의 식별 번호', 'Body Information Consent Identifier', desc='저장 근거가 된 `MBR_CONSENT` 행. 철회 때 지울 대상을 찾는다.'),
   *[_o(c, cons={'HEIGHT_CM_VAL': 'CK (100~230)', 'WEIGHT_KG_VAL': 'CK (25~250)'}.get(c, '')) for c in _BODY]]),
  ('파기', [_ts3('BODY_INFORMATION_PURGED_AT', '체형 정보 파기 일시', 'Body Information Purged At', '입력하지 않은 것과 지운 것을 구분한다.'), _cd3('BODY_INFORMATION_PURGE_REASON_CD', '체형 정보 파기 사유 코드', 'Body Information Purge Reason Code', '파기 일시와 함께 NULL / NOT NULL (CK).', 'Y')])],
 [_ck3('GRADE', '`GRADE_ID`와 `GRADE_NM`은 함께 NULL이거나 함께 NOT NULL (PM-110 A)', "(GRADE_ID IS NULL) = (GRADE_NM IS NULL)"),
  _ck3('BODY_CONSENT', '착용자가 작성자이고 체형 6칸 중 하나라도 있으면 `BODY_CONSENT_ID` NOT NULL (PM-407 A)', f"WEARER_TYPE_CD <> 'WRITER' OR BODY_CONSENT_ID IS NOT NULL OR ({_NOBODY})"),
  _ck3('BODY_PURGE', '파기 일시와 사유는 함께 NULL이거나 함께 NOT NULL. 파기 일시가 있으면 체형 6칸 모두 NULL (PM-139 A)', f"(BODY_INFORMATION_PURGED_AT IS NULL) = (BODY_INFORMATION_PURGE_REASON_CD IS NULL) AND (BODY_INFORMATION_PURGED_AT IS NULL OR ({_NOBODY}))")],
 [('IX', 'GRADE_ID', 'GRADE_ID', '(FK)'), ('IX', 'BODY_CONSENT_ID', 'BODY_CONSENT_ID', '(동의 철회 때 대상 찾기)')])

# =========================================================== 3. 노출 제한
_put3(M_, '리뷰 노출 제한', 'Review Moderation',
 '리뷰 전체나 사진 한 장을 숨기거나 지운 일 1번 = 1행. 사유, 권리침해 임시조치, 이의제기, 결과를 한 회차에 담는다. 같은 리뷰가 여러 번 숨겨질 수 있어 1:N이다 (PM-407 A). 이 행이 원본이고 사진 행의 숨김 칸은 사본이다 (PM-430 A). '
 '다시 보이기 전에 반품·배송 완료 취소·제재·권리침해·남은 신고가 없는지 본다. 하나라도 있으면 그 사유로 다음 회차를 연다 (PM-427 A 조건).',
 f'PM-122 A, PM-126 A, PM-143 A, PM-144 A, PM-407 A, PM-416 A, PM-427 A, PM-430 A, AD-56 A, PM-433 A ({_B3})', '대리 PK `REVIEW_MODERATION_ID` `AUTO_INCREMENT` (MY-1 A). UK (리뷰, 회차)', '물리 삭제. 리뷰를 지울 때 신고 다음에', '리뷰와 같이',
 [('식별', [('REVIEW_MODERATION_ID', '리뷰 노출 제한 고유 식별 번호', 'Review Moderation Unique Identifier', ID, 'N', '', 'PK', '리뷰와 신고가 가리킨다.'), fk('REVIEW_ID', '리뷰 식별 번호', 'Review Identifier', R),
   ref('REVIEW_MEDIA_ID', '숨긴 미디어 식별 번호', 'Moderated Review Media Identifier', desc='NULL이면 리뷰 전체, 있으면 그 사진 한 장 (PM-430 A). 사진 행이 먼저 지워져도 이 기록은 남아 FK가 없다. 그 리뷰의 사진인지는 앱 검사 + 매일 검증.'),
   _int3('MODERATION_SN', '노출 제한 회차', 'Moderation Sequence', 'CK (1 이상)', '리뷰 안에서 몇 번째 제한인지.'), _cd3('MODERATION_TRIGGER_CD', '노출 제한 계기 코드', 'Moderation Trigger Code', '자동 숨김이 잘못된 비율을 본다.')]),
  ('조치', [_cd3('HIDDEN_REASON_CD', '숨김 사유 코드', 'Hidden Reason Code', '값 목록이 곧 공개하는 삭제 기준이다 (전자상거래법 21조의4, PM-122 A).'),
   _vc3('HIDDEN_REASON_CN', '숨김 사유 상세', 'Hidden Reason Content', 167, '기타와 권리침해 임시조치면 필수 (CK). 신청인의 이름과 연락처는 적지 않는다 (PM-416 A).'),
   _ts3('HIDDEN_AT', '숨김 일시', 'Hidden At', '임시조치 30일을 세는 시작.', 'N'), _adm3('HIDDEN_BY_ADMIN_USER_ID', '숨김 처리 관리자 식별 번호', 'Hidden By Administrator Identifier', '자동으로 숨겼으면 NULL. 이 관리자는 이의를 심사하지 못한다 (AD-56 A, CK).'),
   qty('REPORT_CNT', '숨길 때 신고 회원 수', 'Report Count When Hidden', '숨긴 순간의 서로 다른 신고 회원 수. 기준값이 바뀐 뒤에도 남는다.'), _ts3('WRITER_NOTIFIED_AT', '작성자 통지 일시', 'Writer Notified At', '작성자에게 알린 시각 (정보통신망법 44조의2 2항, PM-416 A).')]),
  ('권리침해', [fk('RIGHTS_REQUEST_INQUIRY_ID', '권리침해 요청 문의 식별 번호', 'Rights Infringement Request Inquiry Identifier', 'CLM_INQUIRY', 'Y', desc='이 숨김을 부른 권리침해 요청 (CL-222 A). 고객센터를 열기 전에 전화·이메일로 받은 것은 NULL (PM-416 A). 문의를 3년 뒤 파기할 때 먼저 비운다.'),
   _ts3('RIGHTS_REQUEST_RECEIVED_AT', '권리침해 요청 접수 일시', 'Rights Infringement Request Received At', '전화나 이메일로 받은 시각. 계기가 권리침해 요청이면 늘 필수이고, 문의로 받은 요청은 문의의 접수 일시를 복사한다. 문의를 파기해도 접수 시각이 남는다 (CK, PM-416 A 조건).'),
   _ts3('RIGHTS_APPLICANT_NOTIFIED_AT', '권리침해 신청인 통지 일시', 'Rights Infringement Applicant Notified At', '담당자가 신청인에게 직접 답한 시각 (CK, PM-416 A 조건). 비어 있는 요청은 매일 검증이 다음 날 알린다.'),
   _ts3('TEMP_MEASURE_END_AT', '임시조치 종료 일시', 'Temporary Measure End At', '권리침해 임시조치면 필수이고 숨김 일시 + 30일을 넘지 못한다 (CK, PM-143 A). 기한까지 판단하지 못한 때의 처리는 PM-432의 답을 기다린다.')]),
  ('이의제기', [_ts3('OBJECTION_AT', '이의제기 일시', 'Objection At', '숨김 1회당 1번 (PM-126 A). 권리침해 임시조치면 작성자의 재게시 요청이다.'), _vc3('OBJECTION_CN', '이의제기 내용', 'Objection Content', 334, '탈퇴·내용 비움 때 NULL로 바꾼다.'),
   _cd3('OBJECTION_RESULT_CD', '이의제기 처리 결과 코드', 'Objection Result Code', '인정·기각.', 'Y', n=20), _vc3('OBJECTION_RESULT_CN', '이의제기 처리 사유', 'Objection Result Content', 167, '작성자에게 알릴 까닭. 기각이면 필수 (CK).'),
   _ts3('OBJECTION_PROCESSED_AT', '이의제기 처리 일시', 'Objection Processed At', '결과와 함께 NULL / NOT NULL (CK).'),
   _adm3('OBJECTION_PROCESSED_BY_ADMIN_USER_ID', '이의제기 처리 관리자 식별 번호', 'Objection Processed By Administrator Identifier', '숨긴 관리자와 달라야 한다 (CK, AD-56 A). 이어진 신고를 인정한 관리자와도 달라야 한다 (앱 검사 + 매일 검증, PM-433 A).')]),
  ('종료', [_cd3('MODERATION_STATUS_CD', '노출 제한 상태 코드', 'Moderation Status Code', '진행 중은 리뷰 전체에 하나, 사진마다 하나 (함수 UK).', d="'ACTIVE'"), _ts3('CLOSED_AT', '노출 제한 종료 일시', 'Closed At', '진행 중 ⇔ NULL (CK).'), rowver()])],
 [_ck3('HIDDEN_REASON_CN', '사유가 기타·권리침해 임시조치면 `HIDDEN_REASON_CN` NOT NULL (PM-416 A)', "HIDDEN_REASON_CD NOT IN ('OTHER', 'RIGHTS_INFRINGEMENT_TEMP') OR HIDDEN_REASON_CN IS NOT NULL"),
  _ck3('HIDDEN_BY', '계기가 관리자·권리침해 요청이면 `HIDDEN_BY_ADMIN_USER_ID` NOT NULL', "MODERATION_TRIGGER_CD NOT IN ('ADMIN', 'RIGHTS_REQUEST') OR HIDDEN_BY_ADMIN_USER_ID IS NOT NULL"),
  _ck3('TEMP_MEASURE', '사유가 권리침해 임시조치 ⇔ `TEMP_MEASURE_END_AT` NOT NULL. 종료는 숨김 일시 뒤, 30일 이내 (PM-143 A)', "(HIDDEN_REASON_CD = 'RIGHTS_INFRINGEMENT_TEMP') = (TEMP_MEASURE_END_AT IS NOT NULL) AND (TEMP_MEASURE_END_AT IS NULL OR (TEMP_MEASURE_END_AT > HIDDEN_AT AND TEMP_MEASURE_END_AT <= HIDDEN_AT + INTERVAL 30 DAY))"),
  _ck3('RIGHTS_REQUEST', '계기가 권리침해 요청이면 `RIGHTS_REQUEST_RECEIVED_AT` NOT NULL (문의 번호가 있어도). 접수 일시는 숨김 일시 이하. 신청인 통지 일시는 접수 일시가 있을 때만, 그 이후 (PM-416 A)',
   "(MODERATION_TRIGGER_CD <> 'RIGHTS_REQUEST' OR RIGHTS_REQUEST_RECEIVED_AT IS NOT NULL) AND (RIGHTS_REQUEST_RECEIVED_AT IS NULL OR RIGHTS_REQUEST_RECEIVED_AT <= HIDDEN_AT) AND (RIGHTS_APPLICANT_NOTIFIED_AT IS NULL OR (RIGHTS_REQUEST_RECEIVED_AT IS NOT NULL AND RIGHTS_APPLICANT_NOTIFIED_AT >= RIGHTS_REQUEST_RECEIVED_AT))"),
  _ck3('OBJECTION', '이의 일시는 숨김 일시 이후. 이의 내용이나 결과가 있으면 이의 일시 NOT NULL. 내용만 비우는 것은 된다 (PM-126 A, PM-139 A)', "(OBJECTION_AT IS NULL OR OBJECTION_AT >= HIDDEN_AT) AND (OBJECTION_CN IS NULL OR OBJECTION_AT IS NOT NULL) AND (OBJECTION_RESULT_CD IS NULL OR OBJECTION_AT IS NOT NULL)"),
  _ck3('OBJECTION_RESULT', '이의 결과·처리 일시·처리 관리자는 함께 NULL이거나 함께 NOT NULL. 기각이면 처리 사유 NOT NULL (PM-126 A)', "(OBJECTION_RESULT_CD IS NULL) = (OBJECTION_PROCESSED_AT IS NULL) AND (OBJECTION_RESULT_CD IS NULL) = (OBJECTION_PROCESSED_BY_ADMIN_USER_ID IS NULL) AND (OBJECTION_RESULT_CD IS NULL OR OBJECTION_RESULT_CD <> 'REJECTED' OR OBJECTION_RESULT_CN IS NOT NULL)"),
  _ck3('OBJECTION_OTHER_ADMIN', '이의 처리 관리자 ≠ 숨긴 관리자 (한쪽이 NULL이면 통과, AD-56 A)', "OBJECTION_PROCESSED_BY_ADMIN_USER_ID IS NULL OR HIDDEN_BY_ADMIN_USER_ID IS NULL OR OBJECTION_PROCESSED_BY_ADMIN_USER_ID <> HIDDEN_BY_ADMIN_USER_ID"),
  _ck3('OBJECTION_PENDING', '이의가 있으면 결과를 적어야 재게시·삭제 확정으로 닫는다 (AD-56 A). 반품 등으로 대체하거나 작성자가 지우는 것은 된다', "MODERATION_STATUS_CD NOT IN ('REPUBLISHED', 'DELETION_CONFIRMED') OR OBJECTION_AT IS NULL OR OBJECTION_RESULT_CD IS NOT NULL"),
  _ck3('CLOSED', '상태가 진행 중 ⇔ `CLOSED_AT` NULL. 종료 일시는 숨김 일시 이후', "(MODERATION_STATUS_CD = 'ACTIVE') = (CLOSED_AT IS NULL) AND (CLOSED_AT IS NULL OR CLOSED_AT >= HIDDEN_AT)")],
 [('UK', 'REVIEW_ID_MODERATION_SN', 'REVIEW_ID, MODERATION_SN', ''), ('UK', 'REVIEW_MODERATION_ID_REVIEW_ID', 'REVIEW_MODERATION_ID, REVIEW_ID', '(리뷰가 복합 FK로 가리킴)'),
  ('UK', 'ACTIVE', "(CASE WHEN MODERATION_STATUS_CD = 'ACTIVE' THEN REVIEW_ID END), (COALESCE(REVIEW_MEDIA_ID, 0))", '(함수 UK, 진행 중은 리뷰 전체에 하나·사진마다 하나, PM-430 A)'), ('IX', 'STATUS_TEMP_MEASURE_END_AT', 'MODERATION_STATUS_CD, TEMP_MEASURE_END_AT', '(임시조치 만료)'),
  ('IX', 'RIGHTS_REQUEST_INQUIRY_ID', 'RIGHTS_REQUEST_INQUIRY_ID', '(FK, 문의 파기)'), ('IX', 'HIDDEN_BY_ADMIN_USER_ID', 'HIDDEN_BY_ADMIN_USER_ID', '(FK)'), ('IX', 'OBJECTION_PROCESSED_BY', 'OBJECTION_PROCESSED_BY_ADMIN_USER_ID', '(FK)')])

# =========================================================== 4. 미디어
_put3(D, '리뷰 미디어', 'Review Media',
 '리뷰 사진·영상 1개 = 1행 (PM-117 A). 검사를 통과하기 전에는 고객에게 보이지 않는다 (PM-412 A). 사진은 JPG·PNG, 최대 5장, 한 장 10MB이고 영상은 받지 않는다 (PM-415 A). 서버가 새로 만든 파일을 저장해 위치 등 숨은 정보를 남기지 않는다. '
 '고객이 사진이나 리뷰를 지우면 사진은 바로 접근을 막고 파일과 행을 지운다 (PM-425 A, 415-사진 A). 증거로 남겨야 하는 예외는 따로 구분한다.',
 f'선행 6-2 B, PM-117 A~PM-120 A, PM-147 A, PM-412 A, PM-425 A, PM-430 A ({_B3})', '대리 PK `REVIEW_MEDIA_ID` `AUTO_INCREMENT` (MY-1 A). 함수 UK (리뷰, 순서)', '물리 삭제. 파일을 먼저, 행을 나중에. 리뷰를 지울 때 먼저',
 '고객이 지운 사진은 바로 파기. 숨긴 사진의 보관 기간은 정하지 않았다 (PM-415 A 조건 5)',
 [('식별', [_o('REVIEW_MEDIA_ID', D), _o('REVIEW_ID', D), _o('SORT_SN', D), _o('MEDIA_KIND_CD', D)]),
  ('파일', [_vc3('FILE_URL', '파일 경로', 'File URL', 500, '저장소 경로만.', 'N'), ('FILE_SHA256_HASH', '파일 해시', 'File SHA-256 Hash', 'BINARY(32)', 'N', '', '', '같은 사진을 여러 리뷰에 쓰는 가짜 리뷰를 찾는다.'),
   _int3('FILE_SIZE_BYTE_VAL', '파일 크기 (바이트)', 'File Size in Bytes', 'CK (1 이상)', typ='BIGINT'), _vc3('MIME_TYPE_VAL', '파일 형식 값', 'MIME Type Value', 50, '확장자가 아니라 내용으로 판정한 값 (PM-412 A).', 'N'),
   _int3('WIDTH_PIXEL_VAL', '가로 픽셀', 'Width in Pixels', 'CK (1 이상)'), _int3('HEIGHT_PIXEL_VAL', '세로 픽셀', 'Height in Pixels', 'CK (1 이상)'), _int3('VIDEO_DURATION_SECOND_VAL', '영상 재생 시간 (초)', 'Video Duration in Seconds', 'CK (1 이상)', '영상이면 필수 (CK).', 'Y'),
   _vc3('VIDEO_THUMBNAIL_URL', '영상 썸네일 경로', 'Video Thumbnail URL', 500, '영상이면 필수 (CK).')]),
  ('검사', [_cd3('SCAN_STATUS_CD', '파일 검사 상태 코드', 'File Scan Status Code', '통과한 것만 고객에게 보인다 (PM-412 A).', d="'PENDING'"), _ts3('SCANNED_AT', '파일 검사 일시', 'File Scanned At', '대기 ⇔ NULL (CK).')]),
  ('마케팅 활용 동의', [_o('MARKETING_USE_CONSENT_YN', D), _o('MARKETING_USE_CONSENTED_AT', D, cons='', desc='동의 Y면 필수 (CK). 철회해도 지우지 않는다.'), _ts3('MARKETING_USE_REVOKED_AT', '마케팅 활용 철회 일시', 'Marketing Use Revoked At', '동의 Y면 NULL (CK).')]),
  ('노출', [_o('MEDIA_DISPLAY_STATUS_CD', D), _o('HIDDEN_REASON_CD', D, desc='숨김이면 필수 (CK). 노출 제한 행의 사본 (PM-430 A).'), _o('HIDDEN_BY_ADMIN_USER_ID', D, desc='자동 숨김이면 NULL. 노출 제한 행의 사본.'), _o('HIDDEN_AT', D, cons=''), _o('FILE_DELETE_DUE_AT', D, desc='이 시각이 지난 사진은 일 배치가 파일을 지우고 행을 지운다. 고객이 지운 사진은 그 시각을 넣고 바로 지우며, 실패하면 배치가 다시 지운다 (PM-425 A, 415-사진 A). 숨긴 사진은 보관 기간을 정할 때까지 비운다.')])],
 [_ck3('VIDEO', '영상 ⇔ 재생 시간 NOT NULL이고 썸네일 경로 NOT NULL (PM-117 A)', "(MEDIA_KIND_CD = 'VIDEO') = (VIDEO_DURATION_SECOND_VAL IS NOT NULL) AND (MEDIA_KIND_CD = 'VIDEO') = (VIDEO_THUMBNAIL_URL IS NOT NULL)"),
  _ck3('MIME_TYPE_VAL', '사진은 image/jpeg·image/png, 영상은 video/mp4 (PM-412 A, PM-415 A 조건 2)', "(MEDIA_KIND_CD = 'IMAGE' AND MIME_TYPE_VAL IN ('image/jpeg', 'image/png')) OR (MEDIA_KIND_CD = 'VIDEO' AND MIME_TYPE_VAL = 'video/mp4')"),
  _ck3('SCANNED', '검사 상태가 대기 ⇔ `SCANNED_AT` NULL (PM-412 A)', "(SCAN_STATUS_CD = 'PENDING') = (SCANNED_AT IS NULL)"),
  _ck3('MARKETING_USE', '동의 Y면 동의 일시 NOT NULL이고 철회 일시 NULL. 철회 일시가 있으면 동의 일시가 있고 그 이후 (PM-147 A)', "(MARKETING_USE_CONSENT_YN = 'N' OR (MARKETING_USE_CONSENTED_AT IS NOT NULL AND MARKETING_USE_REVOKED_AT IS NULL)) AND (MARKETING_USE_REVOKED_AT IS NULL OR (MARKETING_USE_CONSENTED_AT IS NOT NULL AND MARKETING_USE_REVOKED_AT >= MARKETING_USE_CONSENTED_AT))"),
_ck3('HIDDEN', '숨김 사유와 숨김 일시는 함께 NULL이거나 함께 NOT NULL. 숨김이면 필수, 게시면 NULL, 작성자가 뺀 사진은 둘 다 된다. 관리자는 숨김 일시가 있을 때만 (PM-119 A, PM-425 A)',
   "(HIDDEN_REASON_CD IS NULL) = (HIDDEN_AT IS NULL) AND (MEDIA_DISPLAY_STATUS_CD <> 'HIDDEN' OR HIDDEN_AT IS NOT NULL) AND (MEDIA_DISPLAY_STATUS_CD <> 'PUBLISHED' OR HIDDEN_AT IS NULL) AND (HIDDEN_BY_ADMIN_USER_ID IS NULL OR HIDDEN_AT IS NOT NULL)"),
  _ck3('REMOVED', '작성자가 뺀 사진이면 `FILE_DELETE_DUE_AT` NOT NULL (PM-425 A)', "MEDIA_DISPLAY_STATUS_CD <> 'REMOVED_BY_WRITER' OR FILE_DELETE_DUE_AT IS NOT NULL")],
 [('UK', 'SORT', "(CASE WHEN MEDIA_DISPLAY_STATUS_CD <> 'REMOVED_BY_WRITER' THEN REVIEW_ID END), SORT_SN", '(함수 UK, 뺀 사진은 순서 자리를 차지하지 않음, PM-425 A)'), ('IX', 'REVIEW_ID_SORT_SN', 'REVIEW_ID, SORT_SN', '(FK, 리뷰의 사진 순서)'), ('IX', 'FILE_DELETE_DUE_AT', 'FILE_DELETE_DUE_AT', '(파일 정리 배치)'), ('IX', 'SCAN_STATUS_CD_CREATED_AT', 'SCAN_STATUS_CD, CREATED_AT', '(검사 대기열)'),
  ('IX', 'FILE_SHA256_HASH', 'FILE_SHA256_HASH', '(같은 사진 찾기)'), ('IX', 'HIDDEN_BY_ADMIN_USER_ID', 'HIDDEN_BY_ADMIN_USER_ID', '(FK)')])

# =========================================================== 5. 신고
_put3(P, '리뷰 신고', 'Review Report',
 '회원의 글·사진·판매자 답글 신고. 같은 내용은 대상마다 한 번이고, 글이 바뀌면 다시 신고할 수 있다 (PM-410 A). 자동 숨김은 건수가 아니라 서로 다른 회원 수로 판단한다 (PM-422 A).',
 f'PM-124 A, PM-125 A, PM-139 A, PM-410 A, PM-422 A, PM-424 A, PM-433 A ({_B3})', '대리 PK `REVIEW_REPORT_ID` `AUTO_INCREMENT` (MY-1 A). 함수 UK로 같은 신고를 막음', '물리 삭제. 신고자 탈퇴 확정 때 그 회원의 행 (PM-139 A). 리뷰를 지울 때 노출 제한보다 먼저', '리뷰와 같이',
 [('식별', [('REVIEW_REPORT_ID', '리뷰 신고 고유 식별 번호', 'Review Report Unique Identifier', ID, 'N', '', 'PK', ''), fk('REVIEW_ID', '리뷰 식별 번호', 'Review Identifier', R), fk('REPORTER_MEMBER_ID', '신고 회원 식별 번호', 'Reporter Member Identifier', 'MBR_MEMBER', desc='본인 리뷰는 신고하지 못한다 (앱 검사).'),
   _int3('REPORTED_EDIT_CNT', '신고 당시 리뷰 수정 횟수', 'Reported Edit Count', 'CK (0 이상)', '어느 내용을 신고했는지. 글이 바뀌면 값이 달라져 다시 신고할 수 있다 (PM-410 A).')]),
  ('신고', [_o('REPORT_REASON_CD', P), _o('REPORT_DETAIL_CN', P), _cd3('REPORT_TARGET_CD', '신고 대상 구분 코드', 'Report Target Code', '글, 사진, 판매자 답글을 따로 센다.', d="'BODY'"), ref('REVIEW_MEDIA_ID', '신고 대상 미디어 식별 번호', 'Reported Review Media Identifier', desc='사진이 먼저 지워질 수 있어 FK가 없다.'),
   _cd3('SALES_CHANNEL_CD', '신고 판매 채널 코드', 'Report Sales Channel Code', '판매 채널 그룹 `SALES_CHANNEL`을 함께 쓴다.', n=20)]),
  ('처리', [_o('REPORT_RESULT_CD', P, desc='대기(기본)·인정·기각. 처리하면 신고 회원 수를 다시 센다.'), fk('REVIEW_MODERATION_ID', '이어진 노출 제한 식별 번호', 'Review Moderation Identifier', M_, 'Y', desc='이 신고로 시작되거나 유지된 숨김. 글·사진 신고를 인정하면 서버가 반드시 채운다 (PM-433 A의 검증이 이 칸으로 찾음).'),
   _vc3('PROCESS_COMMENT_CN', '처리 의견', 'Process Comment Content', 167, '신고자에게 알릴 까닭. 기각이면 필수 (CK).'), yn('FALSE_REPORT_YN', '거짓 신고 여부', 'False Report Yes or No', 'N', '기각한 신고만 Y (CK).'),
   _ts3('PROCESSED_AT', '처리 일시', 'Processed At', '대기 ⇔ NULL (CK).'), _adm3('PROCESSED_BY_ADMIN_USER_ID', '처리 관리자 식별 번호', 'Processed By Administrator Identifier'), _ts3('REPORTER_NOTIFIED_AT', '신고자 통지 일시', 'Reporter Notified At', '처리 일시 이후 (CK).')])],
 [_ck3('TARGET_MEDIA', '대상이 사진 ⇔ `REVIEW_MEDIA_ID` NOT NULL (PM-410 A)', "(REPORT_TARGET_CD = 'MEDIA') = (REVIEW_MEDIA_ID IS NOT NULL)"),
  _ck3('PROCESSED', '결과가 대기 ⇔ `PROCESSED_AT` NULL. 처리 관리자는 처리 일시가 있을 때만. 기각이면 처리 의견 NOT NULL (PM-124 A)', "(REPORT_RESULT_CD = 'PENDING') = (PROCESSED_AT IS NULL) AND (PROCESSED_BY_ADMIN_USER_ID IS NULL OR PROCESSED_AT IS NOT NULL) AND (REPORT_RESULT_CD <> 'DISMISSED' OR PROCESS_COMMENT_CN IS NOT NULL)"),
  _ck3('FALSE_REPORT', '거짓 신고 Y는 기각일 때만 (PM-410 A)', "FALSE_REPORT_YN = 'N' OR REPORT_RESULT_CD = 'DISMISSED'"),
  _ck3('REPORTER_NOTIFIED', '신고자 통지 일시는 처리 일시 이후', "REPORTER_NOTIFIED_AT IS NULL OR (PROCESSED_AT IS NOT NULL AND REPORTER_NOTIFIED_AT >= PROCESSED_AT)")],
 [('UK', 'ONCE', 'REVIEW_ID, REPORTER_MEMBER_ID, REPORTED_EDIT_CNT, REPORT_TARGET_CD, (COALESCE(REVIEW_MEDIA_ID, 0))', '(함수 UK, PM-410 A)'), ('IX', 'REPORTER_MEMBER_ID', 'REPORTER_MEMBER_ID', '(FK, 탈퇴 정리)'), ('IX', 'REPORT_RESULT_CD_CREATED_AT', 'REPORT_RESULT_CD, CREATED_AT', '(관리자 대기열)'),
  ('IX', 'REVIEW_MODERATION_ID', 'REVIEW_MODERATION_ID', '(FK)'), ('IX', 'PROCESSED_BY_ADMIN_USER_ID', 'PROCESSED_BY_ADMIN_USER_ID', '(FK)')])

# =========================================================== 6. 도움돼요
_put3(H_, '리뷰 도움돼요', 'Review Helpful',
 '회원이 리뷰에 누른 도움돼요. 취소해도 행을 남겨 되풀이와 몰아 누르기를 찾는다 (PM-409 A). 의심되는 누름은 지우지 않고 수에서만 빼며, 관리자가 잘못 뺀 것을 되돌릴 수 있다. 리뷰의 수는 1분마다 모아서 반영한다.',
 f'PM-128 A, PM-139 A, PM-409 A ({_B3})', '복합 PK (`REVIEW_ID`, `MEMBER_ID`)', '물리 삭제. 회원 탈퇴 확정 때 그 회원의 행 (PM-139 A). 리뷰를 지울 때 먼저', '리뷰와 같이',
 [('식별', [_o('REVIEW_ID', H_), _o('MEMBER_ID', H_, desc='본인 리뷰는 누르지 못한다 (앱 검사).'), ref('REVIEW_GROUP_STYLE_ID', '리뷰 묶음 스타일 식별 번호', 'Review Group Style Identifier', null='N', desc='리뷰 행의 사본. 한 상품에 몰린 누름을 찾는다.')]),
  ('반응', [yn('HELPFUL_YN', '도움돼요 여부', 'Helpful Yes or No', 'Y', '취소하면 N.'), _ts3('FIRST_REACTED_AT', '처음 누른 일시', 'First Reacted At', '', 'N', NOW), _ts3('LAST_REACTED_AT', '마지막 변경 일시', 'Last Reacted At', '', 'N'), _int3('REACTION_CHANGE_CNT', '누름·취소 횟수', 'Reaction Change Count', 'CK (1 이상)', '되풀이하는 계정을 찾는다.', d='1'),
   _cd3('SALES_CHANNEL_CD', '반응 판매 채널 코드', 'Reaction Sales Channel Code', '판매 채널 그룹 `SALES_CHANNEL`을 함께 쓴다.', n=20)]),
  ('집계', [yn('COUNT_APPLIED_YN', '도움돼요 수 반영 여부', 'Count Applied Yes or No', 'N', '지금 리뷰의 수에 들어 있는지. 두 번 더하지 않는다.'), _ts3('COUNT_APPLIED_AT', '도움돼요 수 반영 일시', 'Count Applied At', '누르거나 취소하면 NULL로 비워 반영할 행을 고른다.')]),
  ('조작 방지', [_cd3('EXCLUSION_REASON_CD', '집계 제외 사유 코드', 'Exclusion Reason Code', '수에서 빼되 회원에게는 눌린 채로 보인다.', 'Y'), _ts3('EXCLUDED_AT', '집계 제외 일시', 'Excluded At', '사유와 함께 NULL / NOT NULL (CK).'), _adm3('EXCLUDED_BY_ADMIN_USER_ID', '집계 제외 관리자 식별 번호', 'Excluded By Administrator Identifier', '관리자 판단이면 필수 (CK).'),
   ref('EXCLUSION_BATCH_RUN_ID', '집계 제외 배치 실행 식별 번호', 'Exclusion Batch Run Identifier', desc='`SYS_BATCH_RUN` 값 참조. 잘못된 규칙으로 뺀 것을 한꺼번에 되돌린다.'),
   _ts3('EXCLUSION_RELEASED_AT', '집계 제외 해제 일시', 'Exclusion Released At', '잘못 뺀 누름을 되살린 시각. 제외 기록은 남겨 배치가 다시 빼지 않게 한다 (PM-409 A 조건). 제외 일시 이후 (CK).'),
   _adm3('EXCLUSION_RELEASED_BY_ADMIN_USER_ID', '집계 제외 해제 관리자 식별 번호', 'Exclusion Released By Administrator Identifier', '해제 일시와 함께 NULL / NOT NULL (CK).')])],
 [_ck3('EXCLUDED', '제외 사유와 제외 일시는 함께 NULL이거나 함께 NOT NULL (PM-409 A)', "(EXCLUSION_REASON_CD IS NULL) = (EXCLUDED_AT IS NULL)"),
  _ck3('EXCLUDED_BY', '사유가 관리자 판단 ⇔ `EXCLUDED_BY_ADMIN_USER_ID` NOT NULL (PM-409 A)', "(EXCLUSION_REASON_CD IS NOT NULL AND EXCLUSION_REASON_CD = 'ADMIN_DECISION') = (EXCLUDED_BY_ADMIN_USER_ID IS NOT NULL)"),
  _ck3('EXCLUSION_RELEASED', '해제 일시와 해제 관리자는 함께 NULL이거나 함께 NOT NULL. 해제 일시는 제외 일시가 있을 때만, 그 이후 (PM-409 A)', "(EXCLUSION_RELEASED_AT IS NULL) = (EXCLUSION_RELEASED_BY_ADMIN_USER_ID IS NULL) AND (EXCLUSION_RELEASED_AT IS NULL OR (EXCLUDED_AT IS NOT NULL AND EXCLUSION_RELEASED_AT >= EXCLUDED_AT))")],
 [('IX', 'MEMBER_ID', 'MEMBER_ID', '(FK, 탈퇴 정리)'), ('IX', 'COUNT_APPLIED_AT_LAST_REACTED_AT', 'COUNT_APPLIED_AT, LAST_REACTED_AT', '(반영할 행)'), ('IX', 'GROUP_STYLE_FIRST_REACTED_AT', 'REVIEW_GROUP_STYLE_ID, FIRST_REACTED_AT', '(몰린 누름 찾기)'), ('IX', 'EXCLUDED_BY_ADMIN_USER_ID', 'EXCLUDED_BY_ADMIN_USER_ID', '(FK)'), ('IX', 'EXCLUSION_RELEASED_BY', 'EXCLUSION_RELEASED_BY_ADMIN_USER_ID', '(FK)')])

# ----------- 리뷰 적립 (PM-408 A, 사용자 승인 2026-12-25 11:26). 확정표 docs/db/3차재설계/상품평적립_확정표_2026-12-25.md
W = 'PRM_REVIEW_REWARD'; _B4 = '사용자 승인 2026-12-25 11:26'
def _amt3(p, ko, en, ck, desc, d=''): return (p, ko, en, 'DECIMAL(15,0)', 'N', d, ck, desc)
_put3(W, '리뷰 적립 (리뷰 때문에 준 적립금과 회수)', 'Review Reward',
 '리뷰를 쓰거나 사진을 더하거나 베스트로 뽑혀 준 적립금 1건 = 1행. 금액의 기준은 적립금 원장 `PAY_POINT_LEDGER`이고, 이 표는 무엇 때문에 주었고 무엇 때문에 얼마를 거뒀는지를 잇는다 (PM-408 A). '
 '구매한 사람이라서 준 적립만 넣는다. 고객 보상, 오류 정정, 일반 관리자 지급은 넣지 않으므로 반품이 그 적립금을 거두지 않는다. 회원 → 리뷰 → 이 행 → 원장 순으로 잠근 뒤 거둔 합계를 다시 읽는다.',
 f'PM-408 A, PM-130 A, PM-136 A, PYC-210 A, PYC-211 A, PYC-229 A, PYC-230 A ({_B4})', '`REVIEW_REWARD_ID` (`AUTO_INCREMENT`, 1-1 B)',
 '주문 10년 삭제 때 리뷰보다 먼저 물리 삭제. 대신한 적립을 가리키는 칸을 비운 뒤 지운다 (PM-140 A). 원장은 먼저 지워질 수 있다.', '리뷰와 같음(주문 10년). 탈퇴 확정 때 `MEMBER_ID`만 NULL (PM-139 A)',
 [('식별', [('REVIEW_REWARD_ID', '리뷰 적립 고유 식별 번호', 'Review Reward Unique Identifier', ID, 'N', '', 'PK', ''),
   fk('REVIEW_ID', '리뷰 식별 번호', 'Review Identifier', R, 'N'),
   fk('MEMBER_ID', '적립 회원 식별 번호', 'Rewarded Member Identifier', 'MBR_MEMBER', 'Y', desc='준 때의 회원. 탈퇴 확정 때 NULL. 계정을 합쳐도 바꾸지 않고, 거둘 때는 병합 이력을 따라간 회원을 잠근다.'),
   _cd3('REWARD_TYPE_CD', '리뷰 적립 유형 코드', 'Review Reward Type Code', '금액을 정하는 법과 거두는 규칙이 다르다.'),
   ('LEDGER_KEY_VAL', '적립금 원장 중복 방지 키', 'Ledger Idempotency Key', 'VARCHAR(100)', 'N', '', 'UK, CK (테이블 수준)', '원장 `LEDGER_KEY_VAL`과 같은 값 (PYC-229 A). 작성·포토 `ACCRUAL:REVIEW:{리뷰 ID}:{순번}`, 사진 추가 `ACCRUAL:REVIEW:{리뷰 ID}:PHOTO_ADDED`, 베스트 `ADMIN:REVIEW_BEST:{리뷰 ID}:{순번}`. 키가 이미 있으면 다시 계산하지 않고 앞 결과를 돌려준다.')]),
  ('지급', [fk('DISCOUNT_POLICY_ID', '근거 할인 정책 식별 번호', 'Source Discount Policy Identifier', 'PRM_DISCOUNT_POLICY', 'Y', desc='이벤트 적립 정책. 베스트는 관리자 지급이라 NULL (CK).'),
   _amt3('REWARD_AMT', '적립 금액', 'Reward Amount', 'CK (1 이상)', '처음 준 금액. 원장의 적립 행 금액과 같고 뒤에 바꾸지 않는다.'),
   _cd3('REWARD_STATUS_CD', '리뷰 적립 상태 코드', 'Review Reward Status Code', '거둬야 하는데 다 거두지 못한 행은 "일부 회수"로 남아 찾을 수 있다.', d="'GRANTED'"),
   ref('POINT_LEDGER_ID', '적립 원장 식별 번호', 'Point Ledger Identifier', 'N', desc='`PAY_POINT_LEDGER`의 적립 행 값 참조. 원장이 5년 뒤 먼저 지워져 FK를 걸지 않는다. 매일 검증.'),
   _ts3('GRANTED_AT', '지급 일시', 'Granted At', '원장 적립 행을 넣은 트랜잭션의 시각.', 'N', NOW),
   _adm3('GRANTED_BY_ADMIN_USER_ID', '지급 관리자 식별 번호', 'Granted By Administrator Identifier', '베스트를 고른 관리자. 베스트 ⇔ NOT NULL (CK). 승인자는 원장에 있다 (PYC-230 A).')]),
  ('회수', [_cd3('REVOCATION_REASON_CD', '마지막 회수 사유 코드', 'Last Revocation Reason Code', '회수 대상이 생기면 필수 (CK).', 'Y'),
   _amt3('REVOCATION_TARGET_AMT', '회수 대상 금액 누계', 'Accumulated Revocation Target Amount', 'CK (테이블 수준)', '거둬야 하는 금액의 합. 처음 준 금액을 넘지 못한다 (CK).', '0'),
   _amt3('REVOKED_AMT', '회수한 금액 누계', 'Accumulated Revoked Amount', 'CK (테이블 수준)', '실제로 취소하거나 뺀 금액의 합. 잔액이 모자라면 대상보다 작다. 대상을 넘지 못한다 (CK).', '0'),
   ref('REVOCATION_POINT_LEDGER_ID', '마지막 회수 원장 식별 번호', 'Last Revocation Point Ledger Identifier', desc='값 참조. 회수한 금액이 있으면 필수 (CK). 앞선 회수 행은 원장의 원래 적립 번호로 찾는다.'),
   _ts3('REVOKED_AT', '마지막 회수 일시', 'Last Revoked At', '회수한 금액이 있으면 필수 (CK).'),
   ('REPLACED_REVIEW_REWARD_ID', '대신한 리뷰 적립 식별 번호', 'Replaced Review Reward Identifier', ID, 'Y', '', f'복합 FK → `{W}` (자기 참조)', '예정이던 포토 적립을 취소하고 일반 적립을 다시 줄 때 앞의 행 (PYC-211 A). 같은 리뷰의 행만 가리킨다.')]),
  ('원장 대조', [_cd3('LEDGER_VERIFICATION_STATUS_CD', '원장 대조 결과 코드', 'Ledger Verification Status Code', '틀린 것과 확인할 수 없는 것을 나눈다. 확인 작업이 실패한 것을 불일치로 적지 않는다.', d="'NOT_VERIFIED'"),
   _ts3('LEDGER_VERIFIED_AT', '원장 대조 일시', 'Ledger Verified At', '확인 전 ⇔ NULL (CK).'),
   _cd3('LEDGER_VERIFICATION_REASON_CD', '원장 대조 사유 코드', 'Ledger Verification Reason Code', '불일치나 확인 불가면 필수 (CK).', 'Y')])],
 [_ck3('LEDGER_KEY', '중복 방지 키는 그 리뷰의 번호로 만든다. 베스트는 관리자 지급 키, 사진 추가는 끝이 `PHOTO_ADDED` (PM-408 A, PYC-229 A)',
   "(CASE REWARD_TYPE_CD WHEN 'BEST_SELECTED' THEN LEDGER_KEY_VAL LIKE CONCAT('ADMIN:REVIEW|_BEST:', REVIEW_ID, ':%') ESCAPE '|' WHEN 'PHOTO_ADDED' THEN LEDGER_KEY_VAL = CONCAT('ACCRUAL:REVIEW:', REVIEW_ID, ':PHOTO_ADDED') "
   "ELSE LEDGER_KEY_VAL LIKE CONCAT('ACCRUAL:REVIEW:', REVIEW_ID, ':%') AND LEDGER_KEY_VAL <> CONCAT('ACCRUAL:REVIEW:', REVIEW_ID, ':PHOTO_ADDED') END) IS TRUE"),
  _ck3('BASIS', '베스트 ⇔ 지급 관리자 NOT NULL ⇔ 할인 정책 NULL (PM-130 A)', "(REWARD_TYPE_CD = 'BEST_SELECTED') = (GRANTED_BY_ADMIN_USER_ID IS NOT NULL) AND (REWARD_TYPE_CD = 'BEST_SELECTED') = (DISCOUNT_POLICY_ID IS NULL)"),
  _ck3('REVOKED_RANGE', '0 이상, 회수한 금액 ≤ 회수 대상 ≤ 처음 준 금액 (PM-408 A 조건)', "REVOKED_AMT >= 0 AND REVOKED_AMT <= REVOCATION_TARGET_AMT AND REVOCATION_TARGET_AMT <= REWARD_AMT"),
  _ck3('REVOCATION', '회수 대상이 있음 ⇔ 회수 사유 NOT NULL. 회수한 금액이 있음 ⇔ 회수 원장 번호 NOT NULL ⇔ 회수 일시 NOT NULL (지급 일시 이후)',
   "(REVOCATION_TARGET_AMT > 0) = (REVOCATION_REASON_CD IS NOT NULL) AND (REVOKED_AMT > 0) = (REVOCATION_POINT_LEDGER_ID IS NOT NULL) AND (REVOKED_AMT > 0) = (REVOKED_AT IS NOT NULL) AND (REVOKED_AT IS NULL OR REVOKED_AT >= GRANTED_AT)"),
  _ck3('STATUS', '지급 ⇔ 회수 대상 0. 회수 ⇔ 처음 준 금액을 모두 거둠. 일부 회수는 그 사이. 회수 대상 아님은 다 거두지 않은 채 원장이 지워진 끝 상태',
   "(CASE REWARD_STATUS_CD WHEN 'GRANTED' THEN REVOCATION_TARGET_AMT = 0 WHEN 'PARTIALLY_REVOKED' THEN REVOCATION_TARGET_AMT > 0 AND REVOKED_AMT < REWARD_AMT WHEN 'REVOKED' THEN REVOKED_AMT = REWARD_AMT ELSE REVOKED_AMT < REWARD_AMT END) IS TRUE"),
  _ck3('GRANT_CANCELED', '지급 취소로 거두는 것은 베스트뿐 (PM-408 A의 재선정 조건)', "COALESCE(REVOCATION_REASON_CD, '') <> 'GRANT_CANCELED' OR REWARD_TYPE_CD = 'BEST_SELECTED'"),
  _ck3('REPLACED', '대신한 적립이 있으면 일반 리뷰 작성 적립 (PYC-211 A)', "REPLACED_REVIEW_REWARD_ID IS NULL OR REWARD_TYPE_CD = 'REVIEW_WRITTEN'"),
  _ck3('LEDGER_VERIFICATION', '확인 전 ⇔ 대조 일시 NULL. 불일치 ⇔ 사유가 금액 다름·원장 없음, 확인 불가 ⇔ 사유가 보존 기간 지남·작업 실패, 나머지는 사유 NULL',
   "(LEDGER_VERIFICATION_STATUS_CD = 'NOT_VERIFIED') = (LEDGER_VERIFIED_AT IS NULL) AND (LEDGER_VERIFICATION_STATUS_CD = 'MISMATCHED') = (COALESCE(LEDGER_VERIFICATION_REASON_CD, '') IN ('AMOUNT_DIFFERENT', 'LEDGER_MISSING')) "
   "AND (LEDGER_VERIFICATION_STATUS_CD = 'UNVERIFIABLE') = (COALESCE(LEDGER_VERIFICATION_REASON_CD, '') IN ('RETENTION_EXPIRED', 'JOB_FAILED'))")],
 [('UK', 'LEDGER_KEY_VAL', 'LEDGER_KEY_VAL', '(두 번 주지 않음, PYC-229 A)'), ('UK', 'POINT_LEDGER_ID', 'POINT_LEDGER_ID', '(원장 적립 행 하나에 이 표의 행 하나)'),
  ('UK', 'ACTIVE_WRITE', "(CASE WHEN REWARD_TYPE_CD IN ('REVIEW_WRITTEN', 'PHOTO_REVIEW_WRITTEN') AND REWARD_STATUS_CD <> 'REVOKED' THEN REVIEW_ID END)", '(함수 UK, 살아 있는 작성 적립은 리뷰마다 하나)'),
  ('UK', 'PHOTO_ONCE', "(CASE WHEN REWARD_TYPE_CD IN ('PHOTO_REVIEW_WRITTEN', 'PHOTO_ADDED') THEN REVIEW_ID END)", '(함수 UK, 사진 몫은 거둔 뒤에도 리뷰마다 평생 한 번, PM-408 A)'),
  ('UK', 'REVIEW_ID_REWARD', 'REVIEW_ID, REVIEW_REWARD_ID', '(복합 FK의 부모, 리뷰별 조회)'), ('IX', 'REPLACED', 'REVIEW_ID, REPLACED_REVIEW_REWARD_ID', '(복합 FK)'),
  ('IX', 'REWARD_STATUS_CD_GRANTED_AT', 'REWARD_STATUS_CD, GRANTED_AT', '(다 거두지 못한 적립 찾기)'), ('IX', 'LEDGER_VERIFICATION', 'LEDGER_VERIFICATION_STATUS_CD, LEDGER_VERIFIED_AT', '(원장 대조)'),
  ('IX', 'MEMBER_ID', 'MEMBER_ID', '(FK, 탈퇴 정리)'), ('IX', 'DISCOUNT_POLICY_ID', 'DISCOUNT_POLICY_ID', '(FK)'), ('IX', 'GRANTED_BY_ADMIN_USER_ID', 'GRANTED_BY_ADMIN_USER_ID', '(FK)')])
_fk3(W, 'REPLACED', 'REVIEW_ID, REPLACED_REVIEW_REWARD_ID', W, 'REVIEW_ID, REVIEW_REWARD_ID', '(자기 참조, 같은 리뷰만)')

_ORD3 = [R, S, M_, D, P, H_, W]; T.sort(key=lambda t: _ORD3.index(t['t']))
TABLE_GROUPS = [('리뷰', [R, S, D]), ('노출 제한·신고·반응', [M_, P, H_]), ('적립', [W])]
PHASE = {t['t']: '3차' for t in T}

# =========================================================== 공통코드
# 숨김 사유: PM-427 A로 DELIVERY_REVERTED를 더한다. 노출 제한, 미디어, 신고 사유가 같은 목록을 쓴다
_at = next(i for i, v in enumerate(_HIDDEN) if v[0] == 'OTHER')
_HIDDEN[:] = [v[:4] + (i,) for i, v in enumerate(_HIDDEN[:_at] + [('DELIVERY_REVERTED', '배송 완료 취소', 'Delivery Reverted', '배송 완료 처리를 되돌리면 자동 숨김 (PM-427 A), 이의제기 불가. 다시 배송 완료되어도 신고·삭제·권리침해 사유가 남아 있으면 다시 보이지 않는다', 0)] + _HIDDEN[_at:], 1)]
CODES['HIDDEN_REASON_CD'] = CODES['REPORT_REASON_CD'] = _HIDDEN
CODES['REVIEW_STATUS_CD'] = CODES['REVIEW_STATUS_CD'] + [('PURGING', '파기 중', 'Purging', '10년 삭제가 지우는 중. 고객에게 보이지 않고 되돌리지 못한다 (PM-140 A)', 5)]
del CODES['POINT_TRIGGER_CD']   # 리뷰 적립은 PRM_REVIEW_REWARD.REWARD_TYPE_CD로 바뀌었다 (PM-408 A). 번호는 빈 자리로 둔다 (cmm.py)
CODES['MEDIA_DISPLAY_STATUS_CD'] = CODES['MEDIA_DISPLAY_STATUS_CD'] + [('REMOVED_BY_WRITER', '작성자가 뺌', 'Removed by Writer', '바로 접근을 막고 파일을 지운다. 지우기에 실패하면 배치가 다시 지운다 (PM-425 A)', 3)]
CODES.update({
 'WEARER_TYPE_CD': vals(('WRITER', '작성자', 'Writer', '기본'), ('OTHER_PERSON', '다른 사람', 'Other Person', '선물 받은 사람 등')),
 'BODY_INFORMATION_PURGE_REASON_CD': vals(('CONSENT_REVOKED', '동의 철회', 'Consent Revoked', ''), ('MEMBER_WITHDRAWN', '탈퇴', 'Member Withdrawn', ''), ('DELETED_BY_WRITER', '작성자 삭제', 'Deleted by Writer', '')),
 'MODERATION_TRIGGER_CD': vals(('REPORT_ACCUMULATED', '신고 누적', 'Report Accumulated', '서로 다른 회원 5명 (PM-422 A)'), ('AUTO_CHECK', '자동 검사', 'Automatic Check', '개인정보 모양 등 (PM-116 A)'), ('ADMIN', '관리자', 'Administrator', '숨긴 관리자 필수'),
   ('RIGHTS_REQUEST', '권리침해 요청', 'Rights Request', '숨긴 관리자 필수 (PM-416 A)'), ('ORDER_RETURNED', '반품 완료', 'Order Returned', 'PM-103 A'), ('SANCTIONED', '작성 제한 제재', 'Sanctioned', '회원 12-2'), ('DELIVERY_REVERTED', '배송 완료 취소', 'Delivery Reverted', 'PM-427 A')),
 'MODERATION_STATUS_CD': vals(('ACTIVE', '진행 중', 'Active', '기본'), ('REPUBLISHED', '재게시', 'Republished', '이의가 있으면 결과 필수'), ('DELETION_CONFIRMED', '삭제 확정', 'Deletion Confirmed', '이의가 있으면 결과 필수'),
   ('CLOSED_BY_WRITER_DELETION', '작성자 삭제로 종료', 'Closed by Writer Deletion', ''), ('SUPERSEDED', '다른 제한으로 대체', 'Superseded', '이의가 처리 전이면 반품·권리침해·제재·배송 완료 취소로만 (앱 검사)')),
 'SCAN_STATUS_CD': vals(('PENDING', '대기', 'Pending', '기본. 고객에게 보이지 않음'), ('PASSED', '통과', 'Passed', ''), ('BLOCKED', '차단', 'Blocked', '파일을 지운다')),
 'REPORT_TARGET_CD': vals(('BODY', '글', 'Body', '기본'), ('MEDIA', '사진', 'Media', '그 사진만 숨긴다 (PM-422 A)'), ('SELLER_REPLY', '판매자 답글', 'Seller Reply', '고객의 리뷰를 숨기지 않는다 (PM-424 A)')),
 'SALES_CHANNEL_CD': vals(('PC', 'PC', 'PC', ''), ('MOBILE_WEB', '모바일 웹', 'Mobile Web', ''), ('APP', '앱', 'App', '')),
 'EXCLUSION_REASON_CD': vals(('CONCENTRATED', '짧은 시간 집중', 'Concentrated', '배치가 뺌'), ('EXCESSIVE_REACTION', '지나친 누름', 'Excessive Reaction', '배치가 뺌'), ('SANCTIONED_MEMBER', '제재 회원', 'Sanctioned Member', '배치가 뺌'), ('ADMIN_DECISION', '관리자 판단', 'Administrator Decision', '제외 관리자 필수'))})
CODES.update({   # PM-408 A
 'REWARD_TYPE_CD': vals(('REVIEW_WRITTEN', '리뷰 작성', 'Review Written', '일반 리뷰 적립'), ('PHOTO_REVIEW_WRITTEN', '포토 리뷰 작성', 'Photo Review Written', '처음부터 사진이 있는 리뷰'), ('PHOTO_ADDED', '사진 추가 차액', 'Photo Added', '글만 쓴 리뷰에 사진을 더해 준 차액. 리뷰마다 한 번'),
   ('BEST_SELECTED', '베스트 선정', 'Best Selected', '관리자 지급 (PM-130 A)')),
 'REWARD_STATUS_CD': vals(('GRANTED', '지급', 'Granted', '기본. 거둘 것이 없음'), ('PARTIALLY_REVOKED', '일부 회수', 'Partially Revoked', '거둘 것이 생겼고 처음 준 금액을 다 거두지는 않음. 대상보다 덜 거뒀으면 못 거둔 금액이 있음'), ('REVOKED', '회수', 'Revoked', '처음 준 금액을 모두 거둠'),
   ('NOT_REVOCABLE', '회수 대상 아님', 'Not Revocable', '원장이 보존 기간 뒤 지워져 더 거두지 않는 끝 상태')),
 'REVOCATION_REASON_CD': vals(('ORDER_RETURNED', '반품', 'Order Returned', '남은 상품이 없는 반품 (PM-136 A)'), ('MODERATION_CONFIRMED', '숨김 확정', 'Moderation Confirmed', '관리자 삭제로 끝난 숨김. 신고로 잠시 숨긴 동안은 거두지 않는다'), ('DELETED_BY_WRITER', '작성자 삭제', 'Deleted by Writer', ''),
   ('PHOTO_REMOVED', '사진 삭제', 'Photo Removed', '사진 몫만 거둔다 (PYC-211 A)'), ('GRANT_CANCELED', '지급 취소', 'Grant Canceled', '잘못 고른 베스트. 다시 고르면 거둔 만큼만 준다')),
 'LEDGER_VERIFICATION_STATUS_CD': vals(('NOT_VERIFIED', '확인 전', 'Not Verified', '기본'), ('MATCHED', '일치', 'Matched', '비교해 보니 같음'), ('MISMATCHED', '불일치', 'Mismatched', '비교해 보니 다름. 담당자가 고친다'), ('UNVERIFIABLE', '확인 불가', 'Unverifiable', '비교할 것이 없거나 확인 작업이 실패. 맞다고 판정하지 않는다')),
 'LEDGER_VERIFICATION_REASON_CD': vals(('AMOUNT_DIFFERENT', '금액 다름', 'Amount Different', '불일치'), ('LEDGER_MISSING', '원장 없음', 'Ledger Missing', '보존 기간 안인데 원장 행이 없음. 불일치'), ('RETENTION_EXPIRED', '보존 기간 지남', 'Retention Expired', '확인 불가'), ('JOB_FAILED', '확인 작업 실패', 'Job Failed', '확인 불가. 다시 돌리면 풀릴 수 있음'))})
# 정책값 확정 (PM-414 A, PM-415 A 조건부, 2026-12-25 07:35, PM-428 A, PM-434 A~PM-436 A 07:44). 영상은 범위 밖이라 0
_P3 = {'REVIEW_WRITE_PERIOD': ('90', 'PM-102 A, PM-127 A, PM-414 A', '배송 완료 + 이 일수 안에서 작성·수정. 삭제, 신고, 이의제기는 기간이 지나도 된다'),
 'REVIEW_MIN_BODY_LENGTH': ('10', 'PM-115 A, PM-415 A', '본문 글자 수 하한 (앱 검사)'), 'REVIEW_MEDIA_MAX_CNT': ('5', 'PM-117 A, PM-415 A', '리뷰 하나의 사진 수'),
 'REVIEW_VIDEO_MAX_CNT': ('0', 'PM-117 A, PM-415 A', '영상은 이번 범위에서 받지 않아 0이다'),
 'REVIEW_REPORT_HIDE_CNT': ('5', 'PM-125 A, PM-415 A, PM-422 A', '지금 판의 유효한 글 신고를 한 서로 다른 회원 수가 이 값 이상이면 자동 숨김 (PM-428 A, PM-429 C)'), 'REVIEW_AGGREGATE_INTERVAL': ('10', 'PM-131 A, PM-415 A', '상품 판매 상세 리뷰 캐시 DB 배치 주기'),
 'REVIEW_DELETED_CONTENT_RETENTION': ('30', 'PM-123 A, PM-415 A', '작성자가 지운 리뷰의 글을 비우기까지. 사진은 바로 파기하므로 해당하지 않는다 (415-사진 A)'),
 'REVIEW_TEMP_MEASURE_PERIOD': ('30', 'PM-143 A, PM-415 A', '숨김 시각부터 임시조치 종료까지. 정보통신망법 44조의2 4항 상한 30일 이하 (리뷰 노출 제한 CK)'), 'REVIEW_TEMP_MEASURE_ALERT_DAYS': ('3', 'PM-144 A, PM-415 A', '임시조치 만료 이 일수 전부터 매일 승인 권한자 모두에게 알림 (PM-432 보류의 경보 부분)'),
 'REVIEW_HIDDEN_MEDIA_RETENTION': ('90', 'PM-436 A', '신고 누적이나 관리자가 숨긴 사진의 파일을 지우기까지, 숨긴 때부터. 이의신청 기간보다 짧으면 안 된다 (서버 검사). 권리침해는 지우기로 판단하면 바로 지운다')}
assert set(_P3) == {r[0] for r in POLICY}
POLICY = [r[:3] + (_P3[r[0]][0],) + ((('DAY',) if r[0] == 'REVIEW_HIDDEN_MEDIA_RETENTION' else r[4:5])) + _P3[r[0]][1:] for r in POLICY] + [('REVIEW_MEDIA_MAX_SIZE', '리뷰 사진 최대 크기', 'Review Media Maximum Size', '10', 'MEGABYTE', 'PM-415 A', '사진 한 장의 크기 상한'),
 ('REVIEW_TEMP_MEASURE_FIRST_ALERT_DAYS', '임시조치 첫 만료 알림 일수', 'Review Temporary Measure First Alert Days', '7', 'DAY', 'PM-432 보류', '만료 이 일수 전에 심사할 수 있는 관리자에게 다시 알리고 첫 화면에 보인다'),
 ('REVIEW_TEMP_MEASURE_ESCALATION_DAYS', '임시조치 최고 관리자 이관 일수', 'Review Temporary Measure Escalation Days', '1', 'DAY', 'PM-432 보류', '만료 이 일수 전에 최고 관리자 모두에게 이관한다. 기한이 지나도 저절로 공개하거나 지우지 않고, 판단할 때까지 매일 알린다'),
 ('REVIEW_OBJECTION_PERIOD', '리뷰 이의신청 기간', 'Review Objection Period', '90', 'DAY', 'PM-436 A', '숨긴 때부터 이 일수 안에 이의를 낼 수 있다. 화면에 마지막 날을 보인다. 법률 검토 항목'),
 ('REVIEW_REJECTED_MEDIA_RETENTION', '이의 기각 리뷰 미디어 보관 기간', 'Rejected Review Media Retention', '30', 'DAY', 'PM-436 A', '이의를 기각한 때부터 숨긴 사진의 파일을 지우기까지'),
 ('REVIEW_ADMIN_DELETED_MEDIA_RETENTION', '관리자 삭제 리뷰 미디어 보관 기간', 'Administrator Deleted Review Media Retention', '30', 'DAY', 'PM-436 A', '관리자가 삭제를 확정한 때부터 사진의 파일을 지우기까지. 권리침해로 지우는 사진은 바로 지운다'),
 ('REVIEW_REMOVED_MEDIA_HOLD_PERIOD', '뺀 사진 예외 보존 최대 기간', 'Removed Review Media Hold Period', '30', 'DAY', 'PM-434 A', '작성자가 뺀 사진은 바로 지운다. 권리침해로 가려 두었거나 처리 전 신고·이의가 있는 사진만 처리가 끝날 때까지, 늦어도 뺀 날부터 이 일수까지 둔다'),
 ('REVIEW_FALSE_REPORT_LIMIT', '허위 신고 제외 기준 횟수', 'Review False Report Limit', '3', 'COUNT', 'PM-428 A', '집계 기간 안에 허위로 확정된 신고가 이 횟수 이상인 회원의 신고는 자동 숨김에 세지 않는다. 단순 기각은 세지 않고, 신고는 계속 받아 담당자에게 보인다'),
 ('REVIEW_FALSE_REPORT_PERIOD', '허위 신고 집계 기간', 'Review False Report Period', '12', 'MONTH', 'PM-428 A', '허위로 확정된 신고를 세는 최근 기간 (1년)'),
 ('REVIEW_HELPFUL_GUARD_YN', '도움돼요 조작 방지 사용 여부', 'Review Helpful Guard Flag', 'N', '', 'PM-435 A', '도움돼요 조작 규칙으로 누름을 집계에서 뺄지. 독립 검증 전까지 N'),
 ('REVIEW_HELPFUL_BURST_MEMBER_CNT', '도움돼요 몰림 기준 회원 수', 'Helpful Burst Member Count', '30', 'COUNT', 'PM-435 A', '한 리뷰에 몰림 시간 안에 누른 회원이 이 수 이상이고 새 회원 비율을 넘으면 새 회원의 누름을 뺀다'),
 ('REVIEW_HELPFUL_BURST_MINUTES', '도움돼요 몰림 시간', 'Helpful Burst Minutes', '60', 'MINUTE', 'PM-435 A', '몰림을 보는 시간'),
 ('REVIEW_HELPFUL_NEW_MEMBER_DAYS', '도움돼요 새 회원 기준 기간', 'Helpful New Member Days', '7', 'DAY', 'PM-435 A', '가입한 뒤 이 일수 안의 회원을 새 회원으로 본다'),
 ('REVIEW_HELPFUL_NEW_MEMBER_RATE', '도움돼요 새 회원 비율 한도', 'Helpful New Member Rate', '50', 'PERCENT', 'PM-435 A', '몰린 회원 중 새 회원의 비율이 이 값을 넘으면 해당한다'),
 ('REVIEW_HELPFUL_DAILY_LIMIT', '회원별 하루 도움돼요 한도', 'Daily Helpful Limit Per Member', '100', 'COUNT', 'PM-435 A', '한 회원이 하루에 이 수를 넘겨 누른 것을 뺀다'),
 ('REVIEW_HELPFUL_TOGGLE_LIMIT', '도움돼요 되풀이 한도', 'Helpful Toggle Limit', '10', 'COUNT', 'PM-435 A', '한 리뷰에 누름과 취소를 이 횟수를 넘겨 되풀이하면 그 누름을 뺀다')]
CONFIRM = [('이의신청 기간과 탈퇴 사진 즉시 파기', '90일과 바로 파기가 개인정보 보호법 21조, 정보통신망법 44조의2에 맞는지 [확인 필요: 법무] (PM-436 A 조건).', '`PRM_REVIEW_MEDIA`'),
 ('임시조치 기한 경과', '30일 안에 판단하지 못한 임시조치를 어떻게 닫을지. 법률 검토 뒤 다시 묻는다. 그때까지 저절로 공개하거나 지우지 않고 최고 관리자에게 매일 알린다 (PM-432 보류)', '`PRM_REVIEW_MODERATION`'), ('공식 증거 보존 요구', '수사기관이나 법원이 문서로 보존을 요구한 사진. 만들지 않았고 따로 검토한다 (PM-434 A 조건)', '`PRM_REVIEW_MEDIA`'),
 ('조작 판정 기준', '집계에서 빼는 숫자 기준 (PM-435).', '`PRM_REVIEW_HELPFUL`'), ('리뷰 적립의 사진 처리 기한', '검사를 기다리는 사진을 바꿔 끼워 회수를 미루지 못하게 하는 처리 기한의 값 (PM-202 A의 조건). 회사 잘못의 반품은 거두지 않고(PM-201 A), 원장 확인은 지우기 90일 전부터다(PM-203 A).', '`PRM_REVIEW_REWARD`'),
 ('세부 평가 항목 값', '`REVIEW_DETAIL_RATING_ITEM` 값 4개는 [제안] 예시다 (PM-114 A).', '`REVIEW_DETAIL_RATING_ITEM`')]
exec(compile(open(os.path.join(os.path.dirname(os.path.abspath(__file__)), 'phase3c.py'), encoding='utf-8').read(), 'phase3c.py', 'exec'))
