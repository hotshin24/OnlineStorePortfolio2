import { request } from "@playwright/test";
import { execFileSync } from "node:child_process";
import { BACKEND } from "./env";
import { newMember } from "./member";

/** 검수 실행 파일은 표준 입력 SQL을 적용한다. 접속 정보는 도구 밖에서 관리한다. */
export async function prepareEmployeeFixtures() {
  const runner = process.env.E2E_EMPLOYEE_FIXTURE_RUNNER;
  if (!runner) return; // 로컬 CI는 prepareAcceptFixtures가 담당한다.
  for (const browser of ["CHROMIUM", "FIREFOX", "WEBKIT"]) {
    const ctx = await request.newContext({ baseURL: BACKEND });
    try {
      const m = await newMember(ctx);
      if (!/^[a-zA-Z0-9_-]+$/.test(m.memberNo)) throw new Error("임직원 자료 회원번호 형식 오류");
      execFileSync(runner, [], { input: `
UPDATE MBR_MEMBER_ELIGIBILITY e JOIN MBR_MEMBER m ON m.MEMBER_ID=e.MEMBER_ID
SET e.EMPLOYEE_YN='Y', e.EMPLOYEE_VERIFIED_AT=NOW(6),
 e.EMPLOYEE_REVERIFICATION_DUE_DT=DATE_ADD(CURRENT_DATE, INTERVAL 1 YEAR),
 e.EMPLOYEE_COMPANY_EMAIL_HASH=UNHEX(SHA2(CONCAT('e2e-employee-',m.MEMBER_NO),256))
WHERE m.MEMBER_NO='${m.memberNo}' AND m.CREATED_AT>=DATE_SUB(NOW(), INTERVAL 5 MINUTE) AND e.EMPLOYEE_YN='N';
`, stdio: ["pipe", "ignore", "inherit"] });
      const response = await ctx.get("/api/members/me/employee", { headers: { Authorization: `Bearer ${m.token}`, "X-Sales-Channel": "PC" } });
      if (!response.ok() || !(await response.json()).employee) throw new Error(`임직원 자료 준비 실패 ${browser}`);
      process.env[`E2E_EMPLOYEE_MEMBER_NO_${browser}`] = m.memberNo;
    } finally { await ctx.dispose(); }
  }
}
