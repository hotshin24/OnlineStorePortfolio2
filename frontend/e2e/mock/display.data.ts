// 기획전과 공지 화면의 가짜 응답 자료 (29번). 실제 서버의 답이 아니라 docs/db/2-4차구현/29번_API계약_초안.md(18번 확인 전)의 모양이다.
// 이 쪽들은 서버(Next)가 읽으므로 page.route가 아니라 mock/server.mjs가 이 값을 돌려줘야 한다.

const ex = {
  exhibitionNo: "EXH2612-0001", type: "CAMPAIGN", name: "Winter Outerwear", summary: "Coats and jackets for cold days" as string | null,
  pcImageUrl: "mock/ex-pc.jpg" as string | null, mobileImageUrl: "mock/ex-mobile.jpg" as string | null, startAt: "2026-12-26T00:00:00", endAt: "2027-01-02T00:00:00" as string | null,
};
const plain = { ...ex, exhibitionNo: "EXH2612-0002", type: "COLLECTION", name: "겨울 니트 컬렉션", summary: null, pcImageUrl: null, mobileImageUrl: null, endAt: null }; // 이미지·요약·끝나는 날이 없음, 이름은 저장된 그대로
export const exhibitions = { items: [ex, plain], nextCursor: null, totalCount: 2 };
export const noExhibitions = { items: [], nextCursor: null, totalCount: 0 };

const section = { sectionId: 7, name: "Coats", description: "Wool and cashmere" as string | null, pcImageUrl: null as string | null, mobileImageUrl: null as string | null, alt: null as string | null, defaultSort: "RECOMMEND", productCount: 3 };
export const exhibitionDetails = {
  tabs: { ...ex, benefitNotice: "Up to 40% off.\nUrban line not included." as string | null, maxDiscountRt: 40 as number | null, sections: [section, { ...section, sectionId: 8, name: "Jackets", description: null, pcImageUrl: "mock/tab-pc.jpg", mobileImageUrl: "mock/tab-mobile.jpg", alt: "Three jackets on a rail", productCount: 1 }] },
  oneTab: { ...plain, benefitNotice: null, maxDiscountRt: null, sections: [section] },
  noProducts: { ...ex, exhibitionNo: "EXH2612-0003", benefitNotice: null, maxDiscountRt: null, sections: [] }, // 상품이 모두 내려감
  markup: { ...ex, exhibitionNo: "EXH2612-0004", name: "<b>not bold</b>", benefitNotice: "<script>alert(1)</script>", maxDiscountRt: null, sections: [section] }, // 글자 그대로 보여야 함
};

const chip = (styleColorId: number, colorCd: string, colorDisplayNm: string, soldOut = false) => ({
  styleColorId, colorCd, colorDisplayNm, swatchHexVal: "#223344", salePriceAmt: 199000, discountRt: 0, soldOut,
  sizes: [{ skuId: styleColorId * 10, sizeCd: "M", salePriceAmt: 199000, soldOut, purchasable: !soldOut }],
});
const card = { styleId: 1, styleNo: "MOCK001", styleNm: "Wool Coat", salePriceAmt: 199000, discountRt: 0, soldOut: false, colors: [chip(11, "BK", "Black"), chip(12, "CM", "Camel")], featuredStyleColorId: null as number | null };
/** 같은 스타일의 두 컬러를 따로 넣은 탭, 품절은 맨 뒤 */
export const sectionProducts = {
  items: [{ ...card, featuredStyleColorId: 12 }, { ...card, featuredStyleColorId: 11 }, { ...card, styleId: 2, styleNo: "MOCK002", styleNm: "Trench Coat", soldOut: true, colors: [chip(21, "BE", "Beige", true)] }],
  nextCursor: null, totalCnt: 3,
};
export const ofProduct = [{ exhibitionNo: ex.exhibitionNo, name: ex.name }];

const notice = { noticeId: 1, type: "GENERAL", title: "Holiday delivery schedule", topFixed: false, postedAt: "2026-12-20T09:00:00" };
export const notices = {
  items: [
    { ...notice, noticeId: 5, type: "PII_BREACH", title: "Notice of a personal data incident", topFixed: true, postedAt: "2026-12-10T09:00:00" }, // 오래됐지만 고정이라 맨 앞
    { ...notice, noticeId: 4, type: "TERMS_CHANGE", title: "Changes to our terms", postedAt: "2026-12-23T09:00:00" },
    { ...notice, noticeId: 3, type: "EVENT_RESULT", title: "Winter event results", postedAt: "2026-12-22T09:00:00" },
    { ...notice, noticeId: 2, type: "REVIEW_POLICY", title: "How reviews work", postedAt: "2026-12-21T09:00:00" },
    notice,
  ],
  nextCursor: null, totalCount: 5,
};
export const noNotices = { items: [], nextCursor: null, totalCount: 0 };
export const noticeDetails = {
  first: { ...notice, body: "We ship until Dec 30.\n\nDeliveries restart on Jan 2.", version: 1, updatedAt: null as string | null },
  updated: { ...notice, noticeId: 4, type: "TERMS_CHANGE", title: "Changes to our terms", body: "Line one\nLine two", version: 2, updatedAt: "2026-12-24T09:00:00" },
  markup: { ...notice, noticeId: 6, title: "<i>plain</i>", body: "<img src=x onerror=alert(1)> https://example.com/" + "a".repeat(300), version: 1, updatedAt: null }, // 글자 그대로, 긴 주소가 쪽을 밀지 않음
};
export const important = [{ noticeId: 5, title: "Notice of a personal data incident" }];
