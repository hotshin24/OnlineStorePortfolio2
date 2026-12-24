"""PDF 관리대장을 만든다 (2026-12-24 사용자 지시 "docs/pdf 하위의 모든 PDF를 전수 조사하고 업데이트 대상으로 관리하라").

python3 tools/pdfgen/ledger/ledger.py --disk <공용 폴더>   → docs/문서관리/PDF_관리대장.tsv, 요약은 화면
- 저장소에 없는 PDF(법률, 질문 등)는 --disk로 준 폴더에서 센다. 이름만 적고 내용은 적지 않는다.
- 규칙(RULES)이 원본, 갈래, 담당, 반영할 것을 정한다. 맞는 규칙이 없는 PDF가 있으면 멈춘다.
- 업데이트를 마치면 docs/문서관리/PDF_완료기록.tsv에 한 줄을 더한다(경로, 기준 커밋, 확인한 세션, 확인한 것, 단계 1~4).
  그 뒤에 원본이나 PDF가 바뀌지 않았으면 적은 단계로 나온다. 1단계(글자만 확인)는 완료가 아니다.
"""
import collections, os, re, subprocess, sys, unicodedata

ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), '../../..'))
OUT, DONE = 'docs/문서관리/PDF_관리대장.tsv', 'docs/문서관리/PDF_완료기록.tsv'
nf = lambda s: unicodedata.normalize('NFC', s)
P = 'tools/pdfgen/'


def git(*a):
    return subprocess.run(['git', '-c', 'core.quotepath=off', *a], cwd=ROOT, capture_output=True, text=True, check=True).stdout


# (경로 정규식, 갈래, 원본, 담당, 반영할 것). 갈래: 현재 = 지금 상태를 설명, 기록 = 당시 기록, 제외, 보류
# 반영할 것이 비어 있으면 원본이 PDF보다 새것인지로만 판단한다.
RULES = [
    (r'법률/', '제외', '법령 원문', '-', '올리지 않음, 고치지 않음 (사용자 지시, CLAUDE.md Git 절)'),
    (r'법률검토/_src/', '제외', '법률검토 생성기의 원본', '-', '올리지 않음 (사용자 지시)'),
    (r'법률검토/', '제외', '법률검토/_src', '-', '저장소에 올리지 않음 (사용자 지시). 법률 결정이 바뀔 때만 이 컴퓨터에서 고침'),
    (r'질문/', '제외', P + 'interview (올리지 않음)', '-', '저장소에 올리지 않음 (2026-12-20 사용자 지시). 내용은 사용자가 말할 때 고침'),
    (r'학습/', '제외', P + 'study (올리지 않음)', '-', '사용자 개인 학습 자료'),
    (r'결정/[^/]+/chatgpt', '제외', '외부 검토 자료', '-', '올리지 않음 (Git 절의 검사 대상)'),
    (r'스케줄/', '보류', '생성기 없음', '-', '사용자가 스케줄을 말할 때만 고침 (2026-12-09 사용자 지시)'),
    (r'후보테이블/', '기록', '생성기 없음', '-', '2026-11-21 기준 기록. 지금 기준은 테이블_컬럼'),
    (r'설계패턴/축별/(결제도메인_설계패턴_6|배송도메인_설계패턴_5|상품도메인_설계패턴_7|주문도메인_설계패턴_9)개축', '기록', '사용자가 준 외부 정리본', '-', '덮어쓰지 않음 (CLAUDE.md 저장소 구조)'),
    (r'설계패턴/공급정산_정산_패턴검토', '기록', '생성기 없음', '-', '결정 전의 검토본'),
    (r'결정/AI결정/', '기록', P + 'ai', '7번', ''),
    (r'결정/구현결정/', '기록', P + 'impl', '3번', ''),
    (r'결정/명명규칙결정/', '기록', P + 'naming', '1번', ''),
    (r'결정/운영기반결정/', '기록', P + 'util/split_decisions.py', '2번', ''),
    (r'결정/(회원|선행)결정/', '기록', P + 'decision_change', '10번', ''),
    (r'결정/', '기록', P + 'util/split_decisions.py', '10번', ''),
    (r'API/운영_API', '현재', P + 'api|backend/src/main/java', '3번', 'API 380 → 403개. 원본은 11번이 채움(12-24), PDF는 26일'),
    (r'API/자동_배치', '현재', P + 'api/batch.py|' + P + 'bat|' + P + 'aidb', '3번', ''),
    (r'구현/DB제약', '현재', P + 'impl/neg_report.py|' + P + 'ddl/neg', '2번', '위반 사례 245 → 292개, 테이블 이름이 바뀌기 전 것'),
    (r'구현/V파일', '현재', P + 'impl/vfiles.py|db/migration', '2번', ''),
    (r'구현/로컬DB', '현재', P + 'impl/local_db_guide.html|compose.yaml', '2번', ''),
    (r'구현/백엔드시험', '현재', P + 'impl/test_report.py|backend/src/test/java', '3번', '시험 547개 → 26일 통합 기준의 수. AI 시험이 없음'),
    (r'구현/대용량DB', '현재', '생성기 없음', '4번', '대용량 DB의 회원 목록과 대조'),
    (r'구현/화면테스트', '기록', '생성기 없음', '6번', '1~5단계 기록. 뒤에 생긴 시험은 프론트엔드 현황에 적음'),
    (r'메뉴얼/', '현재', P + 'manual', '11번', '원본은 지금 화면에 맞춤(12-24, 11번). 새 사진과 PDF는 25~26일'),
    (r'시나리오/', '현재', P + 'scenario/gen.py', '3번', '바뀐 테이블 이름, 반품 신청(클레임 1차), 테이블과 작업 수'),
    (r'용어집/DB', '현재', P + 'glossary', '2번', ''),
    (r'용어집/업무', '현재', P + 'glossary', '8번', '12-16 뒤의 용어(소셜 로그인, 반품 신청, AI 도우미)와 바뀐 테이블 이름'),
    (r'점검표/프론트', '현재', P + 'checklist/frontend.py', '6번', '12-20 뒤의 화면(반품, 주소록, 대시보드, AI)'),
    (r'점검표/백엔드', '현재', P + 'checklist/backend.py', '3번', '바뀐 테이블 이름, 테이블·작업 수'),
    (r'점검표/', '현재', P + 'checklist', '2번', '바뀐 테이블 이름, 1차 테이블 수'),
    (r'정책명세/정책값', '현재', P + 'common/policy_list.py', '2번', ''),
    (r'정책명세/운영기반', '현재', P + 'policy', '2번', ''),
    (r'정책명세/', '현재', P + 'policy', '8번', '12-22 뒤의 구현(1차 안정화 STB, 도서산간)과 대조. AI 조항은 승인된 것만'),
    (r'종합점검/테이블_컬럼', '현재', P + 'overview/counts.py', '2번', ''),
    (r'종합점검/답변한', '현재', P + 'overview/inspection', '1번', '12-21 뒤에 답한 질문'),
    (r'종합점검/백엔드', '현재', P + 'overview/inspection/status_docs.py', '3번', 'API·시험·작업 수, AI'),
    (r'종합점검/프론트', '현재', P + 'overview/inspection/status_docs.py', '6번', '화면과 시험 수, AI 화면'),
    (r'종합점검/종합점검', '현재', P + 'overview/inspection/status_docs.py', '1번', '다른 현황을 고친 뒤 마지막에'),
    (r'종합점검/', '현재', P + 'overview/inspection/status_docs.py', '4번', '26일 오전 대용량 DB를 켤 때 다시 조회'),
    (r'지시규칙/', '현재', P + 'rules/rules.py|docs/db/00_conventions.md', '10번', '공통 명명 정책(NS-1~NS-26)과 바뀐 이름'),
    (r'설계패턴/전체도메인', '현재', P + 'overview/gen.py', '10번', ''),
    (r'설계패턴/', '현재', P + 'axes', '10번', '12-20 뒤의 결정 번호 범위와 바뀐 결정'),
    (r'테이블_컬럼/검토/', '기록', P + 'review', '2번', '12-18 기준 검토. 이름 변경은 명명 결정에 있음'),
    (r'테이블_컬럼/[^/]*공통/', '현재', P + 'common|' + P + 'cmm', '2번', ''),
    (r'테이블_컬럼/[^/]+/.*결정\.pdf', '기록', '도메인의 결정 기록 원본(col_review 등)', '2번', ''),
    (r'테이블_컬럼/', '현재', '도메인의 data.py', '2번', ''),
    (r'화면/AI서비스/', '현재', P + 'screen/ai_review', '12번', '승인 전 검토 자료. 서비스가 승인될 때마다 고침'),
    (r'화면/프론트엔드/', '현재', P + 'screen/frontend', '6번', '12-21 뒤에 바뀐 화면만 (체크아웃, 결제, 레이아웃, 상품, 출고, 결제 관리). AI 화면은 승인 뒤'),
    (r'화면/', '현재', P + 'screen', '6번', '12-21 뒤에 바뀐 화면과 바뀐 컬럼 이름. AI는 승인된 것만'),
]
DOM = {'01': 'cols', '02': 'prd', '03': 'ord', '04': 'pay', '05': 'inv', '06': 'dlv', '07': 'clm|cs', '08': 'prm|dsp|rvw',
       '09': 'wms|stl|sou', '10': 'common|adm|sys|bat|ntf|stat|aidb'}


# 폴더 하나에 원본이 여럿인 문서는 자기 원본만 본다 (2026-12-25: 옆 파일이 바뀌었다고 다시 만든 문서까지 "업데이트 필요"로 돌아가던 것)
SCREEN = {
    '관리자_계정': 'admin_account', '관리자_장바구니': 'admin_cart', '관리자_배송': 'admin_delivery', '관리자_전시': 'admin_display',
    '관리자_고객센터': 'admin_inquiry', '관리자_재고_입고': 'admin_inventory_inbound', '관리자_재고입고': 'admin_inventory_inbound',
    '관리자_재고': 'admin_inventory', '관리자_회원': 'admin_member', '관리자_운영': 'admin_operations', '관리자_주문': 'admin_order',
    '관리자_결제': 'admin_payment', '관리자_가격': 'admin_price', '관리자_상품마스터': 'admin_product_master', '관리자_상품': 'admin_product',
    '관리자_프로모션': 'admin_promotion', '관리자_리뷰': 'admin_review', '관리자_정산': 'admin_settlement', '관리자_출고작업': 'admin_shipment_work',
    '관리자_생산소싱': 'admin_sourcing', '관리자_통계': 'admin_stat', '관리자_시스템': 'admin_system', '관리자_창고': 'admin_warehouse',
    '장바구니': 'cart', '회원계정': 'member_account', '회원_계정': 'member_account', '쿠폰': 'member_coupon', '배송조회': 'member_delivery', '전시': 'member_display',
    '고객센터': 'member_inquiry', '로그인_가입': 'member_login', '메인': 'member_main', '주문목록': 'member_order_list',
    '개인정보처리방침': 'member_privacy_terms', '상품목록': 'member_product_list', '상품상세': 'member_product', '리뷰': 'member_review',
    '배송반품안내': 'member_shipping_returns', '주문상세': 'order_detail', '주문서': 'order', '결제': 'payment'}
POLICY = {'회원': 'content', '상품': 'prd_content', '주문': 'ord_content', '결제': 'pay_content', '배송': 'dlv_content', '재고': 'inv_content',
          '마케팅전시': 'prm_content|dsp_content|rvw_content', '고객지원': 'clm_content|cs_content', '공급정산': 'wms_content|stl_content|sou_content',
          '운영기반': 'common_content|adm_content|sys_content|bat_content|ntf_content|stat_content'}


def own_source(q, src):
    """이 PDF의 원본 파일. 못 찾으면 멈춘다 (폴더 전체로 되돌아가 숫자가 틀리는 것보다 낫다)."""
    n = os.path.basename(q)
    m = re.match(r'화면/프론트엔드/(관리자|고객)_(\d\d)_', q)
    if m:
        d = os.path.join(ROOT, P + 'screen/frontend')
        f = [x for x in os.listdir(d) if x.startswith(('admin_' if m.group(1) == '관리자' else 'customer_') + m.group(2) + '_') and x.endswith('.html')]
        assert len(f) == 1, (q, f)
        return P + 'screen/frontend/' + f[0]
    if re.match(r'화면/(관리자|회원)/', q):
        k = [x for x in SCREEN if n.startswith(x + '_화면')]
        assert len(k) == 1, (q, k)
        return P + 'screen/' + SCREEN[k[0]] + '.html'
    m = re.match(r'정책명세/(.+?)(도메인)?_정책명세\.pdf', q)
    if m:
        return '|'.join(P + 'policy/' + x + '.py' for x in POLICY[m.group(1)].split('|'))
    return src


# 확인 단계 (2026-12-24 사용자 지시: 글자가 같은 것만으로 완료로 보지 않는다)
LEVEL = {1: '1단계 글자만 확인, 내용 대조 대기', 2: '2단계 내용 확인, 연결 확인 대기', 3: '3단계 담당 완료, 독립 확인 전', 4: '4단계 독립 확인 완료'}


def level(d):
    """완료 기록의 다섯째 칸(단계). 비어 있으면 적은 글로 정하고, 모르면 낮은 쪽으로 본다."""
    if len(d) > 4 and d[4].strip() in ('1', '2', '3', '4'):
        return int(d[4])
    return 2 if len(d) > 3 and re.search('본문을 읽고|전 조항을 DDL', d[3]) else 1


def main():
    if '--disk' not in sys.argv:   # 빼면 저장소에 없는 PDF 200여 개가 대장에서 사라진다
        sys.exit('쓰는 법: python3 tools/pdfgen/ledger/ledger.py --disk <공용 폴더>')
    disk = sys.argv[sys.argv.index('--disk') + 1]
    tracked = {nf(x) for x in git('ls-files', 'docs/pdf').split('\n') if x.lower().endswith('.pdf')}
    local = set()
    for r, _, fs in os.walk(os.path.join(disk, 'docs/pdf')):
        for f in fs:
            if f.lower().endswith('.pdf') and not f.startswith('._'):
                local.add(nf(os.path.relpath(os.path.join(r, f), disk)))
    last, cur = {}, None
    for l in git('log', '--format=@%h|%ct|%cd', '--date=format:%Y-%m-%d %H:%M', '--name-only', '--', 'docs/pdf').split('\n'):
        if l.startswith('@'):
            cur = l[1:].split('|')
        elif l:
            last.setdefault(nf(l), cur)
    memo = {}

    def src_time(src):
        if src not in memo:
            paths = [p for p in src.split('|') if os.path.exists(os.path.join(ROOT, p))]
            o = git('log', '-1', '--format=%ct|%h', '--', *paths).strip() if paths else ''
            memo[src] = o.split('|') if o else None
        return memo[src]

    done = {}
    if os.path.exists(os.path.join(ROOT, DONE)):
        for l in open(os.path.join(ROOT, DONE), encoding='utf-8').read().split('\n')[1:]:
            if l.strip():
                c = l.split('\t')
                done[c[0]] = c
    noted = {}   # 완료 기록의 줄이 올라간 시각. PDF가 그 뒤에 바뀌면 다시 확인해야 한다
    if done:
        t = 0
        for l in git('blame', '--line-porcelain', '--', DONE).split('\n'):
            if l.startswith('committer-time '):
                t = int(l.split()[1])
            elif l.startswith('\t'):
                noted[l[1:].split('\t')[0]] = t
    times = {}   # HEAD에 든 커밋의 시각 (앞 7자리)
    for l in git('log', '--format=%H %ct').split('\n'):
        if l:
            times[l[:7]] = int(l.split()[1])
    rows, miss = [], []
    for p in sorted(tracked | (local - tracked)):
        q = p[len('docs/pdf/'):]
        rule = next((r for r in RULES if re.match(r[0], q)), None)
        if not rule:
            miss.append(p)
            continue
        _, kind, src, who, todo = rule
        m = re.match(r'테이블_컬럼/(\d\d)_', q)
        if m and m.group(1) in DOM and '결정.pdf' not in q:
            src = '|'.join(P + d for d in DOM[m.group(1)].split('|'))
        src = own_source(q, src)
        h = last.get(p) if p in tracked else None
        s = src_time(src) if '/' in src and kind in ('현재', '기록') else None
        newer = bool(h and s and int(s[0]) > int(h[1]))
        d = done.get(p)
        if kind == '제외':
            st = '제외'
        elif kind == '보류':
            st = '보류 (사용자 지시 때만)'
        elif d and h and noted.get(p, 0) >= int(h[1]) and times.get(d[1][:7], 0) >= (int(s[0]) if s and kind == '현재' else 0):   # PDF는 완료 줄보다 먼저(또는 함께) 올라가고, 적은 기준 커밋에 원본의 마지막 변경이 들어 있어야 한다. 결정 기록은 원본 하나를 수백 개가 함께 써서 원본의 시각은 보지 않는다. 원본과 글자가 같은지는 26일 통합 커밋에서 다시 비교한다
            st = LEVEL[level(d)]
        elif kind == '기록':
            st = '기록 유지, 내용 대조 대기' if who != '-' else '기록 유지'
        elif todo:
            st = '업데이트 필요'
        elif newer:
            st = '확인 필요 (원본이 더 새것)'
        else:
            st = '최신으로 봄, 확인 전'
        note = todo or ('원본의 마지막 변경 ' + s[1] if newer else '')
        rows.append([p, src.replace('|', ', '), kind, h[2] if h else '저장소에 없음', h[0] if h else '-', note, who, st, (d[3] if d else '')])
    assert not miss, miss[:20]
    os.makedirs(os.path.join(ROOT, 'docs/문서관리'), exist_ok=True)
    with open(os.path.join(ROOT, OUT), 'w', encoding='utf-8') as f:
        f.write('\t'.join(['파일 경로', '원본 문서', '갈래', '마지막 업데이트', '기준 커밋', '반영할 변경, 제외 근거', '담당', '상태', '확인한 것']) + '\n')
        for r in rows:
            f.write('\t'.join(r) + '\n')
    print('모두', len(rows), '| 저장소', len(tracked), '| 이 컴퓨터에만', len(rows) - len(tracked))
    for i, name in ((2, '갈래'), (7, '상태')):
        print(name, dict(collections.Counter(r[i] for r in rows).most_common()))
    t = collections.defaultdict(collections.Counter)
    for r in rows:
        if r[6] != '-':
            t[r[6]][r[7].split(' (')[0]] += 1
    for k in sorted(t, key=lambda x: int(x[:-1])):
        print(k, dict(t[k]))


main()
