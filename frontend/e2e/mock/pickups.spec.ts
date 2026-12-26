import AxeBuilder from "@axe-core/playwright";
import { expect, test, type Page } from "@playwright/test";
import { ADMIN, adminSession, json } from "./lib";

// 회수 화면 (22번). 가짜 응답이라 여기서 통과해도 실제 연동이 된 것이 아니다. 서버 권한·잠금·수량 계산은 백엔드(16번) 시험의 몫이다.
const READ = ["DLV_SHIPMENT:READ"], WRITE = [...READ, "DLV_SHIPMENT:WRITE"];
const row = { PICKUP_REQUEST_ID: 123, CLAIM_NO: "C20261222-482913", ORDER_NO: "20261216-2KHP88", PICKUP_REASON_CD: "RETURN_PICKUP", PICKUP_REQUEST_STATUS_CD: "ARRIVAL_CHECKING", RESULT_PENDING_YN: "N", WAREHOUSE_ID: 1,
  REQUESTED_AT: "2026-12-22T10:00:00", INTERNAL_PICKUP_TARGET_DT: "2026-12-24", OVERDUE_YN: "Y", FIRST_BOX_ARRIVED_AT: "2026-12-24T09:10:00", ITEM_NM: "울 코트", ITEM_CNT: 2, REQUEST_QTY: 3, ARRIVED_QTY: 1, BOX_CNT: 2, ARRIVED_BOX_CNT: 1, COUNT_WAITING_BOX_CNT: 1, ROW_VER: 4 };
const item = (id: number, nm: string, o = {}) => ({ PICKUP_REQUEST_ITEM_ID: id, ORDER_ITEM_ID: 900 + id, ITEM_NM: nm, COLOR_NM: "블랙", SIZE_NM: "M", PICKUP_REQUEST_ITEM_STATUS_CD: "IN_PROGRESS", REQUEST_QTY: 2, CANCELED_QTY: 0, BOOKED_QTY: 2, ARRIVED_QTY: 0, EXCESS_ARRIVED_QTY: 0, BOOKABLE_QTY: 0, ROW_VER: 1, actions: {}, ...o });
const line = (id: number, o = {}) => ({ PICKUP_REQUEST_ITEM_ID: id, BOOKED_QTY: 2, COUNTED_QTY: null, SHORTAGE_QTY: null, ROW_VER: 1, actions: {}, ...o });
const box = (id: number, no: string, lines: object[], actions: object, o = {}) => ({ PICKUP_WAYBILL_ID: id, PICKUP_ID: 7, TRACKING_NO: no, BOX_SIZE_CD: "MEDIUM", PICKUP_WAYBILL_STATUS_CD: "DELIVERED", DELIVERED_AT: "2026-12-24T09:10:00", ROW_VER: 5, lines, events: [], actions, ...o });
const base = {
  request: { ...row, SENDER_NM: "정*늘", SENDER_MOBILE_PHONE_NUMBER: "010-****-5678", POSTAL_CODE_VAL: "04524", ROAD_ADDR: "서울 중구 세종대로 1", PICKUP_PLACE_CD: "DOOR", CURRENT_PICKUP_ID: 7, PICKUP_RETRY_CNT: 0 },
  items: [item(1, "울 코트"), item(2, "니트", { EXCESS_ARRIVED_QTY: 1, ROW_VER: 9, actions: { HANDLE_EXCESS: null } })],
  pickups: [{ PICKUP_ID: 7, PICKUP_STATUS_CD: "DELIVERED", PICKUP_BOOKED_AT: "2026-12-22T11:00:00", COURIER_BOOKING_NO: "B-1", MERGED_REQUEST_IDS: [123], ROW_VER: 1 }],
  boxes: [box(71, "600000000001", [line(1), line(2)], { ARRIVAL: "이미 도착했습니다.", COUNT: null, CONFIRM_LOSS: "도착한 박스입니다." })],
  history: [{ CHANGED_AT: "2026-12-24T09:10:00", BEFORE_STATUS_CD: "PICKUP_BOOKED", AFTER_STATUS_CD: "ARRIVAL_CHECKING", PICKUP_STATUS_CHANGE_REASON_CD: "WAREHOUSE_ARRIVED", CHANGE_REASON_CN: "수기 도착" }],
  actions: { BOOK: "접수가 진행 중입니다.", CHANGE_SENDER: "기사가 가져가 바꿀 수 없습니다.", CANCEL_BOOKING: "집화한 뒤에는 취소할 수 없습니다.", CANCEL: "박스가 도착해 취소할 수 없습니다.", CHECK_RESULT: "결과를 기다리는 접수가 없습니다." },
};
type Sent = { method: string; path: string; body: Record<string, unknown> };

async function setup(page: Page, perms = WRITE, detail: () => object = () => base) {
  const sent: Sent[] = [], reads: { url: URL; reason?: string }[] = [];
  await adminSession(page, perms);
  await page.addInitScript(() => sessionStorage.setItem("adminAccessReason", JSON.stringify({ code: "ORDER_DELIVERY", desc: "" })));
  await page.route(/\/api\/admin\/pickup/, async (r) => {
    const q = r.request(), url = new URL(q.url());
    if (q.method() !== "GET") {
      sent.push({ method: q.method(), path: url.pathname, body: q.postDataJSON() ?? {} });
      return json(r, { pickupRequestIds: [123], requests: [] });
    }
    reads.push({ url, reason: q.headers()["x-access-reason"] });
    if (url.pathname.endsWith("/counts")) return json(r, { PICKUP_READY: 2, PICKUP_BOOKED: 1, PICKUP_FAILED: 1, ARRIVAL_CHECKING: 3, RESULT_PENDING: 0, COUNT_WAITING: 2, MANUAL_OPEN: 1, OVERDUE: 1 });
    if (url.pathname.endsWith("/pickup-requests")) return json(r, { page: 1, size: 50, totalCnt: 1, items: [row] });
    return json(r, detail());
  });
  return { sent, reads };
}
const open = (page: Page, q = "") => page.goto(`${ADMIN}/pickups/123${q}`);
const btn = (page: Page, name: string) => page.getByRole("button", { name, exact: true });
const dialog = (page: Page) => page.getByRole("dialog");
const found = (action: string, ids = [123]) => ({ KIND: "PICKUP", PICKUP_WAYBILL_ID: 71, PICKUP_ID: 7, TRACKING_NO: "600000000001", PICKUP_WAYBILL_STATUS_CD: "DELIVERED", REQUESTS: ids.map((i) => ({ PICKUP_REQUEST_ID: i, PICKUP_REQUEST_STATUS_CD: "ARRIVAL_CHECKING", NEXT_ACTION_CD: action })) });
const scan = async (page: Page, body: unknown, status = 200) => {
  await page.route("**/pickup-waybills/by-tracking-no?*", (r) => json(r, body, status));
  await page.goto(`${ADMIN}/pickups`);
  await page.getByRole("textbox", { name: "송장번호로 박스 찾기" }).fill("600000000001");
  await page.keyboard.press("Enter");
};

test("목록: 숫자 칸이 조건으로 가고, 열람 사유는 보내지 않는다", async ({ page }) => {
  const { reads } = await setup(page);
  await page.goto(`${ADMIN}/pickups`);
  await expect(page.getByRole("navigation", { name: "배송 화면" }).getByRole("link", { name: /회수/ })).toContainText("3");
  const tr = page.getByRole("row", { name: /#123/ });
  await expect(tr).toContainText("울 코트 외 1개");
  await expect(tr).toContainText("3 / 1");
  await expect(tr).toContainText("목표일 지남");
  await expect(tr).toContainText("박스 2개 중 1개 도착 · 세지 않음 1개");
  const first = reads.find((x) => x.url.pathname.endsWith("/pickup-requests"))!.url.searchParams;
  expect([first.get("openOnly"), first.get("status")]).toEqual(["true", null]);   // 화면의 값 OPEN은 서버로 가지 않는다
  await page.getByRole("list", { name: "회수 요약" }).getByRole("listitem").filter({ hasText: "도착, 세기 전" }).getByRole("link").click();
  await expect(page).toHaveURL(/countWaiting=true/);
  await expect(page.getByRole("checkbox", { name: "도착, 세기 전" })).toBeChecked();
  await expect.poll(() => reads.some((x) => x.url.searchParams.get("countWaiting") === "true")).toBe(true);
  expect(reads.every((x) => x.reason === undefined)).toBe(true);
});

test("목록: 읽지 못한 건수는 0이 아니라 -, 목록 실패는 오류로 알린다", async ({ page }) => {
  await adminSession(page, READ);
  await page.goto(`${ADMIN}/pickups`);
  await expect(page.getByRole("list", { name: "회수 요약" }).getByRole("listitem").first()).toContainText("-");
  await expect(page.getByRole("alert")).toContainText("가짜 응답 없음");
  await expect(page.getByText("조건에 맞는 회수가 없습니다.")).toHaveCount(0);
});

test("목록: 번호로 찾으면 끝난 회수까지, 기간 없이 찾는다", async ({ page }) => {
  const { reads } = await setup(page);
  await page.goto(`${ADMIN}/pickups?claimNo=C20261222-482913`);
  await expect(page.getByRole("combobox", { name: "상태" })).toContainText("전체");
  await expect.poll(() => reads.filter((x) => x.url.pathname.endsWith("/pickup-requests")).map((x) => x.url.search)).toEqual(["?claimNo=C20261222-482913"]);
});

test("회수 요청 만들기: 신청 번호가 있어야 보내고, 거절되면 쓴 값이 남는다", async ({ page }) => {
  const { sent } = await setup(page);
  let first = true;
  await page.route("**/api/admin/pickup-requests", (r) => {
    sent.push({ method: r.request().method(), path: "create", body: r.request().postDataJSON() });
    if (!first) return json(r, { pickupRequestId: 123 }, 201);
    first = false;
    return json(r, { code: "PICKUP_STATE_CONFLICT", detail: "이미 회수 요청이 있는 반품입니다." }, 409);
  });
  await page.goto(`${ADMIN}/pickups?claimNo=C1`);
  await btn(page, "회수 요청 만들기").click();
  const d = dialog(page), ok = d.getByRole("button", { name: "만들기", exact: true });
  await expect(d.getByRole("textbox", { name: "반품 신청 번호 (필수)" })).toHaveValue("C1");
  await d.getByRole("textbox", { name: "반품 신청 번호 (필수)" }).fill(" ");
  await expect(ok).toBeDisabled();
  await d.getByRole("textbox", { name: "반품 신청 번호 (필수)" }).fill("C1");
  await d.getByLabel("고객이 바라는 방문일").fill("2026-12-28");
  await ok.click();
  await expect(d.getByRole("alert")).toContainText("이미 회수 요청이 있는 반품입니다.");
  await expect(d.getByLabel("고객이 바라는 방문일")).toHaveValue("2026-12-28");
  await ok.click();
  await expect(page).toHaveURL(/\/pickups\/123$/);
  expect(sent.at(-1)!.body).toEqual({ claimNo: "C1", desiredPickupDt: "2026-12-28", requestNote: null });
  await setup(page, READ);
  await page.goto(`${ADMIN}/pickups`);
  await expect(page.getByRole("row", { name: /#123/ })).toBeVisible();
  await expect(btn(page, "회수 요청 만들기")).toHaveCount(0);
});

test("결과 확인: 아직 모르면 그대로 알리고, 박스 구성이 필요하면 적어서 다시 보낸다", async ({ page }) => {
  const { sent } = await setup(page, WRITE, () => ({ ...base, boxes: [], items: [item(1, "울 코트", { BOOKABLE_QTY: 2 })], mergedItems: [item(8, "셔츠", { PICKUP_REQUEST_ID: 124, BOOKABLE_QTY: 1 })], request: { ...base.request, RESULT_PENDING_YN: "Y" }, actions: { CHECK_RESULT: null } }));
  let n = 0;
  const res = (resultPending: boolean) => ({ pickupId: 7, resultPending, courierBookingNo: resultPending ? null : "B-1", scheduledVisitDt: null, trackingNos: resultPending ? [] : ["600000000001"] });
  await page.route("**/pickups/7/result-check", (r) => {
    sent.push({ method: "POST", path: "check", body: r.request().postDataJSON() });
    n++;
    return n === 1 ? json(r, res(true)) : n === 2 ? json(r, { code: "PICKUP_BOXES_REQUIRED", detail: "박스 구성을 적어 주세요." }, 409) : json(r, res(false));
  });
  await open(page);
  await btn(page, "접수 결과 확인").click();
  await expect(page.getByRole("status").filter({ hasText: "답을 받지 못했습니다" })).toBeVisible();
  await btn(page, "접수 결과 확인").click();
  await btn(page, "담았던 박스를 적어 다시 확인").click();
  await expect(dialog(page).getByText("함께 접수한 회수 #124의 상품도 있습니다")).toBeVisible();
  await expect(dialog(page).getByRole("textbox", { name: "박스 1 셔츠 · 블랙 / M (회수 #124)" })).toHaveValue("1");
  await dialog(page).getByRole("button", { name: "확인", exact: true }).click();
  await expect(page.getByRole("status").filter({ hasText: "택배 접수를 마쳤습니다" })).toBeVisible();
  expect(sent.map((x) => x.body)).toEqual([null, null, { boxes: [{ boxSizeCd: "MEDIUM", lines: [{ pickupRequestItemId: 1, qty: 2 }, { pickupRequestItemId: 8, qty: 1 }] }] }]);
});

test("합친 박스와 이력: 다른 회수의 상품임을 보이고 함께 세며, 접수의 이력은 접수 상태로 읽는다", async ({ page }) => {
  const other = { OTHER_REQUEST_YN: "Y", PICKUP_REQUEST_ID: 124 };
  const { sent } = await setup(page, WRITE, () => ({ ...base, boxes: [box(71, "600000000001", [line(1), line(8, { ...other, ITEM_NM: "셔츠", COLOR_NM: "화이트", SIZE_NM: "L" }), line(9, other)], { COUNT: null })],
    history: [{ CHANGED_AT: "2026-12-24T09:10:00", PICKUP_ID: 7, BEFORE_STATUS_CD: "IN_TRANSIT", AFTER_STATUS_CD: "DELIVERED", PICKUP_STATUS_CHANGE_REASON_CD: "WAREHOUSE_ARRIVED", CREATED_BY_TYPE_CD: "ADMIN", CREATED_BY_ADMIN_USER_NM: "박물류" }] }));
  await open(page);
  await expect(page.getByRole("row", { name: /접수 #7/ })).toContainText("배송 중 → 창고 도착");
  await expect(page.getByRole("row", { name: /접수 #7/ })).toContainText("박물류");
  await btn(page, "수량 세기").click();
  const d = dialog(page);
  await expect(d.getByRole("textbox", { name: "셔츠 · 화이트 / L (회수 #124) 센 수량" })).toBeVisible();
  await expect(d.getByRole("textbox", { name: "상품 번호 9 (회수 #124) 센 수량" })).toBeVisible();
  for (const t of await d.getByRole("textbox").all()) await t.fill("0");
  await d.getByRole("button", { name: "저장" }).click();
  await expect(d).toHaveCount(0);
  expect((sent[0].body.lines as unknown[]).length).toBe(3);
});

test("송장 찾기: 바코드의 Enter로 그 박스까지 연다", async ({ page }) => {
  await setup(page);
  await scan(page, found("COUNT"));
  await expect(page).toHaveURL(/\/pickups\/123\?box=71/);
  await expect(page.getByRole("article", { name: "박스 600000000001" })).toBeFocused();
});

test("송장 찾기: 끝난 회수, 여러 회수, 출고 송장, 없는 번호, 남의 창고는 바로 열지 않는다", async ({ page }) => {
  await setup(page);
  for (const [body, status, text] of [
    [found("CUSTOMER_PROPERTY"), 200, "고객의 물건"], [found("RESTORE"), 200, "취소한 송장"], [found("COUNT", [123, 124]), 200, "회수 2건"],
    [{ KIND: "SHIPMENT", SHIPMENT_REQUEST_IDS: [55] }, 200, "출고 송장번호입니다"], [{ code: "PICKUP_NOT_FOUND" }, 404, "이 번호의 회수 박스가 없습니다."], [{ code: "ADMIN_SCOPE_DENIED" }, 403, "담당 창고의 박스가 아닙니다."],
  ] as [unknown, number, string][]) {
    await page.unroute("**/pickup-waybills/by-tracking-no?*");
    await scan(page, body, status);
    await expect(page.getByRole("alert")).toContainText(text);
    await expect(page).toHaveURL(/\/pickups$/);
  }
});

test("권한: 조회 권한이 없으면 화면이 막히고, 쓰기 권한이 없으면 처리 단추가 없다", async ({ page }) => {
  await setup(page, ["ORD_ORDER:READ"]);
  await page.goto(`${ADMIN}/pickups`);
  await expect(page.getByRole("form", { name: "회수 검색" })).toHaveCount(0);
  await expect(page.getByText("403")).toBeVisible();
  await setup(page, READ);
  await open(page);
  await expect(page.getByText("보기만 합니다")).toBeVisible();
  for (const n of ["수량 세기", "회수 취소", "초과 처리", "택배 접수"]) await expect(btn(page, n)).toHaveCount(0);
});

test("상세: 열람 사유를 보내고, 막힌 처리는 까닭을 보이고, 서버가 말하지 않은 처리는 단추가 없다", async ({ page }) => {
  const { reads } = await setup(page);
  await open(page);
  await expect(page.getByText("정*늘")).toBeVisible();
  expect(reads.find((x) => x.url.pathname.endsWith("/123"))?.reason).toBe("ORDER_DELIVERY");
  await expect(btn(page, "회수지 바꾸기")).toBeDisabled();
  await expect(btn(page, "회수지 바꾸기")).toHaveAccessibleDescription(/기사가 가져가/);
  await expect(btn(page, "수량 세기")).toBeEnabled();
  for (const n of ["같은 접수 다시 보내기", "추적 다시 읽기"]) await expect(btn(page, n)).toHaveCount(0);
});

test("세기: 빈칸으로 시작하고, 빈칸과 0을 구분하고, 두 번 눌러도 한 번만 보낸다", async ({ page }) => {
  const { sent } = await setup(page);
  await open(page);
  let release = () => {};
  await page.route("**/pickup-waybills/71/count", async (r) => {
    sent.push({ method: "POST", path: "count", body: r.request().postDataJSON() });
    await new Promise<void>((ok) => (release = ok));
    await json(r, {});
  });
  await btn(page, "수량 세기").click();
  const d = dialog(page), save = d.getByRole("button", { name: /저장|처리 중/ });
  const cell = (n: string) => d.getByRole("textbox", { name: n });
  await expect(cell("울 코트 · 블랙 / M 센 수량")).toHaveValue("");
  await cell("울 코트 · 블랙 / M 센 수량").fill("1");
  await cell("울 코트 · 블랙 / M 훼손 수량").fill("2");
  await cell("니트 · 블랙 / M 센 수량").fill("0");
  await expect(save).toBeDisabled();
  await cell("니트 · 블랙 / M 훼손 수량").fill("0");
  await expect(save).toBeDisabled();   // 훼손 2 > 센 수량 1
  await cell("울 코트 · 블랙 / M 훼손 수량").fill("1");
  await save.dblclick();
  await expect(save).toBeDisabled();
  await cell("울 코트 · 블랙 / M 센 수량").press("Enter");
  release();
  await expect(page.getByRole("status").filter({ hasText: "센 수량을 저장했습니다." })).toBeVisible();
  expect(sent).toHaveLength(1);
  expect(sent[0].body).toEqual({ methodCd: "BARCODE_SCAN", rowVersion: 5, lines: [{ pickupRequestItemId: 1, countedQty: 1, damagedQty: 1 }, { pickupRequestItemId: 2, countedQty: 0, damagedQty: 0 }] });
});

test("세기 충돌: 409면 창과 쓴 값은 남고, 남이 센 결과를 보이고, 덮어쓰지 못한다", async ({ page }) => {
  let now: object = base;
  await setup(page, WRITE, () => now);
  await open(page);
  await page.route("**/pickup-waybills/71/count", (r) => {
    now = { ...base, boxes: [box(71, "600000000001", [line(1, { COUNTED_QTY: 2 }), line(2, { COUNTED_QTY: 1 })], { COUNT: "이미 셌습니다." }, { ROW_VER: 6 })] };
    return json(r, { code: "ROW_VERSION_CONFLICT" }, 409);
  });
  await btn(page, "수량 세기").click();
  const d = dialog(page);
  for (const t of await d.getByRole("textbox").all()) await t.fill("0");
  await d.getByRole("button", { name: "저장" }).click();
  await expect(d.getByRole("alert")).toContainText("다른 사람이 먼저 바꿨습니다");
  await expect(d.getByRole("status")).toContainText("먼저 셌습니다");
  await expect(d.getByRole("textbox").first()).toHaveValue("0");
  await expect(d.getByRole("button", { name: "저장" })).toBeDisabled();
});

test("충돌 뒤 다시: 정정 창은 쓴 까닭을 남기고 새 행 버전으로 보낸다", async ({ page }) => {
  let ver = 3;
  const { sent } = await setup(page, WRITE, () => ({ ...base, boxes: [box(71, "600000000001", [line(1, { COUNTED_QTY: 1, SHORTAGE_QTY: 1, ROW_VER: ver, actions: { CORRECT: null, RESOLVE: null } })], {})] }));
  let first = true;
  await page.route("**/count-correction", (r) => {
    if (!first) return r.fallback();
    first = false;
    ver = 8;
    return json(r, { code: "ROW_VERSION_CONFLICT" }, 409);
  });
  await open(page);
  await btn(page, "센 수량 정정").click();
  const d = dialog(page), ok = d.getByRole("button", { name: "정정", exact: true });
  await d.getByRole("textbox", { name: "바른 수량" }).fill("1");
  await d.getByRole("textbox", { name: "까닭 (필수)" }).fill("다시 셈");
  await expect(ok).toBeDisabled();   // 지금 값과 같음
  await d.getByRole("textbox", { name: "바른 수량" }).fill("2");
  const reread = page.waitForResponse((x) => x.url().endsWith("/pickup-requests/123"));
  await ok.click();
  await reread;
  await expect(d.getByRole("textbox", { name: "까닭 (필수)" })).toHaveValue("다시 셈");
  await ok.click();
  await expect(d).toHaveCount(0);
  expect(sent).toEqual([{ method: "POST", path: "/api/admin/pickup-waybills/71/items/1/count-correction", body: { countedQty: 2, reason: "다시 셈", rowVersion: 8 } }]);
});

test("차이 확정: 세 까닭의 합계가 부족과 같아야 보낸다", async ({ page }) => {
  const { sent } = await setup(page, WRITE, () => ({ ...base, boxes: [box(71, "600000000001", [line(1, { COUNTED_QTY: 0, SHORTAGE_QTY: 2, ROW_VER: 3, actions: { RESOLVE: null } })], {})] }));
  await open(page);
  await btn(page, "차이 확정").click();
  const d = dialog(page), ok = d.getByRole("button", { name: "확정", exact: true });
  await d.getByRole("textbox", { name: "택배사 분실" }).fill("1");
  await d.getByRole("textbox", { name: "고객 미동봉" }).fill("0");
  await d.getByRole("textbox", { name: "다른 박스에서 나옴" }).fill("0");
  await expect(d.getByRole("status")).toContainText("합계가 부족 수량과 같아야");
  await expect(ok).toBeDisabled();
  await d.getByRole("textbox", { name: "다른 박스에서 나옴" }).fill("1");
  await ok.click();
  await expect(d).toHaveCount(0);
  expect(sent[0].body).toEqual({ courierLostQty: 1, notPackedQty: 0, otherBoxQty: 1, reason: null, rowVersion: 3 });
});

test("차이 확정: 철회한 상품이면 따로 보이고, 판단 근거를 적어야 보낸다", async ({ page }) => {
  const lines = [line(1, { WITHDRAWN_YN: "Y", COUNTED_QTY: 0, SHORTAGE_QTY: 2, ROW_VER: 3, actions: { RESOLVE: null } }), line(2)];
  const { sent } = await setup(page, WRITE, () => ({ ...base, items: [item(1, "울 코트")], boxes: [box(71, "600000000001", lines, {})] }));
  await open(page);
  await expect(page.getByRole("region", { name: "박스 600000000001 상품" }).getByText("철회한 상품")).toHaveCount(1);
  await btn(page, "차이 확정").click();
  const d = dialog(page), ok = d.getByRole("button", { name: "확정", exact: true });
  await d.getByRole("textbox", { name: "택배사 분실" }).fill("2");
  await d.getByRole("textbox", { name: "고객 미동봉" }).fill("0");
  await d.getByRole("textbox", { name: "다른 박스에서 나옴" }).fill("0");
  await expect(ok).toBeDisabled();
  await d.getByRole("textbox", { name: "판단 근거 (필수)" }).fill("집화 사진에 상품이 보임");
  await ok.click();
  await expect(d).toHaveCount(0);
  expect(sent[0].body).toMatchObject({ courierLostQty: 2, reason: "집화 사진에 상품이 보임" });
});

test("접수: 접수할 수 있는 수량을 넘지 못하고, 답이 없으면 다시 접수하지 말라고 한다", async ({ page }) => {
  let pending = false;
  const { sent } = await setup(page, WRITE, () => ({ ...base, boxes: [], pickups: pending ? base.pickups : [], items: [item(1, "울 코트", { BOOKABLE_QTY: 2 })],
    request: { ...base.request, PICKUP_REQUEST_STATUS_CD: "PICKUP_READY", RESULT_PENDING_YN: pending ? "Y" : "N" }, actions: pending ? { BOOK: "접수 결과를 확인하는 중입니다.", CHECK_RESULT: null } : { BOOK: null } }));
  await page.route("**/api/admin/pickups", (r) => {
    sent.push({ method: "POST", path: "book", body: r.request().postDataJSON() });
    pending = true;
    return json(r, { pickupId: 7, resultPending: true, courierBookingNo: null, scheduledVisitDt: null, trackingNos: [] }, 201);
  });
  await open(page);
  await btn(page, "택배 접수").click();
  const d = dialog(page), ok = d.getByRole("button", { name: "접수", exact: true });
  await btn(page, "박스 더하기").click();
  await d.getByRole("textbox", { name: "박스 2 울 코트 · 블랙 / M" }).fill("1");
  await expect(d.getByRole("alert")).toContainText("접수할 수 있는 수량보다 많습니다");
  await expect(ok).toBeDisabled();
  await d.getByRole("textbox", { name: "박스 1 울 코트 · 블랙 / M" }).fill("1");
  await ok.click();
  await expect(page.getByRole("status").filter({ hasText: "다시 접수하지 마세요" })).toBeVisible();
  await expect(btn(page, "택배 접수")).toBeDisabled();
  await expect(btn(page, "접수 결과 확인")).toBeEnabled();
  const one = { boxSizeCd: "MEDIUM", lines: [{ pickupRequestItemId: 1, qty: 1 }] };
  expect(sent[0].body).toEqual({ pickupRequestIds: [123], boxes: [one, one] });
});

test("취소와 재접수 한도: 회수 취소는 사유와 확인을 받고, 한도를 다 쓰면 까닭을 적어야 접수한다", async ({ page }) => {
  const { sent } = await setup(page, WRITE, () => ({ ...base, boxes: [], pickups: [], items: [item(1, "울 코트", { BOOKABLE_QTY: 1 })], actions: { CANCEL: null, BOOK: null } }));
  await page.route("**/api/admin/pickups", (r) => {
    const body = r.request().postDataJSON();
    sent.push({ method: "POST", path: "book", body });
    return body.overLimitReason ? json(r, { pickupId: 9, resultPending: false, courierBookingNo: "B1", scheduledVisitDt: "2026-12-28", trackingNos: ["600000000009"] }, 201) : json(r, { code: "PICKUP_RETRY_LIMIT", detail: "다시 접수할 수 있는 수를 모두 썼습니다." }, 409);
  });
  await open(page);
  await btn(page, "택배 접수").click();
  const d = dialog(page), ok = d.getByRole("button", { name: "접수", exact: true });
  await ok.click();
  await expect(ok).toBeDisabled();
  await d.getByRole("textbox", { name: "그래도 접수하는 까닭 (필수)" }).fill("고객과 날짜를 다시 정함");
  await ok.click();
  await expect(d).toHaveCount(0);
  expect(sent.map((x) => x.body.overLimitReason)).toEqual([undefined, "고객과 날짜를 다시 정함"]);
  await btn(page, "회수 취소").click();
  await d.getByRole("textbox", { name: "까닭 (필수)" }).fill("고객 요청");
  await d.getByRole("combobox", { name: "취소 사유 (필수)" }).click();
  await page.getByRole("option", { name: "고객이 직접 보내기로 함" }).click();
  const cancel = d.getByRole("button", { name: "되돌릴 수 없게 취소" });
  await expect(cancel).toBeDisabled();
  await d.getByRole("checkbox", { name: /다시 회수할 수 없다는 것을 확인/ }).check();
  await cancel.click();
  await expect(d).toHaveCount(0);
  expect(sent.at(-1)!.body).toMatchObject({ reasonCd: "CUSTOMER_SEND", reasonDesc: "고객 요청" });
});

test("초과 처리와 도착 입력: 고르고 적어야 보낸다", async ({ page }) => {
  const { sent } = await setup(page, WRITE, () => ({ ...base, boxes: [box(71, "600000000001", [line(1)], { ARRIVAL: null }, { DELIVERED_AT: null, PICKUP_WAYBILL_STATUS_CD: "IN_TRANSIT" })] }));
  await open(page);
  await expect(page.getByText("집화 시각 모름")).toBeVisible();
  await btn(page, "초과 처리").click();
  const d = dialog(page);
  await expect(d.getByRole("button", { name: "처리", exact: true })).toBeDisabled();
  await d.getByRole("radio", { name: "고객에게 반송" }).check();
  await d.getByRole("button", { name: "처리", exact: true }).click();
  await expect(d).toHaveCount(0);
  await btn(page, "도착 입력").click();
  await d.getByLabel("도착 일시 (필수)").fill("2026-12-24T09:10");
  await expect(d.getByRole("button", { name: "도착 입력" })).toBeDisabled();
  await d.getByRole("textbox", { name: /무엇을 보고/ }).fill("인수증");
  await d.getByRole("button", { name: "도착 입력" }).click();
  await expect(d).toHaveCount(0);
  expect(sent.map((x) => x.body)).toEqual([{ handlingCd: "RETURN_TO_CUSTOMER", rowVersion: 9 }, { arrivedAt: "2026-12-24T09:10:00", basis: "인수증", rowVersion: 5 }]);
});

for (const [name, go] of [
  ["목록", async (page: Page) => { await page.goto(`${ADMIN}/pickups`); await expect(page.getByRole("row", { name: /#123/ })).toBeVisible(); }],
  ["상세", async (page: Page) => { await open(page); await expect(page.getByRole("article")).toBeVisible(); }],
  ["세기 창", async (page: Page) => { await open(page); await btn(page, "수량 세기").click(); await expect(dialog(page)).toBeVisible(); }],
] as [string, (p: Page) => Promise<void>][])
  test(`접근성과 폭: ${name}에 위반이 없고 쪽이 옆으로 넘치지 않는다`, async ({ page }) => {
    await setup(page);
    await go(page);
    const r = await new AxeBuilder({ page }).withTags(["wcag2a", "wcag2aa", "wcag21a", "wcag21aa"]).analyze();
    expect(r.violations.map((v) => `${v.id}: ${v.nodes.map((n) => n.target).join(" | ")}`)).toEqual([]);
    expect(await page.evaluate(() => document.documentElement.scrollWidth - innerWidth)).toBeLessThanOrEqual(0);
    await page.screenshot({ path: test.info().outputPath("shot.png"), fullPage: name !== "세기 창" });
  });
