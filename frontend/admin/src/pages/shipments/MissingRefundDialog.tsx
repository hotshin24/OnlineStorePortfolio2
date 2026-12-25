import { useState } from "react";
import { useMutation, useQuery } from "@tanstack/react-query";
import { Dialog } from "../../components/ui/Dialog";
import { DialogActions, SelectField } from "../../components/ui/DialogParts";
import { errorText } from "../../lib/errors";
import { itemName, quoteMissingRefund, requestMissingRefund, shortageLeft } from "../../lib/shipments";
import type { Row } from "../../lib/orders";
import { num, won } from "../../lib/format";
import { useRefresh } from "./useRefresh";
import table from "../../components/ui/Table.module.css";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";

const FORM = "missing-refund-form";

/** 못 받은 수량 환불 (대기-28 A, STB-102): 다시 보낼 재고가 없는 확정 미수령만. 수량의 한도와 금액은 모두 서버가 셈한다 */
export function MissingRefundDialog({ waybill, lines, items, onClose }: { waybill: Row; lines: Row[]; items: Row[]; onClose: () => void }) {
  const refresh = useRefresh();
  const id = Number(waybill.SHIPMENT_WAYBILL_ID);
  const open = lines.filter((l) => shortageLeft(l) > 0);
  const name = (itemId: unknown) => itemName(items.find((i) => Number(i.SHIPMENT_REQUEST_ITEM_ID) === Number(itemId)));
  const [item, setItem] = useState(String(open[0]?.SHIPMENT_REQUEST_ITEM_ID ?? ""));
  const [qty, setQty] = useState<string | null>(null);   // null: 서버가 정한 최대 수량
  const valid = qty === null || /^[1-9]\d{0,4}$/.test(qty);
  const q = useQuery({
    queryKey: ["shipment", "missingRefund", id, item, qty],
    queryFn: () => quoteMissingRefund(id, Number(item), qty === null ? undefined : Number(qty)),
    enabled: item !== "" && valid, staleTime: 0, gcTime: 0, retry: false,
  });
  const d = q.data;
  const m = useMutation({
    mutationFn: (x: { qty: number; rowVer: number; refundAmt: number }) => requestMissingRefund(id, { shipmentRequestItemId: Number(item), qty: x.qty, rowVer: x.rowVer, expectedRefundAmt: x.refundAmt }),
    onSuccess: refresh,
    onError: refresh,   // 금액이나 수량이 바뀌었으면 새 값을 다시 읽어 보인다
  });
  const pick = (f: () => void) => {
    if (m.isPending) return;
    m.reset();
    f();
  };
  if (m.isSuccess)
    return (
      <Dialog title="못 받은 수량 환불" open onClose={onClose} actions={<button type="button" className={styles.ok} onClick={onClose}>닫기</button>}>
        <p className={form.notice} role="status">{num(m.variables.qty)}개, {won(m.data.refundAmt)} 환불을 요청했습니다.</p>
      </Dialog>
    );
  const ready = valid && !q.isFetching && !!d && d.maxQty > 0 && d.qty >= 1 && d.qty <= d.maxQty && (qty === null || d.qty === Number(qty));
  return (
    <Dialog title="못 받은 수량 환불" open onClose={onClose}
      actions={<DialogActions formId={FORM} busy={m.isPending} ok={ready} okText={ready ? `${won(d.refundAmt)} 환불` : "환불"} onCancel={onClose} />}>
      <form id={FORM} className={styles.dialogForm} onSubmit={(e) => (e.preventDefault(), ready && m.mutate(d))}>
        <p className={styles.lead}>송장 {String(waybill.TRACKING_NO ?? id)} · 못 받은 것으로 확정한 수량을 환불합니다{open.length === 1 && ` · ${name(item)}`}</p>
        {(m.error ?? q.error) && <p className={form.alert} role="alert">{errorText(m.error ?? q.error)}</p>}
        {open.length > 1 && <SelectField label="상품" value={item} onChange={(v) => pick(() => (setItem(v), setQty(null)))} list={open.map((l) => [String(l.SHIPMENT_REQUEST_ITEM_ID), name(l.SHIPMENT_REQUEST_ITEM_ID)] as const)} />}
        {d && d.maxQty > 0 && (
          <label className={form.field}>
            <span>환불 수량 (최대 {num(d.maxQty)})</span>
            <input className={form.control} inputMode="numeric" disabled={m.isPending} value={qty ?? String(d.qty)} onChange={(e) => pick(() => setQty(e.target.value.replace(/[^0-9]/g, "")))} />
          </label>
        )}
        {d && d.reshippableQty > 0 && (
          <p className={form.notice}>
            {d.maxQty === 0 ? "모두 출고 센터에 재고가 있습니다. 재발송하세요." : `${num(d.reshippableQty)}개는 출고 센터에 재고가 있어 환불하지 않습니다. 재발송하세요.`}
          </p>
        )}
        {ready && (
          <dl className={table.dl}>
            <dt>환불 예정액</dt><dd><b>{won(d.refundAmt)}</b></dd>
            {d.deliveryFeeAmt > 0 && <><dt>그 가운데 배송비</dt><dd>{won(d.deliveryFeeAmt)}</dd></>}
          </dl>
        )}
        <p className={form.small}>주문 상품의 취소 수량이 늘고 환불 요청이 만들어집니다. 재고는 바뀌지 않습니다. 환불은 되돌릴 수 없습니다.</p>
      </form>
    </Dialog>
  );
}
