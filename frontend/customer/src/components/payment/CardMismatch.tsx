"use client";

import Link from "next/link";
import { useCallback, useEffect, useState } from "react";
import { contact } from "@/config/legal";
import { formatPrice } from "@/lib/format";
import { getPayment, type PaymentView } from "@/lib/order";
import { payName, type PayCondition } from "@/lib/paymentDiscount";
import { ymdHm } from "@/lib/orderStatus";
import form from "@/components/ui/Form.module.css";
import button from "@/components/ui/Button.module.css";
import styles from "./CardMismatch.module.css";

// 할인받은 주문을 다른 카드로 냈을 때 (PYC-254 A, 화면 M4·M5). 앞 결제의 취소가 확인되기 전에는 다시 결제하는 단추를 두지 않는다.
// 취소됨, 처리 중, 실패, 결과 미확인을 나눠 보인다. 15초마다 5분까지 저절로 묻고, 그 뒤에는 고객이 누를 때만 묻는다.
const POLL_MS = 15_000;
const POLLS = 20;

type Props = {
  paymentNo: string;
  /** 이미 받은 결제 응답. 없으면 바로 묻는다 */
  first?: PaymentView | null;
  condition: PayCondition | null;
  dueAt?: string | null;
  onPayAgain: () => void;
  busy?: boolean;
};

export function CardMismatch({ paymentNo, first = null, condition, dueAt, onPayAgain, busy }: Props) {
  const [v, setV] = useState<PaymentView | null>(first);
  const [checking, setChecking] = useState(false);
  const expired = v?.orderStatusCd === "PAYMENT_EXPIRED";
  const status = v?.autoCancelStatusCd ?? null;
  const settled = !!v && (status === null || status === "CANCELED");

  const ask = useCallback(() => getPayment(paymentNo).then(setV).catch(() => {}), [paymentNo]);
  useEffect(() => {
    if (settled) return;
    if (!v) void ask();
    let left = POLLS;
    const timer = setInterval(() => (left-- > 0 ? void ask() : clearInterval(timer)), POLL_MS);
    return () => clearInterval(timer);
    // v는 처음 한 번만 본다. 상태가 정해지면 settled가 멈춘다
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [settled, ask]);

  const withWhat = condition ? payName(condition, true) : "the payment method for this discount";
  const canPay = settled && !expired && (status === null || v?.payAgain === true);
  return (
    <div className={form.notice} role="status">
      {!v ? (
        <p>Checking your earlier payment…</p>
      ) : status === null ? (
        <p>This order has a payment discount, so it can only be paid with {withWhat}. You haven&apos;t been charged.</p>
      ) : status === "CANCELED" ? (
        <p>Your earlier payment was canceled. You&apos;ll get the full amount back.</p>
      ) : status === "PROCESSING" ? (
        <p>
          This order can only be paid with {withWhat}, so we&apos;re canceling your payment{v.requestAmt ? ` of ${formatPrice(v.requestAmt)}` : ""}.{" "}
          {expired ? "You'll get the full amount back." : "You can pay again once that's done, so you aren't charged twice."}
        </p>
      ) : (
        <p>
          We couldn&apos;t confirm that your earlier payment was canceled. Please don&apos;t pay again. Contact us at {contact.phone} and we&apos;ll sort it out.
        </p>
      )}
      {expired && (
        <p>
          This order has expired, so please place a new one. <Link href="/bag">Back to bag</Link>
        </p>
      )}
      {!expired && dueAt && (settled || status === "PROCESSING") && <p>Pay by {ymdHm(dueAt)}.</p>}
      {canPay && (
        <button type="button" className={`${button.btn} ${button.line} ${styles.action}`} onClick={onPayAgain} disabled={busy}>
          {busy ? "Please wait…" : `Pay with ${condition ? payName(condition) : "the right method"}`}
        </button>
      )}
      {!settled && (
        <button
          type="button"
          className={`${button.btn} ${button.line} ${styles.action}`}
          disabled={checking}
          onClick={async () => {
            setChecking(true);
            await ask();
            setChecking(false);
          }}
        >
          {checking ? "Checking…" : "Check again"}
        </button>
      )}
    </div>
  );
}
