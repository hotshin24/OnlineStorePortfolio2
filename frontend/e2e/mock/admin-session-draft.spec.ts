import { expect, test } from "@playwright/test";
import { ADMIN, adminSession, json } from "./lib";

for (const other of [false, true]) test(`관리자 재로그인 후 미전송 글 ${other ? "다른 계정이면 폐기" : "같은 계정이면 유지"}`, async ({ page }) => {
  await page.setViewportSize({ width: 390, height: 844 });
  await adminSession(page, []);
  await page.goto(ADMIN);
  await page.getByRole("button", { name: "AI 도우미" }).click();
  const text = "아직 보내지 않은 긴 업무 메모";
  await page.getByRole("textbox", { name: "질문" }).fill(text);
  let authenticated = false;
  await page.route("**/api/admin/me", r => json(r, authenticated ? {
    adminUserId: other ? 2 : 1, loginId: "admin.root", adminNm: "시험", stage: "ACTIVE", permissions: [], warehouseScopes: [],
  } : { code: "UNAUTHORIZED" }, authenticated ? 200 : 401));
  await page.route("**/api/admin/auth/login", r => json(r, { passwordChangeRequired: false }));
  await page.route("**/api/admin/auth/mfa/send", r => json(r, {}));
  await page.route("**/api/admin/auth/mfa", r => { authenticated = true; return json(r, {}); });
  await page.evaluate(() => window.dispatchEvent(new Event("admin-session-expired")));
  const dialog = page.getByRole("dialog", { name: "다시 로그인" });
  await expect(dialog).toBeVisible();
  await dialog.getByLabel("로그인 ID").fill("admin.root");
  await dialog.getByLabel("비밀번호", { exact: true }).fill("test-password");
  await dialog.getByRole("button", { name: "로그인", exact: true }).click();
  await dialog.getByLabel("인증번호", { exact: true }).fill("123456");
  await dialog.getByRole("button", { name: "확인", exact: true }).click();
  await expect(dialog).toHaveCount(0);
  if (other) await expect(page.getByRole("textbox", { name: "질문" })).toHaveCount(0);
  else await expect(page.getByRole("textbox", { name: "질문" })).toHaveValue(text);
  const stored = await page.evaluate(() => [...Object.values(localStorage), ...Object.values(sessionStorage)].join("\n"));
  expect(stored).not.toContain(text);
});

for (const held of [false, true]) test(`처리 창의 401 위에 재로그인 창이 뜬다 (${held ? "보류 해제" : "보류 걸기"})`, async ({ page }) => {
  await adminSession(page, ["ORD_ORDER:READ", "ORD_ORDER:WRITE"], []);
  await page.addInitScript(() => { localStorage.setItem("adminAccessReasonOwner", "1"); sessionStorage.setItem("adminAccessReason", JSON.stringify({ code:"CUSTOMER_INQUIRY",desc:"",adminUserId:1 })); });
  await page.route("**/api/admin/orders/SESSIONTEST**", r => r.request().method() === "GET" ? json(r, {
    order:{ ORDER_ID:1, ORDER_NO:"SESSIONTEST",ORDER_STATUS_CD:"PAID",ROW_VER:1,HOLD_YN:held?"Y":"N" },items:[],payments:[],refunds:[],shipmentRequests:[],shipments:[],waybills:[],itemStatusHists:[],
  }) : json(r,{code:"UNAUTHORIZED"},401));
  await page.goto(`${ADMIN}/orders/SESSIONTEST`);
  await page.route("**/api/admin/me",r=>json(r,{code:"UNAUTHORIZED"},401));
  await page.getByRole("button",{name:held?"보류 해제":"보류 걸기",exact:true}).click();
  const work=page.getByRole("dialog").first();
  await work.getByLabel(/메모/).fill("작성 중 메모");
  const combo=work.getByRole("combobox").first(); await combo.click();
  await page.getByRole("option").nth(1).click();
  await work.locator("form").evaluate(el=>(el as HTMLFormElement).requestSubmit());
  const login=page.getByRole("dialog",{name:"다시 로그인"});
  await expect(login).toBeVisible();
  expect(await login.evaluate(el=>el.matches(":modal"))).toBe(true);
  await page.keyboard.press("Escape");
  await expect(login).toBeVisible();
  await expect(login.getByLabel("로그인 ID")).toBeFocused();
  await expect(page.locator("[inert]")).toHaveCount(1);
  let authenticated=false;
  await page.route("**/api/admin/me",r=>json(r,authenticated?{adminUserId:1,loginId:"admin.root",adminNm:"시험",stage:"ACTIVE",permissions:["ORD_ORDER:READ","ORD_ORDER:WRITE"],warehouseScopes:[]}:{code:"UNAUTHORIZED"},authenticated?200:401));
  await page.route("**/api/admin/auth/login",r=>json(r,{passwordChangeRequired:false}));
  await page.route("**/api/admin/auth/mfa",r=>{authenticated=true;return json(r,{});});
  await login.getByLabel("로그인 ID").fill("admin.root");
  await login.getByLabel("비밀번호",{exact:true}).fill("password");
  await login.getByRole("button",{name:"로그인",exact:true}).click();
  await login.getByLabel("인증번호").fill("123456");
  await login.getByRole("button",{name:"확인",exact:true}).click();
  await expect(login).toHaveCount(0);
  await expect(work.getByLabel(/메모/)).toHaveValue("작성 중 메모");
  await expect.poll(()=>page.evaluate(()=>JSON.parse(sessionStorage.getItem("adminAccessReason")??"null")?.adminUserId)).toBe(1);
});

test("조회 사유는 다른 관리자 로그인 후 머리글에 남지 않는다",async({page})=>{
  await adminSession(page, ["ORD_ORDER:READ"], []);
  await page.addInitScript(()=>{localStorage.setItem("adminAccessReasonOwner","2");sessionStorage.setItem("adminAccessReason",JSON.stringify({code:"OTHER",desc:"앞 관리자 사유",adminUserId:2}));});
  const headers:Record<string,string>[]=[];
  await page.route("**/api/admin/orders?*",r=>{headers.push(r.request().headers());return json(r,{items:[],page:1,size:50,totalCnt:0});});
  await page.goto(`${ADMIN}/orders`);
  await expect(page.getByRole("combobox",{name:/열람 사유/})).toContainText("고르세요");
  expect(headers.every(h=>h['x-access-reason-desc']!==encodeURIComponent('앞 관리자 사유'))).toBe(true);
  await expect.poll(()=>page.evaluate(()=>sessionStorage.getItem('adminAccessReason'))).toBeNull();
});


test("좁은 화면 AI 도우미의 직접 요청 401도 최상위 재로그인으로 처리한다",async({page})=>{
  await page.setViewportSize({width:390,height:844});
  await adminSession(page,[]);
  await page.goto(ADMIN);
  await page.getByRole("button",{name:"AI 도우미"}).click();
  await page.getByRole("textbox",{name:"질문"}).fill("작성한 질문");
  await page.route("**/api/admin/me",r=>json(r,{code:"UNAUTHORIZED"},401));
  await page.route("**/api/admin/ai/runs",r=>json(r,{code:"UNAUTHORIZED"},401));
  await page.getByRole("button",{name:"보내기",exact:true}).click();
  const login=page.getByRole("dialog",{name:"다시 로그인"});
  await expect(login).toBeVisible();
  expect(await login.evaluate(e=>e.matches(":modal"))).toBe(true);
  await page.keyboard.press("Escape");
  await expect(login).toBeVisible();
});

test("로그아웃을 시작하면 조회 사유를 즉시 지운다",async({page})=>{
  await adminSession(page,[],[]);
  await page.addInitScript(()=>{localStorage.setItem("adminAccessReasonOwner","1");sessionStorage.setItem("adminAccessReason",JSON.stringify({code:"OTHER",desc:"현재 계정 사유",adminUserId:1}));});
  await page.route("**/api/admin/auth/logout",r=>json(r,{},204));
  await page.goto(ADMIN);
  await page.getByRole("button",{name:"로그아웃"}).click();
  await expect.poll(()=>page.evaluate(()=>sessionStorage.getItem("adminAccessReason"))).toBeNull();
});
