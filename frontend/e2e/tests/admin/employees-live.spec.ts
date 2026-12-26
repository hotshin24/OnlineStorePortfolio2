import { test,expect,dialog,secondAdmin } from "../../lib/adminFixtures";
// 검수 DB의 현재 임직원 한 명을 사용한다. 확인을 반려해 자격을 보존한다.
test("임직원: 회원 이력 찾기 → 타 관리자 확인 요청 반려 → 상태 확인", async({page,admin,browserName})=>{
 // 서버가 지원하는 임직원 필터·자격 데이터는 계약 확인 후 검수 환경 변수로 전달한다.
 const memberNo=process.env[`E2E_EMPLOYEE_MEMBER_NO_${browserName.toUpperCase()}`] ?? process.env.E2E_EMPLOYEE_MEMBER_NO;
 expect(memberNo,"E2E_EMPLOYEE_MEMBER_NO에 현재 임직원인 독립 시험 회원을 지정하세요").toBeTruthy();
 const other=await secondAdmin();await other.call("POST",`/api/admin/members/${memberNo}/employee/review`,{reasonCd:"ADMIN_REVOKED",reason:"독립 테스트 확인 요청",evidence:"테스트 계정 확인"});await other.close();
 await page.goto("/members/employees");await page.getByLabel("회원번호",{exact:true}).fill(memberNo!);await page.getByRole("button",{name:"회원 이력 찾기"}).click();await page.locator("tbody tr").filter({hasText:"확인 중"}).getByRole("button").first().click();await page.getByRole("button",{name:"자격 취소 반려",exact:true}).click();
 const d=dialog(page,"임직원 자격 취소 반려");await d.getByLabel("처리 사유",{exact:true}).fill("테스트 확인 완료, 자격 유지");await d.getByRole("checkbox").check();await d.getByRole("button",{name:"확인 처리"}).click();await expect(d).toBeHidden();await expect(page.getByRole("region",{name:"임직원 자격 상세"})).toContainText("REJECTED");
 const rows=await admin.call<{terminationStatusCd:string;decisionReasonCn:string}[]>("GET",`/api/admin/members/${memberNo}/employee-terminations`);expect(rows.some(r=>r.terminationStatusCd==="REJECTED" && r.decisionReasonCn==="테스트 확인 완료, 자격 유지")).toBe(true);
});
