import { expect, test, type Page } from "@playwright/test";
import AxeBuilder from "@axe-core/playwright";
import { ADMIN, adminSession, json } from "./lib";

// 못 찾은 결품 닫기 (STB-121, IM-1601 A)와 정책값 바꾸기 (STB-127, CM-59 A·CM-61 A). 가짜 응답이라 재고가 그대로인지는 백엔드 시험과 실제 서버 시험이 본다.
const exception = (o: object = {}) => ({
  stockExceptionId: 71, stockExceptionTypeCd: "FIELD_DISCOVERY", stockId: 9, targetStockId: 9, inboundPlanId: null, warehouseId: 1, warehouseNm: "이천 출고 센터", stockExceptionStatusCd: "CHECKING",
  detectedAt: "2026-12-25T10:00:00", lastReconciliationRunId: null, firstReconciliationRunId: null, handlingCn: "[DLV_PICK:51:K1234567] 피킹 결품 2개", processedAt: null, processedByAdminUserId: null, rowVer: 3, outdated: false,
  skuNo: "SKU9", styleNo: "MW26FWKN101", styleNm: "니트", colorDisplayNm: "네이비", sizeCd: "M", normalQty: 5, defectiveQty: 0, reservedQty: 0, allocatedQty: 1, pickShortageQty: 2, ...o,
});
async function open(page: Page, o: object = {}, perms = ["INV_STOCK:READ", "INV_STOCK:WRITE"]) {
  await adminSession(page, perms);
  await page.route("**/api/admin/stocks/options", (r) => json(r, { brands: [], seasons: [], categories: [], stocktakeApprovalQty: 10 }));
  let now = exception(o);
  await page.route("**/api/admin/stock-exceptions/71", (r) => json(r, now));
  await page.goto(`${ADMIN}/stock-exceptions/71`);
  return (next: object) => { now = exception({ ...o, ...next }); };
}

test("못 찾은 결품: 찾아본 곳과 까닭을 적어야 닫고, 두 번 눌러도 한 번만 보낸다", async ({ page }) => {
  const set = await open(page);
  const sent: unknown[] = [];
  await page.route("**/71/pick-shortage-close", async (r) => {
    sent.push(r.request().postDataJSON());
    await new Promise((x) => setTimeout(x, 300));
    set({ stockExceptionStatusCd: "ADJUSTED", rowVer: 4, processedAt: "2026-12-25T13:00:00", processedByAdminUserId: 9 });
    await json(r, exception({ stockExceptionStatusCd: "ADJUSTED", rowVer: 4 }));
  });
  await expect(page.getByText("2장. 결품을 등록할 때 재고에서 이미 뺐습니다.")).toBeVisible();
  await expect(page.getByRole("button", { name: "조정 없음" })).toHaveCount(0);   // 서버도 409로 막는 처리
  await page.getByRole("button", { name: "못 찾음, 닫기" }).click();
  const d = page.getByRole("dialog", { name: "못 찾은 결품 닫기" });
  const save = d.getByRole("button", { name: "결품 2장 닫기" });
  await expect(save).toBeDisabled();
  await d.getByLabel(/^확인한 위치/).fill("A[1]");
  await expect(d.getByText("한 곳은 20자까지이고")).toBeVisible();
  await d.getByLabel(/^확인한 위치/).fill(" A-01-02 , A-01-03,A-01-02, ");
  await expect(save).toBeDisabled();
  await d.getByLabel(/^어떻게 찾아봤고/).fill("두 번 찾아도 없음");
  // 누른 자리에 창의 [취소]가 놓이면 색이 0.35초 동안 바뀐다. 다 바뀐 뒤의 대비를 잰다
  await page.evaluate(() => Promise.all(document.getAnimations().map((x) => x.finished.catch(() => {}))));
  expect((await new AxeBuilder({ page }).include("dialog").analyze()).violations).toEqual([]);
  await save.dblclick();
  await expect(page.getByRole("status").filter({ hasText: "못 찾은 결품 2장을 닫았습니다. 재고는 바뀌지 않았습니다." })).toBeVisible();
  expect(sent).toEqual([{ locations: ["A-01-02", "A-01-03"], handlingCn: "두 번 찾아도 없음", rowVer: 3 }]);
  await expect(page.getByRole("button", { name: "못 찾음, 닫기" })).toHaveCount(0);
});

test("못 찾은 결품: 서버가 거절하면 까닭을 보이고 쓴 글은 남는다", async ({ page }) => {
  await open(page);
  await page.route("**/71/pick-shortage-close", (r) => json(r, { code: "STOCK_EXCEPTION_STATE_CONFLICT", detail: "이미 처리한 예외입니다." }, 409));
  await page.getByRole("button", { name: "못 찾음, 닫기" }).click();
  const d = page.getByRole("dialog", { name: "못 찾은 결품 닫기" });
  await d.getByLabel(/^확인한 위치/).fill("A-01-02");
  await d.getByLabel(/^어떻게 찾아봤고/).fill("없음");
  await d.getByRole("button", { name: "결품 2장 닫기" }).click();
  await expect(d.getByRole("alert")).toBeVisible();
  await expect(d.getByLabel(/^확인한 위치/)).toHaveValue("A-01-02");
});

test("결품 예외의 실사 조정은 늘리는 것만 받는다", async ({ page }) => {
  await open(page);
  await page.getByRole("button", { name: "실사 조정" }).click();
  const d = page.getByRole("dialog", { name: "실사 조정" });
  await d.getByLabel(/^정상 증감/).fill("-1");
  await expect(d.getByRole("alert")).toContainText("피킹 결품으로 이미 재고를 뺀 예외라 더 줄일 수 없습니다");
  await expect(d.getByRole("button", { name: "조정", exact: true })).toBeDisabled();
});

test("결품이 아닌 현장 발견에는 새 단추가 없고, 쓰기 권한이 없으면 처리 단추가 없다", async ({ page }) => {
  await open(page, { pickShortageQty: 0 });
  await expect(page.getByRole("button", { name: "조정 없음" })).toBeVisible();
  await expect(page.getByRole("button", { name: "못 찾음, 닫기" })).toHaveCount(0);
});
test("결품 예외라도 조회 권한만 있으면 닫을 수 없다", async ({ page }) => {
  await open(page, {}, ["INV_STOCK:READ"]);
  await expect(page.getByText("처리는 재고 조정 권한이 있는 관리자가 합니다.")).toBeVisible();
  await expect(page.getByRole("button", { name: "못 찾음, 닫기" })).toHaveCount(0);
});

const policy = (codeId: number, codeCd: string, o: object = {}) => ({
  codeId, codeCd, codeNm: codeCd, codeEnglishNm: codeCd, codeDesc: null, sortSn: 10, useYn: "Y", adminValueEditYn: "Y", rowVer: 2, editLockReasonCd: null,
  attr1Val: "3000", attr2Val: "KRW", attr3Val: "INTEGER", attr4Val: "0", attr5Val: "100000", ...o,
});
const group = { codeGroupId: 1, codeGroupCd: "ORDER_POLICY", codeGroupNm: "주문 정책값", codeGroupEnglishNm: "Order policy", ownerDomainCd: "ORD", useYn: "Y", codeGroupDesc: null, valueCnt: 3, checkColumnCnt: 0, policyGroupYn: "Y", rowVer: 1 };
test("정책값: 까닭 없이는 저장하지 못하고, 승인 기준 값은 바꾸는 단추 대신 까닭을 보인다", async ({ page }) => {
  await adminSession(page, ["SYS_CODE:READ", "SYS_CODE:WRITE"]);
  const detail = { ...group, attrs: [], columns: [], values: [
    policy(1, "BASE_DELIVERY_FEE", { applyScopeCd: "NEW_TRANSACTION" }),
    policy(2, "STOCKTAKE_APPROVAL_QTY", { adminValueEditYn: "N", editLockReasonCd: "APPROVAL_CRITERION" }),
    policy(3, "ORDER_IP_RETENTION", { adminValueEditYn: "N", editLockReasonCd: "MIGRATION_ONLY" }),
    policy(4, "AUTO_PURCHASE_CONFIRM_DAYS", { applyScopeCd: "NEW_TRANSACTION" }), policy(5, "UNKNOWN_SCOPE", { applyScopeCd: null }),
  ] };
  await page.route("**/api/admin/codes/groups?**", (r) => json(r, [group]));
  await page.route("**/api/admin/codes/groups/ORDER_POLICY", (r) => json(r, detail));
  let sent: unknown;
  await page.route("**/api/admin/codes/policies/1", (r) => { sent = r.request().postDataJSON(); return json(r, detail); });
  await page.goto(`${ADMIN}/codes?policy=Y&group=ORDER_POLICY`);
  const row = (k: string) => page.getByRole("row").filter({ hasText: k });
  await expect(row("STOCKTAKE_APPROVAL_QTY")).toContainText("승인 기준이라 화면에서 바꿀 수 없음");
  await expect(row("ORDER_IP_RETENTION")).toContainText("화면에서 바꿀 수 없음. 배포로만");
  await expect(page.getByRole("button", { name: "수정" })).toHaveCount(3);
  for (const [k, text] of [["AUTO_PURCHASE_CONFIRM_DAYS", "새로 배송 완료되는 상품부터 적용됩니다."], ["UNKNOWN_SCOPE", "언제부터 적용되는지 확인되지 않은 값입니다."]]) {
    await row(k).getByRole("button", { name: "수정" }).click();
    const x = page.getByRole("dialog", { name: `정책값 ${k}` });
    await expect(x).toContainText(text);
    await x.getByRole("button", { name: "취소" }).click();
  }
  await row("BASE_DELIVERY_FEE").getByRole("button", { name: "수정" }).click();
  const d = page.getByRole("dialog", { name: "정책값 BASE_DELIVERY_FEE" });
  await expect(d.getByText("새 거래부터 적용됩니다. 이미 있는 거래는 그대로입니다.")).toBeVisible();
  await d.getByLabel(/^새 값/).fill("3500");
  const save = d.getByRole("button", { name: "저장" });
  await expect(save).toBeDisabled();
  await d.getByLabel("바꾸는 까닭 (필수)").fill(" 택배 단가 인상 ");
  await save.click();
  await expect(d).toBeHidden();
  expect(sent).toEqual({ value: "3500", rowVer: 2, reason: "택배 단가 인상" });
});
