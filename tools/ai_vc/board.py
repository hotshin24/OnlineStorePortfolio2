"""서비스 16개의 검증 결과를 다섯 가지로 나눠 한 장으로 만든다 (4번 세션, 2026-12-24 사용자 지시). 한 가지의 통과가 다른 것을 대신하지 않는다
python3 board.py add <night/<커밋> 폴더>   round.sh 결과를 읽어 results.tsv에 적는다(같은 커밋을 다시 넣으면 바꿈)
python3 board.py doc | --test             docs/AI검증_결과구분표.md를 만든다"""
import csv, json, os, re, sys, time
from draft import DRAFT
H = os.path.dirname(os.path.abspath(__file__)); TSV, APP = H + '/results.tsv', H + '/approved.tsv'
SVC = ['상품 찾기', '사이즈', '스타일리스트', '이미지 상품 검색', '음성 쇼핑·주문', '운영 도우미', '매일 검증 해설', '매출 분석', '경영 시뮬레이터', '가격 결재', '상품 등록', '표시·광고 점검', '운영 회의실', '설계 문서', '가상 고객 시험단', 'AI 자율 쇼핑 대회']   # docs/AI서비스검토/00_진행기준.md 순서
AX = [('TOOL', '도구 정확성', '도구가 돌려준 값이 따로 쓴 정답 SQL과 같음'), ('BIZ', '업무 정확성', '승인된 업무 방식대로 끝까지 되고 결과가 DB의 업무 상태와 맞음. 서비스가 승인돼야 정답을 확정할 수 있음'), ('PERM', '권한', '권한 없는 사람, 담당 밖, 남의 실행, 잘못된 인자가 거절됨'), ('INTEG', '데이터 무결성', '실행 앞뒤 업무 자료가 그대로이고 불변식 위반이 늘지 않음'), ('MODEL', '실제 모델 응답', '실제 모델의 답을 정답과 채점함. 가짜 모델과 대본은 여기에 넣지 않음')]
AG = {'PRODUCT_FINDER': 0, 'SIZE_HELPER': 1, 'OPERATIONS_ASSISTANT': 5, 'DAILY_CHECK_EXPLAINER': 6, 'SALES_ANALYST': 7, 'PRICE_REVIEW': 9, 'PRODUCT_DRAFT': 10, 'AD_LABEL_REVIEW': 11}
COL = ['서비스', '구분', '맞음', '전체', '커밋', '때', '조건', '근거', '비고']
def read(p=TSV): return list(csv.DictReader((l for l in open(p, encoding='utf-8') if not l.startswith('#')), delimiter='\t')) if os.path.exists(p) else []
def parse(d):
    """폴더 하나 → {(서비스 번호, 구분): [맞음, 전체, 틀린 것]}"""
    from moretools import X, none
    N = {}; txt = lambda f: open(f'{d}/{f}', encoding='utf-8').read() if os.path.exists(f'{d}/{f}') else ''
    def put(s, ax, ok, name): r = N.setdefault((s, ax), [0, 0, []]); r[0] += ok; r[1] += 1; ok or r[2].append(name)
    for m in re.finditer(r'^\| ((19|4)-\S+) \|[^|]*\|[^|]*\| (\w+) \|', txt('result.md'), re.M): m[3] in ('PASS', 'FAIL') and put(6 if m[2] == '19' else 5, 'PERM' if re.search(r'perm|other|arg', m[1]) else 'TOOL', m[3] == 'PASS', m[1])   # 화면 값과만 견준 것은 세지 않는다
    for m in re.finditer(r'^(일치|틀림) (\S+)', txt('findcheck.log'), re.M): put(0, 'TOOL', m[1] == '일치', m[2])
    for m in re.finditer(r'^(PASS|FAIL) (\S+)', txt('finder_run.log'), re.M): put(0, 'TOOL', m[1] == 'PASS', m[2])   # WAIT와 '안 봄'은 세지 않는다. 까닭은 적지 않음(비공개 질문)
    K = {x['id']: (AG[x['agent']], 'PERM' if x['fn'] is none else 'TOOL') for x in X}
    for m in re.finditer(r'^(일치|틀림) (\S+)', txt('moretools.log'), re.M): put(*K[m[2]], m[1] == '일치', m[2])
    for m in re.finditer(r'^(통과|틀림) (?!\d+개$)(.+)', txt('aiflow.log'), re.M):
        if '업무 자료' in m[2]: [put(s, 'INTEG', m[1] == '통과', m[2]) for s in (5, 6)]
        elif re.search(r'권한|남의|로그인|최고 관리자가 아니면', m[2]): [put(s, 'PERM', m[1] == '통과', m[2]) for s in ((5,) if m[2].startswith('OPERATIONS') else (6,) if m[2].startswith('DAILY') else (5, 6))]
        else: [put(s, 'INTEG', m[1] == '통과', m[2]) for s in ((5,) if m[2].startswith('OPERATIONS') else (6,) if m[2].startswith('DAILY') else (5, 6))]   # 어느 줄도 버리지 않는다
    for m in re.finditer(r'^(통과|틀림) (?!\d+개$)(.+)', txt('vcflow.log'), re.M): put(14, 'PERM' if '거절' in m[2] or '묻지 못함' in m[2] else 'INTEG', m[1] == '통과', m[2])
    return N
def add(d):
    c = os.path.basename(os.path.normpath(d)); N = parse(d); assert N, '읽을 결과가 없음'; old = [r for r in read() if r['커밋'] != c]; when = time.strftime('%m-%d %H:%M')
    new = [dict(zip(COL, (SVC[s], ax, ok, n, c, when, '격리 DB, 모델 없음 또는 가짜', os.path.basename(os.path.normpath(d)) + '/', '틀림: ' + ', '.join(bad)[:200] if bad else ''))) for (s, ax), (ok, n, bad) in sorted(N.items())]
    with open(TSV, 'w', encoding='utf-8', newline='') as f: w = csv.DictWriter(f, COL, delimiter='\t', lineterminator='\n'); w.writeheader(); w.writerows(old + new)
    print('적음', len(new), '줄,', c)
def cell(rows, s, ax):
    r = [x for x in rows if x['서비스'] == s and x['구분'] == ax]
    if not r: return None
    x = r[-1]; ok, n = int(x['맞음']), int(x['전체']); return dict(ok=ok == n and n > 0, txt=f"{'통과' if ok == n else '틀림 있음'} {ok}/{n}", commit=x['커밋'], at=x['때'])
def done(rows, apps, s):
    """완료라고 말할 수 있는지와 모자란 것. 다섯 가지가 모두 같은 커밋에서 통과하고, 사용자가 승인하고, 1번이 L4로 판정해야 한다"""
    C = {a: cell(rows, s, a) for a, *_ in AX}; lack = [n for a, n, _ in AX if not C[a] or not C[a]['ok']]; ap = next((x for x in apps if x['서비스'] == s), None)
    if not ap or not ap['승인 결정 번호']: lack.insert(0, '사용자 승인')
    if not lack and len({C[a]['commit'] for a in C}) > 1: lack.append('같은 커밋에서 다시 확인')
    if not ap or not ap['L4 판정 (1번, 커밋)']: lack.append('L4 판정')
    return not lack, lack
def doc():
    R, A = read(), read(APP); o = ['# AI 서비스 16개: 검증 결과 구분표 (4번 세션)', '', DRAFT, '', '`tools/ai_vc/board.py doc`이 만든다. 손으로 고치지 않는다. 4번이 직접 돌린 것만 센다. 5번의 엔진·비용 시험과 6번의 화면 시험은 각 세션의 기록에 있다.', '', '| 구분 | 통과의 뜻 |', '|---|---|', *(f'| {n} | {d} |' for _, n, d in AX), '', '**안 함**은 통과가 아니다. 다섯 가지가 모두 같은 커밋에서 통과하고, 사용자가 승인하고, 1번이 L4로 판정한 것만 "완료"라고 부른다.', '', '| 서비스 | 승인 | ' + ' | '.join(n for _, n, _ in AX) + ' | 완료 |', '|---|---|' + '---|' * 6]
    for s in SVC:
        ok, lack = done(R, A, s); c = [cell(R, s, a) for a, *_ in AX]; o.append(f"| {s} | {'승인' if '사용자 승인' not in lack else '초안'} | " + ' | '.join(f"{x['txt']} ({x['commit']})" if x else '안 함' for x in c) + f" | {'완료' if ok else '아님'} |")
    n = {a: sum(bool((x := cell(R, s, a)) and x['ok']) for s in SVC) for a, *_ in AX}; o += ['', '통과한 서비스 수: ' + ', '.join(f'{nm} {n[a]}/16' for a, nm, _ in AX) + '. 완료 ' + str(sum(done(R, A, s)[0] for s in SVC)) + '/16.']
    bad = [r for r in R if r['비고']]; o += ['', '## 알릴 것', ''] + ([f"- {r['서비스']}, {dict((a, n) for a, n, _ in AX)[r['구분']]} ({r['커밋']}): {r['비고']}" for r in bad] or ['없음'])
    L = read(H + '/history.tsv'); v = {}; [v.__setitem__(r['커밋'], v.get(r['커밋'], 0) + int(r['유효 통과'])) for r in L if r['유효 통과'].isdigit()]
    o += ['', '## 결과의 이력', '', '커밋마다 유효한 통과: ' + ', '.join(f'{k} **{n}건**' for k, n in v.items()) + ". 커밋이 다르면 같은 확인을 되풀이한 것이 섞여 있어 더하지 않는다. 모두 서버 도구·흐름의 확인이고, 실제 AI 모델의 답은 한 건도 없다. 통과한 건수는 서비스의 완료를 뜻하지 않는다.", '', '| 커밋 | 묶음 | 부른 것 | 유효 통과 | 상태 | 설명 |', '|---|---|---:|---:|---|---|', *('| ' + ' | '.join(r.values()) + ' |' for r in L), '', *open(H + '/open.md', encoding='utf-8').read().rstrip().split('\n')]
    import sources; o += sources.lines({s for s in SVC if '사용자 승인' not in done(R, A, s)[1]})
    open(H + '/../../docs/AI검증_결과구분표.md', 'w', encoding='utf-8').write('\n'.join(o) + '\n'); print('만듦', n)
def test():
    row = lambda a, ok=3, n=3, c='x': dict(zip(COL, ('사이즈', a, ok, n, c, '', '', '', ''))); full = [row(a) for a, *_ in AX]; ap = [{'서비스': '사이즈', '승인 결정 번호': 'AI-999', 'L4 판정 (1번, 커밋)': 'x'}]
    assert done(full, ap, '사이즈') == (True, []); assert done(full, [], '사이즈')[1] == ['사용자 승인', 'L4 판정']; assert done(full[:-1], ap, '사이즈')[1] == ['실제 모델 응답']
    assert not done(full[:-1] + [row('MODEL', 2)], ap, '사이즈')[0] and done(full[:-1] + [row('MODEL', c='y')], ap, '사이즈')[1] == ['같은 커밋에서 다시 확인']; assert cell([row('TOOL', 0, 0)], '사이즈', 'TOOL')['ok'] is False
    assert all(r['서비스'] in SVC and r['구분'] in dict((a, 1) for a, *_ in AX) for r in read()); print('결과 구분판 자체 시험 통과')
if __name__ == '__main__':
    a = sys.argv[1:]; test() if a[0] == '--test' else doc() if a[0] == 'doc' else add(a[1])
