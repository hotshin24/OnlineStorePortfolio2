import { Admin } from "../../lib/admin";
import { expect, test, choose, dialog } from "../../lib/adminFixtures";
import { H } from "../../lib/member";
import { BACKEND, SECOND_STATE } from "../../lib/env";
import { seedAccessReason } from "../../lib/accessReason.mjs";
import type { Page } from "@playwright/test";

// 고객센터 화면을 실제 서버에 이은 시험 (22번, 서버 18번): 고객의 문의 → 답변 → 내부 메모는 고객에게 가지 않음 → 새 글이 온 사이의 답변 → 끝내기.
const shot = (page: Page, name: string) => page.screenshot({ path: test.info().outputPath(`shot-${name}.png`), fullPage: true });
const press = (page: Page, name: string) => page.getByRole("button", { name, exact: true }).click();

test("문의 한 건의 길: 답변과 되묻기는 고객에게, 내부 메모는 관리자에게만", async ({ page, shop, admin }) => {
  test.setTimeout(180_000);
  const c = shop.customer, auth = { ...H, Authorization: `Bearer ${shop.member.token}` };
  const part = (name: string, v: object) => ({ [name]: { name: "x.json", mimeType: "application/json", buffer: Buffer.from(JSON.stringify(v)) } });
  const title = `문의 ${Math.random().toString(36).slice(2, 8)}`;
  const made = await c.post("/api/members/me/inquiries", { headers: { ...auth, "Idempotency-Key": crypto.randomUUID() }, multipart: part("inquiry", { type: "ACCOUNT", title, body: "로그인이 안 됩니다.\n<b>도와주세요</b>" }) });
  expect(made.status(), await made.text()).toBe(201);
  const no = (await made.json()).inquiryNo as string;
  const mine = async () => (await c.get(`/api/members/me/inquiries/${no}`, { headers: auth })).text();

  await page.goto("/inquiries");
  await page.getByRole("textbox", { name: "문의 번호" }).fill(no);
  await press(page, "검색");
  await shot(page, "문의-목록");
  await page.getByRole("link", { name: new RegExp(no) }).or(page.getByRole("link", { name: title })).first().click();
  await expect(page.getByText("<b>도와주세요</b>")).toBeVisible();
  const box = page.getByRole("form", { name: "답변 쓰기" });
  await box.getByRole("radio", { name: /내부 메모/ }).check();
  await box.getByRole("textbox").fill("MEMO-ONLY 확인 중");
  await box.getByRole("button", { name: /메모/ }).click();
  await expect(page.getByText("MEMO-ONLY 확인 중").first()).toBeVisible();
  expect(await mine()).not.toContain("MEMO-ONLY");

  // 답을 쓰는 사이 고객이 새 글을 보냄: 그 글을 보기 전에는 답이 나가지 않는다
  await box.getByRole("radio", { name: "답변", exact: true }).check();
  await page.getByRole("textbox", { name: "고객에게 보낼 글" }).fill("비밀번호를 다시 정해 주세요.");
  const more = await c.post(`/api/members/me/inquiries/${no}/messages`, { headers: { ...auth, "Idempotency-Key": crypto.randomUUID() }, multipart: part("message", { body: "아, 이제 됩니다." }) });
  expect(more.status(), await more.text()).toBe(201);
  await box.getByRole("button", { name: /보내기/ }).click();
  await expect(page.getByText("아, 이제 됩니다.")).toBeVisible();
  expect(await mine()).not.toContain("비밀번호를 다시 정해 주세요.");
  await expect(page.getByRole("textbox", { name: "고객에게 보낼 글" })).toHaveValue("비밀번호를 다시 정해 주세요.");
  await shot(page, "문의-새글");
  await page.getByRole("button", { name: "확인했습니다", exact: true }).click();
  await box.getByRole("button", { name: /보내기/ }).click();
  await expect.poll(mine).toContain("비밀번호를 다시 정해 주세요.");
  await expect(page.getByText("답변을 보냈습니다.")).toBeVisible();   // 서버에 저장된 뒤에도 화면이 답을 받아야 다음 처리가 새 판으로 간다
  await shot(page, "문의-상세");
  await press(page, "문의 끝내기");
  const d = dialog(page, /문의 끝내기/);
  await choose(d.getByRole("combobox"), { index: 1 });
  await d.getByRole("button", { name: "끝내기", exact: true }).click();
  await expect(d).toHaveCount(0);
  await expect.poll(mine).toContain("CLOSED");

  // 문의 권한이 없는 관리자(데모의 이정민)는 화면을 거치지 않아도 막힌다. 김하늘은 고객 응대 역할도 있어 쓸 수 없다
  const other = await Admin.as("plan.lee");
  // 근거: 36번 인계 C36-001 — plan.lee는 최고 관리자가 아니며 CLM_INQUIRY:READ 권한이 없어야 한다.
  const me = await other.call<{ loginId: string; superAdmin: boolean; permissions: string[] }>("GET", "/api/admin/me");
  expect(me.loginId).toBe("plan.lee");
  expect(me.superAdmin).toBe(false);
  expect(me.permissions).not.toContain("CLM_INQUIRY:READ");
  await expect(other.call("GET", "/api/admin/inquiries", undefined, { "X-Access-Reason": "CUSTOMER_INQUIRY" })).rejects.toThrow(/: 403/);
  await other.close();
  await expect(admin.call("GET", "/api/admin/inquiries")).rejects.toThrow(/ACCESS_REASON_REQUIRED/);
});

test("자주 묻는 질문: 저장하면 고객에게 보이고, 끄면 사라지고, 지울 수 있다", async ({ page, shop }) => {
  const q = `질문 ${Math.random().toString(36).slice(2, 8)}`;
  const faqs = async () => (await shop.customer.get("/api/faqs", { headers: H })).text();
  await page.goto("/faqs");
  await press(page, "새 질문");
  await page.getByRole("combobox", { name: /^분류/ }).click();
  await page.getByRole("option").nth(1).click();
  await page.getByRole("textbox", { name: /^질문/ }).fill(q);
  await page.getByRole("textbox", { name: /^답변/ }).fill("답입니다.");
  await press(page, "저장");
  await expect(page.getByText(/^저장했습니다/)).toBeVisible();
  expect(await faqs()).toContain(q);
  await page.getByRole("checkbox", { name: "고객에게 보임" }).uncheck();
  await press(page, "저장");
  await expect.poll(faqs).not.toContain(q);
  await shot(page, "자주묻는질문");
  await press(page, "삭제");
  await dialog(page, "질문 삭제").getByRole("button", { name: "삭제", exact: true }).click();
  await expect(page.getByText("질문을 지웠습니다.")).toBeVisible();
});

test("상품 Q&A: 두 사람이 함께 답을 쓰면 뒤에 쓴 사람은 앞의 답을 보고 확인해야 저장되고, 비밀글과 숨긴 글은 다른 고객에게 가지 않는다", async ({ page, browser, shop, baseURL }) => {
  test.setTimeout(150_000);
  const c = shop.customer, auth = { ...H, Authorization: `Bearer ${shop.member.token}` }, mark = `QNA${Math.random().toString(36).slice(2, 8)}`;
  const { styleNo } = (await (await c.get("/api/products?size=1", { headers: H })).json()).items[0];
  const ask = async (text: string, secret: boolean) => {
    const r = await c.post(`/api/members/products/${styleNo}/questions`, { headers: auth, data: { type: "SIZE", body: text, secret, skuId: null, rowVersion: null } });
    expect(r.status(), await r.text()).toBe(201);
    return (await r.json()).questionId as number;
  };
  // 로그인하지 않은 고객이 보는 목록. 회원의 쿠키가 섞이지 않게 새 접속으로 읽는다
  const guest = await browser.newContext({ baseURL, storageState: { cookies: [], origins: [] } });
  const shown = async () => { const r = await guest.request.get(`/api/products/${styleNo}/questions`, { headers: H }); expect(r.status()).toBe(200); return r.text(); };
  const open = await ask(`${mark} 어깨가 넓은 편인가요?`, false);
  await ask(`${mark}-SECRET 제 키는 비밀입니다`, true);
  expect(await shown()).toContain(`${mark} 어깨`);
  expect(await shown()).not.toContain(`${mark}-SECRET`);

  // 근거: adm_content.py AD-12 A·AD-40 B — 별도 최고 관리자와 유효한 열람 사유로 동시 답변한다.
  const other = await browser.newContext({ storageState: SECOND_STATE, baseURL });
  const md = await other.newPage(), url = `/product-questions?state=ALL&id=${open}`;
  const me = await md.request.get(`${BACKEND}/api/admin/me`);
  expect(me.ok()).toBe(true);
  await seedAccessReason(md, (await me.json()).adminUserId, "CUSTOMER_INQUIRY");
  await page.goto(url);
  await md.goto(url);
  const answer = (p: Page) => p.getByRole("textbox", { name: "답변", exact: true }), save = (p: Page) => p.getByRole("button", { name: "답변 저장", exact: true });
  await answer(page).fill(`${mark} 먼저 쓴 답`);
  await answer(md).fill(`${mark} 나중에 쓴 답`);
  await save(page).click();
  await expect(page.getByText("답변을 저장했습니다.")).toBeVisible();
  await save(md).click();
  await expect(md.getByText("그사이 이 질문이 바뀌었습니다.", { exact: false })).toBeVisible();
  await expect(md.getByText(`${mark} 먼저 쓴 답`)).toBeVisible();
  await expect(save(md)).toBeDisabled();
  expect(await shown()).toContain(`${mark} 먼저 쓴 답`);   // 확인하기 전에는 덮어쓰지 않는다
  await md.getByRole("button", { name: /^확인했고/ }).click();
  await save(md).click();
  await expect(md.getByText("답변을 저장했습니다.")).toBeVisible();
  expect(await shown()).toContain(`${mark} 나중에 쓴 답`);
  await other.close();

  await page.reload();
  await press(page, "숨기기");
  const d = dialog(page, "질문 숨기기");
  await choose(d.getByRole("combobox"), "ABUSIVE");
  await d.getByRole("button", { name: "숨기기", exact: true }).click();
  await expect(page.getByText("질문을 숨겼습니다.")).toBeVisible();
  expect(await shown()).not.toContain(mark);
  await shot(page, "상품질문");
  await guest.close();
});
