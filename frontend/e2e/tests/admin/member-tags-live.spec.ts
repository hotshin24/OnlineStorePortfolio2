import { randomUUID } from "node:crypto";
import { test, expect, choose, dialog } from "../../lib/adminFixtures";
test("회원 태그: 등록 → 찾기 → 사용 중지 → 서버 값 확인", async ({page,admin})=>{
 const code = `T_${randomUUID().replaceAll("-", "").toUpperCase()}`;
 await page.goto("/members/tags");await page.getByRole("button",{name:"새 태그",exact:true}).click();
 const d=dialog(page,"새 태그");await d.getByLabel("태그 코드",{exact:true}).fill(code);await choose(d.getByRole("combobox",{name:"태그 유형"}),"SERVICE");await d.getByLabel("태그 이름",{exact:true}).fill(code);await d.getByLabel("용도 설명",{exact:true}).fill("독립 테스트 회원 응대용");await d.getByRole("checkbox").check();await d.getByRole("button",{name:"확인 처리"}).click();await expect(d).toBeHidden();
 await page.getByLabel("태그 찾기",{exact:true}).fill(code);await page.locator("tbody tr").filter({hasText:code}).getByRole("button").click();await page.getByRole("button",{name:"사용 중지",exact:true}).click();
 const stop=dialog(page,"태그 사용 중지");await stop.getByLabel("처리 사유",{exact:true}).fill("시험 확인 완료");await stop.getByRole("checkbox").check();await stop.getByRole("button",{name:"확인 처리"}).click();await expect(stop).toBeHidden();await expect(page.getByRole("region",{name:"태그 상세"})).toContainText("시험 확인 완료");
 const tags=await admin.call<{tagCd:string;useYn:string}[]>("GET","/api/admin/member-tags");expect(tags.find(t=>t.tagCd===code)?.useYn).toBe("N");
});

test("회원 태그: 처리창의 이전 버전은 409를 표시하고 재처리를 막는다", async ({page,admin}) => {
 const code=`T_${randomUUID().replaceAll("-", "").toUpperCase()}`;
 const tag=await admin.call<{tagId:number;rowVer:number}>("POST","/api/admin/member-tags",{code,name:"동시 수정 시험",type:"SERVICE",desc:"처리창 버전 충돌 시험",rule:null});
 await page.goto(`/members/tags?id=${tag.tagId}`);
 await page.getByRole("button",{name:"사용 중지",exact:true}).click();
 const d=dialog(page,"태그 사용 중지");
 await d.getByLabel("처리 사유",{exact:true}).fill("이전 버전 요청");
 await d.getByRole("checkbox").check();
 await admin.call("POST",`/api/admin/member-tags/${tag.tagId}/stop`,{rowVersion:tag.rowVer,reason:"다른 화면에서 먼저 중지"});
 await d.getByRole("button",{name:"확인 처리",exact:true}).click();
 await expect(d.getByRole("alert")).toContainText("창을 닫고 최신 내용을 확인");
 await expect(d.getByRole("button",{name:"확인 처리",exact:true})).toBeDisabled();
 const saved=await admin.call<{stopReasonCn:string}>("GET",`/api/admin/member-tags/${tag.tagId}`);
 expect(saved.stopReasonCn).toBe("다른 화면에서 먼저 중지");
});
