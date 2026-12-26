import { useState } from "react";
import { useQuery } from "@tanstack/react-query";
import { useSearchParams } from "react-router";
import { adminCall } from "../../lib/api";
import { errorText } from "../../lib/errors";
import { can, useMe } from "../../lib/session";
import { SelectField, MemoField } from "../../components/ui/DialogParts";
import { Pagination } from "../../components/ui/Pagination";
import { MemberTabs } from "../members/MemberTabs";
import { Field, WorkDialog } from "./WorkDialog";
import table from "../../components/ui/Table.module.css";
import styles from "../../components/ui/Page.module.css";
type Tag = {tagId: number; tagCd: string; tagNm: string; tagTypeCd: string; tagDesc: string; tagAssignmentMethodCd: string; assignmentRuleJson: string | null; defaultValidDayCnt: number | null; responsibleAdminUserId: number | null; useYn: string; stopReasonCn: string | null; rowVer: number; openMemberCnt: number};
type Assignment = {memberTagId: number; tagNm: string; assignedAt: string; validUntilAt: string | null; releasedAt: string | null; assignmentReasonCn: string};
const types = [["PURCHASE_INTEREST", "구매 관심"], ["SERVICE", "응대"], ["CAMPAIGN", "행사 참여"]] as const;
export function MemberTagPage() {
 const {data: me} = useMe(), [sp,setSp] = useSearchParams(); const id = Number(sp.get("id") || 0);
 const [search,setSearch] = useState(""), [page,setPage] = useState(1), [size,setSize] = useState(50), [member,setMember] = useState(""), [memberQuery,setMemberQuery] = useState("");
 const [open,setOpen] = useState(""), [name,setName] = useState(""), [code,setCode] = useState(""), [type,setType] = useState(""), [desc,setDesc] = useState(""), [days,setDays] = useState(""), [reason,setReason] = useState("");
 const [ruleDays,setRuleDays] = useState(""), [orders,setOrders] = useState(""), [category,setCategory] = useState(""), [brand,setBrand] = useState(""), [season,setSeason] = useState("");
 const [release,setRelease] = useState<Assignment | null>(null);
 const list = useQuery({queryKey:["member-tags"], queryFn:()=>adminCall<Tag[]>("/api/admin/member-tags")});
 const one = useQuery({queryKey:["member-tag",id],queryFn:()=>adminCall<Tag>(`/api/admin/member-tags/${id}`),enabled:id>0}); const t = one.data;
 const assignments = useQuery({queryKey:["member-tag-assignments",memberQuery],queryFn:()=>adminCall<Assignment[]>(`/api/admin/member-tags/members/${encodeURIComponent(memberQuery)}`),enabled:!!memberQuery});
 const refresh = async()=> {await Promise.all([list.refetch(), ...(id ? [one.refetch()] : []), ...(memberQuery ? [assignments.refetch()] : [])]);};
 const [snapshot,setSnapshot] = useState<Tag | null>(null), [snapshotMember,setSnapshotMember] = useState("");
 const begin = (op:string)=> {setSnapshot(op === "new" ? null : t ? {...t} : null);setSnapshotMember(memberQuery);setOpen(op);setReason("");setName(t?.tagNm ?? "");setCode(t?.tagCd ?? "");setType(t?.tagTypeCd ?? "");setDesc(t?.tagDesc ?? "");setDays(t?.defaultValidDayCnt?.toString() ?? "");const r = t?.assignmentRuleJson ? JSON.parse(t.assignmentRuleJson) : {};setRuleDays(String(r.days ?? ""));setOrders(String(r.orderCnt ?? ""));setCategory(r.categoryPath ?? "");setBrand(r.brandCd ?? "");setSeason(r.seasonCd ?? "");};
 const rows = (list.data ?? []).filter(t=>`${t.tagCd} ${t.tagNm}`.includes(search));
 const write = can(me,"MBR_TAG","WRITE");
 const save = () => {
   const root = "/api/admin/member-tags";
   const path = open === "new" ? root : open === "assign" ? `${root}/members/${encodeURIComponent(snapshotMember)}` : open === "release" ? `${root}/members/${encodeURIComponent(snapshotMember)}/${release?.memberTagId}/release` : `${root}/${snapshot?.tagId}${open === "edit" ? "" : `/${open}`}`;
   const body = open === "new" || open === "edit" ? {code:open === "new" ? code : snapshot?.tagCd,name,type,desc,defaultValidDays:days ? Number(days) : null,responsibleAdminUserId:open === "edit" ? snapshot?.responsibleAdminUserId : null,rowVersion:snapshot?.rowVer,rule:type === "PURCHASE_INTEREST" ? {days:Number(ruleDays),orderCnt:Number(orders),...(category?{categoryPath:category}:{}),...(brand?{brandCd:brand}:{}),...(season?{seasonCd:season}:{})} : null} : open === "assign" ? {tagId:snapshot?.tagId,reason} : {rowVersion:snapshot?.rowVer,reason};
   return adminCall(path,{method:open === "edit" ? "PUT":"POST",body:JSON.stringify(body)});
 };
 return <><h1 className={styles.title}>회원 태그</h1><MemberTabs />
 <div className={styles.filters}><Field label="태그 찾기" value={search} set={v=>{setSearch(v);setPage(1);}} required={false}/>{write && <button onClick={()=>{begin("new");setCode("");setName("");setDesc("");setType("");setDays("");}}>새 태그</button>}</div>
 {list.isError && <p role="alert">{errorText(list.error)}</p>}{list.isPending && <p>불러오는 중…</p>}
 <div className={table.wrap}><table className={table.table}><thead><tr><th>코드</th><th>이름</th><th>유형</th><th>사용</th><th>상세</th></tr></thead><tbody>{list.data && !rows.length && <tr><td colSpan={5}>조건에 맞는 태그가 없습니다.</td></tr>}{rows.slice((page-1)*size,page*size).map(t=><tr key={t.tagId}><td>{t.tagCd}</td><td>{t.tagNm}</td><td>{types.find(x=>x[0]===t.tagTypeCd)?.[1]}</td><td>{t.useYn}</td><td><button onClick={()=>setSp({id:String(t.tagId)})}>상세 #{t.tagId}</button></td></tr>)}</tbody></table></div>
 <Pagination page={page} size={size} total={rows.length} onPage={setPage} onSize={v=>{setSize(v);setPage(1);}}/>
 {one.isError && <p role="alert">{errorText(one.error)}</p>}
 {t && <section aria-label="태그 상세"><h2>{t.tagNm} · {t.tagCd}</h2><dl className={table.dl}><dt>용도</dt><dd>{t.tagDesc}</dd><dt>부여 방식</dt><dd>{t.tagAssignmentMethodCd}</dd><dt>유효 일수</dt><dd>{t.defaultValidDayCnt ?? "기한 없음"}</dd><dt>사용</dt><dd>{t.useYn}</dd><dt>부여 중 회원 수</dt><dd>{t.openMemberCnt}</dd><dt>중지 사유</dt><dd>{t.stopReasonCn ?? "-"}</dd></dl>{write && <><button onClick={()=>begin("edit")}>태그 수정</button><button onClick={()=>begin(t.useYn === "Y" ? "stop":"resume")}>{t.useYn === "Y" ? "사용 중지":"다시 사용"}</button></>}</section>}
 <section aria-label="회원 태그 부여"><h2>회원별 태그</h2><form onSubmit={e=>{e.preventDefault();setMemberQuery(member.trim());}}><Field label="회원번호" value={member} set={setMember}/><button>회원 태그 찾기</button></form>
 {assignments.isError && <p role="alert">{errorText(assignments.error)}</p>}
 {memberQuery && write && t?.useYn === "Y" && t.tagAssignmentMethodCd === "MANUAL" && <button onClick={()=>begin("assign")}>선택 태그 부여</button>}
 <table className={table.table}><thead><tr><th>태그</th><th>부여 사유</th><th>부여 시각</th><th>유효 기한</th><th>해제</th></tr></thead><tbody>{assignments.data?.length === 0 && <tr><td colSpan={5}>부여된 태그가 없습니다.</td></tr>}{assignments.data?.map(a=><tr key={a.memberTagId}><td>{a.tagNm}</td><td>{a.assignmentReasonCn}</td><td>{a.assignedAt}</td><td>{a.validUntilAt ?? "기한 없음"}</td><td>{a.releasedAt ?? (write && <button onClick={()=>{setRelease(a);begin("release");}}>태그 해제</button>)}</td></tr>)}</tbody></table></section>
 {open && <WorkDialog title={{new:"새 태그",edit:"태그 수정",stop:"태그 사용 중지",resume:"태그 다시 사용",assign:"회원 태그 부여",release:"회원 태그 해제"}[open] ?? "태그 처리"} onClose={()=>setOpen("")} refresh={refresh} onSave={save}>
 {(open === "new" || open === "edit") ? <>{open === "new" && <><Field label="태그 코드" value={code} set={setCode} maxLength={50}/><SelectField label="태그 유형" value={type} onChange={setType} list={types} empty="고르세요"/></>}<Field label="태그 이름" value={name} set={setName} maxLength={34}/><Field label="용도 설명" value={desc} set={setDesc}/><Field label="기본 유효 일수" type="number" value={days} set={setDays} required={type === "CAMPAIGN"}/>{type === "PURCHASE_INTEREST" && <><Field label="구매 기간 (일)" type="number" value={ruleDays} set={setRuleDays}/><Field label="주문 수" type="number" value={orders} set={setOrders}/><Field label="관리 분류 경로" value={category} set={setCategory} required={false}/><Field label="브랜드 코드" value={brand} set={setBrand} required={false}/><Field label="시즌 코드" value={season} set={setSeason} required={false}/></>}</> : <p>{t?.tagNm} · 회원 {memberQuery || "-"}{release && open === "release" ? ` · ${release.tagNm}`:""}</p>}
 {(open === "stop" || open === "assign") && <MemoField label="처리 사유" value={reason} onChange={setReason} maxLength={167}/>}
 </WorkDialog>}
 </>;
}
