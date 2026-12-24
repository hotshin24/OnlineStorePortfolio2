"""#1 상품 찾기 도구 find_products의 실제 결과를 따로 쓴 SQL과 비교 (4번 세션, 격리 DB). python3 findcheck.py calls <파일> | compare <결과.jsonl>"""
import json, re, sys
from cases import VIS, VISC
from grade import query
HID = ('MW26FWKN106', 'MW26FWKN118')
Q = {'coats': dict(category='OUTER/COAT', gender='FEMALE', priceBelow=2000000), 'coat-edge-max': dict(category='OUTER/COAT', maxPrice=1690000), 'coat-edge-below': dict(category='OUTER/COAT', priceBelow=1690000), 'hat-below': dict(category='ACC/HAT', priceBelow=190000), 'hat-max': dict(category='ACC/HAT', maxPrice=190000),
     'bag-range': dict(category='BAG', minPrice=600000, maxPrice=1200000), 'black-coat': dict(category='OUTER/COAT', colorFamily='BLACK'), 'men-knit': dict(category='TOP/KNIT', gender='MALE'), 'men-knit-cheap': dict(category='TOP/KNIT', gender='MALE', sort='PRICE_ASC'), 'women-knit': dict(category='TOP/KNIT', gender='FEMALE'),
     'all': {}, 'cheap-all': dict(sort='PRICE_ASC'), 'yellow-knit': dict(category='TOP/KNIT', colorFamily='YELLOW'), 'pink-knit': dict(category='TOP/KNIT', colorFamily='PINK'), 'size-m': dict(category='TOP/SHIRT', size='M', inStockOnly='Y'), 'none': dict(category='OUTER/COAT', priceBelow=10000), 'reverse': dict(category='OUTER/COAT', minPrice=3000000, maxPrice=1000000)}
def sql(a):
    w = [VIS, VISC]
    if a.get('category'): w.append(f"(g.CATEGORY_PATH_KEY_VAL = '{a['category']}' OR g.CATEGORY_PATH_KEY_VAL LIKE '{a['category']}/%')")
    if a.get('gender'): w.append(f"s.TARGET_GENDER_CD = '{a['gender']}'")
    if a.get('colorFamily'): w.append(f"b.COLOR_FAMILY_CD = '{a['colorFamily']}'")
    p = 'COALESCE(c.CURRENT_SALE_PRICE_AMT, s.CURRENT_SALE_PRICE_AMT)' + (' + k.EXTRA_PRICE_AMT' if a.get('size') else '')
    if a.get('size'): w.append(f"k.SIZE_CD = '{a['size']}'")
    if a.get('inStockOnly'): w.append("(SELECT SUM(i.GENERAL_ORDERABLE_QTY) FROM INV_STOCK i WHERE i.SKU_ID = k.SKU_ID) > 0 AND k.SALE_STATUS_CD = 'ON_SALE' AND k.DISPLAY_YN = 'Y'")
    for k, o in (('minPrice', '>='), ('maxPrice', '<='), ('priceBelow', '<')):
        if k in a: w.append(f'{p} {o} {a[k]}')
    j = 'JOIN PRD_SKU k ON k.STYLE_COLOR_ID = c.STYLE_COLOR_ID' if a.get('size') or a.get('inStockOnly') else ''
    return f"SELECT s.STYLE_NO, MIN({p}) AS PRICE, MAX(s.FIRST_DISPLAYED_AT) AS D, MAX(s.STYLE_ID) AS I FROM PRD_STYLE s JOIN PRD_CATEGORY g ON g.CATEGORY_ID = s.CATEGORY_ID JOIN PRD_STYLE_COLOR c ON c.STYLE_ID = s.STYLE_ID JOIN PRD_COLOR b ON b.COLOR_ID = c.COLOR_ID {j} WHERE " + ' AND '.join(w) + ' GROUP BY s.STYLE_NO ORDER BY ' + ('PRICE' if a.get('sort') else 'D DESC, I DESC')
def judge(k, r, t):
    if k == 'reverse': return [] if r['denial'] else ['거꾸로 된 범위를 받음']
    if r['denial']: return ['거절됨 ' + r['denial']]
    if any(h in json.dumps(r) for h in HID): return ['판매 중지 상품이 나옴']
    rel = (r.get('summary') or {}).get('relaxed')
    if not t: return [] if rel or not r['totalCnt'] else ['맞는 것이 없는데 조건을 풀었다고 밝히지 않음']
    if rel: return [f'맞는 것이 {len(t)}개 있는데 조건을 풂 {rel}']
    bad = [] if r['totalCnt'] == len(t) else [f"전체 {r['totalCnt']} (정답 {len(t)})"]; P = {x['STYLE_NO']: int(float(x['PRICE'])) for x in t}; got = [(x['styleNo'], int(float(x['price']))) for x in r['rows']]
    bad += [f'{n} {p} (정답 {P.get(n)})' for n, p in got if P.get(n) != p]
    n = min(len(got), len(t))
    if Q[k].get('sort'): bad += [] if [p for _, p in got] == [int(float(x['PRICE'])) for x in t[:n]] else ['싼 차례가 아님']
    elif [x for x, _ in got] != [x['STYLE_NO'] for x in t[:n]]: bad.append(f"신상품 차례가 다름 {[x for x, _ in got]} / {[x['STYLE_NO'] for x in t[:n]]}")
    return bad
if __name__ == '__main__':
    if sys.argv[1] == 'calls': json.dump([dict(id=k, who='admin.root', agent='PRODUCT_FINDER', tool='find_products', args=a) for k, a in Q.items()], open(sys.argv[2], 'w')); sys.exit()
    R = {x['id']: x for x in map(json.loads, open(sys.argv[2], encoding='utf-8'))}; n = 0
    for k, a in Q.items(): t = query('shop-vc', sql(a)); bad = judge(k, R[k], t); n += bool(bad); print('틀림' if bad else '일치', k, f'정답 {len(t)}개', '; '.join(bad))
    print(f'{len(Q)}개 중 {len(Q) - n}개 일치'); sys.exit(1 if n else 0)
