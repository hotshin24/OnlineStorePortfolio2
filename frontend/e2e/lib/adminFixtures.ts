import { request, test as base, expect } from "@playwright/test";
import { Admin } from "./admin";
import { ADMIN_STATE, CUSTOMER } from "./env";
import { fakePostcode } from "./fixtures";
import { buyableSku, newMember, placeOrder, type Member } from "./member";

// 관리자 화면 공통 고정 장치 (2단계, IM-846 A): 전역 준비가 저장한 최고 관리자 세션(2차 인증 다시 보내기 60초 간격, SY-17 A)과
// 열람 사유(탭 저장소 adminAccessReason, 화면에서 고르는 것은 주문 목록 테스트에서 따로), 가짜 우편번호 스크립트(IM-844 A).
// shop: 테스트마다 새 회원을 만들어 주문하고(IM-849 A), admin: 관리자 API로 앞 단계를 만든다.
type Shop = { member: Member; order: (pay?: boolean) => Promise<string>; customer: import("@playwright/test").APIRequestContext };

export const test = base.extend<{ shop: Shop; admin: Admin; withReason: boolean }>({
  withReason: [true, { option: true }],
  storageState: async ({}, use) => use(ADMIN_STATE),
  page: async ({ page, withReason }, use) => {
    await fakePostcode(page);
    if (withReason) await page.addInitScript(() => sessionStorage.setItem("adminAccessReason", JSON.stringify({ code: "ORDER_DELIVERY", desc: "" })));
    await use(page);
  },
  shop: async ({}, use) => {
    const customer = await request.newContext({ baseURL: CUSTOMER });
    const member = await newMember(customer);
    const sku = await buyableSku(customer);
    await use({ member, customer, order: (pay = true) => placeOrder(customer, member, sku.skuId, pay) });
    await customer.dispose();
  },
  admin: async ({}, use) => {
    const a = await Admin.open();
    await use(a);
    await a.close();
  },
});

export { expect };

/** 창(role=dialog) 안에서 */
export const dialog = (page: import("@playwright/test").Page, name: string | RegExp) => page.getByRole("dialog", { name });
