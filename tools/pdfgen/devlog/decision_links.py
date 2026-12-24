"""결정 연결 목록을 만든다 (2026-12-24, 10번 세션). → docs/개발기록/결정연결.tsv

사용: python3 tools/pdfgen/devlog/decision_links.py        # 저장소 어디서나, 1분쯤 (PDF는 만들지 않음)
- 결정 원본을 각 생성기로 임시 폴더에 HTML로 만들어 번호·제목·날짜·본문을 읽는다. 손으로 고치지 않는다.
- 날짜: 결정 PDF 머리의 날짜. PDF가 따로 없는 컬럼 검토 결정(C, PC, OC, PYC, R, M)과 명명(NS)은
  원문이 저장소에 처음 올라간 날(커밋 날짜)이고 "날짜 근거" 칸에 그렇게 적는다.
- 뒤에 바뀐 결정 번호: 원문이 스스로 말하는 것만 넣는다(첫 쪽 변경 안내, 반영 칸의 [변경]·[보완], 상품 축별 문서의 변경 안내).
- 확인 필요: 뒤의 결정이 이 번호를 "변경·바꿈·보완·대신·재확인" 같은 말과 한 문장에서 말한 것. 바뀐 것이 아닐 수도 있다.
- 상품·회원 기록은 뒤 결정 쪽에도 "바꾼 결정" 칸이 있다. 그 칸에 있는데 이어지지 않은 것도 확인 필요로 낸다.
- 확인 필요로 뽑힌 문장 보기: --why <파일>. 읽고 판단한 것은 docs/개발기록/결정연결_확인.tsv에 적으면 다음부터 빠진다.
  규칙에 뽑히지 않은 짝도 본문을 읽고 "바뀜"으로 적으면 이어진다.
- 한계: 본문에 도메인 이름 없이 "3-1 B"처럼 적은 것과, 번호 없이 말로만 바뀐 것은 찾지 못한다.
"""
import collections, concurrent.futures, html, os, re, subprocess, sys, tempfile, unicodedata

ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), '../../..'))
P = 'tools/pdfgen/'
OUT = 'docs/개발기록/결정연결.tsv'
nf = lambda s: unicodedata.normalize('NFC', s)
# 이름: (생성기, 인자, 원문 위치). 결정 하나에 HTML 하나를 만드는 것
SPLIT = {
    'impl': ('impl/build.py', [], 'impl/decision.txt'), 'ai': ('ai/build.py', [], 'ai/decision.txt'),
    'dbms': ('dbms/build.py', [], 'dbms/decision.txt'), 'dgrp': ('dgrp/build.py', [], 'dgrp/decision.txt'),
    'scope': ('scope/build.py', [], 'scope/decision.txt'), 'inv': ('inv/split.py', [], 'inv/decision.py'),
    'dlv': ('dlv/split.py', [], 'dlv/col_review.py'), 'sys': ('sys/split.py', [], 'sys/col_review.py'),
    'stat': ('stat/split.py', [], 'stat/col_review.py'), 'prdd': ('prd_decision/gen.py', [], 'prd_decision'),
    'ordd': ('ord_decision/gen.py', [], 'ord_decision/orig'), 'payd': ('pay_decision/gen.py', [], 'pay_decision/orig'),
    **{d: ('util/split_decisions.py', [d], d + '/col_review.py')
       for d in 'adm bat ntf common wms clm prm dsp rvw cs stl sou'.split()}}
RECORD = {'col': 'col_decision/col_decision.py', 'prd': 'prd/col_review.py', 'ord': 'ord/col_review.py', 'pay': 'pay/col_review.py'}
RECORD_PDF = {'col': '01_회원/회원_컬럼검토_결정.pdf', 'prd': '02_상품/상품_컬럼검토_결정.pdf',
              'ord': '03_주문/주문_컬럼검토_결정.pdf', 'pay': '04_결제/결제_컬럼검토_결정.pdf'}
AXIS = {'prdd': '상품', 'ordd': '주문', 'payd': '결제', 'inv': '재고', 'dlv': '배송'}   # 번호가 겹치는 축 결정은 앞에 도메인을 붙인다
PRE = '차수|1차|전제|IM|AI|MY|DG|AD|BT|NT|CM|SY|ST|WC|CL|PM|DC|IC|NS|PYC|PC|OC|C'
NUM = re.compile(rf'(?<![A-Za-z0-9-])({PRE})-(\d+)(?:~(?:\1-)?(\d+))?(?![\d-])')
AXN = re.compile(r'(선행|회원|상품|주문|결제|배송|재고) ?(?:결정 ?)?(\d{1,2}(?:-\d{1,2})?)(?= [A-F](?![A-Za-z])|번| \(|\)|$| 분류어)')
WORD = re.compile(r'변경|바꾼|바꾸|바꿨|바꿈|바뀌|바뀐|보완|대신한|재확인|뒤집')


# 번호를 옮긴 기록, 질문 목록, 답 묶음은 결정이 바뀐 것이 아니다
NOISE = re.compile(r'질문 때 번호|질문 목록|질문 번호|번호를 (밀|옮|바꿈|바꿔)|번호가 겹|번호와 겹|먼저 써서|\\+\\d+ ?해서|답 "[a-d, /]+"')
JUDGE = 'docs/개발기록/결정연결_확인.tsv'   # 사람이 뽑힌 문장을 읽고 내린 판단 (앞 결정, 뒤 결정, 바뀜·바뀌지 않음, 까닭)


def text(h):
    h = re.sub(r'<(style|head)\b.*?</\1>', '', h, flags=re.S)
    h = re.sub(r'</?(p|tr|td|th|li|h\d|div|table|br)\b[^>]*>', '\n', h)
    return html.unescape(re.sub(r'<[^>]+>', '', h))


def drop(h):
    """고르지 않은 선택지 줄을 뺀다 ("이 안이면 …을 바꾼다"는 문장이 실제로 바뀐 것처럼 잡히지 않게). 고른 줄은 배경색이나 chosen 표시가 있다."""
    if not re.search(r'<tr (?:style="background:#e3eefb"|class="chosen")', h):
        return h
    return re.sub(r'<tr>\s*<td[^>]*>(?:<b>)?[A-F](?:</b>)?</td>.*?</tr>', '', h, flags=re.S)


def cut(s, a, b):
    """a~b 구간. 끝에서 번호가 잘리지 않게 넓힌다('IM-848'이 'IM-8'이 되지 않게)."""
    a, b = max(0, a), min(len(s), b)
    while a > 0 and re.match(r'[A-Za-z0-9-]', s[a - 1]):
        a -= 1
    while b < len(s) and re.match(r'[A-Za-z0-9-]', s[b]):
        b += 1
    return s[a:b]


def nums(s):
    """글에 나온 결정 번호 (범위 'IC-471~IC-475'는 펼친다)."""
    out = []
    for p, a, b in NUM.findall(s):
        out += [f'{p}-{i}' for i in range(int(a), int(b) + 1)] if b and int(a) < int(b) <= int(a) + 60 else [f'{p}-{int(a)}']
    for d, n in AXN.findall(s):
        k = n.split('-')[0] if d in ('선행', '회원', '상품') else n
        out.append(f'{d} {k}')
    return list(dict.fromkeys(out))


def git(*a):
    return subprocess.run(['git', '-c', 'core.quotepath=off', *a], cwd=ROOT, capture_output=True, text=True, check=True).stdout


def first_seen(path, ids):
    """번호가 원문 파일에 처음 나온 커밋의 날짜."""
    left, got = set(ids), {}
    for l in git('log', '--reverse', '--format=%H %cs', '--', path).split('\n'):
        if not l or not left:
            continue
        h, day = l.split()
        r = subprocess.run(['git', 'show', f'{h}:{path}'], cwd=ROOT, capture_output=True, text=True)
        have = set(re.findall(r"['(]((?:%s|R|M)-\d+)'" % PRE, r.stdout))
        for i in left & have:
            got[i] = day
        left -= have
    return got


def main():
    tmp = tempfile.mkdtemp(prefix='dlinks')
    pdf = {}
    for r, _, fs in os.walk(os.path.join(ROOT, 'docs/pdf/결정')):
        for f in fs:
            if f.endswith('.pdf') and not f.startswith('._') and 'chatgpt' not in nf(r):
                pdf[nf(f)[:-4]] = nf(os.path.relpath(os.path.join(r, f), ROOT))

    def run(name):
        g, args, _ = SPLIT[name] if name in SPLIT else (RECORD[name], [], '') if name in RECORD else ('decision_change/chg.py', [], '')
        o = os.path.join(tmp, name)
        os.makedirs(o)
        subprocess.run([sys.executable, '-B', P + g, *args, o + '/r.html' if name in RECORD else o], cwd=ROOT, check=True, capture_output=True)
        return name
    with concurrent.futures.ThreadPoolExecutor(3) as ex:
        list(ex.map(run, [*SPLIT, *RECORD, 'chg']))

    R = collections.OrderedDict()   # 번호 → dict(day, basis, title, src, pdf, text, notice)
    used = set()
    for name, (_, _, src) in SPLIT.items():
        for path in sorted(os.path.join(r, f) for r, _, fs in os.walk(os.path.join(tmp, name)) for f in fs):
            f = os.path.basename(path)
            if not f.endswith('.html') or f == 'patterns.html':
                continue
            stem = nf(f)[:-5]
            assert stem in pdf, f'PDF가 없는 결정: {stem}'
            used.add(stem)
            h = open(path, encoding='utf-8').read()
            raw = stem.split('_')[1]
            m = re.match(r'([A-Z]+)-0*(\d+)((?:-\d+)?)$', raw)
            if m and m[1] != 'T':
                no = f'{m[1]}-{m[2]}{m[3]}'
            else:
                no = re.sub(r'(?<!\d)0+(?=\d)', '', raw)
                no = f'{AXIS[name]} {no}' if name in AXIS else no
            hd = [re.sub(r'\s+', ' ', text(x)).strip() for x in re.findall(r'<h[12]\b.*?</h[12]>', h, re.S)]
            ti = re.sub(r'^\S*\d\.? ', '', hd[1] if len(hd) > 1 and re.match(r'결정|.*(기록|도메인 결정)$', hd[0]) else hd[0]) if hd else ''
            meta = re.search(r'class="meta"[^>]*>(.*?)</', h, re.S)
            days = re.findall(r'2026-\d\d-\d\d(?:~\d\d)?', text(meta[1])) if meta else []
            t = text(h)
            nt = text('\n'.join(re.findall(r'<div[^>]*>(?:<b>)?변경 안내.*?</div>(?:<p>.*?</p>)?', h, re.S)))
            loc = P + (src if src != 'prd_decision' else 'prd_decision/data1~3.py')
            if name in ('ordd', 'payd'):
                loc = P + src + '/' + raw + '.md'
                assert os.path.exists(os.path.join(ROOT, loc)), loc
            assert no not in R, no
            ti = re.sub(rf'^.*?결정 {re.escape(no.split()[-1])}\. ?', '', ti)
            R[no] = dict(day=days[-1] if days else '자료 부족', basis='결정 PDF', title=ti, src=loc, pdf=pdf[stem], text=t, pick=text(drop(h)), notice=nt)
    col = []   # 상품·회원 기록 요약표의 마지막 칸: 뒤 결정이 스스로 적은 "[변경] 앞 결정" (앞 결정, 뒤 결정, 글)
    for name, src in RECORD.items():
        h = open(os.path.join(tmp, name, 'r.html'), encoding='utf-8').read()
        for tr in re.findall(r'<tr>(.*?)</tr>', h, re.S):
            td = [re.sub(r'\s+', ' ', text(x)).strip() for x in re.findall(r'<td[^>]*>(.*?)</td>', tr, re.S)]
            if len(td) > 3 and re.fullmatch(r'(?:C|PC|OC|PYC)-\d+(?: 재확인)?', td[0]) and re.search(r'\[(변경|보완)\]', td[-1]):
                col += [(a, td[0].split()[0], td[-1]) for a in nums(td[-1])]
        parts = re.split(r'(?=<h[2-4][^>]*>\s*(?:<[^>]+>\s*)*(?:C|PC|OC|PYC|R|M)-\d+(?: 재확인)?\.)', h)[1:]
        got = collections.OrderedDict()
        for q in parts:
            hd, body = q.split('</h', 1)
            m = re.match(r'\s*((?:C|PC|OC|PYC|R|M)-\d+)( 재확인)?\. ?(.*)', re.sub(r'\s+', ' ', text(hd)))
            no = ('상품 ' if m[1][:2] in ('R-', 'M-') else '') + m[1]
            if no in got:
                got[no]['text'] += '\n' + text(body)
                got[no]['pick'] += '\n' + text(drop(body))
            else:
                got[no] = dict(title=m[3].strip(), text=text(body), pick=text(drop(body)))
        seen = first_seen(P + src, [k.split()[-1] for k in got])
        for no, d in got.items():
            td = re.search(r'\((2026-\d\d-\d\d)\)$', d['title'])   # 제목 끝에 결정한 날을 적은 것
            R[no] = dict(day=td[1] if td else seen.get(no.split()[-1], '자료 부족'), basis='제목에 적힌 날' if td else '원문이 처음 올라간 날', src=P + src,
                         pdf='docs/pdf/테이블_컬럼/' + RECORD_PDF[name], notice='', **d)
    # 명명 (PDF 하나에 모두). 제목 칸에는 고른 안과 확정 내용의 첫 문장
    sys.path.insert(0, os.path.join(ROOT, P, 'naming'))
    src = open(os.path.join(ROOT, P, 'naming/build.py'), encoding='utf-8').read()
    q = r"'((?:[^'\\]|\\.)*)'"
    ns = {}
    for m in re.finditer(rf"\(\(?'(NS-\d+)', *(?:\d+, *'[^']*', *'([^']*)', *)?{q}", src):   # (번호, [원문 번호, 질문, 고른 안,] 제목이나 확정 내용
        ns.setdefault(m[1], (m[2] or '', m[3]))
    allns = sorted({int(x) for x in re.findall(r"'NS-(\d+)'", src)})
    seen = first_seen(P + 'naming/build.py', [f'NS-{i}' for i in allns])
    for i in allns:
        no = f'NS-{i}'
        c, d = ns.get(no, ('', '제목은 원문에서 볼 것'))
        R[no] = dict(day=seen.get(no, '자료 부족'), basis='원문이 처음 올라간 날', title=(f'고른 안 {c}: ' if c else '') + d.split('. ')[0][:150],
                     src=P + 'naming/build.py, naming/orig', pdf='docs/pdf/결정/명명규칙결정/명명규칙_결정기록.pdf', notice='', text='')
    # 기존 결정과의 관계 표: (기존 결정, 내용, 유지·변경·보완·정정, 바뀐 내용, 명명 번호)
    rel = [(m[1], m[3], m[5]) for m in re.finditer(rf"^ *\({q}, {q}, {q}, {q}, {q}\)", src, re.M) if re.search('변경|보완|정정|대체', m[3])]
    # 선행 17개, 회원 47개: 원문 없음(PDF만). 변경 안내는 decision_change
    note = collections.defaultdict(str)
    for f in os.listdir(os.path.join(tmp, 'chg')):
        m = re.match(r'chg([A-Z]?)(\d\d)\.html', f)
        if m:   # W, Z는 회원의 나중 안내, 다른 글자는 선행
            who = '회원' if m[1] in ('', 'W', 'Z') else '선행'
            note[f'{who} {int(m[2])}'] += '\n' + text(open(os.path.join(tmp, 'chg', f), encoding='utf-8').read())
    for stem, p in sorted(pdf.items()):
        m = re.match(r'(선행|회원)결정_(\d\d)_(.*)', stem)
        if m:
            used.add(stem)
            no = f'{m[1]} {int(m[2])}'
            R[no] = dict(day={'선행': '2026-11-21', '회원': '자료 부족'}[m[1]], basis='선행 결정 확정일(CLAUDE.md)' if m[1] == '선행' else '원본이 없어 PDF에서만 볼 수 있음',
                         title=m[3], src='원본 없음 (PDF만, 변경 안내는 ' + P + 'decision_change/chg.py)', pdf=p, text='', notice=note.pop(no, ''))
    assert not note, list(note)
    rest = sorted(set(pdf) - used - {s for s in pdf if s.startswith('명명규칙_')})
    assert not rest, rest[:10]
    # 상품 축 결정 53개는 PDF에 변경 안내가 없고 축별 문서에만 있다
    ax = open(os.path.join(ROOT, P, 'axes/prd.py'), encoding='utf-8').read()
    for k, v in re.findall(r"^    '(\d+)': '((?:[^'\\]|\\.)*)'", ax[ax.index('CHG = {'):], re.M):
        if f'상품 {k}' in R:
            R[f'상품 {k}']['axis'] = v

    num = lambda k: [int(x) for x in re.findall(r'\d+', k.split('-', 1)[1] if re.match(r'1차-', k) else k)]
    kind = lambda k: re.match(r'1차|[^\d-]+', k)[0]
    R = collections.OrderedDict((k, d) for g in dict.fromkeys(map(kind, R)) for k, d in sorted(((k, d) for k, d in R.items() if kind(k) == g), key=lambda x: num(x[0])))
    before = lambda a, b: kind(a) == kind(b) and num(a) < num(b)   # 같은 갈래에서 a가 b보다 앞 번호
    late = lambda a, b: a in R and b in R and a != b and (R[b]['day'][:10] >= R[a]['day'][:10] or '자료 부족' in (R[a]['day'], R[b]['day']))
    judged = {}
    if os.path.exists(os.path.join(ROOT, JUDGE)):
        judged = {(c[0], c[1]): c[2] for l in open(os.path.join(ROOT, JUDGE), encoding='utf-8').read().split('\n')[1:] if l for c in [l.split('\t')]}
    known, maybe = collections.defaultdict(dict), collections.defaultdict(dict)
    for no, d in R.items():
        def add(s, why):
            for n in nums(s):
                # 같은 번호 갈래에서 앞 번호는 뒤에 바뀐 것일 수 없다
                if late(no, n) and not before(n, no):
                    known[no].setdefault(n, why)
        for a, _, b in rel:
            if no in nums(a.replace('선행결정', '선행')):
                add(b, '명명 기록의 관계 표')
        own = {'IC': '재고', 'DC': '배송'}.get(kind(no).strip(), kind(no).strip())   # 안내 상자의 "8-2 C"는 같은 도메인의 축 결정
        add(re.sub(r'(?<![\w-])(\d{1,2}-\d{1,2})(?= [A-F](?![A-Za-z]))', own + r' \1', d['notice']) if own in AXIS.values() else d['notice'], '첫 쪽 변경 안내')
        if d['notice'].strip() and not known[no]:
            known[no]['번호 없음'] = '첫 쪽 변경 안내(사용자 지시 등, 내용은 PDF 첫 쪽)'
        add(d.get('axis', ''), '축별 문서의 변경 안내')
        for s in re.findall(r'\[(?:변경|보완)\][^\n\[]*', d['text']):
            add(s, '원문의 [변경]·[보완] 표시')
    for no, d in R.items():
        done = False   # 답을 받은 뒤의 글(반영)인가
        for s in re.split(r'\n|(?<=[다요음함됨])\. ', d.get('pick', '')):
            done = done or '사용자 답변' in s
            if NOISE.search(s):
                continue
            for m in WORD.finditer(s):   # 바꿈을 뜻하는 말의 바로 앞(45자)이나 뒤(15자)에 나온 번호만
                for n in nums(cut(s, m.start() - 45, m.end() + 15)):
                    if late(n, no) and no not in known[n] and not before(no, n):
                        if (n, no) in judged:
                            if judged[n, no] == '바뀜':
                                known[n].setdefault(no, '사람이 읽고 확인')
                        else:
                            maybe[n].setdefault(no, ('반영: ' if done else '') + re.sub(r'\s+', ' ', s[max(0, m.start() - 110):m.end() + 60]))
    for a, no, t in col:
        if late(a, no) and no not in known[a] and not before(no, a):
            if judged.get((a, no)) == '바뀜':
                known[a].setdefault(no, '사람이 읽고 확인')
            elif (a, no) not in judged:
                maybe[a][no] = '뒤 결정의 바꾼 결정 칸: ' + t[:200]
    for (a, no), v in judged.items():   # 사람이 본문을 읽고 "바뀜"으로 적은 짝은 위의 규칙에 걸리지 않아도 잇는다
        if v == '바뀜':
            if a in R and no in R:
                known[a].setdefault(no, '사람이 읽고 확인')
                maybe[a].pop(no, None)
            else:
                print('판단 파일의 번호가 목록에 없음:', a, no)
    other = collections.defaultdict(list)   # 9번이 11-21 대화에서 뽑은 목록 (docs/개발기록/추천과다른선택_1121.tsv)
    for l in open(os.path.join(ROOT, 'docs/개발기록/추천과다른선택_1121.tsv'), encoding='utf-8').read().split('\n')[1:]:
        c = l.split('\t')
        if len(c) > 3 and re.match(r'\d', c[1]):
            other[f"{c[0][:2]} {re.match(r'[0-9]+', c[1])[0]}"].append(f'{c[1]} (추천 {c[2]} → {c[3]})')
    lost = [k for k in other if k not in R]
    assert not lost, lost
    cell = lambda s: re.sub(r'\s+', ' ', s).strip()
    os.makedirs(os.path.join(ROOT, os.path.dirname(OUT)), exist_ok=True)
    with open(os.path.join(ROOT, OUT), 'w', encoding='utf-8') as f:
        f.write('\t'.join(['결정 번호', '날짜', '날짜 근거', '제목', '원문 위치', 'PDF 경로', '뒤에 바뀐 결정 번호', '이은 근거', '확인 필요 (바뀌었을 수 있음)', '추천과 다르게 고른 세부 (선행·회원, 11-21)']) + '\n')
        for no, d in R.items():
            f.write('\t'.join([no, d['day'], d['basis'], cell(d['title']), d['src'], d['pdf'], ', '.join(known[no]),
                               ', '.join(dict.fromkeys(known[no].values())), ', '.join(maybe[no]), ', '.join(other[no])]) + '\n')
    if '--why' in sys.argv:   # 확인 필요로 뽑힌 문장을 파일로 (판단할 때만)
        with open(sys.argv[sys.argv.index('--why') + 1], 'w', encoding='utf-8') as f:
            for no in R:
                for k, v in maybe[no].items():
                    f.write('\t'.join([no, k, cell(R[no]['title'])[:40], v]) + '\n')
    c = collections.Counter(d['day'] for d in R.values())
    print('결정', len(R), '| 바뀐 결정이 이어진 것', sum(bool(v) for v in known.values()), '| 확인 필요만 있는 것',
          sum(bool(maybe[k]) and not known[k] for k in R), '| 날짜 자료 부족', c['자료 부족'], '| 제목 빈 것', sum(not d['title'] for d in R.values()))
    miss = {n for d in R.values() for s in (d['notice'], d['text']) for n in nums(s)} - set(R)
    print('글에 나오지만 목록에 없는 번호', len(miss), sorted(miss)[:30])


main()
