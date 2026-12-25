import type { Metadata } from "next";
import { notFound } from "next/navigation";
import { Wishlist } from "@/components/wishlist/Wishlist";
import { WISHLIST_ENABLED } from "@/config/wishlist";

export const metadata: Metadata = { title: "Wishlist" };

export default function Page() {
  if (!WISHLIST_ENABLED) notFound();
  return <Wishlist />;
}
