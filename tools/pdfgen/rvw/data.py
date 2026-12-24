# 리뷰(옛 RVW, 마케팅·전시 쪽 접두어 PRM) 테이블·컬럼 정의 (제안, 확정 전). 리뷰, 리뷰 미디어, 리뷰 신고, 리뷰 도움돼요 (모두 3차).
# 근거: 선행 4·6·17, 회원 12-2·24-5·24-7·24-8·24-11·28-5·28-12·29-3·37-2, 상품 결정 23 C·53 B·PC-21 B·PC-296 A, 주문 확인 사항(교환 뒤 사이즈), 프로모션 PM-26 A, 배치 BT-43 A, 전시 PM-80 A·PM-83 A, 리뷰 컬럼 검토 PM-101~PM-147 (2026-12-08, 법률 검토 PM-143~PM-147). 테이블 이름은 후보다.
# 컬럼: (물리명, 한글 논리명, 영문 논리명, 타입, NULL(N=NOT NULL, Y=허용), 기본값, 제약, 설명)
# 테이블의 cols는 [(컬럼 그룹 이름, [컬럼...]), ...] 순서 그대로가 규칙 8 순서다 (8-C A: 그룹도 중요도 순).
import os, sys, importlib.util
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

def qty(p, ko, en, desc, null='N', df='0', ck='CK (0 이상)'):
    return (p, ko, en, 'INT', null, df, ck, desc)

def ts(p, ko, en, desc, null='Y', ck=''):
    return (p, ko, en, TS, null, '', ck, desc)

def sort_sn(desc='화면 표시 순서. 작은 값이 앞. 같으면 ID 순.'):
    return ('SORT_SN', '정렬 순서', 'Sort Sequence', 'INT', 'N', '0', 'CK (0 이상)', desc)

def rowver():
    return ('ROW_VER', '행 버전', 'Row Version', 'INT', 'N', '0', 'CK (0 이상)', '관리자 화면 저장 때만 1 올리고 `WHERE ROW_VER = ?`로 동시 수정을 막는다. 배치·처리기 UPDATE는 올리지 않는다.')

def use_yn(desc='N이면 고객 화면에서 뺀다. 삭제와 따로 관리한다 (선행 4).'):
    return yn('USE_YN', '사용 여부', 'Use Yes or No', 'Y', desc)

def period(desc_s, desc_e, null='Y'):
    return [ts('DISPLAY_START_AT', '노출 시작 일시', 'Display Start At', desc_s, null=null),
            ts('DISPLAY_END_AT', '노출 종료 일시', 'Display End At', desc_e, ck='CK (테이블 수준)')]

def channel():
    return ('DISPLAY_CHANNEL_JSON', '노출 판매 채널 목록', 'Display Sales Channel List', 'JSON', 'Y', '', 'CK (테이블 수준), 다값 인덱스',
            'NULL이면 모든 채널. 값은 회원 `SALES_CHANNEL`(`PC`, `MOBILE_WEB`, `APP`, 선행 10)의 배열이다 (PM-76 A, 상품 미디어 노출 채널 PC-176 A와 같은 값). '
            'CK `JSON_SCHEMA_VALID`로 배열·값 3개만 허용, 조회는 `JSON_CONTAINS`·`MEMBER OF` 다값 인덱스. 예: `["APP"]` = 앱에서만.')

def approval():
    return [fk('AUTHOR_ADMIN_USER_ID', '작성 관리자 식별 번호', 'Author Administrator Identifier', 'SYS_ADMIN_USER', desc='처음 작성한 관리자 (PM-78 A). ' + _ADM),
            fk('APPROVER_ADMIN_USER_ID', '승인 관리자 식별 번호', 'Approver Administrator Identifier', 'SYS_ADMIN_USER', 'Y', extra='CK (테이블 수준)',
               desc='검수 대기를 승인한 관리자. 작성 관리자와 달라야 한다 (CK, PM-78 A). 다시 고쳐 검수 대기로 돌리면 비운다. ' + _ADM),
            ts('APPROVED_AT', '승인 일시', 'Approved At', '예약·공개·종료 상태면 필수 (CK, PM-78 A).', ck='CK (테이블 수준)')]

def status(desc):
    return [cd('DISPLAY_STATUS_CD', '전시 상태 코드', 'Display Status Code', desc=desc + ' 상태 변경은 범용 상태 이력 `SYS_STATUS_HIST`에 1행 (시스템 SY-3 A). 전이표는 정책명세 부록 (PM-59 A).'),
            ts('STATUS_CHANGED_AT', '상태 변경 일시', 'Status Changed At', '마지막 상태 변경 시각. 공개·종료는 기간 도래 배치(`PRM_DISPLAY_PUBLISH`)가 바꾼다.', null='N'),
            ('WITHDRAWN_REASON_CN', '철회 사유', 'Withdrawn Reason Content', 'VARCHAR(167)', 'Y', '', 'CK (테이블 수준)', '상태가 철회면 필수, 아니면 NULL (CK). 예: 혜택 문구 오류로 공개 중 철회.')]

def parent2(desc_c, desc_s):
    return [fk('DISPLAY_CATEGORY_ID', '전시 카테고리 식별 번호', 'Display Category Identifier', 'PRM_DISPLAY_CATEGORY', 'Y', extra='CK (테이블 수준)', desc=desc_c),
            fk('EXHIBITION_SECTION_ID', '기획전 섹션 식별 번호', 'Exhibition Section Identifier', 'PRM_EXHIBITION_SECTION', 'Y', extra='CK (테이블 수준)', desc=desc_s),
            ('PARENT_KEY_VAL', '부모 키 (생성)', 'Parent Key Value', 'VARCHAR(25)', 'N', '', '생성 컬럼 (STORED)',
             '`IF(DISPLAY_CATEGORY_ID IS NOT NULL, CONCAT(\'C:\', DISPLAY_CATEGORY_ID), CONCAT(\'S:\', EXHIBITION_SECTION_ID))` (MY-10 A). 부모 두 칸 중 하나만 채우므로 UK·조회에 이 값 하나를 쓴다 (PM-93 A).')]

_ADM = '관리자 FK 제약은 관리자 테이블 뒤 별도 Flyway 파일 (구현결정 IM-8 A).'
T = []
def table(**kw):
    kw.setdefault('idx', []); kw.setdefault('check', []); kw.setdefault('pii', False); kw.setdefault('ldel', False)
    T.append(kw)

# =========================================================== 1. 리뷰
table(t='PRM_REVIEW', ko='상품 리뷰', en='Product Review',
 desc='주문 상품 1건 = 리뷰 1개 (선행 17-1 A, `ORDER_ITEM_ID` UK). 배송 완료부터 정책값 기한 안에 회원만 쓴다 (PM-101 A, PM-102 A, PM-106 A). 선물 주문은 주문자가 쓴다 (PM-104 A). '
      '작성 당시 SKU·컬러명·사이즈명·체형·등급을 사본으로 둔다 (선행 17-2 B~17-5 B, PM-107 A~PM-111 A). 수정은 덮어쓰기 (선행 17-6 A). 상태 변경은 범용 상태 이력 `SYS_STATUS_HIST` (선행 6-1 C). '
      '예: 니트 `MS26STS002` 네이비 M, 별점 4, "작아요", 키 163·몸무게 52, 작성 당시 GOLD.',
 basis='선행 6-1 C·17, 회원 12-2·24·28-5·28-12·29-3·37-2, 상품 53 B·PC-21 B, 프로모션 PM-26 A, PM-101 A~PM-116 A, PM-121 A~PM-123 A, PM-126 A~PM-133 A, PM-136 A~PM-141 A',
 pk='대리 PK `REVIEW_ID` `AUTO_INCREMENT` (MY-1 A). 업무 키는 주문 상품 `ORDER_ITEM_ID` UK (선행 17-1 A)',
 delete='작성자 삭제·관리자 삭제는 상태로 남겨 `ORDER_ITEM_ID` UK가 재작성을 막는다 (PM-123 A). 주문 10년 삭제 배치가 주문 상품을 지우기 전에 미디어·신고·도움돼요부터 물리 삭제한다 (PM-140 A, 주문·배치 넘김)',
 part='없음 (미디어·신고·도움돼요가 FK로 가리킴, MY-7 A)', keep='주문 보관(주문 확정 + 10년)과 같다 (PM-140 A). 탈퇴 확정 때 작성자 비식별화·체형 NULL (PM-139 A)',
 cols=[
 ('식별', [
  ('REVIEW_ID', '리뷰 고유 식별 번호', 'Review Unique Identifier', ID, 'N', '', 'PK', '미디어·신고·도움돼요가 FK로 가리킨다.'),
  fk('ORDER_ITEM_ID', '주문 상품 식별 번호', 'Order Item Identifier', 'ORD_ORDER_ITEM', extra='UK',
     desc='주문 상품 1건당 리뷰 1개 (선행 17-1 A). 작성 조건: 배송 완료 일시가 있고, 배송 완료 + 정책값 `REVIEW_POLICY.REVIEW_WRITE_PERIOD`(90일) 안이고, 남은 수량(주문 − 취소 − 반품) ≥ 1 (PM-101 A~PM-103 A, 앱 검사). 기한은 컬럼 없이 주문 상품 배송 완료 일시로 계산.'),
  fk('MEMBER_ID', '작성 회원 식별 번호', 'Writer Member Identifier', 'MBR_MEMBER', 'Y', extra='CK (테이블 수준)',
     desc='작성 회원 = 주문 회원(선물 주문도 주문자, PM-104 A). 비회원 주문은 가입 뒤 CI로 회원에 연결되면 쓸 수 있다 (PM-106 A, 주문 OC-83 A). 탈퇴 확정 트랜잭션이 NULL로 바꾸고 화면은 "탈퇴한 회원" (PM-139 A, 회원 28-12). 계정 병합은 남는 계정 ID로 바꾼다 (회원 29-3).'),
 ]),
 ('상품 사본', [
  fk('STYLE_ID', '스타일 식별 번호', 'Style Identifier', 'PRD_STYLE', extra='복합 FK', desc='주문 상품의 스타일 (PM-111 A).'),
  ('STYLE_COLOR_ID', '스타일 컬러 식별 번호', 'Style Color Identifier', ID, 'N', '', '복합 FK',
   '(`STYLE_ID`, `STYLE_COLOR_ID`) → 상품 스타일 컬러 UK (PM-111 A, 상품 PC-266 A). 컬러 탭 필터·컬러별 수는 이 컬럼으로 조회 계산 (PM-134 A).'),
  fk('SKU_ID', 'SKU 식별 번호', 'SKU Identifier', 'PRD_SKU',
     desc='작성 시점에 끝난 교환이 있으면 마지막 교환의 새 SKU, 없으면 주문 상품 SKU (PM-107 A, 주문 확인 사항). 작성 뒤 교환이 끝나도 그대로이고 수정 때 다시 정한다. 스타일 소속은 앱 검사 + 매일 검증.'),
  ref('SOURCE_CLAIM_ITEM_ID', '교환 클레임 상품 식별 번호', 'Source Exchange Claim Item Identifier',
      desc='SKU를 교환 결과에서 가져왔으면 그 교환 클레임 상품 `CLM_CLAIM_ITEM.CLAIM_ITEM_ID`(이름 후보, 값 참조, 클레임 CL-39 A 방식). 아니면 NULL (PM-107 A).'),
  fk('REVIEW_GROUP_STYLE_ID', '리뷰 세대 묶음 스타일 식별 번호', 'Review Group Style Identifier', 'PRD_STYLE',
     desc='스타일의 캐리오버 첫 세대 `ORIGINAL_STYLE_ID`, 없으면 자기 스타일 ID (PM-132 A, 상품 PC-21 B). 상품 화면 목록·상품 캐시 합산 키. 첫 세대 정정은 매일 검증이 다시 맞춘다.'),
  ('COLOR_DISPLAY_NM_SNAPSHOT', '작성 당시 컬러명', 'Color Display Name Snapshot', 'VARCHAR(34)', 'N', '', '', '스타일 컬러 `COLOR_DISPLAY_NM` 사본 (선행 17-2 B). 예: 차콜 멜란지.'),
  ('SIZE_DISPLAY_NM_SNAPSHOT', '작성 당시 사이즈명', 'Size Display Name Snapshot', 'VARCHAR(20)', 'N', '', '', 'SKU 사이즈의 고객 표시 표기 사본 (선행 17-2 B, 회원 C-278 C). 예: M, 250.'),
 ]),
 ('체형 사본', [
  ('HEIGHT_CM_VAL', '작성 당시 키 (센티미터)', 'Height in Centimeters Snapshot', 'INT', 'Y', '', 'CK (100~230)',
   '회원 체형과 같은 항목·범위 (PM-108 A, 선행 17-4 A 정확한 수치). 작성 화면이 회원 값을 미리 채우고 이 리뷰에만 고칠 수 있다(착용자가 다를 때). 체형 동의가 없으면 NULL. 동의 철회·탈퇴 확정 때 NULL (회원 24-7, 28-5).'),
  ('WEIGHT_KG_VAL', '작성 당시 몸무게 (킬로그램)', 'Weight in Kilograms Snapshot', 'INT', 'Y', '', 'CK (25~250)', '같은 방식.'),
  ('USUAL_TOP_SIZE_CD', '작성 당시 평소 상의 사이즈 코드', 'Usual Top Size Code Snapshot', 'VARCHAR(20)', 'Y', '', '', '회원 `USUAL_TOP_SIZE_CD`와 같은 공통코드 그룹 값.'),
  ('USUAL_BOTTOM_SIZE_CD', '작성 당시 평소 하의 사이즈 코드', 'Usual Bottom Size Code Snapshot', 'VARCHAR(20)', 'Y', '', '', '같은 방식.'),
  ('USUAL_WAIST_SIZE_CD', '작성 당시 평소 허리 사이즈 코드', 'Usual Waist Size Code Snapshot', 'VARCHAR(20)', 'Y', '', '', '같은 방식.'),
  ('USUAL_SHOE_SIZE_CD', '작성 당시 평소 신발 사이즈 코드', 'Usual Shoe Size Code Snapshot', 'VARCHAR(20)', 'Y', '', '', '같은 방식. 공개 범위는 리뷰 행에 두지 않고 조회 때 회원 설정 `BODY_REVIEW_DISCLOSURE_CD`를 읽는다 (PM-109 A, 회원 24-8).'),
 ]),
 ('등급 사본', [
  fk('GRADE_ID', '작성 당시 회원 등급 기준 버전 식별 번호', 'Member Grade Version Identifier Snapshot', 'MBR_GRADE', 'Y', desc='작성 당시 등급 버전 (선행 17-5 B, PM-110 A). 탈퇴 뒤에도 통계용으로 남긴다.'),
  ('GRADE_DISPLAY_NM_SNAPSHOT', '작성 당시 등급 표시 이름', 'Member Grade Display Name Snapshot', 'VARCHAR(34)', 'Y', '', '', '`MBR_GRADE.GRADE_NM` 사본 (PM-110 A). 등급 행이 바뀌어도 작성 당시 이름이 보인다. 예: 골드.'),
 ]),
 ('평가', [
  ('RATING_VAL', '별점', 'Rating Value', 'TINYINT', 'N', '', 'CK (1~5)', '1~5 정수 (PM-112 A). 상품 평균 평점 캐시 `DECIMAL(2,1)`과 맞는다.'),
  cd('SIZE_FEEDBACK_CD', '사이즈 체감 코드', 'Size Feedback Code', 'Y', n=20,
     desc='작아요·정사이즈·커요 (회원 24-11 필수, PM-113 A). 사이즈 체계가 없는 상품(가방·잡화)만 NULL, 그 판정은 앱 검사. 상품 캐시 3개(`SIZE_FEEDBACK_SMALL_CNT` 등)와 1:1.'),
  ('DETAIL_RATING_JSON', '세부 평가', 'Detail Rating JSON', 'JSON', 'Y', '', '',
   '항목 코드 → 값 코드 객체 (PM-114 A). 항목 정의는 공통코드 그룹 `REVIEW_DETAIL_RATING_ITEM`(`ATTR`에 적용 관리 분류 대분류·값 목록), 관리 분류에 맞는 항목인지는 앱 검사. 예: `{"THICKNESS":"MEDIUM","STRETCH":"YES"}`.'),
  ('REVIEW_BODY_CN', '리뷰 본문', 'Review Body Content', 'VARCHAR(1000)', 'Y', '', 'CK (테이블 수준)',
   '작성 때 필수(앱), 작성자 삭제 뒤 내용 비움 일시가 채워질 때만 NULL (CK, PM-123 A). 글자 단위 1,000자 (PM-115 A, MY-3 B). 최소 글자 수는 정책값 `REVIEW_MIN_BODY_LENGTH`(10) 앱 검사. 작성·수정 때 금칙어(전시 검색 사전 `BLOCKED`)면 저장 거부, 연락처·계좌·URL 패턴이면 숨김 `PERSONAL_INFO_EXPOSED`로 저장 (PM-116 A).'),
  yn('PHOTO_REVIEW_YN', '포토 리뷰 여부 (캐시)', 'Photo Review Yes or No Cache', 'N',
     '게시 상태 미디어가 1개 이상이면 Y (PM-118 A). 미디어 추가·삭제·숨김 트랜잭션이 함께 고치고 매일 검증. 포토 필터·적립 계기 판정이 읽는다.'),
 ]),
 ('게시 상태', [
  cd('REVIEW_STATUS_CD', '리뷰 상태 코드', 'Review Status Code', n=20, ck='CK (값 목록), CK (테이블 수준)',
     desc='게시, 숨김, 작성자 삭제, 관리자 삭제 (PM-121 A). 숨김 → 게시만 되돌림, 삭제는 끝 상태. UPDATE 조건에 이전 상태. 상태 변경마다 `SYS_STATUS_HIST` 1행 (선행 6-1 C).'),
  ts('STATUS_CHANGED_AT', '상태 변경 일시', 'Status Changed At', '마지막 상태 변경 시각.', null='N'),
  ts('CONTENT_PURGE_DUE_AT', '내용 비움 예정 일시', 'Content Purge Due At',
     '작성자 삭제 시각 + 정책값 `REVIEW_DELETED_CONTENT_RETENTION`(30일). 일 배치가 지나면 본문·세부 평가·답글을 비우고 미디어 파일·행을 지운다 (PM-123 A, PM-120 A, 배치 넘김). 작성자 삭제면 필수 (CK).', ck='CK (테이블 수준)'),
  ts('CONTENT_PURGED_AT', '내용 비움 일시', 'Content Purged At', '일 배치가 본문을 비운 시각. 별점·사이즈 체감은 남는다(집계는 게시 상태만이라 영향 없음).', ck='CK (테이블 수준)'),
  cd('HIDDEN_REASON_CD', '숨김 사유 코드', 'Hidden Reason Code', 'Y', n=30, ck='CK (값 목록), CK (테이블 수준)',
     desc='숨김·관리자 삭제면 필수, 아니면 NULL (CK, PM-122 A). 값 목록이 곧 21조의4 공개 삭제 기준. 반품 완료 `ORDER_RETURNED`(PM-103 A), 신고 누적 `REPORT_ACCUMULATED`(PM-125 A).'),
  ('HIDDEN_REASON_DETAIL_CN', '숨김 사유 상세', 'Hidden Reason Detail Content', 'VARCHAR(167)', 'Y', '', 'CK (테이블 수준)', '사유가 기타면 필수 (CK).'),
  fk('HIDDEN_BY_ADMIN_USER_ID', '숨김 처리 관리자 식별 번호', 'Hidden By Administrator Identifier', 'SYS_ADMIN_USER', 'Y',
     desc='관리자가 숨기거나 지웠을 때. 자동 숨김(신고 누적·개인정보 패턴·반품·제재)은 NULL. ' + _ADM),
  qty('OPEN_REPORT_CNT', '처리 전 신고 수 (캐시)', 'Open Report Count Cache',
      '처리 결과가 대기인 신고 수. 신고·처리 트랜잭션이 리뷰 행을 잠그고 ±1, 정책값 `REVIEW_REPORT_HIDE_CNT`(5) 이상이면 같은 트랜잭션에서 숨김 (PM-124 A, PM-125 A). 매일 검증.'),
 ]),
 ('권리침해 임시조치', [
  ts('TEMP_MEASURE_END_AT', '임시조치 종료 일시', 'Temporary Measure End At',
     '숨김 사유가 권리침해 임시조치면 필수, 아니면 NULL (CK). 숨김 시각 + 정책값 `REVIEW_TEMP_MEASURE_PERIOD`(30일, 정보통신망법 44조의2 4항 상한)이고 상태 변경 일시 + 30일을 넘을 수 없다 (CK, PM-143 A). '
     '만료 때 재게시 요청이 없으면 일 배치가 관리자 삭제로 바꾸고 이 값과 사유는 남긴다. 만료 정책값 `REVIEW_TEMP_MEASURE_ALERT_DAYS`(3일) 전 담당 알림 (PM-144 A, 배치 넘김).', ck='CK (테이블 수준)'),
  fk('RIGHTS_REQUEST_INQUIRY_ID', '권리침해 요청 접수 문의 식별 번호', 'Rights Infringement Request Inquiry Identifier', 'CLM_INQUIRY', 'Y',
      desc='삭제 요청을 받은 고객센터 문의(업무 구분 권리침해 `RIGHTS_INFRINGEMENT`, 대상 리뷰 필수, 고객센터 CL-44 A·CL-83 A). 비회원 신청인도 고객센터로 받고 신청인 통지 수단은 문의 행의 결과 통지 수단이다(CL-89 A). 숨김 사유가 권리침해 임시조치면 필수 (CK, PM-143 A). 문의 행은 리뷰가 가리키는 동안 남는다(CL-80 A, PM-148 A).'),
 ]),
 ('이의제기', [
  ts('OBJECTION_AT', '이의제기 일시', 'Objection At', '숨김 사유의 `ATTR` 이의제기 가능일 때만, 숨김 1회당 1번 (PM-126 A, 앱 검사). 권리침해 임시조치면 이 칸이 작성자의 재게시 요청이고 관리자가 임시조치 종료 전에 판단한다 (PM-144 A). 다시 게시되면 다음 숨김을 위해 이 그룹을 비우지 않고 다음 이의제기 때 덮어쓴다(이력은 상태 이력).', ck='CK (테이블 수준)'),
  ('OBJECTION_CN', '이의제기 내용', 'Objection Content', 'VARCHAR(334)', 'Y', '', 'CK (테이블 수준)', '이의제기 일시와 함께 NULL / NOT NULL (CK).'),
  cd('OBJECTION_RESULT_CD', '이의제기 처리 결과 코드', 'Objection Result Code', 'Y', n=20, ck='CK (값 목록), CK (테이블 수준)', desc='인정(다시 게시)·기각. 결과가 있으면 이의제기 일시·처리 일시 필수 (CK). 결과는 작성자 알림 (알림 넘김).'),
  ts('OBJECTION_PROCESSED_AT', '이의제기 처리 일시', 'Objection Processed At', '결과와 함께 NULL / NOT NULL (CK).', ck='CK (테이블 수준)'),
  fk('OBJECTION_PROCESSED_BY_ADMIN_USER_ID', '이의제기 처리 관리자 식별 번호', 'Objection Processed By Administrator Identifier', 'SYS_ADMIN_USER', 'Y', desc=_ADM),
 ]),
 ('수정', [
  ts('LAST_EDITED_AT', '마지막 수정 일시', 'Last Edited At', '작성자 수정 시각. 화면 "수정됨" 표시. 작성 기한 안에서만, 숨김·삭제 상태면 수정 불가 (PM-127 A). 수정 때 SKU·체형·등급 사본을 다시 정한다.'),
  qty('EDIT_CNT', '수정 횟수', 'Edit Count', '횟수 제한 없음 (PM-127 A).'),
  ts('AGGREGATE_CHANGED_AT', '집계 영향 변경 일시', 'Aggregate Affecting Change At', '작성·상태·별점·사이즈 체감·세대 묶음 키가 바뀐 시각. 상품 캐시 배치가 이 시각으로 바뀐 스타일만 다시 집계 (PM-131 A).', null='N'),
 ]),
 ('판매자 답글', [
  ('SELLER_REPLY_CN', '판매자 답글', 'Seller Reply Content', 'VARCHAR(1000)', 'Y', '', 'CK (테이블 수준)', '답글 1개, 덮어쓰기 (PM-129 A). 내용 변경은 데이터 변경 로그(시스템 넘김). 답글을 달면 작성자 알림.'),
  fk('SELLER_REPLY_ADMIN_USER_ID', '답글 작성 관리자 식별 번호', 'Seller Reply Administrator Identifier', 'SYS_ADMIN_USER', 'Y', extra='CK (테이블 수준)', desc='답글과 함께 NULL / NOT NULL (CK). ' + _ADM),
  ts('SELLER_REPLY_AT', '답글 일시', 'Seller Reply At', '처음 답글 시각. 답글과 함께 NULL / NOT NULL (CK).', ck='CK (테이블 수준)'),
  ts('SELLER_REPLY_UPDATED_AT', '답글 수정 일시', 'Seller Reply Updated At', '마지막 답글 수정 시각.'),
 ]),
 ('베스트·반응', [
  ts('BEST_SELECTED_AT', '베스트 선정 일시', 'Best Selected At', 'NULL이면 베스트 아님 (PM-130 A). 선정 관리자와 함께 NULL / NOT NULL (CK). 지급은 결제 적립 원장 관리자 지급 `ADMIN_GRANT` (배치 BT-43 A). 상품 화면은 베스트 먼저. 선정은 별점과 무관하고 기준·적립 금액은 리뷰 운영 정책 공지에 공개, 임직원 구매 리뷰는 선정하지 않는다 (PM-146 A, PM-145 A).', ck='CK (테이블 수준)'),
  fk('BEST_SELECTED_BY_ADMIN_USER_ID', '베스트 선정 관리자 식별 번호', 'Best Selected By Administrator Identifier', 'SYS_ADMIN_USER', 'Y', extra='CK (테이블 수준)', desc=_ADM),
  qty('HELPFUL_CNT', '도움돼요 수 (캐시)', 'Helpful Count Cache', '도움돼요 행 INSERT·DELETE 트랜잭션이 ±1, 매일 검증 (PM-128 A). 도움 많은 순 정렬.'),
 ]),
 ('적립·대가 표시', [
  ref('POINT_LEDGER_ID', '리뷰 적립 원장 식별 번호', 'Review Point Ledger Identifier',
      desc='이벤트 적립으로 넣은 결제 적립 원장 `PAY_POINT_LEDGER` 적립 행 (값 참조, PM-136 A, 프로모션 PM-26 A, 배치 BT-43 A). 반품 숨김·관리자 확정 숨김·작성자 삭제면 같은 트랜잭션이 회수(예정이면 취소, 확정이면 회수 차감, 잔액 부족분은 운영 알림), 포토 → 일반이면 차액 회수 (결제 넘김). 신고 누적 임시 숨김은 회수 안 함.'),
  cd('POINT_TRIGGER_CD', '적립 계기 코드', 'Point Trigger Code', 'Y', n=30, ck='CK (값 목록), CK (테이블 수준)',
     desc='리뷰 작성·포토 리뷰 작성 (프로모션 `ACCRUAL_TRIGGER_CD` 같은 이름의 값). 적립 원장 ID와 함께 NULL / NOT NULL (CK).'),
  cd('COMPENSATION_TYPE_CD', '대가 유형 코드', 'Compensation Type Code', n=20, ck='CK (값 목록), CK (테이블 수준)',
     desc='없음(기본)·적립금·체험단·임직원 구매·기타 (PM-137 A, PM-145 A, 부당한 표시·광고 고시 Ⅱ 3-나(2)). 모든 구매자에게 같은 조건인 이벤트 적립은 "없음"으로 두고 리뷰 목록 상단 일괄 안내로 갈음, 체험단은 리뷰마다 표시 [확인 필요: 법무].'),
  ('COMPENSATION_DISCLOSURE_DESC', '대가 표시 문구', 'Compensation Disclosure Description', 'VARCHAR(50)', 'Y', '', 'CK (테이블 수준)',
   '대가 유형이 없음이 아니면 필수 (CK, PM-137 A, 전시 PM-98 A와 같은 방식). 예: 체험단으로 상품을 무료로 받았습니다.'),
 ]),
 ('비식별화', [
  ts('WRITER_DEIDENTIFIED_AT', '작성자 비식별화 일시', 'Writer De-identified At',
     '탈퇴 확정 트랜잭션이 회원 ID·체형 사본을 NULL로 바꾸고 미디어 행에 파일 삭제 예정 일시(정책값 30일)를 채우며(비식별화된 리뷰의 사진은 화면에 내지 않음, PM-139 A의 "사진 숨김"을 이렇게 해석), 그 회원의 신고·도움돼요 행을 지우고 이 시각을 넣는다 (PM-139 A, 회원 28-5·28-12, 회원 넘김). `MEMBER_ID` NULL ⇔ 이 값 NOT NULL (CK).', ck='CK (테이블 수준)'),
 ]),
 ('운영', [rowver()]),
 ],
 idx=['UK `UK_PRM_REVIEW_ORDER_ITEM_ID` (`ORDER_ITEM_ID`) (선행 17-1 A)',
      'FK `FK_PRM_REVIEW_STYLE_COLOR` (`STYLE_ID`, `STYLE_COLOR_ID`) → `PRD_STYLE_COLOR` (`STYLE_ID`, `STYLE_COLOR_ID`) UK (복합 FK, PM-111 A)',
      'IX `IX_PRM_REVIEW_GROUP_STATUS_CREATED` (`REVIEW_GROUP_STYLE_ID`, `REVIEW_STATUS_CD`, `CREATED_AT`) (최신순, PM-135 A)',
      'IX `IX_PRM_REVIEW_GROUP_STATUS_HELPFUL` (`REVIEW_GROUP_STYLE_ID`, `REVIEW_STATUS_CD`, `HELPFUL_CNT`) (도움 많은 순)',
      'IX `IX_PRM_REVIEW_GROUP_STATUS_PHOTO` (`REVIEW_GROUP_STYLE_ID`, `REVIEW_STATUS_CD`, `PHOTO_REVIEW_YN`) (포토 필터)',
      'IX `IX_PRM_REVIEW_STYLE_COLOR` (`STYLE_ID`, `STYLE_COLOR_ID`) (복합 FK, 컬러별 수)',
      'IX `IX_PRM_REVIEW_AGGREGATE_CHANGED_AT` (`AGGREGATE_CHANGED_AT`) (상품 캐시 배치, PM-131 A)', 'IX `IX_PRM_REVIEW_CONTENT_PURGE_DUE_AT` (`CONTENT_PURGE_DUE_AT`) (내용 비움 배치)', 'IX `IX_PRM_REVIEW_TEMP_MEASURE_END_AT` (`TEMP_MEASURE_END_AT`) (임시조치 만료 배치, PM-144 A)',
      'IX `IX_PRM_REVIEW_MEMBER_ID` (`MEMBER_ID`, FK, 내 리뷰·탈퇴·병합)', 'IX `IX_PRM_REVIEW_SKU_ID` (`SKU_ID`, FK)', 'IX `IX_PRM_REVIEW_GRADE_ID` (`GRADE_ID`, FK)',
      'IX `IX_PRM_REVIEW_HIDDEN_BY_ADMIN_USER_ID` (`HIDDEN_BY_ADMIN_USER_ID`, FK)', 'IX `IX_PRM_REVIEW_RIGHTS_REQUEST_INQUIRY_ID` (`RIGHTS_REQUEST_INQUIRY_ID`, FK, PM-148 A)', 'IX `IX_PRM_REVIEW_OBJECTION_ADMIN` (`OBJECTION_PROCESSED_BY_ADMIN_USER_ID`, FK, 원래 이름 `IX_PRM_REVIEW_OBJECTION_PROCESSED_BY_ADMIN_USER_ID`)',
      'IX `IX_PRM_REVIEW_SELLER_REPLY_ADMIN_USER_ID` (`SELLER_REPLY_ADMIN_USER_ID`, FK)', 'IX `IX_PRM_REVIEW_BEST_SELECTED_BY_ADMIN_USER_ID` (`BEST_SELECTED_BY_ADMIN_USER_ID`, FK)'],
 check=['`(REVIEW_STATUS_CD IN (\'HIDDEN\', \'DELETED_BY_ADMIN\')) = (HIDDEN_REASON_CD IS NOT NULL)` (PM-121 A, PM-122 A)',
        '`HIDDEN_REASON_CD IS NULL OR HIDDEN_REASON_CD <> \'OTHER\' OR HIDDEN_REASON_DETAIL_CN IS NOT NULL`',
        '`(REVIEW_STATUS_CD = \'DELETED_BY_WRITER\') = (CONTENT_PURGE_DUE_AT IS NOT NULL)`이고 `CONTENT_PURGED_AT IS NULL OR CONTENT_PURGE_DUE_AT IS NOT NULL`이고 `(REVIEW_BODY_CN IS NULL) = (CONTENT_PURGED_AT IS NOT NULL)` (PM-123 A)',
        '`(MEMBER_ID IS NULL) = (WRITER_DEIDENTIFIED_AT IS NOT NULL)` (PM-139 A)',
        '`(HIDDEN_REASON_CD <=> \'RIGHTS_INFRINGEMENT_TEMP\') = (TEMP_MEASURE_END_AT IS NOT NULL)`이고 `TEMP_MEASURE_END_AT IS NULL OR (RIGHTS_REQUEST_INQUIRY_ID IS NOT NULL AND TEMP_MEASURE_END_AT <= STATUS_CHANGED_AT + INTERVAL 30 DAY)` (PM-143 A, 정보통신망법 44조의2 4항. 임시조치 뒤 관리자 삭제로 바뀌면 상태 변경 일시가 늦어지므로 비교는 숨김 때 상태 변경 일시 기준 앱 검사도 함께)',
        '`(OBJECTION_AT IS NULL) = (OBJECTION_CN IS NULL)`이고 `(OBJECTION_RESULT_CD IS NULL) = (OBJECTION_PROCESSED_AT IS NULL)`이고 `OBJECTION_RESULT_CD IS NULL OR OBJECTION_AT IS NOT NULL` (PM-126 A)',
        '`(SELLER_REPLY_CN IS NULL) = (SELLER_REPLY_ADMIN_USER_ID IS NULL)`이고 `(SELLER_REPLY_CN IS NULL) = (SELLER_REPLY_AT IS NULL)` (PM-129 A)',
        '`(BEST_SELECTED_AT IS NULL) = (BEST_SELECTED_BY_ADMIN_USER_ID IS NULL)` (PM-130 A)',
        '`(POINT_LEDGER_ID IS NULL) = (POINT_TRIGGER_CD IS NULL)` (PM-136 A)',
        '`(COMPENSATION_TYPE_CD <> \'NONE\') = (COMPENSATION_DISCLOSURE_DESC IS NOT NULL)` (PM-137 A)'])

# =========================================================== 2. 리뷰 미디어
table(t='PRM_REVIEW_MEDIA', ko='리뷰 미디어', en='Review Media',
 desc='리뷰 사진·영상 1개 = 1행 (선행 6-2 B, PM-117 A). 리뷰당 정책값 `REVIEW_MEDIA_MAX_CNT`(5개, 영상은 `REVIEW_VIDEO_MAX_CNT` 1개) 앱 검사. 사진마다 숨길 수 있다 (PM-119 A). '
      '숨김은 파일을 남기고, 작성자 삭제·탈퇴 때는 행을 바로 지우지 않고(노출 상태 그대로, 리뷰 상태·비식별화로 화면에서 빠짐) 파일 삭제 예정 일시를 채워 일 배치가 파일과 행을 함께 지운다 (PM-120 A는 "행을 지우고 파일은 배치", 행이 없으면 배치가 파일을 찾지 못해 행을 남기는 것으로 해석, PM-123 A). 예: 리뷰 1의 사진 3장 중 2번이 타 브랜드 로고로 숨김.',
 basis='선행 6-2 B, PM-117 A~PM-120 A, PM-139 A',
 pk='대리 PK `REVIEW_MEDIA_ID` `AUTO_INCREMENT` (MY-1 A). UK (리뷰, 순서)',
 delete='물리 삭제. 파일 삭제 예정 일시가 지나면 일 배치가 파일을 지우고 행을 지운다 (PM-120 A, 배치 넘김). 리뷰를 물리 삭제할 때 먼저',
 part='없음', keep='숨김 사진은 정책값 `REVIEW_HIDDEN_MEDIA_RETENTION`(1년), 작성자 삭제·탈퇴 사진은 `REVIEW_DELETED_CONTENT_RETENTION`(30일) 뒤 파일 삭제',
 cols=[
 ('식별', [
  ('REVIEW_MEDIA_ID', '리뷰 미디어 고유 식별 번호', 'Review Media Unique Identifier', ID, 'N', '', 'PK', ''),
  fk('REVIEW_ID', '리뷰 식별 번호', 'Review Identifier', 'PRM_REVIEW', extra='UK1'),
  sort_sn('리뷰 안 순서. UK1 (리뷰, 순서).'),
 ]),
 ('파일', [
  cd('MEDIA_KIND_CD', '미디어 종류 코드', 'Media Kind Code', n=20, ck='CK (값 목록), CK (테이블 수준)', desc='사진·영상 (PM-117 A).'),
  ('FILE_PATH_VAL', '파일 경로', 'File Path Value', 'VARCHAR(500)', 'N', '', '', '스토리지 경로만 저장 (전시 PM-67 A와 같은 방식). 파일이 지워지면 행도 지운다.'),
  qty('VIDEO_DURATION_SEC_CNT', '영상 재생 시간 (초)', 'Video Duration Seconds', '영상이면 필수, 사진이면 NULL (CK). 길이·용량 한도는 업로드 서버 검사.', null='Y', df='', ck='CK (1 이상), CK (테이블 수준)'),
  ('VIDEO_THUMBNAIL_PATH_VAL', '영상 썸네일 경로', 'Video Thumbnail Path Value', 'VARCHAR(500)', 'Y', '', 'CK (테이블 수준)', '영상이면 필수, 사진이면 NULL (CK).'),
 ]),
 ('마케팅 활용 동의', [
  yn('MARKETING_USE_CONSENT_YN', '마케팅 활용 동의 여부', 'Marketing Use Consent Yes or No', 'N',
     '이 사진·영상을 리뷰 밖(상품 상세 상단, 전시 콘텐츠, SNS 광고)에 써도 되는지. 작성 화면에서 따로 체크받고 철회할 수 있다. Y인 것만 전시 콘텐츠 등에서 고를 수 있고, 철회하면 쓰고 있는 곳에 알리고 새 사용을 막는다 (PM-147 A). 전시 콘텐츠는 본문 블록 출처 키 `reviewMediaId`로 찾아 사용 허용 종료를 당긴다 (PM-149 A). 리뷰 안 노출은 동의가 필요 없다.'),
  ts('MARKETING_USE_CONSENTED_AT', '마케팅 활용 동의 일시', 'Marketing Use Consented At', '동의 Y ⇔ NOT NULL (CK). 철회하면 N과 NULL (PM-147 A).', ck='CK (테이블 수준)'),
 ]),
 ('노출', [
  cd('MEDIA_DISPLAY_STATUS_CD', '미디어 노출 상태 코드', 'Media Display Status Code', n=20, ck='CK (값 목록), CK (테이블 수준)', desc='게시·숨김 (PM-119 A). 바뀌면 같은 트랜잭션에서 리뷰 포토 여부 캐시 (PM-118 A).'),
  cd('HIDDEN_REASON_CD', '숨김 사유 코드', 'Hidden Reason Code', 'Y', n=30, ck='CK (값 목록), CK (테이블 수준)', desc='숨김이면 필수 (CK). 리뷰 숨김 사유 그룹 재사용 (반영 해석). 자동 이미지 검수 결과도 이 칸 (PM-119 A).'),
  fk('HIDDEN_BY_ADMIN_USER_ID', '숨김 처리 관리자 식별 번호', 'Hidden By Administrator Identifier', 'SYS_ADMIN_USER', 'Y', desc='자동 숨김이면 NULL. ' + _ADM),
  ts('HIDDEN_AT', '숨김 일시', 'Hidden At', '숨김이면 필수 (CK).', ck='CK (테이블 수준)'),
  ts('FILE_DELETE_DUE_AT', '파일 삭제 예정 일시', 'File Delete Due At', '숨김 + `REVIEW_HIDDEN_MEDIA_RETENTION`, 작성자 삭제·탈퇴 + `REVIEW_DELETED_CONTENT_RETENTION`. 다시 게시되면 비움. 일 배치가 지나면 파일·행 삭제 (PM-120 A).'),
 ]),
 ],
 idx=['UK `UK_PRM_REVIEW_MEDIA_REVIEW_SORT` (`REVIEW_ID`, `SORT_SN`) (원래 이름 `UK_PRM_REVIEW_MEDIA_REVIEW_ID_SORT_SN`)',
      'IX `IX_PRM_REVIEW_MEDIA_FILE_DELETE_DUE_AT` (`FILE_DELETE_DUE_AT`) (파일 정리 배치)', 'IX `IX_PRM_REVIEW_MEDIA_HIDDEN_BY_ADMIN_USER_ID` (`HIDDEN_BY_ADMIN_USER_ID`, FK)'],
 check=['`(MEDIA_KIND_CD = \'VIDEO\') = (VIDEO_DURATION_SEC_CNT IS NOT NULL)`이고 `(MEDIA_KIND_CD = \'VIDEO\') = (VIDEO_THUMBNAIL_PATH_VAL IS NOT NULL)` (PM-117 A)',
        '`(MEDIA_DISPLAY_STATUS_CD = \'HIDDEN\') = (HIDDEN_REASON_CD IS NOT NULL)`이고 `(MEDIA_DISPLAY_STATUS_CD = \'HIDDEN\') = (HIDDEN_AT IS NOT NULL)` (PM-119 A)',
        '`(MARKETING_USE_CONSENT_YN = \'Y\') = (MARKETING_USE_CONSENTED_AT IS NOT NULL)` (PM-147 A)'])

# =========================================================== 3. 리뷰 신고
table(t='PRM_REVIEW_REPORT', ko='리뷰 신고', en='Review Report',
 desc='다른 고객의 리뷰 신고. 회원 1명이 리뷰 1개에 1번 (복합 PK, PM-124 A). 처리 전 신고 수가 정책값 이상이면 신고 트랜잭션이 리뷰를 숨긴다 (PM-125 A). 관리자가 기각하면 다시 게시하고 그 신고들을 기각으로 처리한다. '
      '예: 리뷰 1에 회원 3명이 "광고"로 신고.',
 basis='PM-124 A, PM-125 A, PM-139 A',
 pk='복합 PK (`REVIEW_ID`, `REPORTER_MEMBER_ID`) (선행 1: 단순 연결 관계)',
 delete='물리 삭제(회원 소유 목록, 선행 4). 신고자 탈퇴 확정 때 그 회원 행 삭제 (PM-139 A). 리뷰를 물리 삭제할 때 먼저',
 part='없음', keep='리뷰와 같이',
 cols=[
 ('식별', [
  fk('REVIEW_ID', '리뷰 식별 번호', 'Review Identifier', 'PRM_REVIEW', extra='PK'),
  fk('REPORTER_MEMBER_ID', '신고 회원 식별 번호', 'Reporter Member Identifier', 'MBR_MEMBER', extra='PK', desc='본인 리뷰는 신고 불가 (앱 검사).'),
 ]),
 ('신고', [
  cd('REPORT_REASON_CD', '신고 사유 코드', 'Report Reason Code', n=30, desc='리뷰 숨김 사유 그룹 재사용. 고객이 고를 수 있는 값은 욕설·비방, 개인정보 노출, 광고·홍보, 상품과 무관, 저작권·초상권, 기타 (앱 검사).'),
  ('REPORT_DETAIL_CN', '신고 상세', 'Report Detail Content', 'VARCHAR(167)', 'Y', '', '', '기타면 필수 (앱).'),
 ]),
 ('처리', [
  cd('REPORT_RESULT_CD', '신고 처리 결과 코드', 'Report Result Code', n=20, ck='CK (값 목록), CK (테이블 수준)', desc='대기(기본)·인정·기각. 대기가 아니면 처리 일시 필수 (CK). 대기 → 다른 값이 될 때 리뷰 처리 전 신고 수 −1.'),
  ts('PROCESSED_AT', '처리 일시', 'Processed At', '결과가 대기가 아니면 필수 (CK).', ck='CK (테이블 수준)'),
  fk('PROCESSED_BY_ADMIN_USER_ID', '처리 관리자 식별 번호', 'Processed By Administrator Identifier', 'SYS_ADMIN_USER', 'Y', desc=_ADM),
 ]),
 ],
 idx=['IX `IX_PRM_REVIEW_REPORT_REPORTER_MEMBER_ID` (`REPORTER_MEMBER_ID`, FK, 탈퇴 정리)', 'IX `IX_PRM_REVIEW_REPORT_RESULT` (`REPORT_RESULT_CD`, `CREATED_AT`) (관리자 대기열)',
      'IX `IX_PRM_REVIEW_REPORT_PROCESSED_BY_ADMIN_USER_ID` (`PROCESSED_BY_ADMIN_USER_ID`, FK)'],
 check=['`(REPORT_RESULT_CD = \'PENDING\') = (PROCESSED_AT IS NULL)` (PM-124 A)'])

# =========================================================== 4. 리뷰 도움돼요
table(t='PRM_REVIEW_HELPFUL', ko='리뷰 도움돼요', en='Review Helpful',
 desc='"도움돼요" 1회 = 1행 (PM-128 A). 누르면 INSERT, 취소면 DELETE이고 같은 트랜잭션에서 리뷰 `HELPFUL_CNT` ±1. 본인 리뷰는 불가 (앱 검사). 예: 리뷰 1에 회원 2·3.',
 basis='PM-128 A, PM-139 A',
 pk='복합 PK (`REVIEW_ID`, `MEMBER_ID`) (선행 1: 단순 연결 관계)',
 delete='물리 삭제(회원 소유 목록, 선행 4). 회원 탈퇴 확정 때 그 회원 행 삭제 (PM-139 A)',
 part='없음', keep='리뷰와 같이',
 cols=[
 ('식별', [
  fk('REVIEW_ID', '리뷰 식별 번호', 'Review Identifier', 'PRM_REVIEW', extra='PK'),
  fk('MEMBER_ID', '회원 식별 번호', 'Member Identifier', 'MBR_MEMBER', extra='PK', desc='누른 시각은 시스템 컬럼 `CREATED_AT`.'),
 ]),
 ],
 idx=['IX `IX_PRM_REVIEW_HELPFUL_MEMBER_ID` (`MEMBER_ID`, FK, 탈퇴 정리)'])

TABLE_GROUPS = [
 ('리뷰', ['PRM_REVIEW', 'PRM_REVIEW_MEDIA']),
 ('신고·반응', ['PRM_REVIEW_REPORT', 'PRM_REVIEW_HELPFUL']),
]

def vals(*v): return [(a, b, c, d, i) for i, (a, b, c, d) in enumerate(v, 1)]

_HIDDEN = vals(
   ('ABUSIVE', '욕설·비방', 'Abusive', '이의제기 가능'),
   ('PERSONAL_INFO_EXPOSED', '개인정보 노출', 'Personal Information Exposed', '연락처·계좌·URL 패턴이면 자동 숨김 (PM-116 A), 이의제기 가능'),
   ('ADVERTISEMENT', '광고·홍보', 'Advertisement', '이의제기 가능'),
   ('UNRELATED', '상품과 무관', 'Unrelated', '이의제기 가능'),
   ('COPYRIGHT_PORTRAIT', '저작권·초상권 침해', 'Copyright or Portrait Right', '이의제기 가능'),
   ('REPORT_ACCUMULATED', '신고 누적', 'Report Accumulated', '자동 숨김 (PM-125 A), 이의제기 가능'),
   ('ORDER_RETURNED', '반품 완료', 'Order Returned', '반품 완료 트랜잭션이 자동 숨김 (PM-103 A), 이의제기 불가'),
   ('SANCTIONED', '작성 제한 제재', 'Sanctioned', '관리자 숨김 (회원 12-2), 이의제기 불가'),
   ('RIGHTS_INFRINGEMENT_TEMP', '권리침해 임시조치', 'Rights Infringement Temporary Measure', '삭제 요청을 받아 30일 이내 접근 차단, 본문 자리에 공시 문구 (정보통신망법 44조의2, PM-143 A), 재게시 요청 가능 (PM-144 A)'),
   ('OTHER', '기타', 'Other', '상세 필수, 이의제기 가능'))
CODES = {
 'SIZE_FEEDBACK_CD': vals(
   ('SMALL', '작아요', 'Small', '상품 `SIZE_FEEDBACK_SMALL_CNT`'),
   ('TRUE_TO_SIZE', '정사이즈', 'True to Size', '상품 `SIZE_FEEDBACK_TRUE_TO_SIZE_CNT`'),
   ('LARGE', '커요', 'Large', '상품 `SIZE_FEEDBACK_LARGE_CNT`')),
 'REVIEW_STATUS_CD': vals(
   ('PUBLISHED', '게시', 'Published', '집계에 들어감 (PM-133 A)'),
   ('HIDDEN', '숨김', 'Hidden', '사유 필수. 신고 누적 숨김만 평점·체감 집계에 남김 (PM-133 A)'),
   ('DELETED_BY_WRITER', '작성자 삭제', 'Deleted by Writer', '끝 상태, 재작성 불가 (PM-123 A)'),
   ('DELETED_BY_ADMIN', '관리자 삭제', 'Deleted by Administrator', '끝 상태, 사유 필수')),
 'HIDDEN_REASON_CD': _HIDDEN,
 'OBJECTION_RESULT_CD': vals(
   ('ACCEPTED', '인정', 'Accepted', '다시 게시'),
   ('REJECTED', '기각', 'Rejected', '숨김 유지')),
 'POINT_TRIGGER_CD': vals(
   ('REVIEW_WRITTEN', '리뷰 작성', 'Review Written', '프로모션 `ACCRUAL_TRIGGER_CD`와 같은 값'),
   ('PHOTO_REVIEW_WRITTEN', '포토 리뷰 작성', 'Photo Review Written', '같은 방식')),
 'COMPENSATION_TYPE_CD': vals(
   ('NONE', '없음', 'None', '기본. 이벤트 적립은 목록 상단 일괄 안내 (PM-137 A)'),
   ('POINT', '적립금', 'Point', '별도 지급 적립금'),
   ('EXPERIENCE_GROUP', '체험단', 'Experience Group', '상품 무료 제공'),
   ('EMPLOYEE', '임직원 구매', 'Employee Purchase', '임직원 할인 주문 상품·작성 때 임직원 자격이면 작성 트랜잭션이 자동 설정, 베스트·리뷰 적립 이벤트 제외 (PM-145 A)'),
   ('OTHER', '기타', 'Other', '')),
 'MEDIA_KIND_CD': vals(
   ('IMAGE', '사진', 'Image', ''),
   ('VIDEO', '영상', 'Video', '이번 범위에서 받지 않는다 (PM-415 A 조건 2)')),
 'MEDIA_DISPLAY_STATUS_CD': vals(
   ('PUBLISHED', '게시', 'Published', ''),
   ('HIDDEN', '숨김', 'Hidden', '사유 필수')),
 'REPORT_REASON_CD': _HIDDEN,
 'REPORT_RESULT_CD': vals(
   ('PENDING', '대기', 'Pending', '기본, 처리 전 신고 수에 셈'),
   ('ACCEPTED', '인정', 'Accepted', ''),
   ('DISMISSED', '기각', 'Dismissed', '')),
}
CODE_PHASE = {}
LATE_VALS = []  # 리뷰 블록을 다 매긴 뒤 더한 값 (지금 없음)

# 컬럼 없는 공통코드 그룹: 세부 평가 항목 (PM-114 A). 값은 [제안] 예시 4개 (반영 해석)
EXTRA_GROUPS = [
 ('REVIEW_DETAIL_RATING_ITEM', '리뷰 세부 평가 항목', 'Review Detail Rating Item', 'PM-114 A',
  '리뷰 `DETAIL_RATING_JSON`의 항목 코드. `ATTR1`에 적용 관리 분류 대분류, `ATTR2`에 값 목록. 값은 [제안] 예시',
  vals(('THICKNESS', '두께', 'Thickness', '[제안] 의류. 값: 얇아요·적당해요·두꺼워요'),
       ('STRETCH', '신축성', 'Stretch', '[제안] 의류. 값: 없어요·조금 있어요·있어요'),
       ('SHEERNESS', '비침', 'Sheerness', '[제안] 의류. 값: 없어요·조금·많이'),
       ('WEIGHT_FEEL', '무게감', 'Weight Feel', '[제안] 아우터. 값: 가벼워요·적당해요·무거워요'))),
]

# 리뷰 정책값 (공통코드 정책 그룹 `REVIEW_POLICY`, CM-15 A·CM-17 A 형식). (코드, 한글, 영문, 값, 단위, 근거, 설명)
POLICY = [
 ('REVIEW_WRITE_PERIOD', '리뷰 작성·수정 기한', 'Review Write Period', '90', 'DAY', 'PM-102 A, PM-127 A', '배송 완료 + 이 일수 안에서 작성·수정. 질문 표의 제안값 [예]'),
 ('REVIEW_MIN_BODY_LENGTH', '리뷰 본문 최소 글자 수', 'Review Minimum Body Length', '10', 'PIECE', 'PM-115 A', '본문 글자 수 하한(앱 검사). 단위는 개(글자). 제안값 [예]'),
 ('REVIEW_MEDIA_MAX_CNT', '리뷰 미디어 최대 개수', 'Review Media Maximum Count', '5', 'PIECE', 'PM-117 A', '사진·영상 합계. 제안값 [예]'),
 ('REVIEW_VIDEO_MAX_CNT', '리뷰 영상 최대 개수', 'Review Video Maximum Count', '1', 'PIECE', 'PM-117 A', '미디어 최대 개수 안에서. 제안값 [예]'),
 ('REVIEW_REPORT_HIDE_CNT', '신고 누적 자동 숨김 기준', 'Review Report Hide Count', '5', 'COUNT', 'PM-125 A', '처리 전 신고 수가 이 값 이상이면 자동 숨김. 제안값 [예]'),
 ('REVIEW_AGGREGATE_INTERVAL', '상품 리뷰 캐시 갱신 주기', 'Review Aggregate Interval', '10', 'MINUTE', 'PM-131 A', '상품 판매 상세 리뷰 캐시 DB 배치 주기. 제안값 [예]'),
 ('REVIEW_DELETED_CONTENT_RETENTION', '삭제 리뷰 내용 보관 기간', 'Deleted Review Content Retention', '30', 'DAY', 'PM-120 A, PM-139 A', '작성자 삭제·탈퇴 뒤 파일 삭제까지. 제안값 [예]'),
 ('REVIEW_TEMP_MEASURE_PERIOD', '권리침해 임시조치 기간', 'Review Temporary Measure Period', '30', 'DAY', 'PM-143 A', '숨김 시각부터 임시조치 종료까지. 정보통신망법 44조의2 4항 상한 30일 이하 (앱 검사, 리뷰 CK). 제안값 [예]'),
 ('REVIEW_TEMP_MEASURE_ALERT_DAYS', '임시조치 만료 사전 알림 일수', 'Review Temporary Measure Alert Days', '3', 'DAY', 'PM-144 A', '만료 이 일수 전에 담당에게 알림. 제안값 [예]'),
 ('REVIEW_HIDDEN_MEDIA_RETENTION', '숨김 리뷰 미디어 파일 보관 기간', 'Hidden Review Media Retention', '12', 'MONTH', 'PM-120 A', '숨김 상태로 이 기간이 지나면 파일 삭제. 제안값 1년 [예]'),
]

CONFIRMED_GROUPS = set()
CONFIRMED_TABLES = set()

CONFIRM = [
 ('테이블 이름', '4개 모두 후보 (모두 3차, PM-141 A, 차수-2 A). 접두어는 마케팅·전시 `PRM_`(도메인 통합 DG-1 C).', '테이블 4개'),
 ('정책값', '`REVIEW_POLICY` 10개 모두 질문 표의 제안값 [예]이다. 출시 전에 정한다 (CM-26 A).', '`REVIEW_POLICY`'),
 ('세부 평가 항목 값', '`REVIEW_DETAIL_RATING_ITEM` 값 4개는 반영 때 넣은 [제안] 예시다. 관리 분류별 항목과 값 목록은 MD와 정한다 (PM-114 A).', '`REVIEW_DETAIL_RATING_ITEM`'),
 ('대가 표시 범위', '모든 구매자에게 같은 조건인 이벤트 적립을 일괄 안내로 갈음해도 되는지 [확인 필요: 법무] (PM-137 A).', '`COMPENSATION_TYPE_CD`'),
 ('3차 DDL', '모두 3차라 1차 DDL에 없다 (PM-141 A). DDL 대응 파일은 3차 때 만든다.', '구현 3차'),
]

PHASE = {t['t']: '3차' for t in T}  # 차수 계획표 util/phase_plan.py와 같음 (차수-1 B)
PHASE_COL = {}

# 3차 확정 설계(테이블 6개)는 phase3.py가 위 정의를 고쳐 만든다 (2026-12-25)
exec(compile(open(os.path.join(os.path.dirname(os.path.abspath(__file__)), 'phase3.py'), encoding='utf-8').read(), 'phase3.py', 'exec'))
