import type { Metadata } from "next";
import { headers } from "next/headers";
import Link from "next/link";
import { notFound } from "next/navigation";
import { Suspense } from "react";
import { mediaSrc } from "@/config/site";
import { STORIES_ENABLED, STORY_TYPE } from "@/config/stories";
import { channelFromUserAgent } from "@/lib/channel";
import { day } from "@/lib/day";
import { getStory } from "@/lib/display";
import { formatPrice } from "@/lib/format";
import { productHref } from "@/lib/product";
import type { StoryBlock, StoryDetail, StoryProduct } from "@/lib/displayTypes";
import { StoryFresh } from "@/components/display/StoryFresh";
import { ProductCard } from "@/components/product/ProductCard";
import { Breadcrumb } from "@/components/ui/Breadcrumb";
import { Loading } from "@/components/ui/Loading";
import { ShopImage } from "@/components/ui/ShopImage";
import listing from "@/app/category/[[...path]]/page.module.css";
import detail from "@/app/products/[styleNo]/page.module.css";
import styles from "@/components/display/Display.module.css";

type Props = { params: Promise<{ contentNo: string }> };
const NO = /^CNT[0-9]{4}-[0-9]{4}$/;

async function find(params: Props["params"]): Promise<StoryDetail | null> {
  const { contentNo } = await params;
  const channel = channelFromUserAgent((await headers()).get("user-agent"));
  return STORIES_ENABLED && NO.test(contentNo) ? getStory(channel, contentNo) : null;
}

export async function generateMetadata({ params }: Props): Promise<Metadata> {
  const s = await find(params).catch(() => undefined);
  if (!s) return s === null ? { title: "Page not found" } : {};
  const image = mediaSrc(s.imageUrl);
  return { title: s.title, description: s.summary ?? undefined, alternates: { canonical: `/stories/${s.contentNo}` }, openGraph: { title: s.title, description: s.summary ?? undefined, images: image ? [image] : undefined } };
}

// 이야기 한 건 (S2, IM-1569 A). 승인 전, 예약 시각 전, 끝남, 숨김은 서버가 모두 404로 답하고 화면은 까닭을 가리지 않는다
export default function Page(props: Props) {
  return (
    <Suspense fallback={<div className={`container ${listing.page}`}><Loading /></div>}>
      <View {...props} />
    </Suspense>
  );
}

async function View({ params }: Props) {
  const s = await find(params);
  if (!s) notFound();
  const look = s.type === "LOOK" ? styles.look : s.type === "LOOKBOOK" ? styles.lookbook : styles.magazine;
  return (
    <article className={`container ${listing.page}`} aria-labelledby="story-title">
      <StoryFresh />
      <Breadcrumb className={listing.breadcrumb} items={[{ label: "Home", href: "/" }, { label: "Stories", href: "/stories" }, { label: s.title }]} />
      <header className={listing.head}>
        <p className={styles.sub}>
          {STORY_TYPE[s.type]?.one ?? "Story"} · <time dateTime={s.postedAt.slice(0, 10)}>{day(s.postedAt)}</time>
        </p>
        {/* 대가를 받은 글: 제목보다 먼저, 본문과 같은 크기. 접거나 흐리게 하지 않는다 */}
        {s.disclosure && <p className={styles.disclosure}>{s.disclosure}</p>}
        <h1 id="story-title" className={listing.title}>
          {s.title}
        </h1>
        {s.summary && <p className={styles.lead}>{s.summary}</p>}
      </header>
      <div className={look}>
        <div className={styles.blocks}>
          {s.blocks.map((b, i) => (
            <Block key={i} b={b} products={s.products} first={i === 0} />
          ))}
        </div>
        {s.products.length > 0 && (
          <section className={styles.shop} aria-labelledby="shop-title">
            <h2 id="shop-title" className={detail.relatedTitle}>
              Shop this story
            </h2>
            <ul className={detail.relatedGrid}>
              {s.products.map((p) => (
                <li key={`${p.styleId}-${p.featuredStyleColorId ?? ""}`}>
                  <ProductCard product={p} firstColorId={p.featuredStyleColorId} from={{ source: "RECOMMENDATION" }} />
                  {p.wornSize && <p className={`${styles.sub} ${styles.worn}`}>Model wears {p.wornSize}</p>}
                </li>
              ))}
            </ul>
          </section>
        )}
      </div>
    </article>
  );
}

/** 모르는 종류의 블록은 건너뛴다. 글은 태그와 주소까지 글자 그대로 */
function Block({ b, products, first }: { b: StoryBlock; products: StoryProduct[]; first: boolean }) {
  switch (b.kind) {
    case "TEXT":
      return <p className={styles.words}>{b.text}</p>;
    case "HEADING":
      return <h2 className={`${styles.name} ${styles.words}`}>{b.text}</h2>;
    case "IMAGE":
      return <ShopImage image={b.images[0]} products={products} eager={first} />;
    case "PAIR":
      return (
        <div className={styles.pair}>
          {b.images.map((x, i) => (
            <ShopImage key={i} image={x} products={products} eager={first} />
          ))}
        </div>
      );
    case "PRODUCTS": {
      // 글 사이에 넣은 상품은 이름과 가격만 짧게. 담는 카드는 맨 아래 목록에 모두 있다
      const rows = b.styleColorIds.flatMap((id) => products.filter((p) => p.featuredStyleColorId === id).map((p) => ({ p, c: p.colors?.find((x) => x.styleColorId === id) })));
      return rows.length === 0 ? null : (
        <ul className={styles.inlineItems} aria-label="Items in this part">
          {rows.map(({ p, c }) => (
            <li key={p.featuredStyleColorId}>
              <Link href={productHref(p.styleNo!, c?.colorCd ?? undefined)}>
                {[p.styleNm, c?.colorDisplayNm].filter(Boolean).join(", ")}
              </Link>{" "}
              {formatPrice(c?.salePriceAmt ?? p.salePriceAmt)}
              {p.soldOut && " · Sold out"}
            </li>
          ))}
        </ul>
      );
    }
    default:
      return null;
  }
}
