# ADM DDL 대응 파일 (구현 결정 IM-10 A, IM-11 A). ddl/gen.py --stub이 키를 더하고, 값은 손으로 적는다.
# 값: [('CK', 이름, 식) | ('UK'|'IX', 이름, '컬럼, 컬럼' 또는 '(식)') | ('FK', 이름, '컬럼', 부모 테이블, '부모 컬럼')
#      | ('APP'|'BATCH'|'NOTE', 설명) | ('AUTO', 설명)] 의 목록. None = 아직 안 옮김. APP 앱 검사, BATCH 매일 검증, NOTE 설명, AUTO 다른 칸에서 만듦.
# 키 해시는 정의서 문장 sha1 앞 10자라, 문장이 바뀌면 새 키가 생기고 옛 키는 --stub 출력에 "사라진 키"로 나온다.
ROWS = {
    # ADMIN_USER_STATUS_CD = 'LOCKED'이면 LOCK_REASON_CD IS NOT NULL, 그 밖의 상태면 LOCK_REASON_CD IS NULL (AD-4 A)
    ('ADM_USER', 'ck', 'a26923c45a'): None,
    # ADMIN_USER_STATUS_CD = 'RETIRED'이면 PII_RETENTION_BASE_DT IS NOT NULL (기산일 = 퇴사일, AD-7 A). NULL이면 막는다
    ('ADM_USER', 'ck', '85422f6078'): None,
    # UK UK_ADM_USER_LOGIN_ID (LOGIN_ID) (재사용 금지, AD-2 A)
    ('ADM_USER', 'ix', 'c7b14a9cbc'): None,
    # UK UK_ADM_USER_EMPLOYEE_NO (EMPLOYEE_NO) (AD-2 A)
    ('ADM_USER', 'ix', '97402f54de'): None,
    # UK UK_ADM_USER_MOBILE_PHONE_NUMBER_HASH (MOBILE_PHONE_NUMBER_HASH) (공유 방지, 파기 뒤 NULL은 중복 허용, AD-3 A)
    ('ADM_USER', 'ix', 'fac54e67e5'): None,
    # IX IX_ADM_USER_EMAIL_HASH (EMAIL_HASH) (AD-3 A)
    ('ADM_USER', 'ix', '19834ede59'): None,
    # IX IX_ADM_USER_ADMIN_USER_STATUS_CD_LAST_LOGIN_AT (ADMIN_USER_STATUS_CD, LAST_LOGIN_AT) (장기 미사용 잠금 배치, AD-6 A)
    ('ADM_USER', 'ix', 'e8646b15a2'): None,
    # IX IX_ADM_USER_PII_RETENTION_END_DT (PII_RETENTION_END_DT) (파기 배치, 선행 7)
    ('ADM_USER', 'ix', '9ecf4bbd1f'): None,
    # ENDED_AT IS NULL이면 SESSION_END_REASON_CD IS NULL, ENDED_AT IS NOT NULL이면 SESSION_END_REASON_CD IS NOT NULL (AD-15 A)
    ('ADM_SESSION', 'ck', 'a9c755808c'): None,
    # ABSOLUTE_EXPIRES_AT > ISSUED_AT
    ('ADM_SESSION', 'ck', '0b03ca37b1'): None,
    # UK UK_ADM_SESSION_SESSION_TOKEN_HASH (SESSION_TOKEN_HASH) (AD-15 A)
    ('ADM_SESSION', 'ix', '870f092e96'): None,
    # IX IX_ADM_SESSION_ADMIN_USER_ID_ENDED_AT (ADMIN_USER_ID, ENDED_AT) (FK, 퇴사·잠금 때 열린 세션 종료)
    ('ADM_SESSION', 'ix', '9e14cff207'): None,
    # IX IX_ADM_SESSION_ENDED_AT_LAST_ACTIVITY_AT (ENDED_AT, LAST_ACTIVITY_AT) (만료 정리·90일 삭제 배치)
    ('ADM_SESSION', 'ix', 'ec963930d9'): None,
    # UK UK_ADM_ROLE_ROLE_CD (ROLE_CD) (재사용 금지, AD-12 A)
    ('ADM_ROLE', 'ix', '7dedaac0b2'): None,
    # UK UK_ADM_PERMISSION_MENU_CD_PERMISSION_ACTION_CD (MENU_CD, PERMISSION_ACTION_CD) (AD-8 A)
    ('ADM_PERMISSION', 'ix', '84b826c8df'): None,
    # IX IX_ADM_ROLE_PERMISSION_PERMISSION_ID (PERMISSION_ID) (FK, "이 권한을 가진 역할" 조회)
    ('ADM_ROLE_PERMISSION', 'ix', 'cd7e403e9c'): None,
    # VALID_TO_AT IS NULL OR VALID_TO_AT > VALID_FROM_AT (AD-11 A)
    ('ADM_USER_ROLE', 'ck', '96b411c143'): None,
    # REVOKED_AT IS NULL이면 REVOKE_REASON_CD IS NULL, REVOKED_AT IS NOT NULL이면 REVOKE_REASON_CD IS NOT NULL (AD-11 A). 회수 관리자는 
    # 회수 때 애플리케이션이 채운다
    ('ADM_USER_ROLE', 'ck', 'ca6a379545'): None,
    # REVOKE_REASON_CD = 'OTHER'이면 REVOKE_REASON_CN IS NOT NULL
    ('ADM_USER_ROLE', 'ck', 'fe580d9955'): None,
    # UK 함수 인덱스: UK_ADM_USER_ROLE_ACTIVE ((CASE WHEN REVOKED_AT IS NULL THEN ADMIN_USER_ID END), (CASE WHEN REVOKED_AT IS NULL
    #  THEN ROLE_ID END)) (같은 관리자·역할에 회수되지 않은 행 1개, AD-11 A, MY-8 A)
    ('ADM_USER_ROLE', 'ix', 'e74e00c776'): None,
    # IX IX_ADM_USER_ROLE_ADMIN_USER_ID_VALID_TO_AT (ADMIN_USER_ID, VALID_TO_AT) (FK, 로그인 때 효력 있는 역할 조회)
    ('ADM_USER_ROLE', 'ix', '7df92fef94'): None,
    # IX IX_ADM_USER_ROLE_ROLE_ID (ROLE_ID) (FK)
    ('ADM_USER_ROLE', 'ix', '407bdacad4'): None,
    # IX IX_ADM_USER_ROLE_GRANTED_BY_ADMIN_USER_ID (GRANTED_BY_ADMIN_USER_ID) (FK)
    ('ADM_USER_ROLE', 'ix', '0da9cfc657'): None,
    # IX IX_ADM_USER_ROLE_REVOKED_BY_ADMIN_USER_ID (REVOKED_BY_ADMIN_USER_ID) (FK)
    ('ADM_USER_ROLE', 'ix', '832b713315'): None,
    # IX IX_ADM_USER_ROLE_REVOKED_AT (REVOKED_AT) (1년 뒤 삭제 배치)
    ('ADM_USER_ROLE', 'ix', '9d910322bb'): None,
    # 대상 정확히 하나 (선행 6, AD-13 A, AD-14 A): ALL_TARGET_YN = 'Y'이면 WAREHOUSE_ID IS NULL AND BRAND_ID IS NULL. ALL_TARGET_YN = 'N'
    # 이면 SCOPE_TYPE_CD = 'WAREHOUSE'일 때 WAREHOUSE_ID IS NOT NULL AND BRAND_ID IS NULL, SCOPE_TYPE_CD = 'BRAND'일 때 BRAND_ID IS 
    # NOT NULL AND WAREHOUSE_ID IS NULL
    ('ADM_USER_SCOPE', 'ck', 'cf58632575'): None,
    # VALID_TO_AT IS NULL OR VALID_TO_AT > VALID_FROM_AT
    ('ADM_USER_SCOPE', 'ck', '66804895a6'): None,
    # REVOKED_AT IS NULL이면 REVOKE_REASON_CD IS NULL, REVOKED_AT IS NOT NULL이면 REVOKE_REASON_CD IS NOT NULL (AD-14 A)
    ('ADM_USER_SCOPE', 'ck', '77a8f56381'): None,
    # REVOKE_REASON_CD = 'OTHER'이면 REVOKE_REASON_CN IS NOT NULL
    ('ADM_USER_SCOPE', 'ck', 'fe580d9955'): None,
    # UK 함수 인덱스: UK_ADM_USER_SCOPE_ACTIVE ((CASE WHEN REVOKED_AT IS NULL THEN ADMIN_USER_ID END), (CASE WHEN REVOKED_AT IS NUL
    # L THEN SCOPE_TYPE_CD END), (CASE WHEN REVOKED_AT IS NULL THEN COALESCE(WAREHOUSE_ID, BRAND_ID, 0) END)) (같은 관리자·유형·대상에 회
    # 수되지 않은 행 1개, 전체 행은 대상 0, AD-14 A, MY-8 A)
    ('ADM_USER_SCOPE', 'ix', '50af08d8f2'): None,
    # IX IX_ADM_USER_SCOPE_ADMIN_USER_ID_SCOPE_TYPE_CD (ADMIN_USER_ID, SCOPE_TYPE_CD) (FK, 화면 조회)
    ('ADM_USER_SCOPE', 'ix', '1e451e0963'): None,
    # IX IX_ADM_USER_SCOPE_WAREHOUSE_ID (WAREHOUSE_ID) (FK)
    ('ADM_USER_SCOPE', 'ix', '4cbb242e02'): None,
    # IX IX_ADM_USER_SCOPE_BRAND_ID (BRAND_ID) (FK)
    ('ADM_USER_SCOPE', 'ix', '06ee7d67ab'): None,
    # IX IX_ADM_USER_SCOPE_GRANTED_BY_ADMIN_USER_ID (GRANTED_BY_ADMIN_USER_ID) (FK)
    ('ADM_USER_SCOPE', 'ix', '249a07eed5'): None,
    # IX IX_ADM_USER_SCOPE_REVOKED_BY_ADMIN_USER_ID (REVOKED_BY_ADMIN_USER_ID) (FK)
    ('ADM_USER_SCOPE', 'ix', '5c6f838f3c'): None,
    # IX IX_ADM_USER_SCOPE_REVOKED_AT (REVOKED_AT) (1년 뒤 삭제 배치)
    ('ADM_USER_SCOPE', 'ix', '051b39816b'): None,
    # 사건 유형별 필수 (AD-19 A): 계정 생성·잠금·해제·퇴사 = 대상 관리자 NOT NULL, 역할·권한·범위 컬럼 NULL. 역할 부여·회수·기간 변경 = 대상 관리자·역할·관리자-역할 행 번호 NOT NULL
    # , 권한·범위 컬럼 NULL. 범위 부여·회수·기간 변경 = 대상 관리자·범위 유형·전체 여부·관리자-담당 범위 행 번호 NOT NULL, 역할·권한 NULL. 역할-권한 추가·삭제 = 역할·권한 NOT NULL, 
    # 대상 관리자·범위 컬럼 NULL. 역할 생성·사용 중지 = 역할 NOT NULL, 나머지 대상 NULL
    ('ADM_PERMISSION_CHANGE_HIST', 'ck', '1352623893'): None,
    # 범위 사건에서 ALL_TARGET_YN = 'Y'이면 창고·브랜드 FK 모두 NULL, N이면 범위 유형에 맞는 FK 하나만 NOT NULL (관리자-담당 범위와 같은 조건)
    ('ADM_PERMISSION_CHANGE_HIST', 'ck', 'ddf3d05877'): None,
    # PERMISSION_CHANGE_REASON_CD = 'OTHER'이면 PERMISSION_CHANGE_REASON_CN IS NOT NULL
    ('ADM_PERMISSION_CHANGE_HIST', 'ck', '2e9d892ce5'): None,
    # PROCESSED_BY_ADMIN_USER_ID IS NULL이면 PERMISSION_CHANGE_REASON_CD IN ('LOGIN_FAIL_EXCEEDED', 'LONG_INACTIVE') (자동 잠금만 처리 
    # 관리자 없음)
    ('ADM_PERMISSION_CHANGE_HIST', 'ck', 'e97b7c2024'): None,
    # IX IX_ADM_PERMISSION_CHANGE_HIST_TARGET_ADMIN_USER_ID_PROCESSED_AT (TARGET_ADMIN_USER_ID, PROCESSED_AT) (FK, 관리자별 기록)
    ('ADM_PERMISSION_CHANGE_HIST', 'ix', '4fcaba7a63'): None,
    # IX IX_ADM_PERMISSION_CHANGE_HIST_ROLE_ID_PROCESSED_AT (ROLE_ID, PROCESSED_AT) (FK, 역할별 기록)
    ('ADM_PERMISSION_CHANGE_HIST', 'ix', '707307062c'): None,
    # IX IX_ADM_PERMISSION_CHANGE_HIST_PERMISSION_ID (PERMISSION_ID) (FK, "다운로드 권한을 받은 사람" 점검)
    ('ADM_PERMISSION_CHANGE_HIST', 'ix', 'fabbf1c60a'): None,
    # IX IX_ADM_PERMISSION_CHANGE_HIST_WAREHOUSE_ID (WAREHOUSE_ID) (FK)
    ('ADM_PERMISSION_CHANGE_HIST', 'ix', 'c59ace191e'): None,
    # IX IX_ADM_PERMISSION_CHANGE_HIST_BRAND_ID (BRAND_ID) (FK)
    ('ADM_PERMISSION_CHANGE_HIST', 'ix', '8db084bdd5'): None,
    # IX IX_ADM_PERMISSION_CHANGE_HIST_PROCESSED_BY_ADMIN_USER_ID (PROCESSED_BY_ADMIN_USER_ID) (FK)
    ('ADM_PERMISSION_CHANGE_HIST', 'ix', '80c9cae077'): None,
    # IX IX_ADM_PERMISSION_CHANGE_HIST_PROCESSED_AT (PROCESSED_AT) (3년 삭제 배치)
    ('ADM_PERMISSION_CHANGE_HIST', 'ix', '0b62ab22e1'): None,
}
COL = {
    # 사람이 로그인할 때 쓰는 이름. 영문 소문자·숫자·점·밑줄 4~50자 (CK REGEXP_LIKE(LOGIN_ID, '^[a-z0-9._]{4,50}$', 'c')). 행을 지우지 않으므로 퇴사자 ID도 UK가 재사
    # 용을 막는다 (AD-2 A). 예: md.kim.
    ('ADM_USER', 'LOGIN_ID', 'CK (형식)'): None,
    # 영문 대문자·숫자·밑줄 (CK REGEXP_LIKE(ROLE_CD, '^[A-Z][A-Z0-9_]{1,29}$', 'c')). 재사용하지 않는다 (AD-12 A). 예: SUPER_ADMIN, MD, PRICE_AP
    # PROVER.
    ('ADM_ROLE', 'ROLE_CD', 'CK (형식)'): None,
    # 화면 하나의 코드. 영문 대문자·숫자·밑줄 (CK REGEXP_LIKE(MENU_CD, '^[A-Z][A-Z0-9_]{1,49}$', 'c')). 앞부분을 도메인 접두어로 쓴다 (AD-8 A). 예: PRD_STYL
    # E_APPROVAL, ORDER_LIST.
    ('ADM_PERMISSION', 'MENU_CD', 'CK (형식)'): None,
}
GEN = {
}
TABLE = {}
