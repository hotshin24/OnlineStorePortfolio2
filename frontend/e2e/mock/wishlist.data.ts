// 찜과 상품 알림 화면의 가짜 응답 자료 (29번). 실제 서버의 답이 아니라 docs/db/2-4차구현/29번_API계약_초안.md의 모양이다. 26번의 서버 코드(s26-wishlist 9a4f8f53b)와 눈으로 대조했다.
// 계약이 바뀌면 이 파일부터 고친다. 여기로 통과한 시험은 실제 연동이 아니다.

const size = (skuId: number, sizeCd: string, soldOut = false) => ({ skuId, sizeCd, salePriceAmt: 109000, soldOut, purchasable: !soldOut, remainingQty: null as number | null, saleState: "ON_SALE" });
const wish = {
  wishlistItemId: 31, styleColorId: 1204, wishlistedAt: "2026-12-25T10:00:00", available: true,
  styleNo: "MOCK001", styleNm: "Lambswool Crewneck", colorCd: "NV", colorDisplayNm: "Navy", thumbnailUrl: null as string | null, hoverImageUrl: null as string | null,
  salePriceAmt: 109000, compareBasePriceAmt: null as number | null, discountRt: 0, saleState: "ON_SALE", saleStartAt: null as string | null, soldOut: false,
  preferredSkuId: null as number | null, source: "PRODUCT_DETAIL", sizes: [size(5529, "S"), size(5530, "M", true), size(5531, "L")],
};

/** 상태마다 하나: 살 수 있음, 고른 사이즈가 품절, 모두 품절, 할인, 판매 전(시각 있음·없음), 판매 끝, 내려간 상품 */
export const wishes = {
  buyable: wish,
  preferredSoldOut: { ...wish, wishlistItemId: 32, styleColorId: 1205, styleNm: "Wool Coat", preferredSkuId: 5530 },
  soldOut: { ...wish, wishlistItemId: 33, styleColorId: 1206, styleNm: "Loafer Bag", soldOut: true, sizes: [size(5540, "FREE", true)] },
  discounted: { ...wish, wishlistItemId: 34, styleColorId: 1207, styleNm: "Pleated Skirt", salePriceAmt: 89000, compareBasePriceAmt: 109000, discountRt: 18, savedPriceAmt: 129000, savedAt: "2026-12-01T10:00:00", droppedAmt: 40000, priceAlert: false },
  launchDated: { ...wish, wishlistItemId: 35, styleColorId: 1208, styleNm: "Linen Shirt", saleState: "COMING_SOON", saleStartAt: "2099-01-05T10:00:00", sizes: [{ ...size(5550, "M"), purchasable: false, saleState: "COMING_SOON" }] },
  launchUndated: { ...wish, wishlistItemId: 36, styleColorId: 1209, styleNm: "Linen Trousers", saleState: "COMING_SOON", sizes: [{ ...size(5551, "M"), purchasable: false, saleState: "COMING_SOON" }] },
  ended: { ...wish, wishlistItemId: 39, styleColorId: 1212, styleNm: "Checked Scarf", saleState: "ENDED", soldOut: true, sizes: [{ ...size(5552, "FREE", true), saleState: "ENDED" }] },
  // 내려간 상품: 이름과 컬러만 오고 나머지는 null, sizes는 빈 배열
  gone: { wishlistItemId: 37, styleColorId: 1210, wishlistedAt: "2026-11-01T10:00:00", available: false, styleNo: null, styleNm: "Old Cardigan", colorCd: null, colorDisplayNm: "Grey", thumbnailUrl: null, hoverImageUrl: null, salePriceAmt: null, compareBasePriceAmt: null, discountRt: null, saleState: null, saleStartAt: null, soldOut: null, preferredSkuId: null, source: "PRODUCT_LIST", sizes: [] },
};
export const wishPage = { items: Object.values(wishes), nextCursor: "c2" as string | null, totalCount: 9 };
/** 둘째 쪽: 첫 쪽과 겹치는 한 건(그사이 순서가 밀린 경우)과 새 한 건. totalCount는 첫 쪽만 */
export const wishPage2 = { items: [wishes.gone, { ...wish, wishlistItemId: 38, styleColorId: 1211, styleNm: "Striped Scarf" }], nextCursor: null };
export const noWishes = { items: [], nextCursor: null, totalCount: 0 };
export const wishKeys = { styleColorIds: Object.values(wishes).map((w) => w.styleColorId) };

const alert = {
  alertId: 88, type: "RESTOCK", status: "WAITING", requestedAt: "2026-12-25T10:00:00", sentAt: null as string | null, expiresAt: "2027-03-25T10:00:00" as string | null,
  available: true, canRequestAgain: false, styleNo: "MOCK001", styleNm: "Lambswool Crewneck", styleColorId: 1204, colorCd: "NV", colorDisplayNm: "Navy",
  skuId: 5530 as number | null, sizeCd: "M" as string | null, thumbnailUrl: null as string | null,
};
const launch = { ...alert, type: "LAUNCH", styleNm: "Linen Shirt", styleColorId: 1208, skuId: null, sizeCd: null, expiresAt: null };
export const alerts = {
  waiting: alert,
  launch: { ...launch, alertId: 89 },
  sending: { ...alert, alertId: 90, styleNm: "Wool Coat", status: "SEND_REQUESTED" },
  sent: { ...alert, alertId: 91, styleNm: "Loafer Bag", status: "SENT", sentAt: "2026-12-24T09:00:00" },
  sentAgain: { ...alert, alertId: 92, styleNm: "Pleated Skirt", status: "SENT", sentAt: "2026-12-23T09:00:00", canRequestAgain: true },
  failed: { ...alert, alertId: 93, styleNm: "Striped Scarf", status: "FAILED", canRequestAgain: true },
  gone: { ...alert, alertId: 94, styleNm: "Old Cardigan", available: false, styleNo: null, colorCd: null },
};
export const alertPage = { items: Object.values(alerts), nextCursor: null, totalCount: 7 };
export const noAlerts = { items: [], nextCursor: null, totalCount: 0 };
export const alertKeys = { restock: [{ skuId: 5530, alertId: 88 }], launch: [{ styleColorId: 1208, alertId: 89 }] };
export const alertCreated = { alertId: 95, type: "RESTOCK", status: "WAITING", requestedAt: "2026-12-25T11:00:00", expiresAt: "2027-03-25T11:00:00" };

/** [HTTP 상태, 본문] */
export const errors = {
  notSoldOut: [409, { code: "PRODUCT_ALERT_NOT_SOLD_OUT" }],
  onSale: [409, { code: "PRODUCT_ALERT_ALREADY_ON_SALE" }],
  limit: [409, { code: "PRODUCT_ALERT_LIMIT_EXCEEDED", limit: 50 }],
  gone: [404, { code: "PRODUCT_NOT_FOUND" }],
  leaving: [403, { code: "MEMBER_WITHDRAWAL_PENDING" }],
  reverify: [403, { code: "IDENTITY_REVERIFICATION_REQUIRED" }],
  broken: [500, {}],
} as const;
