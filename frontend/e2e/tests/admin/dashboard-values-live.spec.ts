import { expect, test, mdAdmin } from "../../lib/adminFixtures";
import { Admin } from "../../lib/admin";
import { ADMIN_STATE, MD_STATE } from "../../lib/env";

type Dashboard = { baseAt: string; sections: Record<string, unknown> };
type Row = Record<string, number>;
const rows = <T>(data: T[] | { rows: T[] }) => Array.isArray(data) ? data : data.rows;
const sum = (data: Row[], key: string) => data.reduce((total, r) => {
  expect(Number.isSafeInteger(r[key]), key).toBe(true);
  return total + r[key];
}, 0);
const total = async (a: Admin, path: string) => (await a.call<{ totalCnt: number }>("GET", path, undefined, a.reason)).totalCnt;

// 근거: C34-017 1항·stat_content.py ST-10 A·ST-11 A — 대시보드 수는 동일 조건 목록/집계 API와 같아야 한다.
// 목록을 전후 두 번 읽어 값이 안정적인 구간만 비교한다. API들이 같은 DB 스냅샷을 공유한다는 가정은 하지 않는다.
for (const name of ["orders", "products", "members", "notifications", "stats", "analytics", "inventory", "security"]) {
  test(`대시보드 ${name}: 별도 목록·집계 합계와 화면 숫자를 새로고침 전후 대조`, async ({ page, admin }) => {
    const read = async (d: Dashboard): Promise<number> => {
      const day = d.baseAt.slice(0, 10);
      if (name === "products") return total(admin, "/api/admin/styles?page=1&size=1");
      if (name === "orders") return total(admin, `/api/admin/orders?status=PAYMENT_PENDING&from=${d.sections.listFrom}&to=${day}&page=1&size=1`);
      if (name === "members") return total(admin, `/api/admin/members?from=${day}&to=${day}&page=1&size=1`);
      if (name === "inventory") return total(admin, "/api/admin/shipments?overdue=true&page=1&size=1");
      if (name === "security") {
        const list = await admin.call<unknown[]>("GET", "/api/admin/admin-users?status=ACTIVE&limit=200");
        expect(list.length, "상한에 닿으면 전체 합계 근거가 아님").toBeLessThan(200);
        return list.length;
      }
      if (name === "notifications") {
        return (await admin.call<unknown[]>("GET", "/api/admin/notification-templates?statusCd=IN_REVIEW")).length;
      }
      const period = name === "analytics" ? d.sections.period as { from: string; to: string } : { from: day, to: day };
      const list = rows(await admin.call<Row[] | { rows: Row[] }>("GET", `/api/admin/stats/sales?from=${period.from}&to=${period.to}`));
      expect(list.length, "해당 기간 매출 집계 자료 필요").toBeGreaterThan(0);
      return sum(list, name === "stats" ? "paidAmt" : "netSalesAmt");
    };
    const initial = await admin.call<Dashboard>("GET", `/api/admin/dashboards/${name}`);
    for (let pass = 0; pass < 2; pass++) {
      const before = await read(initial);
      const pending = page.waitForResponse(r => new URL(r.url()).pathname === `/api/admin/dashboards/${name}` && r.request().method() === "GET");
      if (pass === 0) await page.goto(`/dashboards/${name}`); else await page.reload();
      const response = await pending;
      expect(response.ok()).toBe(true);
      const d = await response.json() as Dashboard;
      expect(d.baseAt.slice(0, 10), "날짜 경계는 자료 조건 변경으로 재실행 필요").toBe(initial.baseAt.slice(0, 10));
      const expected = await read(d);
      expect(expected, "전후 목록 합계가 변함: 동시 변경 자료를 고정한 뒤 재실행 필요").toBe(before);
      const spec: Record<string, [string, string, string, string, string]> = {
        products: ["status", "ALL", "상품 현황", "전체 등록", "개"],
        members: ["status", "joinToday", "회원 현황", "오늘 가입", "명"],
        security: ["accounts", "activeCnt", "관리자 계정", "사용 중", "명"],
        analytics: ["sales", "totalAmt", "매출 요약", "총 매출 (순매출)", "원"],
      };
      if (name in spec) {
        const [section, key, group, label, unit] = spec[name];
        expect((d.sections[section] as Row)[key]).toBe(expected);
        await expect(page.getByRole("list", { name: group, exact: true }).getByRole("listitem").filter({ has: page.getByText(label, { exact: true }) }).locator("b").first()).toHaveText(`${expected.toLocaleString("ko-KR")}${unit}`);
      } else if (name === "notifications") {
        const types = d.sections.types as Row[];
        expect(sum(types, "inReviewCnt")).toBe(expected);
        const section = page.getByRole("region", { name: "알림 종류", exact: true });
        await section.getByText("표로 보기", { exact: true }).click();
        const cells = section.locator("tbody tr td:nth-child(4)");
        await expect(cells).toHaveCount(types.length);
        const text = await cells.allTextContents();
        expect(text.reduce((n, t) => n + Number(t.replaceAll(",", "")), 0)).toBe(expected);
      } else if (name === "stats") {
        expect((d.sections.today as Row).paidAmt).toBe(expected);
        await expect(page.getByRole("region", { name: /오늘의 순매출 현황/ }).locator("dl div").filter({ has: page.getByText("결제 금액", { exact: true }) }).locator("dd")).toHaveText(`${expected.toLocaleString("ko-KR")}원`);
      } else {
        const key = name === "orders" ? "PAYMENT_PENDING" : "OVERDUE";
        expect((d.sections.todo as Row)[key]).toBe(expected);
        const label = name === "orders" ? "결제 대기" : "출고 기한 지남";
        await expect(page.getByRole("link").filter({ hasText: label }).first().locator("b")).toHaveText(new RegExp(`^${expected.toLocaleString("ko-KR")}(건)?$`));
      }
    }
  });
}

// 근거: C34-017 1항 — 담당 브랜드·창고 관리자는 전체 관리자보다 범위가 작고 각자 목록 합계와 같아야 한다.
for (const kind of ["brand", "warehouse"] as const) {
  test(`대시보드 담당 ${kind}: 범위 축소와 목록 합계`, async ({ admin, browser, baseURL }) => {
    const limited = kind === "brand" ? await mdAdmin() : await Admin.as("wh.ich");
    try {
      const name = kind === "brand" ? "products" : "inventory";
      const listPath = kind === "brand" ? "/api/admin/styles?page=1&size=1" : "/api/admin/shipments?overdue=true&page=1&size=1";
      const full = await total(admin, listPath), scoped = await total(limited, listPath);
      expect(full, `자료 또는 권한 확인 필요: 범위 밖 자료가 있어야 축소를 검증할 수 있음 (${kind}, 전체=${full}, 담당=${scoped})`).toBeGreaterThan(scoped);
      const d = await limited.call<Dashboard>("GET", `/api/admin/dashboards/${name}`);
      expect(kind === "brand" ? (d.sections.status as Row).ALL : (d.sections.todo as Row).OVERDUE).toBe(scoped);
      const context = await browser.newContext({ baseURL, storageState: kind === "brand" ? MD_STATE : ADMIN_STATE.replace(/[^/]+$/, "as-wh.ich.json") });
      try {
        const page = await context.newPage();
        await page.goto(`/dashboards/${name}`);
        const label = kind === "brand" ? "전체 등록" : "출고 기한 지남";
        const group = kind === "brand" ? "상품 현황" : "재고와 출고의 지금";
        await expect(page.getByRole("list", { name: group, exact: true }).getByRole("listitem").filter({ has: page.getByText(label, { exact: true }) }).locator("b").first()).toHaveText(`${scoped.toLocaleString("ko-KR")}${kind === "brand" ? "개" : "건"}`);
        await page.reload();
        await expect(page.getByRole("list", { name: group, exact: true }).getByRole("listitem").filter({ has: page.getByText(label, { exact: true }) }).locator("b").first()).toHaveText(`${scoped.toLocaleString("ko-KR")}${kind === "brand" ? "개" : "건"}`);
      } finally { await context.close(); }
      expect(await total(limited, listPath), "범위 조회 도중 자료 변경").toBe(scoped);
      expect(await total(admin, listPath), "전체 조회 도중 자료 변경").toBe(full);
    } finally { await limited.close(); }
  });
}
