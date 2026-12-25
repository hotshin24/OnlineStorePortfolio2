# 고객센터(고객 지원 묶음, 접두어 CLM) 컬럼 검토 결정 기록 (CL-43~CL-85, 2026-12-08). rvw/col_review.py 방식.
# 질문 원문은 줄이지 않고 orig/*.md(대화에서 낸 메시지 그대로)에 두고, 이 파일이 그 원문을 질문별로 나눠 결정 튜플을 만든다.
#   orig/0_패턴검토.md: 패턴 검토 원문 (CL-43 경위에 붙임)
#   orig/1_그룹1.md ~ 8_그룹8.md: CL-43~CL-85 결정 단계 질문 원문 (그룹 1 메시지에 전체 질문 목록)
#   orig/9_반영범위.md: 답을 모두 받은 뒤 알린 반영 범위와 반영 해석 (답 "반영해", CL-85 경위 끝에 붙임)
# 튜플: (번호, 제목, 대상, 경위(마크다운 원문), 선택지[(기호, 방식, 장점, 단점)], 추천, 이유, 선택, 답변, 반영)
# 사용: python3 col_review.py <출력.html>  (render.py가 C를 읽어 범위 CL-43~CL-n을 표시한다)
import sys, os, html, re
HERE = os.path.dirname(os.path.abspath(__file__))
def _rd(n): return open(os.path.join(HERE, 'orig', n), encoding='utf-8').read()
ORIG = {k: _rd(n) for k, n in [(0, '0_패턴검토.md'), (1, '1_그룹1.md'), (2, '2_그룹2.md'), (3, '3_그룹3.md'), (4, '4_그룹4.md'),
                                (5, '5_그룹5.md'), (6, '6_그룹6.md'), (7, '7_그룹7.md'), (8, '8_그룹8.md'), (9, '9_반영범위.md'),
                                (10, '10_법률그룹1.md'), (11, '11_법률그룹2.md')]}
ANS = {1: 'a, a, a, a, a, a', 2: 'a, a, a, a, a', 3: 'a, a, a, a, a', 4: 'a, a, a, a, a, a, a', 5: 'a, a, a, a, a,', 6: 'a, a, a, a', 7: 'a, a, a, a', 8: 'a, a, a, a, a, a, a', 10: 'a, a, a', 11: 'a, a, a'}
GNAME = {1: '문의 종류와 구성', 2: '문의 대상 연결', 3: '질문·답변 대화', 4: '상태·담당·기한', 5: '상담 기록', 6: '첨부·증빙 파일', 7: '문의 유형·FAQ', 8: '개인정보·법정·차수', 10: '개인정보 요구 결과·대리인·이의제기', 11: '통지 수단·전송 요구·수수료'}
GLABEL = {10: '법률 그룹 1', 11: '법률 그룹 2'}
IQ, MS, AT, QA, FQ, TP, PD = '`CLM_INQUIRY`', '`CLM_INQUIRY_MESSAGE`', '`CLM_INQUIRY_ATTACHMENT`', '`CLM_PRODUCT_QNA`', '`CLM_FAQ`', '`CLM_ANSWER_TEMPLATE`', '`CLM_POLICY_DOCUMENT`'
TARGET = {
 'CL-43': f'{IQ}, {QA}', 'CL-44': f'{IQ} `INQUIRY_KIND_CD`', 'CL-45': f'{IQ} 신청인 그룹', 'CL-46': f'{IQ} `INQUIRY_NO`', 'CL-47': f'{IQ} `REQUEST_CHANNEL_CD`·`SALES_CHANNEL_CD`', 'CL-48': f'{QA}',
 'CL-49': f'{IQ} 대상 그룹', 'CL-50': f'{IQ} 대상 FK 5개', 'CL-51': f'{IQ} 복합 FK 2개, `CLM_CLAIM` UK', 'CL-52': f'{IQ} `CLAIM_ID`', 'CL-53': '주문 상태 이력·재고 보류 건·리뷰의 문의 ID 칸',
 'CL-54': f'{MS}', 'CL-55': f'{MS} 작성자 그룹', 'CL-56': f'{MS} `SENT_AT`, 숨김 그룹', 'CL-57': f'{IQ} `PARENT_INQUIRY_ID`, 정책값 `INQUIRY_REOPEN_PERIOD`', 'CL-58': f'{IQ} 만족도 그룹',
 'CL-59': f'{IQ} `INQUIRY_STATUS_CD`·`CLOSE_REASON_CD`', 'CL-60': '`SYS_STATUS_HIST`', 'CL-61': f'{IQ} `ASSIGNED_ADMIN_USER_ID`·`ASSIGNED_AT`', 'CL-62': f'{IQ} `DUE_AT`', 'CL-63': f'{IQ} 처리 시각 캐시 그룹',
 'CL-64': '자동 종료 배치, 정책값 `INQUIRY_NO_RESPONSE_CLOSE_PERIOD`', 'CL-65': '기한 감시 배치, 알림 종류 2개',
 'CL-66': f'{IQ} 접수 경로 전화·채팅', 'CL-67': f'{IQ} `EXTERNAL_VENDOR_ID`·`EXTERNAL_CONSULTATION_NO`', 'CL-68': f'{IQ} `EXTERNAL_CALL_ID_VAL`', 'CL-69': '대리 처리 기록', 'CL-70': f'{IQ} `DELIVERY_REPORT_JSON`',
 'CL-71': f'{AT}', 'CL-72': '정책값 `INQUIRY_ATTACHMENT_MAX_CNT`·`INQUIRY_ATTACHMENT_MAX_SIZE`', 'CL-73': f'{AT} 민감 증빙 그룹, 파일 삭제 그룹', 'CL-74': f'{AT} 검사 그룹',
 'CL-75': '공통코드 `INQUIRY_TYPE`', 'CL-76': f'{FQ}', 'CL-77': f'{TP}', 'CL-78': f'{PD}',
 'CL-79': f'{IQ} 신청인 그룹', 'CL-80': f'{IQ}·{QA} 개인정보 보유 공통 컬럼', 'CL-81': '탈퇴 분리 보관', 'CL-82': f'{IQ} 개인정보 요구 그룹', 'CL-83': f'{IQ} 권리침해 조치 그룹', 'CL-84': f'{IQ} 악성 문의 그룹', 'CL-85': '테이블 7개 차수',
 'CL-86': f'{IQ} 개인정보 요구 그룹', 'CL-87': f'{IQ} 개인정보 요구 그룹·신청인 그룹', 'CL-88': f'{IQ} 개인정보 요구 그룹', 'CL-89': f'{IQ} 결과 통지 수단',
 'CL-90': '값 목록 `PRIVACY_REQUEST_TYPE_CD`', 'CL-91': '정책명세',
}
REF = {
 'CL-43': '1:1 문의 `CLM_INQUIRY`와 상품 Q&A `CLM_PRODUCT_QNA`(이름 후보) 두 테이블.',
 'CL-44': '`INQUIRY_KIND_CD` 값 4개(그룹 `INQUIRY_KIND`) CK와 구분별 필수 CK(권리침해 = 리뷰, A/S = 주문 상품 또는 스타일, 개인정보 요구 = 요구 종류). 주제는 `INQUIRY_TYPE_CD`(CL-75 A).',
 'CL-45': '비회원 신청인 이름·휴대폰·이메일(암호문·해시)·결과 통지 수단, 비회원 주문은 주문 FK, 다시 보기는 문의 번호 + 인증번호(`SYS_VERIFICATION_CODE`, 정책명세).',
 'CL-46': '`INQUIRY_NO` `VARCHAR(16)` 형식 CK·UK, 재사용 금지 유형 `INQUIRY_NO`는 시스템 넘김.',
 'CL-47': '`REQUEST_CHANNEL_CD`는 주문 그룹 `REQUEST_CHANNEL` 재사용 + `EMAIL`(번호는 고객센터 블록, 주문 넘김), `INQUIRY` 값은 앱 검사로 쓰지 않음, `SALES_CHANNEL_CD`는 고객 화면일 때만 CK.',
 'CL-48': '`CLM_PRODUCT_QNA`: 스타일 FK·컬러 복합 FK·SKU 선택, 회원만, `SECRET_YN`, `PURCHASED_YN` 사본, 답변 3칸, 닉네임은 조회 때 회원 값.',
 'CL-49': '대상별 FK 컬럼 5개(NULL 허용).',
 'CL-50': '`ORDER_ID`, `ORDER_ITEM_ID`, `CLAIM_ID`, `STYLE_ID`, `REVIEW_ID`. 결제·운송장은 주문으로 따라감.',
 'CL-51': '복합 FK (`ORDER_ID`, `ORDER_ITEM_ID`) → 주문 상품 UK, (`CLAIM_ID`, `ORDER_ID`) → 클레임 새 UK `UK_CLM_CLAIM_ID_ORDER`(같은 묶음 클레임 정의서에 더함, 클레임 결정 기록 CL-1 반영 칸에 [보완]), 채우면 주문 필수 CK, 회원 주문 소유는 앱 검사 + 매일 검증.',
 'CL-52': '문의 쪽 `CLAIM_ID`만, 상담원 대리 접수 트랜잭션이 채움. 클레임에는 컬럼 없음.',
 'CL-53': '주문 상태 이력 `CS_INQUIRY_ID`, 재고 보류 건 `CS_INQUIRY_ID`, 리뷰 `RIGHTS_REQUEST_INQUIRY_ID`를 FK → `CLM_INQUIRY`로 바꾸는 것은 각 도메인 넘김(그 도메인 결정 번호로 물음). 문의 행은 파기 때 칸만 NULL. [보완] 2026-12-12 CL-98 A: 주문 처리 기록과 배송 사고(출고·회수)도 이 문의를 FK로 가리키고, 파기 배치가 그 칸을 비운 뒤 문의 행을 지움.',
 'CL-54': '`CLM_INQUIRY_MESSAGE`(이름 후보), 첫 질문도 메시지.',
 'CL-55': '`WRITER_TYPE_CD` 값 3개(그룹 `INQUIRY_WRITER_TYPE`), `AGENT_ADMIN_USER_ID` CK, `CUSTOMER_VISIBLE_YN`(고객은 Y CK).',
 'CL-56': '보낸 일시 `SENT_AT`(NULL = 상담원 임시 저장), 고객 화면 숨김 3칸(일시·관리자·사유) CK. 반영 때 임시 저장을 보낸 일시 NULL로 나타냄.',
 'CL-57': '`PARENT_INQUIRY_ID` 자기 FK, 정책값 `INQUIRY_REOPEN_PERIOD` [미정](제안 7일).',
 'CL-58': '`SATISFACTION_SCORE_VAL` CK 1~5, 의견, 평가 일시 CK, 정책값 `INQUIRY_SATISFACTION_PERIOD` [미정].',
 'CL-59': '상태 6개(그룹 `INQUIRY_STATUS`), 종료 사유 4개(그룹 `INQUIRY_CLOSE_REASON`) CK, 전이표는 정책명세 부록 [제안]. 상품 Q&A는 답변 일시와 숨김 칸.',
 'CL-60': '`SYS_STATUS_HIST`, 대상 유형 값은 시스템 넘김.',
 'CL-61': '`ASSIGNED_ADMIN_USER_ID`·`ASSIGNED_AT` CK, 재배정 이력은 데이터 변경 로그(시스템 넘김: `DATA_CHANGE_TARGET`).',
 'CL-62': '`DUE_AT`(유형 `ATTR2` 영업일 수 + 영업일 달력), 고객 답변 대기·끝난 상태면 NULL CK, 개인정보 요구는 법정 기한 우선.',
 'CL-63': '`FIRST_RESPONDED_AT`, `ANSWERED_AT`, `CLOSED_AT`, `LAST_MESSAGE_AT`, `LAST_MESSAGE_WRITER_TYPE_CD`, IX 2개, 매일 검증.',
 'CL-64': '정책값 `INQUIRY_NO_RESPONSE_CLOSE_PERIOD` [미정], 일 배치 `CLM_INQUIRY_AUTO_CLOSE`(배치 넘김).',
 'CL-65': '배치 `CLM_INQUIRY_DEADLINE_MONITOR`(1시간마다), 정책값 `INQUIRY_DEADLINE_ALERT_HOURS` [미정], 알림 종류 `CLM_INQUIRY_DEADLINE_ALERT`·`CLM_INQUIRY_ANSWERED`(배치·알림 넘김), IX (`INQUIRY_STATUS_CD`, `DUE_AT`).',
 'CL-66': '접수 경로 전화·채팅 문의 행, 요지는 상담원 메시지, 바로 끝나면 같은 트랜잭션에서 종료(사유 `AGENT_CLOSED`).',
 'CL-67': '`EXTERNAL_VENDOR_ID` FK → `SYS_EXTERNAL_VENDOR`·`EXTERNAL_CONSULTATION_NO`, UK (업체, 외부 번호), 함께 NULL CK. 외부 업체 유형에 상담 솔루션 값은 시스템 넘김, 계약 [확인 필요].',
 'CL-68': '`EXTERNAL_CALL_ID_VAL`, 녹취 보관 기간 [확인 필요: 전화 시스템 계약].',
 'CL-69': '컬럼 없음. 처리 트랜잭션이 시스템 메시지(고객 공개 N)와 관리자 작업 로그 참고 JSON에 문의 ID, 증빙은 첨부. 주문 처리 기록 상담 문의 FK는 주문 넘김(OC-205 A).',
 'CL-70': '`DELIVERY_REPORT_JSON`, 소속은 앱 검사 + 매일 검증.',
 'CL-71': '`CLM_INQUIRY_ATTACHMENT`(이름 후보, 메시지 1 : 파일 N), 상품 Q&A는 첨부 없음.',
 'CL-72': '정책값 `INQUIRY_ATTACHMENT_MAX_CNT` 5·`INQUIRY_ATTACHMENT_MAX_SIZE` 10(MB) [예], 형식 4개 CK(그룹 `INQUIRY_FILE_FORMAT`), 크기 1 이상 CK. MB 단위가 `POLICY_UNIT`에 없어 단위 칸을 비움 [확인 필요](공통코드 넘김). [보완] 2026-12-10 공통코드 CM-38 A로 단위 칸 `MEGABYTE`.',
 'CL-73': '`SENSITIVE_EVIDENCE_YN`·`EVIDENCE_KIND_CD`(그룹 `INQUIRY_EVIDENCE_KIND` 4개) CK, 파일 삭제 예정·삭제 일시, 정책값 `INQUIRY_SENSITIVE_EVIDENCE_RETENTION` 30일 [예], 열람은 개인정보 접속 기록. [보완] 2026-12-10 관리자 AD-31 A로 열람 권한은 (메뉴 `CLM_INQUIRY`, 동작 `PII_UNMASK`), 개인정보 보호 담당·최고 관리자에게 부여(2차).',
 'CL-74': '`SCAN_STATUS_CD` 3개(그룹 `INQUIRY_ATTACHMENT_SCAN_STATUS`)·`SCANNED_AT` CK, 검사 업체 [확인 필요].',
 'CL-75': '컬럼 없는 공통코드 그룹 `INQUIRY_TYPE`(대 7·중 13 [제안], `ATTR1` 상위·`ATTR2` 기한·`ATTR3` 담당 팀·`ATTR4` 노출), 문의 `INQUIRY_TYPE_CD`, FAQ·템플릿 `INQUIRY_TYPE_GROUP_CD`. [보완] 2026-12-10 관리자 AD-30 A로 `ATTR3` 담당 팀: 개인정보 요구·권리침해 요청은 새 2차 역할 `PRIVACY_OFFICER`, 나머지 11개는 `CUSTOMER_SERVICE`.',
 'CL-76': '`CLM_FAQ`(이름 후보) 논리 삭제, 대분류·질문·답변·노출·순서·상단 고정·캐시 3개·관리자 2개.',
 'CL-77': '`CLM_ANSWER_TEMPLATE`(이름 후보) 공용만, 논리 삭제, 변수 목록 [제안].',
 'CL-78': '`CLM_POLICY_DOCUMENT`(이름 후보): 문서 종류 5개(그룹 `POLICY_DOCUMENT_KIND`), 선택 동의 안내문의 동의 항목(회원 `CONSENT_ITEM` 재사용, 반영 해석), 버전, 시행·게시 일시, 본문·본문 해시(반영 해석), 변경 요지, 사전 공지 값 참조, 함수 UK. 회원 넘김(`TERMS_VER` 값 참조·매일 검증), 사전 공지 30일 [확인 필요: 법무].',
 'CL-79': '비회원 이름 평문, 휴대폰·이메일 `_ENC`·`_HASH`·`HASH_KEY_VER`, 결과 통지 수단 2개(그룹 `INQUIRY_RESULT_NOTICE_CHANNEL`), 회원·비회원 CK 2개. 반영 해석: 내부 등록·분리 보관·파기 뒤는 신청인 칸 예외. [보완] 2026-12-08 법률 검토 CL-87 A(대리인 요구면 회원 문의도 신청인 칸)·CL-89 A(권리침해 요청이면 회원도 결과 통지 수단)로 신청인 CHECK 2개를 고치고 1개를 더함.',
 'CL-80': '두 테이블에 개인정보 보유 공통 컬럼 4개, 보유 사유 회원 `INQUIRY_RECORD`(기산 `ATTR`을 종료일로 바꾸는 것은 회원 넘김), 파기 배치 `CLM_INQUIRY_PURGE`(배치 넘김), 가리키는 행이 없으면 행 삭제(앱 검사). [변경] 2026-12-12 CL-98 A로 가리키는 행이 있어도 그 칸을 비운 뒤 문의 행을 지움("남겨 둔다"를 지움).',
 'CL-81': '분리 보관 일시 `PII_ARCHIVED_AT`(반영 때 더한 컬럼, 두 테이블), 원본 파일 이름도 NULL, 탈퇴 확정 단계는 회원 넘김.',
 'CL-82': '`PRIVACY_REQUEST_TYPE_CD` 5개(그룹 `PRIVACY_REQUEST_TYPE`)·연기·거절 사유·통지 일시 CK, 정책값 `PRIVACY_REQUEST_LEGAL_DAYS` 10 [예]. [보완] 2026-12-08 법률 검토 CL-86 A로 사유 칸을 제한·연기·거절 사유 `PRIVACY_RESULT_REASON_CN`으로 바꾸고 처리 결과·결과 통지 일시를 더함, CL-87 A로 요구자 구분, CL-90 A로 전송 값.',
 'CL-83': '`RIGHTS_ACTION_CD` 3개(그룹 `INQUIRY_RIGHTS_ACTION`)·조치 일시·신청인 통지 일시, 권리침해면 리뷰 필수 CK. 리뷰 CONFIRM "권리침해 접수"를 닫을 수 있음(리뷰 넘김). [보완] 2026-12-08 법률 검토 CL-89 A로 회원 신청인도 결과 통지 수단을 고름.',
 'CL-84': '`ABUSIVE_YN`·사유 4개(그룹 `INQUIRY_ABUSIVE_REASON`)·관리자·일시 CK.',
 'CL-85': '7개 모두 2차, 1차 DDL 그대로. 주문 상태 이력 `CS_INQUIRY_ID`는 1차 컬럼, FK 제약 2차.',
 'CL-86': '처리 결과 `PRIVACY_RESULT_CD`(새 그룹 `PRIVACY_REQUEST_RESULT`: `ACCEPTED`·`PARTIALLY_LIMITED`·`DEFERRED`·`REFUSED`)·결과 통지 일시 `PRIVACY_RESULT_NOTIFIED_AT`, '
          '사유 칸을 제한·연기·거절 사유 `PRIVACY_RESULT_REASON_CN`(옛 `PRIVACY_DEFER_REASON_CN`)으로, 연기 통지 일시는 그대로. CK 4개, 결과·통지 누락은 기한 감시·매일 검증. 반영 해석: 연기 뒤 최종 결과가 사유 칸을 덮어써도 연기 통지 문구는 문의 시스템 메시지에 남는다.',
 'CL-87': '요구자 구분 `REQUESTER_TYPE_CD`(새 그룹 `PRIVACY_REQUESTER_TYPE`: `SELF`·`LEGAL_REPRESENTATIVE`·`DELEGATE`, 개인정보 요구면 필수 CK). 대리인 이름·연락처는 신청인 칸(회원 문의도 대리인이면 허용, CL-79 A CHECK를 고침), '
          '대리인이면 이름 + 연락처 하나 필수(CK), 위임 대리인 위임장·법정대리인 가족관계 증빙 첨부 필수는 앱 검사 + 매일 검증. 본인이면 로그인·본인인증만(표준지침 34조).',
 'CL-88': '이의제기 여부 `OBJECTION_YN`(기본 N, Y면 개인정보 요구 + 원래 문의 `PARENT_INQUIRY_ID` 필수 CK). 원래 문의가 일부 제한·연기·거절로 끝났는지는 앱 검사. 결과 통지 문구에 이의제기 방법(문의 화면 링크).',
 'CL-89': '`RESULT_NOTICE_CHANNEL_CD`를 권리침해 요청이면 회원도 고름(필수는 접수 앱 검사, 연락처는 회원 계정 값을 읽고 복사하지 않음). CL-79 A CHECK 2개를 고침.',
 'CL-90': '요구 종류 값 `TRANSMISSION`(전송, 2차, 번호는 고객센터 블록 늦은 값). 대상 여부·전송 형식·기한은 [확인 필요: 법무], 전송 파일은 문의 첨부(검사 CL-74 A).',
 'CL-91': '컬럼 없음. 정책명세 개인정보 요구 조에 "수수료·우송료를 받지 않고 화면·이메일·전자 파일로 제공" 항.',
}
def _sections(md):
    out = []
    for m in re.finditer(r'^### (CL-\d+)\.? ([^\n]*)\n(.*?)(?=^### |^---|^# |^## |\Z)', md, re.S | re.M):
        out.append((m.group(1), m.group(2).strip(), m.group(3).strip()))
    return out
def _opts(body):
    rows = [l for l in body.split('\n') if l.startswith('| ')]
    assert rows and (rows[0].startswith('| 기호') or rows[0].startswith('| 안')), body[:80]
    o = []
    for l in [r for r in rows[1:] if not re.match(r'^\|\s*-', r)]:
        c = [x.strip() for x in l.strip().strip('|').split(' | ')]
        assert len(c) == 4, l
        o.append((c[0].strip('*'), c[1], c[2], c[3]))
    return o
def _rec(body):
    m = re.search(r'^\*\*추천:? ([A-C])[.:]\*\*(.*)\Z', body, re.M | re.S)
    return m.group(1), m.group(2).strip()
def _why(body):
    return re.split(r'\n\| (?:기호|안) \|', body)[0].strip()

C = []
_first = {}
GROUP_OF = {}
for g in list(range(1, 9)) + [10, 11]:
    if g == 10:  # 반영 범위 원문은 CL-85(그룹 8 마지막) 경위 끝에
        _l = list(C[-1]); _l[3] = _l[3] + '\n\n[반영 범위 원문 (그룹 8 답을 받은 뒤 알림, 사용자 답 "반영해")]\n' + ORIG[9].strip(); C[-1] = tuple(_l)
    md_ = ORIG[g]; secs = _sections(md_); ans = [x.strip().upper()[:1] for x in ANS[g].split(',') if x.strip() and x.strip() != '반영해']
    assert len(secs) == len(ans), (g, len(secs), ans)
    head = md_.split('### ')[0].strip()
    for k, ((no, ti, body), a) in enumerate(zip(secs, ans)):
        rec, rs = _rec(body)
        rs = re.split(r'\n\n(그룹 \d의? 답을 주시면|답을 주시면)', rs)[0].strip()
        why = _why(body)
        if k == 0:
            pre = f'[{GLABEL.get(g, f"그룹 {g}")} 질문 메시지 앞부분 원문]\n{head}\n\n[질문 원문]\n' if head else '[질문 원문]\n'
            if g == 1:
                pre = ('경위: wyffashion 계정, 리뷰 마무리 커밋 뒤 사용자 "다음 작업 제안해" → 제안 A(고객센터 설계, 고객 지원 묶음의 남은 도메인) "a" → 패턴 검토(아래 원문) → "다음 진행" → 결정 단계 질문 43개 8개 그룹 (2026-12-08). '
                       '번호는 같은 묶음 클레임 번호 뒤(CL-43부터, 도메인 통합 DG-8 A). 기록 주: 패턴 검토 원문은 세부 항목을 "42개"로 적었으나 목록은 44개이고, 8-7(상담원 조회 접속 기록)은 이미 정해져 묻지 않아 질문은 43개다.\n\n'
                       '[패턴 검토 원문]\n' + ORIG[0].strip() + '\n\n' + pre)
            if g == 10:
                pre = ('경위: 고객센터 설계 커밋(`abe41bc`) 뒤 사용자 "다음 작업 제안" → 제안 A(고객센터 마무리: 화면, 법률 검토, 용어집) "a" → `docs/pdf/법률/` 원문 대조(개인정보 보호법 35~38조·시행령 41~47조, 정보통신망법 44조의2, 전자상거래법 시행령 6조, 표준 개인정보 보호지침 34조) → 이미 지킨 것과 빈 곳 6개를 알리고 질문 6개 2개 그룹 (2026-12-08).\n\n' + pre)
            why = pre + why
            _first[g] = no
        else:
            why = f'그룹 {g}의 앞부분 원문은 {_first[g]} 경위.\n\n[질문 원문]\n' + why
        GROUP_OF[no] = g
        C.append((no, ti, TARGET[no], why, _opts(body), rec, rs, a, f'{GLABEL.get(g, f"그룹 {g}")} ({GNAME[g]}) 답 "{ANS[g]}" ({no} {a})' + (', 추천안' if a == rec else ''), REF[no]))

# 2026-12-10 넘김 받기 2-3 (CL-92~CL-94). 질문 원문은 handoff/orig_2026-12-10d.md (handoff/q1210.py make)
sys.path.insert(0, os.path.join(HERE, '..', 'handoff'))
from q1210 import make as _hmake
_h1210d = _hmake('orig_2026-12-10d.md', '경위: 2026-12-10 wyffashion 계정. 넘김 받기 2-2 커밋(`d32d938`) 뒤 사용자 "다음 작업 제안" → 제안 A(넘김 받기 2-3: 마케팅·전시·고객 지원 묶음 안 도메인끼리) "a" → 질문 6개 2개 그룹(그룹 1 마케팅·전시 PM-148~PM-150, 그룹 2 고객 지원 CL-92~CL-94), 처음 답 "a"를 되물어 답 "a, a, a/a, a, a", 모두 추천안. 번호는 같은 묶음 마지막 번호 뒤(도메인 통합 DG-8 A)이고, 마케팅·전시는 리뷰 기록, 고객 지원은 고객센터 기록에 이어 적는다. 원문 전체는 `tools/pdfgen/handoff/orig_2026-12-10d.md`.\n\n')
def _h(no, target, ref, first=None):
    e = _h1210d(no, target, 'A', '그룹 2 (고객 지원) 답 "a, a, a"', ref, first)
    return (e[0], e[1], e[2], e[3], e[4], e[5], e[6], e[7], e[8], e[9])
C += [
 _h('CL-92', '클레임 정책명세 잠금 순서 조', '클레임 정책명세 잠금 순서 조 새 항(2차): 반품 검수 완료로 남은 수량 0이면 ⑤ 클레임 상품 다음·⑥ 결제 앞에 리뷰 행을 잠그고 숨김 `ORDER_RETURNED`, 적립 회수는 결제 잠금 순서 안. 컬럼 그대로. 리뷰 정책명세 넘김(클레임) [반영].'),
 _h('CL-93', '클레임 정책명세 교환 SKU와 재고 조', '같은 조 새 항(2차): 마지막으로 끝난 교환 SKU 조회 규칙. 컬럼 그대로. 기록 주: 질문의 "처리 결과 교환 완료"는 클레임 상품 처리 결과 값(대기·승인·거절 등)에 없어, 반영은 "클레임 상태 완료이고 승인 수량 1 이상인 교환 클레임 상품"으로 적음.', first='CL-92'),
 _h('CL-94', '리뷰·전시 정책명세 넘김(고객센터) 줄', '닫음(닫기 확인 A). 리뷰 넘김(고객센터) 줄에 [반영: 리뷰 PM-148 A, 고객센터 CL-44 A·CL-45 A·CL-83 A·CL-89 A], 전시 넘김(고객센터) 줄에 [반영: 고객센터 정책명세 첫 장·FAQ 설명]. 고객센터 문서는 그대로.', first='CL-92'),
]
# 2026-12-10 통계 넘김 받기 (CL-95, 상품 PC-334~PC-338과 같은 질문). 질문 원문은 handoff/orig_2026-12-10e.md (ddh096200 계정)
_h1210e = _hmake('orig_2026-12-10e.md', '경위: 2026-12-10 ddh096200 계정. 통계 반영 커밋(`9733a42`) 뒤 사용자 "다음 작업 제안" → 제안 A(통계가 넘긴 일 받기: 상품 판매 일 집계 차수, 처리방침 문구) "a" → '
 '질문 6개 1개 그룹(상품 PC-334~PC-338, 고객센터 CL-95), 답 "a, a, a, a, a, a", 모두 추천안. 원문 전체는 `tools/pdfgen/handoff/orig_2026-12-10e.md`(상품 PC-334~PC-338은 상품 결정 기록).\n\n')
C += [_h1210e('CL-95', '고객센터 정책명세 법정 문서 조', 'A', '"a, a, a, a, a, a"',
              '법정 문서 조 끝에 새 항(2차): 개인정보 처리방침에 반드시 넣을 항목 목록에 통계 작성 "서비스 이용 통계 작성(개인을 알아볼 수 없는 집계만 저장)"(통계 ST-36 A), [확인 필요: 법무]. 컬럼 없음. 통계 정책명세 넘김(고객센터) 줄 [반영].')]
# 2026-12-12 배송 사고 넘김 받기 (CL-96~CL-98, 클레임 내용은 CL-96·CL-97). 질문 원문은 handoff/orig_2026-12-12c.md (reviewelio24 계정)
from q1212c import entry as _h1212c
C += [
 _h1212c('CL-96', '클레임 정책명세 매일 검증 조, `CLM_CLAIM` 테이블 간 조건',
  '`CLM_DAILY_CHECK`의 "사고 ↔ 보상 클레임 짝"을 "클레임이 가리키는 사고가 있고 사고 운송장에 클레임의 주문 상품이 들어 있는지(회수 사고는 회수 요청의 주문), 아직 완료되지 않았거나 최근 완료된 클레임만"으로 고침: 클레임 정의서 테이블 설명·두 사고 칸 설명·테이블 간 조건, 정책명세 값 참조 항과 매일 검증 새 항. "최근"의 기간은 정하지 않음(구현 때 배치 파라미터). 배치 설명은 배치 BT-51 A. 배송 정책명세 넘김(클레임) 줄 [반영].'),
 _h1212c('CL-97', '`CLM_CLAIM` `COMPENSATION_PICKUP_WAYBILL_ACCIDENT_ID`',
  '인덱스 `IX_CLM_CLAIM_COMPENSATION_PICKUP_WAYBILL_ACCIDENT_ID`(값 참조)를 더하고 두 사고 칸 설명을 "사고 1 : 클레임 N, 이 칸으로만 찾음"으로 고침. 컬럼 수 그대로.'),
 _h1212c('CL-98', '고객센터 정책명세 대상 연결·파기 조, `CLM_INQUIRY` 삭제 방식',
  '문의 파기 배치 `CLM_INQUIRY_PURGE`가 주문 상태 이력·주문 처리 기록·재고 보류 건·리뷰·배송 사고 2개의 문의 칸을 비운 뒤 메시지·첨부부터 문의 행까지 지움, 그 행의 행 버전과 수정 컬럼은 그대로. "가리키는 행이 있으면 남겨 둔다" 문장을 지움(정의서 삭제 방식, 정책명세 파기 항). CL-53·CL-80 반영 칸에 [보완]·[변경]. 배송 정책명세 넘김(고객센터) 줄 [반영]. 기록 주: 질문의 "DC-220 A"는 잘못 적은 것이고 실제 결정은 DC-220 B(근거 문의 칸을 둠)라, 함께 잘못 적혀 있던 배송 정의서·정책명세 표기도 고침.'),
]
# 2026-12-12 창고 본 설계 넘김 받기의 클레임 몫 (CL-99~CL-101, 내용은 클레임). 질문 원문은 handoff/orig_2026-12-12e.md (handoff/q1212e.py, choineiu24 계정, 경위·질문 목록은 배송 DC-223 경위)
from q1212e import entry as _h1212e
C += [
 _h1212e('CL-99', '`CLM_CLAIM_ITEM` `UNIDENTIFIED_INBOUND_NO`, 창고 `SCM_RECEIPT_LINE` `UNIDENTIFIED_INBOUND_NO`',
  '두 칸 모두 `VARCHAR(30)` → `VARCHAR(13)`, 형식 CHECK `^UI[0-9]{6}-[0-9]{4}$`(NULL이면 통과), 클레임 설명 예시 `UI261212-0002`, 클레임 `CONFIRM` "미확인 입고 번호"와 정책명세 `OPEN` 같은 문장을 지움. 클레임 결정 CL-26 반영 칸에 [보완]. 모두 2차라 1차 DDL 영향 없음.'),
 _h1212e('CL-100', '`CLM_CLAIM_ITEM` `UNIDENTIFIED_INBOUND_NO`, 창고 `SCM_RECEIPT_LINE` `CLAIM_ITEM_ID`',
  '컬럼 그대로. 회수 반품은 창고 입고 줄 → 클레임 상품 FK, 미확인 입고는 입고 줄의 클레임 칸을 비우고 클레임 상품의 번호(값 참조 → 창고 UK)로 연결. 두 칸 설명, 클레임 테이블 간 조건 "연결 합계 ≤ 창고 입고 줄 받은 수량", 클레임 정책명세 고객 직접 반품 항 뒤 새 항(2차). 창고 입고 줄 클레임 칸 설명의 "미확인 입고는 고객센터가 이은 때 채운다"(WC-147 A 반영)를 고침.'),
 _h1212e('CL-101', '`CLM_CLAIM_ITEM` 검수 수량 4개',
  '컬럼 없음. 클레임 테이블 간 조건에 "검수 수량 합계(정상 + 판매자 불량 + 고객 귀책 거절) ≤ 연결된 창고 입고 받은 수량, 검수 저장 때 앱 검사"를 더하고 `CLM_DAILY_CHECK`가 다시 대조. 클레임 정책명세 새 항(2차). 반영 해석: 도착하지 않은 수량은 받은 수량과 비교하지 않음.'),
]
# 2026-12-13 창고 법률 검토 넘김 받기의 클레임 몫 (CL-102, 내용은 클레임). 질문 원문은 handoff/orig_2026-12-13b.md (handoff/q1213b.py, bellashoes24 계정, 경위·질문 목록은 알림 NT-52 경위)
from q1213b import entry as _h1213b
C += [
 _h1213b('CL-102', '클레임 정책명세 고객 직접 반품 항',
  '칸 변경 없음. 클레임 정책명세 미확인 입고 항 끝 문장: 연결하지 못한 미확인 입고는 회사 재고로 옮기지 않고 창고가 보관, 반출 전이면 언제든 연결 가능, 반출된 입고에는 연결 불가(앱 검사 + 매일 검증). 연결 기한 정책값은 두지 않음. 창고 정책명세 넘김(클레임) 줄 [반영].'),
]
# 2026-12-13 프론트엔드 구현이 앞서 간 설계 반영 (CL-103). 질문 원문은 handoff/orig_2026-12-13-fe.md (handoff/q1213fe.py, bellashoes24 계정, 경위·질문 목록은 전시 PM-153 경위)
from q1213fe import entry as _h1213fe
C += [
 _h1213fe('CL-103', '고객센터 정책명세 법정 문서 조',
  '컬럼 없음. 고객센터 정책명세 법정 문서 조 새 3항(1차, 고객센터 정책명세에 처음 `P1`): 1차 사업자 정보 6개는 고객 앱 설정 한 곳, 이용약관·개인정보 처리방침 본문은 고객 앱 정적 쪽(시행일 버전 표시), 바꾸려면 배포, 2차에 법정 문서 행으로 바꾸고 1차 버전을 먼저 시드. 구현 IM-349 A와 같음. 동의 행 버전 값은 회원 C-299 A.'),
]
# 2026-12-13 1차 청약철회 경로의 고객센터 몫 (CL-104). 질문 원문은 handoff/orig_2026-12-13-wdr.md (handoff/q1213wdr.py, bellashoes24 계정, 경위·질문 목록은 주문 OC-370 경위)
from q1213wdr import entry as _h1213wdr
C += [
 _h1213wdr('CL-104', '고객센터 정책명세 법정 문서 조, 고객 화면 `배송반품안내_화면.pdf`',
  '컬럼 없음. 법정 문서 조 새 4항(1차): 영문 정적 쪽에 배송비·무료 기준·반품 배송비(주문 정책값과 같은 값), 3영업일 출고, 출고 전 주문 상세 취소(주문 OC-370 A), 배송 완료 7일 청약철회와 방법(주문 OC-371 A), 반품 확인 뒤 3영업일 환불, 청약철회 제한 사유, 연락처는 사업자 정보 설정(CL-103 A). '
  '새 고객 화면 `screen/member_shipping_returns.html` → `docs/pdf/화면/회원/배송반품안내_화면.pdf`(1쪽). 구현 계정 넘김: 정적 쪽 `/shipping-returns`(구현 IM-349 A의 링크).'),
]
# 2026-12-13 1차 이용약관·개인정보 처리방침 내용 설계 (CL-105~CL-106). 질문 원문은 handoff/orig_2026-12-13-priv.md (handoff/q1213priv.py, bellashoes24 계정)
from q1213priv import entry as _h1213priv
C += [
 _h1213priv('CL-105', '고객센터 정책명세 법정 문서 조, 고객 화면 `개인정보처리방침_화면.pdf`',
  '컬럼 없음. 법정 문서 조 새 5항(1차): 처리방침 정적 쪽의 절마다 넣을 내용을 법정 항목(개인정보 보호법 30조 1항, 시행령 31조 1항) × 설계 원천 대조표로 정하고 본문 문안은 구현이 대조표대로 씀. '
  '새 고객 화면 `screen/member_privacy_terms.html` → `docs/pdf/화면/회원/개인정보처리방침_화면.pdf` 1쪽 처리방침 대조표(처리 목적, 처리 항목, 보유 기간, 제3자 제공, 위탁, 국외 이전, 파기, 권리 행사, 보호책임자, 자동 수집 장치, 안전성 확보 조치, 통계 작성 문구, 각각 원천 코드·결정 번호와 1차·2차). 구현 계정 넘김: 정적 쪽 `/privacy`.'),
 _h1213priv('CL-106', '처리방침 대조표 위탁·국외 이전 절',
  '컬럼 없음. 위탁 표는 외부 업체 유형(`SYS_EXTERNAL_VENDOR.VENDOR_TYPE_CD`)마다 한 줄, 이름은 외부 업체 행 이름(1차는 데모 값), 국외 이전은 받는 자 이름·국가·항목·시기·목적·보유 기간·거부 방법(28조의8 2항). 업체를 바꾸면 처리방침 새 버전. 법정 문서 조 새 5항 끝 문장.'),
]
# 2026-12-20 1차 고객 반품 신청 (CL-107~CL-116). 질문 원문은 handoff/orig_2026-12-20-return.md (handoff/q1220ret.py, ddh096200 계정). 클레임 결정이지만 고객 지원 묶음 번호를 이어 쓰므로 여기에 적는다
from q1220ret import entry as _h1220ret
C += [
 _h1220ret('CL-107', '클레임 4개 테이블 차수',
  '클레임·클레임 상품·클레임 정산 상세·클레임 상태 이력을 2차에서 1차로(차수-20, `util/phase_plan.py`, `clm/data.py` `PHASE`). 1차는 유형 반품만 쓰고, 1차에 쓰지 않는 칸은 "1차 생성 (2차 사용)"(`clm/data.py` `_P1_UNUSED`), 쓰지 않는 코드 값은 2차(`_P1_VALS`). 1차 테이블 86 → 90개. 클레임 CL-42 A(모두 2차)를 바꿈.'),
 _h1220ret('CL-108', '`CLM_CLAIM.PICKUP_METHOD_CD`',
  '1차 회수 방법은 고객 직접 반송 `CUSTOMER_SEND`만. 택배사 회수(`COURIER_PICKUP`)와 배송 회수 테이블 8개는 2차 그대로.'),
 _h1220ret('CL-109', '`CLM_CLAIM` 상태 칸',
  '기한(배송 완료 일자 + 정책값 `CLAIM_POLICY.SIMPLE_CHANGE_WITHDRAWAL_DAYS` 7일) 안 신청은 같은 트랜잭션에서 신청 → 자동 승인(`AUTO_APPROVAL_YN` = Y, 상태 이력 `REQUESTED`·`AUTO_APPROVED`). 관리자 일은 도착 확인 한 번(완료, `PROCESS_COMPLETED`). 1차 상태는 신청·승인·완료·철회 4개, 회수 중·검수 중·처리 중·거절은 2차.'),
 _h1220ret('CL-110', '`CLM_CLAIM_ITEM.CUSTOMER_REASON_CD`, `CLM_CLAIM.FAULT_PARTY_CD`',
  '1차 사유는 단순 변심 `SIMPLE_CHANGE_OF_MIND`(귀책 고객, 반송비 고객 부담)과 불량 `DEFECTIVE`·오배송 `WRONG_DELIVERY`(귀책 판매자, 착불 반송 안내, 근거 `MISREPRESENTATION_3M`) 두 갈래. 불량 여부 확인은 도착 확인 때 관리자. '
  '[보완] 2026-12-21 사용자 "return 팝업보면 reason 있어 그거 보고 추가해."로 시안 팝업의 사유 6개를 더해 8개로: 고객 귀책 단순 변심·사이즈 작음·사이즈 큼·색상·디자인 다름·기타, 판매자 귀책 불량·오배송·표시·광고와 다름. 귀책·반송비 규칙은 그대로, DB 값 목록도 그대로(2차 값 5개를 1차로).'),
 _h1220ret('CL-111', '`CLM_CLAIM_ITEM`',
  '한 주문 안 주문 상품 여러 개를 한 신청(클레임 1행)에, 상품마다 신청 수량. 신청 수량 ≤ 주문 − 취소 − 반품 − 진행 중 신청 수량.'),
 _h1220ret('CL-112', '고객 화면',
  '주문 상세 단추 → 새 쪽 `/account/orders/{주문번호}/return`, 신청 뒤 주문 상세에 신청 내역·상태. 화면은 태그 트리를 먼저 확인받음. '
  '[보완] 2026-12-21 주문 상세의 반품 단추는 "Request a return" 하나만 둠. 처음에는 안내 쪽으로 가는 "Returns & exchanges"가 함께 남아 있었고, 사용자 지적 뒤 답 "a"로 뺌. 교환 신청은 2차라 이름에 넣지 않음.'),
 _h1220ret('CL-113', '`CLM_CLAIM` 철회 칸',
  '관리자가 도착 확인하기 전(상태 승인)까지 고객이 철회(`WITHDRAWN`, 사유 `CUSTOMER_REQUEST`, 행위자 회원).'),
 _h1220ret('CL-114', '`CLM_CLAIM.APPLICANT_TYPE_CD`, `PROXY_ADMIN_USER_ID`',
  '관리자가 고객 대신 같은 신청을 만듦(신청자 `ADMIN_PROXY`, 대리 관리자). 주문 OC-371 A의 고객센터 접수 뒤 반품 확인은 "신청 + 도착 확인"으로 바뀜.'),
 _h1220ret('CL-115', '도착 확인 처리',
  '도착 확인은 1차 철회 반품 처리(주문 OC-371 A, 재고 IC-544 A, 결제 PYC-218 A·PYC-219 B, 구현 IM-390 A~IM-392 A)를 그대로 부르고, 같은 트랜잭션에서 클레임 상품 승인 수량·결과와 클레임 완료를 씀. 재고 원장·환불 요청 키는 지금 그대로(`WITHDRAW:`), 클레임 경로(IC-507 A, PYC-200 A)로 옮기는 것은 2차.'),
 _h1220ret('CL-116', '`CLM_CLAIM_SETTLEMENT`',
  '1차에 만들고 2차부터 사용, 1차에는 행을 쓰지 않음. 환불 내역은 환불 요청 쪽에서 보여 줌.'),
]
assert [c[0] for c in C] == [f'CL-{i}' for i in range(43, 43 + len(C))], [c[0] for c in C]
CHANGED = {   # 2026-12-25 3차 확정(사용자 답 1번 창)으로 바뀐 앞선 결정 (9번). 출처 docs/db/3차재설계/의 확정표
 'CL-45': '2026-12-25 CL-221 A로 바뀜: 비회원 신청인의 이름과 연락처는 문의 행이 아니라 1:1 표 `CLM_INQUIRY_APPLICANT`에 둔다. 접수할 때와 다시 볼 때마다 휴대폰 인증번호를 확인하는 것은 그대로이고, 확인되면 그 문의 하나만 보인다. 아래 본문은 당시 기록이다.',
 'CL-72': '2026-12-25 고객-임시 A로 바뀜: 형식은 JPG와 PNG만이고 PDF와 동영상은 받지 않는다. 한 메시지에 5장, 한 장 10MB는 그대로다. 아래 본문은 당시 기록이다.',
 'CL-73': '2026-12-25 CL-201 A와 고객-임시 A로 바뀜: 신분증, 위임장, 가족관계증명서 같은 서류 파일은 받지 않는다. 그래서 민감 증빙 칸을 만들지 않았고, 올라오면 담당자가 파일을 지운다. 아래 본문은 당시 기록이다.',
 'CL-77': '2026-12-25 CL-204 A로 보완: 문구를 고치면 새 버전이 되고, 쓴 사람이 아닌 관리자가 승인해야 쓸 수 있다. 공용만 두는 것은 그대로다. 아래 본문은 당시 기록이다.',
 'CL-79': '2026-12-25 CL-221 A로 바뀜: 암호문과 해시로 저장하는 방법은 그대로이고, 칸의 자리만 `CLM_INQUIRY_APPLICANT`로 옮겼다. 아래 본문은 당시 기록이다.',
 'CL-82': '2026-12-25 CL-222 A로 바뀜: 기한, 연기, 결과 칸을 문의 행에서 1:1 표 `CLM_INQUIRY_LEGAL_REQUEST`로 옮겼다. 법정 기한 10일은 그대로다. 아래 본문은 당시 기록이다.',
 'CL-87': '2026-12-25 CL-222 A로 바뀜: 대리인의 서류 파일은 받지 않고, 담당자가 대리권과 요청 범위를 확인해 무엇으로 확인했는지만 적는다. 전화만으로 승인하지 않는다. 아래 본문은 당시 기록이다.',
}

CSS = open(os.path.join(HERE, '..', 'ord', 'style.css'), encoding='utf-8').read().replace('size: A4 landscape', 'size: A4')
CSS += '\ncode { overflow-wrap:anywhere; } .md table { margin:4px 0 6px; } .md ul { margin:2px 0 2px 16px; padding:0; } .md h3, .md h4 { font-size:9.6pt; margin:8px 0 3px; font-weight:400; color:#1f4e79; }'
def il(s):
    s = html.escape(str(s)); p = s.split('`')
    s = ''.join(f'<code>{x}</code>' if i % 2 else x for i, x in enumerate(p))
    s = re.sub(r'\*\*(.+?)\*\*', r'<b>\1</b>', s)
    s = s.replace('&lt;br&gt;', '<br>')  # 표 칸 안 줄바꿈은 원문 그대로 <br>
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
        m = re.match(r'^( *)(?:- |\d+\. )(.*)$', l)
        if m:
            items = []
            while i < len(lines):
                m = re.match(r'^( *)(- |\d+\. )(.*)$', lines[i])
                if not m: break
                items.append((len(m.group(1)) // 2, (m.group(2) if m.group(2) != '- ' else '') + m.group(3))); i += 1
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
def one(c):  # 결정 하나 (전체 기록과 결정별 PDF가 함께 씀)
    (no, ti, tg, why, opts, rec, rs, sel, ans, ref) = c
    b = []
    b.append(f'<h2 class="t">{no}. {il(ti)}</h2>' + (f'<div class="box" style="border-color:#c00;color:#900">변경 안내: {il(CHANGED[no])}</div>' if no in CHANGED else '') + f'<table class="info"><tr><td>대상</td><td>{il(tg)}</td></tr><tr><td>경위·질문 원문</td><td>{md(why)}</td></tr></table>')
    b.append('<table><tr><th style="width:44px">선택지</th><th>방식</th><th>장점</th><th>단점</th></tr>')
    for (l, m, p, n) in opts:
        st = ' style="background:#e3eefb"' if l == sel else ''
        b.append(f'<tr{st}><td class="n"{" style=font-weight:700" if l == rec else ""}>{l}</td><td>{il(m)}</td><td>{il(p)}</td><td>{il(n)}</td></tr>')
    b.append(f'</table><p><b>추천: {rec}.</b> {il(rs)}</p>')
    b.append(f'<table class="info"><tr><td>선택</td><td>{sel or "답변 전"}</td></tr><tr><td>사용자 답변</td><td>{il(ans)}</td></tr><tr><td>반영</td><td>{md(ref)}</td></tr></table>')
    return ''.join(b)


if __name__ == '__main__':
    done = sum(1 for c in C if c[7])
    nb = sum(1 for c in C if c[7] != c[5])
    b = ['<h1>고객센터 (고객 지원) 컬럼 검토 결정 (CL-43~%s)</h1>' % C[-1][0],
         f'<div class="meta">자체 브랜드 패션 온라인몰 DB 설계 · MySQL 8.4 LTS (MY-1~MY-14) · 2026-12-08 · {done}개 결정, {len(C)-done}개 답변 전 · 추천과 다른 선택 {nb}개 (모두 추천안)</div>',
         '<div class="box">고객 지원 묶음의 고객센터 도메인 테이블 7개(모두 2차)의 결정이다. 패턴 검토(축 8개, 세부 44개) 뒤 결정 단계에서 8개 그룹으로 물은 질문 43개(CL-43~CL-85)다. '
         '패턴 검토 원문과 전체 질문 목록은 CL-43 경위에, 답을 모두 받은 뒤 알린 반영 범위와 반영 해석은 CL-85 경위 끝에 있다. 질문 원문은 대화에서 낸 메시지를 줄이지 않고 옮겼다. 굵은 기호가 추천안이고, 추천은 참고용이다. 고른 안은 파란 행이다.</div>',
         '<h2>목록</h2><table><tr><th>번호</th><th>제목</th><th>대상</th><th>추천</th><th>선택</th></tr>']
    for c in C:
        b.append(f'<tr><td class="n">{c[0]}</td><td>{il(c[1])}</td><td>{il(c[2])}</td><td class="n">{c[5]}</td><td class="n">{c[7] or "답변 전"}</td></tr>')
    b.append('</table>')
    for c in C:
        b.append(one(c))
    html_ = f'<!doctype html><html lang="ko"><head><meta charset="utf-8"><title>고객센터 컬럼 검토 결정</title><style>{CSS} body{{font-size:9.4pt}} h2.t{{page-break-before:auto;margin-top:22px}}</style></head><body>{"".join(b)}</body></html>'
    open(sys.argv[1], 'w', encoding='utf-8').write(html_)
    print(len(C))
