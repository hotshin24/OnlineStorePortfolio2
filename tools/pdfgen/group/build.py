# 묶음 문서 빌드 (2026-12-06 도메인 통합 DG-1~DG-8): 남은 13개 도메인을 묶음 4개로 합치고(DG-2 A), 묶음마다 문서 1벌(DG-6 B).
# 도메인 단일 출처(<도메인>/data.py)·도메인 생성기는 그대로 두고, 그 출력 HTML을 부(部)로 이어 붙여 묶음 문서를 만든다.
# 사용: python3 group/build.py <작업 폴더> [--install] [묶음 폴더 이름 ...]
#   작업 폴더 아래 <도메인 폴더>/code_ids_*.json·cmm.html이 먼저 있어야 한다(도메인 공통코드 생성기 cmm.py를 회원부터 차례로 돌린 결과).
#   --install: PDF·엑셀을 저장소 docs/ 아래 묶음 경로에 넣는다.
import sys, os, re, subprocess, html, unicodedata
H = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))  # tools/pdfgen
ROOT = os.path.dirname(os.path.dirname(H))
# (폴더 이름, 표시 이름, 영문, 묶음 접두어, 부 목록[(생성기 폴더, 작업 폴더, 한글 도메인, 옛 접두어, 결정 번호, 정책명세 모듈)])
GROUPS = [
 ('운영기반', '운영 기반', 'Operations Platform', 'SYS', [
   ('common', 'cmm', '공통코드', 'CMM', 'CM', 'common_content'), ('adm', 'adm', '관리자', 'ADM', 'AD', 'adm_content'),
   ('sys', 'sys', '시스템', 'SYS', 'SY', 'sys_content'), ('bat', 'bat', '배치', 'BAT', 'BT', 'bat_content'), ('ntf', 'ntf', '알림', 'NTF', 'NT', 'ntf_content'),
   ('stat', 'stat', '통계', 'SYS', 'ST', 'stat_content'),
   ('aidb', 'ai', 'AI', 'SYS', 'AI', 'ai_content')]),  # 통계 (2026-12-10 ST-1~ST-38, 통합 뒤 설계한 부)
 ('마케팅전시', '마케팅·전시', 'Marketing and Display', 'PRM', [('prm', 'prm', '프로모션', 'PRM', 'PM', 'prm_content'), ('dsp', 'dsp', '전시', 'PRM', 'PM', 'dsp_content'), ('rvw', 'rvw', '리뷰', 'RVW', 'PM', 'rvw_content')]),
 ('고객지원', '고객 지원', 'Customer Support', 'CLM', [('clm', 'clm', '클레임', 'CLM', 'CL', 'clm_content'), ('cs', 'cs', '고객센터', 'CLM', 'CL', 'cs_content')]),
 ('공급정산', '공급·정산', 'Supply and Settlement', 'SCM', [('wms', 'wms', '창고', 'WMS', 'WC', 'wms_content'),
   ('stl', 'stl', '정산', 'SCM', 'WC', 'stl_content'),  # 정산 (2026-12-12 WC-14~WC-66, 통합 뒤 설계한 부)
   ('sou', 'sou', '생산·소싱', 'SCM', 'WC', 'sou_content')]),  # 생산·소싱 (2026-12-12 WC-201~WC-265, 통합 뒤 설계한 부)
]
NUM = {'운영기반': '10_운영기반', '마케팅전시': '08_마케팅전시', '고객지원': '07_고객지원', '공급정산': '09_공급정산'}  # docs/pdf/테이블_컬럼/ 폴더 이름 (업무 순 번호, 2026-12-20 사용자 지시)
LATER = {'운영기반': '', '마케팅전시': '', '고객지원': '', '공급정산': ''}
DOCS = [  # (작업 파일, 문서 이름, 출력 방식, 저장 경로 폴더, 저장 파일 이름 형식)
 ('names', '테이블 이름 검토', 'wk', 'pdf/테이블_컬럼/{n}', '{g}_테이블이름_검토.pdf'),
 ('columns', '컬럼 정의서 (제안)', 'wk', 'pdf/테이블_컬럼/{n}', '{g}_컬럼정의서_검토용.pdf'),
 ('record', '컬럼 검토 결정 기록', 'ch', 'pdf/테이블_컬럼/{n}', '{g}_컬럼검토_결정.pdf'),
 ('policy', '정책 명세', 'ch', 'pdf/정책명세', '{g}_정책명세.pdf'),
 ('cmm', '공통코드 (SYS_CODE)', 'ch', 'pdf/테이블_컬럼/11_공통', '공통코드_SYS_CODE_{g}.pdf'),
]
CH = '/Applications/Google Chrome.app/Contents/MacOS/Google Chrome'

def run(*a):
    r = subprocess.run(list(a), cwd=H, capture_output=True, text=True)
    assert r.returncode == 0, (a, r.stdout[-800:], r.stderr[-1500:])
    return r.stdout

def split(s):
    st = re.findall(r'<style[^>]*>(.*?)</style>', s, re.S)
    m = re.search(r'<body[^>]*>(.*)</body>', s, re.S)
    assert m, 'body 없음'
    return st, m.group(1)

PART_CSS = """
.gcover { border:2px solid #1f4e79; padding:10px 14px; margin:0 0 12px; font-family:'AppleGothic', sans-serif; }
.gcover h1 { font-size:18pt; color:#1f4e79; margin:0 0 6px; border:none; }
.gcover table { border-collapse:collapse; width:100%; margin:6px 0; font-size:9pt; }
.gcover th, .gcover td { border:1px solid #bbb; padding:2px 6px; text-align:left; }
.gcover th { background:#eef2f7; }
.gpart { page-break-before:always; break-before:page; }
.gtag { display:block; color:#fff; background:#555; font-size:9pt; padding:2px 8px; margin:0 0 4px; font-family:'AppleGothic', sans-serif; }
"""

FOLDER = {'공통코드': '공통'}  # 옛 도메인 문서 이름의 앞 글자
def rename_refs(b, g, dko):
    f = FOLDER.get(dko, dko)
    for a, c in ((f'{f}_컬럼검토_결정.pdf', f'{g}_컬럼검토_결정.pdf'), (f'{f}_컬럼정의서_검토용', f'{g}_컬럼정의서_검토용'),
                 (f'{f}_테이블이름_검토.pdf', f'{g}_테이블이름_검토.pdf'), (f'{f}도메인_정책명세.pdf', f'{g}_정책명세.pdf'),
                 (f'공통코드_SYS_CODE_{f}도메인.pdf', f'공통코드_SYS_CODE_{g}.pdf'), (f'{dko}결정/', f'{g}결정/')):
        b = re.sub(r'(?<![가-힣])' + re.escape(a), lambda _m, c=c: c, b)  # 이미 묶음 이름인 곳(마케팅전시_…)은 건너뜀 (2026-12-07 전시)
    return b

def merge(gname, gko, gen_, gpre, parts, doc, doc_ko, rows):
    styles, bodies = [], []
    for i, (mod, wd, dko, old, dec, pol) in enumerate(parts, 1):
        s = open(os.path.join(W, wd, doc + '.html'), encoding='utf-8').read()
        st, b = split(s)
        b = rename_refs(b, gname, dko)
        for x in st:
            if x not in styles: styles.append(x)
        tag = f'<span class="gtag">{gko} 묶음 · 제{i}부 {dko}{f" (옛 접두어 {old}_)" if old != gpre else ""} · 결정 번호 {dec}-n</span>' if len(parts) > 1 else f'<span class="gtag">{gko} 묶음 · {dko}</span>'
        bodies.append(f'<div class="{"gpart" if i > 1 else "gfirst"}">{tag}{b}</div>')
    cover = ''
    if len(parts) > 1:
        tr = ''.join(f'<tr><td>제{i}부</td><td>{p[2]}</td><td><code>{p[3]}_</code> → <code>{gpre}_</code></td><td>{p[4]}-n</td><td>{rows[p[1]]}</td></tr>' for i, p in enumerate(parts, 1))
        cover = (f'<div class="gcover"><h1>{gko} 묶음 {doc_ko}</h1>'
                 f'<div>도메인 통합(2026-12-06 DG-1~DG-8)으로 {", ".join(p[2] for p in parts)} 도메인을 한 묶음으로 합쳤다. 테이블 접두어는 묶음 접두어 <code>{gpre}_</code> 하나다(DG-3 A, 옛 접두어는 이름 앞 단어로 남김 DG-4 A). '
                 f'각 부는 원래 도메인의 결정 번호·테이블 번호를 그대로 쓰고, 묶음의 새 질문은 {gpre}에 맞춘 번호를 이어 쓴다(DG-8 A).'
                 + (' 통합 뒤 설계한 도메인은 처음부터 묶음 접두어를 쓰고 같은 결정 번호를 이어 쓴다(전시 PM-50~, 리뷰 PM-101~, DG-6 B).' if gname == '마케팅전시' else ' 통합 뒤 설계한 고객센터는 처음부터 묶음 접두어를 쓰고 클레임 번호를 이어 쓴다(CL-43~, DG-6 B).' if gname == '고객지원' else ' 통합 뒤 설계한 통계는 처음부터 묶음 접두어를 쓰고 새 결정 번호 ST-n을 쓴다(ST-1 A, DG-6 B).' if gname == '운영기반' else ' 통합 뒤 설계한 정산·생산·소싱은 처음부터 묶음 접두어를 쓰고 창고 번호를 이어 쓴다(정산 WC-14~, 생산·소싱 WC-201~, DG-6 B).' if gname == '공급정산' else '')
                 + (f' 앞으로 설계할 {LATER[gname]}도 부로 이어 쓴다 (DG-6 B).' if LATER.get(gname) else '') + '</div>'
                 f'<table><tr><th>부</th><th>도메인</th><th>접두어</th><th>결정 번호</th><th>테이블 · 컬럼</th></tr>{tr}</table></div>')
    elif LATER.get(gname):
        cover = f'<div class="gcover" style="padding:4px 10px">{gko} 묶음 (DG-2 A) · 지금은 {parts[0][2]}만 설계함. 앞으로 설계할 {LATER[gname]}은 이 문서에 부로 이어 쓴다 (DG-6 B). 접두어 <code>{gpre}_</code> (DG-3 A)</div>'
    out = (f'<!DOCTYPE html><html lang="ko"><head><meta charset="utf-8"><title>{gko} {doc_ko}</title>'
           + ''.join(f'<style>{x}</style>' for x in styles) + f'<style>{PART_CSS}</style></head><body>{cover}{"".join(bodies)}</body></html>')
    p = os.path.join(W, '_group', gname, doc + '.html'); os.makedirs(os.path.dirname(p), exist_ok=True)
    open(p, 'w', encoding='utf-8').write(out)
    return p

def pdf(src, dst, how):
    if how == 'wk':
        run('swift', os.path.join(H, 'util/wkpdf.swift'), src, dst, 'landscape')
    else:
        prof = os.path.join(W, '_chrome')
        subprocess.run(['perl', '-e', 'alarm 300; exec @ARGV', CH, '--headless=new', '--disable-gpu', '--no-pdf-header-footer',
                        f'--user-data-dir={prof}', f'--print-to-pdf={dst}', 'file://' + src], capture_output=True)
    assert os.path.exists(dst) and os.path.getsize(dst) > 1000, dst

def real(p):
    """NFC 경로를 디스크의 실제 이름(NFD일 수 있음)으로 바꾼다. 없는 마지막 조각은 NFC 그대로."""
    parts = p.split('/'); cur = '/' if p.startswith('/') else ''
    for x in parts:
        if not x: continue
        hit = None
        if os.path.isdir(cur or '.'):
            for n in os.listdir(cur or '.'):
                if unicodedata.normalize('NFC', n) == unicodedata.normalize('NFC', x): hit = n; break
        cur = os.path.join(cur, hit or x)
    return cur

if __name__ == '__main__':
    W = os.path.abspath(sys.argv[1]); install = '--install' in sys.argv
    only = [a for a in sys.argv[2:] if not a.startswith('--')]
    for gname, gko, gen_, gpre, parts in GROUPS:
        if only and gname not in only: continue
        rows = {}
        for mod, wd, dko, old, dec, pol in parts:
            d = os.path.join(W, wd)
            o = run('python3', f'{mod}/render.py', d)
            m = re.findall(r'^(\d+) (\d+) (\d+) (\d+)$', o, re.M)
            rows[wd] = f'{m[-1][0]}개 · {m[-1][3]}개' if m else ''
            run('python3', f'{mod}/col_review.py', os.path.join(d, 'record.html'))
            run('python3', 'policy/render_domain.py', pol, os.path.join(d, 'policy.html'))
            assert os.path.exists(os.path.join(d, 'cmm.html')), f'{d}/cmm.html 없음: 도메인 공통코드 생성기를 먼저 돌린다'
        for doc, doc_ko, how, fold, fn in DOCS:
            src = merge(gname, gko, gen_, gpre, parts, doc, doc_ko, rows)
            dst = src[:-5] + '.pdf'; pdf(src, dst, how)
            print(gname, doc, run('swift', os.path.join(H, 'util/pg.swift'), dst).strip())
            if doc == 'columns':
                run('python3', 'util/colspec_xlsx.py', src, src[:-5] + '.xlsx')
            if install:
                tdir = real(os.path.join(ROOT, 'docs', fold.format(g=gname, n=NUM[gname]))); os.makedirs(tdir, exist_ok=True)
                name = fn.format(g=gname)
                for ext, s in (('.pdf', dst), ('.xlsx', src[:-5] + '.xlsx')):
                    if ext == '.xlsx' and doc != 'columns': continue
                    t = real(os.path.join(tdir, name[:-4] + ext))
                    open(t, 'wb').write(open(s, 'rb').read())
