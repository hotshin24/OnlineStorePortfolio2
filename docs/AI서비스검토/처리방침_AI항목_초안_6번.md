# 처리방침에 넣을 AI 항목 [초안] (6번 세션, 2026-12-24)

**공개 전.** 1번이 사용자에게 보여 확인받은 뒤에만 `frontend/customer/src/config/legal.ts`에 넣는다(기한 26일 정오). 넣을 때는 AI 스위치가 켜졌을 때만 보이게 한다.

## 1. 문안

**(1) 새 절 "Shopping assistant (AI)"**

> The shopping assistant is optional and is available only to signed-in members. Answers are written by an AI model and can be wrong, so please check the product page before you buy. It cannot place orders or make payments.
>
> To answer you, we send the following to our AI provider, Anthropic, PBC:
> - your question, and up to three earlier questions and answers from the same chat
> - the page you asked from, and the item shown on it
> - product information from our shop that is needed for the answer
> - your photo, if you add one. We make a smaller copy without location data and do not store the photo. `[이미지 검색을 켤 때만]`
>
> We do not add your name, mobile number, email address, delivery address or member number to what we send. Please do not type personal details into the chat, because we send your question as you wrote it.
>
> We keep your questions and our answers encrypted for 30 days and then delete them. Encrypted backup records are removed within a further 30 days.

**(2) "Transfer of your information outside Korea" 절에 더할 표**

| Item | Details |
|---|---|
| Recipient | Anthropic, PBC (United States), privacy@anthropic.com |
| Information | The information listed under "Shopping assistant (AI)" |
| Country | Stored in the United States. Processing may take place in the United States, Europe, Asia or Australia |
| When and how | Each time you send a question, over an encrypted connection |
| Purpose | To write the answer to your question. It is not used to train AI models |
| Retention | Deleted within 30 days. Content flagged as breaking the provider's usage policy may be kept for up to 2 years, and longer where the law requires it |
| How to refuse | Do not use the shopping assistant. You can use every other part of the Site as usual |

## 2. 함께 고쳐야 하는 지금 문장

지금 처리방침은 "We transfer information outside Korea **only if you give a separate, optional consent.**"라고 적고 있다. AI 항목만 더하면 서로 어긋난다. 어떻게 고칠지는 4장의 질문에 달려 있다.

## 3. 근거

**업체 공식 문서 (2026-12-24에 열어 확인)**

| 적은 것 | 문서 | 문서의 날짜 |
|---|---|---|
| API의 질문과 답은 30일 안에 자동 삭제. 예외: 정책 위반으로 표시된 것 2년까지(분류 점수는 7년까지), 법에 따른 보관, 따로 정한 계약 | privacy.claude.com "How long do you store my organization's data?" (7996866) | 2026-07-01 |
| 상업용 API의 질문과 답은 기본으로 학습에 쓰지 않음. 우리가 피드백으로 보낸 것은 예외 | privacy.claude.com "Is my data used for model training?" (7996868), Commercial Terms B절 | 2026-08-18, 2025-06-17 시행 |
| 저장은 미국. 처리는 기본으로 미국, 유럽, 아시아, 호주의 일부 나라로 갈 수 있음 | privacy.claude.com "Where are your servers located?" (7996890) | 2026-06-15 |
| 요청에 `inference_geo: "us"`를 주면 미국에서만 처리(값 1.1배, Haiku 5.5 지원) | platform.claude.com "Data residency" | 날짜 없음 |
| 유럽경제지역, 스위스, 영국 밖의 고객은 Anthropic, PBC와 계약 | Commercial Terms 머리말 | 2025-06-17 시행 |
| 연락처 privacy@anthropic.com | Anthropic Privacy Policy. 이 방침은 업체가 기업 고객을 대신해 처리하는 자료에는 적용되지 않는다고 밝힘 | 2026-12-10 시행 |

**우리 코드에서 확인한 것 (`main` 90dcf7ea)**

| 적은 것 | 근거 |
|---|---|
| 앞 대화 3개까지 함께 보냄, 화면 이름과 품번을 붙임 | `AiRunService.prompt()` |
| 이름, 연락처, 주소, 회원 번호를 붙이지 않음 | `AnthropicModelClient.params()`가 보내는 것은 지시문, 대화, 도구 목록, 답 형식뿐. 업체의 사용자 식별 칸(`metadata`)도 쓰지 않음. 고객 도우미 둘의 도구는 상품만 읽음 |
| 사진은 줄여서 다시 그리고 저장하지 않음 | `AiImage` |

코드를 읽은 것이고, 실제 업체로 나가는 요청을 잡아 본 것은 아니다. 첫 유료 시험 때 5번이나 7번이 확인하면 좋다.

**확인되지 않아 적지 않은 것**
- 처리하는 나라의 정확한 이름. 업체는 지역까지만 밝힌다. 나라를 "United States" 하나로 적으려면 `inference_geo: "us"`를 켜야 한다(지금 코드는 주지 않음).
- 고객 질문을 실제로 처리하는 재위탁 업체. 목록은 있으나 어느 업체가 API 내용을 다루는지 적혀 있지 않다.
- 개인정보 보호법 28조의8에 이 문안이 충분한지 [확인 필요: 법무]. 2항이 요구하는 다섯 가지(항목 / 나라, 시기, 방법 / 받는 자와 연락처 / 목적과 기간 / 거부 방법과 효과)는 표에 모두 넣었다.

## 4. 사용자에게 물을 것

**국외로 보내는 근거를 무엇으로 할까요?** 법 28조의8 1항은 별도 동의(1호)나, 계약 이행에 필요한 위탁을 처리방침에 공개하는 것(3호 가목) 가운데 하나를 요구한다. 골라 쓰는 도우미가 "계약 이행에 필요"한지는 분명하지 않다.

**예시:** 회원이 Ask를 처음 열고 "검은 코트"라고 물음.

| 안 | 방식 | 장점 | 단점 |
|---|---|---|---|
| A | 처음 쓸 때 서랍에서 동의를 받고, 동의한 회원만 씀 | 근거가 가장 분명함. 지금 처리방침의 "동의한 경우에만"과도 맞음 | 동의를 남길 자리가 필요함(동의 항목 하나, DB 설계 변경 승인) |
| B | 동의 없이 처리방침에 공개하고, 서랍의 입력칸 위에 "질문이 미국의 AI 업체로 보내진다"를 늘 보임 | DB를 바꾸지 않음. 28일까지 됨 | 근거가 약할 수 있음. 지금 문장을 고쳐야 함 |
| C | 가입할 때의 선택 동의에 넣음 | 동의 화면이 이미 있음 | 기존 회원은 내 계정에서 따로 켜야 하고, 가입 때는 무엇인지 모름 |

**6번의 추천: 28일 발표는 B, 실제 고객에게 열기 전에는 A.** 발표에서는 시험 계정만 쓰므로 실제 고객의 글은 나가지 않는다. 실제로 열 때는 동의가 가장 안전하다.

**함께 정할 것:** 처리하는 나라를 미국 하나로 묶을지(`inference_geo: "us"`, 비용 1.1배). 안내가 단순해지고 위 표의 Country 칸이 "United States"로 줄어든다.
