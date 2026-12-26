"use client";

import { OrderFreebies } from "./OrderFreebies";

import { useEffect, useState } from "react";
import { ConfirmDialog } from "@/components/ui/ConfirmDialog";
import form from "@/components/ui/Form.module.css";
import table from "@/components/ui/Table.module.css";
import { formatPrice } from "@/lib/format";
import { speak, stopSpeaking } from "@/lib/voice";
import type { Quote } from "@/lib/order";
import styles from "./CheckoutReview.module.css";

type Item = { skuId: number; qty: number; sku?: { styleNm?: string; colorDisplayNm?: string; sizeCd?: string } };

const maskPhone = (p: string) => p.replace(/\D/g, "").replace(/^(\d{3})(\d+)(\d{4})$/, "$1-****-$3");

/** 음성으로 온 주문의 마지막 확인 (#9, 설계 초안 6·7단계). 금액은 모두 서버 견적. 말로는 누를 수 없고 단추를 눌러야 주문을 만든다 */
export function OrderReview({ open, quote: q, items, to, busy, onConfirm, onClose }: {
  open: boolean; busy: boolean; quote: Quote; items: Item[]; to: { name: string; phone: string; address: string; note: string }; onConfirm: () => void; onClose: () => void;
}) {
  const [noVoice, setNoVoice] = useState(false);
  useEffect(() => (open ? stopSpeaking : undefined), [open]);
  const count = items.reduce((n, l) => n + l.qty, 0);
  // 주소와 전화번호는 읽지 않는다
  const read = () => setNoVoice(!speak(`${items.map((l) => `${l.sku?.styleNm ?? "상품"} ${l.qty}개`).join(", ")}. 모두 ${count}개, 결제할 금액은 ${q.paymentAmt!.toLocaleString("ko-KR")}원입니다. 맞으면 화면의 단추를 눌러 주세요.`, "ko-KR", () => undefined));
  return (
    <ConfirmDialog open={open} title="Review your order" busy={busy} confirmLabel="Confirm and go to payment" cancelLabel="Go back" onConfirm={onConfirm} onClose={onClose}>
      <div className={styles.scroll}>
        <table className={table.table}>
          <thead>
            <tr>
              <th scope="col">Item</th>
              <th scope="col">SKU</th>
              <th scope="col">Qty</th>
              <th scope="col">Price</th>
            </tr>
          </thead>
          <tbody>
            {items.map((l) => {
              const line = q.lines?.find((x) => x.skuId === l.skuId);
              return (
                <tr key={l.skuId}>
                  <td>
                    {l.sku?.styleNm}
                    <br />
                    {l.sku?.colorDisplayNm} · Size {l.sku?.sizeCd}
                  </td>
                  <td>{l.skuId}</td>
                  <td>{l.qty}</td>
                  <td>{line?.productAmt != null ? formatPrice(line.productAmt) : "-"}</td>
                </tr>
              );
            })}
          </tbody>
        </table>
      </div>
      <OrderFreebies item={q.freebie} preview />
      <dl className={styles.list}>
        <dt>Subtotal</dt>
        <dd>{formatPrice(q.productTotalAmt!)}</dd>
        {q.gradeDiscountAmt! > 0 && (
          <>
            <dt>Member discount</dt>
            <dd>−{formatPrice(q.gradeDiscountAmt!)}</dd>
          </>
        )}
        <dt>Shipping</dt>
        <dd>{q.deliveryFeeAmt === 0 ? "Free" : formatPrice(q.deliveryFeeAmt!)}</dd>
        <dt>Total to pay</dt>
        <dd>
          <strong>{formatPrice(q.paymentAmt!)}</strong>
        </dd>
        <dt>Deliver to</dt>
        <dd>
          {to.name} · {maskPhone(to.phone)}
          <br />
          {to.address}
          {to.note && (
            <>
              <br />
              {to.note}
            </>
          )}
        </dd>
      </dl>
      <button type="button" className={form.textLink} onClick={read}>
        Read the summary aloud
      </button>
      {noVoice && <p role="status">This device has no Korean voice to read with.</p>}
    </ConfirmDialog>
  );
}
