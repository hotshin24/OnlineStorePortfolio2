import { choose, dialog, expect, assertDisplayActors, test } from "../../lib/adminFixtures";
import { CUSTOMER, SECOND_STATE } from "../../lib/env";
import { H } from "../../lib/member";
import type { Page } from "@playwright/test";

// 매거진 화면을 실제 서버에 이은 시험 (22번, 서버 18번 ContentService). 콘텐츠 서버가 있는 판에서 돈다.
// 임시저장 → 모자란 칸 → 검수 → 다른 사람의 승인 → 고객에게 보임 → 고친 것은 새지 않음 → 긴급 숨김.
const press = (page: Page, name: string) => page.getByRole("button", { name, exact: true }).click();
const shot = (page: Page, name: string) => page.screenshot({ path: test.info().outputPath(`shot-${name}.png`), fullPage: true });
async function handle(page: Page, action: string, fill?: (d: ReturnType<typeof dialog>) => Promise<void>) {
  await press(page, action);
  const d = dialog(page, action);
  if (fill) await fill(d);
  await d.getByRole("button", { name: action, exact: true }).click();
  await expect(d).toHaveCount(0);
}

// 근거: dsp_content.py PM-78 A·PM-85 A — 승인한 사진 덩이가 고객 이야기에서 공개되고 실제 이미지 바이트로 열린다.
test("매거진: 임시저장은 새지 않고, 다른 사람이 승인해야 보이며, 점과 상품이 고객 응답에 그대로 간다", async ({ page, browser, shop, admin, baseURL }) => {
  test.setTimeout(240_000);
  const c = shop.customer, title = `E2E ${Math.random().toString(36).slice(2, 8)}`, next = `${title} v2`;
  await assertDisplayActors(admin, ["PRM_DISPLAY_CONTENT"]);
  const { styleNo } = (await (await c.get("/api/products?size=1", { headers: H })).json()).items[0];
  const other = await browser.newContext({ storageState: SECOND_STATE, baseURL });
  const md = await other.newPage();
  await md.goto("/contents/new");
  const jpg = { name: "a.jpg", mimeType: "image/jpeg", buffer: await md.screenshot({ type: "jpeg" }) };
  await md.getByRole("textbox", { name: /^제목/ }).fill(title);
  await press(md, "임시저장");
  await expect(md).toHaveURL(/\/contents\/\d+\/edit$/);   // 빈 칸이 있어도 저장된다
  const id = md.url().split("/").at(-2)!;
  const no = (await admin.call<{ contentNo: string }>("GET", `/api/admin/display-contents/${id}`)).contentNo;
  const seen = async (name = title) => {
    const one = await c.get(`/api/stories/${no}`, { headers: H }), list = await c.get("/api/stories?size=12", { headers: H });
    expect(list.ok()).toBe(true);
    return [one.status(), (await list.text()).includes(name)];
  };
  expect(await seen()).toEqual([404, false]);

  await md.getByLabel("목록 사진", { exact: true }).setInputFiles(jpg);
  await expect(md.getByRole("img", { name: "목록 사진 이미지" })).toBeVisible();
  await md.getByRole("textbox", { name: /^목록 사진 설명/ }).fill("겨울 코트를 입은 모델");
  await md.getByLabel("시작", { exact: true }).fill(new Date(Date.now() + 8 * 3600_000).toISOString().slice(0, 16));
  await press(md, "글 더하기");
  await md.getByRole("listitem", { name: "덩이 1 글" }).getByRole("textbox", { name: /^글/ }).fill("<b>태그는 글자로</b>");
  await press(md, "사진 더하기");
  const photo = md.getByRole("listitem", { name: "덩이 2 사진" });
  await photo.getByLabel("덩이 2 사진 올리기", { exact: true }).setInputFiles(jpg);
  await photo.getByRole("textbox", { name: /^사진 설명/ }).fill("거리의 모델");
  await photo.getByRole("textbox", { name: /사진 속 상품/ }).fill(styleNo);
  await photo.getByRole("button", { name: "상품 찾기" }).click();
  await photo.getByRole("button", { name: new RegExp(`^${styleNo} .* 넣기$`) }).first().click();
  await photo.getByRole("textbox", { name: / 왼쪽 %$/ }).fill("25.5");
  await photo.getByRole("textbox", { name: / 위 %$/ }).fill("40");
  await shot(md, "쓰기");
  await press(md, "저장하고 닫기");
  await expect(md).toHaveURL(/\/contents\/\d+$/);
  await handle(md, "검수 요청");
  // 근거: dsp_content.py PM-78 A — 작성자는 승인할 수 없다. C34-024 p2 사진·접근 트리의 비활성 단추로 확인한다.
  await expect(md.getByRole("button", { name: "승인", exact: true })).toBeDisabled();
  expect(await seen()).toEqual([404, false]);

  await page.goto(`/contents/${id}`);
  await handle(page, "승인");
  expect(await seen()).toEqual([200, true]);
  const story = await (await c.get(`/api/stories/${no}`, { headers: H })).json();
  const tag = story.blocks.find((b: { kind: string }) => b.kind === "IMAGE").images[0].tags[0];
  expect([tag.x, tag.y]).toEqual([25.5, 40]);
  expect(JSON.stringify(story.products)).toContain(styleNo);
  const reader = await browser.newContext({ baseURL: CUSTOMER });
  try {
    const customerPage = await reader.newPage();
    await customerPage.goto(`/stories/${no}`);
    await expect(customerPage.getByRole("heading", { level: 1 })).toHaveText(title);
    const image = customerPage.getByRole("img", { name: "거리의 모델", exact: true });
    await image.scrollIntoViewIfNeeded();
    await expect(image).toBeVisible();
    await expect.poll(() => image.evaluate((img: HTMLImageElement) => img.complete && img.naturalWidth > 0)).toBe(true);
    const src = await image.getAttribute("src");
    expect(src).toBeTruthy();
    const bytes = await customerPage.request.get(new URL(src!, customerPage.url()).href);
    expect(bytes.ok()).toBe(true);
    expect(bytes.headers()["content-type"]).toMatch(/^image\//);
    expect((await bytes.body()).length).toBeGreaterThan(0);
    await customerPage.reload();
    await expect.poll(() => image.evaluate((img: HTMLImageElement) => img.complete && img.naturalWidth > 0)).toBe(true);
  } finally { await reader.close(); }
  await shot(page, "상세");

  // 보이는 글을 고치면 다시 승인하기 전까지 고객은 앞의 글을 본다
  await md.goto(`/contents/${id}/edit`);
  await md.getByRole("textbox", { name: /^제목/ }).fill(next);
  await press(md, "저장하고 닫기");
  expect(await (await c.get(`/api/stories/${no}`, { headers: H })).text()).not.toContain(next);
  await handle(md, "검수 요청");
  await page.reload();
  await handle(page, "승인", async (d) => choose(d.getByRole("combobox"), "WORDING_CHANGE"));
  expect(await seen(next)).toEqual([200, true]);
  await handle(page, "긴급 숨김", async (d) => d.getByRole("textbox").fill("화면 시험"));
  expect(await seen(next)).toEqual([404, false]);
  await other.close();
});

test("매거진: 자기가 쓴 글은 최고 관리자도 승인할 수 없다", async ({ admin }) => {
  const d = await admin.call<{ contentId: number; rowVersion: number }>("POST", "/api/admin/display-contents", { type: "MAGAZINE", title: "내가 쓴 글", sponsored: false, blocks: [] });
  await expect(admin.call("POST", `/api/admin/display-contents/${d.contentId}/approve`, { rowVersion: d.rowVersion })).rejects.toThrow(/: 4\d\d/);
});
