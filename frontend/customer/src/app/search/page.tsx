import type { Metadata } from "next";
import { notFound } from "next/navigation";
import { Suspense } from "react";
import { SEARCH_ENABLED } from "@/config/search";
import { ListingSkeleton } from "@/components/listing/ListingSkeleton";
import { SearchResults } from "@/components/search/SearchResults";

export const metadata: Metadata = { title: "Search" };

export default function Page() {
  if (!SEARCH_ENABLED) notFound();
  return (
    <Suspense fallback={<ListingSkeleton />}>
      <SearchResults />
    </Suspense>
  );
}
