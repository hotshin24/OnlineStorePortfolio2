import { expect, test } from "../../lib/fixtures";
import { H, newMember } from "../../lib/member";

test("광고 수신: 켜기 → 재조회 → 철회 → 재조회해 개인 선택을 보존", async ({ page }) => {
  await newMember(page.request);
  await page.goto("/account#preferences");
  const email = page.getByRole("checkbox", { name: /News, offers and new arrivals by email/ });
  for (const on of [true, false]) {
    await email.setChecked(on);
    await page.getByRole("button", { name: "Save preferences" }).click();
    await expect(page.getByText(/Saved\./).first()).toBeVisible();
    await page.reload();
    if (on) await expect(email).toBeChecked();
    else await expect(email).not.toBeChecked();
  }
  await expect(page.getByRole("checkbox", { name: /SMS/ }).first()).not.toBeChecked();
});

test("취향: 관심 색 저장·재조회, 개인화 동의와 철회 또는 꺼짐 확인", async ({ page }) => {
  const member = await newMember(page.request);
  const headers = { ...H, Authorization: `Bearer ${member.token}` };
  const r = await page.goto("/account/taste");
  if (process.env.NEXT_PUBLIC_TASTE !== "on") {
    expect(r?.status()).toBe(404);
    await expect(page.getByRole("switch", { name: "Personalize my shopping" })).toHaveCount(0);
    return;
  }
  const read = async () => {
    const r = await page.request.get("/api/members/me/taste", { headers });
    expect(r.ok(), await r.text()).toBe(true);
    return r.json() as Promise<{ enabledAt: string | null; consentVersion: string | null; items: { source: string; target: { code?: string } }[] }>;
  };
  await page.getByRole("checkbox", { name: "Black", exact: true }).check();
  await page.getByRole("button", { name: "Save", exact: true }).click();
  await expect(page.getByText("Saved.", { exact: true })).toBeVisible();
  expect((await read()).items.some(x => x.source === "EXPLICIT" && x.target.code === "BLACK")).toBe(true);
  await page.reload(); await expect(page.getByRole("checkbox", { name: "Black", exact: true })).toBeChecked();
  const personalize = page.getByRole("switch", { name: "Personalize my shopping" });
  const before = await read();
  if (!before.consentVersion) {
    await expect(personalize).toBeDisabled();
    expect(before.enabledAt).toBeNull();
    return;
  }
  await personalize.click();
  // 근거: C-404 조건부 B·IM-1572 A — 동의 저장 완료 뒤 서버 값을 다시 읽는다.
  const onDialog = page.getByRole("dialog", { name: "Personalize my shopping", exact: true });
  await onDialog.getByRole("button", { name: "Turn on", exact: true }).click();
  await expect(onDialog).toBeHidden();
  expect((await read()).enabledAt).toBeTruthy();
  await page.reload(); await expect(personalize).toBeChecked();
  await personalize.click();
  const offDialog = page.getByRole("dialog", { name: "Turn off personalization?" });
  await offDialog.getByRole("button", { name: "Turn off", exact: true }).click();
  await expect(offDialog).toBeHidden();
  const off = await read();
  expect(off.enabledAt).toBeNull();
  expect(off.items.filter(x => x.source === "INFERRED")).toHaveLength(0);
  expect(off.items.some(x => x.target.code === "BLACK")).toBe(true);
  await page.reload(); await expect(personalize).not.toBeChecked();
});
