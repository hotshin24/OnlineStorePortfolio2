import { seedAccessReason } from "./accessReason.mjs";
import { request, test as base, expect } from "@playwright/test";
import { Admin, orderSkuCandidates } from "./admin";
import { ADMIN_STATE, BACKEND, CUSTOMER, MD_STATE, SECOND_STATE } from "./env";
import { fakePostcode } from "./fixtures";
import { newMember, placeOrder, type Member } from "./member";

// 관리자 화면 공통 고정 장치 (2단계, IM-846 A): 전역 준비가 저장한 최고 관리자 세션(2차 인증 다시 보내기 60초 간격, SY-17 A)과
// 열람 사유(탭 저장소 adminAccessReason, 화면에서 고르는 것은 주문 목록 테스트에서 따로), 가짜 우편번호 스크립트(IM-844 A).
// shop: 테스트마다 새 회원을 만들어 주문하고(IM-849 A), admin: 관리자 API로 앞 단계를 만든다.
type Shop = { member: Member; order: (pay?: boolean, qty?: number) => Promise<string>; customer: import("@playwright/test").APIRequestContext };

export const test = base.extend<{ shop: Shop; admin: Admin; withReason: boolean }>({
  withReason: [true, { option: true }],
  storageState: async ({}, use) => use(ADMIN_STATE),
  page: async ({ page, withReason }, use) => {
    await fakePostcode(page);
    if (withReason) {
      const response = await page.request.get(`${BACKEND}/api/admin/me`);
      if (!response.ok()) throw new Error(`열람 사유 관리자 확인 실패: ${response.status()}`);
      const { adminUserId } = await response.json();
      await seedAccessReason(page, adminUserId, "ORDER_DELIVERY");
    }
    await use(page);
  },
  // 주문은 이천 출고 센터 재고가 넉넉한 SKU로 (같은 SKU만 사면 이천 재고가 떨어져 보관 센터에서 잡혀 "재고 입고 대기"가 되고 작업 지시가 막힘)
  shop: async ({ admin }, use) => {
    const customer = await request.newContext({ baseURL: CUSTOMER });
    const member = await newMember(customer);
    const skus = await orderSkuCandidates(admin);
    const order = async (pay = true, qty = 1) => {
      let last: unknown;
      for (const id of skus.splice(0, 5)) {
        try { return await placeOrder(customer, member, id, pay, qty); } catch (e) { last = e; }   // 고객 화면에 안 보이는 상품이면 다음 후보
      }
      throw last ?? new Error("살 수 있는 SKU 없음");
    };
    await use({ member, customer, order });
    await customer.dispose();
  },
  admin: async ({}, use) => {
    const a = await Admin.open();
    await use(a);
    await a.close();
  },
});

export { expect };

/** 창(role=dialog) 안에서 */
export const dialog = (page: import("@playwright/test").Page, name: string | RegExp) => page.getByRole("dialog", { name });

/** 관리자 드롭다운(components/ui/Select, 관리자 31 IM-948 B)에서 고름: 값 글자·{ index }·보이는 글자(정규식).
 * 선택지는 고를 값 API를 읽은 뒤 생기므로 맞는 줄이 생길 때까지 기다린 뒤 열고 누름. */
export async function choose(box: import("@playwright/test").Locator, what: string | RegExp | { index: number }): Promise<void> {
  const page = box.page();
  const listId = await box.getAttribute("aria-controls");
  if (!listId) throw new Error("드롭다운이 아님");
  const items = page.locator(`[id="${listId}"] > li`);
  const target =
    typeof what === "string" ? items.and(page.locator(`[data-value="${what}"]`))
    : what instanceof RegExp ? items.filter({ hasText: what })
    : items.nth(what.index);
  for (let i = 0; i < 50 && (await target.count()) === 0; i++) await page.waitForTimeout(200);
  if ((await target.count()) === 0) throw new Error(`선택지 없음 ${String(typeof what === "object" && !(what instanceof RegExp) ? what.index : what)}`);
  await box.click();
  await target.first().click();
}

/** 보이는 글자가 맞는 첫 선택지를 고름 */
export async function pickOption(box: import("@playwright/test").Locator, text: RegExp): Promise<void> {
  await choose(box, text);
}

/** 지금 고른 것과 다른 첫 선택지 (빈 선택지 제외) */
export async function pickOther(box: import("@playwright/test").Locator): Promise<void> {
  const listId = await box.getAttribute("aria-controls");
  const other = box.page().locator(`[id="${listId}"] > li[aria-selected="false"]:not([data-value=""])`).first();
  const value = await other.getAttribute("data-value");
  if (value === null) throw new Error("다른 선택지 없음");
  await choose(box, value);
}

/** 두 번째 관리자 (김하늘, MD) API: 요청자 ≠ 승인자인 처리의 요청 쪽 */
export const mdAdmin = async (): Promise<Admin> => Admin.open(MD_STATE);
/** 두 번째 최고 관리자 (한지원) API. 시험 안에서 다른 관리자의 역할을 바꾸지 않는다: 역할을 거두면 서버가 그 계정의 세션을 끝내(IM-208 A) 같은 세션을 쓰는 다른 시험이 401이 된다 */
export const secondAdmin = async (): Promise<Admin> => Admin.open(SECOND_STATE);

type Limit = { limitRt: number | null; endAt: string | null; effectiveRt: number };
/** 상품의 할인 한도를 rt%까지 올려 둔다 (이미 그만큼이면 그대로). 김하늘이 요청하고 이정민이 승인해, 최고 관리자는 특별 할인을 승인할 수 있다 (STB-123) */
export async function raiseLimit(styleId: number, rt: number): Promise<void> {
  const md = await mdAdmin(), plan = await secondAdmin();
  const now = await md.call<Limit>("GET", `/api/admin/styles/${styleId}/discount-limit`);
  if (now.effectiveRt < rt) {
    const c = await md.call<{ id: number }>("POST", `/api/admin/styles/${styleId}/discount-limit`,
      { limitRt: rt, endAt: null, reasonCd: "SEASON_OFF", reasonCn: "화면 시험", seenLimitRt: now.limitRt, seenEndAt: now.endAt });
    await plan.call("POST", `/api/admin/discount-limit-changes/${c.id}/approve`, { comment: null });
  }
  await md.close();
  await plan.close();
}
/** 할인 한도를 승인하는 쪽 (한지원). 두 번째 최고 관리자와 같은 세션을 쓴다: 한 사람이 두 번 로그인하지 않게 */
export const planAdmin = secondAdmin;

/** 작성과 승인은 서로 다른 최고 관리자 세션을 사용한다. */
export async function assertDisplayActors(admin: Admin, _menus: string[]): Promise<void> {
  const writer = await secondAdmin();
  try {
    const a = await admin.call<{ adminUserId: number; superAdmin: boolean }>("GET", "/api/admin/me");
    const b = await writer.call<{ adminUserId: number; superAdmin: boolean }>("GET", "/api/admin/me");
    expect(a.superAdmin && b.superAdmin).toBe(true);
    expect(a.adminUserId).not.toBe(b.adminUserId);
  } finally { await writer.close(); }
}

/** 문의 조회·상품평 승인 권한이 없는 기획 관리자. 전역 준비와 재사용 때 /me로 검증한다. */
export const unprivilegedAdmin = (): Promise<Admin> => Admin.as("plan.lee");
/** 이천 물류 담당 */
export const logisticsAdmin = (): Promise<Admin> => Admin.as("wh.ich");
/** 고객 응대 역할을 겸하는 MD (순수 MD 권한 거부 검사용으로 쓰지 않는다). */
export const customerServiceAdmin = (): Promise<Admin> => Admin.as("md.kim");
