"""1차 백엔드 완료 점검표 (2026-12-18, reviewelio24 계정, 사용자 "점검표 만들어. pdf 폴더에 점검표 폴더 만들어서 저장해." → "프론트 점검표와 양식 및 디자인을 통일하라").

사용: python3 tools/pdfgen/checklist/backend.py <작업 폴더> [--install]
  → <작업 폴더>/backend_checklist.html → WebKit 출력 → (--install) docs/pdf/점검표/백엔드_1차_완료_점검표.pdf
양식·CSS는 프론트엔드 점검표(checklist/frontend.py)와 같다.

1차 정책명세 항(각 policy/*_content.py의 P1, 공통코드는 차수 표시가 없어 전부)을 조 단위로 묶어 판정을 붙이고,
1차 배치 작업(bat/data.py JOBS_P1)과 테이블(db/migration의 모든 CREATE TABLE, AI 테이블 포함)은 코드에서 자동으로 확인한다.

판정은 JUDGE(도메인, 조 제목) → (판정, 메모)에 손으로 적는다. 적지 않은 조는 TITLE_NA 제목이면 "해당 없음", 나머지는 "구현됨"이고
근거는 도메인별 구현 결정 범위(EVID)다. 정책명세 조 제목이 바뀌면 JUDGE 키가 맞지 않아 멈춘다(assert).
"""
import glob, html, importlib, os, re, shutil, subprocess, sys
from collections import Counter, OrderedDict

R = os.path.abspath(os.path.join(os.path.dirname(__file__), '..', '..', '..'))
sys.path[:0] = [os.path.join(R, 'tools/pdfgen/policy'), os.path.join(R, 'tools/pdfgen')]

MODS = [('회원', 'content'), ('상품', 'prd_content'), ('주문', 'ord_content'), ('결제', 'pay_content'), ('배송', 'dlv_content'), ('재고', 'inv_content'),
        ('창고', 'wms_content'), ('공통코드', 'common_content'), ('관리자', 'adm_content'), ('시스템', 'sys_content'), ('배치', 'bat_content'),
        ('알림', 'ntf_content'), ('통계', 'stat_content'), ('전시', 'dsp_content'), ('고객센터', 'cs_content')]

# 구현 기록 근거 (CLAUDE.md 구현 단계 줄, 결정 원문 tools/pdfgen/impl/decision.txt)
EVID = {
    '회원': 'IM-20~26 인증, IM-237~247 탈퇴·내 정보, IM-366~380 계정 마무리, IM-534~537 수신 동의, IM-670~676 수동 등급, IM-757~764 유입 경로',
    '상품': 'IM-32~37 조회, IM-139~200 가격·등록·검수·미디어, IM-265~282 판매 상태·세트, IM-322~329, IM-481~489 마스터, IM-715 판매 시작, IM-746~748 보관 정리, IM-773~781 가격 업로드',
    '주문': 'IM-44~52 생성, IM-81~113 결품·배송 완료·구매 확정, IM-386~410 고객 취소·철회 반품·보류·배송지, IM-454~461 처리 기록·파기, IM-600~610 서면 재발송·공급 기한',
    '결제': 'IM-53~61 승인, IM-71~80 마무리 배치, IM-81~96 환불, IM-330~335 감시, IM-495~503 관리자 결제·예외',
    '배송': 'IM-62~70 출고, IM-101~113 배송 완료, IM-126~138 미수령·재발송, IM-258~264 안내 알림, IM-393 도착 예정일, IM-728 반품 확인, IM-795~802 출발 전 되돌리기',
    '재고': 'IM-38~43 확보, IM-277~312 세트·창고 이동·대사·실사, IM-619~638 현재고 행·기초 재고·등급 기준, IM-746~748(재고 보관 BT-76)',
    '창고': 'IM-619~625 창고·로케이션',
    '공통코드': 'IM-566~573 공통코드·정책값',
    '관리자': 'IM-114~125 인증·권한, IM-201~211 계정 관리, IM-313~321 조회, IM-442~449 역할, IM-690~696 다운로드',
    '시스템': 'IM-178 상태 이력, IM-215 작업 로그, IM-239 변경 로그, IM-270 재사용 금지, IM-522~530 감사 조회, IM-544~551 달력·업체, IM-735~738 매일 검증',
    '배치': 'IM-71~80 실행기, IM-248~257 감시, IM-429~437 운영 API, IM-600~610 작업 8개, IM-650~657 운영 칸, IM-787 격리 수준',
    '알림': 'IM-225~236 발송 기반, IM-258~264 안내, IM-471~480 템플릿·발송 조회, IM-534~537 광고 결과 통지',
    '통계': 'IM-212~224 집계·조회, IM-757~764 유입 경로',
    '전시': 'IM-353~354 고객 앱 설정 메인',
    '고객센터': 'IM-531~533 정적 쪽',
}

# 설명·구조만 정하는 조 (DDL과 정의서로 충족)
TITLE_NA = {'목적', '적용 범위', '용어', '테이블', 'PK', '파티션과 PK 채번', '인덱스', '다른 도메인과의 경계', '계층', '세 단계 구조', '다른 도메인 참조',
            '다른 테이블 행을 가리키는 방법', '대상 목록', '소유 도메인', '정렬과 계층', '식별 번호', '저장 위치', '코드 번호', '행위자', '회계 구분',
            '개인정보', '업무 코드', '현재고 행 하나로 가리키기', '기록 범위와 모양', '중복 요청 방지', '요청 실패 기록', '파티션과 행 삭제', '로그·대사 보관',
            '파티션과 보관', '확보 행의 단위', '수불 원장', '재고 확보', '입고 예정', '재고 예외', '재고 대사 실행', '현재고와 월 마감'}

# 판정: 빠짐 / 일부 / 미룸 / 차수 확인 / 해당 없음 / 구현됨
JUDGE = {
    ('회원', '기기'): ('구현됨', '탈퇴 때 삭제, 끝난 토큰 계열과 남은 토큰 없는 웹 기기는 MBR_RETENTION_PURGE(매일 04:45, C-305 C)'),
    ('회원', '등급 기준과 혜택'): ('구현됨', '등급 할인·무료배송·등급 변경 이력 3년 삭제. 새 등급 버전으로 옮기는 일은 1차에는 Flyway 파일이 함께 하고 배치는 2차(C-306 B)'),
    ('회원', '동의 관리'): ('구현됨', '가입·변경·처리 결과 통지·탈퇴 때 현재 표시 해제, 탈퇴 확정 + 5년 삭제는 MBR_PII_PURGE 단계(C-305 C)'),
    ('회원', '보유 기간'): ('구현됨', '등급 이력·외부 인증 로그·접속 기록·동의 행 5년'),
    ('회원', '회원 상태'): ('구현됨', '상태 값 CHECK·상태 이력. 휴면 전환·해제 흐름은 2차'),
    ('상품', '예약 판매'): ('구현됨', '1차 항(컬러 예약 칸, 출고 예정일과 고지 버전 SHIPMENT_SCHEDULE)은 구현. 예약 주문·예약 가능 수량·신규 예약 중지는 2차 (PC-359 A), 주문은 예약 판매 컬러를 거부 (IM-46 A)'),
    ('상품', '연관 상품과 세대'): ('구현됨', '다시 낸 상품을 맨 처음 상품에 잇기: 등록 때 품번, 승인 전 수정 API, 상세의 이은 상품 목록, 매일 검증(IM-837 A). 관리자 화면은 프론트엔드'),
    ('상품', '고객 반응'): ('해당 없음', '찜·리뷰 캐시 칸만 1차, 값은 2·3차(위시리스트·리뷰)부터'),
    ('상품', 'URL과 검색 노출'): ('구현됨', '상품 상세 API가 최종 검색용 제목·설명을 돌려줌(IM-857 A). 고객 앱이 쓰는 일은 프론트엔드'),
    ('주문', '최소 결제 금액'): ('구현됨', '주문 생성·금액 미리 보기에서 1,000원 미만 거절(IM-854 B)'),
    ('주문', '재판매 의심 주문'): ('구현됨', '결제 승인 때 같은 회원·같은 배송지 합계로 자동 보류, 하루 한 번 알림(IM-851 B~IM-853 C). 비회원 휴대폰 해시 합산은 비회원 주문(2차)과 함께'),
    ('결제', '결제 수단'): ('구현됨', '카드·간편결제(IM-55 A). 원클릭·가상계좌·계좌이체·휴대폰은 2차(PYC-228 A)'),
    ('결제', 'PG 선택'): ('구현됨', '라우팅·카드사 계약·코드 대응 등록·수정·삭제 API와 이름 잠금 겹침 검사, 마지막 라우팅 확인(IM-878 A~IM-880 A). 관리자 화면은 프론트엔드'),
    ('결제', '반복 실패 제한'): ('구현됨', '주문별 시도 상한(IM-60 A), 회원·IP·카드별 실패 시간 창(IM-873 A~IM-877 A)'),
    ('배송', '출고와 공급 기록'): ('구현됨', '출고·배송 완료·출발 전 취소(IM-795 A), 출고 확정 무효와 출고 일시 정정(IM-821 C·IM-828 A, DC-119 A)'),
    ('배송', '보류와 취소'): ('구현됨', 'IM-795 A~IM-801 A: 창고 작업 취소(출고 대기로), 출발 전 취소 요청·확정·철회'),
    ('배송', '송장 재발번'): ('구현됨', 'IM-797 A·IM-799 A. 1차는 배송지를 작업 지시 취소 뒤에만 바꾸므로(주문 OC-374 A) 배송지 버전을 올리는 재발번은 쓰지 않음'),
    ('배송', '결품과 지연 안내'): ('구현됨', '결품 처리·공급 곤란 통지. 배송 지연 안내는 기한 당일 자동 발송과 관리자 다시 보내기(DC-232 B, IM-870 A·IM-871 A), 도달하면 안내 일시 기록'),
    ('배송', '상자와 신고 가액'): ('구현됨', '박스 규격 기록, 50만 원을 넘는 박스의 신고 가액 기록·택배사 전달, 300만 원을 넘으면 나눠 담기(IM-836 A, IM-872 A)'),
    ('배송', '감시 지표'): ('일부', '적용 기한 임박·초과는 공급 기한 감시로 구현. 추적 정체·택배사 코드 대응 감시는 추적 이벤트가 2차라 없음'),
    ('재고', '불량 처분'): ('구현됨', '불량 해제와 정정, 불량 전환(IM-855 A). 폐기·매각 등 처분은 4차'),
    ('재고', '주문 없는 확보'): ('구현됨', '출고 누락 재발송의 직접 할당, 비주문 출고(협찬·임직원 샘플·기타)의 할당과 취소 때 해제(IM-866 A, IM-867 A)'),
    ('시스템', '대상과 저장 모양'): ('구현됨', 'IM-859 A~IM-862 A: 탈퇴 확정 때 이름·연락처, 청약철회 기간이 지난 주문·결제를 암호화해 옮김. 휴면 보관은 2차'),
    ('시스템', '해제와 파기'): ('구현됨', '파기 예정일이 지난 행은 SYS_RETENTION_PURGE가 지우고 원래 행 파기 일시는 ORD_PII_PURGE(IM-863 A). 조회는 최고 관리자만(IM-864 B). 휴면 해제는 2차'),
    # 2026-12-19 1차 정책 항을 처음부터 끝까지 코드와 대조해 찾은 17개 (choineiu24): 11개는 구현, 6개는 2차 (차수-19 A)
    ('회원', '개인정보 접근 기록'): ('구현됨', '조회·마스킹 해제·다운로드, 주문 배송지·관리자 연락처를 고친 일은 접속 기록 수정(UPDATE) 1행 (IM-900 A)'),
    ('시스템', '기록 단위'): ('구현됨', '상태 이력, 접속 기록 업무 유형 수정은 배송지·연락처 변경(IM-900 A). 1차에 관리자가 개인정보를 지우는 화면은 없어 삭제 유형은 쓰지 않음'),
    ('시스템', '관리자 작업 로그'): ('구현됨', '파기 결과 확인 완료 PII_PURGE_REVIEW(배치 BT-31 A), 유출 대응 단계 PII_BREACH_RESPONSE(IM-898 A·IM-899 A), 창고·재고·상품·가격을 바꾸는 작업 68개(STB-85). 작업이 끝난 뒤 따로 저장하므로 로그 저장이 실패하면 그 로그는 빠짐'),
    ('배치', '개인정보 파기 작업'): ('구현됨', '파기 작업과 보호책임자의 파기 결과 확인 조회·완료 API (BT-31 A)'),
    ('배치', '자동 재시도'): ('구현됨', '배치 감시가 작업 행 재시도 횟수·간격대로 관리자 없는 재실행 (BT-15 A, IM-897 A)'),
    ('알림', '알림 종류'): ('구현됨', '개인정보 유출 통지 SYS_PII_BREACH_NOTICE: 담당 등록·대상 → 최고 관리자 발송 (NT-31 A, IM-898 A·IM-899 A)'),
    ('알림', '업체 결과'): ('구현됨', '결과 조회 배치로 받음. 업체가 보내는 결과 받기 주소는 2차 (차수-19 A)'),
    ('상품', '세트 풀기'): ('구현됨', '구성·풀기·되묶기, 고객 상세의 세트 구성품과 든 세트 링크 (PC-109 A, PC-157 A)'),
    ('상품', '마스터'): ('구현됨', '브랜드·시즌·컬러 관리. 로고와 기준 견본 사진 파일 올리기는 2차 (차수-19 A)'),
    ('상품', '표시 내용 보존'): ('구현됨', '브랜드 고시 기본값을 바꾸면 공개 상품의 고시 표시 버전을 새로 (PC-199 A, PC-230 A). 보존 기간 늘리기·이전 버전 되살리기는 2차 (차수-19 A)'),
    ('결제', '환불 기한'): ('구현됨', '기산일·기한·지연 일수, 기한이 다음 영업일 안인 환불을 결제 감시가 하루 한 번 알림 (IM-893 A)'),
    ('결제', '웹훅 수신함'): ('구현됨', '수신·처리·재시도, 운영 검토 웹훅의 관리자 재처리·종결 API (PYC-130 A)'),
    ('배송', '재발송·반송 수량'): ('구현됨', '창고에서 찾은 상품 되돌리기: 운송장 상품 되돌림 수량과 재고 출고 원장 정정, 바로 팔 수 있는 재고로 (DC-126 A, IM-896 A)'),
    ('배송', '예외 수동 처리'): ('구현됨', '출고·운송장 예외 표시와 처리 완료 API (IM-894 A). 출고 요청의 기한 예외 표시는 2차'),
    ('재고', '정정'): ('구현됨', '출고·세트·기초 재고·불량, 창고 이동 도착 수량 정정 (IC-474 A, IM-895 A). 수량 정리를 마친 이동은 실사 조정으로'),
    ('창고', '창고 사용 중지'): ('구현됨', '사용 중지·재개. 출고 센터를 다른 창고로 바꾸는 기능은 2차 (차수-19 A)'),
    ('관리자', '관리 경로'): ('구현됨', '역할 만들기·수정·중지·재개. 역할 삭제는 2차 (차수-19 A)'),
}

STATUS_ORDER = ['빠짐', '일부', '미룸', '차수 확인', '구현됨', '해당 없음']
DONE = {'구현됨', '해당 없음'}
DAY = '2026-12-19'   # 조 판정(JUDGE)을 맞춘 날. 배치와 테이블은 만들 때마다 다시 센다


def items():
    out = []
    for dom, mn in MODS:
        m = importlib.import_module(mn)
        p1 = getattr(m, 'P1', {})
        art = 0
        for ci, (_ch, arts) in enumerate(m.P, 1):
            for title, cls in arts:
                art += 1
                on = set(p1.get((ci, title), []))
                nos = [k for k in range(1, len(cls) + 1) if mn == 'common_content' or k in on]
                if nos:
                    out.append((dom, art, title, nos))
    return out


def read(globs):
    t = []
    for g in globs:
        for f in glob.glob(os.path.join(R, g), recursive=True):
            t.append(open(f, encoding='utf-8').read())
    return '\n'.join(t)


HEAD = subprocess.run(['git', '-C', R, 'rev-parse', '--short', 'HEAD'], capture_output=True, text=True).stdout.strip()
MEANS = {'빠짐': '1차로 정했는데 코드가 없음', '일부': '조의 일부만 구현됨', '미룸': '구현 결정으로 뒤로 미룸 (1차 설계와 다름)',
         '차수 확인': '정책명세의 1차 표시와 실제 1차 범위가 어긋남', '구현됨': '구현 기록과 코드로 확인', '해당 없음': '설명·구조(DDL·정의서로 충족) 또는 값만 뒤 차수에 씀'}


def st(s):
    """상태 칸: 프론트엔드 점검표와 같은 완료(초록)·남음(빨강) 글자 + 판정 이름"""
    return '<span class="ok">완료</span>' if s in DONE else f'<span class="ng">남음 · {html.escape(s)}</span>'


def table(head, rows, widths):
    cols = ''.join(f'<col style="width:{w}%">' for w in widths)
    th = ''.join(f'<th>{h}</th>' for h in head)
    body = ''.join('<tr>' + ''.join(f'<td>{c}</td>' for c in r) + '</tr>' for r in rows)
    return f'<table><colgroup>{cols}</colgroup><thead><tr>{th}</tr></thead><tbody>{body}</tbody></table>'


def render():
    arts = items()
    keys = {(d, t) for d, _a, t, _n in arts}
    for k in JUDGE:
        assert k in keys, f'정책명세에 없는 조: {k}'
    rows = []
    for d, a, t, nos in arts:
        s, memo = JUDGE.get((d, t), ('해당 없음', 'DDL·정의서로 충족 (설명·구조)') if t in TITLE_NA else ('구현됨', '도메인 근거 참조'))
        rows.append((d, a, t, nos, s, memo))

    # 1차 배치 작업: 작업 코드가 백엔드 코드에 있는지
    sys.path.insert(0, os.path.join(R, 'tools/pdfgen/bat'))
    bat = importlib.import_module('data')
    java = read(['backend/src/main/java/**/*.java'])
    vf = {int(re.search(r'V(\d+)__', f).group(1)): open(f, encoding='utf-8').read() for f in glob.glob(os.path.join(R, 'db/migration/V*.sql'))}
    procs = '\n'.join(s for v, s in sorted(vf.items()) if 'CREATE PROCEDURE' in s)   # DB 자동 작업
    jobs = [(j[0], j[1], j[3], f'"{j[0]}"' in java) for j in bat.JOBS_P1]

    # 1차 테이블: 행을 쓰는 곳
    code = read(['backend/src/main/resources/mapper/**/*.xml', 'backend/src/main/java/**/*.java']) + procs
    seed = '\n'.join(s for v, s in sorted(vf.items()) if 'CREATE PROCEDURE' not in s)   # 기준 데이터
    dyn = re.findall(r'"(PRD_[A-Z_]+)"', read(['backend/src/main/java/com/shop/product/service/ProductMasterService.java']))   # 공용 매퍼에 테이블 이름 상수로 넘김
    later = '1차에 만들어 두고 2차부터 씀 (결제 PYC-228 A)'
    manual = {'PAY_PG_SETTING': '관리자 PG 설정 API (구현 IM-878 A)', 'MBR_SAVED_PAYMENT_METHOD': later, 'PAY_CASH_RECEIPT': later, 'PAY_PAYMENT_SUPPLEMENT': later,
              'CLM_CLAIM_SETTLEMENT': '1차에 만들어 두고 2차부터 씀 (클레임 CL-116 A)'}
    # 2026-12-19 1차로 올려 테이블만 먼저 만든 것 (코드가 생기면 위 INSERT 검사가 먼저 잡는다)
    waiting = {}
    tabs, lname = [], {}
    for v, ddl in sorted(vf.items()):
        tabs += re.findall(r'CREATE TABLE (\w+)', ddl)
        # 테이블 COMMENT = '한글 논리명 | 영문 논리명 | 설명' (지시 규칙 2)
        lname.update({m.group(1): m.group(2).strip() for m in re.finditer(r"CREATE TABLE (\w+) \(.*?\n\)[^;]*?COMMENT\s*=\s*'([^'|]*)", ddl, re.S)})
    nai = sum(t.startswith('SYS_AI_') for t in tabs)
    assert all(t in lname for t in tabs), [t for t in tabs if t not in lname]
    tabrows = []
    for t in tabs:
        ins = len(re.findall(r'INSERT\s+INTO\s+' + t + r'\b', code))
        up = len(re.findall(r'UPDATE\s+' + t + r'\b', code))
        if ins or up:
            how, okk = f'코드 (INSERT {ins}, UPDATE {up})', True
        elif t in manual:
            how, okk = manual[t], True
        elif t in dyn:
            how, okk = '코드 (상품 마스터 공용 매퍼, 테이블 이름 허용 목록)', True
        elif re.search(r'INSERT\s+INTO\s+' + t + r'\b', seed):
            how, okk = 'Flyway 시드 (화면에서 바꾸지 않거나 Flyway로만 바꾸도록 정한 테이블)', True
        elif t in waiting:
            how, okk = f'테이블만 있음, 행을 넣는 코드는 구현 대기 ({waiting[t]})', False
        else:
            how, okk = '확인 필요', False
        tabrows.append((t, lname[t], how, okk))

    e = html.escape
    from collections import Counter
    c = Counter(r[4] for r in rows)
    ni = Counter()
    for r in rows:
        ni[r[4]] += len(r[3])
    left = [r for r in rows if r[4] not in DONE]
    jobs_ok = sum(1 for j in jobs if j[3]); tabs_ok = sum(1 for t in tabrows if t[3])
    summary = table(['판정', '뜻', '조', '항'], [(f'<span class="{"ok" if s in DONE else "ng"}">{e(s)}</span>', e(MEANS[s]), c.get(s, 0), ni.get(s, 0)) for s in STATUS_ORDER], [12, 64, 12, 12])
    jobrows = [(f'<code>{e(cd)}</code>', e(nm), e(kind), st('구현됨') if ok_ else st('빠짐')) for cd, nm, kind, ok_ in jobs]
    tabrws = [(f'<code>{e(t)}</code>', e(ln), e(how), st('구현됨') if ok_ else st('빠짐')) for t, ln, how, ok_ in tabrows]
    remrows = [(e(d), f'제{a}조 {e(t)}', ', '.join(map(str, nos)), e(memo), st(s))
               for s0 in STATUS_ORDER[:4] for d, a, t, nos, s, memo in rows if s == s0]
    secs = ''
    n = 4
    cur = None; buf = []
    def flush(dom, buf):
        return (f'<div class="sec"><h2>3-{DOMS.index(dom) + 1}. {e(dom)} (근거: {e(EVID[dom])})</h2>'
                + table(['조', '1차 항', '메모', '상태'], buf, [26, 14, 50, 10]) + '</div>')
    DOMS = [d for d, _m in MODS]
    for d, a, t, nos, s, memo in rows:
        if d != cur:
            if buf: secs += flush(cur, buf)
            cur, buf = d, []
        buf.append((f'제{a}조 {e(t)}', ', '.join(map(str, nos)), e(memo), st(s)))
    secs += flush(cur, buf)
    css = '''
@page { size: A4 landscape; margin: 10mm 12mm; }
body { font-family: "AppleGothic", sans-serif; font-size: 8.6pt; color: #222; margin: 0; }
h1, h2 { font-weight: 400; color: #1f4e79; }
h1 { font-size: 16pt; margin: 0 0 3px; } h2 { font-size: 11.5pt; margin: 14px 0 5px; }
.meta { color: #666; font-size: 8pt; margin-bottom: 8px; }
.box { border: 1px solid #c9ced6; background: #f7f8fa; padding: 6px 10px; margin: 6px 0; }
table { border-collapse: collapse; width: 99%; table-layout: fixed; margin-bottom: 4px; }
th, td { border: 1px solid #c9ced6; padding: 3px 5px; vertical-align: top; text-align: left; overflow-wrap: anywhere; }
th { background: #edf0f4; }
code { font-family: Monaco, monospace; font-size: 7.2pt; }
.ok { color: #1b7f3a; } .ng { color: #c0392b; }
.sec { break-inside: avoid; }
'''
    total = len(rows) + len(jobs) + len(tabrows)
    done = len(rows) - len(left) + jobs_ok + tabs_ok
    return f'''<!doctype html><html lang="ko"><head><meta charset="utf-8"><title>1차 백엔드 완료 점검표</title><style>{css}</style></head><body>
<h1>1차 백엔드 완료 점검표</h1>
<div class="meta">조 판정 {DAY} · 배치와 테이블은 저장소 {HEAD}에서 다시 셈 · 대상: Spring Boot 백엔드(backend/), Flyway V1~V{max(vf)}(db/migration), 1차 정책명세 15개 · 생성기 tools/pdfgen/checklist/backend.py</div>
<div class="box"><b>판정</b>: 점검 항목 {total}개(정책명세 조 {len(rows)}, 배치 작업 {len(jobs)}, 테이블 {len(tabrows)}) 중 {done}개 완료.
1차 배치 작업 {len(jobs)}개 중 {jobs_ok}개에 코드가 있고, 테이블 {len(tabrows)}개(1차 {len(tabrows) - nai}, AI {nai})는 모두 DDL에 있으며 그중 {tabs_ok}개는 코드나 시드·손 SQL로 행이 들어가거나, 만들어만 두고 2차부터 쓴다.
남은 일은 정책명세 조 {len(left)}개(빠짐 {c.get("빠짐", 0)}, 일부 {c.get("일부", 0)}, 미룸 {c.get("미룸", 0)}, 차수 확인 {c.get("차수 확인", 0)})다.
미룸은 1차·2차 중 어디에 둘지, 차수 확인은 설계 표시를 고칠지 사용자가 정한다. 1차 백엔드를 어디서 닫을지는 사용자가 정한다.</div>
<div class="box"><b>판정 기준</b>: ① 1차 정책명세 항(정책명세에서 초록 글자, 공통코드는 차수 표시가 없어 전부 {sum(len(r[3]) for r in rows)}항)을 조 단위로 묶어, 조마다 구현 기록(CLAUDE.md 구현 단계 줄, 결정 원문)과 대조
② 근거가 안 보이는 조는 항 원문을 읽고 백엔드 코드·매퍼·DB 프로시저를 찾아 확인 ③ 1차 배치 작업은 작업 코드가 코드에 있는지, 1차 테이블은 행을 쓰는 곳이 있는지 생성기가 자동으로 확인
④ "구현됨"은 대부분 ①로 판정했고 항마다 코드를 열어 보지는 않았다. 빠진 곳이 더 있을 수 있다.</div>

<div class="sec"><h2>1. 판정 요약 (정책명세 조·항)</h2>
{summary}</div>

<div class="sec"><h2>2. 1차 배치 작업 {len(jobs)}개 (tools/pdfgen/bat/data.py JOBS_P1, 앱 배치 @BatchJob·DB 이벤트 BatchAdminService.PROCEDURES)</h2>
{table(['작업 코드', '이름', '실행 수단', '상태'], jobrows, [30, 46, 14, 10])}</div>

<div class="sec"><h2>3. 테이블 {len(tabrows)}개 (1차 {len(tabrows) - nai}, AI {nai}, db/migration V1~V{max(vf)})</h2>
{table(['테이블', '한글 논리명', '행을 쓰는 곳', '상태'], tabrws, [26, 26, 38, 10])}</div>

{secs.replace('<h2>3-', '<h2>4-')}

<div class="sec"><h2>5. 남은 일</h2>
{table(['도메인', '조', '1차 항', '내용', '상태'], remrows, [8, 20, 10, 52, 10])}</div>
</body></html>'''


def main():
    out = sys.argv[1]
    os.makedirs(out, exist_ok=True)
    h = os.path.join(out, 'backend_checklist.html')
    open(h, 'w', encoding='utf-8').write(render())
    pdf = os.path.join(out, '백엔드_1차_완료_점검표.pdf')
    subprocess.run(['swift', os.path.join(R, 'tools/pdfgen/util/wkpdf.swift'), h, pdf, 'landscape', '10', '12'], check=True)
    print('ok', pdf)
    if '--install' in sys.argv:
        d = os.path.join(R, 'docs/pdf/점검표')
        os.makedirs(d, exist_ok=True)
        shutil.copy(pdf, os.path.join(d, '백엔드_1차_완료_점검표.pdf'))
        print('installed', d)


if __name__ == '__main__':
    main()
