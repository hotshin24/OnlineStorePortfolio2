import { expect, test, choose, dialog } from "../../lib/adminFixtures";
import { MD_STATE } from "../../lib/env";
import { H } from "../../lib/member";
import type { Admin } from "../../lib/admin";
import type { APIRequestContext, Page } from "@playwright/test";

// 기획전·공지 화면을 실제 서버에 이은 시험 (22번, 서버 18번): 쓴 사람 → 다른 사람의 승인 → 고객에게 보임 → 고침 → 숨김 → 철회.
// 승인 전 내용이 고객 API와 직접 연 주소로 새지 않는지를 단계마다 본다 (1번 조건).
const at = (ms: number) => new Date(Date.now() + ms + 9 * 3600_000).toISOString().slice(0, 16);
const DAY = 86400_000;
const shot = (page: Page, name: string) => page.screenshot({ path: test.info().outputPath(`shot-${name}.png`), fullPage: true });
const press = (page: Page, name: string) => page.getByRole("button", { name, exact: true }).click();

/** 기획전·공지의 쓰기 권한은 최고 관리자뿐이라, 시험용 역할로 MD에게 한 시간 준다. 거두면 MD의 세션이 끊겨 다른 시험을 깨므로 기간으로 끝낸다 */
async function letMdWrite(admin: Admin) {
  const ids = (await admin.call<{ adminPermissionId: number; menuCd: string; permissionActionCd: string }[]>("GET", "/api/admin/admin-permissions")).filter((p) => ["PRM_EXHIBITION", "PRM_NOTICE"].includes(p.menuCd) && p.permissionActionCd !== "APPROVE").map((p) => p.adminPermissionId);
  expect(ids).toHaveLength(4);
  const reasonCd = "TEMPORARY_DUTY", cd = `E2E_${Math.random().toString(36).slice(2, 10).toUpperCase()}`;
  const { adminRoleId } = await admin.call<{ adminRoleId: number }>("POST", "/api/admin/admin-roles", { roleCd: cd, roleNm: cd, reasonCd });
  await admin.call("PUT", `/api/admin/admin-roles/${adminRoleId}/permissions`, { permissionIds: ids, reasonCd });
  const [md] = await admin.call<{ adminUserId: number }[]>("GET", "/api/admin/admin-users?q=md.kim");
  await admin.call("POST", `/api/admin/admin-users/${md.adminUserId}/roles`, { adminRoleId, validToAt: `${at(3600_000)}:00`, reasonCd });
}
/** 고객이 보는 것: 상세를 주소로 바로 연 상태 코드와, 목록 글자에 이름이 있는지 */
const seen = async (c: APIRequestContext, kind: string, key: string, name: string) => {
  const one = await c.get(`/api/${kind}/${key}`, { headers: H }), list = await c.get(`/api/${kind}`, { headers: H });
  expect(list.ok()).toBe(true);
  return [one.status(), (await list.text()).includes(name)];
};
async function handle(page: Page, action: string, fill?: (d: ReturnType<typeof dialog>) => Promise<void>, okText = action) {
  await press(page, action);
  const d = dialog(page, action);
  if (fill) await fill(d);
  await d.getByRole("button", { name: okText, exact: true }).click();
  await expect(d).toHaveCount(0);
}

test("기획전: MD가 쓰고, 다른 사람이 승인해야 고객에게 보이고, 고친 내용은 다시 승인하기 전까지 새지 않는다", async ({ page, browser, shop, admin, baseURL }) => {
  test.setTimeout(240_000);
  const c = shop.customer, name = `E2E ${Math.random().toString(36).slice(2, 8)}`, next = `${name} v2`;
  await letMdWrite(admin);
  const style = (await (await c.get("/api/products?size=1", { headers: H })).json()).items[0];
  const md = await (await browser.newContext({ storageState: MD_STATE, baseURL })).newPage();
  await md.goto("/exhibitions/new");
  await md.getByRole("textbox", { name: /^관리 이름/ }).fill(`관리 ${name}`);
  await md.getByRole("textbox", { name: /^고객에게 보일 이름/ }).fill(name);
  await md.getByLabel("시작 (필수)").fill(at(-3600_000));
  await md.getByLabel(/^종료/).fill(at(5 * DAY));
  await md.getByRole("textbox", { name: /^탭 이름/ }).fill("모두");
  await md.getByRole("textbox", { name: /넣을 상품/ }).fill(style.styleNo);
  await press(md, "상품 찾기");
  await press(md, `${style.styleNo} 모든 컬러 넣기`);
  await shot(md, "기획전-쓰기");
  await press(md, "저장");
  await expect(md).toHaveURL(/\/exhibitions\/\d+$/);
  const id = md.url().split("/").at(-1)!;
  const no = (await admin.call<{ exhibitionNo: string }>("GET", `/api/admin/exhibitions/${id}`)).exhibitionNo;
  expect(await seen(c, "exhibitions", no, name)).toEqual([404, false]);
  await handle(md, "검수 요청");
  await expect(md.getByRole("button", { name: "승인", exact: true })).toHaveCount(0);   // MD에게는 승인 권한이 없다
  expect(await seen(c, "exhibitions", no, name)).toEqual([404, false]);

  await page.goto(`/exhibitions/${id}`);
  await shot(page, "기획전-승인전");
  await handle(page, "승인");
  await expect(page.getByText("승인했습니다.")).toBeVisible();
  expect(await seen(c, "exhibitions", no, name)).toEqual([200, true]);

  // 공개 중인 것을 고치면 고객은 앞 내용을 본다
  await md.goto(`/exhibitions/${id}/edit`);
  await expect(md.getByLabel("시작 (필수)")).toBeDisabled();
  await md.getByRole("textbox", { name: /^고객에게 보일 이름/ }).fill(next);
  await press(md, "저장");
  await expect(md.getByText(/고객은 앞에 승인한 내용을 보고 있습니다.*고객에게 보일 이름/)).toBeVisible();
  expect(await seen(c, "exhibitions", no, next)).toEqual([200, false]);
  expect(await (await c.get(`/api/exhibitions/${no}`, { headers: H })).text()).not.toContain(next);
  await page.reload();
  await handle(page, "승인", async (d) => choose(d.getByRole("combobox"), "WORDING_CHANGE"));
  expect(await seen(c, "exhibitions", no, next)).toEqual([200, true]);
  await page.getByText("고객에게 보인 내용의 이력").click();
  await expect(page.getByRole("region", { name: "게시 이력" })).toContainText("문구 수정");
  await shot(page, "기획전-상세");

  await handle(page, "긴급 숨김", async (d) => d.getByRole("textbox").fill("화면 시험"));
  expect(await seen(c, "exhibitions", no, next)).toEqual([404, false]);
  await handle(page, "철회", async (d) => { await d.getByRole("textbox", { name: /^까닭/ }).fill("화면 시험"); await d.getByRole("textbox", { name: /확인을 위해/ }).fill(no); }, "되돌릴 수 없게 철회");
  await expect(page.getByRole("button", { name: "철회", exact: true })).toBeDisabled();
  await page.goto("/exhibitions");
  await expect(page.getByRole("row", { name: new RegExp(no) })).toContainText("철회");
  await shot(page, "기획전-목록");
  await md.context().close();
});

test("기획전: 최고 관리자도 자기가 쓴 것은 승인할 수 없고, 화면을 거치지 않아도 서버가 막는다", async ({ page, admin }) => {
  const e = await admin.call<{ exhibitionId: number; rowVersion: number }>("POST", "/api/admin/exhibitions", { type: "CAMPAIGN", name: "내가 쓴 것", displayName: "Mine", startAt: `${at(DAY)}:00`, detailPage: false, sections: [] });
  await page.goto(`/exhibitions/${e.exhibitionId}`);
  await press(page, "검수 요청");
  await dialog(page, "검수 요청").getByRole("button", { name: "검수 요청", exact: true }).click();
  await expect(dialog(page, "검수 요청").getByRole("alert")).toContainText("상품이 든 탭");
  const n = await admin.call<{ noticeId: number; rowVersion: number }>("POST", "/api/admin/notices", { type: "GENERAL", title: "내가 쓴 공지", body: "글", topFixed: false, startAt: `${at(DAY)}:00` });
  await page.goto(`/notices/${n.noticeId}`);
  await handle(page, "검수 요청");
  await expect(page.getByRole("button", { name: "승인", exact: true })).toBeDisabled();
  await expect(page.getByText(/^승인: 자기가 쓴/)).toBeVisible();
  const { rowVersion } = await admin.call<{ rowVersion: number }>("GET", `/api/admin/notices/${n.noticeId}`);
  await expect(admin.call("POST", `/api/admin/notices/${n.noticeId}/approve`, { rowVersion })).rejects.toThrow(/DISPLAY_SAME_ADMIN/);
});

test("공지: 반려하면 까닭이 보이고, 고쳐 승인하면 고객에게 보이고, 지금 보이지 않는 것은 주소로도 열리지 않는다", async ({ page, browser, shop, admin, baseURL }) => {
  test.setTimeout(180_000);
  const c = shop.customer, title = `공지 ${Math.random().toString(36).slice(2, 8)}`;
  await letMdWrite(admin);
  const md = await (await browser.newContext({ storageState: MD_STATE, baseURL })).newPage();
  await md.goto("/notices/new");
  await md.getByRole("textbox", { name: /^제목/ }).fill(title);
  await md.getByRole("textbox", { name: /^본문/ }).fill("첫 줄\n<b>둘째 줄</b>");
  await md.getByLabel(/^게시 시작/).fill(at(-3600_000));
  await shot(md, "공지-쓰기");
  await press(md, "저장");
  await expect(md).toHaveURL(/\/notices\/\d+$/);
  const id = md.url().split("/").at(-1)!;
  await handle(md, "검수 요청");
  await page.goto(`/notices/${id}`);
  await handle(page, "반려", async (d) => d.getByRole("textbox").fill("날짜를 넣어 주세요"));
  await md.reload();
  await expect(md.getByText("날짜를 넣어 주세요")).toBeVisible();
  expect(await seen(c, "notices", id, title)).toEqual([404, false]);
  await handle(md, "검수 요청");
  await page.reload();
  await handle(page, "승인");
  expect(await seen(c, "notices", id, title)).toEqual([200, true]);
  await shot(page, "공지-상세");
  await handle(page, "긴급 숨김", async (d) => d.getByRole("textbox").fill("화면 시험"));
  expect(await seen(c, "notices", id, title)).toEqual([404, false]);
  await page.goto("/notices");
  await expect(page.getByRole("row", { name: new RegExp(title) })).toContainText("긴급 숨김");
  await shot(page, "공지-목록");
  await md.context().close();
});

test("공지를 두 사람이 함께 고치면 뒤에 저장한 사람은 확인해야 덮어쓴다", async ({ page, admin }) => {
  const t = `둘이 고침 ${Math.random().toString(36).slice(2, 8)}`;
  const input = { type: "GENERAL", title: t, body: "처음", topFixed: false, startAt: `${at(DAY)}:00` };
  const n = await admin.call<{ noticeId: number; rowVersion: number }>("POST", "/api/admin/notices", input);
  await page.goto(`/notices/${n.noticeId}/edit`);
  await page.getByRole("textbox", { name: /^본문/ }).fill("화면에서 쓴 것");
  await admin.call("PUT", `/api/admin/notices/${n.noticeId}`, { ...input, body: "다른 사람이 먼저 쓴 것", rowVersion: n.rowVersion });
  await press(page, "저장");
  await expect(page.getByText("다른 관리자가 먼저 고쳤습니다.", { exact: false })).toBeVisible();
  const body = async () => (await admin.call<{ body: string }>("GET", `/api/admin/notices/${n.noticeId}`)).body;
  expect(await body()).toBe("다른 사람이 먼저 쓴 것");
  await expect(page.getByRole("textbox", { name: /^본문/ })).toHaveValue("화면에서 쓴 것");
  await page.getByRole("button", { name: /^확인했고/ }).click();
  await press(page, "저장");
  await expect(page).toHaveURL(/\/notices\/\d+$/);
  expect(await body()).toBe("화면에서 쓴 것");
});
