import { useState } from "react";
import { useSearchParams } from "react-router";
import { useQuery } from "@tanstack/react-query";
import { adminCall, isApiError } from "../../lib/api";
import { errorText } from "../../lib/errors";
import { SplitView } from "../../components/ui/SectionCard";
import styles from "../../components/ui/Page.module.css";
import form from "../../components/ui/Form.module.css";
import table from "../../components/ui/Table.module.css";
type Payout = { id: number; memberId: number; status: string; amount: number; requestedAt: string; canceledAt: string | null; completedAt: string | null; failedAt: string | null };
const base = "/api/admin/deposit-payouts";
const fail = (e: unknown) => isApiError(e) && e.status === 403 ? "예치금 조회 권한이 없습니다." : errorText(e);
const names: Record<string, string> = { REQUESTED: "신청", CANCELED: "취소", PROCESSING: "이체 중", COMPLETED: "완료", FAILED: "실패" };
export function DepositPayoutPage() {
  const [sp, setSp] = useSearchParams(); const id = sp.get("id");
  const [member, setMember] = useState(""), [filter, setFilter] = useState(""), [before, setBefore] = useState<number | null>(null), [history, setHistory] = useState<(number | null)[]>([]);
  const list = useQuery({ queryKey: ["deposit-payouts", filter, before], queryFn: () => adminCall<Payout[]>(`${base}?size=20${filter ? `&memberId=${filter}` : ""}${before === null ? "" : `&beforeId=${before}`}`) });
  const detail = useQuery({ queryKey: ["deposit-payout", id], queryFn: () => adminCall<Payout>(`${base}/${encodeURIComponent(id!)}`), enabled: !!id && /^\d+$/.test(id) });
  const row = detail.data;
  return <><div className={styles.pageHead}><h1>예치금 출금</h1><button onClick={() => { void list.refetch(); if (id) void detail.refetch(); }}>새로고침</button></div>
    <p>처리 기준이 정해지면 열립니다</p>
    <SplitView list={<><form onSubmit={e => { e.preventDefault(); setFilter(member); setBefore(null); setHistory([]); }}><label className={form.field}>회원 번호<input type="number" min="1" step="1" value={member} onChange={e => setMember(e.target.value)} /></label><button>조회</button></form>
      {list.isPending && <p>불러오는 중…</p>}{list.isError && <p role="alert">{fail(list.error)}</p>}
      {list.data && <><div className={table.wrap}><table className={table.table}><thead><tr><th>출금 번호</th><th>회원</th><th>금액</th><th>상태</th></tr></thead><tbody>
        {!list.data.length && <tr><td colSpan={4}>출금 신청이 없습니다.</td></tr>}
        {list.data.map(r => <tr key={r.id}><td><button onClick={() => setSp({ id: String(r.id) })}>출금 상세 #{r.id}</button></td><td>{r.memberId}</td><td>{r.amount.toLocaleString()}원</td><td>{names[r.status] ?? r.status}</td></tr>)}
      </tbody></table></div><button disabled={!history.length} onClick={() => { setBefore(history.at(-1) ?? null); setHistory(h => h.slice(0,-1)); }}>이전</button><button disabled={!list.data.length} onClick={() => { setHistory(h => [...h, before]); setBefore(list.data.at(-1)!.id); }}>다음</button></>}
    </>} detail={!id ? <p>출금 신청을 고르세요.</p> : !/^\d+$/.test(id) ? <p role="alert">잘못된 출금 번호입니다.</p> : <><h2>출금 상세 #{id}</h2>{detail.isPending && <p>불러오는 중…</p>}{detail.isError && <p role="alert">{fail(detail.error)}</p>}{row && <dl className={table.dl}>{[["회원 번호", row.memberId], ["금액", `${row.amount.toLocaleString()}원`], ["상태", names[row.status] ?? row.status], ["신청 시각", row.requestedAt], ["취소 시각", row.canceledAt], ["완료 시각", row.completedAt], ["실패 시각", row.failedAt]].map(([k,v]) => <div key={String(k)}><dt>{k}</dt><dd>{v ?? "미처리"}</dd></div>)}</dl>}</>} />
  </>;
}
