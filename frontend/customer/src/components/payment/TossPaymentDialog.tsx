"use client";

import { useEffect, useRef, useState } from "react";
import { ConfirmDialog } from "@/components/ui/ConfirmDialog";
import { currentMember, memberEpoch } from "@/components/layout/session";
import { formatPrice } from "@/lib/format";
import { failPayment, startPayment } from "@/lib/order";
import { startKeyFor, type StartKey, USER_CANCEL_CODE } from "@/lib/payment";
import { loadToss, saveTossAttempt, TEST_PAYMENT_NOTICE, tossMethod, type MethodWidget, type TossWidgets } from "@/lib/toss";

export type TossTarget = { orderNo: string; amount: number; orderName: string };
type Props = { target: TossTarget; onClose(): void; onUnresolved(orderNo: string, paymentNo: string): void };

export function TossPaymentDialog({ target, onClose, onUnresolved }: Props) {
  const [ready, setReady] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const sdk = useRef<TossWidgets | null>(null);
  const methods = useRef<MethodWidget | null>(null);
  const key = useRef<StartKey>(null);
  const lock = useRef(false);
  const epoch = useRef(memberEpoch());

  useEffect(() => {
    let alive = true;
    let disposeMethods: MethodWidget | undefined;
    let disposeAgreement: { destroy(): Promise<void> } | undefined;
    async function setup() {
      const clientKey = process.env.NEXT_PUBLIC_TOSS_CLIENT_KEY ?? "";
      if (!clientKey.startsWith("test_gck_") || clientKey.toLowerCase().includes("live")) throw new Error("Test key required");
      await loadToss();
      if (!alive) return;
      const widgets = window.TossPayments!(clientKey).widgets({ customerKey: crypto.randomUUID() });
      sdk.current = widgets;
      await widgets.setAmount({ currency: "KRW", value: target.amount });
      if (!alive) return;
      disposeMethods = await widgets.renderPaymentMethods({ selector: "#toss-methods" });
      if (!alive) { await disposeMethods.destroy(); return; }
      methods.current = disposeMethods;
      disposeAgreement = await widgets.renderAgreement({ selector: "#toss-agreement" });
      if (!alive) { await disposeAgreement.destroy(); return; }
      setReady(true);
    }
    void setup().catch(() => { if (alive) setError("Test payment is unavailable. Check the test configuration or try again later."); });
    return () => { alive = false; methods.current = null; sdk.current = null; void disposeMethods?.destroy().catch(() => {}); void disposeAgreement?.destroy().catch(() => {}); };
  }, [target.amount]);

  async function pay() {
    if (!ready || lock.current || !methods.current || !sdk.current) return;
    if (memberEpoch() !== epoch.current || !currentMember()) return setError("Please sign in again before paying.");
    lock.current = true; setBusy(true); setError(null);
    let paymentNo: string | undefined;
    try {
      const selected = tossMethod(methods.current.getSelectedPaymentMethod());
      if (!selected) { setError("Choose a card or a supported test wallet. Virtual accounts, Kakao Pay and PAYCO are unavailable."); return; }
      // Storage must work before creating a payment: canceled redirects may omit orderId.
      sessionStorage.setItem("monowave.toss.storage-check", "1");
      sessionStorage.removeItem("monowave.toss.storage-check");
      key.current = startKeyFor(key.current, target.orderNo, selected.code);
      const p = await startPayment(key.current.key, target.orderNo, selected.paymentMethodCd, selected.easyPayProviderCd, target.amount);
      paymentNo = p.paymentNo;
      if (!paymentNo || !Number.isSafeInteger(p.requestAmt) || p.requestAmt !== target.amount) throw new Error("Amount changed");
      if (memberEpoch() !== epoch.current) throw new Error("Account changed");
      saveTossAttempt({ paymentNo, orderNo: target.orderNo, amount: p.requestAmt!, owner: currentMember()!, at: Date.now() });
      await sdk.current.setAmount({ currency: "KRW", value: p.requestAmt! });
      await sdk.current.requestPayment({ orderId: paymentNo, orderName: target.orderName.slice(0, 100), successUrl: `${location.origin}/checkout/toss/success`, failUrl: `${location.origin}/checkout/toss/fail`, windowTarget: "self" });
    } catch (e) {
      if (memberEpoch() !== epoch.current) { onClose(); return; }
      if (paymentNo && (e as { code?: string }).code === USER_CANCEL_CODE) {
        await failPayment(paymentNo, USER_CANCEL_CODE, "Customer canceled test payment").catch(() => null);
        onClose();
      } else if (paymentNo) onUnresolved(target.orderNo, paymentNo);
      else setError("We couldn't start the payment. Please check your order and try again.");
    } finally { lock.current = false; setBusy(false); }
  }

  return <ConfirmDialog open title="Test payment" confirmLabel={`Pay ${formatPrice(target.amount)}`} confirmDisabled={!ready} busy={busy} error={error} onConfirm={() => void pay()} onClose={onClose}>
    <p role="status">{TEST_PAYMENT_NOTICE}</p>
    <p>Order {target.orderNo} · {formatPrice(target.amount)}</p>
    <p>Choose your payment method below. Kakao Pay, PAYCO and virtual accounts are unavailable in this test.</p>
    <div id="toss-methods" /><div id="toss-agreement" />
  </ConfirmDialog>;
}
