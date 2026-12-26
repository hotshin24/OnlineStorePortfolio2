import { test, expect, type Page } from "@playwright/test";
import { H, newMember } from "../../lib/member";
import { adminQuery, freshNotification, need, required, unsubscribeLink } from "../../lib/identityLive";
test.use({ trace: "off", screenshot: "off", video: "off" });
test.beforeEach(async ({}, info) => {
  need(info.config.configFile?.endsWith("scripts/c36-039/playwright.config.ts"), "환경: C36-039 전용 설정 필요");
});
async function screenCode(page: Page, read: () => Promise<string>) {
  try { await page.getByLabel("6-digit code", { exact: true }).fill(await read()); }
  catch { throw Error("환경/화면: 새 인증 코드 입력 실패 (값 비기록)"); }
}
test("F071 새 회원: 회사 이메일 인증 성공 → 자격 재조회", async ({ page }) => {
  let stage = "자료 준비";
  try {
    const member = await newMember(page.request), headers = { ...H, Authorization: `Bearer ${member.token}` };
    const r = await page.request.get("/api/members/me/employee", { headers }); need(r.ok(), "API: 자격 조회 실패");
    const before = await r.json();
    need(before.open && !before.employee && !before.reviewing && before.termsVer === required("C36_EMPLOYEE_TERMS_VER"), "자료: 개방·새 회원·약관 버전 필요");
    const email = `${member.email.split("@")[0]}@${required("C36_EMPLOYEE_DOMAIN")}`;
    await page.goto("/account/employee"); await expect(page.getByTestId("employee-status")).toHaveText("Not verified");
    await page.getByLabel("Company email", { exact: true }).fill(email);
    const read = await freshNotification("EMAIL", email); stage = "회사 코드 발급";
    const sent = page.waitForResponse(r => r.url().endsWith("/employee/verification-code") && r.request().method() === "POST");
    await page.getByRole("button", { name: "Send verification code", exact: true }).click(); need((await sent).ok(), "API: 코드 발급 실패");
    await screenCode(page, read);
    await page.getByRole("checkbox", { name: "I agree to purchase for my own use and not to resell." }).check();
    await page.getByRole("button", { name: "Review verification", exact: true }).click(); stage = "회사 자격 인증";
    await page.getByRole("dialog").getByRole("button", { name: "Verify employee status", exact: true }).click();
    await expect(page.getByTestId("employee-status")).toHaveText("Verified");
    await page.reload(); await expect(page.getByTestId("employee-status")).toHaveText("Verified");
    const after = await page.request.get("/api/members/me/employee", { headers }); need(after.ok(), "API: 재조회 실패");
    const state = await after.json(); expect(state.employee).toBe(true); expect(state.reviewing).toBe(false);
  } catch { throw Error(`F071 실패: ${stage} (민감 본문 비기록)`); }
});
test("F075 새 회원: 실제 메일 링크 → 철회 → 재조회와 다른 동의 보존", async ({ page }) => {
  let stage = "새 회원 광고 동의";
  try {
    const member = await newMember(page.request), headers = { ...H, Authorization: `Bearer ${member.token}` };
    await page.goto("/account#preferences");
    const email = page.getByRole("checkbox", { name: /News, offers and new arrivals by email/ }); await email.check();
    await page.getByRole("button", { name: "Save preferences", exact: true }).click(); await expect(page.getByText(/Saved\./).first()).toBeVisible();
    const read = async () => {
      const r = await page.request.get("/api/members/me/consents", { headers }); need(r.ok(), "API: 동의 조회 실패");
      return (await r.json()).items as { item: string; agreed: boolean }[];
    };
    const snapshot = (items: { item: string; agreed: boolean }[]) => items.filter(c => c.item !== "ADVERTISING_EMAIL").map(c => ({ item: c.item, agreed: c.agreed })).sort((a,b) => a.item.localeCompare(b.item));
    const before = await read(); expect(before.find(c => c.item === "ADVERTISING_EMAIL")?.agreed).toBe(true);
    stage = "새 회원 실제 광고 링크 준비"; const link = await unsubscribeLink(member.memberNo);
    stage = "수신거부 화면"; await page.goto(link);
    await expect(page.getByRole("button", { name: "Unsubscribe", exact: true })).toBeVisible(); expect(new URL(page.url()).hash).toBe("");
    expect((await read()).find(c => c.item === "ADVERTISING_EMAIL")?.agreed).toBe(true);
    await page.getByRole("button", { name: "Unsubscribe", exact: true }).click();
    await expect(page.getByRole("status")).toContainText("You've been unsubscribed from marketing emails.");
    const after = await read(); expect(after.find(c => c.item === "ADVERTISING_EMAIL")?.agreed).toBe(false); expect(snapshot(after)).toEqual(snapshot(before));
    await page.goto("/account#preferences"); await expect(email).not.toBeChecked(); await page.reload(); await expect(email).not.toBeChecked();
  } catch { throw Error(`F075 실패: ${stage} (링크·본문 비기록)`); }
});
test("F084 비회원: 문자 인증 → 접수 → 답변 → 새 창에서 재인증·재조회", async ({ page, browser, baseURL }) => {
  test.setTimeout(120_000); // 접수/조회 공통 휴대폰 재발급 간격을 서버 응답대로 지킨다.
  let stage = "문의 작성";
  try {
    const mobile = required("C36_GUEST_MOBILE"); need(/^01\d{8,9}$/.test(mobile), "자료: 전용 시험 휴대폰 필요");
    await page.goto("/inquiry"); await page.getByRole("combobox", { name: /^Topic \(required\)/ }).click(); await page.getByRole("option", { name: "Something else", exact: true }).click();
    await page.getByLabel("Title (required)", { exact: true }).fill("C36-039 비회원 문의");
    await page.getByLabel("Your question (required)", { exact: true }).fill("옆자리에서 문의 접수와 답변 재조회를 확인합니다.");
    await page.getByLabel("Your name (required)", { exact: true }).fill("시험고객"); await page.getByLabel("Mobile number (required)", { exact: true }).fill(mobile);
    await page.getByRole("checkbox", { name: /I agree to the collection of my name and mobile number/ }).check();
    const read = await freshNotification("SMS", mobile); stage = "접수 문자 인증";
    const sent = page.waitForResponse(r => r.url().endsWith("/inquiries/guest/codes") && r.request().method() === "POST");
    await page.getByRole("button", { name: "Continue", exact: true }).click(); const issued = await sent; need(issued.ok(), "API: 문자 발급 실패");
    const { resendInSec } = await issued.json();
    need(Number.isFinite(resendInSec) && resendInSec >= 0 && resendInSec <= 60, "환경: 지원 범위 밖 재발급 정책");
    const viewAfter = Date.now() + resendInSec * 1000;
    await screenCode(page, read);
    const submitted = page.waitForResponse(r => r.url().endsWith("/api/inquiries/guest") && r.request().method() === "POST");
    await page.getByRole("button", { name: "Confirm and send", exact: true }).click();
    const result = await submitted; need(result.ok(), "API: 문의 접수 실패"); const { inquiryNo } = await result.json(); need(/^Q\d{8}-\d{6}$/.test(inquiryNo), "API: 접수 번호 형식 오류");
    await expect(page.getByRole("heading", { name: "We've received your question", exact: true })).toBeVisible(); await expect(page.getByText(inquiryNo, { exact: true })).toBeVisible();
    stage = "관리자 답변";
    const rows = await adminQuery<{ items: { inquiryId: number; inquiryNo: string }[] }>("GET", `/api/admin/inquiries?inquiryNo=${encodeURIComponent(inquiryNo)}`);
    const row = rows.items.find(i => i.inquiryNo === inquiryNo); need(row, "자료: 새 문의 없음");
    const detail = await adminQuery<{ rowVersion: number }>("GET", `/api/admin/inquiries/${row.inquiryId}`), answer = "C36-039 답변: 문의를 정상 접수했습니다.";
    await adminQuery("POST", `/api/admin/inquiries/${row.inquiryId}/answer`, { body: answer, askBack: false, correctedMessageId: null, rowVersion: detail.rowVersion });
    stage = "새 창 조회 문자 인증";
    const context = await browser.newContext({ baseURL });
    try {
      const check = await context.newPage(); await check.goto("/inquiry/check");
      await check.getByLabel("Inquiry number (required)", { exact: true }).fill(inquiryNo); await check.getByLabel("Mobile number (required)", { exact: true }).fill(mobile);
      // 같은 번호의 SUBMIT/VIEW도 재발급 제한을 공유한다. 정책을 낮추거나 거절을 무시하지 않는다.
      const remaining = viewAfter - Date.now();
      if (remaining > 0) await new Promise(r => setTimeout(r, remaining));
      const viewCode = await freshNotification("SMS", mobile), sent = check.waitForResponse(r => r.url().endsWith("/inquiries/guest/codes") && r.request().method() === "POST");
      await check.getByRole("button", { name: "Send a code", exact: true }).click(); need((await sent).ok(), "API: 조회 문자 발급 실패"); await screenCode(check, viewCode);
      await check.getByRole("button", { name: "Show my inquiry", exact: true }).click(); stage = "답변 재조회";
      await expect(check.getByText(answer, { exact: true })).toBeVisible();
      // GuestCheck.tsx: 문자 확인 한 번에 문의 하나만 연다. 새로 고치면 앞 사람의 문의가 남지 않고 다시 확인을 받는다.
      await check.reload(); await expect(check.getByLabel("Inquiry number (required)", { exact: true })).toBeVisible(); await expect(check.getByText(answer, { exact: true })).toHaveCount(0);
    } finally { await context.close(); }
  } catch { throw Error(`F084 실패: ${stage} (코드·본문 비기록)`); }
});

for (const [kind, label] of [["VIEW", "See my data"], ["CORRECTION", "Correct my data"], ["DELETION", "Delete my data"]] as const) {
test(`F084 개인정보 ${kind}: 화면 접수 → 처리 중 → 새 창 재인증·상태 조회`, async ({ page, browser, baseURL }) => {
  test.setTimeout(120_000); // 접수/조회 공통 휴대폰 재발급 간격을 서버 응답대로 지킨다.
  let stage = "문의 작성";
  try {
    const mobile = required(`C36_PRIVACY_${kind}_MOBILE`); need(/^01\d{8,9}$/.test(mobile), "자료: 전용 시험 휴대폰 필요");
    const phones = ["VIEW", "CORRECTION", "DELETION"].map(k => required(`C36_PRIVACY_${k}_MOBILE`));
    if (process.env.C36_GUEST_MOBILE) phones.push(process.env.C36_GUEST_MOBILE);
    need(phones.every(p => /^01\d{8,9}$/.test(p)) && new Set(phones.map(p => p.slice(-4))).size === phones.length, "자료: 가짜 SMS 전용 번호의 끝 네 자리는 서로 달라야 함");
    await page.goto("/privacy-request");
    await page.getByRole("radio", { name: label, exact: true }).check();
    await page.getByRole("radio", { name: "Myself", exact: true }).check();
    await page.getByLabel("Details (required)", { exact: true }).fill(`C36-042 ${kind} 개인정보 요구 접수 시험`);
    await page.getByLabel("Your name (required)", { exact: true }).fill("시험고객");
    await page.getByLabel("Mobile number (required)", { exact: true }).fill(mobile);
    await page.getByRole("checkbox", { name: /I agree to the collection of my name and mobile number/ }).check();
    const read = await freshNotification("SMS", mobile); stage = "접수 문자 인증";
    const sent = page.waitForResponse(r => r.url().endsWith("/inquiries/guest/codes") && r.request().method() === "POST");
    await page.getByRole("button", { name: "Continue", exact: true }).click(); const issued = await sent; need(issued.ok(), "API: 문자 발급 실패");
    const { resendInSec } = await issued.json();
    need(Number.isFinite(resendInSec) && resendInSec >= 0 && resendInSec <= 60, "환경: 지원 범위 밖 재발급 정책");
    const viewAfter = Date.now() + resendInSec * 1000;
    await screenCode(page, read);
    const submitted = page.waitForResponse(r => r.url().endsWith("/api/privacy-requests") && r.request().method() === "POST");
    await page.getByRole("button", { name: "Confirm and send", exact: true }).click();
    const result = await submitted; need(result.ok(), "API: 문의 접수 실패"); const { inquiryNo } = await result.json(); need(/^Q\d{8}-\d{6}$/.test(inquiryNo), "API: 접수 번호 형식 오류");
    await expect(page.getByRole("heading", { name: "We've received your request", exact: true })).toBeVisible(); await expect(page.getByText(inquiryNo, { exact: true })).toBeVisible();
    stage = "관리자 상태 변경";
    const rows = await adminQuery<{ items: { inquiryId: number; inquiryNo: string }[] }>("GET", `/api/admin/inquiries?inquiryNo=${encodeURIComponent(inquiryNo)}`);
    const row = rows.items.find(i => i.inquiryNo === inquiryNo); need(row, "자료: 새 개인정보 요구 없음");
    const detail = await adminQuery<{ rowVersion: number; status: string; legalRequest: { request: string } }>("GET", `/api/admin/inquiries/${row.inquiryId}`);
    need(detail.status === "RECEIVED" && detail.legalRequest?.request === kind, "API: 접수 상태·요구 종류 불일치");
    const changed = await adminQuery<{ status: string }>("POST", `/api/admin/inquiries/${row.inquiryId}/assign`, { adminUserId: null, rowVersion: detail.rowVersion });
    need(changed.status === "IN_PROGRESS", "API: 처리 중 변경 실패");
    stage = "새 창 조회 문자 인증";
    const context = await browser.newContext({ baseURL });
    try {
      const check = await context.newPage(); await check.goto("/inquiry/check");
      await check.getByLabel("Inquiry number (required)", { exact: true }).fill(inquiryNo); await check.getByLabel("Mobile number (required)", { exact: true }).fill(mobile);
      // 같은 번호의 SUBMIT/VIEW도 재발급 제한을 공유한다. 정책을 낮추거나 거절을 무시하지 않는다.
      const remaining = viewAfter - Date.now();
      if (remaining > 0) await new Promise(r => setTimeout(r, remaining));
      const viewCode = await freshNotification("SMS", mobile), sent = check.waitForResponse(r => r.url().endsWith("/inquiries/guest/codes") && r.request().method() === "POST");
      await check.getByRole("button", { name: "Send a code", exact: true }).click(); need((await sent).ok(), "API: 조회 문자 발급 실패"); await screenCode(check, viewCode);
      await check.getByRole("button", { name: "Show my inquiry", exact: true }).click(); stage = "개인정보 요구 상태 재조회";
      await expect(check.getByText("In progress", { exact: true })).toBeVisible(); await expect(check.getByText(label, { exact: true })).toBeVisible();
      // GuestCheck.tsx: 문자 확인 한 번에 문의 하나만 연다. 새로 고치면 앞 사람의 문의가 남지 않고 다시 확인을 받는다.
      await check.reload(); await expect(check.getByLabel("Inquiry number (required)", { exact: true })).toBeVisible(); await expect(check.getByText("In progress", { exact: true })).toHaveCount(0);
    } finally { await context.close(); }
  } catch { throw Error(`F084 실패: ${stage} (코드·본문 비기록)`); }
});
}
