import { readFileSync } from "node:fs";
import { join } from "node:path";
import type { Page } from "@playwright/test";
import { test, expect } from "../../lib/fixtures";
import { Admin, orderSkuCandidates } from "../../lib/admin";
import { newMember, placeOrder, type Member } from "../../lib/member";

// 고객 상품평 (21번, IM-1350~1355 A): 실제 서버와 DB로 쓰기 → 목록과 요약 → 도움돼요·신고 → 고치기 → 지우기.
// 스위치가 꺼져 있으면 화면이 없어 건너뛴다. 돌리려면 NEXT_PUBLIC_REVIEWS=on으로 고객 앱을 빌드한다.
test.skip(process.env.NEXT_PUBLIC_REVIEWS !== "on", "상품평 스위치가 꺼져 있음");
test.describe.configure({ timeout: 300_000 });

const PHOTO = join(__dirname, "../../mock/photo-gps.jpg");
const GPS = /\x88\x25|\x25\x88/;

/** 새 회원의 배송 완료 주문 하나 */
async function delivered(page: Page, admin: Admin): Promise<{ m: Member; no: string }> {
  const m = await newMember(page.request);
  for (const sku of (await orderSkuCandidates(admin)).slice(0, 5)) {
    let no: string;
    try {
      no = await placeOrder(page.request, m, sku);
    } catch {
      continue; // 품절이면 다음 SKU
    }
    await admin.ship(no);
    await page.goto(`/account/orders/${no}`);
    await expect(page.getByRole("heading", { name: /Order Details/ })).toBeVisible();
    await expect(page.getByRole("link", { name: /^Write a review for/ })).toHaveCount(0); // 배송 완료 전
    await admin.deliver(no);
    return { m, no };
  }
  throw new Error("주문할 수 있는 SKU 없음");
}

/** 주문 상세에서 쓰기 화면으로 가서 필수 칸을 채운다 (사이즈가 있는 상품이면 사이즈 체감도) */
async function fill(page: Page, no: string, body: string): Promise<void> {
  await page.goto(`/account/orders/${no}`);
  await page.getByRole("link", { name: /^Write a review for/ }).click();
  await expect(page.getByRole("button", { name: "Post review" })).toBeEnabled();
  await page.getByRole("radio", { name: "4 stars" }).check();
  const fit = page.getByRole("radio", { name: "True to size" });
  if (await fit.count()) await fit.check();
  await page.getByLabel("Your review (required)").fill(body);
}

const myList = (page: Page) => page.getByRole("tabpanel", { name: /Reviewed/ });
const section = (page: Page) => page.getByRole("region", { name: "Reviews" });

test("쓰기 → 상품 상세 → 다른 회원의 도움돼요와 신고 → 고치기 → 지우기", async ({ page, browser }, info) => {
  const admin = await Admin.open();
  const { no } = await delivered(page, admin);
  const text = `Warm and light 따뜻해요 ${no}`;
  await fill(page, no, text);
  await page.getByLabel("Add photos").setInputFiles(PHOTO);
  await expect(page.getByRole("img", { name: "Selected photo 1" })).toBeVisible();
  await page.getByRole("button", { name: "Post review" }).click();
  await expect(page).toHaveURL(/tab=reviewed&saved=posted/);
  await expect(page.getByText("Your review is posted.")).toBeVisible();
  await expect(myList(page)).toContainText(text);
  await expect(myList(page).getByRole("img", { name: "Your photo 1" })).toBeVisible(); // 본인만 여는 주소에서 받아 옴

  const styleNo = decodeURIComponent((await myList(page).locator('a[href^="/products/"]').first().getAttribute("href"))!.split("/products/")[1]);
  await page.goto(`/account/orders/${no}`);
  await expect(page.getByRole("link", { name: /^View your review of/ })).toBeVisible();

  // 요약은 배치가 셈한다. 정기 배치를 끈 시험 DB라 직접 돌린다
  await admin.runJob("PRM_REVIEW_AGGREGATE");
  await page.goto(`/products/${encodeURIComponent(styleNo)}`);
  const mine = section(page).getByRole("article").filter({ hasText: text });
  await expect(mine).toContainText("MONOWAVE member"); // 닉네임이 없는 회원
  await expect(mine.getByRole("link", { name: /^Manage/ })).toBeVisible();
  await expect(mine.getByRole("button", { name: /^Helpful/ })).toHaveCount(0);
  // 요약은 화면이 뜬 뒤에 읽으므로, 새로 고친 바로 그때가 아니라 잠시 기다려 본다
  await expect(async () => {
    await page.reload();
    await expect(page.getByText(/^\d+ reviews?$/).first()).toBeVisible({ timeout: 3_000 });
  }).toPass({ timeout: 90_000 });

  // 사진: 누구나 여는 주소의 파일에 위치 정보가 없다
  const src = (await mine.getByRole("button", { name: "Open photo 1 of 1" }).locator("img").getAttribute("src"))!;
  const file = await page.request.get(src);
  expect(file.headers()["content-type"]).toBe("image/jpeg");
  expect(GPS.test(readFileSync(PHOTO).subarray(0, 4096).toString("latin1"))).toBe(true);
  expect((await file.body()).subarray(0, 4096).toString("latin1")).not.toMatch(/Exif\0\0/);

  // 다른 회원
  const other = await browser.newContext({ viewport: info.project.use.viewport, baseURL: info.project.use.baseURL });
  const p2 = await other.newPage();
  await newMember(p2.request);
  await p2.goto(`/products/${encodeURIComponent(styleNo)}`);
  const seen = section(p2).getByRole("article").filter({ hasText: text });
  await seen.getByRole("button", { name: "Helpful (0)" }).click();
  await expect(seen.getByRole("button", { name: "Helpful (1)" })).toHaveAttribute("aria-pressed", "true");
  await seen.getByRole("button", { name: /^Report/ }).click();
  const w = p2.getByRole("dialog", { name: "Report this review" });
  await w.getByRole("radio", { name: "Advertising" }).check();
  await w.getByRole("button", { name: "Send report" }).click();
  await expect(w).toBeHidden();
  await p2.reload();
  await expect(seen.getByText("Reported")).toBeVisible(); // 서버가 기억한다
  await expect(seen.getByRole("button", { name: /^Helpful/ })).toHaveAttribute("aria-pressed", "true");

  // 고치기: 글을 바꾸고 사진을 뺀다
  await page.goto("/account/reviews?tab=reviewed");
  await myList(page).getByRole("link", { name: /^Edit/ }).click();
  await page.getByRole("button", { name: "Remove photo 1" }).click();
  await page.getByLabel("Your review (required)").fill(`${text} again`);
  await page.getByRole("button", { name: "Save changes" }).click();
  await expect(page).toHaveURL(/saved=updated/);
  await expect(myList(page)).toContainText(`${text} again`);
  await expect(myList(page).getByRole("img", { name: /^Your photo/ })).toHaveCount(0);
  expect((await page.request.get(src)).status()).toBe(404); // 뺀 사진은 바로 열리지 않는다

  // 지우기
  await myList(page).getByRole("button", { name: /^Delete/ }).click();
  await page.getByRole("dialog", { name: "Delete this review?" }).getByRole("button", { name: "Delete" }).click();
  await expect(page.getByText("Your review is deleted.")).toBeVisible();
  await p2.reload();
  await expect(section(p2)).toBeVisible();
  await expect(p2.getByText(text)).toHaveCount(0);
  await page.goto(`/account/orders/${no}`);
  await expect(page.getByRole("heading", { name: /Order Details/ })).toBeVisible();
  await expect(page.getByRole("link", { name: /^Write a review for/ })).toHaveCount(0); // 지운 뒤에는 다시 쓰지 못함 (PM-123 A)
  await other.close();
  await admin.close();
});

test("전화번호가 든 상품평은 숨겨진 채 저장되고, 까닭을 알리고, 이의를 한 번 낼 수 있다", async ({ page }) => {
  const admin = await Admin.open();
  const { no } = await delivered(page, admin);
  await fill(page, no, `Call me 010-1234-5678 ${no}`);
  await page.getByRole("button", { name: "Post review" }).click();
  await expect(page).toHaveURL(/saved=hidden/);
  await expect(page.getByText(/saved, but it isn't visible/)).toBeVisible();
  await expect(myList(page)).toContainText("Hidden: it shows personal information");
  await expect(myList(page).getByRole("link", { name: /^Edit/ })).toHaveCount(0);
  await myList(page).getByRole("button", { name: /^Ask for a review/ }).click();
  const w = page.getByRole("dialog", { name: /^Ask for a review/ });
  await w.getByRole("textbox").fill("It is a made-up number.");
  await w.getByRole("button", { name: "Send" }).click();
  await expect(myList(page)).toContainText("Under review since");
  await page.reload();
  await expect(myList(page)).toContainText("Under review since");
  await expect(myList(page).getByRole("button", { name: /^Ask for a review/ })).toHaveCount(0);
  await admin.close();
});
