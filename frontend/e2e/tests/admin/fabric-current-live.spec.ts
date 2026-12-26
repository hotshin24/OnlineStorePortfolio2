import { test, expect, secondAdmin } from "../../lib/adminFixtures";
import { CUSTOMER } from "../../lib/env";
import { H } from "../../lib/member";

type Row = { styleFabricId: number; rowVersion: number; state: string; part: string; piece: number; colorId: number | null };
type View = { rows: Row[]; textNow: string | null; textAfter: string | null };
// 근거: prd_content.py 24 D·24-1 A·M-1 B·12 C 및 C34-038 — 확인된 원단 혼용률이 고객 소재 원천이다. 타인 확인 상세 정책 번호는 근거 없음(31번 확인 필요).
test("F088 원단 연결: 타인 확인→CURRENT→고객 소재→연결 끝내기", async ({ admin, shop, browser }) => {
  const other = await secondAdmin();
  const list = await shop.customer.get("/api/products?size=40", { headers: H });
  expect(list.ok()).toBe(true);
  const cards = (await list.json()).items as { styleNo: string }[];
  let styleId = 0, styleNo = "";
  const slot = { colorId: null, piece: 1, part: "LINING" };
  try {
    for (const card of cards) {
      const styles = await admin.call<{ items: { STYLE_ID: number; STYLE_NO: string }[] }>("GET", `/api/admin/styles?keyword=${card.styleNo}`);
      const style = styles.items.find(s => s.STYLE_NO === card.styleNo);
      if (!style) continue;
      const view = await admin.call<View>("GET", `/api/admin/styles/${style.STYLE_ID}/fabrics`);
      if (!view.rows.some(r => r.part === slot.part && r.piece === 1 && r.colorId === null && r.state !== "ENDED")) { styleId = style.STYLE_ID; styleNo = card.styleNo; break; }
    }
    expect(styleId, "자료의 잘못: 안감 연결이 없는 고객 공개 상품 필요").toBeGreaterThan(0);
    const options = await admin.call<Record<string, { code: string; name: string }[]>>("GET", "/api/admin/fabrics/options");
    const fiber = options.FIBER[0], code = `V${Date.now().toString(36)}`.toUpperCase();
    const fabric = await admin.call<{ fabricId: number; rowVersion: number }>("POST", "/api/admin/fabrics", {
      code, name: code, structure: options.FABRIC_STRUCTURE[0].code, composition: [{ fiber: fiber.code, rate: 100 }],
    });
    const attached = await admin.upload<{ rowVersion: number }>(`/api/admin/fabrics/${fabric.fabricId}/evidence`, {
      rowVersion: String(fabric.rowVersion), file: { name: "C34-038.pdf", mimeType: "application/pdf", buffer: Buffer.from("%PDF-1.4\n1 0 obj<</Type/Catalog>>endobj\ntrailer<</Root 1 0 R>>\n%%EOF\n") },
    });
    await other.call("POST", `/api/admin/fabrics/${fabric.fabricId}/verify`, { rowVersion: attached.rowVersion });
    const base = `/api/admin/styles/${styleId}/fabrics`;
    const before = await shop.customer.get(`/api/products/${styleNo}`, { headers: H });
    expect(before.ok()).toBe(true);
    const oldNotice = (await before.json()).itemNotice;
    await admin.call("PUT", base, { slot, seen: [], rows: [{ fabricId: fabric.fabricId }] });
    let view = await admin.call<View>("GET", base);
    const pending = view.rows.filter(r => r.state === "PENDING" && r.part === slot.part);
    expect(pending).toHaveLength(1);
    const seen = pending.map(r => ({ id: r.styleFabricId, rowVersion: r.rowVersion }));
    const notYet = await shop.customer.get(`/api/products/${styleNo}`, { headers: H });
    expect(notYet.ok()).toBe(true);
    expect((await notYet.json()).itemNotice).toEqual(oldNotice);
    try {
      await expect(admin.call("POST", `${base}/verify`, { slot, seen })).rejects.toThrow(/: 4\d\d/);
      await other.call("POST", `${base}/verify`, { slot, seen });
      view = await admin.call<View>("GET", base);
      expect(view.rows.find(r => r.styleFabricId === pending[0].styleFabricId)?.state).toBe("CURRENT");
      expect(view.textNow).toContain(`${fiber.name} 100%`);
      await expect.poll(async () => {
        const r = await shop.customer.get(`/api/products/${styleNo}`, { headers: H });
        expect(r.ok()).toBe(true);
        return (await r.json()).itemNotice?.["소재"];
      }).toBe(view.textNow);
      const customer = await browser.newContext({ baseURL: CUSTOMER });
      try {
        const page = await customer.newPage();
        await page.goto(`/products/${styleNo}`);
        await expect(page.getByText("Composition", { exact: true }).locator("xpath=following-sibling::dd[1]")).toHaveText(view.textNow!);
        await page.reload();
        await expect(page.getByText("Composition", { exact: true }).locator("xpath=following-sibling::dd[1]")).toHaveText(view.textNow!);
      } finally { await customer.close(); }
      await expect(other.call("POST", `${base}/verify`, { slot, seen })).rejects.toThrow(/: 409/);
    } finally {
      view = await admin.call<View>("GET", base);
      const current = view.rows.filter(r => r.styleFabricId === pending[0].styleFabricId && r.state === "CURRENT");
      if (current.length) await other.call("POST", `${base}/end`, { slot, seen: current.map(r => ({ id: r.styleFabricId, rowVersion: r.rowVersion })) });
      else await admin.call("PUT", base, { slot, seen, rows: [] });
      expect((await admin.call<View>("GET", base)).rows.filter(r => r.styleFabricId === pending[0].styleFabricId && r.state !== "ENDED")).toHaveLength(0);
    }
  } finally { await other.close(); }
});
