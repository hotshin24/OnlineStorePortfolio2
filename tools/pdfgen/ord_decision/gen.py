import html, re, os, sys
sys.path.insert(0, os.path.dirname(__file__))
import d1, d2, d3, md
HERE = os.path.dirname(os.path.abspath(__file__))
def orig(k):
    a, c = k.split('-'); x = open(f'{HERE}/orig/{int(a):02d}-{int(c):02d}.md', encoding='utf-8').read()
    q, ans = x.split('<!--ANSWER-->'); return q, ans
def field_intro(i): return open(f'{HERE}/orig/field_{i:02d}.md', encoding='utf-8').read()
F = d1.F + d2.F + d3.F
P = [p for f in F for p in f[2]]
assert len(P) == 80, len(P)
OUT = sys.argv[1]; os.makedirs(OUT + '/dec', exist_ok=True)
def t(s): return html.escape(s, quote=False)
CSS = open(os.path.join(os.path.dirname(__file__), 'style.css')).read()
def page(title, body): return f'<!doctype html><html lang="ko"><head><meta charset="utf-8"><title>{t(title)}</title><style>{CSS}</style></head><body>{body}</body></html>'
def table(p, mark):
    r = ['<tr><th>선택지</th><th>방식</th><th>장점</th><th>단점</th></tr>']
    for (l, m, a, b) in p[3]:
        cls = ' class="sel"' if mark and l == p[6] else ''
        rc = ' rec' if l == p[4] else ''
        r.append(f'<tr{cls}><td class="lab{rc}">{l}</td><td>{t(m)}</td><td>{t(a)}</td><td>{t(b)}</td></tr>')
    return '<table>' + ''.join(r) + '</table>'
def rec(p): return f'<p class="rec"><b>추천: {p[4]}.</b> {t(p[5])}</p>'
# 나중에 바뀐 결정: 결정 문서 맨 위에 변경 안내를 붙인다
sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'util'))
import axis_changes
AXIS = axis_changes.load('ord')  # CHANGES에 없는 결정은 축별 정리본의 기록을 첫 쪽 안내로 쓴다 (2026-12-25)
CHANGES = {
 '5-5': ('2026-11-25 주문 컬럼 검토 OC-16 A, 2026-12-01 OC-227 B로 일부 변경',
         '선택한 A(주문자·수령인·배송지를 주문 컬럼으로 둠)는 그대로다. 바뀐 것은 "바꾸면 덮어쓰고 이전 값은 데이터 변경 감사 로그에 남는다" 부분이다. '
         '감사 로그는 3년 보관이고 이전 값을 남기지 않는 방식(회원 C-16)이라 주문 보관 5년과 맞지 않는다는 외부 검토 지적에 따라, '
         '바꾸기 전 배송지는 암호화해 새 테이블 주문 변경 이력(ORD_ORDER_CHANGE_HIST)에 남기고 주문 개인정보와 같은 기한에 파기한다. '
         '2026-12-01 OC-227 B로 주문자 이름·휴대폰·이메일은 비회원 주문만 비회원 주문 상세(ORD_GUEST_ORDER_DETAIL)에 복사하고, 회원 주문은 복사하지 않고 회원 계정(MBR_MEMBER) 값을 읽는다. '
         '회원 정보가 이미 회원 계정에 있다는 사용자 지시에 따른 것이다. 탈퇴 회원의 거래 기록용 이름·연락처는 회원 탈퇴 때 SYS_PII_ARCHIVE로 옮긴다 (회원 28-8에서 정함). 수령인·배송지는 그대로 주문 상세에 복사한다. '
         '기록은 docs/pdf/테이블_컬럼/주문/주문_컬럼검토_결정.pdf의 OC-16, OC-227.'),
 '8-3': ('2026-12-01 주문 컬럼 검토 OC-227 B로 합산 기준 변경',
         '선택한 A(정규화한 배송 주소 해시로 합산해 기준을 넘으면 보류)는 그대로다. 바뀐 것은 휴대폰 해시 합산이다. 회원 주문은 주문자 연락처를 저장하지 않으므로(OC-227 B) 주소 해시와 회원 ID로 합산하고, '
         '비회원 주문은 주소 해시와 비회원 주문 상세(ORD_GUEST_ORDER_DETAIL)의 주문자 휴대폰 해시로 합산한다. 기록은 docs/pdf/테이블_컬럼/주문/주문_컬럼검토_결정.pdf의 OC-227.'),
 '5-4': ('2026-12-01 주문 컬럼 검토 OC-228 C로 저장 위치 변경',
         '선택한 B(주문 당시 등급·회원 유형·등급 기본 적립률을 복사)는 그대로다. 바뀐 것은 저장 위치다. 주문 상세를 회원·비회원으로 나누자는 사용자 지시에 따라 회원 스냅샷(등급 3개와 체형 6개, 5-10 A)은 회원 주문에만 1행 있는 회원 주문 상세(ORD_MEMBER_ORDER_DETAIL)에 둔다. '
         '그래서 "회원 ID가 NULL이면 등급 NULL" 조건은 필요 없어졌다. 비회원 주문을 나중에 회원에 연결해도 회원 주문 상세는 만들지 않는다 (OC-230 A). 기록은 docs/pdf/테이블_컬럼/주문/주문_컬럼검토_결정.pdf의 OC-228~OC-230.'),
 '9-2': ('2026-11-25 주문 컬럼 검토 OC-83 A, OC-88로 연결 기준 변경',
         '선택한 A(회원 ID를 채우고 연결 일시와 연결 방식 코드를 남김)는 그대로다. 바뀐 것은 연결 조건과 연결 방식이다. '
         '휴대폰 번호는 다른 사람에게 다시 할당될 수 있어 연결 기준에서 뺐고, 비회원 주문 전 본인인증의 CI 해시(GUEST_IDENTITY_CI_HASH)가 회원의 CI와 같은 주문만 연결 대상으로 보여 준다 (OC-83 A). '
         '휴대폰 해시는 재판매 합산에만 쓴다. 고객센터가 대신 연결하는 경로(ADMIN_ON_REQUEST)는 본인 증명이 되지 않아 없앴고, 연결 방식은 고객 수락(CUSTOMER_ACCEPTED) 하나다 (OC-88). '
         '기록은 docs/pdf/테이블_컬럼/주문/주문_컬럼검토_결정.pdf의 OC-83, OC-88.'),
 '3-6': ('2026-12-01 주문 컬럼 검토 OC-136 A, OC-137 B로 변경',
         '선택한 B(주문과 1:1인 주문 유입 정보 테이블)를 없앴다. 같은 날 주문을 주문·주문 상세·주문 부가 정보로 나눈 뒤(OC-129 A, OC-130 B) 유입 테이블만 따로 있는 것이 이질적이라는 사용자 지시에 따른 것이다. '
         '판매 채널·주문 진입 경로·OS는 주문(ORD_ORDER)의 주문 채널 그룹에, 주문 요청 IP·UTM 3개·유입 도메인은 주문 상세(ORD_ORDER_DETAIL)의 주문 요청·유입 그룹에 둔다 (OC-136 A, OC-138 B). '
         '판매 채널·진입 경로·OS·요청 IP는 1차부터 채우고, UTM과 유입 도메인은 1차에 만들고 2차부터 채운다 (OC-137 B). 회원 가입 유입(MBR_JOIN_ATTRIBUTION)은 그대로다. '
         '기록은 docs/pdf/테이블_컬럼/주문/주문_컬럼검토_결정.pdf의 OC-136~OC-138.'),
 '4-4': ('2026-12-01 주문 컬럼 검토 OC-139 A, OC-141 A로 변경',
         '사은품을 주문 상품 행으로 만들지 않고 비판매 품목 ID, 수량, 근거 프로모션 ID를 기록해 출고 요청에 함께 넘기는 것은 그대로다. 바뀐 것은 저장 위치와 개수다. '
         '컬럼이 적은 테이블을 줄이자는 사용자 지시에 따라 주문 사은품 테이블(ORD_ORDER_FREEBIE, 주문 1 : N)을 없애고, 주문 하나에 사은품 1종으로 정해 주문 부가 정보(ORD_ORDER_SUPPLEMENT)의 사은품 그룹(FREEBIE_ITEM_ID, FREEBIE_QTY, PROMOTION_ID)에 둔다 (OC-139 A, OC-143 A). '
         '사은품만 받은 회원 주문도 주문 부가 정보 행을 만든다 (OC-141 A). 배송 출고 요청 상품의 ORDER_FREEBIE_ID와 재고 IC-45 C(사은품 확보 기록)는 그 도메인을 다시 열 때 고친다 (OC-142 A). '
         '기록은 docs/pdf/테이블_컬럼/주문/주문_컬럼검토_결정.pdf의 OC-139~OC-143.'),
 '6-4': ('2026-12-01 주문 컬럼 검토 OC-152 A, OC-153 A로 변경',
         '선택한 A의 배분 대상(쿠폰·프로모션·임직원 할인, 적립금·예치금 사용액)과 방식(출처 구분, 적용 대상 상품 금액 비율, 남는 금액은 금액이 가장 큰 행)은 그대로다. 바뀐 것은 저장 위치다. '
         '주문 상품 × 할인 출처 배분 테이블(ORD_ORDER_ITEM_DISCOUNT, 선행 15)을 없애고 주문 상품에 출처별 컬럼(상품 쿠폰 ID·할인액, 장바구니 쿠폰 ID·할인액, 프로모션 ID·할인액, 결제 수단 행사 ID·할인액, 등급 할인액, 임직원 한도 ID·할인액, 구매 적립·기타 적립 적립금 사용액, 예치금 사용액)을 둔다 (OC-152 A, OC-158 A). '
         '그 전제로 출처마다 주문 상품당 최대 1개(상품 쿠폰 1장, 장바구니 쿠폰은 주문당 1장, 프로모션은 혜택이 가장 큰 1개)로 정했다 (OC-153 A). 주문 상품 할인 합계는 가상 컬럼이 되고 출처 코드와 배분 UK는 없어졌다. '
         '기록은 docs/pdf/테이블_컬럼/주문/주문_컬럼검토_결정.pdf의 OC-152~OC-159.'),
 '7-3': ('2026-12-01 주문 컬럼 검토 OC-160~OC-173으로 보완',
         '선택한 C(주문 상품 상태 이력만)는 그대로다. 본문의 컬럼 목록(주문 상품 ID, 이전·다음 상태, 변경 일시, 사유 코드·문구, 관련 클레임 ID)을 보완했다. '
         '상태를 바꾼 직후의 주문 상품 행 버전(ORDER_ITEM_ROW_VER)과 (주문 상품, 행 버전) UK로 순서·중복을 지키고 (OC-161 B), 원인 컬럼(결제, 출고 요청, 출고, 클레임, 대체 주문 ID, FK 없는 값 참조)을 두었다 (OC-163 A, OC-171 A). '
         '변경 일시는 업무 발생 시각이 되었고 (OC-164 A), 사유는 필수이며 사유별 원인 짝을 CHECK로 건다 (OC-167 A). 잘못 바꾼 상태는 사유 정정 행으로 직전 행을 되돌린다 (OC-166 B). 첫 행과 같은 상태 전이는 CHECK로 막는다 (OC-168 A). '
         '주문 ID 복사, 작업 키, 변경 시점 수량, 요청 채널, 고객 안내 문구 컬럼, 전이 규칙 버전, 승인 관리자는 두지 않았다. 기록은 docs/pdf/테이블_컬럼/주문/주문_컬럼검토_결정.pdf의 OC-160~OC-173.'),
 '3-9': ('2026-11-25 주문 컬럼 검토 OC-117~OC-119로 보완',
         '선택한 A(주문에 계약 서면 교부 일시와 양식 버전)는 그대로다. 본문에서 "결정 단계에서 함께 정한다"고 남긴 출고 차단을 정했다: 교부 일시가 빈 주문은 출고를 요청할 수 없다 (전자상거래법 13조 2항 "공급할 때까지 교부", OC-118 A). '
         '알림톡이 실패하면 문자·이메일로 바꿔 다시 보내고 정책값 횟수까지 실패하면 관리자에게 알린다. 성공한 수단은 교부 수단 코드(CONTRACT_DOCUMENT_CHANNEL_CD)로 남기고 (OC-119 A), '
         '미교부 주문은 함수 기반 인덱스로 찾는다 (OC-117 A). 청약 수신 확인 통지(14조 1항)는 서면과 따로 보내고 일시를 남긴다 (OC-121 B). '
         '기록은 docs/pdf/테이블_컬럼/주문/주문_컬럼검토_결정.pdf의 OC-117~OC-121.'),
 '4-6': ('2026-11-25 주문 컬럼 검토 OC-22, OC-60, OC-104, OC-107~OC-116으로 보완',
         '선택한 B(선물하기 운영)는 그대로다. 본문의 미정 사항 중 받는 사람 정보 위치(주문 테이블), 배송지 NULL 허용, 상태 추가, 보유 기간(주문 개인정보와 같음), 수집 근거(계약 이행 + 출처 통지, [확인 필요: 법무])를 정했다. '
         '더한 것: 받는 사람 휴대폰 검색 해시(OC-110 A), 수락 때 휴대폰 인증번호로 본인 확인(OC-111 A), 수집 출처 통지 일시(OC-109 A), 링크 발송 횟수 제한(OC-112 A), '
         '배송지 입력 기한은 결제 완료 기준(OC-113 A), 수락 뒤에도 링크로 배송 조회만 허용(OC-108 A), 수락 때 같은 가격 옵션 변경(OC-116 A), 도서산간이면 수락을 막음(OC-104 B). '
         '남은 미정: 한정판 제외 여부, 공급 시기 약정, 철회·교환 주체. 기록은 docs/pdf/테이블_컬럼/주문/주문_컬럼검토_결정.pdf.'),
}
META = '자체 브랜드 패션 온라인몰 DB 설계 · Oracle 21c XE · 주문 도메인 · 테이블 이름은 모두 후보'
# 설계 패턴 문서 (2026-11-29 형식 통일 C안: pattern_shell 틀)
sys.path.insert(0, os.path.join(HERE, '..'))
import pattern_shell as S
def dec_of(p):
    return S.dec_box(p[6], next(o[1] for o in p[3] if o[0] == p[6]), CHANGES[p[0]][0] if p[0] in CHANGES else '')
b = [S.head('주문', len(F), '분야', len(P), '패턴 검토 2026-11-24 · 결정 2026-11-24~25 · 테이블 이름은 모두 후보', [
    '주문 도메인 설계 패턴 80개(10개 분야)다. 외부 검토 자료 두 개와 주문 관련 법령(전자상거래법과 시행령, 민법, 상법, 국세기본법, 개인정보 보호법) 검토를 반영한 최종본이다.',
    S.GUIDE,
    '본문은 2026-11-24 대화에서 패턴을 하나씩 올린 원문 그대로다(설명, 예시, 선택지 표, 추천 이유, 고르면 생기는 컬럼). 패턴마다 끝에 그때 받은 답과 그 뒤 기록을 붙였다.',
    '결정 원문은 <code>docs/pdf/결정/주문결정/</code>에 패턴마다 한 파일로 있다. 법령 검토는 <code>docs/pdf/법률검토/주문도메인_법률검토.pdf</code>(로컬 전용)에 있다.'])]
b.append(S.toc([(g, [(p[0], p[1], p[6]) for p in ps]) for (g, gi, ps) in F]))
diff = [p for p in P if p[6] != p[4]]
b.append(S.review([
    ('패턴을 정리해 온 과정', ['처음 제안(3회)을 외부 정리본 두 개와 합쳐 73개로 정리했고, 법률 검토 뒤 80개가 되었다. 원문은 맨 뒤 부록 1~6에 있다.']),
    ('추천이 바뀐 패턴', ['3-6 판매 채널·OS·유입 정보 위치: B → A (규칙 5가 기본이고 컬럼 7개는 무겁지 않음)',
                     '7-2 주문 상태와 클레임 상태의 경계: B → C (끝난 결과를 주문 상품에서 바로 보고, 출고하면 안 되는 상품을 상태로 거름)']),
    ('추천과 다른 안을 고른 패턴 (' + str(len(diff)) + '개)', [', '.join(f'{p[0]}(추천 {p[4]} → {p[6]})' for p in diff) or '없음']),
    ('결정 뒤 바뀐 패턴', [f'{k}: {v[0]}' for k, v in CHANGES.items()]),
]))
for fi, (g, gi, ps) in enumerate(F, 1):
    b.append('<div style="break-before:page"></div>' + md.render(field_intro(fi), shift=0))
    for p in ps:
        q, ans = orig(p[0])
        b.append(f'<div class="pat">{md.render(q, chosen=p[6], shift=1)}{dec_of(p)}<div class="box abox"><h4>{p[0]} 답변과 그 뒤 기록</h4>{md.render(ans, shift=3)}</div></div>')
b.append('<h2 style="break-before:page">부록: 패턴을 정리해 온 과정 (대화 원문)</h2>')
for i, ti in enumerate(['처음 제안 (1)', '처음 제안 (2)', '처음 제안 (3)', '외부 정리본 두 개와 합친 정리 (73개)', '법률 검토 뒤 다시 정리 (80개)', '80개 검토를 마치고 메모한 선택'], 1):
    b.append(f'<h2 style="break-before:page">부록 {i}. {ti}</h2>' + md.render(open(f'{HERE}/orig/history_{i}.md', encoding='utf-8').read(), shift=1))
open(OUT + '/patterns.html', 'w').write(S.page('주문 도메인 설계 패턴', ''.join(b)))
# 결정 파일
names = []
for (g, gi, ps) in F:
    for p in ps:
        a, c = p[0].split('-')
        fn = f'주문결정_{int(a):02d}-{int(c):02d}_' + re.sub(r'[^0-9A-Za-z가-힣]', '', p[1])
        m = next(o[1] for o in p[3] if o[0] == p[6])
        chg = ''
        if p[0] in CHANGES or p[0] in AXIS:
            h, x = CHANGES.get(p[0]) or ('이 결정은 뒤에 바뀌었거나 보완됐다. 아래 본문은 당시 기록이다.', AXIS[p[0]])
            chg = f'<div class="ans" style="border-left-color:#b03a00;background:#fff6e0">변경 안내: {t(h)}</div><p>{t(x) if p[0] in CHANGES else md.inline(x)}</p>'
        b = [f'<h1>주문 도메인 결정 {p[0]}. {t(p[1])}</h1>',
             f'<div class="meta">{META} · 분야: {t(g)} · 답변 2026-11-24~25 · 모든 결정은 사용자가 선택함 (파란 행 = 선택한 안, 굵은 글씨 = 추천안)</div>',
             chg + f'<h2>결정 요약</h2><table><tr><th style="width:50px">번호</th><th style="width:150px">질문</th><th style="width:34px;white-space:nowrap">결정</th><th>내용</th></tr><tr><td class="lab">{p[0]}</td><td>{t(p[1])}</td><td><b>{p[6]}</b></td><td>{t(m)}</td></tr></table>',
             f'<h2>결정 당시 올린 원문 (2026-11-24 대화 그대로)</h2><p class="note">설명, 예시, 선택지 표(파란 행 = 선택한 안, 굵은 기호 = 추천안), 추천 이유, 고르면 생기는 컬럼을 그때 올린 그대로 싣는다.</p>',
             md.render(orig(p[0])[0], chosen=p[6], shift=1),
             f'<h2>결정 과정</h2><div class="ans">사용자 답변: {p[6]}</div>',
             '<h3>답변과 그 뒤 기록 (대화 원문)</h3>' + md.render(orig(p[0])[1], shift=2),
             f'<div class="box"><h4>분야 소개 (원문)</h4>{md.render(field_intro(int(p[0].split("-")[0])), shift=3)}</div>']
        if p[6] != p[4]:
            b.append(f'<p class="note">추천({p[4]})과 다른 안을 골랐습니다.</p>')
        if p[7]:
            b.append(f'<div class="box"><h4>결정 단계에서 함께 기록한 내용</h4><p>{t(p[7])}</p></div>')
        open(f'{OUT}/dec/{fn}.html', 'w').write(page(f'주문 도메인 결정 {p[0]}', ''.join(b)))
        names.append(fn)
open(OUT + '/names.txt', 'w').write('\n'.join(names) + '\n')
print(len(names))
