import { request } from "@playwright/test";
import { execFileSync } from "node:child_process";
import { resolve } from "node:path";
import { BACKEND } from "./env";
import { buyableSku, H, newMember, placeOrder } from "./member";
import { Admin } from "./admin";
import { ADMIN_PASSWORD } from "./env";

/** accept의 db.sh가 방금 만든 로컬 DB에만 합성 자료를 넣는다. 공유 사이트에서는 호출 금지. */
export async function prepareAcceptFixtures() {
  if (process.env.E2E_PREPARE_ACCEPT_FIXTURES !== "true") return;
  if (process.env.CI !== "true" || process.env.BACKEND_URL !== BACKEND || !process.env.E2E_DB_CONTAINER)
    throw new Error("accept 자료 준비는 CI의 새 로컬 DB에서만 허용됩니다.");
  if (!["127.0.0.1", "localhost"].includes(new URL(BACKEND).hostname))
    throw new Error("accept 자료 준비는 로컬 백엔드만 허용됩니다.");
  const runner = resolve(__dirname, "../scripts/accept-fixtures.sh");
  execFileSync("bash", [runner, "--check"], { stdio: "inherit" });
  const ctx = await request.newContext({ baseURL: BACKEND });
  try {
    const member = await newMember(ctx);
    const admin = await Admin.open();
    const accounts: { loginId: string; password: string }[] = [];
    const ids: number[] = [];
    try {
      const { roles } = await admin.call<{ roles: { adminRoleId: number; roleCd: string }[] }>("GET", "/api/admin/admin-users/options");
      const role = roles.find(r => r.roleCd === "SUPER_ADMIN");
      if (!role) throw new Error("accept 전용 관리자 역할 없음");
      // 전용 계정에는 로그인하지 않는다. 첫 MFA에 재전송 제한이 생기지 않는다.
      for (const n of [1, 2]) {
        const loginId = `accept.session.${n}`;
        const user = await admin.call<{ adminUserId: number }>("POST", "/api/admin/admin-users", {
          loginId, employeeNo: `ACCEPT_SESSION_${n}`, adminNm: `시험 관리자 ${n}`,
          mobilePhone: `0108390290${n}`, email: null,
          roles: [{ adminRoleId: role.adminRoleId, validFromAt: null, validToAt: null }],
          scopes: ["WAREHOUSE", "BRAND"].map(scopeTypeCd => ({ scopeTypeCd, allTargetYn: "Y" })),
          reasonCd: "OTHER", reasonCn: "accept 새 DB 전용 세션 시험",
        });
        ids.push(user.adminUserId);
        accounts.push({ loginId, password: ADMIN_PASSWORD });
      }
    } finally { await admin.close(); }
    if (ids.some(id => !Number.isSafeInteger(id) || id <= 0)) throw new Error("accept 관리자 ID 오류");
    const orderMember = await newMember(ctx);
    const sku = await buyableSku(ctx);
    const orderNo = await placeOrder(ctx, orderMember, sku.skuId);
    const output = execFileSync("bash", [runner, member.memberNo, ...ids.map(String)], { encoding: "utf8", stdio: ["ignore", "pipe", "inherit"] });
    const limited = JSON.parse(output.trim());
    if (!Array.isArray(limited) || !["SINGLE", "SET"].every(type => limited.some(x => x.type === type)))
      throw new Error("accept F007 자료: 구매 가능한 SINGLE/SET 한도 SKU가 모두 필요합니다");
    for (const item of limited) {
      const response = await ctx.get(`/api/products/${item.styleNo}`, { headers: H });
      if (!response.ok()) throw new Error("accept F007 상품 상세 조회 실패");
      const detail = await response.json();
      const chosen = detail.colors?.flatMap((color: { skus: { skuId: number; purchasable: boolean; soldOut: boolean; perOrderLimitQty: number }[] }) => color.skus)
        .find((candidate: { skuId: number }) => candidate.skuId === item.skuId);
      if (!chosen?.purchasable || chosen.soldOut || chosen.perOrderLimitQty !== 2 || detail.perOrderLimitQty !== 2)
        throw new Error(`accept F007 상품 준비 실패 ${item.type}`);
    }
    const employee = await ctx.get("/api/members/me/employee", { headers: { ...H, Authorization: `Bearer ${member.token}` } });
    if (!employee.ok() || !(await employee.json()).employee) throw new Error("accept 임직원 자료 준비 실패");
    const verifier = await Admin.open();
    try {
      for (const [to, missing] of [["2000-01-01", 0], ["2000-01-02", 1]] as const) {
        const data = await verifier.call<{ rows: unknown[]; coverage: { missingDates: string[] } }>("GET", `/api/admin/stats/sales?from=2000-01-01&to=${to}`);
        if (!data.rows.length || data.coverage.missingDates.length !== missing)
          throw new Error("accept 통계 집계/누락 기간 준비 실패");
      }
    } finally { await verifier.close(); }
    process.env.E2E_F007_LIMITED_SKUS = JSON.stringify(limited);
    process.env.E2E_SESSION_COVERAGE_DEMOS = JSON.stringify({
      "admin-chromium": { first: accounts[0], second: accounts[1], orderNo,
        covered: { from: "2000-01-01", to: "2000-01-01" },
        missing: { from: "2000-01-01", to: "2000-01-02" } },
    });
    // 전역 준비가 설정한 환경 변수는 Playwright 시험 worker에도 전달된다.
    process.env.E2E_EMPLOYEE_MEMBER_NO = member.memberNo;
    process.env.E2E_EMPLOYEE_MEMBER_NO_CHROMIUM = member.memberNo;
  } finally { await ctx.dispose(); }
}
