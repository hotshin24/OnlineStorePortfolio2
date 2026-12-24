"""1차 공통코드 문서 (2026-12-20 사용자 지시 "11_공통 컬럼정의서처럼 1차만 따로 만들어줘. 1차에서는 관련 정보는 삭제해줘.").
도메인 공통코드 문서(cmm.html, 도메인 cmm.py 출력)에서 1차 DB에 넣는 그룹·값만 남긴다. 1차 기준은 Flyway 공통코드 시드
V18~V25(ddl/codes.py 출력)에 들어간 CODE_GROUP_ID·CODE_ID다(문서마다 차수 칸 모양이 달라 시드로 통일).
값 설명 칸의 "관련 정보" 상자를 뺀다. 안 넣는 것: 검토 방법 상자, 확인이 필요한 사항, 회원 문서 1장 테이블 구조, 값을 두지 않는 컬럼 표.
번호(CODE_GROUP_ID, CODE_ID)와 장 번호는 전체 문서 그대로다.
사용: python3 tools/pdfgen/util/cmmcode_p1.py <문서 이름> <전체 문서 파일 이름> <출력.html> <cmm.html> [<cmm.html> ...]   (묶음은 부 순서대로)
  → swift util/wkpdf.swift <html> <pdf> landscape 12 10
"""
import glob, html, os, re, sys

ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__)))))


def seed_ids():
    g, c = set(), set()
    for f in sorted(glob.glob(os.path.join(ROOT, 'db', 'migration', 'V*__code_*.sql'))):
        s = open(f, encoding='utf-8').read()
        for m in re.finditer(r'INSERT INTO (SYS_CODE_GROUP|SYS_CODE) \(([A-Z0-9_, ]+)\) VALUES\n(.*?);\n', s, re.S):
            assert m.group(2).startswith('CODE_GROUP_ID' if m.group(1) == 'SYS_CODE_GROUP' else 'CODE_ID'), m.group(2)[:40]
            (g if m.group(1) == 'SYS_CODE_GROUP' else c).update(int(x) for x in re.findall(r'^\((\d+),', m.group(3), re.M))
    assert g and c
    return g, c


GROUPS, CODES = seed_ids()
TD = re.compile(r'<t[dh][^>]*>.*?</t[dh]>', re.S)


def txt(x):
    return html.unescape(re.sub(r'<[^>]+>', '', x)).strip()


def filt(tb, stat):
    """표 하나 → (거른 표 또는 '', 남은 행 수)"""
    trs = re.findall(r'<tr[^>]*>.*?</tr>', tb, re.S)
    head = re.sub(r'\s+', '', txt(TD.findall(trs[0])[0]))
    ids = GROUPS if ('GROUP' in head or head.startswith('그룹ID')) else CODES if head.startswith('CODE_ID') else None
    if ids is None:
        stat['drop'].append(head[:20]); return '', 0
    keep = []
    for tr in trs[1:]:
        v = txt(TD.findall(tr)[0])
        assert v.isdigit(), ('번호 없는 행', v[:40])
        if int(v) in ids: keep.append(tr); stat['g' if ids is GROUPS else 'c'].add(int(v))
    if not keep: return '', 0
    return tb[:tb.index(trs[0])] + trs[0] + ''.join(keep) + '</table>', len(keep)


def section(p, stat):
    p = re.sub(r'<div class="rel"><div class="rh">관련 정보</div><ul>.*?</ul></div>', '', p, flags=re.S)
    assert '관련 정보' not in p
    pieces = re.split(r'(<h3.*?</h3>|<table.*?</table>)', p, flags=re.S)
    out, pend, n = [], None, 0
    for x in pieces:
        if x.startswith('<h3'):
            pend = [x]; continue
        if x.startswith('<table'):
            t, k = filt(x, stat); n += k
            if pend is not None:
                if k: out += pend + [t]
                pend = None
            elif k: out.append(t)
            continue
        if pend is not None: pend.append(x)
        else: out.append(x)
    if pend is not None: out += pend
    s = ''.join(out)
    for _ in range(3): s = re.sub(r'<div style="page-break-inside:avoid">\s*</div>', '', s)
    return s, n


def build(s, stat):
    body = s[s.index('<body'):s.index('</body>')]
    out = []
    for p in re.split(r'(?=<h2[^>]*>)', body)[1:]:
        h = txt(re.match(r'<h2[^>]*>(.*?)</h2>', p, re.S).group(1))
        if h.startswith('확인이 필요한') or '테이블 구조' in h: continue
        b, n = section(p, stat)
        if n: out.append(b if out else re.sub(r'<h2 class="g(?: t| pb)+"', '<h2 class="g"', b, count=1))  # 첫 장 앞 빈 쪽 막음
    return ''.join(out)


if __name__ == '__main__':
    name, full, dst, srcs = sys.argv[1], sys.argv[2], sys.argv[3], sys.argv[4:]
    styles, body, stat = [], [], {'g': set(), 'c': set(), 'drop': []}
    for i, f in enumerate(srcs):
        s = open(f, encoding='utf-8').read()
        for x in re.findall(r'<style[^>]*>(.*?)</style>', s, re.S):
            if x not in styles: styles.append(x)
        b = build(s, stat)
        if not b: continue
        if len(srcs) > 1:
            ko = re.sub(r'^.*— *| *(도메인)? 코드 \(제안\)$', '', txt(re.search(r'<h1>(.*?)</h1>', s, re.S).group(1))).replace(' 도메인 자체', '')
            b = f'<div class="{"np" if body else ""}"><div class="part">{html.escape(ko)}</div>{b}</div>'
        body.append(b)
    head = (f'<h1>공통코드 (SYS_CODE) — {name} 코드 (1차)</h1><div class="meta">자체 브랜드 패션 온라인몰 DB 설계 · MySQL 8.4 LTS · 2026-12-20 · '
            f'1차 코드 그룹 {len(stat["g"])}개 (다른 도메인 그룹 재사용 포함) · 1차 코드 값 {len(stat["c"])}개 (정책값 포함) · 1차 DB에 넣는 행(Flyway 공통코드 시드 V18~V25·V27·V29·V32)만 싣는다. '
            f'관련 정보·검토 방법·확인 사항은 전체 문서(<code>{full}</code>)에 있다. 번호는 전체 문서와 같다.</div>')
    css = '.np{page-break-before:always;break-before:page} .part{color:#fff;background:#555;font-size:9pt;padding:2px 8px;margin:0 0 4px}'
    open(dst, 'w', encoding='utf-8').write('<!DOCTYPE html><html lang="ko"><head><meta charset="utf-8"><title>공통코드 ' + name + ' (1차)</title>'
        + ''.join(f'<style>{x}</style>' for x in styles) + f'<style>{css}</style></head><body>' + head + ''.join(body) + '</body></html>')
    print(name, '그룹', len(stat['g']), '값', len(stat['c']), '뺀 표', stat['drop'])
