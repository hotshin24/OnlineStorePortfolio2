import { useState } from "react";
import { useSearchParams } from "react-router";
import { useQuery } from "@tanstack/react-query";
import { adminCall, isApiError } from "../../lib/api";
import { errorText } from "../../lib/errors";
import { can, useMe } from "../../lib/session";
import { Dialog } from "../../components/ui/Dialog";
import { MemoField, SelectField } from "../../components/ui/DialogParts";
import { Pagination } from "../../components/ui/Pagination";
import table from "../../components/ui/Table.module.css";
import styles from "../../components/ui/Page.module.css";
import form from "../../components/ui/Form.module.css";

type Row = { id: number; type: string; keyword: string; status: string; rowVersion: number; why?: string; targets?: string[]; bidirectional?: boolean; reason?: string; method?: string; exceptions?: string[]; uses?: string[]; sort?: number; startAt?: string; endAt?: string; registeredBy?: string; rejectionReason?: string; actions?: string[]; history?: (Row & { restorable: boolean })[]; impact?: { checkedCnt: number; matchedCnt: number; samples: string[] } };
type Input = { type: string; keyword: string; targets: string; exceptions: string; uses: string[]; bidirectional: boolean; reason: string; method: string; why: string; sort: string; startAt: string; endAt: string };
const TYPES = [["SYNONYM", "동의어"], ["RECOMMEND", "추천 검색어"], ["BLOCKED", "금칙어"]] as const;
const STATUS = [["REVIEW_REQUESTED", "승인 대기"], ["ACTIVE", "사용 중"], ["REJECTED", "반려"], ["ENDED", "종료"]] as const;
const USES = [["SEARCH", "검색"], ["REVIEW", "상품평"], ["QNA", "상품 Q&A"], ["INQUIRY", "문의"]] as const;
const base = "/api/admin/search-dictionary";
const text = (items: readonly (readonly [string, string])[], value: string) => items.find(x => x[0] === value)?.[1] ?? value;
const failure = (e: unknown) => isApiError(e) && e.status === 403 ? "이 작업의 권한이 없습니다." : isApiError(e) && e.status === 409 ? `${e.detail ?? "다른 관리자가 내용을 바꿨습니다."} 창을 닫고 최신 내용을 확인하세요.` : errorText(e);
const fresh = (r?: Row): Input => ({ type: r?.type ?? "SYNONYM", keyword: r?.keyword ?? "", targets: r?.targets?.join("\n") ?? "", exceptions: r?.exceptions?.join("\n") ?? "", uses: r?.uses ?? [], bidirectional: r?.bidirectional ?? false, reason: r?.reason ?? "PROFANITY", method: r?.method ?? "EXACT_WORD", why: "", sort: String(r?.sort ?? 0), startAt: r?.startAt?.slice(0, 16) ?? "", endAt: r?.endAt?.slice(0, 16) ?? "" });
const lines = (s: string) => s.split(/\n/).map(x => x.trim()).filter(Boolean);

export function SearchDictionaryPage() {
  const { data: me } = useMe();
  const [sp, setSp] = useSearchParams();
  const id = Number(sp.get("id") ?? 0);
  const [page, setPage] = useState(1), [size, setSize] = useState(50), [keyword, setKeyword] = useState(""), [type, setType] = useState(""), [status, setStatus] = useState("");
  const [open, setOpen] = useState(""), [draft, setDraft] = useState<Input>(fresh()), [reason, setReason] = useState(""), [targetId, setTargetId] = useState<number>(), [confirmed, setConfirmed] = useState(false), [busy, setBusy] = useState(false), [error, setError] = useState(""), [conflict, setConflict] = useState(false), [notice, setNotice] = useState(""), [impact, setImpact] = useState<Row["impact"]>();
  const read = can(me, "PRM_SEARCH_DICTIONARY"), write = can(me, "PRM_SEARCH_DICTIONARY", "WRITE");
  const list = useQuery({ queryKey: ["dictionary", page, size, keyword, type, status], queryFn: () => adminCall<{ items: Row[]; totalCnt: number }>(`${base}?${new URLSearchParams({ page: String(page - 1), size: String(size), keyword, type, status })}`), enabled: read });
  const one = useQuery({ queryKey: ["dictionary", id], queryFn: () => adminCall<Row>(`${base}/${id}`), enabled: read && id > 0 });
  const d = one.data;
  const [snapshot, setSnapshot] = useState<Row>();
  const show = (action: string, target?: number) => { setSnapshot(d); setOpen(action); setDraft(fresh(action === "change" ? d : undefined)); setReason(""); setConfirmed(false); setError(""); setConflict(false); setTargetId(target); setImpact(undefined); };
  const payload = () => ({ type: draft.type, keyword: draft.keyword, why: draft.why, ...(draft.type === "SYNONYM" ? { targets: lines(draft.targets), bidirectional: draft.bidirectional } : draft.type === "BLOCKED" ? { reason: draft.reason, method: draft.method, exceptions: lines(draft.exceptions), uses: draft.uses } : { sort: Number(draft.sort), startAt: draft.startAt || null, endAt: draft.endAt || null }), ...(open === "change" && snapshot ? { previousId: snapshot.id, previousRowVersion: snapshot.rowVersion } : {}) });
  const save = async (preview = false) => {
    setBusy(true); setError("");
    try {
      if (preview) { setImpact(await adminCall<Row["impact"]>(`${base}/preview`, { method: "POST", body: JSON.stringify(payload()) })); return; }
      const saved = await adminCall<Row>(open === "new" || open === "change" ? base : `${base}/${snapshot?.id}/${open}`, { method: "POST", body: JSON.stringify(open === "new" || open === "change" ? payload() : { reason, rowVersion: snapshot?.rowVersion, ...(open === "restore" ? { targetId } : {}) }) });
      setSp({ id: String(saved.id) }); setOpen(""); setNotice("처리한 내용을 저장했습니다."); await Promise.all([list.refetch(), one.refetch()]);
    } catch (e) { setError(failure(e)); setConflict(isApiError(e) && e.status === 409); if (isApiError(e) && e.status === 409) await Promise.all([list.refetch(), one.refetch()]); } finally { setBusy(false); }
  };
  const field = (label: string, key: "keyword" | "sort" | "startAt" | "endAt", kind = "text") => <label className={form.field}><span>{label}</span><input className={form.control} type={kind} value={draft[key]} maxLength={key === "keyword" ? 34 : undefined} onChange={e => setDraft({ ...draft, [key]: e.target.value })} /></label>;
  const creating = open === "new" || open === "change";
  const names: Record<string, string> = { new: "새 낱말", change: "새 버전", approve: "승인", reject: "반려", end: "사용 종료", restore: "앞 버전 복원" };
  if (me && !read) return <p role="alert">검색 사전을 조회할 권한이 없습니다.</p>;
  return <>
    <div className={styles.pageHead}><h1 className={styles.title}>검색 사전</h1>{write && <button onClick={() => show("new")}>새 낱말</button>}</div>
    {notice && <p role="status">{notice}</p>}
    <div className={styles.filters}><label className={form.field}>낱말 찾기<input className={form.control} value={keyword} onChange={e => { setKeyword(e.target.value); setPage(1); }} /></label><SelectField label="유형" value={type} onChange={v => { setType(v); setPage(1); }} list={TYPES} empty="전체" /><SelectField label="상태" value={status} onChange={v => { setStatus(v); setPage(1); }} list={STATUS} empty="전체" /></div>
    <section aria-label="목록"><div className={table.wrap}><table className={table.table}><thead><tr><th>낱말</th><th>유형</th><th>상태</th><th>등록자</th></tr></thead><tbody>
      {list.isPending && <tr><td colSpan={4}>불러오는 중…</td></tr>}{list.isError && <tr><td colSpan={4} role="alert">{failure(list.error)} <button onClick={() => void list.refetch()}>다시 불러오기</button></td></tr>}{list.data?.items.length === 0 && <tr><td colSpan={4}>조건에 맞는 낱말이 없습니다.</td></tr>}
      {list.data?.items.map(r => <tr key={r.id} aria-selected={id === r.id}><td><button onClick={() => setSp({ id: String(r.id) })}>{r.keyword}</button></td><td>{text(TYPES, r.type)}</td><td>{text(STATUS, r.status)}</td><td>{r.registeredBy ?? "-"}</td></tr>)}
    </tbody></table></div><Pagination page={page} size={size} total={list.data?.totalCnt ?? 0} onPage={setPage} onSize={n => { setSize(n); setPage(1); }} /></section>
    <section aria-label="상세" className={styles.card}>{!id ? <p>목록에서 낱말을 고르세요.</p> : one.isError ? <p role="alert">{failure(one.error)}</p> : !d ? <p>불러오는 중…</p> : <>
      <h2>{d.keyword} · {text(STATUS, d.status)}</h2><dl className={table.dl}><dt>유형</dt><dd>{text(TYPES, d.type)}</dd><dt>등록 사유</dt><dd>{d.why ?? "-"}</dd>{d.type === "SYNONYM" && <><dt>바꿔 찾을 말</dt><dd>{d.targets?.join(", ")}</dd><dt>양방향</dt><dd>{d.bidirectional ? "예" : "아니오"}</dd></>}{d.type === "RECOMMEND" && <><dt>순서</dt><dd>{d.sort}</dd><dt>노출 기간</dt><dd>{d.startAt ?? "제한 없음"} ~ {d.endAt ?? "제한 없음"}</dd></>}{d.type === "BLOCKED" && <><dt>막는 사유·방법</dt><dd>{d.reason} · {d.method}</dd><dt>적용 위치</dt><dd>{d.uses?.map(u => text(USES, u)).join(", ")}</dd><dt>예외</dt><dd>{d.exceptions?.join(", ") || "없음"}</dd><dt>반려 사유</dt><dd>{d.rejectionReason ?? "-"}</dd></>}</dl>
      {d.impact && <div><p>영향 확인: 최근 {d.impact.checkedCnt}개 중 {d.impact.matchedCnt}개</p>{d.impact.samples.map((s, i) => <blockquote key={i}>{s}</blockquote>)}</div>}
      <div className={styles.rowTools}>{d.actions?.map(a => { const key = ({ APPROVE: "approve", REJECT: "reject", WITHDRAW: "end", CHANGE: "change", END: "end" } as Record<string, string>)[a]; return key && can(me, "PRM_SEARCH_DICTIONARY", a === "APPROVE" || a === "REJECT" ? "APPROVE" : "WRITE") ? <button key={a} onClick={() => show(key)}>{a === "WITHDRAW" ? "승인 요청 거두기" : names[key]}</button> : null; })}</div>
      <h3>앞 버전</h3>{d.history?.length ? <ul>{d.history.map(h => <li key={h.id}>{h.keyword} · {text(STATUS, h.status)} {h.restorable && write && <button onClick={() => show("restore", h.id)}>이 버전 복원</button>}</li>)}</ul> : <p>앞 버전이 없습니다.</p>}
    </>}</section>
    <Dialog title={names[open] ?? "처리"} open={!!open} onClose={() => !busy && setOpen("")} actions={<><button disabled={busy} onClick={() => setOpen("")}>취소</button><button disabled={busy || conflict || !confirmed || (creating ? !draft.keyword.trim() || !draft.why.trim() : open !== "approve" && !reason.trim())} onClick={() => void save()}>확인 처리</button></>}>
      {creating ? <><SelectField label="유형" value={draft.type} onChange={v => setDraft({ ...fresh(), type: v })} list={TYPES} disabled={open === "change"} />{field("낱말", "keyword")}{draft.type === "SYNONYM" && <><MemoField label="바꿔 찾을 말 (한 줄에 하나)" value={draft.targets} onChange={v => setDraft({ ...draft, targets: v })} maxLength={1000} /><label><input type="checkbox" checked={draft.bidirectional} onChange={e => setDraft({ ...draft, bidirectional: e.target.checked })} />양방향으로 찾기</label></>}{draft.type === "RECOMMEND" && <>{field("순서", "sort", "number")}{field("노출 시작", "startAt", "datetime-local")}{field("노출 종료", "endAt", "datetime-local")}</>}{draft.type === "BLOCKED" && <><SelectField label="막는 사유" value={draft.reason} onChange={v => setDraft({ ...draft, reason: v })} list={[["PROFANITY", "욕설"], ["SEXUAL", "성적 표현"], ["HATE", "혐오"], ["ILLEGAL_ADVERTISEMENT", "불법 광고"]]} /><SelectField label="찾는 방법" value={draft.method} onChange={v => setDraft({ ...draft, method: v })} list={[["EXACT_WORD", "단어 일치"], ["CONTAINS", "포함"]]} />{USES.map(([v, label]) => <label key={v}><input type="checkbox" checked={draft.uses.includes(v)} onChange={e => setDraft({ ...draft, uses: e.target.checked ? [...draft.uses, v] : draft.uses.filter(x => x !== v) })} />{label}</label>)}<MemoField label="예외 낱말 (한 줄에 하나)" value={draft.exceptions} onChange={v => setDraft({ ...draft, exceptions: v })} maxLength={1000} /><button disabled={busy} onClick={() => void save(true)}>영향 미리 보기</button>{impact && <p>확인 {impact.checkedCnt}개 · 영향 {impact.matchedCnt}개</p>}</>}<MemoField label="등록·변경 사유" maxLength={167} value={draft.why} onChange={v => setDraft({ ...draft, why: v })} /></> : <><p>{d?.keyword}에 대해 {names[open]}합니다.</p>{open !== "approve" && <MemoField label="처리 사유" maxLength={167} value={reason} onChange={setReason} />}</>}
      <label><input type="checkbox" checked={confirmed} onChange={e => setConfirmed(e.target.checked)} />대상과 내용을 확인했습니다.</label>{error && <p role="alert">{error}</p>}
    </Dialog>
  </>;
}
