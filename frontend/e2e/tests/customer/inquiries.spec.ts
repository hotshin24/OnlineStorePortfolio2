import type { Page } from "@playwright/test";
import { Admin } from "../../lib/admin";
import { expect, test } from "../../lib/fixtures";
import { buyableSku, newMember } from "../../lib/member";

// 고객센터 (29번, IM-1360~1362 A): 실제 서버와 DB. 문의 → 상담원의 답이 저절로 보임 → 이어 묻기 → 남의 문의는 404, 상품 Q&A.
// 돌리기: npx playwright test tests/customer/inquiries.spec.ts (이 파일을 고르면 화면이 켜진다)
test.skip(process.env.NEXT_PUBLIC_INQUIRY !== "on", "고객센터 스위치가 꺼져 있음");
test.describe.configure({ timeout: 180_000 });

const REASON = { "X-Access-Reason": "CUSTOMER_INQUIRY" };
type Row = { inquiryId: number; inquiryNo: string };
type Detail = { rowVersion: number };

async function ask(page: Page, title: string, body: string): Promise<string> {
  await page.goto("/account/inquiries/new");
  await page.getByRole("combobox", { name: /Topic/ }).click();
  await page.getByRole("option", { name: "Something else" }).click();
  await page.getByLabel("Title (required)").fill(title);
  await page.getByLabel("Your question (required)").fill(body);
  await page.getByRole("button", { name: "Send" }).click();
  await expect(page).toHaveURL(/\/account\/inquiries\/Q[^/?]+\?sent=1$/);
  return decodeURIComponent(page.url().split("/inquiries/")[1].split("?")[0]);
}

test("문의 → 새로 고치지 않아도 답이 보임 → 이어 묻기, 다른 회원은 볼 수 없다", async ({ page, browser }) => {
  await newMember(page.request);
  const no = await ask(page, "Sleeve length", "Is it <b>long</b> enough?\nThanks");
  const thread = page.getByRole("list", { name: "Messages" });
  await expect(thread).toContainText("Is it <b>long</b> enough?");

  const admin = await Admin.open();
  const { items } = await admin.call<{ items: Row[] }>("GET", `/api/admin/inquiries?inquiryNo=${no}`, undefined, REASON);
  const path = `/api/admin/inquiries/${items[0].inquiryId}`;
  const answer = async (body: string) => admin.call("POST", `${path}/answer`, { body, askBack: true, rowVersion: (await admin.call<Detail>("GET", path, undefined, REASON)).rowVersion }, REASON);
  await answer("How tall are you?");
  await expect(thread).toContainText("How tall are you?", { timeout: 20_000 }); // 5초마다 확인
  await page.getByRole("textbox", { name: "Your reply" }).fill("165 cm");
  await page.getByRole("button", { name: "Send reply" }).click();
  await expect(page.getByText("Your reply was sent.")).toBeVisible();
  await expect(thread).toContainText("165 cm");
  await page.goto("/account/inquiries");
  await expect(page.getByRole("link", { name: /Sleeve length/ })).toBeVisible();

  const other = await (await browser.newContext({ baseURL: new URL(page.url()).origin })).newPage();
  await newMember(other.request);
  await other.goto(`/account/inquiries/${no}`);
  await expect(other.getByText("We couldn't find this inquiry.")).toBeVisible();
  await expect(other.getByText("Sleeve length")).toHaveCount(0);
  await other.context().close();
  await admin.close();
});

test("상품 질문: 비밀글은 다른 사람에게 내용이 보이지 않고, 쓴 사람은 내 문의에서 본다", async ({ page, browser }) => {
  await newMember(page.request);
  const { styleNo } = await buyableSku(page.request);
  const text = `secret question ${Date.now()}`;
  await page.goto(`/products/${styleNo}`);
  await page.getByRole("region", { name: /^Questions/ }).getByRole("button", { name: /Ask/ }).click();
  const d = page.getByRole("dialog", { name: "Ask about this item" });
  await d.getByRole("group", { name: "About (required)" }).getByRole("radio", { name: "Care" }).check();
  await d.getByLabel("Your question (required)").fill(text);
  await d.getByRole("checkbox").check();
  await d.getByRole("button", { name: "Submit" }).click();
  await expect(d).toBeHidden();
  const guest = await (await browser.newContext({ baseURL: new URL(page.url()).origin })).newPage();
  const list = guest.waitForResponse((r) => r.url().includes("/questions"));
  await guest.goto(`/products/${styleNo}`);
  expect(await (await list).text()).not.toContain(text); // 화면뿐 아니라 응답에도 없다
  await guest.context().close();
  await page.goto("/account/inquiries?tab=products");
  await expect(page.getByText(text)).toBeVisible();
});
