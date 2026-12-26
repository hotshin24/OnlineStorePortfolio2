import type { Metadata } from "next";
import { notFound } from "next/navigation";
import { MyInquiries } from "@/components/inquiry/MyInquiries";
import { INQUIRY_ENABLED } from "@/config/inquiry";

export const metadata: Metadata = { title: "My Inquiries" };

// 내 문의 (S3). ?tab=products 내 상품 질문 (IM-1567 A)
export default async function Page({ searchParams }: { searchParams: Promise<{ tab?: string }> }) {
  if (!INQUIRY_ENABLED) notFound();
  return <MyInquiries tab={(await searchParams).tab === "products" ? "products" : "inquiries"} />;
}
