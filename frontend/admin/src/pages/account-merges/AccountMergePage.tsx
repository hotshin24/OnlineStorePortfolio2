import { useState } from "react";
import { MemberTabs } from "../members/MemberTabs";
import { useSearchParams } from "react-router";
import { useQuery } from "@tanstack/react-query";
import { adminCall, isApiError } from "../../lib/api";
import { errorText } from "../../lib/errors";
import { can, useMe } from "../../lib/session";
import { reasonHeaders, reasonReady, useAccessReason } from "../../lib/accessReason";
import { AccessReasonBar } from "../../components/ui/AccessReasonBar";
import { Dialog } from "../../components/ui/Dialog";
import { SelectField, MemoField } from "../../components/ui/DialogParts";
import { Pagination } from "../../components/ui/Pagination";
import { SplitView } from "../../components/ui/SectionCard";
import table from "../../components/ui/Table.module.css";
import styles from "../../components/ui/Page.module.css";
import form from "../../components/ui/Form.module.css";

type Merge = { accountMergeHistId: number; sourceMemberNo: string; targetMemberNo: string; mergeStatusCd: string; mergeReasonCn: string; requestedByAdminUserId: number; requestedByAdminNm: string; requestedAt: string; mergedAt: string | null; evidenceFileDeletedAt: string | null; externalCleanupStatusCd: string };
type Detail = { merge: Merge; preview: { counts: Record<string, number>; sanctions: { sanctionId: number; type: string; status: string; startAt: string; endAt: string | null }[]; blockedReason: string | null; fingerprint: string } | null; canOpenEvidence: boolean; canApprove: boolean };
const sanctionTypes: Record<string, string> = { ORDER: "주문 제한", PAYMENT: "결제 제한", ACCOUNT_SUSPENSION: "전체 이용 제한" };
const sanctionStates: Record<string, string> = { PENDING: "승인 대기", ACTIVE: "적용 중", REJECTED: "반려", RELEASED: "해제", ENDED: "종료" };
const base = "/api/admin/account-merges";
const statuses = [["REQUESTED", "신청"], ["COMPLETED", "완료"], ["FAILED", "실패"], ["CANCELED", "취소"]] as const;
const stateName = (v: string) => statuses.find(([k]) => k === v)?.[1] ?? "확인 필요";
const countNames: Record<string, string> = { orders: "주문", claims: "클레임", reviews: "상품평", inquiries: "문의", coupons: "사용 가능 쿠폰", depositAmt: "예치금", employeeDiscountAmt: "임직원 할인액", addresses: "배송지", wishes: "관심 상품", cartRows: "장바구니", pointRemaining: "남은 적립금", pointScheduled: "예정 적립금", pointConfirmedSum: "확정 적립금 합계" };
const failure = (e: unknown) => isApiError(e) && e.status === 403 ? "이 작업의 권한이 없습니다." : isApiError(e) && e.status === 409 ? `내용이 바뀌었거나 처리 조건이 맞지 않습니다. 최신 상세를 확인하세요. ${e.detail ?? ""}` : errorText(e);

export function AccountMergePage() {
  const [sp, setSp] = useSearchParams();
  const rawId = Number(sp.get("id") ?? 0), rawPage = Number(sp.get("page") ?? 1);
  const id = Number.isSafeInteger(rawId) && rawId > 0 ? rawId : 0;
  const page = Number.isSafeInteger(rawPage) && rawPage > 0 ? rawPage : 1, status = sp.get("status") ?? "";
  const { data: me } = useMe();
  const access = useAccessReason();
  const [open, setOpen] = useState<"new" | "cancel" | "approve" | null>(null);
  const [notice, setNotice] = useState("");
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);
  const [hash, setHash] = useState<{ id: number; value: string } | null>(null);
  const [approval, setApproval] = useState<{ id: number; fingerprint: string; evidenceHash: string; source: string; target: string } | null>(null);
  const [confirmed, setConfirmed] = useState(false);
  const [reason, setReason] = useState("");
  const [source, setSource] = useState("");
  const [target, setTarget] = useState("");
  const [verified, setVerified] = useState("");
  const [sourceVerified, setSourceVerified] = useState("");
  const [method, setMethod] = useState("");
  const [reasonCd, setReasonCd] = useState("");
  const [evidenceType, setEvidenceType] = useState("");
  const [file, setFile] = useState<File | null>(null);
  const [masked, setMasked] = useState(false);
  const [key, setKey] = useState("");
  const list = useQuery({ queryKey: ["account-merges", page, status], queryFn: () => adminCall<Merge[]>(`${base}?page=${page}${status ? `&status=${encodeURIComponent(status)}` : ""}`), enabled: can(me, "MBR_REQUEST") });
  const detail = useQuery({ queryKey: ["account-merge", id], queryFn: () => adminCall<Detail>(`${base}/${id}`), enabled: id > 0 && can(me, "MBR_REQUEST") });
  const d = detail.data;
  const set = (name: string, value: string) => setSp(p => { const n = new URLSearchParams(p); if (value) n.set(name, value); else n.delete(name); if (name === "status") { n.delete("page"); n.delete("id"); } return n; });
  const show = (kind: typeof open) => { setError(""); setReason(""); setConfirmed(false); setOpen(kind); setApproval(kind === "approve" && d?.preview && hash?.id === id ? { id, fingerprint: d.preview.fingerprint, evidenceHash: hash.value, source: d.merge.sourceMemberNo, target: d.merge.targetMemberNo } : null); if (kind === "new") { setKey(crypto.randomUUID()); setSource(""); setTarget(""); setVerified(""); setSourceVerified(""); setMethod(""); setReasonCd(""); setEvidenceType(""); setFile(null); setMasked(false); } };
  const refresh = async () => { await list.refetch(); if (id) await detail.refetch(); };
  const submit = async () => {
    if (!open || !confirmed) return;
    setBusy(true); setError("");
    try {
      if (open === "new") {
        if (!file || !masked) return;
        const body = new FormData();
        body.append("merge", new Blob([JSON.stringify({ sourceMemberNo: source.trim(), targetMemberNo: target.trim(), verificationMethodCd: method, identityVerifiedAt: verified, sourceVerifiedAt: sourceVerified, reasonCd, reason: reason.trim(), evidenceTypeCd: evidenceType, residentNoMasked: masked })], { type: "application/json" }));
        body.append("evidence", file);
        const saved = await adminCall<{ accountMergeHistId: number }>(base, { method: "POST", body, headers: { "Idempotency-Key": key } });
        set("id", String(saved.accountMergeHistId));
      } else if (open === "approve" && approval && approval.id === id) {
        await adminCall(`${base}/${approval.id}/approve`, { method: "POST", body: JSON.stringify({ fingerprint: approval.fingerprint, evidenceHash: approval.evidenceHash }) });
      } else if (open === "cancel") {
        await adminCall(`${base}/${id}/cancel`, { method: "POST", body: JSON.stringify({ reason: reason.trim() }) });
      } else return;
      setOpen(null); setHash(null); setNotice("처리했습니다. 최신 내용을 불러왔습니다."); await refresh();
    } catch (e) { setError(failure(e)); if (isApiError(e) && e.status === 409) { setHash(null); setOpen(null); await refresh(); } }
    finally { setBusy(false); }
  };
  const evidence = async () => {
    if (!reasonReady(access)) return;
    setBusy(true); setError("");
    try {
      const res = await fetch(`${base}/${id}/evidence`, { credentials: "same-origin", headers: reasonHeaders(access) });
      if (!res.ok) {
        if (res.status === 401) window.dispatchEvent(new Event("admin-session-expired"));
        throw { status: res.status, ...await res.json().catch(() => ({})) };
      }
      const value = res.headers.get("X-Evidence-Hash");
      if (!value) throw { status: 502, detail: "서류 확인 정보를 받지 못했습니다. 다시 내려받아 주세요." };
      const blob = await res.blob(), url = URL.createObjectURL(blob);
      const a = document.createElement("a"); a.href = url; a.download = `계정합치기-${id}`; a.click(); setTimeout(() => URL.revokeObjectURL(url), 30_000);
      setHash({ id, value }); setNotice("서류를 내려받았습니다. 내용을 확인한 뒤 승인하세요.");
    } catch (e) { setError(failure(e)); } finally { setBusy(false); }
  };
  const fileIssue = file && (file.size === 0 ? "빈 파일은 올릴 수 없습니다." : file.size > 10 * 1024 * 1024 ? "파일은 10MB까지 올릴 수 있습니다." : !/\.(pdf|jpe?g|png)$/i.test(file.name) ? "PDF·JPG·PNG 파일을 골라 주세요." : "");
  const validNew = source.trim() && target.trim() && source.trim() !== target.trim() && verified && sourceVerified && method && reasonCd && evidenceType && file && !fileIssue && masked && reason.trim();
  return <>
    <div className={styles.pageHead}><h1 className={styles.title}>계정 합치기</h1><AccessReasonBar /></div>
    <MemberTabs />
    <p>없어지는 계정의 주문·잔액·제재를 남는 계정으로 옮깁니다. 신청자와 다른 관리자가 서류와 옮길 내용을 확인해 승인합니다.</p>
    {notice && <p role="status" className={form.notice}>{notice}</p>}{error && <p role="alert" className={form.alert}>{error}</p>}
    {!can(me, "MBR_REQUEST") && me ? <p role="alert">조회 권한이 없습니다.</p> : <SplitView list={<>
      <SelectField label="상태" value={status} onChange={v => set("status", v)} list={statuses} empty="전체" />
      {can(me, "MBR_REQUEST", "WRITE") && <button className={styles.toolSmall} onClick={() => show("new")}>합치기 신청</button>}
      <div className={table.wrap}><table className={table.table}><thead><tr><th>신청 번호</th><th>없어지는 계정</th><th>남는 계정</th><th>상태</th></tr></thead><tbody>
        {list.isPending && <tr><td colSpan={4}>불러오는 중…</td></tr>}{list.isError && <tr><td colSpan={4} role="alert">{failure(list.error)}</td></tr>}
        {list.data?.length === 0 && <tr><td colSpan={4}>신청이 없습니다.</td></tr>}
        {list.data?.map(m => <tr key={m.accountMergeHistId} aria-selected={m.accountMergeHistId === id}><td><button onClick={() => { setHash(null); set("id", String(m.accountMergeHistId)); }}>{m.accountMergeHistId}</button></td><td>{m.sourceMemberNo}</td><td>{m.targetMemberNo}</td><td>{stateName(m.mergeStatusCd)}</td></tr>)}
      </tbody></table></div>
      <Pagination page={page} size={50} sizes={[50]} total={(page - 1) * 50 + (list.data?.length ?? 0) + (list.data?.length === 50 ? 1 : 0)} onPage={v => set("page", String(v))} onSize={() => {}} />
    </>} detail={!id ? <p>목록에서 신청을 고르세요.</p> : detail.isError ? <p role="alert">{failure(detail.error)}</p> : !d ? <p>불러오는 중…</p> : <>
      <h2>신청 #{id} · {stateName(d.merge.mergeStatusCd)}</h2>
      <dl className={table.dl}><dt>없어지는 계정 → 남는 계정</dt><dd>{d.merge.sourceMemberNo} → {d.merge.targetMemberNo}</dd><dt>신청자</dt><dd>{d.merge.requestedByAdminNm} ({d.merge.requestedAt})</dd><dt>신청 사유</dt><dd>{d.merge.mergeReasonCn}</dd><dt>합친 시각</dt><dd>{d.merge.mergedAt ?? "-"}</dd><dt>서류 삭제 시각</dt><dd>{d.merge.evidenceFileDeletedAt ?? "-"}</dd></dl>
      {d.preview && <><h3>옮길 내용</h3><dl className={table.dl}>{Object.entries(d.preview.counts).map(([k, v]) => <div key={k}><dt>{countNames[k] ?? "기타 이관 항목"}</dt><dd>{Number(v).toLocaleString("ko-KR")}</dd></div>)}</dl>
        {d.preview.blockedReason && <p role="alert">{d.preview.blockedReason}</p>}
        <h3>계속 적용되는 제재</h3>{d.preview.sanctions.length ? <ul>{d.preview.sanctions.map(s => <li key={s.sanctionId}>#{s.sanctionId} · {sanctionTypes[s.type] ?? "제재 종류 확인 필요"} · {sanctionStates[s.status] ?? "상태 확인 필요"} · {s.startAt} ~ {s.endAt ?? "무기한"}</li>)}</ul> : <p>적용 중인 제재가 없습니다.</p>}
      </>}
      {d.canOpenEvidence && <button className={styles.toolSmall} disabled={busy || !reasonReady(access)} onClick={evidence}>서류 내려받아 확인</button>}
      {d.canApprove && can(me, "MBR_REQUEST", "APPROVE") && <button className={styles.toolSmall} disabled={busy || hash?.id !== id || !!d.preview?.blockedReason} onClick={() => show("approve")}>합치기 승인</button>}
      {d.canApprove && hash?.id !== id && <p>승인하려면 먼저 서류를 내려받아 확인하세요.</p>}
      {d.merge.mergeStatusCd === "REQUESTED" && can(me, "MBR_REQUEST", "WRITE") && (d.merge.requestedByAdminUserId === me?.adminUserId || can(me, "MBR_REQUEST", "APPROVE")) && <button className={styles.toolSmall} onClick={() => show("cancel")}>신청 취소·거절</button>}
      {d.merge.mergeStatusCd === "REQUESTED" && d.merge.requestedByAdminUserId === me?.adminUserId && <p>신청한 관리자는 승인할 수 없습니다.</p>}
    </>} />}
    <Dialog title={open === "new" ? "합치기 신청" : open === "approve" ? "합치기 승인" : "신청 취소·거절"} open={!!open} onClose={() => { if (!busy) setOpen(null); }} actions={<><button onClick={() => setOpen(null)} disabled={busy}>취소</button><button onClick={submit} disabled={busy || !confirmed || (open === "new" ? !validNew : open === "cancel" ? !reason.trim() : !approval || approval.id !== id)}>확인 처리</button></>}>
      {open === "new" && <>
        <label className={form.field}>없어지는 회원번호<input className={form.control} value={source} onChange={e => setSource(e.target.value)} /></label>
        <label className={form.field}>남는 회원번호<input className={form.control} value={target} onChange={e => setTarget(e.target.value)} /></label>
        <SelectField label="본인 확인 방법" value={method} onChange={setMethod} empty="고르세요" list={[["CUSTOMER_SERVICE_DOCUMENT", "고객센터 서류 확인"], ["MEMBER_TRANSFER", "회원 이관 확인"]]} />
        <label className={form.field}>남는 계정 본인 확인 시각<input type="datetime-local" value={verified} onChange={e => setVerified(e.target.value)} /></label>
        <label className={form.field}>없어지는 계정 확인 시각<input type="datetime-local" value={sourceVerified} onChange={e => setSourceVerified(e.target.value)} /></label>
        <SelectField label="합치는 사유" value={reasonCd} onChange={setReasonCd} empty="고르세요" list={[["DUPLICATE_SIGNUP", "중복 가입"], ["MEMBER_TRANSFER", "회원 이관"], ["OTHER", "기타"]]} />
        <SelectField label="서류 종류" value={evidenceType} onChange={setEvidenceType} empty="고르세요" list={[["RESIDENT_REGISTRATION_ABSTRACT", "주민등록초본"], ["BASIC_CERTIFICATE", "기본증명서"], ["OTHER", "기타"]]} />
        <label className={form.field}>확인 서류 (PDF·JPG·PNG, 10MB 이하)<input type="file" accept=".pdf,.jpg,.jpeg,.png" onChange={e => setFile(e.target.files?.[0] ?? null)} /></label>
        {fileIssue && <p role="alert">{fileIssue}</p>}
        <label><input type="checkbox" checked={masked} onChange={e => setMasked(e.target.checked)} />주민등록번호 뒷자리가 가려진 서류임을 확인했습니다.</label>
      </>}
      {open !== "approve" && <MemoField label="처리 사유" value={reason} onChange={setReason} maxLength={167} />}
      {open === "approve" && <p>{approval?.source} → {approval?.target}: 내려받은 서류와 옮길 내용을 확인했습니다. 승인하면 두 계정을 합칩니다.</p>}
      <label><input type="checkbox" checked={confirmed} onChange={e => setConfirmed(e.target.checked)} />대상과 처리 내용을 확인했습니다.</label>
      {error && <p role="alert">{error}</p>}
    </Dialog>
  </>;
}
