# 관리자 확장 화면 시안 (22번, 사용자 확인 전). 실제 관리자 앱의 토큰과 CSS Module을 그대로 읽어 정적인 그림을 만든다. 앱 코드가 아니고 값은 모두 지어낸 예시다.
# python3 tools/pdfgen/screen/admin_draft/gen.py <작업 폴더>  → 화면마다 PNG, 끝에 draft.html (wkpdf.swift로 PDF)
import html, os, re, subprocess, sys
ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), '../../../..'))
UI = ROOT + '/frontend/admin/src/components/'
OUT = os.path.abspath(sys.argv[1]); os.makedirs(OUT, exist_ok=True)
MODS = {n: UI + 'ui/' + n + '.module.css' for n in ('Button', 'Form', 'Page', 'Table', 'LinkTabs', 'KpiGrid', 'Split', 'Dialog', 'AccessReasonBar', 'Select')}
MODS['AdminShell'] = UI + 'layout/AdminShell.module.css'
COMPOSED = {}

def load():
    css = open(ROOT + '/frontend/tokens.css').read()
    for m, path in MODS.items():
        s = re.sub(r'/\*.*?\*/', '', open(path).read(), flags=re.S)
        for sels, names, frm in re.findall(r'([^{}]+)\{[^{}]*?composes:\s*([\w\s-]+?)(?:\s+from\s+"([^"]+)")?;', s):
            src = os.path.basename(frm).split('.')[0] if frm else m
            for sel in re.findall(r'\.([\w-]+)', sels):
                COMPOSED.setdefault(m + '-' + sel, []).extend(src + '-' + n for n in names.split())
        s = re.sub(r'composes:[^;]+;', '', s)
        css += re.sub(r'\.([a-zA-Z][\w-]*)(?=[^{}]*\{)', lambda x: '.' + m + '-' + x.group(1), s)
    return css

CSS = load() + '''
*{box-sizing:border-box} body{margin:0;font-family:var(--font-sans-kr);font-size:var(--fs15);color:var(--c-text);background:var(--c-bg)}
button{font-family:inherit} a{color:var(--c-text)}
.photos{display:flex;gap:10px;flex-wrap:wrap;margin:0;padding:0;list-style:none}.photos li{width:150px;font-size:12px}
.ph{height:150px;background:#dfe2e6;display:flex;align-items:center;justify-content:center;color:#666;margin-bottom:5px}
.review{margin:0;font-size:14px;line-height:22px}.shot-dialog{position:static;display:flex;flex-direction:column;margin:30px auto}
.box{border:1px solid var(--c-line);padding:15px;margin-top:15px}.box h4,.box h3{margin:0 0 10px;font-size:14px;font-weight:500}
.stepbar{display:flex;gap:5px;margin:0;padding:0;list-style:none;font-size:13px}.stepbar li{flex:1;padding:10px;background:var(--c-surface-alt);color:var(--c-text-sub)}
.stepbar li.on{background:var(--c-text);color:#fff;font-weight:500}.scan{display:flex;gap:10px;align-items:flex-end;padding:15px 20px;background:var(--c-surface);margin-bottom:20px}
'''

def c(names):
    out = []
    def add(n):
        out.append(n)
        for x in COMPOSED.get(n, []): add(x)
    for n in names.split():
        if '-' in n: add(n)
        else: out.append(n)
    return ' class="' + ' '.join(dict.fromkeys(out)) + '"'
def t(tag, cls, *kids, **a):
    at = ''.join(' %s="%s"' % (k.rstrip('_').replace('_', '-'), v) for k, v in a.items())
    return '<%s%s%s>%s</%s>' % (tag, c(cls) if cls else '', at, ''.join(map(str, kids)), tag)
btn = lambda x, cls='Page-toolSmall', off=False: '<button%s%s>%s</button>' % (c(cls), ' disabled' if off else '', x)
badge = lambda x, strong=False: t('span', 'Table-badgeStrong' if strong else 'Table-badge', x)
sel = lambda lab, v, w=130: t('div', 'Form-field', '<span>%s</span>' % lab, t('div', 'Select-box', '<button%s>%s</button>' % (c('Select-button'), v), style='width:%dpx' % w))
inp = lambda lab, v='', w=150, ph='': t('label', 'Form-field', '<span>%s</span>' % lab, '<input%s value="%s" placeholder="%s" style="width:%s">' % (c('Form-control'), v, ph, w if isinstance(w, str) else '%dpx' % w))
area = lambda lab, v='': t('label', 'Form-field', '<span>%s</span>' % lab, '<textarea%s rows="3">%s</textarea>' % (c('Form-control'), v))
chk = lambda x, on=False, typ='checkbox': t('label', 'Form-check', '<input type="%s"%s>' % (typ, ' checked' if on else ''), '<span>%s</span>' % x)
small = lambda x: t('p', 'Form-small', x)
dl = lambda *p: t('dl', 'Table-dl', *['<dt>%s</dt><dd>%s</dd>' % x for x in p])
def table(heads, rows, num=()):
    th = ''.join('<th%s>%s</th>' % (c('Table-num') if i in num else '', h) for i, h in enumerate(heads))
    tr = ''.join('<tr>' + ''.join('<td%s>%s</td>' % (c('Table-num') if i in num else '', x) for i, x in enumerate(r)) + '</tr>' for r in rows)
    return t('div', 'Table-wrap', t('table', 'Table-table', '<thead><tr>%s</tr></thead><tbody>%s</tbody>' % (th, tr)))
def card(title, body, tools=''):
    return t('section', 'Page-card', t('div', 'Split-cardHead', '<h2>%s</h2>' % title, t('div', 'Page-rowTools', tools)), t('div', 'Page-gapTop', body), style='margin-bottom:15px')
def tabs(items, on):
    return t('nav', 'LinkTabs-tabs', *[t('a', 'LinkTabs-tab' + (' LinkTabs-active' if i == on else ''), n, t('span', 'LinkTabs-count', str(k)) if k else '') for i, (n, k) in enumerate(items)])
kpis = lambda *k: t('ul', 'KpiGrid-kpis', *[t('li', 'KpiGrid-kpi', t('span', 'KpiGrid-name', n), t('span', 'KpiGrid-value', t('b', 'KpiGrid-num', v), t('span', 'KpiGrid-unit', '건'))) for n, v in k], style='margin-bottom:20px')
def head(title, reason=False):
    bar = t('div', 'AccessReasonBar-bar', t('span', 'AccessReasonBar-label', '열람 사유 <span>(개인정보 접속 기록용)</span>'), t('div', 'Select-box AccessReasonBar-select', '<button%s>고객 문의 처리</button>' % c('Select-button')), t('span', 'AccessReasonBar-hint', '조회·가림 해제 때 이 사유가 접속 기록에 남습니다.')) if reason else ''
    return t('div', 'Page-pageHead', t('h1', 'Page-title', title), bar) if reason else t('h1', 'Page-title', title)
filters = lambda *rows: t('div', 'Page-filters', *[t('div', 'Page-filterRow', *r) for r in rows])
go = t('div', 'Page-buttons', btn('검색', 'Page-search'), btn('초기화', 'Page-reset'))
count = lambda n: t('p', 'Page-count', '목록 <b>%s</b>건 <span>조회 14:20:31</span>' % n)
MENU = [('상품', ['상품 대시보드', '상품 등록·심사', '가격 변경 요청·결재', '브랜드·시즌·컬러·관리 분류', '상품평']), ('회원·주문', ['회원 대시보드', '회원 관리', '주문 대시보드', '주문 목록·상세', '반품', '결제·환불·예외 처리']), ('재고·물류', ['재고·물류 대시보드', '재고 현황·조정·창고 이동·예외', '출고·배송 완료·재발송', '창고·로케이션'])]
def shell(active, who, body):
    side = ''.join(t('div', 'AdminShell-group', '<h2><button>%s</button></h2>' % g, '<ul>%s</ul>' % ''.join('<li>%s</li>' % t('a', 'AdminShell-active' if x == active else '', x) for x in xs)) for g, xs in MENU)
    return t('div', 'AdminShell-shell', t('header', 'AdminShell-top', t('span', 'AdminShell-brand', 'MONOWAVE<span>관리자</span>'), t('span', 'AdminShell-who', who), btn('로그아웃', 'AdminShell-logout')), t('nav', 'AdminShell-side', side), t('main', 'AdminShell-content', body))
def dialog(title, body, ok, wide=False, off=False):
    return t('div', 'Dialog-dialog shot-dialog' + (' Dialog-wide' if wide else ''), t('div', 'Dialog-head', '<h2>%s</h2>' % title, btn('닫기', 'Dialog-close')), t('div', 'Dialog-body', body), t('div', 'Dialog-actions', btn('취소', 'Page-cancel'), btn(ok, 'Page-ok', off)))
note = lambda x: t('p', 'Form-notice', x)
alert = lambda x: t('p', 'Form-alert', x)
exec(open(os.path.join(os.path.dirname(os.path.abspath(__file__)), 'screens.py')).read())

CH = '/Applications/Google Chrome.app/Contents/MacOS/Google Chrome'
FONT = '<link rel="stylesheet" href="https://fonts.googleapis.com/css2?family=Noto+Sans+KR:wght@400;500;700&family=Old+Standard+TT&family=Roboto:wght@400;500;700&display=swap">'
only = sys.argv[2:]
for key, title, desc, w, h, body in SCREENS:
    if only and key not in only: continue
    f = '%s/%s.html' % (OUT, key)
    open(f, 'w').write('<!doctype html><html lang="ko" data-app="admin"><meta charset="utf-8">%s<style>%s</style><body>%s</body></html>' % (FONT, CSS, body))
    subprocess.run([CH, '--headless=new', '--disable-gpu', '--hide-scrollbars', '--force-device-scale-factor=1.5', '--virtual-time-budget=6000', '--user-data-dir=' + OUT + '/prof', '--window-size=%d,%d' % (w, h), '--screenshot=%s/%s.png' % (OUT, key), 'file://' + f], stderr=subprocess.DEVNULL, timeout=90, check=True)
    assert os.path.getsize('%s/%s.png' % (OUT, key)) > 5000, key

D = ROOT + '/docs/db/2-4차구현/관리자화면/'
def trees(path, start, end):
    s = open(D + path).read(); s = s[s.index(start):s.index(end)]
    out = ''
    for part in re.split(r'(```.*?```|(?:^\|[^\n]*\n)+)', s, flags=re.S | re.M):
        e = html.escape
        if part.startswith('```'): out += '<pre>%s</pre>' % e(part.strip('`').strip('\n'))
        elif part.startswith('|'):
            rows = [[x.strip() for x in r.strip().strip('|').split('|')] for r in part.strip().split('\n')]
            cell = lambda x: re.sub(r'`([^`]+)`', r'<code>\1</code>', re.sub(r'\*\*(.+?)\*\*', r'<b>\1</b>', e(x, quote=False)))
            out += '<table>' + ''.join('<tr>' + ''.join('<%s>%s</%s>' % (g, cell(x), g) for x in r) + '</tr>' for g, r in [('th', rows[0])] + [('td', r) for r in rows[2:]]) + '</table>'
        else:
            for ln in part.split('\n'):
                x = re.sub(r'`([^`]+)`', r'<code>\1</code>', re.sub(r'\*\*(.+?)\*\*', r'<b>\1</b>', e(ln, quote=False)))
                if ln.startswith('#'): out += '<h3>%s</h3>' % x.lstrip('# ')
                elif ln.strip(): out += '<p>%s</p>' % x
    return out
P = '''@page{size:A4 landscape;margin:9mm}*{box-sizing:border-box}body{font-family:AppleGothic,sans-serif;font-size:9pt;color:#222;margin:0}h1{font-size:17pt;font-weight:400;color:#1f4e79;margin:0 0 6px}h2{font-size:12pt;font-weight:400;color:#1f4e79;margin:0 0 3px}h3{font-size:10.5pt;font-weight:400;color:#1f4e79;margin:9px 0 4px}
p{margin:2px 0 5px;line-height:1.45}.pg{break-before:page}.shot{text-align:center}.shot img{max-width:100%;max-height:163mm;border:1px solid #c9ced6}pre{font-family:Monaco,monospace;font-size:6.3pt;line-height:1.32;background:#f7f8fa;border:1px solid #d5d9df;padding:6px 8px;margin:4px 0;white-space:pre-wrap;overflow-wrap:anywhere}
table{border-collapse:collapse;width:100%;font-size:7.6pt;margin:4px 0;table-layout:fixed}th,td{border:1px solid #c9ced6;padding:3px 5px;text-align:left;vertical-align:top;overflow-wrap:anywhere}th{background:#edf0f4;font-weight:400}code{font-family:Monaco,monospace;font-size:.88em}.warn{border:1px solid #b45f06;padding:6px 10px;color:#7a3e00;background:#fff8ee}'''
doc = '<!doctype html><meta charset="utf-8"><title>관리자 상품평·회수·사고 화면 시안</title><style>%s</style><h1>관리자 상품평·배송 회수·배송 사고 화면 시안</h1><p class="warn">사용자 확인 전 시안입니다. 실제로 동작하는 화면이 아니라, 지금 관리자 앱의 색·글꼴·부품 모양(CSS)을 읽어 그린 그림입니다. 이름, 숫자, 상품평은 모두 지어낸 예시입니다.</p><p>2026-12-25, 22번 세션. 확정: AD-56 A, PM-422 A, PM-424 A, 배송 DC-237~DC-266. 답 대기: 나머지 상품평 질문, IM-1400~IM-1404, 답글 신고의 처리, 회수의 칸 이름과 16번의 질문 5개. 답 대기인 곳은 추천안으로 그렸습니다.</p>' % P
doc += '<table><tr><th style="width:8%">번호</th><th style="width:28%">화면</th><th>볼 것</th></tr>' + ''.join('<tr><td>%d</td><td>%s</td><td>%s</td></tr>' % (i + 1, a, b) for i, (_, a, b, *_r) in enumerate(SCREENS)) + '</table>'
for i, (key, title, desc, *_r) in enumerate(SCREENS):
    doc += '<div class="pg"><h2>%d. %s</h2><p>%s</p><div class="shot"><img src="%s.png"></div></div>' % (i + 1, title, desc, key)
doc += '<div class="pg"><h1>태그 트리: 상품평</h1>' + trees('01_상품평_태그트리.md', '### 3-1.', '## 4. API') + '</div>'
doc += '<div class="pg"><h1>태그 트리: 배송 회수·사고</h1>' + trees('03_회수_사고_태그트리.md', '### 3-1.', '## 4. 16번') + '</div>'
open(OUT + '/draft.html', 'w').write(doc)
print('화면', len(SCREENS))
