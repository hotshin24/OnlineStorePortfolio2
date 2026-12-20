import type { Metadata } from "next";
import { ReturnRequest } from "@/components/account/ReturnRequest";

export const metadata: Metadata = { title: "Request a Return" };

export default async function Page({ params }: { params: Promise<{ orderNo: string }> }) {
  const { orderNo } = await params;
  return <ReturnRequest orderNo={decodeURIComponent(orderNo)} />;
}
