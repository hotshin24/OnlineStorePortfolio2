import { useState } from "react";
import { useQuery } from "@tanstack/react-query";
import { useSearchParams } from "react-router";
import { adminCall } from "../../lib/api";
import { errorText } from "../../lib/errors";
import { can, useMe } from "../../lib/session";
import { MemoField, SelectField } from "../../components/ui/DialogParts";
import { Pagination } from "../../components/ui/Pagination";
import { MemberTabs } from "../members/MemberTabs";
import { WorkDialog, Field } from "./WorkDialog";
import table from "../../components/ui/Table.module.css";
import styles from "../../components/ui/Page.module.css";
type Termination = {employeeEligibilityTerminationId: number; memberNo: string; terminationReasonCd: string; terminationStatusCd: string; employeeVerifiedAt: string | null; employeeReverificationDueDt: string | null; terminationReasonCn: string; evidenceCn: string; requestedByAdminUserId: number; requestedByAdminNm: string; decisionReasonCn: string | null; paymentPendingOrderCnt: number; heldOrderCnt: number; shippedOrderCnt: number; shippedDiscountAmt: number; rowVer: number};
const states = [["REVIEWING","확인 중"],["TERMINATED","종료"],["REJECTED","반려"]] as const;
const reasons = [["FALSE_VERIFICATION","거짓 인증"],["ADMIN_REVOKED","관리자 취소"]] as const;
export function EmployeePage() {
 const {data:me} = useMe();const [sp,setSp] = useSearchParams();const page=Number(sp.get("page") || 1),size=Number(sp.get("size") || 50),id=Number(sp.get("id") || 0);
 const [status,setStatus]=useState(""),[member,setMember]=useState(""),[memberQuery,setMemberQuery]=useState(""),[open,setOpen]=useState(""),[reason,setReason]=useState(""),[reasonCd,setReasonCd]=useState(""),[evidence,setEvidence]=useState("");
 const list=useQuery({queryKey:["employee-terminations",status,page,size],queryFn:()=>adminCall<{items:Termination[];totalCount:number}>(`/api/admin/employee-terminations?${new URLSearchParams({...(status?{status}:{}),page:String(page),size:String(size)})}`)});
 const memberRows=useQuery({queryKey:["employee-terminations-member",memberQuery],queryFn:()=>adminCall<Termination[]>(`/api/admin/members/${encodeURIComponent(memberQuery)}/employee-terminations`),enabled:!!memberQuery});
 const rows=memberQuery ? memberRows.data : list.data?.items;const t=rows?.find(r=>r.employeeEligibilityTerminationId===id);
 const set=(key:string,v:string)=>setSp(p=>{const next=new URLSearchParams(p);next.set(key,v);return next;});
 const [snapshot,setSnapshot]=useState<Termination | null>(null);
 const begin=(op:string)=>{setSnapshot(t ? {...t} : null);setOpen(op);setReason("");setReasonCd("");setEvidence("");};
 const refresh=async()=>{await Promise.all([list.refetch(),...(memberQuery?[memberRows.refetch()]:[])]);};
 return <><h1 className={styles.title}>임직원 자격과 인증</h1><MemberTabs />
 <div className={styles.filters}><SelectField label="처리 상태" value={status} onChange={v=>{setStatus(v);set("page","1");setMemberQuery("");}} list={states} empty="전체"/><form onSubmit={e=>{e.preventDefault();setMemberQuery(member.trim());}}><Field label="회원번호" value={member} set={setMember}/><button>회원 이력 찾기</button></form><button onClick={()=>setMemberQuery("")}>전체 이력</button>
 {can(me,"MBR_SANCTION","WRITE") && <button onClick={()=>begin("review")}>자격 확인 시작</button>}{can(me,"MBR_MEMBER","WRITE") && <button onClick={()=>begin("resign")}>퇴사 처리</button>}</div>
 {(list.isPending || (memberQuery && memberRows.isPending)) && <p>불러오는 중…</p>}{list.isError && <p role="alert">{errorText(list.error)}</p>}{memberRows.isError && <p role="alert">{errorText(memberRows.error)}</p>}
 <div className={table.wrap}><table className={table.table}><thead><tr><th>회원번호</th><th>종료 사유</th><th>상태</th><th>요청자</th><th>상세</th></tr></thead><tbody>{rows?.length === 0 && <tr><td colSpan={5}>조건에 맞는 자격 처리 이력이 없습니다.</td></tr>}{rows?.map(r=><tr key={r.employeeEligibilityTerminationId}><td>{r.memberNo}</td><td>{r.terminationReasonCd}</td><td>{states.find(s=>s[0]===r.terminationStatusCd)?.[1] ?? r.terminationStatusCd}</td><td>{r.requestedByAdminNm}</td><td><button onClick={()=>set("id",String(r.employeeEligibilityTerminationId))}>상세 #{r.employeeEligibilityTerminationId}</button></td></tr>)}</tbody></table></div>
 {!memberQuery && <Pagination page={page} size={size} total={list.data?.totalCount ?? 0} onPage={p=>set("page",String(p))} onSize={s=>{set("size",String(s));set("page","1");}}/>}
 {t && <section aria-label="임직원 자격 상세"><h2>회원 {t.memberNo} · {t.terminationStatusCd}</h2><dl className={table.dl}><dt>인증 시각</dt><dd>{t.employeeVerifiedAt ?? "-"}</dd><dt>재인증 예정일</dt><dd>{t.employeeReverificationDueDt ?? "-"}</dd><dt>확인 사유</dt><dd>{t.terminationReasonCn}</dd><dt>근거</dt><dd>{t.evidenceCn}</dd><dt>결정 사유</dt><dd>{t.decisionReasonCn ?? "-"}</dd><dt>미결제 취소 / 출고 보류 / 출고 완료</dt><dd>{t.paymentPendingOrderCnt} / {t.heldOrderCnt} / {t.shippedOrderCnt}</dd><dt>출고 완료 할인 금액</dt><dd>{t.shippedDiscountAmt}</dd></dl>
 {t.terminationStatusCd === "REVIEWING" && can(me,"MBR_SANCTION","APPROVE") && <><button disabled={t.requestedByAdminUserId===me?.adminUserId} onClick={()=>begin("accept")}>자격 취소 승인</button><button disabled={t.requestedByAdminUserId===me?.adminUserId} onClick={()=>begin("reject")}>자격 취소 반려</button>{t.requestedByAdminUserId===me?.adminUserId && <p>요청한 관리자는 승인·반려할 수 없습니다.</p>}</>}</section>}
 {open && <WorkDialog title={{review:"임직원 자격 확인 시작",resign:"임직원 퇴사 처리",accept:"임직원 자격 취소 승인",reject:"임직원 자격 취소 반려"}[open] ?? "임직원 처리"} onClose={()=>setOpen("")} refresh={refresh} onSave={()=>adminCall(open === "review" || open === "resign" ? `/api/admin/members/${encodeURIComponent(member)}/employee/${open}` : `/api/admin/employee-terminations/${snapshot?.employeeEligibilityTerminationId}/decision`,{method:"POST",body:JSON.stringify(open === "review" ? {reasonCd,reason,evidence}:open === "resign" ? {reason}:{accept:open === "accept",reason,rowVersion:snapshot?.rowVer})})}>
 {open === "review" || open === "resign" ? <Field label="대상 회원번호" value={member} set={setMember}/> : <p>회원 {t?.memberNo} · 요청자 {t?.requestedByAdminNm}</p>}
 {open === "review" && <><SelectField label="자격 확인 사유" value={reasonCd} onChange={setReasonCd} list={reasons} empty="고르세요"/><Field label="확인 근거" value={evidence} set={setEvidence}/></>}
 <MemoField label="처리 사유" value={reason} onChange={setReason} maxLength={167}/>
 </WorkDialog>}
 </>;
}
