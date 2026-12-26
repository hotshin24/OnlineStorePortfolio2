import { test, expect } from "../../lib/fixtures";
import { H, newMember } from "../../lib/member";
import { accountMenu } from "../../lib/ui";

// 실제 서버만 사용한다. 인증 성공은 시험 메일함과 EMPLOYEE_RESALE_RESTRICTION 문서 버전 설정이 필요하다.
// 기본 서버가 닫혀 있으면 닫힘을 확인하며, 인증 성공으로 세지 않는다.
test("임직원 자격: 계정 메뉴로 찾기 → 실제 자격 확인 → 서버 개방 상태와 코드 발송 거절 확인", async ({ page }) => {
  const m = await newMember(page.request);
  const response = await page.request.get("/api/members/me/employee", { headers: { ...H, Authorization: `Bearer ${m.token}` } });
  expect(response.ok()).toBe(true);
  const v = await response.json() as { open: boolean; employee: boolean; reviewing: boolean; termsVer: string | null };
  await page.goto("/account");
  const menu = await accountMenu(page);
  await menu.getByRole("link", { name: "Employee Verification", exact: true }).click();
  await expect(page.getByRole("heading", { name: "Employee Verification", exact: false }).first()).toBeVisible();
  await expect(page.getByTestId("employee-status")).toHaveText(v.reviewing ? "Under review — new employee discounts are paused" : v.employee ? "Verified" : "Not verified");
  if (!v.open || !v.termsVer) {
    await expect(page.getByRole("status")).toContainText("Employee verification is not available yet.");
    await expect(page.getByRole("button", { name: "Send verification code", exact: true })).toHaveCount(0);
  } else {
    // 누구나 만들 수 있는 메일 도메인은 서버가 거절한다. 임의 OTP나 승인된 자격을 주입하지 않는다.
    await page.getByLabel("Company email", { exact: true }).fill(`${m.email.split("@")[0]}@gmail.com`);
    const sent = page.waitForResponse(r => r.url().endsWith("/api/members/me/employee/verification-code") && r.request().method() === "POST");
    await page.getByRole("button", { name: "Send verification code", exact: true }).click();
    const r = await sent;
    expect(r.ok()).toBe(false);
    // 근거: C34-015 acc7:160537191673 — 경로 알림과 구분해 회사 메일 거절을 확인한다.
    await expect(page.getByRole("alert").filter({ hasText: "This isn't a company email address we accept." })).toBeVisible();
    await expect(page.getByLabel("6-digit code", { exact: true })).toHaveCount(0);
  }
  await page.getByRole("button", { name: "Refresh status", exact: true }).click();
  await expect(page.getByTestId("employee-status")).toHaveText(v.reviewing ? "Under review — new employee discounts are paused" : v.employee ? "Verified" : "Not verified");
});
