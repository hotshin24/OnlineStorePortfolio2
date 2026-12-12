# 도메인 문서 HTML 여러 개를 묶음 문서 하나로 합친다 (2026-12-06 도메인 통합 DG-6 B, 사용자 "법률검토, 설계패턴도 도메인 정리해줘.").
# group/build.py의 부(部) 방식과 같다: 표지 + 부마다 머리 띠 + 새 쪽. 본문은 도메인 문서 원문 그대로(옛 테이블 이름은 당시 기록).
# 사용: python3 group/merge_html.py <묶음 폴더 이름> <문서 이름> <출력.html> <도메인 한글>=<입력.html> [...]
import sys, os, re
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from build import GROUPS, PART_CSS, split

# 묶음 설계패턴 파일 이름의 개수 (도메인 패턴 수·축 수의 합)
PAT = {'운영기반': (177, 37), '마케팅전시': (137, 24), '고객지원': (90, 16), '공급정산': (163, 25)}  # 공급·정산은 창고 본 설계 68 + 정산 39 + 생산·소싱 56 (창고·로케이션·품목 마스터는 설계패턴 문서가 없음)
def rename_refs(b, gname):
    if gname in PAT:
        n, ax = PAT[gname]
        b = re.sub(r'[가-힣]+도메인_설계패턴_축별_\d+\.pdf', f'{gname}_설계패턴_축별_{n}.pdf', b)
        b = re.sub(r'[가-힣]+도메인_설계패턴_\d+개축\.pdf', f'{gname}_설계패턴_{ax}개축.pdf', b)
        b = re.sub(r'[가-힣]+도메인_설계패턴_\d+\.pdf', f'{gname}_설계패턴_{n}.pdf', b)
    b = re.sub(r'[가-힣]+도메인_법률검토\.pdf', f'{gname}_법률검토.pdf', b)
    return b

def main(gname, doc_ko, out, parts):
    g = [x for x in GROUPS if x[0] == gname][0]; gko, gpre = g[1], g[3]
    old = {p[2]: p[3] for p in g[4]}
    styles, bodies = [], []
    for i, (dko, path) in enumerate(parts, 1):
        st, b = split(open(path, encoding='utf-8').read()); b = rename_refs(b, gname)
        for x in st:
            if x not in styles: styles.append(x)
        o = old.get(dko)
        tag = (f'<span class="gtag">{gko} 묶음 · 제{i}부 {dko}' + (f' (옛 접두어 {o}_ → {gpre}_, 본문 이름은 당시 기록)' if o and o != gpre else '') + '</span>') if len(parts) > 1 \
            else f'<span class="gtag">{gko} 묶음 · {dko}' + (f' (옛 접두어 {o}_ → {gpre}_, 본문 이름은 당시 기록)' if o and o != gpre else '') + '</span>'
        bodies.append(f'<div class="{"gpart" if i > 1 else "gfirst"}">{tag}{b}</div>')
    cover = ''
    if len(parts) > 1:
        cover = (f'<div class="gcover"><h1>{gko} 묶음 {doc_ko}</h1><div>도메인 통합(2026-12-06 DG-1~DG-8)으로 묶음 {gko}(접두어 <code>{gpre}_</code>)에 든 도메인의 {doc_ko}를 부로 이어 붙였다. '
                 f'각 부의 본문은 도메인별로 만든 당시 문서 그대로라 옛 테이블 이름(예: <code>ADM_USER</code> → 지금 <code>SYS_ADMIN_USER</code>, DG-4 A)이 남아 있다.</div>'
                 '<table><tr><th>부</th><th>도메인</th></tr>' + ''.join(f'<tr><td>제{i}부</td><td>{d}</td></tr>' for i, (d, _) in enumerate(parts, 1)) + '</table></div>')
    open(out, 'w', encoding='utf-8').write(f'<!DOCTYPE html><html lang="ko"><head><meta charset="utf-8"><title>{gko} {doc_ko}</title>'
        + ''.join(f'<style>{x}</style>' for x in styles) + f'<style>{PART_CSS}</style></head><body>{cover}{"".join(bodies)}</body></html>')

if __name__ == '__main__':
    main(sys.argv[1], sys.argv[2], sys.argv[3], [tuple(a.split('=', 1)) for a in sys.argv[4:]])
