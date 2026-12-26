import { useState } from "react";
import { useSearchParams } from "react-router";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { adminCall, isApiError } from "../../lib/api";
import { errorText } from "../../lib/errors";
import { can, useMe } from "../../lib/session";
import { SplitView } from "../../components/ui/SectionCard";
import { PaymentTabs } from "./PaymentTabs";
import styles from "../../components/ui/Page.module.css";
import form from "../../components/ui/Form.module.css";
import table from "../../components/ui/Table.module.css";
// C33-044 관리자 전용 결재·이체 응답 계약.
type Payout = { id: number; memberId: number; status: string; amount: number; requestedAt: string; canceledAt: string | null; completedAt: string | null; failedAt: string | null; transferRequestedByAdminUserId: number | null; transferRequestedAt: string | null; approvedByAdminUserId: number | null; approvedAt: string | null; transferReferenceNo: string | null; inquiryCount: number; retryCount: number; manualCheckRequired: boolean; failureReason: string | null; rejectionReason: string | null };
const base = "/api/admin/deposit-payouts";
const names: Record<string, string> = { REQUESTED: "신청", CANCELED: "취소", TRANSFERRING: "이체 중", COMPLETED: "완료", FAILED: "실패" };
const fail = (e: unknown) => isApiError(e) && e.status === 403 ? "이 작업의 권한이 없거나 본인이 요청한 출금은 승인할 수 없습니다." : isApiError(e) && e.status === 409 ? "상태가 변경되었거나 결과 조회 시각 전입니다. 새로고침으로 최신 상태를 확인하세요." : errorText(e);
export function DepositPayoutPage() {
  const { data: me } = useMe(); const read = can(me, "PAY_DEPOSIT");
  const [sp, setSp] = useSearchParams(); const id = sp.get("id");
  const validId = !!id && /^[1-9]\d*$/.test(id) && Number.isSafeInteger(Number(id));
  const [member, setMember] = useState(""), [filter, setFilter] = useState("");
  const [status, setStatus] = useState(""), [from, setFrom] = useState(""), [to, setTo] = useState("");
  const [before, setBefore] = useState<number | null>(null), [history, setHistory] = useState<(number | null)[]>([]);
  const [inputError, setInputError] = useState("");
  const list = useQuery({ queryKey: ["deposit-payouts", filter, before], queryFn: () => adminCall<Payout[]>(`${base}?size=20${filter ? `&memberId=${encodeURIComponent(filter)}` : ""}${before === null ? "" : `&beforeId=${before}`}`), enabled: read });
  const detail = useQuery({ queryKey: ["deposit-payout", id], queryFn: () => adminCall<Payout>(`${base}/${encodeURIComponent(id!)}`), enabled: read && validId });
  const client = useQueryClient();
  const [reason, setReason] = useState("");
  const action = useMutation({
    mutationFn: ({ payoutId, kind, reason }: { payoutId: number; kind: string; reason?: string }) => adminCall<Payout>(`${base}/${payoutId}/${kind}`, { method: "POST", ...(kind === "reject" ? { body: JSON.stringify({ reason }) } : {}) }),
    onSuccess: data => { client.setQueryData(["deposit-payout", String(data.id)], data); setReason(""); },
    onSettled: () => { void client.invalidateQueries({ queryKey: ["deposit-payouts"] }); void client.invalidateQueries({ queryKey: ["deposit-payout"] }); },
  });
  const row = detail.data;
  const write = can(me, "PAY_DEPOSIT", "WRITE"), approve = can(me, "PAY_DEPOSIT", "APPROVE");
  const awaiting = row?.status === "REQUESTED" && row.transferRequestedByAdminUserId != null && row.approvedByAdminUserId == null;
  const own = row?.transferRequestedByAdminUserId === me?.adminUserId;
  const blocked = action.isPending || detail.isFetching || detail.isError;
  const run = (kind: string) => { if (row) action.mutate({ payoutId: row.id, kind, reason: reason.trim() }); };
  const statusName = (p: Payout) => p.status === "REQUESTED" && p.transferRequestedByAdminUserId != null && p.approvedByAdminUserId == null ? "승인 대기" : names[p.status] ?? p.status;
  const rows = list.data?.filter(r => (!status || r.status === status) && (!from || r.requestedAt.slice(0, 10) >= from) && (!to || r.requestedAt.slice(0, 10) <= to));
  return <main data-testid="deposit-payout-page">
    <div className={styles.pageHead}><h1>예치금 출금</h1><button disabled={!read || list.isFetching || detail.isFetching} onClick={() => { void list.refetch(); if (validId) void detail.refetch(); }}>새로고침</button></div>
    <PaymentTabs />
    <p role="note">테스트용 은행을 사용하는 검수 화면입니다. 실제 은행 이체는 연결되어 있지 않습니다.</p>

    {me && !read ? <p role="alert">예치금 조회 권한이 없습니다.</p> : <SplitView list={<>
      <form data-testid="deposit-payout-filters" onSubmit={e => {
        e.preventDefault();
        if (member && (!/^[1-9]\d*$/.test(member) || !Number.isSafeInteger(Number(member)))) { setInputError("회원 번호는 양의 정수로 입력하세요."); return; }
        if (from && to && from > to) { setInputError("시작일은 종료일보다 늦을 수 없습니다."); return; }
        setInputError(""); setFilter(member); setBefore(null); setHistory([]);
      }}>
        <label className={form.field}>회원 번호<input inputMode="numeric" value={member} onChange={e => setMember(e.target.value)} /></label>
        <label className={form.field}>상태<select value={status} onChange={e => setStatus(e.target.value)}><option value="">전체</option>{Object.entries(names).map(([v, text]) => <option key={v} value={v}>{text}</option>)}</select></label>
        <label className={form.field}>신청 시작일<input type="date" value={from} max={to || undefined} onChange={e => setFrom(e.target.value)} /></label>
        <label className={form.field}>신청 종료일<input type="date" value={to} min={from || undefined} onChange={e => setTo(e.target.value)} /></label>
        <button disabled={!read || list.isFetching}>조회</button>
      </form>
      <p>회원 번호는 전체 목록에서 검색합니다. 상태·기간은 현재 조회한 20건 안에서 바로 적용됩니다. 검색 결과가 없어도 다음 쪽에 신청이 있을 수 있습니다.</p>
      {inputError && <p role="alert">{inputError}</p>}
      {list.isFetching && <p>불러오는 중…</p>}{list.isError && <p role="alert">{fail(list.error)}</p>}
      {rows && <><div className={table.wrap}><table className={table.table} data-testid="deposit-payout-list"><thead><tr><th>신청 번호</th><th>회원 번호</th><th>금액</th><th>상태</th><th>신청 시각</th></tr></thead><tbody>
        {!rows.length && <tr><td colSpan={5}>{list.data?.length ? "현재 조회분에 조건과 일치하는 신청이 없습니다." : "출금 신청이 없습니다."}</td></tr>}
        {rows.map(r => <tr key={r.id}><td><button disabled={action.isPending} onClick={() => { setSp({ id: String(r.id) }); setReason(""); action.reset(); }}>출금 상세 #{r.id}</button></td><td>{r.memberId}</td><td>{r.amount.toLocaleString()}원</td><td>{statusName(r)}</td><td>{r.requestedAt}</td></tr>)}
      </tbody></table></div>
        <button disabled={!history.length || list.isFetching} onClick={() => { setBefore(history.at(-1) ?? null); setHistory(h => h.slice(0, -1)); }}>이전</button>
        <button disabled={!list.data?.length || list.isFetching} onClick={() => { setHistory(h => [...h, before]); setBefore(list.data!.at(-1)!.id); }}>다음</button>
      </>}
    </>} detail={!id ? <p>출금 신청을 고르세요.</p> : !validId ? <p role="alert">잘못된 출금 번호입니다.</p> : <section data-testid="deposit-payout-detail">
      <h2>출금 상세 #{id}</h2>
      {detail.isPending && <p>불러오는 중…</p>}{detail.isError && <p role="alert">{fail(detail.error)}</p>}
      {row && <><dl className={table.dl}>{[
        ["신청 번호", row.id], ["회원 번호", row.memberId], ["금액", `${row.amount.toLocaleString()}원`], ["상태", statusName(row)],
        ["신청 시각", row.requestedAt], ["취소 시각", row.canceledAt ?? "미처리"], ["완료 시각", row.completedAt ?? "미처리"], ["실패 시각", row.failedAt ?? "미처리"],
        ["요청자", row.transferRequestedByAdminUserId ?? "미요청"], ["요청 시각", row.transferRequestedAt ?? "미요청"], ["승인자", row.approvedByAdminUserId ?? "미승인"], ["승인 시각", row.approvedAt ?? "미승인"], ["이체 참조 번호", row.transferReferenceNo ?? "미발급"], ["조회 횟수", row.inquiryCount], ["재시도 횟수", row.retryCount], ["예외 수동 확인", row.manualCheckRequired ? "필요" : "불필요"], ["실패·예외 사유", row.failureReason ?? "없음"], ["반려 사유", row.rejectionReason ?? "없음"],
      ].map(([k, v]) => <div key={String(k)}><dt>{k}</dt><dd>{v}</dd></div>)}</dl>
        <section data-testid="deposit-payout-actions" aria-label="출금 처리">
          <p id="deposit-payout-action-reason">{own && awaiting ? "본인이 이체 요청한 출금은 승인할 수 없습니다. 다른 승인 관리자에게 요청하세요." : awaiting ? "다른 관리자가 요청한 출금만 승인할 수 있습니다." : row.status === "TRANSFERRING" ? "결과가 불명확하면 결과 조회로 확인하세요. 새 이체를 요청하지 않습니다." : "접수 상태에서 이체를 요청한 뒤 다른 관리자가 승인합니다."}</p>
          {!write && <p>이체 요청 권한이 없습니다.</p>}{!approve && <p>승인·반려·결과 조회 권한이 없습니다.</p>}
          <div className={styles.buttons} aria-describedby="deposit-payout-action-reason">
            <button disabled={blocked || !write || row.status !== "REQUESTED" || row.transferRequestedByAdminUserId != null} onClick={() => run("transfer-request")}>이체 요청</button>
            <button disabled={blocked || !approve || !awaiting || own} onClick={() => run("approve")}>승인</button>
            <button disabled={blocked || !approve || !awaiting || !reason.trim()} onClick={() => run("reject")}>반려</button>
            <button disabled={blocked || !approve || row.status !== "TRANSFERRING"} onClick={() => run("inquire")}>결과 조회</button>
          </div>
          <label className={form.field}>반려 사유<input maxLength={167} value={reason} onChange={e => setReason(e.target.value)} /></label>
          {action.isPending && <p role="status">처리 중…</p>}{action.isError && <p role="alert">{fail(action.error)}</p>}
          {row.manualCheckRequired && <p role="alert">조회 한도 또는 이체 예외로 수동 확인이 필요합니다. 이체 중 상태와 차감은 유지됩니다. 참조 번호와 사유를 확인하세요. 수동 결과 변경 API는 제공되지 않습니다.</p>}
        </section>
      </>}
    </section>} />}
  </main>;
}
