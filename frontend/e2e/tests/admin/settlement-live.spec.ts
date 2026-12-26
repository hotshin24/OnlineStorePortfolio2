import { expect, test, dialog } from "../../lib/adminFixtures";

test("정산 마감: 미제공 서버는 처리 단추가 없고, 제공 서버는 가마감 후 다시 읽음", async ({ admin, page }) => {
  const data = await admin.call<{ items: { closingYm: string; settlementClosingStatusCd: string }[] }>("GET", "/api/admin/settlement-closings").catch((e: Error) => {
    if (/: 404\b/.test(e.message)) return null;
    throw e;
  });
  await page.goto("/settlement-closings");
  if (data === null) {
    await expect(page.getByRole("alert")).toBeVisible();
    await expect(page.getByRole("button", { name: /가마감|결산 확정/ })).toHaveCount(0);
    await page.reload();
    await expect(page.getByRole("alert")).toBeVisible();
    return;
  }
  const open = data.items.find(x => x.settlementClosingStatusCd === "OPEN");
  expect(open, "가마감할 미마감 월이 필요함").toBeTruthy();
  await page.goto(`/settlement-closings/${open!.closingYm}`);
  await page.getByRole("button", { name: "가마감", exact: true }).click();
  await dialog(page, /가마감/).getByRole("button", { name: /가마감/ }).click();
  await expect.poll(async () => (await admin.call<{ settlementClosingStatusCd: string }>("GET", `/api/admin/settlement-closings/${open!.closingYm}`)).settlementClosingStatusCd).toBe("PRE_CLOSED");
  await page.reload(); await expect(page.locator("main")).toContainText("가마감");
});
