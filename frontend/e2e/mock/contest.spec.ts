import { expect, test, type Page } from "@playwright/test";
import { ADMIN, adminSession, json } from "./lib";

// AI 쇼핑 대회 (화면 승인 2026-12-25 12:13). 응답 모양은 AiContestService와 4번의 contest.json과 같다. 값은 지어낸 것
const shot = (page: Page, name: string) => (process.env.SHOTS ? page.screenshot({ path: `${process.env.SHOTS}/${name}_${page.viewportSize()!.width}.png`, fullPage: true }) : undefined);
const step = (stepNo: number, error: string | null = null) => ({ stepNo, at: "2026-12-25T00:41:14", path: stepNo > 2 ? "/checkout" : "/", action: `행동 ${stepNo}`, reason: "까닭", result: null, elapsedMs: 5849, error });
const customer = (personaCd: string, o = {}) => ({ personaCd, personaNm: `고객 ${personaCd}`, goalNm: `${personaCd}의 과제`, fake: true, modelNm: "fake", started: true, success: false, verdictCd: "MODEL_MISTAKE", verdictNote: "주문이 0건 (1건이어야 함)",
  used: { steps: 3, costUsd: 0.00045 }, limit: { steps: 40 }, elapsedMs: 102000, route: [{ path: "/", steps: 2, elapsedMs: 11698 }, { path: "/checkout", steps: 1, elapsedMs: 5849 }], steps: [step(1), step(2), step(3, "눌리지 않음")], problems: [{ kind: "모델 실수", where: "/", note: "끝나지 않았는데 끝났다고 함" }], ...o });
const head = { id: "r97_20261225-114544", contestNo: "r97", openedAt: "2026-12-25T00:41:05", closedAt: "2026-12-25T00:41:22", modelNm: "fake", fake: true, commit: "39076711", environmentNm: "가상 고객 shop-vc" };
const four = [customer("P1"), customer("P4", { success: true, verdictNote: null, steps: [step(1)] }), customer("P5", { started: false, success: null, used: null, elapsedMs: null, route: [], steps: [], problems: [], verdictNote: null }), customer("P7", { success: null })];

async function open(page: Page, body: object) {
  await adminSession(page, ["SYS_AI:READ"], []);
  await page.route("**/api/admin/ai/contests", (r) => json(r, { items: [{ ...head, customerCnt: 4, successCnt: 1, costUsd: 0.0018 }], unreadableCnt: 1 }));
  await page.route(`**/api/admin/ai/contests/${head.id}`, (r) => json(r, { ...head, comparable: true, differ: [], notes: ["실제 AI의 기록이 아님"], customers: four, ...body }));
  await page.goto(`${ADMIN}/ai/contests`);
  await expect(page.getByRole("alert")).toContainText("읽지 못한 대회 기록이 1개");
  await expect(page.getByRole("row", { name: /r97/ })).toContainText("테스트 모델");
  await page.getByRole("link", { name: "r97" }).click();
  await expect(page.getByRole("heading", { level: 1 })).toContainText("테스트 모델 · 실제 AI 결과가 아님");
}

test("나란히: 고객은 번호 차례 그대로이고 순위가 없으며, 시작하지 않은 고객은 실패로 세지 않는다. 행동은 주소에 남는다", async ({ page }) => {
  await open(page, {});
  await expect(page.getByRole("note").first()).toContainText("실제 AI의 실력이나 비용으로 읽지 마세요");
  const t = page.getByRole("table", { name: "고객마다의 결과" });
  await expect(t.getByRole("columnheader")).toHaveText(["항목", "P1 고객 P1", "P4 고객 P4", "P5 고객 P5", "P7 고객 P7"]);
  await expect(t.getByRole("row", { name: /^결과/ }).getByRole("cell")).toHaveText(["실패", "성공", "시작하지 않음", "판정 안 됨"]);
  await expect(t.getByRole("row", { name: /^막힌 곳/ }).getByRole("cell")).toHaveText(["3단계, /checkout", "없음", "-", "3단계, /checkout"]);
  await expect(t.getByRole("row", { name: /^걸린 시간/ }).getByRole("cell").first()).toHaveText("1분 42초");
  await expect(t.getByRole("row", { name: /^비용/ })).toContainText("계산값, 실제로 낸 돈 아님");
  await expect(page.getByText(/[1-4]위|우승|점수/)).toHaveCount(0);
  await shot(page, "contest_1_compare");
  await page.getByRole("button", { name: "P1 고객 P1 행동 보기" }).click();
  await expect(page).toHaveURL(/who=P1/);
  await expect(page.getByRole("heading", { name: "P1 고객 P1: 지나간 길" })).toBeVisible();
  await expect(page.getByText("모델 실수 · / · 끝나지 않았는데 끝났다고 함")).toBeVisible();
  await expect(page.getByText("오류: 눌리지 않음")).toBeVisible();
  await shot(page, "contest_2_steps");
  expect(await page.evaluate(() => document.documentElement.scrollWidth - document.documentElement.clientWidth)).toBeLessThanOrEqual(0);
});

test("조건이 다르면 나란히 놓지 않고 한 명씩만 보인다", async ({ page }) => {
  await open(page, { comparable: false, differ: ["테스트 모델과 실제 모델이 섞임"], customers: [customer("P1"), customer("P4", { fake: false, modelNm: "실제", success: true })] });
  await expect(page.getByText("조건이 서로 달라 나란히 견주지 않습니다: 테스트 모델과 실제 모델이 섞임")).toBeVisible();
  const t = page.getByRole("table", { name: "고객마다의 결과" });
  await expect(t.getByRole("columnheader")).toHaveText(["항목", "P1 고객 P1"]);
  await page.getByRole("button", { name: "P4 고객 P4" }).click();
  await expect(t.getByRole("columnheader")).toHaveText(["항목", "P4 고객 P4"]);
  await expect(t.getByRole("row", { name: /^비용/ })).not.toContainText("계산값");
});
