"use client";

import { useEffect, useRef, useState, type ReactNode } from "react";
import { useRouter } from "next/navigation";
import form from "@/components/ui/Form.module.css";
import { paymentConfig, type PaymentConfig } from "@/lib/toss";
import { completeHref } from "@/lib/payment";
import type { CheckoutPaymentMode, CheckoutPaymentTarget, TossWidgetSlotProps } from "../checkout/PaymentMethodSection";
import { TossWidget, type TossWidgetHandle } from "./TossWidget";
import { TossWindow } from "./TossWindow";

type PaymentProps = { paymentMode: CheckoutPaymentMode; paymentUsesWidget: boolean; tossWidget(props: TossWidgetSlotProps): ReactNode; onTossPay(target: CheckoutPaymentTarget): Promise<void> };
export function TossCheckout({ render }: { render(props: PaymentProps): ReactNode }) {
  const router = useRouter();
  const widget = useRef<TossWidgetHandle>(null);
  const [config, setConfig] = useState<PaymentConfig | null>(null);
  const [reload, setReload] = useState(0);
  const [failed, setFailed] = useState(false);
  useEffect(() => {
    let alive = true;
    void paymentConfig().then((value) => { if (alive) setConfig(value); }).catch(() => { if (alive) setFailed(true); });
    return () => { alive = false; };
  }, [reload]);
  const usesWidget = config?.pg === "TOSS_TEST" && config.clientKey.startsWith("test_gck_");
  const unresolved = (orderNo: string, paymentNo: string) => router.push(completeHref(orderNo, paymentNo));
  // render에는 지연 실행할 이벤트와 슬롯만 전달하며 ref.current는 결제 클릭에서 읽는다.
  // eslint-disable-next-line react-hooks/refs
  return render({
    paymentMode: config?.pg ?? "TOSS_TEST", paymentUsesWidget: usesWidget,
    tossWidget: (props) => config?.pg === "TOSS_TEST"
      ? usesWidget ? <TossWidget {...props} clientKey={config.clientKey} ref={widget} onUnresolved={unresolved} />
        : <TossWindow {...props} clientKey={config.clientKey} ref={widget} onUnresolved={unresolved} />
      : <div className={failed ? form.alert : undefined} role={failed ? "alert" : "status"}>{failed ? <>Payment configuration is unavailable. <button type="button" onClick={() => { setFailed(false); setReload((n) => n + 1); }}>Reload</button></> : "Loading payment configuration…"}</div>,
    onTossPay: async (target) => {
      if (!widget.current || config?.pg !== "TOSS_TEST") throw new Error("Test payment unavailable");
      await widget.current.pay(target);
    },
  });
}
