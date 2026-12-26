import { expect, test, dialog, mdAdmin, choose } from "../../lib/adminFixtures";
import { MD_STATE } from "../../lib/env";
import { H } from "../../lib/member";
import type { Page } from "@playwright/test";

// 할인·쿠폰 화면을 실제 서버에 이은 시험 (22번, 서버 20번). 등록 → 결재 → 고객이 코드로 받음 → 회원 쿠폰 → 거두기 → 중지.
// 주문에 쓰고 취소해 복원하는 것은 주문이 쿠폰을 받게 된 뒤 더한다.
const code = () => `E2E${Math.random().toString(36).slice(2, 10).toUpperCase()}`;
/** 한국 시각의 분 단위. 서버는 시작이 지금보다 뒤여야 받는다 */
const at = (ms: number) => new Date(Date.now() + ms + 9 * 3600_000).toISOString().slice(0, 16);

/** 태그 트리 PDF에 넣을 실제 화면 (결과 폴더에 남음) */
const shot = (page: Page, name: string, fullPage = true) => page.screenshot({ path: test.info().outputPath(`shot-${name}.png`), fullPage });

async function register(page: Page, name: string, coupon: string, start: string): Promise<string> {
  await page.goto("/discounts/new");
  await page.getByRole("textbox", { name: /^관리 이름/ }).fill(name);
  await page.getByRole("textbox", { name: /^고객 표시 이름/ }).fill("E2E 10% off");
  await page.getByRole("textbox", { name: /^할인율/ }).fill("10");
  await page.getByLabel(/^발급 시작/).fill(start);
  await page.getByLabel(/^발급 종료/).fill(at(3 * 86400_000));
  await page.getByRole("textbox", { name: /^사용 일수/ }).fill("7");
  await page.getByRole("textbox", { name: /^쿠폰 코드/ }).fill(coupon);
  await page.getByRole("button", { name: "확인하기" }).click();
  await expect(page.getByText(/^필요함\./)).toBeVisible();   // 총 발급 수가 없어 비용을 계산할 수 없음
  await page.getByRole("textbox", { name: /^결재 요청 사유/ }).fill("화면 시험");
  await shot(page, "등록");
  await page.getByRole("button", { name: "저장하고 결재 올리기" }).click();
  await expect(page).toHaveURL(/\/discounts\/PRM\d+$/);
  return page.url().split("/").at(-1)!;
}

test("쿠폰 한 건의 길: MD 등록 → 다른 사람 결재 → 고객이 받음 → 이력 → 거두기 → 중지", async ({ page, browser, shop, admin, baseURL }) => {
  test.setTimeout(300_000);
  const coupon = code(), start = at(2 * 60_000), name = `화면 시험 ${coupon}`;
  const md = await (await browser.newContext({ storageState: MD_STATE, baseURL })).newPage();
  const no = await register(md, name, coupon, start);
  await expect(md.getByText("결재 대기").first()).toBeVisible();
  await expect(md.getByRole("button", { name: "승인", exact: true })).toHaveCount(0);   // MD에게는 결재 권한이 없다 (AD-59 A)
  const api = await mdAdmin();
  await expect(api.call("POST", `/api/admin/discount-policies/${no}/approve`, { rowVer: 0, comment: null })).rejects.toThrow(/: 403/);
  await api.close();
  await md.context().close();

  await page.goto("/discounts/approvals");
  await page.getByRole("link", { name: no }).click();
  await expect(page.getByRole("button", { name: "승인", exact: true })).toBeEnabled();
  await shot(page, "결재");
  await page.getByRole("button", { name: "승인", exact: true }).click();
  await dialog(page, "결재 승인").getByRole("button", { name: "승인", exact: true }).click();
  await expect(page.getByText("승인했습니다.")).toBeVisible();

  // 시작할 때까지 기다렸다가 한 번만 넣는다. 틀린 때에 되풀이하면 서버가 코드를 마구 넣는 것으로 보고 막는다(429)
  await expect.poll(async () => (await admin.call<{ policy: { displayStatusCd: string } }>("GET", `/api/admin/discount-policies/${no}`)).policy.displayStatusCd, { timeout: 180_000, intervals: [5_000] }).toBe("RUNNING");
  const got = await shop.customer.post("/api/members/me/coupons/code", { headers: { ...H, Authorization: `Bearer ${shop.member.token}` }, data: { code: coupon } });
  expect(got.status(), await got.text()).toBe(201);

  await page.goto(`/discounts/member-coupons?memberNo=${shop.member.memberNo}`);
  const row = page.getByRole("row", { name: new RegExp(no) });
  await expect(row).toContainText("사용 가능");
  await shot(page, "회원쿠폰");
  await row.getByRole("button", { name: /이력$/ }).click();
  await expect(dialog(page, "쿠폰 이력").getByRole("region", { name: "쿠폰 이력" })).toContainText("발급");
  await shot(page, "이력", false);
  await page.keyboard.press("Escape");
  await row.getByRole("button", { name: /거두기$/ }).click();
  await dialog(page, "쿠폰 거두기").getByRole("textbox", { name: /^까닭/ }).fill("화면 시험");
  await page.getByRole("button", { name: "되돌릴 수 없게 거두기" }).click();
  await expect(row).toContainText("거둠");

  await page.goto("/discounts");
  await expect(page.getByRole("link", { name: no })).toBeVisible();
  await shot(page, "목록");
  await page.goto(`/discounts/${no}`);
  await expect(page.getByRole("button", { name: "사용 중지", exact: true })).toBeVisible();
  await shot(page, "상세");
  await page.getByRole("button", { name: "사용 중지", exact: true }).click();
  const stop = dialog(page, "사용 중지");
  await choose(stop.getByRole("combobox"), "PLANNED_END");
  await stop.getByRole("button", { name: "중지", exact: true }).click();
  await expect(page.getByText("중지했습니다. 이미 준 쿠폰은 기한까지 쓸 수 있습니다.")).toBeVisible();
  await expect(page.getByRole("heading", { level: 1 })).toContainText("중지");
});

test("본인 결재 금지: 등록한 사람은 승인 권한이 있어도 막히고, 요청을 거둔 뒤 고쳐 다시 올린다", async ({ page, admin }) => {
  const no = await register(page, `본인 결재 ${code()}`, code(), at(3600_000));
  await expect(page.getByRole("button", { name: "승인", exact: true })).toBeDisabled();
  const before = await admin.call<{ policy: { rowVer: number } }>("GET", `/api/admin/discount-policies/${no}`);
  await expect(admin.call("POST", `/api/admin/discount-policies/${no}/approve`, { rowVer: before.policy.rowVer, comment: null })).rejects.toThrow(/: 4\d\d/);
  await page.getByRole("button", { name: "요청 거두기" }).click();
  await dialog(page, "결재 요청 거두기").getByRole("button", { name: "거두기" }).click();
  await expect(page.getByText("결재 요청을 거뒀습니다.")).toBeVisible();
  await page.getByRole("link", { name: "고치기" }).click();
  await page.getByRole("textbox", { name: /^최소 구매 금액/ }).fill("50,000");
  await page.getByRole("button", { name: "확인하기" }).click();
  await page.getByRole("textbox", { name: /^결재 요청 사유/ }).fill("최소 금액을 더함");
  await page.getByRole("button", { name: "저장하고 결재 올리기" }).click();
  await expect(page.getByText("저장하고 결재를 올렸습니다.")).toBeVisible();
  await expect(page.getByText("50,000원").first()).toBeVisible();
});

// 아래 둘은 20번의 캠페인·쿠폰팩 서버가 있는 판(next 21시 판부터)에서 돈다
test("캠페인: 등록 → 할인 묶기 → 빼기 → 확정 → 취소", async ({ page, browser, admin, baseURL }) => {
  const name = `캠페인 ${code()}`, policyName = `묶을 할인 ${code()}`;
  const md = await browser.newContext({ storageState: MD_STATE, baseURL });
  const no = await register(await md.newPage(), policyName, code(), at(3600_000));
  await md.close();
  await page.goto("/campaigns");
  await page.getByRole("button", { name: "캠페인 등록" }).click();
  const d = dialog(page, "캠페인 등록");
  await d.getByRole("textbox", { name: /^이름/ }).fill(name);
  await choose(d.getByRole("combobox", { name: /^유형/ }), { index: 1 });
  await choose(d.getByRole("combobox", { name: "담당" }), /박서준/);
  await d.getByLabel(/^시작/).fill(at(3600_000));
  await d.getByLabel(/^종료/).fill(at(5 * 86400_000));
  await d.getByRole("textbox", { name: "할인 예산" }).fill("1,000,000");
  await d.getByRole("button", { name: "등록", exact: true }).click();
  const detail = page.getByRole("region", { name: "캠페인 상세" });
  await expect(detail.getByRole("heading", { level: 2, name: new RegExp(name) })).toBeVisible();
  await detail.getByRole("button", { name: "할인 묶기" }).click();
  await dialog(page, "할인 묶기").getByRole("textbox").fill(no);
  // 결재를 기다리는 할인은 묶지 못하고, 창과 쓴 번호가 남는다. 승인된 뒤에는 그 창에서 그대로 묶인다
  await dialog(page, "할인 묶기").getByRole("button", { name: "묶기", exact: true }).click();
  await expect(dialog(page, "할인 묶기").getByRole("alert")).toContainText("결재를 기다리는 할인입니다");
  const { policy } = await admin.call<{ policy: { rowVer: number } }>("GET", `/api/admin/discount-policies/${no}`);
  await admin.call("POST", `/api/admin/discount-policies/${no}/approve`, { rowVer: policy.rowVer, comment: null });
  await dialog(page, "할인 묶기").getByRole("button", { name: "묶기", exact: true }).click();
  await expect(detail.getByText(policyName)).toBeVisible();
  await expect(detail.getByText("1,000,000원").first()).toBeVisible();
  // 근거: prm_content.py 캠페인, C34-003 1항 — 묶인 정책과 예산을 다시 읽어 확인한다.
  await page.reload();
  await expect(detail.getByText(policyName)).toBeVisible();
  await expect(detail.getByText("1,000,000원").first()).toBeVisible();
  await shot(page, "캠페인");
  await detail.getByRole("button", { name: `${policyName} 빼기` }).click();
  await dialog(page, "캠페인에서 빼기").getByRole("button", { name: "빼기", exact: true }).click();
  await expect(detail.getByText(policyName)).toHaveCount(0);
  await page.reload();
  await expect(detail.getByText(policyName)).toHaveCount(0);
  await detail.getByRole("button", { name: "확정", exact: true }).click();
  await dialog(page, "캠페인 확정").getByRole("button", { name: "확정", exact: true }).click();
  await expect(page.getByText("확정했습니다.", { exact: true })).toBeVisible();
  await detail.getByRole("button", { name: "취소", exact: true }).click();
  await dialog(page, "캠페인 취소").getByRole("textbox", { name: /^까닭/ }).fill("화면 시험");
  await dialog(page, "캠페인 취소").getByRole("button", { name: "취소하기", exact: true }).click();
  await expect(page.getByText("취소했습니다.", { exact: true })).toBeVisible();
  const campaignNo = new URL(page.url()).searchParams.get("no");
  expect(campaignNo).toBeTruthy();
  const canceled = await admin.call<{ campaign: { campaignStatusCd: string } }>("GET", `/api/admin/campaigns/${campaignNo}`);
  expect(canceled.campaign.campaignStatusCd).toBe("CANCELED");
});

test("쿠폰팩: 등록한 사람은 구성을 확인하지 못하고 다른 관리자가 확인한 뒤에만 켜진다", async ({ page, browser, baseURL, admin }) => {
  test.setTimeout(240_000);
  const name = `팩 ${code()}`;
  const no = await register(page, `팩 쿠폰 ${code()}`, code(), at(3600_000));
  await page.goto("/coupon-packs");
  await page.getByRole("button", { name: "쿠폰팩 등록" }).click();
  const d = dialog(page, "쿠폰팩 등록");
  await choose(d.getByRole("combobox"), "GRADE_MONTHLY");
  await d.getByRole("textbox", { name: /^관리 이름/ }).fill(name);
  await d.getByRole("textbox", { name: /^고객 표시 이름/ }).fill("Monthly");
  await d.getByRole("button", { name: "등록", exact: true }).click();
  const detail = page.getByRole("region", { name: "쿠폰팩 상세" });
  await expect(detail.getByRole("heading", { level: 2, name: new RegExp(name) })).toBeVisible();
  const url = new URL(page.url());
  const packNo = url.searchParams.get("no");
  expect(packNo).toBeTruthy();
  const readPack = () => admin.call<{ pack: { useYn: string }; items: { discountPolicyNo: string; verifiedAt: string | null }[] }>("GET", `/api/admin/coupon-packs/${packNo}`);
  await detail.getByRole("button", { name: "구성 더하기" }).click();
  const i = dialog(page, "구성 더하기");
  const n = new Date(Date.now() + 9 * 3600_000), first = new Date(Date.UTC(n.getUTCFullYear(), n.getUTCMonth() + 1, 1)).toISOString().slice(0, 10);
  await i.getByRole("textbox", { name: /정책 번호/ }).fill(no);
  await i.getByLabel(/^적용 시작/).fill(first);
  await i.getByRole("button", { name: "더하기", exact: true }).click();
  await expect(detail.getByText("확인 전")).toBeVisible();
  await expect(detail.getByText(/다른 관리자가 확인해야 합니다/)).toBeVisible();
  // 확인 전에는 켜지지 않는다 (서버 판단)
  await detail.getByRole("button", { name: "사용 시작", exact: true }).click();
  await dialog(page, "사용 시작").getByRole("button", { name: "사용 시작", exact: true }).click();
  await expect(dialog(page, "사용 시작").getByRole("alert")).toContainText("확인한 구성이 하나 이상");
  await page.keyboard.press("Escape");

  const other = await browser.newContext({ storageState: MD_STATE, baseURL });
  const md = await other.newPage();
  await md.goto(url.pathname + url.search);
  await md.getByRole("button", { name: /확인$/ }).click();
  await dialog(md, "구성 확인").getByRole("button", { name: "확인함" }).click();
  await expect(md.getByText("구성을 확인했습니다.")).toBeVisible();
  await other.close();

  await page.reload();
  await detail.getByRole("button", { name: "사용 시작", exact: true }).click();
  await dialog(page, "사용 시작").getByRole("button", { name: "사용 시작", exact: true }).click();
  await expect(page.getByText("쓰기 시작했습니다.")).toBeVisible();
  // 근거: prm_content.py PM-11 B(쿠폰팩 구성), C34-003 1항; 별도 관리자 확인 규칙은 근거 없음(31번 확인 요청) — 확인 후 사용 시작한 값은 재조회에도 남는다.
  const started = await readPack();
  expect(started.pack.useYn).toBe("Y");
  expect(started.items).toHaveLength(1);
  expect(started.items[0].discountPolicyNo).toBe(no);
  expect(started.items[0].verifiedAt).toEqual(expect.any(String));
  await page.reload();
  await expect(detail.getByRole("button", { name: "사용 중지", exact: true })).toBeVisible();
  await shot(page, "쿠폰팩");
  await detail.getByRole("button", { name: "사용 중지", exact: true }).click();
  await choose(dialog(page, "사용 중지").getByRole("combobox"), "OPERATION_ENDED");
  await dialog(page, "사용 중지").getByRole("button", { name: "중지", exact: true }).click();
  await expect(page.getByText("사용을 중지했습니다.", { exact: false })).toBeVisible();
  expect((await readPack()).pack.useYn).toBe("N");
});
