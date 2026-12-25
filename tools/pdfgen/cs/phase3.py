# 고객센터 3차에서 먼저 여는 테이블 5개의 확정 설계 (CL-209 A 조건부, CL-201 A, CL-211 A, CL-215 A, 고객-임시 A 조건부, 사용자 승인 2026-12-25 08:26, 1번 창). data.py 끝에서 이 파일을 실행한다.
# 앞쪽의 정의(2026-12-08)에서 칸을 이름으로 가져와 순서와 바뀐 칸만 여기에 적는다. 그다음 네 테이블(신청인, 법정 요구, 답변 템플릿, 법정 문서)은 phase3b.py가 이어서 만든다 (CL-221 A, CL-222 A, CL-204 A, CL-206 A, 2026-12-25 11:33).
# 칸 수를 맞추려고 두는 칸은 없다 (CL-201 A 조건). 지금 쓰는 곳이 없는 칸은 그 기능을 여는 V 파일에서 더한다. 뺀 칸과 까닭은 docs/db/3차재설계/고객센터_확정표_2026-12-25.md
# CHECK·인덱스 문장과 SQL을 한 자리에 적는다. `python3 tools/pdfgen/util/p2_sql.py cs`가 SQL을 ddl/next/sql_cs.py로 옮긴다.
_BY3 = {t['t']: t for t in T}
_OLD3 = {tn: {c[0]: c for g in t['cols'] for c in g[1]} for tn, t in _BY3.items()}
P2_SQL = {}   # {(테이블, 'ck'|'ix', 문장): [SQL 항목]}
Q, M_, A_, N_, F_ = 'CLM_INQUIRY', 'CLM_INQUIRY_MESSAGE', 'CLM_INQUIRY_ATTACHMENT', 'CLM_PRODUCT_QNA', 'CLM_FAQ'
_F3 = ('p', 'ko', 'en', 'typ', 'null', 'dflt', 'cons', 'desc')

def _o(name, tn=Q, **kw):
    """앞쪽 정의의 칸을 가져와 준 값만 바꾼다"""
    k = dict(zip(_F3, _OLD3[tn][name])); assert set(kw) <= set(k), kw; k.update(kw); return tuple(k[x] for x in _F3)
def _ts3(p, ko, en, desc='', null='Y'): return (p, ko, en, TS, null, '', '', desc)
def _vc3(p, ko, en, n, desc='', null='Y'): return (p, ko, en, f'VARCHAR({n})', null, '', '', desc)
def _cd3(p, ko, en, desc='', null='N', n=30): return (p, ko, en, f'VARCHAR({n})', null, '', 'CK (값 목록)', desc)
def _adm3(p, ko, en, desc='', null='Y'): return fk(p, ko, en, 'SYS_ADMIN_USER', null, '', desc)

def _put3(tn, desc, basis, delete, keep, cols, check, idx):
    t = _BY3[tn]; t.update(desc=desc, basis=basis, delete=delete, keep=keep, cols=cols); t['check'], t['idx'] = [], []
    for n, s, e in check:
        assert (tn, 'ck', s) not in P2_SQL, s; t['check'].append(s); P2_SQL[tn, 'ck', s] = [('CK', f'CK_{tn}_{n}', e)]
    for kind, n, cs, s in idx:
        full = f'{kind}_{tn}_{n}'; line = f'{kind} `{full}` ({", ".join("`" + x + "`" for x in cs.split(", "))}){" " + s if s else ""}'
        t['idx'].append(line); P2_SQL[tn, 'ix', line] = [(kind, full, cs)]
def _fk3(tn, n, cs, parent, pcs, s):
    line = f'FK `FK_{tn}_{n}` ({", ".join("`" + x + "`" for x in cs.split(", "))}) → `{parent}` ({", ".join("`" + x + "`" for x in pcs.split(", "))}) {s}'
    _BY3[tn]['idx'].append(line); P2_SQL[tn, 'ix', line] = [('FK', f'FK_{tn}_{n}', cs, parent, pcs)]

_B3 = '사용자 승인 2026-12-25'
_ARC3 = '탈퇴 확정 때 `SYS_PII_ARCHIVE`(보관 사유 `WITHDRAWN_INQUIRY`)로 옮기고 비운다 (CL-81 A). '
# =========================================================== 1. 1:1 문의 (40)
_put3(Q,
 '회원의 1:1 문의 1건 = 1행 (CL-43 A). 처음에는 회원만 쓰고, 비회원 문의와 개인정보·권리침해 요구는 전화와 이메일로 받다가 다음 순서에서 연다 (CL-209 A). 신청인, 법정 요구, 평가, 상담 통화는 그때 따로 둔다 (CL-201 A). '
 '대화는 메시지 테이블, 상태 이력은 `SYS_STATUS_HIST` (CL-54 A, CL-60 A). 주문 상태 이력과 주문 처리 기록이 이 행을 FK로 가리킨다 (CL-53 A). 예: 회원 1의 `Q20261209-482913` "니트 반품했는데 환불이 언제 되나요?".',
 f'선행 4·5·6-1 C·7, 회원 28-11, CL-43 A·44 A·46 A·47 A·49 A~53 A·57 A~65 A·70 A·80 A·81 A, CL-201 A, CL-209 A, CL-211 A, CL-215 A ({_B3})',
 '지우지 않고 상태로 끝낸다(종료·철회). 종료 3년 뒤 파기 작업이 파일 → 가리키는 칸 비우기 → 첨부 → 메시지 → 상태 이력 → 문의 번호를 `SYS_RETIRED_KEY`로 → 이 행 순서로 지운다. 문의 1건 = 트랜잭션 1개이고 한 건이 실패해도 나머지를 계속한다 (CL-80 A, CL-215 A 조건)',
 '종료 일시 + 3년 (전자상거래법 시행령 6조, CL-80 A). 탈퇴 확정 때 내용을 분리 보관으로 옮김 (CL-81 A)',
 [('식별', [_o('INQUIRY_ID', desc='메시지·주문 상태 이력·주문 처리 기록이 FK로 가리킨다.'), _o('INQUIRY_NO', cons='UK, CK (형식)'),
   _o('INQUIRY_KIND_CD', cons='CK (값 목록)', desc='처리 절차가 다른 문의 4종 (CL-44 A). 처음에는 앱이 일반과 A/S만 받는다. 개인정보 요구와 권리침해는 다음 순서에서 연다 (CL-209 A).'),
   _o('INQUIRY_TYPE_CD', desc='공통코드 `INQUIRY_TYPE`의 중분류 (CL-75 A). 답변 목표 영업일, 담당 팀, 고객 화면 노출은 그 값의 `ATTR`에서 읽어 관리자 화면에서 바꾼다 (CL-211 A). CHECK에 열거하지 않는다.'), _o('PARENT_INQUIRY_ID')]),
  ('접수', [_o('REQUEST_CHANNEL_CD', cons='CK (값 목록)'), _o('SALES_CHANNEL_CD', cons='CK (값 목록)'), _o('RECEIVED_AT'), _o('INQUIRY_TITLE_NM', desc='접수 때 필수(앱). ' + _ARC3)]),
  ('신청인', [_o('MEMBER_ID', cons='FK → `MBR_MEMBER`', desc='접수 때 필수. 탈퇴 분리 보관이나 파기 뒤에만 NULL (CK, CL-81 A). 연락처는 회원 계정에서 읽고 복사하지 않는다 (CL-79 A).')]),
  ('대상', [_o('ORDER_ID', cons='FK → `ORD_ORDER`', desc='문의가 가리키는 주문. 그 회원의 주문인지는 앱 검사 + 매일 검증 (CL-51 A). 결제하지 않은 주문이 30일 뒤 지워질 때와 10년 삭제 때 NULL로 바꾸고 시스템 메시지를 남긴다 (CL-208 A, CL-215 A).'),
   _o('ORDER_ITEM_ID', cons='복합 FK'), _o('CLAIM_ID', cons='복합 FK'), _o('STYLE_ID'), _o('REVIEW_ID', cons='FK → `PRM_REVIEW`', desc='문의가 가리키는 상품평. 권리침해를 열면 접수 때 필수(앱 검사). 상품평이 지워질 때 NULL.'),
   _o('DELIVERY_REPORT_JSON')]),
  ('상태', [_o('INQUIRY_STATUS_CD', cons='CK (값 목록)', desc='접수, 처리 중, 고객 답변 대기, 답변 완료, 종료, 철회 (CL-59 A). UPDATE 조건에 이전 상태를 넣는다. 저절로 닫는 것은 고객 답변 대기와 답변 완료뿐이고, 접수와 처리 중은 날짜가 지나도 닫지 않는다 (CL-211 A 조건).'),
   _o('STATUS_CHANGED_AT'), _o('CLOSE_REASON_CD', cons='CK (값 목록)', desc='종료면 필수 (CK). 회원 탈퇴는 탈퇴 확정이 답하지 않은 문의를 닫은 것 (C-285 A, C-297 A).'),
   _vc3('AUTO_CLOSE_HOLD_REASON_CN', '자동 종료 보류 사유', 'Auto Close Hold Reason Content', 167, '값이 있으면 기간이 지나도 저절로 닫지 않는다 (CK, CL-211 A 조건). 분쟁이 남았을 때 담당자가 적고, 끝나면 비운다. 누가 걸고 풀었는지는 관리자 작업 로그.')]),
  ('담당·기한', [_o('ASSIGNED_ADMIN_USER_ID', cons='FK → `SYS_ADMIN_USER`'), _o('ASSIGNED_AT', cons=''),
   _o('DUE_AT', cons='', desc='답변 목표 시각 = 접수나 고객 답변 시각 + 문의 유형 `ATTR`의 영업일 수 (CL-62 A, CL-211 A). 고객에게 약속하지 않는 내부 목표다. 접수와 처리 중일 때만 있다 (CK). 유형의 날수를 바꿔도 이미 계산한 값은 그대로.')]),
  ('처리 시각', [_o('FIRST_RESPONDED_AT'), _o('ANSWERED_AT', desc='마지막으로 답변 완료가 된 시각. 이어 묻기 기간 `INQUIRY_REOPEN_PERIOD`(7일)를 세는 시작 (CL-57 A, CL-211 A).'), _o('CLOSED_AT', cons=''), _o('LAST_MESSAGE_AT'),
   _o('LAST_MESSAGE_WRITER_TYPE_CD')]),
  ('보관·운영', [_o('PII_ARCHIVED_AT'), rowver()])],
 [('INQUIRY_NO', '문의 번호 형식 `Q` + 8자리 + `-` + 6자리 (CL-46 A)', "REGEXP_LIKE(INQUIRY_NO, '^Q[0-9]{8}-[0-9]{6}$', 'c')"),
  ('SALES_CHANNEL', '접수 경로가 고객 화면 ⇔ `SALES_CHANNEL_CD` NOT NULL (CL-47 A)', "(REQUEST_CHANNEL_CD = 'CUSTOMER_SCREEN') = (SALES_CHANNEL_CD IS NOT NULL)"),
  ('MEMBER', '`MEMBER_ID`는 분리 보관이나 파기 뒤에만 NULL (CL-209 A, CL-81 A)', "MEMBER_ID IS NOT NULL OR PII_ARCHIVED_AT IS NOT NULL OR PII_PURGED_AT IS NOT NULL"),
  ('ORDER_TARGET', '`ORDER_ITEM_ID`나 `CLAIM_ID`가 있으면 `ORDER_ID` NOT NULL (CL-51 A)', "(ORDER_ITEM_ID IS NULL AND CLAIM_ID IS NULL) OR ORDER_ID IS NOT NULL"),
  ('CLOSED', '상태가 종료·철회 ⇔ `CLOSED_AT` NOT NULL. 종료 일시는 접수 일시 이후 (CL-59 A)', "(INQUIRY_STATUS_CD IN ('CLOSED', 'WITHDRAWN')) = (CLOSED_AT IS NOT NULL) AND (CLOSED_AT IS NULL OR CLOSED_AT >= RECEIVED_AT)"),
  ('CLOSE_REASON', '상태가 종료 ⇔ `CLOSE_REASON_CD` NOT NULL (CL-59 A)', "(INQUIRY_STATUS_CD = 'CLOSED') = (CLOSE_REASON_CD IS NOT NULL)"),
  ('AUTO_CLOSE_HOLD', '자동 종료 보류 사유가 있으면 답변 뒤 기간 경과·고객 무응답으로 닫지 못함 (CL-211 A 조건)', "AUTO_CLOSE_HOLD_REASON_CN IS NULL OR CLOSE_REASON_CD IS NULL OR CLOSE_REASON_CD NOT IN ('ANSWER_PERIOD_PASSED', 'NO_CUSTOMER_RESPONSE')"),
  ('ASSIGNED', '담당 상담원과 배정 일시는 함께 NULL이거나 함께 NOT NULL (CL-61 A)', "(ASSIGNED_ADMIN_USER_ID IS NULL) = (ASSIGNED_AT IS NULL)"),
  ('DUE', '`DUE_AT`은 접수·처리 중일 때만 (CL-62 A)', "DUE_AT IS NULL OR INQUIRY_STATUS_CD IN ('RECEIVED', 'IN_PROGRESS')"),
  ('ANSWERED', '답변 완료면 `ANSWERED_AT` 필수. 없으면 7일을 셀 수 없어 저절로 닫히지 않는다 (CL-211 A, V105)', "INQUIRY_STATUS_CD <> 'ANSWERED' OR ANSWERED_AT IS NOT NULL"),
  ('LAST_MESSAGE', '마지막 메시지 일시와 작성자 유형은 함께 NULL이거나 함께 NOT NULL (CL-63 A)', "(LAST_MESSAGE_AT IS NULL) = (LAST_MESSAGE_WRITER_TYPE_CD IS NULL)")],
 [('UK', 'INQUIRY_NO', 'INQUIRY_NO', '(재사용 금지, CL-46 A)'), ('IX', 'STATUS_DUE', 'INQUIRY_STATUS_CD, DUE_AT', '(목표 시각 감시, CL-65 A)'), ('IX', 'STATUS_CHANGED', 'INQUIRY_STATUS_CD, STATUS_CHANGED_AT', '(자동 종료, CL-64 A)'),
  ('IX', 'ASSIGNED_STATUS', 'ASSIGNED_ADMIN_USER_ID, INQUIRY_STATUS_CD, LAST_MESSAGE_AT', '(FK, 상담원 목록)'), ('IX', 'TYPE_STATUS', 'INQUIRY_TYPE_CD, INQUIRY_STATUS_CD, RECEIVED_AT', '(팀 대기 목록)'),
  ('IX', 'MEMBER_RECEIVED', 'MEMBER_ID, RECEIVED_AT', '(FK, 내 문의·탈퇴)'), ('IX', 'ORDER_ITEM', 'ORDER_ID, ORDER_ITEM_ID', '(복합 FK, 주문 삭제)'), ('IX', 'CLAIM', 'CLAIM_ID, ORDER_ID', '(복합 FK)'),
  ('IX', 'STYLE_ID', 'STYLE_ID', '(FK)'), ('IX', 'REVIEW_ID', 'REVIEW_ID', '(FK, 상품평 삭제)'), ('IX', 'PARENT_INQUIRY_ID', 'PARENT_INQUIRY_ID', '(FK, 파기)'), ('IX', 'PII_RETENTION_END_DT', 'PII_RETENTION_END_DT', '(파기 작업)')])
_fk3(Q, 'ORDER_ITEM', 'ORDER_ID, ORDER_ITEM_ID', 'ORD_ORDER_ITEM', 'ORDER_ID, ORDER_ITEM_ID', '(복합 FK, OC-305 A, CL-51 A)')
_fk3(Q, 'CLAIM', 'CLAIM_ID, ORDER_ID', 'CLM_CLAIM', 'CLAIM_ID, ORDER_ID', '(복합 FK, CL-51 A)')

# =========================================================== 2. 문의 메시지 (21)
_put3(M_,
 '1:1 문의에서 오간 글 1개 = 1행. 첫 질문도 메시지다 (CL-54 A). 고객 공개 N은 내부 메모 (CL-55 A). 보낸 메시지는 고치지 않고 정정 메시지를 새로 단다. 잘못 보낸 것은 고객 화면에서만 숨긴다 (CL-56 A).',
 f'CL-54 A~CL-57 A, CL-66 A, CL-69 A, CL-80 A, CL-81 A, CL-201 A, CL-215 A ({_B3})', '물리 삭제하지 않는다. 문의를 파기할 때 첨부 다음에 함께 지운다. 탈퇴 확정 때 본문만 비운다 (CL-80 A, CL-81 A)', '문의와 같이 (종료 + 3년)',
 [('식별', [_o('INQUIRY_MESSAGE_ID', M_), _o('INQUIRY_ID', M_)]),
  ('작성자', [_o('WRITER_TYPE_CD', M_, cons='CK (값 목록)'), _adm3('WRITTEN_BY_ADMIN_USER_ID', '작성 상담원 관리자 식별 번호', 'Written By Administrator Identifier', '작성자가 상담원 ⇔ NOT NULL (CK, CL-55 A).'), _o('CUSTOMER_VISIBLE_YN', M_, cons='CK (Y/N)')]),
  ('본문', [_o('MESSAGE_BODY_CN', M_, desc='보낸 뒤 고치지 않는다 (CL-56 A). ' + _ARC3),
   _cd3('SYSTEM_EVENT_CD', '시스템 사건 코드', 'System Event Code', '작성자가 시스템 ⇔ NOT NULL (CK). 고객과 상담원에게 같은 문구로 보인다 (CL-201 A).', 'Y'),
   ('SYSTEM_EVENT_JSON', '시스템 사건 항목', 'System Event Item JSON', 'JSON', 'Y', '', '', '사건마다 정한 항목만. 결제 전 주문 삭제면 {만료 일자, 삭제 일자, 마지막 결제 실패 분류, 판매 채널}이고 주문번호·이름·주소·금액은 넣지 않는다 (CL-208 A, CL-215 A).'),
   fk('CORRECTED_INQUIRY_MESSAGE_ID', '정정한 메시지 식별 번호', 'Corrected Inquiry Message Identifier', M_, 'Y', desc='잘못 보낸 메시지를 바로잡는 새 메시지가 가리킨다 (CL-56 A). 같은 문의의 메시지인지는 앱 검사 + 매일 검증.')]),
  ('전달', [_o('SENT_AT', M_, cons='', desc='NULL이면 상담원 임시 저장이고 그때만 고칠 수 있다 (CL-56 A).'), _ts3('CUSTOMER_READ_AT', '고객 확인 일시', 'Customer Read At', '고객이 그 답변을 처음 연 시각. 답을 못 본 고객에게 다시 알릴지 판단한다 (CL-201 A).')]),
  ('고객 화면 숨김', [_o('HIDDEN_AT', M_, cons=''), _o('HIDDEN_BY_ADMIN_USER_ID', M_, cons='FK → `SYS_ADMIN_USER`'), _o('HIDDEN_REASON_CN', M_, cons='')]),
  ('보관', [_ts3('BODY_PURGED_AT', '본문 비움 일시', 'Body Purged At', '탈퇴 분리 보관으로 본문을 비운 시각. 쓰지 않은 것과 비운 것을 구분한다 (CK).')])],
 [('WRITER', '작성자가 상담원 ⇔ `WRITTEN_BY_ADMIN_USER_ID` NOT NULL (CL-55 A)', "(WRITER_TYPE_CD = 'AGENT') = (WRITTEN_BY_ADMIN_USER_ID IS NOT NULL)"),
  ('CUSTOMER_VISIBLE', '고객이 쓴 메시지는 고객 공개 Y (CL-55 A)', "WRITER_TYPE_CD <> 'CUSTOMER' OR CUSTOMER_VISIBLE_YN = 'Y'"),
  ('DRAFT', '임시 저장은 상담원만 (CL-56 A)', "WRITER_TYPE_CD = 'AGENT' OR SENT_AT IS NOT NULL"),
  ('SYSTEM_EVENT', '작성자가 시스템 ⇔ `SYSTEM_EVENT_CD` NOT NULL. 사건 항목은 사건이 있을 때만 (CL-201 A)', "(WRITER_TYPE_CD = 'SYSTEM') = (SYSTEM_EVENT_CD IS NOT NULL) AND (SYSTEM_EVENT_JSON IS NULL OR SYSTEM_EVENT_CD IS NOT NULL)"),
  ('CORRECTED', '정정은 상담원만. 자기 자신은 앱 검사 (CL-56 A)', "CORRECTED_INQUIRY_MESSAGE_ID IS NULL OR WRITER_TYPE_CD = 'AGENT'"),
  ('BODY', '고객·상담원 메시지는 비움 일시가 있을 때만 본문 NULL. 비움 일시가 있으면 본문 NULL (CL-81 A)', "(MESSAGE_BODY_CN IS NOT NULL OR BODY_PURGED_AT IS NOT NULL OR WRITER_TYPE_CD = 'SYSTEM') AND (BODY_PURGED_AT IS NULL OR MESSAGE_BODY_CN IS NULL)"),
  ('CUSTOMER_READ', '고객 확인은 고객 공개이고 보낸 뒤에만 (CL-201 A)', "CUSTOMER_READ_AT IS NULL OR (CUSTOMER_VISIBLE_YN = 'Y' AND SENT_AT IS NOT NULL AND CUSTOMER_READ_AT >= SENT_AT)"),
  ('HIDDEN', '숨김 일시·관리자·사유는 함께 NULL이거나 함께 NOT NULL (CL-56 A)', "(HIDDEN_AT IS NULL) = (HIDDEN_BY_ADMIN_USER_ID IS NULL) AND (HIDDEN_AT IS NULL) = (HIDDEN_REASON_CN IS NULL)")],
 [('IX', 'INQUIRY_SENT', 'INQUIRY_ID, SENT_AT', '(FK, 대화 순서)'), ('IX', 'WRITTEN_BY_ADMIN_USER_ID', 'WRITTEN_BY_ADMIN_USER_ID', '(FK)'), ('IX', 'CORRECTED_MESSAGE', 'CORRECTED_INQUIRY_MESSAGE_ID', '(FK)'), ('IX', 'HIDDEN_BY_ADMIN_USER_ID', 'HIDDEN_BY_ADMIN_USER_ID', '(FK)')])

# =========================================================== 3. 문의 첨부 (14, 20칸보다 적은 까닭은 설명에)
_put3(A_,
 '문의 메시지에 붙은 사진 1장 = 1행 (CL-71 A). JPG·PNG만, 메시지당 5장, 한 장 10MB (고객-임시 A). 서버가 형식·해상도·압축을 푼 크기를 검사하고 새로 만든 파일만 저장하므로 위치 등 숨은 정보가 남지 않고, 통과하지 못한 파일은 행을 만들지 않는다. '
 '공개 주소로 열지 않고 본인과 담당자만 본다. 신분증 같은 서류는 받지 않는다. 올라오면 담당자가 파일을 지우고 시스템 메시지를 남긴다. 20칸보다 적은 것은 증빙·PDF·외부 검사 칸을 그 기능을 열 때 더하기로 했기 때문이다 (CL-201 A 조건 8, 고객-임시 A 조건 11).',
 f'선행 6-2, CL-71 A, CL-72 A, CL-80 A, CL-81 A, CL-201 A, 고객-임시 A ({_B3})', '파일을 먼저 지우고 행을 나중에. 문의를 파기할 때 메시지보다 먼저 지운다. 탈퇴 확정 때 파일과 원본 이름을 지운다', '문의와 같이 (종료 + 3년)',
 [('식별', [_o('INQUIRY_ATTACHMENT_ID', A_), _o('INQUIRY_MESSAGE_ID', A_), sort_sn('메시지 안의 순서.')]),
  ('파일', [_vc3('FILE_URL', '파일 경로', 'File URL', 500, '공개되지 않는 저장소의 경로. 파일을 지우면 NULL (CK).'), _o('ORIGINAL_FILE_NM', A_, desc='고객이 올린 이름. 개인정보가 들 수 있어 파일을 지울 때 함께 비운다 (CK).'),
   ('FILE_SIZE_BYTE_VAL', '파일 크기 (바이트)', 'File Size in Bytes', 'BIGINT', 'N', '', 'CK (1 이상)', '저장한 파일의 크기. 한도는 정책값(앱 검사).'), _o('FILE_FORMAT_CD', A_, desc='내용으로 판정한 형식. 처음에는 JPG와 PNG만 (고객-임시 A). PDF와 HEIC는 열 때 값을 더한다.'),
   _ts3('FILE_DELETED_AT', '파일 삭제 일시', 'File Deleted At', '파일 경로 NULL ⇔ NOT NULL (CK). 까닭은 시스템 메시지에 남는다.')])],
 [('FILE_DELETED', '`FILE_URL` NULL ⇔ `FILE_DELETED_AT` NOT NULL. 지웠으면 원본 이름도 NULL (CL-73 A, CL-81 A)', "(FILE_URL IS NULL) = (FILE_DELETED_AT IS NOT NULL) AND (FILE_DELETED_AT IS NULL OR ORIGINAL_FILE_NM IS NULL)")],
 [('IX', 'MESSAGE_SORT', 'INQUIRY_MESSAGE_ID, SORT_SN', '(FK)')])

# =========================================================== 4. 상품 Q&A (30)
_put3(N_,
 '상품 상세에 공개로 보이는 질문 1건 = 1행, 답변도 같은 행 (CL-48 A). 회원만 쓰고 비밀글은 작성자와 담당자만 본다. 회원당 하루 10건까지 (고객-임시 A). 상태 칸 없이 답변 일시와 숨김 칸으로 본다 (CL-59 A).',
 f'회원 28-11·37-2 B, CL-43 A, CL-48 A, CL-59 A, CL-80 A, CL-81 A, CL-201 A(CL-207), 고객-임시 A ({_B3})', '보관 기한이 지나면 파기 작업이 행을 지운다(가리키는 테이블 없음). 작성자가 지워 달라고 하면 숨김 사유 "작성자 요청"', '마지막 답변(없으면 작성) + 3년. 탈퇴 확정 때 질문·답변을 분리 보관으로 옮김 (CL-81 A)',
 [('식별', [_o('PRODUCT_QNA_ID', N_), _o('STYLE_ID', N_, cons='FK → `PRD_STYLE`'), _o('STYLE_COLOR_ID', N_), _o('SKU_ID', N_), _o('MEMBER_ID', N_, cons='FK → `MBR_MEMBER`')]),
  ('질문', [_cd3('QUESTION_TYPE_CD', '질문 유형 코드', 'Question Type Code', '어떤 질문이 많은 상품인지 본다 (CL-207).'), _o('QUESTION_BODY_CN', N_, cons=''), _ts3('QUESTION_EDITED_AT', '질문 수정 일시', 'Question Edited At', '답변 전에만 고칠 수 있다 (CK).'), _o('SECRET_YN', N_), _o('PURCHASED_YN', N_)]),
  ('답변', [_o('ANSWER_BODY_CN', N_, cons=''), _adm3('ANSWERED_BY_ADMIN_USER_ID', '답변 상담원 관리자 식별 번호', 'Answered By Administrator Identifier', '답변 일시와 함께 NULL / NOT NULL (CK).'), _o('ANSWERED_AT', N_, cons=''), _ts3('ANSWER_EDITED_AT', '답변 수정 일시', 'Answer Edited At', '답변 뒤에만 (CK). 화면에 "수정됨".')]),
  ('숨김', [_cd3('HIDDEN_REASON_CD', '숨김 사유 코드', 'Hidden Reason Code', '작성자 요청이면 본인에게도 보이지 않고, 나머지는 본인에게 까닭과 함께 보인다 (CL-207).', 'Y'), _o('HIDDEN_REASON_CN', N_, cons='', desc='기타면 필수 (CK).'), _o('HIDDEN_AT', N_, cons=''),
   _o('HIDDEN_BY_ADMIN_USER_ID', N_, cons='FK → `SYS_ADMIN_USER`', desc='작성자 요청이면 NULL일 수 있다 (CK).')]),
  ('보관·운영', [_o('PII_ARCHIVED_AT', N_), rowver()])],
 [('SKU', '사이즈가 있으면 컬러도 있어야 한다. 그래야 아래 복합 FK가 다른 상품의 사이즈를 막는다 (CL-48 A, V105)', "SKU_ID IS NULL OR STYLE_COLOR_ID IS NOT NULL"),
  ('MEMBER', '`MEMBER_ID` NULL ⇔ `PII_ARCHIVED_AT` NOT NULL (CL-81 A)', "(MEMBER_ID IS NULL) = (PII_ARCHIVED_AT IS NOT NULL)"),
  ('QUESTION', '질문 본문은 분리 보관이나 파기 뒤에만 NULL (CL-80 A, CL-81 A)', "(QUESTION_BODY_CN IS NULL) = (PII_ARCHIVED_AT IS NOT NULL OR PII_PURGED_AT IS NOT NULL)"),
  ('QUESTION_EDITED', '질문 수정은 답변 일시 이전 (CL-207)', "QUESTION_EDITED_AT IS NULL OR ANSWERED_AT IS NULL OR QUESTION_EDITED_AT <= ANSWERED_AT"),
  ('ANSWER', '답변 관리자와 답변 일시는 함께 NULL이거나 함께 NOT NULL. 답변 본문은 답변 일시가 있을 때만, 분리 보관이나 파기 전에는 필수. 수정 일시는 답변 일시 이후 (CL-48 A)',
   "(ANSWERED_BY_ADMIN_USER_ID IS NULL) = (ANSWERED_AT IS NULL) AND (ANSWER_BODY_CN IS NULL OR ANSWERED_AT IS NOT NULL) AND (ANSWERED_AT IS NULL OR ANSWER_BODY_CN IS NOT NULL OR PII_ARCHIVED_AT IS NOT NULL OR PII_PURGED_AT IS NOT NULL) AND (ANSWER_EDITED_AT IS NULL OR (ANSWERED_AT IS NOT NULL AND ANSWER_EDITED_AT >= ANSWERED_AT))"),
  ('HIDDEN', '숨김 사유와 숨김 일시는 함께 NULL이거나 함께 NOT NULL. 숨긴 관리자는 작성자 요청이 아니면 필수. 기타면 상세 필수 (CL-59 A, CL-207)',
   "(HIDDEN_REASON_CD IS NULL) = (HIDDEN_AT IS NULL) AND (HIDDEN_BY_ADMIN_USER_ID IS NULL OR HIDDEN_AT IS NOT NULL) AND (HIDDEN_REASON_CN IS NULL OR HIDDEN_AT IS NOT NULL) AND (HIDDEN_REASON_CD IS NULL OR HIDDEN_REASON_CD = 'WRITER_REQUEST' OR HIDDEN_BY_ADMIN_USER_ID IS NOT NULL) AND (HIDDEN_REASON_CD IS NULL OR HIDDEN_REASON_CD <> 'OTHER' OR HIDDEN_REASON_CN IS NOT NULL)")],
 [('IX', 'STYLE_CREATED', 'STYLE_ID, CREATED_AT', '(FK, 상품 상세 최신순)'), ('IX', 'STYLE_COLOR', 'STYLE_ID, STYLE_COLOR_ID', '(복합 FK)'), ('IX', 'SKU_ID', 'SKU_ID', '(FK)'), ('IX', 'SKU_COLOR', 'SKU_ID, STYLE_COLOR_ID', '(복합 FK, V105)'), ('IX', 'MEMBER_CREATED', 'MEMBER_ID, CREATED_AT', '(FK, 내 질문·하루 건수·탈퇴)'),
  ('IX', 'ANSWERED_AT', 'ANSWERED_AT, CREATED_AT', '(답변 대기 목록)'), ('IX', 'PII_RETENTION_END_DT', 'PII_RETENTION_END_DT', '(파기 작업)'), ('IX', 'ANSWERED_BY_ADMIN_USER_ID', 'ANSWERED_BY_ADMIN_USER_ID', '(FK)'), ('IX', 'HIDDEN_BY_ADMIN_USER_ID', 'HIDDEN_BY_ADMIN_USER_ID', '(FK)')])
_fk3(N_, 'SKU_COLOR', 'SKU_ID, STYLE_COLOR_ID', 'PRD_SKU', 'SKU_ID, STYLE_COLOR_ID', '(복합 FK, 사이즈는 그 컬러의 것, V105)')
_fk3(N_, 'STYLE_COLOR', 'STYLE_ID, STYLE_COLOR_ID', 'PRD_STYLE_COLOR', 'STYLE_ID, STYLE_COLOR_ID', '(복합 FK, 상품 PC-266 A)')

# =========================================================== 5. FAQ (22)
_put3(F_, _BY3[F_]['desc'], f'전시 PM-75 A, 선행 4, CL-75 A, CL-76 A, CL-209 A ({_B3})', _BY3[F_]['delete'], _BY3[F_]['keep'],
 [('식별', [_o('FAQ_ID', F_), _o('INQUIRY_TYPE_GROUP_CD', F_)]), ('내용', [_o('FAQ_QUESTION_CN', F_), _o('FAQ_ANSWER_CN', F_)]), ('노출', [_o('USE_YN', F_), _o('SORT_SN', F_), _o('TOP_FIXED_YN', F_)]),
  ('반응 캐시', [_o('VIEW_CNT', F_), _o('HELPFUL_CNT', F_), _o('NOT_HELPFUL_CNT', F_)]),
  ('관리', [_adm3('WRITTEN_BY_ADMIN_USER_ID', '작성 관리자 식별 번호', 'Written By Administrator Identifier', null='N'), _adm3('LAST_EDITED_BY_ADMIN_USER_ID', '최종 수정 관리자 식별 번호', 'Last Edited By Administrator Identifier', '수정 전에는 NULL.'), rowver()])],
 [], [('IX', 'TYPE_USE_SORT', 'INQUIRY_TYPE_GROUP_CD, USE_YN, SORT_SN', '(FAQ 탭)'), ('IX', 'TOP_FIXED', 'TOP_FIXED_YN, SORT_SN', '(많이 찾는 질문)'), ('IX', 'WRITTEN_BY_ADMIN_USER_ID', 'WRITTEN_BY_ADMIN_USER_ID', '(FK)'), ('IX', 'LAST_EDITED_BY_ADMIN_USER_ID', 'LAST_EDITED_BY_ADMIN_USER_ID', '(FK)')])

# =========================================================== 코드 값
# 다음 순서에서 여는 테이블의 코드. 번호는 cmm.py RESERVED가 지킨다
LATER_CODES = {k: CODES.pop(k) for k in ('RESULT_NOTICE_CHANNEL_CD', 'PRIVACY_REQUEST_TYPE_CD', 'REQUESTER_TYPE_CD', 'PRIVACY_RESULT_CD', 'RIGHTS_ACTION_CD', 'ABUSIVE_REASON_CD', 'EVIDENCE_KIND_CD', 'SCAN_STATUS_CD')}
CODES['CLOSE_REASON_CD'] = CODES['CLOSE_REASON_CD'] + [('MEMBER_WITHDRAWN', '회원 탈퇴', 'Member Withdrawn', '탈퇴 확정이 끝나지 않은 문의를 닫음 (C-285 A, C-297 A)', 5)]
CODES['FILE_FORMAT_CD'] = [v for v in CODES['FILE_FORMAT_CD'] if v[0] in ('JPG', 'PNG')]
CODES['SYSTEM_EVENT_CD'] = vals(
  ('STATUS_CHANGED', '상태 변경', 'Status Changed', '접수, 다시 열림 등'), ('AUTO_CLOSED', '자동 종료', 'Auto Closed', '기간이 지나 저절로 닫음 (CL-64 A)'), ('CLAIM_RECEIVED', '클레임 접수', 'Claim Received', '상담원이 반품 등을 대신 접수 (CL-69 A)'),
  ('PROXY_PROCESSED', '대리 처리', 'Processed on Behalf', '상담원이 대신 처리한 일 (CL-69 A)'), ('UNPAID_ORDER_DELETED', '결제 전 주문 삭제', 'Unpaid Order Deleted', '고른 주문이 결제되지 않아 30일 뒤 지워짐 (CL-208 A, CL-215 A)'),
  ('SENSITIVE_FILE_DELETED', '민감한 파일 삭제', 'Sensitive File Deleted', '신분증 등 받지 않는 서류를 담당자가 지움 (고객-임시 A)'))
CODES['QUESTION_TYPE_CD'] = vals(('SIZE', '사이즈', 'Size', ''), ('MATERIAL', '소재', 'Material', ''), ('CARE', '세탁·관리', 'Care', ''), ('DELIVERY', '배송', 'Delivery', ''), ('RESTOCK', '재입고', 'Restock', ''), ('OTHER', '기타', 'Other', ''))
CODES['HIDDEN_REASON_CD'] = vals(('WRITER_REQUEST', '작성자 요청', 'Writer Request', '본인에게도 보이지 않음'), ('ABUSIVE', '욕설·비방', 'Abusive', ''), ('ADVERTISEMENT', '광고', 'Advertisement', ''), ('PERSONAL_INFO_EXPOSED', '개인정보 노출', 'Personal Information Exposed', ''), ('OTHER', '기타', 'Other', '상세 필수'))
LATE_COLS = []; LATE_VALS = []   # 번호는 cmm.py RESERVED로 옮김

# 문의 유형 (CL-211 A). ATTR1 상위 대분류, ATTR2 답변 목표 영업일 수, ATTR3 담당 팀(역할 코드), ATTR4 고객 화면 노출. 묶음과 겹치던 중분류 ETC는 OTHER_INQUIRY로 바꿨다(같은 그룹에 같은 코드를 두 번 넣지 못함)
_HIDE = {'EXCHANGE', 'PRIVACY_REQUEST', 'RIGHTS_INFRINGEMENT'}
INQUIRY_TYPES = []   # (코드, 한글, 영문, 상위, 목표일, 담당, 노출, 설명)
for _g, _gk, _ge, _x, _subs in _T:
    INQUIRY_TYPES.append((_g, _gk, _ge, '', '', '', 'N' if _g == 'PRIVACY_RIGHTS' else 'Y', '대분류. FAQ의 분류로도 쓴다'))
    for _c, _k, _e, _d in _subs:
        if _g == 'ETC': _c = 'OTHER_INQUIRY'
        if _c == 'BENEFIT': _k, _e = '등급·혜택', 'Grade and Benefit'
        INQUIRY_TYPES.append((_c, _k, _e, _g, _d, 'PRIVACY_OFFICER' if _c in ('PRIVACY_REQUEST', 'RIGHTS_INFRINGEMENT') else 'CUSTOMER_SERVICE', 'N' if _c in _HIDE else 'Y',
                              {'EXCHANGE': '교환을 열 때 보인다', 'BENEFIT': '쿠폰과 적립금은 그 기능을 열 때 이름에 더한다', 'PRIVACY_REQUEST': '다음 순서에서 연다. 그 전에는 전화와 이메일 (CL-209 A)', 'RIGHTS_INFRINGEMENT': '다음 순서에서 연다. 그 전에는 전화와 이메일 (CL-209 A)'}.get(_c, '중분류')))
assert len({x[0] for x in INQUIRY_TYPES}) == len(INQUIRY_TYPES)
EXTRA_GROUPS = [('INQUIRY_TYPE', '문의 유형', 'Inquiry Type', 'CL-75 A, CL-211 A', '문의 `INQUIRY_TYPE_CD`(중분류)와 FAQ `INQUIRY_TYPE_GROUP_CD`(대분류). `ATTR1` 상위 대분류, `ATTR2` 답변 목표 영업일 수, `ATTR3` 담당 팀(역할 코드), `ATTR4` 고객 화면 노출. 관리자 화면에서 바꾼다(CHECK 없음)',
                 vals(*[(c, k, e, f'{d} (CL-211 A)') for c, k, e, _p, _d2, _r, _v, d in INQUIRY_TYPES]))]

# 정책값 (CL-211 A, 고객-임시 A). 만족도·민감 증빙·법정 10일은 그 기능을 열 때 넣는다
LATER_POLICY = [r for r in POLICY if r[0] in ('INQUIRY_SATISFACTION_PERIOD', 'INQUIRY_SENSITIVE_EVIDENCE_RETENTION', 'PRIVACY_REQUEST_LEGAL_DAYS')]
_PV = {'INQUIRY_REOPEN_PERIOD': ('7', 'CL-57 A, CL-64 A, CL-211 A', '답변을 받은 뒤 이 기간 안이면 같은 문의에 이어 묻는다. 지나면 저절로 닫되, 자동 종료 보류 사유가 있거나 끝나지 않은 클레임·환불이 걸린 문의는 닫지 않는다'),
       'INQUIRY_NO_RESPONSE_CLOSE_PERIOD': ('7', 'CL-64 A, CL-211 A', '상담원이 되물은 뒤 이 기간 동안 고객이 답하지 않으면 닫는다. 닫지 않는 조건은 위와 같다'),
       'INQUIRY_DEADLINE_ALERT_HOURS': ('4', 'CL-65 A, CL-211 A', '답변 목표 이 시간 전에 담당자에게 알린다'),
       'INQUIRY_ATTACHMENT_MAX_CNT': ('5', 'CL-72 A, 고객-임시 A', '메시지 하나에 붙이는 사진 수'), 'INQUIRY_ATTACHMENT_MAX_SIZE': ('10', 'CL-72 A, 고객-임시 A', '사진 한 장의 크기')}
POLICY = [(r[0], r[1], r[2], _PV[r[0]][0], r[4], *_PV[r[0]][1:]) for r in POLICY if r[0] in _PV] + [('PRODUCT_QNA_DAILY_LIMIT', '상품 Q&A 하루 작성 한도', 'Product Q&A Daily Limit', '10', 'PIECE', '고객-임시 A', '회원 한 명이 하루에 쓰는 질문 수')]
_NEW3 = [Q, M_, A_, N_, F_]
CONFIRM = [c for c in CONFIRM if c[0] not in ('문의 유형 값',)]
CONFIRM = [('정책값', '`INQUIRY_POLICY` 6개를 정했다 (CL-211 A, 고객-임시 A). 만족도 기간, 민감 증빙 보관, 개인정보 요구 기한은 그 기능을 열 때 넣는다.', '`INQUIRY_POLICY`') if c[0] == '정책값' else
           ('테이블 이름', '먼저 여는 5개는 확정했다 (CL-209 A, 2026-12-25). 답변 템플릿과 법정 문서는 여는 때 정한다.', '테이블 2개') if c[0] == '테이블 이름' else c for c in CONFIRM]
exec(compile(open(os.path.join(os.path.dirname(os.path.abspath(__file__)), 'phase3b.py'), encoding='utf-8').read(), 'phase3b.py', 'exec'))
exec(compile(open(os.path.join(os.path.dirname(os.path.abspath(__file__)), 'phase3c.py'), encoding='utf-8').read(), 'phase3c.py', 'exec'))
