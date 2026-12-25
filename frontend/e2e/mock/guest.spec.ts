import AxeBuilder from "@axe-core/playwright";
import { expect, test, type Page, type Route } from "@playwright/test";
import { CUSTOMER, json, memberSession } from "./lib";
import { inquiries, options } from "./inquiries.data";

// 비회원 문의(IM-1573 A)와 개인정보·권리 요청(IM-1574 A) 화면 (29번). 가짜 응답이라 통과해도 실제 연동이 된 것이 아니다.
test.skip(process.env.MOCK_GUEST !== "on", "MOCK_GUEST=on일 때만");

const NO = "Q20261225-104233";
type Log = { path: string; method: string; body: string }[];
type Reply = [number, object];
/** 서버로 간 모든 것을 적는다: 확인 전에 글이 새지 않는지 본다. fail이 답을 주면 그 답 */
async function guest(page: Page, o: { fail?: (path: string, n: number) => Reply | undefined; code?: object; inquiry?: object } = {}) {
  const log: Log = [];
  let codes = 0;
  // WebKit은 파일이 든 본문을 비워 보인다. 보내기 직전의 내용을 머리글로 받아 본다 (inquiries.spec.ts와 같음)
  await page.addInitScript(() => {
    const go = window.fetch;
    window.fetch = async (u, i) => {
      const f = i?.body instanceof FormData && ((i.body.get("inquiry") ?? i.body.get("message")) as Blob | null);
      if (!f) return go(u, i);
      const headers = new Headers(i!.headers);
      headers.set("x-test-body", encodeURIComponent(await f.text()));
      return go(u, { ...i, headers });
    };
  });
  await page.route("**/api/members/token/refresh", (r) => json(r, { code: "UNAUTHORIZED" }, 401));
  const answer = async (r: Route) => {
    const q = r.request(), path = new URL(q.url()).pathname.replace(/^\/api\//, "");
    const held = q.headers()["x-test-body"];
    if (path !== "inquiries/guest/options") log.push({ path, method: q.method(), body: held ? decodeURIComponent(held) : (q.postData() ?? "") });
    const bad = o.fail?.(path, log.filter((l) => l.path === path).length);
    if (bad) return json(r, bad[1], bad[0]);
    if (path.endsWith("/options")) return json(r, { ...options, agreementVersion: "2026-12-25" });
    if (path.endsWith("/codes")) return json(r, { codeId: `c${++codes}`, expiresInSec: 180, resendInSec: 60, ...o.code }, 202);
    if (path === "inquiries/guest") return json(r, { inquiryNo: NO }, 201);
    if (path === "privacy-requests") return json(r, { inquiryNo: NO, receivedAt: "2026-12-25T10:00:00", dueDate: "2027-01-04" }, 201);
    if (/\/access(\/recovery)?$/.test(path)) return r.fulfill({ status: 204 });
    if (path.endsWith("/version")) return json(r, { version: 1, status: "ANSWERED" });
    if (path.endsWith("current/identity")) return json(r, { ...o.inquiry, rights: { ...(o.inquiry as { rights: object }).rights, identityRequired: false } });
    if (path.includes("guest/current")) return json(r, o.inquiry ?? { ...inquiries.answered, inquiryNo: NO });
    return json(r, { code: "NOT_MOCKED" }, 404);
  };
  await page.route("**/api/inquiries/guest**", answer);
  await page.route("**/api/inquiries/guest/**", answer);
  await page.route("**/api/privacy-requests", answer);
  return log;
}
async function clean(page: Page) {
  expect((await new AxeBuilder({ page }).include("main").analyze()).violations.map((x) => `${x.id}: ${x.nodes[0].html}`)).toEqual([]);
  expect(await page.evaluate(() => document.documentElement.scrollWidth - innerWidth)).toBeLessThanOrEqual(0);
}
const alert = (page: Page, text: string) => page.getByRole("main").getByRole("alert").filter({ hasText: text });
async function write(page: Page) {
  await page.goto(`${CUSTOMER}/inquiry`);
  await page.getByRole("combobox", { name: /Topic/ }).click();
  await page.getByRole("option", { name: "Product details or size" }).click();
  await page.getByLabel("Title (required)").fill("Coat length");
  await page.getByLabel("Your question (required)").fill("SECRET-TEXT is it long?");
  await who(page);
}
async function who(page: Page) {
  await page.getByLabel("Your name (required)").fill("김서연");
  await page.getByLabel("Mobile number (required)").fill("010-9000-5678");
  await page.getByRole("checkbox", { name: /I agree/ }).check();
}
const code = async (page: Page, button: string, v = "123456") => {
  await page.getByLabel("6-digit code").fill(v);
  await page.getByRole("button", { name: button }).click();
};

test("[가짜 응답] 비회원 문의: 확인 전에는 번호만 가고, 확인한 뒤 한 번에 보낸다", async ({ page }) => {
  const log = await guest(page);
  await page.goto(`${CUSTOMER}/inquiry`);
  await page.getByRole("button", { name: "Continue" }).click();
  await expect(page.getByRole("combobox", { name: /Topic/ })).toBeFocused();
  await expect(alert(page, "Please agree")).toBeVisible();
  expect(log).toEqual([]);
  await clean(page);
  await write(page);
  await page.getByRole("button", { name: "Continue" }).click();
  await expect(page.getByRole("heading", { name: "Enter the 6-digit code" })).toBeFocused();
  expect(log.map((l) => [l.path, JSON.parse(l.body)])).toEqual([["inquiries/guest/codes", { purpose: "SUBMIT", mobile: "01090005678" }]]); // 이름과 글이 없다
  expect(await page.evaluate(() => JSON.stringify({ ...localStorage, ...sessionStorage }))).not.toContain("SECRET-TEXT"); // 브라우저에도 남기지 않는다
  await expect(page.getByText("We sent it to 010-****-5678.")).toBeVisible();
  await clean(page);
  await page.getByRole("button", { name: "Change number" }).click();
  await expect(page.getByLabel("Your question (required)")).toHaveValue("SECRET-TEXT is it long?");
  await page.getByRole("button", { name: "Continue" }).click();
  await code(page, "Confirm and send");
  await expect(page.getByRole("heading", { name: "We've received your question" })).toBeFocused();
  await expect(page.getByText(NO)).toBeVisible();
  expect(JSON.parse(log.at(-1)!.body)).toEqual({ type: "PRODUCT_INFO", title: "Coat length", body: "SECRET-TEXT is it long?", name: "김서연", mobile: "01090005678", agreementVersion: "2026-12-25", codeId: "c2", code: "123456" });
  await clean(page);
});

test("[가짜 응답] 인증번호: 틀림, 만료, 다시 보내기 기다림, 잠김", async ({ page }) => {
  await page.clock.install();
  await guest(page, { fail: (p, n) => (p === "inquiries/guest" ? (n === 1 ? [400, { code: "CODE_INVALID" }] : [423, { code: "GUEST_CODE_LOCKED" }]) : undefined), code: { expiresInSec: 90, resendInSec: 60 } });
  await write(page);
  await page.getByRole("button", { name: "Continue" }).click();
  await code(page, "Confirm and send", "111111");
  await expect(alert(page, "That code isn't right.")).toBeVisible();
  const again = page.getByRole("button", { name: /^Send a new code/ });
  await expect(again).toBeDisabled();
  await page.clock.runFor(61_000);
  await expect(again).toBeEnabled();
  await expect(page.getByText("This code expires in less than 30 seconds.")).toHaveCount(1);
  await page.clock.runFor(31_000);
  await expect(page.getByRole("timer")).toHaveText("This code has expired. Send a new one.");
  await expect(page.getByRole("button", { name: "Confirm and send" })).toBeDisabled();
  await again.click();
  await expect(page.getByRole("timer")).toContainText("Expires in 1:");
  await code(page, "Confirm and send");
  await expect(alert(page, "Too many tries.").getByRole("link", { name: "Contact Us" })).toBeVisible();
});

test("[가짜 응답] 문의 다시 보기: 맞는 문의가 없어도 같은 말, 열면 그 한 건만, 나가면 끝낸다", async ({ page }) => {
  const log = await guest(page, { fail: (p, n) => (p.endsWith("/access") && n === 1 ? [400, { code: "CODE_INVALID" }] : undefined) });
  await page.goto(`${CUSTOMER}/inquiry/check`);
  await page.getByRole("button", { name: "Send a code" }).click();
  await expect(page.getByLabel("Inquiry number (required)")).toBeFocused();
  await page.getByLabel("Inquiry number (required)").fill(NO.toLowerCase());
  await page.getByLabel("Mobile number (required)").fill("01090005678");
  await clean(page);
  await page.getByRole("button", { name: "Send a code" }).click();
  await expect(page.getByText("If the number and the inquiry match, you'll get a code.")).toBeVisible();
  expect(page.url()).not.toMatch(/Q2026|0109/); // 번호를 주소에 적지 않는다
  await code(page, "Show my inquiry", "000000");
  await expect(alert(page, "That code isn't right.")).toBeVisible();
  await code(page, "Show my inquiry");
  await expect(page.getByRole("list", { name: "Messages" })).toBeVisible();
  await expect(page.getByRole("link", { name: "Back" })).toHaveCount(0); // 목록은 없다
  await clean(page);
  await page.getByRole("button", { name: "Done" }).click();
  await expect(page.getByLabel("Inquiry number (required)")).toHaveValue("");
  expect(log.at(-1)).toMatchObject({ path: "inquiries/guest/access", method: "DELETE" });
});

test("[가짜 응답] 다시 보기의 권한이 끝나면 쓰던 답을 지키고 다시 확인한다", async ({ page }) => {
  let ended = true;
  await guest(page, { fail: (p) => (ended && p.endsWith("/messages") ? [401, { code: "GUEST_ACCESS_EXPIRED" }] : undefined) });
  await page.goto(`${CUSTOMER}/inquiry/check`);
  await page.getByLabel("Inquiry number (required)").fill(NO);
  await page.getByLabel("Mobile number (required)").fill("01090005678");
  await page.getByRole("button", { name: "Send a code" }).click();
  await code(page, "Show my inquiry");
  const box = page.getByRole("textbox", { name: "Your reply" });
  await box.fill("One more thing");
  await page.getByRole("button", { name: "Send reply" }).click();
  await expect(alert(page, "Please confirm your number again.")).toBeVisible();
  await expect(box).toHaveValue("One more thing");
  ended = false;
  await page.getByRole("button", { name: "Send a code" }).click();
  await code(page, "Show my inquiry");
  await expect(alert(page, "Please confirm your number again.")).toHaveCount(0);
  await expect(box).toHaveValue("One more thing");
  await page.getByRole("button", { name: "Send reply" }).click();
  await expect(page.getByText("Your reply was sent.")).toBeVisible();
});

test("[가짜 응답] 잠겨도 주인은 본인인증으로 바로 연다", async ({ page }) => {
  const log = await guest(page, { fail: (p, n) => (p.endsWith("/access") ? [423, { code: "GUEST_CODE_LOCKED" }] : p.endsWith("/recovery") && n === 1 ? [400, { code: "RECOVERY_MISMATCH" }] : undefined) });
  await page.route("**/api/members/identity-verifications", (r) => json(r, { transactionNo: "T1" }));
  await page.route("**/api/members/identity-verifications/**", (r) => r.fulfill({ status: 204 }));
  await page.goto(`${CUSTOMER}/inquiry/check`);
  await page.getByLabel("Inquiry number (required)").fill(NO);
  await page.getByLabel("Mobile number (required)").fill("01090005678");
  await page.getByRole("button", { name: "Send a code" }).click();
  await expect(page.getByRole("button", { name: "Verify your identity" })).toHaveCount(0); // 잠긴 때만 보인다
  await code(page, "Show my inquiry");
  await expect(alert(page, "Too many tries.")).toBeVisible();
  await clean(page);
  const verify = async () => {
    await page.getByRole("button", { name: "Verify your identity" }).click();
    await page.getByRole("dialog").getByRole("button", { name: "Complete verification" }).click();
  };
  await verify();
  await expect(alert(page, "The details don't match.")).toBeVisible();
  await verify();
  await expect(page.getByRole("list", { name: "Messages" })).toBeVisible();
  expect(JSON.parse(log.filter((l) => l.path.endsWith("/recovery"))[0].body)).toEqual({ inquiryNo: NO });
});

const pick = (page: Page, name: string) => page.getByRole("radio", { name, exact: true }).check();

test("[가짜 응답] 권리 요청(비회원): 여섯 가지, 대리인이면 이름, 답할 날짜는 서버의 것", async ({ page }) => {
  const log = await guest(page);
  await page.goto(`${CUSTOMER}/privacy-request`);
  await expect(page.getByRole("group", { name: /What would you like to do/ }).getByRole("radio")).toHaveCount(6);
  await pick(page, "Withdraw my consent");
  await pick(page, "Delete my data");
  await pick(page, "My child or ward");
  await page.getByLabel("Details (required)").fill("Please delete my son's data.");
  await who(page);
  await page.getByRole("button", { name: "Continue" }).click();
  await expect(page.getByLabel("Their name (required)")).toBeFocused();
  await page.getByLabel("Their name (required)").fill("김민준");
  await expect(page.getByText("We'll call you to confirm that you can act for them.")).toBeVisible();
  await expect(page.locator('main input[type="file"]')).toHaveCount(0); // 서류를 받지 않는다
  await clean(page);
  await page.getByRole("button", { name: "Continue" }).click();
  expect(log).toHaveLength(1);
  expect(log[0].body).not.toContain("son");
  await code(page, "Confirm and send");
  await expect(page.getByRole("heading", { name: "We've received your request" })).toBeFocused();
  await expect(page.getByText("Jan 4, 2027")).toBeVisible();
  await expect(page.getByText("We may contact you to confirm more before we act on it.")).toBeVisible();
  expect(JSON.parse(log.at(-1)!.body)).toMatchObject({ request: "DELETION", requester: "LEGAL_REPRESENTATIVE", subjectName: "김민준", code: "123456" });
  await clean(page);
});

test("[가짜 응답] 권리 요청(회원): 번호를 다시 묻지 않고, 권리침해 신고는 주소가 필요하다", async ({ page }) => {
  const log = await guest(page);
  await memberSession(page);
  await page.goto(`${CUSTOMER}/privacy-request`);
  await expect(page.getByText("We'll use the name and mobile number in your account.")).toBeVisible();
  await expect(page.getByLabel("Mobile number (required)")).toHaveCount(0);
  await pick(page, "Report a rights violation");
  await pick(page, "Myself");
  await page.getByLabel("Details (required)").fill("My photo was used.");
  await page.getByRole("button", { name: "Send request" }).click();
  await expect(page.getByLabel("Link to the page (required)")).toBeFocused();
  await page.getByLabel("Link to the page (required)").fill("https://shop.example/products/MOCK001");
  await page.getByRole("button", { name: "Send request" }).click();
  await expect(page.getByRole("link", { name: "See the progress in My Inquiries" })).toHaveAttribute("href", `/account/inquiries/${NO}`);
  expect(JSON.parse(log.at(-1)!.body)).toEqual({ request: "RIGHTS_INFRINGEMENT", requester: "SELF", body: "My photo was used.", pageUrl: "https://shop.example/products/MOCK001" });
});

test("[가짜 응답] 권리 요청의 진행: 기한, 결과, 까닭", async ({ page }) => {
  await guest(page, { inquiry: { ...inquiries.answered, inquiryNo: NO, type: "PRIVACY_REQUEST", rights: { request: "VIEW", dueDate: "2027-01-04", result: "PARTIALLY_LIMITED", resultReason: "One file includes another person's data.", resultAt: "2026-12-30T10:00:00" } } });
  await page.goto(`${CUSTOMER}/inquiry/check`);
  await page.getByLabel("Inquiry number (required)").fill(NO);
  await page.getByLabel("Mobile number (required)").fill("01090005678");
  await page.getByRole("button", { name: "Send a code" }).click();
  await code(page, "Show my inquiry");
  const main = page.getByRole("main");
  for (const t of ["See my data", "Jan 4, 2027", "Partly accepted · Dec 30, 2026", "One file includes another person's data."]) await expect(main.getByText(t)).toBeVisible();
  await clean(page);
});

test("[가짜 응답] 비회원이 자기 정보를 요구했으면 본인인증을 한 번 더 받는다", async ({ page }) => {
  const log = await guest(page, { inquiry: { ...inquiries.answered, inquiryNo: NO, type: "PRIVACY_REQUEST", rights: { request: "DELETION", dueDate: "2027-01-04", result: null, resultReason: null, resultAt: null, identityRequired: true } }, fail: (p, n) => (p.endsWith("/identity") && n === 1 ? [400, { code: "RECOVERY_MISMATCH" }] : undefined) });
  const purposes: string[] = [];
  await page.route("**/api/members/identity-verifications", (r) => (purposes.push(r.request().postDataJSON().purpose), json(r, { transactionNo: "T1" })));
  await page.route("**/api/members/identity-verifications/**", (r) => r.fulfill({ status: 204 }));
  await page.goto(`${CUSTOMER}/inquiry/check`);
  await page.getByLabel("Inquiry number (required)").fill(NO);
  await page.getByLabel("Mobile number (required)").fill("01090005678");
  await page.getByRole("button", { name: "Send a code" }).click();
  await code(page, "Show my inquiry");
  const ask = page.getByText("We need to verify your identity before we can act on this request.");
  await expect(ask).toBeVisible();
  await clean(page);
  for (const wrong of [true, false]) {
    await page.getByRole("button", { name: "Verify your identity" }).click();
    await page.getByRole("dialog").getByRole("button", { name: "Complete verification" }).click();
    if (wrong) await expect(alert(page, "The details don't match.")).toBeVisible();
  }
  await expect(ask).toHaveCount(0);
  expect(purposes).toEqual(["PRIVACY_REQUEST", "PRIVACY_REQUEST"]);
  expect(log.filter((l) => l.path.endsWith("/identity"))).toHaveLength(2);
});

// 화면 사진. 시험이 아니다. SHOTS=<폴더>일 때만
test("화면 사진", async ({ page }, info) => {
  const dir = process.env.SHOTS;
  test.skip(!dir || !info.project.name.startsWith("chromium"));
  await guest(page);
  const shot = async (name: string) => (await page.evaluate(() => scrollTo(0, 0)), await page.screenshot({ path: `${dir}/29_가짜자료_${name}_${info.project.name}.jpg`, type: "jpeg", quality: 75, fullPage: true, animations: "disabled" }));
  await write(page);
  await page.getByLabel("Your question (required)").fill("I'm 165 cm tall. Would the camel coat be too long for me?");
  await shot("비회원문의");
  await page.getByRole("button", { name: "Continue" }).click();
  await expect(page.getByLabel("6-digit code")).toBeVisible();
  await shot("비회원문의_번호확인");
  await page.goto(`${CUSTOMER}/privacy-request`);
  await pick(page, "Delete my data");
  await pick(page, "My child or ward");
  await shot("권리요청");
});
