import type { Metadata } from "next";
import { notFound } from "next/navigation";
import { ProductAlerts } from "@/components/alerts/ProductAlerts";
import { ALERTS_ENABLED } from "@/config/wishlist";

export const metadata: Metadata = { title: "Product Alerts" };

export default function Page() {
  if (!ALERTS_ENABLED) notFound();
  return <ProductAlerts />;
}
