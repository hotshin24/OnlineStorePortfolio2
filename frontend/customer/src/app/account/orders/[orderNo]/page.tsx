import type { Metadata } from "next";
import { OrderDetails } from "@/components/account/OrderDetails";

export const metadata: Metadata = { title: "Order Details" };

export default async function Page({ params }: { params: Promise<{ orderNo: string }> }) {
  const { orderNo } = await params;
  return <OrderDetails orderNo={decodeURIComponent(orderNo)} />;
}
