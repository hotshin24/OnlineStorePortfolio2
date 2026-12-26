"""2026-12-25에 답한 4차 결정 WC-455~WC-474의 반영 기록 (10번 세션). 결정 기록 PDF의 끝에 붙는다.
질문과 답의 원문은 줄이지 않고 옮긴 결정별 PDF(tools/pdfgen/dec1225, 24번)에 있어 여기에 다시 적지 않는다. 여기는 어디에 어떻게 넣었고 무엇을 시험했는지만 적는다."""
import html, re
D = 'docs/db/4차재설계/'
P = 'SCM_SETTLEMENT_'
S = {  # 시험 상태. 재개 글(20번, 27번, 28번)에 통과라고 적힌 것만 통과로 적는다
 'a': 'DB 규칙 통과: V162~V165 (27번 2df3c8385, GitHub 51730534868). 23번 독립 확인 94개 통과 (99a63200e).',
 'b': '서버 통과: 28번 3de863655, GitHub 51744043273 (61개). 23번 독립 시험은 8개 중 7개 통과이고, 위조를 막지 못한 것은 없었다.',
 'c': 'DB 규칙 통과: V314·V316·V317·V319 (27번 092b770d5, GitHub 51743739651).',
 'd': 'DB 규칙 통과: V318·V320 (27번 dbb111670, GitHub 51760842097). 결제 서버와 같은 판에만 넣는다.',
 'e': 'DB 규칙 통과: 거절 사례 1,740개와 매일 확인, 동시 처리 (27번 bb02fb880, GitHub 51763849019). 그 실행 전체는 실패로 끝났다: 주문 10년 삭제 6건(V324 대기)과 23번의 돈 시험 둘(준비에서 멈춤). 독립 시험은 아직이다.',
 'n': 'DB 규칙이 아니라 서버가 지키는 규칙이다. 서버 시험은 이 기록에서 확인하지 않았다.',
}
# 번호, 제목, 고른 안, 표, 반영한 것, 문서, 시험
R = [
 ('WC-455', '달러로 받은 손실 회수금', 'A', [P + 'ADJUSTMENT_LEDGER', 'SCM_CARGO_LOSS_CLAIM'], '손실·조정 원장에 통화와 외화 금액 2칸. 외화는 회수와 그 수수료 줄에만 적고 원화와 부호가 같다. 손실 청구의 외화 합계는 원장의 합이고 손으로 적지 않는다.', '확정_운송손실청구.md', 'a'),
 ('WC-456', '견적서 운임을 임시 원가로 쓸 때의 승인', 'A', ['SCM_LANDED_COST_CHARGE'], '선적·원가 메뉴에 승인 권한 1개(번호 172)를 두어 재무 승인자와 최고 관리자에게 준다. 만든 사람은 승인하지 못한다. 칸은 늘지 않았다.', '확정_해외조달11표.md', 'a'),
 ('WC-457', '승인한 협력사 계좌번호를 DB에서 직접 바꿨을 때', 'A', ['SCM_SUPPLIER_BANK_ACCOUNT', 'SCM_SUPPLIER_PAYMENT'], '승인과 지급 요청 때의 계좌 지문을 고칠 수 없는 관리자 작업 로그에 남기고, 송금 바로 전에 견주어 다르면 멈춘다. 표와 칸은 늘지 않았다.', '확정_계좌위변조확인.md', 'b'),
 ('WC-458', '월 마감 자료의 계정 셋', 'A', [P + 'JOURNAL_SUMMARY'], '선수금, 선급비용, 미지급금을 전기 계정에 더했다. 계정 번호는 회계 확인 전이다.', '확정_정산20표.md', 'c'),
 ('WC-459', '정산을 설계하며 해석한 네 가지', 'B', [P + 'REVENUE_LEDGER', P + 'MONTHLY_CLOSING'], '그대로 두지 않고 고칠 것을 받았다. 부가세의 원 미만 처리와 PG 수수료의 달은 정책값 2개로 두고 **회계 검토 전까지 미확정**이다. 다시 열기는 WC-460, 정산 전 판매의 반품은 WC-461, 가짜 결제는 WC-462로 다시 여쭈었다.', '확정_다시열기와결제구분.md', 'c'),
 ('WC-460', '임시 마감을 다시 연 기록', 'A', [P + 'CLOSING_REOPENING', P + 'MONTHLY_CLOSING'], '새 표 `SCM_SETTLEMENT_CLOSING_REOPENING`과 월 마감의 마감 버전 1칸. 요청한 사람과 승인한 사람은 달라야 한다.', '확정_다시열기와결제구분.md', 'c'),
 ('WC-461', '정산을 열기 전에 판 상품의 반품', 'A', [P + 'REVENUE_LEDGER'], '매출 사건 `PRE_OPENING_RETURN`. 원래 매출 줄 대신 실제 배송 완료 이력과 결제 환불 요청을 가리킨다.', '확정_다시열기와결제구분.md', 'c'),
 ('WC-462', '가짜 결제 가려내기', 'A', ['PAY_PAYMENT_PROCESSING'], '결제 처리 정보에 `PG_ENVIRONMENT_CD` 1칸(실제, 시험 상점, 가짜). 앱의 DB 계정은 이 칸을 고칠 수 없다. DB를 관리하는 계정은 고칠 수 있다(한계).', '확정_다시열기와결제구분.md', 'd'),
 ('WC-463', '정산을 여는 날 앞에 배송된 것을 뒤에 적은 경우', 'A', [P + 'REVENUE_LEDGER'], '여는 순간에 우리가 알던 것으로 가른다. 새 칸은 없다.', '확정_다시열기와결제구분.md', 'n'),
 ('WC-464', '택배사가 잃어버린 상품의 원가', 'A', [P + 'ADJUSTMENT_LEDGER'], '매출원가에서 빼고 손실로 옮긴다. 재고 수량은 그대로이고 새 칸은 없다.', '확정_다시열기와결제구분.md', 'n'),
 ('WC-465', '닫은 차이가 똑같이 다시 나올 때', 'A', [P + 'RECONCILIATION_DIFFERENCE'], '받아들이거나 손실로 넣어 닫은 건이 금액과 비교한 값까지 같으면 새 건 대신 횟수와 마지막으로 본 때만 고친다. 다르면 앞 건을 가리키는 새 건이다. 새 칸은 없다.', '확정_반품금액상세.md', 'n'),
 ('WC-466', '반품할 때마다의 금액 내역', 'A', ['CLM_POST_SALE_REFUND_DETAIL'], '새 표 하나. 합이 맞지 않으면 DB가 저장을 막는다. 이름과 칸 수는 WC-470, WC-471로 바뀌어 지금은 36칸이다.', '확정_반품금액상세.md', 'e'),
 ('WC-467', '반품한 상품의 매출을 빼는 날', 'A', [P + 'REVENUE_LEDGER'], '도착할 때마다 그만큼 뺀다. 검수 확정일과 환불 완료일 가운데 무엇을 쓸지는 정책값 `RETURN_REVENUE_ON_REFUND_YN`이고 **회계 검토 전까지 미확정**이다.', '확정_반품금액상세.md', 'e'),
 ('WC-468', '거두지 못한 적립금을 뺀 돈', 'A', [P + 'REVENUE_LEDGER', 'CLM_POST_SALE_REFUND_DETAIL'], '클레임으로 받은 돈에 "적립금 부족분" 구분을 더하고, 환불 상세에 따로 한 칸으로 적는다. 계정과 부가세는 회계 검토 전이다.', '확정_반품금액상세.md', 'e'),
 ('WC-469', '구매 확정 뒤 미수령이 확인된 환불', 'A', ['CLM_POST_SALE_REFUND_DETAIL', P + 'REVENUE_LEDGER'], '처리 유형 `MISSING_AFTER_PURCHASE_CONFIRM`. 이 유형만 신청 상품과 확정 사유를 비운다.', '확정_반품금액상세.md', 'e'),
 ('WC-470', '반품과 미수령 환불을 담는 표의 이름', 'A', ['CLM_POST_SALE_REFUND_DETAIL'], '`CLM_RETURN_AMOUNT_DETAIL`에서 `CLM_POST_SALE_REFUND_DETAIL`(판매 후 환불 상세)로 바꾸고 칸 이름도 맞췄다.', '확정_반품금액상세.md', 'e'),
 ('WC-471', '못 받았다는 근거', 'A', ['CLM_POST_SALE_REFUND_DETAIL', 'DLV_SHIPMENT_REQUEST_ITEM'], '상자와 그 상자의 상품 줄 2칸. 미수령이면 필수이고 다른 유형이면 비운다. 실제로 담긴 상품인지 복합 FK가 막는다.', '확정_반품금액상세.md', 'e'),
 ('WC-472', '손으로 넣는 조정의 짝 계정', 'A', [P + 'ADJUSTMENT_REQUEST', P + 'ADJUSTMENT_LEDGER'], '두 표에 `COUNTER_ACCOUNT_CD` 1칸씩. 두 계정은 달라야 하고, 승인한 계정과 원장의 계정이 같은지 복합 FK가 막는다.', '확정_짝계정과회계기준.md', 'e'),
 ('WC-473', '회계 검토 전의 임시 짝 계정', 'A', [P + 'JOURNAL_SUMMARY'], '짝은 서버의 기준 파일 `TEMP-1`에 둔다. 새 계정은 기타 수익 1개다. 임시 기준으로는 회계 전달과 결산 확정을 하지 못한다.', '확정_짝계정과회계기준.md', 'e'),
 ('WC-474', '회계 기준의 버전과 배송 건 확인', 'A', [P + 'MONTHLY_CLOSING', P + 'CLOSING_REOPENING', 'DLV_SHIPMENT_REQUEST_ITEM'], '월 마감 1칸, 다시 열기 2칸, 출고 요청 상품의 유일 키 1개. 미마감이면 버전을 반드시 비우고 가마감부터는 반드시 있다. 유일 키는 1차 표에 붙지만 `next`에만 넣는다.', '확정_짝계정과회계기준.md', 'e'),
]
assert [r[0] for r in R] == [f'WC-{n}' for n in range(455, 475)]


def basis(T):
    """표의 근거 칸에 빠진 번호를 더한다 (보여 줄 때만)"""
    for t in T:
        a = [f'{r[0]} {r[2]}' for r in R if t['t'] in r[3] and r[0] not in str(t.get('basis', ''))]
        if a: t['basis'] = ', '.join([t['basis']] * bool(t.get('basis')) + a)
    return T


def page():
    il = lambda s: re.sub(r'\*\*(.+?)\*\*', r'<b>\1</b>', re.sub(r'`([^`]+)`', lambda m: '<code style="font-size:7.6pt">' + m[1].replace('_', '_<wbr>') + '</code>', html.escape(s, quote=False)))
    h = '<h2 style="page-break-before:always">2026-12-25에 답한 4차 결정 20개 (WC-455~WC-474)</h2><div class="box">모두 사용자가 답했다. 추천과 다르게 고른 것은 WC-459(B)뿐이다. 질문, 선택지, 답의 원문은 결정별 PDF(<code>docs/pdf/결정/공급정산결정/</code>)에 있다. 여기에는 반영한 자리와 시험 상태만 적는다. WC-401~WC-454의 원문도 결정별 PDF에 있고, 반영한 자리는 <code>docs/db/4차재설계/</code>의 확정 문서에 있다. "통과"는 적힌 실행에서 확인한 것만이고, 기능이 완성됐다는 뜻이 아니다.</div>'
    h += '<table style="table-layout:fixed"><colgroup>' + ''.join(f'<col style="width:{w}%">' for w in (6, 13, 4, 21, 27, 11, 18)) + '</colgroup><tr><th>번호</th><th>무엇을 정했나</th><th>선택</th><th>표</th><th>반영</th><th>자세한 문서</th><th>시험</th></tr>'
    return h + ''.join(f'<tr><td class="n">{n}</td><td>{il(t)}</td><td class="n">{p}</td><td>{"<br>".join(il("`" + x + "`") for x in tb)}</td><td>{il(d)}</td><td style="overflow-wrap:anywhere">{il(doc)}</td><td>{il(S[s])}</td></tr>' for n, t, p, tb, d, doc, s in R) + '</table>'
