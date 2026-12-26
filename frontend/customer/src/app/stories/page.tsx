import type { Metadata } from "next";
import { headers } from "next/headers";
import Link from "next/link";
import { notFound } from "next/navigation";
import { Suspense } from "react";
import { STORIES_ENABLED, STORY_TYPE } from "@/config/stories";
import { channelFromUserAgent } from "@/lib/channel";
import { getStories } from "@/lib/display";
import { DisplayList } from "@/components/display/DisplayList";
import { Breadcrumb } from "@/components/ui/Breadcrumb";
import { Loading } from "@/components/ui/Loading";
import listing from "@/app/category/[[...path]]/page.module.css";
import styles from "@/components/display/Display.module.css";

export const metadata: Metadata = { title: "Stories", alternates: { canonical: "/stories" } };

type Props = { searchParams: Promise<{ type?: string | string[] }> };

// 이야기 목록 (S1, IM-1568 A)
export default function Page(props: Props) {
  if (!STORIES_ENABLED) notFound();
  return (
    <div className={`container ${listing.page}`}>
      <Breadcrumb className={listing.breadcrumb} items={[{ label: "Home", href: "/" }, { label: "Stories" }]} />
      <header className={listing.head}>
        <h1 className={listing.title}>Stories</h1>
      </header>
      <Suspense fallback={<Loading />}>
        <List {...props} />
      </Suspense>
    </div>
  );
}

async function List({ searchParams }: Props) {
  const asked = (await searchParams).type;
  const type = typeof asked === "string" && asked in STORY_TYPE ? asked : null;
  const first = await getStories(channelFromUserAgent((await headers()).get("user-agent")), type);
  const types = Object.keys(STORY_TYPE).filter((t) => first.types.includes(t)); // 글이 없는 종류는 탭도 없다
  return (
    <>
      {types.length > 1 && (
        <nav className={`${listing.genderTabs} ${styles.tabs} ${styles.storyTabs}`} aria-label="Story types">
          {[null, ...types].map((t) => (
            <Link key={t ?? "ALL"} href={t ? `/stories?type=${t}` : "/stories"} aria-current={t === type ? "page" : undefined} scroll={false}>
              {t ? STORY_TYPE[t].many : "All"}
            </Link>
          ))}
        </nav>
      )}
      {first.items.length > 0 ? (
        <DisplayList key={type ?? "ALL"} kind="story" first={first} type={type} />
      ) : (
        <div className={listing.empty}>
          <p>There are no stories yet.</p>
          <Link href="/category?sort=NEW">Shop new in</Link>
        </div>
      )}
    </>
  );
}
