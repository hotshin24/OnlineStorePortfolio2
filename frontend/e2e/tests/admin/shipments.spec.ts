import { type Page } from "@playwright/test";
import { dialog, expect, test, choose } from "../../lib/adminFixtures";

// 관리자 04 출고·배송 (IM-576~IM-580)과 관리자 24 출발 전 되돌리기 (IM-807~IM-812): 작업 5단계·배송 완료·미수령·재발송·되돌림·피킹 결품·취소·재발번.

const step = (page: Page, name: string) => page.getByRole("region", { name: "출고 작업" }).getByRole("button", { name, exact: true });
const waybills = (page: Page) => page.getByRole("region", { name: "출고·운송장" });
const boxRow = (page: Page, trackingNo: string) => waybills(page).getByRole("row").filter({ hasText: trackingNo });
const DELIVER = { name: "배송 완료 입력", exact: true };
const ok = async (page: Page, title: string, okText: string) => {
  const d = dialog(page, title);
  await d.getByRole("button", { name: okText, exact: true }).click();
  await expect(d).toBeHidden();
};

/** 화면으로 작업 지시 → 출고 생성·첫 박스 → 포장 확인 (출발 대기까지) */
async function packOnScreen(page: Page) {
  await step(page, "작업 지시").click();
  await ok(page, "작업 지시", "작업 지시");
  await step(page, "출고 생성·첫 박스").click();
  const box = dialog(page, "출고 생성 · 첫 박스 송장 발번");
  await choose(box.getByRole("combobox", { name: "박스 크기 (실제 쓴 박스)" }), "MEDIUM");
  await ok(page, "출고 생성 · 첫 박스 송장 발번", "출고 생성 · 송장 발번");
  await waybills(page).getByRole("button", { name: "포장 확인" }).click();
  await ok(page, "포장 확인", "포장 확인");
}

test("출고 작업 5단계를 화면으로: 작업 지시 → 박스 → 포장 확인 → 출발 확정 → 배송 완료 입력", async ({ page, shop, admin }) => {
  test.setTimeout(240_000);
  const no = await shop.order();
  await admin.issueContract(no);
  await page.goto(`/shipments/${await admin.requestIdOf(no)}`);
  await expect(page.getByRole("heading", { level: 1 })).toContainText("출고 대기");
  await packOnScreen(page);
  await step(page, "출발 확정").click();
  await ok(page, "출발 확정", "출발 확정");
  await expect(page.getByRole("heading", { level: 1 })).toContainText("출고 완료");
  await page.waitForTimeout(1100);   // 배송 완료 일시는 출고 일시 이후 (초 단위)
  await waybills(page).getByRole("button", { name: "배송 완료 입력" }).click();
  const d = dialog(page, "배송 완료 입력");
  await d.getByRole("textbox").last().fill("화면 테스트 배송 완료");
  await ok(page, "배송 완료 입력", "배송 완료");
  await expect(waybills(page).getByRole("row").nth(1)).toContainText("배송 완료");
  // 근거: dlv_content.py DC-152 A, C34-003 1항 — 배송 완료 입력은 고객 주문 상품 재조회에도 반영된다.
  await page.reload();
  await expect(waybills(page).getByRole("row").nth(1)).toContainText("배송 완료");
  const response = await shop.customer.get(`/api/members/orders/${no}`, { headers: { "X-Sales-Channel": "PC", Authorization: `Bearer ${shop.member.token}` } });
  expect(response.ok()).toBe(true);
  const detail = await response.json();
  expect(detail.items).toHaveLength(1);
  expect(detail.items[0].orderItemStatusCd).toBe("DELIVERED");
  expect(detail.items[0].deliveredAt).toEqual(expect.any(String));
});

// STB-94: 서버는 박스를 만들었는데 답만 끊긴 경우. 창이 새 행 버전을 받아 다시 보내면 박스가 하나 더 생긴다
test("송장 발번 답이 끊긴 뒤 같은 창에서 다시 눌러도 박스는 하나", async ({ page, shop, admin }) => {
  test.setTimeout(240_000);
  const no = await shop.order(true, 2);
  await admin.issueContract(no);
  const req = await admin.requestIdOf(no);
  await page.goto(`/shipments/${req}`);
  await step(page, "작업 지시").click();
  await ok(page, "작업 지시", "작업 지시");
  const sent: { lines: { rowVer: number }[] }[] = [];
  await page.route("**/api/admin/shipments/*/waybills", async (route) => {
    sent.push(route.request().postDataJSON());
    if (sent.length > 1) return route.continue();
    expect((await route.fetch()).status()).toBe(201);   // 서버는 처리함
    await route.abort();                                // 화면은 답을 받지 못함
  });
  await step(page, "출고 생성·첫 박스").click();
  const d = page.getByRole("dialog");
  await d.getByRole("table").getByRole("spinbutton").or(d.getByRole("table").getByRole("textbox")).first().fill("1");
  const reread = page.waitForResponse((r) => r.request().method() === "GET" && new URL(r.url()).pathname === `/api/admin/shipments/${req}`);
  await d.getByRole("button", { name: "출고 생성 · 송장 발번", exact: true }).click();
  await reread;   // 상세를 다시 읽어 새 행 버전이 온 뒤
  await expect(d.getByRole("alert")).toBeVisible();
  await d.getByRole("button", { name: "다시 발번", exact: true }).click();
  await expect(d.getByRole("alert")).toContainText("이 창을 닫고 확인");
  expect(sent).toHaveLength(2);
  expect(sent[1].lines[0].rowVer).toBe(sent[0].lines[0].rowVer);
  await d.getByRole("button", { name: /^(닫기|취소)$/ }).first().click();
  await expect(waybills(page).getByRole("button", { name: "포장 확인" })).toHaveCount(1);
});

test("미수령 확정 → 출고 누락 재발송, 다른 운송장은 배송 완료 되돌림", async ({ page, shop, admin }) => {
  test.setTimeout(300_000);
  const no = await shop.order();
  await admin.ship(no);
  await admin.deliver(no);
  await page.goto(`/shipments/${await admin.requestIdOf(no)}`);
  await waybills(page).getByRole("button", { name: "미수령 확정" }).click();
  const s = dialog(page, "미수령 확정");
  await s.getByRole("spinbutton", { name: "미수령 수량" }).or(s.getByRole("textbox", { name: "미수령 수량" })).first().fill("1");
  await choose(s.getByRole("combobox", { name: "미수령 원인" }), "WAREHOUSE_OMISSION");   // 출고 누락 재발송은 창고 포장 누락만
  await s.getByRole("textbox", { name: /확인 근거/ }).fill("고객 사진 확인");
  await ok(page, "미수령 확정", "확정");
  // 재발송 창은 누른 때의 운송장 줄로 열리므로 확정이 화면에 다시 읽힌 뒤 누른다 (전에는 WebKit에서 옛 줄로 열려 "미수령 수량이 없습니다")
  await expect(waybills(page)).toContainText("(창고 포장 누락)");
  await waybills(page).getByRole("button", { name: "출고 누락 재발송" }).click();
  const r = dialog(page, "출고 누락 재발송");
  await r.getByRole("spinbutton", { name: "보낼 수량" }).or(r.getByRole("textbox", { name: "보낼 수량" })).first().fill("1");
  await r.getByRole("button", { name: "재발송 요청", exact: true }).click();
  const made = r.getByText(/새 출고 요청 #\d+을 만들었습니다/);
  await expect(made).toBeVisible();
  const newId = (await made.textContent())!.match(/#(\d+)/)![1];
  await r.getByRole("link", { name: "새 요청 열기" }).click();
  await expect(page.getByRole("heading", { level: 1 })).toContainText(`출고 요청 #${newId} 출고 대기`);

  const no2 = await shop.order();
  await admin.ship(no2);
  await admin.deliver(no2);
  await page.goto(`/shipments/${await admin.requestIdOf(no2)}`);
  await waybills(page).getByRole("button", { name: "되돌림" }).click();
  await dialog(page, "배송 완료 되돌림").getByRole("textbox", { name: "되돌리는 사유 (필수)" }).fill("잘못 입력");
  await ok(page, "배송 완료 되돌림", "되돌림");
  await expect(waybills(page).getByRole("button", { name: "배송 완료 입력" })).toBeVisible();
});

test("피킹 결품: 작업 지시 뒤 결품 수량·통지 번호로 처리", async ({ page, shop, admin }) => {
  test.setTimeout(240_000);
  const no = await shop.order();
  await admin.issueContract(no);
  const req = await admin.requestIdOf(no);
  await page.goto(`/shipments/${req}`);
  await step(page, "작업 지시").click();
  await ok(page, "작업 지시", "작업 지시");
  // 근거: IM-81 A·C34-024 p1 — 사은품 행과 구분해 주문 SKU의 결품만 처리한다.
  const detail = await admin.call<{ items: { SKU_NO: string | null }[] }>("GET", `/api/admin/shipments/${req}`, undefined, admin.reason);
  const skuNo = detail.items.find(i => i.SKU_NO)?.SKU_NO;
  expect(skuNo, "주문 SKU 자료 필요").toBeTruthy();
  await page.getByRole("region", { name: "요청 상품" }).getByRole("row").filter({ hasText: skuNo! }).getByRole("button", { name: "피킹 결품" }).click();
  const d = dialog(page, "피킹 결품");
  await d.getByLabel("결품 수량").fill("1");
  await d.getByLabel("결품 통지 번호 (영문·숫자 8~40자)").fill(`E2E${Date.now()}`);
  await ok(page, "피킹 결품", "결품 처리");
  await expect(page.getByRole("heading", { level: 1 })).toContainText("취소");
});

test("피킹 결품 뒤 다시 찾아도 없으면 닫고, 재고는 한 번만 줄어 있다 (STB-121)", async ({ page, shop, admin }) => {
  test.setTimeout(240_000);
  const no = await shop.order();
  await admin.issueContract(no);
  const req = await admin.requestIdOf(no);
  await admin.call("POST", `/api/admin/shipment-requests/${req}/release`);
  type Ex = { stockExceptionId: number; pickShortageQty: number; targetStockId: number; normalQty: number; stockExceptionStatusCd: string };
  const list = async () => { const r = await admin.call<Ex[] | { items: Ex[] }>("GET", "/api/admin/stock-exceptions?status=CHECKING&size=100"); return Array.isArray(r) ? r : r.items; };
  const seen = new Map((await list()).map((e) => [e.stockExceptionId, e.pickShortageQty]));
  await page.goto(`/shipments/${req}`);
  // 근거: IM-81 A·C34-024 p1 — 사은품 행과 구분해 주문 SKU의 결품만 처리한다.
  const detail = await admin.call<{ items: { SKU_NO: string | null }[] }>("GET", `/api/admin/shipments/${req}`, undefined, admin.reason);
  const skuNo = detail.items.find(i => i.SKU_NO)?.SKU_NO;
  expect(skuNo, "주문 SKU 자료 필요").toBeTruthy();
  await page.getByRole("region", { name: "요청 상품" }).getByRole("row").filter({ hasText: skuNo! }).getByRole("button", { name: "피킹 결품" }).click();
  const d = dialog(page, "피킹 결품");
  await d.getByLabel("결품 수량").fill("1");
  await d.getByLabel("결품 통지 번호 (영문·숫자 8~40자)").fill(`E2E${Date.now()}`);
  await ok(page, "피킹 결품", "결품 처리");
  await expect.poll(async () => (await list()).some((e) => e.pickShortageQty > (seen.get(e.stockExceptionId) ?? 0))).toBe(true);
  const ex = (await list()).find((e) => e.pickShortageQty > (seen.get(e.stockExceptionId) ?? 0))!;
  await page.goto(`/stock-exceptions/${ex.stockExceptionId}`);
  await page.getByRole("button", { name: "못 찾음, 닫기" }).click();
  const c = dialog(page, "못 찾은 결품 닫기");
  await c.getByLabel(/^확인한 위치/).fill("A-01-02, 반품 대기 구역");
  await c.getByLabel(/^어떻게 찾아봤고/).fill("두 번 찾아도 없음");
  await ok(page, "못 찾은 결품 닫기", `결품 ${ex.pickShortageQty}장 닫기`);
  await expect(page.getByRole("heading", { level: 1 })).toContainText("조정 완료");
  await expect(page.getByRole("region", { name: "처리 내용" })).toContainText("[위치 A-01-02, 반품 대기 구역]");
  const after = await admin.call<Ex>("GET", `/api/admin/stock-exceptions/${ex.stockExceptionId}`);
  expect(after.normalQty).toBe(ex.normalQty);   // 닫아도 재고는 더 줄지 않음
});

test("출발 전 되돌리기: 송장 재발번 → 취소 요청 → 철회 → 취소 요청 → 확정(창고 작업도 취소)", async ({ page, shop, admin }) => {
  test.setTimeout(240_000);
  const no = await shop.order();
  await admin.issueContract(no);
  await page.goto(`/shipments/${await admin.requestIdOf(no)}`);
  await packOnScreen(page);
  const first = (await waybills(page).getByRole("row").nth(1).textContent()) ?? "";

  await waybills(page).getByRole("button", { name: "송장 재발번" }).click();
  const re = dialog(page, "송장 재발번");
  await re.getByRole("textbox").last().fill("송장 훼손");
  await ok(page, "송장 재발번", "송장 재발번");
  await expect(waybills(page)).toContainText("재발번 ←");   // 새 운송장의 "재발번 ← 이전 송장" (단추 이름 "송장 재발번"과 구분)
  await expect.poll(async () => (await waybills(page).getByRole("row").nth(1).textContent()) ?? "").not.toBe(first);
  // 재발번은 상품 줄을 새 운송장으로 옮겨 취소된 이전 운송장은 요청 상세에 나오지 않고("재발번 ←"로만 표시),
  // 새 운송장은 출발 전이라 배송 완료 입력이 없다 (단추 조건 = 백엔드 허용: 송장 발번 상태 + 출발한 출고)
  expect((await admin.waybillsOf(no)).every((w) => w.SHIPMENT_WAYBILL_STATUS_CD === "WAYBILL_ISSUED")).toBe(true);
  await expect(waybills(page).getByRole("button", DELIVER)).toHaveCount(0);

  await page.getByRole("button", { name: "출발 전 취소 요청" }).click();
  const c = dialog(page, "출발 전 취소 요청");
  await choose(c.getByRole("combobox", { name: "취소 사유" }), { index: 1 });
  await c.getByRole("textbox").last().fill("고객 요청");
  await ok(page, "출발 전 취소 요청", "취소 요청");
  await expect(page.getByText("취소 요청 중").first()).toBeVisible();
  await page.getByRole("button", { name: "요청 철회" }).click();
  await dialog(page, "출발 전 취소 요청 철회").getByRole("textbox").last().fill("고객 철회");
  await ok(page, "출발 전 취소 요청 철회", "요청 철회");

  await page.getByRole("button", { name: "출발 전 취소 요청" }).click();
  await choose(c.getByRole("combobox", { name: "취소 사유" }), { index: 1 });
  await c.getByRole("textbox").last().fill("고객 요청");
  await ok(page, "출발 전 취소 요청", "취소 요청");
  await page.getByRole("button", { name: "취소 확정" }).click();
  const f = dialog(page, "출발 전 취소 확정");
  await f.getByRole("textbox").last().fill("확정");
  await f.getByRole("button", { name: "취소 확정", exact: true }).click();
  await expect(page.getByRole("heading", { level: 1 })).toContainText("출고 대기");
});

test("출고 목록: 미출고·보류·정체 조건과 상세 이동", async ({ page, shop }) => {
  const no = await shop.order();
  await page.goto("/shipments");
  await page.getByRole("textbox", { name: "주문번호" }).fill(no);
  await page.getByRole("button", { name: "검색" }).click();
  const row = page.getByRole("row", { name: new RegExp(no) });
  await expect(row).toContainText("출고 대기");
  await row.getByRole("link").first().click();
  await expect(page.getByRole("heading", { level: 1 })).toContainText("출고 요청");
  await page.goto("/shipments?cancelStalled=true");
  await expect(page.getByRole("checkbox", { name: /취소 확인 지연/ })).toBeChecked();
});

// 당일 출고 마감과 기한 임박 (STB-14, STB-34): 목록, 홈, 대시보드가 같은 정책값을 보인다
test("출고 마감과 기한 임박: 정책값의 시각과 시간이 보이고 목록·홈·대시보드가 같은 값을 쓴다", async ({ page, admin }) => {
  const st = await admin.call<{ cutoffMissedCnt: number; dueSoonHours: number; cutoff: { time: string; shipmentWorkDay: boolean; passed: boolean } }>("GET", "/api/admin/shipments/stall-counts");
  expect(st.cutoff.time).toMatch(/^\d{2}:\d{2}$/);
  await page.goto("/shipments?cutoffMissed=true");
  await expect(page.getByRole("checkbox", { name: `당일 마감 넘김 (${st.cutoff.time})` })).toBeChecked();
  await expect(page.getByRole("checkbox", { name: `기한 임박 (${st.dueSoonHours}시간 안)` })).toBeVisible();
  await expect(page.getByText(st.cutoff.shipmentWorkDay ? (st.cutoff.passed ? `${st.cutoff.time}까지 결제한 오늘 출고분` : `아직 ${st.cutoff.time} 마감 전이라`) : "오늘은 출고 쉬는 날이라")).toBeVisible();
  await page.goto("/");
  await expect(page.getByText(!st.cutoff.shipmentWorkDay ? "오늘은 출고 쉬는 날" : st.cutoff.passed ? /당일 마감 넘김 [\d,]+건/ : `당일 출고 ${st.cutoff.time} 마감 전`)).toBeVisible();
  await page.goto("/dashboards/inventory");
  await expect(page.getByText(`당일 출고 마감 넘김 (${st.cutoff.time})`)).toBeVisible();
  await expect(page.getByText(`출고 기한 임박 (${st.dueSoonHours}시간)`)).toBeVisible();
});

// 관리자 27 출고 확정 무효·출고 일시 정정 (IM-907~IM-909, 백엔드 IM-821~IM-828)
test("출고 일시 정정 → 출고 확정 무효(잘못 확정, 창고 작업도 취소)", async ({ page, shop, admin }) => {
  test.setTimeout(240_000);
  const no = await shop.order();
  await admin.ship(no);
  await page.goto(`/shipments/${await admin.requestIdOf(no)}`);

  await page.getByRole("button", { name: "출고 일시 정정" }).click();
  const t = dialog(page, "출고 일시 정정");
  const at = t.getByLabel("실제 출고 일시");
  const was = await at.inputValue();
  await page.waitForTimeout(1500);   // 정정 값은 지금 이전이어야 함
  const later = new Date(new Date(`${was}+09:00`).getTime() + 1000 + 9 * 3600_000).toISOString().slice(0, 19);   // 1초 뒤 (송장 발급 뒤 ~ 지금)
  await at.fill(later);
  await t.getByRole("textbox", { name: /^사유/ }).fill("실제 집화 시각으로 (화면 테스트)");
  await ok(page, "출고 일시 정정", "정정");
  await expect(page.getByRole("status").filter({ hasText: "출고 일시를" })).toBeVisible();

  await page.getByRole("button", { name: "출고 확정 무효" }).click();
  const v = dialog(page, "출고 확정 무효");
  await choose(v.getByRole("combobox", { name: "무효 사유" }), "WRONG_CONFIRM");
  await expect(v.getByRole("checkbox", { name: /창고 작업도 취소/ })).toBeChecked();   // 잘못 확정이면 처음 켜짐 (IM-909 B)
  await v.getByRole("checkbox", { name: /집화 전인 것을 확인/ }).check();
  await v.getByRole("textbox", { name: /^사유/ }).fill("다른 출고를 잘못 확정함 (화면 테스트)");
  await ok(page, "출고 확정 무효", "무효로");
  await expect(page.getByRole("status").filter({ hasText: "출고 확정을 무효로" })).toContainText("출고 대기로");
  // 무효가 된 출고는 출고 일시가 남아도 송장이 취소돼 배송 완료 입력이 없다 (전에는 보이고 누르면 409)
  await expect(waybills(page)).toContainText("송장 취소");
  await expect(waybills(page).getByRole("button", DELIVER)).toHaveCount(0);
});

test("부분 배송: 두 박스 중 하나 배송 완료 → 일부 배송 완료, 남은 박스만 배송 완료 입력", async ({ page, shop, admin }) => {
  test.setTimeout(240_000);
  const no = await shop.order(true, 2);
  await admin.ship(no, { perUnit: true });
  const [a, b] = await admin.waybillsOf(no);
  expect(b, "박스 두 개").toBeTruthy();
  await admin.deliver(no, [a.SHIPMENT_WAYBILL_ID]);
  await page.goto(`/shipments/${await admin.requestIdOf(no)}`);
  await expect(waybills(page)).toContainText("일부 배송 완료");
  await expect(boxRow(page, a.TRACKING_NO).getByRole("button", DELIVER)).toHaveCount(0);
  await expect(boxRow(page, a.TRACKING_NO).getByRole("button", { name: "되돌림" })).toBeVisible();
  await boxRow(page, b.TRACKING_NO).getByRole("button", DELIVER).click();
  const d = dialog(page, "배송 완료 입력");
  await d.getByRole("textbox").last().fill("화면 테스트 남은 박스 배송 완료");
  await ok(page, "배송 완료 입력", "배송 완료");
  await expect(boxRow(page, b.TRACKING_NO)).toContainText("배송 완료");
  await expect(waybills(page).getByRole("button", DELIVER)).toHaveCount(0);
});

test("박스 하나만 출고 확정 무효: 취소 박스에는 단추가 없고 남은 박스는 배송 완료 입력 가능", async ({ page, shop, admin }) => {
  test.setTimeout(240_000);
  const no = await shop.order(true, 2);
  await admin.ship(no, { perUnit: true });
  const [a, b] = await admin.waybillsOf(no);
  await page.goto(`/shipments/${await admin.requestIdOf(no)}`);
  await page.getByRole("button", { name: "출고 확정 무효" }).click();
  const v = dialog(page, "출고 확정 무효");
  await v.getByRole("checkbox", { name: `송장 ${b.TRACKING_NO}` }).uncheck();   // 처음에는 되돌릴 수 있는 박스가 모두 골라져 있음
  await choose(v.getByRole("combobox", { name: "무효 사유" }), { index: 1 });
  await v.getByRole("checkbox", { name: /집화 전인 것을 확인/ }).check();
  await v.getByRole("textbox", { name: /^사유/ }).fill("박스 하나 상차 누락 (화면 테스트)");
  await ok(page, "출고 확정 무효", "무효로");
  await expect(boxRow(page, a.TRACKING_NO)).toContainText("송장 취소");
  await expect(boxRow(page, a.TRACKING_NO).getByRole("button", DELIVER)).toHaveCount(0);
  await expect(page.getByRole("button", { name: "출고 확정 무효" })).toBeVisible();   // 남은 박스가 있어 출고는 그대로 출발 상태
  await page.waitForTimeout(1100);   // 배송 완료 일시는 출고 일시 이후 (초 단위)
  await boxRow(page, b.TRACKING_NO).getByRole("button", DELIVER).click();
  await dialog(page, "배송 완료 입력").getByRole("textbox").last().fill("화면 테스트 남은 박스 배송 완료");
  await ok(page, "배송 완료 입력", "배송 완료");
  await expect(boxRow(page, b.TRACKING_NO)).toContainText("배송 완료");
});
