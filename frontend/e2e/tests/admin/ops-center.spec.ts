import { Admin } from "../../lib/admin";
import { MD_STATE } from "../../lib/env";
import { expect, test } from "../../lib/adminFixtures";

// 관제센터 (13번): 실제 백엔드와 DB로 화면이 열리는지, 최고 관리자가 아니면 막히는지. 숫자의 옳고 그름은 백엔드 OpsHttpTest, 화면 모양은 mock/ops-center.spec.ts가 본다.
const SCREENS: [string, string, RegExp][] = [
  ["시스템", "/ops-center/system", /^최근 15분/],
  ["무결성", "/ops-center/integrity", /^도메인/],
  ["저장 공간", "/ops-center/storage", /^지금 볼 것/],
];
/** 미리 잰 기록이라 잰 때가 줄마다 다르고, 읽도록 켜지 않은 서버에서는 안내만 보인다 */
const TESTS = "/ops-center/tests";

test("메뉴에서 관제센터를 열고 탭 4개를 오간다. 구역이 보이고 읽지 못했다는 안내가 없다", async ({ page }) => {
  const failed: string[] = [];
  page.on("response", (r) => { if (r.url().includes("/api/admin/ops/") && !r.ok()) failed.push(`${r.status()} ${r.url()}`); });
  await page.goto("/");
  await page.getByRole("navigation", { name: "관리자 메뉴" }).getByRole("link", { name: "관제센터", exact: true }).click();
  for (const [tab, path, section] of SCREENS) {
    const integrity = tab === "무결성" ? page.waitForResponse(r => new URL(r.url()).pathname === "/api/admin/ops/integrity" && r.request().method() === "GET") : null;
    await page.getByRole("navigation", { name: "관제센터" }).getByRole("link", { name: tab, exact: true }).click();
    await expect(page).toHaveURL(new RegExp(`${path}$`));
    await expect(page.getByRole("heading", { level: 2, name: section })).toBeVisible();
    await expect(page.getByText(/(때|응답) \d{2}:\d{2}:\d{2}/).first()).toBeVisible();
    await expect(page.getByText("지금 읽을 수 없습니다")).toHaveCount(0);
    if (integrity) {
      const response = await integrity;
      expect(response.ok()).toBe(true);
      const result = await response.json() as { value: { domains: Record<string, number>[] } | null };
      expect(result.value, "실제 무결성 집계 자료가 있어야 숫자를 검증한다").not.toBeNull();
      const sum = (key: string) => result.value!.domains.reduce((n, d) => n + d[key], 0);
      const built = sum("defectCnt") + sum("unverifiedCnt") + sum("knownExceptionCnt") + sum("normalCnt");
      // 근거: C34-003 4항 — 무결성 관제는 API의 위반·미검증·정상 예외·정상 합계와 통과 건수를 그대로 보여 준다.
      await expect(page.getByRole("note").filter({ hasText: "정해 둔 규칙" })).toContainText(`정해 둔 규칙 ${built.toLocaleString("ko-KR")}개 가운데 ${sum("normalCnt").toLocaleString("ko-KR")}개 통과`);
      await expect(page.getByRole("note").filter({ hasText: "정해 둔 규칙" })).toContainText(`위반 ${sum("defectCnt").toLocaleString("ko-KR")}`);
    }
  }
  await page.getByRole("navigation", { name: "관제센터" }).getByRole("link", { name: "장애 시험", exact: true }).click();
  await expect(page).toHaveURL(new RegExp(`${TESTS}$`));
  await expect(page.getByText("지금 서버의 상태가 아닙니다.")).toBeVisible();
  expect(failed).toEqual([]);
});

test("없는 AI 실행 번호는 없다고 알리고 관제 목록으로 돌아간다", async ({ page }) => {
  await page.goto("/ops-center/ai/NO-SUCH-RUN");
  await expect(page.getByText("없는 AI 실행입니다")).toBeVisible();
  await page.getByRole("link", { name: "← AI 실행 관제" }).click();
  await expect(page).toHaveURL(/\/ops-center\/ai$/);
});

test.describe("최고 관리자가 아닌 관리자 (MD)", () => {
  test.use({ storageState: async ({}, use) => use(MD_STATE) });

  test("메뉴에 관제센터가 없고, 주소로 열어도 권한 없음이며 서버도 403으로 막는다", async ({ page }) => {
    await page.goto("/");
    const menu = page.getByRole("navigation", { name: "관리자 메뉴" });
    await expect(menu.getByRole("link").first()).toBeVisible();
    await expect(menu.getByRole("link", { name: "관제센터" })).toHaveCount(0);
    for (const path of [...SCREENS.map((s) => s[1]), TESTS, "/ops-center/ai/NO-SUCH-RUN"]) {
      await page.goto(path);
      await expect(page.getByText("403", { exact: true })).toBeVisible();
      await expect(page.getByRole("heading", { level: 1, name: "관제센터" })).toHaveCount(0);
    }
    const md = await Admin.open(MD_STATE);
    try {
      for (const api of ["ai", "ai/runs/none", "system", "integrity", "storage", "test-results"])
        await expect(md.call("GET", `/api/admin/ops/${api}`), api).rejects.toThrow(/: 403 /);
    } finally { await md.close(); }
  });
});
