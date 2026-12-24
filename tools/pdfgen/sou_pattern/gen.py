# 생산·소싱(공급·정산 묶음, 접두어 SCM_) 설계 패턴 검토본 (8개 축 + 공통, 세부 56개). 패턴 검토 원문(sou/orig/0_패턴검토.md, 결정 기록 WC-201 경위)과 결정 WC-202~WC-257을 패턴마다 싣는다. stl_pattern/gen.py와 같은 구조 (2026-12-12).
# 축별 패턴 비교 표·문단은 패턴 검토 원문의 "### 축 N. …" 절을 그대로 읽어 각 축 머리에 싣는다. 세부 항목 문구는 원문 "세부 항목 전체 목록" 그대로다.
# 기록 주: 원문 목록 제목은 "40개", 끝 문장은 "세부 46개(축 40 + 공통 6)"이나 실제 축 세부는 50개 + 공통 6개 = 56개다.
# 사용: python3 tools/pdfgen/sou_pattern/gen.py <출력.html>  → Chrome headless로 PDF
import os, sys, re

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path[:0] = [os.path.join(HERE, '..'), os.path.join(HERE, '..', 'sou')]
import pattern_shell as S
import importlib.util as _u
_s = _u.spec_from_file_location('sou_col_review', os.path.join(HERE, '..', 'sou', 'col_review.py'))
R = _u.module_from_spec(_s)
_s.loader.exec_module(R)
S.META0 = '자체 브랜드 패션 온라인몰 DB 설계 · MySQL 8.4 LTS'
LEGAL = {'WC-201'} | {f'WC-{n}' for n in range(258, 266)} | {'WC-268'}  # 2026-12-13 지급 승인도, 번호 자리(WC-201)와 법령 대조 질문(WC-258~WC-265)은 패턴 검토 세부에 없어 세부 대조에서 뺀다
DEC = {c[0]: c for c in R.C if c[0] not in LEGAL}
PAT = R.ORIG[0]

def axis_md(n):  # 패턴 검토 원문의 "### 축 n. …" 절 본문
    a = PAT.index(f'### 축 {n}. ')
    b = min(x for x in (PAT.find('\n### ', a + 5), PAT.find('\n---', a + 5), PAT.find('\n## ', a + 5)) if x > 0)
    return PAT[a:b].split('\n', 1)[1].strip()

AXES = [
    ('1', '협력사 마스터', '협력사 위치, 역할, 거래 조건, 담당자 연락처, 거래 상태와 평가, 사은품 공급처.'),
    ('2', '생산 방식과 자재 명세·원가 기획', '생산 방식, 자재 명세, 원단 단가, 사급 자재 수불, 목표 원가, 세트 원가 배분.'),
    ('3', '발주 구조와 생산 차수', '헤더·라인, 생산 차수, 발주 번호, 상태, 변경 기록, 협력사 품번, 비판매 품목 발주, 리오더, 발주서.'),
    ('4', '발주 ↔ 입고 예정 연결과 검품', '라인과 입고 예정, 수량 맞춤, 납기 확답, 초과·잔량, 공장 검품, 업체 반품, 리드타임.'),
    ('5', '외화·환율·수입 통관', '통화, 환율, 환율 사본 시점, 선적, 통관, 원산지.'),
    ('6', '확정 매입 단가와 원가 넘김', '확정 단가 단위, 부대비, 임시 단가와 늦은 청구, 사은품·운영자재 단가.'),
    ('7', '협력사 대금', '매입 확정 시점, 지급 단위, 선급·상계, 차감, 지급 기한, 증빙.'),
    ('8', '일정·품질·시즌 계획', '공정 일정, 지연 감시, 컬러 로트, 기준 견본, 시즌 계획, 시즌 이익률.'),
]
_T = PAT.split('## 3. 세부 항목 전체 목록')[1]
_ITEMS = re.findall(r'^- (\d-\d) (.+)$', _T, re.M)
_COMMON = re.findall(r'^- 공-(\d) (.+)$', _T, re.M)
assert len(_ITEMS) == 50 and len(_COMMON) == 6, (len(_ITEMS), len(_COMMON))
_MAP = {no: f'WC-{202 + k}' for k, (no, _x) in enumerate(_ITEMS)}
# (번호, 항목(원문 그대로), 검토 단계 설명, 결정 번호들)
D = {}
for no, txt in _ITEMS:
    D.setdefault(int(no[0]), []).append((no, txt, '', (_MAP[no],)))
COMMON = [(f'공-{k}', txt, '', (f'WC-{251 + int(k)}',)) for k, txt in _COMMON]
_K = ''

REVIEW = [
    ('먼저: 이미 정해진 것 (다시 묻지 않음)', [
        '도메인 통합 DG-1 C(접두어 `SCM_`)·DG-6 B(공급·정산 묶음 문서에 부로 이어 씀), 재고 입고 예정·수불 원장은 재고(6-1 A), 확정 단가 경로(6-5 A), 정산 품목 월 원가(정산 WC-45 A·WC-60 A), 협력사 대금 계좌 대사(정산 WC-39 A).',
        '기록 주: 패턴 검토 원문은 세부 목록 제목을 "40개", 끝 문장을 "세부 46개(축 40 + 공통 6)"로 적었으나 실제 축 세부는 50개, 공통 6개로 56개다. 질문은 번호 자리 WC-201을 더해 57개(WC-201~WC-257)다.']),
    ('답을 받은 뒤 더한 것과 반영 때 정한 해석', [
        '법령 원문(하도급법·관세법·국세기본법·부가가치세법·상법) 대조로 WC-258~WC-265를 더했다. 이 8개와 번호 자리 WC-201은 세부 목록에 없어 결정 기록에만 있다.',
        '발주 유형 3개, 자재 원장 사유, 입고 원가·매입 확정 원장 대상, 업체 반품 유형, 외부 업체 유형 4개, 창고 공급처 FK 조건은 반영 범위에서 알린 해석이다(WC-258 경위). 결정 기록 반영 칸에 "반영 해석"으로 적었다.']),
]

def main(out):
    t = S.t
    n = sum(len(v) for v in D.values())
    assert n == 50 and len(COMMON) == 6, n
    n += len(COMMON)
    used = {d for v in D.values() for r in v for d in r[3]} | {d for r in COMMON for d in r[3]}
    assert used == set(DEC), sorted(set(DEC) ^ used)
    b = [S.head('생산·소싱', len(AXES), '축 + 공통', n, '패턴 검토·결정 2026-12-12 · 테이블 이름은 모두 후보 · 검토할 때는 모두 2차(지금은 4차)', [
        f'공급·정산 묶음의 생산·소싱 설계 패턴 {n}개({len(AXES)}개 축 + 공통)다. 패턴 검토 원문과 결정 WC-202~WC-257을 패턴마다 실었다. 번호 자리 WC-201과 법령 대조로 더한 WC-258~WC-265는 세부 목록에 없어 결정 기록에만 있다.',
        S.GUIDE,
        '각 축 머리의 패턴 비교 표와 "이 몰에 맞는 안"은 검토 단계 원문이고, 세부 패턴 아래 선택지 표·추천·결정은 결정 기록(WC-n)의 원문이다.',
        '결정 원문은 <code>docs/pdf/테이블_컬럼/09_공급정산/공급정산_컬럼검토_결정.pdf</code>의 생산·소싱 부에 있다.'])]
    b.append(S.toc([(f'축 {a[0]}. {a[1]}', [(r[0], r[1], ', '.join(DEC[d][7] + f' ({d})' for d in r[3]) or '이미 정함') for r in D[int(a[0])]]) for a in AXES]
                   + [('공통', [(r[0], r[1], ', '.join(DEC[d][7] + f' ({d})' for d in r[3])) for r in COMMON])]))
    b.append(S.review(REVIEW))
    shown = {}
    for a in AXES + [('공', '공통', '테이블 이름, 차수, 관리자 역할, 배치, 알림, 보관 기간.')]:
        b.append(S.group(f'축 {a[0]}. {a[1]}' if a[0] != '공' else '공통', a[2]))
        if a[0] != '공': b.append('<div class="pat"><h3>패턴 비교 (검토 단계 원문)</h3>' + R.md(axis_md(int(a[0]))) + '</div>')
        for r in (D[int(a[0])] if a[0] != '공' else COMMON):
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
    open(out, 'w', encoding='utf-8').write(S.page('생산·소싱 도메인 설계 패턴', ''.join(b)))
    print(out, n)


if __name__ == '__main__':
    main(sys.argv[1])
