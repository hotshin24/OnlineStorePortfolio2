import { useState } from "react";
import { useMutation, useQueryClient } from "@tanstack/react-query";
import { Dialog } from "../../components/ui/Dialog";
import { DialogActions, MemoField, SelectField } from "../../components/ui/DialogParts";
import { errorText } from "../../lib/errors";
import { reasonReady, useAccessReason } from "../../lib/accessReason";
import {
  cancelAction, inquirePayment, manualConfirm, rejudgeRefund, unmaskPayment,
  type CancelAction, type Done, type ManualConfirmInput, type PaymentUnmasked,
} from "../../lib/payments";
import type { Row } from "../../lib/orders";
import { ACCESS_REASON, CANCEL_PROCESS_STATUS, label, MANUAL_CHECK_REASON, MANUAL_FAILURE_REASON, PAYMENT_STATUS, REFUND_HOLD_REASON, REFUND_REQUEST_STATUS } from "../../config/codes";
import { num, won } from "../../lib/format";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";

// 관리자 03 결제 처리 창 (IM-560 A, IM-574 A): 처리 내용 요약 + 메모(필수, 서버 1~167자) + 화면에서 본 상태(seenStatusCd)를 함께 보낸다.
// 다른 관리자가 먼저 바꿨으면 서버가 409 → 안내를 보이고 목록·상세를 다시 읽는다. 성공하면 결제·환불·예외 처리함 캐시를 모두 다시 읽는다.
const FORM = "payment-dialog-form";
const MEMO_MAX = 167;

function useRefresh() {
  const qc = useQueryClient();
  return () => {
    for (const k of ["payment", "payments", "paymentExceptions", "refund", "refunds", "order", "orders"]) qc.invalidateQueries({ queryKey: [k] });
  };
}

function Memo({ value, onChange }: { value: string; onChange: (v: string) => void }) {
  return <MemoField value={value} onChange={onChange} label="처리 사유·메모 (필수, 작업 로그에 남음)" maxLength={MEMO_MAX} />;
}

/** PG에 다시 조회 (설계 상세 ②, 예외 처리함 ③, 구현 IM-497 A). 결과가 확정되면 예외도 끝남 */
export function InquireDialog({ payment, onClose, onDone }: { payment: Row; onClose: () => void; onDone: (text: string) => void }) {
  const refresh = useRefresh();
  const [memo, setMemo] = useState("");
  const m = useMutation({
    mutationFn: () => inquirePayment(String(payment.PAYMENT_NO), memo.trim()),
    onSuccess: (d: Done) => {
      refresh();
      onDone(`PG 조회 결과: ${label(PAYMENT_STATUS, d.paymentStatusCd)}${d.resolved ? " · 예외 처리 완료" : " · 아직 확정되지 않음"}${d.note ? ` (${d.note})` : ""}`);
      onClose();
    },
    onError: refresh,
  });
  return (
    <Dialog title="PG에 다시 조회" open onClose={onClose} actions={<DialogActions formId={FORM} busy={m.isPending} ok okText="조회" onCancel={onClose} />}>
      <form id={FORM} className={styles.dialogForm} onSubmit={(e) => (e.preventDefault(), m.mutate())}>
        <p className={styles.lead}>
          결제 {String(payment.PAYMENT_NO)} · 지금 {label(PAYMENT_STATUS, payment.PAYMENT_STATUS_CD)} · 조회 {num(payment.INQUIRY_CNT)}회
        </p>
        <p className={form.small}>PG가 승인·실패를 알려 주면 그 결과를 그대로 반영합니다(확정 경로 PG 조회). 응답이 없으면 상태는 그대로입니다.</p>
        {m.error && <p className={form.alert} role="alert">{errorText(m.error)}</p>}
        <MemoField value={memo} onChange={setMemo} label="메모 (선택)" maxLength={MEMO_MAX} />
      </form>
    </Dialog>
  );
}

/** 결제 행 예외 처리 (설계 예외 처리함 ③~⑦, PYC-19 A·PYC-48 A, 구현 IM-497 A): 수동 확정(승인·실패) 또는 확정 없이 완료 */
export function ManualConfirmDialog({ payment, onClose }: { payment: Row; onClose: () => void }) {
  const refresh = useRefresh();
  const [method, setMethod] = useState<"CONFIRM" | "NONE">("CONFIRM");
  const [result, setResult] = useState<"APPROVED" | "FAILED">("FAILED");
  const [failure, setFailure] = useState("PG_ERROR");
  const [amt, setAmt] = useState(String(payment.REQUEST_AMT ?? ""));
  const [at, setAt] = useState("");
  const [tx, setTx] = useState("");
  const [memo, setMemo] = useState("");
  const body = (): ManualConfirmInput => ({
    resultCd: method === "NONE" ? "NONE" : result,
    failureReasonCd: method === "CONFIRM" && result === "FAILED" ? failure : null,
    approvedAmt: method === "CONFIRM" && result === "APPROVED" ? Number(amt) : null,
    approvedAt: method === "CONFIRM" && result === "APPROVED" ? `${at}:00` : null,
    pgTransactionNo: method === "CONFIRM" && result === "APPROVED" ? tx.trim() : null,
    memo: memo.trim(),
    seenStatusCd: String(payment.PAYMENT_STATUS_CD),
  });
  const m = useMutation({ mutationFn: () => manualConfirm(String(payment.PAYMENT_NO), body()), onSuccess: () => (refresh(), onClose()), onError: refresh });
  const approvedOk = Number(amt) > 0 && at !== "" && tx.trim() !== "";
  const ok = memo.trim() !== "" && (method === "NONE" || result === "FAILED" || approvedOk);
  const okText = method === "NONE" ? "확정 없이 완료" : result === "APPROVED" ? "승인으로 확정" : "실패로 확정";
  return (
    <Dialog title="결제 예외 처리" open onClose={onClose} wide actions={<DialogActions formId={FORM} busy={m.isPending} ok={ok} okText={okText} onCancel={onClose} />}>
      <form id={FORM} className={styles.dialogForm} onSubmit={(e) => (e.preventDefault(), m.mutate())}>
        <p className={styles.lead}>
          결제 {String(payment.PAYMENT_NO)} · {label(PAYMENT_STATUS, payment.PAYMENT_STATUS_CD)} · {won(payment.REQUEST_AMT)} · 사유 {label(MANUAL_CHECK_REASON, payment.MANUAL_CHECK_REASON_CD)}
        </p>
        {m.error && <p className={form.alert} role="alert">{errorText(m.error)}</p>}
        <fieldset className={form.fieldset}>
          <legend className={form.legend}>처리 방법</legend>
          <div className={styles.checkList}>
            <label className={form.check}>
              <input type="radio" name="method" checked={method === "CONFIRM"} onChange={() => setMethod("CONFIRM")} />
              수동 확정 (PG·카드사에 확인한 결과로 결제 상태를 바꿈)
            </label>
            <label className={form.check}>
              <input type="radio" name="method" checked={method === "NONE"} onChange={() => setMethod("NONE")} />
              확정 없이 완료 (상태는 그대로, 예: 고객에게 안내만 함)
            </label>
          </div>
        </fieldset>
        {method === "CONFIRM" && (
          <>
            <fieldset className={form.fieldset}>
              <legend className={form.legend}>확정 결과</legend>
              <div className={styles.checkList}>
                <label className={form.check}>
                  <input type="radio" name="result" checked={result === "FAILED"} onChange={() => setResult("FAILED")} />
                  실패
                </label>
                <label className={form.check}>
                  <input type="radio" name="result" checked={result === "APPROVED"} onChange={() => setResult("APPROVED")} />
                  승인 (주문이 결제 완료로 바뀌고 출고 요청이 생깁니다)
                </label>
              </div>
            </fieldset>
            {result === "FAILED" ? (
              <SelectField label="실패 사유 (만료는 고를 수 없음)" value={failure} onChange={setFailure} list={MANUAL_FAILURE_REASON} />
            ) : (
              <>
                <div className={styles.pair}>
                  <label className={form.field}>
                    <span>승인 금액</span>
                    <input className={form.control} inputMode="numeric" value={amt} onChange={(e) => setAmt(e.target.value.replace(/[^0-9]/g, ""))} />
                  </label>
                  <label className={form.field}>
                    <span>승인 일시</span>
                    <input type="datetime-local" className={form.control} value={at} onChange={(e) => setAt(e.target.value)} />
                  </label>
                </div>
                <label className={form.field}>
                  <span>PG 거래번호</span>
                  <input className={form.control} maxLength={64} value={tx} onChange={(e) => setTx(e.target.value)} />
                </label>
              </>
            )}
          </>
        )}
        <Memo value={memo} onChange={setMemo} />
      </form>
    </Dialog>
  );
}

const CANCEL_TEXT: Record<CancelAction, { title: string; ok: string; lead: string }> = {
  resend: { title: "취소 재전송", ok: "재전송", lead: "같은 취소번호로 PG에 다시 보냅니다. 결제 잔액이 모자라면 409이고 예외는 그대로 남습니다." },
  "confirm-completed": { title: "취소 완료 확정", ok: "완료로 확정", lead: "PG 관리자 화면 등에서 취소가 끝난 것을 확인했을 때만. PG 취소 거래번호가 필요합니다." },
  "confirm-failed": { title: "취소 실패 확정", ok: "실패로 확정", lead: "이 취소 행을 실패로 끝냅니다. 처리 중 금액에서 빠지고, 환불 요청은 다시 판정됩니다." },
};

/** 취소 행 처리 (설계 예외 처리함 ⑧, PYC-166 A·PYC-169 A·PYC-171 A, 구현 IM-498 A) */
export function CancelActionDialog({ cancel, action, onClose }: { cancel: Row; action: CancelAction; onClose: () => void }) {
  const refresh = useRefresh();
  const [memo, setMemo] = useState("");
  const [tx, setTx] = useState("");
  const t = CANCEL_TEXT[action];
  const m = useMutation({
    mutationFn: () =>
      cancelAction(String(cancel.CANCEL_NO), action, {
        memo: memo.trim(),
        seenStatusCd: String(cancel.PAYMENT_REFUND_PROCESS_STATUS_CD),
        ...(action === "confirm-completed" ? { pgCancelTransactionNo: tx.trim() } : {}),
      }),
    onSuccess: () => (refresh(), onClose()),
    onError: refresh,
  });
  const ok = memo.trim() !== "" && (action !== "confirm-completed" || tx.trim() !== "");
  return (
    <Dialog title={t.title} open onClose={onClose} actions={<DialogActions formId={FORM} busy={m.isPending} ok={ok} okText={t.ok} onCancel={onClose} />}>
      <form id={FORM} className={styles.dialogForm} onSubmit={(e) => (e.preventDefault(), m.mutate())}>
        <p className={styles.lead}>
          취소 {String(cancel.CANCEL_NO)} · {label(CANCEL_PROCESS_STATUS, cancel.PAYMENT_REFUND_PROCESS_STATUS_CD)} · {won(cancel.REFUND_AMT)} · 재시도 {num(cancel.RETRY_CNT)}회
        </p>
        <p className={form.small}>{t.lead}</p>
        {m.error && <p className={form.alert} role="alert">{errorText(m.error)}</p>}
        {action === "confirm-completed" && (
          <label className={form.field}>
            <span>PG 취소 거래번호</span>
            <input className={form.control} maxLength={64} value={tx} onChange={(e) => setTx(e.target.value)} />
          </label>
        )}
        <Memo value={memo} onChange={setMemo} />
      </form>
    </Dialog>
  );
}

/** 환불 요청 다시 판정 (설계 환불 요청 상세 ①, 금액 대사 필요 보류, 구현 IM-500 A) */
export function RejudgeDialog({ refund, onClose }: { refund: Row; onClose: () => void }) {
  const refresh = useRefresh();
  const [memo, setMemo] = useState("");
  const [result, setResult] = useState<string | null>(null);
  const m = useMutation({
    mutationFn: () => rejudgeRefund(Number(refund.REFUND_REQUEST_ID), { memo: memo.trim(), seenStatusCd: String(refund.REFUND_REQUEST_STATUS_CD) }),
    onSuccess: (r) => {
      refresh();
      setResult(
        `${label(REFUND_REQUEST_STATUS, r.refundRequestStatusCd)}${r.refundHoldReasonCd ? ` · ${label(REFUND_HOLD_REASON, r.refundHoldReasonCd)}` : ""}${r.shortageAmt > 0 ? ` · 부족 ${won(r.shortageAmt)}` : ""}`,
      );
    },
    onError: refresh,
  });
  return (
    <Dialog
      title="환불 요청 다시 판정"
      open
      onClose={onClose}
      actions={result ? <button type="button" className={styles.ok} onClick={onClose}>닫기</button> : <DialogActions formId={FORM} busy={m.isPending} ok={memo.trim() !== ""} okText="다시 판정" onCancel={onClose} />}
    >
      <form id={FORM} className={styles.dialogForm} onSubmit={(e) => (e.preventDefault(), m.mutate())}>
        <p className={styles.lead}>
          환불 요청 #{String(refund.REFUND_REQUEST_ID)} · {label(REFUND_REQUEST_STATUS, refund.REFUND_REQUEST_STATUS_CD)} · {label(REFUND_HOLD_REASON, refund.REFUND_HOLD_REASON_CD)}
        </p>
        <p className={form.small}>결제 잔액을 다시 보고 보낼 수 있으면 요청으로 돌리고, 아니면 보류를 유지하며 모자란 금액을 알려 줍니다.</p>
        {m.error && <p className={form.alert} role="alert">{errorText(m.error)}</p>}
        {result ? <p className={form.notice}>판정 결과: {result}</p> : <Memo value={memo} onChange={setMemo} />}
      </form>
    </Dialog>
  );
}

const GROUPS: [string, string][] = [
  ["DEPOSITOR", "입금자명 (가상계좌·계좌이체)"],
  ["MOBILE_PHONE", "휴대폰 결제 번호"],
  ["REFUND_ACCOUNT", "환불 계좌·예금주"],
];

/** 가림 해제 (설계 상세 ⑫ 아래, 권한 PAY_PAYMENT PII_UNMASK, 구현 IM-496 A) */
export function PaymentUnmaskDialog({ paymentNo, onClose, onDone }: { paymentNo: string; onClose: () => void; onDone: (u: PaymentUnmasked) => void }) {
  const reason = useAccessReason();
  const [groups, setGroups] = useState<string[]>([]);
  const m = useMutation({
    mutationFn: () => unmaskPayment(paymentNo, groups, reason!),
    onSuccess: (u) => (onDone(u), onClose()),
  });
  return (
    <Dialog title="개인정보 가림 해제" open onClose={onClose} actions={<DialogActions formId={FORM} busy={m.isPending} ok={groups.length > 0 && reasonReady(reason)} okText="가림 해제" onCancel={onClose} />}>
      <form id={FORM} className={styles.dialogForm} onSubmit={(e) => (e.preventDefault(), m.mutate())}>
        <p className={form.small}>고른 항목만 원문을 보입니다. 열람 사유 "{reason ? label(ACCESS_REASON, reason.code) : "없음"}"로 개인정보 접속 기록(가림 해제)에 남습니다. 1차 결제 수단(카드·간편결제)에는 값이 없을 수 있습니다.</p>
        {m.error && <p className={form.alert} role="alert">{errorText(m.error)}</p>}
        <fieldset className={form.fieldset}>
          <legend className={form.legend}>볼 항목</legend>
          <div className={styles.checkList}>
            {GROUPS.map(([g, n]) => (
              <label key={g} className={form.check}>
                <input type="checkbox" checked={groups.includes(g)} onChange={(e) => setGroups((s) => (e.target.checked ? [...s, g] : s.filter((x) => x !== g)))} />
                {n}
              </label>
            ))}
          </div>
        </fieldset>
      </form>
    </Dialog>
  );
}
