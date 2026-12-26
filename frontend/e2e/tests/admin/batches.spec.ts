import { type Page } from "@playwright/test";
import { browserNo } from "../../lib/admin";
import { dialog, expect, test, secondAdmin } from "../../lib/adminFixtures";

// 관리자 14 운영 배치·알림 (IM-716~IM-721): 배치 수동 실행 → 실행 상세 → 재실행, 사용 중지 → 다시 사용,
// 알림 발송 조회(회원번호) → 펼침, 템플릿 새 버전 → 검수 요청 → 다른 관리자 승인 → 사용 시작·이전 버전 종료 재조회.

const ok = async (page: Page, title: string | RegExp, okText: string) => {
  const d = dialog(page, title);
  await d.getByRole("button", { name: okText, exact: true }).click();
  await expect(d).toBeHidden();
};
/** 구역 카드 (제목 h2, 상세 칸 안의 가장 안쪽 section) */
const card = (page: Page, title: string | RegExp) =>
  page.locator("section").filter({ has: page.getByRole("heading", { level: 2, name: title, exact: typeof title === "string" }) }).last();

// 근거: bat_content.py BT-57 A·BT-18 A — 수동 실행과 재실행은 각각 실행 결과·원래 실행 번호를 남기며 실패는 성공이 아니다.
test("배치: 수동 실행 → 실행 상세 → 재실행, 사용 중지 → 다시 사용", async ({ page, browserName, admin }) => {
  test.setTimeout(180_000);
  const job = ["PAY_MONITOR", "PRD_PRICE_APPROVAL_EXPIRY", "PRD_DISPLAY_START"][browserNo(browserName)];
  type Run = { batchRunId: number; jobCd: string; batchRunStatusCd: string; rerunOfBatchRunId: number | null };
  type Job = { useYn: string; stopReasonCn: string | null; useStatusChangedAt: string | null; recentRuns: Run[] };
  const path = `/api/admin/batch-jobs/${job}`;
  const read = () => admin.call<Job>("GET", path);
  const before = await read();
  const oldIds = new Set(before.recentRuns.map(x => x.batchRunId));
  try {
    await page.goto(`/batches?job=${job}`);
    if (before.useYn === "N") {
      await card(page, "운영 칸").getByRole("button", { name: "다시 사용" }).click();
      await ok(page, `${job} 다시 사용`, "다시 사용");
    }
    await card(page, "수동 실행").getByRole("button", { name: "수동 실행" }).click();
    await ok(page, `${job} 수동 실행`, "실행");
    let manual: Run | undefined;
    await expect.poll(async () => {
      manual = (await read()).recentRuns.find(x => !oldIds.has(x.batchRunId));
      return manual?.batchRunStatusCd;
    }, { timeout: 60_000 }).toBe("SUCCEEDED");
    expect(manual!.jobCd).toBe(job);
    await page.goto(`/batches/runs/${manual!.batchRunId}`);
    await page.getByRole("button", { name: "재실행" }).first().click();
    await ok(page, `실행 #${manual!.batchRunId} 재실행`, "재실행");
    let rerun: Run | undefined;
    await expect.poll(async () => {
      rerun = (await read()).recentRuns.find(x => x.rerunOfBatchRunId === manual!.batchRunId);
      return rerun?.batchRunStatusCd;
    }, { timeout: 60_000 }).toBe("SUCCEEDED");
    expect(rerun!.batchRunId).not.toBe(manual!.batchRunId);
    await page.goto(`/batches/runs/${rerun!.batchRunId}`);
    await page.reload();
    const saved = await admin.call<Run>("GET", `/api/admin/batch-runs/${rerun!.batchRunId}`);
    expect(saved).toMatchObject({ jobCd: job, batchRunStatusCd: "SUCCEEDED", rerunOfBatchRunId: manual!.batchRunId });
    await page.goto(`/batches?job=${job}`);
    await card(page, "운영 칸").getByRole("button", { name: "사용 중지" }).click();
    await dialog(page, `${job} 사용 중지`).getByRole("textbox", { name: "중지 사유 (필수, 500자)" }).fill("점검 (화면 테스트)");
    await ok(page, `${job} 사용 중지`, "사용 중지");
    await page.reload();
    expect((await read()).useYn).toBe("N");
    await card(page, "운영 칸").getByRole("button", { name: "다시 사용" }).click();
    await ok(page, `${job} 다시 사용`, "다시 사용");
    await page.reload();
    expect((await read()).useYn).toBe("Y");
  } finally {
    // 공용 작업의 사용 상태와 중지 사유를 시험 전 값으로 복원한다.
    const current = await read();
    if (current.useYn !== before.useYn) {
      await admin.call("POST", `${path}/${before.useYn === "Y" ? "resume" : "stop"}`, {
        seenUseStatusChangedAt: current.useStatusChangedAt, reason: before.stopReasonCn,
      });
    }
    const restored = await read();
    expect(restored.useYn).toBe(before.useYn);
    expect(restored.stopReasonCn).toBe(before.stopReasonCn);
  }
});

test("알림 발송 조회: 주문한 회원의 발송 → 펼침", async ({ page, shop }) => {
  await shop.order();   // 결제 승인 반영에서 청약 확인·계약 서면 발송 행이 생김
  await page.goto("/notifications");
  const f = page.getByRole("form", { name: "발송 검색" });
  await f.getByRole("textbox", { name: "회원번호" }).fill(shop.member.memberNo);
  await f.getByRole("button", { name: "검색" }).click();
  const rows = page.getByRole("region", { name: "발송 결과" }).locator("tbody tr[aria-expanded]");
  await expect(rows.first()).toBeVisible();
  await rows.first().click();
  await expect(rows.first()).toHaveAttribute("aria-expanded", "true");
});

// 근거: ntf_content.py NT-10 A·NT-58 A — 새 버전은 타 관리자 승인 뒤 시작하며 이전 버전 종료와 같은 시각이다.
test("알림 템플릿: 새 버전 → 타 관리자 승인 → 사용 시작 → 버전 재조회", async ({ page, admin, browserName }) => {
  type Template = { notificationTemplateId: number; notificationTypeCd: string; notificationChannelCd: string; templateVer: number; templateApprovalStatusCd: string; useStartAt: string | null; useEndAt: string | null; updatedAt: string | null; bodyCn: string };
  // 근거: ntf_content.py NT-10 A·NT-58 A, C34-028 — 1차 화면에서 편집하는 청약 수신 통지의 이메일 버전을 사용한다.
  const all = (await admin.call<Template[]>("GET", "/api/admin/notification-templates"))
    .filter(t => ["ORD_ORDER_RECEIPT", "ORD_CONTRACT_DOCUMENT", "DLV_SHIPPED"].includes(t.notificationTypeCd) && t.notificationChannelCd === "EMAIL");
  const groups = [...new Set(all.map(t => `${t.notificationTypeCd}:${t.notificationChannelCd}`))].sort();
  const owned = (t: Template) => groups.indexOf(`${t.notificationTypeCd}:${t.notificationChannelCd}`) % 3 === browserNo(browserName);
  const current = all.filter(t => owned(t) && t.useStartAt && !t.useEndAt && !all.some(x => x.notificationTypeCd === t.notificationTypeCd && x.notificationChannelCd === t.notificationChannelCd && ["DRAFT", "IN_REVIEW"].includes(x.templateApprovalStatusCd)))[0];
  expect(current, "진행 중 버전이 없는 사용 중 템플릿 자료 필요").toBeTruthy();
  const old = current!;
  await page.goto(`/notifications/templates?id=${old.notificationTemplateId}`);
  await card(page, "문구").getByRole("button", { name: "새 버전", exact: true }).click();
  const d = dialog(page, /새 버전/);
  const body = `${old.bodyCn} `;
  await d.getByRole("textbox", { name: "본문 (필수)" }).fill(body);
  await d.getByRole("textbox", { name: "바꾼 이유 (필수, 500자)" }).fill("C34-017 버전 연결 시험");
  const created = page.waitForResponse(r => new URL(r.url()).pathname === "/api/admin/notification-templates" && r.request().method() === "POST");
  await ok(page, /새 버전/, "만들기");
  const response = await created;
  expect(response.ok()).toBe(true);
  const id = (await response.json() as Template).notificationTemplateId;
  const path = `/api/admin/notification-templates/${id}`;
  const read = async () => (await admin.call<{ template: Template }>("GET", path)).template;
  expect(id).not.toBe(old.notificationTemplateId);
  expect((await read()).templateVer).toBeGreaterThan(old.templateVer);
  await card(page, "문구").getByRole("button", { name: "검수 요청", exact: true }).click();
  await ok(page, /검수 요청$/, "검수 요청");
  await page.reload();
  await expect(card(page, "문구")).toContainText("내가 쓴 버전이라 승인·반려할 수 없습니다");
  const review = await read();
  expect(review.templateApprovalStatusCd).toBe("IN_REVIEW");
  const approver = await secondAdmin();
  try {
    const me = await admin.call<{ adminUserId: number }>("GET", "/api/admin/me");
    expect((await approver.call<{ adminUserId: number }>("GET", "/api/admin/me")).adminUserId).not.toBe(me.adminUserId);
    await approver.call("POST", `${path}/approve`, { expectStatusCd: review.templateApprovalStatusCd, expectUpdatedAt: review.updatedAt, vendorTemplateCd: `e2e_${id}` });
  } finally { await approver.close(); }
  expect((await read()).templateApprovalStatusCd).toBe("APPROVED");
  await page.reload();
  await card(page, "문구").getByRole("button", { name: "사용 시작", exact: true }).click();
  await ok(page, /사용 시작$/, "사용 시작");
  await page.reload();
  await expect(page.getByRole("region", { name: "상세" }).getByRole("heading", { level: 2 }).first()).toContainText("사용 중");
  const saved = await read();
  expect(saved.useStartAt).toEqual(expect.any(String));
  expect(saved.useEndAt).toBeNull();
  const versions = await admin.call<Template[]>("GET", `/api/admin/notification-templates?typeCd=${old.notificationTypeCd}&channelCd=${old.notificationChannelCd}`);
  expect(versions.find(t => t.notificationTemplateId === old.notificationTemplateId)?.useEndAt).toBe(saved.useStartAt);
  expect(versions.find(t => t.notificationTemplateId === old.notificationTemplateId)?.bodyCn).toBe(old.bodyCn);
  expect(versions.filter(t => t.useStartAt && !t.useEndAt).map(t => t.notificationTemplateId)).toEqual([id]);
});
