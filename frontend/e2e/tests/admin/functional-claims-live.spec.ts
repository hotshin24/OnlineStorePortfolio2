import { test, expect, dialog, choose } from "../../lib/adminFixtures";
import { ADMIN, SECOND_STATE } from "../../lib/env";
import { browserNo } from "../../lib/admin";

// 근거: prd_content.py L18 C·C34-010 F088 — 성적서 확인·타인 승인 뒤 게시되고 시험 표시를 내린 뒤에도 근거 행은 남긴다.
test("기능성 표시: 등록 → 검수 요청 → 타인 승인 → 재조회 → 게시 중지", async ({ page, admin, browserName, browser }) => {
  const styles = await admin.call<{ items: { STYLE_ID: number; STYLE_NO: string }[] }>("GET", "/api/admin/styles?page=1&size=50");
  const candidate = styles.items[browserNo(browserName)];
  expect(candidate).toBeTruthy();
  const existing = await admin.call<{ items: { type: string; status: string }[] }>("GET", `/api/admin/styles/${candidate.STYLE_ID}/claims`);
  const types = ["OTHER", "ANTIBACTERIAL", "COOLING", "HEAT_RETENTION", "UV_PROTECTION", "MOISTURE_WICKING", "WINDPROOF", "WATERPROOF", "WATER_REPELLENT"];
  const type = types.find(t => !existing.items.some(c => c.type === t && ["DRAFT", "IN_REVIEW", "POSTED"].includes(c.status)));
  expect(type).toBeTruthy();
  const text = `시험 결과 확인 ${Date.now().toString(36)}${Math.random().toString(36).slice(2, 5)}`;
  const base = `/api/admin/styles/${candidate.STYLE_ID}/claims`;
  type Claim = { claimId: number; rowVersion: number; text: string; status: string };
  const read = async () => (await admin.call<{ items: Claim[] }>("GET", base)).items.find(c => c.text === text);
  try {
  await page.goto("/products/functional-claims");
  await page.getByLabel("상품번호·이름 찾기").fill(candidate.STYLE_NO);
  await page.getByRole("region", { name: "상품 목록" }).getByRole("button", { name: candidate.STYLE_NO, exact: true }).click();
  await page.getByRole("button", { name: "새 기능성 표시", exact: true }).click();
  const d = dialog(page, "새 기능성 표시");
  await choose(d.getByRole("combobox", { name: "기능", exact: true }), type!);
  await d.getByLabel("고객에게 보일 문구", { exact: true }).fill(text);
  await d.getByLabel("시험 기관", { exact: true }).fill("화면 통합 시험 기관");
  await d.getByLabel("발급일", { exact: true }).fill(new Date(Date.now() - 86400000).toISOString().slice(0, 10));
  await d.getByLabel("시험 방법", { exact: true }).fill("통합 시험 근거 확인");
  await d.getByLabel("시험 결과", { exact: true }).fill("시험 문구 및 결과 확인");
  await d.getByLabel("시험성적서 PDF", { exact: true }).setInputFiles({ name: "검수성적서.pdf", mimeType: "application/pdf", buffer: Buffer.from("%PDF-1.4\n1 0 obj<</Type/Catalog>>endobj\ntrailer<</Root 1 0 R>>\n%%EOF\n") });
  await d.getByRole("checkbox", { name: "대상과 내용을 확인했습니다." }).check();
  await d.getByRole("button", { name: "확인 처리" }).click();
  await expect(d).toBeHidden();
  await page.getByRole("region", { name: "표시 목록" }).getByRole("button", { name: text, exact: true }).click();
  await page.getByRole("button", { name: "검수 요청", exact: true }).click();
  const review = dialog(page, "검수 요청");
  await review.getByRole("checkbox", { name: "대상과 내용을 확인했습니다." }).check();
  await review.getByRole("button", { name: "확인 처리" }).click();
  await expect(review).toBeHidden();
  await expect(page.getByRole("region", { name: "상세" })).toContainText("검수 대기");
  const saved = await admin.call<{ items: { text: string; status: string }[] }>("GET", `/api/admin/styles/${candidate.STYLE_ID}/claims`);
  expect(saved.items.find(c => c.text === text)?.status).toBe("IN_REVIEW");
  const claim = (await read())!;
  const ctx = await browser.newContext({ storageState: SECOND_STATE, baseURL: ADMIN });
  try {
    const reviewer = await ctx.newPage();
    await reviewer.goto(`/products/functional-claims?styleId=${candidate.STYLE_ID}&claimId=${claim.claimId}`);
    await expect(reviewer.getByRole("button", { name: "표시 승인", exact: true })).toBeDisabled();
    const report = reviewer.waitForResponse(r => new URL(r.url()).pathname === `${base}/${claim.claimId}/report`);
    await reviewer.getByRole("button", { name: "시험성적서 열기", exact: true }).click();
    expect((await report).ok()).toBe(true);
    await reviewer.getByRole("button", { name: "표시 승인", exact: true }).click();
    const approve = dialog(reviewer, "표시 승인");
    await expect(approve.getByRole("button", { name: "확인 처리", exact: true })).toBeDisabled();
    for (const label of ["시험한 물건", "시험 조건", "원단과 완제품 버전", "문구가 시험 결과를 넘지 않음", "대상과 내용을 확인했습니다."]) await approve.getByRole("checkbox", { name: label, exact: true }).check();
    await approve.getByRole("button", { name: "확인 처리", exact: true }).click();
    await expect(approve).toBeHidden();
    await reviewer.reload();
    await expect(reviewer.getByRole("region", { name: "상세", exact: true })).toContainText("게시 중");
    expect((await read())?.status).toBe("POSTED");
  } finally { await ctx.close(); }
  } finally {
    const current = await read();
    if (current?.status === "POSTED") await admin.call("POST", `${base}/${current.claimId}/stop`, { rowVersion: current.rowVersion, reason: "TEXT_ERROR", detail: "시험 표시 정리" });
    else if (current?.status === "IN_REVIEW") await admin.call("POST", `${base}/${current.claimId}/reject`, { rowVersion: current.rowVersion, reason: "시험 종료" });
    const remaining = await read();
    if (remaining?.status === "DRAFT") await admin.call("DELETE", `${base}/${remaining.claimId}?rowVersion=${remaining.rowVersion}`);
    if (current?.status === "POSTED") {
      expect((await read())?.status).toBe("STOPPED");
      await page.reload();
      await expect(page.getByRole("region", { name: "상세", exact: true })).toContainText("중지");
    }
  }
});
