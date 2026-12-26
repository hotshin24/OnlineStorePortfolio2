import { expect, test } from "../../lib/fixtures";
import { buyableSku, H } from "../../lib/member";

for (const kind of ["single", "set"] as const) {
  // 근거: prd_content.py PC-143 A·PC-105 A, C34-012 F007 — 두 한도 중 작은 값, 세트도 독립 SKU로 판매한다.
  test(`F007 ${kind}: 컬러·사이즈별 구매 수량 경계와 옵션 재조회`, async ({ page }) => {
    test.setTimeout(180_000);
    const no = kind === "set" ? "MW26FWTS107" : (await buyableSku(page.request)).styleNo;
    const read = async () => {
      const r = await page.request.get(`/api/products/${no}`, { headers: H });
      expect(r.status()).toBe(200);
      return r.json();
    };
    const detail = await read();
    await page.goto(`/products/${no}`);
    const buy = page.getByRole("region", { name: "Purchase options" }).filter({ has: page.getByRole("group", { name: "Size" }) });
    let checked = 0;
    for (const color of detail.colors) {
      await buy.getByRole("button", { name: color.colorDisplayNm, exact: true }).click();
      for (const sku of color.skus) {
        if (!sku.purchasable || sku.soldOut) continue;
        const limits = [detail.perOrderLimitQty, sku.perOrderLimitQty].filter((n): n is number => typeof n === "number" && n > 0);
        // 화면 상한 이하의 명시적 정책 한도가 있는 SKU로 경계를 확인한다.
        if (!limits.length || Math.min(...limits) > 99) continue;
        const max = Math.min(...limits);
        await buy.getByRole("group", { name: "Size", exact: true }).getByRole("button", { name: sku.sizeCd, exact: true }).click();
        const qty = buy.getByRole("group", { name: "Quantity", exact: true });
        while (Number(await qty.getByRole("status").innerText()) > 1) await qty.getByRole("button", { name: "Decrease quantity" }).click();
        await expect(qty.getByRole("button", { name: "Decrease quantity" })).toBeDisabled();
        await expect(buy.getByText(`Maximum ${max} per order`, { exact: true })).toBeVisible();
        for (let n = 1; n < max; n++) await qty.getByRole("button", { name: "Increase quantity" }).click();
        await expect(qty.getByRole("status")).toHaveText(String(max));
        await expect(qty.getByRole("button", { name: "Increase quantity" })).toBeDisabled();
        const reread = await read();
        const saved = reread.colors.find((c: { colorCd: string }) => c.colorCd === color.colorCd).skus.find((s: { skuId: number }) => s.skuId === sku.skuId);
        expect(saved.perOrderLimitQty).toBe(sku.perOrderLimitQty);
        expect(saved.salePriceAmt).toBe(sku.salePriceAmt);
        checked++;
      }
    }
    expect(checked, "자료의 잘못: 명시적 한도를 가진 구매 가능 SKU 필요").toBeGreaterThan(0);
  });
}
