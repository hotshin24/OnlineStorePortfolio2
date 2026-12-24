"""설계 점검표의 1차 테이블 숫자(design_facts.json)를 다시 만든다 (2026-12-19 nif 계정, 1차 테이블 83 → 86 뒤).

사용: python3 tools/pdfgen/checklist/design_facts.py
  1차 테이블 = ddl/model.py가 읽는 1차 테이블 + 분리 보관 SYS_PII_ARCHIVE(SY-80 A로 1차, DDL은 구현 넘김)
  on/off   = 정의서 엑셀(docs/pdf/테이블_컬럼/*/…컬럼정의서….xlsx)에서 차수가 1차인 컬럼·값·제약 행의 확정 칸 체크/빈 칸
  biz      = 공통 컬럼(개인정보 보유 4·시스템 6·논리 삭제 3)을 뺀 컬럼 수
  td       = 테스트 데이터 행 수(testdata/rows.py)
  nm, d    = 테이블 이름 확정 표시(사용자가 정함)와 도메인 키(운영 기반 부는 ntf·stat 등): 이미 있던 값을 지킨다. 새 테이블은 ☐, 정의서 폴더 키
엑셀은 openpyxl 없이 zip XML로 읽는다. 시트 이름은 31자에서 잘리므로 앞부분으로 맞춘다.
"""
import html, json, os, re, sys, unicodedata, zipfile

HERE = os.path.dirname(os.path.abspath(__file__)); G = os.path.dirname(HERE); ROOT = os.path.dirname(os.path.dirname(G))
sys.path[:0] = [os.path.join(G, 'ddl'), os.path.join(G, 'testdata'), G]
import model
FOLDER_D = {'cols': 'cmm'}   # 정의서 폴더 키 (design.py DOM과 같음)
EXTRA = [('sys', 'SYS_PII_ARCHIVE')]
COMMON = {'PII_RETENTION_REASON_CD', 'PII_RETENTION_BASE_DT', 'PII_RETENTION_END_DT', 'PII_PURGED_AT', 'CREATED_BY_TYPE_CD', 'CREATED_BY', 'CREATED_AT',
          'UPDATED_BY_TYPE_CD', 'UPDATED_BY', 'UPDATED_AT', 'DELETED_BY_TYPE_CD', 'DELETED_BY', 'DELETED_AT'}


def nfc(s):
    return unicodedata.normalize('NFC', s)


def workbooks():
    d = os.path.join(ROOT, 'docs/pdf/테이블_컬럼')
    for x in os.listdir(d):
        p = os.path.join(d, x)
        if os.path.isdir(p):
            for y in os.listdir(p):
                if not y.startswith('._') and nfc(y).endswith('.xlsx') and '컬럼정의서' in nfc(y) and '컬럼정의서_1차' not in nfc(y):
                    yield os.path.join(p, y)


def sheets(path):
    z = zipfile.ZipFile(path)
    ss = []
    if 'xl/sharedStrings.xml' in z.namelist():
        for si in re.findall(r'<si>(.*?)</si>', z.read('xl/sharedStrings.xml').decode(), re.S):
            ss.append(html.unescape(''.join(re.findall(r'<t[^>]*>(.*?)</t>', si, re.S))))
    rel = z.read('xl/_rels/workbook.xml.rels').decode()
    rels = {}
    for m in re.finditer(r'<Relationship ([^>]*)/?>', rel):
        a = dict(re.findall(r'(\w+)="([^"]*)"', m.group(1)))
        rels[a['Id']] = a['Target']
    out = {}
    for n, rid in re.findall(r'<sheet [^>]*name="([^"]*)"[^>]*r:id="([^"]*)"', z.read('xl/workbook.xml').decode()):
        t = rels[rid].lstrip('/'); t = t if t.startswith('xl/') else 'xl/' + t
        rows = []
        for r in re.findall(r'<row[^>]*>(.*?)</row>', z.read(t).decode(), re.S):
            cells = []
            for a, b in re.findall(r'<c ([^>]*?)(?:/>|>(.*?)</c>)', r, re.S):
                v = re.search(r'<v>(.*?)</v>', b or ''); iv = re.search(r'<is>.*?<t[^>]*>(.*?)</t>', b or '', re.S)
                cells.append(ss[int(v.group(1))] if 't="s"' in a and v else html.unescape(iv.group(1)) if iv else v.group(1) if v else '')
            rows.append(cells)
        out[html.unescape(n)] = rows
    return out


def count(rows):
    on = off = biz = 0; hdr = None
    for r in rows:
        if not r or not any(r):
            continue
        if r[0] == 'No':
            hdr = r if any(h.startswith('확정') for h in r) else None
            continue
        if hdr is None:
            continue
        r = r + [''] * 12
        ci = next(i for i, h in enumerate(hdr) if h.startswith('확정')); pi = next(i for i, h in enumerate(hdr) if h.startswith('차수'))
        if hdr[1] == '물리명' and re.fullmatch(r'\d+-\d+', r[0]) and r[1] not in COMMON:
            biz += 1
        if r[pi].startswith('1차'):
            if r[ci].strip():
                on += 1
            else:
                off += 1
    return on, off, biz


def main():
    path = os.path.join(HERE, 'design_facts.json')
    old = {f['t']: f for f in json.load(open(path, encoding='utf-8'))}
    tabs = [('clm' if t['t'].startswith('CLM_') else FOLDER_D.get(folder, folder), t['t'], t['ko']) for _p, folder, _m, ts in model.load_all() for t in ts]
    for d, t in EXTRA:
        if any(x[1] == t for x in tabs):
            continue   # ddl/model.py ONLY에 들어가면 이미 있음
        tabs.append((d, t, old.get(t, {}).get('ko', t)))
    sh = {}
    for wb in workbooks():
        for k, rows in sheets(wb).items():
            name = k.split(' ', 1)[-1]
            sh.setdefault(name, rows)
    import rows as TD
    R = TD.R
    out = []
    for d, t, ko in tabs:
        hit = sh.get(t) or next((v for k, v in sh.items() if len(k) >= 25 and t.startswith(k)), None)
        assert hit, f'정의서 엑셀에 없음: {t}'
        on, off, biz = count(hit)
        out.append({'t': t, 'd': old.get(t, {}).get('d', d), 'ko': old.get(t, {}).get('ko', ko), 'biz': biz, 'on': on, 'off': off, 'td': len(R.get(t, [])), 'nm': old.get(t, {}).get('nm', '☐')})
    # 순서: 지금 파일 순서(정의서 순서)를 지키고, 새 테이블은 같은 도메인 마지막 테이블 뒤
    order = list(old)
    for f in out:
        if f['t'] not in old:
            last = max((i for i, t in enumerate(order) if old.get(t, {}).get('d') == f['d'] or t in [x['t'] for x in out if x['d'] == f['d'] and x['t'] not in old and x is not f]), default=len(order) - 1)
            order.insert(last + 1, f['t'])
    pos = {t: i for i, t in enumerate(order)}
    out.sort(key=lambda f: pos[f['t']])
    json.dump(out, open(path, 'w', encoding='utf-8'), ensure_ascii=False, indent=0)
    print(len(out), 'tables', sum(f['on'] for f in out), sum(f['off'] for f in out))


if __name__ == '__main__':
    main()
