"""시험 결과를 그림이 든 HTML 한 장으로: report.py <작업 폴더> [출력.html]. 잰 값만 그린다. 자료가 없는 칸은 "아직 재지 않음"으로 둔다"""
import glob, html, json, os, statistics, sys
HERE = os.path.dirname(os.path.abspath(__file__)); RESULT = os.path.dirname(os.path.dirname(HERE)) + '/docs/아키텍처고도화/시험결과_14번.jsonl'
NAME = dict(RACE='마지막 재고 1개에 50명', DUPLICATE='같은 요청 20개를 동시에', MODEL_DOWN='모델이 멈춘 동안의 주문', MODEL_ERRORS='모델 오류와 재시도', RESTART='서버를 강제로 끈 뒤의 복구', PG_SILENT='결제사가 답하지 않을 때', DB_CUT='DB 연결이 끊기거나 멈출 때', AI_FLOOD='AI 요청 폭주 중의 주문', OPS_BURDEN='관제 화면을 켠 부담', RESTART_TOOL='도구가 조회하는 중에 강제 종료', METRICS_COST='지표 코드 자체의 부담')
KO = {f'{k}{n}': f'{ko}, 화면 {c}' for k, ko in (('browseP95Pct', '구경 p95 증가 (%)'), ('orderP95Pct', '주문 p95 증가 (%)'), ('perSecPct', '처리량 변화 (%)'), ('dbActive', '쓰는 DB 연결 최대'), ('dbWaiting', '연결을 기다린 요청 최대')) for n, c in (('None', '0개'), ('One', '1개'), ('Many', '5개'))} | dict(failed='실패한 업무', opsErrors='관제 요청 오류', buyers='동시 구매자', sold='팔린 수', soldOut='품절 안내', otherErrors='그 밖의 오류', stockNegative='재고 음수', duplicateOrders='중복 주문', duplicatePayments='중복 결제', slowestMs='가장 느린 응답 (ms)', orderSuccessPct='주문 성공률 (%)', p95Ratio='정상일 때의 몇 배 (p95)',
          unclosedRuns='닫히지 않은 AI 실행', doubleCost='비용 이중 정산', brokenRules='어긴 검사 규칙', aiBusyDuringOrders='주문이 끝날 때까지 막혀 있던 AI 실행', kills='강제 종료 횟수', closedWithinMin='AI 실행이 닫힌 시간 (분, 끈 때부터)', openCommitments='잘못 남은 재고 확보', missingReservations='비용이 빠진 실행', modelCalledAgain='다시 켠 뒤 모델을 또 부름',
          together='동시 요청', orders='주문', payments='결제', pgApprovals='결제사 승인', webhooks='웹훅 기록', aiRuns='AI 실행', modelCalls='모델 호출',
          unresolved='결과를 끝내 모르는 결제', wrongResult='결제사와 다르게 확정된 결제', recoverSec='다시 주문되기까지 (초)', failedDuring='장애 중 실패한 주문', aiWrong='AI 기록이 어긋난 종류', callsInFlight='끈 순간의 모델 호출', toolsInFlight='끈 순간의 도구 조회', toolsLeft='닫히지 않은 도구 조회', p95Pct='늘어난 p95 (%, 가장 나쁜 값)', noisePct='같은 조건끼리의 흔들림 (%)', validRounds='유효한 회 수', comparisons='쓴 비교 수', droppedComparisons='버린 비교 수', load1Max='컴퓨터 부하 최대', aiUnexpected='예상과 다르게 끝난 AI 묶음', aiFinished='주문하는 동안 끝난 AI 실행')
BLUE, ORANGE, TEAL = '#2563eb', '#c2410c', '#0f766e'; e = html.escape


def bars(rows, unit):
    """가로 막대. rows = [(이름, 값, 색)]. 길이는 0에서 시작한다"""
    if not rows: return '<p class="none">아직 재지 않음</p>'
    top = max(v for _, v, _ in rows) or 1; out = [f'<svg viewBox="0 0 720 {len(rows) * 30 + 6}" role="img" aria-label="{e(", ".join(f"{n} {v:,.0f}{unit}" for n, v, _ in rows))}">']
    for i, (n, v, c) in enumerate(rows): y = i * 30 + 4; out.append(f'<text x="210" y="{y + 15}" text-anchor="end">{e(n)}</text><rect x="220" y="{y}" width="{v / top * 390:.1f}" height="20" fill="{c}"/><text x="{226 + v / top * 390:.1f}" y="{y + 15}">{v:,.0f}{unit}</text>')
    return ''.join(out) + '</svg>'


def latest(w, block): f = sorted(glob.glob(f'{w}/{block}_*.json')); return json.load(open(f[-1])) if f else None


def pictures(w):
    out = []; d = latest(w, 'MODEL_DOWN')
    KIND = dict(normal=('AI 없음', BLUE), slow30=('모델 30초 지연', ORANGE), silent=('모델 무응답', TEAL)); rows = [(f'{i + 1}회 {KIND[x["arm"]][0]}', x['p95'], KIND[x['arm']][1]) for i, r in enumerate(d['rounds']) for x in r] if d else []
    out.append(('모델 장애 중 주문부터 결제까지 걸린 시간 (p95)', bars(rows, 'ms'), '')); d = latest(w, 'RACE')
    out.append(('마지막 재고 1개에 50명', bars([x for i, r in enumerate(d['rounds']) for x in ((f'{i + 1}회 구매 성공', r['sold'], BLUE), (f'{i + 1}회 품절 안내', r['soldOut'], ORANGE))] if d else [], '명'), '')); d = latest(w, 'RESTART')
    out.append(('서버를 끈 때부터 걸린 시간', bars([x for i, r in enumerate(d['rounds']) for x in ((f'{i + 1}회 다시 켜짐', r['upSec'], BLUE), (f'{i + 1}회 AI 실행 닫힘', r['closedMin'] * 60, ORANGE))] if d else [], '초'), '기준 420초')); d = latest(w, 'THREADS')
    for k, ko, u in (('perSecond', '초당 처리 수', '건'), ('peakPlatformThreads', '운영체제 스레드 최대', '개'), ('memoryPeakKb', '메모리 최대', 'MB')):
        g = {}; [g.setdefault((x['modelMs'], x['together'], x['mode']), []).append(x[k] / (1024 if k == 'memoryPeakKb' else 1)) for x in d or []]
        out.append((f'스레드 방식 비교: {ko}', bars([(f'동시 {n}, 대기 {ms / 1000:g}초, {"가상" if m == "virtual" else "플랫폼"}', statistics.median(v), BLUE if m == 'virtual' else ORANGE) for (ms, n, m), v in sorted(g.items())], u), '3회의 중앙값. 지금 서버의 AI 동시 실행은 8건까지라 30, 100은 한도를 올렸을 때의 값'))
    return out


def page(w):
    rows = [json.loads(l) for l in open(RESULT, encoding='utf-8')] if os.path.exists(RESULT) else []; last = {r['block']: r for r in rows}; out = []
    for b, ko in NAME.items():
        r = last.get(b)
        if not r: out.append(f'<section><h3>{ko} <span class="none">아직 재지 않음</span></h3></section>'); continue
        cells = ''.join(f'<tr><th scope="row">{e(KO.get(k, k))}</th><td>{v:,}</td></tr>' for k, v in r['values'].items()); fails = sum(x['block'] == b and x['result'] == 'FAIL' for x in rows)
        out.append(f'<section><h3>{ko} <span class="{r["result"]}">{dict(PASS="통과", UNDECIDED="판정 불가").get(r["result"], "기준에 못 미침")}</span></h3><table>{cells}</table><p class="src">{e(r["at"])} · 커밋 {e(r["commit"])} · {r["runs"]}회 중 가장 나쁜 값 · 모델: {e(r["model"])} · {e(r["note"])} · 자료 {e(r["evidence"])}{f" · 앞선 실패 기록 {fails}건" if fails else ""}</p></section>')
    pics = ''.join(f'<section class="wide"><h3>{e(t)}</h3>{s}<p class="src">{e(n)}</p></section>' for t, s, n in pictures(w))
    return f'''<!doctype html><html lang="ko"><meta charset="utf-8"><meta name="viewport" content="width=device-width"><title>장애·부하 시험 결과</title><style>
body{{font:15px/1.6 "Noto Sans KR",AppleGothic,sans-serif;margin:0 auto;max-width:1080px;padding:32px 20px;color:#1f2937;background:#f4f5f7}}main{{display:grid;grid-template-columns:repeat(auto-fit,minmax(320px,1fr));gap:16px}}section{{background:#fff;padding:18px 20px;border-radius:6px}}.wide{{grid-column:1/-1}}
h1{{font-size:26px;margin:0}}h3{{font-size:17px;margin:0 0 10px}}h3 span{{font-size:13px;margin-left:6px}}.PASS{{color:#0f766e}}.FAIL{{color:#b91c1c}}.none,.UNDECIDED{{color:#6b7280}}table{{width:100%;border-collapse:collapse}}th{{text-align:left;font-weight:400}}td{{text-align:right;font-variant-numeric:tabular-nums}}th,td{{border-top:1px solid #e5e7eb;padding:5px 0}}.src{{font-size:13px;color:#6b7280;margin:10px 0 0}}svg{{width:100%}}svg text{{font-size:13px;fill:#374151}}
</style><h1>장애·부하 시험 결과</h1><p>맥북 한 대(10코어, 메모리 16GB)의 격리 시험 환경에서 잰 값이며 운영 성능이 아닙니다. 모델과 결제사는 가짜입니다.</p><main>{"".join(out)}{pics}</main></html>'''


if __name__ == '__main__':
    f = sys.argv[2] if len(sys.argv) > 2 else sys.argv[1] + '/report.html'; open(f, 'w', encoding='utf-8').write(page(sys.argv[1])); print(f)
