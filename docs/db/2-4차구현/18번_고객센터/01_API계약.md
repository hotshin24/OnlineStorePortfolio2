# 고객센터 API 계약 (1:1 문의, 상품 Q&A, 자주 묻는 질문)

18번, 2026-12-25. 규칙의 원본은 `docs/db/3차재설계/고객센터_확정표_2026-12-25.md`(사용자 승인 08:26)이다. 코드: `backend/src/main/java/com/shop/inquiry/`, `admin/api/AdminInquiryController`, `AdminQuestionController`.
상태: 컴파일만 통과했고 실제 DB 시험 전이다. 시험에서 바뀌는 것이 있으면 이 문서를 고치고 알린다.

공통: 값이 없는 칸은 `null`이거나 빠진다(화면은 둘을 같게 본다). 시각은 `yyyy-MM-ddTHH:mm:ss`(한국 시각). 글은 모두 글자 그대로이고 HTML로 그리지 않는다. 오류는 다른 API처럼 Problem Details + `code`.

## 1. 회원의 1:1 문의 `/api/members/me/inquiries` (회원 토큰)

| 요청 | 하는 일 | 응답 |
|---|---|---|
| `GET /options` | 고를 유형과 한도 | `{groups:[{code,name,englishName}], types:[{code,name,englishName,group}], titleMax, bodyMax, photoMax, photoMaxBytes, pdfAllowed, pdfPageMax, requestMaxBytes, reopenDays}` |
| `GET /summary` | 수 | `{waiting, open, unread}` 답변을 기다리는 수, 끝나지 않은 수, 읽지 않은 답변이 있는 문의 수. 탈퇴 화면은 `waiting` |
| `GET /{inquiryNo}/version` | 새 답 확인 (12-25 더함) | `{version, status}`. 문의 화면이 **보이는 동안만** 5초마다 부르고, `version`이 앞과 다르면 `GET /{inquiryNo}`를 다시 읽는다. 끝난 문의, 가려진 탭, 401·404에서는 멈춘다. 오류가 이어지면 30초로 늦춘다. "실시간 상담"이라고 적지 않는다 (CL-226 A) |
| `GET ?cursor=` | 내 문의, 최신순 20개 | `{items:[{inquiryNo,type,title,status,receivedAt,answeredAt,lastMessageAt,unread}], nextCursor}` |
| `POST` (multipart) | 접수. 머리글 `X-Sales-Channel` | 201, 아래 "한 건" |
| `GET /{inquiryNo}` | 한 건. 여는 순간 답변을 읽은 것으로 적는다 | 한 건 |
| `POST /{inquiryNo}/messages` (multipart) | 이어 묻기 | 201, 한 건 |
| `POST /{inquiryNo}/withdraw` | 첫 답변 전에만 철회. 두 번 눌러도 같다 | 한 건 |
| `GET /{inquiryNo}/attachments/{attachmentId}` | 본인 사진 (JPEG, 저장하지 않음) | 그림 |

접수의 `inquiry` 칸(JSON)과 `photos` 칸(파일 여러 개):
```json
{"type":"DELIVERY_SHORTAGE_DAMAGE","title":"...","body":"...","orderNo":"20261209-EC9BUU","orderItemNo":"...","claimNo":null,"styleNo":null,
 "deliveryReport":[{"orderItemNo":"...","kind":"SHORTAGE","qty":1}],"parentInquiryNo":null}
```
- `type`은 `options`의 것만. `orderItemNo`, `claimNo`, `deliveryReport`는 `orderNo`가 있어야 한다. 주문 없이 상품만 고르면 `styleNo`.
- `DELIVERY_SHORTAGE_DAMAGE`는 `orderNo`와 `deliveryReport`(kind: `SHORTAGE` 받지 못함, `DAMAGE` 훼손)가 꼭 있어야 한다. `AFTER_SERVICE`는 상품(`orderItemNo` 또는 `styleNo`)이 꼭 있어야 한다.
- 한 상품의 미수령과 훼손 수량을 더해 주문 수량까지다.
- **다시 보내기:** 답이 끊겨 똑같은 것을 10분 안에 다시 보내면 새로 만들지 않고 처음 문의를 201로 돌려준다. 유형, 제목, 내용, 고른 대상(주문, 상품, 반품, 신고 내역, 이어진 문의), 사진(수, 이름, 크기, 순서)이 모두 같을 때만이다. 하나라도 다르면 새 문의다. 이어 묻기도 마지막 글과 내용·사진이 같을 때만 하나로 본다.
- `parentInquiryNo`는 끝난 문의에서 "새 문의로 이어서"를 눌렀을 때 그 번호.
- 이어 묻기는 `message` 칸 `{"body":"..."}`와 `photos`.

한 건: `{inquiryNo, type, title, status, closeReason, receivedAt, answeredAt, closedAt, orderNo, orderItemNo, claimNo, styleNo, productName, parentInquiryNo, canReply, replyUntil, canWithdraw, messages:[…]}`
- `messages`: `{messageId, writer, body, event, eventDetail, correctedMessageId, sentAt, photos:[{attachmentId,name,size,deleted}]}`. 오래된 것부터.
- `writer`: `CUSTOMER`, `AGENT`, `SYSTEM`. 시스템 글은 `body`가 비고 `event`로 문구를 고른다: `AUTO_CLOSED`, `STATUS_CHANGED`(`eventDetail.status`), `SENSITIVE_FILE_DELETED`, `UNPAID_ORDER_DELETED`(결제하지 않은 주문이 30일 뒤 지워짐).
- 코드에 있는 `CLAIM_RECEIVED`와 `PROXY_PROCESSED`는 지금 서버가 남기지 않는다. 모르는 `event`는 그리지 않는다.
- `correctedMessageId`가 있으면 앞의 그 답변을 바로잡은 글이다.
- 답변 목표 시각과 상담원 이름, 내부 메모, 숨긴 글은 고객에게 주지 않는다.

상태 `status`: `RECEIVED` 접수, `IN_PROGRESS` 처리 중, `WAITING_CUSTOMER` 고객 답변 대기, `ANSWERED` 답변 완료, `CLOSED` 종료, `WITHDRAWN` 철회.
종료 까닭 `closeReason`: `ANSWER_PERIOD_PASSED`, `NO_CUSTOMER_RESPONSE`, `AGENT_CLOSED`, `DUPLICATE_SPAM`, `MEMBER_WITHDRAWN`.

이어 묻기: `ANSWERED`면 답변 뒤 `reopenDays`(7일) 안, `WAITING_CUSTOMER`·`RECEIVED`·`IN_PROGRESS`면 언제나. 기간이 지났거나 끝났으면 409 `INQUIRY_CLOSED`이고 새 문의로 안내한다.
사진: 한 번에 5장, 한 장 10MB, JPG·PNG. 위치 정보는 서버가 지운다. 신분증 같은 서류는 올리지 말라고 화면에 적고, 이메일로 보내라고도 적지 않는다.
탈퇴 유예 중인 회원은 새 문의도 조회도 할 수 없다(1차와 같은 공통 검사, 403 `MEMBER_WITHDRAWAL_PENDING`). 철회한 뒤에 쓰거나 전화·이메일로 받는다.

| 코드 | HTTP | 때 |
|---|---|---|
| `INQUIRY_INPUT_INVALID` | 400 | 유형, 길이, 대상이 맞지 않음 |
| `INQUIRY_PHOTO_INVALID` | 400 | `reason`(TYPE, TOO_LARGE, TOO_MANY, TOO_MANY_PIXELS, BROKEN), `photoIndex`. PDF는 PDF_TOO_MANY, PDF_ENCRYPTED, PDF_TOO_MANY_PAGES, PDF_BROKEN |
| `INQUIRY_PHOTO_BUSY` | 503 | 사진 처리가 몰림. 잠시 뒤 다시 |
| `INQUIRY_REQUEST_TOO_LARGE` | 413 | 요청 전체 크기 |
| `INQUIRY_NOT_FOUND` | 404 | 없거나 남의 문의 |
| `ORDER_NOT_FOUND`, `PRODUCT_NOT_FOUND` | 404 | 고른 주문·주문 상품·반품이 없거나 남의 것, 상품이 없음 |
| `INQUIRY_CLOSED` | 409 | 끝났거나 이어 묻기 기간이 지남 |
| `INQUIRY_STATE_CONFLICT` | 409 | 답변 뒤 철회 등 |
| `INQUIRY_RESTRICTED` | 403 | 문의가 제한된 회원의 상품 문의와 기타 문의. 자기 주문을 고른 배송·주문·교환/반품·A/S 문의와 `ACCOUNT`는 받는다 (CL-223 A) |
| `INQUIRY_NOT_OPEN` | 503 | 기준값이 아직 없음 |

## 2. 상품 Q&A

| 요청 | 인증 | 응답 |
|---|---|---|
| `GET /api/products/{styleNo}/questions?type=&cursor=` (머리글 `X-Sales-Channel`) | 없음 | `{items:[{questionId,type,secret,question,answer,answeredAt,nickname,purchased,createdAt}], nextCursor, totalCount}` 10개씩. `totalCount`는 첫 쪽만 |
| `POST /api/members/products/{styleNo}/questions` (`X-Sales-Channel`) | 회원 | 201 `{questionId}`. 본문 `{type, body, secret, skuId}`(`skuId`는 고르지 않아도 됨) |
| `GET /api/members/me/questions?cursor=` | 회원 | `{items:[{questionId,styleNo,productName,type,secret,question,answer,answeredAt,hiddenReason,rowVersion,createdAt}], nextCursor}` |
| `PUT /api/members/me/questions/{questionId}` | 회원 | 204. 본문 `{type, body, secret, rowVersion}`. 답변 전만 |
| `DELETE /api/members/me/questions/{questionId}` | 회원 | 204. 두 번 눌러도 같다 |

- 비밀글(`secret`)은 공개 목록에서 `question`, `answer`, `nickname`이 비어 있다. "비밀글입니다"와 답변이 달렸는지만 보인다. 본문은 내 질문 목록에서 본다.
- `type`: `SIZE`, `MATERIAL`, `CARE`, `DELIVERY`, `RESTOCK`, `OTHER`. 본문 1,000자. `purchased`는 쓸 때 그 상품을 받은 적이 있는지.
- 금칙어(PM-419 A): 질문을 쓰거나 고칠 때와 관리자가 답변할 때 걸리면 400 `BANNED_WORD_FOUND`와 `words`(쓴 글 안의 걸린 말). 1:1 문의는 막지 않고 관리자 상세의 메시지마다 `roughWords`로 표시만 한다(IM-1422 A). 고객에게는 이 칸이 오지 않는다.
- 오류: 404 `QUESTION_NOT_FOUND`, 409 `QUESTION_ANSWERED`, 409 `ROW_VERSION_CONFLICT`, 429 `QUESTION_DAILY_LIMIT`(하루 10건), 403 `INQUIRY_RESTRICTED`.

## 3. 자주 묻는 질문 (로그인 없음)

| 요청 | 응답 |
|---|---|
| `GET /api/faqs` | `[{faqId, group, question, answer, top}]` 전부 한 번에. 고정(`top`) 먼저, 그다음 순서. 분류 이름은 문의 유형의 대분류와 같은 코드 |
| `POST /api/faqs/{faqId}/view` | 204. 답변을 펼칠 때 |
| `POST /api/faqs/{faqId}/feedback` | 204. 본문 `{helpful}`. 브라우저를 닫을 때까지 질문마다 한 번만 센다(쿠키). 두 번째부터는 조용히 무시한다. 쿠키를 지우면 다시 셀 수 있고 그것까지 막지는 않는다 |

## 4. 관리자

메뉴 `CLM_INQUIRY`, `CLM_PRODUCT_QNA`, `CLM_FAQ`, 동작 `READ`와 `WRITE`(최고 관리자, 고객 응대). 쓰기 요청은 화면이 본 `rowVersion`을 함께 보내고 다르면 409 `ROW_VERSION_CONFLICT`.
**열람 사유 머리글** `X-Access-Reason`(기타면 `X-Access-Reason-Desc`): 문의의 목록·상세·사진·모든 처리, 상품 Q&A의 상세와 처리. 문의 수, Q&A 목록, FAQ는 필요 없다.

| 요청 | 본문 / 조건 |
|---|---|
| `GET /api/admin/inquiries` | `status, type, mine, unassigned, overdue, openOnly, inquiryNo, memberNo, orderNo, from, to, sort(기본 답변 목표 이른 순 / NEW / LAST_MESSAGE), page, size` |
| `GET /api/admin/inquiries/counts` | `{unassigned, mine, overdue, open}` |
| `GET /api/admin/inquiries/assignees` | 담당으로 고를 관리자 `[{adminUserId, name}]` |
| `GET /api/admin/inquiries/{id}` | 상세 |
| `GET /api/admin/inquiries/{id}/attachments/{attachmentId}` | 그림. 열 때마다 접속 기록 |
| `POST …/{id}/assign` | `{adminUserId, rowVersion}`. 비우면 자기 |
| `POST …/{id}/answer` | `{body, askBack, correctedMessageId, rowVersion}`. `askBack` true면 되묻기 |
| `POST …/{id}/memos` | `{body}` 내부 메모. 끝난 문의에도 된다 |
| `POST …/{id}/close` | `{reason: AGENT_CLOSED 또는 DUPLICATE_SPAM, rowVersion}` |
| `POST …/{id}/auto-close-hold` | `{reason, rowVersion}`. 비우면 보류를 푼다 |
| `POST …/{id}/messages/{messageId}/hide` | `{reason, rowVersion}` 고객 화면에서 숨김 |
| `DELETE …/{id}/attachments/{attachmentId}?rowVersion=` | 받지 않는 서류를 지움. 되돌릴 수 없다 |

목록: `{items:[{inquiryId, inquiryNo, kind, type, title, status, receivedAt, dueAt, lastMessageAt, lastMessageWriter, memberNo, orderNo, assignedAdminName, autoCloseHeld}], totalCnt, page, size}`.
상세: 고객의 "한 건" 머리 칸 + `inquiryId, rowVersion, kind, memberNo, assignedAdminName, requestChannel, salesChannel, dueAt, firstRespondedAt, assignedAdminUserId, assignedAt, autoCloseHoldReason, deliveryReport:[{orderItemNo,productName,sizeName,kind,qty}], history:[{beforeStatus,afterStatus,at,byType}], otherInquiries:[{inquiryId,inquiryNo,type,title,status,receivedAt}]`(`canReply` 등 3개는 없음), 글에는 `memo, adminName, customerReadAt, hiddenAt, hiddenReason`이 더 있다. 처리 요청은 모두 바뀐 상세를 돌려준다.

상품 Q&A:

| 요청 | 본문 / 조건 |
|---|---|
| `GET /api/admin/product-questions` | `state(WAITING 답변 전·오래된 순 / ANSWERED / HIDDEN), type, styleNo, page, size` → `{items:[{questionId,styleNo,productName,type,secret,question,answeredAt,answeredByName,hiddenReason,createdAt}], totalCnt, page, size}`. 비밀글의 `question`은 비어 있다 |
| `GET /api/admin/product-questions/{id}` | 상세. `rowVersion, memberNo, colorName, skuNo, questionEditedAt, answer, answerEditedAt, hiddenDetail, hiddenAt`가 더 있다 |
| `PUT …/{id}/answer` | `{body, rowVersion}` 처음 쓰기와 고치기 |
| `POST …/{id}/hide` | `{reason: ABUSIVE, ADVERTISEMENT, PERSONAL_INFO_EXPOSED, OTHER(까닭 필수), detail, rowVersion}` |
| `POST …/{id}/show` | `{rowVersion}`. 작성자가 지운 것은 되돌리지 않는다 |

FAQ: `GET /api/admin/faqs` → `[{faqId, rowVersion, group, question, answer, use, sort, top, viewCount, helpfulCount, notHelpfulCount, writtenByName, editedByName, createdAt, updatedAt}]`, `POST /api/admin/faqs`(201 `{faqId}`)·`PUT /api/admin/faqs/{id}`(204) 본문 `{group, question, answer, use, sort, top, rowVersion}`, `DELETE /api/admin/faqs/{id}?rowVersion=`(204).

## 관리자 상세의 단추 (12-25 더함, 22번 요청)
- 목록의 각 줄에 `overdue`(답변 목표가 지났고 아직 답하지 않음).
- 상세에 `actions: [{action, allowed, reason, message}]`. 문의: `ASSIGN`, `ANSWER`, `ASK_BACK`, `MEMO`, `CLOSE`, `AUTO_CLOSE_HOLD`, `HIDE_MESSAGE`, `DELETE_FILE`. 상품 Q&A: `ANSWER`, `HIDE`, `SHOW`. `reason`은 `NO_PERMISSION`, `STATE`, `WRITER_DELETED`.
- 글마다 `hideable`(숨길 수 있는 글). 사진은 `deleted`가 아니면 지울 수 있다.

## 상담 만족도와 악성 표시 (CL-224 A, IM-1419 B. 12-25 오후, 표를 기다리는 중이라 DB 시험 전)

- 고객 상세에 `satisfaction {score, comment, submittedAt, until}`(묻지 않은 문의는 null)과 `canRate`. `POST /{문의번호}/satisfaction {score 1~5, comment}`는 상세를 돌려준다. 문의마다 한 번이고 고치지 못한다. 끝난 뒤 7일이 지났거나 이미 남겼으면 409 `INQUIRY_STATE_CONFLICT`.
- 묻는 문의: 상담원이 답했고 상담원이나 자동 종료로 끝난 것. 답 없이 닫은 것, 철회, 탈퇴로 닫힌 것, 개인정보 요구, 권리침해 신고에는 묻지 않는다.
- 관리자 상세에 같은 `satisfaction`과 `abuse {messageId, reason, detail, markedByName, markedAt}`, `actions`에 `ABUSE_MARK`·`ABUSE_UNMARK`. 목록 조건 `abuseOnly`, 줄의 `abuse`. 악성 표시는 고객 응답에 넣지 않는다.
- `POST /api/admin/inquiries/{id}/abuse {messageId, reason, detail, rowVersion}`(까닭 INSULT, THREAT, SEXUAL, REPEATED, OTHER. OTHER면 detail 필수), `…/abuse/remove {reason, rowVersion}`.
- `GET /api/admin/inquiry-satisfaction?months=6`(1~24, 문의 조회 권한, 열람 사유 없음) → `[{month, closedCnt, ratedCnt, responsePercent, averageScore, smallSample}]`. `closedCnt`는 그 달에 끝났고 만족도를 물은 문의다. 0건이면 `responsePercent`와 `averageScore`는 null.

## PDF 첨부 (CL-225 B, 12-25 오후에 더함)

- `GET /options`의 `pdfAllowed`가 true일 때만 PDF를 고를 수 있게 한다. 변환 컨테이너(`infra/pdf-render`)를 켜지 않은 서버에서는 false이고 PDF는 400 `TYPE`이다.
- 사진과 같은 `photos` 자리에 넣는다. PDF는 글 하나에 1개, 10MB, 20쪽(`pdfPageMax`)까지이고 사진 수(5)에 함께 센다. 바꾸는 데 몇 초가 걸릴 수 있어 "보내는 중"을 보인다(길면 1분).
- 저장되는 것은 쪽마다 새로 그린 그림이다. 상세의 사진 목록에 `진단서.pdf (1/3)`처럼 쪽 수만큼 나온다. 원본 PDF는 저장하지 않는다. 한 쪽이라도 바꾸지 못하면 모두 거절한다.
- 신분증과 주민등록번호가 보이는 서류는 받지 않는다는 안내는 사진과 같다.
