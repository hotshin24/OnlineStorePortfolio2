# 회원 도메인 설계 패턴 검토본 (9개 분야, 패턴 47개). 2026-11-29 형식 통일(C안)로 만든 생성기.
# 본문은 patterns.md (2026-11-20 검토본 원문을 옮긴 것), 결정 상자는 axes/mbr.py의 DEC·CHG(회원결정 1~47과 그 뒤 변경)에서 읽는다.
# 사용: python3 tools/pdfgen/mbr_pattern/gen.py <출력.html>  → Chrome headless로 PDF
import os, re, sys
HERE = os.path.dirname(os.path.abspath(__file__))
sys.path[:0] = [os.path.join(HERE, '..'), os.path.join(HERE, '..', 'ord_decision'), os.path.join(HERE, '..', 'axes')]
import pattern_shell as S, md, mbr

src = re.sub(r'<!--.*?-->', '', open(os.path.join(HERE, 'patterns.md'), encoding='utf-8').read(), flags=re.S)
# 분야(# ) → 패턴(## ) 단위로 나눈다. 세부 패턴(### )은 패턴 본문에 남는다.
G = []
for blk in re.split(r'^# ', src, flags=re.M)[1:]:
    title, body = blk.split('\n', 1)
    ps = []
    for pb in re.split(r'^## ', body, flags=re.M)[1:]:
        h, pbody = pb.split('\n', 1)
        no, ti = h.split('. ', 1)
        main, *subs = re.split(r'^(?=### )', pbody, flags=re.M)
        ps.append((no, ti, main, ''.join(subs)))
    G.append((title.strip(), ps))
assert sum(len(ps) for _, ps in G) == 47 and len(G) == 9


def short(no):
    return mbr.DEC[no][1]


def main(out):
    b = [S.head('회원', 9, '분야', 47, '패턴 검토 2026-11-20 (2026-11-21 선행 결정 반영 수정)', [
        '회원 도메인 설계 패턴 47개(9개 분야)다. 24번(체형)과 38번(선호·관심)은 세부 패턴(24-1~24-11, 38-1~38-10)을 함께 실었다.',
        S.GUIDE,
        '회원은 결정 단계에서 패턴마다 질문을 다시 나눠 물었다(예: 3-1, 3-2). 그래서 이 표의 기호와 결정 기호가 다르고, 표에는 파란 행을 칠하지 않았다. 고른 안은 각 패턴 끝 "결정" 상자에 있다.',
        '본문은 2026-11-20 검토본 원문이다. "(… 반영)"은 2026-11-21 선행 결정·공통 결정에 맞춰 고친 곳이다. 결정 뒤 컬럼 검토(C-n)나 법률 검토(L-n)로 바뀐 내용은 결정 상자에 붉은 글씨로 적었다.',
        '결정 원문은 <code>docs/pdf/결정/회원결정/</code>, 확정한 테이블·컬럼은 <code>docs/pdf/테이블_컬럼/01_회원/</code>에 있다.'])]
    b.append(S.toc([(g, [(no, ti, short(no)) for no, ti, _, _ in ps]) for g, ps in G]))
    b.append(S.review([
        ('검토본에서 결정까지', [
            '2026-11-20 검토본에서 1~28번을 설명하고, 같은 날 29~39번(추가·보강)과 40~47번(결제·환불 정보)을 더해 47개가 되었다.',
            '2026-11-21 선행 결정 17개와 공통 결정을 확정한 뒤 다르던 곳을 고쳤다 (본문의 "(… 반영)" 표시).',
            '결정 단계에서 47개 패턴을 모두 물어 회원결정 1~47로 남겼다. 검토본의 추천은 참고용이었다.',
        ]),
        ('결정 뒤 바뀐 패턴 (결정 상자의 붉은 글씨)', [f'{k}번: {v}' for k, v in sorted(mbr.CHG.items(), key=lambda x: int(x[0]))]),
    ]))
    for g, ps in G:
        b.append(S.group(g))
        for no, ti, main_md, subs_md in ps:
            b.append(f'<div class="pat">{S.pat_head(no, ti)}{md.render(main_md, shift=2)}')
            _, ch, txt = mbr.DEC[no]
            b.append(S.dec_box(ch, txt, mbr.CHG.get(no, '')))
            if subs_md:
                b.append(md.render(subs_md, shift=1))
            b.append('</div>')
    b.append('<h2 class="grp">부록. 검토본 추천안을 반영한 회원 테이블 후보 (2026-11-21, 확정 전)</h2>'
             + md.render(open(os.path.join(HERE, 'appendix.md'), encoding='utf-8').read(), shift=1))
    open(out, 'w', encoding='utf-8').write(S.page('회원 도메인 설계 패턴', ''.join(b)))
    print(out, 47)


if __name__ == '__main__':
    main(sys.argv[1])
