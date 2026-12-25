# 알림(NTF) 도메인 테이블·컬럼 정의 (제안, 확정 전). 1차 전에 하는 알림 최소 설계 (구현 전 점검 4번, 공통코드 → 관리자 → 시스템 → 배치 → 알림).
# 근거: 선행결정 13(13-3 채널 4개, 13-4 A 채널 통합 발송 이력, NT-3 B로 파티션 부분 변경), 9(Redis 없음), 11-1 C(앱 배치 발송), 5(해시), 6(대상별 FK), 8(행위자),
#       MY-7 A, 알림 컬럼 검토 NT-1~NT-37 (2026-12-05, NT-29~NT-37은 법률 검토 2026-12-06). 테이블 이름은 후보다 (NT-26 B).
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

def cd(p, ko, en, null='N', desc='', n=20, ck='CK (값 목록)', df=''):
    return (p, ko, en, f'VARCHAR({n})', null, df, ck, desc)

T = []
def table(**kw):
    kw.setdefault('idx', []); kw.setdefault('check', []); kw.setdefault('pii', False); kw.setdefault('ldel', False)
    T.append(kw)

_FIN = "('DELIVERED', 'FAILED', 'SUPPRESSED', 'CANCELED')"

# =========================================================== 1. 알림 발송
table(t='SYS_NOTIFICATION_SEND', ko='알림 발송', en='Notification Send',
 desc='알림 한 건을 한 채널로 한 번 보내는 시도마다 1행 (NT-1 A). 알림톡이 실패해 문자로 바꿔 보내면 같은 발송 키의 새 행(시도 순번 +1)이 원래 행을 가리킨다 (NT-6 A). '
      '업무 트랜잭션이 대기 행을 INSERT하면 앱 발송 배치가 잡아 업체를 호출하고 결과로 UPDATE한다. 이 행이 대기열이고 이력이다 (NT-2 A, 선행 9·11-1 C). '
      '선행 13-4 A의 채널 통합 발송 이력이고, 월 파티션은 두지 않는다 (NT-3 B: FK·중복 방지 UK를 지키고 보관 기한이 지난 행을 매일 나눠 DELETE). '
      '수신 번호·이메일 원문은 두지 않고 HMAC 해시만 둔다 (선행 13-4, NT-13 A). '
      '예: 주문 1001 계약 서면 — 시도 1 알림톡 실패(카카오톡 미사용) → 시도 2 LMS 10:03:15 도달 → 같은 트랜잭션에서 주문 행 서면 교부 일시·수단 반영.',
 basis='선행 13-3, 13-4 A(NT-3 B 변경), 9, 11-1 C, 5, 6, 8, MY-7 A, NT-1 A~NT-8 A, NT-11 A~NT-16 A, NT-18 A~NT-25 A',
 pk='대리 PK `NOTIFICATION_SEND_ID` `AUTO_INCREMENT` (NT-26 B). 업무 키는 (발송 키, 시도 순번) UK',
 delete='보관 기한 일시가 지난 행을 일 정리 작업 `SYS_NOTIFICATION_PURGE`가 나눠서 DELETE한다. 같은 발송 키의 행이 모두 기한이 지났을 때 함께 지운다(대체 발송 자기 FK, NT-23 A). 결과가 끝나지 않은 행은 지우지 않는다',
 part='없음 (대체 발송 자기 FK·업체·템플릿 FK와 중복 방지 UK를 지킴, NT-3 B로 선행 13-4 A의 월 파티션을 바꿈, MY-7 A). 1차 거래 알림 하루 약 3만 행',
 keep='결과 확정 일시 + 알림 종류의 보관 개월 (전자상거래법 통지 3종 60개월은 전자상거래법 시행령 6조 1항 2·3호, 의무 통지 4종 60개월은 의무 이행 증빙용 내부 기준, 선물 알림은 선물 받는 사람 정보 파기 때까지, 그 밖 정책값 12개월, NT-23 A, NT-32 A~NT-34 A)',
 cols=[
 ('식별', [
  ('NOTIFICATION_SEND_ID', '알림 발송 ID', 'Notification Send Unique Identifier', ID, 'N', '', 'PK',
   '다른 도메인이 발송 행을 가리킬 때는 값으로만 둔다 (발송 행이 먼저 지워짐, NT-25 A).'),
  ('SEND_KEY_VAL', '알림 발송 키', 'Notification Send Key Value', 'VARCHAR(200)', 'N', '', 'UK1',
   '`{알림 종류}:{업무 ID}[:{차수}]` 형식 (NT-4 A). 같은 업무 사건으로 같은 알림이 두 번 나가지 않게 (발송 키, 시도 순번) UK로 막는다. '
   '의도적 재발송(선물 링크 다시 보내기, 계약 서면 재발송)은 차수를 올린다. 알림 종류별 형식은 정책명세 부록. 예: `ORD_CONTRACT_DOCUMENT:1001`, `DLV_SHIPPED:5531`.'),
  ('SEND_ATTEMPT_SN', '발송 채널 시도 순번', 'Notification Send Attempt Sequence Number', 'INT', 'N', '1', 'UK1, CK (1 이상)',
   '같은 발송 키에서 몇 번째 채널인가. 첫 채널 1, 대체 발송마다 +1 (NT-6 A). 같은 채널의 재시도는 행 안의 재시도 횟수로 세고 순번을 올리지 않는다 (NT-22 A).'),
  cd('NOTIFICATION_TYPE_CD', '알림 종류 코드', 'Notification Type Code', n=50, ck='복합 FK, CK (값 목록)',
     desc='템플릿 행의 알림 종류 사본 (복합 FK로 템플릿과 같음을 DB가 지킴). 발송 키 앞부분과 같다 (NT-4 A, NT-9 A). 회원 + 알림 종류로 마지막 발송 시각을 찾는다 (주문 OC-29 B).'),
  cd('NOTIFICATION_CHANNEL_CD', '알림 채널 코드', 'Notification Channel Code', ck='복합 FK, CK (값 목록)',
     desc='알림톡, SMS, LMS, 이메일, 앱 푸시 (NT-7 A). 템플릿 행의 채널 사본. 업체가 길이로 SMS → LMS로 바꿔 보냈다고 알려 주면 결과 반영 때 채널과 템플릿을 함께 고친다.'),
  ('NOTIFICATION_TEMPLATE_ID', '알림 템플릿 ID', 'Notification Template Identifier', ID, 'N', '', '복합 FK → `SYS_NOTIFICATION_TEMPLATE`',
   '보낸 문구의 템플릿 버전 행 (NT-10 A). 복합 FK (`NOTIFICATION_TEMPLATE_ID`, `NOTIFICATION_TYPE_CD`, `NOTIFICATION_CHANNEL_CD`) → 템플릿 UK라 다른 종류·채널의 템플릿을 가리킬 수 없다.'),
 ]),
 ('상태', [
  cd('NOTIFICATION_SEND_STATUS_CD', '알림 발송 상태 코드', 'Notification Send Status Code', df="'PENDING'",
     desc='대기, 발송 중, 접수, 도달, 실패, 발송 안 함, 취소 (NT-5 A). 전이는 UPDATE 조건에 이전 상태를 넣어 막는다(0행이면 거절, 배송 DC-174 A와 같음). 끝난 상태(도달·실패·발송 안 함·취소)는 다시 바꾸지 않는다.'),
  ('STATUS_CHANGED_AT', '알림 발송 상태 변경 일시', 'Notification Send Status Changed At', TS, 'N', NOW, '', '상태가 마지막으로 바뀐 시각.'),
  ('SCHEDULED_SEND_AT', '알림 발송 예정 일시', 'Notification Scheduled Send At', TS, 'N', NOW, '',
   '이 시각이 지난 대기 행만 발송 배치가 잡는다 (NT-21 A). 기본 지금. 야간(21시~8시) 광고를 아침으로 미루거나(NT-14 A), 같은 채널 재시도 다음 시도 시각(NT-22 A)으로 고친다. 예: 발매 알림 판매 시작 일시.'),
  ('VENDOR_ACCEPTED_AT', '업체 접수 일시', 'Notification Vendor Requested At', TS, 'Y', '', 'CK (테이블 수준)',
   '업체 API를 마지막으로 호출한 시각. 접수 뒤 정책값 시간 안에 결과가 없으면 결과 조회 배치가 조회한다 (NT-18 A). 호출 전에 끝난 행(발송 안 함, 대기 중 취소)은 NULL.'),
  ('RESULT_CONFIRMED_AT', '발송 결과 확정 일시', 'Notification Result Confirmed At', TS, 'Y', '', 'CK (테이블 수준)',
   '끝난 상태가 된 시각. 도달 결과가 오는 채널(알림톡·SMS·LMS)은 도달·실패 시각, 오지 않는 채널(이메일·앱 푸시)은 접수 시각이 결과다 (NT-5 A). 업무 반영 기준 시각 (NT-19 A).'),
  cd('SUPPRESS_REASON_CD', '알림 발송 안 함 사유 코드', 'Notification Suppress Reason Code', 'Y', n=30,
     desc='발송 직전 판단으로 보내지 않은 이유 (NT-15 A, NT-24 A). 상태가 발송 안 함이면 필수, 아니면 NULL (CHECK). 예: 휴면 사전 안내를 보낼 연락처가 없으면 수신처 없음 → 회원 휴면 안내 일시의 근거 (회원 27-4).'),
  cd('FAILURE_REASON_CD', '알림 발송 실패 사유 코드', 'Notification Failure Reason Code', 'Y', n=30,
     desc='업체 결과 코드를 우리 분류로 바꾼 값 (NT-8 A). 대체 발송·재시도 판단에 쓴다 (NT-20 A): 수신 채널 사용 불가·수신처 없음은 다음 채널, 일시 오류·업체 오류는 같은 채널 재시도. '
          '상태가 실패면 필수 (CHECK). 재시도 대기 중인 대기 행은 마지막 일시 오류를 남긴다. 업체 코드 → 이 값 대응은 업체마다 공통코드 그룹 `SYS_NOTIFICATION_RESULT_` + 업체 코드의 `ATTR1`(시스템 SY-48 A), 대응 값은 [확인 필요: 알림 업체 계약].'),
 ]),
 ('수신 대상', [
  cd('RECIPIENT_TYPE_CD', '알림 수신 대상 유형 코드', 'Notification Recipient Type Code',
     desc='회원, 비회원 주문자, 선물 받는 사람, 관리자 (NT-13 A), 비회원 문의자 (고객센터 CL-221 A). 유형에 맞는 FK 하나만 채운다 (CHECK, 선행 6).'),
  fk('MEMBER_ID', '회원 ID', 'Member Identifier', 'MBR_MEMBER', 'Y', extra='CK (테이블 수준)',
     desc='회원 대상 행. 탈퇴 확정 뒤에도 법정 통지 증빙으로 남기고 보관 기한에 지운다 (NT-24 A).'),
  fk('ORDER_ID', '주문 ID', 'Order Identifier', 'ORD_ORDER', 'Y', extra='CK (테이블 수준)',
     desc='비회원 주문자·선물 받는 사람 대상 행. 연락처는 주문 사본 암호문에서 읽어 보낸다 (NT-13 A). 주문은 10년 뒤 지우고 발송 행은 최대 5년이라 삭제 순서가 막히지 않는다 (NT-23 A).'),
  fk('ADMIN_USER_ID', '관리자 ID', 'Administrator User Identifier', 'SYS_ADMIN_USER', 'Y', extra='CK (테이블 수준)',
     desc='관리자 대상 행 (배치 감시, 결제 감시, 최종 실패 알림, 관리자 로그인 인증번호, NT-17 A). FK 제약은 관리자 테이블을 만든 뒤 별도 Flyway 파일 (구현결정 IM-8 A).'),
  ('RECIPIENT_HASH', '알림 수신처 해시', 'Notification Recipient Hash', 'BINARY(32)', 'Y', '', 'CK (테이블 수준)',
   '보낸 휴대폰·이메일·앱 푸시 토큰을 정규화한 HMAC-SHA256 (선행 5, 13-4). 같은 번호로 보낸 건수·간격을 센다. 수신처가 없어 발송 안 함이면 NULL. 탈퇴 확정 때 NULL로 바꾼다 (NT-24 A).'),
  ('RECIPIENT_HASH_KEY_VER', '알림 수신처 해시 키 버전', 'Notification Recipient Hash Key Version', 'INT', 'Y', '', 'CK (테이블 수준)',
   'HMAC 키 버전 (회원 C-25와 같은 방식). 수신처 해시와 함께 NULL / NOT NULL (CHECK).'),
  ('DEVICE_SESSION_ID', '회원 기기·세션 ID', 'Member Device Session Row Identifier', ID, 'Y', '', '값 참조 (FK 없음)',
   '앱 푸시를 보낸 기기 행 (NT-16 A, 회원 `MBR_DEVICE_SESSION`). 기기마다 1행이다. 기기 행은 로그아웃·탈퇴 때 지우므로 값으로만 둔다. 토큰 만료 실패면 그 기기 행의 토큰을 정리한다(회원 넘김). 앱 푸시가 아니면 NULL (CHECK).'),
 ]),
 ('광고성·동의 판단', [
  yn('ADVERTISING_YN', '광고성 알림 여부', 'Advertising Notification Yes or No', 'N',
     '요청 때 알림 종류 공통코드 ATTR1에서 복사한 사본 (NT-12 A). 알림 종류 성질이 나중에 바뀌어도 이 발송이 광고였는지 행으로 남는다.'),
  ('CONSENT_JUDGED_AT', '수신 동의 판단 일시', 'Consent Judged At', TS, 'Y', '', 'CK (테이블 수준)',
   '발송 배치가 업체 호출 직전에 광고 수신 동의·야간 동의·주제 설정을 다시 읽어 판단한 시각 (NT-14 A). 광고성이거나 수신 설정 주제가 있는 종류만 채운다. 정보성은 판단하지 않는다.'),
  ('ADVERTISING_CONSENT_ID', '광고 수신 동의 ID', 'Judged Advertising Consent Identifier', ID, 'Y', '', '값 참조 (FK 없음), CK (테이블 수준)',
   '그 채널의 광고 수신 동의 현재 행 (`MBR_CONSENT`, 회원 C-198 A). 동의 행이 지워져도 발송 행이 막히지 않게 값으로 둔다 (NT-14 A). 광고성이 아니면 NULL (CHECK).'),
  ('NIGHT_ADVERTISING_CONSENT_ID', '야간 광고 수신 동의 ID', 'Judged Night Advertising Consent Identifier', ID, 'Y', '', '값 참조 (FK 없음), CK (테이블 수준)',
   '21시~8시에 광고를 보낼 때 읽은 야간 광고 수신 동의 행 (회원 17-3, 정보통신망법 50조 3항). 이메일은 예외라 NULL. 광고성이 아니면 NULL (CHECK).'),
 ]),
 ('보낸 내용', [
  ('TEMPLATE_VARIABLE_JSON', '템플릿 치환 변수', 'Template Variable JSON', 'JSON', 'Y', '', '',
   '템플릿 본문의 `#{변수}`에 넣은 값 (NT-11 A). 이름·주소·인증번호 같은 개인정보는 넣지 않고 업무 ID로 대신한다(다시 만들 때 업무 행에서 읽음, 애플리케이션 검사). '
   '예: `{"주문번호":"20261205-482913","상품명":"울 블렌드 코트","n":1,"결제금액":289000}`.'),
  ('CONTENT_HASH', '완성 본문 해시', 'Rendered Content Hash', 'BINARY(32)', 'Y', '', 'CK (테이블 수준)',
   '업체에 보낸 완성 본문의 SHA-256 (NT-11 A). 다시 만든 본문이 실제 보낸 본문과 같은지 대조한다. 업체를 호출한 행(요청 일시 있음)은 필수 (CHECK).'),
 ]),
 ('대체 발송', [
  ('FALLBACK_OF_NOTIFICATION_SEND_ID', '원본 발송 ID', 'Fallback of Notification Send Identifier', ID, 'Y', '', 'FK → `SYS_NOTIFICATION_SEND` (자기 참조), CK (테이블 수준)',
   '이 행이 대신 보내는 원래 시도 (NT-6 A). 시도 순번 1이면 NULL, 2 이상이면 필수 (CHECK). 원래 행이 같은 발송 키이고 시도 순번이 하나 작은지, 자기 자신이 아닌지는 애플리케이션 검사 + 매일 검증(자기 `AUTO_INCREMENT` 컬럼은 CHECK에 못 씀).'),
  yn('VENDOR_AUTO_FALLBACK_YN', '업체 자동 대체 여부', 'Vendor Automatic Fallback Yes or No', 'N',
     'Y면 업체가 알림톡 실패를 확인하고 스스로 문자로 보낸 결과를 받아 우리가 만든 행 (NT-6 A). 업체 자동 대체를 켤지는 [확인 필요: 알림 업체 계약].'),
 ]),
 ('업체 결과', [
  fk('EXTERNAL_VENDOR_ID', '알림 발송 업체 ID', 'Notification Vendor Identifier', 'SYS_EXTERNAL_VENDOR', 'Y', extra='UK2, CK (테이블 수준)',
     desc='발송을 맡은 업체 (`SYS_EXTERNAL_VENDOR` 유형 `NOTIFICATION`, NT-7 A, NT-25 A). 업체를 호출한 행은 필수 (CHECK). FK 제약은 SYS 테이블을 만든 뒤 별도 Flyway 파일 (구현결정 IM-8 A).'),
  ('VENDOR_REQUEST_NO', '업체 발송 요청 번호', 'Vendor Request Number', 'VARCHAR(100)', 'Y', '', 'UK2',
   '업체가 접수 때 돌려준 번호. (업체, 요청 번호) UK (NT-8 A). 결과 콜백·조회를 이 번호로 찾는다 (NT-18 A). 업체에는 우리 발송 ID를 요청 키로 넘겨 재전송 중복을 막는다 (NT-22 A). 예: `MSG20261205100006A1`.'),
  ('VENDOR_RESULT_CODE_RAW_VAL', '업체 원래 결과 코드', 'Vendor Result Code', 'VARCHAR(50)', 'Y', '', '',
   '업체가 준 결과 코드 원문 (NT-8 A). 예: `3015`(카카오톡 미사용 사용자).'),
  ('VENDOR_RESULT_MESSAGE_CN', '업체 결과 메시지', 'Vendor Result Message Content', 'VARCHAR(500)', 'Y', '', '',
   '업체가 준 결과 메시지 원문. 콜백 원문은 앱 로그에만 둔다 (NT-18 A).'),
 ]),
 ('발송 처리', [
  ('SEND_PRIORITY_SN', '발송 우선순위', 'Notification Send Priority Number', 'INT', 'N', '5', 'CK (1~9)',
   '알림 종류 ATTR4의 사본 (NT-22 A). 1이 가장 먼저(인증번호), 법정 통지 2. 발송 배치가 우선순위·예정 일시 순으로 잡는다.'),
  ('LOCK_EXPIRES_AT', '발송 잠금 만료 일시', 'Send Lock Expires At', TS, 'Y', '', 'CK (테이블 수준)',
   '발송 배치가 `SELECT … FOR UPDATE SKIP LOCKED`로 잡아 발송 중으로 바꿀 때 지금 + 정책값 시간 (NT-22 A). 발송 중으로 멈춘 행은 이 시각 뒤 다시 잡는다(업체 요청 키로 중복 방지). 발송 중이면 필수, 아니면 NULL (CHECK).'),
  ('LOCK_OWNER_INSTANCE_NM', '발송 잠금 보유 인스턴스명', 'Send Lock Owner Instance Name', 'VARCHAR(100)', 'Y', '', 'CK (테이블 수준)',
   '행을 잡은 애플리케이션 서버 인스턴스. 잠금 만료 일시와 함께 NULL / NOT NULL (CHECK). 예: `app-batch-1`.'),
  ('RETRY_CNT', '같은 채널 재시도 횟수', 'Same Channel Retry Count', 'INT', 'N', '0', 'CK (0~10)',
   '일시 오류·업체 오류로 같은 채널에 다시 보낸 횟수 (NT-22 A). 정책값 횟수를 넘으면 실패로 끝내고 대체 순서로 넘어간다 (NT-20 A).'),
 ]),
 ('업무 반영', [
  cd('BUSINESS_REF_TYPE_CD', '업무 참조 유형 코드', 'Business Reference Type Code', 'Y', n=50, ck='CK (값 목록), CK (테이블 수준)',
     desc='이 알림을 만든 업무 행의 테이블 (NT-19 A, NT-25 A). 값은 테이블 물리명. 업무 참조 ID와 함께 NULL / NOT NULL (CHECK).'),
  ('BUSINESS_REF_ID', '업무 참조 ID', 'Business Reference Identifier', ID, 'Y', '', '값 참조 (FK 없음), CK (테이블 수준)',
   '업무 행 ID (FK 없음, NT-25 A). 결과 반영이 이 행을 찾는다. 예: `DLV_SHIPMENT` 5531.'),
  yn('BUSINESS_APPLY_REQUIRED_YN', '업무 반영 필요 여부', 'Business Apply Required Yes or No', 'N',
     '결과를 업무 행에 돌려줘야 하는 종류면 Y (NT-19 A, 정책명세 부록의 반영 대상). Y면 업무 참조 필수 (CHECK).'),
  ('BUSINESS_APPLIED_AT', '업무 반영 완료 일시', 'Business Applied At', TS, 'Y', '', 'CK (테이블 수준)',
   '결과 확정 트랜잭션에서 업무 행(주문 서면 교부 일시·수단 등)을 함께 UPDATE한 시각 (NT-19 A). 반영 필요가 N이면 NULL (CHECK). '
   '반영이 실패한 행(결과 확정 + 반영 필요 Y + 이 값 NULL)은 다시 처리 작업 `SYS_NOTIFICATION_APPLY_RETRY`가 반영한다.'),
 ]),
 ('보관', [
  ('RETAIN_UNTIL_AT', '보관 기한 일시', 'Retain Until At', TS, 'Y', '', 'CK (테이블 수준)',
   '결과 확정 때 결과 확정 일시 + 알림 종류 ATTR5 보관 개월(비면 정책값 `DEFAULT_SEND_RETENTION_PERIOD` 12개월)로 채운다 (NT-23 A). 결과 확정 전에는 NULL, 결과가 확정되면 NOT NULL (CHECK). '
   '예외: 선물 알림 `ORD_GIFT_NOTICE`는 결과가 확정돼도 NULL로 두고, 주문 쪽 선물 받는 사람 정보 파기 트랜잭션이 그 주문 선물 알림 행의 보관 기한을 지금으로 고친다 (개인정보 보호법 시행령 15조의2 4항, NT-33 A, 주문 넘김). 일 정리 작업이 이 시각이 지난 행을 지운다.'),
 ]),
 ],
 idx=['UK `UK_SYS_NOTIFICATION_SEND_SEND_KEY_VAL_SEND_ATTEMPT_SN` (`SEND_KEY_VAL`, `SEND_ATTEMPT_SN`) (중복 발송 방지, NT-4 A)',
      'UK `UK_SYS_NOTIFICATION_SEND_EXTERNAL_VENDOR_ID_VENDOR_REQUEST_NO` (`EXTERNAL_VENDOR_ID`, `VENDOR_REQUEST_NO`) (업체 요청 번호, 결과 수신, NT-8 A·NT-18 A)',
      'FK `FK_SYS_NOTIFICATION_SEND_NOTIFICATION_TEMPLATE_ID` (`NOTIFICATION_TEMPLATE_ID`, `NOTIFICATION_TYPE_CD`, `NOTIFICATION_CHANNEL_CD`) → `SYS_NOTIFICATION_TEMPLATE` (`NOTIFICATION_TEMPLATE_ID`, `NOTIFICATION_TYPE_CD`, `NOTIFICATION_CHANNEL_CD`) (복합 FK, 같은 종류·채널의 템플릿만, NT-10 A)',
      'IX `IX_SYS_NOTIFICATION_SEND_NOTIFICATION_TEMPLATE_ID` (`NOTIFICATION_TEMPLATE_ID`, `NOTIFICATION_TYPE_CD`, `NOTIFICATION_CHANNEL_CD`) (FK)',
      'IX `IX_SYS_NOTIFICATION_SEND_STATUS_PRIORITY_SCHEDULED_SEND_AT` (`NOTIFICATION_SEND_STATUS_CD`, `SEND_PRIORITY_SN`, `SCHEDULED_SEND_AT`) (발송 배치가 잡을 대기 행, NT-21 A·NT-22 A)',
      'IX `IX_SYS_NOTIFICATION_SEND_STATUS_LOCK_EXPIRES_AT` (`NOTIFICATION_SEND_STATUS_CD`, `LOCK_EXPIRES_AT`) (멈춘 발송 중 행, NT-22 A)',
      'IX `IX_SYS_NOTIFICATION_SEND_STATUS_VENDOR_ACCEPTED_AT` (`NOTIFICATION_SEND_STATUS_CD`, `VENDOR_ACCEPTED_AT`) (결과가 오지 않은 접수 행 조회, NT-18 A)',
      'IX `IX_SYS_NOTIFICATION_SEND_APPLY_PENDING` (`BUSINESS_APPLY_REQUIRED_YN`, `BUSINESS_APPLIED_AT`, `RESULT_CONFIRMED_AT`) (업무 반영 다시 처리, NT-19 A)',
      'IX `IX_SYS_NOTIFICATION_SEND_BUSINESS_REF` (`BUSINESS_REF_TYPE_CD`, `BUSINESS_REF_ID`) (업무 행의 발송 조회, NT-25 A)',
      'IX `IX_SYS_NOTIFICATION_SEND_MEMBER_ID_TYPE_CREATED_AT` (`MEMBER_ID`, `NOTIFICATION_TYPE_CD`, `CREATED_AT`) (FK, 회원별 알림 종류 마지막 발송, 주문 OC-29 B)',
      'IX `IX_SYS_NOTIFICATION_SEND_ORDER_ID` (`ORDER_ID`, FK)',
      'IX `IX_SYS_NOTIFICATION_SEND_ADMIN_USER_ID` (`ADMIN_USER_ID`, FK)',
      'IX `IX_SYS_NOTIFICATION_SEND_FALLBACK_OF_NOTIFICATION_SEND_ID` (`FALLBACK_OF_NOTIFICATION_SEND_ID`, FK)',
      'IX `IX_SYS_NOTIFICATION_SEND_RECIPIENT_HASH_CREATED_AT` (`RECIPIENT_HASH`, `CREATED_AT`) (수신처별 발송 수·간격)',
      'IX `IX_SYS_NOTIFICATION_SEND_RETAIN_UNTIL_AT` (`RETAIN_UNTIL_AT`) (보관 기한 정리, NT-23 A)'],
 check=['`NOTIFICATION_SEND_STATUS_CD IN (\'PENDING\', \'SENDING\')`이면 `RESULT_CONFIRMED_AT IS NULL`, `IN ' + _FIN + '`이면 `RESULT_CONFIRMED_AT IS NOT NULL`, '
        '`\'ACCEPTED\'`이면 채널이 이메일·앱 푸시일 때만 `RESULT_CONFIRMED_AT IS NOT NULL` (도달 결과가 오는 채널은 NULL, NT-5 A)',
        '`NOTIFICATION_SEND_STATUS_CD = \'DELIVERED\'`이면 `NOTIFICATION_CHANNEL_CD IN (\'ALIMTALK\', \'SMS\', \'LMS\')` (NT-5 A)',
        '`NOTIFICATION_SEND_STATUS_CD = \'SUPPRESSED\'`이면 `SUPPRESS_REASON_CD IS NOT NULL`, 아니면 `SUPPRESS_REASON_CD IS NULL` (NT-15 A)',
        '`NOTIFICATION_SEND_STATUS_CD = \'FAILED\'`이면 `FAILURE_REASON_CD IS NOT NULL` (NT-8 A)',
        '`NOTIFICATION_SEND_STATUS_CD IN (\'ACCEPTED\', \'DELIVERED\')`이면 `VENDOR_ACCEPTED_AT IS NOT NULL` (NT-5 A)',
        '`VENDOR_ACCEPTED_AT IS NOT NULL`이면 `EXTERNAL_VENDOR_ID IS NOT NULL AND CONTENT_HASH IS NOT NULL` (NT-7 A, NT-11 A)',
        '`NOTIFICATION_SEND_STATUS_CD = \'SENDING\'`이면 `LOCK_EXPIRES_AT`, `LOCK_OWNER_INSTANCE_NM` NOT NULL, 아니면 둘 다 NULL (NT-22 A)',
        '`RECIPIENT_TYPE_CD = \'MEMBER\'`이면 `MEMBER_ID`만, `IN (\'GUEST_ORDERER\', \'GIFT_RECIPIENT\')`이면 `ORDER_ID`만, `\'ADMIN\'`이면 `ADMIN_USER_ID`만 NOT NULL (나머지 둘은 NULL, NT-13 A, 선행 6. `\'GUEST_INQUIRER\'`이면 셋 모두 NULL이고 업무 참조가 문의나 인증번호 (고객센터 CL-221 A))',
        '`RECIPIENT_HASH`와 `RECIPIENT_HASH_KEY_VER`는 함께 NULL / NOT NULL (NT-13 A)',
        '`NOTIFICATION_CHANNEL_CD <> \'APP_PUSH\'`이면 `DEVICE_SESSION_ID IS NULL` (NT-16 A)',
        '`ADVERTISING_YN = \'N\'`이면 `ADVERTISING_CONSENT_ID IS NULL AND NIGHT_ADVERTISING_CONSENT_ID IS NULL` (NT-14 A)',
        '`SEND_ATTEMPT_SN = 1`이면 `FALLBACK_OF_NOTIFICATION_SEND_ID IS NULL`, 2 이상이면 NOT NULL (NT-6 A)',
        '`BUSINESS_REF_TYPE_CD`와 `BUSINESS_REF_ID`는 함께 NULL / NOT NULL, `BUSINESS_APPLY_REQUIRED_YN = \'Y\'`이면 `BUSINESS_REF_ID IS NOT NULL` (NT-19 A)',
        '`BUSINESS_APPLY_REQUIRED_YN = \'N\'`이면 `BUSINESS_APPLIED_AT IS NULL` (NT-19 A)',
        '`RESULT_CONFIRMED_AT IS NULL`이면 `RETAIN_UNTIL_AT IS NULL`, `RESULT_CONFIRMED_AT IS NOT NULL AND NOTIFICATION_TYPE_CD <> \'ORD_GIFT_NOTICE\'`이면 `RETAIN_UNTIL_AT IS NOT NULL` (NT-23 A, NT-33 A: 선물 알림은 결과 확정 뒤에도 NULL 허용)'])

# =========================================================== 2. 알림 템플릿
table(t='SYS_NOTIFICATION_TEMPLATE', ko='알림 템플릿', en='Notification Template',
 desc='알림 종류 × 채널의 문구 한 버전마다 1행 (NT-9 A, NT-10 A). 문구를 고치면 새 버전 행을 만들고, 카카오 알림톡은 업체 검수 승인 뒤에만 사용 시작한다. '
      '지금 쓰는 행은 (알림 종류, 채널)마다 하나 (함수 UK). 발송 행이 템플릿 행을 FK로 가리켜 "그때 어떤 문구로 보냈나"가 행 ID로 남는다 (전자상거래법 13조 2항, 15조 2항 통지 증빙). '
      '알림 종류 자체(광고성, 대체 순서, 수신 설정 주제, 우선순위, 보관 개월)는 공통코드 그룹 `NOTIFICATION_TYPE` ATTR에 둔다 (NT-9 A). '
      '예: 계약 서면 알림톡 v2 — 12-05 검수 요청, 12-07 승인, 사용 시작 12-07 09:00, 같은 시각 v1 사용 종료.',
 basis='선행 13-3, NT-9 A, NT-10 A, NT-12 A, NT-26 B',
 pk='대리 PK `NOTIFICATION_TEMPLATE_ID` `AUTO_INCREMENT` (NT-26 B). 업무 키는 (알림 종류, 채널, 버전 번호) UK',
 delete='지우지 않는다 (발송 행이 가리킴, NT-10 A). 사용 종료만 한다. 발송 행이 가리키지 않는 작성 중·반려 행만 물리 삭제할 수 있다',
 part='없음 (발송 행의 FK를 받음). 알림 종류 × 채널 × 버전, 1차 약 60행',
 keep='계속 보관 (발송 행이 보관 기한에 지워진 뒤에도 문구 이력으로 남김)',
 cols=[
 ('식별', [
  ('NOTIFICATION_TEMPLATE_ID', '알림 템플릿 ID', 'Notification Template Unique Identifier', ID, 'N', '', 'PK, UK2', ''),
  cd('NOTIFICATION_TYPE_CD', '알림 종류 코드', 'Notification Type Code', n=50, ck='UK1, UK2, CK (값 목록)',
     desc='공통코드 그룹 `NOTIFICATION_TYPE` (NT-9 A). 종류 성질은 ATTR: ATTR1 광고성, ATTR2 대체 채널 순서, ATTR3 수신 설정 주제, ATTR4 우선순위, ATTR5 보관 개월. 목록과 성질은 정책명세 부록.'),
  cd('NOTIFICATION_CHANNEL_CD', '알림 채널 코드', 'Notification Channel Code', ck='UK1, UK2, CK (값 목록)',
     desc='알림톡, SMS, LMS, 이메일, 앱 푸시 (NT-7 A). 같은 알림 종류라도 채널마다 템플릿이 따로다.'),
  ('TEMPLATE_VER', '템플릿 버전', 'Template Version Number', 'INT', 'N', '1', 'UK1, CK (1 이상)',
   '(알림 종류, 채널) 안에서 1부터 차례로 (NT-10 A). 주문 서면 양식 버전(`CONTRACT_DOCUMENT_TEMPLATE_VER`)은 계약 서면 템플릿의 이 값을 복사한다(주문 넘김).'),
 ]),
 ('승인·사용 기간', [
  cd('TEMPLATE_APPROVAL_STATUS_CD', '템플릿 승인 상태 코드', 'Template Approval Status Code', df="'DRAFT'",
     desc='작성 중, 검수 중, 승인, 반려 (NT-10 A). 알림톡은 카카오 검수, 그 밖 채널은 관리자 승인. 승인된 행만 사용 시작할 수 있다 (CHECK). 승인·반려와 카카오 검수 결과 확인은 권한 (`SYS_NOTIFICATION`, `APPROVE`)를 가진, 작성한 관리자가 아닌 사람이 한다 (NT-58 A, 애플리케이션 검사).'),
  ('REVIEW_REQUESTED_AT', '템플릿 심사 요청 일시', 'Template Review Requested At', TS, 'Y', '', '',
   '업체(알림톡)나 승인 관리자에게 검수를 요청한 시각.'),
  ('APPROVED_AT', '템플릿 승인 일시', 'Template Approved At', TS, 'Y', '', 'CK (테이블 수준)',
   '승인 상태면 필수, 작성 중·검수 중·반려면 NULL (CHECK).'),
  ('REJECT_REASON_CN', '템플릿 반려 사유', 'Template Reject Reason Content', 'VARCHAR(500)', 'Y', '', 'CK (테이블 수준)',
   '반려 상태면 필수 (CHECK). 예: 카카오 검수 반려 "광고성 문구 포함".'),
  ('USE_START_AT', '템플릿 사용 시작 일시', 'Template Use Start At', TS, 'Y', '', 'CK (테이블 수준)',
   '이 시각부터 새 발송이 이 행을 쓴다. 승인 상태일 때만 값 (CHECK). 새 버전의 사용 시작과 이전 버전의 사용 종료는 같은 트랜잭션에서 같은 시각으로 쓴다 (NT-10 A).'),
  ('USE_END_AT', '템플릿 사용 종료 일시', 'Template Use End At', TS, 'Y', '', 'CK (테이블 수준)',
   '사용을 끝낸 시각. 사용 시작이 있어야 하고 사용 시작보다 늦다 (CHECK, NULL이면 막음). 사용 시작이 있고 종료가 NULL인 행이 지금 쓰는 행이다 (함수 UK).'),
 ]),
 ('업체 등록', [
  fk('EXTERNAL_VENDOR_ID', '등록 업체 ID', 'Template Registered Vendor Identifier', 'SYS_EXTERNAL_VENDOR', 'Y',
     desc='템플릿을 등록한 알림 업체 (알림톡은 업체 검수 단위). 업체 템플릿 코드와 함께 NULL / NOT NULL (CHECK). FK 제약은 SYS 테이블 뒤 별도 Flyway (IM-8 A).'),
  ('VENDOR_TEMPLATE_CD', '업체 템플릿 코드', 'Vendor Template Code', 'VARCHAR(100)', 'Y', '', 'CK (테이블 수준)',
   '카카오 승인 템플릿 코드 등 업체가 부여한 코드 (NT-10 A). 알림톡 행이 승인 상태면 필수 (CHECK). 예: `ord_contract_v2`.'),
 ]),
 ('문구', [
  ('TITLE_CN', '알림 제목', 'Notification Title Content', 'VARCHAR(100)', 'Y', '', '',
   '이메일 제목, 앱 푸시 제목, LMS 제목. 알림톡·SMS는 NULL.'),
  ('BODY_CN', '알림 본문', 'Notification Body Content', 'TEXT', 'N', '', '',
   '치환 변수를 `#{변수}`로 쓴 본문 원문 (NT-10 A). 광고성 종류는 등록·승인 때 정보통신망법 시행령 별표 6의 채널별 표기(시작 부분 "(광고)"·전송자 정보, 끝 부분 무료 수신거부, 이메일은 제목 시작 "(광고)"와 한글·영문 수신거부 안내)를 애플리케이션이 검사한다 (NT-12 A, NT-37 A, 정보통신망법 50조 4항). 이메일은 HTML.'),
  ('VARIABLE_KEY_JSON', '치환 변수 목록', 'Template Variable Key JSON', 'JSON', 'Y', '', '',
   '본문 변수와 값 출처. 개인정보 변수는 발송 행 변수 JSON에 넣지 않고 업무 행에서 읽는다고 표시한다 (NT-11 A). 예: `[{"key":"수령인명","pii":true,"source":"ORD_ORDER_DETAIL"}]`.'),
  ('BUTTON_JSON', '알림톡 버튼', 'AlimTalk Button JSON', 'JSON', 'Y', '', '',
   '알림톡 버튼 이름·링크 (카카오 검수 대상). 알림톡이 아니면 NULL.'),
 ]),
 ('관리', [
  ('CHANGE_REASON_CN', '템플릿 변경 사유', 'Template Change Reason Content', 'VARCHAR(500)', 'Y', '', '',
   '새 버전을 만든 이유. 예: 청약 철회 기한 문장 추가.'),
  fk('WRITTEN_BY_ADMIN_USER_ID', '템플릿 작성 관리자 ID', 'Template Written By Administrator Identifier', 'SYS_ADMIN_USER', 'Y',
     desc='문구를 작성한 관리자. 시드 행은 NULL. FK 제약은 관리자 테이블 뒤 별도 Flyway (IM-8 A).'),
  fk('APPROVED_BY_ADMIN_USER_ID', '템플릿 승인 관리자 ID', 'Template Approved By Administrator Identifier', 'SYS_ADMIN_USER', 'Y',
     desc='내부 승인한 관리자 (알림톡은 카카오 승인 결과를 확인한 관리자). 작성 관리자와 달라야 한다 (NT-58 A). 시드 행은 NULL.'),
 ]),
 ],
 idx=['UK `UK_SYS_NOTIFICATION_TEMPLATE_TYPE_CHANNEL_VER` (`NOTIFICATION_TYPE_CD`, `NOTIFICATION_CHANNEL_CD`, `TEMPLATE_VER`) (버전, NT-10 A)',
      'UK `UK_SYS_NOTIFICATION_TEMPLATE_ID_TYPE_CHANNEL` (`NOTIFICATION_TEMPLATE_ID`, `NOTIFICATION_TYPE_CD`, `NOTIFICATION_CHANNEL_CD`) (발송 복합 FK 대상, NT-10 A)',
      'UK `UK_SYS_NOTIFICATION_TEMPLATE_CURRENT` ((CASE WHEN `USE_START_AT` IS NOT NULL AND `USE_END_AT` IS NULL THEN `NOTIFICATION_TYPE_CD` END), '
      '(CASE WHEN `USE_START_AT` IS NOT NULL AND `USE_END_AT` IS NULL THEN `NOTIFICATION_CHANNEL_CD` END)) (함수 UK, 지금 쓰는 행은 종류·채널마다 1개, NT-10 A)',
      'IX `IX_SYS_NOTIFICATION_TEMPLATE_EXTERNAL_VENDOR_ID` (`EXTERNAL_VENDOR_ID`, FK)',
      'IX `IX_SYS_NOTIFICATION_TEMPLATE_WRITTEN_BY_ADMIN_USER_ID` (`WRITTEN_BY_ADMIN_USER_ID`, FK)',
      'IX `IX_SYS_NOTIFICATION_TEMPLATE_APPROVED_BY_ADMIN_USER_ID` (`APPROVED_BY_ADMIN_USER_ID`, FK)'],
 check=['`TEMPLATE_APPROVAL_STATUS_CD = \'APPROVED\'`이면 `APPROVED_AT IS NOT NULL`, 아니면 `APPROVED_AT IS NULL` (NT-10 A)',
        '`TEMPLATE_APPROVAL_STATUS_CD = \'REJECTED\'`이면 `REJECT_REASON_CN IS NOT NULL` (NT-10 A)',
        '`USE_START_AT IS NOT NULL`이면 `TEMPLATE_APPROVAL_STATUS_CD = \'APPROVED\'` (NT-10 A)',
        '`USE_END_AT IS NOT NULL`이면 `USE_START_AT IS NOT NULL AND USE_END_AT > USE_START_AT` (NULL이면 막음)',
        '`EXTERNAL_VENDOR_ID`와 `VENDOR_TEMPLATE_CD`는 함께 NULL / NOT NULL, `NOTIFICATION_CHANNEL_CD = \'ALIMTALK\' AND TEMPLATE_APPROVAL_STATUS_CD = \'APPROVED\'`이면 `VENDOR_TEMPLATE_CD IS NOT NULL` (NT-10 A)'])

TABLE_GROUPS = [
 ('알림 발송', ['SYS_NOTIFICATION_SEND']),
 ('알림 템플릿', ['SYS_NOTIFICATION_TEMPLATE']),
]

def vals(*v): return [(a, b, c, d, i) for i, (a, b, c, d) in enumerate(v, 1)]

# 알림 종류 (공통코드 그룹 NOTIFICATION_TYPE, NT-9 A). 정책명세 부록과 테스트 데이터가 읽는다.
# (코드, 한글, 영문, 차수, 광고성(ATTR1), 대체 순서(ATTR2), 수신 설정 주제(ATTR3), 우선순위(ATTR4), 보관 개월(ATTR5: 숫자 = 전자상거래법 법정 기간, 'INT' = 의무 이행 증빙 내부 기준 60(ATTR5에는 60), 'PURGE' = 정보 파기 때(ATTR5 `PURGE`), None = 정책값), 수신 대상, 업무 참조 유형, 업무 반영 대상, 발송 키 형식, 근거)
_AT, _S, _L, _E, _P = 'ALIMTALK', 'SMS', 'LMS', 'EMAIL', 'APP_PUSH'
TYPES = [
 ('ORD_ORDER_RECEIPT', '청약 수신 확인 통지', 'Order Receipt Confirmation', '1차', 'N', (_AT, _L, _E), '', 2, 60, '주문자', 'ORD_ORDER',
  '`ORD_ORDER_DETAIL.ORDER_RECEIPT_NOTIFIED_AT`', '`ORD_ORDER_RECEIPT:{주문 ID}`', '주문 OC-121 B, 전자상거래법 14조 1항, NT-32 A'),
 ('ORD_CONTRACT_DOCUMENT', '계약 서면 교부', 'Contract Document Delivery', '1차', 'N', (_AT, _L, _E), '', 2, 60, '주문자', 'ORD_ORDER',
  '`ORD_ORDER_DETAIL.CONTRACT_DOCUMENT_ISSUED_AT`·`CONTRACT_DOCUMENT_CHANNEL_CD`·`CONTRACT_DOCUMENT_TEMPLATE_VER`', '`ORD_CONTRACT_DOCUMENT:{주문 ID}[:{재발송 차수}]`',
  '주문 3-9 A, OC-117 A~OC-119 A, 전자상거래법 13조 2항, NT-32 A'),
 ('ORD_SUPPLY_DIFFICULTY', '공급 곤란 통지', 'Supply Difficulty Notice', '1차', 'N', (_AT, _L, _E), '', 2, 60, '주문자', 'ORD_ORDER_ITEM',
  '`ORD_ORDER_ITEM_DETAIL.SUPPLY_DIFFICULTY_NOTIFIED_AT`', '`ORD_SUPPLY_DIFFICULTY:{주문 상품 ID}:{통지 차수}`', '주문 8-4 A, OC-324 A, 전자상거래법 15조 2항, NT-32 A'),
 ('DLV_SHIPPED', '출고 안내', 'Shipped Notice', '1차', 'N', (_AT, _L), '', 5, None, '주문자', 'DLV_SHIPMENT', '', '`DLV_SHIPPED:{출고 ID}`', '배송 세부 4-11, DC-25 A'),
 ('DLV_OUT_FOR_DELIVERY', '배송 출발 안내', 'Out for Delivery Notice', '2차', 'N', (_AT, _L), '', 5, None, '주문자', 'DLV_SHIPMENT_WAYBILL', '', '`DLV_OUT_FOR_DELIVERY:{운송장 ID}`', '배송 세부 4-11, NT-61 A (배송 출발 일시는 추적 이벤트가 채우는 2차 칸이라 1차에 보낼 계기가 없음, 배송 DC-231 A)'),
 ('DLV_DELIVERED', '배송 완료 안내', 'Delivered Notice', '1차', 'N', (_AT, _L), '', 5, None, '주문자', 'DLV_SHIPMENT_WAYBILL', '', '`DLV_DELIVERED:{운송장 ID}`', '배송 세부 4-11'),
 ('DLV_DELAYED', '배송 지연 안내', 'Delivery Delay Notice', '1차', 'N', (_AT, _L), '', 4, None, '주문자 (주문 회원)', 'DLV_SHIPMENT_REQUEST', '`DLV_SHIPMENT_REQUEST` `LAST_DELAY_NOTIFIED_AT`', '`DLV_DELAYED:{출고 요청 ID}:{안내 차수}`', '배송 세부 4-11, 배송 DC-232 B, NT-68 (공급 기한 감시 `ORD_SUPPLY_DEADLINE_MONITOR`가 기한 당일인데 창고 출발 전인 출고 요청마다 1번(차수 1), 관리자가 출고 요청 상세에서 다시 보내면 차수 +1. 결과 반영이 출고 요청 `LAST_DELAY_NOTIFIED_AT`을 채움. 키는 출고가 생기기 전이라 출고 요청 ID, 전에는 `{출고 ID}`), NT-70 A (본문 변수는 주문번호·출고 기한, 새 예정일은 약속하지 않음)'),
 ('PAY_ABNORMAL_APPROVAL_CANCELED', '이상 승인 자동 취소 안내', 'Abnormal Approval Auto Cancel Notice', '1차', 'N', (_AT, _L), '', 3, None, '주문자', 'PAY_PAYMENT', '',
  '`PAY_ABNORMAL_APPROVAL_CANCELED:{결제 ID}`', '결제 3-8 A'),
 ('PAY_REFUND_ACCOUNT_REQUEST', '환불 계좌 요청', 'Refund Account Request', '2차', 'N', (_AT, _L, _E), '', 3, None, '주문자', 'PAY_REFUND_REQUEST', '',
  '`PAY_REFUND_ACCOUNT_REQUEST:{환불 요청 ID}:{요청 차수}`', '결제 4-4 A, NT-55 A, NT-67 (2026-12-19 결제 PYC-220 재확인 A·PYC-221 재확인 A로 가상계좌·계좌이체·휴대폰 결제와 PG 밖 계좌 환불이 1차가 되어 1차로 했다가, 같은 날 결제 PYC-228 A로 다시 2차, NT-71)'),
 ('PAY_MONITOR_ALERT', '결제 감시 관리자 알림', 'Payment Monitor Alert', '1차', 'N', (_E, _S), '', 3, None, '관리자', '', '',
  '밀림 감시 `PAY_MONITOR_ALERT:{감시 항목}:{5분 구간 시작 YYYYMMDDHHMI}:{관리자 ID}`, 기타 실패 비율은 하루 한 번 `PAY_MONITOR_ALERT:OTHER_FAILURE_RATE:{YYYYMMDD}:{관리자 ID}`', '결제 7-6 B, NT-17 A, 결제 PYC-217 A (보내는 작업 `PAY_MONITOR`, 배치 BT-55 A, 기타 실패 비율 키는 구현 IM-333 A)'),
 ('SYS_BATCH_MONITOR_ALERT', '배치 감시 알림', 'Batch Monitor Alert', '1차', 'N', (_E, _S), '', 3, None, '관리자', 'SYS_BATCH_JOB', '',
  '`SYS_BATCH_MONITOR_ALERT:{작업 ID}:{사유}:{알림 일시 YYYYMMDDHHMI}:{관리자 ID}`', '배치 BT-16 A, NT-17 A'),
 ('SYS_NOTIFICATION_FINAL_FAILURE_ALERT', '법정 통지 최종 실패 관리자 알림', 'Legal Notice Final Failure Alert', '1차', 'N', (_E, _S), '', 3, None, '관리자', 'SYS_NOTIFICATION_SEND', '',
  '`SYS_NOTIFICATION_FINAL_FAILURE_ALERT:{마지막 발송 ID}:{관리자 ID}[:DEADLINE]` (기한 임박 알림은 `:DEADLINE`, NT-36 A). 통지 요청이 없는 동의 행은 `…:NOT_REQUESTED:{기준 일자 YYYYMMDD}:{관리자 ID}` (배치 BT-69 A)', 'NT-20 A, 주문 OC-118 A, NT-36 A, 배치 BT-69 A'),
 ('SYS_VERIFICATION_CODE', '인증번호 문자', 'Verification Code Message', '1차', 'N', (_S, _E), '', 1, None, '회원·주문자·관리자', 'SYS_VERIFICATION_CODE', '',
  '`SYS_VERIFICATION_CODE:{인증번호 ID}`', 'SYS SY-16 A, SY-47 A(대기열 없이 요청이 바로 호출), SY-49 A(이메일 채널), 관리자 AD-16, NT-17 A'),
 ('MBR_AD_CONSENT_RESULT', '광고 수신 동의·철회 처리 결과 통지', 'Advertising Consent Result Notice', '1차', 'N', (_AT, _L, _E), '', 4, 'INT', '회원', 'MBR_CONSENT',
  '`MBR_CONSENT.RESULT_NOTICE_SENT_AT`', '`MBR_AD_CONSENT_RESULT:{대표 동의 행 ID}`', '회원 C-116, C-267 A, C-301 A, 정보통신망법 50조 7항, 시행령 62조의2(14일), NT-34 A, NT-36 A, NT-62 A(한 번에 바뀐 동의 행 모두에 반영), NT-63 A(변수 처리일자·처리내용)'),
 ('MBR_DORMANT_NOTICE', '휴면 전환 사전 안내', 'Dormant Advance Notice', '2차', 'N', (_E, _L), '', 4, None, '회원', 'MBR_MEMBER',
  '`MBR_MEMBER.DORMANT_NOTICE_PROCESSED_AT`', '`MBR_DORMANT_NOTICE:{회원 ID}:{안내 기준 일자 YYYYMMDD}`', '회원 27-4, C-144, NT-34 A(법정 의무 아님, 기본 보관)'),
 ('MBR_RESTOCK', '재입고 알림', 'Restock Notice', '2차', 'N', (_P, _AT), 'RESTOCK_NOTIFICATION_YN', 6, None, '회원', 'MBR_PRODUCT_NOTIFICATION_REQUEST',
  '`MBR_PRODUCT_NOTIFICATION_REQUEST.NOTIFICATION_SENT_AT`', '`MBR_RESTOCK:{신청 ID}:{신청 일시 YYYYMMDDHHMISS}`', '회원 18-2, R-1 B'),
 ('MBR_LAUNCH', '발매 알림', 'Launch Notice', '2차', 'N', (_P, _AT), 'LAUNCH_NOTIFICATION_YN', 6, None, '회원', 'MBR_PRODUCT_NOTIFICATION_REQUEST',
  '`MBR_PRODUCT_NOTIFICATION_REQUEST.NOTIFICATION_SENT_AT`', '`MBR_LAUNCH:{신청 ID}:{신청 일시 YYYYMMDDHHMISS}`', '회원 C-249 A, C-250 A'),
 ('MBR_WISH_PRICE_DROP', '위시 가격 인하 알림', 'Wishlist Price Drop Notice', '2차', 'Y', (_E,), 'PRICE_DROP_NOTIFICATION_YN', 7, None, '회원', 'MBR_WISHLIST_ITEM',
  '`MBR_WISHLIST_ITEM.PRICE_DROP_NOTIFIED_AT`·`PRICE_DROP_NOTIFIED_PRICE_AMT`', '`MBR_WISH_PRICE_DROP:{찜 행 ID}:{판매가}`', '회원 18-2, C-214 A, C-406 조건부 A(앱이 없어 이메일)'),
 ('ORD_CART_REMINDER', '장바구니 리마인드', 'Cart Reminder', '2차', 'Y', (_P,), '', 8, None, '회원', 'MBR_MEMBER', '',
  '`ORD_CART_REMINDER:{회원 ID}:{마지막 담기·변경 일시 YYYYMMDDHHMISS}`', '주문 OC-29 B'),
 ('ORD_CART_PRICE_DROP', '장바구니 가격 인하 알림', 'Cart Price Drop Notice', '2차', 'Y', (_P,), '', 7, None, '회원', 'ORD_CART',
  '`ORD_CART.PRICE_DROP_NOTIFIED_AT`·`PRICE_DROP_NOTIFIED_PRICE_AMT`', '`ORD_CART_PRICE_DROP:{장바구니 ID}:{판매가}`', '주문 OC-32 B'),
 ('ORD_GIFT_NOTICE', '선물 알림', 'Gift Notice', '2차', 'N', (_AT, _L), '', 3, 'PURGE', '선물 받는 사람', 'ORD_ORDER',
  '`ORD_GUEST_ORDER_DETAIL`·선물 정보의 `GIFT_RECIPIENT_SOURCE_NOTIFIED_AT`', '`ORD_GIFT_NOTICE:{주문 ID}:{발송 차수}`', '주문 OC-109 A, OC-112 A, 개인정보 보호법 20조 2항, 시행령 15조의2 4항, NT-33 A'),
 # 2026-12-06 법률 검토로 더함 (NT-29 A~NT-31 A). CODE_ID가 밀리지 않게 끝에 두고 ntf/cmm.py LATE_VALS로 번호를 받는다.
 ('MBR_AD_CONSENT_RECONFIRM', '광고 수신동의 2년 확인 안내', 'Advertising Consent Biennial Reconfirmation', '2차', 'N', (_E, _AT, _L), '', 4, 'INT', '회원', 'MBR_CONSENT',
  '`MBR_CONSENT.LAST_NOTICE_SENT_AT`', '`MBR_AD_CONSENT_RECONFIRM:{회원 ID}:{기한 일자 YYYYMMDD}`', '회원 2년 재확인, 정보통신망법 50조 8항, 시행령 62조의3, NT-29 A'),
 ('MBR_PRIVACY_USAGE_NOTICE', '개인정보 이용·제공 내역 통지', 'Personal Information Usage Notice', '2차', 'N', (_E, _AT), '', 6, 'INT', '회원', 'MBR_CONSENT',
  '`MBR_CONSENT.LAST_NOTICE_SENT_AT` (통지 항목 `PRIVACY_USAGE_NOTICE` 행)', '`MBR_PRIVACY_USAGE_NOTICE:{회원 ID}:{통지 연도 YYYY}`', '개인정보 보호법 20조의2, 시행령 15조의3, NT-30 A'),
 ('SYS_PII_BREACH_NOTICE', '개인정보 유출 통지', 'Personal Information Breach Notice', '1차', 'N', (_AT, _L, _E), '', 2, 'INT', '회원·비회원 주문자', '', '',
  '`SYS_PII_BREACH_NOTICE:{사고 번호}:{회원 ID 또는 주문 ID}`', '개인정보 보호법 34조, 시행령 39조(72시간), NT-31 A'),
 # 2026-12-06 클레임 넘김으로 더함 (NT-38 A~NT-40 A, 모두 2차). CODE_ID가 밀리지 않게 끝에 두고 ntf/cmm.py LATE_VALS2(103141~)로 번호를 받는다.
 ('CLM_RECEIVED', '클레임 접수 안내', 'Claim Received Notice', '2차', 'N', (_AT, _L), '', 4, None, '신청자 (회원·비회원 주문자·선물 받는 사람)', 'CLM_CLAIM', '',
  '`CLM_RECEIVED:{클레임 ID}`', '클레임 CL-11 A, NT-38 A, NT-39 A'),
 ('CLM_APPROVED', '클레임 승인 안내', 'Claim Approved Notice', '2차', 'N', (_AT, _L), '', 4, None, '신청자 (회원·비회원 주문자·선물 받는 사람)', 'CLM_CLAIM', '',
  '`CLM_APPROVED:{클레임 ID}`', '클레임 CL-11 A·CL-25 A, NT-38 A, NT-39 A'),
 ('CLM_REJECTED', '클레임 거절 안내', 'Claim Rejected Notice', '2차', 'N', (_AT, _L), '', 4, None, '신청자 (회원·비회원 주문자·선물 받는 사람)', 'CLM_CLAIM', '',
  '`CLM_REJECTED:{클레임 ID}`', '클레임 CL-9 A, NT-38 A, NT-39 A'),
 ('CLM_WITHDRAWN', '클레임 철회 안내 (자동 철회·관리자 처리, 고객 철회 제외)', 'Claim Withdrawn Notice', '2차', 'N', (_AT, _L), '', 4, None, '신청자 (회원·비회원 주문자·선물 받는 사람)', 'CLM_CLAIM', '',
  '`CLM_WITHDRAWN:{클레임 ID}`', '클레임 CL-9 A, 배치 BT-38 A, NT-38 A, NT-39 A'),
 ('CLM_COMPLETED', '클레임 완료 안내', 'Claim Completed Notice', '2차', 'N', (_AT, _L), '', 4, None, '신청자 (회원·비회원 주문자·선물 받는 사람)', 'CLM_CLAIM', '',
  '`CLM_COMPLETED:{클레임 ID}`', '클레임 CL-11 A, NT-38 A, NT-39 A'),
 ('CLM_REPAIR_COMPLETED', '수선 완료 알림', 'Repair Completed Notice', '2차', 'N', (_AT, _L), '', 4, None, '신청자 (회원·비회원 주문자·선물 받는 사람)', 'CLM_CLAIM', '',
  '`CLM_REPAIR_COMPLETED:{클레임 ID}`', '클레임 CL-30 A, NT-38 A, NT-39 A'),
 ('CLM_DEADLINE_ALERT', '클레임 기한 감시 관리자 알림', 'Claim Deadline Alert', '2차', 'N', (_E,), '', 3, None, '관리자 (담당 관리자, 없으면 클레임 권한 관리자)', '', '',
  '`CLM_DEADLINE_ALERT:{기준 일자 YYYYMMDD}:{관리자 ID}`', '클레임 CL-11 A·CL-23 A, 배치 BT-39 A, NT-17 A, NT-40 A'),
 # 2026-12-06 프로모션 넘김으로 더함 (NT-41 A, NT-42 A, 모두 2차). 끝에 두고 ntf/cmm.py가 클레임 늦은 값 뒤(103149~)에서 번호를 준다.
 ('PRM_COUPON_ISSUED', '쿠폰 발급 안내 (하루 발급분 1건)', 'Coupon Issued Notice', '2차', 'Y', (_P,), '', 7, None, '회원', 'PRM_MEMBER_COUPON', '',
  '`PRM_COUPON_ISSUED:{회원 ID}:{발급 일자 YYYYMMDD}`', '프로모션 PM-45 A, NT-41 A (업무 참조 = 그날 발급분 중 첫 회원 쿠폰)'),
 ('PRM_COUPON_EXPIRING', '쿠폰 만료 예정 안내 (3일 전, 그날 만료 예정분 1건)', 'Coupon Expiring Notice', '2차', 'N', (_AT, _L), '', 5, None, '회원', 'PRM_MEMBER_COUPON', '',
  '`PRM_COUPON_EXPIRING:{회원 ID}:{기준 일자 YYYYMMDD}`', '프로모션 PM-45 A, NT-41 A (정보성 여부 [확인 필요: 법무], 며칠 전은 템플릿 문구 3일)'),
 ('PRM_BUDGET_EXCEEDED', '할인 정책 예산 초과 사용 중지 관리자 알림', 'Promotion Budget Exceeded Alert', '2차', 'N', (_E,), '', 3, None, '관리자 (정책 작성 관리자, 없으면 프로모션 권한 관리자)', '', '',
  '`PRM_BUDGET_EXCEEDED:{할인 정책 ID}`', '프로모션 PM-36 B, 배치 BT-42 A, NT-17 A, NT-42 A (정책당 1번)'),
 # 2026-12-10 운영 기반 넘김 받기로 더함 (NT-44 A~NT-47 A, 결정 때 2차, 차수 계획으로 3차). 끝에 두고 ntf/cmm.py가 늦은 블록 3(103701~103720, NT-48 A)에서 번호를 준다.
 ('PRM_CONTENT_USAGE_EXPIRING', '콘텐츠 사용 허용 종료 사전 알림', 'Content Usage Expiring Alert', '2차', 'N', (_E,), '', 3, None, '관리자 (콘텐츠 담당, 없으면 전시 권한 관리자)', 'PRM_DISPLAY_CONTENT', '',
  '`PRM_CONTENT_USAGE_EXPIRING:{콘텐츠 ID}`', '전시 PM-72 A, 배치 BT-46 A, NT-17 A, NT-44 A (정책값 `USAGE_EXPIRY_NOTICE_DAYS` 7일 전)'),
 ('PRM_CONTENT_USAGE_ENDED', '콘텐츠 사용 허용 종료 알림', 'Content Usage Ended Alert', '2차', 'N', (_E,), '', 3, None, '관리자 (콘텐츠 담당, 없으면 전시 권한 관리자)', 'PRM_DISPLAY_CONTENT', '',
  '`PRM_CONTENT_USAGE_ENDED:{콘텐츠 ID}`', '전시 PM-72 A, 배치 BT-46 A, NT-17 A, NT-44 A'),
 ('PRM_DISPLAY_MAPPING_FAILED', '전시 편입 아웃박스 실패 알림 (하루 1건)', 'Display Mapping Outbox Failed Alert', '2차', 'N', (_E,), '', 3, None, '관리자 (전시 권한 관리자)', '', '',
  '`PRM_DISPLAY_MAPPING_FAILED:{기준 일자 YYYYMMDD}:{관리자 ID}`', '전시 PM-94 A, 배치 BT-46 A, NT-17 A, NT-44 A'),
 ('PRM_REVIEW_WRITE_REQUEST', '리뷰 작성 요청 (배송 완료 뒤, 적립·혜택 문구 없음)', 'Review Write Request', '2차', 'N', (_P,), 'REVIEW_REQUEST_NOTIFICATION_YN', 6, None, '회원', 'ORD_ORDER_ITEM', '',
  '`PRM_REVIEW_WRITE_REQUEST:{주문 상품 ID}`', '리뷰 PM-101 A, 회원 결정 18, NT-45 A (정보성, 적립·혜택 문구는 템플릿 검사로 막음, 광고성 여부 [확인 필요: 법무])'),
 ('PRM_REVIEW_REPLIED', '리뷰 판매자 답글 안내', 'Review Seller Reply Notice', '2차', 'N', (_P,), '', 6, None, '리뷰 작성 회원', 'PRM_REVIEW', '',
  '`PRM_REVIEW_REPLIED:{리뷰 ID}:{답글 시각 YYYYMMDDHHMMSS}`', '리뷰 PM-129 A, NT-45 A'),
 ('PRM_REVIEW_OBJECTION_RESULT', '리뷰 이의제기 결과 안내', 'Review Objection Result Notice', '2차', 'N', (_AT, _L), '', 4, None, '리뷰 작성 회원', 'PRM_REVIEW', '',
  '`PRM_REVIEW_OBJECTION_RESULT:{리뷰 ID}:{처리 시각 YYYYMMDDHHMMSS}`', '리뷰 PM-126 A, NT-45 A'),
 ('PRM_REVIEW_TEMP_MEASURE_EXPIRING', '리뷰 권리침해 임시조치 만료 사전 알림', 'Review Temporary Measure Expiring Alert', '2차', 'N', (_E,), '', 3, None, '관리자 (리뷰 권한 관리자)', 'PRM_REVIEW', '',
  '`PRM_REVIEW_TEMP_MEASURE_EXPIRING:{리뷰 ID}`', '리뷰 PM-144 A, 배치 BT-46 A, NT-17 A, NT-45 A'),
 ('PRM_REVIEW_RIGHTS_ACTION', '리뷰 권리침해 조치 통지 (작성자)', 'Review Rights Infringement Action Notice', '2차', 'N', (_AT, _L), '', 4, None, '리뷰 작성 회원', 'PRM_REVIEW', '',
  '`PRM_REVIEW_RIGHTS_ACTION:{리뷰 ID}:{조치 시각 YYYYMMDDHHMMSS}`', '리뷰 PM-143 A·PM-144 A, 정보통신망법 44조의2 2항, NT-46 A'),
 ('CLM_RIGHTS_ACTION_NOTICE', '권리침해 조치 통지 (신청인)', 'Rights Infringement Action Notice to Applicant', '2차', 'N', (_S, _E), '', 4, None, '신청인 (회원·비회원)', 'CLM_INQUIRY',
  '`CLM_INQUIRY.APPLICANT_NOTIFIED_AT`', '`CLM_RIGHTS_ACTION_NOTICE:{문의 ID}:{조치 시각 YYYYMMDDHHMMSS}`', '고객센터 CL-83 A·CL-89 A, 리뷰 PM-143 A, 정보통신망법 44조의2 1항, NT-46 A (발송 행 보관 정책값 기본, 통지 증빙은 문의 행 3년 NT-47 A)'),
 ('CLM_INQUIRY_ANSWERED', '1:1 문의 답변 알림', 'Inquiry Answered Notice', '2차', 'N', (_AT, _L), '', 4, None, '문의 회원 (비회원은 고른 수단 문자·이메일 하나, 대체 없음)', 'CLM_INQUIRY', '',
  '`CLM_INQUIRY_ANSWERED:{문의 ID}:{메시지 ID}`', '고객센터 CL-65 A, NT-47 A'),
 ('CLM_PRIVACY_REQUEST_RESULT', '개인정보 요구 처리 결과 통지 (수용·일부 제한·연기·거절)', 'Privacy Request Result Notice', '2차', 'N', (_AT, _L), '', 2, None, '요구자 (회원, 대리인·비회원은 고른 수단 문자·이메일 하나, 대체 없음)', 'CLM_INQUIRY',
  '`CLM_INQUIRY.PRIVACY_RESULT_NOTIFIED_AT`(연기는 `PRIVACY_DEFER_NOTIFIED_AT`)', '`CLM_PRIVACY_REQUEST_RESULT:{문의 ID}:{처리 결과 코드}`', '고객센터 CL-82 A·CL-86 A·CL-88 A, 개인정보 보호법 35~37조, 시행령 41~44조, NT-47 A (결과·사유·이의제기 방법은 템플릿 변수, 발송 행 보관 정책값 기본, 통지 증빙은 문의 행 3년)'),
 ('CLM_INQUIRY_DEADLINE_ALERT', '문의 기한 감시 관리자 알림 (하루 1건)', 'Inquiry Deadline Alert', '2차', 'N', (_E,), '', 3, None, '관리자 (담당 상담원, 없으면 문의 유형 담당 팀)', '', '',
  '`CLM_INQUIRY_DEADLINE_ALERT:{기준 일자 YYYYMMDD}:{관리자 ID}`', '고객센터 CL-62 A·CL-63 A, 배치 BT-46 A, NT-17 A, NT-47 A'),
 # 2026-12-12 배송 사고 넘김으로 더함 (NT-49 A, 2차). 번호는 늦은 블록 3 끝(103716)
 ('DLV_ACCIDENT_DEADLINE_ALERT', '배송 사고 기한 감시 관리자 알림 (하루 1건)', 'Delivery Accident Deadline Alert', '2차', 'N', (_E,), '', 3, None, '관리자 (사고 담당 관리자, 없으면 출고 권한 (`DLV_SHIPMENT`, `WRITE`) 관리자)', '', '',
  '`DLV_ACCIDENT_DEADLINE_ALERT:{기준 일자 YYYYMMDD}:{관리자 ID}`', '배송 DC-221 A, 배치 BT-51 A, NT-17 A, NT-49 A'),
 # 2026-12-12 생산·소싱 넘김으로 더함 (NT-50 A, 결정 때 2차, 차수 계획으로 4차). 번호는 늦은 블록 3 끝(103717~103719)
 ('SCM_DELAY_ALERT', '입고 지연 관리자 알림 (하루 1건)', 'Sourcing Delivery Delay Alert', '2차', 'N', (_E,), '', 3, None, '관리자 (발주 담당 관리자)', '', '',
  '`SCM_DELAY_ALERT:{기준 일자 YYYYMMDD}:{관리자 ID}`', '생산·소싱 WC-256 A, 배치 BT-52 A, NT-17 A, NT-50 A (건 목록은 템플릿 변수)'),
 ('SCM_PAYMENT_DUE_ALERT', '협력사 지급 기한 관리자 알림 (하루 1건)', 'Supplier Payment Due Alert', '2차', 'N', (_E,), '', 3, None, '관리자 (매입·지급 등록 권한 (`SCM_SUPPLIER_PAYMENT`, `WRITE`)이 있는 관리자마다)', '', '',
  '`SCM_PAYMENT_DUE_ALERT:{기준 일자 YYYYMMDD}:{관리자 ID}`', '생산·소싱 WC-256 A·WC-263 A, 배치 BT-52 A, 관리자 AD-34 A, NT-50 A (법정 기한 정책값 `PAYMENT_DUE_ALERT_DAYS` 전부터 매일)'),
 ('SCM_LEADTIME_ALERT', '리드타임 차이 관리자 알림 (하루 1건)', 'Sourcing Lead Time Alert', '2차', 'N', (_E,), '', 3, None, '관리자 (발주 담당 관리자)', '', '',
  '`SCM_LEADTIME_ALERT:{기준 일자 YYYYMMDD}:{관리자 ID}`', '생산·소싱 WC-229 A·WC-256 A, 배치 BT-52 A, NT-50 A'),
 # 2026-12-13 창고 본 설계 넘김으로 더함 (NT-51 A, 결정 때 2차, 차수 계획으로 4차). 번호는 늦은 블록 3이 차서 새 블록 104641~104660
 ('SCM_WAREHOUSE_DELAY_ALERT', '창고 작업 지연 관리자 알림 (하루 1건)', 'Warehouse Work Delay Alert', '2차', 'N', (_E,), '', 3, None, '관리자 (그 창고 책임자)', '', '',
  '`SCM_WAREHOUSE_DELAY_ALERT:{기준 일자 YYYYMMDD}:{관리자 ID}`', '창고 WC-155 A·WC-192 A, 배치 BT-53 A, 관리자 AD-35 A, NT-51 A (건 목록은 템플릿 변수)'),
 ('SCM_PACKAGING_SHORTAGE_ALERT', '포장재 차감 부족 관리자 알림', 'Packaging Material Shortage Alert', '2차', 'N', (_E,), '', 3, None, '관리자 (그 창고 책임자)', '', '',
  '`SCM_PACKAGING_SHORTAGE_ALERT:{사용 일자 YYYYMMDD}:{운영자재 현재고 ID}`', '창고 WC-166 B·WC-192 A, 재고 IC-527 A, 배치 BT-53 A, NT-51 A'),
 ('SCM_LOT_SHIPMENT_STOP_ALERT', '로트 출고 중지 관리자 알림 (켜고 끌 때마다)', 'Lot Shipment Stop Alert', '2차', 'N', (_E,), '', 3, None, '관리자 (그 창고 책임자와 스타일 담당 MD)', '', '',
  '`SCM_LOT_SHIPMENT_STOP_ALERT:{로트 ID}:{변경 일시 YYYYMMDDHHMISS}`', '창고 WC-133 B·WC-192 A, 재고 IC-534 A, 관리자 AD-35 A, NT-51 A (출고 중지를 바꾸는 트랜잭션이 요청)'),
 # 2026-12-13 창고 법률 검토 넘김으로 더함 (NT-52 A·NT-53 A, 결정 때 2차, 차수 계획으로 4차). 번호는 같은 블록 104644~104645
 ('SCM_UNIDENTIFIED_GOODS_ALERT', '미확인 물품 클레임 대조 관리자 알림 (하루 1건, 입고 7일 첫 알림과 30일마다 재확인)', 'Unidentified Goods Claim Match Alert', '2차', 'N', (_E,), '', 3, None, '관리자 (클레임 권한이 있는 관리자, 고객 응대 `CUSTOMER_SERVICE`)', '', '',
  '`SCM_UNIDENTIFIED_GOODS_ALERT:{기준 일자 YYYYMMDD}:{관리자 ID}`', '창고 WC-147 A·WC-199 A, 배치 BT-54 A, NT-17 A, NT-52 A, NT-53 A (건 목록과 몇 번째 알림인지는 템플릿 변수)'),
 ('SCM_UNIDENTIFIED_LONG_KEEP_ALERT', '미확인 물품 장기 보관 법무 검토 관리자 알림 (하루 1건, 입고 365일)', 'Unidentified Goods Long Keep Legal Review Alert', '2차', 'N', (_E,), '', 3, None, '관리자 (그 창고 책임자 `WAREHOUSE_MANAGER`, 법무 전달은 창고 책임자가 함)', '', '',
  '`SCM_UNIDENTIFIED_LONG_KEEP_ALERT:{기준 일자 YYYYMMDD}:{관리자 ID}`', '창고 WC-197 A·WC-199 A, 배치 BT-54 A, 관리자 AD-35 A, NT-52 A, NT-53 A (처분은 하지 않음)'),
 # 2026-12-13 [일부 반영] 넘김 줄의 남은 일 정리로 더함 (NT-54 B, 결정 때 2차, 차수 계획으로 3차). 번호는 같은 블록 104646
 ('PAY_POINT_CLAWBACK_SHORTAGE', '리뷰 적립 회수 부족 관리자 알림 (건마다)', 'Review Point Clawback Shortage Alert', '2차', 'N', (_E,), '', 3, None, '관리자 (결제 메뉴 `PAY_PAYMENT` 권한이 있는 관리자)', '', '',
  '`PAY_POINT_CLAWBACK_SHORTAGE:{적립금 원장 ID}`', '결제 PYC-210 A, NT-17 A, NT-54 B (회수 트랜잭션이 요청, 회원·부족 금액은 템플릿 변수)'),
 ('MBR_PASSWORD_RESET_LINK', '비밀번호 재설정 링크', 'Password Reset Link', '1차', 'N', (_E,), '', 1, None, '회원', 'MBR_LOGIN_ACCOUNT', '',
  '`MBR_PASSWORD_RESET_LINK:{로그인 계정 ID}:{토큰 발급 일시 YYYYMMDDHHMISS}`', '회원 6-3 C, C-295 A, NT-57 A (인증번호처럼 대기열 없이 요청이 바로 호출, 토큰 원문은 변수 JSON에 넣지 않음)'),
 # 2026-12-13 1차 청약철회 환불 마무리로 더함 (NT-60 A, 1차). 번호는 같은 블록 104648
 ('PAY_REFUND_COMPLETED', '환불 완료 안내', 'Refund Completed Notice', '1차', 'N', (_AT, _L), '', 3, None, '주문자 (주문 회원)', 'PAY_REFUND_REQUEST', '',
  '`PAY_REFUND_COMPLETED:{환불 요청 ID}`', '결제 PYC-219, NT-60 A, 전자상거래법 18조 3항 단서 (환불 요청이 완료되는 트랜잭션이 요청, 고객 취소·반품·결품 환불 모두, 수단별 금액은 템플릿 변수)'),
 # 2026-12-17 공급 기한 감시 구현으로 더함 (NT-64 A, 1차). 번호는 같은 블록 104649
 ('ORD_SUPPLY_DEADLINE_ALERT', '공급 기한 감시 관리자 알림 (하루 1건)', 'Supply Deadline Alert', '1차', 'N', (_E, _S), '', 3, None, '관리자 (주문 쓰기 (`ORD_ORDER`, `WRITE`) 또는 출고 쓰기 (`DLV_SHIPMENT`, `WRITE`) 권한이 있는 관리자마다)', '', '',
  '`ORD_SUPPLY_DEADLINE_ALERT:{기준 일자 YYYYMMDD}:{관리자 ID}`', '주문 OC-247 A·OC-361 A, NT-17 A, NT-64 A (보내는 작업 `ORD_SUPPLY_DEADLINE_MONITOR`, 구현 IM-603 A~IM-605 A)'),
 # 2026-12-19 출고 확정 무효 구현으로 더함 (NT-65 A, NT-66 A, 1차). 번호는 같은 블록 104650
 ('DLV_DISPATCH_VOIDED', '출고 취소 안내', 'Dispatch Voided Notice', '1차', 'N', (_AT, _L), '', 5, None, '주문자 (출고 안내를 이미 받은 주문 회원)', 'DLV_SHIPMENT', '',
  '`DLV_DISPATCH_VOIDED:{출고 ID}:{되돌린 운송장 중 가장 작은 ID}[:{회원 ID}]`', '배송 DC-119 A, NT-65 A, NT-66 A (출고 확정 무효 트랜잭션이 요청. 출고 안내가 아직 대기 중이면 그것을 취소하고 보내지 않음)'),
 # 2026-12-19 재판매 의심 자동 보류 구현으로 더함 (NT-69, 1차). 번호는 같은 블록 104652
 ('ORD_RESALE_HOLD_ALERT', '재판매 의심 보류 관리자 알림 (하루 1건)', 'Resale Hold Alert', '1차', 'N', (_E, _S), '', 3, None, '관리자 (주문 쓰기 (`ORD_ORDER`, `WRITE`) 권한이 있는 관리자마다)', '', '',
  '`ORD_RESALE_HOLD_ALERT:{기준 일자 YYYYMMDD}:{관리자 ID}`', '주문 8-3 A, 공통코드 CM-44 A, NT-17 A, NT-69 (보내는 작업 `ORD_RESALE_HOLD_MONITOR`, 구현 IM-851 B·IM-853 C)'),
 # 2026-12-25 NS-126 A: 관리자가 확정한 반품 사유가 신청한 사유와 다를 때 (대기-53 A의 고객 통지 이력)
 ('CLM_REASON_CHANGED', '반품 사유 변경 안내', 'Return Reason Changed Notice', '2차', 'N', (_AT, _L), '', 4, None, '신청자 (회원·비회원 주문자·선물 받는 사람)', 'CLM_CLAIM', '',
  '`CLM_REASON_CHANGED:{클레임 상품 ID}:{상태 이력 ID}`', '클레임 대기-53 A, NS-126 A (이의가 있어도 환불 기한을 늦추지 않음)'),
 # 2026-12-25 NS-127 A: 임직원 자격과 계정 합치기 안내 4종
 ('MBR_EMPLOYEE_REVERIFICATION_DUE', '임직원 재인증 안내', 'Employee Reverification Due Notice', '2차', 'N', (_AT, _L), '', 4, None, '회원', '', '',
  '`MBR_EMPLOYEE_REVERIFICATION_DUE:{회원 ID}:{재인증 기한}`', '회원 C-334 A, NS-127 A (기한 14일 전 1번)'),
 ('MBR_EMPLOYEE_ELIGIBILITY_ENDED', '임직원 자격 종료 안내', 'Employee Eligibility Ended Notice', '2차', 'N', (_AT, _L), '', 4, None, '회원', '', '',
  '`MBR_EMPLOYEE_ELIGIBILITY_ENDED:{회원 ID}:{종료 일자}`', '회원 C-334 A, NS-127 A'),
 ('MBR_ACCOUNT_MERGE_REQUESTED', '계정 합치기 신청 안내', 'Account Merge Requested Notice', '2차', 'N', (_AT, _L), '', 4, None, '두 계정의 회원', '', '',
  '`MBR_ACCOUNT_MERGE_REQUESTED:{병합 이력 ID}:{회원 ID}`', '회원 C-337 B, NS-127 A (본인이 신청하지 않았으면 알릴 수 있게)'),
 ('MBR_ACCOUNT_MERGE_COMPLETED', '계정 합치기 결과 안내', 'Account Merge Completed Notice', '2차', 'N', (_AT, _L), '', 4, None, '두 계정의 회원', '', '',
  '`MBR_ACCOUNT_MERGE_COMPLETED:{병합 이력 ID}:{회원 ID}`', '회원 C-337 B, NS-127 A (없어진 계정의 연락처는 지우기 전에 발송 행에 담는다)'),
 # 2026-12-25 NS-129 A
 ('CLM_PICKUP_EXPIRY_NOTICE', '회수 기한 안내', 'Pickup Expiry Notice', '2차', 'N', (_AT, _L), '', 3, None, '신청 회원', 'CLM_CLAIM', '',
  '`CLM_PICKUP_EXPIRY_NOTICE:{클레임 ID}`', '클레임 CL-216 A, NS-129 A (기한 3일 전 1번. 도착 기록이 없으면 자동으로 끝내지 않음)'),
 ('PAY_POINT_EXPIRY_NOTICE', '적립금 소멸 예정 안내', 'Point Expiry Notice', '2차', 'N', (_AT, _L), '', 4, None, '회원', '', '',
  '`PAY_POINT_EXPIRY_NOTICE:{회원 ID}:{소멸 일자}:{며칠 전}`', '결제 PYC-250 B, NS-129 A (30일 전과 7일 전. 상품이나 할인을 권하는 말을 넣지 않음)'),
 # 2026-12-25 유출 통지를 의심·확정·추가·유출 아님으로 나눔 (STB-99, 대기-55 A, 1차). 값과 문구는 손으로 쓴 V43. 번호 104653~104655
 ('SYS_PII_BREACH_SUSPECTED', '개인정보 유출 의심 통지', 'Suspected Personal Information Breach Notice', '1차', 'N', (_AT, _L, _E), '', 2, 'INT', '회원·비회원 주문자', '', '',
  '`SYS_PII_BREACH_SUSPECTED:{사고번호}:{회원 ID 또는 주문번호}`', '개인정보 보호법 34조 2항, 시행령 39조의2·39조의3 1항(72시간), STB-99'),
 ('SYS_PII_BREACH_ADDITIONAL', '개인정보 유출 추가 통지', 'Additional Personal Information Breach Notice', '1차', 'N', (_AT, _L, _E), '', 2, 'INT', '회원·비회원 주문자', '', '',
  '`SYS_PII_BREACH_ADDITIONAL:{사고번호}:{회원 ID 또는 주문번호}`', '시행령 39조 2항(확인되는 즉시), STB-99'),
 ('SYS_PII_BREACH_NOT_LEAKED', '개인정보 유출 아님 통지', 'Personal Information Not Breached Notice', '1차', 'N', (_AT, _L, _E), '', 2, 'INT', '회원·비회원 주문자', '', '',
  '`SYS_PII_BREACH_NOT_LEAKED:{사고번호}:{회원 ID 또는 주문번호}`', '시행령 39조의3 3항(즉시), STB-99'),
 # 2026-12-25 CL-234 A: 분실이 의심되어 심사로 보낸 반품
 ('CLM_LOSS_CHECKING', '반품 상품 확인 중 안내', 'Return Item Checking Notice', '2차', 'N', (_AT, _L), '', 3, None, '신청 회원', 'CLM_CLAIM', '',
  '`CLM_LOSS_CHECKING:{클레임 상품 ID}`', '클레임 CL-234 A (먼저 환불하지 않고 심사로 보낼 때 1번. 보류한 까닭은 적지 않음)'),
 # 2026-12-25 본인인증을 못 하는 비회원의 요구로 더함 (고객센터 CL-229 A, 3차). 번호 106087
 ('CLM_PRIVACY_REQUEST_RECEIVED', '개인정보 요구 접수 확인 (본인이 아니면 알림)', 'Privacy Request Received Notice', '3차', 'N', (_S, _E), '', 2, None, '주문이나 문의에 적힌 연락처의 주인. 요구에 새로 적은 연락처로는 보내지 않는다', 'CLM_INQUIRY', '',
  '`CLM_PRIVACY_REQUEST_RECEIVED:{문의 ID}:{채널}`', '고객센터 CL-229 A (본인인증을 못 한 요구만. 문자와 이메일에 모두 보내고 대체 발송이 아니다. 무엇을 요구했는지와 개인정보는 적지 않는다)'),
]
# 2026-12-06 법률 검토로 끝에 더한 알림 종류 (CODE_ID 늦은 값, ntf/cmm.py가 정책 그룹 값 뒤에 번호를 매김)
LATE_TYPES = ['MBR_AD_CONSENT_RECONFIRM', 'MBR_PRIVACY_USAGE_NOTICE', 'SYS_PII_BREACH_NOTICE']
# 2026-12-06 클레임 넘김으로 끝에 더한 알림 종류와 업무 참조 유형 (NT-38 A~NT-40 A). 알림 값 블록(102800까지)이 차서 프로모션 블록(103140까지) 다음 블록 103141~103160에서 받는다
LATE_TYPES2 = ['CLM_RECEIVED', 'CLM_APPROVED', 'CLM_REJECTED', 'CLM_WITHDRAWN', 'CLM_COMPLETED', 'CLM_REPAIR_COMPLETED', 'CLM_DEADLINE_ALERT']
LATE_REF_TYPES2 = ['CLM_CLAIM']
# 2026-12-06 프로모션 넘김으로 끝에 더한 알림 종류와 업무 참조 유형 (NT-41 A, NT-42 A). 같은 블록 103141~103160에서 클레임 값 뒤(103149~)에 받는다
LATE_TYPES3 = ['PRM_COUPON_ISSUED', 'PRM_COUPON_EXPIRING', 'PRM_BUDGET_EXCEEDED']
LATE_REF_TYPES3 = ['PRM_MEMBER_COUPON']
# 2026-12-10 운영 기반 넘김 받기로 끝에 더한 알림 종류 12개와 업무 참조 유형 3개 (NT-44 A~NT-47 A). 103141~103160 블록이 차서 고객센터 블록 뒤 시스템 늦은 블록 5 다음 103701~103720에서 받는다 (NT-48 A)
LATE_TYPES4 = ['PRM_CONTENT_USAGE_EXPIRING', 'PRM_CONTENT_USAGE_ENDED', 'PRM_DISPLAY_MAPPING_FAILED', 'PRM_REVIEW_WRITE_REQUEST', 'PRM_REVIEW_REPLIED', 'PRM_REVIEW_OBJECTION_RESULT',
               'PRM_REVIEW_TEMP_MEASURE_EXPIRING', 'PRM_REVIEW_RIGHTS_ACTION', 'CLM_RIGHTS_ACTION_NOTICE', 'CLM_INQUIRY_ANSWERED', 'CLM_PRIVACY_REQUEST_RESULT', 'CLM_INQUIRY_DEADLINE_ALERT']
LATE_REF_TYPES4 = ['PRM_DISPLAY_CONTENT', 'PRM_REVIEW', 'CLM_INQUIRY']
LATE_TYPES5 = ['DLV_ACCIDENT_DEADLINE_ALERT']  # 2026-12-12 배송 사고 넘김 받기 (NT-49 A), 같은 블록에서 LATE_REF_TYPES4 뒤
LATE_TYPES6 = ['SCM_DELAY_ALERT', 'SCM_PAYMENT_DUE_ALERT', 'SCM_LEADTIME_ALERT']  # 2026-12-12 생산·소싱 넘김 받기 (NT-50 A), 같은 블록 끝 103717~103719
LATE_TYPES7 = ['SCM_WAREHOUSE_DELAY_ALERT', 'SCM_PACKAGING_SHORTAGE_ALERT', 'SCM_LOT_SHIPMENT_STOP_ALERT', 'SCM_UNIDENTIFIED_GOODS_ALERT', 'SCM_UNIDENTIFIED_LONG_KEEP_ALERT', 'PAY_POINT_CLAWBACK_SHORTAGE', 'MBR_PASSWORD_RESET_LINK', 'PAY_REFUND_COMPLETED', 'ORD_SUPPLY_DEADLINE_ALERT', 'DLV_DISPATCH_VOIDED']  # DLV_DISPATCH_VOIDED: NT-65 A 104650. ORD_SUPPLY_DEADLINE_ALERT: NT-64 A 104649. PAY_POINT_CLAWBACK_SHORTAGE: NT-54 B 104646. MBR_PASSWORD_RESET_LINK: NT-57 A 104647. PAY_REFUND_COMPLETED: NT-60 A 104648. 2026-12-13 창고 본 설계 넘김 받기 (NT-51 A), 늦은 블록 3이 1자리뿐이라 새 블록 104641~104660
LATE_REF_TYPES7 = ['DLV_SHIPMENT_REQUEST']  # 2026-12-19 배송 DC-232 B·NT-68: 배송 지연 안내의 반영 대상(출고 요청). 번호는 같은 블록 104651
LATE_REF_TYPES9 = ['MBR_PRODUCT_NOTIFICATION_REQUEST']  # 2026-12-25 회원 C-402 A: 재입고·발매 신청을 합친 테이블. 옛 두 이름은 값만 남고 쓰지 않는다. 번호 105902 (시스템 그룹에 더하는 값의 자리, 2번이 나눔)
LATE_TYPES10 = ['MBR_EMPLOYEE_REVERIFICATION_DUE', 'MBR_EMPLOYEE_ELIGIBILITY_ENDED', 'MBR_ACCOUNT_MERGE_REQUESTED', 'MBR_ACCOUNT_MERGE_COMPLETED', 'CLM_PICKUP_EXPIRY_NOTICE', 'PAY_POINT_EXPIRY_NOTICE']  # 2026-12-25 NS-127 A, NS-129 A. 번호 106641~106646 (2번이 나눔)
LATE_TYPES12 = ['SYS_PII_BREACH_SUSPECTED', 'SYS_PII_BREACH_ADDITIONAL', 'SYS_PII_BREACH_NOT_LEAKED']  # STB-99, V43. 번호 104653~104655
LATE_TYPES11 = ['CLM_LOSS_CHECKING']  # 2026-12-25 CL-234 A. 번호 106658 (2번이 나눈 자리)
LATE_TYPES9 = ['CLM_REASON_CHANGED']  # 2026-12-25 NS-126 A. 번호 105903 (시스템 그룹에 뒤 차수가 더하는 값의 자리)
LATE_TYPES8 = ['ORD_RESALE_HOLD_ALERT']  # 2026-12-19 재판매 의심 자동 보류 구현 (NT-69). 번호는 같은 블록 104652 (LATE_REF_TYPES7 뒤)
# 보관 개월 근거 (NT-32 A~NT-34 A): 숫자 = 법정 보관 기간(전자상거래법 시행령 6조 1항 2·3호), 'INT' = 의무 이행 증빙용 내부 기준 60개월, 'PURGE' = 선물 받는 사람 정보 파기 때까지, None = 정책값 기본
def retain_label(v):
    if v is None: return '정책값 기본 (12개월)'
    if v == 'PURGE': return '정보 파기 때까지 (시행령 15조의2 4항)'
    if v == 'INT': return '60개월 (의무 이행 증빙 내부 기준)'
    return f'{v}개월 (전자상거래법 시행령 6조)'
assert len({x[0] for x in TYPES}) == len(TYPES)
# 채널을 대체 순서가 아니라 "보낼 수 있는 채널"로 읽는 종류: 인증번호 행의 전달 채널 하나로만 보내고 대체하지 않는다 (시스템 SY-47 A, SY-49 A)
NO_FALLBACK = {'CLM_PRIVACY_REQUEST_RECEIVED': '적힌 연락처 모두에 하나씩 (고객센터 CL-229 A)', 'SYS_VERIFICATION_CODE': '인증번호 행의 전달 채널 하나', 'CLM_RIGHTS_ACTION_NOTICE': '신청인이 고른 결과 통지 수단 하나 (고객센터 CL-89 A, NT-46 A)', 'MBR_PASSWORD_RESET_LINK': '이메일 하나 (NT-57 A)'}
def channel_label(x, names=None):
    ch = [names[c] if names else c for c in x[5]]
    return (', '.join(ch) + f' (대체 없음, {NO_FALLBACK[x[0]]})') if x[0] in NO_FALLBACK else ' → '.join(ch)
for x in TYPES: assert x[0].split('_')[0] in ('ORD', 'DLV', 'PAY', 'BAT', 'NTF', 'SYS', 'MBR', 'CLM', 'PRM', 'SCM'), x[0]  # SCM은 NT-50 A

def _tdesc(x):
    retain = retain_label(x[8])
    s = f'광고성 {x[4]} · {"채널" if x[0] in NO_FALLBACK else "대체 순서"} {channel_label(x)} · 우선순위 {x[7]} · 보관 {retain}'
    if x[6]: s += f' · 수신 설정 주제 `{x[6]}`'
    return s + f' ({x[13]})'

# 업무 참조 유형 값의 한글 이름 (공통 명명 정책 2026-12-21 승인 목록 NS-98). 영문 이름은 같은 그룹 다른 값처럼 테이블 물리명 (출고 운송장 DLV_WAYBILL → DLV_SHIPMENT_WAYBILL, 2026-12-21 사용자 승인)
_REF_KO = {'ORD_ORDER': '주문', 'ORD_ORDER_ITEM': '주문 상품', 'ORD_CART': '장바구니', 'DLV_SHIPMENT': '출고', 'DLV_SHIPMENT_WAYBILL': '출고 운송장', 'PAY_PAYMENT': '결제',
           'PAY_REFUND_REQUEST': '환불 요청', 'MBR_MEMBER': '회원', 'MBR_CONSENT': '회원 동의', 'SYS_BATCH_JOB': '배치 작업', 'SYS_NOTIFICATION_SEND': '알림 발송',
           'SYS_VERIFICATION_CODE': '인증번호', 'CLM_CLAIM': '클레임', 'PRM_MEMBER_COUPON': '회원 쿠폰', 'DLV_SHIPMENT_REQUEST': '출고 요청', 'MBR_PRODUCT_NOTIFICATION_REQUEST': '상품 알림 신청'}
_REF_EN = {}  # 테이블 물리명과 다른 영문 이름 (지금 없음)
CODES = {
 'NOTIFICATION_TYPE_CD': vals(*[(x[0], x[1], x[2], _tdesc(x)) for x in TYPES]),
 'NOTIFICATION_CHANNEL_CD': vals(
   ('ALIMTALK', '카카오 알림톡', 'KakaoTalk AlimTalk', '카카오 승인 템플릿으로만 보냄. 도달 결과가 옴 (선행 13-3)'),
   ('SMS', '문자 (SMS)', 'SMS', '90바이트 이하 단문. 도달 결과가 옴. 주문 서면 교부 수단 값 `SMS`로 돌려줌 (NT-7 A)'),
   ('LMS', '문자 (LMS)', 'LMS', '90바이트 초과 장문. 주문 서면 교부 수단에는 `SMS`로 돌려줌 (주문 값 목록에 LMS 없음, 주문 넘김)'),
   ('EMAIL', '이메일', 'Email', '접수에서 결과가 끝남(반송은 실패로 고침). 야간 광고 제한 예외 (회원 17-3)'),
   ('APP_PUSH', '앱 푸시', 'App Push', '기기마다 1행 (NT-16 A). 접수에서 결과가 끝남')),
 'NOTIFICATION_SEND_STATUS_CD': vals(
   ('PENDING', '대기', 'Pending', '업무 트랜잭션이 넣은 행, 또는 재시도·야간 미루기로 다시 기다리는 행 (NT-2 A, NT-21 A)'),
   ('SENDING', '발송 중', 'Sending', '발송 배치가 잡음. 잠금 만료 일시·인스턴스 필수 (NT-22 A)'),
   ('ACCEPTED', '접수', 'Accepted', '업체가 요청을 받음. 이메일·앱 푸시는 끝난 상태, 알림톡·문자는 도달 결과를 기다림 (NT-5 A)'),
   ('DELIVERED', '도달', 'Delivered', '알림톡·SMS·LMS가 수신 휴대폰에 도달. 업무 반영 기준 시각 (NT-19 A)'),
   ('FAILED', '실패', 'Failed', '이 채널로는 보내지 못함. 실패 사유 필수. 대체 순서가 남으면 다음 채널 행을 만듦 (NT-20 A)'),
   ('SUPPRESSED', '발송 안 함', 'Suppressed', '발송 직전 판단으로 보내지 않음. 사유 필수 (NT-14 A, NT-15 A)'),
   ('CANCELED', '취소', 'Canceled', '보내기 전에 업무가 취소됨(주문 취소, 탈퇴 확정 NT-24 A)')),
 'SUPPRESS_REASON_CD': vals(
   ('AD_CONSENT_MISSING', '광고 수신 동의 없음', 'Advertising Consent Missing', '그 채널의 광고 수신 동의 현재 행이 없거나 철회 (NT-14 A)'),
   ('NIGHT_CONSENT_MISSING', '야간 광고 동의 없음', 'Night Advertising Consent Missing', '21시~8시 광고인데 야간 동의 없음. 예약으로 미루지 못하는 알림만 이 값 (NT-21 A)'),
   ('TOPIC_SETTING_OFF', '주제 설정 꺼짐', 'Topic Setting Off', '회원 개인 설정의 그 주제 수신 여부가 N (회원 18-2)'),
   ('APP_PUSH_OFF', '앱 알림 꺼짐', 'App Push Off', '기기 행 운영체제 알림 허용 N (회원 9-3 C)'),
   ('RECIPIENT_MISSING', '수신처 없음', 'Recipient Missing', '보낼 휴대폰·이메일·기기가 없음. 휴면 안내 판정 근거 (회원 27-4)'),
   ('BUSINESS_CONDITION_GONE', '업무 조건 사라짐', 'Business Condition Gone', '보낼 때 업무 조건이 이미 바뀜 (예: 리마인드 전 장바구니 비움)'),
   ('DORMANT_MEMBER', '휴면 회원', 'Dormant Member', '휴면 회원에게는 광고성·주제 알림을 보내지 않음 (NT-24 A)')),
 'FAILURE_REASON_CD': vals(
   ('CHANNEL_UNAVAILABLE', '수신 채널 사용 불가', 'Channel Unavailable', '카카오톡 미사용, 앱 삭제·토큰 만료. 다음 채널로 대체 (NT-20 A)'),
   ('RECIPIENT_INVALID', '수신처 없음·오류', 'Recipient Invalid', '결번, 없는 메일함. 다음 채널로 대체, 같은 채널 재시도 안 함'),
   ('RECIPIENT_REJECTED', '수신 거부', 'Recipient Rejected', '수신자가 발신 번호·채널을 차단. 다음 채널로 대체'),
   ('TEMPORARY_ERROR', '일시 오류', 'Temporary Error', '혼잡·시간 초과·발송 불가 시간. 같은 채널 재시도 (NT-22 A)'),
   ('VENDOR_ERROR', '업체 오류', 'Vendor Error', '업체 장애·인증 오류. 같은 채널 재시도'),
   ('OTHER', '기타', 'Other', '분류되지 않은 업체 코드. 재시도하지 않고 다음 채널로 대체, 대응표 보완')),
 'RECIPIENT_TYPE_CD': vals(
   ('MEMBER', '회원', 'Member', '`MEMBER_ID`만 채움'),
   ('GUEST_ORDERER', '비회원 주문자', 'Guest Orderer', '`ORDER_ID`만 채움. 연락처는 비회원 주문 상세 사본'),
   ('GIFT_RECIPIENT', '선물 받는 사람', 'Gift Recipient', '`ORDER_ID`만 채움. 연락처는 주문 선물 정보 사본 (2차)'),
   ('ADMIN', '관리자', 'Administrator', '`ADMIN_USER_ID`만 채움 (NT-17 A)'),
   ('GUEST_INQUIRER', '비회원 문의자', 'Guest Inquirer', '회원·주문·관리자 칸은 비우고 업무 참조가 문의나 인증번호를 가리킴. 연락처는 문의 신청인 `CLM_INQUIRY_APPLICANT` (고객센터 CL-221 A)')),
 'BUSINESS_REF_TYPE_CD': vals(*[(t, _REF_KO.get(t, t), _REF_EN.get(t, t), '업무 참조 테이블 (NT-25 A)') for t in
   ['ORD_ORDER', 'ORD_ORDER_ITEM', 'ORD_CART', 'DLV_SHIPMENT', 'DLV_SHIPMENT_WAYBILL', 'PAY_PAYMENT', 'PAY_REFUND_REQUEST', 'MBR_MEMBER', 'MBR_CONSENT',
    'MBR_RESTOCK_NOTIFICATION_REQUEST', 'MBR_LAUNCH_NOTIFICATION_REQUEST', 'MBR_WISHLIST_ITEM', 'SYS_BATCH_JOB', 'SYS_NOTIFICATION_SEND', 'SYS_VERIFICATION_CODE', 'CLM_CLAIM', 'PRM_MEMBER_COUPON', 'PRM_DISPLAY_CONTENT', 'PRM_REVIEW', 'CLM_INQUIRY', 'DLV_SHIPMENT_REQUEST', 'MBR_PRODUCT_NOTIFICATION_REQUEST']]),
 'TEMPLATE_APPROVAL_STATUS_CD': vals(
   ('DRAFT', '작성 중', 'Draft', '문구 작성 중. 발송에 쓸 수 없음'),
   ('IN_REVIEW', '검수 중', 'In Review', '카카오 검수 또는 내부 승인 대기'),
   ('APPROVED', '승인', 'Approved', '사용 시작할 수 있음 (CHECK)'),
   ('REJECTED', '반려', 'Rejected', '반려 사유 필수. 고쳐서 새 버전으로 다시 요청')),
}
# 3단계 운영 기반 (2026-12-15, 차수 계획 차수-2 A·차수-8 A): 알림 종류 차수는 그 알림을 만드는 기능의 차수. 위 줄들은 결정 때 "2차"로 적었다.
# 재입고·발매·위시(회원 3차 테이블), 전시·리뷰·고객센터 알림, 리뷰 적립 회수 부족은 3차, 생산·소싱·창고 알림은 4차.
_T3 = {'MBR_RESTOCK', 'MBR_LAUNCH', 'MBR_WISH_PRICE_DROP', 'PRM_CONTENT_USAGE_EXPIRING', 'PRM_CONTENT_USAGE_ENDED', 'PRM_DISPLAY_MAPPING_FAILED',
       'PRM_REVIEW_WRITE_REQUEST', 'PRM_REVIEW_REPLIED', 'PRM_REVIEW_OBJECTION_RESULT', 'PRM_REVIEW_TEMP_MEASURE_EXPIRING', 'PRM_REVIEW_RIGHTS_ACTION',
       'CLM_RIGHTS_ACTION_NOTICE', 'CLM_INQUIRY_ANSWERED', 'CLM_PRIVACY_REQUEST_RESULT', 'CLM_INQUIRY_DEADLINE_ALERT', 'PAY_POINT_CLAWBACK_SHORTAGE'}
TYPES = [x[:3] + (('3차' if x[0] in _T3 else '4차' if x[0].startswith('SCM_') else x[3]),) + x[4:] for x in TYPES]
assert all(x[0] in {t[0] for t in TYPES} for x in [(c,) for c in _T3])
# 값 차수: 2·3·4차 알림 종류, 업무 참조 유형, 선물 받는 사람 (CODE_PHASE (컬럼, 값) → 차수)
CODE_PHASE = {('NOTIFICATION_TYPE_CD', x[0]): x[3] for x in TYPES if x[3] != '1차'}
CODE_PHASE.update({('BUSINESS_REF_TYPE_CD', t): '2차' for t in ['ORD_CART', 'MBR_MEMBER', 'MBR_RESTOCK_NOTIFICATION_REQUEST', 'MBR_LAUNCH_NOTIFICATION_REQUEST', 'MBR_WISHLIST_ITEM', 'CLM_CLAIM', 'PRM_MEMBER_COUPON', 'PRM_DISPLAY_CONTENT', 'PRM_REVIEW', 'CLM_INQUIRY']})
CODE_PHASE[('RECIPIENT_TYPE_CD', 'GIFT_RECIPIENT')] = '2차'; CODE_PHASE[('RECIPIENT_TYPE_CD', 'GUEST_INQUIRER')] = '3차'
CODE_PHASE.update({('BUSINESS_REF_TYPE_CD', t): '3차' for t in ('MBR_PRODUCT_NOTIFICATION_REQUEST', 'MBR_RESTOCK_NOTIFICATION_REQUEST', 'MBR_LAUNCH_NOTIFICATION_REQUEST', 'MBR_WISHLIST_ITEM', 'PRM_DISPLAY_CONTENT', 'PRM_REVIEW', 'CLM_INQUIRY')})  # 3단계 운영 기반 (2026-12-15)

# 알림 정책값 (공통코드 정책 그룹 `NOTIFICATION_POLICY`, CM-15 A·CM-17 A 형식: ATTR1 값, ATTR2 단위). 값을 정하지 않은 것은 빈 값 (CM-26 A).
# (코드, 한글, 영문, 값, 단위, 근거, 설명)
POLICY = [
 ('DEFAULT_SEND_RETENTION_PERIOD', '발송 기본 보관 기간', 'Default Send Retention Period', '12', 'MONTH', 'NT-23 A', '알림 종류 ATTR5가 비면 결과 확정 + 이 기간 뒤 지움'),
 ('SEND_LOCK_TIMEOUT', '발송 잠금 시간', 'Send Lock Timeout', '2', 'MINUTE', 'NT-22 A', '발송 중 행을 이 시간 뒤 다시 잡음. 값은 구현 IM-231 A 설정값 (CM-40 A, CM-51 A로 확정)'),
 ('SAME_CHANNEL_RETRY_MAX', '같은 채널 재시도 최대 횟수', 'Same Channel Retry Count', '3', 'COUNT', 'NT-22 A', '일시 오류·업체 오류 재시도 횟수. 넘으면 실패 → 대체 (NT-20 A). 값은 구현 IM-231 A 설정값 (CM-40 A, CM-51 A로 확정)'),
 ('SAME_CHANNEL_RETRY_INTERVAL', '같은 채널 재시도 간격', 'Same Channel Retry Interval', '1', 'MINUTE', 'NT-22 A', '재시도 다음 예정 일시 = 지금 + 이 간격. 값은 구현 IM-231 A 설정값 (CM-40 A, CM-51 A로 확정)'),
 ('RESULT_INQUIRY_WAIT', '결과 조회 대기 시간', 'Result Inquiry Wait', '5', 'MINUTE', 'NT-18 A', '접수 뒤 이 시간 안에 콜백이 없으면 업체 조회. 질문 예시의 30분은 예시. 값은 구현 IM-231 A 설정값 (CM-40 A, CM-51 A로 확정)'),
 ('NIGHT_AD_START_TIME', '야간 광고 제한 시작 시각', 'Night Advertising Start Time', '21:00', 'TIME_OF_DAY', '회원 17-3, 정보통신망법 50조 3항', '이 시각부터 다음 날 끝 시각까지 야간 동의 없는 광고를 보내지 않음'),
 ('NIGHT_AD_END_TIME', '야간 광고 제한 끝 시각', 'Night Advertising End Time', '08:00', 'TIME_OF_DAY', '회원 17-3, 정보통신망법 시행령 61조 2항', '미룬 광고의 발송 예정 일시 (NT-21 A)'),
 ('AD_CONSENT_RESULT_ALERT_DAYS', '광고 수신 처리 결과 통지 감시 일수', 'Advertising Consent Result Alert Days', '10', 'DAY', 'NT-36 A, 정보통신망법 시행령 62조의2',
  '의사 표시 뒤 이 일수가 지나도 처리 결과 통지가 도달·접수되지 않았으면 관리자에게 알림 (법정 기한 14일)'),
]
import os as _pro, sys as _prs; _prs.path.insert(0, _pro.path.join(_pro.path.dirname(_pro.path.abspath(__file__)), '..', 'util')); import policy_range as _PR  # 허용 범위 (공통코드 CM-56 A, 구현 IM-571 B)
POLICY = _PR.apply('NOTIFICATION_POLICY', POLICY, 6)

CONFIRMED_GROUPS = set()
CONFIRMED_TABLES = set()

CONFIRM = [
 ('테이블 이름', '2개 모두 후보 (`SYS_NOTIFICATION_SEND`, `SYS_NOTIFICATION_TEMPLATE`, NT-26 B). 선행 13-4·ERD 개요의 후보 이름 `NTF_SEND_HIST`를 바꿨다. 다른 도메인은 발송 ID를 값으로만 가리킨다.', '테이블 2개'),
 ('알림 업체 계약', '업체 자동 대체 사용 여부(NT-6 A), 콜백 서명 방식(NT-18 A), 업체 결과 코드 → 실패 사유 대응표의 값(NT-8 A, 그룹 모양은 시스템 SY-48 A로 `SYS_NOTIFICATION_RESULT_` + 업체 코드)은 업체 계약 때 정한다.', '`VENDOR_AUTO_FALLBACK_YN`, `FAILURE_REASON_CD`'),
 ('법정 통지 보관 기간 [닫힘]', '2026-12-06 법률 검토로 닫음: 전자상거래법 통지 3종 60개월은 시행령 6조 1항 2·3호(NT-32 A), 선물 알림은 선물 받는 사람 정보 파기 때까지(NT-33 A), 의무 통지 4종은 의무 이행 증빙 내부 기준 60개월·휴면 안내는 기본 12개월(NT-34 A).', '알림 종류 ATTR5'),
 ('정책값 [닫힘]', '2026-12-13 닫음: 구현 설정값을 [예]로 적고(CM-40 A) 지금 값으로 확정했다(공통코드 CM-51 A). 발송 잠금 2분, 같은 채널 재시도 3회·1분, 결과 조회 대기 5분.', '`NOTIFICATION_POLICY`'),
 ('알림 종류 목록 [닫힘]', '2026-12-13 닫음 (확인 목록 정리, 회원 C-292 경위): 지금 1차 14종과 속성(대체 순서·우선순위·발송 키·반영 대상)을 그대로 확정했다 (NT-56 A).', '`NOTIFICATION_TYPE` 시드'),
 ('3차 항목', '광고 대량 발송(캠페인), 클릭·열람 추적(회원 C-214 클릭 일시), 앱 알림함은 3차(마케팅·고객 응대, 차수 계획 차수-2 A) 때 묻는다 (NT-27 A). 대량 발송을 발송 테이블과 따로 둘지(NT-3 C)도 그때 다시 본다. 대량 발송 행에 캠페인 ID(`PRM_CAMPAIGN`)를 둘 위치도 그때 정한다 (프로모션 PM-31 B, NT-43 A).', '2차'),
]

PHASE = {t['t']: '1차' for t in T}
PHASE_COL = {}
