import { Admin } from "../../lib/admin";
import { SECOND_STATE } from "../../lib/env";
import { expect, test } from "../../lib/fixtures";
import { H } from "../../lib/member";

// 기획전과 공지 (29번, IM-1564~1566 A): 실제 서버와 DB. 쓴 관리자와 승인한 관리자가 다르다.
// 돌리기: npx playwright test tests/customer/display.spec.ts (이 파일을 고르면 화면이 켜진다)
test.skip(process.env.NEXT_PUBLIC_EXHIBITIONS !== "on", "기획전 스위치가 꺼져 있음");
test.describe.configure({ timeout: 180_000 });

type D = { rowVersion: number; exhibitionId: number; exhibitionNo: string; noticeId: number };
const kst = (min: number) => new Date(Date.now() + 9 * 3600_000 + min * 60_000).toISOString().slice(0, 19);
/** 저장 → 검수 요청 → 다른 관리자가 승인 */
async function publish(path: string, body: object) {
  const writer = await Admin.open(), approver = await Admin.open(SECOND_STATE);
  const made = await writer.call<D>("POST", path, body);
  const url = `${path}/${made.exhibitionId ?? made.noticeId}`;
  const act = async (a: Admin, what: string, extra: object = {}) => a.call<D>("POST", `${url}/${what}`, { ...extra, rowVersion: (await a.call<D>("GET", url)).rowVersion });
  return { made, writer, approver, act, close: () => Promise.all([writer.close(), approver.close()]) };
}

test("기획전: 승인 전에는 404, 승인하면 상품과 함께 보이고, 긴급 숨김이면 바로 사라진다", async ({ page }) => {
  const [p] = (await (await page.request.get("/api/products?size=1", { headers: H })).json()).items;
  const name = `Winter edit ${Date.now()}`;
  const x = await publish("/api/admin/exhibitions", {
    type: "COLLECTION", campaignId: null, name, displayName: name, summary: "Warm layers", benefitNotice: null, maxDiscountRt: null, pcImage: null, mobileImage: null,
    startAt: kst(-5), endAt: null, channels: null, detailPage: true, detailPriority: 1,
    sections: [{ name: "All", description: null, pcImage: null, mobileImage: null, alt: null, defaultSort: "RECOMMEND", startAt: null, endAt: null, channels: null, use: true, items: [{ styleId: p.styleId, styleColorId: null, pin: null, pinStartAt: null, pinEndAt: null, endAt: null, note: null }] }],
  });
  const url = `/exhibition/${x.made.exhibitionNo}`;
  const gone = async () => {
    await page.goto(url);
    const h1 = page.getByRole("main").getByRole("heading", { level: 1 }); // 쪽이 다 그려진 뒤에 센다 (불러오는 중에 세면 둘 다 0)
    await expect(h1).toBeVisible();
    return (await h1.textContent()) === "Page not found" ? 1 : 0;
  };
  expect(await gone()).toBe(1);
  await x.act(x.writer, "request-review");
  expect(await gone()).toBe(1);
  await expect(x.act(x.writer, "approve", { publishReason: null, publishDetail: null })).rejects.toThrow(/DISPLAY_SAME_ADMIN/);
  await x.act(x.approver, "approve", { publishReason: null, publishDetail: null });
  await expect.poll(gone, { timeout: 60_000, intervals: [2_000] }).toBe(0); // 고객 앱이 초 단위로 저장해 둔다
  await expect(page.getByRole("heading", { level: 1 })).toHaveText(name);
  await expect(page.getByRole("main").getByRole("article")).toHaveCount(1);
  // 목록도 고객 앱이 초 단위로 저장해 둔다: 앞에서 연 사람이 있으면 첫 방문은 예전 목록이고, 그때 새로 읽는다
  const listed = async () => {
    await page.goto("/exhibition");
    await expect(page.getByRole("main").getByRole("heading", { level: 1 })).toBeVisible();
    return page.getByRole("link", { name }).count();
  };
  await expect.poll(listed, { timeout: 60_000, intervals: [2_000] }).toBe(1);
  await x.act(x.writer, "emergency-hide", { reason: "연동 시험" });
  await expect.poll(gone, { timeout: 60_000, intervals: [2_000] }).toBe(1);
  await expect.poll(listed, { timeout: 60_000, intervals: [2_000] }).toBe(0);
  await x.close();
});

test("공지: 승인하면 보이고 태그는 글자 그대로", async ({ page }) => {
  const title = `Holiday notice ${Date.now()}`;
  const x = await publish("/api/admin/notices", { type: "GENERAL", title, body: "Line one\n<b>two</b>", topFixed: false, startAt: kst(-5), endAt: null, incidentNo: null });
  await page.goto("/notices");
  await expect(page.getByRole("link", { name: title })).toHaveCount(0);
  await x.act(x.writer, "request-review");
  await x.act(x.approver, "approve", { publishReason: null, publishDetail: null });
  await expect.poll(async () => (await page.goto("/notices"), page.getByRole("link", { name: title }).count()), { timeout: 60_000, intervals: [2_000] }).toBe(1);
  await page.getByRole("link", { name: title }).click();
  await expect(page.getByText("<b>two</b>")).toBeVisible();
  await x.close();
});

test("유출 공지: 등록되지 않은 사고 번호로는 올릴 수 없다", async ({ page }) => {
  const writer = await Admin.open();
  await expect(writer.call("POST", "/api/admin/notices", { type: "PII_BREACH", title: "Not real", body: "x", topFixed: true, startAt: kst(-5), endAt: kst(60 * 24 * 31), incidentNo: "PIB20991231-99" })).rejects.toThrow(/40[049]/);
  await page.goto("/");
  await expect(page.getByRole("region", { name: "Important notice" })).toHaveCount(0);
  await writer.close();
});
