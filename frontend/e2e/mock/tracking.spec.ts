import AxeBuilder from "@axe-core/playwright";
import { expect, test, type Page, type Route } from "@playwright/test";
import { CUSTOMER, json, memberSession } from "./lib";

// 배송 추적과 택배 회수 (21번, IM-1356 A, IM-1357 A). 가짜 응답이라 통과해도 실제 연동이 된 것이 아니다.
// 응답의 모양은 16번의 s16-return-decision.
test.skip(process.env.MOCK_TRACKING !== "on", "MOCK_TRACKING=on일 때만 (배송 추적을 켜서 빌드)");

const NO = "20261220-AB12CD";
const way = (n: number, statusCd: string, more = {}) => ({ trackingNo: `68000000000${n}`, carrierNm: "Demo Courier", trackingUrl: "https://carrier.example/t", shippedAt: "2026-12-20T10:00:00", expectedDeliveryDt: "2026-12-22", deliveredAt: null,
  orderItemNos: [`${NO}-0${n}`], waybillStatusCd: statusCd, receiptMethodCd: null, failureReasonCd: null, redeliveryDt: null, hasHistory: true, ...more });
const item = (n: number, name: string) => ({ orderItemNo: `${NO}-0${n}`, styleNo: "MOCK001", styleNm: name, colorDisplayNm: "Black", sizeNm: "M", orderQty: 1, canceledQty: 0, orderItemStatusCd: "SHIPPED", itemPaymentAmt: 100000 });
const events = (from: number, count: number) => Array.from({ length: count }, (_, i) => ({ eventId: from - i, occurredAt: `2026-12-20T${String(from - i).padStart(2, "0")}:05:00`, statusCd: i ? "IN_TRANSIT" : "OUT_FOR_DELIVERY", locationNm: "강남 영업소" }));
const pickup = { statusCd: "PICKUP_READY", confirming: false, preferredDt: null, scheduledVisitDt: null, senderNm: "김민지", address: "서울 강남구 테헤란로 1", failureReasonCd: null, partlyArrived: false, addressChangeable: true, autoCancelDt: null, takeOutOfBox: false, lost: false, parcels: [] as unknown[] };
const claim = { claimNo: "C20261225-111111", claimStatusCd: "APPROVED", applicantTypeCd: "MEMBER", faultPartyCd: "CUSTOMER", requestedAt: "2026-12-25T10:00:00", completedAt: null, withdrawnAt: null, withdrawable: true,
  items: [{ orderItemNo: `${NO}-01`, styleNm: "Wool Coat", colorNm: "Black", sizeNm: "M", requestedQty: 1, approvedQty: 0, reasonCd: "SIMPLE_CHANGE_OF_MIND" }] };

async function open(page: Page, waybills: unknown[], o: { events?: (r: Route, u: URL, n: number) => unknown; pickup?: () => unknown } = {}) {
  await memberSession(page);
  await page.route("**/api/members/me", (r) => json(r, { name: "김민지", nickname: "minji" }));
  await page.route(`**/api/members/orders/${NO}`, (r) => json(r, { orderNo: NO, orderStatusCd: "SHIPPED", orderedAt: "2026-12-19T10:00:00", productTotalAmt: 200000, gradeDiscountAmt: 0, baseDeliveryFeeAmt: 0, deliveryFeeDiscountAmt: 0, paymentAmt: 200000, cancelable: false,
    items: [item(1, "Wool Coat"), item(2, "Knit")], waybills, refunds: [] }));
  await page.route(`**/api/members/orders/${NO}/returns`, (r) => json(r, { returnBy: null, candidates: [], claims: o.pickup ? [{ ...claim, pickup: o.pickup() }] : [] }));
  let n = 0;
  const asked: string[] = [];
  await page.route("**/waybills/*/events?*", (r) => {
    const u = new URL(r.request().url());
    asked.push(u.pathname.split("/").at(-2)!);
    return (o.events?.(r, u, ++n) ?? json(r, { items: events(14, 3), nextCursor: null })) as Promise<void>;
  });
  await page.goto(`${CUSTOMER}/account/orders/${NO}`);
  return asked;
}
const parcel = (page: Page, name: string) => page.getByRole("article", { name, exact: true });
const panel = (page: Page) => page.getByRole("group", { name: "Pickup", exact: true });

test("택배 두 개: 상태, 단계, 담긴 상품이 따로 보이고 기록은 펼친 것만 읽는다", async ({ page }) => {
  const asked = await open(page, [way(1, "OUT_FOR_DELIVERY"), way(2, "DELIVERED", { deliveredAt: "2026-12-21T14:05:00", receiptMethodCd: "DOOR" })]);
  const a = parcel(page, "Parcel 1 of 2");
  await expect(a).toContainText("Out for delivery");
  await expect(a.locator("[aria-current=step]")).toContainText("In transit");
  await expect(a).toContainText("Expected by2026/12/22");
  await expect(a).toContainText("Wool Coat");
  const b = parcel(page, "Parcel 2 of 2");
  await expect(b.locator("[aria-current=step]")).toContainText("Delivered");
  await expect(b).toContainText("Left atFront door");
  await expect(b).not.toContainText("Expected by");
  expect(asked).toEqual([]);
  await a.getByText("Tracking history").click();
  await expect(a.getByRole("list").last().getByRole("listitem")).toHaveCount(3);
  await expect(a.getByText("2026/12/20 14:05")).toBeVisible();
  await expect(a.getByText("강남 영업소").first()).toHaveAttribute("lang", "ko");
  expect(asked).toEqual(["680000000001"]);
  expect((await new AxeBuilder({ page }).include("main").analyze()).violations.map((x) => `${x.id}: ${x.nodes[0].html}`)).toEqual([]);
  expect(await page.evaluate(() => document.documentElement.scrollWidth - innerWidth)).toBeLessThanOrEqual(0);
});

test("기록: 읽지 못해도 주문은 그대로이고, 다시 읽고, 이어 읽은 것이 겹쳐도 한 번만", async ({ page }) => {
  await open(page, [way(1, "IN_TRANSIT")], {
    events: (r, u, n) => (n === 1 ? json(r, {}, 500) : u.searchParams.get("cursor") ? json(r, { items: events(12, 3), nextCursor: null }) : json(r, { items: events(14, 3), nextCursor: 12 })),
  });
  const a = parcel(page, "Your parcel");
  await a.getByText("Tracking history").click();
  await expect(a.getByRole("alert")).toContainText("Tracking history couldn't be loaded.");
  await expect(page.getByRole("link", { name: "Wool Coat" })).toBeVisible();
  await a.getByRole("button", { name: "Try again" }).click();
  await a.getByRole("button", { name: "Show earlier updates" }).click();
  await expect(a.locator("time")).toHaveCount(5);   // 14, 13, 12 + 12, 11, 10
  await expect(a.getByRole("button", { name: "Show earlier updates" })).toHaveCount(0);
});

test("배송 실패, 반송, 분실은 단계 대신 안내. 기록이 지워졌으면 칸이 없다", async ({ page }) => {
  await open(page, [way(1, "DELIVERY_FAILED", { failureReasonCd: "RECIPIENT_ABSENT", redeliveryDt: "2026-12-23" }), way(2, "RETURNING"), way(3, "LOST"), way(4, "DELIVERY_FAILED", { failureReasonCd: "OTHER" }), way(5, "DELIVERED", { deliveredAt: "2026-12-21T14:05:00", hasHistory: false })]);
  await expect(parcel(page, "Parcel 1 of 5")).toContainText("The carrier couldn't deliver your parcel (no one was home). They'll try again on 2026/12/23.");
  await expect(parcel(page, "Parcel 2 of 5")).toContainText("Your parcel is on its way back to us.");
  await expect(parcel(page, "Parcel 3 of 5")).toContainText("Your parcel was lost.");
  await expect(parcel(page, "Parcel 4 of 5")).toContainText("couldn't deliver your parcel.");
  await expect(page.getByRole("list", { name: "Delivery progress" })).toHaveCount(1);
  await expect(parcel(page, "Parcel 5 of 5").getByText("Tracking history")).toHaveCount(0);
});

test("1차 서버의 응답(상태만 있고 2차 칸이 없음)에서도 깨지지 않는다", async ({ page }) => {
  await open(page, [{ trackingNo: "680000000001", carrierNm: "Demo Courier", trackingUrl: "https://carrier.example/t", shippedAt: "2026-12-20T10:00:00", expectedDeliveryDt: "2026-12-22", deliveredAt: null, orderItemNos: [], waybillStatusCd: "INVOICE_ISSUED" }]);
  await expect(parcel(page, "Your parcel").locator("[aria-current=step]")).toContainText("Shipped");
  await expect(page.getByText("Tracking history")).toHaveCount(0);
});

test("로그인 없는 조회: 상태와 단계만, 기록은 없다 (IM-1357 A)", async ({ page }) => {
  await page.route("**/api/members/token/refresh", (r) => json(r, {}, 401));
  await page.route("**/api/orders/lookup", (r) => json(r, { orderNo: NO, orderStatusCd: "SHIPPED", orderedAt: "2026-12-19T10:00:00", items: [item(1, "Wool Coat")], waybills: [way(1, "OUT_FOR_DELIVERY")] }));
  await page.goto(`${CUSTOMER}/track-order`);
  await page.getByLabel(/order number/i).fill(NO);
  await page.getByLabel(/zip|postal/i).fill("04524");
  await page.getByLabel(/email/i).fill("a@b.com");
  await page.getByRole("button", { name: "Check order status" }).click();
  await expect(parcel(page, "Your parcel")).toContainText("Out for delivery");
  await expect(page.getByRole("list", { name: "Delivery progress" })).toBeVisible();
  await expect(page.getByText("Tracking history")).toHaveCount(0);
  expect((await new AxeBuilder({ page }).include("main").analyze()).violations.map((x) => `${x.id}: ${x.nodes[0].html}`)).toEqual([]);
});

test("회수 상태마다의 문구와 주소 바꾸기", async ({ page }) => {
  let p: object = pickup;
  await open(page, [], { pickup: () => p });
  const change = panel(page).getByRole("button", { name: "Change pickup address" });
  await expect(panel(page)).toContainText("Pickup requested");
  await expect(change).toBeVisible();
  await expect(page.getByText("Please send the items to")).toHaveCount(0);   // 직접 보내라는 안내는 없다
  const cases: [object, string, boolean][] = [
    [{ confirming: true }, "We're confirming your pickup with the carrier.", false],
    [{ statusCd: "PICKUP_BOOKED", addressChangeable: false, scheduledVisitDt: "2026-12-28" }, "To change the address now, contact Customer Service.", false],
    [{ statusCd: "PICKUP_FAILED", failureReasonCd: "CUSTOMER_ABSENT", autoCancelDt: "2027-01-05" }, "No one was there to hand over the parcel.", true],
    [{ statusCd: "ARRIVAL_CHECKING", addressChangeable: false, parcels: [way(9, "DELIVERED", { deliveredAt: "2026-12-28T10:00:00" })] }, "Arrived at our warehouse. We're checking your items.", false],
    [{ statusCd: "PICKUP_COMPLETED", addressChangeable: false }, "Return received", false],
    [{ statusCd: "PICKUP_BOOKED", addressChangeable: false, lost: true }, "The carrier lost your return. We'll refund you for it.", false],
    [{ statusCd: "PICKUP_BOOKED", addressChangeable: false, takeOutOfBox: true }, "Please take the canceled item out of the box before pickup.", false],
  ];
  for (const [more, text, can] of cases) {
    p = { ...pickup, ...more };
    await page.reload();
    await expect(panel(page)).toContainText(text);
    await expect(change).toHaveCount(can ? 1 : 0);
    if ("autoCancelDt" in more) await expect(panel(page)).toContainText("Please contact us by 2027/01/05, or this request will be canceled.");
  }
});

test("회수 주소 바꾸기: 저장하면 다시 읽고, 그사이 접수됐으면 알리고 닫을 때 다시 읽는다", async ({ page }) => {
  let p: object = pickup;
  const sent: Record<string, unknown>[] = [];
  let booked = false;
  await open(page, [], { pickup: () => p });
  await page.route("**/returns/*/pickup-address", (r) => {
    if (r.request().method() === "GET")
      return json(r, { recipientNm: "김민지", recipientPhone: "01012345678", postalCode: "06236", roadAddr: "서울 강남구 테헤란로 1", lotNumberAddr: null, detailAddress: "101호", legalDongCd: "1168010100", deliveryPlaceCd: "DOOR", deliveryRequest: null, rowVersion: 3 });
    sent.push(r.request().postDataJSON());
    if (booked) return json(r, { code: "PICKUP_STATE_CONFLICT" }, 409);
    p = { ...pickup, address: "서울 강남구 테헤란로 2" };
    return r.fulfill({ status: 204 });
  });
  const change = panel(page).getByRole("button", { name: "Change pickup address" });
  await change.click();
  const d = page.getByRole("dialog", { name: "Change pickup address" });
  await expect(d.getByLabel("Name*")).toHaveValue("김민지");
  await expect(d.getByText("Building entrance")).toHaveCount(0);
  await d.getByLabel("Apt, suite or floor*").fill("");
  await d.getByRole("button", { name: "Save address" }).click();
  await expect(d.getByText("Enter the apartment, suite or floor.")).toBeVisible();
  expect(sent).toHaveLength(0);
  await d.getByLabel("Apt, suite or floor*").fill("202호");
  await d.getByRole("button", { name: "Save address" }).click();
  await expect(d).toBeHidden();
  await expect(panel(page)).toContainText("테헤란로 2");
  expect(sent[0]).toMatchObject({ detailAddress: "202호", rowVersion: 3 });

  booked = true;
  p = { ...pickup, statusCd: "PICKUP_BOOKED", addressChangeable: false };
  await change.click();
  await expect(d.getByLabel("Name*")).toBeVisible();
  await d.getByRole("button", { name: "Save address" }).click();
  await expect(d.getByRole("alert")).toContainText("Your pickup has just been booked or changed");
  await d.getByRole("button", { name: "Close" }).click();
  await expect(panel(page)).toContainText("Pickup booked");
  await expect(change).toHaveCount(0);
});

// 화면 사진. 시험이 아니다. SHOTS=<폴더>일 때만
test("화면 사진", async ({ page }, info) => {
  const dir = process.env.SHOTS;
  test.skip(!dir);
  await open(page, [way(1, "OUT_FOR_DELIVERY"), way(2, "DELIVERY_FAILED", { failureReasonCd: "RECIPIENT_ABSENT", redeliveryDt: "2026-12-23" })], { pickup: () => ({ ...pickup, statusCd: "PICKUP_FAILED", failureReasonCd: "CUSTOMER_ABSENT" }) });
  await parcel(page, "Parcel 1 of 2").getByText("Tracking history").click();
  await expect(parcel(page, "Parcel 1 of 2").locator("time")).toHaveCount(3);
  await expect(panel(page)).toBeVisible();
  await page.evaluate(() => scrollTo(0, 0));
  await page.screenshot({ path: `${dir}/9_tracking_${info.project.name}.jpg`, type: "jpeg", quality: 75, fullPage: true });
});

test("검수판 송장번호는 실제 택배 조회 링크를 만들지 않는다", async ({ page }) => {
  test.skip(!process.env.MOCK_PREVIEW_NOTE?.trim(), "MOCK_PREVIEW_NOTE=on 검수 빌드에서 확인");
  await open(page, [way(1, "IN_TRANSIT", { trackingUrl: "https://carrier.example/track/680000000001" })]);
  await expect(page.getByText("Demo tracking number", { exact: false })).toBeVisible();
  await expect(page.locator('a[href^="https://carrier.example/"]')).toHaveCount(0);
  await expect(page.getByRole("link", { name: "Track order", exact: true })).toHaveCount(0);
});
