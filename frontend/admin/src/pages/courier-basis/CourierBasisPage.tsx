import { useState } from "react";
import { useQuery } from "@tanstack/react-query";
import { useSearchParams } from "react-router";
import { adminCall } from "../../lib/api";
import { errorText } from "../../lib/errors";
import { can, useMe } from "../../lib/session";
import { LinkTabs } from "../../components/ui/LinkTabs";
import { SelectField } from "../../components/ui/DialogParts";
import { Pagination } from "../../components/ui/Pagination";
import { WorkDialog, Field } from "../member-ops/WorkDialog";
import table from "../../components/ui/Table.module.css";
import styles from "../../components/ui/Page.module.css";
type Value = string | number | null;
type Row = Record<string,Value>;
type Def = { key:string; from?:string; label:string; type?:string; optional?:boolean; choices?:readonly(readonly[string,string])[] };
const areaCodes = [["NONE","일반"],["JEJU","제주"],["ISLAND_MOUNTAIN","도서산간"]] as const;
const yesNo = [["true","가능"],["false","불가"]] as const;
const rateFields:Def[] = [
 {key:"contractNo",from:"courierContractNo",label:"계약 번호"},
 {key:"shipPickupTypeCd",label:"출고·회수",choices:[["SHIP","출고"],["PICKUP","회수"]]},
 {key:"serviceTypeCd",from:"deliveryServiceTypeCd",label:"배송 서비스",choices:[["STANDARD","일반 배송"],["GUARANTEED_ARRIVAL","도착 보장"]]},
 {key:"boxSizeCd",label:"박스 크기",choices:[["SMALL","소형"],["MEDIUM","중형"],["LARGE","대형"],["EXTRA_LARGE","특대형"]]},
 {key:"remoteAreaCd",label:"지역 구분",choices:areaCodes},
 {key:"minWeightGram",from:"minWeightGramVal",label:"최소 무게 초과 (g)",type:"number"},
 {key:"maxWeightGram",from:"maxWeightGramVal",label:"최대 무게 이하 (g)",type:"number",optional:true},
 {key:"baseFreightAmt",label:"기본 운임",type:"number"}, {key:"surchargeFreightAmt",label:"할증 운임",type:"number"},
 {key:"returnFreightAmt",from:"courierReturnFreightAmt",label:"반송 운임 (출고 필수)",type:"number",optional:true},
 {key:"vatIncluded",from:"vatIncludedYn",label:"부가세 포함",choices:[["true","포함"],["false","별도"]]},
 {key:"startDt",from:"applyStartDt",label:"적용 시작일",type:"date"}, {key:"endDt",from:"applyEndDt",label:"적용 종료일",type:"date",optional:true},
 {key:"reasonCd",from:"rateChangeReasonCd",label:"변경 사유 구분",choices:[["INITIAL","최초"],["RENEWAL","갱신"],["RATE_ADJUSTMENT","단가 조정"],["INPUT_CORRECTION","입력 정정"]]},
 {key:"previousRateId",from:"previousCourierRateId",label:"이전 운임 번호",type:"number",optional:true},
 {key:"reasonDesc",from:"rateChangeReasonCn",label:"변경 사유 설명",optional:true}, {key:"documentRef",from:"contractDocumentRefVal",label:"계약 문서 번호",optional:true},
];
const areaFields:Def[] = [
 {key:"postalCode",from:"postalCodeVal",label:"우편번호"},{key:"legalDongCd",label:"법정동 코드",optional:true},
 {key:"regionNm",label:"지역 이름"},{key:"remoteAreaCd",label:"지역 구분",choices:areaCodes,optional:true},
 {key:"startDt",from:"applyStartDt",label:"적용 시작일",type:"date"},{key:"endDt",from:"applyEndDt",label:"적용 종료일",type:"date",optional:true},
 {key:"deliveryAvailable",from:"deliveryAvailableYn",label:"배송 가능",choices:yesNo,optional:true},{key:"pickupAvailable",from:"pickupAvailableYn",label:"회수 가능",choices:yesNo,optional:true},
 {key:"guaranteedArrivalAvailable",from:"guaranteedArrivalAvailableYn",label:"도착 보장 가능",choices:yesNo,optional:true},
 {key:"unavailableReasonCd",label:"배송·회수 불가 사유",choices:[["FERRY_ONLY","선박 전용"],["COURIER_NOT_SERVED","배송 미제공"],["PICKUP_NOT_OFFERED","회수 미제공"],["OTHER","기타"]],optional:true},
 {key:"deliveryAdditionalDays",from:"deliveryAdditionalDayCnt",label:"배송 추가 일수",type:"number",optional:true},{key:"pickupAdditionalDays",from:"pickupAdditionalDayCnt",label:"회수 추가 일수",type:"number",optional:true},
 {key:"basisSourceCd",label:"근거 출처",choices:[["COURIER_CONTRACT","택배사 계약"],["COURIER_NOTICE","택배사 공지"],["ASSUMPTION","추정"],["UNVERIFIED","확인 필요"]]},
 {key:"basisDocumentRef",from:"basisDocumentRefVal",label:"근거 문서 번호",optional:true},{key:"basisDesc",label:"근거 설명",optional:true},
 {key:"basisVerifiedDt",label:"근거 확인일",type:"date"},
];
function displayValue(def: Def | undefined, value: Value | undefined): string {
 if(value === null || value === undefined || value === "") return "확인 필요";
 if(!def?.choices) return String(value);
 if(def.from?.endsWith("Yn") && value !== "Y" && value !== "N") return "확인 필요";
 const key=def.from?.endsWith("Yn") ? String(value === "Y") : String(value);
 return def.choices.find(([code])=>code===key)?.[1] ?? "확인 필요";
}
const rateLabel=(key:string,value:Value)=>displayValue(rateFields.find(d=>d.key===key),value);
export function CourierBasisPage({remote=false}:{remote?:boolean}) {
 const {data:me}=useMe(),[sp,setSp]=useSearchParams();const page=Number(sp.get("page")||1),size=Number(sp.get("size")||50),id=Number(sp.get("id")||0);
 const base=`/api/admin/${remote?"remote-areas":"courier-rates"}`,defs=remote?areaFields:rateFields,idKey=remote?"remoteAreaPostcodeId":"courierRateId";
 const [unverified,setUnverified]=useState(false),[area,setArea]=useState(""),[postal,setPostal]=useState(""),[date,setDate]=useState(""),[open,setOpen]=useState(""),[values,setValues]=useState<Record<string,string>>({}),[end,setEnd]=useState("");
 const [shipType,setShipType]=useState(""),[boxSize,setBoxSize]=useState("");
 const list=useQuery({queryKey:[base,page,size,area,postal,date,unverified,shipType,boxSize],queryFn:()=>adminCall<{items:Row[];totalCnt:number}>(`${base}?${new URLSearchParams({page:String(page),size:String(size),unverifiedOnly:String(unverified),...(area?{area}:{}),...(remote&&postal?{postalCode:postal}:{}),...(!remote&&shipType?{type:shipType}:{}),...(!remote&&boxSize?{boxSize}:{}),...(date?{date}:{})})}`)});
 const gaps=useQuery({queryKey:["courier-rate-gaps",date],queryFn:()=>adminCall<{shipPickupTypeCd:string;serviceTypeCd:string;boxSizeCd:string;remoteAreaCd:string;overGram:number;upToGram:number|null}[]>(`/api/admin/courier-rates/gaps${date?`?date=${date}`:""}`),enabled:!remote});
 const r=list.data?.items.find(r=>Number(r[idKey])===id),write=can(me,"DLV_SHIPMENT","WRITE");
 const set=(key:string,v:string)=>setSp(p=>{const next=new URLSearchParams(p);next.set(key,v);return next;});
 const [snapshot,setSnapshot]=useState<Row | null>(null);
 const begin=(op:string)=>{setSnapshot(op === "new" ? null : r ? {...r} : null);const v:Record<string,string>={};for(const d of defs){const raw=r?.[d.from??d.key];v[d.key]=op==="new"?"":raw===null||raw===undefined?"":d.from?.endsWith("Yn")?String(raw==="Y"):String(raw);}setValues(v);setEnd("");setOpen(op);};
 const refresh=async()=>{await Promise.all([list.refetch(),...(!remote?[gaps.refetch()]:[])]);};
 const save=()=>{
  const input:Record<string,unknown>={};for(const d of defs){const v=values[d.key];input[d.key]=!v?null:d.type==="number"?Number(v):d.choices?.some(c=>c[0]==="true")?v==="true":v;}
  if(remote&&input.basisSourceCd==="UNVERIFIED")for(const k of ["remoteAreaCd","deliveryAvailable","pickupAvailable","unavailableReasonCd","deliveryAdditionalDays","pickupAdditionalDays","guaranteedArrivalAvailable"])input[k]=null;
  return adminCall(open==="new"?base:open==="delete"?`${base}/${snapshot?.[idKey]}?rowVersion=${snapshot?.rowVer}`:`${base}/${snapshot?.[idKey]}${open==="edit"?"":`/${open}`}`,{method:open==="edit"?"PUT":open==="delete"?"DELETE":"POST",...(open==="delete"?{}:{body:JSON.stringify(open==="new"?input:open==="edit"?{[remote?"area":"rate"]:input,rowVersion:snapshot?.rowVer}:{rowVersion:snapshot?.rowVer,...(open==="end"?{endDt:end}:{})})})});
 };
 const title=remote?"도서산간 기준":"택배 운임표";
 return <><h1 className={styles.title}>{title}</h1><LinkTabs label="택배 기준" tabs={[{to:"/shipments",text:"출고"},{to:"/courier-rates",text:"택배 운임표"},{to:"/remote-areas",text:"도서산간 기준"}]}/>
 <div className={styles.filters}>{!remote&&<><SelectField label="출고·회수 찾기" value={shipType} onChange={v=>{setShipType(v);set("page","1");}} list={[["SHIP","출고"],["PICKUP","회수"]]} empty="전체"/><SelectField label="박스 크기 찾기" value={boxSize} onChange={v=>{setBoxSize(v);set("page","1");}} list={[["SMALL","소형"],["MEDIUM","중형"],["LARGE","대형"],["EXTRA_LARGE","특대형"]]} empty="전체"/></>}<SelectField label="지역" value={area} onChange={v=>{setArea(v);set("page","1");}} list={areaCodes} empty="전체"/>{remote&&<Field label="우편번호 찾기" value={postal} set={v=>{setPostal(v);set("page","1");}} required={false}/>}<Field label="적용일" value={date} set={v=>{setDate(v);set("page","1");}} type="date" required={false}/><label><input type="checkbox" checked={unverified} onChange={e=>{setUnverified(e.target.checked);set("page","1");}}/>미확인만</label>{write&&<button onClick={()=>begin("new")}>새 기준 등록</button>}</div>
 {list.isPending&&<p>불러오는 중…</p>}{list.isError&&<p role="alert">{errorText(list.error)}</p>}
 <div className={table.wrap}><table className={table.table}><thead><tr><th>{remote?"우편번호":"계약 번호"}</th><th>{remote?"지역 이름":"박스 크기"}</th><th>지역</th><th>적용 기간</th><th>확인</th><th>상세</th></tr></thead><tbody>{list.data?.items.length===0&&<tr><td colSpan={6}>조건에 맞는 기준이 없습니다.</td></tr>}{list.data?.items.map(r=><tr key={r[idKey]}><td>{r[remote?"postalCodeVal":"courierContractNo"]}</td><td>{remote?r.regionNm:rateLabel("boxSizeCd",r.boxSizeCd)}</td><td>{rateLabel("remoteAreaCd",r.remoteAreaCd)}</td><td>{r.applyStartDt} ~ {r.applyEndDt??"종료 미정"}</td><td>{r.verifiedAt??"미확인"}</td><td><button onClick={()=>set("id",String(r[idKey]))}>상세 #{r[idKey]}</button></td></tr>)}</tbody></table></div>
 <Pagination page={page} size={size} total={list.data?.totalCnt??0} onPage={p=>set("page",String(p))} onSize={s=>{set("size",String(s));set("page","1");}}/>
 {r&&<section aria-label="택배 기준 상세"><h2>{title} #{id}</h2><dl className={table.dl}>{defs.map(d=><div key={d.key}><dt>{d.label}</dt><dd>{displayValue(d,r[d.from??d.key])}</dd></div>)}<dt>등록 관리자</dt><dd>{r.registeredByAdminUserId}</dd><dt>확인 관리자</dt><dd>{r.verifiedByAdminUserId??"-"}</dd></dl>
 {write&&<><button onClick={()=>begin("edit")}>기준 수정</button><button disabled={!!r.verifiedAt||Number(r.registeredByAdminUserId)===me?.adminUserId} onClick={()=>begin("verify")}>기준 확인</button><button disabled={!r.verifiedAt||Number(r.registeredByAdminUserId)===me?.adminUserId} onClick={()=>begin("end")}>종료일 앞당기기</button><button onClick={()=>begin("delete")}>기준 삭제</button><p>등록한 관리자는 기준 확인과 종료일 변경을 할 수 없습니다. 기준 확인은 미확인 기준에, 종료일 변경은 확인된 기준에만 가능합니다.</p></>}</section>}
 {!remote&&<section aria-label="운임 누락 구간"><h2>운임 누락 구간</h2>{gaps.isError&&<p role="alert">{errorText(gaps.error)}</p>}<table className={table.table}><thead><tr><th>출고·회수</th><th>서비스</th><th>박스</th><th>지역</th><th>무게 (g)</th></tr></thead><tbody>{gaps.data?.length===0&&<tr><td colSpan={5}>누락 구간이 없습니다.</td></tr>}{gaps.data?.map((g,i)=><tr key={i}><td>{rateLabel("shipPickupTypeCd",g.shipPickupTypeCd)}</td><td>{rateLabel("serviceTypeCd",g.serviceTypeCd)}</td><td>{rateLabel("boxSizeCd",g.boxSizeCd)}</td><td>{rateLabel("remoteAreaCd",g.remoteAreaCd)}</td><td>{g.overGram} ~ {g.upToGram??"상한 없음"}</td></tr>)}</tbody></table></section>}
 {open&&<WorkDialog title={`${title} ${{new:"등록",edit:"수정",verify:"확인",end:"종료일 변경",delete:"삭제"}[open]}`} onClose={()=>setOpen("")} refresh={refresh} onSave={save}>
 {open==="edit"&&<p>등록 시 정한 식별 정보와 변경 사유 구분은 수정할 수 없습니다. 다른 기준이 필요하면 새 기준을 등록하세요.</p>}
 <p>{open==="new"?"새 기준을 등록합니다.":`기준 #${id} · 등록 관리자 ${r?.registeredByAdminUserId}`} 등록한 관리자와 확인하는 관리자는 달라야 합니다.</p>
 {open==="new"||open==="edit"?defs.map(d=>d.choices?<SelectField key={d.key} label={d.label} value={values[d.key]??""} onChange={v=>setValues(p=>({...p,[d.key]:v}))} list={d.choices} disabled={open === "edit" && !remote && (d.key === "reasonCd")} empty={d.optional?"없음":"고르세요"}/>:<Field key={d.key} label={d.label} value={values[d.key]??""} set={v=>setValues(p=>({...p,[d.key]:v}))} type={d.type} disabled={open === "edit" && (remote ? d.key === "postalCode" || d.key === "legalDongCd" : d.key === "previousRateId")} required={!d.optional}/>):open==="end"?<Field label="새 종료일" value={end} set={setEnd} type="date"/>:<p>현재 서버에 저장된 기준과 버전을 확인한 뒤 처리하세요.</p>}
 </WorkDialog>}
 </>;
}
