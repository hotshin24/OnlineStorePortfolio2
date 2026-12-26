import { randomUUID } from "node:crypto";
import { test,expect,dialog,secondAdmin,choose } from "../../lib/adminFixtures";
import { browserNo } from "../../lib/admin";
type Rate = { courierRateId:number; shipPickupTypeCd:string; deliveryServiceTypeCd:string; boxSizeCd:string; remoteAreaCd:string; minWeightGramVal:number; maxWeightGramVal:number|null; correctedByCourierRateId:number|null; verifiedAt:string|null; rowVer:number };

test("택배 운임표: 미확인 기준 찾기 → 다른 관리자 확인 → 버전과 확인자 재조회",async({page,admin,browserName})=>{
 const start=new Date(Date.now()+(200+browserNo(browserName))*86400000).toISOString().slice(0,10);
 const area=["NONE","JEJU","ISLAND_MOUNTAIN"][browserNo(browserName)];
 // 계약 번호가 달라도 같은 조건·기간·무게면 충돌한다. 실제 운임을 모두 읽어 비어 있는 구간만 고른다.
 const existing:Rate[]=[];
 for(let p=1;;p++) { const result=await admin.call<{items:Rate[];totalCnt:number}>("GET",`/api/admin/courier-rates?date=${start}&area=${area}&page=${p}&size=200`);existing.push(...result.items);if(existing.length>=result.totalCnt)break; }
 let slot:{shipPickupTypeCd:string;serviceTypeCd:string;boxSizeCd:string;minWeightGram:number;maxWeightGram:number}|undefined;
 for(const shipPickupTypeCd of ["SHIP","PICKUP"])for(const serviceTypeCd of ["STANDARD","GUARANTEED_ARRIVAL"])for(const boxSizeCd of ["SMALL","MEDIUM","LARGE","EXTRA_LARGE"]) {
  if(slot)continue;
  const spans=existing.filter(r=>!r.correctedByCourierRateId&&r.shipPickupTypeCd===shipPickupTypeCd&&r.deliveryServiceTypeCd===serviceTypeCd&&r.boxSizeCd===boxSizeCd).sort((a,b)=>a.minWeightGramVal-b.minWeightGramVal);
  let cursor=0,blocked=false;
  for(const r of spans) {if(r.minWeightGramVal>cursor)break;if(r.maxWeightGramVal===null){blocked=true;break;}cursor=Math.max(cursor,r.maxWeightGramVal);}
  if(!blocked&&cursor<2147483646)slot={shipPickupTypeCd,serviceTypeCd,boxSizeCd,minWeightGram:cursor,maxWeightGram:cursor+1};
 }
 expect(slot,"실제 운임표에 시험용 빈 조건·무게 구간이 필요합니다").toBeTruthy();
 const other=await secondAdmin();
 const created=await other.call<{id:number}>("POST","/api/admin/courier-rates",{contractNo:`E2E-${randomUUID()}`,...slot!,remoteAreaCd:area,baseFreightAmt:1,surchargeFreightAmt:0,returnFreightAmt:slot!.shipPickupTypeCd==="SHIP"?1:null,vatIncluded:true,startDt:start,endDt:start,previousRateId:null,reasonCd:"INITIAL",reasonDesc:"독립 시험 기준",documentRef:null});await other.close();
 const params=`date=${start}&area=${area}&type=${slot!.shipPickupTypeCd}&boxSize=${slot!.boxSizeCd}&size=200`;
 try {
  await page.goto(`/courier-rates?id=${created.id}&size=100`);
  await page.getByLabel("적용일",{exact:true}).fill(start);
  await choose(page.getByRole("combobox",{name:"지역",exact:true}),area);
  await choose(page.getByRole("combobox",{name:"출고·회수 찾기",exact:true}),slot!.shipPickupTypeCd);
  await choose(page.getByRole("combobox",{name:"박스 크기 찾기",exact:true}),slot!.boxSizeCd);
  await page.getByLabel("미확인만").check();await page.getByRole("button",{name:`상세 #${created.id}`,exact:true}).click();await page.getByRole("button",{name:"기준 확인",exact:true}).click();
  const d=dialog(page,"택배 운임표 확인");await d.getByRole("checkbox").check();await d.getByRole("button",{name:"확인 처리"}).click();await expect(d).toBeHidden();
  const rows=await admin.call<{items:Rate[]}>("GET",`/api/admin/courier-rates?${params}`);const changed=rows.items.find(r=>r.courierRateId===created.id);expect(changed?.verifiedAt).toBeTruthy();expect(changed?.rowVer).toBeGreaterThan(0);
 } finally {const rows=await admin.call<{items:Rate[]}>("GET",`/api/admin/courier-rates?${params}`);const r=rows.items.find(r=>r.courierRateId===created.id);if(r)await admin.call("DELETE",`/api/admin/courier-rates/${created.id}?rowVersion=${r.rowVer}`);}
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
