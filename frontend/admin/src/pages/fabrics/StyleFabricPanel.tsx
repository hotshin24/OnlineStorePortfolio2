import { useState } from "react";
import { Link } from "react-router";
import { useQuery, useQueryClient } from "@tanstack/react-query";
import { adminCall, adminDownload, isApiError } from "../../lib/api";
import { can, useMe } from "../../lib/session";
import { Dialog } from "../../components/ui/Dialog";
import { materialFailure } from "./materialFailure";
import { dateTime } from "../../lib/format";
import styles from "../../components/ui/Page.module.css";
import form from "../../components/ui/Form.module.css";
type Slot = { colorId: number | null; piece: number; part: string };
type Part = { fiber: string; rate: number };
type Row = Slot & { styleFabricId: number; rowVersion: number; fabricId: number; fabricCode: string; fabricName: string; partName: string | null; fabricVersion: number; currentVersion: number; composition: Part[]; inNotice: boolean; startYm: string | null; endYm: string | null; state: string; registeredByAdminUserId: number; registeredByName: string; verifiedByName: string | null; verifiedAt: string | null; endedAt: string | null; hasFinishedEvidence: boolean };
type Data = { rows: Row[]; pieces: { piece: number; name: string }[]; textNow: string | null; textAfter: string | null; outdated: boolean; waiting: (Slot & { claimsToStop: { claimId: number; text: string }[] })[] };
type Fabric = { originalComposition?: Part[]; partName?: string; inNotice?: boolean; startYm?: string; endYm?: string; custom?: boolean; file?: File; fabricId: number; code: string; name: string; composition: Part[]; version: number };
const parts: Record<string, string> = { SHELL: "겉감", LINING: "안감", FILLING: "충전재", TRIM: "장식" };
const states: Record<string, string> = { PENDING: "확인 대기", CURRENT: "사용 중", ENDED: "종료" };
const key = (r: Slot) => `${r.colorId ?? "-"}/${r.piece}/${r.part}`;
export function StyleFabricPanel({ styleId, colors }: { styleId: number; colors: { id: number; name: string }[] }) {
  const { data: me } = useMe();
  const read = can(me, "PRD_STYLE"), write = can(me, "PRD_STYLE", "WRITE"), approve = can(me, "PRD_STYLE", "APPROVE"), master = can(me, "PRD_MASTER");
  const client = useQueryClient(), base = `/api/admin/styles/${styleId}/fabrics`;
  const list = useQuery({ queryKey: ["styleFabrics", styleId], queryFn: () => adminCall<Data>(base), enabled: read });
  const [slot, setSlot] = useState<Slot>({ colorId: null, piece: 1, part: "SHELL" });
  const [mode, setMode] = useState(""), [snapshot, setSnapshot] = useState<Row[]>([]), [chosen, setChosen] = useState<Fabric[]>([]), [keyword, setKeyword] = useState("");
  const [busy, setBusy] = useState(false), [conflict, setConflict] = useState(false), [confirmed, setConfirmed] = useState(false), [error, setError] = useState(""), [notice, setNotice] = useState("");
  const fabrics = useQuery({ queryKey: ["linkFabricSearch", keyword], queryFn: () => adminCall<{ items: Fabric[]; totalCnt: number }>(`/api/admin/fabrics?used=true&keyword=${encodeURIComponent(keyword)}&size=100&page=1`), enabled: mode === "save" && master });
  const options = useQuery({ queryKey: ["fabricOptions"], queryFn: () => adminCall<Record<string, { code: string; name: string }[]>>("/api/admin/fabrics/options"), enabled: read && master });
  const composition = (p: Part[]) => p.map(x => `${options.data?.FIBER?.find(f => f.code === x.fiber)?.name ?? x.fiber} ${x.rate}%`).join(", ");
  const show = (action: string, target = slot) => {
    setSlot(target); setSnapshot((list.data?.rows ?? []).filter(r => key(r) === key(target) && r.state === (action === "end" ? "CURRENT" : "PENDING")));
    setChosen([]); setKeyword(""); setMode(action); setError(""); setConflict(false); setConfirmed(false);
  };
  const mutate = async () => {
    if (busy || conflict) return;
    setBusy(true); setError("");
    try {
      const rows = [];
      for (const f of mode === "save" ? chosen : []) {
        let finishedEvidence: string | undefined;
        if (f.file) { const body = new FormData(); body.append("file", f.file); finishedEvidence = (await adminCall<{ path: string }>(`${base}/evidence`, { method: "POST", body })).path; }
        rows.push({ fabricId: f.fabricId, partName: f.partName || null, inNotice: f.inNotice !== false, startYm: f.startYm?.replace("-", "") || null, endYm: f.endYm?.replace("-", "") || null, ...(f.custom ? { composition: f.composition } : {}), finishedEvidence });
      }
      await adminCall(base + (mode === "verify" || mode === "end" ? `/${mode}` : ""), { method: mode === "verify" || mode === "end" ? "POST" : "PUT", body: JSON.stringify({ slot: { colorId: slot.colorId, piece: slot.piece, part: slot.part }, seen: snapshot.map(r => ({ id: r.styleFabricId, rowVersion: r.rowVersion })), ...(mode === "save" || mode === "remove" ? { rows } : {}) }) });
      setMode(""); setNotice("상품 원단 처리를 저장했습니다."); await list.refetch();
      await Promise.all([client.invalidateQueries({ queryKey: ["claimFabricChoices", styleId] }), client.invalidateQueries({ queryKey: ["functionalClaims", styleId] }), client.invalidateQueries({ queryKey: ["style", String(styleId)] })]);
    } catch (e) { setError(materialFailure(e)); if (isApiError(e) && e.status === 409) { setConflict(true); await list.refetch(); } }
    finally { setBusy(false); }
  };
  if (!read) return null;
  const data = list.data, active = (data?.rows ?? []).filter(r => r.state !== "ENDED");
  const groups = [...new Map(active.map(r => [key(r), r])).values()];
  const edit = (id: number, changes: Partial<Fabric>) => setChosen(chosen.map(f => f.fabricId === id ? { ...f, ...changes } : f));
  const valid = chosen.every(f => (slot.part !== "SHELL" || f.inNotice !== false) && (!f.startYm || !f.endYm || f.startYm <= f.endYm) && (!f.custom || (!!f.file && f.composition.length > 0 && f.composition.every(p => p.fiber && p.rate > 0 && p.rate <= 100) && new Set(f.composition.map(p => p.fiber)).size === f.composition.length && f.composition.reduce((a,p) => a + p.rate, 0) === 100)));
  const title = mode === "save" ? "원단 연결" : mode === "remove" ? "대기 원단 빼기" : mode === "verify" ? "원단 연결 확인" : "원단 연결 종료";
  const slotLabel = (r: Slot) => `${r.colorId == null ? "모든 컬러" : colors.find(c => c.id === r.colorId)?.name ?? r.colorId} · 구성품 ${r.piece} · ${parts[r.part]}`;
  return <section className={styles.block} style={{ overflowWrap: "anywhere", minWidth: 0 }} aria-label="상품 원단"><h2>상품 원단</h2>
    <p>컬러·구성품·부위별로 연결하고 다른 승인자가 확인합니다. 확인 전에는 고객 소재 표시가 바뀌지 않습니다.</p>
    <Link to={`/products/functional-claims?styleId=${styleId}`}>기능성 표시 관리</Link><button disabled={busy} onClick={() => void list.refetch()}>원단 새로고침</button>
    {notice && <p role="status">{notice}</p>}{list.isPending && <p>불러오는 중…</p>}{list.isError && <p role="alert">{materialFailure(list.error)}</p>}
    {data && <><p>현재 소재 표시: {data.textNow ?? "기존 상품 고시 유지"}</p>{data.textAfter && <p>확인 후 소재 표시: {data.textAfter}</p>}{data.outdated && <p role="alert">원단 혼용률 버전이 바뀌었습니다. 새로 연결하고 확인하세요.</p>}
      {write && <><label className={form.field}>원단 컬러<select aria-label="원단 컬러" value={slot.colorId ?? ""} onChange={e => setSlot({ ...slot, colorId: e.target.value ? Number(e.target.value) : null })}><option value="">모든 컬러</option>{colors.map(c => <option key={c.id} value={c.id}>{c.name}</option>)}</select></label>
      <label className={form.field}>원단 구성품<select aria-label="원단 구성품" value={slot.piece} onChange={e => setSlot({ ...slot, piece: Number(e.target.value) })}>{(data.pieces.length ? data.pieces : [{ piece: 1, name: "본품" }]).map(p => <option key={p.piece} value={p.piece}>{p.name || `구성품 ${p.piece}`}</option>)}</select></label>
      <label className={form.field}>원단 용도<select aria-label="원단 용도" value={slot.part} onChange={e => setSlot({ ...slot, part: e.target.value })}>{Object.entries(parts).map(([v,n]) => <option key={v} value={v}>{n}</option>)}</select></label>
      {master ? <button onClick={() => show("save")}>원단 연결</button> : <p>원단 찾기는 상품 마스터 조회 권한이 필요합니다.</p>}</>}
      {!active.length && <p>연결된 원단이 없습니다.</p>}
      {groups.map(g => { const rows = active.filter(r => key(r) === key(g)), pending = rows.filter(r => r.state === "PENDING"), current = rows.filter(r => r.state === "CURRENT"); return <div key={key(g)}><h3>{slotLabel(g)}</h3>
        <ul>{rows.map(r => <li key={r.styleFabricId}>{r.fabricCode} · {r.fabricName} · {states[r.state]} · {composition(r.composition)} · 연결 v{r.fabricVersion} / 현재 v{r.currentVersion} · {r.inNotice ? "고시 포함" : "고시 제외"} · 제조 {r.startYm ?? "제한 없음"} ~ {r.endYm ?? "제한 없음"} · 부위 {r.partName ?? parts[r.part]} · 등록 {r.registeredByName}{r.verifiedAt && ` · 확인 ${r.verifiedByName} ${dateTime(r.verifiedAt)}`}{r.hasFinishedEvidence && <button onClick={() => void adminDownload(`${base}/${r.styleFabricId}/evidence`).catch(e => setNotice(materialFailure(e)))}>완제품 성적서</button>}</li>)}</ul>
        {write && pending.length > 0 && <button onClick={() => show("remove", g)}>대기 원단 빼기</button>}
        {approve && pending.length > 0 && <button disabled={pending.some(r => r.registeredByAdminUserId === me?.adminUserId)} onClick={() => show("verify", g)}>원단 연결 확인</button>}
        {approve && pending.some(r => r.registeredByAdminUserId === me?.adminUserId) && <p>등록한 사람은 원단 연결을 확인할 수 없습니다. 다른 승인자에게 요청하세요.</p>}
        {approve && current.length > 0 && g.part !== "SHELL" && <button disabled={current.some(r => r.registeredByAdminUserId === me?.adminUserId)} onClick={() => show("end", g)}>원단 연결 종료</button>}
      </div>; })}
      <details><summary>종료된 원단 이력</summary><ul>{data.rows.filter(r => r.state === "ENDED").map(r => <li key={r.styleFabricId}>{slotLabel(r)} · {r.fabricCode} · {composition(r.composition)} · v{r.fabricVersion} · 확인 {r.verifiedByName} {dateTime(r.verifiedAt)} · 종료 {dateTime(r.endedAt)}</li>)}</ul></details>
    </>}
    <Dialog open={!!mode} title={title} onClose={() => !busy && setMode("")} actions={<><button disabled={busy} onClick={() => setMode("")}>취소</button><button disabled={busy || conflict || !confirmed || (mode === "save" && (!chosen.length || !valid))} onClick={() => void mutate()}>확인 처리</button></>}>
      <p>{slotLabel(slot)}</p>
      {mode === "save" && <><p>이 자리의 대기 원단 전체를 선택한 원단으로 교체합니다. 기본값은 원단 혼용률과 고시 포함입니다. 혼용률을 다르게 적으면 완제품 성적서가 필요합니다.</p><label className={form.field}>연결할 원단 찾기<input value={keyword} onChange={e => setKeyword(e.target.value)} /></label>
        {fabrics.isPending && <p>불러오는 중…</p>}{fabrics.isError && <p role="alert">{materialFailure(fabrics.error)}</p>}{fabrics.data?.items.length === 0 && <p>조건에 맞는 원단이 없습니다.</p>}{fabrics.data && fabrics.data.totalCnt > 100 && <p>검색 결과가 많습니다. 코드나 이름을 더 입력하세요.</p>}
        {fabrics.data?.items.map(f => <p key={f.fabricId}><button disabled={chosen.length >= 10 || chosen.some(c => c.fabricId === f.fabricId)} onClick={() => setChosen([...chosen, { ...f, originalComposition: f.composition }])}>{f.code} · {f.name} 연결 선택</button> {composition(f.composition)} · v{f.version}</p>)}
        <ul>{chosen.map(f => <li key={f.fabricId}>{f.code} · {composition(f.composition)}
          <label className={form.field}>부위 이름 {f.code}<input maxLength={34} value={f.partName ?? ""} onChange={e => edit(f.fabricId, { partName: e.target.value })} /></label>
          <label><input type="checkbox" checked={f.inNotice !== false} disabled={slot.part === "SHELL"} onChange={e => edit(f.fabricId, { inNotice: e.target.checked })} />고시 포함 {f.code}</label>
          <label className={form.field}>제조 시작 연월 {f.code}<input type="month" value={f.startYm ?? ""} onChange={e => edit(f.fabricId, { startYm: e.target.value })} /></label>
          <label className={form.field}>제조 종료 연월 {f.code}<input type="month" value={f.endYm ?? ""} onChange={e => edit(f.fabricId, { endYm: e.target.value })} /></label>
          <label><input type="checkbox" checked={f.custom ?? false} onChange={e => edit(f.fabricId, { custom: e.target.checked, ...(!e.target.checked ? { composition: f.originalComposition ?? f.composition } : {}) })} />표시 혼용률 별도 입력 {f.code}</label>
          {f.custom && <><p>비율 합계는 100%여야 합니다.</p>{f.composition.map((p,i) => <div key={i}><label>소재 {i+1} {f.code}<select value={p.fiber} onChange={e => edit(f.fabricId, { composition: f.composition.map((x,j) => i === j ? { ...x, fiber: e.target.value } : x) })}>{options.data?.FIBER?.map(x => <option key={x.code} value={x.code}>{x.name}</option>)}</select></label><label>비율 {i+1} {f.code}<input type="number" min={1} max={100} value={p.rate} onChange={e => edit(f.fabricId, { composition: f.composition.map((x,j) => i === j ? { ...x, rate: Number(e.target.value) } : x) })} /></label><button onClick={() => edit(f.fabricId, { composition: f.composition.filter((_,j) => i !== j) })}>소재 빼기 {i+1} {f.code}</button></div>)}<button disabled={f.composition.length >= 10} onClick={() => edit(f.fabricId, { composition: [...f.composition, { fiber: options.data?.FIBER?.[0]?.code ?? "", rate: 0 }] })}>소재 추가 {f.code}</button></>}
          <label className={form.field}>완제품 성적서 PDF {f.code}<input type="file" accept="application/pdf,.pdf" onChange={e => edit(f.fabricId, { file: e.target.files?.[0] })} /></label>
          <button onClick={() => setChosen(chosen.filter(c => c.fabricId !== f.fabricId))}>선택 빼기 {f.code}</button></li>)}</ul></>}
      {mode === "remove" && <p>이 자리의 대기 원단을 모두 뺍니다. 사용 중인 원단은 유지됩니다.</p>}
      {mode === "verify" && <><p>대기 원단을 확인하면 기존 원단은 이력으로 남습니다.</p>{data?.waiting.find(w => key(w) === key(slot))?.claimsToStop.map(c => <p key={c.claimId}>내려갈 기능성 표시: {c.text}</p>)}</>}
      {mode === "end" && <p>이 자리의 사용 중인 원단을 모두 종료합니다. 근거를 잃는 기능성 표시도 내려갑니다. 겉감은 새 원단으로 교체해야 합니다.</p>}
      {snapshot.map(r => <p key={r.styleFabricId}>{r.fabricCode} · {r.fabricName} · {composition(r.composition)} · 행 버전 {r.rowVersion}</p>)}
      <label><input type="checkbox" checked={confirmed} onChange={e => setConfirmed(e.target.checked)} />대상과 내용을 확인했습니다.</label>
      {error && <p role="alert">{error}</p>}{conflict && <p>창을 닫고 새 내용을 확인한 뒤 다시 처리하세요.</p>}
    </Dialog>
  </section>;
}
