import type { Metadata } from "next";
import { headers } from "next/headers";
import Link from "next/link";
import { notFound } from "next/navigation";
import { Suspense } from "react";
import { EXHIBITIONS_ENABLED } from "@/config/display";
import { mediaSrc } from "@/config/site";
import { channelFromUserAgent, type SalesChannel } from "@/lib/channel";
import { getExhibition, getSectionProducts } from "@/lib/display";
import { period, type ExhibitionDetail } from "@/lib/displayTypes";
import { LIST_PAGE_SIZE, SORT_OPTIONS } from "@/lib/product";
import { DisplayImage } from "@/components/display/DisplayImage";
import { ListingSkeleton } from "@/components/listing/ListingSkeleton";
import { ProductGrid } from "@/components/listing/ProductGrid";
import { SortSelect } from "@/components/listing/SortSelect";
import { Breadcrumb } from "@/components/ui/Breadcrumb";
import listing from "@/app/category/[[...path]]/page.module.css";
import styles from "@/components/display/Display.module.css";

type Props = { params: Promise<{ exhibitionNo: string }>; searchParams: Promise<{ tab?: string | string[]; sort?: string | string[] }> };
const NO = /^EXH[0-9]{4}-[0-9]{4}$/;
const one = (v?: string | string[]) => (Array.isArray(v) ? v[0] : v);

async function find(params: Props["params"]): Promise<[SalesChannel, ExhibitionDetail | null]> {
  const { exhibitionNo } = await params;
  const channel = channelFromUserAgent((await headers()).get("user-agent"));
  return [channel, EXHIBITIONS_ENABLED && NO.test(exhibitionNo) ? await getExhibition(channel, exhibitionNo) : null];
}

export async function generateMetadata({ params }: Props): Promise<Metadata> {
  const e = await find(params).then((r) => r[1], () => undefined);
  if (!e) return e === null ? { title: "Page not found" } : {};
  const image = mediaSrc(e.pcImageUrl);
  return { title: e.name, description: e.summary ?? undefined, alternates: { canonical: `/exhibition/${e.exhibitionNo}` }, openGraph: { title: e.name, description: e.summary ?? undefined, images: image ? [image] : undefined } };
}

// 기획전 (E2, IM-1565 A). 없음·끝남·숨김·승인 전은 서버가 모두 404로 답하고 화면은 까닭을 가리지 않는다
export default function Page(props: Props) {
  return (
    <Suspense fallback={<ListingSkeleton />}>
      <View {...props} />
    </Suspense>
  );
}

async function View({ params, searchParams }: Props) {
  const [channel, e] = await find(params);
  if (!e) notFound();
  const sp = await searchParams;
  const section = e.sections.find((s) => String(s.sectionId) === one(sp.tab)) ?? e.sections[0];
  const sort = SORT_OPTIONS.find((o) => o.value === one(sp.sort))?.value ?? null;
  const products = section && (await getSectionProducts(channel, e.exhibitionNo, section.sectionId, sort, LIST_PAGE_SIZE));
  if (products === null) notFound(); // 두 번 읽는 사이에 끝났다
  const items = products?.items ?? [];
  const total = products?.totalCnt ?? items.length;
  const href = (tab: number, by: string | null) => {
    const q = new URLSearchParams({ ...(tab === e.sections[0].sectionId ? {} : { tab: String(tab) }), ...(by ? { sort: by } : {}) }).toString();
    return `/exhibition/${e.exhibitionNo}${q ? `?${q}` : ""}`;
  };

  return (
    <>
      {(e.pcImageUrl || e.mobileImageUrl) && (
        <div className={styles.hero}>
          <DisplayImage image={e} eager />
        </div>
      )}
      <div className={`container ${listing.page}`}>
        <Breadcrumb className={listing.breadcrumb} items={[{ label: "Home", href: "/" }, { label: "Exhibitions", href: "/exhibition" }, { label: e.name }]} />
        <header className={listing.head}>
          <h1 className={listing.title}>{e.name}</h1>
          {e.summary && <p className={styles.lead}>{e.summary}</p>}
          <p className={styles.sub}>{period(e)}</p>
          {e.benefitNotice && (
            <section className={styles.benefit} aria-labelledby="ex-benefit">
              <h2 id="ex-benefit">Benefits and conditions</h2>
              <p>{e.benefitNotice}</p>
            </section>
          )}
        </header>
        {!section || items.length === 0 ? (
          <div className={listing.empty}>
            <p>These items are no longer available.</p>
            <Link href="/exhibition">View all exhibitions</Link>
          </div>
        ) : (
          <>
            <div className={listing.toolbar}>
              {e.sections.length > 1 && (
                <nav className={`${listing.genderTabs} ${styles.tabs}`} aria-label="Sections">
                  {e.sections.map((s) => (
                    <Link key={s.sectionId} href={href(s.sectionId, sort)} aria-current={s === section ? "page" : undefined} scroll={false}>
                      {s.name}
                    </Link>
                  ))}
                </nav>
              )}
              <p className={listing.count} aria-live="polite">
                {total} {total === 1 ? "product" : "products"}
              </p>
              <SortSelect
                value={sort ?? "FEATURED"}
                options={[{ value: "FEATURED", label: "Featured" }, ...SORT_OPTIONS]}
                hrefs={{ FEATURED: href(section.sectionId, null), NEW: href(section.sectionId, "NEW"), PRICE_ASC: href(section.sectionId, "PRICE_ASC") }}
              />
            </div>
            {(section.pcImageUrl || section.mobileImageUrl) && (
              <div className={`${styles.hero} ${styles.sectionImage}`}>
                <DisplayImage image={section} alt={section.alt ?? ""} />
              </div>
            )}
            {section.description && <p className={listing.lead}>{section.description}</p>}
            <ProductGrid
              key={`${section.sectionId}|${sort ?? ""}`}
              heading={section.name}
              initialItems={items}
              initialCursor={products?.nextCursor ?? null}
              total={total}
              query={{ category: null, gender: null, sort }}
              exhibition={{ no: e.exhibitionNo, sectionId: section.sectionId }}
            />
          </>
        )}
      </div>
    </>
  );
}
