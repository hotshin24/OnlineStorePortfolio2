# 화면 자동 테스트(Playwright) 1~5단계 정리 문서 (2026-12-19 사용자 지시 "화면 테스트 1~5단계 진행한거 문서로 남겨놔. … 구현 폴더에 저장해놔. pdf로 만들고.")
# 테스트 목록·개수는 `npx playwright test --list`(frontend/e2e)에서 읽고, 단계·결과·찾은 문제는 아래 표에 손으로 적는다(CLAUDE.md 1~5단계 줄과 같은 내용).
# 사용: python3 tools/pdfgen/impl/e2e_report.py <출력.html>
#       swift tools/pdfgen/util/wkpdf.swift <출력.html 절대 경로> <출력.pdf 절대 경로> portrait 14 14 → docs/pdf/구현/화면테스트_1-5단계_정리.pdf에 복사 (상대 경로면 WebKit이 파일을 쓰지 못함)
import html, os, re, subprocess, sys
from collections import OrderedDict

H = os.path.dirname(os.path.abspath(__file__))
E2E = os.path.normpath(os.path.join(H, '..', '..', '..', 'frontend', 'e2e'))
e = html.escape

# 파일 → (화면 묶음, 단계)
FILES = OrderedDict([
    ('customer/browse.spec.ts', ('고객: 둘러보기 (메인·목록·상세·카드 담기·정적 쪽·404)', 1)),
    ('customer/auth.spec.ts', ('고객: 가입·로그인·계정 찾기', 1)),
    ('customer/shop.spec.ts', ('고객: 장바구니·체크아웃·결제', 1)),
    ('customer/account.spec.ts', ('고객: 내 계정 (정보·수신 동의·주문·취소·구매 확정·탈퇴)', 1)),
    ('admin/orders.spec.ts', ('관리자: 주문', 2)),
    ('admin/payments.spec.ts', ('관리자: 결제·환불·예외 처리함', 2)),
    ('admin/shipments.spec.ts', ('관리자: 출고·배송', 2)),
    ('admin/stocks.spec.ts', ('관리자: 재고·창고 이동·세트·기초 재고·등급 기준', 3)),
    ('admin/warehouses.spec.ts', ('관리자: 창고·로케이션', 3)),
    ('admin/products.spec.ts', ('관리자: 상품 등록·검수', 4)),
    ('admin/prices.spec.ts', ('관리자: 가격 변경 요청·결재', 4)),
    ('admin/masters.spec.ts', ('관리자: 상품 마스터', 4)),
    ('admin/members.spec.ts', ('관리자: 회원', 5)),
    ('admin/settings.spec.ts', ('관리자: 운영 설정 (정책값·영업일 달력·외부 업체)', 5)),
    ('admin/batches.spec.ts', ('관리자: 배치·알림', 5)),
    ('admin/accounts.spec.ts', ('관리자: 관리자 계정·역할', 5)),
    ('admin/audit.spec.ts', ('관리자: 감사 기록', 5)),
    ('admin/stats.spec.ts', ('관리자: 통계', 5)),
])

# 단계: (번호, 범위, 커밋, 전체 실행 결과)
STAGES = [
    (1, '기반(테스트 DB·백엔드·두 앱을 띄우는 장치, CI) + 고객 화면 전부', '2fed0fc0, 2784fa16, 0dfb94a9',
     'CI 첫 실행이 실패해 3가지를 고친 뒤 CI 155 통과 · 1 흔들림'),
    (2, '관리자 주문·결제·출고', '2bbefc55, 5a0174f1', '전체 197/198 → 환불 쪽 WebKit 흔들림을 고친 뒤 통과'),
    (3, '관리자 재고·창고', '9db27640', '새 DB 전체 223 통과 · 2 건너뜀 (11.5분)'),
    (4, '관리자 상품·가격·상품 마스터', '555bc6f4', '새 DB 전체 265 통과 · 2 건너뜀 (12.0분)'),
    (5, '관리자 회원·운영 설정·배치·알림·계정·역할·감사 기록·통계', '34e8bd1c',
     '새 DB 전체 321 통과 · 2 건너뜀 · 1 실패(고객 로그인 WebKit, 고친 뒤 그 묶음 3번 반복 45 통과)'),
]

# 테스트가 찾은 앱 문제 (고쳤는지)
FOUND = [
    ('WebKit은 http://127.0.0.1의 Secure 쿠키를 받지 않아 회원 로그인이 모두 실패', '설정 shop.member.cookie-secure를 두고 테스트 환경만 끔 (1단계에서 고침)'),
    ('다른 계정이 넣은 재판매 의심 자동 보류(IM-851)에 테스트 주문이 걸림: 모든 주문이 같은 배송지였음', '테스트 주문마다 상세 주소를 다르게 (1단계 CI에서 찾아 고침)'),
    ('같은 SKU만 사면 이천 재고가 떨어져 "재고 입고 대기"가 되고 작업 지시가 막힘', '테스트 주문 SKU를 섞어 고름 (3단계에서 고침)'),
    ('관리자 반품 확인 창의 고객센터 접수 일시가 분 단위라, 배송 완료와 같은 분이면 저장되지 않음', '앱은 고치지 않음, 테스트가 다음 분까지 기다림'),
    ('재고 등급 기준 발행의 요청 관리자 목록에 등급 기준 작성 권한이 없는 관리자도 나옴 (서버가 거절)', '앱은 고치지 않음'),
    ('데모 PG 라우팅이 카드·카카오페이뿐이라 결제 창의 다른 간편결제 4개가 실패', '다른 계정이 데모 생성기에 라우팅을 더해 고침 (IM-880)'),
]

# 테스트 쪽 흔들림을 고친 것
FLAKY = [
    '로그인 폼에 하이드레이션 전에 넣은 값이 지워져 빈 값이 가던 것 → 보내기 단추가 준비된 뒤 넣고 누름 (Firefox·WebKit)',
    '헤더 로그인 상태가 정해지기 전에 Sign in을 누르던 것 → 상태가 정해진 뒤 누름',
    '환불 요청 목록 행을 눌러도 상세로 안 넘어가던 것(WebKit) → 상세 주소가 될 때까지 다시 누름',
    '없는 드롭다운 선택지를 시험 시간 끝까지 기다리던 것 → 동작 하나 15초 제한, 보이는 글자로 고름',
    '로그인 뒤 돌아가는 이동과 /account 이동이 겹치던 것(WebKit) → 내 계정 쪽이 보일 때까지 다시 이동',
]


def listing():
    out = subprocess.run(['npx', 'playwright', 'test', '--list'], cwd=E2E, capture_output=True, text=True, check=True).stdout
    tests = OrderedDict()   # 파일 → 제목 목록 (처음 나온 순서)
    projects = OrderedDict()
    for line in out.splitlines():
        m = re.match(r'\s*\[([^\]]+)\] › (\S+):\d+:\d+ › (.+)$', line)
        if not m:
            continue
        proj, f, title = m.groups()
        projects[proj] = projects.get(proj, 0) + 1
        t = tests.setdefault(f, [])
        if title not in t:
            t.append(title)
    total = int(re.search(r'Total: (\d+) tests', out).group(1))
    return tests, projects, total


def main(out_html):
    tests, projects, total = listing()
    assert set(tests) == set(FILES), f'파일 목록이 다름: {set(tests) ^ set(FILES)}'
    runs = lambda f: 6 if f.startswith('customer/') else 3
    per_stage = OrderedDict((s[0], [0, 0]) for s in STAGES)
    for f, (_, st) in FILES.items():
        per_stage[st][0] += len(tests[f])
        per_stage[st][1] += len(tests[f]) * runs(f)
    assert sum(v[1] for v in per_stage.values()) == total, (per_stage, total)
    n_tests = sum(len(v) for v in tests.values())

    stage_rows = ''.join(
        f'<tr><td class="c">{n}</td><td>{e(scope)}</td><td class="r">{per_stage[n][0]}</td><td class="r">{per_stage[n][1]}</td>'
        f'<td class="mono">{e(c)}</td><td>{e(r)}</td></tr>' for n, scope, c, r in STAGES)
    file_blocks = ''
    for f, (name, st) in FILES.items():
        items = ''.join(f'<li>{e(t)}</li>' for t in tests[f])
        file_blocks += (f'<div class="blk"><h3>{e(name)} <span class="tag">{st}단계 · {len(tests[f])}개 × {runs(f)}번</span></h3>'
                        f'<p class="path">frontend/e2e/tests/{e(f)}</p><ol>{items}</ol></div>')
    proj_rows = ''.join(f'<tr><td class="mono">{e(p)}</td><td class="r">{c}</td></tr>' for p, c in projects.items())
    found = ''.join(f'<tr><td>{e(a)}</td><td>{e(b)}</td></tr>' for a, b in FOUND)
    flaky = ''.join(f'<li>{e(x)}</li>' for x in FLAKY)

    doc = f'''<!doctype html><html lang="ko"><head><meta charset="utf-8"><title>화면 자동 테스트 1~5단계 정리</title><style>
body{{font-family:"AppleGothic",sans-serif;font-size:11.5px;line-height:1.6;color:#222;margin:0}}
h1{{font-size:21px;font-weight:normal;margin:0 0 4px}} h2{{font-size:15px;font-weight:normal;border-bottom:2px solid #333;padding-bottom:3px;margin:22px 0 8px}}
h3{{font-size:12.5px;font-weight:normal;margin:10px 0 2px}} .meta{{color:#666;margin-bottom:12px}}
table{{border-collapse:collapse;width:100%;margin:4px 0 8px}} th,td{{border:1px solid #bbb;padding:4px 6px;vertical-align:top;text-align:left}}
th{{background:#eee;font-weight:normal}} td.r{{text-align:right;white-space:nowrap}} td.c{{text-align:center}}
.mono,.path{{font-family:"Monaco",monospace;font-size:10px}} .path{{color:#666;margin:0 0 2px}}
.box{{border:1px solid #333;padding:8px 10px;margin:6px 0 10px;background:#f7f7f7}} .tag{{color:#666;font-size:10.5px}}
ol{{margin:2px 0 6px;padding-left:22px}} ul{{margin:2px 0 6px;padding-left:20px}} .blk{{break-inside:avoid}}
</style></head><body>
<h1>화면 자동 테스트 1~5단계 정리</h1>
<div class="meta">MONOWAVE · 구현 결정 IM-840~IM-849, IM-881 · hotshin24 계정 · 2026-12-19 · 테스트 목록은 frontend/e2e에서 자동으로 읽음</div>

<div class="box"><b>한 줄 요약.</b> 고객 앱과 관리자 앱을 실제 브라우저(Chromium·Firefox·WebKit)로 띄워 사람이 누르듯 눌러 보는 테스트 {n_tests}개를 만들었다.
고객 화면은 PC·모바일 두 폭이라 6번씩, 관리자 화면은 3번씩 돌아 한 번 실행하면 <b>{total}번</b> 확인한다(새 테스트 DB에서 약 12분).
화면을 새로 만든 것이 아니라, 이미 만든 화면이 백엔드와 함께 제대로 동작하는지 확인하는 검사를 만든 것이다.</div>

<h2>1. 왜 하나</h2>
<ul>
<li>화면을 만든 날 동작했다고 계속 동작하는 것이 아니다. 계정 7개가 매일 백엔드·화면·DB를 고쳐 푸시하고, 고친 사람은 자기 기능만 본다.</li>
<li>같은 테스트를 코드가 바뀔 때마다 다시 돌려 예전에 되던 화면이 아직 되는지 확인한다(안전망). 실제로 1단계 직후 다른 계정의 재판매 의심 자동 보류 때문에 주문이 막힌 것을 이 테스트가 잡았다.</li>
<li>GitHub CI가 backend/·frontend/·db/가 바뀐 main 푸시마다 자동으로 돌린다(IM-881 B). 문서만 바꾼 푸시는 건너뛴다. 푸시한 뒤 기다릴 필요는 없고, 실패하면 hotshin24 메일로 알림이 온다(GitHub 알림 설정이 켜져 있을 때). 커밋하는 계정은 커밋 전에 앞 CI 결과를 확인한다(CLAUDE.md 규칙).</li>
</ul>

<h2>2. 단계별 진행</h2>
<table><tr><th style="width:5%">단계</th><th>범위</th><th style="width:7%">테스트</th><th style="width:7%">실행 수</th><th style="width:17%">커밋</th><th style="width:30%">전체 실행 결과</th></tr>{stage_rows}</table>
<p>나눈 방식은 IM-846 A(단계로 나눠 하기). "건너뜀 2개"는 한 번만 쓸 수 있는 데모 사례(예: 데모 예외 처리, 등급 기준 발행)를 같은 DB에서 다시 돌릴 때 건너뛰는 것으로 정상이다.</p>

<h2>3. 어떻게 도나</h2>
<table>
<tr><th style="width:22%">항목</th><th>내용</th></tr>
<tr><td>도구</td><td>Playwright 1.66.1, 패키지 frontend/e2e (IM-840 A)</td></tr>
<tr><td>테스트 DB</td><td>새 MySQL 8.4 컨테이너 shop-e2e(포트 3317)에 Flyway → 데모 데이터(demoSeed → demoOrders → demoProducts). 로컬 데모 DB(3306)는 건드리지 않음 (IM-841 A)</td></tr>
<tr><td>백엔드·앱</td><td>백엔드 8189(정기 배치 끔), 고객 앱 3189·관리자 앱 5189를 운영 빌드로 띄움. 로컬 개발 서버(8089·3001·5173)와 겹치지 않음</td></tr>
<tr><td>브라우저·화면 폭</td><td>Chromium·Firefox·WebKit 모두, 모든 테스트를 세 브라우저에서. 고객은 PC 1280px와 모바일 390px, 관리자는 1280px (IM-843 B, IM-847 B)</td></tr>
<tr><td>테스트 데이터</td><td>테스트마다 회원·주문을 API로 새로 만듦(IM-849 A). 세 브라우저가 같은 행을 고치지 않게 재고 행·스타일·정책 키·날짜를 브라우저마다 다르게 고름. 바꾼 값은 끝에 되돌림</td></tr>
<tr><td>관리자 로그인</td><td>2차 인증 다시 보내기가 60초 간격이라 최고 관리자(admin.root)와 MD(김하늘, md.kim) 세션을 처음에 한 번 만들어 저장. 요청자 ≠ 승인자인 처리(검수·가격 결재·컬러 승인)는 김하늘이 요청하고 최고 관리자가 화면에서 결정</td></tr>
<tr><td>외부 업체</td><td>카카오 우편번호 스크립트는 가짜로 바꿈(IM-844 A). 본인인증·결제(PG)·문자·택배는 백엔드의 가짜 업체</td></tr>
<tr><td>CI</td><td>.github/workflows/e2e.yml, 제한 120분, 같은 브랜치에 새 푸시가 오면 앞 실행 취소 (IM-845 B, IM-881 B)</td></tr>
</table>
<h3>프로젝트별 실행 수</h3>
<table style="width:55%"><tr><th>프로젝트</th><th>실행 수</th></tr>{proj_rows}<tr><td>합계</td><td class="r">{total}</td></tr></table>

<h2>4. 테스트 목록 ({n_tests}개)</h2>
{file_blocks}

<h2>5. 테스트가 찾은 문제</h2>
<table><tr><th style="width:55%">문제</th><th>처리</th></tr>{found}</table>
<h3>테스트 쪽 흔들림을 고친 것</h3>
<ul>{flaky}</ul>

<h2>6. 돌리는 방법</h2>
<table>
<tr><th style="width:30%">하고 싶은 것</th><th>명령 (frontend/e2e에서)</th></tr>
<tr><td>처음 한 번 설치</td><td class="mono">npm ci &amp;&amp; npx playwright install chromium firefox webkit</td></tr>
<tr><td>한 번에 전부 (준비 → 테스트 → 정리)</td><td class="mono">npm run e2e</td></tr>
<tr><td>나눠서</td><td class="mono">npm run db:up → . scripts/env.sh &amp;&amp; npx playwright test --project=admin-chromium → npm run db:down</td></tr>
<tr><td>결과 보고서 (로컬)</td><td class="mono">npx playwright show-report $TMPDIR/monowave-e2e/report</td></tr>
<tr><td>CI 결과 보기</td><td class="mono">gh run list --workflow e2e.yml --limit 5</td></tr>
</table>
<p>자세한 주의 사항은 frontend/e2e/README.md에 있다.</p>
</body></html>'''
    open(out_html, 'w', encoding='utf-8').write(doc)
    print(f'테스트 {n_tests}개, 실행 {total}번, 단계별 {dict(per_stage)}')


if __name__ == '__main__':
    main(sys.argv[1])
