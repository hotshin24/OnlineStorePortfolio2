# 통계(ST) 결정 기록 (ST-1~ST-38, 2026-12-10). sys/col_review.py 방식.
# 질문 원문은 줄이지 않고 orig/*.md(대화에서 낸 메시지 그대로)에 두고, 이 파일이 그 원문을 질문별로 나눠 결정 튜플을 만든다.
#   orig/00_시작경위.md: 다음 작업 제안·통계 도메인 질문·답 "b" (ST-1 경위에 붙임)
#   orig/0_패턴검토.md: 패턴 검토 원문 (축 9개, 세부 32개, ST-1 경위에 붙임)
#   orig/1_그룹1.md ~ 7_그룹7.md: ST-1~ST-35 결정 단계 질문 원문 (그룹마다 한 메시지, 그룹 1 메시지에 전체 질문 목록)
#   orig/8_반영범위.md: 35개 답 뒤 반영 범위 메시지와 법률 체크 지적 (ST-36 경위에 붙임)
#   orig/9_법률대조.md: 법령 원문 대조 결과와 ST-36~ST-38 질문 원문
# 질문은 wyffashion 계정이 냈고(2026-12-10), ST-36~ST-38 답과 반영은 ddh096200 계정이 했다 (사용자 "지난 작업 파악하고 보고해" → "질문 전체 다시" → "a, a, b").
# 튜플: (번호, 제목, 대상, 경위(마크다운 원문), 선택지[(기호, 방식, 장점, 단점)], 추천, 이유, 선택, 답변, 반영)
# 사용: python3 col_review.py <출력.html>  (render.py가 C를 읽어 범위 ST-1~ST-n을 표시한다)
import sys, os, html, re
HERE = os.path.dirname(os.path.abspath(__file__))
def _rd(n): return open(os.path.join(HERE, 'orig', n), encoding='utf-8').read()
ORIG = {k: _rd(n) for k, n in [('s', '00_시작경위.md'), (0, '0_패턴검토.md'), (1, '1_그룹1.md'), (2, '2_그룹2.md'), (3, '3_그룹3.md'), (4, '4_그룹4.md'),
                                (5, '5_그룹5.md'), (6, '6_그룹6.md'), (7, '7_그룹7.md'), (8, '8_반영범위.md'), (9, '9_법률대조.md')]}
ANS = {1: 'a, a, a, a', 2: 'a, a, a, a', 3: 'a, a, a, a, a', 4: 'a, a, b, a, a, a', 5: 'b, a, b, a, a', 6: 'a, a, a, a, a, a', 7: 'b, b, c, a, a', 9: 'a, a, b'}
ANS_AT = {1: '2026-12-10 KST 17:54', 2: 'KST 17:56', 3: 'KST 17:58', 4: 'KST 18:01', 5: 'KST 18:04', 6: 'KST 18:08', 7: 'KST 18:15', 9: '2026-12-10 (ddh096200 계정)'}
TARGET = {
 'ST-1': '결정 번호 접두어, 생성기·묶음 부', 'ST-2': '통계 테이블 이름 머리 단어', 'ST-3': '1차 통계 목록', 'ST-4': '2차 통계 (정책명세 부록)',
 'ST-5': '배치 작업 `SYS_STAT_DAILY_AGGREGATE` 실행 시각', 'ST-6': '오늘 숫자 (통계 화면)', 'ST-7': '집계 실행 수단', 'ST-8': '정책값 `STAT_REAGGREGATE_DAYS`',
 'ST-9': '`SYS_STAT_DAILY_SALES` PK', 'ST-10': '상품 판매 통계 (`PRD_SALES_DAILY_STAT`)', 'ST-11': '`SYS_STAT_DAILY_MEMBER`', 'ST-12': '범용 지표 테이블', 'ST-13': '월 집계',
 'ST-14': '`SYS_STAT_DAILY_SALES.SALES_DT`', 'ST-15': '`SYS_STAT_DAILY_SALES` 금액 컬럼', 'ST-16': '과세·면세', 'ST-17': '`PAID_AMT`, `DEPOSIT_USED_AMT`, `POINT_USED_AMT`',
 'ST-18': '`GUEST_PAID_ORDER_CNT`, `GUEST_NET_SALES_AMT`', 'ST-19': '정산 매출과의 정의 (정산 넘김)',
 'ST-20': '`CANCEL_REFUND_AMT`, `NET_SALES_AMT`', 'ST-21': '`AGGREGATED_AT`, `BATCH_RUN_ID`', 'ST-22': '`SYS_STAT_DAILY_MEMBER.GRADE_MEMBER_COUNT_JSON`',
 'ST-23': 'UTM 집계, 정책값 `STAT_UTM_QUERY_MAX_PERIOD`', 'ST-24': '분류·브랜드 묶음 (조회)',
 'ST-25': '테스트 계정 제외', 'ST-26': '통계 행의 회원 ID', 'ST-27': '최소 표본 수', 'ST-28': '파티션과 FK', 'ST-29': '보관 기간', 'ST-30': '인덱스',
 'ST-31': '관리자 통계 화면', 'ST-32': '관리자 권한 메뉴 `SYS_STAT_*`', 'ST-33': '다운로드, 관리자 작업 유형 `STAT_DOWNLOAD`', 'ST-34': '다른 도메인 집계',
 'ST-35': '배치 작업·시스템 매일 검증', 'ST-36': '통계 작성의 처리 근거 (처리방침)', 'ST-37': '`SYS_PII_ACCESS_LOG` (통계 조회)', 'ST-38': '관리자 권한 동작 `EXPORT`',
}
REF = {
 'ST-1': '접두어 `ST`, 생성기 `tools/pdfgen/stat/`(data, render, cmm, col_review, erd_stat), 정책명세 `policy/stat_content.py`, 운영 기반 묶음 문서의 여섯째 부 "통계"(`group/build.py`), 결정 PDF `docs/pdf/결정/운영기반결정/통계결정_ST-NN_*`(`util/split_decisions.py stat`).',
 'ST-2': '테이블 `SYS_STAT_DAILY_SALES`, `SYS_STAT_DAILY_MEMBER` (이름 후보).',
 'ST-3': '1차 테이블은 일 매출·일 회원 2개. 일 상품 판매는 ST-10 A로 상품 판매 일 집계를 읽고, 재고 현황은 재고 스냅샷 `INV_STOCK_SNAPSHOT`이 있는 재고 화면으로 연결한다(통계 화면 ①에 링크).',
 'ST-4': '정책명세 부록 "2차 통계 목록" 6개(클레임, 프로모션, 리뷰, 고객센터, 전시, 원가·이익(ST-15 A에서 뺀 원가), `stat/data.py` `LATER_STATS`). 테이블은 2차 때 그 원천 도메인 결정과 함께.',
 'ST-5': '배치 작업 `SYS_STAT_DAILY_AGGREGATE` 매일 01:30, 전날 하루(00:00~24:00 KST)를 일 단위로 (ST-35 A로 작업 행). 정책명세 집계 조.',
 'ST-6': '오늘 숫자는 화면을 열 때 원천(주문·결제·회원)을 직접 조회해 붙이고 저장하지 않는다. 조회식은 집계 프로시저와 같은 정의(같은 컬럼·같은 제외 조건)이고 시스템 매일 검증이 두 결과를 대조한다(ST-35 A). 정책명세 항.',
 'ST-7': 'DB 이벤트 + 저장 프로시저(선행 11-1 C, MY-12 A), 잠금 `GET_LOCK`(배치 BT-4 A), 실행 이력은 공통 프로시저 3개(BT-18 A). 작업 행의 실행 수단 `DB_EVENT`. 프로시저 SQL은 구현 단계.',
 'ST-8': '정책값 `STAT_POLICY.STAT_REAGGREGATE_DAYS` 7일 [예](값 번호 103721). 매일 전날 + 최근 7일의 날짜 범위를 지우고 다시 넣고, 그보다 오래된 날짜는 관리자 수동 재실행(파라미터 기준 일자 범위). '
         '반영 해석: 회원 통계의 그날 끝 상태별 회원 수 4개와 등급 분포 JSON은 지난 날의 상태를 원천에서 다시 만들 수 없어 재집계가 고치지 않고 사건 수 4개만 다시 계산한다(정의서 `ACTIVE_MEMBER_CNT` 설명).',
 'ST-9': '복합 PK (`SALES_DT`, `SALES_CHANNEL_CD`), 하루 3행. 주문이 없는 날도 채널마다 0 행을 넣는다(반영 해석, 추이 화면의 빠진 날짜를 막음).',
 'ST-10': '새 테이블 없음. 상품 통계 화면은 `PRD_SALES_DAILY_STAT`을 읽는다. 1차로 당기는 차수 변경은 정책명세 넘김(상품)으로, 상품을 다시 열 때 PC 번호로 묻는다(`CONFIRM` "상품 판매 일 집계 차수"). [보완] 2026-12-10 상품 PC-334 A로 판매 일 집계가 1차가 되어 그 `CONFIRM` 항목을 지움.',
 'ST-11': '`SYS_STAT_DAILY_MEMBER` PK (`STAT_DT`, `JOIN_SALES_CHANNEL_CD`, 가입 유입 경로 `MBR_JOIN_ATTRIBUTION.JOIN_CHANNEL_CD`), 사건 수 4개(가입·탈퇴 확정·휴면 전환·휴면 해제), 그날 끝 상태별 수 4개(정상·휴면·탈퇴 유예·정지, 탈퇴·병합은 세지 않음). '
          '반영 해석: 그날 끝 상태는 다음 날 01:30 집계 시각의 상태로 센다(00:00~01:30 변경은 다음 날 사건 수).',
 'ST-12': '범용 지표 테이블을 두지 않는다. 테이블 2개 + 상품 집계 읽기.',
 'ST-13': '월 테이블 없음. 월·연 화면은 일 행을 `GROUP BY` 연월로 합산(정책명세 항).',
 'ST-14': '`SALES_DT` = 주문 결제 완료 일시 `PAYMENT_COMPLETED_AT`의 날짜(KST), 만료 주문은 들어가지 않음. 상품 판매 일 집계(주문 기준)와의 날짜 경계 차이는 정책명세 항. [보완] 2026-12-10 상품 PC-335 A로 판매 일 집계도 결제 완료 일자 기준이 되어 정의 차이 문장을 지움.',
 'ST-15': '건수·수량 3개(결제 완료 주문 건수, 주문 상품 수량, 환불 완료 건수 `REFUND_CNT`(반영 때 더함)), 상품 판매가 합계, 할인 출처별 5개(등급·쿠폰·프로모션·임직원·결제 수단 행사), 배송비(기본 + 도서산간 − 배송비 할인), 결제 금액 합계와 PG·예치금·적립금, 취소·환불, 순매출. '
          'CHECK 결제 금액 = PG + 예치금 + 적립금. 결제 수단 행사 할인은 주문 행에 합계가 없어 주문 상품 상세 `ITEM_PAYMENT_METHOD_DISCOUNT_AMT`에서 더한다. 원가는 2차 통계 목록(ST-4 A).',
 'ST-16': '과세·면세 컬럼 없음. 부가세 숫자는 정산 설계 (정책명세 넘김(정산)).',
 'ST-17': '적립금·예치금 사용분은 결제 수단으로 보고 결제 금액·순매출에 넣고 수단별 컬럼 `DEPOSIT_USED_AMT`·`POINT_USED_AMT`로 따로 보인다. 회계 처리는 정산.',
 'ST-18': '`GUEST_PAID_ORDER_CNT`, `GUEST_NET_SALES_AMT`, CHECK 비회원 건수 ≤ 전체 건수. 비회원 주문은 테스트 표시가 없어 모두 넣는다.',
 'ST-19': '정책명세 "통계 매출 정의" 조(기준 시각·적립금·반품 반영 일자·과세)와 넘김(정산): 정산 설계 때 통계 순매출 ↔ 정산 매출 대사 항목. '
          '[보완] 법률 검토(ST-36~ST-38 대조)로 상업장부·세법 장부 보존(상법 33조 10년, 국세기본법 85조의3 5년)은 정산·회계 기록 몫이고 통계 테이블은 법정 보존 대상이 아니라는 근거를 넘김 문장에 적음.',
 'ST-20': '`CANCEL_REFUND_AMT`는 그날 완료된 환불 요청 `PAY_REFUND_REQUEST.REFUND_TOTAL_AMT`의 합(완료 일시의 날짜, 그 주문의 채널), `NET_SALES_AMT` = 결제 금액 − 취소·환불(CHECK, 음수 가능). '
          '반영 해석: 결제 완료로 센 주문의 환불만 센다(이상 승인 자동 취소 환불 제외). 결제일 기준 반품률은 2차 클레임 통계.',
 'ST-21': '`AGGREGATED_AT`(집계 처리 시각), `BATCH_RUN_ID`(값 참조, FK 없음, 배치 BT-21 A) 두 테이블 모두.',
 'ST-22': '`GRADE_MEMBER_COUNT_JSON`(키 = `MBR_GRADE.GRADE_CD`, 값 = 정상 회원 수), 합계 = `ACTIVE_MEMBER_CNT`는 시스템 매일 검증. 성별·연령대 없음. 기록 주: 질문 예시의 VIP 등급은 없고 등급은 WELCOME·SILVER·GOLD·PLATINUM·BLACK 5개(회원 C-158 A), 정의서 예시는 이 5개로.',
 'ST-23': '통계 테이블에 UTM 없음. 화면이 주문·가입 행의 UTM 컬럼을 바로 묶어 조회하고, 한 번에 고르는 기간은 정책값 `STAT_UTM_QUERY_MAX_PERIOD` 3개월 [예](값 번호 103722).',
 'ST-24': '사본 없음. 상품 순위 화면은 조회 때 지금 관리 분류·브랜드로 조인(정책명세 항).',
 'ST-25': '주문은 회원 주문 상세 `ORDER_TEST_ACCOUNT_YN = Y`, 회원 통계는 회원 `TEST_ACCOUNT_YN = Y`를 뺀다. 오늘 조회식도 같은 조건.',
 'ST-26': '두 테이블 모두 회원을 가리키는 값이 없고 개인정보 보유 공통 컬럼 4개가 없다.',
 'ST-27': '작은 칸을 가리지 않는다(화면·저장 모두). 정책명세 항.',
 'ST-28': '두 테이블 모두 파티션 없음, FK 없음(판매 채널은 값 목록 CHECK).',
 'ST-29': '지우지 않음(보관 영구). 2026-12-10 법률 검토로 개인정보가 아니고(58조의2) 전자상거래법 시행령 6조 거래기록 4종이 아니라 법정 보존 의무도 없음을 확인(회사 선택).',
 'ST-30': 'PK만. 날짜 범위 조회·재집계 DELETE는 PK 범위를 읽는다.',
 'ST-31': '화면 `screen/admin_stat.html` → `docs/pdf/화면/관리자/관리자_통계_화면.pdf`: 첫 화면 요약 카드(오늘 매출·주문·가입, 어제 대비), ① 매출 ② 상품 판매 순위(상품 집계 1차 전까지 만들 수 없음 표시) ③ 회원. 재고 현황은 재고 화면 링크.',
 'ST-32': '관리자 메뉴 `SYS_STAT_SALES`·`SYS_STAT_PRODUCT`·`SYS_STAT_MEMBER` × `READ`, 담당 범위 적용 없음. 관리자 `CONFIRM` "1차 메뉴 목록"과 관리자 정책명세 항. '
          '반영 해석: 첫 화면 요약 카드는 매출 카드가 `SYS_STAT_SALES` 조회 권한, 가입 카드가 `SYS_STAT_MEMBER` 조회 권한이 있을 때만 보인다.',
 'ST-33': '다운로드 허용, 내려받을 때 관리자 작업 로그 `SYS_ADMIN_ACTION_LOG` 1행(작업 유형 `STAT_DOWNLOAD` "통계 다운로드", 대상 NULL, 참고 JSON에 화면·기간·행 수, 시스템 늦은 블록 5 값 번호 103682). '
          '권한 동작은 ST-38 B로 `DOWNLOAD`가 아니라 `EXPORT`. 반영 해석: 반영 범위 메시지에서 통계 블록 번호로 받는다고 알렸으나 값이 속한 시스템 그룹의 늦은 블록에서 받음(통계 블록은 정책 그룹만).',
 'ST-34': '통계 화면은 상품 판매 일 집계와 재고 스냅샷만 읽는다. PG 성능 5분 집계·프로모션 예산 캐시는 그 도메인 화면 그대로. 정책명세 항과 넘김(상품). [보완] 넘김(상품)은 2026-12-10 상품 PC-334~PC-338 A로 반영(1차 테이블, 작업 `PRD_SALES_AGGREGATE`).',
 'ST-35': '배치 작업 `SYS_STAT_DAILY_AGGREGATE`(소유 `SYS`, DB 이벤트, 매일 01:30, 기준 일자당 한 번, 1차, `bat/data.py` `JOBS` 끝 → 1차 작업 46번째) 근거 ST-5 A·ST-7 A·ST-8 A·ST-35 A, '
          '기존 `SYS_DAILY_CHECK`(05:50)에 통계 단계 3개(최근 7일 통계 행 = 원천 다시 계산, 등급 JSON 합계 = 정상 회원 수, 오늘 조회식 = 프로시저 결과)를 근거 칸과 시스템 정책명세에. '
          '배치·시스템은 같은 운영 기반 묶음이라 BT·SY 번호 없이 ST-35 A를 근거로 바로 고침(반영 범위 메시지 (d)). 배치 시드(V13)와 백엔드 작업 수 테스트는 구현 계정 넘김.',
 'ST-36': '통계 작성은 수집 목적(거래 관리·서비스 운영) 안의 이용으로 보고, 처리방침 이용 목적에 "서비스 이용 통계 작성(개인을 알아볼 수 없는 집계만 저장)"을 적는다. 결과는 익명 집계만 저장(3조 7항, 표준지침 4조 7항). '
          '처리방침 본문은 고객센터 법정 문서 `CLM_POLICY_DOCUMENT`(2차) 넘김, [확인 필요: 법무] (`CONFIRM` "처리방침 문구"). 정책명세 "개인정보와 보관" 조 항.',
 'ST-37': '통계 화면 조회·다운로드는 개인정보 접속 기록 `SYS_PII_ACCESS_LOG`에 남기지 않는다(정보주체 없음, 안전성 확보조치 기준 2조 3호·8조). 오늘 숫자도 원천을 읽지만 합계만 돌려준다. '
          '통계 화면에는 개인 목록·회원 링크를 두지 않는다(규칙, 정책명세 항). 다운로드는 관리자 작업 로그만(ST-33 C). 시스템 정책명세 접속 기록 조에 같은 문장.',
 'ST-38': '관리자 권한 동작 `PERMISSION_ACTION_CD`에 `EXPORT` "자료 내려받기(개인정보 없음)"(`ATTR1` = N, 관리자 늦은 블록 값 번호 102825, 값 목록 CK). 통계 다운로드 권한은 (메뉴, `EXPORT`)이고 인터넷망 차단 대상 N. '
          'ST-33 C의 "`DOWNLOAD` 권한"을 이렇게 바꿈. 관리자 정의서·공통코드·정책명세. 다른 도메인의 개인정보 없는 엑셀에 이 값을 쓸지는 그 화면 설계 때.',
}
def _sections(md):
    out = []
    for m in re.finditer(r'^### (ST-\d+)\.? ([^\n]+)\n(.*?)(?=^### |^---|^## |\Z)', md, re.S | re.M):
        out.append((m.group(1), m.group(2).strip(), m.group(3).strip()))
    return out
def _opts(body):
    rows = [l for l in body.split('\n') if l.startswith('| ')]
    assert rows[0].startswith('| 기호'), body[:80]
    o = []
    for l in [r for r in rows[1:] if not re.match(r'^\|\s*-', r)]:
        c = [x.strip() for x in l.strip().strip('|').split(' | ')]
        assert len(c) == 4, l
        o.append((c[0].strip('*'), c[1], c[2], c[3]))
    return o
def _rec(body):  # 추천 문단 (다음 빈 줄 앞까지, 그룹 끝 "답을 ...처럼 주세요" 줄은 뺌)
    m = re.search(r'^\*\*추천(?:은)? ?([A-C])(?:입니다)?\.\*\*(.*?)(?=\n\n|\Z)', body, re.M | re.S)
    assert m, body[-200:]
    return m.group(1), m.group(2).strip()
def _why(body):
    return re.split(r'\n\| 기호', body)[0].strip()

C = []
_first = {}
for g in [1, 2, 3, 4, 5, 6, 7, 9]:
    md = ORIG[g]; secs = _sections(md); ans = [x.strip().upper() for x in ANS[g].split(',')]
    assert len(secs) == len(ans), (g, len(secs), ans)
    head = md.split('### ST-')[0].strip()
    for k, ((no, ti, body), a) in enumerate(zip(secs, ans)):
        rec, rs = _rec(body)
        why = _why(body)
        if k == 0:
            pre = ('[그룹 질문 메시지 앞부분 원문]' if g < 9 else '[법률 대조 메시지 앞부분 원문]') + f'\n{head}\n\n[질문 원문]\n'
            if g == 1:
                pre = ('경위: 넘김 받기 2-3 커밋(`b1bc2ab`) 뒤 사용자 "다음 작업 제안" → 정산·생산·넘김 점검 제안에 사용자 "현재 통계를 볼 수 있는 도메인이 계획되어 있나?" → 없다고 답하고 통계를 다루는 방식 A/B/C를 알림 → 사용자 "b"(운영 기반 묶음 안 새 통계 부) → 패턴 검토(아래 원문, 축 9개·세부 32개) → 사용자 "계속" → 결정 단계 질문 35개 7개 그룹(wyffashion 계정, 2026-12-10). '
                       '그룹 1 질문 뒤 대화가 길어 요약된 채 이어졌고 그룹 1 답은 그 뒤에 받았다. 답은 모두 추천안이다(ST-16·ST-20·ST-22·ST-31·ST-32는 추천 자체가 B, ST-33은 C).\n\n'
                       '[시작 경위 원문]\n' + ORIG['s'].strip() + '\n\n[패턴 검토 원문]\n' + ORIG[0].strip() + '\n\n' + pre)
            if g == 9:
                pre = ('경위: 35개 답을 받은 뒤 반영 범위를 알렸으나 사용자가 "법률 체크는 하고 반영하겠다고 하는거냐?"로 법률 대조를 빠뜨린 것을 지적했고, 사용자 "법률 검토부터 진행"으로 `docs/pdf/법률/` 원문과 대조해 질문 3개를 냈다(wyffashion 계정, 아래 원문). '
                       '그 뒤 그 계정은 진행 상황만 CLAUDE.md에 적고(커밋 `29321fd`) 멈췄고, ddh096200 계정에서 사용자 "지난 작업 파악하고 보고해" → "질문 전체 다시" → "a, a, b"로 답을 받아 ST-1~ST-38을 한 번에 반영했다(2026-12-10). '
                       '법률 검토 문서는 `docs/pdf/법률검토/운영기반_법률검토.pdf` 통계 부(로컬 전용).\n\n'
                       '[반영 범위 메시지·법률 체크 지적 원문]\n' + ORIG[8].strip() + '\n\n' + pre)
            why = pre + why
            _first[g] = no
        else:
            why = (f'그룹 {g}의 앞부분 원문은 {_first[g]} 경위.' if g < 9 else f'법률 대조 메시지 앞부분은 {_first[g]} 경위.') + '\n\n[질문 원문]\n' + why
        gl = f'그룹 {g}' if g < 9 else '법률 검토 (ST-36~ST-38)'
        C.append((no, ti, TARGET[no], why, _opts(body), rec, rs, a, f'{gl} 답 "{ANS[g]}" ({ANS_AT[g]}, {no} {a})' + (', 추천안' if a == rec else ''), REF[no]))
# 2026-12-12 생산·소싱 넘김 받기 (ST-39, bellashoes24 계정 질문·hotshin24 계정 반영). 질문 원문은 handoff/orig_2026-12-12d.md, 경위·질문 목록은 재고 IC-530 경위
import importlib.util as _iu
_sp = _iu.spec_from_file_location('q1212d', os.path.join(HERE, '..', 'handoff', 'q1212d.py')); _q = _iu.module_from_spec(_sp); _sp.loader.exec_module(_q)
_e = _q.entry('ST-39', '`stat/data.py` `LATER_STATS` "원가·이익 통계", 정책명세 적용 범위 2차 항',
  '2차 목록 "원가·이익 통계" 항의 원천을 정산 매출 인식 원장(순매출·원가, 결산 확정한 달만)과 상품 시즌 목표 이익률로, 지표 예에 시즌 × 브랜드 매출총이익률(상품 PC-246 A, 생산·소싱 WC-251 A). 정책명세 적용 범위 2차 항 끝 문장. 집계 테이블은 2차 통계 설계 때. 생산·소싱 정책명세 넘김(통계) 줄 [반영].')
C.append(_e[:8] + ('그룹 3 답 "a, a, a, a, a, a, a" (생산·소싱 넘김 받기, 2026-12-12, ST-39 A), 추천안',) + _e[9:])
# 2026-12-13 창고 본 설계 넘김 받기 나머지 몫 (ST-40, bellashoes24 계정). 질문 원문은 handoff/orig_2026-12-13.md, 경위·질문 목록은 재고 IC-533 경위
_sp = _iu.spec_from_file_location('q1213', os.path.join(HERE, '..', 'handoff', 'q1213.py')); _q13 = _iu.module_from_spec(_sp); _sp.loader.exec_module(_q13)
C.append(_q13.entry('ST-40', '`stat/data.py` `LATER_STATS` "창고 작업 통계", 정책명세 적용 범위 2차 항',
  '2차 목록에 "창고 작업 통계"(원천 창고 작업 헤더·줄과 포장 확인 기록, 창고·구역·작업 종류·일자별 처리량·처리 시간·지연 건수, 작업자 차원 없음·개인별 평가 금지 [확인 필요: 법무]). 정책명세 적용 범위 2차 항 끝 문장, 넘김(창고) 줄. 집계 테이블은 2차 통계 설계 때. 창고 정책명세 넘김(통계) 줄 [반영].'))
# 2026-12-19 1차 물리명 8건 맞추기 (ST-41, 질문 원문 handoff/orig_2026-12-19-names.md, handoff/q1219names.py, 경위는 상품 PC-362 경위, bellashoes24 계정)
import sys as _ssys; _ssys.path.insert(0, os.path.join(HERE, '..', 'handoff'))
from q1219names import entry as _hnm
C.append(_hnm('ST-41', '⑥', '`SYS_STAT_DAILY_MEMBER.JOIN_SALES_CHANNEL_CD`, `SYS_STAT_DAILY_SALES.CANCEL_REFUND_AMT` 논리명',
  '일 회원 통계 가입 채널을 `JOIN_CHANNEL_CD`로(회원 가입 유입 경로와 같은 이름, V15 프로시저 포함). 처음 질문 A의 한글명 2건 중 통계 몫도 함께: 취소·환불 금액 논리명에 "(적립금·예치금 복원 포함)". 결정 기록·질문 원문의 옛 이름은 당시 기록이라 그대로 둔다.'))
assert [c[0] for c in C] == [f'ST-{i}' for i in range(1, len(C) + 1)], [c[0] for c in C]

# 뒤에 바뀐 결정: 반영 칸 끝에 달라진 점과 번호만 덧붙인다 (2026-12-24 대조)
_LATER = {
 'ST-33': '[변경] 2026-12-10 ST-38 B로 바뀜: 내려받기 권한의 동작이 `DOWNLOAD`가 아니라 새 값 `EXPORT`다.',
}
assert set(_LATER) <= {c[0] for c in C}
C = [c[:9] + (c[9] + ' ' + _LATER[c[0]],) + c[10:] if c[0] in _LATER else c for c in C]

CSS = open(os.path.join(HERE, '..', 'ord', 'style.css'), encoding='utf-8').read().replace('size: A4 landscape', 'size: A4')
CSS += '\ncode { overflow-wrap:anywhere; } .md table { margin:4px 0 6px; } .md ul { margin:2px 0 2px 16px; padding:0; } .md h3, .md h4 { font-size:9.6pt; margin:8px 0 3px; font-weight:400; color:#1f4e79; }'
def il(s):
    s = html.escape(str(s)); p = s.split('`')
    s = ''.join(f'<code>{x}</code>' if i % 2 else x for i, x in enumerate(p))
    s = re.sub(r'\*\*(.+?)\*\*', r'<b>\1</b>', s)
    return re.sub(r'\[(확인 필요[^\]]*)\]', r'<span class="warn">[\1]</span>', s)
def md(text):  # 원문 마크다운을 그대로 HTML로 (제목, 목록, 표, 굵게, 코드)
    out = []; lines = text.split('\n'); i = 0
    while i < len(lines):
        l = lines[i]
        if l.startswith('|'):
            rows = []
            while i < len(lines) and lines[i].startswith('|'):
                rows.append([x.strip() for x in lines[i].strip().strip('|').split(' | ')]); i += 1
            t = '<table>' + '<tr>' + ''.join(f'<th>{il(x)}</th>' for x in rows[0]) + '</tr>'
            t += ''.join('<tr>' + ''.join(f'<td>{il(x)}</td>' for x in r) + '</tr>' for r in rows[2:])
            out.append(t + '</table>'); continue
        m = re.match(r'^( *)- (.*)$', l)
        if m:
            items = []
            while i < len(lines):
                m = re.match(r'^( *)- (.*)$', lines[i])
                if not m: break
                items.append((len(m.group(1)) // 2, m.group(2))); i += 1
            s = ''; d = -1
            for lv, x in items:
                while d < lv: s += '<ul>'; d += 1
                while d > lv: s += '</ul>'; d -= 1
                s += f'<li>{il(x)}</li>'
            out.append(s + '</ul>' * (d + 1)); continue
        m = re.match(r'^(#{1,4}) (.*)$', l)
        if m: out.append(f'<h4>{il(m.group(2))}</h4>')
        elif l.strip() == '---': out.append('<hr>')
        elif l.strip(): out.append(f'<p style="margin:3px 0">{il(l)}</p>')
        i += 1
    return '<div class="md">' + ''.join(out) + '</div>'
# 뒤에 바뀐 결정의 첫 쪽 변경 안내 (2026-12-25, 본문은 당시 기록 그대로 둔다)
CHANGED = {
 'ST-3': ('2026-12-13 배치 BT-58 A로 일부 바뀜: 재고 일 스냅샷이 2차가 되어 1차 통계에서는 스냅샷을 읽지 않는다. 지금 재고는 재고 화면에서 본다. 아래 본문은 당시 기록이다.'),
 'ST-4': ('2026-12-12 ST-39 A, 2026-12-13 ST-40 A로 늘어남: 뒤로 미룬 통계는 창고 작업 통계를 더해 7개이고, 원가·이익 통계에 시즌 매출총이익률이 들어갔다(2026-12-25'
         ' 원본에서 셈). 아래 본문은 당시 기록이다.'),
 'ST-6': ('2026-12-11 구현 IM-217 A로 바뀜: 조회식을 두 벌 두지 않고 앱이 집계와 같은 계산 프로시저를 부른다. 그래서 두 결과를 대조하는 매일 검증도 두지 않는다(2026-12-18 구현 '
         'IM-735 A). 아래 본문은 당시 기록이다.'),
 'ST-7': ('2026-12-11 구현 IM-217 A로 보완: 추천 이유에서 걱정한 "같은 조회식을 두 번 쓰는 일"은 앱이 집계와 같은 계산 프로시저를 불러 없어졌다. 실행 수단은 그대로다. 아래 본문은 당시'
         ' 기록이다.'),
 'ST-8': ('2026-12-13 공통코드 CM-51 A로 확정: 제안값이던 7일이 정책값이 됐다. 아래 본문은 당시 기록이다.'),
 'ST-11': ('2026-12-19 ST-41 A로 바뀜: 가입 채널 칸 이름이 `JOIN_SALES_CHANNEL_CD`에서 `JOIN_CHANNEL_CD`가 됐다. 뜻은 그대로다. 아래 본문은 당시 기록이다.'),
 'ST-23': ('2026-12-18 구현 IM-757 A로 1차 범위가 정해짐: 1차에는 가입의 유입 경로만 저장하고 조회한다. 주문의 유입 경로는 뒤 차수다. 조회 기간 3개월은 2026-12-13 공통코드 '
         'CM-51 A로 확정했다. 아래 본문은 당시 기록이다.'),
 'ST-34': ('2026-12-13 배치 BT-58 A로 일부 바뀜: 재고 일 스냅샷이 2차가 되어 1차 통계 화면은 상품 판매 일 집계만 읽는다. 아래 본문은 당시 기록이다.'),
 'ST-35': ('2026-12-18 구현 IM-735 A로 일부 바뀜: 매일 검증 세 가지 가운데 "오늘 조회식과 프로시저 결과 대조"는 두지 않는다. 앱이 같은 프로시저를 불러 견줄 것이 없다(구현 IM-217 '
         'A). 아래 본문은 당시 기록이다.'),
}


def one(c):  # 결정 하나 (전체 기록과 결정별 PDF가 함께 씀)
    (no, ti, tg, why, opts, rec, rs, sel, ans, ref) = c
    b = []
    b.append(f'<h2 class="t">{no}. {il(ti)}</h2>' + (f'<div class="box" style="border-color:#c00;color:#900">변경 안내: {il(CHANGED[no])}</div>' if no in CHANGED else '') + f'<table class="info"><tr><td>대상</td><td>{il(tg)}</td></tr><tr><td>경위·질문 원문</td><td>{md(why)}</td></tr></table>')
    b.append('<table><tr><th style="width:44px">선택지</th><th>방식</th><th>장점</th><th>단점</th></tr>')
    for (l, m, p, n) in opts:
        st = ' style="background:#e3eefb"' if l == sel else ''
        b.append(f'<tr{st}><td class="n"{" style=font-weight:700" if l == rec else ""}>{l}</td><td>{il(m)}</td><td>{il(p)}</td><td>{il(n)}</td></tr>')
    b.append(f'</table><p><b>추천: {rec}.</b> {il(rs)}</p>')
    b.append(f'<table class="info"><tr><td>선택</td><td>{sel or "답변 전"}</td></tr><tr><td>사용자 답변</td><td>{il(ans)}</td></tr><tr><td>반영</td><td>{il(ref)}</td></tr></table>')

    return ''.join(b)


if __name__ == '__main__':
    done = sum(1 for c in C if c[7])
    b = ['<h1>통계 (ST) 결정 (ST-1~ST-%d)</h1>' % len(C),
         f'<div class="meta">자체 브랜드 패션 온라인몰 DB 설계 · MySQL 8.4 LTS (MY-1~MY-14) · 2026-12-10 · {done}개 결정, {len(C)-done}개 답변 전 · 모두 추천안 (ST-16·ST-20·ST-22·ST-31·ST-32·ST-38은 B, ST-33은 C)</div>',
         '<div class="box">운영 기반 묶음 안 새 부 "통계"(테이블 2개, 모두 1차)의 결정이다. ST-1~ST-35는 패턴 검토(축 9개, 세부 32개) 뒤 결정 단계에서 7개 그룹으로 물은 질문이고, ST-36~ST-38은 반영 전에 법령 원문과 대조(법률 검토)한 뒤 물은 질문이다. '
         '패턴 검토 원문은 ST-1 경위, 반영 범위 메시지는 ST-36 경위에 있고, 질문 원문은 대화에서 낸 메시지를 줄이지 않고 옮겼다. 굵은 기호가 추천안이고, 추천은 참고용이다. 고른 안은 파란 행이다.</div>',
         '<h2>목록</h2><table><tr><th>번호</th><th>제목</th><th>대상</th><th>추천</th><th>선택</th></tr>']
    for c in C:
        b.append(f'<tr><td class="n">{c[0]}</td><td>{il(c[1])}</td><td>{il(c[2])}</td><td class="n">{c[5]}</td><td class="n">{c[7] or "답변 전"}</td></tr>')
    b.append('</table>')
    for c in C:
        b.append(one(c))
    html_ = f'<!doctype html><html lang="ko"><head><meta charset="utf-8"><title>통계 결정</title><style>{CSS} body{{font-size:9.4pt}} h2.t{{page-break-before:auto;margin-top:22px}}</style></head><body>{"".join(b)}</body></html>'
    open(sys.argv[1], 'w', encoding='utf-8').write(html_)
    print(len(C))
