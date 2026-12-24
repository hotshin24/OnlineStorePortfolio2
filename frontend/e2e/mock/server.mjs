// 가짜 백엔드 (DB 없이 화면만 보는 시험용). 고객 앱이 서버에서 읽는 주소만 답하고, 나머지는 시험이 브라우저 요청을 가로채 답한다.
import { createServer } from "node:http";

const color = { styleColorId: 1, colorCd: "BK", colorDisplayNm: "Black", salePriceAmt: 199000, saleState: "ON_SALE", soldOut: false,
  skus: [{ skuId: 11, sizeCd: "M", salePriceAmt: 199000, saleState: "ON_SALE", soldOut: false, purchasable: true }] };
const detail = { styleId: 1, styleNo: "MOCK001", styleNm: "Mock Wool Coat", brandNm: "MONOWAVE", categoryPathKeyVal: "OUTER/COAT", targetGenderCd: "MALE",
  listPriceAmt: 199000, currentSalePriceAmt: 199000, saleState: "ON_SALE", soldOut: false, colors: [color], media: [] };
const routes = [
  [/^\/api\/products\/delivery-policy/, { freeDeliveryThresholdAmt: 50000, baseDeliveryFeeAmt: 3000, returnDeliveryFeeAmt: 3000 }],
  [/^\/api\/products\/MOCK001/, detail],
  [/^\/api\/products\?/, { items: [], nextCursor: null, totalCnt: 0 }],
  [/^\/api\/categories/, [{ categoryPathKeyVal: "OUTER", categoryNm: "아우터", categoryEnglishNm: "Outerwear", children: [] }]],
];
createServer((req, res) => {
  const hit = req.url === "/ready" ? [null, {}] : routes.find(([re]) => re.test(req.url));
  res.writeHead(hit ? 200 : 404, { "Content-Type": "application/json" }).end(JSON.stringify(hit ? hit[1] : { code: "NOT_MOCKED" }));
}).listen(Number(process.env.MOCK_PORT ?? 8199), "127.0.0.1");
