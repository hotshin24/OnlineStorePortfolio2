import { request } from "@playwright/test";
import { fileURLToPath } from "node:url";
import { test, expect, choose } from "../../lib/adminFixtures";
import { newMember } from "../../lib/member";
import { CUSTOMER } from "../../lib/env";

test("계정 합치기: 신청 → 목록에서 찾기 → 상세 취소 → 서버 상태 확인", async ({ page, admin }) => {
  const customer = await request.newContext({ baseURL: CUSTOMER });
  try {
    const source = await newMember(customer), target = await newMember(customer);
    await page.goto("/account-merges");
    await page.getByRole("button", { name: "합치기 신청", exact: true }).click();
    const d = page.getByRole("dialog", { name: "합치기 신청" });
    await d.getByLabel("없어지는 회원번호", { exact: true }).fill(source.memberNo);
    await d.getByLabel("남는 회원번호", { exact: true }).fill(target.memberNo);
    await choose(d.getByRole("combobox", { name: "본인 확인 방법" }), "CUSTOMER_SERVICE_DOCUMENT");
    const at = new Date(Date.now() + 9 * 3600_000 - 60_000).toISOString().slice(0, 16);
    await d.getByLabel("남는 계정 본인 확인 시각").fill(at);
    await d.getByLabel("없어지는 계정 확인 시각").fill(at);
    await choose(d.getByRole("combobox", { name: "합치는 사유" }), "DUPLICATE_SIGNUP");
    await choose(d.getByRole("combobox", { name: "서류 종류" }), "OTHER");
    await d.getByLabel("확인 서류", { exact: false }).setInputFiles(fileURLToPath(new URL("../../mock/stage-jacket.jpg", import.meta.url)));
    await d.getByLabel("주민등록번호 뒷자리가 가려진 서류임을 확인했습니다.").check();
    await d.getByLabel("처리 사유", { exact: true }).fill("서버 연동 시험: 중복 가입 확인");
    await d.getByLabel("대상과 처리 내용을 확인했습니다.").check();
    await d.getByRole("button", { name: "확인 처리" }).click();
    await expect(d).toBeHidden();
    const row = page.getByRole("region", { name: "목록", exact: true }).locator("tbody tr").filter({ hasText: source.memberNo });
    await row.getByRole("button").click();
    const id = Number(new URL(page.url()).searchParams.get("id"));
    expect(id).toBeGreaterThan(0);
    await expect(page.getByRole("region", { name: "상세", exact: true })).toContainText(target.memberNo);
    await page.getByRole("button", { name: "신청 취소·거절", exact: true }).click();
    const cancel = page.getByRole("dialog", { name: "신청 취소·거절" });
    await cancel.getByLabel("처리 사유", { exact: true }).fill("서버 연동 시험 완료 후 신청 취소");
    await cancel.getByLabel("대상과 처리 내용을 확인했습니다.").check();
    await cancel.getByRole("button", { name: "확인 처리" }).click();
    await expect(cancel).toBeHidden();
    await expect(page.getByRole("heading", { name: `신청 #${id} · 취소` })).toBeVisible();
    const saved = await admin.call<{ merge: { mergeStatusCd: string } }>("GET", `/api/admin/account-merges/${id}`);
    expect(saved.merge.mergeStatusCd).toBe("CANCELED");
  } finally { await customer.dispose(); }
});
