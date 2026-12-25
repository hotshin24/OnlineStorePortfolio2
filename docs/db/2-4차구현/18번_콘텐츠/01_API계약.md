# 코디·룩북·매거진 API (18번, 2026-12-25)

코드는 `ContentService`, `StoryQueryService`, 표는 V281. 화면의 제안(22번 `관리자화면/14`, 29번 `29번_콘텐츠_…고객화면.md` 4장)을 거의 그대로 받았다. 다른 곳은 굵게 적었다.

## 1. 고객 (`X-Sales-Channel` 필요, 로그인 없음)

| 경로 | 응답 |
|---|---|
| GET `/api/stories?type=&cursor=&size=12` | `{items:[{contentNo, type, title, summary, imageUrl, imageAlt, disclosure, postedAt}], nextCursor, totalCount, types}`. `types`는 글이 있는 종류만. `totalCount`는 첫 쪽만 |
| GET `/api/stories/{contentNo}` | 위 한 건 + `blocks[]`, `products[]`. 없음·승인 전·예약 전·끝남·숨김은 모두 404 `STORY_NOT_FOUND` |
| GET `/api/products/{styleNo}/stories` | `[{contentNo, title, imageUrl}]` 최대 4개 |

`blocks[]`는 적은 차례 그대로다.

- `{kind:"HEADING", text}`, `{kind:"TEXT", text}`: 글자 그대로. 태그를 풀지 않는다.
- `{kind:"IMAGE", images:[{url, width, height, alt, caption, tags:[{styleColorId, x, y, wornSize}]}]}`: x와 y는 사진 크기에 대한 %. **사진은 한 덩이에 한 장이라 `PAIR`는 없다. `similarStyleNo`도 없다**(품절일 때 비슷한 상품을 고르는 규칙을 정한 적이 없음).
- **`{kind:"PRODUCTS", styleColorIds}`**: 담당자가 글 사이에 넣은 상품 묶음. 카드는 `products`에서 읽는다. 묶음을 그 자리에 그리지 않아도 아래 상품 목록에 모두 나온다.
- `products[]` = 상품 카드 + `featuredStyleColorId`, `wornSize`. 같은 컬러는 한 번. 내려간 상품은 점과 여기에서 함께 빠진다. 자리를 정하지 않은 상품은 점 없이 여기에만 있다.
- 품절과 살 수 있는지는 카드의 `soldOut`, `colors[].sizes[].purchasable`로 본다.

## 2. 관리자 `/api/admin/display-contents` (메뉴 `PRM_DISPLAY_CONTENT`)

경로, 단추(`actions`), 머리 칸은 기획전과 같다. 다른 것만 적는다.

- 저장은 언제나 작성 상태. 필수는 `type`, `title`, `rowVersion`(고칠 때), 협찬이면 `sponsorText`. 종류는 고칠 때 바꿀 수 있다.
- 검수 요청 때 모자란 칸이 있으면 400 `DISPLAY_INCOMPLETE`와 `missing`. 상세에도 같은 `missing`. 이름: `thumbnail`, `thumbnailAlt`, `startAt`, `blocks`, `blocks.{key}.body|image|alt|products`.
- `usageUntil`은 날짜이고 그날 끝까지다. 노출 종료보다 먼저 오면 고객에게는 그때 끝난다. 지났으면 검수 요청과 승인이 409.
- `blocks[].key`는 화면이 만든다: 영문·숫자·`-`·`_` 1~50자, 겹치지 않게. 덩이 60개, 한 덩이 상품 30개, 모두 200개, 본문 5,000자, 소제목 100자, 사진 설명 167자, 사진 아래 글 300자.
- 사진은 `POST /images`로 올린 것만(`contents/…-너비x높이.jpg`). 주소를 고치거나 밖의 사진을 넣으면 400.
- 보이는 동안에는 `startAt`을 바꿀 수 없다. 공개한 적 없는 임시 저장은 철회 대신 지운다.
- 긴급 숨김은 고치는 중이어도 된다. 그때 비워 둔 목록 사진, 설명, 시작 시각은 게시했던 값으로 채워진다.
- 상품 찾기의 `colors[].sizes[] = {skuId, sizeName}`.

## 3. 아직 없는 것

상품평 사진을 본문에 쓰기(`reviewMediaId`, 마케팅 동의 확인)는 사진 외부 게시 서버(17번)와 함께. 장바구니와 주문에 어느 글에서 왔는지 남기기(`DISPLAY_CONTENT_ID`)는 장바구니 담당과 함께.
