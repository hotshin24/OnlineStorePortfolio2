import type { Metadata } from "next";
import { Suspense } from "react";
import { OrderList } from "@/components/account/OrderList";

export const metadata: Metadata = { title: "Order and Returns" };

// 기간은 주소 ?months= (OrderList가 useSearchParams로 읽어 Suspense 안에 둔다)
export default function Page() {
  return (
    <Suspense fallback={null}>
      <OrderList />
    </Suspense>
  );
}
