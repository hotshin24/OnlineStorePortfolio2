"""정식 V90(db/migration/V90__prm_review.sql)의 CHECK·UK·FK를 SQLite로 돌려 본다 (17번 세션). MySQL 확인이 아니다: 잠금, 교착, 격리 수준, 타입, 오류 번호는 보지 못한다.
실행: python3 docs/db/3차재설계/17번_상품평/제약모형.py"""
import re, sqlite3, pathlib, sys
sys.dont_write_bytecode = True
H = pathlib.Path(__file__).resolve().parent; sys.path.insert(0, str(H))
V90 = (H.parents[3] / 'db/migration/V90__prm_review.sql').read_text(encoding='utf-8')
SQL = {m[1]: m[2] for m in re.finditer(r'^CREATE TABLE (\w+) \(\n(.*?)\n\) ENGINE', V90, re.S | re.M)}
FKS = [m.groups() for m in re.finditer(r'^ALTER TABLE (\w+) ADD CONSTRAINT (\w+) FOREIGN KEY \((.*?)\) REFERENCES (\w+) \((.*?)\);', V90, re.M)]

def db(override=None):
    x = sqlite3.connect(':memory:', isolation_level=None); x.execute('PRAGMA foreign_keys=ON')
    par = {}
    for c, _n, _c, p, pc in FKS:
        if p not in SQL: par.setdefault(p, set()).add(pc)
    for p, ks in par.items():
        cols = {a for k in ks for a in k.split(', ')}; x.execute(f"CREATE TABLE {p} ({', '.join(c + ' INTEGER' for c in sorted(cols))}, {', '.join(f'UNIQUE ({k})' for k in sorted(ks))})")
    for t, s in SQL.items():
        s += '\n'
        for a, b in (override or {}).items(): s = re.sub(rf'(CONSTRAINT CK_{a} CHECK \().*?(\),?\n)', lambda m: m[1] + b + m[2], s)
        lines = [l.strip().rstrip(',') for l in s.split('\n')[:-1]]; out, idx = [], []
        for l in lines:
            if l.startswith(('KEY ',)): continue
            m = re.match(r'UNIQUE KEY (\w+) \((.*)\)$', l)
            if m: idx.append(f'CREATE UNIQUE INDEX {m[1]} ON {t} ({m[2]})'); continue
            l = re.sub(r" COMMENT '(?:[^']|'')*'$", '', l).replace(' CHARACTER SET utf8mb4 COLLATE utf8mb4_bin', '').replace(' COLLATE utf8mb4_bin', '').replace('CURRENT_TIMESTAMP(6)', "'2026-12-26 00:00:00'").replace('HIDDEN_AT + INTERVAL 30 DAY', "datetime(HIDDEN_AT, '+30 day')")
            if ' AUTO_INCREMENT' in l: l = l.split()[0] + ' INTEGER NOT NULL'
            out.append(l)
        for f in FKS:
            if f[0] == t: out.append(f'CONSTRAINT {f[1]} FOREIGN KEY ({f[2]}) REFERENCES {f[3]} ({f[4]})')
        x.execute(f"CREATE TABLE {t} ({', '.join(out)})"); [x.execute(i) for i in idx]
    for i in (1, 2, 3, 4): x.execute(f'INSERT INTO ORD_ORDER_ITEM VALUES ({i})'); x.execute(f'INSERT INTO MBR_MEMBER VALUES ({i})')
    x.execute('INSERT INTO PRD_SKU VALUES (1)'); x.execute('INSERT INTO PRD_STYLE VALUES (1)'); x.execute('INSERT INTO PRD_STYLE_COLOR (STYLE_COLOR_ID, STYLE_ID) VALUES (1, 1)'); x.execute('INSERT INTO MBR_GRADE VALUES (1)')
    for a in (7, 9): x.execute(f'INSERT INTO SYS_ADMIN_USER VALUES ({a})')
    return x

SYS = dict(CREATED_BY_TYPE_CD='MEMBER', CREATED_BY='1')
def ins(x, t, **k):
    k = {**SYS, **k}; x.execute(f"INSERT INTO {t} ({', '.join(k)}) VALUES ({', '.join('?' * len(k))})", list(k.values()))
def review(x, i, **k):
    ins(x, 'PRM_REVIEW', **{**dict(REVIEW_ID=i, ORDER_ITEM_ID=i, MEMBER_ID=i, STYLE_ID=1, STYLE_COLOR_ID=1, SKU_ID=1, REVIEW_GROUP_STYLE_ID=1, RATING_VAL=5, SIZE_FEEDBACK_CD='SMALL', REVIEW_BODY_CN='열 글자가 넘는 본문입니다', REVIEW_STATUS_CD='PUBLISHED', STATUS_CHANGED_AT='2026-12-26 10:00:00', AGGREGATE_CHANGED_AT='2026-12-26 10:00:00', COMPENSATION_TYPE_CD='NONE'), **k})
def mod(x, i, r, sn=1, **k):
    ins(x, 'PRM_REVIEW_MODERATION', **{**dict(REVIEW_MODERATION_ID=i, REVIEW_ID=r, MODERATION_SN=sn, MODERATION_TRIGGER_CD='ADMIN', HIDDEN_REASON_CD='ABUSIVE', HIDDEN_AT='2026-12-26 11:00:00', HIDDEN_BY_ADMIN_USER_ID=7), **k})
def media(x, i, r, **k):
    ins(x, 'PRM_REVIEW_MEDIA', **{**dict(REVIEW_MEDIA_ID=i, REVIEW_ID=r, SORT_SN=i, MEDIA_KIND_CD='IMAGE', FILE_URL='a', FILE_SHA256_HASH=b'x', FILE_SIZE_BYTE_VAL=1, MIME_TYPE_VAL='image/jpeg', WIDTH_PIXEL_VAL=1, HEIGHT_PIXEL_VAL=1, MEDIA_DISPLAY_STATUS_CD='PUBLISHED'), **k})
def report(x, i, r, m, **k):
    ins(x, 'PRM_REVIEW_REPORT', **{**dict(REVIEW_REPORT_ID=i, REVIEW_ID=r, REPORTER_MEMBER_ID=m, REPORTED_EDIT_CNT=0, REPORT_REASON_CD='ABUSIVE', SALES_CHANNEL_CD='APP', REPORT_RESULT_CD='PENDING'), **k})
def helpful(x, r, m, **k):
    ins(x, 'PRM_REVIEW_HELPFUL', **{**dict(REVIEW_ID=r, MEMBER_ID=m, REVIEW_GROUP_STYLE_ID=1, LAST_REACTED_AT='2026-12-26 12:00:00', SALES_CHANNEL_CD='APP'), **k})
HIDE = "UPDATE PRM_REVIEW SET REVIEW_STATUS_CD='HIDDEN', CURRENT_REVIEW_MODERATION_ID={m} WHERE REVIEW_ID={r}"
PURGE = "UPDATE PRM_REVIEW SET REVIEW_STATUS_CD='PURGING', PURGE_STARTED_AT='2036-01-01 00:00:00', CURRENT_REVIEW_MODERATION_ID=NULL WHERE REVIEW_ID={r}"
WDEL = "UPDATE PRM_REVIEW SET REVIEW_STATUS_CD='DELETED_BY_WRITER', CONTENT_PURGE_DUE_AT='2027-01-26 00:00:00' WHERE REVIEW_ID=1"
EMPTY = "UPDATE PRM_REVIEW SET REVIEW_BODY_CN=NULL, CONTENT_PURGED_AT='2027-01-26 03:00:00' WHERE REVIEW_ID=1"
ok = bad = 0
def must(name, f, want=None):
    """want=None이면 통과해야 하고, 문자열이면 그 이름이 든 오류로 거절돼야 한다"""
    global ok, bad
    x = db(); err = None
    try: f(x)
    except sqlite3.IntegrityError as e: err = str(e)
    good = (err is None) if want is None else (err is not None and want in err)
    ok += good; bad += not good; print('  ' + ('○' if good else '✗'), name, '' if good else f'→ {err}')
def seq(*q):
    def f(x):
        for a in q: a(x) if callable(a) else x.execute(a)
    return f
R = lambda x: review(x, 1); M = lambda x: mod(x, 1, 1); H1 = HIDE.format(m=1, r=1); P1 = PURGE.format(r=1)
FK_ = 'FOREIGN KEY'
def empty_all(x):
    for t in ('REPORT', 'HELPFUL', 'MEDIA', 'MODERATION', 'WRITER_SNAPSHOT'): x.execute(f'DELETE FROM PRM_REVIEW_{t} WHERE REVIEW_ID=1')
    x.execute('DELETE FROM PRM_REVIEW WHERE REVIEW_ID=1')

print('흐름: 통과해야 함')
must('쓰기 → 노출 제한 INSERT → 숨김 UPDATE 한 문장', seq(R, M, H1))
must('숨김 → 재게시 → 다시 숨김(2회차)', seq(R, M, H1, "UPDATE PRM_REVIEW SET REVIEW_STATUS_CD='PUBLISHED', CURRENT_REVIEW_MODERATION_ID=NULL", "UPDATE PRM_REVIEW_MODERATION SET MODERATION_STATUS_CD='REPUBLISHED', CLOSED_AT='2026-12-27 00:00:00'", lambda x: mod(x, 2, 1, 2), HIDE.format(m=2, r=1)))
must('숨김 → 파기 중 한 문장 → 딸린 행 → 리뷰 삭제', seq(R, M, H1, lambda x: media(x, 1, 1), lambda x: report(x, 1, 1, 2, REVIEW_MODERATION_ID=1), P1, empty_all))
must('작성자 삭제 → 내용 비움 → 파기 중 → 삭제', seq(R, WDEL, EMPTY, P1, empty_all))
must('숨긴 리뷰를 작성자가 삭제', seq(R, M, H1, WDEL.replace('SET ', 'SET CURRENT_REVIEW_MODERATION_ID=NULL, '), "UPDATE PRM_REVIEW_MODERATION SET MODERATION_STATUS_CD='CLOSED_BY_WRITER_DELETION', CLOSED_AT='2026-12-27 00:00:00'"))
must('게시 중인 리뷰를 관리자가 바로 삭제', seq(R, lambda x: mod(x, 1, 1, MODERATION_STATUS_CD='DELETION_CONFIRMED', CLOSED_AT='2026-12-26 11:00:00'), "UPDATE PRM_REVIEW SET REVIEW_STATUS_CD='DELETED_BY_ADMIN', CURRENT_REVIEW_MODERATION_ID=1"))
must('탈퇴 비식별화 (숨긴 리뷰, 이의 내용만 비움)', seq(R, M, H1, "UPDATE PRM_REVIEW_MODERATION SET OBJECTION_AT='2026-12-26 12:00:00', OBJECTION_CN='x'", "UPDATE PRM_REVIEW_MODERATION SET OBJECTION_CN=NULL", "UPDATE PRM_REVIEW SET MEMBER_ID=NULL, WRITER_DEIDENTIFIED_AT='2027-01-01 00:00:00'"))
must('기각된 뒤 고친 리뷰를 다시 신고', seq(R, lambda x: report(x, 1, 1, 2), lambda x: report(x, 2, 1, 2, REPORTED_EDIT_CNT=1)))
must('한 회원이 같은 리뷰의 다른 사진 두 장을 신고', seq(R, lambda x: report(x, 1, 1, 2, REPORT_TARGET_CD='MEDIA', REVIEW_MEDIA_ID=1), lambda x: report(x, 2, 1, 2, REPORT_TARGET_CD='MEDIA', REVIEW_MEDIA_ID=2)))
must('임시조치 30일', seq(R, lambda x: mod(x, 1, 1, MODERATION_TRIGGER_CD='RIGHTS_REQUEST', HIDDEN_REASON_CD='RIGHTS_INFRINGEMENT_TEMP', HIDDEN_REASON_CN='전화, 얼굴이 나온 사진', RIGHTS_REQUEST_RECEIVED_AT='2026-12-26 10:30:00', RIGHTS_APPLICANT_NOTIFIED_AT='2026-12-26 11:20:00', TEMP_MEASURE_END_AT='2027-01-25 11:00:00')))
must('다른 관리자가 이의를 인정하고 재게시로 닫음', seq(R, M, H1, "UPDATE PRM_REVIEW_MODERATION SET OBJECTION_AT='2026-12-26 12:00:00', OBJECTION_CN='x'", "UPDATE PRM_REVIEW_MODERATION SET MODERATION_STATUS_CD='REPUBLISHED', CLOSED_AT='2026-12-27 00:00:00', OBJECTION_RESULT_CD='ACCEPTED', OBJECTION_PROCESSED_AT='2026-12-27 00:00:00', OBJECTION_PROCESSED_BY_ADMIN_USER_ID=9"))
must('이의가 처리 전이어도 반품이 제한을 대체', seq(R, M, H1, "UPDATE PRM_REVIEW_MODERATION SET OBJECTION_AT='2026-12-26 12:00:00', OBJECTION_CN='x'", "UPDATE PRM_REVIEW_MODERATION SET MODERATION_STATUS_CD='SUPERSEDED', CLOSED_AT='2026-12-27 00:00:00'", lambda x: mod(x, 2, 1, 2, MODERATION_TRIGGER_CD='ORDER_RETURNED', HIDDEN_REASON_CD='ORDER_RETURNED', HIDDEN_BY_ADMIN_USER_ID=None), HIDE.format(m=2, r=1)))
must('이의가 처리 전이어도 작성자 삭제로 닫음', seq(R, M, H1, "UPDATE PRM_REVIEW_MODERATION SET OBJECTION_AT='2026-12-26 12:00:00', OBJECTION_CN='x'", "UPDATE PRM_REVIEW_MODERATION SET MODERATION_STATUS_CD='CLOSED_BY_WRITER_DELETION', CLOSED_AT='2026-12-27 00:00:00'"))
must('글 제한과 사진 두 장의 제한이 함께 진행 중 (PM-430 A)', seq(R, M, H1, lambda x: mod(x, 2, 1, 2, REVIEW_MEDIA_ID=1), lambda x: mod(x, 3, 1, 3, REVIEW_MEDIA_ID=2)))
must('작성자가 뺀 사진과 같은 순서로 새 사진 (PM-425 A)', seq(R, lambda x: media(x, 1, 1, MEDIA_DISPLAY_STATUS_CD='REMOVED_BY_WRITER', FILE_DELETE_DUE_AT='2026-12-26 12:00:00'), lambda x: media(x, 2, 1, SORT_SN=1)))
must('숨긴 사진을 작성자가 뺌 (숨긴 기록은 남음)', seq(R, lambda x: media(x, 1, 1, MEDIA_DISPLAY_STATUS_CD='HIDDEN', HIDDEN_REASON_CD='ABUSIVE', HIDDEN_AT='2026-12-26 11:00:00'), "UPDATE PRM_REVIEW_MEDIA SET MEDIA_DISPLAY_STATUS_CD='REMOVED_BY_WRITER', FILE_DELETE_DUE_AT='2026-12-26 12:00:00'"))
must('배송 완료 취소로 숨김 (PM-427 A)', seq(R, lambda x: mod(x, 1, 1, MODERATION_TRIGGER_CD='DELIVERY_REVERTED', HIDDEN_REASON_CD='DELIVERY_REVERTED', HIDDEN_BY_ADMIN_USER_ID=None), H1))
must('잘못 뺀 도움돼요를 되살림', seq(R, lambda x: helpful(x, 1, 2, EXCLUSION_REASON_CD='CONCENTRATED', EXCLUDED_AT='2026-12-26 12:00:00'), "UPDATE PRM_REVIEW_HELPFUL SET EXCLUSION_RELEASED_AT='2026-12-27 00:00:00', EXCLUSION_RELEASED_BY_ADMIN_USER_ID=7"))
must('권리침해 가림을 닫으면서 신고 5명으로 다음 회차를 엶', seq(R, lambda x: mod(x, 1, 1, MODERATION_TRIGGER_CD='RIGHTS_REQUEST', HIDDEN_REASON_CD='RIGHTS_INFRINGEMENT_TEMP', HIDDEN_REASON_CN='x', RIGHTS_REQUEST_RECEIVED_AT='2026-12-26 10:30:00', TEMP_MEASURE_END_AT='2027-01-20 11:00:00'), H1,
    "UPDATE PRM_REVIEW_MODERATION SET MODERATION_STATUS_CD='REPUBLISHED', CLOSED_AT='2026-12-28 00:00:00'", lambda x: mod(x, 2, 1, 2, MODERATION_TRIGGER_CD='REPORT_ACCUMULATED', HIDDEN_REASON_CD='REPORT_ACCUMULATED', HIDDEN_BY_ADMIN_USER_ID=None, HIDDEN_AT='2026-12-28 00:00:00', REPORT_CNT=5), HIDE.format(m=2, r=1)))

print('막아야 하는 행')
must('이의가 처리 전인데 재게시로 닫음', seq(R, M, H1, "UPDATE PRM_REVIEW_MODERATION SET OBJECTION_AT='2026-12-26 12:00:00', OBJECTION_CN='x'", "UPDATE PRM_REVIEW_MODERATION SET MODERATION_STATUS_CD='REPUBLISHED', CLOSED_AT='2026-12-27 00:00:00'"), 'OBJECTION_PENDING')
must('이의가 처리 전인데 삭제 확정으로 닫음', seq(R, M, H1, "UPDATE PRM_REVIEW_MODERATION SET OBJECTION_AT='2026-12-26 12:00:00', OBJECTION_CN='x'", "UPDATE PRM_REVIEW_MODERATION SET MODERATION_STATUS_CD='DELETION_CONFIRMED', CLOSED_AT='2026-12-27 00:00:00'"), 'OBJECTION_PENDING')
must('숨김인데 노출 제한 없음', seq(R, "UPDATE PRM_REVIEW SET REVIEW_STATUS_CD='HIDDEN'"), 'CK_PRM_REVIEW_MODERATION')
must('숨긴 리뷰를 상태만 게시로', seq(R, M, H1, "UPDATE PRM_REVIEW SET REVIEW_STATUS_CD='PUBLISHED'"), 'CK_PRM_REVIEW_MODERATION')
must('파기 중을 상태만 게시로', seq(R, P1, "UPDATE PRM_REVIEW SET REVIEW_STATUS_CD='PUBLISHED'"), 'CK_PRM_REVIEW_PURGE_STARTED')
must('다른 리뷰의 노출 제한을 가리킴', seq(R, lambda x: review(x, 2), lambda x: mod(x, 1, 2), H1), FK_)
must('진행 중 제한 두 개', seq(R, M, lambda x: mod(x, 2, 1, 2)), 'UK_PRM_REVIEW_MODERATION_ACTIVE')
must('임시조치 31일', seq(R, lambda x: mod(x, 1, 1, MODERATION_TRIGGER_CD='RIGHTS_REQUEST', HIDDEN_REASON_CD='RIGHTS_INFRINGEMENT_TEMP', HIDDEN_REASON_CN='x', RIGHTS_REQUEST_RECEIVED_AT='2026-12-26 10:30:00', TEMP_MEASURE_END_AT='2027-01-26 11:00:00')), 'TEMP_MEASURE')
must('관리자 숨김인데 관리자 없음', seq(R, lambda x: mod(x, 1, 1, HIDDEN_BY_ADMIN_USER_ID=None)), 'HIDDEN_BY')
must('숨긴 관리자가 자기 판단을 심사', seq(R, M, "UPDATE PRM_REVIEW_MODERATION SET OBJECTION_AT='2026-12-26 12:00:00', OBJECTION_RESULT_CD='ACCEPTED', OBJECTION_PROCESSED_AT='2026-12-26 13:00:00', OBJECTION_PROCESSED_BY_ADMIN_USER_ID=7"), 'OBJECTION_OTHER_ADMIN')
must('같은 주문 상품에 리뷰 두 개', seq(R, lambda x: review(x, 2, ORDER_ITEM_ID=1)), 'ORDER_ITEM_ID')
must('같은 내용을 두 번 신고', seq(R, lambda x: report(x, 1, 1, 2), lambda x: report(x, 2, 1, 2)), 'UK_PRM_REVIEW_REPORT_ONCE')
must('같은 사진을 두 번 신고', seq(R, *[lambda x, i=i: report(x, i, 1, 2, REPORT_TARGET_CD='MEDIA', REVIEW_MEDIA_ID=1) for i in (1, 2)]), 'UK_PRM_REVIEW_REPORT_ONCE')
must('기각인데 처리 의견 없음', seq(R, lambda x: report(x, 1, 1, 2, REPORT_RESULT_CD='DISMISSED', PROCESSED_AT='2026-12-27 00:00:00')), 'PROCESSED')
must('별점 6', lambda x: review(x, 1, RATING_VAL=6), 'RATING_VAL')
must('본문 없는 게시 리뷰', lambda x: review(x, 1, REVIEW_BODY_CN=None), 'CONTENT_PURGE')
must('동의 번호 없이 작성자 체형 저장', seq(R, lambda x: ins(x, 'PRM_REVIEW_WRITER_SNAPSHOT', REVIEW_ID=1, COLOR_DISPLAY_NM='블랙', SIZE_DISPLAY_NM='M', HEIGHT_CM_VAL=163)), 'BODY_CONSENT')
must('영상인데 재생 시간 없음', seq(R, lambda x: media(x, 1, 1, MEDIA_KIND_CD='VIDEO', MIME_TYPE_VAL='video/mp4', VIDEO_THUMBNAIL_URL='b')), 'VIDEO')
must('노출 제한을 놓지 않고 지움', seq(R, M, H1, 'DELETE FROM PRM_REVIEW_MODERATION'), FK_)
must('리뷰가 달린 주문 상품을 지움 (지금의 10년 삭제)', seq(R, 'DELETE FROM ORD_ORDER_ITEM WHERE ORDER_ITEM_ID=1'), FK_)
must('게시 중인 사진과 같은 순서로 새 사진', seq(R, lambda x: media(x, 1, 1), lambda x: media(x, 2, 1, SORT_SN=1)), 'UK_PRM_REVIEW_MEDIA_SORT')
must('작성자가 뺀 사진인데 파일 삭제 예정이 없음', seq(R, lambda x: media(x, 1, 1, MEDIA_DISPLAY_STATUS_CD='REMOVED_BY_WRITER')), 'REMOVED')
must('사유 없이 사진을 숨김', seq(R, lambda x: media(x, 1, 1, MEDIA_DISPLAY_STATUS_CD='HIDDEN')), 'CK_PRM_REVIEW_MEDIA_HIDDEN')
must('WebP 사진', seq(R, lambda x: media(x, 1, 1, MIME_TYPE_VAL='image/webp')), 'MIME_TYPE_VAL')
must('같은 사진에 진행 중 제한 두 개', seq(R, *[lambda x, i=i: mod(x, i, 1, i, REVIEW_MEDIA_ID=1) for i in (1, 2)]), 'UK_PRM_REVIEW_MODERATION_ACTIVE')
must('권리침해 요청인데 접수 시각 없음', seq(R, lambda x: mod(x, 1, 1, MODERATION_TRIGGER_CD='RIGHTS_REQUEST', HIDDEN_REASON_CD='RIGHTS_INFRINGEMENT_TEMP', HIDDEN_REASON_CN='x', TEMP_MEASURE_END_AT='2027-01-20 11:00:00')), 'RIGHTS_REQUEST')
must('접수보다 먼저 신청인에게 알림', seq(R, lambda x: mod(x, 1, 1, RIGHTS_REQUEST_RECEIVED_AT='2026-12-26 10:30:00', RIGHTS_APPLICANT_NOTIFIED_AT='2026-12-26 10:00:00', MODERATION_TRIGGER_CD='RIGHTS_REQUEST', HIDDEN_REASON_CD='RIGHTS_INFRINGEMENT_TEMP', HIDDEN_REASON_CN='x', TEMP_MEASURE_END_AT='2027-01-20 11:00:00')), 'RIGHTS_REQUEST')
must('제외하지 않은 누름의 제외를 풂', seq(R, lambda x: helpful(x, 1, 2, EXCLUSION_RELEASED_AT='2026-12-27 00:00:00', EXCLUSION_RELEASED_BY_ADMIN_USER_ID=7)), 'EXCLUSION_RELEASED')

print('비교: 확정 원본의 내용 비움 식을 그대로 둘 때')
OLD = {'PRM_REVIEW_CONTENT_PURGE': "(REVIEW_STATUS_CD = 'DELETED_BY_WRITER') = (CONTENT_PURGE_DUE_AT IS NOT NULL) AND (CONTENT_PURGED_AT IS NULL OR CONTENT_PURGE_DUE_AT IS NOT NULL) AND (REVIEW_BODY_CN IS NULL) = (CONTENT_PURGED_AT IS NOT NULL)"}
for label, extra in (('그대로', ''), ('예정 일시를 함께 비움', ', CONTENT_PURGE_DUE_AT=NULL'), ('비움 두 일시를 함께 비움', ', CONTENT_PURGE_DUE_AT=NULL, CONTENT_PURGED_AT=NULL')):
    x = db(OLD); R(x); x.execute(WDEL); x.execute(EMPTY)
    try: x.execute(P1.replace(' WHERE', extra + ' WHERE')); print('  통과:', label); bad += 1
    except sqlite3.IntegrityError as e: print('  막힘:', label, '→', e); ok += 1
print(f'\n맞음 {ok}, 어긋남 {bad} (SQLite {sqlite3.sqlite_version})'); sys.exit(bool(bad))
