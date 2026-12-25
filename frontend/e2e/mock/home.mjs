// 담당자가 짠 메인과 전시 메뉴의 가짜 응답 자료 (29번). 실제 서버의 답이 아니라 29번_비회원문의_개인정보_검색_메인_메뉴_고객화면.md 4장의 모양이다.
// 휴대전화(MOBILE_WEB)에는 편성이 없는 날의 답: 고정된 메인이 보여야 한다.
import { exhibitions } from "./display.mjs";
import { cards } from "./stories.mjs";
const img = { pcImageUrl: "https://img.mock/pc.png", mobileImageUrl: "https://img.mock/mobile.png" };
const banner = { title: "Winter Sale", text: "Up to 40% off", ...img, alt: "Coats on a rail", href: "/category/women", ctaLabel: "Shop the sale" };
const sections = [
  { kind: "BANNER", layout: "HERO", banners: [banner] },
  { kind: "PRODUCTS", title: "Editor's picks", moreHref: "/category/gifts", products: [cards.coat, cards.bag] },
  { kind: "HOLOGRAM", title: "Unknown" }, // 고객 앱이 모르는 구역은 건너뛴다
  { kind: "BANNER", layout: "IMAGE_LEFT", banners: [{ ...banner, title: "Outside link", text: undefined, href: "//evil.example", alt: "A red coat" }] }, // 밖으로 가는 이상한 주소는 링크로 만들지 않는다
  { kind: "BANNER", layout: "TILE", title: "Shop by mood", banners: [{ ...img, title: "Office", alt: "A desk", href: "/stories/CNT2612-0001" }, { ...img, alt: "A model in knitwear", href: "/category/gifts" }] },
  { kind: "EXHIBITIONS", title: "Now on", exhibitions: exhibitions.items },
  { kind: "TEXT", title: "Holiday <b>delivery</b>", text: "Line one\nLine two" },
];
const node = (pathKey, name, children = [], more = {}) => ({ categoryId: 1, level: pathKey.split("/").length, pathKey, name, styleCnt: 1, children, ...more });
const menus = [node("women", "Women", [node("women/home-wear", "Homewear", [], { genderFixed: "FEMALE" })], { genderFixed: "FEMALE" }), node("gifts", "Gifts")];
export const homeRoutes = [
  [/^\/api\/products\?sort=NEW&size=9.*category=OUTER/, { items: [cards.bag], nextCursor: null }], // 상세의 "You may also like"는 관리 분류로
  [/^\/api\/home$/, { version: 3, metaTitle: "MONOWAVE Winter", metaDescription: "Winter picks", sections }, { version: null, sections: [] }],
  [/^\/api\/menus$/, menus],
  [/^\/api\/menus\/redirect\?path=OLD-GIFTS$/, { path: "gifts" }],
  [/^\/api\/products\?.*menu=women%2Fhome-wear$/, { items: [cards.coat], nextCursor: null, totalCnt: 1 }],
  [/^\/api\/products\?sort=.*menu=gifts$/, { items: [cards.coat], nextCursor: null, totalCnt: 1 }], // 정렬을 고르면 다른 순서
  [/^\/api\/products\?.*menu=gifts$/, { items: [cards.bag], nextCursor: null, totalCnt: 1 }],
];
