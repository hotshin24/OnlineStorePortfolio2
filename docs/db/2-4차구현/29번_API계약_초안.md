# 찜, 상품 알림, 기획전, 공지의 고객 API 계약 초안 (29번 → 서버 담당, 2026-12-25)

**2~3장은 26번이 이 모양 그대로 만들었다(브랜치 s26-wishlist `9a4f8f53b`, 시험 통과는 아직 듣지 못함). 4~5장은 18번이 그대로 쓰기로 했고(`18번_기획전공지/01_API계약.md`) 코드는 아직 없다.** 시험을 통과한 서버와 이어 보기 전에는 가짜 응답만 쓴다. 고객센터의 계약은 18번의 `18번_고객센터/01_API계약.md`다. 기준은 9번의 확정표 두 개다.

## 1. 공통

- 회원 API는 `/api/members/me/…`, 머리글 `Authorization: Bearer`, `X-Sales-Channel: PC|MOBILE_WEB|APP`. 고객 공개 API는 로그인 없이, `X-Sales-Channel` 필수.
- 시각은 KST ISO(`2026-12-25T10:00:00`), 금액은 원 단위 정수. 값이 없으면 칸을 빼거나 null, 화면은 둘을 같게 본다.
- 목록은 커서: 요청 `cursor`(처음엔 없음), `size`, 응답 `{ items, nextCursor, totalCount }`. `totalCount`는 첫 쪽만. 상품 목록은 지금 1차와 같은 `totalCnt`(ProductPage)를 그대로 쓴다.
- 오류는 1차와 같은 Problem JSON의 `code`.
- 회원 응답은 `Cache-Control: no-store`.
- `{상품 카드}`는 1차 `ProductCard` 그대로다(새 칸을 넣지 않는다).

## 2. 찜

| # | 메서드와 경로 | 하는 일 |
|---|---|---|
| W-1 | `GET /api/members/me/wishlist?cursor=&size=20` | 찜 목록, 찜한 일시가 새 것부터 |
| W-2 | `GET /api/members/me/wishlist/keys` | 찜한 컬러 번호만. 카드의 북마크 표시용 |
| W-3 | `PUT /api/members/me/wishlist/{styleColorId}` | 찜하기. 이미 있으면 그대로 200(처음 찜한 일시, 화면, 가격을 바꾸지 않음) |
| W-4 | `DELETE /api/members/me/wishlist/{styleColorId}` | 지우기. 없어도 204 |

```
W-1 200  { "items": [{
             "wishlistItemId": 31, "styleColorId": 1204, "wishlistedAt": "2026-12-25T10:00:00",
             "available": true,                      보이는 상품·컬러인가. false면 아래 가운데 styleNm, colorDisplayNm만 준다
             "styleNo": "MW26FWKN101", "styleNm": "Lambswool Crewneck", "colorCd": "NV", "colorDisplayNm": "Navy",
             "thumbnailUrl": "styles/…", "hoverImageUrl": "styles/…",
             "salePriceAmt": 109000, "compareBasePriceAmt": null, "discountRt": 0,
             "saleState": "ON_SALE", "saleStartAt": null, "soldOut": false,
             "preferredSkuId": 5530, "source": "PRODUCT_DETAIL",
             "sizes": [{ "skuId": 5530, "sizeCd": "M", "salePriceAmt": 109000, "soldOut": true, "purchasable": false, "remainingQty": null, "saleState": "ON_SALE" }]
           }], "nextCursor": "…", "totalCount": 12 }
W-2 200  { "styleColorIds": [1204, 1377] }
W-3 요청 { "source": "PRODUCT_DETAIL|PRODUCT_LIST|EXHIBITION|RECOMMENDATION", "preferredSkuId": 5530, "exhibitionNo": "EXH2612-0001" }
         preferredSkuId, exhibitionNo는 없어도 됨. exhibitionNo는 source가 EXHIBITION일 때만
    200  { "wishlistItemId": 31, "wishlistedAt": "…" }
    400 INVALID_REQUEST (다른 컬러의 사이즈, 모르는 source) · 404 PRODUCT_NOT_FOUND (보이지 않는 상품)
```

- 판매 상태, 품절, 가격은 상품 상세와 같은 판정(`ProductQueryService.judge`)을 쓴다. 화면마다 다르면 안 된다.
- `exhibitionNo`가 이미 끝난 기획전이면 오류로 하지 말고 번호 없이 저장하는 것을 제안한다. 끝나는 순간에 누른 고객의 찜이 실패하지 않게.
- 26번이 정한 것(12-25, 코드로 확인): 내려간 상품은 `available=false`와 이름만 남고, **단종한 상품의 찜은 행을 지워 목록에서 사라진다**(상품 42 세부 B). 다른 사이즈로 다시 찜해도 `preferredSkuId`는 처음 값이다. `size`는 50까지이고 더 크게 보내면 50으로 줄인다. `saleState`는 `COMING_SOON|ON_SALE|SUSPENDED|ENDED`이고, 보이는데 판매가 끝난 컬러도 `available=true`로 온다.
- 26번이 더한 것(12-25, 시험 전, 커밋 번호는 아직): `sizes[]`에 `saleState`, 항목에 처음 찜한 화면 `source`. 재입고 신청이 되는 사이즈는 `soldOut`이고 `saleState`가 `ON_SALE`이나 `SUSPENDED`인 것이다. 되돌리기(Undo)는 받은 `source`와 `preferredSkuId`를 그대로 PUT한다. 찜한 때는 새로 잡혀 맨 앞에 오고, `EXHIBITION`이어도 기획전 번호 없이 저장된다. `available=false`이거나 `source`가 W-3이 받는 네 값이 아니면(`UNKNOWN` 등) Undo를 보이지 않는다.
- `discountRt`는 1차 카드와 같은 계산이다. 비교 기준가가 없을 때의 값도 카드와 같으므로 화면은 카드의 표시 규칙을 그대로 쓴다. 다른 사이즈로 바꾸려면 지웠다가 다시 찜해야 하므로, 이미 찜한 상품에서 사이즈를 바꿔도 "Saved"의 뜻은 컬러뿐이다(사이즈까지 저장됐다고 말하지 않는다).
- W-1의 정렬 키는 (찜한 일시, 찜 번호). 같은 일시가 있어도 빠지거나 겹치지 않게.

## 3. 상품 알림 (재입고, 발매)

| # | 메서드와 경로 | 하는 일 |
|---|---|---|
| L-1 | `POST /api/members/me/product-alerts` | 신청. 새로 만들면 201, 이미 기다리는 신청이 있으면 그것을 200. 보낸 뒤나 실패 뒤면 그 행을 대기로 되돌리고 200 |
| L-2 | `GET /api/members/me/product-alerts?cursor=&size=20` | 내 신청, 신청 일시가 새 것부터 |
| L-3 | `GET /api/members/me/product-alerts/keys` | 기다리는 신청의 대상만. 단추 표시용 |
| L-4 | `DELETE /api/members/me/product-alerts/{alertId}` | 취소. 없어도 204. 남의 신청도 204이고 지우지 않음 |

```
L-1 요청 { "type": "RESTOCK", "skuId": 5530, "source": "PRODUCT_DETAIL|CART|WISHLIST" }
         { "type": "LAUNCH", "styleColorId": 1204, "source": "PRODUCT_DETAIL|WISHLIST" }        재입고의 컬러는 서버가 SKU에서 찾음
    201/200 { "alertId": 88, "type": "RESTOCK", "status": "WAITING", "requestedAt": "…", "expiresAt": "2027-03-25T10:00:00" }
    404 PRODUCT_NOT_FOUND · 409 PRODUCT_ALERT_NOT_SOLD_OUT · 409 PRODUCT_ALERT_ALREADY_ON_SALE
    409 PRODUCT_ALERT_LIMIT_EXCEEDED { "limit": 50 }
L-2 200  { "items": [{ "alertId": 88, "type": "RESTOCK", "status": "WAITING|SEND_REQUESTED|SENT|FAILED",
             "requestedAt": "…", "sentAt": null, "expiresAt": "…",
             "available": true, "canRequestAgain": false,
             "styleNo": "…", "styleNm": "…", "styleColorId": 1204, "colorCd": "NV", "colorDisplayNm": "Navy",
             "skuId": 5530, "sizeCd": "M", "thumbnailUrl": "…" }], "nextCursor": null, "totalCount": 3 }
L-3 200  { "restock": [{ "skuId": 5530, "alertId": 88 }], "launch": [{ "styleColorId": 1204, "alertId": 90 }] }
```

- `expiresAt`은 `DELETE_DUE_AT`이다. 발매 대기는 null일 수 있다. 판매 시작이 정해진 발매 신청은 "시작 + 보관 날수"라 **기다림이 끝나는 날이 아니다.** 화면은 재입고의 대기에만 끝나는 날을 보인다.
- 26번이 정한 것(12-25, 코드로 확인): `PRODUCT_ALERT_NOT_SOLD_OUT`은 살 수 있는 사이즈뿐 아니라 **판매 전인 사이즈**에도 온다. 판매가 끝난 사이즈는 404. 한도 50은 기다리는 것과 보내는 중인 재입고 신청만 센다. 내려간 상품의 신청은 `styleNo`, `colorCd`, `thumbnailUrl`이 null이다.
- **알림 보내기는 서버 설정(`shop.member.product-alert.send-enabled`)으로 꺼져 있다.** 신청은 되지만 메시지가 나가지 않으므로, 보내기가 승인되어 켜지기 전에는 화면 스위치 `NEXT_PUBLIC_PRODUCT_ALERTS`도 켜지 않는다.
- 신청과 "다시 들어옴"이 겹칠 때: 신청하는 순간 품절이 아니면 409. 신청 직후 들어왔으면 보내기 작업이 잡는다.

## 4. 기획전 (로그인 없음)

| # | 메서드와 경로 | 하는 일 |
|---|---|---|
| E-1 | `GET /api/exhibitions?cursor=&size=12` | 진행 중 버전이 있는 기획전, 노출 시작이 새 것부터 |
| E-2 | `GET /api/exhibitions/{exhibitionNo}` | 머리 내용과 탭 목록. 보일 상품이 없는 탭은 뺌 |
| E-3 | `GET /api/exhibitions/{exhibitionNo}/sections/{sectionId}/products?sort=&cursor=&size=40` | 그 탭의 상품. 응답은 1차 상품 목록과 같은 모양 |
| E-4 | `GET /api/products/{styleNo}/exhibitions` | 상세에 보이기를 켠 기획전, 우선순위 앞의 1개. 없으면 빈 배열 |

```
E-1 200  { "items": [{ "exhibitionNo": "EXH2612-0001", "type": "CAMPAIGN|COLLECTION|SALE|BRAND_WEEK|NEW_ARRIVAL",
             "name": "…", "summary": "…", "pcImageUrl": "…", "mobileImageUrl": "…",
             "startAt": "2026-12-26T00:00:00", "endAt": null }], "nextCursor": null, "totalCount": 2 }
E-2 200  E-1의 한 건 + { "benefitNotice": "…", "maxDiscountRt": 40,
             "sections": [{ "sectionId": 7, "name": "Coats", "description": "…", "pcImageUrl": null, "mobileImageUrl": null, "alt": null,
                            "defaultSort": "RECOMMEND", "productCount": 12 }] }
E-3 200  ProductPage { items: [ProductCard + "featuredStyleColorId"], nextCursor, totalCnt }      sort = 없음(탭의 기본 순서) | NEW | PRICE_ASC
    404 EXHIBITION_NOT_FOUND (E-2, E-3. 없음, 끝남, 숨김, 채널에 안 보임을 가리지 않음)
E-4 200  [{ "exhibitionNo": "EXH2612-0001", "name": "…" }]
```

- `featuredStyleColorId`: 담당자가 컬러를 정해 넣은 상품. 카드가 그 컬러를 먼저 고른다.
- 한 탭에 같은 스타일의 두 컬러를 따로 넣을 수 있다(DB가 (탭, 스타일, 컬러)로 막음). 그러면 같은 `styleId`가 두 번 오므로 화면의 겹침 제거 키를 `styleId`가 아니라 (`styleId`, `featuredStyleColorId`)로 써야 한다.
- 커서는 핀 → 수동 순서 → 품절 맨 뒤의 순서에서도 이어져야 한다. 더 읽는 사이 품절이 되면 같은 상품이 두 번 오거나 빠질 수 있다. 화면은 겹친 것만 거른다.

## 5. 공지 (로그인 없음)

| # | 메서드와 경로 | 하는 일 |
|---|---|---|
| N-1 | `GET /api/notices?cursor=&size=20` | 상단 고정이 먼저, 그다음 게시 시작이 새 것부터 |
| N-2 | `GET /api/notices/{noticeId}` | 한 건 |
| N-3 | `GET /api/notices/important` | 진행 중인 유출 공지. 없으면 빈 배열. 띠에만 씀(IM-1566이 A나 B일 때) |

```
N-1 200  { "items": [{ "noticeId": 3, "type": "GENERAL|EVENT_RESULT|PII_BREACH|REVIEW_POLICY|TERMS_CHANGE",
             "title": "…", "topFixed": true, "postedAt": "…" }], "nextCursor": null, "totalCount": 3 }
N-2 200  N-1의 한 건 + { "body": "글자, 줄바꿈 \n", "version": 2, "updatedAt": "…" }        404 NOTICE_NOT_FOUND
N-3 200  [{ "noticeId": 3, "title": "…" }]
```

- `postedAt`은 첫 게시 버전의 시작, `updatedAt`은 지금 버전의 시작(버전 2부터).
- 본문은 태그 없는 글자(9번 확인, 허용 태그 목록은 정한 적 없음).

## 6. 1차에서 바뀌어야 하는 것 (3번에 물을 것)

- 상품 상세 응답의 컬러에 판매 시작 시각 `saleStartAt`이 숨겨져 있다(`ProductDetail`의 `@JsonIgnore`). "On sale from …"을 보이려면 판매 전 컬러에 한해 줘야 한다. 주지 않으면 화면은 "Coming soon"만 쓴다.
- 탈퇴 확정 때 찜과 알림 신청을 지운다(확정표 3장).

## 7. 시험을 나누는 법

| | 가짜 응답 시험 | 실제 서버 연동 시험 |
|---|---|---|
| 무엇으로 | `frontend/e2e/mock`의 가짜 서버. 이 문서의 모양 | 진짜 백엔드와 MySQL, 데모 데이터 |
| 볼 것 | 화면 상태, 문구, 키보드, 390·768·1280px, 오류 답, 답이 끊김, 빠르게 두 번 누름 | 저장된 행, 다시 찜해도 한 행, 50개 한도, 남의 신청, 품절과 재입고의 순간, 긴급 숨김 뒤 404, 탈퇴 뒤 지워짐 |
| 파일 이름 | `mock/wishlist.spec.ts` 등, 제목 앞에 "[가짜 응답]" | `tests/customer/wishlist.spec.ts` 등 |
| 통과했을 때 할 수 있는 말 | "화면이 계약대로 그린다" | "기능이 된다" |

**가짜 응답 시험만 통과한 기능은 완료라고 적지 않는다.** 실제 연동 뒤에 23번이 확인한다.
