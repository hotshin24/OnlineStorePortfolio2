"""운영 API 목록 PDF: 백엔드 컨트롤러를 읽어 한 문서로.

python3 tools/pdfgen/api/gen.py <출력.html>  → swift tools/pdfgen/util/wkpdf.swift <html> <pdf> landscape 10 10
경로·권한·접속 기록·인자는 코드에서 읽고, 설명은 코드 주석(첫 문장) 또는 desc.py.
"""
import html, os, re, sys, datetime
sys.path.insert(0, os.path.dirname(__file__))
from parse import parse, ROOT
from desc import D, AUTH, AUTH_MORE, TEST_ONLY, AI_SWITCH, AI_RECORD

SRC = {}
for d, _, fs in os.walk(ROOT):
    for f in fs:
        if f.endswith('.java'):
            SRC[f[:-5]] = open(os.path.join(d, f), encoding='utf-8').read()
ALL = '\n'.join(SRC.values())

# 구역: (제목, 설명, 경로 판정)
SECTIONS = [
    ('A', '고객 · 회원 가입·로그인·계정 찾기', '로그인 없이 부르는 회원 API', lambda p: p.startswith(('/api/members/social', '/api/members/signup', '/api/members/login', '/api/members/token', '/api/members/account', '/api/members/identity'))),
    ('A', '고객 · 내 정보·수신 동의·탈퇴', '회원 액세스 토큰 필요', lambda p: p.startswith('/api/members/me')),
    ('A', '고객 · 상품·분류', '로그인 없이 부름, 머리글 X-Sales-Channel', lambda p: p.startswith(('/api/products', '/api/categories'))),
    ('A', '고객 · 주문·결제·구매 확정', '회원 액세스 토큰 필요', lambda p: p.startswith(('/api/members/orders', '/api/members/payments'))),
    ('A', '고객 · AI 도우미', '회원 액세스 토큰 필요 (기기 번호가 없는 옛 토큰은 다시 로그인). ' + AI_SWITCH + ' ' + AI_RECORD, lambda p: p.startswith('/api/members/ai')),
    ('A', '고객 · 비회원 주문 조회', '로그인 없이 부름 (주문번호·우편번호·이메일, IM-954 A)', lambda p: p.startswith('/api/orders/lookup')),
    ('A', '외부 연동 · PG 웹훅', '인증 없음, PG가 부름', lambda p: p.startswith('/api/pg')),
    ('B', '관리자 · 로그인·2차 인증', '세션 쿠키 + CSRF 머리글 X-CSRF-Token', lambda p: p.startswith('/api/admin/auth') or p == '/api/admin/me'),
    ('B', '관리자 · 홈·대시보드·통계', '', lambda p: p.startswith(('/api/admin/stats', '/api/admin/home', '/api/admin/dashboards'))),
    ('B', '관리자 · 주문', '', lambda p: p.startswith(('/api/admin/orders', '/api/admin/order-items', '/api/admin/returns'))),
    ('B', '관리자 · 결제·환불', '', lambda p: p.startswith(('/api/admin/payment', '/api/admin/refund'))),
    ('B', '관리자 · PG 설정', '라우팅·카드사 계약·코드 대응, 운영 검토 웹훅', lambda p: p.startswith(('/api/admin/pg-settings', '/api/admin/pg-webhooks'))),
    ('B', '관리자 · 출고·배송', '', lambda p: p.startswith(('/api/admin/shipment', '/api/admin/waybills'))),
    ('B', '관리자 · 재고·창고 이동·세트', '', lambda p: p.startswith(('/api/admin/stocks', '/api/admin/stock-exceptions', '/api/admin/stock-defects', '/api/admin/stock-reconciliation', '/api/admin/stock-transfers', '/api/admin/opening-stocks'))),
    ('B', '관리자 · 재고 등급 기준', '', lambda p: p.startswith('/api/admin/stock-grade')),
    ('B', '관리자 · 상품 등록·검수·판매 상태', '', lambda p: p.startswith(('/api/admin/styles', '/api/admin/style-', '/api/admin/skus')) and not p.endswith('/prices')),
    ('B', '관리자 · 가격 변경 요청·결재', '', lambda p: p.startswith(('/api/admin/price', )) or p.endswith('/prices')),
    ('B', '관리자 · 상품 마스터', '브랜드·시즌·관리 분류·컬러', lambda p: p.startswith('/api/admin/product-masters')),
    ('B', '관리자 · 회원', '', lambda p: p.startswith('/api/admin/members')),
    ('B', '관리자 · 창고·로케이션', '', lambda p: p.startswith(('/api/admin/warehouses', '/api/admin/locations'))),
    ('B', '관리자 · 공통코드·정책값·영업일·외부 업체', '', lambda p: p.startswith(('/api/admin/codes', '/api/admin/business-calendar', '/api/admin/external-vendors'))),
    ('B', '관리자 · 배치', '', lambda p: p.startswith(('/api/admin/batch',))),
    ('B', '관리자 · 알림 템플릿·발송 조회', '', lambda p: p.startswith('/api/admin/notification')),
    ('B', '관리자 · 관리자 계정·역할·권한 점검', '', lambda p: p.startswith(('/api/admin/admin-users', '/api/admin/admin-roles', '/api/admin/admin-permissions', '/api/admin/permission-review'))),
    ('B', '관리자 · 감사 기록', '개인정보 접속 기록, 작업 로그, 데이터 변경 로그, 파기 결과 확인, 유출 대응', lambda p: p.startswith(('/api/admin/pii-access', '/api/admin/admin-action-logs', '/api/admin/data-change-logs', '/api/admin/audit', '/api/admin/pii-purge-review', '/api/admin/pii-breaches'))),
    ('B', '관리자 · AI 도우미·설정 버전·사용량', '권한은 도우미마다 다름. 메뉴 SYS_AI는 사용량과 시험 결과용. ' + AI_SWITCH + ' ' + AI_RECORD, lambda p: p.startswith('/api/admin/ai') and '/test-runs' not in p and not p.endswith(('/customers', '/steps'))),
    ('B', '관리자 · 가상 고객 시험', '시작과 다음 행동은 SHOP_AI_VIRTUAL_CUSTOMER_DB에 시험 DB의 주소:포트를 적고 AI도 켠 서버에서만 되고, 아니면 404. 운영 프로필이거나 DB가 다르거나 실제 외부 업체가 켜져 있으면 앱이 뜨지 않음. 목록과 이력은 읽기만 하며 판정은 SHOP_AI_TEST_RECORDS_DIR의 기록에서 읽음. 접속 기록 없음.', lambda p: p.startswith('/api/admin/ai')),
    ('B', '관리자 · 관제센터', '읽기만 하고 고치는 API는 없음. 메뉴 권한에 더해 최고 관리자 역할까지 확인. 숫자와 코드만 나가 열람 사유와 접속 기록이 없음. 미리 잰 시험 결과는 SHOP_OPS_RESULTS_DIR로 폴더를 정한 서버에서만 나오고 기본은 꺼짐.', lambda p: p.startswith('/api/admin/ops')),
]
PUBLIC = ('/api/members/social', '/api/orders/lookup', '/api/members/identity-verifications', '/api/members/signup', '/api/members/login', '/api/members/token', '/api/members/account')
PII = {'BULK_VIEW': '대량 조회', 'VIEW': '조회', 'UNMASK': '가림 해제', 'DOWNLOAD': '다운로드', 'UPDATE': '수정'}


def _record(src, t):
    m = re.search(r'record\s+' + t + r'\s*\(', src)
    if not m:
        return None
    i, depth = m.end(), 1
    j = i
    while depth and j < len(src):
        depth += {'(': 1, ')': -1}.get(src[j], 0)
        j += 1
    body = re.sub(r'@\w+(\([^()]*(\([^()]*\))*[^()]*\))?', '', src[i:j - 1])
    body = re.sub(r'<[^<>]*(<[^<>]*>)*[^<>]*>', '', body)
    return [x.split()[-1] for x in body.split(',') if x.split()]


def fields(typ, cls):
    """본문 레코드 칸: 같은 컨트롤러 파일 → 한정 이름의 바깥 클래스 파일 → 그 이름이 한 곳에만 있을 때"""
    parts = typ.split('<')[0].split('.')
    t = parts[-1]
    f = _record(SRC.get(cls, ''), t)
    if f is None and len(parts) > 1:
        f = _record(SRC.get(parts[-2], ''), t)
    if f is None and t in SRC:
        f = _record(SRC[t], t)
    if f is None:
        hits = [k for k, v in SRC.items() if re.search(r'record\s+' + t + r'\s*\(', v)]
        if len(hits) == 1:
            f = _record(SRC[hits[0]], t)
    return f


def auth(x):
    p = x['path']
    k = x['method'] + ' ' + p
    if k in AUTH:
        return AUTH[k]
    if p.startswith('/api/pg') or p.startswith(('/api/products', '/api/categories')):
        return '공개'
    if p.startswith('/api/members'):
        return '공개' if p.startswith(PUBLIC) else '회원'
    if p == '/api/admin/auth/login':
        return '공개'
    if p.startswith('/api/admin/auth/mfa'):
        return '2차 인증 전 세션'
    if p in ('/api/admin/auth/password', '/api/admin/me'):
        return '관리자 세션'
    if x['perm']:
        return '권한 ' + x['perm'][0] + ' · ' + x['perm'][1] + AUTH_MORE.get(k, '')
    return '관리자 세션'


COOKIE = {'/api/members/account/find-email': 'SHOP_IDV', '/api/members/account/unlock': 'SHOP_IDV',
          '/api/members/account/password-reset/identity': 'SHOP_IDV', '/api/members/me/identity-update': 'SHOP_IDV',
          '/api/members/signup': 'SHOP_JOIN', '/api/members/signup/identity': 'SHOP_JOIN',
          '/api/members/token/refresh': 'SHOP_RT (웹)', '/api/members/token/logout': 'SHOP_RT (웹)'}


def inputs(x):
    out = []
    if x['path'] in COOKIE:
        out.append('쿠키 ' + COOKIE[x['path']])
    for kind, nm, typ, req in x['params']:
        if kind == 'PathVariable':
            continue
        if kind == 'RequestHeader':
            out.append('머리글 ' + nm + ('' if req else ' (선택)'))
        elif kind == 'RequestParam':
            out.append(nm + ('' if req else '?'))
        elif kind in ('RequestPart',):
            out.append('파일 ' + nm)
        elif kind == 'RequestBody':
            f = fields(typ, x['cls']) if 'Map' not in typ else None
            if f:
                out.append('본문 {' + ', '.join(f) + '}' + ('' if req else ' (선택)'))
            else:
                out.append('본문 JSON')
    q = [o for o in out if not o.startswith(('머리글', '본문', '파일', '쿠키'))]
    rest = [o for o in out if o.startswith(('머리글', '본문', '파일', '쿠키'))]
    s = []
    if q:
        s.append('조회 ' + ', '.join(q))
    s += rest
    return s


def desc(x):
    k = x['method'] + ' ' + x['path']
    if k in D:
        return D[k]
    d = re.sub(r'\{@\w+ ([^}]*)\}', r'\1', x['doc'])
    d = re.sub(r'</?\w+[^>]*>', '', d)
    return d


def esc(s):
    return html.escape(s)


def path_html(p):
    p = esc(p).replace('/', '/<wbr>')
    return re.sub(r'(\{\w+\})', r'<i>\1</i>', p)


def main(out):
    rows = parse()
    for x in rows:
        if 'Fake' in x['cls']:
            x['demo'] = True
    keys = {x['method'] + ' ' + x['path'] for x in rows}
    gone = [k for k in list(D) + list(AUTH) + list(AUTH_MORE) + list(TEST_ONLY) if k not in keys]
    assert not gone, ('코드에 없는 API의 설명', gone)
    empty = [x['method'] + ' ' + x['path'] for x in rows if not desc(x)]
    assert not empty, ('설명이 없는 API', empty)
    used = set()
    secs = []
    for grp, title, note, f in SECTIONS:
        items = [x for x in rows if id(x) not in used and f(x['path'])]
        for x in items:
            used.add(id(x))
        secs.append((grp, title, note, items))
    left = [x['method'] + ' ' + x['path'] for x in rows if id(x) not in used]
    assert not left, left
    total = len(rows)
    cust = sum(len(s[3]) for s in secs if s[0] == 'A')
    cnt = {}
    for x in rows:
        cnt[x['method']] = cnt.get(x['method'], 0) + 1
    today = datetime.date.today().isoformat()
    h = []
    h.append('<!DOCTYPE html><html lang="ko"><head><meta charset="utf-8"><style>')
    h.append('''body{font-family:AppleGothic;font-size:8.5pt;color:#222;margin:0}
h1{font-size:18pt;font-weight:normal;margin:0 0 4px}h2{font-size:12pt;font-weight:normal;margin:14px 0 4px;border-bottom:2px solid #333;padding-bottom:2px}
.sub{color:#555;margin:0 0 8px}.note{color:#666;font-size:8pt;margin:0 0 4px}
table{border-collapse:collapse;width:100%;table-layout:fixed}th,td{border:1px solid #bbb;padding:3px 4px;vertical-align:top;text-align:left;overflow-wrap:anywhere}
th{background:#eee;font-weight:normal}tr{break-inside:avoid}
code,.p{font-family:Monaco;font-size:7.5pt}.m{font-family:Monaco;font-size:7.5pt;text-align:center}
.GET{color:#0a6}.POST{color:#06c}.PUT{color:#a60}.PATCH{color:#a60}.DELETE{color:#c33}
.box{border:1px solid #999;padding:6px 10px;margin:8px 0;background:#fafafa}.box li{margin:2px 0}
.demo{background:#fff4e0}.toc td{border:none;padding:1px 6px}.sec{break-inside:avoid}
.k{color:#777}''')
    h.append('</style></head><body>')
    h.append('<h1>운영 API 목록</h1>')
    h.append(f'<p class="sub">자체 브랜드 패션 온라인몰 백엔드(Spring Boot) · 기준일 {today} · 컨트롤러 {len(set(x["cls"] for x in rows))}개, API {total}개 '
             f'(고객·외부 {cust}, 관리자 {total - cust}) · GET {cnt.get("GET",0)}, POST {cnt.get("POST",0)}, PUT {cnt.get("PUT",0)}, PATCH {cnt.get("PATCH",0)}, DELETE {cnt.get("DELETE",0)}</p>')
    h.append('''<div class="box"><b>읽는 법</b><ul>
<li><b>인증</b>: 공개 = 로그인 없음 / 회원 = 회원 액세스 토큰(Authorization: Bearer, 웹은 리프레시 토큰을 쿠키 SHOP_RT로) / 관리자 = 세션 쿠키 SHOP_ADMIN_SESSION, GET이 아닌 요청은 머리글 X-CSRF-Token(쿠키 SHOP_ADMIN_CSRF 값).</li>
<li><b>권한</b>: 관리자 API는 (메뉴, 동작) 권한이 있어야 하고 없으면 403. 동작은 READ 조회, WRITE 변경, APPROVE 승인·결재, EXPORT 엑셀, PII_UNMASK 가림 해제, DOWNLOAD 개인정보 다운로드. 창고·브랜드 담당 범위는 서비스가 다시 확인한다.</li>
<li><b>접속 기록</b>: 개인정보를 보여 주는 관리자 API는 부를 때마다 개인정보 접속 기록 1행을 남긴다(대량 조회·조회·가림 해제·다운로드). 사유 고정이 아니면 머리글 X-Access-Reason(기타면 X-Access-Reason-Desc)이 필수다.</li>
<li><b>고객 API 공통</b>: 머리글 X-Sales-Channel(PC, MOBILE_WEB, APP). 주문·결제 생성은 머리글 Idempotency-Key로 같은 요청을 한 번만 처리한다.</li>
<li><b>오류 응답</b>: Problem Details(JSON) + code. 행 버전 충돌·중복 409, 제약 위반 422, 입력 오류 400, JSON 본문이 1MB(PG 웹훅은 256KB)를 넘으면 413.</li>
<li><b>입력</b> 칸: 조회 = 쿼리 문자열(? = 선택), 본문 {…} = JSON 본문의 칸 이름. 경로의 <i>{…}</i>는 경로 변수. 주황 줄은 데모 전용(가짜 업체일 때만 켜짐)이거나 시험 환경 전용.</li>
<li>경로·메서드·권한·접속 기록·입력은 컨트롤러 코드에서 그대로 읽었고, 설명은 코드 주석 또는 이 문서용으로 쓴 한 줄이다.</li></ul></div>''')
    h.append('<table class="toc"><tr><td valign="top"><b>고객 · 외부</b><br>')
    for i, (g, t, n, it) in enumerate(secs):
        if g == 'B' and secs[i - 1][0] == 'A':
            h.append('</td><td valign="top"><b>관리자</b><br>')
        h.append(f'{i + 1}. {esc(t.split(" · ")[1])} <span class="k">({len(it)})</span><br>')
    h.append('</td></tr></table>')
    no = 0
    for i, (g, t, n, items) in enumerate(secs):
        h.append(f'<h2>{i + 1}. {esc(t)} <span class="k">({len(items)}개)</span></h2>')
        if n:
            h.append(f'<p class="note">{esc(n)}</p>')
        h.append('<table><colgroup><col style="width:3.5%"><col style="width:5%"><col style="width:24%"><col style="width:35.5%"><col style="width:17%"><col style="width:15%"></colgroup>'
                 '<tr><th>#</th><th>메서드</th><th>경로</th><th>설명</th><th>입력</th><th>인증·권한 / 접속 기록</th></tr>')
        for x in items:
            no += 1
            a = auth(x)
            if x['pii']:
                t2 = re.search(r'type\s*=\s*"(\w+)"', x['pii']).group(1)
                fx = 'fixedReason' in x['pii']
                a += '<br>접속 기록 ' + PII[t2] + (' (사유 고정)' if fx else ' (사유 머리글 필수)')
            cls = ' class="demo"' if x.get('demo') or x['method'] + ' ' + x['path'] in TEST_ONLY else ''
            d = esc(desc(x))
            if x.get('demo') and not d.startswith('[데모'):
                d = '[데모 전용] ' + d
            inp = '<br>'.join(esc(s) for s in inputs(x)) or '<span class="k">없음</span>'
            h.append(f'<tr{cls}><td>{no}</td><td class="m {x["method"]}">{x["method"]}</td><td class="p">{path_html(x["path"])}</td>'
                     f'<td>{d}</td><td class="p">{inp}</td><td>{a}</td></tr>')
        h.append('</table>')
    h.append('</body></html>')
    open(out, 'w', encoding='utf-8').write('\n'.join(h))
    print('API', total, '구역', len(secs))


if __name__ == '__main__':
    main(sys.argv[1])
