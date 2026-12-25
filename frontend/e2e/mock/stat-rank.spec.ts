import { expect, test } from "@playwright/test";
import { ADMIN, adminSession, json } from "./lib";

// 상품 판매 순위: 반품 수량·금액을 더해 11열 (반품순위 A). 쪽은 넘치지 않고 표 안에서만 굴러가며, 숫자는 줄이 바뀌지 않는다
test("상품 판매 순위 11열: 쪽 넘침 없음, 숫자가 갈라지지 않음", async ({ page }, info) => {
  await adminSession(page, ["SYS_STAT_PRODUCT:READ"], []);
  const row = (i: number) => ({ rank: i, keyId: i, keyCd: `MW26FWCT10${i}`, keyNm: "Double-Breasted Wool Coat with Belt", orderQty: 12345, orderAmt: 1234567890, canceledQty: 234, canceledAmt: 23456789, returnedQty: 345, returnedAmt: 34567890, netQty: 11766, netAmt: 1176543211 });
  await page.route("**/api/admin/stats/products?*", (r) => json(r, [1, 2, 3, 4, 5].map(row)));
  await page.goto(`${ADMIN}/stats/products`);
  const t = page.getByRole("table").filter({ hasText: "반품 금액" });
  await expect(t.getByRole("row").nth(1)).toContainText("34,567,890원");
  const m = await t.evaluate((el) => {
    const wrap = el.parentElement!;
    const tall = [...el.querySelectorAll("tbody td")].filter((c) => { const r = document.createRange(); r.selectNodeContents(c); return new Set([...r.getClientRects()].map((x) => Math.round(x.top))).size > 1; }).map((c) => c.textContent);
    return { page: document.documentElement.scrollWidth - innerWidth, table: el.scrollWidth, wrap: wrap.clientWidth, tall };
  });
  console.log(info.project.name, JSON.stringify(m));
  await t.scrollIntoViewIfNeeded();
  await page.screenshot({ path: `${process.env.SHOTS ?? "/tmp"}/판매순위_${info.project.name}.png` });
  expect(m.page).toBeLessThanOrEqual(0);
  expect(m.tall).toEqual([]);
});
