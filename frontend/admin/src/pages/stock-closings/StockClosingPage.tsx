import { useState } from "react";
import { useSearchParams } from "react-router";
import { useQuery } from "@tanstack/react-query";
import { adminCall, isApiError } from "../../lib/api";
import { errorText } from "../../lib/errors";
import { can, useMe } from "../../lib/session";
import { Dialog } from "../../components/ui/Dialog";
import { MemoField, SelectField } from "../../components/ui/DialogParts";
import { Pagination } from "../../components/ui/Pagination";
import { SplitView } from "../../components/ui/SectionCard";
import table from "../../components/ui/Table.module.css";
import styles from "../../components/ui/Page.module.css";
import form from "../../components/ui/Form.module.css";

type Month = { monthlyClosingId: number; closingYm: string; monthlyClosingStatusCd: string; closedAt: string | null; closedLedgerRowCnt: number | null; closedLedgerNetQty: number | null; openExceptionCnt: number | null; closingNoteCn: string | null; preClosedAt: string | null; finalizedAt: string | null; finalizedByAdminUserId: number | null; closingRevisionCnt: number; closingRevisionReasonCn: string | null; closingRevisionRequestedByAdminUserId: number | null; closingRevisionApprovedByAdminUserId: number | null; snapshotRecalculatedAt: string | null };
type Recon = { snapshotCompared: number; mismatches: { stockId: number; physicalQty: number; ledgerQty: number; startQty: number | null; endQty: number | null; monthDeltaQty: number }[]; negatives: number[] };
type Action = "pre-close" | "pre-close/cancel" | "close" | "revision" | "finalize";
const base = "/api/admin/stock-closings", menu = "INV_MONTHLY_CLOSING";
const states = [["OPEN", "진행 중"], ["PRE_CLOSED", "가마감"], ["CLOSED", "마감"], ["REVISION_ALLOWED", "수정 허용"], ["FINALIZED", "결산 확정"]] as const;
const name = (v: string) => states.find(([k]) => k === v)?.[1] ?? v;
const actions: Record<Action, string> = { "pre-close": "가마감", "pre-close/cancel": "가마감 취소", close: "월 마감", revision: "마감 수정 승인", finalize: "재고 결산 확정" };
const failure = (e: unknown) => isApiError(e) && e.status === 403 ? "권한 또는 전체 창고 담당 범위가 없어 처리할 수 없습니다." : isApiError(e) && e.status === 409 ? `마감 상태나 처리 조건이 바뀌었습니다. 최신 내용을 확인하세요. ${e.detail ?? ""} ${Array.isArray(e.body?.problems) ? e.body.problems.join(" · ") : ""}` : errorText(e);
const val = (v: string | number | null | undefined) => v == null ? "-" : String(v);

export function StockClosingPage() {
  const [sp, setSp] = useSearchParams();
  const ym = sp.get("ym") ?? "";
  const { data: me } = useMe();
  const [status, setStatus] = useState("");
  const [page, setPage] = useState(1), [size, setSize] = useState(50);
  const [open, setOpen] = useState<Action | null>(null);
  const [reason, setReason] = useState(""), [requester, setRequester] = useState("");
  const [confirmed, setConfirmed] = useState(false), [busy, setBusy] = useState(false);
  const [error, setError] = useState(""), [notice, setNotice] = useState("");
  const list = useQuery({ queryKey: ["stock-closings"], queryFn: () => adminCall<Month[]>(base), enabled: can(me, menu) });
  const reconciliation = useQuery({ queryKey: ["stock-closing-reconciliation", ym], queryFn: () => adminCall<Recon>(`${base}/${encodeURIComponent(ym)}/reconciliation`), enabled: /^\d{6}$/.test(ym) && can(me, menu) });
  const selected = list.data?.find(r => r.closingYm === ym);
  const rows = list.data?.filter(r => !status || r.monthlyClosingStatusCd === status) ?? [];
  const allWarehouses = !!me?.warehouseScopes.includes(-1);
  const write = can(me, menu, "WRITE") && allWarehouses, approve = can(me, menu, "APPROVE") && allWarehouses;
  const choose = (r: Month) => { setSp(p => { const n = new URLSearchParams(p); n.set("ym", r.closingYm); return n; }); setError(""); };
  const show = (a: Action) => { setOpen(a); setReason(""); setRequester(""); setConfirmed(false); setError(""); };
  const refresh = async () => { await list.refetch(); if (ym) await reconciliation.refetch(); };
  const submit = async () => {
    if (!open || !selected || !confirmed) return;
    setBusy(true); setError("");
    try {
      await adminCall(`${base}/${ym}/${open}`, { method: "POST", body: open === "finalize" ? undefined : JSON.stringify(open === "close" ? { note: reason.trim() } : open === "revision" ? { reason: reason.trim(), requestedByAdminUserId: Number(requester) } : {}) });
      setNotice(`${ym} ${actions[open]} 처리했습니다.`); setOpen(null); await refresh();
    } catch (e) { setError(failure(e)); if (isApiError(e) && e.status === 409) { setOpen(null); await refresh(); } }
    finally { setBusy(false); }
  };
  const r = reconciliation.data;
  return <>
    <div className={styles.pageHead}><h1 className={styles.title}>재고 월 마감</h1><button className={styles.toolSmall} onClick={refresh}>새로고침</button></div>
    {notice && <p role="status" className={form.notice}>{notice}</p>}{error && <p role="alert" className={form.alert}>{error}</p>}
    <p>월별 대사와 예외를 확인한 뒤 가마감·마감합니다. 모든 창고를 담당하는 관리자만 처리할 수 있습니다.</p>
    {me && !can(me, menu) ? <p role="alert">조회 권한이 없습니다.</p> : <SplitView list={<>
      <SelectField label="마감 상태" value={status} list={states} empty="전체" onChange={v => { setStatus(v); setPage(1); }} />
      <div className={table.wrap}><table className={table.table}><thead><tr><th>연월</th><th>상태</th><th>마감 시각</th><th>수정 횟수</th></tr></thead><tbody>
        {list.isPending && <tr><td colSpan={4}>불러오는 중…</td></tr>}{list.isError && <tr><td colSpan={4} role="alert">{failure(list.error)}</td></tr>}
        {list.data && !rows.length && <tr><td colSpan={4}>마감 대상 월이 없습니다.</td></tr>}
        {rows.slice((page - 1) * size, page * size).map(m => <tr key={m.monthlyClosingId} aria-selected={m.closingYm === ym}><td><button onClick={() => choose(m)}>{m.closingYm}</button></td><td>{name(m.monthlyClosingStatusCd)}</td><td>{val(m.closedAt)}</td><td>{m.closingRevisionCnt}</td></tr>)}
      </tbody></table></div>
      <Pagination page={page} size={size} total={rows.length} onPage={setPage} onSize={v => { setSize(v); setPage(1); }} />
    </>} detail={!ym ? <p>목록에서 연월을 고르세요.</p> : !selected ? <p>해당 연월의 마감 기록을 불러오지 못했습니다.</p> : <>
      <h2>{ym} · {name(selected.monthlyClosingStatusCd)}</h2>
      <dl className={table.dl}><dt>가마감 시각</dt><dd>{val(selected.preClosedAt)}</dd><dt>마감 시각</dt><dd>{val(selected.closedAt)}</dd><dt>마감 원장 행 수 · 순수량</dt><dd>{val(selected.closedLedgerRowCnt)} · {val(selected.closedLedgerNetQty)}</dd><dt>마감 시 미해결 예외 수</dt><dd>{val(selected.openExceptionCnt)}</dd><dt>마감 메모</dt><dd>{val(selected.closingNoteCn)}</dd><dt>수정 횟수 · 사유</dt><dd>{selected.closingRevisionCnt} · {val(selected.closingRevisionReasonCn)}</dd><dt>수정 요청자 · 승인자</dt><dd>{val(selected.closingRevisionRequestedByAdminUserId)} · {val(selected.closingRevisionApprovedByAdminUserId)}</dd><dt>스냅샷 재계산 시각</dt><dd>{val(selected.snapshotRecalculatedAt)}</dd><dt>결산 확정 시각</dt><dd>{val(selected.finalizedAt)}</dd><dt>결산 확정 관리자</dt><dd>{val(selected.finalizedByAdminUserId)}</dd></dl>
      {!allWarehouses && <p>전체 창고 담당 범위가 없어 조회만 할 수 있습니다.</p>}
      {write && selected.monthlyClosingStatusCd === "OPEN" && <button className={styles.toolSmall} onClick={() => show("pre-close")}>가마감</button>}
      {write && selected.monthlyClosingStatusCd === "PRE_CLOSED" && <button className={styles.toolSmall} onClick={() => show("pre-close/cancel")}>가마감 취소</button>}
      {write && ["OPEN", "PRE_CLOSED", "REVISION_ALLOWED"].includes(selected.monthlyClosingStatusCd) && <button className={styles.toolSmall} onClick={() => show("close")}>월 마감</button>}
      {approve && selected.monthlyClosingStatusCd === "CLOSED" && <button className={styles.toolSmall} onClick={() => show("revision")}>마감 수정 승인</button>}
      {approve && selected.monthlyClosingStatusCd === "CLOSED" && <button className={styles.toolSmall} onClick={() => show("finalize")}>재고 결산 확정</button>}
      {!approve && selected.monthlyClosingStatusCd === "CLOSED" && <p>결산 확정은 승인 권한과 전체 창고 담당 범위가 필요합니다.</p>}
      <h3>대사 결과</h3>{reconciliation.isPending && <p>대사 중…</p>}{reconciliation.isError && <p role="alert">{failure(reconciliation.error)}</p>}
      {r && <><p>월초·월말 스냅샷 비교 {r.snapshotCompared}건 · 조회된 불일치 {r.mismatches.length}건 · 말일 음수 {r.negatives.length}건</p>
        {r.negatives.length > 0 && <p role="alert">말일 수량이 음수인 재고: {r.negatives.join(", ")}</p>}
        <div className={table.wrap}><table className={table.table}><thead><tr><th>재고 번호</th><th>실재고</th><th>원장</th><th>월초</th><th>월말</th><th>월 증감</th></tr></thead><tbody>
          {!r.mismatches.length && <tr><td colSpan={6}>수량 불일치가 없습니다.</td></tr>}
          {r.mismatches.map(m => <tr key={m.stockId}><td>{m.stockId}</td><td>{m.physicalQty}</td><td>{m.ledgerQty}</td><td>{val(m.startQty)}</td><td>{val(m.endQty)}</td><td>{m.monthDeltaQty}</td></tr>)}
        </tbody></table></div>
      </>}
    </>} />}
    <Dialog title={open ? `${ym} ${actions[open]}` : "월 마감 처리"} open={!!open} onClose={() => { if (!busy) setOpen(null); }} actions={<><button disabled={busy} onClick={() => setOpen(null)}>취소</button><button disabled={busy || !confirmed || ((open === "close" || open === "revision") && !reason.trim()) || (open === "revision" && (!/^\d+$/.test(requester) || Number(requester) === me?.adminUserId))} onClick={submit}>확인 처리</button></>}>
      <p>{ym}의 현재 상태: {selected ? name(selected.monthlyClosingStatusCd) : "-"}</p>
      {open === "finalize" && <p>같은 달 정산과 앞 달 재고의 확정, 스냅샷 재계산 조건을 확인한 뒤 결산을 확정합니다. 확정 뒤에는 월 마감을 수정할 수 없습니다.</p>}
      {open === "revision" && <label className={form.field}>다시 열기를 요청한 관리자 번호<input className={form.control} inputMode="numeric" value={requester} onChange={e => setRequester(e.target.value)} /><span>승인자 자신을 요청자로 적을 수 없습니다.</span></label>}
      {(open === "close" || open === "revision") && <MemoField label="처리 사유" value={reason} onChange={setReason} maxLength={open === "close" ? 334 : 167} />}
      {open === "close" && <p>대사 불일치나 미해결 예외가 있으면 그대로 마감하는 사유를 적으세요.</p>}
      <label><input type="checkbox" checked={confirmed} onChange={e => setConfirmed(e.target.checked)} />대상 월과 처리 내용을 확인했습니다.</label>
      {error && <p role="alert">{error}</p>}
    </Dialog>
  </>;
}
