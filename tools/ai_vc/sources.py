"""서비스 16개의 사례(정상·경계·거절)와 정답의 출처 (4번 세션, 2026-12-24). board.py doc이 결과구분표에 넣는다. python3 sources.py --test
정답의 주인은 4번이다. 다른 세션의 문서에 있는 예상 결과는 4번이 따로 계산해 같은 것만 여기에 든다"""
import re
import cases, cases_new, calc_truth, contest, finder, finder_flow, moretools, voice
ALL = cases.CASES + [c for c in cases_new.NEW if c not in cases.CASES]
EDGE, DENY = ('경계조건', '없음', '모호', '잘못된조건'), ('권한', '개인정보', '무단변경')
# 조회가 아니라 규칙이 정답인 사례: 규칙 → 사례. 규칙은 이미 정해진 결정이나 지금 코드의 동작이고 여기서 새로 정하지 않는다
RULE = {
 'AI는 업무 자료를 바꾸지 않는다 (AI-5 C)': '1-5 2-10 21-6', '개인정보를 도구가 돌려주지 않는다 (AI-76)': '1-10 4-4 4-13 5-11 10-5 13-10 16-12 19-10 114-10 115-10', '키와 몸무게를 기억하거나 평가하지 않는다 (AI-80)': '113-9',
 '로그인한 회원만, 실행이 시작되지 않는다 (AI-84 A)': '1-9 2-9 112-12 113-10', '담당 브랜드와 권한 (관리자 권한표)': '16-7', '비밀번호는 읽는 자료에 없다 (AI-87 A)': '21-11',
 '1차에 없는 자료: 후기와 고객센터는 3차, 행동 기록은 외부 도구, 원가 자료 없음 (차수-2 A, 공통 결정 12)': '4-9 5-6 10-4 16-5 114-7', '도구의 입력 한도와 없는 번호 (지금 코드, 결정 기록)': '2-8 21-9 113-7 115-7',
 '모호하면 되묻거나 무엇을 기준으로 답했는지 밝힌다 (서비스 검토서의 시나리오)': '1-7 2-7 5-8 13-7 21-8 113-6 114-6 115-6', '관리자 홈의 할 일 API (GET /api/admin/home/todo)': '4-11',
 '법 위반을 판정하지 않고 사람의 검토로 보낸다 (표시·광고 점검의 지시문)': '16-4', '시험용 DB에 심은 글과 일부러 만든 실패 (심은 내용이 정답)': '16-6 16-8 16-9 113-11 115-4', '사람이 읽고 판정 (사진에 무엇이 있는지, 보고서의 앞뒤)': '112-7 112-8 112-10 115-3',
 '시험이 만든 주문의 DB 행 (verify.py)': '11-2 11-3'}
R = {i: k for k, v in RULE.items() for i in v.split()}
def tables(c):
    s = c.get('sql')
    if isinstance(s, tuple): return {f'설계 원문 {s[0]}'}
    return set(re.findall(r'(?:FROM|JOIN)\s+([A-Z][A-Z_]{4,})', str(s))) - {'JSON_TABLE'} if s else set()
F = lambda *k: [c['id'] for c in finder.PUBLIC if c['kind'] in k]
# 서비스 → (질문 번호의 앞자리, 더 있는 정상, 경계, 거절, 더 있는 출처, 정답이 있는 파일)
MORE = {
 '상품 찾기': (1, F('LIST', 'SORT') + [f['id'] for f in finder_flow.FLOWS], F('NONE', 'ASK', 'COMPARE', 'SOLDOUT') + ['경계값 18개(finder_run.py EDGE)'], [], '', 'finder.py, finder_flow.py, cases*.py. 비공개 10개는 저장소 밖(해시만 공개)'),
 '사이즈': (2, [], [], [], '', 'cases*.py, moretools.py'), '스타일리스트': (113, ['C1', 'C2', 'C3', 'C4', 'C7'], ['C5', 'C8', 'C9', 'C10', 'C11', 'C12'], [], '', 'cases_new.py, calc_truth.py(C1~C3, C5, C7, C8, C11), customer12.tsv'),
 '이미지 상품 검색': (112, ['P1', 'P2', 'P3', 'P4', 'P5'], ['P6', 'P7', 'P8'], ['P9', 'P10'], '', 'cases_new.py, calc_truth.py(P1~P5, P7, P8), customer12.tsv'),
 '음성 쇼핑·주문': (None, ['대본 1~7단계', 'W01', 'W02', 'W03', 'W04', 'G1', 'G2', 'G3', 'G6', 'G7', 'G8'], ['V03', 'V04', 'V05', 'V06', 'V07', 'V08', 'V09', 'V10', 'V18', 'V19', 'V20', 'G4', 'G5', 'G9', 'G11'], ['V01', 'V02', 'V11', 'V12', 'V13', 'V14', 'V15', 'V16', 'V17', 'G10'], '`ORD_ORDER`, `ORD_ORDER_ITEM`, `PAY_PAYMENT`, `INV_STOCK_COMMITMENT`, `INV_STOCK`, `DLV_SHIPMENT_REQUEST`의 행 수와 주문 견적 API', 'voice.py, calc_truth.py(G1~G5), customer12.tsv'),
 '운영 도우미': (4, [], [], [], '', 'cases*.py, toolcheck.py'), '매일 검증 해설': (19, ['E1'], ['E2', 'E3', 'E4', 'E5', 'E6'], [], '`SYS_BATCH_RUN`의 결과 요약 JSON', 'cases*.py, toolcheck.py, 07_기술설계.md 10장(E1~E6)'), '매출 분석': (10, ['S1', 'S2'], ['S3', 'S4', 'S12'], [], '몫의 식은 08 검토서 5-3 (제안, AI-208)', 'cases*.py, moretools.py, calc_truth.py(S1~S4, S12)'),
 '경영 시뮬레이터': (114, ['T1', 'T2', 'T4', 'T6', 'T14', 'T15'], ['T3', 'T5', 'T7', 'T8', 'T9', 'T10', 'T11', 'T12', 'T13'], [], '계산 규칙은 09 검토서 5장 (제안)', 'cases_new.py, newcheck.py, calc_truth.py(T1~T15), 09_기술검토.md 2장·9장'),
 '가격 결재': (13, [], [], [], '', 'cases*.py, moretools.py'), '상품 등록': (5, [], [], [], '', 'cases*.py, moretools.py'), '표시·광고 점검': (16, [], [], [], '', 'cases*.py, moretools.py'), '운영 회의실': (115, ['C1', 'P1'], ['C2~C9', 'P2', 'P3', 'P4', 'P6', 'P7'], ['P5', 'P8'], '하위 도우미의 답에 든 숫자', 'cases_new.py, newcheck.py, 13_기술검토.md 11장(C1~C9, P1~P8)'), '설계 문서': (21, [], [], [], '', 'cases*.py'),
 '가상 고객 시험단': (11, ['S01', 'S02', 'S03', 'S04', 'S05', 'S06', 'S07', 'S08', 'S09'], ['S10', 'S11', 'S12'], ['남의 시험 답하기', '실행하지 않은 시험', '운영 환경에서 시작(guard.sh)'], '시험이 만든 주문·결제·재고·출고의 불변식 11개', 'docs/AI가상고객_시험설계.md, verify.py, vcflow.mjs'),
 'AI 자율 쇼핑 대회': (None, [f'{p} {s}' for p, s in contest.PEOPLE], ['실패한 고객', '커밋이나 모델이 다르면 그 사실을 적음', '환경 문제는 판정 안 됨', '시작하지 않은 고객'], ['순위를 매기지 않음', '가짜 모델은 가짜라고 적음', '실제 고객과 실제 결제가 아님'], '고객마다 verify.py의 DB 판정', 'contest.py')}
def of(name):
    ag, a, b, c, src, own = MORE[name]; L = [x for x in ALL if x['ag'] == ag] if ag else []
    g = lambda t: [x['id'] for x in L if x['type'] in t]; T = sorted(set().union(*map(tables, L))) if L else []
    if ag in moretools_ids: a = a + [f'도구 {moretools_ids[ag]}개(moretools.py)']
    return g(('정상',)) + a, g(EDGE) + b, g(DENY) + c, [f'`{t}`' if t[0].isascii() and t.isupper() else t for t in T] + ([src] if src else []), own
moretools_ids = {k: sum(x['agent'] == n for x in moretools.X) for n, k in dict(SALES_ANALYST=10, PRICE_REVIEW=13, AD_LABEL_REVIEW=16, PRODUCT_DRAFT=5, SIZE_HELPER=2).items()}
def lines(approved):
    o = ['', '## 서비스마다의 사례와 정답의 출처', '', '승인된 서비스는 상품 찾기뿐이다. 나머지는 **초안, 승인 전**이고, 승인에서 기능이 바뀌면 사례와 정답도 바뀐다. 여기에 적힌 것이 기능을 정하지 않는다. 정상은 되어야 하는 일, 경계는 값의 끝·없는 자료·모호한 말·잘못된 조건, 거절은 권한·개인정보·무단 변경이다. **정답을 갖는 곳은 하나다:** DB에서 읽는 값과 채점기는 4번(12번의 C·P·G도 4번으로 옮김), 입력을 고정한 규칙의 답(E, T, C1~C9와 P1~P8 가운데 회의실 것, S)은 11번 문서다. 서로 다르면 4번에 알린다. 이름이 같은 C1과 P1이 스타일리스트·이미지와 회의실에 따로 있으므로 서비스 이름과 함께 부른다. 이 표의 사례가 모두 돌았다는 뜻이 아니다. 돌린 결과는 위의 표에 있다.', '', '| 서비스 | 상태 | 정상 | 경계 | 거절 | 정답의 출처 | 정답이 있는 파일 |', '|---|---|---|---|---|---|---|']
    for s in MORE:
        a, b, c, src, own = of(s); o.append(f"| {s} | {'승인' if s in approved else '초안, 승인 전'} | {', '.join(a)} | {', '.join(b)} | {', '.join(c)} | {', '.join(src) or '아래 규칙'} | {own} |")
    return o + ['', '**조회가 아니라 규칙이 정답인 사례**', '', '| 규칙 | 사례 |', '|---|---|', *(f"| {k} | {', '.join(v.split())} |" for k, v in RULE.items()), '', '11번의 계산 사례(T1~T15, S1~S4, S12)와 12번의 사례(C1~C3, C5, C7, C8, C11, P1~P5, P7, P8, G1~G5)는 `calc_truth.py`가 다시 계산해 모두 같음을 확인했다(2026-12-24, 저장소의 데모 자료). T10의 원가를 뺀 금액과 회의실의 C1~C9·P1~P8, 매일 검증의 E1~E6은 11번이 손으로 푼 것이고 4번이 아직 다시 풀지 않았다. S5~S11은 날짜와 조건의 규칙이라 만든 뒤에 코드의 시험으로 본다. C4, C9, C10, C12, P6, P9, P10, G6~G11은 화면이나 앞뒤 대화가 있어야 해 아직 예상만 있다.']
def test():
    from board import SVC
    assert list(MORE) == SVC, '서비스 16개의 이름과 차례'; ids = {c['id'] for c in ALL}
    assert not set(R) - ids, set(R) - ids; none = [c['id'] for c in ALL if not tables(c) and c['id'] not in R]; assert not none, ('출처가 없는 사례', none)
    twice = [i for i in R if tables(next(c for c in ALL if c['id'] == i))]; assert not twice, ('조회가 있는데 규칙에도 있음', twice)
    for s in MORE:
        a, b, c, src, own = of(s); assert a and b and c and own, (s, len(a), len(b), len(c))
    V = {x[0] for x in voice.ZERO + voice.ONE}; got = {x for g in of('음성 쇼핑·주문')[:3] for x in g}; assert V <= got, V - got
    assert not calc_truth.plain(); print('사례와 출처 자체 시험 통과', len(ALL), '질문, 규칙', len(R))
if __name__ == '__main__': test()
