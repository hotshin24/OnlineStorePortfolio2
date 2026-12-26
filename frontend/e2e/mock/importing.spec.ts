import { expect, test, type Page } from "@playwright/test";
import AxeBuilder from "@axe-core/playwright";
import { ADMIN, adminSession, json } from "./lib";

// 해외 조달: 선적·통관, 부대비 청구, 환율 (4차, 30번, IM-1594 A·IM-1595 A). 모양은 19번 AdminImportController. 가짜 응답으로 화면만 본다.
const READ = ["SCM_IMPORT_COST:READ"], WRITE = [...READ, "SCM_IMPORT_COST:WRITE"];
const item = (o = {}) => ({ cargoShipmentItemId: 11, inboundPlanId: 21, purchaseOrderNo: "PO2612-0001", supplierNm: "하노이 니트", currencyCd: "USD", incotermsCd: "FOB", unitPriceAmt: 21.125, styleNo: "MW27SSKN001", styleNm: "울 니트", colorNm: "네이비", sizeCd: "M", skuNo: "SKU-NV-M", shippedQty: 300, plannedQty: 300, planReceivedQty: 0, ...o });
const duty = { hsCodeNo: "6110113000", customsDutyRt: 13, dutyRateEvidenceCn: "관세율표 6110", goodsCustomsAmt: 9000000, freightCustomsAmt: 800000, insuranceCustomsAmt: 200000, providedMaterialCustomsAmt: 0, otherCustomsAmt: 0, customsValueKrwAmt: 10000000, customsDutyAmt: 1300000, importVatAmt: 1130000, dutyDifferenceAmt: 0 };
const charge = (o = {}) => ({ landedCostChargeId: 51, billingVendorId: 61, billingVendorNm: "한빛 포워딩", landedCostTypeCd: "SEA_FREIGHT", cargoShipmentId: 7, billOfLadingNo: "HNLB2612", purchaseOrderNo: null, currencyCd: "USD", chargeForeignAmt: 500, exchangeRateVal: 1385.2, chargeKrwAmt: 692600, vatAmt: 0, evidenceNo: "INV-1", evidenceLineSn: 1, billedDt: "2026-12-20", evidenceIssuedDt: null, allocatedAt: null, lateChargeYn: "N", chargeStatusCd: "RECEIVED", cancelReasonCn: null, rowVer: 2, createdAt: "2026-12-20T10:00:00", ...o });
const ship = (o = {}) => ({ cargoShipmentId: 7, billOfLadingNo: "HNLB2612", stageCd: "ARRIVED", forwarderVendorId: 61, forwarderNm: "한빛 포워딩", transportModeCd: "SEA", loadingPortNm: "하이퐁", dischargePortNm: "부산", departedAt: "2026-12-10T09:00:00", expectedArrivalAt: "2026-12-18T09:00:00", arrivedAt: "2026-12-18T11:00:00", containerCnt: 1, boxCnt: 20,
  importDeclarationNo: null, declaredDt: null, clearedDt: null, customsExchangeRateVal: null, customsValueKrwAmt: null, customsDutyAmt: null, importVatAmt: null, importTaxInvoiceNo: null, customsBrokerVendorId: null, customsBrokerNm: null, updatedAt: "2026-12-18T11:00:01.123456", shippedQty: 300, items: [item()], charges: [charge()], ...o });
const declared = (o = {}) => ship({ stageCd: "DECLARED", importDeclarationNo: "12345-26-000001M", declaredDt: "2026-12-19", customsExchangeRateVal: 1380.5, customsValueKrwAmt: 10000000, customsDutyAmt: 1300000, importVatAmt: 1130000, customsBrokerVendorId: 62, customsBrokerNm: "바른 관세사", items: [item(duty)], ...o });
const rate = (o = {}) => ({ exchangeRateId: 81, currencyCd: "JPY", exchangeRateTypeCd: "CUSTOMS_RATE", applyStartDt: "2026-12-20", applyEndDt: "2026-12-26", rateNoticeDt: "2026-12-18", exchangeRateVal: 920.5, rateUnitQty: 100, rateSourceCd: "CUSTOMS_NOTICE", correctedExchangeRateId: null, correctionReasonCn: null, stateCd: "UNVERIFIED", createdAt: "2026-12-19T10:00:00", createdByNm: "김생산", createdByAdminUserId: 9, verifiedByNm: null, verifiedAt: null, ...o });
const plan = (o = {}) => ({ inboundPlanId: 21, plannedDt: "2026-12-28", plannedQty: 300, shippedQty: 100, skuNo: "SKU-NV-M", sizeCd: "M", colorNm: "네이비", styleNo: "MW27SSKN001", styleNm: "울 니트", purchaseOrderNo: "PO2612-0001", supplierNm: "하노이 니트", currencyCd: "USD", incotermsCd: "FOB", ...o });
const VENDORS = [{ externalVendorId: 61, vendorNm: "한빛 포워딩", vendorTypeCd: "FORWARDER" }, { externalVendorId: 62, vendorNm: "바른 관세사", vendorTypeCd: "CUSTOMS_BROKER" }];

async function open(page: Page, perms: string[], o: { ship?: object; rates?: object[]; plans?: object[] } = {}) {
  const s = { sent: [] as { url: string; method: string; body: Record<string, unknown> }[], fail: null as unknown };
  const one = o.ship ?? ship();
  await adminSession(page, perms);
  await page.route(/\/api\/admin\/(cargo-shipments|landed-cost-charges|exchange-rates)/, (r) => {
    const q = r.request(), url = new URL(q.url()).pathname.replace("/api/admin", "");
    if (q.method() !== "GET") {
      s.sent.push({ url, method: q.method(), body: q.postDataJSON() });
      return s.fail ? json(r, s.fail, 409) : url.startsWith("/cargo-shipments") ? json(r, one) : json(r, { landedCostChargeId: 51, exchangeRateId: 81 });
    }
    if (url === "/cargo-shipments/options") return json(r, { plans: o.plans ?? [plan(), plan({ inboundPlanId: 22, skuNo: "SKU-VN-L", currencyCd: "VND", purchaseOrderNo: "PO2612-0002" })], vendors: VENDORS });
    if (url === "/cargo-shipments") return json(r, { page: 1, size: 50, totalCnt: 1, items: [one] });
    if (url === "/exchange-rates") { const items = o.rates ?? [rate()]; return json(r, { page: 1, size: 50, totalCnt: items.length, items }); }
    if (url === "/landed-cost-charges/search") return json(r, { page: 1, size: 50, totalCnt: 2, items: [charge({ cargoShipmentId: null, purchaseOrderNo: "PO2612-0001" }), charge({ landedCostChargeId: 52, evidenceNo: "INV-2", chargeStatusCd: "ALLOCATED", lateChargeYn: "Y" })] });
    return json(r, one);
  });
  return s;
}
const clean = async (page: Page) => {
  expect((await new AxeBuilder({ page }).analyze()).violations.map((v) => v.id)).toEqual([]);
  expect(await page.evaluate(() => document.documentElement.scrollWidth - document.documentElement.clientWidth)).toBeLessThanOrEqual(0);
};
const pick = async (page: Page, name: string | RegExp, option: string | RegExp) => { await page.getByRole("combobox", { name }).click(); await page.getByRole("option", { name: option }).click(); };

test("목록과 상세: 조회만 되는 사람에게는 처리 단추가 없다", async ({ page }) => {
  await open(page, READ);
  await page.goto(`${ADMIN}/cargo-shipments`);
  await clean(page);
  await expect(page.getByRole("link", { name: "선적 등록" })).toHaveCount(0);
  await page.getByRole("link", { name: "HNLB2612" }).click();
  await expect(page.getByText("USD 21.125")).toBeVisible();
  for (const n of ["통관 완료", "청구 등록", "출항 일시·수량 정정"]) await expect(page.getByRole("button", { name: n })).toHaveCount(0);
  await clean(page);
});

test("선적 등록: 통화가 섞이거나 남은 수량을 넘으면 막힌다", async ({ page }) => {
  const s = await open(page, WRITE);
  await page.goto(`${ADMIN}/cargo-shipments/new`);
  const f = page.getByRole("form", { name: "선적 등록" }), ok = f.getByRole("button", { name: "등록" });
  await page.getByLabel("SKU-NV-M 이번 수량").fill("201");
  await expect(f.getByRole("alert")).toContainText("1~200입니다.");
  await page.getByLabel("SKU-NV-M 이번 수량").fill("200");
  await page.getByLabel("SKU-VN-L 이번 수량").fill("10");
  await expect(f.getByRole("alert")).toContainText("선적을 나눠 등록");
  await page.getByLabel("SKU-VN-L 이번 수량").fill("");
  await f.getByLabel("B/L 번호").fill("hnlb2613");
  await pick(page, "포워더", "한빛 포워딩");
  await pick(page, "운송 수단", "해상");
  await f.getByLabel("선적항").fill("하이퐁");
  await f.getByLabel("도착항").fill("부산");
  await expect(ok).toBeDisabled();
  await f.getByLabel("출항 일시").fill("2026-12-20T09:00");
  await clean(page);
  await ok.click();
  await expect(page).toHaveURL(/cargo-shipments\/7$/);
  expect(s.sent[0].body).toMatchObject({ billOfLadingNo: "HNLB2613", forwarderVendorId: 61, expectedArrivalAt: null, items: [{ inboundPlanId: 21, shippedQty: 200 }] });
});

test("수입신고: 한 상품을 덜 채우면 막히고, 차이가 있어도 저장은 되며, 화면에서 본 일시를 함께 보낸다", async ({ page }) => {
  const s = await open(page, WRITE);
  await page.goto(`${ADMIN}/cargo-shipments/7`);
  await expect(page.getByRole("button", { name: "통관 완료" })).toBeDisabled();
  await expect(page.getByText("수입신고 내용을 먼저 적으세요.")).toBeVisible();
  await page.getByRole("link", { name: "수입신고 적기" }).click();
  const ok = page.getByRole("button", { name: "저장" });
  await page.getByLabel("수입신고번호").fill("12345-26-000001m");
  await page.getByLabel("신고일").fill("2026-12-19");
  await pick(page, "관세사", "바른 관세사");
  await page.getByLabel("과세가격 합계 (원)").fill("10000000");
  await page.getByLabel("관세 합계 (원)").fill("1300000");
  await page.getByLabel("부가세 합계 (원)").fill("1130000");
  await expect(ok).toBeEnabled();   // 상품은 나중에 적어도 된다
  await page.getByLabel("세번 (숫자 6~10자리)").fill("6110.11-3000");
  await expect(page.getByRole("alert")).toContainText("관세율 확인 근거");
  await expect(ok).toBeDisabled();
  for (const [k, v] of [["관세율 (%)", "13"], ["관세율 확인 근거", "관세율표 6110"], ["상품 대가 (원)", "9000000"], ["운임 (원)", "800000"], ["보험료 (원)", "100000"], ["사급 자재 (원)", "0"], ["기타 (원)", "0"], ["관세 (원)", "1300000"], ["부가세 (원)", "1130000"]]) await page.getByLabel(k, { exact: true }).fill(v);
  await expect(page.getByRole("region", { name: "합계 확인" })).toContainText("-100,000원");
  await clean(page);
  s.fail = { code: "EXCHANGE_RATE_NOT_READY", detail: "2026-12-19에 쓸 USD 과세환율이 없거나 아직 확인하지 않았습니다." };
  await ok.click();
  await expect(page.getByRole("alert")).toContainText("과세환율이 없거나");
  await expect(page.getByLabel("보험료 (원)")).toHaveValue("100000");
  s.fail = null;
  await ok.click();
  await expect(page).toHaveURL(/cargo-shipments\/7$/);
  expect(s.sent[1]).toMatchObject({ method: "PUT", url: "/cargo-shipments/7/customs", body: { updatedAt: "2026-12-18T11:00:01.123456", customs: { importDeclarationNo: "12345-26-000001M", items: [{ hsCodeNo: "6110113000", insuranceCustomsAmt: 100000 }] } } });
});

test("통관 완료: 합계가 다르면 막히고, 같으면 수리일을 적어 끝낸다", async ({ page }) => {
  await open(page, WRITE, { ship: declared({ customsDutyAmt: 1300001 }) });
  await page.goto(`${ADMIN}/cargo-shipments/7`);
  await expect(page.getByRole("button", { name: "통관 완료" })).toBeDisabled();
  await expect(page.getByRole("region", { name: "합계 비교" })).toContainText("-1원");
  const s = await open(page, WRITE, { ship: declared() });
  await page.reload();
  await clean(page);
  await page.getByRole("button", { name: "통관 완료" }).click();
  const d = page.getByRole("dialog", { name: "통관 완료" });
  await d.getByLabel("수입신고 수리일").fill("2026-12-18");
  await expect(d.getByRole("button", { name: "통관 완료" })).toBeDisabled();
  await d.getByLabel("수입신고 수리일").fill("2026-12-21");
  await clean(page);
  await d.getByRole("button", { name: "통관 완료" }).click();
  await expect(page.getByText("통관을 끝냈습니다.")).toBeVisible();
  expect(s.sent[0].body).toEqual({ updatedAt: "2026-12-18T11:00:01.123456", clearedDt: "2026-12-21", importTaxInvoiceNo: null });
});

test("출항 정정: 바꾼 줄만 보내고 까닭이 필요하다", async ({ page }) => {
  const s = await open(page, WRITE);
  await page.goto(`${ADMIN}/cargo-shipments/7`);
  await page.getByRole("button", { name: "출항 일시·수량 정정" }).click();
  const d = page.getByRole("dialog"), ok = d.getByRole("button", { name: "정정" });
  await d.getByLabel(/SKU-NV-M 실은 수량/).fill("290");
  await expect(ok).toBeDisabled();
  await d.getByLabel("고치는 까닭 (필수)").fill("포장 명세 확인");
  await clean(page);
  await ok.click();
  await expect(d).toHaveCount(0);
  expect(s.sent[0].body).toMatchObject({ departedAt: null, items: [{ cargoShipmentItemId: 11, shippedQty: 290 }], reason: "포장 명세 확인" });
});

test("부대비 청구: 외화는 소수 둘째 자리까지, 같은 청구서면 까닭이 보이고, 원가에 나눈 것은 취소할 수 없다", async ({ page }) => {
  const s = await open(page, WRITE);
  await page.goto(`${ADMIN}/landed-cost-charges`);
  await expect(page.getByText("원가 확정 뒤에 옴")).toBeVisible();
  await expect(page.getByRole("button", { name: "청구서 INV-2 취소" })).toHaveCount(0);
  await clean(page);
  await page.getByRole("button", { name: "발주에 청구 등록" }).click();
  await page.getByLabel("발주 번호").fill("PO2612-0001");
  await page.getByRole("button", { name: "다음" }).click();
  const d = page.getByRole("dialog"), ok = d.getByRole("button", { name: "등록" });
  await pick(page, "청구한 업체", "한빛 포워딩");
  await pick(page, "비용 종류", "국내 운임");
  await pick(page, "통화", /USD/);
  await d.getByLabel(/^청구 금액/).fill("500.123");
  await d.getByLabel("청구서 번호").fill("INV-1");
  await expect(ok).toBeDisabled();
  await d.getByLabel(/^청구 금액/).fill("500.12");
  await clean(page);
  s.fail = { code: "LANDED_COST_CHARGE_DUPLICATE", detail: "이미 넣은 청구입니다. 줄 번호를 2로 해 주세요.", landedCostChargeId: 51 };
  await ok.click();
  await expect(d.getByRole("alert")).toContainText("이미 넣은 청구입니다.");
  expect(s.sent[0].body).toMatchObject({ purchaseOrderNo: "PO2612-0001", currencyCd: "USD", chargeForeignAmt: 500.12, vatAmt: 0, evidenceLineSn: 1 });
});

test("환율: 내가 넣은 것은 확인 단추가 꺼지고, 확인할 때는 고시를 보고 값을 다시 적는다", async ({ page }) => {
  const s = await open(page, WRITE, { rates: [rate(), rate({ exchangeRateId: 82, currencyCd: "USD", createdByAdminUserId: 1, createdByNm: "시험", rateUnitQty: 1, exchangeRateVal: 1380.5 })] });
  await page.goto(`${ADMIN}/exchange-rates`);
  await expect(page.getByText("100 JPY = 920.5원")).toBeVisible();
  await expect(page.getByRole("button", { name: "USD 2026-12-20 과세환율 확인" })).toBeDisabled();
  await clean(page);
  await page.getByRole("button", { name: "JPY 2026-12-20 과세환율 확인" }).click();
  const d = page.getByRole("dialog", { name: "환율 확인" }), ok = d.getByRole("button", { name: "확인" });
  await d.getByLabel(/고시를 직접 보고/).fill("902.5");
  await expect(d.getByRole("alert")).toContainText("정정하세요");
  await expect(ok).toBeDisabled();
  await d.getByLabel(/고시를 직접 보고/).fill("920.50");
  await clean(page);
  await ok.click();
  await expect(page.getByText("확인했습니다. 이제 쓸 수 있습니다.")).toBeVisible();
  expect(s.sent[0].url).toBe("/exchange-rates/81/verify");
});

test("환율 넣기: 매매기준율은 하루, 과세환율은 7일까지", async ({ page }) => {
  const s = await open(page, WRITE);
  await page.goto(`${ADMIN}/exchange-rates`);
  await page.getByRole("button", { name: "환율 넣기" }).click();
  const d = page.getByRole("dialog", { name: "환율 넣기" }), ok = d.getByRole("button", { name: "저장" });
  await d.getByRole("combobox", { name: "통화" }).click();
  await page.getByRole("option", { name: /VND/ }).click();
  await d.getByLabel("적용일").fill("2026-12-24");
  await d.getByLabel("고시일").fill("2026-12-24");
  await d.getByLabel(/VND 100단위/).fill("5.4321");
  await expect(ok).toBeEnabled();
  await d.getByRole("combobox", { name: "종류" }).click();
  await page.getByRole("option", { name: "과세환율" }).click();
  await d.getByLabel("적용 종료일").fill("2026-12-31");
  await expect(d.getByRole("alert")).toContainText("7일까지");
  await d.getByLabel("적용 종료일").fill("2026-12-30");
  await clean(page);
  await ok.click();
  await expect(d).toHaveCount(0);
  expect(s.sent[0].body).toEqual({ currencyCd: "VND", exchangeRateTypeCd: "CUSTOMS_RATE", applyStartDt: "2026-12-24", applyEndDt: "2026-12-30", rateNoticeDt: "2026-12-24", exchangeRateVal: 5.4321 });
});
