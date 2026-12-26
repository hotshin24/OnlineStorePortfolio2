import { type Page } from "@playwright/test";
import { choose, dialog, expect, test } from "../../lib/adminFixtures";


// 운영자재를 실제 서버로 잇는다 (30번): 품목 등록 → 창고에 놓기 → 구매 예정과 나눠 받기 → 실사 → 부산으로 보내고 일부 분실 → 폐기. 마지막에 화면, 재고 칸, 원장 합계가 같은지 관리자 API로 따로 읽는다.
const PDF = { name: "waste.pdf", mimeType: "application/pdf", buffer: Buffer.from("%PDF-1.4\n1 0 obj<<>>endobj\ntrailer<<>>\n%%EOF\n") };
const kst = (days = 0, length = 10) => new Date(Date.now() + 9 * 3_600_000 + days * 86_400_000).toISOString().slice(0, length);
const btn = (page: Page, name: string) => page.getByRole("button", { name, exact: true });
const said = (page: Page, text: string | RegExp) => expect(page.getByRole("status").filter({ hasText: text })).toBeVisible();

// 근거: inv_content.py IC-46 A·IC-497 A — 기초 재고와 각 수불을 원장에 남기고 현재고와 합계가 같아야 한다.
test("운영자재: 등록부터 폐기까지 이어지고 화면의 수량이 원장의 합계와 같다", async ({ page, admin }, testInfo) => {
  test.setTimeout(240_000);
  const name = `화면시험 테이프 ${`${Date.now().toString(36)}${Math.random().toString(36).slice(2, 7)}`}`;
  await page.goto("/supply-items");
  await btn(page, "품목 등록").click();
  let d = dialog(page, "품목 등록");
  await d.getByLabel("이름").fill(name);
  await choose(d.getByRole("combobox", { name: "종류" }), "TAPE");
  await choose(d.getByRole("combobox", { name: "재고를 세는 단위" }), "PIECE");
  await d.getByRole("button", { name: "저장" }).click();
  await expect(d).toBeHidden();
  const items = await admin.call<{ supplyItemId: number; supplyItemCd: string; useYn: string }[]>("GET", `/api/admin/supply-items?q=${encodeURIComponent(name)}`);
  const item = items[0];
  expect(items).toHaveLength(1);
  const row = [String(item.supplyItemId), item.supplyItemCd, item.useYn];
  const warehouses = await admin.call<{ warehouseId: number; warehouseNm: string }[]>("GET", "/api/admin/warehouses");
  const from = warehouses.find(x => x.warehouseNm.includes("이천"))!;
  const to = warehouses.find(x => x.warehouseNm.includes("부산"))!;
  expect(from).toBeTruthy(); expect(to).toBeTruthy();
  expect(row, "저장한 품목이 API 재조회에 없음").toBeTruthy();
  if (row[2] === "N") {
    await page.goto(`/supply-items?id=${row[0]}`);
    await btn(page, "사용 시작").click();
    await dialog(page, "사용 시작").getByRole("button", { name: "사용 시작" }).click();
    await expect(dialog(page, "사용 시작")).toBeHidden();
  }

  await page.goto("/supply-stocks");
  await btn(page, "창고에 품목 놓기").click();
  d = dialog(page, "창고에 품목 놓기");
  await choose(d.getByRole("combobox", { name: "창고" }), String(from.warehouseId));
  await choose(d.getByRole("combobox", { name: "품목 (사용 중인 것만)" }), row[0]);
  await d.getByLabel("지금 있는 수량").fill("50");
  await d.getByLabel("이보다 적으면 사야 하는 수량 (있으면)").fill("80");
  await d.getByRole("button", { name: "저장" }).click();
  await expect(d).toBeHidden();
  await expect(page.getByRole("row").filter({ hasText: name })).toContainText("부족");
  await page.getByRole("link", { name: new RegExp(name) }).click();
  const stockUrl = new URL(page.url()).pathname, stockId = stockUrl.split("/").pop();

  // 구매: 100개를 사서 60개만 먼저 온다
  await btn(page, "구매 예정 적기").click();
  d = dialog(page, "구매 예정 적기");
  await d.getByLabel("사는 수량").fill("100");
  await d.getByLabel("들어올 날").fill(kst(3));
  await d.getByRole("button", { name: "저장" }).click();
  await said(page, "구매 예정을 적었습니다.");
  await page.goto("/supply-purchases");
  await page.getByRole("row").filter({ hasText: name }).getByRole("link").first().click();
  await btn(page, "받은 수량 적기").click();
  d = dialog(page, "받은 수량 적기");
  await d.getByLabel("이번에 받은 수량").fill("60");
  const receiptResponse = page.waitForResponse(r => r.request().method() === "POST" && /\/api\/admin\/supply-purchases\/\d+\/receipts$/.test(new URL(r.url()).pathname));
  await d.getByRole("button", { name: "받기" }).click();
  const received = await receiptResponse;
  const responseText = await received.text();
  await testInfo.attach("부분입고 응답", { body: JSON.stringify({ status: received.status(), body: responseText }), contentType: "application/json" });
  expect(received.ok(), responseText).toBe(true);
  // 근거: inv_content.py IC-46 A·IC-49 C — 부분 입고 60개를 응답과 독립 재조회에서 확인한다.
  expect(JSON.parse(responseText).receivedQty).toBe(60);
  const purchasePath = new URL(received.url()).pathname.replace(/\/receipts$/, "");
  expect((await admin.call<{ receivedQty: number }>("GET", purchasePath)).receivedQty).toBe(60);
  await expect(page.getByText("40개", { exact: true })).toBeVisible();   // 남은 수량

  // 근거: inv_content.py IC-46 A·IC-49 C — 부분 입고한 60개만 현재고와 원장에 반영한다.
  const receivedStocks = await admin.call<{ supplyStockId: number; normalQty: number }[]>("GET", "/api/admin/supply-stocks");
  expect(receivedStocks.find(x => String(x.supplyStockId) === stockId)?.normalQty).toBe(110);
  const receivedLedger = await admin.call<{ normalDeltaQty: number }[]>("GET", `/api/admin/supply-stocks/${stockId}/ledgers`);
  expect(receivedLedger.reduce((sum, x) => sum + x.normalDeltaQty, 0)).toBe(110);

  await said(page, "60개를 받아 재고에 더했습니다.");

  // 실사: 110개인 장부를 세어 보니 105개
  await page.goto(stockUrl);
  await btn(page, "실사").click();
  d = dialog(page, "실사");
  await d.getByLabel("센 수량").fill("105");
  await choose(d.getByRole("combobox", { name: "까닭" }), "LOSS");
  await d.getByLabel("설명 (필수)").fill("다섯 개 모자람");
  await d.getByRole("button", { name: "조정", exact: true }).click();
  await said(page, "장부를 -5 고쳤습니다.");

  // 부산으로 30개를 보내 28개가 오고 2개는 분실
  await btn(page, "다른 창고로 보내기").click();
  d = dialog(page, "다른 창고로 보내기");
  await choose(d.getByRole("combobox", { name: "받는 창고" }), String(to.warehouseId));
  await d.getByLabel("보내는 수량").fill("30");
  await d.getByRole("button", { name: "보내기" }).click();
  await expect(d).toBeHidden();
  const ledgers = await admin.call<{ stockTransferNo: string | null }[]>("GET", `/api/admin/supply-stocks/${stockId}/ledgers`);
  const no = ledgers.find(x => x.stockTransferNo)?.stockTransferNo;
  expect(no).toBeTruthy();
  await page.goto(`/supply-transfers/${no}`);
  await btn(page, "도착 받기").click();
  d = dialog(page, "도착 받기");
  await d.getByLabel("받은 수량").fill("28");
  await d.getByRole("button", { name: "받기" }).click();
  await said(page, "28개를 받았습니다.");
  await btn(page, "나머지를 분실로 정리").click();
  d = dialog(page, "나머지를 분실로 정리");
  await d.getByLabel("까닭 (필수)").fill("상자가 찢어져 옴");
  await d.getByRole("button", { name: "분실로 정리" }).click();
  await said(page, "2개를 분실로 정리했습니다.");

  // 폐기: 요청한 사람(이천 물류)과 승인하는 사람(최고 관리자)이 다르다
  await page.goto(stockUrl);
  await btn(page, "폐기").click();
  d = dialog(page, "폐기");
  await d.getByLabel("폐기한 수량").fill("5");
  await d.getByLabel("까닭 (필수)").fill("젖어서 못 씀");
  const users = await admin.call<{ adminUserId: number; loginId: string }[]>("GET", "/api/admin/admin-users");
  const who = String(users.find(x => x.loginId === "wh.ich")!.adminUserId);
  await choose(d.getByRole("combobox", { name: /요청 관리자/ }), who);
  await d.getByLabel(/폐기 확인서/).setInputFiles(PDF);
  await d.getByRole("button", { name: "승인하고 폐기" }).click();
  await said(page, "남은 수량 70");

  const stocks = (await admin.call<{ supplyItemId: number; supplyStockId: number; warehouseId: number; normalQty: number }[]>("GET", "/api/admin/supply-stocks")).filter(x => x.supplyItemId === item.supplyItemId);
  expect(stocks.map(x => [x.warehouseId, x.normalQty]).sort((a,b) => a[0]-b[0])).toEqual([[from.warehouseId, 70], [to.warehouseId, 28]].sort((a,b) => a[0]-b[0]));
  for (const stock of stocks) {
    const ledger = await admin.call<{ normalDeltaQty: number }[]>("GET", `/api/admin/supply-stocks/${stock.supplyStockId}/ledgers`);
    expect(ledger.reduce((sum, x) => sum + x.normalDeltaQty, 0)).toBe(stock.normalQty);
  }
  await page.goto("/supply-stocks");
  const cells = page.getByRole("row").filter({ hasText: name });
  await expect(cells.filter({ hasText: "이천" })).toContainText("70");
  await expect(cells.filter({ hasText: "부산" })).toContainText("28");
  await expect(page.getByText(/undefined|NaN/)).toHaveCount(0);
});
