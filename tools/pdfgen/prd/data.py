# 상품 도메인 테이블·컬럼 정의 (제안, 확정 전)
# 근거: 상품 도메인 결정 1~53 (docs/pdf/결정/상품결정/). 테이블 이름은 모두 후보다.
# 2026-12-03 DB 전환(MySQL 8.4 LTS) 상품 적용 PC-110~PC-116: 한글 컬럼 29개 ÷ 3, 관리 분류·가격 이력 함수 UK, 표시 내용 이력·판매 집계 파티션 없앰(FK 유지), 아웃박스 복합 PK·Event Scheduler.
# 컬럼: (물리명, 한글 논리명, 영문 논리명, 타입, NULL(N=NOT NULL, Y=허용), 기본값, 제약, 설명)
# 테이블의 cols는 [(컬럼 그룹 이름, [컬럼...]), ...] 순서 그대로가 규칙 8 순서다.
ID = 'BIGINT'
YN = 'CHAR(1)'
TS = 'DATETIME(6)'
AMT = 'DECIMAL(15,0)'

def yn(p, ko, en, d, desc):
    return (p, ko, en, YN, 'N', f"'{d}'", 'CK (Y/N)', desc)

def fk(p, ko, en, target, null='N', extra='', desc=''):
    return (p, ko, en, ID, null, '', f'FK → `{target}`' + (', ' + extra if extra else ''), desc)

def use_yn(ko):
    return yn('USE_YN', f'{ko} 사용 여부', 'In-Use Flag', 'Y', 'N이면 새로 고를 수 없다. 삭제와 별개 (선행 결정 4).')

def sort_sn(ko, en):
    return ('SORT_SN', f'{ko} 표시 정렬 순서', f'{en} Display Sort Order', 'INT', 'N', '1', 'CK (>= 1)', '')

ADM = '`SYS_ADMIN_USER`'  # PK `ADMIN_USER_ID` (관리자 AD-1 A). 이름 후보 표시는 관리자 CONFIRM에만 (PC-324 A, 2026-12-07)

T = []

def table(**kw):
    kw.setdefault('idx', []); kw.setdefault('check', []); kw.setdefault('pii', False)
    T.append(kw)

# =========================================================== 1. 기준 정보
table(t='PRD_BRAND', ko='상품 브랜드 마스터', en='Product Brand Master',
 desc='브랜드·라인 마스터. 행은 관리자 화면(`PRD_MASTER` `WRITE`)에서 사용 시작 전(사용 중지 + 사유 `PREPARING`)으로 만든다. 라인은 상위 브랜드가 담당 범위 안일 때, 새 상위 브랜드는 브랜드 전체 범위를 가진 관리자만 만든다 (PC-353 A). 한 행은 브랜드(`BRAND`)나 그 아래 상품 라인(`LINE`) 하나이고, 라인은 상위 브랜드를 가리킨다(2단 고정, PC-222 A). 품번의 브랜드 약어, 고시 기본값(품질보증기준·A/S), 고객 A/S 안내, 브랜드관 화면용 기본 정보를 담는다. '
      '브랜드관 화면 편성·기획전 배색·옛 주소 안내는 전시 도메인이 맡는다 (상품 결정 20 C). 상위 브랜드를 가리켜도 고시 기본값·A/S 안내는 물려받지 않는다.',
 basis='20 C, 2 C, 법률 검토 L16 B, 컬럼 검토 PC-98 A, PC-222~PC-233', pk='대리 PK `AUTO_INCREMENT`', cache='-',
 delete='논리 삭제 (마스터). 스타일·하위 라인·후속 브랜드 FK가 참조하면 물리 삭제 불가, 사용 중지(사유)로 한다. 지우기 전에 브랜드 약어와 브랜드관 경로 키를 `SYS_RESERVED_KEY`로 옮긴다 (선행 4, PC-223 A)', part='없음', keep='-', ldel=True,
 cols=[
 ('식별', [
  ('BRAND_ID','상품 브랜드 고유 식별 번호','Product Brand Unique Identifier',ID,'N','','PK',''),
  ('BRAND_CD','품번용 브랜드 약어 코드','Brand Abbreviation Code for Style Number','VARCHAR(5)','N','','UK, CK (영문 대문자·숫자)','품번 맨 앞에 붙는 약어. 예: `MW`, 라인 `MWS`. 라인도 자기 약어를 가지고 라인 스타일의 품번은 라인 약어로 시작한다 (PC-222 A). 한 번 쓴 값은 바꾸거나 재사용하지 않는다 (선행 결정 4, 상품 결정 2 C).'),
  ('BRAND_KIND_CD','브랜드 마스터 행 구분 코드','Brand Master Row Kind Code','VARCHAR(20)','N','','CK (값 목록)','`BRAND` 브랜드, `LINE` 상위 브랜드 아래 상품 라인. 라인이면 상위 브랜드 필수, 브랜드면 NULL (CHECK, PC-222 A).'),
  ('PARENT_BRAND_ID','라인의 상위 브랜드 식별 번호','Parent Brand Identifier of Line',ID,'Y','','복합 FK → `PRD_BRAND` (`BRAND_ID`, `BRAND_KIND_CD`)',
   '라인 행만 값. (`PARENT_BRAND_ID`, `PARENT_BRAND_KIND_CD`) → UK (`BRAND_ID`, `BRAND_KIND_CD`) 복합 FK라 상위가 브랜드 행일 때만 넣을 수 있다. 라인 아래 라인은 만들 수 없다 (PC-222 A, 관리 분류 PC-209 A와 같은 방식). 참조 동작은 기본(RESTRICT)이다.'),
  ('PARENT_BRAND_KIND_CD','상위 브랜드 행 구분 코드 (생성 컬럼)','Parent Brand Kind Code (Generated)','VARCHAR(20)','Y','','생성 컬럼 (STORED), 복합 FK 일부',
   "`CASE WHEN PARENT_BRAND_ID IS NOT NULL THEN 'BRAND' END`. 복합 FK가 쓰므로 `STORED` (MY-10 A). 브랜드 행은 NULL이라 FK 검사를 하지 않는다 (PC-222 A). 값 목록은 `BRAND_KIND_CD`와 같다(값 목록 CK를 함께 고친다)."),
  ('BRAND_NM','브랜드 한글 이름','Brand Korean Name','VARCHAR(34)','N','','','정식 표시명. 주문 상품의 브랜드명 사본은 이 값이다(라인 스타일이면 라인 이름, 주문 넘김).'),
  ('BRAND_ENGLISH_NM','브랜드 영문 이름','Brand English Name','VARCHAR(200)','N','','',''),
  ('BRAND_SHORT_NM','브랜드 짧은 표시명','Brand Short Display Name','VARCHAR(34)','Y','','','상품 카드 같은 좁은 칸에 쓴다. NULL이면 `BRAND_NM`. 주문 사본은 `BRAND_NM` 그대로다 (PC-224 A). 예: "MW 스튜디오".'),
 ]),
 ('사용 상태·담당', [
  yn('USE_YN', '브랜드 사용 여부', 'In-Use Flag', 'Y', 'N이면 새 스타일 등록(품번 발급)과 라인의 새 상위 지정에서 뺀다. 기존 스타일 판매·주문·배송·A/S는 그대로이고, 브랜드관 노출은 전시 도메인이 정한다. 신규 품번 발급 여부 컬럼은 따로 두지 않는다. '
     '사용 중인 라인이 하나라도 있으면 상위 브랜드를 N으로 바꿀 수 없다(하위부터 중지, 애플리케이션 + 매일 검증 배치). 발번 트랜잭션은 시즌 행 `FOR UPDATE`(M-9 B) 뒤 브랜드 행을 `FOR SHARE`로 읽어 Y를 확인하고, 중지 트랜잭션은 브랜드 행을 `FOR UPDATE`로 잠근다 (PC-225 A). 삭제와 별개 (선행 결정 4).'),
  ('USE_STATUS_CHANGED_AT','브랜드 사용 상태 변경 일시','Brand Use Status Changed At',TS,'N','','','등록 때와 `USE_YN`이 실제로 바뀔 때만 기록한다. 로고·문구만 고쳐 `UPDATED_AT`이 바뀌어도 그대로다. 지난 중지·재개는 데이터 변경 감사 로그에서 찾는다 (PC-226 A).'),
  ('BRAND_STOP_REASON_CD','브랜드 사용 중지 사유 코드','Brand Stop Reason Code','VARCHAR(30)','Y','','CK (값 목록)','`USE_YN = N`일 때만 값, Y이면 NULL (CHECK). 다시 쓰면 비운다. 미리 등록하고 아직 열지 않은 라인은 `PREPARING`이고, 시작할 때 관리자가 Y로 바꾼다. 발급 시작·마감 일시 컬럼은 두지 않는다 (PC-226 A, PC-227 A).'),
  ('BRAND_STOP_REASON_CN','브랜드 사용 중지 상세 사유','Brand Stop Reason Content','VARCHAR(334)','Y','','','사유가 `OTHER`면 필수 (CHECK). 다시 쓰면 비운다 (PC-226 A). 예: 26FW로 신규 운영 종료, 기존 상품 문의는 통합 고객센터에서 접수.'),
  ('SUCCESSOR_BRAND_ID','후속 브랜드 식별 번호','Successor Brand Identifier',ID,'Y','','FK → `PRD_BRAND`','사유가 `REBRANDING`·`OPERATION_ENDED`일 때만 값 (CHECK). 자기 자신이 아닐 것은 애플리케이션 검사 + 매일 검증 배치 (`AUTO_INCREMENT` 컬럼은 CHECK에 쓸 수 없음, PC-118 A와 같은 이유). '
   '기존 스타일의 브랜드 FK와 품번은 바꾸지 않고, 옛 브랜드관에서 새 브랜드를 안내하는 일은 전시가 맡는다 (PC-228 A).'),
  ('RESPONSIBLE_ADMIN_USER_ID','브랜드 운영 담당 관리자 식별 번호','Brand Responsible Administrator Identifier',ID,'Y','',f'FK → {ADM}','로고·고시 기본값·안내 문구 수정을 책임진다. NULL이면 공용 관리. 관리 분류와 같은 이름 (PC-229 A, PC-217 A). 변경 기록은 감사 로그.'),
 ]),
 ('상품정보제공고시 기본값', [
  ('QUALITY_ASSURANCE_STANDARD_CN','품질보증기준 문구','Quality Assurance Standard Content','VARCHAR(667)','Y','','','고시 (1)~(4) “품질보증기준”, 고시 Ⅱ-5 (보상 규정 명시). 브랜드 상품 모두에 적용하고, 스타일 고시 JSON에 값이 있으면 그 값을 우선 (법률 검토 L16 B). 바꾸면 고시 개정 번호를 올린다 (PC-230 A).'),
  ('AFTER_SERVICE_MANAGER_NM','A/S 책임자 (부서) 이름','After-Service Manager Name','VARCHAR(34)','Y','','','고시 “A/S 책임자와 전화번호”. 개인 이름이 아닌 부서·창구 이름을 권장 (L16 B).'),
  ('AFTER_SERVICE_PHONE_NO','A/S 전화번호','After-Service Phone Number','VARCHAR(20)','Y','','','회사 대표·고객센터 번호 (개인정보 아님, 평문).'),
  ('NOTICE_DEFAULT_VERSION_NO','브랜드 고시 기본값 개정 번호','Brand Notice Default Version Number','INT','N','1','CK (1 이상)','위 3개 중 하나라도 바뀌는 UPDATE에서 같은 문장으로 +1 (조건부 갱신, 애플리케이션). 로고·정렬·안내 문구만 바꾸면 그대로다. '
   '표시 내용 이력의 원천 버전 목록(`PRD_DISPLAY_CONTENT_HIST.SOURCE_VERSION_REFS_JSON`)은 브랜드를 이 번호로 남긴다 (PC-230 A). 예: A/S 번호를 `1588-0000`에서 `1660-0000`으로 바꾸면 3 → 4.'),
  ('NOTICE_DEFAULT_CHANGED_AT','브랜드 고시 기본값 적용 일시','Brand Notice Default Changed At',TS,'Y','','','위 3개가 처음 채워지거나 바뀐 시각. 3개가 모두 NULL이면 NULL (CHECK, PC-230 A). 각 상품에 실제로 게시된 시각은 표시 내용 이력에서 본다.'),
 ]),
 ('A/S·품질보증 안내', [
  ('AFTER_SERVICE_EMAIL_VAL','A/S 접수 공용 이메일','After-Service Acceptance Email Value','VARCHAR(254)','Y','','CK (`@` 포함)','회사 공용 메일이라 평문 (개인정보 아님). 분류어 `_ADDR`는 주소라서 `_VAL`을 쓴다 (PC-231 A). 예: `as@monowave.example`.'),
  ('AFTER_SERVICE_HOURS_CN','A/S 접수 운영시간 안내','After-Service Hours Content','VARCHAR(167)','Y','','','예: 평일 10:00~17:00, 점심시간 12:00~13:00 제외 (PC-231 A).'),
  ('AFTER_SERVICE_REQUEST_URL','온라인 A/S 접수 화면 경로','Online After-Service Request Path','VARCHAR(500)','Y','','','예: `/cs/repair?brand=mw`. 접수 건 처리는 고객센터 도메인 (PC-231 A).'),
  ('AFTER_SERVICE_ACCEPTANCE_GUIDE_CN','A/S 접수 안내 문구','After-Service Acceptance Guide Content','VARCHAR(334)','Y','','','예: 주문번호와 수선 부위 사진을 함께 보내 주세요 (PC-231 A).'),
  ('QUALITY_ASSURANCE_POLICY_URL','품질보증 상세 안내 경로','Quality Assurance Policy Detail Path','VARCHAR(500)','Y','','','고시에는 품질보증기준 문구를 보이고, 고객은 이 화면에서 접수 절차를 본다. '
   '이 그룹 5개는 고시 항목이 아니라 고시 개정 번호를 올리지 않고 표시 내용 이력 대상도 아니다 (PC-231 A).'),
 ]),
 ('브랜드관 기본 정보', [
  ('BRAND_SLUG_VAL','브랜드관 공개 경로 키','Brand Hall Public URL Slug Value','VARCHAR(100)','Y','','UK, CK (영문 소문자·숫자·하이픈)','예: `/brands/monowave`의 `monowave`. 브랜드관이 없는 행은 NULL. 한 번 공개한 값은 바꾸거나 재사용하지 않는다(새 경로가 필요하면 후속 브랜드 행). 이름을 바꿔도 링크는 그대로다 (PC-223 A).'),
  ('BRAND_TAGLINE_CN','브랜드 한 줄 소개','Brand Tagline Content','VARCHAR(167)','Y','','','브랜드관 상단 한 줄. 긴 소개는 `BRAND_INTRODUCTION_CN` (PC-224 A). 예: 매일 입는 단정한 옷.'),
  ('BRAND_INTRODUCTION_CN','브랜드 소개 문구','Brand Introduction Content','VARCHAR(667)','Y','','',''),
  ('BRAND_LOGO_URL','브랜드 로고 이미지 경로','Brand Logo Image Path','VARCHAR(500)','Y','','','저장소 상대 경로 (선행 결정 6: 전용 테이블 대신 경로 컬럼).'),
  ('BRAND_DARK_BG_LOGO_URL','어두운 배경용 브랜드 로고 경로','Brand Logo Path for Dark Background','VARCHAR(500)','Y','','','NULL이면 기본 로고 (PC-232 A).'),
  ('BRAND_SQUARE_LOGO_URL','정방형 브랜드 로고 경로','Brand Square Logo Path','VARCHAR(500)','Y','','','앱 브랜드 카드 등 정사각형 칸. NULL이면 기본 로고 (PC-232 A).'),
  ('BRAND_PRIMARY_COLOR_HEX_VAL','브랜드 대표 색상 HEX 값','Brand Primary Color Hex Value','VARCHAR(7)','Y','','CK (`#` + 16진수 6자리)','브랜드관 기본 강조색. 기획전 배색은 전시 (PC-232 A). 예: `#1F3A5F`.'),
  ('BRAND_LAUNCH_DT','브랜드·라인 최초 공개 일자','Brand or Line Launch Date','DATE','Y','','','확인할 수 없으면 NULL (PC-224 A). 창설 국가·공식 외부 사이트 컬럼은 두지 않는다 (PC-233 A).'),
  ('DEFAULT_STYLE_MOOD_CD','브랜드 기본 스타일 무드 코드','Brand Default Style Mood Code','VARCHAR(30)','Y','','CK (값 목록)','스타일 주 무드(`PRD_STYLE_CONTENT.STYLE_MOOD_CD`)가 비어 있는 스타일의 추천·필터에 쓰는 기본값 (PC-98 A). 2026-11-25 사용자 선택 C의 브랜드 쪽이고, 그때 후보 이름은 `BRAND_STYLE_CD`였다 [제안: 이름].'),
  sort_sn('브랜드', 'Brand'),
 ]),
 ],
 check=['`BRAND_KIND_CD = LINE`이면 `PARENT_BRAND_ID` NOT NULL, `BRAND`이면 NULL (PC-222 A)',
        '`USE_YN = N`이면 `BRAND_STOP_REASON_CD` NOT NULL, `USE_YN = Y`이면 `BRAND_STOP_REASON_CD`, `BRAND_STOP_REASON_CN`, `SUCCESSOR_BRAND_ID` NULL (PC-226 A)',
        '`BRAND_STOP_REASON_CD = OTHER`이면 `BRAND_STOP_REASON_CN` NOT NULL (사유가 NULL이면 통과)',
        '`SUCCESSOR_BRAND_ID`가 NOT NULL이면 `BRAND_STOP_REASON_CD IN (REBRANDING, OPERATION_ENDED)` (PC-228 A)',
        '`NOTICE_DEFAULT_VERSION_NO >= 1`',
        '`QUALITY_ASSURANCE_STANDARD_CN`, `AFTER_SERVICE_MANAGER_NM`, `AFTER_SERVICE_PHONE_NO`가 모두 NULL이면 `NOTICE_DEFAULT_CHANGED_AT` NULL, 하나라도 값이 있으면 NOT NULL (PC-230 A)',
        "`BRAND_SLUG_VAL REGEXP '^[a-z0-9]+(-[a-z0-9]+)*$'` (NULL이면 통과, PC-223 A)",
        "`AFTER_SERVICE_EMAIL_VAL LIKE '%_@_%'` (NULL이면 통과, PC-231 A)",
        "`BRAND_PRIMARY_COLOR_HEX_VAL REGEXP '^#[0-9A-Fa-f]{6}$'` (NULL이면 통과, PC-232 A)"],
 idx=['UK `UK_PRD_BRAND_BRAND_ID_BRAND_KIND_CD` (`BRAND_ID`, `BRAND_KIND_CD`): 라인의 상위 브랜드 복합 FK가 가리킨다 (PC-222 A)',
      'FK `FK_PRD_BRAND_PARENT_BRAND_ID` (`PARENT_BRAND_ID`, `PARENT_BRAND_KIND_CD`) → `PRD_BRAND` (`BRAND_ID`, `BRAND_KIND_CD`), IX `IX_PRD_BRAND_PARENT_BRAND_ID_PARENT_BRAND_KIND_CD` (FK, 하위 라인 조회)',
      'IX `IX_PRD_BRAND_SUCCESSOR_BRAND_ID` (`SUCCESSOR_BRAND_ID`, FK)',
      'IX `IX_PRD_BRAND_RESPONSIBLE_ADMIN_USER_ID` (`RESPONSIBLE_ADMIN_USER_ID`, FK)'])

table(t='PRD_SEASON', ko='상품 시즌 마스터', en='Product Season Master',
 desc='26SS 같은 시즌 마스터. 행은 관리자 화면(`PRD_MASTER` `WRITE`, 담당 범위 없음)에서 만든다 (PC-353 A). 품번의 시즌 약어, 시즌 기간, 신규 품번 발급 마감, 운영 단계, 출시·시즌오프·잔여재고 검토 일정, 운영 계획 확정, 시즌 전체 목표를 담는다. 컬렉션은 전시 기획전으로 처리한다 (상품 결정 10 B). 품번을 발번할 때 이 행을 `SELECT ... FOR UPDATE`로 잠그고, 잠근 뒤 사용 여부와 발급 마감을 다시 확인한다 (컬럼 검토 M-9 B, PC-238 A, PC-239 A). '
      '일정 컬럼은 관리·안내용이고 판매 상태나 가격을 바꾸지 않는다. 실제 출시는 스타일·컬러·SKU, 실제 할인은 가격 이력이 집행한다 (상품 결정 8 B, 32 B). 매입 예산·리오더 마감·디자인 확정·초도 입고 목표는 생산·소싱 도메인으로 넘겼다 (PC-247 A).',
 basis='10 B, 2 C, 43 B(M-9로 변경), PC-235~PC-249', pk='대리 PK `AUTO_INCREMENT`', cache='-',
 delete='논리 삭제 (마스터). 스타일이 참조하면 삭제 불가. 물리 삭제 전에 시즌 약어를 `SYS_RESERVED_KEY`로 옮긴다 (선행 4, PC-237 A)', part='없음', keep='-', ldel=True,
 cols=[
 ('식별', [
  ('SEASON_ID','상품 시즌 고유 식별 번호','Product Season Unique Identifier',ID,'N','','PK',''),
  ('SEASON_CD','품번용 시즌 약어 코드','Season Abbreviation Code for Style Number','VARCHAR(6)','N','','UK, CK (연도 끝 2자리 + 구분)','예: `26SS`, `26FW`. 품번에 들어가는 값이라 재사용 금지. 연도 끝 2자리와 구분 코드를 이은 값이어야 한다 (CHECK, PC-237 A). 예: 연도 2026·구분 `FW`면 `26FW`만 넣을 수 있다.'),
  ('SEASON_NM','시즌 한글 이름','Season Korean Name','VARCHAR(34)','N','','','예: 2026 봄여름.'),
  ('SEASON_ENGLISH_NM','시즌 영문 표시명 (예외)','Season English Display Name','VARCHAR(100)','Y','','','규칙과 다른 영문 표기만 넣는다. NULL이면 화면이 구분 코드 영문명 + 연도로 만든다(예: `Fall/Winter 2026`). 예: `SS26 Main Collection` (PC-235 A).'),
  ('SEASON_YEAR_VAL','시즌 연도','Season Year Value','INT','N','','CK (2020~2099)','회사 런칭 2020년. 실적 비교 기준은 연도 − 1·같은 구분 시즌으로 찾고(20SS·20FW는 비교 없음), 비교 기준 시즌 컬럼은 두지 않는다 (PC-248 A).'),
  ('SEASON_TYPE_CD','시즌 구분 코드','Season Type Code','VARCHAR(10)','N','','CK (값 목록)',''),
 ]),
 ('사용 상태·운영 단계', [
  yn('USE_YN', '시즌 사용 여부', 'In-Use Flag', 'Y', 'N이면 새 스타일 등록(품번 발급)과 새 스타일의 시즌 선택에서 뺀다. 이미 등록된 스타일의 수정·판매·주문·출고는 그대로다. 발급 허용 여부 컬럼은 따로 두지 않는다. '
     '발번 트랜잭션은 시즌 행을 `FOR UPDATE`로 잠근 뒤(M-9 B) 이 값을 다시 확인한다. 브랜드 PC-225 A, 관리 분류 PC-212 C와 같은 뜻 (PC-238 A). 운영 마감·기획 취소이면 N (CHECK, PC-240 A). 삭제와 별개 (선행 결정 4).'),
  ('STYLE_NO_ISSUE_UNTIL_DT','신규 품번 발급 마감 일자','New Style Number Issue Until Date','DATE','Y','','','이 날까지(포함) 이 시즌 품번을 발급한다. NULL이면 기한 없음. 발번 트랜잭션이 시즌 행을 잠근 뒤 그 시점의 `CURRENT_DATE`(KST)로 확인하므로 자정을 넘겨 잠금을 얻은 발번은 거부된다. '
   '마감이 지나도 `USE_YN`은 바꾸지 않는다(배치 없음). 늦게 추가할 스타일이 있으면 관리자가 날짜를 늦춘다. 시즌 종료 일자 이하 (CHECK). 예: 26FW는 2026-10-31 (PC-239 A).'),
  ('SEASON_STATUS_CD','시즌 운영 상태 코드','Season Operation Status Code','VARCHAR(20)','N',"'PLANNING'",'CK (값 목록)','관리자가 전이한다(날짜로 자동 전이하지 않음). 기획 중 → 운영 중 → 마감 검토 중 → 운영 마감, 또는 기획 중 → 기획 취소로 앞으로만 간다(애플리케이션 검사). '
   '전이마다 `SYS_STATUS_HIST`에 1행을 남긴다(선행 6, 스타일 PC-27 A와 같음). 기획 취소는 이 시즌을 가리키는 스타일이 없거나 모두 출시 전 취소일 때만 (애플리케이션). 날짜와 상태가 어긋나면 관리 화면에서 경고한다 (PC-240 A).'),
  ('SEASON_STATUS_CHANGED_AT','시즌 운영 상태 변경 일시','Season Operation Status Changed At',TS,'N','','','등록 때와 상태가 실제로 바뀔 때만 기록한다 (PC-240 A).'),
  ('SEASON_END_REASON_CD','시즌 마감·취소 사유 코드','Season Close or Cancel Reason Code','VARCHAR(30)','Y','','CK (값 목록)','운영 마감·기획 취소일 때만 값, 그 밖이면 NULL. 취소는 `PLAN_CANCELLED`·`OTHER`, 마감은 `PLANNED_CLOSE`·`EARLY_CLOSE`·`OTHER` (CHECK, PC-241 A).'),
  ('SEASON_END_REASON_CN','시즌 마감·취소 상세 사유','Season Close or Cancel Reason Content','VARCHAR(334)','Y','','','사유가 `EARLY_CLOSE`·`OTHER`이면 필수 (CHECK). 마감·취소가 아니면 NULL. 예: 원단 입고 지연으로 코트 3종 미출시 (PC-241 A).'),
  ('RESPONSIBLE_ADMIN_USER_ID','시즌 운영 담당 관리자 식별 번호','Season Responsible Administrator Identifier',ID,'Y','',f'FK → {ADM}','시즌 일정·출시 지연·마감 검토 알림을 받는다. NULL이면 공용 운영. 관리 분류·브랜드와 같은 이름 (PC-236 A, PC-217 A, PC-229 A). 변경 기록은 감사 로그.'),
 ]),
 ('기간·일정', [
  ('SEASON_START_DT','시즌 시작 일자','Season Start Date','DATE','N','','',''),
  ('SEASON_END_DT','시즌 종료 일자','Season End Date','DATE','N','','',''),
  ('FIRST_RELEASE_TARGET_DT','시즌 첫 상품 출시 목표 일자','Season First Release Target Date','DATE','Y','','','실적은 이 시즌 스타일의 최초 판매 개시 일시(`PRD_STYLE.FIRST_SALE_STARTED_AT`) 중 가장 이른 값(출시 전 취소 제외)과 비교한다. 예: 26FW 09-01 (PC-243 A).'),
  ('LAST_RELEASE_TARGET_DT','시즌 마지막 신규 상품 출시 목표 일자','Season Last New Release Target Date','DATE','Y','','','이 날까지 판매를 시작하지 못한 스타일은 이번 시즌 출시와 다음 시즌 새 스타일(상품 결정 23 C)을 검토한다. 첫 출시 목표 이후, 시즌 종료 일자 이하 (CHECK). 예: 26FW 11-15 (PC-243 A).'),
  ('SEASON_OFF_START_DT','시즌오프 시작 예정 일자','Season-Off Start Planned Date','DATE','Y','','','안내용 일정. 실제 가격 인하는 가격 이력의 예약 행으로 처리한다 (상품 결정 8 B, 32 B). 시즌 시작 일자 이후 (CHECK, PC-237 A).'),
  ('SEASON_OFF_END_DT','시즌오프 종료 예정 일자','Season-Off End Planned Date','DATE','Y','','','안내용 일정. 시즌 종료 일자를 넘어도 된다. 값이 있으면 시작 예정 일자도 있어야 하고 시작 이후 (CHECK). 실제 할인 종료는 가격 이력의 판매가 행 종료 일시. 예: 26FW 2027-01-01~02-15 (PC-244 A).'),
  ('POST_SEASON_STOCK_REVIEW_DT','시즌 잔여재고 검토 예정 일자','Post-Season Remaining Stock Review Date','DATE','Y','','','시즌 종료 일자 이후 (CHECK). 검토 완료는 운영 마감 전이(상태 변경 일시, `SYS_STATUS_HIST`)로 본다. 남은 수량은 재고 도메인에서 조회한다. 예: 26FW 2027-03-05 (PC-245 A).'),
 ]),
 ('운영 계획 확정', [
  ('SEASON_PLAN_DUE_DT','시즌 운영 계획 확정 목표 일자','Season Plan Confirmation Due Date','DATE','Y','','','운영 계획 = 출시 목표일, 시즌오프 일정, 잔여재고 검토일, 발급 마감, 출시 계획 메모 (PC-242 A). 예: 26FW 2026-04-30.'),
  ('SEASON_PLAN_CONFIRMED_AT','시즌 운영 계획 확정 일시','Season Plan Confirmed At',TS,'Y','','','확정 관리자와 함께 NULL이거나 함께 값 (CHECK). 운영 중·마감 검토 중·운영 마감이면 필수 (CHECK, 확정 없이 운영 중으로 못 감). 확정 뒤 계획 항목을 바꾸면 다시 확정해 덮어쓰고, 옛 값은 데이터 변경 감사 로그에 남는다. 계획 개정 번호는 두지 않는다 (PC-242 A).'),
  ('SEASON_PLAN_CONFIRMED_BY_ADMIN_USER_ID','시즌 운영 계획 확정 관리자 식별 번호','Season Plan Confirmed By Administrator Identifier',ID,'Y','',f'FK → {ADM}','(PC-242 A)'),
  ('RELEASE_PLAN_CN','시즌 출시 계획 메모','Season Release Plan Content','VARCHAR(667)','Y','','','출시 목표일 외의 자세한 계획. 생산 계획과 겹치는 정보는 생산 도메인 차례에 나눈다 [확인 필요] (PC-247 A).'),
 ]),
 ('시즌 목표', [
  ('TARGET_NET_SALES_AMT','시즌 순매출 목표 금액','Season Target Net Sales Amount',AMT,'Y','','CK (0 이상)','시즌 전체 1개 값. 순매출은 취소·반품을 반영한 매출 (정책명세). 브랜드·라인별 목표가 필요해지면 시즌 ID를 가리키는 하위 테이블을 그때 만든다. 예: 26FW 2,300억 원 (PC-246 A).'),
  ('TARGET_SELL_THROUGH_RT','시즌 재고 판매율 목표 (%)','Season Target Sell-Through Rate','DECIMAL(5,2)','Y','','CK (0~100)','판매율 = 판매 수량 ÷ 입고 수량 × 100 (정책명세). 목표와 실적은 같은 산식. 예: 75.00 (PC-246 A).'),
  ('TARGET_GROSS_MARGIN_RT','시즌 매출총이익률 목표 (%)','Season Target Gross Margin Rate','DECIMAL(5,2)','Y','','CK (0~100)','실적은 원가(생산·소싱, 상품 결정 17 C)가 설계된 뒤 계산한다. 예: 58.00 (PC-246 A).'),
 ]),
 ],
 check=['`SEASON_START_DT <= SEASON_END_DT`',
        "`SEASON_CD = CONCAT(LPAD(SEASON_YEAR_VAL % 100, 2, '0'), SEASON_TYPE_CD)` (PC-237 A)",
        '`SEASON_OFF_START_DT >= SEASON_START_DT` (시작 예정이 NULL이면 통과, PC-237 A)',
        '`SEASON_OFF_END_DT`가 NOT NULL이면 `SEASON_OFF_START_DT IS NOT NULL AND SEASON_OFF_START_DT <= SEASON_OFF_END_DT` (PC-244 A)',
        '`STYLE_NO_ISSUE_UNTIL_DT <= SEASON_END_DT` (NULL이면 통과, PC-239 A)',
        '`SEASON_STATUS_CD IN (CLOSED, CANCELLED)`이면 `USE_YN = N` (PC-240 A)',
        '`SEASON_STATUS_CD IN (CLOSED, CANCELLED)`이면 `SEASON_END_REASON_CD` NOT NULL, 그 밖이면 `SEASON_END_REASON_CD`, `SEASON_END_REASON_CN` NULL (PC-241 A)',
        '`SEASON_STATUS_CD = CANCELLED`이면 `SEASON_END_REASON_CD IN (PLAN_CANCELLED, OTHER)`, `CLOSED`이면 `SEASON_END_REASON_CD IN (PLANNED_CLOSE, EARLY_CLOSE, OTHER)` (PC-241 A)',
        '`SEASON_END_REASON_CD IN (EARLY_CLOSE, OTHER)`이면 `SEASON_END_REASON_CN` NOT NULL (사유가 NULL이면 통과, PC-241 A)',
        '`SEASON_PLAN_CONFIRMED_AT`과 `SEASON_PLAN_CONFIRMED_BY_ADMIN_USER_ID`는 함께 NULL이거나 함께 NOT NULL (PC-242 A)',
        '`SEASON_STATUS_CD IN (OPERATING, CLOSING, CLOSED)`이면 `SEASON_PLAN_CONFIRMED_AT` NOT NULL (PC-242 A)',
        '`FIRST_RELEASE_TARGET_DT <= LAST_RELEASE_TARGET_DT`, `LAST_RELEASE_TARGET_DT <= SEASON_END_DT` (각각 NULL이면 통과, PC-243 A)',
        '`POST_SEASON_STOCK_REVIEW_DT >= SEASON_END_DT` (NULL이면 통과, PC-245 A)',
        '`TARGET_NET_SALES_AMT >= 0`, `TARGET_SELL_THROUGH_RT BETWEEN 0 AND 100`, `TARGET_GROSS_MARGIN_RT BETWEEN 0 AND 100` (각각 NULL이면 통과, PC-246 A)'],
 idx=['IX `IX_PRD_SEASON_RESPONSIBLE_ADMIN_USER_ID` (`RESPONSIBLE_ADMIN_USER_ID`, FK)',
      'IX `IX_PRD_SEASON_SEASON_PLAN_CONFIRMED_BY_ADMIN_USER_ID` (`SEASON_PLAN_CONFIRMED_BY_ADMIN_USER_ID`, FK)'])

table(t='PRD_CATEGORY', ko='상품 관리 분류 (대·중·소 고정 깊이)', en='Product Management Category (Fixed Three Levels)',
 desc='복종 기준 관리 분류. 어린이제품(만 13세 이하) 복종은 두지 않는다 (법률 검토 L17 A, 범위 제외). 대·중·소 분류 값(대분류 7, 중분류 24, 소분류 57)은 기준 데이터(Flyway 시드)이고, 정의서에서는 세 코드 컬럼 아래 값 행으로 보인다 (컬럼 검토 PC-87 A, PC-89~PC-91 A, 표시 위치 PC-92 A). 소분류는 형태로 나누고 소재는 원단 매핑이 맡는다. '
      '행마다 대·중·소 분류 코드를 고정 컬럼으로 갖는다 (상품 결정 4 충돌 재선택 A). 대분류 행은 중·소 코드가 NULL. 바로 위 분류 행은 부모 ID 없이 경로 키 자기 FK로 보장한다 (PC-209 A). 스타일은 소분류 행을, 회원 선호(`MBR_PREFERENCE.CATEGORY_ID`)는 어느 단계든 참조한다. 고객 메뉴용 전시 카테고리는 전시 도메인에 둔다 (상품 결정 5 C). '
      '행 추가와 분류 코드·품번 약어·고시 품목군·사이즈 체계는 Flyway 시드로만 바꾸고(코드는 바꾸지 않음), 사용 여부·중지 사유·후속 분류·기준 문구·담당자·검토 기록은 관리자 화면에서 고친다 (PC-211 A). 실측 부위·필수 속성 목록과 기본 박스 규격을 고치는 경로는 정하지 않았다 [확인 필요].',
 basis='4 A(재선택), 5 C, 3 B, 7 C, PC-209~PC-221', pk='대리 PK `AUTO_INCREMENT`', cache='-',
 delete='논리 삭제 (마스터). 하위 분류(상위 경로 FK)나 스타일·회원 선호(FK)가 참조하면 물리 삭제 불가. 쓰지 않게 할 때는 사용 중지(사유)로 한다', part='없음', keep='-', ldel=True,
 cols=[
 ('식별', [
  ('CATEGORY_ID','상품 관리 분류 고유 식별 번호','Product Category Unique Identifier',ID,'N','','PK','회원 선호 FK가 참조한다 (회원 결정 38-6 B).'),
  ('CATEGORY_LEVEL_VAL','관리 분류 단계 (1 대, 2 중, 3 소)','Category Level Value','INT','N','','CK (1~3)',''),
  ('LARGE_CATEGORY_CD','대분류 코드','Large Category Code','VARCHAR(10)','N','','','영문 단어 대문자 snake_case, 10자 이내 (PC-88 A). 예: `OUTER`, `TOP`.'),
  ('MIDDLE_CATEGORY_CD','중분류 코드','Middle Category Code','VARCHAR(10)','Y','','','대분류 행은 NULL. 표기는 대분류와 같다 (PC-88 A). 예: `COAT`.'),
  ('SMALL_CATEGORY_CD','소분류 코드','Small Category Code','VARCHAR(10)','Y','','','대·중분류 행은 NULL. 같은 코드가 다른 중분류 아래에 다시 나올 수 있다 (예: 스커트·원피스의 `MINI`).'),
  ('CATEGORY_PATH_KEY_VAL','관리 분류 경로 키 (생성 컬럼)','Category Path Key (Generated)','VARCHAR(32)','N','','생성 컬럼 (STORED), UK',
   "`CONCAT_WS('/', LARGE_CATEGORY_CD, MIDDLE_CATEGORY_CD, SMALL_CATEGORY_CD)`(NULL은 건너뜀). 예: `OUTER`, `OUTER/COAT`, `OUTER/COAT/TRENCH`. 일반 UK가 같은 대·중·소 조합의 중복을 막고(PC-112 A의 함수 UK를 대신함), 하위 행의 상위 경로 FK가 가리키므로 `STORED` (MY-10 A, PC-209 A)."),
  ('PARENT_CATEGORY_PATH_KEY_VAL','상위 관리 분류 경로 키 (생성 컬럼)','Parent Category Path Key (Generated)','VARCHAR(21)','Y','','생성 컬럼 (STORED), FK → `PRD_CATEGORY` (`CATEGORY_PATH_KEY_VAL`)',
   "`CASE CATEGORY_LEVEL_VAL WHEN 2 THEN LARGE_CATEGORY_CD WHEN 3 THEN CONCAT(LARGE_CATEGORY_CD, '/', MIDDLE_CATEGORY_CD) END`. 대분류는 NULL(FK 검사 안 함). 바로 위 분류 행이 있어야 넣을 수 있고 하위가 있는 행은 물리 삭제할 수 없다. "
   '부모 ID 컬럼은 두지 않는다(상품 결정 4 충돌 재선택 A 유지). 시드는 대 → 중 → 소 순서로 넣는다 (PC-209 A).'),
  ('CATEGORY_NM','관리 분류 한글 이름','Category Korean Name','VARCHAR(34)','N','','',''),
  ('CATEGORY_ENGLISH_NM','관리 분류 영문 이름','Category English Name','VARCHAR(200)','N','','',''),
 ]),
 ('분류가 정하는 기준', [
  ('STYLE_NO_ITEM_CD','품번용 복종 약어','Item Abbreviation for Style Number','VARCHAR(5)','Y','','UK','품번의 복종 부분. 중분류 행에만 둔다 (컬럼 검토 PC-8 A). 예: 티셔츠 `TS`, 팬츠 `PT`. 품번 일련번호는 이 중분류 단위로 센다. 대·소분류 행은 NULL이라 UK에서 빠지고, 사용 중지·논리 삭제 뒤에도 행이 남아 다시 쓸 수 없다 (PC-210 A, 선행 4).'),
  ('ITEM_NOTICE_GROUP_CD','상품정보제공고시 품목군 코드','Product Information Notice Item Group Code','VARCHAR(30)','Y','','CK (값 목록)','소분류 행에서 필수 (CHECK, PC-210 A). 스타일의 고시 JSON 항목을 정한다 (상품 결정 7 C).'),
  ('SIZE_SYSTEM_CD','사이즈 체계 코드','Size System Code','VARCHAR(30)','Y','','CK (값 목록)','소분류 행에서 필수 (CHECK, PC-210 A). 사이즈 값은 이 체계의 공통코드 그룹에서 고른다 (상품 결정 3 B).'),
  ('SIZE_MEASUREMENT_PART_JSON','소분류 실측 부위 목록','Small Category Measurement Part List JSON','JSON','Y','','','소분류 행에만 (CHECK). 예: 긴소매 `["TOTAL_LENGTH", "SHOULDER_WIDTH", "CHEST_WIDTH", "SLEEVE_LENGTH"]`, 민소매는 소매길이를 뺀다. 값은 측정 부위 코드이고 그 사이즈 체계(`ATTR`)의 부위만 넣는다(애플리케이션). '
   'NULL이거나 빈 목록이면 실측을 받지 않는다(검수 필수 조건에서도 빼며, FREE 잡화 등). 부위가 필요한 소분류는 목록을 채운다 (PC-360 A, 구현 IM-618 A와 같음, 전에는 "NULL이면 체계 부위 모두"). 스타일 등록과 수정 검수 때 실측표(`PRD_STYLE_CONTENT.SIZE_MEASUREMENT_JSON`) 입력 항목과 검사 기준이 된다. 바꿔도 이미 게시한 스타일의 실측은 고치지 않는다 (PC-219 A).'),
  ('REQUIRED_DETAIL_ATTRIBUTE_JSON','소분류 필수 상세 속성 키 목록','Small Category Required Detail Attribute Keys JSON','JSON','Y','','','소분류 행에만 (CHECK). 예: 카디건 `["CLOSURE_TYPE"]`. 스타일 상세 속성(`PRD_STYLE_CONTENT.DETAIL_ATTRIBUTE_JSON`)에 이 키가 모두 있어야 등록·수정 검수를 통과한다(애플리케이션, 상품 결정 6 C). NULL = 필수 없음. 바꿔도 이미 게시한 스타일은 고치지 않는다 (PC-219 A).'),
  ('DEFAULT_BOX_SIZE_CD','소분류 기본 박스 규격 코드','Small Category Default Box Size Code','VARCHAR(20)','Y','','CK (값 목록)','소분류 행에만 (CHECK). 스타일을 등록할 때 스타일 박스 규격(`PRD_STYLE_SALE_DETAIL.BOX_SIZE_CD`)에 복사해 채우고 MD가 바꿀 수 있다. 출고 때 이 값을 대신 쓰지 않으며, 바꿔도 기존 스타일은 그대로다 (PC-220 A). '
   '값 목록은 `PRD_STYLE_SALE_DETAIL.BOX_SIZE_CD`와 같다(값 목록 CK를 함께 고친다).'),
  sort_sn('관리 분류', 'Category'),
 ]),
 ('사용 상태', [
  yn('USE_YN', '관리 분류 사용 여부', 'In-Use Flag', 'Y', 'N이면 새 스타일 배정, 소분류 이동 대상, 회원의 새 선호 선택에서 뺀다. 기존 스타일 판매와 기존 선호는 그대로다. 하위 분류가 하나라도 Y면 N으로 바꿀 수 없다(하위부터 중지, 애플리케이션 + 매일 검증 배치, PC-212 C). '
     '배정할 때는 자기 행의 이 값만 본다. 삭제와 별개 (선행 결정 4).'),
  ('USE_STATUS_CHANGED_AT','관리 분류 사용 상태 변경 일시','Category Use Status Changed At',TS,'N','','','등록 때와 `USE_YN`이 실제로 바뀔 때만 기록한다. 기준 문구만 고쳐 `UPDATED_AT`이 바뀌어도 그대로다. 지난 중지·재개는 데이터 변경 감사 로그에서 찾는다 (PC-213 A).'),
  ('CATEGORY_STOP_REASON_CD','관리 분류 사용 중지 사유 코드','Category Stop Reason Code','VARCHAR(30)','Y','','CK (값 목록)','`USE_YN = N`일 때만 값, Y이면 NULL (CHECK). 다시 쓰면 비운다. 미리 넣고 아직 열지 않은 분류는 `PREPARING` (PC-213 A, PC-215 C).'),
  ('CATEGORY_STOP_REASON_CN','관리 분류 사용 중지 상세 사유','Category Stop Reason Content','VARCHAR(334)','Y','','','사유가 `OTHER`면 필수 (CHECK). 다시 쓰면 비운다 (PC-213 A). 예: 블루종과 기준이 겹쳐 오분류 점검 중.'),
  ('SUCCESSOR_CATEGORY_ID','후속 관리 분류 식별 번호','Successor Category Identifier',ID,'Y','','FK → `PRD_CATEGORY`','사유가 `MERGED`일 때만 값 (CHECK). 자기 자신이 아닐 것, 같은 단계일 것, 후속 분류가 사용 중일 것은 애플리케이션 (`AUTO_INCREMENT` 컬럼은 CHECK에 쓸 수 없음). '
   '기존 스타일과 회원 선호는 자동으로 옮기지 않는다. 같은 중분류 안이면 관리자가 PC-22 A대로 하나씩 옮기고, 다른 중분류면 옮기지 않는다(품번 약어가 바뀜) (PC-214 A).'),
 ]),
 ('분류 적용 기준·담당', [
  ('CLASSIFICATION_CRITERIA_CN','분류 포함 기준','Classification Criteria Content','VARCHAR(667)','Y','','','이 분류에 넣는 상품의 기준. 모든 단계. 스타일 등록 화면에서 소분류를 고를 때 보여 준다 (PC-216 A). 예: 트렌치는 개버딘·면 혼방, 벨트·견장이 있는 봄가을 코트.'),
  ('CLASSIFICATION_EXCLUSION_CN','분류 제외·혼동 분류 안내','Classification Exclusion Guide Content','VARCHAR(334)','Y','','','이 분류에 넣지 않는 상품과 대신 고를 분류 (PC-216 A). 예: 벨트 없는 면 싱글 코트는 코트 > 싱글 코트.'),
  ('RESPONSIBLE_ADMIN_USER_ID','관리 분류 담당 관리자 식별 번호','Category Responsible Administrator Identifier',ID,'Y','',f'FK → {ADM}','분류 기준을 책임지고 신규 소분류 요청·오분류 점검·검토 알림을 받는다. 소분류가 NULL이면 중분류, 중분류도 NULL이면 대분류 담당을 따른다(애플리케이션). 변경 기록은 감사 로그 (PC-217 A).'),
 ]),
 ('기준 검토', [
  ('LAST_REVIEWED_AT','마지막 분류 기준 검토 일시','Last Classification Review At',TS,'Y','','','문구를 고치지 않고 검토만 해도 기록한다. 검토 관리자와 함께 NULL이거나 함께 값 (CHECK, PC-218 A).'),
  ('LAST_REVIEWED_BY_ADMIN_USER_ID','마지막 분류 기준 검토 관리자 식별 번호','Last Classification Reviewer Administrator Identifier',ID,'Y','',f'FK → {ADM}','(PC-218 A)'),
  ('NEXT_REVIEW_DUE_DT','다음 분류 기준 검토 예정 일자','Next Classification Review Due Date','DATE','Y','','','NULL = 정기 검토 안 함. 관리 화면에서 예정일이 지난 분류를 찾는다. 행이 적어 인덱스는 두지 않는다 (PC-218 A).'),
 ]),
 ],
 check=['단계 1이면 중·소 코드 NULL, 단계 2면 중 코드 NOT NULL·소 코드 NULL, 단계 3이면 셋 다 NOT NULL', '`STYLE_NO_ITEM_CD`는 단계 2(중분류) 행에서만 NOT NULL (PC-8 A)',
        '단계 3이면 `ITEM_NOTICE_GROUP_CD`, `SIZE_SYSTEM_CD` NOT NULL (PC-210 A)',
        '단계 3이 아니면 `SIZE_MEASUREMENT_PART_JSON`, `REQUIRED_DETAIL_ATTRIBUTE_JSON`, `DEFAULT_BOX_SIZE_CD` NULL (PC-219 A, PC-220 A)',
        '`USE_YN = N`이면 `CATEGORY_STOP_REASON_CD` NOT NULL, `USE_YN = Y`이면 `CATEGORY_STOP_REASON_CD`, `CATEGORY_STOP_REASON_CN`, `SUCCESSOR_CATEGORY_ID` NULL (PC-213 A)',
        '`CATEGORY_STOP_REASON_CD = OTHER`이면 `CATEGORY_STOP_REASON_CN` NOT NULL (사유가 NULL이면 통과)',
        '`CATEGORY_STOP_REASON_CD = MERGED`이면 `SUCCESSOR_CATEGORY_ID` NOT NULL, 다른 사유나 NULL이면 `SUCCESSOR_CATEGORY_ID` NULL (PC-214 A)',
        '`LAST_REVIEWED_AT`과 `LAST_REVIEWED_BY_ADMIN_USER_ID`는 함께 NULL이거나 함께 NOT NULL (PC-218 A)'],
 idx=['UK `UK_PRD_CATEGORY_CATEGORY_PATH_KEY_VAL` (`CATEGORY_PATH_KEY_VAL`): 같은 대·중·소 코드 조합은 한 번만. 대분류 `OUTER`나 중분류 `OUTER/COAT`를 두 번 넣으면 막는다. '
      'PC-112 A의 함수 UK `UK_PRD_CATEGORY_LRG_CAT_CD_MID_CAT_CD_SML_CAT_CD`를 대신한다 (PC-209 A)',
      'UK `UK_PRD_CATEGORY_STYLE_NO_ITEM_CD` (`STYLE_NO_ITEM_CD`): 중분류 행만 값이고 NULL 행은 빠진다 (PC-210 A)',
      'IX `IX_PRD_CATEGORY_PARENT_CATEGORY_PATH_KEY_VAL` (`PARENT_CATEGORY_PATH_KEY_VAL`, FK, 하위 분류 조회)',
      'IX `IX_PRD_CATEGORY_SUCCESSOR_CATEGORY_ID` (`SUCCESSOR_CATEGORY_ID`, FK)',
      'IX `IX_PRD_CATEGORY_RESPONSIBLE_ADMIN_USER_ID` (`RESPONSIBLE_ADMIN_USER_ID`, FK), `IX_PRD_CATEGORY_LAST_REVIEWED_BY_ADMIN_USER_ID` (`LAST_REVIEWED_BY_ADMIN_USER_ID`, FK)'])

table(t='PRD_COLOR', ko='상품 컬러 마스터', en='Product Color Master',
 desc='브랜드 컬러 코드 마스터. SKU 코드에 들어가는 컬러 코드를 통일한다. 고객 필터는 표준 계열 코드로 한다 (상품 결정 21 D). 컬러가 없는 상품용 `NONE` 행을 Flyway 시드로 둔다 (상품 결정 47 A, PC-263 A). '
      '새 컬러는 사용 시작 전(`USE_YN = N`, 사유 `PREPARING`)으로 등록하고, 승인 권한(`PRD_MASTER`, `APPROVE`)을 가진 관리자 중 등록한 관리자가 아닌 사람이 승인하면 사용한다 (PC-250 A, PC-354 A). 표준색의 기준(HEX, 외부 색 기준 번호, Lab 값·측정 조건, 기준 견본 사진)이 바뀌면 기준 개정 번호를 올리고 옛 값은 데이터 변경 감사 로그에서 찾는다 (PC-254 A). '
      '원단·로트별 허용 색차, 입고 측정값과 합격 판정, 견본 대장(여러 장·대여·폐기)은 생산·소싱 도메인이 맡는다 (PC-258 A, PC-259 A). 스타일별 화면 표시명·컬러칩은 `PRD_STYLE_COLOR`가 맡는다 (PC-134 A).',
 basis='21 D, 47 A, PC-250~PC-264', pk='대리 PK `AUTO_INCREMENT`', cache='-',
 delete='논리 삭제 (마스터). 첫 사용(`FIRST_USED_AT`) 뒤에는 물리 삭제와 컬러 코드 수정을 막는다(애플리케이션 검사 + 매일 검증 배치, PC-263 A). 쓰지 않게 할 때는 사용 중지(사유)로 한다. 사용 전 반려한 초안은 물리 삭제하고 컬러 코드는 지우기 전에 `SYS_RESERVED_KEY`로 옮긴다 (PC-250 A, 선행 4)', part='없음', keep='-', ldel=True,
 cols=[
 ('식별', [
  ('COLOR_ID','상품 컬러 고유 식별 번호','Product Color Unique Identifier',ID,'N','','PK',''),
  ('COLOR_CD','브랜드 컬러 코드','Brand Color Code','VARCHAR(10)','N','','UK, CK (형식)','SKU 코드에 들어가는 값. 대문자·숫자 2~4자 (CHECK, 가상 컬러 `NONE` 포함, PC-256 A). 예: `BK`. 재사용 금지. 첫 사용 뒤에는 고칠 수 없다 (PC-263 A). 주문 상품 컬러 코드 사본 길이(`VARCHAR(20)`)를 맞출지는 주문 넘김.'),
  ('COLOR_NM','컬러 표준 한글 이름','Color Standard Korean Name','VARCHAR(34)','N','','UK','표준 이름은 하나만 둔다 (논리 삭제 행 포함, 지운 이름도 다시 쓰지 않음, PC-256 A). 이름만 다른 중복은 검색 별칭 검사와 승인이 막는다. 예: 블랙. 스타일별 화면 표시명은 `PRD_STYLE_COLOR.COLOR_DISPLAY_NM`.'),
  ('COLOR_ENGLISH_NM','컬러 표준 영문 이름','Color Standard English Name','VARCHAR(200)','N','','',''),
 ]),
 ('필터·분류', [
  ('COLOR_FAMILY_CD','표준 컬러 계열 코드','Standard Color Family Code','VARCHAR(20)','N','','CK (값 목록)','고객 컬러 필터용. `NONE`은 가상 컬러 `NONE` 행 전용 (CHECK, PC-263 A).'),
  ('COLOR_PALETTE_TYPE_CD','컬러 팔레트 구분 코드','Color Palette Type Code','VARCHAR(20)','N',"'SEASONAL'",'CK (값 목록)','상시 기본색(리오더·다음 시즌 계속), 시즌색(시즌오프 소진·팔레트 정리 검토), 한정색(다시 생산 안 함). 새 컬러는 시즌색이고 지정할 때만 바꾼다. `NONE` 행은 `CORE`. 스타일 운영 구분(`PRD_STYLE.STYLE_OPERATION_TYPE_CD`, PC-20 A)은 스타일 단위라 따로 둔다 (PC-262 A).'),
  ('COLOR_LIGHTNESS_BAND_CD','표준 컬러 밝기 구간 코드','Color Lightness Band Code','VARCHAR(20)','Y','','CK (값 목록)','내부 팔레트 기획·유사색 검토용. NULL = 미분류. `NONE`·멀티 행은 NULL (CHECK). 고객 화면에 쓰는 것은 전시 넘김 (PC-261 A).'),
  ('COLOR_SATURATION_BAND_CD','표준 컬러 채도 구간 코드','Color Saturation Band Code','VARCHAR(20)','Y','','CK (값 목록)','예: 탁한 세이지 `LOW`, 선명한 그린 `HIGH`. NULL = 미분류 (PC-261 A).'),
  ('COLOR_UNDERTONE_CD','표준 컬러 기조 코드','Color Undertone Code','VARCHAR(20)','Y','','CK (값 목록)','웜·쿨·중립. 예: 쿨 그레이 `CG` = `COOL`, 웜 그레이 `WG` = `WARM`. NULL = 판단하지 않음 (PC-261 A).'),
 ]),
 ('사용 상태·승인', [
  yn('USE_YN', '컬러 사용 여부', 'In-Use Flag', 'N', 'N이면 새 상품에 고를 수 없다. 이미 만든 SKU·주문 사본은 그대로다. 새 컬러는 N(사유 `PREPARING`)으로 등록하고 승인할 때 Y로 바꾼다. 기본값 N은 새 행 등록용이다 (PC-271 A). Y이면 승인 일시가 있어야 한다 (CHECK, PC-250 A). 삭제와 별개 (선행 결정 4).'),
  ('USE_STATUS_CHANGED_AT','컬러 사용 상태 변경 일시','Color Use Status Changed At',TS,'N','','','등록 때와 `USE_YN`이 실제로 바뀔 때만 기록한다. 별칭·기준 문구만 고쳐 `UPDATED_AT`이 바뀌어도 그대로다. 지난 중지·재개는 데이터 변경 감사 로그에서 찾는다 (PC-251 A).'),
  ('COLOR_STOP_REASON_CD','컬러 사용 중지 사유 코드','Color Stop Reason Code','VARCHAR(30)','Y',"'PREPARING'",'CK (값 목록)','`USE_YN = N`일 때만 값, Y이면 NULL (CHECK). 다시 쓰면 비운다. 기본값 `PREPARING`은 새 행 등록용이고, 값을 생략한 INSERT가 N·`PREPARING` 초안으로 들어간다 (PC-271 A). 승인 전 초안은 `PREPARING`이고 승인 일시가 NULL이어야 한다 (CHECK, PC-250 A, PC-251 A).'),
  ('COLOR_STOP_REASON_CN','컬러 사용 중지 상세 사유','Color Stop Reason Content','VARCHAR(334)','Y','','','사유가 `OTHER`면 필수 (CHECK). 다시 쓰면 비운다. 예: 기존 네이비와 이름만 달라 신규 배정 중지, 기존 SKU는 유지 (PC-251 A).'),
  ('SUCCESSOR_COLOR_ID','후속 표준 컬러 식별 번호','Successor Color Identifier',ID,'Y','','FK → `PRD_COLOR`','중지한 컬러 대신 새 상품에 쓰라고 안내할 컬러. 사유가 `DUPLICATE_MERGED`이면 필수, `DUPLICATE_MERGED`·`PALETTE_RETIRED`일 때만 값 (CHECK). 자기 자신이 아닐 것과 후속이 사용 중일 것은 애플리케이션 검사 + 매일 검증 배치 (`AUTO_INCREMENT` 컬럼은 CHECK에 쓸 수 없음, PC-118 A와 같은 이유). '
   '기존 SKU·스타일 컬러는 자동으로 옮기지 않는다. 예: 딥 네이비 `DN` → 네이비 `NV` (PC-252 A).'),
  ('COLOR_APPROVED_AT','표준 컬러 승인 일시','Color Approved At',TS,'Y','','','승인 권한(`PRD_MASTER`, `APPROVE`)을 가진, 초안을 등록한 관리자가 아닌 관리자가 표준색으로 승인한 시각(PC-354 A, 등록자 ≠ 승인자는 애플리케이션 검사). 승인 요청·반려 경위는 데이터 변경 감사 로그에 남고, 반려한 사용 전 초안은 물리 삭제한다. 시드 `NONE` 행은 시드 시각이고 승인 관리자는 NULL (CHECK, PC-250 A, PC-263 A).'),
  ('COLOR_APPROVED_BY_ADMIN_USER_ID','표준 컬러 승인 관리자 식별 번호','Color Approved By Administrator Identifier',ID,'Y','',f'FK → {ADM}','값이 있으면 승인 일시도 있어야 한다. 승인 일시가 있는데 이 값이 NULL인 행은 `NONE` 시드 행뿐이다 (CHECK, PC-250 A).'),
  ('FIRST_USED_AT','컬러 첫 사용 일시','Color First Used At',TS,'Y','','','이 컬러로 처음 스타일 컬러 행을 만든 시각. 한 번 채우면 바꾸지 않는다. 값이 있으면 컬러 코드 수정과 물리 삭제를 막는다(애플리케이션 검사 + 매일 검증 배치). 이름·계열·HEX는 고칠 수 있다. 세트 구성 첫 사용 일시(PC-154 A)와 같은 방식. 사용 중인 스타일 수는 조회로 본다 (PC-263 A).'),
  ('RESPONSIBLE_ADMIN_USER_ID','표준 컬러 담당 관리자 식별 번호','Color Responsible Administrator Identifier',ID,'Y','',f'FK → {ADM}','디자인·소재팀 담당. 승인 요청과 유사색 판단 문의를 받는다. NULL이면 공동 관리. 관리 분류·브랜드·시즌과 같은 이름 (PC-253 A, PC-217 A, PC-229 A, PC-236 A). 변경 기록은 감사 로그.'),
 ]),
 ('표준 기준', [
  ('COLOR_STANDARD_VERSION_NO','표준 컬러 기준 개정 번호','Color Standard Version Number','INT','N','1','CK (1 이상)','기준 컬럼(HEX, 외부 색 기준 체계·번호, Lab 값 3개, 측정 조건, 기준 견본 사진)이 하나라도 바뀌는 UPDATE에서 같은 문장으로 +1 (조건부 갱신, 애플리케이션). 별칭·선택 기준·정렬만 바꾸면 그대로다. 승인 전에도 1. '
   '협력사 컬러 지시서에는 이 번호를 적고, 옛 기준 값은 데이터 변경 감사 로그에서 찾는다. 브랜드 고시 기본값 개정 번호(PC-230 A)와 같은 방식 (PC-254 A).'),
  ('COLOR_STANDARD_CHANGED_AT','표준 컬러 기준 적용 일시','Color Standard Changed At',TS,'Y','','','기준 컬럼이 처음 채워지거나 바뀐 시각. 기준 컬럼이 모두 NULL이면 NULL (`NONE` 행 등, PC-254 A).'),
  ('COLOR_HEX_VAL','컬러칩 HEX 값','Color Chip Hex Value','VARCHAR(7)','Y','','CK (`#` + 16진수 6자리)','화면용 값이라 실물 판정에는 쓰지 않는다. 예: `#1A1A1A`. `NONE`·멀티는 NULL (CHECK, PC-263 A).'),
  ('EXTERNAL_COLOR_STANDARD_CD','외부 색 기준 체계 코드','External Color Standard System Code','VARCHAR(20)','Y','','CK (값 목록)','협력사 컬러 지시서에 적는 외부 색 체계. 원단은 팬톤 TCX, 종이·인쇄물은 TPG (같은 번호라도 색이 다름). 번호와 함께 NULL이거나 함께 값 (CHECK, PC-257 A).'),
  ('EXTERNAL_COLOR_REFERENCE_NO','외부 색 기준 번호','External Color Reference Number','VARCHAR(30)','Y','','','예: 네이비 `19-4024 TCX`의 `19-4024`. 발주마다 따로 입력하지 않고 이 값을 지시서에 복사한다 (PC-257 A).'),
  ('REFERENCE_LAB_L_VAL','기준 견본 CIELAB 명도 값','Reference Swatch CIELAB L Value','DECIMAL(7,3)','Y','','CK (0~100)','브랜드 표준색의 수치 정의. a·b와 함께 NULL이거나 함께 값이고, 값이 있으면 측정 조건 필수 (CHECK). 예: 네이비 22.400 (PC-259 A).'),
  ('REFERENCE_LAB_A_VAL','기준 견본 CIELAB 적색·녹색 축 값','Reference Swatch CIELAB a Value','DECIMAL(7,3)','Y','','CK (−128~128)','예: 1.800 (PC-259 A).'),
  ('REFERENCE_LAB_B_VAL','기준 견본 CIELAB 황색·청색 축 값','Reference Swatch CIELAB b Value','DECIMAL(7,3)','Y','','CK (−128~128)','예: −14.600 (PC-259 A).'),
  ('COLOR_MEASUREMENT_CONDITION_CD','기준 견본 색상 측정 조건 코드','Color Measurement Condition Code','VARCHAR(20)','Y','','CK (값 목록)','광원·관찰자·정반사 처리. Lab 값이 있으면 필수, 없으면 NULL (CHECK). 원단·가공별 허용 색차(ΔE00)와 로트 측정·합격 판정은 생산·소싱 넘김 (PC-259 A).'),
 ]),
 ('기준 실물 견본', [
  ('REFERENCE_SWATCH_IMAGE_URL','표준 컬러 기준 견본 이미지 경로','Reference Swatch Image URL','VARCHAR(500)','Y','','','관리자용 기준 견본 사진. 고객 옵션용 원단 확대 컷은 스타일 미디어 `SWATCH`가 맡는다 (PC-134 A). 바꾸면 기준 개정 번호가 오른다 (PC-258 A).'),
  ('REFERENCE_SWATCH_STORAGE_LOCATION_CN','기준 실물 견본 보관 위치','Reference Swatch Storage Location Content','VARCHAR(100)','Y','','','예: 원단실 B-3 서랍. 견본 대여·이동 기록은 생산·소싱 넘김 (PC-258 A).'),
  ('REFERENCE_SWATCH_VERIFIED_AT','기준 실물 견본 최종 확인 일시','Reference Swatch Last Verified At',TS,'Y','','','변색·오염이 없는지 실물을 마지막으로 확인한 시각 (PC-258 A).'),
  ('REFERENCE_SWATCH_REVIEW_DUE_DT','기준 실물 견본 다음 검토 예정 일자','Reference Swatch Next Review Due Date','DATE','Y','','','다음 시즌 발주 전 재확인할 견본을 추린다. NULL = 정기 검토 안 함. 관리 분류 다음 검토 예정일(PC-218 A)과 같은 방식 (PC-258 A).'),
 ]),
 ('중복 방지·선택 안내', [
  ('COLOR_SEARCH_ALIASES_JSON','내부 컬러 검색 별칭 목록','Color Search Aliases','JSON','Y','','','문자열 배열. 예: 크림 `["미색","에크루"]`. 다른 행의 표준 이름·별칭과 겹치면 저장을 막는다 (애플리케이션 검사, 다값 인덱스로 조회). 고객 검색어 동의어로 쓰는 것은 전시 넘김 (PC-255 A).'),
  ('COLOR_SELECTION_CRITERIA_CN','표준 컬러 선택 기준','Color Selection Criteria Content','VARCHAR(334)','Y','','','혼동하기 쉬운 유사색 사이에서 이 컬러를 고르는 기준. 예: 아이보리보다 노란기가 강하고 오프화이트 `OW`보다 어둡다. 니트·스웨트는 크림, 셔츠는 오프화이트. 관리 분류 포함 기준(PC-216 A)과 같은 방식 (PC-255 A).'),
 ]),
 ('품질 주의', [
  yn('DYE_TRANSFER_CAUTION_YN','이염 주의 컬러 여부','Dye Transfer Caution Flag','N','진한 인디고·레드처럼 세탁 때 물이 빠지는 색이면 Y. 이 컬러를 고르면 스타일 등록 화면이 세탁 주의 문구를 기본으로 넣는다(등록 때 한 번 복사, 관리 분류 기본 박스 규격 복사 PC-220 A와 같은 방식, PC-260 A).'),
  yn('METAMERISM_CHECK_YN','광원별 색 차이 확인 필요 여부','Metamerism Check Required Flag','N','촬영 조명과 고객 집 조명처럼 광원에 따라 달라 보이는 색이면 Y. 촬영·검수 때 두 광원에서 확인하고, 실제 확인 결과는 작업 기록에 남긴다 (PC-260 A).'),
 ]),
 ('표시', [
  sort_sn('컬러', 'Color'),
 ]),
 ],
 check=["`COLOR_CD REGEXP '^[A-Z0-9]{2,4}$'` (`utf8mb4_bin`이라 대소문자를 구분, PC-256 A)",
        '`USE_YN = N`이면 `COLOR_STOP_REASON_CD` NOT NULL, `USE_YN = Y`이면 `COLOR_STOP_REASON_CD`, `COLOR_STOP_REASON_CN` NULL (PC-251 A)',
        '`COLOR_STOP_REASON_CD = OTHER`이면 `COLOR_STOP_REASON_CN` NOT NULL (사유가 NULL이면 통과, PC-251 A)',
        '`COLOR_STOP_REASON_CD = DUPLICATE_MERGED`이면 `SUCCESSOR_COLOR_ID` NOT NULL, `SUCCESSOR_COLOR_ID`가 NOT NULL이면 `COLOR_STOP_REASON_CD IN (DUPLICATE_MERGED, PALETTE_RETIRED)` (PC-252 A)',
        '`USE_YN = Y`이면 `COLOR_APPROVED_AT` NOT NULL, `COLOR_STOP_REASON_CD = PREPARING`이면 `COLOR_APPROVED_AT` NULL (PC-250 A)',
        "`COLOR_APPROVED_BY_ADMIN_USER_ID`가 NOT NULL이면 `COLOR_APPROVED_AT` NOT NULL, `COLOR_APPROVED_AT`이 NOT NULL이고 `COLOR_APPROVED_BY_ADMIN_USER_ID`가 NULL이면 `COLOR_CD = 'NONE'` (시드 행, PC-250 A, PC-263 A)",
        '`(COLOR_FAMILY_CD = NONE) = (COLOR_CD = NONE)` (가상 컬러 `NONE` 행만 계열 `NONE`, PC-263 A)',
        '`COLOR_FAMILY_CD IN (NONE, MULTI)`이면 `COLOR_HEX_VAL`, Lab 값 3개, `COLOR_MEASUREMENT_CONDITION_CD`, `EXTERNAL_COLOR_STANDARD_CD`, `EXTERNAL_COLOR_REFERENCE_NO`, 밝기·채도·기조 코드 NULL (PC-263 A)',
        '`EXTERNAL_COLOR_STANDARD_CD`와 `EXTERNAL_COLOR_REFERENCE_NO`는 함께 NULL이거나 함께 NOT NULL (PC-257 A)',
        '`REFERENCE_LAB_L_VAL`, `REFERENCE_LAB_A_VAL`, `REFERENCE_LAB_B_VAL`, `COLOR_MEASUREMENT_CONDITION_CD`는 모두 NULL이거나 모두 NOT NULL (PC-259 A)',
        '`REFERENCE_LAB_L_VAL BETWEEN 0 AND 100`, `REFERENCE_LAB_A_VAL BETWEEN -128 AND 128`, `REFERENCE_LAB_B_VAL BETWEEN -128 AND 128` (각각 NULL이면 통과, PC-259 A)',
        '`COLOR_STANDARD_VERSION_NO >= 1` (PC-254 A)'],
 idx=['IX `IX_PRD_COLOR_SUCCESSOR_COLOR_ID` (`SUCCESSOR_COLOR_ID`, FK)',
      'IX `IX_PRD_COLOR_COLOR_APPROVED_BY_ADMIN_USER_ID` (`COLOR_APPROVED_BY_ADMIN_USER_ID`, FK), `IX_PRD_COLOR_RESPONSIBLE_ADMIN_USER_ID` (`RESPONSIBLE_ADMIN_USER_ID`, FK)',
      'IX `IX_PRD_COLOR_COLOR_SEARCH_ALIASES_JSON` 다값 인덱스 `((CAST(COLOR_SEARCH_ALIASES_JSON AS CHAR(34) ARRAY)))` (별칭 중복 검사·검색, PC-255 A)',
      'IX `IX_PRD_COLOR_REFERENCE_SWATCH_REVIEW_DUE_DT` (`REFERENCE_SWATCH_REVIEW_DUE_DT`, 다음 검토 대상 추출, PC-258 A)'])

# =========================================================== 2. 원단
table(t='PRD_FABRIC', ko='원단 마스터', en='Fabric Master',
 desc='판매 표시 정보의 원천인 원단 마스터 (상품 결정 24 D, 24-1 A). 혼용률은 JSON 컬럼에 둔다 (컬럼 검토 M-1 B). 원단 단가·공급처는 생산 도메인이 같은 원단 ID를 참조해 따로 둔다.',
 basis='24 D(M-1로 변경), 24-1 A, 46 B', pk='대리 PK `AUTO_INCREMENT`', cache='-', delete='논리 삭제 (마스터). 스타일이 참조하면 삭제 불가', part='없음', keep='-', ldel=True,
 cols=[
 ('식별', [
  ('FABRIC_ID','원단 고유 식별 번호','Fabric Unique Identifier',ID,'N','','PK',''),
  ('FABRIC_CD','원단 코드','Fabric Code','VARCHAR(20)','N','','UK','재사용 금지.'),
  ('FABRIC_NM','원단 이름','Fabric Name','VARCHAR(67)','N','','','예: 울 캐시미어 멜턴.'),
 ]),
 ('혼용률', [
  ('COMPOSITION_JSON','원단 혼용률 (소재 × 비율)','Fabric Fiber Composition JSON','JSON','N','','','예: `[{"fiber":"WOOL","rate":70},{"fiber":"NYLON","rate":30}]`. 소재 코드는 공통코드 `FIBER`, 비율 합계 100과 코드 검사는 애플리케이션 (컬럼 검토 M-1 B, 상품 결정 24 D 변경). 고시 소재 문구의 원천. 소재 필터는 검색 엔진.'),
 ]),
 ('원단 특성', [
  ('FABRIC_WEIGHT_VAL','원단 중량 (g/㎡)','Fabric Weight in Grams per Square Meter','INT','Y','','CK (> 0)',''),
  ('THICKNESS_CD','원단 두께감 코드','Fabric Thickness Code','VARCHAR(10)','Y','','CK (값 목록)','스타일 두께감의 기본값 제안에 쓴다. 스타일 값과 같은 그룹.'),
  ('STRETCH_CD','원단 신축성 코드','Fabric Stretch Code','VARCHAR(10)','Y','','CK (값 목록)',''),
  ('RECOMMENDED_CARE_SYMBOL_JSON','원단 권장 세탁 기호 목록','Recommended Care Symbol List','JSON','Y','','','세탁 기호 코드 배열. 스타일 등록 때 `PRD_STYLE_CONTENT.CARE_SYMBOL_JSON`의 기본값 제안용 (상품 결정 46 B). 코드 검사는 애플리케이션 (컬럼 검토 PC-11 A).'),
  ('FABRIC_DESC','원단 설명','Fabric Description','VARCHAR(334)','Y','','',''),
  use_yn('원단'),
 ]),
 ])

# =========================================================== 3. 상품 계층
table(t='PRD_STYLE', ko='상품 스타일 (디자인 단위)', en='Product Style (Design Unit)',
 desc=('기획부터 판매까지 한 행으로 추적하는 상품의 기본 단위 (상품 결정 1 B, 18 C). 품번은 기획 단계에서 발번한다. 발번 뒤에는 브랜드·시즌을 바꿀 수 없고, 관리 분류는 같은 중분류(같은 품번 복종 약어) 안의 소분류로만 옮길 수 있다 (애플리케이션 검사, 컬럼 검토 PC-22 A). 원가·생산 차수는 생산 도메인에 둔다 (17 C). 구매 수량 제한은 별도 테이블 대신 이 행에 둔다 (M-6). 세탁 기호, 안전 인증, 사이즈별 실측, 태그와 상품 속성·고시·상세 문구는 스타일 PK를 공유하는 1:1 콘텐츠 테이블 `PRD_STYLE_CONTENT`에 둔다 (컬럼 검토 M-2·M-3·M-4·M-7, PC-93 A). '
      '스타일 구성 유형(단품·묶음·세트)을 둔다 (PC-95 B). 그룹은 중요도 순으로 다시 짰다 (규칙 8-C A, PC-100 A, 순서는 제안). '
      '구매 조건·혜택 제외, 청약철회 제한, 배송, 판매·고객 반응 캐시 24개는 1:1 판매 상세(`PRD_STYLE_SALE_DETAIL`)로 옮겼다. 승인·가격·판매 상태 CHECK가 걸린 컬럼은 이 행에 남긴다 (PC-294 A).'),
 basis='컬럼 검토 PC-20~PC-30, PC-93~PC-104, PC-294~PC-297, 1 B, 2 C, 6 C, 7 C, 8 B, 9 B, 12 C, 13 B(M-4로 변경), 17 C, 18 C, 19 C(M-5로 변경), 25 A, 27 C(M-3으로 변경), 28 B, 29 C(M-6으로 변경), 30 B, 31 C, 33 B, 34 B, 35 A(재선택), 38 B(M-7로 변경), 39 D, 40 B, 41 C, 42 B, 43 B(M-9로 변경), 46 B(M-2로 변경), 53 B',
 pk='대리 PK `AUTO_INCREMENT`', cache='-', delete='상태 코드로 처리 (단종). 승인 전이고 참조가 없는 행만 물리 삭제 (상품 결정 42 B). 지우기 전에 품번을 `SYS_RESERVED_KEY`로 옮긴다 (PC-122 A). 이 스타일과 컬러·SKU의 `SYS_STATUS_HIST` 행은 남기고 삭제 + 1년 뒤 시스템 보관 정리 배치가 지운다. 승인 뒤 스타일·컬러·SKU는 지우지 않으므로 상태 이력도 지우지 않는다 (시스템 SY-74 A)', part='없음', keep='-', ldel=False,
 cols=[
 ('식별·분류', [  # 2026-11-24 사용자 지시: 식별과 분류 그룹을 하나로
  ('STYLE_ID','상품 스타일 고유 식별 번호','Product Style Unique Identifier',ID,'N','','PK',''),
  ('STYLE_NO','품번 (브랜드 + 시즌 + 복종 + 일련)','Style Number','VARCHAR(20)','N','','UK','예: `MS26STS001`. 시즌 행을 잠그고 같은 접두어의 현재 스타일 품번과 `SYS_RESERVED_KEY`에 보관된 품번 중 최대 일련번호 + 1로 발번 (컬럼 검토 M-9 B, 상품 결정 43 B 변경, PC-122 A). UK가 중복을 최종 차단. URL에도 쓴다 (40 B). '
   '재사용 금지: 승인 전 물리 삭제(상품 결정 42 B) 때 지우기 전에 품번을 `SYS_RESERVED_KEY`로 옮긴다 (선행 결정 4, PC-122 A).'),
  ('STYLE_NM','스타일 상품명 (고객 화면 표시용)','Style Product Display Name','VARCHAR(67)','N','','','고객 화면에 보이는 상품 이름. 컬러별 표시 이름은 `PRD_STYLE_COLOR.COLOR_DISPLAY_NM` (컬럼 검토 PC-23 A).'),
  fk('BRAND_ID','브랜드 식별 번호','Brand Identifier','PRD_BRAND'),
  fk('SEASON_ID','시즌 식별 번호','Season Identifier','PRD_SEASON'),
  fk('CATEGORY_ID','관리 분류(소분류) 식별 번호','Small Category Identifier','PRD_CATEGORY',desc='소분류 행만 참조 (애플리케이션 검증).'),
  ('TARGET_GENDER_CD','상품 대상 성별 코드','Target Gender Code','VARCHAR(10)','N','','CK (값 목록)','상품 결정 25 A. 1차 고객 목록의 성별 조건이 읽고, 성별을 고르면 그 값과 같은 상품만, 공용 `UNISEX`는 성별을 고르지 않았을 때만 보인다 (PC-355 A, PC-356 B).'),
  ('STYLE_OPERATION_TYPE_CD','스타일 운영 구분 코드','Style Operation Type Code','VARCHAR(20)','N',"'SEASONAL'",'CK (값 목록)','상시, 시즌, 한정, 협업. 리오더 대상, 시즌오프 할인 대상, 재고 소진 목표, 생산 계획을 이 값으로 나눈다 (컬럼 검토 PC-20 A).'),
  fk('ORIGINAL_STYLE_ID','캐리오버 첫 세대 스타일 식별 번호','Original Style Identifier (First Carry-over Generation)','PRD_STYLE',null='Y',desc='시즌을 넘는 캐리오버로 새로 만든 스타일이면 첫 세대 스타일 ID, 첫 세대 자신이면 NULL (자기 참조). 바로 앞 세대는 연관 상품 `SUCCESSOR`가 기록하고, 이 컬럼은 전 세대를 한 번에 묶는 데 쓴다. 후속 상품 연결을 기록할 때 애플리케이션이 앞 세대의 값(NULL이면 앞 세대 ID)을 함께 넣는다 (컬럼 검토 PC-21 B, 상품 결정 23 C).'
       ' 자기 행을 가리키지 않는지는 애플리케이션이 넣고 고칠 때 검사하고, 매일 검증 배치가 확인한다. MySQL CHECK는 `AUTO_INCREMENT` 컬럼(자기 ID)을 쓸 수 없어 CHECK를 두지 않는다 (PC-118 A, 주문 OC-253 A와 같음).'),
  ('STYLE_COMPOSITION_TYPE_CD','스타일 구성 유형 코드','Style Composition Type Code','VARCHAR(20)','N',"'SINGLE'",'CK (값 목록), CK (테이블 수준)','단품, 멀티팩(같은 상품 여러 개, 2팩 등), 세트(서로 다른 구성품, 상의+하의를 한 SKU로 생산·입고). 상품 결정 15 D의 등록 기준이다. 따로 고르는 셋업은 세트가 아니라 각각 단품으로 등록하고 프로모션의 함께 구매 할인을 붙인다 (컬럼 검토 PC-95 B). 재고 현재고의 재고 구성 유형이 같은 값을 복사해 쓰므로 바꾸면 같은 트랜잭션에서 그 SKU들의 현재고 값도 고친다 (재고 IC-379 A).'),
  ('PIECE_QTY','구성품 수','Piece Quantity','INT','N','1','CK (테이블 수준)','단품이면 1, 묶음·세트면 2 이상 (PC-95 B). 묶음은 개당 가격 표시, 세트는 구성품별 소재·실측 고시(원단 구성품 순번, PC-96 A)에 쓴다. 세트를 낱개로 풀어 팔면 낱개 SKU는 세트 구성 `PRD_SET_COMPONENT`에 둔다 (PC-105 A).'),
 ]),
 ('단계·상태', [
  ('STYLE_STAGE_CD','스타일 단계 코드','Style Stage Code','VARCHAR(30)','N',"'PLANNING'",'CK (값 목록)','기획 → 생산 → 판매 등록, 또는 최초 승인 전에 출시 전 취소로 끝난다 (상품 결정 18 C, 컬럼 검토 PC-24 A, PC-62 A). 판매 등록은 “판매 등록 작업을 시작함”을 뜻하고 생산 완료 여부와 관계없다. 그래서 생산 중인 예약 판매 상품도 판매 등록 단계다. 생산 완료는 생산 도메인의 생산 차수로 판단한다 (PC-26 A). 판매 화면은 판매 등록 단계만 조회. 단계는 앞으로만 가고 출시 전 취소는 되돌릴 수 없다 (애플리케이션, PC-27 A). 출시 전 취소 때 가격 처리: 미반영 가격 행은 철회(사유 `PLAN_CHANGED`, 취소한 관리자)하고, 작성 중·결재 '
                                                                                              '대기인 가격 변경 요청은 요청 전체를 철회한다. 이미 반영된 행은 실제 종료 일시를 취소 시각으로 채우고, 가격 캐시는 마지막 가격 기록으로 그대로 둔다 (컬럼 검토 PC-78 A).'),
  ('REGISTRATION_STATUS_CD','판매 등록 검수 상태 코드','Registration Inspection Status Code','VARCHAR(30)','N',"'DRAFT'",'CK (값 목록)','상품 결정 19 C. 검수 요청·반려·승인 기록과 반려 사유는 `SYS_STATUS_HIST`에만 남긴다 (컬럼 검토 M-5 C). `SYS_STATUS_HIST`에 사유 컬럼이 필요하다 (SYS 도메인에서 설계). 최초 승인 뒤에는 승인과 수정 검수 요청만 오가며, 수정 검수 중에도 기존 승인 내용으로 계속 판매한다 (PC-25 A).'),
  ('SALE_STATUS_CD','스타일 판매 상태 코드','Style Sale Status Code','VARCHAR(20)','N',"'READY'",'CK (값 목록)','품절은 상태가 아니라 재고에서 계산 (상품 결정 9 B). 단종은 되돌릴 수 없다 (애플리케이션, PC-27 A). 판매 중지 사유는 `SYS_STATUS_HIST`의 사유에 둔다 (PC-29 B). 값은 공통코드 `SALE_SUSPEND_REASON` 6개이고 컬러·SKU도 함께 쓴다 (PC-346 A).'),
  ('PENDING_REVISION_JSON','수정 검수 중인 수정안','Pending Revision Content JSON','JSON','Y','','','최초 승인 뒤 판매 중 상품의 수정안 (상세 문구, 고시 등 바꿀 항목만). 승인되면 스타일 행과 콘텐츠 행(`PRD_STYLE_CONTENT`), 판매 상세 행(`PRD_STYLE_SALE_DETAIL`, PC-294 A)에 반영하고, 같은 트랜잭션에서 바뀐 유형마다 표시 내용 이력의 진행 중 행을 끝내고 새 버전 행(작성·승인 관리자 포함)을 넣은 뒤 NULL (PC-194 A, PC-201 A). 반려되면 NULL. 한 스타일에 수정 검수는 한 번에 하나다. 요청·반려 기록과 사유는 `SYS_STATUS_HIST` (컬럼 검토 PC-25-1 B).'),
  ('FIRST_REGISTRATION_APPROVED_AT','최초 판매 등록 승인 일시','First Registration Approved At',TS,'Y','','','처음 승인될 때 한 번 채우고 바꾸지 않는다. NULL이면 판매 준비만 허용 (PC-25 A, PC-28 A). 승인 전에 최초 가격(`INITIAL`) 요청이 승인·반영되어 가격 캐시가 채워져 있어야 한다 (테이블 CHECK와 애플리케이션 검사). 사전 예약과 판매는 모두 최초 승인 뒤라서, 공개·예약·판매 어느 시점에도 반영된 가격이 있다 (컬럼 검토 PC-75 A).'),
  ('FIRST_SALE_STARTED_AT','최초 판매 개시 일시 (출시일)','First Sale Started At',TS,'Y','','','처음 판매 중이 된 시각. 예약 오픈 일시(`SALE_START_AT`)와 달리 고정. 신상품 기준, 출시 후 N일 판매율, 리오더 판단에 쓴다 (PC-28 A).'),
  ('DISCONTINUED_AT','단종 일시','Discontinued At',TS,'Y','','','판매 상태가 단종일 때만 채운다 (PC-28 A).'),
  ('DISCONTINUATION_REASON_CD','단종 사유 코드','Discontinuation Reason Code','VARCHAR(30)','Y','','CK (값 목록)','단종일 때만 채운다. 단종은 한 번만 일어나 스타일 컬럼에 둔다. 후속 상품 대체이면 연관 상품 `SUCCESSOR`가 있어야 한다 (애플리케이션 검사, PC-29 B).'),
  ('PRE_LAUNCH_DROPPED_AT','출시 전 취소 일시','Pre-Launch Dropped At',TS,'Y','','','단계가 출시 전 취소일 때만 채운다 (PC-24 A, PC-28 A). 최초 승인 전이면 판매 등록 단계에서도 취소할 수 있어 “기획 취소”에서 이름을 바꿨다 (컬럼 검토 PC-62 A). 취소 때 가격 행 처리는 `STYLE_STAGE_CD` 설명 (PC-78 A).'),
  ('PRE_LAUNCH_DROP_REASON_CD','출시 전 취소 사유 코드','Pre-Launch Drop Reason Code','VARCHAR(30)','Y','','CK (값 목록)','출시 전 취소일 때만 채운다. 기획 대비 출시 전환율, 취소 사유별 통계의 근거 (PC-29 B, PC-62 A).'),
 ]),
 ('가격', [
  ('LIST_PRICE_AMT','현재 정가 캐시 (원화)','Current List Price Cache Amount (KRW)',AMT,'Y','','CK (> 0, 10원 단위)','기획·생산 단계와 판매 등록 작업 중에는 NULL일 수 있다. 최초 승인되었으면 필수 (테이블 CHECK, 컬럼 검토 PC-75 A). 최초 가격 행(`INITIAL`)은 판매 등록 때 처음 쓴다. 기획·생산 단계의 잠정 가격을 원장에 남기지 않기 위해서다 (컬럼 검토 PC-59 A, 문구 PC-82 A). 원천은 `PRD_PRICE_HIST`. 정가 변경도 이력 행으로 예약하고, 반영 때 스케줄러가 같은 트랜잭션에서 판매가 캐시와 함께 갱신한다 (PC-77 A) (상품 결정 8 B, 컬럼 검토 PC-32 A). 10원 단위 (PC-39 A).'),
  ('CURRENT_SALE_PRICE_AMT','현재 판매가 캐시 (원화)','Current Sale Price Cache Amount (KRW)',AMT,'Y','','CK (> 0, 10원 단위)','스타일 전체 판매가 행(`CURRENT_PRICE_HIST_ID`)의 판매가. 그 행과 금액이 항상 일치해 캐시를 검증할 수 있다. 예약 시각에 스케줄러가 갱신 (상품 결정 32 B). 컬러 특가는 들어가지 않는다. 목록 표시용 최저가는 `LOWEST_SALE_PRICE_AMT`, 컬러마다 실제 판매가는 `PRD_STYLE_COLOR.CURRENT_SALE_PRICE_AMT` (컬럼 검토 PC-76 A, PC-65 A의 “컬러 중 최저가”에서 변경).'),
  ('CURRENT_DISCOUNT_RT','현재 정가 대비 할인율 캐시 (%)','Current Discount Rate Cache','INT','Y','','CK (0~99)','최초 승인 전에는 NULL일 수 있다 (PC-75 A). 스타일 전체 판매가 기준 (PC-76 A). (1 − 현재 판매가 ÷ 현재 정가) × 100, 소수점 이하 내림 [제안: 반올림 규칙]. 가격 캐시를 갱신할 때 함께 계산한다 (컬럼 검토 PC-34 B). 표시용 값이라 한도 검사에는 쓰지 않는다 (PC-81 A). 고객 화면의 줄 그은 가격·할인율은 이 값이 아니라 컬러 비교 기준가(`PRD_STYLE_COLOR.COMPARE_BASE_PRICE_AMT`) 대비로 보인다 (부당한 표시·광고 고시 3-나(1), PC-320 A). 이 값은 정가 대비 관리용이다.'),
  ('LOWEST_SALE_PRICE_AMT','최저 판매가 캐시 (원화)','Lowest Sale Price Cache Amount (KRW)',AMT,'Y','','CK (> 0, 10원 단위)','컬러별 현재 판매가(`PRD_STYLE_COLOR.CURRENT_SALE_PRICE_AMT`) 중 가장 낮은 값. 컬러 판매가 행이 없으면 스타일 현재 판매가와 같다. 컬러 판매가가 스타일 전체 판매가보다 높을 수 있어 현재 판매가보다 클 수도 있다 (PC-80 A). 목록의 “39,000원~” 표시, 가격 정렬, 가격 필터용. 컬러 캐시를 갱신할 때 함께 갱신 (컬럼 검토 PC-76 A). 2차부터 컬러에 즉시 할인가(`PRD_STYLE_COLOR.PROMOTION_SALE_PRICE_AMT`)가 있으면 그 값으로 센다 (PC-321 A).'),
  ('LOWEST_PRICE_DISCOUNT_RT','최저가 기준 할인율 캐시 (%)','Lowest Price Discount Rate Cache','INT','Y','','CK (0~99)','목록의 “최대 N%” 표시용. 컬러마다 (1 − 컬러 표시 가격 ÷ 컬러 비교 기준가 `COMPARE_BASE_PRICE_AMT`) × 100(소수점 이하 내림)을 구해 가장 큰 값. 컬러 표시 가격은 즉시 할인가가 있으면 그 값(2차), 없으면 컬러 현재 판매가. 비교 기준가가 없거나 표시 가격 이하인 컬러는 0으로 센다. 정가 대비로 셈하던 것을 바꿨다 (부당한 표시·광고 고시 3-나(1), PC-320 A). 최대 허용 할인율 한도(`MAX_DISCOUNT_RT`)와는 다른 값이다 (PC-76 A).'),
  ('CURRENT_PRICE_HIST_ID','현재 적용 가격 이력 식별 번호','Current Applied Price History Identifier',ID,'Y','','FK → `PRD_PRICE_HIST` (복합 FK (이 컬럼, `STYLE_ID`) → UK), IX','스타일 전체 판매가 행(`STYLE_COLOR_ID` NULL) 중 현재 적용 행. 컬러별 판매가 행은 `PRD_STYLE_COLOR.CURRENT_PRICE_HIST_ID`가 가리킨다 (PC-65 A). 현재 판매가 캐시가 어느 판매가 행에서 왔는지 (정가 캐시는 가장 최근 반영된 정가 행으로 검증, PC-60 재확인 A). 예약 배치 실패·중복 실행 때 캐시 검증 근거. 출시 전 취소면 그 행에 실제 종료 일시가 채워져도 마지막 반영 행을 그대로 가리킨다 (PC-78 A, PC-82 A). 주문 스냅샷에 남길지는 주문 도메인에서 정한다. 스타일과 이력이 서로 참조해 DDL에서 이 FK는 두 테이블을 만든 뒤 추가한다 (PC-33 A). '
    '복합 FK `FK_PRD_STYLE_CURRENT_PRICE_HIST_ID_STYLE_ID` (`CURRENT_PRICE_HIST_ID`, `STYLE_ID`) → 가격 이력 UK (`PRICE_HIST_ID`, `STYLE_ID`)로 다른 스타일의 가격 행을 막는다. NULL이면 MySQL이 복합 FK를 검사하지 않는다. '
    '캐시를 바꿀 때 근거 행이 이 스타일의 스타일 전체 판매가 행인지, 반영됐는지, 금액이 캐시와 같은지 함께 대조하고 매일 검증 배치가 다시 본다 (PC-266 A).'),
  ('CURRENT_PRICE_APPLY_END_AT','현재가 적용 종료 일시 캐시','Current Price Apply End At Cache',TS,'Y','','','현재 적용 스타일 전체 판매가 행의 종료 일시. NULL이면 다음 판매가 행까지. “할인 종료까지” 표시용 (PC-33 A). 반영 때와, 적용 중인 행의 종료 시각을 바꿀 때(PC-66 A, PC-71 A) 같은 트랜잭션에서 갱신한다 (컬럼 검토 PC-82 A).'),
  ('NEXT_SALE_PRICE_AMT','다음 예약 판매가 캐시 (원화)','Next Reserved Sale Price Cache Amount (KRW)',AMT,'Y','','CK (> 0, 10원 단위)','철회되지 않았고 작성 중·결재 대기가 아닌 요청의 가장 가까운 미래 스타일 전체 판매가 행의 판매가 (PC-63 A, PC-65 A, PC-69 A). 요청 완료, 승인, 철회, 반영, 종료 시각 변경(복귀 행을 다시 만듦) 때 갱신 (PC-36 A, 컬럼 검토 PC-82 A). 스타일 전체 판매가 행만 본다. 컬러 특가 예약은 들어가지 않으므로, 관리자 목록의 예약 여부는 가격 이력에서 조회한다 (컬럼 검토 PC-79 A).'),
  ('NEXT_PRICE_APPLY_START_AT','다음 예약 적용 시작 일시 캐시','Next Reserved Price Apply Start At Cache',TS,'Y','','','예약이 없으면 NULL (PC-36 A).'),
  ('MAX_DISCOUNT_RT','최대 허용 할인율 (%)','Maximum Allowed Discount Rate','INT','Y','','CK (0~99)','NULL이면 공통코드 정책값 `PRODUCT_POLICY.MAX_DISCOUNT_RATE_DEFAULT`. 이보다 큰 할인 예약이 있는 가격 변경 요청은 결재 대기가 되고 승인 뒤에 반영된다 (`PRD_PRICE_CHANGE_REQUEST`, PC-48 재확인 A로 PC-35 A의 “저장 거부” 변경). 한도 값은 권한 있는 관리자만 바꾸고 데이터 변경 이력에 남는다 (상품 결정 19, 컬럼 검토 PC-35 A). 한도 검사는 내림하지 않은 정확한 값으로 한다: 판매가 < 그 시점 정가 × (1 − 한도 ÷ 100)이면 한도 초과. 50% 한도에서 50.9% 할인은 초과다. 표시용 할인율 캐시(내림)는 검사에 쓰지 않는다 (컬럼 검토 PC-81 A).'),
  ('TAXATION_TYPE_CD','과세 구분 코드','Taxation Type Code','VARCHAR(20)','N',"'TAXABLE'",'CK (값 목록)','PG·현금영수증·정산 연동용. 의류는 과세 (PC-38 B).'),
  ('PRICE_CACHE_UPDATED_AT','가격 캐시 갱신 일시','Price Cache Updated At',TS,'Y','','','스타일 정가·판매가·할인율·최저가·다음 예약 캐시를 마지막으로 갱신한 트랜잭션의 시각. 같은 적용 시작의 가격 행은 한 트랜잭션에서 반영하고 캐시를 마지막에 한 번 갱신하므로 반영 한 번에 한 번 바뀐다 (PC-77 A). 적용 시작이 지났는데 이 값이 그보다 이르면 반영 지연으로 감시한다 (컬럼 검토 PC-82 A).'),
 ]),
 ('판매 기간·노출', [  # PC-100 A: 판매 기간·공개와 채널 노출을 합침
  ('SALE_START_AT','판매 시작 일시','Sale Start At',TS,'Y','','','발매일 예약 오픈 (상품 결정 28 B). 컬러별 예외 일정은 `PRD_STYLE_COLOR.SALE_START_AT`·`SALE_END_AT` (NULL이면 이 값, PC-126 A). 이 시각에 스케줄러가 판매 상태를 판매 준비 → 판매 중으로 바꾸고, 처음이면 `FIRST_SALE_STARTED_AT`을 기록한다 (컬럼 검토 PC-45 A).'),
  ('SALE_END_AT','판매 종료 일시','Sale End At',TS,'Y','','','지나도 판매 상태는 바꾸지 않는다. 구매 가능 여부는 기간으로 계산해 “판매 종료”로 표시하고, 상품 페이지·리뷰·검색은 유지한다 (PC-45 A).'),
  ('DISPLAY_START_AT','상품 페이지 공개 시작 일시','Product Page Display Start At',TS,'Y','','','발매 전 “Coming Soon” 공개. NULL이면 판매 시작 일시와 같다. 컬러별 공개 예외는 `PRD_STYLE_COLOR.DISPLAY_START_AT`·`DISPLAY_END_AT`·`DISPLAY_YN` (PC-127 A). 상세 URL 접근 제어 기준이고, 메뉴·기획전 편성은 전시 도메인 (PC-43 A).'),
  ('FIRST_DISPLAYED_AT','최초 공개 일시','First Displayed At',TS,'Y','','','공개 시작 배치가 이 스타일의 모든 표시 유형 첫 버전 행(고시, 상세 문구, 상품명 등)을 커밋한 시각. 그 트랜잭션에서 게시 시각으로 한 번만 쓰고 바꾸지 않는다. 게시 시각은 대상 행을 잠그고 검증을 마친 뒤 한 번 읽은 값이고, 같은 트랜잭션의 첫 버전 행 시작·고지 시작에 같은 값을 쓴다(문마다 `NOW(6)`를 부르지 않음, PC-306 A). 다른 트랜잭션은 커밋된 뒤에야 이 값을 보므로 공개는 커밋 뒤에 열린다. 같은 트랜잭션에서 첫 공개 조건이 되는 컬러(승인, 노출 Y, 공개 기간 안)의 최초 공개 일시·첫 버전도 같은 게시 '
                                                                     '시각으로 쓴다 (PC-308 A). 고객 화면·예약·주문은 공개 일정(`DISPLAY_START_AT`)이 됐고 이 값이 NOT NULL일 때만 연다. 배치가 늦으면 실제 공개도 '
                                                                     '늦어진다. 예: 공개 예정 12-10 10:00, 배치 커밋 10:05이면 10:05까지 공개 전이고 첫 버전 시작도 10:05 (PC-304 A, PC-300 A의 "공개 시각"을 게시 시각으로).'),
  yn('PC_EXPOSURE_YN','PC 노출 여부','PC Exposure Flag','Y','상품 결정 35 A(재선택). 가격·혜택은 모든 채널 공통.'),
  yn('MOBILE_WEB_EXPOSURE_YN','모바일 웹 노출 여부','Mobile Web Exposure Flag','Y',''),
  yn('APP_EXPOSURE_YN','앱 노출 여부','App Exposure Flag','Y',''),
 ]),
 ('관리', [  # PC-100 A: 담당과 동시 수정 감지를 합침
  ('RESPONSIBLE_MD_ADMIN_USER_ID','담당 MD 관리자 식별 번호','Responsible MD Administrator Identifier',ID,'Y','',f'FK → {ADM}','책임자 표시용. 수정 권한은 관리자 담당 범위로 판단 (상품 결정 41 C). 범위 밖 MD 지정은 애플리케이션이 막는다. 이름은 역할 + 관리자 PK 이름이고, 관리자 PK 이름이 정해지면 뒷부분을 맞춘다 (컬럼 검토 PC-2 A).'),
  ('ROW_VERSION_NO','스타일 행 수정 버전 번호','Style Row Version Number','BIGINT','N','0','CK (>= 0)','MD, 검수자, 가격 배치가 같은 스타일 행을 동시에 고칠 때 덮어쓰기를 막는다. 콘텐츠 테이블(PC-102 A)과 판매 상세 테이블(PC-296 A)은 자기 행 버전을 따로 둔다. 판매 조건만 고칠 때는 이 버전을 올리지 않는다. 수정할 때 `WHERE ROW_VERSION_NO = 읽은 값`으로 확인하고 1 올린다. 다른 테이블로 넓힐지는 공통 결정으로 따로 정한다 (컬럼 검토 PC-30 A).'),
 ]),

 ],
 check=['`CURRENT_SALE_PRICE_AMT <= LIST_PRICE_AMT` (PC-39 A, PC-5 A와 같은 규칙)', '`LOWEST_SALE_PRICE_AMT <= LIST_PRICE_AMT` (컬러 판매가는 스타일 전체 판매가보다 높을 수 있어 현재 판매가가 아니라 정가와 비교, PC-80 A로 PC-76 A의 CHECK 변경)', '`FIRST_REGISTRATION_APPROVED_AT` NOT NULL이면 `LIST_PRICE_AMT`, `CURRENT_SALE_PRICE_AMT`, `CURRENT_DISCOUNT_RT`, `LOWEST_SALE_PRICE_AMT`, `LOWEST_PRICE_DISCOUNT_RT` NOT NULL (PC-75 A, PC-59 A의 “판매 등록 단계이면”에서 변경. 판매 등록 단계로 바뀌는 순간에는 아직 가격 행이 없어 단계를 바꿀 수 없었다)', '`CURRENT_SALE_PRICE_AMT`와 `CURRENT_PRICE_HIST_ID`는 함께 NULL이거나 함께 NOT NULL. 최초 승인 뒤 가격 NOT NULL CHECK와 이어져 승인 뒤에는 근거 가격 행이 반드시 있다. FK에 `SET NULL`·`CASCADE`가 없어 CHECK에 쓸 수 있다 (PC-299 A)', '`MOD(LIST_PRICE_AMT, 10) = 0`, `MOD(CURRENT_SALE_PRICE_AMT, 10) = 0`, `MOD(NEXT_SALE_PRICE_AMT, 10) = 0`, `MOD(LOWEST_SALE_PRICE_AMT, 10) = 0` (10원 단위, PC-39 A, PC-76 A)', '`NEXT_SALE_PRICE_AMT`와 `NEXT_PRICE_APPLY_START_AT`은 함께 NULL이거나 함께 NOT NULL (PC-36 A)', '`FIRST_REGISTRATION_APPROVED_AT IS NULL`이면 `SALE_STATUS_CD = \'READY\'` (최초 승인 전 판매 불가, PC-25 A로 변경)', '`STYLE_STAGE_CD IN (\'PLANNING\', \'PRODUCTION\')`이면 `REGISTRATION_STATUS_CD = \'DRAFT\'`, `SALE_STATUS_CD = \'READY\'`, `FIRST_REGISTRATION_APPROVED_AT IS NULL` (PC-27 A)', '`STYLE_STAGE_CD = \'DROPPED\'`이면 `REGISTRATION_STATUS_CD IN (\'DRAFT\', \'INSPECTION_REQUESTED\', \'REJECTED\')`, `SALE_STATUS_CD = \'READY\'`, `FIRST_REGISTRATION_APPROVED_AT IS NULL` (PC-62 A)', '`FIRST_REGISTRATION_APPROVED_AT` NOT NULL이면 `REGISTRATION_STATUS_CD IN (\'APPROVED\', \'MODIFICATION_REQUESTED\')`, NULL이면 `REGISTRATION_STATUS_CD <> \'MODIFICATION_REQUESTED\'` (PC-27 A)', '`SALE_STATUS_CD IN (\'ON_SALE\', \'SUSPENDED\')`이면 `FIRST_SALE_STARTED_AT` NOT NULL (PC-28 A)', '`REGISTRATION_STATUS_CD = \'MODIFICATION_REQUESTED\'` ⇔ `PENDING_REVISION_JSON` NOT NULL (PC-25-1 B)', '`SALE_STATUS_CD = \'DISCONTINUED\'` ⇔ `DISCONTINUED_AT`, `DISCONTINUATION_REASON_CD` NOT NULL (PC-29 B)', '`STYLE_STAGE_CD = \'DROPPED\'` ⇔ `PRE_LAUNCH_DROPPED_AT`, `PRE_LAUNCH_DROP_REASON_CD` NOT NULL (PC-29 B)',
        '세 채널 노출 여부 중 하나 이상 Y (상품 결정 35)',
        '`SALE_START_AT <= SALE_END_AT`, `DISPLAY_START_AT <= SALE_START_AT` (PC-46 A)',
        '`STYLE_COMPOSITION_TYPE_CD = SINGLE`이면 `PIECE_QTY = 1`, 아니면 `PIECE_QTY >= 2` (PC-95 B). 두 컬럼 모두 NOT NULL이라 NULL로 통과하지 않는다'],
 idx=['IX `IX_PRD_STYLE_BRAND_ID`, `IX_PRD_STYLE_SEASON_ID`, `IX_PRD_STYLE_CATEGORY_ID`, `IX_PRD_STYLE_ORIGINAL_STYLE_ID` (FK)',
      'IX `IX_PRD_STYLE_CURRENT_PRICE_HIST_ID_STYLE_ID` (`CURRENT_PRICE_HIST_ID`, `STYLE_ID`) (현재가 복합 FK `FK_PRD_STYLE_CURRENT_PRICE_HIST_ID_STYLE_ID`의 인덱스, PC-266 A, PC-272 A)',
      'IX `IX_PRD_STYLE_RESPONSIBLE_MD_ADMIN_USER_ID` (FK, PC-272 A)', '목록 정렬 인덱스는 두지 않는다. 고객 목록은 검색 엔진, 관리자 목록 인덱스는 조회 패턴이 생기면 추가 (컬럼 검토 PC-12 B)'])

table(t='PRD_STYLE_CONTENT', ko='상품 스타일 상세 콘텐츠 (스타일과 1:1)', en='Product Style Detail Content (1:1 with Style)',
 desc=('스타일 1개당 1행. 상세 페이지·검색 색인이 읽는 콘텐츠: 상품정보제공고시·표시 정보, 상품 속성(필터), 상세 문구·검색 노출. 장바구니·주문이 매번 읽는 스타일 행에서 큰 JSON·문장을 빼려고 떼어 냈다 (컬럼 검토 PC-93 A, 지시 규칙 5 예외, 스타일 PK 공유). '
       '스타일 행을 만들 때 같은 트랜잭션에서 함께 만든다 (PC-104 A). 판매 중 상품의 수정안은 스타일 행의 `PENDING_REVISION_JSON`에 두고 승인되면 이 행에 반영한다 (PC-103 A). 이전 문구는 `PRD_DISPLAY_CONTENT_HIST`에 남긴다 (44 B).'),
 basis='컬럼 검토 PC-93~PC-104, 6 C, 7 C, 12 C, 13 B(M-4로 변경), 27 C(M-3으로 변경), 38 B(M-7로 변경), 40 B, 44 B, 46 B(M-2로 변경)', pk='스타일 PK 공유 (`STYLE_ID`가 PK 겸 FK, `AUTO_INCREMENT` 없음, PC-93 A)', cache='-',
 delete='스타일 행과 함께 (스타일을 물리 삭제할 수 있는 승인 전·참조 없는 경우에만 함께 지운다, 상품 결정 42 B)', part='없음', keep='-', ldel=False,
 cols=[
 ('식별', [
  fk('STYLE_ID','콘텐츠 대상 스타일 식별 번호','Style Identifier','PRD_STYLE',extra='PK',desc='스타일 PK를 그대로 PK로 쓴다. 스타일 1개당 1행이 구조로 보장된다 (PC-93 A, PC-104 A).'),
 ]),
 ('상품정보제공고시·표시 정보', [
  ('MANUFACTURER_NM','제조자 이름','Manufacturer Name','VARCHAR(67)','Y','','','판매 등록 전 필수 (애플리케이션 검증).'),
  ('IMPORTER_NM','수입자 이름','Importer Name','VARCHAR(67)','Y','','','고시 (1)~(4) “수입품의 경우 수입자를 함께 표기”. 제조국에 `KR`이 아닌 나라가 있으면 필수 (애플리케이션 검사, 법률 검토 L14 B).'),
  ('MANUFACTURING_COUNTRY_JSON','제조국 목록 (ISO 3166-1 alpha-2)','Manufacturing Country List JSON','JSON','Y','','','예: `["CN","VN"]`. 생산 차수마다 제조국이 다를 수 있어 목록으로 두고 화면에는 “중국, 베트남 (입고 시기에 따라 다름)”처럼 표시 (대외무역법 33조④1호 오인 표시 금지, 법률 검토 L13 B). 값은 공통코드 `COUNTRY`(소유 `SYS`, 파일 적재, 컬럼 검토 PC-15 A). 코드 검사는 애플리케이션. 판매 등록 전 필수.'),
  ('EARLIEST_STOCK_MANUFACTURED_YM','보유 재고 중 가장 빠른 제조연월 캐시','Earliest Stock Manufactured Year-Month Cache','VARCHAR(6)','Y','','CK (YYYYMM)','고시 (1) 의류 “제조연월”을 고시 Ⅱ-4 가(보유한 동일 상품 중 가장 빠른 날짜) 방식으로 표시. 창고 배치 `SCM_MANUFACTURED_YM_CALC`(배치 BT-53 A)가 선반 수량 1 이상인 로트(출고 중지·불량 제외)의 가장 빠른 제조연월로 계산하고, 미상 로트가 남으면 늦은 값으로 바꾸지 않는다 (법률 검토 L15 B, 창고 WC-131 A·WC-187 A). 값이 바뀌면 같은 트랜잭션에서 고시 표시 내용을 사유 원천 값 변경으로 교체한다(PC-265 A 순서, 잠금 SKU(ID 순) → 스타일, PC-342 A).'),
  ('ITEM_NOTICE_JSON','고시 항목 값','Product Information Notice Item JSON','JSON','Y','','','품목군(관리 분류)별 항목. 소재는 원단, 세탁 방법은 세탁 기호에서 만들 수 있다 (상품 결정 7 C).'),
  ('CARE_SYMBOL_JSON','세탁·취급 표시 기호 목록','Care Label Symbol List JSON','JSON','Y','','','세탁 기호 코드 배열, 배열 순서가 표시 순서. 코드는 공통코드 `CARE_SYMBOL` (컬럼 검토 M-2 B, 상품 결정 46 B 변경). 판매 등록 전 필수.'),
  ('SIZE_MEASUREMENT_JSON','사이즈별 실측 (cm)','Size Measurement JSON','JSON','Y','','','예: `{"M":{"TOTAL_LENGTH":70,"CHEST_WIDTH":56},…}`. 키는 사이즈 코드와 측정 부위 코드 (공통코드 `MEASUREMENT_PART`). 사이즈 추천은 회원 체형과 이 값으로 화면에서 계산 (컬럼 검토 M-4 B·M-13 B, 상품 결정 13 B·51 B 변경). 세트는 맨 바깥 키를 구성품 순번(원단 `PIECE_SN`)으로 둔다. 예: `{"1":{"M":{…}},"2":{"M":{…}}}` (PC-96 A).'),
  ('CERTIFICATION_TYPE_CD','안전 인증 유형 코드','Safety Certification Type Code','VARCHAR(30)','Y','','CK (값 목록)','인증 대상이 아니면 NULL. 인증은 스타일당 1개 (컬럼 검토 M-3 B, 상품 결정 27 C 변경).'),
  ('CERTIFICATION_NO','안전 인증 번호','Safety Certification Number','VARCHAR(50)','Y','','',''),
  ('CERTIFICATION_VALID_END_DT','안전 인증 유효 종료 일자','Safety Certification Valid End Date','DATE','Y','','','공급자적합성확인처럼 기간이 없으면 NULL.'),
 ]),
 ('상품 속성 (필터)', [
  ('FIT_CD','핏 코드','Fit Code','VARCHAR(30)','Y','','CK (값 목록)','회원 선호 핏과 같은 공통코드 그룹 `FIT` (상품 결정 6 C).'),
  ('STYLE_MOOD_CD','주 스타일 무드 코드','Primary Style Mood Code','VARCHAR(30)','Y','','CK (값 목록), CK (테이블 수준)','회원 선호 스타일 무드와 같은 공통코드 그룹 `STYLE_MOOD`(회원·상품 공용, 6개, PC-99 A). NULL이면 추천·필터에서 브랜드 기본 무드(`PRD_BRAND.DEFAULT_STYLE_MOOD_CD`)를 쓰고, 값이 있으면 스타일 값만 쓴다 (PC-98 A). 2026-11-25 사용자 선택 C(브랜드 기본값 + 스타일별 값)의 스타일 쪽이다 (PC-97 B).'),
  ('SECONDARY_STYLE_MOOD_CD','보조 스타일 무드 코드','Secondary Style Mood Code','VARCHAR(30)','Y','','CK (값 목록), CK (테이블 수준)','클래식이면서 오피스처럼 겹치는 상품의 둘째 무드 (PC-97 B). 주 무드가 있을 때만 두고 주 무드와 같으면 안 된다.'),
  ('THICKNESS_CD','두께감 코드','Thickness Code','VARCHAR(10)','Y','','CK (값 목록)',''),
  ('STRETCH_CD','신축성 코드','Stretch Code','VARCHAR(10)','Y','','CK (값 목록)',''),
  ('SHEERNESS_CD','비침 코드','Sheerness Code','VARCHAR(10)','Y','','CK (값 목록)',''),
  ('LINING_CD','안감 코드','Lining Code','VARCHAR(10)','Y','','CK (값 목록)',''),
  yn('SPRING_FALL_WEARING_YN','봄·가을 착용 여부','Spring and Fall Wearing Flag','N','계절별 Y/N로 여러 계절을 함께 표시한다 (컬럼 검토 PC-6 B). 셋 다 Y면 사계절.'),
  yn('SUMMER_WEARING_YN','여름 착용 여부','Summer Wearing Flag','N',''),
  yn('WINTER_WEARING_YN','겨울 착용 여부','Winter Wearing Flag','N',''),
  ('DETAIL_ATTRIBUTE_JSON','상세 표시 속성 (복종별)','Detail Attribute JSON','JSON','Y','','','넥라인, 포켓 수, 단추 종류 등. 값 목록 검증은 애플리케이션 (상품 결정 6 C).'),
 ]),
 ('상세 문구·검색 노출', [
  ('SUMMARY_DESC','상품 요약 설명','Style Summary Description','VARCHAR(334)','Y','','','상품 결정 12 C.'),
  ('DESIGNER_NOTE_CN','디자이너 노트','Designer Note Content','VARCHAR(667)','Y','','',''),
  ('STYLING_TIP_CN','스타일링 팁','Styling Tip Content','VARCHAR(667)','Y','','',''),
  ('STORY_JSON','상세 이야기 콘텐츠','Product Story Content JSON','JSON','Y','','',
   '상세 쪽 편집 구간(구현 IM-439 B: KEY POINT, 소개, STYLE INFO, FIT GUIDE, DETAIL POINT, ABOUT PRODUCTION, 주의사항)의 MD 문구. 키 `keyPoints`[{`type`, `title`, `text`}], `intro`{`title`, `body`}, `styleInfo`[품번], `fitGuide`{`options`[{`key`, `label`, `note`, `imageUrl`}], `current`}, `detailPoints`[{`mediaId`, `title`, `text`}], `production`{`mediaId`, `title`, `body`}, `notices`[문장]. '
   '미디어 ID·품번은 값 참조(같은 스타일의 미디어·보이는 스타일인지는 애플리케이션 검사). 고객 화면 글이라 영어 (컬럼 검토 PC-357 A, 구현 IM-438 A).'),
  ('TAG_JSON','상품 태그 목록','Style Tag List JSON','JSON','Y','','','태그 이름 배열 (`#` 없이). 태그 검색·모아 보기는 검색 엔진, 표기 통일은 관리 화면 자동 완성 (컬럼 검토 M-7 C, 상품 결정 38 B 변경).'),
  ('META_TITLE_NM','검색 노출 제목 (덮어쓰기)','Meta Title Override','VARCHAR(67)','Y','','','NULL이면 상품명으로 자동 생성 (상품 결정 40 B).'),
  ('META_DESC','검색 노출 설명 (덮어쓰기)','Meta Description Override','VARCHAR(167)','Y','','','NULL이면 요약 설명으로 자동 생성.'),
 ]),
 ('관리', [
  ('ROW_VERSION_NO','콘텐츠 행 수정 버전 번호','Style Content Row Version Number','BIGINT','N','0','CK (>= 0)','MD·검수자가 콘텐츠를 동시에 고칠 때 덮어쓰기를 막는다. 수정할 때 `WHERE ROW_VERSION_NO = 읽은 값`으로 확인하고 1 올린다. 스타일 행 버전과 따로라 가격 배치와 부딪히지 않는다 (PC-102 A).'),
 ]),
 ],
 check=['`CERTIFICATION_TYPE_CD`와 `CERTIFICATION_NO`는 함께 NULL이거나 함께 NOT NULL',
        '`SECONDARY_STYLE_MOOD_CD` NOT NULL이면 `STYLE_MOOD_CD IS NOT NULL AND SECONDARY_STYLE_MOOD_CD <> STYLE_MOOD_CD` (PC-97 B). 보조 무드가 NULL이면 통과'])

table(t='PRD_STYLE_SALE_DETAIL', ko='상품 스타일 판매 상세 (스타일과 1:1)', en='Product Style Sale Detail (1:1 with Style)',
 desc=('스타일 1개당 1행. 장바구니·주문이 읽는 판매 조건(구매 대상·한도, 혜택 제외, 청약철회 제한 고지, 배송 조건)과 집계 배치가 고치는 판매·고객 반응 캐시를 둔다. 스타일 행이 업무 65개로 무거워 상품 식별·상태·가격·판매 기간과 떼어 냈다 (컬럼 검토 PC-294 A, 지시 규칙 5 예외, 스타일 PK 공유). '
       '장바구니·주문은 스타일 행과 이 행을 PK로 함께 읽는다(PC-93 A의 “주문이 읽는 행은 스타일 하나”를 바꿈). 스타일 행을 만드는 트랜잭션에서 콘텐츠 행과 함께 만들고, 모든 스타일에 1행이 있는지는 애플리케이션 검사 + 매일 검증 배치로 지킨다(MySQL은 1:1 필수를 강제하지 못함, PC-297 A). '
       '판매 중 상품의 수정안이 이 행의 컬럼을 바꾸면 스타일 행의 `PRD_STYLE.PENDING_REVISION_JSON`에 두고 승인 트랜잭션에서 이 행에도 반영한다 (PC-103 A, PC-294 A).'),
 basis='컬럼 검토 PC-294~PC-297 (옮긴 컬럼의 근거: 6 C, 8 B, 29 C(M-6으로 변경), 30 B, 33 B, 34 B, 39 D, PC-1 B, PC-149 B, PC-220 A)', pk='스타일 PK 공유 (`STYLE_ID`가 PK 겸 FK, `AUTO_INCREMENT` 없음, PC-294 A)', cache='-',
 delete='스타일 행과 함께 (스타일을 물리 삭제할 수 있는 승인 전·참조 없는 경우에 스타일 행보다 먼저 지운다, 상품 결정 42 B, PC-297 A)', part='없음', keep='-', ldel=False,
 cols=[
 ('식별', [
  fk('STYLE_ID','판매 상세 대상 스타일 식별 번호','Style Identifier','PRD_STYLE',extra='PK',desc='스타일 PK를 그대로 PK로 쓴다. 스타일 1개당 최대 1행이 구조로 보장되고, 반드시 1행이 있는지는 애플리케이션 검사 + 매일 검증 배치 (PC-294 A, PC-297 A).'),
 ]),
 ('구매 조건·혜택 제외', [
  ('PURCHASE_TARGET_CD','구매 대상 코드','Purchase Target Code','VARCHAR(20)','N',"'ALL'",'CK (값 목록)','상품 결정 30 B. 임직원 전용은 일반 목록에서 이 값으로 거른다.'),
  ('MIN_PURCHASE_GRADE_CD','구매 가능 최소 회원 등급 코드','Minimum Purchase Grade Code','VARCHAR(30)','Y','','','`MBR_GRADE.GRADE_CD` 문자열. 비교할 때 현재 적용 버전의 등급 서열을 조회한다. FK가 없어 코드 존재는 애플리케이션이 검사 (컬럼 검토 PC-1 B, 상품 결정 30 B의 “최소 등급 FK” 변경: `MBR_GRADE`가 적용 기간별 버전 행이라).'),
  ('PER_ORDER_LIMIT_QTY','1회 주문 구매 한도 수량','Per-Order Purchase Limit Quantity','INT','Y','','CK (>= 1)','NULL이면 제한 없음. 스타일 단위 (컬럼 검토 M-6 B, 상품 결정 29 C 변경). 사이즈별로 더 낮은 한도는 `PRD_SKU.PER_ORDER_LIMIT_QTY` (PC-143 A).'),
  ('DAILY_LIMIT_QTY','1인 1일 구매 한도 수량','Per-Member Daily Purchase Limit Quantity','INT','Y','','CK (>= 1)','검사는 주문 도메인.'),
  ('PER_MEMBER_TOTAL_LIMIT_QTY','1인 누적 구매 한도 수량','Per-Member Total Purchase Limit Quantity','INT','Y','','CK (>= 1)','판매 기간 전체 누적. 회원 전용 상품만 (테이블 CHECK).'),
  yn('COUPON_EXCLUDED_YN','쿠폰 적용 제외 여부','Coupon Excluded Flag','N','Y면 어떤 쿠폰 설정보다 우선한다 (상품 결정 31 C).'),
  yn('POINT_USE_EXCLUDED_YN','적립금 사용 제외 여부','Point Use Excluded Flag','N',''),
  yn('POINT_EARN_EXCLUDED_YN','적립금 적립 제외 여부','Point Earn Excluded Flag','N',''),
  yn('EMPLOYEE_DISCOUNT_EXCLUDED_YN','임직원 할인 제외 여부','Employee Discount Excluded Flag','N','Y면 `MBR_EMPLOYEE_ANNUAL_DISCOUNT_LIMIT` 계산에서도 뺀다.'),
  yn('GRADE_DISCOUNT_EXCLUDED_YN','등급 할인 제외 여부','Grade Discount Excluded Flag','N',''),
 ]),
 ('청약철회 제한', [
  ('WITHDRAWAL_RESTRICTION_CD','청약철회 제한 사유 코드','Withdrawal Restriction Reason Code','VARCHAR(30)','N',"'NONE'",'CK (값 목록)','전자상거래법 17조 2항 사유 (상품 결정 33 B). 주문 때 스냅샷.'),
  ('WITHDRAWAL_RESTRICTION_NOTICE_CN','청약철회 제한 고지 문구','Withdrawal Restriction Notice Content','VARCHAR(334)','Y','','','17조 6항 사전 고지. 바뀌면 이전 문구는 `PRD_DISPLAY_CONTENT_HIST` (44 B).'),
 ]),
 ('배송', [
  ('DELIVERY_TYPE_CD','배송 유형 코드','Delivery Type Code','VARCHAR(20)','N',"'NORMAL'",'CK (값 목록)','상품 결정 34 B.'),
  yn('BUNDLE_DELIVERY_YN','묶음 배송 가능 여부','Bundle Delivery Allowed Flag','Y','N이면 출고 때 다른 상품·주문과 한 박스로 묶지 않는다(일반 배송이어도 N 가능, 예: 유리병 향수). 단독 배송(`SEPARATE`)이면 N이어야 한다(CHECK). 관리자 화면은 단독 배송을 고르면 이 값을 N으로 함께 저장한다 (PC-298 A).'),
  ('BOX_SIZE_CD','박스 규격 코드','Box Size Code','VARCHAR(20)','Y','','CK (값 목록)','실측 무게·치수는 창고 도메인. 사이즈별 예외는 `PRD_SKU.BOX_SIZE_CD` (NULL이면 이 값, PC-149 B).'),
 ]),
 ('판매·고객 반응 캐시', [
  ('RECENT_7_DAY_SALES_QTY','최근 7일 판매 수량 캐시','Recent 7-Day Sales Quantity Cache','INT','N','0','CK (>= 0)','`PRD_SALES_DAILY_STAT`에서 배치 계산 (상품 결정 39 D).'),
  ('RECENT_30_DAY_SALES_QTY','최근 30일 판매 수량 캐시','Recent 30-Day Sales Quantity Cache','INT','N','0','CK (>= 0)',''),
  ('REVIEW_CNT','리뷰 수 캐시','Review Count Cache','INT','N','0','CK (>= 0)','리뷰 도메인 원천, 배치 갱신 (상품 결정 53 B). '
   '리뷰 세대 묶음(리뷰 `REVIEW_GROUP_STYLE_ID`, 캐리오버 첫 세대 스타일 ID) 기준 합산이라 묶음 안 스타일은 같은 값. 집계 대상은 게시 리뷰와 신고 누적 자동 숨김(리뷰 PM-133 A). 리뷰 배치 `PRM_REVIEW_AGGREGATE`(10분, DB 배치)가 바뀐 묶음만 다시 집계하고 행 버전은 올리지 않는다 (리뷰 PM-131 A·PM-132 A, PC-296 A, PC-331 A).'),
  ('REVIEW_AVERAGE_RATING_VAL','리뷰 평균 평점 캐시','Review Average Rating Cache','DECIMAL(2,1)','Y','','CK (1.0~5.0)','리뷰가 없으면 NULL. 리뷰 수와 같은 세대 묶음 합산·집계 대상·배치 (PC-331 A).'),
  ('SIZE_FEEDBACK_SMALL_CNT','사이즈 체감 “작아요” 수','Size Feedback Small Count','INT','N','0','CK (>= 0)','리뷰의 사이즈 체감(필수 항목, 회원 24-11) 수. 리뷰 수와 같은 세대 묶음 합산·집계 대상·배치 (PC-331 A).'),
  ('SIZE_FEEDBACK_TRUE_CNT','사이즈 체감 “정사이즈” 수','Size Feedback True-to-Size Count','INT','N','0','CK (>= 0)','“작아요” 수와 같음 (PC-331 A).'),
  ('SIZE_FEEDBACK_LARGE_CNT','사이즈 체감 “커요” 수','Size Feedback Large Count','INT','N','0','CK (>= 0)','“작아요” 수와 같음 (PC-331 A).'),
  ('REVIEW_CACHE_UPDATED_AT','리뷰 캐시 갱신 일시','Review Cache Updated At',TS,'Y','','','리뷰 캐시 5개(리뷰 수, 평균 평점, 사이즈 체감 3개)를 마지막으로 고친 시각. 리뷰 배치 `PRM_REVIEW_AGGREGATE`만 쓴다. 한 번도 집계하지 않았으면 NULL (PC-332 A).'),
  ('VIEW_CNT','조회수 캐시 (외부 분석 도구)','View Count Cache','BIGINT','N','0','CK (>= 0)','외부 도구에서 일 배치로 받는다 (선행 결정 12).'),
  ('CACHE_UPDATED_AT','캐시 컬럼 갱신 일시','Cache Updated At',TS,'Y','','','판매 수량·조회수 캐시 배치의 마지막 실행. 리뷰 캐시는 `REVIEW_CACHE_UPDATED_AT` (PC-332 A).'),
 ]),
 ('관리', [
  ('ROW_VERSION_NO','판매 상세 행 수정 버전 번호','Style Sale Detail Row Version Number','BIGINT','N','0','CK (>= 0)','관리자가 판매 조건(구매 조건·혜택 제외, 청약철회 제한, 배송)을 동시에 고칠 때 덮어쓰기를 막는다. 수정할 때 `WHERE ROW_VERSION_NO = 읽은 값`으로 확인하고 1 올린다. 집계 배치는 판매·고객 반응 캐시 컬럼만 고치고 올리지 않는다 (SKU PC-145 방식). 스타일·콘텐츠 행 버전과 따로다 (PC-296 A).'),
 ]),
 ],
 check=['`PURCHASE_TARGET_CD = \'GRADE_OR_ABOVE\'` ⇔ `MIN_PURCHASE_GRADE_CD` NOT NULL',
        '`WITHDRAWAL_RESTRICTION_CD <> \'NONE\'`이면 고지 문구 NOT NULL',
        '`PER_MEMBER_TOTAL_LIMIT_QTY` NOT NULL이면 `PURCHASE_TARGET_CD <> \'ALL\'` (1인 누적 한도는 회원 전용, 상품 결정 29)',
        '`DELIVERY_TYPE_CD <> \'SEPARATE\' OR BUNDLE_DELIVERY_YN = \'N\'` (단독 배송이면 묶음 불가, 일반 배송은 Y·N 모두 허용. 두 컬럼 모두 NOT NULL이라 NULL로 통과하지 않는다, PC-298 A)'])

table(t='PRD_STYLE_COLOR', ko='상품 스타일 컬러', en='Product Style Color',
 desc='스타일 × 컬러. 컬러별 사진·판매 상태·착용 정보의 단위이고, 회원 위시리스트·최근 본 상품이 이 행을 참조한다 (상품 결정 1 B). '
      '판매·공개 일정은 스타일이 기본이고 컬러는 예외만 가진다(NULL이면 스타일을 따름, PC-126 A, PC-127 A, 상품 결정 28 B·PC-43 A 변경). 구매 가능 여부는 스타일 기간 ∩ 컬러 기간 ∩ 컬러 공개로 판단한다. '
      '예: 울 니트 블랙은 12-01 10시, 네이비는 원단 입고가 늦어 12-05 10시에 열고, 기간 한정 크림은 12-31 23:59에 닫는다.',
 basis='1 B, 9 B, 21 D, 26 B, 28 B(PC-126 A로 변경), 53 B, PC-126~PC-136', pk='대리 PK `AUTO_INCREMENT`', cache='-', delete='상태 코드로 처리 (단종, 단종 일시·사유를 함께 기록, PC-129 A). 단종 때 위시리스트 행 물리 삭제 (상품 결정 42 세부 B)', part='없음', keep='-', ldel=False,
 cols=[
 ('식별', [
  ('STYLE_COLOR_ID','상품 스타일 컬러 고유 식별 번호','Product Style Color Unique Identifier',ID,'N','','PK, UK2','회원 도메인 FK 대상 (`MBR_WISHLIST_ITEM`, `MBR_RECENTLY_VIEWED_ITEM`). '
   'UK2 (`STYLE_ID`, `STYLE_COLOR_ID`)는 가격 이력·미디어·표시 내용 이력이 같은 스타일의 컬러만 가리키게 하는 복합 FK의 대상 (PC-266 A).'),
  fk('STYLE_ID','스타일 식별 번호','Style Identifier','PRD_STYLE',extra='UK1, UK2'),
  fk('COLOR_ID','컬러 식별 번호','Color Identifier','PRD_COLOR',extra='UK1'),
  ('COLOR_DISPLAY_NM','컬러 화면 표시 이름','Color Display Name','VARCHAR(34)','N','','','예: 차콜 멜란지. 리뷰 스냅샷의 컬러명 (선행 결정 17).'),
 ]),
 ('상태', [
  ('SALE_STATUS_CD','컬러 판매 상태 코드','Color Sale Status Code','VARCHAR(20)','N',"'READY'",'CK (값 목록)','상위(스타일)가 중지면 판매하지 않는다. 컬러 판매 시작 일시(`SALE_START_AT`)가 있으면 그 시각에 스케줄러가 판매 준비 → 판매 중으로 바꾸고, 판매 종료 뒤에도 상태는 그대로 둔다 (스타일 PC-45 A와 같은 규칙, PC-126 A).'),
  ('FIRST_APPROVED_AT','컬러 최초 승인 일시','Color First Approved At',TS,'Y','','','이 컬러의 사진·표시명 검수를 처음 승인한 시각. 스타일 최초 승인 때 함께 등록된 컬러는 같은 시각을 넣고, 판매 중인 스타일에 나중에 더한 컬러는 그 컬러 검수 승인 때 넣는다. '
   'NULL이면 판매 상태는 판매 준비만 가능하고(CHECK), 공개·예약·판매 판단에서 뺀다(애플리케이션, PC-61 A 보완). 승인·반려 이력과 반려 사유는 `SYS_STATUS_HIST` (M-5 C). '
   '예: 판매 중인 울 니트에 01-05 버건디를 더하면 승인 전까지 01-10 예약 시작이 되어도 열리지 않는다 (PC-135 A).'),
  ('SALE_STATUS_CHANGED_AT','컬러 판매 상태 변경 일시','Color Sale Status Changed At',TS,'N','','','등록 때와 이 컬러의 `SALE_STATUS_CD`가 바뀔 때마다 기록한다. 상위 스타일 상태가 바뀌어도 바꾸지 않는다. 전이 이력과 사유의 원본은 `SYS_STATUS_HIST`이고 이 값은 판매 중지 목록 정렬·필터용 캐시다 (PC-27 A, PC-128 A). '
   '예: 12-10 10시 판매 중지 뒤 11시에 표시명을 고쳐도 10시가 남는다.'),
  ('FIRST_SALE_STARTED_AT','컬러 최초 판매 개시 일시 (컬러 출시일)','Color First Sale Started At',TS,'Y','','','이 컬러가 처음 판매 중이 된 시각. 한 번만 쓰고, 사전 예약으로 앞당기지 않는다(스타일 PC-28 A와 같음). 컬러별 출시 후 N일 판매율과 리오더 판단에 쓴다. '
   '예: 스타일 출시일은 12-01이고 네이비는 12-05 (PC-128 A).'),
  ('DISCONTINUED_AT','컬러 단종 일시','Color Discontinued At',TS,'Y','','','컬러 판매 상태가 단종일 때만 채운다(CHECK). 스타일은 계속 팔고 이 컬러만 단종하는 경우다 (PC-129 A).'),
  ('DISCONTINUATION_REASON_CD','컬러 단종 사유 코드','Color Discontinuation Reason Code','VARCHAR(30)','Y','','CK (값 목록)','컬러 판매 상태가 단종일 때만 채운다(CHECK). 값 목록은 스타일 `PRD_STYLE.DISCONTINUATION_REASON_CD`와 같은 그룹이고 값 목록 CK를 함께 고친다. '
   '후속 상품 대체(`REPLACED`)는 스타일끼리의 연결이라 컬러에는 쓸 수 없다(CHECK). 예: 크림은 원단 공급처의 색상 생산 중단으로 `MATERIAL_UNAVAILABLE` (PC-129 A).'),
 ]),
 ('판매 기간·공개', [
  ('SALE_START_AT','컬러 일반 판매 시작 일시','Color Sale Start At',TS,'Y','','','NULL이면 스타일 판매 시작 일시를 따른다. 스타일 판매 기간 안이어야 한다(테이블이 달라 애플리케이션 검사). 이 시각에 스케줄러가 컬러를 판매 중으로 바꾸고 처음이면 `FIRST_SALE_STARTED_AT`을 기록한다 (PC-126 A, 상품 결정 28 B 변경).'),
  ('SALE_END_AT','컬러 일반 판매 종료 일시','Color Sale End At',TS,'Y','','','NULL이면 스타일 판매 종료 일시를 따른다. 지나도 판매 상태는 바꾸지 않고 구매 가능 여부를 기간으로 계산한다. 상품 페이지·리뷰는 유지한다 (PC-126 A, PC-45 A).'),
  yn('DISPLAY_YN','컬러 공개 사용 여부','Color Display Flag','Y','N이면 이 컬러 옵션을 공개 일정과 상관없이 바로 숨긴다. 숨긴 동안 옵션이 보이지 않아 구매·예약도 할 수 없다. 기존 주문, 위시리스트, 리뷰의 컬러명은 그대로 보인다. '
     '예: 네이비 사진에 블랙 사진이 잘못 올라간 것을 발견하면 일정을 건드리지 않고 숨긴다. 숨김·복구는 판매 중지(`SUSPENDED`)와 다른 운영 행위라 상태 이력에 섞지 않는다 (PC-127 A).'),
  ('DISPLAY_START_AT','컬러 공개 시작 일시','Color Display Start At',TS,'Y','','','이 컬러 옵션과 컬러 사진을 보이기 시작하는 시각. NULL이면 스타일 공개 기준(`PRD_STYLE.DISPLAY_START_AT`)을 따른다. 사전 예약의 "예약 시작 ≥ 공개 시작" 비교는 이 값이 있으면 이 값으로 한다 (PC-61 A 보완, PC-127 A). 예: 네이비 티저 12-04 18시, 판매 12-05 10시.'),
  ('FIRST_DISPLAYED_AT','컬러 최초 공개 일시','Color First Displayed At',TS,'Y','','','공개 시작 배치가 이 컬러의 첫 버전 행(대표 이미지, 컬러 표시명, 출고 예정 고지 등)과 출고 예정 고지 시작 일시를 쓴 게시 시각(PC-306 A). 한 번만 쓰고 바꾸지 않는다. 배치는 공개 일정이 됐고 승인됐으며 공개 사용 여부(`DISPLAY_YN`)가 Y인 컬러만 처리한다. 숨긴 채 처음 공개되지 않은 컬러는 N → Y로 바꾸는 트랜잭션이 이 값, 첫 버전 행, 고지 시작을 같은 게시 시각으로 쓴다 (PC-305 A). 배치와 N → Y 전환은 같은 조건일 때만 쓴다: 스타일 최초 공개 일시 NOT NULL(커밋됨), 컬러 승인, 노출 Y, 게시 시각이 컬러 공개 기간 안(컬러 '
                                                                              '값이 NULL이면 스타일 기준). 스타일이 아직 공개 전이면 N → Y는 Y만 저장하고, 스타일 공개 배치가 같은 트랜잭션에서 조건이 되는 컬러의 첫 공개를 스타일과 같은 게시 시각으로 쓴다. 예: 스타일 공개 예정 10:00·배치 10:05, 10:01에 크림을 Y로 바꾸면 크림 최초 공개 일시는 10:05 (PC-308 A). 컬러 옵션은 공개 일정(컬러 → 스타일)이 됐고 스타일과 이 값이 모두 NOT NULL일 때만 보이고 예약·주문할 수 있다. 판매 중인 스타일에 나중에 더한 컬러도 같다 (PC-304 A).'),
  ('DISPLAY_END_AT','컬러 공개 종료 일시','Color Display End At',TS,'Y','','','이 시각부터 옵션 선택 화면에서 내린다. NULL이면 내리지 않는다. 과거 주문의 컬러명은 계속 조회된다. 예: 크림은 12-31 판매 종료 뒤 01-02 00시에 내린다 (PC-127 A).'),
  sort_sn('컬러', 'Color'),
  ('COLOR_SWATCH_HEX_VAL','스타일별 컬러칩 HEX 값','Style-specific Color Swatch Hex Value','VARCHAR(7)','Y','','CK (`#` + 16진수 6자리)','이 스타일에서만 컬러 마스터 HEX(`PRD_COLOR.COLOR_HEX_VAL`)와 다르게 보여 줄 때 넣는다. 컬러 필터는 마스터 코드를 그대로 쓴다. '
   '옵션 컬러칩 표시 순서: 컬러칩 이미지(`PRD_STYLE_MEDIA`의 유형 `SWATCH`) → 이 값 → 마스터 HEX. 예: 같은 네이비라도 워싱 데님 재킷은 `#3B4A6B` (PC-134 A).'),
 ]),
 ('예약 판매', [
  yn('PREORDER_YN','예약 판매 여부','Preorder Flag','N','컬러 단위 예약 판매 (컬럼 검토 PC-40 B). 예약 중인 컬러라도 재고가 있는 사이즈는 일반 판매로 처리한다 (주문 로직). 예약 한도는 상품에 두지 않고 재고 도메인에서 SKU별 “입고 예정 수량 − 예약 주문 수량”으로 계산한다 (PC-41 C). '
     '판매 시작 전 사전 예약: 스타일이 판매 준비 상태라도 최초 승인되었고 컬러도 최초 승인되었고(`FIRST_APPROVED_AT`, PC-135 A) 컬러가 예약 판매 기간 안이면 구매할 수 있다. 출시일(스타일·컬러의 `FIRST_SALE_STARTED_AT`)은 판매 시작 일시 기준으로 두어 사전 예약 때문에 앞당기지 않는다. '
     '예약 시작은 공개 시작(컬러 공개 시작이 있으면 그 값) 이후여야 한다 (테이블이 다르면 애플리케이션 검사, 컬럼 검토 PC-61 A, PC-127 A).'),
  ('PREORDER_START_AT','예약 판매 시작 일시','Preorder Start At',TS,'Y','','','판매 시작 일시보다 앞서도 된다 (발매 전 사전 예약, PC-46 A).'),
  ('PREORDER_END_AT','예약 판매 종료 일시','Preorder End At',TS,'Y','','','출고 예정일과의 순서는 제한하지 않는다 (순차 출고, PC-46 A).'),
  ('PREORDER_SUSPENDED_AT','신규 예약 접수 중지 일시','New Preorder Suspended At',TS,'Y','','','이미 받은 예약은 그대로 두고 새 예약만 막은 시각. 다시 열면 NULL. 예약 판매(`PREORDER_YN = Y`)일 때만 값을 둘 수 있다(CHECK). 주문 확정 때 중지 여부를 다시 검사한다. '
   '재고 있는 사이즈의 일반 판매는 계속한다. 고지한 예약 기간(시작·종료)은 바꾸지 않는다. 중지·재개 이력은 `SYS_STATUS_HIST`. 사이즈별 수량 부족은 재고 도메인 예약 한도(PC-41 C)가 맡는다 (PC-130 A). '
   '예: 12-08 납품 1주 지연 연락, 새 날짜 미정 → 중지, 기존 예약 85건 유지, 12-11 새 날짜 확정 뒤 출고 예정일을 고치고 재개.'),
  ('PREORDER_SUSPEND_REASON_CD','신규 예약 접수 중지 사유 코드','New Preorder Suspend Reason Code','VARCHAR(30)','Y','','CK (값 목록)','중지 일시와 함께 NULL이거나 함께 값이 있다(CHECK). 일반 판매까지 막는 판매 중지(`SUSPENDED`)의 사유는 `SYS_STATUS_HIST` (PC-29 B, PC-130 A).'),
  ('SHIPMENT_EXPECTED_DT','출고 예정 시작 일자','Shipment Expected Start Date','DATE','Y','','','전자상거래법 15조 1항 단서의 공급 시기 약정. 바꾸면 이전 값을 `PRD_DISPLAY_CONTENT_HIST`(유형 `SHIPMENT_SCHEDULE`)에 남긴다. 그 이력 행의 표시 시작은 `SHIPMENT_SCHEDULE_DISPLAY_START_AT`이다 (PC-131 A). 주문별 약속 출고일은 주문 스냅샷, 지연 통지(15조 2항)는 주문 도메인 (PC-42 B).'),
  ('SHIPMENT_EXPECTED_END_DT','출고 예정 마지막 일자','Shipment Expected End Date','DATE','Y','','','“12월 2주 차부터 순차 출고” 같은 범위 고지. NULL이거나 시작 일자와 같으면 하루 (PC-44 A).'),
  ('SHIPMENT_SCHEDULE_DISPLAY_START_AT','지금 출고 예정 고지 시작 일시','Current Shipment Schedule Display Start At',TS,'Y','','','지금 출고 예정 범위를 고객에게 보여 주기 시작한 시각. 출고 예정일은 공개 전에도 저장하고 이 값은 NULL로 둔다. 컬러 공개 일정이 되면 공개 시작 배치가 이 값, 표시 내용 이력 첫 행, 컬러 최초 공개 일시를 한 트랜잭션에서 게시 시각으로 쓰고(PC-304 A로 PC-300 A의 "배치 실행 시각이 아닌 공개 시각"을 바꿈), 공개 뒤에 바꾸면 바꾼 트랜잭션에서 쓴다 (PC-300 A, PC-131 A의 "처음 넣을 때 기록"을 바꿈). '
   '바꿀 때는 한 트랜잭션에서 표시 내용 이력의 진행 중 행(시작 = 이 값)을 지금 시각으로 끝내고 새 범위의 행(시작 = 지금)을 넣은 뒤 이 값을 지금 시각으로 바꾼다. 이 값은 진행 중 이력 행의 시작과 같다 (PC-194 A). 출고 예정 시작 일자에 값이 있으면 NOT NULL (CHECK). '
   '예: 12-18~12-20을 12-01 10시부터 보이다 12-11 15시에 12-26~12-28로 바꾸면 이력에 "12-01 10:00 ~ 12-11 15:00"이 남는다 (PC-131 A).'),
 ]),
 ('가격 캐시', [
  ('CURRENT_SALE_PRICE_AMT','컬러 현재 판매가 캐시 (원화)','Color Current Sale Price Cache Amount (KRW)',AMT,'Y','','CK (> 0, 10원 단위)','이 컬러에 실제 적용되는 판매가. 컬러 판매가 행이 있으면 그 값, 없으면 스타일 전체 판매가. 기획·생산 단계에서는 NULL. 주문 가격 = 이 값 + SKU 추가 금액 (컬럼 검토 PC-65 A). 컬러 판매가 행이 끝나면 스케줄러가 종료 시각에 그 시각의 스타일 전체 판매가로 바꾼다 (PC-119 A). 컬러 중 최저값은 `PRD_STYLE.LOWEST_SALE_PRICE_AMT`로 캐시한다 (PC-76 A).'),
  ('CURRENT_PRICE_HIST_ID','컬러 현재 적용 판매가 이력 식별 번호','Color Current Applied Price History Identifier',ID,'Y','','FK → `PRD_PRICE_HIST` (복합 FK (이 컬럼, `STYLE_ID`) → UK), IX','이 컬러에 지금 적용되는 판매가 행 (컬러 행 또는 스타일 전체 행). 컬러별 마크다운 차수(PC-37 B)를 이 행으로 읽는다. 컬러와 이력이 서로 참조해 DDL에서 이 FK는 두 테이블을 만든 뒤 추가한다 (PC-65 A). '
    '복합 FK `FK_PRD_STYLE_COLOR_CURRENT_PRICE_HIST_ID_STYLE_ID` (`CURRENT_PRICE_HIST_ID`, `STYLE_ID`) → 가격 이력 UK (`PRICE_HIST_ID`, `STYLE_ID`)로 다른 스타일의 가격 행을 막는다. '
    '근거 행이 이 컬러의 판매가 행이거나 스타일 전체 판매가 행인지, 반영됐는지, 금액이 캐시와 같은지는 캐시를 바꿀 때 대조하고 매일 검증 배치가 다시 본다 (PC-266 A). 현재 판매가와 함께 NULL이거나 함께 NOT NULL (CHECK, PC-299 A).'),
  ('NEXT_SALE_PRICE_AMT','컬러 다음 예약 판매가 캐시 (원화)','Color Next Reserved Sale Price Cache Amount (KRW)',AMT,'Y','','CK (> 0, 10원 단위)','철회되지 않았고 작성 중·결재 대기가 아닌 요청의 가장 가까운 미래 판매가 행의 판매가. 그 컬러 판매가 행이 없으면 스타일 전체 판매가 행을 본다. '
   '요청 완료, 승인, 철회, 반영, 종료 변경 때 스타일 캐시(`PRD_STYLE.NEXT_SALE_PRICE_AMT`)와 같은 트랜잭션에서 다시 계산한다 (PC-133 A, PC-63 A, PC-69 A). 예: 네이비 다음 특가 12-20 00:00부터 44,000원.'),
  ('NEXT_PRICE_APPLY_START_AT','컬러 다음 예약 적용 시작 일시 캐시','Color Next Reserved Price Apply Start At Cache',TS,'Y','','','예약이 없으면 NULL. 다음 예약 판매가와 함께 NULL이거나 함께 값이 있다 (CHECK, PC-133 A).'),
  ('PRICE_CACHE_UPDATED_AT','컬러 가격 캐시 갱신 일시','Color Price Cache Updated At',TS,'Y','','','현재 판매가·현재 적용 이력·다음 예약 캐시를 마지막으로 갱신한 트랜잭션의 시각. 적용 시작이나 종료 시각이 지났는데 이 값이 그보다 이르면 반영 지연으로 감시한다 (스타일 PC-82 A와 같음, PC-133 A). '
   '예: 네이비 특가가 12-08 00:00에 끝나야 하는데 09:00에도 39,000원이 보이면 이 값이 12-07 이전이라 잡힌다.'),
  ('COMPARE_BASE_PRICE_AMT','표시 비교 기준가 캐시 (원화)','Display Comparison Base Price Cache Amount (KRW)',AMT,'Y','','CK (> 0, 10원 단위)','고객 화면에 줄 그어 보이는 비교 가격. 이 컬러의 지금 표시 가격(현재 판매가 행, 2차부터는 즉시 할인이 걸려 있으면 그 정책)이 적용되기 시작한 시각 전 20일 동안 이 컬러에 적용된 판매가 중 최저가를 가격 이력(컬러 행과 스타일 전체 행)에서 계산한다. '
   '판매가 행을 반영할 때 가격 캐시와 같은 트랜잭션에서 계산하고(2차부터는 즉시 할인 캐시를 바꿀 때도), 표시 가격이 이 값보다 낮을 때만 줄 그은 가격과 할인율(1 − 표시 가격 ÷ 이 값)을 보인다. '
   '부당한 표시·광고 고시 3-나(1) 종전거래가격(최근 20일, 그사이 바뀌었으면 최저가)·3-라(4)(10) 비교 기준과 시점 명시 (PC-320 A). 판매 이력이 20일보다 짧으면 판매한 기간의 최저가, 이전 판매가 없으면(최초 가격) NULL. 특가가 끝나 가격이 오른 경우도 다시 계산해 그 특가가 비교 기준가가 되므로 할인 표시가 나오지 않는다. '
   '예: 니트 정가 159,000원, 12-07~12-14 특가 109,000원, 12-15부터 129,000원, 12-20 2차 마크다운 99,000원이면 이 값은 109,000원(9%)이고 정가 대비 37%로 보이지 않는다.'),
  ('COMPARE_BASE_FROM_AT','표시 비교 기간 시작 일시 캐시','Display Comparison Period From At Cache',TS,'Y','','','비교 기준가를 구한 20일 기간의 시작(지금 할인 시작 − 20일). 화면에 "○월 ○일 이전 20일 최저가 대비"로 기간 끝(이 값 + 20일)을 보인다(고시 3-라(10)). 비교 기준가와 함께 NULL이거나 함께 값이 있다 (CHECK, PC-320 A). 예: 2026-11-30 00:00.'),
 ]),
 ('즉시 할인 표시 캐시', [
  ('PROMOTION_SALE_PRICE_AMT','즉시 할인가 캐시 (원화)','Instant Promotion Sale Price Cache Amount (KRW)',AMT,'Y','','CK (> 0, 10원 단위)','프로모션 즉시 할인(조건 없는 할인, 유형 `INSTANT_DISCOUNT`)이 걸린 이 컬러의 표시 가격. 쿠폰·회원 조건 할인은 넣지 않는다 (프로모션 PM-23 B). 걸린 즉시 할인이 없으면 NULL. '
   '정책 시작·종료·대상 변경과 판매가 반영 때 스케줄러가 갱신하고, 조회식은 적용 종료 일시가 지났으면 이 값을 무시한다 (프로모션 PM-44 A). 현재 판매가보다 낮다 (CHECK). 주문 금액은 서버가 정책으로 다시 계산한다. 예: 코트 블랙 359,000원 → 287,200원 (PC-321 A).'),
  fk('PROMOTION_POLICY_ID','즉시 할인 적용 정책 식별 번호','Applied Instant Promotion Policy Identifier','PRM_DISCOUNT_POLICY',null='Y',extra='IX',desc='즉시 할인가의 근거 정책. 즉시 할인가와 함께 NULL이거나 함께 값이 있다 (CHECK). 겹치면 프로모션 판정 순서(배분 할인 금액 큰 것 → 종료 이른 것 → 번호 작은 것, 프로모션 PM-21 A)로 고른 하나. 부모가 2차라 FK 제약은 2차 (1차-6 A, PC-321 A).'),
  ('PROMOTION_APPLY_END_AT','즉시 할인 적용 종료 일시 캐시','Instant Promotion Apply End At Cache',TS,'Y','','','적용 정책의 종료 일시. 상품 조회식이 지금 시각과 비교해 지났으면 즉시 할인가를 무시하고 현재 판매가를 보인다. 종료 시각에 스케줄러가 즉시 할인 캐시를 비우고 비교 기준가를 다시 계산한다 (부당한 표시·광고 고시 3-라(8), 프로모션 PM-44 A, PC-321 A).'),
  ('PROMOTION_CACHE_UPDATED_AT','즉시 할인 캐시 갱신 일시','Instant Promotion Cache Updated At',TS,'Y','','','즉시 할인 캐시를 마지막으로 바꾼 트랜잭션의 시각. 정책 시작·종료 시각이 지났는데 이 값이 그보다 이르면 반영 지연으로 감시한다 (PC-321 A).'),
 ]),
 ('모델 착용 정보', [
  ('FITTING_MODEL_HEIGHT_CM_VAL','착용 모델 키 (cm)','Fitting Model Height in Centimeters','INT','Y','','CK (100~230)','모델 개인은 식별하지 않는다 (상품 결정 26 B).'),
  ('FITTING_MODEL_WEIGHT_KG_VAL','착용 모델 몸무게 (kg)','Fitting Model Weight in Kilograms','INT','Y','','CK (20~200)','신체 수치는 키·몸무게·착용 사이즈만 둔다 (컬럼 검토 PC-7 A).'),
  ('FITTING_SIZE_CD','모델 착용 사이즈 코드','Fitting Size Code','VARCHAR(20)','Y','','','스타일 관리 분류의 사이즈 체계 그룹 값.'),
 ]),
 ('판매·고객 반응 캐시', [
  ('RECENT_7_DAY_SALES_QTY','컬러 최근 7일 판매 수량 캐시','Color Recent 7 Day Sales Quantity Cache','INT','N','0','CK (>= 0)','SKU 일별 판매 집계(`PRD_SALES_DAILY_STAT`)를 컬러로 합친 값. 스타일 판매 캐시를 갱신하는 배치가 같은 트랜잭션에서 갱신하고, 갱신 시각은 `PRD_STYLE_SALE_DETAIL.CACHE_UPDATED_AT`을 함께 쓴다. '
   '판매가 많은 컬러를 상세의 첫 컬러로 보여 준다. 예: 블랙 140, 네이비 35, 크림 12 (PC-136 A).'),
  ('RECENT_30_DAY_SALES_QTY','컬러 최근 30일 판매 수량 캐시','Color Recent 30 Day Sales Quantity Cache','INT','N','0','CK (>= 0)','갱신 방식은 7일 캐시와 같다. 컬러별 리오더 판단에 쓴다 (PC-136 A).'),
  ('WISHLIST_CNT','찜 수 캐시','Wishlist Count Cache','INT','N','0','CK (>= 0)','`MBR_WISHLIST_ITEM`에서 배치 갱신 (상품 결정 53 B).'),
 ]),
 ('관리', [
  ('ROW_VERSION_NO','컬러 행 수정 버전 번호','Style Color Row Version Number','BIGINT','N','0','CK (>= 0)','관리자가 화면에서 고치는 컬럼끼리의 덮어쓰기를 막는다. 수정할 때 `WHERE ROW_VERSION_NO = 읽은 값`으로 확인하고 1 올린다. '
   '스케줄러·배치만 쓰는 컬럼은 바꿔도 올리지 않는다: 가격 캐시 그룹 전체(`CURRENT_SALE_PRICE_AMT`, `CURRENT_PRICE_HIST_ID`, `NEXT_SALE_PRICE_AMT`, `NEXT_PRICE_APPLY_START_AT`, `PRICE_CACHE_UPDATED_AT`), 판매·고객 반응 캐시 그룹 전체, 판매 시작 스케줄러의 판매 상태 전이(`SALE_STATUS_CD`, `SALE_STATUS_CHANGED_AT`, `FIRST_SALE_STARTED_AT`). '
   '스타일 행 버전(모든 변경이 올림, PC-102 A)과 규칙이 다르다. 예: MD 둘이 같은 컬러의 공개 시작과 예약 종료를 동시에 고치면 뒤 저장이 실패하지만, 그사이 특가 종료 반영은 실패를 만들지 않는다 (PC-132 B).'),
 ]),
 ],
 check=['`PREORDER_YN = \'Y\'`이면 예약 시작·종료 일시와 `SHIPMENT_EXPECTED_DT` NOT NULL',
        '`PREORDER_START_AT <= PREORDER_END_AT`, `SHIPMENT_EXPECTED_DT <= SHIPMENT_EXPECTED_END_DT` (PC-46 A)',
        '`SHIPMENT_EXPECTED_END_DT` NOT NULL이면 `SHIPMENT_EXPECTED_DT` NOT NULL',
        '`SHIPMENT_SCHEDULE_DISPLAY_START_AT` NOT NULL이면 `SHIPMENT_EXPECTED_DT` NOT NULL (고지 시작은 실제 공개 때 기록하므로 공개 전에는 예정일만 있고 고지 시작이 NULL일 수 있다. 공개됐는데 고지 시작이 빈 행은 매일 검증 배치, PC-300 A로 PC-131 A의 방향을 바꿈)',
        '`CURRENT_SALE_PRICE_AMT`와 `CURRENT_PRICE_HIST_ID`는 함께 NULL이거나 함께 NOT NULL (PC-299 A)',
        '`COMPARE_BASE_PRICE_AMT`와 `COMPARE_BASE_FROM_AT`는 함께 NULL이거나 함께 NOT NULL (PC-320 A)',
        '`PROMOTION_SALE_PRICE_AMT`와 `PROMOTION_POLICY_ID`는 함께 NULL이거나 함께 NOT NULL, NOT NULL이면 `CURRENT_SALE_PRICE_AMT IS NOT NULL AND PROMOTION_SALE_PRICE_AMT < CURRENT_SALE_PRICE_AMT` (PC-321 A)',
        '`SALE_START_AT <= SALE_END_AT`, `DISPLAY_START_AT <= DISPLAY_END_AT`, `DISPLAY_START_AT <= SALE_START_AT` (한쪽이 NULL이면 통과, PC-126 A, PC-127 A)',
        '`FIRST_APPROVED_AT` IS NULL이면 `SALE_STATUS_CD = \'READY\'` (PC-135 A)',
        '`SALE_STATUS_CD = \'DISCONTINUED\'` ⇔ `DISCONTINUED_AT` NOT NULL AND `DISCONTINUATION_REASON_CD` NOT NULL, `DISCONTINUATION_REASON_CD <> \'REPLACED\'` (NULL이면 통과, PC-129 A)',
        '`PREORDER_SUSPENDED_AT`과 `PREORDER_SUSPEND_REASON_CD`는 함께 NULL이거나 함께 NOT NULL, `PREORDER_SUSPENDED_AT` NOT NULL이면 `PREORDER_YN = \'Y\'` (PC-130 A)',
        '`NEXT_SALE_PRICE_AMT`와 `NEXT_PRICE_APPLY_START_AT`는 함께 NULL이거나 함께 NOT NULL (PC-133 A)',
        '스타일 판매 기간·공개 기준과의 비교는 테이블이 달라 애플리케이션이 검사한다 (PC-46 A, PC-126 A)'],
 idx=['UK `UK_PRD_STYLE_COLOR_STYLE_ID_COLOR_ID`', 'IX `IX_PRD_STYLE_COLOR_COLOR_ID` (FK)',
      'UK `UK_PRD_STYLE_COLOR_STYLE_ID_STYLE_COLOR_ID` (`STYLE_ID`, `STYLE_COLOR_ID`) (가격 이력·미디어·표시 내용 이력의 컬러 복합 FK가 가리키는 대상. 다른 스타일의 컬러를 막는다, PC-266 A)',
      'IX `IX_PRD_STYLE_COLOR_CURRENT_PRICE_HIST_ID_STYLE_ID` (`CURRENT_PRICE_HIST_ID`, `STYLE_ID`) (현재가 복합 FK `FK_PRD_STYLE_COLOR_CURRENT_PRICE_HIST_ID_STYLE_ID`의 인덱스, PC-266 A, PC-272 A)',
      'IX `IX_PRD_STYLE_COLOR_PROMOTION_POLICY_ID` (FK, 제약 2차, PC-321 A)'])

table(t='PRD_SKU', ko='상품 SKU (컬러 × 사이즈, 재고 단위)', en='Product SKU (Color by Size, Stock Unit)',
 desc='재고 단위. 실제 생산하는 조합만 만든다 (상품 결정 22 B). 사이즈가 없는 상품은 `FREE` (47 A). 판매 상품만 담는다. 사은품·포장재·부자재는 재고·창고(WMS) 도메인에 둔다 (컬럼 검토 M-12 C). '
      '판매·공개 일정, 신규 예약 중지, 출고 예정일은 스타일 → 컬러 → SKU 순으로 상위가 기본이고 SKU는 예외만 가진다(NULL이면 컬러를 따름, PC-139 A, PC-141 A, PC-142 A). '
      '예: 울 코트 블랙 XXL은 입고 뒤 사이즈표 검수가 끝나는 12-05 10시에 열고, 니트 네이비 L은 추가 생산분 납품 지연으로 신규 예약만 막는다.',
 basis='1 B, 2 C, 3 B, 8 B, 9 B, 22 B, 47 A, 52 C, PC-138~PC-150', pk='대리 PK `AUTO_INCREMENT`', cache='-', delete='상태 코드로 처리 (단종, 단종 일시·사유를 함께 기록, PC-138 A). 단종 때 재입고 알림 신청 물리 삭제 (상품 결정 42)', part='없음', keep='-', ldel=False,
 cols=[
 ('식별', [
  ('SKU_ID','상품 SKU 고유 식별 번호','Product SKU Unique Identifier',ID,'N','','PK',''),
  fk('STYLE_COLOR_ID','스타일 컬러 식별 번호','Style Color Identifier','PRD_STYLE_COLOR',extra='UK1'),
  ('SIZE_CD','사이즈 코드','Size Code','VARCHAR(20)','N','','UK1','관리 분류의 사이즈 체계 공통코드 그룹 값 (상품 결정 3 B). 그룹이 분류마다 달라 CHECK 대신 애플리케이션이 검증. '
   '고객에게 보이는 사이즈 표기(예: `L (66~77)`)는 사이즈 체계 값의 속성이라 공통코드 `ATTR`에 두고 SKU에 두지 않는다 (PC-151 A, 회원·공통코드 넘김).'),
  ('SKU_NO','SKU 코드 (품번-컬러-사이즈)','SKU Code','VARCHAR(40)','N','','UK','예: `MS26STS001-BK-L`. 재사용 금지.'),
  ('BARCODE_NO','GS1 바코드 (EAN-13)','GS1 Barcode (EAN-13)','VARCHAR(13)','Y','','UK, CK (숫자 13자리)','상품 결정 2 C. 업체 코드 발급 전에는 NULL.'),
  ('BARCODE_ASSIGNED_AT','SKU 바코드 배정 일시','SKU Barcode Assigned At',TS,'Y','','','이 SKU에 바코드 번호를 배정한 시각. 바코드 번호가 있으면 필수(CHECK). 협력사에 라벨 제작 파일을 다시 보낼 때 "이 시각 이후 배정분"을 고른다. '
   '실물 라벨 스캔 검증(결과, 일시, 입고 로트, 실패 수량)은 라벨이 입고 로트마다 다시 찍히므로 창고 입고 검수 줄 `SCM_RECEIPT_INSPECTION_LINE`의 라벨 확인 칸에 둔다 (PC-147 A, 창고 WC-157 A, PC-343 A). 예: XXL SKU는 11-20에 만들고 바코드는 11-27에 배정.'),
 ]),
 ('상태', [
  ('SALE_STATUS_CD','SKU 판매 상태 코드','SKU Sale Status Code','VARCHAR(20)','N',"'READY'",'CK (값 목록)','사이즈 단위 수동 판매 중지 (상품 결정 9 B). 상위(스타일, 컬러)가 중지면 판매하지 않는다. '
   'SKU 판매 시작 일시(`SALE_START_AT`)가 있으면 그 시각에 스케줄러가 판매 준비 → 판매 중으로 바꾸고, 판매 종료 뒤에도 상태는 그대로 둔다 (스타일 PC-45 A, 컬러 PC-126 A와 같은 규칙, PC-139 A).'),
  ('SALE_STATUS_CHANGED_AT','SKU 판매 상태 변경 일시','SKU Sale Status Changed At',TS,'N','','','등록 때와 이 SKU의 `SALE_STATUS_CD`가 바뀔 때마다 기록한다. 상위 스타일·컬러 상태가 바뀌어도 바꾸지 않는다. '
   '전이 이력과 판매 중지 사유의 원본은 `SYS_STATUS_HIST`이고 이 값은 판매 중지 목록 정렬·필터용 캐시다 (컬러 PC-128 A와 같음, PC-138 A). 예: 12-03 10시에 L을 판매 중지하고 11시에 정렬 순서를 고쳐도 10시가 남는다.'),
  ('FIRST_SALE_STARTED_AT','SKU 최초 판매 개시 일시 (사이즈 출시일)','SKU First Sale Started At',TS,'Y','','','이 SKU가 처음 판매 중이 된 시각. 한 번만 쓰고 사전 예약으로 앞당기지 않는다. 사이즈별 출시 후 N일 판매율과 리오더 판단의 기준이다 (PC-138 A). '
   '예: 니트 네이비 XXL은 원사 입고가 늦어 다른 사이즈보다 9일 늦은 09-10.'),
  ('DISCONTINUED_AT','SKU 단종 일시','SKU Discontinued At',TS,'Y','','','SKU 판매 상태가 단종일 때만 채운다(CHECK). 컬러는 계속 팔고 이 사이즈만 단종하는 경우다. 단종 때 재입고 알림 신청이 물리 삭제되므로(상품 결정 42) 고객 문의에 답할 근거로 남긴다 (PC-138 A).'),
  ('DISCONTINUATION_REASON_CD','SKU 단종 사유 코드','SKU Discontinuation Reason Code','VARCHAR(30)','Y','','CK (값 목록)','SKU 판매 상태가 단종일 때만 채운다(CHECK). 값 목록은 스타일 `PRD_STYLE.DISCONTINUATION_REASON_CD`와 같은 그룹이고 값 목록 CK를 함께 고친다. '
   '후속 상품 대체(`REPLACED`)는 스타일끼리의 연결이라 SKU에는 쓸 수 없다(CHECK, 컬러 PC-129 A와 같음). 예: 울 코트 크림 XS는 판매 부진으로 `LOW_SALES` (PC-138 A).'),
 ]),
 ('판매 기간·공개', [
  ('SALE_START_AT','SKU 일반 판매 시작 일시','SKU Sale Start At',TS,'Y','','','NULL이면 컬러 → 스타일 판매 시작 일시를 따른다. 상위 판매 기간 안이어야 한다(테이블이 달라 애플리케이션 검사). '
   '재고가 있어도 이 시각 전에는 팔지 않는다. 이 시각에 스케줄러가 SKU를 판매 중으로 바꾸고 처음이면 `FIRST_SALE_STARTED_AT`을 기록한다 (PC-139 A). 예: 울 코트 블랙 XXL은 12-03 입고, 사이즈표 검수 뒤 12-05 10시에 연다.'),
  ('SALE_END_AT','SKU 일반 판매 종료 일시','SKU Sale End At',TS,'Y','','','NULL이면 컬러 → 스타일 판매 종료 일시를 따른다. 지나도 판매 상태는 바꾸지 않고 구매 가능 여부를 기간으로 계산한다. '
   '구매 가능 여부는 스타일 기간 ∩ 컬러 기간 ∩ SKU 기간이다 (PC-139 A). 예: 시즌오프 전 01-31 23:59에 XS만 마감하고 남은 3벌은 아울렛으로 보낸다.'),
  yn('DISPLAY_YN','SKU 옵션 노출 여부','SKU Option Display Flag','Y','N이면 이 사이즈를 옵션 목록에서 뺀다. 숨긴 동안 구매·예약·재입고 알림 신청을 할 수 없다. 과거 주문·재고 조회의 사이즈 표기는 그대로다. '
     '판매 중지(`SUSPENDED`)는 "일시 품절"로 보여 재입고 알림을 받고, 숨김은 아예 보이지 않는다. 숨김·복구는 판매 상태 이력에 섞지 않는다 (컬러 PC-127 A와 같음, PC-140 A). '
     '예: 생산 여부가 미정인 XXL, 실제로 만들지 않는 조합을 잘못 만든 SKU.'),
  sort_sn('사이즈', 'Size'),
 ]),
 ('예약 판매', [
  ('PREORDER_SUSPENDED_AT','SKU 신규 예약 접수 중지 일시','SKU New Preorder Suspended At',TS,'Y','','','이 사이즈의 새 예약만 막은 시각. 다시 열면 NULL. 컬러가 예약 판매(`PRD_STYLE_COLOR.PREORDER_YN = Y`)일 때만 값을 둘 수 있다(테이블이 달라 애플리케이션 검사). '
   '컬러 중지(PC-130 A)나 SKU 중지 중 하나라도 있으면 그 SKU의 신규 예약을 받지 않는다. 이미 받은 예약과 재고 있는 수량의 일반 판매는 그대로이고, 주문 확정 때 다시 검사한다. 중지·재개 이력은 `SYS_STATUS_HIST` (PC-141 A). '
   '예: 니트 네이비 L의 추가 생산분 납품이 1주 밀리면 L만 중지하고 M 예약은 계속 받는다. 남은 실물 2장은 일반 판매한다.'),
  ('PREORDER_SUSPEND_REASON_CD','SKU 신규 예약 접수 중지 사유 코드','SKU New Preorder Suspend Reason Code','VARCHAR(30)','Y','','CK (값 목록)','중지 일시와 함께 NULL이거나 함께 값이 있다(CHECK). 값 목록은 컬러 `PRD_STYLE_COLOR.PREORDER_SUSPEND_REASON_CD`와 같은 그룹이고 값 목록 CK를 함께 고친다 (PC-141 A).'),
  ('SHIPMENT_EXPECTED_DT','SKU 출고 예정 시작 일자','SKU Shipment Expected Start Date','DATE','Y','','','이 사이즈만 컬러와 다른 날짜에 출고할 때 넣는다. NULL이면 컬러 출고 예정일을 따른다. 전자상거래법 15조 1항 단서의 공급 시기 약정이다. '
   '바꾸면 이전 값을 `PRD_DISPLAY_CONTENT_HIST`(유형 `SHIPMENT_SCHEDULE`, `SKU_ID`에 이 SKU)에 남긴다. 주문은 고객이 고른 SKU의 일정(없으면 컬러 일정)을 약속 출고일로 복사하므로 상품 일정을 바꿔도 받은 예약의 약속은 바뀌지 않는다 (PC-142 A). '
   '예: 니트 네이비 M은 컬러 일정 12-18~12-20, 추가 생산분 L은 12-25~12-27.'),
  ('SHIPMENT_EXPECTED_END_DT','SKU 출고 예정 마지막 일자','SKU Shipment Expected End Date','DATE','Y','','','범위 고지. NULL이거나 시작 일자와 같으면 하루 (컬러 PC-44 A와 같음, PC-142 A).'),
  ('SHIPMENT_SCHEDULE_DISPLAY_START_AT','SKU 지금 출고 예정 고지 시작 일시','SKU Current Shipment Schedule Display Start At',TS,'Y','','','이 SKU의 지금 출고 예정 범위를 고객에게 보여 주기 시작한 시각. 컬러와 같이 공개 전에는 NULL이고 실제 공개 때 공개 시작 배치가 컬러 첫 버전과 같은 트랜잭션에서 게시 시각으로(PC-304 A, PC-306 A), 공개 뒤에는 바꾼 트랜잭션이 기록한다 (PC-300 A). 이 SKU가 숨김(`DISPLAY_YN = N`)이면 배치는 쓰지 않고 NULL로 두며, 컬러가 이미 공개된 뒤 N → Y로 바꾸는 트랜잭션이 이 값과 첫 `SHIPMENT_SCHEDULE` 이력 행을 같은 게시 시각으로 쓴다. 예: 네이비 10:00 공개, XXL은 15:00 노출이면 XXL 고지 시작은 15:00 (PC-305 A). SKU 예외 일정을 지워 컬러 '
                                                                                                                              '일정으로 돌아가면 같은 트랜잭션에서 SKU 진행 중 이력 행을 닫고 이 값을 NULL로 비운다 (PC-300 A). '
   '바꿀 때 한 트랜잭션에서 표시 내용 이력의 진행 중 행을 지금으로 끝내고 새 범위의 행을 넣은 뒤 이 값을 지금으로 바꾼다. 이 값은 진행 중 이력 행의 시작과 같다 (컬러 PC-131 A와 같음, PC-142 A, PC-194 A). 예: L 12-25~12-27을 12-01 10시부터 보이다 12-10 15시에 12-28~12-30으로 바꾸면 이력에 "12-01 10:00 ~ 12-10 15:00".'),
 ]),
 ('가격 캐시', [
  ('EXTRA_PRICE_AMT','SKU 추가 금액 (원화)','SKU Extra Price Amount (KRW)',AMT,'N','0','CK (>= 0, 10원 단위)','빅사이즈 추가 금액 캐시. 원천은 `PRD_PRICE_HIST`의 SKU 추가 금액 행이고 적용 시각에 스케줄러가 갱신한다 (PC-47 A). 최종가 = 컬러 현재 판매가 + 이 값 (상품 결정 8 B, PC-65 A). 10원 단위 (`MOD(EXTRA_PRICE_AMT, 10) = 0`, PC-39 A).'),
  fk('CURRENT_EXTRA_PRICE_HIST_ID','SKU 현재 적용 추가 금액 이력 식별 번호','SKU Current Applied Extra Price History Identifier','PRD_PRICE_HIST',null='Y',desc='지금 추가 금액 캐시의 근거인 가격 이력 행(이 SKU의 SKU 추가 금액 행). NULL이면 이력 없이 처음부터 0원이다. '
     '추가 금액 반영 스케줄러가 금액, 이 FK, 캐시 갱신 일시를 한 트랜잭션에서 쓴다. 같은 SKU의 SKU 추가 금액 행인지는 애플리케이션이 검사하고 매일 검증 배치가 확인한다. SKU와 이력이 서로 참조해 DDL에서 이 FK는 두 테이블을 만든 뒤 추가한다 (컬러 PC-65 A와 같음, PC-144 A). '
     '예: 3,000원에서 0원으로 내린 XL은 0원 이력 행을 가리켜, 처음부터 추가금이 없던 L(NULL)과 구분된다. 추가 금액이 0보다 크면 NOT NULL (CHECK, PC-299 A).'),
  ('NEXT_EXTRA_PRICE_AMT','SKU 다음 예약 추가 금액 캐시 (원화)','SKU Next Reserved Extra Price Cache Amount (KRW)',AMT,'Y','','CK (>= 0, 10원 단위)','철회되지 않았고 작성 중·결재 대기가 아닌 요청의 가장 가까운 미래 SKU 추가 금액 행의 금액. 0원으로 내리는 예약은 0. '
   '요청 완료, 승인, 철회, 반영 때 같은 트랜잭션에서 다시 계산한다 (스타일 PC-63 A, 컬러 PC-133 A와 같음, PC-145 A). 예: 코트 블랙 XXL 지금 5,000원, 03-01 00:00부터 3,000원.'),
  ('NEXT_EXTRA_PRICE_APPLY_START_AT','SKU 다음 예약 추가 금액 적용 시작 일시 캐시','SKU Next Reserved Extra Price Apply Start At Cache',TS,'Y','','','예약이 없으면 NULL. 다음 예약 추가 금액과 함께 NULL이거나 함께 값이 있다 (CHECK, PC-145 A).'),
  ('EXTRA_PRICE_CACHE_UPDATED_AT','SKU 추가 금액 캐시 갱신 일시','SKU Extra Price Cache Updated At',TS,'Y','','','추가 금액·현재 적용 이력·다음 예약 캐시를 마지막으로 갱신한 트랜잭션의 시각. 이력 반영 전에는 NULL. '
   '적용 시작 시각이 지났는데 이 값이 그보다 이르면 반영 지연으로 감시한다 (컬러 PC-133 A와 같음, PC-144 A). 예: XL 추가금이 12-01 00:00에 0원이 되어야 하는데 09:00에도 3,000원이 보이면 이 값이 11월이라 잡힌다.'),
 ]),
 ('구매 제한', [
  ('PER_ORDER_LIMIT_QTY','SKU 1회 주문 구매 한도 수량','SKU Per-Order Purchase Limit Quantity','INT','Y','','CK (>= 1)','적게 생산한 사이즈를 공정하게 나누려고 스타일 1회 한도(`PRD_STYLE_SALE_DETAIL.PER_ORDER_LIMIT_QTY`)보다 낮게 둔다. NULL이면 스타일 한도만 적용한다. '
   '주문은 스타일 한도와 SKU 한도를 모두 검사한다(작은 값이 효력). 스타일 한도 이하인지는 애플리케이션이 검사한다. 1인 1일·누적 한도는 스타일에만 둔다(M-6 B) (PC-143 A). 예: 코트 스타일은 1회 3벌, 12벌만 만든 XXL은 1벌.'),
 ]),
 ('사이즈 안내', [
  ('SIZE_NOTICE_CN','SKU 사이즈 안내 문구','SKU Size Notice Content','VARCHAR(167)','Y','','','이 사이즈 옵션에만 보여 주는 안내. NULL이면 보이지 않는다. 판매 중에 바꾸면 데이터 변경 로그(`SYS_DATA_CHANGE_LOG`, 상품 결정 16 B) 대상이다 (PC-148 A). '
   '예: 와이드 팬츠 롱 기장 옵션 "기본 기장보다 5cm 깁니다. 키 170cm 이상 추천".'),
  ('SIZE_MEASUREMENT_OVERRIDE_JSON','SKU 실측 예외 (cm)','SKU Size Measurement Override JSON','JSON','Y','','','이 SKU에서 스타일 실측표(`PRD_STYLE_CONTENT.SIZE_MEASUREMENT_JSON`)와 다른 측정 부위만 담는다. NULL이면 스타일 실측을 쓴다. 사이즈표 화면은 SKU 예외 → 스타일 실측 순으로 쓴다. '
   '측정 부위 코드는 애플리케이션이 검사한다(M-4 B와 같음). 판매 중에 바꾸면 데이터 변경 로그 대상이다 (PC-148 A). 예: 스톤 워싱한 데님 재킷 라이트블루 L은 총장이 2cm 짧아 `{"TOTAL_LENGTH": 66}` (스타일 실측 68).'),
 ]),
 ('배송 속성', [
  ('BOX_SIZE_CD','SKU 박스 규격 코드','SKU Box Size Code','VARCHAR(20)','Y','','CK (값 목록)','이 사이즈만 스타일과 다른 박스를 쓸 때 넣는다. NULL이면 스타일 박스 규격(`PRD_STYLE_SALE_DETAIL.BOX_SIZE_CD`)을 따른다. 스타일과 같은 이름이라 값 목록을 함께 쓰고 값 목록 CK를 함께 고친다. '
   '배송 유형(단독 배송)은 스타일 단위 그대로다(상품 결정 34 B). 실측 무게·치수는 창고, 실제로 쓴 박스는 배송 운송장에 남는다 (PC-149 B). 예: 첼시 부츠 스타일은 중 박스, 270~290 사이즈만 대 박스.'),
 ]),
 ('외부 코드', [
  ('ADVERTISING_FEED_ITEM_NO','광고·가격비교 피드 상품 번호','Advertising Feed Item Number','VARCHAR(50)','Y','','','광고·가격비교 피드에 보내는 상품 식별 번호 (상품 결정 52 C, 컬럼 검토 PC-4 C). 생산 협력사 품번은 생산·소싱 도메인에 둔다.'),
 ]),
 ('판매·수요 캐시', [
  ('RECENT_7_DAY_SALES_QTY','SKU 최근 7일 판매 수량 캐시','SKU Recent 7 Day Sales Quantity Cache','INT','N','0','CK (>= 0)','SKU 일별 판매 집계(`PRD_SALES_DAILY_STAT`)에서 스타일·컬러 판매 캐시를 갱신하는 배치가 같은 트랜잭션에서 갱신한다. 갱신 시각은 `PRD_STYLE_SALE_DETAIL.CACHE_UPDATED_AT`을 함께 쓴다 (컬러 PC-136 A와 같음, PC-150 A).'),
  ('RECENT_30_DAY_SALES_QTY','SKU 최근 30일 판매 수량 캐시','SKU Recent 30 Day Sales Quantity Cache','INT','N','0','CK (>= 0)','갱신 방식은 7일 캐시와 같다. 사이즈별 리오더 수량 배분에 쓴다 (PC-150 A). 예: 니트 네이비 M 210, L 150, XL 30.'),
  ('RESTOCK_REQUEST_CNT','SKU 재입고 알림 대기 수 캐시','SKU Pending Restock Notification Request Count Cache','INT','N','0','CK (>= 0)','이 SKU의 발송 전 재입고 알림 신청 수(`MBR_RESTOCK_NOTIFICATION_REQUEST`). 같은 배치가 갱신한다. '
   '품절이라 못 판 수요를 리오더 배분에 더하고, 품절 옵션 옆에 "64명이 재입고를 기다려요"로 보여 준다 (PC-150 A).'),
  ('WISHLIST_PREFERRED_CNT','SKU 관심 사이즈 위시리스트 수 캐시','SKU Wishlist Preferred Size Count Cache','INT','N','0','CK (>= 0)','이 SKU를 관심 사이즈로 고른 위시리스트 행 수(`MBR_WISHLIST_ITEM.PREFERRED_SKU_ID`). 같은 배치가 갱신한다 (PC-150 A).'),
 ]),
 ('관리', [
  ('ROW_VERSION_NO','SKU 행 수정 버전 번호','SKU Row Version Number','BIGINT','N','0','CK (>= 0)','관리자가 화면에서 고치는 컬럼끼리의 덮어쓰기를 막는다. 수정할 때 `WHERE ROW_VERSION_NO = 읽은 값`으로 확인하고 1 올린다. '
   '스케줄러·배치만 쓰는 컬럼은 바꿔도 올리지 않는다: 가격 캐시 그룹 전체(`EXTRA_PRICE_AMT`, `CURRENT_EXTRA_PRICE_HIST_ID`, `NEXT_EXTRA_PRICE_AMT`, `NEXT_EXTRA_PRICE_APPLY_START_AT`, `EXTRA_PRICE_CACHE_UPDATED_AT`), 판매·수요 캐시 그룹 전체, '
   'SKU 판매 시작 스케줄러의 판매 상태 전이(`SALE_STATUS_CD`, `SALE_STATUS_CHANGED_AT`, `FIRST_SALE_STARTED_AT`). 컬러 행 버전(PC-132 B)과 같은 규칙이다 (PC-146 B). '
   '예: MD 둘이 같은 L의 판매 종료와 1회 한도를 동시에 고치면 뒤 저장이 실패하지만, 그사이 추가금 반영은 실패를 만들지 않는다.'),
 ]),
 ],
 check=['`SALE_START_AT <= SALE_END_AT` (한쪽이 NULL이면 통과, PC-139 A)',
        '`SALE_STATUS_CD = \'DISCONTINUED\'` ⇔ `DISCONTINUED_AT` NOT NULL AND `DISCONTINUATION_REASON_CD` NOT NULL, `DISCONTINUATION_REASON_CD <> \'REPLACED\'` (NULL이면 통과, PC-138 A)',
        '`PREORDER_SUSPENDED_AT`과 `PREORDER_SUSPEND_REASON_CD`는 함께 NULL이거나 함께 NOT NULL (PC-141 A)',
        '`SHIPMENT_EXPECTED_DT <= SHIPMENT_EXPECTED_END_DT`, `SHIPMENT_EXPECTED_END_DT` NOT NULL이면 `SHIPMENT_EXPECTED_DT` NOT NULL, `SHIPMENT_SCHEDULE_DISPLAY_START_AT` NOT NULL이면 `SHIPMENT_EXPECTED_DT` NOT NULL (PC-142 A, PC-300 A로 방향을 바꿈. 공개됐는데 고지 시작이 빈 행은 매일 검증 배치)',
        '`EXTRA_PRICE_AMT > 0`이면 `CURRENT_EXTRA_PRICE_HIST_ID` NOT NULL. 0원 + NULL은 처음부터 추가금 없음, 0원 + ID는 0원으로 내린 이력 (PC-299 A)',
        '`NEXT_EXTRA_PRICE_AMT`와 `NEXT_EXTRA_PRICE_APPLY_START_AT`는 함께 NULL이거나 함께 NOT NULL, `MOD(NEXT_EXTRA_PRICE_AMT, 10) = 0` (PC-145 A)',
        '`BARCODE_NO` NOT NULL이면 `BARCODE_ASSIGNED_AT` NOT NULL (PC-147 A)',
        '상위(컬러·스타일) 판매 기간 안인지, 컬러가 예약 판매일 때만 SKU 예약 중지, SKU 1회 한도 ≤ 스타일 1회 한도, 현재 추가 금액 이력이 같은 SKU의 SKU 추가 금액 행인지는 테이블이 달라 애플리케이션이 검사한다 (PC-139 A, PC-141 A, PC-143 A, PC-144 A)'],
 idx=['UK `UK_PRD_SKU_STYLE_COLOR_ID_SIZE_CD`', 'UK `UK_PRD_SKU_SKU_NO`', 'UK `UK_PRD_SKU_BARCODE_NO`', 'UK `UK_PRD_SKU_SKU_ID_STYLE_COLOR_ID` (`SKU_ID`, `STYLE_COLOR_ID`): 회원 위시리스트 관심 사이즈 복합 FK의 참조 대상. 2차에 위시리스트와 함께 만들고 1차 DDL에는 넣지 않는다 (회원 C-215 A, PC-347 A)', 'IX `IX_PRD_SKU_CURRENT_EXTRA_PRICE_HIST_ID` (FK, PC-144 A)'])

# =========================================================== 4. 상품 구성 정보
table(t='PRD_STYLE_FABRIC', ko='스타일 사용 원단', en='Style Fabric Usage',
 desc='스타일 × 구성품 × 부위 × 원단 (상품 결정 24 D, 컬럼 검토 PC-96 A). 세트(상의+하의)는 구성품 순번으로 원단을 나눠 고시 소재를 구성품별로 만든다 (7 C).',
 basis='24 D, PC-96 A', pk='복합 PK (STYLE_ID, PIECE_SN, FABRIC_PART_CD, FABRIC_ID)', cache='-', delete='물리 삭제 (단순 매핑)', part='없음', keep='-', ldel=False,
 cols=[
 ('식별', [
  fk('STYLE_ID','스타일 식별 번호','Style Identifier','PRD_STYLE',extra='PK'),
  ('PIECE_SN','세트 구성품 순번','Set Piece Sequence Number','INT','N','1','PK, CK (>= 1)','세트(`PRD_STYLE.STYLE_COMPOSITION_TYPE_CD = SET`)의 구성품 순번. 단품·묶음은 1 (PC-96 A). 스타일 구성품 수(`PIECE_QTY`) 이하인지는 테이블을 넘는 조건이라 애플리케이션이 검사한다. 세트를 낱개로 풀 때 세트 구성 `PRD_SET_COMPONENT.PIECE_SN`이 같은 번호로 낱개 SKU를 가리킨다 (PC-105 A).'),
  ('FABRIC_PART_CD','원단 사용 부위 코드','Fabric Part Code','VARCHAR(20)','N','','PK, CK (값 목록)',''),
  fk('FABRIC_ID','원단 식별 번호','Fabric Identifier','PRD_FABRIC',extra='PK'),
 ]),
 ('표시', [sort_sn('원단', 'Fabric')]),
 ],
 idx=['IX `IX_PRD_STYLE_FABRIC_FABRIC_ID` (원단별 스타일 조회)'])

table(t='PRD_STYLE_MEDIA', ko='스타일 이미지·영상', en='Style Image and Video Media',
 desc=('스타일 단위 미디어 파일 1개 = 1행. 컬러 FK가 NULL이면 모든 컬러 공통 (상품 결정 11 C). 이미지형 상세는 유형 `DETAIL` (12 C). '
       '파일 종류(이미지·영상)는 `MEDIA_KIND_CD`, 쇼핑몰 배치 역할은 `MEDIA_TYPE_CD`이고 유형이 NULL이면 쇼핑몰에 놓지 않는 광고·SNS 전용 파일이다 (PC-167 A, 상품 결정 11 C 변경). '
       '파일 컬럼은 등록 뒤 고치지 않고, 파일을 바꾸면 교체 대상을 채운 새 행을 만든다 (PC-171 A). 쇼핑몰 밖 게시 건은 `PRD_STYLE_MEDIA_USAGE` (PC-176 A).'),
 basis='11 C, 12 C, 44 B, PC-134 A, PC-167~PC-176 A, PC-179 A', pk='대리 PK `AUTO_INCREMENT`', cache='-',
 delete=('논리 삭제 (설정). 다시 쓸 수 있는 중지는 `USAGE_STOPPED_AT`, 다시 쓰지 않으면 논리 삭제 (PC-173 A). 파일 원본과 행의 물리 삭제는 최소 보존 일시(`FILE_RETAIN_UNTIL_AT`)가 지났고 진행 중 게시 건이 없을 때만 한다. '
         '편집본이 가리키는 원본 행은 물리 삭제하지 않는다. 교체본만 가리키는 옛 행은 교체본의 교체 대상 칸과 세트 구성의 미리보기 칸을 비우고 지운다 (PC-358 B, PC-179 A 변경). '
         '매일 04:35 상품 보관 정리 작업 `PRD_RETENTION_PURGE`가 파일을 먼저 지우고 행을 지운다 (상품 결정 44 B를 외부 게시까지 넓힘, PC-179 A, 배치 BT-77 A)'), part='없음',
 keep='쇼핑몰 표시 종료와 외부 게시 실제 내림 중 늦은 시각 + 6개월 (`FILE_RETAIN_UNTIL_AT`, 전자상거래법 시행령 6조 1항 1호, PC-179 A)', ldel=True,
 cols=[
 ('식별', [
  ('STYLE_MEDIA_ID','스타일 미디어 고유 식별 번호','Style Media Unique Identifier',ID,'N','','PK',''),
  fk('STYLE_ID','스타일 식별 번호','Style Identifier','PRD_STYLE'),
  ('STYLE_COLOR_ID','스타일 컬러 식별 번호 (NULL = 공통)','Style Color Identifier',ID,'Y','','FK → `PRD_STYLE_COLOR` (복합 FK (`STYLE_ID`, 이 컬럼) → UK)','같은 스타일의 컬러여야 한다. 복합 FK `FK_PRD_STYLE_MEDIA_STYLE_ID_STYLE_COLOR_ID` (`STYLE_ID`, `STYLE_COLOR_ID`) → 스타일 컬러 UK (`STYLE_ID`, `STYLE_COLOR_ID`)가 막는다. '
   'NULL이면 MySQL이 복합 FK를 검사하지 않아 공통 미디어는 그대로다 (PC-266 A, 애플리케이션 검증에서 바꿈).'),
  ('MEDIA_KIND_CD','미디어 파일 종류 코드','Media File Kind Code','VARCHAR(20)','N','','CK (값 목록)','이미지·영상. 쇼핑몰 배치(`MEDIA_TYPE_CD`)와 따로 고른다. 영상이면 재생 시간이 필수다(CHECK) (PC-167 A).'),
  ('MEDIA_TITLE_NM','미디어 관리 제목','Media Management Title','VARCHAR(100)','N','','','관리자 검색·선택용 이름. 고객에게 보이지 않는다(고객용은 대체 텍스트). 예: "블랙 코트 세로 광고 문구 포함" (PC-169 A).'),
 ]),
 ('쇼핑몰 배치', [
  ('MEDIA_TYPE_CD','미디어 유형 코드 (쇼핑몰 배치 역할)','Media Type Code for Mall Placement','VARCHAR(20)','Y','','CK (값 목록)','쇼핑몰 상품 화면의 자리. NULL이면 쇼핑몰에 놓지 않는 광고·SNS 전용 파일이다 (PC-167 A). 상세 영상 자리(`VIDEO_GALLERY`)는 종류가 영상이어야 한다(CHECK). '
     '컬러칩 이미지(`SWATCH`)는 컬러 FK가 있어야 하고(CHECK), 검수 통과(`PASSED`)하고 삭제되지 않은 행이 컬러당 1개다(함수 UK). 검수 대기·반려 교체본은 자리를 차지하지 않는다 (PC-270 A). 옵션 컬러칩은 이 이미지 → 컬러의 스타일별 HEX → 컬러 마스터 HEX 순으로 쓴다 (PC-134 A).'),
  ('MALL_DISPLAY_CHANNEL_CD','쇼핑몰 노출 채널 코드 (NULL = 모든 채널)','Mall Display Channel Code','VARCHAR(20)','Y','','CK (값 목록)','모바일 전용 세로 상세 컷처럼 한 채널에서만 보일 때. 유형이 NULL이면 채울 수 없다(CHECK). '
     '회원 `SALES_CHANNEL`(선행 10, 소유 `SYS`) 값 목록을 재사용하므로 그 그룹 값이 바뀌면 이 값 목록 CK를 함께 고친다 (PC-176 A).'),
  ('ALTERNATIVE_TEXT_CN','대체 텍스트','Alternative Text Content','VARCHAR(167)','Y','','','이미지형 상세는 필수 (애플리케이션 검증, 상품 결정 12 C).'),
  sort_sn('미디어', 'Media'),
 ]),
 ('파일', [
  ('MEDIA_URL','미디어 파일 경로','Media File Path','VARCHAR(500)','N','','','저장소 상대 경로. 등록 뒤 고치지 않는다(애플리케이션 검사). 파일을 바꾸면 새 행 (PC-171 A).'),
  ('VIDEO_THUMBNAIL_URL','영상 썸네일 경로','Video Thumbnail Path','VARCHAR(500)','Y','','','영상만 (종류가 이미지이면 NULL, CHECK).'),
  ('ORIGINAL_FILE_NM','업로드 원래 파일명','Original Uploaded File Name','VARCHAR(255)','Y','','','촬영팀 파일과 대조용. 고객에게 보이지 않는다. 시스템 생성본·원래 이름 없는 이관본은 NULL (PC-168 A).'),
  ('MIME_TYPE_VAL','미디어 파일 MIME 유형','Media File MIME Type','VARCHAR(100)','Y','','','파일 내용을 판독한 실제 형식(확장자가 `.jpg`여도 WebP면 `image/webp`). 판독 전·실패면 NULL (PC-168 A).'),
  ('FILE_BYTE_SIZE_VAL','미디어 파일 크기 (바이트)','Media File Size in Bytes','BIGINT','Y','','CK (> 0)','저장 확정 때 기록. 저장 전은 NULL (PC-168 A).'),
  ('FILE_SHA256_HASH','미디어 파일 SHA-256 해시','Media File SHA-256 Hash','BINARY(32)','Y','','','파일 내용 해시. 이름만 바꾼 같은 파일 찾기, 게시 때 파일과 지금 파일이 같은지 확인. 같은 파일을 다른 스타일에 일부러 쓸 수 있어 UK가 아니라 일반 인덱스 (PC-168 A).'),
  ('PIXEL_WIDTH_VAL','미디어 가로 픽셀 수','Media Pixel Width','INT','Y','','CK (> 0)','판독 전·실패면 NULL. 세로 픽셀과 함께 NULL이거나 함께 값(CHECK) (PC-168 A).'),
  ('PIXEL_HEIGHT_VAL','미디어 세로 픽셀 수','Media Pixel Height','INT','Y','','CK (> 0)','피드 1080×1350과 스토리 1080×1920을 구분한다 (PC-168 A).'),
  ('STORAGE_OBJECT_VERSION_VAL','저장소 파일 버전 값','Storage Object Version Value','VARCHAR(128)','Y','','','버전 관리 저장소를 쓸 때 저장 성공 때 기록. 파일마다 고유 경로를 쓰면 NULL (PC-168 A).'),
  ('CAPTURED_AT','원본 촬영 일시','Original Captured At',TS,'Y','','','확인될 때만. 지난 시즌 촬영본과 재촬영본을 구분한다 (PC-169 A).'),
 ]),
 ('검수·사용 상태', [
  ('FILE_REVIEW_STATUS_CD','미디어 파일 검수 상태 코드','Media File Review Status Code','VARCHAR(20)','N',"'PENDING'",'CK (값 목록)','등록 때 대기. 쇼핑몰 노출과 게시 건 생성은 통과(`PASSED`)만 한다(애플리케이션 검사). 반려된 파일은 교체본(새 행)으로 다시 올리므로 한 행이 통과 ↔ 반려를 오가지 않는다 (PC-172 A). 컬러칩 교체본의 통과는 옛 컬러칩의 논리 삭제와 한 트랜잭션에서 한다 (PC-270 A).'),
  ('FILE_REVIEWED_AT','미디어 파일 최종 검수 일시','Media File Reviewed At',TS,'Y','','','대기가 아니면 필수(CHECK) (PC-172 A).'),
  ('FILE_REVIEWED_BY_ADMIN_USER_ID','미디어 파일 검수 관리자 식별 번호','Media File Reviewing Administrator Identifier',ID,'Y','',f'FK → {ADM}','관리자가 통과·반려를 확정했을 때. 자동 검수만이면 NULL. 값이 있으면 대기가 아니다(CHECK) (PC-172 A).'),
  ('FILE_REVIEW_FAILURE_CN','미디어 파일 검수 반려 사유','Media File Review Failure Reason Content','VARCHAR(334)','Y','','','반려(`FAILED`)이면 필수, 아니면 NULL(CHECK). 예: "네이비 상품에 블랙 착용 사진 등록" (PC-172 A).'),
  ('USAGE_STOPPED_AT','미디어 전체 사용 중지 일시','Media Usage Stopped At',TS,'Y','','','쇼핑몰·외부 게시를 모두 내릴 때. 다시 쓸 수 있으면 해제하며 NULL로 되돌린다(다시 쓰지 않으면 논리 삭제). 중지하면 진행 중 게시 건을 내림 요청으로 바꾸고 파생 파일(원천이 이 행)도 함께 본다. 중지·해제 사실은 공용 변경 로그 (16 B, PC-173 A).'),
  ('USAGE_STOP_REASON_CD','미디어 전체 사용 중지 사유 코드','Media Usage Stop Reason Code','VARCHAR(30)','Y','','CK (값 목록)','중지 일시와 함께 NULL이거나 함께 값(CHECK). 내용 오류는 교체, 권한 철회는 파생 파일 전체 중지, 파일 결함은 다시 변환 (PC-173 A).'),
 ]),
 ('사용 허용·보존', [
  ('USAGE_ALLOWED_FROM_AT','파일 사용 허용 시작 일시','File Usage Allowed From',TS,'Y','','','NULL = 제한 없음. 캠페인 공개 전 등록한 파일. 게시 건의 시작이 이 뒤인지는 애플리케이션 검사 (PC-174 A).'),
  ('USAGE_ALLOWED_UNTIL_AT','파일 사용 허용 종료 일시','File Usage Allowed Until',TS,'Y','','','NULL = 제한 없음. 모델 계약 종료 등. 파생 파일의 종료는 원천보다 늦을 수 없다(애플리케이션 검사). 매일 배치가 종료가 지난 파일의 진행 중 게시 건을 내림 요청(사유 `ALLOWED_PERIOD_END`)으로 바꾼다 (PC-174 A).'),
  ('USAGE_RIGHTS_NOTE_CN','미디어 사용 조건 메모','Media Usage Rights Note Content','VARCHAR(334)','Y','','','예: "유료 광고 불가, 모델 계약 2027-04-30". 게시 때 관리자가 읽는다. 계약 조건의 구조화(사용 조건 버전 테이블)는 계약을 다루는 도메인 설계 때 정한다 (PC-174 A, 정책명세 넘김).'),
  ('FILE_RETAIN_UNTIL_AT','미디어 파일 최소 보존 일시','Media File Retain Until',TS,'Y','','','쇼핑몰 표시 종료(표시 내용 이력 종료 일시, 그 행의 보존 연장 포함)와 게시 건 실제 내림 일시 중 가장 늦은 시각 + 6개월. 표시 내용 이력 행을 종료하거나 보존을 늘릴 때 그 행의 미디어 증빙 목록에 든 미디어 행을 늘린다 (PC-203 A, PC-204 A). 더 늦을 때만 늘린다(애플리케이션). NULL = 아직 보존 기준 없음. '
     '물리 삭제 배치는 이 값이 지났고 진행 중 게시 건이 없을 때만 지운다. 매일 검증 배치가 표시 이력·게시 건과 대조한다 (PC-179 A, 전자상거래법 시행령 6조 1항 1호).'),
 ]),
 ('원천·편집 계보', [
  fk('SOURCE_STYLE_MEDIA_ID','편집본의 원천 미디어 식별 번호','Source Style Media Identifier','PRD_STYLE_MEDIA',null='Y',desc='이 파일을 편집해 만든 원본. NULL = 독립 원본. 편집 유형과 함께 NULL이거나 함께 값(CHECK). 자기 자신이 아닌지는 애플리케이션 검사 + 매일 검증 배치(`AUTO_INCREMENT` 컬럼은 CHECK에 쓸 수 없음, PC-118 A) (PC-170 A).'),
  ('DERIVATIVE_TYPE_CD','미디어 편집 유형 코드','Media Derivative Type Code','VARCHAR(20)','Y','','CK (값 목록)','원천이 있으면 필수 (PC-170 A).'),
  fk('REPLACES_STYLE_MEDIA_ID','교체 대상 미디어 식별 번호','Replaced Style Media Identifier','PRD_STYLE_MEDIA',null='Y',desc='파일을 바꾸려고 새 행을 만들 때 옛 행 (PC-171 A). NULL = 새 소재. 옛 행은 논리 삭제한다(컬러칩은 교체본이 검수를 통과하는 트랜잭션에서, PC-270 A). 자기 자신이 아닌지는 애플리케이션 검사 (PC-170 A).'),
 ]),
 ('영상·크롭', [
  ('VIDEO_PLAY_SECOND_VAL','영상 재생 시간 (초)','Video Play Time in Seconds','INT','Y','','CK (> 0)','종류가 영상이면 필수, 이미지면 NULL (CHECK, PC-167 A).'),
  ('VIDEO_FRAME_RATE_VAL','영상 초당 프레임 수','Video Frame Rate','DECIMAL(7,3)','Y','','CK (> 0)','영상 분석 뒤. 이미지면 NULL (PC-175 A).'),
  ('VIDEO_HAS_AUDIO_YN','영상 오디오 트랙 포함 여부','Video Has Audio Track Flag',YN,'Y','','CK (Y/N)','영상 분석 뒤. 자사몰 자동 재생은 N만 쓴다(애플리케이션). 이미지·분석 전은 NULL (PC-175 A).'),
  ('VIDEO_CAPTION_URL','영상 기본 자막 파일 경로','Video Default Caption File Path','VARCHAR(500)','Y','','','채널별 자막은 게시 건의 `CHANNEL_CAPTION_URL` (PC-175 A).'),
  ('FOCAL_X_RT','이미지 크롭 기준 가로 위치 비율','Image Crop Focal Point X Ratio','DECIMAL(5,4)','Y','','CK (0~1)','세로 비율과 함께 NULL이거나 함께 값(CHECK). NULL이면 가운데 (PC-175 A).'),
  ('FOCAL_Y_RT','이미지 크롭 기준 세로 위치 비율','Image Crop Focal Point Y Ratio','DECIMAL(5,4)','Y','','CK (0~1)','(PC-175 A)'),
 ]),
 ],
 check=['`MEDIA_KIND_CD = \'VIDEO\'` ⇔ `VIDEO_PLAY_SECOND_VAL` NOT NULL (PC-167 A, 유형 기준에서 종류 기준으로)',
        '`MEDIA_KIND_CD = \'IMAGE\'`이면 `VIDEO_THUMBNAIL_URL`, `VIDEO_FRAME_RATE_VAL`, `VIDEO_HAS_AUDIO_YN`, `VIDEO_CAPTION_URL` 모두 NULL (PC-175 A)',
        '`MEDIA_TYPE_CD` NOT NULL이면 (`MEDIA_TYPE_CD = \'VIDEO_GALLERY\'`) = (`MEDIA_KIND_CD = \'VIDEO\'`). 유형이 NULL이면 통과 (PC-167 A)',
        '`MEDIA_TYPE_CD = \'SWATCH\'`이면 `STYLE_COLOR_ID` NOT NULL (PC-134 A)',
        '`MALL_DISPLAY_CHANNEL_CD` NOT NULL이면 `MEDIA_TYPE_CD` NOT NULL (PC-176 A)',
        '`PIXEL_WIDTH_VAL`과 `PIXEL_HEIGHT_VAL`은 함께 NULL이거나 함께 NOT NULL (PC-168 A)',
        '`FILE_REVIEW_STATUS_CD = \'PENDING\'` ⇔ `FILE_REVIEWED_AT` IS NULL, `FILE_REVIEWED_BY_ADMIN_USER_ID` NOT NULL이면 `FILE_REVIEW_STATUS_CD <> \'PENDING\'` (PC-172 A)',
        '`FILE_REVIEW_STATUS_CD = \'FAILED\'` ⇔ `FILE_REVIEW_FAILURE_CN` NOT NULL (PC-172 A)',
        '`USAGE_STOPPED_AT`과 `USAGE_STOP_REASON_CD`는 함께 NULL이거나 함께 NOT NULL (PC-173 A)',
        '`USAGE_ALLOWED_FROM_AT`과 `USAGE_ALLOWED_UNTIL_AT`이 모두 NOT NULL이면 시작 < 종료. 한쪽이라도 NULL이면 통과 (PC-174 A)',
        '`SOURCE_STYLE_MEDIA_ID`와 `DERIVATIVE_TYPE_CD`는 함께 NULL이거나 함께 NOT NULL (PC-170 A)',
        '`FOCAL_X_RT`와 `FOCAL_Y_RT`는 함께 NULL이거나 함께 NOT NULL (PC-175 A)'],
 idx=['IX `IX_PRD_STYLE_MEDIA_STYLE_ID_STYLE_COLOR_ID_SORT_SN` (상세 조회. 컬러 복합 FK `FK_PRD_STYLE_MEDIA_STYLE_ID_STYLE_COLOR_ID`의 인덱스로도 쓴다, PC-266 A)',
      'UK `UK_PRD_STYLE_MEDIA_SWATCH_STYLE_COLOR_ID` 함수 UK `UNIQUE ((CASE WHEN MEDIA_TYPE_CD = \'SWATCH\' AND DELETED_AT IS NULL AND FILE_REVIEW_STATUS_CD = \'PASSED\' THEN STYLE_COLOR_ID END))` '
      '(검수 통과하고 삭제되지 않은 컬러칩 이미지는 컬러당 1개. 교체본은 대기로 올려 검수하고, 통과시키는 트랜잭션이 스타일 컬러 행을 잠근 뒤 ① 옛 행 논리 삭제 → ② 새 행 통과 순서로 쓴다. 대기 교체본이 여럿이면 화면은 최근 1개만 보인다, PC-134 A, PC-270 A)',
      'IX `IX_PRD_STYLE_MEDIA_FILE_SHA256_HASH` (같은 파일 찾기, PC-168 A)',
      'IX `IX_PRD_STYLE_MEDIA_SOURCE_STYLE_MEDIA_ID` (FK, 파생 파일 찾기, PC-170 A)', 'IX `IX_PRD_STYLE_MEDIA_REPLACES_STYLE_MEDIA_ID` (FK, PC-170 A)',
      'IX `IX_PRD_STYLE_MEDIA_FILE_REVIEWED_BY_ADMIN_USER_ID` (FK, PC-172 A)', 'IX `IX_PRD_STYLE_MEDIA_FILE_RETAIN_UNTIL_AT` (물리 삭제 배치, PC-179 A)'])

table(t='PRD_STYLE_MEDIA_USAGE', ko='스타일 미디어 외부 게시 건 (광고·SNS·알림·외부 매체)', en='Style Media External Usage Posting',
 desc=('쇼핑몰 밖 게시 1건 = 1행 (PC-176 A). 같은 파일을 다시 게시하면 새 행이고, 광고만 먼저 내리는 것처럼 게시 건마다 따로 내린다. 쇼핑몰 배치는 미디어 행의 유형·노출 채널·정렬 순서다. '
       '게시 문구와 파일은 표시·광고 기록이라 실제 내림 뒤 6개월 보존한다 (전자상거래법 시행령 6조 1항 1호, PC-179 A). 캠페인은 프로모션(`PRM`) 설계 때 FK를 검토하고 지금은 이름 문자열이다 (PC-177 A).'),
 basis='PC-176 A, PC-177 A, PC-178 A, PC-179 A', pk='대리 PK `AUTO_INCREMENT`', cache='-',
 delete='행 단위 삭제: 매일 배치가 실제 내림 후 6개월이 지난 행을 나눠서 DELETE한다. 게시되지 않고 취소된 행은 1년 뒤 (선행 4) (PC-179 A)',
 part='없음. 미디어 FK를 지키려고 파티션을 두지 않는다. 행이 연 수천 건 수준이라 행 단위 삭제로 충분하다 (MY-7 A 예외, PC-114 B와 같음)',
 keep='실제 내림 후 6개월 (전자상거래법 시행령 6조 1항 1호)', ldel=False,
 cols=[
 ('식별', [
  ('STYLE_MEDIA_USAGE_ID','스타일 미디어 게시 건 고유 식별 번호','Style Media Usage Unique Identifier',ID,'N','','PK',''),
  fk('STYLE_MEDIA_ID','스타일 미디어 식별 번호','Style Media Identifier','PRD_STYLE_MEDIA',desc='게시한 파일. 파일을 바꾸면 새 미디어 행이라(PC-171 A) 이 값만으로 그때 게시한 파일이 정확히 남는다. 검수 통과·중지 아님·사용 허용 기간 안인지는 게시 건을 만들 때 애플리케이션이 검사한다.'),
 ]),
 ('게시처', [
  ('USAGE_PURPOSE_CD','게시 용도 코드','Usage Purpose Code','VARCHAR(20)','N','','CK (값 목록)','유료 광고, 자사 SNS, 알림·이메일, 외부 매체·보도 (PC-178 A).'),
  ('USAGE_CHANNEL_CD','게시 채널 코드','Usage Channel Code','VARCHAR(20)','N','','CK (값 목록)',''),
  ('PLACEMENT_CD','노출 위치 코드','Placement Code','VARCHAR(20)','N','','CK (값 목록)','피드, 스토리, 릴스, 배너, 검색, 메시지.'),
  fk('CAMPAIGN_ID','캠페인 식별 번호','Campaign Identifier','PRM_CAMPAIGN',null='Y',extra='IX',desc='이 게시가 속한 프로모션 캠페인. 캠페인 없는 단발 게시는 NULL. 자유 입력 캠페인 이름(PC-177 A)을 바꿨다 (프로모션 PM-31 B, PC-323 A). 예: 캠페인 1 (26FW 겨울 아우터).'),
 ]),
 ('상태·일정', [
  ('USAGE_STATUS_CD','게시 상태 코드','Usage Status Code','VARCHAR(20)','N',"'PLANNED'",'CK (값 목록)','예정 → 게시 중 → 내림 요청 → 종료, 게시 전 취소 (PC-178 A).'),
  ('PLANNED_START_AT','게시 예정 시작 일시','Planned Start At',TS,'N','','','파일 사용 허용 기간 안이어야 한다(애플리케이션).'),
  ('PLANNED_END_AT','게시 예정 종료 일시','Planned End At',TS,'Y','','','NULL = 종료 미정. 매일 배치가 지난 게시 건을 내림 요청(사유 `SCHEDULE_END`)으로 바꾼다.'),
  ('POSTED_AT','실제 게시 일시','Posted At',TS,'Y','','','게시 중 이후 상태면 필수(CHECK).'),
  ('TAKEDOWN_REQUESTED_AT','내림 요청 일시','Takedown Requested At',TS,'Y','','','자사가 내리기로 한 시각. 외부 플랫폼에서 실제로 내려간 시각과 다를 수 있다 (PC-178 A).'),
  ('TAKEN_DOWN_AT','실제 내림 일시','Taken Down At',TS,'Y','','','외부에서 실제로 사라진 시각. 6개월 보존의 기산점이고 미디어 최소 보존 일시를 갱신한다 (PC-179 A).'),
  ('TAKEDOWN_REASON_CD','내림 사유 코드','Takedown Reason Code','VARCHAR(30)','Y','','CK (값 목록)','정상 종료와 미디어 전체 중지 사유 3개, 사용 기한 만료. 내림 요청이나 실제 내림이 있으면 필수(CHECK).'),
 ]),
 ('외부 게시물', [
  ('EXTERNAL_POST_IDENTIFIER','외부 게시물 식별 값','External Post Identifier','VARCHAR(100)','Y','','UK (채널과 함께)','플랫폼의 게시물·광고 ID. 같은 게시물을 두 번 기록하지 않는다. 게시 전 예정 행은 NULL.'),
  ('EXTERNAL_POST_URL','외부 게시물 URL','External Post URL','VARCHAR(500)','Y','','',''),
 ]),
 ('게시 내용', [
  ('POST_CAPTION_CN','게시 문구','Post Caption Content','VARCHAR(734)','Y','','','광고 문구·SNS 본문. 파일과 함께 표시·광고 기록이다 (전자상거래법 시행령 6조 1항 1호, PC-178 A).'),
  ('CHANNEL_CAPTION_URL','채널별 영상 자막 파일 경로','Channel Caption File Path','VARCHAR(500)','Y','','','미디어의 기본 자막과 다를 때만 (PC-175 A).'),
 ]),
 ('관리', [
  ('REGISTERED_BY_ADMIN_USER_ID','게시 건 등록 관리자 식별 번호','Registering Administrator Identifier',ID,'N','',f'FK → {ADM}',''),
 ]),
 ],
 check=['`USAGE_STATUS_CD IN (\'POSTED\', \'TAKEDOWN_REQUESTED\', \'ENDED\')`이면 `POSTED_AT` NOT NULL, `USAGE_STATUS_CD IN (\'PLANNED\', \'CANCELLED\')`이면 `POSTED_AT` IS NULL',
        '`USAGE_STATUS_CD = \'TAKEDOWN_REQUESTED\'`이면 `TAKEDOWN_REQUESTED_AT` NOT NULL',
        '`USAGE_STATUS_CD = \'ENDED\'` ⇔ `TAKEN_DOWN_AT` NOT NULL',
        '`TAKEDOWN_REQUESTED_AT` 또는 `TAKEN_DOWN_AT`이 NOT NULL이면 `TAKEDOWN_REASON_CD` NOT NULL',
        '`PLANNED_END_AT` IS NULL OR `PLANNED_START_AT < PLANNED_END_AT` (종료가 NULL이면 통과)',
        '`TAKEN_DOWN_AT` IS NULL OR (`POSTED_AT` IS NOT NULL AND `TAKEN_DOWN_AT >= POSTED_AT`)'],
 idx=['UK `UK_PRD_STYLE_MEDIA_USAGE_USAGE_CHANNEL_CD_EXT_POST_IDNT` (원래 이름 `UK_PRD_STYLE_MEDIA_USAGE_USAGE_CHANNEL_CD_EXTERNAL_POST_IDENTIFIER`, MY-6 A) (`USAGE_CHANNEL_CD`, `EXTERNAL_POST_IDENTIFIER`) (일반 UK. 게시 전 행은 ID가 NULL이라 MySQL이 UK 비교에서 뺀다, MY-8 A)',
      'IX `IX_PRD_STYLE_MEDIA_USAGE_STYLE_MEDIA_ID` (FK, 파일별 게시 조회)', 'IX `IX_PRD_STYLE_MEDIA_USAGE_USAGE_STATUS_CD_PLANNED_END_AT` (매일 종료 배치)',
      'IX `IX_PRD_STYLE_MEDIA_USAGE_TAKEN_DOWN_AT` (보존 기한 삭제 배치)', 'IX `IX_PRD_STYLE_MEDIA_USAGE_REGISTERED_BY_ADMIN_USER_ID` (FK)', 'IX `IX_PRD_STYLE_MEDIA_USAGE_CAMPAIGN_ID` (FK, PC-323 A)'])

# =========================================================== 6. 가격·판매 조건
table(t='PRD_PRICE_CHANGE_REQUEST', ko='상품 가격 변경 요청 (스타일 1개부터 여러 스타일·SKU까지, 요청·결재·철회 단위)', en='Product Price Change Request (From One Style to Many Styles and SKUs, Unit of Request, Approval and Withdrawal)',
 desc='가격 변경 요청 1건 = 1행. 스타일 1개짜리 단건 변경이든 340개짜리 대량 변경이든 모두 요청 1건이고, 요청으로 생긴 가격 행은 `PRD_PRICE_HIST`에 있다 (요청은 이 테이블, 가격은 가격 이력). 단건·대량 여부는 대상 스타일 수(`TARGET_STYLE_CNT`)로 안다 (컬럼 검토 PC-55 재확인 A, PC-83 A). 예: “24 FW 시즌오프 1차 마크다운, 스타일 340개” 1행, “스타일 A 오류 정정” 1행. 최대 할인율을 넘는 행이 있는 요청만 결재를 거치고, 승인 전에는 스케줄러가 반영하지 않는다 (PC-48 재확인 A). 신규 스타일의 최초 가격(`INITIAL`)도 요청 1건이고 판매 '
      '등록 검수 승인과 별개다. 출시 할인으로 한도를 넘으면 결재 대상이다 (컬럼 검토 PC-74 A). 최초 가격 요청은 판매 등록 검수 승인 전에 승인·반영되어야 한다 (PC-75 A). 요청한 뒤에는 가격 행의 금액·시작 시각을 고칠 수 없고 철회만 할 수 있다. 바꾸려면 철회하고 새 요청을 만든다. 종료 시각 변경도 새 요청으로 하며, 새 종료 기준으로 한도를 다시 검사해 넘으면 결재를 받는다 (PC-71 A). '
      '복귀 행이 없는 컬러 판매가 행의 종료 변경은 하위 테이블 `PRD_PRICE_END_CHANGE`에 둔다 (PC-120 A).',
 basis='32 B, 컬럼 검토 PC-48 B·재확인 A', pk='대리 PK `AUTO_INCREMENT`', cache='-', delete='삭제하지 않음 (원장 헤더). 요청 전체 철회는 철회 일시로 표시', part='없음', keep='삭제하지 않음 (가격 이력과 같음, PC-16 A)', ldel=False,
 cols=[
 ('식별', [
  ('PRICE_CHANGE_REQUEST_ID','가격 변경 요청 고유 식별 번호','Price Change Request Unique Identifier',ID,'N','','PK',''),
  ('PRICE_CHANGE_REQUEST_NO','가격 변경 요청 번호','Price Change Request Number','VARCHAR(30)','N','','UK','업무 키. 화면·문의에서 쓰는 번호 (상품 결정 32 B).'),
 ]),
 ('변경 내용', [
  ('PRICE_CHANGE_TITLE_NM','가격 변경 요청 제목','Price Change Request Title','VARCHAR(67)','N','','','예: 24 FW 시즌오프 1차.'),
  ('PRICE_CHANGE_DESC','가격 변경 요청 설명','Price Change Request Description','VARCHAR(667)','Y','','','맥락 설명 (재고 소진 특가, 기획전 연계 등). 변경 사유는 헤더에 두지 않고 이력 행에만 둔다. 요청 목록을 사유로 거를 때는 이력 행을 조회한다 (컬럼 검토 PC-54 A).'),
  ('TARGET_STYLE_CNT','가격 변경 요청 대상 스타일 수','Price Change Request Target Style Count','INT','N','0','CK (>= 0)','이 요청의 가격 이력 행과 종료 변경 행(`PRD_PRICE_END_CHANGE`, PC-120 A)에 들어 있는 서로 다른 스타일 수. 1이면 단건, 2 이상이면 대량 변경이다. 요청 목록의 단건·대량 필터와 결재 화면의 영향 규모 표시에 쓴다. 작성 중에는 저장 때마다 다시 계산하고 요청 완료 때 확정한다 (컬럼 검토 PC-83 A).'),
  ('TARGET_PRICE_ROW_CNT','가격 변경 요청 대상 가격 이력 행 수','Price Change Request Target Price History Row Count','INT','N','0','CK (>= 0)','이 요청의 가격 이력 행 수 (정가·판매가·컬러·SKU 추가 금액·복귀 행 모두)와 종료 변경 행(`PRD_PRICE_END_CHANGE`) 수의 합. 컬러 특가 연장만 있는 요청도 0이 아니다 (PC-120 A). 스타일 1개짜리 변경도 여러 행이 될 수 있어(기간 한정 할인 = 판매가 행 + 복귀 행) 단건·대량 구분에는 쓰지 않는다. 계산 시점은 `TARGET_STYLE_CNT`와 같다 (PC-83 A로 `TARGET_CNT`에서 이름 변경).'),
 ]),
 ('요청', [
  ('REQUESTED_BY_ADMIN_USER_ID','가격 변경 요청 관리자 식별 번호','Price Change Requesting Administrator Identifier',ID,'N','',f'FK → {ADM}',''),
  ('PRICE_CHANGE_REQUEST_STATUS_CD','가격 변경 요청 진행 상태 코드','Price Change Request Progress Status Code','VARCHAR(20)','N',"'DRAFT'",'CK (값 목록)','작성 중이면 가격 행을 나눠 만들 수 있다. 작성 중인 요청의 가격 행은 반영·기간 겹침 검사(PC-58)·캐시에서 빼고, 요청 완료로 바꿀 때 겹침 검사와 결재 필요 여부 계산을 한다 (컬럼 검토 PC-69 A).'),
  ('REQUESTED_AT','가격 변경 요청 일시','Price Change Request Requested At',TS,'Y','','','요청 완료로 바꾼 시각. 작성 중이면 NULL (PC-69 A).'),
 ]),
 ('결재 근거', [
  ('MAX_REQUESTED_DISCOUNT_RT','요청 안 최대 할인율 (%)','Maximum Requested Discount Rate','INT','Y','','CK (0~100)','요청 완료 때 계산. 이 요청의 판매가 행 중 그 시점 정가 대비 가장 큰 할인율과 종료 변경 연장 행의 연장 구간 최대 할인율(`PRD_PRICE_END_CHANGE.EXTENDED_MAX_DISCOUNT_RT`) 중 큰 값 (컬럼 검토 PC-70 A, PC-189 A). 스타일 전체 특가 연장은 새 복귀 행(정가 금액, 0%)이 아니라 연장 대상 판매가 행의 연장 구간(기존 종료 ~ 새 종료) 최대 할인율을 넣는다 (PC-281 A). '
   '정가 행이 있으면 새 정가 구간에 걸치는 판매가 행(반영 중·예약·결재 대기, 다른 요청 포함)의 새 정가 대비 할인율도 넣는다 (PC-268 A). 결재 화면 표시용 값이고, 승인·반영 때 비교는 스타일별 결재 근거(`APPROVAL_BASIS_JSON`)의 정확한 값으로 한다 (PC-267 A, PC-275 A). 소수점 이하 올림으로 저장해 한도 초과 사실이 값에 드러나게 한다 (50.1% → 51). 결재 필요 여부는 이 값이 아니라 정확한 값으로 판단한다 (PC-81 A). '
   '판매가가 정가의 1% 미만이면(정가 100,000원, 판매가 500원 = 99.5%) 올림 값이 100이라 이 컬럼만 0~100이다. 정책 한도(`MAX_DISCOUNT_RT`, 0~99)와 결재 판단식은 그대로다 (PC-123 A).'),
  ('OVER_LIMIT_STYLE_CNT','할인 한도 초과 스타일 수','Discount Limit Exceeded Style Count','INT','Y','','CK (>= 0)','요청 완료 때 계산. 이 요청의 판매가 행(스타일 전체, 컬러)과 종료 변경 연장 행(`OVER_LIMIT_YN = Y`, PC-189 A) 중 하나라도 스타일별 할인 한도(없으면 기본 한도)를 넘는 스타일 수. 정가 행이 걸치는 판매가 행, 스타일 전체 특가 연장의 연장 구간 할인율도 센다 (PC-268 A, PC-281 A). 대상 스타일 수(`TARGET_STYLE_CNT`)와 단위가 같아 결재 화면에 “340개 중 12개 한도 초과”처럼 보인다. 한 스타일 안에서 몇 개 컬러가 넘었는지는 가격 이력 행을 조회한다 (PC-70 A, 컬럼 검토 PC-86 A로 `OVER_LIMIT_ROW_CNT` 판매가 행 수에서 변경). 초과 판단은 정확한 값 기준 (`PRD_STYLE.MAX_DISCOUNT_RT` 설명, PC-81 A).'),
  ('REQUEST_DEFAULT_MAX_DISCOUNT_RT','요청 당시 기본 최대 할인율 (%)','Default Maximum Discount Rate at Request','INT','Y','','CK (0~99)','요청 완료 때 정책값 `PRODUCT_POLICY.MAX_DISCOUNT_RATE_DEFAULT`를 복사. 한도가 나중에 바뀌어도 결재가 필요했던 근거가 남는다 (PC-70 A).'),
  ('APPROVAL_BASIS_JSON','스타일별 결재 근거','Per-Style Approval Basis JSON','JSON','Y','','','요청 완료 때 계산해 채우고 고치지 않는다. 할인율을 계산한 스타일마다 원소 1개: 스타일 ID, 최대 할인율(소수 둘째 자리, 결재 화면 표시용), 그 값이 나온 판매가 행·근거 정가 행 ID, 적용 한도와 출처(스타일 지정·회사 기본), 한도 초과 여부. 이 요청의 판매가 행, 정가 행이 걸치는 판매가 행(다른 요청 포함, PC-268 A), 종료 변경 연장 행, 스타일 전체 특가 연장 복귀 행(연장 구간의 최대 할인율, PC-281 A)의 스타일을 모두 담는다. '
 '승인 트랜잭션과 반영 스케줄러는 스타일마다 다시 계산해, 할인율이 요청 때보다 크거나 한도 초과가 아니던 스타일이 한도를 넘으면 막는다. 크기 비교는 저장한 할인율이 아니라 원소의 판매가 행·근거 정가 행 금액으로 나눗셈 없이 한다: 새 판매가 × 요청 때 정가 < 요청 때 판매가 × 새 정가이면 커진 것이다. 예: 129,000원·69,000원 그대로면 46.51 저장 값과 달라도 같다고 판정 (PC-280 A). 예: 코트 60%(한도 30%, 초과)·니트 30%(한도 35%) 요청에서 니트가 45%가 되면 요청 최대 60%는 그대로여도 승인하지 않는다 (PC-275 A). '
   '요청 최대 할인율·한도 초과 스타일 수는 결재 화면 표시용 요약이다. 340개 스타일 일괄 요청이면 원소 340개.'),
 ]),
 ('결재', [
  yn('APPROVAL_REQUIRED_YN','가격 변경 요청 결재 필요 여부','Price Change Request Approval Required Flag','N','이 요청에 최대 허용 할인율(`PRD_STYLE.MAX_DISCOUNT_RT`, NULL이면 정책값)을 넘는 행(판매가 행, 종료 변경 연장 행, 정가 행이 걸치는 판매가 행(PC-268 A), 스타일 전체 특가 연장의 연장 구간(PC-281 A))이 하나라도 있으면 Y. 앞당기기·처음 종료 정하기 행은 한도 검사를 하지 않는다 (PC-189 A). 저장 때 애플리케이션이 계산한다 (PC-48 재확인 A, PC-35 A 변경).'),
  ('PRICE_CHANGE_APPROVAL_STATUS_CD','가격 변경 요청 결재 상태 코드','Price Change Request Approval Status Code','VARCHAR(20)','N',"'NOT_REQUIRED'",'CK (값 목록)','결재 대기·반려·기한 경과 건의 행은 스케줄러가 반영하지 않는다. 반려하면 그 요청의 모든 미반영 행(복귀 행 포함)에 철회 정보를 채운다 (사유 `APPROVAL_REJECTED`, 철회 관리자 = 결재자). '
  '반려·결재 기한 경과로 반영 전 스타일 전체 특가 행이 철회되면 다른 요청의 연장 복귀 행도 같은 사유·관리자로 함께 철회하고, 그 요청의 상태는 바꾸지 않는다 (PC-293 A). 결재 대기 중 결재 기한(가격 이력 행의 가장 이른 적용 시작, 종료 변경 행의 가장 이른 반영 마감 `APPLY_DEADLINE_AT`, 이 요청이 종료 일시를 바꾸는 스타일 전체 판매가 행의 지금 종료 일시 중 가장 이른 쪽, PC-185 A, PC-277 A)이 지나면 승인할 수 없고, 배치가 상태를 기한 경과(`EXPIRED`)로 바꾸고 행을 철회한다 (사유 `APPROVAL_EXPIRED`, 철회 관리자 NULL) (컬럼 검토 PC-63 A). '
   '승인 트랜잭션은 대상 스타일 행을 잠근 뒤 이 요청의 판매가 행과 정가 행이 걸치는 판매가 행의 할인율을 그 시점 정가 행으로 다시 계산한다. 스타일별 결재 근거(`APPROVAL_BASIS_JSON`)의 근거 행 금액으로 비교해(PC-280 A) 할인율이 커지거나 한도 초과가 새로 생긴 스타일이 하나라도 있으면 승인할 수 없고 (PC-275 A), MD가 요청을 철회(사유 `DISCOUNT_BASIS_CHANGED`)한 뒤 다시 요청한다. '
   '예: 니트 네이비 특가 58,000원(정가 100,000원, 42%) 결재 대기 중 정가 116,000원이 예약되면 50%라 승인 불가. 종료 변경 행은 반영 때 따로 다시 계산한다(`PRD_PRICE_END_CHANGE`) (PC-267 A).'),
  ('APPROVED_BY_ADMIN_USER_ID','가격 변경 요청 결재 관리자 식별 번호','Price Change Request Approving Administrator Identifier',ID,'Y','',f'FK → {ADM}','승인 또는 반려한 관리자. 요청자와 달라야 한다 (CHECK). 결재 권한은 관리자 도메인 RBAC.'),
  ('APPROVAL_DECIDED_AT','가격 변경 요청 결재 처리 일시','Price Change Request Approval Decided At',TS,'Y','','',''),
  ('APPROVAL_COMMENT_CN','가격 변경 요청 결재 의견','Price Change Request Approval Comment','VARCHAR(334)','Y','','','반려면 필수(반려 사유), 승인이면 선택(조건부 승인 의견 등) (컬럼 검토 PC-72 A).'),
 ]),
 ('업로드 원본', [
  ('UPLOAD_FILE_URL','엑셀 업로드 원본 파일 경로','Upload Source File Path','VARCHAR(500)','Y','','','엑셀로 올린 요청이면 원본 파일의 저장소 상대 경로. NULL이면 화면 입력 또는 시스템. 오입력 사고 때 원본 확인용 (컬럼 검토 PC-73 A). 상품 미디어(`PRD_STYLE_MEDIA.MEDIA_URL`)와 같은 파일 저장소에 두고 분류어도 맞췄다 (PC-84 A로 `UPLOAD_FILE_PATH_VAL`에서 이름 변경). 파일은 가격 이력처럼 지우지 않는다. 개인정보가 없어 파기 의무가 없고, 가격 이력 행이 어떻게 만들어졌는지 보여 주는 보조 증빙이다 (PC-85 A).'),
  ('UPLOAD_FILE_HASH','엑셀 업로드 원본 파일 해시','Upload Source File Hash','BINARY(32)','Y','','','SHA-256. 파일 위변조 확인 (PC-73 A).'),
 ]),
 ('철회', [
  ('WITHDRAWN_AT','가격 변경 요청 전체 적용 전 철회 일시','Price Change Request Withdrawn Before Application At',TS,'Y','','','요청 전체를 거둬들인 사실. 아직 반영되지 않은 행만 철회되고, 각 행(가격 이력 행과 종료 변경 행, PC-183 A)에 같은 철회 정보를 복사한다. 일부 행만 철회하면 이 컬럼은 바뀌지 않는다 (컬럼 검토 PC-57 D). “예약 취소”는 고객 예약 판매와 헷갈려 “적용 전 철회”로 바꿨다 (PC-57-1 A).'),
  ('WITHDRAWN_BY_ADMIN_USER_ID','가격 변경 요청 전체 철회 관리자 식별 번호','Price Change Request Withdrawing Administrator Identifier',ID,'Y','',f'FK → {ADM}',''),
  ('PRICE_WITHDRAWAL_REASON_CD','가격 변경 요청 전체 철회 사유 코드','Price Change Request Withdrawal Reason Code','VARCHAR(30)','Y','','CK (값 목록)','회원 탈퇴 사유(`WITHDRAWAL_REASON`)와 구분하려고 `PRICE_`를 붙였다.'),
  ('PRICE_WITHDRAWAL_REASON_CN','가격 변경 요청 전체 철회 상세 사유','Price Change Request Withdrawal Reason Detail','VARCHAR(334)','Y','','','사유 코드가 기타(`OTHER`)이면 필수.'),
 ]),
 ],
 check=['`APPROVAL_REQUIRED_YN = \'N\'` ⇔ `PRICE_CHANGE_APPROVAL_STATUS_CD = \'NOT_REQUIRED\'`',
        '상태가 `APPROVED`, `REJECTED`이면 `APPROVED_BY_ADMIN_USER_ID`, `APPROVAL_DECIDED_AT` NOT NULL. `EXPIRED`이면 `APPROVED_BY_ADMIN_USER_ID` NULL, `APPROVAL_DECIDED_AT` NOT NULL (배치 처리 시각). 그 밖에는 둘 다 NULL (PC-63 A)',
        '`PRICE_CHANGE_APPROVAL_STATUS_CD = \'REJECTED\'`이면 `APPROVAL_COMMENT_CN` NOT NULL (PC-72 A)',
        '`PRICE_CHANGE_REQUEST_STATUS_CD = \'REQUESTED\'` ⇔ `REQUESTED_AT` NOT NULL. 작성 중이면 `APPROVAL_REQUIRED_YN = \'N\'`, 결재 상태 `NOT_REQUIRED` (PC-69 A)',
        '요청 완료면 `MAX_REQUESTED_DISCOUNT_RT`, `OVER_LIMIT_STYLE_CNT`, `REQUEST_DEFAULT_MAX_DISCOUNT_RT` NOT NULL. `APPROVAL_REQUIRED_YN = \'Y\'` ⇔ `OVER_LIMIT_STYLE_CNT > 0` (작성 중 제외) (PC-70 A, PC-86 A)', '`OVER_LIMIT_STYLE_CNT <= TARGET_STYLE_CNT` (PC-86 A)',
        '`UPLOAD_FILE_URL`과 `UPLOAD_FILE_HASH`는 함께 NULL이거나 함께 NOT NULL (PC-73 A)',
        '`TARGET_STYLE_CNT <= TARGET_PRICE_ROW_CNT`. 요청 완료면 `TARGET_STYLE_CNT >= 1` (PC-83 A)',
        '`APPROVED_BY_ADMIN_USER_ID <> REQUESTED_BY_ADMIN_USER_ID` (자기 결재 금지)',
        '`WITHDRAWN_AT`과 `PRICE_WITHDRAWAL_REASON_CD`는 함께 NULL이거나 함께 NOT NULL. 철회되었으면 사유가 `APPROVAL_EXPIRED`일 때만 `WITHDRAWN_BY_ADMIN_USER_ID` NULL, 그 밖에는 NOT NULL (PC-57-1 A, PC-63 A)', '`PRICE_WITHDRAWAL_REASON_CD = \'OTHER\'`이면 `PRICE_WITHDRAWAL_REASON_CN` NOT NULL',
        '`PRICE_WITHDRAWAL_REASON_CD NOT IN (\'DISCOUNT_BASIS_AUTO_WITHDRAWN\', \'APPLY_PERIOD_EXPIRED\')` (요청 단위 철회는 사람이 한다. 자동 철회는 가격 이력 행에만, PC-279 A, 적용 기간 경과 자동 철회 PC-290 A)'],
 idx=['UK `UK_PRD_PRICE_CHANGE_REQUEST_PRICE_CHANGE_REQUEST_NO`', 'IX `IX_PRD_PRICE_CHANGE_REQUEST_PRICE_CHANGE_APPROVAL_STATUS_CD` (결재 대기 목록)', 'IX `IX_PRD_PRICE_CHANGE_REQUEST_PRICE_CHANGE_REQUEST_STATUS_CD` (작성 중 목록)', 'IX `IX_PRD_PRICE_CHANGE_REQUEST_REQUESTED_BY_ADMIN_USER_ID`, `IX_PRD_PRICE_CHANGE_REQUEST_APPROVED_BY_ADMIN_USER_ID`, `IX_PRD_PRICE_CHANGE_REQUEST_WITHDRAWN_BY_ADMIN_USER_ID` (FK)'])

table(t='PRD_PRICE_HIST', ko='상품 가격 이력 (정가·판매가·SKU 추가 금액, 예약 포함)', en='Product Price History (List, Sale and SKU Extra Price, Including Reservations)',
 desc='가격 원장. 정가 행, 판매가 행, SKU 추가 금액 행 세 종류를 `PRICE_ROW_TYPE_CD`로 나눠 담는다 (컬럼 검토 PC-47 A, PC-60 D·재확인 A). 시점 가격은 실제 반영 시각(`APPLIED_AT`~`ENDED_AT`) 기준이다 (PC-67 C). 정가와 판매가를 다른 행으로 둬서, 따로 잡은 예약이 예약 당시의 정가를 복사해 나중에 정가를 되돌리는 일이 없다. 미래 적용 시작 일시로 예약하고, 시작 시각에 스케줄러가 스타일(정가, 판매가, 할인율, 최저가, 다음 예약)·컬러·SKU 캐시를 갱신한다 (상품 결정 8 B, 32 B, 컬럼 검토 PC-65 A, PC-76 A, PC-82 A). 할인 전 가격 표시와 표시·광고 '
      '기록의 근거라 모든 시점의 가격이 행으로 남도록 기간 공백을 두지 않는다 (PC-49 A). 같은 스타일에서 같은 적용 시작인 행(정가, 판매가, 컬러, SKU 추가 금액, 복귀 행)은 한 트랜잭션에서 함께 반영하고, 스타일·컬러·SKU 캐시는 마지막에 한 번 갱신한다. 따로 반영하면 중간에 “판매가 ≤ 정가” CHECK에 걸린다 (컬럼 검토 PC-77 A). 스타일을 출시 전 취소하면 미반영 행은 철회(사유 `PLAN_CHANGED`, 취소한 관리자)하고 이미 반영된 행은 `ENDED_AT`을 취소 시각으로 채운다 (PC-78 A). '
 '컬러 판매가 행의 컬러는 같은 스타일 소속이어야 해 복합 FK로 막고, SKU 추가 금액 행의 스타일은 서버가 SKU에서 찾아 넣는다. 스타일·컬러·SKU 현재가 캐시를 바꿀 때는 근거 행의 대상·행 종류·금액을 함께 대조한다 (PC-266 A). '
 '할인율은 정가와 판매가가 함께 정하므로, 정가 행 요청도 새 정가 구간에 걸치는 판매가 행의 할인율로 한도를 검사하고, 결재가 필요한 요청은 승인 트랜잭션에서 할인율을 다시 계산한다 (PC-267 A, PC-268 A). '
 '반영 때도 스케줄러가 스타일 행을 잠근 뒤, 적용 시작이 지난 미반영 행을 시작 순서대로 앞쪽에서 처리하고, 이 트랜잭션 반영 직후 유효할 정가·판매가 조합으로 판매가 행마다 할인율을 계산한다. 결재받은 스타일은 요청의 스타일별 결재 근거보다 크면, 결재가 없던 스타일은 한도를 넘으면 이번에 반영할 행 중 원인 행(판매가 행 또는 정가 행)을 반영하지 않고 철회한다(사유 `DISCOUNT_BASIS_AUTO_WITHDRAWN`, 철회 관리자 NULL, PC-279 A). '
 '철회한 판매가 행이 반영된 적 없는 특가면 그 특가의 복귀 행(같은 저장의 복귀 행과 `EXTENDED_SALE_PRICE_HIST_ID`가 그 특가를 가리키는 연장 복귀 행, 다른 요청 포함, PC-291 A)도 같은 사유로 함께 철회하고, 지금 유효한 가격은 그대로 두며, MD에게 알려 새 요청으로 다시 하게 한다. 예: 정가 116,000원 → 100,000원 예약이 철회된 채 42%로 결재받은 판매가 58,000원의 시작 시각이 오면 50%라 반영하지 않는다 (PC-276 A). '
 '스케줄러는 가격을 계산하기 전에 먼저 반영 전(`APPLIED_AT` NULL, 미철회)이고 적용 종료 일시가 이번 처리 시각 이하인 판매가 행(스타일 전체·컬러)을 사유 `APPLY_PERIOD_EXPIRED`(철회 관리자 NULL)로 철회하고, 특가가 반영된 적이 없으므로 그 특가의 복귀 행(같은 저장의 복귀 행과 `EXTENDED_SALE_PRICE_HIST_ID`가 그 특가를 가리키는 연장 복귀 행, 다른 요청 포함, PC-291 A)도 같은 사유로 철회한다. 지금 유효한 가격은 그대로 두고 MD에게 알린 뒤 남은 미반영 행만 처리한다. 예: 배치가 12-11부터 멈췄다가 12-15에 돌면 12-12~12-14 특가 70,000원과 12-14 복귀 행을 모두 철회하고 100,000원을 유지한다 (PC-290 A). '
 '그다음 할인율 판정보다 먼저 반영 직후 유효할 조합이 판매가 ≤ 정가인지 확인하고, 어기면 원인 행(판매가 행이면 그 행과 그 특가의 복귀 행(같은 저장 + 연장 복귀 행, PC-291 A), 정가 행이면 그 정가 행)을 같은 사유 `DISCOUNT_BASIS_AUTO_WITHDRAWN`(철회 관리자 NULL)으로 철회하고 기존 가격을 그대로 두며 MD에게 알린다. 통과한 조합에만 할인율 판정을 한다. 예: 정가 100,000원 인상 요청이 반려된 뒤 12-12 판매가 90,000원 행의 시각이 오면 정가 80,000원을 넘어 철회한다 (PC-288 B). '
 '다시 계산한 할인율이 그 행이 끝내는 지금 판매가 행의 할인율(반영 직후 정가 기준)보다 작거나 같으면(복귀 행 등 할인을 줄이는 행) 한도·결재 근거를 넘어도 철회하지 않고 반영한다. 예: 정가 100,000원·한도 30%에서 결재 없이 건 특가 70,000원(12-14 종료, 90,000원 복귀)이 12-12 정가 150,000원(결재) 뒤 12-14에 40%라도 지금 53.33%보다 작아 복귀한다 (PC-285 A).',
 basis='8 B, 32 B, 44 B, 컬럼 검토 PC-47~PC-53', pk='대리 PK `AUTO_INCREMENT`', cache='-', delete='삭제하지 않음 (원장). 시작 전 예약은 취소 일시로 표시', part='없음', keep='삭제하지 않음 (컬럼 검토 PC-16 A)', ldel=False,
 cols=[
 ('식별', [
  ('PRICE_HIST_ID','가격 이력 고유 식별 번호','Price History Unique Identifier',ID,'N','','PK, UK2','UK2 (`PRICE_HIST_ID`, `STYLE_ID`)는 스타일·스타일 컬러 현재가 복합 FK의 대상 (PC-266 A).'),
  fk('PRICE_CHANGE_REQUEST_ID','가격 변경 요청 식별 번호','Price Change Request Identifier','PRD_PRICE_CHANGE_REQUEST',extra='UK1',desc='이 행을 만든 요청. 단건이든 대량이든 모든 행은 요청 하나에 속한다 (PC-48 B, PC-55 재확인 A).'),
  fk('STYLE_ID','스타일 식별 번호','Style Identifier','PRD_STYLE',extra='UK1, UK2',desc='컬러 판매가 행과 SKU 추가 금액 행도 그 스타일을 넣는다 (건·스타일 단위 조회와 잠금용). '
     'SKU 추가 금액 행은 서버가 SKU → 스타일 컬러 → 스타일로 찾은 값을 넣는다(화면·엑셀 값을 쓰지 않음). 요청 완료와 반영 때 같은 검사를 하고 매일 검증 배치가 다시 본다 (PC-266 A).'),
  ('STYLE_COLOR_ID','스타일 컬러 식별 번호','Style Color Identifier',ID,'Y','','FK → `PRD_STYLE_COLOR` (복합 FK (`STYLE_ID`, 이 컬럼) → UK), UK1','판매가 행에서만 쓸 수 있다. NULL이면 스타일 전체 판매가, 값이 있으면 그 컬러만의 판매가로 스타일 판매가보다 우선한다. 컬러 판매가 행이 종료되면 스타일 전체 판매가로 돌아가므로 복귀 행이 필요 없다. 정가는 스타일 단위다 (컬럼 검토 PC-65 A). 스타일 전체 판매가를 바꿀 때 그 기간에 컬러 판매가 행이 있으면 저장 전에 목록을 보여 주고 MD가 컬러마다 “유지” 또는 “종료·철회”를 고른다. 실수로 한 컬러만 덜 할인되는 일을 막는다 (컬럼 검토 PC-68 A). '
    '복합 FK `FK_PRD_PRICE_HIST_STYLE_ID_STYLE_COLOR_ID` (`STYLE_ID`, `STYLE_COLOR_ID`) → 스타일 컬러 UK (`STYLE_ID`, `STYLE_COLOR_ID`)로 다른 스타일의 컬러를 막는다. 예: 코트 `STYLE_ID` = 1에 니트 네이비 `STYLE_COLOR_ID` = 3이면 거절 (PC-266 A).'),
  fk('SKU_ID','SKU 식별 번호','SKU Identifier','PRD_SKU',null='Y',extra='UK1',desc='SKU 추가 금액 행에서만 채운다 (PC-47 A). 이 SKU가 `STYLE_ID`의 스타일 소속인지는 `STYLE_ID` 설명대로 서버가 기록하고 검사한다. SKU에는 스타일 ID가 없어 복합 FK로 막지 않는다 (PC-266 A).'),
  ('PRICE_ROW_TYPE_CD','가격 이력 행 종류 코드','Price History Row Type Code','VARCHAR(20)','N','','UK1, CK (값 목록)','정가 행, 판매가 행, SKU 추가 금액 행. 종류별 필수 금액은 CHECK로 나눈다. 기간 겹침·공백 검사도 종류별로 따로 한다 (PC-60 재확인 A).'),
 ]),
 ('가격·기간', [
  ('LIST_PRICE_AMT','적용 정가 (원화)','List Price at Application (KRW)',AMT,'Y','','CK (> 0, 10원 단위)','정가 행에서만 필수 (CHECK). 정가의 원천이고, 정가 변경도 이 행으로 예약한다 (PC-32 A). 할인 전 가격 증빙. 정가를 올릴 때 판매가도 함께 올리려면 같은 건에 판매가 행을 함께 만든다. 판매가 행이 없으면 오른 정가 대비 할인으로 표시되므로 저장 전에 애플리케이션이 알린다. 최초 등록(`INITIAL`)은 정가 행과 판매가 행을 함께 만든다 (PC-60 재확인 A). '
    '요청 완료 때 새 정가 구간에 걸치는 판매가 행(반영 중·예약·결재 대기, 다른 요청 포함)의 할인율도 계산해 요청의 최대 할인율·결재 필요 여부에 넣는다. 예: 판매가 109,000원이 반영 중인 니트 정가를 129,000원 → 159,000원으로 올리면 31%가 되어 한도 30%를 넘으므로 결재를 받는다 (PC-268 A).'),
  ('SALE_PRICE_AMT','판매가 (원화)','Sale Price Amount (KRW)',AMT,'Y','','CK (> 0, 10원 단위)','판매가 행에서만 필수 (CHECK). “판매가 ≤ 그 시점 정가”는 행이 달라 CHECK로 걸 수 없어 저장 때 애플리케이션이 검사한다. 정가를 내리는 예약을 저장할 때도 그 뒤 판매가 행이 새 정가보다 높으면 거부한다 (PC-5 A 변경, PC-60 재확인 A). '
    'MD가 정가 행을 손으로 철회할 때(행 단위·요청 단위)도 철회로 정가가 내려가는 구간의 판매가 행(반영 중·예약·결재 대기, 다른 요청 포함)이 남은 정가보다 높으면 목록을 보여 주고 거부하며, MD는 그 판매가 행을 먼저 또는 함께 철회한다. 반려·결재 기한 경과·자동 철회로 정가 행이 빠지는 경우는 막지 않고 반영 때 판매가 ≤ 정가 확인이 처리한다. 예: 정가 80,000원·판매가 70,000원에서 12-10 정가 100,000원 예약과 12-12 판매가 90,000원 예약이 있으면 정가 예약만 철회할 수 없다 (PC-287 A).'),
  ('EXTRA_PRICE_AMT','SKU 추가 금액 (원화)','SKU Extra Price Amount (KRW)',AMT,'Y','','CK (>= 0, 10원 단위)','SKU 추가 금액 행에서만 필수 (CHECK). 적용 시각에 `PRD_SKU.EXTRA_PRICE_AMT` 캐시를 갱신한다 (PC-47 A).'),
  ('APPLY_START_AT','적용 시작 일시','Apply Start At',TS,'N','','UK1','미래 값이면 예약.'),
  ('APPLY_END_AT','적용 종료 일시','Apply End At',TS,'Y','','','NULL이면 같은 종류의 다음 행까지. 판매가 행에만 넣을 수 있다 (정가 행은 기간 한정이 없다, CHECK). 스타일 전체 판매가 행에 값을 넣으면 그 시각부터 시작하는 판매가 복귀 행(사유 `RESTORE`)을 같은 저장에서 함께 만들고, 공백이 생기면 저장을 거부한다 (PC-49 A). '
    '컬러 판매가 행에는 복귀 행을 만들지 않는다. 종료 시각이 되면 스케줄러가 한 트랜잭션에서 이 행의 `ENDED_AT`을 채우고, 컬러 가격 캐시(`PRD_STYLE_COLOR`의 `CURRENT_SALE_PRICE_AMT`, `CURRENT_PRICE_HIST_ID`)를 그 시각에 유효한 스타일 전체 판매가 행으로 바꾸며, 스타일 최저가 캐시를 다시 계산한다. '
    '그 사이 스타일 판매가가 바뀌었으면 바뀐 값을 따른다 (PC-119 A, PC-65 A). '
    '기간 겹침과 공백은 행 종류별로, 대상 단위(스타일 전체, 컬러, SKU)마다 스타일 행을 잠그고 검사한다. 컬러 판매가 행은 종료 뒤 스타일 전체 판매가로 돌아가므로 공백 검사 대상이 아니다 (PC-65 A) (인덱스로는 막을 수 없음, PC-60 재확인 A). 아직 끝나지 않은 판매가 행은 이 값만 바꿀 수 있다 (할인 연장·조기 종료, 컬러 예외 조기 종료). 원장 원칙의 유일한 예외이고, 처음 고지한 값은 `ORIGINAL_APPLY_END_AT`에, 변경 요청은 `APPLY_END_CHANGE_REQUEST_ID`에 남긴다. '
    '변경은 새 가격 변경 요청으로 하고 한도를 넘으면 결재를 받는다 (PC-71 A). 스타일 전체 판매가 행의 복귀 행은 새 종료 시각으로 요청 저장 때 새로 만들고, 이 행의 종료 일시 변경과 기존 복귀 행 철회(사유 `DISCOUNT_EXTENDED`)는 승인 트랜잭션(결재가 필요 없으면 요청 완료 트랜잭션)에서 스타일 행을 잠근 뒤 함께 한다. 결재 대기·반려·기한 경과 동안 기존 복귀 행은 살아 있어 원래 종료 시각에 복귀한다. '
    '새 복귀 행은 연장 대상 행(`EXTENDED_SALE_PRICE_HIST_ID`)과 대체할 기존 복귀 행(`REPLACED_RESTORE_PRICE_HIST_ID`)을 가리키고, 연장 구간 할인율로 한도·결재를 받는다 (PC-281 A). 요청의 결재 기한에는 이 행의 지금 종료 일시가 들어가고, 승인 때 기존 복귀 행이 이미 반영됐거나 철회됐으면 승인하지 않는다. 예: 니트 특가 12-07 종료 → 12-14 연장 요청이 반려되면 12-07 복귀 행이 그대로 129,000원으로 돌린다 (PC-66 A, PC-277 A로 철회 시점 변경). '
    '앞당기기는 새 종료에 시작하는 복귀 행을 만들고 기존 복귀 행을 대체로 철회하며, 종료 없이 시작한 할인은 새 복귀 행만 만든다. 둘 다 한도 검사와 결재가 없다. 예: 12-20 종료 니트 특가를 12-15로 앞당기면 이 값이 12-15가 되고 처음 고지한 12-20은 `ORIGINAL_APPLY_END_AT`에 남는다 (PC-345 A). '
    '컬러 판매가 행은 복귀 행이 없어, 요청의 종료 변경 행(`PRD_PRICE_END_CHANGE`)에 대상 행과 변경 전·후 종료 일시를 두고 승인 뒤 반영한다 (PC-120 A).'),
  ('ORIGINAL_APPLY_END_AT','처음 고지한 적용 종료 일시','Originally Announced Apply End At',TS,'Y','','','종료 시각을 처음 바꿀 때 바꾸기 전 값을 복사한다. 여러 번 바꿔도 처음 값만 둔다 (중간 값은 데이터 변경 감사 로그). NULL이면 처음에는 종료 없이 고지했거나 바꾼 적이 없다. “12/7까지 고지 → 12/14로 연장” 같은 표시·광고 증빙 (PC-66 A).'),
  fk('APPLY_END_CHANGE_REQUEST_ID','종료 변경 근거 가격 변경 요청 식별 번호','Apply End Change Request Identifier','PRD_PRICE_CHANGE_REQUEST',null='Y',desc='마지막으로 종료 시각을 바꾼 요청. 변경 일시·요청자·결재는 그 요청에 있다. 그 요청이 만든 새 복귀 행도 같은 요청에 속한다. 결재가 필요한 종료 변경은 승인 뒤에 이 행에 반영한다 (컬럼 검토 PC-71 A, PC-66 A의 변경 일시·변경 관리자 컬럼을 대체). '
       '컬러 판매가 행은 그 요청의 종료 변경 행(`PRD_PRICE_END_CHANGE`)이 어느 시각으로 바꾸는지 가진다 (PC-120 A).'),
  ('APPLY_END_CHANGED_AT','적용 종료 일시 변경 일시','Apply End Changed At',TS,'Y','','','종료 시각을 실제로 바꾼 시각 (결재가 필요하면 승인 뒤 반영한 시각). 여러 번 바꾸면 마지막 값. 변경 관리자는 근거 요청의 요청 관리자로 읽는다 (컬럼 검토 PC-71-1 A).'),
 ]),
 ('변경 정보', [
  ('PRICE_CHANGE_REASON_CD','가격 변경 사유 코드','Price Change Reason Code','VARCHAR(30)','N','','CK (값 목록)','사유의 원천. 한 건 안에서도 행마다 다를 수 있다 (마크다운 건의 복귀 행 등). 사유에 걸린 CHECK 때문에 행에 둔다 (PC-54 A).'),
  ('MARKDOWN_ROUND_SN','마크다운 차수','Markdown Round Sequence Number','INT','N','0','CK (>= 0)','0 = 마크다운 아님, 1 = 1차, 2 = 2차. 이 변경의 사실로 기록하고 스타일에서는 현재 적용 행으로 읽는다. 원래 가격으로 되돌리면 0인 행이 된다 (PC-37 B).'),
  fk('CORRECTED_PRICE_HIST_ID','정정 대상 가격 이력 식별 번호','Corrected Price History Identifier','PRD_PRICE_HIST',null='Y',desc='사유가 오류 정정(`CORRECTION`)이면 잘못 입력된 행. 오입력 기간을 할인 전 가격 계산과 손실 집계에서 뺄 때 쓴다 (PC-51 B).'
       ' 자기 행을 가리키지 않는지는 애플리케이션이 넣고 고칠 때 검사하고, 매일 검증 배치가 확인한다. MySQL CHECK는 `AUTO_INCREMENT` 컬럼(자기 ID)을 쓸 수 없어 CHECK를 두지 않는다 (PC-118 A, 주문 OC-253 A와 같음).'),
  fk('PREVIOUS_PRICE_HIST_ID','복귀 기준 가격 이력 식별 번호','Previous Price History Identifier','PRD_PRICE_HIST',null='Y',desc='사유가 이전 가격 복귀(`RESTORE`)이면 돌아가는 기준 행. “할인 직전 가격” 증빙 (PC-51 B).'
       ' 자기 행을 가리키지 않는지는 애플리케이션이 넣고 고칠 때 검사하고, 매일 검증 배치가 확인한다. MySQL CHECK는 `AUTO_INCREMENT` 컬럼(자기 ID)을 쓸 수 없어 CHECK를 두지 않는다 (PC-118 A, 주문 OC-253 A와 같음).'),
  ('EXTENDED_SALE_PRICE_HIST_ID','연장 대상 판매가 이력 식별 번호','Extended Sale Price History Identifier',ID,'Y','','FK → `PRD_PRICE_HIST` (복합 FK (이 컬럼, `STYLE_ID`) → UK), IX','스타일 전체 특가 연장으로 만든 복귀 행이면 종료 일시를 늘리는 대상 판매가 행(스타일 전체 판매가 행). 같은 스타일 행만 가리킨다. 이 특가가 반영 전에 어떤 경로로든 철회되면(자동 철회, MD 철회, 반려, 결재 기한 경과, 다른 변경으로 대체) 이 복귀 행도 같은 사유·관리자로 함께 철회한다(다른 요청이라도, PC-291 A, PC-292 A, PC-293 A). 요청 완료 때 이 행의 기존 종료 ~ 새 종료 구간 최대 할인율을 결재 근거에 넣는다. '
     '승인(결재 불필요면 요청 완료) 트랜잭션은 스타일 행을 잠근 뒤 대상 행이 끝나지 않고 철회되지 않았으며 종료 일시가 대체할 복귀 행의 적용 시작과 같은지 확인한다. '
     '같은 트랜잭션에서 이 행이 스타일 전체 판매가 행(`SALE_PRICE`, 컬러 NULL, 사유 `RESTORE` 아님)인지 확인하고(요청 저장 때도, 매일 검증 배치도 대조, PC-283 A), 결재가 필요한 요청이면 기존 종료 ~ 새 종료 구간 최대 할인율을 그 시점 정가 행으로 다시 계산해 결재 근거 금액과 정수 곱셈으로 비교하고 커지거나 한도 초과가 새로 생기면 요청 전체를 승인하지 않는다(기존 종료 일시와 기존 복귀 행 유지, PC-282 A). '
     '예: 니트 58,000원 특가 12-07 종료 → 12-14 연장이면 새 복귀 행(12-14)이 이 특가 행을 가리키고 12-07~12-14의 42%로 결재를 받는다 (PC-281 A). '
     '스타일 전체 특가의 앞당기기와 처음 종료 정하기로 만든 복귀 행도 이 칸으로 대상 판매가 행을 가리킨다. 할인이 줄어드는 변경이라 할인율 계산과 결재는 없고, 대상 확인과 함께 철회 규칙은 연장과 같다 (PC-345 A).'),
  ('REPLACED_RESTORE_PRICE_HIST_ID','대체할 기존 복귀 이력 식별 번호','Replaced Restore Price History Identifier',ID,'Y','','FK → `PRD_PRICE_HIST` (복합 FK (이 컬럼, `STYLE_ID`) → UK), IX','스타일 전체 특가 연장으로 만든 복귀 행이면 승인 때 철회(사유 `DISCOUNT_EXTENDED`)할 기존 복귀 행. 승인 트랜잭션에서 그 행이 반영·철회되지 않았는지 확인하고, 하나라도 다르면 승인하지 않는다. 그 행이 스타일 전체 복귀 행(`SALE_PRICE`, 컬러 NULL, 사유 `RESTORE`)이고 적용 시작이 연장 대상 행의 지금 종료 일시와 같은지도 같은 잠금 안에서 확인한다(요청 저장 때도, 매일 검증 배치도 대조, PC-283 A). '
     '앞당기기면 기존 복귀 행을 사유 `SUPERSEDED`(대체한 행 = 새 복귀 행)로 철회하고, 처음 종료 정하기면 기존 복귀 행이 없어 이 칸만 NULL이다 (PC-345 A). '
     '반려·기한 경과면 그 행은 그대로 남아 원래 종료 시각에 복귀한다 (PC-277 A, PC-281 A). 자기 행을 가리키지 않는지는 애플리케이션 검사와 매일 검증 배치 (PC-118 A).'),
 ]),
 ('반영·종료·철회', [
  ('APPLIED_AT','캐시 반영 일시','Cache Applied At',TS,'Y','','','스케줄러가 실제로 캐시에 반영한 시각. 적용 시작이 지났는데 NULL이고 철회되지 않았으며 작성 중·결재 대기가 아닌 요청의 행은 반영 실패로 감시한다 (PC-63 A, PC-69 A, 문구 PC-82 A). 실제 화면 반영 시각 증빙 (PC-50 A). 시점 가격은 예정 시각이 아니라 이 실제 반영 시각 기준이다 (PC-67).'),
  ('ENDED_AT','실제 종료 일시','Actually Ended At',TS,'Y','','','이 행이 실제로 끝난 시각. 같은 대상·같은 종류의 다음 행이 반영될 때 그 반영 시각으로 채운다. 컬러 판매가 행이 종료 시각에 이르러 스타일 전체 판매가로 돌아갈 때는 스케줄러가 그 시각에 채우고, 같은 트랜잭션에서 컬러 가격 캐시를 바꾼다 (PC-119 A). NULL이면 아직 적용 중이거나 반영 전. '
    '판매가 행이 반영됐고(`APPLIED_AT` NOT NULL) 적용 종료 일시가 지났는데 이 값이 NULL이고 철회되지 않았으면(다음 행이 철회돼 반영되지 못함) 반영 실패 감시가 MD에게 종료 지연으로 알리고, 가격은 자동으로 바꾸지 않는다. 반영되지 않은 행은 `APPLIED_AT`의 반영 실패 감시만 잡는다 (PC-286 A, PC-289 A). 시점 가격 조회: `APPLIED_AT <= t AND (ENDED_AT IS NULL OR t < ENDED_AT)` (컬럼 검토 PC-67 C).'),
  ('WITHDRAWN_AT','적용 전 철회 일시','Withdrawn Before Application At',TS,'Y','','','관리자가 반영 전에 이 행을 거둬들인 시각 (입력 오류, 계획 변경, 할인 연장 때 복귀 행만 철회 등). 원장이라 지우지 않고 표시한다. 가격 변경 요청 전체 철회면 그 요청의 철회 정보를 복사한다 (PC-57 D, PC-57-1 A). '
    'MD가 반영 전 스타일 전체 특가 행을 철회하면(행 단위·요청 단위) 같은 트랜잭션에서 그 특가의 복귀 행(같은 저장 + 연장 복귀 행, 다른 요청 포함)을 같은 사유·관리자로 함께 철회하고, 철회 화면에 함께 철회될 복귀 행 목록을 보여 준다. 예: 12-12 시작 니트 특가를 12-10에 철회하면 12-14 복귀 행도 철회된다 (PC-292 A). 이 규칙은 철회 경로와 상관없이 적용한다: 반영 전 특가 행이 어떤 경로로든(자동 철회, MD 철회, 반려, 결재 기한 경과, 다른 변경으로 대체) 철회되면 그 특가의 반영 전 복귀 행을 같은 사유·관리자로 함께 철회한다 (PC-293 A).'),
  ('WITHDRAWN_BY_ADMIN_USER_ID','철회 관리자 식별 번호','Withdrawing Administrator Identifier',ID,'Y','',f'FK → {ADM}','시스템 수정자 컬럼은 다음 수정 때 덮어쓰이므로 원장에 따로 남긴다 (PC-52 A).'),
  ('PRICE_WITHDRAWAL_REASON_CD','철회 사유 코드','Withdrawal Reason Code','VARCHAR(30)','Y','','CK (값 목록)',''),
  ('PRICE_WITHDRAWAL_REASON_CN','철회 상세 사유','Withdrawal Reason Detail','VARCHAR(334)','Y','','','사유 코드가 기타(`OTHER`)이면 필수.'),
  fk('SUPERSEDED_BY_PRICE_HIST_ID','대체한 가격 이력 식별 번호','Superseding Price History Identifier','PRD_PRICE_HIST',null='Y',desc='다른 요청과 기간이 겹쳐 “기존 예약 철회”를 골랐을 때, 이 행을 대체한 새 행. 반영 전 스타일 전체 특가 행이 이렇게 대체되면 그 특가의 복귀 행(같은 저장 + 연장 복귀 행)도 사유 `SUPERSEDED`와 같은 대체 행으로 함께 철회한다 (PC-293 A). 저장 전에 겹치는 스타일 목록을 보여 주고 MD가 스타일마다 “이번 요청에서 제외” 또는 “기존 예약 철회”를 고른다. 겹침 검사에는 결재 대기 행도 포함한다 (PC-58 A).'
       ' 자기 행을 가리키지 않는지는 애플리케이션이 넣고 고칠 때 검사하고, 매일 검증 배치가 확인한다. MySQL CHECK는 `AUTO_INCREMENT` 컬럼(자기 ID)을 쓸 수 없어 CHECK를 두지 않는다 (PC-118 A, 주문 OC-253 A와 같음).'),
 ]),
 ],
 check=['행 종류 (PC-47 A, PC-60 재확인 A): `LIST_PRICE`이면 `LIST_PRICE_AMT`만 NOT NULL이고 `SKU_ID`, `APPLY_END_AT` NULL. `SALE_PRICE`이면 `SALE_PRICE_AMT`만 NOT NULL이고 `SKU_ID` NULL. `STYLE_COLOR_ID`는 `SALE_PRICE` 행에서만 NOT NULL 가능 (PC-65 A). `SKU_EXTRA_PRICE`이면 `SKU_ID`, `EXTRA_PRICE_AMT`만 NOT NULL (나머지 금액 NULL)',
        '사유 `MARKDOWN`, `RESTORE`는 `SALE_PRICE` 행에만',
        '사유 `EXTRA_PRICE_CHANGE`는 `SKU_EXTRA_PRICE` 행에만 (PC-165 A)',
        '`APPLY_START_AT < APPLY_END_AT`. 판매가 ≤ 정가는 행이 달라 애플리케이션 검사 (PC-5 A 변경, PC-60 재확인 A)',
        '`MOD(LIST_PRICE_AMT, 10) = 0`, `MOD(SALE_PRICE_AMT, 10) = 0`, `MOD(EXTRA_PRICE_AMT, 10) = 0` (PC-39 A)',
        '`PRICE_CHANGE_REASON_CD = \'MARKDOWN\'`이면 `MARKDOWN_ROUND_SN >= 1` (PC-37 B)',
        '`PRICE_CHANGE_REASON_CD = \'CORRECTION\'` ⇔ `CORRECTED_PRICE_HIST_ID` NOT NULL, `PRICE_CHANGE_REASON_CD = \'RESTORE\'` ⇔ `PREVIOUS_PRICE_HIST_ID` NOT NULL (PC-51 B)',
        '`REPLACED_RESTORE_PRICE_HIST_ID` NOT NULL이면 `EXTENDED_SALE_PRICE_HIST_ID` NOT NULL이고, `EXTENDED_SALE_PRICE_HIST_ID` NOT NULL이면 `PRICE_CHANGE_REASON_CD = \'RESTORE\'` (스타일 전체 특가 종료 변경의 복귀 행, PC-281 A. 처음 종료 정하기는 대체할 복귀 행이 없어 앞 칸만 NULL, PC-345 A)',
        '`WITHDRAWN_AT`과 `PRICE_WITHDRAWAL_REASON_CD`는 함께 NULL이거나 함께 NOT NULL. 철회되었으면 사유가 `APPROVAL_EXPIRED`, `DISCOUNT_BASIS_AUTO_WITHDRAWN`(배치 자동 철회), `APPLY_PERIOD_EXPIRED`(적용 기간 경과 자동 철회, PC-290 A)일 때 `WITHDRAWN_BY_ADMIN_USER_ID` NULL, 그 밖의 사유(`DISCOUNT_BASIS_CHANGED` MD 수동 철회 포함)는 NOT NULL (PC-52 A, PC-57-1 A, PC-63 A, PC-279 A, 한 문장으로 PC-284 A)',
        '`PRICE_WITHDRAWAL_REASON_CD = \'OTHER\'`이면 `PRICE_WITHDRAWAL_REASON_CN` NOT NULL',
        '`PRICE_WITHDRAWAL_REASON_CD = \'SUPERSEDED\'` ⇔ `SUPERSEDED_BY_PRICE_HIST_ID` NOT NULL (PC-58 A)',
        '`APPLIED_AT`과 `WITHDRAWN_AT`은 동시에 NOT NULL일 수 없다 (반영된 행은 철회 불가)',
        '`ENDED_AT` NOT NULL이면 `APPLIED_AT` NOT NULL이고 `APPLIED_AT <= ENDED_AT` (PC-67 C)',
        '`APPLY_END_CHANGE_REQUEST_ID`와 `APPLY_END_CHANGED_AT`은 함께 NULL이거나 함께 NOT NULL (PC-71-1 A). `APPLY_END_CHANGE_REQUEST_ID` NOT NULL이면 `PRICE_ROW_TYPE_CD = \'SALE_PRICE\'`. `ORIGINAL_APPLY_END_AT` NOT NULL이면 `APPLY_END_CHANGE_REQUEST_ID` NOT NULL (처음에 종료 없이 고지했다가 종료를 정하면 처음 값이 NULL이라 한 방향만, PC-66 A, PC-71 A)'],
 idx=['UK `UK_PRD_PRICE_HIST_PCR_ID_STY_ID_SC_ID_SKU_ID_PRT_CD_APL_ST_AT` (원래 이름 `UK_PRD_PRICE_HIST_PRICE_CHANGE_REQUEST_ID_STYLE_ID_STYLE_COLOR_ID_SKU_ID_PRICE_ROW_TYPE_CD_APPLY_START_AT`, MY-6 A): 함수 UK (`PRICE_CHANGE_REQUEST_ID`, `STYLE_ID`, `(COALESCE(STYLE_COLOR_ID, 0))`, `(COALESCE(SKU_ID, 0))`, `PRICE_ROW_TYPE_CD`, `APPLY_START_AT`). '
      '모든 행에 컬러나 SKU 중 NULL인 칸이 있어 MySQL 일반 UK로는 아무 중복도 막지 못하므로 NULL을 0으로 바꿔 비교한다. ID는 `AUTO_INCREMENT`라 1부터여서 0과 겹치지 않는다 (PC-113 A, MY-8 A). '
      '(같은 건 안 중복 차단. 정가 행과 판매가 행이 같은 시각에 함께 생기므로 행 종류 포함 (PC-60 재확인 A). 같은 저장에서 만드는 복귀 행이 있어 적용 시작 일시를 포함, PC-53 A·PC-49 A)',
      'IX `IX_PRD_PRICE_HIST_APPLY_START_AT_APPLIED_AT` (스케줄러가 전체에서 반영할 행 조회, PC-53 A)',
      'IX `IX_PRD_PRICE_HIST_STYLE_ID_PRICE_ROW_TYPE_CD_APPLIED_AT_ENDED_AT` (시점 가격 조회, PC-67 C)', 'IX `IX_PRD_PRICE_HIST_APPLY_END_CHANGE_REQUEST_ID` (FK)',
      'IX `IX_PRD_PRICE_HIST_STYLE_ID_PRICE_ROW_TYPE_CD_APPLY_START_AT`, `IX_PRD_PRICE_HIST_STYLE_COLOR_ID_APPLY_START_AT`, `IX_PRD_PRICE_HIST_SKU_ID_APPLY_START_AT` (종류별 기간 조회·겹침 검사, “그 시점 정가·판매가” 조회)',
      'IX `IX_PRD_PRICE_HIST_CORRECTED_PRICE_HIST_ID`, `IX_PRD_PRICE_HIST_PREVIOUS_PRICE_HIST_ID`, `IX_PRD_PRICE_HIST_WITHDRAWN_BY_ADMIN_USER_ID`, `IX_PRD_PRICE_HIST_SUPERSEDED_BY_PRICE_HIST_ID` (FK)',
      'UK `UK_PRD_PRICE_HIST_PRICE_HIST_ID_STYLE_ID` (`PRICE_HIST_ID`, `STYLE_ID`) (스타일·스타일 컬러 현재가 복합 FK가 가리키는 대상. 다른 스타일의 가격 행을 막는다, PC-266 A)',
      'IX `IX_PRD_PRICE_HIST_STYLE_ID_STYLE_COLOR_ID` (`STYLE_ID`, `STYLE_COLOR_ID`) (컬러 복합 FK `FK_PRD_PRICE_HIST_STYLE_ID_STYLE_COLOR_ID`의 인덱스, PC-266 A)',
      'IX `IX_PRD_PRICE_HIST_EXTENDED_SALE_PRICE_HIST_ID_STYLE_ID` (`EXTENDED_SALE_PRICE_HIST_ID`, `STYLE_ID`), `IX_PRD_PRICE_HIST_REPLACED_RESTORE_PRICE_HIST_ID_STYLE_ID` (`REPLACED_RESTORE_PRICE_HIST_ID`, `STYLE_ID`) (복합 FK `FK_PRD_PRICE_HIST_EXTENDED_SALE_PRICE_HIST_ID_STYLE_ID`, `FK_PRD_PRICE_HIST_REPLACED_RESTORE_PRICE_HIST_ID_STYLE_ID`의 인덱스, PC-281 A)'])

table(t='PRD_PRICE_END_CHANGE', ko='가격 종료 변경 (컬러 특가 연장·조기 종료 요청 대상)', en='Price Apply End Change (Color Special Price Extension and Early End)',
 desc=('가격 변경 요청 안에서 컬러 판매가 행의 종료 일시를 바꾸는 행 1개 = 1행 (컬럼 검토 PC-120 A, PC-181 A로 별도 테이블 유지). 스타일 전체 판매가 행은 새 복귀 행(적용 시작 = 새 종료 일시)이 변경 내용을 가지지만, 컬러 판매가 행은 복귀 행이 없어(PC-119 A) 결재 대기 중 "어느 행을 언제로" 바꾸는지 여기에 둔다. '
       '예: 네이비 특가(11-07 종료)를 11-14로 연장하는 요청이 한도를 넘어 결재 대기면 이 행이 대상 행과 11-07 → 11-14를 가진다. 컬러 30개를 함께 연장하면 요청 1건에 이 행 30개다. '
       '요청 완료 때 연장 구간(지금 종료 ~ 새 종료)도 기간 겹침 검사(PC-58 A, 결재 대기 행 포함)를 하고, 같은 컬러의 다른 특가 예약과 겹치는 행은 이번 요청에서 뺀다. 연장을 살리려면 MD가 다른 예약을 그 요청에서 먼저 철회한다 (PC-186 A). '
       '반영(결재 불필요면 요청 완료 때, 결재가 필요하면 승인 트랜잭션 안에서)은 스타일 행을 잠근 뒤 대상 행의 지금 종료 일시와 마지막 종료 변경 요청이 이 행의 변경 전 값·직전 종료 변경 요청과 같은지(`<=>`, NULL끼리 같음) 확인하고(PC-184 A), 반영 마감 전인지, 대상 행이 끝나거나 철회되지 않았는지, 다른 특가와 겹치지 않는지 다시 본다. 연장 행이면 그 시점 정가 행으로 연장 구간 최대 할인율과 적용 한도를 다시 계산해, 결재 근거(`EXTENDED_MAX_DISCOUNT_RT`)보다 크거나 결재 없이 완료된 행(`OVER_LIMIT_YN = N`)이 한도를 넘게 되면 반영하지 않는다(`DISCOUNT_BASIS_CHANGED`). 요청 당시 근거 컬럼은 고치지 않는다 (PC-267 A). '
       '모두 맞으면 대상 행의 `APPLY_END_AT`, `ORIGINAL_APPLY_END_AT`(처음 바꿀 때만), `APPLY_END_CHANGE_REQUEST_ID`, `APPLY_END_CHANGED_AT`과 이 행의 상태 `APPLIED`·반영 일시를 함께 쓴다 (PC-71 A, PC-66 A). '
       '하나라도 다르면 이 행만 반영하지 않음(`NOT_APPLIED`)으로 끝내고 사유를 남긴다. 자동으로 다시 하지 않고, 새 요청으로 다시 하며 재요청 행이 이 행을 가리킨다 (PC-182 A, PC-190 A, PC-191 A).'),
 basis='32 B, 컬럼 검토 PC-65 A, PC-66 A, PC-71 A, PC-119 A, PC-120 A, PC-181~PC-190 A', pk='대리 PK `AUTO_INCREMENT`', cache='-', delete='삭제하지 않음 (가격 변경 요청의 하위 행, 원장과 같음)', part='없음', keep='삭제하지 않음 (가격 이력과 같음, PC-16 A)', ldel=False,
 cols=[
 ('식별', [
  ('PRICE_END_CHANGE_ID','가격 종료 변경 고유 식별 번호','Price Apply End Change Unique Identifier',ID,'N','','PK','`AUTO_INCREMENT`.'),
  fk('PRICE_CHANGE_REQUEST_ID','가격 변경 요청 식별 번호','Price Change Request Identifier','PRD_PRICE_CHANGE_REQUEST',extra='UK1',desc='이 종료 변경을 담은 요청. 요청 전체 철회·반려·결재 기한 경과는 이 행의 철회 컬럼에 복사한다 (PC-57-1 A, PC-63 A, PC-183 A).'),
  fk('PRICE_HIST_ID','대상 가격 이력 식별 번호','Target Price History Identifier','PRD_PRICE_HIST',extra='UK1',desc='종료 일시를 바꿀 컬러 판매가 행(`PRICE_ROW_TYPE_CD = SALE_PRICE`, `STYLE_COLOR_ID` NOT NULL). 끝나지 않았고 철회되지 않은 행이어야 한다. 테이블을 넘는 조건이라 애플리케이션이 요청 완료 때와 반영 때 검사한다 (PC-120 A).'),
 ]),
 ('변경 내용', [
  ('BEFORE_APPLY_END_AT','변경 전 적용 종료 일시','Apply End At Before Change',TS,'Y','','','요청 완료 때 대상 행의 `APPLY_END_AT`을 복사한다. NULL이면 처음에 종료 없이 고지한 행이다. 반영 때 대상 행의 지금 값과 다르면 반영하지 않는다 (PC-120 A).'),
  ('AFTER_APPLY_END_AT','변경 후 적용 종료 일시','Apply End At After Change',TS,'N','','','연장이면 변경 전보다 늦고, 조기 종료면 이르다. 할인 한도 검사는 연장 행만 이 값까지의 구간으로 한다 (PC-71 A, PC-189 A).'),
  ('END_CHANGE_TYPE_CD','종료 변경 유형 코드 (생성 컬럼)','Apply End Change Type Code (Generated)','VARCHAR(20)','N','','생성 컬럼 (VIRTUAL)',
   '`CASE WHEN BEFORE_APPLY_END_AT IS NULL THEN \'SET_END\' WHEN AFTER_APPLY_END_AT > BEFORE_APPLY_END_AT THEN \'EXTEND\' ELSE \'SHORTEN\' END`. 처음 종료 정하기·연장·앞당기기. 변경 전·후 값에서 계산되어 어긋날 수 없다. 인덱스가 없어 `VIRTUAL` (MY-10 A, PC-187 A).'),
  ('END_CHANGE_REASON_CD','종료 변경 사유 코드','Apply End Change Reason Code','VARCHAR(30)','N','','CK (값 목록)','행마다 다를 수 있다 (가격 이력처럼 사유는 행에, PC-54 A). 입력 오류 정정은 가격 변경 사유 `CORRECTION`과 이름을 맞췄다 (PC-188 A).'),
  ('END_CHANGE_REASON_CN','종료 변경 상세 사유','Apply End Change Reason Detail','VARCHAR(334)','Y','','','사유가 `CORRECTION`, `OTHER`이면 필수(CHECK). 예: "11-17을 11-27로 잘못 입력" (PC-188 A).'),
 ]),
 ('겹쳐쓰기 판정·반영 마감', [
  fk('BEFORE_END_CHANGE_REQUEST_ID','직전 종료 변경 요청 식별 번호','Previous Apply End Change Request Identifier','PRD_PRICE_CHANGE_REQUEST',null='Y',
     desc='요청 완료 때 대상 행의 `APPLY_END_CHANGE_REQUEST_ID`를 복사한다. NULL이면 처음 바꾸는 행이다. 반영 때 변경 전 종료 일시와 함께 `<=>`로 비교해, 종료일이 제자리로 돌아와도(11-20 → 11-18 → 11-20) 그사이 다른 요청이 반영됐으면 막는다 (PC-184 A).'),
  ('APPLY_DEADLINE_AT','종료 변경 반영 마감 일시 (생성 컬럼)','Apply End Change Deadline (Generated)',TS,'N','','생성 컬럼 (VIRTUAL)',
   '`LEAST(COALESCE(BEFORE_APPLY_END_AT, AFTER_APPLY_END_AT), AFTER_APPLY_END_AT)`. 연장이면 지금 종료(이미 끝난 특가를 되살리지 않음), 앞당기기·처음 종료 정하기면 새 종료(지난 시각으로 앞당기지 않음). 마감이 지나면 반영하지 않는다(`DEADLINE_PASSED`). '
   '요청의 결재 기한은 가격 이력 행의 가장 이른 적용 시작과 이 행들의 가장 이른 반영 마감 중 이른 쪽이다 (PC-63 A 보완, PC-185 A).'),
 ]),
 ('할인 한도 근거', [
  fk('DISCOUNT_BASIS_LIST_PRICE_HIST_ID','할인 한도 판정 근거 정가 이력 식별 번호','Discount Limit Basis List Price History Identifier','PRD_PRICE_HIST',null='Y',
     desc='연장 구간에서 할인율이 가장 높은 시점의 정가 행(`LIST_PRICE`). 연장 행만 요청 완료 때 채운다. 앞당기기·처음 종료 정하기는 할인 노출이 줄어 한도 검사를 하지 않아 NULL (PC-189 A, PC-71 A를 연장으로 좁힘).'),
  ('DISCOUNT_BASIS_AT','할인 한도 판정 기준 시각','Discount Limit Basis At',TS,'Y','','','연장 구간 중 최대 할인율이 나온 시각. 예: 11-18부터 정가 인상 예약이 있으면 11-18 (PC-189 A).'),
  ('EXTENDED_MAX_DISCOUNT_RT','연장 구간 최대 할인율 (%)','Maximum Discount Rate in Extended Period','INT','Y','','CK (0~100)','정가 대비 판매가 할인율의 최댓값, 소수점 이하 올림(요청의 최대 할인율과 같은 방식, PC-81 A·PC-123 A). 한도 초과 판단은 정확한 값으로 한다. '
   '스타일의 한도 컬럼 `PRD_STYLE.MAX_DISCOUNT_RT`와 헷갈리지 않게 이름을 바꿨다 (PC-189 A). 결재 화면 표시용 올림 값이다. 반영 때 다시 계산한 정확한 값은 이 값이 아니라, 근거 정가 행(`DISCOUNT_BASIS_LIST_PRICE_HIST_ID`) 금액과 대상 특가 금액으로 되살린 요청 당시 정확한 값과 비교해 크면 반영하지 않는다(`DISCOUNT_BASIS_CHANGED`, PC-275 A). 예: 40.1%(저장 41)로 결재받은 연장이 40.9%가 되면 반영하지 않는다. 예: 42%로 승인된 연장이 정가 116,000원 예약으로 50%가 되면 반영하지 않음 (PC-267 A).'),
  ('APPLIED_DISCOUNT_LIMIT_RT','요청 당시 적용 할인 한도율 (%)','Applied Discount Limit Rate at Request','INT','Y','','CK (0~99)','요청 완료 때 스타일 한도(`PRD_STYLE.MAX_DISCOUNT_RT`), 없으면 정책 기본값 (PC-189 A).'),
  ('DISCOUNT_LIMIT_SOURCE_CD','할인 한도 출처 코드','Discount Limit Source Code','VARCHAR(20)','Y','','CK (값 목록)','스타일 지정 한도인지 회사 기본 한도인지 (PC-189 A).'),
  yn('OVER_LIMIT_YN','연장 할인 한도 초과 여부','Extension Discount Limit Exceeded Flag','Y','Y면 요청의 결재 필요 여부가 Y이고, 이 스타일이 요청의 한도 초과 스타일 수에 들어간다 (PC-189 A). N이던 행이 반영 때 다시 계산해 한도를 넘으면 반영하지 않는다 (PC-267 A).'),
 ]),
 ('처리 결과', [
  ('END_CHANGE_STATUS_CD','종료 변경 처리 상태 코드','Apply End Change Process Status Code','VARCHAR(20)','N',"'PENDING'",'CK (값 목록)','대기 → 반영·반영하지 않음·철회. 반영하지 않은 행은 자동으로 다시 하지 않고 새 요청으로 다시 한다 (PC-182 A, PC-191 A).'),
  ('APPLIED_AT','종료 변경 반영 일시','Apply End Change Applied At',TS,'Y','','','대상 행에 반영한 시각. 대상 행의 `APPLY_END_CHANGED_AT`과 같은 값이다. 상태가 `APPLIED`일 때만 값이 있다(CHECK) (PC-182 A).'),
  ('APPLY_FAILED_AT','종료 변경 반영하지 않음 확정 일시','Apply End Change Not Applied At',TS,'Y','','','반영을 시도했지만 조건이 맞지 않아 끝낸 시각. 상태가 `NOT_APPLIED`일 때만 값이 있다(CHECK) (PC-182 A).'),
  ('APPLY_FAILURE_REASON_CD','종료 변경 반영하지 않은 사유 코드','Apply End Change Not Applied Reason Code','VARCHAR(30)','Y','','CK (값 목록)','기준값 변경, 대상 종료·철회, 반영 마감 경과, 다음 컬러 특가와 겹침, 할인 근거 변경(PC-267 A). 반영하지 않음 확정 일시와 함께 값이 있다(CHECK) (PC-182 A, PC-185 A, PC-186 A).'),
  ('APPLY_FAILURE_CN','종료 변경 반영하지 않은 상세','Apply End Change Not Applied Detail','VARCHAR(334)','Y','','','예: "11-21~11-30 블랙프라이데이 네이비 특가 예약과 겹침" (PC-182 A).'),
  ('OBSERVED_APPLY_END_AT','충돌 때 본 대상 종료 일시','Observed Apply End At on Conflict',TS,'Y','','','사유가 기준값 변경(`BASE_CHANGED`)일 때 반영 시점 대상 행의 `APPLY_END_AT`. 대상 행이 종료 없음이면 NULL일 수 있다. 다른 사유면 NULL(CHECK) (PC-184 A).'),
  fk('OBSERVED_END_CHANGE_REQUEST_ID','충돌 때 본 직전 종료 변경 요청 식별 번호','Observed Previous Apply End Change Request Identifier','PRD_PRICE_CHANGE_REQUEST',null='Y',
     desc='사유가 기준값 변경일 때 반영 시점 대상 행의 `APPLY_END_CHANGE_REQUEST_ID`. 결재자가 "요청 때는 11-20(직전 요청 없음), 반영 때는 11-20(요청 C)"을 바로 본다. 다른 사유면 NULL(CHECK) (PC-184 A).'),
 ]),
 ('철회', [
  ('WITHDRAWN_AT','종료 변경 적용 전 철회 일시','Apply End Change Withdrawn At',TS,'Y','','','이 행만 거둬들이거나(30개 중 네이비만), 요청 전체 철회·반려·결재 기한 경과를 복사한 시각. 상태가 `WITHDRAWN`일 때만 값이 있다(CHECK). 반영된 행은 철회할 수 없다 (가격 이력과 같은 방식, PC-183 A).'),
  ('WITHDRAWN_BY_ADMIN_USER_ID','종료 변경 철회 관리자 식별 번호','Apply End Change Withdrawing Administrator Identifier',ID,'Y','',f'FK → {ADM}','결재 기한 경과(`APPROVAL_EXPIRED`)만 NULL. 반려면 결재자 (PC-183 A).'),
  ('PRICE_WITHDRAWAL_REASON_CD','종료 변경 철회 사유 코드','Apply End Change Withdrawal Reason Code','VARCHAR(30)','Y','','CK (값 목록)','가격 이력 `PRD_PRICE_HIST.PRICE_WITHDRAWAL_REASON_CD`와 같은 값 목록을 쓴다. 그 값 목록이 바뀌면 이 컬럼의 값 목록 CK를 함께 고친다. 다른 변경으로 대체(`SUPERSEDED`)와 할인 연장(`DISCOUNT_EXTENDED`)은 가격 행 전용이라 CHECK로 막는다 (PC-183 A).'),
  ('PRICE_WITHDRAWAL_REASON_CN','종료 변경 철회 상세 사유','Apply End Change Withdrawal Reason Detail','VARCHAR(334)','Y','','','사유 코드가 기타(`OTHER`)이면 필수.'),
 ]),
 ('재요청·원본', [
  fk('RETRY_OF_PRICE_END_CHANGE_ID','재요청의 원래 종료 변경 식별 번호','Original Apply End Change Identifier of Retry','PRD_PRICE_END_CHANGE',null='Y',
     desc='반영하지 않았거나(`NOT_APPLIED`) 철회된 행을 새 요청으로 다시 올릴 때 원래 행. NULL = 첫 요청. 원래 행의 상태, 다른 요청 소속, 자기 자신이 아닌지는 애플리케이션 검사 + 매일 검증 배치(`AUTO_INCREMENT` 컬럼은 CHECK에 쓸 수 없음, PC-118 A) (PC-190 A).'),
  ('UPLOAD_SOURCE_ROW_NO','원본 엑셀 행 번호','Upload Source Row Number','INT','Y','','CK (> 0)','요청의 원본 파일(`PRD_PRICE_CHANGE_REQUEST.UPLOAD_FILE_URL`)에서 이 행이 온 행 번호. 화면 입력이면 NULL. 요청에 원본 파일이 있을 때만 채우는지는 애플리케이션 검사 (PC-190 A).'),
 ]),
 ],
 check=['`BEFORE_APPLY_END_AT <> AFTER_APPLY_END_AT` (`BEFORE_APPLY_END_AT`가 NULL이면 통과)',
        '`END_CHANGE_REASON_CD IN (\'CORRECTION\', \'OTHER\')`이면 `END_CHANGE_REASON_CN` NOT NULL (PC-188 A)',
        '할인 한도 근거 6개(`DISCOUNT_BASIS_LIST_PRICE_HIST_ID`, `DISCOUNT_BASIS_AT`, `EXTENDED_MAX_DISCOUNT_RT`, `APPLIED_DISCOUNT_LIMIT_RT`, `DISCOUNT_LIMIT_SOURCE_CD`, `OVER_LIMIT_YN`)는 함께 NULL이거나 함께 NOT NULL. `END_CHANGE_TYPE_CD <> \'EXTEND\'`이면 6개 모두 NULL (작성 중 연장 행은 NULL, 요청 완료 때 채우는지는 애플리케이션 검사) (PC-189 A)',
        '`END_CHANGE_STATUS_CD = \'APPLIED\'` ⇔ `APPLIED_AT` NOT NULL, `END_CHANGE_STATUS_CD = \'NOT_APPLIED\'` ⇔ `APPLY_FAILED_AT` NOT NULL, `END_CHANGE_STATUS_CD = \'WITHDRAWN\'` ⇔ `WITHDRAWN_AT` NOT NULL (PC-182 A, PC-183 A)',
        '`APPLY_FAILED_AT`과 `APPLY_FAILURE_REASON_CD`는 함께 NULL이거나 함께 NOT NULL (PC-182 A)',
        '`APPLY_FAILURE_REASON_CD` IS NULL OR `APPLY_FAILURE_REASON_CD <> \'BASE_CHANGED\'`이면 `OBSERVED_APPLY_END_AT`, `OBSERVED_END_CHANGE_REQUEST_ID` 모두 NULL (PC-184 A)',
        '`WITHDRAWN_AT`과 `PRICE_WITHDRAWAL_REASON_CD`는 함께 NULL이거나 함께 NOT NULL. 철회되었으면 사유가 `APPROVAL_EXPIRED`일 때만 `WITHDRAWN_BY_ADMIN_USER_ID` NULL, 그 밖에는 NOT NULL. `PRICE_WITHDRAWAL_REASON_CD NOT IN (\'SUPERSEDED\', \'DISCOUNT_EXTENDED\', \'DISCOUNT_BASIS_AUTO_WITHDRAWN\', \'APPLY_PERIOD_EXPIRED\')` (자동 철회 값은 PC-279 A·PC-290 A, 종료 변경 행은 반영하지 않음 상태로 끝낸다). `PRICE_WITHDRAWAL_REASON_CD = \'OTHER\'`이면 `PRICE_WITHDRAWAL_REASON_CN` NOT NULL (PC-183 A)'],
 idx=['UK `UK_PRD_PRICE_END_CHANGE_PRICE_CHANGE_REQUEST_ID_PRICE_HIST_ID` (한 요청 안에서 같은 행을 두 번 바꾸지 않음)',
      'IX `IX_PRD_PRICE_END_CHANGE_PRICE_HIST_ID` (FK, 대상 행의 종료 변경 이력 조회)',
      'IX `IX_PRD_PRICE_END_CHANGE_END_CHANGE_STATUS_CD` (반영하지 않은 행 목록, PC-182 A)',
      'IX `IX_PRD_PRICE_END_CHANGE_BEFORE_END_CHANGE_REQUEST_ID`, `IX_PRD_PRICE_END_CHANGE_OBSERVED_END_CHANGE_REQUEST_ID` (FK, PC-184 A)',
      'IX `IX_PRD_PRICE_END_CHANGE_DISCOUNT_BASIS_LIST_PRICE_HIST_ID` (FK, PC-189 A)', 'IX `IX_PRD_PRICE_END_CHANGE_WITHDRAWN_BY_ADMIN_USER_ID` (FK, PC-183 A)',
      'IX `IX_PRD_PRICE_END_CHANGE_RETRY_OF_PRICE_END_CHANGE_ID` (FK, PC-190 A)'])

# =========================================================== 7. 관계·검색
table(t='PRD_STYLE_FUNCTIONAL_CLAIM', ko='스타일 기능성 표시와 실증자료', en='Style Functional Claim and Substantiation',
 desc='“방수”, “냉감”처럼 사실에 관한 기능성 표시와 그 실증자료(시험성적서). 표시광고법 5조(실증 책임, 요청 시 제출), 고시 (1) 의류 1번 “기능성인 경우 성적서 또는 허가서” (법률 검토 L18 C). 성적서 파일은 상세 화면에 게시한다.',
 basis='법률 검토 L18 C', pk='대리 PK `AUTO_INCREMENT`', cache='-', delete='논리 삭제 (설정). 표시를 내려도 실증 근거로 행을 남긴다', part='없음', keep='[확인 필요: 실증자료 보관 기간]', ldel=True,
 cols=[
 ('식별', [
  ('STYLE_FUNCTIONAL_CLAIM_ID','스타일 기능성 표시 고유 식별 번호','Style Functional Claim Unique Identifier',ID,'N','','PK',''),
  fk('STYLE_ID','스타일 식별 번호','Style Identifier','PRD_STYLE',extra='UK1'),
  ('FUNCTIONAL_CLAIM_CD','기능성 표시 유형 코드','Functional Claim Type Code','VARCHAR(30)','N','','UK1, CK (값 목록)',''),
 ]),
 ('표시', [
  ('CLAIM_TEXT_CN','기능성 표시 문구','Functional Claim Text Content','VARCHAR(167)','N','','','화면에 보이는 문구. 바꾸면 이전 문구는 표시 내용 이력에 남긴다 (상품 결정 44 B).'),
  sort_sn('기능성 표시', 'Functional Claim'),
 ]),
 ('실증자료', [
  ('TEST_REPORT_FILE_URL','시험성적서 파일 경로','Test Report File Path','VARCHAR(500)','N','','','저장소 상대 경로. 고시 Ⅳ-2에 따라 문자로 읽을 수 있는 파일을 게시.'),
  ('TEST_AGENCY_NM','시험 기관 이름','Test Agency Name','VARCHAR(67)','N','','','표시광고법 시행령 4조 (객관적 시험 방법).'),
  ('TEST_REPORT_NO','시험성적서 번호','Test Report Number','VARCHAR(50)','Y','','',''),
  ('TEST_ISSUED_DT','시험성적서 발급 일자','Test Report Issued Date','DATE','N','','',''),
  ('TEST_TARGET_CD','시험 대상 구분 코드','Test Target Code','VARCHAR(20)','N',"'FINISHED_GOODS'",'CK (값 목록)','완제품 시험인지 원단 시험인지.'),
 ]),
 ],
 idx=['UK `UK_PRD_STYLE_FUNCTIONAL_CLAIM_STYLE_ID_FUNCTIONAL_CLAIM_CD`'])

table(t='PRD_SET_COMPONENT', ko='세트 구성 (세트 SKU → 낱개 구성 SKU, 세트 풀기 기준)', en='Set Component (Set SKU to Single Component SKU, Set Breakdown Basis)',
 desc='한 SKU로 생산·입고한 세트(`PRD_STYLE.STYLE_COMPOSITION_TYPE_CD = SET`)를 낱개로 팔 때 어느 낱개 SKU 몇 개로 풀리는지 적는다 (컬럼 검토 PC-105 A). '
      '세트는 여전히 SKU 하나로 입고·판매·재고 집계하고(상품 결정 15 D 유지), 운영자가 푼 수량만큼 한 거래에서 세트 SKU 재고를 줄이고 구성 SKU 재고를 늘린다(재고 원장 세트 풀기 출고·입고, 재고 IC-373 A). 풀어 둔 낱개 짝을 다시 세트로 묶는 되묶기도 이 행으로 수량을 맞춘다(재고 IC-377 B). '
      '구성 SKU는 별도 단품 스타일(`SINGLE`)의 SKU다 (PC-106 A). 예: 코튼 파자마 세트 네이비 M → 상의 네이비 M × 1, 하의 네이비 M × 1. '
      '구성 기준(구성 SKU, 수량, 순번, 역할)에 확인·사용 기록, 풀기·되묶기 작업 기준(라벨, 순서, 지시 문구), 세트 상세 표시·구매 링크를 함께 둔다 (PC-153~PC-161). '
      '처음 쓰기 전 확인: 등록자와 다른 관리자가 구성을 확인해야(`VERIFIED_AT`) 첫 풀기·되묶기를 할 수 있다. 확인 뒤 구성 컬럼을 고치면 확인을 비운다 (PC-154 A). '
      '사용 뒤 잠금: 풀기·되묶기에 한 번이라도 쓴 행(`FIRST_USED_AT` NOT NULL)은 수량을 정하는 구성 컬럼(세트 SKU, 구성 SKU, 구성 수량, 구성품 순번)을 고치지 못하고 행을 지우지 못한다. '
      '재고 IC-378 C의 "원장에 쓴 행은 고치거나 지우지 못한다"를 판단 근거는 원장 존재에서 사용 일시로(원장이 보존 기간 뒤 지워져도 남음, PC-155 A), 잠금 범위는 행 전체에서 구성 컬럼으로(PC-156 A) 바꿨다. '
      '역할·표시·작업 기준 컬럼은 사용 뒤에도 고칠 수 있고, 판매 중에 고치면 데이터 변경 로그 대상이다 (상품 결정 16 B). 구성이 바뀌면 새 세트 SKU를 만든다. '
      '구성이 다 등록됐는지: 풀기·되묶기 트랜잭션은 먼저 세트 SKU 행(`PRD_SKU`)을 `SELECT … FOR UPDATE`로 잠그고, 그 세트의 구성 행에 구성품 순번 1~`PIECE_QTY`가 모두 있고 모두 확인됐는지 검사해 하나라도 어긋나면 거부한다. '
      '같은 트랜잭션에서 구성 행의 사용 일시와 누적 수량을 갱신한다 (PC-155 A). '
      '구성 행을 넣거나 고칠 때도 같은 세트 SKU 행을 먼저 잠근다. 매일 검증 배치가 구성이 덜 된 세트 SKU를 목록으로 낸다 (PC-121 A). 구성 수량 합계가 아니라 순번으로 보는 것은 같은 구성품이 2개인 세트(상의 1 + 레깅스 2)가 있어서다. '
      '세트 페이지의 낱개 구매 링크와 낱개 페이지의 세트 구매 링크도 이 행에서 찾고, 운영자가 행마다 켜고 끈다 (PC-109 A, PC-157 A). 따로 생산하는 셋업은 대상이 아니다(단품 + 함께 구매 할인, 15 D). '
      '라벨 서식, 포장 사양, 검수 기준, 스캔 필수, 생산 묶음 짝맞춤은 창고 세트 가공 기준 `SCM_SET_WORK_STANDARD`와 세트 작업 `SCM_SET_WORK`가 갖는다 (PC-162 A, 창고 WC-183 A·WC-184 A, PC-343 A). 세트 원가의 구성품 배분은 생산·소싱, 일부 반품 환불 배분은 주문·클레임에서 정한다 (PC-163 A).',
 basis='15 D, PC-105 A, PC-106 A, PC-107 A, PC-108 A, PC-109 A, PC-121 A, PC-153~PC-164', pk='복합 PK (SET_SKU_ID, COMPONENT_SKU_ID). 사용 뒤 잠기는 업무 키라 바뀌지 않는다. 창고 세트 작업이 가리킬 때는 (세트 SKU, 구성 SKU) 복합 키로 가리킨다 (PC-164 A, 창고 WC-183 A)', cache='-',
 delete='사용 전(`FIRST_USED_AT` NULL)에만 물리 삭제. 한 번 쓴 행은 지우지 못한다 (PC-156 A, PC-164 A). 구성 기준 + 사용 기록이라 단순 매핑은 아니지만, 이 행을 가리키는 테이블이 없어 복합 PK를 유지한다', part='없음', keep='-', ldel=False,
 cols=[
 ('식별', [
  ('SET_SKU_ID','세트 SKU 식별 번호','Set SKU Identifier',ID,'N','','PK, FK → `PRD_SKU`','풀리는 세트 SKU. 역할 이름 FK (같은 테이블 두 번 참조). 그 스타일의 구성 유형이 `SET`인지는 테이블을 넘는 조건이라 애플리케이션이 검사한다 (PC-107 A). 사용 뒤 잠긴다 (PC-156 A).'),
  ('COMPONENT_SKU_ID','구성 낱개 SKU 식별 번호','Component SKU Identifier',ID,'N','','PK, FK → `PRD_SKU`','세트를 풀면 늘어나는 낱개 SKU. 구성 유형 `SINGLE` 스타일의 SKU여야 한다 (PC-106 A, 애플리케이션 검사). 세트 사이즈와 다른 사이즈도 담는다 (예: 세트 FREE → 하의 M). 사용 뒤 잠긴다 (PC-156 A).'),
 ]),
 ('구성', [
  ('COMPONENT_QTY','세트 1개당 구성 수량','Component Quantity per Set','INT','N','1','CK (>= 1)','세트 1개를 풀 때 늘어나는 이 낱개 SKU 수량. 예: 상의 1, 하의 1. 사용 뒤 잠긴다 (PC-156 A).'),
  ('PIECE_SN','세트 구성품 순번','Set Piece Sequence Number','INT','N','','CK (>= 1), UK1','이 낱개가 세트의 몇 번째 구성품인지. 원단 매핑 `PRD_STYLE_FABRIC.PIECE_SN`과 같은 번호다 (1 = 상의, PC-96 A, PC-107 A). 세트 스타일 구성품 수(`PIECE_QTY`) 이하인지는 애플리케이션이 검사한다. '
   '풀기·되묶기 전에는 1~`PIECE_QTY`가 빠짐없이 있어야 한다 (PC-121 A). 원단 매핑은 2차라 1차에는 번호만 맞춰 둔다. 사용 뒤 잠기므로 화면 표시 순서와 작업 순서는 따로 둔다 (PC-156 A, PC-157 A, PC-161 A).'),
  ('COMPONENT_ROLE_CD','세트 구성품 역할 코드','Set Component Role Code','VARCHAR(20)','N','','CK (값 목록)','이 낱개가 이 세트 안에서 맡는 역할. 순번의 뜻을 데이터로 남기고, 세트 상세의 "구성: 상의 1, 하의 1" 표시, 풀기·되묶기 체크리스트, 라벨 기준이 함께 쓴다. '
   '세트 안에서의 쓰임이라 관리 분류(복종)와 따로 고른다: 같은 상의 SKU가 레이어드 세트에서는 이너 (PC-153 A). 사용 뒤에도 고칠 수 있다 (PC-156 A).'),
 ]),
 ('구성 확인·사용 기록', [
  ('VERIFIED_AT','세트 구성 확인 일시','Set Component Verified At',TS,'Y','','','등록자와 다른 관리자가 구성(구성 SKU, 수량, 순번)을 실물·라벨과 대조해 확인한 시각. 세트의 모든 구성 행이 확인돼야 첫 풀기·되묶기를 할 수 있다. '
   '확인 뒤 구성 컬럼을 고치면 확인자와 함께 NULL로 되돌린다 (PC-154 A). 예: MD가 세트 네이비 M의 하의를 네이비 L로 잘못 골랐으면 확인 단계에서 잡힌다.'),
  ('VERIFIED_BY_ADMIN_USER_ID','세트 구성 확인 관리자 식별 번호','Set Component Verifying Administrator Identifier',ID,'Y','',f'FK → {ADM}','구성을 확인한 관리자. 확인 일시와 함께 NULL이거나 함께 값이 있다(CHECK). 등록자(`CREATED_BY`)와 다른지는 애플리케이션이 검사한다 (PC-154 A).'),
  ('FIRST_USED_AT','세트 구성 최초 사용 일시','Set Component First Used At',TS,'Y','','','이 구성 행으로 처음 풀기·되묶기를 반영한 시각. 한 번만 쓴다. NOT NULL이면 구성 컬럼이 잠기고 행을 지우지 못한다. '
   '수불 원장이 보존 기간(사업연도 신고기한 + 5년, 재고 IC-291 A) 뒤 지워져도 잠금 근거로 남는다 (PC-155 A, 재고 IC-378 C의 판단 근거를 바꿈). 예: 파자마 세트를 11-20 14시에 처음 3개 풀었다.'),
  ('LAST_USED_AT','세트 구성 최근 사용 일시','Set Component Last Used At',TS,'Y','','','마지막으로 풀기·되묶기를 반영한 시각. 최초 사용 일시와 함께 NULL이거나 함께 값이 있고 최초 이후다(CHECK) (PC-155 A).'),
  ('BREAKDOWN_COMPONENT_TOTAL_QTY','세트 풀기 누적 구성품 수량','Set Breakdown Cumulative Component Quantity','INT','N','0','CK (>= 0)','세트 풀기로 늘어난 이 낱개 SKU의 누적 수량(푼 세트 수 × 구성 수량). 풀기 트랜잭션이 같은 트랜잭션에서 더한다. '
   '원장을 지운 뒤에도 이 구성으로 몇 벌을 풀었는지 답한다 (PC-155 A). 구성 행마다 수량이 달라도(레깅스 × 2) 정확하다. 예: 세트 3개를 풀면 상의 3.'),
  ('REPACK_COMPONENT_TOTAL_QTY','세트 되묶기 누적 구성품 수량','Set Repack Cumulative Component Quantity','INT','N','0','CK (>= 0)','되묶기로 줄어든 이 낱개 SKU의 누적 수량. 되묶기 트랜잭션이 같은 트랜잭션에서 더한다 (PC-155 A). 누적 풀기 수량을 넘을 수 없다 (CHECK, PC-344 A). 예: 1벌을 다시 묶으면 상의 1.'),
 ]),
 ('풀기·되묶기 작업 기준', [
  ('BREAKDOWN_LABEL_ACTION_CD','세트 풀기 라벨 처리 코드','Set Breakdown Label Action Code','VARCHAR(30)','N',"'KEEP_LABEL'",'CK (값 목록)','세트를 풀 때 이 낱개의 라벨 처리. 관리자 풀기 화면이 구성품별 체크리스트로 보여 준다. '
   '실제로 했는지(출력, 스캔, 작업자)는 창고 세트 작업 `SCM_SET_WORK`에 남긴다 (PC-159 A, PC-162 A, 창고 WC-183 A). 예: 상의는 낱개 행택이 이미 있어 유지, 하의는 세트 봉투에만 바코드가 있어 낱개 라벨 부착.'),
  ('BREAKDOWN_LABEL_POSITION_CN','세트 풀기 라벨 부착 위치','Set Breakdown Label Position','VARCHAR(167)','Y','','','풀기 라벨을 붙이는 위치. 풀기 라벨 처리가 부착·교체일 때만 쓸 수 있다(CHECK). NULL이면 기본 위치 (PC-159 A). 예: 낱개 봉투 오른쪽 아래 (원단에 직접 붙이지 않음).'),
  ('REPACK_LABEL_ACTION_CD','세트 되묶기 라벨 처리 코드','Set Repack Label Action Code','VARCHAR(30)','N',"'KEEP_LABEL'",'CK (값 목록)','다시 세트로 묶을 때 이 낱개의 라벨 처리. 낱개 바코드가 겉으로 보이면 출고 스캔에서 세트 대신 낱개가 찍히므로 가리거나 뗀다 (PC-159 A). '
   '예: 상의는 낱개 바코드 가림, 하의는 낱개 라벨 제거.'),
  ('BREAKDOWN_WORK_SORT_SN','세트 풀기 작업 순서','Set Breakdown Work Sort Sequence Number','INT','Y','','CK (>= 1)','풀기 체크리스트에서 이 구성품을 다루는 순서. NULL이면 구성품 순번. 사용 뒤 잠기는 구성품 순번과 따로 둔다 (PC-161 A). 예: 재킷 + 이너 세트는 재킷을 먼저 꺼내야 이너 라벨이 보여 재킷 → 이너.'),
  ('REPACK_WORK_SORT_SN','세트 되묶기 작업 순서','Set Repack Work Sort Sequence Number','INT','Y','','CK (>= 1)','되묶기 체크리스트에서 이 구성품을 다루는 순서. NULL이면 구성품 순번. 풀기의 역순이 아닐 수 있다 (PC-161 A). 예: 이너를 먼저 접어 봉투 바닥에 넣고 재킷을 위에 올려 이너 → 재킷.'),
  ('BREAKDOWN_WORK_INSTRUCTION_CN','세트 풀기 작업 지시 문구','Set Breakdown Work Instruction','VARCHAR(334)','Y','','','풀기 때 이 구성품에서 주의할 손작업. NULL이면 공통 작업 기준만 적용한다 (PC-160 A). 예: 벨트는 연결끈의 매듭을 풀어 분리. 가위로 자르지 말 것(상품 고리까지 잘림).'),
  ('REPACK_WORK_INSTRUCTION_CN','세트 되묶기 작업 지시 문구','Set Repack Work Instruction','VARCHAR(334)','Y','','','되묶기 때 이 구성품에서 주의할 손작업. NULL이면 공통 작업 기준만 적용한다 (PC-160 A). 예: 상의는 단추가 안쪽으로 가게 3단 접기. 하의 위에 올려 단추 눌림 방지.'),
 ]),
 ('세트 상세 표시·구매 링크', [
  ('COMPONENT_DISPLAY_NM','세트 구성품 표시 이름','Set Component Display Name','VARCHAR(34)','Y','','','세트 상세에서 이 구성품을 부르는 이름. NULL이면 낱개 스타일명 (PC-153 A). 예: 코튼 파자마 상의 → 긴팔 상의.'),
  ('COMPONENT_DISPLAY_SORT_SN','세트 구성품 표시 순서','Set Component Display Sort Sequence Number','INT','Y','','CK (>= 1)','세트 상세의 구성품 표시 순서. NULL이면 구성품 순번. 원단·고시 순서인 구성품 순번은 사용 뒤 잠기므로 따로 둔다 (PC-157 A). 예: 고객이 많이 찾는 하의를 먼저.'),
  yn('COMPONENT_PURCHASE_LINK_YN','구성품 낱개 구매 링크 노출 여부','Component Purchase Link Display Flag','Y','세트 페이지에 "이 구성품만 구매" 링크를 보일지. 판매 상태·재고 0 화면 규칙과 둘 다 만족해야 보인다. 운영자가 행마다 켜고 끈다 (PC-157 A, PC-109 A 보완). 예: 기프트 세트의 파우치는 낱개로 팔지 않아 N.'),
  yn('SET_PURCHASE_LINK_YN','세트 구매 링크 노출 여부','Set Purchase Link Display Flag','Y','낱개 페이지에 "세트로 구매" 링크를 보일지. 화면 규칙과 둘 다 만족해야 보인다 (PC-157 A). 예: 상의 S-701 페이지에는 상시 파자마 세트 링크만 보이고 연말 한정 기프트 세트 링크는 N.'),
  fk('COMPONENT_PREVIEW_MEDIA_ID','구성품 미리보기 미디어 식별 번호','Component Preview Media Identifier','PRD_STYLE_MEDIA',null='Y',desc='세트 상세의 "구성품 보기"에 보일 사진. NULL이면 낱개 스타일 대표 이미지. 세트 스타일의 미디어인지는 테이블을 넘는 조건이라 애플리케이션이 검사한다. '
     '미디어가 논리 삭제되면 화면이 NULL처럼 처리한다 (PC-158 A). 예: 파자마 세트 하의는 세트 촬영 때 찍은 밴딩 확대 컷.'),
 ]),
 ],
 check=['`SET_SKU_ID <> COMPONENT_SKU_ID`',
        '`REPACK_COMPONENT_TOTAL_QTY <= BREAKDOWN_COMPONENT_TOTAL_QTY` (푼 것보다 많이 되묶을 수 없음. 풀기를 정정해 이보다 작아지면 정정을 거부한다, PC-344 A, 재고 IC-505 A)',
        '`VERIFIED_AT`과 `VERIFIED_BY_ADMIN_USER_ID`는 함께 NULL이거나 함께 NOT NULL (PC-154 A)',
        '`FIRST_USED_AT` NOT NULL이면 `VERIFIED_AT` NOT NULL (확인 전 사용 불가, PC-154 A)',
        '`FIRST_USED_AT`과 `LAST_USED_AT`은 함께 NULL이거나 함께 NOT NULL이고, NOT NULL이면 `FIRST_USED_AT <= LAST_USED_AT`. `FIRST_USED_AT` NULL이면 `BREAKDOWN_COMPONENT_TOTAL_QTY = 0`, `REPACK_COMPONENT_TOTAL_QTY = 0` (PC-155 A, 제안, 반영 때 더함)',
        '`BREAKDOWN_LABEL_POSITION_CN` NOT NULL이면 `BREAKDOWN_LABEL_ACTION_CD IN (\'APPLY_UNIT_LABEL\', \'REPLACE_LABEL\')`. 위치가 NULL이면 통과 (PC-159 A)'],
 idx=['IX `IX_PRD_SET_COMPONENT_COMPONENT_SKU_ID` (역방향 조회: 낱개 페이지의 세트 구매 링크, PC-109 A)',
      'UK `UK_PRD_SET_COMPONENT_SET_SKU_ID_PIECE_SN` (한 세트 안 구성품 순번 중복 방지, 제안, 반영 때 더함)',
      'IX `IX_PRD_SET_COMPONENT_VERIFIED_BY_ADMIN_USER_ID` (FK 인덱스, PC-154 A)',
      'IX `IX_PRD_SET_COMPONENT_COMPONENT_PREVIEW_MEDIA_ID` (FK 인덱스, 미디어를 지울 때 가리키는 구성 행 확인, PC-158 A)'])

table(t='PRD_STYLE_RELATION', ko='스타일 연관 상품', en='Style Relation',
 desc='스타일 ↔ 스타일 관계 (코디, 셋업 짝, 대체, 후속). 관계 유형별 양방향 노출 규칙은 공통코드 `ATTR1` (상품 결정 14 B, 23 C).',
 basis='14 B, 23 C', pk='복합 PK (STYLE_ID, RELATED_STYLE_ID, RELATION_TYPE_CD)', cache='-', delete='물리 삭제 (단순 매핑)', part='없음', keep='-', ldel=False,
 cols=[
 ('식별', [
  fk('STYLE_ID','기준 스타일 식별 번호','Base Style Identifier','PRD_STYLE',extra='PK'),
  ('RELATED_STYLE_ID','연관 스타일 식별 번호','Related Style Identifier',ID,'N','','PK, FK → `PRD_STYLE`','역할 이름 FK (같은 테이블 두 번 참조).'),
  ('RELATION_TYPE_CD','연관 관계 유형 코드','Relation Type Code','VARCHAR(20)','N','','PK, CK (값 목록)',''),
 ]),
 ('표시', [sort_sn('연관 상품', 'Related Style')]),
 ],
 check=['`STYLE_ID <> RELATED_STYLE_ID`'],
 idx=['IX `IX_PRD_STYLE_RELATION_RELATED_STYLE_ID` (역방향 조회)'])

table(t='PRD_SEARCH_INDEX_OUTBOX', ko='상품 검색 색인 아웃박스', en='Product Search Index Outbox',
 desc='상품 변경 이벤트를 쌓고 배치가 외부 검색 엔진에 반영한다 (상품 결정 37 D, 37-1 A). 승인 전 스타일의 물리 삭제도 이벤트로 남긴다. 태그는 스타일 행의 JSON이라 스타일 수정 이벤트로 반영된다 (M-7 C). 동의어는 검색 엔진이 직접 관리한다 (M-8 B).',
 basis='37 D, 37-1 A, 37-2 B(M-8로 변경)', pk='복합 PK (`SEARCH_INDEX_OUTBOX_ID` `AUTO_INCREMENT`, `CREATED_AT`): MySQL은 파티션 키가 PK에 들어가야 한다 (PC-116 A, 회원 C-236 A)', cache='-',
 delete='로그: 파티션 제거 (선행 결정 4)',
 part=('월 단위 `RANGE COLUMNS` 파티션 (행 생성 일시 `CREATED_AT`). '
        'Event Scheduler 저장 프로시저가 매월 1일 3개월 뒤 파티션을 더하고, 생성한 달의 말일부터 3개월이 지나고(파티션 달 말일 + 3개월 < 오늘) 미처리 행이 없는 파티션을 지우며, 끝에 `MAXVALUE` 안전 파티션을 둔다. 미처리 행이 있으면 파티션을 남기고 알린다 (PC-116 A, PC-319 A, 배치 BT-30 A, 회원 C-237 A·배송 DC-102 A와 같음)'),
 keep='생성한 달의 말일부터 3개월, 미처리 행이 있으면 남김 (컬럼 검토 PC-19 C, 기산 PC-319 A)', ldel=False,
 cols=[
 ('식별', [
  ('SEARCH_INDEX_OUTBOX_ID','검색 색인 이벤트 고유 식별 번호','Search Index Outbox Unique Identifier',ID,'N','','PK1','`AUTO_INCREMENT`. PK 2번째 컬럼은 공통 컬럼 `CREATED_AT`(파티션 키)이다 (PC-116 A).'),
  ('STYLE_ID','대상 스타일 식별 번호','Target Style Identifier',ID,'N','','','FK 없음: 물리 삭제된 스타일의 삭제 이벤트도 남겨야 한다.'),
  ('SEARCH_INDEX_EVENT_TYPE_CD','색인 이벤트 유형 코드','Search Index Event Type Code','VARCHAR(10)','N','','CK (값 목록)',''),
 ]),
 ('처리', [
  ('OUTBOX_PROCESS_STATUS_CD','아웃박스 처리 상태 코드','Outbox Process Status Code','VARCHAR(20)','N',"'PENDING'",'CK (값 목록)',''),
  ('RETRY_CNT','재시도 횟수','Retry Count','INT','N','0','CK (>= 0)',''),
  ('PROCESSED_AT','처리 완료 일시','Processed At',TS,'Y','','',''),
  ('LAST_ERROR_CN','마지막 오류 내용','Last Error Content','VARCHAR(667)','Y','','',''),
 ]),
 ],
 idx=['IX `IX_PRD_SEARCH_INDEX_OUTBOX_OUTBOX_PROCESS_STATUS_CD_CREATED_AT` (미처리 추출)'])

# =========================================================== 8. 표시 기록·집계
table(t='PRD_DISPLAY_CONTENT_HIST', ko='상품 표시 내용 버전 이력 (표시·광고 기록)', en='Product Display Content Version History',
 desc=('전자상거래법 6조·시행령 6조 1항 1호의 표시·광고 기록. 상세 문구, 고시, 철회 제한 고지, 대표 이미지, 출고 예정일, 기능성 표시, 상품명, 상세 이미지·영상, 실측표를 게시할 때마다 그 버전을 1행으로 남긴다 (상품 결정 44 B, PC-194 A로 "바꿀 때 이전 버전"에서 "게시를 시작할 때 지금 버전"으로 변경). '
       '진행 중 버전은 종료 일시가 NULL이고, 내릴 때는 그 행의 종료·종료 사유·최소 보존 일시를 한 UPDATE로 채운다(PC-301 A). 처음 공개되는 스타일·컬러의 모든 유형 첫 버전 행은 공개 시작 배치가 스타일·컬러 최초 공개 일시(`FIRST_DISPLAYED_AT`)와 한 트랜잭션에서 게시 시각으로 쓰고(판매 시작 스케줄러 PC-45 A와 같은 방식), 고객 화면·예약·주문은 최초 공개 일시가 채워진 뒤에만 연다. 주문은 진행 중 고시 버전이 없으면 거부한다. 공개 뒤 바꾸면 바꾼 트랜잭션에서 쓴다 (PC-300 A, PC-304 A). 같은 대상(스타일, 컬러, SKU, 유형)에 진행 중 버전은 하나다(함수 UK, PC-197 A). '
       '새 버전으로 바꿀 때는 스타일 행을 잠근 한 트랜잭션에서 ① 이전 행을 종료 일시 T·사유 `UNPUBLISHED`·최소 보존 일시(T + 6개월 이상, PC-301 A)로 한 UPDATE에서 닫고 ② 새 행을 시작 T로 넣은 뒤 ③ 이전 행의 사유를 `REPLACED`로 바꾸고 다음 버전에 새 행 ID를 넣는다. '
       '진행 중 1개 UK와 `REPLACED` ⇔ 다음 버전 CHECK·자기 FK를 함께 지키는 순서다(MySQL은 제약 검사를 커밋까지 미루지 않아 새 행을 먼저 넣거나 이전 행을 바로 `REPLACED`로 닫으면 막힌다). '
       '중간에 실패하면 전체를 되돌리고, ①의 임시 사유는 공용 변경 로그에 남기지 않고 최종 값만 남긴다 (PC-265 A). '
       '내용은 원천(상세 콘텐츠, 브랜드 기본값, 제조연월 캐시, SKU 실측 예외)을 합친 고객 화면의 최종 값이고, 최종 값의 해시가 진행 중 버전과 같으면 새 버전을 만들지 않는다 (PC-195 A, PC-198 A). '
       '"그 시각에 무엇이 보였나"는 스타일·컬러·유형과 시각으로 시작 ≤ 시각 < 종료(종료 NULL은 지금까지)인 행을 찾는다. 주문 상품은 구매 당시 고시 버전만 가리킨다 (PC-196 A, 주문 OC-7 A). '
       '채널·화면 위치 컬럼은 두지 않는다. 텍스트는 채널 공통이고 미디어 노출 채널은 미디어 증빙 목록 항목에 담는다 (PC-206 A). 공용 변경 로그에는 변경 사실만 남긴다 (16 B).'),
 basis='44 B, 16 B, PC-131 A, PC-142 A, PC-194~PC-208 A', pk='대리 PK `AUTO_INCREMENT`', cache='-',
 delete='행 단위 삭제: 상품 보관 정리 작업 `PRD_RETENTION_PURGE`(매일 04:35, 배치 BT-77 A)가 최소 보존 일시(`RETAIN_UNTIL_AT`)가 지난 행을 오래된 것부터 나눠서 DELETE한다. 보존 연장 중인 행이 다음 버전으로 가리키는 행은 건너뛴다 (PC-114 B, PC-200 A, PC-204 A). 같은 트랜잭션에서 표시 내용 이력 행 → 그 행을 대상으로 한 `SYS_STATUS_HIST` 행 순으로 지운다. 승인 근거로 가리키는 스타일 대상 상태 이력은 지우지 않아 FK가 깨지지 않는다 (시스템 SY-75 A)',
 part=('없음 (PC-114 B). MySQL 파티션 테이블은 FK를 걸 수 없어 스타일 FK를 지키려고 파티션을 두지 않는다. '
       '행이 연 수만 건 수준이라 행 단위 삭제로 충분하다 (MY-7 A 예외, 회원 C-235 B·배송 DC-99 B와 같음)'), keep='표시 종료 후 6개월 (조사·분쟁 중이면 최소 보존 일시까지 연장, PC-204 A)', ldel=False,
 cols=[
 ('식별', [
  ('DISPLAY_CONTENT_HIST_ID','표시 내용 이력 고유 식별 번호','Display Content History Unique Identifier',ID,'N','','PK','주문 상품이 구매 당시 고시 버전을 값으로 가리킨다 (주문 OC-7 A, PC-196 A).'),
  fk('STYLE_ID','스타일 식별 번호','Style Identifier','PRD_STYLE',desc='컬럼 검토 PC-9 A. 승인 전 물리 삭제 스타일은 표시된 적이 없어 이력이 없으므로 FK와 충돌하지 않는다.'),
  ('STYLE_COLOR_ID','스타일 컬러 식별 번호','Style Color Identifier',ID,'Y','','FK → `PRD_STYLE_COLOR` (복합 FK (`STYLE_ID`, 이 컬럼) → UK), CK (테이블 수준)','컬러 범위 버전(대표 이미지, 상세 이미지·영상, 컬러 표시명, 출고 예정일)일 때. 고시·상세 문구·철회 제한 고지·기능성 표시·실측표는 스타일 범위라 NULL, 출고 예정일은 NOT NULL (CHECK, PC-205 A). '
   '복합 FK `FK_PRD_DISPLAY_CONTENT_HIST_STYLE_ID_STYLE_COLOR_ID` (`STYLE_ID`, `STYLE_COLOR_ID`) → 스타일 컬러 UK (`STYLE_ID`, `STYLE_COLOR_ID`)로 같은 스타일의 컬러만 가리킨다. 스타일 컬러는 표시된 뒤 물리 삭제하지 않아 FK와 충돌하지 않는다 (PC-266 A).'),
  fk('SKU_ID','SKU 식별 번호','SKU Identifier','PRD_SKU',null='Y',desc='SKU별 출고 예정일(`PRD_SKU.SHIPMENT_EXPECTED_DT`) 고지일 때만 채운다. NULL이면 컬러 출고 예정일이다. '
     '값이 있으면 유형이 `SHIPMENT_SCHEDULE`이고 `STYLE_COLOR_ID`도 채운다(CHECK). 그 SKU의 컬러인지는 애플리케이션이 검사하고 매일 검증 배치가 다시 본다. SKU에는 스타일 ID가 없어 복합 FK로 막지 않는다 (PC-142 A, PC-266 A).'),
  ('DISPLAY_CONTENT_TYPE_CD','표시 내용 유형 코드','Display Content Type Code','VARCHAR(30)','N','','CK (값 목록)','유형마다 따로 버전이 바뀐다. 기능성 표시, 상품명, 상세 이미지·영상, 실측표를 더했다 (PC-205 A).'),
  ('DISPLAY_SCOPE_CD','표시 대상 범위 코드 (생성 컬럼)','Display Scope Code (Generated)','VARCHAR(20)','N','','생성 컬럼 (VIRTUAL)',
   '`CASE WHEN SKU_ID IS NOT NULL THEN \'SKU\' WHEN STYLE_COLOR_ID IS NOT NULL THEN \'COLOR\' ELSE \'STYLE\' END`. 인덱스가 없어 `VIRTUAL` (MY-10 A, PC-197 A).'),
  ('CONTENT_VERSION_NO','표시 내용 버전 번호','Display Content Version Number','INT','N','','CK (> 0)','같은 대상(스타일, 컬러, SKU, 유형)에서 1부터. 같은 대상의 최근 행을 잠그고 + 1. 내렸다 다시 게시해도 새 번호 (PC-197 A). 예: 코트 고시 v2.'),
 ]),
 ('표시 내용', [
  ('CONTENT_JSON','표시 내용 (고객 화면 최종 값)','Displayed Content JSON','JSON','N','','',
   '유형별 구조(`CONTENT_SCHEMA_VER`). 원천을 합친 고객 화면의 최종 값이다. 예: 고시의 품질보증·A/S는 브랜드 기본값이 들어간 문구, 제조연월은 그때 캐시 값, 실측표는 SKU 예외까지 합친 사이즈별 값. 미디어 유형은 표시 순서와 대체 텍스트 (PC-195 A).'),
  ('CONTENT_HASH','표시 내용 해시','Displayed Content Hash','BINARY(32)','N','','',
   '정규화한 `CONTENT_JSON`과, 미디어 유형(대표 이미지·상세 이미지·영상)이면 정규화한 미디어 증빙 목록(미디어 ID 순, 경로는 빼고 미디어 ID·파일 SHA-256·저장소 객체 버전·표시 순서·노출 채널)을 이어 붙인 값의 SHA-256. '
   '대체 텍스트와 순서가 같아도 파일만 바뀌면 해시가 달라 새 버전이 생긴다. 예: 코트 대표 사진을 색 보정한 파일로 바꿈 (PC-269 A). 새 버전을 만들기 전에 진행 중 버전의 해시와 같으면 만들지 않는다(복원·재게시는 같아도 새 버전). 분쟁 때 저장 내용이 바뀌지 않았음을 대조한다. 중복 방지 UK로는 쓰지 않는다 (PC-198 A).'),
  ('CONTENT_SCHEMA_VER','표시 내용 JSON 구조 버전','Displayed Content JSON Schema Version','INT','N','','CK (> 0)','유형별 1부터, JSON 구조를 바꿀 때만 올린다. 옛 행은 이 버전의 구조로 읽는다 (PC-198 A).'),
  ('MEDIA_EVIDENCE_JSON','표시 미디어 파일 증빙 목록','Displayed Media File Evidence JSON','JSON','Y','','',
   '대표 이미지·상세 이미지·영상 유형이면 필수(CHECK), 그 밖에는 NULL. 항목: 미디어 ID, 파일 SHA-256(`PRD_STYLE_MEDIA.FILE_SHA256_HASH`), 저장소 객체 버전, 경로, 표시 순서, 쇼핑몰 노출 채널. 경로가 같은 교체본과 구분한다. 경로를 뺀 항목이 내용 해시에 들어간다 (PC-269 A). '
   '이 버전을 종료할 때 목록의 미디어 행 최소 보존 일시(`FILE_RETAIN_UNTIL_AT`)를 이 행의 최소 보존 일시보다 늦게 늘린다 (PC-203 A, PC-179 A).'),
 ]),
 ('표시 기간', [
  ('DISPLAY_START_AT','이 버전 표시 시작 일시','Display Start At',TS,'N','','','게시를 시작한 시각. 첫 버전 행은 공개 일정이 된 대상(스타일·컬러)을 공개 시작 배치가 최초 공개 일시와 한 트랜잭션에서 게시 시각으로 쓴다. 그 커밋 전에는 대상이 공개되지 않으므로 시작은 실제로 보이기 시작한 시각이다 (PC-300 A, PC-304 A). 출고 예정일 유형은 컬러·SKU 행의 지금 출고 예정 고지 시작 일시(`SHIPMENT_SCHEDULE_DISPLAY_START_AT`)와 같은 값 (PC-131 A, PC-142 A, PC-194 A).'),
  ('DISPLAY_END_AT','이 버전 표시 종료 일시','Display End At',TS,'Y','','','NULL = 지금 표시 중. 바꾸거나 내릴 때 채운다. 시작보다 늦다(CHECK, NULL이면 통과) (PC-194 A).'),
  ('DISPLAY_END_REASON_CD','표시 종료 사유 코드','Display End Reason Code','VARCHAR(30)','Y','','CK (값 목록)','종료 일시와 함께 값이 있다(CHECK). 교체인지, 내림·단종·예약 판매 종료로 공백이 생겼는지 구분한다 (PC-200 A). 교체 트랜잭션 안에서는 잠깐 `UNPUBLISHED`로 닫았다가 새 행을 넣은 뒤 `REPLACED`로 바꾼다 (PC-265 A).'),
  fk('REPLACED_BY_DISPLAY_CONTENT_HIST_ID','교체한 다음 버전 식별 번호','Replacing Display Content History Identifier','PRD_DISPLAY_CONTENT_HIST',null='Y',
     desc='종료 사유가 `REPLACED`일 때만 값이 있다(CHECK). 옛 행이 새 행을 가리키므로 보통 옛 행이 먼저 지워져 FK와 충돌하지 않는다. 보존 연장 중인 행이 가리키는 행은 삭제 배치가 건너뛴다 (PC-200 A). 채우는 순서(임시 `UNPUBLISHED` → 새 행 INSERT → `REPLACED`와 이 값)는 테이블 설명 (PC-265 A).'),
 ]),
 ('변경 근거', [
  ('DISPLAY_CHANGE_REASON_CD','표시 내용 변경 사유 코드','Display Content Change Reason Code','VARCHAR(30)','N','','CK (값 목록)','이 버전이 생긴 이유. 최초 게시도 사유를 둔다. 오기 정정은 가격 변경 사유와 이름을 맞춰 `CORRECTION` (PC-199 A).'),
  ('DISPLAY_CHANGE_REASON_CN','표시 내용 변경 상세 사유','Display Content Change Reason Detail','VARCHAR(334)','Y','','','사유가 `CORRECTION`, `OTHER`이면 필수(CHECK). 예: "소재 겉감 울 60%를 70%로 정정, 시험성적서 재확인" (PC-199 A).'),
  ('CHANGED_ITEM_KEYS_JSON','변경된 표시 항목 키 목록','Changed Display Item Keys JSON','JSON','Y','','','직전 버전과 다른 항목 키 배열. 예: `["소재.겉감", "실측.L.TOTAL_LENGTH"]`. 게시 때 앞뒤 JSON을 비교해 한 번 계산한다. 최초 게시나 비교할 직전 버전이 없으면 NULL (PC-199 A).'),
  ('CONTENT_AUTHOR_ADMIN_USER_ID','수정안 작성 관리자 식별 번호','Content Author Administrator Identifier',ID,'Y','',f'FK → {ADM}','수정안(`PRD_STYLE.PENDING_REVISION_JSON`)이나 최초 등록 내용을 쓴 관리자. 원천 값 변경·출고 예정일 자동 반영이면 NULL. 사유별 필수 여부는 애플리케이션 검사 (PC-201 A).'),
  ('APPROVED_BY_ADMIN_USER_ID','검수 승인 관리자 식별 번호','Approving Administrator Identifier',ID,'Y','',f'FK → {ADM}','판매 등록·수정 검수를 승인한 관리자. 게시자는 시스템 컬럼 `CREATED_BY_*`가 남긴다 (PC-201 A).'),
  ('APPROVAL_STATUS_HIST_ID','근거 검수 상태 이력 식별 번호','Basis Approval Status History Identifier',ID,'Y','','FK → `SYS_STATUS_HIST`','이 버전을 승인한 상태 이력 행. 검수 요청·반려·승인은 시스템 상태 이력에만 남긴다(M-5 C). 상태 이력은 파티션 없이 이 FK를 받는다 (PC-201 A, 시스템 SY-3 A, PC-325 A).'),
  ('RESTORED_FROM_DISPLAY_CONTENT_HIST_ID','되살린 원래 버전 식별 번호','Restored From Display Content History Identifier',ID,'Y','','',
   '이전 내용을 다시 게시한 버전이면 그 원래 행. 원래 행이 보존 기간 뒤 지워질 수 있어 FK 없이 값만 둔다. 변경 사유 `RESTORED_VERSION` ⇔ NOT NULL (CHECK, PC-201 A).'),
 ]),
 ('고시 근거', [
  ('ITEM_NOTICE_GROUP_CD','게시 당시 상품정보제공고시 품목군 코드','Item Notice Group Code at Publication','VARCHAR(30)','Y','','CK (값 목록)',
   '관리 분류 `PRD_CATEGORY.ITEM_NOTICE_GROUP_CD`와 같은 값 목록을 쓴다. 그 값 목록이 바뀌면 이 컬럼의 값 목록 CK를 함께 고친다. 나중에 관리 분류를 바꿔도 당시 품목군이 남는다. 유형 `ITEM_NOTICE`이면 NOT NULL, 그 밖에는 NULL (CHECK, PC-202 A).'),
  ('NOTICE_REGULATION_REVISION_DT','적용 상품정보제공고시 개정 시행일','Applied Item Notice Regulation Revision Date','DATE','Y','','',
   '고시 항목 목록이 따른 「전자상거래 등에서의 상품 등의 정보제공에 관한 고시」 개정 시행일. 시행일은 공통코드 정책값 `PRODUCT_POLICY.NOTICE_REGULATION_REVISION_DT`에서 복사한다 (공통 CM-40 A). 유형 `ITEM_NOTICE`이면 NOT NULL, 그 밖에는 NULL (CHECK, PC-202 A).'),
  ('SOURCE_VERSION_REFS_JSON','표시 내용 구성 원천 버전 목록','Display Content Source Version References JSON','JSON','Y','','',
   '최종 값을 합친 원천과 그 시점. 예: `{"PRD_STYLE_CONTENT.ROW_VERSION_NO": 3, "PRD_BRAND.NOTICE_DEFAULT_VERSION_NO": 2, "EARLIEST_STOCK_MANUFACTURED_YM": "202608"}`. 원천을 합치지 않는 유형은 NULL (PC-202 A). 브랜드 고시 기본값은 시각 대신 개정 번호로 남긴다 (PC-230 A).'),
 ]),
 ('화면 증빙', [
  ('RENDER_TEMPLATE_VER','상세 화면 템플릿 버전','Detail Page Render Template Version','VARCHAR(30)','Y','','','이 유형을 그린 상세 화면 템플릿 버전. 같은 JSON도 개편 전후 배치가 다르다. NULL = 템플릿 버전 관리 전 (PC-207 A).'),
  ('CAPTURE_FILE_URL','게시 화면 캡처 파일 경로','Published Page Capture File URL','VARCHAR(500)','Y','','',
   '게시 뒤 비동기로 찍은 상세 화면 캡처(이미지 또는 보관용 HTML). 캡처 2개와 종료·보존 컬럼만 행을 넣은 뒤 바꿀 수 있다. 캡처 파일은 이 행의 최소 보존 일시까지 지우지 않는다 (PC-207 A).'),
  ('CAPTURE_FILE_SHA256_HASH','게시 화면 캡처 파일 해시','Published Page Capture File SHA-256 Hash','BINARY(32)','Y','','','캡처 파일의 SHA-256. 경로와 함께 NULL이거나 함께 값이 있다(CHECK) (PC-207 A).'),
 ]),
 ('보존', [
  ('RETAIN_UNTIL_AT','표시 버전 최소 보존 일시','Display Version Retain Until',TS,'Y','','','종료할 때 종료 + 6개월로 채우고 더 늦을 때만 늘린다. 진행 중이면 NULL, 종료한 행이면 필수(종료 일시와 같은 UPDATE에서 쓴다, CHECK, PC-301 A). 매일 삭제 배치의 기준 (PC-204 A, PC-114 B 변경).'),
  ('RETENTION_HOLD_REASON_CN','보존 연장 사유','Retention Hold Reason','VARCHAR(334)','Y','','','6개월보다 늘렸을 때 필수(애플리케이션). 예: "소비자원 소재 표시 조사, 종결 시까지". 늘리면 미디어 증빙 목록의 파일 보존 일시도 같은 값 이상으로 늘린다 (PC-204 A).'),
 ]),
 ],
 idx=['IX `IX_PRD_DISPLAY_CONTENT_HIST_STYLE_ID_STYLE_COLOR_ID` (`STYLE_ID`, `STYLE_COLOR_ID`) (컬러 복합 FK `FK_PRD_DISPLAY_CONTENT_HIST_STYLE_ID_STYLE_COLOR_ID`의 인덱스, PC-266 A)',
      'UK `UK_PRD_DISPLAY_CONTENT_HIST_STY_ID_SC_ID_SKU_ID_DCT_CD_CV_NO` (원래 이름 `UK_PRD_DISPLAY_CONTENT_HIST_STYLE_ID_STYLE_COLOR_ID_SKU_ID_DISPLAY_CONTENT_TYPE_CD_CONTENT_VERSION_NO`, MY-6 A): '
      '함수 UK (`STYLE_ID`, `(COALESCE(STYLE_COLOR_ID, 0))`, `(COALESCE(SKU_ID, 0))`, `DISPLAY_CONTENT_TYPE_CD`, `CONTENT_VERSION_NO`). 같은 대상의 버전 번호 중복 방지 (PC-197 A)',
      'UK `UK_PRD_DISPLAY_CONTENT_HIST_STY_ID_SC_ID_SKU_ID_DCT_CD_DE_AT` (원래 이름 `UK_PRD_DISPLAY_CONTENT_HIST_STYLE_ID_STYLE_COLOR_ID_SKU_ID_DISPLAY_CONTENT_TYPE_CD_DISPLAY_END_AT`, MY-6 A): '
      '함수 UK (`STYLE_ID`, `(COALESCE(STYLE_COLOR_ID, 0))`, `(COALESCE(SKU_ID, 0))`, `DISPLAY_CONTENT_TYPE_CD`, `(CASE WHEN DISPLAY_END_AT IS NULL THEN 1 END)`). 진행 중 버전은 대상마다 하나. 끝난 행은 마지막 값이 NULL이라 겹치지 않는다 (PC-197 A)',
      'IX `IX_PRD_DISPLAY_CONTENT_HIST_STYLE_ID_DISPLAY_START_AT` (FK, 스타일별 이력과 시각 조회)', 'IX `IX_PRD_DISPLAY_CONTENT_HIST_SKU_ID` (FK, PC-142 A)',
      'IX `IX_PRD_DISPLAY_CONTENT_HIST_RETAIN_UNTIL_AT` (매일 삭제 배치, PC-204 A. 종료 일시 인덱스를 바꿈)',
      'IX `IX_PRD_DISPLAY_CONTENT_HIST_REPLACED_BY_DISPLAY_CONTENT_HIST_ID` (FK, PC-200 A)',
      'IX `IX_PRD_DISPLAY_CONTENT_HIST_CONTENT_AUTHOR_ADMIN_USER_ID`, `IX_PRD_DISPLAY_CONTENT_HIST_APPROVED_BY_ADMIN_USER_ID` (FK, PC-201 A)', 'IX `IX_PRD_DISPLAY_CONTENT_HIST_APPROVAL_STATUS_HIST_ID` (FK → `SYS_STATUS_HIST`, PC-325 A)'],
 check=['`SKU_ID` NOT NULL이면 `DISPLAY_CONTENT_TYPE_CD = \'SHIPMENT_SCHEDULE\'` AND `STYLE_COLOR_ID` NOT NULL (PC-142 A)',
        '`DISPLAY_CONTENT_TYPE_CD IN (\'ITEM_NOTICE\', \'DETAIL_TEXT\', \'WITHDRAWAL_NOTICE\', \'FUNCTIONAL_CLAIM\', \'SIZE_GUIDE\')`이면 `STYLE_COLOR_ID` IS NULL. `DISPLAY_CONTENT_TYPE_CD = \'SHIPMENT_SCHEDULE\'`이면 `STYLE_COLOR_ID` NOT NULL (PC-205 A)',
        '`DISPLAY_END_AT` IS NULL OR `DISPLAY_END_AT > DISPLAY_START_AT`',
        '`DISPLAY_END_AT`과 `DISPLAY_END_REASON_CD`는 함께 NULL이거나 함께 NOT NULL. `DISPLAY_END_REASON_CD = \'REPLACED\'` ⇔ `REPLACED_BY_DISPLAY_CONTENT_HIST_ID` NOT NULL (PC-200 A)',
        '`DISPLAY_CHANGE_REASON_CD IN (\'CORRECTION\', \'OTHER\')`이면 `DISPLAY_CHANGE_REASON_CN` NOT NULL. `DISPLAY_CHANGE_REASON_CD = \'RESTORED_VERSION\'` ⇔ `RESTORED_FROM_DISPLAY_CONTENT_HIST_ID` NOT NULL (PC-199 A, PC-201 A)',
        '`DISPLAY_CONTENT_TYPE_CD = \'ITEM_NOTICE\'` ⇔ `ITEM_NOTICE_GROUP_CD` NOT NULL, 같은 조건 ⇔ `NOTICE_REGULATION_REVISION_DT` NOT NULL (PC-202 A)',
        '`DISPLAY_CONTENT_TYPE_CD IN (\'MAIN_IMAGE\', \'MEDIA_GALLERY\')` ⇔ `MEDIA_EVIDENCE_JSON` NOT NULL (PC-203 A)',
        '`CAPTURE_FILE_URL`과 `CAPTURE_FILE_SHA256_HASH`는 함께 NULL이거나 함께 NOT NULL (PC-207 A)',
        '(`DISPLAY_END_AT` IS NULL AND `RETAIN_UNTIL_AT` IS NULL) OR (`DISPLAY_END_AT` IS NOT NULL AND `RETAIN_UNTIL_AT` IS NOT NULL AND `RETAIN_UNTIL_AT >= DISPLAY_END_AT + INTERVAL 6 MONTH`). 진행 중 행에는 보존 일시가 없고, 종료한 행에는 반드시 있다. 종료 분기의 `IS NOT NULL`이 없으면 보존 일시 NULL이 UNKNOWN으로 통과한다 (PC-204 A, PC-301 A로 종료 때 필수, PC-303 A로 NULL 검사 보완)'])

table(t='PRD_SALES_DAILY_STAT', ko='SKU 일별 판매 집계', en='SKU Daily Sales Statistics',
 desc='결제 완료 주문 기반 SKU × 일자 집계. 랭킹과 스타일 판매 캐시, 리오더 사이즈 배분, 관리자 통계 상품 판매 순위 화면(통계 ST-10 A)에 쓴다 (상품 결정 39 D, 39-1 A). 1차 테이블이다 (PC-334 A). DB 배치(MySQL Event Scheduler) 작업 `PRD_SALES_AGGREGATE`가 매일 01:20에 전날 + 최근 n일(통계 정책값 `STAT_REAGGREGATE_DAYS`)을 지우고 다시 넣는다 (MY-12 A, PC-337 A, PC-338 A).',
 basis='39 D, 39-1 A, PC-334 A~PC-338 A', pk='복합 PK (SALES_DT, SKU_ID)', cache='-', delete='삭제하지 않음 (집계)', part=('없음 (PC-115 B). 지우지 않는 집계라 파티션 제거의 이점이 없고, PK (`SALES_DT`, `SKU_ID`)가 날짜 순이라 날짜 구간 조회는 PK 범위만 읽는다. '
       'MySQL 파티션 테이블은 FK를 걸 수 없어 SKU FK를 지키려고 파티션을 두지 않는다 (MY-7 A 예외)'),
 keep='삭제하지 않음 (컬럼 검토 PC-18 C)', ldel=False,
 cols=[
 ('식별', [
  ('SALES_DT','판매 일자','Sales Date','DATE','N','','PK','판매는 주문 결제 완료 일시 `ORD_ORDER.PAYMENT_COMPLETED_AT`의 날짜(KST)이고 결제 완료된 주문만 센다. 통계 일 매출과 같은 날짜 기준이다. 취소·반품은 발생일(취소 처리 일시, 반품 완료 일시)의 행에 넣는다. 예: 12-09 23:50 주문, 12-10 00:05 결제면 12-10 행, 12-11 결품 취소 1장은 12-11 행 (PC-335 A, PC-337 A, 통계 ST-14 A).'),
  fk('SKU_ID','SKU 식별 번호','SKU Identifier','PRD_SKU',extra='PK'),
  ('STYLE_ID','스타일 식별 번호 (중복 저장)','Style Identifier (Denormalized)',ID,'N','','','스타일 단위 집계용.'),
  ('STYLE_COLOR_ID','스타일 컬러 식별 번호 (중복 저장)','Style Color Identifier (Denormalized)',ID,'N','','FK → `PRD_STYLE_COLOR` (복합 FK (`STYLE_ID`, 이 컬럼) → UK)','복합 FK `FK_PRD_SALES_DAILY_STAT_STYLE_ID_STYLE_COLOR_ID` (`STYLE_ID`, 이 컬럼) → 스타일 컬러 UK (`STYLE_ID`, `STYLE_COLOR_ID`)로 스타일·컬러 짝을 막는다. SKU에는 스타일 ID가 없어 SKU → 컬러 소속은 집계 배치가 SKU → 컬러 → 스타일 조인으로 두 ID를 만들어 넣고 매일 검증 배치가 대조한다. 예: 코트 SKU 행에 니트 스타일 ID가 들어가 코트 판매가 니트 캐시에 더해지는 것을 막는다 (PC-302 A, PC-266 A와 같은 방식).'),
 ]),
 ('수량·금액', [
  ('ORDER_QTY','주문 수량','Order Quantity','INT','N','0','CK (>= 0)','그날 결제 완료된 주문의 주문 상품 수량 합계 (PC-335 A).'),
  ('ORDER_AMT','주문 금액 (원화)','Order Amount (KRW)',AMT,'N','0','CK (>= 0)','상품 판매가 × 수량의 합계(할인 전, 배송비 제외). 통계 `PRODUCT_SALES_AMT`와 같은 정의다. 예: 니트 1장 판매가 129,000원에 등급 할인 3,870원·쿠폰 10,000원이 붙어도 129,000원 (PC-336 A).'),
  ('CANCELED_QTY','취소 수량','Cancel Quantity','INT','N','0','CK (>= 0)','그날 취소 처리된 주문 상품 취소 수량 합계(1차는 결품 취소). 원래 결제 일자 행은 고치지 않는다 (PC-337 A).'),
  ('CANCEL_AMT','취소 금액 (원화)','Cancel Amount (KRW)',AMT,'N','0','CK (>= 0)','취소 수량 × 판매가 (할인 전, PC-336 A).'),
  ('RETURNED_QTY','반품 수량','Return Quantity','INT','N','0','CK (>= 0)','그날 반품 완료된 수량 합계 (2차 클레임, PC-337 A).'),
  ('RETURN_AMT','반품 금액 (원화)','Return Amount (KRW)',AMT,'N','0','CK (>= 0)','반품 수량 × 판매가 (할인 전, PC-336 A, 2차).'),
  ('AGGREGATED_AT','집계 일시','Aggregated At',TS,'N','','','이 행을 마지막으로 넣은 집계 작업 실행 시각. 최근 n일은 날마다 다시 넣어 바뀐다 (PC-337 A).'),
 ]),
 ],
 idx=['IX `IX_PRD_SALES_DAILY_STAT_STYLE_ID_SALES_DT`', 'IX `IX_PRD_SALES_DAILY_STAT_SKU_ID` (FK, PK가 `SALES_DT`로 시작해 SKU FK에 따로 둔다)', 'IX `IX_PRD_SALES_DAILY_STAT_STYLE_ID_STYLE_COLOR_ID` (`STYLE_ID`, `STYLE_COLOR_ID`) (복합 FK, PC-302 A)'])

# =========================================================== 10. 회원 도메인 추가 예정
table(t='MBR_RESTOCK_NOTIFICATION_REQUEST', ko='회원 재입고 알림 신청 (SKU 단위)', en='Member Restock Notification Request (SKU Level)',
 desc='회원 × SKU 신청 (상품 결정 36 B, 36-1 `MBR`). 회원 소유 목록: 회원 취소, 단종, 휴면 전환(R-6 A), 탈퇴 확정 때 물리 삭제하고, 발송한 행은 발송 뒤 30일(R-1 B), 발송하지 않은 행은 신청 뒤 90일(R-3 B)이 지나면 매일 배치로 물리 삭제한다. 발송은 `MBR_MEMBER_SETTING.RESTOCK_NOTIFICATION_YN` = Y인 회원에게만 하고, 수신이 꺼져 있어도 신청은 남긴다 (R-2 B). 입고 수량 × 5배까지 신청 순서대로 보내고 나머지는 다음 입고 때 이어서 보낸다 (R-5 B). 회원당 신청은 50개까지 (애플리케이션 검사, R-4 B). 일수·상한·배수는 공통코드 정책값이다 (R-9 B). 회원 도메인 문서(컬럼정의서, ERD, 정책명세)에 2026-11-24 반영했다. 사이즈 추천 결과 테이블은 두지 않는다 (컬럼 검토 M-13 B).',
 basis='상품 36 B, 36-1, 42 세부 B, 컬럼 검토 R-1~R-9', pk='복합 PK (MEMBER_ID, SKU_ID)', cache='-', delete='물리 삭제 (회원 소유 목록)', part='없음', keep='발송 뒤 30일, 미발송 신청은 신청 뒤 90일 (R-1 B, R-3 B)', ldel=False,
 cols=[
 ('식별', [
  fk('MEMBER_ID','신청 회원 식별 번호','Requesting Member Identifier','MBR_MEMBER',extra='PK'),
  fk('SKU_ID','신청 SKU 식별 번호','Requested SKU Identifier','PRD_SKU',extra='PK'),
 ]),
 ('신청·발송', [
  ('REQUESTED_AT','신청 일시','Requested At',TS,'N','','','발송 순서(R-5 B)와 유효 기간(R-3 B)의 기준. 발송 뒤 다시 신청하면 지금 시각으로 갱신한다 (R-8 A).'),
  ('REQUEST_SOURCE_CD','신청 경로 코드','Request Source Code','VARCHAR(30)','N','','CK (회원 정의서)','마지막으로 신청한 화면. 값 목록은 회원 공통코드 `RESTOCK_REQUEST_SOURCE`(상품 상세 `PRODUCT_DETAIL` / 장바구니 `CART` / 위시리스트 `WISHLIST`)이고 회원 정의서가 기준이다. 다른 화면에서 같은 SKU를 다시 신청하면 그 경로로 바꾼다 (주문 OC-51 B, OC-53 A). 예: 상품 상세에서 신청한 니트 M을 장바구니에서 다시 신청하면 `CART`.'),
  ('NOTIFICATION_SENT_AT','알림 발송 일시','Notification Sent At',TS,'Y','','','NULL = 발송 대기. 발송 배치가 기록하고 30일 뒤 행을 지운다 (R-1 B). 같은 SKU를 다시 신청하면 NULL로 되돌린다 (R-8 A). 발송 기록 원본은 알림 도메인 통합 발송 이력.'),
 ]),
 ],
 idx=['IX `IX_MBR_RESTOCK_NOTIFICATION_REQUEST_SKU_ID_REQUESTED_AT` (입고 때 신청 순서대로 대상 추출, R-5 B)'])

TABLE_GROUPS = [  # 컬럼 검토 G-1 A (2026-11-24)
 ('상품 계층', ['PRD_STYLE', 'PRD_STYLE_CONTENT', 'PRD_STYLE_SALE_DETAIL', 'PRD_STYLE_COLOR', 'PRD_SKU', 'PRD_SET_COMPONENT']),  # PC-93 A: 콘텐츠는 스타일 바로 뒤, PC-105 A: 세트 구성은 SKU 뒤
 ('상품 상세 정보', ['PRD_STYLE_MEDIA', 'PRD_STYLE_MEDIA_USAGE', 'PRD_STYLE_FABRIC', 'PRD_STYLE_FUNCTIONAL_CLAIM']),
 ('가격', ['PRD_PRICE_HIST', 'PRD_PRICE_CHANGE_REQUEST', 'PRD_PRICE_END_CHANGE']),  # PC-120 A: 종료 변경 행은 요청 뒤
 ('연관·검색', ['PRD_STYLE_RELATION', 'PRD_SEARCH_INDEX_OUTBOX']),
 ('표시 기록·집계', ['PRD_DISPLAY_CONTENT_HIST', 'PRD_SALES_DAILY_STAT']),
 ('기준 정보', ['PRD_CATEGORY', 'PRD_BRAND', 'PRD_SEASON', 'PRD_COLOR', 'PRD_FABRIC']),
 ('회원 도메인 추가 예정 (상품 결정 36)', ['MBR_RESTOCK_NOTIFICATION_REQUEST']),
]

# ---------------------------------------------------------------- 코드 값 (CHECK + SYS_CODE)
# 컬럼 이름 → [(코드, 한글, 영문, 설명, 정렬)]. 회원 도메인 그룹을 그대로 쓰는 것은 REUSE에 적는다.
def vals(*xs):
    return [(c, k, e, d, i) for i, (c, k, e, d) in enumerate(xs, 1)]

LEVEL3 = lambda a, b, c: vals(*a)
CODES = {
 'STYLE_COMPOSITION_TYPE_CD': vals(('SINGLE','단품','Single','구성품 수 1'),('MULTI_PACK','멀티팩','Multi Pack','같은 상품 여러 개. 2팩 등. 구성품 수 2 이상, 개당 가격 표시 (이름 PC-125 A)'),('SET','세트','Set','서로 다른 구성품 (이름 PC-125 A). 상의+하의를 한 SKU로 생산·입고. 구성품 수 2 이상, 구성품별 소재·실측 고시 (PC-96 A)')),  # PC-95 B
 'SEASON_TYPE_CD': vals(('SS','봄여름','Spring/Summer',''),('FW','가을겨울','Fall/Winter','')),
 'ITEM_NOTICE_GROUP_CD': vals(('CLOTHING','의류','Clothing','고시 품목 1'),('SHOES','구두·신발','Shoes',''),('BAG','가방','Bag',''),('FASHION_ACCESSORY','패션잡화 (모자, 벨트, 액세서리)','Fashion Accessory','')),
 'SIZE_SYSTEM_CD': vals(('TOP_SIZE','상의 알파벳 사이즈','Top Alpha Size','회원 그룹 `TOP_SIZE` 값 사용'),('BOTTOM_SIZE','하의 알파벳 사이즈','Bottom Alpha Size','회원 그룹 `BOTTOM_SIZE`'),('WAIST_SIZE','허리 인치 사이즈','Waist Inch Size','회원 그룹 `WAIST_SIZE`'),('SHOE_SIZE','신발 mm 사이즈','Shoe Millimeter Size','회원 그룹 `SHOE_SIZE`'),('FREE_SIZE','프리 사이즈','Free Size','새 그룹 `FREE_SIZE` (값 `FREE`, 상품 결정 47 A)')),
 'COLOR_FAMILY_CD': vals(('BLACK','블랙 계열','Black',''),('WHITE','화이트 계열','White',''),('GRAY','그레이 계열','Gray',''),('BEIGE','베이지 계열','Beige',''),('BROWN','브라운 계열','Brown',''),('NAVY','네이비 계열','Navy',''),('BLUE','블루 계열','Blue',''),('GREEN','그린 계열','Green',''),('KHAKI','카키 계열','Khaki',''),('RED','레드 계열','Red',''),('PINK','핑크 계열','Pink',''),('PURPLE','퍼플 계열','Purple',''),('YELLOW','옐로 계열','Yellow',''),('ORANGE','오렌지 계열','Orange',''),('MULTI','멀티','Multi','패턴·배색'),('NONE','컬러 없음','None','가상 컬러 `NONE` 행 전용 (상품 결정 47 A)')),
 # PC-251·PC-257·PC-259·PC-261·PC-262 A (2026-12-05): 컬러 마스터 보강
 'COLOR_PALETTE_TYPE_CD': vals(('CORE','상시 기본색','Core Color','매 시즌 계속 쓰고 리오더한다. 예: 블랙, 네이비'),('SEASONAL','시즌색','Seasonal Color','한 시즌 유행색. 시즌오프 때 소진하고 다음 팔레트에서 중지를 검토한다'),('LIMITED','한정색','Limited Color','협업·한정. 다시 생산하지 않는다')),
 'COLOR_LIGHTNESS_BAND_CD': vals(('LIGHT','밝음','Light','예: 밝은 그레이'),('MEDIUM','중간','Medium','예: 중간 톤 블루'),('DARK','어두움','Dark','예: 딥 네이비')),
 'COLOR_SATURATION_BAND_CD': vals(('LOW','낮음','Low','예: 탁한 세이지'),('MEDIUM','중간','Medium','예: 기본 그린'),('HIGH','높음','High','예: 선명한 그린')),
 'COLOR_UNDERTONE_CD': vals(('WARM','웜 기조','Warm','예: 베이지빛 그레이'),('COOL','쿨 기조','Cool','예: 푸른빛 그레이'),('NEUTRAL','중립','Neutral','어느 쪽으로도 치우치지 않음')),
 'COLOR_STOP_REASON_CD': vals(('DUPLICATE_MERGED','중복 통합','Duplicate Merged','이름만 다른 같은 색. 후속 컬러 필수'),('PALETTE_RETIRED','팔레트 운영 종료','Palette Retired','앞으로 출시하지 않음. 후속 컬러 허용'),('REFERENCE_REVIEW','기준 재검토','Reference Review','견본 분실·변색 등으로 기준을 다시 정할 때까지 중지'),('PREPARING','사용 시작 전','Preparing','승인 전 초안 (PC-250 A)'),('OTHER','기타','Other','상세 사유 필수')),
 'EXTERNAL_COLOR_STANDARD_CD': vals(('PANTONE_TCX','팬톤 원단 (TCX)','Pantone TCX','원단 컬러 지시 기본'),('PANTONE_TPG','팬톤 종이 (TPG)','Pantone TPG','라벨·포장 등 인쇄물'),('OTHER','기타','Other','다른 체계. 번호에 체계 이름을 함께 적는다')),
 'COLOR_MEASUREMENT_CONDITION_CD': vals(('D65_10_SCI','D65 광원·10° 관찰자·정반사 포함','D65 10 Degree SCI','기본 측정 조건'),('D65_10_SCE','D65 광원·10° 관찰자·정반사 제외','D65 10 Degree SCE','광택 원단 외관 비교'),('TL84_10_SCI','TL84 광원·10° 관찰자·정반사 포함','TL84 10 Degree SCI','형광등 조명 비교'),('OTHER','기타','Other','조건은 기준 견본 기록에 적는다')),
 'THICKNESS_CD': vals(('THIN','얇음','Thin',''),('MEDIUM','보통','Medium',''),('THICK','두꺼움','Thick','')),
 'STRETCH_CD': vals(('NONE','신축성 없음','None',''),('LOW','약간 있음','Low',''),('HIGH','좋음','High','')),
 'FIBER_CD': vals(('COTTON','면','Cotton',''),('LINEN','마 (린넨)','Linen',''),('WOOL','울','Wool',''),('CASHMERE','캐시미어','Cashmere',''),('SILK','실크','Silk',''),('POLYESTER','폴리에스터','Polyester',''),('NYLON','나일론','Nylon',''),('ACRYLIC','아크릴','Acrylic',''),('RAYON','레이온','Rayon',''),('POLYURETHANE','폴리우레탄 (스판덱스)','Polyurethane',''),('LEATHER','천연 가죽','Leather',''),('DOWN','솜털','Down','충전재'),('FEATHER','깃털','Feather','충전재'),('OTHER','기타 섬유','Other','[확인 필요]')),
 'FUNCTIONAL_CLAIM_CD': vals(('WATERPROOF','방수','Waterproof',''),('WATER_REPELLENT','발수','Water Repellent',''),('WINDPROOF','방풍','Windproof',''),('COOLING','냉감','Cooling',''),('HEAT_RETENTION','보온·발열','Heat Retention',''),('MOISTURE_WICKING','흡습속건','Moisture Wicking',''),('UV_PROTECTION','자외선 차단','UV Protection',''),('ANTIBACTERIAL','항균·방취','Antibacterial',''),('OTHER','기타 기능성','Other','표시 문구로 구체화')),
 'TEST_TARGET_CD': vals(('FINISHED_GOODS','완제품','Finished Goods',''),('FABRIC','원단','Fabric','')),
 'STYLE_OPERATION_TYPE_CD': vals(('CORE','상시','Core','시즌을 넘어 계속 판매. 시즌마다 캐리오버 새 스타일 (상품 결정 23 C)'),('SEASONAL','시즌','Seasonal','한 시즌 판매'),('LIMITED','한정','Limited','수량·기간 한정'),('COLLABORATION','협업','Collaboration','다른 브랜드·작가와 협업')),
 'PRICE_CHANGE_APPROVAL_STATUS_CD': vals(('NOT_REQUIRED','결재 불필요','Not Required','한도 안의 변경. 바로 예약 효력'),('PENDING','결재 대기','Pending','스케줄러가 반영하지 않음'),('APPROVED','승인','Approved',''),('REJECTED','반려','Rejected','미반영 행 모두 철회 (PC-63 A)'),('EXPIRED','결재 기한 경과','Expired','결재 대기 중 적용 시작이 지남. 배치가 처리 (PC-63 A)')),
 'PRICE_WITHDRAWAL_REASON_CD': vals(('INPUT_ERROR','입력 오류','Input Error','적용 전에 오입력 발견'),('PLAN_CHANGED','계획 변경','Plan Changed',''),('DISCOUNT_EXTENDED','할인 연장','Discount Extended','복귀 행만 철회'),('SUPERSEDED','다른 변경으로 대체','Superseded','`SUPERSEDED_BY_PRICE_HIST_ID` 필수 (PC-58 A). 스타일 전체 특가를 앞당길 때 기존 복귀 행도 이 사유 (PC-345 A)'),('APPROVAL_REJECTED','결재 반려','Approval Rejected','가격 변경 요청 반려 때 자동 (PC-63 A)'),('APPROVAL_EXPIRED','결재 기한 경과','Approval Expired','배치 처리, 철회 관리자 NULL (PC-63 A)'),
 ('DISCOUNT_BASIS_CHANGED','할인 근거 변경','Discount Basis Changed','결재 대기 중 정가 예약이 바뀌어 승인 때 다시 계산한 할인율이 스타일별 결재 근거보다 커 MD가 철회. 철회 관리자 필수 (PC-267 A, PC-275 A, PC-279 A)'),('DISCOUNT_BASIS_AUTO_WITHDRAWN','할인 근거 변경 자동 철회','Discount Basis Changed Auto Withdrawn','반영 때 스케줄러가 다시 계산해 결재 근거·한도를 넘은 원인 행, 또는 반영 직후 판매가가 정가를 넘는 원인 행을 자동 철회. 가격 이력 행에만, 철회 관리자 NULL (PC-276 A, PC-279 A, PC-288 B)'),
 ('APPLY_PERIOD_EXPIRED','적용 기간 경과 자동 철회','Apply Period Expired Auto Withdrawn','반영 전에 적용 종료 일시가 지난 판매가 행과, 그 특가의 복귀 행(같은 저장 + `EXTENDED_SALE_PRICE_HIST_ID`로 가리키는 연장 복귀 행)을 스케줄러가 자동 철회 (배치 지연 등). 가격 이력 행에만, 철회 관리자 NULL (PC-290 A, PC-291 A)'),('OTHER','기타','Other','상세 사유 필수')),
 'PRICE_ROW_TYPE_CD': vals(('LIST_PRICE','정가 행','List Price Row','`LIST_PRICE_AMT`만, 종료 일시 없음'),('SALE_PRICE','판매가 행','Sale Price Row','`SALE_PRICE_AMT`만. 마크다운·복귀는 이 행'),('SKU_EXTRA_PRICE','SKU 추가 금액 행','SKU Extra Price Row','`SKU_ID`, `EXTRA_PRICE_AMT`만')),
 'PRICE_CHANGE_REQUEST_STATUS_CD': vals(('DRAFT','작성 중','Draft','가격 행은 반영·겹침 검사·캐시에서 제외'),('REQUESTED','요청 완료','Requested','겹침 검사·결재 필요 여부 계산 완료. 결재 상태로 다음 단계 판단')),
 'END_CHANGE_TYPE_CD': vals(('SET_END','처음 종료 정하기','Set End','종료 없이 시작한 특가에 종료를 정함'),('EXTEND','연장','Extend','할인 한도 검사 대상'),('SHORTEN','앞당기기','Shorten','')),  # PC-187 A, 생성 컬럼
 'END_CHANGE_REASON_CD': vals(('CAMPAIGN_PLAN','행사 계획 변경','Campaign Plan Changed',''),('STOCK_CLEARANCE','재고 소진','Stock Clearance','연장'),('STOCK_SHORTAGE','재고 부족','Stock Shortage','앞당김'),('CORRECTION','입력 오류 정정','Correction','상세 사유 필수'),('OTHER','기타','Other','상세 사유 필수')),  # PC-188 A
 'END_CHANGE_STATUS_CD': vals(('PENDING','반영 대기','Pending','요청 완료·결재 대기·승인 직전'),('APPLIED','반영','Applied','반영 일시 필수'),('NOT_APPLIED','반영하지 않음','Not Applied','조건이 맞지 않아 끝냄. 새 요청으로 다시'),('WITHDRAWN','철회','Withdrawn','행 철회, 요청 철회·반려·기한 경과 복사')),  # PC-182 A
 'APPLY_FAILURE_REASON_CD': vals(('BASE_CHANGED','기준값 변경','Base Changed','다른 요청이 먼저 종료를 바꿈. 충돌 때 본 값 기록'),('TARGET_CLOSED','대상 종료·철회','Target Closed',''),('DEADLINE_PASSED','반영 마감 경과','Deadline Passed','PC-185 A'),('PERIOD_OVERLAP','다른 특가와 겹침','Period Overlap','PC-186 A'),('DISCOUNT_BASIS_CHANGED','할인 근거 변경','Discount Basis Changed','반영 때 다시 계산한 연장 구간 할인율이 결재 근거보다 크거나 한도를 넘게 됨 (PC-267 A)')),  # PC-182 A
 'DISCOUNT_LIMIT_SOURCE_CD': vals(('STYLE_OVERRIDE','스타일 지정 한도','Style Override','`PRD_STYLE.MAX_DISCOUNT_RT`'),('DEFAULT_POLICY','회사 기본 한도','Default Policy','정책값 `PRODUCT_POLICY.MAX_DISCOUNT_RATE_DEFAULT`')),  # PC-189 A
 'TAXATION_TYPE_CD': vals(('TAXABLE','과세','Taxable','의류·잡화'),('TAX_EXEMPT','면세','Tax Exempt','면세 상품이 생길 때')),
 'TARGET_GENDER_CD': vals(('MALE','남성','Male',''),('FEMALE','여성','Female',''),('UNISEX','공용','Unisex','')),
 'STYLE_STAGE_CD': vals(('PLANNING','기획','Planning','품번 발번'),('PRODUCTION','생산','Production','생산 발주 이후'),('SALES_REGISTRATION','판매 등록','Sales Registration','판매 등록 작업 시작. 판매 화면 조회 대상 (PC-26 A)'),('DROPPED','출시 전 취소','Dropped Before Launch','기획·생산, 또는 최초 승인 전의 판매 등록에서 갈 수 있는 종료 값 (PC-24 A, PC-62 A)')),
 'REGISTRATION_STATUS_CD': vals(('DRAFT','작성 중','Draft',''),('INSPECTION_REQUESTED','검수 요청','Inspection Requested',''),('REJECTED','반려','Rejected',''),('APPROVED','승인','Approved','최초 승인 뒤에만 판매 중으로 바꿀 수 있다'),('MODIFICATION_REQUESTED','수정 검수 요청','Modification Requested','최초 승인 뒤 수정 검수 중. 기존 승인 내용으로 계속 판매 (PC-25 A)')),
 'DISCONTINUATION_REASON_CD': vals(('SEASON_END','시즌 종료','Season End',''),('LOW_SALES','판매 부진','Low Sales',''),('QUALITY_ISSUE','품질 문제','Quality Issue',''),('MATERIAL_UNAVAILABLE','원부자재 단종','Material Unavailable',''),('REPLACED','후속 상품 대체','Replaced by Successor','연관 상품 `SUCCESSOR` 필수 (애플리케이션)')),
 'PRE_LAUNCH_DROP_REASON_CD': vals(('COST_OVER','원가 초과','Cost Over',''),('SAMPLE_REJECTED','샘플 불합격','Sample Rejected',''),('FACTORY_UNAVAILABLE','공장 확보 실패','Factory Unavailable',''),('PLAN_CHANGED','기획 변경','Plan Changed','')),
 'SALE_STATUS_CD': vals(('READY','판매 준비','Ready',''),('ON_SALE','판매 중','On Sale','품절은 재고에서 계산'),('SUSPENDED','판매 중지','Suspended',''),('DISCONTINUED','단종','Discontinued','재입고 알림 신청·위시리스트 물리 삭제 (상품 결정 42)')),
 'PURCHASE_TARGET_CD': vals(('ALL','전체','All','비회원 포함'),('MEMBER','회원 전용','Member Only',''),('EMPLOYEE','임직원 전용','Employee Only','회원 C-39 임직원 자격'),('GRADE_OR_ABOVE','등급 이상 전용','Grade or Above','`MIN_PURCHASE_GRADE_CD` 필수')),
 'WITHDRAWAL_RESTRICTION_CD': vals(('NONE','제한 없음','None',''),('VALUE_DECREASE_BY_USE','사용·착용으로 가치 감소','Value Decrease by Use','전자상거래법 17조 2항 2호 (속옷·수영복 등)')),
 'DELIVERY_TYPE_CD': vals(('NORMAL','일반 배송','Normal',''),('SEPARATE','단독 배송','Separate','묶음 배송 불가')),
 'BOX_SIZE_CD': vals(('SMALL','소','Small','[확인 필요: 택배사 규격]'),('MEDIUM','중','Medium',''),('LARGE','대','Large',''),('EXTRA_LARGE','특대','Extra Large','')),
 'SHEERNESS_CD': vals(('NONE','비침 없음','None',''),('SLIGHT','약간 비침','Slight',''),('HIGH','비침 있음','High','')),
 'LINING_CD': vals(('NONE','안감 없음','None',''),('PARTIAL','부분 안감','Partial',''),('FULL','전체 안감','Full','')),
 'FABRIC_PART_CD': vals(('SHELL','겉감','Shell',''),('LINING','안감','Lining',''),('FILLING','충전재','Filling',''),('TRIM','배색·부속','Trim','')),
 'CARE_SYMBOL_CD': vals(('WASH_30','물세탁 30도','Wash 30',''),('WASH_40','물세탁 40도','Wash 40',''),('HAND_WASH','손세탁','Hand Wash',''),('DO_NOT_WASH','물세탁 불가','Do Not Wash',''),('BLEACH_ALLOWED','표백 가능','Bleach Allowed',''),('DO_NOT_BLEACH','표백 불가','Do Not Bleach',''),('TUMBLE_DRY_LOW','기계 건조 저온','Tumble Dry Low',''),('DO_NOT_TUMBLE_DRY','기계 건조 불가','Do Not Tumble Dry',''),('LINE_DRY','옷걸이 건조','Line Dry',''),('FLAT_DRY','뉘어서 건조','Flat Dry',''),('IRON_LOW','다림질 저온','Iron Low',''),('IRON_MEDIUM','다림질 중온','Iron Medium',''),('DO_NOT_IRON','다림질 불가','Do Not Iron',''),('DRY_CLEAN','드라이클리닝','Dry Clean',''),('DO_NOT_DRY_CLEAN','드라이클리닝 불가','Do Not Dry Clean','전체 목록은 KS K ISO 3758에서 확정 [확인 필요]')),
 'CERTIFICATION_TYPE_CD': vals(('SAFETY_CERTIFICATION','안전인증','Safety Certification',''),('SAFETY_CONFIRMATION','안전확인','Safety Confirmation',''),('SUPPLIER_CONFORMITY','공급자적합성확인','Supplier Conformity','')),
 'MEASUREMENT_PART_CD': vals(('TOTAL_LENGTH','총장','Total Length',''),('SHOULDER_WIDTH','어깨너비','Shoulder Width',''),('CHEST_WIDTH','가슴단면','Chest Width',''),('SLEEVE_LENGTH','소매길이','Sleeve Length',''),('WAIST_WIDTH','허리단면','Waist Width',''),('HIP_WIDTH','엉덩이단면','Hip Width',''),('THIGH_WIDTH','허벅지단면','Thigh Width',''),('RISE','밑위','Rise',''),('HEM_WIDTH','밑단단면','Hem Width',''),('FOOT_LENGTH','발길이','Foot Length','신발'),('HEEL_HEIGHT','굽 높이','Heel Height','신발')),
 'PREORDER_SUSPEND_REASON_CD': vals(('INBOUND_DELAY','입고 지연','Inbound Delay','납품일이 밀려 새 날짜가 확정되지 않음'),('QUALITY_CHECK','품질 확인 중','Quality Check','입고분 품질 확인(이염·봉제 불량 의심)이 끝나지 않음'),('OTHER','기타 운영 판단','Other','상세는 `SYS_STATUS_HIST` 사유 상세 (PC-130 A)')),
 'MEDIA_TYPE_CD': vals(('THUMBNAIL','썸네일','Thumbnail',''),('MAIN','메인','Main',''),('WEARING','착용','Wearing',''),('DETAIL','상세','Detail','이미지형 상세 (상품 결정 12 C)'),('FABRIC_CLOSEUP','소재 확대','Fabric Close-up',''),('VIDEO_GALLERY','상세 영상','Video Gallery','쇼핑몰 상세의 영상 자리. 종류가 영상이어야 한다 (PC-167 A, 전에는 값 `VIDEO`)'),('SWATCH','컬러칩','Color Swatch','옵션 선택용 원단 패턴 이미지. 검수 통과한 행이 컬러당 1개 (PC-134 A, PC-270 A)')),
 'MEDIA_KIND_CD': vals(('IMAGE','이미지','Image',''),('VIDEO','영상','Video','재생 시간 필수')),  # PC-167 A
 'FILE_REVIEW_STATUS_CD': vals(('PENDING','검수 대기','Pending',''),('PASSED','검수 통과','Passed','쇼핑몰 노출·게시 건 생성 가능'),('FAILED','검수 반려','Failed','반려 사유 필수. 교체본은 새 행')),  # PC-172 A
 'USAGE_STOP_REASON_CD': vals(('WRONG_CONTENT','내용 오류','Wrong Content','잘못된 가격 문구·다른 상품 사진. 교체본으로'),('RIGHTS_WITHDRAWN','사용 권한 철회','Rights Withdrawn','모델·제휴 조건 변경. 파생 파일도 함께 중지'),('FILE_DEFECT','파일 결함','File Defect','재생 깨짐 등. 다시 변환')),  # PC-173 A
 'DERIVATIVE_TYPE_CD': vals(('CROP','영역 자르기','Crop','세로 스토리 컷 등'),('RESIZE','크기 조정','Resize','목록용 축소본'),('TRANSCODE','영상 변환','Transcode','무음 변환본 등'),('GRAPHIC_EDIT','그래픽 편집','Graphic Edit','할인 문구 삽입 등')),  # PC-170 A
 'USAGE_PURPOSE_CD': vals(('PAID_AD','유료 광고','Paid Advertisement',''),('OWNED_SNS','자사 SNS 게시','Owned SNS Post',''),('CRM_MESSAGE','알림·이메일','CRM Message','알림톡·이메일 본문 이미지'),('EXTERNAL_MEDIA','외부 매체·보도','External Media','')),  # PC-178 A
 'USAGE_CHANNEL_CD': vals(('INSTAGRAM','인스타그램','Instagram',''),('YOUTUBE','유튜브','YouTube',''),('KAKAO','카카오','Kakao',''),('NAVER','네이버','Naver',''),('META_ADS','메타 광고','Meta Ads',''),('GOOGLE_ADS','구글 광고','Google Ads',''),('OTHER','기타','Other','')),  # PC-178 A
 'PLACEMENT_CD': vals(('FEED','피드','Feed',''),('STORY','스토리','Story',''),('REELS','릴스·쇼츠','Reels & Shorts',''),('BANNER','배너','Banner',''),('SEARCH','검색','Search',''),('MESSAGE','메시지','Message','')),  # PC-178 A
 'USAGE_STATUS_CD': vals(('PLANNED','게시 예정','Planned',''),('POSTED','게시 중','Posted',''),('TAKEDOWN_REQUESTED','내림 요청','Takedown Requested','자사는 내리기로 했고 외부 반영 대기'),('ENDED','종료','Ended','실제 내림 일시 필수'),('CANCELLED','취소','Cancelled','게시 전 취소')),  # PC-178 A
 'TAKEDOWN_REASON_CD': vals(('SCHEDULE_END','예정 종료','Schedule End',''),('WRONG_CONTENT','내용 오류','Wrong Content',''),('RIGHTS_WITHDRAWN','사용 권한 철회','Rights Withdrawn',''),('FILE_DEFECT','파일 결함','File Defect',''),('ALLOWED_PERIOD_END','사용 기한 만료','Allowed Period End','파일 사용 허용 종료 일시가 지남')),  # PC-178 A
 'PRICE_CHANGE_REASON_CD': vals(('INITIAL','최초 등록','Initial',''),('MARKDOWN','마크다운','Markdown','시즌오프 등'),('PRICE_INCREASE','가격 인상','Price Increase','정가·판매가'),('LIST_PRICE_DECREASE','정가 인하','List Price Decrease','정가 행. 할인(마크다운)과 구분 (PC-60 재확인 A)'),('RESTORE','이전 가격 복귀','Restore',''),('CORRECTION','오류 정정','Correction',''),('EXTRA_PRICE_CHANGE','SKU 추가 금액 변경','SKU Extra Price Change','SKU 추가 금액 행에만 (CHECK). 올림·내림 모두 쓰고 방향은 이전 행 금액과 비교해 안다 (PC-165 A)')),
 'COMPONENT_ROLE_CD': vals(('TOP','상의','Top',''),('BOTTOM','하의','Bottom',''),('OUTER','아우터','Outer',''),('INNER','이너','Inner','레이어드 세트의 안에 입는 옷'),('ONE_PIECE','원피스','One Piece',''),('ACCESSORY','부속품','Accessory','벨트, 파우치 등'),('OTHER','기타','Other','')),  # PC-153 A
 'BREAKDOWN_LABEL_ACTION_CD': vals(('KEEP_LABEL','기존 라벨 유지','Keep Label','낱개 행택이 이미 달려 있음'),('APPLY_UNIT_LABEL','낱개 라벨 새로 부착','Apply Unit Label','세트 봉투에만 바코드가 있을 때. 위치는 부착 위치 컬럼'),('REPLACE_LABEL','라벨 교체','Replace Label','세트용 라벨을 떼고 낱개 라벨을 붙임')),  # PC-159 A
 'REPACK_LABEL_ACTION_CD': vals(('KEEP_LABEL','기존 라벨 유지','Keep Label',''),('COVER_UNIT_BARCODE','낱개 바코드 가림','Cover Unit Barcode','출고 스캔에서 세트 대신 낱개가 찍히지 않게'),('REMOVE_UNIT_LABEL','낱개 라벨 제거','Remove Unit Label','')),  # PC-159 A
 'RELATION_TYPE_CD': vals(('COORDINATION','코디 추천','Coordination',''),('SETUP_PAIR','셋업 짝','Setup Pair','양방향'),('SUBSTITUTE','품절 시 대체','Substitute',''),('SUCCESSOR','후속 상품','Successor','캐리오버 연결 (상품 결정 23 C)')),
 'SEARCH_INDEX_EVENT_TYPE_CD': vals(('UPSERT','등록·수정','Upsert',''),('DELETE','삭제','Delete',''),('SOLD_OUT','품절 전환','Sold-Out Change','현재고 품절 시작 일시를 채우거나 비우는 재고 트랜잭션이 스타일 ID로 넣는다. 검색의 품절 제외 필터와 품절 상품 뒤로 정렬에 쓴다 (PC-348 A, 전시 PM-99 A)')),
 'OUTBOX_PROCESS_STATUS_CD': vals(('PENDING','대기','Pending',''),('COMPLETED','완료','Completed',''),('FAILED','실패','Failed','재시도 대상')),
 'DISPLAY_CONTENT_TYPE_CD': vals(('DETAIL_TEXT','상세 문구','Detail Text',''),('ITEM_NOTICE','상품정보제공고시','Item Notice',''),('WITHDRAWAL_NOTICE','청약철회 제한 고지','Withdrawal Notice',''),('MAIN_IMAGE','대표 이미지','Main Image','경로만'),('SHIPMENT_SCHEDULE','출고 예정일 고지','Shipment Schedule Notice','컬러별 예약 판매 출고 예정일 (PC-42 B). SKU별 출고 예정일이면 `SKU_ID`를 채운다 (PC-142 A)'),
   ('FUNCTIONAL_CLAIM','기능성 표시','Functional Claim','표시 문구와 시험성적서 파일·번호·기관. 스타일 범위 (PC-205 A)'),('PRODUCT_NAME','상품명','Product Name','스타일 범위는 상품명, 컬러 범위는 컬러 표시명 (PC-205 A)'),('MEDIA_GALLERY','상세 이미지·영상','Media Gallery','대표 이미지를 뺀 쇼핑몰 배치 미디어. 스타일·컬러 범위, 미디어 증빙 목록 필수 (PC-205 A)'),('SIZE_GUIDE','실측표','Size Guide','SKU 예외까지 합친 사이즈별 최종 실측. 스타일 범위 (PC-205 A)')),
 'DISPLAY_SCOPE_CD': vals(('STYLE','스타일 공통','Style',''),('COLOR','컬러','Color',''),('SKU','SKU','SKU','출고 예정일 고지만')),  # PC-197 A, 생성 컬럼
 'DISPLAY_CHANGE_REASON_CD': vals(('INITIAL_PUBLICATION','최초 게시','Initial Publication',''),('REVISION_APPROVED','수정 검수 승인','Revision Approved',''),('CORRECTION','오기 정정','Correction','상세 사유 필수'),('SOURCE_VALUE_CHANGED','원천 값 변경','Source Value Changed','브랜드 기본값·제조연월 캐시·SKU 실측 예외 등이 바뀌어 최종 값이 달라짐'),('SCHEDULE_CHANGED','출고 예정일 변경','Shipment Schedule Changed',''),('RESTORED_VERSION','이전 내용 복원','Restored Version','되살린 원래 버전 필수'),('REPUBLISHED','내렸다 다시 게시','Republished',''),('OTHER','기타','Other','상세 사유 필수')),  # PC-199 A
 'DISPLAY_END_REASON_CD': vals(('REPLACED','새 버전으로 교체','Replaced','다음 버전 필수'),('UNPUBLISHED','화면에서 내림','Unpublished','숨김·판매 중지. 교체 트랜잭션 중간의 임시 값으로도 쓴다 (PC-265 A)'),('DISCONTINUED','단종','Discontinued',''),('SCHEDULE_ENDED','예약 판매 종료','Preorder Schedule Ended','출고 예정일 고지가 끝남')),  # PC-200 A
 'CATEGORY_STOP_REASON_CD': vals(('TEMPORARY_REVIEW','분류 기준 점검 중','Temporary Review','오분류 점검 등 다시 쓸 예정'),('MERGED','다른 분류로 통합','Merged','후속 분류 필수'),('RETIRED','취급 종료','Retired','이 상품군 신규 등록 종료'),('PREPARING','사용 시작 전','Preparing','미리 시드하고 아직 열지 않음 (PC-215 C)'),('OTHER','기타','Other','상세 사유 필수')),  # PC-213 A
 'SEASON_STATUS_CD': vals(('PLANNING','기획 중','Planning','일정 준비, 품번 발급 가능'),('OPERATING','운영 중','Operating','출시 진행. 운영 계획 확정 필수'),('CLOSING','마감 검토 중','Closing','잔여재고·시즌오프 검토'),('CLOSED','운영 마감','Closed','검토 종결. 사용 여부 N, 사유 필수'),('CANCELLED','기획 취소','Cancelled','출시 전에 시즌 계획 취소. 사용 여부 N, 사유 필수')),  # PC-240 A
 'SEASON_END_REASON_CD': vals(('PLANNED_CLOSE','계획 마감','Planned Close','예정 절차 완료'),('EARLY_CLOSE','조기 마감','Early Close','남은 출시 중단, 상세 사유 필수'),('PLAN_CANCELLED','기획 취소','Plan Cancelled','시즌 미실행'),('OTHER','기타','Other','상세 사유 필수')),  # PC-241 A
 'BRAND_KIND_CD': vals(('BRAND','브랜드','Brand','독립 운영 단위'),('LINE','상품 라인','Line','상위 브랜드 필수 (PC-222 A)')),  # PC-222 A
 'BRAND_STOP_REASON_CD': vals(('TEMPORARY_HOLD','일시 중지','Temporary Hold','운영 기준 점검 등 다시 쓸 예정'),('REBRANDING','브랜드 개편','Rebranding','새 브랜드로 안내 전환, 후속 브랜드 허용'),('OPERATION_ENDED','운영 종료','Operation Ended','신규 운영 종료, 후속 브랜드 허용'),('PREPARING','사용 시작 전','Preparing','미리 등록하고 아직 열지 않음 (PC-227 A)'),('OTHER','기타','Other','상세 사유 필수')),  # PC-226 A
}
# 회원 도메인 공통코드 그룹을 그대로 쓰는 컬럼 (값 행은 회원 그룹 ID로 표시)
REUSE = {'MALL_DISPLAY_CHANNEL_CD': 'SALES_CHANNEL', 'FIT_CD': 'FIT', 'STYLE_MOOD_CD': 'STYLE_MOOD', 'SECONDARY_STYLE_MOOD_CD': 'STYLE_MOOD', 'DEFAULT_STYLE_MOOD_CD': 'STYLE_MOOD'}  # 스타일 무드: PC-97 B, PC-99 A
# 새 그룹 이름 (컬럼 → SYS_CODE_GROUP 코드). 지정이 없으면 컬럼 이름에서 `_CD`를 뺀 이름.
GROUP_NAME = {'END_CHANGE_TYPE_CD': 'PRICE_END_CHANGE_TYPE', 'END_CHANGE_REASON_CD': 'PRICE_END_CHANGE_REASON', 'END_CHANGE_STATUS_CD': 'PRICE_END_CHANGE_STATUS',  # PC-182~PC-189 A
              'APPLY_FAILURE_REASON_CD': 'PRICE_END_CHANGE_FAILURE_REASON', 'DISCOUNT_LIMIT_SOURCE_CD': 'DISCOUNT_LIMIT_SOURCE',
              'DERIVATIVE_TYPE_CD': 'MEDIA_DERIVATIVE_TYPE', 'FILE_REVIEW_STATUS_CD': 'MEDIA_FILE_REVIEW_STATUS', 'USAGE_STOP_REASON_CD': 'MEDIA_USAGE_STOP_REASON',  # PC-170~PC-178 A
              'USAGE_PURPOSE_CD': 'MEDIA_USAGE_PURPOSE', 'USAGE_CHANNEL_CD': 'MEDIA_USAGE_CHANNEL', 'PLACEMENT_CD': 'MEDIA_USAGE_PLACEMENT', 'USAGE_STATUS_CD': 'MEDIA_USAGE_STATUS', 'TAKEDOWN_REASON_CD': 'MEDIA_TAKEDOWN_REASON',
              'THICKNESS_CD': 'THICKNESS', 'STRETCH_CD': 'STRETCH', 'SALE_STATUS_CD': 'PRODUCT_SALE_STATUS'}
NEW_GROUPS_EXTRA = [('FREE_SIZE', '프리 사이즈', 'Free Size', '사이즈 체계 `FREE_SIZE`의 값 (상품 결정 47 A)', vals(('FREE','프리','Free','')))]

# 확정 표시 (2026-11-24 사용자 지시). 그룹 단위: (테이블, 컬럼 그룹), 테이블 전체: 테이블 이름 (컬럼, 코드 값, 인덱스·제약, 테이블 이름 행 모두 ☑)
UNCONFIRMED_COLS = {('PRD_STYLE', 'PENDING_REVISION_JSON'), ('PRD_STYLE', 'FIRST_DISPLAYED_AT'), ('PRD_PRICE_HIST', 'ENDED_AT'), ('PRD_PRICE_HIST', 'SALE_PRICE_AMT'), ('PRD_PRICE_HIST', 'WITHDRAWN_AT'), ('PRD_PRICE_HIST', 'SUPERSEDED_BY_PRICE_HIST_ID'), ('PRD_PRICE_CHANGE_REQUEST', 'PRICE_CHANGE_APPROVAL_STATUS_CD'),  # PC-293 A: 철회 경로와 상관없이 복귀 행 함께 철회. PC-292 A: 특가 손 철회 때 복귀 행. PC-287 A: 정가 행 철회 검사. PC-286 A: 끝나지 않은 판매가 행 감시. PC-194 A: 승인 때 표시 내용 이력에 새 버전 행
                    ('PRD_PRICE_CHANGE_REQUEST', 'MAX_REQUESTED_DISCOUNT_RT'), ('PRD_PRICE_CHANGE_REQUEST', 'OVER_LIMIT_STYLE_CNT'), ('PRD_PRICE_CHANGE_REQUEST', 'APPROVAL_REQUIRED_YN'),  # PC-189 A: 연장 행을 결재 집계에
                    ('PRD_PRICE_CHANGE_REQUEST', 'PRICE_CHANGE_APPROVAL_STATUS_CD'), ('PRD_PRICE_CHANGE_REQUEST', 'WITHDRAWN_AT'),  # PC-185 A 결재 기한, PC-183 A 철회 복사
                    ('PRD_STYLE', 'STYLE_COMPOSITION_TYPE_CD'), ('PRD_STYLE', 'PIECE_QTY'),  # 확정 그룹에 나중에 더한 컬럼 (PC-95 B)
                    ('PRD_STYLE', 'STYLE_NO'),  # 확정 뒤 발번 규칙이 바뀜 (PC-122 A)
                    ('PRD_PRICE_CHANGE_REQUEST', 'TARGET_STYLE_CNT'), ('PRD_PRICE_CHANGE_REQUEST', 'TARGET_PRICE_ROW_CNT'),  # 종료 변경 행도 셈 (PC-120 A)
                    ('PRD_PRICE_CHANGE_REQUEST', 'MAX_REQUESTED_DISCOUNT_RT'),  # CK 0~100 (PC-123 A)
                    ('PRD_STYLE', 'CURRENT_PRICE_HIST_ID'), ('PRD_PRICE_HIST', 'PRICE_HIST_ID'), ('PRD_PRICE_HIST', 'STYLE_ID'), ('PRD_PRICE_HIST', 'STYLE_COLOR_ID'),  # 복합 FK·UK2 (PC-266 A)
                    ('PRD_PRICE_CHANGE_REQUEST', 'APPROVAL_BASIS_JSON'), ('PRD_PRICE_HIST', 'APPLY_END_AT'),
                    ('PRD_PRICE_HIST', 'EXTENDED_SALE_PRICE_HIST_ID'), ('PRD_PRICE_HIST', 'REPLACED_RESTORE_PRICE_HIST_ID'),  # PC-281 A
                    ('PRD_PRICE_CHANGE_REQUEST', 'MAX_REQUESTED_DISCOUNT_RT'), ('PRD_PRICE_CHANGE_REQUEST', 'OVER_LIMIT_STYLE_CNT'), ('PRD_PRICE_CHANGE_REQUEST', 'APPROVAL_REQUIRED_YN'),
                    ('PRD_STYLE', 'LOWEST_SALE_PRICE_AMT'), ('PRD_STYLE', 'LOWEST_PRICE_DISCOUNT_RT')}  # 확정 그룹 가격: 비교 기준가 대비 할인율(PC-320 A)·즉시 할인가 반영(PC-321 A)  # 집계 대상 PC-281 A  # PC-275 A 새 컬럼, PC-277 A 복귀 행 철회 시점
# 데이터 변경 로그 대상 (시스템 SY-69 A, 2026-12-13): 옛 값이 `SYS_DATA_CHANGE_LOG`에 남는 컬럼의 설명 끝에 표시한다 (대상 목록의 원본은 sys/data.py DCT_LATE10)
_DCL = {'PRD_BRAND': ('USE_YN', 'RESPONSIBLE_ADMIN_USER_ID', 'QUALITY_ASSURANCE_STANDARD_CN', 'AFTER_SERVICE_MANAGER_NM', 'AFTER_SERVICE_PHONE_NO'),
        'PRD_SEASON': ('USE_YN', 'RESPONSIBLE_ADMIN_USER_ID', 'STYLE_NO_ISSUE_UNTIL_DT', 'FIRST_RELEASE_TARGET_DT', 'LAST_RELEASE_TARGET_DT', 'SEASON_OFF_START_DT', 'SEASON_OFF_END_DT', 'POST_SEASON_STOCK_REVIEW_DT',
                       'RELEASE_PLAN_CN', 'TARGET_NET_SALES_AMT', 'TARGET_SELL_THROUGH_RT', 'TARGET_GROSS_MARGIN_RT'),
        'PRD_CATEGORY': ('USE_YN', 'RESPONSIBLE_ADMIN_USER_ID'),
        'PRD_COLOR': ('USE_YN', 'RESPONSIBLE_ADMIN_USER_ID', 'COLOR_HEX_VAL', 'EXTERNAL_COLOR_STANDARD_CD', 'EXTERNAL_COLOR_REFERENCE_NO', 'REFERENCE_LAB_L_VAL', 'REFERENCE_LAB_A_VAL', 'REFERENCE_LAB_B_VAL',
                      'COLOR_MEASUREMENT_CONDITION_CD', 'REFERENCE_SWATCH_IMAGE_URL'),
        'PRD_PRICE_HIST': ('APPLY_END_AT',)}
for _t in T:
    if _t['t'] in _DCL:
        _n = 0
        for _g, _cs in _t['cols']:
            for _i, _c in enumerate(_cs):
                if _c[0] in _DCL[_t['t']]:
                    _cs[_i] = tuple(_c[:7]) + ((_c[7] + ' ' if _c[7] else '') + '데이터 변경 로그 대상 (SY-69 A).',) + tuple(_c[8:]); _n += 1
        assert _n == len(_DCL[_t['t']]), _t['t']
# 1차 확정(`prd/render.py` `P1_CONFIRMED`) 뒤 더하거나 뜻이 바뀐 1차 행: 1차 확정이 다시 체크하지 않게 확정 칸을 비운다 (주문·배송과 같은 장치, 2026-12-06 PC-320~PC-322)
P1_UNCONFIRMED_COLS = {('PRD_STYLE_CONTENT', 'STORY_JSON')} | {('PRD_STYLE_COLOR', c) for c in ('COMPARE_BASE_PRICE_AMT', 'COMPARE_BASE_FROM_AT', 'PROMOTION_SALE_PRICE_AMT', 'PROMOTION_POLICY_ID', 'PROMOTION_APPLY_END_AT', 'PROMOTION_CACHE_UPDATED_AT')} | {('PRD_STYLE', 'LOWEST_SALE_PRICE_AMT'), ('PRD_STYLE', 'LOWEST_PRICE_DISCOUNT_RT'), ('PRD_DISPLAY_CONTENT_HIST', 'APPROVAL_STATUS_HIST_ID')} \
    | {('PRD_STYLE_SALE_DETAIL', c) for c in ('REVIEW_CNT', 'REVIEW_AVERAGE_RATING_VAL', 'SIZE_FEEDBACK_SMALL_CNT', 'SIZE_FEEDBACK_TRUE_CNT', 'SIZE_FEEDBACK_LARGE_CNT', 'REVIEW_CACHE_UPDATED_AT')}  # PC-331 A·PC-332 A, PC-333 A
_PC362 = {('PRD_BRAND', 'RESPONSIBLE_ADMIN_USER_ID'), ('PRD_SEASON', 'RESPONSIBLE_ADMIN_USER_ID'), ('PRD_SEASON', 'SEASON_PLAN_CONFIRMED_BY_ADMIN_USER_ID'),
                ('PRD_CATEGORY', 'RESPONSIBLE_ADMIN_USER_ID'), ('PRD_CATEGORY', 'LAST_REVIEWED_BY_ADMIN_USER_ID'), ('PRD_COLOR', 'COLOR_APPROVED_BY_ADMIN_USER_ID'),
                ('PRD_COLOR', 'RESPONSIBLE_ADMIN_USER_ID'), ('PRD_STYLE', 'RESPONSIBLE_MD_ADMIN_USER_ID'), ('PRD_STYLE_MEDIA', 'FILE_REVIEWED_BY_ADMIN_USER_ID'),
                ('PRD_PRICE_CHANGE_REQUEST', 'REQUESTED_BY_ADMIN_USER_ID'), ('PRD_PRICE_CHANGE_REQUEST', 'APPROVED_BY_ADMIN_USER_ID'), ('PRD_PRICE_CHANGE_REQUEST', 'WITHDRAWN_BY_ADMIN_USER_ID'),
                ('PRD_PRICE_HIST', 'WITHDRAWN_BY_ADMIN_USER_ID'), ('PRD_PRICE_END_CHANGE', 'WITHDRAWN_BY_ADMIN_USER_ID'), ('PRD_SET_COMPONENT', 'VERIFIED_BY_ADMIN_USER_ID'),
                ('PRD_DISPLAY_CONTENT_HIST', 'CONTENT_AUTHOR_ADMIN_USER_ID'), ('PRD_DISPLAY_CONTENT_HIST', 'APPROVED_BY_ADMIN_USER_ID'),}  # PC-362 A (2026-12-19): 이름이 바뀐 1차 관리자 컬럼
P1_UNCONFIRMED_COLS |= _PC362; UNCONFIRMED_COLS |= _PC362
P1_UNCONFIRMED_X = ['PC-320 A', 'PC-321 A', 'PC-325 A', 'PC-344 A', 'PC-345 A', 'PC-347 A']
P1_UNCONFIRMED_TABLES = {'PRD_SALES_DAILY_STAT'}  # 1차 확정 뒤 1차로 당긴 테이블은 행 전체 확정 칸을 비움 (2026-12-10 PC-334 A)
CONFIRMED_GROUPS = {('PRD_STYLE', '식별·분류'), ('PRD_STYLE', '단계·상태'), ('PRD_STYLE', '가격')}
CONFIRMED_TABLES = {'PRD_PRICE_CHANGE_REQUEST', 'PRD_PRICE_HIST'}
UNCONFIRMED_VALS = {('PRD_PRICE_HIST', 'PRICE_CHANGE_REASON_CD', 'EXTRA_PRICE_CHANGE'),
                    ('PRD_PRICE_HIST', 'PRICE_WITHDRAWAL_REASON_CD', 'DISCOUNT_BASIS_CHANGED'), ('PRD_PRICE_CHANGE_REQUEST', 'PRICE_WITHDRAWAL_REASON_CD', 'DISCOUNT_BASIS_CHANGED'),
                    ('PRD_PRICE_HIST', 'PRICE_WITHDRAWAL_REASON_CD', 'DISCOUNT_BASIS_AUTO_WITHDRAWN'), ('PRD_PRICE_CHANGE_REQUEST', 'PRICE_WITHDRAWAL_REASON_CD', 'DISCOUNT_BASIS_AUTO_WITHDRAWN'),
                   ('PRD_PRICE_HIST', 'PRICE_WITHDRAWAL_REASON_CD', 'APPLY_PERIOD_EXPIRED'), ('PRD_PRICE_CHANGE_REQUEST', 'PRICE_WITHDRAWAL_REASON_CD', 'APPLY_PERIOD_EXPIRED')}  # PC-267 A  # 확정 테이블에 나중에 더한 코드 값: 그 값 행만 확정 칸을 비움 (PC-165 A)
UNCONFIRMED_X = ['PC-165 A', 'PC-266 A', 'PC-279 A', 'PC-281 A', 'PC-284 A', 'PC-290 A', 'PC-299 A']  # 확정 테이블에 나중에 더한 CHECK·인덱스 행 (행 문구에 든 표시)

# 관리 분류 기준 데이터 (Flyway 시드). PC-87 A(정의서에 기준 데이터로 둠), PC-88 A(코드 = 영문 단어 대문자 snake_case, 10자 이내),
# PC-89 A(대분류 7개), PC-90 A(의류 중·소분류), PC-91 A(신발·가방·패션잡화 중·소분류). 소분류는 형태로 나누고 소재는 원단 매핑이 맡는다.
# 구조: (대 코드, 한글, 영문, 고시 품목군, [(중 코드, 한글, 영문, 품번 약어, 사이즈 체계, [(소 코드, 한글, 영문), ...]), ...])
CATEGORY_TREE = [
 ('OUTER', '아우터', 'Outer', 'CLOTHING', [
  ('COAT', '코트', 'Coat', 'CT', 'TOP_SIZE', [('TRENCH', '트렌치', 'Trench Coat'), ('SINGLE', '싱글 코트', 'Single-Breasted Coat'), ('DOUBLE', '더블 코트', 'Double-Breasted Coat')]),
  ('JACKET', '재킷', 'Jacket', 'JK', 'TOP_SIZE', [('BLAZER', '블레이저', 'Blazer'), ('LEATHER', '레더 재킷', 'Leather Jacket'), ('DENIM_JK', '데님 재킷', 'Denim Jacket'), ('BLOUSON', '블루종', 'Blouson')]),
  ('JUMPER', '점퍼·패딩', 'Jumper & Padding', 'JP', 'TOP_SIZE', [('PADDING', '패딩', 'Padded Jacket'), ('PARKA', '파카·야상', 'Parka'), ('ANORAK', '아노락·바람막이', 'Anorak & Windbreaker')]),
  ('VEST', '베스트', 'Vest', 'VT', 'TOP_SIZE', [('VEST', '베스트', 'Vest')])]),
 ('TOP', '상의', 'Top', 'CLOTHING', [
  ('TSHIRT', '티셔츠', 'T-Shirt', 'TS', 'TOP_SIZE', [('SHORT_SLV', '반소매', 'Short-Sleeve T-Shirt'), ('LONG_SLV', '긴소매', 'Long-Sleeve T-Shirt'), ('SLEEVELESS', '민소매', 'Sleeveless Top')]),
  ('SHIRT', '셔츠·블라우스', 'Shirt & Blouse', 'SH', 'TOP_SIZE', [('SHIRT', '셔츠', 'Shirt'), ('BLOUSE', '블라우스', 'Blouse')]),
  ('KNIT', '니트', 'Knitwear', 'KN', 'TOP_SIZE', [('PULLOVER', '풀오버', 'Pullover'), ('CARDIGAN', '카디건', 'Cardigan'), ('KNIT_VEST', '니트 베스트', 'Knit Vest')]),
  ('SWEAT', '스웨트', 'Sweatwear', 'SW', 'TOP_SIZE', [('SWEATSHIRT', '맨투맨', 'Sweatshirt'), ('HOODIE', '후드', 'Hoodie')])]),
 ('BOTTOM', '하의', 'Bottom', 'CLOTHING', [
  ('PANTS', '팬츠', 'Pants', 'PT', 'BOTTOM_SIZE', [('SLACKS', '슬랙스', 'Slacks'), ('WIDE_PANTS', '와이드 팬츠', 'Wide Pants'), ('JOGGER', '조거', 'Jogger Pants'), ('SHORTS', '반바지', 'Shorts')]),
  ('DENIM', '데님', 'Denim Pants', 'DP', 'WAIST_SIZE', [('STRAIGHT', '스트레이트', 'Straight Denim'), ('WIDE_DENIM', '와이드 데님', 'Wide Denim'), ('SKINNY', '스키니', 'Skinny Denim')]),
  ('SKIRT', '스커트', 'Skirt', 'SK', 'BOTTOM_SIZE', [('MINI', '미니', 'Mini Skirt'), ('MIDI', '미디', 'Midi Skirt'), ('LONG', '롱', 'Long Skirt')])]),
 ('DRESS', '원피스·점프슈트', 'Dress & Jumpsuit', 'CLOTHING', [
  ('ONEPIECE', '원피스', 'Dress', 'OP', 'TOP_SIZE', [('MINI', '미니', 'Mini Dress'), ('MIDI', '미디', 'Midi Dress'), ('LONG', '롱', 'Long Dress')]),
  ('JUMPSUIT', '점프슈트', 'Jumpsuit', 'JS', 'TOP_SIZE', [('JUMPSUIT', '점프슈트', 'Jumpsuit')])]),
 ('SHOES', '신발', 'Shoes', 'SHOES', [
  ('SNEAKERS', '스니커즈', 'Sneakers', 'SN', 'SHOE_SIZE', [('LOW_TOP', '로우탑', 'Low-Top Sneakers'), ('HIGH_TOP', '하이탑', 'High-Top Sneakers'), ('RUNNING', '러닝화', 'Running Shoes')]),
  ('FORMAL', '구두·로퍼', 'Dress Shoes & Loafers', 'FS', 'SHOE_SIZE', [('LOAFER', '로퍼', 'Loafers'), ('DERBY', '더비·옥스퍼드', 'Derby & Oxford'), ('PUMPS', '펌프스', 'Pumps')]),
  ('BOOTS', '부츠', 'Boots', 'BT', 'SHOE_SIZE', [('ANKLE', '앵클 부츠', 'Ankle Boots'), ('LONG', '롱 부츠', 'Long Boots')]),
  ('SANDALS', '샌들·슬리퍼', 'Sandals & Slippers', 'SD', 'SHOE_SIZE', [('SANDAL', '샌들', 'Sandals'), ('SLIPPER', '슬리퍼', 'Slippers'), ('MULE', '뮬', 'Mules')])]),
 ('BAG', '가방', 'Bag', 'BAG', [
  ('SHOULDER', '숄더·크로스', 'Shoulder & Crossbody Bag', 'SB', 'FREE_SIZE', [('SHOULDER', '숄더백', 'Shoulder Bag'), ('CROSS', '크로스백', 'Crossbody Bag')]),
  ('TOTE', '토트', 'Tote Bag', 'TB', 'FREE_SIZE', [('TOTE', '토트백', 'Tote Bag')]),
  ('BACKPACK', '백팩', 'Backpack', 'BP', 'FREE_SIZE', [('BACKPACK', '백팩', 'Backpack')])]),
 ('ACC', '패션잡화', 'Accessories', 'FASHION_ACCESSORY', [
  ('HAT', '모자', 'Hat', 'HT', 'FREE_SIZE', [('BALL_CAP', '볼캡', 'Ball Cap'), ('BUCKET', '버킷햇', 'Bucket Hat'), ('BEANIE', '비니', 'Beanie')]),
  ('BELT', '벨트', 'Belt', 'BL', 'FREE_SIZE', [('BELT', '벨트', 'Belt')]),
  ('SCARF', '머플러·스카프', 'Muffler & Scarf', 'MF', 'FREE_SIZE', [('MUFFLER', '머플러', 'Muffler'), ('SCARF', '스카프', 'Scarf')]),
  ('GLOVES', '장갑', 'Gloves', 'GL', 'FREE_SIZE', [('GLOVES', '장갑', 'Gloves')])]),
]
# 행 목록 (트리 순서, 정렬 순서는 형제 안 순번). 테스트 데이터와 정의서가 함께 읽는다.
CATEGORY_SEED = []
for _li, (_l, _lk, _le, _nt, _ms) in enumerate(CATEGORY_TREE, 1):
    CATEGORY_SEED.append(dict(CATEGORY_LEVEL_VAL=1, LARGE_CATEGORY_CD=_l, CATEGORY_NM=_lk, CATEGORY_ENGLISH_NM=_le, SORT_SN=_li))
    for _mi, (_m, _mk, _me, _ab, _sz, _ss) in enumerate(_ms, 1):
        CATEGORY_SEED.append(dict(CATEGORY_LEVEL_VAL=2, LARGE_CATEGORY_CD=_l, MIDDLE_CATEGORY_CD=_m, CATEGORY_NM=_mk, CATEGORY_ENGLISH_NM=_me, STYLE_NO_ITEM_CD=_ab, SORT_SN=_mi))
        for _si, (_s, _sk, _se) in enumerate(_ss, 1):
            CATEGORY_SEED.append(dict(CATEGORY_LEVEL_VAL=3, LARGE_CATEGORY_CD=_l, MIDDLE_CATEGORY_CD=_m, SMALL_CATEGORY_CD=_s, CATEGORY_NM=_sk, CATEGORY_ENGLISH_NM=_se,
                                      ITEM_NOTICE_GROUP_CD=_nt, SIZE_SYSTEM_CD=_sz, SORT_SN=_si))
def category_id(l, m=None, s=None):  # 시드 순서대로 1부터 매긴 가상 ID (테스트 데이터용)
    return 1 + next(i for i, r in enumerate(CATEGORY_SEED) if (r['LARGE_CATEGORY_CD'], r.get('MIDDLE_CATEGORY_CD'), r.get('SMALL_CATEGORY_CD')) == (l, m, s))
# 시드의 운영 컬럼 (PC-221 A): 사용 상태 변경 일시는 첫 시드 적재 시각, 소분류 기본 박스 규격·실측 부위는 57개 모두, 기준 문구·필수 속성은 코트·니트 소분류 6개, 담당은 코트·니트 중분류, 검토 기록은 코트 중분류.
_TOP4 = ['TOTAL_LENGTH', 'SHOULDER_WIDTH', 'CHEST_WIDTH', 'SLEEVE_LENGTH']
_PANTS = ['TOTAL_LENGTH', 'WAIST_WIDTH', 'HIP_WIDTH', 'THIGH_WIDTH', 'RISE', 'HEM_WIDTH']
_PARTS = {'TOP_SIZE': _TOP4, 'BOTTOM_SIZE': _PANTS, 'WAIST_SIZE': _PANTS, 'SHOE_SIZE': ['FOOT_LENGTH', 'HEEL_HEIGHT'], 'FREE_SIZE': None}
_PARTS_SMALL = {('TOP', 'TSHIRT', 'SLEEVELESS'): _TOP4[:3], ('OUTER', 'VEST', 'VEST'): _TOP4[:3], ('TOP', 'KNIT', 'KNIT_VEST'): _TOP4[:3],
                ('BOTTOM', 'SKIRT', 'MINI'): ['TOTAL_LENGTH', 'WAIST_WIDTH', 'HIP_WIDTH', 'HEM_WIDTH'], ('BOTTOM', 'SKIRT', 'MIDI'): ['TOTAL_LENGTH', 'WAIST_WIDTH', 'HIP_WIDTH', 'HEM_WIDTH'],
                ('BOTTOM', 'SKIRT', 'LONG'): ['TOTAL_LENGTH', 'WAIST_WIDTH', 'HIP_WIDTH', 'HEM_WIDTH']}
_BOX_MID = {'COAT': 'LARGE', 'JACKET': 'MEDIUM', 'JUMPER': 'LARGE', 'VEST': 'MEDIUM', 'TSHIRT': 'SMALL', 'SHIRT': 'SMALL', 'KNIT': 'SMALL', 'SWEAT': 'MEDIUM',
            'PANTS': 'SMALL', 'DENIM': 'MEDIUM', 'SKIRT': 'SMALL', 'ONEPIECE': 'SMALL', 'JUMPSUIT': 'MEDIUM', 'SNEAKERS': 'MEDIUM', 'FORMAL': 'MEDIUM', 'BOOTS': 'MEDIUM',
            'SANDALS': 'SMALL', 'SHOULDER': 'MEDIUM', 'TOTE': 'LARGE', 'BACKPACK': 'LARGE', 'HAT': 'SMALL', 'BELT': 'SMALL', 'SCARF': 'SMALL', 'GLOVES': 'SMALL'}
_BOX_SMALL = {('OUTER', 'JUMPER', 'ANORAK'): 'MEDIUM', ('SHOES', 'BOOTS', 'LONG'): 'LARGE'}
_GUIDE = {  # (포함 기준, 제외·혼동 안내, 필수 상세 속성 키) — 문구와 속성 키는 예시 (PC-221 A)
 ('OUTER', 'COAT', 'TRENCH'): ('개버딘·면 혼방, 벨트·견장이 있는 봄가을 코트.', '벨트 없는 면 싱글 코트는 코트 > 싱글 코트, 방수 소재 후드 제품은 점퍼·패딩 > 아노락·바람막이.', ['BELT_YN', 'EPAULET_YN']),
 ('OUTER', 'COAT', 'SINGLE'): ('앞여밈이 한 줄 단추인 코트.', '단추가 두 줄이면 코트 > 더블 코트, 벨트·견장이 있으면 트렌치.', ['BUTTON_TYPE']),
 ('OUTER', 'COAT', 'DOUBLE'): ('앞여밈이 두 줄 단추인 코트.', '두 줄 단추라도 엉덩이 위 길이면 재킷 > 블레이저.', ['BUTTON_TYPE']),
 ('TOP', 'KNIT', 'PULLOVER'): ('앞여밈 없이 머리로 입는 니트.', '앞여밈이 있으면 니트 > 카디건, 소매가 없으면 니트 베스트.', ['NECKLINE']),
 ('TOP', 'KNIT', 'CARDIGAN'): ('단추·지퍼로 앞을 여미는 니트.', '두께가 코트 수준이고 안감이 있으면 아우터 > 코트.', ['CLOSURE_TYPE']),
 ('TOP', 'KNIT', 'KNIT_VEST'): ('소매가 없는 니트.', '니트가 아닌 원단의 조끼는 아우터 > 베스트.', ['NECKLINE']),
}
for _r in CATEGORY_SEED:
    _r['USE_STATUS_CHANGED_AT'] = '2026-07-01 09:00:00'
    _k = (_r['LARGE_CATEGORY_CD'], _r.get('MIDDLE_CATEGORY_CD'), _r.get('SMALL_CATEGORY_CD'))
    if _r['CATEGORY_LEVEL_VAL'] == 3:
        _r['DEFAULT_BOX_SIZE_CD'] = _BOX_SMALL.get(_k, _BOX_MID[_k[1]])
        _pp = _PARTS_SMALL.get(_k, _PARTS[_r['SIZE_SYSTEM_CD']])
        if _pp: _r['SIZE_MEASUREMENT_PART_JSON'] = _pp
        if _k in _GUIDE:
            _r['CLASSIFICATION_CRITERIA_CN'], _r['CLASSIFICATION_EXCLUSION_CN'], _r['REQUIRED_DETAIL_ATTRIBUTE_JSON'] = _GUIDE[_k]
# 담당 관리자·검토 기록은 시드(Flyway V11)에 넣지 않고 테스트 데이터 사례 행에만 둔다 (구현 결정 IM-31 A, PC-221 A 변경)
_ck = [(r['LARGE_CATEGORY_CD'], r.get('MIDDLE_CATEGORY_CD'), r.get('SMALL_CATEGORY_CD')) for r in CATEGORY_SEED]
assert len(set(_ck)) == len(_ck) and all(len(x or '') <= 10 for k in _ck for x in k)
_ab = [r['STYLE_NO_ITEM_CD'] for r in CATEGORY_SEED if r['CATEGORY_LEVEL_VAL'] == 2]
assert len(set(_ab)) == len(_ab)  # 품번 약어는 브랜드·시즌 안에서 겹치면 안 된다

# 차수 (1차 범위, 2026-11-28 사용자 결정. 정의서 차수 칸은 확정 칸 옆, 회원·재고와 같은 형식). 차수 표시는 확정이 아니다.
# 1차 테이블 13개 (세트 구성 PC-108 A). 나머지(원단, 스타일 원단, 기능성 표시, 연관 스타일, 검색 색인 아웃박스, 일 판매 집계, 재입고 알림 신청)는 2차.
PHASE = {t: '1차' for t in ('PRD_BRAND', 'PRD_SEASON', 'PRD_CATEGORY', 'PRD_COLOR', 'PRD_STYLE', 'PRD_STYLE_CONTENT', 'PRD_STYLE_SALE_DETAIL', 'PRD_STYLE_COLOR', 'PRD_SKU',
                           'PRD_STYLE_MEDIA', 'PRD_PRICE_CHANGE_REQUEST', 'PRD_PRICE_HIST', 'PRD_PRICE_END_CHANGE', 'PRD_DISPLAY_CONTENT_HIST', 'PRD_SET_COMPONENT', 'PRD_SALES_DAILY_STAT')}  # 판매 일 집계는 2026-12-10 PC-334 A로 1차
# 1차 테이블 안에서 차수가 다른 컬럼 ((테이블, 컬럼): 차수). 1차-4 A 기준 (2026-12-05 PC-310~PC-317, 모두 A).
# L2 = 1차에 만들고(NOT NULL·기본값·CHECK도 1차, 1차 확정 체크 유지) 1차 흐름은 채우거나 읽지 않는 컬럼 (회원 C-121 A, 재고와 같은 방식).
# 정의서 차수 칸에는 "1차"만 보이고, 테이블 머리 차수 줄과 설명 끝 "(2차부터 사용, PC-n A)"로 구분한다 (PC-318 A).
L2 = '1차 생성 (2차 사용)'
_P2 = {  # 결정 번호: [(테이블, [컬럼])]
    'PC-310 A': [('PRD_STYLE_SALE_DETAIL', ['RECENT_7_DAY_SALES_QTY', 'RECENT_30_DAY_SALES_QTY', 'REVIEW_CNT', 'REVIEW_AVERAGE_RATING_VAL', 'SIZE_FEEDBACK_SMALL_CNT',
                                            'SIZE_FEEDBACK_TRUE_CNT', 'SIZE_FEEDBACK_LARGE_CNT', 'VIEW_CNT', 'CACHE_UPDATED_AT']),
                 ('PRD_STYLE_COLOR', ['RECENT_7_DAY_SALES_QTY', 'RECENT_30_DAY_SALES_QTY', 'WISHLIST_CNT']),
                 ('PRD_SKU', ['RECENT_7_DAY_SALES_QTY', 'RECENT_30_DAY_SALES_QTY', 'RESTOCK_REQUEST_CNT', 'WISHLIST_PREFERRED_CNT'])],  # 판매 일 집계·리뷰·위시리스트·재입고 알림 2차, 외부 분석
    'PC-332 A': [('PRD_STYLE_SALE_DETAIL', ['REVIEW_CACHE_UPDATED_AT'])],  # 리뷰 2차, 리뷰 배치가 씀
    'PC-337 A': [('PRD_SALES_DAILY_STAT', ['RETURNED_QTY', 'RETURN_AMT'])],  # 반품은 2차 클레임
    'PC-311 A': [('PRD_STYLE_SALE_DETAIL', ['COUPON_EXCLUDED_YN', 'POINT_USE_EXCLUDED_YN', 'POINT_EARN_EXCLUDED_YN', 'EMPLOYEE_DISCOUNT_EXCLUDED_YN'])],  # 쿠폰·적립금·임직원 할인 2차
    'PC-313 A': [('PRD_COLOR', ['EXTERNAL_COLOR_STANDARD_CD', 'EXTERNAL_COLOR_REFERENCE_NO', 'REFERENCE_LAB_L_VAL', 'REFERENCE_LAB_A_VAL', 'REFERENCE_LAB_B_VAL',
                                'COLOR_MEASUREMENT_CONDITION_CD', 'REFERENCE_SWATCH_IMAGE_URL', 'REFERENCE_SWATCH_STORAGE_LOCATION_CN',
                                'REFERENCE_SWATCH_VERIFIED_AT', 'REFERENCE_SWATCH_REVIEW_DUE_DT'])],  # 생산·소싱 2차
    'PC-314 A': [('PRD_SEASON', ['TARGET_NET_SALES_AMT', 'TARGET_SELL_THROUGH_RT', 'TARGET_GROSS_MARGIN_RT'])],  # 실적 원천 2차
    'PC-315 A': [('PRD_BRAND', ['AFTER_SERVICE_EMAIL_VAL', 'AFTER_SERVICE_HOURS_CN', 'AFTER_SERVICE_REQUEST_URL', 'AFTER_SERVICE_ACCEPTANCE_GUIDE_CN',
                                'QUALITY_ASSURANCE_POLICY_URL'])],  # 고객센터 2차
    'PC-316 A': [('PRD_STYLE_MEDIA', ['USAGE_ALLOWED_FROM_AT', 'USAGE_ALLOWED_UNTIL_AT', 'USAGE_RIGHTS_NOTE_CN'])],  # 외부 게시 건 2차
    'PC-317 A': [('PRD_SKU', ['ADVERTISING_FEED_ITEM_NO'])],  # 광고·가격비교 피드 2차
    'PC-322 A': [('PRD_STYLE_COLOR', ['PROMOTION_SALE_PRICE_AMT', 'PROMOTION_POLICY_ID', 'PROMOTION_APPLY_END_AT', 'PROMOTION_CACHE_UPDATED_AT'])],  # 프로모션 즉시 할인 2차 (PC-321 A)
}
PHASE_COL, PHASE_COL_BASIS = {}, {}
for _d, _tl in _P2.items():
    for _t, _cs in _tl:
        for _c in _cs:
            assert any(_t == x['t'] and _c in [c[0] for _, cs in x['cols'] for c in cs] for x in T), (_t, _c)
            PHASE_COL[(_t, _c)] = L2; PHASE_COL_BASIS[(_t, _c)] = _d
assert len(PHASE_COL) == 49  # 16 + 4 + 10 + 3 + 5 + 3 + 1 + 4 + 1 (PC-332 A) + 2 (PC-337 A)
# 코드 값 차수: 컬럼과 차수가 다른 값만 ((테이블, 컬럼, 값): 차수). 값·CHECK는 컬럼 차수에 만들고 그 값을 쓰기 시작하는 차수를 적는다. 확정 칸은 비운다 (회원 C-147 A, 재고 IC-280 B)
PHASE_VAL = {('PRD_STYLE_SALE_DETAIL', 'PURCHASE_TARGET_CD', 'EMPLOYEE'): '2차'}  # PC-312 A: 임직원 판별(회원 C-121 A)이 2차, 1차 화면에서 고를 수 없음

CONFIRM = [
 ('테이블 이름', '23개 모두 후보 (PC-101 A의 `PRD_STYLE_CONTENT`, PC-105 A의 `PRD_SET_COMPONENT`, PC-294 A의 `PRD_STYLE_SALE_DETAIL` 포함). 회원 도메인처럼 이름 결정 질문을 거쳐 확정한다.', '전체'),
 ('컬럼 검토 질문 [닫힘]', '2026-12-13 닫음 (확인 목록 정리, 회원 C-292 경위): 착용 계절감·모델 신체 수치·품번 약어·보관 기간 등은 컬럼 검토 PC 질문(PC-1~PC-348)으로 정했다.', 'PC 질문'),
 ('`SYS_STATUS_HIST` 사유 컬럼 [닫힘]', '2026-12-13 닫음 (확인 목록 정리, 회원 C-292 경위): 시스템 상태 이력에 사유 코드·상세 칸(`STATUS_CHANGE_REASON_CD`, `CHANGE_REASON_DESC`)이 있다 (시스템 SY-3 A, 판매 중지 사유 PC-346 A).', '`SYS_STATUS_HIST`'),
 ('비판매 품목', '[닫힘] 2026-12-12 PC-339 A: 사은품·포장재·부자재 품목 마스터는 창고(공급·정산 `SCM`)의 `SCM_FREEBIE_ITEM`·`SCM_SUPPLY_ITEM`(2차, WC-101~WC-128)이다. 재고는 SKU와 비판매 품목을 따로 세는 현재고 테이블로 나눠(재고 IC-40 B·IC-42 B) 각 품목 마스터를 FK로 가리킨다(재고 IC-525 A) (M-12 C, PC-328 A).', '창고 도메인 (SCM)'),
 ('제조연월 원천 [닫힘]', '2026-12-13 닫음 (확인 목록 정리, 회원 C-292 경위): 창고 로트 제조연월에서 계산한다 (PC-342 A, 창고 WC-187 A).', '창고 도메인 (SCM)'),
 ('실증자료 보관 기간', '기능성 표시를 내린 뒤 실증자료 행을 얼마나 보관할지 (L18 C).', '`PRD_STYLE_FUNCTIONAL_CLAIM`'),
 ('판매 중지 사유 [닫힘]', '[닫힘] 2026-12-13 PC-346 A: 상품 공통코드 그룹 `SALE_SUSPEND_REASON` 6개(품질 문제, 표시 정보 오류, 가격 오류, 재고 문제, 법적 문제·리콜, 기타)를 스타일·컬러·SKU가 함께 쓰고 `SYS_STATUS_HIST`의 사유 칸에 넣는다 (PC-29 B).', '`SYS_STATUS_HIST`'),
 ('예약 판매 한도 [닫힘]', '2026-12-13 닫음 (확인 목록 정리, 회원 C-292 경위): 재고 입고 예정의 예약 판매 허용 수량과 한도 식으로 정했다 (재고 IC-443 A).', 'INV·SCM 도메인'),
 ('예약 판매 출고 지연 [닫힘]', '2026-12-13 닫음 (확인 목록 정리, 회원 C-292 경위): 주문 약정 공급 예정일과 공급 기한 조로 정했다 (주문 OC-332 A, 공급 기한 조).', '주문 도메인'),
 ('발매 알림 신청 [닫힘]', '2026-12-13 닫음 (확인 목록 정리, 회원 C-292 경위): 회원 `MBR_LAUNCH_NOTIFICATION_REQUEST`(2차)로 정했다 (회원 C-249 A).', '회원 도메인'),
 ('수정 검수 반려 기록 [닫힘]', '2026-12-13 닫음 (확인 목록 정리, 회원 C-292 경위): 반려·철회는 상태 이력 사유 코드로 구분한다(구현 IM-192 A·IM-193 A의 사유 `REVISION_REJECTED`·`REVISION_WITHDRAWN`, 시스템 `STATUS_CHANGE_REASON_CD`).', '`SYS_STATUS_HIST`'),
 ('가격 행 동시 반영 [닫힘]', '2026-12-13 닫음 (확인 목록 정리, 회원 C-292 경위): 가격 반영 배치가 스타일 1개 = 트랜잭션 1개로 같은 시각 행을 함께 반영하고 캐시를 한 번 갱신한다 (구현 IM-141 A).', '배치 도메인 (`BAT`), `PRD_PRICE_HIST`'),
 ('JSON 코드 검사 [닫힘]', '2026-12-13 닫음 (확인 목록 1차 잔여 정리, 상품 PC-350 경위): 애플리케이션 검사만, 매일 검증은 두지 않음(PC-350 A, 공통코드 값은 지우지 않고 상품 정보는 관리자 API로만 바뀜). 원래 내용: 혼용률, 세탁 기호, 실측 JSON 안의 코드 값은 애플리케이션이 검사한다 (M-1·M-2·M-4).', '`COMPOSITION_JSON`, `CARE_SYMBOL_JSON`, `SIZE_MEASUREMENT_JSON`, `PRD_CATEGORY.SIZE_MEASUREMENT_PART_JSON`'),
 ('회원 도메인 반영 [닫힘]', '2026-12-13 닫음 (확인 목록 정리, 회원 C-292 경위): 재입고 알림 신청은 회원 정의서가 기준이다(2026-11-24 반영).', '`MBR_RESTOCK_NOTIFICATION_REQUEST`'),
]

# 회원 도메인 그룹 값 (재사용). 코드 ID는 회원 code_ids.json에서 읽는다.
REUSE_VALS = {
 'STYLE_MOOD': vals(('MINIMAL','미니멀','Minimal',''),('CASUAL','캐주얼','Casual',''),('STREET','스트릿','Street',''),('OFFICE','오피스','Office',''),('CLASSIC','클래식','Classic',''),('SPORTY','스포티','Sporty','')),  # 회원 그룹, PC-99 A로 6개 확정
 'SALES_CHANNEL': vals(('PC','PC','PC',''),('MOBILE_WEB','모바일 웹','Mobile Web',''),('APP','앱','App','')),  # 회원·공통 그룹 (선행 10, 소유 SYS), PC-176 A
 'FIT': vals(('TOP_SLIM','상의 슬림','Top Slim','ATTR1 부위 TOP'),('TOP_REGULAR','상의 레귤러','Top Regular',''),('TOP_OVERSIZED','상의 오버','Top Oversized',''),
             ('BOTTOM_SLIM','하의 슬림','Bottom Slim','ATTR1 부위 BOTTOM'),('BOTTOM_REGULAR','하의 레귤러','Bottom Regular',''),('BOTTOM_WIDE','하의 와이드','Bottom Wide','')),
}
for _c, _g in REUSE.items():
    CODES[_c] = REUSE_VALS[_g]
CODES['DEFAULT_BOX_SIZE_CD'] = CODES['BOX_SIZE_CD']  # 소분류 기본 박스 규격은 스타일 박스 규격 값 목록을 함께 쓴다 (같은 그룹 BOX_SIZE, PC-220 A)
GROUP_NAME['DEFAULT_BOX_SIZE_CD'] = 'BOX_SIZE'
CODES['PARENT_BRAND_KIND_CD'] = CODES['BRAND_KIND_CD']  # 상위 브랜드 행 구분(생성 컬럼)은 행 구분 값 목록을 함께 쓴다 (같은 그룹 BRAND_KIND, PC-222 A)
GROUP_NAME['PARENT_BRAND_KIND_CD'] = 'BRAND_KIND'
# 그룹별 추가 속성 (ATTR 의미, {코드: [값...]}) — 모두 제안
ATTRS = {
 'SIZE_SYSTEM_CD': (['값 공통코드 그룹'], {c: [c] for c in ['TOP_SIZE','BOTTOM_SIZE','WAIST_SIZE','SHOE_SIZE','FREE_SIZE']}),
 'RELATION_TYPE_CD': (['양방향 노출 여부'], {'COORDINATION': ['N'], 'SETUP_PAIR': ['Y'], 'SUBSTITUTE': ['N'], 'SUCCESSOR': ['N']}),
 'MEASUREMENT_PART_CD': (['쓰는 사이즈 체계'], {'TOTAL_LENGTH': ['TOP_SIZE,BOTTOM_SIZE,WAIST_SIZE'], 'SHOULDER_WIDTH': ['TOP_SIZE'], 'CHEST_WIDTH': ['TOP_SIZE'], 'SLEEVE_LENGTH': ['TOP_SIZE'],
     'WAIST_WIDTH': ['BOTTOM_SIZE,WAIST_SIZE'], 'HIP_WIDTH': ['BOTTOM_SIZE,WAIST_SIZE'], 'THIGH_WIDTH': ['BOTTOM_SIZE,WAIST_SIZE'], 'RISE': ['BOTTOM_SIZE,WAIST_SIZE'], 'HEM_WIDTH': ['BOTTOM_SIZE,WAIST_SIZE'],
     'FOOT_LENGTH': ['SHOE_SIZE'], 'HEEL_HEIGHT': ['SHOE_SIZE']}),
}

# JSON 안에 들어가는 코드 값 (CHECK 없음, 애플리케이션 검사). JSON 컬럼 → 코드 키
JSON_CODES = {'COMPOSITION_JSON': 'FIBER_CD', 'CARE_SYMBOL_JSON': 'CARE_SYMBOL_CD', 'SIZE_MEASUREMENT_JSON': 'MEASUREMENT_PART_CD', 'SIZE_MEASUREMENT_PART_JSON': 'MEASUREMENT_PART_CD'}  # 소분류 실측 부위 목록 PC-219 A
# 파일로 적재하는 공통코드 그룹 (값을 문서에 나열하지 않음). 컬럼 → (그룹 코드, 한글, 영문, 예상 값 수, 소유 도메인)
# 컬럼 없는 정책값 그룹 (그룹 코드, 한글, 영문, 쓰는 곳, ATTR 의미, 값)
# 칸 5개는 공통 정책 그룹과 같다 (공통 CM-17 A). 값은 백엔드가 쓰던 제안값(공통 CM-40 A)을 2026-12-13 PC-349 A로 확정
POLICY_GROUPS = [('PRODUCT_POLICY', '상품 정책 기준값', 'Product Policy Threshold', '애플리케이션 판단 로직 (컬럼 없음)', ['정책값', '단위 (`POLICY_UNIT`)', '값 형식 (`ATTR_VALUE_TYPE`)', '허용 최소', '허용 최대'],
  [('MAX_DISCOUNT_RATE_DEFAULT', '기본 최대 할인율', 'Default Maximum Discount Rate', '`PRD_STYLE.MAX_DISCOUNT_RT`가 NULL일 때. 넘는 변경은 결재 대상 (PC-35 A, PC-48 재확인 A). 값은 구현 IM-150 A 설정값 (공통 CM-40 A, PC-349 A로 확정)', ['40', 'PERCENT', 'INTEGER', '0', '99']),
   ('NOTICE_REGULATION_REVISION_DT', '적용 상품정보제공고시 개정 시행일', 'Applied Item Notice Regulation Revision Date', '고시 표시 내용 버전을 만들 때 `PRD_DISPLAY_CONTENT_HIST.NOTICE_REGULATION_REVISION_DT`에 복사. 고시가 바뀌면 관리자가 고친다 (PC-202 A). 값은 구현 IM-174 A 설정값 (공통 CM-40 A, PC-349 A로 확정)', ['2023-12-29', '', 'DATE', '', ''])]),
  # 컬럼 없는 그룹: 판매 중지 사유 (PC-346 A). 범용 상태 이력 `SYS_STATUS_HIST`의 사유 칸에 들어가 업무 컬럼이 없다
  ('SALE_SUSPEND_REASON', '판매 중지 사유', 'Sale Suspend Reason', '`SYS_STATUS_HIST`의 사유 칸 (대상 `PRD_STYLE`·`PRD_STYLE_COLOR`·`PRD_SKU`, 컬럼 없음, PC-346 A)', [],
   [('QUALITY_ISSUE', '품질 문제', 'Quality Issue', '예: 세탁 뒤 줄어듦', []), ('CONTENT_ERROR', '표시 정보 오류', 'Content Error', '예: 혼용률을 잘못 적음', []), ('PRICE_ERROR', '가격 오류', 'Price Error', '예: 129,000원을 12,900원으로 올림', []),
    ('STOCK_ISSUE', '재고 문제', 'Stock Issue', '예: 실사 중 수량이 크게 어긋남', []), ('LEGAL_ISSUE', '법적 문제·리콜', 'Legal Issue or Recall', '예: 안전 기준 미달로 회수. 다시 팔기 전에 확인할 것이 달라 따로 둔다', []), ('OTHER', '기타', 'Other', '상세 사유 필수 (애플리케이션)', [])])]
FILE_CODES = {'MANUFACTURING_COUNTRY_JSON': ('COUNTRY', '국가 (ISO 3166-1 alpha-2)', 'Country (ISO 3166-1 alpha-2)', 250, 'CMM')}

# 2026-12-13 차수-8 A: "1차 생성 (n차 사용)"의 n은 그 기능의 차수. 리뷰·위시리스트·재입고 알림·고객센터 A/S·외부 게시·광고 피드는 3차(차수-2 A, 차수-5 B, 차수-10 A),
# 컬러 생산 기준·시즌 목표(이익률은 정산)는 4차(차수-2 A), 나머지(판매 집계, 쿠폰·적립금, 반품, 즉시 할인)는 2차 그대로
_COL3 = {('PRD_STYLE_SALE_DETAIL', c) for c in ('REVIEW_CNT', 'REVIEW_AVERAGE_RATING_VAL', 'SIZE_FEEDBACK_SMALL_CNT', 'SIZE_FEEDBACK_TRUE_CNT', 'SIZE_FEEDBACK_LARGE_CNT', 'REVIEW_CACHE_UPDATED_AT')}
_COL3 |= {('PRD_STYLE_COLOR', 'WISHLIST_CNT'), ('PRD_SKU', 'RESTOCK_REQUEST_CNT'), ('PRD_SKU', 'WISHLIST_PREFERRED_CNT'), ('PRD_SKU', 'ADVERTISING_FEED_ITEM_NO')}
_COL3 |= {(t, c) for (t, c), d in PHASE_COL_BASIS.items() if d in ('PC-315 A', 'PC-316 A')}
_COL4 = {(t, c) for (t, c), d in PHASE_COL_BASIS.items() if d in ('PC-313 A', 'PC-314 A')}
for _k in _COL3: PHASE_COL[_k] = '1차 생성 (3차 사용)'
for _k in _COL4: PHASE_COL[_k] = '1차 생성 (4차 사용)'
assert len(_COL3) == 18 and len(_COL4) == 13, (len(_COL3), len(_COL4))

