# 상품평 API 계약 초안 (18번 세션, 승인 전)

영문 코드 값은 9번이 정리한 이름(`docs/db/3차재설계/상품평먼저열기_준비.md` 4장, 승인 전)을 쓴다. 화면은 값을 한 곳에 모아 두고 쓴다.

**확정이 아니다.** 21·22번이 화면을 준비할 때 볼 모양이다. 이름은 답과 DDL이 정해지면 바뀔 수 있다.

## 1. 함께 쓰는 규칙 (1차와 같음)

- 고객이 하는 일은 `/api/members/**`: 회원 토큰이 있어야 하고 탈퇴 유예 회원은 막힌다.
- 누구나 보는 것은 `/api/products/**`: 머리글 `X-Sales-Channel` 필수. **이 경로는 회원 토큰을 읽지 않는다.** "내가 도움돼요를 눌렀나"는 따로 묻는다(3장).
- 관리자는 `/api/admin/**`: 세션 쿠키, 쓰기는 `X-CSRF-Token`, 권한 (`PRM_REVIEW`, 동작). **AD-56 A 확정(2026-12-25):** 고객 응대 READ·WRITE, 개인정보 보호 담당 READ·APPROVE, 최고 관리자 모두, MD READ만. 담당 브랜드로 나누지 않는다. 권한은 가진 역할을 더한 것이라 MD와 고객 응대를 함께 주면 숨길 수 있다(1차 규칙, 막을지는 22번이 1번에 알림).
- 오류는 Problem Details와 `code`. 화면에서 본 값이 바뀌었으면 409 `ROW_VERSION_CONFLICT`.
- 상품을 볼 수 없으면(비공개, 판매 중지) 그 상품의 리뷰도 404.

## 2. 고객: 쓰기

| 메서드와 경로 | 하는 일 | 입력 | 응답 |
|---|---|---|---|
| GET `/api/members/me/reviews/writable` | 지금 쓸 수 있는 주문 상품 | `cursor` | 주문번호, 주문 상품 번호, 상품명, 컬러, 사이즈, 사진, `writableUntil`, `sizeFeedbackRequired`, `limits{bodyMin, bodyMax, photoMax, photoMaxBytes, photoTypes}` |
| GET `/api/members/me/reviews` | 내 리뷰(숨김 포함, 지운 것 제외) | `cursor` | 아래 "내 리뷰" |
| POST `/api/members/orders/{주문번호}/items/{주문 상품 번호}/review` | 쓰기 | multipart: `review`(JSON), `photos`(0~5) | 201, 내 리뷰 |
| PUT `/api/members/me/reviews/{reviewId}` | 고치기 | multipart: `review`(+ `rowVersion`, `keepMediaIds`), `photos` | 내 리뷰 |
| DELETE `/api/members/me/reviews/{reviewId}` | 지우기(다시 쓸 수 없음) | - | 204. 이미 지웠으면 204 |
| POST `/api/members/me/reviews/{reviewId}/objection` | 숨김에 이의 | `content` (334자) | 내 리뷰 |
| GET `/api/members/me/reviews/{reviewId}/media/{mediaId}` | 내 리뷰의 사진(숨김 포함) | - | 그림 |
| PUT `/api/members/me/reviews/{reviewId}/media/{mediaId}/marketing-consent` | 사진의 마케팅 활용 동의를 켜고 끄기 | `consent` true·false | 내 리뷰 |

`review` 본문: `rating` 1~5, `sizeFeedback` `SMALL`·`TRUE_TO_SIZE`·`LARGE`(사이즈가 없는 상품만 null), `body` 10~1,000자. 새 사진마다 `newPhotos[{marketingUse}]`(보낸 순서대로, 없으면 false). 회원 번호, SKU, 컬러, 대가 유형은 받지 않는다. 서버가 주문에서 읽는다.

마케팅 활용 동의(PM-147 A)는 처음 값이 꺼짐이고 상품평을 쓰는 조건이 아니다. **끄기는 고칠 기간이 지났거나 숨겨진 리뷰에서도 언제나 된다.** 이미 꺼져 있으면 그대로 성공한다. 세부 평가(두께, 신축성)는 IM-1353이 A일 때 `detailRatings`로 더한다.

사진의 `hiddenReason`은 가려진 사진에만 있고 리뷰의 `hiddenReason`과 같은 값 목록이다(PM-422 A 확정으로 사진 한 장만 가려질 수 있음). 사진 한 장에 이의를 낼 수 있는지는 PM-430의 답을 기다린다. 신고한 사람이나 신고 수는 주지 않는다.

내 리뷰: `reviewId, rowVersion, orderNo, orderItemNo, styleNo, productName, colorName, sizeName, rating, sizeFeedback, body, photos[{mediaId, width, height, status, hiddenReason, marketingUse}], status, hiddenReason, objection{allowed, at, result, resultReason}, sellerReply, editable, editableUntil, createdAt, editedAt`

**크기 한도 (21번·6번의 지적).** 지금의 파일 한도는 관리자 영상에 맞춘 값 하나뿐이라 상품평에는 따로 둔다. 요청 전체는 `limits.photoMaxBytes × photoMax`에 글 몫 1MB를 더한 값이고, 응답에 `limits.requestMaxBytes`로 준다. 값은 PM-423의 답을 따른다. 서버가 본문을 다 받지 않고 끊으면 브라우저에는 413이 아니라 연결 오류로 보일 수 있다. 화면은 사진이 든 요청의 연결 오류에서도 크기를 확인하라고 안내한다.

쓰기는 요청 키가 필요 없다. 주문 상품 하나에 리뷰 하나(UK)라서 두 번 눌러도 두 번째는 409 `REVIEW_ALREADY_WRITTEN`이고 본문에 `reviewId`를 준다. 응답을 못 받고 다시 보낸 경우 화면은 이 번호로 내 리뷰를 읽으면 된다. 글과 사진은 한 요청, 한 트랜잭션이라 글만 저장되는 일은 없다.

## 3. 고객: 보기와 반응

| 메서드와 경로 | 하는 일 |
|---|---|
| GET `/api/products/{품번}/reviews?sort=&photoOnly=&colorId=&sizeCd=&cursor=&size=` | 목록. `sort` = `NEW`(기본), `HELPFUL`, `RATING_HIGH`, `RATING_LOW`. 베스트 먼저 보이기는 적립금과 함께(IM-1402 A). `size` 기본 10, 최대 30. 사이즈는 SKU가 아니라 **사이즈 코드**로 거름(같은 M도 컬러마다 SKU가 다름, 21번의 지적). 그 상품의 SKU 가운데 그 사이즈인 것을 먼저 찾아 `SKU_ID IN (…)`으로 읽음 |
| GET `/api/products/{품번}/reviews/summary` | 리뷰 수, 평균 별점, 사이즈 체감 3개(10분마다 바뀜, `updatedAt`). 별점마다의 수는 정한 결정이 없어 뺌 |
| GET `/api/reviews/{reviewId}/media/{mediaId}` | 사진. **게시된 리뷰의 게시된 사진만**, 아니면 404 |
| GET `/api/members/me/review-reactions?reviewIds=` | 리뷰마다 `mine`, `helpfulByMe`, `reportedByMe` (최대 30개). 공개 목록은 토큰을 읽지 않고 모두에게 같은 응답을 주어 캐시할 수 있게 나눔 |
| PUT / DELETE `/api/members/reviews/{reviewId}/helpful` | 누름 / 취소. 여러 번 보내도 결과가 같음 |
| POST `/api/members/reviews/{reviewId}/reports` | 신고: `reason`, `target` `BODY`·`MEDIA`·`SELLER_REPLY`, `mediaId`, `detail` → 201 |

목록 한 줄: `reviewId, writerName, best, rating, sizeFeedback, colorName, sizeName, gradeName, body, edited, photos[{mediaId, width, height}], helpfulCount, sellerReply{content, repliedAt}, compensationText, previousGeneration, createdAt`
- 임시조치 중인 리뷰는 `{reviewId, notice: "TEMPORARY_MEASURE"}`만 준다. 글과 작성자는 응답에 없다.
- 그 밖의 숨김과 삭제는 목록에 없다. 회원 번호, 주문번호, 신고 수도 응답에 없다.
- 첫 쪽에만 거르기를 적용한 `totalCount`를 준다. 요약의 수(신고 누적 숨김 포함, PM-133 A)와 다를 수 있다.

**사진을 API로 내보내는 까닭:** 지금 `/media/**`는 `styles`, `demo`, `editorial` 폴더만 연다(`LocalMediaWebConfig`). 리뷰 사진을 `reviews` 폴더에 두고 정적으로 열지 않으면, 숨긴 순간부터 주소를 알아도 열리지 않는다. 브라우저에 남은 사본까지 막으려고 `Cache-Control: no-cache`와 ETag로 매번 확인한다. 운영에서 CDN을 쓰면 이 규칙을 다시 정해야 한다.

## 4. 관리자

| 메서드와 경로 | 동작 | 하는 일 |
|---|---|---|
| GET `/api/admin/reviews` | READ | 목록: 상태, 숨김 사유, 별점, 품번, 신고 있음, 이의 대기, 임시조치 끝나는 날, 답글 없음, 기간, 쪽 번호. 회원번호·별명·이름을 주지 않고 열람 사유도 받지 않음(IM-1401 A) |
| GET `/api/admin/reviews/counts` | READ | 처리할 건수: 신고 대기, 이의 대기, 3일 안에 끝나는 임시조치, 답글 없음 |
| GET `/api/admin/reviews/{id}` | READ | 상세: 리뷰, 사본, 사진(검사 상태), 노출 제한 회차, 신고, 상태 이력, `actions`. **열람 사유 머리글 필수**, 접속 기록 `VIEW` 1행(IM-1401 A) |
| GET `/api/admin/reviews/{id}/media/{mediaId}` | READ | 숨긴 사진 포함 |
| POST `/{id}/hide` | WRITE | `reason, detail, rowVersion`. 이유가 임시조치면 `periodDays` 1~30 |
| POST `/{id}/republish` | WRITE | 다시 보이기. 반품 완료·제재는 409 |
| POST `/{id}/delete` | APPROVE | 관리자 삭제. 되돌릴 수 없음 |
| POST `/{id}/media/{mediaId}/hide`, `/show` | WRITE | 사진 하나만 |
| POST `/{id}/reports/accept` | WRITE | 대상 하나의 처리 전 신고를 인정. `target` `BODY`·`MEDIA`·`SELLER_REPLY`, 사진이면 `mediaId`, `seenReportIds`(그 대상의 신고만). `BODY`는 리뷰 숨김, `MEDIA`는 **그 사진만** 숨김이고 리뷰 상태는 그대로, `SELLER_REPLY`는 `replyAction` `EDIT`(+ `replyContent`)·`DELETE`가 필수 |
| POST `/{id}/reports/dismiss` | WRITE | 같은 입력으로 기각. `comment` 필수. 그 대상이 신고로 자동으로 가려진 것이면 다시 보임 |
| POST `/{id}/objection/accept`, `/reject` | APPROVE | 이의 판단. 숨긴 관리자와 그 숨김의 신고를 인정한 관리자는 409 `REVIEW_OBJECTION_SAME_ADMIN`(PM-433 A) |
| PUT / DELETE `/{id}/reply` | WRITE | 판매자 답글 쓰기·고치기 / 지우기 |
| ~~POST / DELETE `/{id}/best`~~ | APPROVE | **처음에는 만들지 않는다**(IM-1402 A). 적립금을 열 때 함께 |

- `actions`: 이 관리자가 지금 할 수 있는 처리와 못 하는 까닭. 예: `[{action:"OBJECTION_ACCEPT", allowed:false, reason:"SAME_ADMIN"}]`. 화면의 단추를 정하는 용도이고, 저장할 때 서버가 다시 검사한다.
- 신고를 처리하는 사이 새 신고가 들어왔으면(`seenReportIds`와 지금 대기 신고가 다르면) 아무것도 바꾸지 않고 409 `REVIEW_REPORTS_CHANGED`. 보지 않은 신고를 함께 기각하지 않기 위해서다.
- 목록 한 줄에 `openReports{body, media, sellerReply, oldestAt}`(처리 전 신고를 한 **서로 다른 회원 수**, 자동 숨김 기준과 같은 셈. 사진마다의 수는 상세의 사진에)와 `objection{at, hiddenByAdminName}`을 준다.
- 신고 기각은 `falseReportIds`(기각하는 신고 가운데 거짓으로 볼 것)를 함께 받는다. 인정한 신고에는 표시할 수 없다.
- 이의 판단은 `resultReason`(167자)을 받고 기각이면 필수다. 고객의 내 리뷰에도 같은 이름으로 보인다.
- PM-422 A와 PM-424 A가 확정됐다(2026-12-25). 자동 숨김도 대상마다 따로다. 글을 신고한 회원이 다섯 명이면 리뷰를, 한 사진을 신고한 회원이 다섯 명이면 그 사진만 가린다. 답글 신고는 몇 명이든 아무것도 가리지 않는다.
- 상세에 `replyHistory[{at, before, after, reason, adminName}]`를 준다. 데이터 변경 로그(3년)에서 읽는다.
- 답을 기다리는 것: 답글을 쓴 사람이 그 신고를 처리해도 되는지(PM-431), 임시조치로 가릴 때 요청받은 날과 방법을 받을지(PM-416). 신고 대상을 나누는 것 자체는 PM-410이 A일 때이고, B면 PM-422와 PM-424를 다시 여쭌다.
- 적립이 생기면 상세에 `effects`(거둘 금액)를 더한다. 지금은 없다.
- **처리하지 않은 이의가 있으면 이의 판단 API로만 결론을 낸다.** 다시 보이기, 관리자 삭제, 다른 사유로 숨기기는 409 `REVIEW_OBJECTION_PENDING`이다(권리침해와 제재로 숨기는 것은 됨). 신고는 처리할 수 있지만 리뷰의 상태는 바뀌지 않고, 기각해도 저절로 다시 보이지 않는다. 응답의 `stillHidden: "OBJECTION_PENDING"`으로 알린다.
- 화면에서 노출 제한 회차를 보고 하는 처리(이의)는 `moderationRowVersion`도 받는다.

바꾸는 처리는 모두 화면에서 본 `rowVersion`을 받고 관리자 작업 로그를 남긴다. 상세에는 작성자의 별명이나 가린 이름과 작성자·신고자의 회원번호를 준다(IM-1401 A). 접속 기록 1행의 정보주체는 작성자이고 조회 조건에 `review={리뷰 번호}`를 적는다. 신고자마다 따로 남기지 않으므로 신고자는 리뷰 번호로만 되짚는다. 회원 화면으로 가는 링크는 회원 조회 권한이 있을 때만이다. 관리자가 사진을 읽는 API는 접속 기록을 따로 남기지 않는다.

## 5. 오류 코드 (새로 더할 것)

| 코드 | HTTP | 때 |
|---|--:|---|
| `REVIEW_NOT_FOUND` | 404 | 없거나 볼 수 없거나 남의 리뷰 |
| `REVIEW_NOT_WRITABLE` | 409 | 배송 완료 전, 남은 수량 0. `reason`으로 구분 |
| `REVIEW_PERIOD_ENDED` | 409 | 쓰거나 고칠 기간이 지남 |
| `REVIEW_ALREADY_WRITTEN` | 409 | 이미 썼음(지운 것 포함) |
| `REVIEW_INPUT_INVALID` | 400 | 별점, 글 길이, 사이즈 체감 |
| `REVIEW_BLOCKED_WORD` | 400 | 금칙어. 어느 말인지 알려 줌 |
| `REVIEW_PHOTO_INVALID` | 400 | 사진 **한 장**의 형식·크기·픽셀 또는 장수. `photoIndex`와 `reason`(`TYPE`·`TOO_LARGE`·`TOO_MANY_PIXELS`·`TOO_MANY`)을 줌 |
| `REVIEW_REQUEST_TOO_LARGE` | 413 | 요청 **전체**가 한도를 넘음. 본문을 읽기 전에 거절하므로 어느 사진인지는 모름 |
| `REVIEW_STATE_CONFLICT` | 409 | 지금 상태에서 할 수 없는 처리 |
| `REVIEW_ALREADY_REPORTED` | 409 | 같은 내용을 이미 신고함 |
| `REVIEW_REPORTS_CHANGED` | 409 | 처리하는 사이 새 신고가 들어옴 |
| `REVIEW_SELF_REACTION` | 409 | 자기 리뷰에 도움돼요·신고 |
| `REVIEW_OBJECTION_NOT_ALLOWED` | 409 | 이의를 낼 수 없는 사유거나 이미 냄 |
| `REVIEW_OBJECTION_SAME_ADMIN` | 409 | 숨긴 관리자가 판단하려 함 |
| `REVIEW_OBJECTION_PENDING` | 409 | 처리하지 않은 이의가 있어 이의 판단으로만 끝낼 수 있음 |

## 6. 다른 기능이 읽는 계약 (7번의 검토를 반영한 초안)

상품 찾기, 사이즈 도우미, 스타일리스트, 운영 도우미가 표를 직접 읽지 않고 이 서비스만 쓴다. **숫자만 준다.** 도구를 잇는 것은 상품평이 `main`에 오르고 그 도우미의 설계가 승인된 뒤다.

| 메서드 | 돌려주는 것 | 쓰는 곳 |
|---|---|---|
| `summaries(styleIds)` | 리뷰 수, 평균 별점(0건이면 빈 값), 이전 세대 포함 여부, 갱신 시각 | 상품 찾기, 스타일리스트 |
| `sizeFeedback(styleId)` | 작아요·딱 맞아요·커요의 수와 전체 수, 이전 세대 포함 여부, 갱신 시각 | 사이즈 도우미 |
| `operationCounts()` | 처리 전 신고, 이의 대기, 3일 안에 끝나는 임시조치, 답글 없는 수 | 운영 도우미. 도구가 상품평 조회 권한을 따로 확인((`PRM_REVIEW`, `READ`)) |

- **상품 화면의 캐시와 같은 값이다.** 게시된 리뷰와, 신고 누적으로 숨겨졌지만 관리자가 아직 확정하지 않은 리뷰를 함께 센다(PM-133 A). AI와 화면의 숫자가 달라지지 않게 한다.
- 세대가 이어진 상품은 묶음 전체의 수다(PM-132 A). 이전 세대가 섞였으면 "이전 시즌 상품의 후기 포함"이라고 밝힐 수 있게 표시를 준다.
- 판정하지 않는다. "대체로 작다"가 아니라 "12건 가운데 7건이 작다고 했다"로 말할 수 있게 수만 준다.
- 이름, 회원 번호, 주문번호, 사진, 글은 없다. 리뷰 글이 필요한 AI 서비스는 지금 없다. 필요한 서비스가 승인되면 그때 따로 설계한다. 외부 모델로 고객의 글을 보내는 일이라 가리기, 글 속의 지시문, 처리방침을 먼저 정해야 한다.
