import { expect, test } from "../../lib/adminFixtures";
import { MD_STATE } from "../../lib/env";

// 설계·아키텍처 검토 화면을 실제 서버와 저장소의 실제 결과 파일(docs/검토기록)로 본다. 켜지 않은 서버에서는 주소가 없으므로 건너뛴다.
const shot = (n: string) => ({ path: `test-results/review-${n}.png`, fullPage: true });

test("일곱 화면이 실제 결과 파일로 열리고, 기준 커밋과 환경과 범위를 보인다", async ({ page, admin }) => {
  // 근거 없음: 일곱 화면 정책 번호는 1번·31번 확인 필요. 비활성 분기는 일곱 화면 검증이 아니다.
  expect(process.env.E2E_ADMIN_DESIGN_REVIEW, "환경: 본문 실행에는 E2E_ADMIN_DESIGN_REVIEW=on 필요").toBe("on");
  const screenRequests: string[] = [];
  page.on("request", r => { if (r.url().includes("/api/admin/design-review/")) screenRequests.push(r.url()); });
  test.setTimeout(120_000);
  // 시험 자체의 사전 조회는 화면이 보낸 요청 수에 포함하지 않는다.
  const on = await admin.call<{ screens: Record<string, string> }>("GET", "/api/admin/design-review/screens").catch((e: Error) => { if (e.message.includes(" 404 ") || /: 404/.test(e.message)) return null; throw e; });
  screenRequests.length = 0;
  if (process.env.E2E_ADMIN_DESIGN_REVIEW !== "on" || on === null || on.screens.SUMMARY === "OFF") {
    await page.goto("/design-review");
    await expect(page.getByRole("list", { name: "검토 요약" })).toHaveCount(0);
    await expect(page.getByRole("button", { name: "실제 DB와 지금 견주기" })).toHaveCount(0);
    if (process.env.E2E_ADMIN_DESIGN_REVIEW !== "on") {
      await expect(page.getByRole("navigation", { name: "설계 검토" })).toHaveCount(0);
      expect(screenRequests).toEqual([]);
    } else await expect(page.getByRole("note").filter({ hasText: "이 서버에서는 이 화면을 켜지 않았습니다." })).toBeVisible();
    throw new Error("환경: 설계 검토 비활성 — 일곱 화면 본문 미실행");
  }
  type S = { run: { commit: string; environment: string }; counts: Record<string, number>; domains: { domain: string; counts: Record<string, number | null> }[] };
  const sum = await admin.call<S>("GET", "/api/admin/design-review/summary");
  const base = page.locator("dl[aria-label='검토의 기준']");
  await page.goto("/design-review");
  await expect(base).toContainText(sum.run.commit.slice(0, 8));
  await expect(base).toContainText(sum.run.environment);
  const kpi = page.getByRole("list", { name: "검토 요약" }).getByRole("listitem");
  await expect(kpi.filter({ hasText: /^다름/ })).toContainText(sum.counts.MISMATCH.toLocaleString("ko-KR"));
  await expect(kpi.filter({ hasText: /^검사하지 않음/ })).toContainText(sum.counts.NOT_CHECKED.toLocaleString("ko-KR"));
  await expect(kpi.filter({ hasText: /^AI의 의견/ })).toContainText("재지 못함");
  await page.screenshot(shot("1-summary"));

  await page.getByRole("group", { name: "도메인별 결과" }).getByRole("link", { name: "주문" }).click();
  await expect(page.getByRole("heading", { level: 1 })).toContainText("주문 설계 검토");
  await page.screenshot(shot("2-domain"));
  await page.getByRole("group", { name: "테이블 목록" }).getByRole("link", { name: "ORD_ORDER", exact: true }).click();
  await expect(page.getByRole("heading", { level: 1 })).toContainText("ORD_ORDER");
  await expect(page.getByRole("group", { name: "컬럼 비교" }).getByRole("row", { name: /ORDER_ID/ }).first()).toBeVisible();
  await page.screenshot(shot("3-table"));

  await page.goto("/design-review/findings?result=ALL");
  const rows = page.getByRole("group", { name: "결함 목록" }).getByRole("link");
  await rows.first().click();
  await expect(page.getByRole("region", { name: "상세" }).getByRole("heading", { name: "근거" })).toBeVisible();
  await page.screenshot(shot("4-findings"));

  await page.goto("/design-review/compare?result=ALL");
  await expect(page.getByRole("list", { name: "비교한 수" })).toBeVisible();
  await page.getByRole("button", { name: "실제 DB와 지금 견주기" }).click();
  const live = page.getByRole("list", { name: "지금 견준 수" }).getByRole("listitem");
  await expect(live.filter({ hasText: /^같음/ })).toContainText(/[1-9]/);
  await expect(live.filter({ hasText: /^다름/ }), "마이그레이션으로 만든 시험 DB라 다름이 없다").toContainText(/^다름0$/);
  await page.screenshot(shot("5-compare"));

  await page.goto("/design-review/history");
  await expect(page.getByRole("group", { name: "검토한 기록" }).getByText(sum.run.commit.slice(0, 8)).first()).toBeVisible();
  await page.screenshot(shot("6-history"));
  await page.goto("/design-review/impact?table=ORD_ORDER");
  await expect(page.getByText("목록에 없다고 안전하다는 뜻이 아닙니다.")).toBeVisible();
  await expect(page.getByRole("heading", { name: "찾지 못하는 범위" })).toBeVisible();
  await page.screenshot(shot("7-impact"));
});

test.describe("최고 관리자가 아닌 관리자 (MD)", () => {
  test.use({ storageState: async ({}, use) => use(MD_STATE) });
  test("메뉴가 없고, 주소로 열어도 권한 없음이다", async ({ page }) => {
    await page.goto("/design-review");
    await expect(page.getByRole("heading", { level: 1 })).toBeVisible();
    await expect(page.getByRole("navigation", { name: "설계 검토" })).toHaveCount(0);
    await expect(page.getByRole("list", { name: "검토 요약" })).toHaveCount(0);
  });
});
