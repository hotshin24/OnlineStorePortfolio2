import type { Metadata } from "next";
import { notFound } from "next/navigation";
import { NewInquiry } from "@/components/inquiry/NewInquiry";
import { INQUIRY_ENABLED } from "@/config/inquiry";

export const metadata: Metadata = { title: "Ask a Question" };

// 문의 쓰기 (S4). 다른 화면이 유형·주문·상품을 채워 보낼 수 있고, from은 끝난 문의의 번호
export default async function Page({ searchParams }: { searchParams: Promise<Record<string, string | string[] | undefined>> }) {
  if (!INQUIRY_ENABLED) notFound();
  const sp = await searchParams;
  const one = (k: string) => (typeof sp[k] === "string" ? sp[k] : undefined);
  return <NewInquiry start={{ type: one("type"), orderNo: one("orderNo"), styleNo: one("styleNo"), from: one("from") }} />;
}
