import { type Locator, type Page } from "@playwright/test";
import { browserNo, pickStyle } from "../../lib/admin";
import { dialog, expect, mdAdmin, pickOption, test, choose } from "../../lib/adminFixtures";

// 관리자 07·08 상품 등록·심사 (IM-593~IM-618): 목록, 스타일 등록 → 컬러·SKU → 기본 정보 편집 → 승인 전 삭제, 판매 중지 → 재개,
// 상품명 수정 요청 → 철회, 사진 올리기 → 삭제, 심사 결정(요청자 ≠ 승인자라 요청은 MD 세션 API, 결정은 화면의 최고 관리자).
// 판매 중 스타일은 테스트·브라우저마다 다른 스타일을 쓴다 (pickStyle).

const ok = async (page: Page, title: string | RegExp, okText: string) => {
  const d = dialog(page, title);
  await d.getByRole("button", { name: okText, exact: true }).click();
  await expect(d).toBeHidden();
};
// 1×1 PNG (서버가 픽셀을 읽으므로 실제 그림 파일)
const PNG = Buffer.from("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNkYPhfDwAChwGA60e6kgAAAABJRU5ErkJggg==", "base64");

/** 27SS 카디건 하나를 새로 등록하고 품번을 돌려준다. 상세 화면에 머문다 */
async function register(page: Page, name: string): Promise<string> {
  await page.goto("/products/styles");
  await page.getByRole("button", { name: "스타일 등록" }).click();
  const c = dialog(page, "스타일 등록 (품번 발급)");
  await pickOption(c.getByRole("combobox", { name: "브랜드" }), /MONOWAVE/);
  await pickOption(c.getByRole("combobox", { name: "시즌" }), /27SS/);
  await c.getByRole("textbox", { name: "상품명" }).fill(name);
  await pickOption(c.getByRole("combobox", { name: "대분류" }), /상의/);
  await pickOption(c.getByRole("combobox", { name: "중분류" }), /니트/);
  await pickOption(c.getByRole("combobox", { name: /^소분류/ }), /카디건/);
  await choose(c.getByRole("combobox", { name: "대상 성별" }), { index: 1 });
  await ok(page, "스타일 등록 (품번 발급)", "품번 발급·등록");
  await expect(page).toHaveURL(/\/products\/styles\/\d+$/);
  const styleNo = (await page.getByRole("heading", { level: 1 }).textContent())?.match(/[A-Z0-9]{11}/)?.[0];
  expect(styleNo).toBeTruthy();
  return styleNo!;
}
/** 승인 전 스타일을 화면에서 삭제 */
async function removeStyle(page: Page, styleNo: string) {
  await page.getByRole("region", { name: "판매 상태" }).getByRole("button", { name: "삭제" }).click();
  const del = dialog(page, "스타일 삭제");
  await expect(del.getByRole("button", { name: "삭제", exact: true })).toBeDisabled();
  await del.getByRole("textbox", { name: "품번 확인" }).fill(styleNo);
  await ok(page, "스타일 삭제", "삭제");
  await expect(page.getByText(`${styleNo}을(를) 삭제했습니다`)).toBeVisible();
}

test("상품 목록: 조건 검색 → 상세", async ({ page }) => {
  await page.goto("/products/styles");
  const f = page.getByRole("form", { name: "스타일 검색" });
  await pickOption(f.getByRole("combobox", { name: "판매 상태" }), /판매 중/);
  await f.getByRole("button", { name: "검색" }).click();
  await expect(page).toHaveURL(/saleStatus=ON_SALE/);
  await page.getByRole("region", { name: "스타일 목록 결과" }).locator("tbody a").first().click();
  await expect(page.getByRole("heading", { level: 2, name: "심사", exact: true })).toBeVisible();
  await expect(page.getByRole("heading", { level: 2, name: /^컬러 \d+개/ })).toBeVisible();
});

// 근거: prd_content.py PC-8 A·PC-22 A — 생성·편집 결과를 재조회하고 승인 전 시험 상품을 삭제한다.
test("스타일 등록(품번 발급) → 컬러·SKU 추가 → 기본 정보 편집 → 승인 전 삭제", async ({ page, browserName }) => {
  const styleNo = await register(page, `E2E Test Cardigan ${browserName}`);
  const styleUrl = page.url();
  try {

    // 컬러 추가: 표준 컬러 첫 선택지
    await page.getByRole("button", { name: "컬러 추가" }).click();
    const col = dialog(page, "컬러 추가");
    await choose(col.getByRole("combobox", { name: "표준 컬러" }), { index: 1 });
    await ok(page, "컬러 추가", "저장");
    await expect(page.getByRole("heading", { level: 2, name: /^컬러 1개/ })).toBeVisible();

    // SKU 추가: 사이즈 첫 선택지
    await page.getByRole("button", { name: "SKU 추가" }).click();
    const sku = dialog(page, /^SKU 추가/);
    await choose(sku.getByRole("combobox", { name: /^사이즈/ }), { index: 1 });
    await ok(page, /^SKU 추가/, "저장");
    await expect(page.getByRole("heading", { level: 2, name: /SKU 1개/ })).toBeVisible();

    // 기본 정보 편집 (승인 전이라 상품명도 바로 바뀜)
    await page.getByRole("region", { name: "기본 정보·판매 기간" }).getByRole("button", { name: "편집" }).click();
    const b = dialog(page, "기본 정보·판매 기간");
    await b.getByRole("textbox", { name: "상품명" }).fill(`E2E Test Cardigan ${browserName} v2`);
    await ok(page, "기본 정보·판매 기간", "저장");
    await expect(page.getByRole("heading", { level: 1 })).toContainText("v2");

    // 근거: prd_content.py 상품 기본 정보, C34-003 1항 — 생성한 컬러·SKU와 편집한 상품명은 재조회에도 남는다.
    await page.reload();
    await expect(page.getByRole("heading", { level: 1 })).toContainText(`E2E Test Cardigan ${browserName} v2`);
    await expect(page.getByRole("heading", { level: 2, name: /^컬러 1개/ })).toBeVisible();
    await expect(page.getByRole("heading", { level: 2, name: /SKU 1개/ })).toBeVisible();
    // 승인 전 삭제: 품번을 따라 써야 실행
  } finally {
    await page.goto(styleUrl);
    await removeStyle(page, styleNo);
  }
});

test("글 칸의 상한 글자 수가 실제로 저장된다: 상품명 67, 사이즈 안내 167, 디자이너 노트·스타일링 팁 667 (STB-46)", async ({ page, admin, browserName }) => {
  /** 상한보다 하나 모자라게 채우고 두 글자를 더 친다: 마지막 글자는 들어가지 않아야 한다 */
  const fillUp = async (box: Locator, max: number, head = "") => {
    const want = head + "가".repeat(max - 1 - head.length) + "나";
    await box.fill(want.slice(0, -1));
    await box.press("End");
    await box.pressSequentially("나다");
    await expect(box).toHaveValue(want);
    return want;
  };
  const styleNo = await register(page, `E2E 상한 ${browserName}`);
  const id = page.url().split("/").pop();
  await page.getByRole("region", { name: "기본 정보·판매 기간" }).getByRole("button", { name: "편집" }).click();
  const nm = await fillUp(dialog(page, "기본 정보·판매 기간").getByRole("textbox", { name: "상품명" }), 67, `E2E ${browserName} `);
  await ok(page, "기본 정보·판매 기간", "저장");

  await page.getByRole("button", { name: "컬러 추가" }).click();
  await choose(dialog(page, "컬러 추가").getByRole("combobox", { name: "표준 컬러" }), { index: 1 });
  await ok(page, "컬러 추가", "저장");
  await page.getByRole("button", { name: "SKU 추가" }).click();
  const sku = dialog(page, /^SKU 추가/);
  await choose(sku.getByRole("combobox", { name: /^사이즈/ }), { index: 1 });
  const size = await fillUp(sku.getByRole("textbox", { name: "사이즈 안내 문구" }), 167);
  await ok(page, /^SKU 추가/, "저장");

  await page.getByRole("region", { name: "상세 콘텐츠" }).getByRole("button", { name: "편집" }).click();
  const c = dialog(page, "상세 콘텐츠");
  const note = await fillUp(c.getByRole("textbox", { name: "디자이너 노트" }), 667);
  const tip = await fillUp(c.getByRole("textbox", { name: "스타일링 팁" }), 667);
  await ok(page, "상세 콘텐츠", "저장");

  // 화면이 아니라 서버가 다시 읽어 준 값과 비교
  const d = await admin.call<{ style: { STYLE_NM: string }; content: Record<string, string>; colors: { SKUS: { SIZE_NOTICE_CN: string }[] }[] }>("GET", `/api/admin/styles/${id}`);
  expect([d.style.STYLE_NM, d.colors[0].SKUS[0].SIZE_NOTICE_CN, d.content.DESIGNER_NOTE_CN, d.content.STYLING_TIP_CN]).toEqual([nm, size, note, tip]);
  await page.reload();
  await removeStyle(page, styleNo);
});

test("판매 중지 → 판매 재개", async ({ page, admin, browserName }) => {
  const s = await pickStyle(admin, 0 * 3 + browserNo(browserName));
  await page.goto(`/products/styles/${s.STYLE_ID}`);
  const sec = page.getByRole("region", { name: "판매 상태" });
  await sec.getByRole("button", { name: "판매 상태 바꾸기" }).click();
  const d = dialog(page, "스타일 판매 상태 바꾸기");
  await pickOption(d.getByRole("combobox", { name: "바꿀 상태" }), /판매 중지/);
  await choose(d.getByRole("combobox", { name: "사유" }), { index: 1 });
  await d.getByRole("textbox", { name: /상세 사유/ }).fill("화면 테스트 판매 중지");
  await ok(page, "스타일 판매 상태 바꾸기", "판매 중지");
  await expect(sec.locator("dd").first()).toHaveText("판매 중지");
  await sec.getByRole("button", { name: "판매 상태 바꾸기" }).click();
  await pickOption(d.getByRole("combobox", { name: "바꿀 상태" }), /판매 재개/);
  await ok(page, "스타일 판매 상태 바꾸기", "판매 재개");
  await expect(sec.locator("dd").first()).toHaveText("판매 중");
});

test("승인된 스타일의 상품명 수정 요청 → 수정안 철회", async ({ page, admin, browserName }) => {
  const s = await pickStyle(admin, 1 * 3 + browserNo(browserName));
  await page.goto(`/products/styles/${s.STYLE_ID}`);
  await page.getByRole("region", { name: "기본 정보·판매 기간" }).getByRole("button", { name: "편집" }).click();
  const b = dialog(page, "기본 정보·판매 기간");
  await b.getByRole("textbox", { name: "상품명 (바꾸면 수정 심사)" }).fill(`${s.STYLE_NM} E2E`);
  await ok(page, "기본 정보·판매 기간", "저장");
  await expect(page.getByRole("status")).toContainText("수정 심사로 보냈습니다");
  const flow = page.getByRole("region", { name: "심사" });
  await expect(flow.getByText("수정 심사 진행 중")).toBeVisible();
  await expect(flow.getByText("수정 심사를 요청한 사람은 승인할 수 없습니다")).toBeVisible();
  await flow.getByRole("button", { name: "수정안 철회" }).click();
  await ok(page, /수정안 철회/, "철회");
  await expect(flow.getByText("수정 심사 진행 중")).toBeHidden();
  await expect(page.getByRole("heading", { level: 1 })).not.toContainText("E2E");
});

test("사진 올리기 → 검수 대기 → 삭제", async ({ page, admin, browserName }) => {
  const s = await pickStyle(admin, 2 * 3 + browserNo(browserName));
  await page.goto(`/products/styles/${s.STYLE_ID}`);
  await page.getByRole("button", { name: "올리기", exact: true }).click();
  const u = dialog(page, "이미지·영상 올리기");
  const title = `E2E 사진 ${browserName} ${Date.now()}`;
  await u.locator('input[type="file"]').setInputFiles({ name: "e2e.png", mimeType: "image/png", buffer: PNG });
  await u.getByRole("textbox", { name: "관리 제목 (필수)" }).fill(title);
  await ok(page, "이미지·영상 올리기", "올리기");
  const item = page.locator("li").filter({ hasText: title });
  await expect(item).toBeVisible();
  await expect(item).toContainText("검수 대기");
  await expect(item.getByRole("button", { name: "통과할 것으로 고르기" })).toHaveCount(0);   // 올린 사람은 통과시킬 수 없음
  await item.getByRole("button", { name: "삭제" }).click();
  await ok(page, "미디어 삭제", "삭제");
  await expect(item).toHaveCount(0);
});

// 심사 결정은 데모 사례를 브라우저마다 하나씩 (요청은 김하늘이 해 둔 것): chromium 심사 승인, firefox 다시 요청 → 반려, webkit 수정안 승인.
// 소비된 자료는 자료 실패로 드러내며 심사 실행으로 집계하지 않는다.
// 근거: prd_content.py 최초 판매 등록 검수·수정 검수 — 요청자와 다른 검수자가 심사한다.
test("심사 결정: 승인·반려·수정안 승인 (요청자 ≠ 승인자)", async ({ page, admin, browserName }) => {
  const find = async (no: string) => (await admin.call<{ items: { STYLE_ID: number; ROW_VER: number; REGISTRATION_STATUS_CD: string }[] }>(
    "GET", `/api/admin/styles?keyword=${no}`)).items[0];
  const flow = page.getByRole("region", { name: "심사" });
  if (browserName === "chromium") {
    const s = await find("MW27SSKN002");
    expect(s?.REGISTRATION_STATUS_CD, "자료의 잘못: MW27SSKN002에 REVIEW_REQUESTED 전용 자료 필요").toBe("REVIEW_REQUESTED");
    await page.goto(`/products/styles/${s.STYLE_ID}`);
    await flow.getByRole("button", { name: "승인", exact: true }).click();
    await ok(page, /승인$/, "승인");
    expect((await find("MW27SSKN002"))?.REGISTRATION_STATUS_CD).toBe("APPROVED");
    await page.reload();
    await expect(page.getByRole("heading", { level: 1 })).toContainText("승인");
  } else if (browserName === "firefox") {
    const s = await find("MW27SSKN003");
    expect(s?.REGISTRATION_STATUS_CD, "자료의 잘못: MW27SSKN003에 REJECTED 전용 자료 필요").toBe("REJECTED");
    const md = await mdAdmin();
    await md.call("POST", `/api/admin/styles/${s.STYLE_ID}/inspection-request`, { rowVer: s.ROW_VER });
    await md.close();
    await page.goto(`/products/styles/${s.STYLE_ID}`);
    await flow.getByRole("button", { name: "반려", exact: true }).click();
    const d = dialog(page, /반려$/);
    await d.getByRole("textbox", { name: "반려 사유 (필수)" }).fill("소재 혼용률 표기를 다시 확인해 주세요 (화면 테스트)");
    await ok(page, /반려$/, "반려");
    expect((await find("MW27SSKN003"))?.REGISTRATION_STATUS_CD).toBe("REJECTED");
    await page.reload();
    await expect(page.getByRole("heading", { level: 1 })).toContainText("반려");
  } else {
    const s = await find("MW26FWJK104");
    expect(s?.REGISTRATION_STATUS_CD, "자료의 잘못: MW26FWJK104에 MODIFICATION_REQUESTED 전용 자료 필요").toBe("MODIFICATION_REQUESTED");
    await page.goto(`/products/styles/${s.STYLE_ID}`);
    await flow.getByRole("button", { name: "수정안 승인" }).click();
    await ok(page, /수정안 승인/, "승인");
    await page.reload();
    await expect(flow.getByText("수정 심사 진행 중")).toBeHidden();
  }
});
