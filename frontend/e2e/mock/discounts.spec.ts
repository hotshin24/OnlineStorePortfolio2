import AxeBuilder from "@axe-core/playwright";
import { expect, test, type Page } from "@playwright/test";
import { ADMIN, adminSession, json } from "./lib";

// 관리자 할인·쿠폰 화면 (22번). 가짜 응답이라 여기서 통과해도 실제 연동이 된 것이 아니다. 결재 판정·한도·본인 결재 금지는 서버(20번) 시험의 몫이다.
const M = "PRM_DISCOUNT_POLICY", READ = [`${M}:READ`], WRITE = [...READ, `${M}:WRITE`, "PRD_STYLE:READ"], APPROVE = [...READ, `${M}:APPROVE`], ALL = [...WRITE, `${M}:APPROVE`, ...["READ", "WRITE", "APPROVE"].map((a) => `PRM_MEMBER_COUPON:${a}`)];
const NO = "PRM26120007";
const policy = {
  discountPolicyNo: NO, discountPolicyTypeCd: "PRODUCT_COUPON", managementNm: "26FW 니트 10% 쿠폰", customerDisplayNm: "Knit 10% off", noticeDesc: null, benefitMethodCd: "RATE", discountAmt: null, discountRt: 10, maxDiscountAmt: 20000, minPurchaseAmt: 50000,
  policyStartAt: "2026-12-28T00:00:00", policyEndAt: "2026-12-31T23:59:00", gradeDiscountStackableYn: "Y", employeeDiscountStackableYn: "N", approvalRequiredYn: "Y", approvalStatusCd: "PENDING", registeredByAdminUserId: 3, registeredByAdminNm: "김하늘", useYn: "Y", stopReasonCd: null, stopDetailDesc: null, stoppedAt: null,
  issuedCouponRevokedYn: "N", rowVer: 4, newMemberJoinDayCnt: null, firstPurchaseOnlyYn: "N", employeeExcludedYn: "N", rejoinRestrictionAppliedYn: "N", usagePeriodMethodCd: "DAYS_AFTER_ISSUE", usageEndAt: null, usageDayCnt: 7, defaultIssueMethodCd: "CODE_ENTRY", publicCouponCd: "KNIT10",
  maxIssueQty: null, issuedQty: 1284, perMemberIssueLimitQty: 1, perMemberLimitPeriodCd: "ALL", budgetAmt: null, budgetExhaustedAt: null, displayStatusCd: "APPROVAL_PENDING",
};
const approval = (n: number, o = {}) => ({ discountPolicyApprovalHistId: n, approvalRoundSn: n, approvalRequestTypeCd: "INITIAL_START", approvalStatusCd: "PENDING", approvalTriggerCd: "COST_NOT_CALCULABLE", requestedByAdminUserId: 3, requestedByAdminNm: "김하늘", requestedAt: "2026-12-25T10:00:00", requestReasonDesc: "연말 니트 판매",
  discountCostBasisCd: "NO_ISSUE_LIMIT", maxDiscountCostAmt: null, decidedByAdminUserId: null, decidedByAdminNm: null, decidedAt: null, rejectionReasonCd: null, decisionCommentDesc: null, ...o });
const target = { discountPolicyTargetId: 1, targetTypeCd: "CATEGORY", inclusionTypeCd: "INCLUDE", styleId: null, styleColorId: null, categoryId: 21, brandId: null, seasonId: null, gradeId: null, exclusionReasonCd: null, gradeCd: null, targetCode: "TOP/KNIT", targetNm: "Knitwear" };
const base = { policy, targets: [target], approvals: [approval(2), approval(1, { requestedAt: "2026-12-24T09:30:00", approvalStatusCd: "REJECTED", decidedByAdminUserId: 9, decidedByAdminNm: "박서준", decidedAt: "2026-12-24T11:00:00", rejectionReasonCd: "COST_TOO_HIGH", decisionCommentDesc: "총 발급 수를 정해 주세요" })], availableCouponCnt: 1284,
  actions: { update: "결재 대기 중인 정책은 고칠 수 없습니다.", revokeRequest: null, stop: null, stopAndRevoke: null, grant: null, approve: null, reject: null } as Record<string, string | null> };
const running = { ...base, policy: { ...policy, approvalStatusCd: "APPROVED", displayStatusCd: "RUNNING" }, approvals: [approval(1, { approvalStatusCd: "APPROVED", decidedByAdminUserId: 9, decidedByAdminNm: "박서준", decidedAt: "2026-12-25T11:00:00" })], actions: { ...base.actions, update: null } as Record<string, string | null> };
const options = { brands: [{ BRAND_ID: 1, BRAND_NM: "MONOWAVE" }], seasons: [{ SEASON_ID: 4, SEASON_NM: "26FW" }], categories: [{ CATEGORY_ID: 21, CATEGORY_NM: "Knitwear", CATEGORY_PATH_KEY_VAL: "TOP/KNIT" }], colors: [], mds: [], columns: {}, codes: {} };

const coupon = (id: number, o = {}) => ({ memberCouponId: id, memberNo: "M0000000001", discountPolicyNo: NO, discountPolicyTypeCd: "PRODUCT_COUPON", customerDisplayNm: "Knit 10% off", couponStatusCd: "AVAILABLE", issueRouteCd: "CODE_ENTRY", issuedAt: "2026-12-25T10:00:00", usageStartAt: "2026-12-25T10:00:00", expiresAt: "2027-01-01T10:00:00", orderNo: null, rowVer: 4, ...o });
const coupons = [coupon(8803), coupon(8802, { couponStatusCd: "USED", orderNo: "20261225-ABCDEF" })];
const ev = (n: number, type: string, before: string | null, after: string, o = {}) => ({ afterMemberCouponRowVer: n, couponEventTypeCd: type, couponEventReasonCd: null, beforeStatusCd: before, afterStatusCd: after, eventDetailDesc: null, orderNo: null, processedByAdminNm: null, occurredAt: `2026-12-25T1${n}:00:00`, ...o });
const events = [ev(0, "ISSUED", null, "AVAILABLE"), ev(1, "RESERVED", "AVAILABLE", "RESERVED", { orderNo: "20261225-ABCDEF" }), ev(2, "USED", "RESERVED", "USED", { orderNo: "20261225-ABCDEF" }), ev(3, "RESTORED", "USED", "AVAILABLE", { orderNo: "20261225-ABCDEF", couponEventReasonCd: "ORDER_CANCELED" })];

type Sent = { method: string; path: string; body: Record<string, unknown> };
type Answer = (s: Sent, n: number) => { status?: number; body: unknown } | "abort" | undefined;
async function setup(page: Page, perms = ALL, detail: () => object = () => base, answer: Answer = () => undefined) {
  const sent: Sent[] = [], reads: URL[] = [];
  await adminSession(page, perms);
  await page.route("**/api/admin/styles/options", (r) => json(r, options));
  await page.route(/\/api\/admin\/styles\?/, (r) => json(r, { page: 1, size: 5, totalCnt: 1, items: [{ STYLE_ID: 1016, STYLE_NO: "MW26FWKN101", PRODUCT_NM: "Cable Knit" }] }));
  await page.route(/\/api\/admin\/member-coupons/, async (r) => {
    const q = r.request(), url = new URL(q.url()), path = url.pathname.replace("/api/admin/member-coupons", "");
    if (q.method() === "GET") {
      reads.push(url);
      if (!(await q.headerValue("x-access-reason"))) return json(r, { code: "ACCESS_REASON_REQUIRED", detail: "사유 없음" }, 400);
      return json(r, path === "" ? { page: 1, size: 50, totalCnt: coupons.length, items: coupons } : events);
    }
    const s = { method: q.method(), path, body: q.postDataJSON() };
    sent.push(s);
    const a = answer(s, sent.length);
    if (a && a !== "abort") return json(r, a.body, a.status ?? 200);
    return r.fulfill({ status: 204 });
  });
  await page.route(/\/api\/admin\/discount-policies/, async (r) => {
    const q = r.request(), url = new URL(q.url()), path = url.pathname.replace("/api/admin/discount-policies", "");
    if (q.method() === "GET") {
      reads.push(url);
      return json(r, path === "" ? { page: 1, size: 50, totalCnt: 2, items: [policy] } : detail());
    }
    const s = { method: q.method(), path, body: q.postDataJSON() };
    sent.push(s);
    const a = answer(s, sent.filter((x) => x.path === path).length);
    if (a === "abort") return r.abort();
    if (a) return json(r, a.body, a.status ?? 200);
    return json(r, path === "/check" ? { approvalRequired: true, approvalTriggerCd: "COST_NOT_CALCULABLE", costBasisCd: "NO_ISSUE_LIMIT", maxDiscountCostAmt: null } : path.endsWith("/stop") ? { policyNo: NO, revokedCnt: 1284 } : detail());
  });
  return { sent, reads };
}
const go = (page: Page, tail: string) => page.goto(`${ADMIN}/discounts${tail}`);
const btn = (page: Page, name: string) => page.getByRole("button", { name, exact: true });
const box = (page: Page, name: string | RegExp) => page.getByRole("textbox", { name });
const dialog = (page: Page) => page.getByRole("dialog");
const pick = async (page: Page, name: string, option: string) => {
  await page.getByRole("combobox", { name, exact: true }).click();
  await page.getByRole("option", { name: option, exact: true }).click();
};
const fill = async (page: Page) => {
  await box(page, /^관리 이름/).fill("연말 쿠폰");
  await box(page, /^고객 표시 이름/).fill("Year-end 10%");
  await box(page, /^할인율/).fill("10");
  await page.getByLabel(/^발급 시작/).fill("2026-12-28T00:00");
  await page.getByLabel(/^발급 종료/).fill("2026-12-31T23:59");
  await box(page, /^사용 일수/).fill("7");
  await box(page, /^쿠폰 코드/).fill("year10");
};

test("목록과 결재: 상태는 서버 값, 결재 탭은 결재 권한자에게만 건수와 함께", async ({ page }) => {
  const { reads } = await setup(page);
  await go(page, "");
  await expect(page.getByRole("row", { name: new RegExp(NO) })).toContainText("결재 대기");
  await expect(page.getByRole("row", { name: new RegExp(NO) })).toContainText("1,284 / 한도 없음");
  await page.getByRole("link", { name: /^결재/ }).click();
  await expect(page).toHaveURL(/\/discounts\/approvals$/);
  await expect.poll(() => reads.some((u) => u.searchParams.get("approvalStatus") === "PENDING" && !u.searchParams.has("size"))).toBe(true);
});

test("권한: 조회만이면 등록 단추와 결재 탭이 없고, 상세에는 서버가 준 단추만 있다", async ({ page }) => {
  await setup(page, READ, () => ({ ...base, actions: {} }));
  await go(page, "");
  await expect(page.getByRole("row", { name: new RegExp(NO) })).toBeVisible();
  await expect(page.getByRole("link", { name: "쿠폰 정책 등록" })).toHaveCount(0);
  await expect(page.getByRole("link", { name: /^결재/ })).toHaveCount(0);
  await go(page, `/${NO}`);
  await expect(page.getByRole("heading", { name: "결재", exact: true })).toBeVisible();
  for (const n of ["승인", "반려", "요청 거두기", "고치기", "쿠폰 지급", "사용 중지"]) await expect(btn(page, n)).toHaveCount(0);
});

test("상세: 막힌 단추는 꺼진 채 까닭이 이어지고, 계산할 수 없는 비용을 0원으로 적지 않는다", async ({ page }) => {
  await setup(page, ALL, () => ({ ...base, actions: { ...base.actions, approve: "자신이 등록한 정책은 스스로 결정할 수 없습니다.", reject: "자신이 등록한 정책은 스스로 결정할 수 없습니다." } }));
  await go(page, `/${NO}`);
  await expect(btn(page, "승인")).toBeDisabled();
  await expect(btn(page, "반려")).toBeDisabled();
  await expect(btn(page, "승인")).toHaveAccessibleDescription(/자신이 등록한 정책/);
  await expect(btn(page, "고치기")).toBeDisabled();
  await expect(page.getByText("계산할 수 없음 (총 발급 수를 정하지 않음)").first()).toBeVisible();
  await expect(page.getByText(/^0원/)).toHaveCount(0);
  await expect(page.getByRole("region", { name: "지난 결재" })).toContainText("비용 과다. 총 발급 수를 정해 주세요");
  await expect(page.getByRole("region", { name: "대상" })).toContainText("Knitwear");
});

test("반려: 사유와 설명이 모두 있어야 보내고, 화면에서 본 행 버전을 보낸다", async ({ page }) => {
  const { sent } = await setup(page, APPROVE, () => ({ ...base, actions: { approve: null, reject: null } }));
  await go(page, `/${NO}`);
  await btn(page, "반려").click();
  const ok = dialog(page).getByRole("button", { name: "반려", exact: true });
  await expect(ok).toBeDisabled();
  await pick(page, "반려 사유 (필수)", "비용 과다");
  await expect(ok).toBeDisabled();
  await box(page, /^설명/).fill("발급 수를 정해 주세요");
  await ok.click();
  await expect(page.getByRole("status").filter({ hasText: "반려했습니다." })).toBeVisible();
  expect(sent).toEqual([{ method: "POST", path: `/${NO}/reject`, body: { rowVer: 4, reasonCd: "COST_TOO_HIGH", comment: "발급 수를 정해 주세요" } }]);
});

test("승인: 연 사이 정책이 바뀌었으면 달라진 칸을 보이고, 확인한 뒤에만 다시 읽은 행 버전으로 보낸다", async ({ page }) => {
  let ver = 4;
  const { sent } = await setup(page, APPROVE, () => ({ ...base, policy: { ...policy, rowVer: ver, minPurchaseAmt: ver === 4 ? 50000 : 10000 }, actions: { approve: null, reject: null } }), (s, n) => (n === 1 ? ((ver = 5), { status: 409, body: { code: "ROW_VERSION_CONFLICT", detail: "x" } }) : undefined));
  await go(page, `/${NO}`);
  await btn(page, "승인").click();
  await box(page, /^의견/).fill("확인함");
  const ok = dialog(page).getByRole("button", { name: "승인", exact: true });
  await ok.click();
  await expect(dialog(page).getByText("달라진 칸: 최소 구매 금액.")).toBeVisible();
  await expect(dialog(page)).toContainText("10,000원");
  await expect(box(page, /^의견/)).toHaveValue("확인함");
  await expect(ok).toBeDisabled();
  await btn(page, "확인했습니다").click();
  await ok.click();
  await expect(dialog(page)).toHaveCount(0);
  expect(sent.map((s) => s.body.rowVer)).toEqual([4, 5]);
});

test("등록: 확인한 뒤에만 저장하고, 칸을 바꾸면 다시 확인하고, 결재가 필요하면 요청 사유를 받는다", async ({ page }) => {
  const { sent } = await setup(page);
  await go(page, "/new");
  await expect(btn(page, "확인하기")).toBeDisabled();
  await fill(page);
  await btn(page, "확인하기").click();
  await expect(page.getByText("필요함. 비용을 계산할 수 없음")).toBeVisible();
  await expect(btn(page, "저장하고 결재 올리기")).toBeDisabled();
  await box(page, /^총 발급 수/).fill("5,000");
  await expect(page.getByText("확인한 뒤 내용이 바뀌었습니다. 다시 확인하세요.")).toBeVisible();
  await expect(btn(page, "저장하고 결재 올리기")).toHaveCount(0);
  await btn(page, "확인하기").click();
  await box(page, /^결재 요청 사유/).fill("연말 판매");
  await btn(page, "저장하고 결재 올리기").dblclick();
  await expect(page).toHaveURL(new RegExp(`/discounts/${NO}$`));
  await expect(page.getByText("저장하고 결재를 올렸습니다.")).toBeVisible();
  const saves = sent.filter((s) => s.path === "");
  expect(saves).toHaveLength(1);
  expect(saves[0].body).toMatchObject({ typeCd: "PRODUCT_COUPON", discountRt: 10, discountAmt: null, startAt: "2026-12-28T00:00:00", usageDayCnt: 7, usageEndAt: null, publicCouponCd: "year10", maxIssueQty: 5000, budgetAmt: null, employeeExcluded: false, targets: [], requestReason: "연말 판매" });
});

test("등록: 방식을 바꾸면 숨은 칸의 값은 보내지 않고, 무료배송은 배송비 쿠폰에서만 고른다", async ({ page }) => {
  const { sent } = await setup(page);
  await go(page, "/new");
  await fill(page);
  await box(page, /^최대 할인 금액/).fill("20000");
  await page.getByRole("combobox", { name: "할인 방식", exact: true }).click();
  await expect(page.getByRole("option", { name: "무료배송" })).toHaveCount(0);
  await page.getByRole("option", { name: "정액" }).click();
  await box(page, /^할인 금액/).fill("3000");
  await btn(page, "확인하기").click();
  await expect.poll(() => sent.length).toBe(1);
  expect(sent[0].body).toMatchObject({ benefitMethodCd: "FIXED_AMOUNT", discountAmt: 3000, discountRt: null, maxDiscountAmt: null });
  await page.getByRole("radio", { name: "배송비 쿠폰" }).check();
  await pick(page, "할인 방식", "무료배송");
  await btn(page, "확인하기").click();
  await expect.poll(() => sent.length).toBe(2);
  expect(sent[1].body).toMatchObject({ typeCd: "DELIVERY_FEE_COUPON", benefitMethodCd: "FREE_SHIPPING", discountAmt: null });
});

test("대상: 품번으로 찾아 더하고, 제외에는 까닭이 있어야 하고, 같은 대상은 두 번 더하지 않는다", async ({ page }) => {
  const { sent } = await setup(page);
  await go(page, "/new");
  await fill(page);
  await box(page, "품번").fill("mw26fwkn101");
  await btn(page, "상품 더하기").click();
  await expect(page.getByRole("region", { name: "고른 대상" })).toContainText("MW26FWKN101 Cable Knit");
  await btn(page, "상품 더하기").click();
  await expect(page.getByText("MW26FWKN101 Cable Knit은(는) 이미 있습니다.")).toBeVisible();
  await pick(page, "대상 유형", "관리 분류");
  await pick(page, "구분", "제외");
  await pick(page, "대상", "TOP/KNIT Knitwear");
  await expect(btn(page, "대상 더하기")).toBeDisabled();
  await pick(page, "제외 까닭 (필수)", "신상품");
  await btn(page, "대상 더하기").click();
  await btn(page, "확인하기").click();
  await expect.poll(() => sent.length).toBe(1);
  expect(sent[0].body.targets).toEqual([{ targetTypeCd: "STYLE", inclusionTypeCd: "INCLUDE", targetId: 1016, exclusionReasonCd: null }, { targetTypeCd: "CATEGORY", inclusionTypeCd: "EXCLUDE", targetId: 21, exclusionReasonCd: "NEW_ARRIVAL" }]);
});

test("고치기: 남이 먼저 저장했으면 달라진 칸을 보이고, 확인한 뒤에만 새 버전으로 저장한다", async ({ page }) => {
  let now: object = running;
  const { sent } = await setup(page, ALL, () => now, (s, n) => {
    if (s.path === "/check") return { body: { approvalRequired: false, approvalTriggerCd: null, costBasisCd: "BUDGET_AMOUNT", maxDiscountCostAmt: 1000000 } };
    if (n > 1) return undefined;
    now = { ...running, policy: { ...running.policy, rowVer: 5, minPurchaseAmt: 70000 } };
    return { status: 409, body: { code: "ROW_VERSION_CONFLICT", detail: "x" } };
  });
  await go(page, `/${NO}/edit`);
  await expect(page.getByRole("radio", { name: "상품 쿠폰" })).toBeDisabled();
  await box(page, /^관리 이름/).fill("내가 고친 이름");
  await btn(page, "확인하기").click();
  await btn(page, "저장").click();
  await expect(page.getByText("달라진 칸: 최소 구매 금액.")).toBeVisible();
  await expect(box(page, /^관리 이름/)).toHaveValue("내가 고친 이름");
  await expect(btn(page, "저장")).toBeDisabled();
  await btn(page, "확인했고, 내가 쓴 값으로 저장하겠습니다").click();
  await btn(page, "저장").click();
  await expect(page).toHaveURL(new RegExp(`/discounts/${NO}$`));
  expect(sent.filter((s) => s.method === "PUT").map((s) => s.body.rowVer)).toEqual([4, 5]);
});

test("고치기: 서버가 막은 정책은 폼을 열지 않고 까닭을 보인다", async ({ page }) => {
  await setup(page);
  await go(page, `/${NO}/edit`);
  await expect(page.getByText("결재 대기 중인 정책은 고칠 수 없습니다.")).toBeVisible();
  await expect(btn(page, "확인하기")).toHaveCount(0);
});

test("시작한 할인 고치기: 적은 칸만 있고, 남이 먼저 고쳤으면 확인한 뒤에만 보내고, 결재가 필요하면 까닭이 남는다", async ({ page }) => {
  const started = { ...running, policy: { ...running.policy, maxIssueQty: 1000, budgetAmt: null }, actions: { ...running.actions, update: "이미 시작한 정책입니다.", change: null } };
  let now: object = started;
  const { sent } = await setup(page, ALL, () => now, (s, n) => {
    if (n === 1) {
      now = { ...started, policy: { ...started.policy, rowVer: 5, maxIssueQty: 1500 } };
      return { status: 409, body: { code: "ROW_VERSION_CONFLICT", detail: "x" } };
    }
    return n === 2 ? { status: 409, body: { code: "DISCOUNT_POLICY_STATE", detail: "결재가 필요한 변경입니다." } } : undefined;
  });
  await go(page, `/${NO}`);
  await btn(page, "고치기").click();
  const d = dialog(page), ok = d.getByRole("button", { name: "고치기", exact: true });
  await expect(d.getByRole("textbox", { name: /할인율|예산/ })).toHaveCount(0);
  await d.getByRole("textbox", { name: /^총 발급 수/ }).fill("2,000");
  await ok.click();
  await expect(d.getByText("달라진 칸: 총 발급 수.")).toBeVisible();
  await expect(ok).toBeDisabled();
  await d.getByRole("button", { name: "확인했고, 내가 쓴 값으로 저장하겠습니다" }).click();
  await ok.click();
  await expect(d.getByText("결재가 필요한 변경입니다.", { exact: true })).toBeVisible();
  await expect(d.getByRole("textbox", { name: /^총 발급 수/ })).toHaveValue("2,000");
  await d.getByRole("checkbox", { name: "대상 상품도 고치기" }).check();
  await d.getByRole("button", { name: /빼기$/ }).click();
  await ok.click();
  await expect(page.getByText("고쳤습니다. 고객에게 바로 적용됩니다.")).toBeVisible();
  expect(sent.map((s) => [s.path, s.body.rowVer])).toEqual([[`/${NO}/change`, 4], [`/${NO}/change`, 5], [`/${NO}/change`, 5]]);
  expect(sent[0].body.policy).toEqual({ managementNm: policy.managementNm, customerDisplayNm: "Knit 10% off", noticeDesc: null, endAt: expect.stringContaining("2026-12-31T23:59"), maxIssueQty: 2000, budgetAmt: null, targets: null, requestReason: null });
  expect((sent[2].body.policy as { targets: unknown[] }).targets).toEqual([]);
});

test("시작한 할인의 결재: 지금 조건과 승인하면 바뀔 조건을 함께 보이고, 요청하면 승인 전까지 그대로라고 알린다", async ({ page }) => {
  const started = { ...running, policy: { ...running.policy, maxIssueQty: 1000 }, actions: { ...running.actions, change: null } };
  const asked = { ...started, pendingTargets: [{ targetTypeCd: "STYLE", inclusionTypeCd: "INCLUDE", targetId: 1016, exclusionReasonCd: null, targetCode: "MW26FWKN101", targetNm: "Cable Knit" }], actions: { ...base.actions, change: "결재를 기다리는 변경이 있습니다." }, approvals: [approval(2, { approvalRequestTypeCd: "CHANGE_AFTER_START", policyEndAt: "2027-01-10T00:00:00", budgetAmt: null, targetJson: JSON.stringify([{ targetTypeCd: "STYLE", inclusionTypeCd: "INCLUDE", targetId: 1016, exclusionReasonCd: null }]), ruleJson: JSON.stringify({ maxIssueQty: "3000" }) })] };
  let now: object = started;
  const { sent } = await setup(page, ALL, () => now, (s) => { if (s.path.endsWith("/change")) now = asked; return undefined; });
  await go(page, `/${NO}`);
  await btn(page, "고치기").click();
  await box(page, /^총 발급 수/).fill("3000");
  await box(page, /^결재 요청 사유/).fill("연말 재고");
  await dialog(page).getByRole("button", { name: "고치기", exact: true }).click();
  await expect(page.getByText(/승인될 때까지 할인은 지금 조건 그대로/)).toBeVisible();
  expect((sent[0].body.policy as { requestReason: string }).requestReason).toBe("연말 재고");
  await btn(page, "승인").click();
  const t = dialog(page).getByRole("region", { name: "승인하면 바뀌는 것" });
  await expect(t.getByRole("row", { name: /총 발급 수/ })).toContainText("1,000장3,000장");
  await expect(t.getByRole("row", { name: /발급 종료/ })).toContainText("2027-01-10");
  await expect(t.getByRole("row", { name: /대상 더함/ })).toContainText("MW26FWKN101 Cable Knit");
  await expect(t.getByRole("row", { name: /대상 뺌/ })).toContainText("Knitwear");
});

test("권한: 회원 쿠폰 권한이 없으면 거두며 중지하는 칸과 탭이 없고, 그 권한만 있으면 할인 정책은 열리지 않는다", async ({ page }) => {
  const { stopAndRevoke: _s, grant: _g, ...actions } = running.actions;
  await setup(page, WRITE, () => ({ ...running, actions }));
  await go(page, `/${NO}`);
  await expect(btn(page, "쿠폰 지급")).toHaveCount(0);
  await expect(page.getByRole("link", { name: "회원 쿠폰" })).toHaveCount(0);
  await btn(page, "사용 중지").click();
  await expect(page.getByRole("checkbox", { name: "이미 준 쿠폰도 거두기" })).toHaveCount(0);
  await setup(page, ["PRM_MEMBER_COUPON:READ"]);
  await page.goto(`${ADMIN}/discounts/member-coupons`);
  await expect(page.getByRole("navigation", { name: "할인·쿠폰 화면" }).getByRole("link")).toHaveText(["회원 쿠폰"]);
  await page.goto(`${ADMIN}/discounts`);
  await expect(page.getByText("403")).toBeVisible();
});

const camp = { campaignId: 1, campaignNo: "CMP26120001", campaignNm: "연말 니트", campaignTypeCd: "SEASON_SALE", campaignStatusCd: "CONFIRMED", statusChangedAt: "2026-12-20T10:00:00", campaignStartAt: "2026-12-20T00:00:00", campaignEndAt: "2027-01-05T00:00:00", discountBudgetAmt: 270000000, advertisingBudgetAmt: null, targetSalesAmt: null, targetNewMemberCnt: null, campaignGoalDesc: null, targetCustomerDesc: null, utmCampaignVal: null, responsibleAdminUserId: 3, responsibleAdminNm: "김하늘", resultSummaryDesc: null, cancelReasonDesc: null, rowVer: 2 };
const campDetail = (verdictCd: string, o = {}) => ({ campaign: { ...camp, ...o }, policies: [{ discountPolicyId: 7, discountPolicyNo: NO, managementNm: "26FW 니트 10% 쿠폰", discountPolicyTypeCd: "PRODUCT_COUPON", displayStatusCd: "RUNNING", costBasisCd: "UNCAPPED", costAmt: null, rowVer: 4 }], compared: { budgetSumAmt: 270000000, computedSumAmt: 0, stoppedUsedSumAmt: 0, totalAmt: 270000000, uncappedCnt: 1, uncappedNms: ["26FW 니트 10% 쿠폰"], verdictCd } });
test("캠페인: 상한 없는 할인이 있으면 예산 안이라고 하지 않고, 남이 먼저 고쳤으면 확인을 받고, 담당은 그대로 보낸다", async ({ page }) => {
  await setup(page);
  let now: object = campDetail("UNKNOWN");
  const sent: Sent[] = [];
  await page.route(/\/api\/admin\/campaigns/, async (r) => {
    const q = r.request(), path = new URL(q.url()).pathname.replace("/api/admin/campaigns", "");
    if (q.method() === "GET") return json(r, path === "" ? [camp] : path === "/options" ? { admins: [{ adminUserId: 3, adminNm: "김하늘" }] } : now);
    sent.push({ method: q.method(), path, body: q.postDataJSON() });
    if (sent.length === 1) { now = campDetail("UNKNOWN", { rowVer: 3, discountBudgetAmt: 300000000 }); return json(r, { code: "ROW_VERSION_CONFLICT", detail: "x" }, 409); }
    if (path === "/assign") return r.fulfill({ status: 204 });
    return json(r, now);
  });
  await page.goto(`${ADMIN}/campaigns`);
  await btn(page, "연말 니트").click();
  await expect(page.getByText(/상한 없는 할인 1개/)).toBeVisible();
  await expect(page.getByText("넘는지 알 수 없습니다", { exact: false })).toBeVisible();
  await expect(page.getByText("예산 안입니다")).toHaveCount(0);
  await btn(page, "고치기").click();
  await page.getByRole("textbox", { name: "목표", exact: true }).fill("니트 매출");
  await btn(page, "저장").click();
  await expect(page.getByText("달라진 칸: 할인 예산.", { exact: false })).toBeVisible();
  await expect(btn(page, "저장")).toBeDisabled();
  await btn(page, "확인했고, 내가 쓴 값으로 저장하겠습니다").click();
  await btn(page, "저장").click();
  await expect(page.getByText("고쳤습니다.")).toBeVisible();
  expect(sent.map((s) => s.body.rowVer)).toEqual([2, 3]);
  expect(sent[1].body.campaign).toMatchObject({ responsibleAdminUserId: 3, goal: "니트 매출", discountBudgetAmt: 270000000 });
  await btn(page, "26FW 니트 10% 쿠폰 빼기").click();
  await dialog(page).getByRole("button", { name: "빼기", exact: true }).click();
  await expect.poll(() => sent.at(-1)).toEqual({ method: "POST", path: "/assign", body: { policyNo: NO, rowVer: 4, campaignNo: null } });
  expect((await new AxeBuilder({ page }).analyze()).violations.map((v) => v.id)).toEqual([]);
  expect(await page.evaluate(() => document.documentElement.scrollWidth - document.documentElement.clientWidth)).toBeLessThanOrEqual(0);
});

test("쿠폰팩: 내가 넣은 구성은 확인할 수 없고, 쓰는 팩이 있으면 바꾼다는 확인을 받고 그 번호를 보낸다", async ({ page }) => {
  await setup(page);
  const pack = (no: string, o = {}) => ({ couponPackNo: no, couponPackTypeCd: "JOIN", managementNm: `가입 팩 ${no.at(-1)}`, customerDisplayNm: "Welcome", couponPackDesc: null, issueNotificationYn: "Y", responsibleAdminUserId: null, responsibleAdminNm: null, useYn: null, stopReasonCd: null, stopDetailDesc: null, stoppedAt: null, gradeCds: null, rowVer: 1, ...o });
  const it = (id: number, o = {}) => ({ couponPackItemId: id, discountPolicyNo: NO, policyDisplayNm: `쿠폰 ${id}`, applyStartDt: "2026-12-26", applyEndDt: null, issueQty: 1, issueDelayDayCnt: 0, sortSn: id, registeredByAdminUserId: 9, registeredByAdminNm: "박서준", verifiedByAdminNm: null, verifiedAt: null, firstIssuedAt: null, stopReasonCd: null, stoppedAt: null, rowVer: 3, ...o });
  const now = { pack: pack("CPK26120002"), items: [it(1, { registeredByAdminUserId: 1, registeredByAdminNm: "시험" }), it(2), it(3, { verifiedAt: "2026-12-25T10:00:00", verifiedByAdminNm: "김하늘", firstIssuedAt: "2026-12-25T11:00:00" })] };
  const sent: Sent[] = [];
  await page.route(/\/api\/admin\/coupon-packs/, async (r) => {
    const q = r.request(), url = new URL(q.url()), path = url.pathname.replace("/api/admin/coupon-packs", "");
    if (q.method() === "GET") return json(r, path ? now : url.searchParams.get("useYn") === "Y" ? [pack("CPK26120001", { useYn: "Y" })] : [now.pack]);
    sent.push({ method: q.method(), path, body: q.postDataJSON() });
    return json(r, now);
  });
  await page.goto(`${ADMIN}/coupon-packs`);
  await btn(page, "가입 팩 2").click();
  await expect(btn(page, "쿠폰 1 확인")).toHaveCount(0);
  await expect(page.getByText(/다른 관리자가 확인해야 합니다/)).toBeVisible();
  await expect(btn(page, "쿠폰 3 고치기")).toHaveCount(0);
  await expect(btn(page, "쿠폰 3 종료일 앞당기기")).toBeVisible();
  await btn(page, "쿠폰 2 확인").click();
  await btn(page, "확인함").click();
  await btn(page, "사용 시작").click();
  const ok = dialog(page).getByRole("button", { name: "사용 시작" });
  await expect(dialog(page).getByRole("checkbox", { name: /가입 팩 1/ })).toBeVisible();
  await expect(ok).toBeDisabled();
  await dialog(page).getByRole("checkbox").check();
  await ok.click();
  await expect(page.getByText("가입 팩 1을(를) 멈추고", { exact: false })).toBeVisible();
  expect(sent).toEqual([{ method: "POST", path: "/CPK26120002/items/2/verify", body: { rowVer: 3 } }, { method: "POST", path: "/CPK26120002/start", body: { rowVer: 1, replacePackNo: "CPK26120001" } }]);
  await page.evaluate(() => document.fonts.ready);
  expect((await new AxeBuilder({ page }).analyze()).violations.map((v) => v.id)).toEqual([]);
  expect(await page.evaluate(() => document.documentElement.scrollWidth - document.documentElement.clientWidth)).toBeLessThanOrEqual(0);
});

test("중지: 준 쿠폰까지 거두려면 정책 번호를 따라 써야 한다", async ({ page }) => {
  const { sent } = await setup(page, ALL, () => running);
  await go(page, `/${NO}`);
  await btn(page, "사용 중지").click();
  await pick(page, "까닭 (필수)", "입력 오류");
  await expect(dialog(page).getByRole("button", { name: "중지", exact: true })).toBeEnabled();
  await page.getByRole("checkbox", { name: "이미 준 쿠폰도 거두기" }).check();
  await expect(dialog(page)).toContainText("1,284장");
  const ok = dialog(page).getByRole("button", { name: "중지하고 거두기" });
  await expect(ok).toBeDisabled();
  await box(page, /정책 번호/).fill(NO);
  await ok.click();
  await expect(page.getByText("쿠폰 1,284장을 거뒀습니다.")).toBeVisible();
  expect(sent[0].body).toEqual({ rowVer: 4, reasonCd: "INPUT_ERROR", detail: null, revokeIssued: true });
});

test("지급: 끊긴 뒤 다시 보내도 같은 요청 키이고, 회원마다 결과를 보인다", async ({ page }) => {
  const { sent } = await setup(page, ALL, () => running, (s, n) => (s.path.endsWith("/grants") ? (n === 1 ? "abort" : { body: [{ memberNo: "M1", resultCd: "ALREADY_ISSUED", memberCouponId: 1 }, { memberNo: "M2", resultCd: "COUPON_LIMIT_REACHED", memberCouponId: null }] }) : undefined));
  await go(page, `/${NO}`);
  await btn(page, "쿠폰 지급").click();
  await box(page, /^회원번호/).fill("M1\nM2\nM1");
  await box(page, /^까닭/).fill("배송 지연 사과");
  await btn(page, "2명에게 지급").click();
  await expect(dialog(page).getByText("일부 회원은 이미 받았을 수 있습니다.")).toBeVisible();
  await btn(page, "취소").click();   // 처음 누르면 닫지 않고 한 번 더 묻는다
  await expect(dialog(page)).toContainText("한 번 더 누르세요");
  await btn(page, "2명에게 지급").click();
  await expect(page.getByRole("region", { name: "지급 결과" })).toContainText("1인 한도만큼 받음");
  expect(sent).toHaveLength(2);
  expect(sent[0].body.requestKey).toBe(sent[1].body.requestKey);
  expect(sent[1].body.memberNos).toEqual(["M1", "M2"]);
  await dialog(page).getByRole("button", { name: "닫기", exact: true }).last().click();
  await expect(page.getByText("쿠폰을 1명에게 지급했습니다. 1명은 받지 못했습니다.")).toBeVisible();
});

test("지급: 답이 오기 전이나 답을 못 받은 뒤에는 Esc와 취소가 창을 바로 닫지 않는다", async ({ page }) => {
  const { sent } = await setup(page, ALL, () => running);
  let release = () => {};
  const wait = new Promise<void>((r) => { release = r; });
  await page.route("**/grants", async (r) => { await wait; await r.abort(); });
  await go(page, `/${NO}`);
  await btn(page, "쿠폰 지급").click();
  await box(page, /^회원번호/).fill("M1");
  await box(page, /^까닭/).fill("사과");
  await btn(page, "1명에게 지급").click();
  await page.keyboard.press("Escape");
  await expect(dialog(page).getByText("지급하는 중입니다.")).toBeVisible();
  release();
  await expect(dialog(page).getByText("일부 회원은 이미 받았을 수 있습니다.")).toBeVisible();
  await expect(dialog(page)).not.toContainText("한 번 더 누르세요");   // 까닭이 바뀌었으니 다시 묻는다
  await page.keyboard.press("Escape");
  await expect(dialog(page)).toContainText("한 번 더 누르세요");
  await expect(box(page, /^회원번호/)).toHaveValue("M1");
  await page.keyboard.press("Escape");
  await expect(dialog(page)).toHaveCount(0);
  await btn(page, "쿠폰 지급").click();   // 다시 열린다
  await expect(dialog(page)).toBeVisible();
  expect(sent).toHaveLength(0);
});

const reason = (page: Page) => pick(page, "열람 사유 (개인정보 접속 기록용)", "고객 문의 응대");

test("회원 쿠폰: 열람 사유를 고른 뒤에만 읽고, 발급부터 복원까지 이력으로 보인다", async ({ page }) => {
  const { reads } = await setup(page, [...READ, "PRM_MEMBER_COUPON:READ"]);
  await go(page, `/member-coupons?policyNo=${NO}`);
  await expect(page.getByText("열람 사유를 고르면 목록이 보입니다.")).toBeVisible();
  expect(reads.filter((u) => u.pathname.includes("member-coupons"))).toHaveLength(0);
  await reason(page);
  await expect(page.getByRole("row", { name: /M0000000001/ })).toHaveCount(2);
  const first = reads.find((u) => u.pathname.endsWith("member-coupons"))!;
  expect([first.searchParams.get("policyNo"), first.searchParams.get("from")]).toEqual([NO, null]);
  await expect(btn(page, "쿠폰 8803 거두기")).toHaveCount(0);
  await btn(page, "쿠폰 8803 이력").click();
  const rows = dialog(page).getByRole("row");
  await expect(rows).toHaveCount(5);
  await expect(rows.nth(4)).toContainText("사용함 → 사용 가능");
  await expect(rows.nth(4)).toContainText("주문 취소");
});

test("회원 쿠폰 거두기: 쓴 쿠폰에는 단추가 없고, 까닭이 필수이고, 그사이 쓰였으면 창에 까닭이 남는다", async ({ page }) => {
  const { sent } = await setup(page, ALL, undefined, (_, n) => (n === 1 ? { status: 409, body: { code: "COUPON_NOT_REVOCABLE", detail: "사용 가능한 쿠폰만 회수할 수 있습니다." } } : undefined));
  await go(page, "/member-coupons");
  await reason(page);
  await expect(btn(page, "쿠폰 8802 거두기")).toHaveCount(0);
  await btn(page, "쿠폰 8803 거두기").click();
  const ok = dialog(page).getByRole("button", { name: "되돌릴 수 없게 거두기" });
  await expect(ok).toBeDisabled();
  await box(page, /^까닭/).fill("잘못 준 쿠폰");
  await ok.click();
  await expect(dialog(page).getByRole("alert")).toContainText("사용 가능한 쿠폰만");
  await ok.click();
  await expect(page.getByText("쿠폰 8803을(를) 거뒀습니다.")).toBeVisible();
  expect(sent[1]).toEqual({ method: "POST", path: "/8803/revoke", body: { rowVer: 4, reason: "잘못 준 쿠폰" } });
});

for (const [name, tail, act] of [
  ["목록", "", async (p: Page) => { await expect(p.getByRole("row", { name: new RegExp(NO) })).toBeVisible(); }],
  ["상세", `/${NO}`, async (p: Page) => { await expect(p.getByRole("region", { name: "대상" })).toContainText("Knitwear"); }],
  ["등록", "/new", async (p: Page) => { await fill(p); await btn(p, "확인하기").click(); await expect(p.getByText("필요함.")).toBeVisible(); }],
  ["회원 쿠폰", "/member-coupons", async (p: Page) => { await reason(p); await expect(p.getByRole("row", { name: /M0000000001/ })).toHaveCount(2); }],
  ["중지 창", `/${NO}`, async (p: Page) => { await btn(p, "사용 중지").click(); await p.getByRole("checkbox").check(); }],
] as [string, string, (p: Page) => Promise<void>][])
  test(`접근성과 폭: ${name}에 위반이 없고 쪽이 옆으로 넘치지 않는다`, async ({ page }) => {
    await setup(page);
    await go(page, tail);
    await act(page);
    const r = await new AxeBuilder({ page }).withTags(["wcag2a", "wcag2aa", "wcag21a", "wcag21aa"]).analyze();
    expect(r.violations.map((v) => `${v.id}: ${v.nodes.map((n) => n.target).join(" | ")}`)).toEqual([]);
    expect(await page.evaluate(() => document.documentElement.scrollWidth - innerWidth)).toBeLessThanOrEqual(0);
    await page.screenshot({ path: test.info().outputPath("shot.png"), fullPage: name !== "중지 창" });
  });
