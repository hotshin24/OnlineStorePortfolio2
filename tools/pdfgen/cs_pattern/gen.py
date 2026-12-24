# 고객센터(고객 지원 묶음, 접두어 CLM) 설계 패턴 검토본 (8개 축, 세부 44개). 2026-12-08 패턴 검토 원문(cs/orig/0_패턴검토.md, 결정 기록 CL-43 경위)과 결정 CL-43~CL-85를 패턴마다 싣는다. rvw_pattern/gen.py와 같은 구조.
# 축별 패턴 비교 표·문단은 패턴 검토 원문의 "### 축 N. …" 절을 그대로 읽어 각 축 머리에 싣는다. 세부 항목 문구는 원문 "세부 항목 전체 목록" 그대로다.
# 사용: python3 tools/pdfgen/cs_pattern/gen.py <출력.html>  → Chrome headless로 PDF
import os, sys, re

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path[:0] = [os.path.join(HERE, '..'), os.path.join(HERE, '..', 'cs')]
import pattern_shell as S
import importlib.util as _u
_s = _u.spec_from_file_location('cs_col_review', os.path.join(HERE, '..', 'cs', 'col_review.py'))
R = _u.module_from_spec(_s)
_s.loader.exec_module(R)
S.META0 = '자체 브랜드 패션 온라인몰 DB 설계 · MySQL 8.4 LTS'
LEGAL = {f'CL-{n}' for n in range(86, 117)}  # 2026-12-20 CL-107~CL-116(1차 반품 신청)도 패턴 단계 뒤의 결정. 2026-12-13 CL-103~CL-106(1차 사업자 정보·배송 반품 안내·처리방침·약관)도 같음. 넘김 받기 CL-99~CL-102(2026-12-12~13)도 같음. 법률 검토 질문(CL-86~CL-91)은 패턴 검토 세부에 없어 세부 대조에서 뺀다. 넘김 받기(CL-92~CL-98)도 같음 (리뷰 LEGAL과 같은 방식)
DEC = {c[0]: c for c in R.C if c[0] not in LEGAL}
PAT = R.ORIG[0]

def axis_md(n):  # 패턴 검토 원문의 "**축 n. …**" 절 본문
    a = PAT.index(f'### 축 {n}. ')
    b = min(x for x in (PAT.find('\n### ', a + 5), PAT.find('\n---', a + 5), PAT.find('\n## ', a + 5)) if x > 0)
    return PAT[a:b].split('\n', 1)[1].strip()

AXES = [
    ('1', '문의 종류와 테이블 구성', '1:1 문의와 상품 Q&A, 업무 구분, 비회원, 문의 번호, 접수 경로, 상품 Q&A 공개.'),
    ('2', '문의 대상 연결', '대상 FK, 대상 목록, 소속 검사, 클레임 연결, 다른 도메인 칸의 FK 전환.'),
    ('3', '질문·답변 대화 구조', '메시지 테이블, 작성자·내부 메모, 수정·숨김, 재문의, 만족도.'),
    ('4', '상태, 담당 배정, 처리 기한', '상태, 상태 이력, 담당, 기한 계산, 시각 캐시, 자동 종료, 기한 감시.'),
    ('5', '상담 기록 (전화·채팅·내부 메모)', '전화·채팅 문의 행, 외부 상담 번호, 녹취, 대리 처리, 배송 신고.'),
    ('6', '첨부·증빙 파일', '첨부 테이블, 한도, 민감 증빙, 검사.'),
    ('7', '문의 유형·FAQ·답변 템플릿', '문의 유형, FAQ, 답변 템플릿, 약관 본문.'),
    ('8', '개인정보, 보관, 법정 요구 처리, 차수', '비회원 연락처, 보유 기간, 탈퇴 분리 보관, 개인정보 요구, 권리침해, 악성 문의, 접속 기록, 차수.'),
]
_K = '이미 정한 결정이라 묻지 않았다(질문 목록 메시지 첫 문장). '
_ITEMS = re.findall(r'^(\d-\d) (.+)$', PAT.split('## 세부 항목 전체 목록')[1], re.M)
_TXT = dict(_ITEMS)
_MAP = {**{f'1-{k}': f'CL-{42 + k}' for k in range(1, 7)}, **{f'2-{k}': f'CL-{48 + k}' for k in range(1, 6)}, **{f'3-{k}': f'CL-{53 + k}' for k in range(1, 6)},
        **{f'4-{k}': f'CL-{58 + k}' for k in range(1, 8)}, **{f'5-{k}': f'CL-{65 + k}' for k in range(1, 6)}, **{f'6-{k}': f'CL-{70 + k}' for k in range(1, 5)},
        **{f'7-{k}': f'CL-{74 + k}' for k in range(1, 5)}, **{f'8-{k}': f'CL-{78 + k}' for k in range(1, 7)}, '8-8': 'CL-85'}
# (번호, 항목(원문 그대로), 검토 단계 설명, 결정 번호들)
D = {}
for no, txt in _ITEMS:
    a = int(no[0])
    if no == '8-7':
        D.setdefault(a, []).append((no, txt, _K + '상담원이 고객 개인정보를 조회하면 개인정보 접속 기록 `SYS_PII_ACCESS_LOG`에 사유 `CUSTOMER_INQUIRY`로 남긴다 (시스템 결정, 민감 증빙 열람도 같음 CL-73 A).', ()))
    else:
        D.setdefault(a, []).append((no, txt, '', (_MAP[no],)))

REVIEW = [
    ('먼저: 이미 정해진 것 (다시 묻지 않음)', [
        '도메인 통합 DG-1 C·DG-3 A(접두어 `CLM_`), 전시 PM-75 A(공지는 전시, 고객센터는 FAQ·문의), 회원 28-11(문의·Q&A 3년)·C-258·법률 L3(탈퇴 분리 보관), 선행 6-1 C·6-2(상태 이력·파일 테이블), 선행 16(상담원은 관리자 계정).',
        '다른 도메인이 기다리는 칸: 주문 OC-297 A·OC-205 A, 재고 IC-300 A, 리뷰 PM-143 A, 배송 DC-73 B·DC-137 A, 회원 C-151 A·39-3·C-175, 상품 PC-231 A, 클레임 CL-4 A, 회원 제재 사유 `ABUSIVE_INQUIRY`, 회원 37-2 B(닉네임).',
        '기록 주: 패턴 검토 원문은 세부 항목을 "42개"로 적었으나 목록은 44개다. 8-7은 시스템 결정으로 정해져 묻지 않아 질문은 43개(CL-43~CL-85)다.']),
    ('반영 때 정한 해석과 추가 확인 (질문에 없던 부분)', [
        '주문 접수 경로 그룹에 더하는 `EMAIL`의 번호는 고객센터 블록에서 받고, 문의 행을 지울 때 가리키는 행 검사는 앱 검사다.',
        '탈퇴 분리 보관 일시 `PII_ARCHIVED_AT`(두 테이블), 상품 Q&A 탈퇴 때 회원 ID NULL, 법정 문서의 선택 동의 안내문 동의 항목·본문 해시, 비회원 신청인 CHECK의 내부 등록·분리 보관·파기 예외는 반영 때 정리했다.']),
]


def main(out):
    t = S.t
    n = sum(len(v) for v in D.values())
    assert n == 44, n
    used = {d for v in D.values() for r in v for d in r[3]}
    assert used == set(DEC), sorted(set(DEC) ^ used)
    b = [S.head('고객센터', len(AXES), '축', n, '패턴 검토 2026-12-08 · 결정 2026-12-08 · 테이블 이름은 모두 후보 · 검토할 때는 모두 2차(지금은 3차)', [
        f'고객 지원 묶음의 고객센터 설계 패턴 {n}개({len(AXES)}개 축)다. 패턴 검토 원문(결정 기록 CL-43 경위에 옮긴 것)과 결정 CL-43~CL-85를 패턴마다 실었다. 이미 정해져 묻지 않은 8-7(상담원 조회 접속 기록)은 정해진 결정을 적었다. 법률 검토 질문 CL-86~CL-91은 세부 목록에 없어 싣지 않았고 결정 기록에 있다.',
        S.GUIDE,
        '각 축 머리의 패턴 비교 표와 "이 몰에 맞는 안"은 검토 단계 원문이고, 세부 패턴 아래 선택지 표·추천·결정은 결정 기록(PM-n)의 원문이다.',
        '결정 원문은 <code>docs/pdf/테이블_컬럼/07_고객지원/고객지원_컬럼검토_결정.pdf</code>의 고객센터 부에 있다.'])]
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
    open(out, 'w', encoding='utf-8').write(S.page('고객센터 도메인 설계 패턴', ''.join(b)))
    print(out, n)


if __name__ == '__main__':
    main(sys.argv[1])
