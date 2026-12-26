import type { Metadata } from "next";
import { notFound } from "next/navigation";
import { MyCoupons } from "@/components/coupon/MyCoupons";
import { COUPONS_ENABLED } from "@/config/coupons";

export const metadata: Metadata = { title: "My Coupons" };

// 고객 쿠폰함 (K1): 내 쿠폰과 코드 등록. 주문에 쓰는 것과 받을 수 있는 쿠폰 목록은 다음 (IM-1358 A, IM-1359 A)
export default function Page() {
  if (!COUPONS_ENABLED) notFound();
  return <MyCoupons />;
}
