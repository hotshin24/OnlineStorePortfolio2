# 정산(공급·정산 묶음, 접두어 SCM_SETTLEMENT_) 설계 패턴 검토본 (8개 축, 세부 39개). 패턴 검토 원문(stl/orig/0_패턴검토.md, 결정 기록 WC-14 경위)과 결정 WC-14~WC-51을 패턴마다 싣는다. cs_pattern/gen.py와 같은 구조 (2026-12-12).
# 축별 패턴 비교 표·문단은 패턴 검토 원문의 "### 축 N. …" 절을 그대로 읽어 각 축 머리에 싣는다. 세부 항목 문구는 원문 "세부 항목 전체 목록" 그대로다.
# 사용: python3 tools/pdfgen/stl_pattern/gen.py <출력.html>  → Chrome headless로 PDF
import os, sys, re

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path[:0] = [os.path.join(HERE, '..'), os.path.join(HERE, '..', 'stl')]
import pattern_shell as S
import importlib.util as _u
_s = _u.spec_from_file_location('stl_col_review', os.path.join(HERE, '..', 'stl', 'col_review.py'))
R = _u.module_from_spec(_s)
_s.loader.exec_module(R)
S.META0 = '자체 브랜드 패션 온라인몰 DB 설계 · MySQL 8.4 LTS'
LEGAL = {f'WC-{n}' for n in list(range(52, 73)) + list(range(269, 273))}  # 생산·소싱 넘김(WC-67~WC-72)과 2026-12-13 정산 넘김 정리(WC-269~WC-272)도 같음. 이체 실행 주체(WC-52), 법령 대조 질문(WC-53~WC-58), 넘김 받기(WC-59~WC-66)는 패턴 검토 세부에 없어 세부 대조에서 뺀다
DEC = {c[0]: c for c in R.C if c[0] not in LEGAL}
PAT = R.ORIG[0]

def axis_md(n):  # 패턴 검토 원문의 "**축 n. …**" 절 본문
    a = PAT.index(f'### 축 {n}. ')
    b = min(x for x in (PAT.find('\n### ', a + 5), PAT.find('\n---', a + 5), PAT.find('\n## ', a + 5)) if x > 0)
    return PAT[a:b].split('\n', 1)[1].strip()

AXES = [
    ('1', '범위와 차수', '정산이 맡는 일, 1차에 둘 테이블, 이름 규칙, 다른 도메인 기존 테이블과의 경계.'),
    ('2', '매출 인식과 장부', '인식 시점, 집계 단위, 적립금·예치금·쿠폰, 반품 반영 달, 전기 자료, 통계와의 차이.'),
    ('3', '대사 구조', '외부 자료 테이블, PG 정산 단위, 차이 건, 대사 실행, 손실, 결제대금예치.'),
    ('4', '비용 청구와 배분', '택배 청구, 합포장 운임, 비주문·재발송 운임, 배상 상계, 알림 청구, PG 수수료.'),
    ('5', '지급·입금과 회사 계좌', '계좌 거래 내역, 이체 결과 대사, 제휴 지급 대장, 협력사 대금, 예치금 잔액.'),
    ('6', '세무', '신고 자료 집계, 과세 표준, 공급 시기, 임직원 할인 차액, 증빙.'),
    ('7', '원가와 재고 회계', '평가 방식, 매출원가·마진, 결산 확정.'),
    ('8', '마감·정정·보관·권한', '월 마감과 정정, 보관 기간, 참조 방식, 권한과 배치.'),
]
_K = '이미 정한 결정이라 묻지 않았다(패턴 검토 원문 끝 기록 주 1). '
_ITEMS = re.findall(r'^- (\d-\d)\. (.+)$', PAT.split('## 3. 세부 항목 전체 목록')[1], re.M)
_MAP = {**{f'1-{k}': f'WC-{13 + k}' for k in range(1, 5)}, **{f'2-{k}': f'WC-{17 + k}' for k in range(1, 7)}, **{f'3-{k}': f'WC-{23 + k}' for k in range(1, 7)},
        **{f'4-{k}': f'WC-{29 + k}' for k in range(1, 7)}, **{f'5-{k}': f'WC-{35 + k}' for k in range(1, 6)}, **{f'6-{k}': f'WC-{40 + k}' for k in range(1, 5)},
        **{f'7-{k}': f'WC-{44 + k}' for k in range(1, 4)}, **{f'8-{k}': f'WC-{47 + k}' for k in range(1, 5)}}
# (번호, 항목(원문 그대로), 검토 단계 설명, 결정 번호들)
D = {}
for no, txt in _ITEMS:
    a = int(no[0])
    if no == '6-5':
        D.setdefault(a, []).append((no, txt, _K + '현금영수증 `PAY_CASH_RECEIPT`와 세금계산서 `PAY_TAX_INVOICE`는 결제에 있다(2차). 정산은 발급일과 금액을 읽어 신고 집계에 쓴다.', ()))
    else:
        D.setdefault(a, []).append((no, txt, '', (_MAP[no],)))

REVIEW = [
    ('먼저: 이미 정해진 것 (다시 묻지 않음)', [
        '도메인 통합 DG-1 C(접두어 `SCM_`)·DG-6 B(공급·정산 묶음 문서에 부로 이어 씀)·DG-8 A(창고 번호 뒤 WC-14부터), 입점 정산 없음, 결제 PG 거래 대사(1-6 A), 재고 월 마감(8-2 C), 증빙 발행 이력은 결제.',
        '세부 1-3의 결정 번호 접두어는 DG-8 A로 정해져 테이블 이름 규칙만 물었다(WC-16).',
        '기록 주: 패턴 검토 원문은 세부 항목을 "36개"로 적었으나 목록은 39개다. 6-5를 빼고 38개를 물었다(WC-14~WC-51).']),
    ('묻는 도중 더한 것과 반영 때 정한 해석', [
        '그룹 5에서 결제 결정과 맞지 않는 질문(WC-37)을 고치고 은행 이체를 실행하는 곳(WC-52)을 더했다. 반영 전 법령 대조로 WC-53~WC-58을, 다른 도메인 넘김을 받으며 WC-59~WC-66을 더했다. 이 15개는 결정 기록에만 있다.',
        '배송비·클레임 비용의 매출 사건, 회수 운임, 다음 수수료율 칸, 순매출 3칸, 조정 원장은 승인 뒤 생성 등은 질문에 없어 반영할 때 정리했다. 결정 기록 반영 칸에 "반영 해석"으로 적었다.']),
]


def main(out):
    t = S.t
    n = sum(len(v) for v in D.values())
    assert n == 39, n
    used = {d for v in D.values() for r in v for d in r[3]}
    assert used == set(DEC), sorted(set(DEC) ^ used)
    b = [S.head('정산', len(AXES), '축', n, '패턴 검토 2026-12-10 · 결정 2026-12-11~12 · 테이블 이름은 모두 후보 · 검토할 때는 모두 2차(지금은 4차)', [
        f'공급·정산 묶음의 정산 설계 패턴 {n}개({len(AXES)}개 축)다. 패턴 검토 원문과 결정 WC-14~WC-51을 패턴마다 실었다. 이미 정해져 묻지 않은 6-5(증빙 발행 이력의 소속)는 정해진 결정을 적었다. 나중에 더한 WC-52~WC-66은 세부 목록에 없어 결정 기록에만 있다.',
        S.GUIDE,
        '각 축 머리의 패턴 비교 표와 "이 몰에 맞는 안"은 검토 단계 원문이고, 세부 패턴 아래 선택지 표·추천·결정은 결정 기록(WC-n)의 원문이다.',
        '결정 원문은 <code>docs/pdf/테이블_컬럼/09_공급정산/공급정산_컬럼검토_결정.pdf</code>의 정산 부에 있다.'])]
    b.append(S.toc([(f'축 {a[0]}. {a[1]}', [(r[0], r[1], ', '.join(DEC[d][7] + f' ({d})' for d in r[3]) or '이미 정함') for r in D[int(a[0])]]) for a in AXES]))
    b.append(S.review(REVIEW))
    shown = {}
    for a in AXES:
        b.append(S.group(f'축 {a[0]}. {a[1]}', a[2]))
        b.append('<div class="pat"><h3>패턴 비교 (검토 단계 원문)</h3>' + R.md(axis_md(int(a[0]))) + '</div>')
        for r in D[int(a[0])]:
            no = r[0]
            b.append('<div class="pat">' + S.pat_head(no, r[1], r[2] if r[3] else ''))
            if not r[3]: b.append(S.settled_box('결제 결정', r[2].replace(_K, '')))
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
    open(out, 'w', encoding='utf-8').write(S.page('정산 도메인 설계 패턴', ''.join(b)))
    print(out, n)


if __name__ == '__main__':
    main(sys.argv[1])
