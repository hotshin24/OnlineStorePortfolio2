import type { Metadata } from "next";
import { notFound } from "next/navigation";
import { EditReview } from "@/components/review/ReviewForm";
import { REVIEWS_ENABLED } from "@/config/reviews";

export const metadata: Metadata = { title: "Edit Review" };

export default async function Page({ params }: { params: Promise<{ reviewId: string }> }) {
  const { reviewId } = await params;
  if (!REVIEWS_ENABLED || !/^\d+$/.test(reviewId)) notFound();
  return <EditReview reviewId={reviewId} />;
}
