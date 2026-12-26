import { expect, test } from "@playwright/test";
import { ADMIN, adminSession, json } from "./lib";

for(const changed of [false,true]) test(`다른 탭 로그인 알림 뒤 ${changed?"다른 관리자 화면 폐기":"같은 관리자 작성 유지"}`,async({page,context})=>{
  await adminSession(page,[]);
  let id=1;
  const me=()=>({adminUserId:id,loginId:`admin${id}`,adminNm:`관리자${id}`,stage:"ACTIVE",permissions:[],warehouseScopes:[]});
  await context.route("**/api/admin/me",r=>json(r,me()));
  // 페이지별 기존 /me보다 이 응답이 우선하도록 덮는다.
  await page.route("**/api/admin/me",r=>json(r,me()));
  await page.goto(ADMIN);
  await page.getByRole("button",{name:"AI 도우미"}).click();
  const input=page.getByRole("textbox",{name:"질문"});
  await input.fill("앞 탭 미전송 메모");
  const other=await context.newPage();
  await other.goto(ADMIN);
  id=changed?2:1;
  await other.evaluate(()=>localStorage.setItem("adminSessionChanged",crypto.randomUUID()));
  if(changed){
    await expect(page.getByRole("textbox",{name:"질문"})).toHaveCount(0);
    await expect(page.getByRole("banner").getByText("관리자2",{exact:false})).toBeVisible();
  }else await expect(input).toHaveValue("앞 탭 미전송 메모");
  const signal=await other.evaluate(()=>localStorage.getItem("adminSessionChanged"));
  expect(signal).toMatch(/^[0-9a-f-]{36}$/);
  await other.close();
});

test("알림을 놓쳐도 다시 보이는 탭은 현재 관리자를 확인한다",async({page,context})=>{
  await adminSession(page,[]);
  let id=1;
  await page.route("**/api/admin/me",r=>json(r,{adminUserId:id,loginId:`a${id}`,adminNm:`관리자${id}`,stage:"ACTIVE",permissions:[],warehouseScopes:[]}));
  await page.goto(ADMIN);
  await page.getByRole("button",{name:"AI 도우미"}).click();
  await page.getByRole("textbox",{name:"질문"}).fill("이전 관리자 메모");
  const other=await context.newPage();await other.goto(ADMIN);await other.bringToFront();
  id=2;
  await page.bringToFront();
  // 자동화 환경에서 가시성 전환이 생기지 않는 경우에도 같은 브라우저 이벤트로 확인한다.
  await page.evaluate(()=>window.dispatchEvent(new Event("focus")));
  await expect(page.getByRole("textbox",{name:"질문"})).toHaveCount(0);
  await other.close();
});
