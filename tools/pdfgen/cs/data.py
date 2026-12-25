# 고객센터(옛 CS, 고객 지원 묶음 접두어 CLM) 테이블·컬럼 정의 (제안, 확정 전). 1:1 문의, 문의 메시지, 문의 첨부, 상품 Q&A, FAQ, 답변 템플릿, 법정 문서 (모두 3차).
# 근거: 선행 4·5·6·7·8·14·16, 회원 28-11·37-2 B·C-151 A·C-175, 주문 OC-205 A·OC-297 A, 재고 IC-300 A, 배송 DC-73 B, 리뷰 PM-143 A·PM-144 A,
#       전시 PM-75 A, 클레임 CL-3 A·CL-4 A, 시스템 SY-1 B·SY-21, 고객센터 컬럼 검토 CL-43~CL-91 (2026-12-08, CL-86~CL-91은 법률 검토). 테이블 이름은 후보다.
# 컬럼: (물리명, 한글 논리명, 영문 논리명, 타입, NULL(N=NOT NULL, Y=허용), 기본값, 제약, 설명)
# 테이블의 cols는 [(컬럼 그룹 이름, [컬럼...]), ...] 순서 그대로가 규칙 8 순서다 (8-C A: 그룹도 중요도 순).
import os, importlib.util
ID = 'BIGINT'
YN = 'CHAR(1)'
TS = 'DATETIME(6)'
NOW = 'CURRENT_TIMESTAMP(6)'

def yn(p, ko, en, d, desc, ck='CK (Y/N)'):
    return (p, ko, en, YN, 'N', f"'{d}'", ck, desc)

def fk(p, ko, en, target, null='N', extra='', desc=''):
    return (p, ko, en, ID, null, '', f'FK → `{target}`' + (', ' + extra if extra else ''), desc)

def ref(p, ko, en, null='Y', desc=''):
    return (p, ko, en, ID, null, '', '값 참조 (FK 없음)', desc)

def cd(p, ko, en, null='N', desc='', n=30, ck='CK (값 목록)'):
    return (p, ko, en, f'VARCHAR({n})', null, '', ck, desc)

def ts(p, ko, en, desc, null='Y', ck=''):
    return (p, ko, en, TS, null, '', ck, desc)

def cnt(p, ko, en, desc):
    return (p, ko, en, 'INT', 'N', '0', 'CK (0 이상)', desc)

def sort_sn(desc='화면 표시 순서. 작은 값이 앞. 같으면 ID 순.'):
    return ('SORT_SN', '정렬 순서', 'Sort Sequence', 'INT', 'N', '0', 'CK (0 이상)', desc)

def rowver():
    return ('ROW_VER', '행 버전', 'Row Version', 'INT', 'N', '0', 'CK (0 이상)', '관리자·상담원 화면 저장 때만 1 올리고 `WHERE ROW_VER = ?`로 동시 수정을 막는다. 배치·캐시 UPDATE는 올리지 않는다.')

_ADM = '관리자 FK 제약은 관리자 테이블 뒤 별도 Flyway 파일 (구현결정 IM-8 A).'
_ARC = ('탈퇴 확정 트랜잭션이 이 칸을 분리 보관 `SYS_PII_ARCHIVE`(보관 사유 `WITHDRAWN_INQUIRY`)로 옮기고 NULL로 바꾼다 (CL-81 A). '
        '보관 기한이 지나면 파기 배치가 NULL로 바꾼다 (CL-80 A).')
T = []
def table(**kw):
    kw.setdefault('idx', []); kw.setdefault('check', []); kw.setdefault('pii', False); kw.setdefault('ldel', False)
    T.append(kw)

# =========================================================== 1. 1:1 문의
table(t='CLM_INQUIRY', ko='1:1 문의', en='One-to-One Inquiry', pii=True,
 desc='고객 1:1 문의와 전화·채팅 상담 1건 = 1행 (CL-43 A, CL-66 A). 권리침해 요청·A/S 접수·개인정보 요구도 업무 구분으로 이 테이블에서 받는다 (CL-44 A). '
      '대화는 메시지 테이블, 상태 이력은 범용 상태 이력 `SYS_STATUS_HIST` (CL-54 A, CL-60 A). 주문 상태 이력·주문 처리 기록·재고 보류 건·리뷰 권리침해·배송 사고(출고·회수)가 이 행을 FK로 가리킨다 (CL-53 A, 배송 DC-220 B). '
      '예: 회원 1의 `Q20261209-482913` "니트 반품했는데 환불이 언제 되나요?", 주문 1·주문 상품 2·클레임을 함께 가리킴.',
 basis='선행 4·5·6-1 C·7·14, 회원 28-11, 리뷰 PM-143 A, CL-43 A~CL-47 A, CL-49 A~CL-53 A, CL-57 A~CL-70 A, CL-79 A~CL-85 A',
 pk='대리 PK `INQUIRY_ID` `AUTO_INCREMENT` (MY-1 A). 업무 키는 문의 번호 `INQUIRY_NO` UK (CL-46 A)',
 delete='지우지 않고 상태로 끝낸다(철회·종료). 보관 기한이 지나면 파기 배치가 제목·메시지 본문·연락처·신고 내역을 NULL로 바꾸고, 이 행을 가리키는 문의 칸(주문 상태 이력, 주문 처리 기록, 재고 보류 건, 리뷰, 배송 사고 2개)을 모두 NULL로 비운 뒤 메시지·첨부부터 지우고 행을 지운다 (CL-80 A, CL-98 A). 가리키던 행의 행 버전과 수정 컬럼은 바꾸지 않는다',
 part='없음 (메시지·주문 상태 이력·주문 처리 기록·재고 보류 건·리뷰·배송 사고가 FK로 가리킴, MY-7 A)',
 keep='종료 일시 + 3년 (회원 28-11, 전자상거래법 시행령 6조 소비자 불만·분쟁 처리 기록, CL-80 A). 탈퇴 확정 때 내용을 분리 보관으로 옮김 (CL-81 A)',
 cols=[
 ('식별', [
  ('INQUIRY_ID', '1:1 문의 고유 식별 번호', 'Inquiry Unique Identifier', ID, 'N', '', 'PK', '메시지·주문 상태 이력·재고 보류 건·리뷰가 FK로 가리킨다 (CL-53 A).'),
  ('INQUIRY_NO', '문의 번호', 'Inquiry Number', 'VARCHAR(16)', 'N', '', 'UK, CK (형식)',
   '`Q` + 접수일 8자리 + `-` + 무작위 숫자 6자리 (CK `REGEXP_LIKE(INQUIRY_NO, \'^Q[0-9]{8}-[0-9]{6}$\', \'c\')`, CL-46 A). UK가 충돌하면 다시 만든다. '
   '재사용 금지 값이라 행을 지우기 전에 `SYS_RETIRED_KEY`(유형 `INQUIRY_NO`, 시스템 넘김)로 옮긴다. 예: `Q20261209-482913`.'),
  cd('INQUIRY_KIND_CD', '업무 구분 코드', 'Inquiry Kind Code', n=30, ck='CK (값 목록), CK (테이블 수준)',
     desc='처리 절차와 필수 칸이 다른 문의 4종 (CL-44 A): 일반, 권리침해 요청(대상 리뷰 필수, 리뷰 PM-143 A), A/S 접수(대상 주문 상품 또는 스타일 필수, 상품 PC-231 A), 개인정보 요구(요구 종류 필수, 법정 10일). 주제는 문의 유형 `INQUIRY_TYPE_CD`.'),
  ('INQUIRY_TYPE_CD', '문의 유형 코드', 'Inquiry Type Code', 'VARCHAR(30)', 'N', '', '',
   '공통코드 그룹 `INQUIRY_TYPE`의 중분류 코드 (CL-75 A). 대분류·처리 기한(영업일 수)·담당 팀(관리자 역할 코드)·고객 화면 노출은 그 값의 `ATTR`에서 읽는다. CHECK에 열거하지 않는다(관리자 화면에서 바꾸는 그룹). 예: `DELIVERY_ADDRESS_CHANGE`(배송 > 배송지 변경).'),
  fk('PARENT_INQUIRY_ID', '원래 문의 식별 번호', 'Parent Inquiry Identifier', 'CLM_INQUIRY', 'Y',
     desc='종료된 문의에 다시 물어 새로 만든 문의면 원래 문의 (CL-57 A). 재문의 기간 안의 후속 질문은 같은 문의에 메시지로 쓰므로 채우지 않는다.'),
 ]),
 ('접수', [
  cd('REQUEST_CHANNEL_CD', '접수 경로 코드', 'Request Channel Code', n=20, ck='CK (값 목록), CK (테이블 수준)',
     desc='고객 화면·전화·채팅·내부·이메일 (CL-47 A, CL-66 A). 주문 처리 기록 접수 경로 그룹(OC-205 A)을 재사용하고 이메일 `EMAIL`을 더한다(주문 넘김, 공유 그룹이라 소유 `SYS`, CM-3 B). 주문 그룹의 1:1 문의 `INQUIRY`는 문의 행 자신이라 쓰지 않는다(앱 검사, 값 행은 펼침).'),
  cd('SALES_CHANNEL_CD', '판매 채널 코드', 'Sales Channel Code', 'Y', n=20, ck='CK (값 목록), CK (테이블 수준)',
     desc='접수 경로가 고객 화면일 때만 필수, 아니면 NULL (CK, CL-47 A). 회원 `SALES_CHANNEL`(`PC`, `MOBILE_WEB`, `APP`, 선행 10) 재사용, 값 목록 CK를 함께 고친다(회원 가입 판매 채널).'),
  ts('RECEIVED_AT', '접수 일시', 'Received At', '고객 화면은 제출 시각, 전화·채팅은 상담 시작 시각(상담원이 입력). 처리 기한 계산의 기산 (CL-62 A).', null='N'),
  ('INQUIRY_TITLE_NM', '문의 제목', 'Inquiry Title', 'VARCHAR(67)', 'Y', '', '', '고객이 쓴 제목, 전화·채팅은 상담원이 적은 요지 (CL-66 A). 접수 때 필수(앱). ' + _ARC),
 ]),
 ('신청인', [
  fk('MEMBER_ID', '문의 회원 식별 번호', 'Inquiry Member Identifier', 'MBR_MEMBER', 'Y', extra='CK (테이블 수준)',
     desc='회원 문의면 필수. 비회원·내부 등록이면 NULL. 회원 문의는 연락처를 복사하지 않고 회원 계정 값을 읽는다 (CL-79 A, 주문 OC-227 B와 같음). 탈퇴 확정 때 NULL (CL-81 A). 계정 병합은 남는 계정 ID로 바꾼다 (회원 29-3, 회원 넘김).'),
  ('GUEST_APPLICANT_NM', '비회원 신청인 이름', 'Guest Applicant Name', 'VARCHAR(34)', 'Y', '', 'CK (테이블 수준)',
   '비회원 문의와 대리인 개인정보 요구의 대리인 이름 (CL-45 A, CL-79 A, CL-87 A). 이름은 평문 + 저장 암호화 (선행 5, C-72). ' + _ARC),
  ('GUEST_MOBILE_PHONE_NUMBER_ENC', '비회원 신청인 휴대폰 번호 암호문', 'Guest Applicant Mobile Phone Number Ciphertext', 'VARBINARY(49)', 'Y', '', 'CK (테이블 수준)',
   'AES-256-GCM (선행 5). 숫자만, 평문 최대 20바이트. 비회원이면 휴대폰·이메일 중 하나 이상 (CK). ' + _ARC),
  ('GUEST_MOBILE_PHONE_NUMBER_HASH', '비회원 신청인 휴대폰 번호 해시', 'Guest Applicant Mobile Phone Number Hash', 'BINARY(32)', 'Y', '', '',
   'HMAC-SHA256 (선행 5, 키 버전 `HASH_KEY_VER`). 비회원이 문의 번호 + 인증번호로 다시 볼 때 찾는다 (CL-45 A). 암호문과 같은 시점에 NULL.'),
  ('GUEST_EMAIL_ENC', '비회원 신청인 이메일 암호문', 'Guest Applicant Email Ciphertext', 'VARBINARY(283)', 'Y', '', 'CK (테이블 수준)', '평문 최대 254바이트 (회원 이메일과 같음). ' + _ARC),
  ('GUEST_EMAIL_HASH', '비회원 신청인 이메일 해시', 'Guest Applicant Email Hash', 'BINARY(32)', 'Y', '', '', '같은 방식.'),
  ('HASH_KEY_VER', '해시 키 버전', 'Hash Key Version', 'INT', 'Y', '', 'CK (테이블 수준)', '비회원 해시를 만든 HMAC 키 버전 (선행 5, 회원 C-25). 해시가 있으면 필수 (CK).'),
  cd('RESULT_NOTICE_CHANNEL_CD', '결과 통지 수단 코드', 'Result Notice Channel Code', 'Y', n=20, ck='CK (값 목록), CK (테이블 수준)',
     desc='비회원·대리인이 고른 답변·결과 통지 수단(문자·이메일, CL-79 A, CL-87 A). 고른 수단의 연락처가 있어야 한다 (CK). 회원 본인 문의는 NULL(회원 알림 설정을 따름)이고, 권리침해 요청이면 회원도 고르며(정보통신망법 44조의2 1항, CL-89 A, 접수 때 필수는 앱 검사) 연락처는 회원 계정 값을 읽고 복사하지 않는다. 권리침해 신청인 통지도 이 수단 (CL-83 A).'),
 ]),
 ('대상', [
  fk('ORDER_ID', '대상 주문 식별 번호', 'Target Order Identifier', 'ORD_ORDER', 'Y', extra='CK (테이블 수준)',
     desc='문의가 가리키는 주문 (CL-49 A, CL-50 A). 결제·운송장은 주문으로 따라간다. 비회원 주문은 주문번호 + 주문 조회 비밀번호를 확인한 뒤 채운다 (CL-45 A). 회원 문의면 그 회원의 주문인지 앱 검사 + 매일 검증 (CL-51 A).'),
  ('ORDER_ITEM_ID', '대상 주문 상품 식별 번호', 'Target Order Item Identifier', ID, 'Y', '', '복합 FK, CK (테이블 수준)',
   '(`ORDER_ID`, `ORDER_ITEM_ID`) → 주문 상품 UK (`ORDER_ID`, `ORDER_ITEM_ID`) (OC-305 A, CL-51 A). 채우면 주문도 필수 (CK, 복합 FK의 NULL 칸은 검사하지 않아서).'),
  ('CLAIM_ID', '대상 클레임 식별 번호', 'Target Claim Identifier', ID, 'Y', '', '복합 FK, CK (테이블 수준)',
   '(`CLAIM_ID`, `ORDER_ID`) → 클레임 새 UK (`CLAIM_ID`, `ORDER_ID`) (CL-51 A). 문의 쪽에만 두고 클레임은 문의를 가리키지 않는다 (CL-52 A). 상담원이 문의에서 클레임을 대리 접수하면 같은 트랜잭션에서 채운다 (클레임 CL-4 A). 채우면 주문도 필수 (CK).'),
  fk('STYLE_ID', '대상 스타일 식별 번호', 'Target Style Identifier', 'PRD_STYLE', 'Y',
     desc='주문 없는 상품 문의·A/S (CL-50 A). 상품 상세 공개 질문은 상품 Q&A `CLM_PRODUCT_QNA`.'),
  fk('REVIEW_ID', '대상 리뷰 식별 번호', 'Target Review Identifier', 'PRM_REVIEW', 'Y', extra='CK (테이블 수준)',
     desc='권리침해 요청이면 필수 (CK, CL-50 A, CL-83 A). 리뷰 `RIGHTS_REQUEST_INQUIRY_ID`가 이 문의를 가리킨다(리뷰 PM-143 A, 리뷰 넘김으로 FK).'),
 ]),
 ('상태', [
  cd('INQUIRY_STATUS_CD', '문의 상태 코드', 'Inquiry Status Code', n=20, ck='CK (값 목록), CK (테이블 수준)',
     desc='접수, 처리 중, 고객 답변 대기, 답변 완료, 종료, 철회 (CL-59 A). 전이표는 정책명세 부록. UPDATE 조건에 이전 상태(0행이면 거절, 배송 DC-174 A 방식). 바뀔 때마다 `SYS_STATUS_HIST` 1행 (CL-60 A, 시스템 넘김: 대상 유형 값).'),
  ts('STATUS_CHANGED_AT', '상태 변경 일시', 'Status Changed At', '마지막 상태 변경 시각.', null='N'),
  cd('CLOSE_REASON_CD', '종료 사유 코드', 'Close Reason Code', 'Y', n=30, ck='CK (값 목록), CK (테이블 수준)',
     desc='종료면 필수, 아니면 NULL (CK, CL-59 A). 답변 뒤 기간 경과·고객 무응답은 자동 종료 배치 (CL-64 A), 상담원 종료는 바로 끝난 전화·채팅 상담 포함 (CL-66 A).'),
 ]),
 ('담당·기한', [
  fk('ASSIGNED_ADMIN_USER_ID', '담당 상담원 관리자 식별 번호', 'Assigned Agent Administrator Identifier', 'SYS_ADMIN_USER', 'Y', extra='CK (테이블 수준)',
     desc='지금 맡은 상담원 (CL-61 A). 배정 전에는 NULL이고 문의 유형 `ATTR`의 담당 팀 대기 목록에 보인다. 재배정은 덮어쓰고 이전·이후 값은 데이터 변경 로그 (시스템 넘김: `DATA_CHANGE_TARGET`). ' + _ADM),
  ts('ASSIGNED_AT', '담당 배정 일시', 'Assigned At', '담당 상담원 ⇔ NOT NULL (CK). 재배정 때 고친다.', ck='CK (테이블 수준)'),
  ts('DUE_AT', '처리 기한 일시', 'Due At',
     '접수·고객 답변 시각 + 문의 유형 `ATTR` 영업일 수(시스템 영업일 달력 법정 영업일, SY-21) (CL-62 A). 개인정보 요구는 접수 + 정책값 `PRIVACY_REQUEST_LEGAL_DAYS`(10일, 달력일)가 우선 (CL-82 A). '
     '고객 답변 대기·답변 완료·종료·철회면 NULL (CK), 고객이 답하면 다시 계산. 유형 기한을 바꿔도 이미 계산한 값은 그대로.', ck='CK (테이블 수준)'),
 ]),
 ('처리 시각 캐시', [
  ts('FIRST_RESPONDED_AT', '첫 응답 일시', 'First Responded At', '첫 상담원 고객 공개 메시지 시각 (CL-63 A). 메시지를 넣는 트랜잭션이 채우고 매일 검증이 메시지와 대조.'),
  ts('ANSWERED_AT', '답변 완료 일시', 'Answered At', '마지막으로 답변 완료가 된 시각. 재문의 기간(`INQUIRY_REOPEN_PERIOD`) 기산 (CL-57 A, CL-63 A).'),
  ts('CLOSED_AT', '종료 일시', 'Closed At', '종료·철회 시각. 종료·철회 ⇔ NOT NULL (CK). 보유 기간 기산 (CL-80 A).', ck='CK (테이블 수준)'),
  ts('LAST_MESSAGE_AT', '마지막 메시지 일시', 'Last Message At', '고객 공개 메시지만 (CL-63 A). 상담원 목록 "고객이 마지막으로 쓴 지 오래된 순" 정렬.'),
  cd('LAST_MESSAGE_WRITER_TYPE_CD', '마지막 메시지 작성자 유형 코드', 'Last Message Writer Type Code', 'Y', n=20,
     desc='메시지 작성자 유형 그룹 재사용, 값 목록 CK를 함께 고친다(메시지 `WRITER_TYPE_CD`).'),
  rowver(),
 ]),
 ('만족도', [
  ('SATISFACTION_SCORE_VAL', '만족도 점수', 'Satisfaction Score Value', 'TINYINT', 'Y', '', 'CK (1~5)',
   '종료된 문의에 한 번만 (CL-58 A). 종료 뒤 정책값 `INQUIRY_SATISFACTION_PERIOD` 안에만 받는다(앱). 재문의로 다시 열려도 덮어쓰지 않는다.'),
  ('SATISFACTION_COMMENT_CN', '만족도 의견', 'Satisfaction Comment Content', 'VARCHAR(167)', 'Y', '', '', '선택 입력. ' + _ARC),
  ts('SATISFACTION_RATED_AT', '만족도 평가 일시', 'Satisfaction Rated At', '점수 ⇔ NOT NULL (CK).', ck='CK (테이블 수준)'),
 ]),
 ('상담 기록', [
  fk('EXTERNAL_VENDOR_ID', '외부 상담 업체 식별 번호', 'External Consultation Vendor Identifier', 'SYS_EXTERNAL_VENDOR', 'Y', extra='CK (테이블 수준)',
     desc='외부 상담 솔루션(카카오톡 상담 채널·채팅 솔루션)으로 받은 상담이면 그 업체 (CL-67 A). 외부 업체 유형에 상담 솔루션 값이 없어 시스템 넘김. 외부 상담 번호 ⇔ NOT NULL (CK).'),
  ('EXTERNAL_CONSULTATION_NO', '외부 상담 번호', 'External Consultation Number', 'VARCHAR(50)', 'Y', '', 'UK, CK (테이블 수준)',
   '솔루션의 상담 번호 (CL-67 A). 상담이 끝나면 대화 전문을 문의 메시지로 옮기고(업체 API, 3차), UK (업체, 외부 번호)가 두 번 옮기는 것을 막는다. 예: `KC-88231907`. [확인 필요: 상담 솔루션 계약]'),
  ('EXTERNAL_CALL_ID_VAL', '외부 통화 번호', 'External Call Identifier Value', 'VARCHAR(50)', 'Y', '', '',
   '전화 시스템의 통화(녹취) 번호 (CL-68 A). 녹취 파일은 전화 시스템에 두고 이 참조값만 둔다. 녹취 보관 기간을 문의 보관과 맞추는 것은 [확인 필요: 전화 시스템 계약]. 예: `CALL-20261209-0412`.'),
  ('DELIVERY_REPORT_JSON', '배송 미수령·훼손 신고 내역', 'Delivery Shortage or Damage Report JSON', 'JSON', 'Y', '', '',
   '[{주문 상품 ID, 신고 구분(`SHORTAGE` 미수령·`DAMAGE` 훼손), 신고 수량}] (CL-70 A, 배송 DC-73 B). 신고 일시는 접수 일시. 주문 상품이 이 문의 주문의 것인지는 앱 검사 + 매일 검증. '
   '확정 결과는 배송 운송장 상품이 갖는다. 예: `[{"orderItemId":3,"kind":"SHORTAGE","qty":1},{"orderItemId":4,"kind":"DAMAGE","qty":1}]`. ' + _ARC),
 ]),
 ('개인정보 요구', [
  cd('PRIVACY_REQUEST_TYPE_CD', '개인정보 요구 종류 코드', 'Privacy Request Type Code', 'Y', n=30, ck='CK (값 목록), CK (테이블 수준)',
     desc='업무 구분이 개인정보 요구면 필수, 아니면 NULL (CK, CL-82 A). 열람·정정·삭제·처리정지·동의 철회 (개인정보 보호법 35~37조)와 전송(35조의2, 3차 값, CL-90 A). 실제 조치는 각 도메인 화면에서 하고 문의에 시스템 메시지 (CL-69 A).'),
  cd('REQUESTER_TYPE_CD', '요구자 구분 코드', 'Requester Type Code', 'Y', n=30, ck='CK (값 목록), CK (테이블 수준)',
     desc='개인정보 요구를 누가 했는지: 본인·법정대리인·위임 대리인 (개인정보 보호법 38조 1항, 시행령 45조, CL-87 A). 개인정보 요구면 필수, 아니면 NULL (CK). '
          '대리인이면 이름·연락처는 신청인 칸(비회원 신청인 칸을 대리인 칸으로 씀)에, 정보주체 회원은 `MEMBER_ID`에 둔다. 위임 대리인은 위임장, 법정대리인은 가족관계 증빙 첨부가 필수(앱 검사 + 매일 검증, 시행령 45조 2항·46조). '
          '본인이면 로그인·본인인증만 하고 다른 증빙은 요구하지 않는다 (표준 개인정보 보호지침 34조).'),
  yn('OBJECTION_YN', '이의제기 여부', 'Objection Yes or No', 'N',
     '회사가 일부 제한·연기·거절한 개인정보 요구에 정보주체가 낸 이의면 Y (개인정보 보호법 38조 5항, CL-88 A). Y면 개인정보 요구이고 원래 요구 문의 `PARENT_INQUIRY_ID`가 필수 (CK). '
     '원래 문의의 처리 결과가 일부 제한·연기·거절인지는 앱 검사. 다시 법정 10일 기한을 센다.', ck='CK (Y/N), CK (테이블 수준)'),
  cd('PRIVACY_RESULT_CD', '개인정보 요구 처리 결과 코드', 'Privacy Request Result Code', 'Y', n=30, ck='CK (값 목록), CK (테이블 수준)',
     desc='수용·일부 제한·연기·거절 (시행령 41조 5항·42조 2항·43조 3항·44조 2항, CL-86 A). 결과를 알린 때 채우고 결과 통지 일시 ⇔ NOT NULL (CK). 개인정보 요구에만 (CK). '
          '연기한 뒤 최종 결과가 나오면 덮어쓰고, 바뀐 이력은 범용 상태 이력·문의 시스템 메시지에 남는다. 10일 안에 결과가 없으면 기한 감시(CL-65 A)가 알리고 매일 검증이 찾는다.'),
  ('PRIVACY_RESULT_REASON_CN', '제한·연기·거절 사유', 'Privacy Request Limitation, Deferral or Refusal Reason', 'VARCHAR(334)', 'Y', '', 'CK (테이블 수준)',
   '처리 결과가 일부 제한·연기·거절이면 필수, 수용이면 NULL (CK, 시행령 42조, 법 37조 4항, CL-86 A). 결과 통지에 사유와 이의제기 방법(문의 화면 링크)을 함께 보낸다 (CL-88 A). '
   '연기 뒤 최종 결과가 이 칸을 덮어써도 연기 때 보낸 통지 문구는 문의 시스템 메시지에 남는다 (반영 해석). 옛 이름 `PRIVACY_DEFER_REASON_CN` (CL-82 A).'),
  ts('PRIVACY_RESULT_NOTIFIED_AT', '처리 결과 통지 일시', 'Privacy Request Result Notified At', '처리 결과를 정보주체(대리인이면 대리인)에게 알린 시각 (CL-86 A). 결과 ⇔ NOT NULL (CK). 연기 통지 뒤 최종 결과면 최종 통지 시각으로 덮어쓴다.', ck='CK (테이블 수준)'),
  ts('PRIVACY_DEFER_NOTIFIED_AT', '연기 통지 일시', 'Privacy Deferral Notified At', '열람을 연기한다고 처음 알린 시각 (시행령 42조 2항, CL-82 A). 최종 결과가 나와도 지우지 않아 10일 안에 연기를 알렸는지 남는다 (CL-86 A). 개인정보 요구에만 (CK).', ck='CK (테이블 수준)'),
 ]),
 ('권리침해 조치', [
  cd('RIGHTS_ACTION_CD', '권리침해 조치 결과 코드', 'Rights Infringement Action Code', 'Y', n=20, ck='CK (값 목록), CK (테이블 수준)',
     desc='삭제·임시조치·조치 안 함 (CL-83 A). 업무 구분이 권리침해일 때만 채운다 (CK). 리뷰 쪽 처리는 리뷰 PM-143 A·PM-144 A 그대로.'),
  ts('RIGHTS_ACTION_AT', '권리침해 조치 일시', 'Rights Infringement Action At', '조치 결과 ⇔ NOT NULL (CK).', ck='CK (테이블 수준)'),
  ts('APPLICANT_NOTIFIED_AT', '신청인 통지 일시', 'Applicant Notified At',
     '조치 결과를 신청인에게 알린 시각 (정보통신망법 44조의2 2항, CL-83 A). 결과 통지 수단(비회원) 또는 회원 알림으로 보내고 알림 결과 반영이 채운다(알림 넘김). 매일 검증이 조치 뒤 통지 누락을 찾는다.'),
 ]),
 ('악성 문의', [
  yn('ABUSIVE_YN', '악성 문의 여부', 'Abusive Inquiry Yes or No', 'N',
     'Y면 상담원 기한 감시에서 빼고 담당 팀장에게 넘긴다 (CL-84 A). 회원 제재는 회원 도메인 제재(사유 `ABUSIVE_INQUIRY`)로 따로 걸고 메모에 문의 번호. 폭언이면 상담원이 대화를 끝낼 수 있다(산업안전보건법 41조).', ck='CK (Y/N), CK (테이블 수준)'),
  cd('ABUSIVE_REASON_CD', '악성 사유 코드', 'Abusive Reason Code', 'Y', n=20, ck='CK (값 목록), CK (테이블 수준)', desc='욕설·폭언, 반복, 허위, 스팸. 악성 Y ⇔ NOT NULL (CK).'),
  fk('ABUSIVE_MARKED_BY_ADMIN_USER_ID', '악성 표시 관리자 식별 번호', 'Abusive Marked By Administrator Identifier', 'SYS_ADMIN_USER', 'Y', extra='CK (테이블 수준)', desc='악성 Y ⇔ NOT NULL (CK). ' + _ADM),
  ts('ABUSIVE_MARKED_AT', '악성 표시 일시', 'Abusive Marked At', '악성 Y ⇔ NOT NULL (CK).', ck='CK (테이블 수준)'),
 ]),
 ('보관', [
  ts('PII_ARCHIVED_AT', '탈퇴 분리 보관 일시', 'Personal Information Archived At',
     '탈퇴 확정 트랜잭션이 내용을 `SYS_PII_ARCHIVE`로 옮긴 시각 (CL-81 A, 반영 때 더한 컬럼: 회원 ID가 비어도 신청인 CHECK가 막지 않게 하는 표시).'),
 ]),
 ],
 idx=['UK `UK_CLM_INQUIRY_INQUIRY_NO` (`INQUIRY_NO`) (재사용 금지, CL-46 A)',
      'UK `UK_CLM_INQUIRY_EXTERNAL_CONSULTATION` (`EXTERNAL_VENDOR_ID`, `EXTERNAL_CONSULTATION_NO`) (같은 외부 상담 두 번 옮기기 방지, CL-67 A, 원래 이름 `UK_CLM_INQUIRY_EXTERNAL_VENDOR_ID_EXTERNAL_CONSULTATION_NO`)',
      'FK `FK_CLM_INQUIRY_ORDER_ITEM` (`ORDER_ID`, `ORDER_ITEM_ID`) → `ORD_ORDER_ITEM` (`ORDER_ID`, `ORDER_ITEM_ID`) UK (복합 FK, OC-305 A, CL-51 A)',
      'FK `FK_CLM_INQUIRY_CLAIM` (`CLAIM_ID`, `ORDER_ID`) → `CLM_CLAIM` (`CLAIM_ID`, `ORDER_ID`) UK (복합 FK, CL-51 A)',
      'IX `IX_CLM_INQUIRY_STATUS_DUE` (`INQUIRY_STATUS_CD`, `DUE_AT`) (기한 감시, CL-65 A)',
      'IX `IX_CLM_INQUIRY_ASSIGNED_STATUS` (`ASSIGNED_ADMIN_USER_ID`, `INQUIRY_STATUS_CD`, `LAST_MESSAGE_AT`) (상담원 목록, CL-63 A)',
      'IX `IX_CLM_INQUIRY_TYPE_STATUS` (`INQUIRY_TYPE_CD`, `INQUIRY_STATUS_CD`, `RECEIVED_AT`) (팀 대기 목록)',
      'IX `IX_CLM_INQUIRY_MEMBER_ID` (`MEMBER_ID`, FK, 내 문의·탈퇴·병합)', 'IX `IX_CLM_INQUIRY_ORDER_ITEM` (`ORDER_ID`, `ORDER_ITEM_ID`) (복합 FK)', 'IX `IX_CLM_INQUIRY_CLAIM` (`CLAIM_ID`, `ORDER_ID`) (복합 FK, 클레임 화면)',
      'IX `IX_CLM_INQUIRY_STYLE_ID` (`STYLE_ID`, FK)', 'IX `IX_CLM_INQUIRY_REVIEW_ID` (`REVIEW_ID`, FK)', 'IX `IX_CLM_INQUIRY_PARENT_INQUIRY_ID` (`PARENT_INQUIRY_ID`, FK)',
      'IX `IX_CLM_INQUIRY_GUEST_PHONE` (`GUEST_MOBILE_PHONE_NUMBER_HASH`) (비회원 다시 보기, 원래 이름 `IX_CLM_INQUIRY_GUEST_MOBILE_PHONE_NUMBER_HASH`)', 'IX `IX_CLM_INQUIRY_GUEST_EMAIL_HASH` (`GUEST_EMAIL_HASH`)',
      'IX `IX_CLM_INQUIRY_CLOSED_AT` (`CLOSED_AT`) (자동 종료·파기 배치)', 'IX `IX_CLM_INQUIRY_PII_RETENTION_END_DT` (`PII_RETENTION_END_DT`) (파기 배치)',
      'IX `IX_CLM_INQUIRY_ASSIGNED_ADMIN_USER_ID` (`ASSIGNED_ADMIN_USER_ID`, FK)', 'IX `IX_CLM_INQUIRY_ABUSIVE_ADMIN` (`ABUSIVE_MARKED_BY_ADMIN_USER_ID`, FK, 원래 이름 `IX_CLM_INQUIRY_ABUSIVE_MARKED_BY_ADMIN_USER_ID`)',
      'IX `IX_CLM_INQUIRY_EXTERNAL_VENDOR_ID` (`EXTERNAL_VENDOR_ID`, FK)'],
 check=['`(REQUEST_CHANNEL_CD = \'CUSTOMER_SCREEN\') = (SALES_CHANNEL_CD IS NOT NULL)` (CL-47 A)',
        '`MEMBER_ID IS NULL OR COALESCE(REQUESTER_TYPE_CD, \'SELF\') <> \'SELF\' OR (GUEST_APPLICANT_NM IS NULL AND GUEST_MOBILE_PHONE_NUMBER_ENC IS NULL AND GUEST_EMAIL_ENC IS NULL)` (회원 본인 문의는 신청인 칸 없음, 대리인 요구면 대리인 칸, CL-79 A, CL-87 A)',
        '`MEMBER_ID IS NULL OR RESULT_NOTICE_CHANNEL_CD IS NULL OR INQUIRY_KIND_CD = \'RIGHTS_INFRINGEMENT\' OR COALESCE(REQUESTER_TYPE_CD, \'SELF\') <> \'SELF\'` (회원은 권리침해 요청·대리인 요구일 때만 통지 수단, CL-89 A, CL-87 A)',
        '`(MEMBER_ID IS NOT NULL AND COALESCE(REQUESTER_TYPE_CD, \'SELF\') = \'SELF\') OR REQUEST_CHANNEL_CD = \'INTERNAL\' OR PII_ARCHIVED_AT IS NOT NULL OR PII_PURGED_AT IS NOT NULL OR (GUEST_APPLICANT_NM IS NOT NULL AND (GUEST_MOBILE_PHONE_NUMBER_ENC IS NOT NULL OR GUEST_EMAIL_ENC IS NOT NULL))` '
        '(비회원·대리인은 이름과 연락처 하나 이상, 내부 등록·분리 보관·파기 뒤는 예외, CL-79 A, CL-87 A, 반영 해석)',
        '`(GUEST_MOBILE_PHONE_NUMBER_HASH IS NULL AND GUEST_EMAIL_HASH IS NULL) = (HASH_KEY_VER IS NULL)` (선행 5)',
        '`RESULT_NOTICE_CHANNEL_CD IS NULL OR (MEMBER_ID IS NOT NULL AND COALESCE(REQUESTER_TYPE_CD, \'SELF\') = \'SELF\') OR (RESULT_NOTICE_CHANNEL_CD = \'SMS\' AND GUEST_MOBILE_PHONE_NUMBER_ENC IS NOT NULL) OR (RESULT_NOTICE_CHANNEL_CD = \'EMAIL\' AND GUEST_EMAIL_ENC IS NOT NULL)` (고른 수단의 연락처, 회원 본인은 계정 연락처를 읽음, CL-79 A, CL-89 A)',
        '`(ORDER_ITEM_ID IS NULL AND CLAIM_ID IS NULL) OR ORDER_ID IS NOT NULL` (복합 FK의 NULL 칸, CL-51 A)',
        '`INQUIRY_KIND_CD <> \'RIGHTS_INFRINGEMENT\' OR REVIEW_ID IS NOT NULL` (CL-83 A)',
        '`INQUIRY_KIND_CD <> \'AFTER_SERVICE\' OR ORDER_ITEM_ID IS NOT NULL OR STYLE_ID IS NOT NULL` (CL-50 A)',
        '`(INQUIRY_KIND_CD = \'PRIVACY_REQUEST\') = (PRIVACY_REQUEST_TYPE_CD IS NOT NULL)`이고 `(INQUIRY_KIND_CD = \'PRIVACY_REQUEST\') = (REQUESTER_TYPE_CD IS NOT NULL)` (CL-82 A, CL-87 A)',
        '`(PRIVACY_RESULT_CD IS NULL) = (PRIVACY_RESULT_NOTIFIED_AT IS NULL)`이고 `PRIVACY_RESULT_CD IS NULL OR INQUIRY_KIND_CD = \'PRIVACY_REQUEST\'`이고 `(PRIVACY_RESULT_CD IS NOT NULL AND PRIVACY_RESULT_CD <> \'ACCEPTED\') = (PRIVACY_RESULT_REASON_CN IS NOT NULL)` (CL-86 A)',
        '`PRIVACY_DEFER_NOTIFIED_AT IS NULL OR INQUIRY_KIND_CD = \'PRIVACY_REQUEST\'` (CL-82 A, CL-86 A)',
        '`OBJECTION_YN = \'N\' OR (INQUIRY_KIND_CD = \'PRIVACY_REQUEST\' AND PARENT_INQUIRY_ID IS NOT NULL)` (CL-88 A)',
        '`(RIGHTS_ACTION_CD IS NULL) = (RIGHTS_ACTION_AT IS NULL)`이고 `RIGHTS_ACTION_CD IS NULL OR INQUIRY_KIND_CD = \'RIGHTS_INFRINGEMENT\'` (CL-83 A)',
        '`(INQUIRY_STATUS_CD = \'CLOSED\') = (CLOSE_REASON_CD IS NOT NULL)`이고 `(INQUIRY_STATUS_CD IN (\'CLOSED\', \'WITHDRAWN\')) = (CLOSED_AT IS NOT NULL)` (CL-59 A)',
        '`DUE_AT IS NULL OR INQUIRY_STATUS_CD IN (\'RECEIVED\', \'IN_PROGRESS\')` (고객 답변 대기·끝난 상태면 기한 없음, CL-62 A)',
        '`(ASSIGNED_ADMIN_USER_ID IS NULL) = (ASSIGNED_AT IS NULL)` (CL-61 A)',
        '`(SATISFACTION_SCORE_VAL IS NULL) = (SATISFACTION_RATED_AT IS NULL)`이고 `SATISFACTION_SCORE_VAL IS NULL OR CLOSED_AT IS NOT NULL` (CL-58 A)',
        '`(EXTERNAL_VENDOR_ID IS NULL) = (EXTERNAL_CONSULTATION_NO IS NULL)` (CL-67 A)',
        '`(ABUSIVE_YN = \'Y\') = (ABUSIVE_REASON_CD IS NOT NULL)`이고 `(ABUSIVE_YN = \'Y\') = (ABUSIVE_MARKED_BY_ADMIN_USER_ID IS NOT NULL)`이고 `(ABUSIVE_YN = \'Y\') = (ABUSIVE_MARKED_AT IS NOT NULL)` (CL-84 A)'])

# =========================================================== 2. 문의 메시지
table(t='CLM_INQUIRY_MESSAGE', ko='문의 메시지', en='Inquiry Message',
 desc='1:1 문의에서 오간 글 1개 = 1행 (CL-54 A). 첫 질문도 메시지 1행. 고객·상담원·시스템이 쓰고, 상담원 내부 메모는 고객 공개 N (CL-55 A). 보낸 메시지는 고치지 않고 정정 메시지를 새로 단다. 오발송은 고객 화면에서만 숨긴다 (CL-56 A). '
      '전화·채팅 요지와 외부 상담 전문, 대리 처리 안내도 메시지 (CL-66 A, CL-67 A, CL-69 A). 예: 12-09 10:00 고객 질문, 14:20 상담원 21번 답변, 12-10 09:05 고객 추가 질문.',
 basis='CL-54 A~CL-57 A, CL-66 A, CL-67 A, CL-69 A, CL-80 A, CL-81 A',
 pk='대리 PK `INQUIRY_MESSAGE_ID` `AUTO_INCREMENT` (MY-1 A). 순서는 ID 순',
 delete='물리 삭제하지 않는다. 보관 기한·탈퇴 때 본문만 NULL (CL-80 A, CL-81 A). 문의 행을 지울 때(가리키는 행이 없을 때) 첨부부터 함께 지운다',
 part='없음 (첨부가 FK로 가리킴)', keep='문의와 같이 (종료 + 3년)',
 cols=[
 ('식별', [
  ('INQUIRY_MESSAGE_ID', '문의 메시지 고유 식별 번호', 'Inquiry Message Unique Identifier', ID, 'N', '', 'PK', '첨부가 FK로 가리킨다.'),
  fk('INQUIRY_ID', '1:1 문의 식별 번호', 'Inquiry Identifier', 'CLM_INQUIRY'),
 ]),
 ('작성자', [
  cd('WRITER_TYPE_CD', '작성자 유형 코드', 'Writer Type Code', n=20, ck='CK (값 목록), CK (테이블 수준)',
     desc='고객·상담원·시스템 (CL-55 A). 행위자 시스템 컬럼(선행 8)과 따로 "누구의 말인지"를 화면에 보인다. 상태 변경·클레임 접수·대리 처리 안내는 시스템 (CL-69 A).'),
  fk('AGENT_ADMIN_USER_ID', '작성 상담원 관리자 식별 번호', 'Writer Agent Administrator Identifier', 'SYS_ADMIN_USER', 'Y', extra='CK (테이블 수준)', desc='상담원 ⇔ NOT NULL (CK). ' + _ADM),
  yn('CUSTOMER_VISIBLE_YN', '고객 공개 여부', 'Customer Visible Yes or No', 'Y',
     'N이면 내부 메모 (CL-55 A). 고객 메시지는 언제나 Y (CK). 고객 화면 조회는 언제나 Y 조건을 붙인다(공통 조회 조건 + 자동 테스트).', ck='CK (Y/N), CK (테이블 수준)'),
 ]),
 ('본문', [
  ('MESSAGE_BODY_CN', '메시지 본문', 'Message Body Content', 'TEXT', 'Y', '', '',
   '보낸 뒤 고치지 않는다 (CL-56 A). 작성 때 필수(앱). 전화·채팅 요지, 외부 상담 전문(CL-67 A)도 여기. ' + _ARC),
  ts('SENT_AT', '보낸 일시', 'Sent At', 'NULL이면 상담원 임시 저장이고 그때만 고칠 수 있다 (CL-56 A). 고객·시스템 메시지는 언제나 NOT NULL (CK). 보내면 문의 캐시(마지막 메시지·첫 응답)를 같은 트랜잭션에서 고친다 (CL-63 A).', ck='CK (테이블 수준)'),
 ]),
 ('고객 화면 숨김', [
  ts('HIDDEN_AT', '숨김 일시', 'Hidden At', '잘못 보낸 메시지(다른 고객 정보 등)나 고객이 가림을 요청한 개인정보 메시지를 고객 화면에서 숨긴 시각 (CL-56 A). 행은 남는다. 숨김 3칸은 함께 채운다 (CK).', ck='CK (테이블 수준)'),
  fk('HIDDEN_BY_ADMIN_USER_ID', '숨김 처리 관리자 식별 번호', 'Hidden By Administrator Identifier', 'SYS_ADMIN_USER', 'Y', extra='CK (테이블 수준)', desc=_ADM),
  ('HIDDEN_REASON_CN', '숨김 사유', 'Hidden Reason Content', 'VARCHAR(167)', 'Y', '', 'CK (테이블 수준)', '예: 다른 고객 주문번호 오발송.'),
 ]),
 ],
 idx=['IX `IX_CLM_INQUIRY_MESSAGE_INQUIRY_ID` (`INQUIRY_ID`, FK, 대화 순서)', 'IX `IX_CLM_INQUIRY_MESSAGE_AGENT_ADMIN_USER_ID` (`AGENT_ADMIN_USER_ID`, FK, 상담원 실적)',
      'IX `IX_CLM_INQUIRY_MESSAGE_HIDDEN_BY_ADMIN_USER_ID` (`HIDDEN_BY_ADMIN_USER_ID`, FK)'],
 check=['`(WRITER_TYPE_CD = \'AGENT\') = (AGENT_ADMIN_USER_ID IS NOT NULL)` (CL-55 A)',
        '`WRITER_TYPE_CD <> \'CUSTOMER\' OR CUSTOMER_VISIBLE_YN = \'Y\'` (CL-55 A)',
        '`WRITER_TYPE_CD = \'AGENT\' OR SENT_AT IS NOT NULL` (임시 저장은 상담원만, CL-56 A)',
        '`(HIDDEN_AT IS NULL) = (HIDDEN_BY_ADMIN_USER_ID IS NULL)`이고 `(HIDDEN_AT IS NULL) = (HIDDEN_REASON_CN IS NULL)` (CL-56 A)'])

# =========================================================== 3. 문의 첨부
table(t='CLM_INQUIRY_ATTACHMENT', ko='문의 첨부 파일', en='Inquiry Attachment',
 desc='문의 메시지에 붙은 파일 1개 = 1행 (CL-71 A, 선행 6-2). 메시지당 정책값 `INQUIRY_ATTACHMENT_MAX_CNT`(5개)·파일당 `INQUIRY_ATTACHMENT_MAX_SIZE`(10MB), JPG·PNG·HEIC·PDF만, 동영상 없음 (CL-72 A). '
      '민감 증빙(위임장·가족관계증명서·신분증 사본)은 열람 권한 상담원만 열고 열면 개인정보 접속 기록, 문의 종료 + 정책값 30일 뒤 파일 삭제 (CL-73 A). 검사 통과 전에는 상담원 화면에서 열리지 않는다 (CL-74 A). 상품 Q&A는 첨부를 받지 않는다. '
      '예: 회원 1의 젖은 코트 사진 2장, 유족이 올린 가족관계증명서 PDF.',
 basis='선행 6-2, 회원 C-151 A·39-3, CL-71 A~CL-74 A, CL-80 A, CL-81 A',
 pk='대리 PK `INQUIRY_ATTACHMENT_ID` `AUTO_INCREMENT` (MY-1 A)',
 delete='파일은 삭제 예정 일시가 지나면 일 배치가 지우고 경로를 비우며 파일 삭제 일시를 채운다. 행과 "무엇을 확인했는지"는 문의 보관 기간 동안 남긴다 (CL-73 A). 문의 행을 지울 때 함께 지운다',
 part='없음', keep='일반 첨부는 문의와 같이(종료 + 3년), 민감 증빙 파일은 문의 종료 + 정책값 `INQUIRY_SENSITIVE_EVIDENCE_RETENTION`(30일) (CL-73 A)',
 cols=[
 ('식별', [
  ('INQUIRY_ATTACHMENT_ID', '문의 첨부 파일 고유 식별 번호', 'Inquiry Attachment Unique Identifier', ID, 'N', '', 'PK', ''),
  fk('INQUIRY_MESSAGE_ID', '문의 메시지 식별 번호', 'Inquiry Message Identifier', 'CLM_INQUIRY_MESSAGE'),
 ]),
 ('파일', [
  ('FILE_PATH_VAL', '파일 경로', 'File Path Value', 'VARCHAR(500)', 'Y', '', 'CK (테이블 수준)', '스토리지 경로만 저장 (리뷰 미디어와 같은 방식). 파일을 지우면 NULL (파일 삭제 일시 ⇔ NULL, CK).'),
  ('ORIGINAL_FILE_NM', '원본 파일 이름', 'Original File Name', 'VARCHAR(85)', 'Y', '', '', '고객이 올린 파일 이름. 이름에 개인정보가 들 수 있어 파일을 지우거나 탈퇴 분리 보관 때 NULL (CL-81 A).'),
  ('FILE_SIZE_BYTE_CNT', '파일 크기 (바이트)', 'File Size in Bytes', 'BIGINT', 'N', '', 'CK (1 이상)', '0 초과 CHECK만. 파일당 한도는 정책값 앱 검사 (CL-72 A).'),
  cd('FILE_FORMAT_CD', '파일 형식 코드', 'File Format Code', n=10, desc='JPG·PNG·HEIC·PDF (CL-72 A). 확장자가 아니라 파일 내용으로 판정(검사 단계).'),
  ('FILE_SHA256_HASH', '파일 SHA-256 해시', 'File SHA-256 Hash', 'BINARY(32)', 'N', '', '', '같은 파일 재업로드 확인·위변조 확인.'),
 ]),
 ('민감 증빙', [
  yn('SENSITIVE_EVIDENCE_YN', '민감 증빙 여부', 'Sensitive Evidence Yes or No', 'N',
     'Y면 권한 (메뉴 `CLM_INQUIRY`, 동작 `PII_UNMASK`)이 있는 관리자(개인정보 보호 담당·최고 관리자, 관리자 AD-31 A)만 열고, 열 때마다 개인정보 접속 기록 `SYS_PII_ACCESS_LOG` (사유 `CUSTOMER_INQUIRY`) (CL-73 A).', ck='CK (Y/N), CK (테이블 수준)'),
  cd('EVIDENCE_KIND_CD', '증빙 종류 코드', 'Evidence Kind Code', 'Y', n=30, ck='CK (값 목록), CK (테이블 수준)',
     desc='위임장·가족관계증명서·신분증 사본·기타 (CL-73 A, 회원 C-151 A 대리 탈퇴·사망 탈퇴). 민감 증빙 Y ⇔ NOT NULL (CK). 주민등록번호 뒷자리가 보이는 파일은 받지 않고 가리게 한다(개인정보 보호법 24조의2, 검사 단계).'),
 ]),
 ('검사', [
  cd('SCAN_STATUS_CD', '파일 검사 상태 코드', 'File Scan Status Code', n=20, ck='CK (값 목록), CK (테이블 수준)',
     desc='검사 대기(기본)·통과·차단 (CL-74 A). 업로드 뒤 악성 파일 검사(외부 검사 서비스, [확인 필요: 검사 업체])와 이미지 다시 인코딩(위치 정보 EXIF 삭제). 통과 전에는 상담원 화면에서 열리지 않고, 차단이면 고객에게 다시 올려 달라고 안내.'),
  ts('SCANNED_AT', '검사 일시', 'Scanned At', '대기가 아니면 필수 (CK).', ck='CK (테이블 수준)'),
 ]),
 ('파일 삭제', [
  ts('FILE_DELETE_DUE_AT', '파일 삭제 예정 일시', 'File Delete Due At',
     '민감 증빙은 문의 종료 + `INQUIRY_SENSITIVE_EVIDENCE_RETENTION`(30일), 차단 파일은 차단 즉시, 일반 첨부는 문의 파기 배치와 같은 시점 (CL-73 A, CL-80 A). 종료·파기 트랜잭션이 채운다.'),
  ts('FILE_DELETED_AT', '파일 삭제 일시', 'File Deleted At', '일 배치가 파일을 지운 시각. 경로 NULL ⇔ NOT NULL (CK).', ck='CK (테이블 수준)'),
 ]),
 ],
 idx=['IX `IX_CLM_INQUIRY_ATTACHMENT_INQUIRY_MESSAGE_ID` (`INQUIRY_MESSAGE_ID`, FK)', 'IX `IX_CLM_INQUIRY_ATTACHMENT_FILE_DELETE_DUE_AT` (`FILE_DELETE_DUE_AT`) (파일 정리 배치)',
      'IX `IX_CLM_INQUIRY_ATTACHMENT_SCAN` (`SCAN_STATUS_CD`, `CREATED_AT`) (검사 대기열)'],
 check=['`(SENSITIVE_EVIDENCE_YN = \'Y\') = (EVIDENCE_KIND_CD IS NOT NULL)` (CL-73 A)',
        '`(SCAN_STATUS_CD = \'PENDING\') = (SCANNED_AT IS NULL)` (CL-74 A)',
        '`(FILE_PATH_VAL IS NULL) = (FILE_DELETED_AT IS NOT NULL)` (CL-73 A)'])

# =========================================================== 4. 상품 Q&A
table(t='CLM_PRODUCT_QNA', ko='상품 Q&A', en='Product Q&A', pii=True,
 desc='상품 상세에 공개로 보이는 질문 1건 = 1행, 답변도 같은 행 (CL-43 A, CL-48 A). 회원만 쓰고 기본은 공개, 작성자가 비밀글을 고른다. 작성자는 닉네임(회원 37-2 B), 구매 여부는 작성 때 계산한 사본. '
      '상태 칸 없이 답변 일시 유무와 관리자 숨김 칸 (CL-59 A). 첨부는 받지 않는다 (CL-71 A). 예: 회원 3의 니트 `MS26KNT002` "세탁기 돌려도 되나요?"(공개, 구매), 답변 "울 코스 단독 세탁 권장".',
 basis='회원 28-11·37-2 B, 선행 7, CL-43 A, CL-48 A, CL-59 A, CL-80 A, CL-81 A, CL-85 A',
 pk='대리 PK `PRODUCT_QNA_ID` `AUTO_INCREMENT` (MY-1 A)',
 delete='보관 기한이 지나면 파기 배치가 질문·답변을 비우고(노출에서 빠짐), 같은 배치가 행을 지운다(가리키는 테이블 없음). 작성자 삭제 요청은 관리자 숨김으로 처리(반영 해석)',
 part='없음', keep='마지막 답변 일시(답변이 없으면 작성 일시) + 3년 (회원 28-11, CL-80 A). 탈퇴 확정 때 질문·답변을 분리 보관으로 옮기고 노출에서 뺌 (CL-81 A)',
 cols=[
 ('식별', [
  ('PRODUCT_QNA_ID', '상품 Q&A 고유 식별 번호', 'Product Q&A Unique Identifier', ID, 'N', '', 'PK', '고객 화면에서 번호로 부르지 않아 업무 키가 없다 (CL-46 A).'),
  fk('STYLE_ID', '스타일 식별 번호', 'Style Identifier', 'PRD_STYLE', extra='복합 FK', desc='질문한 상품 (CL-48 A). 상품 상세 Q&A 탭이 이 값으로 찾는다.'),
  ('STYLE_COLOR_ID', '질문한 스타일 컬러 식별 번호', 'Asked Style Color Identifier', ID, 'Y', '', '복합 FK', '선택. (`STYLE_ID`, `STYLE_COLOR_ID`) → 상품 스타일 컬러 UK (상품 PC-266 A, CL-48 A).'),
  fk('SKU_ID', '질문한 SKU 식별 번호', 'Asked SKU Identifier', 'PRD_SKU', 'Y', desc='선택(사이즈를 골랐을 때). 스타일 소속은 앱 검사 + 매일 검증.'),
  fk('MEMBER_ID', '작성 회원 식별 번호', 'Writer Member Identifier', 'MBR_MEMBER', 'Y', extra='CK (테이블 수준)',
     desc='회원만 작성 (CL-48 A). 작성 때 회원 `INQUIRY_RESTRICTED_YN` 제재 확인(앱). 탈퇴 확정 때 NULL (CL-81 A, 반영 해석). 계정 병합은 남는 계정 ID로 (회원 넘김).'),
 ]),
 ('질문', [
  ('QUESTION_BODY_CN', '질문 본문', 'Question Body Content', 'VARCHAR(1000)', 'Y', '', 'CK (테이블 수준)',
   '작성 때 필수(앱). 탈퇴 분리 보관·파기 뒤에만 NULL (CK). 작성자는 답변 전에만 고칠 수 있다(반영 해석).'),
  yn('SECRET_YN', '비밀글 여부', 'Secret Yes or No', 'N', 'Y면 작성자와 상담원만 본다 (CL-48 A). 키·몸무게 같은 정보를 적는 질문.'),
  yn('PURCHASED_YN', '구매 여부 (작성 당시 사본)', 'Purchased Yes or No Snapshot', 'N', '작성 때 그 회원의 이 스타일 주문 상품(배송 완료 이상)이 있으면 Y (CL-48 A). "구매 고객" 배지.'),
 ]),
 ('답변', [
  ('ANSWER_BODY_CN', '답변 본문', 'Answer Body Content', 'TEXT', 'Y', '', 'CK (테이블 수준)', '"판매자 답변" 표시로 보인다 (CL-48 A). 답변 3칸은 함께 채운다 (CK). 고칠 수 있고 덮어쓴다(공개 게시물, 반영 해석).'),
  fk('ANSWER_ADMIN_USER_ID', '답변 상담원 관리자 식별 번호', 'Answer Agent Administrator Identifier', 'SYS_ADMIN_USER', 'Y', extra='CK (테이블 수준)', desc=_ADM),
  ts('ANSWERED_AT', '답변 일시', 'Answered At', '처음 답변한 시각 (CL-59 A, 상태 칸 대신). 보유 기간 기산 (CL-80 A).', ck='CK (테이블 수준)'),
 ]),
 ('관리자 숨김', [
  ts('HIDDEN_AT', '숨김 일시', 'Hidden At', '욕설·광고·개인정보 노출로 관리자가 숨긴 시각 (CL-59 A). 숨김 3칸은 함께 채운다 (CK).', ck='CK (테이블 수준)'),
  fk('HIDDEN_BY_ADMIN_USER_ID', '숨김 처리 관리자 식별 번호', 'Hidden By Administrator Identifier', 'SYS_ADMIN_USER', 'Y', extra='CK (테이블 수준)', desc=_ADM),
  ('HIDDEN_REASON_CN', '숨김 사유', 'Hidden Reason Content', 'VARCHAR(167)', 'Y', '', 'CK (테이블 수준)', '예: 연락처 노출.'),
 ]),
 ('보관', [
  ts('PII_ARCHIVED_AT', '탈퇴 분리 보관 일시', 'Personal Information Archived At', '탈퇴 확정 트랜잭션이 질문·답변을 `SYS_PII_ARCHIVE`로 옮긴 시각 (CL-81 A). 채워지면 노출에서 빠진다.'),
 ]),
 ],
 idx=['FK `FK_CLM_PRODUCT_QNA_STYLE_COLOR` (`STYLE_ID`, `STYLE_COLOR_ID`) → `PRD_STYLE_COLOR` (`STYLE_ID`, `STYLE_COLOR_ID`) UK (복합 FK, 상품 PC-266 A)',
      'IX `IX_CLM_PRODUCT_QNA_STYLE_CREATED` (`STYLE_ID`, `CREATED_AT`) (상품 상세 Q&A 탭 최신순)',
      'IX `IX_CLM_PRODUCT_QNA_STYLE_COLOR` (`STYLE_ID`, `STYLE_COLOR_ID`) (복합 FK)', 'IX `IX_CLM_PRODUCT_QNA_SKU_ID` (`SKU_ID`, FK)',
      'IX `IX_CLM_PRODUCT_QNA_MEMBER_ID` (`MEMBER_ID`, FK, 내 Q&A·탈퇴)', 'IX `IX_CLM_PRODUCT_QNA_ANSWERED_AT` (`ANSWERED_AT`, `CREATED_AT`) (답변 대기 목록)',
      'IX `IX_CLM_PRODUCT_QNA_PII_RETENTION_END_DT` (`PII_RETENTION_END_DT`) (파기 배치)',
      'IX `IX_CLM_PRODUCT_QNA_ANSWER_ADMIN_USER_ID` (`ANSWER_ADMIN_USER_ID`, FK)', 'IX `IX_CLM_PRODUCT_QNA_HIDDEN_BY_ADMIN_USER_ID` (`HIDDEN_BY_ADMIN_USER_ID`, FK)'],
 check=['`(MEMBER_ID IS NULL) = (PII_ARCHIVED_AT IS NOT NULL)` (CL-81 A, 반영 해석)',
        '`(QUESTION_BODY_CN IS NULL) = (PII_ARCHIVED_AT IS NOT NULL OR PII_PURGED_AT IS NOT NULL)` (CL-80 A, CL-81 A)',
        '`(ANSWER_ADMIN_USER_ID IS NULL) = (ANSWERED_AT IS NULL)`이고 `ANSWER_BODY_CN IS NULL OR ANSWERED_AT IS NOT NULL`이고 `ANSWERED_AT IS NULL OR ANSWER_BODY_CN IS NOT NULL OR PII_ARCHIVED_AT IS NOT NULL OR PII_PURGED_AT IS NOT NULL` (CL-48 A)',
        '`(HIDDEN_AT IS NULL) = (HIDDEN_BY_ADMIN_USER_ID IS NULL)`이고 `(HIDDEN_AT IS NULL) = (HIDDEN_REASON_CN IS NULL)` (CL-59 A)'])

# =========================================================== 5. FAQ
table(t='CLM_FAQ', ko='자주 묻는 질문', en='Frequently Asked Question', ldel=True,
 desc='고객센터 화면의 FAQ 1개 = 1행 (CL-76 A). 공지는 전시 `PRM_NOTICE` 소유이고 FAQ는 고객센터 소유 (전시 PM-75 A). 문의 유형과 같은 대분류를 쓴다. 수정은 덮어쓴다. '
      '도움됨·안됨은 세션당 한 번만 세고(앱 검사) 행을 남기지 않는다. 예: "배송지는 언제까지 바꿀 수 있나요?"(배송, 상단 고정, 조회 1,240·도움됨 310·안됨 12).',
 basis='전시 PM-75 A, 선행 4, CL-75 A, CL-76 A',
 pk='대리 PK `FAQ_ID` `AUTO_INCREMENT` (MY-1 A)', delete='논리 삭제 (마스터·설정, 선행 4). 노출 여부와 따로', part='없음', keep='삭제 뒤 1년 물리 삭제 (선행 4)',
 cols=[
 ('식별', [
  ('FAQ_ID', 'FAQ 고유 식별 번호', 'FAQ Unique Identifier', ID, 'N', '', 'PK', ''),
  ('INQUIRY_TYPE_GROUP_CD', '문의 대분류 코드', 'Inquiry Type Group Code', 'VARCHAR(30)', 'N', '', '',
   '공통코드 `INQUIRY_TYPE`의 대분류 코드 (`ATTR1`이 빈 행, CL-75 A, CL-76 A). 고객 화면 FAQ 탭과 문의 작성 화면의 "이런 답이 있어요"가 이 값으로 찾는다. CHECK에 열거하지 않는다.'),
 ]),
 ('내용', [
  ('FAQ_QUESTION_CN', 'FAQ 질문', 'FAQ Question Content', 'VARCHAR(200)', 'N', '', '', '예: 배송지는 언제까지 바꿀 수 있나요?'),
  ('FAQ_ANSWER_CN', 'FAQ 답변', 'FAQ Answer Content', 'TEXT', 'N', '', '', 'HTML. 링크는 상대 경로.'),
 ]),
 ('노출', [
  yn('USE_YN', '노출 여부', 'Use Yes or No', 'Y', 'N이면 고객 화면에서 뺀다. 삭제와 따로 (선행 4).'),
  sort_sn('대분류 안 순서. 작은 값이 앞.'),
  yn('TOP_FIXED_YN', '상단 고정 여부', 'Top Fixed Yes or No', 'N', 'Y면 FAQ 첫 화면 "많이 찾는 질문"에 먼저 보인다.'),
 ]),
 ('반응 캐시', [
  cnt('VIEW_CNT', '조회 수', 'View Count', '답변을 펼친 수. 조회 요청이 바로 +1 (행 버전 올리지 않음).'),
  cnt('HELPFUL_CNT', '도움됨 수', 'Helpful Count', '세션당 한 번 (앱 검사, CL-76 A).'),
  cnt('NOT_HELPFUL_CNT', '도움 안 됨 수', 'Not Helpful Count', '같은 방식. 많으면 답변 개선 대상.'),
 ]),
 ('관리', [
  fk('AUTHOR_ADMIN_USER_ID', '작성 관리자 식별 번호', 'Author Administrator Identifier', 'SYS_ADMIN_USER', desc=_ADM),
  fk('LAST_EDITOR_ADMIN_USER_ID', '최종 수정 관리자 식별 번호', 'Last Editor Administrator Identifier', 'SYS_ADMIN_USER', 'Y', desc='수정 전에는 NULL. 이전 본문은 남기지 않는다(덮어쓰기). ' + _ADM),
  rowver(),
 ]),
 ],
 idx=['IX `IX_CLM_FAQ_TYPE_USE_SORT` (`INQUIRY_TYPE_GROUP_CD`, `USE_YN`, `SORT_SN`) (FAQ 탭)', 'IX `IX_CLM_FAQ_TOP_FIXED_YN` (`TOP_FIXED_YN`, `SORT_SN`)',
      'IX `IX_CLM_FAQ_AUTHOR_ADMIN_USER_ID` (`AUTHOR_ADMIN_USER_ID`, FK)', 'IX `IX_CLM_FAQ_LAST_EDITOR_ADMIN_USER_ID` (`LAST_EDITOR_ADMIN_USER_ID`, FK)'])

# =========================================================== 6. 답변 템플릿
table(t='CLM_ANSWER_TEMPLATE', ko='답변 템플릿', en='Answer Template', ldel=True,
 desc='상담원이 자주 쓰는 공용 답변 문구 1개 = 1행 (CL-77 A). 개인 템플릿은 두지 않는다. 변수는 `#{고객명}`·`#{주문번호}`처럼 쓰고 상담원이 골라 채워 보낸다. 보낸 메시지에 템플릿 ID를 남기지 않는다(본문이 남음). '
      '예: "회수 지연 안내" — "#{고객명}님, 주문 #{주문번호}의 회수가 늦어지고 있어 택배사에 재요청했습니다."',
 basis='선행 4, CL-77 A', pk='대리 PK `ANSWER_TEMPLATE_ID` `AUTO_INCREMENT` (MY-1 A)', delete='논리 삭제 (마스터·설정, 선행 4)', part='없음', keep='삭제 뒤 1년 물리 삭제 (선행 4)',
 cols=[
 ('식별', [
  ('ANSWER_TEMPLATE_ID', '답변 템플릿 고유 식별 번호', 'Answer Template Unique Identifier', ID, 'N', '', 'PK', ''),
  ('INQUIRY_TYPE_GROUP_CD', '문의 대분류 코드', 'Inquiry Type Group Code', 'VARCHAR(30)', 'N', '', '', '`INQUIRY_TYPE` 대분류 (FAQ와 같음). 상담 화면이 문의 유형의 대분류로 거른다.'),
 ]),
 ('내용', [
  ('TEMPLATE_TITLE_NM', '템플릿 제목', 'Template Title', 'VARCHAR(67)', 'N', '', '', '상담원 목록에 보이는 이름. 예: 회수 지연 안내.'),
  ('TEMPLATE_BODY_CN', '템플릿 본문', 'Template Body Content', 'TEXT', 'N', '', '', '변수 `#{…}` 목록은 [제안]: 고객명, 주문번호, 문의 번호, 클레임 번호, 상품명. 저장 때 모르는 변수면 거부(앱).'),
 ]),
 ('사용', [
  yn('USE_YN', '사용 여부', 'Use Yes or No', 'Y', 'N이면 상담 화면에서 뺀다. 삭제와 따로 (선행 4).'),
  sort_sn('대분류 안 순서.'),
  fk('LAST_EDITOR_ADMIN_USER_ID', '최종 수정 관리자 식별 번호', 'Last Editor Administrator Identifier', 'SYS_ADMIN_USER', desc='처음에는 작성 관리자 (CL-77 A). ' + _ADM),
  rowver(),
 ]),
 ],
 idx=['IX `IX_CLM_ANSWER_TEMPLATE_TYPE_USE_SORT` (`INQUIRY_TYPE_GROUP_CD`, `USE_YN`, `SORT_SN`)', 'IX `IX_CLM_ANSWER_TEMPLATE_LAST_EDITOR` (`LAST_EDITOR_ADMIN_USER_ID`, FK, 원래 이름 `IX_CLM_ANSWER_TEMPLATE_LAST_EDITOR_ADMIN_USER_ID`)'])

# =========================================================== 7. 법정 문서
table(t='CLM_POLICY_DOCUMENT', ko='법정 문서 (약관·처리방침·안내문)', en='Policy Document',
 desc='이용약관·개인정보 처리방침·수집·이용 고지·선택 동의 안내문·법정대리인 동의 안내문의 한 버전 = 1행 (CL-78 A). 시행 뒤에는 고치지도 지우지도 않는다. 회원 동의 행 `MBR_CONSENT.TERMS_VER`가 이 버전을 값 참조하고 매일 검증한다(회원 넘김). '
      '시행 전 사전 공지는 전시 공지로 하고 그 ID만 잇는다. 예: 이용약관 v3.2, 2027-03-01 시행, 회원에게 불리한 변경이라 30일 전 공지.',
 basis='회원 17-2·C-93, 전시 PM-75 A, CL-78 A',
 pk='대리 PK `POLICY_DOCUMENT_ID` `AUTO_INCREMENT` (MY-1 A). 업무 키는 (문서 종류, 동의 항목, 버전) 함수 UK',
 delete='시행 뒤에는 지우지 않는다(동의 증빙). 시행 전 초안만 물리 삭제 (CL-78 A, 반영 해석)', part='없음',
 keep='영구 (그 버전에 동의한 회원 기록이 남는 동안 증빙, 회원 동의 이력 보관과 맞춤)',
 cols=[
 ('식별', [
  ('POLICY_DOCUMENT_ID', '법정 문서 고유 식별 번호', 'Policy Document Unique Identifier', ID, 'N', '', 'PK', ''),
  cd('DOCUMENT_KIND_CD', '문서 종류 코드', 'Document Kind Code', n=30, ck='CK (값 목록), CK (테이블 수준)',
     desc='이용약관·개인정보 처리방침·수집·이용 고지·선택 동의 안내문·법정대리인 동의 안내문 (CL-78 A, 반영 때 회원 동의 항목에 맞춰 나눔).'),
  cd('CONSENT_ITEM_CD', '회원 동의 항목 코드', 'Member Consent Item Code', 'Y', n=40, ck='CK (값 목록), CK (테이블 수준)',
     desc='선택 동의 안내문이면 어느 동의 항목의 안내문인지 (반영 해석). 회원 `CONSENT_ITEM` 그룹 재사용, 값 목록 CK를 함께 고친다(회원 동의 `CONSENT_ITEM_CD`). 다른 종류면 NULL (CK).'),
  ('DOCUMENT_VER', '문서 버전', 'Document Version', 'VARCHAR(20)', 'N', '', 'UK (함수)', '회원 `TERMS_VER`와 같은 값 (CL-78 A). 예: `3.2`.'),
 ]),
 ('시행', [
  ts('EFFECTIVE_AT', '시행 일시', 'Effective At', '이 버전이 적용되기 시작하는 시각. 같은 종류에서 시행 일시가 지금 이하인 가장 늦은 행이 현재 버전 (조회 계산).', null='N'),
  ts('PUBLISHED_AT', '게시 일시', 'Published At', '고객 화면에 올린 시각. NULL이면 초안. 시행 일시보다 앞서야 한다(사전 공지 기간은 앱 검사).', ck='CK (테이블 수준)'),
  ref('PRIOR_NOTICE_ID', '사전 공지 식별 번호', 'Prior Notice Identifier',
      desc='시행 전 변경 공지 `PRM_NOTICE.NOTICE_ID`(전시, 값 참조, CL-78 A). 회원에게 불리한 약관 변경이면 30일 전 공지가 필요한지 [확인 필요: 법무].'),
 ]),
 ('본문', [
  ('DOCUMENT_BODY_CN', '문서 본문', 'Document Body Content', 'MEDIUMTEXT', 'N', '', '', 'HTML 원문. 게시 뒤에는 고치지 않는다 (CL-78 A, 앱 검사 + 매일 검증이 본문 해시 대조).'),
  ('DOCUMENT_BODY_HASH', '문서 본문 해시', 'Document Body Hash', 'BINARY(32)', 'N', '', '', 'SHA-256. 게시 뒤 바뀌지 않았는지 매일 검증이 대조한다 (반영 해석).'),
  ('CHANGE_SUMMARY_DESC', '변경 요지', 'Change Summary Description', 'VARCHAR(334)', 'Y', '', '', '이전 버전과 달라진 점. 첫 버전은 NULL.'),
 ]),
 ],
 idx=['UK `UK_CLM_POLICY_DOCUMENT_KIND_ITEM_VER` ((`DOCUMENT_KIND_CD`), (COALESCE(`CONSENT_ITEM_CD`, \'\')), (`DOCUMENT_VER`)) (함수 UK, MY-8 A, CL-78 A)',
      'IX `IX_CLM_POLICY_DOCUMENT_KIND_EFFECTIVE` (`DOCUMENT_KIND_CD`, `CONSENT_ITEM_CD`, `EFFECTIVE_AT`) (현재 버전 조회)'],
 check=['`(DOCUMENT_KIND_CD = \'CONSENT_NOTICE\') = (CONSENT_ITEM_CD IS NOT NULL)` (반영 해석)',
        '`PUBLISHED_AT IS NULL OR PUBLISHED_AT <= EFFECTIVE_AT` (CL-78 A)'])

TABLE_GROUPS = [
 ('1:1 문의', ['CLM_INQUIRY', 'CLM_INQUIRY_MESSAGE', 'CLM_INQUIRY_ATTACHMENT']),
 ('상품 Q&A', ['CLM_PRODUCT_QNA']),
 ('안내 마스터', ['CLM_FAQ', 'CLM_ANSWER_TEMPLATE', 'CLM_POLICY_DOCUMENT']),
]

def vals(*v): return [(a, b, c, d, i) for i, (a, b, c, d) in enumerate(v, 1)]

# 회원 그룹 재사용 값은 회원 단일 출처에서 읽는다 (값이 바뀌면 함께 바뀜)
_sp = importlib.util.spec_from_file_location('mbr_cols_data', os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'cols', 'data.py'))
_mm = importlib.util.module_from_spec(_sp); _sp.loader.exec_module(_mm)
_MBR = _mm.CODES
_WRITER = vals(('CUSTOMER', '고객', 'Customer', '고객 공개 Y만'), ('AGENT', '상담원', 'Agent', '상담원 관리자 FK 필수, 공개 N이면 내부 메모'), ('SYSTEM', '시스템', 'System', '상태 변경·클레임 접수·대리 처리 안내'))
CODES = {
 'INQUIRY_KIND_CD': vals(
   ('GENERAL', '일반', 'General', ''),
   ('RIGHTS_INFRINGEMENT', '권리침해 요청', 'Rights Infringement Request', '대상 리뷰 필수, 30일 임시조치·신청인 통지 (리뷰 PM-143 A, CL-83 A)'),
   ('AFTER_SERVICE', 'A/S 접수', 'After Service', '대상 주문 상품 또는 스타일 필수 (상품 PC-231 A)'),
   ('PRIVACY_REQUEST', '개인정보 요구', 'Privacy Request', '요구 종류 필수, 법정 10일 (개인정보 보호법 35~37조, CL-82 A)')),
 'REQUEST_CHANNEL_CD': vals(
   ('CUSTOMER_SCREEN', '고객 화면', 'Customer Screen', '판매 채널 필수 (주문 그룹 값)'),
   ('PHONE', '전화', 'Phone', '상담원 입력 (주문 그룹 값)'),
   ('INQUIRY', '1:1 문의', 'One-to-One Inquiry', '주문 처리 기록 전용. 문의 행에는 쓰지 않음 (앱 검사, CL-47 A)'),
   ('CHAT', '채팅', 'Chat', '외부 솔루션이면 업체·외부 상담 번호 (주문 그룹 값)'),
   ('INTERNAL', '내부', 'Internal', '운영자가 직접 발견해 등록 (주문 그룹 값)'),
   ('EMAIL', '이메일', 'Email', '고객센터 이메일 접수 (CL-47 A, 주문 그룹에 더하는 값, 주문 넘김)')),
 'SALES_CHANNEL_CD': vals(('PC', 'PC', 'PC', ''), ('MOBILE_WEB', '모바일 웹', 'Mobile Web', ''), ('APP', '앱', 'App', '')),
 'CONSENT_ITEM_CD': _MBR['CONSENT_ITEM_CD'],
 'RESULT_NOTICE_CHANNEL_CD': vals(('SMS', '문자', 'SMS', '휴대폰 필수'), ('EMAIL', '이메일', 'Email', '이메일 필수')),
 'INQUIRY_STATUS_CD': vals(
   ('RECEIVED', '접수', 'Received', '기한 계산 시작'),
   ('IN_PROGRESS', '처리 중', 'In Progress', '상담원이 볼 차례'),
   ('WAITING_CUSTOMER', '고객 답변 대기', 'Waiting for Customer', '기한 멈춤, 정책값 기간 뒤 자동 종료 (CL-64 A)'),
   ('ANSWERED', '답변 완료', 'Answered', '재문의 기간 안 추가 질문이면 처리 중으로 (CL-57 A)'),
   ('CLOSED', '종료', 'Closed', '종료 사유 필수, 보유 기간 기산'),
   ('WITHDRAWN', '철회', 'Withdrawn', '고객이 답변 전 취소')),
 'CLOSE_REASON_CD': vals(
   ('ANSWER_PERIOD_PASSED', '답변 뒤 기간 경과', 'Answer Period Passed', '자동 종료 배치'),
   ('NO_CUSTOMER_RESPONSE', '고객 무응답', 'No Customer Response', '자동 종료 배치'),
   ('AGENT_CLOSED', '상담원 종료', 'Agent Closed', '바로 끝난 전화·채팅 상담 포함'),
   ('DUPLICATE_SPAM', '중복·스팸', 'Duplicate or Spam', '')),
 'LAST_MESSAGE_WRITER_TYPE_CD': _WRITER,
 'PRIVACY_REQUEST_TYPE_CD': vals(
   ('VIEW', '열람', 'View', '개인정보 보호법 35조, 시행령 41조'),
   ('CORRECTION', '정정', 'Correction', '36조, 시행령 43조'),
   ('DELETION', '삭제', 'Deletion', '36조, 시행령 43조'),
   ('PROCESSING_SUSPENSION', '처리정지', 'Processing Suspension', '37조, 시행령 44조'),
   ('CONSENT_WITHDRAWAL', '동의 철회', 'Consent Withdrawal', '37조, 회원 동의 철회 화면과 같은 처리'),
   ('TRANSMISSION', '전송', 'Transmission', '35조의2 본인 전송 요구 (시행령 42조의2 1항 1호, 평균매출액 1,800억 원 초과 + 정보주체 100만 명 이상이면 의무). 3차 값, 대상 여부·전송 형식·기한 [확인 필요: 법무], 전송 파일은 문의 첨부 (CL-90 A)')),
 'REQUESTER_TYPE_CD': vals(
   ('SELF', '본인', 'Self', '로그인·본인인증만 (표준 개인정보 보호지침 34조)'),
   ('LEGAL_REPRESENTATIVE', '법정대리인', 'Legal Representative', '가족관계 증빙 첨부 필수 (시행령 45조 1항 1호, 앱 검사)'),
   ('DELEGATE', '위임 대리인', 'Delegate', '위임장 첨부 필수 (시행령 45조 1항 2호·2항, 앱 검사)')),
 'PRIVACY_RESULT_CD': vals(
   ('ACCEPTED', '수용', 'Accepted', '요구대로 열람·정정·삭제·처리정지·전송함. 사유 없음'),
   ('PARTIALLY_LIMITED', '일부 제한', 'Partially Limited', '열람 일부 제한 (법 35조 4항, 시행령 42조 1항). 사유·이의제기 방법 필수'),
   ('DEFERRED', '연기', 'Deferred', '10일 안에 열람할 수 없는 정당한 사유 (법 35조 3항). 사유 필수, 사유가 없어지면 최종 결과로 덮어씀'),
   ('REFUSED', '거절', 'Refused', '법 35조 4항·36조 1항 단서·37조 2항 단서. 사유·이의제기 방법 필수')),
 'RIGHTS_ACTION_CD': vals(
   ('DELETED', '삭제', 'Deleted', '리뷰 관리자 삭제'),
   ('TEMP_MEASURE', '임시조치', 'Temporary Measure', '30일 접근 차단 (리뷰 PM-143 A)'),
   ('NO_ACTION', '조치 안 함', 'No Action', '권리침해로 보기 어려움')),
 'ABUSIVE_REASON_CD': vals(
   ('VERBAL_ABUSE', '욕설·폭언', 'Verbal Abuse', ''),
   ('REPEATED', '반복', 'Repeated', '같은 내용 반복'),
   ('FALSE_REPORT', '허위', 'False Report', '허위 신고'),
   ('SPAM', '스팸', 'Spam', '광고')),
 'WRITER_TYPE_CD': _WRITER,
 'FILE_FORMAT_CD': vals(('JPG', 'JPEG 이미지', 'JPEG Image', ''), ('PNG', 'PNG 이미지', 'PNG Image', ''), ('HEIC', 'HEIC 이미지', 'HEIC Image', '휴대폰 사진, 검사 단계에서 JPG로 다시 인코딩'), ('PDF', 'PDF 문서', 'PDF Document', '위임장·증명서')),
 'EVIDENCE_KIND_CD': vals(
   ('POWER_OF_ATTORNEY', '위임장', 'Power of Attorney', '대리 탈퇴·대리인 요청 (회원 C-151 A, 39-3)'),
   ('FAMILY_RELATION_CERT', '가족관계증명서', 'Family Relation Certificate', '사망 탈퇴'),
   ('ID_CARD_COPY', '신분증 사본', 'ID Card Copy', '주민등록번호 뒷자리 가림 (개인정보 보호법 24조의2)'),
   ('OTHER', '기타', 'Other', '')),
 'SCAN_STATUS_CD': vals(('PENDING', '검사 대기', 'Pending', '기본, 상담원 화면에서 열리지 않음'), ('PASSED', '통과', 'Passed', ''), ('BLOCKED', '차단', 'Blocked', '파일 즉시 삭제, 고객에게 다시 올려 달라고 안내')),
 'DOCUMENT_KIND_CD': vals(
   ('TERMS_OF_SERVICE', '이용약관', 'Terms of Service', '회원 동의 `TERMS_OF_SERVICE`'),
   ('PRIVACY_POLICY', '개인정보 처리방침', 'Privacy Policy', '개인정보 보호법 30조. 동의 대상 아님'),
   ('PRIVACY_NOTICE', '수집·이용 고지', 'Personal Information Collection Notice', '회원 동의 `PRIVACY_NOTICE`'),
   ('CONSENT_NOTICE', '선택 동의 안내문', 'Optional Consent Notice', '동의 항목 필수 (마케팅 수집·체형·광고 제3자 제공·국외 이전·환불 계좌)'),
   ('LEGAL_GUARDIAN_NOTICE', '법정대리인 동의 안내문', 'Legal Guardian Consent Notice', '회원 C-93')),
}
CODE_PHASE = {}
# 다른 도메인 그룹 재사용: 접수 경로는 주문 처리 기록 그룹(EMAIL만 고객센터 블록에서 받음, 주문 넘김), 판매 채널·동의 항목은 회원 그룹 (cs/cmm.py)
REUSE = {'REQUEST_CHANNEL_CD': ('ORD', 'REQUEST_CHANNEL'), 'SALES_CHANNEL_CD': ('MBR', 'SALES_CHANNEL'), 'CONSENT_ITEM_CD': ('MBR', 'CONSENT_ITEM')}
LATE_ADD = [('REQUEST_CHANNEL_CD', 'EMAIL')]  # 재사용 그룹에 더하는 값 (번호는 고객센터 블록)
# 고객센터 설계 커밋(abe41bc) 뒤 법률 검토 CL-86~CL-91로 더한 그룹·값. 기존 번호를 지키려고 정책 그룹 뒤 번호를 받는다 (cs/cmm.py, 2026-12-08)
LATE_COLS = ['REQUESTER_TYPE_CD', 'PRIVACY_RESULT_CD']
LATE_VALS = [('PRIVACY_REQUEST_TYPE_CD', 'TRANSMISSION')]

# 컬럼 없는 공통코드 그룹: 문의 유형 대·중 (CL-75 A). 값은 [제안]. ATTR1 상위 대분류(대분류 행은 빈칸), ATTR2 처리 기한 영업일 수, ATTR3 담당 팀(관리자 역할 코드), ATTR4 고객 화면 노출 Y/N
_T = [('DELIVERY', '배송', 'Delivery', '', [('DELIVERY_STATUS', '배송 조회·지연', 'Delivery Status', '1'), ('DELIVERY_ADDRESS_CHANGE', '배송지 변경', 'Delivery Address Change', '1'), ('DELIVERY_SHORTAGE_DAMAGE', '미수령·훼손 신고', 'Delivery Shortage or Damage', '1')]),
      ('ORDER_PAYMENT', '주문·결제', 'Order and Payment', '', [('ORDER_CHANGE', '주문 변경·취소', 'Order Change', '1'), ('PAYMENT_REFUND', '결제·환불', 'Payment and Refund', '2')]),
      ('CLAIM', '교환·반품', 'Exchange and Return', '', [('RETURN', '반품', 'Return', '1'), ('EXCHANGE', '교환', 'Exchange', '1')]),
      ('PRODUCT', '상품', 'Product', '', [('PRODUCT_INFO', '상품 정보·사이즈', 'Product Information', '1'), ('AFTER_SERVICE', 'A/S·수선', 'After Service', '3')]),
      ('MEMBER', '회원·혜택', 'Member and Benefit', '', [('ACCOUNT', '회원 정보·탈퇴', 'Account', '2'), ('BENEFIT', '쿠폰·적립금·등급', 'Benefit', '2')]),
      ('PRIVACY_RIGHTS', '개인정보·권리침해', 'Privacy and Rights', '', [('PRIVACY_REQUEST', '개인정보 요구', 'Privacy Request', '10'), ('RIGHTS_INFRINGEMENT', '권리침해 요청', 'Rights Infringement', '1')]),
      ('ETC', '기타', 'Other', '', [('ETC', '기타 문의', 'Other Inquiry', '2')])]
_TV = []
for _g, _gk, _ge, _, _subs in _T:
    _TV.append((_g, _gk, _ge, f'[제안] 대분류 (`ATTR1` 빈칸). FAQ·답변 템플릿 `INQUIRY_TYPE_GROUP_CD` 값'))
    for _c, _k, _e, _d in _subs:
        _TV.append((_c, _k, _e, f'[제안] 중분류. `ATTR1` {_g}, `ATTR2` 처리 기한 {_d}영업일' + (' (개인정보 요구는 법정 10일 달력일이 우선)' if _c == 'PRIVACY_REQUEST' else '') + f', `ATTR3` 담당 팀 `{"PRIVACY_OFFICER" if _c in ("PRIVACY_REQUEST", "RIGHTS_INFRINGEMENT") else "CUSTOMER_SERVICE"}` (관리자 AD-30 A), `ATTR4` 노출 Y'))
EXTRA_GROUPS = [
 ('INQUIRY_TYPE', '문의 유형', 'Inquiry Type', 'CL-75 A',
  '문의 `INQUIRY_TYPE_CD`(중분류)와 FAQ·답변 템플릿 `INQUIRY_TYPE_GROUP_CD`(대분류). `ATTR1` 상위 대분류 코드, `ATTR2` 처리 기한 영업일 수, `ATTR3` 담당 팀(관리자 역할 코드), `ATTR4` 고객 화면 노출 Y/N. 관리자 화면에서 바꾸는 그룹(`ADMIN_VALUE_EDIT_YN = Y`, CHECK 없음). 값은 [제안]',
  vals(*_TV)),
]

# 고객센터 정책값 (공통코드 정책 그룹 `INQUIRY_POLICY`, CM-15 A·CM-17 A 형식). (코드, 한글, 영문, 값, 단위, 근거, 설명). 값 ''는 [미정] (CM-26 A)
POLICY = [
 ('INQUIRY_REOPEN_PERIOD', '재문의 허용 기간', 'Inquiry Reopen Period', '', 'DAY', 'CL-57 A, CL-64 A', '답변 완료 뒤 이 기간 안이면 같은 문의에 추가 질문, 지나면 자동 종료(답변 뒤 기간 경과). 제안 7일 [미정]'),
 ('INQUIRY_NO_RESPONSE_CLOSE_PERIOD', '고객 무응답 자동 종료 기간', 'Inquiry No Response Close Period', '', 'DAY', 'CL-64 A', '고객 답변 대기에서 이 기간이 지나면 자동 종료(고객 무응답). 제안 7일 [미정]'),
 ('INQUIRY_SATISFACTION_PERIOD', '만족도 평가 기간', 'Inquiry Satisfaction Period', '', 'DAY', 'CL-58 A', '종료 뒤 이 기간 안에만 평가 [미정]'),
 ('INQUIRY_DEADLINE_ALERT_HOURS', '기한 임박 알림 시간', 'Inquiry Deadline Alert Hours', '', 'HOUR', 'CL-65 A', '기한 이 시간 전이면 담당자에게 알림 [미정]'),
 ('INQUIRY_ATTACHMENT_MAX_CNT', '메시지당 첨부 최대 개수', 'Inquiry Attachment Maximum Count', '5', 'PIECE', 'CL-72 A', '제안값 [예]'),
 ('INQUIRY_ATTACHMENT_MAX_SIZE', '첨부 파일당 최대 크기', 'Inquiry Attachment Maximum Size', '10', 'MEGABYTE', 'CL-72 A, 공통코드 CM-38 A', '10MB. 제안값 [예]'),
 ('INQUIRY_SENSITIVE_EVIDENCE_RETENTION', '민감 증빙 파일 보관 기간', 'Sensitive Evidence Retention', '30', 'DAY', 'CL-73 A', '문의 종료 뒤 이 기간이 지나면 민감 증빙 파일 삭제. 제안값 [예]'),
 ('PRIVACY_REQUEST_LEGAL_DAYS', '개인정보 요구 법정 처리 기한', 'Privacy Request Legal Days', '10', 'DAY', 'CL-82 A', '접수일 + 달력일 (개인정보 보호법 시행령 41조 5항·43조 3항·44조 2항). [예]'),
]

CONFIRMED_GROUPS = set()
CONFIRMED_TABLES = set()

CONFIRM = [
 ('테이블 이름', '7개 모두 후보 (모두 3차, CL-85 A, 차수-5 B). 접두어는 고객 지원 `CLM_`(도메인 통합 DG-1 C). `CLM_INQUIRY`는 다른 도메인이 이미 이 이름으로 가리킨다(리뷰 PM-143 A).', '테이블 7개'),
 ('정책값', '`INQUIRY_POLICY` 8개 중 4개가 [미정](재문의 기간, 무응답 종료 기간, 만족도 기간, 기한 임박 알림 시간, CM-26 A). 첨부 크기 단위는 공통코드 CM-38 A로 메가바이트 `MEGABYTE`.', '`INQUIRY_POLICY`'),
 ('문의 유형 값', '`INQUIRY_TYPE` 대 7·중 13개는 반영 때 넣은 [제안] 예시다. 처리 기한은 상담 조직을 정할 때 정한다 (CL-75 A). 담당 팀 역할 코드는 관리자 AD-30 A로 정함.', '`INQUIRY_TYPE`'),
 ('외부 계약', '상담 솔루션(외부 상담 번호 형식·대화 전문 API), 전화 시스템(녹취 보관 기간), 첨부 검사 업체 [확인 필요] (CL-67 A, CL-68 A, CL-74 A).', '상담 기록, 첨부 검사'),
 ('전송 요구 대상', '개인정보 전송 요구(개인정보 보호법 35조의2) 의무 대상 여부(시행령 42조의2 1항 1호: 평균매출액 1,800억 원 초과 + 전년도 말 직전 3개월 일평균 정보주체 100만 명 이상)·전송 형식·기한 [확인 필요: 법무] (CL-90 A).', '`PRIVACY_REQUEST_TYPE_CD` `TRANSMISSION`'),
 ('약관 사전 공지', '회원에게 불리한 약관 변경의 사전 공지 기간(30일) [확인 필요: 법무] (CL-78 A).', '`PRIOR_NOTICE_ID`'),
 ('다른 도메인 반영 [닫힘]', '2026-12-20 닫음: 넘긴 일이 모두 반영됐다: 주문 OC-354~OC-356, 배송 DC-220, 재고 IC-523, 리뷰 PM-148, 회원 C-284~C-287, 시스템 SY-56~SY-60, 배치 BT-46~BT-48, 알림 NT-46~NT-47, 공통코드 CM-38, 관리자 AD-30~AD-31.', '정책명세 넘김 사항'),
 ('3차 DDL', '모두 3차라 1차 DDL에 없다 (CL-85 A). 주문 상태 이력 `SOURCE_INQUIRY_ID`는 1차에 컬럼만 있고 FK 제약은 3차 (1차-6 A, 차수-8 A). DDL 대응 파일은 3차 때 만든다.', '구현 3차'),
]

PHASE = {t['t']: '3차' for t in T}  # 차수 계획표 util/phase_plan.py와 같음 (차수-1 B)
PHASE_COL = {}

# 먼저 여는 테이블 5개의 확정 설계는 phase3.py가 위 정의를 고쳐 만든다 (2026-12-25)
exec(compile(open(os.path.join(os.path.dirname(os.path.abspath(__file__)), 'phase3.py'), encoding='utf-8').read(), 'phase3.py', 'exec'))
# 본인인증을 못 하는 비회원의 개인정보 요구 (CL-229 A, CL-231 A, 2026-12-25)
exec(compile(open(os.path.join(os.path.dirname(os.path.abspath(__file__)), 'phase3e.py'), encoding='utf-8').read(), 'phase3e.py', 'exec'))
