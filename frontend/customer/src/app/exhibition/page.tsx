import type { Metadata } from "next";
import { headers } from "next/headers";
import Link from "next/link";
import { notFound } from "next/navigation";
import { Suspense } from "react";
import { EXHIBITIONS_ENABLED } from "@/config/display";
import { channelFromUserAgent } from "@/lib/channel";
import { getExhibitions } from "@/lib/display";
import { DisplayList } from "@/components/display/DisplayList";
import { Breadcrumb } from "@/components/ui/Breadcrumb";
import { Loading } from "@/components/ui/Loading";
import listing from "@/app/category/[[...path]]/page.module.css";

export const metadata: Metadata = { title: "Exhibitions", alternates: { canonical: "/exhibition" } };

// 기획전 목록 (E1, IM-1564 A)
export default function Page() {
  if (!EXHIBITIONS_ENABLED) notFound();
  return (
    <div className={`container ${listing.page}`}>
      <Breadcrumb className={listing.breadcrumb} items={[{ label: "Home", href: "/" }, { label: "Exhibitions" }]} />
      <header className={listing.head}>
        <h1 className={listing.title}>Exhibitions</h1>
      </header>
      <Suspense fallback={<Loading />}>
        <List />
      </Suspense>
    </div>
  );
}

async function List() {
  const first = await getExhibitions(channelFromUserAgent((await headers()).get("user-agent")));
  if (first.items.length > 0) return <DisplayList kind="exhibition" first={first} />;
  return (
    <div className={listing.empty}>
      <p>There are no exhibitions right now.</p>
      <Link href="/category?sort=NEW">Shop new in</Link>
    </div>
  );
}
