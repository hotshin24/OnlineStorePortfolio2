# 창고 본 설계 결정 기록 (2026-12-12, WC-129~WC-194, reviewelio24 계정). 질문 원문은 orig/10~21(대화에서 낸 메시지 그대로). wms/col_review.py가 build()를 불러 C 끝에 더한다.
import re, os, sys
HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.join(HERE, '..', 'handoff'))
from q1210 import _split
def rd(n): return open(os.path.join(HERE, 'orig', n), encoding='utf-8').read()
FILES = ['11_본설계_그룹1.md', '12_본설계_그룹2.md', '13_본설계_그룹3.md', '14_본설계_그룹4.md', '15_본설계_그룹5.md', '16_본설계_그룹6.md', '17_본설계_그룹7.md', '18_본설계_그룹8.md', '19_본설계_그룹9.md', '20_본설계_그룹10.md']
ANS = ['a, a, a, a, b, a, a, a', 'a, a, a, b, a, a, a', 'a, a, a, a, a, a, a, a', 'a, a, a, a, a, a, a', 'a, a, a, a, a', 'a, a, b, a', 'a, a, a, a, a, a', 'a, a, a, a, a, a', 'a, a, a, a, a, a, a, a', 'a, a, a, a, a, a, a']
SEL = {133: 'B', 140: 'B', 166: 'B'}
CTX = ('경위: 2026-12-12 reviewelio24 계정. 배송 사고 넘김 받기 커밋(`1bdfdc3`) 뒤 사용자 "다른 계정 검토하고 설계 다음 작업 제안" → 제안 A(창고 본 설계) "a" → 다른 도메인이 창고로 넘긴 일과 이미 정한 결정을 모은 패턴 검토(축 9개, 세부 68개, 아래 원문) → "진행해" → '
       '결정 단계 질문 66개 10개 그룹(붙어 있는 세부 두 쌍을 합침), 답 ' + ', '.join(f'그룹 {i} "{a}"' for i, a in enumerate(ANS, 1)) + ', 모두 추천안(WC-133·WC-140·WC-166은 추천 B) → 반영 범위와 해석 7개(아래 원문) → "진행해". '
       '생산·소싱(bellashoes24 계정, WC-201~WC-265)이 같은 날 먼저 커밋되어 그 뒤에 공유 파일을 고쳤다.\n\n[패턴 검토 원문]\n')
_L, _S, _M, _P = '`SCM_STOCK_LOT`', '`SCM_LOCATION_STOCK`', '`SCM_STOCK_MOVEMENT`', '`SCM_PICKING_LINE`'
R = {
129: (_S, '선반 재고 행: 대리 PK + UK (로케이션, 로트), 품목 칸 3개는 로트의 사본이고 생성 컬럼 품목 키로 로트와 복합 FK. 비워진 일시와 0 ⇔ 비워짐 CHECK(반영 때 더함), 빈 행 삭제 기간은 정책값 [미정].'),
130: (f'{_S}, {_L}, `SCM_RECEIPT_LINE`', 'SKU·사은품·운영자재 칸 3개 중 정확히 하나 CHECK. 로트와 선반 재고에 두고, 다른 작업 줄은 로트로 품목을 안다.'),
131: (_L, '로트 테이블, 번호 `LT` + 연월일 + `-` + 4자리, 함수 UK (입고 예정, 제조연월). 처음 입고 일시와 마지막 출고 일시(보관 기산)를 둠.'),
132: (_L, '로트 미상 여부, 품목마다 미상 행 하나(함수 UK), 미상이면 입고 예정·제조연월 NULL CHECK. 피킹에서 가장 먼저.'),
133: (f'{_L} `SHIPMENT_STOP_YN`', '출고 중지 여부·사유·변경 일시. 반영 해석: 켜는 트랜잭션에서 재고 보류 건을 만들어 정상 수량을 보류로 옮기고 새 주문을 막음(재고 넘김).'),
134: (f'{_S} `PICK_RESERVED_QTY`', '피킹 예정 수량 ≤ 선반 수량 CHECK. 선반 이동 지시도 같은 칸으로 잡음(반영 해석).'),
135: ('`INV_STOCK.LOCATION_ID`', '재고 컬럼 그대로. 적치 추천 ①과 보충 대상의 기준 자리로 씀(정책명세).'),
136: ('`SCM_LOCATION` `MIXED_ITEM_RULE_CD`', '로케이션에 혼적 규칙 값 3개(기본 자유). 적치 저장 때 앱 검사 + 매일 검증.'),
137: ('작업 테이블 전체', '업무별 헤더 + 줄(입고, 검수, 피킹, 선반 이동, 실사, 처분), 세트 작업은 줄 없이 1행, 선반 이동 기록 하나.'),
138: ('작업 확정 트랜잭션', '정책명세 잠금 순서 항: 주문·배송·클레임 → 창고 작업 → 입고 예정 → 재고 현재고 → 선반 재고(ID 순). 컬럼 없음.'),
139: ('`INV_STOCK_LEDGER` `RECEIPT_ID`·`RECEIPT_INSPECTION_ID`·`DISPOSAL_WORK_ID`', '재고 원장은 작업 헤더 ID 그대로(IC-101 C를 닫음). FK로 바꿀지는 재고 넘김.'),
140: ('`WORK_STATUS_CD`, `STOCKTAKE_STATUS_CD`, `DISPOSAL_STATUS_CD`', '공통 상태 4개와 일시 3개, 이력은 `SYS_STATUS_HIST`, 피킹은 남기지 않음. 반영 해석: 실사에 재실사 대기·확정 대기, 처분에 승인 대기·반려. 상태 이력 대상은 시스템 넘김.'),
141: ('작업 헤더 담당·순서 그룹', '우선순위 3개, 목표 일시, 담당 관리자, 배정 일시. 줄과 이동 기록에 실제 작업자.'),
142: ('작업 번호 7개, `CONFIRM_METHOD_CD`', '앞 글자 입고 `RC`, 검수 `IN`, 피킹 `PK`, 선반 이동 `MV`, 실사 `ST`, 처분 `DP`, 세트 `SW`(반영 해석). 줄에 확인 방법·일시·작업자.'),
143: ('`ORIGINAL_…_ID`, `REVERSED_…_LINE_ID`', '재고가 바뀌는 입고·검수·처분·세트 작업에 원래 작업 자기 FK, 입고·검수·처분 줄에 취소하는 줄(UK, 반대 부호 CHECK). 선반 이동 기록은 반대 행.'),
144: ('`SCM_RECEIPT`', '도착 전이면 대기 상태의 입고 작업, 도착 예정 일자. ID를 재고 입고 예정 `WMS_INBOUND_ORDER_ID`에 적음(IC-447 A).'),
145: ('`SCM_RECEIPT`, `SCM_DELIVERY_RECEIPT` `RECEIPT_ID`', '도착 1번 = 1행. 생산·소싱 납품 수령 기록에 `RECEIPT_ID` FK와 UK (입고, 입고 예정)를 더하고 재고 원장 값 참조는 유지(생산·소싱 WC-261 반영 칸 [보완]).'),
146: ('`RECEIPT_TYPE_CD`', '값 7개. 고객 반품 ⇔ 회수 운송장, 택배 반송 ⇔ 반송된 운송장 CHECK. 입고 예정은 줄에 있어 앱 검사 + 매일 검증.'),
147: ('`SCM_RECEIPT_LINE` 고객 물품 그룹, `LOCATION_USAGE_CD`', '미확인 입고 번호(`UI` + 연월일 + `-` + 4자리, 클레임 `UNIDENTIFIED_INBOUND_NO`와 같은 값), 보관 로케이션, 설명, 사진. 용도 값 `CUSTOMER_GOODS`(2차). 알림 일수 정책값 7 [예].'),
148: ('`SCM_RECEIPT_LINE` `PLANNED_QTY`·`COUNTED_QTY`·`RECEIVED_QTY`', '처리 구분 값 5개(받음, 처리 대기, 미입고 반송, 미확인, 고객 물품), 받음이 아니면 받은 수량 0 CHECK, 결정 관리자·일시.'),
149: ('`SCM_RELOCATION`, `SCM_RELOCATION_LINE`', '선반 이동 작업 유형 4개, 검수 완료 때 적치 작업 자동 생성, 실제 선반 저장.'),
150: ('`SCM_RELOCATION_LINE` `RECOMMENDED_LOCATION_ID`', '추천 순서는 정책명세, 추천 선반과 실제 선반을 모두 남김.'),
151: ('적치 추천', '기다리던 확보가 할당된 수량만큼 출고 대기 선반을 추천(정책명세). 컬럼 없음.'),
152: ('`SCM_RECEIPT_INSPECTION`', '검수 방법 값 2개, 표본 비율·허용 불량 비율 사본, 전수 전환 일시. 정책값 2개(비율 10% [예], 허용 불량 [미정]).'),
153: ('`SCM_RECEIPT_INSPECTION_LINE`', '정상 + 불량 + 보류 = 검수한 수량 CHECK, 불량 사유별 수량 JSON(재고 불량 사유 그룹 값).'),
154: ('고객 반품 입고·적치', '검수 테이블을 만들지 않고 입고 줄의 클레임 상품 FK와 적치 줄의 입고 줄 FK로 이음. 거절분은 고객 물품 줄.'),
155: ('`SCM_RECEIPT_INSPECTION` `TARGET_AT`', '정책값 생산 48시간·반송 24시간 [예], 하도급이면 수령 10일을 넘지 못함(앱 검사).'),
156: ('`DEFECT_PHOTO_JSON`', '검수 줄 사진 JSON, 생산 입고 불량이면 1장 이상 앱 검사.'),
157: ('`LABEL_SCANNED_QTY`·`LABEL_FAILED_QTY`', '남은 실패 수량 ≤ 불량 + 보류 CHECK, 확인 일시.'),
158: ('검수 완료 트랜잭션', '정책명세 항. 검수마다 원장·선반·확보 할당, 부족분 정리는 입고 예정 마감 때 한 번(IC-481 A). 컬럼 없음.'),
159: ('`SCM_PICKING` `PICKING_METHOD_CD`, `SORTED_AT`', '카트 칸·총량, 줄은 언제나 주문별, 분류 확인 일시·관리자.'),
160: (f'{_P} `SHIPMENT_REQUEST_ITEM_ID`', '배송 출고 요청 상품 FK, 작업 지시 트랜잭션에서 생성, 줄 합계 ≤ 남은 수량 앱 검사. 배송 상태는 그대로(배송 넘김).'),
161: (f'{_P} 지시·꺼냄 칸', '지시 선반·로트와 실제 선반·로트를 따로 둠. 선택 순서는 정책명세.'),
162: (f'{_P} `SHORTAGE_NOTICE_NO`', '다른 선반 줄 새로 만들기(자기 FK), 결품 통지 번호 UK(하이픈 없는 영문·숫자). 반영 해석: 적치를 기다리는 물건이 있으면 `PUTAWAY_WAITING`으로 두고 결품으로 등록하지 않음.'),
163: ('`SCM_RELOCATION` `PICK_RETURN`', '안 꺼낸 줄은 바로 취소하고 할당 해제, 꺼낸 줄은 되돌리기 작업을 끝낼 때 해제. 줄 상태 `RETURNED`.'),
164: ('`SCM_PACK_VERIFICATION`', '운송장 × 확인 순번 1행, 줄별 내역 JSON, 무게. 반영 해석: 운송장 `WEIGHT_GRAM_VAL`에는 마지막 값만 적음.'),
165: (f'{_P} `PLANNED_BOX_SN`·`RECOMMENDED_BOX_SIZE_CD`', '예정 박스 순번, 추천 박스 규격(공유 그룹 `BOX_SIZE`).'),
166: ('`INV_SUPPLY_LEDGER` `PACKAGING_USAGE_ID`', '집계 테이블을 만들지 않고 재고 운영자재 원장의 `PACKAGING_USAGE_ID`를 없앰, 키 `PACK:{사용 일자}:{운영자재 현재고 ID}`(재고 IC-529로 기록). 선반 이동 기록은 사유 `PACKAGING_USE`와 사용 일자.'),
167: (f'{_P}', '사은품도 줄로 만들고 부족하면 `FREEBIE_SHORT`. 대체 사은품·나중에 따로 보내기는 관리자 화면(배송·프로모션 넘김).'),
168: ('`SCM_ZONE`', '구역 테이블, 종류 값 7개(반영 때 고객 물품을 더함). 로케이션 (창고, 구역 코드) 복합 FK는 2차.'),
169: ('`SCM_RELOCATION` `REPLENISHMENT`', '정책값 30% [예], 한 시간마다 배치(배치 넘김), 끝나지 않은 보충이 있으면 만들지 않음(앱 검사).'),
170: (_M, '움직임 1행, 사유 13개, 근거 작업 FK 6개 중 하나 CHECK(포장재 차감은 0개), 취소하는 기록 자기 FK.'),
171: ('`SCM_PICKING` `TRANSFER`, `SCM_RECEIPT` `TRANSFER`', '피킹 줄 이동 입고 예정 FK(출고 요청 상품과 둘 중 하나 CHECK). 로트는 창고에 묶이지 않음.'),
172: ('`SCM_LOCATION` `CAPACITY_QTY`·`PICK_SEQUENCE_SN`', '1차 테이블의 2차 칸(NULL 허용). 확정 칸 비움, 1차 DDL에 컬럼이 더해짐(구현 넘김).'),
173: ('`CARTON_NO`', '피킹 줄과 입고 줄의 이동 상자 번호.'),
174: ('`SCM_STOCKTAKE`, `SCM_STOCKTAKE_LINE`', '종류 값 3개, 줄 UK (실사, 로케이션, 로트).'),
175: ('순환 실사 배치', '정책값 주기 30·90·180일, 하루 20칸 [예]. 배치 넘김.'),
176: ('`SCM_STOCKTAKE_LINE` `BOOK_QTY`·`COUNT_STARTED_AT`', '세기 시작 때 장부 사본, 그 선반은 새 피킹·보충에서 제외(앱 조회 조건).'),
177: ('`SCM_STOCKTAKE_LINE` 첫 번째·두 번째 수량', '두 번째는 다른 관리자 CHECK, 차이가 있으면 두 번째 없이 확정할 수 없음 CHECK, 재고 예외 FK. 전환 실사는 장부가 없어 NULL(반영 해석).'),
178: (f'{_S} `LAST_COUNTED_AT`', '선반 행 캐시, 품목은 가장 오래된 값.'),
179: ('포장장 로케이션, `INV_RECONCILIATION_RUN.OPEN_WMS_TASK_CNT`', '로케이션 용도 값 `PACKING_WAITING`(반영 해석, 2차), 출발 때 포장장에서 뺌. 진행 중 작업 = 상태가 진행 중인 창고 작업 수(재고 넘김).'),
180: ('`SCM_DISPOSAL_WORK`, `SCM_DISPOSAL_WORK_LINE`', '종류 값은 재고 원장 사유와 같음(`DISPOSAL`, `VENDOR_RETURN`, `BULK_SALE`, `REPAIR_RETURN`).'),
181: ('`SCM_DISPOSAL_WORK` 승인·증빙 칸', '폐기·매각 승인 필수, 자기 승인 금지, 증빙·매각 금액 CHECK.'),
182: ('`SCM_DISPOSAL_WORK` `VENDOR_RETURN_ID`', '생산·소싱 `SCM_VENDOR_RETURN` FK, 미입고분은 입고 줄 FK. 생산·소싱의 재고 원장 키 값 참조는 유지.'),
183: ('`SCM_SET_WORK`, `SCM_STOCK_LOT` `SOURCE_SET_LOT_ID`', '세트 작업 1행, 재고 요청 키 UK, 낱개 로트가 원래 세트 로트를 가리킴(반영 해석: UK (원래 세트 로트, SKU)).'),
184: ('`SCM_SET_WORK_STANDARD`', '기본·스타일 예외 버전, 지금 쓰는 버전 하나(함수 UK).'),
185: ('`SCM_RECEIPT_LINE` `KEEPING_LOCATION_ID`·`RELEASED_AT`', '고객 물품 줄에 보관 로케이션, 반출 일시·운송장.'),
186: (f'{_L} 실측 칸', '무게·가로·세로·높이·실측 일시. 포장 예상 무게에 씀.'),
187: ('`PRD_STYLE` 제조연월 캐시', '배치 계산(배치 넘김), 선반 수량 1 이상·출고 중지와 불량 제외, 미상이 남으면 늦은 값으로 바꾸지 않음(정책명세, 상품 넘김).'),
188: ('`SCM_WAREHOUSE` `LOCATION_STOCK_STARTED_AT`', '1차 테이블의 2차 칸. 부산 먼저, 이천 나중.'),
189: ('관리자 역할', '창고 책임자 역할은 관리자 넘김. 작업 테이블에는 승인·확정 관리자 칸.'),
190: ('통계', '테이블 없음. 일 집계는 통계 2차 목록 넘김, 개인별 평가에는 쓰지 않음.'),
191: ('배치 작업 7개', '배치 넘김: 보충 생성, 순환 실사 생성, 제조연월 계산, 포장재 차감, 지연 감시, 창고 매일 검증, 보관 정리.'),
192: ('알림 3개', '알림 넘김: 매일 지연 요약, 포장재 차감 부족, 로트 출고 중지.'),
193: ('보관 기간', '정책값 작업 36개월·입고 60개월·로트 120개월 [예], 처분은 정산 장부 기간. 고객 물품 설명·사진은 반출 뒤 NULL과 파기 일시.'),
194: ('테이블 19개', '후보 이름, 모두 2차. 로케이션·창고의 새 칸 4개와 용도 값 2개만 1차 테이블에 더해져 구현 계정에 넘김.'),
}
GROUP_OF, FIRST = {}, {}
def build():
    out, SEC = [], {}
    for g, f in enumerate(FILES, 1):
        t = rd(f)
        for m in re.finditer(r'^### WC-(\d+)\. ([^\n]+)\n(.*?)(?=^### |^---|^## |\Z)', t, re.S | re.M):
            n = int(m.group(1)); SEC[n] = (m.group(2).strip(), m.group(3).strip()); GROUP_OF[n] = g; FIRST.setdefault(g, n)
        intro = t[:t.index('### ')].strip().replace('**', '')
        SEC[('i', g)] = intro
    assert sorted(k for k in SEC if isinstance(k, int)) == list(range(129, 195)) == sorted(R)
    for n in range(129, 195):
        ti, body = SEC[n]; g = GROUP_OF[n]
        w, opts, rec, rs = _split(body)
        assert len(opts) == 3 and rec, n
        sel = SEL.get(n, 'A'); assert sel == rec, n
        if n == 129: pre = (CTX + rd('10_본설계_패턴검토.md').strip() + '\n\n[반영 범위 원문 (66개 답 뒤)]\n' + rd('21_본설계_반영범위.md').strip()).replace('**', '') + '\n\n[질문 목록과 그룹 1 머리 원문]\n' + SEC[('i', 1)] + '\n\n[질문 원문]\n'
        elif FIRST[g] == n: pre = '경위·패턴 검토·질문 목록은 WC-129 경위.\n\n[그룹 메시지 머리]\n' + SEC[('i', g)] + '\n\n[질문 원문]\n'
        else: pre = '경위·질문 목록은 WC-129 경위.\n\n[질문 원문]\n'
        out.append(('WC-%d' % n, ti, R[n][0], pre + w, opts, rec, rs, sel, f'"{ANS[g-1]}" (그룹 {g}), 추천안', R[n][1]))
    return out
