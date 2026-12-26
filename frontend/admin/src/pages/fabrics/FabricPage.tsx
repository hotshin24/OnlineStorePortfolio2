import { useState } from "react";
import { Link, useSearchParams } from "react-router";
import { useQuery } from "@tanstack/react-query";
import { adminCall, adminDownload, isApiError } from "../../lib/api";
import { errorText } from "../../lib/errors";
import { can, useMe } from "../../lib/session";
import { Dialog } from "../../components/ui/Dialog";
import { MemoField, SelectField } from "../../components/ui/DialogParts";
import { Pagination } from "../../components/ui/Pagination";
import { LinkTabs } from "../../components/ui/LinkTabs";
import table from "../../components/ui/Table.module.css";
import styles from "../../components/ui/Page.module.css";
import form from "../../components/ui/Form.module.css";

export const materialFailure = (e: unknown) => isApiError(e) && e.status === 403 ? "이 작업의 권한 또는 담당 브랜드 범위가 없습니다." : isApiError(e) && e.status === 409 ? `${e.detail ?? "다른 관리자가 먼저 바꿨습니다."} 창을 닫고 최신 내용을 확인하세요.` : errorText(e);
export type Part = { fiber: string; rate: number };
type Fabric = { fabricId: number; rowVersion: number; code: string; name: string; structure: string; composition: Part[]; version: number; used: boolean; hasEvidence: boolean; verifiedAt?: string; verifiedByName?: string; changedByAdminUserId?: number; description?: string; weight?: number; thickness?: string; stretch?: string; sheerness?: string; careSymbols?: string[]; responsibleAdminUserId?: number; successorId?: number; stopReason?: string; stopDetail?: string; claimsToStop?: { claimId: number; styleNo: string; text: string }[]; styles?: { styleId: number; styleNo: string; styleName: string; verifiedVersion?: number; currentVersion?: number }[] };
type Options = Record<string, { code: string; name: string }[]>;
const base = "/api/admin/fabrics";
export function MaterialTabs() { const { data: me } = useMe(); return <LinkTabs label="소재 관리" tabs={[{to:"/products/styles",text:"상품 목록"}, ...(can(me, "PRD_MASTER") ? [{to:"/products/masters/brands",text:"상품 마스터"}, { to: "/products/fabrics", text: "원단" }] : []), ...(can(me, "PRD_STYLE") ? [{ to: "/products/functional-claims", text: "기능성 표시" }] : [])]} />; }

export function FabricPage() {
  const { data: me } = useMe(); const read = can(me, "PRD_MASTER"), write = can(me, "PRD_MASTER", "WRITE");
  const [sp, setSp] = useSearchParams(); const id = Number(sp.get("id") ?? 0);
  const [page, setPage] = useState(1), [size, setSize] = useState(50), [keyword, setKeyword] = useState(""), [used, setUsed] = useState(""), [unverified, setUnverified] = useState(false);
  const [open, setOpen] = useState(""), [name, setName] = useState(""), [code, setCode] = useState(""), [structure, setStructure] = useState(""), [description, setDescription] = useState(""), [parts, setParts] = useState<Part[]>([]), [reason, setReason] = useState(""), [stop, setStop] = useState(""), [file, setFile] = useState<File | null>(null), [confirmed, setConfirmed] = useState(false), [busy, setBusy] = useState(false), [error, setError] = useState(""), [conflict, setConflict] = useState(false), [notice, setNotice] = useState("");
  const list = useQuery({ queryKey: ["fabrics", page, size, keyword, used, unverified], queryFn: () => adminCall<{ items: Fabric[]; totalCnt: number }>(`${base}?${new URLSearchParams({ page: String(page), size: String(size), keyword, ...(used ? { used } : {}), unverified: String(unverified) })}`), enabled: read });
  const one = useQuery({ queryKey: ["fabric", id], queryFn: () => adminCall<Fabric>(`${base}/${id}`), enabled: read && id > 0 });
  const options = useQuery({ queryKey: ["fabricOptions"], queryFn: () => adminCall<Options>(`${base}/options`), enabled: read });
  const d = one.data;
  const [snapshot, setSnapshot] = useState<Fabric>();
  const opts = (key: string) => (options.data?.[key] ?? []).map(x => [x.code, x.name] as const);
  const show = (action: string) => { setSnapshot(action === "new" ? undefined : d); setOpen(action); setName(d?.name ?? ""); setCode(""); setStructure(d?.structure ?? ""); setDescription(d?.description ?? ""); setParts(action === "new" ? [{ fiber: "", rate: 100 }] : d?.composition.map(x => ({ ...x })) ?? []); setReason(""); setStop(""); setFile(null); setConfirmed(false); setError(""); setConflict(false); };
  const refresh = async () => { await Promise.all([list.refetch(), one.refetch()]); };
  const save = async () => {
    setBusy(true); setError("");
    try {
      let saved: Fabric;
      if (open === "evidence") { const body = new FormData(); body.append("file", file!); saved = await adminCall<Fabric>(`${base}/${snapshot?.fabricId}/evidence?rowVersion=${snapshot?.rowVersion}`, { method: "POST", body }); }
      else {
        const payload = open === "new" || open === "edit" ? { code, name, structure, description, composition: parts, rowVersion: snapshot?.rowVersion, ...(open === "edit" && snapshot ? { weight: snapshot.weight, thickness: snapshot.thickness, stretch: snapshot.stretch, sheerness: snapshot.sheerness, careSymbols: snapshot.careSymbols, responsibleAdminUserId: snapshot.responsibleAdminUserId, successorId: snapshot.successorId } : {}) } : open === "composition" ? { rowVersion: snapshot?.rowVersion, composition: parts, reason } : { rowVersion: snapshot?.rowVersion, reason: stop, detail: reason };
        saved = await adminCall<Fabric>(open === "new" ? base : `${base}/${snapshot?.fabricId}${open === "edit" ? "" : `/${open}`}`, { method: open === "edit" ? "PUT" : "POST", body: JSON.stringify(payload) });
      }
      setSp({ id: String(saved.fabricId) }); setOpen(""); setNotice("원단 정보를 저장했습니다."); await refresh();
    } catch (e) { setError(materialFailure(e)); setConflict(isApiError(e) && e.status === 409); if (isApiError(e) && e.status === 409) await refresh(); } finally { setBusy(false); }
  };
  const names: Record<string, string> = { new: "새 원단", edit: "원단 정보 편집", composition: "혼용률 변경", evidence: "시험성적서 첨부", verify: "혼용률 확인", stop: "원단 사용 중지", resume: "원단 다시 사용" };
  const valid = (open === "new" || open === "edit" ? !!name.trim() && !!structure && (open !== "new" || !!code.trim()) : true) && (open === "new" || open === "composition" ? parts.length > 0 && parts.every(p => p.fiber && p.rate > 0 && p.rate <= 100) && new Set(parts.map(p => p.fiber)).size === parts.length && parts.reduce((n, p) => n + p.rate, 0) === 100 : true) && (open === "composition" || open === "stop" ? !!reason.trim() : true) && (open !== "stop" || !!stop) && (open !== "evidence" || !!file);
  if (me && !read) return <p role="alert">원단을 조회할 권한이 없습니다.</p>;
  return <><div className={styles.pageHead}><h1 className={styles.title}>원단</h1>{write && <button onClick={() => show("new")}>새 원단</button>}</div><MaterialTabs />{notice && <p role="status">{notice}</p>}
    <div className={styles.filters}><label className={form.field}>코드·이름 찾기<input className={form.control} value={keyword} onChange={e => { setKeyword(e.target.value); setPage(1); }} /></label><SelectField label="사용 여부" value={used} onChange={v => { setUsed(v); setPage(1); }} list={[["true", "사용 중"], ["false", "중지"]]} empty="전체" /><label><input type="checkbox" checked={unverified} onChange={e => { setUnverified(e.target.checked); setPage(1); }} />혼용률 미확인만</label></div>
    <section aria-label="목록"><div className={table.wrap}><table className={table.table}><thead><tr><th>코드·이름</th><th>혼용률 버전</th><th>확인</th><th>사용</th></tr></thead><tbody>{list.isPending && <tr><td colSpan={4}>불러오는 중…</td></tr>}{list.isError && <tr><td colSpan={4} role="alert">{materialFailure(list.error)} <button onClick={() => void list.refetch()}>다시 불러오기</button></td></tr>}{list.data?.items.length === 0 && <tr><td colSpan={4}>조건에 맞는 원단이 없습니다.</td></tr>}{list.data?.items.map(r => <tr key={r.fabricId}><td><button onClick={() => setSp({ id: String(r.fabricId) })}>{r.code} · {r.name}</button></td><td>{r.version}</td><td>{r.verifiedAt ? "확인 완료" : "미확인"}</td><td>{r.used ? "사용 중" : "중지"}</td></tr>)}</tbody></table></div><Pagination page={page} size={size} total={list.data?.totalCnt ?? 0} onPage={setPage} onSize={v => { setSize(v); setPage(1); }} /></section>
    <section aria-label="상세" className={styles.card}>{!id ? <p>목록에서 원단을 고르세요.</p> : one.isError ? <p role="alert">{materialFailure(one.error)}</p> : !d ? <p>불러오는 중…</p> : <><h2>{d.code} · {d.name}</h2><dl className={table.dl}><dt>사용 상태</dt><dd>{d.used ? "사용 중" : "중지"}</dd><dt>조직</dt><dd>{opts("FABRIC_STRUCTURE").find(x => x[0] === d.structure)?.[1] ?? d.structure}</dd><dt>혼용률</dt><dd>{d.composition.map(p => `${opts("FIBER").find(x => x[0] === p.fiber)?.[1] ?? p.fiber} ${p.rate}%`).join(", ")} (v{d.version})</dd><dt>설명</dt><dd>{d.description || "-"}</dd><dt>확인</dt><dd>{d.verifiedAt ? `${d.verifiedByName ?? ""} ${d.verifiedAt}` : "미확인"}</dd>{!d.used && <><dt>중지 사유</dt><dd>{d.stopReason} · {d.stopDetail}</dd></>}</dl>
      <div className={styles.rowTools}>{write && <><button onClick={() => show("edit")}>원단 정보 편집</button><button onClick={() => show("composition")}>혼용률 변경</button><button onClick={() => show("evidence")}>시험성적서 첨부</button><button onClick={() => show(d.used ? "stop" : "resume")}>{d.used ? "원단 사용 중지" : "원단 다시 사용"}</button></>}{d.hasEvidence && <button onClick={() => void adminDownload(`${base}/${id}/evidence`).catch(e => setNotice(materialFailure(e)))}>시험성적서 내려받기</button>}{can(me, "PRD_MASTER", "APPROVE") && !d.verifiedAt && d.hasEvidence && d.changedByAdminUserId !== me?.adminUserId && <button onClick={() => show("verify")}>혼용률 확인</button>}</div>
      <h3>연결 상품</h3>{d.styles?.length ? <ul>{d.styles.map((s, i) => <li key={`${s.styleId}-${i}`}>{s.styleNo} · {s.styleName} · 확인 v{s.verifiedVersion ?? "-"} / 현재 v{s.currentVersion ?? "-"} {can(me, "PRD_STYLE") && <Link to={`/products/functional-claims?styleId=${s.styleId}`}>기능성 표시 관리</Link>}</li>)}</ul> : <p>연결 상품이 없습니다.</p>}<h3>혼용률 변경 시 내려갈 기능성 표시</h3>{d.claimsToStop?.length ? <ul>{d.claimsToStop.map(c => <li key={c.claimId}>{c.styleNo} · {c.text}</li>)}</ul> : <p>게시 중인 연결 표시가 없습니다.</p>}
    </>}</section>
    <Dialog title={names[open] ?? "원단 처리"} open={!!open} onClose={() => !busy && setOpen("")} actions={<><button disabled={busy} onClick={() => setOpen("")}>취소</button><button disabled={busy || conflict || !confirmed || !valid} onClick={() => void save()}>확인 처리</button></>}>
      {(open === "new" || open === "edit") && <>{open === "new" && <label className={form.field}>원단 코드<input className={form.control} value={code} maxLength={20} onChange={e => setCode(e.target.value)} /></label>}<label className={form.field}>원단 이름<input className={form.control} value={name} maxLength={67} onChange={e => setName(e.target.value)} /></label><SelectField label="원단 조직" value={structure} onChange={setStructure} list={opts("FABRIC_STRUCTURE")} empty="고르세요" /><MemoField label="원단 설명" value={description} onChange={setDescription} maxLength={334} /></>}
      {(open === "new" || open === "composition") && <><p>혼용률 합계는 100%여야 합니다.</p>{parts.map((p, i) => <div key={i}><SelectField label={`소재 ${i + 1}`} value={p.fiber} onChange={fiber => setParts(parts.map((x, j) => i === j ? { ...x, fiber } : x))} list={opts("FIBER")} empty="고르세요" /><label className={form.field}>비율 {i + 1} (%)<input className={form.control} type="number" min={1} max={100} value={p.rate} onChange={e => setParts(parts.map((x, j) => i === j ? { ...x, rate: Number(e.target.value) } : x))} /></label><button onClick={() => setParts(parts.filter((_, j) => i !== j))}>소재 {i + 1} 삭제</button></div>)}<button disabled={parts.length >= 10} onClick={() => setParts([...parts, { fiber: "", rate: 0 }])}>소재 추가</button></>}
      {open === "composition" && <><p>변경하면 시험성적서와 확인이 초기화되고 연결 기능성 표시가 내려갑니다.</p><MemoField label="변경 사유" value={reason} onChange={setReason} maxLength={167} /></>}{open === "stop" && <><SelectField label="중지 사유" value={stop} onChange={setStop} list={opts("FABRIC_STOP_REASON")} empty="고르세요" /><MemoField label="상세 사유" value={reason} onChange={setReason} maxLength={167} /></>}{open === "evidence" && <label className={form.field}>시험성적서 PDF<input type="file" accept="application/pdf,.pdf" onChange={e => setFile(e.target.files?.[0] ?? null)} /></label>}{(open === "resume" || open === "verify") && <p>{d?.code} · {d?.name}을(를) {names[open]} 처리합니다.</p>}
      <label><input type="checkbox" checked={confirmed} onChange={e => setConfirmed(e.target.checked)} />대상과 내용을 확인했습니다.</label>{error && <p role="alert">{error}</p>}{options.isError && <p role="alert">{materialFailure(options.error)}</p>}
    </Dialog></>;
}
