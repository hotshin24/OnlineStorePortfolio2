import { test, expect, dialog, choose } from "../../lib/adminFixtures";

test("검색 사전: 추천 낱말 찾기 → 종료 → 서버 상태 확인", async ({ page, admin }) => {
  const keyword = `검수${Date.now().toString(36)}${Math.random().toString(36).slice(2, 6)}`;
  const created = await admin.call<{ id: number }>("POST", "/api/admin/search-dictionary", { type: "RECOMMEND", keyword, why: "검색 사전 화면 통합 시험", sort: 0 });
  await page.goto("/search-dictionary");
  await page.getByLabel("낱말 찾기").fill(keyword);
  await page.getByRole("region", { name: "목록" }).getByRole("button", { name: keyword, exact: true }).click();
  await expect(page.getByRole("region", { name: "상세" })).toContainText("사용 중");
  await page.getByRole("button", { name: "사용 종료", exact: true }).click();
  const d = dialog(page, "사용 종료");
  await d.getByLabel("처리 사유", { exact: true }).fill("실제 서버 처리 완료 확인");
  await d.getByRole("checkbox", { name: "대상과 내용을 확인했습니다." }).check();
  await d.getByRole("button", { name: "확인 처리" }).click();
  await expect(d).toBeHidden();
  await expect(page.getByRole("region", { name: "상세" })).toContainText("종료");
  const saved = await admin.call<{ status: string }>("GET", `/api/admin/search-dictionary/${created.id}`);
  expect(saved.status).toBe("ENDED");
});

// 근거: dsp_content.py PM-83 A·C34-011 F087 — 등록한 동의어의 원문·대상 낱말이 다시 읽어도 보존된다.
test("검색 사전: 화면에서 동의어 등록 → 서버 값 확인", async ({ page, admin, shop }) => {
  const keyword = `동의${Date.now().toString(36)}${Math.random().toString(36).slice(2, 6)}`;
  // 근거: dsp_content.py PM-83 A·PM-84 A — 동의어를 더하면 결과 없던 고객 검색이 대상 낱말의 상품을 찾는다.
  const target = "니트";
  const search = async (q: string) => {
    const response = await shop.customer.get(`/api/search?${new URLSearchParams({ q, size: "40" })}`, { headers: { "X-Sales-Channel": "PC" } });
    expect(response.ok(), await response.text()).toBe(true);
    return await response.json() as { items: { styleNo: string }[] };
  };
  const control = await search(target);
  expect(control.items.length, "자료의 잘못: 대상 낱말에 공개 검색 상품이 필요함").toBeGreaterThan(0);
  expect((await search(keyword)).items).toHaveLength(0);
  await page.goto("/search-dictionary");
  await page.getByRole("button", { name: "새 낱말", exact: true }).click();
  const d = dialog(page, "새 낱말");
  await choose(d.getByRole("combobox", { name: "유형", exact: true }), "SYNONYM");
  await d.getByLabel("낱말", { exact: true }).fill(keyword);
  await d.getByLabel("바꿔 찾을 말 (한 줄에 하나)").fill(target);
  await d.getByLabel("등록·변경 사유").fill("동의어 등록 실제 서버 시험");
  await d.getByRole("checkbox", { name: "대상과 내용을 확인했습니다." }).check();
  await d.getByRole("button", { name: "확인 처리" }).click();
  await expect(d).toBeHidden();
  const id = new URL(page.url()).searchParams.get("id");
  expect(id).toBeTruthy();
  try {
    const saved = await admin.call<{ keyword: string; targets: string[] }>("GET", `/api/admin/search-dictionary/${id}`);
    expect(saved.keyword).toBe(keyword);
    expect(saved.targets).toEqual([target]);
    await expect.poll(async () => (await search(keyword)).items.map(x => x.styleNo), { timeout: 60_000 }).toContain(control.items[0].styleNo);
    await page.reload();
    await expect(page.getByRole("region", { name: "상세" })).toContainText(keyword);
    await expect(page.getByRole("region", { name: "상세" })).toContainText(target);
  } finally {
    // 정리도 행 버전을 다시 읽어 자신의 시험 낱말만 종료한다.
    const current = await admin.call<{ rowVersion: number }>("GET", `/api/admin/search-dictionary/${id}`);
    await admin.call("POST", `/api/admin/search-dictionary/${id}/end`, { rowVersion: current.rowVersion, reason: "동의어 화면 시험 종료" });
    expect((await admin.call<{ status: string }>("GET", `/api/admin/search-dictionary/${id}`)).status).toBe("ENDED");
    await expect.poll(async () => (await search(keyword)).items.length, { timeout: 60_000 }).toBe(0);
  }
});
