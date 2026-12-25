import os as _o2, sys as _s2; _s2.path.insert(0, _o2.path.join(_o2.path.dirname(_o2.path.abspath(__file__)), '..', 'util')); from shared_groups import SEED_NOTE
import sys, os, html, re
sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'cols'))
from data import CODES, TS, ID, SEED, SEED_EN
from order import PHASE, PHASE_COL, PHASE_VAL
_PH_RANK = {'1차': 0, '1차 (FK 2차)': 1, '1차 생성 (2차 사용)': 2, '1차 생성 (2차 사용, FK 2차)': 3, '1차 생성 (3차 사용)': 4, '2차': 5, '3차': 6, '4차': 7}
import phase_plan as _PP  # 차수 계획표: 1차가 아닌 테이블의 차수 (차수-1 B, 2026-12-20 공통코드도 정의서와 같게)
def vphase_all(cols, code):  # 코드 값의 자세한 차수: 그 값을 쓰는 회원 컬럼들의 차수 (C-226, 정의서 차수 칸은 1차~4차만)
    ps = {}
    for t, c in re.findall(r'`(MBR_[A-Z_]+)\.([A-Z_]+)`', cols):
        ps.setdefault(PHASE_VAL.get((t, c, code)) or PHASE_COL.get((t, c)) or _PP.tphase(t, PHASE), []).append(t)
    if not ps:  # 컬럼 대신 테이블만 적은 그룹(개인정보 보유 사유 = 회원 테이블)은 테이블 차수
        for t in re.findall(r'`(MBR_[A-Z_]+)`', cols): ps.setdefault(_PP.tphase(t, PHASE), []).append(t)
    if not ps: return '-'
    ks = sorted(ps, key=lambda x: _PH_RANK.get(x, 9))
    if len(ks) == 1: return ks[0]
    return '<br>'.join(f'{k}: ' + ', '.join(pn(t) for t in dict.fromkeys(ps[k])) for k in ks)  # 차수가 여럿이면 테이블을 함께 적는다
OUT = sys.argv[1]

def yn(p, ko, en, d, desc): return (p, ko, en, 'CHAR(1)', 'N', f"'{d}'", 'CK (Y/N)', desc)
SYS = [
 ('CREATED_BY_TYPE_CD','생성 행위자 유형 코드','Created By Actor Type Code','VARCHAR(20)','N','','CK (행위자 유형 6개)','규칙 1, 선행 결정 8.'),
 ('CREATED_BY','생성 행위자 식별 값','Created By Actor Identifier','VARCHAR(100)','N','','','Flyway 시드는 `BATCH` + 마이그레이션 버전 등 [확인 필요].'),
 ('CREATED_AT','행 생성 일시','Created At',TS,'N','CURRENT_TIMESTAMP(6)','',''),
 ('UPDATED_BY_TYPE_CD','최종 수정 행위자 유형 코드','Updated By Actor Type Code','VARCHAR(20)','Y','','CK (행위자 유형 6개)','수정 전에는 NULL (규칙 1).'),
 ('UPDATED_BY','최종 수정 행위자 식별 값','Updated By Actor Identifier','VARCHAR(100)','Y','','','수정 전에는 NULL (규칙 1).'),
 ('UPDATED_AT','행 최종 수정 일시','Updated At',TS,'Y','','','수정 전에는 NULL (규칙 1).'),
 ('DELETED_BY_TYPE_CD','삭제 행위자 유형 코드','Deleted By Actor Type Code','VARCHAR(20)','Y','','CK (행위자 유형 6개)','마스터 테이블이라 논리 삭제 (선행 결정 4).'),
 ('DELETED_BY','삭제 행위자 식별 값','Deleted By Actor Identifier','VARCHAR(100)','Y','','',''),
 ('DELETED_AT','논리 삭제 일시','Deleted At',TS,'Y','','','NULL이면 삭제되지 않은 행.'),
]
TABLES = [
 dict(t='SYS_CODE_GROUP', ko='공통코드 그룹', en='Common Code Group',
  desc='코드의 종류(그룹)를 정의하는 마스터. 그룹마다 1행. 그룹별로 ATTR1~5에 무엇을 담는지도 여기서 정의한다.',
  cols=[
   ('CODE_GROUP_ID','공통코드 그룹 고유 식별 번호','Common Code Group Unique Identifier',ID,'N','','PK','대리 PK `SEQ_CMM_CODE_GROUP` (선행 결정 1).'),
   ('CODE_GROUP_CD','공통코드 그룹 코드','Common Code Group Code','VARCHAR(50)','N','','UK','그룹을 구분하는 영문 코드. 예: `MEMBER_STATUS`. 재사용 금지 값 (선행 결정 4).'),
   ('CODE_GROUP_NM','공통코드 그룹 한글 이름','Common Code Group Korean Name','VARCHAR(100)','N','','','예: 회원 계정 상태.'),
   ('CODE_GROUP_ENGLISH_NM','공통코드 그룹 영문 이름','Common Code Group English Name','VARCHAR(200)','N','','','예: Member Account Status.'),
   ('OWNER_DOMAIN_CD','공통코드 그룹 소유 도메인 접두어','Owner Domain Prefix Code','VARCHAR(10)','N','','CK (도메인 접두어 10개, DG-7 C)','이 그룹을 주로 쓰는 도메인. 예: `MBR`. 여러 도메인이 함께 쓰면 `SYS` (DG-7 C, 전에는 `CMM`).'),
   yn('CHECK_CONSTRAINT_YN','업무 컬럼 CHECK 제약 적용 여부','Business Column Check Constraint Flag','N','Y면 이 그룹의 값을 업무 컬럼 CHECK 제약에도 나열한다 (규칙 4). 값을 추가하면 CHECK도 함께 바꿔야 한다.'),
   ('ATTR1_NM','추가 속성 1 의미','Additional Attribute 1 Meaning','VARCHAR(100)','Y','','','이 그룹에서 `SYS_CODE.ATTR1_VAL`이 뜻하는 것. 예: 최소 나이. NULL이면 쓰지 않음.'),
   ('ATTR2_NM','추가 속성 2 의미','Additional Attribute 2 Meaning','VARCHAR(100)','Y','','',''),
   ('ATTR3_NM','추가 속성 3 의미','Additional Attribute 3 Meaning','VARCHAR(100)','Y','','',''),
   ('ATTR4_NM','추가 속성 4 의미','Additional Attribute 4 Meaning','VARCHAR(100)','Y','','',''),
   ('ATTR5_NM','추가 속성 5 의미','Additional Attribute 5 Meaning','VARCHAR(100)','Y','','',''),
   ('CODE_GROUP_DESC','공통코드 그룹 설명','Common Code Group Description','VARCHAR(1000)','Y','','','용도와 쓰는 컬럼.'),
   yn('USE_YN','공통코드 그룹 사용 여부','Common Code Group In-Use Flag','Y','삭제와 별개 (선행 결정 4).'),
  ] + SYS,
  idx=['UK `UK_SYS_CODE_GROUP_CODE_GROUP_CD` (CODE_GROUP_CD)']),
 dict(t='SYS_CODE', ko='공통코드 값', en='Common Code Value',
  desc='그룹별 코드 값. 업무 테이블의 `_CD` 컬럼은 이 표의 `CODE_CD` 문자열을 그대로 저장하고 FK는 걸지 않는다 (코드 저장 방식 A, 2026-11-22).',
  cols=[
   ('CODE_ID','공통코드 값 고유 식별 번호','Common Code Value Unique Identifier',ID,'N','','PK','대리 PK `SEQ_CMM_CODE` (선행 결정 1). 업무 테이블은 이 값을 참조하지 않는다.'),
   ('CODE_GROUP_ID','소속 공통코드 그룹 식별 번호','Owning Common Code Group Identifier',ID,'N','','FK → `SYS_CODE_GROUP`, UK1',''),
   ('CODE_GROUP_CD','소속 공통코드 그룹 코드 (중복 저장)','Owning Common Code Group Code (Denormalized)','VARCHAR(50)','N','','','그룹 조인 없이 `WHERE CODE_GROUP_CD = ...`로 조회하려고 중복 저장. [확인 필요]'),
   ('CODE_CD','공통코드 값','Common Code Value','VARCHAR(50)','N','','UK1','업무 컬럼에 저장되는 문자열. 예: `ACTIVE`. 한 번 쓴 값은 바꾸거나 재사용하지 않는다 (코드 저장 방식 A의 단점 대응).'),
   ('CODE_NM','공통코드 한글 이름','Common Code Korean Name','VARCHAR(100)','N','','','화면 표시 이름. 예: 정상.'),
   ('CODE_ENGLISH_NM','공통코드 영문 이름','Common Code English Name','VARCHAR(200)','N','','','예: Active.'),
   ('CODE_DESC','공통코드 설명','Common Code Description','VARCHAR(1000)','Y','','',''),
   ('SORT_SN','공통코드 표시 정렬 순서','Common Code Display Sort Order','INT','N','','CK (>= 1)','그룹 안에서의 표시 순서.'),
   ('ATTR1_VAL','공통코드 추가 속성 1 값','Common Code Additional Attribute 1 Value','VARCHAR(200)','Y','','','의미는 그룹의 `ATTR1_NM`. 숫자도 문자로 저장. 결정 때 이름은 `ATTR1`이었으나 분류어 규칙(선행 결정 3)에 맞춰 `_VAL` 제안.'),
   ('ATTR2_VAL','공통코드 추가 속성 2 값','Common Code Additional Attribute 2 Value','VARCHAR(200)','Y','','',''),
   ('ATTR3_VAL','공통코드 추가 속성 3 값','Common Code Additional Attribute 3 Value','VARCHAR(200)','Y','','',''),
   ('ATTR4_VAL','공통코드 추가 속성 4 값','Common Code Additional Attribute 4 Value','VARCHAR(200)','Y','','',''),
   ('ATTR5_VAL','공통코드 추가 속성 5 값','Common Code Additional Attribute 5 Value','VARCHAR(200)','Y','','',''),
   yn('USE_YN','공통코드 사용 여부','Common Code In-Use Flag','Y','N이면 새로 고를 수 없지만, 이미 저장된 데이터는 그대로 표시한다.'),
  ] + SYS,
  idx=['UK `UK_SYS_CODE_CODE_GROUP_ID_CODE_CD` (CODE_GROUP_ID, CODE_CD)', 'IX `IX_SYS_CODE_CODE_GROUP_CD_SORT_SN` (CODE_GROUP_CD, SORT_SN)', 'CK (테이블 수준): `CODE_GROUP_CD`는 `CODE_GROUP_ID`의 그룹 코드와 같아야 함 (애플리케이션·Flyway 시드에서 보장) [확인 필요]']),
]

# ---- 회원 도메인 코드 그룹
# (그룹 코드, 한글, 영문, 쓰는 컬럼, CHECK, ATTR 의미 [], 값 [(코드, 한글, 영문, 설명, [attr...])], 비고)
import related as _rel
def _withrel(key, code, d):
    xs = _rel.items(key, code, lambda t, col: f'`{t}.{col}`')
    return d + '\x1e' + '\x1f'.join(xs) if xs else d
def from_codes(key): return [(v[0], v[1], v[2], _withrel(key, v[0], v[3]), []) for v in CODES[key]]
G = []
def add(gc, ko, en, cols, ck, attrs, vals, note=''): G.append((gc, ko, en, cols, ck, attrs, vals, note))
def from_seed(t, cc, cn, note):  # 마스터 테이블 초기 데이터에서 값을 읽는다 (C-224 재확인 A, 값 출처는 마스터 1곳)
    h = SEED[t][1]; ix = {x: n for n, x in enumerate(h)}
    return [(r[ix[cc]], r[ix[cn]], SEED_EN.get(t, {}).get(r[ix[cc]], r[ix[cc]].capitalize()), note if n == 0 else '', []) for n, r in enumerate(SEED[t][2])]
add('MEMBER_STATUS','회원 계정 상태','Member Account Status','`MBR_MEMBER.MEMBER_STATUS_CD`','Y',[],from_codes('MEMBER_STATUS_CD'),'10-1, 10-2')
add('MEMBER_TYPE','회원 혜택 유형','Member Benefit Type','`MBR_MEMBER.MEMBER_TYPE_CD`','Y',[],from_codes('MEMBER_TYPE_CD'),'11-3')
add('MEMBER_TAG','회원 마케팅 태그','Member Marketing Tag','`MBR_TAG.TAG_CD`','N',[],from_seed('MBR_TAG', 'TAG_CD', 'TAG_NM', '마스터 `MBR_TAG` 초기 데이터와 같은 값. 태그 행을 더하거나 바꾸면 애플리케이션이 같은 트랜잭션에서 고치고 매일 검증 배치가 대조한다 (C-224 재확인 A).'),'11-5 B, C-223 A, C-224 재확인 A')
add('GENDER','성별','Gender','`MBR_MEMBER_DETAIL.GENDER_CD`','Y',[],from_codes('GENDER_CD'),'37-4')
add('MOBILE_CARRIER','휴대폰 통신사','Mobile Carrier','`MBR_MEMBER_DETAIL.MOBILE_CARRIER_CD`','N',['모회선 통신사'],
    [(c0,k,e,dd,[{'SKT_MVNO':'SKT','KT_MVNO':'KT','LG_UPLUS_MVNO':'LG_UPLUS'}.get(c0,'')]) for c0,k,e,dd,_ in from_codes('MOBILE_CARRIER_CD')],
    '2026-11-22 컬럼 추가 결정. 본인인증 업체 결과 기준')
add('AGE_GROUP','5년 단위 연령대','Five-Year Age Group','`MBR_JOIN_ATTRIBUTION.JOIN_AGE_GROUP_CD`','N',['최소 나이','최대 나이'],
    [(c0,k,e,dd,[c0.split('_')[1], '' if c0.endswith('OVER') else c0.split('_')[2]]) for c0,k,e,dd,_ in from_codes('JOIN_AGE_GROUP_CD')],'25-2 변경, C-81. 가입 때 한 번 계산 (갱신 없음)')
add('SALES_CHANNEL','판매 채널','Sales Channel','`MBR_JOIN_ATTRIBUTION.JOIN_CHANNEL_CD`, `MBR_MEMBER_DETAIL.LAST_LOGIN_CHANNEL_CD`, `MBR_DEVICE_SESSION.SALES_CHANNEL_CD`, `MBR_CONSENT.SALES_CHANNEL_CD`, `MBR_WISHLIST_ITEM.WISHLIST_CHANNEL_CD`','Y',[],
    from_codes('LAST_LOGIN_CHANNEL_CD / JOIN_CHANNEL_CD / SALES_CHANNEL_CD'),'선행 10. 여러 도메인 공통 (소유 `SYS`)')
add('OPERATING_SYSTEM','기기 운영체제','Device Operating System','`MBR_JOIN_ATTRIBUTION.JOIN_OS_CD`, `MBR_DEVICE_SESSION.OS_CD`','N',[],
    [('IOS','iOS','iOS','',[]),('ANDROID','안드로이드','Android','',[]),('WINDOWS','윈도우','Windows','',[]),('MACOS','macOS','macOS','',[]),('OTHER','기타','Other','리눅스 등',[])],'선행 10. 여러 도메인 공통 (소유 `SYS`)')
add('LOGIN_TYPE','로그인 수단 유형','Login Method Type','`MBR_LOGIN_ACCOUNT.LOGIN_TYPE_CD`, `MBR_EXTERNAL_IDENTITY_LOG.LOGIN_TYPE_CD`, `MBR_JOIN_ATTRIBUTION.JOIN_LOGIN_TYPE_CD`','Y',[],from_codes('LOGIN_TYPE_CD / JOIN_LOGIN_TYPE_CD'),'2, 3-2')
add('DELIVERY_PLACE','수령 장소','Delivery Place','`MBR_DELIVERY_ADDRESS.DELIVERY_PLACE_CD`','Y',[],from_codes('DELIVERY_PLACE_CD'),'컬럼 검토 C-60')
add('ENTRANCE_ACCESS_METHOD','공동현관 출입 방법','Building Entrance Access Method','`MBR_DELIVERY_ADDRESS.ENTRANCE_ACCESS_METHOD_CD`','Y',[],from_codes('ENTRANCE_ACCESS_METHOD_CD'),'컬럼 검토 C-114 A (주문 OC-100 A와 같은 값)')
add('SOCIAL_ACCOUNT_EVENT_TYPE','소셜 로그인 이벤트 유형','Social Login Event Type','`MBR_EXTERNAL_IDENTITY_LOG.SOCIAL_ACCOUNT_EVENT_TYPE_CD`','Y',[],from_codes('SOCIAL_ACCOUNT_EVENT_TYPE_CD'),'컬럼 검토 C-52')
add('LEGAL_GUARDIAN_RELATION','법정대리인 관계','Legal Guardian Relation','`MBR_LEGAL_GUARDIAN_CONSENT.LEGAL_GUARDIAN_RELATION_CD`','Y',[],from_codes('LEGAL_GUARDIAN_RELATION_CD'),'컬럼 검토 C-87')
add('LEGAL_GUARDIAN_CONSENT_END_REASON','법정대리인 동의 종료 사유','Legal Guardian Consent End Reason','`MBR_LEGAL_GUARDIAN_CONSENT.CONSENT_END_REASON_CD`','Y',[],from_codes('CONSENT_END_REASON_CD'),'컬럼 검토 C-88')
add('SOCIAL_ACCOUNT_EVENT_RESULT','소셜 로그인 이벤트 결과','Social Login Event Result','`MBR_EXTERNAL_IDENTITY_LOG.SOCIAL_ACCOUNT_EVENT_RESULT_CD`','Y',[],from_codes('SOCIAL_ACCOUNT_EVENT_RESULT_CD'),'컬럼 검토 C-52')
add('REFRESH_TOKEN_REVOCATION_REASON','리프레시 토큰 폐기 사유','Refresh Token Revocation Reason','`MBR_DEVICE_SESSION.REFRESH_TOKEN_REVOCATION_REASON_CD`','Y',[],from_codes('REFRESH_TOKEN_REVOCATION_REASON_CD'),'7-3')
add('EXTERNAL_IDENTITY_LOG_TYPE','외부 인증 연동 유형','External Authentication Type','`MBR_EXTERNAL_IDENTITY_LOG.EXTERNAL_IDENTITY_LOG_TYPE_CD`','Y',[],from_codes('EXTERNAL_IDENTITY_LOG_TYPE_CD'),'컬럼 검토 C-193 B, C-197 A')
add('DEVICE_SESSION_TYPE','기기·세션 행 유형','Device Session Row Type','`MBR_DEVICE_SESSION.DEVICE_SESSION_TYPE_CD`, `MBR_DEVICE_SESSION.PARENT_DEVICE_SESSION_TYPE_CD`','Y',[],from_codes('DEVICE_SESSION_TYPE_CD'),'컬럼 검토 C-205 A, C-207 A')
add('WISHLIST_SOURCE','찜 등록 화면','Wishlist Source Screen','`MBR_WISHLIST_ITEM.WISHLIST_SOURCE_CD`','Y',[],from_codes('WISHLIST_SOURCE_CD'),'컬럼 검토 C-214 A')
add('RESTOCK_REQUEST_SOURCE','재입고 알림 신청 경로','Restock Notification Request Source','`MBR_PRODUCT_NOTIFICATION_REQUEST.REQUEST_SOURCE_CD`','Y',[],from_codes('REQUEST_SOURCE_CD'),'주문 OC-51 B')
add('PRODUCT_NOTIFICATION_REQUEST_TYPE','상품 알림 신청 유형','Product Notification Request Type','`MBR_PRODUCT_NOTIFICATION_REQUEST.NOTIFICATION_REQUEST_TYPE_CD`','Y',[],from_codes('NOTIFICATION_REQUEST_TYPE_CD'),'C-402 A')
add('PRODUCT_NOTIFICATION_REQUEST_STATUS','상품 알림 신청 처리 상태','Product Notification Request Status','`MBR_PRODUCT_NOTIFICATION_REQUEST.REQUEST_STATUS_CD`','Y',[],from_codes('REQUEST_STATUS_CD'),'C-402 A')
add('IDENTITY_VERIFICATION_PURPOSE','본인인증 요청 목적','Identity Verification Purpose','`MBR_EXTERNAL_IDENTITY_LOG.VERIFICATION_PURPOSE_CD`','Y',[],from_codes('VERIFICATION_PURPOSE_CD'),'4-2, 30')
add('IDENTITY_VERIFICATION_METHOD','본인인증 수단','Identity Verification Method','`MBR_EXTERNAL_IDENTITY_LOG.VERIFICATION_METHOD_CD`','Y',[],from_codes('VERIFICATION_METHOD_CD'),'선행 13-2')
add('IDENTITY_VERIFICATION_RESULT','본인인증 결과','Identity Verification Result','`MBR_EXTERNAL_IDENTITY_LOG.VERIFICATION_RESULT_CD`','Y',[],from_codes('VERIFICATION_RESULT_CD'),'')
add('QUALIFICATION_TYPE','특수 자격 유형','Special Qualification Type','`MBR_MEMBER_ELIGIBILITY.QUALIFICATION_APPLICATION_TYPE_CD`','Y',[],from_codes('QUALIFICATION_APPLICATION_TYPE_CD'),'32-2')
add('INFLUENCER_SNS_CHANNEL','인플루언서 SNS 채널','Influencer SNS Channel','`MBR_MEMBER_ELIGIBILITY.INFLUENCER_SNS_CHANNEL_CD`','Y',[],from_codes('INFLUENCER_SNS_CHANNEL_CD'),'컬럼 검토 C-40')
add('QUALIFICATION_APPROVAL_STATUS','특수 자격 승인 상태','Special Qualification Approval Status','`MBR_MEMBER_ELIGIBILITY.QUALIFICATION_APPROVAL_STATUS_CD`','Y',[],from_codes('QUALIFICATION_APPROVAL_STATUS_CD'),'32-2')
add('MEMBER_GRADE','회원 등급','Member Grade','`MBR_GRADE.GRADE_CD`','N',[],from_seed('MBR_GRADE', 'GRADE_CD', 'GRADE_NM', '마스터 `MBR_GRADE` 초기 데이터와 같은 값. 등급 행을 더하거나 바꾸면 애플리케이션이 같은 트랜잭션에서 고치고 매일 검증 배치가 대조한다 (C-224 재확인 A).'),'35-1, C-221 A, C-224 재확인 A')
add('MEMBER_GRADE_CHANGE_REASON','등급 변경 사유','Grade Change Reason','`MBR_MEMBER_GRADE_CHANGE_HIST.CHANGE_REASON_CD`','Y',[],from_codes('CHANGE_REASON_CD (등급 이력)'),'35-4, 35-5')
add('SANCTION_RESTRICTION_TYPE','제재 제한 기능','Sanction Restricted Function','`MBR_SANCTION.RESTRICTION_TYPE_CD`','Y',['회원 캐시 컬럼'],
    [(c,k,e,d,[col]) for (c,k,e,d,_),col in zip(from_codes('RESTRICTION_TYPE_CD'),['ORDER_RESTRICTED_YN','COUPON_POINT_RESTRICTED_YN','REVIEW_RESTRICTED_YN','PAYMENT_RESTRICTED_YN','INQUIRY_RESTRICTED_YN','MEMBER_STATUS_CD'])],'12-2 (반품·교환 제외). 전체 정지 추가 [확정 2026-11-22]')
add('SANCTION_REASON','제재 사유','Sanction Reason','`MBR_SANCTION.SANCTION_REASON_CD`','N',[],
    [('RETURN_ABUSE','반품 남용','Return Abuse','12-4 후보 확정',[]),('PAYMENT_FAILURE_REPEATED','결제 연속 실패','Repeated Payment Failure','46-2 자동 제한 (처리자 SYSTEM)',[]),
     ('PAYMENT_FRAUD','부정 결제','Payment Fraud','',[]),('COUPON_POINT_ABUSE','쿠폰·적립금 부정 사용','Coupon and Point Abuse','',[]),
     ('REVIEW_ABUSE','리뷰 부정 작성','Review Abuse','광고성·허위 리뷰',[]),('ABUSIVE_INQUIRY','고객센터 악성 문의','Abusive Inquiry','',[]),('OTHER','기타','Other','메모 필수',[])],'[제안: 값은 결정 항목 아님]')
add('EMPLOYEE_LIMIT_STATUS','임직원 할인 한도 상태','Employee Discount Limit Status','`MBR_EMPLOYEE_ANNUAL_DISCOUNT_LIMIT.LIMIT_STATUS_CD`','Y',[],from_codes('LIMIT_STATUS_CD'),'컬럼 검토 C-312 A')
add('EMPLOYEE_LIMIT_ADJUST_REASON','임직원 할인 한도 조정 사유','Employee Discount Limit Adjustment Reason','`MBR_EMPLOYEE_ANNUAL_DISCOUNT_LIMIT.LIMIT_ADJUST_REASON_CD`','Y',[],from_codes('LIMIT_ADJUST_REASON_CD'),'컬럼 검토 C-312 A')
add('SANCTION_SOURCE','제재 경로','Sanction Source','`MBR_SANCTION.SANCTION_SOURCE_CD`','Y',[],from_codes('SANCTION_SOURCE_CD'),'컬럼 검토 C-314 A')
add('SANCTION_STATUS','제재 상태','Sanction Status','`MBR_SANCTION.SANCTION_STATUS_CD`','Y',[],from_codes('SANCTION_STATUS_CD'),'컬럼 검토 C-314 A')
add('SANCTION_EVIDENCE_TARGET_TYPE','제재 근거 대상 유형','Sanction Evidence Target Type','`MBR_SANCTION.EVIDENCE_TARGET_TYPE_CD`','Y',[],from_codes('EVIDENCE_TARGET_TYPE_CD'),'컬럼 검토 C-314 A')
add('SANCTION_APPEAL_RESULT','제재 이의제기 결과','Sanction Appeal Result','`MBR_SANCTION.APPEAL_RESULT_CD`','Y',[],from_codes('APPEAL_RESULT_CD'),'컬럼 검토 C-314 A')
add('SANCTION_RELEASE_REASON','제재 조기 해제 사유','Sanction Early Release Reason','`MBR_SANCTION.RELEASE_REASON_CD`','Y',[],from_codes('RELEASE_REASON_CD'),'컬럼 검토 C-314 A')
add('CONSENT_ITEM','동의 항목','Consent Item','`MBR_CONSENT.CONSENT_ITEM_CD`','Y',['필수 여부'],
    [(c,k,e,d,['Y' if d.split('\x1e')[0]=='필수' else 'N']) for c,k,e,d,_ in from_codes('CONSENT_ITEM_CD')],'17-3, 38-10, 43-3, 법률 L7-1, L9-1, L9 후속')
add('CONSENT_PATH','동의 경로','Consent Path','`MBR_CONSENT.CONSENT_PATH_CD`','Y',[],from_codes('CONSENT_PATH_CD'),'17-2')
add('BODY_REVIEW_DISCLOSURE','리뷰 체형 공개 범위','Review Body Information Disclosure','`MBR_MEMBER_SETTING.BODY_REVIEW_DISCLOSURE_CD`','Y',[],from_codes('BODY_REVIEW_DISCLOSURE_CD'),'24-8')
add('TOP_SIZE','상의 사이즈','Top Size','`MBR_MEMBER_SETTING.USUAL_TOP_SIZE_CD`, 상품 `PRD_SKU.SIZE_CD` 등 (사이즈 체계 TOP_SIZE)','N',['회원 선택 가능 여부','고객 표시 표기'],[(s,s,s,'' if s not in ('XXS','3XL') else '상품 전용 (R-7 C)',['Y' if s not in ('XXS','3XL') else 'N', s]) for s in ['XXS','XS','S','M','L','XL','XXL','3XL']],'24-9-3, 상품 컬럼 검토 PC-14 A, R-7 C, 컬럼 검토 C-252 A·C-278 C')
add('BOTTOM_SIZE','하의 사이즈','Bottom Size','`MBR_MEMBER_SETTING.USUAL_BOTTOM_SIZE_CD`, 상품 `PRD_SKU.SIZE_CD` 등 (사이즈 체계 BOTTOM_SIZE)','N',['회원 선택 가능 여부','고객 표시 표기'],[(s,s,s,'' if s not in ('XXS','3XL') else '상품 전용 (R-7 C)',['Y' if s not in ('XXS','3XL') else 'N', s]) for s in ['XXS','XS','S','M','L','XL','XXL','3XL']],'24-9-3, 상품 컬럼 검토 PC-14 A, R-7 C, 컬럼 검토 C-252 A·C-278 C')
add('WAIST_SIZE','허리 사이즈 (인치)','Waist Size (Inch)','`MBR_MEMBER_SETTING.USUAL_WAIST_SIZE_CD`, 상품 `PRD_SKU.SIZE_CD` 등 (사이즈 체계 WAIST_SIZE)','N',['인치 값','회원 선택 가능 여부','고객 표시 표기'],[(f'W{n}',f'{n}인치',f'{n} Inch','' if n<=40 else '상품 전용 (R-7 C)',[str(n),'Y' if n<=40 else 'N',str(n)]) for n in range(24,45)],'24-9-3, 상품 컬럼 검토 PC-14 A, R-7 C, 컬럼 검토 C-252 A·C-278 C')
add('SHOE_SIZE','신발 사이즈 (mm)','Shoe Size (Millimeter)','`MBR_MEMBER_SETTING.USUAL_SHOE_SIZE_CD`, 상품 `PRD_SKU.SIZE_CD` 등 (사이즈 체계 SHOE_SIZE)','N',['mm 값','회원 선택 가능 여부','고객 표시 표기'],[(f'S{n}',f'{n}mm',f'{n} mm','' if 220<=n<=300 else '상품 전용 (R-7 C)',[str(n),'Y' if 220<=n<=300 else 'N',str(n)]) for n in range(210,311,5)],'24-9-3, 상품 컬럼 검토 PC-14 A, R-7 C, 컬럼 검토 C-252 A·C-278 C')
add('PREFERENCE_DIMENSION','취향 차원','Preference Dimension','`MBR_PREFERENCE.PREFERENCE_DIMENSION_CD`','Y',['대상 코드 그룹'],
    [('CATEGORY','카테고리','Category','`CATEGORY_ID` 사용',['']),('STYLE_MOOD','스타일 무드','Style Mood','',['STYLE_MOOD']),('FIT','핏','Fit','',['FIT']),('PRICE_RANGE','가격대','Price Range','',['PRICE_RANGE']),('COLOR_FAMILY','컬러 계열','Color Family','`TARGET_CD` 사용',['COLOR_FAMILY'])],'C-404 B')
G[-1] = G[-1][:6] + ([(v[0], v[1], v[2], _withrel('PREFERENCE_DIMENSION_CD', v[0], v[3]) if v[0] in ('CATEGORY', 'COLOR_FAMILY') else v[3], v[4]) for v in G[-1][6]],) + G[-1][7:]
add('STYLE_MOOD','스타일 무드','Style Mood','`MBR_PREFERENCE.TARGET_CD` (차원 STYLE_MOOD), 상품 `PRD_STYLE_CONTENT.STYLE_MOOD_CD`·`SECONDARY_STYLE_MOOD_CD`, `PRD_BRAND.DEFAULT_STYLE_MOOD_CD` (CHECK)','N',[],
    [('MINIMAL','미니멀','Minimal','',[]),('CASUAL','캐주얼','Casual','',[]),('STREET','스트릿','Street','',[]),('OFFICE','오피스','Office','',[]),('CLASSIC','클래식','Classic','',[]),('SPORTY','스포티','Sporty','',[])],'38-1 예시 값 기반. 회원·상품 공용, 상품 컬럼 검토 PC-99 A로 6개 확정')
add('FIT','핏','Fit','`MBR_PREFERENCE.TARGET_CD` (차원 FIT), 상품 `PRD_STYLE_CONTENT.FIT_CD` (CHECK)','Y',['부위'],
    [('TOP_SLIM','상의 슬림','Top Slim','',['TOP']),('TOP_REGULAR','상의 레귤러','Top Regular','',['TOP']),('TOP_OVERSIZED','상의 오버','Top Oversized','',['TOP']),
     ('BOTTOM_SLIM','하의 슬림','Bottom Slim','',['BOTTOM']),('BOTTOM_REGULAR','하의 레귤러','Bottom Regular','',['BOTTOM']),('BOTTOM_WIDE','하의 와이드','Bottom Wide','',['BOTTOM'])],'38-1 (상의·하의 따로)')
add('PRICE_RANGE','가격대','Price Range','`MBR_PREFERENCE.TARGET_CD` (차원 PRICE_RANGE)','N',['최소 금액','최대 금액'],
    [('UNDER_50000','5만 원 미만','Under 50,000 KRW','',['0','49999']),('FROM_50000_TO_99999','5만~10만 원','50,000 to 99,999 KRW','',['50000','99999']),
     ('FROM_100000_TO_199999','10만~20만 원','100,000 to 199,999 KRW','',['100000','199999']),('OVER_200000','20만 원 이상','200,000 KRW and Over','',['200000',''])],'38-1')
add('MEMBER_TAG_TYPE','회원 태그 유형','Member Tag Type','`MBR_TAG.TAG_TYPE_CD`','Y',[],from_codes('TAG_TYPE_CD'),'컬럼 검토 C-401 A')
add('MEMBER_TAG_ASSIGNMENT_METHOD','회원 태그 부여 방식','Member Tag Assignment Method','`MBR_TAG.TAG_ASSIGNMENT_METHOD_CD`, `MBR_MEMBER_TAG.TAG_ASSIGNMENT_METHOD_CD`','Y',[],from_codes('TAG_ASSIGNMENT_METHOD_CD'),'컬럼 검토 C-401 A')
add('MEMBER_TAG_RELEASE_REASON','회원 태그 해제 사유','Member Tag Release Reason','`MBR_MEMBER_TAG.TAG_RELEASE_REASON_CD`','Y',[],from_codes('TAG_RELEASE_REASON_CD'),'컬럼 검토 C-401 A')
add('PREFERENCE_SOURCE','선호 출처','Preference Source','`MBR_PREFERENCE.PREFERENCE_SOURCE_CD`','Y',['고정 점수'],
    [('EXPLICIT','직접 고름','Explicit','',['']),('INFERRED','구매로 계산','Inferred','',[''])],'38-2, 38-7, C-404 B')
G[-1] = G[-1][:6] + ([(v[0], v[1], v[2], _withrel('PREFERENCE_SOURCE_CD', v[0], v[3]), v[4]) for v in G[-1][6]],) + G[-1][7:]
add('PREFERENCE_BEHAVIOR_WEIGHT','선호 추론 행동 가중치','Preference Behavior Weight','선호 추론 로직 (컬럼 없음)','N',['가중치'],
    [('VIEW','조회','View','',['1']),('WISHLIST','위시 추가','Wishlist','',['3']),('CART','장바구니 담기','Cart','',['4']),('PURCHASE_CONFIRMED','구매 확정','Purchase Confirmed','',['10']),('RETURN','반품 (사이즈 외 사유)','Return','점수는 0 아래로 내려가지 않음 (38-4)',['-5'])],'38-3. 가중치는 결정 당시 예시 값')
add('PROFILE_IMAGE_INSPECTION_STATUS','프로필 이미지 검수 상태','Profile Image Inspection Status','`MBR_PROFILE_IMAGE.INSPECTION_STATUS_CD`','Y',[],from_codes('INSPECTION_STATUS_CD'),'37-3')
add('MEMBER_WITHDRAWAL_REASON','탈퇴 사유','Withdrawal Reason','`MBR_MEMBER.WITHDRAWAL_REASON_CD`','N',[],
    [('LOW_USAGE','이용 빈도 낮음','Low Usage','',[]),
     ('PRICE_BENEFIT_DISSATISFACTION','가격·혜택 불만','Price and Benefit Dissatisfaction','가격이 높거나 할인·쿠폰·적립 혜택이 부족함 (C-153 B)',[]),
     ('PRODUCT_DISSATISFACTION','상품 품질 불만','Product Quality Dissatisfaction','소재·마감·내구성 등 품질 (C-153 B로 이름을 좁힘, 사이즈·핏은 따로)',[]),
     ('SIZE_FIT_DISSATISFACTION','사이즈·핏 불만','Size and Fit Dissatisfaction','맞는 사이즈가 없거나 착용감이 기대와 다름 (C-153 B)',[]),
     ('PRODUCT_ASSORTMENT_LACK','원하는 상품 없음','Lack of Desired Products','찾는 스타일·복종이 없음 (C-153 B)',[]),
     ('DELIVERY_DISSATISFACTION','배송 불만','Delivery Dissatisfaction','',[]),
     ('RETURN_REFUND_DISSATISFACTION','교환·반품·환불 불만','Exchange, Return and Refund Dissatisfaction','회수·교환 처리, 환불 지연 등 (C-153 B)',[]),
     ('SERVICE_DISSATISFACTION','고객센터 불만','Customer Service Dissatisfaction','상담 응대 (C-153 B로 이름을 좁힘)',[]),
     ('APP_WEB_INCONVENIENCE','앱·사이트 이용 불편','App and Website Inconvenience','검색·탐색, 화면 오류·속도, 주문서·결제 과정의 불편 (C-153 B)',[]),
     ('SWITCH_TO_OTHER_MALL','다른 쇼핑몰 이용','Switched to Another Store','(C-153 B)',[]),
     ('PRIVACY_CONCERN','개인정보 우려','Privacy Concern','',[]),('TOO_MANY_NOTIFICATIONS','알림이 너무 많음','Too Many Notifications','',[]),
     ('REJOIN_PLANNED','재가입 예정','Rejoin Planned','',[]),('OTHER','기타','Other','기타 내용 필수 입력, 탈퇴 확정 때 내용 파기 (C-132 A)',[]),
     ('ADMIN_TERMS_VIOLATION','직권: 약관 중대 위반','Administrative: Serious Terms Violation','직권 탈퇴 전용 (C-131 A)',[]),('ADMIN_FRAUD','직권: 부정 이용 확정','Administrative: Confirmed Fraud','직권 탈퇴 전용 (C-131 A)',[]),('ADMIN_IDENTITY_MISUSE','직권: 명의도용 확인','Administrative: Confirmed Identity Misuse','직권 탈퇴 전용. 피해자의 CI라 재가입 판별 해시를 남기지 않고 재가입 제한 없음 (C-150 A)',[])],
    '본인 사유 14개는 컬럼 검토 C-153 B(정렬은 표 순서), 컬럼과 직권 사유 3개는 C-131~C-133, C-150. 직권 사유 세분은 2차 제재 때(C-155 A). 값 목록은 CHECK에 열거하지 않는다(C-156 A)')
add('MEMBER_WITHDRAWAL_TYPE','탈퇴 개시 구분','Withdrawal Initiation Type','`MBR_MEMBER.WITHDRAWAL_TYPE_CD`','Y',[],from_codes('WITHDRAWAL_TYPE_CD'),'컬럼 검토 C-131 A, C-142 A, C-149 A, C-151 A')
add('ANALYTICS_DATA_DELETION_STATUS','외부 분석 데이터 삭제 처리 상태','External Analytics Data Deletion Status','`MBR_MEMBER.ANALYTICS_DATA_DELETION_STATUS_CD`','Y',[],from_codes('ANALYTICS_DATA_DELETION_STATUS_CD'),'컬럼 검토 C-135 A, 법률 L1-3')
add('PAYMENT_METHOD','결제 수단','Payment Method','`MBR_MEMBER_DETAIL.LAST_PAYMENT_METHOD_CD`, `MBR_SAVED_PAYMENT_METHOD.PAYMENT_METHOD_CD`. 값 목록은 결제 `PAY_PAYMENT.PAYMENT_METHOD_CD`(결제결정 1-4 A)와 같고, 결제 도메인이 이 그룹을 재사용한다 (C-225 B)','Y',[],from_codes('LAST_PAYMENT_METHOD_CD / PAYMENT_METHOD_CD'),'결제결정 1-4 A, C-220 A, C-225 B')
add('SAVED_PAYMENT_METHOD_STATUS','저장 결제수단 상태','Saved Payment Method Status','`MBR_SAVED_PAYMENT_METHOD.SAVED_PAYMENT_METHOD_STATUS_CD`','Y',[],from_codes('SAVED_PAYMENT_METHOD_STATUS_CD'),'47-1')
add('BANK','은행 (금융결제원 표준 코드)','Bank (KFTC Standard Code)','`MBR_MEMBER_SETTING.REFUND_BANK_CD`','N',[],
    [(c,k,e,'',[]) for c,k,e in [('002','KDB산업은행','KDB'),('003','IBK기업은행','IBK'),('004','KB국민은행','KB Kookmin'),('007','수협은행','Suhyup'),('011','NH농협은행','NH Nonghyup'),
     ('020','우리은행','Woori'),('023','SC제일은행','SC First'),('027','한국씨티은행','Citibank Korea'),('031','iM뱅크','iM Bank'),('032','부산은행','Busan'),('034','광주은행','Gwangju'),
     ('035','제주은행','Jeju'),('037','전북은행','Jeonbuk'),('039','경남은행','Kyongnam'),('045','새마을금고','MG Saemaul'),('048','신협','Shinhyup'),('071','우체국','Korea Post'),
     ('081','하나은행','Hana'),('088','신한은행','Shinhan'),('089','케이뱅크','K Bank'),('090','카카오뱅크','Kakao Bank'),('092','토스뱅크','Toss Bank')]],'43-1. 코드는 금융결제원 3자리 은행 코드 [확인 필요: 최신 목록 대조]')
add('CARD_COMPANY','카드사','Card Company','`MBR_SAVED_PAYMENT_METHOD.CARD_COMPANY_CD`','N',['PG별 카드사 코드 매핑'],
    [(c,k,e,'',['']) for c,k,e in [('SHINHAN','신한카드','Shinhan Card'),('SAMSUNG','삼성카드','Samsung Card'),('KB_KOOKMIN','KB국민카드','KB Kookmin Card'),('HYUNDAI','현대카드','Hyundai Card'),
     ('LOTTE','롯데카드','Lotte Card'),('HANA','하나카드','Hana Card'),('WOORI','우리카드','Woori Card'),('BC','BC카드','BC Card'),('NH_NONGHYUP','NH농협카드','NH Nonghyup Card'),('OTHER','기타','Other')]],'40-2. 카드사 코드는 PG마다 달라 자체 코드 + 매핑 [확인 필요: 매핑 위치는 결제 도메인]')
add('REFUND_ACCOUNT_VERIFICATION_RESULT','환불 계좌 인증 결과','Refund Account Verification Result','`MBR_MEMBER_SETTING.REFUND_ACCOUNT_VERIFICATION_RESULT_CD`','Y',[],from_codes('REFUND_ACCOUNT_VERIFICATION_RESULT_CD'),'43-2')
add('CASH_RECEIPT_PURPOSE','현금영수증 발급 용도','Cash Receipt Purpose','`MBR_MEMBER_SETTING.CASH_RECEIPT_PURPOSE_CD`','Y',[],from_codes('CASH_RECEIPT_PURPOSE_CD'),'44-1')
add('CASH_RECEIPT_IDENTIFIER_TYPE','현금영수증 식별번호 유형','Cash Receipt Identifier Type','`MBR_MEMBER_SETTING.CASH_RECEIPT_IDENTIFIER_TYPE_CD`','Y',[],from_codes('CASH_RECEIPT_IDENTIFIER_TYPE_CD'),'44-1')
add('SIDO','시도 (행정표준코드)','Province (Administrative Standard Code)','`MBR_DELIVERY_ADDRESS.SIDO_CD`','N',[],
    [(c,k,e,'',[]) for c,k,e in [('11','서울특별시','Seoul'),('26','부산광역시','Busan'),('27','대구광역시','Daegu'),('28','인천광역시','Incheon'),('29','광주광역시','Gwangju'),('30','대전광역시','Daejeon'),
     ('31','울산광역시','Ulsan'),('36','세종특별자치시','Sejong'),('41','경기도','Gyeonggi'),('43','충청북도','Chungbuk'),('44','충청남도','Chungnam'),('46','전라남도','Jeonnam'),
     ('47','경상북도','Gyeongbuk'),('48','경상남도','Gyeongnam'),('50','제주특별자치도','Jeju'),('51','강원특별자치도','Gangwon'),('52','전북특별자치도','Jeonbuk')]],'22-3. 법정동 코드 앞 2자리 [확인 필요: 최신 행정표준코드 대조]')
add('SIGUNGU','시군구 (행정표준코드)','District (Administrative Standard Code)','`MBR_DELIVERY_ADDRESS.SIGUNGU_CD`','N',['시도 코드'],[],'22-3. 약 250개. 행정안전부 행정표준코드 파일을 Flyway 시드로 적재하고 ATTR1에 시도 코드. 값은 이 문서에 나열하지 않음')
add('ACTOR_TYPE','행위자 유형','Actor Type','모든 테이블의 `CREATED_BY_TYPE_CD`, `UPDATED_BY_TYPE_CD`, 논리 삭제 테이블의 `DELETED_BY_TYPE_CD`, 제재 테이블의 `RELEASED_BY_TYPE_CD` (회원 1차 테이블 `MBR_MEMBER`부터 쓴다). 여러 도메인 공통','Y',[],from_codes('CREATED_BY_TYPE_CD / UPDATED_BY_TYPE_CD / DELETED_BY_TYPE_CD / RELEASED_BY_TYPE_CD'),'선행 결정 8, C-227 A')
add('PII_RETENTION_REASON','개인정보 보유 사유','Personal Information Retention Reason','모든 도메인의 개인정보 보유 테이블 `PII_RETENTION_REASON_CD`. 회원은 `MBR_MEMBER.PII_RETENTION_REASON_CD`, `MBR_LEGAL_GUARDIAN_CONSENT.PII_RETENTION_REASON_CD`. 다른 도메인 값은 각 도메인 블록에서 번호를 받아 이 그룹에 더한다: 주문 3개, 결제 2개, 배송 `NON_ORDER_DELIVERY`, 관리자 `ADMIN_RETIRED`(`SYS_ADMIN_USER.PII_RETENTION_REASON_CD`, 관리자 AD-7 A, C-276 A), 정산 제휴처 `AFFILIATE_CONTRACT`·`AFFILIATE_TAX_RECORD`(정산 블록 번호, `SCM_SETTLEMENT_AFFILIATE.PII_RETENTION_REASON_CD`, 정산 WC-56 A, C-289 A), 생산·소싱 협력사 담당자 연락처 `SUPPLIER_CONTACT`(생산·소싱 블록 번호, `SCM_SUPPLIER.PII_RETENTION_REASON_CD`, `ATTR` 기산 = 거래 종료 일자·기간 = 정책값 `SOURCING_POLICY.SUPPLIER_CONTACT_RETENTION`, 회원 밖 정보 주체, 2차, 생산·소싱 WC-257 A, C-290 A). 값 행은 각 도메인 공통코드 문서에 있다','N',['보유 개월 수','기산 기준'],
    [('REJOIN_BENEFIT_RESTRICTION','재가입 혜택 제한','Rejoin Benefit Restriction','CI 해시',['6','탈퇴 확정일']),
     ('ORDERER_INFORMATION','주문자·수령인 정보','Orderer Information','전자상거래법',['60','주문일']),('ORDER_RECORD','주문 금액·상품·수량','Order Record','',['120','주문일']),
     ('PAYMENT_RECORD','결제 정보','Payment Record','전자상거래법 시행령 6조. 탈퇴하면 `SYS_PII_ARCHIVE`로 분리 (법률 L3)',['60','결제일']),('INQUIRY_RECORD','문의·상품 Q&A','Inquiry Record','전자상거래법 시행령 6조. 탈퇴하면 `SYS_PII_ARCHIVE`로 분리 (법률 L3). 1:1 문의는 종료일, 상품 Q&A는 답변일(없으면 작성일)부터 센다 (고객센터 CL-80 A, C-286 A)',['36','종료일 (상품 Q&A는 답변일, 없으면 작성일)']),
     ('CONSENT_HISTORY','동의 이력','Consent History','요청 IP는 탈퇴 확정 시 NULL (법률 L4)',['60','탈퇴 확정일']),('PII_ACCESS_LOG','개인정보 접속 기록','PII Access Log','',['36','기록일']),
     ('ADMIN_ACTION_LOG','관리자 작업 로그','Administrator Action Log','',['36','기록일']),('DATA_CHANGE_LOG','데이터 변경 이력','Data Change Log','',['36','기록일']),
     ('EXTERNAL_INTERFACE_LOG','외부 연동 로그','External Interface Log','본인인증 로그 포함',['12','기록일']),('SEARCH_LOG','검색어 원본 로그','Search Keyword Log','',['12','기록일']),
     ('LEGAL_GUARDIAN_CONSENT','법정대리인 동의 증빙','Legal Guardian Consent Proof','이름·요청 IP는 기산일에 NULL, CI 해시·관계·일시·안내문 버전만 보관 (C-89, C-93). 파기 예정일은 기산일 + 60개월과 성년 도달일 + 36개월(민법 146조 취소권 행사 기간) 중 늦은 날이다. 탈퇴로 끝나면 생년월일이 지워지기 전에 탈퇴 확정 때 계산해 채운다 (C-96)',['60','성년 도달일 또는 탈퇴 확정일']),
     ('REFUND_ACCOUNT_SNAPSHOT','클레임 환불 계좌 마스킹 값','Refund Account Masked Snapshot','클레임 정산 상세의 계좌 마스킹 값·예금주. 기산은 클레임 완료일(C-270 A, 클레임 CL-40 A). 계좌번호 암호문은 환불 완료 즉시 NULL',['60','클레임 완료일']),
     ('UNREFUNDED_DEPOSIT_CONTACT','미반환 예치금 반환 연락처','Unrefunded Deposit Contact','반환이 끝나면 즉시 파기 (법률 L2-4)',['0','반환 완료일'])],'선행 7, 28-2, 28-8~28-16, 26-3, 43-4, 법률 L2-4. 도메인마다 추가')
add('MEMBER_POLICY','회원 정책 기준값','Member Policy Threshold','배치·애플리케이션 판단 로직 (컬럼 없음). 칸 형식은 공통 정책 그룹과 같다 (공통 CM-15~CM-17 A, C-276 A)','N',['정책값','단위 (`POLICY_UNIT`)','값 형식 (`ATTR_VALUE_TYPE`)','허용 최소','허용 최대'],
    [('DORMANT_AFTER_NO_LOGIN','휴면 전환 기준','Dormant After No Login','',['12','개월']),('DORMANT_ADVANCE_NOTICE','휴면 사전 안내','Dormant Advance Notice','휴면 전환은 안내 + 이 기간이 지난 뒤. `MBR_MEMBER` 휴면 CHECK에 30일을 같은 값으로 적었으므로 30일보다 줄이면 CHECK도 함께 고친다 (C-148 B, 재확인 A)',['30','일 전']),
     ('WITHDRAWAL_GRACE_PERIOD','탈퇴 유예 기간','Withdrawal Grace Period','탈퇴 신청 뒤 이 기간 동안 철회할 수 있고, 지나면 탈퇴 확정 배치가 확정한다. 끝나지 않은 거래가 있으면 확정을 미룬다 (C-297 A)',['7','일']),('PASSWORD_CHANGE_NOTICE_CYCLE','비밀번호 변경 안내 주기','Password Change Notice Cycle','다음 비밀번호 변경 안내 일자 = 가입·변경 일자 + 이 기간. 그날이 되면 내 정보에 변경 안내를 보인다. 변경을 강제하지 않는다 (구현 IM-513 A)',['90','일']),
     ('LOGIN_FAILURE_LIMIT','연속 로그인 실패 한도','Login Fail Lock Count','회원 이메일 로그인의 비밀번호 연속 실패만 센다. 이 횟수에 닿으면 로그인을 잠그고 본인인증으로 푼다. 관리자 한도(AUTHENTICATION_FAILURE_LIMIT)와 따로 관리한다 (C-291 A)',['5','회']),
     ('PAYMENT_PIN_LOCK_COUNT','결제 PIN 잠금 실패 횟수','Payment PIN Lock Count','',['5','회']),
     ('DELIVERY_ADDRESS_MAX_COUNT','회원당 배송지 최대 개수','Max Delivery Addresses per Member','애플리케이션이 등록 때 검사 (C-64) [확정 2026-11-23]',['20','개']),
     ('PAYMENT_FAILURE_WINDOW','결제 실패 집계 시간','Payment Failure Window','',['1','시간']),('PAYMENT_FAILURE_LIMIT','결제 실패 허용 횟수','Payment Failure Limit','',['5','회']),
     ('PAYMENT_RESTRICTION_PERIOD','결제 자동 제한 기간','Payment Restriction Period','',['24','시간']),
     ('RETURN_ABUSE_RATE','반품 남용 검토 반품률','Return Abuse Review Rate','고객 귀책이 확인된 반품만 센다. 화면에 표시만 하고 자동으로 제재하지 않는다 (CM-58 A)',['50','%']),
     ('EMPLOYEE_REVERIFICATION_CYCLE','임직원 재인증 주기','Employee Reverification Cycle','',['12','개월']),
     ('RECENTLY_VIEWED_DISPLAY_LIMIT','최근 본 상품 표시 개수','Recently Viewed Display Limit','',['50','개']),('RECENTLY_VIEWED_RETENTION','최근 본 상품 보관 기간','Recently Viewed Retention','',['30','일']),
     ('RESTOCK_SENT_RETENTION','재입고 알림 발송 뒤 보관 기간','Restock Notification Retention After Sending','발송한 신청 행을 지우기까지 (R-1 B)',['30','일']),
     ('RESTOCK_REQUEST_VALID_PERIOD','재입고 알림 신청 유효 기간','Restock Request Valid Period','발송하지 않은 신청을 지우기까지 (R-3 B)',['90','일']),
     ('PREFERENCE_PERIOD','취향 계산 기간','Preference Period','구매 확정이 이 기간 안인 주문만 센다. 바꾸면 규칙 버전을 올리고 다음 밤에 모두 다시 계산한다 (C-404 B) [제안]',['365','일']),
     ('PREFERENCE_HALF_LIFE','취향 반감 기간','Preference Half Life','이만큼 지난 주문은 절반으로 센다 (C-404 B) [제안]',['180','일']),
     ('PREFERENCE_HALF_SCORE_ORDER_COUNT','50점이 되는 주문 수','Preference Half Score Order Count','방금 산 주문이 이만큼이면 50점. 주문이 늘수록 100에 가까워진다 (C-404 B) [제안]',['2','회']),
     ('PREFERENCE_SELECTED_SCORE','직접 고른 관심의 점수','Preference Selected Score','있던 행은 다음에 저장할 때 바뀐다 (38-2, C-404 B)',['80','']),
     ('PREFERENCE_RULE_VER','취향 점수 규칙 버전','Preference Rule Version','위의 기간·반감·주문 수를 저장하면 서버가 1 올린다. 화면에 보인다 (C-404 B)',['1','']),
     ('MEMBER_TAG_RELEASED_RETENTION','뗀 태그 기록 보관 기간','Released Member Tag Retention','뗀 뒤 이만큼 지난 행을 매일 지운다. 줄이면 다음 밤에 옛 행도 지워진다 (C-401 A). 동의 글이 말하는 1년을 넘기지 못한다',['365','일']),
     ('MEMBER_TAG_RULE_MAX_PERIOD','태그 조건이 보는 구매 기간의 최대','Member Tag Rule Maximum Period','자동 부여 조건의 기간(days)은 이 값을 넘지 못한다. 줄이면 넘는 조건은 밤 작업이 이 값까지만 본다. 동의 글이 말하는 기간보다 늘리려면 글을 고쳐 다시 동의를 받는다 (C-408 A)',['365','일']),
     ('RESTOCK_REQUEST_MAX_COUNT','회원당 재입고 알림 신청 최대 개수','Max Restock Requests per Member','애플리케이션이 등록 때 검사 (R-4 B)',['50','개']),
     ('WISH_PRICE_DROP_SEND_YN','찜 가격 인하 알림 발송 사용','Wishlist Price Drop Notification Enabled','N이면 신청만 받고 알림을 만들지 않는다. 광고라 법무 검토와 별도 승인 전에는 켜지 않고 Flyway 파일로만 켠다 (C-406 조건부 A)',['N','']),
     ('RESTOCK_SEND_MULTIPLIER','재입고 알림 발송 배수','Restock Notification Send Multiplier','입고 수량 × 배수까지 신청 순서대로 발송 (R-5 B)',['5','배']),
     ('ANALYTICS_DATA_DELETION_MAX_ATTEMPT','외부 분석 데이터 삭제 요청 최대 시도 횟수','External Analytics Data Deletion Max Attempts','넘기면 최종 실패로 두고 운영자 수동 처리 (C-135 A, 소셜 토큰 폐기 C-54와 같은 3회). 값은 가정 [확인 필요]',['3','회']),
     ('IDENTITY_VERIFICATION_RESULT_VALID_PERIOD','본인인증 결과 유효 시간','Identity Verification Result Valid Period','인증 완료 뒤 이 시간 안에만 결과를 쓸 수 있다 (C-108 A). 값은 가정 [확인 필요]',['30','분']),
     ('REFRESH_TOKEN_VALID_PERIOD','리프레시 토큰 유효 기간','Refresh Token Valid Period','발급 때 기기·세션 행 토큰 만료 일시 = 발급 일시 + 이 기간 (C-277 A). 값은 구현 IM-25 A 설정값 14일을 C-293 A로 확정',['14','일']),
     ('REFRESH_TOKEN_REUSE_GRACE_PERIOD','리프레시 토큰 동시 재발급 허용 간격','Refresh Token Reuse Grace Period','회전 뒤 이 시간 안에 같은 토큰이 다시 오면 계열을 폐기하지 않고 재시도 오류만 준다 (C-111 B). 값은 가정 [확인 필요]',['10','초']),
     ('REFRESH_TOKEN_FAMILY_RETENTION_PERIOD','리프레시 토큰 계열 보관 기간','Refresh Token Family Retention Period','계열의 모든 행이 만료·폐기된 뒤 이 기간이 지나면 계열을 함께 지운다 (C-113 A). 30일 확정, 지우는 작업은 `MBR_RETENTION_PURGE` (C-305 C)',['30','일']),
     ('UNSUBSCRIBE_LINK_VALID_PERIOD','수신거부 링크 유효 기간','Unsubscribe Link Valid Period','광고 메시지의 로그인 없는 수신거부 링크(서명 토큰)를 받는 기간. 지난 뒤에도 로그인 없이 거부할 수 있는 다른 길을 둔다 (C-268 A, CM-58 A, 2차)',['90','일']),
     ('PASSWORD_MIN_LENGTH','회원 비밀번호 최소 길이','Member Password Minimum Length','가입·비밀번호 변경·재설정 때 이 글자 수보다 짧은 새 비밀번호는 거부 (C-294 A). 관리자 기준(10자, AD-24 A)과 따로',['8','개']),
     ('PASSWORD_MIN_CHAR_TYPES','회원 비밀번호 최소 문자 종류 수','Member Password Minimum Character Types','영문·숫자·특수문자 중 이 수 이상을 섞어야 한다. 로그인 이메일과 같은 문자열은 앱이 막는다 (C-294 A)',['2','개']),
     ('PASSWORD_RESET_LINK_VALID_PERIOD','비밀번호 재설정 링크 유효 시간','Password Reset Link Valid Period','재설정 토큰 만료 일시 = 발급 일시 + 이 시간. 다시 요청하면 이전 토큰을 덮어쓴다 (C-295 A)',['30','분'])],
    '27-2, 27-4, 39-3, 6-1, 41-2, 46-2, 12-4, 32-4, 23-3, 상품 컬럼 검토 R-1·R-3·R-4·R-5·R-9 B, 컬럼 검토 C-108·C-111·C-113·C-135·C-268·C-277·C-294·C-295')
NOT_CMM = [
 ('`MBR_ADVERTISING_PLATFORM_SHARE_HIST.SEGMENT_CD`', '마케팅 세그먼트 관리 위치 미정 (프로모션·마케팅 도메인)'),
 ('`MBR_DELIVERY_ADDRESS.LEGAL_DONG_CD`', '행정표준코드 법정동 코드(외부 표준, 약 2만 건)를 주소 검색 결과에서 그대로 저장하고 DB가 목록으로 검사하지 않음 (C-228 B)'),
 ('`MBR_SAVED_PAYMENT_METHOD.PG_CD`', '결제 대행사는 외부 업체 마스터(선행 13-6)와의 관계를 결제 도메인에서 정의'),
]
CONFIRM = [
 ('CMM 도메인 구조', '`SYS_CODE_GROUP`·`SYS_CODE`의 컬럼 구조는 공통코드 도메인 결정 사항이다. 이 문서의 구조는 회원 코드를 담아 보려고 만든 제안이다. → 정함: 운영 기반 정의서의 공통코드 부 (CM-1~CM-25).'),
 ('`CODE_GROUP_CD` 중복 저장', '`SYS_CODE`에 그룹 ID(FK)와 그룹 코드를 함께 둘지. 함께 두면 조회가 쉽지만 두 값이 어긋날 수 있다. → 정함: 함께 두고 복합 FK로 지킨다 (CM-2 B).'),
 ('`ATTR1~5` 이름', '규칙 4의 `ATTR1`~`ATTR5`를 분류어 규칙에 맞춰 `ATTR1_VAL`~`ATTR5_VAL`로 제안. 그룹별 의미는 `SYS_CODE_GROUP.ATTR1_NM` 등에 둔다.'),
 ('정책 기준값 그룹', '휴면 기준, 결제 실패 기준 등 숫자 설정을 `MEMBER_POLICY` 코드 그룹에 담는 방식. 별도 설정 테이블로 둘지 정해야 한다. → 정함: 코드 그룹에 둔다 (CM-15 A).'),
 ('결정에 없던 값', '제재 사유, 탈퇴 사유, 연령대 구간, 무드·핏 값, 카드사 목록, 로그인 잠금 횟수, 반품 남용 기준값은 결정 항목이 아니었다.'),
 ('외부 표준 코드', '은행·시도 코드는 외부 표준이라 적재 전에 최신 목록과 대조해야 한다. 시군구는 파일로 적재한다.'),
 ('Flyway 시드 행위자', '시드 행의 `CREATED_BY_TYPE_CD`/`CREATED_BY` 값 (`BATCH` + 마이그레이션 버전 등). → 정함: `SYSTEM` + `FLYWAY:{버전}` (CM-11 A).'),
]

def il(s):
    s = html.escape(str(s)); p = s.split('`')
    s = ''.join(f'<code>{x.replace("_", "_<wbr>").replace(".", ".<wbr>")}</code>' if i % 2 else x for i, x in enumerate(p))
    s = re.sub(r'\s*\[확정 [^\]]*\]', '', s)
    return re.sub(r'\[(확인 필요[^\]]*|제안[^\]]*|미정)\]', r'<span class="warn">[\1]</span>', s)
def desc_html(d):
    if '\x1e' not in d: return il(d)
    main, rel = d.split('\x1e')
    return il(main) + '<div class="rel"><div class="rh">관련 정보</div><ul>' + ''.join(f'<li>{il(x)}</li>' for x in rel.split('\x1f')) + '</ul></div>'
def ln(ko, en): return f'{il(ko)} <span class="en" style="display:inline-block">({il(en)})</span>'  # 한 줄에 들어가면 한 줄
def pn(p): return html.escape(p).replace('_', '_<wbr>')
B = '☐'; CKS = f'<td class="ck">{B}</td><td class="memo"></td>'
CSS = """@page { size: A4 landscape; margin: 12mm 10mm; }
td.ph { font-size:7pt; color:#555; overflow-wrap:anywhere; }
h1, h2, h3, h4 { font-weight:400 !important; } /* AppleGothic에 굵은 글꼴이 없어 Chrome 흉내 굵기로 그린 큰 제목은 PDF 검색이 끊김 (2026-12-01) */
body { font-family: 'AppleGothic', 'Apple SD Gothic Neo', sans-serif; font-size: 8.4pt; color:#222; line-height:1.4; }
h1 { font-size: 16pt; margin:0 0 4px; border-bottom: 3px solid #1f4e79; padding-bottom:6px; color:#1f4e79; }
.meta { color:#666; font-size:8pt; margin-bottom:10px; }
h2 { font-size: 12pt; margin:14px 0 4px; color:#1f4e79; page-break-after: avoid; } h2.t { page-break-before: always; }
h2.g { font-size:14pt; color:#fff; background:#1f4e79; padding:4px 8px; margin:16px 0 6px; }
h3 { font-size: 10pt; margin:10px 0 4px; page-break-after: avoid; }
table { border-collapse: collapse; width:100%; margin:3px 0 8px; } tr { page-break-inside: avoid; }
th, td { border:1px solid #bbb; padding:2px 4px; vertical-align:top; text-align:left; } th { background:#eef2f7; font-weight:600; }
td.n { text-align:center; color:#666; white-space:nowrap; } td.p { font-family: Monaco, monospace; font-size:7.6pt; overflow-wrap:anywhere; }
td.ty { font-family: Monaco, monospace; font-size:7.6pt; white-space:nowrap; } td.ck { text-align:center; font-size:11pt; color:#888; }
tr.sys td { background:#f6f6f6; color:#555; } .ok { color:#1a7f37; font-weight:600; } td.ck.on { color:#1a7f37; } tr.cf td { background:#fff6e0; } .en { color:#555; } th .en { font-weight:400; font-size:7.4pt; } .pc { font-family: Monaco, monospace; font-size:7.4pt; }
.info td:first-child { width:110px; background:#f3f6fa; font-weight:600; }
code { font-family: Monaco, monospace; font-size:7.6pt; background:#f1f1f1; padding:0 2px; }
.box { border:1px solid #c9d6e6; background:#f6f9fc; padding:6px 10px; margin:6px 0; } .warn { color:#b03a00; font-weight:600; }
.gi td { background:#f3f6fa; }
.rel { margin-top:4px; border:1px solid #c5d6ea; border-left:4px solid #3d6fa8; background:#f2f7fc; border-radius:2px; padding:3px 6px 3px 7px; }
.rel .rh { font-size:7.4pt; font-weight:700; color:#3d6fa8; letter-spacing:0.5px; margin-bottom:1px; }
.rel ul { margin:0; padding-left:12px; } .rel li { margin:0; font-size:7.8pt; color:#333; }"""
body = ('<h1>공통코드 (SYS_CODE) — 회원 도메인 코드 (제안)</h1>'
        f'<div class="meta">자체 브랜드 패션 온라인몰 DB 설계 · MySQL 8.4 LTS (2026-12-03 Oracle 21c XE에서 전환, MY-1~MY-14) · 2026-11-23 · 테이블 이름 <code>SYS_CODE_GROUP</code>, <code>SYS_CODE</code>는 확정, 구조와 값은 모두 제안</div>'
        '<div class="box"><b>검토 방법</b><br>· 모든 행에 확정 칸과 메모 칸이 있다. 확정한 행은 확정 칸에 표시하고, 고칠 내용은 메모 칸에 적는다. 1장은 T 번호, 2장은 <code>CODE_GROUP_ID</code>, 3장은 <code>CODE_ID</code>로 알려 주면 된다.<br>'
        '· 3장 코드 값의 <b>차수</b> 칸은 그 값을 쓰는 회원 컬럼의 차수를 자세히 적는다: "1차"는 1차 흐름이 채움, "1차 (FK 2차)"는 컬럼·CHECK는 1차이고 FK 제약은 2차, "1차 생성 (2차 사용)"은 1차에 만들지만 1차 흐름에서는 채우지 않음, "1차 생성 (3차 사용)"은 같은 방식으로 3차부터 씀, "2차"·"3차"·"4차"는 그 차수의 테이블·컬럼이다(차수-2 A). 여러 컬럼이 쓰고 차수가 다르면 차수마다 그 테이블을 함께 적는다. "-"는 컬럼 없이 배치·애플리케이션 로직이 읽는 값(정책값, 선호 가중치)이다. 컬럼정의서의 차수 칸은 "1차"~"4차"만 적는다 (C-226, 2026-12-03).<br>'
        '· 코드 저장 방식 A (2026-11-22): 업무 테이블의 <code>_CD</code> 컬럼은 <code>SYS_CODE.CODE_CD</code> 문자열을 저장하고 FK는 걸지 않는다. CHECK 적용 그룹(CK=Y)은 값을 업무 컬럼 CHECK에도 나열한다.<br>'
        '· 노란 행 / 빨간 표시: 결정 항목에 없던 제안이거나 확인이 필요한 것.<br>· 정렬은 지시 규칙 8 (관련 그룹 → 중요도 순).</div>')
conf = '<h2>확인이 필요한 사항</h2><table><tr><th>No</th><th>항목</th><th>내용</th><th>확정</th><th>메모</th></tr>' + ''.join(
    f'<tr class="cf"><td class="n">Q{k}</td><td>{il(a)}</td><td>{il(b)}</td>{CKS}</tr>' for k, (a, b) in enumerate(CONFIRM, 1)) + '</table>'
body += conf
# 1. 테이블 구조 → 공통 정의서 안내 (2026-12-07 C-276 A, 공통 R-B·CM-1~CM-33)
body += ('<h2 class="g">1. 테이블 구조</h2><div class="box">공통코드 테이블 3개(<code>SYS_CODE_GROUP</code>, <code>SYS_CODE</code>, <code>SYS_CODE_GROUP_COLUMN</code>)의 컬럼은 '
         '운영 기반 묶음 정의서(<code>docs/pdf/테이블_컬럼/10_운영기반/</code>)의 공통코드 부에서 정의한다 (공통 CM-1~CM-33, 도메인 통합 DG-6 B). '
         '이 문서는 회원 도메인이 가진 그룹과 값 행만 싣는다. 이 앞에 있던 옛 <code>CMM_CODE</code> 테이블 정의는 공통코드 설계 전 초안이라 뺐다 (C-276 A).</div>')
# 2. 그룹 목록 (SYS_CODE_GROUP 행, DB 컬럼 그대로)
CMM_OWNED = {'SALES_CHANNEL','OPERATING_SYSTEM','BANK','CARD_COMPANY','SIDO','SIGUNGU','PII_RETENTION_REASON'}
# 가상 ID: V1(공통 소유 그룹) → DB 재시작으로 캐시 20 버림 → V2(회원 그룹) 순으로 적재했다고 가정
def nxt_block(last, start, cache=20): return start + ((last - start) // cache + 1) * cache
GID, CID, CODEID = {}, {}, {}
# 법률 검토(2026-11-22)로 나중에 추가한 코드: 기존 ID를 밀지 않고 V3 마이그레이션에서 끝 번호를 받는다
LATE = [('PII_RETENTION_REASON', 'UNREFUNDED_DEPOSIT_CONTACT'), ('CONSENT_ITEM', 'ANALYTICS_OVERSEAS_TRANSFER'), ('CONSENT_ITEM', 'PRIVACY_USAGE_NOTICE'), ('IDENTITY_VERIFICATION_PURPOSE', 'UPDATE_IDENTITY_INFO'), ('REFUND_ACCOUNT_VERIFICATION_RESULT', 'REVERIFICATION_REQUIRED'), ('QUALIFICATION_APPROVAL_STATUS', 'REVOKED'), ('QUALIFICATION_APPROVAL_STATUS', 'CANCELED'), ('MEMBER_POLICY', 'DELIVERY_ADDRESS_MAX_COUNT'), ('SOCIAL_ACCOUNT_EVENT_TYPE', 'TOKEN_REVOKE_CANCEL'), ('IDENTITY_VERIFICATION_PURPOSE', 'LEGAL_GUARDIAN_CONSENT'), ('IDENTITY_VERIFICATION_PURPOSE', 'GUEST_ORDER_CHECKOUT'), ('PII_RETENTION_REASON', 'LEGAL_GUARDIAN_CONSENT')]
RETIRED = {('QUALIFICATION_TYPE', 'EMPLOYEE')}  # 2026-11-23 C-41: 값은 지웠지만 기존 CODE_ID가 밀리지 않게 번호를 비워 둔다
g, c = 1001, 100001
LATE_GROUPS = {'INFLUENCER_SNS_CHANNEL'}  # 2026-11-23 C-40: 그룹째 V3로 추가 (기존 그룹 ID·코드 ID를 밀지 않음)
LATE_GROUPS2 = ['SOCIAL_ACCOUNT_EVENT_TYPE', 'SOCIAL_ACCOUNT_EVENT_RESULT', 'DELIVERY_PLACE']  # DELIVERY_PLACE는 C-60
LATE_LAST = [('MEMBER_POLICY', 'DELIVERY_ADDRESS_MAX_COUNT'), ('SOCIAL_ACCOUNT_EVENT_TYPE', 'TOKEN_REVOKE_CANCEL'), ('IDENTITY_VERIFICATION_PURPOSE', 'LEGAL_GUARDIAN_CONSENT'), ('IDENTITY_VERIFICATION_PURPOSE', 'GUEST_ORDER_CHECKOUT'), ('PII_RETENTION_REASON', 'LEGAL_GUARDIAN_CONSENT')]  # C-85·C-87·C-89
LATE_GROUPS3 = ['LEGAL_GUARDIAN_RELATION', 'LEGAL_GUARDIAN_CONSENT_END_REASON']  # C-87·C-88: LATE_LAST 뒤에 그룹째 추가
# 2026-11-24 상품 컬럼 검토 R-7 C·R-9 B: 사이즈 값과 재입고 정책값. LATE_GROUPS3 뒤 번호
LATE_FINAL = [('TOP_SIZE', 'XXS'), ('TOP_SIZE', '3XL'), ('BOTTOM_SIZE', 'XXS'), ('BOTTOM_SIZE', '3XL')] + [('WAIST_SIZE', f'W{n}') for n in range(41, 45)] + [('SHOE_SIZE', f'S{n}') for n in (210, 215, 305, 310)] + \
    [('MEMBER_POLICY', k) for k in ('RESTOCK_SENT_RETENTION', 'RESTOCK_REQUEST_VALID_PERIOD', 'RESTOCK_REQUEST_MAX_COUNT', 'RESTOCK_SEND_MULTIPLIER')]
# 2026-11-30 컬럼 검토 C-108 A·C-111 B·C-113 A 정책값과 C-114 A 그룹: LATE_FINAL 뒤 번호 (기존 ID를 밀지 않음)
LATE_FINAL2 = [('MEMBER_POLICY', k) for k in ('IDENTITY_VERIFICATION_RESULT_VALID_PERIOD', 'REFRESH_TOKEN_REUSE_GRACE_PERIOD', 'REFRESH_TOKEN_FAMILY_RETENTION_PERIOD')]
LATE_GROUPS4 = ['ENTRANCE_ACCESS_METHOD']
# 2026-11-30 컬럼 검토 C-131 A·C-135 A: 직권 사유 2개와 정책값 1개, 그 뒤 그룹 2개 (기존 ID를 밀지 않음)
LATE_FINAL3 = [('MEMBER_WITHDRAWAL_REASON', 'ADMIN_TERMS_VIOLATION'), ('MEMBER_WITHDRAWAL_REASON', 'ADMIN_FRAUD'), ('MEMBER_POLICY', 'ANALYTICS_DATA_DELETION_MAX_ATTEMPT')]
LATE_GROUPS5 = ['MEMBER_WITHDRAWAL_TYPE', 'ANALYTICS_DATA_DELETION_STATUS']
# 2026-11-30 컬럼 검토 C-149 A·C-150 A: V5 뒤 번호 (V5 값을 밀지 않음)
LATE_FINAL4 = [('MEMBER_WITHDRAWAL_TYPE', 'DECEASED'), ('MEMBER_WITHDRAWAL_REASON', 'ADMIN_IDENTITY_MISUSE')]
# 2026-11-30 컬럼 검토 C-153 B: 본인 탈퇴 사유 6개, LATE_FINAL4 뒤 번호. 정렬은 목록 순서라 처음 V2 값 8개의 ID 순서는 ID_ORDER로 지킨다
LATE_FINAL5 = [('MEMBER_WITHDRAWAL_REASON', k) for k in ('PRICE_BENEFIT_DISSATISFACTION', 'SIZE_FIT_DISSATISFACTION', 'PRODUCT_ASSORTMENT_LACK', 'RETURN_REFUND_DISSATISFACTION', 'APP_WEB_INCONVENIENCE', 'SWITCH_TO_OTHER_MALL')]
# 2026-12-01 컬럼 검토 C-178 C: 동의 경로 계정 병합 값, LATE_FINAL5 뒤 번호 (상품 PRD_LATE 블록 101061~ 앞)
LATE_FINAL6 = [('CONSENT_PATH', 'MERGE')]
# 2026-12-02 컬럼 검토 C-184 A: 토큰 폐기 사유 탈퇴 신청, LATE_FINAL6 뒤 번호 (상품 PRD_LATE 블록 101061~ 앞)
LATE_FINAL7 = [('REFRESH_TOKEN_REVOCATION_REASON', 'WITHDRAWAL_REQUESTED')]
# 2026-12-02 컬럼 검토 C-193 B: 외부 인증 연동 유형 그룹, LATE_FINAL7 뒤 번호 (V5 값 블록이 다 차서 상품 PRD_LATE 뒤 V6 블록)
LATE_GROUPS6 = ['EXTERNAL_IDENTITY_LOG_TYPE', 'DEVICE_SESSION_TYPE', 'WISHLIST_SOURCE', 'PAYMENT_METHOD']  # PAYMENT_METHOD: 2026-12-03 C-225 B, V6 블록 끝
LATE_GROUPS7 = ['MEMBER_GRADE', 'MEMBER_TAG', 'ACTOR_TYPE']  # ACTOR_TYPE: 2026-12-03 C-227 A, 같은 V7 블록 뒤 번호  # 2026-12-03 C-224 재확인 A: V6 값 블록이 다 차서 V7 블록  # DEVICE_SESSION_TYPE: 2026-12-02 컬럼 검토 C-205 A, 같은 V6 블록 뒤 번호
LATE_GROUPS9 = ['RESTOCK_REQUEST_SOURCE']  # 2026-12-20 주문 OC-51 B: V9 블록
LATE_GROUPS10 = ['EMPLOYEE_LIMIT_STATUS', 'EMPLOYEE_LIMIT_ADJUST_REASON', 'SANCTION_SOURCE', 'SANCTION_STATUS', 'SANCTION_EVIDENCE_TARGET_TYPE', 'SANCTION_APPEAL_RESULT', 'SANCTION_RELEASE_REASON']  # 2026-12-25 2차 확정 2개 (C-312 A~C-315 A): V10 블록
TAG_GROUPS3 = {'MEMBER_TAG_TYPE': (2176, 106090), 'MEMBER_TAG_ASSIGNMENT_METHOD': (2177, 106093), 'MEMBER_TAG_RELEASE_REASON': (2178, 106095)}  # 2026-12-25 회원 태그 (C-401 A): 9번의 3차 새 블록
LATE_GROUPS11 = ['PRODUCT_NOTIFICATION_REQUEST_TYPE', 'PRODUCT_NOTIFICATION_REQUEST_STATUS']  # 2026-12-25 3차에서 먼저 여는 상품 알림 신청 (C-402 A)
ID_ORDER = {'MEMBER_WITHDRAWAL_REASON': ['LOW_USAGE', 'PRODUCT_DISSATISFACTION', 'DELIVERY_DISSATISFACTION', 'SERVICE_DISSATISFACTION', 'PRIVACY_CONCERN', 'TOO_MANY_NOTIFICATIONS', 'REJOIN_PLANNED', 'OTHER']}
# 2026-12-06 컬럼 검토 C-268 A: 수신거부 링크 동의 경로와 링크 유효 기간 정책값. V7 뒤 자리는 다른 도메인 블록이라 클레임 블록(값 102980까지) 뒤 V8 블록
LATE_FINAL8 = [('CONSENT_PATH', 'UNSUBSCRIBE_LINK'), ('MEMBER_POLICY', 'UNSUBSCRIBE_LINK_VALID_PERIOD'), ('MEMBER_POLICY', 'REFRESH_TOKEN_VALID_PERIOD'), ('MEMBER_POLICY', 'PASSWORD_MIN_LENGTH'), ('MEMBER_POLICY', 'PASSWORD_MIN_CHAR_TYPES'), ('MEMBER_POLICY', 'PASSWORD_RESET_LINK_VALID_PERIOD'), ('REFRESH_TOKEN_REVOCATION_REASON', 'PASSWORD_RESET')]  # 102983은 2026-12-07 C-277 A, 102984~102987은 2026-12-13 C-294~C-296 A
LATE_FIXED = {('IDENTITY_VERIFICATION_PURPOSE', 'GUEST_INQUIRY_RECOVERY'): 106026, ('IDENTITY_VERIFICATION_PURPOSE', 'PRIVACY_REQUEST'): 106028, ('PREFERENCE_DIMENSION', 'COLOR_FAMILY'): 106051, ('CONSENT_ITEM', 'PURCHASE_PERSONALIZATION'): 106079, ('CONSENT_ITEM', 'PERSONALIZED_EXHIBITION'): 106110,
              ('MEMBER_POLICY', 'MEMBER_TAG_RELEASED_RETENTION'): 106103, ('MEMBER_POLICY', 'MEMBER_TAG_RULE_MAX_PERIOD'): 106111, ('MEMBER_POLICY', 'WISH_PRICE_DROP_SEND_YN'): 106107, ('MEMBER_POLICY', 'PREFERENCE_PERIOD'): 106052, ('MEMBER_POLICY', 'PREFERENCE_HALF_LIFE'): 106053, ('MEMBER_POLICY', 'PREFERENCE_HALF_SCORE_ORDER_COUNT'): 106054, ('MEMBER_POLICY', 'PREFERENCE_SELECTED_SCORE'): 106055, ('MEMBER_POLICY', 'PREFERENCE_RULE_VER'): 106056}  # 2026-12-25 비회원 문의 잠금 복구 (고객센터 CL-227 수정 A). 번호는 9번의 3차 새 블록(106001~106400)에서
LATE_FINAL12 = [('PROFILE_IMAGE_INSPECTION_STATUS', 'BLOCKED'), ('SAVED_PAYMENT_METHOD_STATUS', 'UNAVAILABLE'), ('CONSENT_ITEM', 'PAYMENT_METHOD_STORAGE')]
from data import _NEW2 as _N2   # 2026-12-25 회원 4개 (C-318 A, C-320 A~C-322 A, NS-125 A)
for _c, (_g, _k, _e, _t, _v) in _N2.items(): add(_g, _k, _e, f'`{_t}.{_c}`', 'Y', [], from_codes(_c), '컬럼 검토 ' + {'MBR_ACCOUNT_MERGE_HIST': 'C-318 A', 'MBR_PROFILE_IMAGE': 'C-320 A', 'MBR_SAVED_PAYMENT_METHOD': 'C-319 A'}.get(_t, 'C-321 A') + ', NS-125 A')
add('EMPLOYEE_TERMINATION_REASON', '임직원 자격 종료 사유', 'Employee Termination Reason', '`MBR_EMPLOYEE_ELIGIBILITY_TERMINATION.TERMINATION_REASON_CD`', 'Y', [], from_codes('TERMINATION_REASON_CD'), '컬럼 검토 C-351 A')
add('EMPLOYEE_TERMINATION_STATUS', '임직원 자격 종료 상태', 'Employee Termination Status', '`MBR_EMPLOYEE_ELIGIBILITY_TERMINATION.TERMINATION_STATUS_CD`', 'Y', [], from_codes('TERMINATION_STATUS_CD'), '컬럼 검토 C-351 A')
LATE_GROUPS14 = {'EMPLOYEE_TERMINATION_REASON': (2257, 106665), 'EMPLOYEE_TERMINATION_STATUS': (2258, 106669)}   # C-351 A, 번호는 2번이 줌
LATE_FIXED[('CONSENT_ITEM', 'EMPLOYEE_RESALE_RESTRICTION')] = 106672   # NS-132 A
LATE_GROUPS13 = ['ACCOUNT_MERGE_EVIDENCE_TYPE']   # 2026-12-25 C-338 A: 이미 나간 번호를 지키려고 맨 뒤에서 받는다
LATE_FINAL13 = []   # 병합 증빙 보관 일수는 기간이 정해진 뒤 여기에 더한다 (C-342)
LATE_GROUPS12 = [x[0] for x in _N2.values() if x[0] not in LATE_GROUPS13]
LATE = LATE + LATE_FINAL13 + list(LATE_FIXED) + LATE_FINAL12 + LATE_FINAL + LATE_FINAL2 + LATE_FINAL3 + LATE_FINAL4 + LATE_FINAL5 + LATE_FINAL6 + LATE_FINAL7 + LATE_FINAL8
CMM_SHARED = {'TOP_SIZE', 'BOTTOM_SIZE', 'WAIST_SIZE', 'SHOE_SIZE', 'FIT', 'STYLE_MOOD', 'PAYMENT_METHOD', 'ACTOR_TYPE'}  # PAYMENT_METHOD: 결제와 함께 씀 (C-225 B)
CMM_SHARED |= {'MOBILE_CARRIER', 'DELIVERY_PLACE', 'ENTRANCE_ACCESS_METHOD'}  # 2026-12-07 C-275 A: 결제·주문·배송이 함께 씀 (공통 CM-3 B). 번호는 그대로
# ATTR 칸 형식 (2026-12-07 C-275 A, 공통 CM-8 A): 그룹마다 칸 순서대로 `ATTR_VALUE_TYPE` 값, 코드 형식이면 'CODE:참조 그룹'
ATTR_FMT = {'MOBILE_CARRIER': ['CODE:MOBILE_CARRIER'], 'AGE_GROUP': ['INTEGER', 'INTEGER'], 'SANCTION_RESTRICTION_TYPE': ['TEXT'], 'CONSENT_ITEM': ['YN'],
            'TOP_SIZE': ['YN', 'TEXT'], 'BOTTOM_SIZE': ['YN', 'TEXT'], 'WAIST_SIZE': ['INTEGER', 'YN', 'TEXT'], 'SHOE_SIZE': ['INTEGER', 'YN', 'TEXT'], 'PREFERENCE_DIMENSION': ['TEXT'], 'FIT': ['TEXT'],
            'PRICE_RANGE': ['INTEGER', 'INTEGER'], 'PREFERENCE_SOURCE': ['INTEGER'], 'PREFERENCE_BEHAVIOR_WEIGHT': ['INTEGER'], 'CARD_COMPANY': ['TEXT'],
            'SIGUNGU': ['CODE:SIDO'], 'PII_RETENTION_REASON': ['INTEGER', 'TEXT'], 'MEMBER_POLICY': ['TEXT', 'CODE:POLICY_UNIT', 'CODE:ATTR_VALUE_TYPE', 'TEXT', 'TEXT']}
def attr_fmt(gc, i):
    f = ATTR_FMT[gc][i]
    return f' · 형식 `CODE` · 참조 `{f[5:]}`' if f.startswith('CODE:') else f' · 형식 `{f}`'
# 사이즈·핏·무드는 상품과 함께 쓰는 그룹 (PC-14 A). 소유는 SYS이지만 ID 순서는 처음 적재한 V2 그대로
# 위 LATE_LAST: C-64: C-60 그룹 뒤 번호, C-69: 그 뒤  # 2026-11-23 C-52: C-43 값보다 나중에 그룹째 추가
import os as _cno, sys as _cns; _cns.path.insert(0, _cno.path.join(_cno.path.dirname(_cno.path.abspath(__file__)), '..', 'util')); import code_names as _CN; G = _CN.pin(G, 1)  # 그룹 한글 이름 고정 (공통 명명 정책 2026-12-21)
order = [x for x in G if x[0] in CMM_OWNED] + [x for x in G if x[0] not in CMM_OWNED and x[0] not in LATE_GROUPS and x[0] not in LATE_GROUPS2 and x[0] not in LATE_GROUPS3 and x[0] not in LATE_GROUPS4 and x[0] not in TAG_GROUPS3 and x[0] not in LATE_GROUPS14 and x[0] not in LATE_GROUPS5 and x[0] not in LATE_GROUPS6 and x[0] not in LATE_GROUPS7 and x[0] not in LATE_GROUPS9 + LATE_GROUPS10 + LATE_GROUPS11 + LATE_GROUPS12 + LATE_GROUPS13]
for k, x in enumerate(order):
    if k == len([y for y in G if y[0] in CMM_OWNED]):
        g = nxt_block(g - 1, 1001); c = nxt_block(c - 1, 100001)
    GID[x[0]] = g; g += 1
    CID[x[0]] = c
    if x[0] == 'SIGUNGU': c += 250; continue
    for v in (sorted(x[6], key=lambda v: ID_ORDER[x[0]].index(v[0]) if v[0] in ID_ORDER[x[0]] else 99) if x[0] in ID_ORDER else x[6]):
        if (x[0], v[0]) in LATE: continue
        CODEID[(x[0], v[0])] = c; c += 1
    c += len([r for r in RETIRED if r[0] == x[0]])
V3_START = nxt_block(c - 1, 100001)
c = V3_START
LATE_AFTER_GROUPS = [('QUALIFICATION_APPROVAL_STATUS', 'REVOKED'), ('QUALIFICATION_APPROVAL_STATUS', 'CANCELED')]  # C-43: C-40 그룹보다 나중에 추가
for key in LATE:
    if key in LATE_AFTER_GROUPS or key in LATE_LAST or key in LATE_FINAL or key in LATE_FINAL2 or key in LATE_FINAL3 or key in LATE_FINAL4 or key in LATE_FINAL5 or key in LATE_FINAL6 or key in LATE_FINAL7 or key in LATE_FINAL8 or key in LATE_FINAL12 or key in LATE_FIXED: continue
    CODEID[key] = c; c += 1
for x in G:
    if x[0] not in LATE_GROUPS: continue
    GID[x[0]] = g; g += 1; CID[x[0]] = c
    for v in x[6]:
        CODEID[(x[0], v[0])] = c; c += 1
for key in LATE_AFTER_GROUPS:
    CODEID[key] = c; c += 1
for gc2 in LATE_GROUPS2:
    x = next(y for y in G if y[0] == gc2)
    GID[x[0]] = g; g += 1; CID[x[0]] = c
    for v in x[6]:
        if (x[0], v[0]) in LATE_LAST: continue
        CODEID[(x[0], v[0])] = c; c += 1
for key in LATE_LAST:
    CODEID[key] = c; c += 1
for gc3 in LATE_GROUPS3:
    x = next(y for y in G if y[0] == gc3)
    GID[x[0]] = g; g += 1; CID[x[0]] = c
    for v in x[6]:
        CODEID[(x[0], v[0])] = c; c += 1
for key in LATE_FINAL:
    CODEID[key] = c; c += 1
for key in LATE_FINAL2:
    CODEID[key] = c; c += 1
for gc4 in LATE_GROUPS4:
    x = next(y for y in G if y[0] == gc4)
    GID[x[0]] = g; g += 1; CID[x[0]] = c
    for v in x[6]:
        CODEID[(x[0], v[0])] = c; c += 1
# C-131·C-135 값은 상품 도메인 코드(V4, 그룹 1081~1120, 값 100601~101035)를 넣은 뒤의 V5로 가정해 그 뒤 캐시 블록에서 번호를 받는다.
# 상품 시작값(prd/cmm.py)이 밀리지 않게 하려는 것이다. 상품 코드 범위가 바뀌면 PRD_LAST_G·PRD_LAST_C를 함께 고친다.
PRD_LAST_G, PRD_LAST_C = 1120, 101035
# 상품이 나중에 더한 그룹(PC-95 B `STYLE_COMPOSITION_TYPE`)은 회원 V5 뒤 블록(그룹 1141~, 값 101061~)을 쓴다 (prd/cmm.py `PRD_LATE`). 회원 코드를 더 넣을 때는 이 블록과 겹치지 않게 한다.
g, c = nxt_block(PRD_LAST_G, 1001), nxt_block(PRD_LAST_C, 100001)
V5_G, V5_C = g, c
for key in LATE_FINAL3:
    CODEID[key] = c; c += 1
for gc5 in LATE_GROUPS5:
    x = next(y for y in G if y[0] == gc5)
    GID[x[0]] = g; g += 1; CID[x[0]] = c
    for v in x[6]:
        if (x[0], v[0]) in LATE_FINAL4: continue
        CODEID[(x[0], v[0])] = c; c += 1
for key in LATE_FINAL4 + LATE_FINAL5 + LATE_FINAL6 + LATE_FINAL7:
    CODEID[key] = c; c += 1
assert c - 1 < 101061, '회원 V5 뒤 값이 상품 PRD_LATE 블록과 겹침'
# 2026-12-02 C-193 B: V5 값 블록(101041~101060)이 다 차서, 상품 PRD_LATE 블록(그룹 1141, 값 101061~101063) 뒤 블록(V6)에서 번호를 받는다.
# 상품 prd/cmm.py는 PRD_LATE 시작값을 계산할 때 이 V6 번호(그룹 1141 이상, 값 101061 이상)를 뺀다. 상품이 늦은 그룹을 더하면 PRD_LATE_LAST_G·PRD_LATE_LAST_C를 함께 고친다.
PRD_LATE_LAST_G, PRD_LATE_LAST_C = 1142, 101067  # 2026-12-04 상품 PC-130 A 그룹 1142·값 101064~101066, PC-134 A 값 101067
g, c = nxt_block(PRD_LATE_LAST_G, 1001), nxt_block(PRD_LATE_LAST_C, 100001)
V6_G, V6_C = g, c
for gc6 in LATE_GROUPS6:
    x = next(y for y in G if y[0] == gc6)
    GID[x[0]] = g; g += 1; CID[x[0]] = c
    for v in x[6]:
        CODEID[(x[0], v[0])] = c; c += 1
assert c - 1 <= V6_C + 19, '회원 V6 값 블록(20개)을 넘음'
g, c = nxt_block(g - 1, 1001), nxt_block(c - 1, 100001)
V7_G, V7_C = g, c
for gc7 in LATE_GROUPS7:
    x = next(y for y in G if y[0] == gc7)
    GID[x[0]] = g; g += 1; CID[x[0]] = c
    for v in x[6]:
        CODEID[(x[0], v[0])] = c; c += 1
LAST_G, LAST_C = g - 1, c - 1
# 2026-12-07 C-276 A: 결제 실패 3개는 결제 `PAYMENT_POLICY`로 옮겼다(공통 CM-28 B). 번호는 빈 자리로 남겨 다시 쓰지 않는다(RETIRED와 같은 뜻)
RETIRED_POLICY = ['PAYMENT_FAILURE_WINDOW', 'PAYMENT_FAILURE_LIMIT', 'PAYMENT_RESTRICTION_PERIOD']
RETIRED_POLICY_IDS = {k: CODEID.pop(('MEMBER_POLICY', k)) for k in RETIRED_POLICY}
# 2026-12-07 C-276 A: ATTR2 단위를 `POLICY_UNIT` 코드로, ATTR3 형식(`ATTR_VALUE_TYPE`), ATTR4·ATTR5 범위(정한 것이 없으면 비움). CHECK에 같은 숫자가 든 정책값은 화면 수정 N (CM-19 A)
_UNIT = {'': '', '개월': 'MONTH', '일 전': 'DAY', '일': 'DAY', '회': 'COUNT', '개': 'PIECE', '시간': 'HOUR', '분': 'MINUTE', '초': 'SECOND', '%': 'PERCENT', '배': 'MULTIPLE'}  # '배'는 공통 CM-35 A (2026-12-07)
EDIT_N = {'DORMANT_ADVANCE_NOTICE'}  # `MBR_MEMBER` 휴면 CHECK에 30일 (C-148 B)
import policy_range as _PR  # 허용 범위·화면 수정 금지 (공통코드 CM-56 A, 구현 IM-571 B). util 경로는 첫 줄에서 더함
RETIRED_PREFERENCE = {('PREFERENCE_DIMENSION', k): CODEID.pop(('PREFERENCE_DIMENSION', k)) for k in ('STYLE_MOOD', 'FIT', 'PRICE_RANGE')}   # C-404 B: 재료가 없거나 형편을 짐작하게 되는 갈래. 번호는 비워 둔다
for _i, _x in enumerate(G):
    if _x[0] == 'PREFERENCE_DIMENSION': G[_i] = _x[:6] + ([v for v in _x[6] if (_x[0], v[0]) not in RETIRED_PREFERENCE],) + _x[7:]
    if _x[0] != 'MEMBER_POLICY': continue
    _vals = []
    for (k, ko, en, d, av) in _x[6]:
        if k in RETIRED_POLICY: continue
        v, u = av[0], av[1]
        note = ''
        if u.startswith('회 ['): note = ' ' + u[1:].strip(); u = '회'
        if k == 'REFRESH_TOKEN_REUSE_GRACE_PERIOD': note += ' 단위 `SECOND` (공통 CM-30 A, C-276 A).'
        unit = _UNIT.get(u)
        if u == '': unit = ''   # 단위가 없는 값 (점수, 버전)
        elif unit is None: unit = ''; note += f' 단위 "{u}"에 맞는 `POLICY_UNIT` 값이 없다 [확인 필요: 공통코드 단위 추가] (C-276 A).'
        if k in EDIT_N: note += ' 관리자 화면 수정 불가 `ADMIN_VALUE_EDIT_YN = N` (업무 CHECK에 같은 값, 공통 CM-19 A, C-276 A).'
        ty = 'DECIMAL' if unit == 'PERCENT' else 'INTEGER'
        if k not in EDIT_N: note += _PR.note('MEMBER_POLICY', k, known=True)
        _vals.append((k, ko, en, (d + note).strip(), [v, unit, ty, *_PR.rng('MEMBER_POLICY', k)]))
    G[_i] = _x[:6] + (_vals,) + _x[7:]
# 상품 두 번째 늦은 블록 (2026-12-04 PC-153~PC-165, prd/cmm.py PRD_LATE2): 그룹 1201~1203, 값 101121~101134. 회원이 새 블록(V8)을 더하면 이 뒤 블록에서 받는다.
PRD_LATE2_FIRST_G, PRD_LATE2_FIRST_C = 1201, 101121
assert LAST_G < PRD_LATE2_FIRST_G and LAST_C < PRD_LATE2_FIRST_C, '회원 V7 뒤 번호가 상품 두 번째 늦은 블록과 겹침'
# 회원 V8 블록 (2026-12-06 C-268 A): 값 102981~103000. 클레임 clm/cmm.py 값 자리(102980까지) 다음. 다른 도메인이 이 뒤 블록을 쓰면 103001부터 받는다.
V8_FIRST_C, V8_LAST_LIMIT = 102981, 103000
c = V8_FIRST_C
for key in LATE_FINAL8:
    CODEID[key] = c; c += 1
assert c - 1 <= V8_LAST_LIMIT, '회원 V8 값 블록(20개)을 넘음'
CODEID.update(LATE_FIXED)
V8_LAST = c - 1
# 회원 V9 블록 (2026-12-20 재입고 알림 신청 경로, 주문 OC-51 B): 그룹 1942~, 값 104741~104760. 주문 늦은 그룹 1941과 시스템 늦은 블록 10(104740까지) 다음. 다음 새 블록은 값 104761부터.
V9_G, V9_FIRST_C, V9_LAST_LIMIT = 1942, 104741, 104760
g, c = V9_G, V9_FIRST_C
for gc9 in LATE_GROUPS9:
    x = next(y for y in G if y[0] == gc9)
    GID[x[0]] = g; g += 1; CID[x[0]] = c
    for v in x[6]:
        CODEID[(x[0], v[0])] = c; c += 1
assert c - 1 <= V9_LAST_LIMIT, '회원 V9 값 블록(20개)을 넘음'
# 회원 V10 블록 (2026-12-25 임직원 한도와 제재, C-312 A~C-315 A): 그룹 2041~2050, 값 105201~105230. 프로모션 2차 블록(그룹 2040, 값 105200까지) 다음.
_g10, _c10 = 2041, 105201
for gc10 in LATE_GROUPS10:
    x = next(y for y in G if y[0] == gc10)
    GID[x[0]] = _g10; _g10 += 1; CID[x[0]] = _c10
    for v in x[6]: CODEID[(x[0], v[0])] = _c10; _c10 += 1
assert _g10 - 1 <= 2050 and _c10 - 1 <= 105230, '회원 V10 블록을 넘음'
# 3차 새 블록 (2026-12-25, 2번이 나눔: 그룹 2071~2100, 값 105401~105560 가운데 회원이 2071~2075, 105401~105420을 쓴다)
_g11, _c11 = 2071, 105401
for gc12, (_g12, _c12) in TAG_GROUPS3.items():
    x = next(y for y in G if y[0] == gc12); GID[gc12] = _g12; CID[gc12] = _c12
    for v in x[6]: CODEID[(gc12, v[0])] = _c12; _c12 += 1
for gc11 in LATE_GROUPS11:
    x = next(y for y in G if y[0] == gc11)
    GID[x[0]] = _g11; _g11 += 1; CID[x[0]] = _c11
    for v in x[6]: CODEID[(x[0], v[0])] = _c11; _c11 += 1
assert _g11 - 1 <= 2075 and _c11 - 1 <= 105420, '회원 3차 블록을 넘음'
# 회원 2차 뒤 묶음 (2026-12-25, 2번이 나눔: 그룹 2221~2250, 값 106401~106600)
_g12, _c12 = 2221, 106401
for gc12 in LATE_GROUPS12:
    x = next(y for y in G if y[0] == gc12)
    GID[x[0]] = _g12; _g12 += 1; CID[x[0]] = _c12
    for v in x[6]: CODEID[(x[0], v[0])] = _c12; _c12 += 1
for key in LATE_FINAL12: CODEID[key] = _c12; _c12 += 1
for gc13 in LATE_GROUPS13:
    x = next(y for y in G if y[0] == gc13)
    GID[x[0]] = _g12; _g12 += 1; CID[x[0]] = _c12
    for v in x[6]: CODEID[(x[0], v[0])] = _c12; _c12 += 1
for key in LATE_FINAL13: CODEID[key] = _c12; _c12 += 1
for gc14, (_g14, _c14) in LATE_GROUPS14.items():
    x = next(y for y in G if y[0] == gc14); GID[gc14] = _g14; CID[gc14] = _c14
    for _n, v in enumerate(x[6]): CODEID[(gc14, v[0])] = _c14 + _n
assert _g12 - 1 <= 2250 and _c12 - 1 <= 106600, '회원 2차 뒤 묶음 블록을 넘음'
def th(p, ko): return f'<th><span class="pc">{pn(p)}</span><br><span class="en">{il(ko)}</span></th>'
body += '<h2 class="g t">2. 회원 도메인 코드 그룹 (SYS_CODE_GROUP 행)</h2>'
body += (f'<div class="box">{il(SEED_NOTE)}</div>' '<div class="box"><b>ID 값은 가상 값이다</b> <span class="warn">[가정]</span><br>'
  '· 시퀀스 시작값: <code>SEQ_CMM_CODE_GROUP</code> START WITH 1001, <code>SEQ_CMM_CODE</code> START WITH 100001 (START WITH는 결정 항목이 아니었다). INCREMENT BY 1, CACHE 20 (선행 결정 1).<br>'
  '· 적재 순서: Flyway V1이 여러 도메인 공통 그룹(<code>OWNER_DOMAIN_CD = SYS</code>) 7개를 먼저 넣고, V2가 회원 그룹 34개를 넣는다. 그래서 ID 순서는 문서 순서(규칙 8)와 다르다.<br>'
  f'· V1과 V2 사이에 DB를 재시작해 캐시 20개가 버려졌다고 가정해 번호가 건너뛴다 (그룹 {GID["PII_RETENTION_REASON"]} → {min(v for k, v in GID.items() if k not in CMM_OWNED)}). 시군구 약 250개도 V1에서 <code>CODE_ID</code>를 차지한다.<br>'
  f'· 법률 검토(2026-11-22)와 컬럼 검토 C-14·C-17·C-43·C-64·C-69·C-85·C-87·C-89(2026-11-23)로 추가한 코드 {len(LATE)}개는 V3 마이그레이션으로 나중에 넣었다고 가정해, 기존 ID를 밀지 않고 {V3_START}부터 받는다: ' + ', '.join(f'<code>{k[1]}</code> {CODEID[k]}' for k in LATE) + '. 컬럼 검토 C-40으로 추가한 그룹 ' + ', '.join(f'<code>{x}</code>(그룹 {GID[x]})' for x in sorted(LATE_GROUPS)) + '도 V3로 넣어 그 뒤 번호를 받는다. 컬럼 검토 C-52·C-60으로 추가한 그룹 ' + ', '.join(f'<code>{x}</code>(그룹 {GID[x]})' for x in LATE_GROUPS2) + '는 C-43 값 뒤 번호를 받는다. C-41로 지운 값 ' + ', '.join(f'<code>{r[0]}.{r[1]}</code>' for r in sorted(RETIRED)) + '의 번호는 비워 둔다. 컬럼 검토 C-64·C-69·C-85·C-87·C-89로 추가한 값(' + ', '.join(f'<code>{k[1]}</code>' for k in LATE_LAST) + ')은 그 그룹들 뒤 번호를, 컬럼 검토 C-87·C-88로 추가한 그룹 ' + ', '.join(f'<code>{x}</code>(그룹 {GID[x]})' for x in LATE_GROUPS3) + '는 맨 끝 번호를 받는다.<br>'
  f'· 상품 컬럼 검토 R-7 C·R-9 B(2026-11-24)로 추가한 사이즈 값 12개와 재입고 정책값 4개는 그 뒤 번호를 받고, 컬럼 검토 C-108·C-111·C-113(2026-11-30)의 정책값 3개와 C-114의 공동현관 출입 방법 그룹(값 4개)은 다시 그 뒤 번호를 받는다. 컬럼 검토 C-131·C-135(2026-11-30)의 직권 탈퇴 사유 2개, 정책값 1개, 탈퇴 구분·외부 분석 삭제 상태 그룹 2개(값 7개)는 상품 도메인 코드(그룹 1081~1120, 값 100601~101035)를 넣은 뒤의 V5로 가정해 그룹 {V5_G}, 값 {V5_C}부터 받는다(상품 ID를 밀지 않음). 컬럼 검토 C-149·C-150(2026-11-30)의 사망 탈퇴 구분 <code>DECEASED</code> {CODEID[("MEMBER_WITHDRAWAL_TYPE", "DECEASED")]}와 직권 사유 <code>ADMIN_IDENTITY_MISUSE</code> {CODEID[("MEMBER_WITHDRAWAL_REASON", "ADMIN_IDENTITY_MISUSE")]}는 V5 뒤 번호를 받고,'
  f' 컬럼 검토 C-153(2026-11-30)의 본인 탈퇴 사유 6개는 다시 그 뒤 번호(' + ', '.join(f'<code>{k[1]}</code> {CODEID[k]}' for k in LATE_FINAL5) + f')를 받는다. 탈퇴 사유의 정렬 순서는 ID 순서와 다르다. 컬럼 검토 C-178(2026-12-01)의 동의 경로 <code>MERGE</code> {CODEID[("CONSENT_PATH", "MERGE")]}는 그 뒤 번호를, 컬럼 검토 C-184(2026-12-02)의 토큰 폐기 사유 <code>WITHDRAWAL_REQUESTED</code> {CODEID[("REFRESH_TOKEN_REVOCATION_REASON", "WITHDRAWAL_REQUESTED")]}는 다시 그 뒤 번호를 받는다.'
  f' 컬럼 검토 C-193(2026-12-02)의 외부 인증 연동 유형 그룹 <code>EXTERNAL_IDENTITY_LOG_TYPE</code>(그룹 {GID["EXTERNAL_IDENTITY_LOG_TYPE"]}, 값 {CID["EXTERNAL_IDENTITY_LOG_TYPE"]}~)은 V5 값 블록이 다 차서 상품이 나중에 더한 그룹(그룹 1141, 값 101061~101063) 뒤 블록(V6)에서 받고, 컬럼 검토 C-205(2026-12-02)의 기기·세션 행 유형 그룹 <code>DEVICE_SESSION_TYPE</code>(그룹 {GID["DEVICE_SESSION_TYPE"]}, 값 {CID["DEVICE_SESSION_TYPE"]}~)은 같은 V6 블록에서 그 뒤 번호를 받는다. 컬럼 검토 C-214(2026-12-02)의 찜 등록 화면 그룹 <code>WISHLIST_SOURCE</code>(그룹 {GID["WISHLIST_SOURCE"]}, 값 {CID["WISHLIST_SOURCE"]}~)도 같은 V6 블록에서 다시 그 뒤 번호를 받는다.'
  f' 컬럼 검토 C-225(2026-12-03)의 결제 수단 그룹 <code>PAYMENT_METHOD</code>(그룹 {GID["PAYMENT_METHOD"]}, 값 {CID["PAYMENT_METHOD"]}~)은 같은 V6 블록 끝 번호를 받는다. 값 목록 주인은 결제이고 결제 도메인이 이 그룹을 재사용한다.'
  f' 컬럼 검토 C-227(2026-12-03)의 행위자 유형 그룹 <code>ACTOR_TYPE</code>(그룹 {GID["ACTOR_TYPE"]}, 값 {CID["ACTOR_TYPE"]}~)도 V7 블록에서 받는다. 여러 도메인이 함께 쓴다.'
  f' 컬럼 검토 C-224(2026-12-03)의 회원 등급 <code>MEMBER_GRADE</code>(그룹 {GID["MEMBER_GRADE"]}, 값 {CID["MEMBER_GRADE"]}~)과 회원 마케팅 태그 <code>MEMBER_TAG</code>(그룹 {GID["MEMBER_TAG"]}, 값 {CID["MEMBER_TAG"]}~)는 V6 값 블록이 다 차서 그 뒤 블록(V7)에서 받는다. 두 그룹의 값은 마스터 테이블 초기 데이터와 같고, 마스터 행이 바뀌면 함께 고친다.'
  f' 컬럼 검토 C-268(2026-12-06)의 동의 경로 <code>UNSUBSCRIBE_LINK</code> {CODEID[("CONSENT_PATH", "UNSUBSCRIBE_LINK")]}와 정책값 <code>UNSUBSCRIBE_LINK_VALID_PERIOD</code> {CODEID[("MEMBER_POLICY", "UNSUBSCRIBE_LINK_VALID_PERIOD")]}는 회원 V7 뒤 자리가 다른 도메인 블록으로 차 있어 클레임 블록(값 102980까지) 뒤 V8 블록(값 102981~103000)에서 받는다.'
  f' 컬럼 검토 C-277(2026-12-07)의 정책값 <code>REFRESH_TOKEN_VALID_PERIOD</code> {CODEID[("MEMBER_POLICY", "REFRESH_TOKEN_VALID_PERIOD")]}도 같은 V8 블록에서 받는다.'
  f' 컬럼 검토 C-294~C-296(2026-12-13)의 정책값 <code>PASSWORD_MIN_LENGTH</code> {CODEID[("MEMBER_POLICY", "PASSWORD_MIN_LENGTH")]}, <code>PASSWORD_MIN_CHAR_TYPES</code> {CODEID[("MEMBER_POLICY", "PASSWORD_MIN_CHAR_TYPES")]}, <code>PASSWORD_RESET_LINK_VALID_PERIOD</code> {CODEID[("MEMBER_POLICY", "PASSWORD_RESET_LINK_VALID_PERIOD")]}와 토큰 폐기 사유 <code>PASSWORD_RESET</code> {CODEID[("REFRESH_TOKEN_REVOCATION_REASON", "PASSWORD_RESET")]}도 같은 V8 블록에서 받는다.'
  f' 재입고 알림 신청 경로 그룹 <code>RESTOCK_REQUEST_SOURCE</code>(그룹 {GID["RESTOCK_REQUEST_SOURCE"]}, 값 {CID["RESTOCK_REQUEST_SOURCE"]}~, 2026-12-20 주문 OC-51 B 반영)는 다른 도메인 블록 뒤 V9 블록(값 104741~104760)에서 받는다.'
  f' 사이즈 그룹 4개와 <code>FIT</code>은 상품과 함께 써서 소유 도메인이 <code>SYS</code>이지만, 처음 V2로 넣었으므로 ID는 그대로다.<br>'
  f'· 회원 정책 그룹에서 결제 <code>PAYMENT_POLICY</code>로 옮긴 결제 실패 3개(' + ', '.join(f'<code>{k}</code> {v}' for k, v in RETIRED_POLICY_IDS.items()) + ')의 번호는 빈 자리로 남겨 다시 쓰지 않는다 (공통 CM-28 B, C-276 A).<br>'
  f'· 결과: <code>CODE_GROUP_ID</code> 1001~{LAST_G}, <code>CODE_ID</code> 100001~{LAST_C}, V8 {V8_FIRST_C}~{V8_LAST}, V9 그룹 {V9_G}~{g - 1}·값 {V9_FIRST_C}~{c - 1}. 검토할 때는 이 ID로 알려 주면 된다.</div>')
body += ('<table style="table-layout:fixed"><colgroup><col style="width:5%"><col style="width:15%"><col style="width:17%"><col style="width:6%"><col style="width:7%"><col style="width:12%"><col style="width:24%"><col style="width:4%"><col style="width:3%"><col style="width:7%"></colgroup><tr>'
         + th('CODE_GROUP_ID','그룹 ID') + th('CODE_GROUP_CD','그룹 코드') + th('CODE_GROUP_NM','한글 이름 (영문 이름)') + th('OWNER_DOMAIN_CD','소유 도메인')
         + th('CHECK_CONSTRAINT_YN','CHECK 적용') + th('ATTR1~5_NM','추가 속성 의미') + th('CODE_GROUP_DESC','설명 (쓰는 컬럼)') + th('USE_YN','사용')
         + '<th>확정</th><th>메모</th></tr>')
assert {x[0] for x in G if x[5]} == set(ATTR_FMT), {x[0] for x in G if x[5]} ^ set(ATTR_FMT)
for gc in ATTR_FMT: assert len(ATTR_FMT[gc]) == len(next(x for x in G if x[0] == gc)[5]), gc
for gi, (gc, ko, en, cols, ck, attrs, vals, note) in enumerate(G, 1):
    body += (f'<tr><td class="n">{GID[gc]}</td><td class="p">{pn(gc)}</td><td>{ln(ko, en)}</td><td class="ty">{"SYS" if gc in CMM_OWNED or gc in CMM_SHARED else "MBR"}</td><td class="n">{ck}</td>'
             f'<td>{"<br>".join(f"ATTR{i+1}_NM: {il(x + attr_fmt(gc, i))}" for i, x in enumerate(attrs))}</td><td>{il(cols)}</td><td class="n">Y</td>{CKS}</tr>')
body += '</table>'
body += '<h3>SYS_CODE로 관리하지 않는 회원 도메인 코드 컬럼</h3><table><tr><th>컬럼</th><th>이유</th></tr>' + ''.join(f'<tr><td>{il(a)}</td><td>{il(b)}</td></tr>' for a, b in NOT_CMM) + '</table>'
# 3. 값 (SYS_CODE 행, DB 컬럼 그대로)
body += '<h2 class="g t">3. 코드 값 (SYS_CODE 행)</h2>'
nv = 0
for gi, (gc, ko, en, cols, ck, attrs, vals, note) in enumerate(G, 1):
    nA = len(attrs)
    phw = 13 if nA < 2 else (7 if nA < 4 else 5)  # 차수 칸 (C-226): 추가 속성이 많은 표는 좁게
    aw = 8 if nA < 4 else 4  # 정책 그룹 ATTR 5칸 (C-276 A)
    w = 37 - aw * nA - phw
    body += f'<div style="page-break-inside:avoid"><h3>CODE_GROUP_ID {GID[gc]} · {gc} — {il(ko)} <span style="font-weight:400;color:#666">· CHECK {ck} · 근거 {il(note)}</span></h3>'
    if not vals:
        body += f'<p>{il(note)} · <code>CODE_ID</code> {CID[gc]}~{CID[gc]+249} 차지 (가정)</p></div>'; continue
    body += ('<table style="table-layout:fixed"><colgroup><col style="width:6%"><col style="width:7%"><col style="width:16%"><col style="width:18%">' + f'<col style="width:{w}%">' + ''.join(f'<col style="width:{aw}%">' for _ in attrs) +
             '<col style="width:5%"><col style="width:4%"><col style="width:' + str(phw) + '%"><col style="width:3%"><col style="width:4%"></colgroup><tr>'
             + th('CODE_ID','코드 ID') + th('CODE_GROUP_ID','그룹 ID') + th('CODE_CD','코드 값') + th('CODE_NM','한글 이름 (영문 이름)') + th('CODE_DESC','설명')
             + ''.join(th(f'ATTR{i+1}_VAL', a) for i, a in enumerate(attrs)) + th('SORT_SN','정렬') + th('USE_YN','사용') + '<th>차수</th><th>확정</th><th>메모</th></tr>')
    for vi, (c, k, e, d, av) in enumerate(vals, 1):
        nv += 1
        cf = ' class="cf"' if '[' in note and ('제안' in note or '확인' in note) else ''
        body += (f'<tr{cf}><td class="n">{CODEID[(gc, c)]}</td><td class="n">{GID[gc]}</td><td class="p">{pn(c)}</td><td>{ln(k, e)}</td><td>{desc_html(d)}</td>'
                 + ''.join(f'<td class="p">{pn(a)}</td>' if re.fullmatch(r'[A-Z_]+', a or '') else f'<td>{il(a)}</td>' for a in (av + [""] * nA)[:nA]) + f'<td class="n">{vi}</td><td class="n">Y</td><td class="ph">{vphase_all(cols, c)}</td>' + (f'<td class="ck on">☑</td><td class="memo"></td>' if '[확정' in d else CKS) + '</tr>')
    body += '</table></div>'
body = body.replace('<div class="box"><b>검토 방법</b>', f'<div class="box">코드 그룹 {len(G)}개 · 코드 값 {{NV}}개 (시군구 제외)</div><div class="box"><b>검토 방법</b>', 1).replace('{NV}', str(nv))
open(OUT, 'w', encoding='utf-8').write(f'<!doctype html><html lang="ko"><head><meta charset="utf-8"><title>SYS_CODE 회원 도메인 코드</title><style>{CSS}</style></head><body>{body}</body></html>')
print(len(G), nv)
import json
json.dump({gc: {'gid': GID[gc], 'codes': {v[0]: CODEID[(gc, v[0])] for v in vals}} for gc, ko, en, cols, ck, attrs, vals, note in G},
          open(os.path.join(os.path.dirname(OUT), 'code_ids.json'), 'w'), ensure_ascii=False)
# 컬럼정의서(cols/render.py)가 CHECK 없는 공통코드 그룹의 값 행을 그리려고 읽는다 (2026-11-30, 지시 규칙 4)
json.dump({gc: {'ko': ko, 'cols': cols, 'vals': [[v[0], v[1], v[2], v[3]] for v in vals]} for gc, ko, en, cols, ck, attrs, vals, note in G},
          open(os.path.join(os.path.dirname(OUT), 'code_values.json'), 'w'), ensure_ascii=False)
import sys as _s, os as _o; _s.path.insert(0, _o.path.join(_o.path.dirname(_o.path.abspath(__file__)), '..', 'util')); import build_state as _bs; _bs.codes_file(OUT)  # DB에 들어 있는 값 수 (2026-12-25)
