# 전시(옛 DSP, 마케팅·전시 쪽 접두어 PRM) 테이블·컬럼 정의 (제안, 확정 전). 전시 카테고리, 편입 규칙·예외·캐시·아웃박스, 기획전, 화면 편성, 콘텐츠, 공지, 노출 대상, 검색 사전, 게시 이력 (모두 3차).
# 근거: 상품 결정 5 C·10 B·20 C, 선행 4·6·10·12, 프로모션 PM-30 A·PM-31 B, 주문 OC-36 B, 회원 C-214 A, 재고 IC-512 A, 시스템 SY-44 A, 전시 컬럼 검토 PM-50~PM-100 (2026-12-07, 법률 검토 PM-95~PM-100). 테이블 이름은 후보다.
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
_PAR_CK = '`DISPLAY_CATEGORY_ID`와 `EXHIBITION_SECTION_ID` 중 정확히 하나만 NOT NULL (선행 6, PM-93 A)'
_PER_CK = '`DISPLAY_END_AT IS NULL OR (DISPLAY_START_AT IS NOT NULL AND DISPLAY_END_AT > DISPLAY_START_AT)` (종료만 있는 행은 막음, 규칙 4)'
_CH_CK = '`DISPLAY_CHANNEL_JSON IS NULL OR JSON_SCHEMA_VALID(\'{"type":"array","minItems":1,"uniqueItems":true,"items":{"enum":["PC","MOBILE_WEB","APP"]}}\', DISPLAY_CHANNEL_JSON)` (PM-76 A)'
_APP_CK = ['`APPROVER_ADMIN_USER_ID IS NULL OR APPROVER_ADMIN_USER_ID <> AUTHOR_ADMIN_USER_ID` (PM-78 A)',
           '`DISPLAY_STATUS_CD NOT IN (\'SCHEDULED\', \'PUBLISHED\', \'ENDED\') OR (APPROVER_ADMIN_USER_ID IS NOT NULL AND APPROVED_AT IS NOT NULL)` (승인 없이 예약·공개 불가, PM-78 A)',
           '`(DISPLAY_STATUS_CD = \'REVOKED\') = (WITHDRAWN_REASON_CN IS NOT NULL)` (PM-59 A)']

T = []
def table(**kw):
    kw.setdefault('idx', []); kw.setdefault('check', []); kw.setdefault('pii', False); kw.setdefault('ldel', False)
    T.append(kw)

# =========================================================== 1. 전시 카테고리
table(t='PRM_DISPLAY_CATEGORY', ko='전시 카테고리', en='Display Category', ldel=True,
 desc='고객 메뉴 트리(예: 여성 > 아우터 > 코트). 상품 관리 분류(복종 기준, 상품 결정 5 C)와 따로 둔다. 대·중·소 고정 3단계이고 부모 ID 없이 경로 키 생성 컬럼과 상위 경로 키 자기 FK로 트리를 이룬다(상품 관리 분류 PC-209 A와 같은 방식, PM-50 A). '
      '상품은 편입 규칙 + 예외로 들어오고 결과는 편입 결과 캐시에 있다 (PM-51 C, PM-54 A). 예: `women/outer/coat` "코트".',
 basis='상품 결정 5 C, PM-50 A, PM-51 C, PM-55 A, PM-80 A',
 pk='대리 PK `DISPLAY_CATEGORY_ID` `AUTO_INCREMENT` (MY-1 A). 업무 키는 경로 키 `DISPLAY_CATEGORY_PATH_KEY_VAL` UK',
 delete='사용 중지가 기본이다(후속 카테고리로 넘김, PM-55 A). 논리 삭제는 편입 규칙·예외·캐시·편성 페이지가 가리키지 않을 때만. 경로 키는 지우기 전에 `SYS_RETIRED_KEY`로 옮긴다',
 part='없음', keep='논리 삭제 뒤 1년 (선행 4)',
 cols=[
 ('식별·경로', [
  ('DISPLAY_CATEGORY_ID', '전시 카테고리 고유 식별 번호', 'Display Category Unique Identifier', ID, 'N', '', 'PK',
   '편입 규칙·예외·캐시, 편성 페이지(카테고리 메인)·섹션 아이템이 FK로 가리킨다.'),
  ('DEPTH1_CD', '1단계 경로 코드', 'Depth 1 Path Code', 'VARCHAR(20)', 'N', '', 'CK (형식)', '영문 소문자·숫자·하이픈 2~20자 (CK `REGEXP_LIKE(DEPTH1_CD, \'^[a-z0-9-]{2,20}$\', \'c\')`). 고객 주소 첫 칸. 예: `women`.'),
  ('DEPTH2_CD', '2단계 경로 코드', 'Depth 2 Path Code', 'VARCHAR(20)', 'Y', '', 'CK (형식), CK (테이블 수준)', '2단계 이하 메뉴만. 형식은 1단계와 같음. 예: `outer`.'),
  ('DEPTH3_CD', '3단계 경로 코드', 'Depth 3 Path Code', 'VARCHAR(20)', 'Y', '', 'CK (형식), CK (테이블 수준)', '3단계 메뉴만. 3단계가 있으면 2단계 필수 (CK). 예: `coat`.'),
  ('DISPLAY_CATEGORY_PATH_KEY_VAL', '전시 카테고리 경로 키 (생성)', 'Display Category Path Key Value', 'VARCHAR(62)', 'N', '', 'UK, 생성 컬럼 (STORED)',
   '`CONCAT_WS(\'/\', DEPTH1_CD, DEPTH2_CD, DEPTH3_CD)` (MY-10 A). 고객 주소 `/c/{경로 키}`. 재사용 금지: 지우기 전에 `SYS_RETIRED_KEY` 유형 `DISPLAY_CATEGORY_PATH`로 옮긴다(시스템 넘김, PM-55 A). 예: `women/outer/coat`.'),
  ('PARENT_PATH_KEY_VAL', '상위 경로 키 (생성)', 'Parent Path Key Value', 'VARCHAR(62)', 'Y', '', '생성 컬럼 (STORED), FK (자기 참조)',
   '`CASE WHEN DEPTH3_CD IS NOT NULL THEN CONCAT(DEPTH1_CD, \'/\', DEPTH2_CD) WHEN DEPTH2_CD IS NOT NULL THEN DEPTH1_CD END`. 1단계는 NULL. 자기 FK → `DISPLAY_CATEGORY_PATH_KEY_VAL` UK로 부모 행이 있어야 한다(PC-209 A 방식).'),
 ]),
 ('이름·표시', [
  ('DISPLAY_CATEGORY_NM', '전시 카테고리 이름', 'Display Category Name', 'VARCHAR(34)', 'N', '', '', '고객 메뉴에 보이는 이름. 예: 코트.'),
  ('DISPLAY_CATEGORY_EN_NM', '전시 카테고리 영문 이름', 'Display Category English Name', 'VARCHAR(50)', 'Y', '', '', '영문 메뉴 표기. NULL이면 화면에 한글만.'),
  sort_sn('같은 상위 아래 메뉴 순서.'),
  cd('DEFAULT_SORT_METHOD_CD', '기본 상품 정렬 방식 코드', 'Default Product Sort Method Code', desc='고객이 정렬을 고르기 전 기본 순서 (PM-80 A). 추천순은 핀(PM-81 A) 다음 판매량순.', n=20),
 ]),
 ('사용 상태', [
  use_yn('N이면 새 편입·메뉴 노출이 멈춘다. 하위부터 중지한다(앱 검사, 상품 PC-212 C와 같음). 중지 사유 필수 (CK, PM-55 A).'),
  ts('USE_STATUS_CHANGED_AT', '사용 상태 변경 일시', 'Use Status Changed At', '마지막 사용 여부 변경 시각 (PM-55 A).'),
  cd('STOP_REASON_CD', '사용 중지 사유 코드', 'Stop Reason Code', 'Y', desc='사용 여부 N이면 필수, Y면 NULL (CK, PM-55 A).', n=20, ck='CK (값 목록), CK (테이블 수준)'),
  ('STOP_REASON_DETAIL_CN', '사용 중지 상세', 'Stop Reason Detail Content', 'VARCHAR(167)', 'Y', '', '', '기타면 필수 (앱 검사). 예: 26SS 메뉴 개편으로 원피스에 합침.'),
  fk('SUCCESSOR_DISPLAY_CATEGORY_ID', '후속 전시 카테고리 식별 번호', 'Successor Display Category Identifier', 'PRM_DISPLAY_CATEGORY', 'Y',
     desc='중지된 메뉴 주소로 들어오면 넘길 메뉴 (PM-55 A). 자기 자신이 아님은 앱 검사 + 매일 검증(자기 `AUTO_INCREMENT` 컬럼 CHECK는 MySQL에서 만들 수 없음, 상품 PC-118 A와 같음).'),
 ]),
 ('담당·운영', [
  fk('RESPONSIBLE_ADMIN_USER_ID', '담당 관리자 식별 번호', 'Responsible Administrator Identifier', 'SYS_ADMIN_USER', 'Y', desc='메뉴 담당 MD. ' + _ADM),
  rowver(),
 ]),
 ],
 idx=['UK `UK_PRM_DISPLAY_CATEGORY_PATH_KEY_VAL` (`DISPLAY_CATEGORY_PATH_KEY_VAL`) (원래 이름 `UK_PRM_DISPLAY_CATEGORY_DISPLAY_CATEGORY_PATH_KEY_VAL`)',
      'FK `FK_PRM_DISPLAY_CATEGORY_PARENT_PATH_KEY_VAL` (`PARENT_PATH_KEY_VAL`) → `PRM_DISPLAY_CATEGORY` (`DISPLAY_CATEGORY_PATH_KEY_VAL`) (자기 참조, IX 겸함)',
      'IX `IX_PRM_DISPLAY_CATEGORY_SUCCESSOR_DISPLAY_CATEGORY_ID` (`SUCCESSOR_DISPLAY_CATEGORY_ID`, FK)',
      'IX `IX_PRM_DISPLAY_CATEGORY_RESPONSIBLE_ADMIN_USER_ID` (`RESPONSIBLE_ADMIN_USER_ID`, FK)'],
 check=['`DEPTH3_CD IS NULL OR DEPTH2_CD IS NOT NULL` (3단계면 2단계 필수, PM-50 A)',
        '`(USE_YN = \'N\') = (STOP_REASON_CD IS NOT NULL)` (PM-55 A)'])

# =========================================================== 2. 편입 규칙
table(t='PRM_DISPLAY_RULE', ko='전시 편입 규칙', en='Display Inclusion Rule',
 desc='전시 카테고리와 기획전 조건 섹션이 함께 쓰는 편입 규칙 (PM-51 C, PM-58 C, PM-93 A). 부모는 둘 중 하나다. 조건 종류는 관리 분류·성별·브랜드·시즌 4개이고 기획전 섹션은 컬러도 쓴다 (PM-52 B). '
      '같은 종류끼리는 OR, 종류끼리는 AND, 제외가 포함보다 우선이다. 관리 분류·브랜드는 하위(라인)를 포함한다. 예: "여성 > 아우터 > 코트" = 관리 분류 코트 포함 + 성별 여성·공용 포함 (2행 + 1행).',
 basis='PM-51 C, PM-52 B, PM-58 C, PM-93 A, 선행 6',
 pk='대리 PK `DISPLAY_RULE_ID` `AUTO_INCREMENT` (MY-1 A)',
 delete='물리 삭제 (설정 행). 지우거나 더하면 같은 트랜잭션에서 편입 아웃박스에 부모 1행 (PM-94 A). 부모를 물리 삭제할 때 함께',
 part='없음', keep='부모와 같이',
 cols=[
 ('식별·부모', [('DISPLAY_RULE_ID', '편입 규칙 고유 식별 번호', 'Display Rule Unique Identifier', ID, 'N', '', 'PK', '')]
  + parent2('메뉴 규칙이면 채운다.', '기획전 조건 섹션(구성 방식 `RULE`) 규칙이면 채운다. 수동 섹션에는 규칙을 둘 수 없다(앱 검사 + 매일 검증, 부모·자식 테이블 간 조건).')),
 ('조건', [
  cd('RULE_CONDITION_TYPE_CD', '조건 종류 코드', 'Rule Condition Type Code', desc='관리 분류, 성별, 브랜드, 시즌, 컬러 (PM-52 B, PM-58 C). 종류에 맞는 대상 칸 하나만 채운다 (CK). 컬러는 기획전 섹션 부모만 (CK).', n=20),
  cd('INCLUSION_TYPE_CD', '포함·제외 코드', 'Inclusion Type Code', desc='포함, 제외. 제외 우선 (PM-52 B). 프로모션 할인 대상 `INCLUSION_TYPE_CD`와 같은 값 목록(그룹 `DISCOUNT_TARGET_INCLUSION` 재사용)이라 그 값이 바뀌면 이 값 목록 CK를 함께 고친다.', n=10),
  fk('CATEGORY_ID', '관리 분류 식별 번호', 'Category Identifier', 'PRD_CATEGORY', 'Y', extra='CK (테이블 수준)', desc='종류가 관리 분류면 필수. 하위 분류 포함(경로 키 앞부분 일치).'),
  cd('TARGET_GENDER_CD', '상품 대상 성별 코드', 'Target Gender Code', 'Y', desc='종류가 성별이면 필수. 상품 `PRD_STYLE.TARGET_GENDER_CD`와 같은 값 목록(그룹 `TARGET_GENDER` 재사용)이라 그 값이 바뀌면 이 값 목록 CK를 함께 고친다.', n=10, ck='CK (값 목록), CK (테이블 수준)'),
  fk('BRAND_ID', '브랜드 식별 번호', 'Brand Identifier', 'PRD_BRAND', 'Y', extra='CK (테이블 수준)', desc='종류가 브랜드면 필수. 하위 라인 포함 (상품 PC-222 A).'),
  fk('SEASON_ID', '시즌 식별 번호', 'Season Identifier', 'PRD_SEASON', 'Y', extra='CK (테이블 수준)', desc='종류가 시즌이면 필수.'),
  fk('COLOR_ID', '컬러 식별 번호', 'Color Identifier', 'PRD_COLOR', 'Y', extra='CK (테이블 수준)', desc='종류가 컬러면 필수 (기획전 섹션만, PM-58 C). 그 컬러의 스타일 컬러가 컬러 단위로 들어간다.'),
  ('CONDITION_KEY_VAL', '조건 키 (생성)', 'Condition Key Value', 'VARCHAR(20)', 'N', '', '생성 컬럼 (STORED)',
   '`COALESCE(CAST(CATEGORY_ID AS CHAR), TARGET_GENDER_CD, CAST(BRAND_ID AS CHAR), CAST(SEASON_ID AS CHAR), CAST(COLOR_ID AS CHAR))`. UK (부모 키, 종류, 조건 키)로 같은 조건을 두 번 넣지 못한다.'),
 ]),
 ],
 idx=['UK `UK_PRM_DISPLAY_RULE_PARENT_TYPE_KEY` (`PARENT_KEY_VAL`, `RULE_CONDITION_TYPE_CD`, `CONDITION_KEY_VAL`) (원래 이름 `UK_PRM_DISPLAY_RULE_PARENT_KEY_VAL_RULE_CONDITION_TYPE_CD_CONDITION_KEY_VAL`)',
      'IX `IX_PRM_DISPLAY_RULE_DISPLAY_CATEGORY_ID` (`DISPLAY_CATEGORY_ID`, FK)', 'IX `IX_PRM_DISPLAY_RULE_EXHIBITION_SECTION_ID` (`EXHIBITION_SECTION_ID`, FK)',
      'IX `IX_PRM_DISPLAY_RULE_CATEGORY_ID` (`CATEGORY_ID`, FK, 상품 변경 때 영향 부모 찾기)', 'IX `IX_PRM_DISPLAY_RULE_BRAND_ID` (`BRAND_ID`, FK)',
      'IX `IX_PRM_DISPLAY_RULE_SEASON_ID` (`SEASON_ID`, FK)', 'IX `IX_PRM_DISPLAY_RULE_COLOR_ID` (`COLOR_ID`, FK)',
      '테이블 간 조건: 부모가 기획전 섹션이면 그 섹션 구성 방식이 `RULE` (앱 검사 + 매일 검증, PM-58 C)'],
 check=[_PAR_CK,
        '종류에 맞는 대상 칸 하나만 NOT NULL: `CATEGORY` → `CATEGORY_ID`, `GENDER` → `TARGET_GENDER_CD`, `BRAND` → `BRAND_ID`, `SEASON` → `SEASON_ID`, `COLOR` → `COLOR_ID` (PM-52 B)',
        '`RULE_CONDITION_TYPE_CD <> \'COLOR\' OR EXHIBITION_SECTION_ID IS NOT NULL` (컬러 조건은 기획전 섹션만, PM-58 C)'])

# =========================================================== 3. 편입 예외·수동·핀
table(t='PRM_DISPLAY_EXCEPTION', ko='전시 편입 예외', en='Display Inclusion Exception',
 desc='규칙과 상관없이 넣거나 빼는 상품, 수동 섹션의 구성 행, 맨 앞 고정(핀) 행 (PM-51 C, PM-58 C, PM-81 A). 전시 카테고리와 기획전 섹션이 함께 쓴다 (PM-93 A). '
      '메뉴는 스타일 단위(PM-53 A), 기획전 섹션은 컬러를 지정할 수 있다 (PM-58 C). 예: "여성 > 아우터"에 남성 코트를 강제 포함, 첫 줄에 코트 블랙 핀 1번(12-31까지).',
 basis='PM-51 C, PM-53 A, PM-58 C, PM-81 A, PM-93 A',
 pk='대리 PK `DISPLAY_EXCEPTION_ID` `AUTO_INCREMENT` (MY-1 A)',
 delete='물리 삭제 (설정 행). 바꾸면 같은 트랜잭션에서 편입 아웃박스에 부모 1행 (PM-94 A). 판매 종료·숨김 상품 행은 남기고 조회 때 거른다 (PM-61 A)',
 part='없음', keep='부모와 같이',
 cols=[
 ('식별·부모', [('DISPLAY_EXCEPTION_ID', '편입 예외 고유 식별 번호', 'Display Exception Unique Identifier', ID, 'N', '', 'PK', '')]
  + parent2('메뉴 예외면 채운다.', '기획전 섹션 예외·수동 구성 행이면 채운다.')),
 ('대상 상품', [
  fk('STYLE_ID', '스타일 식별 번호', 'Style Identifier', 'PRD_STYLE', desc='넣거나 뺄 스타일.'),
  ('STYLE_COLOR_ID', '스타일 컬러 식별 번호', 'Style Color Identifier', ID, 'Y', '', '복합 FK, CK (테이블 수준)',
   '기획전 섹션에서 컬러 하나만 넣을 때. 메뉴 부모면 NULL (CK, PM-53 A). (`STYLE_ID`, `STYLE_COLOR_ID`) → 상품 스타일 컬러 UK로 다른 스타일의 컬러를 막는다 (상품 PC-266 A).'),
  ('COLOR_KEY_ID', '컬러 키 (생성)', 'Color Key Identifier', ID, 'N', '', '생성 컬럼 (STORED)', '`COALESCE(STYLE_COLOR_ID, 0)`. UK (부모 키, 스타일, 컬러 키).'),
  cd('INCLUSION_TYPE_CD', '포함·제외 코드', 'Inclusion Type Code', desc='포함(강제 포함·수동 구성), 제외(강제 제외). 제외가 규칙 포함보다 우선 (PM-51 C).', n=10),
 ]),
 ('순서·고정', [
  qty('MANUAL_SORT_SN', '수동 정렬 순서', 'Manual Sort Sequence', '수동 섹션의 상품 순서. 수동 섹션이 아니면 NULL (앱 검사). 제외 행은 NULL (CK).', null='Y', df='', ck='CK (0 이상), CK (테이블 수준)'),
  qty('PIN_SN', '핀 순서', 'Pin Sequence', '맨 앞 고정 순서 (1 이상, PM-81 A). NULL이면 고정 없음. 제외 행은 NULL (CK).', null='Y', df='', ck='CK (1 이상), CK (테이블 수준)'),
  ts('PIN_START_AT', '핀 시작 일시', 'Pin Start At', 'NULL이면 바로. 핀 순서가 NULL이면 NULL (CK).', ck='CK (테이블 수준)'),
  ts('PIN_END_AT', '핀 종료 일시', 'Pin End At', '지나면 자동 정렬로 돌아간다. NULL이면 계속. 시작보다 뒤 (CK).', ck='CK (테이블 수준)'),
 ]),
 ('메모', [
  ('EXCEPTION_REASON_CN', '예외 사유', 'Exception Reason Content', 'VARCHAR(167)', 'Y', '', '', '왜 넣거나 뺐는지. 예: 남녀 공용 코트라 여성 메뉴에도 노출.'),
 ]),
 ],
 idx=['UK `UK_PRM_DISPLAY_EXCEPTION_PARENT_STYLE_COLOR` (`PARENT_KEY_VAL`, `STYLE_ID`, `COLOR_KEY_ID`) (원래 이름 `UK_PRM_DISPLAY_EXCEPTION_PARENT_KEY_VAL_STYLE_ID_COLOR_KEY_ID`)',
      'FK `FK_PRM_DISPLAY_EXCEPTION_STYLE_COLOR` (`STYLE_ID`, `STYLE_COLOR_ID`) → `PRD_STYLE_COLOR` (`STYLE_ID`, `STYLE_COLOR_ID`) UK (복합 FK, 상품 PC-266 A)',
      'IX `IX_PRM_DISPLAY_EXCEPTION_DISPLAY_CATEGORY_ID` (`DISPLAY_CATEGORY_ID`, FK)', 'IX `IX_PRM_DISPLAY_EXCEPTION_EXHIBITION_SECTION_ID` (`EXHIBITION_SECTION_ID`, FK)',
      'IX `IX_PRM_DISPLAY_EXCEPTION_STYLE_ID` (`STYLE_ID`, FK, 상품 변경 때 영향 부모 찾기)'],
 check=[_PAR_CK,
        '`STYLE_COLOR_ID IS NULL OR EXHIBITION_SECTION_ID IS NOT NULL` (메뉴는 스타일 단위, PM-53 A)',
        '`INCLUSION_TYPE_CD = \'INCLUDE\' OR (MANUAL_SORT_SN IS NULL AND PIN_SN IS NULL)` (제외 행은 순서·핀 없음)',
        '`PIN_SN IS NOT NULL OR (PIN_START_AT IS NULL AND PIN_END_AT IS NULL)` (PM-81 A)',
        '`PIN_END_AT IS NULL OR PIN_START_AT IS NULL OR PIN_END_AT > PIN_START_AT`'])

# =========================================================== 4. 편입 결과 캐시
table(t='PRM_DISPLAY_MAPPING', ko='전시 편입 결과', en='Display Inclusion Mapping',
 desc='규칙 + 예외로 계산한 부모(전시 카테고리·기획전 섹션) × 상품 결과 캐시 (PM-54 A, PM-93 A). 목록 조회는 이 행만 읽고 상품 노출 조각(구현 IM-33 A)으로 판매·숨김을 거른다 (PM-61 A). '
      '편입 아웃박스 처리기가 그 스타일·부모를 다시 계산해 넣고 지운다(PM-94 A). 매일 검증이 규칙·예외로 다시 계산한 결과와 대조한다. 예: 부모 `C:12`(여성 > 아우터 > 코트) × 코트 `MS26STS001`, 출처 규칙, 핀 없음.',
 basis='PM-53 A, PM-54 A, PM-58 C, PM-61 A, PM-81 A, PM-93 A, PM-94 A',
 pk='대리 PK `DISPLAY_MAPPING_ID` `AUTO_INCREMENT` (MY-1 A)',
 delete='물리 삭제 (캐시). 다시 계산할 때 빠진 행을 지운다. 부모를 물리 삭제할 때 함께',
 part='없음', keep='부모와 같이',
 cols=[
 ('식별·부모', [('DISPLAY_MAPPING_ID', '편입 결과 고유 식별 번호', 'Display Mapping Unique Identifier', ID, 'N', '', 'PK', '')]
  + parent2('메뉴 결과면 채운다.', '기획전 섹션 결과면 채운다.')),
 ('상품', [
  fk('STYLE_ID', '스타일 식별 번호', 'Style Identifier', 'PRD_STYLE', desc='편입된 스타일 (메뉴는 스타일 단위, PM-53 A).'),
  ('STYLE_COLOR_ID', '스타일 컬러 식별 번호', 'Style Color Identifier', ID, 'Y', '', '복합 FK, CK (테이블 수준)', '기획전 섹션의 컬러 조건·컬러 지정 예외로 들어온 행만. 메뉴는 NULL (CK).'),
  ('COLOR_KEY_ID', '컬러 키 (생성)', 'Color Key Identifier', ID, 'N', '', '생성 컬럼 (STORED)', '`COALESCE(STYLE_COLOR_ID, 0)`.'),
 ]),
 ('출처·순서', [
  cd('MAPPING_SOURCE_CD', '편입 출처 코드', 'Mapping Source Code', desc='규칙, 예외(강제 포함·수동 구성). 둘 다면 예외.', n=20),
  qty('MANUAL_SORT_SN', '수동 정렬 순서', 'Manual Sort Sequence', '예외 행의 수동 순서 사본. 규칙 출처면 NULL.', null='Y', df='', ck='CK (0 이상)'),
  qty('PIN_SN', '핀 순서', 'Pin Sequence', '예외 행 핀 순서 사본. 핀 기간은 예외 행에서 읽어 조회 때 비교한다 (PM-81 A).', null='Y', df='', ck='CK (1 이상)'),
  ts('COMPUTED_AT', '계산 일시', 'Computed At', '이 행을 넣거나 마지막으로 다시 확인한 처리기 시각.', null='N'),
 ]),
 ],
 idx=['UK `UK_PRM_DISPLAY_MAPPING_PARENT_STYLE_COLOR` (`PARENT_KEY_VAL`, `STYLE_ID`, `COLOR_KEY_ID`) (원래 이름 `UK_PRM_DISPLAY_MAPPING_PARENT_KEY_VAL_STYLE_ID_COLOR_KEY_ID`)',
      'FK `FK_PRM_DISPLAY_MAPPING_STYLE_COLOR` (`STYLE_ID`, `STYLE_COLOR_ID`) → `PRD_STYLE_COLOR` (`STYLE_ID`, `STYLE_COLOR_ID`) UK (복합 FK)',
      'IX `IX_PRM_DISPLAY_MAPPING_PARENT_PIN` (`PARENT_KEY_VAL`, `PIN_SN`, `MANUAL_SORT_SN`) (목록 조회)',
      'IX `IX_PRM_DISPLAY_MAPPING_DISPLAY_CATEGORY_ID` (`DISPLAY_CATEGORY_ID`, FK)', 'IX `IX_PRM_DISPLAY_MAPPING_EXHIBITION_SECTION_ID` (`EXHIBITION_SECTION_ID`, FK)',
      'IX `IX_PRM_DISPLAY_MAPPING_STYLE_ID` (`STYLE_ID`, FK, 상품 상세 컬렉션 찾기 PM-62 B)'],
 check=[_PAR_CK, '`STYLE_COLOR_ID IS NULL OR EXHIBITION_SECTION_ID IS NOT NULL` (PM-53 A)'])

# =========================================================== 5. 편입 아웃박스
table(t='PRM_DISPLAY_MAPPING_OUTBOX', ko='전시 편입 아웃박스', en='Display Mapping Outbox',
 desc='편입 결과를 다시 계산할 일을 적는 아웃박스 (PM-94 A). 상품 공개·관리 분류·성별·브랜드·시즌·컬러 공개 변경 트랜잭션이 스타일 ID로 1행(상품 넘김), 규칙·예외 변경 트랜잭션이 부모로 1행을 넣는다. '
      '처리기(`PRM_DISPLAY_MAPPING`)가 그 스타일·부모만 다시 계산한다. 상품 검색 색인 아웃박스와 따로다(처리 속도·보관이 서로 묶이지 않음). 예: 12-07 10:00 코트 성별 변경 → 스타일 1행 → 10:00:30 처리, 남성 코트 메뉴에 들어감.',
 basis='PM-54 A, PM-94 A, 상품 검색 색인 아웃박스(37-1 A)와 같은 방식',
 pk='대리 PK `DISPLAY_MAPPING_OUTBOX_ID` `AUTO_INCREMENT` (MY-1 A). 파티션 없음',
 delete='물리 삭제. 처리 완료 뒤 정책값 `DISPLAY_POLICY.MAPPING_OUTBOX_RETENTION` 기간이 지나면 일 배치가 지운다. 실패 행은 남기고 알림',
 part='없음 (행 단위 삭제)', keep='처리 완료 + 정책값 기간',
 cols=[
 ('식별', [('DISPLAY_MAPPING_OUTBOX_ID', '편입 아웃박스 고유 식별 번호', 'Display Mapping Outbox Unique Identifier', ID, 'N', '', 'PK', '')]),
 ('재계산 대상', [
  cd('MAPPING_EVENT_SOURCE_CD', '재계산 계기 코드', 'Mapping Event Source Code', desc='상품 변경, 규칙·예외 변경 (PM-94 A). 계기에 맞는 대상 칸만 채운다 (CK).', n=20),
  ref('STYLE_ID', '스타일 식별 번호', 'Style Identifier', desc='상품 변경이면 필수 (CK). 아웃박스는 수명이 짧아 FK 없이 값 참조(상품 행 삭제를 막지 않음).'),
  ref('DISPLAY_CATEGORY_ID', '전시 카테고리 식별 번호', 'Display Category Identifier', desc='규칙·예외 변경이고 부모가 메뉴면.'),
  ref('EXHIBITION_SECTION_ID', '기획전 섹션 식별 번호', 'Exhibition Section Identifier', desc='규칙·예외 변경이고 부모가 기획전 섹션이면.'),
 ]),
 ('처리', [
  cd('OUTBOX_PROCESS_STATUS_CD', '아웃박스 처리 상태 코드', 'Outbox Process Status Code', desc='대기, 완료, 실패. 상품 아웃박스와 같은 값 목록(그룹 `OUTBOX_PROCESS_STATUS` 재사용)이라 그 값이 바뀌면 이 값 목록 CK를 함께 고친다.', n=20),
  qty('PROCESS_ATTEMPT_CNT', '처리 시도 횟수', 'Process Attempt Count', '처리기가 잡을 때마다 1 올린다. 상한은 배치 작업 행 재시도 횟수.'),
  ts('PROCESSED_AT', '처리 완료 일시', 'Processed At', '완료면 필수 (CK). 보관 기한 기준.', ck='CK (테이블 수준)'),
  ('LAST_ERROR_CN', '마지막 오류 요약', 'Last Error Content', 'VARCHAR(334)', 'Y', '', '', '실패 원인 요약. 따옴표 안 값은 `?`로 가린다 (배치 BT-29 A와 같음).'),
 ]),
 ],
 idx=['IX `IX_PRM_DISPLAY_MAPPING_OUTBOX_STATUS_CREATED` (`OUTBOX_PROCESS_STATUS_CD`, `CREATED_AT`) (대기 행 추출, 원래 이름 `IX_PRM_DISPLAY_MAPPING_OUTBOX_OUTBOX_PROCESS_STATUS_CD_CREATED_AT`)',
      'IX `IX_PRM_DISPLAY_MAPPING_OUTBOX_PROCESSED_AT` (`PROCESSED_AT`) (보관 정리)'],
 check=['계기 ⇔ 대상: `PRODUCT_CHANGED`이면 `STYLE_ID` NOT NULL이고 부모 두 칸 NULL, `RULE_CHANGED`이면 `STYLE_ID` NULL이고 부모 두 칸 중 정확히 하나 NOT NULL (PM-94 A)',
        '`(OUTBOX_PROCESS_STATUS_CD = \'COMPLETED\') = (PROCESSED_AT IS NOT NULL)`'])

# =========================================================== 6. 기획전
table(t='PRM_EXHIBITION', ko='기획전', en='Exhibition', ldel=True,
 desc='기획전·컬렉션·세일·브랜드 위크·신상품 화면 1개 = 1행 (PM-56 A). 컬렉션(콜라보·캡슐)은 상품 테이블이 아니라 이 행이다 (상품 결정 10 B). 화면은 섹션(탭)으로 나눈다 (PM-57 A). '
      '할인 정책 `EXHIBITION_ID`가 FK로 가리키고(PM-60 A), 장바구니·위시리스트가 FK, 주문 상품은 값 참조 + 번호 사본이다 (PM-87 A, 주문·회원 넘김). 예: `EXH2611-0004` "블랙프라이데이" 세일, 12-20~12-27.',
 basis='상품 결정 10 B, 프로모션 PM-30 A·PM-31 B, 주문 OC-36 B, PM-56 A~PM-62 B, PM-76 A~PM-79 A, PM-85 A~PM-90 A, PM-95 A, PM-96 A',
 pk='대리 PK `EXHIBITION_ID` `AUTO_INCREMENT` (MY-1 A). 업무 키는 기획전 번호 `EXHIBITION_NO` UK (PM-56 A)',
 delete='상태로 종료·철회한다. 마지막 게시 버전의 최소 보존 일시가 지나고 연결된 할인 정책이 없으면 일 배치가 자식(섹션·규칙·예외·캐시·노출 대상)부터 물리 삭제 (PM-86 A, PM-88 A, PM-89 A). 기획전 번호는 지우기 전에 `SYS_RETIRED_KEY` 유형 `EXHIBITION_NO`(시스템 넘김). 작성 중(공개 전) 행은 논리 삭제',
 part='없음 (할인 정책·장바구니·위시리스트가 FK로 가리킴, MY-7 A)', keep='게시 종료 + 6개월 이상, 연결된 할인 정책이 없어진 뒤 (PM-86 A, PM-88 A)',
 cols=[
 ('식별', [
  ('EXHIBITION_ID', '기획전 고유 식별 번호', 'Exhibition Unique Identifier', ID, 'N', '', 'PK',
   '할인 정책 `EXHIBITION_ID`, 장바구니 `EXHIBITION_ID`, 위시리스트 `SOURCE_EXHIBITION_ID`가 FK로, 주문 상품 `EXHIBITION_ID`·재고 안전 재고 이력 `RELATED_EXHIBITION_ID`는 값으로 가리킨다 (PM-87 A, PM-88 A).'),
  ('EXHIBITION_NO', '기획전 번호', 'Exhibition Number', 'VARCHAR(12)', 'N', '', 'UK, CK (형식)',
   '`EXH` + 생성 연월 4자리(YYMM) + `-` + 순번 4자리 (CK `REGEXP_LIKE(EXHIBITION_NO, \'^EXH[0-9]{4}-[0-9]{4}$\', \'c\')`, PM-56 A). 순번은 같은 달 최대값 + 1, 이름 잠금 `GET_LOCK` 안에서(할인 정책 PM-6 A와 같음). 고객 주소 `/exhibition/{번호}`. 재사용 금지. 예: `EXH2611-0004`.'),
  cd('EXHIBITION_TYPE_CD', '기획전 유형 코드', 'Exhibition Type Code', desc='일반 기획전, 컬렉션, 세일, 브랜드 위크, 신상품 (PM-56 A). 행을 만든 뒤 바꾸지 않는다.', n=20),
  fk('CAMPAIGN_ID', '캠페인 식별 번호', 'Campaign Identifier', 'PRM_CAMPAIGN', 'Y', desc='묶이는 마케팅 캠페인 (PM-90 A, 프로모션 PM-31 B). NULL이면 캠페인 없음.'),
 ]),
 ('이름·표시', [
  ('EXHIBITION_NM', '기획전 관리 이름', 'Exhibition Management Name', 'VARCHAR(100)', 'N', '', '', '관리자 화면 이름. 예: 26FW 블랙프라이데이 아우터.'),
  ('CUSTOMER_DISPLAY_NM', '고객 표시 이름', 'Customer Display Name', 'VARCHAR(50)', 'N', '', '', '고객 화면 제목. 공개 뒤 고치면 새 게시 버전 (PM-85 A). 예: 블랙프라이데이 최대 40%.'),
  ('SUMMARY_DESC', '요약 문구', 'Summary Description', 'VARCHAR(167)', 'Y', '', '', '목록 카드 아래 한 줄.'),
  ('BENEFIT_NOTICE_DESC', '혜택·유의 사항', 'Benefit Notice Description', 'VARCHAR(667)', 'Y', '', '', '할인율·기간·제외 상품 등 혜택 문구. 할인 정책과 어긋나지 않는지 검수 때 확인한다(앱 검사, 표시·광고 증빙 PM-85 A). 문구의 "최대 n%" 숫자는 아래 혜택 최대 할인율 칸으로 따로 받는다 (PM-95 A).'),
  ('BENEFIT_MAX_DISCOUNT_RT', '혜택 최대 할인율', 'Benefit Maximum Discount Rate', 'DECIMAL(4,1)', 'Y', '', 'CK (0.1~100)',
   '고객 표시 이름·혜택 문구에 쓰는 "최대 n%"의 n. NULL이면 할인율 문구 없음. 승인할 때 앱이 섹션 구성 상품(품절 제외, PM-99 A)의 할인율 통계(최대·최소, 상품 수, 최대 할인율 상품 수)를 계산해 이 값이 최대보다 크면 승인 거부, 통계는 게시 버전 사본 JSON에 실증 근거로 남긴다. 매일 검증이 공개 중 기획전을 다시 계산해 어긋나면 담당 알림 (PM-95 A, 표시광고법 5조 1항, 고시 3-라(6)). 예: 40.0.'),
  ('PC_BANNER_IMAGE_PATH_VAL', 'PC 대표 이미지 경로', 'PC Banner Image Path Value', 'VARCHAR(500)', 'Y', '', '', '목록 카드·상단 이미지. 스토리지 경로만 저장 (PM-67 A).'),
  ('MOBILE_BANNER_IMAGE_PATH_VAL', '모바일 대표 이미지 경로', 'Mobile Banner Image Path Value', 'VARCHAR(500)', 'Y', '', '', '모바일 웹·앱 공용 (선행 10, PM-67 A).'),
 ]),
 ('노출', period('고객에게 보이기 시작하는 시각. 공개 배치가 이 시각에 예약 → 공개로 바꾼다 (PM-59 A).', '지나면 종료. 시작보다 뒤 (CK).', null='N')
  + [channel(), use_yn()]),
 ('상태', status('작성, 검수 대기, 예약, 공개, 종료, 철회 (PM-59 A).')),
 ('상품 상세 노출', [
  yn('DETAIL_PAGE_DISPLAY_YN', '상품 상세 노출 여부', 'Product Detail Page Display Yes or No', 'N', '공개 중이고 Y면 구성 상품의 상세에 "이 기획전 보러 가기" 링크 (PM-62 B). 컬렉션은 보통 Y.'),
  qty('DETAIL_PAGE_PRIORITY_SN', '상품 상세 노출 우선순위', 'Product Detail Page Priority Sequence', '한 상품이 여러 기획전에 들어 있으면 작은 값 1개만 보인다. 같으면 공개 시작이 늦은 것 (PM-62 B). 노출 Y면 필수, N이면 NULL (CK).', null='Y', df='', ck='CK (0 이상), CK (테이블 수준)'),
 ]),
 ('승인', approval()),
 ('운영', [rowver()]),
 ],
 idx=['UK `UK_PRM_EXHIBITION_EXHIBITION_NO` (`EXHIBITION_NO`)',
      'IX `IX_PRM_EXHIBITION_STATUS_START` (`DISPLAY_STATUS_CD`, `DISPLAY_START_AT`) (공개·종료 배치, 원래 이름 `IX_PRM_EXHIBITION_DISPLAY_STATUS_CD_DISPLAY_START_AT`)',
      'IX `IX_PRM_EXHIBITION_DISPLAY_CHANNEL` (`(CAST(DISPLAY_CHANNEL_JSON AS CHAR(20) ARRAY))`) (다값 인덱스)',
      'IX `IX_PRM_EXHIBITION_CAMPAIGN_ID` (`CAMPAIGN_ID`, FK)', 'IX `IX_PRM_EXHIBITION_AUTHOR_ADMIN_USER_ID` (`AUTHOR_ADMIN_USER_ID`, FK)', 'IX `IX_PRM_EXHIBITION_APPROVER_ADMIN_USER_ID` (`APPROVER_ADMIN_USER_ID`, FK)'],
 check=[_PER_CK, _CH_CK] + _APP_CK + ['`(DETAIL_PAGE_DISPLAY_YN = \'Y\') = (DETAIL_PAGE_PRIORITY_SN IS NOT NULL)` (PM-62 B)',
        '`BENEFIT_MAX_DISCOUNT_RT IS NULL OR BENEFIT_MAX_DISCOUNT_RT BETWEEN 0.1 AND 100` (PM-95 A)'])

# =========================================================== 7. 기획전 섹션
table(t='PRM_EXHIBITION_SECTION', ko='기획전 섹션', en='Exhibition Section',
 desc='기획전 화면의 탭·구역 (PM-57 A). 섹션 없는 기획전도 기본 섹션 1행을 둔다. 구성 방식은 수동(예외 행이 구성)과 조건(규칙 + 예외 + 핀) 중 하나 (PM-58 C). 예: 블랙프라이데이 "아우터" 탭 = 조건(관리 분류 아우터, 시즌 26FW) + 코트 블랙 핀 1번.',
 basis='PM-57 A, PM-58 C, PM-76 A, PM-80 A',
 pk='대리 PK `EXHIBITION_SECTION_ID` `AUTO_INCREMENT` (MY-1 A)',
 delete='물리 삭제. 공개 전에는 자유롭게, 공개 뒤에는 노출 기간·사용 여부로 내린다(앱 검사). 기획전을 물리 삭제할 때 함께 (PM-89 A)',
 part='없음', keep='기획전과 같이',
 cols=[
 ('식별', [
  ('EXHIBITION_SECTION_ID', '기획전 섹션 고유 식별 번호', 'Exhibition Section Unique Identifier', ID, 'N', '', 'PK', '편입 규칙·예외·캐시가 부모로 가리킨다 (PM-93 A).'),
  fk('EXHIBITION_ID', '기획전 식별 번호', 'Exhibition Identifier', 'PRM_EXHIBITION'),
 ]),
 ('표시·구성', [
  ('SECTION_NM', '섹션 이름', 'Section Name', 'VARCHAR(34)', 'N', '', '', '탭 이름. 예: 아우터.'),
  sort_sn('탭 순서.'),
  cd('COMPOSITION_METHOD_CD', '구성 방식 코드', 'Composition Method Code', desc='수동, 조건 (PM-58 C). 수동은 예외 행 포함만 구성하고 규칙을 둘 수 없다(앱 검사 + 매일 검증).', n=10),
  cd('DEFAULT_SORT_METHOD_CD', '기본 상품 정렬 방식 코드', 'Default Product Sort Method Code', desc='탭 기본 순서 (PM-80 A). 수동 섹션은 수동 정렬 순서를 먼저 쓴다.', n=20),
 ]),
 ('노출', period('NULL이면 기획전 시작부터.', 'NULL이면 기획전 종료까지. 시작보다 뒤 (CK).') + [channel(), use_yn('N이면 탭을 숨긴다. 기획전이 안 보이면 섹션도 안 보인다 (PM-76 A).')]),
 ],
 idx=['IX `IX_PRM_EXHIBITION_SECTION_EXHIBITION_ID` (`EXHIBITION_ID`, `SORT_SN`) (FK, 탭 순서)'],
 check=[_PER_CK, _CH_CK])

# =========================================================== 8. 편성 페이지
table(t='PRM_DISPLAY_PAGE', ko='전시 편성 페이지', en='Display Page', ldel=True,
 desc='메인·카테고리 메인·브랜드관·랜딩 화면 1개 = 1행 (PM-63 A, PM-64 A). 화면은 섹션 → 아이템으로 짠다. 브랜드관은 브랜드 FK 행이고 소개·로고는 상품 브랜드 마스터에서 읽는다 (PM-73 A, 상품 결정 20 C). '
      '예: 메인 1행, 여성·남성 카테고리 메인 2행, 브랜드관 4행.',
 basis='상품 결정 20 C, PM-63 A, PM-64 A, PM-73 A, PM-74 A',
 pk='대리 PK `DISPLAY_PAGE_ID` `AUTO_INCREMENT` (MY-1 A)',
 delete='논리 삭제 (마스터, 선행 4). 브랜드 중지 때 자동으로 지우지 않는다 (PM-74 A). 랜딩 경로 키는 지우기 전에 `SYS_RETIRED_KEY`',
 part='없음', keep='논리 삭제 뒤 1년 (선행 4)',
 cols=[
 ('식별·유형', [
  ('DISPLAY_PAGE_ID', '편성 페이지 고유 식별 번호', 'Display Page Unique Identifier', ID, 'N', '', 'PK', ''),
  cd('PAGE_TYPE_CD', '페이지 유형 코드', 'Page Type Code', desc='메인, 카테고리 메인, 브랜드관, 랜딩 (PM-64 A). 유형에 맞는 대상 칸만 채운다 (CK).', n=20),
  fk('DISPLAY_CATEGORY_ID', '전시 카테고리 식별 번호', 'Display Category Identifier', 'PRM_DISPLAY_CATEGORY', 'Y', extra='CK (테이블 수준)', desc='카테고리 메인이면 필수, 아니면 NULL (CK).'),
  fk('BRAND_ID', '브랜드 식별 번호', 'Brand Identifier', 'PRD_BRAND', 'Y', extra='CK (테이블 수준)', desc='브랜드관이면 필수, 아니면 NULL (CK). 고객 주소는 브랜드 공개 경로 키 (상품 PC-223 A).'),
  ('LANDING_PATH_KEY_VAL', '랜딩 경로 키', 'Landing Path Key Value', 'VARCHAR(50)', 'Y', '', 'UK, CK (형식), CK (테이블 수준)',
   '랜딩이면 필수, 아니면 NULL (CK). 영문 소문자·숫자·하이픈 2~50자. 고객 주소 `/p/{키}`. 재사용 금지 (`SYS_RETIRED_KEY` 유형 `DISPLAY_PAGE_PATH`, 시스템 넘김). 예: `winter-outer-guide`.'),
  ('ACTIVE_PAGE_KEY_VAL', '사용 중 페이지 키 (생성)', 'Active Page Key Value', 'VARCHAR(40)', 'Y', '', 'UK, 생성 컬럼 (STORED)',
   '`CASE WHEN USE_YN = \'Y\' AND DELETED_AT IS NULL THEN CONCAT(PAGE_TYPE_CD, \':\', COALESCE(DISPLAY_CATEGORY_ID, BRAND_ID, LANDING_PATH_KEY_VAL, 0)) END`. UK로 (유형, 대상)당 사용 중 페이지 1개 (PM-64 A). 메인은 `HOME:0` 하나.'),
 ]),
 ('이름', [('PAGE_NM', '페이지 관리 이름', 'Page Management Name', 'VARCHAR(100)', 'N', '', '', '관리자 화면 이름. 예: 메인 (12월).')]),
 ('운영', [use_yn('N이면 고객 주소가 열리지 않는다. 브랜드관은 판매 중 상품이 없고 브랜드가 중지되면 후속 브랜드관으로 넘긴다(조회 판정, PM-74 A).'),
          fk('RESPONSIBLE_ADMIN_USER_ID', '담당 관리자 식별 번호', 'Responsible Administrator Identifier', 'SYS_ADMIN_USER', 'Y', desc=_ADM), rowver()]),
 ],
 idx=['UK `UK_PRM_DISPLAY_PAGE_ACTIVE_PAGE_KEY_VAL` (`ACTIVE_PAGE_KEY_VAL`)', 'UK `UK_PRM_DISPLAY_PAGE_LANDING_PATH_KEY_VAL` (`LANDING_PATH_KEY_VAL`)',
      'IX `IX_PRM_DISPLAY_PAGE_DISPLAY_CATEGORY_ID` (`DISPLAY_CATEGORY_ID`, FK)', 'IX `IX_PRM_DISPLAY_PAGE_BRAND_ID` (`BRAND_ID`, FK, 브랜드 중지 때 찾기)',
      'IX `IX_PRM_DISPLAY_PAGE_RESPONSIBLE_ADMIN_USER_ID` (`RESPONSIBLE_ADMIN_USER_ID`, FK)'],
 check=['유형 ⇔ 대상: `HOME`이면 세 칸 NULL, `CATEGORY_MAIN`이면 `DISPLAY_CATEGORY_ID`만, `BRAND`이면 `BRAND_ID`만, `LANDING`이면 `LANDING_PATH_KEY_VAL`만 NOT NULL (PM-64 A)'])

# =========================================================== 9. 편성 섹션
table(t='PRM_DISPLAY_SECTION', ko='전시 편성 섹션', en='Display Section',
 desc='편성 페이지의 한 구역 (PM-63 A). 유형으로 배너·상품 목록·기획전 목록·콘텐츠 목록·텍스트·자동 목록을 나눈다 (PM-65 B). 자동 목록은 아이템 없이 정렬 방식으로 계산한다. '
      '메인 예약 교체는 섹션·아이템 노출 기간으로 한다 (PM-68 A). 예: 메인 "이번 주 신상품" = 상품 목록 섹션, 아이템 8개.',
 basis='PM-63 A, PM-65 B, PM-68 A, PM-76 A, PM-80 A, PM-97 A',
 pk='대리 PK `DISPLAY_SECTION_ID` `AUTO_INCREMENT` (MY-1 A)',
 delete='물리 삭제 (편성 행). 변경은 데이터 변경 로그 대상 (PM-85 A, 시스템 넘김)',
 part='없음', keep='페이지와 같이',
 cols=[
 ('식별·유형', [
  ('DISPLAY_SECTION_ID', '편성 섹션 고유 식별 번호', 'Display Section Unique Identifier', ID, 'N', '', 'PK, UK1', ''),
  fk('DISPLAY_PAGE_ID', '편성 페이지 식별 번호', 'Display Page Identifier', 'PRM_DISPLAY_PAGE'),
  cd('SECTION_TYPE_CD', '섹션 유형 코드', 'Section Type Code', desc='배너, 상품 목록, 기획전 목록, 콘텐츠 목록, 텍스트, 자동 목록 (PM-65 B). 아이템이 사본과 복합 FK로 같은 유형을 강제한다.', n=20, ck='CK (값 목록), UK1'),
 ]),
 ('표시', [
  ('SECTION_TITLE_NM', '섹션 제목', 'Section Title Name', 'VARCHAR(50)', 'Y', '', '', '화면 제목. NULL이면 제목 없음. 예: 이번 주 신상품.'),
  sort_sn('페이지 안 위에서부터 순서.'),
  ('SECTION_TEXT_CN', '텍스트 내용', 'Section Text Content', 'VARCHAR(667)', 'Y', '', 'CK (테이블 수준)', '텍스트 섹션만 필수, 아니면 NULL (CK).'),
 ]),
 ('자동 목록', [
  cd('AUTO_SORT_METHOD_CD', '자동 정렬 방식 코드', 'Automatic Sort Method Code', 'Y', desc='자동 목록이면 필수, 아니면 NULL (CK, PM-65 B). 기본 정렬과 같은 값 목록.', n=20, ck='CK (값 목록), CK (테이블 수준)'),
  fk('AUTO_SOURCE_DISPLAY_CATEGORY_ID', '자동 목록 원천 전시 카테고리 식별 번호', 'Automatic Source Display Category Identifier', 'PRM_DISPLAY_CATEGORY', 'Y',
     desc='자동 목록이 어느 메뉴 상품에서 뽑을지. NULL이면 페이지 대상(카테고리 메인 = 그 메뉴, 브랜드관 = 그 브랜드, 메인 = 전체). 자동 목록이 아니면 NULL (CK).'),
  qty('AUTO_ITEM_LIMIT_CNT', '자동 목록 개수', 'Automatic Item Limit Count', '자동 목록이면 1 이상 필수 (CK). 예: 8.', null='Y', df='', ck='CK (1 이상), CK (테이블 수준)'),
  qty('SALES_AGGREGATE_DAY_CNT', '판매량 집계 기간 일수', 'Sales Aggregate Day Count', '판매량순(`BEST`) 자동 목록이면 1~365 필수, 아니면 NULL (CK). 원천은 상품 판매 일 집계의 최근 이 일수 합계, 화면에 "최근 n일 판매량 기준" (PM-97 A, 표시광고법 시행령 3조 3항, 고시 14-나). 예: 주간 베스트 7, 월간 베스트 30.', null='Y', df='', ck='CK (1~365), CK (테이블 수준)'),
 ]),
 ('노출', period('NULL이면 바로.', 'NULL이면 계속. 시작보다 뒤 (CK).') + [channel(), use_yn()]),
 ],
 idx=['UK `UK_PRM_DISPLAY_SECTION_ID_TYPE` (`DISPLAY_SECTION_ID`, `SECTION_TYPE_CD`) (아이템 복합 FK가 가리킴, PM-65 B, 원래 이름 `UK_PRM_DISPLAY_SECTION_DISPLAY_SECTION_ID_SECTION_TYPE_CD`)',
      'IX `IX_PRM_DISPLAY_SECTION_PAGE_SORT` (`DISPLAY_PAGE_ID`, `SORT_SN`) (FK, 화면 순서)',
      'IX `IX_PRM_DISPLAY_SECTION_AUTO_SOURCE_DISPLAY_CATEGORY_ID` (`AUTO_SOURCE_DISPLAY_CATEGORY_ID`, FK)'],
 check=[_PER_CK, _CH_CK,
        '`(SECTION_TYPE_CD = \'TEXT\') = (SECTION_TEXT_CN IS NOT NULL)`',
        '`(SECTION_TYPE_CD = \'AUTO\') = (AUTO_SORT_METHOD_CD IS NOT NULL AND AUTO_ITEM_LIMIT_CNT IS NOT NULL)` 이고 `SECTION_TYPE_CD = \'AUTO\' OR AUTO_SOURCE_DISPLAY_CATEGORY_ID IS NULL` (PM-65 B)',
        '`(AUTO_SORT_METHOD_CD <=> \'BEST\') = (SALES_AGGREGATE_DAY_CNT IS NOT NULL)`이고 `SALES_AGGREGATE_DAY_CNT IS NULL OR SALES_AGGREGATE_DAY_CNT BETWEEN 1 AND 365` (PM-97 A)'])

# =========================================================== 10. 섹션 아이템
table(t='PRM_DISPLAY_SECTION_ITEM', ko='전시 편성 섹션 아이템', en='Display Section Item',
 desc='섹션 안 배너·상품·기획전·콘텐츠 한 칸 (PM-63 A). 대상은 스타일(+컬러)·기획전·콘텐츠·전시 카테고리·외부 URL 중 정확히 하나 (PM-66 A, 선행 6). 섹션 유형 사본 + 복합 FK로 유형에 맞는 대상만 들어온다 (PM-65 B). '
      '판매 종료·숨김 상품은 조회 때 거른다 (PM-61 A). 기획전·콘텐츠 아이템은 대상이 공개 상태일 때만 보이고, 기획전·콘텐츠 종료·철회 트랜잭션이 그 대상을 가리키는 아이템의 노출 종료를 그 시각으로 당긴다 (PM-96 A). 예: 메인 배너 1번 = 블랙프라이데이 기획전, PC 1920×600·모바일 750×900 이미지.',
 basis='선행 6, PM-61 A, PM-65 B, PM-66 A, PM-67 A, PM-68 A, PM-76 A, PM-96 A',
 pk='대리 PK `DISPLAY_SECTION_ITEM_ID` `AUTO_INCREMENT` (MY-1 A)',
 delete='물리 삭제 (편성 행). 변경은 데이터 변경 로그 대상 (PM-85 A)',
 part='없음', keep='섹션과 같이',
 cols=[
 ('식별', [
  ('DISPLAY_SECTION_ITEM_ID', '섹션 아이템 고유 식별 번호', 'Display Section Item Unique Identifier', ID, 'N', '', 'PK', ''),
  fk('DISPLAY_SECTION_ID', '편성 섹션 식별 번호', 'Display Section Identifier', 'PRM_DISPLAY_SECTION', extra='복합 FK'),
  cd('SECTION_TYPE_CD', '섹션 유형 코드 (사본)', 'Section Type Code Copy', desc='부모 섹션 유형 사본. (`DISPLAY_SECTION_ID`, `SECTION_TYPE_CD`) → 섹션 UK 복합 FK로 부모와 같아야 한다 (PM-65 B). 텍스트·자동 목록 섹션에는 아이템을 둘 수 없다 (CK).', n=20, ck='CK (값 목록), 복합 FK, CK (테이블 수준)'),
 ]),
 ('대상', [
  fk('STYLE_ID', '스타일 식별 번호', 'Style Identifier', 'PRD_STYLE', 'Y', extra='CK (테이블 수준)', desc='상품 아이템.'),
  ('STYLE_COLOR_ID', '스타일 컬러 식별 번호', 'Style Color Identifier', ID, 'Y', '', '복합 FK', '상품 아이템에서 컬러를 고를 때. (`STYLE_ID`, `STYLE_COLOR_ID`) → 상품 스타일 컬러 UK (PM-66 A, 상품 PC-266 A).'),
  fk('EXHIBITION_ID', '기획전 식별 번호', 'Exhibition Identifier', 'PRM_EXHIBITION', 'Y', extra='CK (테이블 수준)'),
  fk('DISPLAY_CONTENT_ID', '전시 콘텐츠 식별 번호', 'Display Content Identifier', 'PRM_DISPLAY_CONTENT', 'Y', extra='CK (테이블 수준)'),
  fk('LINK_DISPLAY_CATEGORY_ID', '링크 전시 카테고리 식별 번호', 'Link Display Category Identifier', 'PRM_DISPLAY_CATEGORY', 'Y', extra='CK (테이블 수준)', desc='메뉴로 가는 배너.'),
  ('EXTERNAL_LINK_URL', '외부 링크 주소', 'External Link URL', 'VARCHAR(500)', 'Y', '', 'CK (테이블 수준)', '외부 협업 사이트 등. `https://`로 시작 (CK).'),
 ]),
 ('이미지·문구', [
  ('ITEM_TITLE_NM', '아이템 문구', 'Item Title Name', 'VARCHAR(50)', 'Y', '', '', '배너 위 문구. NULL이면 대상 이름.'),
  ('PC_IMAGE_PATH_VAL', 'PC 이미지 경로', 'PC Image Path Value', 'VARCHAR(500)', 'Y', '', 'CK (테이블 수준)', '배너 섹션이면 필수 (CK, PM-67 A). 상품·기획전·콘텐츠 아이템은 NULL이면 대상 대표 이미지.'),
  ('MOBILE_IMAGE_PATH_VAL', '모바일 이미지 경로', 'Mobile Image Path Value', 'VARCHAR(500)', 'Y', '', 'CK (테이블 수준)', '모바일 웹·앱 공용. 배너 섹션이면 필수 (CK, PM-67 A).'),
  ('ALTERNATIVE_TEXT_CN', '대체 텍스트', 'Alternative Text Content', 'VARCHAR(167)', 'Y', '', 'CK (테이블 수준)', '이미지가 있으면 필수 (CK, 상품 결정 12 C와 같은 기준).'),
  sort_sn('섹션 안 순서.'),
 ]),
 ('노출', period('NULL이면 섹션 기준. 메인 예약 교체는 새 아이템을 같은 기간으로 미리 넣어 둔다 (PM-68 A).', 'NULL이면 계속. 시작보다 뒤 (CK). 대상 기획전·콘텐츠가 종료·철회되면 그 트랜잭션이 비었거나 더 늦은 값을 종료·철회 시각으로 당긴다 (PM-96 A, 고시 3-라(8)), 매일 검증이 대조.') + [channel(), use_yn()]),
 ],
 idx=['FK `FK_PRM_DISPLAY_SECTION_ITEM_SECTION_TYPE` (`DISPLAY_SECTION_ID`, `SECTION_TYPE_CD`) → `PRM_DISPLAY_SECTION` (`DISPLAY_SECTION_ID`, `SECTION_TYPE_CD`) UK (복합 FK, PM-65 B)',
      'FK `FK_PRM_DISPLAY_SECTION_ITEM_STYLE_COLOR` (`STYLE_ID`, `STYLE_COLOR_ID`) → `PRD_STYLE_COLOR` (`STYLE_ID`, `STYLE_COLOR_ID`) UK (복합 FK)',
      'IX `IX_PRM_DISPLAY_SECTION_ITEM_SECTION_SORT` (`DISPLAY_SECTION_ID`, `SORT_SN`) (화면 순서)',
      'IX `IX_PRM_DISPLAY_SECTION_ITEM_STYLE_ID` (`STYLE_ID`, FK, 판매 중지 상품이 남은 편성 찾기)', 'IX `IX_PRM_DISPLAY_SECTION_ITEM_EXHIBITION_ID` (`EXHIBITION_ID`, FK)',
      'IX `IX_PRM_DISPLAY_SECTION_ITEM_DISPLAY_CONTENT_ID` (`DISPLAY_CONTENT_ID`, FK)', 'IX `IX_PRM_DISPLAY_SECTION_ITEM_LINK_DISPLAY_CATEGORY_ID` (`LINK_DISPLAY_CATEGORY_ID`, FK)'],
 check=[_PER_CK, _CH_CK,
        '대상 다섯(`STYLE_ID`, `EXHIBITION_ID`, `DISPLAY_CONTENT_ID`, `LINK_DISPLAY_CATEGORY_ID`, `EXTERNAL_LINK_URL`) 중 정확히 하나 NOT NULL (선행 6, PM-66 A)',
        '유형 ⇔ 대상: `PRODUCT_LIST` → `STYLE_ID`, `EXHIBITION_LIST` → `EXHIBITION_ID`, `CONTENT_LIST` → `DISPLAY_CONTENT_ID`, `BANNER`는 다섯 중 아무거나, `TEXT`·`AUTO`는 행 불가 (PM-65 B)',
        '`SECTION_TYPE_CD <> \'BANNER\' OR (PC_IMAGE_PATH_VAL IS NOT NULL AND MOBILE_IMAGE_PATH_VAL IS NOT NULL)` (PM-67 A)',
        '`(PC_IMAGE_PATH_VAL IS NULL AND MOBILE_IMAGE_PATH_VAL IS NULL) OR ALTERNATIVE_TEXT_CN IS NOT NULL`',
        '`EXTERNAL_LINK_URL IS NULL OR EXTERNAL_LINK_URL LIKE \'https://%\'`'])

# =========================================================== 11. 전시 콘텐츠
table(t='PRM_DISPLAY_CONTENT', ko='전시 콘텐츠', en='Display Content', ldel=True,
 desc='스냅·코디·매거진·영상 콘텐츠 1개 = 1행 (PM-69 A). 본문은 블록 JSON (PM-71 A), 나온 상품은 콘텐츠 상품 태그 (PM-70 A). 장바구니·주문 상품의 `DISPLAY_CONTENT_ID`가 가리킨다(주문 OC-36 B, 주문 상품은 값 참조 + 번호 사본, PM-87 A). '
      '모델·촬영물 사용 허용 기간이 지나면 일 배치가 종료하고 담당에게 알린다 (PM-72 A). 예: `CNT2612-0001` "출근룩 코디" 매거진.',
 basis='주문 OC-36 B, PM-59 A, PM-69 A~PM-72 A, PM-76 A~PM-78 A, PM-85 A~PM-87 A, PM-90 A, PM-98 A',
 pk='대리 PK `DISPLAY_CONTENT_ID` `AUTO_INCREMENT` (MY-1 A). 업무 키는 콘텐츠 번호 `CONTENT_NO` UK',
 delete='상태로 종료·철회. 마지막 게시 버전의 최소 보존 일시가 지나면 일 배치가 태그·노출 대상부터 물리 삭제 (PM-86 A, PM-89 A). 콘텐츠 번호는 `SYS_RETIRED_KEY` 유형 `DISPLAY_CONTENT_NO`. 공개 전은 논리 삭제',
 part='없음', keep='게시 종료 + 6개월 이상 (PM-86 A)',
 cols=[
 ('식별', [
  ('DISPLAY_CONTENT_ID', '전시 콘텐츠 고유 식별 번호', 'Display Content Unique Identifier', ID, 'N', '', 'PK', '장바구니 `DISPLAY_CONTENT_ID`가 FK, 주문 상품은 값으로 가리킨다 (PM-87 A).'),
  ('CONTENT_NO', '콘텐츠 번호', 'Content Number', 'VARCHAR(12)', 'N', '', 'UK, CK (형식)', '`CNT` + YYMM + `-` + 순번 4자리 (PM-69 A, 기획전 번호와 같은 규칙). 고객 주소 `/content/{번호}`. 재사용 금지. 예: `CNT2612-0001`.'),
  cd('CONTENT_TYPE_CD', '콘텐츠 유형 코드', 'Content Type Code', desc='스냅, 코디, 매거진, 영상 (PM-69 A).', n=20),
  fk('CAMPAIGN_ID', '캠페인 식별 번호', 'Campaign Identifier', 'PRM_CAMPAIGN', 'Y', desc='묶이는 캠페인 (PM-90 A).'),
 ]),
 ('제목·본문', [
  ('CONTENT_TITLE_NM', '콘텐츠 제목', 'Content Title Name', 'VARCHAR(100)', 'N', '', '', '고객 화면 제목. 예: 출근룩 코디 5가지.'),
  ('SUMMARY_DESC', '요약 문구', 'Summary Description', 'VARCHAR(167)', 'Y', '', '', '목록 카드 한 줄.'),
  ('THUMBNAIL_IMAGE_PATH_VAL', '대표 이미지 경로', 'Thumbnail Image Path Value', 'VARCHAR(500)', 'N', '', '', '목록 카드 이미지.'),
  ('BODY_BLOCK_JSON', '본문 블록', 'Body Block JSON', 'JSON', 'N', '', '',
   '블록 배열: 글·이미지(경로·대체 텍스트)·영상·상품 태그 묶음(태그 행의 이미지 키) (PM-71 A). 상품은 태그 테이블이 가리키고 JSON에 스타일 ID를 두지 않는다. 화면이 블록 순서대로 그린다. '
   '리뷰 사진·영상을 쓰는 이미지·영상 블록은 출처 키 `reviewMediaId`(리뷰 미디어 ID 값)를 두고, 저장 때 그 미디어의 마케팅 활용 동의가 Y인지 앱이 검사한다 (PM-149 A, 리뷰 PM-147 A).'),
  ('BODY_JSON_STRUCTURE_VER', '본문 JSON 구조 버전', 'Body JSON Structure Version', 'INT', 'N', '1', 'CK (1 이상)', '블록 형식이 바뀌면 올린다 (상품 PC-198 A와 같은 방식).'),
 ]),
 ('사용 허용', [
  ts('USAGE_ALLOWED_UNTIL_AT', '사용 허용 종료 일시', 'Usage Allowed Until At', '모델 초상권·촬영물 사용 계약 끝. NULL이면 제한 없음. 지나면 일 배치가 종료로 바꾸고 담당에게 알림, 정책값 일수 전에 사전 알림 (PM-72 A, 알림 넘김). '
     '쓰고 있는 리뷰 사진의 마케팅 활용 동의가 철회되면 철회 트랜잭션이 이 값을 철회 시각으로 당기고 담당에게 알린다 (PM-149 A).'),
  ('USAGE_CONDITION_MEMO_CN', '사용 조건 메모', 'Usage Condition Memo Content', 'VARCHAR(334)', 'Y', '', '', '계약 조건 요약. 구조화는 계약 도메인 몫 (상품 PC-171과 같음). 예: 모델 A 국내 온라인만 2027-02-28까지.'),
 ]),
 ('경제적 이해관계 표시', [
  yn('SPONSORED_YN', '경제적 대가 여부', 'Sponsored Yes or No', 'N', '출연자·작성자에게 원고료·상품 제공 등 대가를 주었으면 Y (PM-98 A, 고시 Ⅱ 3-나(2)). 공개 뒤 바꾸면 새 게시 버전.', ck='CK (Y/N), CK (테이블 수준)'),
  ('SPONSORSHIP_DISCLOSURE_DESC', '협찬·광고 표시 문구', 'Sponsorship Disclosure Description', 'VARCHAR(50)', 'Y', '', 'CK (테이블 수준)', '대가 여부 Y면 필수, N이면 NULL (CK). 화면 제목 아래에 보이고 게시 버전 사본에 들어간다 (PM-98 A). 예: 광고 · 원고료를 받아 작성했습니다.'),
 ]),
 ('노출', period('고객에게 보이기 시작하는 시각.', 'NULL이면 계속. 시작보다 뒤 (CK).', null='N') + [channel(), use_yn()]),
 ('상태', status('작성, 검수 대기, 예약, 공개, 종료, 철회 (PM-59 A와 같은 값).')),
 ('승인', approval()),
 ('운영', [rowver()]),
 ],
 idx=['UK `UK_PRM_DISPLAY_CONTENT_CONTENT_NO` (`CONTENT_NO`)',
      'IX `IX_PRM_DISPLAY_CONTENT_STATUS_START` (`DISPLAY_STATUS_CD`, `DISPLAY_START_AT`) (원래 이름 `IX_PRM_DISPLAY_CONTENT_DISPLAY_STATUS_CD_DISPLAY_START_AT`)',
      'IX `IX_PRM_DISPLAY_CONTENT_USAGE_ALLOWED_UNTIL_AT` (`USAGE_ALLOWED_UNTIL_AT`) (사용 기간 배치)',
      'IX `IX_PRM_DISPLAY_CONTENT_DISPLAY_CHANNEL` (`(CAST(DISPLAY_CHANNEL_JSON AS CHAR(20) ARRAY))`) (다값 인덱스)',
      'IX `IX_PRM_DISPLAY_CONTENT_CAMPAIGN_ID` (`CAMPAIGN_ID`, FK)', 'IX `IX_PRM_DISPLAY_CONTENT_AUTHOR_ADMIN_USER_ID` (`AUTHOR_ADMIN_USER_ID`, FK)', 'IX `IX_PRM_DISPLAY_CONTENT_APPROVER_ADMIN_USER_ID` (`APPROVER_ADMIN_USER_ID`, FK)'],
 check=[_PER_CK, _CH_CK] + _APP_CK + ['`REGEXP_LIKE(CONTENT_NO, \'^CNT[0-9]{4}-[0-9]{4}$\', \'c\')`',
        '`(SPONSORED_YN = \'Y\') = (SPONSORSHIP_DISCLOSURE_DESC IS NOT NULL)` (PM-98 A)'])

# =========================================================== 12. 콘텐츠 상품 태그
table(t='PRM_DISPLAY_CONTENT_PRODUCT', ko='전시 콘텐츠 상품 태그', en='Display Content Product Tag',
 desc='콘텐츠에 나온 상품 (PM-70 A). 사진 위 좌표를 두면 그 자리에 태그 점을 그린다. 숨김·판매 종료 상품은 조회 때 거른다 (PM-61 A). 예: 코디 사진 2번 이미지의 (42.5%, 30.0%)에 코트 블랙.',
 basis='PM-61 A, PM-70 A',
 pk='대리 PK `DISPLAY_CONTENT_PRODUCT_ID` `AUTO_INCREMENT` (MY-1 A). 한 상품이 여러 이미지에 나올 수 있어 UK 없음',
 delete='물리 삭제. 콘텐츠를 물리 삭제할 때 함께',
 part='없음', keep='콘텐츠와 같이',
 cols=[
 ('식별', [
  ('DISPLAY_CONTENT_PRODUCT_ID', '콘텐츠 상품 태그 고유 식별 번호', 'Display Content Product Unique Identifier', ID, 'N', '', 'PK', ''),
  fk('DISPLAY_CONTENT_ID', '전시 콘텐츠 식별 번호', 'Display Content Identifier', 'PRM_DISPLAY_CONTENT'),
 ]),
 ('상품', [
  fk('STYLE_ID', '스타일 식별 번호', 'Style Identifier', 'PRD_STYLE'),
  ('STYLE_COLOR_ID', '스타일 컬러 식별 번호', 'Style Color Identifier', ID, 'Y', '', '복합 FK', '사진 속 컬러. (`STYLE_ID`, `STYLE_COLOR_ID`) → 상품 스타일 컬러 UK.'),
 ]),
 ('위치', [
  ('TAG_IMAGE_KEY_VAL', '태그 이미지 키', 'Tag Image Key Value', 'VARCHAR(50)', 'Y', '', 'CK (테이블 수준)', '본문 블록 JSON의 이미지 블록 키. NULL이면 이미지 태그가 아니라 "이 코디 상품" 목록에만.'),
  ('TAG_POSITION_X_RT', '태그 가로 위치 비율', 'Tag Position X Rate', 'DECIMAL(5,2)', 'Y', '', 'CK (테이블 수준)', '이미지 왼쪽에서 % (0~100). 이미지 키와 X·Y는 함께 NULL / NOT NULL (CK).'),
  ('TAG_POSITION_Y_RT', '태그 세로 위치 비율', 'Tag Position Y Rate', 'DECIMAL(5,2)', 'Y', '', 'CK (테이블 수준)', '이미지 위에서 % (0~100).'),
  sort_sn('"이 코디 상품" 목록 순서.'),
 ]),
 ],
 idx=['FK `FK_PRM_DISPLAY_CONTENT_PRODUCT_STYLE_COLOR` (`STYLE_ID`, `STYLE_COLOR_ID`) → `PRD_STYLE_COLOR` (`STYLE_ID`, `STYLE_COLOR_ID`) UK (복합 FK)',
      'IX `IX_PRM_DISPLAY_CONTENT_PRODUCT_CONTENT_SORT` (`DISPLAY_CONTENT_ID`, `SORT_SN`) (FK)', 'IX `IX_PRM_DISPLAY_CONTENT_PRODUCT_STYLE_ID` (`STYLE_ID`, FK, 상품 상세 "이 상품 코디")'],
 check=['(`TAG_IMAGE_KEY_VAL`, `TAG_POSITION_X_RT`, `TAG_POSITION_Y_RT`) 모두 NULL 또는 모두 NOT NULL이고, 값이 있으면 X·Y가 0~100 (PM-70 A)'])

# =========================================================== 13. 공지
table(t='PRM_NOTICE', ko='공지', en='Notice', ldel=True,
 desc='고객 공지 게시판 (PM-75 A). 일반·이벤트 결과·개인정보 유출 3가지. 개인정보 유출 게시는 시스템이 넘긴 것으로, 연락처를 모르는 대상에게 알리려고 30일 이상 게시한다(종료 ≥ 시작 + 30일 CK, 시스템 SY-44 A, 알림 NT-31 A). '
      '게시 시작·종료는 관리자 작업 로그 `PII_BREACH_RESPONSE` 행으로도 남긴다. 고객센터는 공지를 두지 않는다(고객센터 넘김). 예: 2026-12-11 09:00~2027-01-10 09:00 개인정보 유출 공지(사고 번호 `PIB20261210-01`).',
 basis='시스템 SY-44 A, 알림 NT-31 A, 개인정보 보호법 34조, PM-75 A, PM-78 A, PM-85 A',
 pk='대리 PK `NOTICE_ID` `AUTO_INCREMENT` (MY-1 A)',
 delete='상태로 종료. 마지막 게시 버전 최소 보존 일시가 지나면 일 배치가 물리 삭제 (PM-86 A). 개인정보 유출 공지는 관리자 작업 로그 보관(3년)과 별개로 같은 기준. 공개 전은 논리 삭제',
 part='없음', keep='게시 종료 + 6개월 이상 (PM-86 A)',
 cols=[
 ('식별', [
  ('NOTICE_ID', '공지 고유 식별 번호', 'Notice Unique Identifier', ID, 'N', '', 'PK', ''),
  cd('NOTICE_TYPE_CD', '공지 유형 코드', 'Notice Type Code', desc='일반, 이벤트 결과, 개인정보 유출 (PM-75 A), 리뷰 운영 정책 (리뷰 PM-142 A).', n=20),
  ('PII_BREACH_INCIDENT_NO', '개인정보 유출 사고 번호', 'Personal Information Breach Incident Number', 'VARCHAR(14)', 'Y', '', 'CK (형식), CK (테이블 수준)',
   '유출 공지면 필수, 아니면 NULL (CK). `PIB` + 인지 일자 8자리 + `-` + 2자리 순번 (시스템 SY-44 A 형식, 관리자 작업 로그 참고 JSON과 같은 값). 예: `PIB20261210-01`.'),
 ]),
 ('내용', [
  ('NOTICE_TITLE_NM', '공지 제목', 'Notice Title Name', 'VARCHAR(100)', 'N', '', '', ''),
  ('NOTICE_BODY_CN', '공지 본문', 'Notice Body Content', 'TEXT', 'N', '', '', '정제한 본문(허용 태그만, 앱). 유출 공지는 유출 항목·시점·경위·대응·연락처를 담는다(개인정보 보호법 34조 1항, 앱 검사 목록).'),
  yn('TOP_FIXED_YN', '상단 고정 여부', 'Top Fixed Yes or No', 'N', 'Y면 목록 맨 위. 유출 공지는 Y만 (CK).', ck='CK (Y/N), CK (테이블 수준)'),
 ]),
 ('게시', [
  ts('POST_START_AT', '게시 시작 일시', 'Post Start At', '공개 배치가 이 시각에 공개로 바꾼다.', null='N'),
  ts('POST_END_AT', '게시 종료 일시', 'Post End At', 'NULL이면 계속. 유출 공지는 필수이고 시작 + 30일 이상 (CK, SY-44 A). 30일 전에 내리려는 화면 요청은 거부.', ck='CK (테이블 수준)'),
  use_yn('N이면 숨김. 유출 공지는 게시 기간 안에 N으로 바꿀 수 없다(앱 검사).'),
 ]),
 ('상태', status('작성, 검수 대기, 예약, 공개, 종료, 철회 (PM-59 A와 같은 값).')),
 ('승인', approval()),
 ('운영', [rowver()]),
 ],
 idx=['IX `IX_PRM_NOTICE_STATUS_START` (`DISPLAY_STATUS_CD`, `POST_START_AT`) (목록·배치, 원래 이름 `IX_PRM_NOTICE_DISPLAY_STATUS_CD_POST_START_AT`)',
      'IX `IX_PRM_NOTICE_AUTHOR_ADMIN_USER_ID` (`AUTHOR_ADMIN_USER_ID`, FK)', 'IX `IX_PRM_NOTICE_APPROVER_ADMIN_USER_ID` (`APPROVER_ADMIN_USER_ID`, FK)'],
 check=_APP_CK + ['`POST_END_AT IS NULL OR POST_END_AT > POST_START_AT`',
        '`NOTICE_TYPE_CD <> \'PII_BREACH\' OR (POST_END_AT IS NOT NULL AND POST_END_AT >= POST_START_AT + INTERVAL 30 DAY AND TOP_FIXED_YN = \'Y\')` (SY-44 A, PM-75 A)',
        '`(NOTICE_TYPE_CD = \'PII_BREACH\') = (PII_BREACH_INCIDENT_NO IS NOT NULL)`이고 값이 있으면 `REGEXP_LIKE(PII_BREACH_INCIDENT_NO, \'^PIB[0-9]{8}-[0-9]{2}$\', \'c\')`'])

# =========================================================== 14. 노출 대상
table(t='PRM_DISPLAY_TARGET', ko='전시 노출 대상', en='Display Target Audience',
 desc='특정 회원에게만 보이는 노출 (PM-77 A). 기획전·편성 섹션·섹션 아이템·콘텐츠 중 하나에 대상 행을 단다(배타 FK). 행이 없으면 모두에게 보인다. 같은 부모의 행끼리는 OR. '
      '프로모션 할인 정책 대상(PM-16 A)과 같은 방식. 예: VIP 프리오더 기획전 = 등급 VIP 1행 + VVIP 1행. 주소로 직접 들어오면 "대상 회원 전용" 안내.',
 basis='선행 6, 프로모션 PM-16 A, PM-77 A',
 pk='대리 PK `DISPLAY_TARGET_ID` `AUTO_INCREMENT` (MY-1 A)',
 delete='물리 삭제. 부모를 물리 삭제할 때 함께', part='없음', keep='부모와 같이',
 cols=[
 ('식별·부모', [
  ('DISPLAY_TARGET_ID', '노출 대상 고유 식별 번호', 'Display Target Unique Identifier', ID, 'N', '', 'PK', ''),
  fk('EXHIBITION_ID', '기획전 식별 번호', 'Exhibition Identifier', 'PRM_EXHIBITION', 'Y', extra='CK (테이블 수준)'),
  fk('DISPLAY_SECTION_ID', '편성 섹션 식별 번호', 'Display Section Identifier', 'PRM_DISPLAY_SECTION', 'Y', extra='CK (테이블 수준)'),
  fk('DISPLAY_SECTION_ITEM_ID', '섹션 아이템 식별 번호', 'Display Section Item Identifier', 'PRM_DISPLAY_SECTION_ITEM', 'Y', extra='CK (테이블 수준)'),
  fk('DISPLAY_CONTENT_ID', '전시 콘텐츠 식별 번호', 'Display Content Identifier', 'PRM_DISPLAY_CONTENT', 'Y', extra='CK (테이블 수준)'),
  ('TARGET_PARENT_KEY_VAL', '대상 부모 키 (생성)', 'Target Parent Key Value', 'VARCHAR(25)', 'N', '', '생성 컬럼 (STORED)',
   '`CASE WHEN EXHIBITION_ID IS NOT NULL THEN CONCAT(\'E:\', EXHIBITION_ID) WHEN DISPLAY_SECTION_ID IS NOT NULL THEN CONCAT(\'S:\', DISPLAY_SECTION_ID) WHEN DISPLAY_SECTION_ITEM_ID IS NOT NULL THEN CONCAT(\'I:\', DISPLAY_SECTION_ITEM_ID) ELSE CONCAT(\'C:\', DISPLAY_CONTENT_ID) END`.'),
 ]),
 ('대상', [
  cd('AUDIENCE_TYPE_CD', '노출 대상 구분 코드', 'Audience Type Code', desc='회원 등급, 비회원, 회원 전체, 신규 회원, 임직원 (PM-77 A). 회원 등급이면 등급 FK 필수 (CK). 신규 회원 기준 일수는 정책값.', n=20),
  fk('GRADE_ID', '회원 등급 기준 버전 식별 번호', 'Member Grade Version Identifier', 'MBR_GRADE', 'Y', extra='CK (테이블 수준)', desc='대상이 회원 등급일 때만 (CK). 등급 버전이 바뀌면 같은 등급 코드의 새 버전을 화면이 함께 넣는다(앱).'),
  ('AUDIENCE_KEY_VAL', '대상 키 (생성)', 'Audience Key Value', 'VARCHAR(40)', 'N', '', '생성 컬럼 (STORED)', '`CONCAT(AUDIENCE_TYPE_CD, \':\', COALESCE(GRADE_ID, 0))`. UK (부모 키, 대상 키).'),
 ]),
 ],
 idx=['UK `UK_PRM_DISPLAY_TARGET_PARENT_AUDIENCE` (`TARGET_PARENT_KEY_VAL`, `AUDIENCE_KEY_VAL`) (원래 이름 `UK_PRM_DISPLAY_TARGET_TARGET_PARENT_KEY_VAL_AUDIENCE_KEY_VAL`)',
      'IX `IX_PRM_DISPLAY_TARGET_EXHIBITION_ID` (`EXHIBITION_ID`, FK)', 'IX `IX_PRM_DISPLAY_TARGET_DISPLAY_SECTION_ID` (`DISPLAY_SECTION_ID`, FK)',
      'IX `IX_PRM_DISPLAY_TARGET_DISPLAY_SECTION_ITEM_ID` (`DISPLAY_SECTION_ITEM_ID`, FK)', 'IX `IX_PRM_DISPLAY_TARGET_DISPLAY_CONTENT_ID` (`DISPLAY_CONTENT_ID`, FK)',
      'IX `IX_PRM_DISPLAY_TARGET_GRADE_ID` (`GRADE_ID`, FK)'],
 check=['부모 네 칸(`EXHIBITION_ID`, `DISPLAY_SECTION_ID`, `DISPLAY_SECTION_ITEM_ID`, `DISPLAY_CONTENT_ID`) 중 정확히 하나 NOT NULL (선행 6)',
        '`(AUDIENCE_TYPE_CD = \'MEMBER_GRADE\') = (GRADE_ID IS NOT NULL)` (PM-77 A)'])

# =========================================================== 15. 검색 사전
table(t='PRM_SEARCH_DICTIONARY', ko='검색 사전', en='Search Dictionary', ldel=True,
 desc='검색 동의어·추천 검색어·금칙어 (PM-83 A). 운영자가 관리하고 검색엔진 설정으로 내보낸다. 컬러 검색 별칭은 상품 컬러 행의 JSON(PC-255 A)을 그대로 쓰고 여기 두지 않는다. '
      '결과 없는 검색어는 검색어 로그를 집계해 보여 주고 이 테이블에 동의어를 더해 처리한다 (PM-84 A). 예: 동의어 "트위드 자켓" → ["트위드 재킷"], 추천 검색어 "패딩" 순서 1.',
 basis='선행 12, 상품 PC-255 A, 시스템 `SYS_SEARCH_KEYWORD_LOG`, PM-83 A, PM-84 A',
 pk='대리 PK `SEARCH_DICTIONARY_ID` `AUTO_INCREMENT` (MY-1 A)',
 delete='논리 삭제 (마스터). 삭제 뒤 1년이 지나면 일 배치가 물리 삭제 (선행 4)', part='없음', keep='논리 삭제 뒤 1년',
 cols=[
 ('식별', [
  ('SEARCH_DICTIONARY_ID', '검색 사전 고유 식별 번호', 'Search Dictionary Unique Identifier', ID, 'N', '', 'PK', ''),
  cd('DICTIONARY_TYPE_CD', '사전 유형 코드', 'Dictionary Type Code', desc='동의어, 추천 검색어, 금칙어 (PM-83 A).', n=20),
 ]),
 ('단어', [
  ('KEYWORD_VAL', '단어', 'Keyword Value', 'VARCHAR(34)', 'N', '', '', '고객이 입력하거나 보는 단어. 예: 트위드 자켓.'),
  ('NORMALIZED_KEYWORD_VAL', '정규화 단어', 'Normalized Keyword Value', 'VARCHAR(34)', 'N', '', '', '공백 제거·소문자 (앱). 같은 단어 판정에 쓴다.'),
  ('TARGET_KEYWORD_JSON', '대상 단어 목록', 'Target Keyword JSON', 'JSON', 'Y', '', 'CK (테이블 수준)', '동의어면 필수 배열, 아니면 NULL (CK). 예: `["트위드 재킷", "트위드재킷"]`.'),
  ('ACTIVE_KEYWORD_KEY_VAL', '사용 중 단어 키 (생성)', 'Active Keyword Key Value', 'VARCHAR(60)', 'Y', '', 'UK, 생성 컬럼 (STORED)',
   '`CASE WHEN DELETED_AT IS NULL THEN CONCAT(DICTIONARY_TYPE_CD, \':\', NORMALIZED_KEYWORD_VAL) END`. 삭제되지 않은 행끼리 같은 유형·단어 중복을 막는다.'),
 ]),
 ('노출', [sort_sn('추천 검색어 순서. 다른 유형은 0.')] + period('NULL이면 바로.', 'NULL이면 계속. 시작보다 뒤 (CK).') + [use_yn()]),
 ],
 idx=['UK `UK_PRM_SEARCH_DICTIONARY_ACTIVE_KEYWORD_KEY_VAL` (`ACTIVE_KEYWORD_KEY_VAL`)',
      'IX `IX_PRM_SEARCH_DICTIONARY_TYPE_SORT` (`DICTIONARY_TYPE_CD`, `SORT_SN`) (추천 검색어 조회, 원래 이름 `IX_PRM_SEARCH_DICTIONARY_DICTIONARY_TYPE_CD_SORT_SN`)'],
 check=[_PER_CK, '`(DICTIONARY_TYPE_CD = \'SYNONYM\') = (TARGET_KEYWORD_JSON IS NOT NULL)` (PM-83 A)'])

# =========================================================== 16. 게시 버전 이력
table(t='PRM_DISPLAY_PUBLISH_HIST', ko='전시 게시 버전 이력', en='Display Publish Version History',
 desc='기획전·콘텐츠·공지를 승인해 공개할 때마다 그때 고객이 본 내용을 1행 (PM-85 A, 표시·광고 증빙). 다시 고쳐 승인하면 이전 버전을 닫고(종료 일시) 새 버전을 넣는다. 진행 중 버전은 대상당 1개 (함수 UK). '
      '종료 + 6개월(정책값)까지는 지우지 않는다(최소 보존 일시, 전자상거래법 시행령 6조 1항 1호, 상품 PC-204 A·PC-301 A와 같은 방식, PM-86 A). 편성 섹션·아이템은 데이터 변경 로그만 (시스템 넘김). '
      '예: 블랙프라이데이 v1 "최대 50%" 12-20~12-21, v2 "최대 40%" 12-21~12-27, 두 행 모두 2027-06-27까지 보존.',
 basis='전자상거래법 시행령 6조 1항 1호, 상품 PC-194 A·PC-204 A·PC-301 A, 프로모션 PM-47 A, PM-78 A, PM-85 A, PM-86 A',
 pk='대리 PK `DISPLAY_PUBLISH_HIST_ID` `AUTO_INCREMENT` (MY-1 A)',
 delete='물리 삭제. 최소 보존 일시가 지난 행을 일 배치가 지운다 (PM-86 A). 원본 행은 마지막 버전 보존 일시 전에 지우지 않는다',
 part='없음 (행 단위 삭제)', keep='게시 종료 + 6개월 이상 (PM-86 A)',
 cols=[
 ('식별·대상', [
  ('DISPLAY_PUBLISH_HIST_ID', '게시 버전 고유 식별 번호', 'Display Publish History Unique Identifier', ID, 'N', '', 'PK', ''),
  ref('EXHIBITION_ID', '기획전 식별 번호', 'Exhibition Identifier', desc='기획전 버전이면. 원본보다 늦게 지울 수 있게 값 참조이고, 원본 삭제는 보존 일시를 확인한다(앱 검사 + 매일 검증).'),
  ref('DISPLAY_CONTENT_ID', '전시 콘텐츠 식별 번호', 'Display Content Identifier', desc='콘텐츠 버전이면.'),
  ref('NOTICE_ID', '공지 식별 번호', 'Notice Identifier', desc='공지 버전이면.'),
  ('PUBLISH_TARGET_KEY_VAL', '게시 대상 키 (생성)', 'Publish Target Key Value', 'VARCHAR(25)', 'N', '', '생성 컬럼 (STORED)',
   '`CASE WHEN EXHIBITION_ID IS NOT NULL THEN CONCAT(\'E:\', EXHIBITION_ID) WHEN DISPLAY_CONTENT_ID IS NOT NULL THEN CONCAT(\'C:\', DISPLAY_CONTENT_ID) ELSE CONCAT(\'N:\', NOTICE_ID) END`.'),
  qty('PUBLISH_VER_NO', '게시 버전 번호', 'Publish Version Number', '대상마다 1부터. UK (대상 키, 버전).', df='1', ck='CK (1 이상)'),
 ]),
 ('게시 기간', [
  ts('PUBLISH_START_AT', '게시 시작 일시', 'Publish Start At', '이 버전이 고객에게 보이기 시작한 시각(공개 배치 또는 공개 중 재승인 시각).', null='N'),
  ts('PUBLISH_END_AT', '게시 종료 일시', 'Publish End At', '다음 버전 시작·종료·철회 시각. NULL이면 진행 중.', ck='CK (테이블 수준)'),
  ('OPEN_VERSION_KEY_VAL', '진행 중 버전 키 (생성)', 'Open Version Key Value', 'VARCHAR(25)', 'Y', '', 'UK, 생성 컬럼 (STORED)', '`CASE WHEN PUBLISH_END_AT IS NULL THEN PUBLISH_TARGET_KEY_VAL END`. 대상당 진행 중 1개.'),
  ts('RETAIN_UNTIL_AT', '최소 보존 일시', 'Retain Until At', '종료할 때 종료 + 정책값 `DISPLAY_POLICY.PUBLISH_RETENTION_PERIOD`(6개월). 종료 ⇔ 보존 일시 (CK).', ck='CK (테이블 수준)'),
 ]),
 ('내용', [
  ('CONTENT_SNAPSHOT_JSON', '게시 내용 사본', 'Content Snapshot JSON', 'JSON', 'N', '', '',
   '고객에게 보인 이름·혜택 문구·이미지 경로·본문 블록·섹션 구성 요약(섹션 이름·조건 요약, 핀 상품)·협찬 표시(PM-98 A), 기획전이면 승인 때 계산한 혜택 실증 근거(혜택 최대 할인율, 구성 상품 할인율 최대·최소, 상품 수, 최대 할인율 상품 수, PM-95 A) (PM-85 A). 이미지 파일은 보존 일시까지 지우지 않는다(파일 정리 배치가 이 JSON을 읽음).'),
  ('CONTENT_HASH', '내용 해시', 'Content Hash', 'BINARY(32)', 'N', '', '', '사본 JSON 정규화 SHA-256. 같은 내용 재승인은 새 버전을 만들지 않는다.'),
  fk('APPROVER_ADMIN_USER_ID', '승인 관리자 식별 번호', 'Approver Administrator Identifier', 'SYS_ADMIN_USER', desc='이 버전을 승인한 관리자 (PM-78 A). ' + _ADM),
 ]),
 ],
 idx=['UK `UK_PRM_DISPLAY_PUBLISH_HIST_TARGET_VER` (`PUBLISH_TARGET_KEY_VAL`, `PUBLISH_VER_NO`) (원래 이름 `UK_PRM_DISPLAY_PUBLISH_HIST_PUBLISH_TARGET_KEY_VAL_PUBLISH_VER_NO`)',
      'UK `UK_PRM_DISPLAY_PUBLISH_HIST_OPEN_VERSION_KEY_VAL` (`OPEN_VERSION_KEY_VAL`)',
      'IX `IX_PRM_DISPLAY_PUBLISH_HIST_RETAIN_UNTIL_AT` (`RETAIN_UNTIL_AT`) (보관 정리)',
      'IX `IX_PRM_DISPLAY_PUBLISH_HIST_APPROVER_ADMIN_USER_ID` (`APPROVER_ADMIN_USER_ID`, FK)'],
 check=['대상 세 칸(`EXHIBITION_ID`, `DISPLAY_CONTENT_ID`, `NOTICE_ID`) 중 정확히 하나 NOT NULL (선행 6)',
        '`PUBLISH_END_AT IS NULL OR PUBLISH_END_AT >= PUBLISH_START_AT`',
        '`(PUBLISH_END_AT IS NULL) = (RETAIN_UNTIL_AT IS NULL)`이고 `RETAIN_UNTIL_AT IS NULL OR RETAIN_UNTIL_AT >= PUBLISH_END_AT + INTERVAL 6 MONTH` (PM-86 A, 상품 PC-301 A 방식)'])

TABLE_GROUPS = [
 ('전시 카테고리·편입', ['PRM_DISPLAY_CATEGORY', 'PRM_DISPLAY_RULE', 'PRM_DISPLAY_EXCEPTION', 'PRM_DISPLAY_MAPPING', 'PRM_DISPLAY_MAPPING_OUTBOX']),
 ('기획전', ['PRM_EXHIBITION', 'PRM_EXHIBITION_SECTION']),
 ('화면 편성', ['PRM_DISPLAY_PAGE', 'PRM_DISPLAY_SECTION', 'PRM_DISPLAY_SECTION_ITEM']),
 ('콘텐츠·공지', ['PRM_DISPLAY_CONTENT', 'PRM_DISPLAY_CONTENT_PRODUCT', 'PRM_NOTICE']),
 ('노출·검색·기록', ['PRM_DISPLAY_TARGET', 'PRM_SEARCH_DICTIONARY', 'PRM_DISPLAY_PUBLISH_HIST']),
]

def vals(*v): return [(a, b, c, d, i) for i, (a, b, c, d) in enumerate(v, 1)]

def _load(rel, name):
    p = os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', rel)
    spec = importlib.util.spec_from_file_location(name, p)
    m = importlib.util.module_from_spec(spec); spec.loader.exec_module(m); return m

_SORT = vals(
   ('RECOMMEND', '추천순', 'Recommended', '핀 다음 판매량순 (PM-80 A)'),
   ('NEW', '신상품순', 'Newest', '최초 공개 일시 늦은 순 (상품 PC-304 A)'),
   ('BEST', '판매량순', 'Best Selling', '상품 판매 캐시 (PM-82 A)'),
   ('PRICE_ASC', '낮은 가격순', 'Price Low to High', '표시 판매가'),
   ('PRICE_DESC', '높은 가격순', 'Price High to Low', '표시 판매가'),
   ('DISCOUNT_RATE', '할인율순', 'Discount Rate', '비교 기준가 대비 (상품 PC-320 A)'),
   ('REVIEW_COUNT', '리뷰 많은 순', 'Most Reviewed', '상품 리뷰 수 캐시 (리뷰 PM-131 A)'))
_STATUS = vals(
   ('DRAFT', '작성', 'Draft', ''),
   ('IN_REVIEW', '검수 대기', 'In Review', '작성 관리자와 다른 관리자가 승인 (PM-78 A)'),
   ('SCHEDULED', '예약', 'Scheduled', '승인됨, 노출 시작 전'),
   ('PUBLISHED', '공개', 'Published', '공개 배치가 시작 시각에 바꿈'),
   ('ENDED', '종료', 'Ended', '노출 종료 시각 경과 또는 사용 허용 종료 (PM-72 A)'),
   ('WITHDRAWN', '철회', 'Withdrawn', '철회 사유 필수'))
CODES = {
 'DEFAULT_SORT_METHOD_CD': _SORT,
 'STOP_REASON_CD': vals(
   ('MERGED', '다른 메뉴로 통합', 'Merged', '후속 카테고리 지정'),
   ('RESTRUCTURED', '메뉴 개편', 'Restructured', ''),
   ('SEASON_END', '시즌 메뉴 종료', 'Season End', ''),
   ('OTHER', '기타', 'Other', '상세 필수 (앱)')),
 'RULE_CONDITION_TYPE_CD': vals(
   ('CATEGORY', '관리 분류', 'Category', '`CATEGORY_ID`, 하위 포함'),
   ('GENDER', '성별', 'Gender', '`TARGET_GENDER_CD`'),
   ('BRAND', '브랜드', 'Brand', '`BRAND_ID`, 하위 라인 포함'),
   ('SEASON', '시즌', 'Season', '`SEASON_ID`'),
   ('COLOR', '컬러', 'Color', '`COLOR_ID`, 기획전 섹션만 (PM-58 C)')),
 'INCLUSION_TYPE_CD': [],  # 아래에서 프로모션 그룹 값으로 채움
 'TARGET_GENDER_CD': [],   # 아래에서 상품 그룹 값으로 채움
 'MAPPING_SOURCE_CD': vals(
   ('RULE', '규칙', 'Rule', ''),
   ('EXCEPTION', '예외', 'Exception', '강제 포함·수동 구성 (규칙과 겹치면 예외)')),
 'MAPPING_EVENT_SOURCE_CD': vals(
   ('PRODUCT_CHANGED', '상품 변경', 'Product Changed', '스타일 ID 필수 (상품 트랜잭션이 넣음, 상품 넘김)'),
   ('RULE_CHANGED', '규칙·예외 변경', 'Rule Changed', '부모 하나 필수')),
 'OUTBOX_PROCESS_STATUS_CD': [],  # 아래에서 상품 그룹 값으로 채움
 'EXHIBITION_TYPE_CD': vals(
   ('CAMPAIGN', '일반 기획전', 'Campaign', ''),
   ('COLLECTION', '컬렉션', 'Collection', '콜라보·캡슐 (상품 결정 10 B)'),
   ('SALE', '세일', 'Sale', ''),
   ('BRAND_WEEK', '브랜드 위크', 'Brand Week', ''),
   ('NEW_ARRIVAL', '신상품', 'New Arrival', '')),
 'DISPLAY_STATUS_CD': _STATUS,
 'COMPOSITION_METHOD_CD': vals(
   ('MANUAL', '수동', 'Manual', '예외 행 포함만 구성'),
   ('RULE', '조건', 'Rule', '규칙 + 예외 + 핀 (PM-58 C)')),
 'PAGE_TYPE_CD': vals(
   ('HOME', '메인', 'Home', '대상 칸 없음, 사용 중 1개'),
   ('CATEGORY_MAIN', '카테고리 메인', 'Category Main', '전시 카테고리 FK'),
   ('BRAND', '브랜드관', 'Brand Shop', '브랜드 FK (PM-73 A)'),
   ('LANDING', '랜딩', 'Landing', '랜딩 경로 키')),
 'SECTION_TYPE_CD': vals(
   ('BANNER', '배너', 'Banner', 'PC·모바일 이미지 필수'),
   ('PRODUCT_LIST', '상품 목록', 'Product List', '아이템 대상 스타일'),
   ('EXHIBITION_LIST', '기획전 목록', 'Exhibition List', '아이템 대상 기획전'),
   ('CONTENT_LIST', '콘텐츠 목록', 'Content List', '아이템 대상 콘텐츠'),
   ('TEXT', '텍스트', 'Text', '아이템 없음, 텍스트 내용 필수'),
   ('AUTO', '자동 목록', 'Automatic List', '아이템 없음, 정렬 방식·개수 필수')),
 'AUTO_SORT_METHOD_CD': _SORT,
 'CONTENT_TYPE_CD': vals(
   ('SNAP', '스냅', 'Snap', ''),
   ('LOOK', '코디', 'Look', ''),
   ('MAGAZINE', '매거진', 'Magazine', ''),
   ('VIDEO', '영상', 'Video', '')),
 'NOTICE_TYPE_CD': vals(
   ('GENERAL', '일반', 'General', ''),
   ('EVENT_RESULT', '이벤트 결과', 'Event Result', '당첨자 발표 등'),
   ('PII_BREACH', '개인정보 유출', 'Personal Information Breach', '사고 번호 필수, 30일 이상 상단 고정 (SY-44 A)'),
   ('REVIEW_POLICY', '리뷰 운영 정책', 'Review Policy', '전자상거래법 21조의4 사용후기 정보 공개 (리뷰 PM-138 A, PM-142 A). 리뷰 탭 첫 화면 링크가 진행 중 게시 버전을 연다')),
 'AUDIENCE_TYPE_CD': vals(
   ('MEMBER_GRADE', '회원 등급', 'Member Grade', '등급 FK 필수'),
   ('GUEST', '비회원', 'Guest', '로그인하지 않은 고객'),
   ('MEMBER', '회원 전체', 'All Members', ''),
   ('NEW_MEMBER', '신규 회원', 'New Member', '가입 뒤 정책값 일수 안'),
   ('EMPLOYEE', '임직원', 'Employee', '회원 임직원 자격')),
 'DICTIONARY_TYPE_CD': vals(
   ('SYNONYM', '동의어', 'Synonym', '대상 단어 목록 필수'),
   ('RECOMMEND', '추천 검색어', 'Recommended Keyword', '정렬 순서대로'),
   ('BLOCKED', '금칙어', 'Blocked Keyword', '검색어 로그·추천에서 숨김')),
}
_PRM = _load('prm/data.py', 'prm_data_for_dsp')
_PRD = _load('prd/data.py', 'prd_data_for_dsp')
CODES['INCLUSION_TYPE_CD'] = list(_PRM.CODES['INCLUSION_TYPE_CD'])
CODES['TARGET_GENDER_CD'] = list(_PRD.CODES['TARGET_GENDER_CD'])
CODES['OUTBOX_PROCESS_STATUS_CD'] = list(_PRD.CODES['OUTBOX_PROCESS_STATUS_CD'])
CODE_PHASE = {}
# 전시 블록 번호를 다 매긴 뒤 더한 값: 기존 번호를 지키려고 리뷰 블록 첫 번호에서 받는다 (리뷰 PM-142 A, dsp/cmm.py의 LATE_FIRST_C)
LATE_VALS = [('NOTICE_TYPE_CD', 'REVIEW_POLICY')]

# 전시 정책값 (공통코드 정책 그룹 `DISPLAY_POLICY`, CM-15 A·CM-17 A 형식). (코드, 한글, 영문, 값, 단위, 근거, 설명)
POLICY = [
 ('PUBLISH_RETENTION_PERIOD', '게시 버전 최소 보존 기간', 'Publish Version Retention Period', '6', 'MONTH', 'PM-86 A', '게시 종료 + 이 기간. 전자상거래법 시행령 6조 1항 1호의 6개월보다 짧게 둘 수 없다(최소값 6)'),
 ('USAGE_EXPIRY_NOTICE_DAYS', '사용 허용 종료 사전 알림 일수', 'Usage Expiry Notice Days', '30', 'DAY', 'PM-72 A, PC-405 A', '사진 사용 권리가 끝나기 이 일수 전에 담당 관리자에게 알림. 매거진·룩북과 외부 게시 건이 함께 쓴다. 이미 알린 것은 값을 바꿔도 다시 알리지 않는다'),
 ('PREVIEW_LINK_VALID_PERIOD', '미리보기 링크 유효 기간', 'Preview Link Valid Period', '48', 'HOUR', 'PM-79 A', '서명 토큰 미리보기 링크 유효 시간. 질문 예시의 값 [예]'),
 ('NEW_MEMBER_DAYS', '신규 회원 노출 기준 일수', 'New Member Audience Days', '30', 'DAY', 'PM-77 A, 사용자 승인 2026-12-25 12:08', '노출 대상 신규 회원 = 가입 뒤 이 일수 안. 값을 바꾸면 이미 가입한 회원에게도 새 기준으로 보인다'),
 ('MAPPING_OUTBOX_RETENTION', '편입 아웃박스 보관 기간', 'Mapping Outbox Retention', '', 'DAY', 'PM-94 A', '처리 완료 뒤 이 기간이 지나면 삭제. [미정]'),
]

CONFIRMED_GROUPS = set()
CONFIRMED_TABLES = set()

CONFIRM = [
 ('테이블 이름', 'DB에 만든 14개의 이름은 사용자 승인으로 정해졌다. 만들지 않은 편입 결과 `PRM_DISPLAY_MAPPING`과 편입 아웃박스 `PRM_DISPLAY_MAPPING_OUTBOX`만 후보다.', '테이블 2개'),
 ('정책값', '편입 아웃박스 보관 기간 `MAPPING_OUTBOX_RETENTION`만 [미정]이다. 그 테이블을 만들 때 정한다 (CM-26 A).', '`DISPLAY_POLICY`'),
 ('다른 도메인 반영 [닫힘]', '2026-12-20 닫음: 넘긴 일이 모두 반영됐다: 주문 OC-351~OC-352·OC-357, 회원 C-279, 재고 IC-524, 상품 PC-329~PC-330, 시스템 SY-56~SY-58·SY-61, 배치 BT-46, 알림 NT-44, 고객센터 CL-94, 리뷰 PM-138.', '정책명세 넘김 사항'),
 ('판매량순 기준 표시', '편성 자동 목록의 판매량순은 집계 기간 일수를 섹션 행에 둔다(PM-97 A). 카테고리 메뉴·기획전 섹션 기본 정렬과 고객이 고르는 판매량순의 기준 기간 표시는 정하지 않았다.', '`DEFAULT_SORT_METHOD_CD`'),
 ('검색엔진', '검색 사전을 내보낼 검색엔진은 정하지 않았다. 사전 테이블은 엔진과 상관없이 둔다 (PM-83 A).', '`PRM_SEARCH_DICTIONARY`'),
 ('3차 DDL [닫힘]', '2026-12-26 닫음: 14개가 `db/migration`에 있다(V102~V103, V281~V282, V290~V291, V303~V304). 편입 결과와 아웃박스는 만들지 않았다.', '구현 3차'),
]

PHASE = {t['t']: '3차' for t in T}  # 차수 계획표 util/phase_plan.py와 같음 (차수-1 B)
PHASE_COL = {}
# 먼저 여는 테이블 5개의 확정 설계는 phase3.py가 위 정의를 고쳐 만든다 (2026-12-25)
exec(compile(open(os.path.join(os.path.dirname(os.path.abspath(__file__)), 'phase3.py'), encoding='utf-8').read(), 'phase3.py', 'exec'))
