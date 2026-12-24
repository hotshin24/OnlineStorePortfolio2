# 상품평 먼저 열기 여섯 표의 CHECK를 두 길로 견준다 (23번, 모형). 방식은 check_diff.py와 같다.
#   길 1: rule_*. main 031ad985의 상품평먼저열기_칸표.md·상품평_확정표·준비 문서 4장과, "테이블 수준"이라고만 적힌 칸은 옛 설계 원본(rvw/data.py)의 문장을 읽고
#         V90의 CHECK와 17번의 위반 사례(neg_RVW.sql)를 보기 전에 썼다 (2026-12-25 07:50).
#   길 2: V90의 CHECK SQL을 SQLite로 셈한다. FK·UK·동시 처리·실제 MySQL은 보지 않는다.
# 견준 뒤 더한 것 세 가지: 답글 수정 일시(도구가 빠뜨린 칸), 사진의 숨김 사유와 일시의 짝, 처리 전 신고의 관리자. 뒤의 둘은 글에 없고 DB가 더 엄격한 곳이라 받아들임. 영상 형식은 V90에서 가져옴
# 사용: python3 check_rvw.py <V90__prm_review.sql>
import os, re, sys
sys.dont_write_bytecode = True; sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import check_diff as C
n, f, same, T1, T2, T3 = C.n, C.f, C.same, C.T1, C.T2, C.T3
load0 = C.load
def load():      # MySQL 문법 두 가지를 SQLite 것으로
    return {t: {k: re.sub(r'(\w+) \+ INTERVAL (\d+) DAY', r"datetime(\1, '+\2 day')", e).replace('<=>', ' IS ') for k, e in v.items()} for t, v in load0().items()}
C.load = load
ge = lambda a, b: a is None or (b is not None and a >= b)      # a가 있으면 b도 있고 b보다 이르지 않다
AT = [None, T1, T2, T3]; ID = [None, 1, 2]; YN = ['Y', 'N', 'X']; TX = [None, '글']
WHY = ['ABUSIVE', 'PERSONAL_INFO_EXPOSED', 'ADVERTISEMENT', 'UNRELATED', 'COPYRIGHT_PORTRAIT', 'REPORT_ACCUMULATED', 'ORDER_RETURNED', 'SANCTIONED', 'RIGHTS_INFRINGEMENT_TEMP', 'OTHER', 'DELIVERY_REVERTED']
CH = ['PC', 'MOBILE_WEB', 'APP']

def rule_review(r):
    bad = []; g = lambda c, ok: ok or bad.append(c); s = r['REVIEW_STATUS_CD']
    g('별점', 1 <= r['RATING_VAL'] <= 5); g('숨김·관리자 삭제 ⇔ 노출 제한', (s in ('HIDDEN', 'DELETED_BY_ADMIN')) == f(r['CURRENT_REVIEW_MODERATION_ID']))
    d, p = r['CONTENT_PURGE_DUE_AT'], r['CONTENT_PURGED_AT']
    g('비움 예정', (s != 'DELETED_BY_WRITER' or f(d)) and (n(d) or s in ('DELETED_BY_WRITER', 'PURGING'))); g('비움', n(p) or f(d)); g('본문', n(r['REVIEW_BODY_CN']) == f(p))
    g('파기 중', (s == 'PURGING') == f(r['PURGE_STARTED_AT'])); g('비식별', n(r['MEMBER_ID']) == f(r['WRITER_DEIDENTIFIED_AT']))
    g('답글', same(r['SELLER_REPLY_CN'], r['SELLER_REPLIED_BY_ADMIN_USER_ID'], r['SELLER_REPLIED_AT']) and (n(r['SELLER_REPLY_UPDATED_AT']) or f(r['SELLER_REPLIED_AT']))); g('베스트', same(r['BEST_SELECTED_AT'], r['BEST_SELECTED_BY_ADMIN_USER_ID']))
    g('대가', (r['COMPENSATION_TYPE_CD'] != 'NONE') == f(r['COMPENSATION_DISCLOSURE_DESC'])); g('Y/N', r['PHOTO_REVIEW_YN'] != 'X'); g('0 이상', min(r[c] for c in ('OPEN_REPORT_CNT', 'EDIT_CNT', 'HELPFUL_CNT', 'ROW_VER')) >= 0); return bad
REV = {'RATING_VAL': [0, 1, 5, 6], 'SIZE_FEEDBACK_CD': [None, 'SMALL', 'TRUE_TO_SIZE', 'LARGE'], 'REVIEW_BODY_CN': TX, 'PHOTO_REVIEW_YN': YN, 'REVIEW_STATUS_CD': ['PUBLISHED', 'HIDDEN', 'DELETED_BY_WRITER', 'DELETED_BY_ADMIN', 'PURGING'], 'CURRENT_REVIEW_MODERATION_ID': [None, 1],
       'OPEN_REPORT_CNT': [-1, 0, 5], 'CONTENT_PURGE_DUE_AT': [None, T2], 'CONTENT_PURGED_AT': [None, T3], 'PURGE_STARTED_AT': [None, T3], 'MEMBER_ID': [None, 1], 'WRITER_DEIDENTIFIED_AT': [None, T2], 'EDIT_CNT': [-1, 0, 1], 'HELPFUL_CNT': [-1, 0, 1], 'SELLER_REPLY_CN': TX,
       'SELLER_REPLIED_BY_ADMIN_USER_ID': [None, 7], 'SELLER_REPLIED_AT': [None, T2], 'SELLER_REPLY_UPDATED_AT': [None, T3], 'BEST_SELECTED_AT': [None, T2], 'BEST_SELECTED_BY_ADMIN_USER_ID': [None, 7], 'COMPENSATION_TYPE_CD': ['NONE', 'POINT', 'EXPERIENCE_GROUP', 'EMPLOYEE', 'OTHER'], 'COMPENSATION_DISCLOSURE_DESC': TX, 'ROW_VER': [-1, 0]}
r0 = dict({c: None for c in REV}, RATING_VAL=5, REVIEW_BODY_CN='글', PHOTO_REVIEW_YN='N', REVIEW_STATUS_CD='PUBLISHED', OPEN_REPORT_CNT=0, MEMBER_ID=1, EDIT_CNT=0, HELPFUL_CNT=0, COMPENSATION_TYPE_CD='NONE', ROW_VER=0)
r1 = dict(r0, REVIEW_STATUS_CD='DELETED_BY_WRITER', CONTENT_PURGE_DUE_AT=T2)
RB = [r0, dict(r0, REVIEW_STATUS_CD='HIDDEN', CURRENT_REVIEW_MODERATION_ID=1), r1, dict(r1, CONTENT_PURGED_AT=T3, REVIEW_BODY_CN=None), dict(r1, REVIEW_STATUS_CD='PURGING', PURGE_STARTED_AT=T3, CONTENT_PURGED_AT=T3, REVIEW_BODY_CN=None), dict(r0, REVIEW_STATUS_CD='PURGING', PURGE_STARTED_AT=T3),
      dict(r0, MEMBER_ID=None, WRITER_DEIDENTIFIED_AT=T2), dict(r0, SELLER_REPLY_CN='글', SELLER_REPLIED_BY_ADMIN_USER_ID=7, SELLER_REPLIED_AT=T2, BEST_SELECTED_AT=T2, BEST_SELECTED_BY_ADMIN_USER_ID=7, COMPENSATION_TYPE_CD='EMPLOYEE', COMPENSATION_DISCLOSURE_DESC='글')]

BODY = ['HEIGHT_CM_VAL', 'WEIGHT_KG_VAL', 'USUAL_TOP_SIZE_CD', 'USUAL_BOTTOM_SIZE_CD', 'USUAL_WAIST_SIZE_CD', 'USUAL_SHOE_SIZE_CD']
def rule_snap(r):
    bad = []; g = lambda c, ok: ok or bad.append(c); h, w = r['HEIGHT_CM_VAL'], r['WEIGHT_KG_VAL']; b = [r[c] for c in BODY]
    g('등급 짝', same(r['GRADE_ID'], r['GRADE_NM'])); g('키', h is None or 100 <= h <= 230); g('몸무게', w is None or 25 <= w <= 250)
    g('동의', n(*b) or r['WEARER_TYPE_CD'] != 'WRITER' or f(r['BODY_CONSENT_ID'])); g('파기 짝', same(r['BODY_INFORMATION_PURGED_AT'], r['BODY_INFORMATION_PURGE_REASON_CD'])); g('파기면 비움', n(r['BODY_INFORMATION_PURGED_AT']) or n(*b)); return bad
SNP = {'GRADE_ID': [None, 1], 'GRADE_NM': TX, 'WEARER_TYPE_CD': ['WRITER', 'OTHER_PERSON'], 'BODY_CONSENT_ID': [None, 1], 'HEIGHT_CM_VAL': [None, 99, 100, 230, 231], 'WEIGHT_KG_VAL': [None, 24, 25, 250, 251], **{c: [None, 'M'] for c in BODY[2:]},
       'BODY_INFORMATION_PURGED_AT': [None, T2], 'BODY_INFORMATION_PURGE_REASON_CD': [None, 'CONSENT_REVOKED', 'MEMBER_WITHDRAWN', 'DELETED_BY_WRITER']}
s0 = dict({c: None for c in SNP}, WEARER_TYPE_CD='WRITER'); s1 = dict(s0, GRADE_ID=1, GRADE_NM='글', BODY_CONSENT_ID=1, HEIGHT_CM_VAL=100, WEIGHT_KG_VAL=250, USUAL_TOP_SIZE_CD='M', USUAL_SHOE_SIZE_CD='M')
SB = [s0, s1, dict(s0, WEARER_TYPE_CD='OTHER_PERSON', HEIGHT_CM_VAL=230), dict(s0, BODY_INFORMATION_PURGED_AT=T2, BODY_INFORMATION_PURGE_REASON_CD='CONSENT_REVOKED'), dict(s0, BODY_CONSENT_ID=1, USUAL_WAIST_SIZE_CD='M')]

H0, H30, H31 = '2026-12-09 09:00:00', '2027-01-09 09:00:00', '2027-01-09 09:00:01'      # 숨김 T1(12-10 09:00)의 하루 전, 꼭 30일 뒤, 1초 넘김
def rule_mod(r):
    bad = []; g = lambda c, ok: ok or bad.append(c); t, w, s, h, a = (r[c] for c in ('MODERATION_TRIGGER_CD', 'HIDDEN_REASON_CD', 'MODERATION_STATUS_CD', 'HIDDEN_AT', 'HIDDEN_BY_ADMIN_USER_ID')); e, rec = r['TEMP_MEASURE_END_AT'], r['RIGHTS_REQUEST_RECEIVED_AT']
    g('회차', r['MODERATION_SN'] >= 1); g('상세', w not in ('OTHER', 'RIGHTS_INFRINGEMENT_TEMP') or f(r['HIDDEN_REASON_CN'])); g('숨긴 관리자', t not in ('ADMIN', 'RIGHTS_REQUEST') or f(a)); g('0 이상', r['REPORT_CNT'] >= 0 and r['ROW_VER'] >= 0)
    g('접수', (t != 'RIGHTS_REQUEST' or f(r['RIGHTS_REQUEST_INQUIRY_ID']) or f(rec)) and (n(rec) or rec <= h)); g('신청인 통지', ge(r['RIGHTS_APPLICANT_NOTIFIED_AT'], rec))
    g('임시조치', (w == 'RIGHTS_INFRINGEMENT_TEMP') == f(e) and (e is None or e <= (H30 if h == T1 else '2027-01-11 09:00:00')))
    o, res, pa, pb = r['OBJECTION_AT'], r['OBJECTION_RESULT_CD'], r['OBJECTION_PROCESSED_AT'], r['OBJECTION_PROCESSED_BY_ADMIN_USER_ID']
    g('이의', ge(o, h) and (n(r['OBJECTION_CN']) or f(o))); g('이의 결과', same(res, pa, pb) and (n(res) or f(o)) and (res != 'REJECTED' or f(r['OBJECTION_RESULT_CN']))); g('같은 사람', n(pb) or n(a) or pa is not None and pb != a or pb != a)
    g('종료', (s == 'ACTIVE') == n(r['CLOSED_AT'])); g('이의를 두고 끝냄', s not in ('REPUBLISHED', 'DELETION_CONFIRMED') or n(o) or f(res)); return bad
MOD = {'MODERATION_SN': [0, 1], 'MODERATION_TRIGGER_CD': ['REPORT_ACCUMULATED', 'AUTO_CHECK', 'ADMIN', 'RIGHTS_REQUEST', 'ORDER_RETURNED', 'SANCTIONED', 'DELIVERY_REVERTED'], 'HIDDEN_REASON_CD': WHY, 'HIDDEN_REASON_CN': TX, 'HIDDEN_AT': [T1, T2], 'HIDDEN_BY_ADMIN_USER_ID': [None, 7, 8], 'REPORT_CNT': [-1, 0, 5],
       'RIGHTS_REQUEST_INQUIRY_ID': [None, 1], 'RIGHTS_REQUEST_RECEIVED_AT': [None, H0, T1, T2, T3], 'RIGHTS_APPLICANT_NOTIFIED_AT': [None, H0, T1, T3], 'TEMP_MEASURE_END_AT': [None, T3, H30, H31], 'OBJECTION_AT': [None, H0, T1, T3], 'OBJECTION_CN': TX, 'OBJECTION_RESULT_CD': [None, 'ACCEPTED', 'REJECTED'], 'OBJECTION_RESULT_CN': TX,
       'OBJECTION_PROCESSED_AT': [None, T3], 'OBJECTION_PROCESSED_BY_ADMIN_USER_ID': [None, 7, 8], 'MODERATION_STATUS_CD': ['ACTIVE', 'REPUBLISHED', 'DELETION_CONFIRMED', 'CLOSED_BY_WRITER_DELETION', 'SUPERSEDED'], 'CLOSED_AT': [None, T3], 'ROW_VER': [-1, 0]}
m0 = dict({c: None for c in MOD}, MODERATION_SN=1, MODERATION_TRIGGER_CD='REPORT_ACCUMULATED', HIDDEN_REASON_CD='REPORT_ACCUMULATED', HIDDEN_AT=T1, REPORT_CNT=5, MODERATION_STATUS_CD='ACTIVE', ROW_VER=0)
m1 = dict(m0, MODERATION_TRIGGER_CD='ADMIN', HIDDEN_REASON_CD='ABUSIVE', HIDDEN_BY_ADMIN_USER_ID=7, OBJECTION_AT=T3, OBJECTION_CN='글'); m2 = dict(m1, OBJECTION_RESULT_CD='REJECTED', OBJECTION_RESULT_CN='글', OBJECTION_PROCESSED_AT=T3, OBJECTION_PROCESSED_BY_ADMIN_USER_ID=8)
m3 = dict(m0, MODERATION_TRIGGER_CD='RIGHTS_REQUEST', HIDDEN_REASON_CD='RIGHTS_INFRINGEMENT_TEMP', HIDDEN_REASON_CN='글', HIDDEN_BY_ADMIN_USER_ID=7, RIGHTS_REQUEST_RECEIVED_AT=H0, RIGHTS_APPLICANT_NOTIFIED_AT=T1, TEMP_MEASURE_END_AT=H30)
MB = [m0, m1, m2, m3, dict(m2, MODERATION_STATUS_CD='DELETION_CONFIRMED', CLOSED_AT=T3), dict(m0, MODERATION_STATUS_CD='REPUBLISHED', CLOSED_AT=T3), dict(m1, MODERATION_STATUS_CD='SUPERSEDED', CLOSED_AT=T3), dict(m0, HIDDEN_REASON_CD='OTHER', HIDDEN_REASON_CN='글')]

def rule_media(r):
    bad = []; g = lambda c, ok: ok or bad.append(c); v = r['MEDIA_KIND_CD'] == 'VIDEO'; s, w, h, d = r['MEDIA_DISPLAY_STATUS_CD'], r['HIDDEN_REASON_CD'], r['HIDDEN_AT'], r['VIDEO_DURATION_SECOND_VAL']; y, c1, c2 = r['MARKETING_USE_CONSENT_YN'], r['MARKETING_USE_CONSENTED_AT'], r['MARKETING_USE_REVOKED_AT']
    g('순서', r['SORT_SN'] >= 0); g('1 이상', min(r[c] for c in ('FILE_SIZE_BYTE_VAL', 'WIDTH_PIXEL_VAL', 'HEIGHT_PIXEL_VAL')) >= 1); g('형식', r['MIME_TYPE_VAL'] in (['video/mp4'] if v else ['image/jpeg', 'image/png'])); g('영상', v == f(d) and v == f(r['VIDEO_THUMBNAIL_URL']) and (d is None or d >= 1))
    g('검사', (r['SCAN_STATUS_CD'] == 'PENDING') == n(r['SCANNED_AT'])); g('동의', y != 'X' and (y != 'Y' or f(c1) and n(c2)) and ge(c2, c1)); g('숨김', f(w, h) if s == 'HIDDEN' else s == 'REMOVED_BY_WRITER' or n(w, h)); g('숨김 짝 (글에 없음)', same(w, h) and (n(r['HIDDEN_BY_ADMIN_USER_ID']) or f(h))); g('뺀 사진', s != 'REMOVED_BY_WRITER' or f(r['FILE_DELETE_DUE_AT'])); return bad
MED = {'SORT_SN': [-1, 0], 'MEDIA_KIND_CD': ['IMAGE', 'VIDEO'], 'FILE_SIZE_BYTE_VAL': [0, 1], 'MIME_TYPE_VAL': ['image/jpeg', 'image/png', 'image/webp', 'video/mp4', 'text/html'], 'WIDTH_PIXEL_VAL': [0, 1], 'HEIGHT_PIXEL_VAL': [0, 1], 'VIDEO_DURATION_SECOND_VAL': [None, 0, 1], 'VIDEO_THUMBNAIL_URL': [None, 'u'], 'SCAN_STATUS_CD': ['PENDING', 'PASSED', 'BLOCKED'],
       'SCANNED_AT': [None, T1], 'MARKETING_USE_CONSENT_YN': YN, 'MARKETING_USE_CONSENTED_AT': [None, T2], 'MARKETING_USE_REVOKED_AT': AT, 'MEDIA_DISPLAY_STATUS_CD': ['PUBLISHED', 'HIDDEN', 'REMOVED_BY_WRITER'], 'HIDDEN_REASON_CD': [None, *WHY], 'HIDDEN_BY_ADMIN_USER_ID': [None, 7], 'HIDDEN_AT': [None, T1], 'FILE_DELETE_DUE_AT': [None, T3]}
i0 = dict({c: None for c in MED}, SORT_SN=0, MEDIA_KIND_CD='IMAGE', FILE_SIZE_BYTE_VAL=1, MIME_TYPE_VAL='image/jpeg', WIDTH_PIXEL_VAL=1, HEIGHT_PIXEL_VAL=1, SCAN_STATUS_CD='PASSED', SCANNED_AT=T1, MARKETING_USE_CONSENT_YN='N', MEDIA_DISPLAY_STATUS_CD='PUBLISHED')
IB = [i0, dict(i0, SCAN_STATUS_CD='PENDING', SCANNED_AT=None), dict(i0, MARKETING_USE_CONSENT_YN='Y', MARKETING_USE_CONSENTED_AT=T2), dict(i0, MARKETING_USE_CONSENTED_AT=T2, MARKETING_USE_REVOKED_AT=T3), dict(i0, MEDIA_DISPLAY_STATUS_CD='HIDDEN', HIDDEN_REASON_CD='REPORT_ACCUMULATED', HIDDEN_AT=T1), dict(i0, MEDIA_DISPLAY_STATUS_CD='REMOVED_BY_WRITER', FILE_DELETE_DUE_AT=T3), dict(i0, MEDIA_KIND_CD='VIDEO', MIME_TYPE_VAL='video/mp4', VIDEO_DURATION_SECOND_VAL=1, VIDEO_THUMBNAIL_URL='u')]

def rule_report(r):
    bad = []; g = lambda c, ok: ok or bad.append(c); s, p = r['REPORT_RESULT_CD'], r['PROCESSED_AT']
    g('수정 횟수', r['REPORTED_EDIT_CNT'] >= 0); g('사진', (r['REPORT_TARGET_CD'] == 'MEDIA') == f(r['REVIEW_MEDIA_ID'])); g('처리', (s == 'PENDING') == n(p) and (n(r['PROCESSED_BY_ADMIN_USER_ID']) or f(p))); g('기각 까닭', s != 'DISMISSED' or f(r['PROCESS_COMMENT_CN'])); g('거짓', r['FALSE_REPORT_YN'] == 'N' or r['FALSE_REPORT_YN'] == 'Y' and s == 'DISMISSED'); g('통지', ge(r['REPORTER_NOTIFIED_AT'], p)); return bad
REP = {'REPORTED_EDIT_CNT': [-1, 0], 'REPORT_REASON_CD': WHY, 'REPORT_TARGET_CD': ['BODY', 'MEDIA', 'SELLER_REPLY'], 'REVIEW_MEDIA_ID': [None, 1], 'SALES_CHANNEL_CD': CH, 'REPORT_RESULT_CD': ['PENDING', 'ACCEPTED', 'DISMISSED'], 'REVIEW_MODERATION_ID': [None, 1], 'PROCESS_COMMENT_CN': TX, 'FALSE_REPORT_YN': YN, 'PROCESSED_AT': [None, T2], 'PROCESSED_BY_ADMIN_USER_ID': [None, 7], 'REPORTER_NOTIFIED_AT': AT}
p0 = dict({c: None for c in REP}, REPORTED_EDIT_CNT=0, REPORT_REASON_CD='ABUSIVE', REPORT_TARGET_CD='BODY', SALES_CHANNEL_CD='PC', REPORT_RESULT_CD='PENDING', FALSE_REPORT_YN='N'); p1 = dict(p0, REPORT_RESULT_CD='DISMISSED', PROCESS_COMMENT_CN='글', PROCESSED_AT=T2, PROCESSED_BY_ADMIN_USER_ID=7)
PB = [p0, dict(p0, REPORT_TARGET_CD='MEDIA', REVIEW_MEDIA_ID=1), p1, dict(p1, FALSE_REPORT_YN='Y', REPORTER_NOTIFIED_AT=T3), dict(p1, REPORT_RESULT_CD='ACCEPTED', PROCESS_COMMENT_CN=None, REVIEW_MODERATION_ID=1)]

def rule_help(r):
    bad = []; g = lambda c, ok: ok or bad.append(c); w, x, l = r['EXCLUSION_REASON_CD'], r['EXCLUDED_AT'], r['EXCLUSION_RELEASED_AT']
    g('Y/N', 'X' not in (r['HELPFUL_YN'], r['COUNT_APPLIED_YN'])); g('횟수', r['REACTION_CHANGE_CNT'] >= 1); g('제외 짝', same(w, x)); g('제외 관리자', (w == 'ADMIN_DECISION') == f(r['EXCLUDED_BY_ADMIN_USER_ID'])); g('해제', ge(l, x) and same(l, r['EXCLUSION_RELEASED_BY_ADMIN_USER_ID'])); return bad
HLP = {'HELPFUL_YN': YN, 'REACTION_CHANGE_CNT': [0, 1], 'SALES_CHANNEL_CD': CH, 'COUNT_APPLIED_YN': YN, 'COUNT_APPLIED_AT': [None, T1], 'EXCLUSION_REASON_CD': [None, 'CONCENTRATED', 'EXCESSIVE_REACTION', 'SANCTIONED_MEMBER', 'ADMIN_DECISION'], 'EXCLUDED_AT': [None, T2], 'EXCLUDED_BY_ADMIN_USER_ID': [None, 7], 'EXCLUSION_BATCH_RUN_ID': [None, 1], 'EXCLUSION_RELEASED_AT': AT, 'EXCLUSION_RELEASED_BY_ADMIN_USER_ID': [None, 7]}
h0 = dict({c: None for c in HLP}, HELPFUL_YN='Y', REACTION_CHANGE_CNT=1, SALES_CHANNEL_CD='APP', COUNT_APPLIED_YN='N'); h1 = dict(h0, EXCLUSION_REASON_CD='CONCENTRATED', EXCLUDED_AT=T2, EXCLUSION_BATCH_RUN_ID=1)
HB = [h0, h1, dict(h1, EXCLUSION_REASON_CD='ADMIN_DECISION', EXCLUDED_BY_ADMIN_USER_ID=7, EXCLUSION_BATCH_RUN_ID=None), dict(h1, EXCLUSION_RELEASED_AT=T3, EXCLUSION_RELEASED_BY_ADMIN_USER_ID=7)]

C.TABLES = [('PRM_REVIEW', rule_review, REV, RB), ('PRM_REVIEW_WRITER_SNAPSHOT', rule_snap, SNP, SB), ('PRM_REVIEW_MODERATION', rule_mod, MOD, MB), ('PRM_REVIEW_MEDIA', rule_media, MED, IB), ('PRM_REVIEW_REPORT', rule_report, REP, PB), ('PRM_REVIEW_HELPFUL', rule_help, HLP, HB)]
for _t, _r, _d, _b in C.TABLES:
    for _c in _d:
        if _c.endswith('_CD') and not _c.startswith('USUAL_'): _d[_c] = _d[_c] + [C.BADCODE]
if __name__ == '__main__': sys.exit(C.main())
