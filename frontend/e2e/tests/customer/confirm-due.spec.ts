import { test, expect } from "../../lib/fixtures";
import { Admin, orderSkuCandidates } from "../../lib/admin";
import { H, newMember, placeOrder } from "../../lib/member";

// 자동 구매 확정 날짜 (OC-396 A, STB-126): 실제 서버가 저장한 날짜와 화면의 문장이 같은지. V47과 그 서버가 있어야 통과한다
const TEXT = "This purchase will be confirmed automatically on";

// 근거: ord_content.py 7-5 A·OC-195 B·DC-277 B — 저장된 정책 일수(7~30)로 배송일 다음 날부터 계산한다.
test("배송 완료 뒤 주문 상세에 서버가 저장한 자동 구매 확정 날짜가 나온다. 배송 전에는 없다", async ({ page }) => {
  test.setTimeout(300_000);
  const admin = await Admin.open();
  const m = await newMember(page.request);
  let no = "";
  for (const sku of (await orderSkuCandidates(admin)).slice(0, 5)) {
    try {
      no = await placeOrder(page.request, m, sku);
      break;
    } catch { /* 품절이면 다음 SKU */ }
  }
  expect(no).not.toBe("");
  const item = async () => {
    const r = await page.request.get(`/api/members/orders/${no}`, { headers: { ...H, Authorization: `Bearer ${m.token}` } });
    expect(r.ok()).toBe(true);
    return (await r.json()).items[0] as { deliveredAt: string | null; autoPurchaseConfirmDueDt: string | null };
  };
  const show = async () => {
    await page.goto(`/account/orders/${no}`);
    await expect(page.getByRole("heading", { name: /Order Details/ })).toBeVisible();
  };

  await admin.ship(no);
  expect((await item()).autoPurchaseConfirmDueDt ?? null).toBeNull();
  await show();
  await expect(page.getByText(TEXT)).toHaveCount(0);

  const policy = await admin.call<{ values: { codeCd: string; attr1Val: string }[] }>("GET", "/api/admin/codes/groups/ORDER_POLICY");
  const days = Number(policy.values.find(v => v.codeCd === "AUTO_PURCHASE_CONFIRM_DAYS")?.attr1Val);
  expect(Number.isInteger(days)).toBe(true);
  expect(days).toBeGreaterThanOrEqual(7);
  expect(days).toBeLessThanOrEqual(30);
  await admin.deliver(no);
  const i = await item();
  const due = new Date(`${i.deliveredAt!.slice(0, 10)}T00:00:00Z`);
  due.setUTCDate(due.getUTCDate() + days + 1);   // 정책 일수 + 배송일 다음 날부터 계산
  expect(i.autoPurchaseConfirmDueDt).toBe(due.toISOString().slice(0, 10));
  await show();
  await expect(page.getByText(`${TEXT} ${i.autoPurchaseConfirmDueDt!.replaceAll("-", "/")}.`)).toHaveCount(1);
  await admin.close();
});

test("보류하는 동안 날짜를 지우고, 풀면 다시 보인다 (OC-399 A)", async ({ page }) => {
  test.setTimeout(300_000);
  const admin = await Admin.open();
  const m = await newMember(page.request);
  // 다 배송된 주문은 보류할 수 없어, 상품 둘 가운데 하나만 배송 완료로 만든다
  let no = "";
  const skus = await orderSkuCandidates(admin);
  for (let i = 0; i < 10 && !no; i += 2) no = await placeOrder(page.request, m, [skus[i], skus[i + 1]]).catch(() => "");   // 품절이면 다음 SKU
  expect(no).not.toBe("");
  await admin.ship(no, { firstOnly: true });
  await admin.deliver(no);

  type Item = { orderItemNo: string; deliveredAt: string | null; autoPurchaseConfirmDueDt: string | null };
  const items = async (): Promise<Item[]> => (await (await page.request.get(`/api/members/orders/${no}`, { headers: { ...H, Authorization: `Bearer ${m.token}` } })).json()).items;
  const dates = async () => (await items()).map((i) => i.autoPurchaseConfirmDueDt ?? null).filter(Boolean);
  const show = async () => {
    await page.goto(`/account/orders/${no}`);
    await expect(page.getByRole("heading", { name: /Order Details/ })).toBeVisible();
    await expect(page.getByText(/Delivered/).first()).toBeVisible();
  };
  const rowVersion = async () => Number((await admin.call<{ order: { ROW_VER: number } }>("GET", `/api/admin/orders/${no}`, undefined, admin.reason)).order.ROW_VER);
  const by = { memo: "화면 테스트", requesterTypeCd: "ADMIN", requestChannelCd: "INTERNAL" };

  const before = await dates();
  expect(before).toHaveLength(1);   // 배송 완료된 상품 하나만
  const text = `${TEXT} ${before[0]!.replaceAll("-", "/")}.`;
  await show();
  await expect(page.getByText(text)).toHaveCount(1);

  await admin.call("POST", `/api/admin/orders/${no}/hold`, { ...by, holdReasonCd: "CUSTOMER_REQUEST", rowVersion: await rowVersion() });
  expect(await dates()).toEqual([]);
  await show();
  await expect(page.getByText(TEXT)).toHaveCount(0);

  await admin.call("POST", `/api/admin/orders/${no}/hold/release`, { ...by, releaseReasonCd: "REVIEW_CLEARED", rowVersion: await rowVersion() });
  expect(await dates()).toEqual(before);   // 같은 날 걸고 풀어 미룬 날수는 0
  await show();
  await expect(page.getByText(text)).toHaveCount(1);
});
