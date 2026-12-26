import { saveReturn } from "../../lib/returnDialog";
import { dialog, expect, test, choose } from "../../lib/adminFixtures";

// 관리자 02 주문 (IM-552~IM-557, AD-50·AD-51): 목록·상세·보류·배송지 변경·가림 해제·서면 다시 보내기·고객 청약철회 반품 확인, 공급 기한 목록.

test.describe("열람 사유 없이", () => {
  test.use({ withReason: false });

  test("주문 목록: 열람 사유를 골라야 불러오고, 주문번호로 찾아 상세로", async ({ page, shop }) => {
    const no = await shop.order();
    await page.goto("/orders");
    await expect(page.getByText("오른쪽 위 열람 사유를 고르면 목록을 불러옵니다.")).toBeVisible();
    await choose(page.getByRole("combobox", { name: "열람 사유 (개인정보 접속 기록용)" }), "ORDER_DELIVERY");
    await page.getByRole("textbox", { name: "주문번호" }).fill(no);
    await page.getByRole("button", { name: "검색" }).click();
    const row = page.getByRole("row", { name: new RegExp(no) });
    await expect(row).toContainText("출고 준비");
    await row.getByRole("link", { name: no }).click();
    await expect(page.getByRole("heading", { level: 1 })).toHaveText(`주문 ${no} 출고 준비`);
  });
});

// 근거: ord_content.py OC-376 A·OC-377 A·OC-239 A — 주문 보류와 해제는 출고 요청에도 함께 적용된다.
test("주문 보류 걸기 → 해제: 출고 요청도 함께 보류", async ({ page, shop, admin }) => {
  const no = await shop.order();
  await page.goto(`/orders/${no}`);
  await page.getByRole("button", { name: "보류 걸기" }).click();
  const d = dialog(page, "주문 보류 걸기");
  await choose(d.getByRole("combobox", { name: "보류 사유" }), { index: 1 });
  await d.getByRole("textbox").last().fill("화면 테스트 보류");
  await d.getByRole("button", { name: "보류 걸기" }).click();
  await expect(d).toBeHidden();
  const hold = page.getByRole("region", { name: "보류" });
  await page.reload();
  await expect(page.getByRole("button", { name: "보류 해제" })).toBeVisible();
  const read = () => admin.call<{ order: { HOLD_YN: string }; shipmentRequests: { ACTIVE_HOLD_CNT: number }[] }>("GET", `/api/admin/orders/${no}`, undefined, admin.reason);
  const held = await read();
  expect(held.order.HOLD_YN).toBe("Y");
  expect(held.shipmentRequests.length).toBeGreaterThan(0);
  for (const request of held.shipmentRequests) expect(request.ACTIVE_HOLD_CNT).toBe(1);
  await expect(page.getByRole("region", { name: "출고" }).getByRole("row").nth(1)).toContainText(/1$/);
  await page.getByRole("button", { name: "보류 해제" }).click();
  const r = dialog(page, "주문 보류 해제");
  await choose(r.getByRole("combobox", { name: "해제 사유" }), { index: 1 });
  await r.getByRole("button", { name: "보류 해제" }).click();
  await expect(r).toBeHidden();
  await expect(page.getByRole("button", { name: "보류 걸기" })).toBeVisible();
  await expect(hold).toBeVisible();
  await page.reload();
  await expect(page.getByRole("button", { name: "보류 걸기" })).toBeVisible();
  const released = await read();
  expect(released.order.HOLD_YN).toBe("N");
  expect(released.shipmentRequests.length).toBe(held.shipmentRequests.length);
  for (const request of released.shipmentRequests) expect(request.ACTIVE_HOLD_CNT).toBe(0);
});

test("배송지 변경: 우편번호 찾기로 바꾸고, 바뀐 주소가 보임", async ({ page, shop }) => {
  const no = await shop.order();
  await page.goto(`/orders/${no}`);
  await page.getByRole("button", { name: "배송지 변경" }).click();
  const d = dialog(page, "배송지 변경");
  await d.getByRole("textbox", { name: "수령인", exact: true }).fill("변경수령");
  await d.getByRole("textbox", { name: "수령인 휴대폰" }).fill("01098765432");
  await d.getByRole("button", { name: /우편번호/ }).click();
  await page.getByRole("button", { name: "테스트 주소 고르기" }).click();
  await d.getByRole("textbox", { name: "상세 주소" }).fill("7층 701호");
  await d.getByRole("button", { name: "변경", exact: true }).click();
  await expect(d).toBeHidden();
  await expect(page.getByRole("region", { name: "주문자·배송지" })).toContainText("서울 강남구 테헤란로 152");
});

test("개인정보 가림 해제: 고른 항목만 원문, 계약 서면 다시 보내기", async ({ page, shop }) => {
  const no = await shop.order();
  await page.goto(`/orders/${no}`);
  const box = page.getByRole("region", { name: "주문자·배송지" });
  await expect(box).not.toContainText("01012345678");
  await page.getByRole("button", { name: "가림 해제" }).click();
  const d = dialog(page, "개인정보 가림 해제");
  for (const c of await d.getByRole("checkbox").all()) await c.check();
  await d.getByRole("button", { name: "가림 해제" }).click();
  await expect(box).toContainText("010-1234-5678");
  await expect(page.getByText("가림 해제한 값은 이 화면에만 보이고, 다시 열면 가려집니다.")).toBeVisible();

  await page.getByRole("button", { name: "계약 서면 다시 보내기" }).click();
  const r = dialog(page, "계약 서면 다시 보내기");
  await r.getByRole("button", { name: "보내기" }).click();
  await expect(r.getByText("발송을 요청했습니다.")).toBeVisible();
});

test("고객 청약철회 반품 확인: 배송 완료 상품을 반품, 환불 요청이 생김", async ({ page, shop, admin }) => {
  test.setTimeout(240_000);
  const no = await shop.order();
  await admin.ship(no);
  await admin.deliver(no);
  // 화면의 접수 일시는 분 단위라, 배송 완료와 같은 분이면 "배송 완료 일시 ≤ 접수 일시"(OC-372 A)를 못 맞춤: 다음 분까지 기다림
  await new Promise((r) => setTimeout(r, (61 - new Date().getSeconds()) * 1000));
  await page.goto(`/orders/${no}`);
  await expect(page.getByRole("heading", { level: 1 })).toContainText("배송 완료");
  await page.getByRole("region", { name: "주문 상품" }).getByRole("button", { name: "반품 확인" }).click();
  const d = dialog(page, "고객 청약철회 반품 확인");
  await d.getByLabel("고객센터 접수 일시").fill(new Date(Date.now() + 9 * 3600_000).toISOString().slice(0, 16));
  await expect(d.getByLabel(/^반품 수량/)).toHaveValue("");   // 미리 채우지 않음
  await d.getByLabel(/^반품 수량/).fill("1");
  await d.getByLabel(/^그중 정상/).fill("1");
  await d.getByLabel(/^근거/).fill("화면 시험 문의 1");
  await d.getByRole("button", { name: "다음" }).click();
  await saveReturn(d);
  await expect(dialog(page, "반품 확인 저장됨")).toBeVisible();
  await dialog(page, "반품 확인 저장됨").getByRole("button", { name: "닫기" }).last().click();
  await expect(page.getByRole("region", { name: "결제·환불" })).toContainText(/고객 취소·청약철회|청약철회/);
});

test("공급 기한 탭: 요약 3칸과 막힌 이유 거르기", async ({ page }) => {
  const response = page.waitForResponse(r => new URL(r.url()).pathname === "/api/admin/orders/supply-deadlines" && r.request().method() === "GET");
  await page.goto("/orders/supply-deadlines");
  await expect(page.getByRole("region", { name: "공급 기한 요약" })).toContainText("기한 지남");
  const api = await response;
  expect(api.ok()).toBe(true);
  const data = await api.json() as { overdueCnt: number; dueTodayCnt: number; upcomingCnt: number };
  // 근거: C34-003 4항 — 공급 기한 요약 세 칸은 같은 API의 기한별 건수와 일치한다.
  const summary = page.getByRole("region", { name: "공급 기한 요약" });
  for (const [label, value] of [["기한 지남", data.overdueCnt], ["오늘 기한", data.dueTodayCnt], ["다음 영업일 (재고 입고 대기)", data.upcomingCnt]] as const)
    await expect(summary.getByRole("listitem").filter({ hasText: label }).locator("strong")).toHaveText(value.toLocaleString("ko-KR"));
  const filters = page.getByRole("group", { name: "막힌 이유로 거르기" });
  await expect(filters.getByRole("button", { name: /^전체/ })).toHaveAttribute("aria-pressed", "true");
  // 건수가 있는 막힌 이유 하나로 거름 (건수 0인 이유는 막혀 있음)
  const some = filters.getByRole("button").filter({ hasNotText: /^전체/ }).and(page.locator(":enabled")).first();
  if (await some.count()) {
    await some.click();
    await expect(page).toHaveURL(/reason=/);
    await expect(some).toHaveAttribute("aria-pressed", "true");
  }
});

test("재판매 의심만 조건: 주소에 남고 목록을 다시 읽음", async ({ page }) => {
  await page.goto("/orders");
  await page.getByRole("checkbox", { name: "재판매 의심만" }).check();
  await page.getByRole("button", { name: "검색" }).click();
  await expect(page).toHaveURL(/resaleOnly=true/);
  await expect(page.getByRole("checkbox", { name: "재판매 의심만" })).toBeChecked();
});

