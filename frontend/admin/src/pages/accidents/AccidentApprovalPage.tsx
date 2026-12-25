import { useState, type ReactNode } from "react";
import { Link, useSearchParams } from "react-router";
import { keepPreviousData, useQuery } from "@tanstack/react-query";
import { MemoField, SelectField } from "../../components/ui/DialogParts";
import { FormDialog } from "../../components/ui/FormDialog";
import { InfoList } from "../../components/ui/InfoList";
import { Loading, LoadingRow } from "../../components/ui/Loading";
import { Pagination } from "../../components/ui/Pagination";
import { SectionCard } from "../../components/ui/SectionCard";
import { ACCIDENT_CLOSE_REASON, ACCIDENT_KIND, ACCIDENT_TYPE, APPROVAL_STATUS, APPROVAL_TYPE, label } from "../../config/codes";
import { accidentPath, APPROVAL_KEYS, APPROVAL_TEXT_MAX, decideApproval, downloadEvidence, fetchAccidentAdmins, fetchApproval, fetchApprovals, useAccidentAction, type AccidentKind, type ApprovalDetail } from "../../lib/accidents";
import { isApiError } from "../../lib/api";
import { errorText } from "../../lib/errors";
import { date, dateTime, num, shortDateTime, won } from "../../lib/format";
import { can, useMe } from "../../lib/session";
import { useSearchForm } from "../../lib/useSearchForm";
import { ShipmentTabs } from "../shipments/ShipmentTabs";
import btn from "../../components/ui/Button.module.css";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";
import split from "../../components/ui/Split.module.css";
import table from "../../components/ui/Table.module.css";
import own from "./Accidents.module.css";

// 배송 사고 승인 대기 목록과 결정 (13번, 사고승인-1 B, DC-281 A, 사고승인화면-1 A). 누가 결정할 수 있는지는 서버의 actions대로이고, 저장할 때 서버와 DB가 다시 막는다.
const COLS = 10;
const defaults = (p: URLSearchParams) => (p.get("statusCd") ? {} : { statusCd: "PENDING" });
const money = (r: Record<string, unknown>) => r.APPROVAL_TYPE_CD === "COMPENSATION_REPAYMENT" || r.APPROVAL_TYPE_CD === "DUPLICATE_CLAIM" ? "-" : won(r.REDUCED_AMT);   // 줄어드는 금액이 없는 유형
const waited = (r: Record<string, unknown>) => r.APPROVAL_STATUS_CD === "PENDING" ? `${Math.max(0, Math.floor((Date.now() - new Date(String(r.REQUESTED_AT)).getTime()) / 86_400_000))}일` : "-";
const Status = ({ r }: { r: Record<string, unknown> }) => (
  <>
    <span className={r.APPROVAL_STATUS_CD === "PENDING" ? table.badgeStrong : table.badge}>{label(APPROVAL_STATUS, r.APPROVAL_STATUS_CD)}</span>
    {r.STALE_YN === "Y" && <> <span className={table.badge}>사고가 바뀜</span></>}
  </>
);

export function AccidentApprovalPage() {
  const sf = useSearchForm(APPROVAL_KEYS, defaults);
  const { draft, query, set, go } = sf;
  // id는 검색 조건이 아니라 고른 요청이다. 요청 번호로 바로 들어오면 상태와 상관없이 그 요청이 열린다
  const id = useSearchParams()[0].get("id");
  const { data, error, isFetching, isLoading, refetch } = useQuery({ queryKey: ["accidentApprovals", query.toString()], queryFn: () => fetchApprovals(query), placeholderData: keepPreviousData });
  const admins = useQuery({ queryKey: ["accidentAdmins"], queryFn: () => fetchAccidentAdmins("shipment"), staleTime: 300_000 });
  return (
    <>
      <h1 className={styles.title}>사고 승인</h1>
      <ShipmentTabs />
      <form className={styles.filters} onSubmit={sf.submit(refetch)} aria-label="사고 승인 검색">
        <div className={styles.filterRow}>
          <SelectField label="상태" value={draft.statusCd} onChange={(v) => set("statusCd", v)} list={[...APPROVAL_STATUS, ["ALL", "전체"]]} />
          <SelectField label="유형" value={draft.typeCd} onChange={(v) => set("typeCd", v)} list={APPROVAL_TYPE} empty="전체" />
          <SelectField label="구분" value={draft.kind} onChange={(v) => set("kind", v)} list={ACCIDENT_KIND} empty="전체" />
          <SelectField label="요청한 관리자" value={draft.requestedBy} onChange={(v) => set("requestedBy", v)} list={(admins.data ?? []).map((a) => [String(a.ADMIN_USER_ID), String(a.ADMIN_NM)] as const)} empty="전체" />
        </div>
        <div className={styles.filterRow}>
          <div className={styles.checks}>
            <label className={form.check}>
              <input type="checkbox" checked={draft.decidable === "true"} onChange={(e) => set("decidable", e.target.checked ? "true" : "")} />
              내가 결정할 수 있는 것만
            </label>
          </div>
          <div className={styles.buttons}>
            <button type="submit" className={styles.search} disabled={isFetching}>{isFetching ? "검색 중…" : "검색"}</button>
            <button type="button" className={styles.reset} onClick={sf.reset}>초기화</button>
          </div>
        </div>
      </form>
      {error && <p className={form.alert} role="alert">{errorText(error)}</p>}
      <div className={split.grid}>
        {(data || isLoading) && (
          <section aria-label="승인 요청 목록" aria-busy={isFetching}>
            {data && <p className={styles.count} role="status">모두 <b>{num(data.totalCnt)}</b>건 <span>오래 기다린 순</span></p>}
            <div className={table.wrap} tabIndex={0} role="region" aria-label="승인 요청 표">
              <table className={table.table}>
                <thead><tr><th>요청</th><th>사고</th><th>유형</th><th className={table.num}>가장 크게 청구한 금액</th><th className={table.num}>지금 청구액</th><th className={table.num}>합의 금액</th><th className={table.num}>줄어드는 금액</th><th>요청</th><th>기다린 날</th><th>상태</th></tr></thead>
                <tbody>
                  {!data && <LoadingRow cols={COLS} />}
                  {data?.items.length === 0 && <tr><td colSpan={COLS} className={table.empty}>{query.get("statusCd") === "PENDING" ? "기다리는 승인이 없습니다." : "조건에 맞는 요청이 없습니다."}</td></tr>}
                  {data?.items.map((r) => {
                    const no = String(r.ACCIDENT_APPROVAL_REQUEST_ID), q = new URLSearchParams(query);
                    q.set("id", no);
                    return (
                      <tr key={no} className={no === id ? split.selected : undefined}>
                        <td className={table.nowrap}><Link to={`?${q}`} aria-current={no === id ? "true" : undefined}>#{no}</Link></td>
                        <td className={table.nowrap}><Link to={accidentPath(r.KIND as AccidentKind, r.ACCIDENT_ID)}>{r.KIND === "pickup" ? "회수" : "출고"} #{String(r.ACCIDENT_ID)}</Link></td>
                        <td className={table.nowrap}>{label(APPROVAL_TYPE, r.APPROVAL_TYPE_CD)}</td>
                        <td className={table.num}>{won(r.MAX_CLAIM_AMT)}</td>
                        <td className={table.num}>{won(r.CURRENT_CLAIM_AMT)}</td>
                        <td className={table.num}>{won(r.AGREED_AMT)}</td>
                        <td className={table.num}>{money(r)}</td>
                        <td className={table.nowrap}>{String(r.REQUESTED_BY_ADMIN_NM ?? "관리자")}<div className={styles.muted}>{shortDateTime(r.REQUESTED_AT)}</div></td>
                        <td className={table.nowrap}>{waited(r)}</td>
                        <td className={table.nowrap}><Status r={r} /></td>
                      </tr>
                    );
                  })}
                </tbody>
              </table>
            </div>
            {data && <Pagination page={data.page} size={data.size} total={data.totalCnt} onPage={(p) => go({ page: String(p) })} onSize={(s) => go({ size: String(s), page: "" })} />}
          </section>
        )}
        <section className={split.detail} aria-label="요청 상세">
          {id ? <Request key={id} id={id} /> : <p className={styles.muted}>요청을 고르면 사유, 증빙, 결정 단추가 여기에 나옵니다.</p>}
        </section>
      </div>
    </>
  );
}

type Step = "approve" | "reject" | "withdraw";
const STEP: Record<Step, { title: string; ok: string; memo: string; need: boolean; done: string }> = {
  approve: { title: "승인", ok: "승인하고 저장", memo: "결정 사유 (선택)", need: false, done: "승인했습니다. 사고에 저장됐습니다." },
  reject: { title: "반려", ok: "반려", memo: "반려하는 까닭 (필수)", need: true, done: "반려했습니다. 사고는 그대로입니다." },
  withdraw: { title: "요청 철회", ok: "철회", memo: "철회하는 까닭 (선택)", need: false, done: "요청을 거뒀습니다. 다시 요청할 수 있습니다." },
};

function Request({ id }: { id: string }) {
  const { data: me } = useMe();
  const [open, setOpen] = useState<Step | null>(null);
  const [notice, setNotice] = useState<{ text: string; bad?: boolean } | null>(null);
  const [fileError, setFileError] = useState("");
  const { data, error } = useQuery({ queryKey: ["accidentApproval", id], queryFn: () => fetchApproval(id) });
  if (error && !data) return <p className={form.alert} role="alert">{isApiError(error) && error.status === 404 ? "승인 요청을 찾을 수 없습니다." : errorText(error)}</p>;
  if (!data) return <Loading />;
  const { request: r, evidence, actions } = data;
  const type = r.APPROVAL_TYPE_CD, kind = r.KIND as AccidentKind, pending = r.APPROVAL_STATUS_CD === "PENDING", repay = type === "COMPENSATION_REPAYMENT", again = type === "DUPLICATE_CLAIM";
  const approver = can(me, "DLV_SHIPMENT", "APPROVE"), mine = actions.WITHDRAW === null;
  const accident = (n: unknown) => <Link to={accidentPath(kind, n)}>{kind === "pickup" ? "회수" : "출고"} #{String(n)}</Link>;
  const view = async (n: number) => {
    setFileError("");
    try { await downloadEvidence(Number(id), n); } catch (e) { setFileError(isApiError(e) && e.status === 403 ? "승인 권한이 있는 관리자와 요청한 관리자만 볼 수 있습니다." : errorText(e)); }
  };
  const step = (s: Step, name: "APPROVE" | "REJECT" | "WITHDRAW") => (
    <button type="button" className={`${btn.btn} ${s === "approve" ? btn.dark : btn.line}`} disabled={actions[name] !== null} aria-describedby={actions[name] !== null ? "approval-why" : undefined} onClick={() => setOpen(s)}>{STEP[s].title}</button>
  );
  return (
    <SectionCard title={`${label(APPROVAL_TYPE, type)} · ${kind === "pickup" ? "회수" : "출고"} #${String(r.ACCIDENT_ID)}`} tools={<Status r={r} />}>
      {notice && <p className={notice.bad ? form.alert : form.notice} role={notice.bad ? "alert" : "status"}>{notice.text}</p>}
      {error && <p className={form.alert} role="alert">최신 값을 다시 읽지 못했습니다. {errorText(error)}</p>}
      <InfoList rows={[
        ["사고", accident(r.ACCIDENT_ID)], ["사고 유형", label(ACCIDENT_TYPE, r.ACCIDENT_TYPE_CD)], ["송장번호", String(r.TRACKING_NO ?? "-")],
        ["가장 크게 청구한 금액", won(r.MAX_CLAIM_AMT)], ["지금 청구액", won(r.CURRENT_CLAIM_AMT)],
        [repay ? "돌려줄 금액" : again ? "새로 청구할 금액" : "합의 금액", won(r.AGREED_AMT)], ...(repay || again ? [] : [["줄어드는 금액", won(r.REDUCED_AMT)] as [string, string]]),
        ...(r.ACCIDENT_CLOSE_REASON_CD ? [["끝내는 까닭", label(ACCIDENT_CLOSE_REASON, r.ACCIDENT_CLOSE_REASON_CD)] as [string, string]] : []),
        ...(r.PREVIOUS_ACCIDENT_ID ? [["앞서 배상받은 사고", accident(r.PREVIOUS_ACCIDENT_ID)] as [string, ReactNode]] : []),
        ...(repay ? [["상품을 되찾은 날", date(r.RECOVERED_DT)] as [string, string], ["되찾은 상품의 상태", String(r.RECOVERED_ITEM_CONDITION_CN ?? "-")] as [string, string]] : []),
        ["요청 사유", String(r.REQUEST_REASON_CN ?? "-")], ["요청", `${String(r.REQUESTED_BY_ADMIN_NM ?? "관리자")} · ${dateTime(r.REQUESTED_AT)}`],
        ...(pending ? [] : [["결정", `${String(r.DECIDED_BY_ADMIN_NM ?? "관리자")} · ${dateTime(r.DECIDED_AT)}`] as [string, string], ["결정 사유", String(r.DECISION_REASON_CN ?? "-")] as [string, string]]),
      ]} />
      <h3>증빙</h3>
      <ul className={own.items}>
        {evidence.map((f) => <li key={f.n} className={styles.rowTools}>증빙 {f.n} · {f.type === "PDF" ? "PDF" : "사진"} · {num(Math.ceil(f.size / 1024))}KB {(approver || mine) && <button type="button" className={styles.toolSmall} aria-label={`증빙 ${f.n} 받기`} onClick={() => void view(f.n)}>받기</button>}</li>)}
      </ul>
      {!approver && !mine && <p className={form.small}>증빙은 승인 권한이 있는 관리자와 요청한 관리자만 볼 수 있습니다.</p>}
      {fileError && <p className={form.alert} role="alert">{fileError}</p>}
      {pending && r.STALE_YN === "Y" && <p className={form.alert} role="note">요청한 뒤에 이 사고가 바뀌었습니다. 승인하면 무효가 되고 다시 요청해야 합니다.</p>}
      {pending && (
        <>
          <div className={styles.rowTools}>{step("approve", "APPROVE")}{step("reject", "REJECT")}{mine && step("withdraw", "WITHDRAW")}</div>
          {actions.APPROVE && <p id="approval-why" className={form.small}>승인·반려: {actions.APPROVE}</p>}
        </>
      )}
      {open && <DecideDialog detail={data} step={open} onClose={() => setOpen(null)} onDone={(text, bad) => { setNotice({ text, bad }); setOpen(null); }} />}
    </SectionCard>
  );
}

function DecideDialog({ detail, step, onClose, onDone }: { detail: ApprovalDetail; step: Step; onClose: () => void; onDone: (text: string, bad?: boolean) => void }) {
  const r = detail.request, t = STEP[step], type = r.APPROVAL_TYPE_CD, closes = !!r.ACCIDENT_CLOSE_REASON_CD;
  const [memo, setMemo] = useState("");
  const m = useAccidentAction(() => decideApproval(Number(r.ACCIDENT_APPROVAL_REQUEST_ID), step, { reason: memo.trim() || null, rowVersion: Number(r.ROW_VER) }),
    // 그사이 사고가 바뀌었으면 서버가 오류가 아니라 무효로 저장하고 까닭을 준다
    (o) => o.statusCd === "INVALIDATED" ? onDone(`${o.reason ?? "사고가 바뀌었습니다."} 요청이 무효가 되었습니다. 다시 요청해 주세요.`, true) : onDone(t.done));
  return (
    <FormDialog id="approval-decide" title={t.title} okText={t.ok} ok={!t.need || memo.trim() !== ""} busy={m.isPending} error={m.error} onClose={onClose} onSubmit={() => m.mutate(undefined)}>
      {step === "approve" && <p className={styles.lead}>{type === "COMPENSATION_REPAYMENT" ? `돌려줄 금액 ${won(r.AGREED_AMT)}을 정합니다. 돈을 보내지는 않습니다.` : type === "DUPLICATE_CLAIM" ? `${won(r.AGREED_AMT)}을 지금 청구한 것으로 저장합니다.` : `합의 금액 ${won(r.AGREED_AMT)}을 사고에 저장합니다.${closes ? ` 사고는 "${label(ACCIDENT_CLOSE_REASON, r.ACCIDENT_CLOSE_REASON_CD)}"(으)로 끝납니다.` : ""}`} 승인한 뒤에는 되돌릴 수 없습니다.</p>}
      {step === "approve" && closes && r.KIND === "pickup" && ["TOTAL_LOSS", "PARTIAL_LOSS"].includes(String(r.ACCIDENT_TYPE_CD)) && <p className={form.alert} role="note">분실된 상품의 고객 환불까지 함께 끝날 수 있습니다.</p>}
      {step === "withdraw" && <p className={styles.lead}>요청을 거둡니다. 다시 요청할 수 있습니다.</p>}
      <MemoField label={t.memo} value={memo} onChange={setMemo} maxLength={APPROVAL_TEXT_MAX} />
    </FormDialog>
  );
}
