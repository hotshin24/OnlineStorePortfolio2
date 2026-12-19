# 1차 테이블만 본 테이블·컬럼·코드 뜻 검토 (2026-12-18, bellashoes24 계정, 사용자 "1차만 따로 작업해줘.")
# 사용: python3 review/meaning_p1.py <출력.html>  → wkpdf.swift <출력.html> docs/pdf/테이블_컬럼/검토/도메인_테이블컬럼코드_뜻검토_1차.pdf landscape 12 12
# 전체판(review/meaning.py)의 로더·도우미를 쓰고, 1차 테이블(각 도메인 PHASE가 1차인 테이블)만 다시 대조한다.
# 1~2장은 사람이 판단한 결과(P1_FINDINGS, P1_SYNONYMS), 3장·부록은 규칙으로 다시 센다. 고칠 안은 제안이고 결정은 사용자가 한다.
import sys, os, re, collections
sys.argv_ = list(sys.argv); sys.argv = sys.argv[:1]
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import meaning as R
sys.argv = sys.argv_
e, il, col, D = R.e, R.il, R.col, R.D

P1 = {f: [t for t in d['T'] if t['ph'] == '1차'] for f, d in D.items()}

# (번호, 제목, [(테이블, 컬럼)], 왜 헷갈리나, 고칠 안 A, 고칠 안 B, 전체판 번호)
P1_FINDINGS = [
 ('P1-1', '영문 WITHDRAW가 1차 안에서도 세 뜻 (탈퇴, 철회, 청약철회)',
  [('MBR_MEMBER', 'WITHDRAWN_AT'), ('MBR_MEMBER', 'WITHDRAWAL_REASON_CD'), ('PRD_PRICE_HIST', 'WITHDRAWN_AT'), ('PRD_PRICE_CHANGE_REQUEST', 'WITHDRAWN_AT'),
   ('PRD_PRICE_HIST', 'PRICE_WITHDRAWAL_REASON_CD'), ('PRD_STYLE_SALE_DETAIL', 'WITHDRAWAL_RESTRICTION_CD'), ('ORD_ORDER_ITEM', 'WITHDRAWAL_RESTRICTION_CD')],
  '1차 테이블만 봐도 `WITHDRAWN_AT`이 회원에서는 탈퇴 확정, 가격 이력·가격 변경 요청에서는 반영 전 철회다. `WITHDRAWAL_RESTRICTION_CD`는 청약철회 제한이다. '
  '1차 코드 값에도 같은 단어가 둘로 쓰인다: 재고 원장 사유 `CUSTOMER_WITHDRAWAL_RETURN`·결제 사유 `CUSTOMER_WITHDRAWAL_REFUND`(청약철회)와 회원 상태 `WITHDRAWN`(탈퇴). '
  '1차 백엔드·관리자 화면이 이미 이 이름을 쓰므로 화면 문구를 물리명에서 옮겨 적을 때 섞이기 쉽다.',
  '물리명은 그대로 두고(1차 V 파일·백엔드 영향 없음) DB 용어집에 "WITHDRAW = 탈퇴(회원) / 철회(가격·요청) / 청약철회(`WITHDRAWAL_RESTRICTION`, `CUSTOMER_WITHDRAWAL_*`)"를 적고, 2차 이후 새 칸은 철회 `REVOKE`, 청약철회 `CONSUMER_WITHDRAWAL`로 짓는다.',
  '1차 물리명까지 뜻마다 바꾼다(회원 탈퇴만 `WITHDRAW` 유지). V 파일·매퍼·테스트·관리자 앱을 함께 고친다.', 'H-1'),
 ('P1-2', '한글 논리명 "컬러 식별 번호"가 컬러 마스터와 스타일 컬러를 함께 가리킴',
  [('PRD_STYLE_COLOR', 'COLOR_ID'), ('PRD_STYLE_COLOR', 'STYLE_COLOR_ID'), ('PRD_STYLE_MEDIA', 'STYLE_COLOR_ID'),
   ('PRD_DISPLAY_CONTENT_HIST', 'STYLE_COLOR_ID'), ('PRD_SALES_DAILY_STAT', 'STYLE_COLOR_ID')],
  '스타일 컬러 테이블 안에서 `COLOR_ID`(컬러 마스터 FK)가 "컬러 식별 번호"이고 같은 테이블 PK `STYLE_COLOR_ID`는 "상품 스타일 컬러 고유 식별 번호"다. '
  '그런데 미디어·표시 내용 이력·판매 일 집계의 `STYLE_COLOR_ID`도 "컬러 식별 번호"라서, 정의서·엑셀을 한글명으로 읽으면 이 세 칸이 컬러 마스터를 가리키는 것으로 보인다.',
  '세 칸의 한글 논리명을 "스타일 컬러 식별 번호"로 고친다. 1차지만 COMMENT만 바뀌어 V 파일 다시 생성만 하면 된다.',
  '그대로 두고 세 칸 설명 첫 문장에 "스타일 컬러 행(컬러 마스터 아님)"을 적는다.', 'H-2'),
 ('P1-3', '같은 주문 상품 행에서 가격은 1개 단가, 할인은 줄 합계인데 설명이 없음',
  [('ORD_ORDER_ITEM', 'LIST_PRICE_AMT'), ('ORD_ORDER_ITEM', 'SALE_PRICE_AMT'), ('ORD_ORDER_ITEM_DETAIL', 'ITEM_PROMOTION_DISCOUNT_AMT'),
   ('ORD_ORDER_ITEM_DETAIL', 'ITEM_EMPLOYEE_DISCOUNT_AMT'), ('ORD_ORDER_ITEM_DETAIL', 'ITEM_DEPOSIT_USED_AMT')],
  '주문 당시 정가·판매가는 설명이 비어 있고, 이름만으로는 1개 가격인지 수량을 곱한 줄 금액인지 알 수 없다. 1:1 상세의 할인·사용액 칸(`ITEM_*_AMT`)은 결품 환불이 "분담액 × 수량 ÷ 주문 수량"으로 나누는 것(구현 IM-85 A)으로 보아 줄 합계인데, 그 칸들도 설명이 비었거나 "줄 합계"라는 말이 없다. '
  '같은 행에서 단가와 합계가 섞여 있어 리포트·통계에서 수량을 두 번 곱하거나 빼먹기 쉽다.',
  '가격 칸 설명에 "1개 가격(수량을 곱하지 않음)", `ITEM_*_AMT` 설명에 "이 줄 전체(주문 수량분) 금액"을 적는다(컬럼·DDL 그대로, COMMENT만).',
  '논리명에 붙인다: "주문 당시 판매가 (1개)", "프로모션 할인액 (줄 합계)".', '새로'),
 ('P1-4', '결제 취소의 "완료"와 "환급 이행" 두 시각, 정의서에 뜻이 없음',
  [('PAY_PAYMENT_CANCEL', 'COMPLETED_AT'), ('PAY_PAYMENT_CANCEL_DETAIL', 'REFUND_FULFILLED_AT')],
  '1:1로 붙은 두 테이블에 "취소 완료 일시"와 "환급 이행 일시"가 있고 정의서 설명은 둘 다 비어 있다. 뜻은 결제 정책명세(5-8 A)에만 있다: 이행 일시는 PG 취소면 취소 요청 일시, 계좌 송금·예치금 적립이면 완료 일시. '
  'PG 취소의 이행 일시가 완료보다 이른 요청 시각이라는 점은 이름만으로는 거꾸로 읽히기 쉽다(예: 12-03 10:00 취소 요청, 12-03 10:01 PG 완료 응답이면 이행 일시는 10:00). 법정 환급 기한 판정과 지연 일수가 이 값을 쓴다(구현 `RefundProcessor`도 요청 시각을 넣음).',
  '두 칸 설명에 정책명세 5-8 A 문장을 옮긴다(이행 일시: PG 취소는 취소 요청 일시, 계좌 송금·예치금 적립은 완료 일시, 기한 판정·지연 일수의 기준. 완료 일시: PG·은행이 완료로 응답한 시각). COMMENT만 바뀜.',
  '논리명을 "환급 이행 일시 (기한 판정 기준)"으로 고친다.', '새로'),
 ('P1-5', '결제의 "만료 일시"가 무엇이 만료된 시각인지 설명이 없음',
  [('PAY_PAYMENT', 'EXPIRED_AT'), ('PAY_PAYMENT', 'FAILED_AT')],
  '결제 행의 `EXPIRED_AT`·`FAILED_AT`은 설명이 비어 있다. 결제 기한이 지난 시각인지, 결제 행이 만료 상태로 바뀐 시각인지(만료 배치가 늦게 돌면 다름), PG 결제창 만료인지 알 수 없다. '
  '2차 쿠폰의 `EXPIRES_AT`(만료 예정)과 한글명이 같은 "만료 일시"다(전체판 H-4).',
  '"결제 상태를 만료(실패)로 바꾼 트랜잭션 시각, 상태 ⇔ NOT NULL"처럼 설명을 적는다(1차 CHECK와 같은 뜻으로).',
  '논리명을 "만료 처리 일시"·"실패 처리 일시"로 고친다.', 'H-4 일부'),
]

# 제안 명칭 (2026-12-19 사용자 "새로 제안하는 명칭까지 넣어줘."). (테이블, 컬럼) → (제안 물리명, 제안 한글 논리명, 상태)
# 상태: '반영 <결정>' = 결정으로 지금 원본에 들어감, '안 B <결정>' = 고르지 않은 안의 이름(참고), '새 제안' = 결정에 들지 않은 이 문서의 제안.
P1_PROPOSE = {
 ('MBR_MEMBER', 'WITHDRAWN_AT'): ('그대로', '그대로', '탈퇴만 WITHDRAW를 씀'),
 ('MBR_MEMBER', 'WITHDRAWAL_REASON_CD'): ('그대로', '그대로', '탈퇴만 WITHDRAW를 씀'),
 ('PRD_PRICE_HIST', 'WITHDRAWN_AT'): ('REVOKED_AT', '그대로 (적용 전 철회 일시)', '안 B C-307'),
 ('PRD_PRICE_CHANGE_REQUEST', 'WITHDRAWN_AT'): ('REVOKED_AT', '그대로', '안 B C-307'),
 ('PRD_PRICE_HIST', 'PRICE_WITHDRAWAL_REASON_CD'): ('PRICE_REVOKE_REASON_CD', '가격 행 적용 전 철회 사유 코드', '안 B C-307 (한글명은 새 제안)'),
 ('PRD_STYLE_SALE_DETAIL', 'WITHDRAWAL_RESTRICTION_CD'): ('CONSUMER_WITHDRAWAL_RESTRICTION_CD', '그대로', '안 B C-307'),
 ('ORD_ORDER_ITEM', 'WITHDRAWAL_RESTRICTION_CD'): ('CONSUMER_WITHDRAWAL_RESTRICTION_CD', '그대로', '안 B C-307'),
 ('PRD_STYLE_COLOR', 'COLOR_ID'): ('그대로', '컬러 마스터 식별 번호', '새 제안'),
 ('PRD_STYLE_COLOR', 'STYLE_COLOR_ID'): ('그대로', '스타일 컬러 식별 번호', '새 제안'),
 ('PRD_STYLE_MEDIA', 'STYLE_COLOR_ID'): ('그대로', '스타일 컬러 식별 번호', '반영 PC-361 A'),
 ('PRD_DISPLAY_CONTENT_HIST', 'STYLE_COLOR_ID'): ('그대로', '스타일 컬러 식별 번호', '반영 PC-361 A'),
 ('PRD_SALES_DAILY_STAT', 'STYLE_COLOR_ID'): ('그대로', '스타일 컬러 식별 번호', '반영 PC-361 A'),
 ('ORD_ORDER_ITEM', 'LIST_PRICE_AMT'): ('그대로', '주문 당시 정가 (1개)', '반영 OC-384 B'),
 ('ORD_ORDER_ITEM', 'SALE_PRICE_AMT'): ('그대로', '주문 당시 판매가 (1개)', '반영 OC-384 B'),
 ('ORD_ORDER_ITEM_DETAIL', 'ITEM_PROMOTION_DISCOUNT_AMT'): ('그대로', '프로모션 할인액 (줄 합계)', '반영 OC-384 B'),
 ('ORD_ORDER_ITEM_DETAIL', 'ITEM_EMPLOYEE_DISCOUNT_AMT'): ('그대로', '임직원 할인액 (줄 합계)', '반영 OC-384 B'),
 ('ORD_ORDER_ITEM_DETAIL', 'ITEM_DEPOSIT_USED_AMT'): ('그대로', '상품 예치금 사용 배분액 (줄 합계)', '반영 OC-384 B'),
 ('PAY_PAYMENT_CANCEL', 'COMPLETED_AT'): ('그대로', '취소 완료 응답 일시', '새 제안 (설명은 PYC-222 B로 반영)'),
 ('PAY_PAYMENT_CANCEL_DETAIL', 'REFUND_FULFILLED_AT'): ('그대로', '환급 이행 일시 (기한 판정 기준)', '반영 PYC-222 B'),
 ('PAY_PAYMENT', 'EXPIRED_AT'): ('그대로', '만료 처리 일시', '반영 PYC-223 B'),
 ('PAY_PAYMENT', 'FAILED_AT'): ('그대로', '실패 처리 일시', '반영 PYC-223 B'),
}
P1_DECIDED = {'P1-1': '2026-12-19 회원 C-307 A: 1차 물리명은 그대로, DB 용어집·공통 규칙에 세 뜻을 적음. 2차 이후 새 칸은 철회 `REVOKE`, 청약철회 `CONSUMER_WITHDRAWAL`로 짓는다. 아래 제안 물리명은 고르지 않은 안 B의 이름이다.',
              'P1-2': '2026-12-19 상품 PC-361 A: 세 칸 한글명을 "스타일 컬러 식별 번호"로 고침. 스타일 컬러 테이블 안의 두 칸은 결정 범위 밖이라 새 제안으로 적었다.',
              'P1-3': '2026-12-19 주문 OC-384 B: 논리명에 "(1개)"·"(줄 합계)"를 붙이고 설명도 채움.',
              'P1-4': '2026-12-19 결제 PYC-222 B: 이행 일시 논리명·두 칸 설명. 완료 일시 한글명은 결정 범위 밖이라 새 제안으로 적었다.',
              'P1-5': '2026-12-19 결제 PYC-223 B: 논리명을 "만료 처리 일시"·"실패 처리 일시"로, 설명도 채움.'}
# (한글 논리명, [(물리명, 1차 테이블)], 메모, 맞출 이름(제안), 상태)
P1_SYNONYMS = [
 ('취소 수량', [('CANCELED_QTY', 'ORD_ORDER_ITEM_DETAIL, DLV_SHIPMENT_REQUEST_ITEM'), ('CANCEL_QTY', 'PRD_SALES_DAILY_STAT')], '판매 일 집계만 현재형.',
  '`CANCELED_QTY` (판매 일 집계를 바꿈)', '반영 21-6 재확인 A ①, PC-362'),
 ('반품 수량', [('RETURNED_QTY', 'ORD_ORDER_ITEM_DETAIL'), ('RETURN_QTY', 'PRD_SALES_DAILY_STAT')], '같음.',
  '`RETURNED_QTY` (판매 일 집계를 바꿈)', '반영 21-6 ②, PC-362'),
 ('적용 시작·종료 일시', [('APPLY_START_AT·APPLY_END_AT', 'PRD_PRICE_HIST'), ('EFFECTIVE_START_AT·EFFECTIVE_END_AT', 'PAY_PG_SETTING')], '',
  '`APPLY_START_AT`·`APPLY_END_AT` (PG 설정을 바꿈)', '반영 21-6 ③, PYC-227'),
 ('상태 변경 사유 코드', [('STATUS_CHANGE_REASON_CD', 'ORD_ORDER_ITEM_STATUS_HIST'), ('CHANGE_REASON_CD', 'SYS_STATUS_HIST, MBR_MEMBER_GRADE_CHANGE_HIST')], '시스템 상태 이력·회원 등급 이력은 `CHANGE_REASON_CD`.',
  '`STATUS_CHANGE_REASON_CD` (시스템 상태 이력만 바꿈, 회원 등급 이력은 상태가 아니라 그대로, 주문 쪽을 바꾸면 주문 처리 기록의 `CHANGE_REASON_CD`와 겹침)', '반영 21-6 ④, SY-81'),
 ('원인 출고·출고 요청 상품', [('SHIPMENT_ID·SHIPMENT_REQUEST_ITEM_ID', 'ORD_ORDER_ITEM_STATUS_HIST'), ('SOURCE_SHIPMENT_ID·SOURCE_SHIPMENT_REQUEST_ITEM_ID', 'DLV_STATUS_HIST')], '같은 "원인" 칸인데 배송만 `SOURCE_` 접두.',
  '`SOURCE_SHIPMENT_ID`·`SOURCE_SHIPMENT_REQUEST_ITEM_ID` (주문 쪽에 붙임, 배송 상태 이력에는 대상 출고 `SHIPMENT_ID`가 따로 있어 떼면 겹침)', '반영 21-6 ⑤, OC-387'),
 ('가입 판매 채널 코드', [('JOIN_CHANNEL_CD', 'MBR_JOIN_ATTRIBUTION'), ('JOIN_SALES_CHANNEL_CD', 'SYS_STAT_DAILY_MEMBER')], '통계가 회원 칸을 그대로 집계하는데 이름이 다름.',
  '`JOIN_CHANNEL_CD` (통계를 바꿈)', '반영 21-6 ⑥, ST-41'),
 ('마지막 출고 일시', [('LAST_OUTBOUND_AT', 'INV_STOCK'), ('LAST_SHIPPED_AT', 'INV_STOCK_COMMITMENT')], '한글명은 같지만 뜻이 다름: 현재고는 실물이 나간 시각(재발송·비주문 포함), 확보는 그 확보의 출고 수량을 늘린 시각(되돌리면 비움).',
  '물리명 그대로, 한글명 "마지막 실물 출고 일시"(현재고)·"확보 마지막 출고 반영 일시"(확보)', '반영 21-6'),
 ('처리 일시·처리 관리자', [('HANDLED_AT·HANDLED_ADMIN_ID', 'INV_STOCK_EXCEPTION'), ('PROCESSED_AT', 'PAY_PG_WEBHOOK_INBOX'), ('PROCESSED_BY_ADMIN_USER_ID', 'SYS_ADMIN_PERMISSION_CHANGE_HIST')], 'HANDLED / PROCESSED 두 단어.',
  '`PROCESSED_AT`·`PROCESSED_ADMIN_USER_ID` (재고 예외를 바꿈)', '반영 21-6 ⑦, IC-549'),
 ('관리자 FK 꼴', [('…_ADMIN_ID (29칸)', '상품·재고·주문·배송·창고'), ('…_ADMIN_USER_ID (15칸)', '회원·결제·관리자·시스템·배치·알림')], '관리자 PK는 `ADMIN_USER_ID`(관리자 AD-1 A). 먼저 설계한 다섯 도메인이 `_ADMIN_ID`.',
  '`…_ADMIN_USER_ID` (29칸을 바꿈, 예: `REQUESTED_ADMIN_ID` → `REQUESTED_ADMIN_USER_ID`, 64자 넘는 인덱스 이름은 약어)', '반영 21-6 ⑧, PC-362·IC-549·OC-387·DC-236·WC-273'),
 ('취소·환불 금액', [('CANCEL_AMT', 'PAY_PAYMENT_CANCEL'), ('CANCEL_REFUND_AMT', 'SYS_STAT_DAILY_SALES')], '이름은 비슷하지만 범위가 다름: 결제 취소 한 건의 PG 금액과, 하루 완료 환불 요청 총액(적립금·예치금 복원 포함, 통계 ST-20 B).',
  '물리명 그대로, 통계 칸 한글명 "취소·환불 금액 (적립금·예치금 복원 포함)"', '반영 21-6'),
]


def build():
    ntab = sum(len(v) for v in P1.values()); ncol = sum(len(t['cols']) for v in P1.values() for t in v)
    cols1 = {(t['t'], c[0]): (f, t, c) for f, ts in P1.items() for t in ts for c in t['cols']}
    codecols = {(f, c[0]) for (tt, _), (f, t, c) in cols1.items() if c[0] in D[f]['C']}
    nval = sum(len(D[f]['C'][cn]) for f, cn in codecols)
    empty = [(D[f]['ko'], t['t'], c[0], c[1], c[6]) for (tt, _), (f, t, c) in cols1.items() if not c[7].strip() and 'PK' not in c[6] and 'FK' not in c[6]]
    other, noval = [], collections.Counter()
    for f, cn in sorted(codecols):
        for v in D[f]['C'][cn]:
            if not str(v[3]).strip(): noval[D[f]['ko']] += 1
            if v[0] in ('OTHER', 'ETC') and not str(v[3]).strip(): other.append((D[f]['ko'], cn, v[0], v[1]))
    for no, _, cs, *_r in P1_FINDINGS:
        for t, c in cs: assert (t, c) in cols1, f'{no}: 1차 칸이 아님 {t}.{c}'
        for t, c in cs: assert (t, c) in P1_PROPOSE, f'{no}: 제안 명칭 없음 {t}.{c}'
    b = ['<h1>1차 테이블 테이블·컬럼·코드 뜻 검토</h1>',
         f'<div class="meta">자체 브랜드 패션 온라인몰 DB 설계 · MySQL 8.4 LTS · 2026-12-18 검토, 2026-12-19 제안 명칭·결정 추가 · 1차 테이블 {ntab}개('
         + ', '.join(f'{D[f]["ko"]} {len(v)}' for f, v in P1.items() if v) + f') · 업무 컬럼 {ncol:,}개 · 코드 컬럼 {len(codecols)}개 · 코드 값 {nval:,}개 · '
         '생성기 <code>tools/pdfgen/review/meaning_p1.py</code> · 전체판 <code>도메인_테이블컬럼코드_뜻검토.pdf</code></div>',
         '<div class="box"><b>무엇을 봤나.</b> 각 도메인 <code>PHASE</code>가 1차인 테이블만 다시 대조했다. 1차는 DDL(V 파일)과 백엔드가 이미 있으므로, 이름을 바꾸는 안과 설명·논리명만 고치는 안(COMMENT만 바뀜)을 나눠 적었다. '
         '방법은 전체판과 같다(규칙으로 후보를 뽑고 원문을 한 건씩 읽음). 공통 컬럼은 뺐다. 1차 범위 안에서만 보이는 것(P1-3, P1-4, 마지막 출고 일시)을 새로 찾았고(P1-4는 뜻이 정책명세에만 있는 경우), 전체판의 높음 7건 중 1차 칸이 있는 것은 H-1·H-2·H-4 일부다(H-3·H-5·H-6·H-7은 모두 2차 이후 테이블).<br>'
         '<b>무게.</b> <span class="hi">높음</span> 이름을 보고 다른 뜻으로 쿼리·화면을 만들 수 있음 · <span class="mid">중간</span> 같은 뜻을 다른 이름으로 부름 · <span class="lo">낮음</span> 설명이 비어 있음.<br>'
         '<b>고칠 안은 제안이다.</b> 고칠지와 어느 안으로 할지는 사용자가 정하고, 정하면 각 도메인 결정 번호로 남긴다. 이 문서는 아무 원본도 고치지 않았다.<br><b>제안 명칭 (12-19).</b> 1장 표에 칸마다 제안 물리명·제안 한글 논리명과 상태를, 2장 표에 맞출 이름과 상태를 적었다. 상태 <span class="done">반영</span>은 12-19 결정으로 지금 원본에 들어간 이름, <span class="alt">안 B</span>는 고르지 않은 안의 이름(참고), <span class="newp">새 제안</span>은 결정 범위 밖이라 아직 정하지 않은 이 문서의 제안이다. 1장의 "지금" 칸은 단일 출처에서 다시 읽은 값이다.</div>',
         '<h2>요약</h2><table class="sum"><tr><th>무게</th><th>분류</th><th>건수</th><th>장</th></tr>'
         f'<tr><td><span class="hi">높음</span></td><td>이름·설명을 다른 뜻으로 읽을 수 있음</td><td>{len(P1_FINDINGS)}건 (칸 {sum(len(x[2]) for x in P1_FINDINGS)}개)</td><td>1장</td></tr>'
         f'<tr><td><span class="mid">중간</span></td><td>같은 뜻·같은 한글명인데 물리명이 다름</td><td>{len(P1_SYNONYMS)}건</td><td>2장</td></tr>'
         f'<tr><td><span class="lo">낮음</span></td><td>설명이 빈 업무 컬럼 (PK·FK 제외)</td><td>{len(empty)}개</td><td>3장, 부록 A</td></tr>'
         f'<tr><td><span class="lo">낮음</span></td><td>설명이 빈 "기타" 코드 값</td><td>{len(other)}개</td><td>3장, 부록 B</td></tr>'
         f'<tr><td><span class="lo">낮음</span></td><td>설명이 빈 코드 값</td><td>{sum(noval.values())}개</td><td>3장</td></tr></table>',
         '<h2>1장. <span class="hi">높음</span> 뜻을 잘못 읽을 수 있는 이름 (1차)</h2>']
    for no, title, cs, why, a, bb, ref in P1_FINDINGS:
        def _pp(t, c):
            pn, ko, st = P1_PROPOSE[(t, c)]
            cls = 'done' if st.startswith('반영') else ('newp' if st.startswith('새') else 'alt')
            return (f'<td>{"그대로" if pn == "그대로" else "<code>" + e(pn) + "</code>"}</td><td>{e(ko)}</td><td><span class="{cls}">{e(st)}</span></td>')
        rows = ''.join(f'<tr><td>{e(col(t, c)[0])}</td><td><code>{e(t)}</code></td><td><code>{e(c)}</code></td><td>{e(col(t, c)[1])}</td>{_pp(t, c)}</tr>' for t, c in cs)
        b.append(f'<h3>{no}. {e(title)} <span class="note">(전체판 {e(ref)})</span></h3><table><tr><th style="width:6%">도메인</th><th style="width:17%">테이블</th><th style="width:15%">컬럼 (지금)</th><th style="width:16%">한글 논리명 (지금)</th>'
                 f'<th style="width:17%">제안 물리명</th><th style="width:16%">제안 한글 논리명</th><th>상태</th></tr>{rows}</table>'
                 f'<p><b>왜 헷갈리나 (12-18 검토 당시).</b> {il(why)}</p><p><b>고칠 안 A.</b> {il(a)}<br><b>고칠 안 B.</b> {il(bb)}</p><p class="dec"><b>결정.</b> {il(P1_DECIDED[no])}</p>')
    b.append('<h2>2장. <span class="mid">중간</span> 같은 뜻·같은 한글명인데 물리명이 다름 (1차)</h2>'
             '<p class="note">1차 테이블끼리만 비교했다. 1차라 물리명을 맞추면 V 파일·매퍼·테스트 데이터가 바뀌므로, 용어집에 대표 이름을 정하고 2차부터 맞추는 방법도 있다. "마지막 출고 일시"와 "취소·환불 금액"은 이름이 같거나 비슷한데 뜻이 달라 1장에 가깝다.</p>'
             '<p class="note">"물리명 (12-18 당시)"는 검토할 때의 이름이고, "맞출 이름"은 제안한 이름이다. 2026-12-19 1차 경계 질문 21-6과 그 재확인 A로 10건 모두 정해 원본·V 파일·백엔드에 반영됐다(커밋 266acafc).</p>'
             '<table><tr><th style="width:12%">한글 논리명</th><th style="width:30%">물리명 (12-18 당시, 1차 테이블)</th><th style="width:22%">메모</th><th style="width:22%">맞출 이름 (제안)</th><th>상태</th></tr>')
    for ko, pns, memo, to, st in P1_SYNONYMS:
        b.append(f'<tr><td>{e(ko)}</td><td>{"<br>".join(f"<code>{e(p)}</code> ({e(w)})" for p, w in pns)}</td><td>{il(memo)}</td><td>{il(to)}</td><td><span class="done">{e(st)}</span></td></tr>')
    b.append('</table>')
    cnt = collections.Counter(x[0] for x in empty)
    b.append('<h2>3장. <span class="lo">낮음</span> 설명이 비어 있는 1차 칸과 값</h2>'
             f'<p>설명이 빈 1차 업무 컬럼(PK·FK 제외) {len(empty)}개: ' + ', '.join(f'{k} {n}' for k, n in cnt.most_common()) + '. 전부 부록 A에 있다. '
             '대부분 한글 논리명으로 뜻이 드러나지만(정렬 순서, 영문 이름, UTM 값 등), 1장에 넣지 않은 것 가운데 설명을 채우는 편이 좋은 칸:</p><ul>'
             '<li><code>PRD_STYLE_SALE_DETAIL.RECENT_30_DAY_SALES_QTY</code>: 30일을 결제 완료·출고·구매 확정 중 무엇으로 세는지, 취소를 빼는지 없음(1차 생성, 2차 사용).</li>'
             '<li><code>PRD_STYLE_CONTENT.SUMMER_WEARING_YN</code>·<code>WINTER_WEARING_YN</code>: 봄·가을 착용은 어떻게 나타내는지, 둘 다 N이면 무슨 뜻인지 없음.</li>'
             '<li><code>PAY_PAYMENT.VAT_AMT</code>·<code>TAX_FREE_AMT</code>: 승인 금액 기준인지 PG 결제 금액 기준인지, 배송비가 들어가는지 없음(구현은 PG 금액, 배송비 포함 과세).</li>'
             '<li><code>PAY_REFUND_REQUEST.REFUND_TOTAL_AMT</code>: 설명은 비었지만 CHECK(원결제 + 적립금 복원 + 예치금 복원 = 총액)가 뜻을 정한다. 설명에 그 식을 옮기면 충분.</li>'
             '<li><code>PAY_PG_WEBHOOK_INBOX</code>의 <code>PAYMENT_NO</code>·<code>PG_TRANSACTION_NO</code>: 웹훅 본문의 어느 필드인지 없음(PG 응답 필드 처리 항은 정책명세에 있음).</li></ul>'
             f'<p>설명이 빈 "기타" 코드 값 {len(other)}개(부록 B)는 모두 같은 테이블에 상세 사유 칸이 있다. 설명이 빈 1차 코드 값 {sum(noval.values())}개: '
             + ', '.join(f'{k} {n}' for k, n in noval.most_common()) + '. 값 한글명으로 뜻이 드러나는 것이 대부분이다.</p>')
    b.append(f'<h2>부록 A. 설명이 빈 1차 업무 컬럼 ({len(empty)}개)</h2><table><tr><th style="width:7%">도메인</th><th style="width:25%">테이블</th><th style="width:26%">컬럼</th><th style="width:25%">한글 논리명</th><th>제약</th></tr>')
    for dko, t, pn, ko, ck in empty:
        b.append(f'<tr><td>{e(dko)}</td><td><code>{e(t)}</code></td><td><code>{e(pn)}</code></td><td>{e(ko)}</td><td>{e(ck[:40])}</td></tr>')
    b.append('</table>')
    b.append(f'<h2>부록 B. 설명이 빈 "기타" 코드 값 (1차, {len(other)}개)</h2><table><tr><th style="width:12%">도메인</th><th style="width:40%">코드 컬럼</th><th style="width:12%">값</th><th>한글명</th></tr>')
    for dko, cn, cd, ko in other:
        b.append(f'<tr><td>{e(dko)}</td><td><code>{e(cn)}</code></td><td><code>{e(cd)}</code></td><td>{e(ko)}</td></tr>')
    b.append('</table>')
    css = R.CSS + '.done{color:#1b6e2e}.alt{color:#777}.newp{color:#b4471b;font-weight:bold}.dec{background:#eef6ee;padding:3px 6px}'
    return f'<!doctype html><html lang="ko"><head><meta charset="utf-8"><title>1차 테이블 테이블·컬럼·코드 뜻 검토</title><style>{css}</style></head><body>' + ''.join(b) + '</body></html>'


if __name__ == '__main__':
    open(sys.argv[1], 'w', encoding='utf-8').write(build())
    print('ok')
