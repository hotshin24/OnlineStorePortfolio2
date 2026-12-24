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
> We do not add your name, mobile number, email address, delivery address, member number or order number to what we send. Please do not type personal details into the chat: we send your question as you wrote it, and send it again with your next questions in the same chat.
>
> Our staff also use AI tools to run the shop, for example to check late deliveries and failed payments. These tools send order numbers and payment numbers to the same provider. They are not names or contact details, but we can link them to your account. We do not add your name, contact details, address or member number.
>
> We keep your questions and our answers encrypted for 30 days and then delete them. If you delete your account, we delete them when the deletion is completed, even if 30 days have not passed.
>
> `[사용자에게 해석을 알리는 중, 25일 정오까지 초안]` The gender, size and budget used for a search are kept with that answer, encrypted, and deleted with it after 30 days. We do not keep them in any other record.
>
> `[2번의 30일 정리가 main에 오른 뒤에만]` After that we keep a usage record for up to 12 months, such as the date, the cost and whether an answer was given. It no longer contains your question, our answer or your account number.

**정해진 것 (사용자 승인 2026-12-24 23:33, 승인 목록 26번).** 성별·사이즈·예산은 저장하지 않고 그 대화 중에만 쓴다. 질문·답·근거는 30일 뒤 지운다. 개인정보 없는 비용·실행 통계는 따로 남긴다.

**아직 맞지 않는 것 (9번이 코드와 대조).**

- 지금 코드는 찾은 조건을 답과 함께 암호화해 저장하므로 30일 동안 남는다. 1번이 승인 문구를 "답과 함께 30일 보관"으로 해석해 위 문장으로 정했고, 이 해석을 사용자에게 알리는 중이다. 사용자가 다르게 답하면 바꾼다.
- 고객이 질문 글에 직접 적은 사이즈나 예산은 어느 쪽이든 질문의 일부라 30일 남는다. 그래서 "저장하지 않는다"고만 쓰지 않는다.
- 이용 기록은 회원번호를 비워도 언제 썼는지가 남아(2번이 날짜까지만 남기는 것을 보고 있음) 다른 기록과 맞추면 추정할 수 있다. 그래서 "알아볼 수 없다"고 쓰지 않는다.
- (풀림, 12-25) 30일 정리(V33)가 `main`에 올라, 회원번호와 답의 근거도 30일 뒤 비운다. 화면의 안내 문구를 올려도 사실과 맞다.

**뺀 문장:** 백업이 30일 안에 지워진다는 말. 확인된 것은 DB 변경 기록(binlog) 설정까지이고, 백업 파일을 지우는 코드는 없다 [확인 필요].

**쓰지 않는 말:** "탈퇴하면 AI 기록을 모두 지운다"(관리자 답에 든 주문번호는 남음), "익명으로 바꾼다"(회원 연결을 끊는 것까지만 확인), "우리가 지우면 업체도 지운다"(업체에 삭제를 요청하는 코드가 없음).

처리방침의 보관 기간 표에도 두 줄을 더한다: 도우미의 질문과 답, 답의 근거 30일. 도우미 이용 기록 12개월.

**(2) "Transfer of your information outside Korea" 절에 더할 표**

| Item | Details |
|---|---|
| Recipient | Anthropic, PBC (United States), privacy@anthropic.com |
| Information | The information listed under "Shopping assistant (AI)", and the order and payment numbers used by our staff tools |
| Country | Stored in the United States. Processing may take place in the United States, Europe, Asia or Australia |
| When and how | Each time you send a question, or our staff use an AI tool, over an encrypted connection |
| Purpose | To write the answer to your question, and to help our staff handle orders and payments. It is not used to train AI models |
| Retention | Deleted within 30 days. Content flagged as breaking the provider's usage policy may be kept for up to 2 years, and longer where the law requires it |
| How to refuse | Do not use the shopping assistant. You can use every other part of the Site as usual. This does not stop the use of order and payment numbers by our staff tools `[거부 방법을 둘지 정하지 않음, 5장]` |

## 2. 함께 고쳐야 하는 지금 문장

지금 처리방침은 "We transfer information outside Korea **only if you give a separate, optional consent.**"라고 적고 있다. AI 항목만 더하면 서로 어긋난다. 어떻게 고칠지는 4장의 질문에 달려 있다.

지금 처리방침에는 확인되지 않은 문장도 하나 있다. "Copies of our databases kept for recovery are deleted after 30 days."(`legal.ts`의 "How we delete your data") 확인된 것은 DB의 변경 기록이 암호화되고 30일 뒤 지워지는 설정까지이고, 백업 파일을 지우는 코드는 저장소에 없다(9번 확인). 고칠 문장: "Encrypted database change logs are deleted after 30 days." 공개된 문장이라 사용자 확인 뒤에 AI 항목과 함께 바꾼다.

사실과 다른 곳도 두 군데 있다(8번이 찾고 6번이 코드로 확인). 이것도 사용자 확인 뒤에 함께 바꾼다.

- "If you do not sign in for 12 months, your account becomes dormant …"(`legal.ts` 224줄): 휴면 전환은 2차 기능이라 회원을 휴면으로 바꾸는 작업이 1차에 없다. 이 문장은 뺀다.
- 위탁 업체 표의 "Demo Receipt Co., Ltd."(현금영수증)와 "Demo Captcha Inc."(자동 가입 방지, 149~150줄): 외부 업체 시드(`V13__seed.sql`) 6곳에 없다. 현금영수증 발급은 2차이고, 자동 가입 방지는 업체 유형 이름만 있고 쓰는 코드가 없다. 두 줄을 뺀다.

본문을 바꾸면 시행일(`effectiveDates`)과 백엔드 `shop.member.terms-versions`를 같은 날짜로 맞춘다(회원 C-299 A). 그 뒤 가입하는 회원의 동의 버전도 이 날짜가 된다.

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

| 고객 도우미는 주문번호를 보내지 않음. 관리자 도우미는 주문번호(공급 기한, 결제 예외)와 결제번호(결제 예외)를 보냄 | `OperationsTools`의 `supply_deadlines`, `payment_exceptions` (5번이 찾고 1번이 문장을 정함) |

**나가는 요청을 잡아 본 결과 (5번, 24일 밤, `main` b7996a9b, 실제 DB, 받는 쪽만 가짜 서버. 실제 업체로는 보내지 않음)**

| 본 것 | 결과 |
|---|---|
| 고객 도우미에 저장된 이름, 회원번호, 주소, 주문번호가 나가는가 | 0건. 문안과 맞음 |
| 고객이 질문에 직접 쓴 이름과 이메일 | 나가고, 같은 대화의 다음 질문에도 다시 나감. 문안과 맞음 |
| 고객이 쓴 전화번호와 카드번호 | 저장하기 전에 거절되어 나가지 않음 |
| 관리자 도우미의 주문번호 | 나감. 문안과 맞음 |
| 관리자 도우미의 결제번호 | 시험 자료가 없어 나가는 것을 보지 못함. 코드로만 확인 |
| 관리자가 질문에 쓴 고객 전화번호 | 잡아 볼 때는 나갔음. 그 뒤 서버에서 거절하기로 정함(사용자 승인 2026-12-24, IM-1030). 실제 DB 시험은 25일 |
| 사진 | 1024px로 줄고 위치 정보가 지워져 나감 |
| 실행 번호, 대화 번호, `metadata` | 보내지 않음 |

전화번호는 막지만 관리자가 질문에 적은 이름이나 주소는 모양으로 가려낼 수 없어 나갈 수 있다. 그래서 "Our staff also use AI tools" 문단 끝에 더할지 정해야 한다: "If our staff type a customer's name or address into these tools, it is sent as well."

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

## 5. 관리자 도우미가 보내는 주문번호와 결제번호

4장의 답과 상관없이 남는 문제다. 고객이 Ask를 쓰지 않거나 동의하지 않아도, 관리자가 운영 도우미에게 물으면 그 고객의 주문번호와 결제번호가 업체로 나간다. 4장의 A(처음 쓸 때 동의)로는 이것을 막지 못한다.

| 안 | 방식 | 장점 | 단점 |
|---|---|---|---|
| A | 처리방침에 적고 그대로 보냄 (위 문안) | 바꿀 것이 없음 | 고객이 거부할 방법이 없음 |
| B | 업체에는 "주문 1", "주문 2"만 보내고 답을 보일 때 서버가 번호로 되돌림 | 번호가 나가지 않아 이 문단이 필요 없음 | 도구와 답 검사를 고쳐야 함(7번, 3번) |

**6번의 의견:** 발표는 A, 실제 고객의 주문을 다루기 전에는 B. 발표의 주문은 모두 데모 자료다.
