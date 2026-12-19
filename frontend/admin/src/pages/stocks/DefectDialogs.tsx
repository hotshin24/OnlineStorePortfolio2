import { useState } from "react";
import { useMutation } from "@tanstack/react-query";
import { Dialog } from "../../components/ui/Dialog";
import { DialogActions, MemoField, SelectField } from "../../components/ui/DialogParts";
import { adminCall } from "../../lib/api";
import { errorText } from "../../lib/errors";
import { useStockRefresh } from "../../lib/useStockRefresh";
import { DEFECT_REASON } from "../../config/codes";
import styles from "../../components/ui/Page.module.css";
import form from "../../components/ui/Form.module.css";

// 관리자 26 재고 불량 전환·해제·정정 (백엔드 IM-855·IM-856, 화면 IM-891 A): 수량 구역의 [불량 전환]·[불량 해제], 수불 원장 행의 [정정].
// 같은 창을 두 번 눌러도 한 번만 반영되게 창마다 요청 키(Idempotency-Key)를 하나 만든다.

const FORM = "stock-defect-form";
const NOTE_MAX = 167;

/** 정상 → 불량 (transfer) 또는 불량 → 정상 (release) */
export function DefectMoveDialog({ stockId, transfer, max, onClose, onDone }: {
  stockId: string; transfer: boolean; max: number; onClose: () => void; onDone: (t: string) => void;
}) {
  const refresh = useStockRefresh();
  const [key] = useState(() => crypto.randomUUID());
  const [qty, setQty] = useState("");
  const [reason, setReason] = useState("");
  const [note, setNote] = useState("");
  const n = Number(qty);
  const qtyOk = /^\d+$/.test(qty) && n >= 1 && n <= max;
  const ok = qtyOk && (!transfer || reason !== "") && note.trim() !== "";
  const m = useMutation({
    mutationFn: () => adminCall<{ normalQty: number; defectiveQty: number }>(
      `/api/admin/stocks/${stockId}/${transfer ? "defect-transfers" : "defect-releases"}`,
      { method: "POST", headers: { "Idempotency-Key": key }, body: JSON.stringify({ qty: n, ...(transfer ? { defectReasonCd: reason } : {}), reasonNoteCn: note.trim() }) }),
    onSuccess: (r) => { refresh(); onDone(`${transfer ? "불량으로 옮겼습니다" : "정상으로 되돌렸습니다"} (${n}장). 지금 정상 ${r.normalQty} · 불량 ${r.defectiveQty}.`); },
  });
  const title = transfer ? "불량 전환" : "불량 해제";
  return (
    <Dialog title={title} open onClose={onClose} actions={<DialogActions busy={m.isPending} ok={ok} okText={title} onCancel={onClose} formId={FORM} />}>
      <form id={FORM} className={styles.dialogForm} onSubmit={(e) => { e.preventDefault(); m.mutate(); }}>
        <p className={form.small}>
          {transfer ? `정상 재고를 불량으로 옮깁니다. 주문에 잡히지 않은 정상 ${max}장까지 옮길 수 있습니다.` : `불량을 재검수로 정상으로 되돌립니다. 불량 ${max}장까지 되돌릴 수 있습니다.`}
        </p>
        <label className={form.field}>
          <span>수량 (1~{max})</span>
          <input className={form.control} inputMode="numeric" value={qty} onChange={(e) => setQty(e.target.value.replace(/[^0-9]/g, ""))} />
        </label>
        {transfer && <SelectField label="불량 사유" value={reason} onChange={setReason} list={DEFECT_REASON} empty="고르세요" />}
        <MemoField label={`사유 설명 (필수, ${NOTE_MAX}자)`} value={note} onChange={setNote} maxLength={NOTE_MAX} />
        {m.isError && <p className={form.alert} role="alert">{errorText(m.error)}</p>}
      </form>
    </Dialog>
  );
}

/** 불량 전환·해제 원장 행의 수량 정정 (0이면 그 처리를 취소) */
export function DefectCorrectDialog({ ledgerId, nowQty, onClose, onDone }: { ledgerId: number; nowQty: number; onClose: () => void; onDone: (t: string) => void }) {
  const refresh = useStockRefresh();
  const [qty, setQty] = useState(String(nowQty));
  const [note, setNote] = useState("");
  const n = Number(qty);
  const ok = /^\d+$/.test(qty) && n !== nowQty && note.trim() !== "";
  const m = useMutation({
    mutationFn: () => adminCall<{ afterQty: number }>(`/api/admin/stock-defects/${ledgerId}/correction`, { method: "POST", body: JSON.stringify({ qty: n, reasonNoteCn: note.trim() }) }),
    onSuccess: (r) => { refresh(); onDone(r.afterQty === 0 ? `원장 #${ledgerId}의 처리를 취소했습니다.` : `원장 #${ledgerId}의 수량을 ${nowQty} → ${r.afterQty}로 정정했습니다.`); },
  });
  return (
    <Dialog title={`원장 #${ledgerId} 정정`} open onClose={onClose} actions={<DialogActions busy={m.isPending} ok={ok} okText="정정" onCancel={onClose} formId={FORM} />}>
      <form id={FORM} className={styles.dialogForm} onSubmit={(e) => { e.preventDefault(); m.mutate(); }}>
        <p className={form.small}>지금 {nowQty}장입니다. 원래 행을 되돌리는 행과 새 수량 행이 원장에 남고, 0을 넣으면 처리를 취소합니다.</p>
        <label className={form.field}>
          <span>고칠 수량 (0이면 취소)</span>
          <input className={form.control} inputMode="numeric" value={qty} onChange={(e) => setQty(e.target.value.replace(/[^0-9]/g, ""))} />
        </label>
        <MemoField label={`사유 설명 (필수, ${NOTE_MAX}자)`} value={note} onChange={setNote} maxLength={NOTE_MAX} />
        {m.isError && <p className={form.alert} role="alert">{errorText(m.error)}</p>}
      </form>
    </Dialog>
  );
}
