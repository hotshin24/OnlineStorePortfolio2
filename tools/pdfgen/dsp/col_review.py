# 전시(마케팅·전시 묶음, 접두어 PRM) 컬럼 검토 결정 기록 (PM-50~PM-100, 2026-12-07). prm/col_review.py 방식.
# 질문 원문은 줄이지 않고 orig/*.md(대화에서 낸 메시지 그대로)에 두고, 이 파일이 그 원문을 질문별로 나눠 결정 튜플을 만든다.
#   orig/0_패턴검토.md: 패턴 검토 원문 (PM-50 경위에 붙임)
#   orig/1_그룹1.md ~ 7_그룹7.md: PM-50~PM-92 결정 단계 질문 원문 (그룹 1 메시지에 전체 질문 목록)
#   orig/8_반영범위.md: 답을 모두 받은 뒤 알린 반영 범위와 반영 전 확인 질문 1개 (PM-93, 답 "a 진행")
#   orig/9_추가확인.md: 만들기 전에 찾은 빠진 아웃박스 확인 질문 (PM-94, 답 "a")
#   orig/10_법률그룹1.md, 11_법률그룹2.md: 법률 검토 대조 결과와 질문 (PM-95~PM-100, 답 "a, a, a, / a, a, a")
# 튜플: (번호, 제목, 대상, 경위(마크다운 원문), 선택지[(기호, 방식, 장점, 단점)], 추천, 이유, 선택, 답변, 반영)
# 사용: python3 col_review.py <출력.html>  (render.py가 C를 읽어 범위 PM-50~PM-n을 표시한다)
import sys, os, html, re
HERE = os.path.dirname(os.path.abspath(__file__))
def _rd(n): return open(os.path.join(HERE, 'orig', n), encoding='utf-8').read()
ORIG = {k: _rd(n) for k, n in [(0, '0_패턴검토.md'), (1, '1_그룹1.md'), (2, '2_그룹2.md'), (3, '3_그룹3.md'), (4, '4_그룹4.md'),
                                (5, '5_그룹5.md'), (6, '6_그룹6.md'), (7, '7_그룹7.md'), (8, '8_반영범위.md'), (9, '9_추가확인.md'),
                                (10, '10_법률그룹1.md'), (11, '11_법률그룹2.md')]}
ANS = {1: 'a, c, b, a, a, a,', 2: 'a, a, c, a, a, a, b,', 3: 'a, a, b, a, a, a,', 4: 'a, a, a, a, a, a, a', 5: 'a, a, a, a', 6: 'a, a, a, a, a', 7: 'a, a, a, a, a, a, a, a', 8: 'a 진행', 9: 'a', 10: 'a, a, a,', 11: 'a, a, a'}
GNAME = {1: '전시 카테고리', 2: '기획전', 3: '화면 편성', 4: '콘텐츠·브랜드관·공지', 5: '노출 조건', 6: '정렬·랭킹·검색', 7: '변경 기록·보관·다른 도메인 연결', 8: '반영 전 확인', 9: '만들기 전 확인', 10: '표시·광고', 11: '콘텐츠·상품 목록'}
GLABEL = {8: '반영 전 확인', 9: '추가 확인', 10: '법률 그룹 1', 11: '법률 그룹 2'}
CT, RU, EX, MP, OB, EH, ES = '`PRM_DISPLAY_CATEGORY`', '`PRM_DISPLAY_RULE`', '`PRM_DISPLAY_EXCEPTION`', '`PRM_DISPLAY_MAPPING`', '`PRM_DISPLAY_MAPPING_OUTBOX`', '`PRM_EXHIBITION`', '`PRM_EXHIBITION_SECTION`'
PG, SE, SI, CN, CP, NO, TG, SD, PH = '`PRM_DISPLAY_PAGE`', '`PRM_DISPLAY_SECTION`', '`PRM_DISPLAY_SECTION_ITEM`', '`PRM_DISPLAY_CONTENT`', '`PRM_DISPLAY_CONTENT_PRODUCT`', '`PRM_NOTICE`', '`PRM_DISPLAY_TARGET`', '`PRM_SEARCH_DICTIONARY`', '`PRM_DISPLAY_PUBLISH_HIST`'
TARGET = {
 'PM-50': f'{CT} 경로 그룹', 'PM-51': f'{RU}, {EX}', 'PM-52': f'{RU} 조건 그룹', 'PM-53': f'{MP} 단위', 'PM-54': f'{MP}, 재계산', 'PM-55': f'{CT} 사용 상태 그룹',
 'PM-56': f'{EH} 식별 그룹', 'PM-57': f'{ES}', 'PM-58': f'{ES} 구성 방식, {RU}·{EX}·{MP} 부모', 'PM-59': f'{EH} 상태 그룹', 'PM-60': '프로모션 `PRM_DISCOUNT_POLICY.EXHIBITION_ID`',
 'PM-61': '판매 종료·숨김 상품 조회', 'PM-62': f'{EH} 상품 상세 노출 그룹',
 'PM-63': f'{PG}, {SE}, {SI}', 'PM-64': f'{PG} 유형', 'PM-65': f'{SE} 유형, {SI} 유형 사본', 'PM-66': f'{SI} 대상 그룹', 'PM-67': f'{SI} 이미지 그룹', 'PM-68': '메인 예약 교체',
 'PM-69': f'{CN}', 'PM-70': f'{CP}', 'PM-71': f'{CN} `BODY_BLOCK_JSON`', 'PM-72': f'{CN} 사용 허용 그룹', 'PM-73': f'{PG} 브랜드관', 'PM-74': '중지 브랜드의 브랜드관', 'PM-75': f'{NO}',
 'PM-76': '노출 기간·채널·사용 여부 컬럼', 'PM-77': f'{TG}', 'PM-78': '승인 그룹', 'PM-79': '미리보기 링크',
 'PM-80': '정렬 방식 코드', 'PM-81': f'{EX} 핀', 'PM-82': '랭킹 원천', 'PM-83': f'{SD}', 'PM-84': '결과 없는 검색어',
 'PM-85': f'{PH}, 데이터 변경 로그', 'PM-86': f'{PH} 보존', 'PM-87': '주문·장바구니·위시리스트 기획전·콘텐츠 ID (넘김)', 'PM-88': '할인 정책·재고 이력 기획전 ID', 'PM-89': '삭제 방식·보관 기간',
 'PM-90': '캠페인 FK, 대량 발송 경계', 'PM-91': '배치 작업 5개 (배치 넘김)', 'PM-92': '테이블 16개 차수', 'PM-93': f'{RU}, {EX}, {MP} 부모 구조', 'PM-94': f'{OB}',
 'PM-95': f'{EH} `BENEFIT_MAX_DISCOUNT_RT`, {PH} 사본', 'PM-96': f'{SI} 노출 종료, 조회 조건', 'PM-97': f'{SE} `SALES_AGGREGATE_DAY_CNT`',
 'PM-98': f'{CN} 경제적 이해관계 표시 그룹', 'PM-99': '품절 상품 목록 순서 (조회 규칙)', 'PM-100': '목록 배송비 조건 문구 (화면)',
}
REF = {
 'PM-50': '`DEPTH1_CD`~`DEPTH3_CD`, 경로 키 생성 컬럼 `DISPLAY_CATEGORY_PATH_KEY_VAL` STORED UK, 상위 경로 키 자기 FK(상품 PC-209 A 방식), 3단계면 2단계 필수 CK.',
 'PM-51': '편입 규칙 + 예외 두 테이블(`PRM_DISPLAY_RULE`, `PRM_DISPLAY_EXCEPTION`), 제외 우선. 결과는 캐시(PM-54 A).',
 'PM-52': '조건 종류 4개(관리 분류·성별·브랜드·시즌), 같은 종류 OR·종류끼리 AND, 관리 분류·브랜드는 하위 포함. 종류 ⇔ 대상 칸 CHECK.',
 'PM-53': '메뉴 쪽 결과·예외는 `STYLE_COLOR_ID` NULL CHECK(스타일 단위).',
 'PM-54': '`PRM_DISPLAY_MAPPING` 캐시(물리 삭제), 상품·규칙 변경 때 아웃박스로 바로 재계산(아웃박스 테이블은 PM-94 A), 매일 검증 대조. 배치 `PRM_DISPLAY_MAPPING` 넘김.',
 'PM-55': '`USE_YN`·사용 상태 변경 일시·중지 사유(값 4개)·상세·후속 카테고리 자기 FK, 경로 키 재사용 금지(`SYS_RESERVED_KEY` 유형 `DISPLAY_CATEGORY_PATH`, 시스템 넘김).',
 'PM-56': '기획전 유형 5개, `EXHIBITION_NO` `EXH` + YYMM + `-` + 4자리 UK·형식 CK·`GET_LOCK` 채번·재사용 금지(시스템 넘김 유형 `EXHIBITION_NO`). 반영 해석: 형식 `VARCHAR(12)`.',
 'PM-57': '`PRM_EXHIBITION_SECTION`(탭), 기본 섹션 1행, 섹션별 노출 기간·채널·사용.',
 'PM-58': '섹션 구성 방식 `MANUAL`/`RULE`, 규칙·예외·캐시 부모에 기획전 섹션, 기획전 섹션만 컬러 조건·컬러 지정 예외. 수동 섹션에 규칙 금지는 테이블 간 조건(앱 검사 + 매일 검증).',
 'PM-59': '상태 6개(작성·검수 대기·예약·공개·종료·철회), 상태 변경 일시, 철회 사유 CHECK, 상태 이력은 `SYS_STATUS_HIST`(시스템 SY-3 A, 대상 유형 값은 시스템 넘김), 정책명세 부록 전이표.',
 'PM-60': '프로모션 `PRM_DISCOUNT_POLICY.EXHIBITION_ID`를 값 참조에서 FK → `PRM_EXHIBITION`으로(같은 묶음이라 프로모션 정의서를 바로 고침).',
 'PM-61': '편입 행은 남기고 조회 때 상품 노출 조각(구현 IM-33 A)으로 거름. 정책명세 노출 조.',
 'PM-62': '`DETAIL_PAGE_DISPLAY_YN`·`DETAIL_PAGE_PRIORITY_SN`(노출 Y면 필수 CK), 같으면 공개 시작이 늦은 것.',
 'PM-63': '편성 페이지·섹션·아이템 3개 테이블.',
 'PM-64': '페이지 유형 4개, 전시 카테고리·브랜드 FK·랜딩 경로 키 배타 CHECK, 사용 중 페이지 키 생성 컬럼 UK((유형, 대상)당 1개).',
 'PM-65': '섹션 유형 6개, UK (섹션 ID, 유형), 아이템이 유형 사본 + 복합 FK, 유형 ⇔ 대상 CHECK, 텍스트·자동 목록 CHECK.',
 'PM-66': '아이템 대상 스타일(+컬러 복합 FK)·기획전·콘텐츠·전시 카테고리·외부 URL 정확히 하나 CHECK.',
 'PM-67': 'PC·모바일 이미지 경로(배너 필수 CK)와 대체 텍스트(이미지 있으면 필수 CK).',
 'PM-68': '섹션·아이템 노출 기간으로 예약 교체(컬럼 그대로), 정책명세 편성 조.',
 'PM-69': '`PRM_DISPLAY_CONTENT`: 유형 4개, `CONTENT_NO` `CNT` + YYMM + 4자리, 상태·승인은 기획전과 같음, 캠페인 FK.',
 'PM-70': '`PRM_DISPLAY_CONTENT_PRODUCT`: 스타일 + 컬러 복합 FK, 이미지 키·X·Y 비율 함께 NULL CHECK, 정렬.',
 'PM-71': '`BODY_BLOCK_JSON`·`BODY_JSON_STRUCTURE_VER`.',
 'PM-72': '`USAGE_ALLOWED_UNTIL_AT`·`USAGE_CONDITION_MEMO_CN`, 종료 배치 `PRM_DISPLAY_USAGE_EXPIRE`, 정책값 `USAGE_EXPIRY_NOTICE_DAYS` 7, 알림 종류 넘김.',
 'PM-73': '편성 페이지 유형 `BRAND` + 브랜드 FK, 소개·로고는 상품 브랜드 마스터.',
 'PM-74': '자동 삭제 없음, 조회 때 후속 브랜드관으로(정책명세).',
 'PM-75': '`PRM_NOTICE`: 유형 3개, 유출 공지 사고 번호 형식 CK, 종료 ≥ 시작 + 30일·상단 고정 CK, 고객센터 넘김 "공지는 전시 소유", 시스템 SY-44 넘김 줄 닫기는 시스템 넘김. [보완] 2026-12-08 리뷰 PM-142 A로 유형 값 `REVIEW_POLICY`(리뷰 운영 정책, 전자상거래법 21조의4 사용후기 정보 공개, PM-138 A)를 더해 4개, 번호는 리뷰 블록 첫 자리 103361.',
 'PM-76': '노출 시작·종료·채널 JSON(다값 인덱스)·`USE_YN`을 기획전·기획전 섹션·편성 섹션·아이템·콘텐츠 각 행에.',
 'PM-77': '`PRM_DISPLAY_TARGET`: 부모 4개 배타 FK, 대상 구분 5개, 등급 FK, UK (부모 키, 대상 키), 행 없으면 모두. 정책값 `NEW_MEMBER_DAYS` [미정].',
 'PM-78': '작성·승인 관리자, 승인 일시, 승인자 ≠ 작성자 CHECK, 예약·공개·종료면 승인 필수 CHECK(기획전·콘텐츠·공지).',
 'PM-79': '테이블 없음, 서명 토큰 링크, 정책값 `PREVIEW_LINK_VALID_PERIOD` 48시간(질문 예시 값).',
 'PM-80': '정렬 방식 값 7개(그룹 `DISPLAY_SORT_METHOD`), 카테고리·기획전 섹션 기본 정렬, 자동 목록 정렬.',
 'PM-81': '예외 행 `PIN_SN`·`PIN_START_AT`·`PIN_END_AT`, 결과 캐시에 핀 순서 사본.',
 'PM-82': '테이블 없음, 상품 판매 캐시·판매 일 집계를 읽음(정책명세).',
 'PM-83': '`PRM_SEARCH_DICTIONARY`: 유형 3개, 대상 단어 JSON(동의어 필수 CK), 사용 중 단어 키 UK.',
 'PM-84': '테이블 없음, 검색어 로그 집계 화면, 동의어 추가로 처리(정책명세).',
 'PM-85': '`PRM_DISPLAY_PUBLISH_HIST`(기획전·콘텐츠·공지 승인 공개마다 1행), 편성 섹션·아이템은 데이터 변경 로그(시스템 넘김).',
 'PM-86': '최소 보존 일시 = 종료 + 6개월 CHECK, 정책값 `PUBLISH_RETENTION_PERIOD`, 원본은 마지막 보존 일시 전 삭제 금지.',
 'PM-87': '주문 넘김: 주문 상품 기획전·콘텐츠 번호 사본 2개, 장바구니 기획전·콘텐츠 ID FK. 회원 넘김: 위시리스트 `SOURCE_EXHIBITION_ID` FK.',
 'PM-88': '할인 정책이 남아 있으면 기획전 삭제 불가(삭제 방식 칸), 재고 넘김: `RELATED_EXHIBITION_ID` 값 참조 그대로·매일 점검 대조.',
 'PM-89': '테이블마다 삭제 방식·보유 기간 칸(카테고리·페이지·검색 사전 논리 삭제, 기획전·콘텐츠·공지 상태 종료 뒤 보존 일시 지나 물리 삭제, 캐시·핀·대상은 부모와 함께).',
 'PM-90': '기획전·콘텐츠 `CAMPAIGN_ID` FK → `PRM_CAMPAIGN`. 대량 발송은 알림 2차 설계 그대로.',
 'PM-91': '배치 넘김: `PRM_DISPLAY_PUBLISH`, `PRM_DISPLAY_MAPPING`, `PRM_DISPLAY_USAGE_EXPIRE`, `PRM_DISPLAY_PURGE`, `PRM_DISPLAY_DAILY_CHECK`(2차).',
 'PM-92': '테이블 16개 모두 2차(PM-94 A로 더한 아웃박스 포함), 1차 DDL 그대로.',
 'PM-93': '편입 규칙·예외·캐시는 부모 두 칸(`DISPLAY_CATEGORY_ID`, `EXHIBITION_SECTION_ID`) 정확히 하나 CHECK + 생성 부모 키 `PARENT_KEY_VAL` UK로 한 테이블씩.',
 'PM-94': '`PRM_DISPLAY_MAPPING_OUTBOX`(16번째, 2차): 계기 2개 ⇔ 대상 CHECK, 상태는 상품 `OUTBOX_PROCESS_STATUS` 재사용, 정책값 `MAPPING_OUTBOX_RETENTION` [미정], 상품 넘김(변경 트랜잭션이 1행).',
 'PM-95': '기획전 `BENEFIT_MAX_DISCOUNT_RT` `DECIMAL(4,1)`(0.1~100 CK), 승인 때 섹션 구성 상품(품절 제외) 할인율 통계 계산·최대보다 크면 승인 거부, 통계는 게시 버전 사본 JSON `benefit_evidence`, 매일 검증 대조·담당 알림. 테스트 데이터 기획전 501 40.0, 게시 이력 1·2에 근거.',
 'PM-96': '아이템 조회는 대상 기획전·콘텐츠가 공개 상태일 때만, 종료·철회 트랜잭션이 그 대상을 가리키는 아이템 노출 종료를 당김(비었거나 더 늦을 때), 매일 검증. 컬럼 없음.',
 'PM-97': '편성 섹션 `SALES_AGGREGATE_DAY_CNT`(1~365, `BEST` 자동 목록이면 필수 CK), 화면 "최근 n일 판매량 기준", 원천 상품 판매 일 집계. 테스트 데이터 섹션 5 주간 베스트 7일. 카테고리·기획전 기본 판매량순 표시는 `CONFIRM`.',
 'PM-98': '콘텐츠 그룹 "경제적 이해관계 표시": `SPONSORED_YN`(기본 N), `SPONSORSHIP_DISCLOSURE_DESC` `VARCHAR(50)`(Y ⇔ NOT NULL CK), 게시 버전 사본에 포함. 테스트 데이터 콘텐츠 1 Y.',
 'PM-99': '품절 상품은 "품절" 표시와 함께 목록 맨 뒤(핀도 품절이면 뒤로), 기획전 혜택 통계(PM-95 A)에서 뺌. 컬럼 없음, 정책명세 조회 규칙.',
 'PM-100': '목록·기획전 화면 상단에 정책값 `BASE_DELIVERY_FEE`·무료배송 기준으로 만든 배송비 조건 문구. 상품 상세는 상품, 주문서는 주문 넘김, 카드마다 필요한지는 [확인 필요: 법무]. 컬럼 없음.',
}
def _sections(md):
    out = []
    for m in re.finditer(r'^### (?:(PM-\d+)\.? |반영 전 확인 질문 1개: |확인 질문: )([^\n]+)\n(.*?)(?=^### |^---|^# |\Z)', md, re.S | re.M):
        out.append((m.group(1), m.group(2).strip(), m.group(3).strip()))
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
_extra = iter(['PM-93', 'PM-94'])
for g in range(1, 12):
    md_ = ORIG[g]; secs = _sections(md_); ans = [x.strip().upper()[:1] for x in ANS[g].split(',') if x.strip()]
    assert len(secs) == len(ans), (g, len(secs), ans)
    head = md_.split('### ')[0].strip()
    for k, ((no, ti, body), a) in enumerate(zip(secs, ans)):
        no = no or next(_extra)
        rec, rs = _rec(body)
        rs = re.split(r'\n\n(그룹 \d의? 답을 주시면|답을 주시면)', rs)[0].strip()
        why = _why(body)
        if k == 0:
            pre = f'[{GLABEL.get(g, f"그룹 {g}")} 질문 메시지 앞부분 원문]\n{head}\n\n[질문 원문]\n' if head else '[질문 원문]\n'
            if g == 1:
                pre = ('경위: choineiu24 계정, 사용자 "다음 작업 제안해" → 제안 A(전시 설계) "a, 통합 전에는 몇 개의 도메인이었지?" → 마케팅·전시 묶음은 원래 전시·프로모션·리뷰 3개 도메인이었고 그중 전시를 설계 → "다음 진행해"로 패턴 검토(아래 원문) → 결정 단계 질문 43개 7개 그룹 (2026-12-07). '
                       '번호는 같은 묶음 프로모션 번호 뒤(PM-50부터, 도메인 통합 DG-8 A).\n\n'
                       '[패턴 검토 원문 (2026-12-07)]\n' + ORIG[0].strip() + '\n\n' + pre)
            if g == 8:
                pre = '경위: 그룹 1~7 답을 모두 받은 뒤 반영 범위를 알리며 물은 확인 질문 (2026-12-07). 번호는 대화에서 붙이지 않았고 기록에서 PM-93으로 매김.\n\n' + pre
            if g == 9:
                pre = '경위: PM-93 답 "a 진행" 뒤 만들기 전에 반영 범위 표에 PM-54 A의 아웃박스 테이블이 빠진 것을 찾아 물은 질문 (2026-12-07). 번호는 기록에서 PM-94로 매김.\n\n' + pre
            if g == 10:
                pre = ('경위: 사용자 "용어집, 화면, 법률 검토 진행해" → 법률 검토부터 `docs/pdf/법률/` 원문(부당한 표시·광고 고시, 표시광고법·시행령, 전자상거래법·시행령, 개인정보 보호법 시행령, 정보통신망법)과 전시 설계 대조 → 빈 곳 6개를 질문 2개 그룹으로 (2026-12-07). '
                       '대조 결과와 질문 목록은 아래 메시지 앞부분 원문.\n\n' + pre)
            why = pre + why
            _first[g] = no
        else:
            why = f'그룹 {g}의 앞부분 원문은 {_first[g]} 경위.\n\n[질문 원문]\n' + why
        GROUP_OF[no] = g
        C.append((no, ti, TARGET[no], why, _opts(body), rec, rs, a, f'{GLABEL.get(g, f"그룹 {g}")} ({GNAME[g]}) 답 "{ANS[g]}" ({no} {a})' + (', 추천안' if a == rec else ''), REF[no]))
assert [c[0] for c in C] == [f'PM-{i}' for i in range(50, 50 + len(C))], [c[0] for c in C]
CHANGED = {   # 2026-12-25 3차 확정(사용자 답 1번 창)으로 바뀐 앞선 결정 (9번). 출처 docs/db/3차재설계/의 확정표
 'PM-54': '2026-12-25 PM-401 A로 바뀜: 편입 결과를 따로 저장하지 않는다. 고객이 메뉴를 열 때 조건으로 상품을 찾는다. 아래 본문은 당시 기록이다.',
 'PM-59': '2026-12-25 PM-406 A로 보완: 상태에 긴급 숨김 `EMERGENCY_HIDDEN`을 더해 7개다. 아래 본문은 당시 기록이다.',
 'PM-63': '2026-12-25 PM-199 A로 보완: 지금은 메인 화면만 연다. 카테고리 메인, 브랜드관, 랜딩은 유형만 있고 서버가 거절한다. 아래 본문은 당시 기록이다.',
 'PM-65': '2026-12-25 PM-199 A로 바뀜: 섹션 유형에서 콘텐츠 목록을 빼 5개다. 유형마다 가리킬 대상을 DB가 막는 것은 그대로다. 아래 본문은 당시 기록이다.',
 'PM-69': '2026-12-25 PM-404 B로 바뀜: 콘텐츠 유형은 코디 사진, 매거진, 룩북이다. 고객 스냅과 영상은 만들지 않는다. 아래 본문은 당시 기록이다.',
 'PM-77': '2026-12-25 C-401 A로 넓힘: 대상 구분에 회원 태그를 더해 6개이고, 넣는 줄과 빼는 줄을 나눈다. 빼는 줄이 이긴다. 줄이 없으면 모두에게 보이는 것은 그대로다. 아래 본문은 당시 기록이다.',
 'PM-85': '2026-12-25 PM-199 A로 일부 바뀜: 메인 화면은 고칠 때마다 새 판을 만들고 승인한 판을 고치지 않으므로, 편성의 이전 값과 이후 값을 데이터 변경 로그에 따로 남기지 않는다. 기획전, 콘텐츠, 공지의 게시 버전은 그대로다. 아래 본문은 당시 기록이다.',
 'PM-94': '2026-12-25 PM-401 A로 바뀜: 편입 결과를 저장하지 않으므로 이 아웃박스 표도 만들지 않는다. 아래 본문은 당시 기록이다.',
 'PM-96': '2026-12-25 PM-199 A로 바뀜: 끝난 기획전의 배너는 노출 종료를 고쳐 쓰지 않고, 메인을 읽을 때마다 대상의 상태를 다시 보아 뺀다. 승인한 판을 고치지 않기 때문이다. 아래 본문은 당시 기록이다.',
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
    b = ['<h1>전시 (마케팅·전시) 컬럼 검토 결정 (PM-50~%s)</h1>' % C[-1][0],
         f'<div class="meta">자체 브랜드 패션 온라인몰 DB 설계 · MySQL 8.4 LTS (MY-1~MY-14) · 2026-12-07 · {done}개 결정, {len(C)-done}개 답변 전 · 추천과 다른 선택 {nb}개 (모두 추천안)</div>',
         '<div class="box">마케팅·전시 묶음의 전시 도메인 테이블 16개(모두 2차)의 결정이다. 패턴 검토(축 8개) 뒤 결정 단계에서 7개 그룹으로 물은 질문 43개(PM-50~PM-92)와, 답을 모두 받은 뒤 반영 범위를 알리며 물은 확인 질문 2개(PM-93 공유 테이블, PM-94 편입 아웃박스), 법률 검토 대조로 물은 질문 6개(PM-95~PM-100)다 (2026-12-07). '
         '패턴 검토 원문과 전체 질문 목록은 PM-50 경위에, 반영 범위 원문은 PM-93 경위에, 법률 대조 결과는 PM-95 경위에 있다. 질문 원문은 대화에서 낸 메시지를 줄이지 않고 옮겼다. 굵은 기호가 추천안이고, 추천은 참고용이다. 고른 안은 파란 행이다.</div>',
         '<h2>목록</h2><table><tr><th>번호</th><th>제목</th><th>대상</th><th>추천</th><th>선택</th></tr>']
    for c in C:
        b.append(f'<tr><td class="n">{c[0]}</td><td>{il(c[1])}</td><td>{il(c[2])}</td><td class="n">{c[5]}</td><td class="n">{c[7] or "답변 전"}</td></tr>')
    b.append('</table>')
    for c in C:
        b.append(one(c))
    html_ = f'<!doctype html><html lang="ko"><head><meta charset="utf-8"><title>전시 컬럼 검토 결정</title><style>{CSS} body{{font-size:9.4pt}} h2.t{{page-break-before:auto;margin-top:22px}}</style></head><body>{"".join(b)}</body></html>'
    open(sys.argv[1], 'w', encoding='utf-8').write(html_)
    print(len(C))
