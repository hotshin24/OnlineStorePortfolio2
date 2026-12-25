import { keepReason, saveReturn } from "../../lib/returnDialog";
import { choose, dialog, expect, test } from "../../lib/adminFixtures";

// 관리자 35 반품 목록 (IM-958 A): 왼쪽 메뉴 → 주문번호로 찾기 → [반품 확인] → 완료로 바뀜, 홈 할 일 칸

test("반품 목록: 메뉴로 열기, 도착 대기 → 반품 확인 → 완료", async ({ page, shop, admin }) => {
  test.setTimeout(180_000);
  const orderNo = await shop.order();
  await admin.ship(orderNo);
  await admin.deliver(orderNo);
  // 고객센터 대리 신청 (불량 1벌)
  const order = await admin.call<{ items: { ORDER_ITEM_SN: number }[] }>("GET", `/api/admin/orders/${orderNo}`, undefined, { "X-Access-Reason": "ORDER_DELIVERY" });
  const item = `${orderNo}-${String(order.items[0].ORDER_ITEM_SN).padStart(2, "0")}`;
  const now = new Date(Date.now() + 9 * 3600_000).toISOString().slice(0, 19);
  await admin.call("POST", `/api/admin/orders/${orderNo}/return-requests`, { items: [{ orderItemNo: item, qty: 1, reasonCd: "DEFECTIVE" }], reasonDetail: "화면 테스트", receivedAt: now });

  await page.goto("/");
  await expect(page.getByRole("link", { name: /^반품 도착 대기/ })).toHaveAttribute("href", "/returns");
  await page.getByRole("navigation", { name: "관리자 메뉴" }).getByRole("link", { name: "반품", exact: true }).click();
  await expect(page).toHaveURL(/\/returns$/);
  await expect(page.getByRole("heading", { level: 1, name: "반품" })).toBeVisible();

  await page.getByRole("textbox", { name: "주문번호" }).fill(orderNo);
  await page.getByRole("button", { name: "검색", exact: true }).click();
  const row = page.getByRole("row").filter({ hasText: orderNo });
  await expect(row).toHaveCount(1);
  await expect(row).toContainText("도착 대기");
  await expect(row).toContainText("판매자 부담");
  await row.getByRole("button", { name: /^반품 확인/ }).click();
  const d = dialog(page, "고객 청약철회 반품 확인");
  await expect(d.getByLabel(/^반품 수량/)).toHaveValue("");   // 신청 수량은 안내로만, 도착한 수량은 사람이 넣음
  await expect(d).toContainText("고객이 신청한 수량은 1개입니다");
  await d.getByLabel(/^반품 수량/).fill("1");
  await d.getByLabel(/^그중 정상/).fill("1");
  await keepReason(d);
  await d.getByRole("button", { name: "다음" }).click();
  await saveReturn(d);
  const done = dialog(page, "반품 확인 저장됨");
  await expect(done).toContainText("1회차 반품을 저장했습니다");
  await done.getByRole("button", { name: "닫기" }).last().click();
  await expect(row).toHaveCount(0);   // 도착 대기 목록에서 빠짐
  await choose(page.getByRole("combobox", { name: "상태" }), "COMPLETED");
  await page.getByRole("button", { name: "검색", exact: true }).click();
  await expect(row).toContainText("1 / 1");
  await expect(row.getByRole("button", { name: /^반품 확인/ })).toHaveCount(0);
});
