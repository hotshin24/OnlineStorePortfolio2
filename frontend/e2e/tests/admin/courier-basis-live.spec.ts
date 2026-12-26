import { randomUUID } from "node:crypto";
import { test,expect,dialog,secondAdmin } from "../../lib/adminFixtures";
test("택배 운임표: 미확인 기준 찾기 → 다른 관리자 확인 → 버전과 확인자 재조회",async({page,admin})=>{
 const other=await secondAdmin(); const start=new Date(Date.now()+200*86400000).toISOString().slice(0,10);
 const contract=`E2E-${randomUUID()}`;
 const created=await other.call<{id:number}>("POST","/api/admin/courier-rates",{contractNo:contract,shipPickupTypeCd:"SHIP",serviceTypeCd:"STANDARD",boxSizeCd:"SMALL",remoteAreaCd:"NONE",minWeightGram:0,maxWeightGram:1,baseFreightAmt:1,surchargeFreightAmt:0,returnFreightAmt:1,vatIncluded:true,startDt:start,endDt:start,previousRateId:null,reasonCd:"INITIAL",reasonDesc:"독립 시험 기준",documentRef:null});await other.close();
 try {
  await page.goto(`/courier-rates?id=${created.id}`);await page.getByLabel("미확인만").check();await page.getByRole("button",{name:`상세 #${created.id}`,exact:true}).click();await page.getByRole("button",{name:"기준 확인",exact:true}).click();
  const d=dialog(page,"택배 운임표 확인");await d.getByRole("checkbox").check();await d.getByRole("button",{name:"확인 처리"}).click();await expect(d).toBeHidden();
  const rows=await admin.call<{items:{courierRateId:number;verifiedAt:string|null;rowVer:number}[]}>("GET",`/api/admin/courier-rates?date=${start}&size=200`);const changed=rows.items.find(r=>r.courierRateId===created.id);expect(changed?.verifiedAt).toBeTruthy();expect(changed?.rowVer).toBeGreaterThan(0);
 } finally {const rows=await admin.call<{items:{courierRateId:number;rowVer:number}[]}>("GET",`/api/admin/courier-rates?date=${start}&size=200`);const r=rows.items.find(r=>r.courierRateId===created.id);if(r)await admin.call("DELETE",`/api/admin/courier-rates/${created.id}?rowVersion=${r.rowVer}`);}
});
test("도서산간: 미래 기준 찾기 → 확인 → 서버 확인 시각 검증",async({page,admin})=>{
 const start=new Date(Date.now()+250*86400000).toISOString().slice(0,10);const other=await secondAdmin();
 const legal=String(Math.floor(Math.random()*9_000_000_000)+1_000_000_000);
 const created=await other.call<{id:number}>("POST","/api/admin/remote-areas",{postalCode:"63000",legalDongCd:legal,remoteAreaCd:"JEJU",regionNm:`E2E ${randomUUID()}`,startDt:start,endDt:start,deliveryAvailable:true,pickupAvailable:true,unavailableReasonCd:null,deliveryAdditionalDays:1,pickupAdditionalDays:1,guaranteedArrivalAvailable:false,basisSourceCd:"ASSUMPTION",basisDocumentRef:null,basisDesc:"독립 시험 기준",basisVerifiedDt:new Date().toISOString().slice(0,10)});await other.close();
 try {
  await page.goto(`/remote-areas?id=${created.id}`);await page.getByLabel("우편번호 찾기",{exact:true}).fill("63000");await page.getByRole("button",{name:`상세 #${created.id}`,exact:true}).click();await page.getByRole("button",{name:"기준 확인",exact:true}).click();
  const d=dialog(page,"도서산간 기준 확인");await d.getByRole("checkbox").check();await d.getByRole("button",{name:"확인 처리"}).click();await expect(d).toBeHidden();await expect(page.getByRole("region",{name:"택배 기준 상세"})).toContainText(legal);
  const rows=await admin.call<{items:{remoteAreaPostcodeId:number;verifiedAt:string|null;rowVer:number}[]}>("GET","/api/admin/remote-areas?postalCode=63000&size=200");const changed=rows.items.find(r=>r.remoteAreaPostcodeId===created.id);expect(changed?.verifiedAt).toBeTruthy();
 } finally {const rows=await admin.call<{items:{remoteAreaPostcodeId:number;rowVer:number}[]}>("GET","/api/admin/remote-areas?postalCode=63000&size=200");const r=rows.items.find(r=>r.remoteAreaPostcodeId===created.id);if(r)await admin.call("DELETE",`/api/admin/remote-areas/${created.id}?rowVersion=${r.rowVer}`);}
});
