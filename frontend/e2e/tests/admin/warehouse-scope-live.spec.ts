import { test, expect } from "@playwright/test";
import { need, required } from "../../lib/identityLive";
import { bindSideAdmin, sideQuery, type Role } from "../../lib/sideLive";
test.use({ trace: "off", screenshot: "off", video: "off" });
test.beforeEach(async ({}, info) => need(info.config.configFile?.endsWith("scripts/c36-042/playwright.config.ts"), "환경: C36-042 전용 설정 필요"));
type Row = { SHIPMENT_REQUEST_ID: number; WAREHOUSE_ID: number };
type List = { totalCnt: number; items: Row[] };
async function allRows(role: Role) {
  const rows: Row[] = []; let total = 0;
  for (let page = 1; ; page++) {
    const r = await sideQuery<List>(role, `/api/admin/shipments?overdue=true&size=100&page=${page}`);
    need(page === 1 || r.totalCnt === total, "자료: 조회 중 기한 초과 목록 변동"); total = r.totalCnt; rows.push(...r.items);
    need(Number.isInteger(total) && total >= 0 && rows.length <= total && (r.items.length > 0 || rows.length === total), "API: 목록 쪽 정보 불일치");
    if (rows.length === total) break;
  }
  need(new Set(rows.map(r => r.SHIPMENT_REQUEST_ID)).size === total, "API: 목록 중복"); return rows;
}
test("F053 부산 창고와 전체 관리자: 대시보드 기한 초과 수·연결 목록 일치", async ({ browser, baseURL }) => {
  let stage = "부산 준비 자료";
  try {
    const id = Number(required("C36_BUSAN_REQUEST_ID")); need(Number.isSafeInteger(id) && id > 0, "자료: 준비 SQL의 요청 번호 필요");
    const root = await allRows("admin"), busan = await allRows("wh.bsn");
    need(busan.some(r => r.SHIPMENT_REQUEST_ID === id) && busan.every(r => r.WAREHOUSE_ID === 2), "자료/API: 부산 준비 요청·창고 범위 불일치");
    expect(busan.map(r => r.SHIPMENT_REQUEST_ID).sort()).toEqual(root.filter(r => r.WAREHOUSE_ID === 2).map(r => r.SHIPMENT_REQUEST_ID).sort());
    for (const [role, rows] of [["admin", root], ["wh.bsn", busan]] as const) {
      stage = `${role} 대시보드·목록`;
      const context = await browser.newContext({ baseURL });
      try {
        const page = await context.newPage(); await bindSideAdmin(page, role);
        const d = await sideQuery<{ sections: { todo: { OVERDUE: number } } }>(role, "/api/admin/dashboards/inventory");
        expect(d.sections.todo.OVERDUE).toBe(rows.length);
        await page.goto("/dashboards/inventory");
        const link = page.getByRole("list", { name: "재고와 출고의 지금" }).getByRole("listitem").filter({ hasText: "출고 기한 지남" }).getByRole("link");
        await expect(link).toContainText(`${rows.length.toLocaleString("ko-KR")}건`);
        await expect(link).toHaveAttribute("href", "/shipments?overdue=true"); await link.click();
        await page.getByRole("combobox", { name: /열람 사유/ }).click(); await page.getByRole("option", { name: "주문·배송 처리", exact: true }).click();
        const count = page.getByRole("region", { name: "출고 요청 목록 결과" }).locator("p").first();
        await expect(count).toContainText(`목록 ${rows.length.toLocaleString("ko-KR")}건`);
        const seen: number[] = [];
        for (let offset = 0; offset < rows.length;) {
          const links = page.locator('tbody a[href^="/shipments/"]'); await expect(links.first()).toBeVisible();
          const ids = await links.evaluateAll(nodes => nodes.map(n => Number(n.getAttribute("href")!.split("/").pop())));
          need(ids.length > 0, "화면: 빈 목록 쪽"); seen.push(...ids); offset += ids.length;
          if (role === "wh.bsn") for (const row of await page.locator("tbody tr").all()) await expect(row.locator("td").nth(6)).toContainText("부산");
          if (offset < rows.length) {
            const response = page.waitForResponse(r => new URL(r.url()).pathname === "/api/admin/shipments" && r.request().method() === "GET");
            await page.getByRole("button", { name: "다음", exact: true }).click(); need((await response).ok(), "API: 다음 쪽 조회 실패");
            await expect(links.first()).not.toHaveAttribute("href", `/shipments/${ids[0]}`);
          }
        }
        expect(seen.sort()).toEqual(rows.map(r => r.SHIPMENT_REQUEST_ID).sort());
        await page.reload(); await expect(count).toContainText(`목록 ${rows.length.toLocaleString("ko-KR")}건`);
      } finally { await context.close(); }
    }
  } catch { throw Error(`F053 실패: ${stage} (목록 본문 비기록)`); }
});
