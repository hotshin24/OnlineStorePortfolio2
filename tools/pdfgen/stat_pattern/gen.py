# 통계(운영 기반 묶음, 접두어 SYS_STAT_) 설계 패턴 검토본 (9개 축, 세부 34개, 원문 제목은 32개). 2026-12-10 패턴 검토 원문(stat/orig/0_패턴검토.md, 결정 기록 ST-1 경위)과 결정 ST-1~ST-35를 패턴마다 싣는다. cs_pattern/gen.py와 같은 구조.
# 축별 패턴 비교 표·문단은 패턴 검토 원문의 "### 축 N. …" 절을 그대로 읽어 각 축 머리에 싣는다. 세부 항목 문구는 원문 "세부 항목 전체 목록" 그대로다.
# 사용: python3 tools/pdfgen/stat_pattern/gen.py <출력.html>  → Chrome headless로 PDF
import os, sys, re

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path[:0] = [os.path.join(HERE, '..'), os.path.join(HERE, '..', 'stat')]
import pattern_shell as S
import importlib.util as _u
_s = _u.spec_from_file_location('stat_col_review', os.path.join(HERE, '..', 'stat', 'col_review.py'))
R = _u.module_from_spec(_s)
_s.loader.exec_module(R)
S.META0 = '자체 브랜드 패션 온라인몰 DB 설계 · MySQL 8.4 LTS'
LEGAL = {'ST-36', 'ST-37', 'ST-38', 'ST-39', 'ST-40', 'ST-41'}  # ST-41(2026-12-19 물리명 맞추기)도. ST-39·ST-40(2026-12-12~13 생산·소싱·창고 넘김 받기)도. 법률 검토 질문은 패턴 검토 세부에 없어 세부 대조에서 뺀다 (고객센터 LEGAL과 같은 방식)
DEC = {c[0]: c for c in R.C if c[0] not in LEGAL}
PAT = R.ORIG[0]

def axis_md(n):  # 패턴 검토 원문의 "**축 n. …**" 절 본문
    a = PAT.index(f'### 축 {n}. ')
    b = min(x for x in (PAT.find('\n### ', a + 5), PAT.find('\n---', a + 5), PAT.find('\n## ', a + 5)) if x > 0)
    return PAT[a:b].split('\n', 1)[1].strip()

AXES = [
    ('1', '범위와 차수', '1차·2차 통계 목록, 결정 번호 접두어와 테이블 이름 규칙.'),
    ('2', '집계 방식', '배치 일 집계, 당일 숫자, 실행 수단, 재집계 범위.'),
    ('3', '집계 테이블 모양', '일 매출 행 단위, 상품 판매 단위, 회원 통계, 범용 지표, 월 집계.'),
    ('4', '기준 시각과 금액 정의', '매출 기준 시각, 금액 컬럼, 과세, 적립금·예치금, 비회원, 정산과의 정의.'),
    ('5', '늦게 온 변경과 재집계', '취소·반품 반영 방식, 재집계 행 표시.'),
    ('6', '차원', '분포 차원, UTM, 분류가 바뀐 과거 행.'),
    ('7', '개인정보와 제외 대상', '테스트 계정 제외, 회원 ID, 최소 표본 수.'),
    ('8', '보관·파티션·성능', '파티션과 FK, 보관 기간, 인덱스.'),
    ('9', '화면·권한·기존 집계와의 관계', '화면 범위, 권한, 다운로드, 기존 집계, 배치와 매일 검증.'),
]
_ITEMS = re.findall(r'^(\d-\d)\. (.+)$', PAT.split('## 3. 세부 항목 전체 목록')[1], re.M)
_MAP = {}
for k, it in zip(range(3, 36), ['1-1', '1-2'] + [i for i, _ in _ITEMS[3:]]):
    _MAP[it] = (f'ST-{k}',)
_MAP['1-3'] = ('ST-1', 'ST-2')
D = {}
for no, txt in _ITEMS:
    D.setdefault(int(no[0]), []).append((no, txt, '', _MAP[no]))

REVIEW = [
    ('먼저: 이미 정해진 것 (다시 묻지 않음)', [
        '선행 12(행동 로그는 외부 분석 도구, 주문·가입 행 UTM 컬럼), 선행 11-1 C(배치 실행 수단 혼합), 도메인 통합 DG-1 C·DG-3 A(운영 기반 묶음 접두어 `SYS_`), 시스템 SY-9 A(개인정보 접속 기록), 관리자 AD-8 A·AD-9 A(권한 = 메뉴 × 동작).',
        '기록 주: 패턴 검토 원문은 세부 항목을 "32개"로 적었으나 목록은 34개다. 1-3은 결정 두 개(ST-1·ST-2)로 물어 결정은 35개(ST-1~ST-35)다.',
        '통계 전용 도메인은 계획에 없었고, 상품 판매 일 집계 `PRD_SALES_DAILY_STAT`(2차)·재고 일 스냅샷·PG 성능 5분 집계·프로모션 예산 캐시가 도메인마다 따로 있었다.']),
    ('반영 때 정한 해석과 법률 검토 (질문에 없던 부분)', [
        '회원 상태 수와 등급 분포는 01:30 실행 시점 값이고 다시 집계해도 고치지 않는다. 주문 없는 날도 채널마다 0 행을 넣는다. 이상 승인 환불은 매출로 센 주문이 아니라 빼고, 결제 완료로 센 주문의 환불만 넣는다. `REFUND_CNT`를 더했다.',
        '관리자 작업 유형 `STAT_DOWNLOAD`와 권한 동작 `EXPORT`는 반영 범위 때 통계 블록 번호로 알렸으나 값이 속한 시스템·관리자 그룹의 늦은 블록 번호(103682, 102825)로 받았다.',
        '법률 검토 질문 ST-36~ST-38(처리 근거, 접속 기록, 다운로드 권한 동작)은 세부 목록에 없어 싣지 않았고 결정 기록에 있다.']),
]


def main(out):
    t = S.t
    n = sum(len(v) for v in D.values())
    assert n == 34, n  # 원문 제목은 "32개"이나 목록은 34개 (기록 주)
    used = {d for v in D.values() for r in v for d in r[3]}
    assert used == set(DEC), sorted(set(DEC) ^ used)
    b = [S.head('통계', len(AXES), '축', n, '패턴 검토 2026-12-10 · 결정 2026-12-10 · 테이블 이름은 모두 후보 · 1차 테이블 2개', [
        f'운영 기반 묶음의 통계 설계 패턴 {n}개({len(AXES)}개 축)다. 패턴 검토 원문(결정 기록 ST-1 경위에 옮긴 것)과 결정 ST-1~ST-35를 패턴마다 실었다. 1-3은 결정 두 개(ST-1 번호 접두어, ST-2 테이블 이름 규칙)로 물었다. 법률 검토 질문 ST-36~ST-38은 세부 목록에 없어 싣지 않았고 결정 기록에 있다.',
        S.GUIDE,
        '각 축 머리의 패턴 비교 표와 "이 몰에 맞는 안"은 검토 단계 원문이고, 세부 패턴 아래 선택지 표·추천·결정은 결정 기록(ST-n)의 원문이다.',
        '결정 원문은 <code>docs/pdf/테이블_컬럼/10_운영기반/운영기반_컬럼검토_결정.pdf</code>의 통계 부에 있다.'])]
    b.append(S.toc([(f'축 {a[0]}. {a[1]}', [(r[0], r[1], ', '.join(DEC[d][7] + f' ({d})' for d in r[3]) or '이미 정함') for r in D[int(a[0])]]) for a in AXES]))
    b.append(S.review(REVIEW))
    shown = {}
    for a in AXES:
        b.append(S.group(f'축 {a[0]}. {a[1]}', a[2]))
        b.append('<div class="pat"><h3>패턴 비교 (검토 단계 원문)</h3>' + R.md(axis_md(int(a[0]))) + '</div>')
        for r in D[int(a[0])]:
            no = r[0]
            b.append('<div class="pat">' + S.pat_head(no, r[1], r[2] if r[3] else ''))
            if not r[3]: b.append(S.settled_box('시스템 결정', r[2].replace(_K, '')))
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
    open(out, 'w', encoding='utf-8').write(S.page('통계 설계 패턴', ''.join(b)))
    print(out, n)


if __name__ == '__main__':
    main(sys.argv[1])
