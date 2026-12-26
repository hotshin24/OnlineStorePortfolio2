# 0단계 문서: python3 build.py → dashboard_stage0.html → wkpdf.swift
import html,re
t=open('trees.txt').read(); out=[]
for b in re.split(r'^## ',t,flags=re.M)[1:]:
    h,x=b.split('\n',1); out.append(f'<section><h2>{html.escape(h)}</h2><pre>{html.escape(x.strip().strip("`").strip(chr(10)))}</pre></section>')
Q=[('AI관제-1. 실행 상세의 막대 모양','회의실에서 펼친 것과 같게. 색은 에이전트, 모양은 하는 일(AI는 꽉 찬 막대, DB 조회는 줄무늬와 ▼), 함께 돈 구간에 점무늬','지금대로. AI는 모두 파랑, DB 조회는 모두 초록','<b>추천 A.</b> 회의실에서 주황이던 매출 분석이 관제에서도 주황이라 같은 에이전트임을 바로 압니다. 이미 승인하신 관제-1 A의 부품을 그대로 써 두 화면이 어긋나지 않습니다. B는 매출 분석이 회의실에서는 주황, 관제에서는 파랑으로 보입니다.'),
('AI관제-2. 현황 첫 화면에 함께 돈 막대를 둘지','둠. 도는 회의가 있으면 그것을, 없으면 가장 최근의 회의를 에이전트마다 한 줄로','두지 않음. 목록에서 실행을 눌러 상세로 가야 보임','<b>추천 A.</b> 가장 보여 줄 것이 첫 화면에 있습니다. 예: 회의를 시작하고 관제를 열면 네 줄이 함께 자라는 것이 바로 보입니다. 이미 있는 조회를 한 번 더 부르고, 끝난 회의는 다시 묻지 않습니다.'),
('AI관제-3. 에이전트의 이름','회의실의 이름으로 맞춤(가격 심사, 매출 분석, 재고·운영, 시스템 검증 에이전트)','지금대로 다르게(관제는 가격 결재, 매출 분석, 운영 도우미, 매일 검증 해설)','<b>추천 A.</b> 같은 것이 화면마다 다르게 불립니다. 예: 회의실의 "재고·운영 에이전트"가 관제에서는 "운영 도우미"입니다. 회의가 아닌 실행(사이즈, 상품 찾기)은 지금 이름 그대로입니다. 사용량 화면의 이름은 28일 뒤에 맞춥니다.')]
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
open('dashboard_stage0.html','w').write(f'<!doctype html><html lang="ko"><meta charset="utf-8"><title>관리자 대시보드 고도화 0단계</title><style>{css}</style><h1>관리자 대시보드 고도화 0단계: AI 관제의 화면 그림과 태그 트리</h1><p>2026-12-26 · 29번 · <b>승인 전 초안</b> · 코드는 쓰지 않음 · 그림의 값은 모두 예시 · 크게 보기: aiops_mock.png, stats_mock.png · 경영 통계와 재고·물류는 뒤쪽 (정할 것은 이미 정함)</p><div class="im"><img src="aiops_mock.png"></div><section class="q"><h2>사용자가 정할 것 {len(Q)}개</h2><table><tr><th style="width:5%">번호</th><th style="width:19%">무엇을 정하나</th><th style="width:17%">A</th><th style="width:17%">B</th><th>추천과 예시</th></tr>{rows}</table></section>{"".join(out[:3])}<section><h2>경영 통계의 그림 (대시보드-2, 대시보드-3 A에 맞춰 고침)</h2><img src="stats_mock.png"></section>{"".join(out[3:])}<section class="q"><h2>그리면서 찾은 것 (경영 통계, 재고·물류)</h2><ul>{"".join(f"<li>{x}</li>" for x in F)}</ul></section></html>')
