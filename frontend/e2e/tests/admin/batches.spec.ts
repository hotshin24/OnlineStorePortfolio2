import { type Page } from "@playwright/test";
import { browserNo } from "../../lib/admin";
import { dialog, expect, test } from "../../lib/adminFixtures";

// 관리자 14 운영 배치·알림 (IM-716~IM-721): 배치 수동 실행 → 실행 상세 → 재실행, 사용 중지 → 다시 사용,
// 알림 발송 조회(회원번호) → 펼침, 템플릿 새 버전 → 검수 요청(내가 쓴 버전은 승인 못 함), 김하늘이 검수 요청한 데모 버전 승인 → 사용 시작.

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

test("알림 템플릿: 새 버전 → 검수 요청 (chromium은 김하늘 버전 승인 → 사용 시작)", async ({ page, admin, browserName }) => {
  if (browserName === "chromium") {
    // 번호는 시드 템플릿이 늘면 밀리므로 바꾼 이유로 찾는다. 못 찾으면 건너뛰지 않고 실패한다
    const all = await admin.call<{ notificationTemplateId: number; changeReasonCn: string | null; templateApprovalStatusCd: string; useStartAt: string | null }[]>(
      "GET", "/api/admin/notification-templates");
    const demo = all.find((x) => x.changeReasonCn === "배송 완료 안내 끝인사 고침 (데모, 검수 요청)");
    expect(demo, "김하늘이 검수 요청한 배송 완료 알림톡 데모 버전").toBeTruthy();
    test.skip(!!demo!.useStartAt, "이미 사용 시작함 (테스트 DB를 다시 만들지 않은 두 번째 실행)");
    await page.goto(`/notifications/templates?id=${demo!.notificationTemplateId}`);
    const t = card(page, "문구");
    if (demo!.templateApprovalStatusCd === "IN_REVIEW") {
      await t.getByRole("button", { name: "승인", exact: true }).click();
      await dialog(page, /v2 승인$/).getByRole("textbox", { name: "업체 템플릿 코드 (필수, 100자)" }).fill("dlv_done_v2");
      await ok(page, /v2 승인$/, "승인");
    }
    await t.getByRole("button", { name: "사용 시작" }).click();
    await ok(page, /v2 사용 시작$/, "사용 시작");
    await expect(page.getByRole("region", { name: "상세" }).getByRole("heading", { level: 2 }).first()).toContainText("사용 중");
    // 근거: ntf_content.py 템플릿 버전·검수, C34-003 1항 — 승인·사용 시작은 저장한 템플릿에 남는다.
    await page.reload();
    await expect(page.getByRole("region", { name: "상세" }).getByRole("heading", { level: 2 }).first()).toContainText("사용 중");
    const templates = await admin.call<{ notificationTemplateId: number; templateApprovalStatusCd: string; useStartAt: string | null }[]>("GET", "/api/admin/notification-templates");
    const saved = templates.find(x => x.notificationTemplateId === demo!.notificationTemplateId);
    expect(saved?.templateApprovalStatusCd).toBe("APPROVED");
    expect(saved?.useStartAt).toEqual(expect.any(String));
    return;
  }
  await page.goto("/notifications/templates");
  // 진행 중인 버전이 없는 템플릿 (진행 중 칸이 빈 행)
  const free = page.getByRole("region", { name: "목록" }).locator("tbody tr").filter({ has: page.locator("td:nth-child(4):empty") });
  await free.nth(browserNo(browserName)).click();
  await card(page, "문구").getByRole("button", { name: "새 버전" }).click();
  const n = dialog(page, /새 버전/);
  const body = n.getByRole("textbox", { name: "본문 (필수)" });
  await body.fill(`${await body.inputValue()} `);
  await n.getByRole("textbox", { name: "바꾼 이유 (필수, 500자)" }).fill("문구 다듬기 (화면 테스트)");
  await ok(page, /새 버전/, "만들기");
  await card(page, "문구").getByRole("button", { name: "검수 요청" }).click();
  await ok(page, /검수 요청$/, "검수 요청");
  // 근거: ntf_content.py 템플릿 버전·검수 — 작성자는 검수 요청 후에도 스스로 승인할 수 없다.
  await page.reload();
  await expect(card(page, "문구")).toContainText("내가 쓴 버전이라 승인·반려할 수 없습니다");
});
