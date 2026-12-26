import { expect, test } from "../../lib/fixtures";
import { H } from "../../lib/member";

// 근거: prd_content.py PC-127 A·PC-304 A — 숨긴 컬러는 공개·구매 불가. 자료는 36번/현장에서 사전에 준비한다.
test("모든 컬러 숨김: 직접 주소는 404, 공개 상품 대조군은 유지, 재조회", async ({ page }) => {
  const hidden = process.env.E2E_ALL_COLORS_HIDDEN_STYLE;
  const visible = process.env.E2E_VISIBLE_CONTROL_STYLE;
  expect(hidden, "자료의 잘못: 모든 컬러 DISPLAY_YN=N인 공개 스타일 번호 필요").toBeTruthy();
  expect(visible, "자료의 잘못: 공개 컬러가 있는 별도 대조 스타일 번호 필요").toBeTruthy();
  expect(hidden).not.toBe(visible);
  for (let read = 0; read < 2; read++) {
    const control = await page.request.get(`/api/products/${encodeURIComponent(visible!)}`, { headers: H });
    expect(control.status(), "환경/자료: 공개 대조군 조회 실패").toBe(200);
    const response = await page.request.get(`/api/products/${encodeURIComponent(hidden!)}`, { headers: H });
    expect(response.status()).toBe(404);
    await page.goto(`/products/${encodeURIComponent(hidden!)}`);
    await expect(page.getByText("404", { exact: true }).first()).toBeVisible();
    await expect(page.getByRole("region", { name: "Purchase options" })).toHaveCount(0);
  }
});
