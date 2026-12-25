import { readFileSync } from "node:fs";
import { expect, test, type Page } from "@playwright/test";
import { ADMIN, adminSession, json } from "./lib";

// 사용자께 보일 화면 사진. 통합 인프라의 값은 시험용 가짜이고, 장애 시험은 저장소의 실제 기록이다. 시험용 가지에만 둔다
const shot = (page: Page, n: string) => page.screenshot({ path: test.info().outputPath(`${n}.png`), fullPage: true });
test("장애 시험 탭", async ({ page }) => {
  const last = new Map<string, Record<string, unknown>>();
  for (const f of ["13번", "14번"]) for (const l of readFileSync(`${__dirname}/../../../docs/아키텍처고도화/시험결과_${f}.jsonl`, "utf8").split("\n").filter(Boolean)) {
    const r = JSON.parse(l), k = r.block + r.accelerated, was = last.get(k);
    last.set(k, { ...r, recordedCnt: Number(was?.recordedCnt ?? 0) + 1, failedCnt: Number(was?.failedCnt ?? 0) + (r.result === "FAIL" ? 1 : 0) });
  }
  await adminSession(page, [], [], 200, true);
  await page.route("**/api/admin/ops/test-results", (r) => json(r, { enabled: true, unreadableLineCnt: 0, items: [...last.values()] }));
  await page.goto(`${ADMIN}/ops-center/tests`);
  await expect(page.getByRole("heading", { name: "장애 시험 F1~F9" })).toBeVisible();
  await shot(page, "tests");
});
