# 시스템(SYS) 컬럼 검토 결정 기록 (SY-n, 2026-12-05). common/col_review.py 방식.
# 질문 원문은 줄이지 않고 orig/*.md(대화에서 낸 메시지 그대로)에 두고, 이 파일이 그 원문을 질문별로 나눠 결정 튜플을 만든다.
#   orig/0_패턴검토.md: 패턴 검토 원문 (SY-1 경위에 붙임)
#   orig/1_그룹1.md ~ 7_그룹7.md: SY-1~SY-26 결정 단계 질문 원문 (그룹마다 한 메시지)
#   orig/9_겹침비교.md: 두 세션이 SYS 질문을 함께 낸 것을 비교한 메시지 (SY-27 경위에 붙임)
#   orig/8_그룹8.md: SY-27·SY-28 질문 원문
#   orig/10_법령대조.md: 시스템 법률 검토(법령 원문 대조) 결과와 SY-29~SY-32 질문 원문
#   orig/11_화면점검.md: 시스템 관리자 화면 [확인 필요] 3곳 질문 원문 SY-33~SY-35 (2026-12-06)
#   orig/12_확인사항.md: 다값 인덱스 MySQL 시험 결과와 [제안] 값 질문 원문 SY-36~SY-40 (2026-12-06)
#   orig/16_인증번호이메일.md: 이메일 인증번호 알림 종류 질문 원문 SY-49 (2026-12-06)
#   orig/15_넘김그룹3.md: 배치·알림 넘김에 남은 것과 인증번호 문자 발송 경로 질문 원문 SY-46~SY-48 (2026-12-06, 표 안 <br>은 공백으로)
#   orig/13_넘김그룹1.md, 14_넘김그룹2.md: 관리자·배치·알림 법률 검토 넘김 질문 원문 SY-41~SY-45 (2026-12-06, 질문 형식 `### SY-n.`, `| 안 |`, `**추천 A:**`)
# 튜플: (번호, 제목, 대상, 경위(마크다운 원문), 선택지[(기호, 방식, 장점, 단점)], 추천, 이유, 선택, 답변, 반영)
# 사용: python3 col_review.py <출력.html>  (render.py가 C를 읽어 범위 SY-1~SY-n을 표시한다)
import sys, os, html, re
HERE = os.path.dirname(os.path.abspath(__file__))
def _rd(n): return open(os.path.join(HERE, 'orig', n), encoding='utf-8').read()
ORIG = {k: _rd(n) for k, n in [(0, '0_패턴검토.md'), (1, '1_그룹1.md'), (2, '2_그룹2.md'), (3, '3_그룹3.md'), (4, '4_그룹4.md'),
                                (5, '5_그룹5.md'), (6, '6_그룹6.md'), (7, '7_그룹7.md'), (8, '8_그룹8.md'), (9, '9_겹침비교.md'), (10, '10_법령대조.md'), (11, '11_화면점검.md'), (12, '12_확인사항.md'), (13, '13_넘김그룹1.md'), (14, '14_넘김그룹2.md'), (15, '15_넘김그룹3.md'), (16, '16_인증번호이메일.md'), (17, '17_클레임넘김.md'), (18, '18_프로모션넘김.md'), (19, '19_넘김닫기.md'), (20, '20_운영기반넘김.md')]}
ANS = {1: 'b, a, a, a', 2: 'a, a, a, a', 3: 'a, a, a', 4: 'a, a, a, a', 5: 'a, a, a, a', 6: 'a, a, b', 7: 'a, a, a, a', 8: 'a, a', 10: 'a, a, a, a', 11: 'a, a, a', 12: 'a, b, b, b, b', 13: 'a, a, a', 14: 'a, a', 15: 'a, a, a', 16: 'a', 17: 'a, a', 18: 'a, a, a', 19: 'a', 20: 'a, a, a, a, a, a'}
TARGET = {
 'SY-1': '`SYS_STATUS_HIST` 대상 컬럼', 'SY-2': '`SYS_STATUS_HIST` 컬럼', 'SY-3': '`SYS_STATUS_HIST` FK·파티션·보관', 'SY-4': '공통코드 `STATUS_HIST_TARGET`',
 'SY-5': '`SYS_DATA_CHANGE_LOG`', 'SY-6': '공통코드 `DATA_CHANGE_TARGET`', 'SY-7': '`SYS_ADMIN_ACTION_LOG`', 'SY-8': '`SYS_DATA_CHANGE_LOG`, `SYS_ADMIN_ACTION_LOG` 파티션',
 'SY-9': '`SYS_PII_ACCESS_LOG`', 'SY-10': '`SYS_PII_ACCESS_LOG`, `SYS_PII_ACCESS_LOG_SUBJECT`', 'SY-11': '접속 기록 보관 기간',
 'SY-12': '`SYS_PII_ARCHIVE` 저장 모양', 'SY-13': '`SYS_PII_ARCHIVE` 참조·사유·해제', 'SY-14': '`SYS_RESERVED_KEY` 구조', 'SY-15': '`SYS_RESERVED_KEY` 원래 행·보관',
 'SY-16': '`SYS_VERIFICATION_CODE` 범위', 'SY-17': '`SYS_VERIFICATION_CODE` 코드·시도·만료', 'SY-18': '`SYS_VERIFICATION_CODE` 대상·대기값', 'SY-19': '`SYS_VERIFICATION_CODE` 삭제',
 'SY-20': '`SYS_EXTERNAL_VENDOR`', 'SY-21': '`SYS_BUSINESS_CALENDAR`', 'SY-22': '`SYS_APP_VERSION`', 'SY-23': '`SYS_SEARCH_KEYWORD_LOG`',
 'SY-24': '중복 요청 키 (선행 9)', 'SY-25': '13개 테이블 차수', 'SY-26': '생성기·공통코드 번호·넘김 사항', 'SY-27': '`SYS_IP_ACCESS_EXCEPTION` (새 테이블)', 'SY-28': '공통 요청 실패 로그',
 'SY-29': '`SYS_PII_ACCESS_LOG`, `SYS_PII_ACCESS_LOG_SUBJECT` 위조·변조 방지 (로그 4개)',
 'SY-30': '접속 기록 점검 주기, 정책값',
 'SY-31': '`SYS_SEARCH_KEYWORD_LOG.MEMBER_ID` 탈퇴 처리',
 'SY-32': '`SYS_BUSINESS_CALENDAR.BUSINESS_DAY_YN` 확인 사항',
 'SY-33': '`SYS_PII_ACCESS_LOG` 점검·로그 화면 조회',
 'SY-34': '`SYS_ADMIN_ACTION_LOG` 작업 유형 `PII_ACCESS_REVIEW`',
 'SY-35': '`SYSTEM_POLICY` 점검 기준 정책값 4개',
 'SY-36': '`SYS_DATA_CHANGE_LOG.LOGGED_AT` INSERT',
 'SY-37': '`ACTION_TYPE_CD` 값',
 'SY-38': '`ACCESS_REASON_CD` 값',
 'SY-39': '`FAILURE_REASON_CD` 값',
 'SY-40': '`SEARCH_ENTRY_POINT_CD` 값',
 'SY-41': '`ACTION_TYPE_CD` 값 `PERMISSION_REVIEW`', 'SY-42': '`ACTION_TYPE_CD` 값 `PII_PURGE_REVIEW`',
 'SY-43': '월 파티션 로그 4개 보관 기간 기산', 'SY-44': '`ACTION_TYPE_CD` 값 `PII_BREACH_RESPONSE`, 사고 번호', 'SY-45': '시스템 늦은 블록 `CODE_ID`',
 'SY-46': '`RESERVED_KEY_TYPE_CD` 값 `BATCH_JOB_CD`', 'SY-47': '`SYS_VERIFICATION_CODE` 문자 발송 경로', 'SY-48': '알림 업체 결과 코드 대응 공통코드 그룹', 'SY-49': '알림 종류 `SYS_VERIFICATION_CODE` 이메일 채널',
 'SY-50': '`RESERVED_KEY_TYPE_CD` 값 `CLAIM_NO`', 'SY-51': '`VENDOR_TYPE_CD` 값 `REPAIR_SHOP`',
 'SY-52': '`RESERVED_KEY_TYPE_CD` 값 `PROMOTION_NO`', 'SY-53': '공통코드 `DATA_CHANGE_TARGET` 할인 정책 항목', 'SY-54': '시스템 늦은 블록 3 `CODE_ID`',
 'SY-55': '시스템 정책명세 넘김 사항 (관리자·창고·선행결정 6번 줄)',
 'SY-56': '공통코드 `RESERVED_KEY_TYPE` 값', 'SY-57': '공통코드 `STATUS_HIST_TARGET` 값과 보관 기간', 'SY-58': '공통코드 `DATA_CHANGE_TARGET` (편성 섹션·아이템)',
 'SY-59': '공통코드 `DATA_CHANGE_TARGET` (리뷰 답글, 문의 담당)', 'SY-60': '공통코드 `VENDOR_TYPE` 값', 'SY-61': '시스템 정책명세 넘김 사항 (전시 줄)',
}
REF = {
 'SY-1': '`TARGET_TABLE_NM` + `TARGET_ID`(값 참조, FK 없음), IX (테이블, ID, 업무 발생 일시). 저장 때 앱 검사 + 매일 검증. 선행결정 6번 PDF에 변경 안내 쪽을 붙임(`decision_change/chg.py`).',
 'SY-2': '상태 컬럼 물리명, 이전(첫 행 NULL)·다음 상태, 사유 코드·상세, 업무 발생 일시, 출처 참조 값. 행위자는 시스템 컬럼. 상태·사유 값은 대상 그룹이 달라 CHECK 없이 앱 검사.',
 'SY-3': '파티션 없음, 상품 표시 내용 이력 `APPROVAL_STATUS_HIST_ID`가 FK로 가리킴(상품 넘김). 보관 기간은 `STATUS_HIST_TARGET` 값 행 `ATTR`, 일 배치가 나눠서 DELETE. 회원 대상은 탈퇴 확정 + 3년 [제안](정책값 `STATUS_HIST_MEMBER_RETENTION`).',
 'SY-4': '공통코드 그룹 `STATUS_HIST_TARGET`(이름이 겹치지 않게 컬럼명 대신 그룹 이름을 줌) 값 10개: 1차 7개(회원, 시즌, 스타일, 스타일 컬러, SKU, 표시 내용 이력, 입고 예정), 2차 3개(회원 자격, 사은품 현재고, 월 마감).',
 'SY-5': '저장 1번 = 1행, 바뀐 컬럼 JSON 배열(다값 인덱스), 이전·이후 값 JSON(변경 사실 항목은 키만 `null`), 변경 경로 코드(화면·배치·API), 관련 관리자 작업 로그 ID(값 참조), 사유.',
 'SY-6': '공통코드 그룹 `DATA_CHANGE_TARGET`과 기록 방식 그룹 `DATA_CHANGE_RECORD_MODE`. 반영 때 공통코드 코드 값이 50자(CM-4 A)라 "테이블.컬럼"을 넣을 수 없어 다시 물었고(답 A), 코드는 일련 키 `DCT_0001`~, `ATTR1` 테이블, `ATTR2` 컬럼, `ATTR3` 기록 방식, `ATTR4` 차수. 시드는 원본이 컬럼 이름으로 적은 12개.',
 'SY-7': '작업 1번 = 1행: 관리자 ID(값 참조), 작업 유형(값 [제안], CHECK 없음), 화면 기능 코드, 대상 테이블·ID, 사유 코드·상세, IP, 결과, 참고 JSON. 데이터 변경 로그가 작업 로그 ID를 값으로 가리킴.',
 'SY-8': '두 로그 모두 기록 일시 월 `RANGE COLUMNS` 파티션, PK (ID, 기록 일시), 받는 FK 없음, 3년 파티션 제거, Event Scheduler가 3개월 앞서 추가. 결제 PYC-146(마지막 작업 로그 ID)은 값 참조(결제 넘김).',
 'SY-9': '행위 1번 = 1행. 정보주체 유형·참조 값, 업무 유형 11개(조회~2차 인증 실패), 관리자 ID(로그인 실패면 NULL), 시도한 로그인 ID, 세션 ID, IP, 브라우저, 화면 기능, 사유 코드([제안] 8개)·상세, 결과·실패 사유([제안] 8개), 관련 작업 로그 ID. CHECK 5개.',
 'SY-10': '조건 원문·기준 시각·대상 수(대량 조회·다운로드면 필수 CHECK), 상세 테이블 `SYS_PII_ACCESS_LOG_SUBJECT` PK (접속 기록 ID, 회원 ID, 접속 일시), IX (회원 ID, 접속 일시), 같은 달 파티션, FK 없음.',
 'SY-11': '3년. 관리자 AD-18 A의 "SYS 접속기록 2년" 문장은 관리자 넘김으로 3년으로 고침(정책명세 넘김 사항). '
          '[보완] 같은 날 법률 검토에서 위조·변조 방지(SY-29 A)와 점검 주기 근거(SY-30 A)를 더함.',
 'SY-12': '원래 행 1개 = 1행, 보관 원문 `ARCHIVED_PAYLOAD_ENC` `LONGBLOB`(JSON 암호화), 키 버전, JSON 구조 버전, 원래 테이블·행 ID, 보관 일시.',
 'SY-13': '원래 행은 값 참조, `MEMBER_ID` FK → `MBR_MEMBER`(비회원 NULL), IX (회원, 사유). 사유 6개(문의·미반환 예치금은 2차). 보유 공통 컬럼 4개. 휴면 해제는 같은 트랜잭션에서 되돌리고 행 삭제, 기한 지난 행은 일 배치 DELETE. 주문 넘김 "주문 대상 FK"는 값 참조.',
 'SY-14': '유형 코드 + 값 `VARCHAR(100)` BIN, UK (유형, 값), 접두어 범위 검색. 유형 11개: 질문 목록 8개 + 반영 때 창고 코드(WMS WC-1 A), 관리자 역할 코드(관리자 `ADM_ROLE` 삭제 문장), 외부 업체 코드(SY-20 A의 물리 삭제)를 더함.',
 'SY-15': '원래 테이블·행 ID·이동 사유(4개)·원래 행 생성 일시, 영구 보관.',
 'SY-16': '목적 5개(이메일 변경·관리자 로그인 1차, 1원 인증·선물·비회원 비밀번호 재설정 2차), 채널 3개(1원 입금 적요는 1원 인증만 CHECK). 만료·시도 한도는 정책값 `SYSTEM_POLICY`.',
 'SY-17': '`VERIFICATION_CODE_HASH` `BINARY(32)` HMAC + 해시 키 버전, 만료, 시도 한도 사본, 실패 횟수, 사용 일시, 무효 일시·사유(4개). 확인·다시 보내기는 조건부 UPDATE, 발송 수 제한은 행 수로 셈.',
 'SY-18': '대상 유형(회원·관리자·주문) + ID 값 참조, 수신처 해시·암호문, 대기값 암호문(이메일 변경이면 필수 CHECK).',
 'SY-19': '파티션·FK 없음, 끝난 뒤 정책값 일수(예 7일) 지나면 일 배치 DELETE, 보유 공통 컬럼 없음.',
 'SY-20': '업체 1곳 = 1행, `VENDOR_CD` UK·재사용 금지, 업체 유형 9개(반영 때 자동 입력 방지 `CAPTCHA`를 더함, 주문 OC-185 A, SY-27 메시지에서 알림), 사업자등록번호, 계약 기간, 담당 관리자 FK → `ADM_USER`, 사용 여부·중지 사유, 고객센터 전화, 메모. 비밀값 없음, 논리 삭제.',
 'SY-21': '자연 PK `CALENDAR_DT`, 법정 영업일·출고 작업일·택배 집화 Y/N, 휴일 이름·구분(6개). 해마다 Flyway, 1차. [확인 필요: 법무, 회사 휴무와 법정 영업일] '
          '[변경] 같은 날 법률 검토 SY-32 A로 이 확인 사항을 닫음.',
 'SY-22': '운영체제마다 1행(회원 그룹 1002의 iOS·Android), 최신·권장·최소 지원 버전. 이력은 데이터 변경 로그. 2차.',
 'SY-23': '검색어 원문·정규화, 결과 건수, 필터 JSON, 판매 채널(1001)·운영체제(1002) 재사용, 화면 위치 코드([제안] 4개), 회원 ID 값 참조. 검색 일시 월 파티션, 1년 제거, 2차. '
          '[보완] 같은 날 법률 검토 SY-31 A로 탈퇴 확정 뒤 일 배치가 그 회원의 `MEMBER_ID`를 NULL로 바꿈.',
 'SY-24': '테이블 없음. 정책명세에 선행 9를 각 도메인 업무 키 UK로 지키는 방법을 적음.',
 'SY-25': '1차 10개, 2차 2개. SY-27 A로 IP 예외(2차)를 더해 모두 13개.',
 'SY-26': '`tools/pdfgen/sys/`(data, render, cmm, col_review, erd_sys), `policy/sys_content.py`, 정책 그룹 `SYSTEM_POLICY`(SYS 생성기 안), 선행결정 6번 변경 안내, 다른 도메인 문장은 정책명세 넘김 사항. 번호: 관리자 세션이 값 102461~102520을 먼저 받아 102501과 겹치므로 반영 전에 다시 물었고(답 "A. 값 102521~ (추천)"), 그룹 1581~1602, 값 102521~102665(값 자리 102680, 그룹 자리 1620까지, 배치가 이 블록 뒤에서 받음).',
 'SY-27': '`SYS_IP_ACCESS_EXCEPTION`(2차): 기능 코드, IP/CIDR 원문, 시작·끝 주소 `VARBINARY(16)`, 사유, 적용 시작·종료(종료 필수), 등록 관리자 FK, 사용 여부, 논리 삭제. IP·대역 차단만 건너뛰고 주문별 잠금은 그대로, 즉시 해제는 짧은 기간 예외 행.',
 'SY-28': '테이블 없음. 정책명세에 "공통 요청 실패 로그는 두지 않는다"와 각 실패 기록 위치.',
 'SY-29': '앱 DB 계정은 접속 기록·대상 상세에 INSERT·SELECT만(UPDATE·DELETE 권한 없음), '
          '3년 파티션 제거는 Event Scheduler 프로시저 정의자 계정만. 관리자 작업 로그·데이터 변경 로그도 같은 권한 규칙. '
          '정의서 테이블 설명과 정책명세 "개인정보 접속 기록" 보관과 점검 조에 적음, 컬럼 그대로. DBA 계정 작업은 DB 접근제어 도구 기록(회원 C-238 A).',
 'SY-30': '정책값 `PII_ACCESS_LOG_REVIEW_CYCLE`(`SYSTEM_POLICY`, 1개월 [예], 값 번호 102666)을 더하고, '
          '정책명세 문장을 "내부 관리계획이 정한 주기(정책값)로 점검하고, 다운로드는 사유를 확인한다 [8조 2항]"으로 고침. '
          '회원 정책명세의 같은 근거는 회원을 다시 열 때(넘김).',
 'SY-31': '탈퇴 확정 뒤 일 배치가 그 회원의 검색어 로그 행 `MEMBER_ID`를 NULL로 바꿈(`IX (MEMBER_ID, SEARCHED_AT)` 사용), '
          '검색어·건수는 남김. SY-23 A 보완. 회원 탈퇴 처리 목록과 배치 작업은 넘김.',
 'SY-32': '`BUSINESS_DAY_YN`의 [확인 필요: 법무]를 닫고 설명을 "회사 휴무를 영업일로 세면 기한이 짧아지는 쪽이라 '
          '해석과 관계없이 법정 기한 안이다. 토요일·일요일·공휴일·대체공휴일(관공서 규정 3조)·노동절은 N"으로 고침. '
          '`CONFIRM` "법정 영업일과 회사 휴무"와 정책명세 미정 항목을 뺌.',
 'SY-33': '접속 기록 점검 화면과 작업·변경 로그 화면의 조회도 접속 기록 1행: 목록은 대량 조회(`BULK_VIEW`, 조건 원문·기준 시각·건수), 상세는 조회(`VIEW`, 정보주체 회원). '
          '컬럼·값 그대로. 접속 기록 테이블 설명, 정책명세 "개인정보 접속 기록" 보관과 점검 조 새 항, 화면 ①·② 표.',
 'SY-34': '관리자 작업 유형에 값 `PII_ACCESS_REVIEW`(접속 기록 점검 완료, 값 번호 102667, 기존 번호를 지키려고 늦은 값 목록 `LATE_VALS`), 대상 NULL, `REFERENCE_JSON`에 점검 기간·유형별 건수·조치 내용. '
          '테이블 없음. 작업 로그 테이블 설명, 정책명세 새 항, 화면 ⑥.',
 'SY-35': '`SYSTEM_POLICY`에 업무 시작·종료 시각(`TIME`), 다량 다운로드 대상 수 기준(명, 단위 `PIECE`), 연속 로그인 실패 표시 기준(회) 4개, 값 [미정](102668~102671, `LATE_VALS`). '
          '집계 테이블 없이 화면이 기존 인덱스로 셈. 정책값 20 → 24개, 정책명세 새 항, 화면 ④.',
 'SY-36': '다값 인덱스·기본값 유지. 데이터 변경 로그 INSERT는 `LOGGED_AT`을 언제나 직접 넣음(처리 시각 또는 `DEFAULT` 키워드), 빼면 MySQL 8.4.13 오류 3903(파티션 키 기본값 + 다값 인덱스). '
          '`LOGGED_AT`·`CHANGED_COLUMN_JSON` 설명, 테이블 설명, 정책명세 새 항, `CONFIRM` "다값 인덱스와 파티션" 닫음, 화면 ② [확인 필요] 지움. DDL 적재 검증 위반 사례는 `ddl/sql_SYS.py`를 만들 때 넣음.',
 'SY-37': '작업 유형에 상태 변경 `STATUS_CHANGE`(102672) 더해 11 → 12개, `UPDATE`는 내용 수정만, 상태와 내용을 함께 바꾸면 `STATUS_CHANGE`. [제안] 표시 지움.',
 'SY-38': '조회 사유에 정보주체 권리 요청 처리 `DATA_SUBJECT_REQUEST`(102673, 기타 앞) 더해 8 → 9개, 값 목록 CK. [제안] 표시 지움.',
 'SY-39': '접속 실패 사유에서 `IP_NOT_ALLOWED` 빼서 8 → 7개(관리자 AD-17 A). 그 값 번호 102576은 다시 쓰지 않음(`sys/data.py` `RETIRED_VALS`, `sys/cmm.py`가 번호만 건너뜀). [제안] 표시 지움.',
 'SY-40': '검색 화면 위치에 연관·추천 검색어 `RELATED_KEYWORD`(102674), 검색어 링크 `TAG_LINK`(102675) 더해 4 → 6개(2차). [제안] 표시 지움. `CONFIRM` "[제안] 값 목록" 닫음.',
 'SY-41': '관리자 작업 유형에 접근 권한 점검 완료 `PERMISSION_REVIEW`(102809) 더함. 점검 1번에 1행, 대상 NULL, 참고 JSON에 점검 기간·관리자 수·회수·변경 건수·조치. 정책명세 관리자 작업 로그 조 새 항. 관리자 정책명세 넘김 줄은 관리자 문서라 고치지 않음.',
 'SY-42': '관리자 작업 유형에 파기 결과 확인 완료 `PII_PURGE_REVIEW`(102810) 더함. 확인 1번에 1행, 참고 JSON에 확인 기간·작업별 실행·성공·실패·처리 건수·조치. 정책명세 관리자 작업 로그 조 새 항. 배치 정책명세 넘김 줄은 배치 문서라 고치지 않음.',
 'SY-43': '데이터 변경 로그·관리자 작업 로그·접속 기록(대상 상세 포함)·검색어 로그(2차)의 삭제·보관 칸, 월 파티션 공통 문장(`MONTH_PART`), 보관 기간 정책값 3개 설명, 정책명세 파티션 조 3곳을 "기록한 달의 말일부터"로. 정책값 단위·값(3년, 1년)은 그대로. 관리자 문서의 "3년" 문장은 그대로.',
 'SY-44': '관리자 작업 유형에 개인정보 유출 대응 `PII_BREACH_RESPONSE`(102811) 더함. 사고 번호 `PIB` + 인지 일자 8자리 + `-` + 2자리 순번, 단계(인지/통지 요청/게시 시작/게시 종료/신고)마다 1행. 사고 관리 테이블 없음, 홈페이지 게시 화면은 전시(2차) 넘김. 정책명세 관리자 작업 로그 조 새 항. 작업 유형 값 12 → 15개.',
 'SY-45': '새 값 3개는 시스템 늦은 블록(102801~102820)의 데이터 변경 대상 8개 뒤 102809~102811(`sys/data.py` `LATE_VALS2`). 기존 번호 그대로(HEAD 생성기와 비교). 관리자 늦은 블록(102821~)이 생겨 `sys/cmm.py`의 겹침 검사를 최대값 비교에서 범위 겹침으로 고침. 정책명세 코드 번호 조 새 항.',
 'SY-46': '재사용 금지 값 유형에 배치 작업 코드 `BATCH_JOB_CD`(근거 배치 BT-9 A, 값 번호 102812, 늦은 블록 `LATE_VALS2` 끝, 기존 번호 그대로)를 더해 11 → 12개, 값 목록 CK. 정책명세 재사용 금지 값 옮기기 조의 유형 목록. 배치 정책명세 넘김(시스템) 줄 [반영].',
 'SY-47': '인증번호 문자(알림 종류 `SYS_VERIFICATION_CODE`)는 대기열을 거치지 않음: 인증번호 행을 커밋한 같은 요청이 발송 행을 발송 중으로 INSERT(잠금 인스턴스 = 요청 처리 서버, 잠금 만료 = 지금 + 호출 제한 시간)하고 업체를 바로 호출, 응답으로 접수·실패 UPDATE. 번호 원문은 메모리에만. 실패해도 재시도·채널 대체 없음(다시 받기 = 새 인증번호 행). '
          '반영 때 더한 해석: 요청 서버가 호출 중 멈춰 잠금이 만료된 이 종류의 행은 발송 작업이 업체를 호출하지 않고 실패(사유 `VENDOR_ERROR`)로 끝냄. 컬럼 그대로. 인증번호 테이블 설명, 정책명세 인증번호 발급과 확인 조 새 항, 알림 정책명세 잡기와 재시도 조 새 항(NT-2 A·NT-22 A의 예외), 알림 정의서 알림 종류 부록 줄.',
 'SY-48': '알림 업체 결과 코드 → 실패 사유 대응은 업체마다 공통코드 그룹 `NTF_RESULT_` + 업체 코드(소유 `NTF`, 값 = 업체 결과 코드, `ATTR1` = 실패 사유, 참조 그룹 `NOTIFICATION_FAILURE_REASON`), 업체 계약 때 Flyway, 없는 코드는 `OTHER`. 시스템 업체 마스터 컬럼 없음. 정책명세 외부 업체 조 새 항, 알림 정책명세 업체 결과 조 문장과 정의서 실패 사유 설명·`CONFIRM`, 알림 정책명세 넘김(시스템) 줄 [반영].',
 'SY-50': '재사용 금지 값 유형 `RESERVED_KEY_TYPE_CD`에 `CLAIM_NO` "클레임 번호"(값 차수 2차, 늦은 블록 `LATE_VALS2` 102813, 기존 번호 그대로). 유형 12 → 13개. 주문 10년 삭제 배치가 클레임을 지우기 전에 옮김(배치 BT-41 A, 클레임 CL-3 A). 정책명세 재사용 금지 조 문장, 넘김 사항에 클레임 줄.',
 'SY-51': '외부 업체 유형 `VENDOR_TYPE_CD`에 `REPAIR_SHOP` "외부 수선 업체"(값 차수 2차, 102814). 유형 9 → 10개. 수선 화면 업체 목록·클레임 매일 검증이 수선처 업체 유형을 대조(클레임 CL-30 A·CL-39 A). 정책명세 외부 업체 조 문장.',
 'SY-52': '재사용 금지 값 유형 `RESERVED_KEY_TYPE_CD`에 `PROMOTION_NO` "프로모션 정책 번호"(값 차수 2차, 늦은 블록 3 `LATE_VALS3` 103161, 기존 번호 그대로). 유형 13 → 14개. 할인 정책을 물리 삭제하기 전에 옮김(프로모션 PM-6 A). 정책명세 재사용 금지 조 문장, 넘김 사항에 프로모션 줄, 프로모션 정책명세 넘김(시스템) 줄 [반영].',
 'SY-53': '데이터 변경 대상 `DATA_CHANGE_TARGET`에 `PRM_DISCOUNT_POLICY`의 `POLICY_END_AT`, `MAX_ISSUE_QTY`, `BUDGET_AMT`, `USE_YN`, `CUSTOMER_DISPLAY_NM`, `NOTICE_DESC` 6개(값 기록, 차수 2차, `DCT_0021`~`DCT_0026`, `sys/data.py` `DCT_LATE3`). 대상 20 → 26개. 정책명세 데이터 변경 대상 지정 조 새 항(2차). 프로모션 정의서 컬럼 설명의 "데이터 변경 로그 대상" 문구는 프로모션을 다시 열 때.',
 'SY-54': '새 값 7개는 늦은 블록 3 103161~103167(`sys/cmm.py` `L3_FIRST_C`·`L3_LAST_C` 103161~103180, 알림 늦은 블록 103141~103160 다음, 재사용 금지 유형 → 데이터 변경 대상 순). 늦은 블록 102815~102820은 비워 둠. 기존 번호 그대로(HEAD 생성기 출력과 비교). 정책명세 코드 번호 조 새 항.',
 'SY-55': '시스템 정책명세 넘김 사항의 관리자 줄 끝에 "[반영] 관리자 AD-23 A (2026-12-06)", 창고 줄 끝에 "[반영] 창고 정의서 창고 코드 문장 (2026-12-06)", 선행결정 6번 줄 끝에 "[반영] 선행결정 6번 변경 안내 쪽 `chgY06`". 전시 줄은 그대로(전시 설계 때). 컬럼·코드 그대로.',
 'SY-56': '재사용 금지 값 유형 `RESERVED_KEY_TYPE_CD`에 `EXHIBITION_NO`·`DISPLAY_CONTENT_NO`·`DISPLAY_CATEGORY_PATH`·`DISPLAY_PAGE_PATH`·`INQUIRY_NO`(모두 값 차수 2차, 유형 14 → 19개). 번호는 늦은 블록 5 `LATE_VALS5` 103641~(NT-48 A, 기존 번호 그대로). 정책명세 재사용 금지 조 문장·넘김(전시·고객센터) 줄 [반영].',
 'SY-57': '상태 이력 대상 `STATUS_HIST_TARGET`에 `PRM_EXHIBITION`·`PRM_DISPLAY_CONTENT`·`PRM_NOTICE`·`PRM_REVIEW`·`CLM_INQUIRY`(2차, 10 → 15개), 값 설명 보관 "원래 행과 같이"(원래 행을 물리 삭제·파기하는 트랜잭션·배치가 이력도 지움: 전시 보관 정리, 리뷰는 주문 10년 삭제의 리뷰 단계, 문의 파기). 정책명세 상태 이력 조 문장.',
 'SY-58': '데이터 변경 대상에 편성 섹션 11개(제목·순서·문구, 자동 목록 4, 노출 4)·섹션 아이템 15개(대상 6, 이미지·문구 5, 노출 4), 모두 값 기록 `VALUE`(`sys/data.py` `DCT_LATE5`, 차수 2차, `sys/cmm.py` `_dct_phase`). 행 추가·삭제는 관리자 작업 로그(`CREATE`·`DELETE`).',
 'SY-59': '데이터 변경 대상에 `PRM_REVIEW.SELLER_REPLY_CN`·`CLM_INQUIRY.ASSIGNED_ADMIN_USER_ID`(값 기록, 2차). 데이터 변경 대상 시드 55 → 83개.',
 'SY-60': '외부 업체 유형 `VENDOR_TYPE_CD`에 `CONSULTATION_SOLUTION`·`CALL_SYSTEM`·`FILE_SCAN`(2차, 10 → 13개). 정책명세 외부 업체 조 문장.',
 'SY-61': '시스템 정책명세 넘김 사항 전시 줄 끝에 "[반영] 전시 PM-75 A(공지 유형 `PII_BREACH`)". 시스템 넘김 중 남은 줄 없음. 컬럼·코드 그대로.',
 'SY-49': '알림 종류 `SYS_VERIFICATION_CODE`에 이메일 채널을 더함(채널 SMS, EMAIL, 대체 없이 인증번호 행의 전달 채널 하나, `ATTR2` 설명에 "대체 없음", 알림 `ntf/data.py` `NO_FALLBACK`·`channel_label`), 템플릿 SMS용·이메일용 2개(테스트 데이터 템플릿 15 이메일 v1), 이름 "인증번호 문자"와 발송 키 형식은 그대로. '
          '시스템 정책명세 인증번호 조 항·인증번호 테이블 설명을 "문자·이메일"로, 알림 정책명세 잡기와 재시도 조 항·부록, 알림 정의서 알림 종류 설명. 같은 반영에서 질문 없이 `sys_pattern/gen.py`가 SY-33 이후 결정을 세부 대조에서 빼게 고치고(HEAD에서 assert로 멈추던 것) 설계패턴 PDF를 다시 출력.',
}
def _sections(md):  # "### CM-n 제목" 단위로 나눔 (다음 ### 또는 --- 앞까지)
    out = []
    for m in re.finditer(r'^### (SY-\d+)\.? ([^\n]+)\n(.*?)(?=^### |^---|\Z)', md, re.S | re.M):
        out.append((m.group(1), m.group(2).strip(), m.group(3).strip()))
    return out
def _opts(body):
    rows = [l for l in body.split('\n') if l.startswith('| ')]
    if not rows:  # 표 없는 확인 질문 (CM-30)
        o = [(m.group(1), m.group(2).strip(), '', '') for m in re.finditer(r'^- \*\*([A-C]):\*\* (.+)$', body, re.M)]
        assert o, body[:80]
        return o
    assert rows[0].startswith('| 기호') or rows[0].startswith('| | 방식') or rows[0].startswith('| 선택지') or rows[0].startswith('| 안 '), body[:80]
    o = []
    for l in [r for r in rows[1:] if not re.match(r'^\|\s*-', r)]:
        c = [x.strip() for x in l.strip().strip('|').split(' | ')]
        assert len(c) == 4, l
        o.append((c[0].strip('*'), c[1], c[2], c[3]))
    return o
def _rec(body):  # 추천 줄부터 끝까지 원문 (추천 아래 목록·확인 필요 줄 포함)
    m = re.search(r'^\*\*추천:? ([A-C])[.:]\*\*(.*)\Z', body, re.M | re.S)
    return m.group(1), m.group(2).strip()
def _why(body):  # 무엇을 정하나·예시 원문 (표와 추천 줄은 따로)
    b = re.split(r'\n\| 기호|\n\| \| 방식|\n\| 선택지|\n\| 안 |\n- \*\*A:\*\*', body)[0].strip()
    return b

C = []
_first = {}
for g in [1, 2, 3, 4, 5, 6, 7, 8, 10, 11, 12, 13, 14, 15, 16, 17, 18, 19, 20]:
    md = ORIG[g]; secs = _sections(md); ans = [x.strip().upper() for x in ANS[g].split(',')]
    assert len(secs) == len(ans), (g, len(secs), ans)
    head = md.split('### SY-')[0].strip()
    for k, ((no, ti, body), a) in enumerate(zip(secs, ans)):
        rec, rs = _rec(body)
        why = _why(body)
        if k == 0:
            pre = f'[그룹 {g if g < 13 else g - 12} 질문 메시지 앞부분 원문]' if g < 15 else '[질문 메시지 앞부분 원문]'
            pre += f'\n{head}\n\n[질문 원문]\n'
            if g == 1:
                pre = ('경위: 구현 전 점검 4번(설계 없는 공통·관리자·시스템·배치·알림 테이블)을 공통코드 → 관리자 다음으로 이어서, 사용자 지시 "다른 2개 계정에서 진행 중인거 체크하고 다음 진행"으로 시스템 패턴 검토(아래 원문) → "다음 진행" → 결정 단계 그룹 7개(SY-1~SY-26)로 질문. '
                       '같은 시각 다른 계정도 시스템 질문(27개, 8개 그룹)을 내고 있었고, 그 계정은 그룹 5까지 답을 받은 뒤 멈췄다. 두 질문을 비교한 메시지(SY-27 경위)에 사용자가 "A. 이 세션 SY-1~SY-26으로 반영"을 골랐다. 다른 계정 질문은 이 기록에 넣지 않는다.\n\n'
                       '[패턴 검토 원문 (2026-12-05)]\n' + ORIG[0].strip() + '\n\n' + pre)
            if g == 20:
                pre = ('경위: 고객센터 마무리 커밋(`6915c91`) 뒤 사용자 "다음 작업 제안 (구현 제외)" → 제안 A(넘김 받기 1: 전시·리뷰·고객센터가 운영 기반(시스템·배치·알림·공통코드·관리자)에 넘긴 줄) "a" (wyffashion 계정, 2026-12-09). '
                       '질문 17개를 그룹 3개로 나눠 처음 메시지에 전체 목록을 보였다(그룹 1 시스템 SY-56~SY-61, 그룹 2 배치 BT-46~BT-48·공통코드 CM-38·관리자 AD-30~AD-31, 그룹 3 알림 NT-44~NT-48). '
                       '답 그룹 1 "a, a, a, a, a, a", 그룹 2 "a, a, a, a, a, a", 그룹 3 "a, a, a, a, a" (2026-12-10), 모두 추천안. 원문 전체는 `tools/pdfgen/handoff/orig_2026-12-10.md`.\n\n' + pre)
            if g == 19:
                pre = ('경위: 구현 넘김 받기 커밋(`983be4e`) 뒤 사용자 "다음 작업 제안해" → 제안 A(작은 넘김 정리) "a" → 질문 5개 2개 그룹(공통 CM-36·CM-37, 회원 C-277·C-278, 시스템 SY-55) (choineiu24 계정, 2026-12-07). '
                       '그룹 2 답 "c,"가 질문 4(C-278)만 와서 질문 5를 되물었고 사용자 "a". 원문 전체는 `tools/pdfgen/handoff/orig_2026-12-07c.md`.\n\n' + pre)
            if g == 18:
                pre = ('경위: choineiu24 계정의 도메인 통합(DG-1~DG-8) 커밋(`a94d468`) 뒤 사용자 "다른 계정에서 작업한거 검토하고 다음 작업 제안해.(구현 제외)" → 제안 A(프로모션 넘김 받기 2: 프로모션 정책명세 `HANDOFF`의 반영 전 줄) "a 진행" (wyffashion 계정, 2026-12-06). 질문 13개를 그룹 2개로 나눠 처음 메시지에 전체 목록을 보였다(그룹 1 시스템 SY-52~SY-54·배치 BT-42~BT-43·알림 NT-41~NT-43, 그룹 2 결제 PYC-203~PYC-204·회원 C-271~C-272·재고 IC-512). 답 그룹 1 "a, a, a, a, a, a, a, a", 그룹 2 "a, a, a, a, a".\n\n' + pre)
            if g == 17:
                pre = ('경위: 재고·배송 클레임 넘김(IC-507~IC-511, DC-192~DC-195) 커밋(`e5ba676`) 뒤 사용자 "다른 계정 진행사항 검토하고 다음 작업 제안해(구현 제외)" → 제안 A(클레임 넘김 받기 3: 배치·알림·시스템·회원)를 B·C와 함께 "A를 하면서 B·C를 함께 처리" (wyffashion 계정, 2026-12-06). 질문 12개를 그룹 2개로 한 메시지에 냈다(그룹 1 배치 BT-37~BT-41, 그룹 2 알림 NT-38~NT-40·시스템 SY-50~SY-51·회원 C-269~C-270). 답 "a, a, a, a, a / a, a, a, a, a, a, a".\n\n' + pre)
            if g == 16:
                pre = ('경위: SY-46~SY-48 커밋(`dda9d1e`) 뒤 사용자 "다음 작업 제안해" → 제안 A(SY-47 반영 때 남긴 이메일 인증번호 알림 종류와 시스템 설계패턴 생성기 assert) "a"로 물었다 (2026-12-06).\n\n' + pre)
            if g == 15:
                pre = ('경위: 관리자·배치·알림 정책명세의 시스템 넘김 줄에 [반영] 표시를 붙이며(ddh096200 계정, 커밋 `df3c3ec`) 남긴 2가지(배치 BT-9 A 작업 코드 재사용 금지, 알림 NT-8 A·NT-17 A 인증번호 문자와 업체 결과 코드 대응)를 사용자 "다음 작업 제안해" → 제안 A "a"로 받아 물었다. 대조 중 인증번호 문자의 번호 원문을 얻을 곳이 없다는 빈 곳(SY-47)을 찾아 함께 물었다 (2026-12-06).\n\n' + pre)
            if g == 13:
                pre = ('경위: 관리자·배치·알림 법률 검토(choineiu24 계정, AD-24~AD-29, BT-25~BT-31, NT-29~NT-37)가 시스템에 넘긴 일을 사용자 "다른 계정 검토하고 다음 작업 제안해." → 제안 A(시스템이 받은 법률 검토 넘김) "a"로 받아 물었다. 질문 5개를 그룹 2개로 나눠 처음 메시지에 전체 목록을 보였다 (2026-12-06, reviewelio24 계정).\n\n' + pre)
            if g == 12:
                pre = ('경위: 시스템 작업 커밋 뒤 사용자 "다음 작업 제안해줘." → 제안 A(시스템 확인 사항 2개 닫기) "a". 로컬 MySQL 8.4.13 컨테이너(`syscheck84`)에서 다값 인덱스를 시험한 뒤 결과와 함께 물었다. 답은 "a, b, b, bb"로 네 칸이 와서 SY-39·SY-40을 B, B로 읽어도 되는지 되물었고 사용자 "맞음" (2026-12-06).\n\n' + pre)
            if g == 11:
                pre = ('경위: 시스템 관리자 화면(`screen/admin_system.html`, 사용자 "시스템 도매인은 화면 필요 없나?" → 답 A)을 그린 뒤 [확인 필요]로 남긴 세 곳을 알렸고, 사용자 지시 "질문줘"로 물었다 (2026-12-06).\n\n' + pre)
            if g == 10:
                pre = ('경위: 사용자 "시스템 도메인 법률검토했나?"에 하지 않았다고 답한 뒤 사용자 지시 "시스템 법률검토 진행. 꼭 필요한 법류이 없으면 요청해. 찾아서 올려줄꼐"로 `docs/pdf/법률/`의 법령 원문과 대조했다(필요한 원문이 모두 있어 요청하지 않음). 대조 결과와 질문은 한 메시지로 냈다(아래 원문). '
                       '법률 검토 문서는 `docs/pdf/법률검토/시스템도메인_법률검토.pdf`(로컬 전용).\n\n' + pre)
            if g == 8:
                pre = ('[두 SYS 질문 비교 메시지 원문 (답 "a")]\n' + ORIG[9].strip() + '\n\n' + pre)
            why = pre + why
            _first[g] = no
        else:
            why = f'그룹 {g if g < 13 else g - 12}의 앞부분 원문은 {_first[g]} 경위.\n\n[질문 원문]\n' + why
        gl = f'그룹 {g}' if g < 8 else '추가 질문 (SY-27·SY-28)' if g == 8 else '법률 검토 (SY-29~SY-32)' if g == 10 else '화면 질문 (SY-33~SY-35)' if g == 11 else '확인 사항 (SY-36~SY-40)' if g == 12 else f'법률 검토 넘김 그룹 {g - 12} (SY-41~SY-45)' if g < 15 else '넘김 그룹 3 (SY-46~SY-48)' if g == 15 else '이메일 인증번호 (SY-49)' if g == 16 else '클레임 넘김 (SY-50~SY-51, 그룹 2의 질문)' if g == 17 else '프로모션 넘김 (SY-52~SY-54, 그룹 1의 질문)' if g == 18 else '넘김 닫기 (SY-55, 그룹 2의 질문 5, 되물은 답)' if g == 19 else '운영 기반 넘김 받기 그룹 1 (SY-56~SY-61)'
        C.append((no, ti, TARGET[no], why, _opts(body), rec, rs, a, f'{gl} 답 "{ANS[g]}" ({no} {a})' + (', 추천안' if a == rec else ''), REF[no]))
sys.path.insert(0, os.path.join(HERE, '..', 'handoff'))
from q1212b import entry as _h1212b  # 2026-12-12 정산 넘김 받기 질문 원문 (reviewelio24 계정)
C += [
 _h1212b('SY-62', '공통코드 `STATUS_HIST_TARGET`·`DATA_CHANGE_TARGET` (정산)',
  '`STATUS_HIST_TARGET`에 `SCM_SETTLEMENT_AFFILIATE`·`SCM_SETTLEMENT_AFFILIATE_PAYOUT`·`SCM_SETTLEMENT_MONTHLY_CLOSING`(2차, 원래 행과 같이 지움), `DATA_CHANGE_TARGET` 새 목록 `DCT_LATE7` 8행(제휴처 `COMMISSION_RT`·`NEXT_COMMISSION_RT`·`CONTRACT_END_DT` 값 기록·`ACCOUNT_NUMBER_ENC` 사실만, PG 수수료 계약 `FEE_RT`·`INTEREST_FREE_SHARE_JSON`·`APPLY_START_DT`·`APPLY_END_DT` 값 기록). 늦은 블록 5에 8자리만 남아 새 늦은 블록 6(104021~104040, `sys/data.py` `LATE_VALS8`·`DCT_LATE7`, `sys/cmm.py` `L6_FIRST_C`·`L6_LAST_C`)에서 번호, 기존 번호 그대로. 정책명세 상태 이력·데이터 변경 로그 항, 코드 번호 조 새 항, 넘김(정산) 줄, 정산 정책명세 넘김(시스템) 줄 [반영].'),
 _h1212b('SY-63', '공통코드 `RESERVED_KEY_TYPE`·`ARCHIVE_REASON`·`SUBJECT_TYPE` 값',
  '재사용 금지 값 유형 `AFFILIATE_CD`, 분리 보관 사유 `AFFILIATE_TAX_RECORD`(회원 ID NULL, 원래 행 값 참조, 신고 기한 + 5년), 정보주체 유형 `AFFILIATE`(참조 값 = 제휴처 ID), 모두 2차(`CODE_PHASE`), 값 목록 CHECK는 정의서 생성 때 값 행을 따라 고쳐짐. 번호는 늦은 블록 6. 정책명세 재사용 금지·분리 보관·접속 기록 항.'),
]
from q1212c import entry as _h1212c  # 2026-12-12 배송 사고 넘김 받기 질문 원문 (reviewelio24 계정)
C += [
 _h1212c('SY-64', '공통코드 `STATUS_HIST_TARGET` (배송 사고)',
  '`STATUS_HIST_TARGET`에 `DLV_WAYBILL_ACCIDENT`·`DLV_PICKUP_WAYBILL_ACCIDENT`(2차, 원래 행과 같이 지움, 대상 18 → 20개). 번호는 새 늦은 블록 7 104061~104080(`LATE_VALS9`, `sys/cmm.py` `L7_FIRST_C`·`L7_LAST_C`)의 104061~104062, 기존 번호 그대로. 배송 정책명세 넘김(시스템) 줄 [반영]. 다음 새 블록은 104081부터.'),
 _h1212c('SY-65', '공통코드 `DATA_CHANGE_TARGET` (배송 사고)',
  '`DATA_CHANGE_TARGET` 새 목록 `DCT_LATE8` 10행(두 테이블마다 `RESPONSIBLE_ADMIN_ID`, `COMPENSATION_DECIDED_AT`, `COMPENSATION_DECISION_CD`, `COMPENSATION_APPROVED_AMT`, `SUPPLEMENT_REQUESTED_AT`, 모두 값 기록, 2차), 번호 104063~104072. 정책명세 데이터 변경 로그 조 새 항.'),
]
from q1212d import entry as _h1212d  # 2026-12-12 생산·소싱 넘김 받기 질문 원문 (bellashoes24 계정 질문·hotshin24 계정 반영)
C += [
 _h1212d('SY-66', '공통코드 `VENDOR_TYPE`·`RESERVED_KEY_TYPE` 값 (생산·소싱)',
  '외부 업체 유형 `PRODUCTION_SUPPLIER`·`FORWARDER`·`CUSTOMS_BROKER`·`INSPECTION_AGENCY`, 재사용 금지 값 유형 `PURCHASE_ORDER_NO`·`SUPPLIER_PAYMENT_NO`(모두 2차, `CODE_PHASE`). 번호는 새 늦은 블록 8 104601~104640(`LATE_VALS10`, `sys/cmm.py` `L8_FIRST_C`·`L8_LAST_C`). '
  '협력사 상세 FK 대상 유형은 앱 검사 + 매일 검증(생산·소싱 정의서 설명). 정책명세 외부 업체·옮기기 항 끝 문장, 발번과 보관 조 새 항, 넘김(생산·소싱) 줄. 생산·소싱 정책명세 넘김(시스템) 줄 [반영].'),
 _h1212d('SY-67', '공통코드 `STATUS_HIST_TARGET`·`DATA_CHANGE_TARGET`·`SUBJECT_TYPE` (생산·소싱)',
  '상태 이력 대상 `SCM_SUPPLIER`·`SCM_PRODUCTION_PLAN`·`SCM_PURCHASE_ORDER`·`SCM_SUPPLIER_PAYMENT`·`SCM_COLOR_SWATCH`(원래 행과 같이 보관), 데이터 변경 대상 새 목록 `DCT_LATE9` 9행(협력사 거래 조건, 모두 값 기록), 정보주체 유형 `SUPPLIER`(참조 값 = 협력사 ID), 모두 2차. 번호는 늦은 블록 8의 `LATE_VALS10` 뒤(104601~104621). '
  '정책명세 상태 이력 대상 항 끝 문장, 데이터 변경 로그 조 새 항, 접속 기록 기록 단위 조 새 항.'),
]
from q1213 import entry as _h1213  # 2026-12-13 창고 본 설계 넘김 받기 나머지 몫 질문 원문 (bellashoes24 계정)
C += [
 _h1213('SY-68', '공통코드 `STATUS_HIST_TARGET` 값 (창고 작업 헤더)',
  '상태 이력 대상 `SCM_RECEIPT`·`SCM_RECEIPT_INSPECTION`·`SCM_RELOCATION`·`SCM_STOCKTAKE`·`SCM_DISPOSAL_WORK`·`SCM_SET_WORK` 6개(피킹 제외, 창고 WC-140 B, 원래 행과 같이 보관, 처분은 정산 장부 기간, 모두 2차 `CODE_PHASE`). '
  '번호는 늦은 블록 8의 데이터 변경 대상 뒤 104622~104627(새 목록 `LATE_VALS11`, 기존 번호 그대로). 정책명세 상태 이력 대상 항 끝 문장·코드 번호 항 끝 문장, 넘김(창고) 줄. 창고 정책명세 넘김(시스템) 줄 [반영].'),
]
from q1213p1gap import entry as _h1213p  # 2026-12-13 1차 설계에 남은 빈 곳 메우기 질문 원문 (reviewelio24 계정)
C += [
 _h1213p('SY-69', '공통코드 `DATA_CHANGE_TARGET` (상품 마스터 4개, 창고, 가격 이력)',
  '새 목록 `DCT_LATE10` 37행, 모두 1차·값 기록 `VALUE`: 브랜드 5(사용 여부, 담당, 고시 기본값 3), 시즌 12(사용 여부, 담당, 발급 마감, 출시 목표 2, 시즌오프 2, 잔여재고 검토, 출시 계획 메모, 목표 3), 관리 분류 2, 컬러 10(사용 여부, 담당, 기준색 8), 창고 7(사용 여부, 담당, 송장 이름·우편번호·도로명·상세·전화), 가격 이력 1(`APPLY_END_AT`). '
  '질문의 "36개 안팎"은 정책명세의 시즌 운영 계획 항목(PC-242 A~PC-245 A)과 맞춰 37개가 되었다. 번호는 새 늦은 블록 9 104661~104700(`sys/cmm.py` `L9_FIRST_C`·`L9_LAST_C`)의 104661~104697, 기존 번호 그대로. 정책명세 데이터 변경 대상 지정 조 새 항, 코드 번호 조 새 항, `CONFIRM` "데이터 변경 대상 목록"에서 1차 몫을 닫음. '
  '상품 정의서의 "변경 기록은 감사 로그" 문장은 이제 실제 대상이 있다. 구현 계정 넘김: 백엔드 `DataChangeLog.TARGETS`에 37개(마스터 관리 API를 만들 때, 가격 이력은 종료 변경 반영 때).'),
]
# 2026-12-13 1차 정책값 [미정] 정하기 (SY-70~SY-72, hotshin24 계정). 질문 원문은 handoff/orig_2026-12-13-policy.md, 경위·질문 목록은 공통코드 CM-41 경위
from q1213pol import entry as _h1213pol
C.append(_h1213pol('SY-70', '`SYSTEM_POLICY.PII_ACCESS_REVIEW_WORK_START_TIME`·`_END_TIME`', '08:00~20:00. 영업일 달력의 법정 영업일이 아닌 날은 하루 종일 업무 시간 밖을 설명에.'))
C.append(_h1213pol('SY-71', '`SYSTEM_POLICY.PII_ACCESS_REVIEW_BULK_DOWNLOAD_CNT`', '1,000명.'))
C.append(_h1213pol('SY-72', '`SYSTEM_POLICY.PII_ACCESS_REVIEW_LOGIN_FAILURE_CNT`', '3회. 잠금 기준(관리자 `LOGIN_FAIL_LIMIT` 5)보다 낮게 둔다는 문장을 설명에. 이로써 1차 시스템 정책값 [미정]은 0개.'))
# 2026-12-13 상태 이력 보관 기간 (SY-73~SY-76, hotshin24 계정). 질문 원문은 handoff/orig_2026-12-13-sthist.md
from q1213sth import entry as _h1213sth
C.append(_h1213sth('SY-73', '공통코드 `STATUS_HIST_TARGET` 값 `MBR_MEMBER`, 정책값 `STATUS_HIST_MEMBER_RETENTION`', '탈퇴 확정 + 3년으로 확정: 값 행 설명과 테이블 삭제 문장의 [제안]을 지우고, 정책값 `STATUS_HIST_MEMBER_RETENTION` 3년의 [예] 표시를 지움. 정책명세 보관 항 문장.'))
C.append(_h1213sth('SY-74', '공통코드 `STATUS_HIST_TARGET` 값 `PRD_SEASON`, `PRD_STYLE`, `PRD_STYLE_COLOR`, `PRD_SKU`', '보관 [미정] → "원래 행과 같이, 마스터를 지우지 않으므로 지우지 않음, 승인 전 삭제된 스타일(과 그 컬러·SKU) 이력만 삭제 + 1년 뒤 일 배치". 시즌은 스타일이 가리키면 물리 삭제하지 않는다는 문장. 정책명세 상태 이력 조 새 항(1차). 구현 계정 넘김: 승인 전 삭제(IM-271 A)가 남긴 이력의 + 1년 삭제 단계를 보관 정리 배치에.'))
C.append(_h1213sth('SY-75', '공통코드 `STATUS_HIST_TARGET` 값 `PRD_DISPLAY_CONTENT_HIST`', '보관 [미정] → 원래 행과 같이, 표시 내용 이력 삭제 배치가 같은 트랜잭션에서 표시 내용 이력 행 → 그 행 대상 상태 이력 순. 정책명세 상태 이력 조 새 항(1차, SY-76과 한 항). 상품 정의서·정책명세는 상품을 다시 열 때 이 순서를 적는다(지금은 시스템 쪽만).'))
C.append(_h1213sth('SY-76', '공통코드 `STATUS_HIST_TARGET` 값 `INV_INBOUND_PLAN`', '보관 [미정] → 원래 행과 같이, 입고 예정 삭제 배치(종료 + 5년, 가리키는 행 없을 때)가 같은 트랜잭션에서 함께 지움. `CONFIRM` "상태 이력 대상별 보관 기간"을 [닫힘]으로. 이로써 1차 상태 이력 대상의 보관 기간은 모두 정해짐. 재고 정의서·정책명세는 재고를 다시 열 때 이 단계를 적는다.'))
# 2026-12-13 남은 [예] 값 확정 (SY-77). 질문 원문은 handoff/orig_2026-12-13-yes.md, 경위·질문 목록은 상품 PC-349 경위 (handoff/q1213yes.py, hotshin24 계정)
from q1213yes import entry as _h1213yes
C.append(_h1213yes('SY-77', '`SYSTEM_POLICY` `VERIFICATION_ROW_RETENTION`·`PII_ACCESS_LOG_REVIEW_CYCLE`', '인증번호 행 보관 7일, 접속 기록 점검 주기 1개월을 지금 값으로 확정([예] 표시를 지움, 근거 칸에 SY-77 A). 정책명세 미정 문장, 시스템 공통코드 머리말. 이로써 1차 시스템 정책값에 [예]·[미정]이 남지 않음.'))
# 2026-12-16 공통코드 화면 변경 기록 (SY-78). 질문 원문은 handoff/orig_2026-12-16-code.md, 경위·질문 목록은 공통코드 CM-56 경위 (handoff/q1216code.py)
from q1216code import entry as _h1216
C.append(_h1216('SY-78', '공통코드 `DATA_CHANGE_TARGET` 새 9개 (`SYS_CODE` 이름·영문 이름·설명·정렬·사용 여부, `SYS_CODE_GROUP` 이름·영문 이름·설명·사용 여부)',
 '`sys/data.py` `DCT_LATE12`(`DCT_0157`~`DCT_0165`, 새 늦은 블록 10 104721~104729, 기존 번호 그대로), 모두 이전·이후 값 `VALUE`, 1차. 새 값 추가는 작업 로그 `CREATE`. '
 '구현: 앱 `DataChangeLog.TARGETS`에 공통코드 14칸(추가 속성 5 + 9), 관리자 공통코드 API가 바뀐 칸만 기록 (구현 IM-572 A).'))
# 2026-12-17 개인정보 다운로드 대상 상세의 정보주체 (SY-79, bellashoes24 계정). 질문 원문은 handoff/orig_2026-12-17-piisubj.md, 경위·질문 목록은 주문 OC-382 경위 (handoff/q1217subj.py)
from q1217subj import entry as _h1217s
C.append(_h1217s('SY-79', '`SYS_PII_ACCESS_LOG_SUBJECT` 정보주체 칸·PK·인덱스',
 '`MEMBER_ID`를 지우고 부모 접속 기록과 같은 `SUBJECT_TYPE_CD`(값 목록 CK, `NONE` 아님 CK)·`SUBJECT_REF_VAL` `VARCHAR(50)`로. 회원 (`MEMBER`, 회원 ID), 2차 비회원 주문 (`GUEST_ORDER`, 주문번호). '
 'PK (`PII_ACCESS_LOG_ID`, `SUBJECT_TYPE_CD`, `SUBJECT_REF_VAL`, `ACCESSED_AT`), IX `IX_SYS_PII_ACCESS_LOG_SUBJECT_ST_CD_SR_VAL_ACCESSED_AT`(64자 넘는 이름이라 구 약어 `ST_CD`·`SR_VAL`, `util/mysql.py` `ABBR_PHRASE`, `00_conventions.md`). '
 '질문 없이 함께: 테이블 논리명 "개인정보 다운로드 대상 상세", 설명의 "다운로드·대량 조회"를 "다운로드"로(정책명세 SY-10 A·구현과 같게, 대량 조회는 상세 행 없음), 부모 `SUBJECT_TYPE_CD`·`NONE` 값 설명. 시스템 정책명세 접속 기록 조 항. 컬럼 수 그대로(1 → 2, 회원 ID 1칸을 2칸으로 바꿔 +1). '
 '구현 계정 넘김: `V4__sys_system.sql`(`ddl/sql_SYS.py` 키), 매퍼 `insertAccessSubjects`·감사 조회 `findAccessSubjects`·회원별 열람 이력·시스템 매일 검증 `DOWNLOAD_SUBJECT_CNT`, `AdminPiiDownloadTest`.'))
# 2026-12-19 1차 경계 질문 (handoff/orig_2026-12-19-p1close.md, handoff/q1219close.py, 경위·질문 목록은 시스템 SY-80 경위, bellashoes24 계정)
from q1219close import entry as _h1219c
C.append(_h1219c('SY-80', '`SYS_PII_ARCHIVE` 차수 (1차 DDL), 회원·주문 정책명세 분리 보관 항', 'A', '1',
 '시스템 설계 `PHASE`·정책명세 1·5장은 이미 1차라 그대로. 탈퇴 회원 주문·결제 개인정보의 분리 보관을 1차로 확정해 회원 정책명세 보유 기간 조 1·3항과 주문 정책명세 탈퇴 회원 주문 조 1·2항을 1차로 표시(`P1`). 휴면 분리 보관은 휴면 흐름(2차)과 함께. '
 '1차 DDL에 넣는 일(`ddl/model.py` `ONLY`에 이 테이블, `ddl/sql_SYS.py` 키, `V4__sys_system.sql`)과 구현(탈퇴 확정 뒤 진행 중 주문·클레임이 끝난 회원 주문·결제 개인정보 이동, `ORD_PII_PURGE`가 보관 행 파기, 관리자 조회 경로)은 구현 계정 넘김(1차 마무리 3단계 묶음 ④).'))
# 2026-12-19 1차 물리명 8건 맞추기 (SY-81, 질문 원문 handoff/orig_2026-12-19-names.md, handoff/q1219names.py, 경위는 상품 PC-362 경위, bellashoes24 계정)
from q1219names import entry as _hnm
C.append(_hnm('SY-81', '④', '`SYS_STATUS_HIST.CHANGE_REASON_CD`',
  '시스템 상태 이력의 사유 코드를 `STATUS_CHANGE_REASON_CD`로. 회원 등급 변경 이력과 주문 처리 기록의 `CHANGE_REASON_CD`는 상태가 아니거나 뜻이 달라 그대로. 시스템 정의서는 1차 확정 전이라 확정 칸은 원래 비어 있음. 데이터 변경 대상(`DATA_CHANGE_TAR'
  'GET`)이 가리키는 컬럼 이름도 새 이름으로(코드 번호 그대로). 결정 기록·질문 원문의 옛 이름은 당시 기록이라 그대로 둔다.'))
assert [c[0] for c in C] == [f'SY-{i}' for i in range(1, len(C) + 1)], [c[0] for c in C]

CSS = open(os.path.join(HERE, '..', 'ord', 'style.css'), encoding='utf-8').read().replace('size: A4 landscape', 'size: A4')
CSS += '\ncode { overflow-wrap:anywhere; } .md table { margin:4px 0 6px; } .md ul { margin:2px 0 2px 16px; padding:0; } .md h3, .md h4 { font-size:9.6pt; margin:8px 0 3px; font-weight:400; color:#1f4e79; }'
def il(s):
    s = html.escape(str(s)); p = s.split('`')
    s = ''.join(f'<code>{x}</code>' if i % 2 else x.replace('&lt;br&gt;', '<br>') for i, x in enumerate(p))
    s = re.sub(r'\*\*(.+?)\*\*', r'<b>\1</b>', s)
    return re.sub(r'\[(확인 필요[^\]]*)\]', r'<span class="warn">[\1]</span>', s)
def md(text):  # 원문 마크다운을 그대로 HTML로 (제목, 목록, 표, 굵게, 코드)
    out = []; lines = text.split('\n'); i = 0
    while i < len(lines):
        l = lines[i]
        if l.startswith('|'):
            rows = []
            while i < len(lines) and lines[i].startswith('|'):
                rows.append([x.strip() for x in lines[i].strip().strip('|').split(' | ')]); i += 1
            t = '<table>' + '<tr>' + ''.join(f'<th>{il(x)}</th>' for x in rows[0]) + '</tr>'
            t += ''.join('<tr>' + ''.join(f'<td>{il(x)}</td>' for x in r) + '</tr>' for r in rows[2:])
            out.append(t + '</table>'); continue
        m = re.match(r'^( *)- (.*)$', l)
        if m:
            items = []
            while i < len(lines):
                m = re.match(r'^( *)- (.*)$', lines[i])
                if not m: break
                items.append((len(m.group(1)) // 2, m.group(2))); i += 1
            s = ''; d = -1
            for lv, x in items:
                while d < lv: s += '<ul>'; d += 1
                while d > lv: s += '</ul>'; d -= 1
                s += f'<li>{il(x)}</li>'
            out.append(s + '</ul>' * (d + 1)); continue
        m = re.match(r'^(#{1,4}) (.*)$', l)
        if m: out.append(f'<h4>{il(m.group(2))}</h4>')
        elif l.strip() == '---': out.append('<hr>')
        elif l.strip(): out.append(f'<p style="margin:3px 0">{il(l)}</p>')
        i += 1
    return '<div class="md">' + ''.join(out) + '</div>'
# 뒤에 바뀐 결정의 첫 쪽 변경 안내 (2026-12-25, 본문은 당시 기록 그대로 둔다)
CHANGED = {
 'SY-58': '2026-12-25 PM-199 A로 일부 바뀜: 메인의 구역과 칸은 고칠 때마다 새 판을 만들고 승인한 판을 고치지 않으므로, 데이터 변경 로그에 앞뒤 값을 남기지 않는다. 그때 보인 화면은 옛 판 그대로다. 아래 본문은 당시 기록이다.',
 'SY-31': '2026-12-25 검색-임시 A로 닫힘: 검색어 기록에 회원 번호를 처음부터 넣지 않으므로 탈퇴 뒤에 지울 것도 없다. 아래 본문은 당시 기록이다.',
 'SY-2': ('2026-12-19 SY-81 A로 바뀜: 사유 칸 이름이 `CHANGE_REASON_CD`에서 `STATUS_CHANGE_REASON_CD`가 됐다. 뜻은 그대로다. 아래 본문은 당시 기록이다.'),
 'SY-3': ('2026-12-13 SY-73 A~SY-76 A로 정해짐: 회원 이력은 탈퇴 확정 + 3년, 상품 이력은 지우지 않음(승인 전 삭제한 스타일은 삭제 + 1년), 표시 내용과 입고 예정의 이력은 원래'
         ' 행을 지울 때 함께 지운다. 아래 본문은 당시 기록이다.'),
 'SY-7': ('2026-12-06 SY-37 B로 바뀜: 작업 유형 제안값에 상태 변경을 더해 12개로 확정했다. 그 뒤에도 늘어 지금은 17개다(2026-12-25 원본에서 셈). 아래 본문은 당시 기록이다.'),
 'SY-8': ('2026-12-06 SY-43 A로 바뀜: 3년을 기록한 날이 아니라 기록한 달의 말일부터 센다. 아래 본문은 당시 기록이다.'),
 'SY-9': ('2026-12-06 SY-38 B, SY-39 B로 바뀜: 조회 사유는 정보주체 요구 처리를 더해 9개, 접속 실패 사유는 접근이 허용되지 않은 IP를 빼 7개로 확정했다. 아래 본문은 당시 '
         '기록이다.'),
 'SY-10': ('2026-12-17 SY-79 A로 바뀜: 상세 테이블의 회원 ID 칸을 정보주체 유형과 참조 값 두 칸으로 바꾸고 PK도 이 두 칸을 넣어 고쳤다. 비회원 주문의 정보주체도 적을 수 있다. 아래 '
         '본문은 당시 기록이다.'),
 'SY-11': ('2026-12-06 SY-43 A로 보완: 보관 3년은 그대로이고, 기록한 달의 말일부터 센다. 아래 본문은 당시 기록이다.'),
 'SY-19': ('2026-12-13 SY-77 A로 확정: 예로 든 7일이 정책값이 됐다. 아래 본문은 당시 기록이다.'),
 'SY-23': ('2026-12-06 SY-43 A로 바뀜: 보관 1년을 기록한 달의 말일부터 센다. 2026-12-13 차수-10 A로 검색어 로그는 2차에서 3차로 옮겼다. 2026-12-25 검색-임시 A로 바뀜: 회원 번호를 넣지 않고, 하루마다 바뀌는 방문 값으로만 이어진 검색을 묶는다. 연락처 모양은 가리고 저장한다. 아래 본문은 당시 기록이다.'),
 'SY-25': ('2026-12-13 차수-10 A로 바뀜: 2차로 둔 앱 버전, 검색어 로그와 뒤에 더한 접근 차단 IP 예외(SY-27)는 모두 3차다. 아래 본문은 당시 기록이다.'),
 'SY-30': ('2026-12-13 SY-77 A로 확정: 예로 든 점검 주기 1개월이 정책값이 됐다. 아래 본문은 당시 기록이다.'),
 'SY-35': ('2026-12-13 SY-70 A~SY-72 A로 정해짐: [미정]이던 값은 업무 시간 08:00~20:00, 다량 다운로드 1,000명, 연속 로그인 실패 3회다. 아래 본문은 당시 기록이다.'),
 'SY-44': ('2026-12-10 SY-61 A로 닫음: 전시 설계로 넘긴 홈페이지 게시 화면은 전시 PM-75 A의 공지 유형으로 정해졌다. 아래 본문은 당시 기록이다.'),
 'SY-47': ('2026-12-06 SY-49 A로 넓힘: 문자뿐 아니라 이메일 인증번호도 같은 방식으로 보낸다. 아래 본문은 당시 기록이다.'),
 'SY-48': ('2026-12-06 도메인 통합 DG-7 C로 바뀜: 그룹 이름의 앞부분이 `NTF_RESULT_`에서 `SYS_NOTIFICATION_RESULT_`로, 소유가 `NTF`에서 `SYS`로 '
         '바뀌었다. 아래 본문은 당시 기록이다.'),
 'SY-65': ('2026-12-19 물리명 맞추기(상품 PC-362)로 바뀜: 담당 관리자 칸 이름이 `RESPONSIBLE_ADMIN_ID`에서 `RESPONSIBLE_ADMIN_USER_ID`가 됐다. 기록하는'
         ' 항목은 그대로다. 아래 본문은 당시 기록이다.'),
}


def one(c):  # 결정 하나 (전체 기록과 결정별 PDF가 함께 씀)
    (no, ti, tg, why, opts, rec, rs, sel, ans, ref) = c
    b = []
    b.append(f'<h2 class="t">{no}. {il(ti)}</h2>' + (f'<div class="box" style="border-color:#c00;color:#900">변경 안내: {il(CHANGED[no])}</div>' if no in CHANGED else '') + f'<table class="info"><tr><td>대상</td><td>{il(tg)}</td></tr><tr><td>경위·질문 원문</td><td>{md(why)}</td></tr></table>')
    b.append('<table><tr><th style="width:44px">선택지</th><th>방식</th><th>장점</th><th>단점</th></tr>')
    for (l, m, p, n) in opts:
        st = ' style="background:#e3eefb"' if l == sel else ''
        b.append(f'<tr{st}><td class="n"{" style=font-weight:700" if l == rec else ""}>{l}</td><td>{il(m)}</td><td>{il(p)}</td><td>{il(n)}</td></tr>')
    b.append(f'</table><p><b>추천: {rec}.</b> {il(rs)}</p>')
    b.append(f'<table class="info"><tr><td>선택</td><td>{sel or "답변 전"}</td></tr><tr><td>사용자 답변</td><td>{il(ans)}</td></tr><tr><td>반영</td><td>{il(ref)}</td></tr></table>')

    return ''.join(b)


if __name__ == '__main__':
    done = sum(1 for c in C if c[7])
    b = ['<h1>시스템 (SYS) 컬럼 검토 결정 (SY-1~SY-%d)</h1>' % len(C),
         f'<div class="meta">자체 브랜드 패션 온라인몰 DB 설계 · MySQL 8.4 LTS (MY-1~MY-14) · 2026-12-05 (SY-33~SY-45는 2026-12-06) · {done}개 결정, {len(C)-done}개 답변 전 · 모두 추천안 (SY-1·SY-22는 B, SY-36은 A, SY-37~SY-40은 B, SY-41~SY-45는 A)</div>',
         '<div class="box">시스템 도메인 테이블 13개(1차 10, 2차 3)의 결정이다. SY-1~SY-26은 패턴 검토(축 9개) 뒤 결정 단계에서 7개 그룹으로 물은 질문이고, SY-27·SY-28은 다른 계정 질문과 비교한 뒤(SY-27 경위) 더 물은 질문이고, SY-29~SY-32는 법령 원문 대조(법률 검토) 뒤 물은 질문이며 (2026-12-05), SY-33~SY-35는 관리자 화면을 그린 뒤, SY-36~SY-40은 MySQL 시험과 [제안] 값 확정으로, SY-41~SY-45는 관리자·배치·알림 법률 검토가 넘긴 일로 물은 질문이다 (2026-12-06). '
         '패턴 검토 원문은 SY-1 경위에 있고, 질문 원문은 대화에서 낸 메시지를 줄이지 않고 옮겼다. 반영 때 공통코드 번호 겹침(SY-26)과 데이터 변경 대상 코드 길이(SY-6)를 다시 물은 답은 반영 칸에 적었다. 굵은 기호가 추천안이고, 추천은 참고용이다. 고른 안은 파란 행이다.</div>',
         '<h2>목록</h2><table><tr><th>번호</th><th>제목</th><th>대상</th><th>추천</th><th>선택</th></tr>']
    for c in C:
        b.append(f'<tr><td class="n">{c[0]}</td><td>{il(c[1])}</td><td>{il(c[2])}</td><td class="n">{c[5]}</td><td class="n">{c[7] or "답변 전"}</td></tr>')
    b.append('</table>')
    for c in C:
        b.append(one(c))
    html_ = f'<!doctype html><html lang="ko"><head><meta charset="utf-8"><title>시스템 컬럼 검토 결정</title><style>{CSS} body{{font-size:9.4pt}} h2.t{{page-break-before:auto;margin-top:22px}}</style></head><body>{"".join(b)}</body></html>'
    open(sys.argv[1], 'w', encoding='utf-8').write(html_)
    print(len(C))
