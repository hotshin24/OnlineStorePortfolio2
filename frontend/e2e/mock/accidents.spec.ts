import { evidencePdf } from "../evidence";
import AxeBuilder from "@axe-core/playwright";
import { expect, test, type Page } from "@playwright/test";
import { ADMIN, adminSession, json } from "./lib";

// 배송 사고 화면 (13번). 가짜 응답이라 여기서 통과해도 실제 연동이 된 것이 아니다. 권한·잠금·기한·한도 계산은 백엔드(16번) 시험의 몫이다.
const READ = ["DLV_SHIPMENT:READ"], WRITE = [...READ, "DLV_SHIPMENT:WRITE"];
const row = { ACCIDENT_ID: 5, WAYBILL_ID: 41, TRACKING_NO: "600000000041", WAREHOUSE_ID: 1, ACCIDENT_TYPE_CD: "DAMAGE", ACCIDENT_STATUS_CD: "COURIER_ACCEPTED", COURIER_CASE_NO: "CJ-77", RESPONSIBLE_ADMIN_NM: "김물류",
  NEXT_FOLLOWUP_AT: "2026-12-26T10:00:00", NEXT_DEADLINE_CD: "NOTICE", NEXT_DEADLINE_DT: "2026-12-27", DAYS_LEFT: 2, COMPENSATION_CLAIM_AMT: null, COMPENSATION_RECEIVED_AMT: 0, ROW_VER: 3 };
const accident = { accidentId: 5, waybillId: 41, accidentTypeCd: "DAMAGE", accidentStatusCd: "COURIER_ACCEPTED", statusChangedAt: "2026-12-24T10:00:00", detectionMethodCd: "CUSTOMER_REPORT", detectedAt: "2026-12-20T09:00:00", rowVer: 3,
  accidentCn: "상자 모서리가 찢어짐", courierCaseNo: "CJ-77", responsibleAdminUserId: 7, responsibleAdminNm: "김물류", nextFollowupAt: "2026-12-22T10:00:30", courierNoticeDeadlineDt: "2027-01-02", courierNotifiedAt: "2026-12-21T09:00:00",
  deadlineBaseDt: "2026-12-19", liabilityExpiryDt: "2027-12-19" };
const line = (id: number, o = {}) => ({ requestItemId: id, targetTypeCd: "ORDER_ITEM", orderNo: "20261216-2KHP88", itemNm: "울 코트", colorNm: "블랙", sizeNm: "M", qty: 1, lostQty: 0, damagedQty: 1, ...o });
const box = { waybillId: 41, trackingNo: "600000000041", statusCd: "DELIVERED", warehouseId: 1, deliveredAt: "2026-12-19T14:00:00", declaredValueAmt: 80000 };
const base = {
  accident, box, lines: [line(8), line(9, { itemNm: "니트", damagedQty: 0 }), line(10, { itemNm: null, colorNm: null, sizeNm: null, targetTypeCd: "ORDER_FREEBIE", damagedQty: 0 })], pastAccidents: [] as object[],
  history: [{ BEFORE_STATUS_CD: "COURIER_NOTIFIED", AFTER_STATUS_CD: "COURIER_ACCEPTED", CHANGED_AT: "2026-12-24T10:00:00", CREATED_BY_TYPE_CD: "ADMIN", CREATED_BY_ADMIN_NM: "김물류" }],
  remainingLimitAmt: 80000, closeReasons: ["NO_LOSS", "DUPLICATE_CASE"],
  actions: { EDIT: null, CHANGE_TYPE: null, LINK_ITEMS: null, NOTIFY: "앞 단계를 먼저 해 주세요.", ACCEPTED: "앞 단계를 먼저 해 주세요.", CLAIM: null, PROOF: null, SUPPLEMENT_REQUEST: "낸 서류가 없습니다.", SUPPLEMENT_SUBMIT: "답할 보완 요청이 없습니다.", CLOSE: null },
};
type Sent = { method: string; path: string; body: Record<string, unknown> };

async function setup(page: Page, perms = WRITE, detail: () => object = () => base, reply?: (n: number) => [unknown, number]) {
  const sent: Sent[] = [], reads: URL[] = [];
  await adminSession(page, perms);
  await page.route(/\/api\/admin\/accidents\//, async (r) => {
    const q = r.request(), url = new URL(q.url());
    if (q.method() !== "GET") {
      sent.push({ method: q.method(), path: url.pathname.replace("/api/admin/accidents", ""), body: q.postDataJSON() });
      const [b, s] = reply?.(sent.length) ?? [{ accidentId: 5, statusCd: "COMPENSATION_CLAIMED", rowVersion: 4 }, 200];
      return json(r, b, s);
    }
    reads.push(url);
    if (url.pathname.endsWith("/admins")) return json(r, [{ ADMIN_USER_ID: 7, ADMIN_NM: "김물류" }, { ADMIN_USER_ID: 8, ADMIN_NM: "이창고" }]);
    if (/\/(shipment|pickup)$/.test(url.pathname)) return json(r, { page: 1, size: 50, totalCnt: 2, items: [row, { ...row, ACCIDENT_ID: 6, TRACKING_NO: "600000000042", ACCIDENT_TYPE_CD: "DELAY", NEXT_DEADLINE_CD: null, NEXT_DEADLINE_DT: null, DAYS_LEFT: null, RESPONSIBLE_ADMIN_NM: null }] });
    return json(r, detail());
  });
  return { sent, reads };
}
const lists = (reads: URL[]) => reads.filter((u) => /\/(shipment|pickup)$/.test(u.pathname));
const open = (page: Page) => page.goto(`${ADMIN}/delivery-accidents/shipment/5`);
const btn = (page: Page, name: string) => page.getByRole("button", { name, exact: true });
const dialog = (page: Page) => page.getByRole("dialog");
const choose = async (page: Page, name: string, text: string) => {
  await page.getByRole("combobox", { name }).click();
  await page.getByRole("option", { name: text, exact: true }).click();
};

test("목록: 출고 메뉴의 탭이고, 기한이 가까운 순으로 끝나지 않은 것만 묻는다", async ({ page }) => {
  const { reads } = await setup(page);
  await page.goto(`${ADMIN}/delivery-accidents`);
  await expect(page.getByRole("navigation", { name: "배송 화면" }).getByRole("link", { name: "배송 사고" })).toHaveAttribute("aria-current", "page");
  const first = page.getByRole("row", { name: /600000000041/ });
  await expect(first).toContainText("통지 2026-12-27");
  await expect(first).toContainText("2일 남음");
  await expect(first.getByRole("cell").nth(6)).toHaveText("-");   // 청구하지 않음
  await expect(first.getByRole("cell").nth(8)).toHaveText("0원");  // 0원과 구분
  await expect(page.getByRole("row", { name: /600000000042/ })).toContainText("기한 없음");
  await expect(page.getByRole("row", { name: /600000000042/ })).toContainText("담당 없음");
  const u = lists(reads)[0];
  expect(u.pathname).toMatch(/\/shipment$/);
  expect(Object.fromEntries(u.searchParams)).toEqual({ openOnly: "true", sort: "DUE" });
});

test("목록: 회수와 조건을 고르면 서버 조건으로 바꿔 보낸다", async ({ page }) => {
  const { reads } = await setup(page);
  await page.goto(`${ADMIN}/delivery-accidents`);
  await choose(page, "구분", "회수 박스");
  await choose(page, "상태", "배상 청구");
  await choose(page, "담당", "이창고");
  await page.getByRole("checkbox", { name: "통지 기한 3일 안" }).check();
  await btn(page, "검색").click();
  await expect.poll(() => lists(reads).at(-1)!.pathname).toMatch(/\/pickup$/);
  expect(Object.fromEntries(lists(reads).at(-1)!.searchParams)).toEqual({ status: "COMPENSATION_CLAIMED", responsibleAdminId: "8", noticeDueDays: "3", sort: "DUE" });
  await expect(page.getByRole("link", { name: "600000000041" })).toHaveAttribute("href", "/delivery-accidents/pickup/5");
  await page.reload();
  await expect(page.getByRole("combobox", { name: "구분" })).toContainText("회수 박스");
});

test("목록: 읽지 못하면 없다고 하지 않고 오류로 알린다", async ({ page }) => {
  await adminSession(page, READ);
  await page.goto(`${ADMIN}/delivery-accidents`);
  await expect(page.getByRole("alert")).toContainText("가짜 응답 없음");
  await expect(page.getByText("조건에 맞는 사고가 없습니다.")).toHaveCount(0);
});

test("상세: 막힌 단추에는 서버가 준 까닭이 붙고, 결정을 받기 전에는 고치기·이의·받은 금액 단추가 없다", async ({ page }) => {
  await setup(page);
  await open(page);
  await expect(page.getByRole("heading", { level: 1 })).toContainText("훼손");
  await expect(page.getByRole("listitem").filter({ hasText: "3. 접수 확인" })).toHaveAttribute("aria-current", "step");
  await expect(btn(page, "택배사 통지")).toHaveCount(0);   // 지난 단계
  await expect(btn(page, "보완 제출")).toBeDisabled();
  await expect(btn(page, "보완 제출")).toHaveAccessibleDescription(/답할 보완 요청이 없습니다/);
  await expect(btn(page, "배상 청구")).toBeEnabled();
  await expect(page.getByText("아직 택배사의 결정이 없습니다.")).toBeVisible();
  await expect(page.getByRole("button", { name: /결정 고치기|이의|받은 금액/ })).toHaveCount(0);
  await expect(page.getByText("가정입니다")).toBeVisible();
  await expect(page.getByRole("cell", { name: "사은품" })).toBeVisible();
});

test("상세: 아직 오지 않은 단계는 꺼진 채 까닭을 보인다", async ({ page }) => {
  await setup(page, WRITE, () => ({ ...base, accident: { ...accident, accidentStatusCd: "RECEIVED" }, actions: { ...base.actions, NOTIFY: null, CLAIM: "앞 단계를 먼저 해 주세요." } }));
  await open(page);
  await expect(btn(page, "택배사 통지")).toBeEnabled();
  await expect(btn(page, "배상 청구")).toBeDisabled();
  await expect(btn(page, "배상 청구")).toHaveAccessibleDescription(/앞 단계를 먼저 해 주세요/);
});

test("상세: 조회 권한만 있으면 처리 단추가 없다", async ({ page }) => {
  await setup(page, READ);
  await open(page);
  await expect(page.getByText("보기만 합니다")).toBeVisible();
  for (const n of ["배상 청구", "끝내기", "담당·일정 고치기", "상품 잇기", "서류 제출"]) await expect(btn(page, n)).toHaveCount(0);
});

for (const [status, code, text] of [[404, "ACCIDENT_NOT_FOUND", "사고를 찾을 수 없습니다."], [403, "ADMIN_SCOPE_DENIED", "담당 창고의 사고가 아닙니다."]] as const)
  test(`상세: ${status}는 까닭을 알린다`, async ({ page }) => {
    await adminSession(page, READ);
    await page.route("**/api/admin/accidents/shipment/5", (r) => json(r, { code, detail: "x" }, status));
    await open(page);
    await expect(page.getByRole("alert")).toHaveText(text);
  });

test("청구: 한도를 넘으면 막고, 두 번 눌러도 한 번만 보낸다", async ({ page }) => {
  const { sent } = await setup(page);
  await open(page);
  await btn(page, "배상 청구").click();
  const d = dialog(page), ok = d.getByRole("button", { name: "청구", exact: true });
  await d.getByLabel(/청구 일시/).fill("2026-12-25T09:00");
  await d.getByLabel(/청구액/).fill("80,001");
  await expect(d.getByText("청구할 수 있는 금액보다 많습니다.")).toBeVisible();
  await expect(ok).toBeDisabled();
  await d.getByLabel(/청구액/).fill("0");
  await expect(ok).toBeDisabled();
  await d.getByLabel(/청구액/).fill("80,000");
  await ok.dblclick();
  await expect(page.getByRole("status").filter({ hasText: "80,000원을 청구한 것으로" })).toBeVisible();
  expect(sent).toEqual([{ method: "POST", path: "/shipment/5/claim", body: { amount: 80000, at: "2026-12-25T09:00:00", expectedMethodCd: null, rowVersion: 3 } }]);
});

test("409: 창과 쓴 글을 남기고, 다시 읽은 행 버전으로 보낸다", async ({ page }) => {
  let ver = 3;
  const { sent } = await setup(page, WRITE, () => ({ ...base, accident: { ...accident, rowVer: ver } }), (n) => {
    if (n > 1) return [{ accidentId: 5, statusCd: "CLOSED", rowVersion: 9 }, 200];
    ver = 8;
    return [{ code: "ROW_VERSION_CONFLICT", detail: "다른 사람이 먼저 고쳤습니다." }, 409];
  });
  await open(page);
  await btn(page, "끝내기").click();
  const d = dialog(page);
  await page.getByRole("combobox", { name: /끝내는 까닭/ }).click();
  await expect(page.getByRole("option", { name: "손해 없음" })).toBeVisible();
  await expect(page.getByRole("option", { name: "책임 기간 지남" })).toHaveCount(0);   // 서버가 준 까닭만
  await page.getByRole("option", { name: "손해 없음" }).click();
  const memo = d.getByLabel(/설명/);
  await expect(d.getByRole("button", { name: /끝내기/ })).toBeDisabled();
  await memo.fill("고객이 사용하기로 함");
  await d.getByRole("button", { name: /끝내기/ }).click();
  await expect(d.getByRole("alert")).toBeVisible();
  await expect(memo).toHaveValue("고객이 사용하기로 함");
  await expect.poll(async () => {
    if (sent.length < 2) await d.getByRole("button", { name: /끝내기/ }).click();
    return sent.length;
  }).toBe(2);
  expect(sent.map((x) => x.body.rowVersion)).toEqual([3, 8]);
});

test("고치기: 손대지 않은 다음 확인은 받은 값 그대로 보낸다", async ({ page }) => {
  const { sent } = await setup(page);
  await open(page);
  await btn(page, "담당·일정 고치기").click();
  await dialog(page).getByLabel("내용").fill("다시 확인함");
  await dialog(page).getByRole("button", { name: "저장" }).click();
  await expect.poll(() => sent[0]?.body).toEqual({ description: "다시 확인함", responsibleAdminId: 7, nextFollowupAt: "2026-12-22T10:00:30", rowVersion: 3 });
  expect(sent[0].method).toBe("PUT");
});

test("상품 잇기: 확정한 상품만 고를 수 있다", async ({ page }) => {
  const { sent } = await setup(page);
  await open(page);
  await btn(page, "상품 잇기").click();
  const d = dialog(page);
  await expect(d).toContainText("출고 상품 한 줄은 사고 하나에만 이을 수 있습니다.");
  await expect(d.getByRole("checkbox", { name: /니트/ })).toBeDisabled();
  await d.getByRole("checkbox", { name: /울 코트/ }).check();
  await d.getByRole("button", { name: "잇기", exact: true }).click();
  await expect.poll(() => sent[0]).toEqual({ method: "POST", path: "/shipment/5/items", body: { requestItemIds: [8], rowVersion: 3 } });
});

const pickup = {
  request: { PICKUP_REQUEST_ID: 123, PICKUP_REQUEST_STATUS_CD: "ARRIVAL_CHECKING", CURRENT_PICKUP_ID: 7, WAREHOUSE_ID: 1, ROW_VER: 1 }, items: [], history: [], actions: {}, pickups: [{ PICKUP_ID: 7, PICKUP_STATUS_CD: "DELIVERED" }],
  boxes: [["71", "DELIVERED"], ["72", "INVOICE_ISSUED"]].map(([id, st]) => ({ PICKUP_WAYBILL_ID: Number(id), PICKUP_ID: 7, TRACKING_NO: `6000000000${id}`, PICKUP_WAYBILL_STATUS_CD: st, ROW_VER: 1, lines: [], events: [], actions: {} })),
};
test("등록: 배상받은 적이 있는 박스는 지난 사고를 확인해야 저장된다", async ({ page }, info) => {
  const past = { ...accident, accidentId: 4, accidentStatusCd: "CLOSED", compensationReceivedAmt: 30000 };
  const { sent } = await setup(page, WRITE, () => ({ ...base, accidents: [past] }), () => [{ accidentId: 5, statusCd: "RECEIVED", rowVersion: 0 }, 201]);
  await page.addInitScript(() => sessionStorage.setItem("adminAccessReason", JSON.stringify({ code: "ORDER_DELIVERY", desc: "" })));
  await page.route("**/api/admin/pickup-requests/123", (r) => json(r, pickup));
  await page.goto(`${ADMIN}/pickups/123`);
  await expect(page.getByRole("button", { name: "사고 등록" })).toHaveCount(1);   // 아직 가져가지 않은 박스에는 없다
  await btn(page, "사고 등록").click();
  const d = dialog(page), ok = d.getByRole("button", { name: "등록", exact: true });
  await expect(d.getByRole("alert")).toContainText("이미 30,000원을 배상받은 박스");
  await choose(page, "유형 (필수)", "오배송");
  await choose(page, "발견 방법 (필수)", "반품 확인 중 발견");
  await d.getByLabel(/발견 일시/).fill("2026-12-24T10:00");
  await expect(ok).toBeDisabled();
  await d.getByRole("checkbox", { name: "지난 사고를 확인했습니다" }).check();
  if (process.env.SHOTS) await d.screenshot({ path: `${process.env.SHOTS}/accident-register-${info.project.name}.png` });
  await ok.click();
  await expect(page).toHaveURL(/\/delivery-accidents\/pickup\/5$/);
  expect(sent[0]).toEqual({ method: "POST", path: "/pickup", body: { waybillId: 71, type: "MISDELIVERY", detection: "RETURN_INSPECTION", detectedAt: "2026-12-24T10:00:00", description: null, responsibleAdminId: null, nextFollowupAt: null, recoveredDt: null, pastChecked: true } });
});

const decided = { ...base, accident: { ...accident, accidentStatusCd: "COMPENSATION_DECIDED", compensationClaimAmt: 68000, compensationClaimedAt: "2026-12-21T10:00:00", compensationDecisionCd: "APPROVED_PARTIAL", compensationApprovedAmt: 50000, compensationDecidedAt: "2026-12-23T10:00:30", compensationReceivedAmt: 30000, compensationReceivedAt: "2026-12-24T09:00:00" },
  actions: { ...base.actions, DECIDE: "이미 한 단계입니다.", CORRECT_DECISION: null, OBJECT: null, RECEIVE: null } };
const claimed = { ...base, accident: { ...accident, accidentStatusCd: "COMPENSATION_CLAIMED", compensationClaimAmt: 68000, compensationClaimedAt: "2026-12-21T10:00:00" }, actions: { ...base.actions, CLAIM: "이미 한 단계입니다.", DECIDE: null } };

test("택배사 결정: 전액은 청구액, 거절은 0원과 까닭, 일부는 청구액보다 적어야 저장된다", async ({ page }) => {
  const { sent } = await setup(page, WRITE, () => claimed);
  await open(page);
  await btn(page, "택배사 결정").click();
  const d = dialog(page), ok = d.getByRole("button", { name: "저장" });
  await d.getByLabel("결정을 받은 일시 (필수)").fill("2026-12-23T10:00");
  await choose(page, "결정 (필수)", "일부 승인");
  await d.getByRole("textbox", { name: "승인액 (필수, 원)" }).fill("68,000");
  await expect(d.getByRole("status")).toContainText("청구한 금액보다 적은 금액까지");
  await expect(ok).toBeDisabled();
  await choose(page, "결정 (필수)", "거절");
  await expect(d.getByRole("textbox", { name: "승인액 (필수, 원)" })).toHaveCount(0);
  await expect(ok, "거절 까닭이 없음").toBeDisabled();
  await d.getByRole("textbox", { name: /^거절 까닭/ }).fill("포장 불량");
  await ok.click();
  await expect.poll(() => sent.length).toBe(1);
  expect(sent[0]).toEqual({ method: "POST", path: "/shipment/5/decision", body: { decisionCd: "REJECTED", approvedAmt: 0, rejectionReason: "포장 불량", at: "2026-12-23T10:00:00", rowVersion: 3 } });
  await btn(page, "택배사 결정").click();
  await choose(page, "결정 (필수)", "전액 승인");
  await dialog(page).getByLabel("결정을 받은 일시 (필수)").fill("2026-12-23T10:00");
  await dialog(page).getByRole("button", { name: "저장" }).click();
  await expect.poll(() => sent.length).toBe(2);
  expect(sent[1].body).toEqual({ decisionCd: "APPROVED_FULL", approvedAmt: 68000, rejectionReason: null, at: "2026-12-23T10:00:00", rowVersion: 3 });
});

test("결정 고치기·이의·받은 금액: 이미 받은 돈보다 적은 승인액을 막고, 받은 금액은 합계로 보낸다", async ({ page }) => {
  const { sent } = await setup(page, WRITE, () => decided);
  await open(page);
  await expect(page.getByText("아직 받지 못한 금액")).toBeVisible();
  await btn(page, "결정 고치기").click();
  const d = dialog(page);
  await d.getByRole("textbox", { name: "승인액 (필수, 원)" }).fill("20000");
  await expect(d.getByText("이미 받은 30,000원보다 적은 승인액은 적을 수 없습니다.")).toBeVisible();
  await expect(d.getByRole("button", { name: "저장" })).toBeDisabled();
  await d.getByRole("textbox", { name: "승인액 (필수, 원)" }).fill("45000");
  await d.getByRole("button", { name: "저장" }).click();
  await expect.poll(() => sent.length).toBe(1);
  expect(sent[0], "손대지 않은 일시는 초까지 그대로").toEqual({ method: "PUT", path: "/shipment/5/decision", body: { decisionCd: "APPROVED_PARTIAL", approvedAmt: 45000, rejectionReason: null, at: "2026-12-23T10:00:30", rowVersion: 3 } });
  await btn(page, "이의 제기").click();
  await d.getByRole("textbox", { name: /^이의의 근거/ }).fill("신고 가액 증빙");
  await d.getByLabel("이의를 낸 일시 (필수)").fill("2026-12-24T11:00");
  await d.getByRole("button", { name: "저장" }).click();
  await expect.poll(() => sent.length).toBe(2);
  expect(sent[1]).toEqual({ method: "POST", path: "/shipment/5/objection", body: { ground: "신고 가액 증빙", at: "2026-12-24T11:00:00", rowVersion: 3 } });
  await btn(page, "받은 금액").click();
  const sum = d.getByRole("textbox", { name: "받은 합계 (필수, 원)" });
  await d.getByLabel("받은 것을 확인한 일시 (필수)").fill("2026-12-25T09:00");
  await sum.fill("60000");
  await expect(d.getByRole("status")).toHaveText("승인액보다 많습니다.");
  await expect(d.getByRole("button", { name: "저장" })).toBeDisabled();
  await sum.fill("20000");
  await expect(d.getByRole("status")).toContainText("앞서 적은 합계보다 적습니다.");
  await sum.fill("50000");
  await expect(d.getByRole("status")).toHaveText("이번에 더해지는 금액 20,000원 · 아직 받지 못한 금액 0원");
  await d.getByRole("button", { name: "저장" }).click();
  await expect.poll(() => sent.length).toBe(3);
  expect(sent[2]).toEqual({ method: "PUT", path: "/shipment/5/received", body: { totalAmt: 50000, at: "2026-12-25T09:00:00", rowVersion: 3 } });
});

test("이력: 배상 처리의 JSON을 글로 풀고, 모르는 모양은 원문을 보이지 않는다", async ({ page }) => {
  const h = (code: string, cn: string) => ({ BEFORE_STATUS_CD: null, AFTER_STATUS_CD: "COMPENSATION_CLAIMED", CHANGED_AT: "2026-12-24T10:00:00", CREATED_BY_TYPE_CD: "ADMIN", CREATED_BY_ADMIN_NM: "김물류", STATUS_CHANGE_REASON_CD: code, STATUS_CHANGE_REASON_CN: cn });
  await setup(page, WRITE, () => ({ ...decided, history: [h("COMPENSATION_CLAIMED", '{"f":"ACCIDENT_CLAIM/1","seq":2,"before":68000,"amount":50000,"by":7}'), h("REDUCTION_APPROVED", '{"f":"ACCIDENT_APPROVAL/1","claimMax":68000,"accepted":50000,"requestedBy":7,"approvedBy":99,"reason":"신고 가액을 잘못 봄"}'), h("COURIER_DECIDED", '{"f":"NEW/9","secret":"원문"}'), h("COURIER_DECIDED", '{"f":"ACC')] }));
  await open(page);
  const t = page.getByRole("region", { name: "상태 이력 표" });
  await expect(t).toContainText("배상 청구 · 청구액 68,000원 → 50,000원");
  await expect(t).toContainText("덜 받기로 승인 · 68,000원 → 50,000원, 승인 관리자 #99 (요청 김물류): 신고 가액을 잘못 봄");
  await expect(t.getByText("자세한 내용을 표시할 수 없음")).toHaveCount(2);
  await expect(t).not.toContainText("원문");
  await expect(t).not.toContainText('{"f"');
});

test("회수 사고: 분실을 인정받으면 고객 환불까지 이어진다고 저장하기 전에 알린다", async ({ page }) => {
  await setup(page, WRITE, () => ({ ...claimed, pickupRequestIds: [12] }));
  await page.goto(`${ADMIN}/delivery-accidents/pickup/5`);
  await expect(page.getByRole("link", { name: "#12" })).toHaveAttribute("href", "/pickups/12");
  await btn(page, "택배사 결정").click();
  await choose(page, "결정 (필수)", "거절");
  await expect(dialog(page).getByText(/고객 환불까지/)).toHaveCount(0);
  await choose(page, "결정 (필수)", "전액 승인");
  await expect(dialog(page).getByText(/고객 환불까지/)).toBeVisible();
  expect((await new AxeBuilder({ page }).include("dialog").analyze()).violations.map((v) => v.id)).toEqual([]);
});

const waiting = { approvalRequestId: 12, typeCd: "REDUCED_SETTLEMENT", agreedAmt: 50000, requestedByNm: "김물류", requestedAt: "2026-12-25T13:00:00", stale: false };
test("기다리는 승인 요청이 있으면 저장하기 전에 무효가 된다고 알리고, 막지는 않는다", async ({ page }) => {
  let stale = false;
  await setup(page, WRITE, () => ({ ...decided, approvals: { claimMaxAmt: 68000, claim: false, close: false, pending: { ...waiting, stale } } }));
  await open(page);
  const note = dialog(page).getByText("저장하면 기다리는 승인 요청이 무효가 됩니다.");
  for (const n of ["담당·일정 고치기", "받은 금액", "결정 고치기", "끝내기"]) {
    await btn(page, n).click();
    await expect(note, n).toBeVisible();
    await page.keyboard.press("Escape");
    await expect(dialog(page)).toHaveCount(0);
  }
  stale = true;
  await page.reload();
  await btn(page, "받은 금액").click();
  await expect(dialog(page).getByText("지금까지 받은 합계를 적습니다.")).toBeVisible();
  await expect(note, "이미 무효인 요청").toHaveCount(0);
});


// ---- 승인 요청과 승인 대기 목록 (사고승인-1 B, DC-281 A, 사고승인화면-1 A). 자기 승인·동시 승인·무효는 백엔드(16번)의 실제 MySQL 시험이 본다
const need = { claimMaxAmt: 80000, claim: false, close: true, pending: null };
const pdf = (name = "합의서.pdf", size = 2048) => ({ name, mimeType: "application/pdf", buffer: size > 10 * 1024 * 1024 ? Buffer.concat([evidencePdf(), Buffer.alloc(size)]) : evidencePdf() });
const reqRow = { ACCIDENT_APPROVAL_REQUEST_ID: 12, KIND: "shipment", ACCIDENT_ID: 5, TRACKING_NO: "600000000041", WAREHOUSE_ID: 1, ACCIDENT_TYPE_CD: "DAMAGE", ACCIDENT_STATUS_CD: "COMPENSATION_DECIDED", APPROVAL_TYPE_CD: "REDUCED_SETTLEMENT", APPROVAL_STATUS_CD: "PENDING",
  MAX_CLAIM_AMT: 80000, CURRENT_CLAIM_AMT: 80000, AGREED_AMT: 50000, REDUCED_AMT: 30000, ACCIDENT_CLOSE_REASON_CD: "SETTLEMENT_CONFIRMED", REQUEST_REASON_CN: "포장이 약했다는 점을 인정함", REQUESTED_BY_ADMIN_USER_ID: 7, REQUESTED_BY_ADMIN_NM: "김물류", REQUESTED_AT: "2026-12-24T09:00:00", ROW_VER: 0, STALE_YN: "N" };
const APPROVER = [...WRITE, "DLV_SHIPMENT:APPROVE"], CAN = { APPROVE: null, REJECT: null, WITHDRAW: "요청한 사람만 거둘 수 있습니다." };
async function approvals(page: Page, perms: string[], row = () => reqRow as Record<string, unknown>, actions: Record<string, string | null> = CAN, reply?: () => [unknown, number]) {
  const s = await setup(page, perms), posts: { path: string; body: unknown }[] = [], asked: URL[] = [];
  await page.route(/\/api\/admin\/accident-approvals/, async (r) => {
    const q = r.request(), u = new URL(q.url()), tail = u.pathname.replace("/api/admin/accident-approvals", "");
    if (q.method() === "POST") {
      posts.push({ path: tail, body: q.postDataJSON() });
      const [b, st] = reply?.() ?? [{ approvalRequestId: 12, statusCd: "APPROVED", reason: null, rowVersion: 1 }, 200];
      return json(r, b, st);
    }
    if (tail === "/pending-count") return json(r, { pendingCnt: 1 });
    if (tail.includes("/evidence/")) return r.fulfill({ status: 200, contentType: "application/pdf", headers: { "Content-Disposition": 'attachment; filename="approval-12-1.pdf"' }, body: evidencePdf() });
    if (tail === "") { asked.push(u); return json(r, { page: 1, size: 50, totalCnt: 1, items: [row()] }); }
    return json(r, { request: row(), evidence: [{ n: 1, type: "PDF", size: 245760 }], actions });
  });
  return { ...s, posts, asked };
}
const openRequest = (page: Page) => page.goto(`${ADMIN}/delivery-accidents/approvals?id=12`);

test("승인 요청: 덜 받고 끝내면 사유와 증빙을 붙여 요청만 보내고, 사고가 끝났다고 하지 않는다", async ({ page }) => {
  // 도구가 WebKit의 여러 부분으로 된 본문을 읽지 못해, 앱이 fetch에 넘긴 것을 쪽 안에서 읽는다
  await page.addInitScript(() => {
    const w = window as unknown as { asked: unknown[] }, send = window.fetch;
    w.asked = [];
    window.fetch = async (u, o) => {
      if (o?.body instanceof FormData) w.asked.push({ request: JSON.parse(await (o.body.get("request") as Blob).text()), type: (o.body.get("request") as Blob).type, files: o.body.getAll("files").map((x) => (x as File).name) });
      return send(u, o);
    };
  });
  await setup(page, WRITE, () => ({ ...decided, accident: { ...decided.accident, compensationReceivedAmt: 50000 }, closeReasons: ["REJECTION_ACCEPTED"], approvals: need }));
  await page.route("**/approval-requests", (r) => json(r, { approvalRequestId: 12, statusCd: "PENDING", reason: null, rowVersion: 0 }, 201));
  await open(page);
  await btn(page, "끝내기").click();
  const d = dialog(page), ok = d.getByRole("button", { name: "승인 요청", exact: true });
  await expect(d.getByText("청구한 80,000원보다 적은 50,000원만 받고 끝내려면 다른 관리자의 승인이 필요합니다.")).toBeVisible();
  await expect(d).toContainText("30,000원");   // 줄어드는 금액
  await choose(page, "끝내는 까닭 (필수)", "거절을 받아들임");
  await d.getByRole("textbox", { name: /요청 사유/ }).fill("포장이 약했다는 점을 인정함");
  await expect(ok, "증빙이 없으면 보내지 않음").toBeDisabled();
  await d.getByLabel("증빙 파일").setInputFiles([pdf(), pdf("큰파일.pdf", 11 * 1024 * 1024)]);
  await expect(d.getByText("10MB보다 큰 파일이 있습니다: 큰파일.pdf")).toBeVisible();
  await expect(ok).toBeDisabled();
  await d.getByRole("button", { name: "큰파일.pdf 빼기" }).click();
  await ok.click();
  await expect(page.getByRole("status").filter({ hasText: "승인을 요청했습니다." })).toContainText("지금은 사고의 금액과 상태가 그대로입니다.");
  await expect(page.getByRole("link", { name: "사고 승인에서 보기" })).toHaveAttribute("href", "/delivery-accidents/approvals?id=12");
  await expect(page.getByText("사고를 끝냈습니다.")).toHaveCount(0);
  const asked = await page.evaluate(() => (window as unknown as { asked: { request: Record<string, unknown>; type: string; files: string[] }[] }).asked);
  expect(asked).toHaveLength(1);
  const j = asked[0].request;
  expect(asked[0]).toMatchObject({ type: "application/json", files: ["합의서.pdf"] });
  expect(j).toMatchObject({ typeCd: "REDUCED_SETTLEMENT", amount: 50000, closeReasonCd: "REJECTION_ACCEPTED", reason: "포장이 약했다는 점을 인정함", rowVersion: 3 });
  expect(j.requestKey).toMatch(/^[0-9a-f-]{36}$/);
});

test("청구액 고치기: 지금 청구액보다 낮출 때만 승인을 요청하고, 낮췄던 것을 다시 올리는 것은 바로 저장한다", async ({ page }) => {
  const { sent } = await setup(page, WRITE, () => ({ ...claimed, actions: { ...claimed.actions, CHANGE_CLAIM: null }, approvals: { ...need, close: false } }));
  await open(page);
  await btn(page, "청구액 고치기").click();
  const amount = dialog(page).getByRole("textbox", { name: "새 청구액 (필수, 원)" });
  await amount.fill("67,999");
  await expect(dialog(page).getByRole("button", { name: "승인 요청", exact: true })).toBeDisabled();
  await expect(dialog(page).getByText("지금 청구액 68,000원보다 낮추려면 다른 관리자의 승인이 필요합니다.")).toBeVisible();
  await amount.fill("79,999");   // 전에 가장 크게 청구한 80,000원보다 적어도 올리는 것이다
  await dialog(page).getByRole("button", { name: "저장", exact: true }).click();
  await expect(page.getByText("청구액을 79,999원으로 고쳤습니다.")).toBeVisible();
  expect(sent).toEqual([{ method: "PUT", path: "/shipment/5/claim", body: { amount: 79999, rowVersion: 3 } }]);
});

test("승인 요청: 끊긴 사이 이미 반려된 요청이면 새로 요청했다고 하지 않는다", async ({ page }) => {
  let n = 0;
  await setup(page, WRITE, () => ({ ...decided, accident: { ...decided.accident, compensationReceivedAmt: 50000 }, closeReasons: ["REJECTION_ACCEPTED"], approvals: need }));
  await page.route("**/approval-requests", (r) => (n++ === 0 ? r.abort() : json(r, { approvalRequestId: 12, statusCd: "REJECTED", reason: "금액을 다시 확인", rowVersion: 1 }, 201)));
  await open(page);
  await btn(page, "끝내기").click();
  await choose(page, "끝내는 까닭 (필수)", "거절을 받아들임");
  await dialog(page).getByRole("textbox", { name: /요청 사유/ }).fill("시험");
  await dialog(page).getByLabel("증빙 파일").setInputFiles(pdf());
  await dialog(page).getByRole("button", { name: "승인 요청", exact: true }).click();
  await expect(dialog(page).getByRole("alert").first()).toBeVisible();
  await dialog(page).getByRole("button", { name: "승인 요청", exact: true }).click();
  await expect(page.getByText('이미 "반려" 상태입니다. 새로 요청하지 않았습니다.')).toBeVisible();
  await expect(page.getByText("승인을 요청했습니다.")).toHaveCount(0);
});

test("배상금 돌려주기: 끝난 사고에서 이미 돌려주기로 한 금액을 뺀 만큼만 요청한다", async ({ page }) => {
  await setup(page, WRITE, () => ({ ...decided, accident: { ...decided.accident, accidentStatusCd: "CLOSED", compensationReceivedAmt: 50000 }, approvals: { ...need, close: false, repaidAmt: 20000 } }));
  await open(page);
  await btn(page, "되찾은 상품: 배상금 돌려주기 요청").click();
  const d = dialog(page), ok = d.getByRole("button", { name: "승인 요청", exact: true });
  await expect(d.getByText("더 돌려줄 수 있는 금액")).toContainText("30,000원");
  await d.getByLabel(/^상품을 되찾은 날/).fill("2026-12-24");
  await d.getByRole("textbox", { name: /되찾은 상품의 상태/ }).fill("새것과 같음");
  await d.getByRole("textbox", { name: /요청 사유/ }).fill("택배사가 상품을 찾음");
  await d.getByLabel("증빙 파일").setInputFiles(pdf());
  await d.getByRole("textbox", { name: /돌려줄 금액/ }).fill("30,001");
  await expect(d.getByText("더 돌려줄 수 있는 금액보다 많습니다.")).toBeVisible();
  await expect(ok).toBeDisabled();
  await d.getByRole("textbox", { name: /돌려줄 금액/ }).fill("30,000");
  await expect(ok).toBeEnabled();
});

test("승인 목록: 배송 화면의 탭이고 기다리는 것부터 묻는다. 고르면 옆에 상세가 열린다", async ({ page }) => {
  const { asked } = await approvals(page, APPROVER);
  await page.goto(`${ADMIN}/delivery-accidents/approvals`);
  const tabs = page.getByRole("navigation", { name: "배송 화면" });
  await expect(tabs.getByRole("link", { name: /사고 승인/ })).toHaveAttribute("aria-current", "page");
  await expect(tabs.getByRole("link", { name: "배송 사고" })).not.toHaveAttribute("aria-current", "page");
  await expect(page.getByRole("region", { name: "승인 요청 표" }).getByRole("row", { name: /#12/ })).toContainText("30,000원");
  expect(asked[0].searchParams.get("statusCd")).toBe("PENDING");
  await page.getByRole("link", { name: "#12", exact: true }).click();
  const box = page.getByRole("region", { name: "요청 상세" });
  await expect(box).toContainText("포장이 약했다는 점을 인정함");
  await expect(box).toContainText("승인액을 모두 받음");   // 끝내는 까닭까지 보고 승인한다 (DC-282 A)
  const down = page.waitForEvent("download");
  await box.getByRole("button", { name: "증빙 1 받기" }).click();
  expect((await down).suggestedFilename()).toBe("approval-12-1.pdf");
});

test("승인: 결정은 한 번만 보내고 행 버전을 함께 보낸다. 반려는 까닭이 있어야 한다", async ({ page }) => {
  let row: Record<string, unknown> = reqRow;
  const { posts } = await approvals(page, APPROVER, () => row, CAN, () => { row = { ...reqRow, APPROVAL_STATUS_CD: "APPROVED", DECIDED_BY_ADMIN_NM: "정하윤", DECIDED_AT: "2026-12-25T13:30:00" }; return [{ approvalRequestId: 12, statusCd: "APPROVED", reason: null, rowVersion: 1 }, 200]; });
  await openRequest(page);
  await btn(page, "반려").click();
  await expect(dialog(page).getByRole("button", { name: "반려", exact: true })).toBeDisabled();
  await page.keyboard.press("Escape");
  await btn(page, "승인").click();
  await expect(dialog(page).getByText("승인한 뒤에는 되돌릴 수 없습니다.")).toBeVisible();
  await dialog(page).getByRole("button", { name: "승인하고 저장" }).dblclick();
  await expect(page.getByText("승인했습니다. 사고에 저장됐습니다.")).toBeVisible();
  expect(posts).toEqual([{ path: "/12/approve", body: { reason: null, rowVersion: 0 } }]);
  await expect(btn(page, "승인")).toHaveCount(0);
  await expect(page.getByRole("region", { name: "요청 상세" })).toContainText("정하윤");
});

test("승인: 사고가 바뀐 요청은 미리 알리고, 무효가 되면 승인했다고 하지 않는다", async ({ page }) => {
  await approvals(page, APPROVER, () => ({ ...reqRow, STALE_YN: "Y" }), CAN, () => [{ approvalRequestId: 12, statusCd: "INVALIDATED", reason: "요청한 뒤 사고가 바뀌었습니다.", rowVersion: 1 }, 200]);
  await openRequest(page);
  await expect(page.getByText("승인하면 무효가 되고 다시 요청해야 합니다.")).toBeVisible();
  await btn(page, "승인").click();
  await dialog(page).getByRole("button", { name: "승인하고 저장" }).click();
  await expect(page.getByRole("alert").filter({ hasText: "요청이 무효가 되었습니다." })).toBeVisible();
  await expect(page.getByText("사고에 저장됐습니다.")).toHaveCount(0);
});

test("승인: 내가 요청한 것은 승인할 수 없고 거두기만 한다. 다른 사람이 먼저 결정했으면 쓴 글을 남긴다", async ({ page }) => {
  const why = "내가 요청한 것은 승인하거나 반려할 수 없습니다.";
  const { posts } = await approvals(page, APPROVER, undefined, { APPROVE: why, REJECT: why, WITHDRAW: null }, () => [{ code: "CONFLICT", detail: "이미 결정한 요청입니다." }, 409]);
  await openRequest(page);
  await expect(btn(page, "승인")).toBeDisabled();
  await expect(btn(page, "승인")).toHaveAccessibleDescription(new RegExp(why));
  await btn(page, "요청 철회").click();
  await dialog(page).getByRole("textbox").fill("금액을 다시 봄");
  await dialog(page).getByRole("button", { name: "철회", exact: true }).click();
  await expect(dialog(page).getByRole("alert")).toContainText("이미 결정한 요청입니다.");
  await expect(dialog(page).getByRole("textbox")).toHaveValue("금액을 다시 봄");
  expect(posts).toHaveLength(1);
});

test("승인: 승인 권한이 없으면 증빙을 열 단추가 없고 까닭을 보인다", async ({ page }) => {
  await approvals(page, WRITE, undefined, { APPROVE: "승인 권한이 없습니다.", REJECT: "승인 권한이 없습니다.", WITHDRAW: "요청한 사람만 거둘 수 있습니다." });
  await openRequest(page);
  await expect(page.getByText("증빙은 승인 권한이 있는 관리자와 요청한 관리자만 볼 수 있습니다.")).toBeVisible();
  await expect(page.getByRole("button", { name: /증빙 1/ })).toHaveCount(0);
  await expect(btn(page, "승인")).toBeDisabled();
});

test("승인 화면: 접근성과 좁은 화면", async ({ page }) => {
  await approvals(page, APPROVER);
  await openRequest(page);
  await expect(btn(page, "승인")).toBeVisible();
  expect(await page.evaluate(() => document.documentElement.scrollWidth - document.documentElement.clientWidth)).toBeLessThanOrEqual(0);
  expect((await new AxeBuilder({ page }).analyze()).violations.map((v) => `${v.id}: ${v.nodes[0].target}`)).toEqual([]);
  await btn(page, "승인").click();
  expect((await new AxeBuilder({ page }).include("dialog").analyze()).violations.map((v) => `${v.id}: ${v.nodes[0].target}`)).toEqual([]);
});

for (const [name, path] of [["목록", "/delivery-accidents"], ["상세", "/delivery-accidents/shipment/5"]] as const)
  test(`접근성과 좁은 화면: ${name}`, async ({ page }, info) => {
    await setup(page);
    await page.goto(ADMIN + path);
    await expect(page.getByRole("heading", { level: 1 })).toBeVisible();
    await expect(page.getByText("김물류").filter({ visible: true }).first()).toBeVisible();
    expect(await page.evaluate(() => document.documentElement.scrollWidth - document.documentElement.clientWidth)).toBeLessThanOrEqual(0);
    if (process.env.SHOTS) await page.screenshot({ path: `${process.env.SHOTS}/accident-${name === "목록" ? "list" : "detail"}-${info.project.name}.png`, fullPage: true });
    expect((await new AxeBuilder({ page }).analyze()).violations.map((v) => `${v.id}: ${v.nodes[0].target}`)).toEqual([]);
    if (name === "상세") {
      await btn(page, "배상 청구").click();
      if (process.env.SHOTS) await page.screenshot({ path: `${process.env.SHOTS}/accident-claim-${info.project.name}.png` });
      expect((await new AxeBuilder({ page }).include("[role=dialog], dialog").analyze()).violations.map((v) => `${v.id}: ${v.nodes[0].target}`)).toEqual([]);
    }
  });
