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

// 근거: content.py 11-1·11-5 및 C34-010 F078 — 회원별 수동 태그 부여·해제는 이력으로 보존하며 새 조회에 반영한다.
test("회원 태그: 새 회원에 부여 → 다시 읽기 → 해제 → 다시 읽기", async ({ page, admin, shop }) => {
  const code = `T_${randomUUID().replaceAll("-", "").toUpperCase()}`;
  const tag = await admin.call<{ tagId: number }>("POST", "/api/admin/member-tags", { code, name: code, type: "SERVICE", desc: "회원 부여 시험", rule: null });
  type Assignment = { memberTagId: number; tagNm: string; releasedAt: string | null };
  const path = `/api/admin/member-tags/members/${shop.member.memberNo}`;
  const read = () => admin.call<Assignment[]>("GET", path);
  const find = async () => {
    await page.goto(`/members/tags?id=${tag.tagId}`);
    await page.getByLabel("회원번호", { exact: true }).fill(shop.member.memberNo);
    await page.getByRole("button", { name: "회원 태그 찾기", exact: true }).click();
    await expect(page.getByRole("button", { name: "선택 태그 부여", exact: true })).toBeVisible();
  };
  try {
    await find();
    await page.getByRole("button", { name: "선택 태그 부여", exact: true }).click();
    const d = dialog(page, "회원 태그 부여");
    await d.getByLabel("처리 사유", { exact: true }).fill("신규 시험 회원 확인");
    await d.getByRole("checkbox").check();
    await d.getByRole("button", { name: "확인 처리", exact: true }).click();
    await expect(d).toBeHidden();
    await find();
    const row = page.getByRole("region", { name: "회원 태그 부여", exact: true }).getByRole("row").filter({ hasText: code });
    await expect(row).toContainText("신규 시험 회원 확인");
    expect((await read()).filter(a => a.tagNm === code && !a.releasedAt)).toHaveLength(1);
    await row.getByRole("button", { name: "태그 해제", exact: true }).click();
    const release = dialog(page, "회원 태그 해제");
    await release.getByRole("checkbox").check();
    await release.getByRole("button", { name: "확인 처리", exact: true }).click();
    await expect(release).toBeHidden();
    await find();
    await expect(row).toBeVisible();
    await expect(row.getByRole("button", { name: "태그 해제" })).toHaveCount(0);
    expect((await read()).find(a => a.tagNm === code)?.releasedAt).toBeTruthy();
  } finally {
    for (const a of (await read()).filter(a => a.tagNm === code && !a.releasedAt)) await admin.call("POST", `${path}/${a.memberTagId}/release`, {});
    const current = await admin.call<{ rowVer: number; useYn: string }>("GET", `/api/admin/member-tags/${tag.tagId}`);
    if (current.useYn === "Y") await admin.call("POST", `/api/admin/member-tags/${tag.tagId}/stop`, { rowVersion: current.rowVer, reason: "시험 종료" });
  }
});
