import { test, expect, dialog, secondAdmin, choose } from "../../lib/adminFixtures";

test("회원 제재: 새 회원 찾기 → 제재 등록 → 반려 → 서버 상태 확인", async ({ page, shop, admin }) => {
  const other = await secondAdmin();
  await other.call("POST", `/api/admin/members/${shop.member.memberNo}/sanctions`, { type: "ORDER", reasonCd: "OTHER", customerNotice: "테스트 계정의 관리자 처리 확인", memo: "독립 테스트 계정", endAt: null });
  await other.close();
  await page.goto("/members/sanctions");
  await page.locator("tbody tr").filter({ hasText: shop.member.memberNo }).getByRole("button").click();
  await page.getByRole("button", { name: "반려", exact: true }).click();
  const reject = dialog(page, /제재 #/);
  await reject.getByLabel("처리 사유", { exact: true }).fill("테스트 확인 완료");
  await reject.getByRole("checkbox").check();
  await reject.getByRole("button", { name: "확인 처리", exact: true }).click();
  await expect(reject).toBeHidden();
  await expect(page.getByRole("region", { name: "제재 상세" })).toContainText("REJECTED");
  const rows = await admin.call<{sanctionStatusCd: string}[]>("GET", `/api/admin/members/${shop.member.memberNo}/sanctions`);
  expect(rows).toHaveLength(1);
  expect(rows[0].sanctionStatusCd).toBe("REJECTED");
});

// 근거: content.py 제재 12-1·12-3, AD-58 고친 A·C34-010 F073 — 타인 승인으로 차단되고 해제 승인 뒤 이용 가능하다.
test("회원 제재: 타인 승인 → 주문 차단 → 해제 승인 → 주문 가능 재조회", async ({ page, shop, admin }) => {
  const other = await secondAdmin();
  const no = await shop.order(false);
  const created = await other.call<{ sanctionId: number }>("POST", `/api/admin/members/${shop.member.memberNo}/sanctions`, { type: "ORDER", reasonCd: "OTHER", customerNotice: "시험 주문 제한", memo: "새 시험 회원", endAt: null });
  type Row = { sanctionId: number; sanctionStatusCd: string; rowVer: number; releaseRequestedAt: string | null };
  const read = async () => (await admin.call<Row[]>("GET", `/api/admin/members/${shop.member.memberNo}/sanctions`)).find(s => s.sanctionId === created.sanctionId)!;
  const action = async (name: string, fill?: boolean) => {
    await page.getByRole("button", { name, exact: true }).click();
    const d = dialog(page, /제재 #/);
    if (fill) { await choose(d.getByRole("combobox", { name: "해제 사유" }), "APPEAL_ACCEPTED"); await d.getByLabel("처리 사유", { exact: true }).fill("시험 종료"); }
    await d.getByRole("checkbox").check();
    await d.getByRole("button", { name: "확인 처리", exact: true }).click();
    await expect(d).toBeHidden();
  };
  // 결제 전 주문의 품목을 읽어 동일한 입력으로 주문서 견적의 허용 여부만 비교한다.
  const detail = await shop.customer.get(`/api/members/orders/${no}`, { headers: { "X-Sales-Channel": "PC", Authorization: `Bearer ${shop.member.token}` } });
  expect(detail.ok()).toBe(true);
  const order = await detail.json();
  const quote = () => shop.customer.post("/api/members/orders/quote", { headers: { "X-Sales-Channel": "PC", Authorization: `Bearer ${shop.member.token}` }, data: { orderEntryPath: "CART", items: order.items.map((i: { skuId: number }) => ({ skuId: i.skuId, qty: 1 })) } });
  try {
    await page.goto(`/members/sanctions?id=${created.sanctionId}`);
    await action("승인");
    await page.reload();
    await expect(page.getByRole("region", { name: "제재 상세" })).toContainText("ACTIVE");
    expect((await read()).sanctionStatusCd).toBe("ACTIVE");
    const denied = await quote();
    expect(denied.ok()).toBe(false);
    expect((await denied.json()).code).toBe("MEMBER_RESTRICTED");
    await action("해제 요청", true);
    const requested = await read();
    expect(requested.sanctionStatusCd).toBe("ACTIVE");
    expect(requested.releaseRequestedAt).toBeTruthy();
    await other.call("POST", `/api/admin/sanctions/${created.sanctionId}/release-approve`, { rowVersion: requested.rowVer });
    await page.reload();
    await expect(page.getByRole("region", { name: "제재 상세" })).toContainText("RELEASED");
    expect((await read()).sanctionStatusCd).toBe("RELEASED");
    const allowed = await quote();
    expect(allowed.ok(), await allowed.text()).toBe(true);
  } finally {
    try {
      const current = await read();
      if (current.sanctionStatusCd === "ACTIVE") {
        if (!current.releaseRequestedAt) await admin.call("POST", `/api/admin/sanctions/${created.sanctionId}/release-request`, { rowVersion: current.rowVer, reasonCd: "APPEAL_ACCEPTED", reasonDesc: "시험 정리" });
        await other.call("POST", `/api/admin/sanctions/${created.sanctionId}/release-approve`, { rowVersion: (await read()).rowVer });
      } else if (current.sanctionStatusCd === "PENDING") await admin.call("POST", `/api/admin/sanctions/${created.sanctionId}/reject`, { rowVersion: current.rowVer, reason: "시험 정리" });
      await shop.customer.post(`/api/members/orders/${no}/cancel`, { headers: { "X-Sales-Channel": "PC", Authorization: `Bearer ${shop.member.token}` } }).then(r => expect(r.ok()).toBe(true));
    } finally { await other.close(); }
  }
});
