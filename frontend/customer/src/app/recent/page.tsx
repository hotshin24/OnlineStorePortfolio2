import type { Metadata } from "next";
import { notFound } from "next/navigation";
import { RECENT_ENABLED } from "@/config/recent";
import { RecentPage } from "@/components/product/RecentlyViewed";
import { Breadcrumb } from "@/components/ui/Breadcrumb";
import listing from "@/app/category/[[...path]]/page.module.css";

export const metadata: Metadata = { title: "Recently Viewed", robots: { index: false } };

// 최근 본 상품 모두 (IM-1577 B)
export default function Page() {
  if (!RECENT_ENABLED) notFound();
  return (
    <div className={`container ${listing.page}`}>
      <Breadcrumb className={listing.breadcrumb} items={[{ label: "Home", href: "/" }, { label: "Recently Viewed" }]} />
      <RecentPage />
    </div>
  );
}
