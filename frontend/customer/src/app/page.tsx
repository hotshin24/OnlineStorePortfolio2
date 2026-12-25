import Image from "next/image";
import type { Metadata } from "next";
import { headers } from "next/headers";
import Link from "next/link";
import { Fragment, Suspense } from "react";
import { hero, sections } from "@/config/home";
import { mediaSrc } from "@/config/site";
import { channelFromUserAgent } from "@/lib/channel";
import { getHome } from "@/lib/display";
import { HOME_DISPLAY_ENABLED } from "@/config/display";
import { HomeDisplay, HomeSkeleton } from "@/components/home/HomeDisplay";
import { EditorialBanner, GenderCollections, NewInRail, RailSkeleton, ShopByCategory } from "@/components/home/HomeSections";
import styles from "./page.module.css";

// 고객 02 메인 (구현 IM-353 B): 시안 index.html 흐름. 정적 문구·이미지는 config/home.ts (IM-354 A, IM-362 B), 상품은 목록 API 성별 조건 (IM-355 A, 그 성별만 IM-363 B).
// 헤더는 메인에서만 히어로 위에 겹친다 (IM-361 A, layout/HeaderFrame.tsx).
/** 담당자가 짠 편성에 검색과 공유용 글이 있으면 그것을 (3차) */
export async function generateMetadata(): Promise<Metadata> {
  if (!HOME_DISPLAY_ENABLED) return {};
  const home = await getHome(channelFromUserAgent((await headers()).get("user-agent")));
  const image = mediaSrc(home?.shareImageUrl);
  return { ...(home?.metaTitle ? { title: { absolute: home.metaTitle } } : {}), ...(home?.metaDescription ? { description: home.metaDescription } : {}), ...(image ? { openGraph: { title: home?.metaTitle, description: home?.metaDescription, images: [image] } } : {}) };
}

// 3차: 담당자가 짠 편성이 있으면 고정 메인 자리에 그것을 (IM-1576 A). 카테고리 타일과 컬렉션 두 칸은 언제나 맨 아래에 남는다.
export default function Home() {
  return (
    <>
      {HOME_DISPLAY_ENABLED ? (
        <Suspense fallback={<HomeSkeleton />}>
          <HomeDisplay fixed={<FixedHome />} />
        </Suspense>
      ) : (
        <FixedHome />
      )}
      <Suspense fallback={null}>
        <ShopByCategory />
      </Suspense>
      <GenderCollections />
    </>
  );
}

function FixedHome() {
  return (
    <>
      <section className={styles.hero} aria-labelledby="hero-title">
        <Image src={mediaSrc(hero.image)!} alt={hero.alt} fill priority sizes="100vw" unoptimized className={styles.heroImage} />
        <h1 id="hero-title" className={styles.heroTitle}>
          {hero.title}
        </h1>
        <p className={styles.heroText}>{hero.text}</p>
        <Link className={styles.heroBtn} href={hero.cta.href}>
          {hero.cta.label}
        </Link>
      </section>
      {sections.map((s, i) => (
        <Fragment key={i}>
          {s.kind === "rail" ? (
            <Suspense fallback={<RailSkeleton />}>
              <NewInRail rail={s} />
            </Suspense>
          ) : (
            <EditorialBanner banner={s} />
          )}
        </Fragment>
      ))}
    </>
  );
}
