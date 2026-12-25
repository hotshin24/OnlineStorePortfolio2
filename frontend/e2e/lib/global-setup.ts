import { request } from "@playwright/test";
import { existsSync, mkdirSync } from "node:fs";
import { dirname } from "node:path";
import { Admin, adminLogin } from "./admin";
import { ADMIN_PASSWORD, ADMIN_STATE, BACKEND, MD_STATE, SECOND_STATE } from "./env";

// 전역 준비: 최고 관리자 세션을 한 번 만들어 둔다 (데이터 만들기·관리자 화면 테스트가 함께 씀, IM-849 A).
// 2차 인증 번호 다시 보내기가 60초 간격(SY-17 A)이라, 저장해 둔 세션이 아직 살아 있으면 다시 로그인하지 않는다.
export default async function globalSetup() {
  await login("admin.root", ADMIN_STATE);
  // 요청자 ≠ 승인자인 처리(검수·가격 결재·컬러 승인)의 요청 쪽 (4단계)
  await login("md.kim", MD_STATE);
  if (process.env.NEXT_PUBLIC_EXHIBITIONS === "on") await login("admin.second", SECOND_STATE);
  // 알림 결과 조회 대기를 최소 1분으로 (계약 서면 교부를 기다리는 테스트가 짧아지게, 허용 범위 1~60분)
  const a = await Admin.open();
  await a.setPolicy("NOTIFICATION_POLICY", "RESULT_INQUIRY_WAIT", "1");
  await a.close();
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
