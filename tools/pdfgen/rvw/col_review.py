# 리뷰(마케팅·전시 묶음, 접두어 PRM) 컬럼 검토 결정 기록 (PM-101~PM-142, 2026-12-08). dsp/col_review.py 방식.
# 질문 원문은 줄이지 않고 orig/*.md(대화에서 낸 메시지 그대로)에 두고, 이 파일이 그 원문을 질문별로 나눠 결정 튜플을 만든다.
#   orig/0_패턴검토.md: 패턴 검토 원문 (PM-101 경위에 붙임)
#   orig/1_그룹1.md ~ 7_그룹7.md: PM-101~PM-141 결정 단계 질문 원문 (그룹 1 메시지에 전체 질문 목록)
#   orig/8_반영범위.md: 답을 모두 받은 뒤 알린 반영 범위와 반영 전 확인 질문 1개 (PM-142, 답 "a, 반영해")
# 튜플: (번호, 제목, 대상, 경위(마크다운 원문), 선택지[(기호, 방식, 장점, 단점)], 추천, 이유, 선택, 답변, 반영)
# 사용: python3 col_review.py <출력.html>  (render.py가 C를 읽어 범위 PM-101~PM-n을 표시한다)
import sys, os, html, re
HERE = os.path.dirname(os.path.abspath(__file__))
def _rd(n): return open(os.path.join(HERE, 'orig', n), encoding='utf-8').read()
ORIG = {k: _rd(n) for k, n in [(0, '0_패턴검토.md'), (1, '1_그룹1.md'), (2, '2_그룹2.md'), (3, '3_그룹3.md'), (4, '4_그룹4.md'),
                                (5, '5_그룹5.md'), (6, '6_그룹6.md'), (7, '7_그룹7.md'), (8, '8_반영범위.md'),
                                (9, '9_법률그룹1.md'), (10, '10_법률그룹2.md')]}
ANS = {1: 'a, a, a, a, a, a', 2: 'a, a, a, a, a', 3: 'a, a, a, a, a,', 4: 'a, a, a, a,', 5: 'a, a, a, a, a, a, a', 6: 'a, a, a, a, a, a, a, a', 7: 'a, a, a, a, a, a', 8: 'a, 반영해', 9: 'a, a,', 10: 'a, a, a,'}
GNAME = {1: '작성 자격', 2: '작성 당시 사본', 3: '평가 항목', 4: '사진', 5: '게시 상태·신고', 6: '반응·집계', 7: '보상·법정 공개·보관', 8: '반영 전 확인', 9: '권리침해 삭제 요청', 10: '적립·임직원·사진 활용'}
GLABEL = {8: '반영 전 확인', 9: '법률 그룹 1', 10: '법률 그룹 2'}
RV, ME, RP, HP = '`PRM_REVIEW`', '`PRM_REVIEW_MEDIA`', '`PRM_REVIEW_REPORT`', '`PRM_REVIEW_HELPFUL`'
TARGET = {
 'PM-101': f'{RV} 작성 조건', 'PM-102': '정책값 `REVIEW_WRITE_PERIOD`', 'PM-103': f'{RV} 반품 숨김', 'PM-104': f'{RV} `MEMBER_ID`', 'PM-105': '회원 `REVIEW_RESTRICTED_YN`', 'PM-106': '비회원 주문',
 'PM-107': f'{RV} `SKU_ID`·`SOURCE_CLAIM_ITEM_ID`', 'PM-108': f'{RV} 체형 사본 그룹', 'PM-109': '회원 `BODY_REVIEW_DISCLOSURE_CD` 조회', 'PM-110': f'{RV} 등급 사본 그룹', 'PM-111': f'{RV} `STYLE_ID`·`STYLE_COLOR_ID`',
 'PM-112': f'{RV} `RATING_VAL`', 'PM-113': f'{RV} `SIZE_FEEDBACK_CD`', 'PM-114': f'{RV} `DETAIL_RATING_JSON`, 그룹 `REVIEW_DETAIL_RATING_ITEM`', 'PM-115': f'{RV} `REVIEW_BODY_CN`', 'PM-116': '금칙어·개인정보 패턴 검사',
 'PM-117': f'{ME}', 'PM-118': f'{RV} `PHOTO_REVIEW_YN`', 'PM-119': f'{ME} 노출 그룹', 'PM-120': f'{ME} `FILE_DELETE_DUE_AT`',
 'PM-121': f'{RV} `REVIEW_STATUS_CD`', 'PM-122': f'{RV} `HIDDEN_REASON_CD`', 'PM-123': f'{RV} 작성자 삭제, 내용 비움', 'PM-124': f'{RP}', 'PM-125': f'{RV} `OPEN_REPORT_CNT`', 'PM-126': f'{RV} 이의제기 그룹', 'PM-127': f'{RV} 수정 그룹',
 'PM-128': f'{HP}, {RV} `HELPFUL_CNT`', 'PM-129': f'{RV} 판매자 답글 그룹', 'PM-130': f'{RV} 베스트 그룹', 'PM-131': '상품 리뷰 캐시 배치', 'PM-132': f'{RV} `REVIEW_GROUP_STYLE_ID`', 'PM-133': '집계 대상 상태',
 'PM-134': '컬러별 평점 (조회)', 'PM-135': f'{RV} 인덱스',
 'PM-136': f'{RV} 적립 그룹', 'PM-137': f'{RV} 대가 표시', 'PM-138': '사용후기 정보 공개 화면', 'PM-139': f'{RV} 비식별화', 'PM-140': '주문 10년 삭제 단계', 'PM-141': '테이블 4개 차수',
 'PM-142': '전시 `PRM_NOTICE.NOTICE_TYPE_CD`',
 'PM-143': f'{RV} 권리침해 임시조치 그룹, 숨김 사유 `RIGHTS_INFRINGEMENT_TEMP`', 'PM-144': '임시조치 만료 처리 (일 배치)',
 'PM-145': f'{RV} `COMPENSATION_TYPE_CD` 값 `EMPLOYEE`', 'PM-146': '리뷰 적립 조건, 베스트 선정 기준 공개', 'PM-147': f'{ME} 마케팅 활용 동의 그룹',
}
REF = {
 'PM-101': '작성 조건은 주문 상품 배송 완료 일시가 있을 때(앱 검사), `ORDER_ITEM_ID` 설명.',
 'PM-102': '정책값 `REVIEW_POLICY.REVIEW_WRITE_PERIOD` 90일 [예], 기한은 컬럼 없이 배송 완료 일시로 계산.',
 'PM-103': '남은 수량 0이면 작성 거부(앱), 반품 완료 트랜잭션이 숨김 `ORDER_RETURNED`(클레임 넘김), 적립 회수는 PM-136 A.',
 'PM-104': '작성 회원 = 주문 회원(`MEMBER_ID` 설명).',
 'PM-105': '작성·수정 때 회원 `REVIEW_RESTRICTED_YN` 확인(앱), 숨김 사유 `SANCTIONED`.',
 'PM-106': '회원만. 비회원 주문은 가입 뒤 CI 연결로 회원 주문이 되면 작성(정책명세).',
 'PM-107': '`SKU_ID`(작성 때 마지막 끝난 교환 SKU), 값 참조 `SOURCE_CLAIM_ITEM_ID`, 수정 때 다시 정함.',
 'PM-108': '체형 사본 6개(키·몸무게·평소 상의·하의·허리·신발), 리뷰마다 고칠 수 있음, 동의 없으면 NULL.',
 'PM-109': '컬럼 없음, 조회 때 회원 개인 설정 `BODY_REVIEW_DISCLOSURE_CD`(정책명세).',
 'PM-110': '`GRADE_ID` FK + `GRADE_DISPLAY_NM_SNAPSHOT`.',
 'PM-111': '`STYLE_ID` FK + (`STYLE_ID`, `STYLE_COLOR_ID`) 복합 FK → 상품 스타일 컬러 UK, IX.',
 'PM-112': '`RATING_VAL` `TINYINT` CK 1~5.',
 'PM-113': '`SIZE_FEEDBACK_CD` 값 3개(그룹 `SIZE_FEEDBACK`), 사이즈 체계 없는 상품만 NULL(앱).',
 'PM-114': '`DETAIL_RATING_JSON` + 컬럼 없는 공통코드 그룹 `REVIEW_DETAIL_RATING_ITEM`(값 4개는 반영 때 넣은 [제안] 예시, `CONFIRM`).',
 'PM-115': '`REVIEW_BODY_CN` `VARCHAR(1000)`, 정책값 `REVIEW_MIN_BODY_LENGTH` 10 [예].',
 'PM-116': '전시 검색 사전 `BLOCKED` 재사용(저장 거부), 연락처·계좌·URL 패턴은 숨김 `PERSONAL_INFO_EXPOSED`(정책명세).',
 'PM-117': '`PRM_REVIEW_MEDIA`(사진·영상, 영상 재생 시간·썸네일 CK), 정책값 `REVIEW_MEDIA_MAX_CNT` 5·`REVIEW_VIDEO_MAX_CNT` 1, UK (리뷰, 순서).',
 'PM-118': '`PHOTO_REVIEW_YN` 캐시, 미디어 변경 트랜잭션이 고침·매일 검증.',
 'PM-119': '미디어 노출 상태·숨김 사유(리뷰 숨김 사유 그룹 재사용)·관리자·일시, CK.',
 'PM-120': '`FILE_DELETE_DUE_AT` + IX, 정책값 `REVIEW_DELETED_MEDIA_RETENTION` 30일·`REVIEW_HIDDEN_MEDIA_RETENTION` 12개월 [예], 배치 넘김. 반영 해석: 작성자 삭제 때 행을 바로 지우지 않고 예정 일시를 채워 배치가 파일과 행을 함께 지움(행이 없으면 배치가 파일을 찾을 수 없어서).',
 'PM-121': '상태 4개, 상태 변경 일시, 상태 이력 `SYS_STATUS_HIST`(시스템 넘김: 대상 유형 값).',
 'PM-122': '숨김 사유 9개(그룹 `REVIEW_HIDDEN_REASON`, 설명에 자동 숨김·이의제기 가능 여부, 정의서 값 설명으로 두고 `ATTR` 칸 형식은 공통코드 PDF), 숨김·관리자 삭제 ⇔ 사유 CK.',
 'PM-123': '작성자 삭제는 상태, 내용 비움 예정·비움 일시 2개(반영 때 더한 컬럼, 본문 NULL ⇔ 비움 일시 CK), 배치가 본문·세부 평가·답글을 비우고 미디어 정리.',
 'PM-124': '`PRM_REVIEW_REPORT` 복합 PK, 사유(숨김 사유 그룹 재사용), 처리 결과 3개·처리 일시 CK.',
 'PM-125': '`OPEN_REPORT_CNT` 캐시, 정책값 `REVIEW_REPORT_HIDE_CNT` 5 [예], 숨김 `REPORT_ACCUMULATED`.',
 'PM-126': '이의제기 일시·내용·결과(값 2개)·처리 일시·관리자, CK, 알림 넘김.',
 'PM-127': '`LAST_EDITED_AT`·`EDIT_CNT`, 기한은 작성 기한과 같음, 수정 때 사본 다시 정함.',
 'PM-128': '`PRM_REVIEW_HELPFUL` 복합 PK, `HELPFUL_CNT` 캐시.',
 'PM-129': '답글·관리자·일시·수정 일시, CK, 시스템 넘김(데이터 변경 대상)·알림 넘김.',
 'PM-130': '`BEST_SELECTED_AT`·관리자 CK, 적립은 `ADMIN_GRANT`.',
 'PM-131': '`AGGREGATE_CHANGED_AT` + IX, 정책값 `REVIEW_AGGREGATE_INTERVAL` 10분 [예], 배치 넘김(`PRM_REVIEW_AGGREGATE`), 상품 넘김.',
 'PM-132': '`REVIEW_GROUP_STYLE_ID` FK → `PRD_STYLE`, 상품 넘김(캐시는 세대 묶음 합산).',
 'PM-133': '게시 + 신고 누적 숨김(관리자 확정 전)만 집계(정책명세).',
 'PM-134': '컬럼 없음, 리뷰 조회 집계(`IX_PRM_REVIEW_STYLE_COLOR`).',
 'PM-135': '정렬 4개(최신·도움·별점 높은·낮은 순)·필터(포토·컬러·사이즈·체형), IX 3개 (세대 묶음 키, 상태, …).',
 'PM-136': '`POINT_LEDGER_ID` 값 참조·`POINT_TRIGGER_CD` 값 2개 CK, 결제 넘김(회수).',
 'PM-137': '`COMPENSATION_TYPE_CD` 값 4개·`COMPENSATION_DISCLOSURE_DESC` CK, 이벤트 적립 일괄 안내 [확인 필요: 법무](`CONFIRM`).',
 'PM-138': '공개 정보는 전시 공지 유형 `REVIEW_POLICY`(PM-142 A)와 게시 버전 이력, 숫자는 정책값·숨김 사유에서(정책명세).',
 'PM-139': '`MEMBER_ID` NULL 허용 + `WRITER_DEIDENTIFIED_AT` CK, 탈퇴 확정 트랜잭션 단계(회원 넘김). 반영 해석: 사진은 숨김 상태로 바꾸지 않고 파일 삭제 예정 일시를 채움(비식별화된 리뷰의 사진은 화면에 내지 않음).',
 'PM-140': '`ORDER_ITEM_ID` FK + UK 그대로, 주문 10년 삭제 배치가 미디어·신고·도움돼요 → 리뷰 → 주문 상품 순(주문·배치 넘김).',
 'PM-141': '테이블 4개 모두 2차, 1차 DDL 그대로.',
 'PM-142': '전시 공지 유형 값 `REVIEW_POLICY`(리뷰 운영 정책) 추가, 번호는 리뷰 블록 안, 전시 결정 PM-75 반영 칸에 [보완].',
 'PM-143': '숨김 사유 `RIGHTS_INFRINGEMENT_TEMP`(10개째), 리뷰 그룹 "권리침해 임시조치": 임시조치 종료 일시 `TEMP_MEASURE_END_AT`(사유 ⇔ NOT NULL, 상태 변경 + 30일 이내 CK)·요청 접수 문의 ID `RIGHTS_REQUEST_INQUIRY_ID`(고객센터 `CLM_INQUIRY` 값 참조, 사유면 필수 CK), 본문 자리 공시 문구·신청인·작성자 통지(알림 넘김)·약관과 리뷰 운영 정책 공지에 절차(정책명세), 고객센터 넘김(비회원 권리침해 접수), 정책값 `REVIEW_TEMP_MEASURE_PERIOD` 30일 [예](법정 상한).',
 'PM-144': '재게시 요청은 이의제기 칸(설명 보완), 요청 없으면 만료 때 일 배치 `PRM_REVIEW_PURGE` 단계가 관리자 삭제로(사유 그대로), 정책값 `REVIEW_TEMP_MEASURE_ALERT_DAYS` 3일 [예], IX `TEMP_MEASURE_END_AT`, 배치 넘김.',
 'PM-145': '대가 유형 값 `EMPLOYEE`(5개째), 작성 트랜잭션이 주문 상품 임직원 할인 금액·작성 때 임직원 자격으로 자동 설정·표시 문구 필수(기존 CK), 베스트·리뷰 적립 이벤트 제외(앱 검사).',
 'PM-146': '컬럼 없음. 정책명세 적립 조에 별점·내용 조건 금지와 베스트 선정 기준·적립 금액 공개(리뷰 운영 정책 공지), 프로모션 넘김(리뷰 계기 이벤트 등록 화면에 별점·내용 조건 칸 없음).',
 'PM-147': '리뷰 미디어 그룹 "마케팅 활용 동의": `MARKETING_USE_CONSENT_YN`(기본 N)·`MARKETING_USE_CONSENTED_AT`(Y ⇔ NOT NULL CK), 철회는 N·일시 비움, 전시 넘김(동의한 사진만 콘텐츠에서 고름, 철회 때 사용 허용 종료와 연결 PM-72 A). 테스트 데이터 미디어 1 동의.',
}
def _sections(md):
    out = []
    for m in re.finditer(r'^### (?:(PM-\d+)\.? |반영 전 확인 질문 \((PM-\d+)\))([^\n]*)\n(.*?)(?=^### |^---|^# |^## |\Z)', md, re.S | re.M):
        out.append((m.group(1) or m.group(2), m.group(3).strip() or '전시 공지 유형 "리뷰 운영 정책" 추가', m.group(4).strip()))
    return out
def _opts(body):
    rows = [l for l in body.split('\n') if l.startswith('| ')]
    assert rows and rows[0].startswith('| 기호'), body[:80]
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
    return re.split(r'\n\| 기호', body)[0].strip()

C = []
_first = {}
GROUP_OF = {}
for g in range(1, 11):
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
                pre = ('경위: choineiu24 계정, 전시 설계(PM-50~PM-100) 커밋 뒤 사용자 "다음 진행 제안해" → 제안 A(리뷰 설계, 마케팅·전시 묶음의 마지막 도메인) "a" → 패턴 검토(아래 원문) → "다음 진행" → 결정 단계 질문 41개 7개 그룹 (2026-12-07~2026-12-08). '
                       '번호는 같은 묶음 전시 번호 뒤(PM-101부터, 도메인 통합 DG-8 A).\n\n'
                       '[패턴 검토 원문]\n' + ORIG[0].strip() + '\n\n' + pre)
            if g == 9:
                pre = ('경위: 리뷰 반영(PM-101~PM-142) 뒤 사용자 "용어집, 화면, 법률 검토 진행" → 법률 검토부터 `docs/pdf/법률/` 원문(전자상거래법 21조·21조의4와 시행령 27조의3, 정보통신망법 44조의2·44조의3, 부당한 표시·광고 고시 12-나·Ⅱ 3-나, 개인정보 보호법)과 리뷰 설계 대조 → 빈 곳 5개를 질문 2개 그룹으로 (2026-12-08). '
                       '처음 메시지를 영어로 내 사용자 지적("한국말로 해라")으로 같은 내용을 한국어로 다시 냈고, 아래는 한국어로 다시 낸 원문이다(첫 줄 사과 문장은 뺌). 대조 결과와 질문 목록은 메시지 앞부분.\n\n' + pre)
            if g == 8:
                pre = '경위: 그룹 1~7 답을 모두 받은 뒤 반영 범위와 반영 해석을 알리며 물은 확인 질문 (2026-12-08). 답 "a, 반영해".\n\n' + pre
            why = pre + why
            _first[g] = no
        else:
            why = f'그룹 {g}의 앞부분 원문은 {_first[g]} 경위.\n\n[질문 원문]\n' + why
        GROUP_OF[no] = g
        C.append((no, ti, TARGET[no], why, _opts(body), rec, rs, a, f'{GLABEL.get(g, f"그룹 {g}")} ({GNAME[g]}) 답 "{ANS[g]}" ({no} {a})' + (', 추천안' if a == rec else ''), REF[no]))

# 2026-12-10 넘김 받기 2-3 (PM-148~PM-150). 질문 원문은 handoff/orig_2026-12-10d.md (handoff/q1210.py make)
sys.path.insert(0, os.path.join(HERE, '..', 'handoff'))
from q1210 import make as _hmake
_h1210d = _hmake('orig_2026-12-10d.md', '경위: 2026-12-10 wyffashion 계정. 넘김 받기 2-2 커밋(`d32d938`) 뒤 사용자 "다음 작업 제안" → 제안 A(넘김 받기 2-3: 마케팅·전시·고객 지원 묶음 안 도메인끼리) "a" → 질문 6개 2개 그룹(그룹 1 마케팅·전시 PM-148~PM-150, 그룹 2 고객 지원 CL-92~CL-94), 처음 답 "a"를 되물어 답 "a, a, a/a, a, a", 모두 추천안. 번호는 같은 묶음 마지막 번호 뒤(도메인 통합 DG-8 A)이고, 마케팅·전시는 리뷰 기록, 고객 지원은 고객센터 기록에 이어 적는다. 원문 전체는 `tools/pdfgen/handoff/orig_2026-12-10d.md`.\n\n')
def _h(no, target, ref, first=None):
    e = _h1210d(no, target, 'A', '그룹 1 (마케팅·전시) 답 "a, a, a"', ref, first)
    return (e[0], e[1], e[2], e[3], e[4], e[5], e[6], e[7], e[8], e[9])
C += [
 _h('PM-148', '`PRM_REVIEW.RIGHTS_REQUEST_INQUIRY_ID`', '값 참조를 FK → `CLM_INQUIRY`(둘 다 2차, 제약도 2차)로, IX `IX_PRM_REVIEW_RIGHTS_REQUEST_INQUIRY_ID`. 설명의 "고객센터 설계 전"을 지우고 업무 구분 권리침해·대상 리뷰 필수(CL-44 A, CL-83 A)·신청인 통지 수단(CL-89 A)·문의 행 유지(CL-80 A)를 적음. `CONFIRM` "권리침해 접수"와 정책명세 `OPEN` 같은 문장을 지움, 정책명세 권리침해 삭제 요청 2항 끝 문장. 같이 `CONFIRM` "다른 도메인 반영"도 지움(넘김 받기 2-1~2-3으로 넘김 줄이 모두 [반영]). 리뷰 정책명세 넘김(클레임·전시·고객센터·프로모션) [반영], 고객센터 정책명세 넘김(리뷰) [반영]. ERD 리뷰 쪽에 `CLM_INQUIRY` 상자.'),
 _h('PM-149', '전시 `PRM_DISPLAY_CONTENT` `BODY_BLOCK_JSON`·`USAGE_ALLOWED_UNTIL_AT`', '테이블·컬럼 추가 없음. 본문 블록 설명에 출처 키 `reviewMediaId`와 저장 때 동의 검사(앱), 사용 허용 종료 설명에 동의 철회 때 철회 시각으로 당김. 전시 정책명세 전시 콘텐츠 조 새 항(2차), 리뷰 미디어 `MARKETING_USE_CONSENT_YN` 설명 끝 문장.', first='PM-148'),
 _h('PM-150', '프로모션 `PRM_DISCOUNT_POLICY` `ACCRUAL_TRIGGER_CD`, 테이블 수준 CHECK', '새 CHECK: 리뷰 계기(`REVIEW_WRITTEN`, `PHOTO_REVIEW_WRITTEN`)면 `EMPLOYEE_EXCLUDED_YN = Y`. 적립 계기 설명 끝 문장, 프로모션 정책명세 이벤트 적립 조 새 항(2차, 임직원 구매 리뷰 적립 안 함 앱 검사·별점·내용 조건 없음·적립 금액 공지).', first='PM-148'),
]
# 2026-12-12 사은품·운영자재 넘김 받기 (PM-151~PM-152, 프로모션 결정이지만 묶음 마지막 번호 뒤라 PM-148~PM-150처럼 이 기록에). 질문 원문은 handoff/orig_2026-12-12.md, 경위·질문 목록은 재고 IC-525 경위
from q1212 import entry as _h1212
C += [
 _h1212('PM-151', '프로모션 `PRM_DISCOUNT_POLICY` `FREEBIE_ITEM_ID`, `SUBSTITUTE_FREEBIE_ITEM_ID`',
  '두 칸을 FK → `SCM_FREEBIE_ITEM`(창고, 둘 다 2차)로, IX 설명의 "(FK 예정)"을 FK로. 사은품 설명에 사용 여부 N 품목은 새 행사에 걸지 않음(앱 검사, 창고 WC-123 A). `CONFIRM` "사은품 마스터" 항목과 정책명세 `OPEN` 같은 문장을 지움. 정책명세 총칙 범위 항 문장. ERD 프로모션 관계 요약에 사은품 품목 상자·선 2개.'),
 _h1212('PM-152', '프로모션 정책명세 사은품 행사 조, `SUBSTITUTE_FREEBIE_ITEM_ID` 설명',
  '컬럼 없음. 정책명세 사은품 행사 조에 새 항(품목 중지를 막지 않고 정책도 자동으로 바꾸지 않음, 중지 트랜잭션이 진행 중 정책 목록을 보이고 MD 알림, 그 뒤 새 주문은 사용 중인 대체 사은품 → 없으면 사은품 없이, 유의 사항 "소진 시 종료·대체"로 안내, 정책 수정은 PM-37 A대로). 대체 사은품 설명 끝 문장. 중지 화면의 정책 목록과 MD 알림 종류는 창고·알림 구현 때.'),
]
# 2026-12-13 프론트엔드 구현이 앞서 간 설계 반영 (PM-153, 전시 결정이지만 묶음 마지막 번호 뒤라 PM-148~PM-152처럼 이 기록에). 질문 원문은 handoff/orig_2026-12-13-fe.md (handoff/q1213fe.py, bellashoes24 계정)
from q1213fe import entry as _h1213fe
C += [
 _h1213fe('PM-153', '전시 정책명세 페이지·섹션·아이템 조, 고객 화면 `메인_화면.pdf`',
  '컬럼 없음. 전시 정책명세 페이지·섹션·아이템 조 새 7항(1차, 전시 정책명세에 처음 `P1`): 1차 메인은 편성 테이블 없이 고객 앱 설정(히어로·배너 문구·이미지·링크)과 고객 상품 목록(성별·신상품순, 줄마다 8개)으로 짜고, 바꾸려면 배포, 2차에 편성 페이지(메인 유형)로 바꿈. '
  '새 고객 화면 `screen/member_main.html` → `docs/pdf/화면/회원/메인_화면.pdf`(1쪽, 구현 IM-353 B·IM-354 A의 순서: 히어로 → Women\'s New In → 배너 → Men\'s New In → 배너 → Shop by Category). 성별 줄이 읽는 성별 조건은 상품 PC-355(reviewelio24 계정 커밋 뒤 반영).'),
]
assert [c[0] for c in C] == [f'PM-{i}' for i in range(101, 101 + len(C))], [c[0] for c in C]
CHANGED = {   # 2026-12-25 상품평 확정(사용자 답 1번 창 07:30·07:35, 22번 창)으로 바뀐 앞선 결정. 본문은 당시 기록이라 고치지 않는다. 출처 docs/db/3차재설계/상품평_확정표_2026-12-25.md 7-1장
 'PM-107': '작성 당시 사본은 리뷰 행이 아니라 1:1 테이블 `PRM_REVIEW_WRITER_SNAPSHOT`에 둔다. 내용은 같다 (PM-407 A).', 'PM-108': '체형 사본은 1:1 테이블 `PRM_REVIEW_WRITER_SNAPSHOT`에 둔다 (PM-407 A). 체형을 받는 것은 PM-417의 답 뒤로 미뤘다.', 'PM-110': '등급 사본은 1:1 테이블 `PRM_REVIEW_WRITER_SNAPSHOT`에 둔다. 내용은 같다 (PM-407 A).',
 'PM-109': '공개는 상품평마다 고른다. 처음 값은 공개하지 않음이고, 회원 설정의 공개 범위는 화면의 처음 값으로만 쓴다.',
 'PM-117': '사진만 받는다. 최대 5장, JPG·PNG, 한 장 10MB이고 영상은 이번 범위에서 뺐다 (PM-415 A, PM-418 A).', 'PM-119': '노출 제한 행 `PRM_REVIEW_MODERATION`이 원본이고 사진 행의 숨김 칸은 사본이다. 사진의 숨김에도 이의를 낼 수 있다 (PM-430 A).',
 'PM-120': '고객이 지운 사진은 30일을 기다리지 않고 바로 접근을 막고 파기한다 (PM-425 A, PM-415 A 조건 4). 숨긴 사진은 12개월이 아니라 까닭마다 다르게 둔다: 신고·관리자 숨김 90일, 이의 기각 뒤 30일, 관리자 삭제 30일, 권리침해는 판단하면 바로 (PM-436 A). 뺀 사진 가운데 권리침해로 가렸거나 처리 전 신고·이의가 있는 것만 늦어도 30일까지 둔다 (PM-434 A).', 'PM-121': '상태가 5개다. 10년 삭제가 지우는 중인 "파기 중" `PURGING`을 더했다 (PM-407 A).',
 'PM-122': '숨김 사유가 11개다. "배송 완료 취소" `DELIVERY_REVERTED`를 더했고 이의를 받지 않는다 (PM-427 A).', 'PM-123': '사진은 바로 파기하고 글만 30일 뒤에 비운다 (PM-415 A 조건 4).', 'PM-124': '글이 바뀌면 같은 회원이 다시 신고할 수 있고, 글·사진·답글을 따로 신고한다. 복합 PK 대신 대리 PK와 함수 UK를 쓴다 (PM-410 A).',
 'PM-125': '건수가 아니라 서로 다른 회원 5명으로 센다. 사진 신고는 그 사진만 숨기고 답글 신고는 세지 않는다 (PM-422 A, PM-424 A, PM-415 A). 지금 판의 유효한 신고만 세고, 허위로 확정된 신고가 1년에 3번인 회원은 세지 않는다 (PM-428 A, PM-429 C를 고침).', 'PM-126': '이의는 숨김 회차마다 1건씩 남긴다. 숨긴 관리자와 신고를 인정한 관리자는 심사하지 못하고, 결과를 적어야 다시 보인다. 작성 기한이 지나도 숨긴 날부터 90일 안이면 낼 수 있다 (PM-407 A, AD-56 A, PM-433 A, PM-414 A 조건 1, PM-436 A).',
 'PM-128': '취소해도 행을 남긴다. 의심되는 누름은 수에서 빼고 되돌릴 수 있으며, 수는 1분마다 모아서 반영한다 (PM-409 A). 조작을 가리는 규칙 3개는 독립 검증 전까지 꺼 둔다 (PM-435 A).', 'PM-139': '만든 사람과 고친 사람 칸도 `WITHDRAWN`으로 바꾸고, 비식별화 일시는 날짜만 적는다 (PM-426 A). 탈퇴한 회원의 사진은 30일 뒤가 아니라 바로 파기한다 (PM-436 A).',
 'PM-140': '사진 파일을 리뷰 정리 작업이 먼저 지우고, 노출 제한과 작성 당시 사본도 지우는 차례에 넣는다 (PM-421 A).', 'PM-143': '문의 기능을 열기 전에는 전화와 이메일로 받고 접수 시각과 신청인 통지 시각을 남긴다. 30일은 숨긴 때부터 센다 (PM-416 A).', 'PM-144': '재게시 요청이 없으면 일 배치가 저절로 지우는 것을 보류한다. 기한 7일 전, 3일 전부터 매일, 1일 전 최고 관리자 이관으로 알리고 저절로 공개하거나 지우지 않는다 (PM-432 보류, 법률 검토 뒤 다시 정함).', 'PM-147': '철회해도 동의 일시를 지우지 않고 철회 일시를 함께 남긴다 (PM-412 A).',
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
    b.append(f'<h2 class="t">{no}. {il(ti)}</h2>' + (f'<div class="box" style="border-color:#c00;color:#900">변경 안내 (2026-12-25): {il(CHANGED[no])} 아래 본문은 당시 기록이다.</div>' if no in CHANGED else '') + f'<table class="info"><tr><td>대상</td><td>{il(tg)}</td></tr><tr><td>경위·질문 원문</td><td>{md(why)}</td></tr></table>')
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
    b = ['<h1>리뷰 (마케팅·전시) 컬럼 검토 결정 (PM-101~%s)</h1>' % C[-1][0],
         f'<div class="meta">자체 브랜드 패션 온라인몰 DB 설계 · MySQL 8.4 LTS (MY-1~MY-14) · 2026-12-08 · {done}개 결정, {len(C)-done}개 답변 전 · 추천과 다른 선택 {nb}개 (모두 추천안)</div>',
         '<div class="box">마케팅·전시 묶음의 리뷰 도메인 처음 테이블 4개의 결정이다(차수는 3차, 차수-2 A). 2026-12-25 확정으로 테이블이 6개가 되었고, 바뀐 결정에는 변경 안내가 있다. 패턴 검토(축 8개) 뒤 결정 단계에서 7개 그룹으로 물은 질문 41개(PM-101~PM-141)와, 답을 모두 받은 뒤 반영 범위를 알리며 물은 확인 질문 1개(PM-142 전시 공지 유형), 법률 검토 대조로 물은 질문 5개(PM-143~PM-147)다. '
         '패턴 검토 원문과 전체 질문 목록은 PM-101 경위에, 반영 범위 원문은 PM-142 경위에, 법률 대조 결과는 PM-143 경위에 있다. 질문 원문은 대화에서 낸 메시지를 줄이지 않고 옮겼다. 굵은 기호가 추천안이고, 추천은 참고용이다. 고른 안은 파란 행이다.</div>',
         '<h2>목록</h2><table><tr><th>번호</th><th>제목</th><th>대상</th><th>추천</th><th>선택</th></tr>']
    for c in C:
        b.append(f'<tr><td class="n">{c[0]}</td><td>{il(c[1])}</td><td>{il(c[2])}</td><td class="n">{c[5]}</td><td class="n">{c[7] or "답변 전"}</td></tr>')
    b.append('</table>')
    for c in C:
        b.append(one(c))
    html_ = f'<!doctype html><html lang="ko"><head><meta charset="utf-8"><title>리뷰 컬럼 검토 결정</title><style>{CSS} body{{font-size:9.4pt}} h2.t{{page-break-before:auto;margin-top:22px}}</style></head><body>{"".join(b)}</body></html>'
    open(sys.argv[1], 'w', encoding='utf-8').write(html_)
    print(len(C))
