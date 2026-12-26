import type { ReactNode } from "react";

export type CheckoutPaymentMode = "FAKE" | "TOSS_TEST";
export type TossWidgetSlotProps = { amount: number | null; onReady: (amount: number | null) => void };
export type CheckoutPaymentTarget = { orderNo: string; amount: number; orderName: string };

/** C38-014 owns the inline widget; this boundary never renders both selectors. */
export function PaymentMethodSection({ mode, tossWidget, children }: { mode: CheckoutPaymentMode; tossWidget?: ReactNode; children: ReactNode }) {
  if (mode === "TOSS_TEST") return <>
    <p role="status">TEST PAYMENT · No real money will be charged</p>
    {tossWidget ?? <p role="alert">Test payment is unavailable. Please try again later.</p>}
  </>;
  return <>{children}</>;
}
