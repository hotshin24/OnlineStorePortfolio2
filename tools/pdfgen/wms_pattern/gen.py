# 창고 본 설계(공급·정산 묶음, 접두어 SCM_) 설계 패턴 검토본 (9개 축, 세부 68개). 패턴 검토 원문(wms/orig/10_본설계_패턴검토.md, 결정 기록 WC-129 경위)과 결정 WC-129~WC-194를 패턴마다 싣는다. sou_pattern/gen.py와 같은 구조 (2026-12-12).
# 세부 68개 중 두 쌍(2-1·2-2 → WC-137, 5-1·5-4 → WC-159)은 질문 하나로 합쳐 물었다. 창고·로케이션 마스터(WC-1~WC-13)와 사은품·운영자재 품목 마스터(WC-101~WC-128)는 패턴 검토 문서가 없다.
# 사용: python3 tools/pdfgen/wms_pattern/gen.py <출력.html>  → Chrome headless로 PDF
import os, sys, re

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path[:0] = [os.path.join(HERE, '..'), os.path.join(HERE, '..', 'wms')]
import pattern_shell as S
import core_review as CR
import importlib.util as _u
_s = _u.spec_from_file_location('sou_col_review_md', os.path.join(HERE, '..', 'sou', 'col_review.py'))
_M = _u.module_from_spec(_s); _s.loader.exec_module(_M)  # 원문 마크다운 렌더러만 빌려 씀
md = _M.md
S.META0 = '자체 브랜드 패션 온라인몰 DB 설계 · MySQL 8.4 LTS'
DEC = {c[0]: c for c in CR.build()}
PAT = CR.rd('10_본설계_패턴검토.md')

def axis_md(n):  # 패턴 검토 원문의 "## 축 n. …" 절 본문 (세부 목록 앞까지)
    a = PAT.index(f'## 축 {n}. ')
    b = PAT.find('\n## ', a + 5)
    body = PAT[a:b].split('\n', 1)[1]
    return body.split('\n세부 ')[0].strip()

AXES = [(str(i), re.search(rf'^## 축 {i}\. (.+)$', PAT, re.M).group(1)) for i in range(1, 10)]
_ITEMS = re.findall(r'^- (\d)-(\d+) (.+)$', PAT, re.M)
assert len(_ITEMS) == 68, len(_ITEMS)
MERGE = {'2-2': 'WC-137', '5-4': 'WC-159'}  # 질문 하나로 합쳐 물은 세부
D, k = {}, 129
for ax, sub, txt in _ITEMS:
    no = f'{ax}-{sub}'
    if no in MERGE: d = MERGE[no]
    else: d = f'WC-{k}'; k += 1
    D.setdefault(int(ax), []).append((no, txt, '', (d,)))
assert k == 195, k

REVIEW = [
    ('먼저: 이미 정해진 것 (다시 묻지 않음)', [
        '판매 가능 수량의 원천은 재고(재고 1-1 A), 창고는 선반 수량과 작업 기록만(1-3 A), 입고 차수·제조연월은 창고(1-4 A), 창고 2곳과 로케이션 용도(WC-8 A), 처분은 창고 처분 작업(재고 7-4 A).',
        '기록 주: 세부 68개 중 2-1·2-2와 5-1·5-4는 질문 하나로 합쳐 물어 결정은 66개(WC-129~WC-194)다.']),
    ('답을 받은 뒤 반영 때 정한 해석', [
        '로케이션 용도 2개 추가, 로트 출고 중지 때 재고 보류 건, 적치 대기 중 결품 등록 금지, 박스 무게 위치, 작업 번호 앞 글자, 낱개 로트의 원래 세트 로트, 실사·처분 상태 값 추가. 반영 범위 원문은 WC-129 경위에 있다.']),
]

def main(out):
    t = S.t
    n = sum(len(v) for v in D.values())
    used = {d for v in D.values() for r in v for d in r[3]}
    assert used == set(DEC), sorted(set(DEC) ^ used)
    b = [S.head('창고 본 설계', len(AXES), '축', n, '패턴 검토·결정 2026-12-12 · 테이블 이름은 모두 후보 · 검토할 때는 모두 2차(지금은 4차)', [
        f'공급·정산 묶음의 창고 본 설계 패턴 {n}개({len(AXES)}개 축)다. 패턴 검토 원문과 결정 WC-129~WC-194를 패턴마다 실었다. 2-1·2-2와 5-1·5-4는 질문 하나로 물었다.',
        S.GUIDE,
        '각 축 머리의 패턴 비교 표와 "맞는 안"은 검토 단계 원문이고, 세부 패턴 아래 선택지 표·추천·결정은 결정 기록(WC-n)의 원문이다.',
        '결정 원문은 <code>docs/pdf/테이블_컬럼/09_공급정산/공급정산_컬럼검토_결정.pdf</code>의 창고 부에 있다.'])]
    b.append(S.toc([(f'축 {a[0]}. {a[1]}', [(r[0], r[1], ', '.join(DEC[d][7] + f' ({d})' for d in r[3])) for r in D[int(a[0])]]) for a in AXES]))
    b.append(S.review(REVIEW))
    shown = {}
    for a in AXES:
        b.append(S.group(f'축 {a[0]}. {a[1]}', ''))
        b.append('<div class="pat"><h3>패턴 비교 (검토 단계 원문)</h3>' + md(axis_md(int(a[0]))) + '</div>')
        for r in D[int(a[0])]:
            no = r[0]
            b.append('<div class="pat">' + S.pat_head(no, r[1], ''))
            for d in r[3]:
                x = DEC[d]
                if x[0] in shown:
                    b.append(S.dec_box(x[7], f'{x[0]} {x[1]} — 표는 {shown[x[0]]}에 실었다. 반영: {x[9].split(chr(10))[0]}'))
                    continue
                shown[x[0]] = no
                b.append(f'<div style="break-inside:avoid"><h4>{t(x[0])}. {t(x[1])}</h4><p class="note">대상: {t(x[2])}</p>'
                         + S.opt_table(x[4], x[5], x[7]).replace('&lt;br&gt;', '<br>') + '</div>' + S.rec_line(x[5], x[6]).replace('&lt;br&gt;', '<br>'))
                b.append(S.dec_box(x[7], f'답변 {x[8]}. 반영: {x[9].split(chr(10))[0]}'))
            b.append('</div>')
    open(out, 'w', encoding='utf-8').write(S.page('창고 도메인 설계 패턴', ''.join(b)))
    print(out, n)


if __name__ == '__main__':
    main(sys.argv[1])
