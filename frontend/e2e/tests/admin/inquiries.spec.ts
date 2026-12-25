import { request } from "@playwright/test";
import { Admin, adminLogin } from "../../lib/admin";
import { expect, test, choose, dialog } from "../../lib/adminFixtures";
import { ADMIN_PASSWORD } from "../../lib/env";
import { H } from "../../lib/member";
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
  await shot(page, "문의-상세");
  await press(page, "문의 끝내기");
  const d = dialog(page, /문의 끝내기/);
  await choose(d.getByRole("combobox"), { index: 1 });
  await d.getByRole("button", { name: "끝내기", exact: true }).click();
  await expect(d).toHaveCount(0);
  await expect.poll(mine).toContain("CLOSED");

  // 문의 권한이 없는 관리자(데모의 이정민)는 화면을 거치지 않아도 막힌다. 김하늘은 고객 응대 역할도 있어 쓸 수 없다
  const ctx = await request.newContext();
  await adminLogin(ctx, "plan.lee", ADMIN_PASSWORD);
  const state = test.info().outputPath("other.json");
  await ctx.storageState({ path: state });
  await ctx.dispose();
  const other = await Admin.open(state);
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
