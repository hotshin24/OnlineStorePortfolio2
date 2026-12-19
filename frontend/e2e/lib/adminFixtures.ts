import { request, test as base, expect } from "@playwright/test";
import { Admin, orderSkuCandidates } from "./admin";
import { ADMIN_STATE, CUSTOMER, MD_STATE } from "./env";
import { fakePostcode } from "./fixtures";
import { newMember, placeOrder, type Member } from "./member";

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
  // 주문은 이천 출고 센터 재고가 넉넉한 SKU로 (같은 SKU만 사면 이천 재고가 떨어져 보관 센터에서 잡혀 "재고 입고 대기"가 되고 작업 지시가 막힘)
  shop: async ({ admin }, use) => {
    const customer = await request.newContext({ baseURL: CUSTOMER });
    const member = await newMember(customer);
    const skus = await orderSkuCandidates(admin);
    const order = async (pay = true) => {
      let last: unknown;
      for (const id of skus.splice(0, 5)) {
        try { return await placeOrder(customer, member, id, pay); } catch (e) { last = e; }   // 고객 화면에 안 보이는 상품이면 다음 후보
      }
      throw last ?? new Error("살 수 있는 SKU 없음");
    };
    await use({ member, customer, order });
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

/** 드롭다운에서 보이는 글자가 맞는 첫 선택지를 고름 */
export async function pickOption(select: import("@playwright/test").Locator, text: RegExp): Promise<void> {
  // 선택지는 고를 값 API를 읽은 뒤 생기므로 잠깐 기다림
  let value: string | null = null;
  for (let i = 0; i < 50 && value === null; i++) {
    value = await select.locator("option").evaluateAll((os, src) => {
      const re = new RegExp(src);
      return (os as HTMLOptionElement[]).find((o) => re.test(o.textContent ?? ""))?.value ?? null;
    }, text.source);
    if (value === null) await select.page().waitForTimeout(200);
  }
  if (value === null) throw new Error(`선택지 없음 ${text}`);
  await select.selectOption(value);
}

/** 지금 고른 것과 다른 첫 선택지 (빈 선택지 제외) */
export async function pickOther(select: import("@playwright/test").Locator): Promise<void> {
  const value = await select.evaluate((el) => {
    const s = el as HTMLSelectElement;
    return [...s.options].find((o) => o.value && o.value !== s.value)?.value ?? null;
  });
  if (value === null) throw new Error("다른 선택지 없음");
  await select.selectOption(value);
}

/** 두 번째 관리자 (김하늘, MD) API: 요청자 ≠ 승인자인 처리의 요청 쪽 */
export const mdAdmin = async (): Promise<Admin> => Admin.open(MD_STATE);
