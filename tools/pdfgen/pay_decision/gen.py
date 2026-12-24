# 결제 도메인 설계 패턴(76개)과 결제결정 PDF용 HTML을 만든다.
# 원문은 orig/*.md (2026-11-25 대화에서 패턴을 하나씩 올린 메시지 그대로, <!--ANSWER--> 뒤는 답변과 그 뒤 기록).
# 사용: python3 tools/pdfgen/pay_decision/gen.py <출력폴더>  → patterns.html, dec/*.html, names.txt
import html, re, os, sys
HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE); sys.path.insert(0, os.path.join(HERE, '..', 'ord_decision'))
import md, fields
_inline = md.inline
def inline(s):  # 결제 원문은 표 칸 안에서 <br>로 줄을 나눈다
    return _inline(s).replace('&lt;br&gt;', '<br>')
md.inline = inline
def t(s): return html.escape(s, quote=False)
def orig(k):
    a, c = k.split('-'); x = open(f'{HERE}/orig/{int(a):02d}-{int(c):02d}.md', encoding='utf-8').read()
    q, ans = x.split('<!--ANSWER-->'); return q, ans
def plain(s): return re.sub(r'<br>', ' ', s).replace('**', '').replace('`', '')

# 대화에서 답이 한 글자가 아니었던 것: 2-1은 "1 a, 2 a"의 2번, 7-1은 충돌 확인 뒤 다시 고른 절충안 C, 12-4는 질문 두 개에 "a"
CHOSEN = {'2-1': 'A', '7-1': 'C', '12-4': 'A'}
# 나중에 바뀐 결정: 결정 문서 맨 위에 변경 안내를 붙인다 (ord_decision/gen.py의 CHANGES와 같은 방식)
sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'util'))
import axis_changes
AXIS = axis_changes.load('pay')  # CHANGES에 없는 결정은 축별 정리본의 기록을 첫 쪽 안내로 쓴다 (2026-12-25)
CHANGES = {
 '7-4': ('2026-12-12 정산 WC-37 B, 결제 컬럼 검토 PYC-214 B로 일부 변경',
         '선택한 A(적립금·예치금을 매일 내부 대사)는 그대로다. 바뀐 것은 예치금 출금이다. 은행에서 실제로 나간 돈과 맞추는 일은 정산의 계좌 대사가 맡아, 결제의 불일치 유형에서 출금 차이(WITHDRAWAL_DIFF)를 뺐다. '
         '기록은 docs/pdf/테이블_컬럼/04_결제/결제_컬럼검토_결정.pdf의 PYC-214.'),
 '12-4': ('2026-12-12 정산 WC-52 A, 결제 컬럼 검토 PYC-213 A로 일부 변경',
          '선택한 A(요청하는 순간 원장에서 차감하고 실패하면 되돌림, 원장은 파티션 없음)는 그대로다. 바뀐 것은 은행 이체를 실행하는 곳이다. 정산에 넘기지 않고 결제가 직접 보낸다. '
          '이체 참조 번호를 먼저 저장해 커밋한 뒤 은행을 부르고, 결과를 모르면 같은 번호로 조회한다. 기록은 docs/pdf/테이블_컬럼/04_결제/결제_컬럼검토_결정.pdf의 PYC-213, PYC-215.'),
 '1-3': ('2026-12-02 결제 컬럼 검토 PYC-138~PYC-146으로 일부 변경',
         '선택한 A(환불 요청 테이블을 두고 취소 행·원장 복원 행이 이 요청을 가리킴)는 그대로다. 사용자가 "5 환불 테이블 업무컬럼이 13개인데 이걸로 실무 감당이 되겠냐? 추가 컬럼 제안해."라고 지시해 외부 검토안을 대조한 뒤 업무 컬럼을 13개에서 25개로 늘렸다. '
         '바뀐 것: 상태에 보류(ON_HOLD)와 실패(FAILED)를 더하고 일부 실패는 "일부 이행 뒤 남은 경로 실패"로 좁혔다(PYC-140 A). 완료는 세 수단(원결제 환불, 적립금 복원, 예치금 복원)의 지시 금액 = 완료 누계일 때만이다(PYC-143 A). '
         '함께 더한 것: 요청 중복 방지 키(PYC-138 A), 원결제 환불 대상 결제(PYC-139 A), 보류 사유·시작 일시(PYC-141 A), 다음 처리 예정·최초 처리 시작 일시(PYC-142 A), 환급 기산·기한(PYC-144 A), 상태 변경 일시(PYC-146 A). '
         '기록은 docs/pdf/테이블_컬럼/결제/결제_컬럼검토_결정.pdf의 PYC-138~PYC-146.'),
 '5-3': ('2026-12-02 결제 컬럼 검토 PYC-139 A로 일부 변경',
         '선택한 A(클레임이 수단별 금액을 정하고 결제는 그대로 실행)는 그대로다. 바뀐 것은 "분할 결제가 없으므로 환불할 PG 결제는 항상 1건"이라는 전제다. '
         '분할 결제는 없지만 한 주문에 원결제와 추가 결제(5-10 A), 정상 승인과 이상 승인(3-8 A)이 함께 있을 수 있어 이 전제가 맞지 않았다. '
         '환불 요청에 원결제 환불 대상 결제(TARGET_PAYMENT_ID)를 두고, 원결제 환불 지시 금액이 있으면 접수 때 반드시 정한다(CHECK). 두 결제를 함께 환불하면 결제마다 요청을 나눠 만든다. '
         '"PG 환불 금액"은 계좌 송금·예치금 적립도 포함하므로 논리명을 "원결제 환불 지시 금액"으로 바꿨다(PYC-145 A, 물리명 PG_REFUND_AMT 유지). 기록은 docs/pdf/테이블_컬럼/결제/결제_컬럼검토_결정.pdf의 PYC-139, PYC-145.'),
 '5-8': ('2026-12-02 결제 컬럼 검토 PYC-144 A로 일부 변경',
         '선택한 A(취소 행에 환급 기산일·법정 기한일·이행 일시·지연 일수, 기한 임박 알림)는 그대로다. 바뀐 것은 기산일·기한일의 원본 위치다. '
         '취소 행은 계좌를 기다리는 등 실행 전에는 만들어지지 않아, 그런 환불은 기한 감시에 잡히지 않았다. 그래서 환불 요청에 환급 기산 일자·법정 환급 기한 일자를 두어 원본으로 하고, 취소 상세는 만들 때 복사한다. '
         '기산일을 모르면 계산해 채우지 않고 보류(환급 기산일 미확정)로 둔다. 이행 일시·지연 일수는 취소 상세에 그대로 있다. 기록은 docs/pdf/테이블_컬럼/결제/결제_컬럼검토_결정.pdf의 PYC-144.'),
 '7-5': ('2026-12-02 결제 컬럼 검토 PYC-114~PYC-121로 일부 변경',
         '선택한 A(감지는 자동, 전환은 사람이 하고 장애 기록 테이블에 남김, 결과 불명은 망취소하지 않음)는 그대로다. 사용자가 "18번 테이블 pg 장애 기록 9개로 업무 커버 가능하겠냐? 검토해서 추가 컬럼 제안해."라고 지시해 장애 기록 컬럼을 9개에서 22개로 늘렸다: '
         '장애 유형(PG가 미리 공지한 점검 포함), 영향 간편결제사, 영향 기능 범위와 API 목록, 감지·접수·최초 조치·고객 결제 복구·후속 처리 완료 일시, 감지 근거, PG 장애 접수 번호·원인·영향 집계 확정값. 조치 코드에는 결정 전(PENDING)을 더했다. '
         '바뀐 것: 영향 결제 조회는 결제 행의 생성 일시가 아니라 승인 요청 일시로 후보를 고르고, 호출 로그로 실제 영향을 확인한다 (PYC-121 C). 별도 연결 컬럼을 두지 않는 것은 그대로다. 기록은 docs/pdf/테이블_컬럼/결제/결제_컬럼검토_결정.pdf의 PYC-114~PYC-121.'),
 '4-3': ('2026-11-26 결제 컬럼 검토 PYC-71 A로 일부 변경',
         '선택한 A(PG를 금액 일치 입금만 받도록 설정, 입금 금액은 승인 금액에 담음)는 그대로다. 바뀐 것은 설정이 안 된 PG나 예외로 다른 금액이 들어왔을 때의 저장 방식이다. '
         '"승인으로 바꾸지 않는다"면 승인 금액이 0이라 취소 가능 잔액도 0이 되어 취소 행으로 환불할 수 없고 실제 입금액을 남길 곳도 없었다. '
         '그래서 실제 입금액을 승인 금액에 넣고 이상 승인(사유 AMOUNT_MISMATCH)으로 둔다. 이상 승인은 주문당 승인 1건 UK에서 빠지므로 주문은 결제 완료가 되지 않는다 ("정상 승인으로 보지 않는다"). '
         '예외 수동 처리 사유 DEPOSIT_AMOUNT_MISMATCH로 올리고, 운영자가 환불 계좌를 받아 취소 행으로 전액 돌려준다. 기록은 docs/pdf/테이블_컬럼/결제/결제_컬럼검토_결정.pdf의 PYC-71.'),
 '2-4': ('2026-12-01 결제 컬럼 검토 PYC-87 B, 2026-12-02 PYC-109 B로 변경',
         '선택한 A(결제 테이블 하나에 수단별 컬럼을 모두 둠)를 바꿨다. 사용자가 "결제 테이블이 컬럼 122개로 너무 무거워. 3~4개 테이블로 나눌 방안 검토해서 제안해"라고 지시해 결제 테이블을 3개로 나눴다. '
         '카드·본인 확인·가상계좌·계좌이체·휴대폰은 결제와 1:1인 결제 수단 상세(PAY_PAYMENT_METHOD_DETAIL, 결제 PK 공유, 1차), '
         '현금영수증 신청·결제대금예치·추가 결제 원인·부정 결제 판정·미성년 한도·기기·결제 혜택은 결제와 1:1인 결제 부가 정보(PAY_PAYMENT_SUPPLEMENT, 2차)로 옮겼다. 간편결제 그룹과 판매 채널·요청 IP는 결제에 남는다. '
         '당시 B의 단점(규칙 5 예외, 조회 조인)은 받아들였고, 수단별 필수 컬럼 CHECK는 테이블을 넘는 조건이 되어 애플리케이션 검사 + 매일 검증 배치로 바꿨다 (PYC-89 A). '
         '수단 상세 행은 수단 정보가 처음 올 때 만든다 (PYC-90 B). 기록은 docs/pdf/테이블_컬럼/결제/결제_컬럼검토_결정.pdf의 PYC-87~PYC-93. '
         '2026-12-02 외부 검토의 34+34 분리안을 검토해(PYC-109 B) PG 응답·수동 처리, 결제창·간편결제, MID·정산·전표·현금영수증 대상 금액, 인증 일시를 결제와 1:1인 결제 처리 정보(PAY_PAYMENT_PROCESSING, 1차, 결제와 함께 항상 만듦)로 한 번 더 옮겼다. '
         '과세 분할, 결과 불명 조회, 판매 채널·요청 IP는 결제에 남는다(PYC-110 A, PYC-111 A). 기록은 같은 PDF의 PYC-109~PYC-113.'),
 '1-5': ('2026-12-01 결제 컬럼 검토 PYC-99 B, PYC-100 A로 일부 변경',
         '선택한 A(결제 수단별 PG 설정 테이블: 수단·간편결제사마다 PG, MID, 우선순위, 적용 기간, 사용 여부)의 내용은 그대로다. 바뀐 것은 저장 위치다. '
         '사용자가 "결제 수단별 pg 설정, 카드사 가맹점 계약, pg 코드 대응 통합하고 싶다. 하나의 테이블로"라고 지시해, 세 설정을 PG 설정 테이블 하나(PAY_PG_SETTING)에 설정 유형(라우팅 / 카드사 계약 / 코드 대응)으로 나눈 행으로 두었다. '
         '결제 행은 설정 행을 가리키지 않고 값을 복사하므로(2-6 A) 합쳐도 잃는 FK가 없다. 라우팅 행에는 적용 범위(수단 지정 / 통합 결제창)를 더해, PG 창 안에서 수단을 고르는 결제(PYC-79 B)도 우선순위·장애 전환을 쓴다 (PYC-100 A). '
         '기록은 docs/pdf/테이블_컬럼/결제/결제_컬럼검토_결정.pdf의 PYC-99, PYC-100.'),
 '12-1': ('2026-12-01 결제 컬럼 검토 PYC-94 C로 변경',
          '선택한 A(원장 1개 + 차감 기록 1개, 적립 행에 남은 금액)에서 차감 기록 테이블을 없앴다. 사용자가 "적립금 한 테이블, 예치금 한 테이블이면 되지 않을까"라고 물어 통합안을 검토했고, '
          '차감 기록을 차감한 원장 행의 JSON 컬럼(POINT_DEDUCTION_JSON: 적립 건 원장 ID, 차감 금액, 복원 금액)으로 옮기는 안을 골랐다. 예치금도 같다(DEPOSIT_DEDUCTION_JSON, 12-2 A). '
          '적립 행의 남은 금액과 기한 빠른 순 차감은 그대로다. JSON 안 건 ID에는 FK가 없어 건 확인과 금액 합계는 애플리케이션 검사 + 매일 대사(7-4 A)가 맡는다 (PYC-94 재확인 A). 반품 복원(12-3 A)은 항목의 복원 금액을 늘린다. '
          '기록은 docs/pdf/테이블_컬럼/결제/결제_컬럼검토_결정.pdf의 PYC-94.'),
 '10-1': ('2026-11-26 결제 컬럼 검토 PYC-11 A, PYC-15 A로 일부 변경',
          '선택한 A(결제 행에 즉시 할인 컬럼 그룹을 두고, 주문 금액과 상품 배분은 건드리지 않음)는 그대로다. 바뀐 것은 할인 금액을 담는 방식이다. '
          '토스페이먼츠는 카드사 할인과 간편결제사 할인을 한 결제에 함께 돌려줄 수 있고 취소 내역도 부담 주체별로 준다는 외부 검토 지적에 따라, '
          '즉시 할인 금액 1개와 부담 주체 코드 대신 부담 주체별 금액 3개(카드사, 간편결제사, PG)를 결제 행과 취소 행에 둔다. 부담 주체 코드(INSTANT_DISCOUNT_FUNDER_CD)는 없앴다. '
          'CHECK는 요청 금액 = 승인 금액 + 할인 금액 3개의 합이다. PG 행사 코드·이름은 그대로다. '
          '기록은 docs/pdf/테이블_컬럼/결제/결제_컬럼검토_결정.pdf의 PYC-11, PYC-15.'),
}
NOTE = {
 '1-5': '1-4를 고른 뒤 사용자가 여신전문금융업법과 시행령을 법률 폴더에 올리고 검토를 지시했다. 검토 결과를 반영해 1-5를 다시 올렸고, 이 문서의 원문은 다시 올린 것이다. 처음 올린 원문과 검토 결과는 설계 패턴 문서 부록 3에 있다.',
 '2-1': '사용자 답 "1 a, 2 a" 중 2번이 2-1이다 (1번은 CLAUDE.md 개선안 A).',
 '2-2': '주문결정 1-2 A 원문의 예시(카드 + 네이버페이로 나눠 결제 = 결제 2건)와 충돌하는 것을 알리고 C를 받았다. 주문 1 : 결제 N 구조는 재시도와 추가 결제 때문에 유지한다. 주문결정 1-2에 변경 안내를 붙이는 일은 남아 있다. '
        'UK 조건은 뒤 패턴에서 넓혔다: 용도 ORDER이고 상태가 승인·결과 불명(3-7 A)·입금 대기(4-1 A)이며 이상 승인 표시가 N(3-8 A)인 행.',
 '7-1': '처음 답한 C(로그를 DB 밖에 둠)는 선행 6과 충돌하고 3-2 C의 전제를 바꿔서, 확정하기 전에 알리고 다시 물었다. 다시 고른 C는 절충안(DB에는 원문 없는 요약 행, 원문은 외부 로그 도구)이다. 원문 표의 C와 다르므로 원문 표에는 파란 행을 칠하지 않았다.',
 '12-4': '질문 두 개(출금 요청 처리, 원장 보관)에 사용자가 "a"로 답해 둘 다 A로 받았다.',
}
METHOD = {'7-1': '절충안: DB에는 원문 없이 요약 행(PG 업체 코드, API 종류, 결제·취소 ID, 요청·응답 일시, 소요 시간, 결과 코드·메시지, 성공 여부, 외부 로그 추적 ID)만 둔다. 원문은 외부 로그 도구에 두고 추적 ID로 찾아간다.',
          '12-4': '질문 1 A: 출금은 요청하는 순간 원장에서 차감하고, 실패하면 출금 취소 행으로 같은 입금 건에 되돌린다. 질문 2 A: 원장은 파티션 없이 두고, 남은 금액 0인 건만 마지막 변동 뒤 5년이 지나면 나눠서 DELETE한다.'}

def parse(k):
    q, ans = orig(k)
    title = re.search(r'^## \S+\. (.+)$', q, re.M).group(1)
    m = re.search(r'\*\*무엇을 정하나요\?\*\*\n(.+?)(?:\n\n|\n\|)', q, re.S)
    desc = plain(m.group(1).strip()) if m else ''
    opts = []; rec = None
    for ln in q.split('\n'):
        if ln.startswith('| ') and not ln.startswith('| 선택지') and not ln.startswith('|---'):
            cs = [c.strip() for c in ln.strip().strip('|').split('|')]
            lab = cs[0].replace('*', '')
            if re.fullmatch(r'[A-D]', lab) and len(cs) >= 4:
                if any(o[0] == lab for o in opts): break   # 12-4: 첫 표(질문 1)만
                opts.append((lab, plain(cs[1]), plain(cs[2]), plain(cs[3])))
                if cs[0].startswith('**'): rec = lab
    rm = re.search(r'\*\*추천: ([A-D])\.\*\*', q)
    rec = rm.group(1) if rm else rec
    ch = CHOSEN.get(k) or re.search(r'\*\*사용자:\*\* ([a-dA-D])\s*$', ans, re.M).group(1).upper()
    return (k, title, desc, opts, rec, ch)

F = []; P = []
n = 0
for fi, (g, gi, cnt) in enumerate(fields.F, 1):
    ps = [parse(f'{fi}-{j}') for j in range(1, cnt + 1)]
    F.append((g, gi, ps)); P += ps
assert len(P) == 76, len(P)

OUT = sys.argv[1]; os.makedirs(OUT + '/dec', exist_ok=True)
CSS = open(os.path.join(HERE, '..', 'ord_decision', 'style.css')).read()
def page(title, body): return f'<!doctype html><html lang="ko"><head><meta charset="utf-8"><title>{t(title)}</title><style>{CSS}</style></head><body>{body}</body></html>'
META = '자체 브랜드 패션 온라인몰 DB 설계 · Oracle 21c XE · 결제 도메인 · 테이블 이름은 모두 후보'
def field_md(fi):
    g, gi, ps = F[fi - 1]
    return f'## {fi}분야. {g}\n{gi}\n\n' + '\n'.join(f'- {p[0]} {p[1]}' for p in ps)

# 설계 패턴 문서 (2026-11-29 형식 통일 C안: pattern_shell 틀)
sys.path.insert(0, os.path.join(HERE, '..'))
import pattern_shell as S
def dec_of(p):
    m = METHOD.get(p[0]) or next(o[1] for o in p[3] if o[0] == p[5])
    return S.dec_box(p[5], m, CHANGES[p[0]][0] if p[0] in CHANGES else '')
b = [S.head('결제', len(F), '분야', len(P), '패턴 검토 2026-11-25 · 결정 2026-11-25 · 테이블 이름은 모두 후보', [
    '결제 도메인 설계 패턴 76개(12개 분야)다. 처음 제안안과 외부 정리본을 합치고, 여신전문금융업법과 시행령 검토로 1-7(카드 가맹점 계약 형태)과 9-5(카드 본인 확인 방식 기록)를 더했다.',
    S.GUIDE,
    '본문은 2026-11-25 대화에서 패턴을 하나씩 올린 원문 그대로다(설명, 이미 정한 것, 법에서 오는 조건, 예시, 선택지 표, 추천 이유, 고르면 생기는 것). 패턴마다 끝에 그때 받은 답과 그 뒤 기록을 붙였다.',
    '결정 원문은 <code>docs/pdf/결정/결제결정/</code>에 패턴마다 한 파일로 있다.'])]
b.append(S.toc([(g, [(p[0], p[1], p[5]) for p in ps]) for (g, gi, ps) in F]))
nna = sum(p[5] != 'A' for p in P)
diff = [p for p in P if p[5] != p[4]]
b.append(S.review([
    ('패턴을 정리해 온 과정', ['처음 제안(9개 분야, 47개)을 외부 정리본과 합쳐 12개 분야 74개로 정리했고, 여신전문금융업법 검토로 2개를 더해 76개가 되었다. 원문은 맨 뒤 부록 1~4에 있다.']),
    ('고른 안 요약', [f'{fi}. {t(g)} ({len(ps)}): A가 아닌 선택 ' + (', '.join(f'{p[0]} {p[5]}' for p in ps if p[5] != 'A') or '없음') for fi, (g, gi, ps) in enumerate(F, 1)]
     + [f'A가 아닌 선택은 {nna}개, A는 {len(P) - nna}개다.']),
    ('추천과 다른 안을 고른 패턴 (' + str(len(diff)) + '개)', [', '.join(f'{p[0]}(추천 {p[4]} → {p[5]})' for p in diff) or '없음']),
    ('대화에서 답이 한 글자가 아니었던 패턴', [f'{k}: {v}' for k, v in NOTE.items() if k in ('2-1', '7-1', '12-4')]),
    ('결정 뒤 바뀐 패턴', [f'{k}: {v[0]}' for k, v in CHANGES.items()]),
]))
for fi, (g, gi, ps) in enumerate(F, 1):
    b.append('<div style="break-before:page"></div>' + md.render(field_md(fi), shift=0))
    for p in ps:
        q, ans = orig(p[0])
        b.append(f'<div class="pat">{md.render(q, chosen=None if p[0] == "7-1" else p[5], shift=1)}{dec_of(p)}<div class="box abox"><h4>{p[0]} 답변과 그 뒤 기록</h4>{md.render(ans, shift=3)}</div></div>')
b.append('<h2 style="break-before:page">부록: 패턴을 정리해 온 과정 (대화 원문)</h2>')
for i, ti in enumerate(['처음 제안 (9개 분야, 47개)', '외부 정리본과 합친 정리 (12개 분야, 74개)', '여신전문금융업법 검토 (76개로 변경)', '76개 검토를 마치고 메모한 선택'], 1):
    b.append(f'<h2 style="break-before:page">부록 {i}. {ti}</h2>' + md.render(open(f'{HERE}/orig/history_{i}.md', encoding='utf-8').read(), shift=1))
open(OUT + '/patterns.html', 'w').write(S.page('결제 도메인 설계 패턴', ''.join(b)))

# 결정 파일
names = []
for (g, gi, ps) in F:
    for p in ps:
        a, c = p[0].split('-')
        fn = f'결제결정_{int(a):02d}-{int(c):02d}_' + re.sub(r'[^0-9A-Za-z가-힣]', '', p[1])
        m = METHOD.get(p[0]) or next(o[1] for o in p[3] if o[0] == p[5])
        q, ans = orig(p[0])
        chg = ''
        if p[0] in CHANGES or p[0] in AXIS:
            h, x = CHANGES.get(p[0]) or ('이 결정은 뒤에 바뀌었거나 보완됐다. 아래 본문은 당시 기록이다.', AXIS[p[0]])
            chg = f'<div class="ans" style="border-left-color:#b03a00;background:#fff6e0">변경 안내: {t(h)}</div><p>{t(x) if p[0] in CHANGES else md.inline(x)}</p>'
        b = [f'<h1>결제 도메인 결정 {p[0]}. {t(p[1])}</h1>',
             f'<div class="meta">{META} · 분야: {t(g)} · 답변 2026-11-25 · 모든 결정은 사용자가 선택함 (파란 행 = 선택한 안, 굵은 글씨 = 추천안)</div>',
             chg + f'<h2>결정 요약</h2><table><tr><th style="width:50px">번호</th><th style="width:150px">질문</th><th style="width:34px;white-space:nowrap">결정</th><th>내용</th></tr><tr><td class="lab">{p[0]}</td><td>{t(p[1])}</td><td><b>{p[5]}</b></td><td>{t(m)}</td></tr></table>',
             '<h2>결정 당시 올린 원문 (2026-11-25 대화 그대로)</h2><p class="note">설명, 예시, 선택지 표(파란 행 = 선택한 안, 굵은 기호 = 추천안), 추천 이유, 고르면 생기는 것을 그때 올린 그대로 싣는다.</p>',
             md.render(q, chosen=None if p[0] == '7-1' else p[5], shift=1),
             f'<h2>결정 과정</h2><div class="ans">사용자 답변: {p[5]}</div>',
             '<h3>답변과 그 뒤 기록 (대화 원문)</h3>' + md.render(ans, shift=2),
             f'<div class="box"><h4>분야 소개</h4>{md.render(field_md(int(a)), shift=3)}</div>']
        if p[5] != p[4]:
            b.append(f'<p class="note">추천({p[4]})과 다른 안을 골랐습니다.</p>')
        if p[0] in NOTE:
            b.append(f'<div class="box"><h4>결정 단계에서 함께 기록한 내용</h4><p>{t(NOTE[p[0]])}</p></div>')
        open(f'{OUT}/dec/{fn}.html', 'w').write(page(f'결제 도메인 결정 {p[0]}', ''.join(b)))
        names.append(fn)
open(OUT + '/names.txt', 'w').write('\n'.join(names) + '\n')
print(len(names), 'A 아님', nna, '추천과 다름', [(p[0], p[4], p[5]) for p in diff])
