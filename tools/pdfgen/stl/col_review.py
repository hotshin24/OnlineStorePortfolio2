# 정산(공급·정산 묶음, 접두어 SCM_SETTLEMENT_) 컬럼 검토 결정 기록 (WC-14~WC-72, 2026-12-11~12). cs/col_review.py 방식.
# 질문 원문은 줄이지 않고 orig/*.md(대화에서 낸 메시지 그대로)에 두고, 이 파일이 그 원문을 질문별로 나눠 결정 튜플을 만든다.
#   orig/0_패턴검토.md: 패턴 검토 원문 (WC-14 경위) / 1_그룹1.md ~ 7_그룹7.md: 결정 단계 질문 원문 (5_그룹5_처음.md는 고치기 전 판이라 쓰지 않음)
#   orig/8_반영범위.md: 답을 모두 받은 뒤 알린 반영 범위와 해석 5개 (WC-53 경위) / orig/9_법률질문.md: 법령 대조 질문 WC-53~WC-58
# 같은 묶음의 창고 결정(WC-1~WC-13, WC-101~)은 wms/col_review.py에 있다.
# 튜플: (번호, 제목, 대상, 경위(마크다운 원문), 선택지[(기호, 방식, 장점, 단점)], 추천, 이유, 선택, 답변, 반영)
# 사용: python3 col_review.py <출력.html>  (render.py가 C를 읽어 범위 WC-14~WC-n을 표시한다)
import sys, os, html, re
HERE = os.path.dirname(os.path.abspath(__file__))
def _rd(n): return open(os.path.join(HERE, 'orig', n), encoding='utf-8').read()
ORIG = {k: _rd(n) for k, n in [(0, '0_패턴검토.md'), (1, '1_그룹1.md'), (2, '2_그룹2.md'), (3, '3_그룹3.md'), (4, '4_그룹4.md'), (5, '5_그룹5.md'), (6, '6_그룹6.md'), (7, '7_그룹7.md'), (8, '8_반영범위.md'), (9, '9_법률질문.md')]}
ANS = {1: 'b, a, a, a', 2: 'b, c, a, a, a, a', 3: 'a, c, a, a, a, a', 4: 'a, a, a, a, a, a', 5: 'a, a, b, a, a, a', 6: 'a, a, a, a', 7: 'a, a, a, a, a, a, a', 9: 'a, a, a, a, a, a'}
GNAME = {1: '범위와 경계', 2: '매출 인식', 3: '대사', 4: '비용', 5: '지급·계좌', 6: '세무', 7: '원가·마감·보관', 9: '제휴처 개인정보·원천징수·보고 의무'}
GLABEL = {9: '법령 대조'}
DAY = {1: '2026-12-11', 2: '2026-12-11', 3: '2026-12-11', 4: '2026-12-11', 5: '2026-12-12', 6: '2026-12-12', 7: '2026-12-12', 9: '2026-12-12'}
def q(n): return f'`SCM_SETTLEMENT_{n}`'
TARGET = {
 'WC-14': '정산 테이블 19개', 'WC-15': '테이블 19개 차수', 'WC-16': '테이블 이름', 'WC-17': '결제 대사·재고 월 마감·클레임 정산 상세',
 'WC-18': q('REVENUE_LEDGER') + ' `REVENUE_EVENT_CD`·`OCCURRED_AT`', 'WC-19': q('REVENUE_LEDGER') + ', ' + q('MONTHLY_REVENUE'), 'WC-20': q('REVENUE_LEDGER') + ' 금액 그룹', 'WC-21': q('REVENUE_LEDGER') + ' 차감 행, `ORIGINAL_RECOGNITION_YM`',
 'WC-22': q('JOURNAL_SUMMARY') + ', 공통코드 `SETTLEMENT_ACCOUNT`', 'WC-23': q('RECONCILIATION_DIFFERENCE') + ' 통계 항목',
 'WC-24': q('EXTERNAL_FILE') + ', ' + q('EXTERNAL_FILE_LINE') + ', ' + q('PG_TRANSACTION'), 'WC-25': q('PG_TRANSACTION') + ', ' + q('PG_PAYOUT'), 'WC-26': q('RECONCILIATION_DIFFERENCE'), 'WC-27': q('RECONCILIATION_RUN'),
 'WC-28': q('ADJUSTMENT_LEDGER') + ' 손실 유형', 'WC-29': q('PG_TRANSACTION') + ' 결제대금예치 그룹',
 'WC-30': q('EXTERNAL_FILE_LINE') + ' 택배 청구 줄', 'WC-31': q('SHIPPING_COST_ALLOCATION'), 'WC-32': q('SHIPPING_COST_ALLOCATION') + ' `FREIGHT_TARGET_CD`·`ACCOUNT_CD`·`RESHIP_CAUSE_CD`', 'WC-33': q('EXTERNAL_FILE_LINE') + ' 배상 상계 줄',
 'WC-34': q('EXTERNAL_FILE_LINE') + ' 알림 채널 합계 줄', 'WC-35': q('PG_FEE_CONTRACT') + ', ' + q('PG_TRANSACTION') + ' 수수료 확인 그룹',
 'WC-36': q('BANK_TRANSACTION') + ', 공통코드 `COMPANY_BANK_ACCOUNT`', 'WC-52': '예치금 출금·송금 환불 이체 실행', 'WC-37': q('BANK_TRANSACTION') + ' 대사 그룹', 'WC-38': q('AFFILIATE') + ', ' + q('AFFILIATE_PAYOUT'),
 'WC-39': '생산 협력사 대금 (테이블 없음)', 'WC-40': q('MONTHLY_BALANCE'),
 'WC-43': q('MONTHLY_VAT') + ' `VAT_YM`', 'WC-41': q('MONTHLY_VAT'), 'WC-42': q('MONTHLY_VAT') + ' `OTHER_POINT_AMT`·`OTHER_POINT_TAXABLE_YN`', 'WC-44': q('MONTHLY_VAT') + ' `VAT_LINE_KIND_CD` 임직원 할인 차액',
 'WC-45': q('SKU_MONTHLY_COST'), 'WC-46': q('REVENUE_LEDGER') + ' 원가·운임 그룹, 미인식 운임', 'WC-48': q('MONTHLY_CLOSING') + ', ' + q('ADJUSTMENT_LEDGER'), 'WC-47': q('MONTHLY_CLOSING') + ' 결산 확정', 'WC-49': '테이블 19개 보유 기간',
 'WC-50': '다른 도메인 참조 컬럼', 'WC-51': '관리자 역할·권한, 배치 작업',
 'WC-53': q('AFFILIATE') + ' `RESIDENT_REGISTRATION_NUMBER_ENC`', 'WC-54': q('AFFILIATE_PAYOUT') + ' 세금·신고 그룹', 'WC-55': q('AFFILIATE_PAYOUT') + ' 이월 칸', 'WC-56': q('AFFILIATE') + ' 개인정보 보유 공통 컬럼·`PII_ARCHIVED_AT`',
 'WC-57': q('BANK_TRANSACTION') + ' 적요·상대 계좌', 'WC-58': q('MONTHLY_BALANCE') + ' 예치금 행',
}
REF = {
 'WC-14': '테이블 19개(매출·원가 5, 대사 8, 지급 2, 마감·보고 4). 분개·원장·세금 신고는 외부 회계 시스템에 둔다. 정책명세 총칙.',
 'WC-15': '19개 모두 차수 2차. 1차 DDL에는 없다.',
 'WC-16': '`SCM_SETTLEMENT_` + 본체. 64자를 넘는 인덱스 이름은 약어 4개(`OAL_ID`, `RDF_ID`, `HAU_ID`, `DRS_CD`)를 약어 사전(`util/mysql.py`, `00_conventions.md`)에 더해 줄임.',
 'WC-17': '결제 대사·재고 월 마감·클레임 정산 상세에 컬럼을 더하지 않는다. PK 이름이 겹치지 않게 `SETTLEMENT_RUN_ID`·`SETTLEMENT_CLOSING_ID`로 지음(반영 해석).',
 'WC-18': '매출 사건 `RECOGNITION`은 주문 상품 상태 이력의 배송 완료 행마다 1행(키 `RECOGNIZE:{이력 ID}`), 되돌림은 `RECOGNITION_REVERSAL`. 질문에 없던 배송비(`DELIVERY_FEE`, 그 주문의 첫 배송 완료 때)와 클레임 비용(`CLAIM_FEE`)은 반영 해석이고 `CONFIRM`에 남김. [보완] WC-62 A로 확정.',
 'WC-19': '매출 인식 원장과 월 매출 집계(월 × 채널 × 브랜드 × 과세 구분 함수 UK). 원장 중복 방지 키 UK.',
 'WC-20': '`NET_REVENUE_AMT = GROSS_SALES_AMT - DISCOUNT_AMT - POINT_USED_AMT` CHECK. 예치금은 칸을 두지 않는다. 순매출을 부가세 포함·부가세·제외 3칸으로 나눔(반영 해석).',
 'WC-21': '반품·되돌림은 생긴 달의 − 행, 처음 인식 행을 자기 FK로 가리키고 원래 인식 연월을 적는다(CHECK).',
 'WC-22': '회계 전기 자료(월 마감 × 계정 × 차변·대변 × 채널·브랜드·과세 구분). 계정 18개는 [제안]이고 회계 시스템 계정 번호는 `ATTR1` [확인 필요: 회계].',
 'WC-23': '차이 유형 `STAT_*` 값과 처리 상태 "설명됨", 대사 종류 `STATISTICS`. 통계 정책명세 넘김(정산) 줄 [반영].',
 'WC-24': '외부 자료 파일(종류, 업체, 기간, 차수)·외부 자료 행, PG는 전용 테이블 2개. 파일명·해시는 파일 테이블에만 둔다(반영 해석 2).',
 'WC-25': '건별 함수 UK (업체, 거래번호, 구분, 취소 거래번호), 지급 합계 UK (업체, 상점, 지급일). 계좌 거래와의 연결은 계좌 거래 행의 값 참조만 둔다(반영 해석).',
 'WC-26': '차이 건 1행: 유형, 처리 상태, 양쪽 금액·값, 대상 값 참조, 처리 방법·담당·일시. 해결됨이면 방법·담당·일시 필수 CHECK.',
 'WC-27': '함수 UK (종류, `COALESCE(업체, 0)`, 기간 시작, 차수)로 업체 없는 대사도 막는다(반영 해석 3). 관리자 실행과 배치 실행 중 하나만 CHECK.',
 'WC-28': '손실·조정 원장에 차지백·과다 환불·회수. 승인된 뒤에만 행을 만든다(승인 관리자 NOT NULL, 반영 해석). 회수는 처음 손실을 가리키는 음수 행.',
 'WC-29': '`ESCROW_YN`·`ESCROW_PAYOUT_STATUS_CD` CHECK, 정책값 `ESCROW_PAYOUT_DUE_DAYS` [미정], 차이 유형에 지급 지연.',
 'WC-30': '외부 자료 행의 대사 키에 송장번호, 청구 기본·할증 운임과 박스 규격 칸, 인덱스 (줄 구분, 대사 키).',
 'WC-31': '출고 운임 배분 UK (운송장, 출고 요청 상품). 합계 = 운송장 운임은 매일 검증. 판매가가 모두 0인 운송장은 담은 수량 비율(반영 해석).',
 'WC-32': '귀속 구분 3개(주문 상품, 재발송, 비주문), 비주문이면 계정 코드 필수 CHECK, 재발송이면 원인 필수 CHECK. 비주문 유형 `ATTR` 계정은 배송 넘김. 마감한 달의 재발송 운임은 나간 달에 `RESHIP_COST` 행(반영 해석 4). 회수 운임은 상품 줄에 나누지 않고 월 운반비(반영 해석). [변경] WC-63 B로 회수 운임도 상품 줄에 나눔. 비주문 계정은 배송 DC-206 A.',
 'WC-33': '줄 구분 `COMPENSATION_OFFSET`(금액 음수 CHECK), 배상은 전기 계정 배상 수익.',
 'WC-34': '채널마다 1줄, 정책값 `NOTIFICATION_COUNT_DIFF_RT` [미정].',
 'WC-35': 'PG 수수료 계약(논리 삭제, 적용 시작 함수 UK), 건별 내역에 적용 계약·수수료율 사본·기대 수수료(반영 해석 5). 적용 기간 겹침은 앱 검사.',
 'WC-36': '회사 계좌 거래 내역 UK (회사 계좌, 은행 거래번호), 회사 계좌 2개는 [제안].',
 'WC-52': '정산에 이체 실행 칸을 두지 않는다. 결제 12-4 A·5-4 A 넘김을 바꾸는 일은 결제 넘김(결제를 다시 열 때 그 도메인 번호로 물음, [보완] 결제 PYC-212 A·PYC-213 A). 제휴 지급 이체만 정산 배치가 보낸다.',
 'WC-37': '맞춘 대상 구분, 이체 참조 번호 인덱스, 차이 유형에 주인 없는 출금. 결제 7-4 A에서 출금 유형을 빼고 취소 행에 이체 참조 번호를 더하는 일은 결제 넘김([보완] PYC-212 A·PYC-214 B).',
 'WC-38': '제휴처 마스터(현재 수수료율 + 다음 수수료율 1개, 반영 해석)와 지급 대장 UK (제휴처, 연월). 주문 `AFFILIATE_ID` FK는 주문 넘김([보완] OC-360 A).',
 'WC-39': '정산에 협력사 대금 테이블을 두지 않는다. 계좌 대사의 맞춘 대상 구분에 협력사 대금 값만 둔다. 생산·소싱 넘김.',
 'WC-40': '월 잔액 PK (연월, 종류), 월말 = 월초 + 증가 − 감소 − 소멸 CHECK.',
 'WC-43': '귀속 연월은 증빙 발급일 기준(증빙이 없으면 배송 완료일). [확인 필요: 세무].',
 'WC-41': '월 부가세 신고 집계 PK (귀속 월, 과세 구분, 증빙 구분, 줄 구분).',
 'WC-42': '기타 적립금 사용액을 줄마다 따로 적고, 적용한 정책값을 행에 남긴다. 정책값 `OTHER_POINT_TAXABLE_YN` = Y [확인 필요: 세무].',
 'WC-44': '줄 구분 임직원 할인 차액, 합계 포함 여부는 정책값 `EMPLOYEE_DISCOUNT_VAT_YN` = N. 실제 운영 전에 세무 확인을 마친다.',
 'WC-45': 'SKU 월 원가 PK (연월, SKU), 수량·금액 식 CHECK 2개, 월말 배송 중 수량 칸(반영 해석). 입고 단가는 생산·소싱 넘김. [변경] WC-60 A로 사은품·운영자재도 담고 대리 PK로 바꿈.',
 'WC-46': '원장에 단위 원가·매출원가·배분 운임·확정 일시. 배송 완료 전 운임은 배분 행의 비용 연월이 NULL이고 월 잔액 "미인식 운임"으로 보인다. 줄과 달이 같은지는 매일 검증.',
 'WC-48': '월 마감 UK (연월), 상태 4개, 회계 전달 일시. 조정은 손실·조정 원장에 원래 연월과 함께(반영 해석 1), 매출 정정은 매출 인식 원장 `CORRECTION`.',
 'WC-47': '결산 확정 일시·관리자, 해제 칸 없음. 재고가 정산이 확정한 달만 확정하게 하는 검사는 재고 넘김([보완] IC-528 A).',
 'WC-49': '장부 10개 정책값 `LEDGER_RETENTION_PERIOD` 120개월, 대사 자료 7개 `RECONCILIATION_RETENTION_PERIOD` 60개월 [예]. PG 수수료 계약은 논리 삭제 뒤 1년, 제휴처는 WC-56 A. 매출 인식 원장에 주문번호 사본.',
 'WC-50': '주문 상품·결제·취소·운송장·SKU 등은 FK 없이 인덱스만, 업체·관리자·브랜드·제휴처와 정산끼리는 FK.',
 'WC-51': '요청자 ≠ 승인자 CHECK(손실·조정 원장, 지급 대장). 역할 2개·권한·배치 6개는 운영 기반 넘김([보완] AD-32 A, BT-49 A·BT-50 A로 9개).',
 'WC-53': '암호문 `VARBINARY(42)`, 개인이 아니면 NULL CHECK. 저장 근거 조문은 구현 전에 [확인 필요: 법무]. [보완] 푸는 권한은 AD-33 A.',
 'WC-54': '소득세·지방소득세, 적용 세율, 세금 납부 일시, 간이지급명세서 제출 일시. 정책값 세율 3%·지방소득세 10%. 개인사업자·법인은 원천징수 칸이 0이고 세금계산서 번호를 적는다(CHECK).',
 'WC-55': '앞 달에서 넘어온 금액·다음 달로 넘길 금액, 상태 이월. 계약이 끝날 때 남은 마이너스는 손실·조정 원장.',
 'WC-56': '제휴처에 보유 공통 컬럼 4개와 분리 보관 일시, 옮긴 뒤 비움 CHECK. 보유 사유 값 2개(`AFFILIATE_CONTRACT`, `AFFILIATE_TAX_RECORD`)와 `SYS_PII_ARCHIVE` 사유는 운영 기반·회원 넘김([보완] SY-63 A, BT-50 A, C-289 A).',
 'WC-57': '상대 계좌는 마스킹 값만, 적요는 평문. 신고 기한 + 5년 뒤 행째로 지운다.',
 'WC-58': '닫음(닫기 확인 A). 월 잔액 행은 회계용이다. 예치금을 다른 회사 상품에도 쓰게 되면 다시 검토한다고 정책명세에 적음.',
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
    w = re.split(r'\n\| (?:기호|안) \|', body)[0].strip()
    # 선택지 표와 추천 사이에 쓴 문장(WC-51 배치 작업 6개)도 옮긴다 (2026-12-14 질문 원문 점검)
    after = re.split(r'^\*\*추천', re.split(r'\n\| (?:기호|안) \|', body, maxsplit=1)[1], flags=re.M)[0] if re.search(r'\n\| (?:기호|안) \|', body) else ''
    after = '\n'.join(l for l in after.split('\n')[1:] if not l.startswith('|')).strip()  # 첫 줄은 표 머리 나머지
    return w + ('\n\n[선택지 표 아래 문장]\n' + after if after else '')

C = []
_first = {}
GROUP_OF = {}
for g in [1, 2, 3, 4, 5, 6, 7, 9]:
    md_ = ORIG[g].split('\n## 기록')[0]; secs = _sections(md_); ans = [x.strip().upper() for x in ANS[g].split(',')]
    assert len(secs) == len(ans), (g, len(secs), ans)
    head = re.split(r'^#{2,3} WC-\d+', md_, maxsplit=1, flags=re.M)[0].strip()
    lab = GLABEL.get(g, f'그룹 {g}')
    for k, ((no, ti, body), a) in enumerate(zip(secs, ans)):
        ti = re.sub(r' \((새 질문|고친 질문)\)$', '', ti)
        rec, rs = _rec(body); why = _why(body)
        if k == 0:
            pre = f'[{lab} 질문 메시지 앞부분 원문]\n{head}\n\n[질문 원문]\n'
            if g == 1:
                pre = ('경위: ddh096200 계정이 2026-12-10 패턴 검토(아래 원문)를 냈고, reviewelio24 계정이 사용자 "ddh096200에서 진행하던 작업 검토하고 이어서 진행해."로 이어받아 질문 목록 38개 7개 그룹을 냈다. '
                       '그룹 5에서 WC-52를 더해 39개, 법령 대조 질문 6개(WC-53~WC-58)를 더해 45개다. 번호는 공급·정산 묶음 창고 번호 뒤(WC-14부터, 도메인 통합 DG-8 A).\n\n'
                       '[패턴 검토 원문]\n' + ORIG[0].strip() + '\n\n' + pre)
            if g == 5:
                pre = ('경위: 그룹 5는 한 번 냈다가 WC-37이 결제 결정(12-4 A, 5-4 A, 7-4 A)과 맞지 않아 고치고, 은행 이체를 실행하는 곳(WC-52)을 새 질문으로 더해 다시 냈다. 낸 순서는 WC-36, WC-52, WC-37~WC-40이다.\n\n' + pre)
            if g == 9:
                pre = ('경위: 그룹 7 답 뒤 반영 범위(아래 원문)를 알리고 답 "a"(해석 5개대로, 법령 대조 먼저)를 받아 법령 원문과 대조한 뒤 냈다.\n\n[반영 범위 원문]\n' + ORIG[8].split('\n## 기록')[0].strip() + '\n\n' + pre)
            why = pre + why; _first[g] = no
        else:
            why = f'{lab}의 앞부분 원문은 {_first[g]} 경위.\n\n[질문 원문]\n' + why
        GROUP_OF[no] = g
        C.append((no, ti, TARGET[no], why, _opts(body), rec, rs, a, f'{lab} ({GNAME[g]}) 답 "{ANS[g]}" ({no} {a})' + (', 추천안' if a == rec else ''), REF[no]))
# 그룹 10: 2026-12-12 정산 넘김 받기의 정산 몫 WC-59~WC-63. 원문은 handoff/orig_2026-12-12b.md이고 handoff/q1212b.py가 나눈다 (다른 도메인 몫과 한 메시지라 여기서는 entry로 받는다)
import importlib.util as _iu
_sp = _iu.spec_from_file_location('q1212b', os.path.join(HERE, '..', 'handoff', 'q1212b.py')); _q = _iu.module_from_spec(_sp); _sp.loader.exec_module(_q)
GNAME[10] = '정산 넘김 받기'; DAY[10] = '2026-12-12'
_G10 = [
 ('WC-59', '공통코드 `SETTLEMENT_ACCOUNT`', '전기 계정에 판매촉진비 `SALES_PROMOTION_EXPENSE`·수선비 `REPAIR_EXPENSE`를 더함(18 → 20개, 값 번호는 정산 블록 끝). 포장재는 운반비, 폐기와 실사 부족은 잡손실. 정책명세 비용 장 새 조 "사은품과 운영자재". 계정 번호는 [확인 필요: 회계]. 재고 사은품 원장 사유 `ORDER_SHIPMENT`의 계정 구분 [확인 필요]는 재고 IC-528 반영 때 판매촉진비로 고친다.'),
 ('WC-60', q('SKU_MONTHLY_COST'), '품목 칸 3개(`SKU_ID`, `FREEBIE_ITEM_ID`, `SUPPLY_ITEM_ID`) 중 정확히 하나 CHECK, 복합 PK를 대리 PK `SKU_MONTHLY_COST_ID`와 함수 UK로 바꿈. 사은품·운영자재 행은 매출원가와 배송 중 수량이 0(CHECK)이고 쓴 수량은 기타 순 출고에 든다. 품목은 SKU처럼 값 참조(WC-50 A). 테이블 물리명은 그대로 두고 한글 이름을 "품목 월 원가"로 고침(반영 해석, `CONFIRM` 테이블 이름에 적음).'),
 ('WC-61', q('MONTHLY_VAT') + ' `VAT_LINE_KIND_CD`', '줄 구분 값 무상 제공 `FREE_SUPPLY`, 정책값 `FREE_SUPPLY_VAT_YN` = N. 주문 사은품은 어느 줄에도 넣지 않음. 무상 제공 줄의 귀속 월은 출발한 달이고 금액은 시가(반영 해석). 정책명세 과세 금액 조 새 항. [확인 필요: 세무].'),
 ('WC-62', q('REVENUE_LEDGER') + ' `REVENUE_EVENT_CD`', '값 설명에서 "반영 때 더함"과 [확인 필요]를 지우고 배송비는 첫 배송 완료, 클레임 비용은 클레임 완료 때로 확정. 정책명세 인식 시점 조의 "받은 때"를 "클레임이 완료된 때"로 고침. `CONFIRM` "배송비 매출" 닫음.'),
 ('WC-63', q('SHIPPING_COST_ALLOCATION'), '회수 운송장·회수 요청 상품 칸 2개(값 참조)와 UK, 출고와 회수 중 하나 CHECK, 귀속 구분 값 `PICKUP`. 반품은 반품 차감 행의 운임 칸에, 교환·수선·반품 거절은 새 매출 사건 `PICKUP_COST` 행(수량·매출 0, 처음 인식 행 필수)에 붙임(수선·반품 거절은 교환과 같게 본 반영 해석). 정책명세 택배 운임 조 항을 고침. `CONFIRM` "회수 운임" 닫음. WC-32의 반영 해석(회수 운임은 월 운반비)을 바꿈.'),
]
for _no, _tg, _rf in _G10:
    C.append(_q.entry(_no, _tg, _rf)); GROUP_OF[_no] = 10; TARGET[_no] = _tg; REF[_no] = _rf
_first[10] = 'WC-59'  # 정산 넘김 받기의 경위·질문 목록은 WC-59 경위 (handoff/q1212b.py)
# 그룹 11: 2026-12-12 배송 사고 넘김 받기의 정산 몫 WC-64~WC-66. 원문은 handoff/orig_2026-12-12c.md (handoff/q1212c.py)
_sp = _iu.spec_from_file_location('q1212c', os.path.join(HERE, '..', 'handoff', 'q1212c.py')); _q = _iu.module_from_spec(_sp); _sp.loader.exec_module(_q)
GNAME[11] = '배송 사고 넘김 받기'; DAY[11] = '2026-12-12'
_G11 = [
 ('WC-64', '배송 사고 2개 `COMPENSATION_RECEIVED_AMT`·`COMPENSATION_RECEIVED_AT`', '정책명세 택배사 배상 조 새 항 2개와 다른 도메인 경계 조 새 항(WC-17 A의 예외는 사고 행 두 칸뿐), 차이 건 유형 `COMPENSATION_MISMATCH` 설명, 외부 자료 줄 맞춘 테이블 예시에 회수 사고. 종결된 사고에 새로 맞춰진 줄도 차이 건으로 둔다(반영 해석: 질문은 "고치지 않는다"까지). 배송 정의서·정책명세의 "더한다"를 "합계를 다시 계산해 덮어쓴다"로 고치고 배송 DC-217에 변경 안내. 배송 정책명세 넘김(정산) 줄 [반영]. [보완] 2026-12-15 차수-16 A: 정산이 4차라 2·3차에는 사고 담당 관리자가 두 칸을 직접 넣고, 4차를 열 때 이미 종결된 사고는 그대로 두고 열린 사고만 다시 계산함.'),
 ('WC-65', q('ADJUSTMENT_LEDGER') + ' `LEDGER_KEY_VAL`', '키 `COMPENSATION:{WAYBILL 또는 PICKUP}:{사고 ID}:{순번}`, 금액 = 사고 행 누계 − 원장에 이미 넣은 합계. 원천 테이블 예시에 `DLV_PICKUP_WAYBILL_ACCIDENT`, 조정 유형 값 설명, 정책명세 택배사 배상 조 새 항. 재무 승인 뒤 행 생성은 그대로(WC-28 A, WC-51 A).'),
 ('WC-66', q('BANK_TRANSACTION') + ' `BANK_MATCH_TARGET_CD`', '새 값 `COURIER_COMPENSATION`(번호 103945, `LATE_VALS` 끝, 기존 번호 그대로, 값 8 → 9개). 맞춘 테이블 설명과 정책명세 새 항. 여러 사고의 배상을 한 번에 보내는 경우는 [확인 필요: 택배사 계약].'),
]
for _no, _tg, _rf in _G11:
    C.append(_q.entry(_no, _tg, _rf)); GROUP_OF[_no] = 11; TARGET[_no] = _tg; REF[_no] = _rf
_first[11] = '고객센터 CL-96'  # 경위·질문 목록은 고객 지원 묶음 고객센터 CL-96 경위
# 그룹 12: 2026-12-12 생산·소싱 넘김 받기의 정산 몫 WC-67~WC-72. 원문은 handoff/orig_2026-12-12d.md (handoff/q1212d.py, bellashoes24 계정 질문·hotshin24 계정 반영)
_sp = _iu.spec_from_file_location('q1212d', os.path.join(HERE, '..', 'handoff', 'q1212d.py')); _q = _iu.module_from_spec(_sp); _sp.loader.exec_module(_q)
GNAME[12] = '생산·소싱 넘김 받기'; DAY[12] = '2026-12-12'
_G12 = [
 ('WC-67', q('SKU_MONTHLY_COST') + ' `INBOUND_AMT`', '입고 금액 설명: 그 달 재고 생산·구매 입고 원장 행마다 (수량 × 입고 원가 `CONFIRMED_UNIT_COST_AMT`)의 합, 원 미만 반올림·끝수는 가장 큰 행, 사은품·운영자재도 같은 경로. 정책명세 원가 조 새 첫 항(가마감 때 입고 원가 행이 없거나 임시 확정 전인 입고가 있으면 결산 확정을 막고 마감 화면에 목록). 컬럼 그대로.'),
 ('WC-68', q('ADJUSTMENT_LEDGER') + ' `ADJUSTMENT_TYPE_CD`', '조정 유형 새 값 `LATE_LANDED_COST`(늦은 부대비), 키 예시 `LANDED_COST:{부대비 청구 ID}`, 청구를 받은 달·매출원가 계정, 확정된 달은 다시 계산하지 않음, 재무 승인 뒤 행. 정책명세 비용 장 새 조 "생산·소싱 매입" 1항. 생산·소싱 부대비 청구 `SETTLEMENT_ADJUSTMENT_KEY_VAL` 설명.'),
 ('WC-69', q('ADJUSTMENT_LEDGER') + ' `ADJUSTMENT_TYPE_CD`, 승인 칸', '조정 유형 새 값 `FOREIGN_EXCHANGE_DIFFERENCE`(환차손익), 키 `FX:{지급 건 ID}`, 금액 = 지급 원화 − 지급 건을 가리키는 매입 원장 원화 합계. 승인 관리자·승인 일시를 NULL 허용으로 바꾸고 CHECK "환차손익 ⇔ 승인 관리자 NULL, 승인 관리자 ⇔ 승인 일시 함께 NULL"(질문의 "예외 한 줄"). 전기 계정 새 값 외환차손 `FOREIGN_EXCHANGE_LOSS`·외환차익 `FOREIGN_EXCHANGE_GAIN`. 정책명세 "생산·소싱 매입" 조 2항. 생산·소싱 매입 원장 환율 사본 설명.'),
 ('WC-70', '생산·소싱 `SCM_SUPPLIER_PAYMENT` `BANK_REFERENCE_NO`, ' + q('BANK_TRANSACTION'), '생산·소싱 지급 건 칸 이름을 `TRANSFER_REFERENCE_NO`(이체 참조 번호)로, 인덱스 이름도. 값은 지급 번호 그대로(지급 요청 트랜잭션, 송금 전에 정함), [확인 필요: 은행 계약]. 계좌 대사 대상 `SUPPLIER_PAYMENT` 값 설명과 맞춘 테이블 예시에 `SCM_SUPPLIER_PAYMENT`, 정책명세 회사 계좌 조 새 항. 테스트 데이터 지급 건 1·2·4의 값을 지급 번호로(1은 `TT26101500123` → `SP2610-0001`).'),
 ('WC-71', q('MONTHLY_VAT'), '줄 구분 새 값 수입 매입 `IMPORT_PURCHASE`·국내 매입 `DOMESTIC_PURCHASE`, 증빙 구분 새 값 수입세금계산서 `IMPORT_TAX_INVOICE`. CHECK: 매입 줄은 신고 합계 포함 Y(일반 매출 CHECK를 넓힘)·과세, 수입 매입 ⇔ 수입세금계산서. 테이블 설명·basis, 정책명세 부가세 신고 집계 조 새 항. 기준 일자 [확인 필요: 세무]. 생산·소싱 선적 수입 부가세 설명.'),
 ('WC-72', q('JOURNAL_SUMMARY'), '테이블 설명에 매입 확정 원장(발생 일시의 달)·지급 완료 지급 건(지급 완료 일시의 달). 전기 계정 새 값 외상매입금 `ACCOUNTS_PAYABLE`·선급금 `PREPAYMENT`·보통예금 `BANK_DEPOSIT`·이자비용 `INTEREST_EXPENSE`·부가세 대급금 `VAT_RECEIVABLE`(반영 해석: 매입 차변은 재고자산 `INVENTORY`). 생산·소싱 매입 원장 사건·지급 건 유형 값 설명에 `ATTR1` 계정과 차대. 정책명세 회계 전기 자료 조 새 항. 계정 번호 [확인 필요: 회계].'),
]
for _no, _tg, _rf in _G12:
    C.append(_q.entry(_no, _tg, _rf)); GROUP_OF[_no] = 12; TARGET[_no] = _tg; REF[_no] = _rf
_first[12] = '재고 IC-530'  # 경위·질문 목록은 재고 IC-530 경위
# 그룹 13: 2026-12-13 정산 넘김 정리 WC-269~WC-272 (창고 일괄 매각 WC-200 A, 프로모션 PM-28 A). 원문은 handoff/orig_2026-12-13-stl.md (handoff/q1213stl.py, bellashoes24 계정). 번호는 공급·정산 묶음의 다음 번호라 WC-73~이 아님
_sp = _iu.spec_from_file_location('q1213stl', os.path.join(HERE, '..', 'handoff', 'q1213stl.py')); _q = _iu.module_from_spec(_sp); _sp.loader.exec_module(_q)
GNAME[13] = '정산 넘김 정리'; DAY[13] = '2026-12-13'
_G13 = [
 ('WC-269', '공통코드 `SETTLEMENT_ACCOUNT` 값', '전기 계정 새 값 처분 매출 `BULK_SALE_SALES`(대변, [확인 필요: 회계]), 장부가는 매출원가. 상품 매출과 나눠 일반 판매 통계·순매출에 넣지 않음. 정책명세 비용 장 새 조 "창고 일괄 매각" 첫 항, `CONFIRM` 회계 확인. 창고 처분 작업 설명·`CONFIRM` "일괄 매각의 매출 계정" 닫음, 창고 정책명세 넘김(정산) 줄 [반영].'),
 ('WC-270', q('ADJUSTMENT_LEDGER') + ' `ADJUSTMENT_TYPE_CD`, 새 칸 `BOOK_VALUE_AMT`', '조정 유형 새 값 `BULK_SALE`(처분 작업 1건 = 1행, 키 `BULK_SALE:{처분 작업 ID}`, 금액 = −공급가액, 원천 `SCM_DISPOSAL_WORK`, 인도일의 달), 새 칸 장부가 금액(컬럼 +1, 일괄 매각이면 필수 CHECK), 승인 없음 CHECK를 환차손익·일괄 매각으로 넓힘. 정책명세 창고 일괄 매각 조 둘째 항.'),
 ('WC-271', q('MONTHLY_VAT'), '칸·값 변경 없음. 일반 매출 `SALES` 줄의 과세·세금계산서 행에 세금계산서 발급 일자의 달로 더함. 정책명세 부가세 신고 집계 조 새 항([확인 필요: 세무]).'),
 ('WC-272', '공통코드 `MERCHANT_FUNDED_EXTERNAL_PROMOTION` 소유 (결제)', '닫기 확인. 결제 소유 그대로(정산은 외부 자료 행 대사 키에 값을 담아 비교만 함, WC-37 B). 프로모션 정책명세 넘김(정산) 줄 [반영], 정산 정책명세 넘김(프로모션) 줄.'),
]
for _no, _tg, _rf in _G13:
    C.append(_q.entry(_no, _tg, _rf)); GROUP_OF[_no] = 13; TARGET[_no] = _tg; REF[_no] = _rf
_first[13] = 'WC-269'
C.sort(key=lambda c: int(c[0][3:]))
assert [c[0] for c in C] == [f'WC-{i}' for i in list(range(14, 73)) + list(range(269, 269 + len(C) - 59))], [c[0] for c in C]  # WC-269~는 2026-12-13 정산 넘김 정리
assert set(TARGET) == set(REF) == {c[0] for c in C}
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
    b = ['<h1>정산 (공급·정산) 컬럼 검토 결정 (WC-14~%s)</h1>' % C[-1][0],
         f'<div class="meta">자체 브랜드 패션 온라인몰 DB 설계 · MySQL 8.4 LTS (MY-1~MY-14) · 2026-12-11~13 · {len(C)}개 결정 · 추천과 다른 선택 {nb}개</div>',
         '<div class="box">공급·정산 묶음의 정산 부 테이블 19개(모두 2차)의 결정이다. 패턴 검토(축 8개, 세부 39개) 뒤 7개 그룹으로 물은 질문 39개(WC-14~WC-52), 법령 대조로 더한 질문 6개(WC-53~WC-58), 다른 도메인 넘김을 받으며 더한 질문 5개(WC-59~WC-63), 배송 사고 넘김을 받으며 더한 질문 3개(WC-64~WC-66), 생산·소싱 넘김을 받으며 더한 질문 6개(WC-67~WC-72), 2026-12-13 정산 넘김 정리로 더한 질문 4개(WC-269~WC-272, 공급·정산 묶음 다음 번호)다. '
         '패턴 검토 원문과 전체 질문 목록은 WC-14 경위에, 반영 범위와 해석 5개는 WC-53 경위에 있다. 질문 원문은 대화에서 낸 메시지를 줄이지 않고 옮겼다. 굵은 기호가 추천안이고, 추천은 참고용이다. 고른 안은 파란 행이다. 반영 칸의 "반영 해석"은 질문에 없어 반영할 때 정리한 것이다.</div>',
         '<h2>목록</h2><table><tr><th>번호</th><th>제목</th><th>대상</th><th>추천</th><th>선택</th></tr>']
    for c in C:
        b.append(f'<tr><td class="n">{c[0]}</td><td>{il(c[1])}</td><td>{il(c[2])}</td><td class="n">{c[5]}</td><td class="n">{c[7]}</td></tr>')
    b.append('</table>')
    for c in C: b.append(one(c))
    sys.path.insert(0, os.path.dirname(os.path.abspath(__file__))); import phase4_record; b.append(phase4_record.page())  # WC-455~WC-474
    html_ = f'<!doctype html><html lang="ko"><head><meta charset="utf-8"><title>정산 컬럼 검토 결정</title><style>{CSS} body{{font-size:9.4pt}} h2.t{{page-break-before:auto;margin-top:22px}}</style></head><body>{"".join(b)}</body></html>'
    open(sys.argv[1], 'w', encoding='utf-8').write(html_)
    print(len(C))
