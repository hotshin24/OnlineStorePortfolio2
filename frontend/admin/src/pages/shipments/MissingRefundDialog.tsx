import { useEffect, useRef, useState } from "react";
import { useMutation, useQuery } from "@tanstack/react-query";
import { Dialog } from "../../components/ui/Dialog";
import { DialogActions, MemoField, SelectField } from "../../components/ui/DialogParts";
import { MAYBE_SAVED, NOT_SAVED, RefundProgress, UnknownResult } from "../../components/ui/RefundOutcome";
import { REQUEST_CHANNEL } from "../../config/codes";
import { isApiError } from "../../lib/api";
import { errorText, seenErrorText } from "../../lib/errors";
import { fetchMissingRefunds, isUnknownResult, type RefundStatus } from "../../lib/refundStatus";
import { itemName, quoteMissingRefund, requestMissingRefund, shortageLeft, type MissingRefundInput, type MissingRefundQuote } from "../../lib/shipments";
import type { Row } from "../../lib/orders";
import { num, won } from "../../lib/format";
import { useRefresh } from "./useRefresh";
import table from "../../components/ui/Table.module.css";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";

const FORM = "missing-refund-form";
const CHANNELS = REQUEST_CHANNEL.filter(([c]) => c === "PHONE" || c === "EMAIL");

/** 못 받은 수량 환불 (대기-28 A, STB-102, 환불화면 A). 재고가 있으면 재발송을 권하고, 고객이 환불을 요청했으면 그 요청을 적고 환불한다. 한도와 금액은 서버가 셈한다 */
export function MissingRefundDialog({ waybill, lines, items, onClose }: { waybill: Row; lines: Row[]; items: Row[]; onClose: () => void }) {
  const refresh = useRefresh();
  const id = Number(waybill.SHIPMENT_WAYBILL_ID);
  const [open] = useState(() => lines.filter((l) => shortageLeft(l) > 0));   // 저장 뒤 다시 읽어도 이 창의 목록은 그대로
  const name = (itemId: unknown) => itemName(items.find((i) => Number(i.SHIPMENT_REQUEST_ITEM_ID) === Number(itemId)));
  const [item, setItem] = useState(String(open[0]?.SHIPMENT_REQUEST_ITEM_ID ?? ""));
  const [qty, setQty] = useState("");   // 미리 채우지 않는다 (승인 조건 ①)
  const [asked, setAsked] = useState(false);
  const [channel, setChannel] = useState("PHONE");
  const [receivedAt, setReceivedAt] = useState("");
  const [reason, setReason] = useState("");
  const [evidence, setEvidence] = useState("");
  const [seen, setSeen] = useState<{ body: MissingRefundInput; q: MissingRefundQuote; before: number[] } | null>(null);
  const [notice, setNotice] = useState("");
  const [stale, setStale] = useState(false);

  const limit = useQuery({ queryKey: ["missingRefund", id, item], queryFn: () => quoteMissingRefund(id, Number(item)), enabled: item !== "", staleTime: 0, gcTime: 0, retry: false });
  const d = limit.data;
  const n = Number(qty);
  const inStock = !!d && n > d.maxQty;   // 다시 보낼 재고가 있는 수량까지 환불하려는 것
  const askedOk = !asked || (receivedAt !== "" && reason.trim() !== "");
  const ok = !stale && !limit.error && !!d && /^[1-9]\d{0,4}$/.test(qty) && n <= d.customerMaxQty && (!inStock || asked) && askedOk && evidence.trim() !== "";

  const headRef = useRef<HTMLParagraphElement>(null);
  useEffect(() => { if (seen) headRef.current?.focus(); }, [seen]);
  const restart = (text: string) => {
    setNotice(text);
    setSeen(null);
    void limit.refetch();
  };
  const quote = useMutation({
    // 보내기 전에 이 박스의 환불 목록도 읽어 둔다: 답을 놓쳤을 때 새로 생긴 것이 있는지 견준다
    mutationFn: () => Promise.all([quoteMissingRefund(id, Number(item), n), fetchMissingRefunds(id)]),
    onMutate: () => setNotice(""),   // 앞의 안내가 이번 오류를 가리지 않게
    onSuccess: ([q, before]) => {
      setSeen({ q, before: before.map((r) => r.refundRequestId), body: {
        shipmentRequestItemId: Number(item), qty: q.qty, rowVer: q.rowVer, expectedRefundAmt: q.refundAmt, evidenceDesc: evidence.trim(),
        customerRequest: asked ? { receiptChannelCd: channel, receivedAt: `${receivedAt}:00`, reasonDesc: reason.trim() } : null,
      } });
    },
  });
  const m = useMutation({
    mutationFn: (b: MissingRefundInput) => requestMissingRefund(id, b),
    onSuccess: refresh,
    onError: (e) => {
      if (isUnknownResult(e)) return;
      refresh();
      if (isApiError(e) && e.code === "ROW_VERSION_CONFLICT") setStale(true);
      restart(seenErrorText(e));
    },
  });
  // 응답을 못 받았을 때: 새로 생긴 환불이 있으면 저장된 것이고 그 상태를 보인다. 없으면 줄의 버전을 견준다.
  // 저장되면 주문 상품의 상태가 바뀌어 견적이 409로 거절되는 일이 많으므로, 까닭이 있는 거절은 "바뀌었다"로 본다 (5번이 찾음)
  const [found, setFound] = useState<RefundStatus | null>(null);
  const verify = useMutation({
    mutationFn: async ({ before, body }: { before: number[]; body: MissingRefundInput }) => {
      const mine = (await fetchMissingRefunds(id)).find((r) => !before.includes(r.refundRequestId) && r.refundRequestKeyVal.startsWith(`MISSING_REFUND:${id}:${body.shipmentRequestItemId}:`));
      if (mine) return mine;
      try {
        return (await quoteMissingRefund(id, body.shipmentRequestItemId)).rowVer === body.rowVer;
      } catch (e) {
        if (isUnknownResult(e)) throw e;
        return false;
      }
    },
    onSuccess: (r) => {
      refresh();
      m.reset();
      if (typeof r === "object") return setFound(r);
      if (!r) setStale(true);
      restart(r ? NOT_SAVED : MAYBE_SAVED);
    },
  });

  if (found)
    return (
      <Dialog title="못 받은 수량 환불" open onClose={onClose} actions={<button type="button" className={styles.ok} onClick={onClose}>닫기</button>}>
        <p className={styles.lead}>환불은 이미 저장돼 있습니다. 다시 보내지 마세요.</p>
        <RefundProgress id={found.refundRequestId} amt={found.refundAmt} />
      </Dialog>
    );

  if (m.isSuccess)
    return (
      <Dialog title="못 받은 수량 환불" open onClose={onClose} actions={<button type="button" className={styles.ok} onClick={onClose}>닫기</button>}>
        <p className={styles.lead}>{num(m.variables.qty)}개의 환불을 접수했습니다.</p>
        <RefundProgress id={m.data.refundRequestId} amt={m.data.refundAmt} />
      </Dialog>
    );

  if (seen) {
    const { q, body } = seen;
    const unknown = m.isError && isUnknownResult(m.error);
    return (
      <Dialog title="못 받은 수량 환불" open onClose={onClose} actions={
        <>
          <button type="button" className={styles.cancel} disabled={m.isPending || unknown} onClick={() => restart("")}>고치기</button>
          <button type="button" className={styles.ok} disabled={m.isPending || unknown} onClick={() => m.mutate(body)}>{m.isPending ? "처리 중…" : `${won(q.refundAmt)} 환불`}</button>
        </>
      }>
        <div className={styles.dialogForm}>
          <p className={styles.lead} tabIndex={-1} ref={headRef}>이대로 환불할까요?</p>
          {unknown && <UnknownResult checking={verify.isPending} failed={verify.isError} onCheck={() => verify.mutate(seen)} />}
          <dl className={table.dl}>
            <dt>상품</dt><dd>{q.itemNm}</dd>
            <dt>컬러 / 사이즈</dt><dd>{q.colorNm} / {q.sizeNm}</dd>
            <dt>환불 수량</dt><dd><b>{num(q.qty)}개</b></dd>
            <dt>환불 뒤 남는 미수령</dt><dd>{num(q.customerMaxQty - q.qty)}개</dd>
            <dt>환불 예정액</dt><dd><b>{won(q.refundAmt)}</b></dd>
            {q.deliveryFeeAmt > 0 && <><dt>그 가운데 배송비</dt><dd>{won(q.deliveryFeeAmt)}</dd></>}
            {body.customerRequest && <><dt>고객의 요청</dt><dd>{body.customerRequest.reasonDesc}</dd></>}
            <dt>근거</dt><dd>{body.evidenceDesc}</dd>
          </dl>
          <p className={form.small}>주문 상품의 취소 수량이 늘고 환불 요청이 만들어집니다. 재고는 바뀌지 않습니다. 환불은 되돌릴 수 없습니다.</p>
        </div>
      </Dialog>
    );
  }

  const error = quote.error ?? limit.error;
  return (
    <Dialog title="못 받은 수량 환불" open onClose={onClose} actions={<DialogActions formId={FORM} busy={quote.isPending} ok={ok} okText="다음" onCancel={onClose} />}>
      <form id={FORM} className={styles.dialogForm} onSubmit={(e) => (e.preventDefault(), ok && quote.mutate())}>
        <p className={styles.lead}>송장 {String(waybill.TRACKING_NO ?? id)}{open.length === 1 && ` · ${name(item)}`}</p>
        {(error || notice) && <p className={form.alert} role="alert">{notice || errorText(error)}</p>}
        {open.length > 1 && (
          <SelectField label="상품" value={item} disabled={quote.isPending} onChange={(v) => (setItem(v), setQty(""), setNotice(""), quote.reset())}
            list={open.map((l) => [String(l.SHIPMENT_REQUEST_ITEM_ID), name(l.SHIPMENT_REQUEST_ITEM_ID)] as const)} />
        )}
        {d && (
          <p className={form.notice}>
            못 받은 것으로 확정하고 아직 처리하지 않은 수량은 {num(d.customerMaxQty)}개입니다.
            {d.reshippableQty > 0 && ` 그 가운데 ${num(d.reshippableQty)}개는 출고 센터에 재고가 있습니다. 먼저 재발송을 권합니다.`}
          </p>
        )}
        <label className={form.field}>
          <span>환불 수량</span>
          <input className={form.control} inputMode="numeric" value={qty} onChange={(e) => (setQty(e.target.value.replace(/[^0-9]/g, "")), quote.reset())} />
        </label>
        {d && n > d.customerMaxQty && <p className={form.alert} role="alert">{num(d.customerMaxQty)}개까지 환불할 수 있습니다.</p>}
        <label className={form.check}>
          <input type="checkbox" checked={asked} onChange={(e) => setAsked(e.target.checked)} />
          고객이 재발송 대신 환불을 요청했습니다
        </label>
        {inStock && !asked && n <= d.customerMaxQty && <p className={form.small}>{num(d.maxQty)}개를 넘는 수량은 다시 보낼 재고가 있습니다. 고객이 환불을 요청했을 때만 환불할 수 있습니다.</p>}
        {asked && (
          <>
            <div className={styles.pair}>
              <SelectField label="요청을 받은 경로" value={channel} onChange={setChannel} list={CHANNELS} />
              <label className={form.field}>
                <span>요청을 받은 일시</span>
                <input type="datetime-local" className={form.control} value={receivedAt} onChange={(e) => setReceivedAt(e.target.value)} />
              </label>
            </div>
            <MemoField label="고객이 환불을 원하는 까닭" value={reason} onChange={setReason} maxLength={100} />
          </>
        )}
        <MemoField label="근거 (필수, 예: 문의 번호, 통화 기록)" value={evidence} onChange={setEvidence} maxLength={167} />
      </form>
    </Dialog>
  );
}
