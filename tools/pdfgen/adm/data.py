# 관리자(ADM) 도메인 테이블·컬럼 정의 (제안, 확정 전). 1차 전에 하는 관리자 최소 설계 (1차 범위 "공통·관리자 최소 설계").
# 근거: 선행결정 16(16-1 A~16-6 B), 4-2, 5-6, 6-3, 9, 개인정보의 안전성 확보조치 기준 5조·6조·8조, 관리자 컬럼 검토 AD-1~AD-29 (2026-12-05, AD-24~AD-29는 2026-12-06 법률 검토). 테이블 이름은 후보다.
# 컬럼: (물리명, 한글 논리명, 영문 논리명, 타입, NULL(N=NOT NULL, Y=허용), 기본값, 제약, 설명)
# 테이블의 cols는 [(컬럼 그룹 이름, [컬럼...]), ...] 순서 그대로가 규칙 8 순서다 (8-C A: 그룹도 중요도 순).
ID = 'BIGINT'
YN = 'CHAR(1)'
TS = 'DATETIME(6)'
NOW = 'CURRENT_TIMESTAMP(6)'

def yn(p, ko, en, d, desc):
    return (p, ko, en, YN, 'N', f"'{d}'", 'CK (Y/N)', desc)

def fk(p, ko, en, target, null='N', extra='', desc=''):
    return (p, ko, en, ID, null, '', f'FK → `{target}`' + (', ' + extra if extra else ''), desc)

def cd(p, ko, en, null='N', desc='', n=20, ck='CK (값 목록)'):
    return (p, ko, en, f'VARCHAR({n})', null, '', ck, desc)

T = []
def table(**kw):
    kw.setdefault('idx', []); kw.setdefault('check', []); kw.setdefault('pii', False); kw.setdefault('ldel', False)
    T.append(kw)

# 부여·회수 컬럼 (관리자-역할, 관리자-담당 범위가 같은 모양, AD-11 A, AD-14 A)
def grant_cols(what):
    return [
  ('VALID_FROM_AT', f'{what} 유효 시작 일시', f'{what} Valid From At'.replace('역할', 'Role').replace('담당 범위', 'Scope'), TS, 'N', NOW, '',
   '이 시각부터 효력이 있다. 기본은 부여 시각. 마감 기간에만 주는 임시 권한은 미래 시각도 된다 (AD-11 A).'),
  ('VALID_TO_AT', f'{what} 유효 종료 일시', f'{what} Valid To At'.replace('역할', 'Role').replace('담당 범위', 'Scope'), TS, 'Y', '', 'CK (테이블 수준)',
   'NULL이면 기한 없음. 이 시각이 지나면 행을 고치지 않아도 효력이 없다 (AD-11 A, 5조 2항을 사람 손에 맡기지 않음). 값이 있으면 유효 시작보다 뒤 (CHECK).'),
  ('GRANTED_BY_ADMIN_USER_ID', f'{what} 부여 관리자 ID', f'{what} Granted By Administrator Identifier'.replace('역할', 'Role').replace('담당 범위', 'Scope'), ID, 'Y', '', 'FK → `SYS_ADMIN_USER`',
   '부여한 관리자. 본인에게 부여할 수 없다(애플리케이션 검사, AD-12 A). Flyway 시드 행(최고 관리자 첫 계정)만 NULL.'),
  ('REVOKED_AT', f'{what} 회수 일시', f'{what} Revoked At'.replace('역할', 'Role').replace('담당 범위', 'Scope'), TS, 'Y', '', '',
   '회수는 행을 지우지 않고 이 값을 채운다 (AD-11 A). 효력 판단: 회수되지 않았고 지금이 유효 기간 안. 회수됐거나 유효 종료가 지난 행은 1년 뒤 일 배치가 지운다(법정 기록은 권한 변경 이력 3년, AD-20 A).'),
  ('REVOKED_BY_ADMIN_USER_ID', f'{what} 회수 관리자 ID', f'{what} Revoked By Administrator Identifier'.replace('역할', 'Role').replace('담당 범위', 'Scope'), ID, 'Y', '', 'FK → `SYS_ADMIN_USER`',
   '회수한 관리자. 퇴사 처리 트랜잭션(AD-7 A)은 퇴사를 처리한 관리자.'),
  cd('REVOCATION_REASON_CD', f'{what} 회수 사유 코드', f'{what} Revoke Reason Code'.replace('역할', 'Role').replace('담당 범위', 'Scope'), 'Y',
     '회수 일시와 함께 NULL / NOT NULL (CHECK, AD-11 A).'),
  ('REVOCATION_REASON_CN', f'{what} 회수 상세 사유', f'{what} Revoke Reason Content'.replace('역할', 'Role').replace('담당 범위', 'Scope'), 'VARCHAR(334)', 'Y', '', '',
   '회수 사유가 `OTHER`이면 필수 (CHECK). 예: 12월 마감 업무 종료.'),
    ]

# =========================================================== 1. 관리자 계정
table(t='SYS_ADMIN_USER', ko='관리자 계정', en='Administrator User',
 desc='관리자(내부 직원) 한 명마다 1행. 회원 테이블과 나눈다 (선행 16-1 A). 외부 사용자 계정은 없다 (16-4 A). '
      '다른 도메인의 승인자·담당자·처리자 FK(`…_ADMIN_USER_ID`, `…_ADMIN_ID`)와 행위자 기록(`ADMIN` + 이 ID)이 이 행을 가리키므로 행을 지우지 않고 상태 코드로 처리한다 (선행 4-2, AD-1 A). '
      '계정은 사람마다 발급하고 공유하지 않는다 (안전성 확보조치 기준 5조 4항, AD-2 A). 소속 부서 컬럼은 두지 않는다. 담당 업무는 역할·담당 범위로 나타낸다 (AD-22 A). 예: MD 관리자 7번 `md.kim`, 사번 `E20210034`.',
 basis='선행 16-1 A, 16-4 A, 16-5 C, 4-2, 5-6, 7, AD-1 A~AD-7 A, AD-15 A, AD-16 A, 안전성 확보조치 기준 5조',
 pk='대리 PK `ADMIN_USER_ID` `AUTO_INCREMENT` (AD-1 A). 다른 도메인 FK 이름은 그대로 둔다(역할 이름이 붙은 FK)',
 delete='지우지 않음 (상태가 있는 엔티티, 선행 4-2). 퇴사는 상태 `RETIRED`. 퇴사 다음 날 일 배치가 연락처 4개만 NULL로 파기한다 (AD-7 A, AD-27 A로 3년 → 퇴사 즉시)',
 part='없음', keep='퇴사 다음 날 연락처 파기 (개인정보 보유 컬럼, 정책값 0일, AD-7 A, AD-27 A). 행·이름·사번·로그인 ID는 다른 도메인 기록과 법정 기록이 가리키는 동안 남긴다 (AD-28 A)', pii=True,
 cols=[
 ('식별', [
  ('ADMIN_USER_ID','관리자 ID','Administrator User Unique Identifier',ID,'N','','PK',
   '다른 도메인 행위자 컬럼(`CREATED_BY` 등)에는 유형 `ADMIN`과 이 번호를 문자로 넣는다 (선행 8).'),
  ('LOGIN_ID','로그인 ID','Administrator Login Identifier','VARCHAR(50)','N','','UK, CK (형식)',
   '사람이 로그인할 때 쓰는 이름. 영문 소문자·숫자·점·밑줄 4~50자 (CK `REGEXP_LIKE(LOGIN_ID, \'^[a-z0-9._]{4,50}$\', \'c\')`). '
   '행을 지우지 않으므로 퇴사자 ID도 UK가 재사용을 막는다 (AD-2 A). 예: `md.kim`.'),
  ('EMPLOYEE_NO','사번','Employee Number','VARCHAR(20)','N','','UK',
   '인사 시스템의 사번. 로그인 ID와 따로 둔다 (AD-2 A). 예: `E20210034`.'),
  ('ADMIN_NM','관리자 실명','Administrator Name','VARCHAR(34)','N','','',
   '실명. 평문 + 저장 암호화 (회원 C-72와 같음). 작업 로그·다른 도메인 기록(승인자·처리자 등)을 사람으로 읽을 때 필요해 퇴사 뒤에도 계정 행과 함께 남긴다. 그 기록이 남아 있는 동안 처리 목적이 끝나지 않는다 (AD-7 A, AD-28 A, 개인정보 보호법 21조 1항)'),
 ]),
 ('상태', [
  cd('ADMIN_USER_STATUS_CD','관리자 계정 상태 코드','Administrator Account Status Code',desc='대기(발급 뒤 첫 로그인 전), 사용, 잠금, 퇴사 (AD-4 A). 상태 전이는 UPDATE 조건에 이전 상태를 넣어 막는다(0행이면 거절, 배송 DC-174 A와 같은 방식). 퇴사 트랜잭션은 역할·범위 회수와 세션 종료를 함께 한다 (AD-7 A).'),
  cd('LOCK_REASON_CD','계정 잠금 사유 코드','Account Lock Reason Code','Y','잠금일 때만 값, 그 밖에는 NULL (CHECK). 사유마다 해제 절차가 다르다: 인증 실패 초과는 계정·권한 관리자의 비밀번호 재설정(임시 비밀번호 문자, 상태 대기, AD-47 A), 장기 미사용은 부서장 확인, 관리자 정지는 최고 관리자 해제 (AD-4 A).'),
  ('STATUS_CHANGED_AT','관리자 계정 상태 변경 일시','Administrator Account Status Changed At',TS,'N',NOW,'',
   '발급 때와 상태가 실제로 바뀔 때만 기록한다. 지난 상태 변경은 권한 변경 이력(잠금·해제·퇴사 사건)에서 찾는다 (AD-4 A, AD-19 A).'),
 ]),
 ('연락처 (2차 인증)', [
  ('MOBILE_PHONE_NUMBER_ENC','관리자 휴대폰 번호 암호문','Administrator Mobile Phone Number Ciphertext','VARBINARY(49)','Y','','',
   '2차 인증 문자(16-5 C)를 보낼 때 복호화한다. AES-256-GCM, KMS 봉투 암호화 (선행 5, AD-3 A). 퇴사 다음 날 파기 때 NULL (AD-7 A, AD-27 A). 사용 중 계정은 필수(애플리케이션 검사, 선행 7). 바꾸는 사람은 계정·권한 관리자뿐이고(본인 계정은 못 바꿈), 바꾸면 그 관리자의 열린 세션을 끊는다 (AD-49 A).'),
  ('MOBILE_PHONE_NUMBER_HASH','관리자 휴대폰 번호 검색용 해시','Administrator Mobile Phone Number Search Hash','BINARY(32)','Y','','UK',
   'HMAC-SHA256 + 정규화. 한 번호로 여러 계정을 만들어 2차 인증을 돌려쓰는 것을 막는다(UK, AD-3 A). 파기 때 NULL.'),
  ('EMAIL_ENC','관리자 회사 이메일 주소 암호문','Administrator Company Email Address Ciphertext','VARBINARY(283)','Y','','',
   '알림용 회사 이메일. 회원과 같은 방식 (선행 5, AD-3 A). 파기 때 NULL. 휴대폰처럼 계정·권한 관리자만 바꾼다 (AD-49 A).'),
  ('EMAIL_HASH','관리자 회사 이메일 주소 검색용 해시','Administrator Company Email Address Search Hash','BINARY(32)','Y','','',
   'HMAC-SHA256 + 정규화. 일반 IX (AD-3 A). 파기 때 NULL.'),
  ('HASH_KEY_VER','검색용 해시 키 버전','Search Hash HMAC Key Version','VARCHAR(10)','N','','',
   '두 해시를 계산한 HMAC 키 버전. 키를 바꿀 때 무중단으로 다시 계산한다 (회원 C-25와 같음).'),
 ]),
 ('비밀번호·로그인', [
  ('PASSWORD_HASH','관리자 비밀번호 해시','Administrator Password Hash','VARCHAR(255)','N','','',
   'Argon2id (선행 5-6, 회원 C-70). 발급 때는 임시 비밀번호 해시이고 상태 대기에서 첫 로그인 때 바꾸게 한다 (AD-4 A, AD-5 A).'),
  ('PASSWORD_CHANGED_AT','비밀번호 변경 일시','Password Changed At',TS,'N',NOW,'',
   '만료 예정일은 이 값 + 정책값(`ADMIN_POLICY`의 비밀번호 만료 기간)으로 계산하고 컬럼을 두지 않는다 (AD-5 A).'),
  ('PREVIOUS_PASSWORD_HASH_JSON','최근 비밀번호 해시 목록','Previous Password Hash List','JSON','Y','','',
   '최근 n개(정책값) 비밀번호의 Argon2id 해시 배열. 새 비밀번호가 이 중 하나와 같으면 거부한다. 개수는 애플리케이션이 맞춘다 (AD-5 A). 예: `["$argon2id$v=19$…", …]`.'),
  ('CONSECUTIVE_AUTHENTICATION_FAILURE_CNT','연속 인증 실패 횟수','Consecutive Authentication Failure Count','INT','N','0','CK (0 이상)',
   '비밀번호 실패와 2차 인증 실패를 함께 센다. 실패는 조건부 UPDATE로 1 올리고 기준(정책값)에 닿으면 같은 문장에서 잠금(사유 인증 실패 초과)으로 바꾼다. 성공하면 0 (AD-6 A, 5조 6항).'),
  ('LAST_AUTHENTICATION_FAILED_AT','마지막 인증 실패 일시','Last Authentication Failure At',TS,'Y','','','가장 최근 실패 시각 (AD-6 A). 실패 목록은 SYS 접속기록에 있다 (AD-18 A).'),
  ('LAST_LOGIN_AT','마지막 로그인 성공 일시','Last Login Success At',TS,'Y','','',
   '2차 인증까지 마친 마지막 로그인 시각. 매일 배치가 이 값(없으면 `CREATED_AT`)이 정책값보다 오래된 사용 중 계정을 잠근다(사유 장기 미사용, AD-6 A).'),
 ]),
 ],
 idx=['UK `UK_SYS_ADMIN_USER_LOGIN_ID` (`LOGIN_ID`) (재사용 금지, AD-2 A)',
      'UK `UK_SYS_ADMIN_USER_EMPLOYEE_NO` (`EMPLOYEE_NO`) (AD-2 A)',
      'UK `UK_SYS_ADMIN_USER_MOBILE_PHONE_NUMBER_HASH` (`MOBILE_PHONE_NUMBER_HASH`) (공유 방지, 파기 뒤 NULL은 중복 허용, AD-3 A)',
      'IX `IX_SYS_ADMIN_USER_EMAIL_HASH` (`EMAIL_HASH`) (AD-3 A)',
      'IX `IX_SYS_ADMIN_USER_ADMIN_USER_STATUS_CD_LAST_LOGIN_AT` (`ADMIN_USER_STATUS_CD`, `LAST_LOGIN_AT`) (장기 미사용 잠금 배치, AD-6 A)',
      'IX `IX_SYS_ADMIN_USER_PII_RETENTION_END_DT` (`PII_RETENTION_END_DT`) (파기 배치, 선행 7)'],
 check=['`ADMIN_USER_STATUS_CD = \'LOCKED\'`이면 `LOCK_REASON_CD IS NOT NULL`, 그 밖의 상태면 `LOCK_REASON_CD IS NULL` (AD-4 A)',
        '`ADMIN_USER_STATUS_CD = \'RETIRED\'`이면 `PII_RETENTION_BASE_DT IS NOT NULL` (기산일 = 퇴사일, AD-7 A). NULL이면 막는다'])

# =========================================================== 2. 역할
table(t='SYS_ADMIN_ROLE', ko='관리자 역할', en='Administrator Role',
 desc='역할마다 1행 (RBAC, 선행 16-2 B). 역할 계층은 없고, 관리자에게 여러 역할을 겹쳐 준다. 실제 권한 = 가진 역할 권한의 합집합 (AD-10 A). '
      '역할과 역할-권한 매핑은 관리자 화면에서 계정·권한 관리 권한이 있는 관리자가 고친다(본인 역할 변경 금지, AD-12 A). '
      '1차 시드 역할 8개: 최고 관리자, 계정·권한 관리, MD(상품 등록), 가격 결재, 물류(재고·배송), 결제 운영, 고객 응대, 개인정보 보호 담당 (AD-12 A, AD-41 A). 역할별 권한은 정책명세 부록 (AD-40 B).',
 basis='선행 16-2 B, AD-10 A, AD-12 A, 선행 4(마스터 논리 삭제)',
 pk='대리 PK `AUTO_INCREMENT`',
 delete='논리 삭제 (마스터, 선행 4). 지우기 전 역할 코드를 `SYS_RETIRED_KEY`(유형 `ADMIN_ROLE_CD`, SY-14 A, AD-23 A)로 옮긴다. 권한 변경 이력이 FK로 가리키므로 행은 남는다',
 part='없음 (수십 행)', keep='-', ldel=True,
 cols=[
 ('식별', [
  ('ADMIN_ROLE_ID','관리자 역할 ID','Administrator Role Unique Identifier',ID,'N','','PK',''),
  ('ROLE_CD','관리자 역할 코드','Administrator Role Code','VARCHAR(30)','N','','UK, CK (형식)',
   '영문 대문자·숫자·밑줄 (CK `REGEXP_LIKE(ROLE_CD, \'^[A-Z][A-Z0-9_]{1,29}$\', \'c\')`). 재사용하지 않는다 (AD-12 A). 예: `SUPER_ADMIN`, `MD`, `PRICE_APPROVER`.'),
  ('ROLE_NM','역할명','Administrator Role Name','VARCHAR(34)','N','','','화면에 보이는 이름. 예: 가격 결재.'),
  ('ROLE_DESC','관리자 역할 설명','Administrator Role Description','VARCHAR(334)','Y','','','이 역할이 하는 업무. 권한 점검 때 부여 근거로 읽는다. 예: 스타일 전체 특가와 할인 한도 초과 가격 변경 요청을 결재한다.'),
 ]),
 ('사용', [
  yn('USE_YN','사용 여부','Use Flag','Y','N으로 바꾸려면 이 역할을 가진 회수되지 않은 관리자-역할 행이 없어야 한다(먼저 회수, 애플리케이션 검사, AD-12 A). N이면 새로 부여하지 않는다. 다시 Y로 되돌리는 재개는 권한 변경 이력의 역할 사용 재개 사건으로 남긴다 (AD-52 A).'),
  ('USE_STATUS_CHANGED_AT','사용 상태 변경 일시','Role Use Status Changed At',TS,'N',NOW,'','등록 때와 `USE_YN`이 실제로 바뀔 때만 기록한다. 사용 중지·재개는 권한 변경 이력의 역할 사용 중지·재개 사건에도 남는다 (AD-19 A, AD-52 A).'),
 ]),
 ],
 idx=['UK `UK_SYS_ADMIN_ROLE_ROLE_CD` (`ROLE_CD`) (재사용 금지, AD-12 A)'])

# =========================================================== 3. 권한
table(t='SYS_ADMIN_PERMISSION', ko='관리자 권한 (메뉴 × 동작)', en='Administrator Permission',
 desc='(메뉴, 동작)마다 1행 (AD-8 A). 접근 권한을 업무에 필요한 최소 범위로 나눠 준다 (안전성 확보조치 기준 5조 1항). '
      '개인정보 원문 보기와 다운로드도 동작 값이다 (AD-9 A). 권한 행은 코드(화면)와 함께 Flyway 시드로 넣고 화면에서 고치지 않는다 (AD-12 A). '
      '메뉴 계층(대·중 메뉴)은 메뉴 코드 이름과 표시 순서로 화면에서만 다룬다. 예: (`ORD_ORDER`, `READ`), (`ORD_ORDER`, `DOWNLOAD`), (`INV_STOCK`, `WRITE`). 1차 메뉴는 25개다 (AD-38 A, AD-54 A, AD-55 A, 구현 IM-899 A, 정책명세 부록).',
 basis='선행 16-2 B, AD-8 A, AD-9 A, AD-12 A, 안전성 확보조치 기준 5조 1항',
 pk='대리 PK `AUTO_INCREMENT`',
 delete='지우지 않음. 메뉴를 내리면 배포가 `USE_YN = N` (AD-12 A). 권한 변경 이력과 역할-권한 매핑이 가리킨다',
 part='없음 (1차 약 100행)', keep='-',
 cols=[
 ('식별', [
  ('ADMIN_PERMISSION_ID','관리자 권한 ID','Administrator Permission Unique Identifier',ID,'N','','PK',''),
  ('MENU_CD','관리자 메뉴 코드','Administrator Menu Code','VARCHAR(50)','N','','UK, CK (형식)',
   '업무 대상 하나의 코드(목록·상세·처리 화면을 합치고 할 수 있는 일은 동작으로 나눔, AD-37 A). 영문 대문자·숫자·밑줄 (CK `REGEXP_LIKE(MENU_CD, \'^[A-Z][A-Z0-9_]{1,49}$\', \'c\')`). 도메인 접두어로 시작한다 (AD-8 A, AD-36 A). 예: `PRD_STYLE`, `ORD_ORDER`, `INV_STOCK`.'),
  cd('PERMISSION_ACTION_CD','권한 동작 코드','Permission Action Code',ck='UK, CK (값 목록)',desc='조회, 등록·수정, 삭제, 승인, 다운로드, 자료 내려받기(개인정보 없음, 통계 ST-38 B), 개인정보 마스킹 해제 (AD-8 A, AD-9 A). `ATTR1`이 개인정보 권한 여부(Y/N)라 점검 때 개인정보 권한 보유자를 한 번에 뽑는다 (8조 2항). 모든 메뉴에 `READ` 행을 두고, 조회 API는 언제나 `READ`를 요구한다 (AD-39 A).'),
  ('MENU_NM','메뉴명','Administrator Menu Name','VARCHAR(34)','N','','','화면 이름. 예: 주문 목록.'),
  ('PERMISSION_DESC','관리자 권한 설명','Administrator Permission Description','VARCHAR(334)','Y','','','이 권한으로 할 수 있는 일. 예: 주문 목록을 엑셀로 내려받는다 (수령인 연락처 포함).'),
  ('MENU_SORT_SN','메뉴 표시 순번','Administrator Menu Sort Sequence','INT','N','','','관리자 화면 메뉴 순서. 권한 판단에는 쓰지 않는다 (AD-8 A).'),
 ]),
 ('사용', [
  yn('USE_YN','사용 여부','Use Flag','Y','메뉴를 내리면 배포(Flyway)가 N으로 바꾼다. N인 권한은 역할에 있어도 효력이 없다 (AD-12 A).'),
 ]),
 ('보호 조치', [
  yn('INTERNET_ISOLATION_REQUIRED_YN','인터넷망 차단 대상 권한 여부','Internet Isolation Required Flag','N',
     '이 권한을 가진 관리자의 컴퓨터는 인터넷망 차단 대상이다 (AD-26 A, 안전성 확보조치 기준 6조의2 1항, 시행령 30조 1항 3호 나목). Flyway 시드가 정함: 계정·권한 관리 메뉴의 등록·수정 행(권한 설정), 개인정보 다운로드 행, 개인정보 삭제(파기) 행이 Y. 대상자 = Y 권한을 가진 역할의 회수되지 않은 보유자. 차단 자체는 인프라가 한다.'),
 ]),
 ],
 idx=['UK `UK_SYS_ADMIN_PERMISSION_MENU_CD_PERMISSION_ACTION_CD` (`MENU_CD`, `PERMISSION_ACTION_CD`) (AD-8 A)'])

# =========================================================== 4. 역할-권한
table(t='SYS_ADMIN_ROLE_PERMISSION', ko='관리자 역할별 권한', en='Administrator Role Permission',
 desc='(역할, 권한)마다 1행. 단순 연결이라 복합 PK (선행 1). 관리자 화면에서 추가·삭제하고, 추가·삭제마다 권한 변경 이력에 역할-권한 추가·삭제 사건을 같은 트랜잭션에서 남긴다 (AD-12 A, AD-19 A). '
      '역할에 권한을 더하면 그 역할을 가진 모든 관리자의 권한이 바뀐다. 예: 고객 응대 역할 + (`ORD_ORDER`, `READ`). 다른 동작을 주려면 같은 메뉴의 `READ`도 있어야 한다 (앱 검사 + 매일 검증, AD-39 A).',
 basis='선행 16-2 B, 선행 1(단순 매핑 복합 PK), AD-12 A, AD-19 A',
 pk='복합 PK (`ADMIN_ROLE_ID`, `ADMIN_PERMISSION_ID`)',
 delete='물리 삭제 (단순 매핑, 선행 4). 기록은 권한 변경 이력 (AD-19 A)',
 part='없음', keep='-',
 cols=[
 ('식별', [
  fk('ADMIN_ROLE_ID','관리자 역할 ID','Administrator Role Identifier','SYS_ADMIN_ROLE','N','PK',''),
  fk('ADMIN_PERMISSION_ID','관리자 권한 ID','Administrator Permission Identifier','SYS_ADMIN_PERMISSION','N','PK',''),
 ]),
 ],
 idx=['IX `IX_SYS_ADMIN_ROLE_PERMISSION_ADMIN_PERMISSION_ID` (`ADMIN_PERMISSION_ID`) (FK, "이 권한을 가진 역할" 조회)'])

# =========================================================== 5. 관리자-역할
_UR = grant_cols('역할')
table(t='SYS_ADMIN_USER_ROLE', ko='관리자별 역할 부여', en='Administrator User Role Assignment',
 desc='관리자에게 역할을 준 기간마다 1행. 기간과 회수 기록을 가져 대리 PK (선행 1, AD-11 A). 회수는 행을 지우지 않고 회수 일시를 채운다. '
      '같은 관리자·역할에 회수되지 않은 행은 1개 (함수 UK). 부여·회수·기간 변경은 권한 변경 이력에도 남긴다 (AD-19 A). '
      '예: 물류 담당 3번에게 재고 마감 역할을 12-01 00:00 ~ 12-05 23:59:59에만 준다.',
 basis='선행 16-2 B, 선행 1, AD-11 A, AD-12 A, AD-19 A, 안전성 확보조치 기준 5조 2항',
 pk='대리 PK `AUTO_INCREMENT` (기간·회수를 가짐, 선행 1)',
 delete='회수됐거나 유효 종료가 지난 행은 1년 뒤 일 배치가 DELETE (AD-11 A). 권한 변경 이력은 이 행을 값으로만 가리킨다 (AD-19 A)',
 part='없음', keep='회수·종료 + 1년',
 cols=[
 ('식별', [
  ('ADMIN_USER_ROLE_ID','관리자 역할 부여 ID','Administrator User Role Assignment Unique Identifier',ID,'N','','PK',''),
  fk('ADMIN_USER_ID','관리자 ID','Administrator User Identifier','SYS_ADMIN_USER','N','',''),
  fk('ADMIN_ROLE_ID','관리자 역할 ID','Administrator Role Identifier','SYS_ADMIN_ROLE','N','','사용 중인 역할만 새로 부여한다 (애플리케이션 검사, AD-12 A).'),
 ]),
 ('기간·회수', _UR),
 ],
 idx=['UK 함수 인덱스: `UK_SYS_ADMIN_USER_ROLE_ACTIVE` `((CASE WHEN REVOKED_AT IS NULL THEN ADMIN_USER_ID END), (CASE WHEN REVOKED_AT IS NULL THEN ADMIN_ROLE_ID END))` (같은 관리자·역할에 회수되지 않은 행 1개, AD-11 A, MY-8 A)',
      'IX `IX_SYS_ADMIN_USER_ROLE_ADMIN_USER_ID_VALID_TO_AT` (`ADMIN_USER_ID`, `VALID_TO_AT`) (FK, 로그인 때 효력 있는 역할 조회)',
      'IX `IX_SYS_ADMIN_USER_ROLE_ADMIN_ROLE_ID` (`ADMIN_ROLE_ID`) (FK)',
      'IX `IX_SYS_ADMIN_USER_ROLE_GRANTED_BY_ADMIN_USER_ID` (`GRANTED_BY_ADMIN_USER_ID`) (FK)',
      'IX `IX_SYS_ADMIN_USER_ROLE_REVOKED_BY_ADMIN_USER_ID` (`REVOKED_BY_ADMIN_USER_ID`) (FK)',
      'IX `IX_SYS_ADMIN_USER_ROLE_REVOKED_AT` (`REVOKED_AT`) (1년 뒤 삭제 배치)'],
 check=['`VALID_TO_AT IS NULL OR VALID_TO_AT > VALID_FROM_AT` (AD-11 A)',
        '`REVOKED_AT IS NULL`이면 `REVOCATION_REASON_CD IS NULL`, `REVOKED_AT IS NOT NULL`이면 `REVOCATION_REASON_CD IS NOT NULL` (AD-11 A). 회수 관리자는 회수 때 애플리케이션이 채운다',
        '`REVOCATION_REASON_CD = \'OTHER\'`이면 `REVOCATION_REASON_CN IS NOT NULL`'])

# =========================================================== 6. 관리자-담당 범위
_US = grant_cols('담당 범위')
table(t='SYS_ADMIN_USER_SCOPE', ko='관리자별 담당 범위', en='Administrator User Data Scope',
 desc='관리자에게 담당 대상(창고, 브랜드)을 준 기간마다 1행 (선행 16-3 C). 내부 직원의 담당 지정에만 쓴다 (16-4 A). '
      '범위 유형마다 대상 FK 하나만 채우거나 "전체" 표시 (선행 6 대상별 FK, AD-13 A). 범위 행이 없으면 그 유형의 데이터는 볼 수 없다 (최소 권한, AD-14 A). '
      '기간·회수는 관리자-역할과 같다 (AD-14 A). 예: 물류 3번 = 창고 1(이천), MD 7번 = 브랜드 2·3, 최고 관리자 = 창고 전체·브랜드 전체.',
 basis='선행 16-3 C, 16-4 A, 선행 6, AD-13 A, AD-14 A, AD-19 A',
 pk='대리 PK `AUTO_INCREMENT` (기간·회수를 가짐, 선행 1)',
 delete='관리자-역할과 같다: 회수·종료 + 1년 뒤 일 배치 DELETE (AD-14 A)',
 part='없음', keep='회수·종료 + 1년',
 cols=[
 ('식별', [
  ('ADMIN_USER_SCOPE_ID','관리자 담당 범위 ID','Administrator User Scope Unique Identifier',ID,'N','','PK',''),
  fk('ADMIN_USER_ID','관리자 ID','Administrator User Identifier','SYS_ADMIN_USER','N','',''),
 ]),
 ('범위 대상', [
  cd('SCOPE_TYPE_CD','담당 범위 유형 코드','Data Scope Type Code',desc='창고 / 브랜드 (AD-13 A). 메뉴마다 어떤 유형을 볼지 정한다: 재고·출고·창고 기준은 창고, 상품·가격은 브랜드이고 조회에도 적용한다 (AD-44 B, 메뉴별 표는 정책명세 부록). 협력사 등은 그 도메인 설계 때 값과 FK 컬럼을 더한다.'),
  yn('ALL_TARGET_YN','유형 전체 담당 여부','All Targets of Scope Type Flag','N','Y이면 그 유형의 모든 대상(대상 FK 모두 NULL, CHECK). 최고 관리자·정산 담당처럼 전체를 보는 관리자에게 준다 (AD-14 A).'),
  fk('WAREHOUSE_ID','담당 창고 ID','Scope Warehouse Identifier','SCM_WAREHOUSE','Y','','범위 유형이 창고이고 전체가 아닐 때만 값 (CHECK, AD-13 A).'),
  fk('BRAND_ID','담당 브랜드 ID','Scope Brand Identifier','PRD_BRAND','Y','','범위 유형이 브랜드이고 전체가 아닐 때만 값 (CHECK, AD-13 A). 라인을 주면 그 라인만, 브랜드를 주면 하위 라인도 포함 (애플리케이션 판단). 라인은 상위 브랜드를 가리키는 브랜드 행이다 (상품 PC-222 A, AD-44 B).'),
 ]),
 ('기간·회수', _US),
 ],
 idx=['UK 함수 인덱스: `UK_SYS_ADMIN_USER_SCOPE_ACTIVE` `((CASE WHEN REVOKED_AT IS NULL THEN ADMIN_USER_ID END), (CASE WHEN REVOKED_AT IS NULL THEN SCOPE_TYPE_CD END), (CASE WHEN REVOKED_AT IS NULL THEN COALESCE(WAREHOUSE_ID, BRAND_ID, 0) END))` '
      '(같은 관리자·유형·대상에 회수되지 않은 행 1개, 전체 행은 대상 0, AD-14 A, MY-8 A)',
      'IX `IX_SYS_ADMIN_USER_SCOPE_ADMIN_USER_ID_SCOPE_TYPE_CD` (`ADMIN_USER_ID`, `SCOPE_TYPE_CD`) (FK, 화면 조회)',
      'IX `IX_SYS_ADMIN_USER_SCOPE_WAREHOUSE_ID` (`WAREHOUSE_ID`) (FK)',
      'IX `IX_SYS_ADMIN_USER_SCOPE_BRAND_ID` (`BRAND_ID`) (FK)',
      'IX `IX_SYS_ADMIN_USER_SCOPE_GRANTED_BY_ADMIN_USER_ID` (`GRANTED_BY_ADMIN_USER_ID`) (FK)',
      'IX `IX_SYS_ADMIN_USER_SCOPE_REVOKED_BY_ADMIN_USER_ID` (`REVOKED_BY_ADMIN_USER_ID`) (FK)',
      'IX `IX_SYS_ADMIN_USER_SCOPE_REVOKED_AT` (`REVOKED_AT`) (1년 뒤 삭제 배치)'],
 check=['대상 정확히 하나 (선행 6, AD-13 A, AD-14 A): `ALL_TARGET_YN = \'Y\'`이면 `WAREHOUSE_ID IS NULL AND BRAND_ID IS NULL`. '
        '`ALL_TARGET_YN = \'N\'`이면 `SCOPE_TYPE_CD = \'WAREHOUSE\'`일 때 `WAREHOUSE_ID IS NOT NULL AND BRAND_ID IS NULL`, `SCOPE_TYPE_CD = \'BRAND\'`일 때 `BRAND_ID IS NOT NULL AND WAREHOUSE_ID IS NULL`',
        '`VALID_TO_AT IS NULL OR VALID_TO_AT > VALID_FROM_AT`',
        '`REVOKED_AT IS NULL`이면 `REVOCATION_REASON_CD IS NULL`, `REVOKED_AT IS NOT NULL`이면 `REVOCATION_REASON_CD IS NOT NULL` (AD-14 A)',
        '`REVOCATION_REASON_CD = \'OTHER\'`이면 `REVOCATION_REASON_CN IS NOT NULL`'])

# =========================================================== 7. 관리자 세션
table(t='SYS_ADMIN_SESSION', ko='관리자 로그인 세션', en='Administrator Login Session',
 desc='관리자 로그인 한 번마다 1행 (AD-15 A). Redis를 쓰지 않으므로 세션을 DB에 둔다 (선행 9). 회원 세션 `MBR_DEVICE_SESSION`과 나눈다 (16-1 A). '
      '요청마다 "종료 안 됨 + 마지막 활동 + 비활동 한도 > 지금 + 절대 만료 > 지금"을 확인하고, 마지막 활동은 1분에 한 번만 고친다. '
      '2차 인증을 마치기 전 세션은 2차 인증 화면 말고는 쓸 수 없다 (AD-16 A). 퇴사·잠금·역할 회수 트랜잭션이 그 관리자의 열린 세션을 함께 끊는다 (5조 2항, 6조 4항).',
 basis='선행 9, 16-1 A, 16-5 C, AD-15 A, AD-16 A, AD-17 A, AD-18 A, 안전성 확보조치 기준 6조 4항',
 pk='대리 PK `AUTO_INCREMENT`',
 delete='종료된 행은 종료 + 90일 뒤 일 배치가 DELETE (AD-15 A). 법정 접속기록은 SYS 접속기록 3년 (AD-18 A, SY-11 A, AD-23 A)',
 part='없음 (행 DELETE, 아무도 가리키지 않음)', keep='종료 + 90일',
 cols=[
 ('식별', [
  ('ADMIN_SESSION_ID','관리자 세션 ID','Administrator Session Unique Identifier',ID,'N','','PK',''),
  fk('ADMIN_USER_ID','관리자 ID','Administrator User Identifier','SYS_ADMIN_USER','N','',''),
  ('SESSION_TOKEN_HASH','세션 토큰 해시','Session Token Hash','BINARY(32)','N','','UK',
   '브라우저 쿠키에 준 무작위 토큰의 SHA-256 해시. 원문은 저장하지 않는다 (AD-15 A, 회원 리프레시 토큰과 같은 방식).'),
 ]),
 ('기간·활동', [
  ('ISSUED_AT','세션 발급 일시','Session Issued At',TS,'N',NOW,'','비밀번호 확인을 마치고 세션을 만든 시각.'),
  ('ABSOLUTE_EXPIRES_AT','절대 만료 일시','Session Absolute Expiration At',TS,'N','','CK (테이블 수준)','발급 + 정책값(`ADMIN_POLICY`의 세션 절대 만료 시간). 활동이 있어도 이 시각 뒤에는 다시 로그인한다 (AD-15 A). 발급 일시보다 뒤 (CHECK).'),
  ('LAST_ACTIVITY_AT','마지막 활동 일시','Last Activity At',TS,'N',NOW,'','마지막 요청 시각. 1분에 한 번만 UPDATE. 이 값 + 비활동 한도(정책값)가 지나면 자동 차단 (6조 4항, AD-15 A).'),
  ('SECOND_FACTOR_VERIFIED_AT','2차 인증 완료 일시','Second Factor Verified At',TS,'Y','','',
   '휴대폰 인증번호(`SYS_VERIFICATION_CODE`, 목적 관리자 로그인) 확인 시각. NULL이면 2차 인증 화면만 쓸 수 있다. 로그인마다 받고 신뢰 기기는 없다 (16-5 C, AD-16 A).'),
 ]),
 ('접속 정보', [
  ('LOGIN_IP','로그인 요청 IP 주소','Login Request IP Address','VARCHAR(45)','N','','',
   'IPv4·IPv6. 허용 대역 제한은 인프라(방화벽·VPN)가 하고 DB에는 기록만 둔다 (6조 1항, AD-17 A).'),
  ('USER_AGENT_VAL','브라우저 User-Agent','Browser User Agent','VARCHAR(500)','Y','','','요청 `User-Agent` 머리글. 500자를 넘으면 자른다.'),
 ]),
 ('종료', [
  ('ENDED_AT','세션 종료 일시','Session Ended At',TS,'Y','','','종료 사유와 함께 NULL / NOT NULL (CHECK). 만료를 다음 요청이나 정리 배치가 발견하면 그때 채운다 (AD-15 A).'),
  cd('SESSION_END_REASON_CD','세션 종료 사유 코드','Session End Reason Code','Y','로그아웃, 비활동 만료, 절대 만료, 강제 종료, 계정 잠금·퇴사 (AD-15 A).'),
 ]),
 ],
 idx=['UK `UK_SYS_ADMIN_SESSION_SESSION_TOKEN_HASH` (`SESSION_TOKEN_HASH`) (AD-15 A)',
      'IX `IX_SYS_ADMIN_SESSION_ADMIN_USER_ID_ENDED_AT` (`ADMIN_USER_ID`, `ENDED_AT`) (FK, 퇴사·잠금 때 열린 세션 종료)',
      'IX `IX_SYS_ADMIN_SESSION_ENDED_AT_LAST_ACTIVITY_AT` (`ENDED_AT`, `LAST_ACTIVITY_AT`) (만료 정리·90일 삭제 배치)'],
 check=['`ENDED_AT IS NULL`이면 `SESSION_END_REASON_CD IS NULL`, `ENDED_AT IS NOT NULL`이면 `SESSION_END_REASON_CD IS NOT NULL` (AD-15 A)',
        '`ABSOLUTE_EXPIRES_AT > ISSUED_AT`'])

# =========================================================== 8. 권한 변경 이력
table(t='SYS_ADMIN_ACCESS_RIGHT_CHANGE_HIST', ko='관리자 접근 권한 변경 이력', en='Administrator Permission Change History',
 desc='권한 부여·변경·말소 사건마다 1행 (선행 16-6 B, 안전성 확보조치 기준 5조 3항). 부여·회수와 같은 트랜잭션에서 쓴다. '
      '관리자 대상 사건(계정 생성, 역할·범위 부여·회수·기간 변경, 잠금·해제, 퇴사)과 역할 사건(역할 생성·사용 중지·재개, 역할-권한 추가·삭제)을 함께 담는다 (AD-19 A, 재개 AD-52 A). '
      '관리자-역할·범위 행은 1년 뒤 지우므로 값으로만 가리키고, FK는 지우지 않는 행(관리자, 역할, 권한, 창고, 브랜드)에만 건다 (AD-19 A). '
      '예: MD 7번 퇴사 한 번으로 퇴사 1행 + 역할 회수 3행 + 브랜드 범위 회수 2행.',
 basis='선행 16-6 B, AD-19 A, AD-20 A, 안전성 확보조치 기준 5조 3항',
 pk='대리 PK `AUTO_INCREMENT`',
 delete='처리 일시 + 3년(정책값)이 지나면 일 배치가 DELETE (AD-20 A)',
 part='없음 (행이 적음, 연 수백 행, AD-20 A)', keep='처리 일시 + 3년',
 cols=[
 ('식별', [
  ('ADMIN_ACCESS_RIGHT_CHANGE_HIST_ID','접근 권한 변경 이력 ID','Permission Change History Unique Identifier',ID,'N','','PK',''),
  cd('ACCESS_RIGHT_CHANGE_TYPE_CD','접근 권한 변경 유형 코드','Permission Change Event Type Code',n=30,desc='14가지 (AD-19 A). 유형마다 필수 컬럼이 다르다 (CHECK).'),
  ('PROCESSED_AT','처리 일시','Permission Change Processed At',TS,'N',NOW,'','부여·회수 트랜잭션의 시각. 3년 보관 기산 (AD-20 A).'),
 ]),
 ('대상', [
  fk('TARGET_ADMIN_USER_ID','대상 관리자 ID','Target Administrator User Identifier','SYS_ADMIN_USER','Y','','관리자 대상 사건이면 필수, 역할 사건(역할 생성·사용 중지·재개, 역할-권한 추가·삭제)이면 NULL (CHECK).'),
  fk('ADMIN_ROLE_ID','대상 관리자 역할 ID','Target Administrator Role Identifier','SYS_ADMIN_ROLE','Y','','역할 부여·회수·기간 변경과 역할 사건이면 필수 (CHECK).'),
  fk('ADMIN_PERMISSION_ID','대상 관리자 권한 ID','Target Administrator Permission Identifier','SYS_ADMIN_PERMISSION','Y','','역할-권한 추가·삭제이면 필수, 그 밖에는 NULL (CHECK).'),
  ('ADMIN_USER_ROLE_ID','관련 관리자 역할 부여 ID','Related Administrator User Role Assignment Identifier (Value Reference)',ID,'Y','','FK 없음 (값 참조)',
   '역할 부여·회수·기간 변경이면 그 관리자-역할 행 번호. 그 행은 1년 뒤 지워지므로 FK를 걸지 않는다 (AD-19 A).'),
  cd('SCOPE_TYPE_CD','대상 담당 범위 유형 코드','Target Data Scope Type Code','Y','범위 부여·회수·기간 변경이면 필수 (CHECK). 값 목록은 관리자-담당 범위 `SCOPE_TYPE_CD`와 같다(값 목록 CK를 함께 고친다).'),
  ('ALL_TARGET_YN','대상 유형 전체 담당 여부','Target All Targets of Scope Type Flag',YN,'Y','','CK (Y/N)','범위 사건이면 필수, 그 밖에는 NULL (CHECK). Y이면 창고·브랜드 FK는 NULL.'),
  fk('WAREHOUSE_ID','대상 창고 ID','Target Warehouse Identifier','SCM_WAREHOUSE','Y','','범위 사건의 대상 창고.'),
  fk('BRAND_ID','대상 브랜드 ID','Target Brand Identifier','PRD_BRAND','Y','','범위 사건의 대상 브랜드.'),
  ('ADMIN_USER_SCOPE_ID','관련 관리자 담당 범위 ID','Related Administrator User Scope Identifier (Value Reference)',ID,'Y','','FK 없음 (값 참조)',
   '범위 사건이면 그 담당 범위 행 번호. 1년 뒤 지워지므로 FK를 걸지 않는다 (AD-19 A).'),
 ]),
 ('변경 내용', [
  ('BEFORE_VALUE_JSON','변경 전 값','Before Change Value','JSON','Y','','',
   '바뀐 항목의 변경 전 값. 코드·ID·기간·상태만 담고 개인정보는 넣지 않는다 (AD-19 A). 예: `{"VALID_TO_AT": "2026-12-05 23:59:59"}`.'),
  ('AFTER_VALUE_JSON','변경 후 값','After Change Value','JSON','Y','','','변경 후 값. 예: `{"VALID_TO_AT": "2026-12-08 23:59:59"}`.'),
  cd('ACCESS_RIGHT_CHANGE_REASON_CD','접근 권한 변경 사유 코드','Permission Change Reason Code',n=30,desc='신규 입사, 업무 변경, 임시 업무, 퇴사, 보안 조치, 인증 실패 초과, 장기 미사용, 권한 체계 변경, 정기 점검(AD-25 A), 기타 (AD-19 A).'),
  ('ACCESS_RIGHT_CHANGE_REASON_CN','접근 권한 변경 상세 사유','Permission Change Reason Content','VARCHAR(334)','Y','','','사유가 `OTHER`이면 필수 (CHECK). 예: 12월 재고 마감 지원.'),
  fk('PROCESSED_BY_ADMIN_USER_ID','처리 관리자 ID','Processed By Administrator User Identifier','SYS_ADMIN_USER','Y','',
     '변경한 관리자. 배치가 자동으로 처리한 사건(인증 실패 초과·장기 미사용 잠금)만 NULL (CHECK).'),
 ]),
 ],
 idx=['IX `IX_SYS_ADMIN_ACCESS_RIGHT_CHANGE_HIST_TGT_ADMIN_USER_ID_PROC_AT` (원래 이름 `IX_SYS_ADMIN_PERMISSION_CHANGE_HIST_TARGET_ADMIN_USER_ID_PROCESSED_AT`, MY-6 A, DG-4 A로 길어짐) (`TARGET_ADMIN_USER_ID`, `PROCESSED_AT`) (FK, 관리자별 기록)',
      'IX `IX_SYS_ADMIN_ACCESS_RIGHT_CHANGE_HIST_ADMIN_ROLE_ID_PROCESSED_AT` (`ADMIN_ROLE_ID`, `PROCESSED_AT`) (FK, 역할별 기록)',
      'IX `IX_SYS_ADMIN_ACCESS_RIGHT_CHANGE_HIST_ADMIN_PERMISSION_ID` (`ADMIN_PERMISSION_ID`) (FK, "다운로드 권한을 받은 사람" 점검)',
      'IX `IX_SYS_ADMIN_ACCESS_RIGHT_CHANGE_HIST_WAREHOUSE_ID` (`WAREHOUSE_ID`) (FK)',
      'IX `IX_SYS_ADMIN_ACCESS_RIGHT_CHANGE_HIST_BRAND_ID` (`BRAND_ID`) (FK)',
      'IX `IX_SYS_ADMIN_ACCESS_RIGHT_CHANGE_HIST_PROCESSED_BY_ADMIN_USER_ID` (`PROCESSED_BY_ADMIN_USER_ID`) (FK)',
      'IX `IX_SYS_ADMIN_ACCESS_RIGHT_CHANGE_HIST_PROCESSED_AT` (`PROCESSED_AT`) (3년 삭제 배치)'],
 check=['사건 유형별 필수 (AD-19 A): 계정 생성·잠금·해제·퇴사 = 대상 관리자 NOT NULL, 역할·권한·범위 컬럼 NULL. '
        '역할 부여·회수·기간 변경 = 대상 관리자·역할·관리자-역할 행 번호 NOT NULL, 권한·범위 컬럼 NULL. '
        '범위 부여·회수·기간 변경 = 대상 관리자·범위 유형·전체 여부·관리자-담당 범위 행 번호 NOT NULL, 역할·권한 NULL. '
        '역할-권한 추가·삭제 = 역할·권한 NOT NULL, 대상 관리자·범위 컬럼 NULL. 역할 생성·사용 중지·재개 = 역할 NOT NULL, 나머지 대상 NULL (재개 AD-52 A)',
        '범위 사건에서 `ALL_TARGET_YN = \'Y\'`이면 창고·브랜드 FK 모두 NULL, N이면 범위 유형에 맞는 FK 하나만 NOT NULL (관리자-담당 범위와 같은 조건)',
        '`ACCESS_RIGHT_CHANGE_REASON_CD = \'OTHER\'`이면 `ACCESS_RIGHT_CHANGE_REASON_CN IS NOT NULL`',
        '`PROCESSED_BY_ADMIN_USER_ID IS NULL`이면 `ACCESS_RIGHT_CHANGE_REASON_CD IN (\'FAILED_ATTEMPT_LIMIT\', \'LONG_INACTIVE\')` (자동 잠금만 처리 관리자 없음)'])

TABLE_GROUPS = [
 ('관리자 계정', ['SYS_ADMIN_USER', 'SYS_ADMIN_SESSION']),
 ('역할·권한', ['SYS_ADMIN_ROLE', 'SYS_ADMIN_PERMISSION', 'SYS_ADMIN_ROLE_PERMISSION', 'SYS_ADMIN_USER_ROLE', 'SYS_ADMIN_USER_SCOPE']),
 ('권한 변경 기록', ['SYS_ADMIN_ACCESS_RIGHT_CHANGE_HIST']),
]

def vals(*v): return [(a, b, c, d, i) for i, (a, b, c, d) in enumerate(v, 1)]

_REVOKE = vals(
   ('DUTY_CHANGED','업무 변경','Duty Changed','부서 이동·담당 변경 (5조 2항)'),
   ('PERIOD_SHORTENED','기간 단축','Period Shortened','임시 권한을 예정보다 일찍 거둠'),
   ('RETIRED','퇴사','Retired','퇴사 트랜잭션이 남은 역할·범위를 한 번에 회수 (AD-7 A)'),
   ('SECURITY_ACTION','보안 조치','Security Action','사고 조사·오남용 의심으로 회수'),
   ('OTHER','기타','Other','상세 사유 필수 (CHECK)'))

CODES = {
 'ADMIN_USER_STATUS_CD': vals(
   ('PENDING','대기','Pending','계정 발급 뒤 첫 로그인 전. 임시 비밀번호로 들어와 바로 바꿔야 사용으로 바뀜 (AD-4 A, AD-5 A)'),
   ('ACTIVE','사용','Active','정상 사용'),
   ('LOCKED','잠금','Locked','잠금 사유 필수 (CHECK, AD-4 A)'),
   ('RETIRED','퇴사','Retired','역할·범위 회수, 세션 종료, 퇴사 다음 날 연락처 파기 (AD-7 A, AD-27 A). 되돌리지 않고 재입사는 새 계정')),
 'LOCK_REASON_CD': vals(
   ('FAILED_ATTEMPT_LIMIT','인증 실패 초과','Login Failure Exceeded','연속 실패가 정책값에 닿아 자동 잠금 (5조 6항, AD-6 A). 계정·권한 관리자가 비밀번호를 재설정해 해제(임시 비밀번호는 문자로만, 본인 재설정은 두지 않음, AD-47 A)'),
   ('LONG_INACTIVE','장기 미사용','Long Inactive','마지막 로그인이 정책값보다 오래되어 매일 배치가 잠금 (AD-6 A). 부서장 확인 뒤 계정·권한 관리자가 해제'),
   ('ADMIN_SUSPENDED','관리자 정지','Suspended by Administrator','사고 조사 등으로 최고 관리자가 정지. 최고 관리자만 해제 (AD-4 A)')),
 'PERMISSION_ACTION_CD': vals(
   ('READ','조회','Read','화면 조회. `ATTR1` = N'),
   ('WRITE','등록·수정','Write','등록·수정 저장. `ATTR1` = N'),
   ('DELETE','삭제','Delete','삭제·사용 중지. `ATTR1` = N'),
   ('APPROVE','승인','Approve','결재·승인 (예: 가격 변경 요청 승인). `ATTR1` = N'),
   ('DOWNLOAD','다운로드','Download','엑셀 등 파일로 내려받기. 개인정보가 든 목록이면 개인정보 권한 (8조 2항, AD-9 A). `ATTR1` = Y'),
   ('EXPORT','자료 내려받기 (개인정보 없음)','Export (No Personal Information)','개인정보가 없는 자료(통계 등)를 파일로 내려받기. 개인정보 권한이 아니고 인터넷망 차단 대상이 아니다 (통계 ST-38 B). `ATTR1` = N'),
   ('PII_UNMASK','개인정보 마스킹 해제','Personal Information Unmask','마스킹된 개인정보를 원문으로 보기 (AD-9 A). `ATTR1` = Y')),
 'SCOPE_TYPE_CD': vals(
   ('WAREHOUSE','창고','Warehouse','`SCM_WAREHOUSE` 대상. 재고·출고·WMS 화면 (AD-13 A)'),
   ('BRAND','브랜드','Brand','`PRD_BRAND` 대상. 상품 등록·검수·가격 화면 (AD-13 A)')),
 'REVOCATION_REASON_CD': _REVOKE,
 'SESSION_END_REASON_CD': vals(
   ('LOGOUT','로그아웃','Logout','관리자가 직접 로그아웃'),
   ('IDLE_EXPIRED','비활동 만료','Idle Expired','마지막 활동 + 비활동 한도가 지남 (6조 4항)'),
   ('ABSOLUTE_EXPIRED','절대 만료','Absolute Expired','절대 만료 일시가 지남'),
   ('FORCED_TERMINATION','강제 종료','Forced Termination','계정·권한 관리자가 세션을 끊음, 역할 회수 때 함께 끊음'),
   ('ACCOUNT_DEACTIVATED','계정 잠금·퇴사','Account Locked or Retired','잠금·퇴사 트랜잭션이 함께 끊음 (AD-7 A, 5조 2항)')),
 'ACCESS_RIGHT_CHANGE_TYPE_CD': vals(
   ('ACCOUNT_CREATED','계정 생성','Account Created','관리자 계정 발급'),
   ('ROLE_GRANTED','역할 부여','Role Granted','관리자-역할 행 생성'),
   ('ROLE_REVOKED','역할 회수','Role Revoked','관리자-역할 행 회수'),
   ('ROLE_PERIOD_CHANGED','역할 기간 변경','Role Period Changed','유효 시작·종료 변경'),
   ('SCOPE_GRANTED','범위 부여','Scope Granted','관리자-담당 범위 행 생성'),
   ('SCOPE_REVOKED','범위 회수','Scope Revoked','관리자-담당 범위 행 회수'),
   ('SCOPE_PERIOD_CHANGED','범위 기간 변경','Scope Period Changed','유효 시작·종료 변경'),
   ('ACCOUNT_LOCKED','계정 잠금','Account Locked','잠금 (사유는 변경 후 값 JSON)'),
   ('ACCOUNT_UNLOCKED','잠금 해제','Account Unlocked','잠금 해제'),
   ('ACCOUNT_RETIRED','퇴사','Account Retired','퇴사 처리 (같은 트랜잭션의 역할·범위 회수 행이 함께 생김)'),
   ('ROLE_PERMISSION_ADDED','역할-권한 추가','Role Permission Added','역할에 권한 추가. 그 역할 보유자 모두의 권한이 바뀜'),
   ('ROLE_PERMISSION_REMOVED','역할-권한 삭제','Role Permission Removed','역할에서 권한 삭제'),
   ('ROLE_CREATED','역할 생성','Role Created','새 역할'),
   ('ROLE_STOPPED','역할 사용 중지','Role Stopped','역할 `USE_YN = N` (보유자가 없을 때만, AD-12 A)'),
   ('ROLE_RESUMED','역할 사용 재개','Role Resumed','중지한 역할을 `USE_YN = Y`로 되돌림. 사유 필수 (AD-52 A)')),
 'ACCESS_RIGHT_CHANGE_REASON_CD': vals(
   ('HIRED','신규 입사','Hired','첫 계정·역할'),
   ('DUTY_CHANGED','업무 변경','Duty Changed','부서 이동·담당 변경'),
   ('TEMPORARY_DUTY','임시 업무','Temporary Duty','기간 한정 권한 (예: 월 마감)'),
   ('RETIRED','퇴사','Retired','퇴사 처리'),
   ('SECURITY_ACTION','보안 조치','Security Action','사고 조사·정지·해제'),
   ('FAILED_ATTEMPT_LIMIT','인증 실패 초과','Login Failure Exceeded','자동 잠금 (처리 관리자 NULL)'),
   ('LONG_INACTIVE','장기 미사용','Long Inactive','자동 잠금 (처리 관리자 NULL)'),
   ('PERMISSION_STRUCTURE_CHANGED','권한 체계 변경','Permission Structure Changed','역할 생성·중지, 역할-권한 추가·삭제'),
   ('PERIODIC_REVIEW','정기 점검','Periodic Review','접근 권한 정기 점검에서 회수·변경 (AD-25 A, 4조 4항)'),
   ('OTHER','기타','Other','상세 사유 필수 (CHECK)')),
}
# 개인정보 보유 사유 (공통 컬럼, 렌더러가 붙임): 회원 그룹 `PII_RETENTION_REASON`(1007)에 더하는 값이고 관리자 블록에서 번호를 받는다 (결제와 같은 방식).
CODES['PII_RETENTION_REASON_CD'] = vals(
   ('ADMIN_RETIRED','관리자 퇴사 후 보유','Retained after Administrator Retirement','관리자 퇴사일부터 정책값 기간(0일, AD-27 A). 퇴사 다음 날 일 배치가 휴대폰·이메일 암호문·해시를 NULL (AD-7 A). 이름·사번은 남긴다 (AD-28 A)'))
# 이름이 같은 컬럼(SCOPE_TYPE_CD, REVOCATION_REASON_CD)은 값 목록 하나를 함께 쓴다 (CODES 키가 컬럼 이름).
CODE_PHASE = {}

# 관리자 정책값 (공통코드 정책 그룹 `ADMIN_POLICY`, CM-15 A·CM-17 A 형식: ATTR1 값, ATTR2 단위). 값을 정하지 않은 것은 빈 값 (CM-26 A).
# (코드, 한글, 영문, 값, 단위, 근거, 설명)
POLICY = [
 ('AUTHENTICATION_FAILURE_LIMIT', '연속 인증 실패 한도', 'Login Failure Limit', '5', 'COUNT', 'AD-6 A, 5조 6항', '비밀번호 실패와 2차 인증번호 실패를 같은 연속 실패 수로 세어 이 횟수에 닿으면 관리자 계정을 잠근다. 잠금은 계정·권한 관리자의 비밀번호 재설정으로만 푼다 (AD-6 A, AD-47 A, 구현 IM-122 A)'),
 ('PASSWORD_VALID_PERIOD', '비밀번호 유효 기간', 'Password Expiration Period', '90', 'DAY', 'AD-5 A', '변경 일시 + 이 기간이 지나면 로그인 때 변경. 값은 구현 IM-122 A 설정값 (CM-40 A, CM-51 A로 확정)'),
 ('PASSWORD_HISTORY_COUNT', '재사용 금지 최근 비밀번호 수', 'Password History Count', '3', 'COUNT', 'AD-5 A', '최근 해시 목록 개수. 값은 구현 IM-122 A 설정값 (CM-40 A, CM-51 A로 확정)'),
 ('LONG_INACTIVE_LOCK_PERIOD', '장기 미사용 잠금 기간', 'Long Inactive Lock Period', '90', 'DAY', 'AD-6 A', '마지막 로그인 뒤 이 기간이 지나면 잠금. 값은 구현 IM-209 A 설정값 (CM-40 A, CM-51 A로 확정)'),
 ('SESSION_IDLE_TIMEOUT', '세션 비활동 만료 시간', 'Session Idle Timeout', '30', 'MINUTE', 'AD-15 A, 6조 4항', '마지막 활동 뒤 이 시간이 지나면 자동 차단. 값은 구현 IM-122 A 설정값 (CM-40 A, CM-51 A로 확정)'),
 ('SESSION_ABSOLUTE_TIMEOUT', '세션 절대 만료 시간', 'Session Absolute Timeout', '12', 'HOUR', 'AD-15 A', '발급 뒤 이 시간이 지나면 다시 로그인. 값은 구현 IM-122 A 설정값 (CM-40 A, CM-51 A로 확정)'),
 ('ENDED_SESSION_RETENTION_PERIOD', '종료 세션 보관 기간', 'Ended Session Retention Period', '90', 'DAY', 'AD-15 A', '종료 뒤 이 기간이 지나면 세션 행 삭제'),
 ('REVOKED_GRANT_RETENTION_PERIOD', '회수·종료된 역할·담당 범위 보관 기간', 'Revoked Grant Retention Period', '1', 'YEAR', 'AD-11 A, AD-14 A', '관리자-역할·담당 범위 행 삭제'),
 ('ACCESS_RIGHT_CHANGE_HIST_RETENTION_PERIOD', '접근 권한 변경 이력 보관 기간', 'Permission History Retention Period', '3', 'YEAR', 'AD-20 A, 5조 3항', '법정 최소 3년'),
 ('RETIRED_PII_RETENTION_PERIOD', '퇴사자 연락처 보유 기간', 'Retired Administrator Contact Retention Period', '0', 'DAY', 'AD-7 A, AD-27 A, 개인정보 보호법 21조 1항', '퇴사일 + 이 기간 뒤 일 배치가 연락처 파기 (0 = 퇴사 다음 날)'),
 # 2026-12-06 법률 검토로 더함 (AD-24 A, AD-25 A). CODE_ID는 adm/cmm.py 늦은 블록(102821~)에서 받는다.
 ('PASSWORD_MIN_LENGTH', '관리자 비밀번호 최소 길이', 'Password Minimum Length', '10', 'COUNT', 'AD-24 A, 5조 5항, 시행령 30조 1항 2호 나목', '이 글자 수보다 짧은 새 비밀번호는 거부. 값은 구현 IM-122 A 설정값 (CM-40 A, CM-51 A로 확정)'),
 ('PASSWORD_MIN_CHAR_TYPES', '관리자 비밀번호 최소 문자 종류 수', 'Password Minimum Character Types', '3', 'COUNT', 'AD-24 A, 5조 5항', '영문 대문자·소문자·숫자·특수문자 중 이 수 이상을 섞어야 함. 값은 구현 IM-122 A 설정값 (CM-40 A, CM-51 A로 확정)'),
 ('PERMISSION_REVIEW_CYCLE', '접근 권한 정기 점검 주기', 'Permission Review Cycle', '12', 'MONTH', 'AD-25 A, 4조 4항, 5조 1·2항', '권한 보유 현황 점검 간격 (법정 연 1회 이상, 12개월이 최대)'),
]
import os as _pro, sys as _prs; _prs.path.insert(0, _pro.path.join(_pro.path.dirname(_pro.path.abspath(__file__)), '..', 'util')); import policy_range as _PR  # 허용 범위 (공통코드 CM-56 A, 구현 IM-571 B)
POLICY = _PR.apply('ADMIN_POLICY', POLICY, 6)

CONFIRMED_GROUPS = set()
CONFIRMED_TABLES = set()

CONFIRM = [
 ('테이블 이름', '8개 모두 후보. 다른 도메인이 `SYS_ADMIN_USER`로 FK를 걸고 있어, 이름을 바꾸면 6개 도메인과 WMS 정의서를 함께 고친다. 다른 도메인 정의서의 "관리자 도메인에서 확정" 문구는 그 도메인을 다시 열 때 고친다 (AD-21 A).', '테이블 8개'),
 ('정책값 [닫힘]', '2026-12-13 닫음: 구현 설정값을 [예]로 적고(CM-40 A) 지금 값으로 확정했다(공통코드 CM-51 A). 연속 실패 5회, 만료 90일, 재사용 금지 3개, 장기 미사용 90일, 세션 30분·12시간, 최소 10자·3종류.', '`ADMIN_POLICY`'),
 ('이름 파기 [닫힘]', '2026-12-06 법률 검토로 닫음: 이름·사번·로그인 ID는 다른 도메인 기록과 법정 기록이 가리키는 동안 처리 목적이 남아 계정 행과 함께 남긴다 (AD-28 A).', '`ADMIN_NM`'),
 ('1차 메뉴 목록 [닫힘]', '2026-12-13 닫음: 1차 메뉴 22개와 동작, 시드 역할 8개의 권한을 정했다 (AD-36 A~AD-45 A, `MENUS`·`ROLES`, 정책명세 부록).', '`SYS_ADMIN_PERMISSION`, `SYS_ADMIN_ROLE_PERMISSION`'),
 ('SYS 넘김 [닫힘]', '2026-12-13 닫음 (확인 목록 정리, 회원 C-292 경위): 접속 기록·인증번호·작업 로그는 시스템 설계(SY-9 A, SY-11 A, SY-16 A)와 구현(IM-116 A, IM-118 A, IM-215 A)으로 반영됐다.', 'SYS 도메인'),
]

PHASE = {t['t']: '1차' for t in T}
PHASE_COL = {}

# =========================================================== 1차 메뉴와 역할별 권한 (2026-12-13 AD-36~AD-45, 시드 원본. 정책명세 부록이 읽는다)
# (메뉴 코드, 화면, 담당 범위, 동작 목록)
_R, _W, _A, _U, _D, _E = 'READ', 'WRITE', 'APPROVE', 'PII_UNMASK', 'DOWNLOAD', 'EXPORT'
MENUS = [
 ('PRD_STYLE', '상품 등록·심사', '브랜드', (_R, _W, _A)),  # 메뉴 이름 '상품 등록·검수' → '상품 등록·심사' (2026-12-21 사용자 확정, 사진·입고·알림 검수는 그대로)
 ('PRD_PRICE_CHANGE', '가격 변경 요청·결재', '브랜드', (_R, _W, _A)),
 ('PRD_MASTER', '브랜드·시즌·컬러·관리 분류', '브랜드 (브랜드 행을 고칠 때만)', (_R, _W)),
 ('MBR_MEMBER', '회원 관리', '없음', (_R, _W, _U, _D)),
 ('ORD_ORDER', '주문 목록·상세', '없음', (_R, _U, _D)),
 ('PAY_PAYMENT', '결제·환불·예외 처리', '없음', (_R, _W, _U, _E)),
 ('INV_STOCK', '재고 현황·조정·창고 이동·예외', '창고', (_R, _W, _E)),
 ('INV_GRADE_STANDARD', '재고 등급 기준', '없음', (_R, _W, _A)),
 ('DLV_SHIPMENT', '출고·배송 완료·재발송', '창고', (_R, _W, _U, _E)),
 ('SCM_WAREHOUSE_SETUP', '창고·로케이션', '창고', (_R, _W)),
 ('SYS_STAT_SALES', '매출 통계', '없음', (_R, _E)),
 ('SYS_STAT_PRODUCT', '상품 판매 통계', '없음', (_R, _E)),
 ('SYS_STAT_MEMBER', '회원 통계', '없음', (_R, _E)),
 ('SYS_NOTIFICATION', '알림 발송', '없음', (_R, _W)),
 ('SYS_BATCH', '배치 이력·수동 실행', '없음', (_R, _W)),
 ('SYS_CODE', '공통코드·정책값', '없음', (_R, _W)),
 ('SYS_BUSINESS_CALENDAR', '영업일 달력', '없음', (_R, _W)),
 ('SYS_EXTERNAL_VENDOR', '외부 업체', '없음', (_R, _W)),
 ('SYS_ADMIN_USER', '관리자 계정', '없음', (_R, _W)),
 ('SYS_ADMIN_ROLE', '역할·권한', '없음', (_R, _W)),
 ('SYS_PII_ACCESS_LOG', '개인정보 접속 기록 점검', '없음', (_R, _W)),
 ('SYS_ADMIN_ACTION_LOG', '작업 로그·데이터 변경 로그', '없음', (_R,)),
]
ISOLATION = {('MBR_MEMBER', _D), ('ORD_ORDER', _D), ('SYS_ADMIN_USER', _W), ('SYS_ADMIN_ROLE', _W)}  # 인터넷망 차단 대상 Y (AD-26 A, AD-43 A)
# 1차 시드 역할 8개: (역할 코드, 이름, 발급 때 함께 줄 담당 범위, {메뉴: 동작}). 최고 관리자는 모든 행.
ROLES = [
 ('SUPER_ADMIN', '최고 관리자', '브랜드 전체, 창고 전체', {m: a for m, _n, _s, a in MENUS}),
 ('ACCOUNT_ADMIN', '계정·권한 관리', '-', {'SYS_ADMIN_USER': (_R, _W), 'SYS_ADMIN_ROLE': (_R, _W), 'SYS_ADMIN_ACTION_LOG': (_R,)}),
 ('MD', 'MD', '담당 브랜드, 창고 전체', {'PRD_STYLE': (_R, _W), 'PRD_PRICE_CHANGE': (_R, _W), 'PRD_MASTER': (_R, _W), 'INV_STOCK': (_R,), 'SYS_STAT_PRODUCT': (_R, _E)}),
 ('PRICE_APPROVER', '가격 결재', '담당 브랜드', {'PRD_STYLE': (_R, _A), 'PRD_PRICE_CHANGE': (_R, _A), 'PRD_MASTER': (_R,), 'SYS_STAT_PRODUCT': (_R,)}),
 ('LOGISTICS', '물류', '담당 창고, 브랜드 전체', {'INV_STOCK': (_R, _W, _E), 'INV_GRADE_STANDARD': (_R, _W), 'DLV_SHIPMENT': (_R, _W, _U, _E), 'SCM_WAREHOUSE_SETUP': (_R, _W),
   'PRD_STYLE': (_R,), 'SYS_BUSINESS_CALENDAR': (_R,)}),
 ('PAYMENT_OPERATOR', '결제 운영', '-', {'ORD_ORDER': (_R,), 'PAY_PAYMENT': (_R, _W, _U, _E), 'SYS_STAT_SALES': (_R, _E), 'SYS_EXTERNAL_VENDOR': (_R,)}),
 ('CUSTOMER_SERVICE', '고객 응대', '브랜드 전체, 창고 전체', {'ORD_ORDER': (_R, _U), 'MBR_MEMBER': (_R, _U), 'PAY_PAYMENT': (_R,), 'DLV_SHIPMENT': (_R, _U), 'PRD_STYLE': (_R,),
   'SYS_NOTIFICATION': (_R, _W), 'SYS_STAT_MEMBER': (_R,)}),
 ('PRIVACY_OFFICER', '개인정보 보호 담당', '-', {'SYS_PII_ACCESS_LOG': (_R, _W), 'SYS_ADMIN_ACTION_LOG': (_R,), 'SYS_BATCH': (_R,), 'SYS_ADMIN_USER': (_R,), 'SYS_ADMIN_ROLE': (_R,)}),
]
_mn = {m: a for m, _n, _s, a in MENUS}
assert len(_mn) == len(MENUS) == 22 and len(ROLES) == 8
assert all(_R in a for a in _mn.values()) and all(m in _mn and set(a) <= set(_mn[m]) and _R in a for *_x, p in ROLES for m, a in p.items())  # AD-39 A
assert all(a in _mn[m] for m, a in ISOLATION) and all(a in {x[0] for x in CODES['PERMISSION_ACTION_CD']} for v in _mn.values() for a in v)
# AD-46 A (2026-12-13): 메뉴 목록 뒤에 더한 동작. 권한 ID는 MENUS 순서 뒤 끝에 이어 매기고(구현 시드 55번), 최고 관리자에게만 준다. MENUS 튜플은 그대로 둔다.
LATE_ACTIONS = [('INV_STOCK', _A),  # 실사 조정·관리자 정정·이동 중 분실 정리의 승인 (재고 IC-541 A·IC-542 A, 구현 IM-304 A·IM-314 A)
                ('PRD_MASTER', _A),  # 표준 컬러 초안 승인·반려, 등록자 ≠ 승인자 (상품 PC-354 A, 2026-12-13)
                ('SYS_NOTIFICATION', _A),  # 알림 템플릿 승인·반려·카카오 검수 결과 확인, 작성자 ≠ 승인자 (알림 NT-58 A, 2026-12-13)
                ('ORD_ORDER', _W)]  # 주문 보류 걸기·해제, 출고 요청 뒤 배송지 변경 (AD-50 A, 2026-12-13). 반품 확인은 (DLV_SHIPMENT, WRITE) + 담당 창고 (AD-51 A)
assert all(m in _mn and x not in _mn[m] and x in {y[0] for y in CODES['PERMISSION_ACTION_CD']} for m, x in LATE_ACTIONS)
# AD-54 A (2026-12-19): 메뉴 목록 뒤에 더한 메뉴. 권한 ID는 늦게 더한 동작 뒤에 이어 매기고(권한 59·60번), 최고 관리자에게만 준다(반영 해석). MENUS 튜플은 그대로 둔다.
# 2026-12-24 AI 메뉴 SYS_AI(구현 IM-1004 A)는 V13을 바꾸지 않고 V30에 넣는다 (ddl/seed.py TAIL_SEED)
LATE_MENUS = [('PAY_PG_SETTING', 'PG 라우팅·카드사 계약', '없음', (_R, _W)),  # PG 라우팅·카드사 계약·코드 대응 행 등록 (결제 PG 선택 조)
              ('MBR_REQUEST', '고객 요청 처리', '없음', (_R, _W)),  # 모든 기기 로그아웃·탈퇴 대리 접수·광고 수신 대리 거부, 회원 상세의 단추 (AD-55 A, 구현 IM-882 A)
              ('SYS_PII_BREACH', '개인정보 유출 대응', '없음', (_R, _W, _A)),
              ('SYS_AI', 'AI 사용량·시험 결과·설계 문서', '없음', (_R,))]  # 사고 등록·통지 대상·단계 기록은 개인정보 보호 담당, 발송(승인)은 최고 관리자 (시스템 SY-44 A, 구현 IM-899 A)  # 모든 기기 로그아웃·탈퇴 대리 접수·광고 수신 대리 거부, 회원 상세의 단추 (AD-55 A, 구현 IM-882 A)
assert not {m for m, *_x in LATE_MENUS} & set(_mn)
MENU_ACTIONS = {m: tuple(a) + tuple(x for mm, x in LATE_ACTIONS if mm == m) for m, a in _mn.items()}
MENU_ACTIONS.update({m: tuple(a) for m, _n, _s, a in LATE_MENUS})
ALL_MENUS = MENUS + LATE_MENUS  # 정책명세 부록·설명서가 읽는 1차 메뉴 전체 (25개)
PERMISSION_ROW_CNT = sum(len(a) for a in MENU_ACTIONS.values())
# 늦게 더한 동작을 받는 역할 (최고 관리자는 늦게 더한 동작을 모두 받는다). ROLES 튜플은 그대로 두고 여기서 합친다 (상품 PC-354 A)
LATE_GRANTS = {'SUPER_ADMIN': list(LATE_ACTIONS) + [(m, x) for m, _n, _s, a in LATE_MENUS for x in a], 'PRICE_APPROVER': [('PRD_MASTER', _A)], 'CUSTOMER_SERVICE': [('ORD_ORDER', _W), ('MBR_REQUEST', _R), ('MBR_REQUEST', _W)], 'PRIVACY_OFFICER': [('SYS_PII_BREACH', _R), ('SYS_PII_BREACH', _W)]}  # AD-50 A: 고객 응대에 주문 쓰기, AD-55 A: 고객 요청 처리
ROLE_ACTIONS = {r: {m: tuple(a) + tuple(x for mm, x in LATE_GRANTS.get(r, []) if mm == m) for m, a in p.items()} for r, _n, _s, p in ROLES}
for _m, _n, _s, _a in LATE_MENUS: ROLE_ACTIONS['SUPER_ADMIN'][_m] = tuple(_a)
for _r, _g in LATE_GRANTS.items():  # 역할에 없던 메뉴를 늦게 준 경우 (AD-55 A)
    for _m in dict.fromkeys(m for m, _x in _g): ROLE_ACTIONS[_r].setdefault(_m, tuple(x for mm, x in _g if mm == _m))
assert all(m in ROLE_ACTIONS[r] or r == 'SUPER_ADMIN' for r, g in LATE_GRANTS.items() for m, _x in g)
