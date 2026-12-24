"""서비스 네 개의 계산 정답 (4번 세션, 2026-12-24). DB에서 읽는 정답(C, P, G)은 4번이 갖고, 입력을 고정한 규칙의 답(T, S)은 11번 문서가 갖는다. 여기서는 11번의 풀이를 보지 않은 다른 식으로 다시 계산해 같은지 본다
python3 calc_truth.py               아래 정답을 다시 계산해 적힌 값과 비교 (DB 없음)
python3 calc_truth.py --sqlite <파일>  코디·사진·음성의 정답까지. 인자 없이 --db를 주면 격리 DB(shop-vc)를 읽음
초안, 서비스 승인 전. 매출 비교의 몫(AI-208)과 시뮬레이션의 규칙(09 검토서 5장)은 제안이고, 사용자가 다르게 고르면 식과 정답을 함께 바꾼다"""
import itertools, sys
from decimal import Decimal as D, ROUND_HALF_UP
won = lambda x: int(D(x).quantize(D(1), ROUND_HALF_UP))
# ---- #14 경영 시뮬레이터. 줄 = (28일 판매 수량, 지금 판매가, 지금 재고, 추가 금액). 지금 팔지 않는 상품은 넣지 않는다
def sim(rows, off, up, period=28):
    rows = [r for r in rows if r[0]]
    if not rows: return None
    off, up = D(off) / 100, D(up) / 100; day = []; base = new = stock = D(0)
    for q, p, s, x in rows:
        need = q * (1 + up); np = p * (1 - off) + x        # 할인은 판매가에만. 추가 금액은 그대로
        base += q * (p + x); new += need * np; stock += min(need, D(s)) * np; day.append(int(D(s) * period / need) if need else None)
    gross = sum(q * (1 + up) * (p + x) for q, p, s, x in rows)
    return dict(base=won(base), est=won(new), less=won(gross - new), diff=won(new) - won(base), byStock=won(stock), even=float(((base / sum(q * (p * (1 - off) + x) for q, p, s, x in rows) - 1) * 100).quantize(D('0.1'), ROUND_HALF_UP)), days=day)
SIM = [('T1', [(4, 260000, 211, 0)], 20, 30, dict(base=1040000, est=1081600, less=270400, diff=41600, byStock=1081600, even=25.0, days=[1136])), ('T2', [(4, 260000, 211, 0)], 20, 25, dict(base=1040000, est=1040000, less=260000, diff=0, byStock=1040000, even=25.0, days=[1181])),
 ('T3', [(8, 100000, 4, 0), (2, 100000, 20, 0)], 20, 30, dict(base=1000000, est=1040000, less=260000, diff=40000, byStock=528000, even=25.0, days=[10, 215])), ('T4', [(10, 160000, 99, 0)], 20, 0, dict(base=1600000, est=1280000, less=320000, diff=-320000, even=25.0)),
 ('T5', [(10, 160000, 99, 0)], 0, 0, dict(base=1600000, est=1600000, less=0, diff=0, even=0.0)), ('T6', [(1, 160000, 9, 0), (1, 160000, 9, 10000)], 20, 0, dict(base=330000, est=266000, less=64000, diff=-64000, even=24.1)),
 ('T7', [(4, 100000, 10, 0)], 10, 0, dict(base=400000, est=360000, less=40000, diff=-40000, even=11.1, days=[70])), ('T8', [(4, 100000, 0, 0)], 10, 50, dict(base=400000, est=540000, less=60000, diff=140000, byStock=0, even=11.1, days=[0])), ('T9', [(0, 100000, 5, 0)], 20, 0, None),
 ('T10', [(10, 100000, 99, 0)], 20, 25, dict(base=1000000, est=1000000, less=250000, diff=0, even=25.0)),
 ('T11', [(4, 260000, 211, 0)], 90, 500, dict(est=624000, less=5616000, diff=-416000, even=900.0)), ('T12', [(4, 260000, 211, 0)], 0, -90, dict(est=104000, diff=-936000, days=[14770])), ('T13', [(3, 99999, 10, 0)], 15, 7, dict(est=272847, less=48150, diff=-27150, days=[87])),
 ('T14', [(1, 1290000, 29, 0), (1, 1290000, 21, 0)], 20, 30, dict(est=2683200, diff=103200, days=[624, 452])), ('T15', [(7, 100000, 10, 0)], 0, 0, dict(days=[10]))]
# ---- #10 매출 분석. (주문 수, 결제, 환불)의 앞 기간과 이번 기간. 몫 = 주문 수 몫, 주문당 금액 몫(나머지), 환불 몫. 셋의 합은 늘 차이
def share(a, b, missing=0):
    (n0, p0, r0), (n1, p1, r1) = a, b; d = (p1 - r1) - (p0 - r0)
    if missing: return dict(diff=None, parts=None, pct=None)                       # 앞 기간에 집계 안 된 날이 있으면 비교하지 않는다 (IM-1090)
    pct = round(d / (p0 - r0) * 100, 1) if p0 - r0 > 0 else None
    if not n0: return dict(diff=d, parts=None, pct=None)
    o = won(D(n1 - n0) * D(p0) / n0); return dict(diff=d, parts=(o, p1 - p0 - o, -(r1 - r0)), pct=pct)
SHARE = [('S1', ((20, 10000000, 500000), (17, 8840000, 900000)), 0, dict(diff=-1560000, parts=(-1500000, 340000, -400000))), ('S2', ((3, 100000, 0), (4, 150000, 0)), 0, dict(diff=50000, parts=(33333, 16667, 0))), ('S3', ((0, 0, 0), (4, 150000, 0)), 0, dict(diff=150000, parts=None, pct=None)),
 ('S4', ((3, 100000, 0), (4, 150000, 0)), 2, dict(diff=None, parts=None, pct=None)), ('S12', ((2, 100000, 300000), (4, 150000, 0)), 0, dict(diff=350000, pct=None))]
# ---- #15 스타일리스트, #12 이미지, #13 음성: 자료를 읽어 센다. (번호, 성별, 부위마다의 분류와 조건, 총액 이하, 총액 미만, 정답 조합 수, 최저 총액)
TOP, BOT, SHOE, DRESS, OUT, HAT = ('TOP',), ('BOTTOM',), ('SHOES',), ('DRESS',), ('OUTER',), ('ACC/HAT',)
LOOK = [('C1', 'FEMALE', [DRESS, SHOE], 1000000, None, 6, 584000), ('C2', 'MALE', [TOP + (('MATERIAL', 'wool'),), BOT, SHOE], 1200000, None, 54, 1036000), ('C3', 'MALE', [t + (('COLOR', 'BLACK'),) for t in (TOP, BOT, SHOE)], 1000000, None, 1, 910000),
 ('C5', 'MALE', [TOP, BOT, SHOE, HAT + (('GENDER', 'UNISEX'),)], 800000, None, 5, 772000), ('C7', 'MALE', [TOP, BOT, SHOE, OUT], 1500000, None, 12, 1420000), ('C8 이하', 'MALE', [TOP, BOT, SHOE], 630000, None, 1, 630000), ('C8 미만', 'MALE', [TOP, BOT, SHOE], None, 630000, 0, 630000), ('C11', 'FEMALE', [TOP, BOT, SHOE], 700000, None, 0, 730000)]
FIND = [('P1', [('CATEGORY', 'TOP/TSHIRT'), ('COLOR', 'WHITE')], 7), ('P2', [('CATEGORY', 'SHOES/BOOTS'), ('COLOR', 'BROWN')], 2), ('P3', [('CATEGORY', 'TOP/SWEAT'), ('COLOR', 'GRAY'), ('MAX_PRICE', 400000)], 1), ('P5', [('CATEGORY', 'TOP/TSHIRT'), ('COLOR', 'BLACK')], 9), ('P8', [('CATEGORY', 'BAG/SHOULDER'), ('COLOR', 'PINK')], 0), ('P4', [('CATEGORY', 'TOP/TSHIRT'), ('COLOR', 'WHITE'), ('BELOW', 200000)], 2), ('P7', [('CATEGORY', 'DRESS'), ('COLOR', 'RED')], 0),
 ('G1', [('CATEGORY', 'TOP/SHIRT'), ('GENDER', 'MALE'), ('MAX_PRICE', 500000)], 7), ('G2', [('CATEGORY', 'TOP/KNIT'), ('GENDER', 'FEMALE'), ('MATERIAL', 'wool')], 5), ('G3', [('CATEGORY', 'ACC/HAT'), ('MAX_PRICE', 200000)], 4), ('G4', [('CATEGORY', 'ACC/HAT'), ('GENDER', 'MALE')], 0), ('G5', [('CATEGORY', 'BAG'), ('MAX_PRICE', 300000)], 0)]
def looks(rows, sex, parts, most, under):
    from finder import pick
    L = [sorted(pick(rows, [('CATEGORY', p[0]), *([] if 'GENDER' in dict(p[1:]) else [('GENDER', sex)]), *p[1:]], 'any').values()) for p in parts]; S = [sum(x) for x in itertools.product(*L)]
    return len([s for s in S if (most is None or s <= most) and (under is None or s < under)]), (int(min(S)) if S else None)
def plain():
    bad = []
    for k, rows, off, up, want in SIM:
        g = sim(rows, off, up, 7 if k == 'T15' else 28); bad += [f'{k} {x}: {g and g[x]} (적힌 정답 {want[x]})' for x in (want or {}) if not g or g[x] != want[x]] + ([f'{k}: 계산하지 않아야 함'] if want is None and g else [])
    for k, (a, b), miss, want in SHARE:
        g = share(a, b, miss); bad += [f'{k} {x}: {g[x]} (적힌 정답 {want[x]})' for x in want if g[x] != want[x]]
        if g['parts']: assert sum(g['parts']) == g['diff'], k
    return bad
def data(rows):
    from finder import pick
    bad = [f'{k}: {g} (적힌 정답 {(n, lo)})' for k, sex, parts, most, under, n, lo in LOOK if (g := looks(rows, sex, parts, most, under)) != (n, lo)]
    return bad + [f'{k}: {len(g)}개 {sorted(g)[:9]} (적힌 정답 {n})' for k, c, n in FIND if len(g := pick(rows, c, 'any')) != n]
if __name__ == '__main__':
    bad = plain(); n = len(SIM) + len(SHARE)
    if len(sys.argv) > 1:
        import finder; bad += data(finder.load([a for a in sys.argv[1:] if a != '--db'])); n += len(LOOK) + len(FIND)
    print(f'정답 {n}개 가운데 다른 것 {len(bad)}개'); [print(' ', b) for b in bad]; sys.exit(1 if bad else 0)
