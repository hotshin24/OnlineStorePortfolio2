import { useState } from "react";
import { useQuery } from "@tanstack/react-query";
import { useSearchParams } from "react-router";
import { adminCall } from "../../lib/api";
import { errorText } from "../../lib/errors";
import { can, useMe } from "../../lib/session";
import { SelectField, MemoField } from "../../components/ui/DialogParts";
import { Pagination } from "../../components/ui/Pagination";
import { MemberTabs } from "../members/MemberTabs";
import { WorkDialog, Field } from "./WorkDialog";
import table from "../../components/ui/Table.module.css";
import styles from "../../components/ui/Page.module.css";
type Row = { sanctionId: number; memberNo?: string; restrictionTypeCd: string; sanctionStatusCd: string; sanctionReasonCd: string; sanctionStartAt: string; sanctionEndAt: string | null; customerNoticeCn?: string; sanctionMemoDesc?: string; requestedByAdminUserId: number; releaseRequestedByAdminUserId: number | null; releaseRequestedAt: string | null; rowVer: number };
type Page = { items: Row[]; totalCnt: number };
const types = [["ORDER", "주문"], ["PAYMENT", "결제"], ["ACCOUNT_SUSPENSION", "전체 이용"]] as const;
const states = [["PENDING", "승인 대기"], ["ACTIVE", "적용 중"], ["REJECTED", "반려"], ["RELEASED", "해제"], ["ENDED", "종료"]] as const;
const reasons = [["RETURN_ABUSE", "반품 남용"], ["PAYMENT_FAILURE_REPEATED", "결제 연속 실패"], ["PAYMENT_FRAUD", "부정 결제"], ["COUPON_POINT_ABUSE", "쿠폰·적립금 부정 사용"], ["REVIEW_ABUSE", "리뷰 부정 작성"], ["ABUSIVE_INQUIRY", "고객센터 악성 문의"], ["OTHER", "기타"]] as const;
const releases = [["MISJUDGMENT", "오판"], ["APPEAL_ACCEPTED", "이의 인정"], ["RESOLVED_BY_MEMBER", "회원 조치 완료"]] as const;
export function SanctionPage() {
  const { data: me } = useMe(); const [sp, setSp] = useSearchParams();
  const page = Number(sp.get("page") || 1), size = Number(sp.get("size") || 50), id = Number(sp.get("id") || 0);
  const [status, setStatus] = useState(""), [type, setType] = useState(""), [releaseOnly, setReleaseOnly] = useState(false);
  const [open, setOpen] = useState(""), [member, setMember] = useState(""), [reason, setReason] = useState(""), [memo, setMemo] = useState(""), [notice, setNotice] = useState(""), [end, setEnd] = useState(""), [newType, setNewType] = useState("");
  const list = useQuery({ queryKey: ["sanctions", status, type, releaseOnly, page, size], queryFn: () => adminCall<Page>(`/api/admin/sanctions?${new URLSearchParams({ ...(status ? {status} : {}), ...(type ? {type} : {}), releaseRequested: String(releaseOnly), page: String(page), size: String(size) })}`).then(p => ({...p, items: p.items.map(r => Object.fromEntries(Object.entries(r).map(([k,v]) => [k.includes("_") ? k.toLowerCase().replace(/_([a-z])/g, (_, c: string) => c.toUpperCase()) : k, v])) as Row)})) });
  const selected = list.data?.items.find(r => r.sanctionId === id);
  const details = useQuery({ queryKey: ["sanction-member", selected?.memberNo], queryFn: () => adminCall<Row[]>(`/api/admin/members/${encodeURIComponent(selected!.memberNo!)}/sanctions`), enabled: !!selected?.memberNo });
  const d = details.data?.find(r => r.sanctionId === id) ?? selected;
  const set = (key: string, v: string) => setSp(p => { const next = new URLSearchParams(p); next.set(key, v); return next; });
  const [snapshot, setSnapshot] = useState<Row | null>(null);
  const reset = (action: string) => { setSnapshot(action === "new" ? null : d ? { ...d } : null); setOpen(action); setReason(""); setMemo(""); setNotice(""); setEnd(""); setNewType(""); };
  const refresh = async () => { await Promise.all([list.refetch(), details.refetch()]); };
  const action = (label: string, name: string, permission: string, disabled = false) => can(me, "MBR_SANCTION", permission) && <button type="button" disabled={disabled} onClick={() => reset(name)}>{label}</button>;
  return <>
    <h1 className={styles.title}>회원 제재</h1><MemberTabs />
    <div className={styles.filters}><SelectField label="상태" value={status} onChange={v => {setStatus(v);set("page", "1");}} list={states} empty="전체" /><SelectField label="제한 기능" value={type} onChange={v => {setType(v);set("page", "1");}} list={types} empty="전체" /><label><input type="checkbox" checked={releaseOnly} onChange={e => {setReleaseOnly(e.target.checked);set("page", "1");}} />해제 요청만</label>{action("제재 등록", "new", "WRITE")}</div>
    {list.isPending && <p>불러오는 중…</p>}{list.isError && <p role="alert">{errorText(list.error)}</p>}
    <div className={table.wrap}><table className={table.table}><thead><tr><th>회원번호</th><th>기능</th><th>상태</th><th>종료 예정</th><th>상세</th></tr></thead><tbody>
      {list.data?.items.length === 0 && <tr><td colSpan={5}>조건에 맞는 제재가 없습니다.</td></tr>}
      {list.data?.items.map(r => <tr key={r.sanctionId}><td>{r.memberNo}</td><td>{types.find(t=>t[0]===r.restrictionTypeCd)?.[1] ?? r.restrictionTypeCd}</td><td>{states.find(t=>t[0]===r.sanctionStatusCd)?.[1] ?? r.sanctionStatusCd}</td><td>{r.sanctionEndAt ?? "무기한"}</td><td><button onClick={() => set("id", String(r.sanctionId))}>상세 #{r.sanctionId}</button></td></tr>)}
    </tbody></table></div><Pagination page={page} size={size} total={list.data?.totalCnt ?? 0} onPage={p => set("page", String(p))} onSize={n => {set("size",String(n));set("page","1");}} />
    {details.isError && <p role="alert">{errorText(details.error)}</p>}
    {d && <section aria-label="제재 상세"><h2>제재 #{d.sanctionId} · {selected?.memberNo}</h2><dl className={table.dl}><dt>상태</dt><dd>{d.sanctionStatusCd}</dd><dt>사유</dt><dd>{d.sanctionReasonCd}</dd><dt>고객 안내</dt><dd>{d.customerNoticeCn ?? "-"}</dd><dt>메모</dt><dd>{d.sanctionMemoDesc ?? "-"}</dd><dt>시작 · 종료</dt><dd>{d.sanctionStartAt} · {d.sanctionEndAt ?? "무기한"}</dd></dl>
      {d.sanctionStatusCd === "PENDING" && <>{action("승인", "approve", "APPROVE", d.requestedByAdminUserId === me?.adminUserId)}{action("반려", "reject", "APPROVE", d.requestedByAdminUserId === me?.adminUserId)}</>}
      {d.sanctionStatusCd === "ACTIVE" && (d.releaseRequestedAt ? <>{action("해제 승인", "release-approve", "APPROVE", d.releaseRequestedByAdminUserId === me?.adminUserId)}{action("해제 거절", "release-reject", "APPROVE", d.releaseRequestedByAdminUserId === me?.adminUserId)}</> : action(d.restrictionTypeCd === "ACCOUNT_SUSPENSION" || !d.sanctionEndAt ? "해제 요청" : "해제", d.restrictionTypeCd === "ACCOUNT_SUSPENSION" || !d.sanctionEndAt ? "release-request" : "release", "WRITE"))}
    </section>}
    {open && <WorkDialog title={open === "new" ? "제재 등록" : `제재 #${id} 처리`} onClose={() => setOpen("")} refresh={refresh} onSave={() => adminCall(open === "new" ? `/api/admin/members/${encodeURIComponent(member)}/sanctions` : `/api/admin/sanctions/${snapshot?.sanctionId}/${open}`, {method: "POST", body: JSON.stringify(open === "new" ? {type: newType, reasonCd: reason, customerNotice: notice, memo, endAt: end || null} : {rowVersion: snapshot?.rowVer, ...(open.includes("reject") ? {reason: memo} : open === "release" || open === "release-request" ? {reasonCd: reason, reasonDesc: memo} : {})})})}>
      {open === "new" ? <><Field label="회원번호" value={member} set={setMember} /><SelectField label="제한할 기능" value={newType} onChange={setNewType} list={types} empty="고르세요" /><SelectField label="제재 사유" value={reason} onChange={setReason} list={reasons} empty="고르세요" /><Field label="고객에게 보일 사유" value={notice} set={setNotice} maxLength={334} /><Field label="종료 시각 (비우면 무기한)" type="datetime-local" value={end} set={setEnd} required={false} /></> : <p>회원 {selected?.memberNo} · 제재 #{snapshot?.sanctionId} · {snapshot?.sanctionStatusCd}</p>}
      {(open === "release" || open === "release-request") && <SelectField label="해제 사유" value={reason} onChange={setReason} list={releases} empty="고르세요" />}
      {(open === "new" || open.includes("reject") || open === "release" || open === "release-request") && <MemoField label="처리 사유" value={memo} onChange={setMemo} maxLength={open === "new" ? 334 : 167} />}
    </WorkDialog>}
  </>;
}
