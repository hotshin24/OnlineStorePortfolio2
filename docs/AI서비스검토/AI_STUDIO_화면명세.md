# AI STUDIO 메뉴와 허브, 관리자 AI 메뉴: 화면명세, 메뉴 구조, 태그 트리 (6번, 2026-12-25)

> **승인됨 (2026-12-25, 6번의 PDF 시안 기준).** 1쪽 C(이름 AI STUDIO), 2쪽 자리 2(PC는 상품 분류 줄의 끝), 3쪽 C(휴대폰은 오른쪽 위), 4~6쪽 허브, AI메뉴-4 A(관리자 세 그룹).
> **지금:** 가지 `s6-ai-studio`(12번 화면 `s12-ai12` 위)에 만들었고 **main에는 없다.** 가짜 응답 시험에서 고객 화면은 Chromium, Firefox, WebKit의 PC와 휴대폰 모두 통과했다(GitHub 51732186047). 관리자 메뉴의 시험(51732273853)은 아직 도는 중이다. 실제 AI로는 확인하지 않았다.
> 헤더 Ask 단추(IM-1001 A)를 바꾼다. 옆 서랍과 상품 상세의 Find my size는 그대로 쓴다.

## 1. 메뉴 구조

| 앱 | 자리 | 이름 | 주소 | 보이는 때 |
|---|---|---|---|---|
| 고객, 1024px부터 | 상품 분류 줄의 끝, 세로선 뒤 | AI STUDIO | `/ai-studio` | 화면 설정에서 연 서비스가 하나라도 있을 때 |
| 고객, 그 아래 | 오른쪽 위 줄의 맨 앞. 햄버거 메뉴에는 넣지 않음 | AI STUDIO | `/ai-studio` | 위와 같음 |

| 관리자 그룹 | 화면 | 주소 | 볼 수 있는 사람 (바꾸지 않음) |
|---|---|---|---|
| AI AGENTS | AI 업무 도우미 안내 (새 쪽) | `/ai/agents` | 쓸 수 있는 도우미가 하나라도 있는 관리자 |
| | 할인 시뮬레이터 | `/stats/simulator` | 매출 또는 상품 통계 조회 |
| | 운영 회의실 | `/ai/meeting` | 서버가 회의실을 열어 준 관리자 |
| | 설계·아키텍처 검토 | `/design-review` | 최고 관리자, 켠 서버에서만 |
| | 설계 문서 도우미 | `/ai/docs` | 서버가 그 도우미를 열어 준 관리자 |
| AI CONTROL CENTER | 관제센터 | `/ops-center/ai` | 최고 관리자 |
| | AI 사용량·비용 | `/ai/usage` | `SYS_AI` 조회 |
| AI LAB | 가상 고객 시험단 | `/ai/test-runs` | `SYS_AI` 조회 |
| | AI 쇼핑 대회 | `/ai/contests` | `SYS_AI` 조회 |

매출 분석, 가격 결재, 상품 등록, 표시·광고 점검, 매일 검증 해설은 지금처럼 각 업무 화면 안의 카드로 있고, 안내 쪽이 어디에 있는지 알려 준다. 볼 화면이 없는 그룹은 나오지 않는다. 홈의 [메뉴] 탭에도 같은 그룹이 나온다.

## 2. 허브의 다섯 서비스

| 서비스 | 하는 일 | 단추 | 여는 것 |
|---|---|---|---|
| AI Product Finder | 글로 찾기. 영어와 한국어 | Find products | 서랍의 Find products |
| AI Size Advisor | 치수 견주기. **우리 서버의 셈이고 치수는 AI로 가지 않는다.** 사이즈를 권하지 않는다 | Choose a product (링크) | `/category`. 상품 상세의 Find my size에서 견준다 |
| AI Stylist | 한 상품에 어울리는 코디 | Style an outfit | 서랍의 Style me |
| AI Visual Search | 사진과 비슷한 상품. 자른 부분을 보낼 때마다 동의 | Search with a photo | 서랍의 사진 고르기 |
| AI Voice Shopping | 한국어로 말하기, 또는 글로 쓰기 | Start talking | 서랍의 Shop by voice |

## 3. 열고 닫는 규칙

- 빌드할 때의 `NEXT_PUBLIC_AI_STUDIO` 하나로 정한다. 예: `find=demo`. **적지 않았거나 모르는 이름과 값이면 닫힌다.** 값이 비면 메뉴가 없고 `/ai-studio`는 404다. `NEXT_PUBLIC_AI_ASSISTANT=on`도 있어야 한다.
- 로그인한 회원에게는 **화면 설정과 서버의 도우미 목록에 모두 있는 것만** 단추가 나온다. 치수 비교만 예외로 로그인도 AI도 필요 없다.
- 설정에서 닫은 도우미는 서랍의 탭과 상품 상세의 단추에서도 빠진다.

| 표시 | 뜻 | 단추 |
|---|---|---|
| Available | 실제 AI 시험과 독립 확인을 통과함 (`open`). **지금 이렇게 쓸 수 있는 서비스는 없다** | 있음 |
| Demo | 가짜 모델로 답함 (`demo`). "Demo: Test answer (not a real AI)."를 함께 보임 | 있음 |
| Coming soon | 닫힘, 또는 서버가 열지 않음 | 없음. "Not available yet" |

28일 시연 사이트는 26일 판 위의 따로 만든 가지에서 `find=demo`만 켠다. 그 가지는 main에 합치지 않는다.

## 4. 상태

| 때 | 화면 |
|---|---|
| 로그인 확인 중, 서버 목록을 읽는 중 | 카드는 그대로 보이고 단추는 잠김 |
| 로그인하지 않고 누름 | 로그인 팝업 → 로그인하면 고른 서비스의 서랍이 열림. 주소의 표시(`?open=`)는 바로 지워 새로고침해도 다시 열리지 않음 |
| 서버 목록을 읽지 못함 | "We can't load AI services right now." AI 단추를 모두 뺌 |
| 서랍을 닫음 | 누른 단추로 초점이 돌아옴 |
| 검색 | 검색에 내지 않음 (noindex) |

## 5. 태그 트리

```
header (SiteHeader)
├ nav[aria-label="Account and bag"] > a "AI STUDIO"           AiStudioLink. 1024px부터 숨김. 지금 쪽이면 aria-current=page
└ nav#primary-nav[aria-label="Main"] > ul > li.studio > a     1024px부터만. 앞에 세로선

/ai-studio                                                    app/ai-studio/page.tsx
└ div.container.page
   ├ Breadcrumb(공용) Home / AI Studio
   ├ header.intro > h1 "AI Studio" + p
   ├ ol.flow[aria-label="How the services fit together"] > li ×4       휴대폰 2칸, 768px부터 4칸
   └ AiStudio (components/ai/AiStudio.tsx)
      ├ (읽지 못함) p.alert(공용)[role=alert]
      ├ ul.cards > li.card ×5                                  1칸 → 768px 2칸 → 1024px 5칸
      │  ├ span.tag  Available | Demo | Coming soon
      │  ├ h2 이름 · p 하는 일 · ol > li ×3 차례
      │  └ button.action(공용 btn dark)[aria-haspopup=dialog] | a.action (Size) | p.off "Not available yet"
      ├ p.demo "Demo: Test answer (not a real AI)."             Demo가 있을 때
      └ p.notes 로그인, AI의 실수, 30일 뒤 지움, 사진은 저장하지 않음

dialog (AiDrawer)  h2 "Shopping assistant" → "AI Studio". 나머지는 그대로

관리자 nav "관리자 메뉴" > section(그룹) > h2 > button[aria-expanded] + ul > li > a      config/aiMenu.ts
/ai/agents  h1 "AI 업무 도우미 안내" · p.notice(공용) · table(공용) 도우미 · 하는 일 · 있는 곳
```

새 파일: `config/aiStudio.ts`, `AiStudioLink.tsx`, `AiStudio.tsx`, `AiStudio.module.css`, 관리자 `config/aiMenu.ts`, `AiAgentsPage.tsx`. 색, 간격, 글자 크기는 `tokens.css`, 단추와 안내 상자는 공용 부품이다. API, 권한, DB는 바꾸지 않았다.
