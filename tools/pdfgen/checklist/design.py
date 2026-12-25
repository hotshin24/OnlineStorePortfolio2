"""설계 1차 완료 점검표 (2026-12-18, choineiu24 계정, 사용자 "설계 1차 완료 점검표 만들어. 지금 백엔드랑 프론트는 진행하고 있어.").

사용: python3 tools/pdfgen/checklist/design.py <출력.html>
      swift tools/pdfgen/util/wkpdf.swift <출력.html> docs/pdf/점검표/설계_1차_완료_점검표.pdf landscape 10 12

생성기가 원본에서 바로 세는 것: 1차 테이블(design_facts.json과 DDL 대조), 도메인별 1차 정책 항, 1차 배치 작업·알림 종류·관리자 메뉴.
CHECKS(점검 결과)와 LEFT_*(남은 일)는 점검한 날 손으로 돌린 결과다. 다시 점검하면 그 값과 design_facts.json(정의서 확정 칸·테스트 행 수)을 고친다.
설계 원본은 고치지 않는다. 남은 일의 고칠 안은 제안이고 결정은 사용자가 한다.
"""
import glob, html, importlib, json, os, re, subprocess, sys

HERE = os.path.dirname(os.path.abspath(__file__)); G = os.path.dirname(HERE); ROOT = os.path.dirname(os.path.dirname(G))
sys.path[:0] = [os.path.join(G, 'policy'), os.path.join(G, 'ddl')]
import model
DAY = '2026-12-25'
HEAD = subprocess.run(['git', '-C', ROOT, 'rev-parse', '--short', 'HEAD'], capture_output=True, text=True).stdout.strip()
F = json.load(open(os.path.join(HERE, 'design_facts.json'), encoding='utf-8'))

# (정의서 폴더 키, 이름, 정책명세 모듈, 위반 사례 파일, 컬럼 검토 질문 수)
DOM = [('cmm', '회원', 'content', 'MBR', 311), ('prd', '상품', 'prd_content', 'PRD', 367), ('ord', '주문', 'ord_content', 'ORD', 388), ('pay', '결제', 'pay_content', 'PAY', 232),
       ('dlv', '배송', 'dlv_content', 'DLV', 250), ('inv', '재고', 'inv_content', 'INV', 614), ('wms', '창고', 'wms_content', 'WMS', 116), ('common', '공통코드', 'common_content', 'CMM', 57),
       ('adm', '관리자', 'adm_content', 'ADM', 55), ('sys', '시스템', 'sys_content', 'SYS', 81), ('bat', '배치', 'bat_content', 'BAT', 80), ('ntf', '알림', 'ntf_content', None, 71),
       ('stat', '통계', 'stat_content', None, 41), ('aidb', 'AI 실행 기록', 'ai_content', 'AI', None), ('clm', '클레임', 'clm_content', None, 42)]
# 1차 테이블 이름은 2026-12-20~21 명명 결정(NS-27~NS-47)에서 사용자가 86개를 확정했고, AI 5개는 AI-94로 승인됐다. 그 뒤 1차가 된 5개는 따로 확정을 받지 않았다
NAME_CAND = {'MBR_DELIVERY_ADDRESS', 'CLM_CLAIM', 'CLM_CLAIM_SETTLEMENT', 'CLM_CLAIM_ITEM', 'CLM_CLAIM_STATUS_HIST'}


def negs(k):
    """위반 사례 수 (ddl/neg/neg_<접두어>.sql의 "-- 번호 설명" 줄)"""
    return len(re.findall(r'^-- \d+', open(os.path.join(G, 'ddl/neg', f'neg_{k}.sql'), encoding='utf-8').read(), re.M))

# ---- 남은 일 가: 사용자 답이 있어야 끝나는 것 (번호, 무엇, 지금 어긋난 곳, 예, 고칠 안) ----
ASK = [
 ('가-1', '분리 보관 테이블을 1차에 둘지',
  '시스템 설계(`PHASE`, 정책명세 제1장·제5장)는 `SYS_PII_ARCHIVE`를 1차로 적었다. 그러나 주문·회원 정책명세에서 이 테이블을 쓰는 항은 1차 표시가 없고, 배치 `ORD_PII_PURGE` 설명에는 들어 있으며, 1차 DDL에는 없다(구현 IM-454는 2차로 봄).',
  '회원이 12-18 탈퇴를 확정하면 주문의 수령인 정보는 주문 행에 그대로 남아 5년 뒤 지워진다. 설계대로면 주문이 끝난 뒤 분리 보관으로 옮겨야 한다.',
  'A 1차에 만들고 탈퇴 회원 주문 이동까지 구현 / B 2차로 내리고 1차 표시·배치 설명을 고침'),
 ('가-2', '회원 쪽 정리 작업 3개를 어느 작업이 맡을지',
  '정의서 삭제 칸은 "일 배치가 지운다"고 적었지만(`MBR_CONSENT` 탈퇴 확정 + 5년, `MBR_DEVICE_SESSION` 끝난 계열 + 정책값 일수) 1차 배치 작업 47개에 맡은 작업이 없다. 새 등급 기준이 시작될 때 회원을 새 버전으로 옮기는 배치(C-164 A)도 없다.',
  '토큰은 로그인할 때마다 행이 늘어 지우지 않으면 1차부터 계속 쌓인다. 동의 기록은 첫 삭제 대상이 5년 뒤다.',
  'A `MBR_PII_PURGE`에 단계를 더함 / B 회원 보관 정리 작업을 새로 둠'),
 ('가-3', '실측 부위 목록이 빈 소분류의 뜻',
  '상품 정책명세(PC-219 A)는 "비우면 그 사이즈 체계의 부위 모두"를 받는다고 정했고, 구현 IM-618 A는 "비어 있으면 실측을 요구하지 않음"으로 정했다. 같은 빈 값이 반대 뜻이다.',
  '비니(FREE)는 목록이 비어 있어 구현에서는 실측 없이 승인되지만 설계 문장대로면 부위를 모두 넣어야 한다.',
  'A 설계를 구현처럼 고침 / B 목록 없음과 실측 안 받음을 다른 값으로 나눔'),
 ('가-4', '배송 지연 안내를 1차에 보낼지',
  '알림 종류 `DLV_DELAYED`는 1차인데 누가 언제 보내는지 정한 항이 없고 템플릿 시드도 없다. 배송 정책명세에는 "알리면 일시를 남긴다"만 있다.',
  '12-21이 공급 기한인 주문이 늦어지면 관리자에게는 매일 알림이 가지만 고객에게는 아무것도 가지 않는다.',
  'A 관리자가 출고 상세에서 보냄 / B 기한 감시 배치가 보냄 / C 2차로 내림'),
 ('가-5', '구현에서 미룬 1차 설계 3묶음의 차수',
  '정책명세에는 1차로 표시돼 있으나 구현 결정으로 뒤로 미룬 것: 예약 판매 주문(IM-46 A), 카드·간편결제 밖의 결제 수단(IM-55 A), PG 밖 환불(IM-495 A). 설계의 1차 표시는 그대로다(백엔드 점검표 "미룸" 조 3개, 항 20개).',
  '가상계좌 결제 항은 초록(1차)인데 고객은 카드와 간편결제만 고를 수 있다.',
  'A 설계 표시를 2차로 내림 / B 1차로 두고 구현'),
 ('가-6', '뜻이 헷갈리는 이름을 고칠지',
  '뜻 검토 1차판에서 찾은 높음 5건, 중간 10건의 답을 아직 받지 않았다. 모두 설명이나 논리명을 고치는 안(A)이 있어 테이블 구조를 바꾸지 않고 끝낼 수 있다.',
  '주문 상품의 판매가는 1개 가격이고 할인액은 줄 합계인데 정의서에 그 말이 없다.',
  '`docs/pdf/테이블_컬럼/검토/…_뜻검토_1차.pdf`에서 항목별로 고름'),
 ('가-7', '출고 누락 재발송 목표일 값',
  '코드 값 `MISSING_ITEM_RESHIPMENT`의 내부 목표 2영업일이 [예]로 남아 있다(공통코드 CM-40 A). 다른 1차 정책값은 확정했는데 이 값은 정책 그룹 밖이라 빠졌다.',
  '12-07(월)에 누락을 확인하면 내부 목표 출고일은 12-09(수)다.',
  'A 2영업일로 확정 / B 다른 값'),
]
# ---- 가의 답 (2026-12-19 1차 경계 질문, bellashoes24 계정 커밋 47d4af72). 값: (답, 끝났는지) ----
ANSWER = {
 '가-1': ('SY-80 A: 1차. 정책명세 표시는 고쳤고 1차 DDL(`SYS_PII_ARCHIVE`)과 탈퇴 회원 주문 이동은 구현 넘김', True),
 '가-2': ('C-305 C·BT-78 A: 동의 5년 삭제는 `MBR_PII_PURGE` 단계, 토큰 계열·웹 기기는 새 1차 작업 `MBR_RETENTION_PURGE`. 등급 새 버전 이동은 C-306 B로 2차(1차는 Flyway 파일이 옮김)', True),
 '가-3': ('PC-360 A: 빈 목록 = 실측 안 받음 (구현 IM-618 A와 같게)', True),
 '가-4': ('DC-232 B·NT-68: 공급 기한 감시가 기한 당일 미출발 요청마다 자동 발송, 발송 키 `{출고 요청 ID}`', True),
 '가-5': ('예약 판매 주문은 PC-359 A로 2차. 결제 수단 4개(원클릭·가상계좌·계좌이체·휴대폰)와 PG 밖 송금 환불, 현금영수증, 결제대금예치도 PYC-228 A로 2차. 1차는 카드·간편결제', True),
 '가-6': ('논리명·설명은 고침(C-307 A, PC-361 A, OC-384 B, PYC-222 B, PYC-223 B). 물리명 8건도 한쪽으로 맞춤(PC-362, OC-387, PYC-227, DC-236, IC-549, SY-81, ST-41, WC-273, V 파일·백엔드·관리자 앱까지)', True),
 '가-7': ('DC-233 A: 2영업일 확정', True),
}
# ---- 남은 일 나: 답이 이미 있어 문서에 옮기기만 하면 되는 것 ----
DOCS = [
 ('나-1', '판매 시작 처리', '판매 시작 시각이 되면 `PRD_DISPLAY_START`가 스타일 → 컬러 → SKU를 판매 중으로 바꾸고 이력을 남김', '구현 IM-715 A', '상품 정책명세, 배치 작업 이름·근거'),
 ('나-2', '계약 서면 자동 재발송', '마지막 실패 뒤 1·6·24시간에 다시 보냄. 최대 3번은 자동과 관리자를 따로 셈', '구현 IM-600 A, IM-601 A', '주문 정책명세, 정책값 `CONTRACT_DOC_RESEND_MAX` 설명'),
 ('나-3', '앱 DB 연결 격리 수준', '기본 READ COMMITTED', '구현 IM-787 A', '공통 규칙 `00_conventions.md`, 지시 규칙'),
 ('나-4', '통계 검증과 유입 경로 표시', '"오늘 조회식 = 프로시저 결과" 검사는 같은 프로시저라 두지 않음. 출처는 UTM → 유입 도메인 (referral) → (direct) 순', '구현 IM-735 A, IM-217 A, IM-762 A', '시스템·통계 정책명세'),
 ('나-5', '가격 변경 엑셀의 범위', '엑셀은 가격 행만 받고 종료 변경은 화면으로만 함. 틀린 줄이 있으면 파일 전체를 거부', '구현 IM-773 A, IM-776 A', '상품 정책명세'),
 ('나-6', '재고 정책명세 재입고 알림 조의 차수 표시', '신청 테이블이 3차라 1차 표시를 뺌', '차수-10 A', '재고 정책명세 `P1`'),
 ('나-7', '끝난 일인데 "정할 것"으로 남은 문장', '주문 글자 수 단위(MY-3 B)·공통 규칙 예외 2개, 배송 상태 전이표(DC-182 A~DC-188 A), 결제 PG 코드 참조(PYC-206 A)·환불 차감 내역(PYC-202 A), 회원 문서의 관리자 인증 실패 제한(AD-4 A)과 논리명 "검토 중", 상품 확정 표시',
  '괄호의 결정', '회원·상품·주문·결제·배송 정책명세의 미결 목록'),
 ('나-8', '이미 정한 값에 남은 [예]·[확인 필요]', '토큰 14일(C-293 A), 주문 상품 상태 값 목록(OC-244 A), 판매 집계의 취소·반품 기준일(PC-337 A)', '괄호의 결정', '회원·주문·재고 정의서 설명'),
]
# 나·다 처리 결과 (2026-12-19 문서 맞추기 C, 커밋 c0b19f20). 값: (결과, 끝났는지)
FIXED = {
 '나-1': ('상품 정책명세는 고침(c0b19f20). 배치 작업 이름 "상품 공개·판매 시작"·근거도 고침(V13 시드)', True),
 '나-2': ('주문 정책명세 근거에 IM-600 A·IM-601 A, 정책값 설명에 자동·관리자 따로 셈', True),
 '나-3': ('공통 규칙에 적음 (IM-787·IM-788)', True), '나-4': ('시스템·통계 정책명세 고침', True), '나-5': ('상품 정책명세 고침', True),
 '나-6': ('재고 정책명세 1차 표시 뺌', True),
 '나-7': ('회원·상품·결제·배송 미결 문장 [닫힘](c0b19f20), 주문 3개(글자 수 단위, 규칙 1·5 예외)도 [닫힘]', True), '나-8': ('3곳 고침', True),
 '다-1': ('다시 출력함', True), '다-2': ('다시 출력함', True), '다-3': ('다시 만듦 (결제·주문·운영기반 엑셀도 12-19 이름에 맞춤)', True), '다-4': ('다시 출력함', True),
}
OUTS = [
 ('다-1', '공통코드 PDF (배송)', '주문 재사용 값의 번호 칸이 옛 문장(글자 56자 다름)'),
 ('다-2', '정책값 목록 PDF', 'UTM 조회 기간의 차수 등 글자 9자 다름'),
 ('다-3', '테스트 데이터 엑셀 4개 (상품, 배송, 마케팅·전시, 고객 지원)', '첫 시트 시나리오 설명이 옛것(주문 5~7 없음), 상품은 시트 2개, 배송은 칸 이름 2개도 옛것'),
 ('다-4', '전체 ERD drawio', '`SYS_PII_ACCESS_LOG_SUBJECT` 한글 이름 1곳 (SY-79 A 앞 이름)'),
]


# ---- 아래 양식과 모양은 프론트엔드 점검표(checklist/frontend.py)와 같게 맞춘다 (2026-12-18 사용자 "프론트 점검표와 양식 및 디자인을 통일하라") ----
CSS = '''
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


KO = {}  # 영문 이름 → 한글 논리명 (load_ko가 설계 원본에서 채움)


def load_ko():
    """표 안에 영문으로 나오는 테이블·배치 작업·알림 종류·코드 값·정책값의 한글 논리명 (2026-12-18 사용자 "점검표에 한글 논리명도 추가해")"""
    KO.update({f['t']: f['ko'] for f in F})
    KO.update({j[0]: j[1] for j in model._load('bat').JOBS_P1}); KO.update({x[0]: x[1] for x in model._load('ntf').TYPES})
    KO.update({v[0]: v[1] for v in model._load('dlv').CODES['SHIPMENT_REQUEST_REASON_CD']})
    KO.update({'CONTRACT_DOC_RESEND_MAX': '계약 서면 다시 보내기 최대 횟수', 'PHASE': '차수 목록', 'P1': '1차 항 목록'})


def il(s, ko=True):
    def f(m):
        n = m.group(1); k = KO.get(n) if ko else None
        assert not ko or k or not re.fullmatch(r'[A-Z][A-Z0-9_]*[A-Z0-9]', n) or re.fullmatch(r'V\d+', n), f'한글 논리명 없음: {n}'
        return f'<code>{n}</code>' + (f'({re.sub(chr(32) + "[(].*", "", html.escape(k))})' if k else '')
    return re.sub(r'`([^`]+)`', f, html.escape(s, quote=False))


def ok(b):
    return '<span class="ok">완료</span>' if b else '<span class="ng">남음</span>'


def table(head, rows, widths):
    cols = ''.join(f'<col style="width:{w}%">' for w in widths)
    th = ''.join(f'<th>{h}</th>' for h in head)
    body = ''.join('<tr>' + ''.join(f'<td>{c}</td>' for c in r) + '</tr>' for r in rows)
    return f'<table><colgroup>{cols}</colgroup><thead><tr>{th}</tr></thead><tbody>{body}</tbody></table>'


def main(out):
    load_ko()
    ddl = ''.join(open(p, encoding='utf-8').read() for p in glob.glob(os.path.join(ROOT, 'db/migration/V*.sql')))
    seed = ''.join(open(p, encoding='utf-8').read() for p in glob.glob(os.path.join(ROOT, 'db/migration/V*.sql')) if int(re.search(r'V(\d+)__', p).group(1)) in (13, *range(18, 26)))
    made = set(re.findall(r'CREATE TABLE (\w+)', ddl))
    live = {t['t'] for _p, _f, _m, ts in model.load_all() for t in ts}
    assert {f['t'] for f in F} - live <= {'SYS_PII_ARCHIVE'} and not live - {f['t'] for f in F}, '1차 테이블 목록이 바뀜: checklist/design_facts.py로 design_facts.json을 다시 만든다'
    n = len(F); nd = sum(f['t'] in made for f in F); on = sum(f['on'] for f in F); off = sum(f['off'] for f in F)
    full = sum(f['off'] == 0 for f in F); none = sum(f['on'] == 0 for f in F)
    jobs = len(model._load('bat').JOBS_P1); menus = len(model._load('adm').MENUS); ntf = sum(x[3].startswith('1차') for x in model._load('ntf').TYPES)
    def name(f): return '후보' if f['t'] in NAME_CAND else '확정'
    nname = sum(name(f) == '확정' for f in F)
    drow, p1t = [], 0
    for k, ko, mod, neg, q in DOM:
        m = importlib.import_module(mod); fs = [f for f in F if f['d'] == k]; arts = {(ci, t): len(x) for ci, (_c, ar) in enumerate(m.P, 1) for t, x in ar}
        p1 = sum(len({i for i in v if i <= arts[a]}) for a, v in m.P1.items()); p1t += p1
        o, x = sum(f['on'] for f in fs), sum(f['off'] for f in fs); d = sum(f['t'] in made for f in fs)
        drow.append([ko, f'{len(fs)}개', f"{sum(f['biz'] for f in fs)}개", f'{p1}개', f'{q}개' if q else '-', f'{d} / {len(fs)}', f'{negs(neg)}건' if neg else '주문에 포함' if k == 'clm' else '시스템에 포함', f'{o:,} / {o + x:,}',
                     f"{sum(name(f) == '확정' for f in fs)} / {len(fs)}", ok(d == len(fs))])
    tq = sum(d[4] or 0 for d in DOM); tneg = sum(len(re.findall(r'^-- \d+', open(p, encoding='utf-8').read(), re.M)) for p in glob.glob(os.path.join(G, 'ddl/neg/neg_*.sql')))
    trow = []
    for k, ko, *_ in DOM:
        for f in [x for x in F if x['d'] == k]:
            td = f"{f['td']}행" if f['td'] else ('시드' if re.search(r'INSERT\s+INTO\s+' + f['t'] + r'\b', seed) else '없음')
            trow.append([ko, il('`' + f['t'] + '`', ko=False), html.escape(f['ko']), f"{f['biz']}개", td, f"{f['on']} / {f['on'] + f['off']}", name(f), ok(f['t'] in made)])
    docs = [  # (문서, 위치, 대조 결과, 완료)
     ('테이블 이름·컬럼 정의서 (PDF)', '`docs/pdf/테이블_컬럼/`', '10개 묶음 29개(1차 정의서 포함). 12-24에 원본에서 다시 출력해 비교하고 다른 것을 새로 넣음', True),
     ('컬럼 검토 결정 기록 (PDF)', '`docs/pdf/테이블_컬럼/`', '6개 도메인과 묶음 4개를 12-25에 지금 원본과 글자로 비교, 같음 (선택지·추천 이유는 12-18에 대화 기록과 대조, 63adb5cd)', True),
     ('정책명세 (PDF)', '`docs/pdf/정책명세/`', '10개를 12-24~25에 지금 코드와 대조해 고치고, 바뀐 것을 새로 넣음', True),
     ('공통코드 (PDF)', '`docs/pdf/테이블_컬럼/11_공통/`', '전체 9개, 1차 8개를 12-24에 비교하고 다른 것을 새로 넣음', True),
     ('정책값 목록 (PDF)', '`docs/pdf/정책명세/`', '12-24에 비교, 같음', True),
     ('개요·수 요약표·지시 규칙·용어집 (PDF)', '`docs/pdf/`', '요약표는 같음. 개요·지시 규칙·DB 용어집은 12-24에 새로 넣음. 업무 용어집은 12-24에 정책·코드와 대조해 217개로 늘림', True),
     ('정의서·DDL 엑셀', '`docs/pdf/테이블_컬럼/`, `docs/db/`', '정의서 19개, DDL 2개를 12-24에 칸마다 비교하고 다른 것을 새로 넣음', True),
     ('테스트 데이터 엑셀', '`docs/테스트데이터/`', '10개를 12-24에 칸마다 비교. 운영 기반만 AI 권한과 작업이 더해져 새로 넣음', True),
     ('ERD', '`docs/mmd/`, `docs/drawio/`', '1차 테이블이 모두 그려져 있음. 옛 한글 이름은 12-19 다시 출력으로 고침 (다-4)', True),
     ('1차 통합 시나리오 (PDF)', '`docs/pdf/시나리오/`', '12-24~25에 바뀐 이름, 고객 반품 신청, 고친 동작을 넣고 다시 만듦. 12-25에 지금 원본과 글자로 비교, 같음', True),
     ('관리자 설계 화면 (PDF)', '`docs/pdf/화면/관리자/`', f'1차 메뉴 {menus}개에 화면이 모두 있음', True),
     ('법률 검토 (로컬 전용)', '`docs/pdf/법률검토/`', '10개 묶음 모두 있음', True),
    ]
    meas = [  # (항목, 결과, 완료)
     ('질문과 답', f'컬럼 검토 질문 {tq:,}개에서 선택·답 칸이 빈 것 0개 (회원 C-226은 선택지 밖의 답)', True),
     ('DDL 일치', f'생성기 출력과 저장소 V 파일(테이블·시드·공통코드)이 모두 같음. 12-19 뒤 1차가 된 테이블 {n - 82}개(결제·분리 보관 4, 주소록 1, 클레임 4, AI 5)도 DDL에 있음' if nd == n else f'1차 테이블 {n - nd}개는 DDL이 아직 없음', nd == n),
     ('MySQL 적재', 'MySQL 8.4에서 오류 0, 부모 없는 행 0 (V35까지, 12-25 `ddl/verify.py`). 설계 검사 경고 0', True),
     ('제약 동작', f'틀린 데이터 {tneg}건을 넣어 {tneg}건 모두 의도한 제약에서 거부 (12-25)', True),
     ('정의서 제약 문장', '회원~배송과 운영 기반은 모두 SQL로 옮김. 창고 1개만 대응 분류가 비어 있음', False),
     ('정책 항의 이름', f'1차 정책 항 {p1t:,}개에 나온 테이블·컬럼·코드 이름이 정의서에 모두 있음', True),
     ('1차 정책값', '정책 그룹에서 1차에 쓰는 [미정] 0, [예] 0. 정책 그룹 밖의 `MISSING_ITEM_RESHIPMENT` 2영업일도 확정 (가-7, DC-233 A)', True),
     ('차수 표시', '분리 보관(가-1)·미룬 3묶음(가-5)은 12-19 답, 재입고 알림(나-6)은 12-19 문서 맞추기로 맞춤', True),
     ('구현 규칙 반영', '12-16~12-18 구현 결정에서 설계에 영향이 있는 것을 골라 대조. 빠졌던 5개는 고침 (나-1 ~ 나-5). 12-19 뒤 구현 결정은 다시 대조하지 않음', True),
     ('배치 작업', f'1차 {jobs}개 모두 작업 코드·주기·한도·근거가 있음. 맡을 작업이 없던 규칙 3개는 12-19 답으로 정함 (가-2, BT-78 A)', True),
     ('알림 종류', f'1차 {ntf}종 모두 보내는 때가 정해짐 (배송 지연 안내는 가-4, DC-232 B)', True),
     ('관리자 권한', f'1차 메뉴 {menus}개에 역할별 권한이 모두 있음', True),
     ('명명 반영', '12-20~21 명명 결정(NS-1~NS-115)의 바뀐 이름이 정의서·DDL·시드·코드에 모두 들어감 (승인·연계 2,432행, 최종 검증 5a395ee8)', True),
     ('이름과 확정 칸', f'테이블 이름 {nname} / {n}, 확정 칸 {on:,} / {on + off:,} (라-1, 라-2)', False),
    ]
    size = {'가-1': '보통', '가-2': '보통', '가-4': '보통', '가-5': '보통', '가-6': '보통'}
    rem = [[f'{a} {c}', il(d) + '<br>예: ' + il(e) + '<br><b>답</b>: ' + il(ANSWER[a][0]), size.get(a, '작음'), '12-19 답 받음', ok(ANSWER[a][1])] for a, c, d, e, g in ASK]
    rem += [[f'{a} {c}', il(d) + '<br>고칠 문서: ' + il(g) + '<br><b>12-19</b>: ' + il(FIXED[a][0]), '작음', '이미 정함 (' + (il(e) if e != '괄호의 결정' else '괄호의 결정') + ')', ok(FIXED[a][1])] for a, c, d, e, g in DOCS]
    rem += [[f'{a} {c}', il(d) + '<br><b>12-19</b>: ' + il(FIXED[a][0]), '아주 작음', '다시 출력', ok(FIXED[a][1])] for a, c, d in OUTS]
    rem += [['라-1 테이블 이름 확정', f'{nname} / {n}개 확정 (86개는 명명 결정 NS-27~NS-47, AI 5개는 AI-94). 남은 {n - nname}개는 그 뒤 1차가 된 배송지 주소록과 클레임 4개다. 테이블별 목록과 지시 방법은 `docs/pdf/점검표/1차_확정_준비_확인표.pdf`', '작음', '사용자 확정', ok(False)],
            ['라-2 확정 칸', f'빈 칸 {off:,}개. 테이블 {full}개는 모두 채워졌고 {n - full - none}개는 일부, {none}개는 전부 비어 있다. 운영 기반과 창고는 1차 확정 지시를 받은 적이 없다. 빈 행 목록은 `docs/pdf/점검표/1차_확정_준비_확인표.pdf`', '작음', '사용자 확정', ok(False)]]
    # 6. 1차 정책명세 조 대조 (2026-12-19 nif 계정, 사용자 "그럼 설계랑 프론트 점검표에도 정책명세 확인표를 넣어야 되는거 아냐?" → "a")
    import articles
    from collections import Counter
    arows = articles.design_rows()
    def ast(st): return '<span class="ok">완료</span>' if st == '완료' else f'<span class="ng">남음 · {html.escape(st)}</span>'
    asec = ''
    for i, dom in enumerate(articles.DOMS, 1):
        buf = [(f'제{a}조 {html.escape(t)}', ', '.join(map(str, nos)), il(m, ko=False), ast(st)) for d, a, t, nos, st, m in arows if d == dom]
        asec += f'<div class="sec"><h2>6-{i}. {html.escape(dom)}</h2>' + table(['조', '1차 항', '대조 결과', '상태'], buf, [26, 14, 48, 12]) + '</div>'
    adone = sum(r[4] == '완료' for r in arows)
    nask = sum(not v[1] for v in ANSWER.values())
    nfix = sum(not v[1] for v in FIXED.values())
    total = n + len(docs) + len(meas) + len(ASK) + len(FIXED) + len(arows)
    done = nd + sum(x[3] for x in docs) + sum(x[2] for x in meas) + (len(ASK) - nask) + (len(FIXED) - nfix) + adone
    page = f'''<!doctype html><html lang="ko"><head><meta charset="utf-8"><title>1차 설계 완료 점검표</title><style>{CSS}</style></head><body>
<h1>1차 설계 완료 점검표</h1>
<div class="meta">점검일 {DAY} (12-18에 처음 만들고 12-19, 12-24, 12-25에 갱신) · 저장소 {HEAD} · 대상: 1차 테이블 {n}개와 그 정의서·정책명세·결정 기록·DDL (설계 원본 tools/pdfgen) · 생성기 tools/pdfgen/checklist/design.py</div>
<div class="box"><b>판정</b>: 점검 항목 {total}개 중 {done}개 완료. 1차 테이블 {n}개 중 {nd}개가 DDL에 있고 MySQL 적재와 제약 검사가 통과한다.
1차 정책명세 조 {len(arows)}개 중 {adone}개는 대조가 끝났다{f' ({len(arows) - adone}개는 남은 일(나)에 걸림)' if adone < len(arows) else ''}.
12-18에 남았던 질문 {len(ASK)}개는 12-19 1차 경계 질문(커밋 47d4af72)에서 답을 받았다. 그 뒤 클레임 4개, 배송지 주소록, AI 실행 기록 5개가 1차에 더해져 지금 {n}개다.
남은 일(나·다) {len(FIXED)}개 중 {len(FIXED) - nfix}개는 12-19 문서 맞추기(커밋 c0b19f20)와 그 뒤 정리로 끝났다. 1차 물리명 정리(가-6)도 같은 날 끝났다. 남은 일은 {f'문서·출력 {nfix}개와 ' if nfix else ''}사용자가 확정할 것 2개다. AI 부의 정책 조는 6절 조 목록에 아직 넣지 않았다(조 목록은 백엔드 점검표와 같이 쓴다).</div>
<div class="box"><b>판정 기준</b>: ① 1차 테이블이 정의서와 DDL에 모두 있음 ② 질문에 모두 답이 있음 ③ 설계대로 만든 DB가 오류 없이 적재되고 제약이 틀린 데이터를 막음
④ 설계끼리, 설계와 구현이 서로 어긋나지 않음 ⑤ 저장소 문서가 설계 원본과 같음(다시 출력해 글자를 비교). 이름과 확정 칸은 사용자가 확정하는 것이라 테이블별 상태에는 넣지 않고 따로 셈.
⑥ 1차 정책명세 조(백엔드·프론트엔드 점검표와 같은 조 목록)마다 1차 항에 근거 결정이 있는지, 미결 값([미정]·[예])이 남았는지, 항에 쓴 물리명·코드 값이 설계 원본과 DDL에 있는지, 남은 일(나)에 걸렸는지를 생성기가 대조(articles.py). 외부 계약·세무·법무 [확인 필요]는 남은 일로 세지 않음.</div>

<div class="sec"><h2>1. 도메인 ({len(DOM)}개)</h2>
{table(['도메인', '1차 테이블', '업무 컬럼', '1차 정책 항', '질문', 'DDL', '위반 사례 거부', '확정 칸', '이름 확정', '상태'], drow, [12, 10, 10, 10, 10, 9, 13, 12, 8, 6])}</div>

<h2>2. 1차 테이블 {n}개 (정의서 순서)</h2>
{table(['도메인', '테이블 물리명', '한글 논리명', '업무 컬럼', '테스트 데이터', '확정 칸', '이름', '상태'], trow, [8, 28, 27, 8, 10, 8, 5, 6])}

<div class="sec"><h2>3. 설계 문서 (원본에서 다시 만들어 비교)</h2>
{table(['문서', '위치', '결과', '상태'], [[a, il(b), il(c), ok(d)] for a, b, c, d in docs], [24, 24, 46, 6])}</div>

<div class="sec"><h2>4. 품질 점검 ({DAY}, 돌려 본 결과)</h2>
{table(['항목', '결과', '상태'], [[a, il(c), ok(d)] for a, c, d in meas], [20, 72, 8])}</div>

<h2>5. 남은 일</h2>
{table(['항목', '내용', '크기', '판단', '상태'], rem, [18, 46, 9, 19, 8])}
<div class="box">측정 방법: 정의서·결정 기록·정책명세·공통코드 등 55개를 설계 원본에서 다시 출력해 저장소 PDF와 글자를 비교하고, 엑셀은 칸 값을 비교했다. 결정별 PDF와 설계패턴 PDF는 비교하지 않았다.
확정 칸은 차수가 1차인 컬럼·코드 값·제약 행을 센다. 테스트 데이터 "시드"는 Flyway가 넣는 행, "없음"은 화면을 쓰면 쌓이는 로그이거나 DDL이 없는 테이블이다.
외부 계약·세무·법무 확인과 2~4차 테이블은 세지 않았고, 설계는 있는데 코드가 없는 곳은 백엔드 점검표에서 본다.
1차 테이블 숫자(업무 컬럼, 확정 칸, 테스트 데이터)는 `checklist/design_facts.py`가 정의서 엑셀과 테스트 데이터에서 다시 센다.</div>

<h2>6. 1차 정책명세 조 대조 ({len(arows)}개, {DAY})</h2>
<div class="box">조 목록은 백엔드 점검표 4절과 같다. 남음 · 문서 고침 = 남은 일 나(이미 정함, 정책명세 문장을 고칠 것). 조가 구현됐는지는 백엔드, 화면이 있는지는 프론트엔드 점검표에서 본다.</div>
{asec}
</body></html>'''
    open(out, 'w', encoding='utf-8').write(page)
    print(n, nd, 'total', total, 'done', done, 'rem', len(rem))


if __name__ == '__main__':
    main(sys.argv[1])
