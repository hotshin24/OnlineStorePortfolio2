import { test as base, expect, type Page, type Response } from "@playwright/test";

// 공통 고정 장치: 카카오 우편번호 스크립트를 가짜로 바꾼다 (IM-844 A). 창 안의 [테스트 주소 고르기] 단추가 정해진 주소를 돌려준다.
const FAKE_POSTCODE = `window.daum = { Postcode: function (o) {
  this.embed = function (el) {
    var b = document.createElement("button"); b.type = "button"; b.textContent = "테스트 주소 고르기";
    b.onclick = function () { o.oncomplete({ zonecode: "06236", roadAddress: "서울 강남구 테헤란로 152", jibunAddress: "서울 강남구 역삼동 737", autoJibunAddress: "", bcode: "1168010100" }); };
    el.appendChild(b);
  };
} };`;

/** 우편번호 찾기가 제주 주소를 돌려주게 바꾼다 (구현 IM-993). 다시 부르면 처음의 서울 주소로 */
const JEJU = { "06236": "63122", "서울 강남구 테헤란로 152": "제주특별자치도 제주시 문연로 6", "서울 강남구 역삼동 737": "제주특별자치도 제주시 연동 312-1", "1168010100": "5011012100" };
export const jejuPostcode = (page: Page) =>
  page.route(/t1\.kakaocdn\.net|t1\.daumcdn\.net/, (r) => r.fulfill({ contentType: "application/javascript", body: Object.entries(JEJU).reduce((s, [a, b]) => s.replace(a, b), FAKE_POSTCODE) }));

/** 카카오 우편번호 스크립트를 가짜로 (고객·관리자 화면 공통) */
export const fakePostcode = (page: Page) =>
  page.route(/t1\.kakaocdn\.net|t1\.daumcdn\.net/, (r) => r.fulfill({ contentType: "application/javascript", body: FAKE_POSTCODE }));

export const test = base.extend({
  page: async ({ page }, use, info) => {
    await fakePostcode(page);
    const records: object[] = [];
    const pending = new Set<Promise<void>>();
    const enabled = /(?:checkout-coupons|points-live)\.spec\.ts$/.test(info.file);
    const collect = async (response: Response) => {
      const path = new URL(response.url()).pathname;
      if (!path.startsWith("/api/members/") || records.length >= 200) return;
      const row: Record<string, unknown> = {
        method: response.request().method(),
        path: path.replace(/\/\d{8}-[A-Z0-9]+/g, "/:orderNo"),
        status: response.status(),
        contentType: response.headers()["content-type"]?.split(";")[0],
      };
      records.push(row);
      // 원문·쿠키·토큰·요청 본문은 남기지 않는다. 실패 응답의 정형 오류 코드만 허용한다.
      if (response.status() >= 400) {
        const body = await response.json().catch(() => null);
        if (typeof body?.code === "string" && /^[A-Z][A-Z0-9_]{1,79}$/.test(body.code)) row.code = body.code;
      }
    };
    const listener = (response: Response) => {
      const task = collect(response).catch(() => {});
      pending.add(task);
      void task.finally(() => pending.delete(task));
    };
    if (enabled) page.on("response", listener);
    try { await use(page); }
    finally {
      page.off("response", listener);
      await Promise.all([...pending]);
      if (enabled) await info.attach("member-response-diagnostics", {
        body: JSON.stringify({ truncated: records.length >= 200, records }, null, 2), contentType: "application/json",
      });
    }
  },
});

export { expect };

/** 고객 화면 폭이 모바일(390px)인지 */
export const isMobile = (w: number | undefined) => (w ?? 1280) < 768;
