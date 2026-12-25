# 검색어 기록 (검색-임시 A와 조건, 사용자 승인 2026-12-25 11:33). data.py 끝에서 실행한다 (9번). **회원 번호를 두지 않는다**
# 초안에서 뺀 칸과 까닭은 docs/db/3차재설계/태그검색_확정표_2026-12-25.md
P2_SQL = {}; SK = 'SYS_SEARCH_KEYWORD_LOG'; _t = next(t for t in T if t['t'] == SK); _o3 = {c[0]: c for g in _t['cols'] for c in g[1]}
def _s3(n, **kw):
    k = dict(zip(('p', 'ko', 'en', 'typ', 'null', 'dflt', 'cons', 'desc'), _o3[n])); assert set(kw) <= set(k); k.update(kw); return tuple(k.values())
_t.update(basis='SY-23 A, 선행 12, MY-7 A, 검색-임시 A (사용자 승인 2026-12-25 11:33)',
 desc='상품 검색 1번 = 1행 (SY-23 A, 검색-임시 A). 결과가 없는 말, 결과가 있어도 아무도 누르지 않은 말을 찾아 동의어를 늘리는 데 쓴다. **누가 찾았는지는 남기지 않는다:** 회원 번호가 없고, 이어진 검색은 하루마다 바뀌는 방문 값으로만 묶는다. '
 '전화번호, 이메일, 주민등록번호 모양이 든 말은 그 부분을 가리고 저장한다. 최근 검색어는 고객의 브라우저에만 둔다. 저장에 실패해도 검색은 된다. 예: "울 코드" → 교정 "울 코트" → 12건 → 3번째 상품을 누름.')
_t['cols'] = [
 ('식별', [_s3('SEARCH_KEYWORD_LOG_ID'), _s3('SEARCHED_AT')]),
 ('검색어', [_s3('SEARCH_KEYWORD_CN', desc='고객이 적은 말. 연락처나 주민등록번호 모양은 저장하기 전에 `***`로 가린다.'), _s3('NORMALIZED_SEARCH_KEYWORD_CN', desc='빈칸과 대소문자를 정리한 말. 검색 사전의 정규화와 같은 규칙이고 집계의 기준.'),
   ('CORRECTED_SEARCH_KEYWORD_CN', '교정된 검색어', 'Corrected Search Keyword', 'VARCHAR(100)', 'Y', '', '', '동의어로 바꾸어 실제로 찾은 말. 바꾸지 않았으면 NULL. 바꾼 것이 맞았는지 누른 비율로 본다.'), yn('SEARCH_BLOCKED_YN', '금칙어 차단 여부', 'Search Blocked Flag', 'N', '금칙어라 결과를 보이지 않았으면 Y. 결과 없는 말의 집계에서 뺀다.')]),
 ('결과', [_s3('RESULT_CNT', desc='0이면 결과가 없는 말.'), ('SORT_METHOD_CD', '적용 정렬 방식 코드', 'Applied Sort Method Code', 'VARCHAR(20)', 'N', '', 'CK (값 목록)', '정렬에 따라 "몇 번째를 눌렀는지"의 뜻이 달라진다. 전시 정렬과 같은 값.'), _s3('FILTER_JSON'),
   ('RESPONSE_MILLISECOND_VAL', '검색 응답 시간 밀리초', 'Response Milliseconds', 'INT', 'Y', '', 'CK (>= 0)', '느린 말을 찾아 문자열 검색을 전문 검색으로 바꿀 때를 정한다 (검색-방식 수정 B).')]),
 ('누른 것', [('CLICKED_STYLE_ID', '처음 누른 스타일 식별 번호', 'First Clicked Style Identifier', ID, 'Y', '', '', '값 참조. 처음 누른 것만. 화면이 돌려보낸 (번호, 검색 일시)와 그날의 방문 값이 모두 맞아야 적는다.'), ('CLICKED_RESULT_SN', '처음 누른 결과 순위', 'First Clicked Result Sequence', 'INT', 'Y', '', 'CK (>= 1)', '1이면 맨 앞. 늘 뒤쪽을 누르면 순서가 나쁜 말이다.'), ('FIRST_CLICKED_AT', '처음 누른 일시', 'First Clicked At', TS, 'Y', '', '', '')]),
 ('경로', [_s3('SALES_CHANNEL_CD'), _s3('OS_CD'), _s3('SEARCH_ENTRY_POINT_CD'), ('SEARCH_SESSION_HASH', '검색 방문 해시', 'Search Session Hash', 'BINARY(32)', 'Y', '', '', '브라우저의 무작위 값과 그날 날짜를 서버 키로 해시한 값. 하루가 지나면 달라져 사람을 따라가지 못한다. 회원 번호와 함께 어디에도 적지 않는다. "울코드 → 울 코트"처럼 고쳐 찾은 것을 묶는다.')])]
_t['check'] = []; _t['idx'] = []
def _k3(n, s, e): _t['check'].append(s); P2_SQL[SK, 'ck', s] = [('CK', f'CK_{SK}_{n}', e)]
def _i3(n, cs, s): _l = f'IX `IX_{SK}_{n}` ({", ".join("`" + x + "`" for x in cs.split(", "))}) {s}'; _t['idx'].append(_l); P2_SQL[SK, 'ix', _l] = [('IX', f'IX_{SK}_{n}', cs)]
_k3('BLOCKED_RESULT', '금칙어로 막았으면 결과 0건', "SEARCH_BLOCKED_YN = 'N' OR RESULT_CNT = 0")
_k3('CLICKED', '누른 상품, 순위, 일시는 함께 있거나 함께 없음. 결과가 있을 때만이고 순위는 결과 수 이하, 누른 때는 검색 이후', '(CLICKED_STYLE_ID IS NULL) = (CLICKED_RESULT_SN IS NULL) AND (CLICKED_STYLE_ID IS NULL) = (FIRST_CLICKED_AT IS NULL) AND (CLICKED_RESULT_SN IS NULL OR (CLICKED_RESULT_SN <= RESULT_CNT AND FIRST_CLICKED_AT >= SEARCHED_AT))')
_i3('KEYWORD_SEARCHED_AT', 'NORMALIZED_SEARCH_KEYWORD_CN, SEARCHED_AT', '(말마다 집계)'); _i3('SESSION_SEARCHED_AT', 'SEARCH_SESSION_HASH, SEARCHED_AT', '(고쳐 찾은 말 묶기)')
CODES['SORT_METHOD_CD'] = vals(('NEW', '신상품순', 'New', ''), ('PRICE_ASC', '낮은 가격순', 'Price Ascending', ''))
