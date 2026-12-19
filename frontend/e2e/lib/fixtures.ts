import { test as base, expect, type Page } from "@playwright/test";

// 공통 고정 장치: 카카오 우편번호 스크립트를 가짜로 바꾼다 (IM-844 A). 창 안의 [테스트 주소 고르기] 단추가 정해진 주소를 돌려준다.
const FAKE_POSTCODE = `window.daum = { Postcode: function (o) {
  this.embed = function (el) {
    var b = document.createElement("button"); b.type = "button"; b.textContent = "테스트 주소 고르기";
    b.onclick = function () { o.oncomplete({ zonecode: "06236", roadAddress: "서울 강남구 테헤란로 152", jibunAddress: "서울 강남구 역삼동 737", autoJibunAddress: "", bcode: "1168010100" }); };
    el.appendChild(b);
  };
} };`;

/** 카카오 우편번호 스크립트를 가짜로 (고객·관리자 화면 공통) */
export const fakePostcode = (page: Page) =>
  page.route(/t1\.kakaocdn\.net|t1\.daumcdn\.net/, (r) => r.fulfill({ contentType: "application/javascript", body: FAKE_POSTCODE }));

export const test = base.extend({
  page: async ({ page }, use) => {
    await fakePostcode(page);
    await use(page);
  },
});

export { expect };

/** 고객 화면 폭이 모바일(390px)인지 */
export const isMobile = (w: number | undefined) => (w ?? 1280) < 768;
