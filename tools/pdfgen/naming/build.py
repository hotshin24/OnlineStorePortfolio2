# 공통 명명 정책 결정(NS-1~NS-26, 2026-12-20) 기록 → HTML 하나 → docs/pdf/결정/명명규칙결정/명명규칙_결정기록.pdf
# 질문·답 원문은 orig/*.md(대화 기록에서 그대로 옮김, 붙여넣기 표시 줄만 뺌)이고 이 파일은 고른 안·확정 내용·기존 결정과의 관계만 적는다.
# 사용: python3 tools/pdfgen/naming/build.py <출력.html>
#       → swift tools/pdfgen/util/wkpdf.swift <html> docs/pdf/결정/명명규칙결정/명명규칙_결정기록.pdf landscape 12 12
import html, os, re, sys
H = os.path.dirname(os.path.abspath(__file__))
rd = lambda n: open(os.path.join(H, 'orig', n), encoding='utf-8').read()

# (번호, 원문 파일, 질문 번호, 고른 안, 확정 내용, 조건·바뀐 점)
D = [
 ('NS-1', 4, 'A-01', 'C', '확정 = `CONFIRM`, 맞는지 확인 = `VERIFY`, 검토·검수 심사 = `REVIEW`, 실물 검수 = `INSPECT`.', ''),
 ('NS-2', 4, 'A-02', 'C', '사람·연락처·값이 맞는지 확인 = `VERIFICATION`(본인인증, 인증번호, 서명 검증), 로그인·결제 과정의 인증 = `AUTHENTICATION`.', ''),
 ('NS-3', 4, 'A-03', 'B', '지급 = `PAYOUT`. 누구·무엇인지 앞말을 꼭 붙인다(`DEPOSIT_PAYOUT`, `AFFILIATE_PAYOUT`). 단독 `PAYOUT`은 쓰지 않는다.', ''),
 ('NS-4', 4, 'A-04', 'C', '고객 반품 = `RETURN`, 배달하지 못해 돌아온 택배 반송 = `COURIER_RETURN`.', ''),
 ('NS-5', 4, 'A-05', 'B', '택배사 = `COURIER`, 통신사 = `MOBILE_CARRIER`.', ''),
 ('NS-6', 4, 'A-06', 'B', '`SHIPPING`을 쓰지 않는다. 고객 배송 = `DELIVERY`, 출고 = `SHIPMENT`·`SHIPPED`(기한 앞은 `SHIP`), 재고 방향 = `INBOUND`·`OUTBOUND`.', ''),
 ('NS-7', 4, 'A-07', 'B', '고객에게 한 약속 = `PROMISED`, 동의·합의 = `AGREED`.', ''),
 ('NS-8', 4, 'B-01', 'C', '컬럼·테이블 본체에는 닫힌 허용 목록의 약어만 쓴다. 새 약어는 목록에 먼저 올린다.', ''),
 ('NS-9', 4, 'C-01', 'C', '분류어에 `BY`만 더해 24개로 한다. 단위가 있는 측정값은 `{단위}_VAL`을 유지한다.', '이름 끝의 `_BY`는 시스템 감사 컬럼 전용이다. 이름 중간의 `_BY_`(NS-20)는 분류어가 아니라 행위자 표시다.'),
 ('NS-10', 4, 'C-02', 'C', '정해서 세는 기간(개월·일·분) = `_CNT`, 측정한 값(크기, 재생·응답 시간, 무게) = `_VAL`.', ''),
 ('NS-11', 4, 'C-03', 'C', '행·문서·구조·앱 버전을 모두 `_VER`로 쓴다. 타입은 정수와 문자를 모두 허용한다.', ''),
 ('NS-12', 4, 'C-04', 'C', '우리가 매기는 차수·순위·순번 = `_SN`, 문서에 이미 붙은 번호 = 정수라도 `_NO`.', ''),
 ('NS-13', 4, 'C-05', 'B', '`_DESC` = 그 행이 무엇인지 풀이, `_CN` = 사람이나 외부가 적은 내용(사유, 메모, 메시지).', ''),
 ('NS-14', 4, 'C-06', 'B', '`_CD` = 우리가 관리하는 코드, 외부가 준 원래 값 = `_RAW_VAL`. 계약으로 받은 고객·영업소 코드는 `_CD`를 유지한다.', ''),
 ('NS-15', 4, 'C-07', 'B', '전화·계좌·카드번호의 평문·마스킹 값 = `_NO`. 암호문·해시는 `…_NUMBER_ENC`·`…_NUMBER_HASH`를 유지한다.', ''),
 ('NS-16', 4, 'C-08', 'C', '`_RT` = 항상 퍼센트(30 = 30%), 0~1 비율 = `_RATIO_VAL`.', ''),
 ('NS-17', 4, 'D-01', 'A', '`SYS_STAT_`을 하위 업무 영역의 앞말로 인정한다. 업무 도메인의 집계 테이블은 `_STAT`으로 끝낸다.', ''),
 ('NS-18', 4, 'D-02', 'B', '상태 이력 이름에 대상을 넣는다. 배송은 `DLV_SHIPMENT_STATUS_HIST`로 정의한다. 대상 없는 이름은 범용 `SYS_STATUS_HIST`만 허용한다.',
  '조건 1을 확인했다. `SHIPMENT`는 출고 요청(`DLV_SHIPMENT_REQUEST`)과 실제 출고(`DLV_SHIPMENT`)를 아우르는 업무 이름으로 쓴다. 행마다 `SHIPMENT_REQUEST_ID`와 `SHIPMENT_ID` 중 정확히 하나만 채운다. 운송장 상태와 회수는 담지 않는다. 회수 요청과 회수 접수를 함께 담는 `DLV_PICKUP_STATUS_HIST`가 선례다. 요청과 실행을 함께 기록하는 테이블만 업무 이름을 쓰고, 설명에 대상을 모두 적는다.'),
 ('NS-19', 4, 'E-01', 'B', 'PK는 `{엔티티}_ID`다. `SYS_ADMIN_*` 테이블의 PK에도 `ADMIN_`을 넣는다(`ADMIN_ROLE_ID`).', ''),
 ('NS-20', 4, 'E-02', 'C', '행위를 한 관리자 = `{과거분사}_BY_ADMIN_USER_ID`, 담당·역할 = `{역할 명사}_ADMIN_USER_ID`(`RESPONSIBLE`, `OWNER`, `AUTHOR`, `RESOLVER`), 행위를 받은 관리자 = `TARGET_ADMIN_USER_ID`.',
  '추천(B, `BY`를 뺌)과 다르게 사용자가 C로 정했다(조건 2). 행위자와 행위 대상을 구분하기 위해서다. 2026-12-19에 맞춘 `PROCESSED_ADMIN_USER_ID`(재고 IC-549)는 이 결정으로 표준이 바뀐다.'),
 ('NS-21', 4, 'E-03', 'C', '한 변경의 전·후 = `BEFORE`/`AFTER`, 바로 앞 행·버전·값 = `PREVIOUS`, 처음 정한 값 = `INITIAL`, 처음 일어난 시각·순서 = `FIRST`, 원본 행 = `ORIGINAL`. `NEW`는 "신규"에만 쓴다.', ''),
 ('NS-22', 4, 'E-04', 'C', '정해 둔 기간 = `START`/`END`, 실제로 시작·끝난 시각 = `STARTED`/`ENDED`. `DUE`, `DEADLINE`, `CUTOFF`, `UNTIL`, `VALID_FROM`/`VALID_TO`는 업무 뜻에 따라 구분하고, 같은 뜻일 때만 하나로 맞춘다.',
  '조건 3으로 C안이 바뀌었다. 질문의 C안은 `DEADLINE`을 없애고 `FROM`/`TO`를 옮기기 전·후에만 쓰는 것이었으나, 두 단어를 모두 유지한다. `DUE`와 `DEADLINE`의 정의는 NS-25다.'),
 ('NS-23', 4, 'E-05', 'A', '사본은 원본 이름을 그대로 쓰고 논리명에 "주문 당시"처럼 시점을 적는다.',
  '조건 4로 예외를 더했다. 같은 테이블에 같은 항목의 현재 값과 과거 시점의 복사 값이 함께 있으면 `SNAPSHOT_`을 앞에 붙일 수 있다. 테이블 전체가 사본인 경우, 변경 전·후와 직전 값에는 쓰지 않는다.'),
 ('NS-24', 4, 'Z-01', 'A', '나머지 추천안과 보완(역할 단어, 표준 도메인, 테이블 패턴)을 함께 채택한다. 실패 명사 = `FAILURE`, 컬럼 본체는 단수형(`SALES`, `TERMS`, `RIGHTS`, `HOURS`만 예외), 근거 문의 = `SOURCE_INQUIRY_ID`, 테이블명과 짝인 대상 행 = `TARGET_ROW_ID`.',
  '조건 5로 원안의 "회수·폐기 명사 = `REVOKE`" 줄은 채택하지 않았다. 이 부분은 NS-26이 대신한다.'),
 ('NS-25', 6, '1', 'A', '`DUE` = 돈·물건·서류 등을 이행해야 하는 기한(법정 기한 포함). `DEADLINE` = 신청·통지·반영 같은 절차의 최종 마감.',
  '선택지 A의 "지나면 그 절차를 받지 않거나 권리를 잃음"은 정의에서 뺐다. 마감이 지났다고 반드시 권리를 잃거나 접수가 안 되는 것은 아니며, 지난 뒤의 처리는 업무마다 컬럼 설명에 적는다.'),
 ('NS-26', 6, '2', 'A', '동사형 `REVOKE`, 명사형 `REVOCATION`, 완료된 행위 `REVOKED`를 문법적 역할에 따라 구분한다. 회수·철회의 사유와 시도에는 명사형을 쓴다(`REVOCATION_REASON_CD`, `…_REVOCATION_ATTEMPT_CNT`).', ''),
]
assert [d[0] for d in D] == [f'NS-{i}' for i in range(1, 27)]

# 기존 결정과의 관계: (기존 결정, 그때 정한 것, 관계, 지금, 근거)
REL = [
 ('선행결정 3 (네이밍)', '대문자 snake_case, 단수형, `TB_` 없음, 본체는 풀 영단어, 분류어는 끝, FK는 PK와 같은 이름', '유지', '공통 명명 정책의 바탕', 'NS-8, NS-19'),
 ('선행결정 3 분류어 + 회원 C-76', '분류어 23개', '변경', '`BY`를 더해 24개', 'NS-9'),
 ('선행결정 3 분류어 정의', '`_VER`·`_NO` = 문자, `_VAL` = 단위가 있는 수치, `_CNT` = 횟수·건수, `_CN` = 긴 내용, `_DESC` = 짧은 설명', '변경', '뜻으로 다시 정의', 'NS-10~NS-16, NS-24'),
 ('회원 C-70', '`_HASH` 타입은 `BINARY(32)`, Argon2id는 `VARCHAR(255)`', '유지', '', ''),
 ('회원 C-75·C-80', '분류어가 뜻을 나타내면 본체에서 같은 단어를 뺌', '유지·확장', '전화·계좌·카드번호에도 적용', 'NS-15'),
 ('회원 C-196', '약어 `AUTH`를 쓰지 않음', '유지', '허용 약어 목록에 넣지 않음', 'NS-8'),
 ('회원 C-307 A', '1차의 `WITHDRAW` 물리명은 그대로, 2차 이후 철회 = `REVOKE`, 청약철회 = `CONSUMER_WITHDRAWAL`, `WITHDRAW`는 회원 탈퇴에만', '유지·보완', '철회 단어를 문법에 따라 `REVOKE`/`REVOCATION`/`REVOKED`로 나눔. 예치금 출금은 `PAYOUT`', 'NS-26, NS-3'),
 ('물리명 8건 (2026-12-19, 상품 PC-362 경위) 중 ①~⑥, ⑧', '`CANCELED_QTY`, `RETURNED_QTY`, `APPLY_*_AT`, `STATUS_CHANGE_REASON_CD`, 원인 칸 `SOURCE_`, `JOIN_CHANNEL_CD`, 관리자 FK `…_ADMIN_USER_ID`', '유지', '택배 반송 수량의 `RETURNED_QTY`는 반품과 다른 뜻이라 표준 단어를 나눔', 'NS-4'),
 ('물리명 8건 중 ⑦ (재고 IC-549)', '처리 관리자 = `PROCESSED_ADMIN_USER_ID`', '변경', '표준은 `PROCESSED_BY_ADMIN_USER_ID`', 'NS-20'),
 ('관리자 AD-1 A', '관리자 PK = `ADMIN_USER_ID`, 다른 도메인 FK도 이 이름으로 끝남', '유지·확장', '역할·권한·권한 변경 이력의 PK에도 `ADMIN_`을 넣음', 'NS-19'),
 ('상품 PC-30 등', '동시 수정 감지 칸 `ROW_VERSION_NO`', '이름 표준만 변경', '기능은 그대로, 표준 이름은 `ROW_VER`', 'NS-11'),
 ('상품 PC-198', '표시 내용 JSON 구조 버전은 `_VER`', '유지·확장', '모든 버전에 적용', 'NS-11'),
 ('상품 PC-70, 주문 OC-270', '분류어는 이름 끝에 온다(`…_SNAPSHOT`, `…_QTY_AT_CHANGE`로 끝내지 않음)', '유지', '`SNAPSHOT_`도 앞에만 붙임', 'NS-23'),
 ('재고 IC-460', '소수가 있는 일수는 `_CNT` 대신 `_VAL`', '유지', '', 'NS-10'),
 ('배송 DC-70', '`_BY`는 분류어가 아니라 관리자 칸 이름을 바꿈', '일부 변경', '`_BY`를 감사 컬럼 전용 분류어로 올림. 관리자 칸을 `_BY`로 끝내지 않는 점은 그대로', 'NS-9, NS-20'),
 ('배송 DC-90 A, T-1 C', '출고 요청·출고 이력은 `DLV_STATUS_HIST`, 회수 이력은 `DLV_PICKUP_STATUS_HIST`', '이름 표준만 변경', '담는 대상은 그대로, 표준 이름은 `DLV_SHIPMENT_STATUS_HIST`', 'NS-18'),
 ('주문 OC-384 B', '단가와 줄 합계는 논리명 "(1개)"·"(줄 합계)"로 구분', '유지', '', ''),
 ('도메인 통합 DG-1~DG-8', '접두어 10개, 하위 영역 앞말(`SYS_ADMIN_` 등)', '유지·확장', '`SYS_STAT_`을 앞말 목록에 적음', 'NS-17'),
 ('DB 전환 MY-6 A', '64자를 넘는 제약·인덱스 이름만 약어 사전으로 줄임', '유지', '이 사전의 약어는 테이블·컬럼 이름에 쓰지 않음', 'NS-8'),
]

CSS = """@page { size: A4 landscape; margin: 12mm 12mm; }
h1,h2,h3,h4 { font-weight:400 !important; }
body { margin:0; font-family:'AppleGothic',sans-serif; font-size:8.8pt; color:#222; line-height:1.5; }
h1 { font-size:17pt; color:#1f4e79; border-bottom:3px solid #1f4e79; padding-bottom:5px; margin:0 0 4px; }
h2 { font-size:12pt; color:#fff; background:#2b4c74; padding:5px 9px; margin:14px 0 7px; }
h3 { font-size:10.5pt; color:#1f4e79; margin:12px 0 4px; }
.meta { color:#666; font-size:8pt; margin-bottom:8px; }
.box { border:1px solid #c9d6e6; background:#f6f9fc; padding:5px 9px; margin:6px 0 8px; }
.fin { border:1px solid #b7d3b0; background:#f3faf1; padding:5px 9px; margin:5px 0; }
.cond { border:1px solid #e3c9a0; background:#fdf8ee; padding:5px 9px; margin:5px 0; }
.q { break-inside:avoid; margin-bottom:12px; }
table { border-collapse:collapse; width:100%; margin:4px 0; } tr { break-inside:avoid; }
th,td { border:1px solid #c4c4c4; padding:3px 5px; vertical-align:top; text-align:left; } th { background:#eef2f7; }
tr.sel td { background:#dcebfb; } .chg { color:#b3261e; }
p { margin:3px 0; } ul { margin:2px 0 2px 16px; padding:0; }
code { font-family:Monaco,monospace; font-size:7.7pt; background:#f1f1f1; padding:0 2px; word-break:break-all; }"""

def il(s):
    s = html.escape(s, quote=False)
    s = re.sub(r'`([^`]+)`', r'<code>\1</code>', s)
    return re.sub(r'\*\*(.+?)\*\*', r'<b>\1</b>', s)

def md(s, sel=None):
    out, rows, ul = [], [], []
    def flush():
        if rows:
            b = ''.join(f'<tr{" class=sel" if sel and r[0] == sel else ""}>' + ''.join(f'<{"th" if i == 0 else "td"}>{il(c)}</{"th" if i == 0 else "td"}>' for c in r) + '</tr>' for i, r in enumerate(rows))
            out.append(f'<table>{b}</table>'); rows.clear()
        if ul: out.append('<ul>' + ''.join(f'<li>{il(x)}</li>' for x in ul) + '</ul>'); ul.clear()
    for ln in s.strip().split('\n'):
        if ln.startswith('|'):
            c = [x.strip() for x in ln.strip().strip('|').split('|')]
            if not all(re.fullmatch(r':?-+:?', x) for x in c): rows.append(c)
        elif ln.startswith('- '): ul.append(ln[2:])
        else:
            flush()
            if ln.strip(): out.append(f'<p>{il(ln)}</p>')
    flush(); return ''.join(out)

def question(f, q):
    s = rd('4_질문24개.md' if f == 4 else '6_확인질문2개.md')
    m = re.search(rf'^### {"질문" if f == 4 else "확인"} {re.escape(q)}\. (.+?)\n(.*?)(?=^### |^## |^# |^---|\Z)', s, re.M | re.S)
    assert m, q
    body = m.group(2); assert '| A |' in body, q
    return m.group(1), body, re.search(r'\*\*최종 추천: ([A-C])', body).group(1)

def main(out):
    diff = []
    qs = []
    for no, f, q, sel, fin, cond in D:
        ti, body, rec = question(f, q)
        if rec != sel: diff.append(no)
        assert f'| {sel} |' in body, no
        src = f'질문 {q}' if f == 4 else f'확인 {q}'
        qs.append(f'<div class="q"><h3>{no}. {il(ti)} <small>({src} · 추천 {rec} · 고른 안 {sel})</small></h3>{md(body, sel)}'
                  f'<div class="fin"><b>확정.</b> {il(fin)}</div>' + (f'<div class="cond"><b>조건·바뀐 점.</b> {il(cond)}</div>' if cond else '') + '</div>')
    chg = sum(r[2] != '유지' for r in REL)
    b = ['<h1>공통 명명 정책 결정 기록 (NS-1~NS-26)</h1>',
         '<div class="meta">자체 브랜드 패션 온라인몰 DB 설계 · MySQL 8.4 LTS · 2026-12-20 대화로 결정 · 생성: tools/pdfgen/naming/build.py</div>',
         '<div class="box"><b>범위.</b> 이 결정은 이름을 짓는 공통 기준이다. <b>개별 테이블명·컬럼명의 변경은 승인되지 않았다.</b> 기준에 맞지 않는 기존 이름은 변경 후보일 뿐이고, 실제 변경은 도메인별로 따로 정한다. '
         '그때까지 DDL, 백엔드, 프론트엔드와 정의서의 이름은 그대로다.<br><b>원문.</b> 3장의 질문·선택지·추천 이유는 대화 원문 그대로다. 파란 행이 고른 안이다. 초록 상자는 확정 내용, 노란 상자는 사용자 조건으로 원문과 달라진 점이다. '
         '질문에 적힌 "바뀔 칸" 수는 질문 때의 집계이고 조건 반영 전 숫자다.<br>'
         f'<b>추천과 다르게 정한 것.</b> {", ".join(diff)}. 조건으로 선택지 내용이 달라진 것은 NS-22~NS-25다.<br>'
         '<b>앞선 질문.</b> 같은 날 처음 낸 질문 23개는 답을 받기 전에 사용자 추천안을 반영한 24개로 대체됐다. 원문은 <code>tools/pdfgen/naming/orig/</code>에 있다.</div>',
         '<h2>1. 확정한 정책 한눈에</h2><table><tr><th style="width:6%">번호</th><th style="width:7%">질문</th><th>확정 내용</th></tr>'
         + ''.join(f'<tr><td>{n}</td><td>{q if f == 4 else "확인 " + q}</td><td>{il(fin)}</td></tr>' for n, f, q, _, fin, _ in D) + '</table>',
         f'<h2>2. 기존 결정과의 관계 ({len(REL)}건)</h2><div class="box">기존 결정 기록과 결정 PDF의 원문은 고치지 않았다. 이름이 달라 보이면 이 표를 따른다. "유지"가 아닌 것은 {chg}건이다.</div>'
         '<table><tr><th style="width:17%">기존 결정</th><th style="width:30%">그때 정한 것</th><th style="width:9%">관계</th><th>지금</th><th style="width:11%">근거</th></tr>'
         + ''.join(f'<tr><td>{il(a)}</td><td>{il(x)}</td><td>{"<span class=chg>" + r + "</span>" if "변경" in r else r}</td><td>{il(n) or "그대로"}</td><td>{g or "-"}</td></tr>' for a, x, r, n, g in REL) + '</table>',
         '<h2 style="break-before:page">3. 질문과 결정</h2>'] + qs
    b += ['<h2>4. 사용자 답 원문</h2><h3>질문 24개의 답과 조건</h3><div class="box">' + md(rd('5_답과조건.md')) + '</div><h3>확인 2개의 답</h3><div class="box">' + md(rd('7_확인답.md')) + '</div>']
    open(out, 'w', encoding='utf-8').write(f'<!doctype html><html lang="ko"><head><meta charset="utf-8"><title>공통 명명 정책 결정 기록</title><style>{CSS}</style></head><body>{"".join(b)}</body></html>')
    print(out, len(D), '추천과 다름', diff)

if __name__ == '__main__':
    main(sys.argv[1])
