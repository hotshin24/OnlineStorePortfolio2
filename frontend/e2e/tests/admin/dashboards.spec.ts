import { expect, test, choose } from "../../lib/adminFixtures";

// 관리자 33 대시보드 8개 (IM-951~IM-953): 메뉴에서 열기, 구역이 보이는지, 숫자 칸 → 조건 목록, 애널리틱스 기간, 최근 가입 회원 열람 사유.

const DASHBOARDS: [string, string, RegExp][] = [
  ["주문 대시보드", "orders", /최근 14일 결제·환불/],
  ["상품 대시보드", "products", /상품 현황/],
  ["회원 대시보드", "members", /회원 현황/],
  ["메시지 대시보드", "notifications", /오늘 발송 현황/],
  ["통계 대시보드", "stats", /오늘의 순매출 현황/],
  ["애널리틱스 대시보드", "analytics", /매출 요약/],
  ["재고·물류 대시보드", "inventory", /재고 현황/],
  ["관리자·보안 대시보드", "security", /계정 현황/],
];

test("왼쪽 메뉴 그룹 맨 위 대시보드 8개가 열리고 첫 구역이 보인다", async ({ page }) => {
  for (const [label, name, first] of DASHBOARDS) {
    await page.goto("/");
    const response = page.waitForResponse(r => new URL(r.url()).pathname === `/api/admin/dashboards/${name}` && r.request().method() === "GET");
    await page.getByRole("navigation", { name: "관리자 메뉴" }).getByRole("link", { name: label, exact: true }).click();
    await expect(page).toHaveURL(new RegExp(`/dashboards/${name}$`));
    await expect(page.getByRole("heading", { level: 1 })).toContainText(label.replace(" 대시보드", ""));
    await expect(page.getByRole("region", { name: first }).first()).toBeVisible({ timeout: 30_000 });
    await expect(page.getByText(/^기준 \d{4}-\d{2}-\d{2} \d{2}:\d{2}$/)).toBeVisible();
    const api = await response;
    expect(api.ok()).toBe(true);
    const data = await api.json() as { sections: Record<string, unknown> };
    // 근거: 관리자 대시보드 IM-951~IM-953, C34-003 4항 — 각 화면의 대표 숫자를 실제 조회 응답과 대조한다.
    const fields: Record<string, [string, string, string, string, string]> = {
      products: ["상품 현황", "전체 등록", "status", "ALL", "개"],
      members: ["회원 현황", "전체 회원", "status", "total", "명"],
      notifications: ["오늘 채널별 발송", "대체 발송", "today", "fallback", "건"],
      analytics: ["매출 요약", "총 매출 (순매출)", "sales", "totalAmt", "원"],
      security: ["관리자 계정", "사용 중", "accounts", "activeCnt", "명"],
    };
    if (name in fields) {
      const [group, field, section, key, unit] = fields[name];
      const value = (data.sections[section] as Record<string, number>)[key];
      expect(Number.isFinite(value), `${name}.${section}.${key}`).toBe(true);
      await expect(page.getByRole("list", { name: group, exact: true }).getByRole("listitem").filter({ hasText: field }).locator("b").first()).toHaveText(`${value.toLocaleString("ko-KR")}${unit}`);
    } else if (name === "orders") {
      const sales = data.sections.sales as { today: { orderAmt: number } };
      await expect(page.getByRole("list", { name: "오늘 주문 요약" }).getByRole("listitem").filter({ hasText: "오늘 주문 금액" }).locator("b").first()).toHaveText(`${sales.today.orderAmt.toLocaleString("ko-KR")}원`);
    } else if (name === "inventory") {
      const stocks = data.sections.stocks as { available: number }[];
      expect(stocks.length).toBeGreaterThan(0);
      const total = stocks.reduce((n, row) => n + row.available, 0);
      await expect(page.getByRole("list", { name: "재고와 출고의 지금" }).getByRole("listitem").filter({ hasText: "판매 가능 합계" }).locator("b")).toHaveText(`${total.toLocaleString("ko-KR")}개`);
    } else if (name === "stats") {
      const today = data.sections.today as { paidAmt: number };
      await expect(page.getByRole("region", { name: /오늘의 순매출 현황/ }).locator("dl div").filter({ has: page.getByText("결제 금액", { exact: true }) }).locator("dd")).toHaveText(`${today.paidAmt.toLocaleString("ko-KR")}원`);
    }
  }
});

test("주문 대시보드: 할 일 칸 → 그 조건 주문 목록, 새로 고침", async ({ page }) => {
  const response = page.waitForResponse(r => new URL(r.url()).pathname === "/api/admin/dashboards/orders" && r.request().method() === "GET");
  await page.goto("/dashboards/orders");
  const todo = page.getByRole("list", { name: "오늘의 할 일" });
  await expect(todo).toBeVisible({ timeout: 30_000 });
  const initial = await response;
  expect(initial.ok()).toBe(true);
  const refresh = page.waitForResponse(r => new URL(r.url()).pathname === "/api/admin/dashboards/orders" && r.request().method() === "GET");
  await page.getByRole("button", { name: "새로 고침" }).click();
  await expect(page.getByRole("button", { name: "새로 고침" })).toBeEnabled({ timeout: 30_000 });
  const reread = await refresh;
  expect(reread.ok()).toBe(true);
  const { sections } = await reread.json() as { sections: { todo: Record<string, number> } };
  // 근거: C34-003 4항 — 주문 대시보드의 건수는 같은 조회 응답의 상태별 건수와 일치한다.
  for (const [key, label] of [["PAYMENT_PENDING", "결제 대기"], ["SHIPMENT_REQUESTED", "출고 준비"], ["SHIPPED", "배송 중"]]) {
    if (!(key in sections.todo)) continue; // 권한에 따라 서버가 제공하지 않는 칸은 비교하지 않는다.
    await expect(todo.getByRole("link", { name: new RegExp(label) }).locator("b")).toHaveText(sections.todo[key].toLocaleString("ko-KR"));
  }
  expect(sections.todo).toHaveProperty("PAYMENT_PENDING");
  await todo.getByRole("link", { name: /결제 대기/ }).click();
  await expect(page).toHaveURL(/\/orders\?status=PAYMENT_PENDING&from=\d{4}-\d{2}-\d{2}&to=\d{4}-\d{2}-\d{2}/);
});

test("애널리틱스: 기간 고르기 7·14·30일은 주소 ?days=", async ({ page }) => {
  await page.goto("/dashboards/analytics");
  const sales = page.getByRole("region", { name: /매출 요약/ });
  await expect(sales).toBeVisible({ timeout: 30_000 });
  await choose(page.getByRole("combobox", { name: "기간" }), "30");
  await expect(page).toHaveURL(/\?days=30/);
  await expect(sales).toContainText(/앞 기간/, { timeout: 30_000 });
  await expect(page.getByRole("region", { name: /고객 비교/ })).toContainText("첫 구매자");
});

test("통계 대시보드(경영 통계): 기간 고르기는 주소 ?weeks=, 나머지는 더 보기에", async ({ page }) => {
  await page.goto("/dashboards/stats");
  await expect(page.getByRole("button", { name: "4주", exact: true })).toHaveAttribute("aria-pressed", "true", { timeout: 30_000 });
  await page.getByRole("button", { name: "1주", exact: true }).click();
  await expect(page).toHaveURL(/\?weeks=1$/);
  await expect(page.getByRole("list", { name: "1주 매출 요약" })).toContainText(/원/, { timeout: 30_000 });
  await page.getByText(/^더 보기: 최근 12주/).click();
  await expect(page.getByRole("region", { name: "최근 12개월" })).toBeVisible();
});

test("회원 대시보드: 최근 가입 회원은 열람 사유를 고르면 이름 가린 값으로", async ({ page }) => {
  await page.goto("/dashboards/members");
  const recent = page.getByRole("region", { name: /최근 가입 회원/ });
  await expect(recent).toBeVisible({ timeout: 30_000 });
  await recent.locator("summary").click();
  await expect(recent.locator("tbody tr").first()).toBeVisible({ timeout: 30_000 });
  const name = await recent.locator("tbody tr td:nth-child(3)").first().textContent();
  expect(name ?? "").toMatch(/\*|^-$/);
});

test("없는 대시보드 주소는 404", async ({ page }) => {
  await page.goto("/dashboards/nothing");
  await expect(page.getByText("404")).toBeVisible();
});
