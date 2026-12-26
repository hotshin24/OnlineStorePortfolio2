import { randomUUID } from "node:crypto";
import { execFileSync } from "node:child_process";
import { test, expect } from "../../lib/fixtures";
import { H, newMember } from "../../lib/member";

// 근거: 회원 32-3·32-4 B·C-332 A~C-334 A·C-336 조건부 A (EmployeeService 명시; 정책 원문 근거 없음 → 1번·31번 확인 필요).
test("F071 회사 메일 인증 → 새로 읽어 자격 확인", async ({ page }) => {
  const domain = process.env.E2E_EMPLOYEE_COMPANY_DOMAIN;
  if (!domain) throw new Error("환경: 허용 회사 도메인 E2E_EMPLOYEE_COMPANY_DOMAIN 필요");
  const m = await newMember(page.request);
  const headers = { ...H, Authorization: `Bearer ${m.token}` };
  const base = "/api/members/me/employee";
  const before = await page.request.get(base, { headers });
  expect(before.ok()).toBe(true);
  expect(await before.json()).toMatchObject({ open: true, employee: false, reviewing: false });
  await page.goto("/account/employee");
  await expect(page.getByTestId("employee-status")).toHaveText("Not verified");
  await page.getByLabel("Company email", { exact: true }).fill(`e2e-${randomUUID()}@${domain}`);
  const sent = page.waitForResponse(r => new URL(r.url()).pathname === `${base}/verification-code` && r.request().method() === "POST");
  await page.getByRole("button", { name: "Send verification code", exact: true }).click();
  expect((await sent).ok()).toBe(true);
  const demo = await page.request.get(`${base}/verification-code/demo`, { headers });
  expect(demo.ok()).toBe(true);
  const { code } = await demo.json() as { code: string | null };
  if (!code || !/^\d{6}$/.test(code)) throw new Error("환경: 가짜 발송 번호 조회 실패");
  const review = page.getByRole("button", { name: "Review verification", exact: true });
  await page.getByLabel("6-digit code", { exact: true }).fill(code);
  await expect(review).toBeDisabled();
  await page.getByRole("checkbox", { name: "I agree to purchase for my own use and not to resell.", exact: true }).check();
  await page.getByLabel("6-digit code", { exact: true }).fill(code.slice(0, 5));
  await expect(review).toBeDisabled();
  await page.getByLabel("6-digit code", { exact: true }).fill(code);
  await review.click();
  const verified = page.waitForResponse(r => new URL(r.url()).pathname === `${base}/verification` && r.request().method() === "POST");
  await page.getByRole("dialog").getByRole("button", { name: "Verify employee status", exact: true }).click();
  expect((await verified).ok()).toBe(true);
  await page.reload();
  await expect(page.getByTestId("employee-status")).toHaveText("Verified");
  const after = await page.request.get(base, { headers });
  expect(after.ok()).toBe(true);
  expect(await after.json()).toMatchObject({ employee: true, reviewing: false, verifiedAt: expect.any(String), reverificationDueDt: expect.any(String) });
});

// 근거: cs_content.py CL-45 A·CL-79 A — 연락처 인증 후 접수,문의번호와 새 인증번호로 재조회.
// 승인된 가짜 로그 공급기 계약: 인자 mobile/codeId/purpose,stdout은 번호 6자리만. 접속 정보·로그는 시험에서 읽지 않는다.
test("F084 비회원 문의 접수 → 새 번호로 재조회", async ({ page }) => {
  test.setTimeout(180_000);
  const runner = process.env.E2E_GUEST_CODE_RUNNER;
  const mobile = process.env.E2E_GUEST_MOBILE;
  if (!runner || !mobile || !/^010\d{8}$/.test(mobile)) throw new Error("환경: E2E_GUEST_CODE_RUNNER 및 실행별 전용 E2E_GUEST_MOBILE 필요");
  const otp = (id: string, purpose: string) => {
    let value: string;
    try { value = execFileSync(runner, [mobile, id, purpose], { encoding: "utf8", timeout: 10_000, stdio: ["ignore", "pipe", "ignore"] }).trim(); }
    catch { throw new Error("환경: 가짜 발송 번호 공급기 실패"); }
    if (!/^\d{6}$/.test(value)) throw new Error("환경: 가짜 발송 번호 형식 오류");
    return value;
  };
  const body = `접수 후 재조회 ${randomUUID()}`;
  await page.goto("/inquiry");
  await page.getByRole("combobox", { name: /Topic/ }).click();
  await page.getByRole("option", { name: "Something else", exact: true }).click();
  await page.getByLabel("Title (required)").fill("비회원 문의 저장 확인");
  await page.getByLabel("Your question (required)").fill(body);
  await page.getByLabel("Your name (required)").fill("시험 사용자");
  await page.getByLabel("Mobile number (required)").fill(mobile);
  await page.getByRole("checkbox", { name: /I agree to the collection/ }).check();
  const issued = page.waitForResponse(r => new URL(r.url()).pathname === "/api/inquiries/guest/codes" && r.request().method() === "POST");
  await page.getByRole("button", { name: "Continue", exact: true }).click();
  const first = await issued;
  expect(first.status()).toBe(202);
  const firstCode = await first.json() as { codeId: string; resendInSec: number };
  const firstAt = Date.now();
  await page.getByLabel("6-digit code", { exact: true }).fill(otp(firstCode.codeId, "SUBMIT"));
  const submitted = page.waitForResponse(r => new URL(r.url()).pathname === "/api/inquiries/guest" && r.request().method() === "POST");
  await page.getByRole("button", { name: "Confirm and send", exact: true }).click();
  const saved = await submitted;
  expect(saved.status()).toBe(201);
  const { inquiryNo } = await saved.json() as { inquiryNo: string };
  await expect(page.getByRole("heading", { name: "We've received your question", exact: true })).toBeVisible();
  await page.getByRole("link", { name: "Check your inquiry", exact: true }).click();
  await page.getByLabel("Inquiry number (required)").fill(inquiryNo);
  await page.getByLabel("Mobile number (required)").fill(mobile);
  // 근거: sys_content.py SY-17 A — 접수와 조회 사이에도 같은 연락처의 재발송 간격을 지킨다.
  if (!Number.isFinite(firstCode.resendInSec) || firstCode.resendInSec < 0 || firstCode.resendInSec > 120) throw new Error("환경: 재발송 간격이 시험 예산 밖");
  await page.waitForTimeout(Math.max(0, firstCode.resendInSec * 1000 + 1000 - (Date.now() - firstAt)));
  const reopened = page.waitForResponse(r => new URL(r.url()).pathname === "/api/inquiries/guest/codes" && r.request().method() === "POST");
  await page.getByRole("button", { name: "Send a code", exact: true }).click();
  const second = await reopened;
  expect(second.status()).toBe(202);
  const secondCode = await second.json() as { codeId: string };
  await page.getByLabel("6-digit code", { exact: true }).fill(otp(secondCode.codeId, "VIEW"));
  await page.getByRole("button", { name: "Show my inquiry", exact: true }).click();
  await expect(page.getByRole("list", { name: "Messages" })).toContainText(body);
  const current = await page.request.get("/api/inquiries/guest/current", { headers: H });
  expect(current.ok()).toBe(true);
  const detail = await current.json() as { messages: { body: string | null }[] };
  expect(detail.messages.some(m => m.body === body)).toBe(true);
});
