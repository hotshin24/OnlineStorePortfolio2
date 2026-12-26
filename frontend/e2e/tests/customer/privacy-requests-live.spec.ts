import { expect, test } from "../../lib/fixtures";
import { H, newMember } from "../../lib/member";

// 근거: cs_content.py CL-82 A·CL-90 A — 개인정보 요구는 종류·신청인 구분·내용을 받아 접수하고 접수일+10달력일 기한으로 재조회한다.
test("개인정보 요구: 빈 입력 거절 → 본인 열람 요구 접수 → 기한과 내용을 다시 읽는다", async ({ page }) => {
  const member = await newMember(page.request);
  await page.goto("/privacy-request");
  await page.getByRole("button", { name: "Send request", exact: true }).click();
  await expect(page.getByRole("alert").first()).toBeVisible();
  const body = `내 정보 열람 요청 ${Date.now()}-${Math.random().toString(36).slice(2)}`;
  await page.getByRole("radio", { name: "See my data", exact: true }).check();
  await page.getByRole("radio", { name: "Myself", exact: true }).check();
  await page.getByLabel("Details (required)").fill(body);
  const sent = page.waitForResponse(r => r.request().method() === "POST" && new URL(r.url()).pathname === "/api/privacy-requests");
  await page.getByRole("button", { name: "Send request", exact: true }).click();
  const response = await sent;
  expect(response.ok()).toBe(true);
  const saved = await response.json() as { inquiryNo: string; receivedAt: string; dueDate: string };
  const expected = new Date(`${saved.receivedAt.slice(0, 10)}T00:00:00Z`);
  expected.setUTCDate(expected.getUTCDate() + 10);
  expect(saved.dueDate).toBe(expected.toISOString().slice(0, 10));
  await expect(page.getByRole("heading", { name: "We've received your request", exact: true })).toBeVisible();
  await page.getByRole("link", { name: "See the progress in My Inquiries", exact: true }).click();
  await expect(page).toHaveURL(new RegExp(`/account/inquiries/${saved.inquiryNo}$`));
  await page.reload();
  await expect(page.getByRole("list", { name: "Messages" })).toContainText(body);
  const read = await page.request.get(`/api/members/me/inquiries/${saved.inquiryNo}`, { headers: { ...H, Authorization: `Bearer ${member.token}` } });
  expect(read.ok()).toBe(true);
  const detail = await read.json() as { rights: { request: string; dueDate: string }; messages: { body: string | null }[] };
  expect(detail.rights).toMatchObject({ request: "VIEW", dueDate: saved.dueDate });
  expect(detail.messages.some(m => m.body === body)).toBe(true);
});

// 근거: cs_content.py CL-45 A·CL-79 A — 비회원은 이름·연락처와 수집 동의를 채운 뒤 인증번호를 요청한다. 이 시험은 필수 입력 경계만 덮는다.
test("비회원 문의: 빈 입력과 잘못된 휴대폰은 인증번호 요청 전에 막는다", async ({ page }) => {
  let codeRequests = 0;
  const listener = (r: import("@playwright/test").Request) => {
    if (r.method() === "POST" && new URL(r.url()).pathname === "/api/inquiries/guest/codes") codeRequests++;
  };
  page.on("request", listener);
  await page.goto("/inquiry");
  await page.getByRole("button", { name: "Continue", exact: true }).click();
  await expect(page.getByRole("alert").first()).toBeVisible();
  // 근거: C34-013 3항·n3c 접근 트리 — 레이블과 현재 선택값을 합친 접근 이름이다.
  await page.getByRole("combobox", { name: "Topic (required) Choose a topic", exact: true }).click();
  await page.getByRole("option", { name: "Something else", exact: true }).click();
  await page.getByLabel("Title (required)").fill("상품 문의");
  await page.getByLabel("Your question (required)").fill("소재가 무엇인가요?");
  await page.getByLabel("Your name (required)").fill("시험 사용자");
  await page.getByLabel("Mobile number (required)").fill("123");
  await page.getByRole("checkbox", { name: /I agree to the collection/ }).check();
  await page.getByRole("button", { name: "Continue", exact: true }).click();
  await expect(page.getByText("Enter your mobile number, for example 010-1234-5678.", { exact: true })).toBeVisible();
  await expect(page.getByLabel("Mobile number (required)")).toHaveAttribute("aria-invalid", "true");
  expect(codeRequests).toBe(0);
  page.off("request", listener);
});
