import type { Metadata } from "next";
import { notFound } from "next/navigation";
import { InquiryDetail } from "@/components/inquiry/InquiryDetail";
import { INQUIRY_ENABLED } from "@/config/inquiry";

export const metadata: Metadata = { title: "My Inquiries" };

// 문의 한 건 (S5). ?sent=1 방금 보냄
export default async function Page({ params, searchParams }: { params: Promise<{ inquiryNo: string }>; searchParams: Promise<{ sent?: string }> }) {
  if (!INQUIRY_ENABLED) notFound();
  const [{ inquiryNo }, { sent }] = await Promise.all([params, searchParams]);
  const no = decodeURIComponent(inquiryNo);
  return <InquiryDetail key={no} no={no} sent={sent === "1"} />;
}
