"""자동 배치 작업 목록 PDF: 배치 설계 원본(bat/data.py)의 1차 작업과 실제 코드(@Scheduled, Flyway CREATE EVENT)를 대조해 한 문서로.

python3 tools/pdfgen/api/batch.py <출력.html>  → swift tools/pdfgen/util/wkpdf.swift <html> <pdf> landscape 10 10
작업 이름·차수·파기 표시·재시도는 설계 원본, 주기는 코드(application.yml 값, 없으면 @Scheduled 기본값 / 이벤트 일정).
설계에 있는데 코드가 없거나 코드에만 있는 작업이 있으면 멈춘다. 하는 일은 아래 DO(손으로 적음).
"""
import datetime, html, os, re, sys
HERE = os.path.dirname(os.path.abspath(__file__))
REPO = os.path.join(HERE, '..', '..', '..')
sys.path.insert(0, os.path.join(HERE, '..', 'bat'))
import data as B

JAVA = os.path.join(REPO, 'backend', 'src', 'main', 'java')
YML = os.path.join(REPO, 'backend', 'src', 'main', 'resources', 'application.yml')
MIG = os.path.join(REPO, 'db', 'migration')

# 하는 일 (작업 코드 → 문장)
DO = {
    'BATCH_MONITOR': '배치 작업이 제때 돌았는지 본다: 실패 연속, 빠진 실행(기대 간격 초과), 실행 한도·진행 없음 초과(죽은 실행은 중단 처리), 멈춘 지 24시간 지난 작업. 같은 사유는 한 번만 담당 관리자에게 알림.',
    'BATCH_RUN_PURGE': '보관 기간이 지난 배치 실행 이력 행을 지운다 (파기 작업 이력은 36개월).',
    'PARTITION_MAINTENANCE': '월 파티션 로그(외부 인증 연동 로그, 개인정보 접속 기록, 관리자 작업 로그, 데이터 변경 로그 등)에 3개월 앞 파티션을 더하고 보관 기간이 지난 달 파티션을 지운다.',
    'SYS_CODE_DAILY_CHECK': '공통코드·정책값이 규칙에 맞는지 대조 (값 형식, 허용 범위, 쓰는 컬럼과 CHECK 값 목록). 위반이 있으면 알림.',
    'MBR_WITHDRAWAL_BATCH': '탈퇴 유예가 끝난 회원을 탈퇴 확정: 개인정보 비식별화, 상세·로그인 계정·기기 삭제, 알림 대기 행 취소. 끝나지 않은 거래가 있으면 미룸. 이어서 탈퇴 회원의 끝난 주문·결제 개인정보를 분리 보관으로 옮김.',
    'MBR_PII_PURGE': '파기 예정일이 지난 회원 개인정보 칸을 NULL로 바꾸고, 재가입 제한 판별 해시 등 기한 지난 행을 정리한다. 등급 변경 이력 3년, 탈퇴 확정 + 5년 지난 동의 행.',
    'MBR_RETENTION_PURGE': '모든 행이 만료·폐기된 뒤 30일이 지난 리프레시 토큰 계열을 지우고, 남은 토큰이 없는 웹 기기 행을 지운다.',
    'PRD_PRICE_APPLY': '적용 시작이 된 가격 행을 반영해 스타일·컬러·SKU 가격 캐시와 비교 기준가를 고친다. 기간이 지난 반영 전 행은 자동 철회.',
    'PRD_PRICE_APPROVAL_EXPIRY': '결재 기한이 지난 가격 변경 요청 행을 결재 기한 경과로 철회한다.',
    'PRD_DISPLAY_START': '공개 시각이 된 스타일·컬러를 처음 공개하고(최초 공개 일시, 첫 표시 내용 버전, 출고 예정 고지) 판매 시작 일정이 된 상품을 판매 중으로 바꾼다.',
    'PRD_DAILY_CHECK': '상품 데이터 규칙 대조 (1:1 판매 상세, 가격 캐시 = 가격 행, 표시 내용 버전 등). 위반이 있으면 알림.',
    'ORD_PAYMENT_EXPIRY': '결제 기한이 지난 결제 대기 주문을 만료하고 결제 행 만료, 재고 예약 해제.',
    'ORD_AUTO_PURCHASE_CONFIRM': '배송 완료 뒤 정한 일수(7일)가 지난 주문 상품을 자동 구매 확정한다. 진행 중인 클레임이 있으면 건너뜀.',
    'ORD_RESALE_HOLD_MONITOR': '재판매 의심으로 보류 중인 주문이 있으면 주문 쓰기 권한이 있는 관리자에게 하루 1건 알림.',
    'ORD_SUPPLY_DEADLINE_MONITOR': '공급 조치 기한이 지났거나 오늘인 미출고 주문 상품과 다음 영업일이 기한인 재고 입고 대기를 찾아 주문·출고 담당 관리자에게 하루 1건 알림. 기한이 오늘인 회원 주문 출고 요청마다 고객에게 배송 지연 안내 1건.',
    'ORD_WRITTEN_NOTICE_RESEND': '계약 서면이 모든 수단에서 실패한 회원 주문을 마지막 실패 뒤 1·6·24시간에 다시 보낸다 (자동 3번까지).',
    'ORD_REQUEST_IP_PURGE': '주문 요청 IP는 3개월, 결제 요청 IP는 6개월이 지나면 지운다.',
    'ORD_TEN_YEAR_PURGE': '10년 보관이 끝난 주문을 주문 1건 = 트랜잭션 1개로 지운다 (결제·환불·출고 행 함께, 합포장 출고는 마지막 주문 때).',
    'ORD_DAILY_CHECK': '주문 데이터 규칙 대조 (주문마다 상세 행이 있는지, 상품·가격 행의 소속과 사본 금액, 할인과 결제 분담액의 합, 수령인 필수 칸, 상태 이력의 이어짐, 탈퇴 회원 주문의 개인정보 등). 주문 상품을 모두 읽는 세 규칙은 번호로 나눠 본다(STB-30). 반품은 주문, 재고 기록, 반품 신청의 수량을 견준다(STB-52). 위반이 있으면 알림.',
    'PAY_CANCEL_INQUIRY': '결과 불명인 PG 취소를 PG에 조회해 확정하고, PG에 거래가 없거나 재시도 예정인 실패 취소는 같은 취소번호로 다시 보낸다. 거래 없음이나 우리 쪽 반영 실패가 되풀이돼 한도를 넘으면 예외 수동 처리로.',
    'PAY_WEBHOOK_INBOX_PURGE': '받은 지 1년이 지난 PG 웹훅 수신함 행 중 처리가 끝난 것(반영, 무시, 서명 무효)을 지운다. 남은 미처리 행은 결제 감시가 알림.',
    'PAY_DAILY_CHECK': '결제 데이터 규칙 대조 (결제 수단마다 채우거나 비울 칸, 간편결제 금액의 합, 승인 거래번호, 수동 확정의 사유, 취소 사유와 환불 요청의 근거, 환불 계좌 등). 위반 행에는 예외 수동 처리 표시. 취소 누계, 처리 중 금액, 환불 완료 금액을 실제 취소의 합계와 견주고, 결품은 재고 해제·출고 요청·환불 요청의 세 곳을 견준다(STB-52).',
    'DLV_CANCELED_REQUEST_PURGE': '출고 없이 취소된 출고 요청을 취소 + 5년 뒤 지운다.',
    'DLV_DAILY_CHECK': '배송 데이터 규칙 대조 (묶음 배송을 할 수 없는 상품이 든 운송장에는 그 상품 줄 하나만 있는지). 위반이 있으면 알림. 결품 수량과 재고 해제의 대조는 결제 매일 검증이 한다(STB-52).',
    'INV_RECON': '재고 대사: 매일 검증 규칙(재고 수량 = 입출고 기록의 합계, STB-52 포함)과 내부 대사(예약·할당 = 남은 확보, 입고 예정 확보, 창고 이동 출발·도착 원장)를 돌려 차이를 재고 예외로 등록하고 도착 기한 지난 이동을 표시. 실패하면 2번 재시도.',
    'INV_COMMITMENT_PURGE': '확보한 지 5년이 지난 닫힌 재고 확보 행과 그 해제·전환 이력을 지운다 (진행 중인 확보는 남김).',
    'SYS_ADMIN_INACTIVE_LOCK': '정한 기간(90일) 동안 로그인하지 않은 관리자 계정을 잠근다.',
    'SYS_ADMIN_RETENTION_PURGE': '보관 기간이 지난 관리자 세션, 회수된 역할·범위 부여 행, 권한 변경 이력을 정리한다.',
    'SYS_ADMIN_RETIRED_PII_PURGE': '퇴사한 관리자의 휴대폰·이메일을 퇴사 다음 날 지운다 (이름·사번·로그인 ID는 남김).',
    'SYS_NOTIFICATION_SEND': '발송 대기 알림을 잡아 업체를 호출한다 (재시도, 다음 채널로 대체 발송).',
    'SYS_NOTIFICATION_RESULT_INQUIRY': '결과를 아직 받지 못한 발송을 업체에 조회해 도달·실패를 기록하고 업무 반영(통지 일시 등)을 한다.',
    'SYS_NOTIFICATION_APPLY_RETRY': '결과는 받았지만 업무 반영에 실패한 발송의 업무 반영을 다시 한다.',
    'SYS_NOTIFICATION_PURGE': '보관 기한(법정 통지 60개월, 일반 12개월)이 지난 알림 발송 행을 지운다.',
    'SYS_RETENTION_PURGE': '상태 이력(탈퇴 회원 3년, 승인 전 삭제 스타일 1년), 인증번호 7일, 개인정보 분리 보관 기한이 지난 행을 지운다.',
    'SYS_DAILY_CHECK': '시스템 기록 대조: 상태 이력·변경 로그·작업 로그가 가리키는 대상 행, 재사용 금지 값, 통계 재계산 대조, 다운로드 대상 건수, 영업일 달력 범위 등 19개 규칙과 AI 실행 기록의 규칙.',
    'SYS_NOTIFICATION_DEADLINE_MONITOR': '광고 수신 동의·철회 처리 결과 통지가 10일 넘게 안 된 동의 행을 찾아 관리자에게 알림 (법정 기한 14일).',
    'PAY_APPROVAL_INQUIRY': '결과 불명인 결제 승인을 PG에 조회해 승인·실패로 확정한다. 한도를 넘으면 예외 수동 처리로.',
    'PAY_WEBHOOK_PROCESS': '받아 둔 PG 웹훅을 PG 조회로 확인해 결제에 반영한다 (매칭 대기, 이미 반영, 운영 검토). 반영 오류도 횟수를 세어 한도 뒤 운영 검토로 넘긴다.',
    'PAY_REFUND_PROCESS': '환불 요청을 PG 취소로 실행한다 (취소 행, 처리 중 금액, 결과 반영, 완료 안내 알림).',
    'SYS_STAT_DAILY_AGGREGATE': '전날과 최근 7일의 일 매출 통계·일 회원 통계를 다시 계산해 넣는다.',
    'PRD_SALES_AGGREGATE': '전날과 최근 7일의 상품 판매 일 집계(SKU × 결제 완료 일자)를 다시 계산해 넣는다.',
    'DLV_NON_ORDER_PURGE': '비주문 출고(협찬 등)의 수령인 정보를 종결 1년 뒤 지우고, 법인세 신고기한 + 5년 뒤 행을 지운다. 송장을 받지 못한 채 7일이 지난 빈 출고의 수령인 정보도 지운다.',
    'PAY_MONITOR': '결과 불명 승인·취소, 웹훅 미처리, 환불 재시도 대기가 쌓였는지와 그날 기타 실패 비율을 보고 결제 담당 관리자에게 알림.',
    'ORD_EXPIRED_ORDER_PURGE': '결제 만료된 주문을 만료 + 30일 뒤 결제 거래 행과 함께 지운다 (주문번호·결제번호는 재사용 금지 값으로 보관).',
    'ORD_PII_PURGE': '파기 예정일이 지난 주문·결제·출고 개인정보 칸을 주문 1건 = 트랜잭션 1개로 같은 날 지운다.',
    'INV_GRADE_STANDARD_APPLY': '적용 시작일이 된 재고 등급 기준(등급 없음) 새 기본값을 수동 지정이 아닌 현재고에 적용한다.',
    'MBR_MANUAL_GRADE_EXPIRY': '만료일이 지난 수동 등급 회원을 수동 지정 전 등급으로 되돌리고 등급 변경 이력을 남긴다.',
    'INV_RETENTION_PURGE': '재고 예외(처리 완료 1년) → 대사 실행(5년) → 입고 예정(완료·취소 5년)과 그 상태 이력 순으로 지운다. 가리키는 행이 있으면 남김.',
    'PRD_RETENTION_PURGE': '보존 일시가 지난 표시 내용 이력과 그 상태 이력을 지우고, 파일 보존 일시가 지난 삭제 사진·영상 파일과 행을 지운다.',
    'MBR_SOCIAL_TOKEN_REVOKE': '탈퇴·연결 해제 때 소셜 제공자 쪽 연결 끊기에 실패한 행을 다시 시도한다. 모두 3번까지 하고 행을 지운다.',
    'SYS_AI_RETENTION_PURGE': 'AI 질문·답 본문을 보관 기간(30일)이 지나면 비우고, 실행 기록은 12개월이 지나면 모델·도구 호출, 자식 실행, 실행 순으로 지운다. 끝나지 않은 실행의 행은 지우지 않는다.',
    'SYS_STORAGE_DAILY_RECORD': '도메인과 표의 크기, 바깥에서 잰 디스크와 DB 파일의 크기를 실행 결과 칸에 하루 한 번 적는다. 읽기만 하고, 한쪽을 재지 못하면 일부 실패로 남긴다.',
}

GROUPS = [('SYS', '운영 기반 (배치·공통코드·관리자·알림·시스템·통계)'), ('MBR', '회원'), ('PRD', '상품'), ('ORD', '주문'),
          ('PAY', '결제'), ('DLV', '배송'), ('INV', '재고')]


# 학습용 설명 (사용자 요청 2026-12-24, STB-56). 스프링 쪽은 3번, DB 쪽은 2번 세션의 글을 옮겼다
LEARN = """<h2 style="break-before:page">매일 검증을 따로 돌리기: 무엇을 왜 바꿨나 <span class="k">(STB-56)</span></h2>
<p class="sub">상태: 구현했고, 다른 세션(5번)이 앞뒤를 세 번씩 견주었다(2026-12-25, 데모 자료, 가짜 PG, 검증을 일부러 90초 늦춤). <b>10초마다 도는 알림 발송의 최장 간격은 97초에서 10초로, 1분마다 도는 결제 작업은 128초에서 60초로 줄었다.</b> 쓰는 접속은 1~2개로 같고, 앱의 CPU 시간은 1.59초에서 1.65초, DB는 2.09초에서 2.26초(8% 늘었지만 세 번이라 흔들림과 가리지 못함)다. 실제 자료 크기에서 검증이 걸리는 시간과 서버 두 대는 재지 않았다. 아래 숫자(50분, 10초, 40초)는 제안값이다.</p>
<p>정기 작업은 모두 스레드 하나에서 차례로 돌았다. 그래서 05:30 결제 매일 검증이 4분 걸리면, 1분마다 도는 환불 처리와 결제 결과 조회가 05:34까지 기다렸다. 급한 일이 급하지 않은 일 뒤에 줄을 서 있었던 것이다. 검증만 다른 줄로 옮겼다.</p>
<table><colgroup><col style="width:22%"><col style="width:36%"><col style="width:42%"></colgroup>
<tr><th></th><th>바꾸기 전</th><th>바꾼 뒤</th></tr>
<tr><td>결제, 환불, 알림, 만료, 감시</td><td>스레드 <code>scheduling-1</code> 하나</td><td>그대로 <code>scheduling-1</code> 하나. 업무 작업끼리는 지금도 겹치지 않는다</td></tr>
<tr><td>매일 검증 6개와 재고 대사</td><td>위와 같은 스레드</td><td>따로 둔 스레드 <code>batch-check-1</code> 하나</td></tr>
<tr><td>검증이 4분 걸리면</td><td>환불 처리가 최대 4분 늦음</td><td>환불 처리는 제시간에 돈다</td></tr>
<tr><td>오래 걸리는 검증을 감시가 보면</td><td>감시도 같은 줄이라 검증이 끝난 뒤에야 돌았다</td><td>감시가 제때 돈다. 그래서 검증이 규칙마다 진행 시각을 적는다. 적지 않으면 감시가 멀쩡한 검증을 멈춘 것으로 잘못 안다</td></tr>
<tr><td>중단으로 적힌 검증</td><td>스레드는 끝까지 돌았다</td><td>다음 규칙을 시작하지 않고 스스로 멈춘다. 실행 50분이 지났거나 앱을 끄는 중일 때도 같다</td></tr>
<tr><td>규칙의 결과</td><td>위반 수만 남고, 오류가 난 규칙은 실패 목록에만 있었다</td><td>규칙마다 <code>PASSED</code>(끝까지 보고 0건), <code>VIOLATED</code>(위반 있음), <code>UNVERIFIED</code>(보지 못함). 보지 못한 것을 통과로 세지 않는다</td></tr></table>
<h2>쓴 스프링 기능</h2>
<div class="box"><ul>
<li><b>@Scheduled</b>: 메서드를 정해진 때에 부른다. <code>cron</code>은 시각, <code>fixedDelay</code>는 앞 실행이 끝난 뒤의 간격이다. 부르는 일은 <b>TaskScheduler</b>가 하고, 스레드가 하나면 한 번에 하나만 부른다.</li>
<li><b>scheduler 속성</b>: <code>@Scheduled(cron = ..., scheduler = "checkTaskScheduler")</code>처럼 적으면 그 이름의 스케줄러가 부른다. 적지 않으면 이름이 <code>taskScheduler</code>인 것이 부른다.</li>
<li><b>빈을 둘 다 직접 만든 까닭</b>: 스프링 부트는 앱에 TaskScheduler 빈이 하나도 없을 때만 기본 스케줄러를 만든다. 검증용만 만들면 기본 것이 생기지 않아 결제와 환불까지 검증용 스레드에서 돈다. 이름을 붙이지 않은 설정 하나가 반대 결과를 만드는 자리라 시험으로 지킨다.</li>
<li><b>ThreadPoolTaskScheduler</b>: 스레드 수, 이름 앞머리, 앱을 끌 때 기다릴 시간을 정한다. 다음 날 예약까지 기다리지 않게 <code>executeExistingDelayedTasksAfterShutdownPolicy</code>를 끈다.</li>
<li><b>@DependsOn("dataSource")</b>: 끌 때는 만든 차례의 거꾸로 닫힌다. 검증이 실행 결과를 적고 끝낸 뒤에 접속 풀이 닫히게 차례를 정한다.</li>
<li><b>ContextClosedEvent</b>: 앱이 닫히기 시작했다는 알림. 받으면 새 규칙을 시작하지 않는다.</li></ul></div>
<h2>스레드와 트랜잭션의 관계</h2>
<div class="box"><ul>
<li>스프링의 트랜잭션은 <b>스레드에 묶인다</b>. 트랜잭션을 시작하면 접속 하나를 빌려 그 스레드의 보관함(ThreadLocal)에 넣고, 같은 스레드의 매퍼 호출은 모두 그 접속을 쓴다. 그래서 스레드를 나누면 접속과 트랜잭션도 저절로 나뉜다. 검증이 접속을 쥐고 있어도 환불 처리는 자기 접속으로 돈다.</li>
<li>스레드를 나누면 <b>처음으로 함께 도는 짝</b>이 생긴다. 결제 검증은 위반한 결제에 "사람이 확인" 표시를 적고, 환불 처리도 같은 표를 고친다. 여러 행을 한 트랜잭션에서 고치면 서로 상대가 쥔 행을 기다리는 교착이 날 수 있다. 그래서 검증은 한 행씩 따로 커밋한다. 잠금을 하나만 쥐면 고리가 생기지 않는다.</li>
<li>같은 작업이 두 번 도는 것은 스레드가 아니라 <b>DB의 작업 행 잠금</b>이 막는다. 서버가 둘이면 스레드는 서로를 모르기 때문이다.</li>
<li>READ COMMITTED는 문장마다, REPEATABLE READ는 트랜잭션의 첫 읽기 때 <b>스냅샷</b>(그 순간의 모습)을 만든다. 대조가 문장 하나로 끝나면 앞의 것으로 충분하다. 큰 표를 나눠 읽는 합계 규칙(STB-52)은 구간 사이에 자료가 바뀌므로 한 스레드, 한 트랜잭션에서 REPEATABLE READ로 읽는다. 여러 스레드로 나누면 접속이 달라져 기준 시각이 섞인다.</li>
<li>진행 시각은 읽기 전용 트랜잭션 안에서 적을 수 없고, 적어도 끝날 때까지 남에게 보이지 않는다. 그런 규칙에서는 <code>REQUIRES_NEW</code>로 잠깐 다른 접속을 빌려 바로 커밋한다.</li>
<li>스냅샷이 열려 있으면 InnoDB는 그 뒤에 바뀐 행의 <b>옛 값(Undo)</b>을 지우지 못한다. 오래 열수록 쌓인다. 검증 스레드를 하나로 둔 까닭의 하나다.</li></ul></div>
<h2>남은 한계</h2>
<div class="box"><ul>
<li>멈추는 것은 규칙과 규칙 사이뿐이다. 도는 문장은 최대 30초 더 돌고, 위반이 있는 규칙은 문장이 둘이라 더 걸릴 수 있다.</li>
<li>도중에 꺼진 검증은 그날 자동으로 다시 돌지 않는다(재고 대사만 2번 다시 돈다). 화면에 실패나 중단으로 보이고, 관리자가 다시 돌릴 수 있다.</li>
<li>검증 스레드가 하나라 앞 검증이 늦으면 뒤 검증도 늦게 시작한다. 하나가 도는 동안에는 나머지를 "빠진 실행"으로 알리지 않는다.</li></ul></div>"""


def yml_values():
    v = {}
    for l in open(YML, encoding='utf-8'):
        m = re.match(r'\s+([a-z-]+):\s*"?([^"#]+?)"?\s*(#.*)?$', l)
        if m:
            v[m.group(1)] = m.group(2).strip()
    return v


CHECKS = set()   # 검증 전용 스케줄러에서 도는 작업 (코드에서 읽음)


def app_jobs():
    y = yml_values()
    out = {}
    for d, _, fs in os.walk(JAVA):
        for f in fs:
            if not f.endswith('.java'):
                continue
            s = open(os.path.join(d, f), encoding='utf-8').read()
            consts = {}
            for cm in re.finditer(r'static final String ([^;]*);', s):
                consts.update(re.findall(r'(\w+)\s*=\s*"([^"]*)"', cm.group(1)))
            s = re.sub(r'/\*.*?\*/|//[^\n]*', '', s, flags=re.S)   # 설명 글에 적힌 @Scheduled는 빼고
            for m in re.finditer(r'@Scheduled\(([^)]*)\)', s):
                a = m.group(1)
                k = re.search(r'\$\{shop\.batch\.schedule\.([a-z-]+):([^}]*)\}', a)
                kind = 'cron' if 'cron' in a else 'delay'
                val = y.get(k.group(1), k.group(2))
                bj = re.search(r'@BatchJob\(\s*("?)(\w+)"?\s*\)', s[m.end():m.end() + 200])
                code = bj.group(2) if bj.group(1) else consts[bj.group(2)]
                assert code not in out, code
                out[code] = (sched_text(kind, val), f[:-5], 'shop.batch.schedule.' + k.group(1))
                if 'scheduler' in a:
                    assert 'BatchScheduling.CHECK' in a, a
                    CHECKS.add(code)
    return out


def sched_text(kind, val):
    if kind == 'delay':
        m = re.match(r'PT(\d+)([SMH])', val)
        n, u = m.groups()
        return f'{n}{ {"S": "초", "M": "분", "H": "시간"}[u]}마다 (끝난 뒤 간격)'
    sec, mi, hr, dom, mon, dow = val.split()
    assert dom == mon == dow == '*' and sec == '0', val
    if hr == '*':
        return f'1시간마다 (매시 {int(mi):02d}분)'
    return f'매일 {int(hr):02d}:{int(mi):02d}'


def db_jobs():
    out = {}
    for f in sorted(os.listdir(MIG)):
        if not f.endswith('.sql') or f.startswith('._'):
            continue
        s = open(os.path.join(MIG, f), encoding='utf-8').read()
        for m in re.finditer(r"CREATE EVENT EV_(\w+) ON SCHEDULE EVERY 1 (DAY|MONTH) STARTS TIMESTAMP\(.*?'(\d\d:\d\d):00'\)\s*COMMENT '[^']*' DO CALL (\w+)\(", s):
            code, unit, t, proc = m.groups()
            out[code] = (('매일 ' if unit == 'DAY' else '매월 1일 ') + t, f, proc)
    return out


def main(out):
    app, db = app_jobs(), db_jobs()
    jobs = B.JOBS_P1
    codes = {j[0] for j in jobs}
    assert codes == set(app) | set(db), (codes ^ (set(app) | set(db)))
    assert not set(app) & set(db)
    assert set(DO) == codes, codes ^ set(DO)
    mism = []
    rows = {}
    for j in jobs:
        code, nm, dom, means = j[0], j[1], j[2], j[3]
        if code in app:
            assert means == 'APPLICATION', code
            sc, where, key = app[code]
            where = f'{where} · <code>{key}</code>'
        else:
            assert means == 'DB_EVENT', code
            sc, mig, proc = db[code]
            where = f'<code>{proc}</code> · {mig}'
        design = j[4]
        if not sc.startswith(design):
            mism.append((code, design, sc))
        rows.setdefault(dom, []).append((code, nm, means, sc, design, where, j))
    later = len(B.JOBS) - len(jobs)
    today = datetime.date.today().isoformat()
    e = html.escape
    h = ['<!DOCTYPE html><html lang="ko"><head><meta charset="utf-8"><style>',
         '''body{font-family:AppleGothic;font-size:8.5pt;color:#222;margin:0}
h1{font-size:18pt;font-weight:normal;margin:0 0 4px}h2{font-size:12pt;font-weight:normal;margin:14px 0 4px;border-bottom:2px solid #333;padding-bottom:2px}
.sub{color:#555;margin:0 0 8px}table{border-collapse:collapse;width:100%;table-layout:fixed}
th,td{border:1px solid #bbb;padding:3px 4px;vertical-align:top;text-align:left;overflow-wrap:anywhere}th{background:#eee;font-weight:normal}
tr{break-inside:avoid}code,.p{font-family:Monaco;font-size:7.5pt}.box{border:1px solid #999;padding:6px 10px;margin:8px 0;background:#fafafa}
.box li{margin:2px 0}.k{color:#777}.APP{color:#06c}.DB{color:#a60}.pii{color:#c33}''',
         '</style></head><body>', '<h1>자동 배치 작업 목록</h1>']
    na = sum(1 for j in jobs if j[3] == 'APPLICATION')
    npii = sum(1 for j in jobs if j[0] in B.PII_PURGE_JOBS)
    h.append(f'<p class="sub">자체 브랜드 패션 온라인몰 · 기준일 {today} · 1차 작업 {len(jobs)}개 (앱 배치 {na}, DB 이벤트 {len(jobs) - na}) · 개인정보 파기 작업 {npii}개 · 설계만 있는 2차 이후 작업 {later}개는 넣지 않음</p>')
    h.append('''<div class="box"><b>읽는 법</b><ul>
<li><b>실행 수단</b>: <span class="APP">앱 배치</span> = 백엔드가 스스로 부름(@Scheduled). 작업 행 잠금으로 여러 서버에서 한 번만 돌고 한 묶음씩 커밋한다. <span class="DB">DB 이벤트</span> = MySQL Event Scheduler가 저장 프로시저를 부름(개인정보 파기, 보관 정리, 파티션, 집계).</li>
<li><b>주기</b>는 코드 값이다(앱은 application.yml, 없으면 @Scheduled 기본값 / DB는 Flyway의 CREATE EVENT). "끝난 뒤 간격"은 앞 실행이 끝나고 그만큼 쉰 뒤 다시 돈다는 뜻. 매일 작업은 한국 시각.</li>
<li><b>기록</b>: 모든 작업은 실행마다 배치 실행 이력 1행(상태, 처리·실패 건수, 오류 요약, 결과 요약 JSON)을 남기고 배치 감시가 지켜본다. 하루 한 번 작업은 같은 기준 일자에 두 번 돌지 않는다.</li>
<li><b>관리자 화면</b>(배치 메뉴, API 운영_API_목록.pdf 19구역): 모든 작업을 수동 실행·재실행할 수 있고, 배치 감시만 빼고 사용 중지·재개할 수 있다. 실행 한도·진행 없음 한도·담당 관리자도 바꾼다.</li>
<li><span class="pii">파기</span> 표시는 개인정보 파기 작업이다: 실패하면 바로 알림, 실행 이력 36개월 보관, 백업을 복원하면 서비스를 열기 전에 모두 수동 실행.</li>
<li>작업 코드·이름·차수·재시도는 배치 설계 원본(bat/data.py)에서, 실행 수단·주기·위치는 코드에서 읽어 서로 대조했다(맞지 않으면 생성이 멈춤). "하는 일"은 이 문서용으로 쓴 요약이다.</li></ul></div>''')
    if mism:
        h.append('<div class="box"><b>설계 주기와 코드 주기가 다른 작업</b><ul>' + ''.join(f'<li><code>{c}</code>: 설계 {e(d)} / 코드 {e(s)}</li>' for c, d, s in mism) + '</ul></div>')
    no = 0
    for dom, title in GROUPS:
        rs = sorted(rows.get(dom, []), key=lambda r: (r[2] != 'APPLICATION', r[0]))
        if not rs:
            continue
        h.append(f'<h2>{e(title)} <span class="k">({len(rs)}개)</span></h2>')
        h.append('<table><colgroup><col style="width:3%"><col style="width:17%"><col style="width:7%"><col style="width:12%"><col style="width:41%"><col style="width:20%"></colgroup>'
                 '<tr><th>#</th><th>작업 코드 · 이름</th><th>실행 수단</th><th>주기</th><th>하는 일</th><th>코드 위치 · 비고</th></tr>')
        for code, nm, means, sc, design, where, j in rs:
            no += 1
            mcls, mtxt = ('APP', '앱 배치') if means == 'APPLICATION' else ('DB', 'DB 이벤트')
            note = []
            if code in B.PII_PURGE_JOBS:
                note.append('<span class="pii">파기</span>')
            if j[9]:
                note.append(f'실패 시 {j[9]}회 재시도 ({j[10]}분 뒤)')
            if code in CHECKS:
                note.append('검증 전용 스레드')
            if code == 'BATCH_MONITOR':
                note.append('화면에서 멈출 수 없음')
            h.append(f'<tr><td>{no}</td><td><code>{code}</code><br>{e(nm)}</td><td class="{mcls}">{mtxt}</td><td>{e(sc)}</td>'
                     f'<td>{e(DO[code])}</td><td class="p">{where}' + ('<br>' + ' · '.join(note) if note else '') + '</td></tr>')
        h.append('</table>')
    h.append(LEARN)
    h.append('</body></html>')
    open(out, 'w', encoding='utf-8').write('\n'.join(h))
    print('작업', len(jobs), '앱', na, 'DB', len(jobs) - na, '주기 다름', mism)


if __name__ == '__main__':
    main(sys.argv[1])
