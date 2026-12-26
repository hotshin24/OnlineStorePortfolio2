import { expect, test, type Page } from "@playwright/test";
import { CUSTOMER, json, memberSession } from "./lib";

// rc 522ecddf8 대상 모의 저장·재조회. 실제 환불·DB 검증으로 세지 않는다.
async function open(page: Page, unitValueAmt: number | null = 7000) {
  await memberSession(page);
  let saved: Record<string, unknown> | undefined;
  let reads = 0, posts = 0;
  const candidate = { orderItemNo: "O1-1", styleNm: "Gift test coat", colorNm: "Black", sizeNm: "M", imageUrl: null, returnableQty: 1, restricted: false };
  const view = () => ({ returnBy: "2026-12-30", candidates: saved ? [] : [candidate], claims: [] });
  await page.route("**/api/members/orders/O1", r => json(r, {
    orderNo: "O1", orderedAt: "2026-12-26T10:00:00", orderStatusCd: "DELIVERED", paymentAmt: 100000,
    address: {}, refunds: [], waybills: [], cancelable: false,
    items: [{ ...candidate, orderQty: 1, canceledQty: 0, orderItemStatusCd: "DELIVERED" }],
    freebie: { name: "Policy gift", qty: 2, unitValueAmt, statusCd: "SHIPPED", waybills: [] },
  }));
  await page.route("**/api/members/orders/O1/returns", r => {
    if (r.request().method() === "GET") { reads++; return json(r, view()); }
    posts++; saved = r.request().postDataJSON(); return json(r, view());
  });
  await page.goto(`${CUSTOMER}/account/orders/O1/return`);
  await page.getByRole("checkbox", { name: /Gift test coat/ }).check();
  await page.getByRole("combobox", { name: "Reason", exact: true }).click();
  await page.getByRole("option", { name: "Changed my mind", exact: true }).click();
  return { saved: () => saved, posts: () => posts, reads: () => reads };
}
for (const qty of [0, 1, 2]) {
  // 근거: clm_content.py CL-20 A·wms_content.py WC-111 A — 미반환 수량 × 주문 저장 가액, 0·일부·전량 경계.
  test(`사은품 반환 ${qty}/2: 선택 → 신청 → 재조회`, async ({ page }) => {
    const state = await open(page);
    const submit = page.getByRole("button", { name: "Request return", exact: true });
    await expect(submit).toBeDisabled();
    expect(state.posts()).toBe(0);
    const choice = page.getByLabel("Gifts you will send with this return");
    await expect(choice.locator("option")).toHaveCount(4);
    await choice.selectOption(String(qty));
    await expect(page.getByText(`Gift value deducted if not returned: KRW ${((2 - qty) * 7000).toLocaleString()}`, { exact: true })).toBeVisible();
    await submit.click();
    await expect(page).toHaveURL(/\/account\/orders\/O1$/);
    expect(state.saved()).toMatchObject({ freebieReturnQty: qty, items: [{ orderItemNo: "O1-1", qty: 1, reasonCd: "SIMPLE_CHANGE_OF_MIND" }] });
    const before = state.reads();
    await page.goto(`${CUSTOMER}/account/orders/O1/return`);
    await expect(page.getByText("No items to return", { exact: true })).toBeVisible();
    expect(state.reads()).toBeGreaterThan(before);
    expect(state.posts()).toBe(1);
  });
}
// 근거: CL-20 A·WC-111 A — 저장 가액 없이 미반환 차감을 계산해서 신청하지 않는다.
test("사은품 가액 누락: 안내와 신청 차단", async ({ page }) => {
  const state = await open(page, null);
  await expect(page.getByText("The gift value is unavailable. Please reload before requesting this return.")).toBeVisible();
  await expect(page.getByLabel("Gifts you will send with this return")).toBeDisabled();
  await expect(page.getByRole("button", { name: "Request return", exact: true })).toBeDisabled();
  expect(state.posts()).toBe(0);
});
// 근거 없음: CL-20 A에 사은품 없는 주문의 칸 숨김은 명시되지 않는다. 1번/31번 근거 확인 뒤 해제.
test.fixme("사은품 없는 주문: Complimentary gift 칸 숨김", async ({ page }) => {
  await open(page);
  await page.route("**/api/members/orders/O1", r => json(r, {
    orderNo: "O1", orderedAt: "2026-12-26T10:00:00", orderStatusCd: "DELIVERED", paymentAmt: 100000,
    address: {}, items: [], refunds: [], waybills: [], cancelable: false, freebie: null,
  }));
  await page.goto(`${CUSTOMER}/account/orders/O1`);
  await expect(page.getByRole("heading", { name: /Order Details/ })).toBeVisible();
  await expect(page.getByRole("region", { name: "Complimentary gift", exact: true })).toHaveCount(0);
  await page.reload();
  await expect(page.getByRole("heading", { name: /Order Details/ })).toBeVisible();
  await expect(page.getByRole("region", { name: "Complimentary gift", exact: true })).toHaveCount(0);
});
