// 가짜 백엔드 (DB 없이 화면만 보는 시험용). 고객 앱이 서버에서 읽는 주소만 답하고, 나머지는 시험이 브라우저 요청을 가로채 답한다.
import { createServer } from "node:http";
import { displayRoutes } from "./display.mjs";
import { faqs } from "./faqs.mjs";
import { homeRoutes, homeState, setHome } from "./home.mjs";
import { storyRoutes } from "./stories.mjs";

const color = { styleColorId: 1, colorCd: "BK", colorDisplayNm: "Black", salePriceAmt: 199000, saleState: "ON_SALE", soldOut: false,
  skus: [{ skuId: 11, sizeCd: "M", salePriceAmt: 199000, saleState: "ON_SALE", soldOut: false, purchasable: true }] };
const detail = { styleId: 1, styleNo: "MOCK001", styleNm: "Mock Wool Coat", brandNm: "MONOWAVE", categoryPathKeyVal: "OUTER/COAT", targetGenderCd: "MALE",
  listPriceAmt: 199000, currentSalePriceAmt: 199000, saleState: "ON_SALE", soldOut: false, colors: [color], media: [] };
// 검색 로봇용 (AI-93): 특가 + 품절 + 이름에 태그가 든 상품, 판매 기간이 끝난 상품. 숨긴 상품(MOCK404)은 실제 백엔드처럼 404
const sku = (skuId, sizeCd, salePriceAmt, soldOut, saleState = "ON_SALE") => ({ skuId, sizeCd, salePriceAmt, soldOut, saleState, purchasable: !soldOut && saleState === "ON_SALE" });
const media = [{ styleMediaId: 1, styleColorId: 2, mediaKindCd: "IMAGE", mediaTypeCd: "THUMBNAIL", mediaUrl: "styles/2/a.webp", alternativeTextCn: null }];
const sale = { ...detail, styleId: 2, styleNo: "MOCK002", styleNm: "Knit </script><b>Tag</b>", summaryDesc: "Soft \"wool\" knit", metaDescription: "SEO only", media, colors: [
  { ...color, styleColorId: 2, colorCd: "BL", colorDisplayNm: "Blue", salePriceAmt: 80000, discountRt: 20, compareBasePriceAmt: 100000, compareBaseFromAt: "2026-12-01T00:00:00", priceApplyEndAt: "2026-12-31T23:59:59", skus: [sku(21, "M", 80000, false), sku(22, "XXL", 85000, true)] },
  { ...color, styleColorId: 3, colorCd: "RD", colorDisplayNm: "Red", salePriceAmt: 100000, preorderYn: "Y", skus: [sku(23, "M", 100000, false)] }] };
const ended = { ...detail, styleId: 3, styleNo: "MOCK003", saleState: "ENDED", colors: [{ ...color, saleState: "ENDED", skus: [sku(31, "M", 199000, false, "ENDED")] }] };
// 컬러마다 다른 실측 (STB-106): Navy는 이 컬러만의 표, Cream은 없어서 스타일의 표
const fit = { ...detail, styleId: 6, styleNo: "MOCK006", styleNm: "Mock Knit", sizeMeasurementJson: { XL: { TOTAL_LENGTH: 68 } }, itemNotice: { 제조국: "포르투갈" }, colors: [
  { ...color, styleColorId: 61, colorCd: "NV", colorDisplayNm: "Navy", sizeMeasurementJson: { XL: { TOTAL_LENGTH: 66 } }, skus: [sku(60, "L", 199000, false), { ...sku(61, "XL", 199000, false), sizeNoticeCn: "5cm longer than L" }] },
  { ...color, styleColorId: 62, colorCd: "CR", colorDisplayNm: "Cream", sizeMeasurementJson: null, skus: [{ ...sku(62, "XL", 199000, false), sizeNoticeCn: "기본보다 5cm 깁니다" }] }] };
// 판매 전 상품 (발매 알림)
const soon = { ...detail, styleId: 4, styleNo: "MOCK004", styleNm: "Linen Shirt", saleState: "COMING_SOON", colors: [{ ...color, styleColorId: 1208, saleState: "COMING_SOON", skus: [sku(41, "M", 99000, false, "COMING_SOON")] }] };
const cat = (pathKey, name, styleCnt, children = []) => ({ categoryId: 1, level: 1, pathKey, name, styleCnt, children });
// 목록의 카드 (찜 상태가 상세와 이어지는지): MOCK002의 파란색
const listed = { styleId: 2, styleNo: "MOCK002", styleNm: "Blue Knit", salePriceAmt: 80000, discountRt: 0, soldOut: false, colors: [{ styleId: 2, styleColorId: 2, colorCd: "BL", colorDisplayNm: "Blue", salePriceAmt: 80000, discountRt: 0, sizes: [sku(21, "M", 80000, false), sku(22, "XXL", 85000, true)] }] };
const routes = [
  ...displayRoutes, ...storyRoutes, ...homeRoutes,
  [/^\/api\/products\?sort=PRICE_ASC&size=40$/, { items: [listed], nextCursor: null, totalCnt: 1 }], [/^\/api\/products\/MOCK004$/, soon],
  [/^\/api\/faqs$/, faqs],
  [/^\/api\/products\/MOCK002$/, sale], [/^\/api\/products\/MOCK003$/, ended],
  [/^\/api\/products\?.*size=100.*cursor=next/, { items: [{ styleNo: "MOCK002" }], nextCursor: null }],
  [/^\/api\/products\/delivery-policy/, { freeDeliveryThresholdAmt: 50000, baseDeliveryFeeAmt: 3000, returnDeliveryFeeAmt: 3000 }],
  [/^\/api\/products\/MOCK006/, fit],
  [/^\/api\/products\/MOCK007/, { ...fit, styleId: 7, styleNo: "MOCK007", itemNotice: { 제조국: "ZZ" } }],
  [/^\/api\/products\/MOCK001$/, detail],
  [/^\/api\/products\?/, { items: [], nextCursor: null, totalCnt: 0 }],
  [/^\/api\/categories/, [cat("OUTER", "Outerwear", 2, [cat("OUTER/COAT", "Coats", 2)]), cat("DRESS", "Dresses", 0)]],
];
createServer((req, res) => {
  // 사이트맵이 채널마다 끝까지 읽는지: 첫 쪽에 커서, PC에만 보이는 상품 하나
  if (/size=100/.test(req.url) && !/cursor=/.test(req.url)) {
    const items = [{ styleNo: "MOCK001" }, ...(req.headers["x-sales-channel"] === "PC" ? [{ styleNo: "PCONLY" }] : [])];
    return res.writeHead(200, { "Content-Type": "application/json" }).end(JSON.stringify({ items, nextCursor: "next", totalCnt: items.length + 1 }));
  }
  if (req.url.startsWith("/mock/home?")) return res.writeHead(setHome(new URL(req.url, "http://mock").searchParams)).end();
  if (req.url === "/api/home" && req.headers["x-sales-channel"] === "MOBILE_WEB") return res.writeHead(200, { "Content-Type": "application/json" }).end(JSON.stringify(homeState()));
  const hit = req.url === "/ready" ? [null, {}] : routes.find(([re]) => re.test(req.url));
  res.writeHead(hit ? 200 : 404, { "Content-Type": "application/json" }).end(JSON.stringify(hit ? (req.headers["x-sales-channel"] === "MOBILE_WEB" ? (hit[2] ?? hit[1]) : hit[1]) : { code: "NOT_MOCKED" }));
}).listen(Number(process.env.MOCK_PORT ?? 8199), "127.0.0.1");
