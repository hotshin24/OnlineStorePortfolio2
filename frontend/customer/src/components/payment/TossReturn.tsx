"use client";

import Link from "next/link";
import { useEffect, useState } from "react";
import { useRouter, useSearchParams } from "next/navigation";
import { currentMember, useSession } from "@/components/layout/session";
import { failPayment, getPayment } from "@/lib/order";
import { completeHref, USER_CANCEL_CODE, isPaymentCanceled } from "@/lib/payment";
import { approveTossOnce, readTossAttempt, TEST_PAYMENT_NOTICE } from "@/lib/toss";
import { retryCheckoutHref } from "@/lib/tossWindow";
import form from "@/components/ui/Form.module.css";

export function TossReturn({ success }: { success: boolean }) {
  const params = useSearchParams();
  const router = useRouter();
  const session = useSession();
  const [message, setMessage] = useState("Waiting for server approval. Please do not pay again…");
  useEffect(() => {
    if (session.status !== "signedIn") return;
    let alive = true;
    async function finish() {
      const attempt = readTossAttempt();
      if (!attempt || attempt.owner !== currentMember()) { setMessage("This payment session could not be found. Check your orders before paying again."); return; }
      const isCurrent = () => attempt.owner === currentMember();
      const orderId = params.get("orderId");
      if (orderId && orderId !== attempt.paymentNo) { setMessage("The payment reference doesn't match. Check your orders."); return; }
      try {
        if (!success) {
          const code = params.get("code") ?? "PAYMENT_FAILED";
          if (!orderId && !isPaymentCanceled(code)) { setMessage("The payment reference is missing. Check your orders."); return; }
          await failPayment(attempt.paymentNo, isPaymentCanceled(code) ? USER_CANCEL_CODE : code, isPaymentCanceled(code) ? "Customer canceled test payment" : "Test payment authentication failed");
        } else {
          const amount = Number(params.get("amount"));
          const paymentKey = params.get("paymentKey");
          if (orderId !== attempt.paymentNo || !paymentKey || !params.get("amount") || amount !== attempt.amount || !Number.isSafeInteger(amount)) {
            setMessage("The payment details don't match. Check your orders."); return;
          }
          await approveTossOnce(attempt, paymentKey, isCurrent);
        }
      } catch {
        // Uncertain results continue with server reads on the existing completion page.
      }
      if (!alive || !isCurrent()) return;
      if (!success) {
        // Only allow retry after the server confirms a terminal failed attempt.
        const view = await getPayment(attempt.paymentNo).catch(() => null);
        if (!alive || !isCurrent()) return;
        if (view?.paymentStatusCd === "FAILED" || view?.paymentStatusCd === "EXPIRED") {
          router.replace(retryCheckoutHref(attempt.orderNo, isPaymentCanceled(params.get("code")))); return;
        }
      }
      router.replace(completeHref(attempt.orderNo, attempt.paymentNo));
    }
    void finish();
    return () => { alive = false; };
  }, [session.status, params, router, success]);
  return <section aria-label="Test payment result"><h1>Test payment</h1><p>{TEST_PAYMENT_NOTICE}</p><p className={form.notice} role="status">{session.status === "signedOut" ? "Please sign in to check your payment in My Orders." : message}</p><Link href="/account/orders">View my orders</Link></section>;
}
