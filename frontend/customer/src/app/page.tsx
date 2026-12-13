import Image from "next/image";
import Link from "next/link";
import { Fragment, Suspense } from "react";
import { hero, sections } from "@/config/home";
import { mediaSrc } from "@/config/site";
import { EditorialBanner, NewInRail, RailSkeleton, ShopByCategory } from "@/components/home/HomeSections";
import styles from "./page.module.css";

// 고객 02 메인 (구현 IM-353 B): 시안 index.html 흐름. 정적 문구·이미지는 config/home.ts (IM-354 A), 상품은 목록 API (IM-355 A).
export default function Home() {
  return (
    <>
      <section className={styles.hero} aria-labelledby="hero-title">
        <Image src={mediaSrc(hero.image)!} alt="" fill priority sizes="100vw" unoptimized className={styles.heroImage} />
        <div className={`container ${styles.heroText}`}>
          <h1 id="hero-title">{hero.title}</h1>
          <p>{hero.text}</p>
          <Link className={styles.heroBtn} href={hero.cta.href}>
            {hero.cta.label}
          </Link>
        </div>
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
      <Suspense fallback={null}>
        <ShopByCategory />
      </Suspense>
    </>
  );
}
