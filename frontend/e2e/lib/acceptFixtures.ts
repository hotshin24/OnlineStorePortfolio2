import { request } from "@playwright/test";
import { execFileSync } from "node:child_process";
import { resolve } from "node:path";
import { BACKEND } from "./env";
import { newMember } from "./member";

/** accept의 db.sh가 방금 만든 로컬 DB에만 합성 자료를 넣는다. 공유 사이트에서는 호출 금지. */
export async function prepareAcceptFixtures() {
  if (process.env.E2E_PREPARE_ACCEPT_FIXTURES !== "true") return;
  if (process.env.CI !== "true" || process.env.BACKEND_URL !== BACKEND || !process.env.E2E_DB_CONTAINER)
    throw new Error("accept 자료 준비는 CI의 새 로컬 DB에서만 허용됩니다.");
  const ctx = await request.newContext({ baseURL: BACKEND });
  try {
    const member = await newMember(ctx);
    execFileSync("bash", [resolve(__dirname, "../scripts/accept-fixtures.sh"), member.memberNo], { stdio: "inherit" });
    // 전역 준비가 설정한 환경 변수는 Playwright 시험 worker에도 전달된다.
    process.env.E2E_EMPLOYEE_MEMBER_NO = member.memberNo;
    process.env.E2E_EMPLOYEE_MEMBER_NO_CHROMIUM = member.memberNo;
  } finally { await ctx.dispose(); }
}
