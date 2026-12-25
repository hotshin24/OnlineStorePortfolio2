# 0단계 문서: python3 build.py → dashboard_stage0.html → wkpdf.swift
import html,re
t=open('trees.txt').read(); out=[]
for b in re.split(r'^## ',t,flags=re.M)[1:]:
    h,x=b.split('\n',1); out.append(f'<section><h2>{html.escape(h)}</h2><pre>{html.escape(x.strip().strip("`").strip(chr(10)))}</pre></section>')
Q=[('통계 대시보드에서 고르는 기간','1주 · 4주 · 13주','7일 · 30일 · 90일','<b>추천 A.</b> 견주는 날의 요일이 늘 같습니다. B는 30일 전과 견주므로 12-19(토)를 11-19(목)과 견주게 됩니다. 주말 매출이 다르면 늘지 않은 것이 는 것처럼 보입니다.'),
('가장 큰 색 카드에 넣을 숫자','고른 기간의 순매출. 오늘은 옆 카드','오늘의 순매출. 기간은 옆 카드','<b>추천 A.</b> 오늘 값은 아침마다 0에 가까워 가장 큰 숫자로는 오해를 부릅니다. 예: 아침 9시에 B는 "3,100만원", A는 "310.1억원, 앞 4주보다 12.3% 많음".'),
('시즌 실적을 어떤 금액으로 셀지','할인 전 판매 금액 − 취소·반품','실제 받은 금액(할인 뒤) − 환불','<b>추천 A.</b> 날마다 저장된 집계표로 바로 셀 수 있습니다. 다만 할인만큼 실적이 크게 나옵니다. 예: 20만원 코트를 등급 할인 1만원 받아 팔면 A는 20만원, B는 19만원. B는 목표의 뜻에 더 가깝지만 주문 상품을 모두 다시 더해야 해 느릴 수 있고, 배송비와 주문 할인을 상품에 나누는 규칙도 필요합니다. A로 하면 카드에 "할인 전 금액"이라고 적습니다.'),
('지금 화면에 있는 나머지(12주, 12개월, 결제 수단, 순위 2개)','맨 아래 "더 보기"에 접어 둠','지금처럼 모두 펼침','<b>추천 A.</b> 없어지는 값은 없고 첫 화면이 짧아집니다.')]
rows=''.join(f'<tr><td>{i}</td>'+''.join(f'<td>{c}</td>' for c in q)+'</tr>' for i,q in enumerate(Q,1))
F=['지금 화면의 "주간 취소·반품 TOP 5 (비율)"은 "주문 수량 10개 이상"이라고 적혀 있지만 서버는 <b>5개 이상</b>으로 뽑습니다(AdminDashboardService의 RATE_MIN_QTY = 5). 글이 틀렸습니다.',
'지금 화면의 분류 순위는 "순매출"이라고 적혀 있지만 값은 <b>할인 전 금액 − 취소·반품</b>입니다. 큰 숫자의 순매출(결제 − 환불)과 다른 식이라 이름을 바꿉니다.',
'순매출의 단계 그림은 할인 넷으로 1원까지 맞습니다. 근거는 주문 표의 CHECK(CK_ORD_ORDER_PAYMENT_AMT)와 매출 집계 프로시저(V15)입니다. 결제 수단 할인은 그 CHECK에 없고, 정의서에 따르면 지금은 늘 0입니다. 0이 아니게 되면 그림을 그리지 않고 알립니다. 식만 확인했고 실제 자료로 더해 보지는 않았습니다.',
'시즌 목표 칸은 지금 역할로는 <b>최고 관리자만</b> 봅니다. 시즌을 맡는 MD는 매출 통계 권한이 없어 이 대시보드를 열지 못합니다. MD에게 보이려면 상품 대시보드에도 같은 칸을 두면 됩니다(다음 단계).',
'재고의 "출발 대기"는 API에 전체 건수가 없습니다. 24시간 넘게 멈춘 건수만 있어 단계는 둘로 그렸습니다.',
'재고의 "품절 임박"은 눌러도 갈 목록이 없습니다. 재고 목록에 그 조건이 없습니다. "눌러서 업무로"를 이 칸까지 하려면 목록 API에 조건 하나가 더 필요합니다.',
'AI 실행 상세에는 호출마다의 시간 막대가 이미 있습니다(계획서에는 없다고 적힘). 새로 만들지 않고 도우미마다 한 줄로 모으고 눈금을 더합니다.',
'"품절 임박 (1~5)"은 안전 재고를 뺀 수량, "판매 가능 0"은 빼지 않은 수량으로 셉니다. 지금 그대로 두고 표의 설명에 적습니다.']
css='''@page{size:A4 landscape}body{font:9pt/1.5 AppleGothic,sans-serif;color:#222;margin:0}h1,h2{font-weight:400;color:#1f4e79;margin:0 0 6px}h1{font-size:16pt}h2{font-size:12pt}.q h2+ul{margin:0}section{break-before:page}pre{font:6.7pt/1.42 Monaco,monospace;background:#f7f8fa;border:1px solid #d5d9df;padding:8px;margin:0;white-space:pre-wrap;overflow-wrap:anywhere}table{border-collapse:collapse;width:100%;table-layout:fixed;margin-bottom:12px}td,th{border:1px solid #c9ced6;padding:4px 6px;text-align:left;vertical-align:top}th{background:#edf0f4}img{display:block;height:150mm;margin:4px auto 0;border:1px solid #ccc}p{margin:0}li{margin:3px 0}'''
open('dashboard_stage0.html','w').write(f'<!doctype html><html lang="ko"><meta charset="utf-8"><title>관리자 대시보드 고도화 0단계</title><style>{css}</style><h1>관리자 대시보드 고도화 0단계: 화면 그림과 태그 트리</h1><p>2026-12-25 · 29번 · <b>승인 전 초안</b> · 코드는 쓰지 않음 · 그림의 값은 모두 예시 · 크게 보기: stats_mock.png</p><img src="stats_mock.png"><section class="q"><h2>사용자가 정할 것 {len(Q)}개</h2><table><tr><th style="width:5%">번호</th><th style="width:19%">무엇을 정하나</th><th style="width:17%">A</th><th style="width:17%">B</th><th>추천과 예시</th></tr>{rows}</table><h2>그리면서 찾은 것</h2><ul>{"".join(f"<li>{x}</li>" for x in F)}</ul></section>{"".join(out)}</html>')
