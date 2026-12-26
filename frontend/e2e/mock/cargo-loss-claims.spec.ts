import { expect, test, type Page } from "@playwright/test";
import AxeBuilder from "@axe-core/playwright";
import { ADMIN, adminSession, json } from "./lib";

// 해외 운송 손실 청구 (4차, 30번, IM-1607 A). 모양은 4차대금_API계약_28번.md 끝 절. 서버가 합쳐지기 전이라 가짜 응답으로 화면만 본다.
const M = "SCM_IMPORT_COST", WRITER = [`${M}:READ`, `${M}:WRITE`], APPROVER = [`${M}:READ`, `${M}:APPROVE`];
const day = (n: number) => new Date(Date.now() + 9 * 3_600_000 + n * 86_400_000).toISOString().slice(0, 10);   // 한국 날짜
const row = (over = {}) => ({
  cargoLossClaimNo: "LC2612-0001", cargoShipmentId: 5, billOfLadingNo: "DEMO-BL-01", lossClaimTypeCd: "INSURANCE", lossClaimStatusCd: "DRAFT", counterpartyVendorId: 81, counterpartyVendorNm: "시연 화물보험", lossConfirmedDt: day(-5), currencyCd: "USD",
  claimForeignAmt: 37.5, claimExchangeRateVal: 1390, claimKrwAmt: 52125, acceptedForeignAmt: null, receivedForeignAmt: 0, receivedKrwAmt: 0, claimDueDt: day(3), claimDueBasisCn: "약관 12조", submittedDt: null, counterpartyClaimNo: null, decidedDt: null, decisionReasonCn: null,
  requestedByAdminNm: null, requestedAt: null, approvedByAdminNm: null, approvedAt: null, closedAt: null, closeReasonCn: null, responsibleAdminUserId: 12, responsibleAdminNm: "최유나", rowVer: 2, createdAt: "2026-12-20T10:00:00", ...over,
});
const one = (over = {}, actions = {}) => ({ ...row(), items: [{ cargoShipmentItemId: 51, lostQty: 3, claimForeignAmt: 37.5, shippedQty: 60, planReceivedQty: 57 }], evidences: [{ sn: 1, kind: "LOSS_REPORT", uploadedAt: "2026-12-20T10:10:00" }], otherClaims: [], requestedByMe: false, ...over, actions });
const SHIP = { cargoShipmentId: 5, billOfLadingNo: "DEMO-BL-01", departedAt: `${day(-20)}T09:00:00`, items: [
  { cargoShipmentItemId: 51, purchaseOrderNo: "PO2612-0001", styleNm: "울 코트", colorNm: "블랙", sizeCd: "M", skuNo: "SKU-51", shippedQty: 60 }, { cargoShipmentItemId: 52, purchaseOrderNo: "PO2612-0001", styleNm: "울 코트", colorNm: "블랙", sizeCd: "L", skuNo: "SKU-52", shippedQty: 40 }] };

async function open(page: Page, perms: string[], detail: Record<string, unknown> = one()) {
  const s = { detail, sent: [] as { step: string; method: string; body: unknown }[], fail: null as Record<string, unknown> | null };
  await adminSession(page, perms);
  await page.route(/\/api\/admin\/cargo-loss-claims(\?.*)?$/, (r) => {
    if (r.request().method() === "POST") {
      s.sent.push({ step: "create", method: "POST", body: r.request().postDataJSON() });
      return s.fail ? json(r, s.fail, 409) : json(r, s.detail, 201);
    }
    return json(r, { page: 1, size: 50, totalCnt: 1, items: [row()] });
  });
  await page.route("**/api/admin/cargo-loss-claims/options", (r) => json(r, { counterparties: [{ externalVendorId: 81, vendorNm: "시연 화물보험", vendorTypeCd: "CARGO_INSURER" }, { externalVendorId: 82, vendorNm: "시연 포워더", vendorTypeCd: "FORWARDER" }], admins: [{ adminUserId: 12, adminNm: "최유나" }] }));
  await page.route("**/api/admin/cargo-loss-claims/LC2612-0001", (r) => {
    if (r.request().method() === "PUT") s.sent.push({ step: "change", method: "PUT", body: r.request().postDataJSON() });
    return json(r, s.detail);
  });
  await page.route(/cargo-loss-claims\/LC2612-0001\/(request|withdraw|reject|approve|submit|decision|cancel|evidences)$/, (r) => {
    const step = r.request().url().split("/").pop()!;
    s.sent.push({ step, method: "POST", body: step === "evidences" ? null : r.request().postDataJSON() });
    return s.fail ? json(r, s.fail, 409) : json(r, s.detail);
  });
  await page.route(/\/api\/admin\/cargo-shipments\?/, (r) => json(r, { page: 1, size: 50, totalCnt: 1, items: [{ cargoShipmentId: 5, billOfLadingNo: "DEMO-BL-01" }] }));
  await page.route("**/api/admin/cargo-shipments/5", (r) => json(r, SHIP));
  return s;
}
const clean = async (page: Page) => {
  expect((await new AxeBuilder({ page }).analyze()).violations.map((v) => v.id)).toEqual([]);
  expect(await page.evaluate(() => document.documentElement.scrollWidth - document.documentElement.clientWidth)).toBeLessThanOrEqual(0);
};
const go = async (page: Page) => { await page.goto(`${ADMIN}/cargo-loss-claims/LC2612-0001`); await expect(page.getByRole("heading", { level: 1 })).toContainText("LC2612-0001"); };
const choose = async (page: Page, name: string, option: string) => { await page.getByRole("combobox", { name }).click(); await page.getByRole("option", { name: option, exact: true }).click(); };
const dialog = (page: Page, name: string) => page.getByRole("dialog", { name });

test("목록: 기한이 가까운 청구를 먼저 알리고, 답 전과 0원을 나눈다", async ({ page }) => {
  await open(page, WRITER);
  await page.goto(`${ADMIN}/cargo-loss-claims`);
  await expect(page.getByRole("alert")).toContainText("아직 내지 않은 청구가 1건");
  const list = page.getByRole("region", { name: "운송 손실 청구 목록" });
  await expect(list).toContainText("3일 남음");
  await expect(list).toContainText("답 전");
  await expect(list).toContainText("USD 37.50");
  await expect(page.getByRole("link", { name: "청구 작성" })).toBeVisible();
  await clean(page);
});

test("작성: 유형에 맞는 상대만 고르고, 실은 수량을 넘으면 저장할 수 없으며, 합계를 미리 보인다", async ({ page }) => {
  const s = await open(page, WRITER);
  await page.goto(`${ADMIN}/cargo-loss-claims/new`);
  await page.getByLabel("B/L 번호 (앞부분만 적어도 됩니다)").fill("DEMO");
  await page.getByRole("button", { name: "찾기" }).click();
  await page.getByRole("radio", { name: "DEMO-BL-01" }).check();
  await choose(page, "유형", "보험금");
  await page.getByRole("combobox", { name: "청구할 상대" }).click();
  await expect(page.getByRole("option", { name: "시연 화물보험" })).toBeVisible();
  await expect(page.getByRole("option", { name: "시연 포워더" })).toHaveCount(0);
  await page.getByRole("option", { name: "시연 화물보험" }).click();
  await page.getByLabel("손실을 확인한 날").fill(day(-21));
  await expect(page.getByText(`배가 떠난 날(${day(-20)})부터`)).toBeVisible();
  await page.getByLabel("손실을 확인한 날").fill(day(-5));
  await page.getByLabel("청구 기한").fill(day(-6));
  await expect(page.getByText("청구 기한은 손실을 확인한 날부터여야 합니다.")).toBeVisible();
  await page.getByLabel("청구 기한").fill(day(3));
  await page.getByLabel(/^기한의 근거/).fill("약관 12조");
  await choose(page, "담당", "최유나");
  await choose(page, "통화", "미국 달러 (USD)");
  const qty = page.getByLabel("울 코트 블랙 / M 잃은 수량"), save = page.getByRole("button", { name: "저장" });
  await qty.fill("61");
  await page.getByLabel("울 코트 블랙 / M 청구할 금액").fill("37.50");
  await expect(page.getByText("실은 60개까지입니다.")).toBeVisible();
  await expect(save).toBeDisabled();
  await qty.fill("3");
  await expect(page.getByText("청구액 합계 USD 37.50")).toBeVisible();
  await clean(page);
  s.fail = { code: "CARGO_LOSS_CLAIM_STATE_CONFLICT", detail: "이 상품은 같은 유형으로 이미 청구했습니다: LC2612-0009", cargoLossClaimNo: "LC2612-0009" };
  await save.click();
  await expect(page.getByRole("link", { name: "LC2612-0009 보기" })).toHaveAttribute("href", "/cargo-loss-claims/LC2612-0009");
  s.fail = null;
  await save.click();
  await expect(page.getByRole("status").first()).toContainText("청구를 작성했습니다.");
  expect(s.sent.at(-1)).toEqual({ step: "create", method: "POST", body: { cargoShipmentId: 5, lossClaimTypeCd: "INSURANCE", counterpartyVendorId: 81, lossConfirmedDt: day(-5), currencyCd: "USD", claimDueDt: day(3), claimDueBasis: "약관 12조", responsibleAdminUserId: 12, items: [{ cargoShipmentItemId: 51, lostQty: 3, claimForeignAmt: 37.5 }] } });
});

test("요청한 사람에게는 승인 단추가 없고 까닭을 알린다. 다른 사람은 근거를 보고 승인한다", async ({ page }) => {
  const asked = { requestedAt: "2026-12-21T09:00:00", requestedByAdminNm: "최유나" };
  const s = await open(page, [...WRITER, `${M}:APPROVE`], one({ ...asked, requestedByMe: true }, { withdraw: true, reject: true, approve: false, cancel: true }));
  await go(page);
  await expect(page.getByText("내가 요청한 청구라 승인은 다른 사람이 해야 합니다.")).toBeVisible();
  await expect(page.getByRole("button", { name: "승인", exact: true })).toHaveCount(0);
  s.detail = one(asked, { approve: true, reject: true });
  await page.reload();
  await page.getByRole("button", { name: "승인", exact: true }).click();
  const d = dialog(page, "청구 승인");
  await expect(d).toContainText("USD 37.50 (약 52,125원)");
  await expect(d).toContainText("약관 12조");
  await expect(d).toContainText("상대에게 아무것도 보내지 않습니다.");
  await expect(d.getByRole("row").nth(1)).toContainText(/울 코트 블랙 \/ M\s*60\s*57\s*3/);
  await expect(d.getByText("모두 받음")).toHaveCount(0);
  await clean(page);
  await d.getByRole("button", { name: "승인", exact: true }).click();
  await expect(page.getByRole("status").first()).toContainText("승인했습니다.");
  expect(s.sent).toEqual([{ step: "approve", method: "POST", body: { rowVer: 2 } }]);
});

test("고칠 수 없는 청구의 고치기 주소를 열면 까닭을 알린다", async ({ page }) => {
  await open(page, WRITER, one({ requestedAt: "2026-12-21T09:00:00" }, { change: false, withdraw: true }));
  await page.goto(`${ADMIN}/cargo-loss-claims/LC2612-0001/edit`);
  await expect(page.getByRole("alert")).toContainText("승인을 요청한 뒤에는 고칠 수 없습니다.");
});

test("고치기: 선적과 유형은 그대로이고, 본 판 번호를 함께 보낸다", async ({ page }) => {
  const s = await open(page, WRITER, one({}, { change: true }));
  await page.goto(`${ADMIN}/cargo-loss-claims/LC2612-0001/edit`);
  await expect(page.getByRole("combobox", { name: "유형" })).toBeDisabled();
  await expect(page.getByLabel("B/L 번호 (앞부분만 적어도 됩니다)")).toHaveCount(0);
  await page.getByLabel("울 코트 블랙 / M 잃은 수량").fill("4");
  await page.getByRole("button", { name: "저장" }).click();
  await expect(page.getByRole("status").first()).toContainText("내용을 고쳤습니다.");
  expect(s.sent[0]).toMatchObject({ step: "change", body: { rowVer: 2, form: { cargoShipmentId: 5, items: [{ cargoShipmentItemId: 51, lostQty: 4, claimForeignAmt: 37.5 }] } } });
});

test("답 적기: 덜 인정하면 까닭이 필수이고, 더 인정했으면 상대의 답 증빙이 먼저다. 입금은 정산을 연 뒤라고 알린다", async ({ page }) => {
  const sent = { lossClaimStatusCd: "SUBMITTED", submittedDt: day(-2), approvedAt: "2026-12-22T09:00:00", approvedByAdminNm: "박서준", requestedAt: "2026-12-21T09:00:00", requestedByAdminNm: "최유나" };
  const s = await open(page, WRITER, one(sent, { decide: true, addEvidence: true }));
  await go(page);
  await page.getByRole("button", { name: "답 적기" }).click();
  const d = dialog(page, "답 적기"), save = d.getByRole("button", { name: "저장" });
  await d.getByLabel("인정한 금액 (USD)").fill("40");
  await expect(d.getByRole("alert")).toContainText("청구한 금액보다 많습니다.");
  await expect(save).toBeDisabled();
  await d.getByLabel("인정한 금액 (USD)").fill("25");
  await expect(save).toBeDisabled();
  await d.getByLabel("덜 인정한 까닭 (필수)").fill("1벌은 포장 불량");
  s.detail = one({ ...sent, lossClaimStatusCd: "DECIDED", acceptedForeignAmt: 25, decisionReasonCn: "1벌은 포장 불량" }, { decide: true });
  await save.click();
  expect(s.sent[0].body).toEqual({ rowVer: 2, acceptedForeignAmt: 25, decidedDt: day(0), reason: "1벌은 포장 불량", counterpartyClaimNo: null });
  await expect(page.getByText("USD 25.00 (1벌은 포장 불량)")).toBeVisible();
  await expect(page.getByText("들어온 돈은 정산을 연 뒤에 이 화면에서 적을 수 있습니다.")).toBeVisible();
  await clean(page);
});

test("기한이 지난 뒤 청구한 날을 적으면 경고하고, 남이 먼저 바꾸면 창은 열린 채 알린다", async ({ page }) => {
  const s = await open(page, WRITER, one({ claimDueDt: day(-1), requestedAt: "2026-12-21T09:00:00", approvedAt: "2026-12-22T09:00:00" }, { submit: true, cancel: true }));
  s.fail = { code: "ROW_VERSION_CONFLICT", detail: "다른 사람이 먼저 고쳤습니다." };
  await go(page);
  await expect(page.getByRole("heading", { level: 1 })).toContainText("1일 지남");
  await page.getByRole("button", { name: "청구한 것으로 적기" }).click();
  const d = dialog(page, "청구한 것으로 적기");
  await expect(d.getByRole("alert")).toContainText("지난 날입니다.");
  await d.getByRole("button", { name: "저장" }).click();
  await expect(d.getByText("다른 사람이 먼저 바꿨습니다.")).toBeVisible();
  expect(s.sent).toHaveLength(1);
});

test("권한이 없으면 화면도 메뉴도 없고, 조회만 있으면 작성할 수 없다", async ({ page }) => {
  await open(page, APPROVER);
  await page.goto(`${ADMIN}/cargo-loss-claims`);
  await expect(page.getByRole("region", { name: "운송 손실 청구 목록" })).toContainText("LC2612-0001");
  await expect(page.getByRole("link", { name: "청구 작성" })).toHaveCount(0);
  await page.goto(`${ADMIN}/cargo-loss-claims/new`);
  await expect(page.getByRole("heading", { name: "권한이 없습니다" })).toBeVisible();
});

test("모두 받은 상품이면 상세와 승인 창이 눈에 띄게 알린다", async ({ page }) => {
  await open(page, APPROVER, one({ requestedAt: "2026-12-21T09:00:00", requestedByAdminNm: "최유나", items: [{ cargoShipmentItemId: 51, lostQty: 3, claimForeignAmt: 37.5, shippedQty: 60, planReceivedQty: 60 }] }, { approve: true, reject: true }));
  await go(page);
  await expect(page.getByText("모두 받은 상품입니다.")).toBeVisible();
  await expect(page.getByRole("region", { name: "잃은 상품" }).getByText("모두 받음")).toBeVisible();
  await page.getByRole("button", { name: "승인", exact: true }).click();
  const d = dialog(page, "청구 승인");
  await expect(d.getByText("모두 받은 상품입니다.")).toBeVisible();
  await expect(d.getByRole("button", { name: "승인", exact: true })).toBeEnabled();   // 막지는 않는다
  await clean(page);
});

test("청구액보다 많이 인정받았으면 상대의 답 증빙과 까닭이 모두 있어야 저장된다", async ({ page }) => {
  const sent = { lossClaimStatusCd: "SUBMITTED", submittedDt: day(-2), requestedAt: "2026-12-21T09:00:00", approvedAt: "2026-12-22T09:00:00" };
  const s = await open(page, WRITER, one(sent, { decide: true, addEvidence: true }));
  await go(page);
  await page.getByRole("button", { name: "답 적기" }).click();
  const d = dialog(page, "답 적기"), save = d.getByRole("button", { name: "저장" });
  await d.getByLabel("인정한 금액 (USD)").fill("40");
  await d.getByLabel("더 인정한 까닭 (필수)").fill("운임도 함께 보상");
  await expect(d.getByRole("alert")).toContainText("증빙(종류: 상대의 답)으로 먼저 올리세요.");
  await expect(save).toBeDisabled();
  s.detail = one({ ...sent, evidences: [{ sn: 1, kind: "DECISION", uploadedAt: "2026-12-24T10:00:00" }] }, { decide: true });
  await page.reload();
  await page.getByRole("button", { name: "답 적기" }).click();
  await d.getByLabel("인정한 금액 (USD)").fill("40");
  await expect(save).toBeDisabled();
  await d.getByLabel("더 인정한 까닭 (필수)").fill("운임도 함께 보상");
  await clean(page);
  await save.click();
  await expect(page.getByRole("status").first()).toContainText("상대의 답을 적었습니다.");
  expect(s.sent[0]).toMatchObject({ step: "decision", body: { acceptedForeignAmt: 40, reason: "운임도 함께 보상" } });
});
