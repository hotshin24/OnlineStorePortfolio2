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

## 결과를 적는 두 파일

| 파일 | 무엇을 | 읽는 곳 |
|---|---|---|
| `docs/아키텍처고도화/시험결과_14번.jsonl` | 제품에 대해 말할 수 있는 회만: `PASS`, `FAIL`, `UNDECIDED` | 13번 관제 API, 4번 `talk.py`, `report.py` |
| `docs/아키텍처고도화/시험기록_14번.jsonl` | **모든 회.** 통과, 실패, 판정 불가, 무효, 중단, 시연 | 사람이 볼 때만 |

| 말 | 값 | 뜻 | 결과 파일 | 원본 기록 |
|---|---|---|---|---|
| 통과(검증 완료) | `PASS` | 실제 시간으로 쟀고 기준을 모두 지킴 | 적음 | 적음 |
| 실패(기준 미달) | `FAIL` | 쟀고 기준에 못 미침. 숨기지 않음 | 적음 | 적음 |
| 판정 불가 | `UNDECIDED` | 쟀으나 흔들림이 커서 가릴 수 없음 | 적음 | 적음 |
| 무효 | `VOID` | 시험 조건이 안 만들어졌거나 도구가 중간에 멈춤. 제품에 대해 아무 말도 못 함 | 적지 않음 | 회차와 까닭을 적음 |
| 미검증 | 줄이 없음 | 결과 파일에 그 시험의 줄이 없음 | - | - |

원본 기록의 칸: `no`(그 시험의 회차), `block`, `verdict`, `why`, `demo`(시연으로 돌린 회), `at`, `seconds`, `commit`, `rounds`, `load1`, `evidence`(작업 폴더의 파일), `command`(다시 돌릴 명령). 재지 않은 칸은 `null`이다. 줄은 지우거나 고치지 않는다.

## 그림 자료

`report.py`가 작업 폴더에 `report.html`과 `pictures.json`을 만든다. 발표 그림은 `pictures.json`만 보고 그린다.

```
{"made":"만든 시각","pictures":[{"id":"modelDown","title":"제목","unit":"ms","status":"검증 완료|기준 미달|판정 불가|측정함|미검증",
  "at":"잰 때","commit":"8자","runs":2,"model":"가짜 모델","source":"원본 파일","note":"기준과 덧붙일 말","bars":[{"name":"막대 이름","value":1.0,"series":"색을 가르는 이름"}]}]}
```

결과가 없으면 `status`가 `미검증`이고 `bars`가 비어 있다. 결과 줄이 가리키는 원본 파일만 그리므로 무효인 회나 시연으로 돌린 회는 나오지 않는다. 스레드 비교는 통과 기준이 없어 `측정함`이다. 교착은 결과 줄의 `block`이 `DEADLOCK`이고 `values`는 `deadlocksBefore`, `deadlocksAfter`, `errors500Before`, `errors500After`, `brokenRules`다.
