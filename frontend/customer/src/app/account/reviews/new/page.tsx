import type { Metadata } from "next";
import { notFound } from "next/navigation";
import { NewReview } from "@/components/review/ReviewForm";
import { REVIEWS_ENABLED } from "@/config/reviews";

export const metadata: Metadata = { title: "Write a Review" };

// 상품평 쓰기 (R2, IM-1351 A): ?order=주문번호&item=주문 상품 번호
export default async function Page({ searchParams }: { searchParams: Promise<{ order?: string; item?: string }> }) {
  const { order, item } = await searchParams;
  if (!REVIEWS_ENABLED || typeof order !== "string" || typeof item !== "string") notFound();
  return <NewReview orderNo={order} orderItemNo={item} />;
}
