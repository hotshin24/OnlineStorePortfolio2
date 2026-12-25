import { test, expect } from "../../lib/fixtures";
import { Admin, orderSkuCandidates } from "../../lib/admin";
import { H, newMember, placeOrder } from "../../lib/member";

// 자동 구매 확정 날짜 (OC-396 A, STB-126): 실제 서버가 저장한 날짜와 화면의 문장이 같은지. V47과 그 서버가 있어야 통과한다
const TEXT = "This purchase will be confirmed automatically on";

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

  await admin.deliver(no);
  const i = await item();
  const due = new Date(`${i.deliveredAt!.slice(0, 10)}T00:00:00Z`);
  due.setUTCDate(due.getUTCDate() + 8);   // 기본 7일: 배송 완료 날짜 + 7일 + 1일
  expect(i.autoPurchaseConfirmDueDt).toBe(due.toISOString().slice(0, 10));
  await show();
  await expect(page.getByText(`${TEXT} ${i.autoPurchaseConfirmDueDt!.replaceAll("-", "/")}.`)).toHaveCount(1);
});
