import { expect, test } from "@playwright/test";
import { ADMIN, adminSession, fakeAi } from "./lib";

test("권한이 회수된 과거 답은 형식 오류 대신 서버 안내를 표시한다", async ({ page }) => {
  await adminSession(page, []);
  await fakeAi(page, "admin", [{ status: "SUCCEEDED", failure: { code: "NOT_PERMITTED", message: "권한이 바뀌어 이 답을 볼 수 없습니다." } }]);
  await page.goto(ADMIN);
  await page.getByRole("button", { name: "AI 도우미" }).click();
  await page.getByRole("textbox", { name: "질문" }).fill("이전 답을 확인해 주세요.");
  await page.getByRole("button", { name: "보내기" }).click();
  await expect(page.getByRole("alert")).toContainText("권한이 바뀌어 이 답을 볼 수 없습니다.");
  await expect(page.getByText("답의 형식이 잘못되어 보여 드릴 수 없습니다.")).toHaveCount(0);
});
