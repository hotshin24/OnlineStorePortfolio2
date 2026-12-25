# AI 가상 고객 시험(#11-A)과 시연 질문 도구 (4번 세션)

설계와 판정 기준: `docs/AI가상고객_시험설계.md`. 시연 질문 57개와 정답: `docs/AI시연_질문과정답.md`. 27일 보고 양식: `docs/AI가상고객_시연보고.md`.
기록·백업·코드 복사본은 저장소 밖 `~/OnlineStorePortfolio2-data/2026-12-24_ai_scenarios/vc/`(`VC_DATA`로 바꿈).

| 파일 | 하는 일 |
|---|---|
| `customer.mjs` | 가상 고객 한 명: 격리 확인 → 장부 → 시작 조건 → 진행 → 정답 확인 → 기록 |
| `runner.mjs`, `screen.js` | 화면 요약과 행동 수행. `engine.mjs` 엔진 연결, `api.mjs` 회원·주문·출고 준비, `scripts/` AI 없는 대본 |
| `verdict.mjs`, `verify.py`, `ledger.py` | 판정, DB 정답 확인(불변식 11개), 시험 번호 장부 |
| `scrub.mjs`, `view.mjs` | 기록 가림과 남은 것 검사, 관리자 화면용 `view.json` |
| `guard.sh`, `db.sh`, `env.sh` | 격리 확인, 전용 DB 준비·저장·되돌리기 |
| `cases.py`, `fill.py`, `fill_lib.py`, `PREP.md`, `DENY.md`, `DATA.md` | 시연 질문, 정답 채우기, 시연 준비, 권한 거부 사례, 시험 데이터 |

## 자체 시험 (Docker·DB·모델 없음, 함께 돌려도 됨)
`node runner_test.mjs` · `node engine_test.mjs` · `node verdict_test.mjs` · `node integration_test.mjs` · `python3 ledger.py` · `python3 verify.py --check` · `python3 fill.py --check` · `python3 grade_test.py` · `python3 toolcheck.py --test` · `python3 voice.py --test` · `python3 newcheck.py --test` · `python3 contest.py --test` · `python3 board.py --test` · `python3 chain.py --test` · `python3 talk.py --test` · `bash guard_test.sh`

## 재개 순서
0. **한 번에 돌리기**: 차례표를 잡고 `bash round.sh <커밋> front`. 띄우기부터 정리까지 하고 `<VC_DATA>/night/<커밋>/summary.md`에 적는다. 아래는 하나씩 할 때의 순서다.
1. 1번의 "시작 가능"을 받고 `<VC_DATA>/GO`를 만든다(받기 전에는 만들지 않는다). 내장 디스크 여유 15GB 이상, 포트 3337·8289·3289가 비었는지 확인한다.
2. `bash db.sh up <커밋>` → 준비가 끝나면 기준 DB가 저장된다. V28 시드가 있으면 AI 예산 정책값을 고객 0, 관리자 0, 시험 2, 전체 2로 넣은 뒤 `bash db.sh save`를 다시 한다.
   - **맨 먼저 `bash db.sh envcheck`**: 켜진 백엔드가 기준 커밋 번호(`SHOP_AI_APPLICATION_VERSION`)를 실제로 받았는지 본다. 다르면 시험하지 않는다. AI 실행을 하나 한 뒤에는 설정 버전 행의 앱 버전도 같은지 본다.
   - 이어서 `node crosscheck.mjs`: 정답과 기존 API 대조. 무엇을 비교하는지는 `node crosscheck.mjs --plan`(DB 없음).
   - **#19·#4 확인 차례(12-24 확정)**: `bash toolcheck.sh`(도구를 권한 관문까지 거쳐 직접 불러 정답 SQL과 비교. 가짜 모델은 인자 없는 도구 셋만 부르므로 API로는 `batch_run` 등을 볼 수 없다. 결과 `out/tools/result.md`) → `node aiflow.mjs`(설정 버전 사용 시작, 접수부터 저장, 거절, 취소, 업무 자료 그대로인지). 새 커밋이면 앞의 `<VC_DATA>/src`를 `src_<커밋>`으로 이름을 바꾸고 `up`부터 한다.
   - `toolcheck.sh` 앞에 `node stats_prep.mjs`를 한 번 돌린다. 새 DB에는 매일 도는 매출 집계가 없다. 2026-12-24 커밋 e19094a5에서 48개 중 47개 일치, `aiflow.mjs` 모두 통과(가짜 모델).
   - 백엔드는 `SHOP_AI_MODEL_MODE=FAKE`로 뜬다. 정하지 않으면 AI가 꺼진 채로 뜬다. 127.0.0.1로만 열린다.
3. `bash db.sh front` → AI 없는 대본: `node customer.mjs r01-P1-S01-1 --script scripts/S01.json` (S07, S05 차례). 세 대본은 12-24에 커밋 9309c231의 실제 화면에서 맞췄다(PC·휴대폰 크기). 화면이 바뀌면 `VC_SHOW=1`로 단계마다 요약을 본다. `node summary_check.mjs`는 요약이 상품을 빠뜨리지 않는지 상품 API와 대조한다.
4. 출고·배송 준비(`api.mjs`의 `ship`, `deliver`)도 `node prep_check.mjs ship`으로 확인한다(약 1분, 계약 서면 알림을 기다리는 시간). 27일 전 필수 6건에는 쓰지 않는다.
5. 가짜 모델: `node vcflow.mjs`(고객 화면까지 켠 뒤. `round.sh <커밋> front`에 들어 있음). 한 명 → 네 명 동시 → 다섯째 거절 → 취소, 비용 합, 주문 0건, 대회 자료, 시험 결과 조회 API를 본다. 가짜 모델은 세 번째 단계에서 끝났다고 하므로 판정은 "모델 실수"가 맞다. **2026-12-24 밤에 만들었고 실제 DB에서는 아직 안 돌렸다.** 상한과 예산 부족은 여기서 보지 않는다. 한 명만: `VC_MODEL=fake node customer.mjs r02-… --engine <부모 실행 번호>`
6. 유료: 1번이 허가한 시험 번호·모델·금액만 `<VC_DATA>/PAID_OK`에 한 줄씩 적는다(`r03-P1-S01-1 claude-haiku-5-5 0.019`). 키는 환경변수로만 주고 `bash db.sh stop` → `bash db.sh start paid`.
7. 묶음이 끝나면 `bash db.sh stop` → `bash db.sh restore` → `bash db.sh start`. 모두 끝나면 `bash db.sh down`.
8. 업무 정확성(에이전트 9개): 질문 101개, 유형 8가지가 `cases.py`·`cases_ext.py`에 있다. shop-vc를 새로 띄운 뒤 `node crosscheck.mjs`로 정답 조회와 기존 API의 값이 같은지 먼저 보고, 답을 한 줄씩 결과 파일에 모아 `python3 grade.py <결과.jsonl> --out <표.md>`로 채점한다. READ는 사람이 읽는다. 틀린 까닭은 [도구 값](도구 주인), [문장](7번), [실행](3번)으로 나뉘고, [도구 값]은 모델이 고른 인자를 보고 확정한다.
9. 시연용 커밋: `bash db.sh up <기준 커밋>`이 복사본의 모든 파일을 그 커밋과 대조하고 `out/version.txt`에 적는다. 백엔드에는 `SHOP_AI_APPLICATION_VERSION`으로 커밋 번호가 간다.
10. 27일: `python3 fill.py --run`으로 정답을 다시 채우고, 가격 결재 요청을 새로 만들고(`PREP.md`), 보고 양식을 채운다.

## 차례를 잡기 전
`bash pre.sh origin/main` (Docker 없음, 2~3분): 디스크, 포트, 자체 시험, 표·칸 이름, 서버와 `VcToolDump` 컴파일, 고객 앱 꾸러미. 막히면 차례를 잡지 않는다. 같은 커밋이면 `round.sh`가 이 복사본을 그대로 쓴다.

## 결과를 모으고 발표로 잇기
- `python3 board.py add <VC_DATA>/night/<커밋>` → `python3 board.py doc`: 도구, 업무, 권한, 무결성, 실제 모델로 나눈 `docs/AI검증_결과구분표.md`. 사용자 승인과 1번의 L4 판정은 `approved.tsv`에 답이 있을 때만 적는다.
- `python3 talk.py`: 발표에 넣을 수 있는 토막과 "완료"라고 말할 수 있는 서비스. 13번·14번 결과 양식은 `docs/AI발표시연_시스템고도화.md` 3장.
- `python3 chain.py judge <흐름.json>`: 서비스 둘 이상이 이어지는 흐름의 공통 판정 10가지. 서비스가 무엇을 하는지는 정하지 않는다. 승인된 서비스부터 흐름 자료를 만든다.
- 서비스가 승인되면: ① `approved.tsv`에 결정 번호 ② 그 서비스의 질문과 정답(`cases*.py`)과 완료 기준을 검토서에 맞춤 ③ `fill.py --run` ④ `chain.py`의 해당 흐름 ⑤ `talk.py`.

## 상품 찾기 평가 질문 (AI-103~AI-112)
`finder.py`: 새 공개 12개와 저장소 밖 비공개 10개. `truth [--hidden]` → `grade <답.jsonl> [--hidden]`. 비공개 파일은 `finder.py hash`로 바뀌지 않았는지 먼저 본다. **7번에게 내용을 보이지 않는다.** 대화 흐름과 단추는 `finder_flow.py`, 이름을 가린 추천 비교는 `blind.py`(질문은 비공개). 시험 결과를 전할 때도 비공개 질문은 번호와 틀린 종류만 적는다.

## 음성 쇼핑·주문 도우미
대본과 시험 목록은 `docs/AI음성쇼핑_시험대본.md`(`python3 voice.py doc`이 만듦). 정답은 `node voice_truth.mjs <truth.json>`, 판정은 `python3 voice.py count|expect0|expect1`(DB의 행 수). 화면 연결 전이라 아직 돌리지 않았다.

## 고치고 올리는 곳 (2026-12-24 규칙)
공용 폴더에서는 커밋하지 않는다. 4번의 작업 트리는 `~/OnlineStorePortfolio2-data/s4-wt`(브랜치 `s4-ai-verify`). `git fetch` → `git rebase origin/main` → 자체 시험 → `git push origin HEAD:main`. 규칙: `docs/작업규칙_공용폴더와_브랜치.md`

## 유료 모델 시험 (승인 뒤에만)

개인정보 막기가 평범한 질문까지 막지 않는지는 `python3 body_check.py run <커밋>`으로 먼저 본다(막히면 안 되는 글 `body_ok.txt`). `paid_run.mjs`가 질문을 하나 보내고 `paid_judge.py`가 바로 채점한다. 멈추는 조건은 `docs/AI유료시험_승인표.md` 5장이다. 첫 질문 뒤에는 늘 멈추고, 사람이 Console과 견준 내용을 `confirm`으로 남겨야 둘째로 간다. 결과를 모르는 질문은 다시 보내지 않는다. 유료는 1번이 쓴 `PAID_OK`, 낮춘 하루 한도, 실제로 답한 모델 이름이 모두 맞아야 한다. 자체 시험: `node paid_run.mjs test`, `python3 -B paid_judge.py --test`. **실제 서버와 가짜 모델로 도는 시험은 아직 하지 않았다.**

## 유료 시험의 문과 연습 (paid_gate.mjs)

백엔드가 업체에 보내는 글은 모두 `paid_gate.mjs`(127.0.0.1:8398)를 지난다. 보내기 전에 글을 `vc/out/paid_sent_<방식>.jsonl`에 남기고(키와 머리글은 적지 않음, 본인만 읽음), 다음이면 밖으로 보내지 않고 닫는다: 이메일·전화번호·카드번호 모양, 승인한 모델이 아님, 호출 64번, 금액 $0.0416. 한 번 닫히면 다시 켜도 닫힌 채다. 모양 검사라 이름과 주소는 잡지 못한다.

연습(돈이 들지 않고 밖으로 나가지 않음):

1. `node paid_gate.mjs stub ok` (업체인 척하는 서버와 문)
2. `db.sh start rehearsal` (유료 방식 그대로 켜고, 하루 비용 한도 넷을 $0.0416으로 낮춘 뒤 다시 읽어 확인)
3. `node paid_run.mjs use 1 --rehearsal` (최고 관리자로 상품 찾기 설정을 쓰기 시작한다. 빠뜨리면 질문을 보내기 전에 멈춘다)
4. `node paid_run.mjs run 1 --rehearsal` → 첫 질문 뒤 멈춤 → `confirm` → 이어서

멈추는지는 `stub junk`(형식이 틀린 답), `stub model`(다른 모델), `stub dear`(비싼 답)로 본다. 실제 유료는 `paid_gate.mjs real`과 `db.sh start paid`이고, 1번이 적은 `PAID_OK`가 없으면 둘 다 켜지지 않는다.
