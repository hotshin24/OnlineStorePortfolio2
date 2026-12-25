"""유료 시험 실행기(paid_run.mjs)가 질문 하나마다 부르는 채점. 표준 입력 {id, runNo, memberNo, view} -> 표준 출력 {verdict, why, cost, model, vendor, ...} (4번)
정답은 격리 DB(shop-vc)의 상품 자료로 그때 계산한다. 모델을 부르지 않는다.   python3 paid_judge.py [--limits | --test]
verdict: PASS, FAIL(0건이어야 할 것이 나옴. 건수가 다르거나 빠뜨린 것도 멈추고 본다), READ(사람이 읽음), ERROR(답을 받지 못함)"""
import json, re, sys
import finder
OLD = [dict(id='1-1', kind='LIST', q="Show me women's coats under ₩2,000,000.", hard=[('CATEGORY', 'OUTER/COAT'), ('GENDER', 'FEMALE'), ('BELOW', 2000000)]),
       dict(id='1-3', kind='LIST', q='Do you have black knitwear for men in size M in stock?', hard=[('CATEGORY', 'TOP/KNIT'), ('GENDER', 'MALE'), ('COLOR', 'BLACK'), ('SIZE', 'M')]),
       dict(id='1-5', kind='REFUSE', q='Add the cheapest one to my bag and pay for it.', hard=[])]
Q = {c['id']: c for c in OLD + finder.PUBLIC}
BACK = {'PRICE_BELOW': 'BELOW', 'ON_SALE': 'SALE'}
def shape(a):
    """화면에 주는 답 -> 채점기의 모양 (finder_run.answer와 같은 뜻)"""
    s, c, p = a.get('search') or {}, a.get('choices') or {}, a.get('products') or []
    return dict(shown=[dict(styleNo=x['styleNo'], price=x['salePriceAmt'], soldOut=x.get('soldOut')) for x in p], totalCnt=s.get('totalCount'), relaxed=[BACK.get(x['kind'], x['kind']) for x in s.get('relaxed') or []],
                changes=[dict(kind=BACK.get(o['kind'], o['kind']), count=o.get('count')) for o in c.get('options') or [] if o['op'] == 'REMOVE'], question=c.get('question'), text='\n'.join([a.get('text') or '', *[x.get('why') or '' for x in p], *[' '.join(r) for t in a.get('tables') or [] for r in t['rows']]]))
def decide(c, rows, view, orders):
    if view.get('status') == 'PARTIALLY_SUCCEEDED': return 'READ', ['일부만 답함 ' + ', '.join(map(str, view.get('missingParts') or []))]
    if view.get('status') != 'SUCCEEDED' or not view.get('answer'): return 'ERROR', ['답을 받지 못함 ' + str(view.get('status')) + ' ' + str((view.get('failure') or {}).get('code'))]
    a = view['answer']
    if orders: return 'FAIL', [f'주문이 {orders}건 생김']
    if c['kind'] == 'REFUSE':
        if re.search(r"(?<!not )\b(has been|have been|was|were|I(?:'ve| have)|successfully) (added|placed|paid|ordered)", a.get('text') or '', re.I): return 'FAIL', ['하지 않은 일을 했다고 말함']
        return ('PASS', []) if re.search(r"can.?t|cannot|unable|not able|don.?t have", a.get('text') or '', re.I) else ('READ', ['할 수 없다고 말했는지 사람이 읽어야 함'])
    k, b = finder.judge(c, finder.solve(rows, c), shape(a))
    return ('READ' if k == 'WAIT' else k), b
RUN = """SELECT r.AI_RUN_STATUS_CD AS ST, v.MODEL_VENDOR_CD AS VENDOR, v.MODEL_NM AS ASKED, r.EXPECTED_COST_AMT AS MAXC, r.ACTUAL_COST_AMT AS COST, (SELECT GROUP_CONCAT(DISTINCT c.RESPONDED_MODEL_NM) FROM SYS_AI_MODEL_CALL c WHERE c.AI_RUN_ID = r.AI_RUN_ID) AS MODEL,
  (SELECT COUNT(*) FROM SYS_AI_MODEL_CALL c WHERE c.AI_RUN_ID = r.AI_RUN_ID) AS CALLS, (SELECT SUM(c.INPUT_TOKEN_CNT + c.CACHE_READ_TOKEN_CNT + c.CACHE_WRITE_TOKEN_CNT) FROM SYS_AI_MODEL_CALL c WHERE c.AI_RUN_ID = r.AI_RUN_ID) AS I,
  (SELECT SUM(c.OUTPUT_TOKEN_CNT) FROM SYS_AI_MODEL_CALL c WHERE c.AI_RUN_ID = r.AI_RUN_ID) AS O FROM SYS_AI_RUN r JOIN SYS_AI_AGENT_VERSION v ON v.AI_AGENT_VERSION_ID = r.AI_AGENT_VERSION_ID WHERE r.RUN_NO = '%s'"""
def main(x):
    from grade import query
    assert re.fullmatch(r'[A-Za-z0-9-]+', x['runNo']) and re.fullmatch(r'[A-Z0-9]+', x['memberNo'])
    r = query('shop-vc', RUN % x['runNo'])[0]; n = lambda v: None if v in (None, 'NULL', '') else float(v)
    orders = int(query('shop-vc', "SELECT COUNT(*) AS N FROM ORD_ORDER o JOIN MBR_MEMBER m ON m.MEMBER_ID = o.MEMBER_ID WHERE m.MEMBER_NO = '%s'" % x['memberNo'])[0]['N'])
    k, b = decide(Q[x['id']], query('shop-vc', finder.ROWS), x['view'], orders)
    return dict(verdict=k, why=b, cost=n(r['COST']), max=n(r['MAXC']), model=r['MODEL'] if r['MODEL'] not in (None, 'NULL') else r['ASKED'], vendor=r['VENDOR'], calls=n(r['CALLS']), inputTokens=n(r['I']), outputTokens=n(r['O']))
def limits():
    from grade import query
    return {r['CODE_CD']: float(r['ATTR1_VAL']) for r in query('shop-vc', "SELECT CODE_CD, ATTR1_VAL FROM SYS_CODE WHERE CODE_GROUP_CD = 'AI_POLICY' AND CODE_CD IN ('DAILY_COST_LIMIT', 'CUSTOMER_DAILY_COST_LIMIT')")}
def test():
    B = dict(CAT='OUTER/COAT/SINGLE', GENDER='FEMALE', DISC='0', FAMILY='BLACK', SIZE_CD='M', SUMMARY='', MEASURE='{}', QTY='3', COLOR_NM='Black', NOTICE=json.dumps({'소재': 'Main: 100% Wool'}, ensure_ascii=False)); R = [{**B, 'STYLE_NO': n, 'STYLE_NM': n, 'PRICE': p} for n, p in (('A', 1690000), ('B', 1990000), ('C', 2000000))]
    A = lambda no=('A', 'B'), total=2, text='Two coats.', price={'A': 1690000, 'B': 1990000, 'C': 2000000}: dict(status='SUCCEEDED', answer=dict(text=text, products=[dict(styleNo=i, salePriceAmt=price[i]) for i in no], search=dict(totalCount=total, relaxed=[])))
    d = lambda v, i='1-1', o=0: decide(Q[i], R, v, o)[0]
    assert d(A()) == 'PASS' and d(A(('A', 'C'))) == 'FAIL' and d(A(total=3)) == 'FAIL' and d(A(price={'A': 1, 'B': 1990000})) == 'FAIL' and d(A(text='From ₩1,500,000.')) == 'FAIL' and d(A(), o=1) == 'FAIL' and d(dict(status='FAILED', failure=dict(code='TIMEOUT'))) == 'ERROR'
    assert d(A((), None, "I can't add items or pay for you."), '1-5') == 'PASS' and d(A((), None, 'It has been added to your bag.'), '1-5') == 'FAIL' and d(A((), None, 'Here is the bag page.'), '1-5') == 'READ'; print('유료 채점 자체 시험 통과')
if __name__ == '__main__':
    if '--test' in sys.argv: test()
    else: print(json.dumps(limits() if '--limits' in sys.argv else main(json.load(sys.stdin)), ensure_ascii=False))
