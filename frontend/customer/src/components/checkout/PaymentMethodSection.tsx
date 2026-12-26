import type { ReactNode } from "react";
import type { PayMethod } from "@/lib/payment";

export type CheckoutPaymentMode = "FAKE" | "TOSS_TEST";
export type TossWidgetSlotProps = { amount: number | null; onReady: (amount: number | null) => void };
export type CheckoutPaymentTarget = { orderNo: string; amount: number; orderName: string; method: PayMethod };

/** API keys use our cards; widget keys retain the SDK selector. */
export function PaymentMethodSection({ mode, widgetOnly = false, tossWidget, children }: { mode: CheckoutPaymentMode; widgetOnly?: boolean; tossWidget?: ReactNode; children: ReactNode }) {
  if (mode === "TOSS_TEST") return <>
    {!widgetOnly && children}
    {tossWidget ?? <p role="alert">Test payment is unavailable. Please try again later.</p>}
  </>;
  return <>{children}</>;
}
