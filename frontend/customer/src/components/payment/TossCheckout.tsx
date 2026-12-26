"use client";

import { useEffect, useRef, useState, type ReactNode } from "react";
import { useRouter } from "next/navigation";
import { paymentPg } from "@/lib/toss";
import { completeHref } from "@/lib/payment";
import type { CheckoutPaymentMode, CheckoutPaymentTarget, TossWidgetSlotProps } from "../checkout/PaymentMethodSection";
import { TossWidget, type TossWidgetHandle } from "./TossWidget";

type PaymentProps = { paymentMode: CheckoutPaymentMode; tossWidget(props: TossWidgetSlotProps): ReactNode; onTossPay(target: CheckoutPaymentTarget): Promise<void> };
export function TossCheckout({ render }: { render(props: PaymentProps): ReactNode }) {
  const router = useRouter();
  const widget = useRef<TossWidgetHandle>(null);
  const [pg, setPg] = useState<CheckoutPaymentMode | null>(null);
  const [failed, setFailed] = useState(false);
  useEffect(() => {
    let alive = true;
    void paymentPg().then((mode) => { if (alive) setPg(mode); }).catch(() => { if (alive) setFailed(true); });
    return () => { alive = false; };
  }, []);
  return render({
    paymentMode: pg ?? "TOSS_TEST",
    tossWidget: (props) => pg === "TOSS_TEST"
      ? <TossWidget {...props} ref={widget} onUnresolved={(orderNo, paymentNo) => router.push(completeHref(orderNo, paymentNo))} />
      : <p role={failed ? "alert" : "status"}>{failed ? "Payment configuration is unavailable. Reload to try again." : "Loading payment configuration…"}</p>,
    onTossPay: async (target) => {
      if (!widget.current || pg !== "TOSS_TEST") throw new Error("Payment widget unavailable");
      await widget.current.pay(target);
    },
  });
}
