import { expect, test, type Page } from "@playwright/test";
import AxeBuilder from "@axe-core/playwright";
import { ADMIN, adminSession, json } from "./lib";

// 협력사 지급 계좌 (4차, 30번, IM-1599 A). 등록, 전화 확인, 승인을 세 사람이 나눠 하는지 가짜 응답으로 화면만 본다. 번호는 시연용이다.
const FIN = "SCM_SUPPLIER_PAYMENT", REGISTER = [`${FIN}:READ`, `${FIN}:WRITE`], APPROVE = [`${FIN}:READ`, `${FIN}:APPROVE`], CHECK = ["SCM_SUPPLIER:READ", "SCM_SUPPLIER:WRITE"];
const row = (over: Record<string, unknown> = {}) => ({
  supplierBankAccountId: 11, supplierVendorId: 7, supplierNm: "한빛어패럴", accountSn: 1, accountVer: 2, currencyCd: "KRW", bankCd: "004", accountHolderNm: "한빛어패럴", maskedAccountNo: null, supplierBankAccountStatusCd: "REGISTERED",
  changeRequestedAt: "2026-12-20T10:00:00", changeReasonCn: "주거래 은행 변경", registeredByAdminUserId: 9001, registeredByAdminNm: "정재무", createdAt: "2026-12-20T11:00:00", rowVer: 1, sharedYn: "N", ...over,
});
const VERIFIED = { supplierBankAccountStatusCd: "VERIFIED", maskedAccountNo: "**********1234", verifiedByAdminUserId: 9002, verifiedByAdminNm: "김생산", verifiedAt: "2026-12-21T10:00:00", verificationMethodCd: "PHONE", verificationContactSourceCd: "SUPPLIER_CONTACT", verificationContactConfirmedAt: "2026-10-01T10:00:00", maskedVerificationContactNo: "*******0000", verificationResultCn: "대표가 직접 불러 줌", rowVer: 2 };
const dialog = (page: Page, name: string) => page.getByRole("dialog", { name });
const pick = async (page: Page, name: string, option: string | RegExp) => { await page.getByRole("dialog").getByRole("combobox", { name }).click(); await page.getByRole("option", { name: option }).click(); };
const clean = async (page: Page) => expect((await new AxeBuilder({ page }).analyze()).violations.map((v) => v.id)).toEqual([]);

async function open(page: Page, perms: string[], rows: Record<string, unknown>[]) {
  const s = { rows, sent: [] as { path: string; body: unknown }[], fail: null as { status: number; body: unknown } | null };
  await adminSession(page, perms);
  await page.route("**/api/admin/supplier-payments?*", (r) => json(r, { page: 1, size: 1, totalCnt: 0, alerts: { legalOverdueCnt: 0, resultUnknownCnt: 0 }, items: [] }));
  await page.route("**/api/admin/purchase-ledger/payable-suppliers", (r) => json(r, [{ supplierVendorId: 7, supplierNm: "한빛어패럴", ledgerCnt: 1, payableAmt: 1, uninspectedAmt: 0, legalOverdue: false }]));
  await page.route("**/api/admin/suppliers/7", (r) => json(r, { externalVendorId: 7, vendorNm: "한빛어패럴", contacts: [{ name: "김대표", role: "대표", phone: "010-****-0000" }], statusHistory: [], orders: [], nextTradeStatuses: [] }));
  await page.route("**/api/admin/supplier-bank-accounts?*", (r) => { const q = new URL(r.request().url()).searchParams.get("statusCd"); return json(r, s.rows.filter((a) => !q || a.supplierBankAccountStatusCd === q)); });
  await page.route("**/api/admin/supplier-bank-accounts/to-verify", (r) => json(r, s.rows.filter((a) => a.supplierBankAccountStatusCd === "REGISTERED")));
  await page.route("**/api/admin/supplier-bank-accounts", (r) => { s.sent.push({ path: "", body: r.request().postDataJSON() }); return json(r, { supplierBankAccountId: 12 }, 201); });
  await page.route("**/api/admin/supplier-bank-accounts/11/*", (r) => {
    s.sent.push({ path: r.request().url().split("/").pop()!, body: r.request().postDataJSON() });
    if (s.fail) return json(r, s.fail.body, s.fail.status);
    s.rows = [];
    return json(r, {});
  });
  return s;
}

test("등록: 이름이 다르면 까닭을 받고, 새 버전은 통화가 고정되고, 확인 전 번호는 보이지 않는다", async ({ page }) => {
  const s = await open(page, REGISTER, [row({ ...VERIFIED, accountVer: 1, supplierBankAccountStatusCd: "APPROVED", currencyCd: "USD", supplierBankAccountId: 10 }), row()]);
  await page.goto(`${ADMIN}/supplier-bank-accounts`);
  await expect(page.getByRole("region", { name: "지급 계좌 목록" })).toContainText("확인 전이라 안 보임");
  await expect(page.getByRole("button", { name: /승인$/ })).toHaveCount(0);   // 등록하는 사람에게 승인 단추가 없다
  await page.getByRole("button", { name: "계좌 등록" }).click();
  const d = dialog(page, "계좌 등록"), go = d.getByRole("button", { name: "등록", exact: true });
  await expect(d).toContainText("실제 계좌번호를 넣지 마세요.");
  await pick(page, "협력사", "한빛어패럴");
  await pick(page, "어느 계좌", /계좌 1의 새 버전/);
  await expect(d.getByRole("combobox", { name: "통화" })).toBeDisabled();
  await pick(page, "어느 계좌", "새 계좌");
  await pick(page, "은행", "KB국민은행");
  await d.getByLabel("계좌번호").fill("00000000101234");
  await d.getByLabel("예금주").fill("홍길동");
  await d.getByLabel("협력사가 계좌를 알려 온 시각").fill("2026-12-20T10:00");
  await d.getByLabel("등록하거나 바꾸는 까닭 (필수)").fill("첫 등록");
  await expect(go).toBeDisabled();
  await d.getByLabel("예금주가 다른 까닭 (필수)").fill("대표 개인 계좌");
  await clean(page);
  await go.click();
  await expect(page.getByRole("status").first()).toContainText("전화해 확인해야 합니다.");
  expect(s.sent[0].body).toEqual({ supplierVendorId: 7, accountSn: null, currencyCd: "KRW", bankCd: "004", bankIdentifierCd: null, accountNumber: "00000000101234", accountHolderNm: "홍길동", accountHolderDifferenceReasonCn: "대표 개인 계좌", changeRequestedAt: "2026-12-20T10:00:00", changeReasonCn: "첫 등록" });
  expect(page.url()).not.toContain("101234");
});

test("확인: 등록 번호와 대금이 보이지 않고, 틀리면 들은 번호만 비운다", async ({ page }) => {
  const s = await open(page, CHECK, [row()]);
  await page.route("**/api/admin/suppliers?*", (r) => json(r, { page: 1, size: 20, totalCnt: 0, items: [] }));
  await page.goto(`${ADMIN}/suppliers`);
  await page.getByRole("link", { name: /계좌 확인/ }).click();
  await expect(page.getByRole("link", { name: "협력사 대금" })).toHaveCount(0);
  await page.getByRole("button", { name: "한빛어패럴 확인하기" }).click();
  const d = dialog(page, "계좌 확인"), go = d.getByRole("button", { name: "확인", exact: true });
  await expect(d).toContainText("등록한 번호는 여기에 보이지 않습니다.");
  await pick(page, "확인 방법", "전화");
  await pick(page, "연락처를 찾은 곳", "저장된 담당자");
  await pick(page, "전화한 담당자", /김대표/);
  await d.getByLabel("협력사가 불러 준 계좌번호").fill("00000000109999");
  await expect(go).toBeDisabled();
  await d.getByLabel("확인한 내용 (필수)").fill("대표가 직접 불러 줌");
  s.fail = { status: 409, body: { code: "SUPPLIER_BANK_ACCOUNT_NUMBER_MISMATCH", detail: "번호가 다릅니다. 4번 더 틀리면 반려됩니다.", triesLeft: 4 } };
  await go.click();
  await expect(d.getByRole("alert")).toContainText("4번 더 틀리면");
  await expect(d.getByLabel("협력사가 불러 준 계좌번호")).toHaveValue("");
  await expect(d.getByLabel("확인한 내용 (필수)")).toHaveValue("대표가 직접 불러 줌");
  s.fail = null;
  await d.getByLabel("협력사가 불러 준 계좌번호").fill("00000000101234");
  await clean(page);
  await go.click();
  await expect(page.getByRole("status").first()).toContainText("계좌를 확인했습니다.");
  expect(s.sent[1]).toEqual({ path: "verify", body: { rowVer: 1, verification: { heardAccountNumber: "00000000101234", verificationMethodCd: "PHONE", verificationContactSourceCd: "SUPPLIER_CONTACT", contactIndex: 0, contactNo: null, contactConfirmedAt: null, verificationResultCn: "대표가 직접 불러 줌" } } });
});

test("승인: 확인한 내용과 앞 버전이 끝나는 것을 보고, 멈추면 지급이 막힌다고 알린다", async ({ page }) => {
  const before = row({ ...VERIFIED, supplierBankAccountId: 10, accountVer: 1, supplierBankAccountStatusCd: "APPROVED", applyStartAt: "2026-01-05T10:00:00" });
  const s = await open(page, APPROVE, [row({ ...VERIFIED, sharedYn: "Y" }), before]);
  await page.goto(`${ADMIN}/supplier-bank-accounts`);
  await expect(page.getByRole("button", { name: "계좌 등록" })).toHaveCount(0);
  await expect(page.getByText("다른 협력사와 같은 번호")).toBeVisible();
  await page.getByRole("button", { name: "한빛어패럴 계좌 1 버전 1 멈추기" }).click();
  await expect(dialog(page, "계좌 멈추기")).toContainText("승인과 송금 시작이 바로 막힙니다.");
  await dialog(page, "계좌 멈추기").getByRole("button", { name: "취소" }).click();
  await page.getByRole("button", { name: "한빛어패럴 계좌 1 버전 2 승인" }).click();
  const d = dialog(page, "계좌 승인");
  for (const t of ["대표가 직접 불러 줌", "김생산", "지금 쓰는 버전 1은 바로 끝납니다.", "다른 협력사가 같은 번호를 쓰고 있습니다."]) await expect(d).toContainText(t);
  await clean(page);
  await d.getByRole("button", { name: "승인", exact: true }).click();
  await expect(page.getByRole("status").first()).toContainText("계좌를 승인했습니다.");
  expect(s.sent).toEqual([{ path: "approve", body: { rowVer: 2 } }]);
  expect(await page.evaluate(() => document.documentElement.scrollWidth - document.documentElement.clientWidth)).toBeLessThanOrEqual(0);
});

test("승인한 뒤 바뀐 계좌: 값은 보이지 않고, 멈춘 뒤 같은 계좌의 새 버전으로 다시 확인받는다 (WC-457 A)", async ({ page }) => {
  const bad = { ...VERIFIED, supplierBankAccountId: 11, accountVer: 1, supplierBankAccountStatusCd: "APPROVED", currencyCd: "USD", proofFailed: true };
  const s = await open(page, REGISTER, [row(bad)]);
  await page.goto(`${ADMIN}/supplier-bank-accounts`);
  await expect(page.getByRole("alert")).toContainText("이 계좌로 가는 지급은 모두 막혔습니다.");
  await expect(page.getByRole("region", { name: "지급 계좌 목록" })).toContainText("승인한 내용과 다름");
  await expect(page.getByRole("button", { name: /새 버전 등록$/ })).toHaveCount(0);   // 먼저 멈춘다
  await clean(page);
  s.rows = [row({ ...bad, supplierBankAccountStatusCd: "SUSPENDED", proofFailed: false })];
  await page.reload();
  await page.getByRole("button", { name: "한빛어패럴 계좌 1 버전 1 새 버전 등록" }).click();
  const d = dialog(page, "계좌 등록");
  await expect(d.getByRole("combobox", { name: "협력사" })).toContainText("한빛어패럴");
  await expect(d.getByRole("combobox", { name: "어느 계좌" })).toContainText("계좌 1의 새 버전");
  await expect(d.getByRole("combobox", { name: "통화" })).toBeDisabled();
  await expect(d.getByLabel("계좌번호")).toHaveValue("");   // 바뀐 번호를 가져오지 않는다
  await clean(page);
});
