import { type Page } from "@playwright/test";
import { pickStyle, type Admin } from "../../lib/admin";
import { choose, dialog, expect, test } from "../../lib/adminFixtures";
import { ADMIN, MD_STATE, QA_STATE } from "../../lib/env";

// 4차 핵심 흐름을 실제 서버로 잇는다 (30번): 협력사 등록 → 거래 시작 → 발주 작성과 결재 올리기(김하늘) → 확정(최고 관리자) → 입고 → 세기 → 완료 → 검수 → 통지 → 대금 지급(김하늘이 만들고 요청, 최고 관리자가 승인).
// 올린 사람과 결재하는 사람이 달라야 해서 김하늘에게 시험 DB 안에서 생산 담당과 재무 담당 역할을 준다. 은행 이체는 하지 않고 증거 PDF도 시험용이다.
const PDF = { name: "file.pdf", mimeType: "application/pdf", buffer: Buffer.from("%PDF-1.4\n1 0 obj<<>>endobj\ntrailer<<>>\n%%EOF\n") };
const PNG = { name: "defect.png", mimeType: "image/png", buffer: Buffer.from("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNk+M9QDwADhgGAWjR9awAAAABJRU5ErkJggg==", "base64") };
/* 관리자 번호는 API에서 찾는다. */ //   // 김하늘(만들고 요청), 박서준(계좌를 전화로 확인)
const kst = (days = 0, length = 10) => new Date(Date.now() + 9 * 3_600_000 + days * 86_400_000).toISOString().slice(0, length);
const btn = (page: Page, name: string) => page.getByRole("button", { name, exact: true });

type OrderStyle = { styleNo: string; manufacturingCountry?: string[]; skus: { skuId: number; skuNo: string; sizeCd: string; colorNm: string }[] };
type Stock = { WAREHOUSE_ID: number; NORMAL_QTY: number; DEFECTIVE_QTY: number; INSPECTION_PENDING_QTY: number };

const stockOf = async (admin: Admin, skuNo: string, warehouseId: number): Promise<Stock> => {
  const p = await admin.call<{ items: Stock[] }>("GET", `/api/admin/stocks?skuNo=${encodeURIComponent(skuNo)}&size=10`);
  const s = p.items.find((x) => Number(x.WAREHOUSE_ID) === warehouseId);
  if (!s) throw new Error(`이천 재고 행 없음 ${skuNo}`);
  return s;
};

// 근거: sou_content.py WC-261 A·WC-236 A·WC-239 A·WC-428 C 및 C34-010 F091~F096 — 처리한 입고·검수·통지·원가·지급 값을 다시 읽는다.
test("협력사 등록부터 검수와 재고까지 한 번에 잇는다", async ({ page, admin, browser }, info) => {
  test.setTimeout(360_000);

  const slot = 20 + ["chromium", "firefox", "webkit"].findIndex((b) => info.project.name.endsWith(b));
  let style: OrderStyle | null = null;
  for (let i = slot; i < slot + 30 && !style; i += 3) {
    const s = await pickStyle(admin, i);
    const o = await admin.call<OrderStyle>("GET", `/api/admin/purchase-orders/styles/${s.STYLE_NO}`);
    if (o.manufacturingCountry?.length && o.skus.length) style = o;
  }
  if (!style) throw new Error("고시 제조국이 있는 상품 없음");
  const sku = style.skus[0], name = `${sku.colorNm} ${sku.sizeCd}`, country = style.manufacturingCountry![0];
  const warehouses = await admin.call<{ warehouseId: number; warehouseNm: string }[]>("GET", "/api/admin/warehouses");
  const warehouseId = warehouses.find(x => x.warehouseNm.includes("이천"))!.warehouseId;
  const before = await stockOf(admin, sku.skuNo, warehouseId);

  let cleanupReceipt: string | undefined, cleanupInspection: string | undefined;
  const contexts: import("@playwright/test").BrowserContext[] = [];
  try {
  // 생산 계획: 요청한 사람과 승인한 사람을 분리하고 승인 결과를 다시 읽는다.
  // 근거: sou_content.py WC-215 A·WC-221 A·C34-014 F092 — 생산 담당 화면 작성과 다른 관리자 화면 승인 후 수량·날짜를 재조회한다.
  const planningCtx = await browser.newContext({ storageState: MD_STATE, baseURL: ADMIN });
  contexts.push(planningCtx);
  const planning = await planningCtx.newPage();
  await planning.goto("/production-plans");
  await btn(planning, "계획 작성").click();
  const form = dialog(planning, "생산 계획 작성");
  await expect(form.getByRole("button", { name: "저장", exact: true })).toBeDisabled();
  await form.getByLabel("품번", { exact: true }).fill(style.styleNo);
  await form.getByLabel("계획 수량 (장)").fill("10");
  await form.getByLabel("목표 입고일").fill(kst(20));
  await form.getByLabel("계획 사유", { exact: true }).fill("실서버 시험");
  await form.getByRole("button", { name: "저장", exact: true }).click();
  await expect(form).toBeHidden();
  await expect(planning).toHaveURL(/production-plans\/\d+$/);
  const planId = new URL(planning.url()).pathname.split("/").pop()!;
  await page.goto(`/production-plans/${planId}`);
  await btn(page, "승인").click();
  const approval = dialog(page, "생산 계획 승인");
  await approval.getByRole("button", { name: "승인", exact: true }).click();
  await expect(approval).toBeHidden();
  await page.reload();
  await expect(page.locator("main")).toContainText(style.styleNo);
  const reread = await admin.call<{ approvedAt: string; plannedQty: number; targetInboundDt: string }>("GET", `/api/admin/production-plans/${planId}`);
  expect(reread.approvedAt).toBeTruthy(); expect(reread.plannedQty).toBe(10);
  expect(reread.targetInboundDt.slice(0, 10)).toBe(kst(20));
  await planningCtx.close();

  // 김하늘: 협력사 등록, 거래 시작, 발주 작성
  const mdCtx = await browser.newContext({ storageState: MD_STATE, baseURL: ADMIN });
  contexts.push(mdCtx);
  const md = await mdCtx.newPage();
  const code = `E2E_${`${Date.now().toString(36)}${Math.random().toString(36).slice(2, 6)}`.toUpperCase()}`, vendor = `화면시험봉제 ${code.slice(-5)}`;
  await md.goto("/suppliers/new");
  await md.getByLabel("업체 코드 (필수)").fill(code);
  await md.getByLabel("업체 이름 (필수)").fill(vendor);
  await md.getByRole("checkbox", { name: "완사입" }).check();
  await choose(md.getByRole("combobox", { name: "기본 생산 방식 (필수)" }), "FOB");
  await choose(md.getByRole("combobox", { name: "생산 국가" }), country);
  await choose(md.getByRole("combobox", { name: "결제 조건 (필수)" }), "MONTH_END");
  await md.getByLabel("지급 일수 (필수)").fill("30");
  await choose(md.getByRole("combobox", { name: "규모 (필수)" }), "SME");
  await md.getByLabel("확인한 날").fill(kst());
  await md.getByLabel("직전 사업연도 매출액 (원)").fill("3200000000");
  await md.getByLabel("이름", { exact: true }).fill("김시험");
  await md.getByLabel("전화", { exact: true }).fill("010-0000-0000");
  await btn(md, "등록").click();
  await expect(md.getByRole("heading", { level: 1 })).toContainText(vendor);
  await btn(md, "상태 바꾸기").click();
  const status = md.getByRole("dialog");
  await choose(status.getByRole("combobox", { name: "새 상태" }), "ACTIVE");
  await status.getByLabel("까닭 (필수)").fill("계약 완료");
  await status.locator("button[type=submit]").click();
  await expect(status).toBeHidden();

  await md.goto("/purchase-orders/new");
  const f = md.getByRole("form", { name: "발주" });
  await choose(f.getByRole("combobox", { name: "협력사 (거래 중인 곳만)" }), new RegExp(vendor));
  await expect(f.getByLabel("지급 일수")).toHaveValue("30");
  await f.getByLabel("품번", { exact: true }).fill(style.styleNo);
  await f.getByRole("button", { name: "상품 찾기" }).click();
  await choose(f.getByRole("combobox", { name: "제조국" }), country);
  await f.getByLabel("납기").fill(kst(20));
  await f.getByLabel(`${name} 수량`).fill("10");
  await f.getByLabel(`${name} 단가`).fill("38000");
  await f.getByLabel("검사 방법과 시기").fill("입고 뒤 10일 안에 전수 검사");
  await f.getByLabel("대금 지급 방법과 기일").fill("월말 마감, 다음 달 말일 계좌 이체");
  await choose(f.getByRole("combobox", { name: "하도급 대금 연동" }), "NOT_LINKED_AGREED");
  await f.getByLabel("미연동 사유 (필수)").fill("주요 원재료 비중이 10% 미만");
  await choose(f.getByRole("combobox", { name: "발급 방법" }), "EMAIL");
  await choose(f.getByRole("combobox", { name: "서명 방법" }), "SEAL");
  await f.locator("input[type=file]").setInputFiles(PDF);
  await f.getByRole("button", { name: "저장하고 결재 올리기" }).click();
  await expect(md.getByText("저장하고 결재를 올렸습니다.")).toBeVisible();
  const orderNo = md.url().split("/").pop()!;
  await expect(btn(md, "발주 확정")).toHaveCount(0);   // 생산 담당은 결재하지 못한다
  await mdCtx.close();

  // 최고 관리자: 확정 → 입고
  await page.goto(`/purchase-orders/${orderNo}`);
  await btn(page, "발주 확정").click();
  await dialog(page, "발주 확정").getByRole("button", { name: "발주 확정" }).click();
  await expect(page.getByText("발주를 확정하고 발주서를 발급했습니다.")).toBeVisible();
  // 생산 공정과 공장 품질 기록도 저장 후 재조회한다.
  type Tracking = { scheduleVer: number | null; defaultSteps: string[]; schedule: { productionStepCd: string; memoCn: string }[]; inspections: { sampleQty: number; defectQty: number }[] };
  const trackPath = `/api/admin/production-tracking/${orderNo}`;
  const tracking = await admin.call<Tracking>("GET", trackPath);
  expect(tracking.defaultSteps.length).toBeGreaterThan(0);
  // 근거: sou_content.py WC-246 A·WC-227 A — 공정과 공장 검품을 화면에 저장한 뒤 원문을 다시 읽는다.
  await btn(page, tracking.schedule.length ? "진행 적기" : "일정 만들기").click();
  const schedule = dialog(page, tracking.schedule.length ? "진행 적기" : "공정 일정 만들기");
  const steps = schedule.locator("fieldset");
  await expect(steps).toHaveCount(tracking.defaultSteps.length);
  for (let i = 0; i < tracking.defaultSteps.length; i++) {
    await steps.nth(i).getByLabel("예정일", { exact: true }).fill(kst(10));
    await steps.nth(i).getByLabel("메모", { exact: true }).fill("공정 실서버 시험");
  }
  await schedule.getByRole("button", { name: "저장", exact: true }).click();
  await expect(schedule).toBeHidden();
  await page.reload();
  await expect(page.getByRole("region", { name: "공정 일정", exact: true })).toContainText("공정 실서버 시험");
  const savedTrack = await admin.call<Tracking>("GET", trackPath);
  expect(savedTrack.schedule).toHaveLength(tracking.defaultSteps.length);
  expect(savedTrack.schedule.every(x => x.memoCn === "공정 실서버 시험")).toBe(true);
  await btn(page, "검품 적기").click();
  const inspection = dialog(page, "공장 검품 적기");
  await choose(inspection.getByRole("combobox", { name: "언제 본 것인가" }), "FINAL");
  await inspection.getByLabel("장소 (있으면)").fill("시험 공장");
  await inspection.getByLabel("검사 수량", { exact: true }).fill("10");
  await inspection.getByLabel("불량 수량", { exact: true }).fill("11");
  await choose(inspection.getByRole("combobox", { name: "판정", exact: true }), "PASSED");
  await expect(inspection.getByRole("button", { name: "저장", exact: true })).toBeDisabled();
  await expect(inspection.getByRole("alert")).toContainText("불량 수량이 검사 수량보다 많습니다");
  await inspection.getByLabel("불량 수량", { exact: true }).fill("0");
  await inspection.getByLabel("AQL 기준 (있으면, 예 2.5)").fill("2.5");
  await inspection.getByLabel("메모", { exact: true }).fill("품질 실서버 시험");
  await inspection.getByRole("button", { name: "저장", exact: true }).click();
  await expect(inspection).toBeHidden();
  await page.reload();
  const quality = await admin.call<Tracking>("GET", trackPath);
  expect(quality.inspections.some(x => x.sampleQty === 10 && x.defectQty === 0)).toBe(true);
  await page.goto(`/purchase-orders/${orderNo}`);
  await expect(page.locator("main")).toContainText("품질 실서버 시험");

  // 근거: sou_content.py WC-237 A·WC-414 A — 한 SKU 10장에 운임 10,000원을 전액 배분하며 부가세 1,000원은 원가에서 뺀다.
  const chargeNo = `운임${Date.now()}`;
  await page.goto("/landed-cost-charges");
  await btn(page, "발주에 청구 등록").click();
  const which = dialog(page, "어느 발주");
  await which.getByLabel("발주 번호", { exact: true }).fill(orderNo);
  await which.getByRole("button", { name: "다음", exact: true }).click();
  const charge = dialog(page, "부대비 청구 등록");
  await choose(charge.getByRole("combobox", { name: "청구한 업체" }), new RegExp(vendor));
  await choose(charge.getByRole("combobox", { name: "비용 종류" }), "DOMESTIC_FREIGHT");
  await charge.getByLabel(/^청구 금액/).fill("10000");
  await charge.getByLabel("부가세 (원)").fill("1000");
  await charge.getByLabel("청구서 번호", { exact: true }).fill(chargeNo);
  await charge.getByRole("button", { name: "등록", exact: true }).click();
  await expect(charge).toBeHidden();
  await page.reload();
  await expect(page.getByRole("row").filter({ hasText: chargeNo })).toContainText("10,000");

  await page.goto("/receipts/new");
  await page.getByRole("checkbox", { name: `${orderNo} ${sku.skuNo}` }).check();
  await page.getByRole("button", { name: "1건으로 입고 시작" }).click();
  await expect(page).toHaveURL(/\/receipts\/RC/);
  const receiptUrl = page.url();
  cleanupReceipt = new URL(receiptUrl).pathname.split("/").pop()!;
  await btn(page, "도착 적기").click();
  await page.getByRole("dialog").getByRole("button", { name: "저장" }).click();
  await page.getByLabel(`${name} 센 수량`).fill("12");   // 10장 예정에 12장
  await btn(page, "센 수량 저장").click();
  await expect(page.getByText("센 수량을 저장했습니다.")).toBeVisible();
  await expect(page.getByRole("article", { name: `처리 대기 ${sku.skuNo}` })).toContainText("2개");
  await btn(page, "입고 완료").click();
  const done = dialog(page, "입고 완료");
  await done.getByLabel("수령증명서 발급 일시").fill(kst(0, 16));
  await done.getByLabel("수령증명서 PDF").setInputFiles(PDF);
  await done.getByRole("button", { name: "입고 완료" }).click();
  await expect(page.getByText(/입고를 완료했습니다/)).toBeVisible();
  const waiting = await stockOf(admin, sku.skuNo, warehouseId);
  expect(waiting.INSPECTION_PENDING_QTY - before.INSPECTION_PENDING_QTY).toBe(10);
  expect(waiting.NORMAL_QTY).toBe(before.NORMAL_QTY);   // 검수 전에는 팔 수 있는 재고가 늘지 않는다

  const extra = page.getByRole("article", { name: `처리 대기 ${sku.skuNo}` });
  await extra.getByRole("button", { name: "돌려보내기" }).click();
  await page.getByRole("dialog").getByRole("button", { name: "돌려보내기" }).click();
  await expect(page.getByText("돌려보내기로 했습니다.")).toBeVisible();

  // 검수: 정상 9, 오염 1. 불량은 사진이 있어야 끝난다
  await btn(page, "검수 시작").click();
  await expect(page).toHaveURL(/\/receipt-inspections\/IN/);
  const inspectionNo = new URL(page.url()).pathname.split("/").pop()!;
  cleanupInspection = inspectionNo;
  await page.getByRole("textbox", { name: "제조연월" }).or(page.locator("input[type=month]")).first().fill(kst(0, 7));
  await page.getByLabel("정상 수량").fill("9");
  await page.getByLabel("오염").fill("1");
  await btn(page, "결과 저장").click();
  await expect(page.getByRole("status").filter({ hasText: "검수 결과를 저장했습니다" })).toBeVisible();
  const inspectionPath = `/api/admin/receipt-inspections/${inspectionNo}`;
  type Inspection = { workStatusCd: string; completedAt: string; lines: { normalQty: number; defectiveQty: number }[] };
  const inspected = await admin.call<Inspection>("GET", inspectionPath);
  expect(inspected.lines.map(l => [l.normalQty, l.defectiveQty])).toEqual([[9, 1]]);
  await expect(btn(page, "검수 완료")).toBeDisabled();
  await page.getByLabel("불량 사진 올리기 (JPG, PNG)").setInputFiles(PNG);
  await expect(page.getByRole("link", { name: /불량 사진 1/ })).toBeVisible();
  const photo = await page.request.get(new URL((await page.getByRole("link", { name: /불량 사진 1/ }).getAttribute("href"))!, ADMIN).href);
  expect([photo.status(), photo.headers()["content-type"]]).toEqual([200, expect.stringContaining("image/png")]);
  await btn(page, "검수 완료").click();
  await dialog(page, "검수 완료").getByRole("button", { name: "검수 완료" }).click();
  await expect(page.getByText(/정상 수량이 재고에 들어갔습니다/)).toBeVisible();
  const after = await stockOf(admin, sku.skuNo, warehouseId);
  expect([after.NORMAL_QTY - before.NORMAL_QTY, after.DEFECTIVE_QTY - before.DEFECTIVE_QTY, after.INSPECTION_PENDING_QTY - before.INSPECTION_PENDING_QTY]).toEqual([9, 1, 0]);

  const completedInspection = await admin.call<Inspection>("GET", inspectionPath);
  expect(completedInspection.completedAt).toBeTruthy();
  expect(completedInspection.lines.map(l => [l.normalQty, l.defectiveQty])).toEqual([[9, 1]]);
  // 근거: WC-261 A — 실제 검수 완료 뒤의 통지 시각을 적는다. 초 미만을 버린 기본값은 같은 초의 완료보다 앞설 수 있다.
  await page.waitForTimeout(1100);
  await page.goto(receiptUrl);
  await btn(page, "검사 결과 통지 적기").click();
  const notify = dialog(page, "검사 결과 통지 적기");
  await notify.getByLabel("알린 일시 (필수)").fill(kst(0, 19));
  await notify.getByLabel("보낸 통지서 PDF (필수)").setInputFiles(PDF);
  const noticeSaved = page.waitForResponse(r => r.request().method() === "POST" && new URL(r.url()).pathname.endsWith("/inspection-notice"));
  await notify.getByRole("button", { name: "저장" }).click();
  const noticeResponse = await noticeSaved;
  expect(noticeResponse.ok(), await noticeResponse.text()).toBe(true);
  await expect(notify).toBeHidden();
  await page.reload();
  const receiptNo = new URL(receiptUrl).pathname.split("/").pop()!;
  const receipt = await admin.call<{ deliveryReceipts: { receivedQty: number; inspectionPassedQty: number; inspectionFailedQty: number; inspectionNotifiedAt: string; hasNotice: boolean | number }[] }>("GET", `/api/admin/receipts/${receiptNo}`);
  expect(receipt.deliveryReceipts).toHaveLength(1);
  expect(receipt.deliveryReceipts[0]).toMatchObject({ receivedQty: 10, inspectionPassedQty: 9, inspectionFailedQty: 1 });
  expect(receipt.deliveryReceipts[0].inspectionNotifiedAt).toBeTruthy();
  expect(receipt.deliveryReceipts[0].hasNotice).toBeTruthy();

  // 발주로 돌아오면 받은 수량과 검수 결과가 맞고 발주는 입고 완료다
  await page.goto(`/purchase-orders/${orderNo}`);
  await expect(page.getByRole("heading", { level: 1 })).toContainText("입고 완료");
  await expect(page.getByText(/undefined|NaN/)).toHaveCount(0);

  // 대금: 10장을 샀지만 불량 1장을 아직 정하지 않아 9장분(342,000원)만 치른다
  const finCtx = await browser.newContext({ storageState: MD_STATE, baseURL: ADMIN });
  contexts.push(finCtx);
  const fin = await finCtx.newPage();

  // 지급 계좌: 김하늘이 등록하고, 박서준이 전화로 들은 번호를 넣어 확인하고, 최고 관리자가 승인한다 (WC-428 C). 번호는 정해 둔 시연용이다
  const ACCOUNT = "00000000202345";
  await fin.goto("/supplier-bank-accounts");
  await btn(fin, "계좌 등록").click();
  const reg = dialog(fin, "계좌 등록");
  await choose(reg.getByRole("combobox", { name: "협력사" }), new RegExp(vendor));
  await choose(reg.getByRole("combobox", { name: "은행" }), /국민은행/);
  await reg.getByLabel("계좌번호").fill(ACCOUNT);
  await reg.getByLabel("예금주").fill(vendor);
  await reg.getByLabel("협력사가 계좌를 알려 온 시각").fill(kst(-1, 16));
  await reg.getByLabel("등록하거나 바꾸는 까닭 (필수)").fill("첫 거래 계좌");
  await reg.getByRole("button", { name: "등록", exact: true }).click();
  await expect(reg).toBeHidden();
  await expect(fin.getByRole("row").filter({ hasText: vendor })).toContainText("확인 전이라 안 보임");
  await expect(fin.getByRole("button", { name: new RegExp(`${vendor}.*승인$`) })).toHaveCount(0);


  const qaCtx = await browser.newContext({ storageState: QA_STATE, baseURL: ADMIN });
  contexts.push(qaCtx);
  const qa = await qaCtx.newPage();
  await qa.goto("/supplier-account-checks");
  await expect(qa.getByRole("row").filter({ hasText: vendor })).not.toContainText("2345");   // 등록한 번호는 가린 값도 보이지 않음
  await btn(qa, `${vendor} 확인하기`).click();
  const check = dialog(qa, "계좌 확인");
  await choose(check.getByRole("combobox", { name: "확인 방법" }), "PHONE");
  await choose(check.getByRole("combobox", { name: "연락처를 찾은 곳" }), "CONTRACT");
  await check.getByLabel("전화번호").fill("02-1234-5678");
  await check.getByLabel("그 번호를 확인한 시각").fill(kst(-2, 16));
  await check.getByLabel("협력사가 불러 준 계좌번호").fill("00000000303456");
  await check.getByLabel("확인한 내용 (필수)").fill("대표가 직접 불러 줌");
  await check.getByRole("button", { name: "확인", exact: true }).click();
  await expect(check.getByRole("alert")).toContainText("4번 더 틀리면");
  await check.getByLabel("협력사가 불러 준 계좌번호").fill(ACCOUNT);
  await check.getByRole("button", { name: "확인", exact: true }).click();
  await expect(check).toBeHidden();
  await qaCtx.close();

  await page.goto("/supplier-bank-accounts");
  await page.getByRole("button", { name: new RegExp(`${vendor}.*승인$`) }).click();
  await dialog(page, "계좌 승인").getByRole("button", { name: "승인", exact: true }).click();
  await expect(page.getByRole("row").filter({ hasText: vendor })).toContainText("2345");
  await expect(page.getByRole("row").filter({ hasText: vendor })).not.toContainText(ACCOUNT);
  await fin.goto("/supplier-payments/new");
  await choose(fin.getByRole("combobox", { name: "협력사" }), new RegExp(vendor));
  await expect(fin.getByRole("checkbox", { name: /380,000원 담기/ })).toBeDisabled();
  await btn(fin, "검수한 9장만 담기").click();
  await dialog(fin, "검수한 수량만 담기").getByRole("button", { name: "나누고 담기" }).click();
  await expect(fin.getByRole("checkbox", { name: /342,000원 담기/ })).toBeChecked();
  await expect(fin.getByRole("checkbox", { name: / 38,000원 담기/ })).toBeDisabled();   // 남은 1장
  await choose(fin.getByRole("combobox", { name: "종류" }), "MONTHLY");
  await fin.getByLabel("약정 지급일").fill(kst(30));
  await btn(fin, "금액 확인").click();
  await expect(fin.getByText("376,200원").first()).toBeVisible();   // 부가세 34,200원을 더함
  await btn(fin, "저장").click();
  await expect(fin).toHaveURL(/\/supplier-payments\/SP/);
  const payUrl = new URL(fin.url()).pathname;
  await btn(fin, "협력사 확인 적기").click();
  const proof = dialog(fin, "협력사 확인 적기");
  await proof.getByLabel(/증빙 번호/).fill(`${kst().replaceAll("-", "")}${Date.now()}000`.slice(0, 24));
  await proof.getByLabel("작성 일자").fill(kst());
  await proof.getByLabel(/세액 \(원/).fill("34200");
  await proof.getByRole("button", { name: "저장" }).click();
  await expect(proof).toBeHidden();
  await btn(fin, "지급 요청").click();
  await expect(dialog(fin, "지급 요청")).toContainText("2345");   // 사용 중인 계좌가 하나라 골라져 있음
  await dialog(fin, "지급 요청").getByRole("button", { name: "지급 요청" }).click();
  await expect(fin.getByRole("heading", { level: 1 })).toContainText("지급 요청");
  await expect(btn(fin, "승인")).toHaveCount(0);   // 요청한 재무 담당에게는 승인 권한이 없다
  await finCtx.close();

  await page.goto(payUrl);
  await btn(page, "승인").click();
  await dialog(page, "지급 승인").getByRole("button", { name: "승인", exact: true }).click();
  await btn(page, "송금 시작").click();
  await dialog(page, "송금 시작").getByRole("button", { name: "송금 시작" }).click();
  await btn(page, "나갔습니다").click();
  const paid = dialog(page, "은행에서 나갔음");
  await paid.locator("input[type=file]").setInputFiles(PDF);
  await paid.getByRole("checkbox").check();
  const paidResponse = page.waitForResponse(r => r.request().method() === "POST" && new URL(r.url()).pathname.endsWith("/transfer/paid"));
  await paid.getByRole("button", { name: "지급 완료로 적기" }).click();
  const paymentSaved = await paidResponse;
  expect(paymentSaved.ok(), await paymentSaved.text()).toBe(true);
  await expect(paid).toBeHidden();
  const paymentNo = payUrl.split("/").pop()!;
  const payment = await admin.call<{ supplierPaymentStatusCd: string; paymentKrwAmt: number; supplyAmt: number; vatAmt: number; paidAt: string }>("GET", `/api/admin/supplier-payments/${paymentNo}`);
  expect(payment).toMatchObject({ supplierPaymentStatusCd: "PAID", paymentKrwAmt: 376200, supplyAmt: 342000, vatAmt: 34200 });
  expect(payment.paidAt).toBeTruthy();
  await page.reload();
  await expect(page.getByRole("heading", { level: 1 })).toContainText("지급 완료");
  await expect(page.getByText(/undefined|NaN/)).toHaveCount(0);

  // 근거: sou_content.py WC-236 A·WC-237 A·WC-414 A — (38,000 × 10 + 10,000) / 10 = 39,000원, VAT 제외。
  await page.goto(`/receipt-costs?purchaseOrderNo=${orderNo}`);
  await expect(page.getByRole("region", { name: "평균 원가" })).toContainText("39,000원");
  const costs = await admin.call<{ skuNo: string; receiptQty: number; totalCostAmt: number; averageUnitCostAmt: number }[]>("GET", `/api/admin/receipt-costs/summary?purchaseOrderNo=${orderNo}`);
  expect(costs.find(c => c.skuNo === sku.skuNo)).toMatchObject({ receiptQty: 10, totalCostAmt: 390000, averageUnitCostAmt: 39000 });
  await page.reload();
  await expect(page.getByRole("region", { name: "평균 원가" })).toContainText("39,000원");
  const costRows = await admin.call<{ items: { landedCostAmt: number; totalCostAmt: number; confirmedUnitCostAmt: number }[] }>("GET", `/api/admin/receipt-costs?purchaseOrderNo=${orderNo}`);
  expect(costRows.items).toHaveLength(1);
  expect(costRows.items[0]).toMatchObject({ landedCostAmt: 10000, totalCostAmt: 390000, confirmedUnitCostAmt: 39000 });
  const costRow = page.getByRole("region", { name: "입고 원가 목록", exact: true }).getByRole("row").filter({ hasText: orderNo });
  await expect(costRow).toContainText("10,000원");
  await expect(costRow).toContainText("390,000원");
  await page.goto("/landed-cost-charges");
  await page.reload();
  // 근거: sou_content.py WC-237 A·WC-414 A — 위에서 재조회한 원가에 청구를 나눈 뒤 취소는 금지된다.
  const allocatedCharge = page.getByRole("row").filter({ hasText: chargeNo });
  await expect(allocatedCharge.getByRole("cell", { name: "원가에 나눔", exact: true })).toBeVisible();
  await expect(allocatedCharge).toContainText("원가에 나눠 취소할 수 없음");
  } finally {
    try {
      if (cleanupReceipt) {
        type Receipt = { workStatusCd: string; rowVer: number; lines: { inboundPlanId: number; receivedQty: number }[]; deliveryReceipts: { inspectionNotifiedAt: string | null }[] };
        const rp = `/api/admin/receipts/${cleanupReceipt}`;
        const receipt = await admin.call<Receipt>("GET", rp);
        if (receipt.workStatusCd !== "COMPLETED" && receipt.workStatusCd !== "CANCELED") {
          await admin.call("POST", `${rp}/cancel`, { rowVer: receipt.rowVer, reason: "시험 입고 정리" });
        } else if (receipt.workStatusCd === "COMPLETED") {
          type Inspection = { workStatusCd: string; rowVer: number; lines: { receiptInspectionLineId: number; normalQty: number; defectiveQty: number }[] };
          const ip = cleanupInspection ? `/api/admin/receipt-inspections/${cleanupInspection}` : undefined;
          const inspection = ip ? await admin.call<Inspection>("GET", ip) : undefined;
          const notified = receipt.deliveryReceipts.some(d => !!d.inspectionNotifiedAt);
          if (notified) {
            // 근거: Receipt 정정 제한·inv_content.py IC-107 A — 통지 뒤 원문은 보존하고 시험이 늘린 수량만 실사 정정 원장으로 되돌린다.
            const normal = inspection?.lines.reduce((n, l) => n + l.normalQty, 0) ?? 0;
            const defective = inspection?.lines.reduce((n, l) => n + l.defectiveQty, 0) ?? 0;
            if (normal || defective) {
              const stocks = await admin.call<{ items: { STOCK_ID: number; SKU_ID: number; WAREHOUSE_ID: number; NORMAL_QTY: number; DEFECTIVE_QTY: number }[] }>("GET", `/api/admin/stocks?skuNo=${sku.skuNo}&size=100`);
              const stock = stocks.items.find(s => Number(s.SKU_ID) === sku.skuId && Number(s.WAREHOUSE_ID) === warehouseId)!;
              expect(stock).toBeTruthy();
              const exception = await admin.call<{ stockExceptionId: number }>("POST", "/api/admin/stock-exceptions", { stockId: stock.STOCK_ID, warehouseId, handlingCn: `화면 시험 입고 ${cleanupReceipt} 수량 원복` });
              const users = await admin.call<{ adminUserId: number; loginId: string }[]>("GET", "/api/admin/admin-users");
              const requester = users.find(u => u.loginId === "wh.ich");
              expect(requester).toBeTruthy();
              await admin.call("POST", `/api/admin/stock-exceptions/${exception.stockExceptionId}/stocktake-adjustment`, { normalDelta: -normal, defectiveDelta: -defective, reasonCd: "INPUT_ERROR", expectedNormalQty: stock.NORMAL_QTY, expectedDefectiveQty: stock.DEFECTIVE_QTY, noteCn: `화면 시험 ${cleanupReceipt} 수량 원복`, requestedByAdminUserId: requester!.adminUserId });
            }
          } else {
            if (inspection && ip) {
              if (inspection.workStatusCd === "COMPLETED") await admin.call("POST", `${ip}/correct`, { reason: "시험 검수 원복", lines: inspection.lines.map(l => ({ receiptInspectionLineId: l.receiptInspectionLineId, normalQty: 0, defectiveQty: 0, defectReasons: {} })) });
              else if (inspection.workStatusCd !== "CANCELED") await admin.call("POST", `${ip}/cancel`, { rowVer: inspection.rowVer, reason: "시험 검수 정리" });
            }
            const plans = [...new Set(receipt.lines.filter(l => l.receivedQty > 0).map(l => l.inboundPlanId))];
            if (plans.length) await admin.call("POST", `${rp}/correct`, { reason: "시험 입고 원복", lines: plans.map(inboundPlanId => ({ inboundPlanId, receivedQty: 0 })) });
          }
        }
        const restored = await stockOf(admin, sku.skuNo, warehouseId);
        for (const key of ["NORMAL_QTY", "DEFECTIVE_QTY", "INSPECTION_PENDING_QTY"] as const) expect(restored[key], `시험 정리 ${key}`).toBe(before[key]);
      }
    } finally { await Promise.all(contexts.map(ctx => ctx.close())); }
  }

});
