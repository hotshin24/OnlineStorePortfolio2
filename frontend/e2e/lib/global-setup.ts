import { request } from "@playwright/test";
import { existsSync, mkdirSync } from "node:fs";
import { dirname } from "node:path";
import { Admin, adminLogin } from "./admin";
import { ADMIN_PASSWORD, ADMIN_STATE, BACKEND, MD_STATE, QA_STATE, SECOND_STATE } from "./env";

// 전역 준비: 최고 관리자 세션을 한 번 만들어 둔다 (데이터 만들기·관리자 화면 테스트가 함께 씀, IM-849 A).
// 2차 인증 번호 다시 보내기가 60초 간격(SY-17 A)이라, 저장해 둔 세션이 아직 살아 있으면 다시 로그인하지 않는다.
export default async function globalSetup() {
  await login("admin.root", ADMIN_STATE);
  const setup = await Admin.open();
  await prepareLiveRoles(setup);
  await setup.close();
  // 요청자 ≠ 승인자인 처리(검수·가격 결재·컬러 승인)의 요청 쪽 (4단계)
  await login("md.kim", MD_STATE);
  await login("qa.park", QA_STATE);
  if (process.env.NEXT_PUBLIC_EXHIBITIONS === "on") await login("admin.second", SECOND_STATE);
  // 알림 결과 조회 대기를 최소 1분으로 (계약 서면 교부를 기다리는 테스트가 짧아지게, 허용 범위 1~60분)
  const a = await Admin.open();
  await a.setPolicy("NOTIFICATION_POLICY", "RESULT_INQUIRY_WAIT", "1");
  await secondSuperAdmin(a);
  await prepareImportRates(a);
  await a.close();
}

/** 다른 시험이 쓰지 않는 데모 관리자 이정민(plan.lee)을 두 번째 최고 관리자로. 이미 준 것은 다시 주지 않는다 */
async function secondSuperAdmin(a: Admin) {
  type Grant = { revokedAt?: string | null; roleCd?: string; scopeTypeCd?: string; allTargetYn?: string };
  const id = (await a.call<{ adminUserId: number; loginId: string }[]>("GET", "/api/admin/admin-users")).find((u) => u.loginId === "plan.lee")!.adminUserId;
  const has = await a.call<{ roles: Grant[]; scopes: Grant[] }>("GET", `/api/admin/admin-users/${id}`);
  const why = { reasonCd: "TEMPORARY_DUTY", reasonCn: "화면 테스트의 두 번째 최고 관리자" };
  if (!has.roles.some((r) => r.roleCd === "SUPER_ADMIN" && !r.revokedAt)) {
    const { roles } = await a.call<{ roles: { adminRoleId: number; roleCd: string }[] }>("GET", "/api/admin/admin-users/options");
    await a.call("POST", `/api/admin/admin-users/${id}/roles`, { adminRoleId: roles.find((r) => r.roleCd === "SUPER_ADMIN")!.adminRoleId, ...why });
  }
  if (!has.scopes.some((s) => s.scopeTypeCd === "WAREHOUSE" && s.allTargetYn === "Y" && !s.revokedAt))
    await a.call("POST", `/api/admin/admin-users/${id}/scopes`, { scopeTypeCd: "WAREHOUSE", allTargetYn: "Y", ...why });
  await login("plan.lee", SECOND_STATE);
}

async function login(loginId: string, state: string) {
  if (existsSync(state)) {
    const saved = await request.newContext({ storageState: state });
    const me = await saved.get(`${BACKEND}/api/admin/me`);
    await saved.dispose();
    if (me.ok()) return;
  }
  const ctx = await request.newContext();
  await adminLogin(ctx, loginId, ADMIN_PASSWORD);
  mkdirSync(dirname(state), { recursive: true });
  await ctx.storageState({ path: state });
  await ctx.dispose();
}

async function prepareLiveRoles(a: Admin) {
  const users = await a.call<{ adminUserId: number; loginId: string }[]>("GET", "/api/admin/admin-users");
  const { roles } = await a.call<{ roles: { adminRoleId: number; roleCd: string }[] }>("GET", "/api/admin/admin-users/options");
  for (const [loginId, needed] of [["md.kim", ["PRODUCTION", "FINANCE"]], ["qa.park", ["PRODUCTION"]]] as const) {
    const user = users.find(x => x.loginId === loginId);
    if (!user) throw new Error(`시험 관리자 없음 ${loginId}`);
    const d = await a.call<{ roles: { roleCd: string; revokedAt: string | null }[] }>("GET", `/api/admin/admin-users/${user.adminUserId}`);
    for (const roleCd of needed) if (!d.roles.some(x => x.roleCd === roleCd && !x.revokedAt)) {
      const role = roles.find(x => x.roleCd === roleCd);
      if (!role) throw new Error(`시험 역할 없음 ${roleCd}`);
      await a.call("POST", `/api/admin/admin-users/${user.adminUserId}/roles`, { adminRoleId: role.adminRoleId, validFromAt: null, validToAt: null, reasonCd: "TEMPORARY_DUTY", reasonCn: "실서버 화면 시험 준비" });
    }
  }
}

/** 매 실행의 날짜를 쓰는 합성 환율 자료. 등록자와 확인자는 다르다. */
async function prepareImportRates(a: Admin) {
  const today = new Date(Date.now() + 9 * 3600_000).toISOString().slice(0, 10);
  const md = await Admin.open(MD_STATE);
  try {
    const root = await a.call<{ adminUserId: number }>("GET", "/api/admin/me");
    for (const typeCd of ["BASE_RATE", "CUSTOMS_RATE"]) {
      const p = await a.call<{ items: { exchangeRateId: number; stateCd: string; createdByAdminUserId: number }[] }>("GET", `/api/admin/exchange-rates?currencyCd=USD&typeCd=${typeCd}&from=${today}&to=${today}`);
      if (p.items.some(x => x.stateCd === "IN_USE")) continue;
      const pending = p.items.find(x => x.stateCd === "UNVERIFIED");
      if (pending) {
        const reviewer = pending.createdByAdminUserId === root.adminUserId ? md : a;
        await reviewer.call("POST", `/api/admin/exchange-rates/${pending.exchangeRateId}/verify`, {});
      } else {
        const r = await md.call<{ exchangeRateId: number }>("POST", "/api/admin/exchange-rates", { currencyCd: "USD", exchangeRateTypeCd: typeCd, applyStartDt: today, applyEndDt: today, rateNoticeDt: today, exchangeRateVal: 1400 });
        await a.call("POST", `/api/admin/exchange-rates/${r.exchangeRateId}/verify`, {});
      }
    }
  } finally { await md.close(); }
}
