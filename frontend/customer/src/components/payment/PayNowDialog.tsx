"use client";

import { useRouter } from "next/navigation";
import { useRef, useState } from "react";
import type { ApiError } from "@/lib/auth";
import { formatPrice } from "@/lib/format";
import { startPayment } from "@/lib/order";
import { AREA_UNVERIFIED } from "@/config/delivery";
import { completeHref, LOCK_RETRY, LOCK_RETRY_TEXT, PAY_METHODS, startKeyFor, type StartKey } from "@/lib/payment";
import { ConfirmDialog } from "@/components/ui/ConfirmDialog";
import form from "@/components/ui/Form.module.css";
import { PaymentDialog, type PendingPayment } from "./PaymentDialog";

// 결제 대기 주문 다시 결제 (구현 IM-516 A): 결제 수단을 고르고 → 결제 시작 API(주문번호로) → 체크아웃과 같은 데모 PG 창.
// 결제 창을 닫아도 주문은 결제 대기로 남아 결제 기한까지 다시 할 수 있다.
export type PayTarget = { orderNo: string; amount: number };

type Props = { target: PayTarget | null; onClose: () => void; onPaid: (orderNo: string) => void };

export function PayNowDialog({ target, onClose, onPaid }: Props) {
  const router = useRouter();
  const [method, setMethod] = useState("CARD");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [payment, setPayment] = useState<PendingPayment | null>(null);
  const startKey = useRef<StartKey>(null); // 결제 시작 요청 키 (STB-37)

  async function start() {
    if (!target) return;
    const pay = PAY_METHODS.find((m) => m.code === method)!;
    setBusy(true);
    setError(null);
    try {
      startKey.current = startKeyFor(startKey.current, target.orderNo, pay.code);
      const p = await startPayment(startKey.current.key, target.orderNo, pay.paymentMethodCd, pay.easyPayProviderCd);
      startKey.current = null;
      setPayment({ paymentNo: p.paymentNo!, orderNo: target.orderNo, amount: p.requestAmt!, methodLabel: pay.label });
    } catch (e) {
      const code = (e as ApiError)?.code;
      setError(
        code === "ORDER_NOT_PAYABLE"
          ? "This order can no longer be paid. The payment deadline may have passed."
          : code === "PAYMENT_IN_PROGRESS"
            ? "A payment for this order is already in progress. Please check again in a moment."
            : code === "DELIVERY_AREA_NOT_SUPPORTED"
              ? "We can't deliver to this order's address yet, so it can't be paid. Please place a new order with a different address."
              : code === "DELIVERY_AREA_UNVERIFIED"
                ? `${AREA_UNVERIFIED} This order can't be paid until then. Please contact Customer Service.`
                : code === LOCK_RETRY
                  ? LOCK_RETRY_TEXT
                  : "We couldn't start the payment. Please try again.",
      );
    } finally {
      setBusy(false);
    }
  }

  function close() {
    setError(null);
    setPayment(null);
    onClose();
  }

  return (
    <>
      <ConfirmDialog
        open={target !== null && payment === null}
        title="Pay for your order"
        confirmLabel={target ? `Continue to pay ${formatPrice(target.amount)}` : "Continue"}
        busy={busy}
        error={error}
        onConfirm={start}
        onClose={close}
      >
        <p>Order {target?.orderNo}</p>
        <fieldset className={form.fieldset}>
          <legend className={form.legend}>Payment method</legend>
          {PAY_METHODS.map((m) => (
            <label key={m.code} className={form.check}>
              <input type="radio" name="paynow" value={m.code} checked={method === m.code} onChange={() => setMethod(m.code)} />
              {m.label}
            </label>
          ))}
        </fieldset>
      </ConfirmDialog>
      <PaymentDialog
        payment={payment}
        onClose={close}
        onApproved={(orderNo) => {
          setPayment(null);
          onPaid(orderNo);
        }}
        onUnresolved={(orderNo, paymentNo) => {
          close();
          router.push(completeHref(orderNo, paymentNo));
        }}
        onFailed={(message) => {
          setPayment(null);
          setError(message);
        }}
      />
    </>
  );
}
