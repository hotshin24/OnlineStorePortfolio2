# 클레임(CLM) 컬럼 검토 결정 기록 (CL-n, 2026-12-06). sys/col_review.py 방식.
# 질문 원문은 줄이지 않고 orig/*.md(대화에서 낸 메시지 그대로)에 두고, 이 파일이 그 원문을 질문별로 나눠 결정 튜플을 만든다.
#   orig/0_패턴검토.md: 패턴 검토 원문 (CL-1 경위에 붙임)
#   orig/1_그룹1.md ~ 7_그룹7.md: CL-1~CL-42 결정 단계 질문 원문 (그룹마다 한 메시지, 그룹 1 메시지에 전체 질문 목록)
#   orig/8_반영범위.md: 답을 모두 받은 뒤 알린 반영 해석·범위 (CL-42 반영 칸에 붙임, 답 "반영해")
# 튜플: (번호, 제목, 대상, 경위(마크다운 원문), 선택지[(기호, 방식, 장점, 단점)], 추천, 이유, 선택, 답변, 반영)
# 사용: python3 col_review.py <출력.html>  (render.py가 C를 읽어 범위 CL-1~CL-n을 표시한다)
import sys, os, html, re
HERE = os.path.dirname(os.path.abspath(__file__))
def _rd(n): return open(os.path.join(HERE, 'orig', n), encoding='utf-8').read()
ORIG = {k: _rd(n) for k, n in [(0, '0_패턴검토.md'), (1, '1_그룹1.md'), (2, '2_그룹2.md'), (3, '3_그룹3.md'), (4, '4_그룹4.md'),
                                (5, '5_그룹5.md'), (6, '6_그룹6.md'), (7, '7_그룹7.md'), (8, '8_반영범위.md')]}
ANS = {1: 'a, a, a, a, a, b', 2: 'a, a, a, a, a', 3: 'a, a, a, a, a, a', 4: 'a, a, a, a, a, a, a', 5: 'a, a, a, a, a, a, a', 6: 'a, a, a, a, a,', 7: 'a, a, a, a, a, a'}
GNAME = {1: '클레임 단위와 유형', 2: '진행 상태와 이력', 3: '교환', 4: '금액', 5: '회수·검수·귀책', 6: '법정 기한과 신청 제한', 7: '연결·보관·테이블'}
C_, S_, I_, H_ = '`CLM_CLAIM`', '`CLM_CLAIM_SETTLEMENT`', '`CLM_CLAIM_ITEM`', '`CLM_CLAIM_STATUS_HIST`'
TARGET = {
 'CL-1': f'{C_} 행 단위, `REQUEST_GROUP_NO`', 'CL-2': f'{C_} `CLAIM_TYPE_CD`', 'CL-3': f'{C_} `CLAIM_NO`', 'CL-4': f'{C_} 신청자 그룹',
 'CL-5': f'{I_} 사유 2개, 공통코드 `CLAIM_REASON`', 'CL-6': f'{I_} `REASON_DETAIL_DESC`, `EVIDENCE_PHOTO_JSON`',
 'CL-7': f'{C_} `CLAIM_STATUS_CD`', 'CL-8': f'{I_} 수량·처리 결과', 'CL-9': f'{C_} 철회·거절 그룹', 'CL-10': f'{H_}', 'CL-11': f'{C_} 담당·기한 그룹',
 'CL-12': '교환 범위', 'CL-13': f'{I_} `EXCHANGE_SKU_ID`', 'CL-14': f'{I_} 교환 가격 사본', 'CL-15': f'{C_} `PREPAID_EXCHANGE_YN`',
 'CL-16': f'{C_} 고객 부담 배송비 그룹', 'CL-17': f'{C_} `CONVERTED_FROM_CLAIM_ID`',
 'CL-18': f'{I_} 출처별 환원 금액, {S_} 합계', 'CL-19': f'{S_} 차감 항목·수단별 지시', 'CL-20': f'{S_} `FREEBIE_UNRETURNED_DEDUCTION_AMT`, {I_} 사은품 행',
 'CL-21': f'{S_} 쿠폰·적립·임직원 한도', 'CL-22': '결제 환불 요청 생성', 'CL-23': f'{S_} 환급 기한·지연배상', 'CL-24': f'{S_} 과세, {I_} `TAXATION_TYPE_CD`',
 'CL-25': f'{C_} `AUTO_APPROVAL_YN`, `PICKUP_DUE_AT`', 'CL-26': f'{I_} 고객 직접 반품 입고 연결', 'CL-27': f'{I_} 검수 결과', 'CL-28': f'{C_} 귀책 그룹',
 'CL-29': '재고 반품 검수 원장 처리 키', 'CL-30': f'{C_} 수선 그룹', 'CL-31': f'{C_} 고객 보상 그룹',
 'CL-32': f'{I_} 신청 판정 근거 사본', 'CL-33': f'{I_} `RESTRICTION_JUDGMENT_CD`', 'CL-34': f'{C_} 등급 무료 교환·반품 그룹', 'CL-35': f'{I_} `PURCHASE_LIMIT_RESTORE_QTY`',
 'CL-36': '구매 확정 뒤 반품, 자동 구매 확정', 'CL-37': '잠금 순서', 'CL-38': '결제 `CLAIM_ID` FK', 'CL-39': '값 참조, `CLM_DAILY_CHECK`',
 'CL-40': '보관·삭제·개인정보', 'CL-41': '테이블 4개, 1:1 정산 상세', 'CL-42': '차수',
}
REF = {
 'CL-1': '클레임 1건 = 주문 1건 안의 한 유형, 상품 N행. 신청 묶음 번호 `REQUEST_GROUP_NO`(묶음의 첫 클레임 번호). 정책명세 "클레임 단위" 조. [보완] 2026-12-08 고객센터 CL-51 A로 UK (`CLAIM_ID`, `ORDER_ID`)를 더함(1:1 문의가 클레임과 주문을 함께 가리키는 복합 FK 대상).',
 'CL-2': '유형 6개(`CANCEL`, `RETURN`, `EXCHANGE`, `REPAIR`, `WARRANTY_REFUND`, `COMPENSATION`), 한 테이블, 유형별 필수·금지 컬럼은 테이블 수준 CHECK(수선·보상 그룹). 모두 2차.',
 'CL-3': '`CLAIM_NO` `VARCHAR(16)`, 형식 CK `^C[0-9]{8}-[0-9]{6}$`, UK, 충돌 때 다시 만듦, 재사용 금지(지우기 전 `SYS_RESERVED_KEY`, 유형 값 추가는 시스템 넘김).',
 'CL-4': '신청자 유형 4개, 신청 회원 FK, 대리 접수 관리자 FK, 선물 받는 사람은 교환만 CK, 관리자 대리면 관리자 필수 CK.',
 'CL-5': '공통코드 그룹 `CLAIM_REASON`(값 10개, `ATTR1` 기본 귀책, `ATTR2` 쓸 수 있는 유형, 사이즈 작음·큼 세분 회원 24-11), 클레임 상품에 고객 선택 사유·관리자 확정 사유(같은 그룹 재사용).',
 'CL-6': '사유 상세 `VARCHAR(334)`, 사진은 클레임 상품 JSON(최대 정책값 5장, 항목에 경로·크기·해시·올린 일시·올린 주체), 사진 테이블 없음.',
 'CL-7': '공통 상태 8개, 취소·고객 보상은 회수 중·검수 중 금지 CK, 전이표는 정책명세 부록 [제안], UPDATE 조건에 이전 상태.',
 'CL-8': '상품 행 신청·승인·거절 수량, 처리 결과 4개(대기·승인·일부 승인·거절) CK, 헤더는 모든 상품 행 판정 뒤 승인 합계 0 → 거절, 1 이상 → 완료.',
 'CL-9': '고객 철회는 집화 전(취소는 처리 중 전)까지, 관리자 거절 사유·상세·관리자 필수 CK, 자동 철회는 회수 기한(정책값 `CLAIM_PICKUP_LIMIT_DAYS` [미정]) 일 배치(배치 넘김), 철회 사유·행위자 유형(회원 `ACTOR_TYPE` 재사용). 철회·거절 트랜잭션에서 회수 요청 취소·추가 결제 만료·교환 확보 해제 요청.',
 'CL-10': '`CLM_CLAIM_STATUS_HIST`(후보): 이전·다음 상태, 변경 사유 16개, 상세, 업무 발생 일시, 반영 직후 행 버전 UK, 상품 결과 변경 행은 상품 ID와 승인·거절 수량, 정정 복합 자기 FK. 파티션 없음.',
 'CL-11': '담당 관리자 FK·배정 일시, 승인 기한·회수 기한(클레임), 환급 기한(정산 상세, CL-41 A로 옮김), 영업일 달력으로 계산해 저장, 일 배치 감시(배치·알림 넘김).',
 'CL-12': '같은 스타일 다른 SKU만, 앱 검사 + 매일 검증. 다른 상품은 반품 + 새 주문.',
 'CL-13': '`EXCHANGE_SKU_ID`(상품 SKU FK), 승인 트랜잭션에서 교환 재발송 출고 요청(회수 도착 대기)과 재고 확보(대상 = 출고 요청 상품, 재고 넘김), 철회·거절이면 해제.',
 'CL-14': '판정 근거 사본 `ORIGINAL_UNIT_PRICE_AMT`·`EXCHANGE_SKU_PRICE_AMT`, 같을 때만 교환 CK. 다르면 반품 + 새 주문. 결제 추가 결제 사유는 늘리지 않음.',
 'CL-15': '`PREPAID_EXCHANGE_YN`·승인 관리자, 교환이고 확정 귀책 판매자만 CK, 회수 기한이 지나도 자동 청구 없이 관리자 확인 목록.',
 'CL-16': '고객 부담 배송비·도서산간 추가 배송비·면제 사유(4개), 편도 × 2 + 도서산간, 추가 결제 뒤 승인. 반영 해석: 추가 결제를 기다리는 기한은 정책값 `CLAIM_PAYMENT_WAIT_LIMIT_DAYS`([미정])이고 지나면 철회 사유 `PAYMENT_DEADLINE_EXPIRED`.',
 'CL-17': '전환 원래 클레임 자기 FK `CONVERTED_FROM_CLAIM_ID`, 원래 클레임은 철회(사유 교환 불가), 새 반품은 회수 없이 원래 회수·검수 결과를 씀. 반영 해석: 검수 수량은 원래 교환 클레임 상품에서 복사하고 재고 반품 검수 원장은 다시 쓰지 않음.',
 'CL-18': '클레임 상품에 주문 상품 상세와 같은 축의 환원 금액 12개(결제 분담 환불, 할인 6, 적립금 2, 예치금, 적립 예정 취소, 과세 구분), 승인 수량 비례(내림)·마지막 반품은 잔액. 합계는 정산 상세(앱 검사 + 매일 검증).',
 'CL-19': '재청구 기본 배송비, 반품 배송비 차감, 차감 순서 ① PG ② 예치금 ③ 적립금(차감 컬럼 3개, CK 합계), 부족분 추가 결제 금액(새 사유 "반품 배송비", 결제 넘김).',
 'CL-20': '사은품 반환 클레임 상품 행(대상 구분 `FREEBIE_RETURN`, `FREEBIE_ORDER_ID`), 미반환 차감액 = 미반환 수량 × 주문 사은품 가액 사본(주문 넘김).',
 'CL-21': '쿠폰 복원 여부(걸린 상품 전체 취소·반품일 때만), 확정 적립금 회수액·회수 부족 차감액, 적립 예정 취소, 임직원 한도 되돌림 금액.',
 'CL-22': '출고 전 취소는 승인, 반품·보증 환급은 검수 완료 트랜잭션에서 결제마다 환불 요청 1건, 키 `CLAIM:{클레임 ID}:{결제 ID}`, 모두 완료되면 클레임 완료. 정책명세 "환불 요청" 조.',
 'CL-23': '환급 기산 일시·기한·완료 일시, 지연 일수, 지연배상금(정책값 연 15%, 시행령 21조의3), 지급 일시. 예치금 적립 지급(결제 원장 사유 "지연배상금 지급" 넘김).',
 'CL-24': '정산 상세 과세·면세 환불액·부가세(CK 식), 클레임 상품 과세 구분 사본(상품 그룹 `TAXATION_TYPE` 재사용).',
 'CL-25': '승인 트랜잭션에서 회수 요청, 자동 승인 여부(단순 변심·사이즈·기한 안·제한 아님), 회수 기한 일시. 고객 직접 발송이면 회수 요청 없음.',
 'CL-26': '미확인 입고 번호(값 참조 `VARCHAR(30)`)·연결 수량·연결 관리자·일시, UK (`CLAIM_ITEM_ID`, `UNIDENTIFIED_INBOUND_NO`), 연결 합계 ≤ 입고 수량 앱 검사 + 매일 검증, 회수 방식 코드 2개. [보완] 2026-12-12 CL-99 A로 번호를 `VARCHAR(13)`·형식 CHECK `^UI[0-9]{6}-[0-9]{4}$`(창고 WC-147 A와 같게), CL-100 A로 미확인 입고는 창고 입고 줄의 클레임 칸을 비우고 이 번호로만 연결, CL-101 A로 검수 수량 합계 ≤ 연결된 창고 입고 받은 수량. [보완] 2026-12-15 차수-13 A로 창고 입고(4차)가 없는 2·3차에는 번호를 비우고 관리자가 창고 도착 일자와 검수 수량을 넣으며, 재고는 고객 철회 반품 원장으로 바로 넣음. 미확인 입고 연결은 4차부터.',
 'CL-27': '검수 수량 4개(정상, 판매자 귀책 불량, 고객 귀책 거절, 미도착)·관리자·일시·메모, CK 합계 = 신청·승인 = 정상 + 판매자 불량·거절 = 고객 거절 + 미도착, 검수 사진은 사진 JSON에 함께.',
 'CL-28': '확정 귀책 3개(고객·판매자·택배사)·확정 관리자·일시, 판매자 > 택배사 > 고객 순 판정, 택배사 청구는 배송 사고.',
 'CL-29': '재고 반품 검수 원장 처리 ID = 클레임 상품 ID, 키 `RETURN_INSPECTION:{클레임 상품 ID}:{현재고 ID}`, 클레임 상품 → 현재고 순 잠금, 재검수는 정정 원장. 수선 부자재 원장도 같은 처리 ID(재고 넘김).',
 'CL-30': '수선 그룹 7개(비용 구분, 수선비, 수선처, 외부 업체 FK `SYS_EXTERNAL_VENDOR`, 시작·완료 일시, 내용), 유상은 추가 결제(새 사유 "수선비", 결제 넘김), 완료 때 수선 재발송 출고 요청·완료 알림(알림 넘김), 수선 불가는 새 보증 환급 클레임(철회 사유 `REPAIR_UNAVAILABLE`).',
 'CL-31': '보상 원인 4개, 원인 사고 ID 2개(값 참조), 보상 수단 5개, 보상 금액 CK. 보상품은 클레임 상품 행 → 비주문 출고(배송 DC-42 A).',
 'CL-32': '클레임 상품에 기산 일시·신청 기한·적용 근거 4개·기한 판정 2개·예외 사유(예외면 필수 CK).',
 'CL-33': '제한 판정 4개, 제한 사유가 있으면 자동 승인하지 않음, 제한 적용 거절이면 주문 고지 문구 사본 필요(앱 검사).',
 'CL-34': '사용 여부·판정 당시 월 한도·이번 달 사용 순번, 신청 당시 등급 기준, 고객 귀책 단순 변심·사이즈만, 철회·거절이면 되돌림, 회원 행 잠금 뒤 셈.',
 'CL-35': '`PURCHASE_LIMIT_RESTORE_QTY` ≤ 승인 수량 CK, 검수 완료 때 채움, 주문 한도 계산 조회는 주문 넘김.',
 'CL-36': '진행 중 클레임 상품은 자동 구매 확정 건너뜀(클레임 상품 주문 상품 인덱스, 주문 넘김), 확정 뒤 반품은 표시·광고와 다름 3개월·30일만(적용 근거 `MISREPRESENTATION_3M`).',
 'CL-37': '잠금 순서 ① 회원 ② 주문 ③ 주문 상품 상세(ID 순) ④ 클레임 ⑤ 클레임 상품(ID 순) ⑥ 결제 순서. 담당 배정만 클레임 행 단독. 정책명세 "잠금 순서" 조.',
 'CL-38': '결제 환불 요청·추가 결제 원인 `CLAIM_ID` → `CLM_CLAIM` FK(2차, 1차-6 A), 원장은 값 참조 그대로. 결제 정의서의 [확인 필요]는 결제 넘김.',
 'CL-39': '값 참조 유지, 새 배치 작업 `CLM_DAILY_CHECK`(앱 배치, 2차, 배치 넘김) 대조 항목 4종.',
 'CL-40': '주문 10년 삭제 배치가 상태 이력 → 클레임 상품 → 정산 상세 → 클레임 순으로 지움. 환불 계좌(정산 상세, CL-41 A로 옮김)·개인정보 보유 공통 컬럼 4개, 계좌번호 암호문은 환불 완료 때 NULL, 마스킹·예금주 5년, 사유 상세·사진 3년. '
          '반영 해석: 정산 상세가 없는 유형도 사진이 있어 클레임 상품에 파기 일시 `REASON_DETAIL_PURGED_AT`.',
 'CL-41': '테이블 4개(후보): `CLM_CLAIM`, `CLM_CLAIM_SETTLEMENT`(1:1 공유 PK, 환불이 있는 유형만, 규칙 5 예외 목록·지시 규칙·DB 용어집 공유 PK에 더함), `CLM_CLAIM_ITEM`, `CLM_CLAIM_STATUS_HIST`.',
 'CL-42': '모두 2차, 1차 DDL(63개)·구현 영향 없음, 결제 FK도 2차. 테스트 데이터·DDL 대응 파일은 만들지 않음.',
}
def _sections(md):
    out = []
    for m in re.finditer(r'^### (CL-\d+)\.? ([^\n]+)\n(.*?)(?=^### |^---|^# |\Z)', md, re.S | re.M):
        out.append((m.group(1), m.group(2).strip(), m.group(3).strip()))
    return out
def _opts(body):
    rows = [l for l in body.split('\n') if l.startswith('| ')]
    assert rows and rows[0].startswith('| 선택지'), body[:80]
    o = []
    for l in [r for r in rows[1:] if not re.match(r'^\|\s*-', r)]:
        c = [x.strip() for x in l.strip().strip('|').split(' | ')]
        assert len(c) == 4, l
        o.append((c[0].strip('*'), c[1], c[2], c[3]))
    return o
def _rec(body):
    m = re.search(r'^\*\*추천:? ([A-C])[.:]\*\*(.*)\Z', body, re.M | re.S)
    return m.group(1), m.group(2).strip()
def _why(body):
    return re.split(r'\n\| 선택지', body)[0].strip()

C = []
_first = {}
GROUP_OF = {}  # 결정 번호 → 그룹 (util/split_decisions.py가 그룹 첫 결정을 찾을 때)
for g in range(1, 8):
    md_ = ORIG[g]; secs = _sections(md_); ans = [x.strip().upper() for x in ANS[g].split(',') if x.strip()]
    assert len(secs) == len(ans), (g, len(secs), ans)
    head = md_.split('### CL-')[0].strip()
    for k, ((no, ti, body), a) in enumerate(zip(secs, ans)):
        rec, rs = _rec(body)
        why = _why(body)
        if k == 0:
            pre = f'[그룹 {g} 질문 메시지 앞부분 원문]\n{head}\n\n[질문 원문]\n'
            if g == 1:
                pre = ('경위: 시스템 SY-49 커밋 뒤 사용자 "다음 진행 제안" → 제안 A(클레임 CLM 설계 시작, 다른 도메인이 가장 많이 기다리는 곳) "a 진행" → 다른 도메인 정책명세 넘김 사항과 결정을 모은 뒤 패턴 검토(아래 원문) → "다음 진행" → 결정 단계 질문 42개 7개 그룹 (2026-12-06, ddh096200 계정).\n\n'
                       '[패턴 검토 원문 (2026-12-06)]\n' + ORIG[0].strip() + '\n\n' + pre)
            why = pre + why
            _first[g] = no
        else:
            why = f'그룹 {g}의 앞부분 원문은 {_first[g]} 경위.\n\n[질문 원문]\n' + why
        GROUP_OF[no] = g
        ref = REF[no]
        if no == 'CL-42':
            ref += '\n\n[답을 모두 받은 뒤 알린 반영 해석·범위 원문 (답 "반영해")]\n' + ORIG[8].strip()
        C.append((no, ti, TARGET[no], why, _opts(body), rec, rs, a, f'그룹 {g} ({GNAME[g]}) 답 "{ANS[g]}" ({no} {a})' + (', 추천안' if a == rec else ''), ref))
assert [c[0] for c in C] == [f'CL-{i}' for i in range(1, len(C) + 1)], [c[0] for c in C]
CHANGED = {'CL-42': '2026-12-20 클레임 CL-107 A·차수-20으로 바뀌었다. 4개 테이블을 1차로 당겨 고객 화면 반품 신청(유형 반품, 고객 직접 반송, 자동 승인)을 1차에 만든다. 교환·수선·보상·택배 회수와 정산 상세 행은 2차 그대로다. 아래 본문의 "모두 2차"는 당시 기록이다.'}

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
    done = sum(1 for c in C if c[7])
    nb = sum(1 for c in C if c[7] != c[5])
    b = ['<h1>클레임 (CLM) 컬럼 검토 결정 (CL-1~CL-%d)</h1>' % len(C),
         f'<div class="meta">자체 브랜드 패션 온라인몰 DB 설계 · MySQL 8.4 LTS (MY-1~MY-14) · 2026-12-06 · {done}개 결정, {len(C)-done}개 답변 전 · 추천과 다른 선택 {nb}개 (모두 추천안, CL-6만 B)</div>',
         '<div class="box">클레임 도메인 테이블 4개(모두 2차)의 결정이다. 패턴 검토(축 8개, 세부 40개) 뒤 결정 단계에서 7개 그룹으로 물은 질문이다 (2026-12-06). '
         '패턴 검토 원문과 전체 질문 목록은 CL-1 경위에 있고, 질문 원문은 대화에서 낸 메시지를 줄이지 않고 옮겼다. 답을 모두 받은 뒤 알린 반영 해석 3가지와 범위는 CL-42 반영 칸에 있다. 굵은 기호가 추천안이고, 추천은 참고용이다. 고른 안은 파란 행이다.</div>',
         '<h2>목록</h2><table><tr><th>번호</th><th>제목</th><th>대상</th><th>추천</th><th>선택</th></tr>']
    for c in C:
        b.append(f'<tr><td class="n">{c[0]}</td><td>{il(c[1])}</td><td>{il(c[2])}</td><td class="n">{c[5]}</td><td class="n">{c[7] or "답변 전"}</td></tr>')
    b.append('</table>')
    for c in C:
        b.append(one(c))
    html_ = f'<!doctype html><html lang="ko"><head><meta charset="utf-8"><title>클레임 컬럼 검토 결정</title><style>{CSS} body{{font-size:9.4pt}} h2.t{{page-break-before:auto;margin-top:22px}}</style></head><body>{"".join(b)}</body></html>'
    open(sys.argv[1], 'w', encoding='utf-8').write(html_)
    print(len(C))
