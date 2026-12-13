import type { Metadata } from "next";
import { Suspense } from "react";
import { OrderComplete } from "@/components/checkout/OrderComplete";

// 고객 07 주문 완료 (시안 checkoutCompleted.html, 구현 IM-493 A). ?order=는 브라우저가 읽으므로 Suspense 안.
export const metadata: Metadata = { title: "Order placed" };

export default function Page() {
  return (
    <Suspense fallback={null}>
      <OrderComplete />
    </Suspense>
  );
}
