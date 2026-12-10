-- V2__sys_admin.sql: ADM 1차 테이블 8개 (tools/pdfgen/ddl/gen.py가 adm 단일 출처에서 생성, 손으로 고치지 않는다)
-- 구현 결정 IM-4 A·IM-8 A·IM-10~IM-15. 정식 배포 전까지 다시 생성해 덮어쓴다.

CREATE TABLE SYS_ADMIN_USER (
  ADMIN_USER_ID BIGINT NOT NULL AUTO_INCREMENT COMMENT '관리자 고유 식별 번호 | Administrator User Unique Identifier | 다른 도메인 행위자 컬럼(CREATED_BY 등)에는 유형 ADMIN과 이 번호를 문자로 넣는다 (선행 8).',
  LOGIN_ID VARCHAR(50) NOT NULL COMMENT '관리자 로그인 ID | Administrator Login Identifier | 사람이 로그인할 때 쓰는 이름. 영문 소문자·숫자·점·밑줄 4~50자 (CK REGEXP_LIKE(LOGIN_ID, ''^[a-z0-9._]{4,50}$'', ''c'')). 행을 지우지 않으므로 퇴사자 ID도 UK가 재사용을 막는다 (AD-2 A). 예: md.kim.',
  EMPLOYEE_NO VARCHAR(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL COMMENT '사번 | Employee Number | 인사 시스템의 사번. 로그인 ID와 따로 둔다 (AD-2 A). 예: E20210034.',
  ADMIN_NM VARCHAR(34) NOT NULL COMMENT '관리자 이름 | Administrator Name | 실명. 평문 + 저장 암호화 (회원 C-72와 같음). 작업 로그·다른 도메인 기록(승인자·처리자 등)을 사람으로 읽을 때 필요해 퇴사 뒤에도 계정 행과 함께 남긴다. 그 기록이 남아 있는 동안 처리 목적이 끝나지 않는다 (AD-7 A, AD-28 A, 개인정보 보호법 21조 1항)',
  ADMIN_USER_STATUS_CD VARCHAR(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL COMMENT '관리자 계정 상태 코드 | Administrator Account Status Code | 대기(발급 뒤 첫 로그인 전), 사용, 잠금, 퇴사 (AD-4 A). 상태 전이는 UPDATE 조건에 이전 상태를 넣어 막는다(0행이면 거절, 배송 DC-174 A와 같은 방식). 퇴사 트랜잭션은 역할·범위 회수와 세션 종료를 함께 한다 (AD-7 A).',
  LOCK_REASON_CD VARCHAR(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NULL COMMENT '계정 잠금 사유 코드 | Account Lock Reason Code | 잠금일 때만 값, 그 밖에는 NULL (CHECK). 사유마다 해제 절차가 다르다: 인증 실패 초과는 본인 재설정, 장기 미사용은 부서장 확인, 관리자 정지는 최고 관리자 해제 (AD-4 A).',
  STATUS_CHANGED_AT DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '관리자 계정 상태 변경 일시 | Administrator Account Status Changed At | 발급 때와 상태가 실제로 바뀔 때만 기록한다. 지난 상태 변경은 권한 변경 이력(잠금·해제·퇴사 사건)에서 찾는다 (AD-4 A, AD-19 A).',
  MOBILE_PHONE_NUMBER_ENC VARBINARY(49) NULL COMMENT '관리자 휴대폰 번호 암호문 | Administrator Mobile Phone Number Ciphertext | 2차 인증 문자(16-5 C)를 보낼 때 복호화한다. AES-256-GCM, KMS 봉투 암호화 (선행 5, AD-3 A). 퇴사 다음 날 파기 때 NULL (AD-7 A, AD-27 A). 사용 중 계정은 필수(애플리케이션 검사, 선행 7).',
  MOBILE_PHONE_NUMBER_HASH BINARY(32) NULL COMMENT '관리자 휴대폰 번호 검색용 해시 | Administrator Mobile Phone Number Search Hash | HMAC-SHA256 + 정규화. 한 번호로 여러 계정을 만들어 2차 인증을 돌려쓰는 것을 막는다(UK, AD-3 A). 파기 때 NULL.',
  EMAIL_ENC VARBINARY(283) NULL COMMENT '관리자 회사 이메일 주소 암호문 | Administrator Company Email Address Ciphertext | 비밀번호 재설정·알림용 회사 이메일. 회원과 같은 방식 (선행 5, AD-3 A). 파기 때 NULL.',
  EMAIL_HASH BINARY(32) NULL COMMENT '관리자 회사 이메일 주소 검색용 해시 | Administrator Company Email Address Search Hash | HMAC-SHA256 + 정규화. 일반 IX (AD-3 A). 파기 때 NULL.',
  HASH_KEY_VER VARCHAR(10) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL COMMENT '검색용 해시 계산 HMAC 키 버전 | Search Hash HMAC Key Version | 두 해시를 계산한 HMAC 키 버전. 키를 바꿀 때 무중단으로 다시 계산한다 (회원 C-25와 같음).',
  PASSWORD_HASH VARCHAR(255) NOT NULL COMMENT '관리자 비밀번호 해시 | Administrator Password Hash | Argon2id (선행 5-6, 회원 C-70). 발급 때는 임시 비밀번호 해시이고 상태 대기에서 첫 로그인 때 바꾸게 한다 (AD-4 A, AD-5 A).',
  PASSWORD_CHANGED_AT DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '비밀번호 변경 일시 | Password Changed At | 만료 예정일은 이 값 + 정책값(ADMIN_POLICY의 비밀번호 만료 기간)으로 계산하고 컬럼을 두지 않는다 (AD-5 A).',
  PREVIOUS_PASSWORD_HASH_JSON JSON NULL COMMENT '최근 비밀번호 해시 목록 | Previous Password Hash List | 최근 n개(정책값) 비밀번호의 Argon2id 해시 배열. 새 비밀번호가 이 중 하나와 같으면 거부한다. 개수는 애플리케이션이 맞춘다 (AD-5 A). 예: ["$argon2id$v=19$…", …].',
  LOGIN_FAIL_CNT INT NOT NULL DEFAULT 0 COMMENT '연속 인증 실패 횟수 | Consecutive Authentication Failure Count | 비밀번호 실패와 2차 인증 실패를 함께 센다. 실패는 조건부 UPDATE로 1 올리고 기준(정책값)에 닿으면 같은 문장에서 잠금(사유 인증 실패 초과)으로 바꾼다. 성공하면 0 (AD-6 A, 5조 6항).',
  LAST_LOGIN_FAIL_AT DATETIME(6) NULL COMMENT '마지막 인증 실패 일시 | Last Authentication Failure At | 가장 최근 실패 시각 (AD-6 A). 실패 목록은 SYS 접속기록에 있다 (AD-18 A).',
  LAST_LOGIN_AT DATETIME(6) NULL COMMENT '마지막 로그인 성공 일시 | Last Login Success At | 2차 인증까지 마친 마지막 로그인 시각. 매일 배치가 이 값(없으면 CREATED_AT)이 정책값보다 오래된 사용 중 계정을 잠근다(사유 장기 미사용, AD-6 A).',
  PII_RETENTION_REASON_CD VARCHAR(30) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NULL COMMENT '개인정보 보유 사유 코드 | Personal Information Retention Reason Code | CMM_CODE 보유 기간 코드 (선행 결정 7).',
  PII_RETENTION_BASE_DT DATE NULL COMMENT '개인정보 보유 기간 기산 일자 | Personal Information Retention Base Date | 행의 법정 보유 사유에 따른 기산일. 이름은 후보.',
  PII_RETENTION_END_DT DATE NULL COMMENT '개인정보 파기 예정 일자 | Personal Information Retention End Date | 지나면 일 배치가 개인정보 컬럼만 NULL (선행 7).',
  PII_PURGED_AT DATETIME(6) NULL COMMENT '개인정보 파기 완료 일시 | Personal Information Purged At',
  CREATED_BY_TYPE_CD VARCHAR(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL COMMENT '생성 행위자 유형 코드 | Created By Actor Type Code | MEMBER, ADMIN, SYSTEM, BATCH, EXTERNAL, GUEST (선행 결정 8).',
  CREATED_BY VARCHAR(100) NOT NULL COMMENT '생성 행위자 식별자 | Created By Actor Identifier | 유형에 따른 회원 ID, 관리자 ID, 업체 코드 등.',
  CREATED_AT DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '행 생성 일시 | Created At',
  UPDATED_BY_TYPE_CD VARCHAR(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NULL COMMENT '최종 수정 행위자 유형 코드 | Updated By Actor Type Code | 수정 전에는 NULL (규칙 1).',
  UPDATED_BY VARCHAR(100) NULL COMMENT '최종 수정 행위자 식별자 | Updated By Actor Identifier | 수정 전에는 NULL (규칙 1).',
  UPDATED_AT DATETIME(6) NULL COMMENT '행 최종 수정 일시 | Updated At | 수정 전에는 NULL (규칙 1).',
  CONSTRAINT PK_SYS_ADMIN_USER PRIMARY KEY (ADMIN_USER_ID),
  CONSTRAINT CK_SYS_ADMIN_USER_ADMIN_USER_STATUS_CD CHECK (ADMIN_USER_STATUS_CD IN ('PENDING', 'ACTIVE', 'LOCKED', 'RETIRED')),
  CONSTRAINT CK_SYS_ADMIN_USER_LOCK_REASON_CD CHECK (LOCK_REASON_CD IN ('LOGIN_FAIL_EXCEEDED', 'LONG_INACTIVE', 'ADMIN_SUSPENDED')),
  CONSTRAINT CK_SYS_ADMIN_USER_LOGIN_FAIL_CNT CHECK (LOGIN_FAIL_CNT >= 0),
  CONSTRAINT CK_SYS_ADMIN_USER_PII_RETENTION_REASON_CD CHECK (PII_RETENTION_REASON_CD IN ('ADMIN_RETIRED')),
  CONSTRAINT CK_SYS_ADMIN_USER_CREATED_BY_TYPE_CD CHECK (CREATED_BY_TYPE_CD IN ('MEMBER', 'ADMIN', 'SYSTEM', 'BATCH', 'EXTERNAL', 'GUEST')),
  CONSTRAINT CK_SYS_ADMIN_USER_UPDATED_BY_TYPE_CD CHECK (UPDATED_BY_TYPE_CD IN ('MEMBER', 'ADMIN', 'SYSTEM', 'BATCH', 'EXTERNAL', 'GUEST'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='관리자 계정 | Administrator User | 관리자(내부 직원) 한 명마다 1행. 회원 테이블과 나눈다 (선행 16-1 A). 외부 사용자 계정은 없다 (16-4 A). 다른 도메인의 승인자·담당자·처리자 FK(…_ADMIN_USER_ID, …_ADMIN_ID)와 행위자 기록(ADMIN + 이 ID)이 이 행을 가리키므로 행을 지우지 않고 상태 코드로 처리한다 (선행 4-2, AD-1 A). 계정은 사람마다 발급하고 공유하지 않는다 (안전성 확보조치 기준 5조 4항, AD-2 A). 소속 부서 컬럼은 두지 않는다. 담당 업무는 역할·담당 범위로 나타낸다 (AD-22 A). 예: MD 관리자 7번 md.kim, 사번 E20210034.';

CREATE TABLE SYS_ADMIN_SESSION (
  ADMIN_SESSION_ID BIGINT NOT NULL AUTO_INCREMENT COMMENT '관리자 세션 고유 식별 번호 | Administrator Session Unique Identifier',
  ADMIN_USER_ID BIGINT NOT NULL COMMENT '관리자 식별 번호 | Administrator User Identifier',
  SESSION_TOKEN_HASH BINARY(32) NOT NULL COMMENT '세션 토큰 해시 | Session Token Hash | 브라우저 쿠키에 준 무작위 토큰의 SHA-256 해시. 원문은 저장하지 않는다 (AD-15 A, 회원 리프레시 토큰과 같은 방식).',
  ISSUED_AT DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '세션 발급 일시 | Session Issued At | 비밀번호 확인을 마치고 세션을 만든 시각.',
  ABSOLUTE_EXPIRES_AT DATETIME(6) NOT NULL COMMENT '세션 절대 만료 일시 | Session Absolute Expiration At | 발급 + 정책값(ADMIN_POLICY의 세션 절대 만료 시간). 활동이 있어도 이 시각 뒤에는 다시 로그인한다 (AD-15 A). 발급 일시보다 뒤 (CHECK).',
  LAST_ACTIVITY_AT DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '마지막 활동 일시 | Last Activity At | 마지막 요청 시각. 1분에 한 번만 UPDATE. 이 값 + 비활동 한도(정책값)가 지나면 자동 차단 (6조 4항, AD-15 A).',
  SECOND_FACTOR_VERIFIED_AT DATETIME(6) NULL COMMENT '2차 인증 완료 일시 | Second Factor Verified At | 휴대폰 인증번호(SYS_VERIFICATION_CODE, 목적 관리자 로그인) 확인 시각. NULL이면 2차 인증 화면만 쓸 수 있다. 로그인마다 받고 신뢰 기기는 없다 (16-5 C, AD-16 A).',
  LOGIN_IP VARCHAR(45) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL COMMENT '로그인 요청 IP 주소 | Login Request IP Address | IPv4·IPv6. 허용 대역 제한은 인프라(방화벽·VPN)가 하고 DB에는 기록만 둔다 (6조 1항, AD-17 A).',
  USER_AGENT_VAL VARCHAR(500) NULL COMMENT '브라우저 정보 | Browser User Agent | 요청 User-Agent 머리글. 500자를 넘으면 자른다.',
  ENDED_AT DATETIME(6) NULL COMMENT '세션 종료 일시 | Session Ended At | 종료 사유와 함께 NULL / NOT NULL (CHECK). 만료를 다음 요청이나 정리 배치가 발견하면 그때 채운다 (AD-15 A).',
  SESSION_END_REASON_CD VARCHAR(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NULL COMMENT '세션 종료 사유 코드 | Session End Reason Code | 로그아웃, 비활동 만료, 절대 만료, 강제 종료, 계정 잠금·퇴사 (AD-15 A).',
  CREATED_BY_TYPE_CD VARCHAR(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL COMMENT '생성 행위자 유형 코드 | Created By Actor Type Code | MEMBER, ADMIN, SYSTEM, BATCH, EXTERNAL, GUEST (선행 결정 8).',
  CREATED_BY VARCHAR(100) NOT NULL COMMENT '생성 행위자 식별자 | Created By Actor Identifier | 유형에 따른 회원 ID, 관리자 ID, 업체 코드 등.',
  CREATED_AT DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '행 생성 일시 | Created At',
  UPDATED_BY_TYPE_CD VARCHAR(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NULL COMMENT '최종 수정 행위자 유형 코드 | Updated By Actor Type Code | 수정 전에는 NULL (규칙 1).',
  UPDATED_BY VARCHAR(100) NULL COMMENT '최종 수정 행위자 식별자 | Updated By Actor Identifier | 수정 전에는 NULL (규칙 1).',
  UPDATED_AT DATETIME(6) NULL COMMENT '행 최종 수정 일시 | Updated At | 수정 전에는 NULL (규칙 1).',
  CONSTRAINT PK_SYS_ADMIN_SESSION PRIMARY KEY (ADMIN_SESSION_ID),
  CONSTRAINT CK_SYS_ADMIN_SESSION_SESSION_END_REASON_CD CHECK (SESSION_END_REASON_CD IN ('LOGOUT', 'IDLE_EXPIRED', 'ABSOLUTE_EXPIRED', 'FORCED_TERMINATION', 'ACCOUNT_DEACTIVATED')),
  CONSTRAINT CK_SYS_ADMIN_SESSION_CREATED_BY_TYPE_CD CHECK (CREATED_BY_TYPE_CD IN ('MEMBER', 'ADMIN', 'SYSTEM', 'BATCH', 'EXTERNAL', 'GUEST')),
  CONSTRAINT CK_SYS_ADMIN_SESSION_UPDATED_BY_TYPE_CD CHECK (UPDATED_BY_TYPE_CD IN ('MEMBER', 'ADMIN', 'SYSTEM', 'BATCH', 'EXTERNAL', 'GUEST'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='관리자 로그인 세션 | Administrator Login Session | 관리자 로그인 한 번마다 1행 (AD-15 A). Redis를 쓰지 않으므로 세션을 DB에 둔다 (선행 9). 회원 세션 MBR_DEVICE_SESSION과 나눈다 (16-1 A). 요청마다 "종료 안 됨 + 마지막 활동 + 비활동 한도 > 지금 + 절대 만료 > 지금"을 확인하고, 마지막 활동은 1분에 한 번만 고친다. 2차 인증을 마치기 전 세션은 2차 인증 화면 말고는 쓸 수 없다 (AD-16 A). 퇴사·잠금·역할 회수 트랜잭션이 그 관리자의 열린 세션을 함께 끊는다 (5조 2항, 6조 4항).';

CREATE TABLE SYS_ADMIN_ROLE (
  ROLE_ID BIGINT NOT NULL AUTO_INCREMENT COMMENT '관리자 역할 고유 식별 번호 | Administrator Role Unique Identifier',
  ROLE_CD VARCHAR(30) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL COMMENT '관리자 역할 코드 | Administrator Role Code | 영문 대문자·숫자·밑줄 (CK REGEXP_LIKE(ROLE_CD, ''^[A-Z][A-Z0-9_]{1,29}$'', ''c'')). 재사용하지 않는다 (AD-12 A). 예: SUPER_ADMIN, MD, PRICE_APPROVER.',
  ROLE_NM VARCHAR(34) NOT NULL COMMENT '관리자 역할 이름 | Administrator Role Name | 화면에 보이는 이름. 예: 가격 결재.',
  ROLE_DESC VARCHAR(334) NULL COMMENT '관리자 역할 설명 | Administrator Role Description | 이 역할이 하는 업무. 권한 점검 때 부여 근거로 읽는다. 예: 스타일 전체 특가와 할인 한도 초과 가격 변경 요청을 결재한다.',
  USE_YN CHAR(1) NOT NULL DEFAULT 'Y' COMMENT '사용 여부 | Use Flag | N으로 바꾸려면 이 역할을 가진 회수되지 않은 관리자-역할 행이 없어야 한다(먼저 회수, 애플리케이션 검사, AD-12 A). N이면 새로 부여하지 않는다.',
  USE_STATUS_CHANGED_AT DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '역할 사용 상태 변경 일시 | Role Use Status Changed At | 등록 때와 USE_YN이 실제로 바뀔 때만 기록한다. 사용 중지는 권한 변경 이력의 역할 사용 중지 사건에도 남는다 (AD-19 A).',
  CREATED_BY_TYPE_CD VARCHAR(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL COMMENT '생성 행위자 유형 코드 | Created By Actor Type Code | MEMBER, ADMIN, SYSTEM, BATCH, EXTERNAL, GUEST (선행 결정 8).',
  CREATED_BY VARCHAR(100) NOT NULL COMMENT '생성 행위자 식별자 | Created By Actor Identifier | 유형에 따른 회원 ID, 관리자 ID, 업체 코드 등.',
  CREATED_AT DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '행 생성 일시 | Created At',
  UPDATED_BY_TYPE_CD VARCHAR(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NULL COMMENT '최종 수정 행위자 유형 코드 | Updated By Actor Type Code | 수정 전에는 NULL (규칙 1).',
  UPDATED_BY VARCHAR(100) NULL COMMENT '최종 수정 행위자 식별자 | Updated By Actor Identifier | 수정 전에는 NULL (규칙 1).',
  UPDATED_AT DATETIME(6) NULL COMMENT '행 최종 수정 일시 | Updated At | 수정 전에는 NULL (규칙 1).',
  DELETED_BY_TYPE_CD VARCHAR(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NULL COMMENT '삭제 행위자 유형 코드 | Deleted By Actor Type Code | 논리 삭제 테이블만 (선행 결정 4).',
  DELETED_BY VARCHAR(100) NULL COMMENT '삭제 행위자 식별자 | Deleted By Actor Identifier',
  DELETED_AT DATETIME(6) NULL COMMENT '논리 삭제 일시 | Deleted At | NULL이면 삭제되지 않은 행. 조회 시 DELETED_AT IS NULL.',
  CONSTRAINT PK_SYS_ADMIN_ROLE PRIMARY KEY (ROLE_ID),
  CONSTRAINT CK_SYS_ADMIN_ROLE_USE_YN CHECK (USE_YN IN ('Y', 'N')),
  CONSTRAINT CK_SYS_ADMIN_ROLE_CREATED_BY_TYPE_CD CHECK (CREATED_BY_TYPE_CD IN ('MEMBER', 'ADMIN', 'SYSTEM', 'BATCH', 'EXTERNAL', 'GUEST')),
  CONSTRAINT CK_SYS_ADMIN_ROLE_UPDATED_BY_TYPE_CD CHECK (UPDATED_BY_TYPE_CD IN ('MEMBER', 'ADMIN', 'SYSTEM', 'BATCH', 'EXTERNAL', 'GUEST')),
  CONSTRAINT CK_SYS_ADMIN_ROLE_DELETED_BY_TYPE_CD CHECK (DELETED_BY_TYPE_CD IN ('MEMBER', 'ADMIN', 'SYSTEM', 'BATCH', 'EXTERNAL', 'GUEST'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='관리자 역할 | Administrator Role | 역할마다 1행 (RBAC, 선행 16-2 B). 역할 계층은 없고, 관리자에게 여러 역할을 겹쳐 준다. 실제 권한 = 가진 역할 권한의 합집합 (AD-10 A). 역할과 역할-권한 매핑은 관리자 화면에서 계정·권한 관리 권한이 있는 관리자가 고친다(본인 역할 변경 금지, AD-12 A). 1차 시드 역할 7개: 최고 관리자, 계정·권한 관리, MD(상품 등록·검수), 가격 결재, 물류(재고·배송), 결제 운영, 고객 응대 (AD-12 A).';

CREATE TABLE SYS_ADMIN_PERMISSION (
  PERMISSION_ID BIGINT NOT NULL AUTO_INCREMENT COMMENT '관리자 권한 고유 식별 번호 | Administrator Permission Unique Identifier',
  MENU_CD VARCHAR(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL COMMENT '관리자 메뉴 코드 | Administrator Menu Code | 화면 하나의 코드. 영문 대문자·숫자·밑줄 (CK REGEXP_LIKE(MENU_CD, ''^[A-Z][A-Z0-9_]{1,49}$'', ''c'')). 앞부분을 도메인 접두어로 쓴다 (AD-8 A). 예: PRD_STYLE_APPROVAL, ORDER_LIST.',
  PERMISSION_ACTION_CD VARCHAR(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL COMMENT '권한 동작 코드 | Permission Action Code | 조회, 등록·수정, 삭제, 승인, 다운로드, 자료 내려받기(개인정보 없음, 통계 ST-38 B), 개인정보 마스킹 해제 (AD-8 A, AD-9 A). ATTR1이 개인정보 권한 여부(Y/N)라 점검 때 개인정보 권한 보유자를 한 번에 뽑는다 (8조 2항).',
  MENU_NM VARCHAR(34) NOT NULL COMMENT '관리자 메뉴 이름 | Administrator Menu Name | 화면 이름. 예: 주문 목록.',
  PERMISSION_DESC VARCHAR(334) NULL COMMENT '관리자 권한 설명 | Administrator Permission Description | 이 권한으로 할 수 있는 일. 예: 주문 목록을 엑셀로 내려받는다 (수령인 연락처 포함).',
  MENU_SORT_SN INT NOT NULL COMMENT '관리자 메뉴 표시 순서 | Administrator Menu Sort Sequence | 관리자 화면 메뉴 순서. 권한 판단에는 쓰지 않는다 (AD-8 A).',
  USE_YN CHAR(1) NOT NULL DEFAULT 'Y' COMMENT '사용 여부 | Use Flag | 메뉴를 내리면 배포(Flyway)가 N으로 바꾼다. N인 권한은 역할에 있어도 효력이 없다 (AD-12 A).',
  INTERNET_ISOLATION_REQUIRED_YN CHAR(1) NOT NULL DEFAULT 'N' COMMENT '인터넷망 차단 대상 권한 여부 | Internet Isolation Required Flag | 이 권한을 가진 관리자의 컴퓨터는 인터넷망 차단 대상이다 (AD-26 A, 안전성 확보조치 기준 6조의2 1항, 시행령 30조 1항 3호 나목). Flyway 시드가 정함: 계정·권한 관리 메뉴의 등록·수정 행(권한 설정), 개인정보 다운로드 행, 개인정보 삭제(파기) 행이 Y. 대상자 = Y 권한을 가진 역할의 회수되지 않은 보유자. 차단 자체는 인프라가 한다.',
  CREATED_BY_TYPE_CD VARCHAR(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL COMMENT '생성 행위자 유형 코드 | Created By Actor Type Code | MEMBER, ADMIN, SYSTEM, BATCH, EXTERNAL, GUEST (선행 결정 8).',
  CREATED_BY VARCHAR(100) NOT NULL COMMENT '생성 행위자 식별자 | Created By Actor Identifier | 유형에 따른 회원 ID, 관리자 ID, 업체 코드 등.',
  CREATED_AT DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '행 생성 일시 | Created At',
  UPDATED_BY_TYPE_CD VARCHAR(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NULL COMMENT '최종 수정 행위자 유형 코드 | Updated By Actor Type Code | 수정 전에는 NULL (규칙 1).',
  UPDATED_BY VARCHAR(100) NULL COMMENT '최종 수정 행위자 식별자 | Updated By Actor Identifier | 수정 전에는 NULL (규칙 1).',
  UPDATED_AT DATETIME(6) NULL COMMENT '행 최종 수정 일시 | Updated At | 수정 전에는 NULL (규칙 1).',
  CONSTRAINT PK_SYS_ADMIN_PERMISSION PRIMARY KEY (PERMISSION_ID),
  CONSTRAINT CK_SYS_ADMIN_PERMISSION_PERMISSION_ACTION_CD CHECK (PERMISSION_ACTION_CD IN ('READ', 'WRITE', 'DELETE', 'APPROVE', 'DOWNLOAD', 'EXPORT', 'PII_UNMASK')),
  CONSTRAINT CK_SYS_ADMIN_PERMISSION_USE_YN CHECK (USE_YN IN ('Y', 'N')),
  CONSTRAINT CK_SYS_ADMIN_PERMISSION_INTERNET_ISOLATION_REQUIRED_YN CHECK (INTERNET_ISOLATION_REQUIRED_YN IN ('Y', 'N')),
  CONSTRAINT CK_SYS_ADMIN_PERMISSION_CREATED_BY_TYPE_CD CHECK (CREATED_BY_TYPE_CD IN ('MEMBER', 'ADMIN', 'SYSTEM', 'BATCH', 'EXTERNAL', 'GUEST')),
  CONSTRAINT CK_SYS_ADMIN_PERMISSION_UPDATED_BY_TYPE_CD CHECK (UPDATED_BY_TYPE_CD IN ('MEMBER', 'ADMIN', 'SYSTEM', 'BATCH', 'EXTERNAL', 'GUEST'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='관리자 권한 (메뉴 × 동작) | Administrator Permission | (메뉴, 동작)마다 1행 (AD-8 A). 접근 권한을 업무에 필요한 최소 범위로 나눠 준다 (안전성 확보조치 기준 5조 1항). 개인정보 원문 보기와 다운로드도 동작 값이다 (AD-9 A). 권한 행은 코드(화면)와 함께 Flyway 시드로 넣고 화면에서 고치지 않는다 (AD-12 A). 메뉴 계층(대·중 메뉴)은 메뉴 코드 이름과 표시 순서로 화면에서만 다룬다. 예: (ORDER_LIST, READ), (ORDER_LIST, DOWNLOAD), (STOCK_ADJUST, WRITE).';

CREATE TABLE SYS_ADMIN_ROLE_PERMISSION (
  ROLE_ID BIGINT NOT NULL COMMENT '관리자 역할 식별 번호 | Administrator Role Identifier',
  PERMISSION_ID BIGINT NOT NULL COMMENT '관리자 권한 식별 번호 | Administrator Permission Identifier',
  CREATED_BY_TYPE_CD VARCHAR(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL COMMENT '생성 행위자 유형 코드 | Created By Actor Type Code | MEMBER, ADMIN, SYSTEM, BATCH, EXTERNAL, GUEST (선행 결정 8).',
  CREATED_BY VARCHAR(100) NOT NULL COMMENT '생성 행위자 식별자 | Created By Actor Identifier | 유형에 따른 회원 ID, 관리자 ID, 업체 코드 등.',
  CREATED_AT DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '행 생성 일시 | Created At',
  UPDATED_BY_TYPE_CD VARCHAR(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NULL COMMENT '최종 수정 행위자 유형 코드 | Updated By Actor Type Code | 수정 전에는 NULL (규칙 1).',
  UPDATED_BY VARCHAR(100) NULL COMMENT '최종 수정 행위자 식별자 | Updated By Actor Identifier | 수정 전에는 NULL (규칙 1).',
  UPDATED_AT DATETIME(6) NULL COMMENT '행 최종 수정 일시 | Updated At | 수정 전에는 NULL (규칙 1).',
  CONSTRAINT PK_SYS_ADMIN_ROLE_PERMISSION PRIMARY KEY (PERMISSION_ID, ROLE_ID),
  CONSTRAINT CK_SYS_ADMIN_ROLE_PERMISSION_CREATED_BY_TYPE_CD CHECK (CREATED_BY_TYPE_CD IN ('MEMBER', 'ADMIN', 'SYSTEM', 'BATCH', 'EXTERNAL', 'GUEST')),
  CONSTRAINT CK_SYS_ADMIN_ROLE_PERMISSION_UPDATED_BY_TYPE_CD CHECK (UPDATED_BY_TYPE_CD IN ('MEMBER', 'ADMIN', 'SYSTEM', 'BATCH', 'EXTERNAL', 'GUEST'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='관리자 역할별 권한 | Administrator Role Permission | (역할, 권한)마다 1행. 단순 연결이라 복합 PK (선행 1). 관리자 화면에서 추가·삭제하고, 추가·삭제마다 권한 변경 이력에 역할-권한 추가·삭제 사건을 같은 트랜잭션에서 남긴다 (AD-12 A, AD-19 A). 역할에 권한을 더하면 그 역할을 가진 모든 관리자의 권한이 바뀐다. 예: 고객 응대 역할 + (ORDER_LIST, READ).';

CREATE TABLE SYS_ADMIN_USER_ROLE (
  ADMIN_USER_ROLE_ID BIGINT NOT NULL AUTO_INCREMENT COMMENT '관리자 역할 부여 고유 식별 번호 | Administrator User Role Assignment Unique Identifier',
  ADMIN_USER_ID BIGINT NOT NULL COMMENT '관리자 식별 번호 | Administrator User Identifier',
  ROLE_ID BIGINT NOT NULL COMMENT '관리자 역할 식별 번호 | Administrator Role Identifier | 사용 중인 역할만 새로 부여한다 (애플리케이션 검사, AD-12 A).',
  VALID_FROM_AT DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '역할 유효 시작 일시 | Role Valid From At | 이 시각부터 효력이 있다. 기본은 부여 시각. 마감 기간에만 주는 임시 권한은 미래 시각도 된다 (AD-11 A).',
  VALID_TO_AT DATETIME(6) NULL COMMENT '역할 유효 종료 일시 | Role Valid To At | NULL이면 기한 없음. 이 시각이 지나면 행을 고치지 않아도 효력이 없다 (AD-11 A, 5조 2항을 사람 손에 맡기지 않음). 값이 있으면 유효 시작보다 뒤 (CHECK).',
  GRANTED_BY_ADMIN_USER_ID BIGINT NULL COMMENT '역할 부여 관리자 식별 번호 | Role Granted By Administrator Identifier | 부여한 관리자. 본인에게 부여할 수 없다(애플리케이션 검사, AD-12 A). Flyway 시드 행(최고 관리자 첫 계정)만 NULL.',
  REVOKED_AT DATETIME(6) NULL COMMENT '역할 회수 일시 | Role Revoked At | 회수는 행을 지우지 않고 이 값을 채운다 (AD-11 A). 효력 판단: 회수되지 않았고 지금이 유효 기간 안. 회수됐거나 유효 종료가 지난 행은 1년 뒤 일 배치가 지운다(법정 기록은 권한 변경 이력 3년, AD-20 A).',
  REVOKED_BY_ADMIN_USER_ID BIGINT NULL COMMENT '역할 회수 관리자 식별 번호 | Role Revoked By Administrator Identifier | 회수한 관리자. 퇴사 처리 트랜잭션(AD-7 A)은 퇴사를 처리한 관리자.',
  REVOKE_REASON_CD VARCHAR(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NULL COMMENT '역할 회수 사유 코드 | Role Revoke Reason Code | 회수 일시와 함께 NULL / NOT NULL (CHECK, AD-11 A).',
  REVOKE_REASON_CN VARCHAR(334) NULL COMMENT '역할 회수 상세 사유 | Role Revoke Reason Content | 회수 사유가 OTHER이면 필수 (CHECK). 예: 12월 마감 업무 종료.',
  CREATED_BY_TYPE_CD VARCHAR(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL COMMENT '생성 행위자 유형 코드 | Created By Actor Type Code | MEMBER, ADMIN, SYSTEM, BATCH, EXTERNAL, GUEST (선행 결정 8).',
  CREATED_BY VARCHAR(100) NOT NULL COMMENT '생성 행위자 식별자 | Created By Actor Identifier | 유형에 따른 회원 ID, 관리자 ID, 업체 코드 등.',
  CREATED_AT DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '행 생성 일시 | Created At',
  UPDATED_BY_TYPE_CD VARCHAR(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NULL COMMENT '최종 수정 행위자 유형 코드 | Updated By Actor Type Code | 수정 전에는 NULL (규칙 1).',
  UPDATED_BY VARCHAR(100) NULL COMMENT '최종 수정 행위자 식별자 | Updated By Actor Identifier | 수정 전에는 NULL (규칙 1).',
  UPDATED_AT DATETIME(6) NULL COMMENT '행 최종 수정 일시 | Updated At | 수정 전에는 NULL (규칙 1).',
  CONSTRAINT PK_SYS_ADMIN_USER_ROLE PRIMARY KEY (ADMIN_USER_ROLE_ID),
  CONSTRAINT CK_SYS_ADMIN_USER_ROLE_REVOKE_REASON_CD CHECK (REVOKE_REASON_CD IN ('DUTY_CHANGED', 'PERIOD_SHORTENED', 'RETIRED', 'SECURITY_ACTION', 'OTHER')),
  CONSTRAINT CK_SYS_ADMIN_USER_ROLE_CREATED_BY_TYPE_CD CHECK (CREATED_BY_TYPE_CD IN ('MEMBER', 'ADMIN', 'SYSTEM', 'BATCH', 'EXTERNAL', 'GUEST')),
  CONSTRAINT CK_SYS_ADMIN_USER_ROLE_UPDATED_BY_TYPE_CD CHECK (UPDATED_BY_TYPE_CD IN ('MEMBER', 'ADMIN', 'SYSTEM', 'BATCH', 'EXTERNAL', 'GUEST'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='관리자별 역할 부여 | Administrator User Role Assignment | 관리자에게 역할을 준 기간마다 1행. 기간과 회수 기록을 가져 대리 PK (선행 1, AD-11 A). 회수는 행을 지우지 않고 회수 일시를 채운다. 같은 관리자·역할에 회수되지 않은 행은 1개 (함수 UK). 부여·회수·기간 변경은 권한 변경 이력에도 남긴다 (AD-19 A). 예: 물류 담당 3번에게 재고 마감 역할을 12-01 00:00 ~ 12-05 23:59:59에만 준다.';

CREATE TABLE SYS_ADMIN_USER_SCOPE (
  ADMIN_USER_SCOPE_ID BIGINT NOT NULL AUTO_INCREMENT COMMENT '관리자 담당 범위 고유 식별 번호 | Administrator User Scope Unique Identifier',
  ADMIN_USER_ID BIGINT NOT NULL COMMENT '관리자 식별 번호 | Administrator User Identifier',
  SCOPE_TYPE_CD VARCHAR(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL COMMENT '담당 범위 유형 코드 | Data Scope Type Code | 창고 / 브랜드 (AD-13 A). 화면마다 어떤 유형을 볼지 정한다: 재고·출고 화면은 창고, 상품 화면은 브랜드. 협력사 등은 그 도메인 설계 때 값과 FK 컬럼을 더한다.',
  ALL_TARGET_YN CHAR(1) NOT NULL DEFAULT 'N' COMMENT '유형 전체 담당 여부 | All Targets of Scope Type Flag | Y이면 그 유형의 모든 대상(대상 FK 모두 NULL, CHECK). 최고 관리자·정산 담당처럼 전체를 보는 관리자에게 준다 (AD-14 A).',
  WAREHOUSE_ID BIGINT NULL COMMENT '담당 창고 식별 번호 | Scope Warehouse Identifier | 범위 유형이 창고이고 전체가 아닐 때만 값 (CHECK, AD-13 A).',
  BRAND_ID BIGINT NULL COMMENT '담당 브랜드 식별 번호 | Scope Brand Identifier | 범위 유형이 브랜드이고 전체가 아닐 때만 값 (CHECK, AD-13 A). 라인을 주면 그 라인만, 브랜드를 주면 하위 라인도 포함 (애플리케이션 판단). [확인 필요: 상품 브랜드·라인 2단(PC-222 A)에서 상위 브랜드 범위가 하위 라인을 포함하는지는 상품 화면 설계 때]',
  VALID_FROM_AT DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '담당 범위 유효 시작 일시 | Scope Valid From At | 이 시각부터 효력이 있다. 기본은 부여 시각. 마감 기간에만 주는 임시 권한은 미래 시각도 된다 (AD-11 A).',
  VALID_TO_AT DATETIME(6) NULL COMMENT '담당 범위 유효 종료 일시 | Scope Valid To At | NULL이면 기한 없음. 이 시각이 지나면 행을 고치지 않아도 효력이 없다 (AD-11 A, 5조 2항을 사람 손에 맡기지 않음). 값이 있으면 유효 시작보다 뒤 (CHECK).',
  GRANTED_BY_ADMIN_USER_ID BIGINT NULL COMMENT '담당 범위 부여 관리자 식별 번호 | Scope Granted By Administrator Identifier | 부여한 관리자. 본인에게 부여할 수 없다(애플리케이션 검사, AD-12 A). Flyway 시드 행(최고 관리자 첫 계정)만 NULL.',
  REVOKED_AT DATETIME(6) NULL COMMENT '담당 범위 회수 일시 | Scope Revoked At | 회수는 행을 지우지 않고 이 값을 채운다 (AD-11 A). 효력 판단: 회수되지 않았고 지금이 유효 기간 안. 회수됐거나 유효 종료가 지난 행은 1년 뒤 일 배치가 지운다(법정 기록은 권한 변경 이력 3년, AD-20 A).',
  REVOKED_BY_ADMIN_USER_ID BIGINT NULL COMMENT '담당 범위 회수 관리자 식별 번호 | Scope Revoked By Administrator Identifier | 회수한 관리자. 퇴사 처리 트랜잭션(AD-7 A)은 퇴사를 처리한 관리자.',
  REVOKE_REASON_CD VARCHAR(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NULL COMMENT '담당 범위 회수 사유 코드 | Scope Revoke Reason Code | 회수 일시와 함께 NULL / NOT NULL (CHECK, AD-11 A).',
  REVOKE_REASON_CN VARCHAR(334) NULL COMMENT '담당 범위 회수 상세 사유 | Scope Revoke Reason Content | 회수 사유가 OTHER이면 필수 (CHECK). 예: 12월 마감 업무 종료.',
  CREATED_BY_TYPE_CD VARCHAR(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL COMMENT '생성 행위자 유형 코드 | Created By Actor Type Code | MEMBER, ADMIN, SYSTEM, BATCH, EXTERNAL, GUEST (선행 결정 8).',
  CREATED_BY VARCHAR(100) NOT NULL COMMENT '생성 행위자 식별자 | Created By Actor Identifier | 유형에 따른 회원 ID, 관리자 ID, 업체 코드 등.',
  CREATED_AT DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '행 생성 일시 | Created At',
  UPDATED_BY_TYPE_CD VARCHAR(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NULL COMMENT '최종 수정 행위자 유형 코드 | Updated By Actor Type Code | 수정 전에는 NULL (규칙 1).',
  UPDATED_BY VARCHAR(100) NULL COMMENT '최종 수정 행위자 식별자 | Updated By Actor Identifier | 수정 전에는 NULL (규칙 1).',
  UPDATED_AT DATETIME(6) NULL COMMENT '행 최종 수정 일시 | Updated At | 수정 전에는 NULL (규칙 1).',
  CONSTRAINT PK_SYS_ADMIN_USER_SCOPE PRIMARY KEY (ADMIN_USER_SCOPE_ID),
  CONSTRAINT CK_SYS_ADMIN_USER_SCOPE_SCOPE_TYPE_CD CHECK (SCOPE_TYPE_CD IN ('WAREHOUSE', 'BRAND')),
  CONSTRAINT CK_SYS_ADMIN_USER_SCOPE_ALL_TARGET_YN CHECK (ALL_TARGET_YN IN ('Y', 'N')),
  CONSTRAINT CK_SYS_ADMIN_USER_SCOPE_REVOKE_REASON_CD CHECK (REVOKE_REASON_CD IN ('DUTY_CHANGED', 'PERIOD_SHORTENED', 'RETIRED', 'SECURITY_ACTION', 'OTHER')),
  CONSTRAINT CK_SYS_ADMIN_USER_SCOPE_CREATED_BY_TYPE_CD CHECK (CREATED_BY_TYPE_CD IN ('MEMBER', 'ADMIN', 'SYSTEM', 'BATCH', 'EXTERNAL', 'GUEST')),
  CONSTRAINT CK_SYS_ADMIN_USER_SCOPE_UPDATED_BY_TYPE_CD CHECK (UPDATED_BY_TYPE_CD IN ('MEMBER', 'ADMIN', 'SYSTEM', 'BATCH', 'EXTERNAL', 'GUEST'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='관리자별 담당 범위 | Administrator User Data Scope | 관리자에게 담당 대상(창고, 브랜드)을 준 기간마다 1행 (선행 16-3 C). 내부 직원의 담당 지정에만 쓴다 (16-4 A). 범위 유형마다 대상 FK 하나만 채우거나 "전체" 표시 (선행 6 대상별 FK, AD-13 A). 범위 행이 없으면 그 유형의 데이터는 볼 수 없다 (최소 권한, AD-14 A). 기간·회수는 관리자-역할과 같다 (AD-14 A). 예: 물류 3번 = 창고 1(이천), MD 7번 = 브랜드 2·3, 최고 관리자 = 창고 전체·브랜드 전체.';

CREATE TABLE SYS_ADMIN_PERMISSION_CHANGE_HIST (
  PERMISSION_CHANGE_HIST_ID BIGINT NOT NULL AUTO_INCREMENT COMMENT '권한 변경 이력 고유 식별 번호 | Permission Change History Unique Identifier',
  PERMISSION_CHANGE_TYPE_CD VARCHAR(30) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL COMMENT '권한 변경 사건 유형 코드 | Permission Change Event Type Code | 14가지 (AD-19 A). 유형마다 필수 컬럼이 다르다 (CHECK).',
  PROCESSED_AT DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '권한 변경 처리 일시 | Permission Change Processed At | 부여·회수 트랜잭션의 시각. 3년 보관 기산 (AD-20 A).',
  TARGET_ADMIN_USER_ID BIGINT NULL COMMENT '대상 관리자 식별 번호 | Target Administrator User Identifier | 관리자 대상 사건이면 필수, 역할 사건(역할 생성·사용 중지, 역할-권한 추가·삭제)이면 NULL (CHECK).',
  ROLE_ID BIGINT NULL COMMENT '대상 관리자 역할 식별 번호 | Target Administrator Role Identifier | 역할 부여·회수·기간 변경과 역할 사건이면 필수 (CHECK).',
  PERMISSION_ID BIGINT NULL COMMENT '대상 관리자 권한 식별 번호 | Target Administrator Permission Identifier | 역할-권한 추가·삭제이면 필수, 그 밖에는 NULL (CHECK).',
  ADMIN_USER_ROLE_ID BIGINT NULL COMMENT '관련 관리자 역할 부여 식별 번호 (값 참조) | Related Administrator User Role Assignment Identifier (Value Reference) | 역할 부여·회수·기간 변경이면 그 관리자-역할 행 번호. 그 행은 1년 뒤 지워지므로 FK를 걸지 않는다 (AD-19 A).',
  SCOPE_TYPE_CD VARCHAR(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NULL COMMENT '대상 담당 범위 유형 코드 | Target Data Scope Type Code | 범위 부여·회수·기간 변경이면 필수 (CHECK). 값 목록은 관리자-담당 범위 SCOPE_TYPE_CD와 같다(값 목록 CK를 함께 고친다).',
  ALL_TARGET_YN CHAR(1) NULL COMMENT '대상 유형 전체 담당 여부 | Target All Targets of Scope Type Flag | 범위 사건이면 필수, 그 밖에는 NULL (CHECK). Y이면 창고·브랜드 FK는 NULL.',
  WAREHOUSE_ID BIGINT NULL COMMENT '대상 창고 식별 번호 | Target Warehouse Identifier | 범위 사건의 대상 창고.',
  BRAND_ID BIGINT NULL COMMENT '대상 브랜드 식별 번호 | Target Brand Identifier | 범위 사건의 대상 브랜드.',
  ADMIN_USER_SCOPE_ID BIGINT NULL COMMENT '관련 관리자 담당 범위 식별 번호 (값 참조) | Related Administrator User Scope Identifier (Value Reference) | 범위 사건이면 그 담당 범위 행 번호. 1년 뒤 지워지므로 FK를 걸지 않는다 (AD-19 A).',
  BEFORE_VALUE_JSON JSON NULL COMMENT '변경 전 값 | Before Change Value | 바뀐 항목의 변경 전 값. 코드·ID·기간·상태만 담고 개인정보는 넣지 않는다 (AD-19 A). 예: {"VALID_TO_AT": "2026-12-05 23:59:59"}.',
  AFTER_VALUE_JSON JSON NULL COMMENT '변경 후 값 | After Change Value | 변경 후 값. 예: {"VALID_TO_AT": "2026-12-08 23:59:59"}.',
  PERMISSION_CHANGE_REASON_CD VARCHAR(30) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL COMMENT '권한 변경 사유 코드 | Permission Change Reason Code | 신규 입사, 업무 변경, 임시 업무, 퇴사, 보안 조치, 인증 실패 초과, 장기 미사용, 권한 체계 변경, 정기 점검(AD-25 A), 기타 (AD-19 A).',
  PERMISSION_CHANGE_REASON_CN VARCHAR(334) NULL COMMENT '권한 변경 상세 사유 | Permission Change Reason Content | 사유가 OTHER이면 필수 (CHECK). 예: 12월 재고 마감 지원.',
  PROCESSED_BY_ADMIN_USER_ID BIGINT NULL COMMENT '처리 관리자 식별 번호 | Processed By Administrator User Identifier | 변경한 관리자. 배치가 자동으로 처리한 사건(인증 실패 초과·장기 미사용 잠금)만 NULL (CHECK).',
  CREATED_BY_TYPE_CD VARCHAR(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL COMMENT '생성 행위자 유형 코드 | Created By Actor Type Code | MEMBER, ADMIN, SYSTEM, BATCH, EXTERNAL, GUEST (선행 결정 8).',
  CREATED_BY VARCHAR(100) NOT NULL COMMENT '생성 행위자 식별자 | Created By Actor Identifier | 유형에 따른 회원 ID, 관리자 ID, 업체 코드 등.',
  CREATED_AT DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '행 생성 일시 | Created At',
  UPDATED_BY_TYPE_CD VARCHAR(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NULL COMMENT '최종 수정 행위자 유형 코드 | Updated By Actor Type Code | 수정 전에는 NULL (규칙 1).',
  UPDATED_BY VARCHAR(100) NULL COMMENT '최종 수정 행위자 식별자 | Updated By Actor Identifier | 수정 전에는 NULL (규칙 1).',
  UPDATED_AT DATETIME(6) NULL COMMENT '행 최종 수정 일시 | Updated At | 수정 전에는 NULL (규칙 1).',
  CONSTRAINT PK_SYS_ADMIN_PERMISSION_CHANGE_HIST PRIMARY KEY (PERMISSION_CHANGE_HIST_ID),
  CONSTRAINT CK_SYS_ADMIN_PERMISSION_CHANGE_HIST_PERMISSION_CHANGE_TYPE_CD CHECK (PERMISSION_CHANGE_TYPE_CD IN ('ACCOUNT_CREATED', 'ROLE_GRANTED', 'ROLE_REVOKED', 'ROLE_PERIOD_CHANGED', 'SCOPE_GRANTED', 'SCOPE_REVOKED', 'SCOPE_PERIOD_CHANGED', 'ACCOUNT_LOCKED', 'ACCOUNT_UNLOCKED', 'ACCOUNT_RETIRED', 'ROLE_PERMISSION_ADDED', 'ROLE_PERMISSION_REMOVED', 'ROLE_CREATED', 'ROLE_STOPPED')),
  CONSTRAINT CK_SYS_ADMIN_PERMISSION_CHANGE_HIST_SCOPE_TYPE_CD CHECK (SCOPE_TYPE_CD IN ('WAREHOUSE', 'BRAND')),
  CONSTRAINT CK_SYS_ADMIN_PERMISSION_CHANGE_HIST_ALL_TARGET_YN CHECK (ALL_TARGET_YN IN ('Y', 'N')),
  CONSTRAINT CK_SYS_ADMIN_PERMISSION_CHANGE_HIST_PERMISSION_CHANGE_REASON_CD CHECK (PERMISSION_CHANGE_REASON_CD IN ('HIRED', 'DUTY_CHANGED', 'TEMPORARY_DUTY', 'RETIRED', 'SECURITY_ACTION', 'LOGIN_FAIL_EXCEEDED', 'LONG_INACTIVE', 'PERMISSION_STRUCTURE_CHANGED', 'PERIODIC_REVIEW', 'OTHER')),
  CONSTRAINT CK_SYS_ADMIN_PERMISSION_CHANGE_HIST_CREATED_BY_TYPE_CD CHECK (CREATED_BY_TYPE_CD IN ('MEMBER', 'ADMIN', 'SYSTEM', 'BATCH', 'EXTERNAL', 'GUEST')),
  CONSTRAINT CK_SYS_ADMIN_PERMISSION_CHANGE_HIST_UPDATED_BY_TYPE_CD CHECK (UPDATED_BY_TYPE_CD IN ('MEMBER', 'ADMIN', 'SYSTEM', 'BATCH', 'EXTERNAL', 'GUEST'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='관리자 권한 변경 이력 | Administrator Permission Change History | 권한 부여·변경·말소 사건마다 1행 (선행 16-6 B, 안전성 확보조치 기준 5조 3항). 부여·회수와 같은 트랜잭션에서 쓴다. 관리자 대상 사건(계정 생성, 역할·범위 부여·회수·기간 변경, 잠금·해제, 퇴사)과 역할 사건(역할 생성·사용 중지, 역할-권한 추가·삭제)을 함께 담는다 (AD-19 A). 관리자-역할·범위 행은 1년 뒤 지우므로 값으로만 가리키고, FK는 지우지 않는 행(관리자, 역할, 권한, 창고, 브랜드)에만 건다 (AD-19 A). 예: MD 7번 퇴사 한 번으로 퇴사 1행 + 역할 회수 3행 + 브랜드 범위 회수 2행.';

-- FK (같은 도메인·앞 도메인 부모)
ALTER TABLE SYS_ADMIN_SESSION ADD CONSTRAINT FK_SYS_ADMIN_SESSION_ADMIN_USER_ID FOREIGN KEY (ADMIN_USER_ID) REFERENCES SYS_ADMIN_USER (ADMIN_USER_ID);
ALTER TABLE SYS_ADMIN_ROLE_PERMISSION ADD CONSTRAINT FK_SYS_ADMIN_ROLE_PERMISSION_ROLE_ID FOREIGN KEY (ROLE_ID) REFERENCES SYS_ADMIN_ROLE (ROLE_ID);
ALTER TABLE SYS_ADMIN_ROLE_PERMISSION ADD CONSTRAINT FK_SYS_ADMIN_ROLE_PERMISSION_PERMISSION_ID FOREIGN KEY (PERMISSION_ID) REFERENCES SYS_ADMIN_PERMISSION (PERMISSION_ID);
ALTER TABLE SYS_ADMIN_USER_ROLE ADD CONSTRAINT FK_SYS_ADMIN_USER_ROLE_ADMIN_USER_ID FOREIGN KEY (ADMIN_USER_ID) REFERENCES SYS_ADMIN_USER (ADMIN_USER_ID);
ALTER TABLE SYS_ADMIN_USER_ROLE ADD CONSTRAINT FK_SYS_ADMIN_USER_ROLE_ROLE_ID FOREIGN KEY (ROLE_ID) REFERENCES SYS_ADMIN_ROLE (ROLE_ID);
ALTER TABLE SYS_ADMIN_USER_ROLE ADD CONSTRAINT FK_SYS_ADMIN_USER_ROLE_GRANTED_BY_ADMIN_USER_ID FOREIGN KEY (GRANTED_BY_ADMIN_USER_ID) REFERENCES SYS_ADMIN_USER (ADMIN_USER_ID);
ALTER TABLE SYS_ADMIN_USER_ROLE ADD CONSTRAINT FK_SYS_ADMIN_USER_ROLE_REVOKED_BY_ADMIN_USER_ID FOREIGN KEY (REVOKED_BY_ADMIN_USER_ID) REFERENCES SYS_ADMIN_USER (ADMIN_USER_ID);
ALTER TABLE SYS_ADMIN_USER_SCOPE ADD CONSTRAINT FK_SYS_ADMIN_USER_SCOPE_ADMIN_USER_ID FOREIGN KEY (ADMIN_USER_ID) REFERENCES SYS_ADMIN_USER (ADMIN_USER_ID);
ALTER TABLE SYS_ADMIN_USER_SCOPE ADD CONSTRAINT FK_SYS_ADMIN_USER_SCOPE_GRANTED_BY_ADMIN_USER_ID FOREIGN KEY (GRANTED_BY_ADMIN_USER_ID) REFERENCES SYS_ADMIN_USER (ADMIN_USER_ID);
ALTER TABLE SYS_ADMIN_USER_SCOPE ADD CONSTRAINT FK_SYS_ADMIN_USER_SCOPE_REVOKED_BY_ADMIN_USER_ID FOREIGN KEY (REVOKED_BY_ADMIN_USER_ID) REFERENCES SYS_ADMIN_USER (ADMIN_USER_ID);
ALTER TABLE SYS_ADMIN_PERMISSION_CHANGE_HIST ADD CONSTRAINT FK_SYS_ADMIN_PERMISSION_CHANGE_HIST_TARGET_ADMIN_USER_ID FOREIGN KEY (TARGET_ADMIN_USER_ID) REFERENCES SYS_ADMIN_USER (ADMIN_USER_ID);
ALTER TABLE SYS_ADMIN_PERMISSION_CHANGE_HIST ADD CONSTRAINT FK_SYS_ADMIN_PERMISSION_CHANGE_HIST_ROLE_ID FOREIGN KEY (ROLE_ID) REFERENCES SYS_ADMIN_ROLE (ROLE_ID);
ALTER TABLE SYS_ADMIN_PERMISSION_CHANGE_HIST ADD CONSTRAINT FK_SYS_ADMIN_PERMISSION_CHANGE_HIST_PERMISSION_ID FOREIGN KEY (PERMISSION_ID) REFERENCES SYS_ADMIN_PERMISSION (PERMISSION_ID);
ALTER TABLE SYS_ADMIN_PERMISSION_CHANGE_HIST ADD CONSTRAINT FK_SYS_ADMIN_PERMISSION_CHANGE_HIST_PROCESSED_BY_ADMIN_USER_ID FOREIGN KEY (PROCESSED_BY_ADMIN_USER_ID) REFERENCES SYS_ADMIN_USER (ADMIN_USER_ID);
