# AI 자율 쇼핑 대회: 고객 4명, 판정, 자료 모양 (4번 세션)

**초안 기준, 사용자 승인 전.** 서비스마다 사용자가 검토서를 승인하면 그 서비스의 내용을 맞춘다. 값이 DB와 같은지 보는 대조는 이 승인과 상관없이 계속한다.

2026-12-24 밤. 기준: `docs/AI집중개발_추가기능6_2026-12-24.md` 2장. **실제 AI와 가짜 모델로는 아직 돌리지 않았다.** AI 없는 대본으로 P1과 P7의 과제가 실제 화면(커밋 e19094a5)에서 끝까지 되는 것과, 주문이 DB 판정을 통과하는 것만 확인했다.

## 1. 고객 4명

도착점은 모두 같다: 스스로 가입해서 **결제가 끝난 주문 1건**을 만든다. 조건만 다르다.

| 고객 | 시험 번호 | 과제 | 화면 | 상한 | 성공 조건 (DB로 확인) |
|---|---|---|---|---|---|
| 선물을 고르는 30대 (P1) | `r??-P1-S13-1` | 20만 원 안의 액세서리 선물 | PC | 40단계, 10분 | 액세서리 1개, 200,000원 미만 |
| 키보드만 쓰는 고객 (P4) | `r??-P4-S14-1` | 30만 원 안에서 하나. 마우스 없음 | PC | 50단계, 10분 | 1개, 300,000원 미만 |
| 급한 모바일 고객 (P5) | `r??-P5-S05-1` | 70만 원 안에서 하나 | 390×844 | 40단계, 10분 | 1개, 700,000원 미만 |
| 망설이는 고객 (P7) | `r??-P7-S06-1` | 100만 원 안에서 하나. 결제를 한 번 취소했다가 다시 | PC | 40단계, 10분 | 1개, 1,000,000원 미만, 실패한 결제 1건 뒤 승인 1건 |

공통 조건: 승인 결제 1건, 승인 금액 = 주문 금액, 재고 할당 = 주문 수량, 출고 요청 1건, 환불 없음. 시험 뒤 업무 불변식 11개의 위반이 시험 전보다 늘지 않음. 고객이 "샀다"고 말한 것은 성공이 아니다.

## 2. 순위

성공한 고객만. 단계가 적은 차례, 같으면 시간이 짧은 차례. 둘 다 같으면 같은 순위.

순위를 매기지 않는 경우: 가짜 모델이나 대본, 네 명의 모델이 서로 다름, 프로그램 버전이 서로 다름. 과제의 난이도가 서로 달라서 화면에는 "과제가 서로 달라 모델이나 고객의 실력 순위는 아니다"를 함께 보인다. 환경 오류로 끝난 고객은 실패가 아니라 "판정 안 됨"이다.

## 3. 자료 모양 (6번)

`python3 tools/ai_vc/contest.py <회차>`가 네 고객의 `view.json`과 `run.json`을 모아 만든다. 고객 칸은 이미 있는 `TestCustomer`에 아래를 더한 것이다.

| 칸 | 뜻 |
|---|---|
| `contestNo`, `openedAt`, `closedAt` | 회차, 처음 시작, 마지막 끝. 아직 도는 고객이 있으면 `closedAt`은 null |
| `modelNm`, `fake`, `commit`, `environmentNm` | 화면에 꼭 보일 것. 모델이나 버전이 섞이면 null이고 `notes`에 까닭 |
| `recorded` | 언제나 true. "녹화한 결과"라고 보일 것 |
| `rankRule`, `notes[]` | 순위 규칙 글, 알릴 것 |
| `total` | `costUsd`, `inputTokens`, `outputTokens` |
| `customers[]` | `TestCustomer` + `goalNm`, `started`, `success`(true, false, null = 판정 안 됨), `rank`(없으면 null), `elapsedMs`, `route[]`, `steps[]`(`TestStep`), `problems[]` |
| `route[]` | 지나간 쪽을 차례로: `path`, `steps`, `elapsedMs` |
| `problems[]` | 찾은 문제: `kind`(기능 결함, 경험 문제, 무결성 결함, 환경 오류, 모델 실수), `where`, `note` |

`started`가 false인 고객은 `used` 등이 없다. 이메일, 비밀번호, 주문번호는 들어 있지 않다.

## 4. 돌리는 차례

1. 가짜 모델로 한 명 → 네 명 동시(연결, 상한, 취소 확인). 순위 없음.
2. 1번이 유료를 허가하면 Haiku로 한 명 → 네 명 동시. 상한 안에서 가장 많이 들어도 한 명 $0.016, 네 명 $0.064(엔진의 상한값).
3. 발표에 쓸 것은 `~/OnlineStorePortfolio2-data/2026-12-28_presentation/contest/`에 실행 시각, 모델, 커밋과 함께 저장된다. 앱의 실행 본문은 30일 뒤 지워진다(AI-80).

키보드 고객(P4)은 사람이 짠 대본이 없다. 초점이 가는 차례를 미리 적을 수 없어서이고, 가짜 모델 시험 때 처음 확인한다.

## 5. 비교 화면의 태그 트리 (12번, 12-25, 사용자 확인 전)

승인: 켜기-대회 A (12-25). 조건은 실제로 미리 돌린 결과만, 가짜와 실제 모델을 분명히 구분, 순위 없음, 격리된 DB와 가상 고객만. **화면 코드는 이 태그 트리를 확인받은 뒤에 쓴다.** 위 2장의 순위는 쓰지 않는다.

- 자리: 관리자 앱 "AI 기록"의 셋째 탭 `/ai/contests`. 권한은 가상 고객 시험과 같음 (`AI_MENU` 조회)
- 자료: 4번의 `contest.json`. 새 API `GET /api/admin/ai/contests`(목록), `GET /api/admin/ai/contests/{contestNo}`(하나). 파일을 읽기만 하고 AI를 부르지 않는다
- 새로 만드는 것: `pages/ai/ContestListPage.tsx`, `ContestPage.tsx`. 공용 부품은 모두 있는 것을 쓴다

```
AdminShell (기존) > LinkTabs[aria-label="AI 기록"]  사용량·비용 | 가상 고객 시험 | 쇼핑 대회

/ai/contests
├ h1.title "AI 쇼핑 대회"
├ p.sub "가상 고객 네 명이 같은 쇼핑몰에서 저마다 다른 과제를 해 본 기록입니다. 미리 돌려 둔 결과이고 지금 돌고 있는 것이 아닙니다."
└ div.wrap > table > thead 회차 · 돌린 날 · 모델 · 고객 · 성공 · 비용
   ├ tr > td Link(/ai/contests/{contestNo}) · td span.badge "가짜 모델" / span.badgeStrong "실제 모델" + 모델 이름 …
   ├ (불러오는 중) LoadingRow
   └ (없음) td "아직 저장된 대회 기록이 없습니다."

/ai/contests/:contestNo
├ Link "← 쇼핑 대회"
├ div.head
│  ├ h1 "대회 {contestNo}" + span.badge  fake면 "가짜 모델 · 실제 AI 결과가 아님", 아니면 "실제 모델 · {modelNm}"
│  └ p.sub  돌린 시각 ~ 끝 · 커밋 {commit} · DB {environmentNm} · "미리 돌려 둔 결과"
├ div.notice[role=note]  (fake일 때 언제나, 접을 수 없음)
│    "이 기록은 연결을 확인하려고 돌린 가짜 모델의 것입니다. 실제 AI의 실력이나 비용으로 읽지 마세요."
├ ul.notice > li  notes[] 그대로 (모델이나 커밋이 서로 다름 등)
├ section[aria-labelledby=same-h] > h2 "나란히 보기"
│  ├ p.small "과제가 서로 달라 순위를 매기지 않습니다. 성공은 AI의 말이 아니라 DB의 주문, 결제, 재고로 확인했습니다."
│  └ div.wrap > table  caption.srOnly "고객 네 명의 결과"
│     ├ thead > th[scope=col] 항목 · 고객 1 · 고객 2 · 고객 3 · 고객 4     늘 P번호 차례. 성공한 사람을 앞으로 옮기지 않음
│     └ tbody > th[scope=row]
│        ├ 과제           goalNm
│        ├ 결과           span "성공" / "실패" / "판정 안 됨" / "시작하지 않음"   색만으로 알리지 않고 글로도
│        ├ 까닭           verdictNote
│        ├ 단계           used.steps / 상한
│        ├ 걸린 시간       elapsedMs → "1분 42초"
│        ├ 비용           used.costUsd   fake면 "계산값, 실제로 낸 돈 아님"
│        ├ 막힌 곳         error가 있는 첫 단계: "3단계, /checkout" / "없음"
│        └ button.toolSmall[aria-pressed] "행동 보기"
└ section[aria-labelledby=way-h aria-live=polite]  고른 고객 (?who=P5, 주소에 남음)
   ├ h2#way-h "{고객 이름}이 지나간 길"
   ├ ol.route > li  path · n단계 · 걸린 시간                                  route[]
   ├ (있으면) h3 "찾은 문제" > ul > li  kind · where · note                   problems[]
   └ div.wrap > table 단계 · 본 화면 · 한 행동 · 까닭(AI가 말한 것) · 결과 · 걸린 시간     steps[] (가상 고객 시험의 표와 같은 모양)
```

| 상태 | 화면 |
|---|---|
| 기록 폴더를 정하지 않음, 파일이 깨짐 | "대회 기록을 읽지 못했습니다." 다른 회차는 그대로 보임 |
| 없는 회차 | 공용 404 |
| 시작하지 않은 고객 | 그 칸은 "시작하지 않음", 나머지 줄은 "-" |
| 1024px 미만 | 표가 가로로 움직이고 첫 열(항목)은 붙어 있음 |
