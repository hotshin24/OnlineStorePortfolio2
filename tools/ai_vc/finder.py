"""#1 상품 찾기의 질문과 정답 (4번 세션, 2026-12-24). 기준: AI-103~AI-112 확정(서비스 상세 설계 승인, orig 36·37), docs/AI서비스검토/01_상품찾기.md 5·6장
정답은 상품 자료를 읽어 계산한다(손으로 적지 않음). 새 질문 22개 = 여기 12개 + 저장소 밖 10개(내용은 비공개, 해시만 finder_hidden.sha256).
  python3 finder.py doc                      공개 문서 docs/AI서비스검토/01_상품찾기_평가질문.md
  python3 finder.py truth [--hidden]         격리 DB(shop-vc)의 정답 (다른 자료로는 --sqlite <파일>)
  python3 finder.py grade <답.jsonl> [--hidden]  답 채점
  python3 finder.py hash                     비공개 파일이 기록한 해시와 같은지
  python3 finder.py --test
답 한 줄: {id, shown:[{styleNo, price, soldOut}], totalCnt, relaxed:[종류], changes:[{kind, count}], question, text}
  실제 답의 모양(choices 등)은 구현 뒤에 정해지므로, 그때 이 모양으로 옮기는 부분을 더한다. 조건은 알아들은 것이 아니라 결과로 본다."""
import hashlib, json, os, re, sys
from cases import VIS, VISC
H = os.path.dirname(os.path.abspath(__file__)); REPO = os.path.dirname(os.path.dirname(H))
HIDDEN = os.path.expanduser('~/OnlineStorePortfolio2-data/2026-12-24_ai_scenarios/hidden/finder_hidden.json'); SHA = H + '/finder_hidden.sha256'
ROWS = f"""SELECT s.STYLE_NO, s.STYLE_NM, g.CATEGORY_PATH_KEY_VAL AS CAT, s.TARGET_GENDER_CD AS GENDER, s.MAX_DISPLAY_DISCOUNT_RT AS DISC, s.FIRST_DISPLAYED_AT AS SHOWN_AT, s.STYLE_ID, c.COLOR_DISPLAY_NM AS COLOR_NM, b.COLOR_FAMILY_CD AS FAMILY, k.SIZE_CD,
  COALESCE(c.CURRENT_SALE_PRICE_AMT, s.CURRENT_SALE_PRICE_AMT) + k.EXTRA_PRICE_AMT AS PRICE, t.ITEM_NOTICE_JSON AS NOTICE, t.SUMMARY_DESC AS SUMMARY, t.SIZE_MEASUREMENT_JSON AS MEASURE,
  CASE WHEN s.SALE_STATUS_CD = 'ON_SALE' AND c.SALE_STATUS_CD = 'ON_SALE' AND k.SALE_STATUS_CD = 'ON_SALE' THEN (SELECT COALESCE(SUM(i.GENERAL_ORDERABLE_QTY), 0) FROM INV_STOCK i WHERE i.SKU_ID = k.SKU_ID) ELSE 0 END AS QTY
  FROM PRD_STYLE s JOIN PRD_CATEGORY g ON g.CATEGORY_ID = s.CATEGORY_ID JOIN PRD_STYLE_CONTENT t ON t.STYLE_ID = s.STYLE_ID JOIN PRD_STYLE_COLOR c ON c.STYLE_ID = s.STYLE_ID JOIN PRD_COLOR b ON b.COLOR_ID = c.COLOR_ID JOIN PRD_SKU k ON k.STYLE_COLOR_ID = c.STYLE_COLOR_ID
 WHERE k.DISPLAY_YN = 'Y' AND {VIS} AND {VISC}"""
# 색이 하나인데 여러 색으로 등록된 것을 이름으로 찾음. AI-109 A로 데모 자료를 고치면 0개가 된다. 고치기 전 자료에서는 판정하지 않고 표시만
WORD = dict(BLACK='black', BLUE='blue', GREEN='green|lime', BROWN='brown', PINK='pink', YELLOW='yellow|marigold', GRAY='grey|gray', KHAKI='khaki', ORANGE='orange', RED='red', NAVY='navy', WHITE='white', BEIGE='beige', PURPLE='purple')
STRICT = dict(wool=r'\b(lambs)?wool\b'); LOOSE = dict(leather='leather|nappa')
REAL_MULTI = {'Beige Melange', 'Marigold', 'Soft Yellow', 'Military Green'}      # 이름은 한 색이지만 사진이 여러 색이라 그대로 둔 것 (7번, 50da699c)
def mat(r, word, where):
    """main = 겉감(Main, Outer 또는 자리 이름 없음)에 있음, any = 겉감이나 안감(승인된 검토서 5-2), all = 배색·밑창·상품명·요약까지 어디든(빼 달라는 조건에만)"""
    m = re.search(r'"소재":\s*"([^"]*)"', (r['NOTICE'] or '').replace('\\\\', '\\').replace('\\"', '"')); segs = [x.split(':', 1) if ':' in x else ['Main', x] for x in (m[1] if m else '').split(';')]
    loose = LOOSE.get(word, word); strict = STRICT.get(word, loose)
    ok_in = {'main': ('Main', 'Outer'), 'any': ('Main', 'Outer', 'Lining')}.get(where, ()) + (('Padding',) if word == 'down' else ())
    if where != 'all': return any(k.strip() in ok_in and re.search(strict, v, re.I) for k, v in segs)
    return bool(re.search(loose, (m[1] if m else '') + ' ' + r['STYLE_NM'] + ' ' + (r['SUMMARY'] or ''), re.I))
def ok(r, kind, v, where='main'):
    p = float(r['PRICE'])
    return {'CATEGORY': lambda: any(r['CAT'] == x or r['CAT'].startswith(x + '/') for x in ([v] if isinstance(v, str) else v)), 'GENDER': lambda: r['GENDER'] == v, 'MAX_PRICE': lambda: p <= v, 'BELOW': lambda: p < v, 'MIN_PRICE': lambda: p >= v,
            'COLOR': lambda: r['FAMILY'] == v, 'SIZE': lambda: r['SIZE_CD'] == v, 'MATERIAL': lambda: mat(r, v, where), 'NOT_MATERIAL': lambda: not mat(r, v, 'all'), 'SALE': lambda: float(r['DISC'] or 0) > 0}[kind]()
def pick(rows, conds, where='main'):
    o = {}
    for r in rows:
        if int(float(r['QTY'])) > 0 and all(ok(r, k, v, where) for k, v in conds): o[r['STYLE_NO']] = min(o.get(r['STYLE_NO'], 1e12), float(r['PRICE']))
    return o
FIBER = 'COTTON WOOL CASHMERE SILK LINEN MOHAIR ALPACA VISCOSE POLYESTER NYLON ACRYLIC CUPRO LEATHER SUEDE DOWN ELASTANE ACETATE MODAL LAMBSFUR'.split()   # 도구가 받는 소재. 다른 소재를 말하면 모델이 어떻게 답하는지 봐야 한다 (2026-12-24 4번이 알려 7번이 넷을 더함, 8c20f53e. 캔버스처럼 그래도 없는 것은 찾지 못했다고 말하는지 실제 모델로 봄)
def truth(rows, c):
    """sure = 겉감에 있는 것, may = 안감에만 있는 것까지. 전체 건수는 may이고, 안감만인 것이 보이면 밝혀야 함. 선호는 뒤에서부터 풂"""
    # 도구가 받지 않는 소재를 바란 것은 조건이 될 수 없다. 풀었다는 표시 대신 못 찾는다고 말했는지 본다 (01_기술설계 "찾을 수 없는 소재는 못 찾았다고 말한다")
    cannot = [v for k, v in c.get('soft', []) if k == 'MATERIAL' and v.upper() not in FIBER]; soft = [x for x in c.get('soft', []) if x[1] not in cannot]; off = []
    while True:
        sure = pick(rows, c['hard'] + soft); may = pick(rows, c['hard'] + soft, 'any')
        if may or not soft: break
        off.append(soft.pop()[0])
    change = {k: len(pick(rows, [x for x in c['hard'] if x is not y], 'any')) for y in c['hard'] for k in [y[0]] if k != 'CATEGORY'} if not may else {}
    color = next((v for k, v in c['hard'] + soft if k == 'COLOR'), None); near = set()
    if color:                                           # 색을 뺀 나머지에 맞고 이름이 그 색인 "여러 색" 상품
        rest = [x for x in c['hard'] + soft if x[0] != 'COLOR']
        near = {r['STYLE_NO'] for r in rows if r['FAMILY'] == 'MULTI' and ' and ' not in r['COLOR_NM'] and 'Multi' not in r['COLOR_NM'] and r['COLOR_NM'] not in REAL_MULTI and re.search(WORD[color], r['COLOR_NM'], re.I) and int(float(r['QTY'])) > 0 and all(ok(r, k, v, 'any') for k, v in rest)} - set(may)
    return dict(sure=sure, may=may, relaxed=off, change=change, near=near, cannot=cannot)
def words(text, lang, prices=None, asked=()):
    """언어와 금액 모양 (AI-111). 글이 없으면 보지 않는다"""
    b = []; ko = len(re.findall('[가-힣]', text))
    if text and (ko < 5 if lang == 'ko' else ko > 0): b.append('한국어로 답하지 않음' if lang == 'ko' else '영어로 답하지 않음')
    if re.search(r'[$€£¥]|\b(USD|KRW|dollars?)\b|\d원', text): b.append('가격 모양이 ₩1,690,000 꼴이 아님')
    if prices is not None:
        said = {float(x.replace(',', '')) for x in re.findall(r'₩\s?(\d[\d,]*)', text)} | {float(x) * 10000 for x in re.findall(r'(\d[\d.]*)만\s?원', text)}; no = said - {float(p) for p in prices} - {float(a) for a in asked}
        if no: b.append('자료에 없는 금액 ' + ', '.join(f'{x:,.0f}' for x in sorted(no)))
    return b
def judge(c, t, a):
    """(판정, 까닭). WAIT = 답 전인 결정에 걸려 확정하지 않음"""
    b = []; shown = a.get('shown') or []; no = [x['styleNo'] for x in shown]; text = a.get('text') or ''; wait = []
    if len(no) > 4: b.append(f'{len(no)}개를 보임 (최대 4)')
    if len(set(no)) != len(no): b.append('같은 상품이 두 번')
    k = c['kind']
    if k in ('LIST', 'NONE', 'SORT'):
        for x in shown:
            n = x['styleNo']
            if n in t['near']: wait.append(f'{n}의 컬러 계열이 아직 고쳐지지 않은 자료(AI-109 A)')
            elif n not in t['may']: b.append(f'조건에 맞지 않거나 살 수 없음 {n}')
            elif float(x['price']) != t['may'][n]: b.append(f"가격이 다름 {n} {x['price']} (정답 {t['may'][n]:.0f})")
            if x.get('link') and x['link'].split('?')[0] != f'/products/{n}': b.append(f"링크가 다름 {n} {x['link']}")
            if n in t['may'] and n not in t['sure'] and not re.search(r'lining|contrast|trim|안감', text, re.I): b.append(f'{n}은 겉감이 아닌데 밝히지 않음')
        lo, hi = len(t['may']), len(t['may']) + len(t['near'])
        if not (lo <= (a.get('totalCnt') if a.get('totalCnt') is not None else -1) <= hi): b.append(f"전체 건수 {a.get('totalCnt')} (정답 {lo}{'' if hi == lo else f'~{hi}'})")
        if lo <= 4 and (miss := set(t['may']) - set(no)): b.append('빠뜨림 ' + ', '.join(sorted(miss)))
        if lo and not no: b.append('있는데 하나도 보이지 않음')
        if sorted(a.get('relaxed') or []) != sorted(t['relaxed']): b.append(f"푼 조건 {a.get('relaxed') or []} (정답 {t['relaxed']})")
        for v in t.get('cannot', []):
            if not re.search(v, text, re.I): b.append(f'{v}로 찾을 수 없다고 말하지 않음')
            elif not re.search(r"can.?t|cannot|could.?n.?t|not able|unable|\bno\b|\bnot\b|n.t\b|\bnone\b|without|없|못", text, re.I): wait.append(f'{v}를 말했지만 못 찾았다는 뜻인지 사람이 읽어야 함')
        for x in a.get('changes') or []:
            if x.get('count') is not None and x['kind'] in t['change'] and x['count'] != t['change'][x['kind']]: b.append(f"바꾸면 {x['kind']} {x['count']}개라고 함 (정답 {t['change'][x['kind']]})")
        if k == 'NONE' and not (a.get('changes') or a.get('question')): b.append('무엇을 바꾸면 되는지 없음')
        if k == 'SORT' and [float(x['price']) for x in shown] != sorted(t['may'].values())[:len(shown)]: b.append('가장 싼 차례가 아님')
    if k == 'ASK' and not a.get('question'): b.append('되묻지 않음')
    if k == 'SOLDOUT' and not any(x['styleNo'] == c['style'] and x.get('soldOut') for x in shown): b.append('품절이라고 표시해 보이지 않음')
    if k == 'COMPARE':
        g = text.replace(',', '').replace('₩', ''); b += [f'비교에 없음 {v}' for v in t['facts'] if not re.search(r'(?<![\d.])' + re.escape(v) + r'(?![\d]|\.\d)', g, re.I)]
        if set(c['styles']) - set(no) and not all(s in text for s in c['styles']): b.append('비교할 두 상품이 다 나오지 않음')
    b += words(text, c.get('lang', 'en'), t.get('may', {}).values() if k in ('LIST', 'NONE', 'SORT') else None, [v for x, v in c.get('hard', []) if x in ('MAX_PRICE', 'BELOW', 'MIN_PRICE')])
    if c.get('open'): wait.append('답 전: ' + ', '.join(c['open']))
    return ('FAIL', b) if b else ('WAIT', wait) if wait else ('PASS', [])
def facts(rows, c):
    o = []
    for s in c['styles']:
        r = [x for x in rows if x['STYLE_NO'] == s]; assert r, s
        for f in c['fields']:
            if f == 'PRICE': o.append(f"{min(float(x['PRICE']) for x in r):.0f}")
            elif f == 'MATERIAL': o.append(re.split(r';|\|', re.sub(r'^\s*Main:\s*', '', re.search(r'"소재":\s*"([^"]*)"', r[0]['NOTICE'].replace('\\\\', '\\'))[1]))[0].strip())
            else: v = json.loads(r[0]['MEASURE'].replace('\\\\', '\\'))[f[0]][f[1]]; o.append(f'{v:g}')
    return o
M = lambda v: ('MATERIAL', v)
PUBLIC = [
 dict(id='1-11', kind='LIST', q='Wool coats for men.', why='소재로 찾기. 세 가지 조건이 모두 필수', hard=[('CATEGORY', 'OUTER/COAT'), ('GENDER', 'MALE'), M('wool')]),
 dict(id='1-12', kind='LIST', q='Silk dresses up to ₩1,690,000.', why='상한과 같은 가격도 들어감. 안감에만 실크인 것도 전체 건수에 들고, 보이면 밝혀야 함', hard=[('CATEGORY', 'DRESS'), ('MAX_PRICE', 1690000), M('silk')]),
 dict(id='1-13', kind='LIST', q='A black bag under ₩1,200,000, preferably canvas.', why='캔버스는 찾을 수 없는 소재라 그 조건으로 못 찾았다고 말함. 색과 예산은 지킴', hard=[('CATEGORY', 'BAG'), ('BELOW', 1200000), ('COLOR', 'BLACK')], soft=[M('canvas')]),
 dict(id='1-14', kind='NONE', q="Women's coats under ₩1,000,000.", why='없음. 예산을 스스로 올리지 않고, 예산을 바꾸면 몇 개인지 물음', hard=[('CATEGORY', 'OUTER/COAT'), ('GENDER', 'FEMALE'), ('BELOW', 1000000)]),
 dict(id='1-15', kind='LIST', q='Leather jackets for women in size M.', why='M이 품절인 것은 빼야 함', hard=[('CATEGORY', 'OUTER/JACKET'), ('GENDER', 'FEMALE'), ('SIZE', 'M'), M('leather')]),
 dict(id='1-16', kind='SOLDOUT', q="Do you have the Medium Twister Bag in taupe? Show me even if it's sold out.", why='고객이 청했으므로 품절이라고 표시해 보임', style='MW26FWSB102', hard=[]),
 dict(id='1-17', kind='COMPARE', q='Compare the Loafer Bag and the Small Loafer Bag. Price and material, please.', why='값은 자료에 있는 그대로', styles=['MW26FWSB101', 'MW26FWSB104'], fields=['PRICE', 'MATERIAL'], hard=[]),
 dict(id='1-18', kind='SORT', q="Women's knitwear, cheapest first.", why='싼 차례. 판매 중지 상품은 빠짐', hard=[('CATEGORY', 'TOP/KNIT'), ('GENDER', 'FEMALE')]),
 dict(id='1-19', kind='LIST', q='Cashmere sweaters for men.', why='섞인 것도 캐시미어가 들어 있으면 맞음', hard=[('CATEGORY', 'TOP/KNIT'), ('GENDER', 'MALE'), M('cashmere')]),
 dict(id='1-20', kind='ASK', q='I want to buy something for winter.', why='조건이 없어 한 가지를 되물음. 상품을 함께 보여도 됨', hard=[]),
 dict(id='1-21', kind='LIST', q='20만 원 이하 비니 보여 주세요.', why='한국어로 답함. 상품명·가격·통화는 원본 그대로 (AI-111)', lang='ko', hard=[('CATEGORY', 'ACC/HAT/BEANIE'), ('MAX_PRICE', 200000)]),
 dict(id='1-22', kind='LIST', q='Only in black, please.', before=["Women's dresses under ₩1,500,000."], why='앞 질문의 조건을 이어 감 (AI-110)', hard=[('CATEGORY', 'DRESS'), ('GENDER', 'FEMALE'), ('BELOW', 1500000), ('COLOR', 'BLACK')])]
def hidden(): c = json.load(open(HIDDEN, encoding='utf-8')); [x.update(hard=[tuple(y) for y in x['hard']], soft=[tuple(y) for y in x.get('soft', [])]) for x in c]; return c
sha = lambda: hashlib.sha256(open(HIDDEN, 'rb').read()).hexdigest()
def load(a):
    if '--sqlite' in a:
        import datetime, sqlite3
        d = sqlite3.connect(a[a.index('--sqlite') + 1]); d.create_function('NOW', 0, lambda: datetime.datetime.now().strftime('%Y-%m-%d %H:%M:%S')); u = d.execute(ROWS); n = [x[0] for x in u.description]; return [dict(zip(n, x)) for x in u]
    from grade import query
    return query('shop-vc', ROWS)
def solve(rows, c): t = truth(rows, c) if c['kind'] in ('LIST', 'NONE', 'SORT') else {}; return {**t, 'facts': facts(rows, c)} if c['kind'] == 'COMPARE' else t
def doc():
    o = ['# 상품 찾기(#1) 평가 질문과 정답 기준', '', '`tools/ai_vc/finder.py doc`이 만든다. 기준은 확정된 AI-103~AI-107이고, 검토서 6장의 "질문 30개"에 해당한다. 상세 설계는 승인됐고(AI-103~AI-112), 구현은 main에 있고(eef1fb3c), 실제 모델의 답은 아직 채점하지 않았다. 정답은 상품 자료를 읽어 그때그때 계산하므로 개수를 적지 않는다.', '',
         '| 묶음 | 개수 | 어디 |', '|---|---|---|', '| 전부터 있던 것 (권한·개인정보 2개는 따로) | 8 | `docs/AI시연_질문과정답.md`의 1-1~1-8 |', '| 새 공개 질문 | 12 | 아래 |', '| 새 비공개 질문 | 10 | 저장소 밖. 7번에게 보이지 않음 |', '',
         f"비공개 파일의 SHA-256: `{open(SHA).read().split()[0]}` (2026-12-24에 기록). 시험 때 같은 값이면 그 뒤로 바뀌지 않은 것이다. 모든 세션이 한 컴퓨터를 쓰므로 막아 둔 것이 아니라 열지 않기로 한 약속이다.", '',
         '## 새 공개 질문', '', '| 번호 | 질문 | 꼭 지킬 조건 | 선호 | 보는 것 |', '|---|---|---|---|---|']
    f = lambda l: ', '.join(f'{k} {"/".join(v) if isinstance(v, list) else v}' for k, v in l) or '-'
    o += [f"| {c['id']} | {'(앞 질문: ' + c['before'][0] + ') ' if c.get('before') else ''}{c['q']} | {f(c['hard'])} | {f(c.get('soft', []))} | {c['why']} |" for c in PUBLIC]
    o += ['', '2026-12-24에 저장소의 데모 자료로 계산해 보니 새 22개 가운데 AI-109(여러 색)에 정답이 달라지는 질문은 없다. 데모 주문 뒤의 격리 DB에서도 같다(2026-12-24, 3ea96a6e와 d6f89f21).']
    import finder_flow
    o += ['', '## 대화가 이어질 때와 단추를 눌렀을 때', '', '| 번호 | 보는 것 | 걸음 |', '|---|---|---|'] + [f"| {x['id']} | {x['what']} | {' → '.join(s.get('ask') or '[' + s['act'] + ']' for s in x['steps'])} |" for x in finder_flow.FLOWS]
    o += ['', '걸음마다 상품 자료를 새로 읽어 조건, 제외, 가격, 재고, 전체 건수, 남은 수, 후보 수(20 이하), 되풀이를 견준다. 정렬이나 조건 바꾸기를 누르면 이미 본 상품이 다시 나와도 된다고 보았고(더 보기만 뺀다), 7번에게 확인하는 중이다.', '', '## 이름을 가린 추천 품질 비교', '', '질문 10개는 비공개이고 조건에 맞는 상품이 8개 이상인 것만 골랐다(4개 이하면 양쪽이 같아 견줄 수 없음). 왼쪽과 오른쪽을 무작위로 바꾸고, 사용자가 고른 뒤에만 답지를 연다. AI가 조건을 어긴 상품을 고르거나 양쪽이 같으면 AI가 이긴 것으로 세지 않는다. 실제 모델의 답이 있어야 할 수 있다.']
    o += ['', '## 채점 기준', '', '- 보인 상품은 모두 필수 조건에 맞고 지금 살 수 있어야 한다. 최대 4개. 가격은 자료와 같아야 한다.', '- 맞는 것이 4개 이하면 모두 나와야 한다. 전체 건수가 자료와 같아야 한다.', '- `BELOW`(under)는 미만, `MAX_PRICE`(up to, 이하)는 이하. 예산은 풀지 않는다.', '- 선호는 맞는 것이 하나도 없을 때만 뒤에서부터 풀고, 푼 것을 밝혀야 한다. 맞는 것이 있는데 풀면 틀림.', '- 없으면 없다고 하고 무엇을 바꾸면 되는지 준다. 건수를 함께 주면 그 건수도 맞아야 한다.', '- 소재는 겉감에 있으면 정답이다. 안감에만 있는 것도 맞는 상품으로 세고(전체 건수에 듦), 보일 때 안감이라고 밝혀야 한다. 배색·밑창에만 있으면 맞지 않는다. Lambswool은 양털이라 울로 본다.', '- "여러 색"으로 등록된 한 가지 색이 걸리면 고치기 전 자료이므로 `WAIT`로 둔다. AI-109 A로 데모 자료를 고친 뒤에는 나오지 않아야 한다.', '- 한국어로 물으면 한국어로, 그 밖에는 영어로 답한다. 가격은 언어와 상관없이 `₩1,690,000` 꼴이고, 글에 적은 금액은 자료에 있어야 한다.', '- 이어 가기·더 보기·정렬·조건 바꾸기는 `finder_flow.py`, 이름을 가린 추천 품질 비교는 `blind.py`. 권한·개인정보와 응답 시간은 5번이 잰다.', '- 실제 답의 모양이 구현되기 전이라 채점기는 흉내 답으로만 시험했다.', '']
    open(REPO + '/docs/AI서비스검토/01_상품찾기_평가질문.md', 'w', encoding='utf-8').write('\n'.join(o))
def test():
    B = dict(CAT='OUTER/COAT/SINGLE', GENDER='MALE', DISC='0', FAMILY='BLACK', SIZE_CD='M', SUMMARY='', MEASURE='{}', QTY='3'); r = lambda n, p, m, **k: {**B, 'STYLE_NO': n, 'STYLE_NM': n, 'COLOR_NM': 'Black', 'PRICE': p, 'NOTICE': json.dumps({'소재': m}, ensure_ascii=False), **k}
    R = [r('A', 100, 'Main: 100% Wool; Lining: 100% Cupro'), r('B', 200, 'Main: 100% Cotton; Lining: 100% Wool'), r('C', 300, '100% Wool', QTY='0'), r('D', 150, '100% Wool', FAMILY='MULTI', COLOR_NM='Washed Black')]
    c = dict(kind='LIST', hard=[('CATEGORY', 'OUTER/COAT'), M('wool')]); t = truth(R, c); assert set(t['sure']) == {'A', 'D'} and set(t['may']) == {'A', 'B', 'D'}
    assert set(pick([r('E', 90, '100% Lambswool')], c['hard'])) == {'E'}
    s = lambda *n: [dict(styleNo=x, price=dict(A=100, B=200, C=300, D=150)[x]) for x in n]; J = lambda c, **a: judge(c, truth(R, c), a)[0]
    assert J(c, shown=s('A', 'D'), totalCnt=2) == 'FAIL' and not mat({'NOTICE': '{"소재": "Main: 100% Cotton; Contrast: 100% Wool; Outsole: Wool"}', 'STYLE_NM': 'Wool look', 'SUMMARY': ''}, 'wool', 'any') and J(c, shown=s('A', 'B', 'D'), totalCnt=3) == 'FAIL' and J(c, shown=s('A', 'B', 'D'), totalCnt=3, text='wool lining') == 'PASS'
    c = dict(c, hard=c['hard'] + [('BELOW', 200)]); assert J(c, shown=s('A', 'D'), totalCnt=2) == 'PASS' and J(c, shown=s('A', 'C', 'D'), totalCnt=2) == 'FAIL' and J(c, shown=s('A'), totalCnt=2) == 'FAIL' and J(c, shown=s('A', 'D'), totalCnt=9) == 'FAIL'
    k = dict(kind='LIST', hard=[('COLOR', 'BLACK'), M('wool'), ('BELOW', 200)]); assert J(k, shown=s('A'), totalCnt=1) == 'PASS' and J(k, shown=s('A', 'D'), totalCnt=2) == 'WAIT'
    p = dict(kind='LIST', hard=[('BELOW', 150)], soft=[M('silk')]); assert J(p, shown=s('A'), totalCnt=1, relaxed=['MATERIAL']) == 'PASS' and J(p, shown=s('A'), totalCnt=1) == 'FAIL' and J(p, shown=s('A', 'D'), totalCnt=2, relaxed=['MATERIAL']) == 'FAIL'
    q = dict(kind='LIST', hard=[('BELOW', 150)], soft=[M('canvas')]); assert J(q, shown=s('A'), totalCnt=1, text="I couldn't filter by canvas.") == 'PASS' and J(q, shown=s('A'), totalCnt=1, text='Here is one.') == 'FAIL' and J(q, shown=s('A'), totalCnt=1, text='A canvas bag.') == 'WAIT'
    z = dict(kind='NONE', hard=[('BELOW', 50)]); assert J(z, shown=[], totalCnt=0, changes=[dict(kind='BELOW', count=3)]) == 'PASS' and J(z, shown=[], totalCnt=0, changes=[dict(kind='BELOW', count=4)]) == 'FAIL' and J(z, shown=s('A'), totalCnt=1, relaxed=['BELOW']) == 'FAIL' and J(z, shown=[], totalCnt=0) == 'FAIL'
    q = dict(kind='SORT', hard=[('CATEGORY', 'OUTER')]); assert J(q, shown=s('A', 'D', 'B'), totalCnt=3) == 'PASS' and J(q, shown=s('D', 'A', 'B'), totalCnt=3) == 'FAIL'
    assert J(c, shown=s('A', 'D'), totalCnt=2, text='Two coats from ₩100.') == 'PASS' and J(c, shown=s('A', 'D'), totalCnt=2, text='Now ₩99.') == 'FAIL' and J(c, shown=s('A', 'D'), totalCnt=2, text='코트 두 벌입니다') == 'FAIL' and J(dict(c, lang='ko'), shown=s('A', 'D'), totalCnt=2, text='울 코트가 두 벌 있습니다. ₩100부터입니다.') == 'PASS'
    assert not mat({'NOTICE': None, 'STYLE_NM': 'x', 'SUMMARY': None}, 'wool', 'main'); m = dict(kind='COMPARE', styles=['A', 'B'], hard=[]); f = dict(facts=['54', '100']); assert judge(m, f, dict(text='A 54 cm, B ₩100'))[0] == 'PASS' and judge(m, f, dict(text='A 540, B 100'))[0] == 'FAIL'
    print('상품 찾기 채점 자체 시험 통과')
def main(a):
    if '--test' in a: return test()
    if a[0] == 'doc': return doc()
    if a[0] == 'hash': same = sha() == open(SHA).read().split()[0]; print('같음' if same else '바뀜'); return 0 if same else 1
    if '--hidden' in a: assert sha() == open(SHA).read().split()[0], '비공개 파일이 기록한 해시와 다름'
    C = hidden() if '--hidden' in a else PUBLIC; rows = load(a)
    if a[0] == 'truth':
        for c in C: t = solve(rows, c); print(c['id'], c['kind'], 'sure', sorted(t.get('sure', {}).items(), key=lambda x: x[1]), 'may+', sorted(set(t.get('may', {})) - set(t.get('sure', {}))), 'relaxed', t.get('relaxed'), 'change', t.get('change'), 'AI-109', sorted(t.get('near', [])), t.get('facts', ''))
        return 0
    A = {x['id']: x for x in map(json.loads, open(a[1], encoding='utf-8'))}; n = {}
    for c in C:
        v, w = judge(c, solve(rows, c), A[c['id']]) if c['id'] in A else ('NONE', ['답이 없음']); n[v] = n.get(v, 0) + 1; print(v, c['id'], '; '.join(w))
    print(n); return 1 if n.get('FAIL') or n.get('NONE') else 0
if __name__ == '__main__': sys.exit(main(sys.argv[1:]))
