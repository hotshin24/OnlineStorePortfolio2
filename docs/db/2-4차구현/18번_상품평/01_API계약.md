# 상품평 API 계약 (18번 세션)

2026-12-25에 사용자가 승인한 기능을 구현한 모양이다. 이 문서와 코드가 다르면 코드가 맞다. 규칙의 근거는 `docs/db/3차재설계/상품평_확정표_2026-12-25.md`.
**아직 `main`에 없다.** 브랜치 `s18-phase3-backend`에 있고, 독립 검증을 통과한 뒤 합친다.

## 1. 함께 쓰는 규칙

- `/api/members/**`는 회원 토큰, `/api/products/**`는 머리글 `X-Sales-Channel`(회원 토큰을 읽지 않음), `/api/admin/**`는 세션 쿠키와 쓰기의 `X-CSRF-Token`.
- 화면이 본 뒤 값이 바뀌었으면 409 `ROW_VERSION_CONFLICT`. 다시 읽고 하게 한다.
- 남의 상품평, 없는 상품평, 볼 수 없는 상품평은 모두 404 `REVIEW_NOT_FOUND`.
- 기준값이 공통코드에 없으면 그 기능만 503 `REVIEW_NOT_OPEN`.

## 2. 고객

| 메서드와 경로 | 하는 일 | 입력 | 응답 |
|---|---|---|---|
| GET `/api/members/me/reviews/writable` | 쓸 수 있는 주문 상품 | `orderNo`, `orderItemNo`, `cursor` | `items[]`, `limits`, 주문번호로 물으면 `written[{orderItemNo, reviewId}]` |
| GET `/api/members/me/reviews` | 내 상품평(숨김 포함, 지운 것 제외) | `cursor` | `MyReview[]` |
| GET `/api/members/me/reviews/{id}` | 한 건 | | `MyReview` |
| POST `/api/members/orders/{주문번호}/items/{주문 상품 번호}/review` | 쓰기 | multipart `review`(JSON) + `photos` | 201 `MyReview` |
| PUT `/api/members/me/reviews/{id}` | 고치기 | multipart. `rowVersion`, 남길 사진 `keepMediaIds` | `MyReview` |
| DELETE `/api/members/me/reviews/{id}` | 지우기. 다시 쓸 수 없다 | | 204. 두 번 해도 204 |
| POST `/api/members/me/reviews/{id}/objection` | 숨김에 이의. 글이면 `mediaId`를 비운다 | `mediaId`, `content` | `MyReview` |
| PUT `/api/members/me/reviews/{id}/media/{사진}/marketing-consent` | 사진 활용 동의 | `consent` | `MyReview` |
| GET `/api/members/me/reviews/{id}/media/{사진}` | 내 사진(숨긴 것 포함) | | 그림 |
| PUT, DELETE `/api/members/reviews/{id}/helpful` | 도움돼요 누르기, 떼기. 머리글 `X-Sales-Channel` | | 204. 두 번 해도 같다. **수는 1분 안에 바뀐다** |
| POST `/api/members/reviews/{id}/reports` | 신고. 머리글 `X-Sales-Channel` | `target` `BODY`·`MEDIA`, `mediaId`, `reason`, `detail` | 201 |
| DELETE `/api/members/reviews/{id}/reports?target=&mediaId=` | 처리 전의 자기 신고를 거둠. 다시 신고할 수 없고, 이미 가려진 글은 담당자가 볼 때까지 그대로 | | 204, 없으면 409 `REVIEW_STATE_CONFLICT` |
| (위 신고 상태) | GET `/api/members/me/review-reactions`의 `reportCancelable`, `replyReportCancelable`이 true일 때만 거두기 단추. 사진은 `cancelablePhotoIds`에 번호가 있을 때(내가 신고했고 처리 전인 사진, 없으면 빈 배열) | | |
| GET `/api/members/me/review-reactions?reviewIds=` | 내가 한 반응(30개까지) | | `[{reviewId, mine, helpfulByMe, reportedByMe}]` |

`review` 본문: `rating`, `sizeFeedback`(사이즈가 없는 상품만 null), `detailRatings`, `body`, `newPhotos[{marketingUse}]`. 컬러, 사이즈, 회원은 받지 않고 주문에서 읽는다.
화면은 막대나 단추를 스스로 정하지 말고 응답의 `editable`, `editableUntil`, `objection.allowed`, `limits`를 쓴다.

### 키와 평소 사이즈 (PM-417 B, 12-25 오후. DB 시험 전)

- 쓰기와 고치기 본문에 `bodyInfo {heightCm, usualSize, public, consent}`. 모두 선택이고 없어도 쓸 수 있다. 키는 100~230cm, `usualSize`는 `bodyInfoOptions.usualSizes`의 값. 몸무게는 받지 않는다.
- `public`을 보내지 않으면 비공개다. 공개는 상품평마다 고른다.
- 아직 체형 정보 동의가 없는 회원이면 `bodyInfoOptions.consentNeeded`가 true다. 그때 키나 사이즈를 적으면 동의 칸을 보이고 `consent: true`를 보낸다. 없으면 400 `REVIEW_INPUT_INVALID`(`field: bodyInfo.consent`). 동의는 내 계정의 수신·정보 동의(체형 정보)와 같은 것이다.
- **고치기에서 `bodyInfo`를 보내지 않거나 비우면 전에 적은 것을 지운다.** 그대로 두려면 내 상품평의 `bodyInfo` 값을 다시 보낸다.
- `DELETE /api/members/me/reviews/{id}/body-info` 204: 이 상품평에서만 지운다. 고칠 기간이 지났거나 숨긴 글에서도 된다.
- 쓸 수 있는 상품과 내 상품평에 `bodyInfoOptions {usualSizes, consentNeeded}`(사이즈가 없는 상품이면 빈 배열이고 키만 받는다), 내 상품평에 `bodyInfo {heightCm, usualSize, public}`.
- 공개 목록의 `bodyInfo`는 공개한 것만 온다. 나머지는 null.
- 동의를 거두면 그 회원의 모든 상품평에서 지우고, 탈퇴와 상품평 삭제 때도 지운다. 집계와 AI에는 쓰지 않는다.

## 3. 누구나

| 메서드와 경로 | 내용 |
|---|---|
| GET `/api/products/{품번}/reviews` | `sort` `NEW`·`HELPFUL`·`RATING_HIGH`·`RATING_LOW`, `colorId`, `sizeCd`, `photoOnly`, `cursor`, `size`. 첫 쪽에만 `totalCount` |
| GET `/api/products/{품번}/reviews/summary` | 수, 평균, 사이즈 체감 3개. 10분마다 바뀐다(`updatedAt`) |
| GET `/api/reviews/{id}/media/{사진}` | 게시된 상품평의 게시된 사진만. 숨긴 순간부터 404 |

- 권리침해로 가린 것은 최신순 목록에 `{reviewId, notice: "TEMPORARY_MEASURE"}`만 나온다. 그 밖의 숨김과 삭제는 나오지 않는다.
- 회원 번호, 주문번호, 신고 수는 응답에 없다.
- `cursor`는 그대로 되돌려 보내는 값이다. 최신순이 아닌 정렬은 1,000건까지만 이어 본다.

## 4. 관리자 `/api/admin/reviews`

| 메서드와 경로 | 권한 | 본문 |
|---|---|---|
| GET `/`, `/counts` | READ | 목록에는 회원을 알아볼 값이 없어 열람 사유가 필요 없다 |
| GET `/{id}`, `/{id}/media/{사진}` | READ | 열람 사유 머리글 필수, 접속 기록 |
| POST `/{id}/hide` | WRITE | `reason, detail, rowVersion` |
| POST `/{id}/republish` | WRITE | `comment, rowVersion` |
| POST `/{id}/delete` | APPROVE | `reason, detail, rowVersion` |
| POST `/{id}/reports/accept` | WRITE | `target, mediaId, seenReportIds, reason, detail, rowVersion` |
| POST `/{id}/reports/dismiss` | WRITE | `target, mediaId, seenReportIds, falseReportIds, comment, rowVersion` |
| POST `/{id}/objection/accept`, `/reject` | APPROVE | `resultReason, moderationId, moderationRowVersion, seenReportIds, rowVersion` |
| POST `/{id}/media/{사진}/hide`, `/show` | WRITE | 위와 같음 |
| POST `/{id}/rights` | WRITE | `mediaId, receivedAt, detail, rowVersion` |
| POST `/{id}/rights/judge` | APPROVE | `moderationId, result` `REMOVE`·`RESTORE`, `resultReason, rowVersion` |
| POST `/{id}/rights/applicant-notified` | WRITE | `moderationId, method` |
| POST `/{id}/helpful/restore` | WRITE | `memberNo`(비우면 모두), `reason` |

- 처리 API는 모두 바뀐 상세를 돌려주므로 열람 사유 머리글이 필요하다. 담당 브랜드 밖이면 403.
- 단추를 보일지는 상세의 `actions[{action, enabled, reason}]`을 따른다. 서버도 같은 것을 다시 확인한다.
- 숨긴 관리자와 그 신고를 인정한 관리자는 이의를 판단하지 못한다(PM-433 A).
- 다시 보이게 할 때 다른 까닭이 남아 있으면 409 `REVIEW_HOLD_REMAINS`이거나, 그 까닭으로 숨김이 이어진다. `remainingHoldReasons`로 미리 알 수 있다.
- **"최고 관리자에게 넘기기" 단추는 없다.** 임시조치가 하루 남으면 서버가 최고 관리자에게도 알린다.

## 5. 오류

| 코드 | HTTP | 언제 |
|---|---|---|
| `REVIEW_NOT_WRITABLE` | 409 | 배송 완료 전이거나 남은 수량이 없음 |
| `REVIEW_PERIOD_ENDED` | 409 | 배송 완료 뒤 90일이 지남(쓰기와 고치기만) |
| `REVIEW_ALREADY_WRITTEN` | 409 | 이미 썼음. 지운 것도 셈 |
| `REVIEW_INPUT_INVALID` | 400 | 별점, 글 길이, 고른 값 |
| `REVIEW_PHOTO_INVALID` | 400 | 사진. `reason`, `photoIndex` |
| `REVIEW_PHOTO_BUSY` | 503 | 사진 검사가 밀림. 잠시 뒤 다시 |
| `REVIEW_REQUEST_TOO_LARGE` | 413 | 요청 전체가 한도를 넘음 |
| `REVIEW_ALREADY_REPORTED` | 409 | 같은 내용을 이미 신고함 |
| `REVIEW_SELF_REACTION` | 409 | 자기 상품평에 신고나 도움돼요 |
| `REVIEW_OBJECTION_NOT_ALLOWED`, `_PENDING`, `_SAME_ADMIN` | 409 | 이의 |
| `REVIEW_STATE_CONFLICT`, `REVIEW_HOLD_REMAINS` | 409 | 지금 상태에서 할 수 없음 |

## 6. 꺼 둔 것

적립금, 체형 정보, 영상은 아직 없다.

**판매자 답글 (PM-431 A, 12-25 오후에 더함):** 상품 화면과 내 상품평의 `sellerReply`는 `{text, repliedAt, editedAt}` 또는 null이다. 답글을 쓴 관리자의 이름은 주지 않는다. 신고는 `target: "SELLER_REPLY"`이고 자기 상품평에 달린 답글도 신고할 수 있다. 신고가 쌓여도 상품평과 답글이 저절로 숨지 않는다. 같은 답글은 회원마다 한 번만 신고한다(답글을 고친 뒤에도 같다. 상품평을 고치면 다시 할 수 있다).

**상품평 제한 (12-25 오후에 더함):** 상품평 쓰기가 제한된 회원의 쓰기와 고치기는 403 `MEMBER_RESTRICTED`. 지우기, 이의제기, 신고는 된다.
도움돼요 거르기(PM-435 A)는 만들었지만 `REVIEW_HELPFUL_GUARD_YN`이 N이라 동작하지 않는다. 독립 검증 뒤에 켠다.
권리침해로 가린 상품평은 30일이 지나도 저절로 공개하거나 지우지 않는다(PM-432 보류).
