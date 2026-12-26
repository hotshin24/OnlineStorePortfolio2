import { browserNo, pickStyle } from "../../lib/admin";
import { expect, mdAdmin, planAdmin, test, dialog, choose } from "../../lib/adminFixtures";
import { H } from "../../lib/member";

// 근거: prd_content.py 14 B 및 C34-014 F090 — 화면에서 등록·숨김 뒤 관리자와 고객 응답을 다시 읽는다.
test("연관 상품: 등록 → 고객에게 노출 → 숨기기 → 재조회해 제외", async ({ admin, page, shop, browserName }) => {
  const base = await pickStyle(admin, 60 + browserNo(browserName) * 2);
  const path = `/api/admin/styles/${base.STYLE_ID}/relations`;
  const existing = await admin.call<{ items: { styleId: number }[] }>("GET", path);
  const used = new Set([base.STYLE_ID, ...existing.items.map(x => x.styleId)]);
  let target: Awaited<ReturnType<typeof pickStyle>> | undefined;
  for (let slot = 61 + browserNo(browserName) * 2; slot >= 0; slot--) {
    const candidate = await pickStyle(admin, slot);
    if (!used.has(candidate.STYLE_ID)) { target = candidate; break; }
  }
  if (!target) throw new Error("자료의 잘못: 중복이 아닌 연관 상품 후보 없음");
  const title = `함께 입기 ${Date.now()}`;
  await page.goto(`/products/styles/${base.STYLE_ID}`);
  await page.getByRole("button", { name: "어울리는 상품 넣기", exact: true }).click();
  const d = dialog(page, "어울리는 상품 넣기");
  await expect(d.getByRole("button", { name: "넣기", exact: true })).toBeDisabled();
  await choose(d.getByRole("combobox", { name: "관계 (필수)", exact: true }), "COORDINATION");
  await d.getByLabel("상품 찾기 (품번이나 이름, 두 글자부터)").fill(target.STYLE_NO);
  await d.getByRole("button", { name: "찾기", exact: true }).click();
  await d.getByRole("list", { name: "찾은 상품" }).getByRole("button", { name: new RegExp(target.STYLE_NO) }).click();
  await d.getByLabel("고객에게 보일 문구 (예: 같은 원단의 바지)").fill(title);
  await d.getByRole("button", { name: "넣기", exact: true }).click();
  await expect(d).toBeHidden();
  type Relation = { relationId: number; rowVersion: number; title: string; on: boolean };
  const read = async () => (await admin.call<{ items: Relation[] }>("GET", path)).items.find(x => x.title === title)!;
  try {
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
    await page.reload();
    const selected = page.getByRole("row").filter({ hasText: title });
    await expect(selected).toContainText(target.STYLE_NO);
    await selected.getByRole("button", { name: /숨기기$/ }).click();
    await expect(selected).toContainText("숨김");
    expect((await read()).on).toBe(false); expect(await seen()).toBe(false);
    await page.reload();
    await expect(page.getByRole("row").filter({ hasText: title })).toContainText("숨김");
  } finally {
    // 근거: C34-014 반복 가능 — 실패한 실행의 신규 연관도 제거하고 다시 읽는다.
    const current = await read();
    if (current) await admin.call("DELETE", `${path}/${current.relationId}?rowVersion=${current.rowVersion}`);
    expect((await admin.call<{ items: Relation[] }>("GET", path)).items.some(x => x.title === title)).toBe(false);
  }
});

// 근거: prd_content.py PC-48 재확인 A·할인한도-5 수정 B — 인상은 다른 결재자 승인 뒤 효력이 생긴다.
test("할인 한도: MD 요청 → 다른 관리자 승인 → 재조회, 원래 한도로 복원", async ({ admin, page, browserName }) => {
  type Limit = { limitRt: number | null; endAt: string | null; effectiveRt: number; history: { id: number; statusCd: string }[] };
  // 근거: C34-013 2항·PC-48 재확인 A — 현재 한도를 읽고 인상 여지가 있는 상품으로 요청한다.
  let selection: { style: Awaited<ReturnType<typeof pickStyle>>; path: string; before: Limit } | undefined;
  for (let slot = 70 + browserNo(browserName); slot >= 0; slot--) {
    const style = await pickStyle(admin, slot);
    const path = `/api/admin/styles/${style.STYLE_ID}/discount-limit`;
    const before = await admin.call<Limit>("GET", path);
    if (before.effectiveRt < 99 && !before.history.some(x => x.statusCd === "PENDING")) { selection = { style, path, before }; break; }
  }
  if (!selection) throw new Error("자료의 잘못: 인상 가능한 할인 한도 후보 없음");
  const { style, path, before } = selection;
  const md = await mdAdmin(), plan = await planAdmin();
  let requestedId: number | undefined;
  try {
    // 근거: tools/pdfgen/prd/col_review.py 정책 한도 0~99 — 상한 안에서 현재 값보다 1 올린다.
    const rt = before.effectiveRt + 1;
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
    // 근거: 승인된 할인한도_설계안_2026-12-25.md 2장·V46 DISCOUNT_LIMIT_CHANGE_STATUS — 승인과 함께 한도가 적용되므로 APPLIED다.
    expect(approved.history.find(x => x.id === pending.id)?.statusCd).toBe("APPLIED");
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
