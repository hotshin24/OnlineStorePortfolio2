import { expect, test, type Page } from "@playwright/test";
import { ADMIN, adminSession, json } from "./lib";

// 이미 파는 상품의 사이즈 안내 문구만 고치기 (사이즈수정 A): 두 칸만 보내고, 다른 관리자가 먼저 고쳤으면 창을 닫지 않고 알린다
const sku = (notice: string | null, rowVer: number) => ({ SKU_ID: 11, SKU_NO: "MW26FWCT101-BK-M", SIZE_CD: "M", BARCODE_NO: null, DISPLAY_YN: "Y", SALE_STATUS_CD: "ON_SALE", ROW_VER: rowVer, SIZE_NOTICE_CN: notice });
const style = (notice: string | null, rowVer: number, approvedAt: string | null = "2026-11-01T00:00:00") => ({
  style: { STYLE_ID: 1, STYLE_NO: "MW26FWCT101", STYLE_NM: "Wool Coat", STYLE_STAGE_CD: "SALES_REGISTRATION", REGISTRATION_STATUS_CD: approvedAt ? "APPROVED" : "DRAFT", SALE_STATUS_CD: "ON_SALE", FIRST_REGISTRATION_APPROVED_AT: approvedAt, ROW_VER: 1 },
  content: {}, saleDetail: {}, media: [], pendingRevision: null, history: [], names: {}, missing: [], priceReady: true, inspectionRequestedBy: null, generations: [],
  colors: [{ STYLE_COLOR_ID: 5, COLOR_CD: "BK", COLOR_DISPLAY_NM: "Black", FIRST_APPROVED_AT: approvedAt, SALE_STATUS_CD: "ON_SALE", DISPLAY_YN: "Y", ROW_VER: 1, SKUS: [sku(notice, rowVer)] }],
});
async function open(page: Page, now: () => object) {
  await adminSession(page, ["PRD_STYLE:READ", "PRD_STYLE:WRITE"], []);
  await page.route("**/api/admin/styles/options", (r) => json(r, { brands: [], seasons: [], categories: [], colors: [], mds: [], columns: {}, codes: {} }));
  await page.route("**/api/admin/styles/1", (r) => json(r, now()));
  await page.route("**/api/admin/styles/1/prices", (r) => json(r, []));
  await page.goto(`${ADMIN}/products/styles/1`);
  await expect(page.getByRole("heading", { level: 1 })).toContainText("Wool Coat");
}
const dialog = (page: Page) => page.getByRole("dialog", { name: "사이즈 안내 MW26FWCT101-BK-M" });

test("사이즈 안내: 문구와 행 버전만 보내고, 비우면 없앤다", async ({ page }) => {
  let notice: string | null = "Runs small.", ver = 3;
  const sent: unknown[] = [];
  await open(page, () => style(notice, ver));
  await page.route("**/api/admin/skus/11/size-notice", (r) => {
    const b = r.request().postDataJSON();
    sent.push(b);
    notice = b.sizeNotice;
    return json(r, { id: 11, rowVer: ++ver });
  });
  await page.getByRole("button", { name: "사이즈 안내", exact: true }).click();
  await expect(dialog(page)).toContainText("영문으로 적어 주세요");
  await expect(dialog(page).getByRole("button", { name: "저장" })).toBeDisabled();
  await dialog(page).getByLabel(/^사이즈 안내 문구/).fill(" Runs 2cm shorter. ");
  await dialog(page).getByRole("button", { name: "저장" }).click();
  await expect(page.getByText("사이즈 안내 문구를 저장했습니다.")).toBeVisible();
  await page.getByRole("button", { name: "사이즈 안내", exact: true }).click();
  await dialog(page).getByLabel(/^사이즈 안내 문구/).fill("");
  await dialog(page).getByRole("button", { name: "저장" }).click();
  await expect(page.getByText("사이즈 안내 문구를 없앴습니다.")).toBeVisible();
  expect(sent).toEqual([{ rowVer: 3, sizeNotice: "Runs 2cm shorter." }, { rowVer: 4, sizeNotice: null }]);
});

test("사이즈 안내: 다른 관리자가 먼저 고쳤으면 쓴 글을 남긴 채 알리고, SKU 편집 창의 문구 칸은 잠겨 있다", async ({ page }) => {
  await open(page, () => style("Runs small.", 3));
  await page.route("**/api/admin/skus/11/size-notice", (r) => json(r, { code: "ROW_VERSION_CONFLICT", detail: "다른 관리자가 먼저 고쳤습니다." }, 409));
  await page.getByRole("button", { name: "사이즈 안내", exact: true }).click();
  await dialog(page).getByLabel(/^사이즈 안내 문구/).fill("Runs large.");
  await dialog(page).getByRole("button", { name: "저장" }).click();
  await expect(dialog(page).getByRole("alert")).toBeVisible();
  await expect(dialog(page).getByLabel(/^사이즈 안내 문구/)).toHaveValue("Runs large.");
  await dialog(page).getByRole("button", { name: "취소" }).click();
  await page.getByRole("row", { name: /MW26FWCT101-BK-M/ }).getByRole("button", { name: "편집" }).click();
  await expect(page.getByRole("dialog").getByLabel(/^사이즈 안내 문구/)).toBeDisabled();
});

test("사이즈 안내: 승인 전 컬러에는 단추가 없고 SKU 편집에서 적는다", async ({ page }) => {
  await open(page, () => style(null, 1, null));
  await expect(page.getByRole("button", { name: "사이즈 안내", exact: true })).toHaveCount(0);
  await page.getByRole("row", { name: /MW26FWCT101-BK-M/ }).getByRole("button", { name: "편집" }).click();
  await expect(page.getByRole("dialog").getByLabel(/^사이즈 안내 문구/)).toBeEnabled();
});
