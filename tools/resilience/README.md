# 장애·복구·동시성 시험 도구 (14번 세션)

격리 DB `shop-chaos`(3367)에서만 돈다. 모델과 결제사는 가짜이고 유료 호출은 없다. 운영 코드에는 장애를 켜는 기능이 없다: 장애는 모두 앱 바깥에서 넣는다.

```
bash tools/resilience/chaos.sh round 45 "F2, F3, F7, F8" run RACE DUPLICATE MODEL_ERRORS MODEL_DOWN
```
`round`가 차례 잡기, 준비, 시험, 정리, 차례 놓기를 모두 한다. 중간에 실패하거나 끊겨도 `shop-chaos`와 자기가 띄운 것만 내리고 차례를 놓는다(가짜 docker로 시험함). `run` 자리에 `demo`를 쓰면 한 회만 돌고 결과 파일에 적지 않는다. 나눠 쓸 때는 `up`, `run`, `down`.

`up`과 `run`은 차례표가 14번일 때만 돈다. 결과: `docs/아키텍처고도화/시험결과_14번.jsonl`(한 줄씩), 자세한 자료와 그림 `~/OnlineStorePortfolio2-data/s14/run/`(`report.html`).

| 시나리오 | 무엇 | 계획서 |
|---|---|---|
| `RACE` | 마지막 재고 1개에 50명 | F8 |
| `DUPLICATE` | 같은 주문·결제·승인·웹훅·AI 요청 20개를 동시에 | F7 |
| `MODEL_DOWN` | 정상 → 30초 지연 → 정상 → 답 없음 → 정상, 2회. 앞뒤 정상 p95가 20% 넘게 다르면 그 비교는 버리고, 2회가 유효하지 않으면 판정 불가 | F1, F3 |
| `MODEL_ERRORS` | 429, 529, 500, 답 없이 끊김의 재시도와 비용, 5초 늦음 | F1, F2, F3 |
| `PG_SILENT` | 결제사가 답하지 않음 | F4 |
| `DB_CUT` | DB 연결 끊김, 멈춤, 지연 | F5 |
| `RESTART` | 주문·결제·AI가 진행 중일 때 `kill -9` | F6 |
| `RESTART_TOOL` | AI 도구가 DB를 조회하는 중에 `kill -9` 한 번, 약 8분 | F6 |
| `AI_FLOOD` | AI 요청 폭주와 주문 | F9 |
| `METRICS_COST` | 지표 코드를 넣기 전 커밋과 뒤 커밋의 일반 업무. 먼저 `chaos.sh sides ac4139dc ad639413` (약 12분) | 6장 |
| `OPS_BURDEN` | 관제 화면 0개, 1개, 5개를 연 동안의 일반 업무 (13번 코드가 든 커밋에서만) | 6장 |

| 파일 | 하는 일 |
|---|---|
| `fake_model.py` | 가짜 모델 8497. 5번의 `fake_llm.py`를 복사하고 답 모양만 바꿈 |
| `fake_pg.py` | 서버 밖 가짜 결제사 8498. 서버를 꺼도 승인 장부가 남는다 |
| `db_proxy.py` | 앱과 DB 사이의 중계 3368. 끊기, 멈추기, 늦추기. 3367 말고는 거절한다 |
| `checks.py`, `ai_rules.sql` | 결제사 장부와 DB 대조, 주문·결제·재고·AI 규칙 (5번 것을 옮김) |
| `scenarios.py`, `shop.py`, `report.py` | 시나리오와 판정, API 호출, 그림 |
| `thread_compare.py` | 플랫폼 스레드와 가상 스레드 비교. DB 없음 |
| `test_tools.py` | 자체 시험. Docker 없음: `python3 -B test_tools.py` |

서버는 `backend/src/test/java/com/shop/resilience/ChaosServer`가 실제 앱을 띄우고 모델과 결제사의 주소만 가짜로 바꾼 것이다. DB가 3367·3368이 아니거나 실제 모델 키가 있으면 켜지지 않는다.

서버가 켜질 때 `run/probe.jsonl`에 0.25초마다 연결 풀(쓰는 수, 기다리는 수), 요청 스레드, CPU, GC, AI의 DB 조회 수를 적는다. 느려졌을 때 어디서 기다렸는지 보는 자료다.
`ai_rules.sql`은 5번의 `perf_session5/ai_2026-12-24/ai_db_checks.sql` 사본이다(12-24 21시 판). 5번이 고치면 다시 복사한다.

결과 줄의 `accelerated`는 만료나 간격을 실제보다 앞당겼는지다. 여기의 시나리오는 모두 실제 시간이라 `false`다. 결제 조회 배치는 정기 작업을 끈 채 실제 간격(1분)대로 손으로 부른다.

결과 줄의 `result`는 `PASS`, `FAIL`(기준 미달), `UNDECIDED`(재긴 했으나 가릴 수 없음)다. 시험 조건이 만들어지지 않은 회(끈 순간에 도는 것이 없었음 등)는 아무것도 말해 주지 않으므로 적지 않는다.
