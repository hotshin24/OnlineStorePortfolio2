import { choose, dialog, expect, test } from "../../lib/adminFixtures";
import type { Page } from "@playwright/test";

// 회수 화면을 실제 서버에 이은 시험 (22번, 서버 16번). 반품 신청 → 회수 요청 → 택배 접수 → 도착 → 세기 → 정정 / 접수 취소 → 고객 직접 발송으로 취소.
// 배송된 주문과 반품 신청은 API로 준비하고, 회수의 처리는 모두 화면에서 한다.
const shot = (page: Page, name: string) => page.screenshot({ path: test.info().outputPath(`shot-${name}.png`), fullPage: true });
const kst = () => new Date(Date.now() + 9 * 3600_000).toISOString();

type Shop = { order(pay?: boolean, qty?: number): Promise<string> };
type Api = { ship(no: string): Promise<void>; deliver(no: string): Promise<void>; call<T>(m: "GET" | "POST", path: string, data?: unknown, h?: Record<string, string>): Promise<T> };

/** 배송된 주문에 승인된 반품 신청을 만들고 화면에서 회수 요청까지. 돌려주는 값은 신청 번호 */
async function toPickup(page: Page, shop: Shop, admin: Api): Promise<string> {
  const orderNo = await shop.order();
  await admin.ship(orderNo);
  await admin.deliver(orderNo);
  const order = await admin.call<{ items: { ORDER_ITEM_SN: number }[] }>("GET", `/api/admin/orders/${orderNo}`, undefined, { "X-Access-Reason": "ORDER_DELIVERY" });
  const item = `${orderNo}-${String(order.items[0].ORDER_ITEM_SN).padStart(2, "0")}`;
  const claims = await admin.call<{ claimNo: string }[]>("POST", `/api/admin/orders/${orderNo}/return-requests`, { items: [{ orderItemNo: item, qty: 1, reasonCd: "DEFECTIVE" }], reasonDetail: "회수 화면 시험", receivedAt: kst().slice(0, 19) });
  expect(claims[0].claimNo).toMatch(/^C\d{8}-\d{6}$/);
  await page.goto("/pickups");
  await page.getByRole("button", { name: "회수 요청 만들기" }).click();
  const d = dialog(page, "회수 요청 만들기");
  await d.getByRole("textbox", { name: /^반품 신청 번호/ }).fill(claims[0].claimNo);
  await d.getByRole("button", { name: "만들기", exact: true }).click();
  await expect(page).toHaveURL(/\/pickups\/\d+/);
  await expect(page.getByText(claims[0].claimNo).first()).toBeVisible();
  return claims[0].claimNo;
}

async function book(page: Page) {
  await page.getByRole("button", { name: "택배 접수", exact: true }).click();
  await dialog(page, "택배 접수").getByRole("button", { name: "접수", exact: true }).click();
  await expect(page.getByRole("article", { name: /^박스 / })).toHaveCount(1);
}

test("회수: 요청 → 접수 → 도착 → 하나 덜 셈 → 정정, 송장번호로 다시 찾기", async ({ page, shop, admin }) => {
  test.setTimeout(300_000);
  await toPickup(page, shop, admin);
  const url = new URL(page.url()).pathname;
  await book(page);
  await shot(page, "접수");
  const box = page.getByRole("article", { name: /^박스 / });
  const tracking = (await box.getAttribute("aria-label"))!.replace("박스 ", "");
  await expect(page.getByRole("button", { name: "택배 접수", exact: true })).toBeDisabled();   // 다 접수했으면 다시 접수하지 못한다

  // 화면은 분까지만 받으므로 접수한 분이 지난 뒤에 도착을 적는다
  await page.waitForTimeout(60_000 - (Date.now() % 60_000) + 1_000);
  await box.getByRole("button", { name: "도착 입력", exact: true }).click();
  const arrive = dialog(page, /^도착 입력/);
  await arrive.getByLabel(/^도착 일시/).fill(kst().slice(0, 16));
  await arrive.getByRole("textbox", { name: /^무엇을 보고/ }).fill("택배사 인수증");
  await arrive.getByRole("button", { name: "도착 입력", exact: true }).click();
  await expect(page.getByText("박스 도착을 넣었습니다.", { exact: false })).toBeVisible();

  await box.getByRole("button", { name: "수량 세기", exact: true }).click();
  const count = dialog(page, /^수량 세기/);
  await expect(count.getByRole("button", { name: "저장", exact: true })).toBeDisabled();
  await count.getByRole("textbox", { name: /센 수량$/ }).fill("0");
  await count.getByRole("textbox", { name: /훼손 수량$/ }).fill("0");
  await count.getByRole("button", { name: "저장", exact: true }).click();
  await expect(box.getByText("차이 확인 전")).toBeVisible();
  await shot(page, "차이");
  await box.getByRole("button", { name: "센 수량 정정", exact: true }).click();
  const fix = dialog(page, "센 수량 정정");
  await fix.getByRole("textbox", { name: "바른 수량" }).fill("1");
  await fix.getByRole("textbox", { name: /^까닭/ }).fill("포장지 아래에서 찾음");
  await fix.getByRole("button", { name: "정정", exact: true }).click();
  await expect(box.getByText("차이 확인 전")).toHaveCount(0);
  await expect(page.getByRole("link", { name: "반품 목록에서 확인" })).toBeVisible();
  // 근거: 배송 회수 API계약 4묶음, C34-003 1항(수량 정정 정책 결정 번호는 근거 없음; 31번 확인 요청) — 센 수량 정정 0→1은 재조회한 박스 품목에도 1로 남는다.
  await page.reload();
  const reread = await admin.call<{ boxes: { lines: { COUNTED_QTY: number; PREVIOUS_COUNTED_QTY: number; COUNT_CORRECTION_REASON_CN: string }[] }[] }>("GET", `/api/admin/pickup-requests/${url.split("/").at(-1)}`, undefined, { "X-Access-Reason": "ORDER_DELIVERY" });
  expect(reread.boxes).toHaveLength(1);
  expect(reread.boxes[0].lines).toHaveLength(1);
  expect(reread.boxes[0].lines[0]).toMatchObject({ COUNTED_QTY: 1, PREVIOUS_COUNTED_QTY: 0, COUNT_CORRECTION_REASON_CN: "포장지 아래에서 찾음" });
  await expect(box).toContainText("정정 전 0 → 1");
  await shot(page, "정정");

  const found = await admin.call<unknown>("GET", `/api/admin/pickup-waybills/by-tracking-no?trackingNo=${encodeURIComponent(tracking)}`);
  expect(JSON.stringify(found)).toContain(url.split("/").at(-1)!);
});

test("회수 취소: 접수 취소 뒤 고객 직접 발송으로 끝내고, 확인하지 않으면 막는다", async ({ page, shop, admin }) => {
  test.setTimeout(240_000);
  await toPickup(page, shop, admin);
  await book(page);
  await page.getByRole("button", { name: "접수 취소", exact: true }).click();
  const b = dialog(page, "접수 취소");
  await choose(b.getByRole("combobox"), "ADDRESS_CHANGED");
  await b.getByRole("textbox", { name: /^까닭/ }).fill("이사함");
  await b.getByRole("button", { name: "접수 취소", exact: true }).click();
  await expect(page.getByText("택배 접수를 취소했습니다.")).toBeVisible();
  await page.getByRole("button", { name: "회수 취소", exact: true }).click();
  const c = dialog(page, "회수 취소"), ok = c.getByRole("button", { name: "되돌릴 수 없게 취소" });
  await choose(c.getByRole("combobox"), "CUSTOMER_SEND");
  await c.getByRole("textbox", { name: /^까닭/ }).fill("고객이 직접 보내기로 함");
  await expect(ok).toBeDisabled();
  await c.getByRole("checkbox").check();
  await ok.click();
  await expect(page.getByText("회수를 취소했습니다.")).toBeVisible();
  await expect(page.getByRole("button", { name: "택배 접수", exact: true })).toBeDisabled();
  await shot(page, "취소");
});
