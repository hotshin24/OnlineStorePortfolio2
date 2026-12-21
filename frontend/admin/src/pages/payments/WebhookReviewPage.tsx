import { useState } from "react";
import { Link } from "react-router";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { Dialog } from "../../components/ui/Dialog";
import { DialogActions, MemoField } from "../../components/ui/DialogParts";
import { LoadingRow } from "../../components/ui/Loading";
import { can, useMe } from "../../lib/session";
import { errorText } from "../../lib/errors";
import { dismissWebhook, fetchWebhookReviews, reprocessWebhook } from "../../lib/payments";
import { shortDateTime } from "../../lib/format";
import { label, PAYMENT_STATUS, WEBHOOK_FAILURE_STAGE, WEBHOOK_REASON, WEBHOOK_STATUS } from "../../config/codes";
import { PaymentTabs } from "./PaymentTabs";
import table from "../../components/ui/Table.module.css";
import styles from "../../components/ui/Page.module.css";
import form from "../../components/ui/Form.module.css";

type Row = Record<string, unknown>;

// 운영 검토가 필요한 PG 웹훅 (결제 PYC-130 A, 화면 IM-904 A 결제 메뉴 4번째 탭). 이름·연락처가 없어 접속 기록 없음.
// 재처리 = 다음 자동 처리 때 처음부터 다시 조회·반영, 종결 = 처리하지 않고 무시로 끝냄. 둘 다 메모 필수·작업 로그.
export function WebhookReviewPage() {
  const { data: me } = useMe();
  const [all, setAll] = useState(false);
  const q = useQuery({ queryKey: ["webhookReviews", all], queryFn: () => fetchWebhookReviews(all) });
  const [act, setAct] = useState<{ row: Row; kind: "reprocess" | "dismiss" } | null>(null);
  const [notice, setNotice] = useState("");
  const write = can(me, "PAY_PAYMENT", "WRITE");
  return (
    <>
      <div className={styles.pageHead}><h1 className={styles.title}>결제·환불·예외 처리</h1></div>
      <PaymentTabs />
      <p className={form.small}>자동 처리가 판단하지 못해 사람이 봐야 하는 PG 웹훅입니다. 결제 상태를 확인한 뒤 다시 처리하거나 종결합니다. 이 목록은 운영 검토 필요가 오래된 것부터 최대 200건입니다.</p>
      <div className={styles.filterRow}>
        <label className={form.check}><input type="checkbox" checked={all} onChange={(e) => setAll(e.target.checked)} /> 처리한 것도 보기</label>
      </div>
      {notice && <p className={form.notice} role="status">{notice}</p>}
      {q.isError && <p className={form.alert} role="alert">{errorText(q.error)}</p>}
      <div className={table.wrap}>
        <table className={table.table}>
          <thead><tr>
            <th className={table.nowrap}>수신</th><th>PG · 이벤트</th><th className={table.nowrap}>결제번호</th><th className={table.nowrap}>결제 상태</th>
            <th className={table.nowrap}>처리 상태</th><th>사유 · 실패</th><th className={table.num}>재시도</th><th className={table.nowrap}>검토</th><th />
          </tr></thead>
          <tbody>
            {q.isLoading && <LoadingRow cols={9} />}
            {q.data?.length === 0 && <tr><td colSpan={9} className={table.empty}>운영 검토가 필요한 웹훅이 없습니다.</td></tr>}
            {q.data?.map((w) => {
              const open = w.WEBHOOK_PROCESSING_STATUS_CD === "NEEDS_REVIEW";
              return (
                <tr key={String(w.PG_WEBHOOK_INBOX_ID)}>
                  <td className={table.nowrap}>{shortDateTime(w.RECEIVED_AT)}<div className={form.small}>#{String(w.PG_WEBHOOK_INBOX_ID)}</div></td>
                  <td>{String(w.PG_CD)} · {String(w.WEBHOOK_EVENT_TYPE_RAW_VAL ?? "-")}{w.PG_EVENT_STATUS_RAW_VAL ? ` (${String(w.PG_EVENT_STATUS_RAW_VAL)})` : ""}
                    {Number(w.DUPLICATE_RECEIPT_CNT ?? 0) > 0 && <div className={form.small}>중복 수신 {String(w.DUPLICATE_RECEIPT_CNT)}번</div>}</td>
                  <td className={table.nowrap}>{w.PAYMENT_NO ? <Link to={`/payments/${String(w.PAYMENT_NO)}`}>{String(w.PAYMENT_NO)}</Link> : "-"}
                    {w.ORDER_NO && can(me, "ORD_ORDER") ? <div><Link to={`/orders/${String(w.ORDER_NO)}`}>{String(w.ORDER_NO)}</Link></div> : null}</td>
                  <td className={table.nowrap}>{w.PAYMENT_STATUS_CD ? label(PAYMENT_STATUS, w.PAYMENT_STATUS_CD) : "-"}</td>
                  <td className={table.nowrap}><span className={open ? table.badgeStrong : table.badge}>{label(WEBHOOK_STATUS, w.WEBHOOK_PROCESSING_STATUS_CD)}</span></td>
                  <td>{w.WEBHOOK_PROCESSING_REASON_CD ? label(WEBHOOK_REASON, w.WEBHOOK_PROCESSING_REASON_CD) : "-"}
                    {w.LAST_FAILURE_STAGE_CD ? <div className={form.small}>{label(WEBHOOK_FAILURE_STAGE, w.LAST_FAILURE_STAGE_CD)} · {String(w.LAST_FAILURE_CODE_VAL ?? "")}</div> : null}</td>
                  <td className={table.num}>{String(w.RETRY_CNT ?? 0)}</td>
                  <td className={table.nowrap}>{shortDateTime(w.REVIEW_REQUIRED_AT)}
                    {w.REVIEW_RESOLVED_AT ? <div className={form.small}>처리 {shortDateTime(w.REVIEW_RESOLVED_AT)} · {String(w.REVIEW_RESOLVER_ADMIN_NM ?? "")}</div> : null}</td>
                  <td className={table.nowrap}>
                    {write && open && (
                      <div className={styles.buttons}>
                        <button type="button" className={styles.toolSmall} onClick={() => setAct({ row: w, kind: "reprocess" })}>재처리</button>
                        <button type="button" className={styles.toolSmall} onClick={() => setAct({ row: w, kind: "dismiss" })}>종결</button>
                      </div>
                    )}
                  </td>
                </tr>
              );
            })}
          </tbody>
        </table>
      </div>
      {act && <WebhookDialog row={act.row} kind={act.kind} onClose={() => setAct(null)} onDone={(t) => { setAct(null); setNotice(t); }} />}
    </>
  );
}

function WebhookDialog({ row, kind, onClose, onDone }: { row: Row; kind: "reprocess" | "dismiss"; onClose: () => void; onDone: (t: string) => void }) {
  const qc = useQueryClient();
  const [memo, setMemo] = useState("");
  const id = Number(row.PG_WEBHOOK_INBOX_ID);
  const m = useMutation({
    mutationFn: () => (kind === "reprocess" ? reprocessWebhook(id, memo.trim()) : dismissWebhook(id, memo.trim())),
    onSettled: () => { void qc.invalidateQueries({ queryKey: ["webhookReviews"] }); },
    onSuccess: () => onDone(kind === "reprocess" ? `웹훅 #${id}을 다시 처리하도록 돌렸습니다. 다음 자동 처리(1분 간격) 때 조회·반영합니다.` : `웹훅 #${id}을 무시로 종결했습니다.`),
  });
  return (
    <Dialog title={kind === "reprocess" ? `웹훅 #${id} 재처리` : `웹훅 #${id} 종결`} open onClose={onClose}
      actions={<DialogActions busy={m.isPending} ok={memo.trim() !== ""} okText={kind === "reprocess" ? "재처리" : "종결"} onCancel={onClose} formId="webhook-form" />}>
      <form id="webhook-form" className={styles.dialogForm} onSubmit={(e) => { e.preventDefault(); m.mutate(); }}>
        <p className={form.small}>
          {kind === "reprocess"
            ? "재시도 횟수를 0으로 돌리고 다음 자동 처리 때 PG 조회부터 다시 합니다. 다시 판단하지 못하면 이 목록으로 돌아옵니다."
            : "결제에 반영하지 않고 무시로 끝냅니다. 결제 상태가 이미 맞을 때만 쓰세요."}
        </p>
        <MemoField label="메모 (필수, 167자)" value={memo} onChange={setMemo} maxLength={167} />
        {m.error && <p className={form.alert} role="alert">{errorText(m.error)}</p>}
      </form>
    </Dialog>
  );
}
