import { choose, dialog, expect, test } from "../../lib/adminFixtures";
import { Admin } from "../../lib/admin";
import { H, newMember } from "../../lib/member";
import type { Page } from "@playwright/test";

// 상품평 관리 화면을 실제 서버에 이은 시험 (22번, 서버 18번). 상품평과 답글 서버가 있는 판(next 21시 판부터)에서 돈다.
const shot = (page: Page, name: string) => page.screenshot({ path: test.info().outputPath(`shot-${name}.png`), fullPage: true });
const WHY = { "X-Access-Reason": "ORDER_DELIVERY" };

test("상품평: 신고를 인정해 숨김 → 고객의 이의 → 숨긴 사람은 심사하지 못함, 답글은 고객에게 보임", async ({ page, shop, admin }) => {
  test.setTimeout(300_000);
  const { customer, member } = shop, auth = { ...H, Authorization: `Bearer ${member.token}` };
  const mark = `E2E${Math.random().toString(36).slice(2, 9)}`, body = `${mark} 두께가 적당하고 어깨가 편해요. 매일 입고 있습니다.`;
  const orderNo = await shop.order();
  await admin.ship(orderNo);
  await admin.deliver(orderNo);
  const order = await admin.call<{ items: { ORDER_ITEM_SN: number }[] }>("GET", `/api/admin/orders/${orderNo}`, undefined, WHY);
  const itemNo = `${orderNo}-${String(order.items[0].ORDER_ITEM_SN).padStart(2, "0")}`;
  const write = (sizeFeedback: string | null) => customer.post(`/api/members/orders/${orderNo}/items/${itemNo}/review`, { headers: auth, multipart: { review: { name: "review.json", mimeType: "application/json", buffer: Buffer.from(JSON.stringify({ rating: 4, sizeFeedback, detailRatings: {}, body })) } } });
  let made = await write("TRUE_TO_SIZE");
  if (made.status() === 400) made = await write(null);   // 사이즈가 없는 상품
  expect(made.status(), await made.text()).toBe(201);
  const reviewId = Number((await made.json()).reviewId);
  const styleNo = (await admin.call<{ product: { styleNo: string } }>("GET", `/api/admin/reviews/${reviewId}`, undefined, WHY)).product.styleNo;
  const shown = async () => { const r = await customer.get(`/api/products/${styleNo}/reviews?size=20`, { headers: H }); expect(r.status()).toBe(200); return r.text(); };
  expect(await shown()).toContain(mark);

  // 답글: 쓰면 고객에게 보인다
  await page.goto(`/reviews/${reviewId}`);
  await page.getByRole("button", { name: "답글 쓰기" }).click();
  const reply = dialog(page, "답글 쓰기");
  await reply.getByRole("textbox", { name: /^답글/ }).fill(`Thank you ${mark}`);
  await reply.getByRole("button", { name: "답글 달기" }).click();
  await expect(page.getByText("답글을 달았습니다.")).toBeVisible();
  expect(await shown()).toContain(`Thank you ${mark}`);
  await shot(page, "답글");

  // 다른 회원의 신고 → 화면에서 인정 → 고객 목록에서 사라짐
  const other = await newMember(customer);
  const rep = await customer.post(`/api/members/reviews/${reviewId}/reports`, { headers: { ...H, Authorization: `Bearer ${other.token}` }, data: { target: "BODY", mediaId: null, reason: "ADVERTISEMENT", detail: null } });
  expect(rep.ok(), await rep.text()).toBe(true);
  await page.goto("/reviews/reports");
  await page.getByRole("link", { name: String(reviewId), exact: true }).click();
  await page.getByRole("button", { name: "신고 처리", exact: true }).click();
  const d = dialog(page, "신고 처리");
  await d.getByRole("radio", { name: "인정 (상품평 숨김)" }).check();
  await choose(d.getByRole("combobox"), "ADVERTISEMENT");
  await d.getByRole("button", { name: "처리", exact: true }).click();
  await expect(page.getByText(/신고를 인정했습니다/)).toBeVisible();
  expect(await shown()).not.toContain(mark);
  await shot(page, "숨김");

  // 이의: 숨긴 관리자는 화면에서도 서버에서도 심사하지 못한다 (AD-56 A의 조건)
  const obj = await customer.post(`/api/members/me/reviews/${reviewId}/objection`, { headers: auth, data: { mediaId: null, content: "광고가 아닙니다. 직접 사서 입었습니다." } });
  expect(obj.ok(), await obj.text()).toBe(true);
  await page.goto("/reviews/objections");
  await page.getByRole("link", { name: String(reviewId), exact: true }).click();
  await expect(page.getByRole("button", { name: "이의 처리" })).toBeDisabled();
  const now = await admin.call<{ rowVersion: number; moderations: { moderationId: number; rowVersion: number }[] }>("GET", `/api/admin/reviews/${reviewId}`, undefined, WHY);
  const judge = { resultReason: "시험", moderationId: now.moderations.at(-1)!.moderationId, moderationRowVersion: now.moderations.at(-1)!.rowVersion, seenReportIds: [], rowVersion: now.rowVersion };
  await expect(admin.call("POST", `/api/admin/reviews/${reviewId}/objection/accept`, judge, WHY)).rejects.toThrow(/: 4\d\d/);
  await shot(page, "이의");

  // 상품평 권한이 없는 관리자(데모의 이정민)는 화면을 거치지 않아도 막힌다
  const none = await Admin.as("plan.lee");
  // 근거: 36번 인계 C36-001 — plan.lee는 최고 관리자가 아니며 PRM_REVIEW:APPROVE 권한이 없어야 한다.
  const me = await none.call<{ loginId: string; superAdmin: boolean; permissions: string[] }>("GET", "/api/admin/me");
  expect(me.loginId).toBe("plan.lee");
  expect(me.superAdmin).toBe(false);
  expect(me.permissions).not.toContain("PRM_REVIEW:APPROVE");
  await expect(none.call("POST", `/api/admin/reviews/${reviewId}/objection/accept`, judge, WHY)).rejects.toThrow(/: 403/);
  await none.close();
});
