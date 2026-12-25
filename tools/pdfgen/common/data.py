# 공통코드(CMM) 도메인 테이블·컬럼 정의 (제안, 확정 전). 1차 테이블 3개: 공통코드 그룹, 공통코드 값, 공통코드 그룹 사용 컬럼.
# 근거: 공통코드 컬럼 검토 CM-1~CM-40 (2026-12-05, CM-34~CM-37은 2026-12-07, CM-40은 2026-12-13), 규칙 4, 코드 저장 방식 A (2026-11-22), 선행 1·4·8. 테이블 이름은 후보다.
# 회원 공통코드 생성기(cmm/cmm.py) 앞쪽에 있던 두 테이블 초안(Oracle 시절)을 이 파일로 옮겨 결정대로 고쳤다 (반영 방법 R-A A).
# 컬럼: (물리명, 한글 논리명, 영문 논리명, 타입, NULL(N=NOT NULL, Y=허용), 기본값, 제약, 설명)
# 테이블의 cols는 [(컬럼 그룹 이름, [컬럼...]), ...] 순서 그대로가 규칙 8 순서다 (8-C A: 그룹도 중요도 순).
ID = 'BIGINT'
YN = 'CHAR(1)'
TS = 'DATETIME(6)'

def yn(p, ko, en, d, desc):
    return (p, ko, en, YN, 'N', f"'{d}'", 'CK (Y/N)', desc)

T = []
def table(**kw):
    kw.setdefault('idx', []); kw.setdefault('check', []); kw.setdefault('pii', False); kw.setdefault('ldel', False)
    T.append(kw)

ROWVER = lambda desc: ('ROW_VER', '행 버전', 'Row Version', 'INT', 'N', '0', 'CK (>= 0)', desc)

def _attr_def(i):
    return [
        (f'ATTR{i}_NM', f'추가 속성 {i} 의미', f'Additional Attribute {i} Meaning', 'VARCHAR(50)', 'Y', '', '',
         f'이 그룹에서 `SYS_CODE.ATTR{i}_VAL`이 뜻하는 것. NULL이면 쓰지 않는 칸 (CM-7 A).' + (' 예: 연령대 그룹의 최소 나이.' if i == 1 else '')),
        (f'ATTR{i}_TYPE_CD', f'추가 속성 {i} 값 형식 코드', f'Additional Attribute {i} Value Type Code', 'VARCHAR(20)', 'Y', '', 'CK (값 목록)',
         f'`ATTR{i}_VAL`의 형식. 시드 생성기, 관리자 화면 저장, 매일 검증이 이 형식으로 값을 검사한다 (CM-8 A). 정책 그룹은 `ATTR1` 문자, `ATTR2`·`ATTR3` 코드다 (CM-17 A).'),
        (f'ATTR{i}_REF_GROUP_CD', f'추가 속성 {i} 참조 공통코드 그룹 코드', f'Additional Attribute {i} Referenced Code Group Code', 'VARCHAR(50)', 'Y', '', '',
         f'형식이 코드(`CODE`)이면 값이 속해야 하는 그룹의 코드. 코드 형식이면 필수, 그 밖에는 NULL (CK, CM-8 A). FK 없이 매일 검증이 그룹이 있는지 본다. 예: 시군구 그룹 `ATTR1` → `SIDO` (CM-6 A).'),
    ]

# =========================================================== 1. 공통코드 그룹
table(t='SYS_CODE_GROUP', ko='공통코드 그룹', en='Common Code Group',
 desc='코드의 종류(그룹)마다 1행. 그룹 이름, 소유 도메인, 사용 여부와 그룹별 추가 속성(`ATTR1`~`ATTR5`)의 뜻·형식을 정의한다 (CM-1 A, CM-7 A, CM-8 A). '
      '도메인 정책값도 도메인마다 정책 그룹 하나(`MEMBER_POLICY`, `ORDER_POLICY` …)로 이 표에 있다 (CM-15 A). 6개 도메인과 WMS가 매긴 그룹 번호(1001~)를 시드가 그대로 넣는다 (CM-9 A). 예: `MEMBER_STATUS` 회원 계정 상태, `AGE_GROUP` 5년 단위 연령대(`ATTR1` 최소 나이, `ATTR2` 최대 나이).',
 basis='CM-1 A, CM-2 B, CM-3 B, CM-4 A, CM-7 A, CM-8 A, CM-9 A, CM-10 A, CM-15 A, CM-22 A, CM-23 A, CM-24 B, CM-25 A, 규칙 4',
 pk='대리 PK `AUTO_INCREMENT`. 시드는 생성기가 매긴 번호를 직접 넣는다 (CM-9 A). `AUTO_INCREMENT` 시작값은 9001이고(CM-32 A), 관리자 화면에서 더한 그룹만 9001부터 받는다. 설계 블록은 9000 아래 (CM-10 A)',
 delete='지우지 않는다(논리 삭제·물리 삭제 없음). 더 쓰지 않는 그룹은 `USE_YN = N`만. 행이 남아 UK가 그룹 코드 재사용을 막으므로 `SYS_RETIRED_KEY`로 옮기지 않는다 (CM-22 A, 선행 4의 예외)',
 part='없음 (약 330행)', keep='-',
 cols=[
 ('식별', [
  ('CODE_GROUP_ID','공통코드 그룹 ID','Common Code Group Unique Identifier',ID,'N','','PK','도메인 생성기가 매긴 블록 번호 (CM-9 A). 예: 1021 `MEMBER_STATUS`.'),
  ('CODE_GROUP_CD','공통코드 그룹 코드','Common Code Group Code','VARCHAR(50)','N','','UK',
   '그룹을 구분하는 영문 코드. 예: `MEMBER_STATUS`. 바꾸거나 재사용하지 않는다 (선행 4, CM-22 A). 값 테이블이 (`CODE_GROUP_ID`, `CODE_GROUP_CD`)를 복합 FK로 가리킨다 (CM-2 B).'),
  ('CODE_GROUP_NM','그룹명','Common Code Group Korean Name','VARCHAR(50)','N','','','예: 회원 계정 상태 (CM-4 A).'),
  ('CODE_GROUP_ENGLISH_NM','그룹 영문명','Common Code Group English Name','VARCHAR(100)','N','','','예: Member Account Status (CM-4 A).'),
 ]),
 ('소유·사용', [
  ('OWNER_DOMAIN_CD','소유 도메인 코드','Owner Domain Prefix Code','VARCHAR(10)','N','','CK (값 목록)',
   '값을 더하거나 뜻을 바꿀 때 묻는 결정 번호 계열. 한 도메인만 쓰면 그 도메인, 두 도메인 이상이 쓰면 `SYS`(DG-7 C, 전에는 `CMM`)이고 그 그룹은 CM 결정 번호로 묻고 쓰는 도메인을 모두 함께 고친다. 소유가 바뀌어도 번호는 그대로다 (CM-3 B). 도메인 정책 그룹은 그 도메인 (CM-15 A).'),
  yn('USE_YN','사용 여부','Common Code Group In-Use Flag','Y',
     'N이면 이 그룹의 값은 모두 새로 고를 수 없다(새 선택 = 그룹 Y이고 값 Y). 값 행의 `USE_YN`은 그대로 두어, 그룹을 다시 켜면 원래 상태로 돌아간다. 이미 저장된 업무 행의 이름 표시는 계속된다 (CM-23 A). 삭제와 별개 (선행 4).'),
 ]),
 ('추가 속성 정의', _attr_def(1) + _attr_def(2) + _attr_def(3) + _attr_def(4) + _attr_def(5)),
 ('설명', [
  ('CODE_GROUP_DESC','그룹 설명','Common Code Group Description','VARCHAR(1000)','Y','','',
   '그룹의 용도. 쓰는 업무 컬럼 목록은 적지 않고 `SYS_CODE_GROUP_COLUMN` 행으로 둔다 (CM-13 A, CM-4 A).'),
 ]),
 ('관리', [
  ROWVER('관리자 화면 저장은 `WHERE ROW_VER = 읽은 값`으로 고치고 1 올린다. 0건이면 다른 관리자가 먼저 고친 것이라 다시 읽는다. Flyway 변경도 1 올린다 (CM-25 A).'),
 ]),
 ],
 idx=['UK `UK_SYS_CODE_GROUP_CODE_GROUP_CD` (`CODE_GROUP_CD`) (재사용 금지, 선행 4)',
      'UK `UK_SYS_CODE_GROUP_CODE_GROUP_ID_CODE_GROUP_CD` (`CODE_GROUP_ID`, `CODE_GROUP_CD`) (값 테이블 복합 FK의 대상, CM-2 B)'],
 check=['`ATTRn_TYPE_CD = \'CODE\'`이면 `ATTRn_REF_GROUP_CD IS NOT NULL`, 그 밖에는 `ATTRn_REF_GROUP_CD IS NULL` (n = 1~5, 5개 CHECK, CM-8 A). 형식이 NULL이면 참조 그룹도 NULL이어야 한다'])

# =========================================================== 2. 공통코드 값
table(t='SYS_CODE', ko='공통코드 값', en='Common Code Value',
 desc='그룹별 코드 값마다 1행. 업무 테이블의 `_CD` 컬럼은 이 표의 `CODE_CD` 문자열을 그대로 저장하고 FK는 걸지 않는다 (코드 저장 방식 A, 2026-11-22). '
      'CHECK가 걸린 업무 컬럼은 값 목록이 CHECK에도 있다(규칙 4). CHECK가 없는 코드 컬럼은 저장 때 앱이 확인하고 매일 검증 배치가 찾는다 (CM-12 A). 정책값도 이 표의 정책 그룹 행이다 (CM-15 A, CM-17 A). '
      '예: `MEMBER_STATUS`의 `ACTIVE` 정상, `MEMBER_POLICY`의 `WITHDRAWAL_GRACE_PERIOD`(`ATTR1_VAL` 7, `ATTR2_VAL` 일).',
 basis='CM-1 A, CM-2 B, CM-4 A, CM-5 B, CM-6 A, CM-7 A, CM-9 A, CM-10 A, CM-12 A, CM-15 A~CM-17 A, CM-19 A, CM-21 A~CM-25 A, 규칙 4, 코드 저장 방식 A',
 pk='대리 PK `AUTO_INCREMENT`. 시드는 생성기가 매긴 번호를 직접 넣는다 (CM-9 A). `AUTO_INCREMENT` 시작값은 900001이고, 관리자 화면에서 더한 값만 900001부터 받는다. 설계 블록은 900000 아래 (CM-10 A)',
 delete='지우지 않는다(논리 삭제·물리 삭제 없음). 더 쓰지 않는 값은 `USE_YN = N`만. 업무 행이 코드 문자열을 10년 넘게 들고 있어 이름이 늘 보여야 한다. UK가 값 재사용을 막으므로 `SYS_RETIRED_KEY`로 옮기지 않는다 (CM-22 A, 선행 4의 예외)',
 part='없음 (약 2,000행)', keep='-',
 cols=[
 ('식별', [
  ('CODE_ID','공통코드 값 ID','Common Code Value Unique Identifier',ID,'N','','PK',
   '도메인 생성기가 매긴 블록 번호 (CM-9 A). 업무 테이블은 이 값을 저장하지 않는다. 정의서 코드 값 행의 메모 칸 숫자가 이 값이다. 예: 100321 `MEMBER_STATUS`.`ACTIVE`.'),
  ('CODE_GROUP_ID','공통코드 그룹 ID','Owning Common Code Group Identifier',ID,'N','','FK → `SYS_CODE_GROUP` (복합 FK)',
   '(`CODE_GROUP_ID`, `CODE_GROUP_CD`) 복합 FK → `SYS_CODE_GROUP` UK (`CODE_GROUP_ID`, `CODE_GROUP_CD`). 두 값이 어긋나면 DB가 막는다 (CM-2 B, 상품 PC-266 A와 같은 방식).'),
  ('CODE_GROUP_CD','공통코드 그룹 코드','Owning Common Code Group Code (Denormalized)','VARCHAR(50)','N','','복합 FK, UK',
   '그룹 테이블 조인 없이 `WHERE CODE_GROUP_CD = … AND CODE_CD = …`로 찾으려고 중복 저장한다. 매일 검증 배치와 운영 조회가 이 값으로 찾는다 (CM-2 B).'),
  ('CODE_CD','공통코드 값','Common Code Value','VARCHAR(50)','N','','UK',
   '업무 컬럼에 저장되는 문자열. 예: `ACTIVE`. 한 번 쓴 값은 바꾸거나 재사용하지 않는다 (코드 저장 방식 A, CM-22 A). 지금 가장 긴 값은 41자 (CM-4 A).'),
 ]),
 ('이름·설명', [
  ('CODE_NM','코드명','Common Code Korean Name','VARCHAR(50)','N','','','화면 표시 이름. 예: 정상. 지금 가장 긴 값은 26자 (CM-4 A).'),
  ('CODE_ENGLISH_NM','코드 영문명','Common Code English Name','VARCHAR(100)','N','','','예: Active. 지금 가장 긴 값은 51자 (CM-4 A).'),
  ('CODE_DESC','공통코드 설명','Common Code Description','VARCHAR(500)','Y','','','상태 값의 진입 조건, 근거 결정 번호 등. 지금 가장 긴 값은 483자 (재고 해제 사유 `SUPPLY_UNAVAILABLE`, CM-4 A).'),
 ]),
 ('정렬·사용', [
  ('SORT_SN','표시 순번','Common Code Display Sort Order','INT','N','','CK (>= 1)',
   '그룹 안 표시 순서. 그룹 안 중복을 허용하고(UK 없음), 같으면 `CODE_CD` 순으로 보인다. 시드는 10 단위(10, 20, 30 …)로 매겨 중간 삽입은 한 행만 넣는다 (CM-5 B).'),
  yn('USE_YN','사용 여부','Common Code In-Use Flag','Y',
     'N이면 새로 고를 수 없지만 이미 저장된 업무 행은 이름을 그대로 보인다 (CM-12 A, CM-22 A). 그룹이 N이면 이 값이 Y여도 새로 고를 수 없다 (CM-23 A).'),
  yn('ADMIN_VALUE_EDIT_YN','관리자 화면 값 수정 허용 여부','Administrator Screen Value Edit Allowed Flag','Y',
     'N이면 관리자 화면에서 이 행의 `ATTR1_VAL`~`ATTR5_VAL`을 고칠 수 없고 Flyway로만 바꾼다. 업무 CHECK에 같은 숫자를 적은 정책값만 N이다(예: 휴면 사전 안내 30일, 회원 C-148 B). '
     'CHECK 적용 컬럼이 쓰는 그룹의 값 추가·코드 문자열·뜻 변경·사용 중지는 이 값과 상관없이 Flyway로만 하고, 이름·설명·정렬은 화면에서 고친다 (CM-19 A).'),
 ]),
 ('추가 속성', [
  (f'ATTR{i}_VAL', f'공통코드 추가 속성 {i} 값', f'Common Code Additional Attribute {i} Value', 'VARCHAR(200)', 'Y', '', '',
   (f'뜻은 그룹의 `ATTR{i}_NM`, 형식은 그룹의 `ATTR{i}_TYPE_CD`(코드 형식이면 `ATTR{i}_REF_GROUP_CD` 그룹의 값). 숫자도 문자로 저장한다 (CM-7 A, CM-8 A). ' +
    {1: '정책 그룹에서는 정책값 (CM-17 A). 시군구 그룹에서는 시도 코드 (CM-6 A).', 2: '정책 그룹에서는 단위 코드(`POLICY_UNIT`) (CM-17 A).',
     3: '정책 그룹에서는 값 형식 코드(`ATTR_VALUE_TYPE`) (CM-17 A).', 4: '정책 그룹에서는 허용 최소 (CM-17 A).', 5: '정책 그룹에서는 허용 최대 (CM-17 A).'}[i]))
  for i in range(1, 6)]),
 ('관리', [
  ROWVER('관리자 화면 저장은 `WHERE ROW_VER = 읽은 값`으로 고치고 1 올린다. 두 관리자가 같은 정책값을 동시에 고쳐도 나중 저장이 앞 저장을 말없이 덮지 않는다. Flyway 변경도 1 올린다 (CM-25 A).'),
 ]),
 ],
 idx=['UK `UK_SYS_CODE_CODE_GROUP_CD_CODE_CD` (`CODE_GROUP_CD`, `CODE_CD`) (CM-2 B)',
      'IX `IX_SYS_CODE_CODE_GROUP_ID_CODE_GROUP_CD` (`CODE_GROUP_ID`, `CODE_GROUP_CD`) (복합 FK)',
      'IX `IX_SYS_CODE_CODE_GROUP_CD_SORT_SN` (`CODE_GROUP_CD`, `SORT_SN`) (그룹별 표시 순서, CM-5 B)',
      '복합 FK `FK_SYS_CODE_CODE_GROUP_ID` (`CODE_GROUP_ID`, `CODE_GROUP_CD`) → `SYS_CODE_GROUP` UK (`CODE_GROUP_ID`, `CODE_GROUP_CD`) (CM-2 B)'],
 check=[])

# =========================================================== 3. 공통코드 그룹 사용 컬럼
table(t='SYS_CODE_GROUP_COLUMN', ko='공통코드 그룹 사용 컬럼', en='Common Code Group Usage Column',
 desc='(업무 테이블, 코드 컬럼)마다 1행. 그 컬럼이 어느 그룹의 값을 저장하는지와 CHECK가 걸렸는지를 담는다 (CM-13 A, CM-14 A). '
      '매일 검증 배치가 이 목록으로 "업무 컬럼 값이 그룹 값에 있는지" 검사 SQL을 만들고(CM-12 A), 마이그레이션 뒤 자동 테스트와 매일 검증이 CHECK 표시가 Y인 컬럼의 CHECK 값 목록을 공통코드 값과 대조한다(CM-14 A). '
      '관리자 화면은 이 표시로 어느 그룹의 값 추가를 막을지 안다 (CM-19 A). 시드는 도메인 생성기가 정의서와 같은 출처에서 만들고, 컬럼이 생기는 차수의 Flyway 파일에 넣는다 (CM-24 B). '
      '예: 그룹 `PAYMENT_METHOD`(1164) → `PAY_PAYMENT`.`PAYMENT_METHOD_CD`(CHECK Y), `MBR_MEMBER_DETAIL`.`LAST_PAYMENT_METHOD_CD`.',
 basis='CM-12 A, CM-13 A, CM-14 A, CM-19 A, CM-24 B, CM-25 A, 규칙 5(1:N 반복), 선행 4(단순 매핑은 물리 삭제)',
 pk='대리 PK `AUTO_INCREMENT`',
 delete='물리 삭제 (단순 매핑, 선행 4). 업무 컬럼을 없애거나 이름을 바꾸는 마이그레이션에서 같은 생성기가 함께 지우거나 고친다 (CM-13 A)',
 part='없음 (수백 행)', keep='-',
 cols=[
 ('식별', [
  ('CODE_GROUP_COLUMN_ID','공통코드 그룹 사용 컬럼 ID','Common Code Group Usage Column Unique Identifier',ID,'N','','PK',''),
  ('CODE_GROUP_ID','공통코드 그룹 ID','Used Common Code Group Identifier',ID,'N','','FK → `SYS_CODE_GROUP`',
   '이 컬럼이 값을 저장하는 그룹. 한 그룹을 여러 컬럼이 쓴다 (1:N, CM-13 A).'),
  ('TABLE_NM','테이블 물리명','Business Table Physical Name','VARCHAR(64)','N','','UK',
   '예: `PAY_PAYMENT`. 이름은 64자 이내 (MY-6 A).'),
  ('COLUMN_NM','코드 컬럼 물리명','Business Code Column Physical Name','VARCHAR(64)','N','','UK',
   '예: `PAYMENT_METHOD_CD`. (테이블, 컬럼)마다 그룹은 하나다 (UK, CM-13 A).'),
 ]),
 ('CHECK', [
  yn('CHECK_CONSTRAINT_YN','CHECK 제약 적용 여부','Business Column Check Constraint Flag','N',
     'Y이면 이 컬럼에 그룹 값 목록 CHECK가 걸려 있다. 대조는 MySQL `information_schema.CHECK_CONSTRAINTS`의 식에서 `IN (…)` 값 목록을 읽어 공통코드 값(사용 중지 포함)과 같은지 본다 (CM-14 A). '
     '그래서 값 목록 CHECK는 `컬럼 IN (\'값1\', \'값2\', …)` 꼴로 쓴다. 그룹 행에 있던 표시를 컬럼 단위로 옮겼다 (CM-14 A). Y인 컬럼이 쓰는 그룹은 값 추가·코드·뜻·사용 중지를 Flyway로만 한다 (CM-19 A).'),
 ]),
 ],
 idx=['UK `UK_SYS_CODE_GROUP_COLUMN_TABLE_NM_COLUMN_NM` (`TABLE_NM`, `COLUMN_NM`) (컬럼마다 그룹 하나, CM-13 A)',
      'IX `IX_SYS_CODE_GROUP_COLUMN_CODE_GROUP_ID` (`CODE_GROUP_ID`, FK)'],
 check=[])

TABLE_GROUPS = [
 ('공통코드', ['SYS_CODE_GROUP', 'SYS_CODE', 'SYS_CODE_GROUP_COLUMN']),
]

_DOMS = [('CMM', '공통', 'Common'), ('MBR', '회원', 'Member'), ('PRD', '상품', 'Product'), ('DSP', '전시', 'Display'), ('PRM', '프로모션', 'Promotion'),
         ('ORD', '주문', 'Order'), ('PAY', '결제', 'Payment'), ('CLM', '클레임', 'Claim'), ('DLV', '배송', 'Delivery'), ('WMS', '창고·입출고 작업', 'Warehouse Management'),
         ('INV', '재고', 'Inventory'), ('SCM', '생산·소싱', 'Supply Chain'), ('RVW', '리뷰', 'Review'), ('CS', '고객센터', 'Customer Service'), ('STL', '정산', 'Settlement'),
         ('ADM', '관리자', 'Administration'), ('SYS', '시스템', 'System'), ('NTF', '알림', 'Notification'), ('BAT', '배치', 'Batch')]
# 도메인 통합 (2026-12-06 DG-1~DG-8): 남은 13개 도메인을 묶음 4개로 합치고 접두어도 묶음 접두어로 (DG-3 A: 운영 기반 SYS, 마케팅·전시 PRM, 고객 지원 CLM, 공급·정산 SCM).
# 소유 도메인 값은 10개만 쓰고(DG-7 C), 뺀 9개의 CODE_ID 자리는 비워 둔다(뒤 값 번호가 밀리지 않게, common/cmm.py가 _DOMS 순서로 번호를 매김).
OWNER_DOMAIN_RETIRED = {'CMM', 'DSP', 'WMS', 'RVW', 'CS', 'STL', 'ADM', 'NTF', 'BAT'}
_GRP = {'SYS': ('운영 기반', 'Operations Platform'), 'PRM': ('마케팅·전시', 'Marketing and Display'), 'CLM': ('고객 지원', 'Customer Support'), 'SCM': ('공급·정산', 'Supply and Settlement')}
_TYPES = [('TEXT', '문자', 'Text', '그대로 저장'), ('INTEGER', '정수', 'Integer', '부호 있는 정수 문자열. 예: `12`'),
          ('DECIMAL', '소수', 'Decimal', '소수점 문자열. 예: `0.3`'), ('YN', 'Y/N', 'Yes or No', '`Y` 또는 `N`'),
          ('DATE', '일자', 'Date', '`YYYY-MM-DD`'), ('TIME', '시각', 'Time of Day', '`HH:MM` (24시간). 예: 출고 마감 시각 `14:00` (CM-17 A 예시, CM-33 A로 유지)'),
          ('CODE', '코드', 'Code', '`ATTRn_REF_GROUP_CD` 그룹의 `CODE_CD` (CM-8 A, CM-6 A)')]
CODES = {
 'OWNER_DOMAIN_CD': [(c, _GRP.get(c, (k, e))[0], _GRP.get(c, (k, e))[1], '도메인 접두어 (선행 3, 도메인 통합 DG-3 A). `SYS`는 운영 기반 묶음(공통코드·관리자·시스템·배치·알림)과 두 도메인 이상이 쓰는 그룹 (CM-3 B, DG-7 C로 `CMM`을 바꿈)' if c == 'SYS' else '도메인 접두어 (선행 3, 도메인 통합 DG-3 A)', n * 10)
                     for n, (c, k, e) in enumerate(_DOMS, 1) if c not in OWNER_DOMAIN_RETIRED],
 'ATTR1_TYPE_CD': [(c, k, e, d, n * 10) for n, (c, k, e, d) in enumerate(_TYPES, 1)],
}
for _i in range(2, 6): CODES[f'ATTR{_i}_TYPE_CD'] = CODES['ATTR1_TYPE_CD']
# 정책값 단위 (CM-17 A): 컬럼이 아니라 정책 그룹의 ATTR2_VAL이 참조하는 그룹이라 common/cmm.py가 따로 만든다.
POLICY_UNIT = [('DAY', '일', 'Day', ''), ('HOUR', '시간', 'Hour', ''), ('MINUTE', '분', 'Minute', ''), ('MONTH', '개월', 'Month', ''), ('YEAR', '년', 'Year', ''),
               ('COUNT', '회', 'Count', '일어난 횟수. 예: 재시도 3회, 연속 실패 5회. 물건·행의 개수는 `PIECE`. 기준을 정하기 전에 `COUNT`로 둔 개수 값(예: 관리자 비밀번호 최소 길이)은 그대로 둔다 (구현 IM-969 A)'),
               ('PIECE', '개', 'Piece', '물건·행·글자의 개수. 예: 재고 10개, 배송지 20개. 일어난 횟수는 `COUNT` (구현 IM-969 A)'), ('PERCENT', '%', 'Percent', '비율을 퍼센트 숫자로 적는다. 30%는 `30`, 소수 첫째 자리까지(`12.5`), 0~100. 계산할 때 100으로 나눈다 (CM-31 A, `_RT` 컬럼과 같은 기준)'),
               ('KRW', '원', 'Korean Won', '금액'), ('TIME_OF_DAY', '시각', 'Time of Day', '값 형식 `TIME`과 함께 쓴다'),
               ('SECOND', '초', 'Second', '잠금 대기·동시 요청 허용 간격처럼 1분보다 짧은 값 (CM-30 A, 끝에 더해 기존 번호 그대로)'),
               ('MULTIPLE', '배', 'Multiple', '기준 수량의 몇 배인지. 예: 재입고 알림 발송 배수 5배 (회원 `MEMBER_POLICY.RESTOCK_SEND_MULTIPLIER`, CM-35 A, 끝에 더해 기존 번호 그대로)'),
               ('MEGABYTE', '메가바이트', 'Megabyte', '파일 크기. 예: 문의 첨부 파일당 최대 10MB (고객센터 `INQUIRY_POLICY.INQUIRY_ATTACHMENT_MAX_SIZE`, CM-38 A, 끝에 더해 기존 번호 그대로)')]

# 도메인 정책 그룹 (CM-15 A~CM-18 A, CM-26~CM-30, 반영 방법 R-C A, 2026-12-05). 회원 MEMBER_POLICY·상품 PRODUCT_POLICY는 각 도메인 생성기에 있고 여기에는 새 그룹 4개만.
# 값 행: (키, 한글, 영문, ATTR1 값('' = [미정], CM-26 A), 예시 값 여부, ATTR2 단위, ATTR3 형식, ATTR4 최소, ATTR5 최대, 쓰는 테이블, 근거, 설명, 차수 지정)
# 차수는 쓰는 테이블의 차수(각 도메인 PHASE)를 따르고, 기능이 2차인 것만 마지막 칸에 적는다 (CM-18 A).
def _p(k, ko, en, v, u, uses, basis, desc='', ex=False, ty=None, mn='', mx='', ph=None):
    ty = ty or {'TIME_OF_DAY': 'TIME', 'PERCENT': 'DECIMAL'}.get(u, 'INTEGER')
    return (k, ko, en, v, ex, u, ty, mn, mx, uses, basis, desc, ph)
_PM = [('CARD', '카드', 'Card'), ('ONE_CLICK', '원클릭', 'One-Click'), ('EASY_PAY', '간편결제', 'Easy Pay'), ('VIRTUAL_ACCOUNT', '가상계좌', 'Virtual Account'),
       ('ACCOUNT_TRANSFER', '계좌이체', 'Account Transfer'), ('MOBILE_PHONE', '휴대폰 결제', 'Mobile Phone')]  # 회원 1164 PAYMENT_METHOD 값 (CM-27 A)
# 그룹을 처음 만든 뒤 더한 값은 기존 번호를 지키려고 그 그룹 번호 뒤가 아니라 정책 값 블록 끝(102422~)에서 받는다 (CM-36 A, CM-37 A, common/cmm.py).
POLICY_LATE = [('ORDER_POLICY', 'BASE_DELIVERY_FEE'), ('ORDER_POLICY', 'RETURN_DELIVERY_FEE'), ('ORDER_POLICY', 'ORDER_LIST_DEFAULT_PERIOD'),
               ('DELIVERY_POLICY', 'ACCIDENT_NOTICE_ALERT_DAYS'), ('DELIVERY_POLICY', 'ACCIDENT_SUPPLEMENT_ALERT_DAYS'), ('DELIVERY_POLICY', 'ACCIDENT_LIABILITY_ALERT_DAYS'),  # 이 3개는 2026-12-12 CM-39 A
               ('PAYMENT_POLICY', 'MONITOR_BACKLOG_MINUTES'), ('PAYMENT_POLICY', 'MONITOR_BACKLOG_COUNT'),  # 이 2개는 2026-12-13 결제 PYC-217 A
               ('PAYMENT_POLICY', 'ESCROW_REGISTRATION_RETRY_INTERVAL'),  # 2026-12-19 결제 PYC-226 A
               ('PAYMENT_POLICY', 'PAYMENT_FAILURE_IP_LIMIT'),  # 2026-12-19 구현 IM-874 A
               ('DELIVERY_POLICY', 'ACCIDENT_NOTICE_PERIOD'), ('DELIVERY_POLICY', 'COMPENSATION_DUE_PERIOD'), ('DELIVERY_POLICY', 'COURIER_LIABILITY_PERIOD'),  # 이 3개는 2026-12-24 배송 DC-242 A
               ('DELIVERY_POLICY', 'TRACKING_INQUIRY_INTERVAL'),  # 2026-12-25 배송 DC-274 B
               ('PAYMENT_POLICY', 'ADMIN_GRANT_APPROVAL_LIMIT_AMT'), ('PAYMENT_POLICY', 'ADMIN_GRANT_SUM_DAYS'),  # 2026-12-25 결제 2차 (15번)
               ('PAYMENT_POLICY', 'POINT_VALID_MONTHS')]  # 2026-12-25 PYC-245 A (28번)
POLICY_GROUPS = [
 ('ORDER_POLICY', '주문 정책 기준값', 'Order Policy Threshold', 'ORD', [
  _p('CART_MEMBER_RETENTION', '회원 장바구니 보관 기간', 'Member Cart Retention', '90', 'DAY', ['ORD_CART'], '2-4 A, OC-123', '마지막으로 담거나 바꾼 일시부터'),
  _p('CART_GUEST_RETENTION', '비회원 장바구니 보관 기간', 'Guest Cart Retention', '30', 'DAY', ['ORD_CART'], '2-4 A, OC-123', '마지막으로 담거나 바꾼 일시부터'),
  _p('CART_MEMBER_MAX_ROWS', '회원 장바구니 행 수 상한', 'Member Cart Max Rows', '50', 'COUNT', ['ORD_CART'], '2-5 A, OC-369 A', '애플리케이션이 담을 때 검사'),
  _p('CART_GUEST_MAX_ROWS', '비회원 키당 장바구니 행 수 상한', 'Guest Cart Max Rows', '50', 'COUNT', ['ORD_CART'], 'OC-40 A, OC-369 A', '회원과 따로'),
 ] + [_p(f'PAYMENT_DUE_{c}', {'MOBILE_PHONE': '휴대폰 결제 기한'}.get(c, f'{k} 결제 기한'), f'Payment Due ({e})', '1440' if c == 'VIRTUAL_ACCOUNT' else '30', 'MINUTE', ['ORD_ORDER'], '3-4 A, CM-27 A, CM-41 A',
         '주문 일시 + 이 값 = 결제 만료 일시' + ('. PG 입금 기한을 넘지 않는다. 가상계좌는 2차' if c == 'VIRTUAL_ACCOUNT' else '. 1차 결제 수단은 카드·간편결제(구현 IM-55 A)')) for c, k, e in _PM] + [
  _p('PAYMENT_DUE_DEFAULT', '통합 결제창 공통 결제 기한', 'Unified Checkout Default Payment Due', '30', 'MINUTE', ['ORD_ORDER'], 'OC-241 A', '수단을 정하지 않고 연 통합 결제창 주문. 값은 구현 IM-49 A 설정값 [예] (CM-34 A)', ex=True),
  _p('EXPIRED_ORDER_RETENTION_PERIOD', '결제 만료 주문 보관 기간', 'Expired Order Retention', '30', 'DAY', ['ORD_ORDER'], '3-5 A, CM-42 A, CM-53 A', '지나면 자식 행과 함께 물리 삭제. 결제 전 만료 주문은 대금결제가 없고 계약이 성립하기 전(청약 수신 확인 전)이라 전자상거래법 시행령 6조 1항의 5년 보존 대상이 아니라고 본다 [확인 필요: 법무]'),
  _p('AUTO_PURCHASE_CONFIRM_DAYS', '자동 구매 확정 일수', 'Auto Purchase Confirmation Days', '7', 'DAY', ['ORD_ORDER_ITEM_DETAIL'], '7-4 B', '배송 완료 + 이 값. 7일 이상. 값은 구현 IM-110 A 설정값 [예] (CM-40 A)', ex=True, mn='7'),
  _p('MIN_PAYMENT_AMOUNT', '최소 결제 금액', 'Minimum Payment Amount', '1000', 'KRW', ['ORD_ORDER'], '3-8 C, CM-43 A', '애플리케이션 검사. 작아지면 적립금·예치금 사용액을 줄인다. 0원 결제(전액 적립금)는 2차 적립금 결제 때 정한다. [확인 필요: PG 계약 최소 금액]'),
  _p('RESALE_DETECT_QTY', '재판매 의심 판정 기준 수량', 'Resale Detection Quantity', '10', 'PIECE', ['ORD_ORDER_DETAIL'], '8-3 A, CM-44 A, OC-385', '탐지 기간 안 같은 스타일 합계(같은 회원, 같은 배송 주소 따로). 이상이면 결제 승인 때 자동 보류하고 관리자가 확인한다'),
  _p('RESALE_DETECT_PERIOD', '재판매 의심 판정 기간', 'Resale Detection Period', '7', 'DAY', ['ORD_ORDER_DETAIL'], '8-3 A, CM-44 A', '재판매 의심 판정 기준 수량을 합산하는 최근 기간. 같은 회원·같은 배송 주소를 따로 센다 (8-3 A, CM-44 A, OC-385 A)'),
  _p('FREE_DELIVERY_THRESHOLD', '몰 공통 무료 배송 기준 금액', 'Free Shipping Threshold', '50000', 'KRW', ['ORD_ORDER'], '회원 C-158·C-163 넘김', '주문 금액이 이 금액 이상이면 기본 배송비를 면제하는 몰 공통 기준. 회원 등급별 무료 배송 혜택과 따로이며 주문 생성이 주문의 FREE_DELIVERY_THRESHOLD_AMT에 복사한다 (주문 OC-97 A, CM-51 A)', ex=True),
  _p('BASE_DELIVERY_FEE', '기본 배송비', 'Base Delivery Fee', '3000', 'KRW', ['ORD_ORDER'], '6-6 A, CM-36 A', '주문 생성이 주문 `BASE_DELIVERY_FEE_AMT`에 복사한다. 값은 구현 IM-48 A 설정값 [예] (CM-34 A)', ex=True),
  _p('RETURN_DELIVERY_FEE', '단순 변심 반품 배송비 (편도)', 'Return Delivery Fee (One Way)', '3000', 'KRW', ['ORD_ORDER'], 'OC-94 A, CM-36 A', '편도 금액이다. 주문 생성이 주문 당시 반품 배송비 RETURN_DELIVERY_FEE_AMT에 복사하고 클레임은 그 사본을 쓴다. 교환은 편도 × 2 (CM-34 A, CM-51 A)', ex=True),
  _p('CONTRACT_DOC_RESEND_MAX', '계약 서면 다시 보내기 최대 횟수', 'Contract Document Resend Max', '3', 'COUNT', ['ORD_ORDER_DETAIL'], 'OC-118 A', '넘으면 관리자에게 알림. 자동 재발송(마지막 실패 뒤 1·6·24시간)과 관리자 다시 보내기를 따로 센다(구현 IM-600 A, IM-601 A). 값은 구현 IM-231 A 설정값 [예] (CM-40 A)', ex=True),
  _p('GIFT_ADDRESS_INPUT_DAYS', '선물 배송지 입력 기한 일수', 'Gift Address Input Days', '7', 'DAY', ['ORD_ORDER_SUPPLEMENT'], 'OC-113 A, CM-58 A', '결제 완료 일시 + 이 값'),
  _p('GIFT_LINK_MAX_SEND', '선물 링크 최대 발송 횟수', 'Gift Link Max Sends', '5', 'COUNT', ['ORD_ORDER_SUPPLEMENT'], 'OC-112 A, CM-58 A', '처음 발송 포함'),
  _p('GIFT_LINK_MIN_INTERVAL', '선물 링크 다시 보내기 최소 간격', 'Gift Link Min Resend Interval', '10', 'MINUTE', ['ORD_ORDER_SUPPLEMENT'], 'OC-112 A, CM-58 A'),
  _p('GUEST_LOOKUP_LOCK_COUNT', '비회원 조회 잠금 실패 횟수', 'Guest Lookup Lock Failure Count', '5', 'COUNT', ['ORD_GUEST_ORDER_DETAIL'], 'OC-23 A, CM-58 A'),
  _p('GUEST_LOOKUP_LOCK_PERIOD', '비회원 조회 잠금 시간', 'Guest Lookup Lock Period', '30', 'MINUTE', ['ORD_GUEST_ORDER_DETAIL'], 'OC-23 A, CM-58 A'),
  _p('GUEST_LOOKUP_FAIL_RESET', '비회원 조회 실패 횟수 초기화 시간', 'Guest Lookup Failure Reset', '1440', 'MINUTE', ['ORD_GUEST_ORDER_DETAIL'], 'OC-86 A, CM-58 A'),
  _p('GUEST_LOOKUP_IP_FAIL_LIMIT', 'IP별 조회 실패 허용 횟수', 'Guest Lookup IP Failure Limit', '20', 'COUNT', ['ORD_GUEST_LOOKUP_ATTEMPT_LOG'], 'OC-87 B, CM-58 A', '판정에 쓴 값은 시도 로그에 사본 (OC-188 A)'),
  _p('GUEST_LOOKUP_IP_WINDOW', 'IP 실패 집계 시간', 'Guest Lookup IP Window', '60', 'MINUTE', ['ORD_GUEST_LOOKUP_ATTEMPT_LOG'], 'OC-87 B, CM-58 A'),
  _p('GUEST_LOOKUP_IP_BLOCK_PERIOD', 'IP 차단 시간', 'Guest Lookup IP Block Period', '60', 'MINUTE', ['ORD_GUEST_LOOKUP_ATTEMPT_LOG'], 'OC-176 A, OC-177 A, CM-58 A'),
  _p('GUEST_LOOKUP_CAPTCHA_COUNT', '자동 입력 방지 확인 요구 실패 횟수', 'Guest Lookup CAPTCHA Failure Count', '3', 'COUNT', ['ORD_GUEST_LOOKUP_ATTEMPT_LOG'], 'OC-185 A, CM-58 A'),
  _p('ORDER_REQUEST_IP_RETENTION_PERIOD', '주문 요청 IP 보관 기간', 'Order Request IP Retention', '3', 'MONTH', ['ORD_ORDER_DETAIL'], 'OC-92 C', '지나면 매일 배치가 NULL'),
  _p('ORDER_LIST_DEFAULT_PERIOD', '고객 주문 목록 기본 조회 기간', 'Customer Order List Default Period', '3', 'MONTH', ['ORD_ORDER'], 'OC-90 A, CM-37 A', '기간을 고르지 않으면 최근 이 기간. 최대 조회 기간 이하(앱 검사). 값은 구현 IM-44 B 주문 목록 설정값 [예] (CM-34 A)', ex=True),
  _p('ORDER_LIST_MAX_PERIOD', '고객 주문 목록 최대 조회 기간', 'Customer Order List Max Period', '12', 'MONTH', ['ORD_ORDER'], 'OC-90 A, CM-45 A', '한 번에 조회하는 기간. 시작일은 최근 5년 안(전자상거래법 기록 보존 5년), 넘으면 400. 기본 조회 기간은 `ORDER_LIST_DEFAULT_PERIOD` (CM-37 A)'),
 ]),
 ('PAYMENT_POLICY', '결제 정책 기준값', 'Payment Policy Threshold', 'PAY', [
  _p('APPROVAL_PENDING_TIMEOUT', '승인 요청 뒤 결과 불명 전환 시간', 'Approval Pending Timeout', '2', 'MINUTE', ['PAY_PAYMENT'], '3-6 A, 3-7 A, PYC-102 B', 'PG 승인 요청 뒤 이 시간이 지나도 결과를 반영하지 못한 결제를 결과 불명으로 바꿔 조회 대상으로 넘긴다 (구현 IM-59 A, CM-54 A)', ex=True),
  _p('PG_APPROVAL_TIME_LIMIT', '인증 뒤 PG 승인 제한 시간', 'PG Approval Time Limit', '10', 'MINUTE', ['PAY_PAYMENT_PROCESSING'], '3-8 A', '지나면 PG를 부르지 않고 만료. 값은 구현 IM-59 A 설정값 [예] (CM-34 A)', ex=True),
  _p('INQUIRY_MAX', 'PG 결과 조회 최대 횟수', 'PG Inquiry Max Count', '10', 'COUNT', ['PAY_PAYMENT', 'PAY_PAYMENT_REFUND', 'PAY_DEPOSIT_PAYOUT_REQUEST'], '3-7 A, PYC-215 A', 'PG 승인 결과와 PG 취소 결과를 조회하는 최대 횟수. 넘으면 예외 수동 처리로 올린다. 2차 예치금 출금의 은행 이체 조회도 같이 쓴다 (구현 IM-77 A, CM-54 A)', ex=True),
  _p('INQUIRY_INTERVAL', 'PG 결과 조회 간격', 'PG Inquiry Interval', '1', 'MINUTE', ['PAY_PAYMENT', 'PAY_PAYMENT_REFUND'], '3-7 A', 'PG 승인·취소 결과 조회의 다음 조회 예정 일시 = 지금 + 이 간격 (구현 IM-77 A, CM-54 A)', ex=True),
  _p('ADDITIONAL_PAYMENT_TIMEOUT', '추가 결제 미완료 만료 시간', 'Additional Payment Timeout', '72', 'HOUR', ['PAY_PAYMENT'], 'PYC-17 B, CM-58 A', '추가 결제는 클레임과 함께 2차', ph='2차'),
  _p('ORDER_PAYMENT_ATTEMPT_MAX', '주문별 결제 시도 최대 차수', 'Order Payment Attempt Max', '10', 'COUNT', ['PAY_PAYMENT'], '결제 반복 실패 제한', '한 주문에서 만들 수 있는 결제 시도의 최대 차수. 마지막 차수가 실패·만료로 끝나면 주문을 만료한다 (주문 OC-246 A, 구현 IM-59 A, CM-54 A)', ex=True),
  _p('PAYMENT_FAILURE_WINDOW', '결제 실패 집계 시간', 'Payment Failure Window', '1', 'HOUR', ['PAY_PAYMENT'], '회원 46-2, CM-28 B', 'IP·회원·카드별 실패 횟수를 세는 시간 창. 이 시간 안의 실패가 허용 횟수 이상인 동안만 막는다(구현 IM-875 A). 회원 `MEMBER_POLICY`에서 옮김(회원 행은 C-276 A로 지우고 번호는 빈 자리)'),
  _p('PAYMENT_FAILURE_LIMIT', '회원·카드별 결제 실패 한도', 'Payment Failure Limit', '5', 'COUNT', ['PAY_PAYMENT'], '회원 46-2, CM-28 B', '회원별·카드별 기준. IP는 여러 고객이 함께 쓸 수 있어 `PAYMENT_FAILURE_IP_LIMIT`를 따로 둔다(구현 IM-874 A). 회원 `MEMBER_POLICY`에서 옮김'),
  _p('PAYMENT_FAILURE_IP_LIMIT', 'IP별 결제 실패 한도', 'Payment Failure Limit per IP', '20', 'COUNT', ['PAY_PAYMENT'], '결제 반복 실패 제한, 구현 IM-874 A', '같은 IP의 실패 수 기준. 회사·통신사 공용 IP의 다른 고객이 쉽게 막히지 않게 회원·카드보다 크게 둔다'),
  _p('PAYMENT_RESTRICTION_PERIOD', '결제 자동 제한 기간', 'Payment Restriction Period', '24', 'HOUR', ['PAY_PAYMENT'], '회원 46-2, CM-28 B', '회원 `MEMBER_POLICY`에서 옮김'),
  _p('CASH_RECEIPT_WAIT_DAYS', '현금영수증 자진 발급 전 대기 일수', 'Cash Receipt Wait Days', '3', 'DAY', ['PAY_PAYMENT_SUPPLEMENT'], '6-3 C', '승인일 + 5일을 넘지 않는다', mx='5'),
  _p('ESCROW_REGISTRATION_RETRY_MAX', '에스크로 배송 등록 재시도 최대 횟수', 'Escrow Registration Retry Max', '3', 'COUNT', ['PAY_PAYMENT_SUPPLEMENT'], 'PYC-53 A, PYC-226 A', '넘으면 결제 행을 예외 수동 처리(에스크로 배송 등록 실패)로 올림. 취소 재시도와 같은 규칙'),
  _p('ESCROW_REGISTRATION_RETRY_INTERVAL', '에스크로 배송 등록 재시도 간격', 'Escrow Registration Retry Interval', '5', 'MINUTE', ['PAY_PAYMENT_SUPPLEMENT'], 'PYC-226 A', '실패한 배송 등록을 다시 보내는 간격. 취소 재시도 간격과 같음'),
  _p('PAYMENT_REQUEST_IP_RETENTION_PERIOD', '결제 요청 IP 보관 기간', 'Payment Request IP Retention', '6', 'MONTH', ['PAY_PAYMENT'], '8-5 B', '원본의 "기본 6개월"'),
  _p('REFUND_REQUEST_PROCESS_TIMEOUT', '환불 요청 처리 유효 시간', 'Refund Request Claim Timeout', '5', 'MINUTE', ['PAY_REFUND_REQUEST'], '환불 요청 다음 처리 예정 일시 설명', '처리권 유지와 재처리 판단 기준. 처리기가 PG 취소를 보낼 때 다음 처리 예정 일시를 지금 + 이 시간으로 둔다. 결과를 못 받고 멈추면 이 시간이 지난 뒤 배치가 다시 집어 남은 금액을 본다. PG 호출을 끊는 시간이 아니다 (구현 IM-93 A, CM-54 A)', ex=True),
  _p('PG_CANCEL_RETRY_MAX', 'PG 취소 재시도 최대 횟수', 'Cancellation Retry Max', '3', 'COUNT', ['PAY_PAYMENT_REFUND'], '5-9 A', '명확히 실패한 PG 취소를 같은 취소번호로 다시 보내는 최대 횟수. 넘으면 예외 수동 처리 (구현 IM-93 A, CM-54 A)', ex=True),
  _p('PG_CANCEL_RETRY_INTERVAL', 'PG 취소 재시도 간격', 'Cancellation Retry Interval', '5', 'MINUTE', ['PAY_PAYMENT_REFUND'], '5-9 A', '실패한 PG 취소의 다음 재시도 예정 일시 = 실패 시각 + 이 간격 (구현 IM-93 A, CM-54 A)', ex=True),
  _p('PG_CANCEL_RESPONSE_WAIT', 'PG 취소 응답 대기 시간', 'Cancellation Response Wait', '1', 'MINUTE', ['PAY_PAYMENT_REFUND'], 'PYC-172 A', 'PG 취소를 보내기 전에 커밋하는 다음 조회 예정 일시 = 지금 + 이 시간. 이 안에 응답이 없으면 결과를 조회한다 (결제 PYC-172 A, 구현 IM-93 A, CM-54 A)', ex=True),
  _p('POINT_RESTORE_GRACE_DAYS', '복원 적립금 유예 기한', 'Restored Point Grace Days', '30', 'DAY', ['PAY_POINT_LEDGER'], '12-3 A', '원본의 "기본 30일"', ex=True),
  _p('LEDGER_RETENTION', '적립금·예치금 원장 보관 기간', 'Point and Deposit Ledger Retention', '5', 'YEAR', ['PAY_POINT_LEDGER', 'PAY_DEPOSIT_LEDGER'], '12-4 A'),
  _p('PAYOUT_TRANSFER_RETRY_MAX', '예치금 출금 이체 재시도 횟수', 'Deposit Withdrawal Transfer Retry Max', '3', 'COUNT', ['PAY_DEPOSIT_PAYOUT_REQUEST'], 'PYC-95 A, CM-58 A', '은행이 그런 거래가 없다고 최종 확인한 때만 같은 중복 방지 키로 다시 보낸다. 결과를 모르는 동안에는 보내지 않는다'),
  _p('PG_API_LOG_RETENTION', 'PG 호출 로그 보관 기간', 'PG API Log Retention', '12', 'MONTH', ['PAY_PG_API_LOG'], '11-2 A'),
  _p('WEBHOOK_INBOX_RETENTION_PERIOD', '웹훅 수신함 보관 기간', 'Webhook Inbox Retention', '12', 'MONTH', ['PAY_PG_WEBHOOK_INBOX'], '11-2 A, PYC-152 A', '처리가 끝난 행만'),
  _p('WEBHOOK_RETRY_MAX', '웹훅 처리 재시도 최대 횟수', 'Webhook Retry Max', '5', 'COUNT', ['PAY_PG_WEBHOOK_INBOX'], 'PYC-130 A', '처리에 실패한 웹훅 수신 행을 다시 처리하는 최대 횟수. 넘으면 운영 검토로 넘긴다 (구현 IM-77 A, CM-54 A)', ex=True),
  _p('WEBHOOK_RETRY_INTERVAL', '웹훅 처리 재시도 간격', 'Webhook Retry Interval', '1', 'MINUTE', ['PAY_PG_WEBHOOK_INBOX'], 'PYC-107 A', '웹훅 재처리의 다음 예정 일시 = 지금 + 이 간격 (구현 IM-77 A, CM-54 A)', ex=True),
  _p('WEBHOOK_PROCESS_TIMEOUT', '웹훅 처리 제한 시간', 'Webhook Processing Timeout', '5', 'MINUTE', ['PAY_PG_WEBHOOK_INBOX'], 'PYC-107 A', '처리기가 웹훅 수신 행을 잡은 뒤 처리 중 표시가 유효한 시간. 지나면 다른 실행이 다시 잡을 수 있다 (구현 IM-77 A, CM-54 A)', ex=True),
  _p('WEBHOOK_DEDUP_RULE_VER', '웹훅 중복 방지 키 산정 규칙 버전', 'Webhook Deduplication Key Rule Version', 'TOSS_HASH_V1', None, ['PAY_PG_WEBHOOK_INBOX'], 'PYC-128 A', '단위 없음. 값은 구현 IM-77 A 설정값 [예] (CM-34 A)', ty='TEXT', ex=True),
  _p('RECON_RETENTION', '대사 실행·불일치 보관 기간', 'Reconciliation Retention', '5', 'YEAR', ['PAY_RECONCILIATION_RUN', 'PAY_RECONCILIATION_MISMATCH'], '11-2 A'),
  _p('RECON_UNRESOLVED_ALERT_DAYS', '미해결 불일치 알림 일수', 'Unresolved Mismatch Alert Days', '3', 'DAY', ['PAY_RECONCILIATION_MISMATCH'], '7-3 B, CM-58 A'),
  _p('PG_PERF_AGG_RETENTION', 'PG 5분 성능 집계 보관 기간', 'PG 5-Minute Metric Retention', '3', 'YEAR', ['PAY_PG_METRIC_5MIN'], '7-6 B'),
  _p('OTHER_FAILURE_RATE_ALERT', '기타 실패 사유 비율 알림 기준', 'Other Failure Reason Rate Alert', '10', 'PERCENT', ['PAY_PAYMENT'], '7-6 B, PYC-43 A, CM-50 A', '하루 실패·만료 가운데 기타 비율. 그날 실패가 20건 미만이면 판단하지 않는다'),
  _p('MONITOR_BACKLOG_MINUTES', '결제 감시 밀림 기준 시간', 'Payment Monitor Backlog Minutes', '10', 'MINUTE', ['PAY_PAYMENT'], 'PYC-217 A',
     '결과 불명 승인·취소, 웹훅 미처리, 환불 재시도 대기 행이 이 시간보다 오래되면 밀림으로 셈. 감시 작업 `PAY_MONITOR`(배치 BT-55 A)'),
  _p('MONITOR_BACKLOG_COUNT', '결제 감시 밀림 알림 건수', 'Payment Monitor Backlog Count', '5', 'COUNT', ['PAY_PAYMENT'], 'PYC-217 A',
     '항목마다 밀린 행이 이 수 이상이면 결제 담당 관리자에게 `PAY_MONITOR_ALERT`'),
  _p('ADMIN_GRANT_APPROVAL_LIMIT_AMT', '적립금 관리자 지급의 승인 기준 금액', 'Administrator Point Grant Approval Limit', '50000', 'KRW', ['PAY_POINT_LEDGER'], 'PYC-230 A', '이번 금액과 최근 기간 동안 승인 없이 준 금액의 합계가 이 값을 넘으면 다른 관리자의 승인. 예치금은 금액과 무관하게 언제나 승인(AD-60)'),
  _p('ADMIN_GRANT_SUM_DAYS', '적립금 관리자 지급을 합하는 기간', 'Administrator Point Grant Sum Period', '30', 'DAY', ['PAY_POINT_LEDGER'], 'PYC-230 A', '회원으로 합한다. 합쳐진 계정에서 준 금액도 넣는다'),
  _p('POINT_VALID_MONTHS', '구매 적립금 유효 개월', 'Purchase Point Valid Months', '12', 'MONTH', ['PAY_POINT_LEDGER'], 'PYC-245 A', '확정한 날부터 이 개월이 되는 달의 말일까지 쓴다. 날짜는 적립할 때 저장해 값을 바꿔도 이미 준 적립금은 그대로다. 행사 적립은 행사가 정한다'),
 ]),
 ('DELIVERY_POLICY', '배송 정책 기준값', 'Delivery Policy Threshold', 'DLV', [
  _p('SHIP_CUTOFF_TIME', '당일 출고 마감 시각', 'Same-Day Shipping Cutoff Time', '14:00', 'TIME_OF_DAY', ['DLV_SHIPMENT_REQUEST'], '세부 1-10, DC-49 A, WC-4 A, CM-46 A', '창고 행에 두지 않음 (WC-4 A). [확인 필요: 택배사 계약 집화 시각]'),
  _p('DECLARED_VALUE_THRESHOLD', '신고 가액 기준 금액', 'Declared Value Threshold', '500000', 'KRW', ['DLV_SHIPMENT_WAYBILL'], 'DC-10 B', '넘는 박스만 신고 가액'),
  _p('PICKUP_RETRY_MAX', '회수 재접수 한도', 'Pickup Retry Max', '2', 'COUNT', ['DLV_PICKUP_REQUEST'], 'DC-22 A, DC-93 A, DC-267 A', '회수 실패 뒤 다시 접수한 횟수만 센다. 처음 접수까지 3번. 응답을 못 받아 다시 보낸 것은 세지 않는다 (DC-267 A)'),
  _p('SHIP_DUE_APPROACHING_HOURS', '출고 기한 임박 시간', 'Ship Due Approaching Hours', '24', 'HOUR', ['DLV_SHIPMENT_REQUEST'], 'DC-25 A, CM-47 A', '출고 기한까지 이 시간 이하로 남은 미출고 출고 요청을 출고 기한 임박(예외 사유 SHIP_DUE_APPROACHING)으로 표시한다 (DC-25 A, CM-47 A)'),
  _p('TRACKING_STALLED_HOURS', '추적 멈춤 시간', 'Tracking Stalled Hours', '72', 'HOUR', ['DLV_SHIPMENT_WAYBILL', 'DLV_PICKUP_WAYBILL'], '세부 4-10, DC-275 B, DC-278 A', '배송이 끝나지 않은 박스에 이 시간 동안 새 추적 기록이 없으면 추적 멈춤으로 예외 처리 목록에 올린다. 평일인 공휴일과 택배 휴무일은 세지 않고 토·일은 센다. 도서산간은 지역의 추가 일수 × 24시간을 더한다. 확인 표시로만 쓰고 분실이나 환불로 처리하지 않는다', ph='2차'),
  _p('TRACKING_INQUIRY_INTERVAL', '추적 다시 묻는 간격', 'Tracking Inquiry Interval', '60', 'MINUTE', ['DLV_SHIPMENT_WAYBILL', 'DLV_PICKUP_WAYBILL'], 'DC-20 B, DC-274 B', '배송이 끝나지 않은 박스를 마지막으로 물은 뒤 이 시간이 지나면 택배사에 다시 묻는다', ph='2차'),
  _p('DISPATCH_STALLED_HOURS', '출발 대기 정체 시간', 'Dispatch Stalled Hours', '24', 'HOUR', ['DLV_SHIPMENT'], 'DC-121 A, CM-48 A', '출발 대기 상태가 이 시간을 넘은 출고를 출발 대기 정체로 목록과 홈에 표시한다 (CM-48 A, 구현 IM-800 A)'),
  _p('DISPATCH_CANCEL_STALLED_HOURS', '출발 전 취소 확인 지연 시간', 'Cancellation Stalled Hours', '4', 'HOUR', ['DLV_SHIPMENT'], 'DC-121 A, CM-48 A', '출발 전 취소 요청 뒤 이 시간 안에 확정·철회되지 않은 출고를 취소 확인 지연으로 표시한다 (CM-48 A, 구현 IM-800 A)'),
  _p('COURIER_LOG_RETENTION', '택배사 연동 로그 보관 기간', 'Courier Interface Log Retention', '12', 'MONTH', ['DLV_COURIER_INTERFACE_LOG'], 'DC-19 A'),
  _p('WAYBILL_LOCK_WAIT_SECONDS', '송장번호 이름 잠금 대기 시간', 'Waybill Number Named Lock Wait', '5', 'SECOND', ['DLV_SHIPMENT_WAYBILL'], 'DC-158 A, CM-30 A, CM-58 A', '`GET_LOCK` 대기', ph='2차'),
  _p('ACCIDENT_NOTICE_ALERT_DAYS', '배송 사고 통지 기한 알림 일수', 'Accident Notice Deadline Alert Days', '3', 'DAY', ['DLV_WAYBILL_ACCIDENT', 'DLV_PICKUP_WAYBILL_ACCIDENT'], 'DC-221 A, CM-39 A', '택배사 통지 기한이 이 일수 안이면 알림. 제안값 [예]', ex=True, ph='2차'),
  _p('ACCIDENT_SUPPLEMENT_ALERT_DAYS', '배송 사고 보완 기한 알림 일수', 'Accident Supplement Deadline Alert Days', '2', 'DAY', ['DLV_WAYBILL_ACCIDENT', 'DLV_PICKUP_WAYBILL_ACCIDENT'], 'DC-221 A, CM-39 A', '보완 제출 기한이 이 일수 안이면 알림. 제안값 [예]', ex=True, ph='2차'),
  _p('ACCIDENT_LIABILITY_ALERT_DAYS', '배송 사고 책임 소멸 알림 일수', 'Accident Liability Expiry Alert Days', '30', 'DAY', ['DLV_WAYBILL_ACCIDENT', 'DLV_PICKUP_WAYBILL_ACCIDENT'], 'DC-221 A, CM-39 A', '책임 소멸일이 이 일수 안이면 알림. 제안값 [예]', ex=True, ph='2차'),
  _p('ACCIDENT_NOTICE_PERIOD', '배송 사고 통지 기간', 'Accident Notice Period', '14', 'DAY', ['DLV_WAYBILL_ACCIDENT', 'DLV_PICKUP_WAYBILL_ACCIDENT'], 'DC-242 A', '일부 멸실·훼손의 통지 기한 = 기산 일자 + 이 일수. 가정한 값이다. 택배 표준약관(2020-06-05)의 숫자를 참고했고 우리 계약으로 확인한 값이 아니다. 이미 등록한 사고의 날짜는 바뀌지 않는다', ph='2차'),
  _p('COMPENSATION_DUE_PERIOD', '택배사 우선 배상 기간', 'Compensation Due Period', '30', 'DAY', ['DLV_WAYBILL_ACCIDENT', 'DLV_PICKUP_WAYBILL_ACCIDENT'], 'DC-242 A', '배상 기한 = 서류 제출일 + 이 일수. 가정한 값이다. 택배 표준약관(2020-06-05)의 숫자를 참고했고 우리 계약으로 확인한 값이 아니다. 이미 등록한 사고의 날짜는 바뀌지 않는다', ph='2차'),
  _p('COURIER_LIABILITY_PERIOD', '택배사 책임 소멸 기간', 'Courier Liability Period', '12', 'MONTH', ['DLV_WAYBILL_ACCIDENT', 'DLV_PICKUP_WAYBILL_ACCIDENT'], 'DC-242 A', '책임 소멸 일자 = 기산 일자 + 이 개월 수. 가정한 값이다. 택배 표준약관(2020-06-05)의 숫자를 참고했고 우리 계약으로 확인한 값이 아니다. 이미 등록한 사고의 날짜는 바뀌지 않는다', ph='2차'),
 ]),
 ('STOCK_POLICY', '재고 정책 기준값', 'Stock Policy Threshold', 'INV', [
  _p('REORDER_LEAD_DAYS_SALE', '판매 상품 리오더 입고 기간', 'Reorder Inbound Window (Sale)', '30', 'DAY', ['INV_STOCK'], 'IC-20 B', '판매 상품 리오더 기준을 계산할 때 쓰는 입고 소요 기간 (IC-20 B, CM-51 A)', ex=True),
  _p('REORDER_LEAD_DAYS_SUPPLY', '리오더 입고 기간 (사은품·운영자재)', 'Reorder Inbound Window (Freebie, Supply)', '7', 'DAY', ['INV_FREEBIE_STOCK', 'INV_SUPPLY_STOCK'], 'IC-49 C, IC-390 A', ex=True),
  _p('LOW_REMAINING_DISPLAY_QTY', '잔여 수량 표시 기준', 'Low Remaining Display Quantity', '5', 'PIECE', ['INV_STOCK'], '5-4 A', 'SKU 판매 가능 합계가 1 이상이고 이 수량 이하이면 상품 상세에 잔여 수량을 보인다 (구현 IM-41 A, CM-51 A)', ex=True),
  _p('RESTOCK_NOTIFY_MIN_QTY', '재입고 알림 기준 수량', 'Restock Notification Min Quantity', '3', 'PIECE', ['INV_STOCK'], '5-5 B', '재입고 알림을 보내는 기준 수량. 재입고 알림은 후속 차수 (5-5 B, CM-51 A)', ex=True),
  _p('STOCKTAKE_APPROVAL_QTY', '실사 조정 승인 기준 수량', 'Stocktake Approval Threshold', '10', 'PIECE', ['INV_STOCK_LEDGER'], '7-7 A, IC-111 A', '원장에 넣을 때 적용 승인 기준 수량으로 복사. 값은 구현 IM-97 A 설정값 [예] (CM-40 A)', ex=True),
  _p('DAILY_CLOSING_TIME', '재고 마감 시각', 'Daily Stock Closing Time', '00:00', 'TIME_OF_DAY', ['INV_RECONCILIATION_RUN', 'INV_STOCK_SNAPSHOT'], '8-1 A', '재고 일 마감과 일 스냅샷의 기준 시각. 일 스냅샷은 2차 (8-1 A, CM-51 A)', ex=True),
  _p('INSPECTION_BACKLOG_DAYS', '검수 대기 적체 일수', 'Inspection Backlog Days', '3', 'DAY', ['INV_STOCK_EXCEPTION'], '8-8 B, CM-29 A, CM-49 A', '입고 뒤 이 일수가 지나도 검수가 끝나지 않으면 검수 대기 적체 감시 신호를 올린다. 감시 신호는 2차 (8-8 B, CM-49 A, IC-540 A)'),
  _p('STALE_HOLD_DAYS', '오래된 보류 일수', 'Stale Hold Days', '30', 'DAY', ['INV_STOCK_HOLD'], 'IC-56 A, CM-29 A, CM-58 A', '해제 예정일이 없는 보류 건'),
  _p('RESTOCK_DEMAND_COUNT', '재입고 수요 신호 기준 신청 수', 'Restock Demand Request Count', '30', 'COUNT', ['INV_STOCK_EXCEPTION'], '8-8 B, CM-29 A, CM-49 A', '품절 SKU의 재입고 알림 신청이 이 수 이상이면 재입고 수요 감시 신호를 올린다. 감시 신호는 2차 (8-8 B, CM-49 A, IC-540 A)'),
  _p('INBOUND_WAIT_DUE_DAYS', '입고 차수 배정 대기 기한', 'Inbound Plan Wait Due Days', '14', 'DAY', ['INV_STOCK_COMMITMENT'], 'IC-180 A', '입고 예정 차수 배정을 기다리는 재고 확보의 대기 기한 일수 (IC-180 A, CM-51 A)', ex=True),
  _p('TRANSFER_ARRIVAL_DUE_HOURS', '창고 이동 도착 확인 기한', 'Warehouse Transfer Arrival Due Hours', '48', 'HOUR', ['INV_INBOUND_PLAN'], 'IC-438 B', '출발 일시 + 이 값. 값은 구현 IM-289 A 설정값 [예] (CM-40 A)', ex=True),
  _p('INBOUND_MOVE_CONSENT_DUE', '입고 차수 이동 동의 응답 기한', 'Inbound Plan Move Consent Due', '3', 'DAY', ['INV_STOCK_COMMITMENT_EVENT'], 'IC-293 A, CM-58 A', '입고 차수 이동은 2차', ph='2차'),
  _p('CORPORATE_TAX_FILING_DUE', '12월 결산 법인세 신고기한', 'Corporate Tax Filing Due', '04-30', None, ['INV_STOCK_LEDGER'], 'IC-291 A, CM-52 A', '월-일. 원장 보관 기산. 외부감사 법인의 신고기한 연장 1개월(법인세법 60조 7항)까지 넣은 가장 늦은 기한이라 연장하지 않은 해에도 한 달 더 보관한다 [확인 필요: 세무]', ex=True, ty='TEXT'),
 ]),
]
# CM-51 A (2026-12-13): 결제 말고 구현이 쓰는 제안값 [예]를 지금 값으로 확정한다. 결제 14개는 PG 계약을 확인할 때까지 [예]로 둔다.
_CM51 = {'ORDER_POLICY', 'DELIVERY_POLICY', 'STOCK_POLICY'}
POLICY_GROUPS = [(g[:4] + ([(r[:4] + (False,) + r[5:10] + (r[10] + ', CM-51 A',) + ((r[11].replace(' [예]', '') + ('' if 'CM-51 A' in r[11] else ' (CM-51 A로 확정)')).strip(),) + r[12:]) if r[4] else r for r in g[4]],) + g[5:])
                 if g[0] in _CM51 else g for g in POLICY_GROUPS]
# CM-54 A·CM-55 A (2026-12-13): 결제 [예] 14개(구현 설정값 13개와 복원 적립금 유예 기한)도 지금 값으로 확정한다. 외부 계약 확인은 하지 않기로 한 사용자 결정에 따름.
def _cm54(r):
    n = 'CM-55 A' if r[0] == 'POINT_RESTORE_GRACE_DAYS' else 'CM-54 A'
    return r[:4] + (False,) + r[5:10] + (r[10] + ', ' + n,) + ((r[11].replace(' [예]', '') + ('' if n in r[11] else f' ({n}로 확정)')).strip(),) + r[12:]
POLICY_GROUPS = [(g[:4] + ([_cm54(r) if r[4] else r for r in g[4]],) + g[5:]) if g[0] == 'PAYMENT_POLICY' else g for g in POLICY_GROUPS]
assert not any(r[4] for g in POLICY_GROUPS for r in g[4]), '[예]가 남음'
# CM-56 A (2026-12-16): 1차 정책값의 허용 최소·최대와 화면 수정 금지(IM-571 B). 범위는 최소·최대 칸에, 수정 금지는 설명 끝에 적는다
import os as _pro, sys as _prs; _prs.path.insert(0, _pro.path.join(_pro.path.dirname(_pro.path.abspath(__file__)), '..', 'util')); import policy_range as _PR  # 허용 범위 (공통코드 CM-56 A, 구현 IM-571 B)
def _cm56(gc, r):
    mn, mx = _PR.rng(gc, r[0])
    if not mn: mn, mx = r[7], r[8]
    d = r[11].rstrip() + ('' if not r[11].strip() or r[11].rstrip().endswith(('.', ')')) else '.') + (_PR.note(gc, r[0], known=True))
    return r[:7] + (mn, mx) + r[9:11] + (d.strip(),) + r[12:]
for _gc, *_x in POLICY_GROUPS: _PR.apply(_gc, _x[3], 11)  # 키 이름 검사
POLICY_GROUPS = [g[:4] + ([_cm56(g[0], r) for r in g[4]],) + g[5:] for g in POLICY_GROUPS]


CODE_PHASE = {}
CONFIRMED_GROUPS = set()
CONFIRMED_TABLES = set()

CONFIRM = [
 ('정책값 [미정] [닫힘]', '2026-12-13 닫음 (확인 목록 1차 잔여 정리, 상품 PC-350 경위): 끝난 내용이라 닫음. 원래 내용: 값을 정하지 않은 정책도 행을 만들고 `ATTR1_VAL`을 비웠다(CM-26 A). 1차에 쓰는 [미정]은 2026-12-13 CM-41~CM-50으로 모두 정했고, 남은 [미정]은 2차에 쓰는 값이다. 그룹별 개수는 공통코드 PDF 3장 머리에 있다.', '`ORDER_POLICY`, `PAYMENT_POLICY`, `DELIVERY_POLICY`, `STOCK_POLICY`'),
 ('정책값 [예] [닫힘]', '2026-12-13 닫음 (확인 목록 1차 잔여 정리, 상품 PC-350 경위): 끝난 내용이라 닫음. 원래 내용: 원본에 예시로만 나온 값(재고 30일·7일·5개·3개·0시·14일·3월 31일, 주문 무료배송 5만 원, 결제 적립금 복원 30일)은 값 칸에 넣고 [예]로 표시했다. 구현이 쓰는 설정값(주문 1개, 결제 13개)도 같은 [예]로 넣었다(CM-34 A). 키가 없던 주문 설정값 3개는 키를 새로 만들어 같은 [예]로 넣었다(CM-36 A, CM-37 A). 2026-12-13 CM-51 A로 결제 말고 모두 지금 값으로 확정했고, 같은 날 결제 14개도 CM-54 A·CM-55 A로 확정해 공통코드 정책 그룹에 [예]가 남지 않는다.', '정책 그룹'),
 ('업무 테이블 이름 대소문자 [닫힘]', '2026-12-13 닫음 (확인 목록 1차 잔여 정리, 상품 PC-350 경위): 끝난 내용이라 닫음. 원래 내용: `TABLE_NM`·`COLUMN_NM`은 일반 정렬(`utf8mb4_0900_ai_ci`)이라 대소문자를 가리지 않는다. 물리명은 모두 대문자라 UK에 문제가 없다(MY-14 A `lower_case_table_names = 0`).', '`SYS_CODE_GROUP_COLUMN`'),
]

PHASE = {'SYS_CODE_GROUP': '1차', 'SYS_CODE': '1차', 'SYS_CODE_GROUP_COLUMN': '1차'}  # CM-24 B
PHASE_COL = {}
