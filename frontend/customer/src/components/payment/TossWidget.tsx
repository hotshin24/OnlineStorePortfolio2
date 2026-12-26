"use client";

import { useEffect, useImperativeHandle, useRef, useState, type Ref } from "react";
import { currentMember, memberEpoch } from "@/components/layout/session";
import { failPayment, startPayment } from "@/lib/order";
import { startKeyFor, type StartKey, USER_CANCEL_CODE, isPaymentCanceled } from "@/lib/payment";
import { loadToss, saveTossAttempt, TEST_PAYMENT_NOTICE, tossMethod, type AgreementWidget, type MethodWidget, type TossWidgets } from "@/lib/toss";

export type TossTarget = { orderNo: string; amount: number; orderName: string };
export type TossWidgetHandle = { pay(target: TossTarget): Promise<void> };
type Props = { clientKey: string; amount: number | null; onReady(amount: number | null): void; ref: Ref<TossWidgetHandle>; onUnresolved(orderNo: string, paymentNo: string): void };

export function TossWidget({ clientKey, amount, onReady, ref, onUnresolved }: Props) {
  const [ready, setReady] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const sdk = useRef<TossWidgets | null>(null);
  const methods = useRef<MethodWidget | null>(null);
  const key = useRef<StartKey>(null);
  const lock = useRef(false);
  const epoch = useRef(memberEpoch());

  useEffect(() => {
    let alive = true;
    // SDK 재초기화 때 이전 약관 동의와 준비 상태를 즉시 무효화한다.
    // eslint-disable-next-line react-hooks/set-state-in-effect
    setReady(false); onReady(null); setError(null);
    if (amount === null) return;
    const requestedAmount = amount;
    let disposeMethods: MethodWidget | undefined;
    let disposeAgreement: AgreementWidget | undefined;
    async function setup() {
      if (!clientKey.startsWith("test_gck_") || clientKey.toLowerCase().includes("live")) throw new Error("Test key required");
      await loadToss();
      if (!alive) return;
      const widgets = window.TossPayments!(clientKey).widgets({ customerKey: crypto.randomUUID() });
      sdk.current = widgets;
      await widgets.setAmount({ currency: "KRW", value: requestedAmount });
      if (!alive) return;
      disposeMethods = await widgets.renderPaymentMethods({ selector: "#toss-methods" });
      if (!alive) { await disposeMethods.destroy(); return; }
      methods.current = disposeMethods;
      disposeAgreement = await widgets.renderAgreement({ selector: "#toss-agreement" });
      if (!alive) { await disposeAgreement.destroy(); return; }
      const update = (status: { agreedRequiredTerms: boolean }) => { if (alive) { setReady(status.agreedRequiredTerms); onReady(status.agreedRequiredTerms ? amount : null); } };
      disposeAgreement.on("agreementStatusChange", update);
      update(disposeAgreement.getAgreementStatus());
    }
    void setup().catch(() => { if (alive) setError("Test payment is unavailable. Check the test configuration or try again later."); });
    return () => { alive = false; onReady(null); methods.current = null; sdk.current = null; void disposeMethods?.destroy().catch(() => {}); void disposeAgreement?.destroy().catch(() => {}); };
  }, [clientKey, amount, onReady]);

  async function pay(target: TossTarget) {
    if (!ready || amount === null || target.amount !== amount || lock.current || !methods.current || !sdk.current) throw new Error("Payment widget is not ready");
    if (memberEpoch() !== epoch.current || !currentMember()) return setError("Please sign in again before paying.");
    lock.current = true; setError(null);
    let paymentNo: string | undefined;
    try {
      const selected = tossMethod(methods.current.getSelectedPaymentMethod());
      if (!selected) { setError("Choose a card or a supported test wallet. Virtual accounts, Kakao Pay and PAYCO are unavailable."); return; }
      // Storage must work before creating a payment: canceled redirects may omit orderId.
      sessionStorage.setItem("monowave.toss.storage-check", "1");
      sessionStorage.removeItem("monowave.toss.storage-check");
      key.current = startKeyFor(key.current, target.orderNo, selected.code);
      const p = await startPayment(key.current.key, target.orderNo, selected.paymentMethodCd, selected.easyPayProviderCd, amount);
      paymentNo = p.paymentNo;
      if (!paymentNo || !Number.isSafeInteger(p.requestAmt) || p.requestAmt !== amount) throw new Error("Amount changed");
      if (memberEpoch() !== epoch.current) throw new Error("Account changed");
      saveTossAttempt({ paymentNo, orderNo: target.orderNo, amount: p.requestAmt!, owner: currentMember()!, at: Date.now() });
      await sdk.current.setAmount({ currency: "KRW", value: p.requestAmt! });
      await sdk.current.requestPayment({ orderId: paymentNo, orderName: target.orderName.slice(0, 100), successUrl: `${location.origin}/checkout/toss/success`, failUrl: `${location.origin}/checkout/toss/fail`, windowTarget: "self" });
    } catch (e) {
      if (memberEpoch() !== epoch.current) { setReady(false); onReady(null); return; }
      if (paymentNo && isPaymentCanceled((e as { code?: string } | null)?.code)) {
        try {
          await failPayment(paymentNo, USER_CANCEL_CODE, "Customer canceled test payment");
          key.current = null;
          setError("Payment canceled. You can try again.");
        } catch { onUnresolved(target.orderNo, paymentNo); }
      } else if (paymentNo) onUnresolved(target.orderNo, paymentNo);
      else setError("We couldn't start the payment. Please check your order and try again.");
    } finally { lock.current = false; }
  }

  useImperativeHandle(ref, () => ({ pay }));
  return <div>
    <p role="status">{TEST_PAYMENT_NOTICE}</p>
    {error && <p role="alert">{error}</p>}
    <div id="toss-methods" /><div id="toss-agreement" />
  </div>;
}
