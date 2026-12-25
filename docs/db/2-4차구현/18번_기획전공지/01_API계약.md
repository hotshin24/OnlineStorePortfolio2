# 기획전과 공지 API 계약

18번, 2026-12-25. 규칙의 원본은 `docs/db/3차재설계/기획전공지_확정표_2026-12-25.md`(사용자 승인 08:26). 코드는 브랜치 `s18-exhibition`.

## 1. 고객 API
29번 초안 `29번_API계약_초안.md`의 4장(E-1~E-4)과 5장(N-1~N-3)을 그대로 쓴다. 정한 것:
- 고객에게는 언제나 **승인되어 진행 중인 게시 버전**만 나간다. 고치는 중인 내용은 새지 않는다.
- 끝남, 숨김, 다른 채널, 없는 번호는 모두 404(`EXHIBITION_NOT_FOUND`, `NOTICE_NOT_FOUND`)로 같다.
- E-3의 순서: 고정(핀) → 정한 순서 → 품절은 맨 뒤. `sort`를 주면 그 정렬만 쓰고 품절은 맨 뒤.
- 공지 본문은 글자다. HTML로 그리지 않는다.

## 2. 관리자 공통
메뉴 `PRM_EXHIBITION`, `PRM_NOTICE`, 동작 `READ`, `WRITE`, `APPROVE`. 지금은 최고 관리자만 가진다. 개인정보가 없어 열람 사유 머리글은 필요 없다.
모든 저장과 처리는 화면이 본 `rowVersion`을 보내고 다르면 409 `ROW_VERSION_CONFLICT`. 처리 요청은 바뀐 상세를 돌려준다.

상태: `DRAFT` 작성, `IN_REVIEW` 검수 대기, `SCHEDULED` 예약, `PUBLISHED` 공개, `ENDED` 종료, `REVOKED` 철회, `EMERGENCY_HIDDEN` 긴급 숨김.

| 처리 (`POST …/{id}/…`) | 권한 | 될 때 | 본문 |
|---|---|---|---|
| `request-review` 검수 요청 | WRITE | 작성, 긴급 숨김 | `{rowVersion}` |
| `reject` 반려 | APPROVE | 검수 대기 | `{reason, rowVersion}` |
| `approve` 승인 | APPROVE | 검수 대기. 내용을 쓴 사람이 아니어야 함 | `{publishReason, publishDetail, rowVersion}` |
| `unschedule` 예약을 거두고 고치기 | WRITE | 예약 | `{rowVersion}` |
| `emergency-hide` 긴급 숨김 | WRITE | 고객에게 보이는 동안 | `{reason, rowVersion}` |
| `revoke` 철회 (되돌릴 수 없음) | WRITE | 종료·철회가 아닐 때 | `{reason, rowVersion}` |

- `publishReason`은 이미 공개한 적이 있는 것을 다시 승인할 때만 필요하다: `WORDING_CHANGE`, `BENEFIT_CHANGE`, `ERROR_CORRECTION`(이때 `publishDetail` 필수). 처음 공개와 긴급 숨김 뒤 다시 공개는 서버가 정한다.
- **공개 중에 저장하면** 그 순간 검수 대기가 되고, 승인할 때까지 고객은 앞 내용을 본다. 검수 대기 중에는 저장할 수 없다(반려한 뒤 고친다). 예약은 거둔 뒤 고친다.
- 고객에게 보이는 동안에는 시작 시각을 미래로 옮길 수 없다.
- 상세의 `actions: [{action, allowed, reason, message}]`로 단추를 켠다. `action`: `EDIT`, `DELETE`, `REQUEST_REVIEW`, `REJECT`, `APPROVE`, `UNSCHEDULE`, `EMERGENCY_HIDE`, `REVOKE`. `reason`: `NO_PERMISSION`, `STATE`, `SAME_ADMIN`(자기가 쓴 것), `KEEP_30_DAYS`(유출 공지).
- `changedItems`: 마지막으로 게시한 내용과 지금 저장된 내용이 다른 칸(`["name","sections"]`). 게시한 적이 없으면 `null`.

오류: 404 `EXHIBITION_NOT_FOUND`·`NOTICE_NOT_FOUND`, 400 `DISPLAY_INPUT_INVALID`, 409 `DISPLAY_STATE_CONFLICT`, 409 `DISPLAY_SAME_ADMIN`, 409 `DISPLAY_DISCOUNT_OVERSTATED`(`maxDiscountRt` 문구가 실제 최대 할인율보다 큼, 응답에 `actualMaxDiscountRt`), 400 `DISPLAY_IMAGE_INVALID`.

## 3. 관리자 기획전 `/api/admin/exhibitions`

| 요청 | 내용 |
|---|---|
| `GET ?status=&type=&keyword=&page=&size=` | `{items:[{exhibitionId, exhibitionNo, type, name, displayName, status, startAt, endAt, visible, writtenByName, reviewRequestedAt, updatedAt}], totalCnt, page, size}`. `visible`은 지금 고객에게 보이는 버전이 있는지 |
| `GET /{id}` | 상세(아래) |
| `POST` | 201 상세. 본문은 아래 "저장" (`rowVersion` 없이) |
| `PUT /{id}` | 저장. 탭과 상품까지 전부 보낸다. 보내지 않은 탭과 상품은 지워진다 |
| `DELETE /{id}?rowVersion=` | 한 번도 공개하지 않은 작성 상태만 |
| `GET /{id}/versions` | 게시 버전 `[{version, startAt, endAt, changeReason, changeDetail, changedItems, endReason, writtenByName, approvedByName, approvedAt, retainUntilAt, content}]` |
| `GET /products?keyword=` | 넣을 상품 찾기 `[{styleId, styleNo, styleName, thumbnailUrl, colors:[{styleColorId, colorName}]}]` 최대 20개 |
| `POST /products/lookup` `{styleNos:[…]}` | 품번 1~300개로 한 번에 `{items:[위와 같음], missing:["못 찾은 품번"]}` |
| `GET /campaigns` | 고를 캠페인 `[{campaignId, name}]`. 비면 칸을 그리지 않고 `null` |
| `POST /images` (multipart `image`) | 201 `{path, url}`. `url`은 바로 볼 수 있는 주소. JPG·PNG 10MB. 받은 `path`를 저장 본문에 넣는다 |

저장:
```json
{"rowVersion": 3, "type": "SALE", "campaignId": null, "name": "26FW 블랙프라이데이", "displayName": "Black Friday", "summary": "…", "benefitNotice": "…", "maxDiscountRt": 40,
 "pcImage": "exhibitions/…", "mobileImage": "exhibitions/…", "startAt": "2026-12-26T00:00:00", "endAt": null, "channels": null,
 "detailPage": true, "detailPriority": 1,
 "sections": [{"sectionId": 7, "name": "Coats", "description": null, "pcImage": null, "mobileImage": null, "alt": null, "defaultSort": "RECOMMEND", "startAt": null, "endAt": null, "channels": null, "use": true,
   "items": [{"styleId": 1, "styleColorId": null, "pin": 1, "pinStartAt": null, "pinEndAt": null, "endAt": null, "note": null}]}]}
```
- 탭과 상품의 순서는 배열 순서다. 새 탭은 `sectionId` 없이 보낸다. `type`은 만든 뒤 바꿀 수 없다. `channels`는 `null`이면 모두, 아니면 `["PC","MOBILE_WEB","APP"]`의 일부.
- 이미지는 PC와 모바일을 함께 넣거나 함께 비운다. 탭 이미지가 있으면 `alt`가 필수다.
- `defaultSort`: `RECOMMEND`(정한 순서), `NEW`, `PRICE_ASC`. 탭 20개, 탭마다 상품 300개까지(구현 상수).
- 한 탭에 같은 상품을 두 번 넣을 수 없다(컬러를 정하면 컬러마다 하나). 같은 핀 순서의 기간이 겹치면 400.
- 상세 = 저장 칸 + `exhibitionId, exhibitionNo, status, visible, rejectionReason, revocationReason, writtenByName, reviewRequestedAt, approvedByName, approvedAt, discount:{maxRt, minRt, productCount, maxRtProductCount}, actions, history:[{beforeStatus, afterStatus, at, byName}]`. 상품에는 `styleNo, styleName, colorName, thumbnailUrl, salePriceAmt, discountRt, soldOut, visible`이 더 있다.

## 4. 관리자 공지 `/api/admin/notices`
`GET ?status=&type=&keyword=&page=&size=`, `GET /{id}`, `POST`, `PUT /{id}`, `DELETE /{id}?rowVersion=`, `GET /{id}/versions`와 2장의 처리 6개.
저장: `{rowVersion, type, title, body, topFixed, startAt, endAt, incidentNo}`. `type`: `GENERAL`, `EVENT_RESULT`, `PII_BREACH`, `REVIEW_POLICY`, `TERMS_CHANGE`(만든 뒤 바꿀 수 없음). 본문 20,000자.
유출 공지 `PII_BREACH`: `incidentNo`(`PIB20261210-01` 모양), `endAt`(시작 + 30일 이상), 맨 위 고정이 필수다. 30일 안에는 숨기거나 철회할 수 없고, 틀렸으면 고쳐서 승인받는다.

## 12-25 오후에 고친 것 (23번의 독립 확인)

- **승인할 수 없는 사람:** 마지막 승인 뒤에 등록하거나 고쳤거나 검수를 요청한 적이 있는 사람 모두 (`DISPLAY_SAME_ADMIN`). 전에는 검수를 요청한 사람만 막아, 다른 사람이 요청해 주면 자기 글을 승인할 수 있었다. 고친 사람은 작업 로그로 안다.
- **예약한 공개:** 승인 뒤에 할인이 끝나 할인율 문구가 실제보다 커졌으면 10분을 기다려 본 뒤 공개하지 않는다. 상태는 `DRAFT`, 까닭은 `rejectionReason`에 있고 배치 담당자에게 알린다.
- **매일 검증의 할인율:** 고치는 중인 행이 아니라 고객이 보는 게시 버전으로 센다.
- **상품 상세의 기획전 링크:** 게시 버전의 내용을 번호로 기억해 매번 읽지 않는다. 무엇이 진행 중인지는 매번 DB에서 읽으므로 긴급 숨김은 바로 반영된다.
- **한계:** 올린 이미지는 승인 전에도 32자리 무작위 주소를 아는 사람은 열 수 있다. 주소는 고객 API에 나가지 않는다.
- **유출 공지:** "개인정보 유출 대응"에 등록된 사고 번호만 받는다(없으면 400). 끝난 사고는 새로 승인하지 못하고(409), 이미 보이는 공지를 바로잡는 것은 된다. 공지는 쓴 사람이 아닌 관리자가 승인해야 보인다. "승인된 사고"를 사고 자체의 승인 단계로 더 볼지는 정하지 않았다(사고에는 승인 단계가 없음).
- 쓴 사람의 기록(작업 로그)은 저장과 함께 커밋한다. 유출 공지는 그 사고를 등록한 관리자도 승인하지 못한다. 사고를 종료해도 이미 보이는 공지는 내려가지 않는다(30일 보장).
