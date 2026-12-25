import { request, type Page } from "@playwright/test";
import { randomUUID } from "node:crypto";
import { browserNo, pickStyle } from "../../lib/admin";
import { BACKEND } from "../../lib/env";
import { dialog, expect, mdAdmin, pickOption, test, choose } from "../../lib/adminFixtures";

// 관리자 26 1차 마무리 (IM-901~IM-906): 회원 대신 처리, 개인정보 유출 대응, 찾은 상품 되돌리기, 창고 이동 도착 정정,
// 웹훅 검토, 파기 확인, 재출시 연결. 회원·주문·이동·웹훅은 테스트마다 새로 만든다 (IM-849 A).

const ok = async (page: Page, title: string | RegExp, okText: string) => {
  const d = dialog(page, title);
  await d.getByRole("button", { name: okText, exact: true }).click();
  await expect(d).toBeHidden();
};
const kst = (days = 0) => new Date(Date.now() + 9 * 3600_000 + days * 86400_000).toISOString().slice(0, 10);
const reason = { "X-Access-Reason": "ORDER_DELIVERY" };

async function verify(page: Page, title: string) {
  const d = dialog(page, title);
  await pickOption(d.getByRole("combobox", { name: "확인 방법" }), /다시 전화/);
  await d.getByRole("textbox", { name: /^확인 메모/ }).fill("등록 번호로 다시 전화해 확인 (화면 테스트)");
}

test("회원 대신 처리: 모든 기기 로그아웃 → 테스트 계정 지정·해제 → 탈퇴 대리 접수", async ({ page, shop }) => {
  const no = shop.member.memberNo;
  await page.goto(`/members/${no}`);
  await expect(page.getByRole("heading", { level: 1 })).toContainText(no);
  // 새 회원은 광고 수신 동의가 없어 [광고 수신 대리 거부]가 보이지 않음 (동의한 광고 항목이 있을 때만)
  await expect(page.getByRole("button", { name: "광고 수신 대리 거부" })).toHaveCount(0);

  await page.getByRole("button", { name: "모든 기기 로그아웃" }).click();
  await verify(page, "모든 기기 로그아웃");
  await ok(page, "모든 기기 로그아웃", "로그아웃");
  await expect(page.getByRole("status").filter({ hasText: `${no} 회원` })).toBeVisible();

  await page.getByRole("button", { name: "테스트 계정 지정" }).click();
  await dialog(page, "테스트 계정 지정").getByRole("textbox", { name: /^사유/ }).fill("내부 확인용 계정 (화면 테스트)");
  await ok(page, "테스트 계정 지정", "지정");
  await expect(page.getByRole("status").filter({ hasText: "테스트 계정으로 지정" })).toBeVisible();
  await page.getByRole("button", { name: "테스트 계정 해제" }).click();
  await dialog(page, "테스트 계정 해제").getByRole("textbox", { name: /^사유/ }).fill("확인 끝 (화면 테스트)");
  await ok(page, "테스트 계정 해제", "해제");
  await expect(page.getByRole("button", { name: "테스트 계정 지정" })).toBeVisible();

  await page.getByRole("button", { name: "탈퇴 대리 접수" }).click();
  await verify(page, "탈퇴 대리 접수");
  await pickOption(dialog(page, "탈퇴 대리 접수").getByRole("combobox", { name: /탈퇴 사유/ }), /이용 빈도/);
  await ok(page, "탈퇴 대리 접수", "탈퇴 접수");
  await expect(page.getByRole("status").filter({ hasText: "탈퇴를 접수했습니다" })).toBeVisible();
  await expect(page.getByRole("button", { name: "탈퇴 대리 접수" })).toHaveCount(0);   // 이제 탈퇴 유예
});

test("개인정보 유출 대응: 사고 등록 → 단계 기록, 대상 창의 다운로드 기록 표", async ({ page, browserName }) => {
  await page.goto("/pii-breaches");
  await page.getByRole("button", { name: "사고 등록" }).click();
  const r = dialog(page, "유출 사고 등록");
  await r.getByRole("textbox", { name: /^사고 제목/ }).fill(`화면 테스트 사고 ${browserName}`);
  await r.getByRole("radio", { name: /^유출 확정/ }).check();
  await r.getByRole("textbox", { name: /^유출 항목/ }).fill("이름, 휴대폰");
  await r.getByRole("textbox", { name: /^유출 시점/ }).fill("2026-12-19 오전");
  await r.getByRole("textbox", { name: /^유출 경위/ }).fill("화면 테스트 경위");
  await r.getByRole("textbox", { name: /^대응 조치/ }).fill("화면 테스트 조치");
  await r.getByRole("textbox", { name: /^피해 구제 절차/ }).fill("화면 테스트 구제 절차");
  await r.getByRole("textbox", { name: /^고객이 피해를 줄이는 방법/ }).fill("화면 테스트 방법");
  await r.getByRole("button", { name: "권리 안내 예시 넣기" }).click();
  await r.getByRole("textbox", { name: /^신고·상담 부서와 연락처/ }).fill("고객센터 1588-0000");
  await ok(page, "유출 사고 등록", "등록");
  await expect(page).toHaveURL(/\/pii-breaches\/PIB\d{8}-\d{2}$/);
  await expect(page.getByRole("heading", { level: 1 })).toContainText(`화면 테스트 사고 ${browserName}`);

  await page.getByRole("button", { name: "단계 기록" }).click();
  const s = dialog(page, "단계 기록");
  await pickOption(s.getByRole("combobox", { name: "단계" }), /신고/);
  await s.getByRole("textbox", { name: /^내용/ }).fill("개인정보 보호위원회 신고 접수 (화면 테스트)");
  await ok(page, "단계 기록", "기록");
  await expect(page.getByRole("cell", { name: "신고", exact: true })).toBeVisible();

  await page.getByRole("button", { name: "통지 대상 올리기" }).click();
  const t = dialog(page, "통지 대상 올리기");
  await expect(t.getByRole("columnheader", { name: "대상 수" })).toBeVisible();
  await expect(t.getByRole("button", { name: "올리기", exact: true })).toBeDisabled();   // 엑셀도 기록도 안 골랐으면 막힘
  await t.getByRole("button", { name: "취소" }).click();
});

test("개인정보 유출 대응: 의심 → 확정 → 확정 통지 → 늦은 까닭 → 추가 확인 → 추가 통지 → 종결 (가짜 발송 업체, 지어낸 회원)", async ({ page, shop, admin, browserName }) => {
  test.setTimeout(120_000);
  // 다른 최고 관리자가 보내야 한다. 시험 DB의 김하늘에게 최고 관리자 역할을 잠시 준다
  const md = (await admin.call<{ adminUserId: number; loginId: string }[]>("GET", "/api/admin/admin-users")).find((a) => a.loginId === "md.kim")!.adminUserId;
  const { roles } = await admin.call<{ roles: { adminRoleId: number; roleCd: string }[] }>("GET", "/api/admin/admin-users/options");
  const role = await admin.call<{ id: number }>("POST", `/api/admin/admin-users/${md}/roles`, { adminRoleId: roles.find((r) => r.roleCd === "SUPER_ADMIN")!.adminRoleId, reasonCd: "TEMPORARY_DUTY", reasonCn: "유출 통지 화면 테스트" });
  const second = await mdAdmin();
  try {
    // 회원 한 명의 다운로드 기록을 남겨 통지 대상으로 쓴다
    await page.goto(`/members?memberNo=${shop.member.memberNo}`);
    await page.getByRole("button", { name: "개인정보 다운로드" }).click();
    const f = dialog(page, "회원 개인정보 다운로드");
    await f.getByRole("checkbox").first().check();
    await f.getByRole("textbox", { name: /^내려받는 이유/ }).fill("유출 통지 화면 테스트용 기록");
    await f.getByLabel("파일 암호", { exact: true }).fill("E2eTest!2026");
    await f.getByLabel("파일 암호 확인").fill("E2eTest!2026");
    await f.getByRole("button", { name: "내려받기", exact: true }).click();
    await expect(page.getByText(/1건을 받았습니다/)).toBeVisible();
    await page.goto("/pii-breaches");
    await page.getByRole("button", { name: "사고 등록" }).click();
    const r = dialog(page, "유출 사고 등록");
    await r.getByRole("radio", { name: /^유출 의심/ }).check();
    await r.getByRole("textbox", { name: /^사고 제목/ }).fill(`시험 사고 (가상) ${browserName}`);
    for (const n of ["유출 항목", "유출 시점", "유출 경위", "고객이 피해를 줄이는 방법", "대응 조치", "피해 구제 절차", "신고·상담 부서"]) await r.getByRole("textbox", { name: new RegExp(`^${n}`) }).fill("시험 내용");
    await r.getByRole("button", { name: "권리 안내 예시 넣기" }).click();
    const day = kst(-6);
    await r.getByLabel(/^처음 안 때/).fill(`${day}T09:00`);
    await r.getByLabel(/^유출을 의심한 때/).fill(`${day}T14:00`);
    await ok(page, "유출 사고 등록", "등록");
    await expect(page.getByRole("heading", { level: 1 })).toContainText("유출 의심");
    const no = page.url().split("/").pop()!, dues = page.getByRole("group", { name: "통지 기한" }), due = `${kst(-3).slice(5)} 09:00`;
    await expect(dues.getByRole("row", { name: /의심 통지/ })).toContainText(due);
    await page.getByRole("button", { name: "유출로 확정" }).click();
    await dialog(page, "유출로 확정").getByRole("textbox", { name: /판단 근거/ }).fill("시험");
    await ok(page, "유출로 확정", "유출로 확정");
    const confirmed = dues.getByRole("row", { name: /확정 통지/ });
    await expect(confirmed, "확정해도 처음 안 때부터 72시간 그대로").toContainText(due);
    await expect(confirmed).toContainText("기한 지남");

    const target = async () => {
      await page.getByRole("button", { name: /^통지 대상 (다시 )?올리기$/ }).click();
      return dialog(page, "통지 대상 올리기");
    };
    const send = async () => {
      const d = await admin.call<{ pending: { noticeRequestLogId: number; targetCnt: number } }>("GET", `/api/admin/pii-breaches/${no}`);
      const sent = await second.call<{ requestedCnt: number }>("POST", `/api/admin/pii-breaches/${no}/send`, { noticeRequestLogId: d.pending.noticeRequestLogId, targetCnt: d.pending.targetCnt });
      expect(sent.requestedCnt).toBe(1);
      await page.reload();
    };
    const t = await target();
    await t.getByRole("checkbox", { name: /^다운로드 기록/ }).first().check();   // 바로 앞에서 받은 회원 한 명의 기록
    await ok(page, "통지 대상 올리기", "올리기");
    await expect(page.getByRole("button", { name: "통지 보내기" }), "올린 사람은 보낼 수 없음").toBeDisabled();
    await send();
    await expect(confirmed, "늦었어도 보내지고 늦게 했다고 남음").toContainText("늦게 함");

    await page.getByRole("button", { name: "늦은 까닭 남기기" }).click();
    const s = dialog(page, "단계 기록");
    await pickOption(s.getByRole("combobox", { name: "늦은 일" }), /^확정 통지/);
    await pickOption(s.getByRole("combobox", { name: "늦은 까닭" }), /^법에 정한 까닭이 아님/);
    await s.getByRole("textbox", { name: /^내용/ }).fill("시험");
    await ok(page, "단계 기록", "기록");
    await expect(page.getByRole("button", { name: "늦은 까닭 남기기" }), "신고할 사고인지는 사람이 정하므로 신고하지 않은 것에는 까닭을 묻지 않음").toHaveCount(0);

    await page.getByRole("button", { name: "추가로 확인함" }).click();
    await s.getByLabel("추가로 확인한 때").fill(`${kst(-1)}T10:00`);
    await s.getByRole("textbox", { name: /^확인한 내용/ }).fill("시험: 주소도 확인됨");
    await ok(page, "단계 기록", "기록");
    await expect(dues.getByRole("row", { name: /추가 통지/ })).toContainText("지금 보내야 함");
    await (await target()).getByRole("textbox", { name: /^추가로 확인된 내용/ }).fill("시험: 주소도 확인됨");
    await ok(page, "통지 대상 올리기", "올리기");
    await send();
    await expect(dues.getByRole("row", { name: /추가 통지/ }), "보낸 뒤에는 할 일에서 빠짐").toHaveCount(0);
    const sent = page.getByRole("group", { name: "보낸 통지" });
    await expect(sent.getByRole("row", { name: /확정 통지/ })).toHaveCount(1);
    await expect(sent.getByRole("row", { name: /추가 통지/ })).toHaveCount(1);
    if (process.env.SHOT_BREACH) await page.screenshot({ path: process.env.SHOT_BREACH, fullPage: true });

    await page.getByRole("button", { name: "단계 기록" }).click();
    await pickOption(s.getByRole("combobox", { name: "단계" }), /^종결/);
    await s.getByRole("textbox", { name: /^내용/ }).fill("시험 종결");
    await expect(s.getByText(/^남은 일 \d개/), "신고하지 않은 것을 알림").toBeVisible();
    await expect(s.getByRole("button", { name: "기록", exact: true })).toBeDisabled();
    await s.getByRole("checkbox", { name: /남은 일을 확인했고/ }).check();
    await ok(page, "단계 기록", "기록");
    await expect(page.getByText("종결한 사고입니다.")).toBeVisible();
  } finally {
    await second.close();
    await admin.call("POST", `/api/admin/admin-users/${md}/roles/${role.id}/revoke`, { revocationReasonCd: "DUTY_CHANGED", reasonCd: "TEMPORARY_DUTY", reasonCn: "화면 테스트 끝" });
  }
});

test("찾은 상품 되돌리기: 창고 포장 누락 미수령 1개를 재고로", async ({ page, shop, admin }) => {
  test.setTimeout(240_000);   // 출고 앞 계약 서면 교부를 기다림 (lib/admin.ts issueContract)
  const orderNo = await shop.order();
  await admin.ship(orderNo);
  await admin.deliver(orderNo);
  const req = await admin.requestIdOf(orderNo);
  const d = await admin.call<{ waybills: { SHIPMENT_WAYBILL_ID: number }[]; waybillItems: { SHIPMENT_WAYBILL_ID: number; SHIPMENT_REQUEST_ITEM_ID: number }[] }>(
    "GET", `/api/admin/shipments/${req}`, undefined, reason);
  const w = d.waybills[0].SHIPMENT_WAYBILL_ID;
  const item = d.waybillItems.find((l) => l.SHIPMENT_WAYBILL_ID === w)!.SHIPMENT_REQUEST_ITEM_ID;
  await admin.call("POST", `/api/admin/waybills/${w}/shortage-confirmation`, {
    lines: [{ shipmentRequestItemId: item, shortageQty: 1, shortageCauseCd: "WAREHOUSE_OMISSION", confirmedDamagedQty: 0, damageCauseCd: null }],
    basisDesc: "고객 전화: 상품 1개 빠짐 (화면 테스트)",
  });
  await page.goto(`/shipments/${req}`);
  await page.getByRole("button", { name: "찾은 상품 되돌리기" }).click();
  const f = dialog(page, "창고에서 찾은 상품 되돌리기");
  await f.getByRole("textbox", { name: /^찾은 내용/ }).fill("포장대 아래에서 찾음 (화면 테스트)");
  await ok(page, "창고에서 찾은 상품 되돌리기", "재고로 되돌리기");
  await expect(page.getByText("(찾아서 되돌림 1)")).toBeVisible();
  await expect(page.getByRole("button", { name: "찾은 상품 되돌리기" })).toHaveCount(0);
});

test("창고 이동 도착 정정: 양품 2 → 양품 1·불량 1", async ({ page, admin, browserName }) => {
  const st = await admin.pickStock(20 * 3 + browserNo(browserName));
  const t = await admin.call<{ inboundPlanId: number }>("POST", "/api/admin/stock-transfers", {
    skuId: st.SKU_ID, fromWarehouseId: 1, toWarehouseId: 2, plannedQty: 2, plannedDt: kst(2),
  });
  await admin.call("POST", `/api/admin/stock-transfers/${t.inboundPlanId}/dispatch`, { shippedQty: 2 });
  await admin.call("POST", `/api/admin/stock-transfers/${t.inboundPlanId}/arrivals`, { goodQty: 2, defectiveQty: 0 }, { "Idempotency-Key": randomUUID() });
  await page.goto(`/stock-transfers/${t.inboundPlanId}`);
  await page.getByRole("button", { name: "정정", exact: true }).click();
  const c = dialog(page, /^도착 원장 #\d+ 정정$/);
  await c.getByLabel("올바른 양품").fill("1");
  await c.getByLabel("올바른 불량").fill("1");
  await c.getByRole("textbox", { name: /^정정 사유/ }).fill("검수 때 불량 1장을 양품으로 잘못 셈 (화면 테스트)");
  await c.getByRole("button", { name: "정정", exact: true }).click();
  await expect(c).toBeHidden();
  await expect(page.getByRole("status").filter({ hasText: "양품 1장, 불량 1장으로 정정" })).toBeVisible();
  await expect(page.getByText(/#\d+ 되돌림/).first()).toBeVisible();
});

test("웹훅 검토: 대상 불일치 웹훅을 종결", async ({ page, shop, admin, browserName }) => {
  const orderNo = await shop.order();
  const paymentNo = `${orderNo}001`;
  const pg = await request.newContext();
  const r = await pg.post(`${BACKEND}/api/pg/webhooks/TOSS_PAYMENTS`, {
    headers: { "tosspayments-webhook-transmission-id": `e2e-${randomUUID()}` },
    data: { eventType: "PAYMENT_STATUS_CHANGED", createdAt: new Date().toISOString(), data: { paymentKey: `e2e-mismatch-${browserName}-${randomUUID()}`, orderId: paymentNo, status: "DONE" } },
  });
  expect(r.ok()).toBeTruthy();
  await pg.dispose();
  await admin.runJob("PAY_WEBHOOK_PROCESS");
  // 배치 실행은 접수만 하고 돌아온다(202). 목록은 저절로 새로 읽지 않으므로 처리된 줄이 나올 때까지 다시 연다
  const row = page.locator("main tbody tr").filter({ hasText: paymentNo });
  await expect(async () => {
    await page.goto("/payment-webhooks");
    await expect(row).toContainText("운영 검토 필요", { timeout: 2_000 });
  }).toPass({ timeout: 30_000 });
  await expect(row).toContainText("대상 불일치");
  await row.getByRole("button", { name: "종결" }).click();
  await dialog(page, /^웹훅 #\d+ 종결$/).getByRole("textbox", { name: /^메모/ }).fill("결제 상태가 이미 맞음 (화면 테스트)");
  await ok(page, /^웹훅 #\d+ 종결$/, "종결");
  await expect(page.getByRole("status").filter({ hasText: "무시로 종결" })).toBeVisible();
  await expect(row).toHaveCount(0);
});

test("파기 결과 확인: 요약 보기 → 확인 완료", async ({ page }) => {
  await page.goto("/pii-access-logs/purge-review");
  await expect(page.getByRole("navigation", { name: "개인정보 접속 기록 점검" }).getByRole("link", { name: "파기 확인" })).toBeVisible();
  await expect(page.getByRole("heading", { name: /^파기 작업 \d+개$/ })).toBeVisible();
  await page.getByRole("button", { name: "파기 확인 완료" }).click();
  await dialog(page, "파기 결과 확인 완료").getByRole("textbox", { name: /^확인·조치 내용/ }).fill("실행 기록 확인, 조치 없음 (화면 테스트)");
  await ok(page, "파기 결과 확인 완료", "확인 완료");
  await expect(page.getByRole("status").filter({ hasText: "파기 결과 확인을 남겼습니다" })).toBeVisible();
});

test("재출시 연결: 새 스타일을 판매 중 상품에 잇기 → 세대 표 → 끊기 → 삭제", async ({ page, admin, browserName }) => {
  const original = await pickStyle(admin, 10 * 3 + browserNo(browserName));
  await page.goto("/products/styles");
  await page.getByRole("button", { name: "스타일 등록" }).click();
  const c = dialog(page, "스타일 등록 (품번 발급)");
  await pickOption(c.getByRole("combobox", { name: "브랜드" }), /MONOWAVE/);
  await pickOption(c.getByRole("combobox", { name: "시즌" }), /27SS/);
  await c.getByRole("textbox", { name: "재출시라면 맨 처음 상품 품번 (선택)" }).fill(original.STYLE_NO);
  await c.getByRole("textbox", { name: "상품명" }).fill(`E2E Rerelease ${browserName}`);
  await pickOption(c.getByRole("combobox", { name: "대분류" }), /상의/);
  await pickOption(c.getByRole("combobox", { name: "중분류" }), /니트/);
  await pickOption(c.getByRole("combobox", { name: /^소분류/ }), /카디건/);
  await choose(c.getByRole("combobox", { name: "대상 성별" }), { index: 1 });
  await ok(page, "스타일 등록 (품번 발급)", "품번 발급·등록");
  await expect(page).toHaveURL(/\/products\/styles\/\d+$/);
  const styleNo = (await page.getByRole("heading", { level: 1 }).textContent())?.match(/[A-Z0-9]{11}/)?.[0];
  await expect(page.getByRole("link", { name: original.STYLE_NO }).first()).toBeVisible();
  await expect(page.getByRole("heading", { level: 2, name: /^재출시 세대/ })).toBeVisible();

  await page.getByRole("button", { name: "연결 바꾸기" }).click();
  const o = dialog(page, "재출시 연결");
  await o.getByRole("textbox", { name: /^맨 처음 상품 품번/ }).fill("");
  await ok(page, "재출시 연결", "연결 끊기");
  await expect(page.getByRole("heading", { level: 2, name: /^재출시 세대/ })).toHaveCount(0);

  await page.getByRole("region", { name: "판매 상태" }).getByRole("button", { name: "삭제" }).click();
  await dialog(page, "스타일 삭제").getByRole("textbox", { name: "품번 확인" }).fill(styleNo!);
  await ok(page, "스타일 삭제", "삭제");
});
