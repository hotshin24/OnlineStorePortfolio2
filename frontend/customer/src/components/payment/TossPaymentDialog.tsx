"use client";

import { useEffect, useRef, useState } from "react";
import { ConfirmDialog } from "@/components/ui/ConfirmDialog";
import { formatPrice } from "@/lib/format";
import { paymentConfig, type PaymentConfig } from "@/lib/toss";
import type { CheckoutPaymentTarget } from "../checkout/PaymentMethodSection";
import { TossWidget, type TossWidgetHandle } from "./TossWidget";
import { TossWindow } from "./TossWindow";

export type TossTarget = CheckoutPaymentTarget;
type Props = { target: TossTarget; onClose(): void; onUnresolved(orderNo: string, paymentNo: string): void };
export function TossPaymentDialog({ target, onClose, onUnresolved }: Props) {
  const [config, setConfig] = useState<PaymentConfig | null>(null);
  const [readyAmount, setReadyAmount] = useState<number | null>(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const sdk = useRef<TossWidgetHandle>(null);
  useEffect(() => {
    let alive = true;
    void paymentConfig().then((value) => {
      if (!alive) return;
      if (value.pg !== "TOSS_TEST") { setError("Payment environment changed. Close and try again."); return; }
      setConfig(value);
    }).catch(() => { if (alive) setError("Test payment is unavailable. Close and try again."); });
    return () => { alive = false; };
  }, []);
  async function pay() {
    if (!sdk.current || readyAmount !== target.amount || busy) return;
    setBusy(true); setError(null);
    try { await sdk.current.pay(target); }
    catch { setError("We couldn't start the payment. Please try again."); }
    finally { setBusy(false); }
  }
  const props = { amount: target.amount, onReady: setReadyAmount, ref: sdk, onUnresolved };
  return <ConfirmDialog open title="Test payment" confirmLabel={`Pay ${formatPrice(target.amount)}`} confirmDisabled={readyAmount !== target.amount} busy={busy} error={error} onConfirm={() => void pay()} onClose={onClose}>
    <p>Order {target.orderNo} · {target.method.label} · {formatPrice(target.amount)}</p>
    {config?.pg === "TOSS_TEST" && (config.clientKey.startsWith("test_gck_")
      ? <TossWidget {...props} clientKey={config.clientKey} />
      : <TossWindow {...props} clientKey={config.clientKey} />)}
  </ConfirmDialog>;
}
