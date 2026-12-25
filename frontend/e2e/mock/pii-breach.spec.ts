import AxeBuilder from "@axe-core/playwright";
import { expect, test, type Page } from "@playwright/test";
import { ADMIN, adminSession, json } from "./lib";

// 개인정보 유출 대응 화면 (STB-99, 유출화면-1 A). 가짜 응답이라 실제 서버와 이어진 것은 PiiBreachNoticeTest와 tests/admin/finish.spec.ts가 본다. 실제 개인정보는 없다.
const NO = "PIB20261225-01", ALL = ["SYS_PII_BREACH:READ", "SYS_PII_BREACH:WRITE", "SYS_PII_BREACH:APPROVE"];
const step = (id: number, name: string, ref: object, by = 3) => ({ adminActionLogId: id, loggedAt: "2026-12-25T10:00:00", adminUserId: by, adminNm: by === 1 ? "시험" : "담당", step: name, referenceJson: JSON.stringify({ incidentNo: NO, step: name, ...ref }) });
const content = { leakedItems: "이름, 휴대폰", leakedAtDesc: "10시경", causeDesc: "낯선 접속", selfProtectionDesc: "비밀번호 바꾸기", measuresDesc: "접속 차단", remedyDesc: "신고 접수", contactDesc: "02-0000-0000" };
const suspected = {
  incidentNo: NO, leakStatus: "SUSPECTED", detectedAt: "2026-12-25T09:00:00", suspectedAt: "2026-12-25T09:30:00", confirmedAt: null, lastFoundAt: null, responsibleAdminUserId: 3, responsibleAdminNm: "담당", content, missingItems: { SUSPECTED: [] }, allowedKinds: ["SUSPECTED"], pending: null,
  dues: [{ kind: "SUSPECTED", dueAt: "2099-12-28T09:00:00", sentAt: null, overdue: false }], reportDueAt: null, reportedAt: null, notices: [], awaitingResultCnt: 0, delayReasons: {}, delayReasonMissing: [], closed: false, steps: [step(1, "DETECTED", { leakStatus: "SUSPECTED", title: "낯선 접속" })],
};
const confirmed = {
  ...suspected, leakStatus: "CONFIRMED", confirmedAt: "2026-12-26T10:00:00", missingItems: { CONFIRMED: ["손해배상·분쟁조정 등 권리와 행사 방법"] }, allowedKinds: ["CONFIRMED", "ADDITIONAL", "NOT_LEAKED"], awaitingResultCnt: 2,
  dues: [{ kind: "SUSPECTED", dueAt: "2026-12-28T09:00:00", sentAt: "2026-12-26T09:00:00", overdue: false }, { kind: "CONFIRMED", dueAt: "2099-12-28T09:00:00", sentAt: null, overdue: false }], reportDueAt: "2020-01-01T10:00:00",
  notices: [{ noticeSn: 1, kind: "SUSPECTED", sentAt: "2026-12-26T09:00:00", sentBy: 1, requestedCnt: 5, deliveredCnt: 3, waitingCnt: 1, failedCnt: 1 }],
  pending: { noticeRequestLogId: 9, kind: "CONFIRMED", targetCnt: 3, unreachableCnt: 1, requestedBy: 3, usable: true },
  steps: [...suspected.steps, step(9, "NOTICE_REQUESTED", { noticeKind: "CONFIRMED", targetCnt: 3, alreadyNotifiedCnt: 1, unknownMemberNos: ["M0000000000"] })],
};
async function open(page: Page, detail: object, permissions = ALL) {
  const sent: { url: string; method: string; body: string }[] = [];
  await adminSession(page, permissions, []);
  await page.route("**/api/admin/pii-breaches", (r) => r.request().method() === "POST" ? (sent.push({ url: r.request().url(), method: "POST", body: r.request().postData() ?? "" }), json(r, { incidentNo: NO }, 201))
    : json(r, [{ incidentNo: NO, title: "낯선 접속", leakStatus: "SUSPECTED", responsibleAdminNm: "담당", closed: false, nextDueAt: "2026-12-28T09:00:00", overdue: true, firstLoggedAt: "2026-12-25T10:00:00", lastNoticeSentAt: null, stepCnt: 1 }]));
  await page.route("**/api/admin/pii-breaches/options", (r) => json(r, { responsibleAdmins: [{ adminUserId: 1, adminNm: "시험" }, { adminUserId: 3, adminNm: "담당" }] }));
  await page.route(`**/api/admin/pii-breaches/${NO}`, (r) => json(r, detail));
  await page.route(`**/api/admin/pii-breaches/${NO}/*`, (r) => (sent.push({ url: r.request().url(), method: r.request().method(), body: r.request().postData() ?? "" }), json(r, { adminActionLogId: 20, requestedCnt: 3, targetCnt: 3, alreadyNotifiedCnt: 0, unreachableCnt: 0, unknownMemberNos: [] })));
  await page.goto(`${ADMIN}/pii-breaches/${NO}`);
  return sent;
}
const dialog = (page: Page, name: string) => page.getByRole("dialog", { name });

test("등록: 의심은 권리 칸 없이도 등록되고, 확정은 권리 칸까지 채워야 등록 단추가 열린다", async ({ page }) => {
  const sent = await open(page, suspected);
  await page.getByRole("link", { name: "← 사고 목록" }).click();
  const row = page.getByRole("row", { name: new RegExp(NO) });
  await expect(row).toContainText(/유출 의심.*담당.*기한 지남.*미발송/);
  await page.getByRole("button", { name: "사고 등록" }).click();
  const d = dialog(page, "유출 사고 등록"), ok = d.getByRole("button", { name: "등록", exact: true });
  await d.getByRole("textbox", { name: /^사고 제목/ }).fill("시험 사고");
  for (const n of ["유출 항목", "유출 시점", "유출 경위", "고객이 피해를 줄이는 방법", "대응 조치", "피해 구제 절차", "신고·상담 부서"]) await d.getByRole("textbox", { name: new RegExp(`^${n}`) }).fill("시험 내용");
  await expect(ok, "상태를 고르지 않음").toBeDisabled();
  await d.getByRole("radio", { name: /^유출 확정/ }).check();
  await expect(ok, "확정인데 권리 칸이 빔").toBeDisabled();
  await d.getByRole("radio", { name: /^유출 의심/ }).check();
  await expect(ok).toBeEnabled();
  await d.getByRole("radio", { name: /^유출 확정/ }).check();
  await d.getByRole("button", { name: "권리 안내 예시 넣기" }).click();
  await ok.click();
  await expect.poll(() => sent.length).toBe(1);
  const body = JSON.parse(sent[0].body);
  expect(body).toMatchObject({ leakStatus: "CONFIRMED", title: "시험 사고", responsibleAdminUserId: 1 });
  expect(body.content.rightsDesc).toContain("분쟁조정위원회");
  for (const t of [body.detectedAt, body.judgedAt]) expect(t).toMatch(/^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}$/);
});

test("상세: 시각 넷과 기한, 빠진 항목, 결과 수, 아직 답을 받지 못한 회원을 보이고 상태를 바꾼다", async ({ page }) => {
  await open(page, confirmed);
  const dues = page.getByRole("group", { name: "통지 기한" });
  await expect(dues.getByRole("row", { name: /의심 통지/ })).toContainText("✓ 함");
  await expect(dues.getByRole("row", { name: /확정 통지/ })).toContainText("남음");
  await expect(dues.getByRole("row", { name: /기관 신고/ })).toContainText("기한 지남");
  await expect(page.getByText("유출을 확정했다고 다시 세지 않습니다.")).toBeVisible();
  const times = page.locator("dl").first();
  for (const t of ["2026-12-25 09:00", "2026-12-25 09:30", "2026-12-26 10:00"]) await expect(times).toContainText(t);
  await expect(page.getByText("확정 통지에 빠진 항목: 손해배상·분쟁조정 등 권리와 행사 방법.")).toBeVisible();
  await expect(page.getByText("결과를 아직 받지 못한 회원이 2명")).toBeVisible();
  await expect(page.getByText("없는 회원번호")).toBeVisible();
  await expect(page.getByRole("group", { name: "보낸 통지" }).locator("tbody tr")).toContainText("1의심 통지2026-12-26 09:00:005311");
  const sent = await open(page, suspected);
  await page.getByRole("button", { name: "유출 아님으로 확인" }).click();
  const d = dialog(page, "유출 아님으로 확인");
  await expect(d.getByRole("button", { name: "유출 아님으로 확인" })).toBeDisabled();
  await d.getByRole("textbox", { name: /판단 근거/ }).fill("시험 접속");
  await d.getByRole("button", { name: "유출 아님으로 확인" }).click();
  await expect.poll(() => sent.at(-1)?.url).toContain("/status");
  expect(JSON.parse(sent.at(-1)!.body)).toEqual({ leakStatus: "NOT_LEAKED", judgedAt: expect.stringMatching(/^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}$/), memo: "시험 접속" });
});

test("유출 아님: 확정된 사고에서는 확정 통지를 모두 보냈다고 밝혀야 올릴 수 있다", async ({ page }) => {
  const sent = await open(page, confirmed);
  await page.getByRole("button", { name: "통지 대상 다시 올리기" }).click();
  const d = dialog(page, "통지 대상 올리기"), up = d.getByRole("button", { name: "올리기", exact: true });
  await expect(up).toBeDisabled();
  await d.getByRole("checkbox", { name: "의심 통지를 받은 회원을 모두 넣기" }).check();
  await expect(up).toBeEnabled();
  await d.getByRole("combobox", { name: "통지 종류" }).click();
  await page.getByRole("option", { name: "유출 아님 통지" }).click();
  await d.getByRole("textbox", { name: /확인한 결과/ }).fill("자료에 없음");
  await expect(up, "밝히기 전").toBeDisabled();
  await d.getByRole("checkbox", { name: /확정 통지를 모두 보냈습니다/ }).check();
  await up.click();
  await expect.poll(() => sent.at(-1)?.url ?? "").toContain("kind=NOT_LEAKED&includeSuspected=false&allConfirmedSent=true");
  expect(sent.at(-1)!.body).toContain("자료에 없음");
});

test("보내기: 화면에서 본 대상 번호를 보내고, 올린 사람과 내용이 바뀐 대상은 단추가 막힌다. 종결하면 단추가 없다", async ({ page }) => {
  const sent = await open(page, confirmed);
  await page.getByRole("button", { name: "통지 보내기" }).click();
  await dialog(page, "통지 보내기").getByRole("button", { name: "3명에게 보내기" }).click();
  await expect.poll(() => sent.at(-1)?.url ?? "").toContain("/send");
  expect(JSON.parse(sent.at(-1)!.body)).toEqual({ noticeRequestLogId: 9, targetCnt: 3 });
  await open(page, { ...confirmed, pending: { ...confirmed.pending, requestedBy: 1 } });
  await expect(page.getByRole("button", { name: "통지 보내기" })).toBeDisabled();
  await expect(page.getByText("대상을 올린 관리자는 보낼 수 없습니다.")).toBeVisible();
  await open(page, { ...confirmed, pending: { ...confirmed.pending, usable: false } });
  await expect(page.getByRole("button", { name: "통지 보내기" })).toBeDisabled();
  await expect(page.getByText("대상을 다시 올려 주세요.")).toBeVisible();
  await open(page, { ...confirmed, closed: true, allowedKinds: [] });
  await expect(page.getByText("종결한 사고입니다.")).toBeVisible();
  await expect(page.locator("main").getByRole("button")).toHaveCount(0);
  await open(page, confirmed, ["SYS_PII_BREACH:READ"]);
  await expect(page.getByRole("heading", { level: 1 })).toContainText("유출 확정");
  await expect(page.locator("main").getByRole("button")).toHaveCount(0);
});

test("늦은 까닭: 통지마다 고를 수 있는 까닭이 다르고, 까닭이 없어도 통지는 보낼 수 있다", async ({ page }) => {
  const late = { ...confirmed, dues: [{ kind: "CONFIRMED", dueAt: "2026-12-20T09:00:00", sentAt: null, overdue: true }], delayReasonMissing: ["CONFIRMED"] };
  const sent = await open(page, late);
  await expect(page.getByText("확정 통지의 72시간을 넘겼는데 늦은 까닭이 없습니다.")).toBeVisible();
  await page.getByRole("button", { name: "통지 보내기" }).click();
  await expect(dialog(page, "통지 보내기")).toContainText("늦었어도 보낼 수 있습니다.");
  await expect(dialog(page, "통지 보내기").getByRole("button", { name: "3명에게 보내기" })).toBeEnabled();
  await page.keyboard.press("Escape");
  await page.getByRole("button", { name: "늦은 까닭 남기기" }).click();
  const d = dialog(page, "단계 기록"), ok = d.getByRole("button", { name: "기록", exact: true });
  await d.getByRole("combobox", { name: "늦은 까닭" }).click();
  await expect(page.getByRole("option", { name: "추가 유출을 막는 긴급한 조치" })).toBeVisible();
  await page.getByRole("option", { name: "추가 유출을 막는 긴급한 조치" }).click();
  await d.getByRole("textbox", { name: /^내용/ }).fill("접속 차단 작업");
  await expect(ok).toBeEnabled();
  await d.getByRole("combobox", { name: "늦은 일" }).click();
  await page.getByRole("option", { name: "의심 통지" }).click();
  await expect(ok, "의심 통지에는 없는 까닭이라 다시 고르게 함").toBeDisabled();
  await d.getByRole("combobox", { name: "늦은 까닭" }).click();
  await expect(page.getByRole("option", { name: "추가 유출을 막는 긴급한 조치" })).toHaveCount(0);
  await page.getByRole("option", { name: "법에 정한 까닭이 아님" }).click();
  await ok.click();
  await expect.poll(() => sent.at(-1)?.url ?? "").toContain("/steps");
  expect(JSON.parse(sent.at(-1)!.body)).toEqual({ step: "DELAY_REASON", memo: "접속 차단 작업", delayFor: "SUSPECTED", delayReasonCd: "NOT_LEGAL" });
});

test("추가로 확인함: 바로 남기고, 추가 통지를 보낼 때까지 지금 보내야 한다고 보인다", async ({ page }) => {
  // 입력 칸은 앞날을 받지 않으므로 시험을 돌리는 날보다 앞선 때를 쓴다
  const past = { ...confirmed, detectedAt: "2026-12-19T09:00:00", suspectedAt: "2026-12-19T09:30:00", confirmedAt: "2026-12-19T10:00:00" };
  const sent = await open(page, past);
  await page.getByRole("button", { name: "추가로 확인함" }).click();
  const d = dialog(page, "단계 기록");
  await d.getByLabel("추가로 확인한 때").fill("2026-12-20T11:00");
  await d.getByRole("textbox", { name: /^확인한 내용/ }).fill("주소도 유출");
  await d.getByRole("button", { name: "기록", exact: true }).click();
  await expect.poll(() => sent.at(-1)?.url ?? "").toContain("/steps");
  expect(JSON.parse(sent.at(-1)!.body)).toEqual({ step: "ADDITIONAL_FOUND", memo: "주소도 유출", foundAt: "2026-12-20T11:00" });
  await open(page, { ...past, pending: null, dues: [...past.dues, { kind: "ADDITIONAL", dueAt: "2026-12-20T11:00:00", sentAt: null, overdue: true }] });
  await expect(page.getByRole("group", { name: "통지 기한" }).getByRole("row", { name: /추가 통지/ })).toContainText("지금 보내야 함");
  await page.getByRole("button", { name: "통지 대상 올리기" }).click();
  const t = dialog(page, "통지 대상 올리기");
  await expect(t.getByRole("combobox", { name: "통지 종류" })).toContainText("추가 통지");
  await expect(t.getByLabel("추가로 확인한 때")).toHaveValue("2026-12-20T11:00");
});

test("접근성과 가로 넘침", async ({ page }) => {
  await open(page, confirmed);
  await expect(page.getByRole("heading", { level: 1 })).toContainText("유출 확정");
  const check = async (what: string) => {
    expect((await new AxeBuilder({ page }).withTags(["wcag2a", "wcag2aa"]).analyze()).violations.map((v) => `${v.id}: ${v.nodes[0].target}`), what).toEqual([]);
    expect(await page.evaluate(() => document.documentElement.scrollWidth - document.documentElement.clientWidth), what).toBeLessThanOrEqual(0);
  };
  await check("상세");
  await page.getByRole("button", { name: "통지 대상 다시 올리기" }).click();
  await check("대상 창");
  await page.keyboard.press("Escape");
  await page.getByRole("button", { name: "내용 고치기" }).click();
  await check("내용 창");
  await page.goto(`${ADMIN}/pii-breaches`);
  await expect(page.getByRole("row", { name: new RegExp(NO) })).toBeVisible();
  await check("목록");
});

test("종결: 남은 일을 하나씩 보이고, 확인해야 종결할 수 있다. 남은 일이 없으면 바로 종결한다", async ({ page }) => {
  const sent = await open(page, { ...confirmed, delayReasonMissing: ["REPORT"] });
  const close = async () => {
    await page.getByRole("button", { name: "단계 기록" }).click();
    const d = dialog(page, "단계 기록");
    await d.getByRole("combobox", { name: "단계" }).click();
    await page.getByRole("option", { name: "종결" }).click();
    await d.getByRole("textbox", { name: /^내용/ }).fill("시험 종결");
    return { d, ok: d.getByRole("button", { name: "기록", exact: true }) };
  };
  const { d, ok } = await close();
  await expect(d.getByRole("listitem")).toHaveText(["확정 통지를 보내지 않음", "발송 결과를 기다리는 회원 2명", /^기관 신고 기록이 없음/, "기관 신고가 늦은 까닭이 없음"]);
  await expect(d.getByText("남은 일 4개")).toBeVisible();
  await expect(ok).toBeDisabled();
  await d.getByRole("checkbox", { name: "남은 일을 확인했고 그대로 종결합니다" }).check();
  await ok.click();
  await expect.poll(() => sent.at(-1)?.url ?? "").toContain("/steps");
  expect(JSON.parse(sent.at(-1)!.body)).toEqual({ step: "CLOSED", memo: "시험 종결" });
  await open(page, { ...confirmed, dues: [], awaitingResultCnt: 0, reportDueAt: null });
  const none = await close();
  await expect(none.d.getByText(/^남은 일/)).toHaveCount(0);
  await expect(none.ok).toBeEnabled();
});
