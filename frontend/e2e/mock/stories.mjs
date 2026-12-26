// 룩북·매거진·코디 화면의 가짜 응답 자료 (29번). 실제 서버의 답이 아니라 docs/db/2-4차구현/29번_콘텐츠_찜가격_어울리는상품_취향_고객화면.md 4장의 모양이다.
const url = "https://img.mock/story.png";
const row = { contentNo: "CNT2612-0001", type: "LOOKBOOK", title: "Winter Coat Lookbook", summary: "Three ways to wear a camel coat", imageUrl: url, disclosure: null, postedAt: "2026-12-26T00:00:00" };
const look = { ...row, contentNo: "CNT2612-0002", type: "LOOK", title: "출근룩 코디", summary: null, disclosure: "광고 · 모델에게 원고료를 지급했습니다" }; // 저장된 글 그대로
const mag = { ...row, contentNo: "CNT2612-0003", type: "MAGAZINE", title: "<b>Caring</b> for wool", summary: null, imageUrl: null };
export const stories = { items: [row, look, mag], nextCursor: "c2", totalCount: 4, types: ["LOOK", "LOOKBOOK", "MAGAZINE"] };
const size = (skuId, soldOut) => ({ skuId, sizeCd: "M", salePriceAmt: 199000, soldOut, purchasable: !soldOut });
const chip = (styleColorId, colorCd, colorDisplayNm, soldOut = false, more = {}) => ({ styleColorId, colorCd, colorDisplayNm, swatchHexVal: "#223344", salePriceAmt: 199000, discountRt: 0, sizes: [size(styleColorId * 10, soldOut)], ...more });
const card = (styleId, styleNo, styleNm, colors, soldOut = false) => ({ styleId, styleNo, styleNm, salePriceAmt: 199000, discountRt: 0, soldOut, colors, featuredStyleColorId: colors.at(-1).styleColorId, wornSize: "M" });
const coat = card(1, "MOCK001", "Wool Coat", [chip(11, "BK", "Black"), chip(12, "CM", "Camel", false, { salePriceAmt: 159000, discountRt: 20, compareBasePriceAmt: 199000 })]);
const bag = card(2, "MOCK002", "Loafer Bag", [chip(21, "BR", "Brown", true)], true);
const tag = (styleColorId, x, y, more = {}) => ({ styleColorId, x, y, wornSize: "M", similarStyleNo: null, ...more });
const photo = (tags, more = {}) => ({ url, width: 800, height: 1000, alt: "A model in a camel coat", caption: null, tags, ...more });
/** 99는 내려간 상품이라 products에 없다. 점도 없어야 한다 */
const main = photo([tag(12, 25, 40), tag(21, 80, 90, { similarStyleNo: "MOCK003" }), tag(99, 50, 50)], { caption: "Camel coat, brown bag" });
export const storyDetails = {
  lookbook: { ...row, blocks: [{ kind: "IMAGE", images: [main] }, { kind: "HEADING", text: "Layer up" }, { kind: "TEXT", text: "Line one\n<script>alert(1)</script> https://example.com/" + "a".repeat(200) }, { kind: "PRODUCTS", styleColorIds: [21, 99] }, { kind: "VIDEO", url }, { kind: "PAIR", images: [photo([]), photo([tag(11, 10, 10)], { alt: "Black coat" })] }], products: [coat, bag] },
  look: { ...look, blocks: [{ kind: "IMAGE", images: [main] }], products: [coat, bag] },
  gone: { ...mag, blocks: [{ kind: "IMAGE", images: [main] }, { kind: "TEXT", text: "All items are gone." }], products: [] }, // 상품이 모두 내려감
};
const of = (type) => ({ ...stories, items: stories.items.filter((s) => s.type === type), nextCursor: null });
/** 어울리는 상품: MOCK002의 파랑에 둘(품절은 맨 뒤), 빨강에는 없음 */
export const related = (blue, red) => ({ [blue]: [{ type: "COORDINATION", title: null, colorCd: "CM", product: coat }, { type: "COORDINATION", title: null, colorCd: null, product: bag }, { type: "SUCCESSOR", title: null, colorCd: null, product: bag }, { type: "SETUP_PAIR", title: "Matching trousers", colorCd: null, product: coat }, { type: "NEW_KIND", title: null, colorCd: null, product: bag }], [red]: [] });
export const cards = { coat, bag };
export const storyRoutes = [
  [/^\/api\/products\/MOCK002\/related/, related("BL", "RD")],
  [/^\/api\/stories\?.*cursor=c2/, { ...stories, items: [mag, { ...mag, contentNo: "CNT2612-0004", title: "Fourth story" }], nextCursor: null }],
  [/^\/api\/stories\?.*type=LOOK$/, of("LOOK")], [/^\/api\/stories\?.*type=MAGAZINE$/, { ...of("MAGAZINE"), items: [] }],
  [/^\/api\/stories\?/, stories],
  [/^\/api\/stories\/CNT2612-0001$/, storyDetails.lookbook], [/^\/api\/stories\/CNT2612-0002$/, storyDetails.look], [/^\/api\/stories\/CNT2612-0003$/, storyDetails.gone],
  [/^\/api\/products\/MOCK001\/stories/, [row, look]],
];
