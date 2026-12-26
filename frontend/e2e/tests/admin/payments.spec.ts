import { dialog, expect, test } from "../../lib/adminFixtures";
import { cancelOrder } from "../../lib/member";

// 관리자 03 결제·환불·예외 처리 (IM-560~IM-565, IM-574, IM-575): 결제·환불 목록·상세·가림 해제, 예외 처리함의 처리 창.

test("결제 목록 → 상세: 주문번호로 찾고, 같은 주문의 결제 시도·가림 해제", async ({ page, shop }) => {
  const no = await shop.order();
  await page.goto("/payments");
  await expect(page.getByRole("navigation", { name: "결제 메뉴" }).getByRole("link", { name: "결제", exact: true })).toBeVisible();
  await page.getByRole("textbox", { name: "주문번호" }).fill(no);
  await page.getByRole("button", { name: "검색" }).click();
  const row = page.getByRole("row", { name: new RegExp(`${no}001`) });
  await expect(row).toContainText("결제 완료");
  await row.getByRole("link", { name: `${no}001` }).click();
  await expect(page.getByRole("heading", { level: 1 })).toContainText(`${no}001`);
  await expect(page.getByRole("navigation", { name: "결제 메뉴" })).toHaveCount(0);   // 상세에는 탭 없음 (IM-575 A)
  await expect(page.getByRole("region", { name: "예외 수동 처리" })).toContainText("해당 없음");
  await page.getByRole("button", { name: "가림 해제" }).click();
  const d = dialog(page, "개인정보 가림 해제");
  for (const c of await d.getByRole("checkbox").all()) await c.check();
  await d.getByRole("button", { name: "가림 해제" }).click();
  await expect(page.getByText("휴대폰 결제 번호:")).toBeVisible();
});

test("환불 요청: 고객이 출고 전 취소하면 목록에 생기고 상세에 결제 취소 행", async ({ page, shop }) => {
  const no = await shop.order();
  const headers = { "X-Sales-Channel": "PC", Authorization: `Bearer ${shop.member.token}` };
  const read = async () => {
    const response = await shop.customer.get(`/api/members/orders/${no}`, { headers });
    expect(response.ok()).toBe(true);
    return response.json() as Promise<{ paymentAmt: number; refunds: { refundAmt: number }[] }>;
  };
  const paid = (await read()).paymentAmt;
  expect(paid).toBeGreaterThan(0);
  await cancelOrder(shop.customer, shop.member, no);
  // 근거: ord_content.py OC-370 A, pay_content.py 환불 — 출고 전 전량 취소는 실결제액 전액의 환불 요청을 남긴다.
  await expect.poll(async () => (await read()).refunds.reduce((n, x) => n + x.refundAmt, 0)).toBe(paid);
  await page.goto("/refund-requests");
  await page.getByRole("textbox", { name: "주문번호" }).fill(no);
  await page.getByRole("button", { name: "검색" }).click();
  const row = page.getByRole("row", { name: new RegExp(no) });
  await expect(row).toBeVisible();
  // 검색 뒤 목록이 다시 그려지는 중에 누르면 WebKit에서 이동이 빠질 수 있어 상세 주소가 될 때까지 다시 누름
  await expect(async () => {
    await row.getByRole("link", { name: /^#\d+$/ }).click();
    await expect(page).toHaveURL(/\/refund-requests\/\d+/, { timeout: 2000 });
  }).toPass({ timeout: 15_000 });
  await expect(page.getByRole("heading", { level: 2, name: "결제 취소 행" })).toBeVisible();
  await page.reload();
  await expect(page.getByRole("heading", { level: 2, name: "결제 취소 행" })).toBeVisible();
  await expect(page.getByRole("region", { name: "요청·근거" })).toContainText(`CANCEL:`);   // 고객 취소 키 CANCEL:{주문 ID}:{결제 ID}
});

// 예외 처리함: 데모 데이터의 예외 행 3건(결과 불명 결제, 결과 불명 취소, 재시도 한도 넘은 실패 취소)을 브라우저마다 하나씩 처리한다.
// (가짜 PG의 응답 없음·실패는 백엔드 안에서만 준비할 수 있어 화면 테스트가 새로 만들 수 없음, IM-564 A 데모 사례)
// 근거: pay_content.py 3-7 A·PYC-48 A·PYC-169 A·PYC-171 A — 결과 불명은 PG 확인, 실패 취소만 재전송한다.
test("예외 처리함: 브라우저마다 데모 예외 하나를 처리 창으로 끝냄", async ({ page, browserName, admin }) => {
  type PaymentException = { PAYMENT_NO: string; PAYMENT_STATUS_CD: string; MANUAL_CHECK_REASON_CD: string; MANUAL_CHECK_RESOLVED_AT: string | null; PG_RESULT_CODE_RAW_VAL: string | null };
  const readPayments = async (includeResolved = false) => (await admin.call<{ payments: PaymentException[] }>("GET", `/api/admin/payment-exceptions?includeResolved=${includeResolved}`)).payments;
  let processedPaymentNo: string | undefined;
  await page.goto("/payment-exceptions");
  await expect(page.getByRole("navigation", { name: "결제 메뉴" }).getByRole("link", { name: /예외 처리함/ })).toBeVisible();
  // 표가 채워진 뒤(행 또는 "없습니다" 줄) 센다: 읽기 전에 세면 0이라 "이미 처리됨"으로 조용히 건너뜀 (CI 50836622500 WebKit)
  await expect(page.getByRole("region", { name: "취소 행" }).locator("tbody tr").first()).toBeVisible();
  const memo = "화면 테스트 처리";
  if (browserName === "chromium") {
    // 근거: pay_content.py 대기-27 A·PYC-48 A — 사유가 같아도 결과 확정 행은 닫을 수 있으므로 상태·결제번호로 고른다.
    const candidates = (await readPayments()).filter(p => p.MANUAL_CHECK_REASON_CD === "INQUIRY_LIMIT_EXCEEDED");
    await test.info().attach("결제 예외 후보 상태", { body: JSON.stringify(candidates.map(p => ({
      paymentNo: p.PAYMENT_NO, status: p.PAYMENT_STATUS_CD, resolvedAt: p.MANUAL_CHECK_RESOLVED_AT, pgCode: p.PG_RESULT_CODE_RAW_VAL,
    })), null, 2), contentType: "application/json" });
    const target = candidates.find(p => p.PAYMENT_STATUS_CD === "UNKNOWN" && !p.MANUAL_CHECK_RESOLVED_AT && p.PG_RESULT_CODE_RAW_VAL !== "CANCELED_NO_BALANCE");
    expect(target, "자료의 잘못: PG 조회만 가능한 미처리 결과 불명 결제 필요. 후보 상태 첨부 확인").toBeDefined();
    processedPaymentNo = target!.PAYMENT_NO;
    const row = page.getByRole("region", { name: "결제 행" }).getByRole("row").filter({
      has: page.getByRole("link", { name: processedPaymentNo, exact: true }),
    });
    await expect(row).toHaveCount(1);
    // 결과를 모르는 결제는 PG 조회로만 정해진다 (STB-105). 다시 켠 가짜 PG는 앞 거래를 잊어 "거래 없음" → 실패로 확정
    await expect(row.getByRole("button", { name: "예외 완료" })).toHaveCount(0);
    await row.getByRole("button", { name: "PG에 다시 조회" }).click();
    const d = dialog(page, "PG에 다시 조회");
    await d.getByRole("textbox", { name: "메모 (선택)" }).fill(memo);
    await d.getByRole("button", { name: "조회", exact: true }).click();
    await expect(d).toBeHidden();
  } else if (browserName === "firefox") {
    const row = page.getByRole("region", { name: "취소 행" }).getByRole("row").filter({ has: page.getByRole("button", { name: "완료 확정" }) }).first();   // 완료 확정 단추는 결과 불명 취소에만 있다
    expect(await row.count(), "자료의 잘못: 데모 결과 불명 취소가 이미 처리됨 (재시도) — 전용 미처리 데모 필요").toBeGreaterThan(0);
    // 다시 켠 가짜 PG에는 이 취소가 없다. 완료 확정은 거절되고 실패 확정만 된다 (STB-105)
    await row.getByRole("button", { name: "완료 확정" }).click();
    const no = dialog(page, "취소 완료 확정");
    await no.getByRole("textbox", { name: /처리 사유·메모/ }).fill(memo);
    await no.getByRole("button", { name: "완료로 확정" }).click();
    await expect(no.getByRole("alert")).toBeVisible();
    await no.getByRole("button", { name: "취소", exact: true }).click();
    await row.getByRole("button", { name: "실패 확정" }).click();
    const d = dialog(page, "취소 실패 확정");
    await d.getByRole("textbox", { name: /처리 사유·메모/ }).fill(memo);
    await d.getByRole("button", { name: "실패로 확정" }).click();
    await expect(d).toBeHidden();
  } else {
    const row = page.getByRole("region", { name: "취소 행" }).getByRole("row").filter({ has: page.getByRole("button", { name: "재전송" }) }).first();
    expect(await row.count(), "자료의 잘못: 데모 실패 취소가 이미 처리됨 (재시도) — 전용 미처리 데모 필요").toBeGreaterThan(0);
    await row.getByRole("button", { name: "재전송" }).click();
    const d = dialog(page, "취소 재전송");
    await d.getByRole("textbox", { name: /처리 사유·메모/ }).fill(memo);
    await d.getByRole("button", { name: "재전송", exact: true }).click();
    await expect(d).toBeHidden();
  }
  await page.getByRole("checkbox", { name: "처리 완료 포함" }).check();
  if (processedPaymentNo) {
    const paymentNo = processedPaymentNo;
    // 근거: pay_content.py PYC-48 A·대기-27 A — PG 조회로 결과가 정해지면 같은 결제의 완료 일시가 저장된다.
    await expect.poll(async () => {
      const saved = (await readPayments(true)).find(p => p.PAYMENT_NO === paymentNo);
      return !!saved?.MANUAL_CHECK_RESOLVED_AT && ["APPROVED", "FAILED", "EXPIRED"].includes(saved.PAYMENT_STATUS_CD);
    }).toBe(true);
    await page.reload();
    await page.getByRole("checkbox", { name: "처리 완료 포함" }).check();
    const savedRow = page.getByRole("region", { name: "결제 행" }).getByRole("row").filter({ has: page.getByRole("link", { name: paymentNo, exact: true }) });
    await expect(savedRow).toContainText(/완료 \d{4}/);
    return;
  }
  // 처리한 표 안의 "완료 일시" 칸 ("완료"만 찾으면 왼쪽 메뉴 "출고·배송 완료"에 늘 맞음)
  await expect(page.getByRole("region", { name: browserName === "chromium" ? "결제 행" : "취소 행" }).getByText(/^완료 \d{4}/).first()).toBeVisible();
});
