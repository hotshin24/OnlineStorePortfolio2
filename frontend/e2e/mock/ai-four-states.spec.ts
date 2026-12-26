import { expect, test } from "@playwright/test";
import { ADMIN, CUSTOMER, adminSession, memberSession, json, fakeAi, running, ok } from "./lib";

for (const [status, message] of [[503,"서버"],[403,"권한"],[404,"연결"]] as const) {
  test(`설계 문서 목록 조회 ${status}를 준비 안 됨으로 바꾸지 않는다`,async({page})=>{
    await adminSession(page,[],[],status);
    await page.goto(`${ADMIN}/ai/docs`);
    await expect(page.getByRole("alert")).toContainText(message);
    await expect(page.getByText("이 도우미를 쓸 권한이 없거나 아직 준비되지 않았습니다.")).toHaveCount(0);
  });
}

test("설계 문서 목록 읽는 중과 서버에서 꺼 둔 상태를 구분한다",async({page})=>{
  await adminSession(page,[],[]);
  let release!:()=>void;
  const wait=new Promise<void>(resolve=>{release=resolve;});
  await page.route("**/api/admin/ai/agents",async r=>{await wait;await json(r,[]);});
  await page.goto(`${ADMIN}/ai/docs`);
  await expect(page.getByRole("status")).toBeVisible();
  release();
  await expect(page.getByText("이 도우미를 쓸 권한이 없거나 서버에서 사용을 중지했습니다.")).toBeVisible();
});

test("관리자 옆 창은 읽는 중·빈 대화·권한 회수 안내를 구분한다",async({page})=>{
  await adminSession(page,[]);
  await fakeAi(page,"admin",[running,ok(null,{failure:{code:"NOT_PERMITTED",message:"권한이 바뀌어 이 답을 볼 수 없습니다."}})]);
  await page.goto(ADMIN);
  await page.getByRole("button",{name:"AI 도우미"}).click();
  await expect(page.getByRole("button",{name:"보내기",exact:true})).toBeDisabled();
  await page.getByRole("textbox",{name:"질문"}).fill("현황 확인");
  await page.getByRole("button",{name:"보내기",exact:true}).click();
  await expect(page.getByRole("status").filter({hasText:"재고를 읽는 중"})).toBeVisible();
  await expect(page.getByRole("alert")).toContainText("권한이 바뀌어 이 답을 볼 수 없습니다.");
});

test("상품 찾기 서버 오류는 성공 답이나 상품 0건으로 표시하지 않는다",async({page})=>{
  await memberSession(page);
  await page.route("**/api/members/ai/runs",r=>json(r,{code:"AI_UNAVAILABLE"},503));
  await page.goto(CUSTOMER);
  // 기존 화면 시험과 같은 AI Studio 진입 부품을 사용한다.
  const {openStudio}=await import("../lib/ui");
  await openStudio(page);
  await page.getByRole("button",{name:/A warm wool coat/}).click();
  await expect(page.getByRole("dialog", { name: "AI Studio" }).getByRole("alert")).toBeVisible();
  await expect(page.getByRole("article",{name:"AI answer"})).toHaveCount(0);
});
