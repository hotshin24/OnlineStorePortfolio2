import AxeBuilder from "@axe-core/playwright";
import { expect, test, type Page } from "@playwright/test";
import { ADMIN, adminSession, json } from "./lib";

// 관리자 상품평 화면 (22번). 가짜 응답이라 여기서 통과해도 실제 연동이 된 것이 아니다. 권한·잠금·신고 회원 수는 서버(18번) 시험의 몫이다.
const READ = ["PRM_REVIEW:READ"], WRITE = [...READ, "PRM_REVIEW:WRITE"], ALL = [...WRITE, "PRM_REVIEW:APPROVE"];
const PNG = Buffer.from("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNk+M9QDwADhgGAWjR9awAAAABJRU5ErkJggg==", "base64");
const row = { reviewId: 7201, rowVersion: 4, styleId: 1016, styleNo: "MW26FWOP101", productName: "Pleated Midi Dress", colorName: "Black", sizeName: "M", rating: 2, bodyPreview: "사진과 색이 많이 달라요.", photoCount: 2,
  status: "HIDDEN", hiddenReason: "REPORT_ACCUMULATED", hiddenAt: "2026-12-26T10:12:30", openReports: { body: 5, media: 1, sellerReply: 3, oldestAt: "2026-12-25T21:03:11" },
  objection: { at: "2026-12-26T11:40:00", hiddenByAdminName: null }, tempMeasureEndAt: null, createdAt: "2026-12-20T13:02:44", editedAt: null };
let shown: string[] = [];   // 그림을 부른 사진
const photo = (mediaId: number, o = {}) => ({ mediaId, width: 1500, height: 2000, status: "PUBLISHED", inspection: "PASSED", hiddenReason: null, hiddenAt: null, hiddenByAdminName: null, openReportMembers: 0, showBlockedReason: null, preserved: null, ...o });
const report = (reportId: number, o = {}) => ({ reportId, target: "BODY", mediaId: null, reason: "UNRELATED", detail: null, reporterMemberNo: `M${reportId}`, reportedAt: "2026-12-25T21:03:11", beforeLastEdit: false, result: "PENDING", comment: null, falseReport: false, processedAt: null, processedByAdminName: null, moderationId: null, notCountedReason: null, ...o });
const NAMES = ["HIDE", "REPUBLISH", "DELETE", "REPORT_PROCESS", "OBJECTION_JUDGE", "PHOTO_HIDE", "RIGHTS_START", "RIGHTS_JUDGE", "PRESERVED_VIEW", "REPLY_WRITE", "REPLY_REMOVE", "REPLY_REPORT_DISMISS"];
const actions = (blocked: Record<string, [string, string]> = {}) => NAMES.map((action) => ({ action, allowed: !blocked[action], reason: blocked[action]?.[0] ?? null, message: blocked[action]?.[1] ?? null }));
const base = {
  reviewId: 7201, rowVersion: 4, status: "HIDDEN", product: { styleId: 1016, styleNo: "MW26FWOP101", productName: "Pleated Midi Dress", colorName: "Black", sizeName: "M" },
  order: { orderNo: "20261210-7KD2MA", orderItemNo: "20261210-7KD2MA-01", deliveredAt: "2026-12-15T14:20:00", remainingQty: 1 }, writer: { memberNo: "M7300000808", displayName: "blue_coat", withdrawn: false },
  rating: 2, sizeFeedback: "SMALL", body: "색이 달라요. <img src=x onerror=\"window.hacked=1\"><script>window.hacked=1</script>", compensationText: null, gradeName: "WELCOME", helpfulCount: 0, createdAt: "2026-12-20T13:02:44", editedAt: null, editCount: 0,
  photos: [photo(9101), photo(9102, { status: "HIDDEN", hiddenReason: "PERSONAL_INFO_EXPOSED", hiddenByAdminName: "장고객" }), photo(9103, { inspection: "BLOCKED" })],
  countedMembers: 5, priorityReview: false, rightsRequests: [], preservedViews: [], helpful: { count: 7, excludedCount: 0, filterEnabled: false, excluded: [] },
  moderations: [{ moderationId: 311, rowVersion: 1, sequence: 1, mediaId: null, trigger: "REPORT_ACCUMULATED", reason: "REPORT_ACCUMULATED", detail: null, hiddenAt: "2026-12-26T10:12:30", hiddenByAdminName: null, reportMembersWhenHidden: 5, tempMeasureEndAt: null,
    objection: { at: "2026-12-26T11:40:00", content: "받은 색을 그대로 적었습니다.", result: null, resultReason: null, processedAt: null, processedByAdminName: null }, state: "ACTIVE", closedAt: null }],
  reports: [report(1), report(2), report(3, { target: "MEDIA", mediaId: 9101 }), report(4, { beforeLastEdit: true, result: "DISMISSED", falseReport: true }), report(5, { target: "SELLER_REPLY" })],
  sellerReply: { text: "사진을 다시 찍었습니다.\n<b>감사합니다</b>", writerName: "장고객", repliedAt: "2026-12-21T10:00:00", editedAt: null }, replyHistory: [{ at: "2026-12-21T10:00:00", adminName: "장고객", afterText: "사진을 다시 찍었습니다.", reason: null }],
  history: [{ at: "2026-12-26T10:12:30", from: "PUBLISHED", to: "HIDDEN", actorType: "SYSTEM", adminName: null, reason: "REPORT_ACCUMULATED" }], remainingHoldReasons: ["REPORT_ACCUMULATED"], actions: actions(),
};
type Sent = { path: string; body: Record<string, unknown> };

async function setup(page: Page, perms = ALL, detail: () => object = () => base, answer: (path: string, n: number) => object = () => base) {
  const sent: Sent[] = [], reads: { url: URL; reason?: string }[] = [];
  shown = [];
  await adminSession(page, perms);
  await page.addInitScript(() => sessionStorage.setItem("adminAccessReason", JSON.stringify({ code: "CUSTOMER_INQUIRY", desc: "" })));
  await page.route(/\/api\/reviews\//, (r) => {
    shown.push(new URL(r.request().url()).pathname.replace("/api/reviews", ""));
    return r.fulfill({ contentType: "image/png", body: PNG });
  });
  await page.route(/\/api\/admin\/reviews/, async (r) => {
    const q = r.request(), url = new URL(q.url()), path = url.pathname.replace("/api/admin/reviews", "");
    if (q.method() !== "GET") {
      if (q.headers()["x-access-reason"] !== "CUSTOMER_INQUIRY") return json(r, { code: "ACCESS_REASON_REQUIRED", detail: "열람 사유가 없습니다." }, 400);
      sent.push({ path, body: q.postDataJSON() });
      const a = answer(path, sent.length) as { conflict?: boolean };
      return a.conflict ? json(r, { code: "REVIEW_STATE_CONFLICT", detail: "그사이 신고가 더 왔거나 처리되었습니다. 다시 불러와 주세요." }, 409) : json(r, a);
    }
    if (/\/media\//.test(path)) shown.push(`admin${path}`);
    if (/\/media\//.test(path) && !q.headers()["x-access-reason"]) return json(r, { code: "ACCESS_REASON_REQUIRED" }, 400);
    if (/\/media\//.test(path)) return r.fulfill({ contentType: "image/png", body: PNG });
    reads.push({ url, reason: q.headers()["x-access-reason"] });
    if (path === "/counts") return json(r, { reportPending: 3, objectionPending: 1, rightsOpen: 2, tempMeasureEndingSoon: 0, tempMeasureOverdue: 1 });
    return json(r, path === "" ? { page: Number(url.searchParams.get("page") ?? 1), size: 50, totalCnt: 120, items: [row] } : detail());
  });
  return { sent, reads };
}
const open = (page: Page, tail = "") => page.goto(`${ADMIN}/reviews/7201${tail}`);
const btn = (page: Page, name: string) => page.getByRole("button", { name, exact: true });
const dialog = (page: Page) => page.getByRole("dialog");
const pick = async (page: Page, name: string, option: string) => {
  await dialog(page).getByRole("combobox", { name }).click();
  await page.getByRole("option", { name: option, exact: true }).click();
};

test("목록: 열람 사유 없이 읽고, 신고는 회원 수로 적고, 품번이면 기간 없이 찾는다", async ({ page }) => {
  const { reads } = await setup(page);
  await page.goto(`${ADMIN}/reviews`);
  const tr = page.getByRole("row", { name: /7201/ });
  await expect(tr).toContainText("글 5명 · 사진 1명 · 답글 3명");
  await expect(page.getByRole("combobox", { name: "숨김 사유" })).toBeDisabled();
  await btn(page, "2").click();
  await expect(btn(page, "2")).toHaveAttribute("aria-current", "page");
  const lists = () => reads.filter((x) => x.url.pathname.endsWith("/reviews")).map((x) => x.url.searchParams);
  expect([lists()[0].get("page"), lists().at(-1)!.get("page")]).toEqual([null, "2"]);
  expect(lists()[0].get("from")).toMatch(/^\d{4}-/);
  await page.getByRole("textbox", { name: "품번" }).fill("MW26FWOP101");
  await btn(page, "검색").click();
  await expect.poll(() => lists().at(-1)!.toString()).toBe("styleNo=MW26FWOP101");
  expect(reads.every((x) => x.reason === undefined)).toBe(true);
});

test("처리 탭: 오래된 것부터 찾고 상세의 그 구역으로 간다", async ({ page }) => {
  const { reads } = await setup(page);
  const last = () => Object.fromEntries(reads.filter((x) => x.url.pathname.endsWith("/reviews")).at(-1)!.url.searchParams);
  await page.goto(`${ADMIN}/reviews/reports`);
  await expect(page.getByRole("navigation", { name: "상품평 화면" })).toContainText("신고 처리3");
  await expect(page.getByRole("row", { name: /7201/ })).toBeVisible();
  expect(last()).toEqual({ reported: "true", sort: "OLDEST_REPORT" });
  await page.getByRole("link", { name: "이의 처리" }).click();
  await expect(page.getByRole("row", { name: /7201/ })).toContainText("자동");
  expect(last()).toEqual({ objectionPending: "true", sort: "OLDEST_OBJECTION" });
  await page.getByRole("link", { name: "7201" }).click();
  await expect(page).toHaveURL(/\/reviews\/7201#moderation/);
});

test("권한: 메뉴 권한이 없으면 막히고, 조회만 있으면 처리 단추가 하나도 없다", async ({ page }) => {
  await setup(page, ["ORD_ORDER:READ"]);
  await page.goto(`${ADMIN}/reviews`);
  await expect(page.getByText("403")).toBeVisible();
  await setup(page, READ, () => ({ ...base, actions: actions(Object.fromEntries(NAMES.map((n) => [n, ["NO_PERMISSION", "권한이 없습니다."]]))) }));
  await open(page);
  await expect(page.getByText("색이 달라요.")).toBeVisible();
  for (const n of ["숨기기", "다시 게시", "관리자 삭제", "신고 처리", "이의 처리", "사진 1 숨기기", "사진 1 보기", "사진 2 보기", "권리침해로 가리기", "답글 고치기", "답글 내리기", "답글 신고 기각"]) await expect(btn(page, n)).toHaveCount(0);
});

test("상세: 열람 사유를 보내고, 고객의 글은 글로만 그리고, 답글의 신고는 상품평의 신고와 섞지 않는다", async ({ page }) => {
  const { reads } = await setup(page, ALL, () => ({ ...base, status: "PUBLISHED", actions: actions({ REPUBLISH: ["OBJECTION_PENDING", "먼저 이의를 판단하세요."] }) }));
  await open(page);
  await expect(page.getByText("<script>window.hacked=1</script>")).toBeVisible();
  expect(await page.evaluate(() => (window as unknown as { hacked?: number }).hacked)).toBeUndefined();
  expect(reads.find((x) => x.url.pathname.endsWith("/7201"))?.reason).toBe("CUSTOMER_INQUIRY");
  await expect(page.getByText("<b>감사합니다</b>")).toBeVisible();
  await expect(page.getByRole("region", { name: "답글에 온 신고" }).locator("tbody tr")).toHaveCount(1);
  await expect(btn(page, "다시 게시")).toBeDisabled();
  await expect(btn(page, "다시 게시")).toHaveAccessibleDescription(/먼저 이의를 판단하세요/);
  await expect(page.getByText("차단됨")).toBeVisible();
  for (const n of ["사진 2 크게 보기", "사진 3 크게 보기"]) await expect(btn(page, n)).toHaveCount(0);
  await expect.poll(() => [...new Set(shown)]).toEqual(["/7201/media/9101"]);   // 숨기거나 차단된 사진은 부르지 않는다
  await expect(page.getByRole("region", { name: "지금 글과 사진의 신고" }).locator("tbody tr")).toHaveCount(3);
  await page.getByText("글을 고치기 전의 신고 1건").click();
  await expect(page.getByRole("region", { name: "글을 고치기 전의 신고" })).toContainText("거짓 신고");
});

test("답글: 본 신고와 판만 보내고, 창을 연 뒤 신고가 더 오면 확인하기 전에는 보내지 않는다", async ({ page }) => {
  let d: object = base;
  const { sent } = await setup(page, ALL, () => d, (_p, n) => {
    if (n !== 2) return base;
    d = { ...base, reports: [...base.reports, report(6, { target: "SELLER_REPLY" })] };
    return { conflict: true };
  });
  await open(page);
  await btn(page, "답글 고치기").click();
  const w = dialog(page), ok = w.getByRole("button", { name: "고친 답글 저장" });
  await expect(ok).toBeDisabled();
  await w.getByRole("textbox", { name: "답글 (필수)" }).fill("색을 더 정확히 적었습니다.");
  await expect(ok).toBeDisabled();
  await w.getByRole("textbox", { name: "고치는 까닭 (필수)" }).fill("신고를 보고 고침");
  await expect(w.getByText(/신고 1건을 인정한 것으로/)).toBeVisible();
  await ok.dblclick();
  await expect(w).toHaveCount(0);
  expect(sent).toEqual([{ path: "/7201/reply", body: { content: "색을 더 정확히 적었습니다.", reason: "신고를 보고 고침", seenReportIds: [5], rowVersion: 4 } }]);
  await btn(page, "답글 내리기").click();
  await w.getByRole("textbox", { name: "까닭 (필수)" }).fill("다시 씀");
  await w.getByRole("button", { name: "답글 내리기" }).click();
  await expect(w.getByText(/바뀐 것이 있습니다/)).toBeVisible();
  await expect(w.getByRole("button", { name: "답글 내리기" })).toBeDisabled();
  await w.getByRole("button", { name: "확인했습니다" }).click();
  await w.getByRole("button", { name: "답글 내리기" }).click();
  await expect.poll(() => sent.at(-1)).toEqual({ path: "/7201/reply/remove", body: { reason: "다시 씀", seenReportIds: [5, 6], rowVersion: 4 } });
});

test("답글: 신고한 회원이 모두 거두어도 숨김은 남고, 담당자가 까닭을 적고 푼다", async ({ page }) => {
  const gone = { ...base, sellerReply: { ...base.sellerReply, hiddenAt: "2026-12-25T12:00:00" }, reports: [report(5, { target: "SELLER_REPLY", result: "CANCELED", processedAt: "2026-12-25T13:00:00" }), report(6, { target: "SELLER_REPLY", notCountedReason: "NEW_MEMBER", result: "CANCELED", processedAt: "2026-12-25T13:10:00" })] };
  const { sent } = await setup(page, ALL, () => gone, () => ({ ...gone, sellerReply: { ...base.sellerReply, hiddenAt: null } }));
  await open(page);
  const list = page.getByRole("region", { name: "답글에 온 신고" });
  await expect(list.getByText("신고한 사람이 거둠")).toHaveCount(2);
  await expect(list.getByText(/신고한 사람 · /)).toHaveCount(2);   // 자동 처리로 보이지 않는다
  await expect(list.getByText(/가입한 지 얼마 안 된 회원/)).toBeVisible();
  await btn(page, "확인하고 다시 보이기").click();
  const w = dialog(page), ok = w.getByRole("button", { name: "다시 보이기", exact: true });
  await expect(ok).toBeDisabled();
  await w.getByRole("textbox", { name: "까닭 (필수)" }).fill("답글에 문제 없음");
  await ok.click();
  await expect(page.getByText("답글을 다시 보이게 했습니다.")).toBeVisible();
  expect(sent[0]).toEqual({ path: "/7201/reply/reports/dismiss", body: { seenReportIds: [], falseReportIds: [], comment: "답글에 문제 없음", rowVersion: 4 } });
});

test("답글: 임시로 숨긴 것은 기각하면 다시 보이고, 쓴 사람은 처리할 수 없다", async ({ page }) => {
  const hidden = { ...base, sellerReply: { ...base.sellerReply, hiddenAt: "2026-12-25T12:00:00" } };
  const { sent } = await setup(page, ALL, () => hidden);
  await open(page);
  await expect(page.getByText(/임시로 숨김 · 심사 대기/)).toBeVisible();
  await btn(page, "신고 기각하고 다시 보이기").click();
  const w = dialog(page);
  await w.getByRole("checkbox").check();
  await w.getByRole("textbox", { name: "까닭 (필수)" }).fill("문제 없음");
  await w.getByRole("button", { name: "기각", exact: true }).click();
  await expect(page.getByText("신고를 기각했습니다. 답글이 다시 보입니다.")).toBeVisible();
  expect(sent[0]).toEqual({ path: "/7201/reply/reports/dismiss", body: { seenReportIds: [5], falseReportIds: [5], comment: "문제 없음", rowVersion: 4 } });
  await setup(page, ALL, () => ({ ...hidden, actions: actions({ REPLY_REPORT_DISMISS: ["REPLY_SAME_ADMIN", "직접 쓰거나 고친 답글의 신고는 다른 관리자가 처리합니다."] }) }));
  await page.reload();
  await expect(btn(page, "신고 기각하고 다시 보이기")).toBeDisabled();
  await expect(page.getByText(/다른 관리자가 처리합니다/)).toBeVisible();
});

test("신고 처리: 고른 대상의 본 신고만 보내고, 아직 숨김이면 남은 까닭을 모두 적는다", async ({ page }) => {
  const { sent } = await setup(page, ALL, () => base, () => ({ ...base, remainingHoldReasons: ["PERSONAL_INFO_EXPOSED", "RIGHTS_INFRINGEMENT_TEMP"] }));
  await open(page);
  await btn(page, "신고 처리").click();
  const d = dialog(page), ok = d.getByRole("button", { name: "처리", exact: true });
  await expect(d.getByRole("radio", { name: "글 · 신고한 회원 2명" })).toBeChecked();
  await expect(d.getByRole("radio", { name: "사진 1 · 신고한 회원 1명" })).toBeVisible();
  await d.getByRole("radio", { name: "기각" }).check();
  await expect(ok).toBeDisabled();
  await d.getByRole("textbox", { name: "까닭 (필수)" }).fill("상품에 관한 글임");
  await d.getByRole("checkbox", { name: "고의적인 허위 신고" }).first().check();
  await ok.click();
  await expect(page.getByRole("status")).toContainText("글 신고를 기각했습니다. 다른 사유가 남아 있어 아직 숨김입니다: 개인정보 노출, 권리침해 임시조치");
  expect(sent).toEqual([{ path: "/7201/reports/dismiss", body: { target: "BODY", mediaId: null, seenReportIds: [1, 2], rowVersion: 4, comment: "상품에 관한 글임", falseReportIds: [1] } }]);
});

test("신고 처리 중 새 신고: 확인하기 전에는 다시 보내지 못하고, 쓴 글은 남는다", async ({ page }) => {
  let now: object = base;
  const { sent } = await setup(page, ALL, () => now);
  let first = true;
  await page.route("**/reports/dismiss", (r) => {
    if (!first) return r.fallback();
    first = false;
    now = { ...base, rowVersion: 5, reports: [...base.reports, report(9, { reason: "ABUSIVE" })] };
    return json(r, { code: "REVIEW_REPORTS_CHANGED", detail: "처리하는 사이 새 신고가 들어왔습니다." }, 409);
  });
  await open(page);
  await btn(page, "신고 처리").click();
  const d = dialog(page), ok = d.getByRole("button", { name: "처리", exact: true });
  await d.getByRole("radio", { name: "기각" }).check();
  await d.getByRole("textbox", { name: "까닭 (필수)" }).fill("괜찮은 글");
  await ok.click();
  await expect(d.getByRole("alert").filter({ hasText: "창을 연 뒤 신고가 바뀌었습니다" })).toBeVisible();
  await expect(d.getByRole("list", { name: "처리할 신고" })).toContainText("욕설·비방");
  await expect(ok).toBeDisabled();
  await btn(page, "확인했습니다").click();
  await expect(d.getByRole("textbox", { name: "까닭 (필수)" })).toHaveValue("괜찮은 글");
  await ok.click();
  await expect(d).toHaveCount(0);
  expect(sent.map((x) => [x.body.seenReportIds, x.body.rowVersion])).toEqual([[[1, 2, 9], 5]]);
});

test("이의 처리: 기각이면 까닭이 필수이고, 내가 숨긴 것이면 막힌 까닭이 보인다", async ({ page }) => {
  let block = {};
  const { sent } = await setup(page, ALL, () => ({ ...base, actions: actions(block) }));
  await open(page);
  await btn(page, "이의 처리").click();
  const d = dialog(page), ok = d.getByRole("button", { name: "처리", exact: true });
  await expect(d).toContainText("받은 색을 그대로 적었습니다.");
  await d.getByRole("radio", { name: /기각/ }).check();
  await expect(ok).toBeDisabled();
  await d.getByRole("textbox", { name: /까닭/ }).fill("규칙 위반");
  await ok.dblclick();
  await expect(d).toHaveCount(0);
  expect(sent).toEqual([{ path: "/7201/objection/reject", body: { resultReason: "규칙 위반", moderationId: 311, moderationRowVersion: 1, seenReportIds: [1, 2], rowVersion: 4 } }]);
  block = { OBJECTION_JUDGE: ["SAME_ADMIN", "다른 관리자가 판단합니다."] };
  await page.reload();
  await expect(btn(page, "이의 처리")).toBeDisabled();
  await expect(btn(page, "이의 처리")).toHaveAccessibleDescription(/다른 관리자가 판단합니다/);
});

test("숨기기, 삭제, 사진: 사유가 있어야 보내고, 삭제는 번호를 적어야 하고, 사진은 그 사진만", async ({ page }) => {
  const { sent } = await setup(page);
  await open(page);
  await btn(page, "숨기기").click();
  await dialog(page).getByRole("combobox", { name: "사유 (필수)" }).click();
  for (const n of ["신고 누적", "반품 완료", "권리침해 임시조치", "작성 제한 제재", "배송 완료 취소"]) await expect(page.getByRole("option", { name: n })).toHaveCount(0);
  await page.getByRole("option", { name: "기타", exact: true }).click();
  const hide = dialog(page).getByRole("button", { name: "숨기기", exact: true });
  await expect(hide).toBeDisabled();
  await dialog(page).getByRole("textbox", { name: "상세 (필수)" }).fill("확인 필요");
  await hide.click();
  await expect(dialog(page)).toHaveCount(0);
  await btn(page, "관리자 삭제").click();
  await pick(page, "사유 (필수)", "욕설·비방");
  const del = dialog(page).getByRole("button", { name: "되돌릴 수 없게 삭제" });
  await dialog(page).getByRole("textbox", { name: /번호 7201/ }).fill("720");
  await expect(del).toBeDisabled();
  await dialog(page).getByRole("textbox", { name: /번호 7201/ }).fill("7201");
  await del.click();
  await expect(dialog(page)).toHaveCount(0);
  await btn(page, "사진 1 숨기기").click();
  await pick(page, "사유 (필수)", "저작권·초상권 침해");
  await dialog(page).getByRole("button", { name: "사진 숨기기" }).click();
  await expect(dialog(page)).toHaveCount(0);
  await btn(page, "사진 2 다시 보이기").click();
  await expect(page.getByRole("status")).toContainText("사진을 다시 보이게 했습니다.");
  expect(sent).toEqual([
    { path: "/7201/hide", body: { reason: "OTHER", detail: "확인 필요", rowVersion: 4 } }, { path: "/7201/delete", body: { reason: "ABUSIVE", detail: null, rowVersion: 4 } },
    { path: "/7201/media/9101/hide", body: { reason: "COPYRIGHT_PORTRAIT", detail: null, rowVersion: 4 } }, { path: "/7201/media/9102/show", body: { rowVersion: 4 } },
  ]);
});

test("사진: 다시 보일 수 없는 사진은 단추가 꺼지고 그 까닭이 보인다", async ({ page }) => {
  await setup(page, ALL, () => ({ ...base, photos: [photo(9102, { status: "HIDDEN", hiddenReason: "ABUSIVE", showBlockedReason: "권리침해 요청이 남아 있습니다." })] }));
  await open(page);
  await expect(btn(page, "사진 1 다시 보이기")).toBeDisabled();
  await expect(btn(page, "사진 1 다시 보이기")).toHaveAccessibleDescription("권리침해 요청이 남아 있습니다.");
});

test("사진 크게 보기: 화살표로 넘기고 끝에서 멈추고, 못 읽으면 다시 시도한다", async ({ page }) => {
  await setup(page, ALL, () => ({ ...base, status: "PUBLISHED", photos: [photo(9101), photo(9102)] }));
  let broken = true;
  await page.route("**/media/9102", (r) => (broken ? r.fulfill({ status: 500 }) : r.fulfill({ contentType: "image/png", body: PNG })));
  await open(page);
  await btn(page, "사진 1 크게 보기").click();
  const d = dialog(page);
  await expect(d.getByRole("button", { name: "이전" })).toBeDisabled();
  await d.getByRole("button", { name: "다음" }).focus();
  await page.keyboard.press("ArrowRight");
  await expect(d.getByRole("heading")).toHaveText("상품평 사진 2 / 2");
  await expect(d.getByRole("button", { name: "다음" })).toBeDisabled();
  await expect(d.getByRole("alert")).toContainText("사진을 불러오지 못했습니다.");
  broken = false;
  await d.getByRole("button", { name: "다시 시도" }).click();
  await expect(d.getByRole("img", { name: "상품평 사진 2" })).toBeVisible();
  await page.keyboard.press("Escape");
  await expect(d).toHaveCount(0);
});

const right = (o = {}) => ({ moderationId: 401, rowVersion: 1, mediaId: null, receivedAt: "2026-12-20T09:00:00", ownerName: "장고객", reason: "사진에 얼굴이 나왔다고 함", dueAt: "2027-01-19T09:00:00", overdue: false, escalatedAt: "2027-01-18T09:00:00", state: "ACTIVE", closedAt: null, applicantNotifiedAt: null, writerNotifiedAt: "2026-12-20T09:05:00", ...o });

test("권리침해: 목록은 기한이 이른 순이고, 적고 가린 뒤 알린 것을 적고, 지우려면 번호를 적는다", async ({ page }) => {
  const { sent, reads } = await setup(page, ALL, () => ({ ...base, rightsRequests: [right({ overdue: true })] }));
  await page.goto(`${ADMIN}/reviews/rights`);
  await expect(page.getByText("심사 기한이 지난 상품평이 1건 있습니다.")).toBeVisible();
  expect(Object.fromEntries(reads.filter((x) => x.url.pathname.endsWith("/reviews")).at(-1)!.url.searchParams)).toEqual({ rightsOpen: "true", sort: "TEMP_MEASURE_END" });
  await page.getByRole("link", { name: "7201" }).click();
  await expect(page.getByText("저절로 공개하거나 지우지 않으니 심사해 주세요.")).toBeVisible();
  await btn(page, "권리침해로 가리기").click();
  await pick(page, "가릴 것", "사진 1");
  await dialog(page).getByLabel("요청을 받은 때 (필수)").fill("2026-12-25T09:10");
  await dialog(page).getByRole("textbox", { name: "요청 내용 (필수)" }).fill("얼굴이 나옴");
  await btn(page, "적고 가리기").click();
  await expect(dialog(page)).toHaveCount(0);
  await btn(page, "신청인에게 알린 것 적기").click();
  await pick(page, "알린 방법 (필수)", "전화");
  await btn(page, "적기").click();
  await expect(dialog(page)).toHaveCount(0);
  await btn(page, "심사 결과 적기").click();
  await dialog(page).getByRole("radio", { name: /지우기/ }).check();
  await dialog(page).getByRole("textbox", { name: "판단한 까닭 (필수)" }).fill("초상권 침해");
  const ok = btn(page, "되돌릴 수 없게 지우기");
  await expect(ok).toBeDisabled();
  await dialog(page).getByRole("textbox", { name: /번호 7201/ }).fill("7201");
  await ok.click();
  await expect(dialog(page)).toHaveCount(0);
  expect(sent).toEqual([
    { path: "/7201/rights", body: { mediaId: 9101, receivedAt: "2026-12-25T09:10:00", detail: "얼굴이 나옴", rowVersion: 4 } },
    { path: "/7201/rights/applicant-notified", body: { moderationId: 401, method: "PHONE" } },
    { path: "/7201/rights/judge", body: { moderationId: 401, result: "REMOVE", resultReason: "초상권 침해", rowVersion: 4 } },
  ]);
});

test("가린 사진: 누르기 전에는 읽지 않고, 볼 때마다 다시 읽고, 고객이 지운 사진은 보존 중인 것만 본다", async ({ page }) => {
  await setup(page, ALL, () => ({ ...base, preservedViews: [{ at: "2026-12-26T12:00:00", adminName: "보호담당", reason: "CUSTOMER_INQUIRY", mediaId: 9102 }],
    photos: [photo(9101), photo(9102, { status: "REMOVED_BY_WRITER", preserved: { purpose: "RIGHTS_REQUEST", until: "2027-01-20T00:00:00" } }), photo(9103, { status: "REMOVED_BY_WRITER", preserved: { purpose: "REPORT_OR_OBJECTION", until: null } })] }));
  await open(page);
  await expect(page.getByText("권리침해 요청 때문에 보존 중")).toBeVisible();
  await expect(btn(page, "사진 3 보기")).toHaveCount(0);
  await expect(btn(page, "사진 2 숨기기")).toHaveCount(0);
  expect(shown).toEqual([]);
  for (let n = 1; n <= 2; n++) {
    await btn(page, "사진 2 보기").click();
    await expect(dialog(page).getByRole("img")).toBeVisible();
    await expect(dialog(page)).toContainText("기록에 남았습니다");
    await page.keyboard.press("Escape");
    await expect(dialog(page)).toHaveCount(0);
  }
  expect(shown).toEqual(["admin/7201/media/9102", "admin/7201/media/9102"]);
  await page.getByText("사진을 본 기록 1건").click();
  await expect(page.getByRole("region", { name: "사진을 본 기록" })).toContainText("보호담당");
});

test("신고와 도움돼요: 세지 않은 까닭을 보이고, 잘못 거른 것은 까닭을 적어 되돌린다", async ({ page }) => {
  const helpful = { count: 7, excludedCount: 2, filterEnabled: true, excluded: [{ memberNo: "M11", at: "2026-12-26T09:00:00", reason: "CONCENTRATED", restorable: true, restoredAt: null }, { memberNo: "M12", at: "2026-12-26T09:00:00", reason: "SANCTIONED_MEMBER", restorable: true, restoredAt: null }] };
  const { sent } = await setup(page, ALL, () => ({ ...base, helpful, priorityReview: true, reports: [report(1), report(2, { notCountedReason: "DUPLICATE" })] }));
  await open(page);
  await expect(page.getByText("글을 고친 뒤에도 신고가 이어졌습니다.")).toBeVisible();
  await expect(page.getByRole("region", { name: "지금 글과 사진의 신고" })).toContainText("세지 않음: 같은 회원이 또 신고함");
  await page.getByText("거른 기록 2건").click();
  await btn(page, "M11 되돌리기").click();
  await expect(dialog(page).getByRole("button", { name: "되돌리기", exact: true })).toBeDisabled();
  await dialog(page).getByRole("textbox", { name: "까닭 (필수)" }).fill("정상 회원");
  await dialog(page).getByRole("button", { name: "되돌리기", exact: true }).click();
  await expect(dialog(page)).toHaveCount(0);
  expect(sent).toEqual([{ path: "/7201/helpful/restore", body: { memberNo: "M11", reason: "정상 회원" } }]);
});

for (const [name, go] of [
  ["목록", async (page: Page) => { await page.goto(`${ADMIN}/reviews`); await expect(page.getByRole("row", { name: /7201/ })).toBeVisible(); }],
  ["상세", async (page: Page) => { await open(page); await expect(page.getByText("받은 색을 그대로 적었습니다.")).toBeVisible(); }],
  ["신고 창", async (page: Page) => { await open(page); await btn(page, "신고 처리").click(); await dialog(page).getByRole("radio", { name: "기각" }).check(); }],
] as [string, (p: Page) => Promise<void>][])
  test(`접근성과 폭: ${name}에 위반이 없고 쪽이 옆으로 넘치지 않는다`, async ({ page }) => {
    await setup(page);
    await go(page);
    const r = await new AxeBuilder({ page }).withTags(["wcag2a", "wcag2aa", "wcag21a", "wcag21aa"]).analyze();
    expect(r.violations.map((v) => `${v.id}: ${v.nodes.map((n) => n.target).join(" | ")}`)).toEqual([]);
    expect(await page.evaluate(() => document.documentElement.scrollWidth - innerWidth)).toBeLessThanOrEqual(0);
    await page.screenshot({ path: test.info().outputPath("shot.png"), fullPage: name !== "신고 창" });
  });
