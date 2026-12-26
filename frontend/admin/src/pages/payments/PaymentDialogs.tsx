import { useState } from "react";
import { useMutation, useQueryClient } from "@tanstack/react-query";
import { Dialog } from "../../components/ui/Dialog";
import { DialogActions, MemoField } from "../../components/ui/DialogParts";
import { errorText } from "../../lib/errors";
import { reasonReady, useAccessReason } from "../../lib/accessReason";
import {
  cancelAction, inquirePayment, rejudgeRefund, resolvePaymentException, unmaskPayment,
  type CancelAction, type Done, type PaymentUnmasked,
} from "../../lib/payments";
import type { Row } from "../../lib/orders";
import { ACCESS_REASON, CANCEL_PROCESS_STATUS, label, MANUAL_CHECK_REASON, PAYMENT_STATUS, REFUND_HOLD_REASON, REFUND_REQUEST_STATUS } from "../../config/codes";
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

/**
 * 결제 행 예외 완료 (PYC-19 A, STB-105): 이미 승인·실패로 정해진 결제에 남은 예외(카드사 코드 대응 없음 등)만 닫는다.
 * 결과를 모르는 결제의 승인·실패는 관리자가 고르지 않고 [PG에 다시 조회]의 결과로만 정해진다. 서버도 409 PAYMENT_EVIDENCE_REQUIRED로 막는다.
 */
export function ExceptionResolveDialog({ payment, onClose }: { payment: Row; onClose: () => void }) {
  const refresh = useRefresh();
  const [memo, setMemo] = useState("");
  const m = useMutation({
    mutationFn: () => resolvePaymentException(String(payment.PAYMENT_NO), { memo: memo.trim(), seenStatusCd: String(payment.PAYMENT_STATUS_CD) }),
    onSuccess: () => (refresh(), onClose()),
    onError: refresh,
  });
  return (
    <Dialog title="결제 예외 완료" open onClose={onClose} actions={<DialogActions formId={FORM} busy={m.isPending} ok={memo.trim() !== ""} okText="예외 완료" onCancel={onClose} />}>
      <form id={FORM} className={styles.dialogForm} onSubmit={(e) => (e.preventDefault(), m.mutate())}>
        <p className={styles.lead}>
          결제 {String(payment.PAYMENT_NO)} · {label(PAYMENT_STATUS, payment.PAYMENT_STATUS_CD)} · {won(payment.REQUEST_AMT)} · 사유 {label(MANUAL_CHECK_REASON, payment.MANUAL_CHECK_REASON_CD)}
        </p>
        <p className={form.small}>결제 상태와 금액은 바뀌지 않고, 처리함에서 이 예외만 닫습니다.</p>
        {payment.PAYMENT_STATUS_CD === "UNKNOWN" && (
          <p className={form.small}>PG가 전액 취소, 남은 금액 0원이라고 답한 결제입니다. PG 관리자 화면에서 확인한 내용을 메모에 적으세요. 하루 한 번 다시 물어 답이 달라지면 예외가 다시 열립니다.</p>
        )}
        {m.error && <p className={form.alert} role="alert">{errorText(m.error)}</p>}
        <Memo value={memo} onChange={setMemo} />
      </form>
    </Dialog>
  );
}

const CANCEL_TEXT: Record<CancelAction, { title: string; ok: string; lead: string }> = {
  resend: { title: "취소 재전송", ok: "재전송", lead: "같은 취소번호로 PG에 다시 보냅니다. 결제 잔액이 모자라면 409이고 예외는 그대로 남습니다." },
  "confirm-completed": { title: "취소 완료 확정", ok: "완료로 확정", lead: "누르면 PG에 이 취소를 물어, 취소된 것이 확인될 때만 완료로 끝납니다. PG가 답하지 않거나 취소가 없다고 하면 바뀌지 않습니다." },
  "confirm-failed": { title: "취소 실패 확정", ok: "실패로 확정", lead: "이 취소를 실패로 끝냅니다. 처리 중 금액에서 빠지고, 환불 요청은 다시 판정됩니다." },
};

/** 취소 행 처리 (설계 예외 처리함 ⑧, PYC-166 A·PYC-169 A·PYC-171 A, 구현 IM-498 A) */
export function CancelActionDialog({ cancel, action, onClose }: { cancel: Row; action: CancelAction; onClose: () => void }) {
  const refresh = useRefresh();
  const [memo, setMemo] = useState("");
  const t = CANCEL_TEXT[action];
  // 결과를 모르는 취소를 실패로 끝내면 환불이 두 번 나갈 수 있어, 서버가 그 자리에서 PG에 물어 본다 (STB-105)
  const unknown = cancel.PAYMENT_REFUND_PROCESS_STATUS_CD !== "FAILED";
  const m = useMutation({
    mutationFn: () =>
      cancelAction(String(cancel.CANCEL_NO), action, {
        memo: memo.trim(),
        seenStatusCd: String(cancel.PAYMENT_REFUND_PROCESS_STATUS_CD),
      }),
    onSuccess: () => (refresh(), onClose()),
    onError: refresh,
  });
  const ok = memo.trim() !== "";
  return (
    <Dialog title={t.title} open onClose={onClose} actions={<DialogActions formId={FORM} busy={m.isPending} ok={ok} okText={t.ok} onCancel={onClose} />}>
      <form id={FORM} className={styles.dialogForm} onSubmit={(e) => (e.preventDefault(), m.mutate())}>
        <p className={styles.lead}>
          취소 {String(cancel.CANCEL_NO)} · {label(CANCEL_PROCESS_STATUS, cancel.PAYMENT_REFUND_PROCESS_STATUS_CD)} · {won(cancel.REFUND_AMT)} · 재시도 {num(cancel.RETRY_CNT)}회
        </p>
        <p className={form.small}>{t.lead}</p>
        {action === "confirm-failed" && unknown && <p className={form.small}>누르면 PG에 이 취소를 물어, PG에 취소가 없는 것이 확인될 때만 실패로 끝납니다. PG가 답하지 않거나 이미 취소됐으면 바뀌지 않습니다.</p>}
        {m.error && <p className={form.alert} role="alert">{errorText(m.error)}</p>}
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
