# 메인 화면 편성과 고객 메뉴: API 계약 (18번, 2026-12-25)

근거: PM-199 A, PM-401 A, 9번의 `메인메뉴_확정표_2026-12-25.md`. 가지 `s18-home`. **아직 시험을 통과하지 않았다.**

## 1. 고객

| 주소 | 답 |
|---|---|
| `GET /api/home` (머리글 `X-Sales-Channel`) | `{version, metaTitle, metaDescription, shareImageUrl, sections}`. 보일 판이 없으면 `version: null`, `sections: []`이고 화면은 앱의 설정값을 보인다 |
| `GET /api/menus` | 지금 `/api/categories`와 같은 모양의 트리 + `genderFixed`. 중지한 메뉴는 오지 않는다 |
| `GET /api/menus/redirect?path=` | `{path}`. 옛 주소(대문자, 밑줄)와 중지한 메뉴를 지금 쓰는 메뉴로. 갈 곳이 없으면 null이고 전체 상품을 보인다 |
| `GET /api/products?menu=outer/coat&gender=&sort=&cursor=&size=` | 상품 목록과 같은 모양. `sort`를 빼면 메뉴의 기본 정렬이고 그때만 고정한 상품이 앞에 온다. 없는 메뉴는 빈 목록 |
| `GET /api/products/{품번}?menu=` | `menuPathKey`가 더해진다. `menu`는 눌러 들어온 메뉴(선택). 그 메뉴에 없는 상품이면 관리 분류로 고른다. null이면 All만 |

`sections`의 한 칸: `kind`(BANNER, PRODUCTS, NEW_IN, EXHIBITIONS, TEXT), `title`, `text`, `moreHref`. 값이 없는 칸은 오지 않는다.
- BANNER: `layout`(HERO, IMAGE_LEFT, IMAGE_RIGHT, TILE)과 `banners: [{title, text, pcImageUrl, mobileImageUrl, alt, href, ctaLabel}]`. **배너는 언제나 배열이다.** TILE이 아니어도 둘 이상일 수 있다.
- PRODUCTS, NEW_IN: `products`(상품 카드 + `featuredStyleColorId`). EXHIBITIONS: `exhibitions`(기획전 목록과 같은 모양).
- 보이지 않는 상품, 끝난 기획전, 내린 글을 여는 칸은 빠지고, 남은 칸이 없는 구역은 오지 않는다.
- `href`는 `/products/…`, `/exhibition/…`, `/stories/…`, `/category/…`이거나 우리 사이트 안의 주소, `https://` 주소다.

## 2. 관리자: 메인 `/api/admin/home-pages` (메뉴 `PRM_DISPLAY_PAGE`)

| 주소 | 하는 일 |
|---|---|
| `GET ?status=&page=&size=` | 판 목록. `visible`은 지금 고객에게 보이는 판 |
| `GET /{id}` | 상세. `sections`, `missing`, `actions`(EDIT, DELETE, REQUEST_REVIEW, REJECT, APPROVE, UNSCHEDULE, EMERGENCY_HIDE, REVOKE, COPY), `history` |
| `GET /{id}/preview?channel=&at=` | 고객이 볼 모양. `at`을 빼면 그 판이 시작하는 시각 |
| `GET /targets?type=PRODUCT·EXHIBITION·CONTENT&keyword=` | 칸이 여는 곳 찾기. 메뉴는 메뉴 목록에서 고른다 |
| `POST /images` | 사진. `{path, url}`. 저장할 때 `path`를 보낸다 |
| `POST {copyOf?}` | 새 판(작성). `copyOf`를 빼면 지금 보이는 판을 베낀다. 되돌리기는 예전 판을 베끼는 것 |
| `PUT /{id}` | 통째로 저장. 작성 상태만 |
| `POST /{id}/request-review`, `/approve`, `/reject`, `/unschedule`, `/emergency-hide`, `/revoke`, `DELETE /{id}` | `rowVersion`, 까닭이 필요한 것은 `reason` |

저장 본문: `{rowVersion, name, changeReason, metaTitle, metaDescription, shareImage, startAt, endAt, sections: [{type, layout, title, text, moreUrl, menuId, gender, limit, startAt, endAt, channels, items: [{styleId, styleColorId, exhibitionId, contentId, menuId, url, title, text, button, pcImage, mobileImage, alt, startAt, endAt}]}]}`. `type`은 BANNER, PRODUCT_LIST, AUTO(신상품 줄), EXHIBITION_LIST, TEXT. 순서는 배열의 순서.
- 시작이 이미 지난 판을 승인할 때 더 늦게 시작한 판이 보이고 있으면 409: 승인해도 보이지 않기 때문이다.
- 지금 판과 바로 앞 판은 끝나지 않고 남는다. 긴급 숨김 때 바로 앞 판이 보여야 하기 때문이다. 뒤 판 둘에 가려지면 끝난다.

## 3. 관리자: 고객 메뉴 `/api/admin/display-menus` (메뉴 `PRM_DISPLAY_CATEGORY`)

`GET`(목록: 켜진 조건 수, 상품 수), `GET /options`, `GET /products?keyword=`, `GET /{id}`(`rules`, `items`, `redirectPath`), `POST {parentPath, code, name, nameEn, sort, defaultSort, responsibleAdminUserId}`, `PUT /{id}`(주소는 바꾸지 못함), `PUT /{id}/rules {rowVersion, rules: [{type, inclusion, targetId, gender, startAt, endAt, on, reason}]}`, `POST /{id}/rules/preview`(저장하지 않고 상품 수), `PUT /{id}/items {rowVersion, items: [{styleId, inclusion, pin, pinStartAt, pinEndAt, endAt, reason}]}`, `POST /{id}/stop {rowVersion, reason, detail, successorId}`, `POST /{id}/resume`.
- 승인 없이 바로 바뀐다. 앞뒤 값이 작업 로그에 함께 남는다. 지우기는 없고 중지한다.
- `defaultSort`는 NEW와 PRICE_ASC만 받는다. 나머지 정렬은 목록 API에 아직 없다.
- 상품 수는 PC 채널 기준이다.

## 4. 정한 해석

- 빼는 조건만 있고 넣는 조건이 없으면 빈 메뉴다.
- 위의 메뉴가 중지되면 아래 메뉴도 보이지 않는다(서버는 아래부터 중지하게 한다).
- 카테고리 메인, 브랜드관, 랜딩은 받지 않는다. 메인만 연다.
- 상품 2,000개에서의 속도는 재지 않았다. 목록을 열 때마다 보이는 상품을 모두 읽어 조건을 판정한다.

## 5. 연관 상품 (PC-403 A, PC-406 A). 아직 시험을 통과하지 않았다

`GET /api/products/{품번}/related` (머리글 `X-Sales-Channel`) → `{컬러 코드: [{type, title, colorCd, product}]}`. `product`는 상품 카드, `colorCd`는 먼저 보일 컬러(고르지 않았으면 null), `title`이 null이면 유형의 기본 말을 쓴다. 화면은 고른 것을 따로 한 줄로 보이고, 같은 분류의 신상품 줄("You may also like")은 그 아래에 언제나 그대로 둔다(IM-1571 A). 두 줄은 섞지 않는다. 빈 배열인 컬러는 고른 줄이 없다.
- 지금 살 수 있는 것만 온다(판매 중지, 단종, 품절, 판매 전은 빠졌다가 다시 팔면 돌아온다).
- 셋업 짝은 한쪽에서 골라도 양쪽에 보인다. "품절 때 대신"은 보고 있는 컬러를 살 수 없을 때만 보인다.

관리자 `/api/admin/styles/{styleId}/relations`(메뉴 `PRD_STYLE`, 기준 상품의 담당 브랜드): `GET` → `{items, colors}`, `POST {baseColorId, type, styleId, colorId, title, startAt, endAt}`, `PUT /{id}`(+ `rowVersion`), `PUT /{id}/on {rowVersion, on}`, `PUT /order {items: [{relationId, rowVersion}]}`, `DELETE /{id}?rowVersion=`. 모두 고친 뒤의 목록을 돌려준다. `status`: VISIBLE, HIDDEN, BEFORE_PERIOD, ENDED, WAITING, SOLD_OUT, SUSPENDED, DISCONTINUED, NOT_DISPLAYED. `fromOther`인 줄은 상대가 고른 셋업 짝이라 여기서 고치지 못한다. 한 상품에 50줄까지(구현 상수).
