# 생산·소싱(공급·정산 묶음, 접두어 SCM_) 테이블·컬럼 정의 (제안, 확정 전). 협력사, 자재 명세·원가 기획, 발주, 입고 연결·검품, 외화·수입, 확정 매입 단가, 협력사 대금, 공정·품질·시즌 (모두 4차, 차수-2 A).
# 근거: 생산·소싱 컬럼 검토 WC-201~WC-265 (2026-12-12, WC-258~WC-265는 법령 대조), WC-268 (2026-12-13 지급 승인). 질문 원문은 sou/orig/*.md. 테이블 이름은 모두 후보다 (WC-252 A).
# 같은 묶음의 창고(wms/)·정산(stl/)과 이름이 겹치지 않게 본체만 쓴다. 재고 입고 예정·상품 마스터·외부 업체·관리자는 FK, 재고 원장 행은 값 참조.
# 컬럼: (물리명, 한글 논리명, 영문 논리명, 타입, NULL(N=NOT NULL, Y=허용), 기본값, 제약, 설명)
# 테이블의 cols는 [(컬럼 그룹 이름, [컬럼...]), ...] 순서 그대로가 규칙 8 순서다 (8-C A: 그룹도 중요도 순).
ID = 'BIGINT'
YN = 'CHAR(1)'
TS = 'DATETIME(6)'
WON = 'DECIMAL(15,0)'
UNIT = 'DECIMAL(18,4)'
QTY = 'DECIMAL(12,4)'
P = 'SCM_'

def yn(p, ko, en, d, desc, ck='CK (Y/N)'):
    return (p, ko, en, YN, 'N', f"'{d}'", ck, desc)
def fk(p, ko, en, target, null='N', extra='', desc=''):
    return (p, ko, en, ID, null, '', f'FK → `{target}`' + (', ' + extra if extra else ''), desc)
def ref(p, ko, en, null='Y', desc='', extra=''):
    return (p, ko, en, ID, null, '', '값 참조 (FK 없음)' + (', ' + extra if extra else ''), desc)
def cd(p, ko, en, null='N', desc='', n=30, ck='CK (값 목록)', d=''):
    return (p, ko, en, f'VARCHAR({n})', null, d, ck, desc)
def ts(p, ko, en, desc, null='Y', ck=''):
    return (p, ko, en, TS, null, '', ck, desc)
def dt(p, ko, en, desc, null='Y', ck=''):
    return (p, ko, en, 'DATE', null, '', ck, desc)
def won(p, ko, en, desc, null='N', ck='', d='0'):
    return (p, ko, en, WON, null, d if null == 'N' else '', ck, desc)
def won0(p, ko, en, desc, null='N'):
    return won(p, ko, en, desc, null, 'CK (0 이상)')
def fx(p, ko, en, desc, null='N', ck=''):
    return (p, ko, en, UNIT, null, '0' if null == 'N' else '', ck, desc)
def qty(p, ko, en, desc, null='N', ck='CK (0 이상)'):
    return (p, ko, en, QTY, null, '0' if null == 'N' else '', ck, desc)
def cnt(p, ko, en, desc, null='N'):
    return (p, ko, en, 'INT', null, '0' if null == 'N' else '', 'CK (0 이상)', desc)
def txt(p, ko, en, n, desc, null='Y'):
    return (p, ko, en, f'VARCHAR({n})', null, '', '', desc)
def js(p, ko, en, desc, null='Y'):
    return (p, ko, en, 'JSON', null, '', '', desc)
def adm(p, ko, en, desc, null='Y'):
    return fk(p, ko, en, 'SYS_ADMIN_USER', null, desc=desc)
def cur(p='CURRENCY_CD', ko='통화 코드', en='Currency Code', desc='', null='N'):
    return (p, ko, en, 'CHAR(3)', null, '', 'CK (값 목록)', desc or 'ISO 4217 3자리. 공통코드 `CURRENCY` (WC-230 A).')
def rate(p, ko, en, desc, null='Y'):
    return (p, ko, en, UNIT, null, '', 'CK (0 초과)', desc)
def rowver():
    return ('ROW_VER', '행 버전', 'Row Version', 'INT', 'N', '0', 'CK (0 이상)', '관리자 화면 저장 때 1 올리고 `WHERE ROW_VER = ?`로 동시 수정을 막는다. 배치 UPDATE는 올리지 않는다.')

_SUP = '`SCM_SUPPLIER`(PK = 외부 업체 ID)'
_ADM = '관리자는 지우지 않으므로 FK.'
_BOOK = '결산 확정 일시 + 정산 정책값 `LEDGER_RETENTION_PERIOD`(120개월, 장부, 상법 33조, WC-257 A)'
_DOC = '거래 종료 + 정책값 `TRADE_DOCUMENT_RETENTION_DOMESTIC`(60개월) 또는 해외 협력사 `TRADE_DOCUMENT_RETENTION_OVERSEAS`(84개월, 역외거래 국세기본법 85조의3 2항) (WC-257 A, WC-264 A)'
_OPS = '정책값 `OPERATION_RECORD_RETENTION`(36개월) (WC-257 A)'
_MST = '논리 삭제 뒤 1년 (선행 4). 다른 행이 가리키면 지우지 않는다'
_UNIT_EX = '소수 4자리라 원화 `_AMT` 타입의 예외다 (정산 WC-45 A와 같음).'
_ONE = '정확히 하나만 채운다 (CHECK).'
T = []
def table(**kw):
    kw['t'] = P + kw['t']
    kw.setdefault('idx', []); kw.setdefault('check', []); kw.setdefault('pii', False); kw.setdefault('ldel', False)
    T.append(kw)
def _item(kinds='원단·부자재', null='Y'):  # 자재 칸 2개 (WC-209 A, WC-210 A)
    return [cd('MATERIAL_TYPE_CD', '자재 구분 코드', 'Material Type Code', n=20, ck='CK (값 목록), CK (테이블 수준)', desc='원단이면 원단 ID, 부자재면 자재 ID만 채운다 (CHECK).'),
            fk('FABRIC_ID', '원단 식별 번호', 'Fabric Identifier', 'PRD_FABRIC', 'Y', desc='상품 원단 마스터 (상품 24 D). 원단 단가·공급처는 SCM이 같은 ID로 둔다.'),
            fk('MATERIAL_ID', '부자재 식별 번호', 'Material Identifier', P + 'MATERIAL', 'Y')]
_CK_ITEM = '`(MATERIAL_TYPE_CD = \'FABRIC\' AND FABRIC_ID IS NOT NULL AND MATERIAL_ID IS NULL) OR (MATERIAL_TYPE_CD = \'TRIM\' AND MATERIAL_ID IS NOT NULL AND FABRIC_ID IS NULL)` (자재 칸 하나)'

# =========================================================== 1. 협력사 상세
table(t='SUPPLIER', ko='생산 협력사 상세 (외부 업체와 1:1)', en='Production Supplier Detail',
 desc='외부 업체 `SYS_EXTERNAL_VENDOR` 1행에 생산 업무 칸만 1:1로 붙인다 (WC-202 A). 업체 코드·이름·사업자등록번호·계약 기간·담당 관리자는 외부 업체 행에 있다. 외부 업체 유형은 생산 협력사 `PRODUCTION_SUPPLIER`이고 역할은 이 행의 Y/N 4개다 (WC-203 A). '
      '예: 한빛어패럴(중소기업, 봉제 Y, KRW, 월말 마감 후 30일), 사이공가먼트(해외, 완사입 Y, USD, 선급 30%).',
 basis='선행 13-6, WC-202 A~WC-206 A, WC-221 A, WC-229 A, WC-244 A, WC-257 A, WC-258 A, WC-263 A', pk='공유 PK `EXTERNAL_VENDOR_ID` (외부 업체와 1:1, 규칙 5 예외)',
 delete='외부 업체 행이 논리 삭제되면 함께 논리 삭제 표시 없이 남긴다(외부 업체 행이 삭제 표시를 가짐). 담당자 연락처는 거래 종료 + 1년 뒤 NULL (WC-257 A)', part='없음',
 keep='외부 업체 행을 따름. 담당자 연락처 JSON은 거래 종료 + 정책값 `SUPPLIER_CONTACT_RETENTION`(12개월) 뒤 NULL', pii=True,
 cols=[
 ('식별', [
  fk('EXTERNAL_VENDOR_ID', '외부 업체 식별 번호', 'External Vendor Identifier', 'SYS_EXTERNAL_VENDOR', extra='PK', desc='PK. 외부 업체 유형이 생산 협력사 `PRODUCTION_SUPPLIER`인 행만 (앱 검사 + 매일 검증, WC-203 A, 시스템 SY-66 A).'),
 ]),
 ('역할', [
  yn('SEWING_ROLE_YN', '봉제 역할 여부', 'Sewing Role', 'N', '임가공(CMT) 봉제 공장 (WC-203 A).'),
  yn('FABRIC_ROLE_YN', '원단 공급 역할 여부', 'Fabric Supply Role', 'N', '원단을 판다 (WC-203 A).'),
  yn('TRIM_ROLE_YN', '부자재 공급 역할 여부', 'Trim Supply Role', 'N', '지퍼·단추·라벨 등을 판다. 사은품·운영자재 공급처도 이 역할로 본다 (WC-207 A).'),
  yn('FULL_PACKAGE_ROLE_YN', '완사입 역할 여부', 'Full Package Role', 'N', '원단까지 조달해 완제품을 판다 (FOB·ODM) (WC-203 A). 네 역할 중 하나 이상 Y (CHECK).', ck='CK (Y/N), CK (테이블 수준)'),
 ]),
 ('거래 조건', [
  txt('PRODUCTION_COUNTRY_CD', '생산 국가 코드', 'Production Country Code', 2, '공통코드 `COUNTRY` (ISO 3166-1 alpha-2, 상품 제조국과 같은 그룹, CHECK 없음). 발주 제조국의 기본값 (WC-235 A).', null='N'),
  cur('TRADE_CURRENCY_CD', '거래 통화 코드', 'Trade Currency Code', '발주 통화의 기본값 (WC-204 A).'),
  cd('PAYMENT_TERM_CD', '결제 조건 코드', 'Payment Term Code', n=20, desc='월말 마감·선적 기준·입고 기준·선급과 잔금 (WC-204 A). 발주가 복사한다.'),
  cnt('PAYMENT_DAY_CNT', '지급 일수', 'Payment Day Count', '결제 조건의 기준일 뒤 지급까지 일수. 예: 월말 마감 후 30.'),
  ('PREPAYMENT_RT', '선급 비율', 'Prepayment Rate', 'DECIMAL(4,1)', 'N', '0', 'CK (0~100)', '선급과 잔금 조건이면 0 초과 (WC-242 A). 퍼센트 숫자 (CM-31 A).'),
  cd('INCOTERMS_CD', '기본 인도 조건 코드', 'Default Delivery Term Code', n=20, desc='FOB·CIF·DDP·국내 납품. 매입 확정 시점이 이 값으로 갈린다 (WC-204 A, WC-240 A).'),
  cd('DEFAULT_PRODUCTION_METHOD_CD', '기본 생산 방식 코드', 'Default Production Method Code', n=20, desc='발주 생산 방식의 기본값 (WC-208 A).'),
  txt('REPRESENTATIVE_NM', '대표자 이름', 'Representative Name', 34, '발주서 서면 기재와 하도급 서명 당사자 확인용. 법인 대표자로 공개 정보다.'),
  yn('TAX_INVOICE_DAY_AGREED_YN', '세금계산서 발행일 약정 여부', 'Tax Invoice Day Agreed', 'N', '월 1회 이상 세금계산서 발행일을 정했으면 Y. 하도급 지급 기한의 기산이 그 날이 된다 (하도급법 13조 1항, WC-263 A).'),
  ('TAX_INVOICE_AGREED_DAY_NO', '약정 세금계산서 발행일', 'Agreed Tax Invoice Day Number', 'INT', 'Y', '', 'CK (1~31 또는 99), CK (테이블 수준)', '매월 며칠. 99 = 말일. 약정 여부 Y면 필수 (CHECK, WC-263 A).'),
 ]),
 ('하도급 판정', [
  cd('COMPANY_SIZE_CD', '기업 규모 구분 코드', 'Company Size Code', n=20, desc='중소·중견·대기업·해외. 국내 중소기업이면 하도급법 수급사업자다 (하도급법 2조 3항, WC-258 A).'),
  dt('COMPANY_SIZE_CONFIRMED_DT', '기업 규모 확인 일자', 'Company Size Confirmed Date', '매년 확인한다. 정책값 `COMPANY_SIZE_CONFIRM_CYCLE`(12개월)이 지나면 매일 검증이 알린다 (WC-258 A).'),
  won('PRIOR_YEAR_REVENUE_AMT', '직전 사업연도 매출액', 'Prior Year Revenue Amount', '중견기업 수급사업자 판정(하도급법 13조 11항)에 쓴다. 모르면 NULL.', null='Y'),
 ]),
 ('리드타임·최소 생산 단위', [
  cnt('AGREED_LEAD_DAY_CNT', '약정 리드타임 일수', 'Agreed Lead Day Count', '협상한 발주 확정 → 첫 도착 일수. 실제 리드타임은 조회로 계산한다 (WC-229 A).', null='Y'),
  cnt('DEFAULT_MOQ_PER_COLOR_QTY', '기본 컬러당 최소 생산 수량', 'Default MOQ per Color', '계획·발주 수량이 이보다 작으면 앱 경고만 (WC-221 A).', null='Y'),
  cnt('DEFAULT_MOQ_PER_ORDER_QTY', '기본 발주당 최소 생산 수량', 'Default MOQ per Order', 'WC-221 A.', null='Y'),
 ]),
 ('거래 상태·평가', [
  cd('TRADE_STATUS_CD', '거래 상태 코드', 'Trade Status Code', n=20, d="'REVIEWING'", desc='신규 검토 → 거래 중 → 신규 발주 보류·거래 종료. 발주 확정은 거래 중일 때만 (앱 검사). 상태 변경은 `SYS_STATUS_HIST` (WC-206 A).'),
  ts('TRADE_STATUS_CHANGED_AT', '거래 상태 변경 일시', 'Trade Status Changed At', ''),
  dt('TRADE_END_DT', '거래 종료 일자', 'Trade End Date', '거래 종료면 필수 (CHECK). 담당자 연락처 보유 기산이다.', ck='CK (테이블 수준)'),
  cd('EVALUATION_GRADE_CD', '평가 등급 코드', 'Evaluation Grade Code', 'Y', n=10, desc='A·B·C·D. 근거 지표(불량률·납기 준수율)는 발주·검품에서 조회로 계산 (WC-206 A).'),
  dt('EVALUATED_DT', '평가 일자', 'Evaluated Date', '등급과 함께 NULL·NOT NULL (CHECK).', ck='CK (테이블 수준)'),
 ]),
 ('담당자 연락처', [
  ('CONTACT_JSON_ENC', '협력사 담당자 연락처 암호문', 'Supplier Contact JSON Encrypted', 'VARBINARY(3000)', 'Y', '', '',
   '담당자 여러 명의 이름·역할·휴대폰·이메일 JSON을 통째로 AES-256-GCM (선행 5, WC-205 A). 검색·발송 대상으로 쓰지 않는다 (WC-256 A). 가림 해제 조회는 권한 `PII_UNMASK` (WC-254 A).'),
 ]),
 ('관리', [rowver()]),
 ],
 idx=[],
 check=['`SEWING_ROLE_YN = \'Y\' OR FABRIC_ROLE_YN = \'Y\' OR TRIM_ROLE_YN = \'Y\' OR FULL_PACKAGE_ROLE_YN = \'Y\'` (역할 하나 이상, WC-203 A)',
        '`TAX_INVOICE_DAY_AGREED_YN = \'N\' OR TAX_INVOICE_AGREED_DAY_NO IS NOT NULL` (약정일 필수, WC-263 A)',
        '`TRADE_STATUS_CD <> \'TERMINATED\' OR TRADE_END_DT IS NOT NULL` (WC-206 A)',
        '`(EVALUATION_GRADE_CD IS NULL) = (EVALUATED_DT IS NULL)`',
        '`PAYMENT_TERM_CD <> \'PREPAID_BALANCE\' OR PREPAYMENT_RT > 0` (WC-242 A)'])

# =========================================================== 2. 부자재 마스터
table(t='MATERIAL', ko='부자재 마스터', en='Trim Material Master',
 desc='지퍼·단추·라벨·심지·실 같은 부자재 (WC-209 A). 원단은 상품 원단 마스터 `PRD_FABRIC`을 쓴다. 예: TR00012 YKK 5호 메탈 지퍼 블랙, 단위 EA.',
 basis='WC-209 A, WC-210 A', pk='대리 PK `MATERIAL_ID` `AUTO_INCREMENT`', delete='논리 삭제 (선행 4)', part='없음', keep=_MST, ldel=True,
 cols=[
 ('식별', [
  ('MATERIAL_ID', '부자재 고유 식별 번호', 'Material Unique Identifier', ID, 'N', '', 'PK', ''),
  ('MATERIAL_CD', '부자재 코드', 'Material Code', 'VARCHAR(10)', 'N', '', 'UK, CK (형식)', '`TR` + 5자리 숫자. 재사용 금지 (선행 4).'),
  cd('MATERIAL_KIND_CD', '부자재 종류 코드', 'Material Kind Code', n=20, desc=''),
  txt('MATERIAL_NM', '부자재 이름', 'Material Name', 34, '', null='N'),
  txt('SPEC_DESC', '규격 설명', 'Specification Description', 67, '예: 5호, 60cm, 오픈형.'),
  txt('COLOR_DESC', '색상 설명', 'Color Description', 34, '부자재 색. 표준 컬러와 맞추지 않는다.'),
  cd('STOCK_UNIT_CD', '재고 단위 코드', 'Stock Unit Code', n=10, desc='EA·M·YD·KG·SET.'),
 ]),
 ('공급', [fk('DEFAULT_SUPPLIER_VENDOR_ID', '기본 공급 협력사 식별 번호', 'Default Supplier Vendor Identifier', P + 'SUPPLIER', 'Y', desc='단가 행의 기본 공급처와 같아야 한다 (매일 검증).')]),
 ('사용', [yn('USE_YN', '사용 여부', 'Use', 'Y', 'N이면 새 자재 명세·발주에 쓰지 않는다. 기존 행은 그대로.'), rowver()]),
 ],
 idx=['UK `UK_SCM_MATERIAL_MATERIAL_CD` (`MATERIAL_CD`)', 'IX `IX_SCM_MATERIAL_DEFAULT_SUPPLIER_VENDOR_ID` (`DEFAULT_SUPPLIER_VENDOR_ID`, FK)'],
 check=['`MATERIAL_CD REGEXP \'^TR[0-9]{5}$\'`'])

# =========================================================== 3. 스타일 자재 명세
table(t='STYLE_BOM', ko='스타일 자재 명세 (BOM)', en='Style Bill of Materials',
 desc='스타일 컬러 × 자재 1행: 1장당 평균 소요량, 지급 구분(본사·협력사), 기준 단가 (WC-209 A). 임가공 발주의 사급 자재 목록과 자재 발주량을 계산한다. 사이즈별 차이는 평균으로 둔다. '
      '예: 코트 블랙 — 울 원단 1.8m(본사 지급), 안감 1.5m(협력사 조달), 단추 4EA(본사 지급).',
 basis='WC-209 A, WC-211 A, WC-212 A, WC-259 A', pk='대리 PK `STYLE_BOM_ID` `AUTO_INCREMENT`. 업무 키는 함수 UK', delete='논리 삭제 (선행 4). 발주가 이미 쓴 값은 발주 사본에 남는다', part='없음', keep=_MST, ldel=True,
 cols=[
 ('식별', [
  ('STYLE_BOM_ID', '스타일 자재 명세 고유 식별 번호', 'Style BOM Unique Identifier', ID, 'N', '', 'PK', ''),
  fk('STYLE_ID', '스타일 식별 번호', 'Style Identifier', 'PRD_STYLE', desc='스타일 컬러의 스타일 (같은 스타일인지 앱 검사 + 매일 검증).'),
  fk('STYLE_COLOR_ID', '스타일 컬러 식별 번호', 'Style Color Identifier', 'PRD_STYLE_COLOR', desc='컬러마다 부자재가 다를 수 있어 컬러 단위 (WC-209 A).'),
 ] + _item()),
 ('소요·지급', [
  txt('USAGE_PART_DESC', '사용 부위', 'Usage Part Description', 34, '겉감·안감·앞단추 등. 같은 자재를 두 부위에 쓰면 행이 둘.', null='N'),
  qty('CONSUMPTION_QTY', '1장당 소요량', 'Consumption Quantity per Piece', '평균 소요량(로스 포함). 예: 1.8000.', ck='CK (0 초과)'),
  cd('STOCK_UNIT_CD', '단위 코드', 'Unit Code', n=10, desc='부자재 마스터 단위 또는 원단은 M·YD.'),
  cd('SUPPLY_SIDE_CD', '지급 구분 코드', 'Supply Side Code', n=20, desc='본사 지급이면 발주서 사급 원재료 목록과 자재 원장 공장 지급에 들어간다 (WC-259 A).'),
  ('STANDARD_UNIT_PRICE_AMT', '기준 단가 (원화)', 'Standard Unit Price KRW', UNIT, 'Y', '', 'CK (0 이상)', '원가 기획용. 자재 공급 단가 기본 행에서 복사, 원화 환산 (WC-212 A). ' + _UNIT_EX),
  ('SORT_SN', '정렬 순서', 'Sort Sequence Number', 'INT', 'N', '10', 'CK (0 이상)', ''),
  rowver(),
 ]),
 ],
 idx=['UK `UK_SCM_STYLE_BOM_ITEM` ((`STYLE_COLOR_ID`), (`MATERIAL_TYPE_CD`), (COALESCE(`FABRIC_ID`, 0)), (COALESCE(`MATERIAL_ID`, 0)), (`USAGE_PART_DESC`), ((CASE WHEN `DELETED_AT` IS NULL THEN 1 END))) (삭제되지 않은 행끼리만)',
      'IX `IX_SCM_STYLE_BOM_STYLE_ID` (`STYLE_ID`, FK)', 'IX `IX_SCM_STYLE_BOM_FABRIC_ID` (`FABRIC_ID`, FK)', 'IX `IX_SCM_STYLE_BOM_MATERIAL_ID` (`MATERIAL_ID`, FK)'],
 check=[_CK_ITEM])

# =========================================================== 4. 자재 공급 단가
table(t='MATERIAL_PRICE', ko='자재 공급 단가', en='Material Supply Price',
 desc='자재(원단·부자재) × 협력사 × 적용 시작일 1행 (WC-210 A). 자재 발주가 기본 단가를 읽는다. 예: 울 원단 FB0012 — 대성텍스타일 m당 18,500원(2026-09-01~), 19,200원(2027-03-01~).',
 basis='상품 24 D, WC-210 A', pk='대리 PK `MATERIAL_PRICE_ID` `AUTO_INCREMENT`. 업무 키는 함수 UK', delete='논리 삭제 (선행 4)', part='없음', keep=_MST, ldel=True,
 cols=[
 ('식별', [('MATERIAL_PRICE_ID', '자재 공급 단가 고유 식별 번호', 'Material Price Unique Identifier', ID, 'N', '', 'PK', '')] + _item() + [
  fk('SUPPLIER_VENDOR_ID', '공급 협력사 식별 번호', 'Supplier Vendor Identifier', P + 'SUPPLIER', desc='원단·부자재 공급 역할 Y인 협력사 (앱 검사).'),
  dt('APPLY_START_DT', '적용 시작 일자', 'Apply Start Date', '', null='N'),
  dt('APPLY_END_DT', '적용 종료 일자', 'Apply End Date', '비우면 다음 행 시작 전날까지. 같은 자재·협력사의 기간 겹침은 앱 검사.', ck='CK (테이블 수준)'),
 ]),
 ('단가', [
  cur(desc='협력사 거래 통화가 기본.'),
  fx('UNIT_PRICE_AMT', '단가', 'Unit Price Amount', '통화 단위 금액. 외화는 소수 4자리 (선행 3).', ck='CK (0 이상)'),
  cd('STOCK_UNIT_CD', '단위 코드', 'Unit Code', n=10, desc=''),
  qty('MIN_ORDER_QTY', '최소 주문량', 'Minimum Order Quantity', '', null='Y'),
  yn('DEFAULT_SUPPLIER_YN', '기본 공급처 여부', 'Default Supplier', 'N', '같은 자재에 기본 공급처는 기간마다 하나 (앱 검사).'),
  rowver(),
 ]),
 ],
 idx=['UK `UK_SCM_MATERIAL_PRICE_ITEM_START` ((`MATERIAL_TYPE_CD`), (COALESCE(`FABRIC_ID`, 0)), (COALESCE(`MATERIAL_ID`, 0)), (`SUPPLIER_VENDOR_ID`), (`APPLY_START_DT`), ((CASE WHEN `DELETED_AT` IS NULL THEN 1 END)))',
      'IX `IX_SCM_MATERIAL_PRICE_SUPPLIER_VENDOR_ID` (`SUPPLIER_VENDOR_ID`, FK)', 'IX `IX_SCM_MATERIAL_PRICE_FABRIC_ID` (`FABRIC_ID`, FK)', 'IX `IX_SCM_MATERIAL_PRICE_MATERIAL_ID` (`MATERIAL_ID`, FK)'],
 check=[_CK_ITEM, '`APPLY_END_DT IS NULL OR APPLY_START_DT <= APPLY_END_DT`'])

# =========================================================== 5. 자재 원장
table(t='MATERIAL_LEDGER', ko='자재 원장', en='Material Ledger',
 desc='원단·부자재의 보관처(본사 원단실·협력사 공장)별 증감 1건 = 1행 (WC-211 A). 자재 발주 입고, 공장 지급(보관처 이동 2행), 생산 사용, 잔량 반납, 손실, 실사 조정. 이미 넣은 행은 고치지 않고 반대 행으로 정정한다. '
      '예: 울 원단 500m 원단실 입고 → 한빛어패럴 지급(−500 원단실, +500 공장) → 코트 240장 사용 −432 → 남은 68m는 공장 보관.',
 basis='선행 4, WC-211 A, WC-236 A, WC-239 A, WC-248 A, WC-265 A', pk='대리 PK `MATERIAL_LEDGER_ID` `AUTO_INCREMENT`', delete='지우지 않고 반대 행으로 정정 (선행 4)', part='없음 (입고 원가·로트 판정이 FK로 가리킴, MY-7 A)', keep=_BOOK,
 cols=[
 ('식별', [
  ('MATERIAL_LEDGER_ID', '자재 원장 고유 식별 번호', 'Material Ledger Unique Identifier', ID, 'N', '', 'PK', ''),
  ('LEDGER_KEY_VAL', '원장 중복 방지 키', 'Ledger Idempotency Key', 'VARCHAR(100)', 'N', '', 'UK',
   '형식: `INBOUND:{발주 라인 ID}:{입고 순번}`, `SUPPLY:{지급 순번}:{FROM 또는 TO}`, `USE:{발주 ID}:{자재 명세 ID}`, `RETURN:{반납 순번}:{FROM 또는 TO}`, `LOSS:{순번}`, `STOCKTAKE:{실사 순번}`, `CORRECT:{원래 원장 ID}`.'),
  cd('MATERIAL_LEDGER_REASON_CD', '자재 원장 사유 코드', 'Material Ledger Reason Code', ck='CK (값 목록), CK (테이블 수준)', desc='WC-211 A (반영 해석).'),
 ] + _item(null='N') + [
  cd('STORAGE_TYPE_CD', '보관처 구분 코드', 'Storage Type Code', n=20, ck='CK (값 목록), CK (테이블 수준)', desc='본사 원단실이면 보관 협력사 NULL, 공장이면 필수 (CHECK).'),
  fk('STORAGE_VENDOR_ID', '보관 협력사 식별 번호', 'Storage Supplier Vendor Identifier', P + 'SUPPLIER', 'Y', desc='해외 공장으로 지급한 행은 관세 과세가격 가산의 근거다 (관세법 30조 1항 3호, WC-265 A).'),
 ]),
 ('수량·금액', [
  qty('CHANGE_QTY', '증감 수량', 'Change Quantity', '입고·지급 받음·반납 받음은 +, 사용·지급 보냄·손실은 − (CHECK). 정정 행은 원래 행의 반대 부호.', ck='CK (테이블 수준)'),
  cd('STOCK_UNIT_CD', '단위 코드', 'Unit Code', n=10, desc=''),
  txt('LOT_NO', '로트 번호', 'Lot Number', 30, '원단 염색 로트. 입고·지급 행에 적는다 (WC-248 A).'),
  ('UNIT_COST_AMT', '단위 원가 (원화)', 'Unit Cost KRW', UNIT, 'Y', '', 'CK (0 이상)', '입고 행은 입고 원가 확정 단가, 나머지는 보관처 이동평균 (반영 해석). 임가공 사급 자재 사용 원가(WC-236 A)의 근거. ' + _UNIT_EX),
  won('COST_AMT', '원가 금액', 'Cost Amount', '단위 원가 × 증감 수량, 원 단위 반올림. 수량과 같은 부호.', null='Y'),
 ]),
 ('원천', [
  fk('PURCHASE_ORDER_LINE_ID', '발주 라인 식별 번호', 'Purchase Order Line Identifier', P + 'PURCHASE_ORDER_LINE', 'Y', desc='입고 행은 자재 발주 라인, 생산 사용 행은 그 생산 발주의 라인 하나(첫 라인).'),
  fk('PURCHASE_ORDER_ID', '발주 식별 번호', 'Purchase Order Identifier', P + 'PURCHASE_ORDER', 'Y', desc='생산 사용·공장 지급 행이면 그 생산 발주 (CHECK).'),
  ts('OCCURRED_AT', '발생 일시', 'Occurred At', '', null='N'),
  dt('BUSINESS_DT', '업무 일자', 'Business Date', '원가 계산 달의 기준.', null='N'),
  fk('ORIGINAL_MATERIAL_LEDGER_ID', '원래 원장 식별 번호', 'Original Material Ledger Identifier', P + 'MATERIAL_LEDGER', 'Y', desc='정정 행이면 필수 (CHECK).'),
  txt('MEMO_CN', '메모', 'Memo', 334, '손실·실사 사유.'),
 ]),
 ],
 idx=['UK `UK_SCM_MATERIAL_LEDGER_LEDGER_KEY_VAL` (`LEDGER_KEY_VAL`)',
      'IX `IX_SCM_MATERIAL_LEDGER_ITEM_STORAGE` (`MATERIAL_TYPE_CD`, `FABRIC_ID`, `MATERIAL_ID`, `STORAGE_TYPE_CD`, `STORAGE_VENDOR_ID`, `OCCURRED_AT`) (현재고 재계산)',
      'IX `IX_SCM_MATERIAL_LEDGER_PURCHASE_ORDER_LINE_ID` (`PURCHASE_ORDER_LINE_ID`, FK)', 'IX `IX_SCM_MATERIAL_LEDGER_PURCHASE_ORDER_ID` (`PURCHASE_ORDER_ID`, FK)',
      'IX `IX_SCM_MATERIAL_LEDGER_STORAGE_VENDOR_ID` (`STORAGE_VENDOR_ID`, FK)', 'IX `IX_SCM_MATERIAL_LEDGER_ORIGINAL` (`ORIGINAL_MATERIAL_LEDGER_ID`, FK)',
      'IX `IX_SCM_MATERIAL_LEDGER_FABRIC_ID` (`FABRIC_ID`, FK)', 'IX `IX_SCM_MATERIAL_LEDGER_MATERIAL_ID` (`MATERIAL_ID`, FK)'],
 check=[_CK_ITEM,
        '`(STORAGE_TYPE_CD = \'COMPANY\') = (STORAGE_VENDOR_ID IS NULL)` (공장 보관이면 협력사 필수)',
        '`MATERIAL_LEDGER_REASON_CD = \'CORRECTION\' OR ((MATERIAL_LEDGER_REASON_CD IN (\'PURCHASE_INBOUND\', \'SUPPLY_IN\', \'REMAINDER_RETURN_IN\') AND CHANGE_QTY > 0) OR (MATERIAL_LEDGER_REASON_CD IN (\'SUPPLY_OUT\', \'PRODUCTION_USE\', \'REMAINDER_RETURN_OUT\', \'LOSS\') AND CHANGE_QTY < 0) OR (MATERIAL_LEDGER_REASON_CD = \'STOCKTAKE_ADJUST\' AND CHANGE_QTY <> 0))` (사유별 부호)',
        '`MATERIAL_LEDGER_REASON_CD <> \'CORRECTION\' OR ORIGINAL_MATERIAL_LEDGER_ID IS NOT NULL`',
        '`MATERIAL_LEDGER_REASON_CD <> \'PURCHASE_INBOUND\' OR PURCHASE_ORDER_LINE_ID IS NOT NULL`',
        '`MATERIAL_LEDGER_REASON_CD NOT IN (\'SUPPLY_IN\', \'SUPPLY_OUT\', \'PRODUCTION_USE\') OR PURCHASE_ORDER_ID IS NOT NULL`'])

# =========================================================== 6. 자재 현재고
table(t='MATERIAL_STOCK', ko='자재 현재고', en='Material Stock',
 desc='자재 × 보관처 1행. 자재 원장 합계의 캐시이고 원장과 같은 트랜잭션에서 고친다 (WC-211 A, 재고 수불과 같은 방식). 예: 울 원단 FB0012 — 원단실 0m, 한빛어패럴 68m.',
 basis='WC-211 A', pk='대리 PK `MATERIAL_STOCK_ID` `AUTO_INCREMENT`. 업무 키는 함수 UK', delete='수량 0이 1년 지나면 배치가 지운다 (반영 해석)', part='없음', keep='수량 0 상태로 1년',
 cols=[
 ('식별', [('MATERIAL_STOCK_ID', '자재 현재고 고유 식별 번호', 'Material Stock Unique Identifier', ID, 'N', '', 'PK', '')] + _item(null='N') + [
  cd('STORAGE_TYPE_CD', '보관처 구분 코드', 'Storage Type Code', n=20, ck='CK (값 목록), CK (테이블 수준)', desc='자재 원장과 같다.'),
  fk('STORAGE_VENDOR_ID', '보관 협력사 식별 번호', 'Storage Supplier Vendor Identifier', P + 'SUPPLIER', 'Y'),
 ]),
 ('수량', [
  qty('STOCK_QTY', '현재 수량', 'Stock Quantity', '원장 증감 합계 (매일 검증).'),
  cd('STOCK_UNIT_CD', '단위 코드', 'Unit Code', n=10, desc=''),
  ('AVERAGE_UNIT_COST_AMT', '이동평균 단위 원가 (원화)', 'Moving Average Unit Cost KRW', UNIT, 'Y', '', 'CK (0 이상)', '사용·지급 행의 단위 원가로 쓴다 (반영 해석). ' + _UNIT_EX),
  ts('LAST_LEDGER_AT', '마지막 원장 일시', 'Last Ledger At', ''),
  rowver(),
 ]),
 ],
 idx=['UK `UK_SCM_MATERIAL_STOCK_ITEM_STORAGE` ((`MATERIAL_TYPE_CD`), (COALESCE(`FABRIC_ID`, 0)), (COALESCE(`MATERIAL_ID`, 0)), (`STORAGE_TYPE_CD`), (COALESCE(`STORAGE_VENDOR_ID`, 0)))',
      'IX `IX_SCM_MATERIAL_STOCK_STORAGE_VENDOR_ID` (`STORAGE_VENDOR_ID`, FK)', 'IX `IX_SCM_MATERIAL_STOCK_FABRIC_ID` (`FABRIC_ID`, FK)', 'IX `IX_SCM_MATERIAL_STOCK_MATERIAL_ID` (`MATERIAL_ID`, FK)'],
 check=[_CK_ITEM, '`(STORAGE_TYPE_CD = \'COMPANY\') = (STORAGE_VENDOR_ID IS NULL)`'])

# =========================================================== 7. 목표 원가
table(t='STYLE_TARGET_COST', ko='스타일 목표 원가', en='Style Target Cost',
 desc='스타일 × 원가 버전 1행: 목표 판매가와 원가 구성 4항목 (WC-212 A). 발주 라인의 발주 원가 구성 사본, 입고 원가의 확정 원가와 같은 항목으로 비교한다. 예: 코트 v1 목표 95,000원 = 원단 32,000 + 부자재 8,000 + 공임 38,000 + 기타 17,000.',
 basis='상품 17 C, WC-212 A', pk='대리 PK `STYLE_TARGET_COST_ID` `AUTO_INCREMENT`', delete='지우지 않는다 (새 버전 행)', part='없음', keep=_DOC,
 cols=[
 ('식별', [
  ('STYLE_TARGET_COST_ID', '스타일 목표 원가 고유 식별 번호', 'Style Target Cost Unique Identifier', ID, 'N', '', 'PK', ''),
  fk('STYLE_ID', '스타일 식별 번호', 'Style Identifier', 'PRD_STYLE'),
  ('COST_VER_NO', '원가 버전 번호', 'Cost Version Number', 'INT', 'N', '1', 'CK (1 이상)', '같은 스타일 안에서 1부터 (UK).'),
 ]),
 ('목표', [
  won0('TARGET_SALE_PRICE_AMT', '목표 판매가', 'Target Sale Price Amount', '부가세 포함.'),
  won0('FABRIC_COST_AMT', '원단비', 'Fabric Cost Amount', ''),
  won0('TRIM_COST_AMT', '부자재비', 'Trim Cost Amount', ''),
  won0('LABOR_COST_AMT', '공임', 'Labor Cost Amount', ''),
  won0('OTHER_COST_AMT', '기타 원가', 'Other Cost Amount', '검품비·포장 등 예상 부대비.'),
  won('TARGET_COST_AMT', '목표 원가', 'Target Cost Amount', '네 항목 합계 (CHECK).', ck='CK (테이블 수준)'),
  ('TARGET_COST_RT', '목표 원가율', 'Target Cost Rate', 'DECIMAL(4,1)', 'Y', '', 'CK (0~100)', '목표 원가 ÷ (목표 판매가 ÷ 1.1) × 100. 퍼센트 숫자 (CM-31 A).'),
 ]),
 ('결재', [
  adm('APPROVED_ADMIN_USER_ID', '승인 관리자 식별 번호', 'Approved Administrator Identifier', '생산 결재 역할 (WC-254 A).'),
  ts('APPROVED_AT', '승인 일시', 'Approved At', '승인 관리자와 함께 NULL·NOT NULL (CHECK).', ck='CK (테이블 수준)'),
  txt('MEMO_CN', '메모', 'Memo', 334, ''),
 ]),
 ],
 idx=['UK `UK_SCM_STYLE_TARGET_COST_STYLE_VER` (`STYLE_ID`, `COST_VER_NO`)', 'IX `IX_SCM_STYLE_TARGET_COST_APPROVED_ADMIN_USER_ID` (`APPROVED_ADMIN_USER_ID`, FK)'],
 check=['`TARGET_COST_AMT = FABRIC_COST_AMT + TRIM_COST_AMT + LABOR_COST_AMT + OTHER_COST_AMT`', '`(APPROVED_ADMIN_USER_ID IS NULL) = (APPROVED_AT IS NULL)`'])

# =========================================================== 8. 세트 원가 배분
table(t='SET_COST_ALLOCATION', ko='세트 원가 배분', en='Set Cost Allocation',
 desc='세트 SKU × 구성 SKU × 적용 시작일 1행: 세트를 낱개로 풀 때 세트 원가를 나눌 비율 (WC-213 A, 상품 PC-105 A·PC-163 A). 상품 세트 구성 `PRD_SET_COMPONENT`(복합 PK 세트 SKU, 구성 SKU)와 행을 맞춘다(매일 검증). '
      '반올림 잔차는 그 세트의 구성 행 중 구성 SKU ID가 가장 작은 행에 준다(질문의 "순번 1"을 복합 PK에 맞춘 반영 해석). 예: 파자마 세트 30,000원 → 상의 60%, 하의 40%.',
 basis='상품 17 C·PC-105 A·PC-163 A, WC-213 A', pk='대리 PK `SET_COST_ALLOCATION_ID` `AUTO_INCREMENT`', delete='지우지 않는다 (새 적용 시작 행)', part='없음', keep=_BOOK,
 cols=[
 ('식별', [
  ('SET_COST_ALLOCATION_ID', '세트 원가 배분 고유 식별 번호', 'Set Cost Allocation Unique Identifier', ID, 'N', '', 'PK', ''),
  fk('SET_SKU_ID', '세트 SKU 식별 번호', 'Set SKU Identifier', 'PRD_SKU'),
  fk('COMPONENT_SKU_ID', '구성 SKU 식별 번호', 'Component SKU Identifier', 'PRD_SKU', desc='상품 세트 구성 행이 있어야 한다 (매일 검증).'),
  dt('APPLY_START_DT', '적용 시작 일자', 'Apply Start Date', '이 날 이후 풀기부터 적용.', null='N'),
 ]),
 ('배분', [
  ('ALLOCATION_RT', '배분 비율', 'Allocation Rate', 'DECIMAL(5,2)', 'N', '', 'CK (0 초과 100 이하)', '같은 세트·시작일 행의 합계 100 (앱 검사 + 매일 검증, WC-213 A).'),
  yn('REMAINDER_ABSORB_YN', '잔차 귀속 여부', 'Remainder Absorb', 'N', '같은 세트·시작일에 정확히 한 행 Y (매일 검증).'),
 ]),
 ],
 idx=['UK `UK_SCM_SET_COST_ALLOCATION_SET_COMPONENT_START` (`SET_SKU_ID`, `COMPONENT_SKU_ID`, `APPLY_START_DT`)', 'IX `IX_SCM_SET_COST_ALLOCATION_COMPONENT_SKU_ID` (`COMPONENT_SKU_ID`, FK)'],
 check=[])

# =========================================================== 9. 생산 계획
table(t='PRODUCTION_PLAN', ko='생산 계획 (생산 차수)', en='Production Plan',
 desc='스타일 × 생산 차수 1행: 계획 수량, 목표 입고일, 리오더 근거 (WC-215 A, WC-221 A). 한 차수를 여러 공장에 나눠 발주해도 이 행으로 묶는다. 같은 시즌 리오더는 같은 SKU다 (상품 23 C). '
      '예: 코트 1차 300장 → 한빛어패럴 240 + 사이공가먼트 60. 11월 재고 예외로 2차 200장.',
 basis='상품 23 C, WC-215 A, WC-221 A, WC-250 A', pk='대리 PK `PRODUCTION_PLAN_ID` `AUTO_INCREMENT`', delete='상태로 처리 (취소)', part='없음', keep=_DOC,
 cols=[
 ('식별', [
  ('PRODUCTION_PLAN_ID', '생산 계획 고유 식별 번호', 'Production Plan Unique Identifier', ID, 'N', '', 'PK', ''),
  fk('STYLE_ID', '스타일 식별 번호', 'Style Identifier', 'PRD_STYLE'),
  ('PRODUCTION_ROUND_NO', '생산 차수 번호', 'Production Round Number', 'INT', 'N', '1', 'CK (1 이상)', '스타일 안에서 1부터 (UK).'),
  fk('SEASON_ID', '시즌 식별 번호', 'Season Identifier', 'PRD_SEASON', desc='스타일 시즌 사본. 시즌 계획의 리오더 마감과 비교한다 (WC-250 A).'),
  cd('PRODUCTION_PLAN_STATUS_CD', '생산 계획 상태 코드', 'Production Plan Status Code', n=20, d="'DRAFT'", desc='작성 → 승인 → 발주 완료 → 종결, 또는 취소. 변경은 `SYS_STATUS_HIST`.'),
 ]),
 ('계획', [
  cnt('PLANNED_QTY', '계획 수량', 'Planned Quantity', '발주 수량 합계와 다르면 화면 경고.'),
  dt('TARGET_INBOUND_DT', '목표 입고 일자', 'Target Inbound Date', ''),
  yn('REORDER_YN', '리오더 여부', 'Reorder', 'N', '차수 2 이상이 보통 Y.'),
  js('REORDER_BASIS_EXCEPTION_JSON', '근거 재고 예외 ID 목록', 'Reorder Basis Stock Exception IDs', '재고 리오더 기준 도달 예외 ID (값 참조, WC-221 A, 재고 IC-3 A).'),
  txt('PLAN_REASON_DESC', '계획 사유', 'Plan Reason Description', 334, ''),
  yn('REORDER_DEADLINE_PASSED_YN', '리오더 마감 경과 여부', 'Reorder Deadline Passed', 'N', '만들 때 시즌 계획 리오더 요청 마감일이 지났으면 Y로 남기고 경고 (WC-250 A).'),
 ]),
 ('담당·결재', [
  adm('OWNER_ADMIN_USER_ID', '담당 관리자 식별 번호', 'Owner Administrator Identifier', '', null='N'),
  adm('APPROVED_ADMIN_USER_ID', '승인 관리자 식별 번호', 'Approved Administrator Identifier', '담당과 다른 관리자 (CHECK).'),
  ts('APPROVED_AT', '승인 일시', 'Approved At', '', ck='CK (테이블 수준)'),
  rowver(),
 ]),
 ],
 idx=['UK `UK_SCM_PRODUCTION_PLAN_STYLE_ROUND` (`STYLE_ID`, `PRODUCTION_ROUND_NO`)', 'IX `IX_SCM_PRODUCTION_PLAN_SEASON_ID` (`SEASON_ID`, FK)',
      'IX `IX_SCM_PRODUCTION_PLAN_OWNER_ADMIN_USER_ID` (`OWNER_ADMIN_USER_ID`, FK)', 'IX `IX_SCM_PRODUCTION_PLAN_APPROVED_ADMIN_USER_ID` (`APPROVED_ADMIN_USER_ID`, FK)'],
 check=['`(APPROVED_ADMIN_USER_ID IS NULL) = (APPROVED_AT IS NULL) AND (APPROVED_ADMIN_USER_ID IS NULL OR APPROVED_ADMIN_USER_ID <> OWNER_ADMIN_USER_ID)`',
        '`PRODUCTION_PLAN_STATUS_CD IN (\'DRAFT\', \'CANCELED\') OR APPROVED_AT IS NOT NULL` (승인 뒤 상태는 승인 필수)'])

# =========================================================== 10. 발주
_PROD = '생산 발주만 (CHECK).'
table(t='PURCHASE_ORDER', ko='발주', en='Purchase Order',
 desc='협력사에 내는 발주 1건 = 1행. 유형은 생산(스타일 1개, 생산 차수 1개)·자재(원단·부자재)·비판매 품목(사은품·운영자재) (WC-214 A, WC-220 A). '
      '하도급 적용 발주는 서면 기재사항(납품 장소, 검사 방법·시기, 지급 방법·기일, 사급 원재료)과 대금 연동 사항을 칸으로 둔다 (하도급법 3조, WC-259 A, WC-260 A). '
      '예: PO2612-0007 한빛어패럴 코트 1차 임가공 240장, 납기 10-20, 장당 공임 38,000원, 이천 출고 센터 납품.',
 basis='WC-208 A, WC-214 A~WC-222 A, WC-232 A, WC-235 A, WC-244 A, WC-258 A~WC-260 A, WC-262 A, WC-264 A', pk='대리 PK `PURCHASE_ORDER_ID` `AUTO_INCREMENT`. 발주 번호 UK',
 delete='상태로 처리 (취소). 발주 번호는 재사용 금지 (`SYS_RETIRED_KEY` 유형 `PURCHASE_ORDER_NO`, 시스템 SY-66 A)', part='없음', keep=_DOC,
 cols=[
 ('식별', [
  ('PURCHASE_ORDER_ID', '발주 고유 식별 번호', 'Purchase Order Unique Identifier', ID, 'N', '', 'PK', ''),
  ('PURCHASE_ORDER_NO', '발주 번호', 'Purchase Order Number', 'VARCHAR(11)', 'N', '', 'UK, CK (형식)', '`PO` + YYMM + `-` + 순번 4자리. 순번은 그 달 `GET_LOCK` 채번 (WC-216 A). 예: PO2612-0007.'),
  cd('PURCHASE_ORDER_TYPE_CD', '발주 유형 코드', 'Purchase Order Type Code', n=20, ck='CK (값 목록), CK (테이블 수준)', desc='WC-220 A.'),
  cd('PURCHASE_ORDER_STATUS_CD', '발주 상태 코드', 'Purchase Order Status Code', n=20, d="'DRAFT'", desc='작성 중 → 결재 대기 → 발주 확정 → 입고 완료, 또는 취소. 진행은 공정 일정·입고 예정에서 본다 (WC-217 A). 변경은 `SYS_STATUS_HIST`. 전이표는 정책명세 부록 [제안].'),
  fk('SUPPLIER_VENDOR_ID', '협력사 식별 번호', 'Supplier Vendor Identifier', P + 'SUPPLIER', desc='거래 중인 협력사만 확정할 수 있다 (앱 검사, WC-206 A).'),
 ]),
 ('생산', [
  fk('STYLE_ID', '스타일 식별 번호', 'Style Identifier', 'PRD_STYLE', 'Y', desc=_PROD + ' 확정하면 스타일 단계를 생산으로 (상품 18 C, 상품 넘김).'),
  fk('PRODUCTION_PLAN_ID', '생산 계획 식별 번호', 'Production Plan Identifier', P + 'PRODUCTION_PLAN', 'Y', desc=_PROD + ' 계획의 스타일과 같아야 한다 (앱 검사).'),
  cd('PRODUCTION_METHOD_CD', '생산 방식 코드', 'Production Method Code', 'Y', n=20, desc=_PROD + ' 협력사 기본값 복사 (WC-208 A).'),
  txt('SUPPLIER_STYLE_NO', '협력사 스타일 품번', 'Supplier Style Number', 30, '협력사가 부르는 품번 사본 (상품 PC-4 C, WC-219 A). 예: HB-W2611.'),
  txt('MANUFACTURING_COUNTRY_CD', '제조국 코드', 'Manufacturing Country Code', 2, _PROD + ' 공통코드 `COUNTRY`. 협력사 생산 국가가 기본값. 스타일 고시 제조국 목록에 없으면 매일 검증이 알린다 (대외무역법 33조, WC-235 A).'),
  js('PROVIDED_MATERIAL_JSON', '사급 원재료 목록', 'Provided Material List', '본사가 공장에 주는 원재료의 품명·수량·제공일·대가·지급 방법 (하도급법 시행령 3조 1항 5호, WC-259 A). 확정 때 자재 명세(지급 구분 본사)와 발주 수량으로 만든다. 임가공(CMT)이면 필수 (CHECK).', null='Y'),
 ]),
 ('거래 조건', [
  cur(desc='협력사 거래 통화가 기본 (WC-204 A).'),
  cd('INCOTERMS_CD', '인도 조건 코드', 'Delivery Term Code', n=20, desc='협력사 기본값 복사. 매입 확정 시점 (WC-240 A).'),
  cd('PAYMENT_TERM_CD', '결제 조건 코드', 'Payment Term Code', n=20, desc='협력사 사본 (WC-204 A).'),
  cnt('PAYMENT_DAY_CNT', '지급 일수', 'Payment Day Count', '협력사 사본.'),
  ('PREPAYMENT_RT', '선급 비율', 'Prepayment Rate', 'DECIMAL(4,1)', 'N', '0', 'CK (0~100)', '협력사 사본 (WC-242 A).'),
  dt('DUE_DT', '납기 일자', 'Due Date', '협력사와 약정한 납품 일자. 분할 납품은 입고 예정마다 예정일이 있다.', null='N'),
  fk('DELIVERY_WAREHOUSE_ID', '납품 창고 식별 번호', 'Delivery Warehouse Identifier', 'SCM_WAREHOUSE', 'Y', desc='서면 납품 장소 (시행령 3조 1항 2호, WC-259 A). 자재 발주는 납품 공장으로 대신할 수 있다.'),
  fk('MATERIAL_DELIVERY_VENDOR_ID', '자재 납품 공장 식별 번호', 'Material Delivery Factory Identifier', P + 'SUPPLIER', 'Y', desc='자재 발주를 공장으로 바로 보내면 그 공장. 창고와 둘 중 하나 이상 (CHECK).'),
 ]),
 ('서면 기재사항', [
  txt('INSPECTION_METHOD_DESC', '검사 방법·시기', 'Inspection Method Description', 334, '하도급 적용이면 필수 (CHECK, 시행령 3조 1항 3호, WC-259 A). 예: 입고 후 7일 안 AQL 2.5 샘플 검사.'),
  txt('PAYMENT_METHOD_DESC', '대금 지급 방법·지급기일', 'Payment Method Description', 334, '하도급 적용이면 필수 (CHECK, 시행령 3조 1항 4호). 예: 매월 말 마감 후 30일 현금.'),
  js('DEDUCTION_CONDITION_JSON', '감액 조건 목록', 'Deduction Condition List', '위탁 때 적어 둔 감액 조건(키, 내용). 차감 행은 이 키를 근거로 쓴다 (하도급법 11조 2항 1호, WC-262 A). 예: [{"키":"DELAY","내용":"납기 1일당 0.1%"}].'),
  js('QUOTATION_FILE_JSON', '견적서·산정 기준 서류', 'Quotation Files', '파일 경로·해시 목록. 하도급대금 결정 서류로 보존한다 (시행령 6조 1항 8호, WC-264 A).'),
 ]),
 ('하도급', [
  yn('MANUFACTURE_ENTRUST_YN', '제조 위탁 여부', 'Manufacture Entrusted', 'Y', '생산 발주는 Y. 비판매 품목은 주문 제작이면 Y, 기성품 구매는 N (하도급법 2조 6항, WC-258 A).'),
  yn('SUBCONTRACT_ACT_APPLIED_YN', '하도급법 적용 여부', 'Subcontract Act Applied', 'N', '발주 확정 때 협력사 기업 규모와 제조 위탁 여부로 계산한 사본 (WC-258 A). 나중에 협력사 규모가 바뀌어도 그대로.'),
  cd('PRICE_LINKAGE_CD', '하도급대금 연동 구분 코드', 'Price Linkage Code', 'Y', n=30, ck='CK (값 목록), CK (테이블 수준)', desc='하도급 적용이면 필수 (CHECK). 기재 예외 구분이 기간·금액과 맞는지는 앱 검사 (하도급법 3조 4항, WC-260 A).'),
  txt('PRICE_LINKAGE_REASON_DESC', '미연동 합의 사유', 'Price Linkage Reason', 334, '미연동 합의면 필수 (CHECK, 3조 4항 4호).'),
  js('PRICE_LINKAGE_JSON', '연동 조건', 'Price Linkage Condition', '연동이면 필수: 목적물 이름, 주요 원재료·에너지, 조정 요건, 기준 지표, 산식, 기준·비교 시점, 조정일·주기 (시행령 3조 2항, CHECK).'),
 ]),
 ('예정 금액', [
  fx('PLANNED_TOTAL_AMT', '발주 금액 (거래 통화)', 'Planned Total Amount', '라인 금액 합계 (앱 검사).', ck='CK (0 이상)'),
  rate('PLAN_EXCHANGE_RATE_VAL', '예정 환율', 'Plan Exchange Rate', '외화 발주면 확정 때 그날 매매기준율 사본. 원화면 NULL (WC-232 A). 확정 원가가 아니다.'),
  dt('PLAN_RATE_BASE_DT', '예정 환율 기준 일자', 'Plan Rate Base Date', '환율과 함께 NULL·NOT NULL (CHECK).', ck='CK (테이블 수준)'),
  won('PLANNED_TOTAL_KRW_AMT', '발주 예정 원화 금액', 'Planned Total KRW Amount', '시즌 매입 예산 비교에 쓴다 (WC-250 A).'),
 ]),
 ('결재·확정', [
  adm('WRITER_ADMIN_USER_ID', '작성 관리자 식별 번호', 'Writer Administrator Identifier', '생산 담당 역할 (WC-254 A).', null='N'),
  adm('APPROVED_ADMIN_USER_ID', '결재 관리자 식별 번호', 'Approved Administrator Identifier', '작성 관리자와 다르다 (CHECK, WC-217 A).'),
  ts('APPROVED_AT', '결재 일시', 'Approved At', '', ck='CK (테이블 수준)'),
  ts('CONFIRMED_AT', '발주 확정 일시', 'Confirmed At', '확정 이후 상태면 필수 (CHECK). 리드타임 기산 (WC-229 A).', ck='CK (테이블 수준)'),
  ts('CANCELED_AT', '취소 일시', 'Canceled At', '', ck='CK (테이블 수준)'),
  txt('CANCEL_REASON_DESC', '취소 사유', 'Cancel Reason', 334, '확정 뒤 취소면 필수. 협력사 귀책이 없으면 하도급 부당 위탁취소가 될 수 있어 변경 행과 합의 기록을 함께 남긴다 (하도급법 8조).'),
  rowver(),
 ]),
 ],
 idx=['UK `UK_SCM_PURCHASE_ORDER_PURCHASE_ORDER_NO` (`PURCHASE_ORDER_NO`)', 'IX `IX_SCM_PURCHASE_ORDER_SUPPLIER_STATUS` (`SUPPLIER_VENDOR_ID`, `PURCHASE_ORDER_STATUS_CD`) (FK)',
      'IX `IX_SCM_PURCHASE_ORDER_STYLE_ID` (`STYLE_ID`, FK)', 'IX `IX_SCM_PURCHASE_ORDER_PRODUCTION_PLAN_ID` (`PRODUCTION_PLAN_ID`, FK)', 'IX `IX_SCM_PURCHASE_ORDER_DELIVERY_WAREHOUSE_ID` (`DELIVERY_WAREHOUSE_ID`, FK)',
      'IX `IX_SCM_PURCHASE_ORDER_MATERIAL_DELIVERY_VENDOR_ID` (`MATERIAL_DELIVERY_VENDOR_ID`, FK)', 'IX `IX_SCM_PURCHASE_ORDER_WRITER_ADMIN_USER_ID` (`WRITER_ADMIN_USER_ID`, FK)', 'IX `IX_SCM_PURCHASE_ORDER_APPROVED_ADMIN_USER_ID` (`APPROVED_ADMIN_USER_ID`, FK)'],
 check=['`PURCHASE_ORDER_NO REGEXP \'^PO[0-9]{4}-[0-9]{4}$\'`',
        '`(PURCHASE_ORDER_TYPE_CD = \'PRODUCTION\') = (STYLE_ID IS NOT NULL AND PRODUCTION_PLAN_ID IS NOT NULL AND PRODUCTION_METHOD_CD IS NOT NULL AND MANUFACTURING_COUNTRY_CD IS NOT NULL)` (생산 칸, WC-220 A)',
        '`PRODUCTION_METHOD_CD IS NULL OR PRODUCTION_METHOD_CD <> \'CMT\' OR PROVIDED_MATERIAL_JSON IS NOT NULL` (임가공은 사급 목록)',
        '`DELIVERY_WAREHOUSE_ID IS NOT NULL OR MATERIAL_DELIVERY_VENDOR_ID IS NOT NULL` (납품 장소)',
        '`SUBCONTRACT_ACT_APPLIED_YN = \'N\' OR (INSPECTION_METHOD_DESC IS NOT NULL AND PAYMENT_METHOD_DESC IS NOT NULL AND PRICE_LINKAGE_CD IS NOT NULL)` (서면 기재사항, WC-259 A·WC-260 A)',
        '`(PRICE_LINKAGE_CD = \'NOT_LINKED_AGREED\') = (PRICE_LINKAGE_REASON_DESC IS NOT NULL) AND (PRICE_LINKAGE_CD = \'LINKED\') = (PRICE_LINKAGE_JSON IS NOT NULL)` (NULL이면 통과)',
        '`(PLAN_EXCHANGE_RATE_VAL IS NULL) = (PLAN_RATE_BASE_DT IS NULL) AND (CURRENCY_CD = \'KRW\') = (PLAN_EXCHANGE_RATE_VAL IS NULL)` (외화만 예정 환율, WC-232 A)',
        '`(APPROVED_ADMIN_USER_ID IS NULL) = (APPROVED_AT IS NULL) AND (APPROVED_ADMIN_USER_ID IS NULL OR APPROVED_ADMIN_USER_ID <> WRITER_ADMIN_USER_ID)` (작성 ≠ 결재, WC-217 A)',
        '`PURCHASE_ORDER_STATUS_CD NOT IN (\'CONFIRMED\', \'RECEIVED\') OR (APPROVED_AT IS NOT NULL AND CONFIRMED_AT IS NOT NULL)`',
        '`(PURCHASE_ORDER_STATUS_CD = \'CANCELED\') = (CANCELED_AT IS NOT NULL) AND (CONFIRMED_AT IS NULL OR CANCELED_AT IS NULL OR CANCEL_REASON_DESC IS NOT NULL)` (확정 뒤 취소는 사유)'])

# =========================================================== 11. 발주 라인
table(t='PURCHASE_ORDER_LINE', ko='발주 라인', en='Purchase Order Line',
 desc='발주 × 품목 1행. 품목은 SKU·원단·부자재·사은품·운영자재 중 하나 (WC-214 A, WC-220 A). 규칙 "발주 수량 = 입고 예정 예정 수량 합계 + 취소 수량"을 앱 검사 + 매일 검증이 지킨다 (WC-224 A). '
      '재고 입고 예정 `PURCHASE_ORDER_LINE_ID`가 이 행을 FK로 가리킨다(제약 4차, 재고 IC-530 A, WC-223 A). 예: PO2612-0007 #1 코트 블랙 M 60장 × 98,400원.',
 basis='재고 6-1 A·6-5 A, WC-212 A, WC-214 A, WC-219 A, WC-220 A, WC-223 A, WC-224 A, WC-232 A, WC-248 A', pk='대리 PK `PURCHASE_ORDER_LINE_ID` `AUTO_INCREMENT`', delete='지우지 않는다 (취소 수량)', part='없음', keep=_DOC,
 cols=[
 ('식별', [
  ('PURCHASE_ORDER_LINE_ID', '발주 라인 고유 식별 번호', 'Purchase Order Line Unique Identifier', ID, 'N', '', 'PK', ''),
  fk('PURCHASE_ORDER_ID', '발주 식별 번호', 'Purchase Order Identifier', P + 'PURCHASE_ORDER'),
  ('LINE_NO', '라인 번호', 'Line Number', 'INT', 'N', '', 'CK (1 이상)', '발주 안에서 1부터 (UK).'),
 ]),
 ('품목', [
  fk('SKU_ID', 'SKU 식별 번호', 'SKU Identifier', 'PRD_SKU', 'Y', extra='CK (테이블 수준)', desc='생산 발주. 발주 스타일의 SKU (앱 검사). ' + _ONE),
  fk('FABRIC_ID', '원단 식별 번호', 'Fabric Identifier', 'PRD_FABRIC', 'Y', desc='자재 발주.'),
  fk('MATERIAL_ID', '부자재 식별 번호', 'Material Identifier', P + 'MATERIAL', 'Y', desc='자재 발주.'),
  fk('FREEBIE_ITEM_ID', '사은품 품목 식별 번호', 'Freebie Item Identifier', 'SCM_FREEBIE_ITEM', 'Y', desc='비판매 품목 발주.'),
  fk('SUPPLY_ITEM_ID', '운영자재 품목 식별 번호', 'Supply Item Identifier', 'SCM_SUPPLY_ITEM', 'Y', desc='비판매 품목 발주.'),
  txt('SUPPLIER_ITEM_NO', '협력사 품목 번호', 'Supplier Item Number', 30, '협력사 SKU·자재 번호 사본 (WC-219 A).'),
  ('COLOR_STANDARD_REVISION_NO', '컬러 기준 개정 번호', 'Color Standard Revision Number', 'INT', 'Y', '', 'CK (1 이상)', 'SKU 라인이면 그 컬러 마스터 기준 개정 번호 사본. 컬러 지시서가 이 번호로 나간다 (상품 PC-254 A, WC-248 A).'),
 ]),
 ('수량', [
  qty('ORDER_QTY', '발주 수량', 'Order Quantity', '원단·부자재는 소수, 나머지는 정수 (CHECK). 초과 수락·잔량 취소는 발주 변경 행으로만 바꾼다 (WC-226 A).', ck='CK (0 초과), CK (테이블 수준)'),
  qty('CANCELED_QTY', '취소 수량', 'Canceled Quantity', '잔량 취소 합계 (WC-224 A).', ck='CK (0 이상), CK (테이블 수준)'),
  qty('RECEIVED_QTY', '입고 수량 캐시', 'Received Quantity Cache', '입고 예정 입고 수량(또는 자재 입고) 합계 (매일 검증).'),
  cd('STOCK_UNIT_CD', '단위 코드', 'Unit Code', n=10, desc='SKU·사은품·운영자재는 EA.'),
 ]),
 ('단가·원가 구성', [
  fx('UNIT_PRICE_AMT', '단가 (거래 통화)', 'Unit Price Amount', '', ck='CK (0 이상)'),
  fx('LINE_AMT', '라인 금액 (거래 통화)', 'Line Amount', '단가 × (발주 − 취소). 통화 소수 자릿수로 반올림 (앱 계산).', ck='CK (0 이상)'),
  ('PLAN_UNIT_KRW_AMT', '예정 원화 단가', 'Plan Unit Price KRW', UNIT, 'Y', '', 'CK (0 이상)', '단가 × 예정 환율 (WC-232 A). 원화 발주는 단가와 같다. ' + _UNIT_EX),
  fx('FABRIC_COST_AMT', '원단비 (거래 통화)', 'Fabric Cost Amount', '생산 라인의 발주 원가 구성 사본. 네 항목 합 = 단가 (CHECK, WC-212 A). 임가공은 원단비 0(본사 지급).', null='Y', ck='CK (0 이상)'),
  fx('TRIM_COST_AMT', '부자재비 (거래 통화)', 'Trim Cost Amount', '', null='Y', ck='CK (0 이상)'),
  fx('LABOR_COST_AMT', '공임 (거래 통화)', 'Labor Cost Amount', '', null='Y', ck='CK (0 이상)'),
  fx('OTHER_COST_AMT', '기타 원가 (거래 통화)', 'Other Cost Amount', '', null='Y', ck='CK (0 이상)'),
 ]),
 ('관리', [rowver()]),
 ],
 idx=['UK `UK_SCM_PURCHASE_ORDER_LINE_ORDER_LINE_NO` (`PURCHASE_ORDER_ID`, `LINE_NO`)', 'IX `IX_SCM_PURCHASE_ORDER_LINE_SKU_ID` (`SKU_ID`, FK)', 'IX `IX_SCM_PURCHASE_ORDER_LINE_FABRIC_ID` (`FABRIC_ID`, FK)',
      'IX `IX_SCM_PURCHASE_ORDER_LINE_MATERIAL_ID` (`MATERIAL_ID`, FK)', 'IX `IX_SCM_PURCHASE_ORDER_LINE_FREEBIE_ITEM_ID` (`FREEBIE_ITEM_ID`, FK)', 'IX `IX_SCM_PURCHASE_ORDER_LINE_SUPPLY_ITEM_ID` (`SUPPLY_ITEM_ID`, FK)'],
 check=['`(SKU_ID IS NOT NULL) + (FABRIC_ID IS NOT NULL) + (MATERIAL_ID IS NOT NULL) + (FREEBIE_ITEM_ID IS NOT NULL) + (SUPPLY_ITEM_ID IS NOT NULL) = 1` (품목 하나, 발주 유형과 맞는지는 앱 검사)',
        '`(FABRIC_ID IS NOT NULL OR MATERIAL_ID IS NOT NULL) OR (ORDER_QTY = ROUND(ORDER_QTY, 0) AND CANCELED_QTY = ROUND(CANCELED_QTY, 0))` (원단·부자재가 아니면 정수)',
        '`CANCELED_QTY <= ORDER_QTY`',
        '`FABRIC_COST_AMT IS NULL OR FABRIC_COST_AMT + TRIM_COST_AMT + LABOR_COST_AMT + OTHER_COST_AMT = UNIT_PRICE_AMT` (원가 구성 합 = 단가, NULL이면 통과)',
        '`(SKU_ID IS NOT NULL) = (FABRIC_COST_AMT IS NOT NULL)` (원가 구성은 SKU 라인만)'])

# =========================================================== 12. 발주 변경
table(t='PURCHASE_ORDER_CHANGE', ko='발주 변경', en='Purchase Order Change',
 desc='확정 뒤 수량·납기·단가 변경과 초과 수락·잔량 취소·대금 조정 1건 = 1행. 변경 전·후, 사유, 요청 주체, 협력사 합의 일시를 남기고 같은 트랜잭션에서 발주·라인·입고 예정을 고친다 (WC-218 A, WC-226 A). '
      '단가 인하는 합의 일시 이후 위탁분에만 적용한다 (하도급법 11조 2항 2호, 앱 검사, WC-262 A). 예: 블랙 L 60 → 80장, 납기 10-20 → 10-27, 협력사 합의 10-02.',
 basis='WC-218 A, WC-222 A, WC-224 A, WC-226 A, WC-262 A, 하도급법 3조 1항·16조의2', pk='대리 PK `PURCHASE_ORDER_CHANGE_ID` `AUTO_INCREMENT`', delete='지우지 않는다', part='없음', keep=_DOC,
 cols=[
 ('식별', [
  ('PURCHASE_ORDER_CHANGE_ID', '발주 변경 고유 식별 번호', 'Purchase Order Change Unique Identifier', ID, 'N', '', 'PK', ''),
  fk('PURCHASE_ORDER_ID', '발주 식별 번호', 'Purchase Order Identifier', P + 'PURCHASE_ORDER'),
  ('CHANGE_SN', '변경 순번', 'Change Sequence Number', 'INT', 'N', '', 'CK (1 이상)', '발주 안에서 1부터 (UK).'),
 ]),
 ('변경', [
  cd('PURCHASE_ORDER_CHANGE_REASON_CD', '변경 사유 코드', 'Change Reason Code', desc='WC-218 A, WC-226 A.'),
  txt('CHANGE_REASON_DESC', '변경 상세 사유', 'Change Reason Description', 334, '', null='N'),
  cd('REQUESTED_BY_SIDE_CD', '요청 주체 코드', 'Requested By Side Code', n=20, desc='본사·협력사. 협력사의 공급원가 변동 조정 신청이면 협력사 (하도급법 16조의2, 보존 시행령 6조 1항 7호).'),
  js('BEFORE_JSON', '변경 전 값', 'Before Values', '바뀐 칸만 (헤더·라인 ID별).', null='N'),
  js('AFTER_JSON', '변경 후 값', 'After Values', '', null='N'),
 ]),
 ('합의·결재', [
  ts('SUPPLIER_AGREED_AT', '협력사 합의 일시', 'Supplier Agreed At', '반영 전 필수 (CHECK). 서면 재발급은 발주서 발급 행 (WC-222 A).', ck='CK (테이블 수준)'),
  adm('APPROVED_ADMIN_USER_ID', '결재 관리자 식별 번호', 'Approved Administrator Identifier', '생산 결재 역할 (WC-254 A).'),
  ts('APPROVED_AT', '결재 일시', 'Approved At', '', ck='CK (테이블 수준)'),
  ts('APPLIED_AT', '반영 일시', 'Applied At', '발주·라인·입고 예정을 고친 시각. 합의·결재 뒤 (CHECK).', ck='CK (테이블 수준)'),
 ]),
 ],
 idx=['UK `UK_SCM_PURCHASE_ORDER_CHANGE_ORDER_SN` (`PURCHASE_ORDER_ID`, `CHANGE_SN`)', 'IX `IX_SCM_PURCHASE_ORDER_CHANGE_APPROVED_ADMIN_USER_ID` (`APPROVED_ADMIN_USER_ID`, FK)'],
 check=['`(APPROVED_ADMIN_USER_ID IS NULL) = (APPROVED_AT IS NULL)`', '`APPLIED_AT IS NULL OR (SUPPLIER_AGREED_AT IS NOT NULL AND APPROVED_AT IS NOT NULL)` (합의·결재 뒤 반영)'])

# =========================================================== 13. 발주서 발급
table(t='PURCHASE_ORDER_DOCUMENT', ko='발주서 발급', en='Purchase Order Document',
 desc='협력사에 준 발주서(최초·변경) 1장 = 1행. 문서 경로·해시, 발급 일시·방법, 양측 서명 일시, 수신 확인 (WC-222 A, WC-259 A). 하도급 적용 발주는 양측 서명이 첫 공정 실적일 전인지 매일 검증한다 (하도급법 3조 1항 1호·2항). '
      '예: v1 본사 서명 09-28, 한빛어패럴 09-29, 재단 시작 09-30.',
 basis='WC-218 A, WC-222 A, WC-259 A, 하도급법 3조·시행령 6조', pk='대리 PK `PURCHASE_ORDER_DOCUMENT_ID` `AUTO_INCREMENT`', delete='지우지 않는다', part='없음', keep=_DOC,
 cols=[
 ('식별', [
  ('PURCHASE_ORDER_DOCUMENT_ID', '발주서 발급 고유 식별 번호', 'Purchase Order Document Unique Identifier', ID, 'N', '', 'PK', ''),
  fk('PURCHASE_ORDER_ID', '발주 식별 번호', 'Purchase Order Identifier', P + 'PURCHASE_ORDER'),
  ('DOCUMENT_VER_NO', '발주서 버전 번호', 'Document Version Number', 'INT', 'N', '1', 'CK (1 이상)', '발주 안에서 1부터 (UK).'),
  cd('DOCUMENT_KIND_CD', '발주서 구분 코드', 'Document Kind Code', n=20, ck='CK (값 목록), CK (테이블 수준)', desc='최초·변경.'),
  fk('PURCHASE_ORDER_CHANGE_ID', '발주 변경 식별 번호', 'Purchase Order Change Identifier', P + 'PURCHASE_ORDER_CHANGE', 'Y', desc='변경 발주서면 필수, 최초면 NULL (CHECK).'),
 ]),
 ('문서', [
  txt('FILE_PATH_VAL', '문서 파일 경로', 'File Path', 500, '', null='N'),
  ('FILE_HASH', '문서 해시', 'File Hash', 'BINARY(32)', 'N', '', '', 'SHA-256. 발급 뒤 문서가 바뀌지 않았음을 보인다 (WC-222 A).'),
  ts('ISSUED_AT', '발급 일시', 'Issued At', '', null='N'),
  cd('ISSUE_METHOD_CD', '발급 방법 코드', 'Issue Method Code', n=20, desc='전자계약·이메일·종이.'),
  adm('ISSUED_ADMIN_USER_ID', '발급 관리자 식별 번호', 'Issued Administrator Identifier', '', null='N'),
 ]),
 ('서명·수신', [
  cd('SIGN_METHOD_CD', '서명 방법 코드', 'Sign Method Code', n=20, desc='전자서명·기명날인 (하도급법 3조 2항, WC-259 A).'),
  ts('COMPANY_SIGNED_AT', '본사 서명 일시', 'Company Signed At', ''),
  ts('SUPPLIER_SIGNED_AT', '협력사 서명 일시', 'Supplier Signed At', ''),
  ts('SUPPLIER_RECEIVED_AT', '협력사 수신 확인 일시', 'Supplier Received At', ''),
 ]),
 ],
 idx=['UK `UK_SCM_PURCHASE_ORDER_DOCUMENT_ORDER_VER` (`PURCHASE_ORDER_ID`, `DOCUMENT_VER_NO`)', 'IX `IX_SCM_PURCHASE_ORDER_DOCUMENT_CHANGE_ID` (`PURCHASE_ORDER_CHANGE_ID`, FK)', 'IX `IX_SCM_PURCHASE_ORDER_DOCUMENT_ISSUED_ADMIN_USER_ID` (`ISSUED_ADMIN_USER_ID`, FK)'],
 check=['`(DOCUMENT_KIND_CD = \'CHANGE\') = (PURCHASE_ORDER_CHANGE_ID IS NOT NULL)`'])

# =========================================================== 14. 납기 확인 기록
table(t='DELIVERY_CONFIRMATION', ko='납기 확인 기록', en='Delivery Confirmation',
 desc='재고 입고 예정(납품 차수) × 확인 순번 1행: 협력사가 확답한 예정일과 다음 확인 예정일 (WC-225 A, 재고 IC-441 A 넘김). 확답 예정일이 바뀌면 같은 트랜잭션에서 입고 예정일을 고치고 재고·주문 규칙대로 지연 통지가 나간다 (재고 5-9 A, WC-247 A). '
      '예: 10-05 "10-20 출고 가능", 다음 확인 10-12 → 10-12 "10-24로 지연, 원단 입고 지연".',
 basis='재고 5-9 A·IC-441 A, WC-225 A, WC-243 A, WC-247 A', pk='대리 PK `DELIVERY_CONFIRMATION_ID` `AUTO_INCREMENT`', delete='지우지 않는다', part='없음', keep=_OPS,
 cols=[
 ('식별', [
  ('DELIVERY_CONFIRMATION_ID', '납기 확인 기록 고유 식별 번호', 'Delivery Confirmation Unique Identifier', ID, 'N', '', 'PK', ''),
  fk('INBOUND_PLAN_ID', '입고 예정 식별 번호', 'Inbound Plan Identifier', 'INV_INBOUND_PLAN', desc='발주 라인이 만든 납품 차수 (WC-223 A).'),
  ('CONFIRMATION_SN', '확인 순번', 'Confirmation Sequence Number', 'INT', 'N', '', 'CK (1 이상)', '입고 예정 안에서 1부터 (UK).'),
 ]),
 ('확답', [
  ts('CONFIRMED_AT', '확인 일시', 'Confirmed At', '', null='N'),
  dt('CONFIRMED_DUE_DT', '확답 예정일', 'Confirmed Due Date', '', null='N'),
  cd('DELAY_REASON_CD', '지연 사유 코드', 'Delay Reason Code', 'Y', n=20, desc='발주 납기보다 늦으면 필수 (앱 검사). 본사 귀책(원재료 공급 지연 등)이면 지연 배상 차감 근거로 쓸 수 없다 (하도급법 10조 2항 4호, WC-262 A).'),
  txt('DELAY_REASON_DESC', '지연 상세 사유', 'Delay Reason Description', 334, ''),
  dt('NEXT_CHECK_DT', '다음 확인 예정일', 'Next Check Date', '지나면 지연 감시 배치가 알린다 (WC-247 A).'),
  adm('CONFIRMED_ADMIN_USER_ID', '확인 관리자 식별 번호', 'Confirmed Administrator Identifier', '', null='N'),
 ]),
 ],
 idx=['UK `UK_SCM_DELIVERY_CONFIRMATION_PLAN_SN` (`INBOUND_PLAN_ID`, `CONFIRMATION_SN`)', 'IX `IX_SCM_DELIVERY_CONFIRMATION_NEXT_CHECK_DT` (`NEXT_CHECK_DT`) (감시)', 'IX `IX_SCM_DELIVERY_CONFIRMATION_ADMIN_USER_ID` (`CONFIRMED_ADMIN_USER_ID`, FK)'],
 check=[])

# =========================================================== 15. 납품 수령 기록
table(t='DELIVERY_RECEIPT', ko='납품 수령 기록', en='Delivery Receipt',
 desc='판매 상품 납품 도착 1건 = 1행 (재고 생산 입고 원장 행 하나): 수령증명서 발급과 검사 결과 통지 (하도급법 8조 2항·9조 2항, WC-261 A). 하도급 적용 발주는 도착 즉시 수령증명서, 수령일부터 정책값 `INSPECTION_NOTICE_DUE_DAYS`(10일) 안에 검사 결과 통지. '
      '수령일은 하도급 지급 기한의 기산이다 (WC-263 A). 예: 입고 예정 #12 — 10-20 140장, 10-23 100장 두 행.',
 basis='WC-261 A, WC-263 A, 하도급법 8조 2항·9조 2항·13조, 시행령 6조 1항 1·2호', pk='대리 PK `DELIVERY_RECEIPT_ID` `AUTO_INCREMENT`', delete='지우지 않는다', part='없음', keep=_DOC,
 cols=[
 ('식별', [
  ('DELIVERY_RECEIPT_ID', '납품 수령 기록 고유 식별 번호', 'Delivery Receipt Unique Identifier', ID, 'N', '', 'PK', ''),
  ref('STOCK_LEDGER_ID', '재고 입고 원장 식별 번호', 'Inventory Stock Ledger Identifier', null='N', desc='재고 생산 입고 원장 행 (값 참조, 재고는 정정 반대 행을 쓰므로 원래 행). 도착 1건 = 1행 (UK).'),
  fk('RECEIPT_ID', '창고 입고 식별 번호', 'Warehouse Receipt Identifier', 'SCM_RECEIPT', desc='이 도착을 받은 창고 입고 작업. 도착 1번 = 1행이라 (입고, 입고 예정)은 UK (창고 WC-145 A).'),
  fk('INBOUND_PLAN_ID', '입고 예정 식별 번호', 'Inbound Plan Identifier', 'INV_INBOUND_PLAN'),
  fk('PURCHASE_ORDER_LINE_ID', '발주 라인 식별 번호', 'Purchase Order Line Identifier', P + 'PURCHASE_ORDER_LINE'),
  yn('SUBCONTRACT_ACT_APPLIED_YN', '하도급법 적용 여부', 'Subcontract Act Applied', 'N', '발주 사본. Y면 수령증명서·검사 통지가 필수 (CHECK·감시).'),
 ]),
 ('수령', [
  ts('RECEIVED_AT', '수령 일시', 'Received At', '원장 발생 일시 사본.', null='N'),
  cnt('RECEIVED_QTY', '수령 수량', 'Received Quantity', ''),
  ts('RECEIPT_CERT_ISSUED_AT', '수령증명서 발급 일시', 'Receipt Certificate Issued At', '하도급 적용이면 필수 (CHECK, 하도급법 8조 2항).', ck='CK (테이블 수준)'),
  txt('RECEIPT_CERT_FILE_PATH_VAL', '수령증명서 파일 경로', 'Receipt Certificate File Path', 500, ''),
  ('RECEIPT_CERT_FILE_HASH', '수령증명서 해시', 'Receipt Certificate File Hash', 'BINARY(32)', 'Y', '', '', ''),
 ]),
 ('검사', [
  cd('INSPECTION_RESULT_CD', '검사 결과 코드', 'Inspection Result Code', 'Y', n=20, desc='재고 입고 검수 결과의 요약. 통지 때 채운다.'),
  cnt('INSPECTION_PASSED_QTY', '합격 수량', 'Inspection Passed Quantity', '', null='Y'),
  cnt('INSPECTION_FAILED_QTY', '불합격 수량', 'Inspection Failed Quantity', '업체 반품·차감(WC-228 A)의 근거.', null='Y'),
  dt('INSPECTION_COMPLETED_DT', '검사 종료 일자', 'Inspection Completed Date', '보존 항목 (시행령 6조 1항 2호).', ck='CK (테이블 수준)'),
  ts('INSPECTION_NOTIFIED_AT', '검사 결과 통지 일시', 'Inspection Notified At', '수령 뒤 10일 안 (감시). 통지가 없으면 합격으로 본다 (하도급법 9조 2항).', ck='CK (테이블 수준)'),
  txt('INSPECTION_NOTICE_FILE_PATH_VAL', '검사 결과 통지서 경로', 'Inspection Notice File Path', 500, ''),
 ]),
 ],
 idx=['UK `UK_SCM_DELIVERY_RECEIPT_STOCK_LEDGER_ID` (`STOCK_LEDGER_ID`)', 'UK `UK_SCM_DELIVERY_RECEIPT_RECEIPT_PLAN` (`RECEIPT_ID`, `INBOUND_PLAN_ID`) (창고 WC-145 A, 입고 FK 인덱스 겸함)', 'IX `IX_SCM_DELIVERY_RECEIPT_INBOUND_PLAN_ID` (`INBOUND_PLAN_ID`, FK)', 'IX `IX_SCM_DELIVERY_RECEIPT_ORDER_LINE_ID` (`PURCHASE_ORDER_LINE_ID`, FK)',
      'IX `IX_SCM_DELIVERY_RECEIPT_NOTICE_WATCH` (`SUBCONTRACT_ACT_APPLIED_YN`, `INSPECTION_NOTIFIED_AT`, `RECEIVED_AT`) (10일 감시)'],
 check=['`SUBCONTRACT_ACT_APPLIED_YN = \'N\' OR RECEIPT_CERT_ISSUED_AT IS NOT NULL` (하도급법 8조 2항)',
        '`INSPECTION_NOTIFIED_AT IS NULL OR (INSPECTION_RESULT_CD IS NOT NULL AND INSPECTION_COMPLETED_DT IS NOT NULL AND INSPECTION_PASSED_QTY + INSPECTION_FAILED_QTY = RECEIVED_QTY)`'])

# =========================================================== 16. 공장 검품
table(t='FACTORY_INSPECTION', ko='공장 출고 전 검품', en='Factory Inspection',
 desc='발주 × 검품 순번 1행: 중간·최종 검품의 검사자, 수량, 판정, 불량 유형, 사진 (WC-227 A). 창고 입고 검수(재고 `INSPECT`)와 별개다. 예: 10-18 최종 검품, 검사 80장, 불량 3장(봉제 2, 오염 1), AQL 2.5 합격, 사진 6장.',
 basis='WC-227 A, 하도급법 9조 1항', pk='대리 PK `FACTORY_INSPECTION_ID` `AUTO_INCREMENT`', delete='지우지 않는다', part='없음', keep=_DOC,
 cols=[
 ('식별', [
  ('FACTORY_INSPECTION_ID', '공장 검품 고유 식별 번호', 'Factory Inspection Unique Identifier', ID, 'N', '', 'PK', ''),
  fk('PURCHASE_ORDER_ID', '발주 식별 번호', 'Purchase Order Identifier', P + 'PURCHASE_ORDER'),
  ('INSPECTION_SN', '검품 순번', 'Inspection Sequence Number', 'INT', 'N', '', 'CK (1 이상)', '발주 안에서 1부터 (UK).'),
  cd('FACTORY_INSPECTION_KIND_CD', '검품 구분 코드', 'Factory Inspection Kind Code', n=20, desc='중간·최종.'),
 ]),
 ('검사', [
  ts('INSPECTED_AT', '검품 일시', 'Inspected At', '', null='N'),
  txt('INSPECTION_PLACE_DESC', '검품 장소', 'Inspection Place', 67, ''),
  cd('INSPECTOR_TYPE_CD', '검사자 구분 코드', 'Inspector Type Code', n=20, ck='CK (값 목록), CK (테이블 수준)', desc='본사 관리자·외부 검사 업체 (CHECK).'),
  adm('INSPECTOR_ADMIN_USER_ID', '검사 관리자 식별 번호', 'Inspector Administrator Identifier', ''),
  fk('INSPECTION_AGENCY_VENDOR_ID', '검사 업체 식별 번호', 'Inspection Agency Vendor Identifier', 'SYS_EXTERNAL_VENDOR', 'Y', desc='외부 업체 유형 `INSPECTION_AGENCY` (시스템 SY-66 A). 유형은 앱 검사 + 매일 검증.'),
  txt('AQL_LEVEL_VAL', 'AQL 기준', 'AQL Level', 10, '예: 2.5.'),
  cnt('SAMPLE_QTY', '검사 수량', 'Sample Quantity', ''),
  cnt('DEFECT_QTY', '불량 수량', 'Defect Quantity', '검사 수량 이하 (CHECK).'),
  cd('FACTORY_INSPECTION_JUDGMENT_CD', '검품 판정 코드', 'Factory Inspection Judgment Code', n=20, desc='합격·불합격·조건부 합격.'),
  js('DEFECT_TYPE_JSON', '불량 유형별 수량', 'Defect Type Quantities', '예: {"봉제":2,"오염":1}.'),
  js('PHOTO_JSON', '검품 사진 목록', 'Inspection Photo List', '경로·해시 목록 (WC-227 A).'),
  txt('MEMO_CN', '메모', 'Memo', 334, ''),
 ]),
 ],
 idx=['UK `UK_SCM_FACTORY_INSPECTION_ORDER_SN` (`PURCHASE_ORDER_ID`, `INSPECTION_SN`)', 'IX `IX_SCM_FACTORY_INSPECTION_INSPECTOR_ADMIN_USER_ID` (`INSPECTOR_ADMIN_USER_ID`, FK)', 'IX `IX_SCM_FACTORY_INSPECTION_AGENCY_VENDOR_ID` (`INSPECTION_AGENCY_VENDOR_ID`, FK)'],
 check=['`(INSPECTOR_TYPE_CD = \'ADMIN\') = (INSPECTOR_ADMIN_USER_ID IS NOT NULL) AND (INSPECTOR_TYPE_CD = \'AGENCY\') = (INSPECTION_AGENCY_VENDOR_ID IS NOT NULL)`', '`DEFECT_QTY <= SAMPLE_QTY`'])

# =========================================================== 17. 업체 반품·차감
table(t='VENDOR_RETURN', ko='업체 반품·차감', en='Vendor Return and Deduction',
 desc='협력사에 돌려보내거나 대금에서 빼는 건 1건 = 1행 (WC-228 A, WC-226 A, 재고 IC-6 A). 유형은 반품 후 대체 납품·반품 후 차감·반품 없이 차감·미입고 반송. 실물 반출은 재고 처분 원장 `VENDOR_RETURN`이다. '
      '하도급 적용 발주는 본사 귀책(사급 원재료 불량·원재료 공급 지연)이면 저장하지 않는다 (하도급법 10조 2항 3·4호, CHECK, WC-262 A). 차감 금액은 매입 확정 원장 차감 행이 이 행을 가리킨다. '
      '예: 불량 4장 중 2장 대체 납품, 2장 × 98,400원 차감, 얼룩 원인이 본사 지급 원단이면 저장 거부.',
 basis='재고 IC-6 A, WC-226 A, WC-228 A, WC-243 A, WC-262 A', pk='대리 PK `VENDOR_RETURN_ID` `AUTO_INCREMENT`', delete='지우지 않는다', part='없음', keep=_DOC,
 cols=[
 ('식별', [
  ('VENDOR_RETURN_ID', '업체 반품·차감 고유 식별 번호', 'Vendor Return Unique Identifier', ID, 'N', '', 'PK', ''),
  fk('SUPPLIER_VENDOR_ID', '협력사 식별 번호', 'Supplier Vendor Identifier', P + 'SUPPLIER'),
  fk('PURCHASE_ORDER_LINE_ID', '발주 라인 식별 번호', 'Purchase Order Line Identifier', P + 'PURCHASE_ORDER_LINE'),
  cd('VENDOR_RETURN_TYPE_CD', '반품·차감 유형 코드', 'Vendor Return Type Code', n=30, ck='CK (값 목록), CK (테이블 수준)', desc='WC-228 A, WC-226 A.'),
  fk('DELIVERY_RECEIPT_ID', '납품 수령 기록 식별 번호', 'Delivery Receipt Identifier', P + 'DELIVERY_RECEIPT', 'Y', desc='검사 불합격 근거. 미입고 반송이면 NULL.'),
 ]),
 ('귀책', [
  cd('FAULT_CD', '귀책 구분 코드', 'Fault Code', n=30, ck='CK (값 목록), CK (테이블 수준)', desc='WC-262 A.'),
  yn('SUBCONTRACT_ACT_APPLIED_YN', '하도급법 적용 여부', 'Subcontract Act Applied', 'N', '발주 사본.'),
  txt('RETURN_REASON_DESC', '반품·차감 사유', 'Return Reason Description', 334, '', null='N'),
 ]),
 ('수량·금액', [
  cnt('RETURN_QTY', '반품 수량', 'Return Quantity', '반품 없이 차감이면 0.'),
  cur(desc='발주 통화 사본.'),
  fx('DEDUCTION_AMT', '차감 금액 (거래 통화)', 'Deduction Amount', '대체 납품·미입고 반송이면 0 (CHECK).', ck='CK (0 이상), CK (테이블 수준)'),
  txt('STOCK_LEDGER_KEY_VAL', '재고 처분 원장 키', 'Inventory Disposal Ledger Key', 100, '재고 원장 `VENDOR_RETURN` 행 키 (값 참조). 미입고 반송·반품 없이 차감이면 NULL.'),
  fk('REPLACEMENT_INBOUND_PLAN_ID', '대체 납품 입고 예정 식별 번호', 'Replacement Inbound Plan Identifier', 'INV_INBOUND_PLAN', 'Y', desc='반품 후 대체 납품이면 필수 (CHECK).'),
 ]),
 ('합의', [
  ts('SUPPLIER_AGREED_AT', '협력사 합의 일시', 'Supplier Agreed At', ''),
  adm('PROCESSED_ADMIN_USER_ID', '처리 관리자 식별 번호', 'Processed Administrator Identifier', '', null='N'),
 ]),
 ],
 idx=['IX `IX_SCM_VENDOR_RETURN_SUPPLIER_VENDOR_ID` (`SUPPLIER_VENDOR_ID`, FK)', 'IX `IX_SCM_VENDOR_RETURN_ORDER_LINE_ID` (`PURCHASE_ORDER_LINE_ID`, FK)', 'IX `IX_SCM_VENDOR_RETURN_DELIVERY_RECEIPT_ID` (`DELIVERY_RECEIPT_ID`, FK)',
      'IX `IX_SCM_VENDOR_RETURN_REPLACEMENT_INBOUND_PLAN_ID` (`REPLACEMENT_INBOUND_PLAN_ID`, FK)', 'IX `IX_SCM_VENDOR_RETURN_PROCESSED_ADMIN_USER_ID` (`PROCESSED_ADMIN_USER_ID`, FK)'],
 check=['`SUBCONTRACT_ACT_APPLIED_YN = \'N\' OR FAULT_CD NOT IN (\'COMPANY_MATERIAL_DEFECT\', \'COMPANY_MATERIAL_DELAY\')` (부당 반품·감액 금지, 하도급법 10조 2항)',
        '`(VENDOR_RETURN_TYPE_CD = \'RETURN_REPLACE\') = (REPLACEMENT_INBOUND_PLAN_ID IS NOT NULL)`',
        '`VENDOR_RETURN_TYPE_CD NOT IN (\'RETURN_REPLACE\', \'UNRECEIVED_RETURN\') OR DEDUCTION_AMT = 0`',
        '`VENDOR_RETURN_TYPE_CD NOT IN (\'RETURN_DEDUCT\', \'DEDUCT_ONLY\') OR DEDUCTION_AMT > 0`',
        '`(VENDOR_RETURN_TYPE_CD = \'DEDUCT_ONLY\') = (RETURN_QTY = 0)`'])

# =========================================================== 18. 환율
table(t='EXCHANGE_RATE', ko='환율', en='Exchange Rate',
 desc='통화 × 환율 유형 × 적용 시작일 1행 (WC-231 A). 매매기준율은 매일(은행 고시), 과세환율은 주간(관세청 고시, 신고일이 속한 주의 전주 기준환율 평균, 관세법 18조). 쓰는 행은 환율 값과 기준 일자를 사본으로 둔다. '
      '예: 2026-10-02 USD 매매기준율 1,382.40원, 2026-09-27~10-03 USD 과세환율 1,379.10원. JPY는 100엔 단위.',
 basis='선행 3, WC-230 A, WC-231 A, WC-265 A, 관세법 18조', pk='대리 PK `EXCHANGE_RATE_ID` `AUTO_INCREMENT`', delete='지우지 않는다', part='없음', keep=_BOOK,
 cols=[
 ('식별', [
  ('EXCHANGE_RATE_ID', '환율 고유 식별 번호', 'Exchange Rate Unique Identifier', ID, 'N', '', 'PK', ''),
  cur(desc='KRW 행은 두지 않는다 (CHECK).'),
  cd('EXCHANGE_RATE_TYPE_CD', '환율 유형 코드', 'Exchange Rate Type Code', n=20, desc='매매기준율·과세환율.'),
  dt('APPLY_START_DT', '적용 시작 일자', 'Apply Start Date', '', null='N'),
  dt('APPLY_END_DT', '적용 종료 일자', 'Apply End Date', '매매기준율은 같은 날, 과세환율은 그 주 토요일.', null='N', ck='CK (테이블 수준)'),
 ]),
 ('환율', [
  rate('EXCHANGE_RATE_VAL', '환율', 'Exchange Rate', '환율 단위 수량당 원화. 예: 1382.4000.', null='N'),
  ('RATE_UNIT_QTY', '환율 단위 수량', 'Rate Unit Quantity', 'INT', 'N', '1', 'CK (1 또는 100)', '통화 공통코드 `ATTR2` 사본 (JPY 100).'),
  cd('RATE_SOURCE_CD', '환율 출처 코드', 'Rate Source Code', n=20, desc='은행 고시·관세청 고시.'),
  cd('RATE_INPUT_METHOD_CD', '입력 방법 코드', 'Rate Input Method Code', n=20, desc='배치 수집·수기 (WC-255 A 환율 수집).'),
 ]),
 ],
 idx=['UK `UK_SCM_EXCHANGE_RATE_CURRENCY_TYPE_START` (`CURRENCY_CD`, `EXCHANGE_RATE_TYPE_CD`, `APPLY_START_DT`)'],
 check=['`CURRENCY_CD <> \'KRW\'`', '`APPLY_START_DT <= APPLY_END_DT`'])

# =========================================================== 19. 선적 (통관 포함)
table(t='CARGO_SHIPMENT', ko='선적 (통관 포함)', en='Import Shipment',
 desc='해외 생산품의 B/L 1건 = 1행. 포워더, 운송 수단, 출항·도착, 그리고 수입신고(관세·수입 부가세)를 같은 행에 둔다 (WC-233 A, WC-234 A). 한 B/L을 나눠 신고하면 선적 행을 나눈다. '
      '과세가격 구성(상품 대가, 수입항까지 운임·보험료, 해외 공장에 무상 지급한 사급 자재, 기타 가산)은 JSON으로 남긴다 (관세법 30조 1항, WC-265 A). '
      '예: B/L HCMBSN26100801, 10-08 호찌민 출항, 10-15 부산 도착, 신고 10-16, 과세가격 13,570,344원, 관세 1,764,144원, 수입 부가세 1,533,448원.',
 basis='WC-231 A, WC-233 A, WC-234 A, WC-237 A, WC-265 A, 관세법 18조·30조·시행령 3조', pk='대리 PK `SHIPMENT_ID` `AUTO_INCREMENT`. B/L 번호 UK',
 delete='지우지 않는다', part='없음', keep='수입신고 수리일부터 5년(관세법 시행령 3조 1항 1호)과 해외 거래 서류 정책값(84개월) 중 긴 쪽 (WC-264 A)',
 cols=[
 ('식별', [
  ('SHIPMENT_ID', '선적 고유 식별 번호', 'Shipment Unique Identifier', ID, 'N', '', 'PK', ''),
  txt('BL_NO', 'B/L 번호', 'Bill of Lading Number', 30, '항공이면 AWB 번호.', null='N'),
  fk('FORWARDER_VENDOR_ID', '포워더 식별 번호', 'Forwarder Vendor Identifier', 'SYS_EXTERNAL_VENDOR', desc='외부 업체 유형 `FORWARDER` (시스템 SY-66 A). 유형은 앱 검사 + 매일 검증.'),
  cd('TRANSPORT_MODE_CD', '운송 수단 코드', 'Transport Mode Code', n=20, desc='해상·항공·특송.'),
 ]),
 ('운송', [
  txt('LOADING_PORT_NM', '선적항', 'Loading Port', 34, ''),
  txt('DISCHARGE_PORT_NM', '도착항', 'Discharge Port', 34, ''),
  ts('DEPARTED_AT', '출항 일시', 'Departed At', 'FOB·CIF 매입 확정 시점 (WC-240 A).', null='N'),
  ts('ETA_AT', '도착 예정 일시', 'Estimated Arrival At', '바뀌면 입고 예정일 변경으로 이어진다 (WC-233 A).'),
  ts('ARRIVED_AT', '도착 일시', 'Arrived At', ''),
  cnt('CONTAINER_CNT', '컨테이너 수', 'Container Count', '', null='Y'),
  cnt('BOX_CNT', '박스 수', 'Box Count', '', null='Y'),
 ]),
 ('통관', [
  txt('IMPORT_DECLARATION_NO', '수입신고번호', 'Import Declaration Number', 20, '신고하면 채운다 (UK).'),
  dt('DECLARED_DT', '수입신고 일자', 'Declared Date', '', ck='CK (테이블 수준)'),
  dt('CLEARED_DT', '수입신고 수리 일자', 'Cleared Date', '보관 기산 (관세법 시행령 3조).'),
  fk('CUSTOMS_EXCHANGE_RATE_ID', '과세환율 식별 번호', 'Customs Exchange Rate Identifier', P + 'EXCHANGE_RATE', 'Y', desc='신고일이 속한 주의 과세환율 행 (WC-231 A).'),
  rate('CUSTOMS_EXCHANGE_RATE_VAL', '과세환율 사본', 'Customs Exchange Rate Copy', ''),
  won('CUSTOMS_VALUE_KRW_AMT', '과세가격 (원화)', 'Customs Value KRW', '', null='Y', ck='CK (0 이상)'),
  won('CUSTOMS_DUTY_AMT', '관세', 'Customs Duty Amount', '원가에 든다 (WC-236 A, WC-237 A).', null='Y', ck='CK (0 이상)'),
  won('IMPORT_VAT_AMT', '수입 부가세', 'Import VAT Amount', '매입세액 공제 대상. 정산 월 부가세의 수입 매입 줄(`IMPORT_PURCHASE`, 수리 일자의 달)이 읽는다 (정산 WC-71 A).', null='Y', ck='CK (0 이상)'),
  txt('IMPORT_TAX_INVOICE_NO', '수입세금계산서 번호', 'Import Tax Invoice Number', 40, '세관장이 발급 (부가가치세법 35조).'),
  fk('CUSTOMS_BROKER_VENDOR_ID', '관세사 식별 번호', 'Customs Broker Vendor Identifier', 'SYS_EXTERNAL_VENDOR', 'Y', desc='외부 업체 유형 `CUSTOMS_BROKER` (시스템 SY-66 A). 유형은 앱 검사 + 매일 검증.'),
  js('HS_CODE_JSON', '품목별 세번·관세율', 'HS Code List', '예: [{"세번":"6201.40","관세율":13}].'),
  js('CUSTOMS_VALUE_COMPOSITION_JSON', '과세가격 구성', 'Customs Value Composition',
     '선적 상품 행별 상품 대가·운임·보험료·사급 자재 가산액(근거 자재 원장 행 ID)·기타 가산·과세가격. 합계 = 신고 과세가격 (앱 검사, 관세법 30조 1항 3·6호, WC-265 A).'),
 ]),
 ],
 idx=['UK `UK_SCM_CARGO_SHIPMENT_BL_NO` (`BL_NO`)', 'UK `UK_SCM_CARGO_SHIPMENT_IMPORT_DECLARATION_NO` (`IMPORT_DECLARATION_NO`)', 'IX `IX_SCM_CARGO_SHIPMENT_FORWARDER_VENDOR_ID` (`FORWARDER_VENDOR_ID`, FK)',
      'IX `IX_SCM_CARGO_SHIPMENT_CUSTOMS_EXCHANGE_RATE_ID` (`CUSTOMS_EXCHANGE_RATE_ID`, FK)', 'IX `IX_SCM_CARGO_SHIPMENT_CUSTOMS_BROKER_VENDOR_ID` (`CUSTOMS_BROKER_VENDOR_ID`, FK)'],
 check=['`IMPORT_DECLARATION_NO IS NULL OR (DECLARED_DT IS NOT NULL AND CUSTOMS_EXCHANGE_RATE_VAL IS NOT NULL AND CUSTOMS_VALUE_KRW_AMT IS NOT NULL AND CUSTOMS_DUTY_AMT IS NOT NULL AND IMPORT_VAT_AMT IS NOT NULL AND CUSTOMS_BROKER_VENDOR_ID IS NOT NULL)` (신고하면 통관 칸 필수)'])

# =========================================================== 20. 선적 상품
table(t='CARGO_SHIPMENT_ITEM', ko='선적 상품', en='Import Shipment Item',
 desc='선적 × 입고 예정(납품 차수) 1행: 실린 수량. 한 선적에 여러 발주 납품이, 한 납품이 여러 선적에 나뉘어 실린다 (N:M, WC-233 A). FOB·CIF 매입 확정과 부대비 배분이 이 행을 기준으로 한다. 예: 코트 60장(입고 예정 #31), 니트 120장(#35).',
 basis='WC-233 A, WC-237 A, WC-240 A', pk='대리 PK `SHIPMENT_ITEM_ID` `AUTO_INCREMENT`', delete='지우지 않는다', part='없음', keep='선적과 같다',
 cols=[
 ('식별', [
  ('SHIPMENT_ITEM_ID', '선적 상품 고유 식별 번호', 'Shipment Item Unique Identifier', ID, 'N', '', 'PK', ''),
  fk('SHIPMENT_ID', '선적 식별 번호', 'Shipment Identifier', P + 'CARGO_SHIPMENT'),
  fk('INBOUND_PLAN_ID', '입고 예정 식별 번호', 'Inbound Plan Identifier', 'INV_INBOUND_PLAN'),
  fk('PURCHASE_ORDER_LINE_ID', '발주 라인 식별 번호', 'Purchase Order Line Identifier', P + 'PURCHASE_ORDER_LINE', desc='입고 예정의 발주 라인과 같다 (매일 검증).'),
 ]),
 ('수량', [cnt('SHIPPED_QTY', '선적 수량', 'Shipped Quantity', '0 초과. 입고 예정별 합계 ≤ 예정 수량 (앱 검사).')]),
 ],
 idx=['UK `UK_SCM_CARGO_SHIPMENT_ITEM_SHIPMENT_PLAN` (`SHIPMENT_ID`, `INBOUND_PLAN_ID`)', 'IX `IX_SCM_CARGO_SHIPMENT_ITEM_INBOUND_PLAN_ID` (`INBOUND_PLAN_ID`, FK)', 'IX `IX_SCM_CARGO_SHIPMENT_ITEM_ORDER_LINE_ID` (`PURCHASE_ORDER_LINE_ID`, FK)'],
 check=['`SHIPPED_QTY > 0`'])

# =========================================================== 21. 입고 원가
table(t='RECEIPT_COST', ko='입고 원가 (확정 매입 단가)', en='Receipt Cost',
 desc='재고 입고 예정(판매 상품·사은품·운영자재) 1건 또는 자재 원장 입고 행 1건에 1행: 상품 대가(외화·환율·원화) + 임가공 사급 자재 사용 원가 + 부대비 배분 = 확정 원화 단가 (WC-236 A, WC-239 A). '
      '정산 품목 월 원가(월 총평균)가 재고 입고 원장 → 입고 예정 → 이 행으로 단가를 읽는다 (재고 6-5 A, 정산 WC-45 A·WC-60 A). 청구가 오지 않은 부대비가 있으면 임시로 두고 확정하지 않는다. 표준 비율은 시뮬레이션 전용이라 여기에 쓰지 않는다(기준값-4차 A, WC-238 A 변경). 임시인 채로 달을 닫는 방법은 WC-454로 여쭙는다. 마감 뒤에 온 청구는 정산 조정 원장으로 넘긴다. '
      '예: 코트 2차 60장 — 상품 대가 USD 62 × 1,380.00 = 85,560원, 운임 2,300원, 관세 11,100원 → 98,960원.',
 basis='재고 6-5 A, 정산 WC-45 A·WC-48 A·WC-60 A, WC-236 A~WC-239 A, WC-265 A', pk='대리 PK `RECEIPT_COST_ID` `AUTO_INCREMENT`', delete='지우지 않는다. 확정 뒤에는 고치지 않는다', part='없음', keep=_BOOK,
 cols=[
 ('식별', [
  ('RECEIPT_COST_ID', '입고 원가 고유 식별 번호', 'Receipt Cost Unique Identifier', ID, 'N', '', 'PK', ''),
  fk('INBOUND_PLAN_ID', '입고 예정 식별 번호', 'Inbound Plan Identifier', 'INV_INBOUND_PLAN', 'Y', extra='CK (테이블 수준)', desc='판매 상품·사은품·운영자재 (UK). 자재 원장 입고 행과 ' + _ONE),
  fk('MATERIAL_LEDGER_ID', '자재 원장 입고 행 식별 번호', 'Material Ledger Inbound Identifier', P + 'MATERIAL_LEDGER', 'Y', desc='원단·부자재 (UK, WC-239 A).'),
  fk('PURCHASE_ORDER_LINE_ID', '발주 라인 식별 번호', 'Purchase Order Line Identifier', P + 'PURCHASE_ORDER_LINE'),
  cd('COST_STATUS_CD', '원가 상태 코드', 'Cost Status Code', n=20, d="'PROVISIONAL'", ck='CK (값 목록), CK (테이블 수준)', desc='임시·확정 (WC-238 A).'),
 ]),
 ('상품 대가', [
  qty('RECEIPT_QTY', '입고 수량', 'Receipt Quantity', '입고 예정 입고 수량 또는 자재 입고 수량.', ck='CK (0 초과)'),
  cur(desc='발주 통화 사본.'),
  fx('GOODS_FOREIGN_AMT', '상품 대가 (거래 통화)', 'Goods Amount in Trade Currency', '라인 단가 × 입고 수량.', ck='CK (0 이상)'),
  rate('GOODS_EXCHANGE_RATE_VAL', '상품 대가 환율', 'Goods Exchange Rate', '선적일(국내는 입고일) 매매기준율 사본. 원화면 NULL (WC-236 A, [확인 필요: 회계]).'),
  dt('GOODS_RATE_BASE_DT', '상품 대가 환율 기준 일자', 'Goods Rate Base Date', '', ck='CK (테이블 수준)'),
  won0('GOODS_KRW_AMT', '상품 대가 (원화)', 'Goods KRW Amount', ''),
 ]),
 ('원가 가산', [
  won0('PROVIDED_MATERIAL_COST_AMT', '사급 자재 사용 원가', 'Provided Material Cost Amount', '임가공(CMT)이면 자재 원장 생산 사용 행 원가 중 이 입고분 (반영 해석: 발주 수량 비율). 아니면 0 (WC-236 A).'),
  js('LANDED_COST_JSON', '부대비 유형별 배분액', 'Landed Cost Allocation by Type', '유형별 원화 금액과 근거 청구 ID (WC-237 A). 예: {"SEA_FREIGHT":{"금액":138000,"청구":[51]}}.'),
  won0('LANDED_COST_AMT', '부대비 배분 합계', 'Landed Cost Amount', 'JSON 금액 합계 (앱 검사).'),
  won0('TOTAL_COST_AMT', '확정 원가 합계', 'Total Cost Amount', '상품 대가 + 사급 자재 + 부대비 (CHECK).'),
  ('CONFIRMED_UNIT_COST_AMT', '확정 원화 단가', 'Confirmed Unit Cost KRW', UNIT, 'N', '0', 'CK (0 이상)', '확정 원가 합계 ÷ 입고 수량. 정산 월 총평균의 입고 단가 (정산 WC-45 A). ' + _UNIT_EX),
  ts('CONFIRMED_AT', '확정 일시', 'Confirmed At', '확정이면 필수 (CHECK).', ck='CK (테이블 수준)'),
 ]),
 ],
 idx=['UK `UK_SCM_RECEIPT_COST_INBOUND_PLAN_ID` (`INBOUND_PLAN_ID`)', 'UK `UK_SCM_RECEIPT_COST_MATERIAL_LEDGER_ID` (`MATERIAL_LEDGER_ID`)', 'IX `IX_SCM_RECEIPT_COST_ORDER_LINE_ID` (`PURCHASE_ORDER_LINE_ID`, FK)'],
 check=['`(INBOUND_PLAN_ID IS NULL) <> (MATERIAL_LEDGER_ID IS NULL)` (대상 하나, WC-239 A)',
        '`TOTAL_COST_AMT = GOODS_KRW_AMT + PROVIDED_MATERIAL_COST_AMT + LANDED_COST_AMT`',
        '`(GOODS_EXCHANGE_RATE_VAL IS NULL) = (GOODS_RATE_BASE_DT IS NULL) AND (CURRENCY_CD = \'KRW\') = (GOODS_EXCHANGE_RATE_VAL IS NULL)`',
        '`(COST_STATUS_CD = \'CONFIRMED\') = (CONFIRMED_AT IS NOT NULL)`'])

# =========================================================== 22. 부대비 청구
table(t='LANDED_COST_CHARGE', ko='부대비 청구', en='Landed Cost Charge',
 desc='운임·통관 수수료·관세·보험·검품비 청구 1건 = 1행 (WC-237 A). 대상은 선적(해외) 또는 발주(국내 운송·검품). 배분 기준은 비용 유형 공통코드 `ATTR1`(관세·보험 = 과세가격 비율, 운임·통관 수수료·검품비 = 수량 비율)이고 결과는 입고 원가 행 JSON에 남긴다. '
      '정산 월 마감 뒤 온 청구는 이 행에 늦은 청구 표시를 두고 정산 조정 원장으로 넘긴다 (WC-238 A). 예: B/L HCMBSN26100801 해상 운임 USD 600 (포워더), 관세 1,764,144원.',
 basis='WC-237 A, WC-238 A, 정산 WC-48 A', pk='대리 PK `LANDED_COST_CHARGE_ID` `AUTO_INCREMENT`', delete='지우지 않는다', part='없음', keep=_BOOK,
 cols=[
 ('식별', [
  ('LANDED_COST_CHARGE_ID', '부대비 청구 고유 식별 번호', 'Landed Cost Charge Unique Identifier', ID, 'N', '', 'PK', ''),
  fk('BILLING_VENDOR_ID', '청구 업체 식별 번호', 'Billing Vendor Identifier', 'SYS_EXTERNAL_VENDOR', desc='포워더·관세사·검사 업체·협력사. 관세는 관세사 대납 청구.'),
  cd('LANDED_COST_TYPE_CD', '부대비 유형 코드', 'Landed Cost Type Code', n=20, desc='`ATTR1` 배분 기준 (WC-237 A).'),
  fk('SHIPMENT_ID', '선적 식별 번호', 'Shipment Identifier', P + 'CARGO_SHIPMENT', 'Y', extra='CK (테이블 수준)', desc='발주와 ' + _ONE),
  fk('PURCHASE_ORDER_ID', '발주 식별 번호', 'Purchase Order Identifier', P + 'PURCHASE_ORDER', 'Y'),
 ]),
 ('금액', [
  cur(),
  fx('CHARGE_FOREIGN_AMT', '청구 금액 (청구 통화)', 'Charge Amount', '', ck='CK (0 이상)'),
  rate('EXCHANGE_RATE_VAL', '환율 사본', 'Exchange Rate Copy', '청구일 매매기준율. 원화면 NULL (CHECK).'),
  won0('CHARGE_KRW_AMT', '청구 금액 (원화)', 'Charge KRW Amount', ''),
  txt('EVIDENCE_NO', '청구 증빙 번호', 'Evidence Number', 40, '세금계산서·인보이스 번호.'),
  dt('BILLED_DT', '청구 일자', 'Billed Date', '', null='N'),
 ]),
 ('배분', [
  ts('ALLOCATED_AT', '배분 일시', 'Allocated At', '입고 원가 행에 넣은 시각.'),
  yn('LATE_CHARGE_YN', '늦은 청구 여부', 'Late Charge', 'N', '대상 입고 원가가 이미 확정된 뒤 온 청구면 Y. 차이는 정산 조정 원장 (WC-238 A).'),
  txt('SETTLEMENT_ADJUSTMENT_KEY_VAL', '정산 조정 원장 키', 'Settlement Adjustment Ledger Key', 100, '늦은 청구면 정산 손실·조정 원장 행 키 `LANDED_COST:{부대비 청구 ID}`(조정 유형 `LATE_LANDED_COST`, 값 참조, 정산 WC-68 A).'),
 ]),
 ],
 idx=['IX `IX_SCM_LANDED_COST_CHARGE_BILLING_VENDOR_ID` (`BILLING_VENDOR_ID`, FK)', 'IX `IX_SCM_LANDED_COST_CHARGE_SHIPMENT_ID` (`SHIPMENT_ID`, FK)', 'IX `IX_SCM_LANDED_COST_CHARGE_PURCHASE_ORDER_ID` (`PURCHASE_ORDER_ID`, FK)'],
 check=['`(SHIPMENT_ID IS NULL) <> (PURCHASE_ORDER_ID IS NULL)`', '`(CURRENCY_CD = \'KRW\') = (EXCHANGE_RATE_VAL IS NULL)`'])

# =========================================================== 23. 매입 확정 원장
table(t='PURCHASE_LEDGER', ko='매입 확정 원장', en='Purchase Ledger',
 desc='협력사에 갚을 돈의 증감 1건 = 1행: 매입 확정, 차감, 선급 상계, 정정(반대 행) (WC-240 A, WC-242 A, WC-243 A). 확정 시점은 인도 조건으로 정한다(FOB·CIF = 출항, DDP·국내 = 입고). 지급 건이 정해지면 그 FK를 채운다 (WC-241 A). '
      '차감 행은 근거(업체 반품, 납기 확인, 발주 변경) 하나와 협력사 합의, 하도급 적용이면 위탁 때 적은 감액 조건 키와 감액 서면(사전 발급)이 필수다 (하도급법 11조, WC-262 A). '
      '예: 사이공가먼트 10-08 출항 확정 USD 3,720, 선급 상계 −USD 1,116 → 잔금 USD 2,604.',
 basis='WC-240 A~WC-243 A, WC-262 A, 하도급법 11조·시행령 7조의2', pk='대리 PK `PURCHASE_LEDGER_ID` `AUTO_INCREMENT`', delete='지우지 않고 반대 행으로 정정 (선행 4)', part='없음', keep=_BOOK,
 cols=[
 ('식별', [
  ('PURCHASE_LEDGER_ID', '매입 확정 원장 고유 식별 번호', 'Purchase Ledger Unique Identifier', ID, 'N', '', 'PK', ''),
  ('LEDGER_KEY_VAL', '원장 중복 방지 키', 'Ledger Idempotency Key', 'VARCHAR(100)', 'N', '', 'UK',
   '형식: `CONFIRM:{INBOUND 또는 SHIPMENT 또는 MATERIAL}:{대상 ID}`, `DEDUCT:{업체 반품 ID 또는 DELAY:{납기 확인 ID} 또는 CHANGE:{발주 변경 ID}}`, `OFFSET:{선급 지급 건 ID}:{발주 라인 ID}`, `CORRECT:{원래 원장 ID}`.'),
  cd('PURCHASE_LEDGER_EVENT_CD', '매입 원장 사건 코드', 'Purchase Ledger Event Code', n=20, ck='CK (값 목록), CK (테이블 수준)', desc='WC-240 A.'),
  fk('SUPPLIER_VENDOR_ID', '협력사 식별 번호', 'Supplier Vendor Identifier', P + 'SUPPLIER'),
  fk('PURCHASE_ORDER_LINE_ID', '발주 라인 식별 번호', 'Purchase Order Line Identifier', P + 'PURCHASE_ORDER_LINE'),
 ]),
 ('확정 대상', [
  fk('INBOUND_PLAN_ID', '입고 예정 식별 번호', 'Inbound Plan Identifier', 'INV_INBOUND_PLAN', 'Y', extra='CK (테이블 수준)', desc='국내·DDP 판매 상품·사은품·운영자재. 확정 행은 세 대상 중 ' + _ONE),
  fk('SHIPMENT_ITEM_ID', '선적 상품 식별 번호', 'Shipment Item Identifier', P + 'CARGO_SHIPMENT_ITEM', 'Y', desc='FOB·CIF.'),
  fk('MATERIAL_LEDGER_ID', '자재 원장 입고 행 식별 번호', 'Material Ledger Inbound Identifier', P + 'MATERIAL_LEDGER', 'Y', desc='원단·부자재.'),
 ]),
 ('금액', [
  qty('LEDGER_QTY', '수량', 'Ledger Quantity', '확정은 +, 차감 중 반품은 −, 금액만 차감·상계는 0.', ck='CK (테이블 수준)'),
  cur(desc='발주 통화 사본.'),
  fx('FOREIGN_AMT', '금액 (거래 통화)', 'Amount in Trade Currency', '확정은 +, 차감·상계는 − (CHECK). 정정은 원래 행의 반대 부호.', ck='CK (테이블 수준)'),
  rate('EXCHANGE_RATE_VAL', '환율 사본', 'Exchange Rate Copy', '확정 시점 매매기준율. 원화면 NULL. 송금 때 차이는 정산 손실·조정 원장 환차손익 `FX:{지급 건 ID}`(정산 WC-69 A).'),
  won('KRW_AMT', '원화 금액', 'KRW Amount', '', ck='CK (테이블 수준)'),
  ts('OCCURRED_AT', '발생 일시', 'Occurred At', '확정은 출항 또는 입고 일시.', null='N'),
 ]),
 ('차감 근거', [
  cd('DEDUCTION_REASON_CD', '차감 사유 코드', 'Deduction Reason Code', 'Y', n=20, ck='CK (값 목록), CK (테이블 수준)', desc='차감 행이면 필수 (CHECK, WC-243 A).'),
  fk('VENDOR_RETURN_ID', '업체 반품·차감 식별 번호', 'Vendor Return Identifier', P + 'VENDOR_RETURN', 'Y', desc='불량 차감 근거.'),
  fk('DELIVERY_CONFIRMATION_ID', '납기 확인 식별 번호', 'Delivery Confirmation Identifier', P + 'DELIVERY_CONFIRMATION', 'Y', desc='지연 배상 근거.'),
  fk('PURCHASE_ORDER_CHANGE_ID', '발주 변경 식별 번호', 'Purchase Order Change Identifier', P + 'PURCHASE_ORDER_CHANGE', 'Y', desc='합의 감액 근거.'),
  txt('DEDUCTION_CONDITION_KEY_VAL', '근거 감액 조건 키', 'Deduction Condition Key', 30, '발주 감액 조건 JSON의 키. 하도급 적용이고 합의 감액이 아니면 필수 (CHECK, 하도급법 11조 2항 1호).'),
  yn('SUBCONTRACT_ACT_APPLIED_YN', '하도급법 적용 여부', 'Subcontract Act Applied', 'N', '발주 사본.'),
  ts('SUPPLIER_AGREED_AT', '협력사 합의 일시', 'Supplier Agreed At', '차감 행이면 필수 (CHECK).'),
  ts('DEDUCTION_NOTICE_ISSUED_AT', '감액 서면 발급 일시', 'Deduction Notice Issued At', '하도급 적용 차감이면 필수. 그 차감이 든 지급 건 지급일 이하 (앱 검사 + 매일 검증, 하도급법 11조 3항).'),
  txt('DEDUCTION_NOTICE_FILE_PATH_VAL', '감액 서면 경로', 'Deduction Notice File Path', 500, '사유·기준, 물량, 금액, 방법, 정당성 입증 사항 (시행령 7조의2).'),
 ]),
 ('상계·지급·정정', [
  fk('PREPAYMENT_SUPPLIER_PAYMENT_ID', '상계 선급 지급 건 식별 번호', 'Offset Prepayment Identifier', P + 'SUPPLIER_PAYMENT', 'Y', desc='선급 상계 행이면 필수 (CHECK, WC-242 A).'),
  fk('SUPPLIER_PAYMENT_ID', '지급 건 식별 번호', 'Supplier Payment Identifier', P + 'SUPPLIER_PAYMENT', 'Y', desc='이 행을 지급에 넣은 지급 건 (WC-241 A).'),
  fk('ORIGINAL_PURCHASE_LEDGER_ID', '원래 원장 식별 번호', 'Original Purchase Ledger Identifier', P + 'PURCHASE_LEDGER', 'Y', desc='정정 행이면 필수 (CHECK).'),
 ]),
 ],
 idx=['UK `UK_SCM_PURCHASE_LEDGER_LEDGER_KEY_VAL` (`LEDGER_KEY_VAL`)', 'IX `IX_SCM_PURCHASE_LEDGER_SUPPLIER_PAYMENT` (`SUPPLIER_VENDOR_ID`, `SUPPLIER_PAYMENT_ID`) (지급 건 만들기, FK)',
      'IX `IX_SCM_PURCHASE_LEDGER_ORDER_LINE_ID` (`PURCHASE_ORDER_LINE_ID`, FK)', 'IX `IX_SCM_PURCHASE_LEDGER_INBOUND_PLAN_ID` (`INBOUND_PLAN_ID`, FK)', 'IX `IX_SCM_PURCHASE_LEDGER_SHIPMENT_ITEM_ID` (`SHIPMENT_ITEM_ID`, FK)',
      'IX `IX_SCM_PURCHASE_LEDGER_MATERIAL_LEDGER_ID` (`MATERIAL_LEDGER_ID`, FK)', 'IX `IX_SCM_PURCHASE_LEDGER_VENDOR_RETURN_ID` (`VENDOR_RETURN_ID`, FK)', 'IX `IX_SCM_PURCHASE_LEDGER_DELIVERY_CONFIRMATION_ID` (`DELIVERY_CONFIRMATION_ID`, FK)',
      'IX `IX_SCM_PURCHASE_LEDGER_ORDER_CHANGE_ID` (`PURCHASE_ORDER_CHANGE_ID`, FK)', 'IX `IX_SCM_PURCHASE_LEDGER_PREPAYMENT_ID` (`PREPAYMENT_SUPPLIER_PAYMENT_ID`, FK)', 'IX `IX_SCM_PURCHASE_LEDGER_SUPPLIER_PAYMENT_ID` (`SUPPLIER_PAYMENT_ID`, FK)', 'IX `IX_SCM_PURCHASE_LEDGER_ORIGINAL` (`ORIGINAL_PURCHASE_LEDGER_ID`, FK)'],
 check=['`PURCHASE_LEDGER_EVENT_CD <> \'CONFIRM\' OR ((INBOUND_PLAN_ID IS NOT NULL) + (SHIPMENT_ITEM_ID IS NOT NULL) + (MATERIAL_LEDGER_ID IS NOT NULL) = 1 AND FOREIGN_AMT >= 0 AND LEDGER_QTY > 0)` (확정 대상 하나)',
        '`PURCHASE_LEDGER_EVENT_CD NOT IN (\'DEDUCTION\', \'PREPAYMENT_OFFSET\') OR FOREIGN_AMT < 0`',
        '`(PURCHASE_LEDGER_EVENT_CD = \'DEDUCTION\') = (DEDUCTION_REASON_CD IS NOT NULL AND SUPPLIER_AGREED_AT IS NOT NULL AND (VENDOR_RETURN_ID IS NOT NULL) + (DELIVERY_CONFIRMATION_ID IS NOT NULL) + (PURCHASE_ORDER_CHANGE_ID IS NOT NULL) = 1)` (차감 근거 하나, WC-243 A)',
        '`PURCHASE_LEDGER_EVENT_CD <> \'DEDUCTION\' OR SUBCONTRACT_ACT_APPLIED_YN = \'N\' OR (DEDUCTION_NOTICE_ISSUED_AT IS NOT NULL AND (DEDUCTION_REASON_CD = \'AGREED_REDUCTION\' OR DEDUCTION_CONDITION_KEY_VAL IS NOT NULL))` (하도급 감액은 서면과 사전 조건, WC-262 A)',
        '`(PURCHASE_LEDGER_EVENT_CD = \'PREPAYMENT_OFFSET\') = (PREPAYMENT_SUPPLIER_PAYMENT_ID IS NOT NULL)`',
        '`(PURCHASE_LEDGER_EVENT_CD = \'CORRECTION\') = (ORIGINAL_PURCHASE_LEDGER_ID IS NOT NULL)`'])

# =========================================================== 24. 지급 건
table(t='SUPPLIER_PAYMENT', ko='협력사 지급 건', en='Supplier Payment',
 desc='협력사에 보내는 돈 1건 = 1행: 선급·잔금·월 정산·지연 이자 (WC-241 A, WC-242 A, WC-263 A). 법정 지급 기한은 하도급 적용 협력사만이고 기산은 수령일 또는 약정 세금계산서 발행일이다 (하도급법 13조 1항). '
      '재무 담당이 지급을 요청하고 다른 사람인 재무 승인자가 승인한다 (WC-268 A). 송금은 기업 뱅킹에서 하고(시스템 밖), 완료는 정산 계좌 거래 대사가 "생산 협력사 대금"으로 확인한다 (WC-244 A, 정산 WC-39 A). 증빙(세금계산서·인보이스)은 이 행에 둔다 (WC-245 A). '
      '예: 한빛어패럴 10월 월 정산 9,120,000원, 기산 10-31, 법정 기한 12-30, 약정 지급일 11-30.',
 basis='정산 WC-39 A·WC-52 A, WC-241 A~WC-245 A, WC-263 A, WC-268 A, 하도급법 13조·시행령 6조 1항 3·4호', pk='대리 PK `SUPPLIER_PAYMENT_ID` `AUTO_INCREMENT`. 지급 번호 UK', delete='상태로 처리 (취소)', part='없음', keep=_BOOK,
 cols=[
 ('식별', [
  ('SUPPLIER_PAYMENT_ID', '지급 건 고유 식별 번호', 'Supplier Payment Unique Identifier', ID, 'N', '', 'PK', ''),
  ('SUPPLIER_PAYMENT_NO', '지급 번호', 'Supplier Payment Number', 'VARCHAR(12)', 'N', '', 'UK, CK (형식)', '`SP` + YYMM + `-` + 순번 4자리 (발주 번호와 같은 방식, 반영 해석). 이체 참조 번호로 은행 적요에 넣어 대사에 쓴다 (정산 WC-70 A). 재사용 금지 유형 `SUPPLIER_PAYMENT_NO` (시스템 SY-66 A).'),
  fk('SUPPLIER_VENDOR_ID', '협력사 식별 번호', 'Supplier Vendor Identifier', P + 'SUPPLIER'),
  cd('SUPPLIER_PAYMENT_TYPE_CD', '지급 건 유형 코드', 'Supplier Payment Type Code', n=20, ck='CK (값 목록), CK (테이블 수준)', desc='WC-241 A, WC-263 A.'),
  cd('SUPPLIER_PAYMENT_STATUS_CD', '지급 건 상태 코드', 'Supplier Payment Status Code', n=20, d="'DRAFT'", desc='작성 → 협력사 확인 → 지급 요청 → 승인 → 지급 완료, 또는 취소 (WC-268 A). 변경은 `SYS_STATUS_HIST`.'),
  fk('PURCHASE_ORDER_ID', '발주 식별 번호', 'Purchase Order Identifier', P + 'PURCHASE_ORDER', 'Y', desc='선급이면 필수 (CHECK, WC-242 A).'),
  fk('BASE_SUPPLIER_PAYMENT_ID', '근거 지급 건 식별 번호', 'Base Supplier Payment Identifier', P + 'SUPPLIER_PAYMENT', 'Y', desc='지연 이자면 늦게 낸 원래 지급 건 (CHECK, WC-263 A).'),
 ]),
 ('금액', [
  cur(desc='협력사 거래 통화.'),
  fx('PAYMENT_FOREIGN_AMT', '지급 금액 (거래 통화)', 'Payment Amount', '근거 원장 행 합계 (앱 검사). 지연 이자는 계산 금액.', ck='CK (0 초과)'),
  won('PAYMENT_KRW_AMT', '지급 원화 금액', 'Payment KRW Amount', '외화는 송금 환율로 지급 완료 때 채운다.', null='Y', ck='CK (0 이상)'),
 ]),
 ('기한', [
  yn('SUBCONTRACT_ACT_APPLIED_YN', '하도급법 적용 여부', 'Subcontract Act Applied', 'N', '근거 발주 사본. 섞이면 Y (반영 해석).'),
  cd('DUE_BASE_TYPE_CD', '기산 구분 코드', 'Due Base Type Code', 'Y', n=20, desc='수령일·약정 세금계산서 발행일 (WC-263 A). 하도급 적용이면 필수 (CHECK).'),
  dt('DUE_BASE_DT', '기산 일자', 'Due Base Date', '근거 매입 행의 납품 수령 기록 중 가장 이른 수령일, 또는 약정 발행일.', ck='CK (테이블 수준)'),
  dt('LEGAL_DUE_DT', '법정 지급 기한', 'Legal Due Date', '기산 일자 + 정책값 `SUBCONTRACT_PAYMENT_DUE_DAYS`(60일).', ck='CK (테이블 수준)'),
  dt('AGREED_PAYMENT_DT', '약정 지급일', 'Agreed Payment Date', '법정 기한 이하 (CHECK, WC-244 A).', null='N', ck='CK (테이블 수준)'),
  cnt('LATE_DAY_CNT', '지연 일수', 'Late Day Count', '지연 이자 행이면 법정 기한을 넘긴 일수.', null='Y'),
  ('LATE_INTEREST_RT', '지연 이자율', 'Late Interest Rate', 'DECIMAL(5,2)', 'Y', '', 'CK (0~40)', '공정거래위원회 고시 이율 사본(정책값 `SUBCONTRACT_LATE_INTEREST_RT`, [미정]) (하도급법 13조 8항).'),
 ]),
 ('지급', [
  cd('PAYMENT_MEANS_CD', '지급 수단 코드', 'Payment Means Code', n=20, desc='국내 계좌 이체·해외 송금(T/T). 보존 항목 (시행령 6조 1항 3호).'),
  adm('REQUESTED_ADMIN_USER_ID', '지급 요청 관리자 식별 번호', 'Requested Administrator Identifier', '재무 역할 `FINANCE` (WC-254 A).'),
  ts('REQUESTED_AT', '지급 요청 일시', 'Requested At', ''),
  adm('APPROVED_ADMIN_USER_ID', '지급 승인 관리자 식별 번호', 'Approved Administrator Identifier', '재무 승인자 역할 `FINANCE_APPROVER` (관리자 AD-34 A). 요청 관리자와 다른 사람 (CHECK, WC-268 A).'),
  ts('APPROVED_AT', '지급 승인 일시', 'Approved At', '승인·지급 완료면 필수 (CHECK, WC-268 A). 반려하면 요청·승인 칸과 이체 참조 번호를 비우고 협력사 확인으로 돌아간다.', ck='CK (테이블 수준)'),
  ts('PAID_AT', '지급 완료 일시', 'Paid At', '지급 완료면 필수 (CHECK).', ck='CK (테이블 수준)'),
  adm('PAID_ADMIN_USER_ID', '지급 완료 기록 관리자 식별 번호', 'Paid Administrator Identifier', ''),
  txt('TRANSFER_REFERENCE_NO', '이체 참조 번호', 'Transfer Reference Number', 40, '지급 요청 트랜잭션이 지급 번호를 그대로 넣는다(송금 전에 정함, 결제 PYC-213 A와 같음). 재무가 송금 메모에 넣고, 정산 계좌 거래 대사가 이 번호로 지급 완료를 맞춘다 (정산 WC-37 B, WC-70 A). 해외 송금 메모가 은행 파일에 그대로 오는지는 [확인 필요: 은행 계약]. 예: SP2603-0012.'),
 ]),
 ('증빙', [
  cd('EVIDENCE_TYPE_CD', '증빙 유형 코드', 'Evidence Type Code', 'Y', n=20, desc='전자 세금계산서·계산서(면세)·해외 인보이스 (WC-245 A).'),
  txt('EVIDENCE_NO', '증빙 번호', 'Evidence Number', 40, '세금계산서 승인번호(24자리) 또는 인보이스 번호.'),
  dt('EVIDENCE_ISSUED_DT', '증빙 작성 일자', 'Evidence Issued Date', ''),
  won('SUPPLY_AMT', '공급가액', 'Supply Amount', '', null='Y', ck='CK (0 이상)'),
  won('VAT_AMT', '세액', 'VAT Amount', '', null='Y', ck='CK (0 이상)'),
  rowver(),
 ]),
 ],
 idx=['UK `UK_SCM_SUPPLIER_PAYMENT_SUPPLIER_PAYMENT_NO` (`SUPPLIER_PAYMENT_NO`)', 'IX `IX_SCM_SUPPLIER_PAYMENT_DUE_WATCH` (`SUPPLIER_PAYMENT_STATUS_CD`, `AGREED_PAYMENT_DT`) (기한 감시)',
      'IX `IX_SCM_SUPPLIER_PAYMENT_SUPPLIER_VENDOR_ID` (`SUPPLIER_VENDOR_ID`, FK)', 'IX `IX_SCM_SUPPLIER_PAYMENT_PURCHASE_ORDER_ID` (`PURCHASE_ORDER_ID`, FK)', 'IX `IX_SCM_SUPPLIER_PAYMENT_BASE_ID` (`BASE_SUPPLIER_PAYMENT_ID`, FK)',
      'IX `IX_SCM_SUPPLIER_PAYMENT_REQUESTED_ADMIN_USER_ID` (`REQUESTED_ADMIN_USER_ID`, FK)', 'IX `IX_SCM_SUPPLIER_PAYMENT_APPROVED_ADMIN_USER_ID` (`APPROVED_ADMIN_USER_ID`, FK)', 'IX `IX_SCM_SUPPLIER_PAYMENT_PAID_ADMIN_USER_ID` (`PAID_ADMIN_USER_ID`, FK)', 'IX `IX_SCM_SUPPLIER_PAYMENT_TRANSFER_REFERENCE_NO` (`TRANSFER_REFERENCE_NO`)'],
 check=['`SUPPLIER_PAYMENT_NO REGEXP \'^SP[0-9]{4}-[0-9]{4}$\'`',
        '`(SUPPLIER_PAYMENT_TYPE_CD = \'PREPAYMENT\') = (PURCHASE_ORDER_ID IS NOT NULL) AND (SUPPLIER_PAYMENT_TYPE_CD = \'LATE_INTEREST\') = (BASE_SUPPLIER_PAYMENT_ID IS NOT NULL AND LATE_DAY_CNT IS NOT NULL AND LATE_INTEREST_RT IS NOT NULL)`',
        '`SUBCONTRACT_ACT_APPLIED_YN = \'N\' OR SUPPLIER_PAYMENT_TYPE_CD IN (\'PREPAYMENT\', \'LATE_INTEREST\') OR (DUE_BASE_TYPE_CD IS NOT NULL AND DUE_BASE_DT IS NOT NULL AND LEGAL_DUE_DT IS NOT NULL)` (하도급 기산, WC-263 A)',
        '`LEGAL_DUE_DT IS NULL OR AGREED_PAYMENT_DT <= LEGAL_DUE_DT` (약정 ≤ 법정, WC-244 A)',
        '`(SUPPLIER_PAYMENT_STATUS_CD = \'PAID\') = (PAID_AT IS NOT NULL)`',
        '`(APPROVED_ADMIN_USER_ID IS NULL) = (APPROVED_AT IS NULL) AND (APPROVED_ADMIN_USER_ID IS NULL OR (REQUESTED_ADMIN_USER_ID IS NOT NULL AND APPROVED_ADMIN_USER_ID <> REQUESTED_ADMIN_USER_ID))` (요청 ≠ 승인, WC-268 A)',
        '`SUPPLIER_PAYMENT_STATUS_CD NOT IN (\'APPROVED\', \'PAID\') OR APPROVED_AT IS NOT NULL` (승인 없이 지급 완료 불가, WC-268 A)'])

# =========================================================== 25. 공정 일정
table(t='PRODUCTION_SCHEDULE', ko='공정 일정', en='Production Schedule',
 desc='발주 × 공정 단계 1행: 예정일·실적일 (WC-246 A). 발주 확정 때 생산 방식별 기본 단계(공정 단계 공통코드 `ATTR1`) 행을 만들고 협력사마다 빼거나 더한다. 예정이 지났는데 실적이 없으면 지연 감시가 알린다 (WC-247 A). '
      '예: 코트 1차 — 원단 입고 예정 09-25(실적 09-27), 재단 09-30, 봉제 완료 10-14, 최종 검품 10-18, 출고 10-19.',
 basis='WC-246 A, WC-247 A, WC-259 A', pk='대리 PK `PRODUCTION_SCHEDULE_ID` `AUTO_INCREMENT`', delete='발주 확정 전에는 물리 삭제, 뒤에는 지우지 않는다 (반영 해석)', part='없음', keep=_OPS,
 cols=[
 ('식별', [
  ('PRODUCTION_SCHEDULE_ID', '공정 일정 고유 식별 번호', 'Production Schedule Unique Identifier', ID, 'N', '', 'PK', ''),
  fk('PURCHASE_ORDER_ID', '발주 식별 번호', 'Purchase Order Identifier', P + 'PURCHASE_ORDER'),
  cd('PRODUCTION_STEP_CD', '공정 단계 코드', 'Production Step Code', n=30, desc='발주 안에서 하나 (UK).'),
 ]),
 ('일정', [
  dt('PLANNED_DT', '예정 일자', 'Planned Date', '', null='N'),
  dt('ACTUAL_DT', '실적 일자', 'Actual Date', '첫 단계 실적일은 하도급 서면 발급 검사(작업 시작 전)의 기준 (WC-259 A).'),
  txt('MEMO_CN', '메모', 'Memo', 334, ''),
  rowver(),
 ]),
 ],
 idx=['UK `UK_SCM_PRODUCTION_SCHEDULE_ORDER_STEP` (`PURCHASE_ORDER_ID`, `PRODUCTION_STEP_CD`)', 'IX `IX_SCM_PRODUCTION_SCHEDULE_DELAY_WATCH` (`ACTUAL_DT`, `PLANNED_DT`) (지연 감시)'],
 check=[])

# =========================================================== 26. 컬러 로트 판정
table(t='COLOR_LOT_INSPECTION', ko='컬러 로트 판정', en='Color Lot Inspection',
 desc='원단 × 컬러 × 로트 1행: 측정 Lab, 기준 Lab·기준 개정 번호 사본, ΔE00, 허용 색차 사본, 판정 (WC-248 A, 상품 PC-259 A). 허용 색차는 원단 가공 유형 공통코드 `ATTR1`이다. 봉제 전 원단 입고(자재 원장 입고 행) 단계에서 판정한다. '
      '예: 울 FB0012 블랙 로트 L2609-14 — 측정 (16.2, 0.4, −0.9), 기준 (15.8, 0.3, −1.1), ΔE00 0.48, 울 염색 허용 1.0 → 합격.',
 basis='상품 PC-254 A·PC-259 A, WC-248 A', pk='대리 PK `COLOR_LOT_INSPECTION_ID` `AUTO_INCREMENT`', delete='지우지 않는다', part='없음', keep=_OPS,
 cols=[
 ('식별', [
  ('COLOR_LOT_INSPECTION_ID', '컬러 로트 판정 고유 식별 번호', 'Color Lot Inspection Unique Identifier', ID, 'N', '', 'PK', ''),
  fk('FABRIC_ID', '원단 식별 번호', 'Fabric Identifier', 'PRD_FABRIC'),
  fk('COLOR_ID', '컬러 식별 번호', 'Color Identifier', 'PRD_COLOR'),
  txt('LOT_NO', '로트 번호', 'Lot Number', 30, '(원단, 컬러, 로트) UK.', null='N'),
  fk('MATERIAL_LEDGER_ID', '자재 입고 행 식별 번호', 'Material Ledger Inbound Identifier', P + 'MATERIAL_LEDGER', 'Y', desc='협력사 조달 원단이라 자재 원장에 없으면 NULL.'),
 ]),
 ('측정', [
  ts('MEASURED_AT', '측정 일시', 'Measured At', '', null='N'),
  adm('MEASURED_ADMIN_USER_ID', '측정 관리자 식별 번호', 'Measured Administrator Identifier', '', null='N'),
  ('MEASURED_L_VAL', '측정 L', 'Measured L', 'DECIMAL(6,2)', 'N', '', 'CK (0~100)', ''),
  ('MEASURED_A_VAL', '측정 a', 'Measured a', 'DECIMAL(6,2)', 'N', '', '', ''),
  ('MEASURED_B_VAL', '측정 b', 'Measured b', 'DECIMAL(6,2)', 'N', '', '', ''),
  ('STANDARD_L_VAL', '기준 L 사본', 'Standard L Copy', 'DECIMAL(6,2)', 'N', '', 'CK (0~100)', '컬러 마스터 Lab 사본 (상품 PC-259 A).'),
  ('STANDARD_A_VAL', '기준 a 사본', 'Standard a Copy', 'DECIMAL(6,2)', 'N', '', '', ''),
  ('STANDARD_B_VAL', '기준 b 사본', 'Standard b Copy', 'DECIMAL(6,2)', 'N', '', '', ''),
  ('STANDARD_REVISION_NO', '기준 개정 번호 사본', 'Standard Revision Number Copy', 'INT', 'N', '', 'CK (1 이상)', '그때 기준으로 판정했음을 남긴다 (WC-248 A).'),
 ]),
 ('판정', [
  cd('FABRIC_PROCESS_TYPE_CD', '원단 가공 유형 코드', 'Fabric Process Type Code', n=20, desc='`ATTR1` 허용 색차 ΔE00.'),
  ('DELTA_E00_VAL', '색차 ΔE00', 'Delta E 2000', 'DECIMAL(5,2)', 'N', '', 'CK (0 이상)', ''),
  ('TOLERANCE_DELTA_E_VAL', '허용 색차 사본', 'Tolerance Delta E Copy', 'DECIMAL(5,2)', 'N', '', 'CK (0 초과)', ''),
  cd('LOT_JUDGMENT_CD', '로트 판정 코드', 'Lot Judgment Code', n=20, desc='합격·불합격·조건부 합격. 허용 이하인데 불합격이거나 넘는데 합격이면 메모 필수 (앱 검사).'),
  txt('JUDGMENT_MEMO_CN', '판정 메모', 'Judgment Memo', 334, ''),
 ]),
 ],
 idx=['UK `UK_SCM_COLOR_LOT_INSPECTION_FABRIC_COLOR_LOT` (`FABRIC_ID`, `COLOR_ID`, `LOT_NO`)', 'IX `IX_SCM_COLOR_LOT_INSPECTION_COLOR_ID` (`COLOR_ID`, FK)',
      'IX `IX_SCM_COLOR_LOT_INSPECTION_MATERIAL_LEDGER_ID` (`MATERIAL_LEDGER_ID`, FK)', 'IX `IX_SCM_COLOR_LOT_INSPECTION_MEASURED_ADMIN` (`MEASURED_ADMIN_USER_ID`, FK)'],
 check=[])

# =========================================================== 27. 기준 견본
table(t='COLOR_SWATCH', ko='기준 견본', en='Color Reference Swatch',
 desc='표준 컬러 실물 견본 1장 = 1행: 보관·대여·폐기 (WC-249 A, 상품 PC-258 A). 지난 대여는 상태 이력 `SYS_STATUS_HIST`로 본다. 예: 블랙 S-BK-01 원단실 B-3, S-BK-02 한빛어패럴 대여 10-01~10-20, S-BK-03 11-02 폐기(색 바램).',
 basis='상품 PC-258 A, WC-249 A', pk='대리 PK `COLOR_SWATCH_ID` `AUTO_INCREMENT`. 견본 번호 UK', delete='상태로 처리 (폐기)', part='없음', keep='폐기 뒤 정책값 `OPERATION_RECORD_RETENTION`(36개월)',
 cols=[
 ('식별', [
  ('COLOR_SWATCH_ID', '기준 견본 고유 식별 번호', 'Color Swatch Unique Identifier', ID, 'N', '', 'PK', ''),
  txt('SWATCH_NO', '견본 번호', 'Swatch Number', 20, '예: S-BK-01 (UK).', null='N'),
  fk('COLOR_ID', '컬러 식별 번호', 'Color Identifier', 'PRD_COLOR'),
  ('STANDARD_REVISION_NO', '기준 개정 번호', 'Standard Revision Number', 'INT', 'N', '1', 'CK (1 이상)', '만들 때 컬러 기준 개정 번호.'),
  dt('MADE_DT', '제작 일자', 'Made Date', ''),
 ]),
 ('상태', [
  cd('SWATCH_STATUS_CD', '견본 상태 코드', 'Swatch Status Code', n=20, d="'STORED'", ck='CK (값 목록), CK (테이블 수준)', desc='보관·대여 중·폐기.'),
  txt('STORAGE_LOCATION_DESC', '보관 위치', 'Storage Location', 67, '보관이면 필수 (CHECK).'),
  fk('LENT_VENDOR_ID', '대여처 식별 번호', 'Lent Vendor Identifier', P + 'SUPPLIER', 'Y', desc='대여 중이면 필수 (CHECK).'),
  ts('LENT_AT', '대여 일시', 'Lent At', ''),
  dt('RETURN_DUE_DT', '반납 예정일', 'Return Due Date', '지나면 지연 감시가 알린다 (반영 해석).'),
  ts('DISPOSED_AT', '폐기 일시', 'Disposed At', ''),
  txt('DISPOSE_REASON_DESC', '폐기 사유', 'Dispose Reason', 167, ''),
  rowver(),
 ]),
 ],
 idx=['UK `UK_SCM_COLOR_SWATCH_SWATCH_NO` (`SWATCH_NO`)', 'IX `IX_SCM_COLOR_SWATCH_COLOR_ID` (`COLOR_ID`, FK)', 'IX `IX_SCM_COLOR_SWATCH_LENT_VENDOR_ID` (`LENT_VENDOR_ID`, FK)'],
 check=['`(SWATCH_STATUS_CD = \'STORED\') = (STORAGE_LOCATION_DESC IS NOT NULL)`', '`(SWATCH_STATUS_CD = \'LENT\') = (LENT_VENDOR_ID IS NOT NULL AND LENT_AT IS NOT NULL AND RETURN_DUE_DT IS NOT NULL)`',
        '`(SWATCH_STATUS_CD = \'DISPOSED\') = (DISPOSED_AT IS NOT NULL)`'])

# =========================================================== 28. 시즌 생산 계획
table(t='SEASON_PLAN', ko='시즌 생산 계획', en='Season Production Plan',
 desc='시즌 × 브랜드 1행: 매입 예산과 디자인 확정·초도 입고·리오더 요청 마감 (WC-250 A, 상품 PC-247 A). 예산 대비 발주 예정 원화 합계는 조회이고 넘으면 발주 결재 화면에 경고. 시즌 매출총이익률 실적은 통계 4차 목록 (WC-251 A). '
      '예: 2026 FW 메인 — 매입 예산 18억 원, 디자인 확정 06-30, 초도 입고 08-20, 리오더 요청 마감 11-30.',
 basis='상품 PC-246 A·PC-247 A, WC-250 A, WC-251 A', pk='대리 PK `SEASON_PLAN_ID` `AUTO_INCREMENT`', delete='논리 삭제 (선행 4)', part='없음', keep=_MST, ldel=True,
 cols=[
 ('식별', [
  ('SEASON_PLAN_ID', '시즌 생산 계획 고유 식별 번호', 'Season Plan Unique Identifier', ID, 'N', '', 'PK', ''),
  fk('SEASON_ID', '시즌 식별 번호', 'Season Identifier', 'PRD_SEASON'),
  fk('BRAND_ID', '브랜드 식별 번호', 'Brand Identifier', 'PRD_BRAND', desc='브랜드·라인 2단 중 브랜드 행 (상품 PC-222 A, 앱 검사).'),
 ]),
 ('계획', [
  won0('PURCHASE_BUDGET_AMT', '매입 예산', 'Purchase Budget Amount', '원화.'),
  dt('DESIGN_FREEZE_TARGET_DT', '디자인 사양 확정 목표일', 'Design Freeze Target Date', ''),
  dt('FIRST_INBOUND_TARGET_DT', '초도 입고 목표일', 'First Inbound Target Date', ''),
  dt('REORDER_REQUEST_DEADLINE_DT', '리오더 요청 마감일', 'Reorder Request Deadline Date', '지난 뒤 만든 생산 계획은 경고 표시 (WC-250 A).'),
  adm('OWNER_ADMIN_USER_ID', '담당 관리자 식별 번호', 'Owner Administrator Identifier', ''),
  rowver(),
 ]),
 ],
 idx=['UK `UK_SCM_SEASON_PLAN_SEASON_BRAND` (`SEASON_ID`, `BRAND_ID`, ((CASE WHEN `DELETED_AT` IS NULL THEN 1 END)))', 'IX `IX_SCM_SEASON_PLAN_BRAND_ID` (`BRAND_ID`, FK)', 'IX `IX_SCM_SEASON_PLAN_OWNER_ADMIN_USER_ID` (`OWNER_ADMIN_USER_ID`, FK)'],
 check=[])

TABLE_GROUPS = [
 ('협력사·자재', [P + x for x in ('SUPPLIER', 'MATERIAL', 'STYLE_BOM', 'MATERIAL_PRICE', 'MATERIAL_LEDGER', 'MATERIAL_STOCK')]),
 ('원가 기획', [P + x for x in ('STYLE_TARGET_COST', 'SET_COST_ALLOCATION')]),
 ('발주', [P + x for x in ('PRODUCTION_PLAN', 'PURCHASE_ORDER', 'PURCHASE_ORDER_LINE', 'PURCHASE_ORDER_CHANGE', 'PURCHASE_ORDER_DOCUMENT')]),
 ('입고·검품', [P + x for x in ('DELIVERY_CONFIRMATION', 'DELIVERY_RECEIPT', 'FACTORY_INSPECTION', 'VENDOR_RETURN')]),
 ('외화·수입', [P + x for x in ('EXCHANGE_RATE', 'CARGO_SHIPMENT', 'CARGO_SHIPMENT_ITEM')]),
 ('원가·대금', [P + x for x in ('RECEIPT_COST', 'LANDED_COST_CHARGE', 'PURCHASE_LEDGER', 'SUPPLIER_PAYMENT')]),
 ('일정·품질·시즌', [P + x for x in ('PRODUCTION_SCHEDULE', 'COLOR_LOT_INSPECTION', 'COLOR_SWATCH', 'SEASON_PLAN')]),
]

def vals(*v): return [(a, b, c, d, i) for i, (a, b, c, d) in enumerate(v, 1)]
_CUR = vals(('KRW', '원', 'Korean Won', '`ATTR1` 소수 0, `ATTR2` 단위 1'), ('USD', '미국 달러', 'US Dollar', '소수 2, 단위 1'), ('CNY', '중국 위안', 'Chinese Yuan', '소수 2, 단위 1'),
            ('VND', '베트남 동', 'Vietnamese Dong', '소수 0, 단위 100'), ('EUR', '유로', 'Euro', '소수 2, 단위 1'), ('JPY', '일본 엔', 'Japanese Yen', '소수 0, 단위 100'))
_UNIT = vals(('EA', '개', 'Each', ''), ('M', '미터', 'Meter', '원단'), ('YD', '야드', 'Yard', '원단'), ('KG', '킬로그램', 'Kilogram', '원사'), ('SET', '세트', 'Set', ''))
_MT = vals(('FABRIC', '원단', 'Fabric', '`PRD_FABRIC`'), ('TRIM', '부자재', 'Trim', '`SCM_MATERIAL`'))
_ST = vals(('COMPANY', '본사 원단실', 'Company Storage', ''), ('SUPPLIER', '협력사 공장', 'Supplier Factory', '보관 협력사 필수'))
_TERM = vals(('MONTH_END', '월말 마감', 'Month End', '그 달 확정분을 말일에 묶어 지급 일수 뒤'), ('SHIPMENT_BASED', '선적 기준', 'Shipment Based', '출항일 뒤 지급 일수'),
             ('RECEIPT_BASED', '입고 기준', 'Receipt Based', '입고일 뒤 지급 일수'), ('PREPAID_BALANCE', '선급과 잔금', 'Prepaid and Balance', '발주 확정 때 선급 비율, 잔금은 선적 뒤 지급 일수 (WC-242 A)'))
_INC = vals(('FOB', '본선 인도', 'Free on Board', '출항 때 매입 확정'), ('CIF', '운임·보험료 포함 인도', 'Cost Insurance and Freight', '출항 때 매입 확정'),
            ('DDP', '관세 지급 인도', 'Delivered Duty Paid', '입고 때 매입 확정'), ('DOMESTIC', '국내 납품', 'Domestic Delivery', '입고 때 매입 확정'))
_PM = vals(('FOB', '완사입', 'Full Package', '협력사가 원단·부자재까지 조달'), ('CMT', '임가공', 'Cut Make Trim', '본사가 원단·부자재 지급, 공임만'), ('ODM', 'ODM', 'Original Design Manufacturing', '협력사 디자인'))
CODES = {
 'TRADE_CURRENCY_CD': _CUR, 'CURRENCY_CD': _CUR,
 'PAYMENT_TERM_CD': _TERM, 'INCOTERMS_CD': _INC, 'DEFAULT_PRODUCTION_METHOD_CD': _PM, 'PRODUCTION_METHOD_CD': _PM,
 'COMPANY_SIZE_CD': vals(('SME', '중소기업', 'Small and Medium Enterprise', '하도급법 수급사업자 (2조 3항)'), ('MIDSIZE', '중견기업', 'Midsize Enterprise', '맡긴 쪽이 상호출자제한기업집단 소속이거나 연매출 2조 원을 넘을 때만 대금 지급 조항 적용 (13조 11항, 시행령 7조의6)'),
                         ('LARGE', '대기업', 'Large Enterprise', '하도급법 대상 아님'), ('OVERSEAS', '해외 법인', 'Overseas Company', '대상 아님. 거래 서류 7년 (WC-264 A)')),
 'TRADE_STATUS_CD': vals(('REVIEWING', '신규 검토', 'Reviewing', ''), ('ACTIVE', '거래 중', 'Active', '발주 확정 가능'), ('NEW_ORDER_HOLD', '신규 발주 보류', 'New Order Hold', '진행 중 발주는 그대로'), ('TERMINATED', '거래 종료', 'Terminated', '거래 종료 일자 필수')),
 'EVALUATION_GRADE_CD': vals(('A', 'A 등급', 'Grade A', ''), ('B', 'B 등급', 'Grade B', ''), ('C', 'C 등급', 'Grade C', ''), ('D', 'D 등급', 'Grade D', '신규 발주 보류 검토')),
 'MATERIAL_KIND_CD': vals(('ZIPPER', '지퍼', 'Zipper', ''), ('BUTTON', '단추', 'Button', ''), ('LABEL', '라벨', 'Label', '케어·브랜드 라벨'), ('INTERLINING', '심지', 'Interlining', ''),
                          ('THREAD', '실', 'Thread', ''), ('PADDING', '충전재', 'Padding', ''), ('TAG', '택', 'Tag', ''), ('OTHER', '기타', 'Other', '')),
 'STOCK_UNIT_CD': _UNIT, 'MATERIAL_TYPE_CD': _MT,
 'SUPPLY_SIDE_CD': vals(('COMPANY', '본사 지급', 'Company Provided', '사급 원재료 (하도급법 시행령 3조 1항 5호)'), ('SUPPLIER', '협력사 조달', 'Supplier Sourced', '')),
 'MATERIAL_LEDGER_REASON_CD': vals(('PURCHASE_INBOUND', '자재 입고', 'Purchase Inbound', '+, 자재 발주 라인 필수'), ('SUPPLY_OUT', '공장 지급 보냄', 'Supply Out', '−, 보내는 보관처'), ('SUPPLY_IN', '공장 지급 받음', 'Supply In', '+, 받는 공장'),
                                   ('PRODUCTION_USE', '생산 사용', 'Production Use', '−, 생산 발주 필수'), ('REMAINDER_RETURN_OUT', '잔량 반납 보냄', 'Remainder Return Out', '−'), ('REMAINDER_RETURN_IN', '잔량 반납 받음', 'Remainder Return In', '+'),
                                   ('LOSS', '손실', 'Loss', '−'), ('STOCKTAKE_ADJUST', '실사 조정', 'Stocktake Adjust', '±'), ('CORRECTION', '정정', 'Correction', '원래 행의 반대 부호')),
 'STORAGE_TYPE_CD': _ST,
 'PRODUCTION_PLAN_STATUS_CD': vals(('DRAFT', '작성', 'Draft', ''), ('APPROVED', '승인', 'Approved', ''), ('ORDERED', '발주 완료', 'Ordered', '계획 수량만큼 발주 확정'), ('CLOSED', '종결', 'Closed', '모두 입고 또는 정리'), ('CANCELED', '취소', 'Canceled', '')),
 'PURCHASE_ORDER_TYPE_CD': vals(('PRODUCTION', '생산 발주', 'Production', '스타일·생산 차수'), ('MATERIAL', '자재 발주', 'Material', '원단·부자재, 자재 원장으로 입고'), ('NON_SALE', '비판매 품목 발주', 'Non-Sale Item', '사은품·운영자재, 재고 입고 예정')),
 'PURCHASE_ORDER_STATUS_CD': vals(('DRAFT', '작성 중', 'Draft', ''), ('APPROVAL_PENDING', '결재 대기', 'Approval Pending', ''), ('CONFIRMED', '발주 확정', 'Confirmed', '발주서 발급, 입고 예정 생성'),
                                  ('RECEIVED', '입고 완료', 'Received', '모든 라인 입고 + 취소 = 발주'), ('CANCELED', '취소', 'Canceled', '확정 뒤면 사유 필수')),
 'PRICE_LINKAGE_CD': vals(('LINKED', '연동', 'Linked', '연동 조건 JSON 필수'), ('EXEMPT_90_DAYS', '기재 예외 90일 이내', 'Exempt within 90 Days', '하도급법 3조 4항 2호'),
                          ('EXEMPT_100M', '기재 예외 1억 이하', 'Exempt up to 100M KRW', '3조 4항 3호'), ('NOT_LINKED_AGREED', '미연동 합의', 'Not Linked by Agreement', '3조 4항 4호, 사유 필수')),
 'PURCHASE_ORDER_CHANGE_REASON_CD': vals(('QTY_CHANGE', '수량 변경', 'Quantity Change', ''), ('DUE_CHANGE', '납기 변경', 'Due Change', ''), ('PRICE_CHANGE', '단가 변경', 'Price Change', '인하는 합의 뒤 위탁분만 (WC-262 A)'),
                                         ('OVER_DELIVERY_ACCEPTED', '초과분 수락', 'Over Delivery Accepted', 'WC-226 A, 재고 IC-444 A'), ('REMAINDER_CANCELED', '잔량 취소', 'Remainder Canceled', 'WC-226 A, 재고 IC-436 A'),
                                         ('COST_ADJUSTMENT_REQUEST', '공급원가 변동 조정 신청', 'Cost Adjustment Request', '하도급법 16조의2'), ('ORDER_CANCEL', '발주 취소', 'Order Cancel', ''), ('OTHER', '기타', 'Other', '')),
 'REQUESTED_BY_SIDE_CD': vals(('COMPANY', '본사', 'Company', ''), ('SUPPLIER', '협력사', 'Supplier', '')),
 'DOCUMENT_KIND_CD': vals(('INITIAL', '최초', 'Initial', ''), ('CHANGE', '변경', 'Change', '발주 변경 행 필수')),
 'ISSUE_METHOD_CD': vals(('E_CONTRACT', '전자계약', 'Electronic Contract', ''), ('EMAIL', '이메일', 'Email', ''), ('PAPER', '종이', 'Paper', '')),
 'SIGN_METHOD_CD': vals(('E_SIGNATURE', '전자서명', 'Electronic Signature', '실지명의 확인 (하도급법 3조 2항)'), ('SEAL', '기명날인', 'Name and Seal', '')),
 'DELAY_REASON_CD': vals(('FABRIC_DELAY', '원단 입고 지연', 'Fabric Delay', '협력사 조달이면 협력사 귀책'), ('PRODUCTION_DELAY', '생산 지연', 'Production Delay', ''), ('QUALITY_REWORK', '품질 재작업', 'Quality Rework', ''),
                         ('SHIPPING_DELAY', '선적 지연', 'Shipping Delay', ''), ('CUSTOMS_DELAY', '통관 지연', 'Customs Delay', ''), ('COMPANY_CAUSE', '본사 사유', 'Company Cause', '사급 원재료 지연·사양 변경. 지연 배상 차감 불가 (WC-262 A)'), ('OTHER', '기타', 'Other', '')),
 'INSPECTION_RESULT_CD': vals(('PASSED', '합격', 'Passed', ''), ('PARTIAL_FAILED', '일부 불합격', 'Partially Failed', ''), ('FAILED', '불합격', 'Failed', '')),
 'FACTORY_INSPECTION_KIND_CD': vals(('INLINE', '중간 검품', 'Inline', ''), ('FINAL', '최종 검품', 'Final', '선적·출고 전')),
 'INSPECTOR_TYPE_CD': vals(('ADMIN', '본사 관리자', 'Administrator', ''), ('AGENCY', '외부 검사 업체', 'Inspection Agency', '')),
 'FACTORY_INSPECTION_JUDGMENT_CD': vals(('PASSED', '합격', 'Passed', ''), ('FAILED', '불합격', 'Failed', '재작업 후 다시 검품'), ('CONDITIONAL', '조건부 합격', 'Conditional', '선별 뒤 출고')),
 'VENDOR_RETURN_TYPE_CD': vals(('RETURN_REPLACE', '반품 후 대체 납품', 'Return and Replace', '차감 0, 대체 입고 예정 필수'), ('RETURN_DEDUCT', '반품 후 차감', 'Return and Deduct', ''),
                               ('DEDUCT_ONLY', '반품 없이 차감', 'Deduct Only', '반품 수량 0'), ('UNRECEIVED_RETURN', '미입고 반송', 'Unreceived Return', '받지 않은 초과분 (WC-226 A)')),
 'FAULT_CD': vals(('SUPPLIER', '협력사 귀책', 'Supplier Fault', ''), ('COMPANY_MATERIAL_DEFECT', '사급 원재료 불량', 'Company Material Defect', '하도급 적용이면 저장 거부 (10조 2항 3호)'),
                  ('COMPANY_MATERIAL_DELAY', '원재료 공급 지연', 'Company Material Delay', '하도급 적용이면 저장 거부 (10조 2항 4호)'), ('OTHER', '기타', 'Other', '사유 상세 필수')),
 'EXCHANGE_RATE_TYPE_CD': vals(('BASE_RATE', '매매기준율', 'Base Rate', '은행 고시, 매일'), ('CUSTOMS_RATE', '과세환율', 'Customs Rate', '관세청 고시, 주간 (관세법 18조)')),
 'RATE_SOURCE_CD': vals(('BANK_NOTICE', '은행 고시', 'Bank Notice', ''), ('CUSTOMS_NOTICE', '관세청 고시', 'Customs Notice', '')),
 'RATE_INPUT_METHOD_CD': vals(('BATCH', '배치 수집', 'Batch', ''), ('MANUAL', '수기 입력', 'Manual', '')),
 'TRANSPORT_MODE_CD': vals(('SEA', '해상', 'Sea', ''), ('AIR', '항공', 'Air', ''), ('EXPRESS', '특송', 'Express', '')),
 'COST_STATUS_CD': vals(('PROVISIONAL', '임시', 'Provisional', '부대비 청구를 기다리는 중. 표준 비율로 채우지 않는다 (WC-238 A, 기준값-4차 A)'), ('CONFIRMED', '확정', 'Confirmed', '정산이 읽음')),
 'LANDED_COST_TYPE_CD': vals(('SEA_FREIGHT', '해상 운임', 'Sea Freight', '`ATTR1` QTY (수량 비율)'), ('AIR_FREIGHT', '항공 운임', 'Air Freight', '`ATTR1` QTY'), ('DOMESTIC_FREIGHT', '국내 운송', 'Domestic Freight', '`ATTR1` QTY'),
                             ('CUSTOMS_FEE', '통관 수수료', 'Customs Fee', '`ATTR1` QTY'), ('CUSTOMS_DUTY', '관세', 'Customs Duty', '`ATTR1` VALUE (과세가격 비율)'), ('INSURANCE', '보험료', 'Insurance', '`ATTR1` VALUE'),
                             ('INSPECTION_FEE', '검품비', 'Inspection Fee', '`ATTR1` QTY'), ('OTHER', '기타', 'Other', '`ATTR1` QTY')),
 'PURCHASE_LEDGER_EVENT_CD': vals(('CONFIRM', '매입 확정', 'Confirm', '+. `ATTR1` 전기 계정 `INVENTORY` 차변 / `ACCOUNTS_PAYABLE` 대변 (정산 WC-72 A)'), ('DEDUCTION', '차감', 'Deduction', '−, 근거 하나. `ATTR1` `ACCOUNTS_PAYABLE` 차변 / `INVENTORY` 대변'),
                              ('PREPAYMENT_OFFSET', '선급 상계', 'Prepayment Offset', '−. `ATTR1` `ACCOUNTS_PAYABLE` 차변 / `PREPAYMENT` 대변'), ('CORRECTION', '정정', 'Correction', '반대 부호. 원래 행의 계정을 반대로')),
 'DEDUCTION_REASON_CD': vals(('DEFECT', '불량 차감', 'Defect', '업체 반품·차감 행'), ('DELAY_PENALTY', '납기 지연 배상', 'Delay Penalty', '납기 확인 행, 발주 감액 조건'), ('AGREED_REDUCTION', '합의 감액', 'Agreed Reduction', '발주 변경 행'), ('OTHER', '기타', 'Other', '')),
 'SUPPLIER_PAYMENT_TYPE_CD': vals(('PREPAYMENT', '선급', 'Prepayment', '발주 필수. `ATTR1` 전기 계정 `PREPAYMENT` 차변 / `BANK_DEPOSIT` 대변 (정산 WC-72 A)'), ('BALANCE', '잔금', 'Balance', '선적마다. `ATTR1` `ACCOUNTS_PAYABLE` 차변 / `BANK_DEPOSIT` 대변'),
                              ('MONTHLY', '월 정산', 'Monthly', '국내 월말 마감. `ATTR1` `ACCOUNTS_PAYABLE` 차변 / `BANK_DEPOSIT` 대변'), ('LATE_INTEREST', '지연 이자', 'Late Interest', '근거 지급 건 필수 (하도급법 13조 8항). `ATTR1` `INTEREST_EXPENSE` 차변 / `BANK_DEPOSIT` 대변')),
 'SUPPLIER_PAYMENT_STATUS_CD': vals(('DRAFT', '작성', 'Draft', ''), ('SUPPLIER_CONFIRMED', '협력사 확인', 'Supplier Confirmed', ''), ('REQUESTED', '지급 요청', 'Requested', '재무 담당'), ('APPROVED', '승인', 'Approved', '재무 승인자, 요청자와 다른 사람. 송금은 승인 뒤 (WC-268 A)'), ('PAID', '지급 완료', 'Paid', '계좌 대사로 확인'), ('CANCELED', '취소', 'Canceled', '')),
 'DUE_BASE_TYPE_CD': vals(('RECEIPT_DATE', '수령일', 'Receipt Date', '납품 수령 기록 중 가장 이른 수령일'), ('TAX_INVOICE_DATE', '약정 세금계산서 발행일', 'Agreed Tax Invoice Date', '하도급법 13조 1항 괄호')),
 'PAYMENT_MEANS_CD': vals(('BANK_TRANSFER', '국내 계좌 이체', 'Bank Transfer', ''), ('TELEGRAPHIC_TRANSFER', '해외 송금', 'Telegraphic Transfer', '')),
 'EVIDENCE_TYPE_CD': vals(('TAX_INVOICE', '전자 세금계산서', 'Electronic Tax Invoice', ''), ('INVOICE_EXEMPT', '계산서 (면세)', 'Invoice for Exempt Goods', ''), ('FOREIGN_INVOICE', '해외 인보이스', 'Foreign Invoice', '수입 부가세는 선적 행')),
 'PRODUCTION_STEP_CD': vals(('FABRIC_INBOUND', '원단 입고', 'Fabric Inbound', '`ATTR1` CMT, FOB'), ('CUTTING', '재단', 'Cutting', 'CMT, FOB'), ('SEWING', '봉제 완료', 'Sewing', 'CMT, FOB, ODM'), ('FINISHING', '완성', 'Finishing', 'CMT, FOB, ODM'),
                            ('FINAL_INSPECTION', '최종 검품', 'Final Inspection', 'CMT, FOB, ODM'), ('EX_FACTORY', '공장 출고', 'Ex Factory', 'CMT, FOB, ODM'), ('SHIPPING', '선적', 'Shipping', '해외만')),
 'FABRIC_PROCESS_TYPE_CD': vals(('WOOL_DYED', '울 염색', 'Wool Dyed', '`ATTR1` 허용 ΔE00 1.0'), ('COTTON_DYED', '면 염색', 'Cotton Dyed', '1.2'), ('SYNTHETIC_DYED', '합성 염색', 'Synthetic Dyed', '0.8'),
                                ('PRINTED', '날염', 'Printed', '1.5'), ('YARN_DYED', '선염', 'Yarn Dyed', '1.0')),
 'LOT_JUDGMENT_CD': vals(('PASSED', '합격', 'Passed', ''), ('FAILED', '불합격', 'Failed', '공급처 반품'), ('CONDITIONAL', '조건부 합격', 'Conditional', '같은 로트만 한 스타일에')),
 'SWATCH_STATUS_CD': vals(('STORED', '보관', 'Stored', ''), ('LENT', '대여 중', 'Lent', ''), ('DISPOSED', '폐기', 'Disposed', '')),
}
CODE_PHASE = {}
LATE_VALS = [('SUPPLIER_PAYMENT_STATUS', 'APPROVED')]  # 2026-12-13 WC-268 A (기존 번호를 지키려고 블록 끝 번호)
REUSE = {}
# 이름이 다른 컬럼이 같은 값 목록을 쓰면 같은 그룹 (sou/cmm.py)
ALIAS = {'TRADE_CURRENCY_CD': 'CURRENCY_CD', 'DEFAULT_PRODUCTION_METHOD_CD': 'PRODUCTION_METHOD_CD'}
PII_NEW = vals(('SUPPLIER_CONTACT', '협력사 담당자 연락처', 'Supplier Contact', '협력사 상세 담당자 연락처 JSON. 기산은 거래 종료 일자, 정책값 `SUPPLIER_CONTACT_RETENTION`(12개월) 뒤 NULL (WC-205 A, WC-257 A)'))
EXTRA_GROUPS = []

# 생산·소싱 정책값 (공통코드 정책 그룹 `SOURCING_POLICY`, CM-15 A·CM-17 A). (코드, 한글, 영문, 값, 단위, 근거, 설명). 값 ''는 [미정] (CM-26 A)
POLICY = [
 ('SUBCONTRACT_PAYMENT_DUE_DAYS', '하도급 법정 지급 기한 일수', 'Subcontract Payment Due Days', '60', 'DAY', 'WC-244 A, WC-263 A', '기산일 뒤 이 일수 안에 지급 (하도급법 13조 1항) [예]'),
 ('INSPECTION_NOTICE_DUE_DAYS', '검사 결과 통지 기한 일수', 'Inspection Notice Due Days', '10', 'DAY', 'WC-261 A', '수령일 뒤 이 일수 안에 서면 통지 (하도급법 9조 2항) [예]'),
 ('COMPANY_SIZE_CONFIRM_CYCLE', '기업 규모 확인 주기', 'Company Size Confirm Cycle', '12', 'MONTH', 'WC-258 A', '지나면 매일 검증이 알림'),
 ('PAYMENT_DUE_ALERT_DAYS', '지급 기한 사전 알림 일수', 'Payment Due Alert Days', '5', 'DAY', 'WC-244 A, WC-256 A', '법정 기한 이 일수 전에 재무에 알림 [제안]'),
 ('SUBCONTRACT_LATE_INTEREST_RT', '하도급 지연 이자율', 'Subcontract Late Interest Rate', '', 'PERCENT', 'WC-263 A', '공정거래위원회 고시 이율 (하도급법 13조 8항). 비어 있는 동안 이자를 계산하지 않되, 기한을 넘긴 사실과 이자가 생겼다는 것은 화면과 알림에 보이고 원금 지급은 막지 않는다 (기준값-4차 A) [운영 전 확인: 고시]'),
 ('STANDARD_FREIGHT_COST_RT', '표준 운임 비율', 'Standard Freight Cost Rate', '5', 'PERCENT', 'WC-238 A', '상품 대가 대비 운임. 시뮬레이션 전용이고 원가, 세금, 정산에는 쓰지 않는다 (기준값-4차 A)'),
 ('STANDARD_CUSTOMS_DUTY_RT', '표준 관세 비율', 'Standard Customs Duty Rate', '13', 'PERCENT', 'WC-238 A', '과세가격 대비 관세. 시뮬레이션 전용이고 원가, 세금, 정산에는 쓰지 않는다 (기준값-4차 A)'),
 ('LEADTIME_DIFF_ALERT_DAYS', '리드타임 차이 알림 일수', 'Lead Time Difference Alert Days', '7', 'DAY', 'WC-229 A', '실제 평균과 재고 등급 표준 조달 일수 차이가 넘으면 알림 (기준값-4차 A)'),
 ('TRADE_DOCUMENT_RETENTION_DOMESTIC', '국내 거래 서류 보관 기간', 'Domestic Trade Document Retention', '60', 'MONTH', 'WC-257 A, WC-264 A', '국세기본법 85조의3 2항 5년, 하도급법 시행령 6조 3년보다 김 [예]'),
 ('TRADE_DOCUMENT_RETENTION_OVERSEAS', '해외 거래 서류 보관 기간', 'Overseas Trade Document Retention', '84', 'MONTH', 'WC-264 A', '역외거래 7년 (국세기본법 85조의3 2항) [확인 필요: 세무]'),
 ('OPERATION_RECORD_RETENTION', '생산 운영 기록 보관 기간', 'Production Operation Record Retention', '36', 'MONTH', 'WC-257 A', '납기 확인, 공정 일정, 로트 판정, 폐기 견본'),
 ('SUPPLIER_CONTACT_RETENTION', '협력사 담당자 연락처 보관 기간', 'Supplier Contact Retention', '12', 'MONTH', 'WC-257 A', '거래 종료 뒤'),
]
import os as _po, sys as _ps; _ps.path.insert(0, _po.path.join(_po.path.dirname(_po.path.abspath(__file__)), '..', 'util')); import policy_range as _PR4  # 허용 범위 (기준값-4차 A)
POLICY = [r[:6] + ((r[6] + (_PR4.note('SOURCING_POLICY', r[0]) if ('SOURCING_POLICY', r[0]) in _PR4.RANGE else '')),) + r[7:] for r in POLICY]

CONFIRMED_GROUPS = set()
CONFIRMED_TABLES = set()

CONFIRM = [
 ('테이블 이름', '28개 모두 후보 (WC-252 A). 본체만 써서 운영자재 `SCM_SUPPLY_ITEM`과 협력사 `SCM_SUPPLIER`가 비슷하다.', '테이블 28개'),
 ('회계 확인', '상품 대가 환산 환율(선적일·입고일 매매기준율, WC-236 A), 매입 확정 시점(인도 조건, WC-240 A), 사급 자재 사용 원가 배분(발주 수량 비율, 반영 해석) [확인 필요: 회계].', '`SCM_RECEIPT_COST`, `SCM_PURCHASE_LEDGER`'),
 ('세무 확인', '역외거래 범위와 7년 보관(WC-264 A), 수입 부가세 공제 자료(WC-234 A) [확인 필요: 세무].', '`TRADE_DOCUMENT_RETENTION_OVERSEAS`, `SCM_CARGO_SHIPMENT`'),
 ('법무 확인', '하도급 적용 판정: 지금 전제(연매출 2조 원 이하, 상호출자제한기업집단 아님)에서는 중소기업만 적용(WC-438 A). 전제가 바뀌면 다시 판정하고 고정값으로 두지 않음(하도급법 13조 11항, WC-258 A), 대금 연동 기재 예외의 실제 적용(WC-260 A), 지연 이자 고시 이율(WC-263 A) [확인 필요: 법무].', '`SCM_PURCHASE_ORDER`, `SCM_SUPPLIER_PAYMENT`'),
 ('외부 자료', '환율 수집 출처(은행·관세청, WC-231 A), 관세사 수입신고필증 자료 형식(WC-265 A), 외부 검사 업체 보고서 형식(WC-227 A) [확인 필요].', '`SCM_EXCHANGE_RATE`, `SCM_CARGO_SHIPMENT`'),
 ('정책값', '`SOURCING_POLICY` 중 하도급 지연 이자율만 비어 있음 (공식 고시 확인 전, 기준값-4차 A).', '`SOURCING_POLICY`'),
 ('코드 값 [제안]', '부자재 종류, 공정 단계, 원단 가공 유형의 허용 색차, 지연 사유는 예시 값이다.', '공통코드'),
 ('다른 도메인 반영 [닫힘]', '2026-12-20 닫음: 넘긴 일이 모두 반영됐다: 재고 IC-530~IC-532, 상품 PC-340~PC-341, 정산 WC-67~WC-72, 시스템 SY-66~SY-67, 관리자 AD-34, 배치 BT-52, 알림 NT-50, 회원 C-290, 통계 ST-39.', '정책명세 넘김 사항'),
 ('4차 DDL', '모두 4차라 1차 DDL에 없다 (WC-253 A, 차수-2 A). 재고 입고 예정 `PURCHASE_ORDER_LINE_ID`는 컬럼 1차, FK 제약 4차 (1차-6 A, 차수-8 A).', '구현 4차'),
]

PHASE = {t['t']: '4차' for t in T}  # 차수-2 A
PHASE_COL = {}

# 4차 첫 줄 표 (WC-435 조건부 A, 2026-12-25)
import os as _os4, sys as _sys4
_sys4.path.insert(0, _os4.path.join(_os4.path.dirname(_os4.path.abspath(__file__)), '..', 'util'))
exec(compile(open(_os4.path.join(_os4.path.dirname(_os4.path.abspath(__file__)), 'phase4.py'), encoding='utf-8').read(), 'phase4.py', 'exec'))
exec(compile(open(_os4.path.join(_os4.path.dirname(_os4.path.abspath(__file__)), 'phase4b.py'), encoding='utf-8').read(), 'phase4b.py', 'exec'))
exec(compile(open(_os4.path.join(_os4.path.dirname(_os4.path.abspath(__file__)), 'phase4c.py'), encoding='utf-8').read(), 'phase4c.py', 'exec'))
exec(compile(open(_os4.path.join(_os4.path.dirname(_os4.path.abspath(__file__)), 'phase4d.py'), encoding='utf-8').read(), 'phase4d.py', 'exec'))
exec(compile(open(_os4.path.join(_os4.path.dirname(_os4.path.abspath(__file__)), 'phase4e.py'), encoding='utf-8').read(), 'phase4e.py', 'exec'))
exec(compile(open(_os4.path.join(_os4.path.dirname(_os4.path.abspath(__file__)), 'phase4f.py'), encoding='utf-8').read(), 'phase4f.py', 'exec'))
exec(compile(open(_os4.path.join(_os4.path.dirname(_os4.path.abspath(__file__)), 'phase4g.py'), encoding='utf-8').read(), 'phase4g.py', 'exec'))
exec(compile(open(_os4.path.join(_os4.path.dirname(_os4.path.abspath(__file__)), 'phase4h.py'), encoding='utf-8').read(), 'phase4h.py', 'exec'))
exec(compile(open(_os4.path.join(_os4.path.dirname(_os4.path.abspath(__file__)), 'phase4i.py'), encoding='utf-8').read(), 'phase4i.py', 'exec'))
