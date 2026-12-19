import { request } from "@playwright/test";
import { existsSync, mkdirSync } from "node:fs";
import { dirname } from "node:path";
import { Admin, adminLogin } from "./admin";
import { ADMIN_PASSWORD, ADMIN_STATE, BACKEND } from "./env";

// 전역 준비: 최고 관리자 세션을 한 번 만들어 둔다 (데이터 만들기·관리자 화면 테스트가 함께 씀, IM-849 A).
// 2차 인증 번호 다시 보내기가 60초 간격(SY-17 A)이라, 저장해 둔 세션이 아직 살아 있으면 다시 로그인하지 않는다.
export default async function globalSetup() {
  await login();
  // 알림 결과 조회 대기를 최소 1분으로 (계약 서면 교부를 기다리는 테스트가 짧아지게, 허용 범위 1~60분)
  const a = await Admin.open();
  await a.setPolicy("NOTIFICATION_POLICY", "RESULT_INQUIRY_WAIT", "1");
  await a.close();
}

async function login() {
  if (existsSync(ADMIN_STATE)) {
    const saved = await request.newContext({ storageState: ADMIN_STATE });
    const me = await saved.get(`${BACKEND}/api/admin/me`);
    await saved.dispose();
    if (me.ok()) return;
  }
  const ctx = await request.newContext();
  await adminLogin(ctx, "admin.root", ADMIN_PASSWORD);
  mkdirSync(dirname(ADMIN_STATE), { recursive: true });
  await ctx.storageState({ path: ADMIN_STATE });
  await ctx.dispose();
}
