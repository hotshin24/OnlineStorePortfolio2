"""시험 결과를 그림이 든 HTML 한 장으로: report.py <작업 폴더> [출력.html]. 잰 값만 그린다. 결과가 없는 칸은 "미검증"으로 둔다.
함께 쓰는 pictures.json이 발표용 그림의 자료다. 모양은 README의 "그림 자료"를 본다"""
import glob, html, json, os, statistics, sys, time
from shop import PUSHED
HERE = os.path.dirname(os.path.abspath(__file__)); RESULT = os.path.dirname(os.path.dirname(HERE)) + '/docs/아키텍처고도화/시험결과_14번.jsonl'
NAME = dict(RACE='마지막 재고 1개에 50명', DUPLICATE='같은 요청 20개를 동시에', MODEL_DOWN='모델이 멈춘 동안의 주문', MODEL_ERRORS='모델 오류와 재시도', RESTART='서버를 강제로 끈 뒤의 복구', PG_SILENT='결제사가 답하지 않을 때', DB_CUT='DB 연결이 끊기거나 멈출 때', AI_FLOOD='AI 요청 폭주 중의 주문', OPS_BURDEN='관제 화면을 켠 부담', RESTART_TOOL='도구가 조회하는 중에 강제 종료', METRICS_COST='지표 코드 자체의 부담', CANCEL_MANY='주문 취소 100건이 함께 올 때', DEADLOCK='교착 고치기 전과 후')
STATUS = dict(PASS='검증 완료', FAIL='기준 미달', UNDECIDED='판정 불가'); NONE = '미검증'; CLASS = {v: k for k, v in STATUS.items()}
KO = {f'{k}{n}': f'{ko}, 화면 {c}' for k, ko in (('browseP95Pct', '구경 p95 증가 (%)'), ('orderP95Pct', '주문 p95 증가 (%)'), ('perSecPct', '처리량 변화 (%)'), ('dbActive', '쓰는 DB 연결 최대'), ('dbWaiting', '연결을 기다린 요청 최대')) for n, c in (('None', '0개'), ('One', '1개'), ('Many', '5개'))} | {f'{k}{n}': f'{ko}, 화면 {c}' for k, ko in (('perSec', '초당 업무 수'), ('browseP95Ms', '구경 p95 (ms)'), ('orderP95Ms', '주문 p95 (ms)')) for n, c in (('None', '0개'), ('One', '1개'), ('Many', '5개'))} | dict(cancels='함께 온 취소', cancelFailed='실패한 취소', cancelSlowestMs='가장 느린 취소 (ms)', cancelSlowestSilentMs='가장 느린 취소, 결제사 무응답 (ms)', othersFailed='실패한 다른 고객의 요청', othersSlowestMs='다른 고객의 가장 느린 요청 (ms)', refundsMissing='끝나지 않은 환불', notOnceAtPg='결제사 취소가 한 번이 아닌 주문', moneyLeftAtPg='결제사에 남은 돈이 있는 주문', leakedConnections='끝난 뒤 쥐고 있는 DB 연결', deadlocksBefore='교착, 고치기 전', deadlocksAfter='교착, 고친 뒤', errors500Before='500 오류, 고치기 전', errors500After='500 오류, 고친 뒤', failed='실패한 업무', opsErrors='관제 요청 오류', buyers='동시 구매자', sold='팔린 수', soldOut='품절 안내', otherErrors='그 밖의 오류', stockNegative='재고 음수', duplicateOrders='중복 주문', duplicatePayments='중복 결제', slowestMs='가장 느린 응답 (ms)', orderSuccessPct='주문 성공률 (%)', p95Ratio='정상일 때의 몇 배 (p95)',
          unclosedRuns='닫히지 않은 AI 실행', doubleCost='비용 이중 정산', brokenRules='어긴 검사 규칙', aiBusyDuringOrders='주문이 끝날 때까지 막혀 있던 AI 실행', kills='강제 종료 횟수', closedWithinMin='AI 실행이 닫힌 시간 (분, 끈 때부터)', openCommitments='잘못 남은 재고 확보', missingReservations='비용이 빠진 실행', modelCalledAgain='다시 켠 뒤 모델을 또 부름',
          together='동시 요청', orders='주문', payments='결제', pgApprovals='결제사 승인', webhooks='웹훅 기록', aiRuns='AI 실행', modelCalls='모델 호출',
          unresolved='결과를 끝내 모르는 결제', wrongResult='결제사와 다르게 확정된 결제', recoverSec='다시 주문되기까지 (초)', failedDuring='장애 중 실패한 주문', aiWrong='AI 기록이 어긋난 종류', callsInFlight='끈 순간의 모델 호출', toolsInFlight='끈 순간의 도구 조회', toolsLeft='닫히지 않은 도구 조회', p95Pct='늘어난 p95 (%, 가장 나쁜 값)', noisePct='같은 조건끼리의 흔들림 (%)', validRounds='유효한 회 수', comparisons='쓴 비교 수', droppedComparisons='버린 비교 수', load1Max='컴퓨터 부하 최대', aiUnexpected='예상과 다르게 끝난 AI 묶음', aiFinished='주문하는 동안 끝난 AI 실행', droppedRounds='메모리가 밀려 버린 회', swapOutMb10s='10초에 새로 밀려난 메모리 최대 (MB)')
BLUE, ORANGE, TEAL = '#2563eb', '#c2410c', '#0f766e'; e = html.escape


def bars(rows, unit):
    """가로 막대. rows = [(이름, 값, 색)]. 길이는 0에서 시작한다"""
    if not rows: return '<p class="none">미검증</p>'
    top = max(v for _, v, _ in rows) or 1; out = [f'<svg viewBox="0 0 720 {len(rows) * 30 + 6}" role="img" aria-label="{e(", ".join(f"{n} {v:,g}{unit}" for n, v, _ in rows))}">']
    for i, (n, v, c) in enumerate(rows): y = i * 30 + 4; out.append(f'<text x="210" y="{y + 15}" text-anchor="end">{e(n)}</text><rect x="220" y="{y}" width="{v / top * 390:.1f}" height="20" fill="{c}"/><text x="{226 + v / top * 390:.1f}" y="{y + 15}">{v:,g}{unit}</text>')
    return ''.join(out) + '</svg>'


def results():
    """시나리오마다 실제 시간으로 잰 마지막 줄. 앞당긴 줄은 쓰지 않는다"""
    rows = [json.loads(l) for l in open(RESULT, encoding='utf-8') if l.strip()] if os.path.exists(RESULT) else []
    return rows, {r['block']: r for r in rows if r.get('accelerated') is False}


def raw(w, r):
    """결과 줄이 가리키는 파일만 읽는다. 폴더의 가장 새 파일을 쓰면 무효이거나 시연으로 돌린 회가 그림에 나온다"""
    f = os.path.join(w, os.path.basename(r['evidence'])) if r else ''; return json.load(open(f, encoding='utf-8')) if r and os.path.isfile(f) else None


ARM = dict(normal='AI 없음', slow30='모델 30초 지연', silent='모델 무응답')
def draw_down(v, d): return [(f'{i + 1}회 {j + 1}. {ARM[x["arm"]]}', x['p95'], x['arm']) for i, r in enumerate(d['rounds']) for j, x in enumerate(r) if x.get('swapOutMb', 0) < PUSHED]      # 버린 구간은 그리지 않는다
def draw_race(v, d): return [x for i, r in enumerate(d['rounds']) for x in ((f'{i + 1}회 구매 성공', r['sold'], 'sold'), (f'{i + 1}회 품절 안내', r['soldOut'], 'soldOut'))]
def draw_restart(v, d): return [x for i, r in enumerate(d['rounds']) for x in ((f'{i + 1}회 다시 켜짐', r['upSec'], 'up'), (f'{i + 1}회 AI 실행 닫힘', round(r['closedMin'] * 60, 1), 'closed'))]
def draw_ops(k): return lambda v, d: [(f'화면 {c}', v[k + n], n.lower()) for n, c in (('None', '0개'), ('One', '1개'), ('Many', '5개')) if k + n in v]
def draw_deadlock(v, d): return [(n, v[k], 'before' if k.endswith('Before') else 'after') for n, k in (('고치기 전 교착', 'deadlocksBefore'), ('고친 뒤 교착', 'deadlocksAfter'), ('고치기 전 500 오류', 'errors500Before'), ('고친 뒤 500 오류', 'errors500After')) if k in v]


# (이름표, 결과 줄, 제목, 단위, 막대를 만드는 함수, 덧붙일 말)
PICTURES = [('modelDown', 'MODEL_DOWN', '모델 장애 중 주문부터 결제까지 걸린 시간 (p95)', 'ms', draw_down, '기준: 앞뒤 정상의 1.2배 이하'), ('race', 'RACE', '마지막 재고 1개에 50명', '명', draw_race, '기준: 구매 1, 품절 49'), ('restart', 'RESTART', '서버를 끈 때부터 걸린 시간', '초', draw_restart, '기준 420초'), ('deadlock', 'DEADLOCK', '교착 고치기 전과 후', '건', draw_deadlock, '기준: 고친 뒤 교착 0, 500 오류 0'),
            ('opsPerSec', 'OPS_BURDEN', '관제 화면을 연 수와 초당 업무 수', '건', draw_ops('perSec'), '3회 가운데 가장 낮은 값'), ('opsOrder', 'OPS_BURDEN', '관제 화면을 연 수와 주문 시간 (p95)', 'ms', draw_ops('orderP95Ms'), '3회 가운데 가장 높은 값. 기준: 5% 이하로 늘 것'), ('opsDb', 'OPS_BURDEN', '관제 화면을 연 수와 쓰는 DB 연결 최대', '개', draw_ops('dbActive'), '연결 풀은 10개')]


def pictures(w):
    """발표용 그림의 자료. 결과가 없으면 status가 미검증이고 bars가 비어 있다"""
    last = results()[1]; out = []
    for id_, block, title, unit, f, note in PICTURES:
        r = last.get(block); d = raw(w, r); bars_ = f(r['values'], d) if r and (d or block in ('OPS_BURDEN', 'DEADLOCK')) else []      # 이 둘은 결과 줄의 값만으로 그린다
        out.append(dict(id=id_, title=title, unit=unit, status=STATUS[r['result']] if r else NONE, at=r and r['at'], commit=r and r['commit'], runs=r and r['runs'], model=r and r['model'], source=r and r['evidence'], note=note if bars_ or not r else note + '. 원본 파일이 없어 그리지 못함', bars=[dict(name=n, value=v, series=c) for n, v, c in bars_]))
    fs = sorted(glob.glob(w + '/THREADS_*.json')); t = json.load(open(fs[-1], encoding='utf-8')) if fs else None
    for id_, k, ko, u in (('threadsPerSec', 'perSecond', '초당 처리 수', '건'), ('threadsOs', 'peakPlatformThreads', '운영체제 스레드 최대', '개'), ('threadsMemory', 'memoryPeakKb', '메모리 최대', 'MB')):
        g = {}; [g.setdefault((x['modelMs'], x['together'], x['mode']), []).append(x[k] / (1024 if k == 'memoryPeakKb' else 1)) for x in (t or {}).get('rows', []) if x.get('swapOutMb', 0) < PUSHED]; g = {k: v for k, v in g.items() if len(v) > 1}
        out.append(dict(id=id_, title=f'스레드 방식 비교: {ko}', unit=u, status='측정함' if g else NONE, at=t and t['at'], commit=t and t['commit'], runs=t and t['runs'], model=t and '가짜 모델', source=t and os.path.basename(fs[-1]), note='통과 기준이 없는 비교이고 3회의 중앙값(메모리가 밀린 회는 빼고, 한 회만 남은 조건은 그리지 않음). 지금 서버의 모델 동시 호출은 8개까지라 30, 100은 한도를 올렸을 때의 값',
                        bars=[dict(name=f'동시 {n}, 대기 {ms / 1000:g}초, {"가상" if m == "virtual" else "플랫폼"}', value=round(statistics.median(v), 1), series=m) for (ms, n, m), v in sorted(g.items())]))
    return out


SERIES = dict(slow30=ORANGE, silent=TEAL, soldOut=ORANGE, closed=ORANGE, platform=ORANGE, before=ORANGE, one=TEAL, many=ORANGE)


def page(w):
    rows, last = results(); out = []; pics_ = pictures(w); json.dump(dict(made=time.strftime('%Y-%m-%d %H:%M'), pictures=pics_), open(w + '/pictures.json', 'w', encoding='utf-8'), ensure_ascii=False, indent=1)
    for b, ko in NAME.items():
        r = last.get(b)
        if not r: out.append(f'<section><h3>{ko} <span class="none">미검증</span></h3></section>'); continue
        cells = ''.join(f'<tr><th scope="row">{e(KO.get(k, k))}</th><td>{v:,}</td></tr>' for k, v in r['values'].items()); fails = sum(x['block'] == b and x['result'] == 'FAIL' for x in rows)
        out.append(f'<section><h3>{ko} <span class="{r["result"]}">{STATUS[r["result"]]}</span></h3><table>{cells}</table><p class="src">{e(r["at"])} · 커밋 {e(r["commit"])} · {r["runs"]}회 중 가장 나쁜 값 · 모델: {e(r["model"])} · {e(r["note"])} · 자료 {e(r["evidence"])}{f" · 앞선 실패 기록 {fails}건" if fails else ""}</p></section>')
    pics = ''.join(f'<section class="wide"><h3>{e(p["title"])} <span class="{CLASS.get(p["status"], "none")}">{p["status"]}</span></h3>{bars([(b["name"], b["value"], SERIES.get(b["series"], BLUE)) for b in p["bars"]], p["unit"]) if p["bars"] or p["status"] == NONE else ""}<p class="src">{e(p["note"])}{e(f" · {p['at']} · 커밋 {p['commit']} · {p['runs']}회 · 자료 {p['source']}") if p["at"] else ""}</p></section>' for p in pics_)
    return f'''<!doctype html><html lang="ko"><meta charset="utf-8"><meta name="viewport" content="width=device-width"><title>장애·부하 시험 결과</title><style>
body{{font:15px/1.6 "Noto Sans KR",AppleGothic,sans-serif;margin:0 auto;max-width:1080px;padding:32px 20px;color:#1f2937;background:#f4f5f7}}main{{display:grid;grid-template-columns:repeat(auto-fit,minmax(320px,1fr));gap:16px}}section{{background:#fff;padding:18px 20px;border-radius:6px}}.wide{{grid-column:1/-1}}
h1{{font-size:26px;margin:0}}h3{{font-size:17px;margin:0 0 10px}}h3 span{{font-size:13px;margin-left:6px}}.PASS{{color:#0f766e}}.FAIL{{color:#b91c1c}}.none,.UNDECIDED{{color:#6b7280}}table{{width:100%;border-collapse:collapse}}th{{text-align:left;font-weight:400}}td{{text-align:right;font-variant-numeric:tabular-nums}}th,td{{border-top:1px solid #e5e7eb;padding:5px 0}}.src{{font-size:13px;color:#6b7280;margin:10px 0 0}}svg{{width:100%}}svg text{{font-size:13px;fill:#374151}}
</style><h1>장애·부하 시험 결과</h1><p>맥북 한 대(10코어, 메모리 16GB)의 격리 시험 환경에서 잰 값이며 운영 성능이 아닙니다. 모델과 결제사는 가짜입니다.</p><main>{"".join(out)}{pics}</main></html>'''


if __name__ == '__main__':
    f = sys.argv[2] if len(sys.argv) > 2 else sys.argv[1] + '/report.html'; open(f, 'w', encoding='utf-8').write(page(sys.argv[1])); print(f)
