# 상품 3차에서 여는 테이블의 확정 설계. data.py 끝에서 실행한다 (9번)
# 1. 사진 외부 게시 건 (PC-405 A 11:57, IM-1420 A와 조건 7 13:03) 2. 연관 상품 (PC-403 A 11:57). 뺀 칸과 까닭은 docs/db/3차재설계/상품연결_확정표_2026-12-25.md
# CHECK·인덱스 문장과 SQL을 한 자리에 적는다. `python3 tools/pdfgen/util/p2_sql.py prd`가 SQL을 ddl/next/sql_prd.py로 옮긴다.
_BY3 = {t['t']: t for t in T}; P2_SQL = {}
_OLD3 = {tn: {c[0]: c for g in _BY3[tn]['cols'] for c in g[1]} for tn in ('PRD_STYLE_MEDIA_USAGE', 'PRD_STYLE_RELATION')}
_F3 = ('p', 'ko', 'en', 'typ', 'null', 'dflt', 'cons', 'desc')
def _o3(tn, name, **kw):
    k = dict(zip(_F3, _OLD3[tn][name])); assert set(kw) <= set(k), kw; k.update(kw); return tuple(k[x] for x in _F3)
def _ts3(p, ko, en, desc='', null='Y'): return (p, ko, en, TS, null, '', '', desc)
def _vc3(p, ko, en, n, desc='', null='Y'): return (p, ko, en, f'VARCHAR({n})', null, '', '', desc)
def _ver3(): return ('ROW_VER', '행 버전', 'Row Version', 'INT', 'N', '0', 'CK (0 이상)', '관리자 화면 저장 때 `WHERE ROW_VER = ?`로 동시 수정을 막는다.')
def _put3(tn, desc, basis, pk, delete, keep, cols, check, idx, fks):
    t = _BY3[tn]; t.update(desc=desc, basis=basis, pk=pk, delete=delete, keep=keep, cols=cols); t['check'], t['idx'] = [], []
    for n, s, e in check: t['check'].append(s); P2_SQL[tn, 'ck', s] = [('CK', f'CK_{tn}_{n}', e)]
    for kind, n, cs, s in idx:
        full = f'{kind}_{tn}_{n}'; line = f'{kind} `{full}` ({cs if "(" in cs else ", ".join("`" + x + "`" for x in cs.split(", "))}) {s}'.rstrip(); t['idx'].append(line); P2_SQL[tn, 'ix', line] = [(kind, full, cs)]
    for n, cs, parent, pcs, s in fks:
        line = f'FK `FK_{tn}_{n}` ({", ".join("`" + x + "`" for x in cs.split(", "))}) → `{parent}` ({", ".join("`" + x + "`" for x in pcs.split(", "))}) {s}'; t['idx'].append(line); P2_SQL[tn, 'ix', line] = [('FK', f'FK_{tn}_{n}', cs, parent, pcs)]
# 앞서 옮긴 것: 찜 관심 사이즈의 복합 FK 대상 (PC-347 A, 회원 C-402 A, V99)
P2_SQL['PRD_SKU', 'ix', next(x for x in _BY3['PRD_SKU']['idx'] if '`UK_PRD_SKU_SKU_ID_STYLE_COLOR_ID`' in x)] = [('UK', 'UK_PRD_SKU_SKU_ID_STYLE_COLOR_ID', 'SKU_ID, STYLE_COLOR_ID')]

U_, L_ = 'PRD_STYLE_MEDIA_USAGE', 'PRD_STYLE_RELATION'
# =========================================================== 1. 사진 외부 게시 건
_put3(U_, '사진이나 영상을 쇼핑몰 밖(광고, SNS, 보도)에 쓴 기록과 그 매체에서 쓸 수 있는 권리. 매체 하나에 1행 (PC-405 A, PC-176 A). 올리기 전에 예정 행을 만들며 그 매체의 이용 범위와 계약 기간을 적고, 계약이 끝나면 새로 올리지 못한다. 사람이 적는 기록이고, 실제 SNS와 광고 계정에는 연결하지 않는다. '
 '상품 사진과 고객이 상품평에 올린 사진이 이 표를 함께 쓴다. 게시 문구와 파일은 표시·광고 기록이라 내린 뒤 6개월 둔다 (전자상거래법 시행령 6조 1항 1호, PC-179 A).',
 'PC-176 A, PC-178 A, PC-179 A, PC-323 A, 리뷰 PM-147 A, PC-405 A (사용자 승인 2026-12-25 11:57), IM-1420 A와 조건 7 (13:03)', '대리 PK `AUTO_INCREMENT`',
 '행 단위 삭제: 매일 배치가 실제 내림 후 6개월이 지난 행을 나눠서 DELETE한다. 게시하지 않고 취소한 행은 1년 뒤 (PC-179 A)', '실제 내림 후 6개월 (전자상거래법 시행령 6조 1항 1호)',
 [('식별', [_o3(U_, 'STYLE_MEDIA_USAGE_ID'), fk('STYLE_MEDIA_ID', '스타일 미디어 식별 번호', 'Style Media Identifier', 'PRD_STYLE_MEDIA', null='Y', desc='게시한 상품 사진. 파일을 바꾸면 새 미디어 행이라(PC-171 A) 그때 게시한 파일이 정확히 남는다. 상품평 사진이면 NULL.'),
    ('REVIEW_MEDIA_ID', '리뷰 미디어 식별 번호', 'Review Media Identifier', ID, 'Y', '', '', '고객이 올린 사진 `PRM_REVIEW_MEDIA`의 번호 (값 참조). 사진은 고객이 지우거나 탈퇴하면 바로 없어지지만 게시 기록은 6개월 남아야 해서 FK가 없다. 마케팅 활용 동의가 Y일 때만 만들 수 있고, 동의를 거두면 같은 트랜잭션에서 계약 종료를 그 시각으로 당긴다 (리뷰 PM-147 A).')]),
  ('게시처', [_o3(U_, 'USAGE_PURPOSE_CD'), _o3(U_, 'USAGE_CHANNEL_CD'), _o3(U_, 'PLACEMENT_CD'), _o3(U_, 'CAMPAIGN_ID')]),
  ('이용 권리', [_vc3('RIGHTS_SCOPE_DESC', '이용 범위', 'Rights Scope Description', 167, '이 매체에서 계약이 허락한 범위. 예: 모델 A, 인스타그램 피드와 스토리, 국내, 유료 광고 안 됨. 사람 이름 대신 계약 번호를 적는다.', 'N'),
    _ts3('RIGHTS_START_AT', '이용 권리 시작 일시', 'Rights Start At', '계약이 시작하는 때.', 'N'), _ts3('RIGHTS_END_AT', '이용 권리 종료 일시', 'Rights End At', '계약이 끝나는 때. 회사가 모두 가진 사진이면 NULL. 계약을 늘리면 고치고 알림 일시를 비운다. 지나면 게시하지 못한다 (CK).'),
    _ts3('RIGHTS_EXPIRY_NOTIFIED_AT', '권리 종료 사전 알림 일시', 'Rights Expiry Notified At', '끝나기 전 정책값(30일) 안에 들면 담당 관리자에게 알리고 적는다. 같은 계약을 두 번 알리지 않는다.')]),
  ('상태·일정', [_o3(U_, 'USAGE_STATUS_CD'), _o3(U_, 'PLANNED_START_AT', desc='이용 권리 기간 안이어야 한다 (CK).'), _o3(U_, 'PLANNED_END_AT', desc='NULL이면 정하지 않음. 권리가 끝나는 때까지로 본다.'), _o3(U_, 'POSTED_AT', desc='실제로 올린 때. 이용 권리 기간 안이어야 한다 (CK).'), _o3(U_, 'TAKEDOWN_REQUESTED_AT'), _o3(U_, 'TAKEDOWN_REASON_CD')]),
  ('내림 확인', [_o3(U_, 'TAKEN_DOWN_AT'), fk('TAKEN_DOWN_CONFIRMED_BY_ADMIN_USER_ID', '내림 확인 관리자 식별 번호', 'Taken Down Confirmed By Administrator Identifier', 'SYS_ADMIN_USER', null='Y', desc='밖에서 실제로 사라진 것을 확인한 관리자.'),
    _vc3('TAKEN_DOWN_EVIDENCE_CN', '내림 확인 근거', 'Taken Down Evidence Content', 167, '무엇을 보고 확인했는지. 예: 게시물 주소를 열어 삭제됨을 봄.')]),
  ('외부 게시물', [_o3(U_, 'EXTERNAL_POST_IDENTIFIER', p='EXTERNAL_POST_IDENTIFIER_VAL', cons=''), _o3(U_, 'EXTERNAL_POST_URL'), _vc3('LANDING_URL', '광고 연결 주소', 'Landing URL', 500, '눌렀을 때 가는 우리 쪽 주소. 끝난 기획전으로 보내지 않는지, 캠페인 표시가 맞는지 본다. https로 시작 (CK).'), _o3(U_, 'POST_CAPTION_CN')]),
  ('관리', [_o3(U_, 'REGISTERED_BY_ADMIN_USER_ID'), _ver3()])],
 [('SOURCE', '상품 사진과 리뷰 사진 중 정확히 하나', '(STYLE_MEDIA_ID IS NOT NULL) + (REVIEW_MEDIA_ID IS NOT NULL) = 1'),
  ('RIGHTS_PERIOD', '권리 시작 < 종료. 예정 시작은 권리 기간 안 (IM-1420 A 조건 7)', '(RIGHTS_END_AT IS NULL OR RIGHTS_START_AT < RIGHTS_END_AT) AND PLANNED_START_AT >= RIGHTS_START_AT'),
  ('POSTED_IN_RIGHTS', '올린 때는 권리 시작 이후. 권리 종료 뒤의 게시는 서버가 막는다: 올린 뒤에 동의를 거두면 종료를 당겨야 해서 DB는 두 값을 견주지 않는다', 'POSTED_AT IS NULL OR POSTED_AT >= RIGHTS_START_AT'),
  ('POSTED', '게시 중·내림 요청·종료면 `POSTED_AT` NOT NULL, 예정·취소면 NULL (PC-178 A)', "(USAGE_STATUS_CD IN ('POSTED', 'TAKEDOWN_REQUESTED', 'ENDED')) = (POSTED_AT IS NOT NULL)"),
  ('TAKEDOWN', '내림 요청이면 요청 일시 필수. 요청이나 실제 내림이 있으면 사유 필수 (PC-178 A)', "(USAGE_STATUS_CD <> 'TAKEDOWN_REQUESTED' OR TAKEDOWN_REQUESTED_AT IS NOT NULL) AND ((TAKEDOWN_REQUESTED_AT IS NULL AND TAKEN_DOWN_AT IS NULL) OR TAKEDOWN_REASON_CD IS NOT NULL)"),
  ('ENDED', '종료 ⇔ 실제 내림 일시, 확인 관리자, 근거가 모두 있음. 내림은 게시 이후', "(USAGE_STATUS_CD = 'ENDED') = (TAKEN_DOWN_AT IS NOT NULL) AND (TAKEN_DOWN_AT IS NULL) = (TAKEN_DOWN_CONFIRMED_BY_ADMIN_USER_ID IS NULL) AND (TAKEN_DOWN_AT IS NULL) = (TAKEN_DOWN_EVIDENCE_CN IS NULL) AND (TAKEN_DOWN_AT IS NULL OR (POSTED_AT IS NOT NULL AND TAKEN_DOWN_AT >= POSTED_AT))"),
  ('PLANNED_PERIOD', '`PLANNED_END_AT IS NULL OR PLANNED_START_AT < PLANNED_END_AT`', 'PLANNED_END_AT IS NULL OR PLANNED_START_AT < PLANNED_END_AT'),
  ('URL', '게시물 주소와 연결 주소는 `https://`로 시작', "(EXTERNAL_POST_URL IS NULL OR EXTERNAL_POST_URL LIKE 'https://%') AND (LANDING_URL IS NULL OR LANDING_URL LIKE 'https://%')")],
 [('UK', 'CHANNEL_POST', 'USAGE_CHANNEL_CD, EXTERNAL_POST_IDENTIFIER_VAL', '(같은 게시물을 두 번 적지 않음. 예정 행은 NULL)'), ('IX', 'STYLE_MEDIA_ID', 'STYLE_MEDIA_ID', '(FK)'), ('IX', 'REVIEW_MEDIA_ID', 'REVIEW_MEDIA_ID', '(동의를 거둔 사진의 게시 찾기)'),
  ('IX', 'STATUS_RIGHTS_END', 'USAGE_STATUS_CD, RIGHTS_END_AT', '(권리 종료 감시)'), ('IX', 'STATUS_PLANNED_END', 'USAGE_STATUS_CD, PLANNED_END_AT', '(예정 종료 감시)'), ('IX', 'TAKEN_DOWN_AT', 'TAKEN_DOWN_AT', '(보존 기한 삭제)'), ('IX', 'CAMPAIGN_ID', 'CAMPAIGN_ID', '(FK)'),
  ('IX', 'REGISTERED_BY_ADMIN_USER_ID', 'REGISTERED_BY_ADMIN_USER_ID', '(FK)'), ('IX', 'TAKEN_DOWN_CONFIRMED_BY', 'TAKEN_DOWN_CONFIRMED_BY_ADMIN_USER_ID', '(FK)')], [])
CODES['USAGE_STATUS_CD'] = [('CANCELED',) + tuple(v[1:2]) + ('Canceled',) + tuple(v[3:]) if v[0] == 'CANCELLED' else v for v in CODES['USAGE_STATUS_CD']]

# =========================================================== 2. 연관 상품 (19칸. 예외 승인 질문 PC-406)
_put3(L_, '상품 상세에서 함께 보일 상품을 담당자가 컬러마다 고른 것 (PC-403 A, 상품 결정 14 B, 23 C). 고른 것이 없으면 화면이 지금처럼 같은 분류의 신상품을 보인다. 저절로 고른 결과는 저장하지 않으므로 담당자의 선택을 덮을 일이 없다. 판매 중지나 품절은 읽을 때 다시 확인한다. 예: 블랙 코트에 아이보리 니트.',
 '상품 결정 14 B·23 C, PC-403 A (사용자 승인 2026-12-25 11:57)', '대리 PK `AUTO_INCREMENT` (컬러가 비어 있을 수 있어 복합 PK를 쓰지 않는다)', '물리 삭제 (단순 연결). 스타일을 지울 때 먼저', '-',
 [('식별', [('STYLE_RELATION_ID', '스타일 연관 고유 식별 번호', 'Style Relation Unique Identifier', ID, 'N', '', 'PK', ''), fk('STYLE_ID', '기준 스타일 식별 번호', 'Base Style Identifier', 'PRD_STYLE', desc='이 상품의 상세에 보인다.'),
    ('STYLE_COLOR_ID', '기준 스타일 컬러 식별 번호', 'Base Style Color Identifier', ID, 'Y', '', '복합 FK', 'NULL이면 모든 컬러에서 보인다.'), fk('RELATED_STYLE_ID', '연관 스타일 식별 번호', 'Related Style Identifier', 'PRD_STYLE', desc='보일 상품.'),
    ('RELATED_STYLE_COLOR_ID', '연관 스타일 컬러 식별 번호', 'Related Style Color Identifier', ID, 'Y', '', '복합 FK', '보일 컬러. 카드의 사진과 링크에 쓴다. NULL이면 대표 컬러.'), _o3(L_, 'RELATION_TYPE_CD', cons='CK (값 목록)', desc='코디, 셋업 짝, 품절 때 대체, 후속 상품. 후속이 돌고 도는 것(A → B → A)은 저장할 때 앱이 막고 매일 검증한다.')]),
  ('표시', [_vc3('RELATION_TITLE_NM', '연관 문구', 'Relation Title Name', 50, '고객에게 보일 말. 예: 함께 입으면 좋은 니트. NULL이면 유형의 기본 말.'), _o3(L_, 'SORT_SN'), _ts3('DISPLAY_START_AT', '노출 시작 일시', 'Display Start At', 'NULL이면 바로.'), _ts3('DISPLAY_END_AT', '노출 종료 일시', 'Display End At', '시즌이 끝나면 저절로 보이지 않는다.'), use_yn('연관 상품')]),
  ('관리', [fk('REGISTERED_BY_ADMIN_USER_ID', '등록 관리자 식별 번호', 'Registered By Administrator Identifier', 'SYS_ADMIN_USER', desc='고른 담당자.'), _ver3()])],
 [('NOT_SELF', '`STYLE_ID <> RELATED_STYLE_ID`', 'STYLE_ID <> RELATED_STYLE_ID'), ('DISPLAY_PERIOD', '`DISPLAY_END_AT IS NULL OR DISPLAY_START_AT IS NULL OR DISPLAY_END_AT > DISPLAY_START_AT`', 'DISPLAY_END_AT IS NULL OR DISPLAY_START_AT IS NULL OR DISPLAY_END_AT > DISPLAY_START_AT')],
 [('UK', 'PAIR', 'STYLE_ID, (COALESCE(STYLE_COLOR_ID, 0)), RELATED_STYLE_ID, (COALESCE(RELATED_STYLE_COLOR_ID, 0)), RELATION_TYPE_CD', '(함수 UK, 같은 짝은 한 번)'), ('IX', 'STYLE_COLOR', 'STYLE_ID, STYLE_COLOR_ID, SORT_SN', '(복합 FK, 상세 화면)'),
  ('IX', 'RELATED_STYLE_COLOR', 'RELATED_STYLE_ID, RELATED_STYLE_COLOR_ID', '(복합 FK, 역방향)'), ('IX', 'REGISTERED_BY_ADMIN_USER_ID', 'REGISTERED_BY_ADMIN_USER_ID', '(FK)')],
 [('STYLE_COLOR', 'STYLE_ID, STYLE_COLOR_ID', 'PRD_STYLE_COLOR', 'STYLE_ID, STYLE_COLOR_ID', '(같은 스타일의 컬러만)'), ('RELATED_STYLE_COLOR', 'RELATED_STYLE_ID, RELATED_STYLE_COLOR_ID', 'PRD_STYLE_COLOR', 'STYLE_ID, STYLE_COLOR_ID', '(같은 스타일의 컬러만)')])
