"""1차 컬럼 정의서 (2026-12-20 사용자 지시 "컬럼 정의서를 1차만 따로 분리해서 만들어. 이 때 설명 열은 삭제하고 1-3-1처럼 코드 값 넣은 것도 삭제해.").
정의서 HTML(columns.html)에서 차수가 1차인 테이블과 행만 남기고, 컬럼 표의 설명 열과 코드 값 행(1-3-1 등)을 뺀다. 테이블마다 새 쪽에서 시작한다(같은 날 지시). 번호는 원래 정의서 그대로다.
안 넣는 것: 검토 방법 상자, 확인이 필요한 사항, 정책값, 코드 값 목록, 초기 데이터 표, 인덱스·제약 표(원래 정의서에 있음).
사용: python3 tools/pdfgen/util/colspec_p1.py <도메인 이름> <출력.html> <columns.html> [<columns.html> ...]   (묶음은 부 순서대로 여러 개)
  → wkpdf.swift <html> <pdf> landscape, colspec_xlsx.py <html> <xlsx> --p1
"""
import html, re, sys

COMMON = {'PII_RETENTION_REASON_CD', 'PII_RETENTION_BASE_DT', 'PII_RETENTION_END_DT', 'PII_PURGED_AT'} | {
    f'{a}_{b}' for a in ('CREATED', 'UPDATED', 'DELETED') for b in ('BY_TYPE_CD', 'BY', 'AT')}
TD = re.compile(r'<td[^>]*>.*?</td>', re.S)


def txt(x):
    return html.unescape(re.sub(r'<[^>]+>', '', re.sub(r'<span class="ps">[^<]*</span>', '', x))).strip()


def rows(t):
    return re.findall(r'<tr[^>]*>.*?</tr>', t, re.S)


def is_p1(tr):
    return bool(re.search(r'<td class="ph[^"]*">1차', tr))


def col_table(t):
    """컬럼 표: (표, 컬럼 이름 목록)"""
    out, names, grp = [], [], None
    for tr in rows(t)[1:]:
        c = TD.findall(tr)
        if re.match(r'<tr class="(grp|sys)', tr) and len(c) == 1:
            grp = re.sub(r'colspan="11"', 'colspan="10"', tr); continue
        if not re.fullmatch(r'\d+-\d+', txt(c[0])) or not is_p1(tr):
            continue
        assert len(c) == 11, (len(c), txt(tr)[:80])
        if grp: out.append(grp); grp = None
        names.append(re.search(r'<span class="ps">([^<]*)', c[1]).group(1))
        out.append(re.match(r'<tr[^>]*>', tr).group() + ''.join(c[:7] + c[8:]) + '</tr>')
    cg = ''.join(f'<col style="width:{w}%">' for w in (4.5, 22, 24, 11.5, 4, 11.5, 13.5, 3, 3, 3))
    th = ''.join(f'<th>{x}</th>' for x in ('No', '물리명', '논리명', '타입', 'NULL', '기본값', '제약', '확정', '차수', '메모'))
    return f'<table style="table-layout:fixed"><colgroup>{cg}</colgroup><tr>{th}</tr>{"".join(out)}</table>', names


def build(s):
    """정의서 하나 → (본문, 목차 행, {테이블: 컬럼})"""
    body = s[s.index('<body'):]
    parts = re.split(r'(?=<h2[^>]*>)', body)
    out, toc, cols, group = [], [], {}, None
    for p in parts:
        m = re.match(r'<h2([^>]*)>(.*?)</h2>', p, re.S)
        if not m: continue
        h = txt(m.group(2))
        if 'class="g' in m.group(1): group = m.group(0); continue
        t = re.fullmatch(r'(\d+)\. ([A-Z]{2,4}_[A-Z0-9_]+)', h)
        if not t: continue
        tb = re.findall(r'<table.*?</table>', p, re.S)
        info = tb[0]; ph = re.search(r'<td>차수</td><td>(.*?)</td>', info, re.S)
        if not txt(ph.group(1)).startswith('1차'): continue
        ct = next(x for x in tb if '<th>물리명</th>' in x)
        ctab, names = col_table(ct); cols[t.group(2)] = names
        g = group.replace(' pb', '') if group else ''; group = None
        out.append(f'<div class="np">{g}<h2>{m.group(2)}</h2>{info}{ctab}</div>')  # 테이블마다 새 쪽
        ko = re.search(r'<td>논리명</td>(<td>.*?</td>)', info, re.S).group(1); nc = sum(n in COMMON for n in names)
        toc.append(f'<tr><td class="n">{t.group(1)}</td><td class="p">{t.group(2)}</td>{ko}<td class="n">{len(names)-nc}</td><td class="n">{nc}</td><td class="n">{len(names)}</td></tr>')
    return ''.join(out), toc, cols


if __name__ == '__main__':
    name, dst, srcs = sys.argv[1], sys.argv[2], sys.argv[3:]
    styles, toc, body, cols = [], [], [], {}
    for f in srcs:
        s = open(f, encoding='utf-8').read(); b, t, c = build(s)
        for x in re.findall(r'<style[^>]*>(.*?)</style>', s, re.S):
            if x not in styles: styles.append(x)
        if not c: continue
        ko = re.sub(r' *컬럼 정의서.*', '', txt(re.search(r'<h1>(.*?)</h1>', s, re.S).group(1)))
        if len(srcs) > 1:
            t.insert(0, f'<tr class="grp"><td colspan="6">{html.escape(ko)}</td></tr>')
            b = b.replace('<div class="np">', f'<div class="np"><h1>{html.escape(ko)}</h1>', 1)
        toc += t; body.append(b); cols.update(c)
    n = sum(map(len, cols.values())); nc = sum(x in COMMON for v in cols.values() for x in v)
    cg = ''.join(f'<col style="width:{w}%">' for w in (5, 34, 37, 8, 8, 8))
    head = (f'<h1>{name} 컬럼 정의서 (1차)</h1><div class="meta">자체 브랜드 패션 온라인몰 DB 설계 · MySQL 8.4 LTS · 2026-12-20 · 1차 테이블 {len(cols)}개 · 1차 컬럼 {n}개 (업무 {n-nc} + 공통 {nc}) · '
            '컬럼 설명과 코드 값은 전체 정의서(컬럼정의서_검토용)에 있다. 번호는 전체 정의서와 같다.</div>'
            f'<h2>목차</h2><table style="table-layout:fixed"><colgroup>{cg}</colgroup><tr><th>No</th><th>테이블</th><th>논리명</th><th>업무 컬럼</th><th>공통 컬럼</th><th>합계</th></tr>{"".join(toc)}</table>')
    open(dst, 'w', encoding='utf-8').write('<!DOCTYPE html><html lang="ko"><head><meta charset="utf-8"><title>' + name + ' 컬럼 정의서 (1차)</title>'
        + ''.join(f'<style>{x}</style>' for x in styles) + '<style>.np{page-break-before:always;break-before:page}</style></head><body><div class="colspec">' + head + ''.join(body) + '</div></body></html>')
    import json; json.dump(cols, open(dst[:-5] + '.json', 'w'), ensure_ascii=False)
    print(name, '테이블', len(cols), '컬럼', n, '업무', n - nc)
