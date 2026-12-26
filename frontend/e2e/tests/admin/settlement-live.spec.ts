import { expect, test, dialog } from "../../lib/adminFixtures";

// 근거: stl_content.py WC-472 A·WC-473 A — 회계 검토 전 임시 기준으로 결산을 확정할 수 없다.
test("정산 마감: 미제공 서버는 처리 단추가 없고, 제공 서버는 가마감 후 다시 읽음", async ({ admin, page }) => {
  const data = await admin.call<{ items: { closingYm: string; settlementClosingStatusCd: string }[] }>("GET", "/api/admin/settlement-closings").catch((e: Error) => {
    if (/: 404\b/.test(e.message)) return null;
    throw e;
  });
  if (process.env.E2E_PREPARE_ACCEPT_FIXTURES === "true") {
    expect(data, "accept는 실제 정산 API가 필요합니다").not.toBeNull();
    expect(data?.items.some(x => x.closingYm === "2000-01" && x.settlementClosingStatusCd === "OPEN"), "accept 합성 월은 미마감이어야 합니다").toBe(true);
  }
  await page.goto("/settlement-closings");
  if (data === null) {
    await expect(page.getByRole("alert")).toBeVisible();
    await expect(page.getByRole("button", { name: /가마감|결산 확정/ })).toHaveCount(0);
    await page.reload();
    await expect(page.getByRole("alert")).toBeVisible();
    return;
  }
  if (!data.items.length) {
    const jobs = await admin.call<{ jobCd: string; runnable: boolean }[]>("GET", "/api/admin/batch-jobs");
    expect(jobs.find(x => x.jobCd === "SCM_SETTLEMENT_REVENUE")?.runnable ?? false).toBe(false);
    await expect(page.getByText("아직 정산을 연 달이 없습니다.")).toBeVisible();
    await page.reload(); await expect(page.getByText("아직 정산을 연 달이 없습니다.")).toBeVisible();
    return;
  }
  const currentMonth = new Date(Date.now() + 9 * 3600_000).toISOString().slice(0, 7);
  const open = data.items.filter(x => x.settlementClosingStatusCd === "OPEN" && x.closingYm < currentMonth).sort((a,b) => a.closingYm.localeCompare(b.closingYm))[0];
  if (!open) {
    const month = data.items.find(x => x.settlementClosingStatusCd === "PRE_CLOSED") ?? data.items[0];
    const path = `/api/admin/settlement-closings/${month.closingYm}`;
    const before = await admin.call<{ rowVer: number; accountingReviewedYn: string; settlementClosingStatusCd: string }>("GET", path);
    expect(before.accountingReviewedYn).not.toBe("Y");
    await page.goto(`/settlement-closings/${month.closingYm}`);
    await expect(page.locator("main")).toContainText("회계 검토 전, 제출 금지");
    await expect(page.getByRole("button", { name: "결산 확정", exact: true })).toBeDisabled();
    await expect(admin.call("POST", `${path}/finalize`, { rowVer: before.rowVer })).rejects.toThrow(/: 4\d\d/);
    const rejected = await admin.call<typeof before>("GET", path);
    expect(rejected.settlementClosingStatusCd).toBe(before.settlementClosingStatusCd);
    expect(rejected.rowVer).toBe(before.rowVer);
    expect(rejected.accountingReviewedYn).toBe(before.accountingReviewedYn);
    await page.reload(); await expect(page.locator("main")).toContainText("회계 검토 전, 제출 금지");
    return;
  }
  expect(open, "가마감할 미마감 월이 필요함").toBeTruthy();
  await page.goto(`/settlement-closings/${open!.closingYm}`);
  await page.getByRole("button", { name: "가마감 계산", exact: true }).click();
  await dialog(page, /가마감/).getByRole("button", { name: /가마감/ }).click();
  await expect.poll(async () => (await admin.call<{ settlementClosingStatusCd: string }>("GET", `/api/admin/settlement-closings/${open!.closingYm}`)).settlementClosingStatusCd).toBe("PRE_CLOSED");
  await page.reload(); await expect(page.locator("main")).toContainText("가마감");
});
