import type { Metadata } from "next";
import { notFound } from "next/navigation";
import { headers } from "next/headers";
import { Suspense } from "react";
import { getPairings, getProductExhibitions, getProductStories } from "@/lib/display";
import { RECENT_ENABLED } from "@/config/recent";
import { Pairings } from "@/components/detail/Pairings";
import { RecentRail } from "@/components/product/RecentlyViewed";
import { DISPLAY_MENU_ENABLED, EXHIBITIONS_ENABLED, PAIRINGS_ENABLED } from "@/config/display";
import { STORIES_ENABLED } from "@/config/stories";
import { ProductStories } from "@/components/display/ProductStories";
import { getCategories, getProductDetail, getProducts } from "@/lib/catalog";
import { categoryHref, categoryTrail } from "@/lib/category";
import { channelFromUserAgent } from "@/lib/channel";
import { productJsonLd } from "@/lib/productJsonLd";
import type { Gender, ProductDetailData } from "@/lib/product";
import { mediaSrc } from "@/config/site";
import { INQUIRY_ENABLED } from "@/config/inquiry";
import { REVIEWS_ENABLED } from "@/config/reviews";
import { ProductView } from "@/components/detail/ProductView";
import { ProductReviews } from "@/components/review/ProductReviews";
import { ProductQuestions } from "@/components/inquiry/ProductQuestions";
import { ProductCard } from "@/components/product/ProductCard";
import { Breadcrumb } from "@/components/ui/Breadcrumb";
import { DetailSkeleton } from "@/components/detail/DetailSkeleton";
import styles from "./page.module.css";

// 고객 04 상품 상세 (시안 detailPageContainer, 화면 상품상세_화면.pdf ①~⑭, 구현 IM-411~IM-418).
// 주소 /products/{품번}?color={컬러 코드}: 처음 고를 컬러 (IM-414 A). 경로·머리글을 읽으므로 Suspense 안에서 그린다.

type Props = {
  params: Promise<{ styleNo: string }>;
  searchParams: Promise<{ [key: string]: string | string[] | undefined }>;
};

/**
 * 검색·공유용 메타 정보 (백엔드 IM-858, 화면 IM-892 B): 제목·설명은 상세 API의 metaTitle·metaDescription(비었으면 서버가 상품명·요약 설명),
 * Open Graph에 대표 사진(썸네일 → 메인 → 첫 사진). 사진 주소는 레이아웃의 metadataBase로 절대 주소가 된다.
 * 백엔드가 꺼져 있으면 레이아웃 기본 제목을 쓴다.
 */
export async function generateMetadata({ params }: Props): Promise<Metadata> {
  const { styleNo } = await params;
  const channel = channelFromUserAgent((await headers()).get("user-agent"));
  let p: (ProductDetailData & { metaTitle?: string; metaDescription?: string }) | null;
  try {
    p = await getProductDetail(channel, decodeURIComponent(styleNo));
  } catch {
    return {};
  }
  if (!p) return { title: "Page not found" };
  const title = p.metaTitle ?? p.styleNm ?? styleNo;
  const description = p.metaDescription ?? p.summaryDesc;
  const images = (p.media ?? []).filter((m) => m.mediaKindCd !== "VIDEO" && m.mediaUrl);
  const cover = images.find((m) => m.mediaTypeCd === "THUMBNAIL") ?? images.find((m) => m.mediaTypeCd === "MAIN") ?? images[0];
  return {
    title,
    description,
    alternates: { canonical: `/products/${p.styleNo ?? styleNo}` },
    openGraph: {
      type: "website",
      siteName: "MONOWAVE",
      title,
      description,
      url: `/products/${p.styleNo ?? styleNo}`,
      images: cover ? [{ url: mediaSrc(cover.mediaUrl)!, alt: cover.alternativeTextCn ?? title }] : undefined,
    },
  };
}

export default function ProductPage(props: Props) {
  return (
    <Suspense
      fallback={<DetailSkeleton />}
    >
      <Detail {...props} />
    </Suspense>
  );
}

async function Detail({ params, searchParams }: Props) {
  const { styleNo } = await params;
  const sp = await searchParams;
  const color = Array.isArray(sp.color) ? sp.color[0] : sp.color;
  const channel = channelFromUserAgent((await headers()).get("user-agent"));

  const product = await getProductDetail(channel, decodeURIComponent(styleNo));
  if (!product) notFound();
  const [exhibitions, stories, pairings] = await Promise.all([EXHIBITIONS_ENABLED ? getProductExhibitions(channel, product.styleNo!) : [], STORIES_ENABLED ? getProductStories(channel, product.styleNo!) : [], PAIRINGS_ENABLED ? getPairings(channel, product.styleNo!) : []]);
  // 경로 표시는 카테고리 트리의 영문 이름 (상세 API의 분류 이름은 한글)
  const trail = categoryTrail(
    await getCategories(channel),
    // 전시 메뉴를 켰으면 그 상품이 든 메뉴 가운데 서버가 고른 하나. 관리 분류는 고객에게 보이지 않는다
    (DISPLAY_MENU_ENABLED ? (product as { menuPathKey?: string | null }).menuPathKey : product.categoryPathKeyVal) ?? "",
  );

  return (
    <>
      {/* 검색 로봇·외부 AI용 구조화 데이터. 서버가 그린 HTML에 들어 있어 스크립트를 돌리지 않는 로봇도 읽는다. "<"는 태그로 읽히지 않게 바꾼다 */}
      <script type="application/ld+json" dangerouslySetInnerHTML={{ __html: JSON.stringify(productJsonLd(product)).replace(/</g, "\\u003c") }} />
      <div className={`container ${styles.page}`}>
        <Breadcrumb
          className={styles.breadcrumb}
          items={[
            { label: "Home", href: "/" },
            ...trail.map((n) => ({ label: n.name ?? "", href: categoryHref(n.pathKey!) })),
            { label: product.styleNm ?? "" },
          ]}
        />

        <ProductView product={product} initialColorCd={color ?? null} exhibition={exhibitions[0]} />
        <ProductStories stories={stories} />
        {REVIEWS_ENABLED && <ProductReviews key={product.styleNo} styleNo={product.styleNo!} colors={product.colors ?? []} />}
        {INQUIRY_ENABLED && <ProductQuestions key={`q-${product.styleNo}`} styleNo={product.styleNo!} colors={product.colors ?? []} />}
      </div>

      {pairings.length > 0 && <Pairings pairings={pairings} colors={(product.colors ?? []).map(({ styleColorId, colorCd, colorDisplayNm }) => ({ styleColorId, colorCd, colorDisplayNm }))} first={color ?? null} />}
      {/* 추천 줄은 화면 폭 전체 베이지 띠 (시안 .detailPageContainer > div:nth-of-type(4) background --be02) */}
      <Suspense fallback={null}>
        <Related
          channel={channel}
          styleNo={product.styleNo!}
          category={(DISPLAY_MENU_ENABLED ? product.categoryPathKeyVal?.split("/")[0] : trail[0]?.pathKey) ?? null}
          gender={
            product.targetGenderCd === "MALE" ||
            product.targetGenderCd === "FEMALE"
              ? product.targetGenderCd
              : undefined
          }
        />
      </Suspense>
      {RECENT_ENABLED && <RecentRail key={product.styleNo} styleNo={product.styleNo!} colorCd={color ?? null} />}
    </>
  );
}

/** You may also like: 같은 대분류·같은 성별(공용 상품이면 성별 조건 없음) 신상품 8개, 지금 상품 제외 (IM-416 A, 2차에 연관 상품으로 바꿀 자리) */
async function Related(props: {
  channel: "PC" | "MOBILE_WEB";
  styleNo: string;
  category: string | null;
  gender?: Gender;
}) {
  const { channel, styleNo, category, gender } = props;
  if (!category) return null;
  const items = (
    await getProducts(channel, { category, gender, sort: "NEW", size: 9 })
  )
    .filter((p) => p.styleNo !== styleNo)
    .slice(0, 8);
  if (items.length === 0) return null;
  return (
    <section className={styles.related} aria-labelledby="related-title">
      <div className="container">
        <h2 id="related-title" className={styles.relatedTitle}>
          You may also like
        </h2>
        {/* 슬라이드가 아니라 격자 (화살표·페이저 없음), 사이즈 목록은 아래로 열림 — 가로 스크롤 상자는 아래로 연 목록을 잘라서 메인 줄만 위로 연다 (IM-416 A [보완]) */}
        <ul className={styles.relatedGrid} aria-label="You may also like">
          {items.map((p) => (
            <li key={p.styleId}>
              <ProductCard product={p} sizeOpen="down" from={{ source: "RECOMMENDATION" }} />
            </li>
          ))}
        </ul>
      </div>
    </section>
  );
}
