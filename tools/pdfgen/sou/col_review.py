# 생산·소싱(공급·정산 묶음, 접두어 SCM_) 컬럼 검토 결정 기록 (WC-201~WC-265, 2026-12-12, WC-268은 2026-12-13 화면을 그리다 찾은 빈 곳, 원문 orig/13_지급승인.md). stl/col_review.py 방식.
# 질문 원문은 줄이지 않고 orig/*.md(대화에서 낸 메시지 그대로)에 두고, 이 파일이 그 원문을 질문별로 나눠 결정 튜플을 만든다.
#   orig/0_패턴검토.md: 패턴 검토 원문 (WC-201 경위) / 1_그룹1.md ~ 9_그룹9.md: 결정 단계 질문 원문 (전체 질문 목록은 1_그룹1.md 앞부분)
#   orig/10_반영범위.md: 답을 모두 받은 뒤 알린 반영 범위와 해석 7개 (WC-258 경위) / 11_법령그룹1.md·12_법령그룹2.md: 법령 대조 질문 WC-258~WC-265
# 같은 묶음의 창고 결정(WC-1~WC-13, WC-101~)은 wms/col_review.py, 정산 결정(WC-14~WC-66)은 stl/col_review.py에 있다.
# 튜플: (번호, 제목, 대상, 경위(마크다운 원문), 선택지[(기호, 방식, 장점, 단점)], 추천, 이유, 선택, 답변, 반영)
# 사용: python3 col_review.py <출력.html>  (render.py가 C를 읽어 범위 WC-201~WC-n을 표시한다)
import sys, os, html, re
HERE = os.path.dirname(os.path.abspath(__file__))
def _rd(n): return open(os.path.join(HERE, 'orig', n), encoding='utf-8').read()
ORIG = {k: _rd(n) for k, n in [(0, '0_패턴검토.md'), (1, '1_그룹1.md'), (2, '2_그룹2.md'), (3, '3_그룹3.md'), (4, '4_그룹4.md'), (5, '5_그룹5.md'), (6, '6_그룹6.md'),
                                (7, '7_그룹7.md'), (8, '8_그룹8.md'), (9, '9_그룹9.md'), (10, '10_반영범위.md'), (11, '11_법령그룹1.md'), (12, '12_법령그룹2.md')]}
ANS = {1: 'a, a, a, a, a, a, a', 2: 'a, a, a, a, a, a', 3: 'a, a, a, a, a, a, a, a, a', 4: 'a, a, a, a, a, a, a', 5: 'a, a, a, a, a, a', 6: 'a, a, a, a',
       7: 'a, a, a, a, a, a', 8: 'a, a, a, a, a, a', 9: 'a, a, a, a, a, a', 11: 'a, a, a, a, a', 12: 'a, a, a'}
GNAME = {1: '협력사', 2: '생산 방식·자재 명세·원가 기획', 3: '발주', 4: '입고 연결·검품', 5: '외화·수입', 6: '확정 매입 단가', 7: '협력사 대금', 8: '일정·품질·시즌', 9: '공통',
         11: '하도급 적용·서면·연동·수령·감액', 12: '지급·보관·관세'}
GLABEL = {11: '법령 그룹 1', 12: '법령 그룹 2'}
DAY = {g: '2026-12-12' for g in ANS}
def q(n): return f'`SCM_{n}`'
TARGET = {
 'WC-201': '생산·소싱 결정 번호', 'WC-202': q('SUPPLIER'), 'WC-203': q('SUPPLIER') + ' 역할 Y/N 4개', 'WC-204': q('SUPPLIER') + ' 거래 조건 그룹', 'WC-205': q('SUPPLIER') + ' `CONTACT_JSON_ENC`',
 'WC-206': q('SUPPLIER') + ' 상태·평가 그룹', 'WC-207': '`SCM_FREEBIE_ITEM`·`SCM_SUPPLY_ITEM` 기본 공급처 FK',
 'WC-208': q('PURCHASE_ORDER') + ' `PRODUCTION_METHOD_CD`', 'WC-209': q('MATERIAL') + ', ' + q('STYLE_BOM'), 'WC-210': q('MATERIAL_PRICE'), 'WC-211': q('MATERIAL_LEDGER') + ', ' + q('MATERIAL_STOCK'),
 'WC-212': q('STYLE_TARGET_COST'), 'WC-213': q('SET_COST_ALLOCATION'),
 'WC-214': q('PURCHASE_ORDER') + ', ' + q('PURCHASE_ORDER_LINE'), 'WC-215': q('PRODUCTION_PLAN') + ' `PRODUCTION_ROUND_NO`', 'WC-216': q('PURCHASE_ORDER') + ' `PURCHASE_ORDER_NO`',
 'WC-217': q('PURCHASE_ORDER') + ' `PURCHASE_ORDER_STATUS_CD`', 'WC-218': q('PURCHASE_ORDER_CHANGE'), 'WC-219': q('PURCHASE_ORDER') + ' `SUPPLIER_STYLE_NO`, 라인 `SUPPLIER_ITEM_NO`',
 'WC-220': q('PURCHASE_ORDER') + ' `PURCHASE_ORDER_TYPE_CD`, 라인 품목 칸', 'WC-221': q('PRODUCTION_PLAN') + ' 리오더 그룹', 'WC-222': q('PURCHASE_ORDER_DOCUMENT'),
 'WC-223': '`INV_INBOUND_PLAN` `PURCHASE_ORDER_LINE_ID` (재고 넘김)', 'WC-224': q('PURCHASE_ORDER_LINE') + ' 수량 그룹', 'WC-225': q('DELIVERY_CONFIRMATION'), 'WC-226': q('PURCHASE_ORDER_CHANGE') + ', ' + q('VENDOR_RETURN'),
 'WC-227': q('FACTORY_INSPECTION'), 'WC-228': q('VENDOR_RETURN'), 'WC-229': '품목별 실제 리드타임 (테이블 없음)',
 'WC-230': '공통코드 `SOURCING_CURRENCY`', 'WC-231': q('EXCHANGE_RATE'), 'WC-232': q('PURCHASE_ORDER') + ' 계획 환율 그룹', 'WC-233': q('SHIPMENT') + ', ' + q('SHIPMENT_ITEM'),
 'WC-234': q('SHIPMENT') + ' 통관 그룹', 'WC-235': q('PURCHASE_ORDER') + ' `MANUFACTURING_COUNTRY_CD`',
 'WC-236': q('RECEIPT_COST'), 'WC-237': q('LANDED_COST_CHARGE') + ', ' + q('RECEIPT_COST') + ' `LANDED_COST_JSON`', 'WC-238': q('RECEIPT_COST') + ' `COST_STATUS_CD`, ' + q('LANDED_COST_CHARGE') + ' `LATE_CHARGE_YN`',
 'WC-239': q('RECEIPT_COST') + ' `MATERIAL_LEDGER_ID`',
 'WC-240': q('PURCHASE_LEDGER'), 'WC-241': q('SUPPLIER_PAYMENT'), 'WC-242': q('SUPPLIER_PAYMENT') + ' 선급, ' + q('PURCHASE_LEDGER') + ' 선급 상계', 'WC-243': q('PURCHASE_LEDGER') + ' 차감 근거 그룹',
 'WC-244': q('SUPPLIER_PAYMENT') + ' 기한·지급 그룹', 'WC-245': q('SUPPLIER_PAYMENT') + ' 증빙 그룹, ' + q('SHIPMENT') + ' `IMPORT_VAT_AMT`',
 'WC-246': q('PRODUCTION_SCHEDULE'), 'WC-247': '지연 감시 (배치·알림)', 'WC-248': q('COLOR_LOT_INSPECTION'), 'WC-249': q('COLOR_SWATCH'), 'WC-250': q('SEASON_PLAN'), 'WC-251': '시즌 매출총이익률 (통계 넘김)',
 'WC-252': '테이블 이름 28개', 'WC-253': '테이블 28개 차수', 'WC-254': '관리자 역할·권한 (관리자 넘김)', 'WC-255': '배치 작업 6개 (배치 넘김)', 'WC-256': '관리자 알림 3종 (알림 넘김)', 'WC-257': '테이블 28개 보유 기간',
 'WC-258': q('SUPPLIER') + ' 기업 규모 그룹, ' + q('PURCHASE_ORDER') + ' `SUBCONTRACT_ACT_APPLIED_YN`', 'WC-259': q('PURCHASE_ORDER') + ' 서면 기재 칸, ' + q('PURCHASE_ORDER_DOCUMENT') + ' 서명 칸',
 'WC-260': q('PURCHASE_ORDER') + ' 대금 연동 그룹', 'WC-261': q('DELIVERY_RECEIPT'), 'WC-262': q('VENDOR_RETURN') + ' `FAULT_CD`, ' + q('PURCHASE_LEDGER') + ' 감액 서면 칸',
 'WC-263': q('SUPPLIER_PAYMENT') + ' 기산·지연 이자', 'WC-264': '정책값 보관 기간 2개', 'WC-265': q('SHIPMENT') + ' `CUSTOMS_VALUE_COMPOSITION_JSON`',
}
REF = {
 'WC-201': '생산·소싱은 WC-201부터 쓴다. 정산은 WC-59~WC-100, 창고는 WC-101~WC-200 (창고 새 질문은 WC-129부터).',
 'WC-202': '협력사 상세 `SCM_SUPPLIER`는 외부 업체 `SYS_EXTERNAL_VENDOR`와 1:1 공유 PK(`EXTERNAL_VENDOR_ID`)다. 지시 규칙 5 예외 목록에 더함. 외부 업체 유형 `PRODUCTION_SUPPLIER`는 시스템 넘김.',
 'WC-203': '역할 Y/N 4개(봉제·원단·부자재·완사입), 하나 이상 Y CHECK.',
 'WC-204': '생산 국가(국가 공통코드, CHECK 없음), 거래 통화, 결제 조건, 지급 일수, 선급 비율, 인도 조건, 기본 생산 방식. 발주가 그때 조건을 사본으로 남김. 조건 변경 이전·이후 값은 데이터 변경 로그(시스템 넘김).',
 'WC-205': '담당자 연락처는 JSON 통째 암호문 `CONTACT_JSON_ENC`. 검색 해시 없음. 개인정보 보유 공통 컬럼 4개(보유 사유 `SUPPLIER_CONTACT`, WC-257 A).',
 'WC-206': '거래 상태 4개(신규 검토 기본·거래 중·신규 발주 보류·거래 종료), 상태 변경 일시, 거래 종료면 종료 일자 필수 CHECK, 평가 등급·평가 일자. 상태 변경은 `SYS_STATUS_HIST`(시스템 넘김).',
 'WC-207': '창고 부 사은품·운영자재 품목의 기본 공급처 FK는 외부 업체 그대로 두고 유형 조건에 부자재 역할 Y인 생산 협력사 `PRODUCTION_SUPPLIER`를 더함(앱 검사 + 매일 검증, `wms/data.py` 사은품 품목 설명, 창고 `CONFIRM` "공급처" 닫음, 창고 정책명세 넘김 줄 [반영], 반영 해석 7, 같은 묶음이라 함께 반영). 컬럼은 그대로.',
 'WC-208': '생산 방식(완사입·임가공·ODM)은 발주 행에 두고 협력사 행에는 기본값만. 임가공이면 사급 자재 목록 JSON 필수 CHECK.',
 'WC-209': '부자재 마스터 `SCM_MATERIAL`(코드 `TR` + 5자리)과 스타일 자재 명세 `SCM_STYLE_BOM`(원단은 상품 `PRD_FABRIC`, 부자재는 부자재 마스터, 원단·부자재 중 하나 CHECK, 소요량 `DECIMAL(12,4)`·재고 단위, 공급 주체).',
 'WC-210': '자재 공급 단가 `SCM_MATERIAL_PRICE`(품목 × 공급처 × 적용 시작, 통화·단가·최소 주문, 기본 공급처 Y는 품목마다 하나 함수 UK).',
 'WC-211': '자재 원장 `SCM_MATERIAL_LEDGER`(사유 9개, 보관처 본사·협력사, 중복 방지 키 UK, 정정은 반대 행)와 자재 현재고 `SCM_MATERIAL_STOCK`(품목 × 보관처 × 로트, 원장 합계는 매일 검증). 사유 값과 보관처는 반영 해석 2.',
 'WC-212': '목표 원가 `SCM_STYLE_TARGET_COST`(스타일 × 원가 버전, 원단·부자재·공임·기타, 목표 원가율, 승인). 확정 원가와 비교는 조회.',
 'WC-213': '세트 원가 배분 `SCM_SET_COST_ALLOCATION`(세트 SKU × 구성 SKU × 적용 시작, 배분율 합계 100은 앱 검사 + 매일 검증, 잔차는 구성 SKU ID가 가장 작은 행이 흡수, 반영 해석).',
 'WC-214': '발주 헤더 `SCM_PURCHASE_ORDER` + 라인 `SCM_PURCHASE_ORDER_LINE`(라인은 SKU·원단·부자재·사은품·운영자재 중 하나 CHECK).',
 'WC-215': '생산 차수는 생산 계획 `SCM_PRODUCTION_PLAN`(스타일 × 생산 차수 UK). 발주는 계획 하나를 가리킴.',
 'WC-216': '발주 번호 `PO` + YYMM + `-` + 순번 4자리 `VARCHAR(11)` UK, 형식 CHECK, `GET_LOCK` 채번. 재사용 금지 유형 `PURCHASE_ORDER_NO`는 시스템 넘김. 지급 번호 `SP` + 같은 형식(반영 해석).',
 'WC-217': '상태 5개(작성 중·결재 대기·발주 확정·입고 완료·취소), 전이표는 정책명세 부록 [제안], 이력은 `SYS_STATUS_HIST`.',
 'WC-218': '발주 변경 `SCM_PURCHASE_ORDER_CHANGE`(차수, 사유 8개, 요청 쪽, 이전·이후 JSON, 협력사 합의, 결재, 반영 일시). 변경 서면은 발주서 발급 행(WC-222 A).',
 'WC-219': '협력사 품번은 발주 헤더 `SUPPLIER_STYLE_NO`와 라인 `SUPPLIER_ITEM_NO`에 둔다. 마스터 매핑 테이블 없음.',
 'WC-220': '발주 유형 3개(생산·자재·비판매 품목, 반영 해석 1). 자재 발주 입고는 재고 입고 예정을 만들지 않고 자재 원장 입고 행으로 들어감.',
 'WC-221': '생산 계획에 리오더 여부, 판단 근거 예외 JSON, 계획 사유, 리오더 마감 지남 표시. 판매·재고 숫자는 조회(재고 등급 기준, 상품 판매 일 집계).',
 'WC-222': '발주서 발급 `SCM_PURCHASE_ORDER_DOCUMENT`(문서 버전, 최초·변경, 파일 경로·해시, 발급 일시·방법·관리자, 협력사 수령). 서명은 WC-259 A.',
 'WC-223': '발주 라인 1 : 입고 예정 N. 재고 입고 예정에 `PURCHASE_ORDER_LINE_ID` FK(컬럼은 재고 넘김, 이름 확정·제약 2차). 발주 확정 트랜잭션이 입고 예정을 만들고, 납기 변경은 입고 예정일을 고침.',
 'WC-224': '라인 수량 = 입고 예정 예정 수량 합계 + 라인 취소 수량(앱 검사 + 매일 검증). 라인에 발주·취소·입고 수량 캐시와 행 버전.',
 'WC-225': '납기 확인 `SCM_DELIVERY_CONFIRMATION`(입고 예정 × 확인 순번, 확답 일시·확답 납기·지연 사유·다음 확인일). 재고 IC-441 A 넘김 닫기 대상.',
 'WC-226': '초과분 수락은 발주 변경 사유 `OVER_DELIVERY_ACCEPTED`로 예정 수량을 먼저 늘림(재고 IC-444 A), 받지 않은 초과분은 업체 반품 유형 `UNRECEIVED_RETURN`, 잔량 취소는 `REMAINDER_CANCELED`(재고 IC-436 A).',
 'WC-227': '공장 검품 `SCM_FACTORY_INSPECTION`(발주 × 검품 순번, 중간·최종, 검사자 관리자 또는 외부 검사 업체 하나 CHECK, AQL·표본·불량 수량, 판정, 불량 유형·사진 JSON). 외부 업체 유형 `INSPECTION_AGENCY`는 시스템 넘김.',
 'WC-228': '업체 반품·차감 `SCM_VENDOR_RETURN`(유형 4개 반영 해석 5, 귀책, 반품 수량·차감 금액, 재고 원장 키 값 참조, 대체 입고 예정 FK, 협력사 합의). 차감은 매입 확정 원장 차감 행으로.',
 'WC-229': '리드타임은 테이블 없이 발주 확정 → 입고 예정 첫 도착 조회. 재고 등급 기준 표준 조달 일수와 차이가 정책값 `LEADTIME_DIFF_ALERT_DAYS`([미정])를 넘으면 알림 `SCM_LEADTIME_ALERT`(알림 넘김).',
 'WC-230': '통화 공통코드 그룹 `SOURCING_CURRENCY`(KRW·USD·CNY·VND·EUR·JPY, 설명에 소수 자릿수·환율 단위). 통화 칸은 모두 `CHAR(3)` + CHECK. 그룹 이름은 반영 때 다른 부와 겹치지 않게 정함.',
 'WC-231': '환율 `SCM_EXCHANGE_RATE`(통화 × 유형 × 적용 시작 UK, 매매기준율·과세환율, 단위 1·100, 출처·입력 방식). 수집 배치는 배치 넘김.',
 'WC-232': '발주 확정 때 계획 환율·기준 일자·원화 계획 금액 사본. 확정 단가는 실제 환율(WC-236 A).',
 'WC-233': '선적 `SCM_SHIPMENT`(B/L UK, 포워더, 운송 수단, 출항·도착)과 선적 상품 `SCM_SHIPMENT_ITEM`(선적 × 입고 예정 UK, N:M). 외부 업체 유형 `FORWARDER`는 시스템 넘김.',
 'WC-234': '통관 칸을 선적 행에(수입신고번호 UK, 신고·수리 일자, 과세환율 FK·사본, 과세가격, 관세, 수입 부가세, 수입세금계산서 번호, 관세사, 세번 JSON). 신고하면 통관 칸 필수 CHECK. 한 B/L을 나눠 신고하면 선적 행을 나눔.',
 'WC-235': '발주 제조국 `MANUFACTURING_COUNTRY_CD`(국가 공통코드). 발주 확정 때 상품 고시 제조국과 같은지 앱 검사 + 매일 검증(상품 넘김).',
 'WC-236': '입고 원가 `SCM_RECEIPT_COST`(입고 예정 또는 자재 입고 행 하나, 상품 대가 외화·환율·원화, 사급 자재 사용 원가, 부대비, 확정 원화 단가 `DECIMAL(18,4)`). 정산 품목 월 원가가 읽음(정산 넘김). 사급 자재 원가는 발주 수량 비율로 나눔(반영 해석).',
 'WC-237': '부대비 청구 `SCM_LANDED_COST_CHARGE`(청구 업체, 유형 8개(공통코드 설명에 배분 기준: 관세·보험은 과세가격 비율, 나머지 수량 비율), 선적 또는 발주 하나 CHECK). 배분 결과는 입고 원가 JSON.',
 'WC-238': '입고 원가 상태 임시·확정. 마감 때 청구가 없는 부대비는 표준 비율(정책값 [미정] 2개)로 임시 확정하고, 확정 뒤 온 청구는 늦은 청구 Y + 정산 조정 원장 키(정산 넘김).',
 'WC-239': '사은품·운영자재는 입고 예정, 원단·부자재는 자재 원장 입고 행에 입고 원가 행(반영 해석 3).',
 'WC-240': '매입 확정 원장 `SCM_PURCHASE_LEDGER`(사건 4개, 확정 시점은 인도 조건: FOB·CIF 출항, DDP·국내 입고, 대상은 입고 예정·선적 상품·자재 입고 행 중 하나 CHECK, 반영 해석 4, 정정은 반대 행).',
 'WC-241': '지급 건 `SCM_SUPPLIER_PAYMENT`(유형 4개, 상태 5개, 근거 원장 행이 지급 건 FK를 가짐). 은행 이체 참조 번호. [보완] 2026-12-13 WC-268 A로 상태 "승인"과 승인 관리자·승인 일시를 더함(상태 6개).',
 'WC-242': '선급은 발주 하나를 가리키는 지급 건, 잔금 때 원장 선급 상계 행(−)으로 상계 CHECK.',
 'WC-243': '차감 행은 차감 사유 + 근거(업체 반품·납기 확인·발주 변경) 하나 + 협력사 합의 일시 CHECK.',
 'WC-244': '지급 기한(약정 지급일 ≤ 법정 기한 CHECK) 감시는 배치 `SCM_PAYMENT_DUE_MONITOR`·알림 `SCM_PAYMENT_DUE_ALERT`(넘김). 송금은 기업 뱅킹(시스템 밖), 완료는 정산 계좌 대사가 협력사 대금으로 확인(정산 WC-39 A). 재무 역할이 지급 요청. [보완] 2026-12-13 WC-268 A로 재무 승인자가 승인한 뒤 송금.',
 'WC-245': '세금계산서·계산서·해외 인보이스는 지급 건 증빙 그룹(유형·번호·작성 일자·공급가액·세액). 수입 부가세는 선적 행(정산 월 부가세 넘김).',
 'WC-246': '공정 일정 `SCM_PRODUCTION_SCHEDULE`(발주 × 공정 단계 UK, 예정·실적 일자). 단계 공통코드 설명에 생산 방식별 기본 단계.',
 'WC-247': '예정이 지났는데 실적이 없는 단계·납기 확인 지연은 배치 `SCM_DELAY_MONITOR`가 알림 `SCM_DELAY_ALERT`로 담당에게(배치·알림 넘김). 협력사 통지는 하지 않음.',
 'WC-248': '컬러 로트 판정 `SCM_COLOR_LOT_INSPECTION`(원단 × 컬러 × 로트 UK, 측정·기준 Lab 사본, 기준 개정 번호, ΔE00, 허용 색차 사본(원단 가공 유형 설명), 판정). 상품 PC-259 A 넘김 닫기 대상.',
 'WC-249': '기준 견본 `SCM_COLOR_SWATCH`(견본 번호 UK, 상태 3개, 보관 위치·대여처·반납 예정·폐기 CHECK). 상품 PC-258 A 넘김 닫기 대상.',
 'WC-250': '시즌 생산 계획 `SCM_SEASON_PLAN`(시즌 × 브랜드, 매입 예산, 디자인 확정·초도 입고·리오더 요청 마감). 상품 PC-247 A 넘김 닫기 대상.',
 'WC-251': '시즌 매출총이익률 실적은 통계 2차 목록 넘김. 이 부에 집계 테이블 없음.',
 'WC-252': '접두어 `SCM_` + 본체(예: `SCM_PURCHASE_ORDER`). 28개 모두 이름 후보.',
 'WC-253': '28개 모두 2차. 1차 DDL에 없다.',
 'WC-254': '2차 역할 `PRODUCTION`(발주 작성·납기·검품)과 `PRODUCTION_APPROVER`(발주·변경 결재), 지급 요청은 재무 `FINANCE`. 관리자 넘김.',
 'WC-255': '2차 작업 6개: 환율 수집 `SCM_EXCHANGE_RATE_COLLECT`, 지연 감시 `SCM_DELAY_MONITOR`, 지급 기한 감시 `SCM_PAYMENT_DUE_MONITOR`, 리드타임 감시 `SCM_LEADTIME_MONITOR`, 매일 검증 `SCM_SOURCING_DAILY_CHECK`, 보관 정리 `SCM_SOURCING_RETENTION_PURGE`(파기 작업 표시). 배치 넘김.',
 'WC-256': '관리자 알림 3종 `SCM_DELAY_ALERT`·`SCM_PAYMENT_DUE_ALERT`·`SCM_LEADTIME_ALERT`(이메일). 알림 넘김.',
 'WC-257': '장부성 7개는 정산 `LEDGER_RETENTION_PERIOD`(120개월), 거래 서류는 정책값 `TRADE_DOCUMENT_RETENTION_*`, 운영 기록은 `OPERATION_RECORD_RETENTION`(36개월), 담당자 연락처는 `SUPPLIER_CONTACT_RETENTION`(12개월). 보유 사유 값 `SUPPLIER_CONTACT`는 회원 그룹에 더함(번호는 생산·소싱 블록).',
 'WC-258': '협력사 기업 규모(중소·중견·대·해외)·확인 일자·직전 사업연도 매출액, 발주·업체 반품·지급 건에 하도급법 적용 여부 사본(발주 확정 때 판정). 정책값 `COMPANY_SIZE_CONFIRM_CYCLE` 12개월. [확인 필요: 법무].',
 'WC-259': '발주에 하도급 서면 기재 칸(검사 방법, 지급 방법, 사급 자재 인도, 감액 조건 JSON, 견적서 파일)과 하도급 적용이면 확정 때 필수 CHECK, 서면 발급이 첫 공정 실적일 전(앱 검사 + 매일 검증). 발주서 발급에 서명 방법·양측 서명 일시.',
 'WC-260': '대금 연동 구분(연동·기재 예외 90일·1억·미연동 합의), 연동 조건 JSON, 미연동 사유 CHECK. 공급원가 변동 조정 신청은 발주 변경 사유 `COST_ADJUSTMENT_REQUEST`.',
 'WC-261': '납품 수령 기록 `SCM_DELIVERY_RECEIPT`(재고 원장 입고 행 1개 = 1행, 수령증명서 발급 일시·파일, 검사 결과·합격·불합격 수량, 검사 완료·통지 일시). 통지는 수령일 + 정책값 `INSPECTION_NOTICE_DUE_DAYS`(10일) 안(앱 검사 + 매일 검증). [보완] 2026-12-12 창고 본 설계 WC-145 A로 창고 입고 `RECEIPT_ID` FK → `SCM_RECEIPT`와 UK (`RECEIPT_ID`, `INBOUND_PLAN_ID`)를 더함(재고 원장 값 참조는 그대로).',
 'WC-262': '업체 반품 귀책 `FAULT_CD`(하도급 적용이면 본사 원재료 귀책 저장 거부 CHECK, 10조 2항), 매입 원장 차감은 근거 감액 조건 키·감액 서면 발급 일시·경로 필수 CHECK(11조, 시행령 7조의2).',
 'WC-263': '지급 건 기산 구분·기산 일자·법정 기한(기산 + 60일), 유형 지연 이자(근거 지급 건·지연 일수·이자율 CHECK, 이율 정책값 [미정]).',
 'WC-264': '거래 서류 보관 정책값을 국내 60개월·해외 84개월로 나눔(국세기본법 85조의3 2항 역외거래 7년, 관세법 시행령 3조 5년보다 김). [확인 필요: 세무].',
 'WC-265': '선적 행 과세가격 구성 JSON(상품 대가·운임·보험료·사급 자재 가산(근거 자재 원장 행 ID)·기타 가산·과세가격, 합계 = 신고 과세가격 앱 검사, 관세법 30조 1항).',
}
def _sections(md):
    out = []
    for m in re.finditer(r'^#{2,3} (WC-\d+)\.? ([^\n]*)\n(.*?)(?=^#{2,3} WC-|^---|\Z)', md, re.S | re.M):
        out.append((m.group(1), m.group(2).strip(), m.group(3).strip()))
    return out
def _opts(body):
    rows = [l for l in body.split('\n') if l.startswith('| ')]
    i = next(k for k, l in enumerate(rows) if l.startswith('| 안 |') or l.startswith('| 기호 |'))  # 앞쪽 예시 표는 건너뜀
    hd = [x.strip() for x in rows[i].strip().strip('|').split(' | ')]
    o = []
    for l in rows[i + 1:]:
        if re.match(r'^\|\s*-', l): continue
        c = [x.strip() for x in l.strip().strip('|').split(' | ')]
        assert len(c) == len(hd), l
        if len(hd) == 5: c = [c[0], f'{c[1]} ({hd[2]}: {c[2]})', c[3], c[4]]  # WC-20·WC-42: 예시 금액 열을 방식 칸에 붙임
        if not re.match(r'^\**[A-D]\**$', c[0]): break
        o.append((c[0].strip('*'), c[1], c[2], c[3]))
    assert len(o) >= 2, body[:80]
    return o
def _rec(body):
    m = re.search(r'^\*\*추천:? ([A-D])[.:]\*\*(.*)\Z', body, re.M | re.S)
    return m.group(1), m.group(2).strip()
def _why(body):
    return re.split(r'\n\| (?:기호|안) \|', body)[0].strip()

C = []
_first = {}
GROUP_OF = {}
for g in [1, 2, 3, 4, 5, 6, 7, 8, 9, 11, 12]:
    md_ = ORIG[g].split('\n## 기록')[0]; secs = _sections(md_); ans = [x.strip().upper() for x in ANS[g].split(',')]
    assert len(secs) == len(ans), (g, len(secs), ans)
    head = re.split(r'^#{2,3} WC-\d+', md_, maxsplit=1, flags=re.M)[0].strip()
    lab = GLABEL.get(g, f'그룹 {g}')
    for k, ((no, ti, body), a) in enumerate(zip(secs, ans)):
        rec, rs = _rec(body); why = _why(body)
        if k == 0:
            pre = f'[{lab} 질문 메시지 앞부분 원문]\n{head}\n\n[질문 원문]\n'
            if g == 1:
                pre = ('경위: bellashoes24 계정이 사은품·운영자재 넘김 받기 커밋 뒤 사용자 "다음 작업 제안해" → 제안 A(생산·소싱 설계) "a 진행"으로 패턴 검토(아래 원문, 축 8개, 세부 56개. 기록 주: 원문 끝은 "세부 46개(축 40 + 공통 6)"로 적었으나 축 세부 목록은 50개다)를 냈고, 사용자 "진행"으로 질문 57개 9개 그룹을 냈다. '
                       '답을 모두 받은 뒤 법령 원문 대조로 질문 8개(WC-258~WC-265)를 더해 65개다. 하도급법·관세법 원문은 사용자가 `docs/pdf/법률/`에 넣어 줌("추가했어").\n\n'
                       '[패턴 검토 원문]\n' + ORIG[0].strip() + '\n\n' + pre)
            if g == 11:
                pre = ('경위: 그룹 9 답 뒤 법령 원문(하도급법·시행령, 관세법·시행령, 국세기본법, 부가가치세법, 상법)과 대조해 낸 질문이다. 법령 그룹 2 답 뒤 반영 범위(아래 원문)를 알리고 사용자 "반영해"로 반영했다.\n\n[반영 범위 원문]\n'
                       + ORIG[10].strip() + '\n\n' + pre)
            why = pre + why; _first[g] = no
        else:
            why = f'{lab}의 앞부분 원문은 {_first[g]} 경위.\n\n[질문 원문]\n' + why
        GROUP_OF[no] = g
        C.append((no, ti, TARGET[no], why, _opts(body), rec, rs, a, f'{lab} ({GNAME[g]}) 답 "{ANS[g]}" ({no} {a})' + (', 추천안' if a == rec else ''), REF[no]))
C.sort(key=lambda c: int(c[0][3:]))
assert [c[0] for c in C] == [f'WC-{i}' for i in range(201, 201 + len(C))], [c[0] for c in C]
assert set(TARGET) == set(REF) == {c[0] for c in C}
# 2026-12-13 WC-268 (생산·소싱 화면을 그리다 찾은 빈 곳 1개, WC-266·WC-267은 창고)
_h, _b = _rd('13_지급승인.md').split('## 질문 (대화 원문)')
_ti, _b = re.search(r'### WC-268\. ([^\n]+)\n(.*)', _b, re.S).groups()
_r, _rs = _rec(_b.strip())
C.append(('WC-268', _ti, q('SUPPLIER_PAYMENT') + ' `SUPPLIER_PAYMENT_STATUS_CD`·`APPROVED_ADMIN_USER_ID`·`APPROVED_AT`', _h.split('\n', 1)[1].strip() + '\n\n[질문 원문]\n' + _why(_b.strip()), _opts(_b.strip()), _r, _rs, 'A', '"a", 추천안',
  '지급 건에 상태 `APPROVED`(승인, 지급 요청과 지급 완료 사이, 값 번호 104271 `LATE_VALS`), `APPROVED_ADMIN_USER_ID`(FK, IX)·`APPROVED_AT`(컬럼 +2). CHECK 2개: 요청 관리자와 승인 관리자는 다른 사람, 승인·지급 완료면 승인 일시 필수. '
  '반영 해석: 반려하면 요청·승인 칸과 이체 참조 번호를 비우고 협력사 확인으로 돌아감([제안], 정책명세 부록 전이표). 지급 기한 알림은 요청이나 승인이 끝나지 않은 지급 건이 대상. 정산 계좌 대사는 승인 상태인 지급 건만 지급 완료로 바꾸고, 승인 전에 나간 출금은 차이 건(정산 정책명세 회사 계좌 조). '
  '테스트 데이터 지급 완료 3건에 승인자 32. 생산·소싱 화면 ⑤의 [확인 필요]를 닫음. 2차 테이블이라 1차 DDL 영향 없음.'))
GROUP_OF['WC-268'] = 13; _first[13] = 'WC-268'; DAY[13] = '2026-12-13'
CHANGED = {}

CSS = open(os.path.join(HERE, '..', 'ord', 'style.css'), encoding='utf-8').read().replace('size: A4 landscape', 'size: A4')
CSS += '\ncode { overflow-wrap:anywhere; } .md table { margin:4px 0 6px; } .md ul { margin:2px 0 2px 16px; padding:0; } .md h3, .md h4 { font-size:9.6pt; margin:8px 0 3px; font-weight:400; color:#1f4e79; }'
def il(s):
    s = html.escape(str(s)); p = s.split('`')
    s = ''.join(f'<code>{x}</code>' if i % 2 else x for i, x in enumerate(p))
    s = re.sub(r'\*\*(.+?)\*\*', r'<b>\1</b>', s)
    s = s.replace('&lt;br&gt;', '<br>')  # 표 칸 안 줄바꿈은 원문 그대로 <br>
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
        m = re.match(r'^( *)(?:- |\d+\. )(.*)$', l)
        if m:
            items = []
            while i < len(lines):
                m = re.match(r'^( *)(- |\d+\. )(.*)$', lines[i])
                if not m: break
                items.append((len(m.group(1)) // 2, (m.group(2) if m.group(2) != '- ' else '') + m.group(3))); i += 1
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
def one(c):  # 결정 하나 (전체 기록과 결정별 PDF가 함께 씀)
    (no, ti, tg, why, opts, rec, rs, sel, ans, ref) = c
    b = []
    b.append(f'<h2 class="t">{no}. {il(ti)}</h2><table class="info"><tr><td>대상</td><td>{il(tg)}</td></tr><tr><td>경위·질문 원문</td><td>{md(why)}</td></tr></table>')
    b.append('<table><tr><th style="width:44px">선택지</th><th>방식</th><th>장점</th><th>단점</th></tr>')
    for (l, m, p, n) in opts:
        st = ' style="background:#e3eefb"' if l == sel else ''
        b.append(f'<tr{st}><td class="n"{" style=font-weight:700" if l == rec else ""}>{l}</td><td>{il(m)}</td><td>{il(p)}</td><td>{il(n)}</td></tr>')
    b.append(f'</table><p><b>추천: {rec}.</b> {il(rs)}</p>')
    b.append(f'<table class="info"><tr><td>선택</td><td>{sel or "답변 전"}</td></tr><tr><td>사용자 답변</td><td>{il(ans)}</td></tr><tr><td>반영</td><td>{md(ref)}</td></tr></table>')
    return ''.join(b)


if __name__ == '__main__':
    nb = sum(1 for c in C if c[7] != c[5])
    b = ['<h1>생산·소싱 (공급·정산) 컬럼 검토 결정 (WC-201~WC-265, %s)</h1>' % C[-1][0],
         f'<div class="meta">자체 브랜드 패션 온라인몰 DB 설계 · MySQL 8.4 LTS (MY-1~MY-14) · 2026-12-12~13 · {len(C)}개 결정 · 추천과 다른 선택 {nb}개</div>',
         '<div class="box">공급·정산 묶음의 생산·소싱 부 테이블 28개(모두 2차)의 결정이다. 패턴 검토(축 8개 + 공통, 세부 56개, 원문의 "46개"는 틀린 수) 뒤 9개 그룹으로 물은 질문 57개(WC-201~WC-257)와 법령 대조로 더한 질문 8개(WC-258~WC-265), 2026-12-13에 더한 WC-268(지급 승인 기록)이다. WC-266·WC-267은 창고 결정이다. '
         '패턴 검토 원문과 전체 질문 목록은 WC-201 경위에, 반영 범위와 해석 7개는 WC-258 경위에 있다. 질문 원문은 대화에서 낸 메시지를 줄이지 않고 옮겼다. 굵은 기호가 추천안이고, 추천은 참고용이다. 고른 안은 파란 행이다. 반영 칸의 "반영 해석"은 질문에 없어 반영할 때 정리한 것이다.</div>',
         '<h2>목록</h2><table><tr><th>번호</th><th>제목</th><th>대상</th><th>추천</th><th>선택</th></tr>']
    for c in C:
        b.append(f'<tr><td class="n">{c[0]}</td><td>{il(c[1])}</td><td>{il(c[2])}</td><td class="n">{c[5]}</td><td class="n">{c[7]}</td></tr>')
    b.append('</table>')
    for c in C: b.append(one(c))
    html_ = f'<!doctype html><html lang="ko"><head><meta charset="utf-8"><title>생산·소싱 컬럼 검토 결정</title><style>{CSS} body{{font-size:9.4pt}} h2.t{{page-break-before:auto;margin-top:22px}}</style></head><body>{"".join(b)}</body></html>'
    open(sys.argv[1], 'w', encoding='utf-8').write(html_)
    print(len(C))
