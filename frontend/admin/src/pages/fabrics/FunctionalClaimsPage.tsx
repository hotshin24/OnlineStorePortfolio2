import { useState } from "react";
import { useSearchParams } from "react-router";
import { useQuery } from "@tanstack/react-query";
import { adminCall, adminDownload, isApiError } from "../../lib/api";
import { can, useMe } from "../../lib/session";
import { fetchStyles } from "../../lib/products";
import { Dialog } from "../../components/ui/Dialog";
import { MemoField, SelectField } from "../../components/ui/DialogParts";
import { Pagination } from "../../components/ui/Pagination";
import { MaterialTabs } from "./FabricPage";
import { materialFailure } from "./materialFailure";
import table from "../../components/ui/Table.module.css";
import styles from "../../components/ui/Page.module.css";
import form from "../../components/ui/Form.module.css";

type Claim = { claimId: number; rowVersion: number; type: string; text: string; sort: number; target: string; fabricId?: number; fabricCode?: string; agency: string; reportNo?: string; issuedOn: string; method: string; result: string; validUntil?: string; status: string; openedByMe: boolean; actions: string[]; reviewNeeded: boolean };
type Draft = { type: string; text: string; sort: string; target: string; fabricId: string; agency: string; reportNo: string; issuedOn: string; method: string; result: string; validUntil: string };
const TYPES = [["WATERPROOF", "방수"], ["WATER_REPELLENT", "발수"], ["WINDPROOF", "방풍"], ["COOLING", "냉감"], ["HEAT_RETENTION", "보온"], ["MOISTURE_WICKING", "흡한·속건"], ["UV_PROTECTION", "자외선 차단"], ["ANTIBACTERIAL", "항균"], ["OTHER", "기타"]] as const;
const STATUS: Record<string, string> = { DRAFT: "작성 중", IN_REVIEW: "검수 대기", POSTED: "게시 중", STOPPED: "중지" };
const fresh = (c?: Claim): Draft => ({ type: c?.type ?? "", text: c?.text ?? "", sort: String(c?.sort ?? 1), target: c?.target ?? "FINISHED_GOODS", fabricId: c?.fabricId ? String(c.fabricId) : "", agency: c?.agency ?? "", reportNo: c?.reportNo ?? "", issuedOn: c?.issuedOn ?? "", method: c?.method ?? "", result: c?.result ?? "", validUntil: c?.validUntil ?? "" });

export function FunctionalClaimsPage() {
  const { data: me } = useMe(); const read = can(me, "PRD_STYLE"), write = can(me, "PRD_STYLE", "WRITE"), approve = can(me, "PRD_STYLE", "APPROVE");
  const [sp, setSp] = useSearchParams(); const styleId = Number(sp.get("styleId") ?? 0), claimId = Number(sp.get("claimId") ?? 0);
  const [keyword, setKeyword] = useState(""), [page, setPage] = useState(1), [size, setSize] = useState(50), [open, setOpen] = useState(""), [draft, setDraft] = useState<Draft>(fresh()), [file, setFile] = useState<File | null>(null), [reason, setReason] = useState(""), [stop, setStop] = useState(""), [checks, setChecks] = useState({ target: false, condition: false, version: false, wording: false }), [confirmed, setConfirmed] = useState(false), [error, setError] = useState(""), [conflict, setConflict] = useState(false), [busy, setBusy] = useState(false), [notice, setNotice] = useState("");
  const styleList = useQuery({ queryKey: ["materialStyles", keyword, page, size], queryFn: () => fetchStyles(new URLSearchParams({ keyword, page: String(page), size: String(size) })), enabled: read });
  const base = `/api/admin/styles/${styleId}/claims`;
  const list = useQuery({ queryKey: ["functionalClaims", styleId], queryFn: () => adminCall<{ items: Claim[]; unbackedWords: { type: string; words: string[] }[] }>(base), enabled: read && styleId > 0 });
  const fabricList = useQuery({ queryKey: ["claimFabricChoices", styleId], queryFn: () => adminCall<{ rows: { fabricId: number; fabricCode: string }[] }>(`/api/admin/styles/${styleId}/fabrics`), enabled: read && styleId > 0 });
  const d = list.data?.items.find(c => c.claimId === claimId);
  const [snapshot, setSnapshot] = useState<Claim>(), [snapshotStyleId, setSnapshotStyleId] = useState(0);
  const show = (action: string) => { setSnapshot(d); setSnapshotStyleId(styleId); setOpen(action); setDraft(fresh(action === "edit" ? d : undefined)); setFile(null); setReason(""); setStop(""); setConfirmed(false); setError(""); setConflict(false); setChecks({ target: false, condition: false, version: false, wording: false }); };
  const save = async () => {
    setBusy(true); setError("");
    const mutationBase = `/api/admin/styles/${snapshotStyleId}/claims`;
    try {
      let path = `${mutationBase}/${snapshot?.claimId}/${open}`, method = "POST", body: unknown = { rowVersion: snapshot?.rowVersion, reason, detail: reason };
      if (open === "new" || open === "edit") {
        let report: string | undefined;
        if (file) { const data = new FormData(); data.append("file", file); report = (await adminCall<{ path: string }>(`${mutationBase}/reports`, { method: "POST", body: data })).path; }
        path = open === "new" ? mutationBase : `${mutationBase}/${snapshot?.claimId}`; method = open === "new" ? "POST" : "PUT";
        body = { ...draft, sort: Number(draft.sort), fabricId: draft.target === "FABRIC" ? Number(draft.fabricId) : null, reportNo: draft.reportNo || null, validUntil: draft.validUntil || null, report, rowVersion: snapshot?.rowVersion };
      } else if (open === "delete") { path = `${mutationBase}/${snapshot?.claimId}?rowVersion=${snapshot?.rowVersion}`; method = "DELETE"; body = undefined; }
      else if (open === "approve") body = { rowVersion: snapshot?.rowVersion, checks };
      else if (open === "stop") body = { rowVersion: snapshot?.rowVersion, reason: stop, detail: reason };
      await adminCall(path, { method, ...(body ? { body: JSON.stringify(body) } : {}) });
      setOpen(""); setNotice("기능성 표시를 저장했습니다."); await list.refetch();
    } catch (e) { setError(materialFailure(e)); setConflict(isApiError(e) && e.status === 409); if (isApiError(e) && e.status === 409) await list.refetch(); } finally { setBusy(false); }
  };
  const names: Record<string, string> = { new: "새 기능성 표시", edit: "표시 편집", "review-request": "검수 요청", approve: "표시 승인", reject: "표시 반려", stop: "게시 중지", delete: "초안 삭제" };
  const action = (code: string, name: string, server: string, permission: boolean, disabled = false) => permission && d?.actions.includes(code) ? <button disabled={disabled} onClick={() => show(server)}>{name}</button> : null;
  const field = (label: string, key: keyof Draft, type = "text", maxLength = 167) => <label className={form.field}>{label}<input className={form.control} type={type} maxLength={maxLength} value={draft[key]} onChange={e => setDraft({ ...draft, [key]: e.target.value })} /></label>;
  const creating = open === "new" || open === "edit";
  const valid = creating ? !!draft.type && !!draft.text.trim() && !!draft.agency.trim() && !!draft.method.trim() && !!draft.result.trim() && !!draft.issuedOn && Number(draft.sort) >= 1 && (open !== "new" || !!file) && (draft.target !== "FABRIC" || Number(draft.fabricId) > 0) : open === "approve" ? Object.values(checks).every(Boolean) && !!d?.openedByMe : open === "reject" || open === "stop" ? !!reason.trim() && (open !== "stop" || !!stop) : true;
  if (me && !read) return <p role="alert">기능성 표시를 조회할 권한이 없습니다.</p>;
  return <><h1 className={styles.title}>기능성 표시</h1><MaterialTabs />{notice && <p role="status">{notice}</p>}
    <label className={form.field}>상품번호·이름 찾기<input className={form.control} value={keyword} onChange={e => { setKeyword(e.target.value); setPage(1); }} /></label>
    <section aria-label="상품 목록"><div className={table.wrap}><table className={table.table}><thead><tr><th>상품번호</th><th>상품명</th></tr></thead><tbody>{styleList.isError && <tr><td colSpan={2} role="alert">{materialFailure(styleList.error)}</td></tr>}{styleList.isPending && <tr><td colSpan={2}>불러오는 중…</td></tr>}{styleList.data?.items.length === 0 && <tr><td colSpan={2}>조건에 맞는 상품이 없습니다.</td></tr>}{styleList.data?.items.map(s => <tr key={String(s.STYLE_ID)}><td><button onClick={() => setSp({ styleId: String(s.STYLE_ID) })}>{String(s.STYLE_NO)}</button></td><td>{String(s.STYLE_NM)}</td></tr>)}</tbody></table></div><Pagination page={page} size={size} total={styleList.data?.totalCnt ?? 0} onPage={setPage} onSize={v => { setSize(v); setPage(1); }} /></section>
    {styleId > 0 && <section aria-label="표시 목록" className={styles.card}><h2>선택 상품의 기능성 표시</h2>{write && <button onClick={() => show("new")}>새 기능성 표시</button>}{list.isError && <p role="alert">{materialFailure(list.error)}</p>}{list.isPending && <p>불러오는 중…</p>}{list.data?.items.length === 0 && <p>등록한 기능성 표시가 없습니다.</p>}<div className={table.wrap}><table className={table.table}><thead><tr><th>문구</th><th>기능</th><th>상태</th></tr></thead><tbody>{list.data?.items.map(c => <tr key={c.claimId}><td><button onClick={() => setSp({ styleId: String(styleId), claimId: String(c.claimId) })}>{c.text}</button></td><td>{TYPES.find(x => x[0] === c.type)?.[1] ?? c.type}</td><td>{STATUS[c.status] ?? c.status}</td></tr>)}</tbody></table></div>{list.data?.unbackedWords.map(w => <p key={w.type} role="status">게시된 근거 표시가 없는 상품 문구: {w.words.join(", ")}</p>)}</section>}
    {d && <section aria-label="상세" className={styles.card}><h2>{d.text} · {STATUS[d.status]}</h2><dl className={table.dl}><dt>시험 대상</dt><dd>{d.target === "FABRIC" ? `원단 ${d.fabricCode ?? d.fabricId}` : "완제품"}</dd><dt>시험 기관</dt><dd>{d.agency}</dd><dt>성적서 번호</dt><dd>{d.reportNo || "-"}</dd><dt>시험 방법</dt><dd>{d.method}</dd><dt>시험 결과</dt><dd>{d.result}</dd><dt>발급일·유효 기한</dt><dd>{d.issuedOn} · {d.validUntil ?? "기한 없음"}</dd></dl>{d.reviewNeeded && <p role="alert">원단이 달라졌습니다. 시험 근거를 다시 확인하세요.</p>}<button onClick={async () => { try { await adminDownload(`${base}/${d.claimId}/report`); await list.refetch(); } catch (e) { setNotice(materialFailure(e)); } }}>시험성적서 열기</button>{action("EDIT", "표시 편집", "edit", write)}{action("REQUEST_REVIEW", "검수 요청", "review-request", write)}{action("DELETE", "초안 삭제", "delete", write)}{action("APPROVE", "표시 승인", "approve", approve, !d.openedByMe)}{action("REJECT", "표시 반려", "reject", approve)}{action("STOP", "게시 중지", "stop", write)}{d.actions.includes("APPROVE") && !d.openedByMe && <p>승인 전에 시험성적서를 열어 확인하세요.</p>}</section>}
    <Dialog title={names[open] ?? "기능성 표시 처리"} open={!!open} onClose={() => !busy && setOpen("")} actions={<><button disabled={busy} onClick={() => setOpen("")}>취소</button><button disabled={busy || conflict || !confirmed || !valid} onClick={() => void save()}>확인 처리</button></>}>
      {creating && <><SelectField label="기능" value={draft.type} onChange={v => setDraft({ ...draft, type: v })} list={TYPES} empty="고르세요" />{field("고객에게 보일 문구", "text")}{field("표시 순서", "sort", "number")}<SelectField label="시험 대상" value={draft.target} onChange={v => setDraft({ ...draft, target: v })} list={[["FINISHED_GOODS", "완제품"], ["FABRIC", "원단"]]} />{draft.target === "FABRIC" && <SelectField label="시험 원단" value={draft.fabricId} onChange={v => setDraft({ ...draft, fabricId: v })} list={[...new Map((fabricList.data?.rows ?? []).map(r => [r.fabricId, [String(r.fabricId), r.fabricCode] as const])).values()]} empty="고르세요" />}{field("시험 기관", "agency", "text", 67)}{field("성적서 번호", "reportNo", "text", 50)}{field("발급일", "issuedOn", "date")}{field("유효 기한", "validUntil", "date")}{field("시험 방법", "method", "text", 67)}{field("시험 결과", "result")}<label className={form.field}>시험성적서 PDF<input type="file" accept="application/pdf,.pdf" onChange={e => setFile(e.target.files?.[0] ?? null)} /></label>{open === "edit" && <p>파일을 고르지 않으면 현재 성적서를 유지합니다.</p>}</>}
      {!creating && <p>{d?.text}에 대해 {names[open]} 처리합니다.</p>}{open === "approve" && (Object.entries({ target: "시험한 물건", condition: "시험 조건", version: "원단과 완제품 버전", wording: "문구가 시험 결과를 넘지 않음" }) as [keyof typeof checks, string][]).map(([key, label]) => <label key={key}><input type="checkbox" checked={checks[key]} onChange={e => setChecks({ ...checks, [key]: e.target.checked })} />{label}</label>)}{open === "stop" && <SelectField label="중지 사유" value={stop} onChange={setStop} empty="고르세요" list={[["EVIDENCE_INSUFFICIENT", "근거 부족"], ["TEXT_ERROR", "문구 오류"]]} />}{(open === "reject" || open === "stop") && <MemoField label="처리 사유" value={reason} onChange={setReason} maxLength={167} />}<label><input type="checkbox" checked={confirmed} onChange={e => setConfirmed(e.target.checked)} />대상과 내용을 확인했습니다.</label>{error && <p role="alert">{error}</p>}
    </Dialog>
  </>;
}
