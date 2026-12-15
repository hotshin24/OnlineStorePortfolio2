"use client";

import { useEffect, useRef, useState } from "react";
import { formatPrice } from "@/lib/format";
import { confirmPayment, failPayment } from "@/lib/order";
import { demoPaymentKey, USER_CANCEL_CODE } from "@/lib/payment";
import styles from "@/components/ui/DemoDialog.module.css";

// 데모 PG 결제 창 (구현 IM-492 A, 체크아웃과 내 계정의 다시 결제가 함께 씀 IM-516 A). 실제 흐름과 같게 결제 시작 API가 만든 결제를 이 창에서 승인 또는 취소한다.
// 결제 → 승인 API(가짜 PG는 결제 키를 그대로 승인), 취소·창 닫기 → 실패 API(사용자 취소 코드). 주문은 결제 대기로 남아 다시 결제할 수 있다.
export type PendingPayment = { paymentNo: string; orderNo: string; amount: number; methodLabel: string };

type Props = {
  payment: PendingPayment | null;
  onClose: () => void;
  onApproved: (orderNo: string) => void;
  onFailed: (message: string) => void;
};

export function PaymentDialog({ payment, onClose, onApproved, onFailed }: Props) {
  const ref = useRef<HTMLDialogElement>(null);
  const [busy, setBusy] = useState(false);
  const done = useRef(false);

  useEffect(() => {
    const d = ref.current;
    if (!d || !payment) return;
    done.current = false;
    d.showModal();
    return () => {
      if (d.open) d.close();
    };
  }, [payment]);

  if (!payment) return null;

  async function pay() {
    if (!payment || busy) return;
    setBusy(true);
    try {
      const r = await confirmPayment(payment.paymentNo, demoPaymentKey(), payment.amount);
      done.current = true;
      // 결과 불명(UNKNOWN)도 완료 쪽으로 보내 주문 상태를 보여 준다 (배치가 PG에 다시 묻는다, IM-71 B)
      if (r.paymentStatusCd === "APPROVED" || r.paymentStatusCd === "UNKNOWN") onApproved(payment.orderNo);
      else onFailed("Your payment was declined. Please try another payment method.");
    } catch {
      done.current = true;
      onFailed("We couldn't complete your payment. Please try again.");
    } finally {
      setBusy(false);
    }
  }

  async function cancel() {
    if (!payment || done.current) return onClose();
    done.current = true;
    try {
      await failPayment(payment.paymentNo, USER_CANCEL_CODE, "Customer closed the payment window");
    } catch {
      // 실패 통지가 안 돼도 결제 만료 배치가 정리한다
    }
    onFailed("Payment canceled. You can try again.");
  }

  return (
    <dialog ref={ref} className={styles.dialog} aria-labelledby="pg-title" onCancel={(e) => (e.preventDefault(), cancel())}>
      <div className={styles.head}>
        <h2 id="pg-title">Payment</h2>
        <span className={styles.demo}>Demo PG</span>
      </div>
      <p className={styles.method}>{payment.methodLabel}</p>
      <p className={styles.text}>
        This window stands in for the payment provider. A real provider would ask for your card or wallet details. No money is
        charged in this demo.
      </p>
      <p className={styles.txn}>
        Order {payment.orderNo} · {formatPrice(payment.amount)}
      </p>
      <div className={styles.buttons}>
        <button type="button" className={styles.primary} onClick={pay} disabled={busy}>
          {busy ? "Paying…" : `Pay ${formatPrice(payment.amount)}`}
        </button>
        <button type="button" className={styles.secondary} onClick={cancel} disabled={busy}>
          Cancel
        </button>
      </div>
    </dialog>
  );
}
