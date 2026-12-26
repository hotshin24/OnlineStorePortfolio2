import type { Page } from "@playwright/test";
import { Admin, orderSkuCandidates } from "../../lib/admin";
import { test, expect } from "../../lib/fixtures";
import { newMember, placeOrder, uniqueDetail } from "../../lib/member";

// 배송 추적과 택배 회수 (21번, IM-1356 A, IM-1357 A): 실제 서버와 DB (16번).
// 택배사는 가짜라 기록은 시험용 입구(/api/admin/demo/tracking-events)로 넣고, 추적 읽기 작업이 우리 DB로 옮긴 것을 본다.
test.skip(process.env.NEXT_PUBLIC_TRACKING !== "on", "배송 추적 스위치가 꺼져 있음");
test.describe.configure({ timeout: 300_000 });

/** 한국 시각 (초까지) */
const at = (ms = 0) => new Date(Date.now() + ms + 9 * 3600_000).toISOString().slice(0, 19);

async function shipped(page: Page, admin: Admin): Promise<string> {
  const m = await newMember(page.request);
  for (const sku of (await orderSkuCandidates(admin)).slice(0, 5)) {
    let no: string;
    try {
      no = await placeOrder(page.request, m, sku);
    } catch {
      continue; // 품절이면 다음 SKU
    }
    await admin.ship(no);
    return no;
  }
  throw new Error("주문할 수 있는 SKU 없음");
}

test("택배사 소식이 들어오면 단계와 기록이 보이고, 배송 완료까지 이어진다", async ({ page }) => {
  const admin = await Admin.open();
  const no = await shipped(page, admin);
  const box = (await admin.waybillsOf(no))[0];
  // 근거: 32번 인계 C32-036 — 단일 운송장 접근성 이름은 Your parcel이다.
  const parcel = page.getByRole("article", { name: "Your parcel", exact: true });
  await page.goto(`/account/orders/${no}`);
  await expect(parcel).toContainText(box.TRACKING_NO);
  await expect(parcel.locator("[aria-current=step]")).toContainText("Shipped");

  await new Promise((x) => setTimeout(x, 6000)); // 출발 시각보다 뒤의 기록이 되게
  const events: [string, string, number, string][] = [["11", "집화", -4000, "성남 영업소"], ["41", "간선 상차", -3000, "옥천 터미널"], ["82", "배송 출발", -2000, "강남 영업소"]];
  for (const [code, name, ms, location] of events) await admin.call("POST", "/api/admin/demo/tracking-events", { trackingNo: box.TRACKING_NO, code, name, occurredAt: at(ms), location, failureCode: null });
  await admin.runJob("DLV_TRACKING_POLL");
  await expect(async () => {
    await page.reload();
    await expect(parcel).toContainText("Out for delivery", { timeout: 3000 });
  }).toPass({ timeout: 60_000 });
  await expect(parcel.locator("[aria-current=step]")).toContainText("In transit");
  await parcel.getByText("Tracking history").click();
  await expect(parcel.getByText("강남 영업소")).toBeVisible();
  await expect(parcel.getByText("성남 영업소")).toBeVisible();

  await admin.deliver(no); // 같은 송장은 한 시간 안에 다시 묻지 않으므로 완료는 관리자가 넣는다
  await page.reload();
  await expect(parcel.locator("[aria-current=step]")).toContainText("Delivered");
  await admin.close();
});

test("회수 요청이 생기면 회수 칸이 보이고, 접수 전에는 고객이 주소를 바꾼다", async ({ page }) => {
  const admin = await Admin.open();
  const no = await shipped(page, admin);
  await admin.deliver(no);
  await page.goto(`/account/orders/${no}/return`);
  await page.getByRole("checkbox").first().check();
  await page.getByRole("combobox", { name: /Reason/ }).click();
  await page.getByRole("option", { name: "Wrong size ordered - too small" }).click();
  await page.getByRole("button", { name: "Request return" }).click();
  await expect(page).toHaveURL(new RegExp(`/account/orders/${no}$`));
  const returns = page.getByRole("region", { name: "Returns" });
  await expect(returns).toContainText(/C\d{8}-[A-Z0-9]{6}/);
  const claimNo = (await returns.textContent())!.match(/C\d{8}-[A-Z0-9]{6}/)![0];
  const panel = page.getByRole("group", { name: "Pickup", exact: true });
  await expect(panel).toHaveCount(0); // 회수 요청 전에는 고객이 직접 보내는 안내
  await admin.call("POST", "/api/admin/pickup-requests", { claimNo, desiredPickupDt: null, requestNote: null });
  await page.reload();
  await expect(panel).toContainText("Pickup requested");

  await panel.getByRole("button", { name: "Change pickup address" }).click();
  const d = page.getByRole("dialog", { name: "Change pickup address" });
  await expect(d.getByLabel("Name*")).toHaveValue("테스트"); // 본인에게만 주문 배송지의 원문
  const detail = uniqueDetail();
  await d.getByLabel("Name*").fill("다른 사람");
  await d.getByLabel("Apt, suite or floor*").fill(detail);
  await d.getByRole("button", { name: "Save address" }).click();
  await expect(d).toBeHidden();
  // 근거: 32번 인계 C32-036 — 회수 요약은 이름을 가리고 본인 편집 창에서만 원문을 보여 준다.
  await page.reload();
  await expect(panel).toContainText("다***람");
  await panel.getByRole("button", { name: "Change pickup address" }).click();
  await expect(d.getByLabel("Name*")).toHaveValue("다른 사람");
  await expect(d.getByLabel("Apt, suite or floor*")).toHaveValue(detail);
  await admin.close();
});
