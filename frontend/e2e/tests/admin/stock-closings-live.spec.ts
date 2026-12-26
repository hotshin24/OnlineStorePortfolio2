import { test, expect, choose } from "../../lib/adminFixtures";

test("재고 월 마감: 실제 연월 찾기 → 가마감 취소 → 서버 상태 확인", async ({ page, admin }) => {
  test.setTimeout(90_000);
  await admin.runJob("INV_CLOSING");
  const months = await admin.call<{ closingYm: string; monthlyClosingStatusCd: string }[]>("GET", "/api/admin/stock-closings");
  const current = new Date(Date.now() + 9 * 3600_000).toISOString().slice(0, 7).replace("-", "");
  const ordered = [...months].sort((a, b) => a.closingYm.localeCompare(b.closingYm));
  const selected = process.env.E2E_PREPARE_ACCEPT_FIXTURES === "true" ? ordered.find(m => m.closingYm === "200001") : ordered.find(m => m.monthlyClosingStatusCd === "PRE_CLOSED") ?? ordered.find((m, index) =>
    m.monthlyClosingStatusCd === "OPEN" && m.closingYm < current && (index === 0 || ["CLOSED", "FINALIZED"].includes(ordered[index - 1].monthlyClosingStatusCd)));
  expect(selected, "검수 DB에 지난 월의 가마감 가능한 기록이 필요합니다.").toBeTruthy();
  const ym = selected!.closingYm;
  const wasOpen = selected!.monthlyClosingStatusCd === "OPEN";
  if (wasOpen) await admin.call("POST", `/api/admin/stock-closings/${ym}/pre-close`, {});
  try {
  await page.goto("/stock-closings");
  await choose(page.getByRole("combobox", { name: "마감 상태" }), "PRE_CLOSED");
  await page.getByRole("region", { name: "목록", exact: true }).getByRole("button", { name: ym, exact: true }).click();
  await expect(page.getByRole("heading", { name: `${ym} · 가마감` })).toBeVisible();
  await page.getByRole("button", { name: "가마감 취소", exact: true }).click();
  const d = page.getByRole("dialog", { name: `${ym} 가마감 취소` });
  await d.getByLabel("대상 월과 처리 내용을 확인했습니다.").check();
  await d.getByRole("button", { name: "확인 처리" }).click();
  await expect(d).toBeHidden();
  await expect(page.getByRole("heading", { name: `${ym} · 진행 중` })).toBeVisible();
  const saved = await admin.call<{ closingYm: string; monthlyClosingStatusCd: string }[]>("GET", "/api/admin/stock-closings");
  expect(saved.find(m => m.closingYm === ym)?.monthlyClosingStatusCd).toBe("OPEN");
  } finally {
    // 실패하더라도 시험이 선택한 월의 원래 상태로 복구한다.
    const latest = await admin.call<{ closingYm: string; monthlyClosingStatusCd: string }[]>("GET", "/api/admin/stock-closings");
    const state = latest.find(m => m.closingYm === ym)?.monthlyClosingStatusCd;
    if (!wasOpen && state === "OPEN") await admin.call("POST", `/api/admin/stock-closings/${ym}/pre-close`, {});
    if (wasOpen && state === "PRE_CLOSED") await admin.call("POST", `/api/admin/stock-closings/${ym}/pre-close/cancel`, {});
  }
});
