# 21. REST (24번 세션, 2026-12-25)

숫자와 코드는 2026-12-25의 `main`(`f1cbb996`) 기준이다. 시험은 다시 돌리지 않았다. 주소의 전체 목록은 `docs/pdf/API/운영_API_목록.pdf`에 있다.

## 이 글에서 배우는 것

1. 자원, 메서드, 상태 코드로 말하는 법
2. 이 프로젝트의 API가 REST의 어디까지를 따랐나
3. `POST`가 두 번 와도 주문이 하나인 까닭
4. 오류를 화면이 읽을 수 있게 주는 법
5. 따르지 않은 것

## 1. 무엇이 문제였나

화면과 서버를 따로 만든다. 고객 앱은 Next.js, 관리자 앱은 React이고 나중에는 휴대폰 앱도 붙을 수 있다. 셋이 같은 서버를 쓰려면 약속이 있어야 한다. 약속 없이 만들면 이렇게 된다.

```
POST /getOrder           { "no": "20261206-K3F8QZ" }   → 200 { "result": "FAIL", "msg": "없음" }
GET  /orderCancel?no=…                                 → 200 { "ok": true }
```

첫 줄은 실패인데 200이다. 둘째 줄은 더 위험하다. `GET`은 읽기라는 약속이 있어 브라우저와 로봇이 마음대로 미리 부를 수 있다. 링크를 미리 여는 기능이 주문을 취소할 수 있다.

## 2. 개념

**REST**는 새 기술이 아니라 HTTP를 원래 뜻대로 쓰자는 방식이다.

| 요소 | 뜻 | 예 |
|---|---|---|
| 자원 | 주소는 "무엇"을 가리킴. 이름씨 | `/api/members/orders/20261206-K3F8QZ` |
| 메서드 | "어떻게 할지" | `GET` 읽기, `POST` 만들기·시키기, `PUT` 통째로 바꾸기, `PATCH` 일부 바꾸기, `DELETE` 지우기 |
| 상태 코드 | 결과의 종류 | 200, 201, 400, 404, 409 |
| 무상태 | 요청 하나에 필요한 것이 다 들어 있음. 서버가 앞 요청을 기억하지 않음 | JWT를 요청마다 보냄 |

두 가지 성질을 알아야 한다.

- **안전**: 불러도 아무것도 바뀌지 않는다. `GET`.
- **멱등**: 여러 번 불러도 한 번 부른 것과 결과가 같다. `GET`, `PUT`, `DELETE`. **`POST`는 멱등이 아니다.** 두 번 부르면 두 개가 생긴다.

## 3. 이 프로젝트의 코드

### 3-1. 숫자로 보기

| 메서드 | 수 | 쓰임 |
|---|---:|---|
| `POST` | 205 | 만들기, 그리고 상태를 바꾸는 작업 |
| `GET` | 156 | 읽기 |
| `PUT` | 35 | 통째로 바꾸기 (수신 동의, 배송지, 권한 표) |
| `DELETE` | 5 | 배송지, 소셜 연결 끊기 등 |
| `PATCH` | 2 | 내 정보의 일부, 창고 이동 |

`POST`가 가장 많은 것이 이 시스템의 성격을 말해 준다. 쇼핑몰의 쓰기는 "칸을 고친다"보다 "**일을 시킨다**"가 많다. 출고 확정, 결재 승인, 환불 다시 보내기는 자원의 칸 하나를 바꾸는 것이 아니라 여러 테이블이 함께 움직이는 업무다.

### 3-2. 주소 읽기

```
POST /api/members/orders                                      주문을 만든다
GET  /api/members/orders?from=2026-12-01&to=2026-12-31        내 주문 목록
GET  /api/members/orders/{orderNo}                            주문 하나
POST /api/members/orders/{orderNo}/cancel                     취소를 시킨다
POST /api/members/orders/{orderNo}/payments                   그 주문의 결제를 만든다
POST /api/members/orders/{orderNo}/items/{orderItemNo}/purchase-confirmation
```

- 목록과 하나가 이어진다. 뒤로 갈수록 좁아진다.
- 주소에 내부 번호(`ORDER_ID`)를 쓰지 않는다. 고객에게 보이는 주문번호를 쓴다. 주문 상품도 `ORDER_ITEM_NO`다(IM-112 A의 반영).
- `/cancel`은 움직씨다. 순수한 REST라면 `PATCH { "status": "CANCELED" }`나 `POST …/cancellations`가 맞다. 이 프로젝트는 업무 이름을 그대로 드러내는 쪽을 골랐다. 상태를 칸처럼 고치게 열어 두면 "배송 완료를 결제 대기로" 같은 요청까지 받아서 막아야 한다.

### 3-3. 만들었으면 201, 이미 있으면 200

```java
// backend/src/main/java/com/shop/order/api/OrderController.java
OrderCreateService.Result r = create.create(memberId, channel, requestKey, http.getRemoteAddr(), body);
return ResponseEntity.status(r.created() ? HttpStatus.CREATED : HttpStatus.OK).body(query.detail(memberId, r.orderNo()));
```

`POST`는 멱등이 아니므로 **요청 키**로 멱등을 만들었다. 화면이 무작위 키를 만들어 `Idempotency-Key` 머리글로 보낸다. 같은 키가 다시 오면 새로 만들지 않고 처음 주문을 돌려준다.

```ts
// frontend/customer/src/lib/order.ts
...(key ? { "Idempotency-Key": key } : {}),
```

| 상황 | 답 |
|---|---|
| 처음 | 201과 주문 |
| 같은 키, 같은 내용 | 200과 **같은 주문** |
| 같은 키, 다른 내용 | 409 `ORDER_REQUEST_KEY_REUSED` |
| 키가 없음 | 400 `ORDER_REQUEST_KEY_REQUIRED` |

취소에는 키가 없다. "이미 취소된 주문이면 아무것도 바꾸지 않고 200"이라 요청 자체가 멱등이기 때문이다(IM-388 A).

### 3-4. 실행 흐름: 응답을 못 받은 주문

```
브라우저                              서버
 │ 키 = 7f3a…                          │
 │ POST /orders  (키 7f3a…) ─────────▶ │ 주문 K3F8QZ 만들고 커밋
 │                      ✕ ◀─────────── │ 201 … 이 응답이 끊김
 │ "연결을 확인해 주세요"                  │
 │ 다시 누름                             │
 │ POST /orders  (키 7f3a…) ─────────▶ │ 키로 찾으니 있음, 내용 해시도 같음
 │ ◀─────────────────────────────────── │ 200, 주문 K3F8QZ
```

키를 **언제 새로 만드는가**가 중요하다. 누를 때마다 만들면 소용이 없다. 화면은 담은 상품, 배송지, 금액이 같은 동안 같은 키를 쓴다(`CheckoutPage.tsx`의 `pending`).

### 3-5. 오류의 모양은 하나

```java
// backend/src/main/java/com/shop/common/web/GlobalExceptionHandler.java
private static ProblemDetail problem(HttpStatus status, ErrorCode code, String detail) {
    ProblemDetail p = ProblemDetail.forStatusAndDetail(status, detail);
    p.setProperty("code", code.name());
    return p;
}
```

RFC 9457의 Problem Details 모양에 `code` 하나를 더했다. 재고가 모자라면 이렇게 나간다(값은 예시).

```json
{ "status": 409, "title": "Conflict", "detail": "재고가 부족한 상품이 있습니다. SKU [12]", "code": "OUT_OF_STOCK" }
```

상태 코드는 큰 갈래이고 `code`는 화면이 갈라야 할 구체적인 까닭이다. 화면은 `detail`의 글자를 읽어 판단하지 않는다. 문구는 바뀔 수 있기 때문이다.

오류 코드는 `ErrorCode` 한 곳에 상태와 함께 모여 있다. 많은 순서로 409(125개), 400(72개), 404(39개), 403(15개)다. 409가 가장 많은 까닭도 3-1과 같다. 요청의 모양은 맞는데 **지금 상태에서는 할 수 없는** 경우가 업무 오류의 대부분이다.

| 코드 | 이 프로젝트에서의 뜻 |
|---|---|
| 400 | 요청의 모양이 틀림 |
| 401 / 403 | 누구인지 모름 / 누구인지는 알지만 안 됨 |
| 404 | 없음. **남의 주문도 404다.** 403을 주면 그 번호가 있다는 것을 알려 주게 된다 |
| 409 | 지금 상태와 부딪힘. 품절, 이미 출고, 다른 사람이 먼저 고침 |
| 422 | DB 제약이 막음 |
| 429 | 너무 자주 |
| 202 | 받았고 뒤에서 하는 중. AI 질문, 배치 수동 실행 |

### 3-6. 202: 오래 걸리는 일

AI의 답은 몇십 초가 걸린다. 연결을 쥐고 기다리게 하지 않고, 접수만 하고 번호를 준다. 화면은 그 번호로 상태를 물어본다. 결과가 자원이 되는 셈이다: `GET /…/runs/{번호}`. 자세한 흐름은 `26_통합사례_AI실행.md`에 있다.

### 3-7. 화면의 타입을 서버에서 만들기

서버가 켜지면 springdoc이 컨트롤러를 읽어 OpenAPI 명세를 만든다. 화면은 그 명세로 타입을 만든다(`npm run api:types` → `src/api/schema.ts`, IM-342 A). `OrderView`에 칸이 빠지면 화면이 컴파일되지 않는다. 명세는 기본으로 꺼 두고 로컬에서만 켠다.

## 4. 다른 방법과 고른 까닭

| 물음 | 고른 것 | 다른 안 |
|---|---|---|
| 판매 채널을 어디에 (IM-36) | 머리글 `X-Sales-Channel`. "모든 API에 같은 방식, URL이 깔끔" | 주소의 `?channel=`(모든 주소에 붙음), User-Agent로 짐작(모바일 웹과 앱 웹뷰를 가르지 못함) |
| 요청 키를 어디에 (IM-51) | 머리글 `Idempotency-Key`. "널리 쓰는 관례" | 본문 칸(내용 해시에서 빼는 규칙이 필요), 서버가 미리 발급(준비 API가 하나 더) |
| 쪽 나누기 (IM-35) | 상품 목록은 커서 | 쪽 번호. 관리자 목록은 쪽 번호를 씀(IM-318 A) |
| GraphQL, gRPC | 쓰지 않음 | 견준 기록은 자료 부족 |

## 5. 따르지 않은 것

- **HATEOAS** (응답에 다음에 할 수 있는 일의 주소를 넣기): 없다. 대신 주문 상세가 `cancelable`처럼 "지금 되는지"를 값으로 준다(IM-512 A).
- **버전** (`/v1/`): 없다. 화면과 서버를 함께 배포한다는 전제다. 스토어에 올린 휴대폰 앱이 생기면 옛 앱이 옛 모양을 부르므로 필요해진다.
- **무상태**: 회원은 JWT라 가깝지만, 관리자는 서버에 저장한 세션이다(IM-115 A). 언제든 바로 끊을 수 있어야 하기 때문이다. 회원도 요청마다 DB에서 상태를 확인하므로(`MemberGuardFilter`) 엄밀한 무상태는 아니다.

그래서 "RESTful하다"보다 "**HTTP의 뜻을 지킨 JSON API**"라고 말하는 편이 정확하다.

## 6. 틀렸던 것

- **없는 메서드에 500.** `GET`만 되는 주소에 `POST`를 보내면 500이 나갔다. 서버가 고장 난 것처럼 보인다. 405와, 되는 메서드를 적은 `Allow` 머리글로 고쳤다(STB-41).
- **읽을 수 없는 본문에 500.** JSON이 깨져도 500이었다. 400으로 고쳤다(IM-489 A). 필수 조건이 빠진 것(400), 받지 않는 본문 형식(415), 너무 큰 파일(413)도 같은 갈래로 차례차례 고쳤다. **모르는 예외는 모두 500**으로 두는 기본값이 있으면, 고객의 잘못이 서버의 잘못으로 세어진다.
- **IM-1006.** 결제 승인의 응답이 끊겼을 때 화면이 승인을 다시 부르면 안 된다. `POST /confirm` 대신 `GET /payments/{번호}`로만 묻게 했다. 안전한 메서드로 확인하는 예다.

## 7. 확인하는 법

| 시험 | 무엇을 보나 |
|---|---|
| `ErrorResponseTest` "있는 주소에 받지 않는 메서드는 405와 Allow 머리글 (STB-41)" | 6장 |
| `OrderCreateTest` "같은 키·같은 내용은 기존 주문을 200으로, 같은 키·다른 내용은 409, 키가 없으면 400" | 3-3 |
| `OrderCreateTest` "같은 회원이 같은 키로 동시에 두 번 보내면 주문은 하나, 둘 다 같은 주문번호" | 멱등은 동시에 와도 지켜져야 함 |
| `OrderCreateTest` "목록은 최근 3개월 내 주문만 최신순, 다른 회원 주문번호 상세는 404" | 3-5의 404 |

결과: 각 기능을 만들 때와 12-19의 전체 시험에서 통과한 기록이 있다. 이 글에서 다시 돌리지 않았다.

로컬 서버에 직접 불러 보는 예(설명용, 이 글에서 돌려 보지 않음):

```bash
curl -i -H 'X-Sales-Channel: PC' 'http://localhost:8089/api/products?category=TOP&size=2'
curl -i 'http://localhost:8089/api/products'            # 채널 머리글이 없어 400 SALES_CHANNEL_REQUIRED
```

## 8. 교재와 잇기

| 교재 | 자리 | 이 글의 어디 |
|---|---|---|
| 『스프링의 정석 기초편』 2장 PDF | HTTP 24~34 (상태 코드 32, GET과 POST 34), 상태 코드 표 116 | 2장, 3-5 |
| 같은 책 4장 PDF | REST와 Ajax 34~43 (`@RestController` 40, REST 41, REST API 42, RESTful 설계 43), 댓글 API 예 46 | 2장, 3-2 |
| 『자바의 정석 4판』 슬라이드 12장 | record 35~41 | 요청과 응답 본문의 타입 |

교재의 댓글 예는 `POST /comments`, `PATCH /comments/{cno}`, `DELETE /comments/{cno}`로 자원 하나를 만들고 고치고 지운다. 주문은 그렇게 되지 않는다. 주문은 지우지 않고, 고치는 대신 취소를 시킨다. 교재의 모양이 잘 맞는 곳은 배송지 주소록(`/api/members/me/addresses`)이다.

## 9. 한 장 요약

| 칸 | 내용 |
|---|---|
| 문제 | 화면 둘과 서버가 나눌 약속 |
| 최초 설계 | JSON API, 오류는 Problem Details (IM-19 A의 반영) |
| 발견한 문제 | 고객의 잘못이 500으로 나감 (STB-41, IM-489) |
| 대안 | 본문 칸의 키, 주소의 채널, 쪽 번호 |
| 선택 이유 | 4장 |
| 코드 | `OrderController`, `ErrorCode`, `GlobalExceptionHandler`, `lib/order.ts` |
| DB 연결 | 요청 키의 UNIQUE `UK_ORD_ORDER_ORDER_REQUEST_KEY_VAL` |
| 흐름 | 3-4 |
| 검증 | 7장 |
| 한계 | 버전과 HATEOAS 없음 |
| 결정 | IM-35, IM-36, IM-51, IM-342, IM-388, IM-1006 |
| 면접 한 문장 | "POST는 멱등이 아니라서 요청 키로 멱등을 만들었고, 두 번 눌러도 주문은 하나이며 두 번째는 200으로 같은 주문을 돌려줍니다." |

## 10. 스스로 답해 보기

1. 남의 주문번호로 조회하면 403이 아니라 404인 까닭은? → 403은 그 번호가 있다는 사실을 알려 준다.
2. `PUT`은 왜 멱등인가? → 통째로 같은 값으로 바꾸므로 두 번 해도 결과가 같다.
3. 품절은 왜 400이 아니라 409인가? → 요청의 모양은 맞다. 지금의 재고 상태와 부딪힌 것이다.
4. 취소 API에 요청 키가 없는 까닭은? → 이미 취소됐으면 그대로 200이라 저절로 멱등이다.
