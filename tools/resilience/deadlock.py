"""교착을 고치기 전과 후의 발표용 그림 두 장과 결과 한 줄 (잰 것은 5번): deadlock.py <그림 폴더> [--result]
숫자는 시험결과_교착전후_2026-12-25.tsv에서만 읽는다. 자료의 앞뒤가 맞지 않으면 그리지 않고 멈춘다. --result는 시험결과_14번.jsonl에 DEADLOCK 한 줄을 더한다(이미 같은 잰 때가 있으면 두지 않음)"""
import csv, html, json, os, statistics, sys
HERE = os.path.dirname(os.path.abspath(__file__)); DOC = os.path.dirname(os.path.dirname(HERE)) + '/docs/아키텍처고도화/'; TSV = DOC + '시험결과_교착전후_2026-12-25.tsv'
OLD, NEW, BEFORE, AFTER, AT = '고치기 전', '고친 뒤', 'e62b1a05', '0821ca12', '2026-12-25 04:29'; CASES = ['같은 회원·같은 상품', '다른 회원·같은 상품', '다른 회원·다른 상품']; SAME = CASES[0]
BLUE, ORANGE, AQUA, INK, SOFT, LINE = '#257de0', '#f47230', '#00b894', '#191919', '#5c5c5c', '#e2e2e2'; e = html.escape


def load(path=TSV):
    rows = [{k: v if k in ('시나리오', '판') else float(v) if '.' in v else int(v) for k, v in r.items()} for r in csv.DictReader(open(path, encoding='utf-8'), delimiter='\t')]
    assert len(rows) == 72 and len({(r['시나리오'], r['동시'], r['판'], r['회차']) for r in rows}) == 72, '72칸이 아님'
    for r in rows: assert r['성공'] + r['서버오류500'] + r['업무제한'] == r['주문'] == 800, f'주문 수가 맞지 않음: {r}'
    return rows


def pick(rows, case, n, side, k): return [r[k] for r in rows if (r['시나리오'], r['동시'], r['판']) == (case, n, side)]


def values(rows):
    """결과 줄의 값. 교착과 오류는 모든 칸의 합, brokenRules는 고친 판에서 어긋난 자료의 합"""
    s = lambda side, k: sum(r[k] for r in rows if r['판'] == side)
    return dict(deadlocksBefore=s(OLD, '교착'), deadlocksAfter=s(NEW, '교착'), errors500Before=s(OLD, '서버오류500'), errors500After=s(NEW, '서버오류500'), brokenRules=s(NEW, '중복누락'), retriesAfter=s(NEW, '재시도'), sameMemberOrders=sum(r['주문'] for r in rows if r['시나리오'] == SAME and r['판'] == NEW))


def t(x, y, s, size=22, fill=INK, anchor='start', weight=400): return f'<text x="{x:.1f}" y="{y:.1f}" font-size="{size}" fill="{fill}" text-anchor="{anchor}" font-weight="{weight}">{e(str(s))}</text>'
def key(x, y, items): return ''.join(f'<rect x="{x + i * 330}" y="{y - 15}" width="18" height="18" rx="3" fill="{c}"/>' + t(x + i * 330 + 28, y, n, 21) for i, (n, c) in enumerate(items))
def svg(title, desc, body): return f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 1600 900" role="img" aria-label="{e(title)}" font-family="Noto Sans KR, AppleGothic, sans-serif"><title>{e(title)}</title><desc>{e(desc)}</desc><rect width="1600" height="900" fill="#fff"/>{body}</svg>'


def outcomes(rows):
    """같은 회원·같은 상품: 주문이 어떻게 끝났나. 막대 하나가 세 번의 합 2,400건"""
    v = values(rows); title = f'같은 회원의 동시 주문 {v["sameMemberOrders"]:,}건: 교착 {v["deadlocksBefore"]:,}건이 {v["deadlocksAfter"]:,}건으로'; parts = [('성공', '성공', BLUE, '#fff'), ('서버오류500', '교착으로 실패 (500 오류)', ORANGE, INK), ('업무제한', '업무 규칙으로 거절', AQUA, INK)]
    out = [t(60, 78, title, 40, weight=700), t(60, 122, '같은 회원이 같은 상품을 동시에 주문할 때 주문이 어떻게 끝났나 (막대 하나 = 800건씩 세 번, 2,400건)', 23, SOFT), key(60, 172, [(n, c) for _, n, c, _ in parts])]; x0, w, y, desc = 330, 1200, 208, []
    for n in (4, 10, 20, 50, 100):
        out.append(t(60, y + 50, f'동시 {n}건', 25, weight=700))
        for side in (OLD, NEW):
            out.append(t(x0 - 16, y + 28, side, 20, SOFT, 'end')); x = x0; got = [(name, sum(pick(rows, SAME, n, side, k)), c, ink) for k, name, c, ink in parts]; desc.append(f'동시 {n} {side} ' + ', '.join(f'{a} {b:,}' for a, b, _, _ in got))
            for name, k, c, ink in got:
                if not k: continue
                z = k / 2400 * w; out.append(f'<rect x="{x:.1f}" y="{y}" width="{z - 2:.1f}" height="40" fill="{c}"/>'); x += z
                if z > 80: out.append(t(x - z / 2, y + 28, f'{k:,}', 21, ink, 'middle'))
            y += 46
        y += 16
    out += [f'<line x1="{x0}" y1="200" x2="{x0}" y2="{y - 12}" stroke="{SOFT}"/>', t(60, y + 22, '업무 규칙 거절은 오류가 아니다. 결과를 기다리는 승인이 5건이면 더 받지 않는다. 고친 뒤 늘어난 것은 교착으로 죽던 주문이 결제까지 가기 때문이다.', 20, SOFT),
            t(60, y + 52, f'한 회원이 한꺼번에 여러 건을 넣는 극단 조건이다. 운영에서 이만큼 실패했다는 뜻이 아니다. 고친 뒤 재시도 {v["retriesAfter"]}회, 중복·누락 {v["brokenRules"]}건.', 20, SOFT),
            t(60, y + 82, f'2026-12-25 03:19~04:29, 맥북 한 대, 시험용 복제 DB(주문 약 190만 건), 가짜 결제사. 고치기 전 {BEFORE}, 고친 뒤 {AFTER}. 측정: 5번', 18, SOFT)]
    return svg(title, '; '.join(desc), ''.join(out))


def speed(rows):
    """시나리오마다 초당 성공한 주문. 점은 세 번의 가운데 값, 세로선은 가장 작은 값과 큰 값"""
    title = '고친 뒤에도 다른 주문은 느려지지 않았다'; out = [t(60, 78, title, 40, weight=700), t(60, 122, '1초에 성공한 주문 수. 점은 세 번의 가운데 값, 세로선은 가장 작은 값~가장 큰 값', 23, SOFT), key(60, 172, [(OLD, ORANGE), (NEW, BLUE)])]; top, h, desc = 260, 420, []; Y = lambda q: top + h - q / 120 * h
    for i, case in enumerate(CASES):
        x0 = 110 + i * 505; ns = sorted({r['동시'] for r in rows if r['시나리오'] == case}); X = lambda j: x0 + 45 + j * (350 / (len(ns) - 1)); out.append(t(x0, top - 26, case, 25, weight=700))
        for g in range(0, 121, 40): out.append(f'<line x1="{x0}" x2="{x0 + 440}" y1="{Y(g):.1f}" y2="{Y(g):.1f}" stroke="{SOFT if g == 0 else LINE}"/>' + t(x0 - 12, Y(g) + 7, g, 19, SOFT, 'end'))
        for side, c, d in ((OLD, ORANGE, -7), (NEW, BLUE, 7)):
            m = [pick(rows, case, n, side, '초당성공') for n in ns]; p = [(X(j) + d, Y(statistics.median(q))) for j, q in enumerate(m)]; desc.append(f'{case} {side} ' + ', '.join(f'동시 {n}: {statistics.median(q):.1f}' for n, q in zip(ns, m)))
            out.append(f'<polyline fill="none" stroke="{c}" stroke-width="2.5" points="{" ".join(f"{a:.1f},{b:.1f}" for a, b in p)}"/>')
            for (a, b), q in zip(p, m): out.append(f'<line x1="{a:.1f}" x2="{a:.1f}" y1="{Y(min(q)):.1f}" y2="{Y(max(q)):.1f}" stroke="{c}" stroke-width="2.5"/><circle cx="{a:.1f}" cy="{b:.1f}" r="7" fill="{c}" stroke="#fff" stroke-width="2"/>')
            first = statistics.median(m[0])
            if case == SAME: out.append(t(p[0][0] - 2, p[0][1] + (38 if side == OLD else -20), f'{first:.1f}', 20, INK, 'middle', 700))
        for j, n in enumerate(ns): out.append(t(X(j), top + h + 32, n, 20, SOFT, 'middle'))
        out.append(t(x0 + 220, top + h + 62, '동시에 넣은 주문 수', 19, SOFT, 'middle'))
    out += [t(60, 790, '같은 회원은 업무 규칙(승인 대기 5건)에 닿지 않는 동시 4에서 비교한다. 다른 회원이나 다른 상품이면 전후 차이가 세 번의 흔들림 안이다.', 20, SOFT), t(60, 820, '한 상품에 몰리면 흩어졌을 때의 절반쯤이다. 같은 재고 행을 차례로 잡는, 이 결함과 다른 한계다.', 20, SOFT), t(60, 850, f'2026-12-25 03:19~04:29, 앱·DB·부하를 맥북 한 대에서 돌린 값이며 운영 처리량이 아니다. 고치기 전 {BEFORE}, 고친 뒤 {AFTER}. 측정: 5번', 18, SOFT)]
    return svg(title, '; '.join(desc), ''.join(out))


def line(rows):
    """정해 둔 기준(14번_시작안내.md 판정표): 고친 판에서 교착 0, 500 오류 0, 어긋난 자료 0. 고치기 전 판에서 재현되지 않으면 판정 불가"""
    v = values(rows); ok = not (v['deadlocksAfter'] or v['errors500After'] or v['brokenRules']); return dict(block='DEADLOCK', result='UNDECIDED' if not v['deadlocksBefore'] else 'PASS' if ok else 'FAIL', commit=AFTER, at=AT, env='시험용 복제 DB(주문 약 190만 건), 맥북 한 대', model='없음', accelerated=False, runs=3, values=v,
                                                                                           evidence='docs/아키텍처고도화/시험결과_교착전후_2026-12-25.tsv', note=f'5번이 잼. 앞 판은 {BEFORE}. 교착과 오류는 칸의 합. 한 회원이 여러 건을 함께 넣는 극단 조건')


if __name__ == '__main__':
    d = sys.argv[1]; rows = load(); os.makedirs(d, exist_ok=True)
    for n, f in (('교착전후_1_주문결과', outcomes), ('교착전후_2_처리량', speed)): open(f'{d}/{n}.svg', 'w', encoding='utf-8').write(f(rows)); print(f'{d}/{n}.svg')
    if '--result' in sys.argv:
        r = line(rows); p = DOC + '시험결과_14번.jsonl'; old = [json.loads(x) for x in open(p, encoding='utf-8') if x.strip()] if os.path.exists(p) else []
        if not any((x['block'], x['at']) == (r['block'], r['at']) for x in old): open(p, 'a', encoding='utf-8').write(json.dumps(r, ensure_ascii=False) + '\n')
        print(r['result'], r['values'])
