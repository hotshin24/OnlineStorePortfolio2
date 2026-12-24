# 정의서·테이블 이름 문서의 "만든 것 / 아직 설계인 것" 문장 (2026-12-25, 10번 세션).
# db/migration의 CREATE TABLE을 읽어 정하므로, DB에 테이블이 더해지면 문장도 바뀐다. 각 render.py가 page = build_state.wrap(page, T)로 쓴다.
import glob, os, re

ROOT = os.path.abspath(os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', '..', '..'))
# 만들었지만 이름을 따로 확정받지 않은 테이블 (docs/db/naming/README.md: 기존 86개는 NS-27~NS-91로 확정, 뒤에 1차가 된 5개는 이름 검토 없이 공통 칸만 맞춤)
UNCONFIRMED = {'CLM_CLAIM', 'CLM_CLAIM_ITEM', 'CLM_CLAIM_SETTLEMENT', 'CLM_CLAIM_STATUS_HIST', 'MBR_DELIVERY_ADDRESS'}
_B = None


def built():
    global _B
    if _B is None:
        _B = set()
        for f in glob.glob(os.path.join(ROOT, 'db', 'migration', 'V*.sql')):
            _B |= set(re.findall(r'^CREATE TABLE (\w+)', open(f, encoding='utf-8').read(), re.M))
        assert len(_B) > 80, 'db/migration을 읽지 못함'
    return _B


def state(names):
    names = list(dict.fromkeys(names)); a = [n for n in names if n in built()]
    return a, [n for n in names if n not in built()]


def sentence(names):
    a, b = state(names); s = []
    if a:
        s.append((f'이 문서의 테이블 {len(a)}개는' if not b else f'테이블 {len(names)}개 가운데 {len(a)}개는') + ' DB에 만들어져 있다(<code>db/migration</code>). ' + ('이름은 아직 확정받지 않은 후보다.' if set(a) <= UNCONFIRMED else '테이블 이름과 칸 이름은 사용자가 확정했다' + (f'(뒤에 1차가 된 {", ".join(f"<code>{n}</code>" for n in a if n in UNCONFIRMED)}만 후보).' if set(a) & UNCONFIRMED else '.')))
    if b:
        s.append((f'이 문서의 테이블 {len(b)}개는 모두' if not a else f'나머지 {len(b)}개는') + ' <b>설계만 있고 DB, 서버, 화면에는 아직 없다.</b> 이름과 칸은 <b>제안</b>이다.')
    return ' '.join(s)


def mark(h, names):
    a, b = state(names); s = sentence(names)
    h = h.replace('테이블 이름과 모든 컬럼은 <b>제안</b>이다.', s)
    h = h.replace('아직 사용자가 확정한 행은 없다.', '확정 칸은 사용자가 직접 체크하는 칸이고, 아직 체크한 행은 없다.')
    h = h.replace('테이블 이름과 컬럼 모두 제안', f'DB에 만든 테이블 {len(a)}개, 설계만 있는 테이블 {len(b)}개')
    h = h.replace('인덱스·제약 (제안)', '인덱스·제약')
    h = h.replace('물리명, 논리명, 설명 모두 후보 (확인 칸으로 검토)', f'DB에 만든 테이블 {len(a)}개, 설계만 있는 테이블 {len(b)}개')
    if a:
        h = re.sub(r'(<h1>[^<]*?) \(제안\)</h1>', r'\1</h1>', h)
        k = '' if not b else ' (만들지 않은 것은 후보)'
        h = h.replace('물리명 (후보)</th>', f'물리명{k}</th>').replace('논리명 (제안)</th>', '논리명</th>')
    if a: h = h.replace('테이블 이름(후보)은 체크하지', '테이블 이름은 체크하지').replace('(테이블 이름은 비움,', '(테이블 이름 칸은 비움,')
    if s not in h:      # 테이블 이름 문서: 첫 안내 상자의 "확정한 행은" 앞
        h = h.replace('확정한 행은 <b>확정</b> 칸에', s + ' 확정한 행은 <b>확정</b> 칸에', 1)
    for n in b:         # 테이블마다: 제목 아래 정보 표의 차수 줄
        m = re.search(r'<h2[^>]*>\d+\. ' + n + r'</h2>', h)
        if not m: continue
        nx = h.find('<h2', m.end()); j = h.find('<tr><td>차수</td><td>', m.end())
        if j >= 0 and (nx < 0 or j < nx):
            e = h.find('</td></tr>', j)
            h = h[:e] + ' · <b>설계만 있고 아직 만들지 않음</b>' + h[e:]
    return h


def wrap(page, T):
    names = [t['t'] if isinstance(t, dict) else t for t in T]
    return lambda title, body, *x, **k: mark(page(title, body, *x, **k), names)


# ---- 공통코드 문서: 값이 DB에 들어 있는지 (db/migration의 SYS_CODE 시드에서 CODE_ID를 읽음)
_C = None


def seeded():
    global _C
    if _C is None:
        _C = set()
        for f in glob.glob(os.path.join(ROOT, 'db', 'migration', 'V*.sql')):
            for m in re.finditer(r'INSERT INTO SYS_CODE \([^;]*?VALUES\n(.*?);\n', open(f, encoding='utf-8').read(), re.S):
                _C |= set(re.findall(r'^\((\d+),', m.group(1), re.M))
        assert len(_C) > 1500, '공통코드 시드를 읽지 못함'
    return _C


def codes_file(path):
    h = open(path, encoding='utf-8').read()
    ids = set(re.findall(r'<td[^>]*>\s*(?:<code>)?(1\d{5})(?:</code>)?\s*</td>', h)); n, k = len(ids), len(ids & seeded())
    if not n: return
    s = (f'이 문서의 코드 값 {n}개는 모두 DB에 들어 있다.' if k == n else
         f'이 문서의 코드 값 {n}개는 모두 <b>설계만 있고 DB에는 아직 없다.</b>' if not k else
         f'이 문서의 코드 값 {n}개 가운데 {k}개가 DB에 들어 있고, 나머지 {n - k}개는 <b>설계만 있다.</b>')
    if k: s += ' DB의 번호는 이 문서의 번호와 같다(<code>db/migration</code>의 공통코드 파일).'
    a = '<b>검토 방법</b><br>'
    if a not in h: return   # AI 문서는 검토 방법 상자가 없고, 머리글에 만든 파일을 이미 적었다
    h = h.replace(a, a + '· ' + s + '<br>')
    if k:
        h = h.replace('<b>ID 값은 가상 값이다</b> <span class="warn">[가정]</span>', '<b>번호를 매긴 방법</b> (설계 때 정했고, DB에 넣은 값도 이 번호를 쓴다)' + ('. 아래의 시퀀스와 옛 파일 번호는 Oracle로 설계할 때의 가정이고, 지금은 시드 파일이 번호를 직접 넣는다 (CM-9 A)' if 'SEQ_CMM_CODE' in h else ''))
        h = re.sub(r'(<h1>[^<]*?) \(제안\)</h1>', r'\1</h1>', h)
    h = h.replace(' · 그룹과 값은 모두 제안', '')
    open(path, 'w', encoding='utf-8').write(h)
