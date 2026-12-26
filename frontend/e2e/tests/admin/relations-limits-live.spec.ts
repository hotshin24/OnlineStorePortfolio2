import { browserNo, pickStyle } from "../../lib/admin";
import { expect, mdAdmin, planAdmin, test } from "../../lib/adminFixtures";
import { H } from "../../lib/member";

test("연관 상품: 등록 → 고객에게 노출 → 숨기기 → 재조회해 제외", async ({ admin, page, shop, browserName }) => {
  const base = await pickStyle(admin, 60 + browserNo(browserName) * 2);
  const target = await pickStyle(admin, 61 + browserNo(browserName) * 2);
  const path = `/api/admin/styles/${base.STYLE_ID}/relations`;
  const title = `함께 입기 ${Date.now()}`;
  await admin.call("POST", path, { baseColorId: null, type: "COORDINATION", styleId: target.STYLE_ID, colorId: null, title, startAt: null, endAt: null });
  type Relation = { relationId: number; rowVersion: number; title: string; on: boolean };
  const read = async () => (await admin.call<{ items: Relation[] }>("GET", path)).items.find(x => x.title === title)!;
  const row = await read();
  expect(row).toBeTruthy(); expect(row.on).toBe(true);
  const seen = async () => {
    const r = await shop.customer.get(`/api/products/${base.STYLE_NO}/related`, { headers: H });
    expect(r.ok(), await r.text()).toBe(true);
    return (await r.text()).includes(title);
  };
  expect(await seen()).toBe(true);
  await page.goto(`/products/styles/${base.STYLE_ID}`);
  await expect(page.locator("main")).toContainText(title);
  await admin.call("PUT", `${path}/${row.relationId}/on`, { rowVersion: row.rowVersion, on: false });
  expect((await read()).on).toBe(false); expect(await seen()).toBe(false);
  await page.reload();
  await expect(page.getByRole("row").filter({ hasText: title })).toContainText("숨김");
});

// 근거: prd_content.py PC-48 재확인 A·할인한도-5 수정 B — 인상은 다른 결재자 승인 뒤 효력이 생긴다.
test("할인 한도: MD 요청 → 다른 관리자 승인 → 재조회, 원래 한도로 복원", async ({ admin, page, browserName }) => {
  const style = await pickStyle(admin, 70 + browserNo(browserName));
  const path = `/api/admin/styles/${style.STYLE_ID}/discount-limit`;
  type Limit = { limitRt: number | null; endAt: string | null; effectiveRt: number; history: { id: number; statusCd: string }[] };
  const md = await mdAdmin(), plan = await planAdmin();
  const before = await admin.call<Limit>("GET", path);
  let requestedId: number | undefined;
  try {
    const rt = Math.min(100, before.effectiveRt + 1);
    expect(rt).toBeGreaterThan(before.effectiveRt);
    const pending = await md.call<{ id: number; statusCd: string }>("POST", path, { limitRt: rt, endAt: null, reasonCd: "SEASON_OFF", reasonCn: "한도 실서버 시험", seenLimitRt: before.limitRt, seenEndAt: before.endAt });
    requestedId = pending.id;
    expect(pending.statusCd).toBe("PENDING");
    const waiting = await admin.call<Limit>("GET", path);
    expect(waiting.effectiveRt).toBe(before.effectiveRt);
    expect(waiting.history.find(x => x.id === pending.id)?.statusCd).toBe("PENDING");
    await plan.call("POST", `/api/admin/discount-limit-changes/${pending.id}/approve`, { comment: "분리 승인 시험" });
    const approved = await admin.call<Limit>("GET", path);
    expect(approved.effectiveRt).toBe(rt);
    expect(approved.history.find(x => x.id === pending.id)?.statusCd).toBe("APPROVED");
    await page.goto(`/products/styles/${style.STYLE_ID}`);
    await expect(page.locator("main")).toContainText("한도 실서버 시험");
  } finally {
    try {
      // 근거: C34-005 1항 — 가격 결재 권한자로 복원하며, 본문 실패에도 원래 값을 재조회한다.
      const snapshot = await admin.call<Limit>("GET", path);
      if (requestedId !== undefined && snapshot.history.some(x => x.id === requestedId && x.statusCd === "PENDING")) {
        await md.call("POST", `/api/admin/discount-limit-changes/${requestedId}/revoke`, {});
      }
      const current = await admin.call<Limit>("GET", path);
      if (current.limitRt !== before.limitRt || current.endAt !== before.endAt) {
        await plan.call("POST", path, { limitRt: before.limitRt, endAt: before.endAt, reasonCd: "INPUT_CORRECTION", reasonCn: "시험 전 한도 복원", seenLimitRt: current.limitRt, seenEndAt: current.endAt });
      }
      const restored = await admin.call<Limit>("GET", path);
      expect(restored.limitRt).toBe(before.limitRt);
      expect(restored.endAt).toBe(before.endAt);
      expect(restored.effectiveRt).toBe(before.effectiveRt);
    } finally { await md.close(); await plan.close(); }
  }
});
