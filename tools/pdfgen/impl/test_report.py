# 백엔드 시험 정리 문서 (2026-12-19 사용자 지시 "백엔드 시험 547개가 뭔지 pdf로 만들어서 구현 폴더에 저장해")
# 시험 목록·개수는 backend/src/test/java의 @DisplayName에서 읽는다. 시험 파일의 한글 이름(CLASSES)·예시(EXAMPLES)·실행 결과(RESULT)는 손으로 적고, 파일이 늘거나 예시 제목이 바뀌면 멈춘다.
# 사용: python3 tools/pdfgen/impl/test_report.py <출력.html>
#       swift tools/pdfgen/util/wkpdf.swift <출력.html 절대 경로> <출력.pdf 절대 경로> landscape 12 12 → docs/pdf/구현/백엔드시험_목록.pdf에 복사
import html, glob, os, re, sys
from collections import OrderedDict

H = os.path.dirname(os.path.abspath(__file__))
TEST = os.path.normpath(os.path.join(H, '..', '..', '..', 'backend', 'src', 'test', 'java', 'com', 'shop'))
e = html.escape
RESULT = '2026-12-25 실행: 1133개 모두 통과 (커밋 b911e05d)'

CLASSES = OrderedDict([
    ('회원', [('MemberAuthTest', '가입·로그인·토큰'), ('AccountRecoveryTest', '계정 찾기·비밀번호 재설정·본인 정보 갱신'), ('MemberAccountTest', '탈퇴·비밀번호·이메일 변경'),
            ('ConsentTest', '광고 수신 동의와 결과 통지'), ('MemberGradeTest', '관리자의 수동 등급 지정'),
            ('AddressBookTest', '배송지 주소록'), ('SocialLoginTest', '소셜 로그인·연결·해제')]),
    ('상품', [('ProductQueryTest', '고객 상품 목록·상세'), ('StyleAdminTest', '상품 등록·검수'), ('StyleRevisionMediaTest', '판매 중 수정 검수·사진'), ('StyleLifecycleTest', '판매 중지·단종·삭제·세트 구성'),
            ('ProductDisplayTest', '상품 공개와 매일 검증'), ('SizeMeasurementsTest', '컬러별 실측 예외와 제조국 이름'), ('ProductMasterTest', '브랜드·시즌·컬러·관리 분류'), ('ProductRetentionTest', '보관 기한이 지난 기록·사진 정리'),
            ('PriceChangeTest', '가격 변경 요청·결재'), ('PriceEndChangeTest', '특가 종료 시각 바꾸기'), ('PriceBatchTest', '예약 가격 자동 반영'), ('PriceUploadTest', '가격 변경 엑셀 올리기'),
            ('SalePeriodTest', '상품·컬러·사이즈의 판매 기간 계산'), ('LocalMediaWebConfigTest', '사진 주소로 열리는 파일의 범위')]),
    ('재고', [('StockCommitmentTest', '주문 재고 잡기·풀기'), ('StockAdminQueryTest', '재고 현황 조회·엑셀'), ('StockTransferTest', '창고 이동'), ('SetConversionTest', '세트 풀기·되묶기'),
            ('StockDefectTest', '불량 전환·해제'), ('StocktakeTest', '실사 조정·승인'), ('StockReconTest', '재고 대사 (장부끼리 대조)'), ('StockSetupTest', '기초 재고·창고·로케이션'), ('GradeStandardTest', '재고 등급 기준'),
            ('TransferShareTest', '나눠 도착한 상품을 주문에 나누기')]),
    ('주문', [('OrderCreateTest', '주문 만들기·조회'), ('CustomerCancelReturnTest', '고객 취소·반품·보류·배송지 변경'), ('SupplyDeadlineTest', '출고 기한 감시'),
            ('OrderLookupTest', '로그인 없는 주문 조회'), ('OrderContentHashTest', '같은 주문 요청인지 알아보기')]),
    ('결제', [('PaymentTest', '결제 승인·실패·반복 실패 제한'), ('PaymentBatchTest', '결제 만료·결과 불명 조회·PG 통지'), ('RefundTest', '결품·환불·PG 취소'), ('PaymentExceptionTest', '관리자의 결제 예외 처리'),
            ('PaymentMonitorTest', '결제 감시 알림'), ('PgSettingTest', 'PG 설정 관리'), ('MemberStockLockOrderTest', '회원과 재고를 잠그는 순서 (교착 막기)')]),
    ('배송', [('DeliveryTest', '출고 작업부터 출발까지'), ('DeliveryCompletionTest', '배송 완료·구매 확정'), ('ShortageReshipTest', '미수령 확정·재발송'), ('DispatchVoidTest', '출고 확정 무효·일시 정정'),
            ('NonOrderShipmentTest', '협찬·샘플 출고'), ('NonOrderPurgeTest', '협찬 출고 기록 정리')]),
    ('알림', [('NotificationTest', '알림 발송과 법정 통지'), ('NotificationTemplateTest', '알림 문구 관리·발송 조회')]),
    ('관리자', [('AdminAuthTest', '관리자 로그인·권한·담당 창고'), ('AdminHttpTest', '실제 서버에서 쿠키·고객 IP'), ('AdminAccountTest', '관리자 계정 관리'), ('AdminRoleTest', '역할·권한 관리'),
             ('AdminQueryTest', '주문·회원·출고 조회와 열람 기록'), ('AdminMemberRequestTest', '고객 요청 대신 처리'), ('AdminPiiDownloadTest', '개인정보 다운로드'), ('AdminExportTest', '결제·출고 엑셀'),
             ('AdminActionLogTest', '관리자 작업 로그에 넣지 않는 것'), ('AdminAuditTest', '감사 기록 조회'), ('AdminPiiBreachTest', '개인정보 유출 대응·파기 확인'),
             ('ShipCutoffTest', '출고 기한 임박과 당일 출고 마감')]),
    ('배치', [('BatchAdminTest', '자동 작업 수동 실행·재실행'), ('BatchJobSettingsTest', '자동 작업 중지·설정'), ('BatchOverdueTest', '돌 때가 지난 자동 작업 판정'), ('DailyCheckMonitorTest', '매일 검증과 작업 감시'), ('PurgeJobsTest', '보관 기한이 지난 기록 정리'),
            ('BatchSchedulingTest', '매일 검증을 따로 돌리는 스레드'), ('BatchProgressFailureTest', '진행을 적지 못했을 때'), ('SumChecksTest', '합계 검증을 나눠 읽는 법'), ('SumChecksDbTest', '돈과 재고의 합계 검증')]),
    ('시스템·통계', [('SystemMasterTest', '영업일 달력·외부 업체'), ('CodeAdminTest', '공통코드·정책값'), ('SystemDailyCheckTest', '시스템 매일 검증'), ('StatTest', '매출·회원·상품 통계')]),
    ('공통 기반', [('MigrationTest', 'DB 파일 적용과 서버 설정'), ('AppAccountPrivilegeTest', '앱 DB 계정 권한'), ('AuditAndRowVersionTest', '만든 사람·고친 사람 기록과 동시 수정 막기'), ('ErrorResponseTest', '오류 응답 모양'), ('FieldCipherTest', '개인정보 암호화'),
              ('DbErrorsTest', 'DB 오류를 로그에 적는 법'), ('LockConflictRetryTest', '잠금이 겹쳤을 때 다시 하기'), ('BodyLimitAdviceTest', '요청 본문의 크기 한도'), ('FakeVendorGuardTest', '운영에서 가짜 업체로 켜지지 않게'),
              ('PolicyKeyCoverageTest', '정책값 키가 모두 쓰이는지'), ('DataChangeTargetTest', '변경 기록을 남기는 칸'), ('HandlerParameterNamesTest', '서버를 켤 때 미리 읽는 이름')]),
    ('AI 도우미', [('AiRunDbTest', 'AI 실행의 접수·저장·비용·취소'), ('AiRunLoopTest', '도구를 부르고 답하는 반복'), ('AiRunExecutorTest', 'AI 전용 스레드와 동시 실행 한도'), ('AiQueueWaitPolicyTest', '기다리는 시간의 한도'),
               ('AiToolDbTest', '도구가 DB를 읽는 길'), ('AiBusinessToolTest', '업무 도구의 계산'), ('AiBusinessToolDbTest', '업무 도구의 권한과 값'), ('AiToolPermissionTest', '도구 권한표'),
               ('AiAnswerReaderTest', '답에 없는 값이 섞이지 않는지'), ('AiAnswerDateTest', '답에 쓴 날짜와 숫자 확인'), ('AiAgentTextTest', '도우미 지시문과 문구 검사'), ('AiCatalogTest', '검증 규칙 설명표'),
               ('BatchToolsTest', '매일 검증 해설'), ('FindToolsTest', '상품 찾기 도구'), ('ProductSearchTest', '상품 찾기의 조건과 건수'), ('SearchStateTest', '상품 찾기의 이어지는 대화'),
               ('ProductSearchDbTest', '상품 찾기의 더 보기·정렬'), ('AiFollowUpDbTest', '앞선 답에 이어 묻기'), ('AiVirtualCustomerTest', '가상 고객 실행'), ('AiHttpTest', '화면이 부르는 순서 그대로'),
               ('AiInjectionDbTest', '모델이 속았을 때 서버가 막는지'), ('AiLongNumberTest', '질문의 전화번호·카드번호 막기'), ('PrivateShapeTest', '개인정보일 수 있는 번호 막기'), ('AiContextTest', '화면이 함께 보내는 값의 모양'),
               ('AiAskedTest', '저장한 질문의 모양'), ('AiWithdrawalDbTest', '회원 탈퇴와 겹칠 때'), ('AiImageTest', '사진 줄이기'), ('AiImagePrivacyTest', '사진의 위치 정보 지우기'),
               ('AnthropicModelClientTest', '모델 업체 연결부 (가짜 서버)'), ('DemoAiModelClientTest', '시연용 가짜 모델')]),
    ('관제', [('OpsHttpTest', '관제 화면의 API와 권한'), ('IntegrityServiceTest', '정상·결함·미검증 가르기'), ('OpsReaderTest', '관제가 DB를 많이 쓰지 않게'), ('AiOpsServiceTest', 'AI 실행 시간 나누기'),
            ('RequestTraceFilterTest', '요청 추적 번호와 응답 시간'), ('TestResultServiceTest', '저장해 둔 시험 결과 읽기')]),
    ('전체 흐름', [('Phase1ScenarioTest', '상품 등록부터 환불까지 이어서')]),
])
# (시험 파일, 제목에 있어야 할 글자, 쉬운 설명)
EXAMPLES = [
    ('OrderCreateTest', '마지막 1개를 두 회원이 동시에', '재고 1개를 두 명이 같은 순간 주문하면 한 명만 성공하고, 다른 한 명에게는 품절로 알립니다.'),
    ('PaymentTest', '같은 결제에 승인 요청 두 번', '결제 단추를 두 번 눌러도 카드 승인은 한 번만 나갑니다.'),
    ('PriceChangeTest', '같은 요청 승인 두 번', '관리자 두 명이 같은 가격 요청을 함께 승인해도 한 번만 처리됩니다.'),
    ('StyleLifecycleTest', '작성 권한', '권한이 없는 관리자가 상품을 단종하거나 지우려고 하면 막습니다.'),
    ('AdminHttpTest', '고객의 진짜 IP', '고객이 IP 주소를 속여 보내도 진짜 주소가 기록됩니다.'),
]
# 제목이 표의 첫 칸뿐인 되풀이 시험: (시험 파일, 메서드) → 제목
TITLE = {('StyleLifecycleTest', 'payableRecheck'): '결제 시작 때 다시 확인: 주문한 뒤 판매가 끝났거나 다른 상품의 가격·고시를 가리키면 결제를 시작하지 않는다'}
CONC = re.compile('동시|겹치면 하나만')


def cases(n, a):
    """값을 바꿔 되풀이하는 시험이 몇 번 도는지. 모르는 방식이면 멈춘다 (세는 법을 더할 것)"""
    LIT = r'"(?:[^"\\]|\\.)*"'
    tb = re.search(r'CsvSource\((?:[^"]*?)textBlock\s*=\s*"""(.*?)"""', a, re.S)
    if tb: return sum(1 for l in tb[1].split('\n') if l.strip() and not l.strip().startswith('#'))
    m = re.search(r'@(?:[\w.]+\.)?(ValueSource|CsvSource)\((?:\s*\w+\s*=)?\s*(\{.*?\}|' + LIT + r'|[^,)]+)\s*(?:,[^)]*)?\)\s*(?=@|void|static|public|\n)', a, re.S)
    assert m, (n, '세는 법을 모르는 시험', a[:200])
    lits = re.findall(LIT, m[2])
    return len(lits) if lits else len([x for x in m[2].strip('{}').split(',') if x.strip()])


def load():
    out = {}
    for p in glob.glob(os.path.join(TEST, '**', '*Test.java'), recursive=True):
        n = os.path.basename(p)[:-5]
        if n.startswith('._'): continue
        s = open(p, encoding='utf-8').read(); tests = []
        for m in re.finditer(r'^\s*@(?:[\w.]+\.)?(Test|ParameterizedTest)\b', s, re.M):
            a = s[m.start():re.compile(r'\bvoid \w+\(').search(s, m.end()).start()]
            meth = re.compile(r'\bvoid (\w+)\(').search(s, m.end())[1]
            if (n, meth) in TITLE: tests.append((TITLE[n, meth], cases(n, a))); continue
            d = re.search(r'@(?:[\w.]+\.)?DisplayName\((.*?)"\)', a, re.S) or re.search(r'@ParameterizedTest\(name = ("[^"]*?)(?:: )?\{0\}"\)', a); assert d, (n, a[:200])
            name = ''.join(re.findall(r'"((?:[^"\\]|\\.)*)"', d[1] + '"')).replace('\\"', '"')
            k = cases(n, a) if 'ParameterizedTest' in a else 1
            tests.append((name, k))
        assert len(tests) == len(re.findall(r'^\s*@(?:[\w.]+\.)?(?:Test|ParameterizedTest)\b', s, re.M)), (n, len(tests))
        out[n] = tests
    return out


def main(out):
    T = load(); known = [c for v in CLASSES.values() for c, _ in v]
    assert sorted(known) == sorted(T), set(known) ^ set(T)
    tot = lambda cs: sum(k for c in cs for _, k in T[c])
    conc = lambda cs: sum(k for c in cs for d, k in T[c] if CONC.search(d))
    n, nc = tot(known), conc(known)
    assert RESULT.split(': ')[1].startswith(f'{n}개'), f'시험 {n}개: 전체 시험을 다시 돌리고 RESULT를 고칠 것'
    ko = {c: k for v in CLASSES.values() for c, k in v}
    ex = ''
    for c, w, t in EXAMPLES:
        d = [x for x, _ in T[c] if w in x]; assert len(d) == 1, (c, w, d)
        ex += f'<tr><td>{e(ko[c])}</td><td>{e(d[0])}</td><td>{e(t)}</td></tr>'
    summ = ''.join(f'<tr><td>{i}. {e(g)}</td><td>{e(", ".join(k for _, k in v))}</td><td class="n">{len(v)}</td><td class="n">{conc([c for c, _ in v]) or "-"}</td><td class="n">{tot([c for c, _ in v])}</td></tr>'
                   for i, (g, v) in enumerate(CLASSES.items(), 1))
    summ += f'<tr class="t"><td>합계</td><td></td><td class="n">{len(known)}</td><td class="n">{nc}</td><td class="n">{n}</td></tr>'
    secs = ''
    for i, (g, v) in enumerate(CLASSES.items(), 1):
        body = ''; no = 0
        for c, k in v:
            body += f'<tr class="g"><td colspan="3">{e(k)} · {tot([c])}개 <code>{c}</code></td></tr>'
            for d, q in T[c]:
                no += 1
                body += f'<tr><td class="n">{no}</td><td>{e(d)}{f" (표마다 1번씩 {q}번)" if q > 1 else ""}</td><td>{"동시" if CONC.search(d) else ""}</td></tr>'
        secs += (f'<div class="pg"></div><h3>4-{i}. {e(g)} ({tot([c for c, _ in v])}개)</h3><table><colgroup><col style="width:5%"><col style="width:89%"><col style="width:6%"></colgroup>'
                 f'<thead><tr><th>번호</th><th>확인하는 것</th><th>표시</th></tr></thead><tbody>{body}</tbody></table>')
    css = '''body{font-family:AppleGothic,sans-serif;font-size:9pt;line-height:1.5;margin:0;color:#222}h1,h2,h3{font-weight:normal}h1{font-size:18pt;margin:0 0 4px}
h2{font-size:13pt;margin:18px 0 6px;border-bottom:1.5px solid #333;padding-bottom:3px}h3{font-size:11pt;margin:12px 0 5px}.m{color:#666;font-size:8.2pt}.b{background:#f3f6fb;border-left:4px solid #3b6fb5;padding:8px 12px;margin:10px 0}
table{border-collapse:collapse;width:99.6%;table-layout:fixed;margin:5px 0}th,td{border:1px solid #c8c8c8;padding:3px 6px;vertical-align:top;overflow-wrap:anywhere}th{background:#eef0f3;text-align:left}
tr,.sec{break-inside:avoid}.pg{break-before:page}.n{text-align:right}.t td,.g td{background:#f3f6fb}code{font-family:Monaco,monospace;font-size:7.4pt;color:#666;margin-left:6px}'''
    page = f'''<!doctype html><html lang="ko"><head><meta charset="utf-8"><title>백엔드 시험 {n}개</title><style>{css}</style></head><body>
<h1>백엔드 시험 {n}개</h1>
<div class="m">기준일 {RESULT[:10]} · 시험 코드 backend/src/test/java (시험 파일 {len(known)}개) · 생성기 tools/pdfgen/impl/test_report.py</div>
<div class="b"><b>한 줄 요약:</b> 쇼핑몰 서버가 정한 대로 움직이는지 프로그램이 자동으로 확인하는 시험 {n}개입니다. 코드를 고칠 때마다 다시 돌려, 잘 되던 기능이 망가지지 않았는지 봅니다.<br>{e(RESULT)}</div>
<h2>1. 무엇을 확인하나</h2>
<ul><li><b>정상 처리:</b> 주문, 결제, 출고, 환불이 정한 대로 되고 금액과 재고가 맞는지</li>
<li><b>막아야 할 일:</b> 권한이 없거나 값이 틀렸거나 순서가 잘못된 요청을 거절하고, 거절한 뒤 데이터가 그대로인지</li>
<li><b>동시 처리 ({nc}개):</b> 두 사람이 같은 순간에 눌러도 한 번만 처리되는지. 목록에 "동시"로 표시했습니다.</li></ul>
<h2>2. 쉬운 예</h2>
<table><colgroup><col style="width:20%"><col style="width:40%"><col style="width:40%"></colgroup><thead><tr><th>시험 파일</th><th>시험 제목</th><th>쉽게 말하면</th></tr></thead><tbody>{ex}</tbody></table>
<div class="pg"></div><h2>3. 시험 방법과 범위</h2>
<ul><li>대부분 시험용 MySQL을 새로 띄워, 실제와 같은 테이블과 시험 데이터 위에서 돌립니다. 쓰는 DB에는 영향이 없습니다.</li>
<li>카드사(PG), 택배사, 문자·알림톡, 본인인증, AI 모델은 진짜 업체 대신 <b>가짜 업체</b>가 정해진 답을 돌려줍니다. 그래서 진짜 업체와 연결했을 때의 동작은 이 시험으로 확인되지 않습니다.</li>
<li>화면은 따로 시험합니다(화면테스트_1-5단계_정리.pdf). DB 규칙도 따로 있습니다(DB제약_위반사례.pdf).</li><li>모두 통과해도 버그가 하나도 없다는 뜻은 아닙니다. 시험으로 만들어 둔 상황이 정한 대로 된다는 뜻입니다.</li></ul>
<table><colgroup><col style="width:13%"><col style="width:60%"><col style="width:9%"><col style="width:9%"><col style="width:9%"></colgroup><thead><tr><th>분야</th><th>다루는 기능</th><th>시험 파일</th><th>그중 동시</th><th>시험 수</th></tr></thead><tbody>{summ}</tbody></table>
<div class="pg"></div><h2>4. 시험 전체 목록</h2>
<div class="m">제목은 시험 코드에 적힌 그대로입니다. 괄호 안 번호(예: IM-372 A)는 그 동작을 정한 결정 번호이고, 400·403·409 같은 숫자는 서버가 거절할 때 돌려주는 번호입니다(400 입력이 틀림, 401 로그인 필요, 403 권한 없음, 404 없음, 409 다른 처리와 겹치거나 지금 상태에서 안 됨, 429 너무 많이 시도함).</div>
{secs.replace('<div class="pg"></div>', '', 1)}</body></html>'''
    open(out, 'w', encoding='utf-8').write(page); print(n, '동시', nc, '파일', len(known), '제목', sum(len(x) for x in T.values()))


if __name__ == '__main__':
    main(sys.argv[1])
