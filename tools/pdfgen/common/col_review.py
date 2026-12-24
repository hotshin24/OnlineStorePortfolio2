# 공통코드(CMM) 컬럼 검토 결정 기록 (CM-n, 2026-12-05).
# 질문 원문은 줄이지 않고 orig/*.md(대화에서 낸 메시지 그대로)에 두고, 이 파일이 그 원문을 질문별로 나눠 결정 튜플을 만든다.
#   orig/0_패턴검토.md: 패턴 검토 원문 (CM-1 경위에 붙임)
#   orig/1_그룹1.md ~ 7_그룹7.md: 결정 단계 질문 원문 (그룹마다 한 메시지, 앞머리 "그룹 n 답을 받았습니다"·"먼저 바로잡을 점"도 원문)
#   orig/8_반영방법.md: 반영 방법 질문 R-A~R-C (CM 번호 없이 기록 끝에 붙임)
# 튜플: (번호, 제목, 대상, 경위(마크다운 원문), 선택지[(기호, 방식, 장점, 단점)], 추천, 이유, 선택, 답변, 반영)
# 사용: python3 col_review.py <출력.html>  (render.py가 C를 읽어 범위 CM-1~CM-n을 표시한다)
import sys, os, html, re
HERE = os.path.dirname(os.path.abspath(__file__))
def _rd(n): return open(os.path.join(HERE, 'orig', n), encoding='utf-8').read()
ORIG = {k: _rd(n) for k, n in [(0, '0_패턴검토.md'), (1, '1_그룹1.md'), (2, '2_그룹2.md'), (3, '3_그룹3.md'), (4, '4_그룹4.md'),
                                (5, '5_그룹5.md'), (6, '6_그룹6.md'), (7, '7_그룹7.md'), (8, '8_반영방법.md'),
                                (9, '9_정책값목록.md'), (10, '10_구현전점검.md'), (11, '11_구현넘김.md'), (12, '12_구현넘김후속.md'), (13, '13_운영기반넘김.md')]}
# 그룹별 사용자 답 원문
ANS = {1: 'a, b, b, a', 2: 'b, a, a, a', 3: 'a, a, a', 4: 'a, a, a', 5: 'a, a, a, a', 6: 'a, a, a, a, a', 7: 'b, a', 8: 'a, b, a', 9: 'a, a, b, a, a', 10: 'a, a, a, a / a, a, a, a', 11: 'a, a', 12: 'a, a', 13: 'a'}
TARGET = {
 'CM-1': '`CMM_CODE_GROUP`, `CMM_CODE`', 'CM-2': '`CMM_CODE` `CODE_GROUP_CD`', 'CM-3': '`CMM_CODE_GROUP` `OWNER_DOMAIN_CD`',
 'CM-4': '`CMM_CODE_GROUP`, `CMM_CODE` 코드·이름·설명 컬럼', 'CM-5': '`CMM_CODE` `SORT_SN`', 'CM-6': '`CMM_CODE` `ATTR1_VAL` (시군구)',
 'CM-7': '`CMM_CODE` `ATTR1_VAL`~`ATTR5_VAL`, `CMM_CODE_GROUP` `ATTR1_NM`~`ATTR5_NM`', 'CM-8': '`CMM_CODE_GROUP` `ATTR1_TYPE_CD`~, `ATTR1_REF_GROUP_CD`~',
 'CM-9': '`CMM_CODE_GROUP` `CODE_GROUP_ID`, `CMM_CODE` `CODE_ID`', 'CM-10': '두 테이블 `AUTO_INCREMENT` 시작값', 'CM-11': 'Flyway 시드 파일, 시스템 컬럼 `CREATED_BY`',
 'CM-12': '업무 테이블 코드 컬럼, 매일 검증 배치', 'CM-13': '`CMM_CODE_GROUP_COLUMN` (새 테이블)', 'CM-14': '`CMM_CODE_GROUP_COLUMN` `CHECK_CONSTRAINT_YN`',
 'CM-15': '도메인 정책 그룹 `{도메인}_POLICY`', 'CM-16': '정책값 변경과 업무 행 사본', 'CM-17': '정책 그룹 `ATTR1_VAL`~`ATTR5_VAL`, `POLICY_UNIT`',
 'CM-18': '6개 도메인 정책값 행', 'CM-19': '관리자 화면·Flyway 변경 경로, `CMM_CODE` `ADMIN_VALUE_EDIT_YN`', 'CM-20': '`SYS_DATA_CHANGE_LOG`',
 'CM-21': '시스템 컬럼 `CREATED_AT`·`UPDATED_AT`', 'CM-22': '두 테이블 삭제 방식', 'CM-23': '`CMM_CODE_GROUP` `USE_YN`', 'CM-24': '세 테이블 차수, 시드 차수',
 'CM-25': '시스템 컬럼, `ROW_VER`',
 'CM-26': '도메인 정책 그룹 값 행 (값 없는 정책)', 'CM-27': '`ORDER_POLICY` 결제 수단별 결제 기한', 'CM-28': '회원 `MEMBER_POLICY` 결제 실패 3개, `PAYMENT_POLICY`',
 'CM-29': '`STOCK_POLICY` 감시 기준값 3개', 'CM-30': '`POLICY_UNIT` 값',
 'CM-31': '`POLICY_UNIT` `PERCENT` 값 표기', 'CM-32': '두 테이블 `AUTO_INCREMENT` 시작값', 'CM-33': '`ATTR_VALUE_TYPE` `TIME`',
 'CM-34': '도메인 정책 그룹 값 칸 (구현 설정값)', 'CM-35': '`POLICY_UNIT` 값',
 'CM-36': '`ORDER_POLICY` 기본 배송비·반품 배송비 키', 'CM-37': '`ORDER_POLICY` 주문 목록 기본 조회 기간 키', 'CM-38': '`POLICY_UNIT` 값 `MEGABYTE`',
}
REF = {
 'CM-1': '`common/data.py`에 그룹 `CMM_CODE_GROUP`·값 `CMM_CODE` 두 테이블. 회원 공통코드 생성기(`cmm/cmm.py`) 앞쪽의 Oracle 시절 초안을 옮겨 고쳤다(반영 방법 R-A A).',
 'CM-2': '값 테이블에 `CODE_GROUP_CD` 유지, 그룹 UK (`CODE_GROUP_ID`, `CODE_GROUP_CD`), 값 복합 FK → 그 UK, 값 UK (`CODE_GROUP_CD`, `CODE_CD`).',
 'CM-3': '`OWNER_DOMAIN_CD` 값 19개(`CMM` 포함, 새 그룹 `OWNER_DOMAIN`), 설명에 "결정 번호 계열" 뜻. 두 도메인 이상이 쓰는데 소유가 도메인인 그룹 11개(1024, 1059, 1062, 1088, 1090, 1092, 1141, 1142, 1245, 1324, 1327)는 적용 대상 목록(정책명세)에 두고 각 도메인을 다시 열 때 고친다(R-B B).',
 'CM-4': '코드 `VARCHAR(50)` BIN, 한글 이름 50, 영문 이름 100, 값 설명 500, 그룹 설명 1000(글자). 7개 도메인 값을 센 결과 가장 긴 값은 코드 41자, 한글 26자, 영문 51자, 설명 483자로 넘는 값 없음. 그룹 설명은 CM-13 A로 쓰는 컬럼 목록이 빠져도 1000자를 유지했다.',
 'CM-5': '`SORT_SN` UK 없음, 같으면 `CODE_CD` 순, IX (`CODE_GROUP_CD`, `SORT_SN`) 유지. 공통 그룹 값은 10 단위. 6개 도메인 시드의 10 단위는 각 도메인을 다시 열 때(R-B B).',
 'CM-6': '시군구 `ATTR1_VAL` = 시도 코드는 그대로. 그룹 행 `ATTR1_TYPE_CD` = `CODE`, `ATTR1_REF_GROUP_CD` = `SIDO`로 적는 것은 회원을 다시 열 때(R-B B).',
 'CM-7': '`ATTR1_VAL`~`ATTR5_VAL` `VARCHAR(200)`, 그룹 `ATTR1_NM`~`ATTR5_NM` `VARCHAR(50)`.',
 'CM-8': '그룹에 `ATTRn_TYPE_CD`·`ATTRn_REF_GROUP_CD` 10개, 코드 형식이면 참조 그룹 필수 CHECK 5개. 형식 값 목록은 새 그룹 `ATTR_VALUE_TYPE`(`CMM`). 반영 때 출고 마감 시각 같은 시각 값을 담으려고 `TIME`을 더함(확인 사항 Q1).',
 'CM-9': '두 테이블 PK 설명에 "시드는 생성기 번호를 직접 넣음". 공통 그룹 번호는 `common/cmm.py`가 WMS 블록 뒤(그룹 1541~, 값 102301~)에서 고정 번호로 받는다.',
 'CM-10': '`AUTO_INCREMENT` 시작값 그룹 9001, 값 900001(PK 설명). `common/cmm.py`에 "설계 블록 < 9001·900001" 검사.',
 'CM-11': '시스템 컬럼 `CREATED_BY` 설명에 `SYSTEM` + `FLYWAY:{버전}`. 시드 파일 단위는 정책명세 "시드" 조.',
 'CM-12': '값 테이블 설명과 정책명세 "코드 값 검증" 조: 저장 때 앱 검사(새 선택은 `USE_YN = Y`만), 매일 검증은 사용 여부와 관계없이 그룹에 없는 값을 찾고 알림만.',
 'CM-13': '새 테이블 `CMM_CODE_GROUP_COLUMN`(그룹 FK, 테이블·컬럼 물리명, UK (테이블, 컬럼)). 그룹 설명에는 쓰는 컬럼을 적지 않음. 시드 행은 공통 생성기가 각 도메인 단일 출처를 읽어 만드는 것으로 정함(R-B B, 행 만들기는 DDL·시드 만들 때).',
 'CM-14': '`CHECK_CONSTRAINT_YN`을 그룹 행에서 연결 행으로 옮김. 정책명세에 `information_schema.CHECK_CONSTRAINTS` 대조와 `IN (…)` 꼴 규칙.',
 'CM-15': '정책 그룹은 도메인마다 `{도메인}_POLICY`, 소유는 그 도메인. 회원 `MEMBER_POLICY` 그대로. 그룹 행 만들기는 정책값 목록 확인 뒤(R-C A).',
 'CM-16': '값 행 덮어쓰기, 전·후 값은 `SYS_DATA_CHANGE_LOG`, 과거 판단 설명이 필요한 정책은 업무 행 사본(OC-188 A, IC-111 A). 정책명세 "정책값" 조.',
 'CM-17': '정책 그룹 `ATTR1`~`ATTR5` 배치를 값 행 `ATTRn_VAL` 설명과 정책명세에. 단위 그룹 `POLICY_UNIT` 값 10개(`common/cmm.py`). 회원 `MEMBER_POLICY` 단위를 코드로 바꾸는 것은 회원을 다시 열 때(R-B B).',
 'CM-18': '정책값 목록은 R-C A대로 대화로 보여 드리고 확인을 받은 뒤 만든다(지금 문서에는 없음, 정의서 확인 사항 Q3).',
 'CM-19': '값 테이블에 `ADMIN_VALUE_EDIT_YN`(기본 Y). 정책명세 "변경 경로" 조.',
 'CM-20': '정책명세 "변경 이력" 조(`SYS_DATA_CHANGE_LOG`는 SYS 도메인에서 설계), 시스템 컬럼 `UPDATED_BY` 설명에 `FLYWAY:{버전}`.',
 'CM-21': '컬럼 없음. 시스템 컬럼 `UPDATED_AT` 설명과 정책명세에 캐시 다시 읽기 규칙.',
 'CM-22': '세 테이블 중 그룹·값은 삭제 없음(논리 삭제 컬럼 없음), `SYS_RESERVED_KEY` 쓰지 않음. 선행 4의 예외로 정의서 삭제 방식 칸과 정책명세에.',
 'CM-23': '그룹 `USE_YN` 설명과 정책명세에 "새 선택 = 그룹 Y이고 값 Y".',
 'CM-24': '세 테이블 `PHASE` 1차, 차수 칸은 1차·2차만. 시드 차수 규칙은 정책명세 "시드" 조. 확정 칸은 비움.',
 'CM-25': '시스템 컬럼 6개, 그룹·값에 `ROW_VER`(`INT` 기본 0), 연결 테이블은 행 버전 없음.',
 'CM-26': '값이 없는 정책도 행을 만들고 `ATTR1_VAL`은 비움, 설명 끝에 [미정], 정의서 확인 사항에 그룹별 [미정] 키 수. 원본에 예시로만 나온 값은 값 칸에 넣고 [예]로 표시.',
 'CM-27': '`ORDER_POLICY`에 결제 수단 6개(회원 1164 `PAYMENT_METHOD` 값: 카드, 원클릭, 간편결제, 가상계좌, 계좌이체, 휴대폰)마다 `PAYMENT_DUE_{수단}` 키. 목록의 한 줄 "(수단별)"이 6행이 되어 주문 30개.',
 'CM-28': '`PAYMENT_FAIL_WINDOW`(1 HOUR)·`PAYMENT_FAIL_LIMIT`(5 COUNT)·`PAYMENT_RESTRICTION_PERIOD`(24 HOUR)를 `PAYMENT_POLICY`에 같은 키·값으로 더함(결제 29개). 회원 `MEMBER_POLICY`의 세 행 삭제는 회원을 다시 열 때(R-B B, 정책명세 넘김 사항).',
 'CM-29': '`INSPECTION_BACKLOG_DAYS`·`STALE_HOLD_DAYS`·`RESTOCK_DEMAND_COUNT`를 `STOCK_POLICY`에. 재고 원본의 "예외 유형 `ATTR`" 문장 고침은 재고를 다시 열 때(정책명세 넘김 사항).',
 'CM-31': '`POLICY_UNIT` `PERCENT` 값 설명을 "퍼센트 숫자(30% = `30`, 소수 첫째 자리까지, 0~100), 계산할 때 100으로 나눔"으로, 정책명세 정책 그룹 조 단위 항 끝 문장. `CONFIRM`의 `PERCENT` 항목을 뺌. `PERCENT`를 쓰는 값 2개(결제 기타 실패 사유 비율, 회원 반품 남용 검토 반품률)는 [미정] 그대로.',
 'CM-32': '그룹 9001·값 900001 그대로, 그룹 테이블 PK 설명과 정책명세 항 근거에 CM-32 A, `CONFIRM`의 시작값 항목을 뺌. `common/cmm.py`의 설계 블록 assert는 그대로.',
 'CM-33': '`ATTR_VALUE_TYPE` `TIME` 유지(`HH:MM`, 24시간), 정책명세 형식 항 끝 문장. `CONFIRM`의 `TIME` 항목과 정책명세 확인 사항의 `TIME` 문장을 뺌.',
 'CM-34': '구현 설정값 14개를 값 칸에 넣고 [예](예시 값 여부 Y)로 표시, 설명 끝에 "값은 구현 IM-n A 설정값 [예] (CM-34 A)": 주문 `PAYMENT_DUE_DEFAULT` 30분(IM-49 A), 결제 `PG_APPROVAL_TIME_LIMIT` 10분·`APPROVAL_PENDING_TIMEOUT` 2분·`ORDER_PAYMENT_ATTEMPT_MAX` 10회(IM-59 A), `INQUIRY_INTERVAL` 1분·`INQUIRY_MAX_COUNT` 10회·`WEBHOOK_RETRY_MAX` 5회·`WEBHOOK_RETRY_INTERVAL` 1분·`WEBHOOK_PROCESS_TIMEOUT` 5분·`WEBHOOK_DEDUP_RULE_VER` `TOSS_HASH_V1`(IM-77 A), '
  '`CANCEL_RETRY_MAX` 3회·`CANCEL_RETRY_INTERVAL` 5분·`CANCEL_RESPONSE_WAIT` 1분·`REFUND_REQUEST_CLAIM_TIMEOUT` 5분(IM-93 A). 이미 [예]였던 무료배송 5만 원·남은 수량 표시 5개는 그대로. 정책 그룹에 키가 없는 구현 설정값(기본 배송비 3,000원 IM-48 A, 단순 변심 반품 배송비 3,000원, 회원 리프레시 토큰 수명 14일, 고객 주문 목록 기본 조회 3개월)은 반영 뒤 목록으로 알리고 따로 묻는다.',
 'CM-35': '`POLICY_UNIT` 끝에 `MULTIPLE`(배, 102338, 기존 번호 그대로). 회원 `MEMBER_POLICY.RESTOCK_SEND_MULTIPLIER` 단위 칸 `MULTIPLE`, [확인 필요: 공통코드 단위 추가]를 지움(`cmm/cmm.py` `_UNIT`).',
 'CM-36': '`ORDER_POLICY`에 `BASE_DELIVERY_FEE`(3,000 원 [예], 구현 IM-48 A)·`RETURN_DELIVERY_FEE`(3,000 원 [예], 편도)를 무료배송 기준 뒤에 더함. 번호는 그룹 값 자리가 차서 정책 값 블록 끝 102422·102423(`common/data.py` `POLICY_LATE`, 기존 번호 그대로). '
           '주문 `BASE_DELIVERY_FEE_AMT`·`RETURN_DELIVERY_FEE_AMT` 설명과 주문 정책명세 배송비 항에 키.',
 'CM-37': '`ORDER_POLICY`에 `ORDER_LIST_DEFAULT_PERIOD`(3 개월 [예], 최대 조회 기간 이하는 앱 검사)를 최대 기간 앞에 더함. 번호 102424. 최대 기간 행 설명과 주문 정책명세 주문 목록 항에 키.',
 'CM-38': '`POLICY_UNIT` 끝에 `MEGABYTE`(메가바이트, 102339, 공통 블록 남은 자리, 기존 번호 그대로, 단위 12 → 13개). 고객센터 `INQUIRY_POLICY.INQUIRY_ATTACHMENT_MAX_SIZE` 단위 칸 `MEGABYTE`, [확인 필요]를 지움(고객센터 CL-72 반영 칸 [보완], 고객센터 정책명세 넘김(공통코드) 줄 [반영]).',
 'CM-30': '`POLICY_UNIT`에 `SECOND`(초)를 끝에 더함(기존 번호 그대로). 배송 `WAYBILL_LOCK_WAIT_SECONDS`가 씀, 회원 `REFRESH_TOKEN_REUSE_GRACE_PERIOD`는 회원을 다시 열 때.',
}

def _sections(md):  # "### CM-n 제목" 단위로 나눔 (다음 ### 또는 --- 앞까지)
    out = []
    for m in re.finditer(r'^### (CM-\d+)\.? ([^\n]+)\n(.*?)(?=^### |^---|\Z)', md, re.S | re.M):
        out.append((m.group(1), m.group(2).strip(), m.group(3).strip()))
    return out
def _opts(body):
    rows = [l for l in body.split('\n') if l.startswith('| ')]
    if not rows:  # 표 없는 확인 질문 (CM-30)
        o = [(m.group(1), m.group(2).strip(), '', '') for m in re.finditer(r'^- \*\*([A-C]):\*\* (.+)$', body, re.M)]
        assert o, body[:80]
        return o
    assert rows[0].startswith('| 기호') or rows[0].startswith('| | 방식') or rows[0].startswith('| 안 '), body[:80]  # "| 안 "은 2026-12-10 CM-38
    o = []
    for l in [r for r in rows[1:] if not re.match(r'^\|\s*-', r)]:
        c = [x.strip() for x in l.strip().strip('|').split(' | ')]
        assert len(c) == 4, l
        o.append((c[0].strip('*'), c[1], c[2], c[3]))
    return o
def _rec(body):
    m = re.search(r'^\*\*추천:? ([A-C])\.\*\*(.*)$', body, re.M)
    return m.group(1), m.group(2).strip()
def _why(body):  # 무엇을 정하나·예시 원문 (표와 추천 줄은 따로)
    b = re.split(r'\n\| 기호|\n\| \| 방식|\n\| 안 |\n- \*\*A:\*\*', body)[0].strip()
    return b

C = []
_first = {}
GNAME = {9: '정책값 목록', 10: '구현 전 점검 3번 그룹 2', 11: '구현 넘김 받기', 12: '구현 넘김 후속', 13: '운영 기반 넘김 받기'}
for g in [1, 2, 3, 4, 5, 6, 7, 9, 10, 11, 12, 13]:
    md = ORIG[g]; secs = _sections(md)
    ans = [x.strip().upper() for x in (ANS[g].split('/')[1].split(',')[:3] if g == 10 else ANS[g].split(','))]
    assert len(secs) == len(ans), (g, len(secs), ans)
    head = md.split('### CM-')[0].strip()
    for k, ((no, ti, body), a) in enumerate(zip(secs, ans)):
        rec, rs = _rec(body)
        why = _why(body)
        if k == 0:
            pre = f'[그룹 {g} 질문 메시지 앞부분 원문]\n{head}\n\n[질문 원문]\n'
            if g == 9:
                pre = ('경위: 반영 방법 R-C A대로 테이블 반영(R-A) 뒤 6개 도메인 원본(정의서 단일 출처, 정책명세)의 "정책값" 문장을 모아 목록과 질문을 냈다. '
                       '처음에는 영어로 냈고 사용자 지시 "한국말로 해라"로 같은 내용을 한국어로 다시 냈다. 아래는 다시 낸 한국어 메시지 원문이고, 답 "a, a, b, a, a"는 이 메시지에 받은 것이다.\n\n'
                       f'[질문 메시지 앞부분 원문 (정책값 목록)]\n{head}\n\n[질문 원문]\n')
            if g == 10:
                pre = ('경위: 1차 확정 칸 정리(C-253 등) 커밋 뒤 사용자 "다음 작업 제안해" → 제안 A(정하지 않은 DB 항목, 구현 전 점검 3번)·B(범위 표기) → "ab" → 도메인 `CONFIRM`에서 지금 답할 수 있는 1차 DB 질문 8개를 두 그룹으로 냄(reviewelio24 계정, 2026-12-05). '
                       '처음 답 "a, a, a, a, a, a, a"는 7개라 빠진 질문을 되물었고, 다시 받은 답 "a, a, a, a / a, a, a, a"로 반영했다. 그룹 2의 CM-31~CM-33이 공통코드 결정이고 AD-22는 관리자 결정 기록에 있다.\n\n'
                       f'[질문 메시지 앞부분 원문]\n{head}\n\n[질문 원문]\n')
            if g == 11:
                pre = ('경위: 2026-12-07 choineiu24 계정. 통합 뒤 넘김 정리 커밋 뒤 사용자 "다른 계정 검토하고 다음 작업 제안해(구현 제외)" → 제안 A(구현 넘김 받기) "a" → 질문 6개 3개 그룹(재고 IC-518·IC-519, 결제 PYC-208·공통 CM-34, 배치 BT-45·공통 CM-35)과 추가 질문 3개(재고 IC-520~IC-522), '
                       '답 "b, a," / "a, a" / "a, a" / "a, a, a". CM-34는 그룹 2의 둘째, CM-35는 그룹 3의 둘째 질문이라 답은 둘 다 A. 원문 전체는 `tools/pdfgen/handoff/orig_2026-12-07b.md`.\n\n'
                       f'[질문 목록 원문]\n{head}\n\n[질문 원문]\n')
            if g == 13:
                pre = ('경위: 2026-12-09~10 wyffashion 계정. 고객센터 마무리 커밋(`6915c91`) 뒤 사용자 "다음 작업 제안 (구현 제외)" → 제안 A(넘김 받기 1: 전시·리뷰·고객센터가 운영 기반에 넘긴 줄) "a" → 질문 17개 3개 그룹(그룹 1 시스템 SY-56~SY-61, 그룹 2 배치 BT-46~BT-48·공통 CM-38·관리자 AD-30~AD-31, 그룹 3 알림 NT-44~NT-48), '
                       '답 "a, a, a, a, a, a" / "a, a, a, a, a, a" / "a, a, a, a, a", 모두 추천안. CM-38은 그룹 2의 넷째 질문이라 답은 A. 원문 전체는 `tools/pdfgen/handoff/orig_2026-12-10.md`.\n\n'
                       f'[질문 목록 원문]\n{head}\n\n[질문 원문]\n')
            if g == 12:
                pre = ('경위: 2026-12-07 choineiu24 계정. 구현 넘김 받기 커밋(`983be4e`) 뒤 사용자 "다음 작업 제안해" → 제안 A(작은 넘김 정리: 키 없는 구현 설정값 4개, 회원 C-252 사이즈 표기, 시스템 넘김 줄) "a" → 질문 5개 2개 그룹(공통 CM-36·CM-37, 회원 C-277·C-278, 시스템 SY-55), '
                       '답 "a, a, a" / "c," → 빠진 질문 5를 되물어 "a". CM-36·CM-37은 그룹 1의 첫째·둘째 질문이라 답은 둘 다 A. 원문 전체는 `tools/pdfgen/handoff/orig_2026-12-07c.md`.\n\n'
                       f'[질문 목록 원문]\n{head}\n\n[질문 원문]\n')
            if g == 1:
                pre = ('경위: 사용자 질문 "커밋 할것도 없나?" → "프론트엔드 백엔드 진행 전에 마무리 안 된거 체크해봐. 다른 계정 진행 중인거 체크해서.." → 남은 일 점검(4번 = 설계 없는 공통·관리자·시스템·배치·알림 테이블) → '
                       '"4번부터 하자" → 공통코드 패턴 검토(아래 원문) → "다음 진행" → 결정 단계 그룹 7개로 질문. 그룹마다 답을 받고, 25개 답을 모두 받은 뒤 반영 방법(R-A~R-C)을 물어 한 번에 반영했다.\n\n'
                       '[패턴 검토 원문 (2026-12-05)]\n' + ORIG[0].strip() + '\n\n' + pre)
            why = pre + why
            _first[g] = no
        else:
            why = f'{GNAME.get(g, f"그룹 {g}")}의 앞부분 원문은 {_first[g]} 경위.\n\n[질문 원문]\n' + why
        C.append((no, ti, TARGET[no], why, _opts(body), rec, rs, a, f'{GNAME.get(g, f"그룹 {g}")} 답 "{ANS[g]}" ({no} {a})' + (', 추천안' if a == rec else ''), REF[no]))
# 2026-12-12 배송 사고 넘김 받기 (CM-39). 질문 원문은 handoff/orig_2026-12-12c.md (reviewelio24 계정)
sys.path.insert(0, os.path.join(HERE, '..', 'handoff'))
from q1212c import entry as _h1212c
C.append(_h1212c('CM-39', '`DELIVERY_POLICY` 배송 사고 감시 일수 키 3개',
  '`DELIVERY_POLICY`에 `ACCIDENT_NOTICE_ALERT_DAYS` 3, `ACCIDENT_SUPPLEMENT_ALERT_DAYS` 2, `ACCIDENT_LIABILITY_ALERT_DAYS` 30(단위 `DAY`, [예], 2차). 번호는 정책 값 블록 끝 102425~102427(`common/data.py` `POLICY_LATE`), 기존 번호 그대로. 배송 정책값 표의 [미정]을 [예]로. 배송 정책명세 넘김(공통코드) 줄 [반영]. 결제 `INQUIRY_MAX_COUNT` 쓰는 테이블에 예치금 출금 요청을 더함(결제 PYC-215 A).'))
# 2026-12-13 1차 설계에 남은 빈 곳 메우기 (CM-40). 질문 원문은 handoff/orig_2026-12-13-p1gap.md (reviewelio24 계정)
from q1213p1gap import entry as _h1213p
C.append(_h1213p('CM-40', '정책 그룹 값 칸: `ADMIN_POLICY`, `SYSTEM_POLICY`, `NOTIFICATION_POLICY`, `BATCH_POLICY`, `ORDER_POLICY`, `STOCK_POLICY`, `PRODUCT_POLICY`',
  '26개의 `ATTR1`을 구현 설정값 [예]로 채움(관리자 8, 시스템 6, 알림 4, 배치 3, 주문 2, 재고 2, 상품 1, 설명에 구현 결정 번호). 남은 [미정]: 공통 정책 그룹 39개, 시스템 10개, 관리자·배치·알림 0개. 상품 `PRODUCT_POLICY`는 값 칸을 공통 정책 그룹과 같은 5칸으로 맞추고 새 키 `NOTICE_REGULATION_REVISION_DT`(2023-12-29, 형식 `DATE`, 번호 102035)를 더함. '
  '기록 주: 질문에서 새 키 2개라고 했으나 출고 누락 재발송 목표 일수는 이미 원인 코드 `MISSING_RESHIP`의 `ATTR1`이 맡기로 정해져 있어(CM-29 A, 배송 DC-54 A) 새 키를 만들지 않고 그 칸에 2 [예]를 적음. 그래서 정책 키는 1개만 늘었다. 관리자·배치·알림 공통코드 문서도 [예]를 표시. 기존 번호 그대로.'))
# 2026-12-13 1차 정책값 [미정] 정하기 (CM-41~CM-51, hotshin24 계정). 질문 원문은 handoff/orig_2026-12-13-policy.md
from q1213pol import entry as _h1213pol
C.append(_h1213pol('CM-41', '`ORDER_POLICY` `PAYMENT_DUE_*` 6개', '카드·원클릭·간편결제·계좌이체·휴대폰 30분, 가상계좌 1,440분(2차, PG 입금 기한 이하). 1차 결제 수단은 카드·간편결제(구현 IM-55 A)라 1차 동작은 지금(기본 30분)과 같다.'))
C.append(_h1213pol('CM-42', '`ORDER_POLICY.EXPIRED_ORDER_RETENTION`', '30일.'))
C.append(_h1213pol('CM-43', '`ORDER_POLICY.MIN_PAYMENT_AMOUNT`', '1,000원. 0원 결제는 2차 적립금 결제 때 정한다는 문장과 [확인 필요: PG 계약 최소 금액]을 설명에.'))
C.append(_h1213pol('CM-44', '`ORDER_POLICY.RESALE_DETECT_QTY`·`RESALE_DETECT_PERIOD`', '7일 동안 같은 스타일 10개. 표시만 하고 주문은 막지 않음(관리자 확인)을 설명에.'))
C.append(_h1213pol('CM-45', '`ORDER_POLICY.ORDER_LIST_MAX_PERIOD`', '한 번에 12개월, 시작일은 최근 5년 안(전자상거래법 기록 보존 5년), 넘으면 400을 설명에.'))
C.append(_h1213pol('CM-46', '`DELIVERY_POLICY.SHIP_CUTOFF_TIME`', '14:00. [확인 필요: 택배사 계약 집화 시각]을 설명에.'))
C.append(_h1213pol('CM-47', '`DELIVERY_POLICY.SHIP_DUE_APPROACHING_HOURS`', '24시간.'))
C.append(_h1213pol('CM-48', '`DELIVERY_POLICY.DISPATCH_STALLED_HOURS`·`CANCEL_STALLED_HOURS`', '출발 대기 정체 24시간, 취소 확인 지연 4시간.'))
C.append(_h1213pol('CM-49', '`STOCK_POLICY.INSPECTION_BACKLOG_DAYS`·`RESTOCK_DEMAND_COUNT`', '검수 대기 적체 3일, 재입고 수요 30건.'))
C.append(_h1213pol('CM-50', '`PAYMENT_POLICY.FAILURE_OTHER_RATE_ALERT`', '10%. 그날 실패가 20건 미만이면 판단하지 않음을 설명에. 이로써 1차에 쓰는 공통 정책 그룹 [미정]은 0개, 남은 [미정] 21개는 2차 값이다.'))
C.append(_h1213pol('CM-51', '정책 그룹 값 칸 [예] 표시: 공통 `ORDER_POLICY`·`DELIVERY_POLICY`·`STOCK_POLICY`, `ADMIN_POLICY`, `SYSTEM_POLICY`, `BATCH_POLICY`, `NOTIFICATION_POLICY`, `STAT_POLICY`', '[예] 42개를 지금 값으로 확정: 주문 7, 재고 9, 배송 사고 3(`common/data.py` 정책 그룹 뒤 후처리 `_CM51`), 관리자 8·배치 3·알림 4(설명의 "[예]"), 시스템 6(`sys/data.py` 후처리), 통계 2(`stat/data.py`·`stat/cmm.py`). 결제 14개는 PG 계약을 확인할 때까지 [예] 그대로. 관리자·배치·알림·통계 `CONFIRM` "정책값" 항목을 닫음(통계는 지움), 공통코드 `CONFIRM` 정책값 두 항목 문장을 고침. 기록 주: 상품 `PRODUCT_POLICY`의 [예](CM-40 A로 적은 기본 최대 할인율 등)와 시스템의 오래된 [예] 3개(인증번호 행 보관 7일, 회원 상태 이력 3년, 접속 기록 점검 주기 1개월)는 질문 때 센 42개에 들지 않아 그대로 둔다.'))
# 2026-12-13 공통코드 법률 검토 (CM-52~CM-53, choineiu24 계정). 질문 원문은 handoff/orig_2026-12-13-cmlaw.md (handoff/q1213cmlaw.py)
from q1213cmlaw import entry as _h1213cm
C.append(_h1213cm('CM-52', '`STOCK_POLICY.CORPORATE_TAX_FILING_DUE`',
 '값 `03-31` → `04-30`(외부감사 법인 신고기한 연장 1개월, 법인세법 60조 7항, 가장 늦은 기한), 설명과 [확인 필요: 세무]. 재고 원장·사은품·운영자재 원장 보존 칸 3곳, 재고 정책명세 원장 보관 항, 배송 정책명세 비주문 출고 예시(2033년 4월 말). '
 '구현 계정 넘김: `V16__dlv_batch_events.sql`이 03-31을 상수로 씀(정책값으로 읽거나 04-30으로). 1차 공통코드 시드는 아직 없음.'))
C.append(_h1213cm('CM-53', '`ORDER_POLICY.EXPIRED_ORDER_RETENTION`, 주문 정책명세 결제 만료 주문 조',
 '30일 삭제 그대로. 정책값 설명과 주문 정책명세 결제 만료 주문 항 끝 문장에 해석(결제 전 만료 주문은 대금결제·공급이 없고 청약 수신 확인 전이라 전자상거래법 시행령 6조 1항 5년 보존 대상이 아님)과 [확인 필요: 법무]. 주문결정 3-5 A 그대로, 구현 그대로.'))
# 2026-12-13 결제 정책값 [예] 확정 (CM-54~CM-55, choineiu24 계정). 질문 원문은 handoff/orig_2026-12-13-cmpay.md (handoff/q1213cmpay.py)
from q1213cmpay import entry as _h1213cp
C.append(_h1213cp('CM-54', '`PAYMENT_POLICY` 구현 설정값 13개 (승인 3, 조회 2, 취소 4, 웹훅 4)',
 '13개 모두 지금 값으로 확정, [예] 표시를 지우고 근거에 CM-54 A(`common/data.py` `_cm54`, CM-51 A와 같은 방식). 공통코드 정책명세 정책값 항. 구현 설정값은 그대로라 구현 계정에 넘길 일 없음.'))
C.append(_h1213cp('CM-55', '`PAYMENT_POLICY.POINT_RESTORE_GRACE_DAYS`',
 '30일로 확정, [예] 지움(2차 적립금 원장이 씀). 이로써 공통코드 정책 그룹에 [예]가 남지 않음(`common/data.py`에 assert).'))
# 2026-12-16 공통코드·정책값 구현 (CM-56, bellashoes24 계정 질문, hotshin24 계정 반영). 질문 원문은 handoff/orig_2026-12-16-code.md (handoff/q1216code.py)
from q1216code import entry as _h1216, RANGES as _R1216
C.append(_h1216('CM-56', '8개 도메인 정책 그룹 `ATTR4_VAL`·`ATTR5_VAL` (허용 최소·최대), `ADMIN_VALUE_EDIT_YN`',
 '허용 범위 표를 내어 확인받음(답 "a", 범위 원문은 아래). 단일 출처 새 `util/policy_range.py`(`RANGE` 89개, 화면 수정 금지 `EDIT_N` 31개: 삭제에 쓰는 보관 기간 구현 IM-571 B, 업무 CHECK와 같은 숫자 CM-19 A, 웹훅 중복 방지 규칙 버전·재가입 혜택 제한은 반영 때 더함)를 '
 '회원 `cmm/cmm.py`, 공통·관리자·시스템·배치·알림·통계 `data.py`가 읽어 정책값 설명 끝·최소·최대 칸에 넣고, 공통코드 시드(`ddl/codes.py`, V18~V25)가 `ATTR4_VAL`·`ATTR5_VAL`·`ADMIN_VALUE_EDIT_YN`으로 넣음. '
 '앱은 기동 때와 관리자 정책값 수정 때 같은 범위로 거부(400 `POLICY_VALUE_INVALID`, 구현 IM-569 A·IM-572 A), 매일 검증 `SYS_CODE_DAILY_CHECK`가 SQL로 바꾼 값도 찾음(구현 IM-566 A). 기존 코드 번호 그대로.\n\n[허용 범위 제안 원문]\n' + _R1216))
# 2026-12-20 배포 전 명명 표준화의 코드 문자열 변경 (CM-57, ddh096200 계정, 상품 컬럼명 NS-53 질문 2 A의 후속). 질문·답 원문은 handoff/orig_2026-12-20-cm57.md
_O57 = open(os.path.join(HERE, '..', 'handoff', 'orig_2026-12-20-cm57.md'), encoding='utf-8').read()
_RULE57 = ('정식 배포 전(IM-4 A 기준) 명명 표준화 과정에서는 업무 뜻이 같은 공통코드 그룹 코드와 코드 값을 바꿀 수 있다. 그룹 ID와 코드 ID는 그대로 둔다. '
  '영문·한글 표시명과 설명은 필요하면 함께 고친다. 관련 정의서, 공통코드 생성기, 제약조건, 시드, 프로그램, 시험 데이터를 함께 맞춘다. '
  'CM-19 A의 코드 문자열 변경은 정식 배포 전 명명 표준화에서만 허용한다. 정식 배포 뒤에는 CM-22 A에 따라 기존 코드 문자열을 바꾸거나 재사용하지 않고, 표시명·설명 수정은 CM-19 A·CM-20 A를 따른다. 업무 뜻이 달라지면 새 코드를 발급한다.')
C.append(('CM-57', '정식 배포 전 명명 표준화에서는 공통코드 그룹 코드·코드 값을 바꿀 수 있음',
 '`SYS_CODE_GROUP.CODE_GROUP_CD`, `SYS_CODE.CODE_CD`, CM-19 A·CM-22 A',
 '경위: 명명규칙 NS-53(상품 1차 컬럼명) 질문 2 A로 상품 코드 그룹·값을 컬럼 이름과 함께 바꾸기로 했는데, 새 이름을 정하는 검토에서 공통코드 정의서의 "그룹 코드·값은 바꾸거나 재사용하지 않는다 (선행 4, CM-22 A)"와 부딪히는 것을 찾았다. '
 '회원 NS-50(값 `SOCIAL_LOGIN_EVENT` → `SOCIAL_ACCOUNT_EVENT`)도 같은 충돌이었다. 또 CM-19 A는 "코드 문자열 변경을 Flyway로만"이라고 해서 CM-22 A와 문서 안에서 어긋나 있었다. '
 '외부 검토 세 번(사용자가 전달)과 검토 보고 뒤 최종 승인 질문에 사용자가 "a"로 답했다. 같은 답으로 상품 코드 그룹 10개·값 6개의 새 이름도 확정했다(명명규칙 NS-53 보완).\n\n'
 '확정 문구: ' + _RULE57 + '\n\n[질문·답 원문 (외부 검토 전달, 검토 보고, 최종 승인 질문, 답)]\n\n' + _O57,
 [('A', 'CM-57과 16개를 모두 확정하고 기록함', '배포 전에 이름을 맞출 수 있고, 배포 뒤 불변 원칙은 그대로', '바꿀 때 시드·CHECK·프로그램·시험 데이터를 함께 고쳐야 함'),
  ('B', 'CM-57만 확정하고 16개는 보류', '정책만 먼저 정함', '상품 코드 그룹·값 이름이 컬럼 새 이름과 어긋난 채 남음'),
  ('C', '전체 보류', '지금 문서 그대로', 'CM-22 A와 NS-50·NS-53이 어긋난 채 남음')],
 'A', '외부 최종 검토도 A를 추천했다. 배포 전에는 코드를 바꾸는 비용이 가장 낮다.', 'A', '"a"',
 '공통코드 결정 기록에 CM-57을 더하고 CM-19 A·CM-22 A 반영 칸에 [보완]. 명명규칙 결정 기록 NS-53 비고에 코드 그룹 10개·값 6개의 새 이름, NS-50 비고에 CM-57 근거, 관계 표에 CM-19·CM-22. 공통 설계 규칙·DB 용어집. '
 '공통코드 정의서(`common/data.py` 설명), 공통코드 데이터·시드, Flyway, 프로그램은 사용자 지시로 고치지 않았다(실제 반영 때 함께). '
 '[적용] 2026-12-20 결제 1차(명명규칙 NS-71): 그룹 이름 7개 1363 `PAYMENT_CANCEL_STATUS` → `PAYMENT_REFUND_STATUS`, 1377 `IDENTITY_VERIFIER` → `PAYMENT_AUTHENTICATION_PROVIDER`, '
 '1378 `CARD_AUTHENTICATION_METHOD` → `PAYMENT_AUTHENTICATION_METHOD`, 1386 `PAYMENT_CANCEL_REASON` → `REFUND_EXECUTION_REASON`, 1387 `CANCEL_PROCESS_STATUS` → `PAYMENT_REFUND_PROCESS_STATUS`, '
 '1390 `CANCEL_MANUAL_CHECK_REASON` → `REFUND_MANUAL_CHECK_REASON`, 1392 `ACCOUNT_HOLDER_VERIFY_RESULT` → `ACCOUNT_HOLDER_VERIFICATION_RESULT`. '
 '값 6개: 1364의 `CANCEL_PENDING` → `REFUND_PENDING`, `CANCELED` → `REFUNDED`, `PARTIALLY_CANCELED` → `PARTIALLY_REFUNDED`, '
 '1386의 `OUT_OF_STOCK_CANCEL` → `OUT_OF_STOCK_REFUND`, `CUSTOMER_WITHDRAWAL_CANCEL` → `CUSTOMER_WITHDRAWAL_REFUND`, 1404의 `ISSUED` → `COMPLETED`. '
 '[적용] 2026-12-20 운영 기반 1차(명명규칙 NS-90): 그룹 이름 6개 1565 `REVOKE_REASON` → `REVOCATION_REASON`(역할 부여·담당 범위가 함께 쓰는 한 그룹, 나누지 않음), 1567 `PERMISSION_CHANGE_TYPE` → `ACCESS_RIGHT_CHANGE_TYPE`, 1568 `PERMISSION_CHANGE_REASON` → `ACCESS_RIGHT_CHANGE_REASON`, 1590 `RESERVED_KEY_TYPE` → `RETIRED_KEY_TYPE`, 1591 `RESERVE_REASON` → `RETIREMENT_REASON`, 1595 `VERIFICATION_INVALID_REASON` → `VERIFICATION_INVALIDATION_REASON`'
 '(`sys/data.py` 그룹 이름 직접 지정 키도 함께). 값 2종 3행: `LOGIN_FAIL_EXCEEDED` → `FAILED_ATTEMPT_LIMIT`(잠금 사유 102465, 접근 권한 변경 사유 102505, 비밀번호·2차 인증 연속 실패 한도 도달, 칸 20자 그대로), `CARRIER_HOLIDAY` → `COURIER_HOLIDAY`(102628). '
 '전체 303개 그룹과 겹치는 이름이 없고 그룹 구성이 그대로라 그룹 ID·값 ID와 늦은 코드 블록 번호가 밀리지 않는다. 정책 키 이름은 바꾸지 않았다. 아직 반영하지 않았다.\n\n'
 '[적용] 2026-12-20 배송 1차(명명규칙 NS-86): 그룹 이름 8개 1241 `REQUEST_REASON` → `SHIPMENT_REQUEST_REASON`, 1244 `AGREED_SUPPLY_BASIS` → `PROMISED_SUPPLY_BASIS`, 1250 `RESHIP_BASIS` → `RESHIPMENT_BASIS`, 1256 `WAYBILL_STATUS` → `SHIPMENT_WAYBILL_STATUS`, 1257 `RECEIPT_METHOD` → `DELIVERY_HANDOVER_METHOD`, 1260 `WAYBILL_MANUAL_CHECK_REASON` → `SHIPMENT_WAYBILL_MANUAL_CHECK_REASON`, '
 '1263 `RETURNED_QTY_STATUS` → `COURIER_RETURNED_QTY_STATUS`, 1264 `RETURN_ALLOCATION_BASIS` → `COURIER_RETURN_ALLOCATION_BASIS`. 값 글자 12종·행 16개: `INVOICE_ISSUED` → `WAYBILL_ISSUED`(101298, 101426), `INVOICE_CANCELED` → `WAYBILL_CANCELED`(101307), '
 '`RETURNING` → `COURIER_RETURNING`(101278, 101304), `RETURNED` → `COURIER_RETURNED`(101279, 101305), `RESHIP_WITHDRAWN` → `RESHIPMENT_REVOKED`(101255, 101425), `PRE_ORDER` → `PREORDER`(101240), '
 '`EXCHANGE_RESHIP`·`ACCIDENT_RESHIP`·`RETURNED_RESHIP`·`MISSING_RESHIP`·`REPAIR_RESHIP` → `EXCHANGE_RESHIPMENT`·`ACCIDENT_RESHIPMENT`·`COURIER_RETURN_RESHIPMENT`·`MISSING_ITEM_RESHIPMENT`·`REPAIR_RESHIPMENT`(101222~101226), `DISPATCH_CANCEL_WITHDRAWN` → `DISPATCH_CANCEL_REVOKED`(101414). '
 '주문 상품 상태 `RETURNED`(101561)는 고객 반품이라 그대로, `CLAIM_WITHDRAWN`·`CUSTOMER_WITHDRAWN`은 고객 지원 검토 때 정한다. 2차 추적 이벤트의 같은 그룹 칸 2개는 이름을 두고 재사용 목록으로 새 1차 칸을 가리켜 번호가 밀리지 않게 한다. '
 '정책 키 `DELIVERY_TARGET_DAYS_MISSING_RESHIP`이 그룹·값 글자를 읽으므로 함께 바꾼다. 그룹 ID·값 ID는 그대로이고 아직 반영하지 않았다.\n\n'
 '[적용] 2026-12-20 재고 1차(명명규칙 NS-76): 그룹 이름 1개 1478 `INBOUND_CLOSE_REASON` → `INBOUND_PLAN_CLOSE_REASON`(쓰는 컬럼 `INV_INBOUND_PLAN.INBOUND_PLAN_CLOSE_REASON_CD`). '
 '값 13개: 1478의 `PLAN_WITHDRAWN` → `PLAN_REVOKED`, `STOCK_LEDGER_REASON`의 `CUSTOMER_WITHDRAWAL_RETURN` → `CONSUMER_WITHDRAWAL_RETURN`(화면 글자 "고객 철회 반품" → "고객 청약철회 반품"), `DELAY_REASON`의 `SHIPPING_DELAY` → `CARGO_SHIPMENT_DELAY`, 1481의 `INTERNAL_RECON_*` 7개 → `INTERNAL_RECONCILIATION_*`(재고 예외 유형·대사 유형 두 컬럼이 같은 그룹), '
 '`GRADE_STANDARD_CHANGE_REASON`의 `CALC_RULE_CHANGE` → `CALCULATION_RULE_CHANGE`, 대사 `FAILURE_REASON`의 `COMPARE_TIMEOUT` → `COMPARISON_TIMEOUT`, `CANCELLED` → `CANCELED`. 공유 그룹 `PREORDER_SUSPENSION_REASON`은 위 상품 적용분이다. '
 '새 값이 30자를 넘어 대사 유형 칸 2개를 `VARCHAR(40)`으로 늘리기로 했다(정렬 그대로). 저장된 중복 방지 키 `WITHDRAW_RETURN:`·`WITHDRAW:`·`SCHED:` 형식은 바꾸지 않는다. '
 '그룹 ID와 값 ID는 모두 그대로이고, 확정만 했고 아직 반영하지 않았다.\n\n'
 '[적용] 2026-12-21 1차 공통코드 전수 검토(명명규칙 NS-96~NS-103): 새로 적용한 것은 그룹 이름 54개(확정 컬럼명을 따르는 7, 제시안 채택 18, 추가 29), 값 16행, 값 이름 재결정 1행이다. '
 '이미 적용한 그룹 32개·값 45행(NS-50, NS-53, NS-61, NS-71, NS-76, NS-86, NS-90)은 다시 세지 않는다. 재결정은 재고 대사 실패 사유 102227로 NS-76의 `CANCELED`를 `ABORTED`(관리자 중단)로 바꿨다. '
 '환불 사유 101997·101998 `CUSTOMER_WITHDRAWAL_REFUND`는 고객 취소와 청약철회를 함께 담아 그대로 둔다. 1차 전체로는 그룹 86개 변경·198개 유지, 값 61행 변경·1,765행 유지다. '
 '그룹 ID·코드 ID·`DCT_` 식별 코드는 모두 그대로이고, 확정만 했고 아직 반영하지 않았다.\n\n'
 '[적용] 2026-12-21 1차 정책 키(명명규칙 NS-104~NS-109): 정책 키는 정책 그룹의 코드값(`CODE_CD`)이라 같은 절차로 바꾼다. 정책 그룹 11개·키 116개 중 영문 키 29개, 한글명 46개, 설명 29개를 확정했다. '
 'NS-103에서 보류한 6개는 변경 5개, 유지 1개(`SHIP_DUE_APPROACHING_HOURS`). 정책값, 단위, 허용 범위(CM-56 A), 화면 수정 여부, 정책 그룹 ID와 코드 ID는 모두 그대로이고, 확정만 했고 아직 반영하지 않았다.'))
for _i, _c in enumerate(C):
    if _c[0] in ('CM-19', 'CM-22'):
        C[_i] = _c[:9] + (_c[9] + ' [보완] 2026-12-20 CM-57 A: 코드 문자열 변경은 정식 배포 전 명명 표준화에서만 허용하고(ID 유지), 배포 뒤에는 CM-22 A대로 바꾸거나 재사용하지 않으며 뜻이 달라지면 새 코드를 발급한다.',)
for _i, _c in enumerate(C):
    if _c[0] == 'CM-56':
        C[_i] = _c[:9] + (_c[9] + ' [변경] 2026-12-22 구현 IM-965 A로 화면 수정 금지 목록에 6개를 더해 31개에서 37개가 되었다: 1차에 앱이 읽지 않고 허용 범위도 없는 5개(`CASH_RECEIPT_WAIT_DAYS`, `RESTOCK_NOTIFY_MIN_QTY`, `DAILY_CLOSING_TIME`, `RESTOCK_DEMAND_COUNT`, `INBOUND_WAIT_DUE_DAYS`)와 '
                          '고시 개정 시행일 `NOTICE_REGULATION_REVISION_DT`. 허용 범위 표는 그대로다. '
                          '[변경] 2026-12-24 구현 IM-992 A로 9개를 더해 46개가 되었다: 1차에 앱이 읽지 않지만 허용 범위는 정해 둔 원클릭·가상계좌·계좌이체·휴대폰 결제 기한, `PAYMENT_RESTRICTION_PERIOD`, `ESCROW_REGISTRATION_RETRY_MAX`, `ESCROW_REGISTRATION_RETRY_INTERVAL`, '
                          '`REORDER_LEAD_DAYS_SALE`, `INSPECTION_BACKLOG_DAYS`. 범위와 값은 그대로 두고, 그 기능을 구현하는 차수에 수정 허용을 다시 검토한다.',)
assert [c[0] for c in C] == [f'CM-{i}' for i in range(1, len(C) + 1)]
# 반영 방법 질문 (번호 없이 기록 끝에)
RQ = []
for m in re.finditer(r'^### (R-[A-C]) ([^\n]+)\n(.*?)(?=^### |^---|\Z)', ORIG[8], re.S | re.M):
    RQ.append((m.group(1), m.group(2).strip(), m.group(3).strip()))
assert [r[0] for r in RQ] == ['R-A', 'R-B', 'R-C']

# 뒤에 바뀐 결정의 첫 쪽 변경 안내 (2026-12-25, 본문은 당시 기록 그대로 둔다)
CHANGED = {
 'CM-1': ('2026-12-06 도메인 통합 DG-4 A로 바뀜: 테이블 이름은 `SYS_CODE_GROUP`과 `SYS_CODE`다(뒤에 더한 연결 테이블은 `SYS_CODE_GROUP_COLUMN`). '
         '구조는 그대로다. 아래 본문은 당시 기록이다.'),
 'CM-3': ('2026-12-06 도메인 통합 DG-7 C로 바뀜: 여러 도메인이 함께 쓰는 그룹의 소유는 `CMM`이 아니라 `SYS`이고, 소유 도메인 값은 19개에서 10개가 됐다. 아래 본문은 당시 '
         '기록이다.'),
 'CM-17': ('그 뒤 단위가 늘었다: 2026-12-05 CM-30 A(초), 2026-12-07 CM-35 A(배), 2026-12-10 CM-38 A(메가바이트)로 13개다. 속성 배치는 그대로다. 아래 '
         '본문은 당시 기록이다.'),
 'CM-19': ('2026-12-16 구현 IM-571 B로 넓힘: 업무 CHECK와 같은 숫자뿐 아니라 삭제에 쓰는 보관 기간도 화면에서 고칠 수 없다. 2026-12-20 CM-57 A로 보완: 코드 문자열은 '
         '정식 배포 전 명명 표준화에서만 바꾼다. 아래 본문은 당시 기록이다.'),
 'CM-21': ('2026-12-16 구현 IM-570 A로 구체화: 다시 읽는 주기 1분은 정책값이 아니라 앱 설정값이고, 저장한 서버는 바로 다시 읽는다. 아래 본문은 당시 기록이다.'),
 'CM-34': ('2026-12-13 CM-51 A, CM-54 A로 바뀜: [예]로 표시한 구현 설정값을 모두 지금 값으로 확정했다. 아래 본문은 당시 기록이다.'),
 'CM-36': ('2026-12-13 CM-51 A로 확정: [예]이던 두 배송비 3,000원이 정책값이 됐다. 아래 본문은 당시 기록이다.'),
 'CM-37': ('2026-12-13 CM-51 A로 확정: [예]이던 3개월이 정책값이 됐다. 아래 본문은 당시 기록이다.'),
 'CM-39': ('2026-12-13 CM-51 A로 확정: [예]이던 3일, 2일, 30일이 정책값이 됐다. 아래 본문은 당시 기록이다.'),
 'CM-40': ('2026-12-13 CM-51 A와 상품 PC-349 A로 확정: [예]로 적은 값이 모두 정책값이 됐다. 출고 누락 재발송 목표 2영업일은 2026-12-19 배송 DC-233 A로 확정했다. '
         '아래 본문은 당시 기록이다.'),
 'CM-44': ('2026-12-19 구현 IM-851 B로 바뀜: 표시만 하지 않고 결제가 끝나면 주문을 자동으로 보류하며, 담당자가 확인하고 푼다. 7일과 10개는 그대로다. 아래 본문은 당시 기록이다.'),
 'CM-51': ('2026-12-13 CM-54 A, CM-55 A로 이어짐: [예]로 남겨 둔 결제 14개도 지금 값으로 확정했다. 아래 본문은 당시 기록이다.'),
 'CM-57': ('2026-12-21 1차 명명 표준화로 반영함: 아래에 "아직 반영하지 않았다"고 적힌 1차 이름은 그날 설계 원본, DDL, 시드, 프로그램에 모두 들어갔다. 아래 본문은 당시 기록이다.'),
}


if __name__ == '__main__':
    CSS = open(os.path.join(HERE, '..', 'ord', 'style.css'), encoding='utf-8').read().replace('size: A4 landscape', 'size: A4')
    CSS += '\ncode { overflow-wrap:anywhere; } .md td { overflow-wrap:anywhere; } .md table { margin:4px 0 6px; } .md ul { margin:2px 0 2px 16px; padding:0; } .md h3, .md h4 { font-size:9.6pt; margin:8px 0 3px; font-weight:400; color:#1f4e79; }'
    def il(s):
        s = html.escape(str(s)); p = s.split('`')
        s = ''.join(f'<code>{x}</code>' if i % 2 else x.replace('&lt;br&gt;', '<br>') for i, x in enumerate(p))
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
    done = sum(1 for c in C if c[7])
    b = ['<h1>공통코드 (CMM) 컬럼 검토 결정 (CM-1~CM-%d)</h1>' % len(C),
         f'<div class="meta">자체 브랜드 패션 온라인몰 DB 설계 · MySQL 8.4 LTS (MY-1~MY-14) · 2026-12-05 · {done}개 결정, {len(C)-done}개 답변 전 · 모두 추천안</div>',
         '<div class="box">공통코드 도메인의 테이블은 그룹 <code>CMM_CODE_GROUP</code>, 값 <code>CMM_CODE</code>, 그룹 사용 컬럼 <code>CMM_CODE_GROUP_COLUMN</code> 세 개다. '
         'CM-1~CM-25는 패턴 검토(축 7개, 세부 27개) 뒤 결정 단계에서 7개 그룹으로 물은 질문이다 (2026-12-05). 패턴 검토와 질문 목록 원문은 CM-1 경위 칸에 있고, 질문 원문은 대화에서 낸 메시지를 줄이지 않고 옮겼다. '
         '그룹 5 앞의 "먼저 바로잡을 점"(패턴 검토 축 5의 "정책값 위치를 정한 적 없음"이 틀렸다는 정정)은 CM-15 경위에 있다. 굵은 기호가 추천안이고, 추천은 참고용이다. 고른 안은 파란 행이다. '
         '반영 방법 질문 R-A~R-C는 기록 끝에 있다.</div>',
         '<h2>목록</h2><table><tr><th>번호</th><th>제목</th><th>대상</th><th>추천</th><th>선택</th></tr>']
    for c in C:
        b.append(f'<tr><td class="n">{c[0]}</td><td>{il(c[1])}</td><td>{il(c[2])}</td><td class="n">{c[5]}</td><td class="n">{c[7] or "답변 전"}</td></tr>')
    b.append('</table>')
    for (no, ti, tg, why, opts, rec, rs, sel, ans, ref) in C:
        b.append(f'<h2 class="t">{no}. {il(ti)}</h2>' + (f'<div class="box" style="border-color:#c00;color:#900">변경 안내: {il(CHANGED[no])}</div>' if no in CHANGED else '') + f'<table class="info"><tr><td>대상</td><td>{il(tg)}</td></tr><tr><td>경위·질문 원문</td><td>{md(why)}</td></tr></table>')
        b.append('<table><tr><th style="width:44px">선택지</th><th>방식</th><th>장점</th><th>단점</th></tr>')
        for (l, m, p, n) in opts:
            st = ' style="background:#e3eefb"' if l == sel else ''
            b.append(f'<tr{st}><td class="n"{" style=font-weight:700" if l == rec else ""}>{l}</td><td>{il(m)}</td><td>{il(p)}</td><td>{il(n)}</td></tr>')
        b.append(f'</table><p><b>추천: {rec}.</b> {il(rs)}</p>')
        b.append(f'<table class="info"><tr><td>선택</td><td>{sel or "답변 전"}</td></tr><tr><td>사용자 답변</td><td>{il(ans)}</td></tr><tr><td>반영</td><td>{il(ref)}</td></tr></table>')
    rhead = ORIG[8].split('### R-A')[0].strip()
    b.append('<h2 class="t">반영 방법 질문 (R-A~R-C)</h2>' + md('[질문 메시지 앞부분 원문]\n' + rhead))
    RSEL = dict(zip(['R-A', 'R-B', 'R-C'], [x.strip().upper() for x in ANS[8].split(',')]))
    for no, ti, body in RQ:
        rec, rs = _rec(body)
        b.append(f'<h3>{no} {il(ti)}</h3>' + md(_why(body)))
        b.append('<table><tr><th style="width:44px">선택지</th><th>방식</th><th>장점</th><th>단점</th></tr>')
        for (l, m, p, n) in _opts(body):
            st = ' style="background:#e3eefb"' if l == RSEL[no] else ''
            b.append(f'<tr{st}><td class="n"{" style=font-weight:700" if l == rec else ""}>{l}</td><td>{il(m)}</td><td>{il(p)}</td><td>{il(n)}</td></tr>')
        b.append(f'</table><p><b>추천: {rec}.</b> {il(rs)}</p><p>선택: <b>{RSEL[no]}</b> (답 "{ANS[8]}")</p>')
    html_ = f'<!doctype html><html lang="ko"><head><meta charset="utf-8"><title>공통코드 컬럼 검토 결정</title><style>{CSS} body{{font-size:9.4pt}} h2.t{{page-break-before:auto;margin-top:22px}}</style></head><body>{"".join(b)}</body></html>'
    open(sys.argv[1], 'w', encoding='utf-8').write(html_)
    print(len(C))
