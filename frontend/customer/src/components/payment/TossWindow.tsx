"use client";

import { useEffect, useImperativeHandle, useRef, useState, type Ref } from "react";
import { currentMember, memberEpoch } from "@/components/layout/session";
import { failPayment, startPayment } from "@/lib/order";
import { startKeyFor, type StartKey, USER_CANCEL_CODE, isPaymentCanceled } from "@/lib/payment";
import { loadToss, saveTossAttempt, TEST_PAYMENT_NOTICE } from "@/lib/toss";
import { isSafari, tossUnavailable, tossWindowRequest, type TossPaymentWindow } from "@/lib/tossWindow";
import type { CheckoutPaymentTarget } from "../checkout/PaymentMethodSection";

export type TossWindowHandle = { pay(target: CheckoutPaymentTarget): Promise<void> };
type Props = { clientKey: string; amount: number | null; onReady(amount: number | null): void; ref: Ref<TossWindowHandle>; onUnresolved(orderNo: string, paymentNo: string): void };
export function TossWindow({ clientKey, amount, onReady, ref, onUnresolved }: Props) {
  const [error, setError] = useState<string | null>(null);
  const sdk = useRef<TossPaymentWindow | null>(null);
  const lock = useRef(false);
  const key = useRef<StartKey>(null);
  const epoch = useRef(memberEpoch());
  useEffect(() => {
    let alive = true;
    onReady(null);
    if (amount === null) return;
    void loadToss().then(() => {
      if (!alive) return;
      if (!clientKey.startsWith("test_ck_") || clientKey.toLowerCase().includes("live")) throw new Error("Test payment key required");
      sdk.current = window.TossPayments!(clientKey).payment({ customerKey: crypto.randomUUID() });
      setError(null); onReady(amount);
    }).catch(() => { if (alive) setError("Test payment is unavailable. Reload to try again."); });
    return () => { alive = false; sdk.current = null; onReady(null); };
  }, [clientKey, amount, onReady]);

  async function pay(target: CheckoutPaymentTarget) {
    if (lock.current || !sdk.current || amount === null || target.amount !== amount) throw new Error("Payment window is not ready");
    if (memberEpoch() !== epoch.current || !currentMember()) throw new Error("Please sign in again before paying.");
    const reason = tossUnavailable(target.method.code, isSafari(navigator.userAgent));
    if (reason) { setError(reason); throw new Error(reason); }
    lock.current = true; setError(null);
    let paymentNo: string | undefined;
    try {
      sessionStorage.setItem("monowave.toss.storage-check", "1");
      sessionStorage.removeItem("monowave.toss.storage-check");
      key.current = startKeyFor(key.current, target.orderNo, target.method.code);
      const p = await startPayment(key.current.key, target.orderNo, target.method.paymentMethodCd, target.method.easyPayProviderCd, amount);
      paymentNo = p.paymentNo;
      if (!paymentNo || p.requestAmt !== amount || !Number.isSafeInteger(p.requestAmt)) throw new Error("Amount changed");
      if (memberEpoch() !== epoch.current || !currentMember()) throw new Error("Account changed");
      saveTossAttempt({ paymentNo, orderNo: target.orderNo, amount, owner: currentMember()!, at: Date.now() });
      await sdk.current!.requestPayment(tossWindowRequest(target.method, paymentNo, amount, target.orderName, location.origin));
    } catch (e) {
      if (memberEpoch() !== epoch.current) { onReady(null); return; }
      const code = (e as { code?: string } | null)?.code;
      if (paymentNo && isPaymentCanceled(code)) {
        try {
          await failPayment(paymentNo, USER_CANCEL_CODE, "Customer canceled test payment");
          key.current = null;
          setError("Payment canceled. You can try again.");
        } catch { onUnresolved(target.orderNo, paymentNo); }
      } else if (paymentNo) onUnresolved(target.orderNo, paymentNo);
      else throw e;
    } finally { lock.current = false; }
  }
  useImperativeHandle(ref, () => ({ pay }));
  return <div><p role="status">{TEST_PAYMENT_NOTICE}</p>{error && <p role="alert">{error}</p>}</div>;
}
