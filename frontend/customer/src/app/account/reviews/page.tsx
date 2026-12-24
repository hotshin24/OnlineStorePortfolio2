import type { Metadata } from "next";
import { notFound } from "next/navigation";
import { MyReviews } from "@/components/review/MyReviews";
import { REVIEWS_ENABLED } from "@/config/reviews";

export const metadata: Metadata = { title: "My Reviews" };

// 내 상품평 (R3, IM-1352 A). ?tab=reviewed 쓴 것, ?saved= 쓰기·고치기 화면이 남긴 결과
export default async function Page({ searchParams }: { searchParams: Promise<{ tab?: string; saved?: string }> }) {
  if (!REVIEWS_ENABLED) notFound();
  const { tab, saved } = await searchParams;
  return <MyReviews tab={tab === "reviewed" ? "reviewed" : "todo"} saved={typeof saved === "string" ? saved : null} />;
}
