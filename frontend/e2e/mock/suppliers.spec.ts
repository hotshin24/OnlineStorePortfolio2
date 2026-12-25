import AxeBuilder from "@axe-core/playwright";
import { expect, test, type Page } from "@playwright/test";
import { ADMIN, adminSession, json } from "./lib";

// 협력사 화면 (4차, 30번). 가짜 응답이라 여기서 통과해도 실제 연동이 된 것이 아니다. 권한·상태의 길·거래 종료 판정은 서버(19번) 시험의 몫이다.
const READ = ["SCM_SUPPLIER:READ"], WRITE = [...READ, "SCM_SUPPLIER:WRITE"], ALL = [...WRITE, "SCM_SUPPLIER:PII_UNMASK", "SCM_PURCHASE_ORDER:READ"];
// 서버는 값이 없는 칸을 null로 주지 않고 뺀다. 약정 납기·평가·최소 수량이 없는 협력사로 둔다
const row = { externalVendorId: 81, vendorCd: "HANBIT", vendorNm: "한빛어패럴", sewingRoleYn: "Y", fabricRoleYn: "N", trimRoleYn: "N", fullPackageRoleYn: "Y", companySizeCd: "SME", defaultProductionMethodCd: "FOB",
  paymentTermCd: "MONTH_END", paymentDayCnt: 30, tradeStatusCd: "ACTIVE", openOrderCnt: 1 };
const base = { ...row, productionCountryCd: "KR", tradeStatusChangedAt: "2026-12-20T10:00:00", taxInvoiceDayAgreedYn: "Y", taxInvoiceAgreedDayNo: 99, companySizeConfirmedDt: "2025-11-01", companySizeRecheck: true, priorYearRevenueAmt: 3200000000, rowVer: 4,
  contacts: [{ name: "김**", role: "영업", phone: "****-1234", email: "h***@hanbit.test" }], nextTradeStatuses: ["NEW_ORDER_HOLD", "TERMINATED"],
  orders: [{ purchaseOrderNo: "PO2612-0001", styleNo: "MW26FWKN101", styleNm: "울 니트", dueDt: "2027-01-15", plannedTotalAmt: 6840000, purchaseOrderStatusCd: "CONFIRMED" }],
  statusHistory: [{ beforeStatusCd: "REVIEWING", afterStatusCd: "ACTIVE", reasonCn: "계약 완료", changedAt: "2026-12-20T10:00:00", changedByNm: "정생산" }] };
type Sent = { method: string; path: string; body: Record<string, unknown> | null; reason?: string };

async function setup(page: Page, perms = ALL, detail: object = base) {
  const sent: Sent[] = [], reads: URL[] = [];
  await adminSession(page, perms);
  await page.route(/\/api\/admin\/suppliers/, async (r) => {
    const q = r.request(), url = new URL(q.url());
    if (q.method() !== "GET") {
      sent.push({ method: q.method(), path: url.pathname, body: q.postDataJSON(), reason: q.headers()["x-access-reason"] });
      if (url.pathname.endsWith("/unmask")) return json(r, [{ name: "김한빛", role: "영업", phone: "010-2222-1234", email: "hanbit@hanbit.test" }]);
      return json(r, detail, url.pathname.endsWith("/suppliers") ? 201 : 200);
    }
    reads.push(url);
    if (url.pathname.endsWith("/vendor-candidates")) return json(r, [{ externalVendorId: 90, vendorCd: "SAERON", vendorNm: "새론봉제" }]);
    if (url.pathname.endsWith("/suppliers")) return json(r, { page: 1, size: 50, totalCnt: 1, items: [row] });
    return json(r, detail);
  });
  return { sent, reads };
}
const btn = (page: Page, name: string) => page.getByRole("button", { name, exact: true });
const dialog = (page: Page) => page.getByRole("dialog");
const pick = async (page: Page, box: string, option: string, inside = page.locator("body")) => {
  await inside.getByRole("combobox", { name: box, exact: true }).click();
  await page.getByRole("option", { name: option, exact: true }).click();
};
const fits = async (page: Page) => expect(await page.evaluate(() => document.documentElement.scrollWidth - document.documentElement.clientWidth)).toBeLessThanOrEqual(0);

test("목록: 조건이 주소와 서버로 가고, 없는 값은 - 로 보인다", async ({ page }) => {
  const { reads } = await setup(page);
  await page.goto(`${ADMIN}/suppliers`);
  const tr = page.getByRole("row", { name: /HANBIT/ });
  await expect(tr).toContainText("봉제, 완사입");
  await expect(tr).toContainText("평가 전");
  await expect(page.locator("main")).not.toContainText("undefined");
  await pick(page, "거래 상태", "신규 발주 보류");
  await page.getByRole("textbox", { name: "이름 또는 업체 코드" }).fill("한빛");
  await btn(page, "검색").click();
  await expect(page).toHaveURL(/tradeStatus=NEW_ORDER_HOLD/);
  await expect.poll(() => reads.some((u) => u.searchParams.get("q") === "한빛" && u.searchParams.get("tradeStatus") === "NEW_ORDER_HOLD")).toBe(true);
  await fits(page);
});

test("목록: 읽기 실패와 빈 결과를 다르게 알린다", async ({ page }) => {
  await adminSession(page, READ);
  let bad = true;
  await page.route(/\/api\/admin\/suppliers\?/, (r) => (bad ? json(r, { detail: "잠시 뒤 다시 하세요." }, 500) : json(r, { page: 1, size: 50, totalCnt: 0, items: [] })));
  await page.goto(`${ADMIN}/suppliers`);
  await expect(page.getByRole("alert")).toContainText("잠시 뒤 다시 하세요.", { timeout: 20_000 });
  await expect(page.getByText("조건에 맞는 협력사가 없습니다.")).toHaveCount(0);
  bad = false;
  await btn(page, "다시 시도").click();
  await expect(page.getByText("조건에 맞는 협력사가 없습니다.")).toBeVisible();
});

test("권한: 조회만 있으면 바꾸는 단추와 연락처 보기가 없고, 등록 주소도 막힌다", async ({ page }) => {
  const { reads } = await setup(page, READ);
  await page.goto(`${ADMIN}/suppliers/81`);
  await expect(page.getByRole("heading", { level: 1 })).toContainText("한빛어패럴");
  for (const n of ["상태 바꾸기", "고치기", "새로 적기", "연락처 보기"]) await expect(btn(page, n)).toHaveCount(0);
  await expect(page.getByRole("link", { name: "PO2612-0001" })).toHaveCount(0);   // 발주 조회 권한이 없으면 번호만
  await page.goto(`${ADMIN}/suppliers/new`);
  await expect(page.getByRole("form", { name: "협력사 등록" })).toHaveCount(0);
  expect(reads.some((u) => u.pathname.endsWith("/vendor-candidates"))).toBe(false);
  await adminSession(page, ["ORD_ORDER:READ"]);
  await page.goto(`${ADMIN}/suppliers`);
  await expect(page.getByRole("table")).toHaveCount(0);
  await expect(page.getByRole("link", { name: "협력사", exact: true })).toHaveCount(0);
});

test("등록: 필수 칸이 차야 보내고, 빈 숫자는 0이 아니라 null로 간다", async ({ page }) => {
  const { sent } = await setup(page);
  await page.goto(`${ADMIN}/suppliers/new`);
  await expect(btn(page, "등록")).toBeDisabled();
  await page.getByLabel("업체 코드 (필수)").fill("HANBIT");
  await page.getByLabel("업체 이름 (필수)").fill("한빛어패럴");
  await page.getByRole("checkbox", { name: "봉제" }).check();
  await pick(page, "기본 생산 방식 (필수)", "완사입");
  await pick(page, "결제 조건 (필수)", "월말 마감");
  await pick(page, "규모 (필수)", "중소기업");
  await expect(btn(page, "등록")).toBeDisabled();
  await page.getByLabel("지급 일수 (필수)").fill("30");
  await page.getByLabel("전화", { exact: true }).fill("010-2222-1234");
  await expect(btn(page, "등록")).toBeDisabled();   // 이름 없는 담당자
  await page.getByLabel("이름", { exact: true }).fill("김한빛");
  await page.getByLabel("약정 납기 일수").fill("열흘");
  await expect(btn(page, "등록")).toBeDisabled();
  await page.getByLabel("약정 납기 일수").fill("");
  await btn(page, "등록").dblclick();
  await expect(page).toHaveURL(/\/suppliers\/81$/);
  expect(sent).toHaveLength(1);
  const b = sent[0].body as { externalVendorId: null; terms: Record<string, unknown>; contacts: unknown[] };
  expect([b.externalVendorId, b.terms.paymentDayCnt, b.terms.agreedLeadDayCnt, b.terms.taxInvoiceAgreedDayNo]).toEqual([null, 30, null, null]);
  for (const k of ["tradeCurrencyCd", "incotermsCd", "prepaymentRt"]) expect(b.terms).not.toHaveProperty(k);
  expect(b.contacts).toEqual([{ name: "김한빛", role: null, phone: "010-2222-1234", email: null }]);
});

test("거래 상태: 서버가 준 상태만 고르고, 종료가 막히면 남은 일과 쓴 까닭이 함께 남는다", async ({ page }) => {
  await setup(page);
  let body: Record<string, unknown> = {};
  await page.route("**/suppliers/81/trade-status", (r) => {
    body = r.request().postDataJSON();
    return json(r, { code: "SUPPLIER_STATE_CONFLICT", detail: "끝나지 않은 일이 3건 있어 거래를 끝낼 수 없습니다.", openWork: { PURCHASE_ORDER: ["PO2612-0001", "PO2612-0002"], RECEIPT: ["RC261225-0001"] } }, 409);
  });
  await page.goto(`${ADMIN}/suppliers/81`);
  await btn(page, "상태 바꾸기").click();
  const d = dialog(page);
  await d.getByRole("combobox", { name: "새 상태" }).click();
  await expect(page.getByRole("option", { name: "신규 검토" })).toHaveCount(0);
  await page.getByRole("option", { name: "거래 종료" }).click();
  await expect(d.getByRole("button", { name: "거래 종료", exact: true })).toBeDisabled();
  await d.getByLabel("까닭 (필수)").fill("계약 만료");
  await d.getByRole("button", { name: "거래 종료", exact: true }).click();
  await expect(d).toContainText("끝나지 않은 발주 2건: PO2612-0001, PO2612-0002");
  await expect(d).toContainText("끝나지 않은 입고·검수 1건: RC261225-0001");
  await expect(d.getByLabel("까닭 (필수)")).toHaveValue("계약 만료");
  expect([body.rowVer, body.tradeStatusCd, body.reason]).toEqual([4, "TERMINATED", "계약 만료"]);
  expect(body.tradeEndDt).toMatch(/^\d{4}-\d{2}-\d{2}$/);
});

test("고치기: 연락처는 그대로 두고(null), 등급과 평가한 날은 함께 있어야 한다", async ({ page }) => {
  const { sent } = await setup(page);
  await page.goto(`${ADMIN}/suppliers/81`);
  await btn(page, "고치기").first().click();
  const d = dialog(page);
  await expect(d.getByLabel("지급 일수 (필수)")).toHaveValue("30");
  await expect(d.getByLabel("약정 납기 일수")).toHaveValue("");
  await pick(page, "평가 등급", "A", d);
  await expect(d.getByRole("button", { name: "저장" })).toBeDisabled();
  await d.getByLabel("평가한 날").fill("2026-12-24");
  await d.getByRole("button", { name: "저장" }).click();
  await expect(page.getByRole("status").filter({ hasText: "협력사 정보를 고쳤습니다." })).toBeVisible();
  expect(sent[0].method).toBe("PUT");
  expect([sent[0].body!.contacts, sent[0].body!.evaluationGradeCd, (sent[0].body!.terms as Record<string, unknown>).agreedLeadDayCnt]).toEqual([null, "A", null]);
});

test("외화 협력사: 연락처만 고쳐도 통화와 인도 조건이 원화로 바뀌지 않고, 원화로 바꾸면 국내 납품이 된다", async ({ page }) => {
  const { sent } = await setup(page, ALL, { ...base, tradeCurrencyCd: "USD", incotermsCd: "FOB" });
  await page.goto(`${ADMIN}/suppliers/81`);
  await expect(page.getByText(/FOB/).first()).toBeVisible();
  const d = dialog(page), save = d.getByRole("button", { name: "저장" });
  await btn(page, "고치기").first().click();
  await save.click();
  await expect(d).toHaveCount(0);
  expect(sent[0].body!.terms).toMatchObject({ tradeCurrencyCd: "USD", incotermsCd: "FOB" });
  await btn(page, "고치기").first().click();
  await d.getByRole("combobox", { name: "거래 통화", exact: true }).click();
  await page.getByRole("option", { name: /원/ }).first().click();
  await expect(d.getByRole("combobox", { name: "인도 조건", exact: true })).toHaveCount(0);
  await save.click();
  await expect(d).toHaveCount(0);
  expect(sent[1].body!.terms).not.toHaveProperty("tradeCurrencyCd");
});

test("연락처: 상세는 가린 값, 원문은 열람 사유가 있어야 보이고 닫으면 사라진다", async ({ page }) => {
  const { sent } = await setup(page);
  await page.goto(`${ADMIN}/suppliers/81`);
  await expect(page.locator("main")).toContainText("****-1234");
  await btn(page, "연락처 보기").click();
  const d = dialog(page), view = d.getByRole("button", { name: "연락처 보기" });
  await expect(view).toBeDisabled();
  await d.getByRole("combobox", { name: /열람 사유/ }).click();
  await page.getByRole("option").nth(1).click();
  await view.click();
  await expect(d).toContainText("010-2222-1234");
  expect(sent[0].reason).toBeTruthy();
  await page.keyboard.press("Escape");
  await expect(page.locator("body")).not.toContainText("010-2222-1234");
  await btn(page, "새로 적기").click();
  await expect(dialog(page).getByLabel("이름", { exact: true })).toHaveValue("");   // 가린 값을 칸에 채우지 않는다
});

test("거래를 끝낸 협력사는 바꾸는 단추가 없다", async ({ page }) => {
  await setup(page, ALL, { ...base, tradeStatusCd: "TERMINATED", tradeEndDt: "2026-12-24", nextTradeStatuses: [] });
  await page.goto(`${ADMIN}/suppliers/81`);
  await expect(page.getByRole("heading", { level: 1 })).toContainText("거래 종료");
  for (const n of ["상태 바꾸기", "고치기", "새로 적기"]) await expect(btn(page, n)).toHaveCount(0);
});

for (const [name, path] of [["목록", ""], ["등록", "/new"], ["상세", "/81"]] as const)
  test(`접근성과 좁은 화면: ${name}`, async ({ page }) => {
    await setup(page);
    await page.goto(`${ADMIN}/suppliers${path}`);
    await expect(page.getByRole("heading", { level: 1 })).toBeVisible();
    await expect(page.getByText("불러오는 중…")).toHaveCount(0);
    expect((await new AxeBuilder({ page }).include("main").analyze()).violations.map((v) => `${v.id}: ${v.nodes[0].html}`)).toEqual([]);
    await fits(page);
  });
