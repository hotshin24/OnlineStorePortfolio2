# DB 설계 지시 규칙 1~8 예시판 (docs/pdf/지시규칙/DB설계_지시규칙_1-8.pdf)
# 사용법: python3 rules.py <출력.html>
# 테이블 정렬 예시는 cols/order.py의 TABLE_GROUPS에서 읽는다.
import sys, os, html, re
sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'cols'))
from order import TABLE_GROUPS, COL_GROUPS

CSS = """
@page { size: A4; margin: 16mm 14mm; }
h1, h2, h3, h4 { font-weight:400 !important; } /* AppleGothic에 굵은 글꼴이 없어 Chrome 흉내 굵기로 그린 큰 제목은 PDF 검색이 끊김 (2026-12-01) */
body { font-family: 'AppleGothic', 'Apple SD Gothic Neo', sans-serif; font-size: 9.6pt; color:#222; line-height:1.55; }
h1 { font-size: 18pt; margin:0 0 4px; border-bottom: 3px solid #1f4e79; padding-bottom:6px; color:#1f4e79; }
.meta { color:#666; font-size:8.8pt; margin-bottom:14px; }
h2 { font-size: 13.5pt; margin:20px 0 8px; color:#1f4e79; page-break-after: avoid; }
h3 { font-size: 11pt; margin:16px 0 6px; page-break-after: avoid; }
h3.new { color:#b03a00; }
h4 { font-size: 9.8pt; margin:10px 0 4px; page-break-after: avoid; }
p { margin:4px 0; }
table { border-collapse: collapse; width:100%; margin:4px 0 8px; }
tr { page-break-inside: avoid; }
th, td { border:1px solid #bbb; padding:3px 6px; vertical-align:top; text-align:left; }
th { background:#eef2f7; font-weight:600; }
td.n { white-space:nowrap; }
ul, ol { margin:3px 0 6px 0; padding-left:20px; } li { margin:1px 0; }
.box { border:1px solid #c9d6e6; background:#f6f9fc; padding:6px 12px; margin:8px 0; }
.box b.t { display:block; margin-bottom:2px; }
.new { color:#b03a00; font-weight:600; }
code { font-family: Monaco, monospace; font-size:8.8pt; background:#f1f1f1; padding:0 2px; }
pre { font-family: Monaco, monospace; font-size:8.6pt; background:#f4f4f4; padding:6px 8px; white-space:pre-wrap; margin:4px 0 8px; }
.ln small { color:#555; }
tr.grp td { background:#e9efe4; font-weight:600; }
tr.val td { background:#fbfaf3; }
.rel { border:1px solid #d9cfa6; background:#fffdf3; padding:2px 6px; margin-top:3px; font-size:8.6pt; }
"""

def il(s):
    s = html.escape(s); p = s.split('`')
    s = ''.join(f'<code>{x}</code>' if i % 2 else x for i, x in enumerate(p))
    return re.sub(r'\*\*(.+?)\*\*', r'<b>\1</b>', s)
def ul(items): return '<ul>' + ''.join(f'<li>{il(x)}</li>' for x in items) + '</ul>'
def table(head, rows, raw=False, nw=0):
    # nw: 줄바꿈하지 않을 앞쪽 열 개수
    st = lambda i: ' style="white-space:nowrap"' if i < nw else ''
    h = '<table><tr>' + ''.join(f'<th{st(i)}>{il(x)}</th>' for i, x in enumerate(head)) + '</tr>'
    for r in rows:
        h += '<tr>' + ''.join(f'<td{st(i)}>{x if raw else il(x)}</td>' for i, x in enumerate(r)) + '</tr>'
    return h + '</table>'
def ln(ko, en): return f'<span class="ln">{il(ko)} <small>({il(en)})</small></span>'

TITLES = ['시스템 컬럼', '테이블명·컬럼명 표기 (물리명, 논리명)', '컬럼 설명', '속성값과 관련 테이블', '테이블 최소화',
          '산출물 형식', '도메인별 진행 방식', '정렬 (관련 그룹, 중요도 순)']

h = '<h1>DB 설계 지시 규칙 (1~8)</h1>'
h += ('<div class="meta">자체 브랜드 패션 온라인몰 DB 설계 · MySQL 8.4 LTS (2026-12-03 Oracle 21c XE에서 전환, MY-1~MY-14) / Spring Boot + Flyway (JPA 사용 안 함) · '
      '2026-12-25 기준 (선행 결정, 도메인별 컬럼 검토, 법률 검토, 공통 명명 정책과 도메인별 이름 NS-1~NS-116)</div>')
h += '<h2>제목</h2><ol>' + ''.join(f'<li>{il(t)}</li>' for t in TITLES) + '</ol>'

h += '<div class="box"><b class="t">2026-12-25 변경 사항 (이미 정한 결정에 맞춰 문장을 고침, 새 결정 없음)</b>' + ul([
  '규칙 1: 행위자 "식별자"를 "식별 값"으로 (NS-93). 회원 ID만이 아니라 작업 이름·업체 코드·주문번호도 들어가기 때문이다. 가입 때 수정 칸 3개는 NULL임을 적음 (NS-94). 빠져 있던 예외 2개를 넣음: 비회원 주문 조회 실패 횟수 (주문 OC-85 A), 탈퇴한 회원의 AI 기록 (구현 IM-1026).',
  '규칙 2: 논리명을 "최대한 자세히"에서 "핵심 뜻만 간결하게"로 바꾼 것을 반영 (NS-58, 2026-12-21). 자세한 내용은 설명 칸에 적는다. 표기 예시도 지금 이름으로 고침. 허용 약어 `AI` (NS-116), AI 비용만 달러로 적는 예외 (AI-88 A).',
  '규칙 4: 공통코드 이름을 바꿀 수 있는 때 (CM-57), 정책 키 이름 (NS-107), 값 행 펼치기를 6개 도메인 정의서에서 마친 것을 적음. 컬러·사이즈가 담긴 곳을 실제와 맞춤.',
  '규칙 5: 범용 테이블이 대상을 가리키는 방법이 "대상별 FK 컬럼"에서 "테이블 이름 + 행 번호"로 바뀐 것을 반영 (시스템 SY-1 B, 2026-12-05).',
  '규칙 6: 정의서 엑셀, 차수 칸, 기존 문서를 함께 고치는 규칙 (2026-12-24 사용자 지시)을 더함.',
  '규칙 7: 질문마다 "무엇을 정하나"와 예시, 구현 단계의 질문 범위를 더함.',
  '규칙 8: 회원 도메인은 2026-11-30에 중요도 순으로 다시 정렬했고 (C-122 A) 아래 예시도 그 순서인데 "변경 전 기준"이라고 적혀 있던 것을 고침. 주문 법정 절차 그룹의 예외 (OC-125 B)를 넣음.']) + '</div>'
h += '<div class="box"><b class="t">2026-12-20~24 변경 사항</b>' + ul([
  '규칙 2: 공통 명명 정책(NS-1~NS-26)을 정하고, 도메인마다 확정한 이름(NS-27~NS-115)을 2026-12-21에 1차 테이블에 반영함. 분류어 23 → 24개. 기준은 아래 2번의 "이름을 짓는 기준"에 있다.',
  '규칙 2: 이 문서의 지난 변경 사항에 나오는 `PAY_PAYMENT_CANCEL_DETAIL`은 지금 `PAY_PAYMENT_REFUND_DETAIL`, `PAYMENT_CANCEL_ID`는 `PAYMENT_REFUND_ID`다. 지난 기록은 당시 이름 그대로 둔다.',
  '예시 고침: 규칙 2의 `COMMENT` 예를 MySQL 문법으로, 규칙 3의 예를 실제로 있는 컬럼과 작업 이름으로, `COMMENT` 한도를 1,024자로.']) + '</div>'
h += '<div class="box"><b class="t">2026-12-19 변경 사항</b>' + ul([
  '규칙 5: 예외 목록에 빠져 있던 회원 주문 상세 `ORD_MEMBER_ORDER_DETAIL`·비회원 주문 상세 `ORD_GUEST_ORDER_DETAIL`(OC-228 C), 주문 상품 상세 `ORD_ORDER_ITEM_DETAIL`(OC-231 A)을 넣음 (CLAUDE.md 규칙 5와 맞춤).']) + '</div>'
h += '<div class="box"><b class="t">2026-12-12 변경 사항</b>' + ul([
  '규칙 5: 예외에 협력사 상세 `SCM_SUPPLIER` 추가 (외부 업체 `SYS_EXTERNAL_VENDOR`와 1:1, `EXTERNAL_VENDOR_ID` 공유 PK, 업체 식별·연락·계약은 외부 업체 행에 두고 생산에만 쓰는 칸을 뗌, 생산·소싱 WC-202 A, 2차).']) + '</div>'
h += '<div class="box"><b class="t">2026-12-06 변경 사항</b>' + ul([
  '규칙 5: 예외에 클레임 정산 상세 `CLM_CLAIM_SETTLEMENT` 추가 (클레임과 1:1, `CLAIM_ID` 공유 PK, 환불이 있는 유형만 행, 금액 계산·환급 기한·지연배상·환불 계좌를 클레임 헤더에서 뗌, 클레임 컬럼 검토 CL-41 A, 2차). 1:1 조건은 애플리케이션 검사 + 매일 검증 배치 (CL-39 A).']) + '</div>'
h += '<div class="box"><b class="t">2026-12-05 변경 사항</b>' + ul([
  '규칙 5: 예외에 상품 스타일 판매 상세 `PRD_STYLE_SALE_DETAIL` 추가 (스타일과 1:1, `STYLE_ID` 공유 PK, 스타일 업무 컬럼 65개에서 구매 조건·혜택 제외, 청약철회 제한, 배송, 판매·고객 반응 캐시 24개를 떼어 냄, 상품 컬럼 검토 PC-294 A~PC-297 A).']) + '</div>'
h += '<div class="box"><b class="t">2026-12-03 변경 사항</b>' + ul([
  '규칙 5: "코드 대신 테이블로 나눈 사례" 줄을 새로 둠. 배송 회수 테이블 8개 `DLV_PICKUP_*` (출고와 같은 모양의 행을 출고·회수 구분 코드 대신 회수 전용 테이블로 나눔, 배송 컬럼 검토 DC-84 재확인 B~DC-90 A, DC-96 C).',
  'DB를 Oracle 21c XE에서 MySQL 8.4 LTS로 바꿈 (DB 전환 결정 전제-1·2, MY-1~MY-14, `docs/pdf/결정/DB전환결정/`). 규칙 1 시스템 컬럼 타입: `VARCHAR(20)`·`VARCHAR(100)`·`DATETIME(6)` 기본값 `CURRENT_TIMESTAMP(6)`, 회원 가입 행위자는 `LAST_INSERT_ID()`, DB 배치는 Event Scheduler + 저장 프로시저. 규칙 2 이름 길이 64자(약어 사전), 예시 타입, `COMMENT` 한도 1,024자. 규칙 4 `SYS_CODE` PK `AUTO_INCREMENT`, NULL 비교 CHECK 문장.']) + '</div>'
h += '<div class="box"><b class="t">2026-12-02 변경 사항</b>' + ul([
  '규칙 4: 같은 이름 코드 컬럼과 값 목록을 재사용하는 컬럼도 참조 행으로 접지 않고 값 행을 펼친다 (결제 컬럼 검토 PYC-137 B, 2026-11-26 PYC-86 A·PYC-51 A의 접기를 되돌림). 결제 정의서부터 적용했고, 접어 둔 회원·배송·재고 정의서는 다시 볼 때 펼친다.',
  '규칙 5: 예외에 결제 처리 정보 `PAY_PAYMENT_PROCESSING` 추가 (결제와 1:1, `PAYMENT_ID` 공유 PK, 결제 테이블 업무 컬럼 67개를 다시 나눔, 결제 컬럼 검토 PYC-109 B·PYC-112 B). 테이블 간 조건은 PYC-89 A와 같은 방식.',
  '규칙 5: 예외에 결제 취소 상세 `PAY_PAYMENT_CANCEL_DETAIL` 추가 (결제 취소와 1:1, `PAYMENT_CANCEL_ID` 공유 PK, 결제 취소 업무 컬럼 53개를 나눔, 결제 컬럼 검토 PYC-122 A·PYC-126 A). 테이블 간 조건은 PYC-89 A와 같은 방식 (PYC-125 A).',
  '규칙 5: 예외에 회원 상세 `MBR_MEMBER_DETAIL` 추가 (회원과 1:1, `MEMBER_ID` 공유 PK, 회원 테이블 업무 컬럼 58개에서 연락처·프로필·로그인 기록을 나눔, 컬럼 검토 C-188 B·C-191 A). 탈퇴 회원에게 상세 행이 없다는 조건은 애플리케이션 검사 + 매일 검증 배치 (C-190 A).',
  '규칙 5: 회원 동의 현재 상태 `MBR_CONSENT`와 동의 이력 `MBR_CONSENT_HIST`를 `MBR_CONSENT` 하나로 합침 (변경마다 1행, 회원 × 항목의 현재 행만 `CURRENT_YN` = Y, 현재 행 함수 기반 UK, 컬럼 검토 C-198 A·C-199 A). 규칙 5 예시 문장을 고침.',
  '규칙 5: 회원 리프레시 토큰 `MBR_REFRESH_TOKEN`과 로그인 기기 `MBR_DEVICE`를 `MBR_DEVICE_SESSION` 하나로 합침 (행 유형 기기·토큰, 토큰 행은 같은 테이블의 같은 회원 기기 행을 자기 참조 복합 FK로 가리킴, 컬럼 검토 C-205 A·C-207 A).']) + '</div>'
h += '<div class="box"><b class="t">2026-12-01 변경 사항</b>' + ul([
  '규칙 5: 예외에 주문 상세 `ORD_ORDER_DETAIL`, 주문 부가 정보 `ORD_ORDER_SUPPLEMENT` 추가 (주문과 1:1, `ORDER_ID` 공유 PK, 주문 테이블 컬럼 100개 넘음을 나눔, 주문 컬럼 검토 OC-129 A·OC-130 B). 테이블 간 조건은 애플리케이션 검사 + 매일 검증 배치 (OC-131 A).',
  '규칙 5: 예외에 결제 수단 상세 `PAY_PAYMENT_METHOD_DETAIL`, 결제 부가 정보 `PAY_PAYMENT_SUPPLEMENT` 추가 (결제와 1:1, `PAYMENT_ID` 공유 PK, 결제 테이블 업무 컬럼 122개를 나눔, 결제 컬럼 검토 PYC-87 B·PYC-93 A). 테이블 간 조건은 주문과 같은 방식 (PYC-89 A).']) + '</div>'
h += '<div class="box"><b class="t">2026-11-30 변경 사항</b>' + ul([
  '규칙 5: 예외에 회원 자격·실적 `MBR_MEMBER_ELIGIBILITY`, 회원 개인 설정 `MBR_MEMBER_SETTING` 추가 (회원과 1:1, `MEMBER_ID` 공유 PK, 회원 테이블 업무 컬럼 114개를 나눔, 컬럼 검토 C-168 C).',
  '규칙 5: 예외에 상품 스타일 상세 콘텐츠 `PRD_STYLE_CONTENT` 추가 (스타일과 1:1, `STYLE_ID` 공유 PK, 스타일 업무 컬럼 88개에서 고시·속성·상세 문구를 떼어 냄, 상품 컬럼 검토 PC-93 A).']) + '</div>'
h += '<div class="box"><b class="t">2026-11-26 변경 사항</b>' + ul([
  '규칙 4: NULL 허용 컬럼을 비교하는 CHECK는 NULL일 때 막는지 통과시키는지 적는다 (결제 컬럼 검토 PYC-80 A). 모든 도메인에 적용한다. 회원·상품·주문 CHECK는 다시 볼 때 점검한다.',
  '규칙 4: 같은 이름의 코드 컬럼이 다른 테이블에 다시 나오면 두 번째부터 값 행을 펼치지 않고 참조 행(↺)으로 처음 나온 곳을 가리킨다 (결제 컬럼 검토 PYC-86 A). 결제 정의서부터 적용했고, 회원·상품·주문 정의서는 다시 볼 때 바꾼다.']) + '</div>'
h += '<div class="box"><b class="t">2026-11-25 변경 사항</b>' + ul([
  '규칙 8: 8-C를 B(그룹 순서는 업무 흐름)에서 A(그룹도 중요도 순)로 변경하고, 합칠 수 있는 그룹은 합친다 (주문 컬럼 검토 OC-57 A, OC-58 A). 모든 도메인에 적용한다. 회원·상품 도메인은 아직 업무 흐름 순서이고, 다시 볼 때 확인 사항으로 남겼다.']) + '</div>'
h += '<div class="box"><b class="t">2026-11-23 변경 사항</b>' + ul([
  '규칙 5: 예외에 가입 유입 경로 테이블 `MBR_JOIN_ATTRIBUTION` 추가 (회원과 1:1, 컬럼 검토 C-20).']) + '</div>'
h += '<div class="box"><b class="t">2026-11-22 변경 사항</b>' + ul([
  '규칙 2: 정의서의 한글·영문 논리명을 "논리명" 한 칸으로 합쳐 `한글 논리명 (영문 논리명)`으로 표기. 예시 물리명을 네이밍 규칙(풀 영단어)에 맞춤 (`DISCOUNT_ALLOC_AMT` → `DISCOUNT_ALLOCATION_AMT`).',
  '규칙 4: 코드 컬럼에는 코드 문자열(`CODE_CD`)을 저장하고 `SYS_CODE`는 대리 PK `CODE_ID` + UK를 둔다. 정의서에는 값 목록을 코드 컬럼 바로 아래에 두고, 값마다 `CODE_ID`와 "관련 정보"를 적는다.',
  '규칙 6: 정의서 검토 방식 (확정 칸 ☑, 메모 칸) 추가.',
  '규칙 8: 8-C "업무 흐름"을 이용 흐름으로도 해석 (법률 L9 후속). 동의 컬럼을 `MBR_CONSENT`로 옮겨 회원 테이블에는 동의 그룹이 없다 (L9 후속 3). 그룹 표기 방식과 정렬 예시를 현재 회원 도메인 기준으로 갱신.',
  '용어: "묶음" 대신 "그룹"으로 쓴다.']) + '</div>'
h += '<div class="box"><b class="t">2026-11-21 변경 사항</b>' + ul([
  '규칙 1: 시스템 컬럼 4개 → 6개 (행위자 유형 컬럼 분리, 선행 결정 8-1).',
  '규칙 4: JPA 관련 내용 삭제 (JPA 사용 안 함).',
  '규칙 5: 범용 테이블 구성 변경 (선행 결정 6번), 외부 업체 마스터 예외 추가 (13-6).',
  '규칙 7: 선택지는 기호 A/B/C만 붙여 제시 (가/나는 쓰지 않음).',
  '규칙 8 추가: 테이블·컬럼을 관련 있는 것끼리 묶고 중요도 순으로 정렬 (적용 방식 8-A~8-D 사용자 선택).']) + '</div>'

h += '<h2>상세</h2>'
# 1
h += '<h3>1. 시스템 컬럼</h3><p>모든 테이블 끝에 아래 6개 컬럼을 이 순서로 넣습니다. 원장, 상태 이력, 로그 테이블도 예외가 없습니다.</p>'
h += table(['컬럼', '타입', '제약', '값'], [
  ['`CREATED_BY_TYPE_CD`', '`VARCHAR(20)`', 'NOT NULL + CHECK', '행위자 유형: `MEMBER`, `ADMIN`, `SYSTEM`, `BATCH`, `EXTERNAL`, `GUEST`'],
  ['`CREATED_BY`', '`VARCHAR(100)`', 'NOT NULL', '생성 행위자 식별 값: 회원·관리자 ID, 처리 이름, 배치 작업 코드, 업체 코드, 비회원 주문번호'],
  ['`CREATED_AT`', '`DATETIME(6)`', '`DEFAULT CURRENT_TIMESTAMP(6) NOT NULL`', '생성 시각'],
  ['`UPDATED_BY_TYPE_CD`', '`VARCHAR(20)`', 'NULL 허용 + CHECK', '수정 행위자 유형. 수정 전에는 NULL'],
  ['`UPDATED_BY`', '`VARCHAR(100)`', 'NULL 허용', '최종 수정 행위자 식별 값. 수정 전에는 NULL'],
  ['`UPDATED_AT`', '`DATETIME(6)`', 'NULL 허용', '수정 시각. 수정 전에는 NULL']])
h += ul(['논리 삭제 테이블은 `DELETED_BY_TYPE_CD`, `DELETED_BY`, `DELETED_AT`을 추가합니다.',
         '회원 가입은 INSERT 직후 같은 트랜잭션에서 `LAST_INSERT_ID()`(새 `MEMBER_ID`)로 본인 ID를 기록합니다 (DB 전환 MY-1 A). 회원 번호는 INSERT가 끝나야 생기므로 먼저 임시 값을 넣고 바꿉니다. 이때도 수정 칸 3개(`UPDATED_*`)는 NULL로 둡니다 (NS-94, MY-1 반영 요약에 `UPDATED_BY`도 채운다고 적은 것은 문서 오류). 관리자 대리 작업은 실제 작업자를 기록합니다.',
         '값은 애플리케이션 공통 코드가 채웁니다. DB 이벤트 배치(MySQL Event Scheduler)는 저장 프로시저에서 직접 채웁니다 (MY-12 A).',
         '업무상 다른 행위자를 따로 남겨야 하면 같은 형식(유형 + 식별자)의 업무 컬럼을 둡니다. 예: 제재 조기 해제자 `RELEASED_BY_TYPE_CD`, `RELEASED_BY` (컬럼 검토 C-6).',
         '[2026-12-20] "식별자"가 아니라 "식별 값"이라고 부릅니다 (NS-93). 회원 ID처럼 번호만이 아니라 배치 작업 코드나 비회원 주문번호 같은 글자도 들어가기 때문입니다.',
         '**예외 1:** 비회원 주문 조회 실패 횟수, 마지막 실패 일시, 잠금 해제 일시를 갱신할 때는 `UPDATED_*`와 행 버전을 바꾸지 않습니다 (주문 OC-85 A). 실패 기록은 업무 수정이 아니라 보안 카운터입니다. 바꾸면 누가 틀린 비밀번호를 넣을 때마다 관리자의 수정이 충돌로 실패하고 마지막 실제 수정 기록이 덮입니다.',
         '**예외 2:** 회원 탈퇴가 확정되면 AI 기록 테이블 4개(`SYS_AI_CONVERSATION`, `SYS_AI_RUN`, `SYS_AI_MODEL_CALL`, `SYS_AI_TOOL_CALL`)의 `CREATED_BY`·`UPDATED_BY`에 있던 그 회원 번호를 고정 글자 `WITHDRAWN`으로 바꿉니다 (구현 IM-1026). 이때 `UPDATED_AT`은 바꾸지 않습니다. 시각을 맞춰 보면 누가 탈퇴했는지 다시 이어지기 때문입니다. 여러 회원이 같은 값을 가지므로 이 값으로 회원 수를 세지 않습니다.'])
# 2
h += '<h3>2. 테이블명·컬럼명 표기</h3>' + ul([
  '테이블과 컬럼 모두 물리명(영문), 한글 논리명, 영문 논리명을 함께 적습니다.',
  '논리명은 핵심 뜻만 간결하게 씁니다. 대리 PK·FK는 "ID", 업무 번호는 "번호"로 쓰고, 반복되는 수식어는 빼되 업무 대상을 가르는 말은 남깁니다. 고유한지, NULL이 무슨 뜻인지, 어떻게 계산하는지는 설명 칸에 적습니다. [2026-12-21 변경, NS-58]',
  '(변경 전, 2026-11-21) "논리명은 줄여 쓰지 않습니다. 무엇을, 어떤 기준으로, 어떤 단위로 담는지까지 알 수 있게 최대한 자세히 씁니다." 1차 컬럼의 논리명을 전수로 보니 "고유 식별 번호"처럼 되풀이되는 말과 구현 설명이 이름에 섞여 있었습니다. 그래서 이름은 짧게, 자세한 내용은 설명으로 나눴습니다. 1차 컬럼은 이 기준으로 고쳤고, 2차 이후 테이블에는 옛 표기가 남아 있을 수 있습니다.',
  '물리명은 공통 결정의 네이밍 규칙(접두어 10개(2026-12-06 도메인 통합 DG-1~DG-8로 19개에서 줄임: 6개 도메인 + 묶음 4개 `SYS`·`PRM`·`CLM`·`SCM`), 분류어 24개, 본체는 풀 영단어, 64자 이내. 넘는 제약·인덱스 이름은 약어 사전으로 줄임, DB 전환 MY-6 A)을 따릅니다.',
  '[2026-11-22] 정의서에서는 "논리명" 한 칸에 `한글 논리명 (영문 논리명)`으로 적습니다. 한 줄에 들어가면 한 줄로, 넘치면 영문을 한글 아래 줄에 괄호로 둡니다.'])
h += '<h4>이름을 짓는 기준 [2026-12-20, NS-1~NS-26]</h4>' + '<p>새 이름은 이 기준으로 짓습니다. 전체 규칙과 표준 단어는 <code>docs/db/00_conventions.md</code> 3장, 용어는 DB 용어집 "명명 표준"에 있습니다.</p>'
h += table(['정한 것', '이렇게 쓴다'], [
  ['행위를 한 관리자, 담당 관리자', '`{과거분사}_BY_ADMIN_USER_ID` (`APPROVED_BY_ADMIN_USER_ID`), 담당은 역할 명사 `RESPONSIBLE_ADMIN_USER_ID`'],
  ['확정과 확인', '확정 `CONFIRM`, 맞는지 확인 `VERIFY`'],
  ['반품과 택배 반송', '고객 반품 `RETURN`, 배달하지 못해 돌아온 택배 `COURIER_RETURN`'],
  ['취소와 환불', '거래의 효력을 없앰 `CANCEL`, 돈을 돌려줌 `REFUND`, 적립금 등을 되살림 `RESTORE`'],
  ['택배사, 배송', '`COURIER`. 출고는 `SHIPMENT`, 고객 배송은 `DELIVERY`. `SHIPPING`은 쓰지 않음'],
  ['기한', '이행 기한 `DUE`, 절차의 최종 마감 `DEADLINE`'],
  ['코드와 외부 값', '우리 코드 `_CD`, 외부가 준 원래 값 `_RAW_VAL`'],
  ['설명과 적은 내용', '그 행의 풀이 `_DESC`, 사람이 적은 사유·메모·본문 `_CN`'],
  ['퍼센트와 비율', '30이 30%면 `_RT`, 0~1이면 `_RATIO_VAL`'],
  ['번호와 순번', '업무 번호 `_NO`, 우리가 매기는 차수 `_SN`'],
  ['측정값', '단위를 적음: `{단위}_VAL` (`WEIGHT_GRAM_VAL`, `FILE_SIZE_BYTE_VAL`)'],
  ['기간과 실제 시각', '정해 둔 기간 `START`·`END`, 실제로 시작·끝난 시각 `STARTED`·`ENDED`, 권한·인증의 효력 기간 `VALID_FROM`·`VALID_TO`'],
  ['값의 시점', '한 번의 변경 전후 `BEFORE`·`AFTER`, 바로 앞 행이나 값 `PREVIOUS`, 처음 정한 값 `INITIAL`, 최근 n일 `RECENT`'],
  ['사본', '원본 이름을 그대로 쓰고 논리명에 "주문 당시"처럼 적음. 같은 테이블에 현재 값과 과거 값이 함께 있을 때만 `SNAPSHOT_`'],
  ['여러 종류의 행을 담는 테이블', '한 종류의 행만 쓰는 컬럼에는 그 종류 이름을 붙임 (`REFRESH_TOKEN_ISSUED_AT`, NS-49)'],
  ['따로 저장한 계산 값', '물리명에는 표시하지 않고 논리명 끝에 "(캐시)" (NS-111)'],
  ['감사 컬럼', '`_BY`는 `CREATED_BY`, `UPDATED_BY`, `DELETED_BY`에만'],
  ['약어', '본체는 풀 영단어. 허용 목록에 있는 약어만 (`SKU`, `PG`, `ADMIN`, `HIST` 등). 2026-12-24에 `AI`를 더함 (NS-116)'],
  ['금액의 통화', '`_AMT`는 원화 `DECIMAL(15,0)`, 생산·소싱의 외화는 `DECIMAL(18,4)` + 통화 + 환율. AI 비용만 달러 `DECIMAL(12,6)` + 통화, 환율 없음 (AI-88 A)']])
h += '<h4>이 기준으로 이름이 바뀐 1차 테이블 12개 (2026-12-21 반영)</h4>' + table(['전', '지금', '결정'], [
  ['`SYS_ADMIN_PERMISSION_CHANGE_HIST`', '`SYS_ADMIN_ACCESS_RIGHT_CHANGE_HIST`', 'NS-43'],
  ['`SYS_RESERVED_KEY`', '`SYS_RETIRED_KEY`', 'NS-43'],
  ['`SCM_LOCATION`', '`SCM_WAREHOUSE_LOCATION`', 'NS-46'],
  ['`MBR_EXTERNAL_AUTHENTICATION_LOG`', '`MBR_EXTERNAL_IDENTITY_LOG`', 'NS-28'],
  ['`PRD_PRICE_END_CHANGE`', '`PRD_PRICE_APPLY_END_CHANGE`', 'NS-30'],
  ['`PRD_DISPLAY_CONTENT_HIST`', '`PRD_STYLE_DISPLAY_CONTENT_HIST`', 'NS-30'],
  ['`PRD_SALES_DAILY_STAT`', '`PRD_SKU_SALES_DAILY_STAT`', 'NS-30'],
  ['`PAY_PAYMENT_CANCEL`', '`PAY_PAYMENT_REFUND`', 'NS-33'],
  ['`PAY_PAYMENT_CANCEL_DETAIL`', '`PAY_PAYMENT_REFUND_DETAIL`', 'NS-33'],
  ['`DLV_WAYBILL`', '`DLV_SHIPMENT_WAYBILL`', 'NS-38'],
  ['`DLV_WAYBILL_ITEM`', '`DLV_SHIPMENT_WAYBILL_ITEM`', 'NS-38'],
  ['`DLV_STATUS_HIST`', '`DLV_SHIPMENT_STATUS_HIST`', 'NS-38']])
h += '<h4>테이블 표기 예시</h4>' + table(['물리명', '논리명'], [
  ['<code>ORD_ORDER_ITEM_STATUS_HIST</code>', ln('주문 상품 상태 이력', 'Order Item Status History')]], raw=True)
h += '<h4>컬럼 표기 예시</h4>' + table(['물리명', '논리명', '타입', '제약'], [
  ['<code>ORDER_ITEM_STATUS_HIST_ID</code>', ln('주문 상품 상태 이력 ID', 'Order Item Status History Unique Identifier'), '<code>BIGINT</code>', 'PK'],
  ['<code>STATUS_CHANGED_AT</code>', ln('상태 변경 업무 발생 일시', 'Status Change Business Occurred At'), '<code>DATETIME(6)</code>', 'NOT NULL'],
  ['<code>CREATED_BY_TYPE_CD</code>', ln('생성 행위자 유형 코드', 'Created By Actor Type Code'), '<code>VARCHAR(20)</code>', 'NOT NULL, CHECK']], raw=True)
h += '<p><b>DDL 반영 방식</b>: <code>COMMENT</code>에 <code>한글 논리명 | 영문 논리명 | 설명</code> 형식으로 넣습니다 (정의서 표기와 달리 구분자로 나눕니다). MySQL <code>COMMENT</code>는 컬럼 1,024자, 테이블 2,048자까지이고, 넘으면 설명을 첫 문장 + "(정의서 참조)"로 줄입니다 (DB 전환 MY-13 A).</p>'
h += ('<pre>CREATE TABLE ORD_ORDER_ITEM_STATUS_HIST (\n'
      '  STATUS_CHANGED_AT DATETIME(6) NOT NULL COMMENT \'상태 변경 업무 발생 일시 | Status Change Business Occurred At | 설명...\',\n  ...\n'
      ') COMMENT=\'주문 상품 상태 이력 | Order Item Status History | 주문 상품 상태가 바뀔 때마다 1행...\';</pre>')
# 3
h += '<h3>3. 컬럼 설명</h3><p>컬럼마다 논리명과 별도로 설명을 한글로 씁니다. 논리명은 "무엇인지", 설명은 "어떻게 쓰는지"를 적습니다. 해당하는 항목을 아래 순서로 씁니다.</p>'
h += table(['항목', '내용'], [['업무 의미', '언제, 왜 채워지는 값인지'], ['값 규칙', '형식, 범위, 단위, NULL이 허용되는 경우'],
  ['코드값', '들어갈 수 있는 값과 각 값의 뜻'], ['계산식', '다른 컬럼에서 계산되는 값이면 그 식'],
  ['연관', '어느 테이블의 무엇을 참조하는지, 언제 변경되는지'], ['근거', '결정 번호 (예: 28-6, 선행 결정 8, 법률 L7-3)'], ['예시', '실제 값 예시']])
h += '<h4>설명 예시</h4>' + table(['물리명', '설명'], [
  ['`ORDER_ITEM_STATUS_CD`', '주문 상품 1건의 현재 처리 상태. 부분 취소·반품·교환을 상품 단위로 관리하려고 주문 헤더 상태와 따로 둔다. 값 목록은 `SYS_CODE`에 두고 CHECK로 제한한다. 상태가 바뀔 때마다 주문 상품 상태 이력에 남긴다.'],
  ['`ITEM_GRADE_DISCOUNT_AMT`', '회원 등급 할인 가운데 이 주문 상품에 배분한 금액. 할인 출처(쿠폰, 적립금, 등급 할인 등)마다 칸이 하나씩 있고, 부분 반품 때 돌려줄 금액을 계산하는 기준이 된다. 예: 15000'],
  ['`CREATED_BY_TYPE_CD` / `CREATED_BY`', '행을 처음 INSERT한 주체의 유형과 식별 값. 예: `MEMBER` / `1048576`, `BATCH` / `MBR_PII_PURGE`, `EXTERNAL` / PG 업체 코드']])
h += ul(['설명이 길어 `COMMENT` 1,024자를 넘는 컬럼은 코드값 목록을 공통코드나 정의서 참조로 바꿔 줄입니다.'])
# 4
h += '<h3>4. 속성값과 관련 테이블</h3><p>정해진 값 중 하나를 고르는 컬럼(상태, 유형, 사유, 컬러, 소재 등)은 들어갈 수 있는 값을 정의서에 함께 적고, 그 값을 담는 테이블을 둡니다.</p>'
h += table(['코드', '한글명', '영문명', '설명', '정렬'], [['`MEMBER`', '회원', 'Member', '로그인한 회원 본인', '1'], ['`ADMIN`', '관리자', 'Administrator', '내부 관리자 (대리 작업 포함)', '2']])
h += '<h4>값을 담는 위치</h4>' + table(['구분', '저장 위치', '예시'], [
  ['단순 코드와 작은 마스터', '`SYS_CODE_GROUP` / `SYS_CODE`. 값마다 붙는 추가 정보는 `ATTR1`~`ATTR5`', '주문 상태, 결제 수단, 회원 상태, 행위자 유형, 판매 채널, OS, 업체 종류, 개인정보 보유 사유, 사이즈(체계마다 그룹 하나), 소재, 통화, 은행, 통신사'],
  ['FK로 참조해야 하는 업무 마스터', '전용 마스터 테이블', '회원 등급, 관리 분류, 브랜드, 시즌, 컬러(HEX 포함), 창고, 외부 업체(13-6), 생산 협력사(4차)']])
h += '<h4>코드 저장 방식 [2026-11-22]</h4>' + table(['구분', '방식'], [
  ['업무 테이블의 코드 컬럼', '코드 문자열(`CODE_CD`)을 그대로 저장한다 (예: `MEMBER_STATUS_CD` = `ACTIVE`). `SYS_CODE`로 FK는 걸지 않는다.'],
  ['`SYS_CODE`', '대리 PK `CODE_ID` (`AUTO_INCREMENT`, 선행 결정 1·DB 전환 MY-1 A) + UK (`CODE_GROUP_ID`, `CODE_CD`). `CODE_ID`는 코드 행 관리용이며 업무 테이블은 참조하지 않는다.'],
  ['로직이 걸린 코드', '상태처럼 로직이 걸린 코드는 CHECK 제약으로 값을 제한하고, 운영자가 임의로 값을 추가하지 못하게 한다. 공통코드 값도 Flyway로 함께 배포해 CHECK 값과 어긋나지 않게 한다.'],
  ['코드 이름 바꾸기 [2026-12-20]', '정식 배포 전의 명명 표준화에서만 그룹 코드와 코드 값의 글자를 바꿀 수 있다. 그룹 ID와 `CODE_ID`는 그대로 둔다. 배포한 뒤에는 이미 저장된 값과 어긋나므로 바꾸거나 다시 쓰지 않는다 (공통코드 CM-57)'],
  ['정책 키', '기준값(보관 기간, 횟수 등)은 정책 그룹에 둔다. 키 이름에 `_AMT` 같은 컬럼 분류어를 붙이지 않고, 단위는 단위 칸(`ATTR2`)에 둔다 (NS-107)']])
h += '<h4>CHECK 문장의 NULL 처리 [2026-11-26]</h4>' + ul([
  'CHECK는 조건 결과가 UNKNOWN이면 통과합니다(MySQL도 Oracle과 같음). 비교하는 컬럼이 NULL이면 결과가 UNKNOWN입니다.',
  'NULL 허용 컬럼을 `=`, `⇔`, `IN`으로 비교하는 CHECK는 NULL일 때 막는지 통과시키는지 문장에 적습니다. 예: "`MID_PURPOSE_CD` = `BILLING` ⇔ `PAYMENT_METHOD_CD` = `ONE_CLICK`. 수단이 NULL이면 `BILLING`일 수 없다", "사유 = `AMOUNT_MISMATCH` (사유 NULL 포함)".',
  '일괄 `NVL`(MySQL은 `IFNULL`·`COALESCE`)은 쓰지 않습니다. NULL을 통과시켜야 하는 CHECK의 뜻이 바뀌기 때문입니다 (결제 PYC-80 A). NULL일 때 막아야 하는 비교는 `컬럼 IS NOT NULL AND 비교`로 씁니다. 비교만 두면 NULL이 UNKNOWN으로 통과합니다 (재고 IC-283 재확인 A).'])
h += '<h4>정의서의 값 목록 표기 [2026-11-22]</h4>'
h += ('<table><tr><th>No</th><th>물리명 / 코드</th><th>논리명</th><th>설명</th><th>메모</th></tr>'
      '<tr><td class="n">1-3</td><td><code>MEMBER_STATUS_CD</code></td><td>' + ln('회원 계정 상태 코드', 'Member Account Status Code') + '</td><td>회원 상태. 값만 CHECK로 제한 (10-1, 10-3).</td><td></td></tr>'
      '<tr class="val"><td class="n">1-3-1</td><td>└ <code>ACTIVE</code></td><td>' + ln('정상', 'Active') + '</td><td>정상 이용 중.</td><td class="n">100321</td></tr>'
      '<tr class="val"><td class="n">1-3-6</td><td>└ <code>SUSPENDED</code></td><td>' + ln('정지', 'Suspended') + '</td><td>유효한 전체 정지 제재 행의 결과.<div class="rel">관련 정보: 정지 사유·기간 <code>MBR_SANCTION</code> (<code>ACCOUNT_SUSPENSION</code> 행), 조기 해제 일시·해제자</div></td><td class="n">100326</td></tr></table>')
h += ul(['값 목록은 문서 끝이 아니라 코드 컬럼 바로 아래에 └ 행(1-3-1, 1-3-2 …)으로 둡니다.',
         '메모 칸에는 공통코드 문서와 같은 `CODE_ID`를 적어 두 문서의 번호가 항상 같게 합니다. ID 값은 설계 단계의 가상 값입니다.',
         '값마다 "그 값일 때 함께 보는 컬럼"을 관련 정보 상자로 적습니다. 마땅한 정보가 없는 값은 상자를 두지 않습니다.',
         '[2026-11-26] 같은 이름의 코드 컬럼이 다른 테이블에 다시 나오면 두 번째부터는 값 행을 펼치지 않고, 컬럼 아래에 노란 참조 행(`n-n-↺`)을 두어 처음 나온 컬럼의 번호를 가리킵니다. 이름이 다른 컬럼이 값 목록을 재사용할 때도 같은 참조 행을 씁니다 (결제 PYC-51 A, PYC-86 A). [2026-12-02 변경] 결제 PYC-137 B로 접지 않고 다시 펼칩니다. 같은 값 목록을 쓰는 컬럼마다 값 행이 나오고, 재사용 컬럼은 설명에 원래 컬럼과 "값 목록 CK를 함께 고친다"를 적습니다. 회원(2026-12-03)·배송(2026-12-05)·재고(2026-12-02) 정의서도 펼쳤습니다. 접으면 문서는 짧아지지만, 그 컬럼에 어떤 값이 들어가는지 보려고 다른 쪽을 찾아가야 했습니다.'])
# 5
h += '<h3>5. 테이블 최소화</h3><p>테이블 수를 늘리기보다 관련 업무를 담은 컬럼을 늘리는 방향으로 설계합니다. 아래 경우에만 테이블을 따로 둡니다.</p>'
h += '<ol><li>한 행에 같은 종류의 데이터가 여러 개 달리는 경우 (1:N)</li><li>다대다 관계인 경우</li><li>거래나 원장이라 행이 계속 쌓이는 경우</li></ol>'
h += ul(['1:1 관계, 횟수가 정해진 정보, 작은 마스터는 컬럼이나 `SYS_CODE`로 흡수합니다.',
         '범용 테이블은 `SYS_STATUS_HIST`(대량 도메인 외 상태 이력), `SYS_PII_ARCHIVE`(개인정보 분리 보관), `SYS_RETIRED_KEY`(재사용 금지 값)만 둡니다. 대상은 원래 테이블 이름과 행 번호로 가리키고 FK는 걸지 않습니다. 대상 행이 있는지는 저장할 때 앱이 확인하고 매일 검증 배치가 다시 봅니다. [2026-12-05 변경, 시스템 SY-1 B]',
         '(변경 전, 선행 결정 6번) "대상별 FK 컬럼을 두고 정확히 하나만 채우도록 CHECK를 겁니다." DB가 대상을 지켜 주는 장점이 있지만, 이력을 남길 대상이 늘 때마다 컬럼, FK, CHECK를 고쳐야 했습니다. 지금은 대상 목록이 공통코드(`STATUS_HIST_TARGET`)라 값만 더하면 됩니다. 대신 없는 대상을 DB가 막지 못하므로 검사 두 번으로 메웁니다.',
         '파일·이미지, 감사 로그, 외부 연동 로그는 범용 통합 대신 도메인·용도별 테이블로 둡니다 (선행 결정 6번). 회원 도메인 안에서는 본인인증 로그와 소셜 로그인 로그의 성격이 같아 `MBR_EXTERNAL_IDENTITY_LOG` 하나로 합쳤습니다 (컬럼 검토 C-193 B).',
         '**예외:** 외부 업체 마스터 테이블 (13-6, 사용자 결정). 가입 유입 경로 `MBR_JOIN_ATTRIBUTION` (회원과 1:1, 가입 때 한 번 쓰고 분석에만 읽는 값, 2026-11-23 컬럼 검토 C-20). 회원 자격·실적 `MBR_MEMBER_ELIGIBILITY`·회원 개인 설정 `MBR_MEMBER_SETTING` (회원과 1:1, 고치는 주체별로 회원 테이블을 나눔, 2026-11-30 컬럼 검토 C-168 C). '
         '회원 상세 `MBR_MEMBER_DETAIL` (회원과 1:1, 연락처·프로필·로그인 기록, 2026-12-02 컬럼 검토 C-188 B). 상품 스타일 상세 콘텐츠 `PRD_STYLE_CONTENT` (스타일과 1:1, 2026-11-30 상품 컬럼 검토 PC-93 A). 상품 스타일 판매 상세 `PRD_STYLE_SALE_DETAIL` (스타일과 1:1, 2026-12-05 상품 컬럼 검토 PC-294 A, 판매 조건·판매 캐시). 주문 상세 `ORD_ORDER_DETAIL`·주문 부가 정보 `ORD_ORDER_SUPPLEMENT` (주문과 1:1, 2026-12-01 주문 컬럼 검토 OC-130 B). '
         '회원 주문 상세 `ORD_MEMBER_ORDER_DETAIL`·비회원 주문 상세 `ORD_GUEST_ORDER_DETAIL` (주문과 1:1, 주문의 `GUEST_ORDER_YN`으로 한쪽에만 행, 2026-12-01 주문 컬럼 검토 OC-228 C). 주문 상품 상세 `ORD_ORDER_ITEM_DETAIL` (주문 상품과 1:1, 2026-12-01 주문 컬럼 검토 OC-231 A). '
         '결제 수단 상세 `PAY_PAYMENT_METHOD_DETAIL`·결제 부가 정보 `PAY_PAYMENT_SUPPLEMENT` (결제와 1:1, 2026-12-01 결제 컬럼 검토 PYC-87 B), 결제 처리 정보 `PAY_PAYMENT_PROCESSING` (결제와 1:1, 2026-12-02 결제 컬럼 검토 PYC-109 B), 결제 취소 상세 `PAY_PAYMENT_REFUND_DETAIL` (결제 취소와 1:1, 2026-12-02 결제 컬럼 검토 PYC-122 A).'
         ' 클레임 정산 상세 `CLM_CLAIM_SETTLEMENT` (클레임과 1:1, 2026-12-06 클레임 컬럼 검토 CL-41 A).'
         ' 협력사 상세 `SCM_SUPPLIER` (외부 업체와 1:1, 2026-12-12 생산·소싱 WC-202 A).',
         '**코드 대신 테이블로 나눈 사례:** 배송 회수 테이블 8개 `DLV_PICKUP_REQUEST`, `DLV_PICKUP_REQUEST_ITEM`, `DLV_PICKUP`, `DLV_PICKUP_WAYBILL`, `DLV_PICKUP_WAYBILL_ITEM`, `DLV_PICKUP_TRACKING_EVENT`, `DLV_PICKUP_WAYBILL_ACCIDENT`, `DLV_PICKUP_STATUS_HIST` (모두 2차, 2026-12-03 배송 컬럼 검토 DC-96 C). '
         '출고와 같은 모양의 행을 출고·회수 구분 코드 대신 회수 전용 테이블로 나눴습니다 (DC-84 재확인 B~DC-90 A, 배송 결정 2-1 B 변경). 두 쪽 사이 조건(송장번호 중복 등)은 애플리케이션 검사 + 매일 검증 배치입니다 (DC-88 A).',
         '회원 × 항목처럼 반복되는 현재 상태는 1:N 테이블로 둡니다. 예: 회원 동의 `MBR_CONSENT` (회원 × 동의 항목, 법률 L9 후속 3). 2026-12-02부터 변경마다 1행을 쌓고 현재 행만 표시해 이력 테이블을 따로 두지 않습니다 (컬럼 검토 C-198 A).'])
# 6
h += '<h3>6. 산출물 형식</h3>' + table(['파일', '내용'], [
  ['mmd', '도메인별 Mermaid ERD 소스'], ['drawio', '전체 ERD. 도메인별 페이지로 나누고 직접 편집할 수 있게 만듦'],
  ['pdf', '테이블 정의서 (물리명, 논리명, 타입, 제약, 설명, 속성값)와 ERD 그림'],
  ['xlsx', '정의서 엑셀 (2026-12-02). 정의서와 같은 원본에서 만들어 함께 다시 만듦']])
h += ul(['문서 3종과 DDL(.sql)은 사용자가 작성을 지시할 때만 만듭니다. 계획 승인이나 규칙 전달은 작성 지시가 아닙니다.',
         '[2026-11-22] 정의서의 모든 행에는 확정 칸과 메모 칸이 있습니다. 사용자가 확정한 행은 확정 칸에 ☑로 표시합니다. 결정 항목이 아니었던 제안은 [제안] 표시를 달고, 확정 전에는 확정으로 취급하지 않습니다.',
         '확정 칸은 사용자가 컬럼 검토에서 직접 확정한 것만 체크합니다 (2026-11-28 사용자 지시). 결정 단계에서 고른 답을 확정 칸으로 옮기지 않고, 확정한 뒤 뜻이 바뀐 행은 체크를 뺍니다.',
         '정의서에는 차수 칸이 있습니다. 1차부터 4차까지 어느 단계에서 만드는지를 적습니다 (2026-11-28 1차 범위, 2026-12-13 2~4차 계획).'])
h += '<h4>기존 문서를 함께 고치기 [2026-12-24 사용자 지시]</h4>' + ul([
  '코드, DB, 정책, 화면, 보안, 시험, 이름 가운데 무엇을 바꾸든 그것을 설명하는 기존 문서도 같은 작업에서 고칩니다.',
  '새 문서를 만드는 것으로 대신하지 않습니다. 원본을 고치고 같은 이름의 PDF를 다시 만듭니다.',
  '확정된 설계, 실제 구현, 검증 완료, 승인 대기 초안을 구분해 적습니다. 승인받지 않은 설계는 확정 문서에 넣지 않습니다.',
  '결정 PDF는 당시 기록이라 본문을 고치지 않고, 바뀐 결정에는 변경 안내를 붙입니다.'])
# 7
h += '<h3>7. 도메인별 진행 방식</h3>' + ul([
  '사용자가 도메인을 하나 고르면 그 도메인만 다룹니다. 다른 도메인을 미리 진행하거나 여러 도메인을 묶지 않습니다.',
  '해당 도메인의 설계 패턴을 종류별로 모두 설명합니다 (방식, 장점, 단점, 적합한 상황).',
  '우리 사이트에 맞는 형식을 추천합니다. 추천은 참고용이고, 결정은 사용자가 합니다.',
  '결정이 필요한 부분은 기호 A/B/C가 붙은 선택지로 고르게 합니다. 선택지마다 방식·장점·단점과 추천 이유를 함께 보여 줍니다. 가/나 등 다른 기호는 섞지 않습니다. 패턴 검토 중에는 질문에만 답하고, 결정 단계는 사용자가 넘어가자고 할 때 시작합니다.',
  '질문마다 "무엇을 정하나"와 수량·상품명이 든 예시를 넣습니다. 길어지면 설명을 줄이지 않고 질문 그룹을 나눕니다 (2026-11-27 사용자 지시).',
  '새 도메인은 큰 틀의 축, 축마다 패턴 비교, 세부 항목 전체 목록 순서로 보이고, 선택지는 결정 단계에서만 냅니다 (2026-11-26 사용자 지시).',
  '설계 단계에서는 DB 쪽 결정만 묻습니다. 구현 단계(2026-12-05~)부터는 Java와 앱 계층의 선택도 질문합니다. 선택이 이미 정한 결정이나 규칙과 충돌하면 확정 전에 알립니다.'])
# 8
h += '<h3 style="page-break-before:always">8. 정렬 (2026-11-21 추가)</h3>' + ul(['**8-1.** 테이블과 컬럼은 관련 있는 것끼리 묶습니다.', '**8-2.** 중요도가 높은 것부터 낮은 것 순(강 → 약)으로 정렬합니다.'])
h += '<h4>적용 방식 (사용자 선택)</h4>' + table(['번호', '항목', '선택', '내용'], [
  ['8-A', '공통 컬럼 위치', 'A', '공통 컬럼은 규칙 1대로 항상 테이블 끝에 둡니다. 순서는 개인정보 보유 4개 → 시스템 6개 → 논리 삭제 3개. 규칙 8은 업무 컬럼에만 적용합니다.'],
  ['8-B', 'PK 위치', 'A', 'PK(복합 PK 포함)는 항상 첫 컬럼입니다. 규칙 8은 PK 다음부터 적용합니다.'],
  ['8-C', '그룹과 중요도의 관계', 'A', '그룹도 중요도 순으로 놓고, 그룹 안도 중요도 순입니다. 합칠 수 있는 그룹은 합칩니다. [2026-11-25 B에서 변경, 주문 컬럼 검토 OC-57·OC-58] (변경 전 B: 그룹 순서는 업무 흐름을 따르고, 중요도 순은 그룹 안에만 적용) 예외: 주문 도메인의 법정 절차 그룹(법정 확인·고지, 주문 상품 공급·배송)은 그룹 안을 시간 순으로 둡니다. 고지한 날과 기한은 일어난 순서로 읽어야 뜻이 통하기 때문입니다 (OC-125 B).'],
  ['8-D', '테이블 순서와 DDL 순서', 'A', '정의서·ERD는 규칙 8 순서를 따릅니다. DDL(Flyway) 생성 순서는 참조되는 테이블부터(FK 순서) 따로 정합니다.']], nw=3)
h += '<div class="box"><b class="t">8-C 변경 [2026-11-25]</b>' + ul([
  '적용 예 (`ORD_ORDER`, 그룹 18개 → 9개, 2026-12-01에 주문 상세 테이블로 나누기 전): 식별 → 상태·보류 → 주문자 → 금액·세금계산서 → 배송지 → 선물하기 → 법정 확인·고지 → 주문 당시 회원 스냅샷 → 목록 표시·행 버전.',
  '회원 도메인은 2026-11-30에 전체를 새 기준으로 다시 정렬했습니다 (C-122 A). 상품은 스타일 테이블들만 다시 정렬했고, 나머지는 그 테이블을 확정 검토할 때 보기로 했습니다 (PC-100 A).']) + '</div>'
h += '<div class="box"><b class="t">8-C 해석 보완 [2026-11-22, 변경 전 B 기준]</b>' + ul([
  '"업무 흐름"은 이용 흐름으로도 해석합니다. 가입 뒤에도 바뀌는 그룹은 가입 순서가 아니라 그 그룹으로 제어하는 기능 바로 앞에 둘 수 있습니다 (법률 L9 후속, 동의 그룹 위치).',
  '이후 동의 컬럼 25개를 `MBR_CONSENT`(회원 × 동의 항목 1행)로 옮겨, 회원 테이블에는 동의 그룹이 없습니다 (법률 L9 후속 3).',
  '그룹 구성과 순서는 도메인마다 사용자가 검토해 확정합니다.']) + '</div>'
h += '<h4>테이블 정렬 예시 (회원 도메인, 중요도 순 그룹, C-122 A)</h4>'
h += table(['그룹', '테이블 (그룹 안은 중요도 순)'], [[f'{i}. {g}', ', '.join(f'`{t}`' for t in ts)] for i, (g, ts) in enumerate(TABLE_GROUPS, 1)], nw=1)
la = COL_GROUPS['MBR_LOGIN_ACCOUNT']
rows = [[str(i), g + (' (PK 첫 컬럼)' if i == 1 else ''), ', '.join(f'`{c}`' for c in cs)] for i, (g, cs) in enumerate(la, 1)]
rows.append([str(len(la) + 1), '공통 컬럼 (끝 고정)', '시스템 6개 (`CREATED_BY_TYPE_CD` … `UPDATED_AT`)'])
h += '<h4>컬럼 정렬 예시 (<code>MBR_LOGIN_ACCOUNT</code>, 중요도 순, C-122 A)</h4>' + table(['순서', '그룹', '컬럼 (그룹 안은 중요도 순)'], rows, nw=2)
h += '<h4>정의서의 그룹 표기 [2026-11-22]</h4>' + ul([
  '테이블 그룹: 테이블 이름 문서와 컬럼정의서 모두 그룹 이름을 표 위의 제목으로 둡니다 (예: "가입·계정" 제목 아래 테이블 1~5).',
  '컬럼 그룹: 표 안의 구분 행으로 둡니다. 구분 행은 코드 값 행과 다른 배경색으로 구분합니다.'])

out = sys.argv[1]
open(out, 'w', encoding='utf-8').write(
  f'<!doctype html><html lang="ko"><head><meta charset="utf-8"><title>DB 설계 지시 규칙 1-8</title><style>{CSS}</style></head><body>{h}</body></html>')
print('ok')
